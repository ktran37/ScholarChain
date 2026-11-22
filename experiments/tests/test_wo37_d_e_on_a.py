"""P15-WO-37: Experiments D and E on A's data (B was not run). Offline, against the fakes.

  * D collector /2 (review P15-WO-32-33 finding F3, condition C3): the API scaling activities are
    counted only inside the collection window, with `from` seeded by a baseline sample of the API
    service taken before the first level; per-level task samples; budget-stopped clients counted.
  * E /4: the served run of A's completing loader pass, the capped vector subset (--vector-cap-from)
    recorded with its limitation, aggregates per question form, controls and targetLoaded.
  * Query-set rule experiment-queryset/4 (SAFE names) on a synthetic extract (always) and on A's
    real extract (when the gitignored dataset cache is present: byte-identical rebuild and an
    independent uniqueness check of every named person).
  * The two -r1 manifests: schema, sizing arithmetic and the proposed D+E bound.
"""

import datetime
import hashlib
import html
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest

import helpers
from helpers import Sandbox

sys.path.insert(0, os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval"))
import build_queryset  # noqa: E402

D_R1 = "p15-d-query-load-r1"
E_R1 = "p15-e-retrieval-modes-r1"
A_EXTRACT = os.path.join(helpers.REPO, "datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml")
SAMPLES = os.path.join(helpers.REPO, "datasets", "samples")
AUDITED_USD = (1269 + 14031) * 0.10 / 1e6 + (182 + 8032) * 0.50 / 1e6  # smoke 6 query audit, model-price-table/2
SR = "run-" + "c" * 32
PROPOSED_D_PLUS_E_BOUND = 3.15  # P15-WO-37b: D 2.50 + E 0.65 (proposal; the human signs max-cost-usd)


def manifest(i):
    return helpers.load_json(os.path.join(helpers.EXPERIMENTS, i, "manifest.json"))


def arg(m, flag):
    c = m["command"]
    return c[c.index(flag) + 1] if flag in c else None


def _local(seconds):
    t = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return t.astimezone(datetime.timezone(datetime.timedelta(hours=-6))).isoformat(timespec="microseconds")


def api_activities():
    """Application Auto Scaling's real wording (no "from"; C-r2 raw-run-01): one activity of an
    EARLIER run (outside the window) and a scale-out to 2 and a scale-in to 1 inside it."""
    def act(t, to):
        return {"ActivityId": "a-%d" % to, "ServiceNamespace": "ecs", "ResourceId": "service/scholarchain-course/services",
                "ScalableDimension": "ecs:service:DesiredCount", "Description": "Setting desired count to %d." % to,
                "Cause": "monitor alarm TargetTracking-service/scholarchain-course/services-AlarmHigh in state ALARM",
                "StartTime": t, "EndTime": t, "StatusCode": "Successful"}
    return {"ScalingActivities": [act(_local(90), 1), act(_local(20), 2), act("2026-11-21T11:56:00.000000-06:00", 3)]}


def api_activities_with_pre_baseline():
    """api_activities plus one activity 60 s BEFORE the run (inside start - 5 min, before the baseline)."""
    acts = api_activities()
    pre = dict(acts["ScalingActivities"][1], ActivityId="a-pre", StartTime=_local(-60), Description="Setting desired count to 3.")
    acts["ScalingActivities"].append(pre)
    return acts


def model_call_line(cost, outcome="OK", model="claude-haiku-5-5"):
    return {"timestamp": 1795307000000, "message": json.dumps({
        "schemaVersion": "model-call-log-v2", "event": "model_call", "provider": "anthropic", "modelId": model,
        "task": "SYNTHESIZE_ANSWER", "attempt": 1, "httpAttempt": 1, "inputTokens": 100, "outputTokens": 10,
        "outcome": outcome, "httpStatus": 200, "estimatedCostUsd": cost, "priceTableVersion": "model-price-table/2"})}


class DCollectorScalingWindowTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox(D_R1, max_queries=154, max_clients=10, wall=5400, cost=2.5)
        self.args = list(manifest(D_R1)["command"][1:])
        self.args[self.args.index("--levels") + 1] = "1:2,3:3"
        self.args[self.args.index("--level-gap-seconds") + 1] = "0"
        self.sb.aws("cloudwatch.get-metric-data.json", {"MetricDataResults": []})
        self.sb.aws("application-autoscaling.describe-scaling-activities.json", api_activities())
        self.sb.aws("logs.filter-log-events.json", {"events": []})
        self.sb.aws("ecs.describe-services.json", {"services": [{"desiredCount": 1, "runningCount": 1, "pendingCount": 0}]})

    def tearDown(self):
        self.sb.close()

    def test_scaling_is_counted_in_the_window_from_the_baseline(self):
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        sc = s["collected"]["apiScaling"]
        self.assertEqual(sc["rule"], "experiment-scaling-events/3")
        self.assertEqual(sc["baselineDesired"], 1)
        self.assertEqual(sc["excludedOutsideWindow"], 1)  # the earlier run's activity
        self.assertIsInstance(sc["window"], dict)
        self.assertEqual((sc["scaleOut"], sc["scaleIn"]), (1, 1))
        self.assertEqual([e["fromSource"] for e in sc["events"]], ["baseline desired count", "previous activity"])
        self.assertEqual((s["scaleOutEvents"], s["scaleInEvents"]), (1, 1))
        self.assertEqual(s["apiBaseline"]["desired"], 1)

    def test_the_service_is_sampled_before_the_first_level_and_around_each_level(self):
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        samples = helpers.read_jsonl(os.path.join(self.sb.out, "service-samples.jsonl"))
        self.assertEqual([x["note"] for x in samples],
                         ["baseline", "level 1 start", "level 1 end", "level 3 start", "level 3 end", "after the last level"])
        calls = [c for c in self.sb.aws_calls() if c["operation"] == "describe-services"]
        self.assertEqual(len(calls), 6)
        self.assertTrue(all(c["profile"] == "scholarchain-readonly" for c in calls))
        lv = self.sb.json("summary.json")["perLevel"]
        self.assertEqual(lv["3"]["apiTasks"]["start"], {"desired": 1, "running": 1})
        self.assertEqual(lv["1"]["budgetStoppedClients"], 0)

    def test_an_unreadable_service_leaves_the_baseline_not_recorded(self):
        os.remove(os.path.join(self.sb.aws_dir, "ecs.describe-services.json"))
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sc = self.sb.json("summary.json")["collected"]["apiScaling"]
        self.assertEqual(sc["baselineDesired"], "not recorded")
        self.assertEqual(sc["scaleOut"], 0)  # the first in-window "from" cannot be derived
        self.assertEqual(sc["excludedOutsideWindow"], 1)

    def test_clients_stopped_by_the_model_budget_are_counted_per_level(self):
        self.args[self.args.index("--levels") + 1] = "3:9"
        self.args[self.args.index("--model-budget-usd") + 1] = "0.25"
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_FAKE_CURL_MODE": "explain403"})
        self.assertEqual(r.returncode, 0, r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(s["stoppedBy"], "model budget")
        self.assertEqual(self.sb.posts(), 2)  # two worst-case reservations fit 0.25; the third client stops at once
        self.assertEqual(s["perLevel"]["3"]["budgetStoppedClients"], 3)

    def test_activities_before_the_baseline_are_listed_apart_and_never_seed_from(self):
        self.sb.aws("application-autoscaling.describe-scaling-activities.json", api_activities_with_pre_baseline())
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sc = self.sb.json("summary.json")["collected"]["apiScaling"]
        self.assertEqual(sc["preBaselineExcluded"], 1)
        self.assertEqual(sc["preBaseline"][0]["description"], "Setting desired count to 3.")
        self.assertEqual(sc["excludedOutsideWindow"], 1)
        self.assertEqual((sc["scaleOut"], sc["scaleIn"], sc["kindNotRecorded"]), (1, 1, 0))  # from the baseline 1
        self.assertNotEqual(sc["notBefore"], "not recorded")

    def test_events_of_an_underivable_kind_are_counted(self):
        os.remove(os.path.join(self.sb.aws_dir, "ecs.describe-services.json"))
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sc = self.sb.json("summary.json")["collected"]["apiScaling"]
        self.assertEqual((sc["kindNotRecorded"], sc["notBefore"]), (1, "not recorded"))

    def test_retried_model_calls_settle_at_the_worst_case_and_the_call_log_is_summed(self):
        self.sb.aws("logs.filter-log-events.json", {"events": [model_call_line(0.0012), model_call_line(0.0021, "RETRYABLE"),
                                                               model_call_line(None)]})
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_FAKE_CURL_MODE": "retried"})
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(s["queriesSettledAtWorstCase"], 5)
        self.assertAlmostEqual(s["modelCostUsdEstimate"], 5 * 0.11)
        self.assertAlmostEqual(s["modelCostUsdFromCallLog"], 0.0033)
        mc = s["collected"]["modelCallCosts"]
        self.assertEqual((mc["records"], mc["recordsWithoutCost"]), (3, 1))
        self.assertEqual(mc["outcomes"], {"OK": 2, "RETRYABLE": 1})

    def test_clean_model_calls_settle_at_the_counters(self):
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(s["queriesSettledAtWorstCase"], 0)
        self.assertAlmostEqual(s["modelCostUsdEstimate"], 5 * (2000 * 0.10 + 400 * 0.50) / 1e6)
        self.assertEqual(s["modelCostUsdFromCallLog"], "not recorded")  # 5 workflows ran, no model_call line found
        self.assertIs(s["collected"]["modelCallCosts"]["missingRecords"], True)

    def test_a_rejected_plan_after_a_clean_planner_call_settles_at_the_counters(self):
        r = self.sb.run("load-tests/query_load.py", self.args, {"SC_FAKE_CURL_MODE": "planrejected"})
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.sb.json("summary.json")["queriesSettledAtWorstCase"], 0)

    def test_logs_are_read_after_the_settle_delay_and_the_note_is_recorded(self):
        a = list(self.args)
        a[a.index("--log-settle-seconds") + 1] = "100"
        r = self.sb.run("load-tests/query_load.py", a, {"SC_EXPERIMENT_SLEEP_SCALE": "0.01"})  # 1 s
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(s["collected"]["logSettleSeconds"], 100)
        self.assertIn("re-collect read-only", s["collected"]["logCollectionNote"])
        last = max(x["completedAt"] for x in helpers.read_jsonl(os.path.join(self.sb.out, "queries.jsonl")))
        reads = [c["at"] for c in helpers.read_jsonl(os.path.join(self.sb.out, "aws-calls.jsonl"))
                 if c["operation"] in ("filter-log-events", "get-metric-data")]
        parse = lambda t: datetime.datetime.strptime(t[:23], "%Y-%m-%dT%H:%M:%S.%f")
        self.assertGreaterEqual(min((parse(t) - parse(last)).total_seconds() for t in reads), 0.9)

    def test_d_r1_rotates_only_the_24_graph_style_questions(self):
        r = self.sb.run("load-tests/query_load.py", self.args)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.sb.json("run-context.json")["questionsInRotation"], 24)
        qs = helpers.load_json(os.path.join(helpers.REPO, arg(manifest(D_R1), "--queryset")))
        graph = {q["question"] for q in qs["queries"] if q["kind"] == "graph-style"}
        posted = [json.loads(x)["question"] for x in
                  helpers.read_bytes(os.path.join(self.sb.curl_dir, "posts.log")).decode().splitlines()]
        self.assertEqual(len(posted), 5)
        self.assertTrue(set(posted) <= graph)


