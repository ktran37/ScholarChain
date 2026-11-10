#!/usr/bin/env python3
"""Offline tests for fetch_expansion_sample.commit and the cache checks (no network).

Run: python3 -I datasets/scripts/test_expansion_commit.py

Every test runs on TEMPORARY COPIES of the committed JSONL and sidecar, of the selection log, of
the request ledger and of the record cache. The module globals that name those paths are pointed at
the copies for the duration of the test and restored afterwards, so no test ever replaces a
committed file or writes to the real cache or ledger.

* A mismatch between the request ledger and the cached meta (sha256, bytes, URL, timestamp) stops
  the commit with exit code 2 and leaves the copied committed files byte-identical.
* A cached body that does not match its meta, or a 200 meta with no body, stops with exit code 2.
* A selection log that does not match the pin in the committed sidecar stops with exit code 2.
* Record content is built from the verified cached body, not from the selection log.
* A failure of the sidecar replace leaves the data file restored to its previous bytes.
"""

from __future__ import annotations

import hashlib
import json
import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE / "lib"))
sys.path.insert(0, str(HERE))
import expansion_ledger as led  # noqa: E402
import fetch_expansion_sample as fx  # noqa: E402

COMMITTED_JSONL_SHA256 = "c09dec1bd8ee5f13477b6e903cac856b936215eae4b49874299da296c048dd59"


