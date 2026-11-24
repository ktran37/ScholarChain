"""Group 6 (factory counters), group 7 (determinism comparer), the P0 freeze and the suite runner."""

import json
import os
import shutil
import subprocess
import sys

import helpers
import p16lib as L


class Factory(helpers.World):
    def test_counts(self):
        _, out = self.run_script("factory_metrics.py")
        r = self.load(os.path.join(out, "factory-metrics.json"))
        self.assertEqual(r["filesScanned"], 9)
        m1 = r["M1_firstPassAcceptanceByAgent"]
        self.assertEqual(m1["build-engineer"]["strictRate"], 1.0)
        self.assertEqual(m1["rag-engineer"]["strictRate"], 0.0)
        self.assertEqual(m1["rag-engineer"]["linkedOnlyRate"], 1.0)
        self.assertEqual(r["reportUnitsByAgent"]["rag-engineer"]["repair"], 1)
        self.assertEqual(r["M2_blockedOnEvents"]["owner"], 1)
        self.assertEqual(r["M2_blockedOnEvents"]["evidence"], 1)
        self.assertEqual(r["M3_ownershipViolationsCaught"]["lines"], 1)
        self.assertEqual(r["M3_ownershipViolationsCaught"]["declinedUnits"], 1)
        m4 = r["M4_reviewerFindings"]
        self.assertEqual(m4["total"], 4)
        self.assertEqual((m4["bySeverity"]["high"], m4["bySeverity"]["medium"], m4["bySeverity"]["low"]), (2, 1, 1))
        self.assertEqual(r["reviewVerdicts"], {"approve-with-conditions": 1, "request-changes": 1})
        p = r["M5_repairIterationsPerPhase"]["phase-01"]
        self.assertEqual((p["reportUnits"], p["repairUnits"], p["reviewFiles"], p["highestReviewRoundInNames"]), (4, 1, 2, 2))
        self.assertEqual(r["M6_manualInterventions"]["humanRecords"], 2)
        self.assertEqual(r["M6_manualInterventions"]["runStatusHumanLines"], 2)
        self.assertEqual(r["M7_preventedUnsafeActions"]["hookLines"], 1)
        with open(os.path.join(out, "factory-matches.jsonl")) as fh:
            rows = [json.loads(x) for x in fh]
        self.assertTrue(all("file" in x and "line" in x for x in rows))
        self.assertFalse(any("verification/" in x["file"] or "work-orders/" in x["file"] for x in rows))

    def test_a_changed_history_is_refused(self):
        with open(os.path.join(self.root, "docs/agent-runs/phase-01/run-status.md"), "a") as fh:
            fh.write("- later line\n")
        p, out = self.run_script("factory_metrics.py", check=False)
        self.assertEqual(p.returncode, 2)
        self.assertIn("scan set digest", p.stderr)
        self.assertFalse(os.path.exists(out))


