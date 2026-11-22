"""The six Phase 15 manifests: schema validation exactly as scripts/run-experiment.sh does it (jq with
scripts/lib/json-schema-subset.jq), plus the invariants the work order and the budget plan set."""

import hashlib
import json
import os
import subprocess
import unittest

import helpers

REPO = helpers.REPO
A = ("p15-a1-hadoop-10k", "p15-a2-er-10k", "p15-a3-spark-10k", "p15-a4-loader-10k")
B = ("p15-b1-hadoop-50k", "p15-b2-er-50k", "p15-b3-spark-50k", "p15-b4-loader-50k")
IDS = A + B + ("p15-c-embedding-backlog", "p15-d-query-load", "p15-e-retrieval-modes", "p15-f-failure-recovery")
CAPS = {"p15-a1-hadoop-10k": 0.45, "p15-a2-er-10k": 0.45, "p15-a3-spark-10k": 0.45, "p15-a4-loader-10k": 0.25,
        "p15-b1-hadoop-50k": 0.76, "p15-b2-er-50k": 0.60, "p15-b3-spark-50k": 0.99, "p15-b4-loader-50k": 4.01,  # P15-WO-40/40a
        "p15-c-embedding-backlog": 0.3, "p15-d-query-load": 3.0, "p15-e-retrieval-modes": 1.0, "p15-f-failure-recovery": 0.1}


def load(i):
    with open(os.path.join(REPO, "experiments", i, "manifest.json")) as f:
        return json.load(f)


def validate(path):
    p = subprocess.run(["jq", "-r", "--slurpfile", "schema", os.path.join(REPO, "scripts/experiment-manifest.schema.json"),
                        "-f", os.path.join(REPO, "scripts/lib/json-schema-subset.jq"), path],
                       capture_output=True, text=True)
    return p.returncode, p.stdout.strip()


def slurp(path, mode="r"):
    with open(path, mode) as f:
        return f.read()


def arg(m, flag):
    c = m["command"]
    return c[c.index(flag) + 1] if flag in c else None


