"""P16-WO-01 repair round 3 (code-reviewer Review B): one test class per finding, each written to
fail on the code before the repair and pass after it."""

import json
import os
import subprocess
import sys
import unittest

import helpers
import fixtures as FX
import p16lib as L
import p16graph
import evidence_checks as EC
import factory_metrics as F


class R1RepairMarkerIgnoresAgentNames(unittest.TestCase):
    def kind(self, name):
        u = F.units_of("docs/agent-runs/phase-13b/agent-reports/" + name, ["STATUS: DONE", "OWNER: dependency-updater"])
        return u[0]["kind"]

    def test_update_in_a_name_is_not_a_repair(self):
        self.assertEqual(self.kind("p13b-b1-dependency-updater-report.md"), "first-pass")
        self.assertEqual(self.kind("p7-wo-07-documentation-engineer-update-report.md"), "first-pass")
        self.assertEqual(self.kind("p14-wo-05-pin-updates-reports.md"), "first-pass")

    def test_real_repairs_still_count(self):
        self.assertEqual(self.kind("p13b-b1-repair-01-dependency-updater-report.md"), "repair")
        self.assertEqual(self.kind("hadoop-engineer-fix-pass-report.md"), "repair")
        self.assertEqual(self.kind("P15-WO-02-infra-engineer-attempt-2.md"), "repair")


class R2ConnectionQuestionsApart(helpers.World):
    def test_strata(self):
        _, out = self.run_script("retrieval_metrics.py")
        r = self.load(os.path.join(out, "retrieval-metrics.json"))
        m = r["metrics"]
        self.assertEqual(m["headline-all"]["queries"], 3)
        self.assertEqual(m["connection"]["queries"], 1)
        self.assertEqual(m["graph-style-coauthors"]["queries"], 2)
        self.assertEqual(m["pooled-all-including-connection"]["queries"], 4)
        self.assertEqual(m["pooled-graph-style-including-connection"]["queries"], 3)
        self.assertNotIn("all", m)
        self.assertIn("subjects' evidence was retrieved", m["connection"]["label"])
        self.assertAlmostEqual(m["connection"]["modes"]["graph-only"]["recall@1"]["mean"], 0.5)


class R3LabelRuleText(unittest.TestCase):
    def test_label_rule_and_selection_effects(self):
        import build_manifest as B
        s = B.build()
        lr = s["benchmark"]["eQuerySet"]["labelRule"]
        self.assertNotIn("from DBLP records only", lr)
        self.assertIn("enrichment samples", lr)
        self.assertIn("S3 Vectors listing", lr)
        sel = s["benchmark"]["eQuerySet"]["selectionEffects"]
        self.assertTrue(any("SAFE" in x for x in sel))
        self.assertTrue(any("experiment-queryset/5" in x for x in sel))
        self.assertTrue(any("connection" in x for x in sel))


class R4ExpectedAbstentionsAreNotFalse(helpers.World):
    def test_headline_is_graph_style_without_expected_abstain(self):
        _, out = self.run_script("answer_quality.py")
        a = self.load(os.path.join(out, "answer-quality.json"))["abstention"]
        self.assertEqual((a["falseAbstentions"]["numerator"], a["falseAbstentions"]["denominator"]), (1, 3))
        self.assertEqual(a["expectedAbstainQuestions"]["abstained"], 1)
        self.assertEqual(a["allLabelledIncludingExpectedAbstain"]["denominator"], 4)


class R5SuiteRerunIsComparable(helpers.World):
    def test_two_runs_compare_identical(self):
        sha = L.sha256_file(self.manifest)
        for d in ("r1", "r2"):
            p = subprocess.run([sys.executable, "-I", os.path.join(helpers.SUITE, "run_suite.py"), "run", "--manifest", self.manifest,
                                "--root", self.root, "--out", os.path.join(self.root, d), "--suite-sha256", sha],
                               capture_output=True, text=True)
            self.assertEqual(p.returncode, 0, p.stderr)
        with open(os.path.join(self.root, "r1", "run.json")) as fh:
            self.assertNotIn(self.root, fh.read())
        subprocess.run([sys.executable, "-I", os.path.join(helpers.SUITE, "determinism_compare.py"), "tree", "--a",
                        os.path.join(self.root, "r1"), "--b", os.path.join(self.root, "r2"), "--root", self.root,
                        "--out", os.path.join(self.root, "cmp")], check=True, capture_output=True)
        r = self.load(os.path.join(self.root, "cmp", "determinism-tree.json"))
        self.assertTrue(r["identical"], r["different"])


