"""C's retry (P15-WO-27): the ADDED manifest p15-c-embedding-backlog-r2. C is not a stage chain, so
stage_run.py's retry rule does not apply; the rules are "a failed run is kept and labelled" and
scripts/run-experiment.sh's "outputDir must not exist or be empty". So the retry keeps the canonical
command and bounds and gets a new outputDir. Attempt 1 (raw-run-01) sent 0 of 300 (every
send-message-batch exited 252, ParamValidation, file:///dev/stdin); the vector ledger (/2) counts it
as 0, so C-r2's 300 fit the 9,903-vector plan. Offline: fakes only."""

import json
import os
import shutil
import unittest

import helpers
import test_e2e
from helpers import Sandbox
from test_manifests import validate

import sc_vectors

CID = "p15-c-embedding-backlog"
RID = CID + "-r2"
PV = "aws: [ERROR]: An error occurred (ParamValidation): Error parsing parameter 'cli-input-json': Invalid JSON received."


def path(mid):
    return os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json")


def load(mid):
    return helpers.load_json(path(mid))


class CRetryManifestTest(unittest.TestCase):
    def test_it_validates_against_the_runner_schema(self):
        self.assertEqual(validate(path(RID)), (0, "OK"))

    def test_it_differs_from_the_canonical_only_by_id_outputdir_and_retry_text(self):
        o, r = load(CID), load(RID)
        self.assertEqual(r["id"], RID)
        self.assertEqual(r["command"], o["command"])
        for k in ("schemaVersion", "region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "description"):
            self.assertEqual(r[k], o[k], k)
        self.assertEqual(r["outputDir"], "target/experiments/%s/raw-run-01" % RID)
        self.assertNotEqual(r["outputDir"], o["outputDir"])
        self.assertEqual(r["metricLocations"], [r["outputDir"]] + o["metricLocations"][1:])
        rl, ol = r["resourceLimits"], o["resourceLimits"]
        changed = {k for k in set(rl) | set(ol) if rl.get(k) != ol.get(k)}
        self.assertEqual(changed, {"snapshotLabel", "retryOf", "retryReason", "retryProcedure"})
        # the jobs' run ID follows the experiment ID (jobs.experiment_run_id), so the text names the r2 ID
        self.assertEqual(rl["snapshotLabel"], ol["snapshotLabel"].replace("'%s/1'" % CID, "'%s/1'" % RID))
        self.assertEqual((rl["vectorBudget"], rl["messages"], rl["retryOf"]), (300, 300, CID))
        for part in ("252", "Invalid JSON received", "file:///dev/stdin", "0 of 300", "P15-WO-27"):
            self.assertIn(part, rl["retryReason"])

    def test_the_vector_plan_still_fits_with_attempt_1_counted_as_zero(self):
        a = int(load("p15-a4-loader-10k-r4")["resourceLimits"]["vectorCap"])
        b = 8600  # B4's manifest share when C-r2 was added (P15-WO-40 later set it to 8,397: test_wo40_b_cap)
        c2 = load(RID)["resourceLimits"]["vectorBudget"]
        self.assertEqual(a + 0 + c2 + 3 + b, 9903)
        self.assertLessEqual(a + 0 + c2 + 3 + b, sc_vectors.PROJECT_CAP)


class CRetryRunTest(unittest.TestCase):
    """C-r2 through the fakes after a kept attempt-1 directory like the real one (30 refused sends)."""

    def setUp(self):
        self.sb = Sandbox(RID, max_queries=300, wall=3600, cost=0.3)
        test_e2e.common_collect(self.sb)
        d = os.path.join(self.sb.root, "target", "experiments", CID, "raw-run-01")
        os.makedirs(d)
        with open(os.path.join(d, "run-context.json"), "w") as f:
            json.dump({"experimentId": CID, "startedAt": "2026-11-21T17:56:56.841Z",
                       "argv": load(CID)["command"]}, f)
        with open(os.path.join(d, "sent.jsonl"), "w") as f:
            for b in range(30):
                f.write(json.dumps({"entries": ["e%04d" % (10 * b + i) for i in range(1, 11)], "exitCode": 252,
                                    "successful": 0, "failed": "not recorded"}) + "\n")
        with open(os.path.join(d, "aws-calls.jsonl"), "w") as f:
            for _ in range(30):
                f.write(json.dumps({"operation": "send-message-batch", "exitCode": 252, "stderrHead": PV}) + "\n")

    def tearDown(self):
        self.sb.close()

    def test_the_retry_sends_300_and_its_ledger_counts_attempt_1_as_zero(self):
        sb = self.sb
        test_e2e.queue_sample(sb, 1, 0, 0, 0, 0)
        test_e2e.queue_sample(sb, 2, 290, 10, 1, 1)
        test_e2e.queue_sample(sb, 3, 0, 0, 1, 1)
        test_e2e.queue_sample(sb, 4, 0, 0, 0, 0)
        r = sb.run("experiments/embedding/backlog.py", load(RID)["command"][1:])
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sends = [c for c in sb.aws_calls() if c["operation"] == "send-message-batch"]
        self.assertEqual(len(sends), 30)
        self.assertTrue(all(c["inputError"] is None for c in sends))
        s = sb.json("summary.json")
        self.assertEqual((s["messagesSent"], s["messagesAcceptedBySqs"]), (300, 300))
        led = sb.json("run-context.json")["vectorLedger"]
        # the version of the code under test: /2 when C-r2 ran, /3 since P15-WO-53 (nested redacted copies read)
        self.assertEqual((led["used"], led["ledgerVersion"]), (0, "experiment-vector-ledger/3"))
        self.assertEqual(led["runs"][0]["run"], [CID, "2026-11-21T17:56:56.841Z"])


if __name__ == "__main__":
    unittest.main()
