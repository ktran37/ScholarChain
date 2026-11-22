"""P15-WO-46: the second loader resume pass of B attempt 8, experiments/p15-b4-loader-50k-r2 (README 'Retry
procedure', row A4; row 'B, any stage: as A'). B4 (p15-b4-loader-50k, runner dir 20261122T154808Z) ended PARTIAL
(entries LOADED 12, SUBMITTED 10, NOT_SELECTED 57; vectors 8,397, the cap). The first resume pass B4-r1
(p15-b4-loader-50k-r1, runner dir 20261122T185518Z) exited 3 at the input-checksum check before any batch task
started: all 16 s3api head-object reads on the scholarchain-readonly profile failed with exit 255 (expired AWS
session), and stage_run.py:513-516 counted each failed read as a difference. Its redacted evidence is committed
(26703e9) under docs/agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r1/raw-run-01; these tests read
it. scripts/run-experiment.sh:141 refuses a non-empty outputDir, so r1 cannot run again.

r2 differs from r1 only in id, --record (and approvalRecordStage), outputDir, metricLocations[0] and retryReason;
retryOf stays the canonical p15-b4-loader-50k. Between B3's commit 3ef9398 and the run's HEAD the chain adds the r1
and r2 manifests; stage_run's retry rule compares each with the canonical B4 manifest and accepts both. The vector
ledger stays at 1,603 + 8,397 = 10,000: r1 was refused before its script ran (counted 0) and r2 reuses the pinned cap.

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
import test_wo40_b_cap as wo40  # module imports only, so discovery does not run those classes twice
import test_retry_b4_r1 as t1

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_vectors  # noqa: E402

B, SB, load, flag, path = wo40.B, wo40.SB, wo40.load, wo40.flag, wo40.path
B4, R1, R1_OUT, R1_RECORD = t1.B4, t1.R1, t1.R1_OUT, t1.R1_RECORD
B3_OUT, B4_OUT, B_SPARK_RUN = t1.B3_OUT, t1.B4_OUT, t1.B_SPARK_RUN
R2 = "p15-b4-loader-50k-r2"
R2_RECORD = "docs/agent-runs/phase-15/human-gate-batch-p15-b-loader-r2.md"
R2_OUT = "target/experiments/p15-b4-loader-50k-r2/raw-run-01"
# the manifestSha256 of r1's run record (target/experiments/p15-b4-loader-50k-r1/20261122T185518Z/run-record.json,
# committed redacted copy below): the r1 manifest is not changed by r2
R1_RAN_SHA256 = "10d001cb0429d38e79d9f71aa69bc78286c69c455a3c5e9c40f85f311853ff6e"
R1_EVIDENCE = os.path.join(helpers.REPO, "docs", "agent-runs", "phase-15", "verification", "experiments", R1, "raw-run-01")
# r2 against r1: the retry fields that change (retryOf stays the canonical ID)
FROM_R1 = {".id", ".command[18]", ".resourceLimits.approvalRecordStage", ".outputDir", ".metricLocations[0]",
           ".resourceLimits.retryReason"}
A_R1 = ("A", "experiments/%s/manifest.json" % R1)
A_R2 = ("A", "experiments/%s/manifest.json" % R2)
TESTS_TOO = [("A", "experiments/tests/test_retry_b4_r1.py"), ("A", "experiments/tests/test_retry_b4_r2.py"),
             ("M", "experiments/tests/mutants.py")]


def evidence(name):
    with open(os.path.join(R1_EVIDENCE, *name.split("/")), "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()] if name.endswith(".jsonl") else json.load(f)


class B4R2ManifestTest(unittest.TestCase):
    def test_it_validates_and_differs_from_r1_only_in_the_retry_fields(self):
        self.assertEqual(validate(path(R2)), (0, "OK"))
        self.assertEqual(t1.field_diff(load(R1), load(R2)), FROM_R1)
        # against the canonical B4: the same field set as r1 and A's two resume manifests
        self.assertEqual(t1.field_diff(load(B4), load(R2)), t1.ALLOWED)

    def test_the_retry_fields(self):
        m, rl, cmd = load(R2), load(R2)["resourceLimits"], load(R2)["command"]
        self.assertEqual(m["id"], R2)
        self.assertEqual(stage_run.RETRY_SUFFIX_RE.sub("", m["id"]), B4)
        self.assertEqual((flag(cmd, "--record"), rl["approvalRecordStage"]), (R2_RECORD, R2_RECORD))
        self.assertEqual(cmd.index("--record") + 1, 18)
        self.assertRegex(R2_RECORD, stage_run.RECORD_RE)
        self.assertEqual((m["outputDir"], m["metricLocations"][0]), (R2_OUT, R2_OUT))
        self.assertRegex(m["outputDir"], stage_run.OUT_RE)
        self.assertNotEqual(m["outputDir"], load(R1)["outputDir"])
        self.assertEqual(m["metricLocations"][1:], load(R1)["metricLocations"][1:])
        self.assertEqual((rl["retryOf"], load(R1)["resourceLimits"]["retryOf"]), (B4, B4))

    def test_everything_else_is_r1s_and_b4s(self):
        m, rl, cmd = load(R2), load(R2)["resourceLimits"], load(R2)["command"]
        self.assertEqual(stage_run._strip_flags(cmd), stage_run._strip_flags(load(B4)["command"]))
        self.assertEqual(stage_run._strip_flags(cmd), stage_run._strip_flags(load(R1)["command"]))
        self.assertEqual((flag(cmd, "--attempt"), rl["attempt"]), ("8", 8))
        self.assertEqual((flag(cmd, "--previous"), flag(cmd, "--previous-id")), (B3_OUT, B[2]))
        self.assertEqual(flag(cmd, "--previous"), load(B[2])["outputDir"])
        self.assertEqual((flag(cmd, "--vector-cap"), flag(cmd, "--loader-max-vectors"), rl["vectorCap"],
                          rl["loaderMaxVectors"]), ("8397", "8397", 8397, 8397))
        self.assertEqual((flag(cmd, "--batch-max-minutes"), rl["batchMaxMinutes"]), ("45", 45))
        self.assertEqual((m["costBoundUsd"], m["wallClockBoundSeconds"], m["maxTotalQueries"], m["region"]),
                         (4.01, 3600, 1, "us-east-1"))
        self.assertEqual((flag(cmd, "--experiment"), flag(cmd, "--stage"), flag(cmd, "--snapshot")), ("b", "loader", SB))

    def test_the_b4_and_r1_manifests_are_the_ones_that_ran(self):
        for mid, want in ((B4, t1.B4_RAN_SHA256), (R1, R1_RAN_SHA256)):
            with open(path(mid), "rb") as f:
                self.assertEqual(hashlib.sha256(f.read()).hexdigest(), want, mid)
        self.assertEqual(evidence("runner/run-record.json")["manifestSha256"], R1_RAN_SHA256)

    def test_the_retry_reason_states_the_b4_and_r1_passes(self):
        reason = load(R2)["resourceLimits"]["retryReason"]
        for part in ("second loader resume pass of B4 attempt 8 on the same Spark run", B_SPARK_RUN, "p15-b3-spark-50k",
                     # B4
                     "runner dir 20261122T154808Z", "headSha 98c5cd3", "scholarchain-course-loader:13", "ended PARTIAL",
                     "outcome INCOMPLETE", "task exit 5", "stage_run exit 3", "FAILED (kept and labelled", B4_OUT,
                     "evidence commit 32a7f27", "portVectorsPut 8397", "the vector cap 8397 reached",
                     "vectorsWithheldByCap 155674", "portItemsWritten 975287", "portObjectsCreated 15407",
                     "2 Neptune bulk loads submitted", "entries 79", "LOADED 12", "SUBMITTED 10 still pending",
                     "NOT_SELECTED 57", "LoadModel.scala:517", "a pending load leaves the run PARTIAL; the next pass asks again",
                     # r1
                     "first resume pass p15-b4-loader-50k-r1", "runner dir 20261122T185518Z", "outputDir " + R1_OUT,
                     "headSha d4c5855", "manifest sha256 " + R1_RAN_SHA256,
                     "docs/agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r1/raw-run-01",
                     "evidence commit 26703e9", "exited 3", "after 10 s", "at the input-checksum check, before any batch task started",
                     "all 16 s3api head-object reads", "scholarchain-readonly profile", "exit 255",
                     "Your session has expired. Please reauthenticate using 'aws login'.", "stage_run.py:513-516",
                     "16 staged input(s) changed since the earlier stages", "compared 16, 16 differences",
                     "each now 'not recorded'", "stage result REFUSED", "window 'not recorded'", "run record status FAILED",
                     "no Step Functions start, no batch task and no write", "scripts/run-experiment.sh:141",
                     # r2
                     "RunOrder.scala:51", "pinned --vector-cap 8397", "this pass writes no vectors (expected portVectorsPut 0)",
                     "1,603 + 8,397 = 10,000 before and after this pass", "r1 adds nothing",
                     "compares it with the canonical p15-b4-loader-50k, not with r1", "--attempt 8, equal to B3's attempt",
                     "B3's commit 3ef9398", "added r1 and r2 manifests", "p15-a4-loader-10k-r5-r2", "P15-WO-35b",
                     "P15-WO-45, P15-WO-46", "'Commit and route'"):
            self.assertIn(part, reason, part)

    def test_the_r1_facts_match_its_committed_evidence(self):
        rr, res = evidence("runner/run-record.json"), evidence("stage-result.json")
        self.assertEqual((rr["experimentId"], rr["exitCode"], rr["status"], rr["elapsedSeconds"], rr["outputDir"]),
                         (R1, 3, "FAILED", 10, R1_OUT))
        self.assertEqual(rr["commitSha"][:7], "d4c5855")
        self.assertIn("/20261122T185518Z/", rr["commandLog"])
        self.assertEqual((res["status"], res["window"], res["attempt"], res["experiment"], res["stage"]),
                         ("REFUSED", "not recorded", 8, "b", "loader"))
        self.assertEqual(res["ids"]["sparkRunId"], B_SPARK_RUN)
        self.assertEqual(res["previousStage"]["outputDir"], B3_OUT)
        self.assertEqual(res["previousStage"]["previousHeadSha"][:7], "3ef9398")
        self.assertIn("16 staged input(s) changed since the earlier stages", res["failure"])
        chk = evidence("stages/loader/input-checksum-check.json")
        self.assertEqual((chk["compared"], len(chk["differences"])), (16, 16))
        self.assertEqual({d["now"] for d in chk["differences"]}, {"not recorded"})
        calls = evidence("aws-calls.jsonl")
        self.assertEqual(len(calls), 16)
        self.assertEqual({(c["service"], c["operation"], c["kind"], c["profile"], c["exitCode"]) for c in calls},
                         {("s3api", "head-object", "read", "scholarchain-readonly", 255)})
        self.assertTrue(all("Your session has expired. Please reauthenticate using 'aws login'." in c["stderrHead"]
                            for c in calls))
        self.assertEqual(sorted(c["args"][c["args"].index("--key") + 1] for c in calls),
                         sorted(d["key"] for d in chk["differences"]))


class B4R2RetryRuleTest(unittest.TestCase):
    """stage_run's retry rule and attempt check, offline, over copies of the manifests under test. The r2
    manifest is uncommitted while these run: the committed chain 3ef9398..HEAD is given to retry_rule_problems
    as the changes git diff --name-status would list once r2 is committed (as P15-WO-45 did for r1)."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r2-")
        t1.manifests_root(self.root)

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_the_retry_rule_accepts_the_chain_that_adds_r1_and_r2(self):
        self.assertEqual(stage_run.retry_rule_problems([A_R1, A_R2], "b", self.root), [])
        self.assertEqual(stage_run.retry_rule_problems([A_R2], "b", self.root), [])

    def test_the_retry_rule_refuses_it_with_any_other_change_since_b3(self):
        p = stage_run.retry_rule_problems([A_R1, A_R2] + TESTS_TOO, "b", self.root)
        self.assertEqual(p, ["A experiments/tests/test_retry_b4_r1.py (not an experiment manifest)",
                             "A experiments/tests/test_retry_b4_r2.py (not an experiment manifest)",
                             "M experiments/tests/mutants.py (only added retry manifests are allowed between stages)"])
        # an edit to the committed r1 manifest, or to the canonical B4 one, refuses the chain
        self.assertEqual(stage_run.retry_rule_problems([("M", A_R1[1]), A_R2], "b", self.root),
                         ["M %s (only added retry manifests are allowed between stages)" % A_R1[1]])
        self.assertTrue(stage_run.retry_rule_problems([A_R1, A_R2, ("M", "experiments/%s/manifest.json" % B4)],
                                                      "b", self.root))
        self.assertTrue(stage_run.retry_rule_problems([A_R1, A_R2], "a", self.root))  # another experiment's chain

    def test_attempt_and_previous_match_b3(self):
        a = stage_run.parse_args(load(R2)["command"][1:])
        b3 = stage_run.parse_args(load(B[2])["command"][1:])
        self.assertEqual((a.experiment, a.stage, a.snapshot, a.capacity), ("b", "loader", SB, "managed"))
        self.assertEqual((a.attempt, a.snapshot, a.capacity), (b3.attempt, b3.snapshot, b3.capacity))
        self.assertEqual((a.previous, a.previous_id, a.record), (B3_OUT, B[2], R2_RECORD))
        self.assertEqual((a.vector_cap, a.loader_max_vectors, a.batch_max_minutes), (8397, 8397, 45))


