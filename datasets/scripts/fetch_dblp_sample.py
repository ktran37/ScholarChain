#!/usr/bin/env python3
"""Bounded, reproducible DBLP sample from a pinned monthly release.

What it does (and does not do)
------------------------------
* Reads ONLY the first --max-bytes compressed bytes (default 8 MiB, hard ceiling 64 MiB) of the
  pinned release file with an HTTP Range request. The full ~1.04 GiB file is never downloaded.
  The Content-Range total is checked against the pinned size, so a replaced file fails loudly.
* Streams the gzip prefix through zlib and keeps COMPLETE records only, byte-for-byte, in stream
  order, under the rule `dblp-head-sample/1` (see SELECTION_RULE).
* Writes the sample XML, a DOI order list (input for the OpenAlex and Crossref samplers), the
  pinned DTD, and provenance. With the pinned release and the same --max-bytes the output is
  byte-identical on every run.

Default mode is offline when the committed outputs already match their provenance (idempotent).
Use --refresh to re-derive from the network, --verify to re-derive and compare WITHOUT writing,
--dry-run to print the plan without any network access.

Range cache (rule dblp-range-cache/1): --fetch-range makes ONE Range request (no retry) for a
pinned size and keeps the bytes in datasets/.cache/dblp/range/ (gitignored) with provenance. It
refuses a redirect and a Content-Range or sha256 mismatch, discards such bytes, and writes an
attempt marker BEFORE the request that is removed only on success, so that no second request is
made without a new human approval. The legacy network paths (default mode on mismatch,
--refresh, --verify, --extract without --from-range) refuse while a range cache or an attempt
marker exists, unless --allow-network is given (which needs a human approval). --from-range then derives any
smaller prefix OFFLINE, and --find-min-records N --measure publication|work prints the smallest
--max-bytes whose extract holds at least N records under that measure.

Run:  python3 -I datasets/scripts/fetch_dblp_sample.py [--verify|--refresh|--dry-run]
      python3 -I datasets/scripts/fetch_dblp_sample.py --fetch-range
      python3 -I datasets/scripts/fetch_dblp_sample.py --find-min-records 10000 --measure work
      python3 -I datasets/scripts/fetch_dblp_sample.py --extract --from-range --max-bytes N
Tests (offline): python3 -I datasets/scripts/test_fetch_dblp_range.py
"""

from __future__ import annotations

import argparse
import hashlib
import html
import http.client
import re
import sys
import urllib.error
import urllib.request
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "lib"))
import sc_common as sc  # noqa: E402

RULE_VERSION = "dblp-head-sample/1"
PIN = {
    "release": "2026-11-01",
    "url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz",
    "md5_url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz.md5",
    "expected_total_bytes": 1116142729,
    "official_md5": "18ad5db59592406ec74289975c4b44cb",
    "dtd_name": "dblp-2023-06-28.dtd",
    "dtd_url": "https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2023/dblp-2023-06-28.dtd",
    "dtd_official_md5": "96e4283e71886dec2173718957293648",
}
DEFAULT_MAX_BYTES = 8 * 1024 * 1024
CEILING_MAX_BYTES = 64 * 1024 * 1024
PER_GROUP = 3
LINKED_CONF = 40
RECORD_TAGS = (
    "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data"
)
START_RE = re.compile(rb"^<(" + RECORD_TAGS.encode() + rb")[ >]")
KEY_RE = re.compile(rb'\skey="([^"]*)"')
AUTHOR_RE = re.compile(rb"<author[ >]")
DOI_EE_RE = re.compile(rb"<ee[^>]*>https://doi\.org/([^<]+)</ee>")

SELECTION_RULE = (
    "Within the first {n} compressed bytes of the pinned release file: keep the first {g} complete "
    "records of every (record element, first key segment) group, plus the first {c} complete "
    "'inproceedings' records whose key starts with 'conf/' that have at least two <author> "
    "elements and an <ee> link starting with 'https://doi.org/'. Records are kept in stream order "
    "with their content unmodified; the only normalisation is that the source writes "
    "'</rec><nextrec ...>' on one physical line and the sample puts each record's closing tag "
    "and the next opening tag on separate lines. The DOI list holds the DOI of each of those {c} "
    "conf records, in order."
)

SAMPLE_DIR = sc.SAMPLES_DIR / "dblp"
DTD_DIR = sc.SCHEMAS_DIR / "dblp"
STEM = f"dblp-{PIN['release']}-sample"


