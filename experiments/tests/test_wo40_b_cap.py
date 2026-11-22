"""P15-WO-40: Experiment B at about 50,000 works with the Hadoop candidate cap.

1. stage_run.py --hadoop-max-candidates-per-member K (integer >= 0, hadoop stage only): K > 0 is passed
   to scripts/run-bounded-pipeline.sh as --hadoop-max-candidates-per-member K (the interface fixed in
   work-orders/P15-WO-38-39-40.md) and recorded in stage-result.json; the stage record must quote
   "hadoop-max-candidates-per-member: K" (the human's re-approval of a policy deviation). K = 0, the
   default, passes nothing: the command line is exactly A's.
2. The never-run B1-B4 manifests, updated in place: K = 5 on B1, the bounds "to match P15-WO-39", the
   cost arithmetic per stage, and B4's --vector-cap 8397 (10,000 - the 1,603 the ledger counts).
Offline: fakes only, no AWS, no git."""

import contextlib
import io
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
from test_manifests import validate
from test_stages import HR, ER, SR, IDS, S, StageBase, batch_record, cmd_sha, record_of

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_experiment as E  # noqa: E402
import sc_vectors  # noqa: E402

B = ("p15-b1-hadoop-50k", "p15-b2-er-50k", "p15-b3-spark-50k", "p15-b4-loader-50k")
SB = "snapshot-2026-11-25"
FLAG = "--hadoop-max-candidates-per-member"
LEDGER_BEFORE_B = 1603  # A 1,000 + C attempt 1 0 + C-r2 300 + C-r3 300 + F 3 (P15-WO-35)
B_ER_ARGS = ["--snapshot", SB, "--run-id", HR, "--max-pairs", "100", "--max-seconds", str(45 * 60 - 120)]
B_LD_ARGS = ["--snapshot", SB, "--run-id", SR, "--max-vectors", "8397", "--vector-cap", "8397",
             "--max-seconds", str(45 * 60 - 120)]
EMR_USD_PER_CLUSTER_HOUR = 0.6050  # 3 x m6g.xlarge + EMR fee + gp3 (verification/public-pricing-2026-11-20.md, P15-WO-39)
ER_TASK_USD_PER_HOUR = 4 * 0.03238 + 30 * 0.00356 + 0.005  # 0.24132
LOADER_TASK_USD_PER_HOUR = 2 * 0.03238 + 16 * 0.00356 + 0.005  # 0.12672: 2 vCPU / 16 GB ARM (P15-WO-39a)
A4_ITEMS_WRITTEN = 86196  # portItemsWritten, target/experiments/p15-a4-loader-10k-r5-r1/raw-run-01 (P15-WO-40a)
CAPPED_RULE = "hadoop-blocking/2+blocking-candidate-cap/1"
# P15-WO-40b: B1 attempt 1 was refused (A used the attempt-keyed Hadoop output roots 1-5); B moved to attempt 6
# and B1 to raw-run-02 (raw-run-01 keeps the refused run). P15-WO-40c: B1 attempt 6 failed at CreateClusterManaged
# after the script's attempt-6 claim; B moved to attempt 7 and B1 to raw-run-03 (raw-run-02 keeps the failed run).
# P15-WO-44: B1 attempt 7 SUCCEEDED (raw-run-03) but B2 attempt 7 (raw-run-01) was refused (exit 6,
# NegativeArraySizeException, fixed in P15-WO-43); the chain rule refuses to continue after the fix, so B moves to
# attempt 8, B1 to raw-run-04 and B2 to raw-run-02 (B3 and B4 never ran: raw-run-01)
B_ATTEMPT = 8
B_OUT = {"p15-b1-hadoop-50k": "target/experiments/p15-b1-hadoop-50k/raw-run-04",
         "p15-b2-er-50k": "target/experiments/p15-b2-er-50k/raw-run-02",
         "p15-b3-spark-50k": "target/experiments/p15-b3-spark-50k/raw-run-01",
         "p15-b4-loader-50k": "target/experiments/p15-b4-loader-50k/raw-run-01"}


