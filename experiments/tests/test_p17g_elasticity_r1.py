"""P17-RD-WO-03: retry manifest p17-g-elasticity-r1 and the authentication fail-fast of
load-tests/elasticity_load.py (rule experiment-auth-fail-fast/1, experiment-elasticity-load/2).
Offline only: the command runs against the fakes (fakes/curl_elasticity, fakes/aws).

  * the r1 manifest validates against the runner schema, keeps the original's command, bounds, load
    and query set (only id, outputDir and its metricLocations entry, retryOf, retryReason,
    authFailFast, workOrder and executor differ), has an outputDir no other manifest uses, pins the
    query set and keeps every code citation of the original; the original manifest is unchanged;
  * the rule: the first 3 completed requests all 401 or 403 trip it; any other status among them,
    or a 401 later in the run, does not (unit);
  * a run on a wrong header (every call 401, or 403) stops before the burst, exits 5, journals the
    event, writes summary.json and seals the raw output, and leaks no header content (end to end).
"""

import hashlib
import json
import os
import subprocess
import time
import unittest

import helpers
import test_manifests
import test_p17g_elasticity as T

ID = "p17-g-elasticity-r1"
ORIG = "p17-g-elasticity"
MANIFEST = os.path.join(helpers.EXPERIMENTS, ID, "manifest.json")
ORIG_MANIFEST = os.path.join(helpers.EXPERIMENTS, ORIG, "manifest.json")
E = T.E
CHANGED_TOP = ("id", "outputDir", "metricLocations")
CHANGED_LIMITS = ("retryOf", "retryReason", "authFailFast", "workOrder", "executor")


def manifest():
    return helpers.load_json(MANIFEST)


# ---------------------------------------------------------------------- manifest
class RetryManifestTest(unittest.TestCase):
    def test_validates_against_the_runner_schema(self):
        self.assertEqual(test_manifests.validate(MANIFEST), (0, "OK"))

    def test_same_experiment_as_the_original_except_the_retry_fields(self):
        m, o = manifest(), helpers.load_json(ORIG_MANIFEST)
        self.assertEqual(m["command"], o["command"])
        for k in o:
            if k not in CHANGED_TOP + ("resourceLimits",):
                self.assertEqual(m[k], o[k], k)
        self.assertEqual(set(m), set(o))
        for k, v in o["resourceLimits"].items():
            if k not in CHANGED_LIMITS:
                self.assertEqual(m["resourceLimits"][k], v, k)
        self.assertEqual(set(m["resourceLimits"]) - set(o["resourceLimits"]), {"retryOf", "retryReason", "authFailFast"})
        self.assertTrue(m["resourceLimits"]["workOrder"].startswith(o["resourceLimits"]["workOrder"]))
        self.assertIn("P17-RD-WO-03", m["resourceLimits"]["workOrder"])
        self.assertEqual([x for x in m["metricLocations"] if x != m["outputDir"]],
                         [x for x in o["metricLocations"] if x != o["outputDir"]])

    def test_retry_fields(self):
        m = manifest()
        rl = m["resourceLimits"]
        self.assertEqual(m["id"], ID)
        self.assertEqual(m["outputDir"], "target/experiments/%s/raw-run-01" % ID)
        self.assertIn(m["outputDir"], m["metricLocations"])
        self.assertEqual(rl["retryOf"], ORIG)
        for fact in ("1a60680", "human-gate-experiment-p17-g-elasticity.md", "10:49:55Z", "STALE", "2026-11-21",
                     "scripts/write-api-auth-header.sh", "15,017", "HTTP 401", "11 real-query POSTs", "no model cost",
                     "Ctrl-C", "11:01:33Z", "SIGTERM", "target/experiments/p17-g-elasticity/raw-run-01", "1 task",
                     "failed attempt", "original manifest stays unchanged"):
            self.assertIn(fact, rl["retryReason"], fact)
        self.assertIn("--manifest experiments/%s/manifest.json" % ID, rl["executor"])
        self.assertIn("--approval-record docs/agent-runs/phase-17/human-gate-experiment-%s.md --execute" % ID,
                      rl["executor"])
        exe = os.path.join(helpers.REPO, m["command"][0])
        self.assertTrue(os.path.isfile(exe) and os.access(exe, os.X_OK))

    def test_output_dir_is_used_by_no_other_manifest(self):
        m = manifest()
        for d in os.listdir(helpers.EXPERIMENTS):
            p = os.path.join(helpers.EXPERIMENTS, d, "manifest.json")
            if d != ID and os.path.isfile(p):
                self.assertNotEqual(helpers.load_json(p)["outputDir"], m["outputDir"], d)
                self.assertNotEqual(helpers.load_json(p)["id"], ID, d)

    def test_query_set_is_pinned(self):
        m = manifest()
        path = os.path.join(helpers.REPO, T.arg(m, "--queryset"))
        sha = hashlib.sha256(helpers.read_bytes(path)).hexdigest()
        self.assertEqual(sha, T.arg(m, "--queryset-sha256"))
        self.assertEqual(sha, m["resourceLimits"]["querySetSha256"])
        self.assertEqual(m["resourceLimits"]["querySetFile"], T.arg(m, "--queryset"))

    def test_code_citations_hold(self):
        """The original's cited lines are checked by test_p17g_elasticity; the r1 text keeps every citation,
        and the auth rule it cites is the one in the load script."""
        text = json.dumps(manifest())
        for cite in ("QueryService.scala:252-255", "(:259-262", "(:292)", "(:711-731)", "Views.scala:20-22",
                     "IdempotencyKeys.scala:272", "QueryCommand.scala:26-73", "ServiceSettings.scala:123", "outputs.tf:33",
                     "main.tf:792-793, :862"):
            self.assertIn(cite, text)
        auth = manifest()["resourceLimits"]["authFailFast"]
        self.assertIn(E.AUTH_RULE, auth)
        self.assertEqual(E.AUTH_RULE, "experiment-auth-fail-fast/1")
        self.assertIn(E.VERSION, auth)
        self.assertEqual(E.VERSION, "experiment-elasticity-load/2")
        self.assertIn("first %d completed requests" % E.AUTH_FIRST_N, auth)
        self.assertIn("exits %d" % E.AUTH_EXIT, auth)
        self.assertEqual((E.AUTH_FIRST_N, E.AUTH_STATUSES, E.AUTH_EXIT), (3, (401, 403), 5))

    def test_original_manifest_is_unchanged_since_its_commit(self):
        p = subprocess.run(["git", "-C", helpers.REPO, "show", "1a60680:experiments/%s/manifest.json" % ORIG],
                           capture_output=True, timeout=30)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(p.stdout, helpers.read_bytes(os.path.join(helpers.REPO, "experiments", ORIG, "manifest.json")))


