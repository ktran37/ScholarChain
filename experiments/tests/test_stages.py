"""Experiments A and B as four stage runs (P15-WO-07a decision 3), offline against the fakes: each
stage is its own run-experiment run, reads its run IDs only from the previous stage's recorded
output, and refuses when the stages would not be one experiment."""

import hashlib
import json
import os
import stat
import subprocess
import sys
import unittest

import helpers
from helpers import Sandbox, FIXTURES

READ_OPS = ("describe-", "list-", "get-", "filter-", "head-object")
S = "snapshot-2026-11-20"
HR, ER, SR = "run-" + "a" * 32, "run-" + "b" * 32, "run-" + "c" * 32
IDS = ("p15-a1-hadoop-10k", "p15-a2-er-10k", "p15-a3-spark-10k", "p15-a4-loader-10k")
STORAGE_LOAD_MANIFEST = os.path.join(helpers.REPO, "modules/storage/src/test/resources/fixtures/p7-wo-02b/"
                                     "run-9e35908d2405e70f02d7e11b7fb56137/_load-manifest.json")
ER_ARGS = ["--snapshot", S, "--run-id", HR, "--max-pairs", "100", "--max-seconds", "1680"]
LD_ARGS = ["--snapshot", S, "--run-id", SR, "--max-vectors", "1000", "--vector-cap", "1000", "--max-seconds", "1680"]


def cmd_sha(family, args):
    return hashlib.sha256(json.dumps([family] + args, separators=(",", ":")).encode()).hexdigest()


def batch_record(family, args):
    return ("approval: batch-task\nenvironment: course\ntask-definition: scholarchain-course-%s:4\ncommand-sha256: %s\n"
            "attempt: 1\nmax-minutes: 30\nestimated-cost-usd: 0.1\nmax-cost-usd: 1\n" % (family, cmd_sha(family, args)))


def manifest_args(mid):
    return helpers.load_json(os.path.join(helpers.EXPERIMENTS, mid, "manifest.json"))["command"][1:]


def record_of(mid):
    a = manifest_args(mid)
    return a[a.index("--record") + 1]