def path(mid):
    # SCRIPTS_EXPERIMENTS: the mutant copy under mutants.py, so a mutated manifest is what these tests read
    return os.path.join(helpers.SCRIPTS_EXPERIMENTS, mid, "manifest.json")


def load(mid):
    return helpers.load_json(path(mid))


def flag(cmd, name):
    return cmd[cmd.index(name) + 1] if name in cmd else None


def ceil_cents(x):
    return math.ceil(round(x * 100, 6)) / 100.0


class CandidateCapArgsTest(unittest.TestCase):
    def parse(self, mid, extra=()):
        return stage_run.parse_args(load(mid)["command"][1:] + list(extra))

    def test_default_is_off_and_an_explicit_zero_is_off(self):
        self.assertEqual(self.parse("p15-a1-hadoop-10k-r5").candidate_cap, 0)
        self.assertEqual(self.parse("p15-a1-hadoop-10k-r5", [FLAG, "0"]).candidate_cap, 0)
        self.assertEqual(self.parse(B[0]).candidate_cap, 5)

    def test_the_flag_belongs_to_the_hadoop_stage_only(self):
        for mid in ("p15-a2-er-10k-r5", "p15-a3-spark-10k-r5", "p15-a4-loader-10k-r5", B[1], B[2], B[3]):
            self.assertIsNone(self.parse(mid).candidate_cap, mid)
            for k in ("5", "0"):
                with self.assertRaises(E.ExperimentError) as cm:
                    self.parse(mid, [FLAG, k])
                self.assertEqual(cm.exception.code, 2, mid)
                self.assertIn("hadoop stage only", str(cm.exception))

    def test_a_negative_or_non_integer_k_is_refused(self):
        with self.assertRaises(E.ExperimentError) as cm:
            self.parse("p15-a1-hadoop-10k-r5", [FLAG, "-1"])
        self.assertEqual(cm.exception.code, 2)
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):  # argparse's own refusal
            self.parse("p15-a1-hadoop-10k-r5", [FLAG, "five"])

    def test_the_flag_is_not_a_free_retry_flag(self):
        self.assertNotIn(FLAG, stage_run.RETRY_FREE_FLAGS)
        cmd = load(B[0])["command"]
        self.assertEqual(stage_run._strip_flags(cmd)[-2:], [FLAG, "5"])


class CandidateCapScriptCheckTest(unittest.TestCase):
    """script_supports_candidate_cap reads the approved script's text (a live B1 refuses without it)."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-cap-")
        os.makedirs(os.path.join(self.root, "scripts"))
        self.old = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR")
        os.environ["SC_EXPERIMENT_SCRIPTS_DIR"] = self.root

    def tearDown(self):
        if self.old is None:
            os.environ.pop("SC_EXPERIMENT_SCRIPTS_DIR", None)
        else:
            os.environ["SC_EXPERIMENT_SCRIPTS_DIR"] = self.old
        shutil.rmtree(self.root, ignore_errors=True)

    def write(self, text):
        with open(os.path.join(self.root, "scripts", "run-bounded-pipeline.sh"), "w") as f:
            f.write(text)

    def test_absent_script_or_flag_is_false_and_the_flag_is_true(self):
        self.assertFalse(stage_run.script_supports_candidate_cap())
        self.write("    --max-minutes) MAX_MINUTES=\"${2:-}\"; shift 2 ;;\n")
        self.assertFalse(stage_run.script_supports_candidate_cap())
        self.write("    --hadoop-max-candidates-per-member) CAND_CAP=\"${2:-}\"; shift 2 ;;\n")
        self.assertTrue(stage_run.script_supports_candidate_cap())


def deploy_p15_wo_39(sb, capped_run=True):
    """The sandbox as after P15-WO-39's deploy: emr_bounds.execution_timeout_seconds 8940, and (capped_run)
    a Hadoop run manifest that records the K = 5 cap as P15-WO-38's driver writes it."""
    tf = helpers.load_json(sb.tf_file)
    tf["emr_bounds"]["execution_timeout_seconds"] = 8940
    with open(sb.tf_file, "w") as f:
        json.dump(tf, f)
    if capped_run:
        rm = helpers.load_json(os.path.join(helpers.FIXTURES, "run-manifest-local-20261120.json"))
        rm["ruleVersions"]["blocking"] = CAPPED_RULE
        rm["config"]["maxCandidatesPerMember"] = 5
        rm["config"]["candidateCapRule"] = "blocking-candidate-cap/1"
        p = os.path.join(sb.root, "run-manifest-capped.json")
        with open(p, "w") as f:
            json.dump(rm, f)
        sb.env["SC_FAKE_RUN_MANIFEST"] = p