def e_r1_sandbox(wrote=True, max_queries=36, r1_run=SR, put=1000, withheld=27976, mid=E_R1, loaded_ids=()):
    """A's completing loader pass (r5-r2: SUCCEEDED, Spark run SR) and the pass that wrote the
    vectors (r5-r1: cap counters), sealed, under the previous root."""
    import sc_experiment as E
    sb = Sandbox(mid, max_queries=max_queries, wall=5400, cost=manifest(mid)["costBoundUsd"])
    r2 = E.RawStore(sb.stage_dir("p15-a4-loader-10k-r5-r2"))
    r2.write_json("stage-result.json", {"stage": "loader", "status": "SUCCEEDED", "ids": {"sparkRunId": SR}})
    r2.seal()
    r1 = E.RawStore(sb.stage_dir("p15-a4-loader-10k-r5-r1"))
    r1.write_json("stage-result.json", {"stage": "loader", "status": "FAILED", "ids": {"sparkRunId": r1_run}})
    loader = {"vectorCap": 1000, "vectorsWithheldByCap": withheld, "passWroteVectors": wrote,
              "counters": {"portVectorsPut": put if wrote else 0}}
    r1.write_json("collected-summary.json", {"stage": "loader", "loader": loader})
    r1.seal()
    qs = helpers.load_json(os.path.join(helpers.REPO, arg(manifest(mid), "--queryset")))
    t01 = next(q for q in qs["queries"] if q["id"] == "t01")
    c01 = next(q for q in qs["queries"] if q["id"] == "c01")
    doc = {"summary": {"subjectId": t01["targetWorkIds"][-1], "renderedText": "names " + c01["labels"][0]}}
    sb.obj("semantic-context/paper-abstract-v1/run/sum-1.json", json.dumps(doc).encode())
    sb.aws("s3vectors.list-vectors.json", {"vectors": [{"key": SR + "/sum-1", "metadata": {"runId": SR,
                                                                                            "workId": t01["targetWorkIds"][-1]}},
                                                       {"key": "run-old/sum-9", "metadata": {"runId": "run-" + "9" * 32}}]
                                           + [{"key": "%s/v%d" % (SR, i), "metadata": {"runId": SR, "workId": w}}
                                              for i, w in enumerate(loaded_ids)]})
    return sb