class ExpansionTestBase(unittest.TestCase):
    """Points every path the commit reads or writes at temporary copies. Each restoration is
    registered with addCleanup right after its patch, so it runs even if setUp fails later."""

    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="expansion-test-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)

        self.real_replace = os.replace
        self.addCleanup(setattr, os, "replace", self.real_replace)

        saved_out, saved_prov = fx.CROSSREF_OUT, fx.CROSSREF_PROV
        committed = self.tmp / "committed"
        committed.mkdir()
        self.out_copy = committed / saved_out.name
        self.prov_copy = committed / saved_prov.name
        shutil.copyfile(saved_out, self.out_copy)
        shutil.copyfile(saved_prov, self.prov_copy)
        fx.CROSSREF_OUT = self.out_copy
        self.addCleanup(setattr, fx, "CROSSREF_OUT", saved_out)
        fx.CROSSREF_PROV = self.prov_copy
        self.addCleanup(setattr, fx, "CROSSREF_PROV", saved_prov)

        saved_log = fx.SELECTION_LOG
        self.log_copy = self.tmp / "selection-log.json"
        shutil.copyfile(saved_log, self.log_copy)
        fx.SELECTION_LOG = self.log_copy
        self.addCleanup(setattr, fx, "SELECTION_LOG", saved_log)

        saved_records = fx.RECORDS_DIR
        self.records_copy = self.tmp / "records"
        shutil.copytree(saved_records, self.records_copy)
        fx.RECORDS_DIR = self.records_copy
        self.addCleanup(setattr, fx, "RECORDS_DIR", saved_records)

        saved_ledger = led.LEDGER
        self.ledger_copy = self.tmp / "ledger.jsonl"
        shutil.copyfile(saved_ledger, self.ledger_copy)
        led.LEDGER = self.ledger_copy
        self.addCleanup(setattr, led, "LEDGER", saved_ledger)

        self.jsonl_before = self.out_copy.read_bytes()
        self.prov_before = self.prov_copy.read_bytes()
        self.sel = json.loads(self.log_copy.read_text(encoding="utf-8"))
        self.list_seq = self.sel["list_page_meta"][0]["seq"]
        self.record_seq = self.sel["accepted"][0]["notice"]["meta"]["seq"]
        self.first_doi = self.sel["accepted"][0]["notice"]["doi"]

    def assertCommittedUnchanged(self) -> None:
        self.assertEqual(self.out_copy.read_bytes(), self.jsonl_before, "committed JSONL changed")
        self.assertEqual(self.prov_copy.read_bytes(), self.prov_before, "provenance sidecar changed")

    def assertCommitExits2(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            fx.commit()
        self.assertEqual(ctx.exception.code, 2)
        self.assertCommittedUnchanged()

    def _ledger_with(self, seq: int, field: str, value) -> None:
        rows = [json.loads(line) for line in self.ledger_copy.read_text(encoding="utf-8").splitlines()
                if line.strip()]
        hit = [r for r in rows if r["seq"] == seq]
        self.assertEqual(len(hit), 1, f"ledger must hold exactly one row seq {seq}")
        hit[0][field] = value
        self.ledger_copy.write_text(
            "".join(json.dumps(r, sort_keys=True, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")


class LedgerMismatchTests(ExpansionTestBase):
    def test_sha_mismatch_on_committed_record_stops_before_write(self) -> None:
        self._ledger_with(self.record_seq, "sha256", "0" * 64)
        self.assertCommitExits2()

    def test_bytes_mismatch_on_committed_record_stops_before_write(self) -> None:
        self._ledger_with(self.record_seq, "bytes", 1)
        self.assertCommitExits2()

    def test_url_mismatch_on_committed_record_stops_before_write(self) -> None:
        self._ledger_with(self.record_seq, "url", "https://api.crossref.org/works/x")
        self.assertCommitExits2()

    def test_timestamp_mismatch_on_list_page_stops_before_write(self) -> None:
        self._ledger_with(self.list_seq, "retrieved_at_utc", "2000-01-01T00:00:00Z")
        self.assertCommitExits2()

    def test_sha_mismatch_on_list_page_stops_before_write(self) -> None:
        self._ledger_with(self.list_seq, "sha256", "1" * 64)
        self.assertCommitExits2()


class SelectionLogAndCacheTests(ExpansionTestBase):
    def test_altered_selection_log_fails_the_pin_and_exits_2(self) -> None:
        self.sel["accepted"][0]["notice"]["message"]["title"] = ["tampered"]
        self.log_copy.write_text(json.dumps(self.sel, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        self.assertCommitExits2()

    def test_record_content_comes_from_verified_cached_body_not_the_log(self) -> None:
        # Tamper the log's message AND re-pin the sidecar to the tampered log hash, so the pin
        # passes. The committed records must still come from the verified cached bodies, so the
        # JSONL bytes stay identical to the committed file.
        self.sel["accepted"][0]["notice"]["message"]["title"] = ["tampered in the log only"]
        self.log_copy.write_text(json.dumps(self.sel, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        new_sha = hashlib.sha256(self.log_copy.read_bytes()).hexdigest()
        prov = json.loads(self.prov_copy.read_text(encoding="utf-8"))
        prov["selection_log_sha256"] = new_sha
        self.prov_copy.write_text(json.dumps(prov, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        self.assertEqual(fx.commit(), 0)
        self.assertEqual(hashlib.sha256(self.out_copy.read_bytes()).hexdigest(), COMMITTED_JSONL_SHA256)

    def test_cached_body_mismatch_in_commit_stops_with_exit_2(self) -> None:
        body_path, _ = fx._cache_paths("crossref-work", self.first_doi.lower())
        (self.records_copy / body_path.name).write_bytes(body_path.read_bytes() + b" ")
        self.assertCommitExits2()

    def test_cached_get_rehashes_cached_body_and_exits_2_on_mismatch(self) -> None:
        body_path, _ = fx._cache_paths("crossref-work", self.first_doi.lower())
        (self.records_copy / body_path.name).write_bytes(b"tampered")
        with self.assertRaises(SystemExit) as ctx:
            fx.cached_get("crossref-work", self.first_doi.lower(), "https://api.crossref.org/works/x", "B", "t")
        self.assertEqual(ctx.exception.code, 2)

    def test_200_meta_with_missing_body_exits_2(self) -> None:
        body_path, _ = fx._cache_paths("crossref-work", self.first_doi.lower())
        (self.records_copy / body_path.name).unlink()
        with self.assertRaises(SystemExit) as ctx:
            fx.cached_get("crossref-work", self.first_doi.lower(), "https://api.crossref.org/works/x", "B", "t")
        self.assertEqual(ctx.exception.code, 2)


class TwoFileWriteTests(ExpansionTestBase):
    def _fail_sidecar_replace(self) -> None:
        real = self.real_replace
        prov_name = fx.CROSSREF_PROV.name

        def fake_replace(src, dst):
            if Path(dst).name == prov_name:
                raise OSError("injected failure during the sidecar replace")
            return real(src, dst)

        os.replace = fake_replace

    def test_second_write_failure_leaves_committed_copies_byte_identical(self) -> None:
        self._fail_sidecar_replace()
        with self.assertRaises(OSError):
            fx.commit()
        os.replace = self.real_replace
        self.assertCommittedUnchanged()

    def test_second_write_failure_restores_previous_data_bytes(self) -> None:
        rehearsal = self.tmp / "rehearsal"
        rehearsal.mkdir()
        old_data = b'{"old":"data"}\n'
        old_prov = b'{"old":"sidecar"}\n'
        (rehearsal / fx.CROSSREF_OUT.name).write_bytes(old_data)
        (rehearsal / fx.CROSSREF_PROV.name).write_bytes(old_prov)
        self._fail_sidecar_replace()
        with self.assertRaises(OSError):
            fx.commit(rehearsal)
        os.replace = self.real_replace
        self.assertEqual((rehearsal / fx.CROSSREF_OUT.name).read_bytes(), old_data)
        self.assertEqual((rehearsal / fx.CROSSREF_PROV.name).read_bytes(), old_prov)
        self.assertEqual(sorted(p.name for p in rehearsal.iterdir()),
                         sorted([fx.CROSSREF_OUT.name, fx.CROSSREF_PROV.name]))


class RehearsalTests(ExpansionTestBase):
    def test_rehearsal_reproduces_committed_jsonl_and_writes_basis(self) -> None:
        rehearsal = self.tmp / "rehearsal"
        rehearsal.mkdir()
        self.assertEqual(fx.commit(rehearsal), 0)
        data = (rehearsal / fx.CROSSREF_OUT.name).read_bytes()
        self.assertEqual(hashlib.sha256(data).hexdigest(), COMMITTED_JSONL_SHA256)
        prov = json.loads((rehearsal / fx.CROSSREF_PROV.name).read_text(encoding="utf-8"))
        basis = prov["retrieval_window_basis"]
        self.assertEqual(basis["list_page_ledger_seqs"], [self.list_seq, self.list_seq + 1])
        self.assertEqual(len(basis["committed_record_ledger_seqs"]), 30)
        self.assertCommittedUnchanged()


if __name__ == "__main__":
    unittest.main(verbosity=2)
