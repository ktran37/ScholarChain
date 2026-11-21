"""Final-review repairs (P15-WO-07c): the retry-manifest rule (F1), the withheld count of an
ALREADY_LOADED resume (F2) and the vector-ledger under-counts (F3). Offline, against the fakes."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
from test_stages import IDS, LD_ARGS, S, SR, StageBase, batch_record, manifest_args

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
import stage_run  # noqa: E402
import sc_vectors  # noqa: E402
import sc_experiment as E  # noqa: E402

A3, A4 = IDS[2], IDS[3]


def original(mid):
    return helpers.load_json(os.path.join(helpers.EXPERIMENTS, mid, "manifest.json"))


def canonical_ids():
    """The committed CANONICAL p15-* manifest IDs (retry manifests excluded): the sandbox originals
    these tests build their own retries against. Committed retry manifests (for example A's
    attempt-2 restart, P15-WO-22) would collide with the retries a test creates."""
    out = []
    for mid in sorted(os.listdir(helpers.EXPERIMENTS)):
        if mid.startswith("p15-") and not stage_run.RETRY_SUFFIX_RE.search(mid) \
                and os.path.isfile(os.path.join(helpers.EXPERIMENTS, mid, "manifest.json")):
            out.append(mid)
    return out


def retry_of(mid, suffix="r2", **changes):
    """A retry manifest of stage mid: new id and outputDir, and the given flag changes."""
    m = json.loads(json.dumps(original(mid)))
    m["id"] = "%s-%s" % (mid, suffix)
    m["outputDir"] = "target/experiments/%s/raw-run-01" % m["id"]
    m["metricLocations"] = [m["outputDir"]] + m["metricLocations"][1:]
    c = m["command"]
    for flag, value in changes.items():
        flag = "--" + flag.replace("_", "-")
        if flag in c:
            c[c.index(flag) + 1] = value
        else:
            c += [flag, value]
    return m


class RetryRuleTest(unittest.TestCase):
    """retry_rule_problems over a temporary root holding the committed original manifests."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-retry-")
        for mid in canonical_ids():
            src = os.path.join(helpers.EXPERIMENTS, mid, "manifest.json")
            os.makedirs(os.path.join(self.root, "experiments", mid))
            shutil.copyfile(src, os.path.join(self.root, "experiments", mid, "manifest.json"))

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def add(self, m):
        rel = "experiments/%s/manifest.json" % m["id"]
        os.makedirs(os.path.join(self.root, os.path.dirname(rel)))
        with open(os.path.join(self.root, rel), "w") as f:
            json.dump(m, f)
        return ("A", rel)

    def test_added_a3_and_a4_retries_are_accepted(self):
        a3 = retry_of(A3, spark_attempt="2", record="docs/agent-runs/phase-15/human-gate-pipeline-p15-a-spark-r2.md")
        a4 = retry_of(A4, previous="target/experiments/%s-r2/raw-run-01" % A3, previous_id="%s-r2" % A3,
                      record="docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r2.md")
        self.assertEqual(stage_run.retry_rule_problems([self.add(a3), self.add(a4)], "a", self.root), [])

    def test_a_retry_that_changes_anything_else_is_refused(self):
        bad = retry_of(A3, spark_attempt="2", hadoop_format="jsonl")
        p = stage_run.retry_rule_problems([self.add(bad)], "a", self.root)
        self.assertTrue(p and "differs" in p[0], p)
        cost = retry_of(A4, suffix="r3")
        cost["costBoundUsd"] = 0.99
        self.assertTrue(stage_run.retry_rule_problems([self.add(cost)], "a", self.root))
        same_out = retry_of(A4, suffix="r4")
        same_out["outputDir"] = original(A4)["outputDir"]
        self.assertTrue(stage_run.retry_rule_problems([self.add(same_out)], "a", self.root))

    def test_a_retry_outputdir_outside_the_ledger_form_is_refused(self):
        odd = retry_of(A3, spark_attempt="2")
        odd["outputDir"] = "target/experiments/%s/run-01" % odd["id"]  # not raw-run-NN: the ledger would not see it
        p = stage_run.retry_rule_problems([self.add(odd)], "a", self.root)
        self.assertTrue(p and "raw-run-NN" in p[0], p)

    def test_a_second_retry_is_compared_with_the_canonical_manifest(self):
        r2 = retry_of(A3, spark_attempt="2")
        self.add(r2)  # committed earlier: unchanged since the previous stage
        r3 = retry_of(A3, suffix="r3", spark_attempt="3")
        self.assertEqual(stage_run.retry_rule_problems([self.add(r3)], "a", self.root), [])
        plain = retry_of(A3, suffix="x", spark_attempt="2")
        plain["id"] = "p15-a3-spark-10k-again"
        plain["outputDir"] = "target/experiments/%s/raw-run-01" % plain["id"]
        p = stage_run.retry_rule_problems([self.add(plain)], "a", self.root)
        self.assertTrue(p and "-r<N>" in p[0], p)

    def test_other_changes_are_refused(self):
        for change in (("M", "experiments/%s/manifest.json" % A3), ("M", "modules/storage/src/main/scala/X.scala"),
                       ("A", "experiments/lib/new_helper.py"), ("D", "experiments/%s/manifest.json" % A4)):
            self.assertTrue(stage_run.retry_rule_problems([change], "a", self.root), change)
        other = retry_of("p15-b3-spark-50k", spark_attempt="2")
        self.assertTrue(stage_run.retry_rule_problems([self.add(other)], "a", self.root))
        # a committed retry manifest that is MODIFIED between stages is refused, even if it would be a valid retry
        r2 = retry_of(A3, spark_attempt="2")
        _, rel = self.add(r2)
        self.assertTrue(stage_run.retry_rule_problems([("M", rel)], "a", self.root))


