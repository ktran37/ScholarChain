"""P17-RD-WO-01: Experiment G (p17-g-elasticity, load-tests/elasticity_load.py). Offline only: the
command runs against the fakes (fakes/curl_elasticity, fakes/aws); no AWS, no network, no model.

  * caps hold exactly: 12 real queries, the cost gate (worst-case settles), refusals before any
    request (clients, query plan, cost bound, wall clock, query set sha256);
  * replays and reads are never queries; the replay guard (one replay in flight, the first
    unconfirmed replay stops replays and is charged from the standing reservation);
  * pacing ceilings (unit, fake clock and threads; and in a run);
  * each stop rule (unit thresholds; 5xx, 429 and p95 in runs: the burst ends early);
  * the auth header file's content never reaches any output;
  * the manifest validates against the runner schema, its arithmetic and its code citations;
  * the scaling-event window filter per service.
"""

import datetime
import hashlib
import importlib.util
import json
import os
import re
import subprocess
import sys
import threading
import unittest

import helpers
from helpers import Sandbox
import test_manifests

ID = "p17-g-elasticity"
MANIFEST = os.path.join(helpers.EXPERIMENTS, ID, "manifest.json")
LOAD = os.path.join(helpers.SCRIPTS_ROOT, "load-tests", "elasticity_load.py")
FAKE_CURL = os.path.join(helpers.FAKES, "curl_elasticity")
GRAPH_SUFFIX = "targetgroup/scholarchain-course-graph/0123456789abcdef"
SENTINEL = "SENTINEL-p17g-" + "7" * 24

_spec = importlib.util.spec_from_file_location("elasticity_load", LOAD)
E = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(E)


def manifest():
    return helpers.load_json(MANIFEST)


def arg(m, flag):
    c = m["command"]
    return c[c.index(flag) + 1] if flag in c else None


class FakeClock:
    def __init__(self):
        self.t = 0.0

    def __call__(self):
        return self.t


# ---------------------------------------------------------------------- unit: pacing
class PacerTest(unittest.TestCase):
    def test_slots_are_at_least_one_interval_apart_and_the_60s_ceiling_holds(self):
        clk = FakeClock()
        p = E.Pacer(0.25, clock=clk)
        slots = []
        while True:
            s = p.reserve(deadline=600.0)
            if s is None:
                break
            slots.append(s)
            clk.t += 0.01  # callers arrive faster than the rate
        self.assertTrue(all(b - a >= 0.25 - 1e-9 for a, b in zip(slots, slots[1:])))
        for start in range(0, 540, 7):
            n = sum(1 for s in slots if start <= s < start + 60)
            self.assertLessEqual(n, 241)  # 240 per minute + 1
        self.assertEqual(len(slots), 2400)  # 600 s x 4 per second

    def test_a_missed_slot_is_not_made_up(self):
        clk = FakeClock()
        p = E.Pacer(1.0, clock=clk)
        self.assertEqual(p.reserve(100), 0.0)
        clk.t = 10.0  # a long request: 9 slots missed
        self.assertEqual(p.reserve(100), 10.0)
        self.assertEqual(p.reserve(100), 11.0)  # not 10.0 again: no catch-up burst

    def test_deadline_and_stop_event(self):
        clk = FakeClock()
        p = E.Pacer(1.0, clock=clk)
        self.assertEqual(p.reserve(1.5), 0.0)
        self.assertEqual(p.reserve(1.5), 1.0)
        self.assertIsNone(p.reserve(1.5))  # the slot at 2.0 is past the deadline
        stop = threading.Event()
        stop.set()
        self.assertFalse(E.Pacer(10.0).wait(10 ** 9, stop))

    def test_threads_sharing_one_pacer_never_pass_the_ceiling(self):
        p = E.Pacer(0.02)
        got, lock = [], threading.Lock()
        orig = p.reserve

        def rec(deadline):
            s = orig(deadline)
            if s is not None:
                with lock:
                    got.append(s)
            return s

        p.reserve = rec
        never = threading.Event()
        dl = E.time.monotonic() + 0.6
        ts = [threading.Thread(target=lambda: [None for _ in iter(lambda: p.wait(dl, never), False)]) for _ in range(8)]
        for t in ts:
            t.start()
        for t in ts:
            t.join()
        got.sort()
        self.assertLessEqual(len(got), int(0.6 / 0.02) + 1)
        self.assertTrue(all(b - a >= 0.02 - 1e-9 for a, b in zip(got, got[1:])))


