#!/usr/bin/env python3
"""Offline tests for the DBLP range cache and prefix search in fetch_dblp_sample.py (no network).

Run: python3 -I datasets/scripts/test_fetch_dblp_range.py

Every test works on a SYNTHETIC gzip of DBLP-shaped XML in a temporary directory. The module
globals that name the range cache, the extract directory, the range pin and the release size are
pointed at test values for the duration of each test and restored afterwards. The network entry
point is fetch_dblp_sample._build_range_opener; every test replaces it with a fake opener (the
redirect tests use the real opener over a fake HTTPS handler, so no socket is opened), and
urllib.request.urlopen is also replaced so a stray call fails the test. A test that must make
no request uses a fake that fails the test when called.

* --fetch-range keeps the bytes and provenance on a correct 206 answer, and makes no request when
  a verified cache exists.
* It refuses (no cache file, failure marker written) on a wrong status, a Content-Range whose end
  or total differs, a short read, and bytes whose sha256 differs from the pin; after a failure a
  rerun refuses WITHOUT a request.
* A tampered cache is refused offline.
* The offline extract from the cache is byte-identical to the extract over the same bytes read
  through the (fake) network path, and its counters match the generator's ground truth.
* find_min_bytes equals a brute-force scan over every prefix length, for both measures.
* The attempt marker exists before the request and survives every failure after it (timeout,
  connection reset, bad status line, incomplete read, interrupt, write errors).
* The real opener refuses a redirect after one transport call (fake HTTPS handler, no socket),
  and records the final URL.
* main() wiring: --fetch-range, --find-min-records, --extract --from-range; the legacy network
  paths refuse while a range cache or an attempt marker exists, unless --allow-network.
* HADOOP_WORK_TYPES equals DblpRecordParser.WorkTypes in modules/hadoop (read as text).
"""

from __future__ import annotations

import contextlib
import email.message
import gzip
import http.client
import io
import json
import random
import re
import shutil
import sys
import tempfile
import unittest
import urllib.request
import urllib.response
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "lib"))
sys.path.insert(0, str(HERE))
import fetch_dblp_sample as fx  # noqa: E402
import sc_common as sc  # noqa: E402

TAG_CYCLE = ("incollection", "data", "article", "www", "inproceedings", "data", "book",
             "person", "proceedings", "phdthesis", "mastersthesis", "data")


def synthetic_release(n_records: int, seed: int):
    """Return (gzip bytes, truth) for a DBLP-shaped XML with `n_records` records.

    truth lists (tag, key) per record in stream order. Includes data, www, person, a dblpnote/
    stub, a record without a key, and the `</rec><nextrec ...>` one-line layout of the source."""
    rnd = random.Random(seed)
    truth = []
    lines = [b'<?xml version="1.0" encoding="ISO-8859-1"?>', b'<!DOCTYPE dblp SYSTEM "dblp.dtd">',
             b"<dblp>"]
    prev_close = b""
    for i in range(n_records):
        tag = TAG_CYCLE[i % len(TAG_CYCLE)]
        if i % 17 == 5:
            key = f"dblpnote/stub{i}"
        elif i % 23 == 7:
            key = ""
        else:
            key = f"{'reference' if tag == 'data' else 'journals'}/x{i % 5}/r{i}"
        truth.append((tag, key))
        attr = f' key="{key}"' if key else ""
        opening = f'<{tag} mdate="2026-01-01"{attr}>'.encode()
        lines.append(prev_close + opening)
        word = "".join(rnd.choice("abcdefghijklmnopqrstuvwxyz") for _ in range(rnd.randint(20, 60)))
        lines.append(f"<author>Author {i}</author>".encode())
        lines.append(f"<title>{word}</title>".encode())
        if i % 3 == 0:
            lines.append(f"<ee>https://doi.org/10.1/{i % 7}</ee>".encode())
        prev_close = f"</{tag}>".encode()
    lines.append(prev_close)
    lines.append(b"</dblp>")
    xml = b"\n".join(lines) + b"\n"
    return gzip.compress(xml, compresslevel=9, mtime=0), truth


