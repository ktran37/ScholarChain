"""P15-WO-44: B1 at attempt 7 (target/experiments/p15-b1-hadoop-50k/raw-run-03, runner dir 20261122T063838Z,
cluster j-07305501IRSX64LOOR87, Hadoop run run-7a83e0dad331461d1d7c784e9f91b3b4) SUCCEEDED; B2 at attempt 7
(target/experiments/p15-b2-er-50k/raw-run-01, runner dir 20261122T070735Z) was refused: the ER task
entity-resolution:12 exited 6 with "in-memory resolution failed: NegativeArraySizeException" (a JDK 17 UTF-8
encoding Int overflow, fixed in P15-WO-43, commit 3bdbe31, deployed as entity-resolution:13 and loader:13). Code
outside docs/agent-runs/ changed after B1 ran, so stage_run.py's chain rule refuses to continue B (human decision
"Fix ER, restart B"). B1-B4 are updated in place to --attempt 8: B1 to raw-run-04, B2 to raw-run-02 (raw-run-01
keeps the refusal) with --previous B1's raw-run-04, B3's --previous B2's raw-run-02; B3 and B4 never ran and keep
raw-run-01. No other manifest value changes.

Offline: fakes only, no AWS, no git."""

import os
import sys
import unittest

import helpers
from test_stages import StageBase
from test_wo40_b_cap import B, B_ATTEMPT, B_OUT, SB, deploy_p15_wo_39, flag, load
from test_wo40b_attempt import B1_RECORD_TEXT, claim, write_json
from test_wo40c_attempt7 import local_evidence_before_b7

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402

ER_ERROR = "the resolver refused the run: in-memory resolution failed: NegativeArraySizeException"
HADOOP_JAR = "ffae77af0c1010590beee15d448de1650f3603909100fff49bdea9dcd77e0984"
SPARK_JAR = "2497e6ca541e324c0f4b23ee873e8d55eab1ba0ff459fd770ab53b0716ed79e3"
B1_A7 = "target/experiments/p15-b1-hadoop-50k/raw-run-03/stage-result.json"
B2_A7 = "target/experiments/p15-b2-er-50k/raw-run-01/stage-result.json"
CLAIM_A7 = "build/bounded-run-report/claims/course/snapshot-2026-11-25/attempt-7.json"


def local_evidence_before_b8(root):
    """The local evidence present before B at attempt 8: everything before attempt 7, B1's attempt-7 run
    (raw-run-03, SUCCEEDED) with its attempt-7 claim, and B2's attempt-7 refusal (raw-run-01; an er stage,
    so it is not a use of a Hadoop output root)."""
    local_evidence_before_b7(root)
    write_json(root, B1_A7, {"schema": "experiment-stage-result-v1", "stage": "hadoop", "experiment": "b",
                             "snapshot": SB, "attempt": 7, "status": "SUCCEEDED",
                             "window": {"start": "2026-11-22T06:38:40.745Z", "end": "2026-11-22T07:01:01.140Z"}})
    claim(root, SB, 7, capacityMode="managed")
    write_json(root, B2_A7, {"schema": "experiment-stage-result-v1", "stage": "er", "experiment": "b",
                             "snapshot": SB, "attempt": 7, "status": "FAILED",
                             "window": {"start": "2026-11-22T07:07:43.708Z", "end": "2026-11-22T07:10:22.002Z"}})


