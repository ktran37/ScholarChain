"""er_field_compare.py (p16-er-fields/1): equal, masked field, differing field, reordered line,
missing file, failed checksum (P16-WO-03c). Synthetic trees in temporary directories only."""

import copy
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
import p16lib as L

SCRIPT = os.path.join(helpers.SUITE, "er_field_compare.py")
P0, RUN = "target/p0", "target/replay-run"
ROOTS = {"P0": (P0, "run-p"), "replay-1": (RUN + "/replay-1", "run-r1"), "replay-2": (RUN + "/replay-2", "run-r2")}
DEC = "decisions/task=WORK/outcome=REJECTED/decisions.jsonl"


def decision(i, run):
    return {"decisionId": "rd-%d" % i, "score": 0.5, "evidence": [{"feature": "year", "value": 1}], "runId": run,
            "provenance": {"runId": run, "sourceVersion": "sha256:" + run, "inputPath": "phase4:/somewhere/" + run,
                           "ruleVersion": "r/1"}}


class ErFieldCompare(unittest.TestCase):
    def setUp(self):
        self.root = os.path.realpath(tempfile.mkdtemp(prefix="p16-erf-"))
        self.files = {}
        for side, (_, run) in ROOTS.items():
            self.files[side] = {
                DEC: [decision(i, run) for i in range(4)],
                "overflow/overflow-input.jsonl": [{"task": "WORK", "pairId": "p%d" % i, "reason": "x"} for i in range(2)],
                "manifest.json": {"runId": run, "input": {"lines": 4, "path": "/somewhere/" + run},
                                  "outputs": [{"path": DEC, "sha256": run}, {"path": "o", "sha256": "same"}]}}

    def tearDown(self):
        helpers.make_writable(self.root)
        shutil.rmtree(self.root)

    def seal(self, top):
        base, lines = os.path.join(self.root, top), []
        for dp, _, fns in os.walk(base):
            for fn in fns:
                p = os.path.join(dp, fn)
                lines.append("%s  ./%s\n" % (L.sha256_file(p), os.path.relpath(p, base)))
        with open(os.path.join(base, "SHA256SUMS"), "w", encoding="utf-8") as fh:
            fh.write("".join(sorted(lines)))

    def write(self):
        for side, (top, run) in ROOTS.items():
            for rel, body in self.files[side].items():
                p = os.path.join(self.root, top, "er", "raw", run, rel)
                os.makedirs(os.path.dirname(p), exist_ok=True)
                with open(p, "w", encoding="utf-8") as fh:
                    if rel.endswith(".jsonl"):
                        fh.write("".join(json.dumps(x) + "\n" for x in body))
                    else:
                        json.dump(body, fh)
        self.seal(P0)
        self.seal(RUN)

    def run_it(self, want=0, p0_sha=None):
        sha = {t: L.sha256_file(os.path.join(self.root, t, "SHA256SUMS")) for t in (P0, RUN)}
        out = os.path.join(self.root, "target", "out")
        p = subprocess.run([sys.executable, "-I", "-B", SCRIPT, "--root", self.root, "--p0", P0,
                            "--p0-sums-sha256", p0_sha or sha[P0], "--replay-run", RUN,
                            "--replay-sums-sha256", sha[RUN], "--out", "target/out"], capture_output=True, text=True)
        self.assertEqual(p.returncode, want, p.stdout + p.stderr)
        if want:
            self.assertFalse(os.path.exists(out))
            return p.stderr
        self.assertEqual(sorted(os.listdir(out)), ["SHA256SUMS", "er-field-compare.json"])
        with open(os.path.join(out, "er-field-compare.json"), encoding="utf-8") as fh:
            self.text = fh.read()
        self.assertNotIn(self.root, self.text)
        self.assertNotIn("/somewhere/", self.text)
        return json.loads(self.text)

    def pair(self, res, name):
        return res["pairs"][name]

    def test_only_the_named_fields_differ(self):
        self.write()
        res = self.run_it()
        self.assertEqual((res["rule"], res["postHoc"]), ("p16-er-fields/1", True))
        self.assertEqual(sorted(res["pairs"]), ["P0/replay-1", "P0/replay-2", "replay-1/replay-2"])
        for name, pr in res["pairs"].items():
            d = pr["files"][DEC]
            self.assertEqual((d["linesA"], d["linesB"], d["linesEqualRaw"], d["linesDifferentRaw"]), (4, 4, 0, 4), name)
            self.assertEqual(d["fieldDifferences"], {f: 4 for f in res["fieldList"]})
            self.assertEqual((d["linesDifferOutsideFieldList"], d["orderSame"]), (0, True))
            self.assertEqual(d["runIdNotOwnRunDirectory"], {"a": 0, "b": 0})
            self.assertEqual(d["distinctValues"]["provenance.inputPath"], {"a": 1, "b": 1})
            o = pr["files"]["overflow/overflow-input.jsonl"]
            self.assertEqual((o["equalRaw"], o["linesEqualRaw"], o["fieldDifferences"], o["orderSame"]), (True, 2, {}, True))
            self.assertEqual(pr["manifest"]["fieldsDiffer"], {"runId": 1, "input.path": 1, "outputs[].sha256": 1})
            self.assertEqual((pr["missingInA"], pr["missingInB"]), ([], []))

    def test_identical_records_are_equal_raw(self):
        self.files["replay-2"] = copy.deepcopy(self.files["replay-1"])
        self.write()
        d = self.pair(self.run_it(), "replay-1/replay-2")["files"][DEC]
        self.assertEqual((d["equalRaw"], d["linesEqualRaw"], d["fieldDifferences"]), (True, 4, {}))

    def test_a_differing_field_is_outside_the_list(self):
        self.files["replay-1"][DEC][2]["score"] = 0.25
        self.files["replay-1"][DEC][3]["evidence"][0]["value"] = True  # 1 and true are not equal
        self.write()
        res = self.run_it()
        d = self.pair(res, "P0/replay-1")["files"][DEC]
        self.assertEqual((d["fieldDifferences"]["score"], d["fieldDifferences"]["evidence[].value"]), (1, 1))
        self.assertEqual((d["linesDifferOutsideFieldList"], d["orderSame"]), (2, True))
        self.assertEqual(d["fieldDifferencesOutsideFieldList"], {"score": 1, "evidence[].value": 1})
        self.assertFalse(d["sameLinesIgnoringOrderAndFieldList"])
        self.assertEqual(self.pair(res, "P0/replay-2")["files"][DEC]["linesDifferOutsideFieldList"], 0)

    def test_a_missing_or_retyped_listed_field_is_outside_the_list(self):
        del self.files["replay-1"][DEC][0]["runId"]
        self.files["replay-1"][DEC][1]["provenance"]["sourceVersion"] = 7
        self.files["replay-1"][DEC][2]["runId"] = "run-other"
        self.write()
        d = self.pair(self.run_it(), "P0/replay-1")["files"][DEC]
        self.assertEqual(d["linesDifferOutsideFieldList"], 2)
        self.assertEqual(d["runIdNotOwnRunDirectory"], {"a": 0, "b": 1})

    def test_a_reordered_line(self):
        ds = self.files["replay-1"][DEC]
        ds[0], ds[1] = ds[1], ds[0]
        self.write()
        d = self.pair(self.run_it(), "P0/replay-1")["files"][DEC]
        self.assertEqual((d["orderSame"], d["sameKeysIgnoringOrder"], d["sameLinesIgnoringOrderAndFieldList"]), (False, True, True))
        self.assertEqual(d["linesDifferOutsideFieldList"], 2)
        self.assertEqual(d["fieldDifferencesOutsideFieldList"], {"decisionId": 2})

    def test_an_extra_line(self):
        self.files["replay-1"][DEC].append(decision(9, "run-r1"))
        self.write()
        d = self.pair(self.run_it(), "P0/replay-1")["files"][DEC]
        self.assertEqual((d["linesA"], d["linesB"], d["linesOnlyInB"], d["linesDifferOutsideFieldList"]), (4, 5, 1, 1))
        self.assertEqual((d["orderSame"], d["sameKeysIgnoringOrder"], d["sameLinesIgnoringOrderAndFieldList"]), (False, False, False))

    def test_a_missing_file_is_listed(self):
        del self.files["replay-2"][DEC]
        self.write()
        res = self.run_it()
        pr = self.pair(res, "P0/replay-2")
        self.assertEqual((pr["missingInB"], pr["missingInA"]), ([DEC], []))
        self.assertNotIn(DEC, pr["files"])
        self.assertEqual(pr["totals"]["filesMissing"], 1)
        self.assertIn(DEC, self.pair(res, "P0/replay-1")["files"])

    def test_checksums_are_verified_first(self):
        self.write()
        victim = os.path.join(self.root, P0, "er/raw/run-p", DEC)
        self.assertIn("differs from the expected", self.run_it(want=2, p0_sha="0" * 64))
        with open(victim, "a", encoding="utf-8") as fh:
            fh.write("{}\n")
        self.assertIn("SHA256SUMS", self.run_it(want=2))

    def test_a_listed_file_absent_on_disk_and_an_unlisted_file_are_refused(self):
        self.write()
        extra = os.path.join(self.root, RUN, "replay-1/er/raw/run-r1/extra.jsonl")
        with open(extra, "w", encoding="utf-8") as fh:
            fh.write("{}\n")
        self.assertIn("not listed", self.run_it(want=2))
        os.remove(extra)
        os.remove(os.path.join(self.root, RUN, "replay-1/er/raw/run-r1", DEC))
        self.assertIn("SHA256SUMS", self.run_it(want=2))


if __name__ == "__main__":
    unittest.main()