class ERetrievalOnATest(unittest.TestCase):
    def test_e_r1_records_the_vector_subset_forms_and_controls(self):
        sb = e_r1_sandbox()
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:], {"SC_FAKE_CURL_MODE": "202"})
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertEqual(sb.posts(), 36)
            s = sb.json("summary.json")
            self.assertEqual(s["version"], "experiment-retrieval-modes/5")
            self.assertEqual(s["label"], "served run is the expected Spark run")
            self.assertEqual(s["servedRunFrom"], "target/experiments/p15-a4-loader-10k-r5-r2/raw-run-01")
            v = s["vectorSubset"]
            self.assertEqual((v["cap"], v["vectorsPut"], v["withheldByCap"], v["summaryCandidates"]), (1000, 1000, 27976, 28976))
            self.assertAlmostEqual(v["loadedShare"], 1000 / 28976)
            self.assertEqual(v["source"], "target/experiments/p15-a4-loader-10k-r5-r1/raw-run-01")
            self.assertTrue(any("1000 of 28976 vectors loaded" in x for x in s["limitations"]))
            self.assertEqual(s["servedRunVectorsByIndex"], {"paper-abstract-v1": 1})  # the other run's vector is not counted
            agg = s["aggregate"]
            self.assertEqual(agg["form:coauthors"]["fused"]["queries"], 15)  # c01 and g01-g14
            self.assertEqual(agg["form:connection"]["fused"]["queries"], 9)  # c02 and p01-p08
            self.assertEqual(agg["controls"]["fused"]["queries"], 2)
            self.assertEqual(agg["text-style:targetLoaded"]["fused"]["queries"], 1)
            self.assertEqual(agg["text-style:targetNotLoaded"]["fused"]["queries"], 3)
            self.assertEqual(agg["unsupported"]["queries"], 8)
            self.assertEqual(s["answeredByGroup"]["answerable"]["queries"], 28)
            rows = {x["id"]: x for x in s["perQuery"]}
            self.assertIs(rows["c01"]["control"], True)
            self.assertEqual(rows["p01"]["form"], "connection")
            self.assertEqual(rows["c01"]["metrics"]["vectors-only"]["recall"], 1.0)  # its label is in the fetched source
            ctx = sb.json("run-context.json")
            self.assertEqual(ctx["vectorSubset"]["cap"], 1000)
        finally:
            sb.close()

    def test_a_vector_cap_source_that_wrote_no_vectors_is_refused_before_any_query(self):
        sb = e_r1_sandbox(wrote=False)
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:])
            self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
            self.assertIn("wrote the vectors", r.stderr + r.stdout)
            self.assertEqual(sb.posts(), 0)
        finally:
            sb.close()

    def test_a_vector_cap_pass_of_another_spark_run_is_refused_before_any_query(self):
        sb = e_r1_sandbox(r1_run="run-" + "9" * 32)
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:])
            self.assertEqual(r.returncode, 3, r.stdout + r.stderr)
            self.assertIn("not the served run", r.stderr + r.stdout)
            self.assertEqual(sb.posts(), 0)
        finally:
            sb.close()

    def test_listed_vectors_are_compared_with_the_vectors_put(self):
        sb = e_r1_sandbox()
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:])
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            v = sb.json("summary.json")["vectorSubset"]
            self.assertEqual((v["servedRunVectorsListed"], v["listedMatchesPut"], v["paperAbstractVectorsListed"]),
                             (1, False, 1))
            self.assertTrue(any("differ from the vectors put" in x for x in sb.json("summary.json")["limitations"]))
        finally:
            sb.close()

    def test_a_share_that_is_not_recorded_is_reported_not_formatted(self):
        sb = e_r1_sandbox(put=0, withheld=0)
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:])
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            s = sb.json("summary.json")
            self.assertEqual(s["vectorSubset"]["loadedShare"], "not recorded")
            self.assertTrue(any("share not recorded" in x for x in s["limitations"]))
        finally:
            sb.close()

    def test_e_settles_retried_queries_at_the_worst_case(self):
        sb = e_r1_sandbox()
        try:
            m = manifest(E_R1)
            a = list(m["command"][1:])
            a[a.index("--model-budget-usd") + 1] = "0.40"
            sb.aws("logs.filter-log-events.json", {"events": [model_call_line(0.0012), model_call_line(0.0021)]})
            r = sb.run("experiments/retrieval/modes.py", a, {"SC_FAKE_CURL_MODE": "retried"})
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            s = sb.json("summary.json")
            self.assertEqual(sb.posts(), 3)  # 3 x 0.11 = 0.33; a fourth could pass 0.40
            self.assertEqual(s["queriesSettledAtWorstCase"], 3)
            self.assertIn("model budget", s["stoppedBy"])
            self.assertAlmostEqual(s["modelCostUsdFromCallLog"], 0.0033)
            self.assertEqual(s["modelCallCosts"]["records"], 2)
            calls = [c for c in sb.aws_calls() if c["operation"] == "filter-log-events"]
            self.assertEqual(len(calls), 1)
            self.assertIn("/scholarchain-course/services", calls[0]["argv"])
        finally:
            sb.close()

    def test_another_served_run_stops_e_r1(self):
        sb = e_r1_sandbox()
        try:
            r = sb.run("experiments/retrieval/modes.py", manifest(E_R1)["command"][1:], {"SC_FAKE_SERVED_RUN": "run-" + "9" * 32})
            self.assertEqual(r.returncode, 3)
            self.assertEqual(sb.posts(), 1)
            self.assertIn("not the expected Spark run", sb.json("summary.json")["stoppedBy"])
        finally:
            sb.close()


