"""P15-WO-45: the first loader resume pass of B attempt 8, experiments/p15-b4-loader-50k-r1 (README 'Retry
procedure', row A4; row 'B, any stage: as A'). B4 (p15-b4-loader-50k, raw-run-01, runner dir 20261122T154808Z)
ran the loader on loader:13 over B3's Spark run run-6754312695924b7e3721448d02a21ed1 and ended PARTIAL: batch_run
INCOMPLETE, task exit 5, stage exit 3, FAILED (kept); portVectorsPut 8397 (the cap), entries LOADED 12,
SUBMITTED 10 (pending), NOT_SELECTED 57. LoadModel.scala:517: "a pending load leaves the run PARTIAL; the next
pass asks again". The retry differs from B4 only in id, --record (and approvalRecordStage), outputDir,
metricLocations[0], and the new retryOf and retryReason, as A4-r5-r1 and A4-r5-r2 (P15-WO-35b) differ from their
predecessors. It keeps --attempt 8 and --previous B3's raw-run-01, so stage_run's retry rule (canonical
p15-b4-loader-50k) and attempt check accept it, and it reuses the pinned --vector-cap 8397: the ledger stays at
1,603 + 8,397 = 10,000 and this pass is not counted again.

Offline: fakes only, no AWS, no git."""

import hashlib
import json
import os
import shutil
import sys
import tempfile
import unittest

import helpers
from test_manifests import validate
from test_stages import StageBase, batch_record
import test_wo40_b_cap as wo40  # module import only, so discovery does not run the WO-40 classes twice

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_experiment as E  # noqa: E402
import sc_vectors  # noqa: E402

B, SB, load, flag, path = wo40.B, wo40.SB, wo40.load, wo40.flag, wo40.path
B4 = B[3]
R1 = "p15-b4-loader-50k-r1"
R1_RECORD = "docs/agent-runs/phase-15/human-gate-batch-p15-b-loader-r1.md"
R1_OUT = "target/experiments/p15-b4-loader-50k-r1/raw-run-01"
B3_OUT = "target/experiments/p15-b3-spark-50k/raw-run-01"
B4_OUT = "target/experiments/p15-b4-loader-50k/raw-run-01"
# the manifestSha256 of B4's run record (target/experiments/p15-b4-loader-50k/20261122T154808Z/run-record.json):
# the B4 manifest is not changed by the retry
B4_RAN_SHA256 = "9c78b9e7ea62d58de98eb444647b0561babedb76b6f021cd702a03d3aa6b84f2"
B_SPARK_RUN = "run-6754312695924b7e3721448d02a21ed1"
# B4's batch_run counters (target/experiments/p15-b4-loader-50k/raw-run-01/collected-summary.json)
B4_COUNTERS = {"attempt": 187, "entries": 79, "entriesLOADED": 12, "entriesNOT_SELECTED": 57, "entriesSUBMITTED": 10,
               "neptuneLoads": 2, "portItemsWritten": 975287, "portMessagesDeleted": 0, "portMessagesReceived": 0,
               "portMessagesSent": 0, "portNeptuneLoadsSubmitted": 2, "portNeptuneSubmitsUnknown": 0,
               "portObjectsCreated": 15407, "portVectorsPut": 8397, "rejectionObjects": 0, "vectorCap": 8397,
               "vectorsWithheldByCap": 155674}
# the fields A4-r5-r1 and A4-r5-r2 changed against their predecessors (retryOf and retryReason are new here)
ALLOWED = {".id", ".command[18]", ".resourceLimits.approvalRecordStage", ".outputDir", ".metricLocations[0]",
           ".resourceLimits.retryOf", ".resourceLimits.retryReason"}


def flat(o, p=""):
    if isinstance(o, dict):
        for k, v in o.items():
            yield from flat(v, p + "." + k)
    elif isinstance(o, list):
        for i, v in enumerate(o):
            yield from flat(v, p + "[%d]" % i)
    else:
        yield p, o


def field_diff(a, b):
    fa, fb = dict(flat(a)), dict(flat(b))
    return {k for k in set(fa) | set(fb) if fa.get(k, KeyError) != fb.get(k, KeyError)}


def manifests_root(root):
    """root/experiments/<id>/manifest.json for every p15-* manifest of the tree under test (the mutant copy under
    mutants.py): what retry_rule_problems reads as the committed originals."""
    for mid in sorted(os.listdir(helpers.SCRIPTS_EXPERIMENTS)):
        src = os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json")
        if mid.startswith("p15-") and os.path.isfile(src):
            os.makedirs(os.path.join(root, "experiments", mid), exist_ok=True)
            shutil.copyfile(src, os.path.join(root, "experiments", mid, "manifest.json"))