class Determinism(helpers.World):
    def make_replay(self, mutate=None):
        p0 = os.path.join(self.root, self.m["p0"]["root"])
        rp = os.path.join(self.root, "target", "replay")
        shutil.copytree(p0, rp)
        for dp, _, fns in os.walk(rp):
            for fn in fns:
                f = os.path.join(dp, fn)
                with open(f, "rb") as fh:
                    data = fh.read()
                with open(f, "wb") as fh:
                    fh.write(data.replace(p0.encode(), rp.encode()))
        os.remove(os.path.join(rp, "SHA256SUMS"))
        with open(os.path.join(rp, "manifest.json"), "w") as fh:   # a completed replay (P16-WO-03b)
            fh.write('{"status": "SUCCEEDED"}\n')
        with open(os.path.join(rp, "logs", "stages.jsonl"), "w") as fh:
            fh.write('{"stage":"hadoop","exit":0}\n{"stage":"spark-b","exit":0}\n')
        if mutate:
            mutate(rp)
        lines = []
        for dp, _, fns in os.walk(rp):
            for fn in fns:
                f = os.path.join(dp, fn)
                lines.append("%s  ./%s\n" % (L.sha256_file(f), os.path.relpath(f, rp)))
        with open(os.path.join(rp, "SHA256SUMS"), "w") as fh:
            fh.write("".join(sorted(lines)))
        return rp

    def compare(self, rp):
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "determinism_compare.py"), "replay", "--manifest", self.manifest,
               "--root", self.root, "--replay", rp, "--out", os.path.join(self.root, "cmp")]
        p = subprocess.run(cmd, capture_output=True, text=True)
        self.assertEqual(p.returncode, 0, p.stderr)
        return self.load(os.path.join(self.root, "cmp", "determinism-replay.json"))

    def test_identical_after_path_normalization(self):
        r = self.compare(self.make_replay())
        self.assertEqual(r["results"]["DIFFERENT"], 0)
        self.assertEqual(r["results"]["EQUAL_NORMALIZED"], 2)
        self.assertTrue(r["sparkLogicalEqual"])
        self.assertEqual(r["missingInReplay"], [])

    def test_masked_different_missing_and_renamed_run(self):
        def mutate(rp):
            mp = os.path.join(rp, "hadoop/out/snapshot-x/run-h/_run-manifest.json")
            with open(mp) as fh:
                d = json.load(fh)
            d["variable"]["elapsedMillisTotal"] = 99
            with open(mp, "w") as fh:
                json.dump(d, fh)
            with open(os.path.join(rp, "hadoop/export/snapshot-x/run-h/works.jsonl"), "w") as fh:
                fh.write('{"w":2}\n')
            os.rename(os.path.join(rp, "er/raw/run-00000000000000000000000000000002"), os.path.join(rp, "er/raw/run-9"))
        r = self.compare(self.make_replay(mutate))
        self.assertEqual(r["equalOnlyAfterMask"], ["hadoop/out/snapshot-x/run-h/_run-manifest.json"])
        self.assertEqual(r["different"], ["hadoop/export/snapshot-x/run-h/works.jsonl"])
        self.assertFalse(r["runIds"]["er/raw/"]["equal"])
        self.assertIn("pairedBy", r["runIds"]["er/raw/"])
        self.assertEqual(r["missingInReplay"], [])

    def test_an_incomplete_replay_is_refused(self):
        """P16-WO-03b: the determinism steps of p16-evaluation exited 0 on replays without a Spark stage."""
        def put(rel, text):
            def mutate(rp):
                with open(os.path.join(rp, rel), "w") as fh:
                    fh.write(text)
            return mutate

        def gone(rel):
            return lambda rp: os.remove(os.path.join(rp, rel))

        def no_digests(rp):
            for dp, _, fns in os.walk(os.path.join(rp, "spark/b-local-checkpoint")):
                for fn in fns:
                    if fn == "_table-digests.json":
                        os.remove(os.path.join(dp, fn))
        cases = [
            (put("manifest.json", '{"status": "FAILED"}\n'), "FAILED"),
            (put("manifest.json", "{}\n"), "SUCCEEDED"),
            (gone("manifest.json"), "manifest.json"),
            (gone("logs/stages.jsonl"), "stages.jsonl"),
            (put("logs/stages.jsonl", '{"stage":"hadoop","exit":0}\n'), "Spark stage"),
            (put("logs/stages.jsonl", '{"stage":"spark-b","exit":1}\n'), "Spark stage"),
            (no_digests, "_table-digests.json"),
        ]
        for mutate, why in cases:
            rp = self.make_replay(mutate)
            p = subprocess.run([sys.executable, "-I", os.path.join(helpers.SUITE, "determinism_compare.py"), "replay", "--manifest",
                                self.manifest, "--root", self.root, "--replay", rp, "--out", os.path.join(self.root, "cmp")],
                               capture_output=True, text=True)
            self.assertEqual(p.returncode, 2, (why, p.stdout, p.stderr))
            self.assertIn(why, p.stderr)
            self.assertFalse(os.path.exists(os.path.join(self.root, "cmp")))
            shutil.rmtree(rp)

    def test_a_replay_file_failing_its_sum_is_refused(self):
        rp = self.make_replay()
        with open(os.path.join(rp, "er/raw/run-00000000000000000000000000000002/decisions.jsonl"), "a") as fh:
            fh.write("x")
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "determinism_compare.py"), "replay", "--manifest", self.manifest,
               "--root", self.root, "--replay", rp, "--out", os.path.join(self.root, "cmp")]
        p = subprocess.run(cmd, capture_output=True, text=True)
        self.assertEqual(p.returncode, 2)
        self.assertFalse(os.path.exists(os.path.join(self.root, "cmp")))

    def test_tree_mode(self):
        a, b = os.path.join(self.root, "ta"), os.path.join(self.root, "tb")
        for d in (a, b):
            os.makedirs(d)
            with open(os.path.join(d, "x"), "w") as fh:
                fh.write("1")
        with open(os.path.join(b, "y"), "w") as fh:
            fh.write("2")
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "determinism_compare.py"), "tree", "--a", a, "--b", b,
               "--root", self.root, "--out", os.path.join(self.root, "t")]
        subprocess.run(cmd, check=True, capture_output=True)
        r = self.load(os.path.join(self.root, "t", "determinism-tree.json"))
        self.assertFalse(r["identical"])
        self.assertEqual(r["onlyInB"], ["y"])