SYNTH = """<?xml version="1.0" encoding="ISO-8859-1"?>
<dblp>
<incollection mdate="2011-01-21" key="reference/mediated/MullennixS08">
<author>John W. Mullennix</author>
<author>Steven E. Stern</author>
<title>Computer Mediated Speech Technology.</title>
<year>2008</year>
</incollection>
<incollection mdate="2020-01-01" key="x/a">
<author>Alice Zyxwv</author>
<author>Bob Qwvut</author>
<title>Alpha beta gamma delta.</title>
<year>2005</year>
</incollection>
<incollection mdate="2020-01-01" key="x/b">
<author>Carol Qwvut</author>
<author>Dan Ukpol</author>
<title>Epsilon zeta eta theta.</title>
<year>2012</year>
</incollection>
<incollection mdate="2020-01-01" key="x/c">
<author>Erin Plokm</author>
<author>Finn Mnbvc</author>
<title>Iota kappa lambda mu.</title>
<year>2011</year>
</incollection>
<incollection mdate="2020-01-01" key="x/d">
<author>Gina Lkjhg</author>
<author>Hugo Poiuy</author>
<author>Ivan Trewq</author>
<title>Nu xi omicron pi.</title>
<year>2003</year>
</incollection>
<incollection mdate="2020-01-01" key="x/e">
<author>Jack Asdfg</author>
<author>Kim Hjklz</author>
<title>Rho sigma tau upsilon.</title>
<year>1990</year>
</incollection>
<incollection mdate="2020-01-01" key="x/f">
<author>Lena Zxcvb 0001</author>
<author>Mia Vbnmq</author>
<title>Phi chi psi omega.</title>
<year>2007</year>
</incollection>
<incollection mdate="2020-01-01" key="x/g">
<author>Olga Data</author>
<author>Pia Werty</author>
<title>One two three four.</title>
<year>2009</year>
</incollection>
<incollection mdate="2020-01-01" key="x/h">
<author>Quinn Rtyui</author>
<title>Five six seven eight.</title>
<year>2015</year>
</incollection>
<proceedings mdate="2020-01-01" key="x/p">
<editor>Rita Plokm</editor>
<title>Proceedings of nothing at all.</title>
<year>2011</year>
</proceedings>
</dblp>
"""


