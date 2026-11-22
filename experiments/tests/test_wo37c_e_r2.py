"""P15-WO-37c: E-r2, query-set rule experiment-queryset/5 built from the human's read-only
paper-abstract-v1 listing (pinned by sha256, not committed; its derived work-ID list is), and the
N1 headroom (at least 3 worst-case settles). E-r1 stays unchanged and is not run."""

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

import helpers
from test_wo37_d_e_on_a import (A_EXTRACT, AUDITED_USD, SAMPLES, arg, e_r1_sandbox, manifest)

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval"))
import build_queryset  # noqa: E402

E_R1, E_R2, D_R1 = "p15-e-retrieval-modes-r1", "p15-e-retrieval-modes-r2", "p15-d-query-load-r1"
LISTING = os.path.join(helpers.REPO, "target/experiments/vector-listing-paper-abstract-v1.json")
LISTING_SHA = "b40e80319997805d122ac3632b0aa4d073b67380a5421714192c197e7ad9384c"
D_PLUS_E_R2_BOUND = 3.18  # D-r1 2.50 + E-r2 0.68 (proposal; the human signs max-cost-usd)


def qs(mid):
    return helpers.load_json(os.path.join(helpers.REPO, arg(manifest(mid), "--queryset")))


def derived():
    return helpers.load_json(os.path.join(helpers.EXPERIMENTS, E_R2, "loaded-work-ids.json"))


class ER2ManifestTest(unittest.TestCase):
    def test_schema_ids_and_retry_of_the_unrun_r1(self):
        from test_manifests import validate
        self.assertEqual(validate(os.path.join(helpers.EXPERIMENTS, E_R2, "manifest.json")), (0, "OK"))
        m = manifest(E_R2)
        self.assertEqual((m["id"], m["outputDir"]), (E_R2, "target/experiments/%s/raw-run-01" % E_R2))
        self.assertIn(m["outputDir"], m["metricLocations"])
        self.assertEqual(m["resourceLimits"]["retryOf"], E_R1)
        self.assertIn("will not be run", m["resourceLimits"]["retryReason"])
        self.assertEqual(manifest(E_R1)["maxTotalQueries"], 36)  # E-r1 unchanged

    def test_command_differs_from_r1_only_in_the_query_set_and_the_budget(self):
        r1, r2 = manifest(E_R1)["command"], manifest(E_R2)["command"]
        free = {"--queryset", "--queryset-sha256", "--model-budget-usd"}

        def strip(c):
            out, skip = [], False
            for x in c:
                if skip:
                    skip = False
                    continue
                if x in free:
                    skip = True
                    continue
                out.append(x)
            return out
        self.assertEqual(strip(r1), strip(r2))
        self.assertEqual(arg(manifest(E_R2), "--queryset"), "experiments/%s/queryset.json" % E_R2)

    def test_query_set_is_rule_5_over_rule_4_unchanged(self):
        m = manifest(E_R2)
        path = os.path.join(helpers.REPO, arg(m, "--queryset"))
        self.assertEqual(hashlib.sha256(helpers.read_bytes(path)).hexdigest(), arg(m, "--queryset-sha256"))
        q2, q1 = qs(E_R2), qs(E_R1)
        self.assertEqual(q2["rule"], "experiment-queryset/5")
        self.assertEqual(len(q2["queries"]), m["maxTotalQueries"])
        old = [q for q in q2["queries"] if not q["id"].startswith("v")]
        self.assertEqual(old, q1["queries"])  # rule /4's 36 questions, identical
        v = [q for q in q2["queries"] if q["id"].startswith("v")]
        self.assertEqual([q["id"] for q in v], ["v01", "v02", "v03", "v04", "v05", "v06"])
        ids = set(derived()["workIds"])
        self.assertEqual(len(ids), 346)
        for q in v:
            self.assertEqual((q["kind"], q["form"]), ("text-style", "title-loaded"))
            self.assertIn(q["loadedWorkId"], ids)
            self.assertIn(q["loadedWorkId"], q["targetWorkIds"])
        lv = q2["source"]["loadedVectors"]
        self.assertEqual((lv["sha256"], lv["runId"], lv["index"]),
                         (LISTING_SHA, "run-f0ef773361c316dad065439b2b9875f1", "paper-abstract-v1"))
        self.assertEqual(derived()["source"]["sha256"], LISTING_SHA)
        self.assertIn(LISTING_SHA, q2["firewall"])  # rule /5's own firewall text names the listing (P15-WO-37d C5)
        self.assertIn("target/experiments/vector-listing-paper-abstract-v1.json", q2["firewall"])
        self.assertNotEqual(q2["firewall"], q1["firewall"])
        self.assertIn(LISTING_SHA, m["resourceLimits"]["goldSetFirewall"])
        blob = json.dumps(q2).lower().replace("no er gold, held-out or calibration data read", "")
        for word in ("gold", "held-out", "heldout", "calibration"):
            self.assertNotIn(word, blob)

    def test_headroom_of_three_worst_case_settles_and_the_bound(self):
        # the manifest under test is read from the scripts root, so tests/mutants.py can mutate it
        e = helpers.load_json(os.path.join(helpers.SCRIPTS_EXPERIMENTS, E_R2, "manifest.json"))
        d = manifest(D_R1)
        worst, budget = float(arg(e, "--worst-case-usd-per-query")), float(arg(e, "--model-budget-usd"))
        self.assertEqual(budget, e["resourceLimits"]["modelBudgetUsd"])
        tol = int((budget - worst - (e["maxTotalQueries"] - 1) * AUDITED_USD) // (worst - AUDITED_USD))
        self.assertEqual(tol, 3)
        self.assertIn("%d worst-case settles" % tol, e["resourceLimits"]["sizingArithmetic"])
        self.assertLessEqual(budget, e["costBoundUsd"])
        self.assertLessEqual(d["costBoundUsd"] + e["costBoundUsd"], D_PLUS_E_R2_BOUND)
        self.assertIn("E-r2 first", d["resourceLimits"]["orderWithE"])
        self.assertIn("at least 10 minutes after E-r2 ends", d["resourceLimits"]["orderWithE"])  # P15-WO-37d finding 2


class ER2RunTest(unittest.TestCase):
    def test_e_r2_runs_42_and_scores_the_loaded_titles_apart(self):
        v = [q for q in qs(E_R2)["queries"] if q["id"].startswith("v")]
        sb = e_r1_sandbox(mid=E_R2, max_queries=42, loaded_ids=[q["loadedWorkId"] for q in v])
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R2)["command"][1:], {"SC_FAKE_CURL_MODE": "202"})
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertEqual(sb.posts(), 42)
            s = sb.json("summary.json")
            agg = s["aggregate"]
            self.assertEqual(agg["form:title-loaded"]["fused"]["queries"], 6)
            self.assertEqual(agg["form:title"]["fused"]["queries"], 4)
            rows = {x["id"]: x for x in s["perQuery"]}
            self.assertTrue(all(rows[q["id"]]["targetLoaded"] is True for q in v))
            self.assertGreaterEqual(agg["text-style:targetLoaded"]["fused"]["queries"], 6)
            self.assertEqual(sb.json("run-context.json")["queryset"]["rule"], "experiment-queryset/5")
        finally:
            sb.close()