class FakeResponse:
    def __init__(self, status, headers, body, url=None, read_error=None):
        self.status = status
        self.headers = headers
        self._body = body
        self._pos = 0
        self._url = url
        self._read_error = read_error

    def geturl(self):
        return self._url or fx.PIN["url"]

    def read(self, n=-1):
        if self._read_error is not None:
            raise self._read_error
        if n is None or n < 0:
            n = len(self._body) - self._pos
        out = self._body[self._pos:self._pos + n]
        self._pos += len(out)
        return out

    def close(self):
        pass

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class RangeTestBase(unittest.TestCase):
    N_RECORDS = 400

    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="dblp-range-test-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.gz, self.truth = synthetic_release(self.N_RECORDS, seed=7)
        self.range_len = len(self.gz) - 50  # ends mid-stream, as the real range does
        self.range_bytes = self.gz[:self.range_len]
        for name, value in (("RANGE_DIR", self.tmp / "range"), ("EXTRACT_DIR", self.tmp / "extract"),
                            ("PINNED_RANGE_SHA256", {self.range_len: sc.sha256_bytes(self.range_bytes)})):
            saved = getattr(fx, name)
            setattr(fx, name, value)
            self.addCleanup(setattr, fx, name, saved)
        pin = mock.patch.dict(fx.PIN, {"expected_total_bytes": len(self.gz)})
        pin.start()
        self.addCleanup(pin.stop)
        for name in ("SAMPLE_DIR", "MIN_NETWORK_MAX_BYTES"):
            saved = getattr(fx, name)
            self.addCleanup(setattr, fx, name, saved)
        fx.SAMPLE_DIR = self.tmp / "samples"  # never the committed sample
        fx.MIN_NETWORK_MAX_BYTES = 1          # lets the synthetic sizes reach the legacy guard
        self.requests = []
        self.answer = self.good_answer
        # The only network entry point is the opener; every test gets a fake one. urlopen is
        # also replaced so that a stray call can never reach the network.
        test = self

        class FakeOpener:
            def open(self, req, timeout=None):
                return test.fake_urlopen(req, timeout)
        net = mock.patch.object(fx, "_build_range_opener", lambda *extra: FakeOpener())
        net.start()
        self.addCleanup(net.stop)
        stray = mock.patch.object(fx.urllib.request, "urlopen", self.no_request)
        stray.start()
        self.addCleanup(stray.stop)

    def good_answer(self, req):
        return FakeResponse(206, {"Content-Range": f"bytes 0-{self.range_len - 1}/{len(self.gz)}",
                                  "Content-Length": str(self.range_len)}, self.range_bytes)

    def fake_urlopen(self, req, timeout=None):
        self.requests.append(req.get_header("Range"))
        return self.answer(req)

    def no_request(self, req, *args, **kwargs):
        raise AssertionError("a network request was made")

    def fetch(self):
        return fx.fetch_range_to_cache(self.range_len, "2026-11-20")

    def paths(self):
        return fx.range_paths(self.range_len)


