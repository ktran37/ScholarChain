"""C's third attempt (P15-WO-33): the ADDED manifest p15-c-embedding-backlog-r3. C-r2 (P15-WO-31)
exited 3 although its scaling cycle completed, because of collector defects fixed in P15-WO-33; it
is kept and labelled, and C-r3 keeps the canonical command and bounds with a new outputDir.

Vector cap arithmetic (experiments/lib/sc_vectors.py counts each run once, by experiment ID and
start time; the jobs' vector keys derive from the experiment ID, so C-r3 writes up to 300 NEW keys):
A 1,000 + C attempt 1 0 + C-r2 300 + C-r3 300 + F 3 = 1,603 before B; with B's 8,600 that is
10,203 > 10,000. C and F still pass their pre-flight; B's loader cap is min(8,600, 10,000 - 1,603)
= 8,397 by the existing loader_cap rule (P15-WO-40 later set B4's manifest cap to that 8,397). Offline: fakes only."""

import json
import os
import unittest

import helpers
import test_e2e
from helpers import Sandbox
from test_manifests import validate

import sc_experiment as E
import sc_vectors

CID = "p15-c-embedding-backlog"
R2 = CID + "-r2"
RID = CID + "-r3"


def path(mid):
    return os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json")


def load(mid):
    return helpers.load_json(path(mid))