class R6HeldOutReportBinding(helpers.World):
    def report(self, **over):
        rep = {"tool": "er-held-out-report/3", "reportSchemaVersion": "held-out-report-v3",
               "inputs": {"splitManifestSha256": self.m["benchmark"]["erGoldSet"]["splitManifest"]["sha256"]},
               "results": {}, "leakFreeHeldOut": {},
               "byPath": {"HELD_OUT": {"RESEARCHER_IDENTITY": {"LLM_ADJUDICATED": {"tp": 1}}}},
               "heldOutErrors": {"falseMatches": [{"pairId": "pair-x"}]}}
        rep.update(over)
        for k, v in list(rep.items()):
            if v is None:
                del rep[k]
        p = os.path.join(self.root, "rep.json")
        with open(p, "w") as fh:
            json.dump(rep, fh)
        return p

    def test_a_v3_bound_report_is_copied(self):
        _, out = self.run_script("er_summary.py", "--held-out-report", self.report())
        h = self.load(os.path.join(out, "er-summary.json"))["heldOut"]
        self.assertEqual(h["heldOutErrors"], {"falseMatches": [{"pairId": "pair-x"}]})
        self.assertEqual(h["byPath"]["HELD_OUT"]["RESEARCHER_IDENTITY"]["LLM_ADJUDICATED"], {"tp": 1})
        self.assertTrue(h["llmRowPresent"])

    def test_refusals(self):
        for over in ({"tool": "er-held-out-report/2"}, {"reportSchemaVersion": "held-out-report-v2"},
                     {"inputs": {}}, {"heldOutErrors": None, "errors": [1]}, {"byPath": None}):
            p, out = self.run_script("er_summary.py", "--held-out-report", self.report(**over), out="o-%d" % id(over), check=False)
            self.assertEqual(p.returncode, 2, (over, p.stderr))
            self.assertFalse(os.path.exists(out))


class R7JobStateRequired(helpers.World):
    def test_missing_job_state_is_not_success(self):
        _, out = self.run_script("performance.py")
        lv = self.load(os.path.join(out, "performance.json"))["queryLoad"]["levels"]["1"]
        self.assertEqual((lv["queries"], lv["answered"], lv["errors"]), (6, 4, 2))
        self.assertEqual(lv["answeredSynchronous"], 2)
        self.assertEqual(lv["answeredHandedOff"], 2)


class R8LocallyAbsentApart(helpers.World):
    def setUp(self):
        super().setUp()
        self.g = p16graph.Graph(L.Inputs(self.m, self.root), FX.RUN)

    def test_path_with_a_locally_absent_hop(self):
        ghost = "scid-v1:" + "e" * 32
        it = FX.item("GRAPH_PATH", "ev-graph-path-" + "9" * 32, {
            "sourceId": FX.A, "targetId": ghost, "window": "1996-2009", "status": "FOUND", "distance": 1,
            "hops": [{"edgeId": "coedge-v1:" + "9" * 32, "fromId": FX.A, "toId": ghost, "supportingWorkIds": []}]})
        r = EC.check_item(it, self.g)
        self.assertTrue(r["notInLocalGraph"])
        self.assertIsNone(r["valid"])

    def test_identity_of_a_locally_absent_researcher(self):
        it = FX.item("IDENTITY_RESOLUTION", "ev-identity-resolution-" + "9" * 32, {"researcherId": "scid-v1:" + "e" * 32})
        r = EC.check_item(it, self.g)
        self.assertTrue(r["notInLocalGraph"])
        self.assertIsNone(r["valid"])

    def test_identifiers_absent_locally_are_counted_apart(self):
        _, out = self.run_script("answer_quality.py")
        ia = self.load(os.path.join(out, "answer-quality.json"))["identifierAccuracy"]
        self.assertEqual(ia["existInLocalGraph"]["absentLocally"], 0)
        self.assertIn("absentIds", ia["existInLocalGraph"])


class R9ReplayCitesTheP0Record(unittest.TestCase):
    def test_citations(self):
        with open(os.path.join(helpers.SUITE, "replay_local_10k.sh")) as fh:
            s = fh.read()
        self.assertIn("docs/agent-runs/phase-16/agent-reports/P16-WO-P0-experiment-engineer.md", s)
        self.assertIn("docs/agent-runs/phase-16/run-status.md", s)


if __name__ == "__main__":
    unittest.main()