class StageBase(unittest.TestCase):
    def setUp(self):
        sb = self.sb = Sandbox("p15-a1-hadoop-10k", max_queries=1, wall=5400, cost=1.6)
        sb.env["SC_FAKE_RUN_MANIFEST"] = os.path.join(FIXTURES, "run-manifest-local-20261120.json")
        sb.record(record_of(IDS[0]), "approval: bounded-pipeline-run\n")
        sb.record(record_of(IDS[2]), "approval: bounded-pipeline-run\n")
        sb.record(record_of(IDS[1]), batch_record("entity-resolution", ER_ARGS))
        sb.record(record_of(IDS[3]), batch_record("loader", LD_ARGS))
        sb.aws("s3api.list-objects-v2.json", {"CommonPrefixes": [{"Prefix": "graph/spark/%s/%s/" % (S, SR)}]})
        sb.head("curated/entity-resolution/%s/%s/manifest.json" % (S, ER), 10)
        sb.head("graph/spark/%s/%s/_SUCCESS" % (S, SR), 0)
        sb.obj("graph/spark/%s/%s/_run-manifest.json" % (S, SR), json.dumps(
            {"runId": SR, "inputs": [{"name": "hadoop", "runId": HR}, {"name": "resolution", "runId": ER}]}).encode())
        # staged inputs and their S3 SHA-256 checksums (P15-WO-16a run-summary inputs.checksumsSha256)
        self.hadoop_inputs = {"bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar": "H" * 43 + "=",
                              "bounded-run/course/inputs/dblp/dblp-2026-11-01-head-496732.xml": "D" * 43 + "="}
        # P15-WO-25: the Spark run also records the staged Spark-runtime objects (P15-WO-24 prefix)
        self.spark_inputs = {"bounded-run/course/inputs/jars/scholarchain-spark-assembly.jar": "S" * 43 + "=",
                             "bounded-run/course/inputs/spark-runtime/spark-3.5.9-bin-hadoop3-scala2.13.tgz": "R" * 43 + "="}
        sb.env["SC_FAKE_CHECKSUMS_HADOOP"] = json.dumps(self.hadoop_inputs)
        sb.env["SC_FAKE_CHECKSUMS_SPARK"] = json.dumps(self.spark_inputs)
        for k, v in list(self.hadoop_inputs.items()) + list(self.spark_inputs.items()):
            sb.aws(os.path.join("head", k.replace("/", "__") + ".json"), {"ContentLength": 1, "ChecksumSHA256": v})
        export = "curated/hadoop/%s/%s/phase4-jsonl/" % (S, HR)
        sb.head(export + "export-manifest.json", 1837)
        for name, n in (("selected-works.jsonl", 223585), ("match-candidates.jsonl", 133537),
                        ("pair-candidates.jsonl", 325798)):
            sb.head(export + name, n)
        sb.obj(export + "export-manifest.json", b"{}")
        sb.obj("graph/spark/%s/%s/_load-manifest.json" % (S, SR), helpers.read_bytes(STORAGE_LOAD_MANIFEST))
        sb.aws("emr.list-steps.1.json", {"Steps": [{"Id": "s-H1", "Name": "scholarchain-pipeline-driver",
                                                    "Status": {"State": "COMPLETED"}}]})
        sb.aws("emr.list-steps.2.json", {"Steps": [{"Id": "s-S1", "Name": "scholarchain-spark-analytics",
                                                    "Status": {"State": "COMPLETED"}}]})
        sb.gz("logs/emr/j-FAKEHADOOPCLUSTER/steps/s-H1/stdout.gz", "-XX:MaxHeapSize=3221225472\njsonl export: s3://x/\n")
        sb.gz("logs/emr/j-FAKEHADOOPCLUSTER/steps/s-H1/stderr.gz", "TEMPORARY FILES REMAIN: /tmp/jsonl-spill-9\n")
        sb.gz("logs/emr/j-FAKESPARKCLUSTER/steps/s-S1/stdout.gz", "spark done\n")
        sb.gz("logs/emr/j-FAKESPARKCLUSTER/steps/s-S1/stderr.gz", "INFO ok\n")
        sb.aws("emr.describe-cluster.json", {"Cluster": {"Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:00:00Z"}}}})
        sb.aws("emr.list-instance-groups.json", {"InstanceGroups": []})
        sb.aws("emr.list-instances.json", {"Instances": [
            {"Ec2InstanceId": "i-1", "InstanceGroupId": "ig-p", "Market": "ON_DEMAND",
             "Status": {"Timeline": {"CreationDateTime": "2026-11-22T10:00:00Z", "ReadyDateTime": "2026-11-22T10:05:00Z",
                                     "EndDateTime": "2026-11-22T10:30:00Z"}}}]})
        sb.aws("stepfunctions.get-execution-history.json", {"events": [
            {"type": "TaskStateEntered", "stateEnteredEventDetails": {"name": "CreateClusterFixed"}}]})
        sb.aws("cloudwatch.get-metric-data.json", {"MetricDataResults": []})
        er_ev = {"event": "batch_run", "family": "entity-resolution", "outcome": "COMPLETED", "exitCode": 0,
                 "provenance": {"runId": HR, "erRunId": ER}, "counters": {"decisions": 80, "RESEARCHER_IDENTITY.input": 70}}
        ld_ev = {"event": "batch_run", "family": "loader", "outcome": "COMPLETED", "exitCode": 0,
                 "counters": {"portVectorsPut": 368, "vectorsWithheldByCap": 0, "vectorCap": 1000}}
        sb.aws("logs.filter-log-events.1.json", {"events": [{"timestamp": 1, "message": json.dumps(er_ev)}]})
        sb.aws("logs.filter-log-events.2.json", {"events": [{"timestamp": 2, "message": json.dumps(ld_ev)}]})

    def tearDown(self):
        self.sb.close()

    def stage(self, i, **extra):
        mid = IDS[i]
        r = self.sb.run("experiments/pipeline/stage_run.py", manifest_args(mid), self.sb.stage_env(mid, **extra))
        return r, os.path.join(self.sb.root, "target", "experiments", mid, "raw-run-01")

    def chain(self, upto):
        dirs = []
        for i in range(upto):
            r, d = self.stage(i)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.sb.run_record(IDS[i])
            dirs.append(d)
        return dirs

    def scripts(self):
        p = self.sb.env["SC_FAKE_SCRIPT_LOG"]
        return helpers.read_jsonl(p) if os.path.exists(p) else []