# ---------------------------------------------------------------------- unit: cost gate, replay guard
class CostGateTest(unittest.TestCase):
    def test_all_worst_case_settles_send_four_and_never_pass_the_budget(self):
        g = E.CostGate(0.60, 0.11)
        self.assertTrue(g.hold_replay_reserve())
        sent = 0
        while g.reserve():
            sent += 1
            g.settle(0.11)
        self.assertEqual(sent, 4)
        self.assertAlmostEqual(g.charge_replay_reserve(), 0.11)
        self.assertEqual(g.charge_replay_reserve(), 0.0)  # charged once only
        self.assertLessEqual(g.spent, 0.60 + 1e-9)
        self.assertAlmostEqual(g.spent, 0.55)

    def test_cheap_queries_all_twelve_fit(self):
        g = E.CostGate(0.60, 0.11)
        g.hold_replay_reserve()
        sent = 0
        for _ in range(12):
            if g.reserve():
                sent += 1
                g.settle(0.0056)
        self.assertEqual(sent, 12)
        g.release_replay_reserve()
        self.assertAlmostEqual(g.reserved, 0.0)

    def test_replay_classification(self):
        marked = "HTTP/2 200\r\nIdempotency-Replayed: true\r\n"
        lower = "HTTP/2 200\r\nidempotency-replayed: TRUE\r\n"
        self.assertTrue(E.replay_confirmed(200, marked))
        self.assertTrue(E.replay_confirmed(200, lower))
        self.assertFalse(E.replay_confirmed(200, "HTTP/2 200\r\n"))
        self.assertFalse(E.replay_confirmed(503, marked))
        self.assertTrue(E.replay_may_have_run(200, "HTTP/2 200\r\n"))   # 2xx without the header
        self.assertTrue(E.replay_may_have_run(202, "HTTP/2 202\r\n"))
        self.assertTrue(E.replay_may_have_run(503, ""))
        self.assertTrue(E.replay_may_have_run(0, ""))                  # no answer
        for s in (400, 401, 403, 409, 422, 429):
            self.assertFalse(E.replay_may_have_run(s, ""))            # refused before any workflow
        self.assertFalse(E.replay_may_have_run(200, marked))


# ---------------------------------------------------------------------- unit: stop rules
class StopRulesTest(unittest.TestCase):
    def rules(self, **kw):
        a = dict(window=60, min_requests=20, max_5xx=0.05, max_429=0.20, p95_ms=5000, p95_hold=120)
        a.update(kw)
        return E.StopRules(**a)

    def fill(self, r, service, n, status=200, latency=100, t0=0.0, dt=0.5):
        for i in range(n):
            r.observe(service, t0 + i * dt, status, latency)

    def test_5xx_above_5_percent_triggers_exactly_above_the_threshold(self):
        r = self.rules()
        self.fill(r, "graph", 95)
        self.fill(r, "graph", 5, status=503, t0=48)
        self.assertEqual(r.evaluate(55), [])  # 5 of 100 = 5 %: not above
        r.observe("graph", 55, 0, 10000)      # status 0 (no answer) counts with 5xx: 6 of 101
        ev = r.evaluate(55.5)
        self.assertEqual([(e["rule"], e["service"], e["state"]) for e in ev], [("5xx", "graph", "triggered")])
        self.assertEqual(r.evaluate(56), [])  # a transition is reported once

    def test_429_above_20_percent(self):
        r = self.rules()
        self.fill(r, "api", 80)
        self.fill(r, "api", 20, status=429, t0=40)
        self.assertEqual(r.evaluate(55), [])  # 20 %
        r.observe("api", 55, 429, 10)
        self.assertEqual([(e["rule"], e["state"]) for e in r.evaluate(55)], [("429", "triggered")])

    def test_old_requests_leave_the_window_and_the_rule_clears(self):
        r = self.rules()
        self.fill(r, "api", 30, status=500, t0=0, dt=1)
        self.assertEqual([e["rule"] for e in r.evaluate(30)], ["5xx"])
        self.fill(r, "api", 30, status=200, t0=95, dt=1)  # 0..29 are older than 60 s at t=125
        ev = r.evaluate(125)
        self.assertEqual([(e["rule"], e["state"]) for e in ev], [("5xx", "cleared")])

    def test_minimum_requests(self):
        r = self.rules()
        self.fill(r, "api", 19, status=500)
        self.assertEqual(r.evaluate(10), [])
        r.observe("api", 10, 500, 1)
        self.assertEqual([e["rule"] for e in r.evaluate(10)], ["5xx"])

    def test_p95_above_5s_must_hold_120s(self):
        r = self.rules()
        t = 0.0
        fired = None
        while t <= 200:
            r.observe("graph", t, 200, 6000)
            for e in r.evaluate(t):
                if e["rule"] == "p95" and e["state"] == "triggered":
                    fired = fired if fired is not None else t
            t += 1.0
        # the window first holds 20 requests at t=19; held 120 s from there
        self.assertEqual(fired, 139.0)

    def test_p95_hold_resets_on_a_dip(self):
        r = self.rules(p95_hold=10)
        for t in range(0, 30):
            r.observe("api", float(t), 200, 6000)
        self.assertEqual(r.evaluate(25), [])  # held 0 s
        for t in range(25, 90):
            r.observe("api", float(t), 200, 10)  # the slow ones leave the window by t=89
        self.assertEqual([e for e in r.evaluate(89) if e["rule"] == "p95"], [])
        for t in range(90, 160):
            r.observe("api", float(t), 200, 6000)
        self.assertEqual([e for e in r.evaluate(150) if e["rule"] == "p95"], [])  # above again: the hold restarts
        self.assertEqual([e["state"] for e in r.evaluate(160) if e["rule"] == "p95"], ["triggered"])