class QuerySetRule4SyntheticTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="sc-exp-qs4-")
        self.path = os.path.join(self.dir, "x.xml")
        with open(self.path, "w", encoding="iso-8859-1") as f:
            f.write(SYNTH)

    def test_only_records_whose_every_author_is_safe_are_used(self):
        graph, text, uns, stats = build_queryset.build_a(self.path, SAMPLES, coauthor_count=0, connection_count=0,
                                                         text_count=1, unsupported_count=0)
        # smoke (kept apart as controls) and x/d only: x/a and x/b share the surname Qwvut, x/c's Plokm is
        # also an editor's surname, x/e is outside the windows, x/f has a homonym number, x/g's
        # surname "data" is a word of the enrichment samples, x/h has one author
        self.assertEqual(stats["eligibleRecords"], 2)
        self.assertEqual([q["id"] for q in graph], ["c01", "c02"])
        graph, text, _, _ = build_queryset.build_a(self.path, SAMPLES, coauthor_count=1, connection_count=0,
                                                   text_count=1, unsupported_count=0)
        self.assertEqual([q["sourceKeys"] for q in text], [["x/h"]])  # the only unused work whose authors are SAFE
        g01 = graph[2]
        self.assertEqual((g01["id"], g01["sourceKeys"], g01["yearFrom"], g01["yearTo"]), ("g01", ["x/d"], 1996, 2009))
        self.assertEqual(g01["question"], "Who are the coauthors of %s between 1996 and 2009?" % g01["subject"])
        self.assertEqual(sorted(g01["labels"] + [g01["subject"]]), ["Gina Lkjhg", "Hugo Poiuy", "Ivan Trewq"])

    def test_the_fold_matches_the_rag_name_fold(self):
        self.assertEqual(build_queryset.fold_name("Jan Peters 0001"), "jan peters")
        self.assertEqual(build_queryset.fold_name("Stern, Steven E."), "steven e stern")
        self.assertEqual(build_queryset.fold_name("Bora Uçar"), "bora ucar")
        self.assertEqual(build_queryset.fold_name("Søren Łukasz"), "soren lukasz")

    def test_a_changed_enrichment_sample_is_refused(self):
        d = os.path.join(self.dir, "samples")
        for rel, _ in build_queryset.ENRICHMENT:
            os.makedirs(os.path.dirname(os.path.join(d, rel)), exist_ok=True)
            with open(os.path.join(SAMPLES, rel), "rb") as src, open(os.path.join(d, rel), "wb") as dst:
                dst.write(src.read())
        with open(os.path.join(d, build_queryset.ENRICHMENT[0][0]), "ab") as f:
            f.write(b"\n")
        with self.assertRaises(SystemExit):
            build_queryset.build_a(self.path, d, 0, 0, 1, 0)