class StageTest(StageBase):
    def test_four_stages_form_one_experiment(self):
        dirs = self.chain(4)
        h = helpers.load_json(os.path.join(dirs[0], "collected-summary.json"))
        checks = h["hadoopCluster"]["steps"][0]["checks"]
        self.assertEqual(checks["temporaryFilesRemain"], {"found": True, "lines": [1]})
        self.assertEqual(checks["stdout"]["maxHeapSizeBytes"], 3221225472)
        self.assertEqual(h["hadoop"]["frameworkTotals"], "not recorded")
        self.assertTrue(h["exportManifestPresent"])
        er = helpers.load_json(os.path.join(dirs[1], "collected-summary.json"))["er"]
        self.assertEqual((er["inputBytes"]["match-candidates.jsonl"], er["decisions"]), (133537, 80))
        sp = helpers.load_json(os.path.join(dirs[2], "collected-summary.json"))
        self.assertEqual(sp["spark"]["coauthoredWithEdges"], 360)
        self.assertEqual(sp["sparkCluster"]["steps"][0]["checks"]["temporaryFilesRemain"]["found"], False)
        ld = helpers.load_json(os.path.join(dirs[3], "collected-summary.json"))["loader"]
        self.assertEqual((ld["vectorsWithheldByCap"], ld["vectorCap"], ld["capMatchesRequest"]), (0, 1000, True))
        res = helpers.load_json(os.path.join(dirs[3], "stage-result.json"))
        self.assertEqual(res["effectiveVectorCap"], 1000)
        merged = dict(self.hadoop_inputs)
        merged.update(self.spark_inputs)
        self.assertEqual(res["inputChecksums"], merged)
        self.assertEqual(res["ids"]["hadoopRunId"], HR)
        self.assertEqual(res["ids"]["erRunId"], ER)
        self.assertEqual(res["ids"]["sparkRunId"], SR)
        for d in dirs:
            self.assertEqual(helpers.load_json(os.path.join(d, "counters.json"))["totalQueries"], 0)
            self.assertTrue(os.path.isfile(os.path.join(d, "SHA256SUMS")))
        for call in self.sb.aws_calls():
            self.assertTrue(call["operation"].startswith(READ_OPS), call)
        ex = [s for s in self.scripts() if "--execute" in s["argv"]]
        self.assertEqual([s["script"] for s in ex], ["run-bounded-pipeline.sh", "run-batch-task.sh",
                                                     "run-bounded-pipeline.sh", "run-batch-task.sh"])
        out = os.path.join(self.sb.root, "combined")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")]
                           + sum([["--stage-dir", d] for d in dirs], []) + ["--out", out], capture_output=True, text=True)
        self.assertEqual(r.returncode, 1)  # offline test runs are flagged, not experiment evidence
        flagged = helpers.load_json(os.path.join(out, "experiment-summary.json"))
        self.assertEqual(len(flagged["offlineTestRuns"]), 4)
        out = os.path.join(self.sb.root, "combined-allowed")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")]
                           + sum([["--stage-dir", d] for d in dirs], []) + ["--out", out, "--allow-offline-test-run"],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        c = helpers.load_json(os.path.join(out, "experiment-summary.json"))
        self.assertEqual(c["chainProblems"], [])
        self.assertEqual(set(c["stageStatus"].values()), {"SUCCEEDED"})
        self.assertGreater(c["costEstimateUsd"], 0)

    def test_combine_reports_a_broken_chain(self):
        dirs = self.chain(4)
        out = os.path.join(self.sb.root, "combined-bad")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py")]
                           + sum([["--stage-dir", d] for d in (dirs[0], dirs[2], dirs[1], dirs[3])], []) + ["--out", out,
                                                                                                             "--allow-offline-test-run"],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 1)
        problems = helpers.load_json(os.path.join(out, "experiment-summary.json"))["chainProblems"]
        self.assertTrue(any("previous stage" in p for p in problems), problems)

    def test_er_refuses_when_previous_raw_file_changed(self):
        dirs = self.chain(1)
        p = os.path.join(dirs[0], "stage-result.json")
        os.chmod(p, stat.S_IWUSR | stat.S_IRUSR)
        with open(p, "a") as f:
            f.write(" ")
        n = len(self.scripts())
        r, d = self.stage(1)
        self.assertEqual(r.returncode, 3)
        self.assertIn("changed or missing", r.stdout + r.stderr)
        self.assertEqual(len(self.scripts()), n)

    def test_er_refuses_when_code_changed_since_previous_stage(self):
        self.chain(1)
        n = len(self.scripts())
        r, d = self.stage(1, SC_FAKE_GIT_CHANGED="1")
        self.assertEqual(r.returncode, 3)
        self.assertIn("would not be one experiment", r.stdout + r.stderr)
        self.assertEqual(len(self.scripts()), n)
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["status"], "REFUSED")

    def test_er_refuses_without_a_succeeded_run_record(self):
        r, _ = self.stage(0)
        self.assertEqual(r.returncode, 0)
        self.sb.run_record(IDS[0], status="FAILED")
        r, _ = self.stage(1)
        self.assertEqual(r.returncode, 3)
        self.assertIn("not SUCCEEDED", r.stdout + r.stderr)

    def test_er_refuses_a_record_with_another_command(self):
        self.chain(1)
        self.sb.record(record_of(IDS[1]), batch_record("entity-resolution", ER_ARGS + ["x"]), tracked=False)
        r, d = self.stage(1)
        self.assertEqual(r.returncode, 3)
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["status"], "RECORD_MISMATCH")
        self.assertFalse([s for s in self.scripts() if s["script"] == "run-batch-task.sh" and "--execute" in s["argv"]])

    def test_terraform_output_change_between_stages_is_refused(self):
        self.chain(1)
        tf = helpers.load_json(self.sb.tf_file)
        tf["emr_bounds"]["hadoop_client_heap_mb"] = 4096
        with open(self.sb.tf_file, "w") as f:
            json.dump(tf, f)
        r, _ = self.stage(1)
        self.assertEqual(r.returncode, 3)
        self.assertIn("Terraform output emr_bounds differs", r.stdout + r.stderr)

    def test_untracked_record_refuses_before_any_script(self):
        os.remove(os.path.join(self.sb.records, ".fake-tracked"))
        r, d = self.stage(0)
        self.assertEqual(r.returncode, 3)
        self.assertEqual(self.scripts(), [])
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["status"], "REFUSED")

    def test_failed_hadoop_stage_is_kept_and_blocks_the_next_stage(self):
        r, d = self.stage(0, SC_FAKE_PIPELINE_FAIL="hadoop")
        self.assertEqual(r.returncode, 3)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual((res["status"], res["label"]), ("FAILED", "FAILED STAGE (kept, not discarded)"))
        self.assertTrue(os.path.isfile(os.path.join(d, "SHA256SUMS")))
        self.sb.run_record(IDS[0], status="FAILED")
        r, _ = self.stage(1)
        self.assertEqual(r.returncode, 3)

    def test_next_record_prints_the_lines_the_stage_checks(self):
        self.chain(1)
        env = dict(self.sb.env)
        env["SC_EXPERIMENT_PREVIOUS_ROOT"] = self.sb.root
        r = subprocess.run([sys.executable, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "next_record.py"), "--manifest",
                            "experiments/%s/manifest.json" % IDS[1]], env=env, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("command-sha256: %s" % cmd_sha("entity-resolution", ER_ARGS), r.stdout)
        self.assertIn("experiment-id: %s" % IDS[1], r.stdout)
        want = hashlib.sha256(helpers.read_bytes(os.path.join(helpers.EXPERIMENTS, IDS[1], "manifest.json"))).hexdigest()
        self.assertIn("manifest-sha256: %s" % want, r.stdout)
        self.assertFalse([s for s in self.scripts() if "--execute" in s["argv"] and s["script"] == "run-batch-task.sh"])