# ---------------------------------------------------------------------- unit: helpers
class HelpersTest(unittest.TestCase):
    def test_routes_and_services(self):
        self.assertEqual(E.route_of("GET", "/v1/graph/nodes/orcid%3A1/neighbors?limit=5"),
                         "GET /v1/graph/nodes/{nodeId}/neighbors")
        self.assertEqual(E.route_of("GET", "/v1/graph/nodes/orcid%3A1"), "GET /v1/graph/nodes/{nodeId}")
        self.assertEqual(E.route_of("GET", "/v1/evidence/ev-1"), "GET /v1/evidence/{evidenceId}")
        self.assertEqual(E.route_of("GET", "/v1/explain/qry-1"), "GET /v1/explain/{queryId}")
        self.assertEqual(E.route_of("POST", "/v1/query"), "POST /v1/query")
        self.assertEqual(E.enc("orcid:0000-0001-5024-6613"), "orcid%3A0000-0001-5024-6613")

    def test_ids_from_an_answer(self):
        rec = {"answer": {"claims": [{"evidenceIds": ["e1", "e2"]}, {"evidenceIds": ["e3"]}],
                          "answer": {"researchers": [{"researcherId": "orcid:1"}, {"researcherId": ""}]}},
               "evidence": {"graphEvidence": [{"evidenceId": "g1"}]}}
        self.assertEqual(E.ids_from_query(rec), (["e1", "e2", "e3"], ["orcid:1"]))
        rec["answer"]["claims"] = []
        self.assertEqual(E.ids_from_query(rec)[0], ["g1"])

    def test_target_group_split_keeps_series_apart(self):
        q = E.metric_queries({"ecs_cluster_name": "scholarchain-course", "ecs_service_name": "services",
                              "graph_service_name": "graph"})
        ids = [x["Id"] for x in q]
        self.assertEqual(len(ids), len(set(ids)))
        self.assertTrue(all(re.match(r"^[a-z][A-Za-z0-9_]*$", i) for i in ids))
        doc = {"MetricDataResults": [
            {"Id": "albrptx", "Label": "AWS/ApplicationELB app/scholarchain-course-alb/1 targetgroup/scholarchain-course-svc/a RequestCountPerTarget",
             "Timestamps": ["2026-11-29T10:01:00Z", "2026-11-29T10:00:00Z"], "Values": [250.0, 90.0], "StatusCode": "Complete"},
            {"Id": "albrptx", "Label": "AWS/ApplicationELB app/scholarchain-course-alb/0 targetgroup/scholarchain-course-svc/old RequestCountPerTarget",
             "Timestamps": [], "Values": [], "StatusCode": "Complete"},
            {"Id": "albrptx", "Label": "AWS/ApplicationELB app/scholarchain-course-alb/1 %s RequestCountPerTarget" % GRAPH_SUFFIX,
             "Timestamps": ["2026-11-29T10:00:00Z"], "Values": [1500.0], "StatusCode": "Complete"},
            {"Id": "graphcpuavgx", "Label": "graph CPUUtilization Average", "Timestamps": ["t"], "Values": [71.5]},
            {"Id": "npcpux", "Label": "AWS/Neptune x CPUUtilization", "Timestamps": ["t"], "Values": [9.0]}]}
        out = E.split_metrics(doc, q, GRAPH_SUFFIX)
        self.assertEqual(out["albrptx"]["api"]["max"], 250.0)
        self.assertEqual(len(out["albrptx"]["api"]["series"]), 2)
        self.assertEqual(out["albrptx"]["api"]["series"][0]["points"][0], ["2026-11-29T10:00:00Z", 90.0])
        self.assertEqual(out["albrptx"]["graph"]["max"], 1500.0)
        self.assertEqual(out["graphcpuavgx"]["graph"]["max"], 71.5)
        self.assertEqual(out["npcpux"]["all"]["max"], 9.0)

    def test_stop_rules_spec(self):
        good = "window=60,eval=1,min=20,max5xx=0.05,max429=0.20,p95ms=5000,p95hold=120"
        self.assertEqual(E.parse_stop_rules(good)["min"], 20)
        for bad in ("window=60", good + ",window=1", good.replace("min=20", "min=x"), good.replace("eval=1", "eval=0"),
                    good + ",extra=1"):
            with self.assertRaises(E.ExperimentError):
                E.parse_stop_rules(bad)