ADDED = ("A", "experiments/%s/manifest.json" % R1)
TESTS_TOO = [("A", "experiments/tests/test_retry_b4_r1.py"), ("M", "experiments/tests/mutants.py")]


class B4R1ManifestTest(unittest.TestCase):
    def test_it_validates_and_differs_from_b4_only_in_the_retry_fields(self):
        self.assertEqual(validate(path(R1)), (0, "OK"))
        self.assertEqual(field_diff(load(B4), load(R1)), ALLOWED)
        # the same field set as A's two resume manifests (retryOf there changed, here it is new)
        for old, new in (("p15-a4-loader-10k-r5", "p15-a4-loader-10k-r5-r1"),
                         ("p15-a4-loader-10k-r5-r1", "p15-a4-loader-10k-r5-r2")):
            self.assertEqual(field_diff(load(old), load(new)), ALLOWED, new)

    def test_the_retry_fields(self):
        m, rl, cmd = load(R1), load(R1)["resourceLimits"], load(R1)["command"]
        self.assertEqual(m["id"], R1)
        self.assertEqual(stage_run.RETRY_SUFFIX_RE.sub("", m["id"]), B4)
        self.assertEqual((flag(cmd, "--record"), rl["approvalRecordStage"]), (R1_RECORD, R1_RECORD))
        self.assertRegex(R1_RECORD, stage_run.RECORD_RE)
        self.assertEqual((m["outputDir"], m["metricLocations"][0]), (R1_OUT, R1_OUT))
        self.assertRegex(m["outputDir"], stage_run.OUT_RE)
        self.assertEqual(m["metricLocations"][1:], load(B4)["metricLocations"][1:])
        self.assertEqual(rl["retryOf"], B4)
        self.assertNotIn("retryOf", load(B4)["resourceLimits"])
        self.assertNotIn("retryReason", load(B4)["resourceLimits"])

    def test_everything_else_is_b4s(self):
        m, rl, cmd = load(R1), load(R1)["resourceLimits"], load(R1)["command"]
        self.assertEqual(stage_run._strip_flags(cmd), stage_run._strip_flags(load(B4)["command"]))
        self.assertEqual((flag(cmd, "--attempt"), rl["attempt"]), ("8", 8))
        self.assertEqual((flag(cmd, "--previous"), flag(cmd, "--previous-id")), (B3_OUT, B[2]))
        self.assertEqual(flag(cmd, "--previous"), load(B[2])["outputDir"])
        self.assertEqual((flag(cmd, "--vector-cap"), flag(cmd, "--loader-max-vectors"), rl["vectorCap"],
                          rl["loaderMaxVectors"]), ("8397", "8397", 8397, 8397))
        self.assertEqual((flag(cmd, "--batch-max-minutes"), rl["batchMaxMinutes"]), ("45", 45))
        self.assertEqual((m["costBoundUsd"], m["wallClockBoundSeconds"], m["maxTotalQueries"], m["region"]),
                         (4.01, 3600, 1, "us-east-1"))
        self.assertEqual((flag(cmd, "--experiment"), flag(cmd, "--stage"), flag(cmd, "--snapshot")), ("b", "loader", SB))

    def test_the_b4_manifest_is_the_one_that_ran(self):
        with open(path(B4), "rb") as f:
            self.assertEqual(hashlib.sha256(f.read()).hexdigest(), B4_RAN_SHA256)

    def test_the_retry_reason_states_the_b4_pass(self):
        reason = load(R1)["resourceLimits"]["retryReason"]
        for part in ("first loader resume pass of B4 attempt 8 on the same Spark run", B_SPARK_RUN, "p15-b3-spark-50k",
                     "runner dir 20261122T154808Z", "headSha 98c5cd3", "scholarchain-course-loader:13", "PARTIAL",
                     "outcome INCOMPLETE", "task exit 5", "scripts/run-batch-task.sh exit 1", "stage_run exit 3",
                     "FAILED (kept and labelled", B4_OUT,
                     "docs/agent-runs/phase-15/verification/experiments/p15-b4-loader-50k/raw-run-01", "32a7f27",
                     "portVectorsPut 8397", "the vector cap 8397 reached", "vectorsWithheldByCap 155674",
                     "portItemsWritten 975287", "portObjectsCreated 15407", "2 Neptune bulk loads submitted",
                     "entries 79", "LOADED 12", "SUBMITTED 10 still pending", "NOT_SELECTED 57", "LoadModel.scala:511",
                     "a pending load leaves the run PARTIAL; the next pass asks again", "RunOrder.scala:51",
                     "pinned --vector-cap 8397", "this pass writes no vectors", "1,603 + 8,397 = 10,000",
                     "--attempt 8, equal to B3's attempt", "p15-a4-loader-10k-r5-r2", "P15-WO-35b", "P15-WO-45"):
            self.assertIn(part, reason, part)