class RetryRunTest(StageBase):
    """A committed A4 retry runs after A1-A4 (the diff holds only that added manifest) and resumes
    the same Spark run: the vector step is ALREADY_LOADED, so its withheld count points at A4."""

    def test_a4_retry_resumes_and_reports_withheld_from_the_writing_pass(self):
        dirs = self.chain(4)
        sb = self.sb
        r4 = retry_of(A4, record="docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r2.md")
        os.makedirs(os.path.join(sb.root, "experiments"), exist_ok=True)
        for mid in canonical_ids():
            src = os.path.join(helpers.EXPERIMENTS, mid, "manifest.json")
            os.makedirs(os.path.join(sb.root, "experiments", mid), exist_ok=True)
            shutil.copyfile(src, os.path.join(sb.root, "experiments", mid, "manifest.json"))
        os.makedirs(os.path.join(sb.root, "experiments", r4["id"]))
        with open(os.path.join(sb.root, "experiments", r4["id"], "manifest.json"), "w") as f:
            json.dump(r4, f)
        sb.record(r4["command"][r4["command"].index("--record") + 1], batch_record("loader", LD_ARGS))
        later = {"event": "batch_run", "family": "loader", "outcome": "COMPLETED", "exitCode": 0,
                 "counters": {"portVectorsPut": 0, "vectorsWithheldByCap": 0, "vectorCap": 1000, "entriesALREADY_LOADED": 1}}
        sb.aws("logs.filter-log-events.3.json", {"events": [{"timestamp": 3, "message": json.dumps(later)}]})
        env = sb.stage_env(r4["id"], SC_FAKE_GIT_DIFF="A\texperiments/%s/manifest.json\n" % r4["id"])
        r = sb.run("experiments/pipeline/stage_run.py", r4["command"][1:], env)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        d = os.path.join(sb.root, "target", "experiments", r4["id"], "raw-run-01")
        ld = helpers.load_json(os.path.join(d, "collected-summary.json"))["loader"]
        self.assertTrue(ld["vectorsWithheldByCap"].startswith("not recorded in this pass (see pass"))
        self.assertEqual(ld["withheldFromWritingPass"]["vectorsWithheldByCap"], 0)
        self.assertEqual(ld["withheldFromWritingPass"]["dir"], os.path.relpath(dirs[3], sb.root))
        self.assertEqual(helpers.load_json(os.path.join(d, "stage-result.json"))["effectiveVectorCap"], 1000)
        sb.run_record(r4["id"])
        out = os.path.join(sb.root, "combined-r2")
        c = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline", "combine_stages.py"),
                            "--stage-dir", dirs[0], "--stage-dir", dirs[1], "--stage-dir", dirs[2], "--stage-dir", d,
                            "--out", out, "--allow-offline-test-run"], capture_output=True, text=True)
        self.assertEqual(c.returncode, 0, c.stdout + c.stderr)
        w = helpers.load_json(os.path.join(out, "experiment-summary.json"))["vectorsWithheldByCap"]
        self.assertEqual(w["value"], 0)
        self.assertIn("writing pass", w["from"])

    def test_a_retry_with_another_change_in_the_diff_is_refused(self):
        self.chain(4)
        r4 = retry_of(A4, record="docs/agent-runs/phase-15/human-gate-batch-p15-a-loader-r2.md")
        env = self.sb.stage_env(r4["id"], SC_FAKE_GIT_DIFF="A\texperiments/%s/manifest.json\nM\tmodules/x.scala\n" % r4["id"])
        os.makedirs(os.path.join(self.sb.root, "experiments", r4["id"]))
        with open(os.path.join(self.sb.root, "experiments", r4["id"], "manifest.json"), "w") as f:
            json.dump(r4, f)
        r = self.sb.run("experiments/pipeline/stage_run.py", r4["command"][1:], env)
        self.assertEqual(r.returncode, 3)
        self.assertIn("would not be one experiment", r.stdout + r.stderr)


class LedgerFixesTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sc-exp-ledger-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def run_dir(self, eid, files):
        d = os.path.join(self.root, "target", "experiments", eid, "raw-run-01")
        os.makedirs(d)
        for name, doc in files.items():
            with open(os.path.join(d, name), "w") as f:
                json.dump(doc, f)
        return d

    def test_c_and_f_count_max_of_written_and_accepted(self):
        self.run_dir("p15-c-embedding-backlog", {"run-context.json": {"experimentId": "c", "startedAt": "1"},
                                                 "summary.json": {"schema": "experiment-c-summary-v1",
                                                                  "workerTotals": {"written": 10}, "messagesAcceptedBySqs": 300}})
        self.run_dir("p15-f-failure-recovery", {"run-context.json": {"experimentId": "f", "startedAt": "2"},
                                                "summary.json": {"schema": "experiment-f-summary-v1",
                                                                 "observedWorkerTotals": {"written": 1}, "messagesSent": 5}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 303)

    def test_a_loader_dir_without_stage_result_counts_the_cap_it_ran_with(self):
        argv = ["experiments/pipeline/stage_run.py", "--experiment", "a", "--stage", "loader", "--vector-cap", "1000"]
        self.run_dir(A4, {"run-context.json": {"experimentId": A4, "startedAt": "3", "argv": argv},
                          "vector-ledger.json": {"effectiveVectorCap": 700, "sparkRunId": SR}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 700)
        self.run_dir(A4 + "-r2", {"run-context.json": {"experimentId": A4 + "-r2", "startedAt": "4", "argv": argv}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 1700)  # no ledger file: the argv cap

    def test_c_counts_messages_sent_and_runs_without_summary_count_their_upper_bound(self):
        self.run_dir("p15-c-embedding-backlog", {"run-context.json": {"experimentId": "c", "startedAt": "1"},
                                                 "summary.json": {"schema": "experiment-c-summary-v1", "workerTotals":
                                                                  {"written": 10}, "messagesSent": 300,
                                                                  "messagesAcceptedBySqs": 0}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 300)
        self.run_dir("p15-c-embedding-backlog-x", {"run-context.json": {
            "experimentId": "c2", "startedAt": "2", "argv": ["experiments/embedding/backlog.py", "--count", "250"]}})
        self.run_dir("p15-f-failure-recovery", {"run-context.json": {
            "experimentId": "f", "startedAt": "3", "argv": ["experiments/embedding/failure.py", "--chunks", "x"]}})
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 300 + 250 + 3)

    def c_killed_run(self, eid, rows, calls, count=300):
        d = self.run_dir(eid, {"run-context.json": {"experimentId": eid, "startedAt": "1",
                                                    "argv": ["experiments/embedding/backlog.py", "--count", str(count)]}})
        for name, lines in (("sent.jsonl", rows), ("aws-calls.jsonl", calls)):
            with open(os.path.join(d, name), "w") as f:
                f.write("".join(json.dumps(x) + "\n" for x in lines))
        return d

    def test_c_sends_the_cli_refused_before_any_request_count_zero(self):
        """P15-WO-27: C attempt 1 was killed without a summary after 30 sends that all exited 252
        (ParamValidation, file:///dev/stdin): ledger /1 counted --count (300), /2 counts 0."""
        pv = "aws: [ERROR]: An error occurred (ParamValidation): Error parsing parameter 'cli-input-json': Invalid JSON received."
        rows = [{"entries": ["e%04d" % (10 * b + i) for i in range(1, 11)], "exitCode": 252, "successful": 0} for b in range(30)]
        calls = [{"operation": "get-queue-attributes", "exitCode": 0, "stderrHead": ""}] + \
                [{"operation": "send-message-batch", "exitCode": 252, "stderrHead": pv} for _ in range(30)]
        self.c_killed_run("p15-c-embedding-backlog", rows, calls)
        led = sc_vectors.ledger(self.root)
        self.assertEqual(led["used"], 0)
        self.assertIn("minus 300 entries", led["runs"][0]["basis"])

    def test_c_sends_that_may_have_reached_sqs_still_count(self):
        pv = "An error occurred (ParamValidation): Invalid JSON received."
        rows = [{"entries": ["a%d" % i for i in range(10)], "exitCode": 252},     # refused by the CLI: 0
                {"entries": ["b%d" % i for i in range(10)], "exitCode": 0},       # sent: 10
                {"entries": ["c%d" % i for i in range(10)], "exitCode": 124},     # client timeout: 10
                {"entries": ["d%d" % i for i in range(10)], "exitCode": 252}]     # 252 without ParamValidation: 10
        calls = [{"operation": "send-message-batch", "exitCode": 252, "stderrHead": pv},
                 {"operation": "send-message-batch", "exitCode": 0, "stderrHead": ""},
                 {"operation": "send-message-batch", "exitCode": 124, "stderrHead": "client timeout"},
                 {"operation": "send-message-batch", "exitCode": 252, "stderrHead": "aws: error: argument --x"}]
        self.c_killed_run("p15-c-embedding-backlog", rows, calls, count=100)
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 100 - 10)  # 60 never journalled still count
        self.c_killed_run("p15-c-embedding-backlog-r9", rows, calls[:1], count=100)  # journals do not pair: no deduction
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 90 + 100)

    def test_a_run_record_outputdir_of_any_form_is_counted(self):
        d = os.path.join(self.root, "target", "experiments", A4 + "-r2", "run-01")
        os.makedirs(d)
        with open(os.path.join(d, "stage-result.json"), "w") as f:
            json.dump({"stage": "loader", "window": {"start": "x"}, "effectiveVectorCap": 900, "ids": {"sparkRunId": SR}}, f)
        rr = os.path.join(self.root, "target", "experiments", A4 + "-r2", "20261122T120000Z")
        os.makedirs(rr)
        with open(os.path.join(rr, "run-record.json"), "w") as f:
            json.dump({"experimentId": A4 + "-r2", "outputDir": "target/experiments/%s-r2/run-01" % A4}, f)
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 900)

    def test_a_null_withheld_counter_is_not_recorded(self):
        import sc_summarize as S
        s = S.loader_summary({"counters": {"portVectorsPut": 10, "vectorsWithheldByCap": None, "vectorCap": 1000}}, 1000)
        self.assertEqual(s["vectorsWithheldByCap"], "not recorded")

    def test_a_run_record_without_its_raw_dir_refuses(self):
        d = os.path.join(self.root, "target", "experiments", "p15-c-embedding-backlog", "20261122T110000Z")
        os.makedirs(d)
        with open(os.path.join(d, "run-record.json"), "w") as f:
            json.dump({"experimentId": "p15-c-embedding-backlog",
                       "outputDir": "target/experiments/p15-c-embedding-backlog/raw-run-01"}, f)
        with self.assertRaises(E.ExperimentError) as cm:
            sc_vectors.ledger(self.root)
        self.assertIn("sbt clean", str(cm.exception))
        os.makedirs(os.path.join(self.root, "docs", "agent-runs", "phase-15", "verification", "experiments",
                                 "p15-c-embedding-backlog"))
        self.assertEqual(sc_vectors.ledger(self.root)["used"], 0)  # the committed redacted copy is there


if __name__ == "__main__":
    unittest.main()