# ---------------------------------------------------------------------- manifest
class ManifestTest(unittest.TestCase):
    def test_validates_against_the_runner_schema(self):
        self.assertEqual(test_manifests.validate(MANIFEST), (0, "OK"))

    def test_bounds_of_the_work_order(self):
        m = manifest()
        self.assertEqual(m["id"], ID)
        self.assertEqual(m["costBoundUsd"], 0.75)
        self.assertEqual(m["wallClockBoundSeconds"], 2700)
        self.assertEqual(m["maxTotalQueries"], 12)
        self.assertEqual(m["resourceLimits"]["maxClients"], 13)
        self.assertEqual(m["region"], "us-east-1")
        self.assertEqual(m["outputDir"], "target/experiments/%s/raw-run-01" % ID)
        self.assertIn(m["outputDir"], m["metricLocations"])
        exe = os.path.join(helpers.REPO, m["command"][0])
        self.assertTrue(os.path.isfile(exe) and os.access(exe, os.X_OK))
        others = [d for d in os.listdir(helpers.EXPERIMENTS) if d != ID and
                  os.path.isfile(os.path.join(helpers.EXPERIMENTS, d, "manifest.json"))]
        for d in others:  # a new outputDir, used by no other manifest
            self.assertNotEqual(helpers.load_json(os.path.join(helpers.EXPERIMENTS, d, "manifest.json"))["outputDir"],
                                m["outputDir"], d)

    def test_arguments_agree_with_the_bounds(self):
        m = manifest()
        n = lambda f: float(arg(m, f))  # noqa: E731
        self.assertEqual(int(n("--baseline-queries")) + int(n("--burst-queries")), m["maxTotalQueries"])
        steps = [tuple(map(float, s.split(":"))) for s in arg(m, "--graph-steps").split(",")]
        self.assertEqual([int(c) for c, _ in steps], [2, 4, 8])
        self.assertEqual(sum(s for _, s in steps), n("--burst-seconds"))
        self.assertEqual(int(n("--api-threads-burst")) + max(int(c) for c, _ in steps) + 1, m["resourceLimits"]["maxClients"])
        phases = sum(n(f) for f in ("--baseline-seconds", "--burst-seconds", "--low-seconds", "--collect-after-seconds",
                                    "--collect-reserve-seconds"))
        self.assertLessEqual(phases, m["wallClockBoundSeconds"])
        self.assertEqual((n("--baseline-seconds"), n("--burst-seconds"), n("--low-seconds"), n("--collect-after-seconds")),
                         (180, 600, 1200, 300))
        self.assertEqual((n("--api-rpm-baseline"), n("--api-rpm-burst"), n("--api-rpm-low")), (6, 240, 10))
        self.assertEqual((n("--graph-max-rps"), n("--graph-low-max-rps"), n("--neighbors-limit")), (40, 1, 5))
        self.assertEqual(n("--worst-case-usd-per-query"), 0.11)
        self.assertEqual(n("--model-budget-usd"), 0.60)
        self.assertLessEqual(n("--model-budget-usd") + 0.15, m["costBoundUsd"] + 1e-9)  # model + AWS bound (plan 2.2)
        st = E.parse_stop_rules(arg(m, "--stop-rules"))
        self.assertEqual(st, {"window": 60.0, "eval": 1.0, "min": 20, "max5xx": 0.05, "max429": 0.20, "p95ms": 5000.0,
                              "p95hold": 120.0})
        self.assertEqual(arg(m, "--read-profile"), "scholarchain-readonly")
        self.assertEqual(arg(m, "--known-node"), "orcid:0000-0001-5024-6613")

    def test_query_set_is_pinned_and_rebuilds_byte_for_byte(self):
        m = manifest()
        path = os.path.join(helpers.REPO, arg(m, "--queryset"))
        sha = hashlib.sha256(helpers.read_bytes(path)).hexdigest()
        self.assertEqual(sha, arg(m, "--queryset-sha256"))
        self.assertEqual(sha, m["resourceLimits"]["querySetSha256"])
        p = subprocess.run([sys.executable, os.path.join(helpers.EXPERIMENTS, ID, "build_queryset.py")],
                           capture_output=True, timeout=60)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(hashlib.sha256(p.stdout).hexdigest(), sha)
        qs = helpers.load_json(path)
        self.assertEqual(len(qs["queries"]), 12)
        self.assertEqual(qs["queries"][0]["subjectId"], "orcid:0000-0001-5024-6613")
        self.assertEqual(qs["queries"][0]["question"], "Who are the coauthors of Randal E. Bryant between 1996 and 2009?")
        self.assertEqual(len({q["subjectId"] for q in qs["queries"]}), 12)
        for q in qs["queries"][1:]:
            self.assertTrue(q["nameUniqueInRun"])
            self.assertGreaterEqual(q["coauthors1996to2009"], 4)
        for k in ("researchers", "coauthoredWith"):
            src = qs["source"][k]
            self.assertEqual(hashlib.sha256(helpers.read_bytes(os.path.join(helpers.REPO, src["path"]))).hexdigest(),
                             src["sha256"])
            self.assertIn(src["sha256"], m["resourceLimits"]["querySetRule"])

    def test_code_citations_in_the_manifest_hold(self):
        """The replay check cites file:line; each cited line still says what the manifest relies on."""
        svc = os.path.join(helpers.REPO, "modules/services/src/main/scala/org/scholarchain/services")

        def line(path, n):
            with open(path, encoding="utf-8") as f:
                return f.read().splitlines()[n - 1]

        qsvc = os.path.join(svc, "app/QueryService.scala")
        self.assertIn("digest = cmd.digest(routeId)", line(qsvc, 252))
        self.assertIn("withKey(cmd, principal, routeId, digest, k", line(qsvc, 255))
        self.assertIn("is decided before it and never needs one", line(qsvc, 262))
        self.assertIn("IdempotencyDecision.Replay(rec)) => replay(rec, p)", line(qsvc, 292))
        self.assertIn("never starts a second workflow", line(qsvc, 711))
        self.assertIn('withHeader("Idempotency-Replayed", "true")', line(os.path.join(svc, "api/Views.scala"), 22))
        self.assertIn('withHeader("Idempotency-Replayed", "true")', line(os.path.join(svc, "api/Views.scala"), 36))
        self.assertIn("def digest(routeId", line(os.path.join(svc, "app/QueryCommand.scala"), 73))
        self.assertIn("never includes a header", line(os.path.join(svc, "app/QueryCommand.scala"), 28))
        self.assertIn("idempotencyTtlSeconds: Long = 24L * 3600", line(os.path.join(svc, "app/ServiceSettings.scala"), 123))
        self.assertIn("r.requestDigest == requestDigest => IdempotencyDecision.Replay(r)", line(os.path.join(
            helpers.REPO, "modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/IdempotencyKeys.scala"), 272))
        rt = os.path.join(helpers.REPO, "infra/terraform/modules/runtime/main.tf")
        self.assertIn("cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id", line(rt, 862))
        self.assertIn('"Managed-CachingDisabled"', line(rt, 793))
        self.assertIn('output "graph_target_group_arn_suffix"',
                      line(os.path.join(helpers.REPO, "infra/terraform/envs/course/outputs.tf"), 33))
        text = json.dumps(manifest())
        for cite in ("QueryService.scala:252-255", "(:259-262", "(:292)", "(:711-731)", "Views.scala:20-22",
                     "IdempotencyKeys.scala:272", "QueryCommand.scala:26-73", "ServiceSettings.scala:123", "outputs.tf:33",
                     "main.tf:792-793, :862"):
            self.assertIn(cite, text)