def place_r1_evidence(root):
    """The committed redacted r1 raw output, at its outputDir in a sandbox, with r1's run record."""
    d = os.path.join(root, *R1_OUT.split("/"))
    shutil.copytree(R1_EVIDENCE, d, ignore=shutil.ignore_patterns("runner"))
    rec = os.path.join(root, "target", "experiments", R1, "20261122T185518Z")
    os.makedirs(rec)
    shutil.copyfile(os.path.join(R1_EVIDENCE, "runner", "run-record.json"), os.path.join(rec, "run-record.json"))
    return d


class B4R2LedgerTest(unittest.TestCase):
    """The vector ledger over A, C, F, B4's PARTIAL pass, r1's refused pass (its committed evidence) and r2."""

    run_dir = t1.B4R1LedgerTest.run_dir
    loader_pass = t1.B4R1LedgerTest.loader_pass
    before_r1 = t1.B4R1LedgerTest.before_r1

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r2-ledger-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_r1_counts_nothing_and_r2_reuses_the_pinned_cap(self):
        self.before_r1()
        d = place_r1_evidence(self.root)
        self.assertEqual(sc_vectors.counted(d), (("loader-run", B_SPARK_RUN), 0, "loader stage refused before its script ran"))
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 10000)
        self.assertEqual([(r["dir"], r["vectors"]) for r in led["runs"] if r["run"] == ["loader-run", B_SPARK_RUN]],
                         [(B4_OUT, 8397)])
        self.assertEqual(sc_vectors.pinned_cap(self.root, B_SPARK_RUN), 8397)
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["dir"], B4_OUT)
        cap, led = sc_vectors.loader_cap(self.root, 8397, spark_run=B_SPARK_RUN,
                                         exclude_dir=os.path.join(self.root, R2_OUT))
        self.assertEqual((cap, led["used"], led["pinnedCap"]), (8397, 1603, 8397))

    def test_the_r2_pass_is_not_counted_again(self):
        self.before_r1()
        place_r1_evidence(self.root)
        self.loader_pass(R2_OUT, B_SPARK_RUN, 8397, 0, "2026-11-23T00:00:00.000Z")
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 10000)
        self.assertEqual([r["vectors"] for r in led["runs"] if r["run"] == ["loader-run", B_SPARK_RUN]], [8397])
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["dir"], B4_OUT)