@unittest.skipUnless(os.path.isfile(A_EXTRACT) and os.path.isfile(LISTING),
                     "the gitignored dataset cache or the human's vector listing is not present")
class ER2RebuildTest(unittest.TestCase):
    def test_rebuild_is_byte_identical_and_the_derived_list_matches_the_listing(self):
        self.assertEqual(hashlib.sha256(helpers.read_bytes(LISTING)).hexdigest(), LISTING_SHA)
        out = os.path.join(tempfile.mkdtemp(prefix="sc-exp-qs5a-"), "q.json")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval", "build_queryset.py"),
                            "--rule", "experiment-queryset/5", "--extract", A_EXTRACT, "--enrichment-dir", SAMPLES,
                            "--loaded-vectors", "target/experiments/vector-listing-paper-abstract-v1.json",
                            "--loaded-vectors-sha256", LISTING_SHA, "--out", out],
                           capture_output=True, text=True, cwd=helpers.REPO)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(hashlib.sha256(helpers.read_bytes(out)).hexdigest(), arg(manifest(E_R2), "--queryset-sha256"))
        os.remove(out)
        doc = helpers.load_json(LISTING)
        run = derived()["runId"]
        got = sorted({(v.get("metadata") or {}).get("workId") for v in doc["vectors"]
                      if (v.get("metadata") or {}).get("runId") == run} - {None})
        self.assertEqual(got, derived()["workIds"])
        self.assertEqual(derived()["vectorsOfRun"], 346)


if __name__ == "__main__":
    unittest.main()
