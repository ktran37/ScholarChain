"""P15-WO-47: the third loader resume pass of B attempt 8, experiments/p15-b4-loader-50k-r3 (README 'Retry
procedure', row A4; row 'B, any stage: as A'). B4 (p15-b4-loader-50k) ended PARTIAL (entries LOADED 12, SUBMITTED 10,
NOT_SELECTED 57; vectors 8,397, the cap). B4-r1 exited 3 at the input-checksum check before any batch task started
(expired AWS session). B4-r2 (p15-b4-loader-50k-r2, runner dir 20261122T193045Z) passed the input-checksum check
(16 compared, 0 differences) and ran the loader task on loader:13: TaskFailed, exit code 5; stage script exit 1,
stage exit 3, FAILED (kept); batch_run INCOMPLETE (exit 5), 81,647 ms; entries ALREADY_LOADED 12, SUBMITTED 10,
NOT_SELECTED 57; portNeptuneLoadsSubmitted 2, portItemsWritten 21, portObjectsCreated 0, portVectorsPut 0. Its
redacted evidence is committed (f12c7e0) under docs/agent-runs/phase-15/verification/experiments/
p15-b4-loader-50k-r2/raw-run-01; these tests read it. The read-only diagnosis (run-status.md, last entry) reads from
the run ledger and from code (RunLoader.scala:1571-1623) that both B4 Neptune loads FAILED and that r2 resubmitted
them with mode RESUME; that is a reading, not an observed load status. scripts/run-experiment.sh:141 refuses a
non-empty outputDir, so r2 cannot run again.

r3 differs from r2 only in id, --record (and approvalRecordStage), outputDir, metricLocations[0] and retryReason;
retryOf stays the canonical p15-b4-loader-50k. Between B3's commit 3ef9398 and the run's HEAD the chain adds the r1,
r2 and r3 manifests; stage_run's retry rule compares each with the canonical B4 manifest and accepts all three. The
vector ledger stays at 1,603 + 8,397 = 10,000: r1 counts 0, r2 is keyed to the same loader run as B4 (counted once,
at the run's cap) and put 0 vectors, and r3 reuses the pinned cap.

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
import test_retry_b4_r2 as t2

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_vectors  # noqa: E402

B, SB, load, flag, path = wo40.B, wo40.SB, wo40.load, wo40.flag, wo40.path
B4, R1, R1_OUT, R1_RECORD = t1.B4, t1.R1, t1.R1_OUT, t1.R1_RECORD
R2, R2_OUT, R2_RECORD = t2.R2, t2.R2_OUT, t2.R2_RECORD
B3_OUT, B4_OUT, B_SPARK_RUN = t1.B3_OUT, t1.B4_OUT, t1.B_SPARK_RUN
R3 = "p15-b4-loader-50k-r3"
R3_RECORD = "docs/agent-runs/phase-15/human-gate-batch-p15-b-loader-r3.md"
R3_OUT = "target/experiments/p15-b4-loader-50k-r3/raw-run-01"
# the manifestSha256 of r2's run record (target/experiments/p15-b4-loader-50k-r2/20261122T193045Z/run-record.json,
# committed redacted copy below): the r2 manifest is not changed by r3
R2_RAN_SHA256 = "f25a11e1a44dc9c1bcfc42165f80b420cb25a8f17b6d12afeda49806cb1a7917"
R2_STAMP = "20261122T193045Z"
R2_EVIDENCE = os.path.join(helpers.REPO, "docs", "agent-runs", "phase-15", "verification", "experiments", R2, "raw-run-01")
# r3 against r2: the retry fields that change (retryOf stays the canonical ID)
FROM_R2 = t2.FROM_R1
A_R1, A_R2 = t2.A_R1, t2.A_R2
A_R3 = ("A", "experiments/%s/manifest.json" % R3)
TESTS_TOO = [("A", "experiments/tests/test_retry_b4_r1.py"), ("A", "experiments/tests/test_retry_b4_r2.py"),
             ("A", "experiments/tests/test_retry_b4_r3.py"), ("M", "experiments/tests/mutants.py")]
# r2's batch_run counters (committed redacted copy, collected-summary.json)
R2_COUNTERS = {"attempt": 196, "entries": 79, "entriesALREADY_LOADED": 12, "entriesNOT_SELECTED": 57,
               "entriesSUBMITTED": 10, "neptuneLoads": 2, "portItemsWritten": 21, "portMessagesDeleted": 0,
               "portMessagesReceived": 0, "portMessagesSent": 0, "portNeptuneLoadsSubmitted": 2,
               "portNeptuneSubmitsUnknown": 0, "portObjectsCreated": 0, "portVectorsPut": 0, "rejectionObjects": 0,
               "vectorCap": 8397, "vectorsWithheldByCap": 0}


def evidence(name):
    with open(os.path.join(R2_EVIDENCE, *name.split("/")), "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()] if name.endswith(".jsonl") else json.load(f)


def place_r2_evidence(root, spark_run=None):
    """The committed redacted r2 raw output, at its outputDir in a sandbox, with r2's run record. spark_run: the
    sandbox's Spark run ID written into the sandbox COPY of stage-result.json (the fakes' chain has its own run ID;
    the committed evidence is never changed)."""
    d = os.path.join(root, *R2_OUT.split("/"))
    shutil.copytree(R2_EVIDENCE, d, ignore=shutil.ignore_patterns("runner"))
    if spark_run is not None:
        p = os.path.join(d, "stage-result.json")
        res = helpers.load_json(p)
        assert res["ids"]["sparkRunId"] == B_SPARK_RUN
        res["ids"]["sparkRunId"] = spark_run
        with open(p, "w", encoding="utf-8") as f:
            json.dump(res, f)
    rec = os.path.join(root, "target", "experiments", R2, R2_STAMP)
    os.makedirs(rec)
    shutil.copyfile(os.path.join(R2_EVIDENCE, "runner", "run-record.json"), os.path.join(rec, "run-record.json"))
    return d


class B4R3ManifestTest(unittest.TestCase):
    def test_it_validates_and_differs_from_r2_only_in_the_retry_fields(self):
        self.assertEqual(validate(path(R3)), (0, "OK"))
        self.assertEqual(t1.field_diff(load(R2), load(R3)), FROM_R2)
        self.assertEqual(t1.field_diff(load(R1), load(R3)), FROM_R2)
        # against the canonical B4: the same field set as r1, r2 and A's two resume manifests
        self.assertEqual(t1.field_diff(load(B4), load(R3)), t1.ALLOWED)

    def test_the_retry_fields(self):
        m, rl, cmd = load(R3), load(R3)["resourceLimits"], load(R3)["command"]
        self.assertEqual(m["id"], R3)
        self.assertEqual(stage_run.RETRY_SUFFIX_RE.sub("", m["id"]), B4)
        self.assertEqual((flag(cmd, "--record"), rl["approvalRecordStage"]), (R3_RECORD, R3_RECORD))
        self.assertEqual(cmd.index("--record") + 1, 18)
        self.assertRegex(R3_RECORD, stage_run.RECORD_RE)
        self.assertEqual((m["outputDir"], m["metricLocations"][0]), (R3_OUT, R3_OUT))
        self.assertRegex(m["outputDir"], stage_run.OUT_RE)
        self.assertNotIn(m["outputDir"], (load(R1)["outputDir"], load(R2)["outputDir"], load(B4)["outputDir"]))
        self.assertEqual(m["metricLocations"][1:], load(R2)["metricLocations"][1:])
        self.assertEqual((rl["retryOf"], load(R2)["resourceLimits"]["retryOf"]), (B4, B4))

    def test_everything_else_is_r2s_and_b4s(self):
        m, rl, cmd = load(R3), load(R3)["resourceLimits"], load(R3)["command"]
        for other in (B4, R1, R2):
            self.assertEqual(stage_run._strip_flags(cmd), stage_run._strip_flags(load(other)["command"]), other)
        self.assertEqual((flag(cmd, "--attempt"), rl["attempt"]), ("8", 8))
        self.assertEqual((flag(cmd, "--previous"), flag(cmd, "--previous-id")), (B3_OUT, B[2]))
        self.assertEqual(flag(cmd, "--previous"), load(B[2])["outputDir"])
        self.assertEqual((flag(cmd, "--vector-cap"), flag(cmd, "--loader-max-vectors"), rl["vectorCap"],
                          rl["loaderMaxVectors"]), ("8397", "8397", 8397, 8397))
        self.assertEqual((flag(cmd, "--batch-max-minutes"), rl["batchMaxMinutes"]), ("45", 45))
        self.assertEqual((m["costBoundUsd"], m["wallClockBoundSeconds"], m["maxTotalQueries"], m["region"]),
                         (4.01, 3600, 1, "us-east-1"))
        self.assertEqual((flag(cmd, "--experiment"), flag(cmd, "--stage"), flag(cmd, "--snapshot")), ("b", "loader", SB))

    def test_the_b4_r1_and_r2_manifests_are_the_ones_that_ran(self):
        for mid, want in ((B4, t1.B4_RAN_SHA256), (R1, t2.R1_RAN_SHA256), (R2, R2_RAN_SHA256)):
            with open(path(mid), "rb") as f:
                self.assertEqual(hashlib.sha256(f.read()).hexdigest(), want, mid)
        self.assertEqual(evidence("runner/run-record.json")["manifestSha256"], R2_RAN_SHA256)

    def test_the_b4_and_r1_facts_are_r2s_verbatim(self):
        old, new = load(R2)["resourceLimits"]["retryReason"], load(R3)["resourceLimits"]["retryReason"]
        cut = " This pass resumes the same run (RunOrder.scala:51)"
        self.assertEqual(old.count(cut), 1)
        prefix = old[:old.index(cut)]
        self.assertTrue(prefix.startswith("second loader resume pass of B4 attempt 8"))
        self.assertTrue(new.startswith("third" + prefix[len("second"):] + " The second resume pass " + R2 + " "), new[:80])

    def test_the_retry_reason_states_the_r2_pass_and_the_diagnosis(self):
        reason = load(R3)["resourceLimits"]["retryReason"]
        for part in ("third loader resume pass of B4 attempt 8 on the same Spark run", B_SPARK_RUN,
                     # r2
                     "The second resume pass p15-b4-loader-50k-r2", "runner dir 20261122T193045Z", "outputDir " + R2_OUT,
                     "headSha e49e2bf", "manifest sha256 " + R2_RAN_SHA256,
                     "docs/agent-runs/phase-15/verification/experiments/p15-b4-loader-50k-r2/raw-run-01",
                     "evidence commit f12c7e0", "inputChecksumCheck 'equal (16 inputs)'", "compared 16, 0 differences",
                     "scholarchain-course-loader:13", "0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe",
                     "'TaskFailed', 'exit code 5: Essential container in task exited'", "scripts/run-batch-task.sh exit 1",
                     "stage_run exit 3 after 171 s", "stage result FAILED (kept and labelled), run record status FAILED",
                     "outcome INCOMPLETE, exitCode 5, durationMs 81647, provenance status PARTIAL",
                     "entries 79: ALREADY_LOADED 12, SUBMITTED 10, NOT_SELECTED 57", "portNeptuneLoadsSubmitted 2",
                     "portItemsWritten 21", "portObjectsCreated 0", "portVectorsPut 0 (vectorsWithheldByCap 0, vectorCap 8397)",
                     "so the r2 manifest cannot run again",
                     # diagnosis
                     "docs/agent-runs/phase-15/run-status.md, last entry, commit f12c7e0",
                     "RunLoader.scala:2404-2416", "scholarchain-course-run-ledger", "PARTIAL (version 196)",
                     "all 10 Neptune entries SUBMITTED", "neptune#nodes and neptune#relationships both at version 3",
                     "updatedAt 19:32:41Z (r2), mode RESUME, failOnError TRUE",
                     "A READING FROM THE RUN LEDGER AND FROM CODE, NOT AN OBSERVED LOAD STATUS (RunLoader.scala:1571-1623",
                     "both B4 Neptune loads FAILED between B4 and r2", "r2 resubmitted them with mode RESUME at 19:32:41Z",
                     "they are pending", "is not retained", "LoadModel.scala:582-583: statusPolls 1",
                     # this pass
                     "RunOrder.scala:51", "polls the two RESUME loads r2 submitted", "RunLoader.scala:1617",
                     "their outcome is not known before the pass", "repeats Neptune bulk-load I/O",
                     "pinned --vector-cap 8397", "this pass writes no vectors (expected portVectorsPut 0)",
                     "1,603 + 8,397 = 10,000 before and after this pass", "r1 adds nothing", "r2 adds nothing",
                     "keys it to the same loader run as B4, at the run's --vector-cap 8397, counted once",
                     "compares it with the canonical p15-b4-loader-50k, not with r1 or r2",
                     "--attempt 8, equal to B3's attempt", "B3's commit 3ef9398", "added r1, r2 and r3 manifests",
                     "P15-WO-45, P15-WO-46, P15-WO-47", "'Commit and route r3' (after r2)"):
            self.assertIn(part, reason, part)
        # the FAILED finding is labelled as a reading, before it is stated
        self.assertLess(reason.index("A READING FROM THE RUN LEDGER AND FROM CODE"),
                        reason.index("both B4 Neptune loads FAILED"))

    def test_the_r2_facts_match_its_committed_evidence(self):
        rr, res = evidence("runner/run-record.json"), evidence("stage-result.json")
        self.assertEqual((rr["experimentId"], rr["exitCode"], rr["status"], rr["elapsedSeconds"], rr["outputDir"]),
                         (R2, 3, "FAILED", 171, R2_OUT))
        self.assertEqual(rr["commitSha"][:7], "e49e2bf")
        self.assertIn("/%s/" % R2_STAMP, rr["commandLog"])
        self.assertEqual(flag(rr["command"], "--record"), R2_RECORD)
        self.assertEqual((res["status"], res["attempt"], res["experiment"], res["stage"], res["effectiveVectorCap"]),
                         ("FAILED", 8, "b", "loader", 8397))
        self.assertEqual(res["inputChecksumCheck"], "equal (16 inputs)")
        self.assertEqual(res["ids"]["sparkRunId"], B_SPARK_RUN)
        self.assertEqual(res["previousStage"]["outputDir"], B3_OUT)
        self.assertEqual(res["previousStage"]["previousHeadSha"][:7], "3ef9398")
        self.assertIn("loader stage ended with exit 1", res["failure"])
        self.assertEqual(evidence("stages/loader/input-checksum-check.json"), {"compared": 16, "differences": []})
        bt = evidence("stages/loader/report/batch-task.json")
        self.assertEqual((bt["status"], bt["error"], bt["cause"], bt["approvalRecord"]),
                         ("FAILED", "TaskFailed", "exit code 5: Essential container in task exited", R2_RECORD))
        self.assertTrue(bt["taskDefinition"].endswith(":task-definition/scholarchain-course-loader:13"))
        self.assertEqual(bt["commandSha256"], "0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe")
        self.assertEqual([(e["event"], e.get("exitCode")) for e in evidence("stage-events.jsonl")],
                         [("start", None), ("end", 1)])
        ld = evidence("collected-summary.json")["loader"]
        self.assertEqual((ld["outcome"], ld["exitCode"], ld["durationMs"], ld["passWroteVectors"]),
                         ("INCOMPLETE", 5, 81647, False))
        self.assertEqual(ld["counters"], R2_COUNTERS)
        msgs = [json.loads(e["message"]) for e in evidence("loader/batch-run-events.json")["events"]]
        self.assertEqual(len(msgs), 1)
        self.assertEqual((msgs[0]["outcome"], msgs[0]["exitCode"], msgs[0]["provenance"]["status"],
                          msgs[0]["provenance"]["runId"]), ("INCOMPLETE", 5, "PARTIAL", B_SPARK_RUN))
        self.assertEqual(msgs[0]["counters"], R2_COUNTERS)


class B4R3RetryRuleTest(unittest.TestCase):
    """stage_run's retry rule and attempt check, offline, over copies of the manifests under test. The r3
    manifest is uncommitted while these run: the committed chain 3ef9398..HEAD (A r1, A r2) plus A r3 is given to
    retry_rule_problems as the changes git diff --name-status would list once r3 is committed (as P15-WO-45 and
    P15-WO-46 did for r1 and r2)."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r3-")
        t1.manifests_root(self.root)

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_the_retry_rule_accepts_the_chain_that_adds_r1_r2_and_r3(self):
        self.assertEqual(stage_run.retry_rule_problems([A_R1, A_R2, A_R3], "b", self.root), [])
        self.assertEqual(stage_run.retry_rule_problems([A_R3], "b", self.root), [])

    def test_the_retry_rule_refuses_it_with_any_other_change_since_b3(self):
        p = stage_run.retry_rule_problems([A_R1, A_R2, A_R3] + TESTS_TOO, "b", self.root)
        self.assertEqual(p, ["A experiments/tests/test_retry_b4_r1.py (not an experiment manifest)",
                             "A experiments/tests/test_retry_b4_r2.py (not an experiment manifest)",
                             "A experiments/tests/test_retry_b4_r3.py (not an experiment manifest)",
                             "M experiments/tests/mutants.py (only added retry manifests are allowed between stages)"])
        # an edit to the committed r1 or r2 manifest, or to the canonical B4 one, refuses the chain
        for edited in (A_R1, A_R2):
            chain = [("M", c[1]) if c == edited else c for c in (A_R1, A_R2, A_R3)]
            self.assertEqual(stage_run.retry_rule_problems(chain, "b", self.root),
                             ["M %s (only added retry manifests are allowed between stages)" % edited[1]])
        self.assertTrue(stage_run.retry_rule_problems([A_R1, A_R2, A_R3, ("M", "experiments/%s/manifest.json" % B4)],
                                                      "b", self.root))
        self.assertTrue(stage_run.retry_rule_problems([A_R1, A_R2, A_R3], "a", self.root))  # another experiment's chain

    def test_the_retry_rule_refuses_an_r3_output_dir_that_is_not_new_and_its_own(self):
        # a sandbox copy of r3 whose outputDir is an earlier pass's tree (r2's) or the canonical B4's
        p = os.path.join(self.root, *A_R3[1].split("/"))
        for out in ("target/experiments/%s/raw-run-02" % R2, B4_OUT):
            m = load(R3)
            m["outputDir"] = out
            with open(p, "w", encoding="utf-8") as f:
                json.dump(m, f)
            self.assertEqual(stage_run.retry_rule_problems([A_R1, A_R2, A_R3], "b", self.root),
                             ["A %s (its outputDir must be new and target/experiments/<its id>/raw-run-NN)" % A_R3[1]],
                             out)

    def test_attempt_and_previous_match_b3(self):
        a = stage_run.parse_args(load(R3)["command"][1:])
        b3 = stage_run.parse_args(load(B[2])["command"][1:])
        self.assertEqual((a.experiment, a.stage, a.snapshot, a.capacity), ("b", "loader", SB, "managed"))
        self.assertEqual((a.attempt, a.snapshot, a.capacity), (b3.attempt, b3.snapshot, b3.capacity))
        self.assertEqual((a.previous, a.previous_id, a.record), (B3_OUT, B[2], R3_RECORD))
        self.assertEqual((a.vector_cap, a.loader_max_vectors, a.batch_max_minutes), (8397, 8397, 45))