class CRetry3ManifestTest(unittest.TestCase):
    def test_it_validates_against_the_runner_schema(self):
        self.assertEqual(validate(path(RID)), (0, "OK"))

    def test_it_differs_from_r2_only_by_id_outputdir_and_retry_text(self):
        o, r = load(R2), load(RID)
        self.assertEqual(r["id"], RID)
        self.assertEqual(r["command"], o["command"])
        self.assertEqual(r["command"], load(CID)["command"])
        for k in ("schemaVersion", "region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "description"):
            self.assertEqual(r[k], o[k], k)
        self.assertEqual(r["outputDir"], "target/experiments/%s/raw-run-01" % RID)
        self.assertEqual(r["metricLocations"], [r["outputDir"]] + o["metricLocations"][1:])
        rl, ol = r["resourceLimits"], o["resourceLimits"]
        changed = {k for k in set(rl) | set(ol) if rl.get(k) != ol.get(k)}
        self.assertEqual(changed, {"snapshotLabel", "retryReason", "retryProcedure", "vectorCapShare"})
        self.assertEqual(rl["snapshotLabel"], ol["snapshotLabel"].replace("'%s/1'" % R2, "'%s/1'" % RID))
        self.assertEqual((rl["vectorBudget"], rl["messages"], rl["retryOf"]), (300, 300, CID))
        for part in ("p15-c-embedding-backlog-r2", "P15-WO-31", "P15-WO-33", "Setting desired count to N.",
                     "embedding_worker_run", "Fix both, restart A"):
            self.assertIn(part, rl["retryReason"])
        self.assertIn("A1-r5", rl["retryProcedure"])
        self.assertIn("8,397", rl["vectorCapShare"])

    def test_the_cap_arithmetic_with_c_r3_counted(self):
        a = int(load("p15-a4-loader-10k-r5")["resourceLimits"]["vectorCap"])
        b = int(load("p15-b4-loader-50k")["resourceLimits"]["vectorCap"])
        c2, c3 = load(R2)["resourceLimits"]["vectorBudget"], load(RID)["resourceLimits"]["vectorBudget"]
        before_b = a + 0 + c2 + c3 + 3
        self.assertEqual(before_b, 1603)
        self.assertEqual(before_b + 8600, 10203)  # B's share when C-r3 was added no longer fitted in full
        # P15-WO-40: B4's manifest cap is now exactly what the ledger leaves
        self.assertEqual(before_b + b, sc_vectors.PROJECT_CAP)
        self.assertEqual(min(b, sc_vectors.PROJECT_CAP - before_b), 8397)


class CRetry3LedgerTest(unittest.TestCase):
    """The ledger counts C-r2 and C-r3 as two runs (300 each), and B's loader cap shrinks to fit."""

    def setUp(self):
        self.sb = Sandbox(RID, max_queries=300, wall=3600, cost=0.3)

    def tearDown(self):
        self.sb.close()

    def c_run(self, eid, started):
        d = self.sb.stage_dir(eid)
        st = E.RawStore(d)
        st.write_json("run-context.json", {"experimentId": eid, "startedAt": started, "argv": load(CID)["command"]})
        st.write_json("summary.json", {"schema": "experiment-c-summary-v1", "messagesSent": 300,
                                       "messagesAcceptedBySqs": 300, "workerTotals": "not recorded"})

    def test_two_c_runs_and_a_and_f_leave_8397_for_b(self):
        self.c_run(R2, "2026-11-21T20:25:09.425Z")
        self.c_run(RID, "2026-11-22T09:00:00.000Z")
        d = self.sb.stage_dir("p15-a4-loader-10k-r5")
        st = E.RawStore(d)
        st.write_json("run-context.json", {"experimentId": "p15-a4-loader-10k-r5", "startedAt": "2026-11-22T08:00:00.000Z"})
        st.write_json("stage-result.json", {"stage": "loader", "status": "SUCCEEDED", "window": {"start": "x", "end": "y"},
                                            "effectiveVectorCap": 1000, "ids": {"sparkRunId": "run-" + "a" * 32}})
        f = self.sb.stage_dir("p15-f-failure-recovery")
        st = E.RawStore(f)
        st.write_json("run-context.json", {"experimentId": "p15-f-failure-recovery", "startedAt": "2026-11-22T10:00:00.000Z"})
        st.write_json("summary.json", {"schema": "experiment-f-summary-v1", "messagesSent": 5,
                                       "observedWorkerTotals": {"written": 3}})
        led = sc_vectors.ledger(self.sb.root)
        self.assertEqual(led["used"], 1603)
        self.assertEqual(sorted(r["vectors"] for r in led["runs"]), [3, 300, 300, 1000])
        cap, _ = sc_vectors.loader_cap(self.sb.root, 8600)
        self.assertEqual(cap, 8397)


class CRetry3RunTest(unittest.TestCase):
    """C-r3 through the fakes after a kept C-r2 directory: 300 sent, the stored check applied."""

    def setUp(self):
        self.sb = Sandbox(RID, max_queries=300, wall=3600, cost=0.3)
        test_e2e.common_collect(self.sb)

    def tearDown(self):
        self.sb.close()

    def test_the_retry_sends_300_and_the_ledger_counts_c_r2(self):
        d = self.sb.stage_dir(R2)
        st = E.RawStore(d)
        st.write_json("run-context.json", {"experimentId": R2, "startedAt": "2026-11-21T20:25:09.425Z",
                                           "argv": load(CID)["command"]})
        st.write_json("summary.json", {"schema": "experiment-c-summary-v1", "messagesSent": 300,
                                       "messagesAcceptedBySqs": 300, "workerTotals": "not recorded"})
        sb = self.sb
        test_e2e.queue_sample(sb, 1, 0, 0, 0, 0)
        test_e2e.queue_sample(sb, 2, 290, 10, 1, 1)
        test_e2e.queue_sample(sb, 3, 0, 0, 1, 1)
        test_e2e.queue_sample(sb, 4, 0, 0, 0, 0)
        r = sb.run("experiments/embedding/backlog.py", load(RID)["command"][1:])
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = sb.json("summary.json")
        self.assertEqual((s["messagesSent"], s["scaleOutEvents"], s["scaleInEvents"], s["storedCheck"]["result"]),
                         (300, 1, 1, "pass"))
        led = sb.json("run-context.json")["vectorLedger"]
        self.assertEqual(led["used"], 300)
        self.assertEqual(json.dumps(led["runs"][0]["run"]), json.dumps([R2, "2026-11-21T20:25:09.425Z"]))


if __name__ == "__main__":
    unittest.main()