# ---------------------------------------------------------------------- unit: the auth rule
class _Journal(list):
    def append(self, obj):  # noqa: D401 - a list that refuses nothing
        list.append(self, obj)


class _Store:
    def __init__(self):
        self.j = {}

    def journal(self, rel):
        return self.j.setdefault(rel, _Journal())


class AuthRuleTest(unittest.TestCase):
    def feed(self, statuses):
        store = _Store()
        run = E.Run(store, E.StopRules())
        for s in statuses:
            run.record({"service": "api", "status": s, "latencyMs": 5, "phase": "baseline"})
        return run, store.j["stop-events.jsonl"]

    def test_first_three_401_or_403_trip_and_stop_all_load(self):
        for first in ([401, 401, 401], [403, 403, 403], [401, 403, 401]):
            run, ev = self.feed(first)
            self.assertTrue(run.auth_failed.is_set(), first)
            self.assertTrue(run.all_stop.is_set(), first)
            self.assertEqual(len(ev), 1)
            self.assertEqual((ev[0]["rule"], ev[0]["state"], ev[0]["firstStatuses"]), (E.AUTH_RULE, "triggered", first))

    def test_two_are_not_enough(self):
        run, ev = self.feed([401, 401])
        self.assertFalse(run.auth_failed.is_set())
        self.assertFalse(run.all_stop.is_set())
        self.assertEqual(ev, [])

    def test_any_other_status_among_the_first_three_or_a_later_401_does_not_trip(self):
        for statuses in ([200, 401, 401, 401, 401], [401, 401, 200, 401, 401, 401], [401, 0, 401], [401, 503, 403],
                         [200, 200, 200] + [401] * 10):
            run, ev = self.feed(statuses)
            self.assertFalse(run.auth_failed.is_set(), statuses)
            self.assertFalse(run.all_stop.is_set(), statuses)
            self.assertEqual(ev, [], statuses)
            self.assertEqual(len(run.auth_first), 3)

    def test_trips_once(self):
        run, ev = self.feed([401] * 8)
        self.assertEqual(len(ev), 1)
        self.assertEqual(run.auth_first, [401, 401, 401])


