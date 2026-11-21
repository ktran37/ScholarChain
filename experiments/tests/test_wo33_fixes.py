"""P15-WO-33 collector, redaction and parser fixes (owner: experiment-engineer). Offline; no AWS.

Fixtures (tests/fixtures/), provenance:
  c-r2-scaling-activities.json        byte copy of C-r2 raw-run-01/aws/scaling-activities.json
                                      (sha256 72760018...72db, equal to that run's SHA256SUMS; no
                                      account number in it);
  c-r2-worker-model-call-events.json  the first two of 34 events of C-r2 raw-run-01/aws/
                                      worker-model-calls.json (source sha256 7bac9db2...a8f46b),
                                      unchanged;
  embedding-batch-run-events.json     C-r2 recorded NO batch_run line, so these bodies are
                                      synthetic in the real format (see its _fixtureProvenance).
The execution-history excerpt below is shortened from A3-r4 raw-run-01/emr/spark/
execution-history.json (sha256 84264400...74e1), with the account replaced by the documentation
placeholder 111122223333. The ECS event in the redaction test has the shape of C-r2
raw-run-01/aws/ecs-events.json with synthetic values (account 123456789012)."""

import datetime
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
import sc_summarize as S
from sc_experiment import NOT_RECORDED

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "pipeline"))
sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "embedding"))
import collect_pipeline  # noqa: E402
import common  # noqa: E402

FIX = helpers.FIXTURES
REDACT = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "derive", "redact_raw.py")
C_R2_WINDOW = ("2026-11-21T20:20:09Z", "2026-11-21T20:42:54Z")  # C-r2 startedAt - 5 min, endedAt + 5 min


def fixture(name):
    return helpers.load_json(os.path.join(FIX, name))


def batch_events():
    return fixture("embedding-batch-run-events.json")["events"]


class WorkerRunsTest(unittest.TestCase):
    def test_real_format_batch_run_lines_are_read_from_counters_and_provenance(self):
        events = batch_events() + fixture("c-r2-worker-model-call-events.json")["events"] + [
            {"timestamp": 1, "message": "INFO unrelated line"}]
        w = S.worker_runs(events)
        self.assertEqual((w["runs"], w["runsCounted"], w["runsExcludedNoCounters"]), (3, 2, 1))
        self.assertEqual((w["totals"]["written"], w["totals"]["received"], w["totals"]["alreadyStored"]), (300, 300, 0))
        self.assertEqual(w["totals"]["embedRequests"], 34)
        self.assertEqual(w["stoppedBy"], ["EMPTY_QUEUE"])
        self.assertEqual(w["outcomes"], {"DEPENDENCY": 1, "OK": 2})
        ex = w["excludedRuns"][0]
        self.assertEqual((ex["outcome"], ex["exitCode"], ex["reason"]), ("DEPENDENCY", 4, "no counters (exit before the worker ran)"))
        self.assertIn("synthetic placeholder", ex["detail"])
        self.assertTrue(ex["logStreamName"].endswith("037991b6037d4af0b1f677cce8612726"))
        first = w["runDetails"][0]
        self.assertEqual((first["exitCode"], first["outcome"], first["detail"], first["stoppedBy"]), (0, "OK", None, "EMPTY_QUEUE"))
        self.assertEqual(first["counters"]["written"], 300)

    def test_an_excluded_run_does_not_turn_the_totals_into_not_recorded(self):
        w = S.worker_runs(list(reversed(batch_events())))
        self.assertEqual(w["totals"]["written"], 300)
        self.assertEqual(w["runsExcludedNoCounters"], 1)

    def test_a_counted_run_without_a_key_is_not_recorded_never_zero(self):
        ev = batch_events()
        doc = json.loads(ev[2]["message"])
        del doc["counters"]["alreadyStored"]
        ev[2] = dict(ev[2], message=json.dumps(doc))
        w = S.worker_runs(ev)
        self.assertEqual(w["totals"]["alreadyStored"], NOT_RECORDED)
        self.assertEqual(w["totals"]["written"], 300)

    def test_only_empty_counter_runs_give_not_recorded_totals(self):
        w = S.worker_runs([batch_events()[1]])
        self.assertEqual((w["runs"], w["runsCounted"], w["runsExcludedNoCounters"]), (1, 0, 1))
        self.assertEqual(w["totals"]["written"], NOT_RECORDED)
        self.assertEqual(S.worker_runs([])["totals"]["written"], NOT_RECORDED)

    def test_other_families_and_the_old_invented_line_are_not_worker_runs(self):
        er = {"event": "batch_run", "family": "entity-resolution", "outcome": "OK", "exitCode": 0, "counters": {"decisions": 1}}
        old = {"event": "embedding_worker_run", "written": 150}
        w = S.worker_runs([{"message": json.dumps(er)}, {"message": json.dumps(old)}])
        self.assertEqual(w["runs"], 0)

    def test_a_run_that_started_before_the_experiment_is_listed_apart(self):
        w = S.worker_runs(batch_events(), not_before="2026-11-21T20:30:00.000Z")
        self.assertEqual((w["runsCounted"], w["runsStartedBeforeExperiment"]), (1, 1))
        self.assertEqual(w["totals"]["written"], 0)
        self.assertIn("started before", w["excludedRuns"][0]["reason"])