class B4R1RetryRuleTest(unittest.TestCase):
    """stage_run's retry rule and attempt check, offline, over copies of the manifests under test."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r1-")
        manifests_root(self.root)

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_the_retry_rule_accepts_the_added_r1_manifest(self):
        self.assertEqual(stage_run.retry_rule_problems([ADDED], "b", self.root), [])

    def test_the_retry_rule_refuses_it_with_any_other_change_since_b3(self):
        # committing this test file or mutants.py with the manifest (or after B3) would refuse the pass
        p = stage_run.retry_rule_problems([ADDED] + TESTS_TOO, "b", self.root)
        self.assertEqual(p, ["A experiments/tests/test_retry_b4_r1.py (not an experiment manifest)",
                             "M experiments/tests/mutants.py (only added retry manifests are allowed between stages)"])
        self.assertTrue(stage_run.retry_rule_problems([ADDED], "a", self.root))  # another experiment's chain

    def test_attempt_and_previous_match_b3(self):
        a = stage_run.parse_args(load(R1)["command"][1:])
        b3 = stage_run.parse_args(load(B[2])["command"][1:])
        self.assertEqual((a.experiment, a.stage, a.snapshot, a.capacity), ("b", "loader", SB, "managed"))
        self.assertEqual((a.attempt, a.snapshot, a.capacity), (b3.attempt, b3.snapshot, b3.capacity))
        self.assertEqual((a.previous, a.previous_id, a.record), (B3_OUT, B[2], R1_RECORD))
        self.assertEqual((a.vector_cap, a.loader_max_vectors, a.batch_max_minutes), (8397, 8397, 45))


class B4R1LedgerTest(unittest.TestCase):
    """The vector ledger over A, C, F, B4's PARTIAL pass and the r1 pass: the passes of one Spark run count once."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r1-ledger-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def run_dir(self, rel, files):
        d = os.path.join(self.root, *rel.split("/"))
        os.makedirs(d)
        for name, doc in files.items():
            with open(os.path.join(d, name), "w") as f:
                json.dump(doc, f)
        return d

    def loader_pass(self, rel, spark_run, cap, put, finished):
        return self.run_dir(rel, {
            "run-context.json": {"experimentId": rel.split("/")[2], "startedAt": finished},
            "stage-result.json": {"stage": "loader", "ids": {"sparkRunId": spark_run}, "window": {"start": finished},
                                  "effectiveVectorCap": cap, "finishedAt": finished},
            "collected-summary.json": {"loader": {"counters": {"portVectorsPut": put, "vectorCap": cap,
                                                               "vectorsWithheldByCap": 0}}}})

    def before_r1(self):
        self.loader_pass("target/experiments/p15-a4-loader-10k-r5-r1/raw-run-01", "run-" + "f" * 32, 1000, 1000, "1")
        self.loader_pass("target/experiments/p15-a4-loader-10k-r5-r2/raw-run-01", "run-" + "f" * 32, 1000, 0, "2")
        for eid, n in (("p15-c-embedding-backlog-r2", 300), ("p15-c-embedding-backlog-r3", 300)):
            self.run_dir("target/experiments/%s/raw-run-01" % eid, {
                "run-context.json": {"experimentId": eid, "startedAt": eid},
                "summary.json": {"schema": "experiment-c-summary-v1", "workerTotals": {"written": n},
                                 "messagesAcceptedBySqs": n}})
        self.run_dir("target/experiments/p15-f-failure-recovery/raw-run-01", {
            "run-context.json": {"experimentId": "p15-f-failure-recovery", "startedAt": "3"},
            "summary.json": {"schema": "experiment-f-summary-v1", "observedWorkerTotals": {"written": 3}}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 1603)
        self.loader_pass(B4_OUT, B_SPARK_RUN, 8397, 8397, "2026-11-22T16:18:50.699Z")

    def test_b4_brings_the_ledger_to_10000_and_r1_reuses_its_pinned_cap(self):
        self.before_r1()
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 10000)
        self.assertEqual(sc_vectors.pinned_cap(self.root, B_SPARK_RUN), 8397)
        cap, led = sc_vectors.loader_cap(self.root, 8397, spark_run=B_SPARK_RUN,
                                         exclude_dir=os.path.join(self.root, R1_OUT))
        self.assertEqual((cap, led["used"], led["pinnedCap"]), (8397, 1603, 8397))

    def test_the_r1_pass_is_not_counted_again(self):
        self.before_r1()
        self.loader_pass(R1_OUT, B_SPARK_RUN, 8397, 0, "2026-11-23T00:00:00.000Z")
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 10000)
        self.assertEqual([r["vectors"] for r in led["runs"] if r["run"] == ["loader-run", B_SPARK_RUN]], [8397])
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["dir"], B4_OUT)
        # a second resume after r1 still fits: the pinned cap, with the 1,603 of the other runs
        cap, _ = sc_vectors.loader_cap(self.root, 8397, spark_run=B_SPARK_RUN)
        self.assertEqual(cap, 8397)

    def test_a_cap_above_the_pinned_one_or_another_spark_run_is_refused(self):
        self.before_r1()
        with self.assertRaises(E.ExperimentError):  # a manifest cap below the pinned 8397
            sc_vectors.loader_cap(self.root, 8396, spark_run=B_SPARK_RUN)
        with self.assertRaises(E.ExperimentError):  # a new Spark run: 0 of 10,000 left
            sc_vectors.loader_cap(self.root, 8397, spark_run="run-" + "9" * 32)


