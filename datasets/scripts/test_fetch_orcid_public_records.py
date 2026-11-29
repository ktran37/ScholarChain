#!/usr/bin/env python3
"""Offline tests for fetch_orcid_public_records.py (no network; a fake transport only).

Run: python3 -I datasets/scripts/test_fetch_orcid_public_records.py

Every network-shaped test passes a fake transport to main(); urllib.request.urlopen and
OpenerDirector.open are also replaced so that a stray real call fails the test. The cache root and
the repository root are temporary directories, so nothing is written under datasets/.cache/ and no
approval record of the real repository is read. The record bodies are SYNTHETIC (iD
9999-0000-0000-0019, placeholder names and organisations); no real ORCID record is used.
"""

from __future__ import annotations

import json
import shutil
import sys
import tempfile
import unittest
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "lib"))
sys.path.insert(0, str(HERE))
import fetch_orcid_public_records as fx  # noqa: E402

OID = "9999-0000-0000-0019"
OID2 = "9999-0000-0000-0027"
REC = "http://www.orcid.org/ns/record"
COM = "http://www.orcid.org/ns/common"


def synthetic_record(orcid: str = OID, root: str = "record:record") -> bytes:
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<{root} path="/{orcid}" xmlns:record="http://www.orcid.org/ns/record" xmlns:common="http://www.orcid.org/ns/common" xmlns:person="http://www.orcid.org/ns/person" xmlns:personal-details="http://www.orcid.org/ns/personal-details" xmlns:other-name="http://www.orcid.org/ns/other-name" xmlns:activities="http://www.orcid.org/ns/activities" xmlns:employment="http://www.orcid.org/ns/employment" xmlns:education="http://www.orcid.org/ns/education" xmlns:work="http://www.orcid.org/ns/work" xmlns:email="http://www.orcid.org/ns/email" xmlns:address="http://www.orcid.org/ns/address" xmlns:keyword="http://www.orcid.org/ns/keyword" xmlns:researcher-url="http://www.orcid.org/ns/researcher-url">
  <common:orcid-identifier><common:uri>https://orcid.org/{orcid}</common:uri><common:path>{orcid}</common:path><common:host>orcid.org</common:host></common:orcid-identifier>
  <person:person path="/{orcid}/person">
    <person:name visibility="public"><personal-details:given-names>Bao</personal-details:given-names><personal-details:family-name>Placeholder</personal-details:family-name><personal-details:credit-name>B. Placeholder</personal-details:credit-name></person:name>
    <other-name:other-names><other-name:other-name><other-name:content>OTHERNAME-SECRET</other-name:content></other-name:other-name></other-name:other-names>
    <email:emails><email:email><email:email>someone@example.invalid</email:email></email:email></email:emails>
    <address:addresses><address:address><address:country>ZZ</address:country></address:address></address:addresses>
    <keyword:keywords><keyword:keyword><keyword:content>KEYWORD-SECRET</keyword:content></keyword:keyword></keyword:keywords>
    <researcher-url:researcher-urls><researcher-url:researcher-url><researcher-url:url>https://example.invalid/home</researcher-url:url></researcher-url:researcher-url></researcher-url:researcher-urls>
  </person:person>
  <activities:activities-summary>
    <activities:educations><activities:affiliation-group><education:education-summary put-code="5"><common:organization><common:name>EDU-SECRET</common:name></common:organization></education:education-summary></activities:affiliation-group></activities:educations>
    <activities:employments><activities:affiliation-group>
      <employment:employment-summary put-code="101"><common:department-name>DEPT-SECRET</common:department-name><common:role-title>ROLE-SECRET</common:role-title><common:start-date><common:year>2018</common:year></common:start-date>
        <common:organization><common:name>Synthetic Institute B</common:name><common:address><common:city>CITY-SECRET</common:city><common:country>US</common:country></common:address></common:organization></employment:employment-summary>
      <employment:employment-summary put-code="102"><common:organization><common:name> </common:name></common:organization></employment:employment-summary>
    </activities:affiliation-group></activities:employments>
    <activities:works><activities:group>
      <work:work-summary put-code="201"><common:source><common:source-name>SOURCE-SECRET</common:source-name></common:source>
        <work:title><common:title>A Synthetic Work</common:title><common:subtitle>SUB-SECRET</common:subtitle></work:title>
        <common:external-ids>
          <common:external-id><common:external-id-type>isbn</common:external-id-type><common:external-id-value>ISBN-SECRET</common:external-id-value><common:external-id-relationship>self</common:external-id-relationship></common:external-id>
          <common:external-id><common:external-id-type>doi</common:external-id-type><common:external-id-value>10.9999/part-of-secret</common:external-id-value><common:external-id-relationship>part-of</common:external-id-relationship></common:external-id>
          <common:external-id><common:external-id-type>doi</common:external-id-type><common:external-id-value>10.9999/synthetic.1</common:external-id-value><common:external-id-relationship>self</common:external-id-relationship></common:external-id>
        </common:external-ids>
        <common:url>https://example.invalid/url-secret</common:url><work:type>journal-article</work:type>
        <common:publication-date><common:year>2020</common:year><common:month>05</common:month></common:publication-date>
        <work:journal-title>Synthetic Journal</work:journal-title>
      </work:work-summary>
    </activities:group></activities:works>
    <activities:fundings><activities:group><common:title>FUNDING-SECRET</common:title></activities:group></activities:fundings>
  </activities:activities-summary>
