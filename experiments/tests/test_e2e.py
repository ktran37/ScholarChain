"""End-to-end offline tests of the six experiment commands against fakes (no AWS, no network):
fake aws, curl, git and approved scripts (tests/fakes/). Each command runs as a subprocess with the
SC_EXPERIMENT_* environment that scripts/run-experiment.sh would set."""

import datetime
import hashlib
import json
import os
import unittest

import helpers
from helpers import Sandbox, FIXTURES

READ_OPS = ("describe-", "list-", "get-", "filter-", "head-object")


def queue_sample(sb, n, visible, inflight, desired, running, dlq=0):
    sb.aws("sqs.get-queue-attributes.%d.json" % (2 * n - 1), {"Attributes": {
        "ApproximateNumberOfMessages": str(visible), "ApproximateNumberOfMessagesNotVisible": str(inflight),
        "ApproximateNumberOfMessagesDelayed": "0"}})
    sb.aws("sqs.get-queue-attributes.%d.json" % (2 * n), {"Attributes": {
        "ApproximateNumberOfMessages": str(dlq), "ApproximateNumberOfMessagesNotVisible": "0",
        "ApproximateNumberOfMessagesDelayed": "0"}})
    sb.aws("ecs.describe-services.%d.json" % n, {"services": [{"desiredCount": desired, "runningCount": running,
                                                               "pendingCount": 0}]})


def _local(seconds):
    """now + seconds as the AWS CLI prints a StartTime on the human's host (offset -06:00, as in C-r2)."""
    t = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return t.astimezone(datetime.timezone(datetime.timedelta(hours=-6))).isoformat(timespec="microseconds")


def _utc_ns(seconds):
    t = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return t.strftime("%Y-%m-%dT%H:%M:%S.%f") + "123Z"  # the JVM's nanosecond Instant.toString


def worker_line(written=300, already=0, received=None, counters=True, outcome="OK", code=0, detail=None):
    """One batch_run event of family embedding in the real format (fixture provenance in
    test_wo33_fixes), started 30 s after now, so inside the run's window."""
    doc = json.loads(helpers.load_json(os.path.join(FIXTURES, "embedding-batch-run-events.json"))["events"][0]["message"])
    doc.update({"startedAt": _utc_ns(30), "finishedAt": _utc_ns(90), "outcome": outcome, "exitCode": code,
                "detail": detail})
    if counters:
        doc["counters"].update({"written": written, "alreadyStored": already,
                                "received": received if received is not None else written + already})
    else:
        doc["counters"] = {}
        del doc["provenance"]["stoppedBy"]
    return {"logStreamName": "embedding-worker/embedding-worker/8bb16ccb16b048059f70083d71396d27",
            "timestamp": 1795293031904, "message": json.dumps(doc, separators=(",", ":"))}


def common_collect(sb, worker_events=None, scaling=True):
    """The collection answers in the real formats (P15-WO-33): filter-log-events is called for the
    ECS events (1), the worker's batch_run lines (2) and its model_call lines (3), in that order."""
    sb.aws("cloudwatch.get-metric-data.json", {"MetricDataResults": []})
    sb.aws("cloudwatch.describe-alarm-history.json", {"AlarmHistoryItems": []})
    acts = helpers.load_json(os.path.join(FIXTURES, "c-r2-scaling-activities.json"))
    acts["ScalingActivities"][0]["StartTime"] = _local(150)  # "Setting desired count to 0."
    acts["ScalingActivities"][1]["StartTime"] = _local(20)  # "Setting desired count to 1."
    stale = dict(acts["ScalingActivities"][1], StartTime="2026-11-21T11:56:00.000000-06:00")  # another run's
    acts["ScalingActivities"].append(stale)
    sb.aws("application-autoscaling.describe-scaling-activities.json",
           acts if scaling else {"ScalingActivities": [stale]})
    sb.aws("logs.filter-log-events.1.json", {"events": [], "searchedLogStreams": []})
    sb.aws("logs.filter-log-events.2.json", {"events": worker_events if worker_events is not None else [worker_line()],
                                             "searchedLogStreams": []})
    sb.aws("logs.filter-log-events.3.json", helpers.load_json(os.path.join(FIXTURES, "c-r2-worker-model-call-events.json")))


class EmbeddingBacklogTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox("p15-c-embedding-backlog", max_queries=300, wall=3600, cost=0.3)
        m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-c-embedding-backlog", "manifest.json"))
        self.args = m["command"][1:]
        common_collect(self.sb)

    def tearDown(self):
        self.sb.close()

    def test_sends_exactly_count_messages_and_sees_scale_out_and_in(self):
        sb = self.sb
        queue_sample(sb, 1, 0, 0, 0, 0)
        queue_sample(sb, 2, 290, 10, 1, 1)
        queue_sample(sb, 3, 0, 0, 1, 1)
        queue_sample(sb, 4, 0, 0, 0, 0)
        r = sb.run("experiments/embedding/backlog.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sends = [c for c in sb.aws_calls() if c["operation"] == "send-message-batch"]
        self.assertEqual(len(sends), 30)
        self.assertTrue(all(c["profile"] == "scholarchain-embedding-submitter" for c in sends))
        others = [c for c in sb.aws_calls() if c["operation"] != "send-message-batch"]
        self.assertTrue(all(c["operation"].startswith(READ_OPS) for c in others))
        s = sb.json("summary.json")
        self.assertEqual((s["status"], s["messagesSent"], s["scaleOutEvents"], s["scaleInEvents"], s["peakRunningWorkers"]),
                         ("DRAINED_AND_SCALED_IN", 300, 1, 1, 1))
        self.assertEqual(sb.json("counters.json")["totalQueries"], 300)
        # P15-WO-33: the worker's real batch_run line is collected and the stored check is applied
        self.assertEqual((s["vectorsWrittenByThisExperiment"], s["storedCheck"]["result"], s["workerRunsCounted"]),
                         (300, "pass", 1))
        self.assertEqual(s["collected"]["scaling"]["excludedOutsideWindow"], 1)  # the other run's activity
        pats = [c["argv"][c["argv"].index("--filter-pattern") + 1] for c in sb.aws_calls() if "--filter-pattern" in c["argv"]]
        self.assertIn('"batch_run"', pats)
        self.assertNotIn('"embedding_worker_run"', pats)

    def run_drained(self):
        sb = self.sb
        queue_sample(sb, 1, 0, 0, 0, 0)
        queue_sample(sb, 2, 290, 10, 1, 1)
        queue_sample(sb, 3, 0, 0, 1, 1)
        queue_sample(sb, 4, 0, 0, 0, 0)
        return sb.run("experiments/embedding/backlog.py", self.args)

    def test_no_scaling_seen_exits_3_with_the_failing_values(self):
        common_collect(self.sb, scaling=False)
        r = self.run_drained()
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        self.assertIn("::fail:: status DRAINED_AND_SCALED_IN (needs DRAINED_AND_SCALED_IN); scaleOutEvents 0, "
                      "scaleInEvents 0 (each needs > 0)", r.stdout)

    def test_a_recorded_stored_mismatch_exits_3(self):
        common_collect(self.sb, worker_events=[worker_line(written=290, already=0)])
        r = self.run_drained()
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        self.assertIn("stored check fail: written 290 + alreadyStored 0 vs accepted 300", r.stdout)
        self.assertEqual(self.sb.json("summary.json")["storedCheck"]["result"], "fail")

    def test_a_sum_above_accepted_from_redelivery_is_reported_not_failed(self):
        common_collect(self.sb, worker_events=[worker_line(written=300, already=5)])
        r = self.run_drained()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        c = self.sb.json("summary.json")["storedCheck"]
        self.assertEqual((c["result"], c["sumAboveAccepted"], c["written"], c["alreadyStored"]), ("pass", True, 300, 5))

    def test_more_written_than_accepted_exits_3(self):
        common_collect(self.sb, worker_events=[worker_line(written=301, already=0)])
        r = self.run_drained()
        self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
        self.assertIn("stored check fail: written 301 + alreadyStored 0 vs accepted 300", r.stdout)

    def test_already_stored_counts_toward_the_stored_check(self):
        common_collect(self.sb, worker_events=[worker_line(written=280, already=20)])
        r = self.run_drained()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.sb.json("summary.json")["storedCheck"]["result"], "pass")

    def test_only_runs_without_counters_leave_the_check_not_recorded_and_do_not_fail(self):
        common_collect(self.sb, worker_events=[worker_line(counters=False, outcome="DEPENDENCY", code=4,
                                                           detail="synthetic: key not readable")])
        r = self.run_drained()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual((s["storedCheck"]["result"], s["workerRunsCounted"], s["workerRunsExcludedNoCounters"]),
                         ("not recorded", 0, 1))
        self.assertEqual(s["collected"]["worker"]["excludedRuns"][0]["detail"], "synthetic: key not readable")

    def test_query_cap_below_count_is_refused_before_any_send(self):
        r = self.sb.run("experiments/embedding/backlog.py", self.args, {"SC_EXPERIMENT_MAX_TOTAL_QUERIES": "299"})
        self.assertEqual(r.returncode, 2)
        self.assertEqual(self.sb.aws_calls(), [])

    def test_vector_cap_preflight_refuses_before_any_send(self):
        import sc_experiment as E
        d = self.sb.stage_dir("p15-b4-loader-50k")
        store = E.RawStore(d)
        store.write_json("run-context.json", {"experimentId": "p15-b4-loader-50k", "startedAt": "2026-11-22T14:00:00.000Z"})
        store.write_json("stage-result.json", {"stage": "loader", "status": "SUCCEEDED",
                                               "window": {"start": "x", "end": "y"}, "effectiveVectorCap": 8600,
                                               "ids": {"sparkRunId": "run-" + "b" * 32}})
        store.write_json("collected-summary.json", {"loader": {"counters": {"portVectorsPut": 9800}}})
        r = self.sb.run("experiments/embedding/backlog.py", self.args)
        self.assertEqual(r.returncode, 3)
        self.assertIn("vector cap: 9800 already counted + 300", r.stdout + r.stderr)
        self.assertEqual(self.sb.aws_calls(), [])

    def test_dirty_baseline_refuses_and_sends_nothing(self):
        queue_sample(self.sb, 1, 5, 0, 0, 0)
        r = self.sb.run("experiments/embedding/backlog.py", self.args)
        self.assertEqual(r.returncode, 3)
        self.assertFalse([c for c in self.sb.aws_calls() if c["operation"] == "send-message-batch"])
        self.assertEqual(self.sb.json("summary.json")["status"], "REFUSED_DIRTY_BASELINE")
        self.assertEqual(self.sb.json("counters.json")["totalQueries"], 0)