class B4R1PassTest(StageBase):
    """B1-B3 and B4's PARTIAL pass through the fakes, then the committed r1 manifest resumes the same Spark run."""

    seed_ledger = wo40.BChainTest.seed_ledger
    b_stage = wo40.BChainTest.b_stage
    b_chain = wo40.BChainTest.b_chain
    next_record = wo40.BChainTest.next_record

    def setUp(self):
        super().setUp()
        sb = self.sb
        wo40.deploy_p15_wo_39(sb)
        sr, hr, er = wo40.SR, wo40.HR, wo40.ER
        sb.aws("s3api.list-objects-v2.json", {"CommonPrefixes": [{"Prefix": "graph/spark/%s/%s/" % (SB, sr)}]})
        sb.head("curated/entity-resolution/%s/%s/manifest.json" % (SB, er), 10)
        sb.head("graph/spark/%s/%s/_SUCCESS" % (SB, sr), 0)
        sb.obj("graph/spark/%s/%s/_run-manifest.json" % (SB, sr), json.dumps(
            {"runId": sr, "inputs": [{"name": "hadoop", "runId": hr}, {"name": "resolution", "runId": er}]}).encode())
        export = "curated/hadoop/%s/%s/phase4-jsonl/" % (SB, hr)
        sb.head(export + "export-manifest.json", 1837)
        for name, n in (("selected-works.jsonl", 70000000), ("match-candidates.jsonl", 791000000),
                        ("pair-candidates.jsonl", 30000000)):
            sb.head(export + name, n)
        sb.obj(export + "export-manifest.json", b"{}")
        sb.obj("graph/spark/%s/%s/_load-manifest.json" % (SB, sr),
               helpers.read_bytes(os.path.join(helpers.REPO, "modules/storage/src/test/resources/fixtures/p7-wo-02b/"
                                               "run-9e35908d2405e70f02d7e11b7fb56137/_load-manifest.json")))
        # B4's pass: INCOMPLETE, task exit 5, with B4's recorded counters; the r1 pass: the vector step
        # ALREADY_LOADED, the pending Neptune entries LOADED, 0 vectors (A4-r5-r2's shape)
        b4 = {"event": "batch_run", "family": "loader", "outcome": "INCOMPLETE", "exitCode": 5, "counters": B4_COUNTERS}
        r1 = {"event": "batch_run", "family": "loader", "outcome": "OK", "exitCode": 0,
              "counters": {"entries": 79, "entriesALREADY_LOADED": 12, "entriesLOADED": 10, "entriesNOT_SELECTED": 57,
                           "neptuneLoads": 0, "portVectorsPut": 0, "vectorCap": 8397, "vectorsWithheldByCap": 0}}
        sb.aws("logs.filter-log-events.2.json", {"events": [{"timestamp": 2, "message": json.dumps(b4)}]})
        sb.aws("logs.filter-log-events.3.json", {"events": [{"timestamp": 3, "message": json.dumps(r1)}]})
        sb.record(flag(load(B[0])["command"], "--record"),
                  "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        sb.record(flag(load(B[2])["command"], "--record"), "approval: bounded-pipeline-run\n")
        sb.record(flag(load(B[1])["command"], "--record"), batch_record("entity-resolution", wo40.B_ER_ARGS))
        sb.record(flag(load(B4)["command"], "--record"), batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R1_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        manifests_root(sb.root)

    def b4_partial(self):
        self.seed_ledger(wo40.LEDGER_BEFORE_B)
        dirs = self.b_chain(3)
        r, d = self.b_stage(3, SC_FAKE_BATCH_FAIL="loader")
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        self.sb.run_record(B4, status="FAILED", out_rel=B4_OUT, stamp="20261122T154808Z")
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"], res["effectiveVectorCap"]), ("FAILED", 8, 8397))
        self.assertEqual(helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]["outcome"], "INCOMPLETE")
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)
        return dirs, d

    def r1(self, extra_args=(), extra_diff=()):
        m = load(R1)
        diff = "".join("%s\t%s\n" % c for c in [ADDED] + list(extra_diff))
        env = self.sb.stage_env(R1, m["outputDir"], SC_FAKE_GIT_DIFF=diff)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra_args), env)
        return r, os.path.join(self.sb.root, m["outputDir"])

    def executed(self):
        return [s for s in self.scripts() if s["script"] == "run-batch-task.sh" and "--execute" in s["argv"]
                and flag(s["argv"], "--family") == "loader"]

    def test_r1_resumes_the_same_spark_run_with_b3_as_previous_and_writes_no_new_ledger_count(self):
        dirs, b4_dir = self.b4_partial()
        r = self.next_record(R1)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("# vector ledger: 1603 of 10000 already counted; this loader's --vector-cap: 8397 (manifest cap "
                      "8397, pinned by an earlier pass)", r.stdout)
        r, d = self.r1()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["experiment"], res["attempt"], res["snapshot"]), ("SUCCEEDED", "b", 8, SB))
        self.assertEqual(res["effectiveVectorCap"], 8397)
        self.assertEqual(res["ids"]["sparkRunId"], wo40.SR)
        self.assertEqual(res["previousStage"]["outputDir"], B3_OUT)
        led = helpers.load_json(os.path.join(d, "vector-ledger.json"))
        self.assertEqual((led["used"], led["pinnedCap"], led["effectiveVectorCap"]), (1603, 8397, 8397))
        ex = self.executed()
        self.assertEqual(len(ex), 2)  # B4 and r1
        self.assertEqual(flag(ex[1]["argv"], "--approval-record"), R1_RECORD)
        self.assertEqual(json.loads(flag(ex[1]["argv"], "--args-json")), json.loads(flag(ex[0]["argv"], "--args-json")))
        args = json.loads(flag(ex[1]["argv"], "--args-json"))
        self.assertEqual((flag(args, "--run-id"), flag(args, "--vector-cap"), flag(args, "--max-vectors")),
                         (wo40.SR, "8397", "8397"))
        ld = helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]
        self.assertEqual(ld["withheldFromWritingPass"]["dir"], B4_OUT)
        self.assertEqual(ld["withheldFromWritingPass"]["vectorsWithheldByCap"], 155674)
        self.sb.run_record(R1, out_rel=R1_OUT, stamp="20261123T000000Z")
        after = sc_vectors.ledger(self.sb.root)
        self.assertEqual(after["used"], 10000)
        self.assertEqual([x["vectors"] for x in after["runs"] if x["run"] == ["loader-run", wo40.SR]], [8397])
        self.assertTrue(os.path.isfile(os.path.join(b4_dir, "SHA256SUMS")))  # B4's failed pass is kept

    def test_r1_is_refused_before_its_script_when_the_tests_are_committed_with_it(self):
        self.b4_partial()
        r, d = self.r1(extra_diff=TESTS_TOO)
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("would not be one experiment", res["failure"])
        self.assertIn("experiments/tests/test_retry_b4_r1.py (not an experiment manifest)", res["failure"])
        self.assertEqual(len(self.executed()), 1)  # only B4's

    def test_r1_with_another_attempt_is_refused_by_the_attempt_check(self):
        self.b4_partial()
        r, d = self.r1(extra_args=["--attempt", "9"])
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("attempt differs from the previous stage (8 vs 9)", res["failure"])
        self.assertEqual(len(self.executed()), 1)


if __name__ == "__main__":
    unittest.main()