</{root}>
""".encode("utf-8")


class FakeTransport:
    def __init__(self, answers):
        self.answers = list(answers)
        self.calls = []

    def __call__(self, url, headers, max_bytes):
        self.calls.append((url, dict(headers), max_bytes))
        if not self.answers:
            raise AssertionError("unexpected extra request")
        status, body, ctype = self.answers.pop(0)
        truncated = len(body) > max_bytes
        return status, {"content-type": ctype}, body[:max_bytes], None if status == 200 else "x", truncated


def ok(orcid=OID):
    return (200, synthetic_record(orcid), "application/vnd.orcid+xml;charset=UTF-8")


def no_network(*a, **k):
    raise AssertionError("real network call attempted")


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.cache = self.tmp / "cache" / "orcid"
        self.repo = self.tmp / "repo"
        (self.repo / "docs/agent-runs/phase-17").mkdir(parents=True)
        self.patches = [mock.patch.object(urllib.request, "urlopen", no_network),
                        mock.patch.object(urllib.request.OpenerDirector, "open", no_network)]
        for p in self.patches:
            p.start()
        self.sleeps = []

    def tearDown(self):
        for p in self.patches:
            p.stop()
        shutil.rmtree(self.tmp)

    def approve(self, text=b"approved (synthetic test record)\n"):
        (self.repo / fx.APPROVAL_RECORD).write_bytes(text)

    def run_main(self, argv, transport, ids=None):
        sel = mock.patch.object(fx, "select", lambda s, n: ((ids or [OID])[:n], {"selected": len(ids or [OID])}))
        with sel:
            return fx.main(argv, transport=transport, sleep=self.sleeps.append,
                           cache_root=self.cache, repo_root=self.repo)

    def run_dir(self):
        return self.cache / "real-2026-11-28"

    def ledger(self):
        p = self.run_dir() / "request-ledger.jsonl"
        return [json.loads(x) for x in p.read_text().splitlines()] if p.exists() else []


class IdentifierTests(unittest.TestCase):
    def test_check_digit(self):
        self.assertTrue(fx.valid_orcid("9999-0000-0000-0035"))
        self.assertTrue(fx.valid_orcid("9999-0000-0000-006X"))
        self.assertTrue(fx.valid_orcid(OID))
        self.assertFalse(fx.valid_orcid("9999-0000-0000-0036"))
        self.assertFalse(fx.valid_orcid("9999-0000-0000-003"))
        self.assertFalse(fx.valid_orcid(None))

    def test_normalise(self):
        self.assertEqual(fx.normalise_orcid("https://orcid.org/9999-0000-0000-006x"), "9999-0000-0000-006X")
        self.assertEqual(fx.normalise_orcid("http://www.orcid.org/9999-0000-0000-0035 "), "9999-0000-0000-0035")
        self.assertEqual(fx.normalise_orcid("9999-0000-0000-0035"), "9999-0000-0000-0035")
        self.assertIsNone(fx.normalise_orcid(""))
        self.assertIsNone(fx.normalise_orcid(None))


class SelectionTests(unittest.TestCase):
    """Runs on the COMMITTED samples (pinned by sha256 in the manifest); counts only are asserted."""

    def test_counts_and_order(self):
        ids, counts = fx.select(fx.SAMPLES, fx.HARD_MAX_RECORDS)
        self.assertEqual(counts["per_family"], {"dblp": 54, "openalex": 110, "crossref": 26})
        self.assertEqual(counts["union_distinct_valid"], 138)
        self.assertEqual(counts["in_at_least_2_families"], 35)
        self.assertEqual(counts["in_all_3_families"], 17)
        self.assertEqual(len(ids), 138)
        self.assertEqual(len(set(ids)), 138)
        self.assertTrue(all(fx.valid_orcid(i) for i in ids))
        info = fx.collect(fx.SAMPLES)
        keys = [(-info["membership"][i], i) for i in ids]
        self.assertEqual(keys, sorted(keys))

    def test_deterministic_and_capped(self):
        a, _ = fx.select(fx.SAMPLES, 40)
        b, _ = fx.select(fx.SAMPLES, 40)
        self.assertEqual(a, b)
        self.assertEqual(len(a), 40)
        full, _ = fx.select(fx.SAMPLES, fx.HARD_MAX_RECORDS)
        self.assertEqual(a, full[:40])


class MinimiseTests(unittest.TestCase):
    def test_keeps_parser_fields_and_drops_the_rest(self):
        counters = fx.new_counters()
        data = fx.minimise(fx.parse_record(synthetic_record(), OID), counters)
        text = data.decode("utf-8")
        for secret in ("someone@example.invalid", "OTHERNAME-SECRET", "KEYWORD-SECRET", "example.invalid/home",
                       "EDU-SECRET", "DEPT-SECRET", "ROLE-SECRET", "CITY-SECRET", "SOURCE-SECRET", "SUB-SECRET",
                       "ISBN-SECRET", "part-of-secret", "url-secret", "FUNDING-SECRET", ">ZZ<"):
            self.assertNotIn(secret, text, secret)
        root = ET.fromstring(data)
        self.assertEqual(root.tag, "{%s}record" % REC)
        self.assertEqual(root.get("path"), "/" + OID)
        self.assertEqual(root.find(f"{{{COM}}}orcid-identifier/{{{COM}}}path").text, OID)
        for want in ("Bao", "Placeholder", "B. Placeholder", "Synthetic Institute B", ">US<", "A Synthetic Work",
                     "10.9999/synthetic.1", ">2020<", "Synthetic Journal", 'put-code="201"', 'put-code="101"'):
            self.assertIn(want, text, want)
        self.assertIn('xmlns:record="http://www.orcid.org/ns/record"', text)
        self.assertEqual(counters["employments_kept"], 1)
        self.assertEqual(counters["employments_without_org_name"], 1)
        self.assertEqual(counters["work_summaries_kept"], 1)
        self.assertEqual(counters["work_summaries_with_self_doi"], 1)
        self.assertEqual(counters["dois_dropped_not_self"], 1)
        self.assertEqual(counters["records_with_name"], 1)
        self.assertEqual(counters["person_sections_dropped"], 5)
        self.assertEqual(counters["activity_sections_dropped"], 2)

    def test_hadoop_parser_paths_resolve(self):
        """The local-name paths OrcidXmlLogic reads (modules/hadoop SourceNormalizers.scala)."""
        root = ET.fromstring(fx.minimise(fx.parse_record(synthetic_record(), OID), fx.new_counters()))
        loc = fx._local
        self.assertEqual([loc(c.tag) for c in root], ["orcid-identifier", "person", "activities-summary"])
        name = next(d for d in root.iter() if loc(d.tag) == "name" and fx._child(d, "family-name") is not None)
        self.assertEqual(fx._child(name, "given-names").text, "Bao")
        ws = next(d for d in root.iter() if loc(d.tag) == "work-summary")
        self.assertEqual(fx._child(fx._child(ws, "title"), "title").text, "A Synthetic Work")
        self.assertEqual(fx._child(fx._child(ws, "publication-date"), "year").text, "2020")
        self.assertEqual(fx._child(ws, "journal-title").text, "Synthetic Journal")
        org = next(d for d in root.iter() if loc(d.tag) == "organization")
        self.assertEqual(fx._child(fx._child(org, "address"), "country").text, "US")

    def test_shape_refusals(self):
        with self.assertRaises(fx.Stop):
            fx.parse_record(synthetic_record(root="person:person"), OID)
        with self.assertRaises(fx.Stop):
            fx.parse_record(synthetic_record(), OID2)
        with self.assertRaises(fx.Stop):
            fx.parse_record(b'<?xml version="1.0"?><!DOCTYPE r [<!ENTITY a "b">]><r/>', OID)
        with self.assertRaises(fx.Stop):
            fx.parse_record(b"<not-closed>", OID)


class OfflineModeTests(Base):
    def test_dry_run_sends_nothing_and_writes_nothing(self):
        t = FakeTransport([])
        self.assertEqual(fx.main(["--dry-run"], transport=t, cache_root=self.cache, repo_root=self.repo), 0)
        self.assertEqual(t.calls, [])
        self.assertFalse(self.cache.exists())

    def test_select_writes_only_under_cache(self):
        t = FakeTransport([])
        self.assertEqual(fx.main(["--select", "--max-records", "10"], transport=t,
                                 cache_root=self.cache, repo_root=self.repo), 0)
        self.assertEqual(t.calls, [])
        files = list(self.cache.rglob("*"))
        self.assertEqual(len([f for f in files if f.is_file()]), 1)
        sel = json.loads(next(f for f in files if f.is_file()).read_text())
        self.assertEqual(len(sel["selected_orcids"]), 10)

    def test_bounds_refused(self):
        t = FakeTransport([])
        for argv in (["--dry-run", "--max-records", str(fx.HARD_MAX_RECORDS + 1)],
                     ["--dry-run", "--max-records", "0"],
                     ["--dry-run", "--max-response-bytes", str(fx.HARD_MAX_RESPONSE_BYTES + 1)],
                     ["--dry-run", "--max-total-bytes", str(fx.HARD_MAX_TOTAL_BYTES + 1)]):
            self.assertEqual(fx.main(argv, transport=t, cache_root=self.cache, repo_root=self.repo), 2, argv)
        self.assertEqual(t.calls, [])


class ApprovalTests(Base):
    def test_no_approval_flag_refuses_without_request(self):
        t = FakeTransport([ok()])
        self.assertEqual(self.run_main(["--run-date", "2026-11-28"], t), 3)
        self.assertEqual(t.calls, [])
        self.assertFalse(self.cache.exists())

    def test_missing_record_file_refuses(self):
        t = FakeTransport([ok()])
        self.assertEqual(self.run_main(["--run-date", "2026-11-28", "--approval-record", fx.APPROVAL_RECORD], t), 3)
        self.assertEqual(t.calls, [])

    def test_other_path_refused(self):
        self.approve()
        other = "docs/agent-runs/phase-17/approval-orcid.md"
        (self.repo / other).write_text("x")
        t = FakeTransport([ok()])
        self.assertEqual(self.run_main(["--run-date", "2026-11-28", "--approval-record", other], t), 3)
        self.assertEqual(t.calls, [])


class FetchTests(Base):
    ARGV = ["--run-date", "2026-11-28", "--approval-record", fx.APPROVAL_RECORD]

    def test_happy_path(self):
        self.approve()
        t = FakeTransport([ok(OID), (404, b"", "application/xml"), ok(OID2)])
        self.assertEqual(self.run_main(self.ARGV, t, ids=[OID, "9999-0000-0000-0035", OID2]), 0)
        self.assertEqual([c[0] for c in t.calls], [fx.API_BASE + i + "/record" for i in (OID, "9999-0000-0000-0035", OID2)])
        hdrs = t.calls[0][1]
        self.assertEqual(hdrs["Accept"], fx.ACCEPT)
        self.assertNotIn("Authorization", hdrs)
        self.assertEqual(self.sleeps, [fx.PAUSE_SECONDS, fx.PAUSE_SECONDS])
        rd = self.run_dir()
        self.assertTrue((rd / "records" / f"orcid-real-{OID}.xml").is_file())
        self.assertTrue((rd / "records" / f"orcid-real-{OID2}.xml").is_file())
        self.assertEqual(sorted(p.name for p in rd.iterdir()),
                         ["attempt.json", "provenance.json", "records", "request-ledger.jsonl", "selection.json", "summary-counts.json"])
        prov = json.loads((rd / "provenance.json").read_text())
        self.assertEqual(prov["approval_record_sha256"], fx.sc.sha256_file(self.repo / fx.APPROVAL_RECORD))
        self.assertEqual(prov["counters"]["records_ok"], 2)
        self.assertEqual(prov["counters"]["records_unavailable"], 1)
        self.assertEqual(prov["counters"]["requests_sent"], 3)
        self.assertEqual(prov["status"], "complete")
        f = prov["files"][fx.sc.rel(rd / "records" / f"orcid-real-{OID}.xml")]
        self.assertEqual(f["response_body_sha256"], fx.sc.sha256_bytes(synthetic_record(OID)))
        self.assertEqual(f["sha256"], fx.sc.sha256_file(rd / "records" / f"orcid-real-{OID}.xml"))
        led = self.ledger()
        self.assertEqual([r["outcome"] for r in led], ["kept", "unavailable", "kept"])
        self.assertTrue(all(r["label"] == "NETWORK" for r in led))
        summary = (rd / "summary-counts.json").read_text()
        for leak in (OID, OID2, "9999-0000-0000-0035", "Placeholder", "Synthetic Institute"):
            self.assertNotIn(leak, summary)

    def test_429_and_503_stop_without_retry(self):
        for status in (429, 503):
            with self.subTest(status=status):
                self.tearDown(); self.setUp(); self.approve()
                t = FakeTransport([(status, b"slow down", "text/plain"), ok(OID2)])
                self.assertEqual(self.run_main(self.ARGV, t, ids=[OID, OID2]), 3)
                self.assertEqual(len(t.calls), 1)
                led = self.ledger()
                self.assertEqual(len(led), 1)
                self.assertEqual(led[0]["outcome"], "stop S-THROTTLE")
                prov = json.loads((self.run_dir() / "provenance.json").read_text())
                self.assertTrue(prov["status"].startswith("stopped S-THROTTLE"))

    def test_redirect_stops(self):
        self.approve()
        t = FakeTransport([(302, b"", "text/html"), ok(OID2)])
        self.assertEqual(self.run_main(self.ARGV, t, ids=[OID, OID2]), 3)
        self.assertEqual(len(t.calls), 1)
        self.assertEqual(self.ledger()[0]["outcome"], "stop S-REDIRECT")

    def test_other_status_and_bad_shapes_stop(self):
        cases = [((500, b"", "text/plain"), "S-STATUS"),
                 ((200, b"{}", "application/json"), "S-SHAPE"),
                 ((200, synthetic_record(OID2), "application/xml"), "S-SHAPE"),
                 ((200, b'<!DOCTYPE x [<!ENTITY a "b">]><x/>', "application/xml"), "S-XML")]
        for answer, code in cases:
            with self.subTest(code=code, answer=answer[0]):
                self.tearDown(); self.setUp(); self.approve()
                t = FakeTransport([answer, ok(OID2)])
                self.assertEqual(self.run_main(self.ARGV, t, ids=[OID, OID2]), 3)
                self.assertEqual(len(t.calls), 1)
                self.assertEqual(self.ledger()[0]["outcome"], f"stop {code}")
                self.assertEqual(list((self.run_dir() / "records").iterdir()), [])

    def test_response_cap_stops(self):
        self.approve()
        t = FakeTransport([ok(OID)])
        argv = self.ARGV + ["--max-response-bytes", "100"]
        self.assertEqual(self.run_main(argv, t, ids=[OID]), 3)
        self.assertEqual(t.calls[0][2], 100)
        self.assertEqual(self.ledger()[0]["outcome"], "stop S-CAP")

    def test_total_cap_stops_before_next_request(self):
        self.approve()
        size = len(synthetic_record(OID))
        t = FakeTransport([ok(OID), ok(OID2)])
        argv = self.ARGV + ["--max-total-bytes", str(size)]
        self.assertEqual(self.run_main(argv, t, ids=[OID, OID2]), 3)
        self.assertEqual(len(t.calls), 1)

    def test_existing_run_dir_refused(self):
        self.approve()
        self.run_dir().mkdir(parents=True)
        t = FakeTransport([ok()])
        self.assertEqual(self.run_main(self.ARGV, t), 3)
        self.assertEqual(t.calls, [])


OID0 = "9999-0000-0000-0000"
OID3 = "9999-0000-0000-0035"


def tree_snapshot(root: Path):
    return {str(p.relative_to(root)): (p.read_bytes() if p.is_file() else None, p.stat().st_mtime_ns)
            for p in sorted(root.rglob("*"))}


class ResumeTests(Base):
    """A first run over [OID0, OID, OID2, OID3] keeps OID0 and stops S-CAP on OID (truncated);
    OID2 and OID3 are never requested. The resume run must request OID, OID2, OID3 in that order."""

    SEL = [OID0, OID, OID2, OID3]
    FIRST = ["--run-date", "2026-11-28", "--approval-record", fx.APPROVAL_RECORD, "--max-records", "4"]

    def resume_argv(self, record=None, extra=()):
        argv = ["--run-date", "2026-11-29", "--resume-from", str(self.run_dir()), "--max-records", "4",
                "--max-response-bytes", "16777216", "--max-total-bytes", "67108864"]
        if record is not None:
            argv += ["--approval-record", record]
        return argv + list(extra)

    def approve_r2(self):
        (self.repo / fx.APPROVAL_RECORD_RESUME).write_bytes(b"approved resume (synthetic test record)\n")

    def make_prior(self):
        self.approve()
        small = len(synthetic_record(OID0)) + 10
        big = (200, synthetic_record(OID) + b" " * 200, "application/vnd.orcid+xml")
        t = FakeTransport([ok(OID0), big])
        self.assertEqual(self.run_main(self.FIRST + ["--max-response-bytes", str(small)], t, ids=self.SEL), 3)
        self.assertEqual(len(t.calls), 2)
        self.assertEqual([r["outcome"] for r in self.ledger()], ["kept", "stop S-CAP"])

    def r2(self):
        return self.cache / "real-2026-11-28-r2"

    def test_resume_requests_only_missing_in_order_and_leaves_prior_untouched(self):
        self.make_prior()
        before = tree_snapshot(self.run_dir())
        self.approve_r2()
        t = FakeTransport([ok(OID), ok(OID2), ok(OID3)])
        self.assertEqual(self.run_main(self.resume_argv(fx.APPROVAL_RECORD_RESUME), t, ids=self.SEL), 0)
        self.assertEqual([c[0] for c in t.calls], [fx.API_BASE + i + "/record" for i in (OID, OID2, OID3)])
        self.assertTrue(all(c[2] == 16777216 for c in t.calls))
        self.assertEqual(tree_snapshot(self.run_dir()), before)
        rd = self.r2()
        self.assertEqual(sorted(p.name for p in (rd / "records").iterdir()),
                         sorted(f"orcid-real-{i}.xml" for i in (OID, OID2, OID3)))
        prov = json.loads((rd / "provenance.json").read_text())
        self.assertEqual(prov["approval_record"], fx.APPROVAL_RECORD_RESUME)
        self.assertEqual(prov["approval_record_sha256"], fx.sc.sha256_file(self.repo / fx.APPROVAL_RECORD_RESUME))
        self.assertEqual(prov["resume"]["prior_provenance_sha256"], fx.sc.sha256_file(self.run_dir() / "provenance.json"))
        self.assertEqual(prov["resume"]["prior_records_already_written"], 1)
        self.assertEqual(prov["resume"]["requested_in_this_run"], 3)
        self.assertEqual(prov["counters"]["records_ok"], 3)
        self.assertEqual(prov["status"], "complete")
        led = [json.loads(x) for x in (rd / "request-ledger.jsonl").read_text().splitlines()]
        self.assertEqual([r["seq"] for r in led], [1, 2, 3])
        summary = (rd / "summary-counts.json").read_text()
        self.assertIn('"prior_run_dir_name": "real-2026-11-28"', summary)
        for leak in (OID0, OID, OID2, OID3, "Placeholder"):
            self.assertNotIn(leak, summary)

    def test_resume_dry_run_sends_nothing(self):
        self.make_prior()
        t = FakeTransport([])
        self.assertEqual(self.run_main(self.resume_argv(None, ["--dry-run"]), t, ids=self.SEL), 0)
        self.assertEqual(t.calls, [])
        self.assertFalse(self.r2().exists())

    def test_resume_refused_without_or_with_wrong_record(self):
        self.make_prior()
        self.approve_r2()
        for record in (None, fx.APPROVAL_RECORD, "docs/agent-runs/phase-17/other.md"):
            with self.subTest(record=record):
                t = FakeTransport([ok(OID)])
                self.assertEqual(self.run_main(self.resume_argv(record), t, ids=self.SEL), 3)
                self.assertEqual(t.calls, [])
                self.assertFalse(self.r2().exists())

    def test_resume_refused_when_r2_record_missing(self):
        self.make_prior()
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.resume_argv(fx.APPROVAL_RECORD_RESUME), t, ids=self.SEL), 3)
        self.assertEqual(t.calls, [])

    def test_normal_run_refuses_r2_record(self):
        self.approve_r2()
        t = FakeTransport([ok(OID)])
        argv = ["--run-date", "2026-11-30", "--approval-record", fx.APPROVAL_RECORD_RESUME]
        self.assertEqual(self.run_main(argv, t), 3)
        self.assertEqual(t.calls, [])

    def test_resume_refused_when_new_dir_exists(self):
        self.make_prior()
        self.approve_r2()
        self.r2().mkdir()
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.resume_argv(fx.APPROVAL_RECORD_RESUME), t, ids=self.SEL), 3)
        self.assertEqual(t.calls, [])

    def test_resume_refused_on_selection_mismatch_or_tamper(self):
        self.make_prior()
        self.approve_r2()
        t = FakeTransport([ok(OID)])
        # a different N gives a different selection
        argv = self.resume_argv(fx.APPROVAL_RECORD_RESUME)
        argv[argv.index("--max-records") + 1] = "3"
        self.assertEqual(self.run_main(argv, t, ids=self.SEL), 3)
        # a tampered prior record file
        rec = self.run_dir() / "records" / f"orcid-real-{OID0}.xml"
        rec.write_bytes(rec.read_bytes() + b" ")
        self.assertEqual(self.run_main(self.resume_argv(fx.APPROVAL_RECORD_RESUME), t, ids=self.SEL), 3)
        self.assertEqual(t.calls, [])
        self.assertFalse(self.r2().exists())

    def test_resume_from_outside_cache_refused(self):
        self.approve_r2()
        outside = self.tmp / "real-2026-11-28"
        outside.mkdir()
        t = FakeTransport([ok(OID)])
        argv = ["--resume-from", str(outside), "--approval-record", fx.APPROVAL_RECORD_RESUME]
        self.assertEqual(self.run_main(argv, t), 3)
        self.assertEqual(t.calls, [])

    def test_16_mib_cap_accepted_and_above_refused(self):
        self.assertEqual(fx.HARD_MAX_RESPONSE_BYTES, 16777216)
        t = FakeTransport([])
        self.assertEqual(fx.main(["--dry-run", "--max-response-bytes", "16777216"], transport=t,
                                 cache_root=self.cache, repo_root=self.repo), 0)
        self.assertEqual(fx.main(["--dry-run", "--max-response-bytes", "16777217"], transport=t,
                                 cache_root=self.cache, repo_root=self.repo), 2)
        self.assertEqual(t.calls, [])
        self.assertEqual(fx.DEFAULT_MAX_RESPONSE_BYTES, 4194304)


class GateTests(Base):
    """Rule 04g: one run per record, and caps bound to the record's approved values."""

    def normal(self, date, extra=()):
        return ["--run-date", date, "--approval-record", fx.APPROVAL_RECORD] + list(extra)

    def test_second_normal_run_under_same_record_refused(self):
        self.approve()
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-11-28"), t), 0)
        t2 = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-11-30"), t2), 3)
        self.assertEqual(t2.calls, [])
        self.assertFalse((self.cache / "real-2026-11-30").exists())

    def test_attempt_marker_alone_blocks_a_second_run(self):
        """A run that died before writing provenance.json still uses up the record."""
        self.approve()
        crashed = self.cache / "real-2026-11-27"
        crashed.mkdir(parents=True)
        (crashed / fx.ATTEMPT_MARKER).write_text(json.dumps(
            {"approval_record_sha256": fx.sc.sha256_file(self.repo / fx.APPROVAL_RECORD)}))
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-11-28"), t), 3)
        self.assertEqual(t.calls, [])

    def test_attempt_marker_written_before_first_request(self):
        self.approve()
        seen = []

        def transport(url, headers, max_bytes):
            seen.append((self.run_dir() / fx.ATTEMPT_MARKER).is_file())
            return 503, {}, b"", "x", False

        self.assertEqual(self.run_main(self.normal("2026-11-28"), transport), 3)
        self.assertEqual(seen, [True])

    def test_other_record_sha_does_not_block(self):
        self.approve()
        other = self.cache / "real-2026-11-01"
        other.mkdir(parents=True)
        (other / "provenance.json").write_text(json.dumps({"approval_record_sha256": "0" * 64}))
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-11-28"), t), 0)

    def test_unreadable_provenance_refuses(self):
        self.approve()
        bad = self.cache / "real-2026-11-01"
        bad.mkdir(parents=True)
        (bad / "provenance.json").write_text("{not json")
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-11-28"), t), 3)
        self.assertEqual(t.calls, [])

    def test_real_first_run_blocks_a_second_normal_run(self):
        """Uses a TEMP copy: only the approval_record_sha256 of the real run's provenance is copied
        (no iD or name), and the committed approval record is copied into the temp repository."""
        real_prov = fx.CACHE_ROOT / "real-2026-11-28" / "provenance.json"
        real_record = fx.sc.REPO_ROOT / fx.APPROVAL_RECORD
        if not real_prov.is_file() or not real_record.is_file():
            self.skipTest("real 2026-11-28 run or its approval record is not present in this checkout")
        used = json.loads(real_prov.read_text(encoding="utf-8"))["approval_record_sha256"]
        shutil.copyfile(real_record, self.repo / fx.APPROVAL_RECORD)
        self.assertEqual(fx.sc.sha256_file(self.repo / fx.APPROVAL_RECORD), used)
        copy = self.cache / "real-2026-11-28"
        copy.mkdir(parents=True)
        (copy / "provenance.json").write_text(json.dumps({"approval_record_sha256": used}))
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(self.normal("2026-12-01"), t), 3)
        self.assertEqual(t.calls, [])
        self.assertFalse((self.cache / "real-2026-12-01").exists())

    def test_first_record_caps_bound(self):
        self.approve()
        for extra in (["--max-response-bytes", "4194305"], ["--max-total-bytes", "50331649"],
                      ["--max-records", "139"]):
            with self.subTest(extra=extra):
                t = FakeTransport([ok(OID)])
                self.assertEqual(self.run_main(self.normal("2026-11-28", extra), t), 3)
                self.assertEqual(t.calls, [])
                self.assertFalse(self.run_dir().exists())
        t = FakeTransport([ok(OID)])
        argv = self.normal("2026-11-28", ["--max-response-bytes", "4194304", "--max-total-bytes", "50331648"])
        self.assertEqual(self.run_main(argv, t), 0)
        self.assertEqual(t.calls[0][2], 4194304)

    def test_r2_caps_bound_and_r2_used_once(self):
        self.approve()
        prior = FakeTransport([ok(OID0)])
        sel = [OID0, OID]
        self.assertEqual(self.run_main(self.normal("2026-11-28", ["--max-records", "2"]),
                                       FakeTransport([ok(OID0), ok(OID)]), ids=sel), 0)
        (self.repo / fx.APPROVAL_RECORD_RESUME).write_bytes(b"r2 (synthetic test record)\n")
        base = ["--resume-from", str(self.run_dir()), "--max-records", "2",
                "--approval-record", fx.APPROVAL_RECORD_RESUME]
        t = FakeTransport([ok(OID)])
        self.assertEqual(self.run_main(base + ["--max-response-bytes", "16777217"], t, ids=sel), 2)
        self.assertEqual(self.run_main(base + ["--max-total-bytes", "67108865"], t, ids=sel), 2)
        self.assertEqual(t.calls, [])
        self.assertEqual(prior.calls, [])
        # nothing is missing in the prior run, so the resume sends no request but uses the record
        self.assertEqual(self.run_main(base + ["--max-response-bytes", "16777216"], t, ids=sel), 0)
        self.assertEqual(t.calls, [])
        # a second resume under the same r2 record is refused even into another directory name
        shutil.rmtree(self.cache / "real-2026-11-28-r2")
        (self.cache / "real-2026-11-29").mkdir()
        (self.cache / "real-2026-11-29" / fx.ATTEMPT_MARKER).write_text(json.dumps(
            {"approval_record_sha256": fx.sc.sha256_file(self.repo / fx.APPROVAL_RECORD_RESUME)}))
        self.assertEqual(self.run_main(base, t, ids=sel), 3)
        self.assertEqual(t.calls, [])