class FailureRecoveryTest(unittest.TestCase):
    def test_poison_dead_lettered_duplicate_and_recovery(self):
        sb = Sandbox("p15-f-failure-recovery", max_queries=5, wall=3600, cost=0.1)
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-f-failure-recovery", "manifest.json"))
            common_collect(sb)
            queue_sample(sb, 1, 0, 0, 0, 0, dlq=0)
            queue_sample(sb, 2, 0, 1, 1, 1, dlq=0)   # V1, V2 done; P in flight
            queue_sample(sb, 3, 0, 0, 1, 1, dlq=1)   # P in the DLQ
            queue_sample(sb, 4, 0, 0, 0, 0, dlq=1)   # V3 done, scaled in
            r = sb.run("experiments/embedding/failure.py", m["command"][1:])
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            sends = [c for c in sb.aws_calls() if c["operation"] == "send-message-batch"]
            self.assertEqual(len(sends), 3)
            self.assertEqual(sb.json("counters.json")["totalQueries"], 5)
            self.assertEqual(sb.json("summary.json")["status"], "POISON_DEAD_LETTERED_AND_RECOVERED")
        finally:
            sb.close()


class QueryLoadTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox("p15-d-query-load", max_queries=200, max_clients=20, wall=7200, cost=3.0)
        m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-d-query-load", "manifest.json"))
        self.args = list(m["command"][1:])
        self.sb.aws("cloudwatch.get-metric-data.json", {"MetricDataResults": []})
        self.sb.aws("application-autoscaling.describe-scaling-activities.json", {"ScalingActivities": []})
        self.sb.aws("logs.filter-log-events.json", {"events": [{"message": json.dumps(
            {"event": "evidence_lookup_write", "created": 12})}]})

    def tearDown(self):
        self.sb.close()

    def set(self, flag, value):
        self.args[self.args.index(flag) + 1] = value

    def test_level_and_total_caps_hold_exactly(self):
        self.set("--levels", "1:3,4:7,8:10")
        self.set("--level-gap-seconds", "0")
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_EXPERIMENT_MAX_TOTAL_QUERIES": "20"})
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.sb.posts(), 20)
        s = self.sb.json("summary.json")
        self.assertEqual({k: v["queries"] for k, v in s["perLevel"].items()}, {"1": 3, "4": 7, "8": 10})
        self.assertEqual(self.sb.json("counters.json")["totalQueries"], 20)
        self.assertEqual(s["collected"]["evidenceLookupWrites"]["answers"], 1)
        self.assertIn("200 sequential DynamoDB PutItems", s["knownFactors"][0])
        qs = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "queryset.json"))
        unsupported = {q["question"] for q in qs["queries"] if q["kind"] == "unsupported"}
        posted = [json.loads(x)["question"] for x in helpers.read_bytes(os.path.join(self.sb.curl_dir, "posts.log")).decode().splitlines()]
        self.assertFalse(set(posted) & unsupported)
        self.assertEqual(self.sb.json("run-context.json")["questionsInRotation"], 30)

    def test_levels_above_total_cap_refused_before_any_request(self):
        self.set("--levels", "1:3,4:8")
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_EXPERIMENT_MAX_TOTAL_QUERIES": "10"})
        self.assertEqual(r.returncode, 2)
        self.assertEqual(self.sb.posts(), 0)

    def test_more_clients_than_max_clients_refused(self):
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_EXPERIMENT_MAX_CLIENTS": "10"})
        self.assertEqual(r.returncode, 2)
        self.assertEqual(self.sb.posts(), 0)

    def test_cost_stop_rule_stops_without_explain(self):
        self.set("--levels", "1:10")
        self.set("--model-budget-usd", "0.3")
        self.set("--worst-case-usd-per-query", "0.11")
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_FAKE_CURL_MODE": "explain403"})
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.sb.posts(), 2)  # 0.11 + 0.11 spent; a third could pass 0.30
        self.assertEqual(self.sb.json("summary.json")["stoppedBy"], "model budget")


