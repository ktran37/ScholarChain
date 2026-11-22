"""P15-WO-40b: B1 attempt 1 was refused by scripts/run-bounded-pipeline.sh before any AWS write
("output prefix s3://<artifact>/bounded-run/course/out/attempt-1/ is not empty; use a new --attempt"):
the Hadoop output root is keyed by the attempt only (run-bounded-pipeline.sh:490), and A used attempts
1-5. B never produced a usable stage, so B1-B4 are updated in place to --attempt 6, B1 to raw-run-02
(raw-run-01 keeps the refused run), and B2's --previous to it.

stage_run.py now refuses a hadoop stage first, before anything runs, when a local hadoop
stage-result.json (script started) or a claim build/bounded-run-report/claims/course/*/attempt-<n>.json
records the same attempt; next_record.py makes the same check before it prints a hadoop record.
Offline: fakes only, no AWS, no git."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
from test_stages import IDS, StageBase
from test_wo40_b_cap import B, B_ATTEMPT, B_OUT, SB, deploy_p15_wo_39, flag, load

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402

B1_RECORD_TEXT = "approval: bounded-pipeline-run\nhadoop-max-candidates-per-member: 5\n"
WINDOW = {"start": "2026-11-21T14:51:24.000Z", "end": "2026-11-21T15:10:00.000Z"}


def write_json(root, rel, doc):
    p = os.path.join(root, *rel.split("/"))
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w") as f:
        json.dump(doc, f)
    return p


def stage_result(root, mid, attempt, stage="hadoop", window=WINDOW, run="raw-run-01"):
    return write_json(root, "target/experiments/%s/%s/stage-result.json" % (mid, run),
                      {"schema": "experiment-stage-result-v1", "stage": stage, "attempt": attempt, "window": window,
                       "status": "SUCCEEDED" if isinstance(window, dict) else "REFUSED"})


def claim(root, snapshot, n, **over):
    """The script's claim file attempt-<n>.json (fields as write_attempt_claim writes them), with overrides."""
    doc = {"kind": "bounded-pipeline-attempt-claim", "environment": "course", "datasetSnapshot": snapshot,
           "attempt": n, "runHadoop": True, "engine": "workflow"}
    doc.update(over)
    return write_json(root, "build/bounded-run-report/claims/course/%s/attempt-%d.json" % (snapshot, n), doc)


class HadoopAttemptUsesTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-wo40b-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_a_started_hadoop_stage_of_any_experiment_or_snapshot_counts(self):
        stage_result(self.root, "p15-a1-hadoop-10k", 1)
        stage_result(self.root, "p15-b1-hadoop-50k", 1)  # B's own refused attempt-1 run counts too
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 1), [
            "target/experiments/p15-a1-hadoop-10k/raw-run-01/stage-result.json",
            "target/experiments/p15-b1-hadoop-50k/raw-run-01/stage-result.json"])
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 6), [])

    def test_what_does_not_count(self):
        stage_result(self.root, "p15-x-refused", 6, window="not recorded")  # nothing ran: no attempt burnt
        stage_result(self.root, "p15-x-er", 6, stage="er")
        stage_result(self.root, "p15-x-spark", 6, stage="spark")  # a Spark-only run reuses its attempt's root
        stage_result(self.root, "p15-x-str", "6")
        stage_result(self.root, "p15-x-bool", True)  # True == 1 in Python: not an attempt
        write_json(self.root, "target/experiments/p15-x-elsewhere/20261122T000000Z/stage-result.json",
                   {"stage": "hadoop", "attempt": 6, "window": WINDOW})  # not a raw-run-NN dir
        p = os.path.join(self.root, "target", "experiments", "p15-x-bad", "raw-run-01", "stage-result.json")
        os.makedirs(os.path.dirname(p))
        with open(p, "w") as f:
            f.write("{not json")
        claim(self.root, "snapshot-2026-11-20", 6, runHadoop=False)
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 6), [])
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 1), [])

    def test_a_claim_of_any_snapshot_counts_and_must_be_a_claim(self):
        claim(self.root, "snapshot-2026-11-20", 5)
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 5),
                         ["build/bounded-run-report/claims/course/snapshot-2026-11-20/attempt-5.json"])
        claim(self.root, "snapshot-2026-11-25", 7, kind="something-else")
        claim(self.root, "snapshot-2026-11-25", 8, attempt=9)
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 7), [])
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, 8), [])

    def test_the_own_output_dir_is_excluded(self):
        p = stage_result(self.root, "p15-b1-hadoop-50k", B_ATTEMPT, run=B_OUT[B[0]].rsplit("/", 1)[1])
        self.assertEqual(len(stage_run.hadoop_attempt_uses(self.root, B_ATTEMPT)), 1)
        self.assertEqual(stage_run.hadoop_attempt_uses(self.root, B_ATTEMPT, exclude_dir=os.path.dirname(p)), [])

    def test_the_output_root_form_is_the_scripts(self):
        self.assertEqual(stage_run.HADOOP_OUTPUT_ROOT_FORM % 6, "bounded-run/course/out/attempt-6/")
        with open(os.path.join(helpers.REPO, "scripts", "run-bounded-pipeline.sh")) as f:
            src = f.read()
        self.assertIn('OUTPUT_ROOT="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}"', src)
        self.assertIn('printf \'%s\' "${REPO_ROOT}/build/bounded-run-report/claims/${ENVIRONMENT}/${SNAPSHOT}/attempt-${ATTEMPT}.json"',
                      src)
        self.assertIn('kind:"bounded-pipeline-attempt-claim"', src)