def check_range_answer(status: int, content_range: str, max_bytes: int) -> None:
    """Refuse anything but HTTP 206 with Content-Range exactly `bytes 0-<max_bytes-1>/<pinned>`."""
    if status != 206:
        # A 200 would mean the server ignored Range and would stream the whole file.
        raise sc.DatasetScriptError(
            f"server answered HTTP {status}, not 206; refusing to stream a full file"
        )
    m = re.fullmatch(r"bytes 0-(\d+)/(\d+)", content_range or "")
    if not m:
        raise sc.DatasetScriptError(f"unexpected Content-Range {content_range!r}")
    if int(m.group(1)) != max_bytes - 1:
        raise sc.DatasetScriptError(
            f"Content-Range {content_range!r} does not end at byte {max_bytes - 1} as requested"
        )
    total = int(m.group(2))
    if total != PIN["expected_total_bytes"]:
        raise sc.DatasetScriptError(
            f"release size {total} != pinned {PIN['expected_total_bytes']}; "
            "the pinned file changed, stop and re-pin"
        )


class _RefuseRedirect(urllib.request.HTTPRedirectHandler):
    """Refuse every HTTP redirect, so a Range read is ONE request to the pinned URL only."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        raise sc.DatasetScriptError(
            f"server answered HTTP {code} redirecting to {newurl!r}; redirects are refused "
            "(one request to the pinned URL only)")


def _build_range_opener(*extra_handlers):
    """Opener for the Range read: default handlers, but redirects raise instead of following.
    `extra_handlers` exists for the offline tests (a fake transport); production passes none."""
    return urllib.request.build_opener(_RefuseRedirect, *extra_handlers)


def _open_range(max_bytes: int):
    """Send ONE Range request (no retry, no redirect) and return the checked response object."""
    req = urllib.request.Request(
        PIN["url"],
        headers={
            "User-Agent": sc.user_agent(),
            "Range": f"bytes=0-{max_bytes - 1}",
            "Accept-Encoding": "identity",
        },
    )
    try:
        resp = _build_range_opener().open(req, timeout=sc.DEFAULT_TIMEOUT_SECONDS)
    except (OSError, http.client.HTTPException) as err:  # URLError, timeouts, resets, bad status
        raise sc.DatasetScriptError(f"range request failed: {type(err).__name__}: {err}")
    try:
        final_url = resp.geturl()
        if final_url != PIN["url"]:
            raise sc.DatasetScriptError(f"final URL {final_url!r} is not the pinned URL")
        check_range_answer(resp.status, resp.headers.get("Content-Range", ""), max_bytes)
    except BaseException:
        resp.close()
        raise
    return resp


def fetch_range(max_bytes: int):
    """Yield (chunk) of the first max_bytes bytes; verify 206 and the Content-Range total."""
    resp = _open_range(max_bytes)
    with resp:
        remaining = max_bytes
        while remaining > 0:
            chunk = resp.read(min(1 << 20, remaining))
            if not chunk:
                break
            remaining -= len(chunk)
            yield chunk


# --- Range cache (rule dblp-range-cache/1) ---------------------------------------------------
# The approved range bytes are kept once under datasets/.cache/dblp/range/ (gitignored) and every
# smaller prefix is derived OFFLINE from them, so one Range request serves every prefix size.
RANGE_RULE_VERSION = "dblp-range-cache/1"
RANGE_DIR = sc.CACHE_DIR / "dblp" / "range"
# Only these range sizes may be fetched; the value is the sha256 the bytes must have. Source of
# the 8 MiB value: input_range_sha256 in datasets/samples/dblp/dblp-2026-11-01-sample.provenance.json
# (retrieved 2026-11-05T04:58:09Z).
PINNED_RANGE_SHA256 = {
    8388608: "8227bd6ea9a25c9776eda3e53a118a55b72a458e03820bbb9dcbf1986c05def9",
}
PUBLICATION_TYPES = ("article", "inproceedings", "proceedings", "book", "incollection",
                     "phdthesis", "mastersthesis")
# What modules/hadoop counts as a work element (DblpRecordParser.WorkTypes, read 2026-11-20):
# the 7 publication types plus `data`; DblpMapLogic rejects an empty key and `dblpnote/` keys.
HADOOP_WORK_TYPES = PUBLICATION_TYPES + ("data",)
MEASURES = ("publication", "work")


def is_publication(tag: str, key: str) -> bool:
    return tag in PUBLICATION_TYPES


def is_hadoop_work_element(tag: str, key: str) -> bool:
    return tag in HADOOP_WORK_TYPES and key != "" and not key.startswith("dblpnote/")


MEASURE_FN = {"publication": is_publication, "work": is_hadoop_work_element}


def range_paths(max_bytes: int):
    stem = f"dblp-{PIN['release']}.xml.gz.bytes-0-{max_bytes - 1}"
    return (RANGE_DIR / stem, RANGE_DIR / f"{stem}.provenance.json",
            RANGE_DIR / f"{stem}.request-attempt.json")


def _write_failure_marker(marker: Path, reason: str, http_info: dict) -> None:
    """Record that the one approved request was attempted and did not complete; a rerun then
    refuses. Written before the request and updated with the reason on a failure."""
    marker.parent.mkdir(parents=True, exist_ok=True)
    sc.write_bytes_if_changed(marker, sc.canonical_json_bytes({
        "input_path": PIN["url"], "reason": reason, "http": http_info,
        "recorded_at_utc": sc.utc_now(),
        "rule": "A range request that did not complete is not retried. Remove this marker only "
                "on a new human approval for another request.",
    }))


def load_cached_range(max_bytes=None) -> bytes:
    """Return the verified cached range bytes (offline). Refuse on any mismatch.
    Default: the largest pinned range size."""
    if max_bytes is None:
        max_bytes = max(PINNED_RANGE_SHA256)
    if max_bytes not in PINNED_RANGE_SHA256:
        raise sc.DatasetScriptError(f"no pinned range of {max_bytes} bytes")
    path, prov_path, _ = range_paths(max_bytes)
    if not path.is_file():
        raise sc.DatasetScriptError(
            f"no cached range at {sc.rel(path)}; it is created once by --fetch-range")
    data = path.read_bytes()
    digest = sc.sha256_bytes(data)
    if len(data) != max_bytes or digest != PINNED_RANGE_SHA256[max_bytes]:
        raise sc.DatasetScriptError(
            f"cached range {sc.rel(path)} has {len(data)} bytes sha256={digest}; pinned "
            f"{max_bytes} bytes sha256={PINNED_RANGE_SHA256[max_bytes]}")
    prov = sc.load_provenance(prov_path)
    if not prov or prov.get("output_sha256", {}).get(sc.rel(path)) != digest \
            or prov.get("input_path") != PIN["url"]:
        raise sc.DatasetScriptError(f"cached range provenance {sc.rel(prov_path)} missing or disagrees")
    return data


def fetch_range_to_cache(max_bytes: int, retrieval_date: str) -> dict:
    """The ONLY network path of the range cache: one Range request, no retry, no redirect.

    Refuses when the size is not pinned, when an earlier attempt did not complete (marker
    present), on a redirect, when the answer is not 206 with the exact Content-Range, on a short
    read, or on a sha256 that differs from the pin. Rejected bytes are never used. Returns the
    provenance record."""
    if max_bytes not in PINNED_RANGE_SHA256:
        raise sc.DatasetScriptError(
            f"--fetch-range needs a pinned size {sorted(PINNED_RANGE_SHA256)}, got {max_bytes}")
    path, prov_path, marker = range_paths(max_bytes)
    if marker.exists():
        raise sc.DatasetScriptError(
            f"a previous range request did not complete ({sc.rel(marker)}); no second request "
            "without a new human approval")
    if path.exists() or prov_path.exists():
        load_cached_range(max_bytes)  # raises on mismatch; never refetches over a bad cache
        sc.log(f"[dblp-range] {sc.rel(path)} verified offline; no request made")
        return sc.load_provenance(prov_path)
    # The attempt marker is written BEFORE the request and removed only after the bytes and the
    # provenance are written. Any failure after this point (including an exception type not
    # foreseen here, an interrupt or a killed process) leaves it, so a rerun refuses.
    _write_failure_marker(marker, "request attempted; not completed", {})
    http_info = {}
    try:
        resp = _open_range(max_bytes)
        with resp:
            http_info = {
                "status": resp.status,
                "final_url": resp.geturl(),
                "content_range": resp.headers.get("Content-Range", ""),
                "content_length": resp.headers.get("Content-Length", ""),
                "last_modified": resp.headers.get("Last-Modified", ""),
                "etag": resp.headers.get("ETag", ""),
            }
            data = resp.read(max_bytes)
        digest = sc.sha256_bytes(data)
        if len(data) != max_bytes:
            raise sc.DatasetScriptError(f"short read: {len(data)} of {max_bytes} bytes")
        if digest != PINNED_RANGE_SHA256[max_bytes]:
            raise sc.DatasetScriptError(
                f"range sha256 {digest} != pinned {PINNED_RANGE_SHA256[max_bytes]}; bytes discarded")
        sc.write_bytes_if_changed(path, data)
        prov = _range_provenance(max_bytes, digest, http_info, retrieval_date, path)
        sc.write_provenance(prov_path, prov)
    except BaseException as err:
        try:
            _write_failure_marker(marker, f"{type(err).__name__}: {err}", http_info)
        except BaseException:
            pass  # the attempt marker written before the request is still there
        if isinstance(err, Exception) and not isinstance(err, sc.DatasetScriptError):
            raise sc.DatasetScriptError(f"range fetch failed: {type(err).__name__}: {err}") from err
        raise
    marker.unlink()
    sc.log(f"[dblp-range] wrote {sc.rel(path)} bytes={len(data)} sha256={digest} http={http_info}")
    return prov


MIN_NETWORK_MAX_BYTES = 1 << 20


def legacy_network_refusal(max_bytes: int, allow_network: bool):
    """Reason to refuse a legacy network read (default mode on mismatch, --refresh, --verify,
    --extract without --from-range), or None when it may proceed. It is refused when a range
    cache exists (verified and covering the requested bytes, or failing verification) or an
    attempt marker exists, unless --allow-network is given (which needs a human approval)."""
    if allow_network:
        return None
    for size in sorted(PINNED_RANGE_SHA256, reverse=True):
        path, prov_path, marker = range_paths(size)
        if marker.exists():
            return (f"a range request attempt marker exists ({sc.rel(marker)}); no network read "
                    "without --allow-network and a new human approval")
        if path.exists() or prov_path.exists():
            try:
                load_cached_range(size)
            except sc.DatasetScriptError as err:
                return (f"the range cache exists but does not verify ({err}); no network read "
                        "without --allow-network and a human approval")
            if max_bytes <= size:
                return (f"a verified range cache ({sc.rel(path)}) covers bytes 0-{max_bytes - 1}; "
                        "use --from-range (offline), or --allow-network with a human approval")
    return None


def _range_provenance(max_bytes, digest, http_info, retrieval_date, path):
    return {
        "source_dataset": "dblp",
        "source_version": PIN["release"],
        "input_path": PIN["url"],
        "input_byte_range": f"0-{max_bytes - 1}",
        "input_range_sha256": digest,
        "input_total_bytes": PIN["expected_total_bytes"],
        "input_official_md5": PIN["official_md5"],
        "pinned_sha256_source": "input_range_sha256 of datasets/samples/dblp/dblp-2026-11-01-sample.provenance.json",
        "rule_version": RANGE_RULE_VERSION,
        "selection_rule": f"The first {max_bytes} compressed bytes of the pinned release, byte for "
                          "byte, from one HTTP Range request (no retry, redirects refused).",
        "http": http_info,
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_dblp_sample.py --fetch-range",
        "output_paths": [sc.rel(path)],
        "output_sha256": {sc.rel(path): digest},
        "counters": {"bytes_written": max_bytes},
    }


def iter_chunks(data: bytes, size: int = 1 << 20):
    for i in range(0, len(data), size):
        yield data[i:i + size]


def count_measure(prefix: bytes, measure: str) -> int:
    fn = MEASURE_FN[measure]
    n = [0]

    def on_record(tag, key, _end):
        if fn(tag, key):
            n[0] += 1
    derive(len(prefix), chunks=iter_chunks(prefix), on_record=on_record)
    return n[0]


def decompressed_len(prefix: bytes) -> int:
    return len(zlib.decompressobj(16 + zlib.MAX_WBITS).decompress(prefix))


def find_min_bytes(data: bytes, target: int, measure: str) -> dict:
    """Smallest n such that the complete-record extract of data[:n] holds >= target records under
    `measure`. One full parse gives each record's end offset in the decompressed stream; a binary
    search over n on the decompressed length finds n; the real parser then confirms
    count(n) >= target > count(n - 1)."""
    if measure not in MEASURE_FN:
        raise sc.DatasetScriptError(f"unknown measure {measure!r}")
    if target < 1:
        raise sc.DatasetScriptError("target must be >= 1")
    fn = MEASURE_FN[measure]
    ends = []

    def on_record(tag, key, end):
        if fn(tag, key):
            ends.append(end)
    derive(len(data), chunks=iter_chunks(data), on_record=on_record)
    if len(ends) < target:
        raise sc.DatasetScriptError(
            f"the cached range holds only {len(ends)} {measure} records, below {target}")
    need = ends[target - 1]
    lo, hi = 1, len(data)
    while lo < hi:
        mid = (lo + hi) // 2
        if decompressed_len(data[:mid]) >= need:
            hi = mid
        else:
            lo = mid + 1
    at_n = count_measure(data[:lo], measure)
    before = count_measure(data[:lo - 1], measure) if lo > 1 else 0
    if not (at_n >= target > before):
        raise sc.DatasetScriptError(
            f"search check failed: count({lo})={at_n}, count({lo - 1})={before}, target {target}")
    return {
        "measure": measure,
        "target": target,
        "min_bytes": lo,
        "count_at_min_bytes": at_n,
        "count_at_min_bytes_minus_1": before,
        "prefix_sha256": sc.sha256_bytes(data[:lo]),
        "extract_file": f"dblp-{PIN['release']}-head-{lo}.xml",
    }


def derive(max_bytes: int, sink=None, chunks=None, on_record=None):
    """Return (header_bytes, selected_records[list of bytes], dois, counters, range_sha256).

    `sink`, when given, is called as sink("header", bytes) once and sink("record", (tag, bytes))
    for EVERY complete record in stream order (used by --extract; nothing else is retained).
    `chunks`, when given, is the compressed input (offline, e.g. the cached range); otherwise one
    Range request is made. `on_record`, when given, is called as on_record(tag, key, end) for
    every complete record, where end is the offset in the decompressed stream just past the
    newline that completes the record (the record is complete in any prefix at least that long)."""
    decomp = zlib.decompressobj(16 + zlib.MAX_WBITS)
    range_hash = hashlib.sha256()
    bytes_read = 0
    pending = b""
    pending_offset = 0
    line_end = 0
    header_lines = []
    in_dblp = False
    cur_lines = None
    cur_tag = None
    cur_key = b""
    group_counts = {}
    conf_selected = 0
    selected = []
    dois = []
    seen_dois = set()
    counters = {
        "complete_records_scanned": 0,
        "records_selected": 0,
        "linked_conf_records_selected": 0,
        "groups": 0,
        "dois_written": 0,
        "stream_decompress_error": False,
    }

    def finish_record(lines, tag, key):
        nonlocal conf_selected
        counters["complete_records_scanned"] += 1
        record = b"\n".join(lines) + b"\n"
        if sink is not None:
            sink("record", (tag, record))
        if on_record is not None:
            on_record(tag.decode("latin-1"), key.decode("latin-1"), line_end)
        first_seg = key.split(b"/", 1)[0]
        group = (tag, first_seg)
        keep = False
        if group_counts.get(group, 0) < PER_GROUP:
            group_counts[group] = group_counts.get(group, 0) + 1
            keep = True
        doi = None
        if (
            conf_selected < LINKED_CONF
            and tag == b"inproceedings"
            and key.startswith(b"conf/")
            and len(AUTHOR_RE.findall(record)) >= 2
        ):
            m = DOI_EE_RE.search(record)
            if m:
                conf_selected += 1
                keep = True
                doi = html.unescape(m.group(1).decode("latin-1"))
        if keep:
            selected.append(record)
            if doi is not None and doi.lower() not in seen_dois:
                seen_dois.add(doi.lower())
                dois.append(doi)

    def handle_line(line: bytes):
        """Process one physical line. The real file writes `</rec><nextrec ...>` on ONE line, so
        a line that closes the open record may also carry the start of the next record."""
        nonlocal in_dblp, cur_lines, cur_tag, cur_key
        if not in_dblp:
            if line.rstrip() == b"<dblp>":
                in_dblp = True
                if sink is not None:
                    sink("header", b"\n".join(header_lines) + b"\n")
            else:
                header_lines.append(line)
            return
        if cur_lines is None:
            m = START_RE.match(line)
            if not m:
                return  # `</dblp>` or anything outside a record
            cur_tag = m.group(1)
            km = KEY_RE.search(line)
            cur_key = km.group(1) if km else b""
            close = b"</" + cur_tag + b">"
            idx = line.find(close)
            if idx == -1:
                cur_lines = [line]
                return
            # Whole record on one physical line (not seen in DBLP, handled for safety).
            finish_record([line[: idx + len(close)]], cur_tag, cur_key)
            rest = line[idx + len(close):]
            if rest.strip():
                handle_line(rest)
            return
        close = b"</" + cur_tag + b">"
        if line.startswith(close):
            cur_lines.append(close)
            finished, tag, key = cur_lines, cur_tag, cur_key
            cur_lines = None
            finish_record(finished, tag, key)
            rest = line[len(close):]
            if rest.strip():
                handle_line(rest)
            return
        cur_lines.append(line)

    def consume(data: bytes, final: bool):
        nonlocal pending, pending_offset, line_end
        pending += data
        lines = pending.split(b"\n")
        pending = lines.pop()  # trailing partial line stays pending (dropped at stream end)
        for line in lines:
            line_end = pending_offset + len(line) + 1
            pending_offset = line_end
            handle_line(line)

    for chunk in (chunks if chunks is not None else fetch_range(max_bytes)):
        bytes_read += len(chunk)
        range_hash.update(chunk)
        try:
            consume(decomp.decompress(chunk), False)
        except zlib.error as err:
            counters["stream_decompress_error"] = True
            raise sc.DatasetScriptError(f"gzip stream error inside the range: {err}")
    # The range ends mid-stream by design: any record still open is incomplete and dropped.
    counters["groups"] = len(group_counts)
    counters["records_selected"] = len(selected)
    counters["linked_conf_records_selected"] = conf_selected
    counters["dois_written"] = len(dois)
    counters["compressed_bytes_read"] = bytes_read
    return (
        b"\n".join(header_lines) + b"\n",
        selected,
        dois,
        counters,
        range_hash.hexdigest(),
    )


def build_outputs(max_bytes: int, chunks=None):
    header, records, dois, counters, range_sha = derive(max_bytes, chunks=chunks)
    xml = header + b"<dblp>\n" + b"".join(records) + b"</dblp>\n"
    doi_bytes = ("\n".join(dois) + "\n").encode("ascii")
    return xml, doi_bytes, counters, range_sha


def provenance_for(max_bytes, xml, doi_bytes, counters, range_sha, retrieval_date, outputs):
    return {
        "source_dataset": "dblp",
        "source_version": PIN["release"],
        "input_path": PIN["url"],
        "input_byte_range": f"0-{max_bytes - 1}",
        "input_range_sha256": range_sha,
        "input_total_bytes": PIN["expected_total_bytes"],
        "input_official_md5": PIN["official_md5"],
        "rule_version": RULE_VERSION,
        "selection_rule": SELECTION_RULE.format(n=max_bytes, g=PER_GROUP, c=LINKED_CONF),
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_dblp_sample.py",
        "output_paths": [sc.rel(p) for p in outputs],
        "output_sha256": {
            sc.rel(outputs[0]): sc.sha256_bytes(xml),
            sc.rel(outputs[1]): sc.sha256_bytes(doi_bytes),
        },
        "counters": counters,
    }


EXTRACT_RULE_VERSION = "dblp-head-extract/1"
EXTRACT_DIR = sc.CACHE_DIR / "dblp" / "extract"


def run_extract(max_bytes: int, retrieval_date: str, refresh: bool, from_range: bool = False,
                allow_network: bool = False) -> int:
    """Write EVERY complete record of the first max_bytes compressed bytes (not committed).

    Intended for the integrated functional run (README minimum: 100,000 DBLP works). The output
    lives under datasets/.cache/ and is uploaded to S3 by storage tooling, never to git.
    With from_range the bytes come from the verified cached range (offline, no request)."""
    stem = f"dblp-{PIN['release']}-head-{max_bytes}"
    out = EXTRACT_DIR / f"{stem}.xml"
    prov_path = EXTRACT_DIR / f"{stem}.provenance.json"
    if not refresh and sc.outputs_match_provenance(prov_path, [out]):
        sc.log("[dblp-extract] output matches provenance; nothing to do (offline)")
        return 0
    chunks = None
    cache_info = None
    if from_range:
        try:
            cached = load_cached_range()
        except sc.DatasetScriptError as err:
            sc.fail(str(err))
        if max_bytes > len(cached):
            sc.fail(f"--max-bytes {max_bytes} exceeds the cached range ({len(cached)} bytes)")
        chunks = iter_chunks(cached[:max_bytes])
        cache_path = range_paths(len(cached))[0]
        cache_info = {"path": sc.rel(cache_path), "sha256": sc.sha256_bytes(cached),
                      "bytes": len(cached)}
    else:
        refusal = legacy_network_refusal(max_bytes, allow_network)
        if refusal:
            sc.fail(refusal)
    EXTRACT_DIR.mkdir(parents=True, exist_ok=True)
    tmp = out.with_name(out.name + ".tmp")
    digest = hashlib.sha256()
    per_tag = {}
    written = {"bytes": 0}
    hadoop = {"hadoop_work_elements": 0, "hadoop_rejected_dblpnote_stub": 0,
              "hadoop_rejected_missing_key": 0, "hadoop_rejected_page_record": 0,
              "work_elements_repeating_an_earlier_doi": 0}
    seen_doi = set()

    def on_record(tag, key, _end):
        if tag not in HADOOP_WORK_TYPES:
            hadoop["hadoop_rejected_page_record"] += 1
        elif key == "":
            hadoop["hadoop_rejected_missing_key"] += 1
        elif key.startswith("dblpnote/"):
            hadoop["hadoop_rejected_dblpnote_stub"] += 1
        else:
            hadoop["hadoop_work_elements"] += 1
            doi = last_doi[0]
            if doi is not None:
                if doi in seen_doi:
                    hadoop["work_elements_repeating_an_earlier_doi"] += 1
                seen_doi.add(doi)

    last_doi = [None]
    with open(tmp, "wb") as fh:
        def emit(data: bytes):
            fh.write(data)
            digest.update(data)
            written["bytes"] += len(data)

        def sink(event, payload):
            if event == "header":
                emit(payload + b"<dblp>\n")
            else:
                tag, record = payload
                per_tag[tag.decode()] = per_tag.get(tag.decode(), 0) + 1
                m = DOI_EE_RE.search(record)
                last_doi[0] = html.unescape(m.group(1).decode("latin-1")).strip().lower() if m else None
                emit(record)
        try:
            _, _, _, counters, range_sha = derive(max_bytes, sink=sink, chunks=chunks,
                                                  on_record=on_record)
        except sc.DatasetScriptError as err:
            fh.close()
            tmp.unlink()
            sc.fail(str(err))
        emit(b"</dblp>\n")
    import os
    os.replace(tmp, out)
    counters["records_by_element"] = dict(sorted(per_tag.items()))
    counters["publication_records"] = sum(per_tag.get(t, 0) for t in PUBLICATION_TYPES)
    counters["data_records"] = per_tag.get("data", 0)
    counters.update(hadoop)
    counters["bytes_written"] = written["bytes"]
    prov = {
        "source_dataset": "dblp",
        "source_version": PIN["release"],
        "input_path": PIN["url"],
        "input_byte_range": f"0-{max_bytes - 1}",
        "input_range_sha256": range_sha,
        "input_total_bytes": PIN["expected_total_bytes"],
        "input_official_md5": PIN["official_md5"],
        "rule_version": EXTRACT_RULE_VERSION,
        "selection_rule": f"Every complete record in the first {max_bytes} compressed bytes of the "
                          "pinned release, stream order, same line normalisation as dblp-head-sample/1. "
                          "publication_records counts article, inproceedings, proceedings, book, "
                          "incollection, phdthesis, mastersthesis. hadoop_work_elements counts those "
                          "7 types plus data, minus records with an empty key or a dblpnote/ key "
                          "(modules/hadoop DblpRecordParser.WorkTypes and DblpMapLogic, read-only); "
                          "it applies Hadoop's type and key rules only, so it is an upper bound on "
                          "Hadoop's ACCEPTED and WORKS_EMITTED counters. "
                          "work_elements_repeating_an_earlier_doi is a dataset-side approximation "
                          "(first https://doi.org/ ee, lower-cased); Hadoop's DOI normalisation may differ.",
        "retrieval_date": retrieval_date,
        "retrieved_at_utc": sc.utc_now(),
        "script": "datasets/scripts/fetch_dblp_sample.py --extract"
                  + (" --from-range" if from_range else ""),
        "output_paths": [sc.rel(out)],
        "output_sha256": {sc.rel(out): digest.hexdigest()},
        "counters": counters,
    }
    if cache_info is not None:
        prov["input_cache"] = cache_info
    sc.write_provenance(prov_path, prov)
    sc.log(f"[dblp-extract] wrote {sc.rel(out)} sha256={digest.hexdigest()} counters={counters}")
    return 0


def ensure_dtd(dry_run: bool) -> str:
    """Fetch the pinned DTD (13 KB, CC0) unless the committed copy already matches."""
    path = DTD_DIR / PIN["dtd_name"]
    if path.exists() and hashlib.md5(path.read_bytes()).hexdigest() == PIN["dtd_official_md5"]:
        return "unchanged"
    if dry_run:
        return f"would fetch {PIN['dtd_url']} (<= 65536 bytes)"
    _, _, body = sc.http_get(PIN["dtd_url"], max_bytes=65536)
    if hashlib.md5(body).hexdigest() != PIN["dtd_official_md5"]:
        raise sc.DatasetScriptError("DTD md5 differs from the md5 published by Dagstuhl")
    sc.write_bytes_if_changed(path, body)
    return "written"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("--max-bytes", type=int, default=DEFAULT_MAX_BYTES,
                    help=f"compressed bytes to read (default {DEFAULT_MAX_BYTES}, ceiling {CEILING_MAX_BYTES})")
    ap.add_argument("--refresh", action="store_true", help="re-derive from the network and rewrite")
    ap.add_argument("--verify", action="store_true",
                    help="re-derive from the network and compare with committed files; write nothing")
    ap.add_argument("--extract", action="store_true",
                    help="write ALL complete records of the bounded prefix to datasets/.cache/dblp/extract/ "
                         "(not committed); for the integrated functional run")
    ap.add_argument("--dry-run", action="store_true", help="print the plan; no network, no writes")
    ap.add_argument("--retrieval-date", default=None, help="YYYY-MM-DD (default: today, local)")
    ap.add_argument("--fetch-range", action="store_true",
                    help="NETWORK: ONE Range request (no retry, redirects refused) for a pinned "
                         "size; keep the bytes in datasets/.cache/dblp/range/ with provenance; "
                         "refuse on a Content-Range or sha256 mismatch; refuse after any earlier "
                         "attempt that did not complete")
    ap.add_argument("--from-range", action="store_true",
                    help="offline: read the verified cached range instead of the network "
                         "(any --max-bytes from 1 to the cached size)")
    ap.add_argument("--find-min-records", type=int, default=None,
                    help="offline: print the smallest --max-bytes whose extract holds at least N "
                         "records under --measure (implies --from-range)")
    ap.add_argument("--measure", choices=MEASURES, default=None,
                    help="publication: the 7 publication elements; work: Hadoop work elements "
                         "(7 publication elements plus data, minus empty and dblpnote/ keys)")
    ap.add_argument("--allow-network", action="store_true",
                    help="let a legacy network read (default mode on mismatch, --refresh, --verify, "
                         "--extract without --from-range) proceed although a range cache or an "
                         "attempt marker exists; needs a human approval for the request")
    args = ap.parse_args(argv)

    if args.find_min_records is not None:
        if args.measure is None:
            sc.fail("--find-min-records needs --measure")
        try:
            result = find_min_bytes(load_cached_range(), args.find_min_records, args.measure)
        except sc.DatasetScriptError as err:
            sc.fail(str(err))
        print(sc.canonical_json_bytes(result).decode("utf-8"), end="")
        return 0
    if args.fetch_range:
        if args.dry_run:
            sc.log(f"[dblp-range] dry-run: would GET {PIN['url']} with Range bytes=0-{args.max_bytes - 1} "
                   f"once, into {sc.rel(range_paths(args.max_bytes)[0])}")
            return 0
        try:
            fetch_range_to_cache(args.max_bytes, args.retrieval_date or sc.today_local())
        except sc.DatasetScriptError as err:
            sc.fail(str(err))
        return 0
    try:
        if args.from_range:
            max_bytes = sc.require_within(args.max_bytes, 1, CEILING_MAX_BYTES, "--max-bytes")
        else:
            max_bytes = sc.require_within(args.max_bytes, MIN_NETWORK_MAX_BYTES, CEILING_MAX_BYTES,
                                          "--max-bytes")
    except sc.DatasetScriptError as err:
        sc.fail(str(err))
    xml_path = SAMPLE_DIR / f"{STEM}.xml"
    doi_path = SAMPLE_DIR / f"{STEM}-dois.txt"
    prov_path = SAMPLE_DIR / f"{STEM}.provenance.json"
    outputs = [xml_path, doi_path]

    sc.log(f"[dblp] pinned release {PIN['release']} ({PIN['expected_total_bytes']} bytes); "
           f"bounded read: first {max_bytes} compressed bytes only")
    if args.extract and not args.dry_run:
        return run_extract(max_bytes, args.retrieval_date or sc.today_local(), args.refresh,
                           from_range=args.from_range, allow_network=args.allow_network)
    if args.dry_run:
        mode = "extract (cache, not committed)" if args.extract else "sample"
        sc.log(f"[dblp] dry-run ({mode}): would GET {PIN['url']} with Range bytes=0-{max_bytes - 1}")
        sc.log(f"[dblp] dry-run: would write {[sc.rel(p) for p in outputs]} + {sc.rel(prov_path)}")
        sc.log(f"[dblp] dry-run: DTD {ensure_dtd(True)}")
        return 0

    try:
        if not (args.refresh or args.verify) and sc.outputs_match_provenance(prov_path, outputs):
            sc.log("[dblp] committed outputs match provenance; nothing to do (offline)")
            sc.log(f"[dblp] dtd: {ensure_dtd(False)}")
            return 0
        chunks = None
        if args.from_range:
            cached = load_cached_range()
            if max_bytes > len(cached):
                raise sc.DatasetScriptError(
                    f"--max-bytes {max_bytes} exceeds the cached range ({len(cached)} bytes)")
            chunks = iter_chunks(cached[:max_bytes])
        else:
            refusal = legacy_network_refusal(max_bytes, args.allow_network)
            if refusal:
                raise sc.DatasetScriptError(refusal)
        xml, doi_bytes, counters, range_sha = build_outputs(max_bytes, chunks=chunks)
    except sc.DatasetScriptError as err:
        sc.fail(str(err))

    sc.log(f"[dblp] derived xml sha256={sc.sha256_bytes(xml)} bytes={len(xml)}; "
           f"counters={counters}")
    if args.verify:
        same_xml = xml_path.exists() and xml_path.read_bytes() == xml
        same_doi = doi_path.exists() and doi_path.read_bytes() == doi_bytes
        sc.log(f"[dblp] verify: xml identical={same_xml} dois identical={same_doi}")
        return 0 if (same_xml and same_doi) else 1

    retrieval_date = args.retrieval_date or sc.today_local()
    changed = [sc.write_bytes_if_changed(xml_path, xml), sc.write_bytes_if_changed(doi_path, doi_bytes)]
    prov = provenance_for(max_bytes, xml, doi_bytes, counters, range_sha, retrieval_date, outputs)
    prov_changed = sc.write_provenance(prov_path, prov)
    sc.log(f"[dblp] wrote xml={changed[0]} dois={changed[1]} provenance={prov_changed}")
    sc.log(f"[dblp] dtd: {ensure_dtd(False)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