class ChainTest(StageBase):
    """Second runs under one snapshot, input drift, crashes and the vector ledger."""

    def test_second_er_and_spark_runs_under_one_snapshot_pick_this_chain(self):
        sb, other_h, other_er, other_sr = self.sb, "run-" + "d" * 32, "run-" + "e" * 32, "run-" + "f" * 32
        er_old = {"event": "batch_run", "family": "entity-resolution", "outcome": "COMPLETED", "exitCode": 0,
                  "provenance": {"runId": other_h, "erRunId": other_er}, "counters": {}}
        er_ev = {"event": "batch_run", "family": "entity-resolution", "outcome": "COMPLETED", "exitCode": 0,
                 "provenance": {"runId": HR, "erRunId": ER}, "counters": {"decisions": 80}}
        sb.aws("logs.filter-log-events.1.json", {"events": [{"timestamp": 1, "message": json.dumps(er_old)},
                                                            {"timestamp": 2, "message": json.dumps(er_ev)}]})
        sb.aws("s3api.list-objects-v2.json", {"CommonPrefixes": [{"Prefix": "graph/spark/%s/%s/" % (S, other_sr)},
                                                                 {"Prefix": "graph/spark/%s/%s/" % (S, SR)}]})
        sb.head("graph/spark/%s/%s/_SUCCESS" % (S, other_sr), 0)
        sb.obj("graph/spark/%s/%s/_run-manifest.json" % (S, other_sr), json.dumps(
            {"runId": other_sr, "inputs": [{"runId": other_h}, {"runId": other_er}]}).encode())
        dirs = self.chain(3)
        res = helpers.load_json(os.path.join(dirs[2], "stage-result.json"))
        self.assertEqual((res["ids"]["erRunId"], res["ids"]["sparkRunId"]), (ER, SR))

    def test_er_without_its_own_summary_is_failed_not_guessed(self):
        self.sb.aws("logs.filter-log-events.1.json", {"events": []})
        self.chain(1)
        r, d = self.stage(1)
        self.assertEqual(r.returncode, 3)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "FAILED")
        self.assertIn("no ER batch_run summary", res["failure"])

    def test_staged_input_changed_between_stages_is_refused(self):
        self.chain(2)
        k = "bounded-run/course/inputs/jars/scholarchain-hadoop-assembly.jar"
        self.sb.aws(os.path.join("head", k.replace("/", "__") + ".json"), {"ContentLength": 1, "ChecksumSHA256": "X" * 43 + "="})
        n = len(self.scripts())
        r, d = self.stage(2)
        self.assertEqual(r.returncode, 3)
        self.assertIn("staged input(s) changed", r.stdout + r.stderr)
        self.assertEqual(len(self.scripts()), n)

    def test_missing_checksums_are_not_recorded_offline(self):
        del self.sb.env["SC_FAKE_CHECKSUMS_HADOOP"]
        self.chain(1)
        r, d = self.stage(1)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["inputChecksumCheck"], "not recorded")

    def test_a_crash_after_the_script_ran_is_failed_and_sealed(self):
        r, d = self.stage(0, SC_FAKE_BAD_SUMMARY="hadoop")
        self.assertEqual(r.returncode, 4)
        res = helpers.load_json(os.path.join(d, "stage-result.json"))
        self.assertEqual(res["status"], "FAILED")
        self.assertIn("JSONDecodeError", res["failure"])
        self.assertTrue(os.path.isfile(os.path.join(d, "SHA256SUMS")))

    def seed_c_run(self, written):
        d = self.sb.stage_dir("p15-c-embedding-backlog")
        with open(os.path.join(d, "run-context.json"), "w") as f:
            json.dump({"experimentId": "p15-c-embedding-backlog", "startedAt": "2026-11-22T11:00:00.000Z"}, f)
        with open(os.path.join(d, "summary.json"), "w") as f:
            json.dump({"schema": "experiment-c-summary-v1", "workerTotals": {"written": written}, "messagesAcceptedBySqs": 300}, f)

    def test_loader_cap_comes_from_the_remaining_vector_budget(self):
        self.seed_c_run(9500)
        dirs = self.chain(3)
        env = dict(self.sb.env)
        env["SC_EXPERIMENT_PREVIOUS_ROOT"] = self.sb.root
        r = subprocess.run([sys.executable, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "next_record.py"),
                            "--manifest", "experiments/%s/manifest.json" % IDS[3]], env=env, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("this loader's --vector-cap: 500", r.stdout)
        self.assertIn(cmd_sha("loader", ["--snapshot", S, "--run-id", SR, "--max-vectors", "1000", "--vector-cap", "500",
                                         "--max-seconds", "1680"]), r.stdout)
        r, d = self.stage(3)  # the record still quotes 1000: refused before the task
        self.assertEqual(r.returncode, 3)
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["status"], "RECORD_MISMATCH")

    def test_a_rerun_of_the_same_spark_run_reuses_its_pinned_cap(self):
        dirs = self.chain(4)  # A4 ran with --vector-cap 1000 for Spark run SR
        # a later C run: 9,000 vectors; the ledger now has 1,000 (SR) + 9,000 = 10,000
        self.seed_c_run(9000)
        env = dict(self.sb.env)
        r = subprocess.run([sys.executable, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "next_record.py"),
                            "--manifest", "experiments/%s/manifest.json" % IDS[3]], env=env, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("this loader's --vector-cap: 1000 (manifest cap 1000, pinned by an earlier pass)", r.stdout)
        import sc_vectors
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)  # SR counted once
        # a second recorded pass of the same Spark run is the same total, not another 1,000
        d = self.sb.stage_dir("p15-a4-loader-10k-rerun")
        with open(os.path.join(d, "stage-result.json"), "w") as f:
            json.dump({"stage": "loader", "status": "FAILED", "window": {"start": "x", "end": "y"},
                       "effectiveVectorCap": 1000, "ids": {"sparkRunId": SR}}, f)
        self.assertEqual(sc_vectors.ledger(self.sb.root)["used"], 10000)

    def test_no_vector_budget_left_refuses_the_loader(self):
        self.seed_c_run(9990)
        self.chain(3)
        r, d = self.stage(3)
        self.assertEqual(r.returncode, 3)
        self.assertIn("vector cap", r.stdout + r.stderr)