class ManifestTest(unittest.TestCase):
    def test_all_twelve_validate_against_the_runner_schema(self):
        for i in IDS:
            rc, out = validate(os.path.join(REPO, "experiments", i, "manifest.json"))
            self.assertEqual((rc, out), (0, "OK"), i)

    def test_validator_rejects_a_broken_manifest(self):
        import tempfile
        m = load("p15-d-query-load")
        m["extraField"] = 1
        m["costBoundUsd"] = 30
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
            json.dump(m, f)
        rc, out = validate(f.name)
        os.unlink(f.name)
        self.assertIn("unknown field 'extraField'", out)
        self.assertIn("above the maximum 25", out)

    def test_ids_paths_output_dirs_and_commands(self):
        for i in IDS:
            m = load(i)
            self.assertEqual(m["id"], i)
            # P15-WO-40b/40c: B1's raw-run-01 keeps its refused attempt-1 run and raw-run-02 its failed attempt-6
            # run; P15-WO-44: B1's raw-run-03 keeps its attempt-7 run and B2's raw-run-01 its refused attempt-7
            # run, so B1 runs in raw-run-04 and B2 in raw-run-02
            run = {"p15-b1-hadoop-50k": "raw-run-04", "p15-b2-er-50k": "raw-run-02"}.get(i, "raw-run-01")
            self.assertEqual(m["outputDir"], "target/experiments/%s/%s" % (i, run))
            self.assertIn(m["outputDir"], m["metricLocations"])
            exe = os.path.join(REPO, m["command"][0])
            self.assertTrue(os.path.isfile(exe) and os.access(exe, os.X_OK), m["command"][0])
            self.assertEqual(m["region"], "us-east-1")
            self.assertNotIn("liveWindowRule", m["resourceLimits"])  # withdrawn by the human
            self.assertNotIn("services-evidence-lookup/1", json.dumps(m))  # P15-WO-13/14 re-review finding 1

    def test_cost_bounds_match_the_proposed_cost_table(self):
        for i in IDS:
            self.assertEqual(load(i)["costBoundUsd"], CAPS[i], i)

    def test_experiment_costs_match_the_cost_table(self):
        self.assertAlmostEqual(sum(load(i)["costBoundUsd"] for i in A), 1.60)
        self.assertAlmostEqual(sum(load(i)["costBoundUsd"] for i in B), 6.36)  # P15-WO-40a (was 5.00)
        for i in B:
            self.assertEqual(load(i)["resourceLimits"]["experimentCostBoundUsd"], 6.36, i)

    def test_stages_chain_and_share_their_parameters(self):
        for stages in (A, B):
            first = load(stages[0])
            self.assertIsNone(arg(first, "--previous"))
            for prev, cur in zip(stages, stages[1:]):
                m = load(cur)
                self.assertEqual(arg(m, "--previous"), load(prev)["outputDir"])
                self.assertEqual(arg(m, "--previous-id"), prev)
                for f in ("--experiment", "--snapshot", "--attempt", "--capacity", "--max-instances", "--loader-max-vectors",
                          "--write-profile", "--read-profile"):
                    self.assertEqual(arg(m, f), arg(first, f), (cur, f))
                self.assertIn("ONE experiment", m["description"])
                self.assertIn("batch_run summary", m["resourceLimits"]["runIdRule"])
                self.assertIn("checksumsSha256", m["resourceLimits"]["inputChecksumRule"])
                self.assertIn("no code or configuration change between stages", m["resourceLimits"]["oneExperimentRule"])
            stage_names = [arg(load(i), "--stage") for i in stages]
            self.assertEqual(stage_names, ["hadoop", "er", "spark", "loader"])
            records = [arg(load(i), "--record") for i in stages]
            self.assertEqual(len(set(records)), 4)

    def test_vector_cap_shares_add_up_to_at_most_10000(self):
        a = int(arg(load("p15-a4-loader-10k"), "--vector-cap"))
        b = int(arg(load("p15-b4-loader-50k"), "--vector-cap"))
        for i in ("p15-a4-loader-10k", "p15-b4-loader-50k"):  # the per-pass budget is at least the run's cap
            self.assertGreaterEqual(int(arg(load(i), "--loader-max-vectors")), int(arg(load(i), "--vector-cap")))
        c = int(arg(load("p15-c-embedding-backlog"), "--vector-budget"))
        f = 3  # V1, V2, V3 (failure.py)
        # P15-WO-40: the ledger counts C twice (C-r2 and C-r3, 300 each; attempt 1 sent 0), so A + 2C + F = 1,603
        # and B's cap is exactly the rest (it was 8,600 when one C run was planned: 9,903)
        self.assertEqual(a + 2 * c + f, 1603)
        self.assertEqual(a + 2 * c + f + b, 10000)

    def test_snapshot_labels_later_than_phase14_and_b_after_a(self):
        a = arg(load("p15-a1-hadoop-10k"), "--snapshot")
        b = arg(load("p15-b1-hadoop-50k"), "--snapshot")
        self.assertGreater(a, "snapshot-2026-11-05")
        self.assertGreater(b, a)

    def test_dataset_pins_match_the_dataset_manifest(self):
        text = slurp(os.path.join(REPO, "datasets/dataset-manifest.yaml"))
        for i in ("p15-a1-hadoop-10k", "p15-b1-hadoop-50k"):
            m = load(i)
            for v in (arg(m, "--dblp-sha256"), m["resourceLimits"]["datasetPrefixSha256"],
                      str(m["resourceLimits"]["datasetObjectBytes"]), str(m["resourceLimits"]["datasetPrefixCompressedBytes"])):
                self.assertIn(v, text, (i, v))

    def test_committed_inputs_match_their_quoted_sha256(self):
        for i, flag in (("p15-c-embedding-backlog", "--chunks"), ("p15-f-failure-recovery", "--chunks"),
                        ("p15-e-retrieval-modes", "--queryset"), ("p15-d-query-load", "--queryset")):
            m = load(i)
            path = os.path.join(REPO, arg(m, flag))
            got = hashlib.sha256(slurp(path, "rb")).hexdigest()
            self.assertEqual(got, arg(m, flag + "-sha256"), i)

    def test_query_caps(self):
        d = load("p15-d-query-load")
        levels = [tuple(map(int, x.split(":"))) for x in arg(d, "--levels").split(",")]
        self.assertEqual([c for c, _ in levels], [1, 5, 10, 20])
        self.assertEqual(sum(q for _, q in levels), d["maxTotalQueries"])
        self.assertEqual(d["maxTotalQueries"], 200)
        self.assertEqual(d["resourceLimits"]["maxClients"], 20)
        self.assertLessEqual(20 * float(arg(d, "--worst-case-usd-per-query")), float(arg(d, "--model-budget-usd")))
        self.assertLessEqual(float(arg(d, "--model-budget-usd")), d["costBoundUsd"])
        e = load("p15-e-retrieval-modes")
        self.assertEqual(e["maxTotalQueries"], 38)
        self.assertEqual(arg(d, "--kinds"), "graph-style,text-style")
        self.assertEqual(d["costBoundUsd"], 3.0)
        self.assertEqual(int(arg(load("p15-c-embedding-backlog"), "--count")), load("p15-c-embedding-backlog")["maxTotalQueries"])

    def test_query_set_firewall_and_composition(self):
        e = load("p15-e-retrieval-modes")
        qs = json.loads(slurp(os.path.join(REPO, arg(e, "--queryset"))))
        self.assertEqual(len(qs["queries"]), 38)
        self.assertEqual(len(qs["queries"]), e["maxTotalQueries"])
        kinds = [q["kind"] for q in qs["queries"]]
        self.assertEqual((kinds.count("graph-style"), kinds.count("text-style"), kinds.count("unsupported")), (20, 10, 8))
        uns = [q for q in qs["queries"] if q["kind"] == "unsupported"]
        self.assertEqual(sorted(q["unsupportedType"] for q in uns),
                         sorted(["absent-person", "empty-window", "unsupported-attribute", "false-premise"] * 2))
        self.assertTrue(all(q["labels"] == [] and q["expectedBehaviour"] for q in uns))
        for q in qs["queries"]:
            if q["kind"] == "text-style":
                self.assertTrue(q["targetWorkIds"] and q["targetWorkIds"][-1].startswith("dblp:"))
        self.assertEqual(qs["rule"], "experiment-queryset/3")
        self.assertEqual(arg(e, "--served-run-from"), load("p15-b4-loader-50k")["outputDir"])
        self.assertEqual(arg(e, "--read-profile"), "scholarchain-readonly")
        answerable_people = {q["subject"] for q in qs["queries"] if q["kind"] == "graph-style"} | \
            {l for q in qs["queries"] for l in q["labels"]}
        for q in uns:
            if q["unsupportedType"] == "absent-person":
                self.assertNotIn(q["subject"], answerable_people)
        self.assertIn("no ER gold", qs["firewall"])
        self.assertEqual(qs["source"]["sha256"], load("p15-b1-hadoop-50k")["resourceLimits"]["datasetObjectSha256"])
        blob = json.dumps(qs).lower()
        for word in ("gold", "held-out", "heldout", "calibration"):
            self.assertNotIn(word, blob.replace("no er gold, held-out or calibration data read", ""))


if __name__ == "__main__":
    unittest.main()