class AttemptPreflightStageTest(StageBase):
    """The hadoop stage through the fakes: a used attempt refuses before anything runs."""

    def b1(self, extra=()):
        m = load(B[0])
        self.sb.record(flag(m["command"], "--record"), B1_RECORD_TEXT)
        r = self.sb.run("experiments/pipeline/stage_run.py", m["command"][1:] + list(extra),
                        self.sb.stage_env(B[0], m["outputDir"]))
        return r, os.path.join(self.sb.root, m["outputDir"])

    def assert_refused_before_anything(self, r, d, attempt):
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["attempt"]), ("REFUSED", attempt))
        self.assertIn("bounded-run/course/out/attempt-%d/" % attempt, res["failure"])
        self.assertIn("use a new --attempt", res["failure"])
        self.assertEqual(self.scripts(), [])
        self.assertEqual(self.sb.aws_calls(), [])
        self.assertEqual(res["terraformOutputs"], {})  # refused before the Terraform outputs are read

    def test_b1_at_attempt_1_after_a1_is_refused_before_any_script(self):
        # the refused live run: A1 had used attempt 1 (any snapshot); now caught locally, not by S3
        deploy_p15_wo_39(self.sb)
        r, _ = self.stage(0)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        n = len(self.scripts())
        self.assertEqual(n, 1)
        os.remove(self.sb.env["SC_FAKE_SCRIPT_LOG"])
        os.remove(self.sb.env["SC_FAKE_AWS_LOG"])  # A1's collector calls
        r, d = self.b1(["--attempt", "1"])
        self.assert_refused_before_anything(r, d, 1)
        self.assertIn("p15-a1-hadoop-10k/raw-run-01/stage-result.json", helpers.load_json(
            os.path.join(d, "stage-result.json"))["failure"])

    def test_b1_at_bs_attempt_after_a1_runs(self):
        deploy_p15_wo_39(self.sb)
        r, _ = self.stage(0)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        r, d = self.b1()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        ex = [s for s in self.scripts() if s["script"] == "run-bounded-pipeline.sh" and "--execute" in s["argv"]]
        self.assertEqual([flag(s["argv"], "--attempt") for s in ex], ["1", str(B_ATTEMPT)])
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["attempt"], B_ATTEMPT)
        self.assertTrue(d.endswith(os.path.join("p15-b1-hadoop-50k", "raw-run-04")))

    def test_b1_is_refused_when_another_stage_or_a_claim_used_bs_attempt(self):
        deploy_p15_wo_39(self.sb)
        stage_result(self.sb.root, "p15-x-hadoop", B_ATTEMPT)
        r, d = self.b1()
        self.assert_refused_before_anything(r, d, B_ATTEMPT)
        shutil.rmtree(os.path.join(self.sb.root, "target"))
        claim(self.sb.root, "snapshot-2026-11-20", B_ATTEMPT)
        r, d = self.b1()
        self.assert_refused_before_anything(r, d, B_ATTEMPT)
        self.assertIn("claims/course/snapshot-2026-11-20/attempt-%d.json" % B_ATTEMPT,
                      helpers.load_json(os.path.join(d, "stage-result.json"))["failure"])

    def test_a_later_stage_of_the_same_attempt_is_not_refused(self):
        # er and spark stages reuse their chain's attempt (the Spark step reads out/attempt-<n>/)
        self.chain(3)
        res = [helpers.load_json(os.path.join(self.sb.root, "target", "experiments", i, "raw-run-01", "stage-result.json"))
               for i in IDS[:3]]
        self.assertEqual([x["status"] for x in res], ["SUCCEEDED"] * 3)
        self.assertEqual({x["attempt"] for x in res}, {1})

    def next_record(self, mid):
        env = dict(self.sb.env)
        env["SC_EXPERIMENT_PREVIOUS_ROOT"] = self.sb.root
        return subprocess.run([sys.executable, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "next_record.py"),
                               "--manifest", "experiments/%s/manifest.json" % mid], env=env, capture_output=True, text=True)

    def test_next_record_refuses_a_used_attempt_before_printing_a_record(self):
        r = self.next_record(B[0])
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("# attempt %d: no local hadoop stage result or attempt claim uses bounded-run/course/out/attempt-%d/"
                      % (B_ATTEMPT, B_ATTEMPT), r.stdout)
        self.assertIn("\nhadoop-max-candidates-per-member: 5\n", r.stdout)
        claim(self.sb.root, "snapshot-2026-11-20", B_ATTEMPT)
        r = self.next_record(B[0])
        self.assertNotEqual(r.returncode, 0)
        self.assertEqual(r.stdout, "")
        self.assertIn("bounded-run/course/out/attempt-%d/" % B_ATTEMPT, r.stderr)
        self.assertIn("use a new --attempt", r.stderr)