SR = "run-" + "c" * 32


def e_sandbox(max_queries=38):
    """An E sandbox: B's loader stage output (sealed, SUCCEEDED, Spark run SR) under the previous
    root, one source document for the fake semantic pointer, and the paper-abstract vector list."""
    import sc_experiment as E
    sb = Sandbox("p15-e-retrieval-modes", max_queries=max_queries, wall=5400, cost=1.0)
    b4 = sb.stage_dir("p15-b4-loader-50k")
    store = E.RawStore(b4)
    store.write_json("stage-result.json", {"stage": "loader", "status": "SUCCEEDED", "ids": {"sparkRunId": SR}})
    store.seal()
    qs = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "queryset.json"))
    t01 = next(q for q in qs["queries"] if q["id"] == "t01")
    g01 = next(q for q in qs["queries"] if q["id"] == "g01")
    doc = {"summary": {"subjectId": t01["targetWorkIds"][0], "renderedText": "names " + g01["labels"][0]}}
    sb.obj("semantic-context/paper-abstract-v1/run/sum-1.json", json.dumps(doc).encode())
    sb.aws("s3vectors.list-vectors.json", {"vectors": [{"key": SR + "/sum-1", "metadata": {"runId": SR,
                                                                                            "workId": t01["targetWorkIds"][0]}}]})
    return sb, t01, g01