class FetchRangeTests(RangeTestBase):
    def test_success_keeps_bytes_and_provenance(self):
        prov = self.fetch()
        path, prov_path, marker = self.paths()
        self.assertEqual(self.requests, [f"bytes=0-{self.range_len - 1}"])
        self.assertEqual(path.read_bytes(), self.range_bytes)
        self.assertFalse(marker.exists())
        on_disk = json.loads(prov_path.read_text(encoding="utf-8"))
        self.assertEqual(on_disk["input_range_sha256"], sc.sha256_bytes(self.range_bytes))
        self.assertEqual(on_disk["rule_version"], "dblp-range-cache/1")
        self.assertEqual(on_disk["http"]["status"], 206)
        self.assertEqual(prov["counters"]["bytes_written"], self.range_len)
        self.assertEqual(fx.load_cached_range(), self.range_bytes)

    def test_verified_cache_makes_no_request(self):
        self.fetch()
        self.answer = self.no_request
        self.fetch()
        self.assertEqual(len(self.requests), 1)

    def assert_refused_and_marked(self, answer, needle):
        self.answer = answer
        with self.assertRaises(sc.DatasetScriptError) as ctx:
            self.fetch()
        self.assertIn(needle, str(ctx.exception))
        path, prov_path, marker = self.paths()
        self.assertFalse(path.exists(), "rejected bytes must not be cached")
        self.assertFalse(prov_path.exists())
        self.assertTrue(marker.exists(), "a failed request must leave a marker")
        # No second request after a failure, even if the server would now answer correctly.
        self.answer = self.good_answer
        before = len(self.requests)
        with self.assertRaises(sc.DatasetScriptError) as again:
            self.fetch()
        self.assertIn("no second request", str(again.exception))
        self.assertEqual(len(self.requests), before)

    def test_refuses_http_200(self):
        self.assert_refused_and_marked(
            lambda r: FakeResponse(200, {}, self.gz), "not 206")

    def test_refuses_content_range_wrong_end(self):
        self.assert_refused_and_marked(
            lambda r: FakeResponse(206, {"Content-Range": f"bytes 0-{self.range_len - 2}/{len(self.gz)}"},
                                   self.range_bytes[:-1]), "does not end at byte")

    def test_refuses_content_range_wrong_total(self):
        self.assert_refused_and_marked(
            lambda r: FakeResponse(206, {"Content-Range": f"bytes 0-{self.range_len - 1}/{len(self.gz) + 1}"},
                                   self.range_bytes), "pinned file changed")

    def test_refuses_malformed_content_range(self):
        self.assert_refused_and_marked(
            lambda r: FakeResponse(206, {"Content-Range": "bytes */123"}, self.range_bytes),
            "unexpected Content-Range")

    def test_refuses_short_read(self):
        good = self.good_answer(None)
        self.assert_refused_and_marked(
            lambda r: FakeResponse(206, good.headers, self.range_bytes[:-10]), "short read")

    def test_refuses_hash_mismatch(self):
        bad = bytearray(self.range_bytes)
        bad[100] ^= 0xFF
        good = self.good_answer(None)
        self.assert_refused_and_marked(
            lambda r: FakeResponse(206, good.headers, bytes(bad)), "sha256")

    def test_refuses_unpinned_size_without_request(self):
        with self.assertRaises(sc.DatasetScriptError):
            fx.fetch_range_to_cache(self.range_len - 1, "2026-11-20")
        self.assertEqual(self.requests, [])

    def test_tampered_cache_is_refused_offline(self):
        self.fetch()
        path, _, _ = self.paths()
        data = bytearray(path.read_bytes())
        data[10] ^= 0x01
        path.write_bytes(bytes(data))
        self.answer = self.no_request
        with self.assertRaises(sc.DatasetScriptError):
            fx.load_cached_range()
        with self.assertRaises(sc.DatasetScriptError):
            self.fetch()  # refuses, never refetches over a bad cache
        self.assertEqual(len(self.requests), 1)

    def test_missing_cache_is_refused_offline(self):
        with self.assertRaises(sc.DatasetScriptError):
            fx.load_cached_range()