class ScalingEventsTest(unittest.TestCase):
    def test_c_r2_activities_count_one_scale_out_and_one_scale_in(self):
        s = S.scaling_events(fixture("c-r2-scaling-activities.json"), baseline_desired=0, window=C_R2_WINDOW)
        self.assertEqual((s["scaleOut"], s["scaleIn"]), (1, 1))
        e = s["events"]
        self.assertEqual([(x["from"], x["to"], x["kind"], x["fromSource"]) for x in e],
                         [(0, 1, "scale-out", "baseline desired count"), (1, 0, "scale-in", "previous activity")])
        self.assertEqual(e[0]["startTimeUtc"], "2026-11-21T20:28:54.633000+00:00")
        self.assertEqual(s["excludedOutsideWindow"], 0)

    def test_the_order_is_by_parsed_time_not_by_text(self):
        acts = {"ScalingActivities": [
            {"StartTime": "2026-11-21T14:37:08.154000-06:00", "StatusCode": "Successful", "Description": "Setting desired count to 0."},
            {"StartTime": "2026-11-21T20:30:00Z", "StatusCode": "Successful", "Description": "Setting desired count to 1."}]}
        s = S.scaling_events(acts, baseline_desired=0)
        self.assertEqual([x["kind"] for x in s["events"]], ["scale-out", "scale-in"])

    def test_activities_outside_the_window_are_left_out(self):
        acts = fixture("c-r2-scaling-activities.json")
        acts["ScalingActivities"].append({"StartTime": "2026-11-21T11:56:00.000000-06:00", "StatusCode": "Successful",
                                          "Description": "Setting desired count to 1."})
        s = S.scaling_events(acts, baseline_desired=0, window=C_R2_WINDOW)
        self.assertEqual((s["scaleOut"], s["scaleIn"], s["excludedOutsideWindow"]), (1, 1, 1))

    def test_an_explicit_from_wins_and_no_baseline_leaves_the_first_unknown(self):
        acts = {"ScalingActivities": [
            {"StartTime": "2026-11-21T20:28:54Z", "StatusCode": "Successful", "Description": "Setting desired count to 1."},
            {"StartTime": "2026-11-21T20:37:08Z", "StatusCode": "Successful", "Description": "Setting desired count from 2 to 0."}]}
        s = S.scaling_events(acts)
        self.assertEqual([(x["from"], x["kind"]) for x in s["events"]], [(NOT_RECORDED, NOT_RECORDED), (2, "scale-in")])
        self.assertEqual((s["scaleOut"], s["scaleIn"]), (0, 1))

    def test_a_failed_activity_does_not_move_the_derived_count(self):
        acts = {"ScalingActivities": [
            {"StartTime": "2026-11-21T20:28:54Z", "StatusCode": "Failed", "Description": "Setting desired count to 1."},
            {"StartTime": "2026-11-21T20:29:54Z", "StatusCode": "Successful", "Description": "Setting desired count to 1."}]}
        s = S.scaling_events(acts, baseline_desired=0)
        self.assertEqual([x["from"] for x in s["events"]], [0, 0])
        self.assertEqual(s["scaleOut"], 1)


class FakeTools:
    """Records aws_read calls and answers from a dict keyed by (service, operation, filter pattern)."""

    def __init__(self, answers):
        self.answers, self.calls = answers, []

    def aws_read(self, service, op, args, raw_rel=None):
        pat = args[args.index("--filter-pattern") + 1] if "--filter-pattern" in args else None
        self.calls.append((service, op, list(args)))
        return 0, self.answers.get((service, op, pat), self.answers.get((service, op), {}))