class Attempt8PreflightTest(StageBase):
    def b1(self, extra=()):
        m = load(B[0])
        self.sb.record(flag(m["command"], "--record"), B1_RECORD_TEXT)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra),
                        self.sb.stage_env(B[0], m["outputDir"]))
        return r, os.path.join(self.sb.root, m["outputDir"])

    def test_attempts_1_to_7_are_used_and_8_is_not(self):
        local_evidence_before_b8(self.sb.root)
        for n in range(1, 8):
            self.assertNotEqual(stage_run.hadoop_attempt_uses(self.sb.root, n), [], n)
        # B1's attempt-7 run and its claim; B2's er stage result of attempt 7 is not a Hadoop use
        self.assertEqual(stage_run.hadoop_attempt_uses(self.sb.root, 7), [B1_A7, CLAIM_A7])
        self.assertEqual(stage_run.hadoop_attempt_uses(self.sb.root, 8), [])

    def test_b1_at_attempt_8_runs_after_the_three_b1_runs_and_the_b2_refusal(self):
        deploy_p15_wo_39(self.sb)
        local_evidence_before_b8(self.sb.root)
        r, d = self.b1()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        ex = [s for s in self.scripts() if s["script"] == "run-bounded-pipeline.sh" and "--execute" in s["argv"]]
        self.assertEqual([flag(s["argv"], "--attempt") for s in ex], ["8"])
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"]), ("SUCCEEDED", 8))
        self.assertTrue(d.endswith(os.path.join("p15-b1-hadoop-50k", "raw-run-04")))
        # the attempt-7 folders are kept as they were
        for rel in (B1_A7, B2_A7):
            self.assertEqual(helpers.load_json(os.path.join(self.sb.root, rel))["attempt"], 7, rel)

    def test_b1_at_attempt_7_is_refused_before_any_script(self):
        deploy_p15_wo_39(self.sb)
        local_evidence_before_b8(self.sb.root)
        r, d = self.b1(["--attempt", "7"])
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"]), ("REFUSED", 7))
        self.assertIn("p15-b1-hadoop-50k/raw-run-03/stage-result.json", res["failure"])
        self.assertIn("claims/course/snapshot-2026-11-25/attempt-7.json", res["failure"])
        self.assertEqual(self.scripts(), [])
        self.assertEqual(self.sb.aws_calls(), [])