class QuerySetRule5SyntheticTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="sc-exp-qs5-")
        self.path = os.path.join(self.dir, "x.xml")
        with open(self.path, "w", encoding="iso-8859-1") as f:
            f.write(SYNTH)
        listing = {"vectors": [
            {"key": "k1", "metadata": {"runId": build_queryset.LOADED_RUN, "workId": "dblp:x/a"}},
            {"key": "k2", "metadata": {"runId": build_queryset.LOADED_RUN, "workId": "dblp:x/b"}},
            {"key": "k3", "metadata": {"runId": "run-" + "9" * 32, "workId": "dblp:x/e"}},  # another run
            {"key": "k4", "metadata": {"runId": build_queryset.LOADED_RUN, "workId": "dblp:x/d"}},  # used by rule /4
            {"key": "k5", "metadata": {"runId": build_queryset.LOADED_RUN}}]}
        self.listing = os.path.join(self.dir, "paper-abstract-vectors.json")
        with open(self.listing, "w") as f:
            json.dump(listing, f)
        self.sha = hashlib.sha256(helpers.read_bytes(self.listing)).hexdigest()

    def test_only_loaded_works_of_the_served_run_not_used_by_rule_4(self):
        out, st = build_queryset.loaded_titles(self.path, self.listing, self.sha, {"x/d"}, 6)
        self.assertEqual(sorted(q["loadedWorkId"] for q in out), ["dblp:x/a", "dblp:x/b"])
        self.assertEqual([q["id"] for q in out], ["v01", "v02"])
        self.assertTrue(all(q["kind"] == "text-style" and q["form"] == "title-loaded" for q in out))
        self.assertEqual((st["listingVectors"], st["listingVectorsOfRun"], st["loadedWorksInA"]), (5, 3, 2))
        order = sorted(["dblp:x/a", "dblp:x/b"], key=build_queryset.h)
        self.assertEqual([q["loadedWorkId"] for q in out], order)
        one, _ = build_queryset.loaded_titles(self.path, self.listing, self.sha, {"x/d"}, 1)
        self.assertEqual(len(one), 1)

    def test_a_listing_that_is_not_the_pinned_one_is_refused(self):
        with self.assertRaises(SystemExit):
            build_queryset.loaded_titles(self.path, self.listing, "0" * 64, set(), 6)