class OfflineDerivationTests(RangeTestBase):
    def setUp(self) -> None:
        super().setUp()
        self.fetch()
        self.answer = self.no_request

    def complete_truth(self, prefix: bytes):
        """Ground truth for records complete in `prefix`, from the generator, not the parser."""
        text = fx.zlib.decompressobj(16 + fx.zlib.MAX_WBITS).decompress(prefix)
        lines = text.split(b"\n")[:-1]  # the trailing partial line is not complete
        complete = 0
        for line in lines:
            if line.startswith(b"</") and not line.startswith(b"</dblp>"):
                complete += 1
        return self.truth[:complete]

    def test_extract_from_range_equals_network_extract(self):
        size = self.range_len - 700
        fx.run_extract(size, "2026-11-20", refresh=True, from_range=True)
        out = fx.EXTRACT_DIR / f"dblp-{fx.PIN['release']}-head-{size}.xml"
        prov_path = fx.EXTRACT_DIR / f"dblp-{fx.PIN['release']}-head-{size}.provenance.json"
        offline = out.read_bytes()
        offline_prov = json.loads(prov_path.read_text(encoding="utf-8"))
        self.assertEqual(offline_prov["input_cache"]["sha256"], sc.sha256_bytes(self.range_bytes))
        self.assertEqual(offline_prov["input_range_sha256"], sc.sha256_bytes(self.range_bytes[:size]))
        self.assertTrue(offline_prov["script"].endswith("--extract --from-range"))

        self.answer = lambda r: FakeResponse(
            206, {"Content-Range": f"bytes 0-{size - 1}/{len(self.gz)}"}, self.gz[:size])
        fx.run_extract(size, "2026-11-20", refresh=True, from_range=False, allow_network=True)
        self.assertEqual(out.read_bytes(), offline)

        truth = self.complete_truth(self.range_bytes[:size])
        c = offline_prov["counters"]
        self.assertEqual(c["complete_records_scanned"], len(truth))
        self.assertEqual(c["publication_records"], sum(t in fx.PUBLICATION_TYPES for t, _ in truth))
        self.assertEqual(c["data_records"], sum(t == "data" for t, _ in truth))
        self.assertEqual(c["hadoop_work_elements"],
                         sum(bool(t in fx.HADOOP_WORK_TYPES and k and not k.startswith("dblpnote/"))
                             for t, k in truth))
        self.assertEqual(c["hadoop_rejected_page_record"], sum(t in ("www", "person") for t, _ in truth))
        self.assertEqual(c["hadoop_rejected_dblpnote_stub"],
                         sum(t in fx.HADOOP_WORK_TYPES and k.startswith("dblpnote/") for t, k in truth))
        self.assertEqual(c["hadoop_rejected_missing_key"],
                         sum(t in fx.HADOOP_WORK_TYPES and not k for t, k in truth))
        self.assertGreater(c["hadoop_rejected_dblpnote_stub"], 0)
        self.assertGreater(c["hadoop_rejected_missing_key"], 0)
        self.assertGreater(c["hadoop_rejected_page_record"], 0)

    def test_extract_beyond_cached_range_is_refused(self):
        with self.assertRaises(SystemExit):
            fx.run_extract(self.range_len + 1, "2026-11-20", refresh=True, from_range=True)

    def test_measures(self):
        self.assertTrue(fx.is_hadoop_work_element("data", "reference/a/b"))
        self.assertFalse(fx.is_publication("data", "reference/a/b"))
        self.assertFalse(fx.is_hadoop_work_element("article", "dblpnote/x"))
        self.assertTrue(fx.is_publication("article", "dblpnote/x"))
        self.assertFalse(fx.is_hadoop_work_element("www", "homepages/a"))
        self.assertFalse(fx.is_hadoop_work_element("book", ""))

    def test_too_large_target_is_refused(self):
        with self.assertRaises(sc.DatasetScriptError):
            fx.find_min_bytes(self.range_bytes, 10 ** 6, "work")