class B4R3LedgerTest(unittest.TestCase):
    """The vector ledger over A, C, F, B4's PARTIAL pass, r1's refused pass and r2's INCOMPLETE pass (their committed
    evidence) and r3."""

    run_dir = t1.B4R1LedgerTest.run_dir
    loader_pass = t1.B4R1LedgerTest.loader_pass
    before_r1 = t1.B4R1LedgerTest.before_r1

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-b4r3-ledger-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_r2_is_counted_once_with_b4_and_r3_reuses_the_pinned_cap(self):
        self.before_r1()
        t2.place_r1_evidence(self.root)
        d = place_r2_evidence(self.root)
        # r2 ran its script (window recorded), so it is keyed to the loader run at the run's cap, the same key as B4
        self.assertEqual(sc_vectors.counted(d), (("loader-run", B_SPARK_RUN), 8397,
                                                 "the run's --vector-cap (total over all passes)"))
        self.assertEqual(sc_vectors.counted(os.path.join(self.root, *B4_OUT.split("/")))[:2],
                         (("loader-run", B_SPARK_RUN), 8397))
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 10000)
        self.assertEqual([r["vectors"] for r in led["runs"] if r["run"] == ["loader-run", B_SPARK_RUN]], [8397])
        self.assertEqual(sc_vectors.pinned_cap(self.root, B_SPARK_RUN), 8397)
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["dir"], B4_OUT)  # r2 put 0 vectors
        cap, led = sc_vectors.loader_cap(self.root, 8397, spark_run=B_SPARK_RUN,
                                         exclude_dir=os.path.join(self.root, R3_OUT))
        self.assertEqual((cap, led["used"], led["pinnedCap"]), (8397, 1603, 8397))

    def test_the_r3_pass_is_not_counted_again(self):
        self.before_r1()
        t2.place_r1_evidence(self.root)
        place_r2_evidence(self.root)
        self.loader_pass(R3_OUT, B_SPARK_RUN, 8397, 0, "2026-11-23T00:00:00.000Z")
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 10000)
        self.assertEqual([r["vectors"] for r in led["runs"] if r["run"] == ["loader-run", B_SPARK_RUN]], [8397])
        self.assertEqual(sc_vectors.writing_pass(self.root, B_SPARK_RUN)["dir"], B4_OUT)