class CandidateCapProblemsTest(unittest.TestCase):
    def test_the_run_manifest_must_record_the_capped_rule_and_k(self):
        ok = {"ruleVersions": {"blocking": CAPPED_RULE}, "config": {"maxCandidatesPerMember": 5}}
        self.assertEqual(stage_run.candidate_cap_problems(ok, 5), [])
        self.assertEqual(len(stage_run.candidate_cap_problems(ok, 6)), 1)
        for bad in ({"ruleVersions": {"blocking": "hadoop-blocking/2"}, "config": {"maxCandidatesPerMember": 5}},
                    {"ruleVersions": {"blocking": CAPPED_RULE}, "config": {"maxCandidatesPerMember": "5"}},
                    {"ruleVersions": {"blocking": CAPPED_RULE}, "config": {"maxCandidatesPerMember": True}},
                    {"ruleVersions": {"blocking": CAPPED_RULE}, "config": {}}, {}, None, "x"):
            self.assertTrue(stage_run.candidate_cap_problems(bad, 5), bad)
        self.assertEqual(stage_run.CANDIDATE_CAP_EXECUTION_TIMEOUT_SECONDS, 840 + 2880 + 60 + 4200 + 120 + 240 + 600)


class CandidateCapStageTest(StageBase):
    """The hadoop stage through the fakes: K = 0 gives A's exact command line, K = 5 adds the flag."""

    def pipeline_argv(self):
        ex = [s for s in self.scripts() if s["script"] == "run-bounded-pipeline.sh" and "--execute" in s["argv"]]
        self.assertEqual(len(ex), 1)
        return ex[0]["argv"]

    def run_manifest(self, mid, extra=(), record=None, record_text="approval: bounded-pipeline-run\n"):
        m = load(mid)
        cmd = m["command"][1:] + list(extra)
        self.sb.record(record or flag(cmd, "--record"), record_text)
        r = self.sb.run("experiments/pipeline/stage_run.py", cmd, self.sb.stage_env(mid, m["outputDir"]))
        return r, os.path.join(self.sb.root, m["outputDir"])

    def test_k0_command_line_is_exactly_the_one_without_the_flag(self):
        r, d = self.stage(0)  # A1, the canonical manifest, no flag
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        argv = self.pipeline_argv()
        report = argv[argv.index("--report-dir") + 1]
        self.assertEqual(os.path.realpath(report), os.path.realpath(os.path.join(d, "stages", "hadoop", "report")))
        self.assertEqual(argv, [
            "--engine", "workflow", "--env", "course", "--snapshot", S, "--attempt", "1", "--capacity", "fixed",
            "--max-instances", "2", "--max-minutes", "60", "--instance-type", "m6g.xlarge", "--report-dir", report,
            "--dblp-object", "dblp-2026-11-01-head-496732.xml",
            "--dblp-sha256", "8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280",
            "--approval-record", "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop.md", "--execute"])

    def test_k0_is_recorded_as_0(self):
        r, d = self.stage(0)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["hadoopMaxCandidatesPerMember"]), ("SUCCEEDED", 0))

    def test_an_explicit_zero_passes_nothing(self):
        r, d = self.run_manifest("p15-a1-hadoop-10k-r5", [FLAG, "0"])
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        argv = self.pipeline_argv()
        self.assertNotIn(FLAG, argv)
        self.assertEqual(argv[argv.index("--dblp-sha256"):], [
            "--dblp-sha256", "8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280",
            "--approval-record", "docs/agent-runs/phase-15/human-gate-pipeline-p15-a-hadoop-r5.md", "--execute"])
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["hadoopMaxCandidatesPerMember"], 0)

    def test_b1_passes_k5_to_the_script_and_records_it(self):
        deploy_p15_wo_39(self.sb)
        r, d = self.run_manifest(B[0], record_text="approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        argv = self.pipeline_argv()
        i = argv.index(FLAG)
        self.assertEqual(argv[i + 1], "5")
        self.assertEqual(argv.count(FLAG), 1)
        self.assertEqual(argv[i - 2:i], ["--dblp-sha256", flag(load(B[0])["command"], "--dblp-sha256")])
        self.assertEqual(argv[i + 2:], ["--approval-record", "docs/agent-runs/phase-15/human-gate-pipeline-p15-b-hadoop.md",
                                        "--execute"])
        self.assertEqual((flag(argv, "--max-minutes"), flag(argv, "--capacity"), flag(argv, "--max-instances")),
                         ("150", "managed", "3"))
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["hadoopMaxCandidatesPerMember"]), ("SUCCEEDED", 5))
        self.assertEqual((res["candidateCapCheck"]["recordedBlockingRule"], res["candidateCapCheck"]["recordedK"],
                          res["candidateCapCheck"]["problems"]), (CAPPED_RULE, 5, []))

    def test_b1_refuses_before_any_aws_call_while_the_p15_wo_39_state_machine_is_not_deployed(self):
        # the sandbox's Terraform outputs are the pre-P15-WO-39 ones (execution_timeout_seconds 3600)
        r, d = self.run_manifest(B[0], record_text="approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "REFUSED")
        self.assertIn("execution_timeout_seconds is 3600, not 8940", res["failure"])
        self.assertEqual(self.scripts(), [])
        self.assertEqual(self.sb.aws_calls(), [])

    def test_b1_whose_run_does_not_record_the_cap_is_failed(self):
        deploy_p15_wo_39(self.sb, capped_run=False)  # the fake run manifest stays the uncapped one
        r, d = self.run_manifest(B[0], record_text="approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["label"]), ("FAILED", "FAILED STAGE (kept, not discarded)"))
        self.assertIn("does not record the candidate cap", res["failure"])
        chk = res["candidateCapCheck"]
        self.assertEqual((chk["recordedBlockingRule"], chk["recordedK"]), ("hadoop-blocking/2", "not recorded"))
        self.assertEqual(len(chk["problems"]), 2)
        self.assertTrue(os.path.isfile(os.path.join(d, "SHA256SUMS")))

    def test_a_k0_stage_needs_neither_check(self):
        deploy_p15_wo_39(self.sb, capped_run=False)
        r, d = self.stage(0)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIsNone(helpers.load_json(os.path.join(d, "stage-result.json"))["candidateCapCheck"])

    def test_b1_refuses_before_any_script_when_the_record_does_not_quote_k(self):
        deploy_p15_wo_39(self.sb)
        for text in ("approval: bounded-pipeline-run\n", "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 6\n",
                     "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\nhadoop-max-candidates-per-member: 5\n"):
            sb_scripts = len(self.scripts())
            mid = B[0]
            shutil.rmtree(os.path.join(self.sb.root, "target", "experiments", mid), ignore_errors=True)
            r, d = self.run_manifest(mid, record_text=text)
            self.assertEqual(r.returncode, 3, text)
            res = helpers.load_json(os.path.join(d, "stage-result.json"))
            self.assertEqual(res["status"], "RECORD_MISMATCH", text)
            self.assertIn("hadoop-max-candidates-per-member: 5", res["failure"])
            self.assertEqual(len(self.scripts()), sb_scripts, text)

    def test_a_flag_on_a_later_stage_is_refused_before_anything_runs(self):
        self.chain(1)
        n = len(self.scripts())
        cmd = load(IDS[1])["command"][1:] + [FLAG, "5"]
        r = self.sb.run("experiments/pipeline/stage_run.py", cmd, self.sb.stage_env(IDS[1]))
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("hadoop stage only", r.stderr)
        self.assertEqual(len(self.scripts()), n)


class BChainTest(StageBase):
    """B1-B4 through the fakes as one experiment (snapshot-2026-11-25), with the ledger at 1,603."""

    def setUp(self):
        super().setUp()
        sb = self.sb
        deploy_p15_wo_39(sb)
        sb.aws("s3api.list-objects-v2.json", {"CommonPrefixes": [{"Prefix": "graph/spark/%s/%s/" % (SB, SR)}]})
        sb.head("curated/entity-resolution/%s/%s/manifest.json" % (SB, ER), 10)
        sb.head("graph/spark/%s/%s/_SUCCESS" % (SB, SR), 0)
        sb.obj("graph/spark/%s/%s/_run-manifest.json" % (SB, SR), json.dumps(
            {"runId": SR, "inputs": [{"name": "hadoop", "runId": HR}, {"name": "resolution", "runId": ER}]}).encode())
        export = "curated/hadoop/%s/%s/phase4-jsonl/" % (SB, HR)
        sb.head(export + "export-manifest.json", 1837)
        for name, n in (("selected-works.jsonl", 70000000), ("match-candidates.jsonl", 791000000),
                        ("pair-candidates.jsonl", 30000000)):
            sb.head(export + name, n)
        sb.obj(export + "export-manifest.json", b"{}")
        sb.obj("graph/spark/%s/%s/_load-manifest.json" % (SB, SR),
               helpers.read_bytes(os.path.join(helpers.REPO, "modules/storage/src/test/resources/fixtures/p7-wo-02b/"
                                               "run-9e35908d2405e70f02d7e11b7fb56137/_load-manifest.json")))
        ld_ev = {"event": "batch_run", "family": "loader", "outcome": "COMPLETED", "exitCode": 0,
                 "counters": {"portVectorsPut": 8397, "vectorsWithheldByCap": 20000, "vectorCap": 8397}}
        sb.aws("logs.filter-log-events.2.json", {"events": [{"timestamp": 2, "message": json.dumps(ld_ev)}]})
        sb.record(flag(load(B[0])["command"], "--record"),
                  "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n")
        sb.record(flag(load(B[2])["command"], "--record"), "approval: bounded-pipeline-run\n")
        sb.record(flag(load(B[1])["command"], "--record"), batch_record("entity-resolution", B_ER_ARGS))
        sb.record(flag(load(B[3])["command"], "--record"), batch_record("loader", B_LD_ARGS))

    def seed_ledger(self, used):
        d = self.sb.stage_dir("p15-c-embedding-backlog")
        st = E.RawStore(d)
        st.write_json("run-context.json", {"experimentId": "p15-c-embedding-backlog", "startedAt": "2026-11-22T11:00:00.000Z"})
        st.write_json("summary.json", {"schema": "experiment-c-summary-v1", "workerTotals": {"written": used},
                                       "messagesAcceptedBySqs": 300})
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], used)

    def b_stage(self, i, **extra):
        mid = B[i]
        m = load(mid)  # the manifest's outputDir (B1: raw-run-04, B2: raw-run-02, P15-WO-44)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:], self.sb.stage_env(mid, m["outputDir"], **extra))
        return r, os.path.join(self.sb.root, m["outputDir"])

    def b_chain(self, upto):
        dirs = []
        for i in range(upto):
            r, d = self.b_stage(i)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.sb.run_record(B[i], out_rel=load(B[i])["outputDir"])
            dirs.append(d)
        return dirs

    def next_record(self, mid):
        env = dict(self.sb.env)
        env["SC_EXPERIMENT_PREVIOUS_ROOT"] = self.sb.root
        return subprocess.run([sys.executable, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "next_record.py"),
                               "--manifest", "experiments/%s/manifest.json" % mid], env=env, capture_output=True, text=True)

    def test_the_b_chain_is_one_experiment_with_k5_and_the_8397_cap(self):
        self.seed_ledger(LEDGER_BEFORE_B)
        r = self.next_record(B[0])
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("\nhadoop-max-candidates-per-member: 5\n", r.stdout)
        self.assertIn("max-minutes: 150\n", r.stdout)
        dirs = self.b_chain(3)
        r = self.next_record(B[3])
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("# vector ledger: 1603 of 10000 already counted; this loader's --vector-cap: 8397 (manifest cap 8397); "
                      "--max-vectors 8397 (per pass)", r.stdout)
        self.assertIn("command-sha256: %s" % cmd_sha("loader", B_LD_ARGS), r.stdout)
        r, d = self.b_stage(3)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        dirs.append(d)
        res = [helpers.load_json(os.path.join(x, "stage-result.json")) for x in dirs]
        self.assertEqual([x["status"] for x in res], ["SUCCEEDED"] * 4)
        self.assertEqual([x["hadoopMaxCandidatesPerMember"] for x in res], [5, None, None, None])
        self.assertEqual({x["snapshot"] for x in res}, {SB})
        self.assertEqual(res[3]["effectiveVectorCap"], 8397)
        ex = [s for s in self.scripts() if "--execute" in s["argv"]]
        self.assertEqual([s["argv"].count(FLAG) for s in ex], [1, 0, 0, 0])
        ld_args = json.loads(flag(ex[3]["argv"], "--args-json"))
        self.assertEqual((flag(ld_args, "--vector-cap"), flag(ld_args, "--max-vectors")), ("8397", "8397"))
        out = os.path.join(self.sb.root, "combined-b")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")]
                           + sum([["--stage-dir", x] for x in dirs], []) + ["--out", out, "--allow-offline-test-run",
                                                                           "--er-task-usd-per-hour", "0.24132"],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        c = helpers.load_json(os.path.join(out, "experiment-summary.json"))
        self.assertEqual((c["chainProblems"], c["hadoopMaxCandidatesPerMember"]), ([], 5))

    def test_a_later_vector_run_lowers_the_cap_and_the_8397_record_no_longer_matches(self):
        self.seed_ledger(LEDGER_BEFORE_B + 97)
        self.b_chain(3)
        r = self.next_record(B[3])
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("this loader's --vector-cap: 8300 (manifest cap 8397)", r.stdout)
        r, d = self.b_stage(3)
        self.assertEqual(r.returncode, 3)
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["status"], "RECORD_MISMATCH")

    def test_a_combined_a_chain_reports_k0(self):
        dirs = self.chain(4)
        out = os.path.join(self.sb.root, "combined-a")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")]
                           + sum([["--stage-dir", x] for x in dirs], []) + ["--out", out, "--allow-offline-test-run"],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(helpers.load_json(os.path.join(out, "experiment-summary.json"))["hadoopMaxCandidatesPerMember"], 0)