class BruteForceSearchTests(RangeTestBase):
    N_RECORDS = 60

    def test_find_min_bytes_matches_scan_of_every_prefix(self):
        self.fetch()
        data = fx.load_cached_range()
        counts = {m: [0] for m in fx.MEASURES}  # counts[m][n] for prefix length n
        for n in range(1, len(data) + 1):
            for m in fx.MEASURES:
                counts[m].append(fx.count_measure(data[:n], m))
        for m in fx.MEASURES:
            for target in (1, 5, 17, counts[m][-1]):
                expected = next(n for n in range(len(data) + 1) if counts[m][n] >= target)
                got = fx.find_min_bytes(data, target, m)
                self.assertEqual(got["min_bytes"], expected, f"{m} target {target}")
                self.assertEqual(got["count_at_min_bytes"], counts[m][expected])
                self.assertLess(got["count_at_min_bytes_minus_1"], target)
                self.assertEqual(got["prefix_sha256"], sc.sha256_bytes(data[:expected]))
        self.assertEqual(self.requests, [f"bytes=0-{self.range_len - 1}"])


class UnforeseenFailureTests(RangeTestBase):
    """Finding 1: every failure after the request is sent leaves the marker; a rerun refuses."""

    def assert_marked_then_refused(self, answer, expected_exc=sc.DatasetScriptError):
        self.answer = answer
        with self.assertRaises(expected_exc):
            self.fetch()
        path, prov_path, marker = self.paths()
        self.assertTrue(marker.exists(), "an incomplete attempt must leave the marker")
        self.assertFalse(prov_path.exists())
        self.answer = self.good_answer
        before = len(self.requests)
        with self.assertRaises(sc.DatasetScriptError) as again:
            self.fetch()
        self.assertIn("no second request", str(again.exception))
        self.assertEqual(len(self.requests), before)
        return json.loads(marker.read_text(encoding="utf-8"))

    def raiser(self, exc):
        def answer(req):
            raise exc
        return answer

    def test_marker_exists_before_the_request(self):
        seen = []

        def answer(req):
            seen.append(self.paths()[2].exists())
            return self.good_answer(req)
        self.answer = answer
        self.fetch()
        self.assertEqual(seen, [True])
        self.assertFalse(self.paths()[2].exists(), "success removes the marker")

    def test_timeout(self):
        rec = self.assert_marked_then_refused(self.raiser(TimeoutError("timed out")))
        self.assertIn("TimeoutError", rec["reason"])

    def test_remote_disconnected(self):
        rec = self.assert_marked_then_refused(
            self.raiser(http.client.RemoteDisconnected("Remote end closed connection")))
        self.assertIn("RemoteDisconnected", rec["reason"])

    def test_bad_status_line(self):
        rec = self.assert_marked_then_refused(self.raiser(http.client.BadStatusLine("garbage")))
        self.assertIn("BadStatusLine", rec["reason"])

    def test_incomplete_read(self):
        good = self.good_answer(None)
        rec = self.assert_marked_then_refused(lambda r: FakeResponse(
            206, good.headers, b"", read_error=http.client.IncompleteRead(b"abc", 100)))
        self.assertIn("IncompleteRead", rec["reason"])

    def test_keyboard_interrupt_is_reraised_and_marked(self):
        good = self.good_answer(None)
        self.assert_marked_then_refused(
            lambda r: FakeResponse(206, good.headers, b"", read_error=KeyboardInterrupt()),
            expected_exc=KeyboardInterrupt)

    def test_write_oserror(self):
        cache_path = self.paths()[0]
        real = sc.write_bytes_if_changed

        def failing(path, data):
            if path == cache_path:
                raise OSError(28, "No space left on device")
            return real(path, data)
        with mock.patch.object(fx.sc, "write_bytes_if_changed", failing):
            rec = self.assert_marked_then_refused(self.good_answer)
        self.assertIn("OSError", rec["reason"])
        self.assertFalse(cache_path.exists())

    def test_provenance_write_oserror(self):
        with mock.patch.object(fx.sc, "write_provenance", side_effect=OSError(5, "I/O error")):
            self.assert_marked_then_refused(self.good_answer)