class B4R2PassTest(StageBase):
    """B1-B3 and B4's PARTIAL pass through the fakes, r1's refused pass from its committed evidence, then the r2
    manifest resumes the same Spark run with B3 as previous."""

    seed_ledger = wo40.BChainTest.seed_ledger
    b_stage = wo40.BChainTest.b_stage
    b_chain = wo40.BChainTest.b_chain
    next_record = wo40.BChainTest.next_record
    b4_partial = t1.B4R1PassTest.b4_partial
    executed = t1.B4R1PassTest.executed

    def setUp(self):
        # B4R1PassTest.setUp's sandbox (its zero-argument super() cannot be called from this class), plus r2's record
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
        # B4's pass: INCOMPLETE, task exit 5, with B4's recorded counters; the r2 pass (the second loader script
        # run, r1 ran none): the vector step ALREADY_LOADED, the pending Neptune entries LOADED, 0 vectors
        b4 = {"event": "batch_run", "family": "loader", "outcome": "INCOMPLETE", "exitCode": 5, "counters": t1.B4_COUNTERS}
        r2 = {"event": "batch_run", "family": "loader", "outcome": "OK", "exitCode": 0,
              "counters": {"entries": 79, "entriesALREADY_LOADED": 12, "entriesLOADED": 10, "entriesNOT_SELECTED": 57,
                           "neptuneLoads": 0, "portVectorsPut": 0, "vectorCap": 8397, "vectorsWithheldByCap": 0}}
        sb.aws("logs.filter-log-events.2.json", {"events": [{"timestamp": 2, "message": json.dumps(b4)}]})
        sb.aws("logs.filter-log-events.3.json", {"events": [{"timestamp": 3, "message": json.dumps(r2)}]})
        sb.record(flag(load(B[0])["command"], "--record"),
                  "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        sb.record(flag(load(B[2])["command"], "--record"), "approval: bounded-pipeline-run\n")
        sb.record(flag(load(B[1])["command"], "--record"), batch_record("entity-resolution", wo40.B_ER_ARGS))
        sb.record(flag(load(B4)["command"], "--record"), batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R1_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R2_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        t1.manifests_root(sb.root)

    def r2(self, extra_args=(), extra_diff=()):
        m = load(R2)
        diff = "".join("%s\t%s\n" % c for c in [A_R1, A_R2] + list(extra_diff))
        env = self.sb.stage_env(R2, m["outputDir"], SC_FAKE_GIT_DIFF=diff)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra_args), env)
        return r, os.path.join(self.sb.root, m["outputDir"])

    def b4_then_r1(self):
        dirs, b4_dir = self.b4_partial()
        r1_dir = place_r1_evidence(self.sb.root)
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)
        return b4_dir, r1_dir

    def test_r2_resumes_the_same_spark_run_with_b3_as_previous_and_writes_no_new_ledger_count(self):
        b4_dir, r1_dir = self.b4_then_r1()
        r = self.next_record(R2)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("# vector ledger: 1603 of 10000 already counted; this loader's --vector-cap: 8397 (manifest cap "
                      "8397, pinned by an earlier pass)", r.stdout)
        r, d = self.r2()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["experiment"], res["attempt"], res["snapshot"]), ("SUCCEEDED", "b", 8, SB))
        self.assertEqual(res["effectiveVectorCap"], 8397)
        self.assertEqual(res["ids"]["sparkRunId"], wo40.SR)
        self.assertEqual(res["previousStage"]["outputDir"], B3_OUT)
        led = helpers.load_json(os.path.join(d, "vector-ledger.json"))
        self.assertEqual((led["used"], led["pinnedCap"], led["effectiveVectorCap"]), (1603, 8397, 8397))
        ex = self.executed()
        self.assertEqual(len(ex), 2)  # B4 and r2 (r1 ran no script)
        self.assertEqual(flag(ex[1]["argv"], "--approval-record"), R2_RECORD)
        self.assertEqual(json.loads(flag(ex[1]["argv"], "--args-json")), json.loads(flag(ex[0]["argv"], "--args-json")))
        args = json.loads(flag(ex[1]["argv"], "--args-json"))
        self.assertEqual((flag(args, "--run-id"), flag(args, "--vector-cap"), flag(args, "--max-vectors")),
                         (wo40.SR, "8397", "8397"))
        ld = helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]
        self.assertEqual(ld["withheldFromWritingPass"]["dir"], B4_OUT)
        self.sb.run_record(R2, out_rel=R2_OUT, stamp="20261123T000000Z")
        after = sc_vectors.ledger(self.sb.root)
        self.assertEqual(after["used"], 10000)
        self.assertEqual([x["vectors"] for x in after["runs"] if x["run"] == ["loader-run", wo40.SR]], [8397])
        self.assertTrue(os.path.isfile(os.path.join(b4_dir, "SHA256SUMS")))  # B4's failed pass is kept
        self.assertTrue(os.path.isfile(os.path.join(r1_dir, "SHA256SUMS")))  # r1's refused pass is kept

    def test_r2_is_refused_before_its_script_when_the_tests_are_committed_with_it(self):
        self.b4_then_r1()
        r, d = self.r2(extra_diff=TESTS_TOO)
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("would not be one experiment", res["failure"])
        self.assertIn("experiments/tests/test_retry_b4_r2.py (not an experiment manifest)", res["failure"])
        self.assertEqual(len(self.executed()), 1)  # only B4's

    def test_r2_with_another_attempt_is_refused_by_the_attempt_check(self):
        self.b4_then_r1()
        r, d = self.r2(extra_args=["--attempt", "9"])
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("attempt differs from the previous stage (8 vs 9)", res["failure"])
        self.assertEqual(len(self.executed()), 1)


if __name__ == "__main__":
    unittest.main()