class NetworkErrorTests(Base):
    def test_network_error_stops_with_s_status(self):
        self.approve()
        calls = []

        def transport(url, headers, max_bytes):
            calls.append(url)
            return None, {}, b"", "URLError", False

        argv = ["--run-date", "2026-11-28", "--approval-record", fx.APPROVAL_RECORD]
        self.assertEqual(self.run_main(argv, transport, ids=[OID, OID2]), 3)
        self.assertEqual(len(calls), 1)
        led = self.ledger()
        self.assertEqual(len(led), 1)
        self.assertIsNone(led[0]["status"])
        self.assertEqual(led[0]["outcome"], "stop S-STATUS")
        prov = json.loads((self.run_dir() / "provenance.json").read_text())
        self.assertTrue(prov["status"].startswith("stopped S-STATUS"))


class TransportTests(unittest.TestCase):
    def test_no_redirect_handler(self):
        h = fx.NoRedirect()
        self.assertIsNone(h.redirect_request(None, None, 302, "Found", {}, "https://elsewhere.invalid/"))

    def test_default_caps_within_validator_ceilings(self):
        self.assertLessEqual(fx.DEFAULT_MAX_RECORDS, 100)
        self.assertLessEqual(fx.DEFAULT_MAX_RESPONSE_BYTES, 16 * 1024 * 1024)
        self.assertLessEqual(fx.DEFAULT_MAX_TOTAL_BYTES, 16 * 1024 * 1024)
        self.assertTrue(fx.API_BASE.startswith("https://pub.orcid.org/v3.0/"))


if __name__ == "__main__":
    unittest.main(verbosity=2)