class FakeHTTPSResponse(urllib.response.addinfourl):
    def __init__(self, body, headers, url, code, msg):
        super().__init__(io.BytesIO(body), headers, url, code)
        self.msg = msg

    @property
    def status(self):
        return self.code


class RedirectTests(RangeTestBase):
    """Finding 2: the real opener refuses a redirect; a fake HTTPS transport stands in for the
    network, so the urllib redirect machinery runs without any connection."""

    def real_opener_with(self, code, location=None, body=b""):
        test = self
        calls = []

        class FakeHTTPS(urllib.request.HTTPSHandler):
            def https_open(self, req):
                calls.append(req.full_url)
                hdrs = email.message.Message()
                if location:
                    hdrs["Location"] = location
                if code == 206:
                    hdrs["Content-Range"] = f"bytes 0-{test.range_len - 1}/{len(test.gz)}"
                return FakeHTTPSResponse(body, hdrs, req.full_url, code, "fake")
        real_build = self.real_build
        return calls, (lambda *extra: real_build(FakeHTTPS))

    def setUp(self):
        self.real_build = fx._build_range_opener
        super().setUp()

    def test_redirect_is_refused_after_one_transport_call(self):
        calls, builder = self.real_opener_with(302, "https://mirror.example.org/dblp.xml.gz")
        with mock.patch.object(fx, "_build_range_opener", builder):
            with self.assertRaises(sc.DatasetScriptError) as ctx:
                self.fetch()
        self.assertIn("redirect", str(ctx.exception))
        self.assertEqual(calls, [fx.PIN["url"]], "exactly one transport call, to the pinned URL")
        path, prov_path, marker = self.paths()
        self.assertFalse(path.exists())
        self.assertTrue(marker.exists())

    def test_real_opener_success_records_final_url(self):
        calls, builder = self.real_opener_with(206, body=self.range_bytes)
        with mock.patch.object(fx, "_build_range_opener", builder):
            prov = self.fetch()
        self.assertEqual(calls, [fx.PIN["url"]])
        self.assertEqual(prov["http"]["final_url"], fx.PIN["url"])
        self.assertFalse(self.paths()[2].exists())

    def test_final_url_other_than_pin_is_refused(self):
        good = self.good_answer(None)
        self.answer = lambda r: FakeResponse(206, good.headers, self.range_bytes,
                                             url="https://other.example.org/x.gz")
        with self.assertRaises(sc.DatasetScriptError) as ctx:
            self.fetch()
        self.assertIn("final URL", str(ctx.exception))
        self.assertTrue(self.paths()[2].exists())