def _fold_surname(name):
    return build_queryset.fold_name(name).split()[-1]


@unittest.skipUnless(os.path.isfile(A_EXTRACT), "the gitignored dataset cache is not present")
class QuerySetRule4OnATest(unittest.TestCase):
    def test_rebuild_is_byte_identical_and_every_named_person_is_unique_in_a(self):
        m = manifest(E_R1)
        committed = os.path.join(helpers.REPO, arg(m, "--queryset"))
        out = os.path.join(tempfile.mkdtemp(prefix="sc-exp-qs4a-"), "q.json")
        r = subprocess.run([sys.executable, "-I", os.path.join(helpers.SCRIPTS_EXPERIMENTS, "retrieval", "build_queryset.py"),
                            "--rule", "experiment-queryset/4", "--extract", A_EXTRACT, "--enrichment-dir", SAMPLES,
                            "--out", out], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(hashlib.sha256(helpers.read_bytes(out)).hexdigest(), arg(m, "--queryset-sha256"))
        self.assertEqual(helpers.read_bytes(out), helpers.read_bytes(committed))
        os.remove(out)
        # independent check: every person element of A's extract, folded; each named surname once
        text = helpers.read_bytes(A_EXTRACT).decode("iso-8859-1")
        people = [html.unescape(re.sub(r"<[^>]+>", "", p)).strip()
                  for p in re.findall(r"<(?:author|editor)[^>]*>(.*?)</(?:author|editor)>", text)]
        tokens = {}
        for p in people:
            for t in set(build_queryset.fold_name(p).split()):
                tokens[t] = tokens.get(t, 0) + 1
        qs = helpers.load_json(committed)
        named = set()
        for q in qs["queries"]:
            if q["kind"] == "graph-style":
                named |= set(q["labels"]) | set(q["subject"].split(" | "))
            elif q["kind"] == "text-style":
                named |= set(q["labels"])
            elif q["unsupportedType"] in ("empty-window", "false-premise"):
                named |= set(q["subject"].split(" | "))
        self.assertGreaterEqual(len(named), 60)
        for n in named:
            self.assertIn(n, people, n)
            self.assertEqual(tokens[_fold_surname(n)], 1, n)
        folded = {build_queryset.fold_name(p) for p in people}
        for q in qs["queries"]:
            if q.get("unsupportedType") == "absent-person":
                self.assertNotIn(build_queryset.fold_name(q["subject"]), folded)
        windows = {(1996, 2009), (2010, 2029)}
        for q in qs["queries"]:
            if q["kind"] == "graph-style":
                self.assertIn((q["yearFrom"], q["yearTo"]), windows, q["id"])
                self.assertIn("between %d and %d?" % (q["yearFrom"], q["yearTo"]), q["question"])
        blob = json.dumps(qs).lower().replace("no er gold, held-out or calibration data read", "")
        for word in ("gold", "held-out", "heldout", "calibration"):
            self.assertNotIn(word, blob)


class R1ManifestsTest(unittest.TestCase):
    def test_both_validate_against_the_runner_schema(self):
        from test_manifests import validate
        for i in (D_R1, E_R1):
            self.assertEqual(validate(os.path.join(helpers.REPO, "experiments", i, "manifest.json")), (0, "OK"), i)

    def test_ids_outputs_and_retry_of_the_unrun_originals(self):
        for i, orig in ((D_R1, "p15-d-query-load"), (E_R1, "p15-e-retrieval-modes")):
            m = manifest(i)
            self.assertEqual(m["id"], i)
            self.assertEqual(m["outputDir"], "target/experiments/%s/raw-run-01" % i)
            self.assertIn(m["outputDir"], m["metricLocations"])
            self.assertEqual(m["resourceLimits"]["retryOf"], orig)
            self.assertEqual(m["region"], "us-east-1")
        self.assertEqual(manifest("p15-d-query-load")["costBoundUsd"], 3.0)  # the originals stay unchanged

    def test_query_set_and_served_run_come_from_a(self):
        d, e = manifest(D_R1), manifest(E_R1)
        for m in (d, e):
            path = os.path.join(helpers.REPO, arg(m, "--queryset"))
            self.assertEqual(hashlib.sha256(helpers.read_bytes(path)).hexdigest(), arg(m, "--queryset-sha256"))
        qs = helpers.load_json(os.path.join(helpers.REPO, arg(e, "--queryset")))
        self.assertEqual(qs["rule"], "experiment-queryset/4")
        self.assertEqual(qs["source"]["sha256"], manifest("p15-a1-hadoop-10k-r5")["resourceLimits"]["datasetObjectSha256"])
        self.assertEqual(len(qs["queries"]), e["maxTotalQueries"])
        kinds = [q["kind"] for q in qs["queries"]]
        self.assertEqual((kinds.count("graph-style"), kinds.count("text-style"), kinds.count("unsupported")), (24, 4, 8))
        self.assertEqual(arg(e, "--served-run-from"), manifest("p15-a4-loader-10k-r5-r2")["outputDir"])
        self.assertEqual(arg(e, "--vector-cap-from"), manifest("p15-a4-loader-10k-r5-r1")["outputDir"])
        self.assertEqual(arg(d, "--kinds"), "graph-style")
        self.assertEqual(arg(d, "--queryset"), arg(e, "--queryset"))

    def test_levels_caps_and_the_proposed_bound(self):
        d, e = manifest(D_R1), manifest(E_R1)
        levels = [tuple(map(int, x.split(":"))) for x in arg(d, "--levels").split(",")]
        self.assertGreaterEqual(len(levels), 4)
        self.assertEqual(sum(q for _, q in levels), d["maxTotalQueries"])
        clients = max(c for c, _ in levels)
        self.assertEqual(clients, d["resourceLimits"]["maxClients"])
        worst, budget = float(arg(d, "--worst-case-usd-per-query")), float(arg(d, "--model-budget-usd"))
        # every level keeps its clients at the audited cost: spent at the end + all reservations fit the budget
        self.assertLessEqual(d["maxTotalQueries"] * AUDITED_USD + clients * worst, budget)
        self.assertLessEqual(budget, d["costBoundUsd"])
        e_budget = float(arg(e, "--model-budget-usd"))
        self.assertLessEqual((e["maxTotalQueries"] - 1) * AUDITED_USD + worst, e_budget)
        self.assertLessEqual(e_budget, e["costBoundUsd"])
        self.assertLessEqual(d["costBoundUsd"] + e["costBoundUsd"], PROPOSED_D_PLUS_E_BOUND)
        extra = worst - AUDITED_USD  # what one worst-case settle adds over the audited cost
        d_tol = int((budget - clients * worst - d["maxTotalQueries"] * AUDITED_USD) // extra)
        e_tol = int((e_budget - worst - (e["maxTotalQueries"] - 1) * AUDITED_USD) // extra)
        self.assertEqual((d_tol, e_tol), (4, 3))
        self.assertIn("%d worst-case settles" % d_tol, d["resourceLimits"]["sizingArithmetic"])
        self.assertIn("%d worst-case settles" % e_tol, e["resourceLimits"]["sizingArithmetic"])
        for m in (d, e):
            self.assertEqual(arg(m, "--log-settle-seconds"), "60")
            self.assertNotIn("billed ledger", json.dumps(m))
        self.assertAlmostEqual(AUDITED_USD, 0.005637, places=6)
        self.assertEqual(e["resourceLimits"]["maxClients"], 1)


if __name__ == "__main__":
    unittest.main()
