"""A's attempt-5 restart (P15-WO-33): the four committed retry manifests p15-a1..a4-*-r5. README
"Retry procedure", row A1, applied again after A3 attempt 4 (p15-a3-spark-10k-r4) FAILED on the
first loader export write (ClassNotFoundException DirectFileOutputCommitter, LoaderExport.scala:262)
and its fix (P15-WO-32, infra/terraform) and the collector fixes (P15-WO-33, experiments/) changed
code outside docs/agent-runs/: A1-A4 rerun with --attempt 5, new outputDirs, new records
(human-gate-{pipeline,batch}-p15-a-{hadoop,er,spark,loader}-r5.md), same snapshot, bounds, capacity,
vector cap and Spark-runtime deviation. The checks are the attempt-3 ones (test_retry_a_r3) with
N = 5; the canonical, r2, r3 and r4 manifests must stay as they were. Offline: no AWS, no git."""

import unittest

import test_retry_a_r3 as r3  # module import only, so discovery does not run the attempt-3 classes twice


class Attempt5(r3.AttemptParams):
    N = 5
    PRIOR = {"-r2": 2, "-r3": 3, "-r4": 4}


class AAttempt5ManifestsTest(Attempt5, r3.AAttempt3ManifestsTest):
    def test_the_retry_reason_names_the_a3_r4_failure_and_its_fixes(self):
        for cid in r3.CHAIN:
            reason = r3.load(cid + "-r5")["resourceLimits"]["retryReason"]
            for part in ("p15-a3-spark-10k-r4", "DirectFileOutputCommitter", "LoaderExport.scala:262", "P15-WO-32",
                         "P15-WO-33", "Fix both, restart A"):
                self.assertIn(part, reason, cid)

    def test_the_r5_records_are_the_named_ones(self):
        self.assertEqual(sorted(self.record().values()), sorted([
            "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop-r5.md",
            "docs/agent-runs/phase-15/human-gate-batch-p15-a-er-r5.md",
            "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-spark-r5.md",
            "docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r5.md"]))

    def test_each_r5_differs_from_its_r4_only_by_attempt_record_chain_and_reason(self):
        for cid in r3.CHAIN:
            a, b = r3.load(cid + "-r4"), r3.load(cid + "-r5")
            ra, rb = a["resourceLimits"], b["resourceLimits"]
            changed = {k for k in set(ra) | set(rb) if ra.get(k) != rb.get(k)}
            self.assertEqual(changed - {"attempt", "approvalRecordStage", "previousStage", "retryReason"}, set(), cid)
            for k in ("schemaVersion", "region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "description"):
                self.assertEqual(a[k], b[k], (cid, k))


class AAttempt5ChainTest(Attempt5, r3.AAttempt3ChainTest):
    pass


if __name__ == "__main__":
    unittest.main()