class BAttemptManifestsTest(unittest.TestCase):
    def test_b1_to_b4_share_bs_attempt_and_are_chained_through_b1s_output_dir(self):
        self.assertEqual(B_ATTEMPT, 8)  # P15-WO-44 (was 7, P15-WO-40c; 6, P15-WO-40b)
        prev = None
        for mid in B:
            m = load(mid)
            self.assertEqual(flag(m["command"], "--attempt"), str(B_ATTEMPT), mid)
            self.assertEqual(m["resourceLimits"]["attempt"], B_ATTEMPT, mid)
            self.assertEqual((m["outputDir"], m["metricLocations"][0]), (B_OUT[mid], B_OUT[mid]), mid)
            self.assertEqual(flag(m["command"], "--previous"), prev, mid)
            prev = m["outputDir"]
        self.assertEqual(flag(load(B[1])["command"], "--previous"), "target/experiments/p15-b1-hadoop-50k/raw-run-04")

    def test_no_a_hadoop_manifest_uses_bs_attempt(self):
        a_attempts = set()
        root = helpers.SCRIPTS_EXPERIMENTS
        for name in sorted(os.listdir(root)):
            p = os.path.join(root, name, "manifest.json")
            if not (name.startswith("p15-a") and os.path.isfile(p)):
                continue
            cmd = helpers.load_json(p)["command"]
            if flag(cmd, "--stage") == "hadoop":
                a_attempts.add(int(flag(cmd, "--attempt")))
        self.assertEqual(a_attempts, {1, 2, 3, 4, 5})
        self.assertNotIn(B_ATTEMPT, a_attempts)

    def test_b1_states_why_it_moved_and_b_snapshot_is_unchanged(self):
        reason = load(B[0])["resourceLimits"]["retryReason"]
        for part in ("P15-WO-40b", "updated in place (not a retry manifest)", "raw-run-01", "20261122T052541Z",
                     "kept and labelled FAILED", "before any AWS write", "out/attempt-1/ is not empty",
                     "keyed by the attempt only", "run-bounded-pipeline.sh:490", "attempts 1-5", "--attempt 6",
                     "raw-run-02", "not a RETRY_FREE_FLAG"):
            self.assertIn(part, reason, part)
        # P15-WO-44: B2 states its own attempt-7 refusal (test_wo44_attempt8); B3 and B4 never ran
        for mid in B[2:]:
            self.assertNotIn("retryReason", load(mid)["resourceLimits"], mid)
        for mid in B:
            self.assertEqual(flag(load(mid)["command"], "--snapshot"), SB, mid)


if __name__ == "__main__":
    unittest.main()