# ---------------------------------------------------------------------- end to end (fakes)
def _local(seconds):
    t = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return t.astimezone(datetime.timezone(datetime.timedelta(hours=-6))).isoformat(timespec="microseconds")


def _act(service, t, to):
    return {"ActivityId": "a-%s-%s" % (service, to), "ServiceNamespace": "ecs",
            "ResourceId": "service/scholarchain-course/%s" % service, "ScalableDimension": "ecs:service:DesiredCount",
            "Description": "Setting desired count to %d." % to, "Cause": "monitor alarm TargetTracking", "StartTime": t,
            "EndTime": t, "StatusCode": "Successful"}


FAST = {"--baseline-seconds": "1", "--burst-seconds": "6", "--low-seconds": "1.5", "--collect-after-seconds": "0.3",
        "--collect-reserve-seconds": "0", "--api-rpm-baseline": "120", "--api-rpm-burst": "600", "--api-rpm-low": "120",
        "--graph-rpm-baseline": "120", "--graph-steps": "2:2,4:2,8:2", "--graph-max-rps": "15", "--graph-low-max-rps": "4",
        "--sample-seconds": "0.5", "--stop-rules": "window=60,eval=0.1,min=20,max5xx=0.05,max429=0.20,p95ms=5000,p95hold=120"}