class RetrievalModesTest(unittest.TestCase):
    def test_runs_frozen_set_once_each_and_scores_three_views(self):
        sb, t01, g01 = e_sandbox()
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "manifest.json"))
            r = sb.run("experiments/retrieval/modes.py", m["command"][1:], {"SC_FAKE_CURL_MODE": "202"})
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertEqual(sb.posts(), 38)
            s = sb.json("summary.json")
            self.assertEqual(s["label"], "served run is the expected Spark run")  # /4 wording (P15-WO-37)
            self.assertEqual(s["vectorSubset"], "not recorded")  # the original manifest names no --vector-cap-from
            self.assertEqual(len(s["limitations"]), 1)
            self.assertEqual(set(s["aggregate"]["answerable"]), {"graph-only", "vectors-only", "fused"})
            self.assertEqual(s["aggregate"]["answerable"]["fused"]["queries"], 30)
            self.assertEqual(s["aggregate"]["unsupported"]["queries"], 8)
            rows = {r["id"]: r for r in s["perQuery"]}
            # text-style: relevant by work identity, through the fetched source document of the pointer
            self.assertEqual(rows["t01"]["metrics"]["vectors-only"]["recall"], 1.0)
            self.assertEqual(rows["t01"]["metrics"]["graph-only"]["recall"], 0.0)
            self.assertIs(rows["t01"]["targetLoaded"], True)
            self.assertIs(rows["t02"]["targetLoaded"], False)
            # graph-style: a label name in the source document counts for the vector channel
            self.assertGreater(rows["g01"]["metrics"]["vectors-only"]["recall"], 0.0)
            self.assertEqual(s["sourcesFetched"], 1)  # one pointer, fetched once, reused
            q = helpers.read_jsonl(os.path.join(sb.out, "queries.jsonl"))
            self.assertEqual(len(q), 38)
            for rec in q:  # the Phase 16 capture: answer, explain and evidence kept raw
                self.assertIn("answer", rec)
                self.assertIsInstance(rec["explain"], dict)
                self.assertIsInstance(rec["evidence"], dict)
                self.assertTrue(rec["servedRunMatches"])
            self.assertEqual(len(os.listdir(os.path.join(sb.out, "sources"))), 1)
            lists = helpers.read_jsonl(os.path.join(sb.out, "retrieval-lists.jsonl"))
            self.assertEqual([x["rank"] for x in lists[0]["lists"]["fused"]], [1, 2])
            self.assertEqual(sb.json("counters.json")["totalQueries"], 38)
            reads = [c for c in sb.aws_calls() if c["operation"] in ("get-object", "list-vectors")]
            self.assertTrue(reads and all(c["profile"] == "scholarchain-readonly" for c in reads))
        finally:
            sb.close()

    def test_another_served_run_stops_e_after_the_first_answer(self):
        sb, _, _ = e_sandbox()
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "manifest.json"))
            r = sb.run("experiments/retrieval/modes.py", m["command"][1:], {"SC_FAKE_SERVED_RUN": "run-" + "9" * 32})
            self.assertEqual(r.returncode, 3)
            self.assertEqual(sb.posts(), 1)
            s = sb.json("summary.json")
            self.assertEqual(s["label"], "SERVED_RUN_MISMATCH")
            self.assertIn("SERVED_RUN_MISMATCH", s["stoppedBy"])
        finally:
            sb.close()

    def test_query_set_larger_than_cap_is_refused(self):
        sb, _, _ = e_sandbox(max_queries=37)
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "manifest.json"))
            r = sb.run("experiments/retrieval/modes.py", m["command"][1:])
            self.assertEqual(r.returncode, 2)
            self.assertEqual(sb.posts(), 0)
        finally:
            sb.close()

    def test_tampered_query_set_is_refused(self):
        sb, _, _ = e_sandbox()
        try:
            m = helpers.load_json(os.path.join(helpers.EXPERIMENTS, "p15-e-retrieval-modes", "manifest.json"))
            a = list(m["command"][1:])
            a[a.index("--queryset-sha256") + 1] = "0" * 64
            r = sb.run("experiments/retrieval/modes.py", a)
            self.assertEqual(r.returncode, 3)
            self.assertEqual(sb.posts(), 0)
        finally:
            sb.close()


if __name__ == "__main__":
    unittest.main()