class CollectAfterTest(unittest.TestCase):
    TF = {"embedding_queue_url": "https://sqs.xx-offline-1.amazonaws.com/111122223333/q",
          "embedding_dlq_url": "https://sqs.xx-offline-1.amazonaws.com/111122223333/d",
          "ecs_cluster_name": "scholarchain-course", "embedding_worker_service_name": "embedding-worker",
          "ecs_events_log_group_name": "/aws/events/scholarchain-course-ecs"}

    def test_the_worker_filter_matches_the_deployed_batch_run_line_and_scaling_gets_the_window(self):
        er = {"event": "batch_run", "family": "entity-resolution", "outcome": "OK", "exitCode": 0,
              "startedAt": "2026-11-21T20:30:00Z", "counters": {"written": 999}}
        t = FakeTools({("logs", "filter-log-events", common.WORKER_RUN_FILTER):
                       {"events": batch_events() + [{"timestamp": 1795293100000, "message": json.dumps(er)}]},
                       ("application-autoscaling", "describe-scaling-activities"): fixture("c-r2-scaling-activities.json")})
        out = common.collect_after(t, self.TF, "2026-11-21T20:25:09.425Z", "2026-11-21T20:37:54.353Z", baseline_desired=0)
        self.assertEqual(common.WORKER_RUN_FILTER, '"batch_run"')
        pats = [a[a.index("--filter-pattern") + 1] for s, o, a in t.calls if "--filter-pattern" in a]
        self.assertIn(common.WORKER_RUN_FILTER, pats)
        self.assertNotIn('"embedding_worker_run"', pats)
        self.assertEqual((out["worker"]["runsCounted"], out["worker"]["totals"]["written"]), (2, 300))
        self.assertEqual((out["scaling"]["scaleOut"], out["scaling"]["scaleIn"]), (1, 1))
        self.assertEqual(out["scaling"]["window"], {"start": C_R2_WINDOW[0], "end": C_R2_WINDOW[1]})


class ClusterIdTest(unittest.TestCase):
    CID = "j-01212931T7C0TDBQ0NXW"

    def hist(self):
        out = json.dumps({"ClusterArn": "arn:aws:elasticmapreduce:us-east-1:111122223333:cluster/%s" % self.CID,
                          "SdkHttpMetadata": {"HttpStatusCode": 200}, "SdkResponseMetadata": {"RequestId": "8c5e754a"},
                          "ClusterId": self.CID}, separators=(",", ":"))
        return {"events": [
            {"type": "TaskStateEntered", "stateEnteredEventDetails": {"name": "CreateClusterFixed",
                                                                      "input": "{\"Name\":\"scholarchain-proj-bounded\"}"}},
            {"type": "TaskSucceeded", "taskSucceededEventDetails": {"resourceType": "elasticmapreduce",
                                                                    "resource": "createCluster", "output": out}},
            {"type": "TaskStateExited", "stateExitedEventDetails": {"name": "CreateClusterFixed", "output": out}}]}

    def test_the_whole_cluster_id_is_kept(self):
        s = collect_pipeline.summarize_execution_history(self.hist())
        self.assertEqual(s["clusterIdFromHistory"], self.CID)
        self.assertEqual(s["createClusterStates"], ["CreateClusterFixed"])

    def test_a_j_dash_inside_another_word_is_not_a_cluster_id(self):
        h = {"events": [{"type": "TaskStateEntered", "stateEnteredEventDetails": {
            "name": "CreateClusterFixed", "input": "{\"Name\":\"scholarchain-proj-bounded\",\"ClusterId\":null}"}}]}
        self.assertIsNone(collect_pipeline.summarize_execution_history(h)["clusterIdFromHistory"])