# ---------------------------------------------------------------------- end to end (fakes)
class AuthFailFastRunTest(unittest.TestCase):
    setUp = T.ElasticityRunTest.setUp
    tearDown = T.ElasticityRunTest.tearDown
    set = T.ElasticityRunTest.set
    run_g = T.ElasticityRunTest.run_g
    lines = T.ElasticityRunTest.lines
    rows = T.ElasticityRunTest.rows

    def r1_args(self):
        self.args = list(manifest()["command"][1:])
        for k, v in T.FAST.items():
            self.set(k, v)
        self.set("--baseline-seconds", "30")  # the rule, not the baseline's end, must stop the run

    def check_stopped(self, mode, status):
        self.r1_args()
        t0 = time.monotonic()
        r = self.run_g({"SC_FAKE_CURL_MODE": mode})
        took = time.monotonic() - t0
        self.assertEqual(r.returncode, 5, r.stdout + r.stderr)
        self.assertIn("::fail:: authentication failed", r.stderr)
        self.assertIn(E.AUTH_RULE, r.stderr)
        self.assertLess(took, 25.0)  # well before the 30 s baseline ended; no burst, no low phase
        s = self.sb.json("summary.json")
        af = s["authFailFast"]
        self.assertEqual((af["rule"], af["triggered"], af["firstStatuses"], af["exitCode"]),
                         (E.AUTH_RULE, True, [status] * 3, 5))
        self.assertEqual(s["phases"]["baseline"]["endReason"], "authentication failed")
        self.assertLess(s["phases"]["baseline"]["seconds"], 25.0)
        for ph in ("burst", "low"):
            self.assertEqual(s["phases"][ph]["startedAt"], "not recorded", ph)
        reqs = self.rows()
        self.assertTrue(reqs)
        self.assertTrue(all(x["phase"] == "baseline" for x in reqs))
        self.assertTrue(all(x["status"] == status for x in reqs))
        self.assertLessEqual(len(reqs), 8)
        self.assertLessEqual(sum(1 for x in reqs if x["kind"] == "query"), 1)  # at most the first real query
        self.assertEqual(s["queriesSent"], 1)
        self.assertEqual(self.lines("posts.log"), [])  # refused: no workflow
        ev = [e for e in s["stopRuleEvents"] if e.get("rule") == E.AUTH_RULE]
        self.assertEqual(len(ev), 1)
        self.assertEqual(ev[0]["state"], "triggered")
        self.assertEqual(self.sb.json("run-context.json")["authRule"], E.AUTH_RULE)
        self.assertEqual(self.sb.json("run-context.json")["version"], "experiment-elasticity-load/2")
        # sealed as any run: every file listed with its sha256
        with open(os.path.join(self.sb.out, "SHA256SUMS")) as f:
            sums = [l for l in f.read().splitlines() if l]
        listed = {l.split("  ", 1)[1] for l in sums}
        for rel in ("summary.json", "counters.json", "requests.jsonl", "stop-events.jsonl", "phases.jsonl"):
            self.assertIn(rel, listed)
        for l in sums:
            h, rel = l.split("  ", 1)
            self.assertEqual(hashlib.sha256(helpers.read_bytes(os.path.join(self.sb.out, rel))).hexdigest(), h)
        for b in [r.stdout, r.stderr] + [helpers.read_bytes(os.path.join(dp, n)).decode("utf-8", "replace")
                                         for root in (self.sb.out, self.sb.curl_dir)
                                         for dp, _, fs in os.walk(root) for n in fs]:
            self.assertNotIn(T.SENTINEL, b)
            self.assertNotIn("Bearer", b)

    def test_every_call_401_stops_before_the_burst_and_exits_5(self):
        self.check_stopped("auth401", 401)

    def test_every_call_403_stops_before_the_burst_and_exits_5(self):
        self.check_stopped("auth403", 403)


if __name__ == "__main__":
    unittest.main()