class B4R3PassTest(StageBase):
    """B1-B3 and B4's PARTIAL pass through the fakes, r1's refused pass and r2's INCOMPLETE pass from their committed
    evidence, then the r3 manifest resumes the same Spark run with B3 as previous. The r3 batch_run outcome in the
    fakes is an assumed shape for the test, not a prediction of the live pass."""

    seed_ledger = wo40.BChainTest.seed_ledger
    b_stage = wo40.BChainTest.b_stage
    b_chain = wo40.BChainTest.b_chain
    next_record = wo40.BChainTest.next_record
    b4_partial = t1.B4R1PassTest.b4_partial
    executed = t1.B4R1PassTest.executed

    def setUp(self):
        # B4R1PassTest.setUp's sandbox (its zero-argument super() cannot be called from this class), plus r3's record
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
        # B4's pass: INCOMPLETE, task exit 5, with B4's recorded counters; the r3 pass (the second loader script run
        # in the sandbox: r1 ran none and r2 is placed from its evidence): the r2 RESUME loads found LOADED, 0 vectors
        b4 = {"event": "batch_run", "family": "loader", "outcome": "INCOMPLETE", "exitCode": 5, "counters": t1.B4_COUNTERS}
        r3 = {"event": "batch_run", "family": "loader", "outcome": "OK", "exitCode": 0,
              "counters": {"entries": 79, "entriesALREADY_LOADED": 12, "entriesLOADED": 10, "entriesNOT_SELECTED": 57,
                           "neptuneLoads": 0, "portVectorsPut": 0, "vectorCap": 8397, "vectorsWithheldByCap": 0}}
        sb.aws("logs.filter-log-events.2.json", {"events": [{"timestamp": 2, "message": json.dumps(b4)}]})
        sb.aws("logs.filter-log-events.3.json", {"events": [{"timestamp": 3, "message": json.dumps(r3)}]})
        sb.record(flag(load(B[0])["command"], "--record"),
                  "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        sb.record(flag(load(B[2])["command"], "--record"), "approval: bounded-pipeline-run\n")
        sb.record(flag(load(B[1])["command"], "--record"), batch_record("entity-resolution", wo40.B_ER_ARGS))
        sb.record(flag(load(B4)["command"], "--record"), batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R1_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R2_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        sb.record(R3_RECORD, batch_record("loader", wo40.B_LD_ARGS))
        t1.manifests_root(sb.root)

    def r3(self, extra_args=(), extra_diff=(), **extra_env):
        m = load(R3)
        diff = "".join("%s\t%s\n" % c for c in [A_R1, A_R2, A_R3] + list(extra_diff))
        env = self.sb.stage_env(R3, m["outputDir"], SC_FAKE_GIT_DIFF=diff, **extra_env)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra_args), env)
        return r, os.path.join(self.sb.root, m["outputDir"])

    def b4_r1_r2(self):
        dirs, b4_dir = self.b4_partial()
        r1_dir = t2.place_r1_evidence(self.sb.root)
        r2_dir = place_r2_evidence(self.sb.root, spark_run=wo40.SR)
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)
        return b4_dir, r1_dir, r2_dir

    def test_r3_resumes_the_same_spark_run_with_b3_as_previous_and_writes_no_new_ledger_count(self):
        b4_dir, r1_dir, r2_dir = self.b4_r1_r2()
        r = self.next_record(R3)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("# vector ledger: 1603 of 10000 already counted; this loader's --vector-cap: 8397 (manifest cap "
                      "8397, pinned by an earlier pass)", r.stdout)
        r, d = self.r3()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["experiment"], res["attempt"], res["snapshot"]), ("SUCCEEDED", "b", 8, SB))
        self.assertEqual(res["effectiveVectorCap"], 8397)
        self.assertEqual(res["ids"]["sparkRunId"], wo40.SR)
        self.assertEqual(res["previousStage"]["outputDir"], B3_OUT)
        led = helpers.load_json(os.path.join(d, "vector-ledger.json"))
        self.assertEqual((led["used"], led["pinnedCap"], led["effectiveVectorCap"]), (1603, 8397, 8397))
        ex = self.executed()
        self.assertEqual(len(ex), 2)  # B4 and r3 (r1 ran no script; r2 is placed from its evidence)
        self.assertEqual(flag(ex[1]["argv"], "--approval-record"), R3_RECORD)
        self.assertEqual(json.loads(flag(ex[1]["argv"], "--args-json")), json.loads(flag(ex[0]["argv"], "--args-json")))
        args = json.loads(flag(ex[1]["argv"], "--args-json"))
        self.assertEqual((flag(args, "--run-id"), flag(args, "--vector-cap"), flag(args, "--max-vectors")),
                         (wo40.SR, "8397", "8397"))
        ld = helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]
        self.assertEqual(ld["withheldFromWritingPass"]["dir"], B4_OUT)
        self.sb.run_record(R3, out_rel=R3_OUT, stamp="20261123T000000Z")
        after = sc_vectors.ledger(self.sb.root)
        self.assertEqual(after["used"], 10000)
        self.assertEqual([x["vectors"] for x in after["runs"] if x["run"] == ["loader-run", wo40.SR]], [8397])
        for kept in (b4_dir, r1_dir, r2_dir):  # the earlier failed and refused passes are kept
            self.assertTrue(os.path.isfile(os.path.join(kept, "SHA256SUMS")), kept)

    def test_r3_ending_incomplete_again_is_kept_and_still_counts_nothing_new(self):
        self.b4_r1_r2()
        # the shape r2 recorded (its loads resubmitted again): INCOMPLETE, exit 5, 0 vectors
        again = {"event": "batch_run", "family": "loader", "outcome": "INCOMPLETE", "exitCode": 5, "counters": R2_COUNTERS}
        self.sb.aws("logs.filter-log-events.3.json", {"events": [{"timestamp": 3, "message": json.dumps(again)}]})
        r, d = self.r3(SC_FAKE_BATCH_FAIL="loader")
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["effectiveVectorCap"]), ("FAILED", 8397))
        self.assertEqual(helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]["outcome"], "INCOMPLETE")
        self.assertTrue(os.path.isfile(os.path.join(d, "SHA256SUMS")))
        self.sb.run_record(R3, status="FAILED", out_rel=R3_OUT, stamp="20261123T000000Z")
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)
        self.assertEqual(len(self.executed()), 2)

    def test_r3_is_refused_before_its_script_when_the_tests_are_committed_with_it(self):
        self.b4_r1_r2()
        r, d = self.r3(extra_diff=TESTS_TOO)
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("would not be one experiment", res["failure"])
        self.assertIn("experiments/tests/test_retry_b4_r3.py (not an experiment manifest)", res["failure"])
        self.assertEqual(len(self.executed()), 1)  # only B4's

    def test_r3_with_another_attempt_is_refused_by_the_attempt_check(self):
        self.b4_r1_r2()
        r, d = self.r3(extra_args=["--attempt", "9"])
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("attempt differs from the previous stage (8 vs 9)", res["failure"])
        self.assertEqual(len(self.executed()), 1)


if __name__ == "__main__":
    unittest.main()