class CliTests(RangeTestBase):
    """Finding 7: main() wiring. Finding 3: legacy network paths refuse while the cache exists."""

    def run_main(self, *argv):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
            try:
                code = fx.main(list(argv))
            except SystemExit as exc:
                code = exc.code
        return code, out.getvalue()

    def test_fetch_range_dry_run_makes_no_request(self):
        code, _ = self.run_main("--fetch-range", "--dry-run", "--max-bytes", str(self.range_len))
        self.assertEqual(code, 0)
        self.assertEqual(self.requests, [])

    def test_fetch_range_then_offline_commands(self):
        code, _ = self.run_main("--fetch-range", "--max-bytes", str(self.range_len),
                                "--retrieval-date", "2026-11-20")
        self.assertEqual(code, 0)
        self.assertEqual(len(self.requests), 1)
        self.answer = self.no_request
        code, out = self.run_main("--find-min-records", "5", "--measure", "work")
        self.assertEqual(code, 0)
        result = json.loads(out)
        self.assertEqual(result["count_at_min_bytes"], 5)
        self.assertEqual(result["count_at_min_bytes_minus_1"], 4)
        n = result["min_bytes"]
        code, _ = self.run_main("--extract", "--from-range", "--max-bytes", str(n),
                                "--retrieval-date", "2026-11-20")
        self.assertEqual(code, 0)
        prov = json.loads((fx.EXTRACT_DIR / f"dblp-{fx.PIN['release']}-head-{n}.provenance.json")
                          .read_text(encoding="utf-8"))
        self.assertEqual(prov["counters"]["hadoop_work_elements"], 5)
        self.assertEqual(len(self.requests), 1, "offline commands made no request")

    def test_find_min_records_needs_measure(self):
        code, _ = self.run_main("--find-min-records", "5")
        self.assertEqual(code, 2)

    def test_find_min_records_without_cache_fails_offline(self):
        self.answer = self.no_request
        code, _ = self.run_main("--find-min-records", "5", "--measure", "work")
        self.assertEqual(code, 2)

    def test_legacy_network_paths_refuse_while_cache_exists(self):
        self.fetch()
        self.answer = self.no_request
        size = str(self.range_len - 100)
        for argv in (("--extract", "--max-bytes", size), ("--verify", "--max-bytes", size),
                     ("--refresh", "--max-bytes", size), ("--max-bytes", size)):
            code, _ = self.run_main(*argv)
            self.assertEqual(code, 2, f"{argv} must refuse")
        self.assertEqual(len(self.requests), 1)
        self.assertFalse(fx.SAMPLE_DIR.exists() and any(fx.SAMPLE_DIR.iterdir()),
                         "a refused legacy path writes no sample file")

    def test_legacy_network_paths_refuse_while_marker_exists(self):
        self.answer = lambda r: FakeResponse(200, {}, b"")
        with self.assertRaises(sc.DatasetScriptError):
            self.fetch()
        self.answer = self.no_request
        code, _ = self.run_main("--extract", "--max-bytes", str(self.range_len - 100))
        self.assertEqual(code, 2)

    def test_allow_network_lets_the_legacy_extract_proceed(self):
        self.fetch()
        size = self.range_len - 100
        self.answer = lambda r: FakeResponse(
            206, {"Content-Range": f"bytes 0-{size - 1}/{len(self.gz)}"}, self.gz[:size])
        code, _ = self.run_main("--extract", "--allow-network", "--max-bytes", str(size),
                                "--retrieval-date", "2026-11-20")
        self.assertEqual(code, 0)
        self.assertEqual(len(self.requests), 2)

    def test_legacy_guard_allows_bytes_beyond_the_cache(self):
        self.fetch()
        self.assertIsNone(fx.legacy_network_refusal(self.range_len + 1, False))
        self.assertIsNotNone(fx.legacy_network_refusal(self.range_len, False))
        self.assertIsNone(fx.legacy_network_refusal(self.range_len, True))


class HadoopParityTests(unittest.TestCase):
    """Finding 7: the dataset-side work definition matches modules/hadoop (read as text only)."""

    HADOOP = HERE.parent.parent / "modules" / "hadoop" / "src" / "main" / "scala" / "org" / "scholarchain" / "hadoop"

    def test_work_types_equal_scala_work_types(self):
        text = (self.HADOOP / "DblpRecordParser.scala").read_text(encoding="utf-8")
        m = re.search(r"val WorkTypes: Set\[String\] = Set\((.*?)\)", text, re.S)
        self.assertIsNotNone(m, "DblpRecordParser.WorkTypes not found")
        scala = set(re.findall(r'"([^"]+)"', m.group(1)))
        self.assertEqual(scala, set(fx.HADOOP_WORK_TYPES))
        self.assertEqual(len(fx.HADOOP_WORK_TYPES), len(set(fx.HADOOP_WORK_TYPES)))

    def test_key_rules_present_in_scala(self):
        text = (self.HADOOP / "DblpMapLogic.scala").read_text(encoding="utf-8")
        self.assertIn("rec.key.isEmpty", text)
        self.assertIn('rec.key.startsWith("dblpnote/")', text)


if __name__ == "__main__":
    unittest.main(verbosity=2)