class ElasticityRunTest(unittest.TestCase):
    def setUp(self):
        self.sb = Sandbox(ID, max_queries=12, max_clients=13, wall=3600, cost=0.75)
        with open(self.sb.header, "w") as f:
            f.write("Authorization: Bearer %s\n" % SENTINEL)
        os.chmod(self.sb.header, 0o600)
        tf = dict(helpers.TF_OUTPUTS, graph_service_name="graph", graph_target_group_arn_suffix=GRAPH_SUFFIX)
        with open(self.sb.tf_file, "w") as f:
            json.dump(tf, f)
        self.sb.aws("ecs.describe-services.json", {"services": [
            {"serviceName": "services", "desiredCount": 1, "runningCount": 1, "pendingCount": 0},
            {"serviceName": "graph", "desiredCount": 1, "runningCount": 1, "pendingCount": 0}]})
        self.sb.aws("ecs.describe-services.4.json", {"services": [
            {"serviceName": "services", "desiredCount": 3, "runningCount": 2, "pendingCount": 1},
            {"serviceName": "graph", "desiredCount": 2, "runningCount": 2, "pendingCount": 0}]})
        self.sb.aws("cloudwatch.get-metric-data.json", {"MetricDataResults": [
            {"Id": "apitasksx", "Label": "services LiveTaskCount Maximum", "Timestamps": ["2026-11-29T10:00:00Z"],
             "Values": [3.0], "StatusCode": "Complete"},
            {"Id": "albp95x", "Label": "AWS/ApplicationELB app/scholarchain-course-alb/1 %s TargetResponseTime p95" % GRAPH_SUFFIX,
             "Timestamps": ["2026-11-29T10:00:00Z"], "Values": [0.12], "StatusCode": "Complete"}], "Messages": []})
        self.sb.aws("application-autoscaling.describe-scaling-activities.1.json", {"ScalingActivities": [
            _act("services", _local(4), 3), _act("services", _local(8), 1), _act("services", _local(-60), 2),
            _act("services", "2026-11-21T11:56:00.000000-06:00", 3)]})
        self.sb.aws("application-autoscaling.describe-scaling-activities.2.json", {"ScalingActivities": [
            _act("graph", _local(5), 2)]})
        self.sb.aws("logs.filter-log-events.json", {"events": [{"timestamp": 1, "message": json.dumps(
            {"event": "model_call", "modelId": "claude-haiku-5-5", "estimatedCostUsd": 0.002, "outcome": "OK"})}]})
        self.args = list(manifest()["command"][1:])
        for k, v in FAST.items():
            self.set(k, v)

    def tearDown(self):
        self.sb.close()

    def set(self, flag, value):
        self.args[self.args.index(flag) + 1] = value

    def run_g(self, env=None):
        e = {"SC_EXPERIMENT_CURL_BIN": FAKE_CURL}
        e.update(env or {})
        return self.sb.run("load-tests/elasticity_load.py", self.args, e, timeout=180)

    def lines(self, name):
        p = os.path.join(self.sb.curl_dir, name)
        return helpers.read_jsonl(p) if os.path.exists(p) else []

    def rows(self, rel="requests.jsonl"):
        return helpers.read_jsonl(os.path.join(self.sb.out, rel))

    def test_full_run_caps_replays_pacing_scaling_window_and_no_token(self):
        r = self.run_g()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.sb.json("summary.json")
        c = self.sb.json("counters.json")
        # caps hold exactly: 12 real queries, each with a new key; replays and reads never counted
        posts = self.lines("posts.log")
        self.assertEqual(len(posts), 12)
        self.assertEqual(len({p["key"] for p in posts}), 12)
        self.assertEqual(c["totalQueries"], 12)
        self.assertEqual(s["queriesSent"], 12)
        replays = self.lines("replays.log")
        self.assertGreater(len(replays), 0)
        self.assertTrue(all(x["sameBody"] for x in replays))  # byte-for-byte original body: never a 409
        self.assertEqual(s["replays"]["sent"], len(replays))
        self.assertEqual(s["replays"]["confirmed"], len(replays))
        self.assertEqual(s["replays"]["unconfirmed"], 0)
        self.assertEqual(s["replays"]["queryIdMismatch"], 0)
        self.assertEqual(c["replaysSent"], len(replays))
        reqs = self.rows()
        self.assertEqual(sum(1 for x in reqs if x["modelCall"]), 12)
        self.assertEqual(sum(1 for x in reqs if x["kind"] == "replay"), len(replays))
        self.assertTrue(all(x["replayed"] is True for x in reqs if x["kind"] == "replay"))
        self.assertTrue(all(not x["modelCall"] for x in reqs if x["kind"] != "query"))
        self.assertEqual(sum(1 for x in reqs if x["route"] == "POST /v1/query"), 12 + len(replays))
        # every line names phase, route, service, status, latency and the model flag
        for x in reqs:
            for k in ("at", "phase", "route", "service", "status", "latencyMs", "modelCall"):
                self.assertIn(k, x)
        self.assertEqual({x["service"] for x in reqs}, {"api", "graph"})
        self.assertTrue(all(x["service"] == "graph" for x in reqs if x["route"].startswith("GET /v1/graph/")))
        self.assertTrue(any("neighbors?limit=5" in x["path"] for x in self.lines("calls.log")))
        self.assertTrue(any(x["path"] == "/v1/graph/nodes/orcid%3A0000-0001-5024-6613" for x in self.lines("calls.log")))
        self.assertEqual([q["phase"] for q in self.rows("queries.jsonl")][:1], ["baseline"])
        self.assertTrue(all(q["phase"] == "burst" for q in self.rows("queries.jsonl")[1:]))
        # the cost gate settled at the explain counters (2000 in, 400 out)
        self.assertAlmostEqual(s["modelCostUsdEstimate"], 12 * (2000 * 0.10 + 400 * 0.50) / 1e6, places=9)
        self.assertEqual(s["modelCostUsdFromCallLog"], 0.002)
        # pacing ceilings in the run: API load threads at most 600/min in the burst, graph at most 15/s
        def starts(sel):
            return sorted(datetime.datetime.strptime(x["at"], "%Y-%m-%dT%H:%M:%S.%fZ").timestamp() for x in sel)
        api_burst = starts([x for x in reqs if x["phase"] == "burst" and x["client"].startswith("api-")])
        self.assertLessEqual(len(api_burst), 6 * 10 + 1)
        g = starts([x for x in reqs if x["phase"] == "burst" and x["service"] == "graph"])
        self.assertGreater(len(g), 10)
        for i, t in enumerate(g):
            self.assertLessEqual(sum(1 for u in g[i:] if u < t + 1.0), 15 + 2)
        self.assertEqual(sorted({x["step"] for x in reqs if x["phase"] == "burst" and x["service"] == "graph"}), [2, 4, 8])
        self.assertEqual([st["clients"] for st in s["burstGraphSteps"]], [2, 4, 8])
        # phases, samples of both services, per-phase statistics
        ph = [(p["phase"], p["event"]) for p in self.rows("phases.jsonl")]
        self.assertEqual([p for p in ph if p[1] in ("start", "end")],
                         [("baseline", "start"), ("baseline", "end"), ("burst", "start"), ("burst", "end"),
                          ("low", "start"), ("low", "end"), ("collection", "start")])
        for p in ("baseline", "burst", "low"):
            for svc in ("api", "graph"):
                st = s["phases"][p][svc]
                self.assertGreater(st["requests"], 0, (p, svc))
                for k in ("p50", "p95", "p99"):
                    self.assertIn(k, st["latencyMs"])
        self.assertEqual(s["phases"]["burst"]["endReason"], "planned duration")
        self.assertEqual(s["stopRuleEvents"], [])
        samples = self.rows("service-samples.jsonl")
        self.assertGreaterEqual(len(samples), 6)
        self.assertTrue(all(isinstance(x["api"]["desired"], int) and isinstance(x["graph"]["desired"], int) for x in samples))
        self.assertEqual([(t["desired"], t["running"]) for t in s["services"]["api"]["sampleTransitions"]], [(1, 1), (3, 2)])
        self.assertEqual([t["desired"] for t in s["services"]["graph"]["sampleTransitions"]], [1, 2])
        self.assertEqual(s["services"]["api"]["baseline"]["desired"], 1)
        # scaling-event window filter, per service: an earlier run's activity and a pre-baseline one are excluded
        api_sc, graph_sc = s["services"]["api"]["scaling"], s["services"]["graph"]["scaling"]
        self.assertEqual((api_sc["scaleOut"], api_sc["scaleIn"]), (1, 1))
        self.assertEqual((api_sc["excludedOutsideWindow"], api_sc["preBaselineExcluded"]), (1, 1))
        self.assertEqual([(e["kind"], e["from"], e["to"]) for e in api_sc["events"]], [("scale-out", 1, 3), ("scale-in", 3, 1)])
        self.assertTrue(all(e["startTimeUtc"].endswith("+00:00") for e in api_sc["events"]))
        self.assertEqual((graph_sc["scaleOut"], graph_sc["scaleIn"]), (1, 0))
        calls = self.sb.aws_calls()
        acts = [x for x in calls if x["operation"] == "describe-scaling-activities"]
        self.assertEqual([x["argv"][x["argv"].index("--resource-id") + 1] for x in acts],
                         ["service/scholarchain-course/services", "service/scholarchain-course/graph"])
        self.assertTrue(all(x["profile"] == "scholarchain-readonly" for x in calls))
        self.assertTrue(all((x["service"], x["operation"]) in helpers_read_allow() for x in calls))
        ds = [x for x in calls if x["operation"] == "describe-services"][0]["argv"]
        self.assertEqual(ds[ds.index("--services") + 1: ds.index("--services") + 3], ["services", "graph"])
        cw = s["collected"]["metrics"]
        self.assertEqual(cw["apitasksx"]["api"]["max"], 3.0)
        self.assertEqual(cw["albp95x"]["graph"]["max"], 0.12)
        gmd = [x for x in calls if x["operation"] == "get-metric-data"][0]["argv"]
        mdq = json.loads(gmd[gmd.index("--metric-data-queries") + 1])
        exprs = " ".join(q.get("Expression", "") for q in mdq)
        for metric in ("RequestCountPerTarget", "RequestCount", "TargetResponseTime", "HTTPCode_Target_5XX_Count"):
            self.assertIn('{AWS/ApplicationELB,LoadBalancer,TargetGroup} MetricName="%s"' % metric, exprs)
        stats = {q["MetricStat"]["Metric"]["MetricName"] + "/" + q["MetricStat"]["Metric"]["Dimensions"][1]["Value"]
                 for q in mdq if "MetricStat" in q}
        for want in ("CPUUtilization/services", "CPUUtilization/graph", "LiveTaskCount/services", "LiveTaskCount/graph"):
            self.assertIn(want, stats)
        # raw results immutable: read-only files, SHA256SUMS over all of them
        sums = helpers.read_bytes(os.path.join(self.sb.out, "SHA256SUMS")).decode().splitlines()
        listed = {l.split("  ", 1)[1] for l in sums}
        for dirpath, _, files in os.walk(self.sb.out):
            for name in files:
                full = os.path.join(dirpath, name)
                self.assertEqual(os.stat(full).st_mode & 0o222, 0, full)
                rel = os.path.relpath(full, self.sb.out)
                if rel != "SHA256SUMS":
                    self.assertIn(rel, listed)
        for l in sums:
            h, rel = l.split("  ", 1)
            self.assertEqual(hashlib.sha256(helpers.read_bytes(os.path.join(self.sb.out, rel))).hexdigest(), h)
        # the auth header file's content is in no output: raw files, stdout, stderr, fake logs
        blobs = [r.stdout, r.stderr]
        for root in (self.sb.out, self.sb.curl_dir):
            for dirpath, _, files in os.walk(root):
                for name in files:
                    blobs.append(helpers.read_bytes(os.path.join(dirpath, name)).decode("utf-8", "replace"))
        blobs.append(helpers.read_bytes(self.sb.env["SC_FAKE_AWS_LOG"]).decode())
        for b in blobs:
            self.assertNotIn(SENTINEL, b)
            self.assertNotIn("Bearer", b)
        ctx = self.sb.json("run-context.json")
        self.assertEqual(ctx["version"], "experiment-elasticity-load/2")  # /2: P17-RD-WO-03 auth fail-fast
        self.assertEqual(ctx["busiestConcurrentClients"], 13)

    def test_refusals_before_any_request(self):
        cases = [({"SC_EXPERIMENT_MAX_CLIENTS": "12"}, None, 2),
                 ({"SC_EXPERIMENT_MAX_TOTAL_QUERIES": "11"}, None, 2),
                 ({"SC_EXPERIMENT_COST_BOUND_USD": "0.5"}, None, 2),
                 ({"SC_EXPERIMENT_WALL_CLOCK_SECONDS": "5"}, None, 2),
                 ({}, ("--queryset-sha256", "0" * 64), 3),
                 ({}, ("--graph-steps", "2:2,4:2,8:1"), 2),
                 ({}, ("--model-budget-usd", "0.2"), 2)]
        orig = list(self.args)
        for env, flag, code in cases:
            self.args = list(orig)
            if flag:
                self.set(*flag)
            r = self.run_g(env)
            self.assertEqual(r.returncode, code, (env, flag, r.stderr))
            self.assertEqual(self.lines("calls.log"), [], (env, flag))
            self.assertEqual(self.sb.aws_calls(), [], (env, flag))

    def test_cost_gate_settles_at_the_worst_case_without_explain(self):
        r = self.run_g({"SC_FAKE_CURL_MODE": "explain403"})
        self.assertEqual(r.returncode, 0, r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(len(self.lines("posts.log")), 4)  # 0, 0.11, 0.22, 0.33 spent; the fifth would need 0.66
        self.assertEqual(self.sb.json("counters.json")["totalQueries"], 4)
        self.assertAlmostEqual(s["modelCostUsdEstimate"], 0.44)
        self.assertLessEqual(s["modelCostUsdEstimate"], 0.60)
        self.assertEqual(s["queryStop"], "model budget")
        self.assertEqual(s["queriesSettledAtWorstCase"], 4)

    def test_unmarked_replay_stops_replays_is_charged_and_is_not_a_query(self):
        # a slow replay keeps the replay permit busy while the other 3 API threads reach replay slots; the
        # baseline's single API thread reaches no replay slot at 30 per minute, so the first replay is in the burst
        self.set("--api-rpm-baseline", "30")
        r = self.run_g({"SC_FAKE_CURL_MODE": "unmarked,replayslow", "SC_FAKE_CURL_SLEEP_MS": "700"})
        self.assertEqual(r.returncode, 0, r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(len(self.lines("replays.log")), 1)  # one in flight at most, then no more replays
        self.assertEqual(s["replays"]["unconfirmed"], 1)
        self.assertEqual(s["replays"]["possibleWorkflowsFromReplays"], 1)
        self.assertAlmostEqual(s["replays"]["chargedUsd"], 0.11)
        self.assertTrue(s["replays"]["replaysStopped"])
        self.assertEqual(len(self.lines("posts.log")), 12)
        self.assertEqual(self.sb.json("counters.json")["totalQueries"], 12)
        self.assertEqual(self.sb.json("counters.json")["possibleWorkflowsFromReplays"], 1)
        self.assertAlmostEqual(s["modelCostUsdEstimate"], 0.11 + 12 * 0.0004, places=9)
        ev = self.rows("replay-events.jsonl")
        self.assertEqual(len(ev), 1)
        self.assertTrue(ev[0]["workflowMayHaveRun"])
        self.assertEqual([x["modelCallPossible"] for x in self.rows() if x["kind"] == "replay"], [True])
        # the API rate continues with reads after the replays stopped
        burst_api = [x for x in self.rows() if x["phase"] == "burst" and x["client"].startswith("api-")]
        self.assertGreater(len(burst_api), 20)

    def test_replay_503_is_charged_once_and_stops_replays(self):
        r = self.run_g({"SC_FAKE_CURL_MODE": "replay503"})
        self.assertEqual(r.returncode, 0, r.stderr)
        s = self.sb.json("summary.json")
        self.assertEqual(len(self.lines("replays.log")), 1)
        self.assertAlmostEqual(s["replays"]["chargedUsd"], 0.11)

    def assert_burst_ended_by(self, rule, service="graph"):
        s = self.sb.json("summary.json")
        trig = [e for e in s["stopRuleEvents"] if e["state"] == "triggered"]
        self.assertTrue(trig, s["stopRuleEvents"])
        self.assertEqual((trig[0]["rule"], trig[0]["service"], trig[0]["phase"]), (rule, service, "burst"))
        self.assertIn("burst ended early", trig[0]["action"])
        self.assertTrue(trig[0]["at"].endswith("Z"))
        self.assertEqual(s["phases"]["burst"]["endReason"], "stop rule")
        self.assertLess(s["phases"]["burst"]["seconds"], 6.0)
        self.assertGreater(s["phases"]["low"]["seconds"], 1.0)  # the run went on to the low phase
        self.assertLess(len(self.lines("posts.log")), 12)        # no real query after the burst ended
        self.assertTrue(all(q["phase"] in ("baseline", "burst") for q in self.rows("queries.jsonl")))

    def test_stop_rule_5xx_ends_the_burst(self):
        # slow real queries put the query client behind its schedule, so it must re-check the burst's end itself
        r = self.run_g({"SC_FAKE_CURL_MODE": "graph503,queryslow", "SC_FAKE_CURL_SLEEP_MS": "1000"})
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assert_burst_ended_by("5xx")

    def test_stop_rule_429_ends_the_burst(self):
        r = self.run_g({"SC_FAKE_CURL_MODE": "graph429"})
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assert_burst_ended_by("429")

    def test_stop_rule_p95_ends_the_burst(self):
        self.set("--stop-rules", "window=60,eval=0.1,min=10,max5xx=0.05,max429=0.20,p95ms=150,p95hold=1")
        r = self.run_g({"SC_FAKE_CURL_MODE": "graphslow", "SC_FAKE_CURL_SLEEP_MS": "300"})
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assert_burst_ended_by("p95")
        trig = [e for e in self.sb.json("summary.json")["stopRuleEvents"] if e["state"] == "triggered"][0]
        self.assertGreaterEqual(trig["heldSeconds"], 1.0)
        self.assertGreater(trig["p95Ms"], 150)


def helpers_read_allow():
    sys.path.insert(0, helpers.LIB)
    import sc_tools
    return sc_tools.READ_ALLOW


if __name__ == "__main__":
    unittest.main()
