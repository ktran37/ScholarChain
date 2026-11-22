"""P15-WO-40c: B1 at attempt 6 (target/experiments/p15-b1-hadoop-50k/raw-run-02, runner dir 20261122T055022Z)
started execution course-snapshot-2026-11-25-a6-20261122T055025Z, which failed at the EMR CreateClusterManaged
state ("The instance fleet (SpotTask) should have a value of one or greater ..."; an infrastructure defect fixed
in P15-WO-42). No cluster and no output, but scripts/run-bounded-pipeline.sh wrote its attempt-6 claim before
start-execution, so attempt 6 is used. B never produced a usable stage, so B1-B4 are updated in place to
--attempt 7, B1 to raw-run-03 (raw-run-01 and raw-run-02 keep the two failed runs), and B2's --previous to it.
The B manifests state the capacity neutrally ("managed capacity, up to 3 nodes"): P15-WO-42 may change the
fleet layout, so no manifest names a Spot task fleet or a fleet target.
P15-WO-44 moved B on to --attempt 8 (test_wo44_attempt8.py); the attempt-7 tests here replay B1 at attempt 7 in
raw-run-03 explicitly, and the manifest test asserts that B left attempt 7 together.

Offline: fakes only, no AWS, no git."""

import json
import os
import sys
import unittest

import helpers
from test_stages import StageBase
from test_wo40_b_cap import B, B_ATTEMPT, B_OUT, deploy_p15_wo_39, flag, load
from test_wo40b_attempt import B1_RECORD_TEXT, claim, write_json

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402

A6_ERROR = ("The instance fleet (SpotTask) should have a value of one or greater for either targetOnDemandCapacity "
            "or targetSpotCapacity")


def b1_failed_run(root, run, attempt, window):
    """B1's kept stage results as the runner left them (FAILED, script started: window recorded)."""
    return write_json(root, "target/experiments/p15-b1-hadoop-50k/%s/stage-result.json" % run,
                      {"schema": "experiment-stage-result-v1", "stage": "hadoop", "experiment": "b",
                       "snapshot": "snapshot-2026-11-25", "attempt": attempt, "status": "FAILED", "window": window})


def local_evidence_before_b7(root):
    """The local evidence present before B at attempt 7: A's five claims (snapshot-2026-11-20), B1's
    attempt-1 refusal (raw-run-01; refused by the script's S3 check, so no claim) and attempt-6 failure
    (raw-run-02) with the attempt-6 claim (snapshot-2026-11-25)."""
    for n in range(1, 6):
        claim(root, "snapshot-2026-11-20", n)
    b1_failed_run(root, "raw-run-01", 1, {"start": "2026-11-22T05:25:44.266Z", "end": "2026-11-22T05:25:54.420Z"})
    b1_failed_run(root, "raw-run-02", 6, {"start": "2026-11-22T05:50:25.453Z", "end": "2026-11-22T05:50:38.220Z"})
    claim(root, "snapshot-2026-11-25", 6, capacityMode="managed")


class Attempt7PreflightTest(StageBase):
    # P15-WO-44: the manifest is at attempt 8 (raw-run-04); attempt 7 is replayed in raw-run-03, as it ran
    A7_OUT = "target/experiments/p15-b1-hadoop-50k/raw-run-03"

    def b1(self, extra=(), out=A7_OUT):
        m = load(B[0])
        self.sb.record(flag(m["command"], "--record"), B1_RECORD_TEXT)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra),
                        self.sb.stage_env(B[0], out))
        return r, os.path.join(self.sb.root, out)

    def test_attempts_1_to_6_are_used_and_7_is_not(self):
        local_evidence_before_b7(self.sb.root)
        for n in range(1, 7):
            self.assertNotEqual(stage_run.hadoop_attempt_uses(self.sb.root, n), [], n)
        self.assertEqual(stage_run.hadoop_attempt_uses(self.sb.root, 6), [
            "target/experiments/p15-b1-hadoop-50k/raw-run-02/stage-result.json",
            "build/bounded-run-report/claims/course/snapshot-2026-11-25/attempt-6.json"])
        self.assertEqual(stage_run.hadoop_attempt_uses(self.sb.root, 7), [])

    def test_the_attempt_6_claim_alone_burns_attempt_6(self):
        # the failure left a claim but no cluster and no output: the claim is enough
        claim(self.sb.root, "snapshot-2026-11-25", 6, capacityMode="managed")
        self.assertEqual(stage_run.hadoop_attempt_uses(self.sb.root, 6),
                         ["build/bounded-run-report/claims/course/snapshot-2026-11-25/attempt-6.json"])

    def test_b1_at_attempt_7_runs_after_the_two_failed_b1_runs(self):
        deploy_p15_wo_39(self.sb)
        local_evidence_before_b7(self.sb.root)
        r, d = self.b1(["--attempt", "7"])
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        ex = [s for s in self.scripts() if s["script"] == "run-bounded-pipeline.sh" and "--execute" in s["argv"]]
        self.assertEqual([flag(s["argv"], "--attempt") for s in ex], ["7"])
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"]), ("SUCCEEDED", 7))
        self.assertTrue(d.endswith(os.path.join("p15-b1-hadoop-50k", "raw-run-03")))

    def test_b1_at_attempt_6_is_refused_before_any_script(self):
        deploy_p15_wo_39(self.sb)
        local_evidence_before_b7(self.sb.root)
        r, d = self.b1(["--attempt", "6"])
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"]), ("REFUSED", 6))
        self.assertIn("p15-b1-hadoop-50k/raw-run-02/stage-result.json", res["failure"])
        self.assertIn("claims/course/snapshot-2026-11-25/attempt-6.json", res["failure"])
        self.assertEqual(self.scripts(), [])
        self.assertEqual(self.sb.aws_calls(), [])