class BManifestsTest(unittest.TestCase):
    def test_the_four_validate_and_are_updated_in_place(self):
        for mid in B:
            self.assertEqual(validate(path(mid)), (0, "OK"), mid)
            m = load(mid)
            self.assertEqual((m["id"], m["outputDir"]), (mid, B_OUT[mid]))
            self.assertEqual(m["metricLocations"][0], B_OUT[mid])
            self.assertNotIn("retryOf", m["resourceLimits"])  # updated in place, not retried (P15-WO-44: B restarts from B1)
            self.assertIn("bounds re-set in P15-WO-40", m["description"])
            self.assertNotIn("provisional, re-set from A", m["description"])

    def test_only_b1_passes_k5_and_every_b_manifest_states_the_deviation(self):
        self.assertEqual(flag(load(B[0])["command"], FLAG), "5")
        for mid in B[1:]:
            self.assertNotIn(FLAG, load(mid)["command"])
        for mid in B:
            rl = load(mid)["resourceLimits"]
            self.assertEqual(rl["hadoopMaxCandidatesPerMember"], 5, mid)
            for part in ("POLICY DEVIATION", "re-approved by the human in B's records", "4.30 GB", "2,147,483,639",
                         "774,173", "3,193,055", "3,967,228", "47,757", "1,249,220,325", "9,011 blocks", "214,859 member-block entries",
                         "blocking-candidate-cap/1", "hadoop-blocking/2+blocking-candidate-cap/1", "run ID changes with K",
                         "min(n - 1, 2K)", "not comparable to A's",
                         "'hadoop-max-candidates-per-member: 5'"):
                self.assertIn(part, rl["candidateCapDeviation"], (mid, part))
            self.assertIn("58%", rl["erInputLimitNote"])
            self.assertIn("23,040 MiB", rl["erTaskSize"])
        # P15-WO-38's measurement: kept + dropped = uncapped, and the ER input share of the code ceiling
        self.assertEqual(774173 + 3193055, 3967228)
        self.assertEqual(round(100 * 1249220325 / 2147483639), 58)
        self.assertIn("POLICY DEVIATION", load(B[0])["description"])
        self.assertIn("774,173 of 3,967,228", load(B[0])["description"])
        self.assertIn("about 1.25 GB", load(B[1])["description"])

    def test_bounds_to_match_p15_wo_39(self):
        b1, b3 = load(B[0]), load(B[2])
        pmm = int(flag(b1["command"], "--pipeline-max-minutes"))
        self.assertEqual(pmm, 150)
        self.assertEqual(int(flag(b3["command"], "--pipeline-max-minutes")), pmm)
        for m in (b1, b3):
            self.assertEqual(m["resourceLimits"]["pipelineMaxMinutes"], pmm)
            self.assertEqual(m["wallClockBoundSeconds"], 60 * pmm + 1200)
            # the stage's subprocess window (wall - 900 reserve) covers the script's own client bound
            self.assertGreaterEqual(m["wallClockBoundSeconds"] - 900, 60 * pmm)
        # P15-WO-39's execution worst case (Hadoop step 2,880 s, Spark step 4,200 s) fits the 150 minutes, and
        # run-bounded-pipeline.sh refuses a --max-minutes below it (so 149..150 for both EMR stages)
        worst = 840 + 2880 + 60 + 4200 + 120 + 2 * 120 + 600
        self.assertEqual(worst, 8940)
        self.assertTrue(worst <= 60 * pmm <= 9000)
        self.assertEqual(math.ceil(worst / 60.0), 149)
        for mid in (B[1], B[3]):
            m = load(mid)
            bmm = int(flag(m["command"], "--batch-max-minutes"))
            self.assertEqual(bmm, 45)
            self.assertLessEqual(bmm, 120)  # batch_max_task_minutes
            self.assertEqual(m["wallClockBoundSeconds"], 60 * bmm + 900)
        for mid in B:
            for part in ("matched to P15-WO-39", "2,880", "4,200", "8,940", "HARD_MAX_MINUTES 150", "max-minutes >= 150",
                         "4.2 x A", "0..250"):
                self.assertIn(part, load(mid)["resourceLimits"]["boundsToMatch"], (mid, part))

    def test_cost_bounds_follow_their_arithmetic(self):
        b = {mid: load(mid) for mid in B}
        pmm = int(flag(b[B[0]]["command"], "--pipeline-max-minutes"))
        # the server-side cluster lifetime of each EMR path (P15-WO-39): provisioning + step Task + termination
        for mid, task, want in ((B[0], 2880 + 60 + 120, 0.76), (B[2], 4200 + 120 + 120, 0.99)):
            life = 840 + task + 600
            self.assertEqual(b[mid]["costBoundUsd"], ceil_cents(EMR_USD_PER_CLUSTER_HOUR * life / 3600.0), mid)
            self.assertEqual(b[mid]["costBoundUsd"], want, mid)
            self.assertIn("{:,} s x 0.6050".format(life), b[mid]["resourceLimits"]["stageCostBoundScope"])
            # the 150-minute client bound is stated as the ceiling if the server-side bounds failed
            self.assertIn("1.5125", b[mid]["resourceLimits"]["stageCostBoundScope"])
        self.assertAlmostEqual(EMR_USD_PER_CLUSTER_HOUR * pmm / 60.0, 1.5125)
        self.assertAlmostEqual(ER_TASK_USD_PER_HOUR, 0.24132)
        er = 45 / 60.0 * ER_TASK_USD_PER_HOUR + 614400 * 0.50 / 1e6 + 0.06 + 0.05
        self.assertEqual(b[B[1]]["costBoundUsd"], ceil_cents(er))
        self.assertIn("0.24132", b[B[1]]["resourceLimits"]["erTaskSize"])
        voyage = 8397 * 8192 / 4.0 * 0.02 / 1e6
        self.assertAlmostEqual(voyage, 0.344, places=3)
        self.assertAlmostEqual(LOADER_TASK_USD_PER_HOUR, 0.12672)
        # DynamoDB: A4's recorded items x 5 for B x 2 write request units x 0.625 USD per million (P15-WO-40a)
        ddb = A4_ITEMS_WRITTEN * 5 * 2 * 0.625 / 1e6
        self.assertAlmostEqual(ddb, 0.538725)
        s3_vectors, s3_and_logs = 0.01, 0.02
        loader = 45 / 60.0 * LOADER_TASK_USD_PER_HOUR + 3.00 + voyage + ddb + s3_vectors + s3_and_logs
        self.assertEqual(b[B[3]]["costBoundUsd"], ceil_cents(loader))
        self.assertEqual(b[B[3]]["costBoundUsd"], 4.01)
        scope = b[B[3]]["resourceLimits"]["stageCostBoundScope"]
        for part in ("0.12672", "2 vCPU / 16 GB", "86,196", "430,980 items x 2", "0.539", "17 PutVectors", "4.008"):
            self.assertIn(part, scope, part)
        self.assertNotIn("0.0283", scope)
        total = round(sum(m["costBoundUsd"] for m in b.values()), 2)
        self.assertEqual(total, 6.36)
        for m in b.values():
            self.assertEqual(m["resourceLimits"]["experimentCostBoundUsd"], total)
            self.assertIn("6.36", m["resourceLimits"]["experimentCostArithmetic"])
            self.assertLessEqual(m["costBoundUsd"], 25)

    def test_b4_cap_is_what_the_ledger_leaves_and_the_chain_shares_the_budget(self):
        b4 = load(B[3])
        cap = int(flag(b4["command"], "--vector-cap"))
        self.assertEqual(cap, sc_vectors.PROJECT_CAP - LEDGER_BEFORE_B)
        self.assertEqual(cap, 8397)
        self.assertEqual(int(flag(b4["command"], "--loader-max-vectors")), cap)
        self.assertEqual(b4["resourceLimits"]["vectorCap"], cap)
        self.assertIn("min(8397, 10,000 - vectors already counted", b4["resourceLimits"]["vectorCapRule"])
        for mid in B:
            m = load(mid)
            self.assertEqual(flag(m["command"], "--loader-max-vectors"), "8397", mid)
            self.assertEqual(m["resourceLimits"]["loaderMaxVectors"], 8397, mid)
            self.assertIn("1,603", m["resourceLimits"]["vectorCapShare"])
            self.assertIn("8,397", m["resourceLimits"]["vectorCapShare"])
            self.assertNotIn("8600", json.dumps(m["command"]))

    def test_stage_run_accepts_each_b_command(self):
        for mid, stage in zip(B, stage_run.STAGES):
            a = stage_run.parse_args(load(mid)["command"][1:])
            self.assertEqual((a.stage, a.experiment, a.snapshot, a.attempt), (stage, "b", SB, B_ATTEMPT), mid)
            self.assertEqual(a.candidate_cap, 5 if stage == "hadoop" else None)

    def test_a_change_to_a_b_manifest_between_b_stages_is_refused(self):
        root = tempfile.mkdtemp(prefix="sc-exp-b-")
        try:
            for mid in B:
                os.makedirs(os.path.join(root, "experiments", mid))
                shutil.copyfile(path(mid), os.path.join(root, "experiments", mid, "manifest.json"))
            for mid in B:
                p = stage_run.retry_rule_problems([("M", "experiments/%s/manifest.json" % mid)], "b", root)
                self.assertTrue(p and p[0].startswith("M "), (mid, p))
        finally:
            shutil.rmtree(root, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