class BAttempt8ManifestsTest(unittest.TestCase):
    def test_b_is_at_attempt_8_and_chained_through_the_new_output_dirs(self):
        self.assertEqual(B_ATTEMPT, 8)
        self.assertEqual(B_OUT, {"p15-b1-hadoop-50k": "target/experiments/p15-b1-hadoop-50k/raw-run-04",
                                 "p15-b2-er-50k": "target/experiments/p15-b2-er-50k/raw-run-02",
                                 "p15-b3-spark-50k": "target/experiments/p15-b3-spark-50k/raw-run-01",
                                 "p15-b4-loader-50k": "target/experiments/p15-b4-loader-50k/raw-run-01"})
        prev = None
        for mid in B:
            m = load(mid)
            self.assertEqual((flag(m["command"], "--attempt"), m["resourceLimits"]["attempt"]), ("8", 8), mid)
            self.assertEqual((m["outputDir"], m["metricLocations"][0]), (B_OUT[mid], B_OUT[mid]), mid)
            self.assertEqual(flag(m["command"], "--previous"), prev, mid)
            prev = m["outputDir"]
        self.assertEqual(flag(load(B[1])["command"], "--previous"), "target/experiments/p15-b1-hadoop-50k/raw-run-04")
        self.assertEqual(flag(load(B[2])["command"], "--previous"), "target/experiments/p15-b2-er-50k/raw-run-02")
        self.assertEqual(flag(load(B[3])["command"], "--previous"), "target/experiments/p15-b3-spark-50k/raw-run-01")

    def test_no_other_value_changed(self):
        # the values P15-WO-40/40a/40c set; P15-WO-44 changes only attempt, outputDir, metricLocations[0],
        # --previous and retryReason
        cost = {"p15-b1-hadoop-50k": 0.76, "p15-b2-er-50k": 0.6, "p15-b3-spark-50k": 0.99, "p15-b4-loader-50k": 4.01}
        for mid in B:
            m = load(mid)
            rl, cmd = m["resourceLimits"], m["command"]
            self.assertEqual(m["costBoundUsd"], cost[mid], mid)
            self.assertEqual(rl["experimentCostBoundUsd"], 6.36, mid)
            self.assertEqual(rl["hadoopMaxCandidatesPerMember"], 5, mid)
            self.assertEqual((rl["loaderMaxVectors"], flag(cmd, "--loader-max-vectors")), (8397, "8397"), mid)
            self.assertEqual((rl["batchMaxMinutes"], rl["pipelineMaxMinutes"], rl["erMaxPairs"]), (45, 150, 100), mid)
            self.assertEqual((rl["capacityMode"], rl["emrNodesMin"], rl["emrNodesMax"]), ("managed", 2, 3), mid)
            self.assertEqual((flag(cmd, "--snapshot"), rl["snapshotLabel"]), (SB, SB), mid)
            self.assertEqual((flag(cmd, "--write-profile"), flag(cmd, "--read-profile")),
                             ("scholarchain-tf", "scholarchain-readonly"), mid)
            self.assertEqual((rl["datasetObject"], rl["datasetObjectBytes"], rl["datasetObjectSha256"]),
                             ("dblp-2026-11-01-head-4340672.xml", 25315029,
                              "2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9"), mid)
            self.assertEqual((rl["datasetPrefixCompressedBytes"], rl["datasetPrefixSha256"]),
                             (4340672, "d04b226cbaf0201bdab6d8a3d744fab506552727af59ec612af347496c20e951"), mid)
            self.assertNotIn("retryOf", rl, mid)
        self.assertEqual(flag(load(B[0])["command"], "--hadoop-max-candidates-per-member"), "5")
        for mid in (B[0], B[2]):
            self.assertEqual(flag(load(mid)["command"], "--pipeline-max-minutes"), "150", mid)
        for mid in (B[1], B[3]):
            self.assertEqual(flag(load(mid)["command"], "--batch-max-minutes"), "45", mid)
        self.assertEqual(flag(load(B[1])["command"], "--er-max-pairs"), "100")
        self.assertEqual((flag(load(B[3])["command"], "--vector-cap"), load(B[3])["resourceLimits"]["vectorCap"]),
                         ("8397", 8397))

    def test_b1_retry_reason_appends_the_attempt_7_account(self):
        reason = load(B[0])["resourceLimits"]["retryReason"]
        # the P15-WO-40b and P15-WO-40c accounts are kept, in order, and P15-WO-44's comes last
        self.assertTrue(reason.startswith("P15-WO-40b, updated in place (not a retry manifest): B1 at --attempt 1"))
        self.assertLess(reason.index("P15-WO-40c, updated in place again"), reason.index("P15-WO-44, updated in place again"))
        tail = reason[reason.index("P15-WO-44, updated in place again"):]
        for part in ("B1 at --attempt 7", "raw-run-03", "runner dir 20261122T063838Z", "headSha 91a5717",
                     "j-07305501IRSX64LOOR87", "run-7a83e0dad331461d1d7c784e9f91b3b4", "SUCCEEDED",
                     "superseded only by the chain rule", "B2 at --attempt 7", "p15-b2-er-50k/raw-run-01",
                     "runner dir 20261122T070735Z", "kept and labelled FAILED", "entity-resolution:12", "exited 6",
                     ER_ERROR, "JDK 17 UTF-8 encoding Int overflow", "P15-WO-43", "3bdbe31", "entity-resolution:13",
                     "loader:13", HADOOP_JAR, SPARK_JAR, "chain rule", "Fix ER, restart B",
                     "snapshot-2026-11-25/attempt-7.json", "--attempt 8", "raw-run-04", "raw-run-02",
                     "B3 and B4 never ran and keep raw-run-01", "Earlier raw folders are kept"):
            self.assertIn(part, tail, part)

    def test_b2_retry_reason_states_its_attempt_7_refusal(self):
        reason = load(B[1])["resourceLimits"]["retryReason"]
        self.assertTrue(reason.startswith("P15-WO-44, updated in place (not a retry manifest): B2 at --attempt 7"))
        for part in ("target/experiments/p15-b2-er-50k/raw-run-01", "runner dir 20261122T070735Z", "headSha 804aa7f",
                     "--previous target/experiments/p15-b1-hadoop-50k/raw-run-03", "kept and labelled FAILED",
                     "entity-resolution:12", "exited 6", ER_ERROR, "JDK 17 UTF-8 encoding Int overflow", "P15-WO-43",
                     "3bdbe31", "entity-resolution:13", HADOOP_JAR, SPARK_JAR, "B1 at --attempt 7",
                     "20261122T063838Z", "j-07305501IRSX64LOOR87", "run-7a83e0dad331461d1d7c784e9f91b3b4", "SUCCEEDED",
                     "superseded only by the chain rule", "Fix ER, restart B", "--attempt 8", "raw-run-02",
                     "raw-run-01 keeps the attempt-7 refusal", "raw-run-04", "Earlier raw folders are kept"):
            self.assertIn(part, reason, part)
        for mid in B[2:]:
            self.assertNotIn("retryReason", load(mid)["resourceLimits"], mid)


if __name__ == "__main__":
    unittest.main()