class FreezeP0(helpers.World):
    def freeze(self, check=True):
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "freeze_p0.py"), "--manifest", self.manifest, "--root", self.root,
               "--out", os.path.join(self.root, "frozen"), "--home", "/Users/tester"]
        p = subprocess.run(cmd, capture_output=True, text=True)
        if check:
            self.assertEqual(p.returncode, 0, p.stderr)
        return p

    def test_redacted_trimmed_and_sums_copied(self):
        self.freeze()
        fz = os.path.join(self.root, "frozen")
        idx = self.load(os.path.join(fz, "REDACTION-INDEX.json"))
        with open(os.path.join(fz, "manifest.json")) as fh:
            man = fh.read()
        self.assertIn("<HOST>", man)
        self.assertNotIn(self.root, man)
        with open(os.path.join(fz, "logs/spark-b.stderr")) as fh:
            log = fh.read()
        self.assertNotIn("10.0.0.91", log)
        self.assertNotIn("tester", log)
        self.assertIn("50 lines omitted by p16-trim/1", log)
        self.assertEqual(idx["files"]["logs/spark-b.stderr"]["trim"]["linesOmitted"], 50)
        self.assertEqual(L.sha256_file(os.path.join(fz, "SHA256SUMS")), self.m["p0"]["sha256sumsSha256"])
        sums = L.read_sums(os.path.join(fz, "FROZEN-SHA256SUMS"))
        self.assertIn("SHA256SUMS", sums)
        self.assertIn("REDACTION-INDEX.json", sums)
        for rel, h in sums.items():
            self.assertEqual(L.sha256_file(os.path.join(fz, rel)), h)

    def test_credential_material_stops_the_freeze(self):
        p0 = os.path.join(self.root, self.m["p0"]["root"])
        with open(os.path.join(p0, "logs/hadoop.stderr"), "w") as fh:
            fh.write("leaked " + "AKIA" + "B" * 16 + "\n")
        lines = []
        for dp, _, fns in os.walk(p0):
            for fn in fns:
                if fn != "SHA256SUMS":
                    f = os.path.join(dp, fn)
                    lines.append("%s  ./%s\n" % (L.sha256_file(f), os.path.relpath(f, p0)))
        with open(os.path.join(p0, "SHA256SUMS"), "w") as fh:
            fh.write("".join(sorted(lines)))
        self.rewrite_manifest(lambda m: m["p0"].__setitem__("sha256sumsSha256", L.sha256_file(os.path.join(p0, "SHA256SUMS"))))
        p = self.freeze(check=False)
        self.assertEqual(p.returncode, 3)
        self.assertIn("awsAccessKeyId x1", p.stderr)
        self.assertNotIn("AKIA", p.stderr)
        self.assertFalse(os.path.exists(os.path.join(self.root, "frozen")))


class SuiteRunner(helpers.World):
    def runner(self, *args):
        cmd = [sys.executable, "-I", os.path.join(helpers.SUITE, "run_suite.py")] + list(args) + ["--manifest", self.manifest, "--root", self.root]
        return subprocess.run(cmd, capture_output=True, text=True)

    def test_verify_inputs(self):
        p = self.runner("verify-inputs")
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        self.assertIn("0 failed", p.stdout)

    def test_run_needs_the_approved_suite_sha(self):
        p = self.runner("run", "--out", os.path.join(self.root, "r"), "--suite-sha256", "0" * 64)
        self.assertEqual(p.returncode, 2)
        self.assertFalse(os.path.exists(os.path.join(self.root, "r")))

    def test_run_all_groups(self):
        p = self.runner("run", "--out", os.path.join(self.root, "r"), "--suite-sha256", L.sha256_file(self.manifest))
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        run = self.load(os.path.join(self.root, "r", "run.json"))
        self.assertEqual(run["status"], "SUCCEEDED")
        self.assertEqual(len(run["steps"]), 6)
        self.assertTrue(os.path.isfile(os.path.join(self.root, "r", "RUN-SHA256SUMS")))


if __name__ == "__main__":
    import unittest
    unittest.main()