class LoaderSummaryTest(unittest.TestCase):
    def test_capped_load_counters(self):
        import sc_summarize as S
        s = S.loader_summary({"outcome": "COMPLETED", "counters": {"portVectorsPut": 8600, "vectorsWithheldByCap": 4200,
                                                                   "vectorCap": 8600}}, 8600)
        self.assertEqual((s["vectorsWithheldByCap"], s["vectorCap"], s["capMatchesRequest"]), (4200, 8600, True))
        s = S.loader_summary({"outcome": "COMPLETED", "counters": {"portVectorsPut": 368, "vectorsWithheldByCap": 0}}, 8600)
        self.assertEqual(s["vectorCap"], "absent (the load ran without a cap)")  # never 0 for "no cap"
        self.assertEqual(S.loader_summary({"counters": {"portVectorsPut": 1}}, 1000)["vectorsWithheldByCap"], "not recorded")
        self.assertEqual(S.loader_summary(None, 1000)["vectorCap"], "not recorded")

    def test_an_already_loaded_pass_never_reports_zero_withheld(self):
        import sc_summarize as S
        later = {"outcome": "COMPLETED", "counters": {"portVectorsPut": 0, "vectorsWithheldByCap": 0, "vectorCap": 8600,
                                                      "entriesALREADY_LOADED": 1}}
        writer = {"pass": 1, "dir": "target/experiments/p15-b4-loader-50k/raw-run-01", "vectorsWithheldByCap": 4200,
                  "vectorCap": 8600}
        s = S.loader_summary(later, 8600, writer)
        self.assertEqual(s["vectorsWithheldByCap"], "not recorded in this pass (see pass 1 (%s))" % writer["dir"])
        self.assertEqual(s["withheldFromWritingPass"]["vectorsWithheldByCap"], 4200)
        self.assertEqual(s["counters"]["vectorsWithheldByCap"], 0)  # the raw counter stays as emitted
        self.assertIn("no recorded pass", S.loader_summary(later, 8600)["vectorsWithheldByCap"])


if __name__ == "__main__":
    unittest.main()