class RedactEscapedAccountTest(unittest.TestCase):
    ACCT = "123456789012"  # synthetic

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="sc-exp-redact3-")
        self.raw = os.path.join(self.tmp, "raw")
        self.out = os.path.join(self.tmp, "out")
        os.makedirs(os.path.join(self.raw, "aws"))
        import sc_experiment as E
        a = self.ACCT
        self.svc = "ecs-svc/" + a + "8550464"  # 19 digits that start with the account: not an account
        msg = {"version": "0", "id": "a45793e4-0000", "detail-type": "ECS Task State Change", "source": "aws.ecs",
               "account": a, "time": "2026-11-21T20:20:20Z", "region": "us-east-1",
               "resources": ["arn:aws:ecs:us-east-1:%s:task/scholarchain-course/b5a6" % a],
               "detail": {"clusterArn": "arn:aws:ecs:us-east-1:%s:cluster/scholarchain-course" % a,
                          "containers": [{"exitCode": 4, "image": "%s.dkr.ecr.us-east-1.amazonaws.com/sc/services:e11f" % a}],
                          "startedBy": self.svc, "principalAccount": a}}
        store = E.RawStore(self.raw)
        store.write_json("aws/ecs-events.json", {"events": [{"logStreamName": "50dccde4", "timestamp": 1795292420000,
                                                             "message": json.dumps(msg, separators=(",", ":"))}]})
        store.write_text("notes.txt", "2026-11-21T20:20:20Z account %s owns the queue; 1795292420000 ms\n" % a)
        store.seal()

    def tearDown(self):
        for d, dirs, files in os.walk(self.tmp):
            for n in dirs + files:
                os.chmod(os.path.join(d, n), 0o755)
        shutil.rmtree(self.tmp, ignore_errors=True)

    def run_redact(self):
        return subprocess.run([sys.executable, "-I", REDACT, "--raw", self.raw, "--out", self.out],
                              capture_output=True, text=True)

    def test_the_account_goes_from_escaped_account_fields_and_known_account_runs(self):
        r = self.run_redact()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        for rel in ("aws/ecs-events.json", "notes.txt"):
            text = helpers.read_bytes(os.path.join(self.out, rel)).decode()
            self.assertNotIn(self.ACCT + '\\"', text, rel)
            self.assertNotIn(" %s " % self.ACCT, text, rel)
        ev = helpers.load_json(os.path.join(self.out, "aws", "ecs-events.json"))["events"][0]
        msg = json.loads(ev["message"])
        self.assertEqual((msg["account"], msg["detail"]["principalAccount"]), ("<ACCOUNT-ID>", "<ACCOUNT-ID>"))
        self.assertEqual(msg["detail"]["startedBy"], self.svc)  # a longer digit run is kept byte for byte
        self.assertEqual(ev["timestamp"], 1795292420000)
        idx = helpers.load_json(os.path.join(self.out, "REDACTION-INDEX.json"))
        self.assertEqual(idx["rule"], "experiment-redact/3")
        self.assertTrue(all(e["valueCheckPassed"] for e in idx["files"].values() if e.get("copied")), idx)
        self.assertNotIn(self.ACCT, json.dumps(idx))

    def reset_raw(self):
        for d, dirs, files in os.walk(self.raw):
            for n in dirs + files:
                os.chmod(os.path.join(d, n), 0o755)
        shutil.rmtree(self.raw)
        os.makedirs(self.raw)
        import sc_experiment as E
        return E.RawStore(self.raw)

    def test_an_escaped_account_field_alone_makes_the_account_known(self):
        store = self.reset_raw()
        msg = {"detail-type": "ECS Task State Change", "account": self.ACCT, "time": "2026-11-21T20:20:20Z"}
        store.write_json("aws/ecs-events.json", {"events": [{"timestamp": 1795292420000,
                                                             "message": json.dumps(msg, separators=(",", ":"))}]})
        store.write_text("notes.txt", "owner %s\n" % self.ACCT)
        store.seal()
        r = self.run_redact()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        for rel in ("aws/ecs-events.json", "notes.txt"):
            self.assertNotIn(self.ACCT, helpers.read_bytes(os.path.join(self.out, rel)).decode(), rel)
        self.assertEqual(helpers.load_json(os.path.join(self.out, "REDACTION-INDEX.json"))["knownAccountIdCount"], 1)

    def test_a_bare_json_number_equal_to_the_account_fails_closed(self):
        store = self.reset_raw()
        store.write_json("m.json", {"QueueUrl": "https://sqs.us-east-1.amazonaws.com/%s/q" % self.ACCT,
                                    "value": int(self.ACCT)})
        store.seal()
        r = self.run_redact()
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        idx = helpers.load_json(os.path.join(self.out, "REDACTION-INDEX.json"))
        self.assertFalse(idx["files"]["m.json"]["valueCheckPassed"])


if __name__ == "__main__":
    unittest.main()
