"""A's attempt-4 restart (P15-WO-27): the four committed retry manifests p15-a1..a4-*-r4. README
"Retry procedure", row A1, applied again after A3 attempt 3 (p15-a3-spark-10k-r3) FAILED (Wrong FS in
PassThrough.copyFile, Export.scala:457) and its fix (P15-WO-26, modules/spark) changed code outside
docs/agent-runs/: A1-A4 rerun with --attempt 4, new outputDirs, new records, same snapshot, bounds,
capacity, vector cap and Spark-runtime deviation. The checks are the attempt-3 ones (test_retry_a_r3)
with N = 4; the canonical, r2 and r3 manifests must stay as they were. Offline: no AWS, no git."""

import unittest

import test_retry_a_r3 as r3  # module import only, so discovery does not run the attempt-3 classes twice


class Attempt4(r3.AttemptParams):
    N = 4
    PRIOR = {"-r2": 2, "-r3": 3}


class AAttempt4ManifestsTest(Attempt4, r3.AAttempt3ManifestsTest):
    def test_the_retry_reason_names_the_a3_r3_failure_and_its_fix(self):
        for cid in r3.CHAIN:
            reason = r3.load(cid + "-r4")["resourceLimits"]["retryReason"]
            for part in ("p15-a3-spark-10k-r3", "Wrong FS in PassThrough.copyFile", "Export.scala:457", "P15-WO-26"):
                self.assertIn(part, reason, cid)

    def test_the_r4_records_are_the_named_ones(self):
        self.assertEqual(sorted(self.record().values()), sorted([
            "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop-r4.md",
            "docs/agent-runs/phase-15/human-gate-batch-p15-a-er-r4.md",
            "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-spark-r4.md",
            "docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r4.md"]))


class AAttempt4ChainTest(Attempt4, r3.AAttempt3ChainTest):
    pass


if __name__ == "__main__":
    unittest.main()