class BAttempt7ManifestsTest(unittest.TestCase):
    def test_b_left_attempt_7_together_and_b1_no_longer_writes_raw_run_03(self):
        # P15-WO-44: was test_b_is_at_attempt_7_and_b1_writes_raw_run_03; B is at B_ATTEMPT (8) now
        self.assertGreater(B_ATTEMPT, 7)
        self.assertNotEqual(B_OUT[B[0]], "target/experiments/p15-b1-hadoop-50k/raw-run-03")
        for mid in B:
            m = load(mid)
            self.assertEqual((flag(m["command"], "--attempt"), m["resourceLimits"]["attempt"]),
                             (str(B_ATTEMPT), B_ATTEMPT), mid)
            self.assertNotIn("raw-run-03", m["outputDir"], mid)
        self.assertEqual(flag(load(B[1])["command"], "--previous"), B_OUT[B[0]])

    def test_b1_retry_reason_cites_the_attempt_6_run(self):
        reason = load(B[0])["resourceLimits"]["retryReason"]
        for part in ("P15-WO-40c", "--attempt 6", "raw-run-02", "20261122T055022Z", "headSha 431700b",
                     "course-snapshot-2026-11-25-a6-20261122T055025Z", "CreateClusterManaged", A6_ERROR, "P15-WO-42",
                     "kept and labelled FAILED", "no cluster was created and no output was written",
                     "attempt-6 claim", "before start-execution", "snapshot-2026-11-25/attempt-6.json",
                     "--attempt 7", "raw-run-03", "managed capacity, up to 3 nodes"):
            self.assertIn(part, reason, part)
        # the attempt-1 account (P15-WO-40b) is kept, not replaced
        self.assertTrue(reason.startswith("P15-WO-40b, updated in place (not a retry manifest): B1 at --attempt 1"))

    def test_capacity_is_stated_neutrally(self):
        # P15-WO-42 may change the fleet layout: no manifest names a Spot task fleet or a fleet target; the only
        # "Spot" left is the verbatim attempt-6 error quoted in B1's retryReason
        for mid in B:
            m = load(mid)
            self.assertNotIn("emrSpotTaskFleetTarget", m["resourceLimits"], mid)
            rl = dict(m["resourceLimits"])
            rl.pop("retryReason", None)
            text = json.dumps({"description": m["description"], "resourceLimits": rl})
            self.assertNotIn("spot", text.lower(), mid)
            self.assertNotIn("primary + core", text, mid)
            self.assertEqual((m["resourceLimits"]["capacityMode"], m["resourceLimits"]["emrNodesMax"]), ("managed", 3), mid)
        for mid in B[1:]:
            self.assertIn("EMR managed scaling (managed capacity, up to 3 nodes; bounds re-set in P15-WO-40)",
                          load(mid)["description"], mid)
        self.assertIn("EMR managed scaling (at most 3 nodes; bounds re-set in P15-WO-40)", load(B[0])["description"])
        for mid in (B[0], B[2]):
            self.assertIn("(managed capacity, up to 3 nodes, each bounded by m6g.xlarge on demand",
                          load(mid)["resourceLimits"]["stageCostBoundScope"], mid)


if __name__ == "__main__":
    unittest.main()
