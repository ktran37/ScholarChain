"""P17-RD-WO-05: derived tables and plots of experiment G (experiments/derive/derive_g.py, rule
experiment-derive-g/1). Offline only: every test builds a small raw directory of the G layout
(phases.jsonl, service-samples.jsonl, requests.jsonl, aws/*.json, summary.json, counters.json,
SHA256SUMS) in a temporary directory and runs the script on it.

  * the outputs (tasks, per-minute, latency, phases, cpu, checks, SOURCES) and nothing else; create-only,
    the raw files unchanged, the same bytes twice;
  * the phase split (a request's own phase and step), requests per minute, non-2xx and error rate;
  * nearest-rank percentiles, equal to experiments/lib/sc_summarize.py percentile;
  * the scaling marks: UTC, from/to, the run window, only Successful activities marked;
  * cpu.csv/.svg with the 60 % graph target, and skipped (with the reason) when a series is missing;
  * a failed attempt (every request 401, no burst end): error rate 1, "not recorded" rates, no mark;
  * checks.json agrees with summary.json, and a difference is reported, not adjusted;
  * refusals: an input that differs from SHA256SUMS, a timestamp without a zone, --out inside --raw.
The committed redacted copy of the real run is checked too, when it is present.
"""

import hashlib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

import helpers
import sc_summarize as S

SCRIPT = os.path.join(helpers.SCRIPTS_EXPERIMENTS, "derive", "derive_g.py")
NR = "not recorded"
OUTPUTS = ["SOURCES.json", "checks.json", "cpu.csv", "cpu.svg", "latency.svg", "per-minute.csv", "phases.csv",
           "tasks.csv", "tasks.svg"]
REAL_R1 = os.path.join(helpers.REPO, "docs", "agent-runs", "phase-17", "verification", "experiments",
                       "p17-g-elasticity-r1", "raw-run-01")
DAY = "2026-11-29T"


def load_module():
    spec = importlib.util.spec_from_file_location("derive_g_under_test", SCRIPT)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def z(hms):
    return DAY + hms + "Z"


def req(at, service, phase, step, status, latency):
    return {"at": z(at), "endedAt": z(at), "client": "c", "kind": "k", "latencyMs": latency, "modelCall": False,
            "phase": phase, "replayed": None, "route": "GET /x", "service": service, "status": status, "step": step}


def sample(at, api, graph, note="every 60 s"):
    return {"at": z(at), "api": dict(zip(("desired", "running", "pending"), api), service="services"),
            "graph": dict(zip(("desired", "running", "pending"), graph), service="graph"), "note": note, "readError": False}


def activity(start, to, status):
    return {"ServiceNamespace": "ecs", "ScalableDimension": "ecs:service:DesiredCount", "StartTime": start,
            "EndTime": start, "Description": "Setting desired count to %d." % to, "StatusCode": status, "Cause": "alarm"}


def cw_result(label, values, reverse=False):
    ts = ["2026-11-29T04:00:00-06:00", "2026-11-29T04:01:00-06:00", "2026-11-29T04:02:00-06:00"]
    vs = list(values)
    if reverse:  # CloudWatch returns the newest point first
        ts, vs = ts[::-1], vs[::-1]
    return {"Id": label.replace(" ", "").lower(), "Label": label, "Timestamps": ts, "Values": vs, "StatusCode": "Complete"}


def cw_query(label):
    name, metric, stat = label.split(" ")
    return {"Id": label.replace(" ", "").lower(), "Label": label,
            "MetricStat": {"Metric": {"Namespace": "AWS/ECS", "MetricName": metric,
                                      "Dimensions": [{"Name": "ClusterName", "Value": "c"},
                                                     {"Name": "ServiceName", "Value": name}]},
                           "Period": 60, "Stat": stat}}


CPU = {"services CPUUtilization Average": [1.5, 20.0, 35.25], "services CPUUtilization Maximum": [2.0, 30.0, 50.0],
       "graph CPUUtilization Average": [0.5, 45.0, 61.0], "graph CPUUtilization Maximum": [1.0, 55.0, 70.0]}


def good_run():
    phases = [{"at": z("10:00:00.000"), "event": "start", "phase": "baseline", "plannedSeconds": 120.0},
              {"at": z("10:02:00.000"), "event": "end", "phase": "baseline", "reason": "planned duration", "seconds": 120.0},
              {"at": z("10:02:00.000"), "event": "start", "phase": "burst", "plannedSeconds": 120.0},
              {"at": z("10:02:00.500"), "event": "graph step", "phase": "burst", "clients": 2, "plannedSeconds": 60.0},
              {"at": z("10:03:00.500"), "event": "graph step", "phase": "burst", "clients": 4, "plannedSeconds": 60.0},
              {"at": z("10:04:00.000"), "event": "end", "phase": "burst", "reason": "planned duration", "seconds": 120.0},
              {"at": z("10:04:00.000"), "event": "start", "phase": "low", "plannedSeconds": 120.0},
              {"at": z("10:06:00.000"), "event": "end", "phase": "low", "reason": "planned duration", "seconds": 120.0},
              {"at": z("10:06:00.000"), "event": "start", "phase": "collection", "plannedSeconds": 60.0}]
    reqs = [req("10:00:10.000", "api", "baseline", None, 200, 100), req("10:00:40.000", "api", "baseline", None, 200, 200),
            req("10:01:10.000", "api", "baseline", None, 200, 300), req("10:01:40.000", "api", "baseline", None, 200, 400),
            req("10:00:20.000", "graph", "baseline", None, 200, 50), req("10:01:20.000", "graph", "baseline", None, 200, 60),
            req("10:02:00.200", "api", "burst", None, 200, 5)]
    reqs += [req("10:02:%02d.000" % (1 + i), "api", "burst", 2, 202 if i == 3 else 200, i + 1) for i in range(20)]
    reqs += [req("10:02:%02d.000" % (30 + i), "graph", "burst", 2, 503 if i == 4 else (0 if i == 5 else 200), 10 * (i + 1))
             for i in range(10)]
    reqs += [req("10:03:%02d.000" % (10 + i), "graph", "burst", 4, 429 if i == 2 else 200, 30) for i in range(5)]
    reqs += [req("10:05:00.000", "api", "low", None, 200, 70), req("10:05:30.000", "api", "low", None, 200, 80),
             req("10:05:10.000", "graph", "low", None, 200, 40)]
    samples = [sample("10:00:00.500", (1, 1, 0), (1, 1, 0), "baseline start"), sample("10:01:00.500", (1, 1, 0), (1, 1, 0)),
               sample("10:02:00.500", (1, 1, 0), (1, 1, 0)), sample("10:03:00.500", (1, 1, 0), (1, 1, 0)),
               sample("10:03:30.000", (3, 1, 2), (1, 1, 0)), sample("10:04:00.500", (3, 3, 0), (1, 1, 0)),
               sample("10:05:00.500", (3, 3, 0), (1, 1, 0)), sample("10:05:30.500", (2, 2, 0), (1, 1, 0)),
               sample("10:06:00.500", (2, 2, 0), (1, 1, 0)),
               sample("10:07:00.000", (2, 2, 0), (1, 1, 0), "after the collection wait")]
    api_acts = [activity("2026-11-20T04:00:00.000000-06:00", 1, "Successful"),   # outside the run window
                activity("2026-11-29T04:05:20.000000-06:00", 2, "Successful"),
                activity("2026-11-29T04:05:00.000000-06:00", 2, "Failed"),
                activity("2026-11-29T04:03:20.000000-06:00", 3, "Successful")]
    events = [("2026-11-29T10:03:20+00:00", 1, 3, "Successful"), ("2026-11-29T10:05:00+00:00", 3, 2, "Failed"),
              ("2026-11-29T10:05:20+00:00", 3, 2, "Successful")]
    return {"phases": phases, "requests": reqs, "samples": samples, "apiActs": api_acts, "graphActs": [],
            "events": {"api": events, "graph": []}, "cpu": dict(CPU), "seconds": {"baseline": 120.0, "burst": 120.0, "low": 120.0}}


def failed_run():
    phases = [{"at": z("10:00:00.000"), "event": "start", "phase": "baseline", "plannedSeconds": 120.0},
              {"at": z("10:02:00.000"), "event": "end", "phase": "baseline", "reason": "planned duration", "seconds": 120.0},
              {"at": z("10:02:00.000"), "event": "start", "phase": "burst", "plannedSeconds": 120.0},
              {"at": z("10:02:00.500"), "event": "graph step", "phase": "burst", "clients": 2, "plannedSeconds": 60.0}]
    reqs = [req("10:00:10.000", "api", "baseline", None, 401, 90), req("10:00:20.000", "graph", "baseline", None, 401, 30),
            req("10:01:20.000", "graph", "baseline", None, 401, 31)]
    reqs += [req("10:02:%02d.000" % (1 + i), "graph", "burst", 2, 401, 20 + i) for i in range(12)]
    reqs += [req("10:02:40.000", "api", "burst", 2, 401, 95)]
    samples = [sample("10:00:00.500", (1, 1, 0), (1, 1, 0), "baseline start"), sample("10:01:00.500", (1, 1, 0), (1, 1, 0)),
               sample("10:03:00.000", (1, 1, 0), (1, 1, 0), "after the collection wait")]
    return {"phases": phases, "requests": reqs, "samples": samples,
            "apiActs": [activity("2026-11-21T21:05:32.191000-06:00", 3, "Successful")], "graphActs": [],
            "events": {"api": [], "graph": []}, "cpu": dict(CPU), "seconds": {"baseline": 120.0, "burst": NR}}


def summary_of(run):
    """summary.json the way the load records it (group_stats: the request's own phase and step;
    sc_summarize.latency_stats), so the derived numbers must agree with it."""
    reqs, phases = run["requests"], {}
    for ph, secs in run["seconds"].items():
        phases[ph] = {}
        for svc in ("api", "graph"):
            rows = [r for r in reqs if r["phase"] == ph and r["service"] == svc]
            counts = {}
            for r in rows:
                counts[str(r["status"])] = counts.get(str(r["status"]), 0) + 1
            phases[ph][svc] = {"requests": len(rows), "latencyMs": S.latency_stats([r["latencyMs"] for r in rows]),
                               "ratePerMinute": len(rows) * 60.0 / secs if secs != NR else NR,
                               "statusCounts": dict(sorted(counts.items())),
                               "fraction5xxOrNoAnswer": (sum(1 for r in rows if r["status"] == 0 or 500 <= r["status"] <= 599)
                                                         / len(rows)) if rows else NR,
                               "fraction429": (sum(1 for r in rows if r["status"] == 429) / len(rows)) if rows else NR}
    steps = []
    for c in sorted({r["step"] for r in reqs if r["step"] is not None}):
        rows = [r for r in reqs if r["phase"] == "burst" and r["service"] == "graph" and r["step"] == c]
        steps.append({"clients": c, "requests": len(rows), "latencyMs": S.latency_stats([r["latencyMs"] for r in rows])})
    services = {svc: {"scaling": {"events": [{"startTimeUtc": t, "from": f, "to": to, "statusCode": st, "kind": "x"}
                                            for t, f, to, st in run["events"][svc]]}} for svc in ("api", "graph")}
    return {"schema": "experiment-g-summary-v1", "phases": phases, "burstGraphSteps": steps, "services": services}


def write_raw(root, run, summary=None, cpu=True, sums=True):
    os.makedirs(os.path.join(root, "aws"))

    def put(rel, text):
        with open(os.path.join(root, *rel.split("/")), "w") as f:
            f.write(text)

    def lines(xs):
        return "".join(json.dumps(x, sort_keys=True) + "\n" for x in xs)

    put("phases.jsonl", lines(run["phases"]))
    put("requests.jsonl", lines(run["requests"]))
    put("service-samples.jsonl", lines(run["samples"]))
    put("aws/api-scaling-activities.json", json.dumps({"ScalingActivities": run["apiActs"]}))
    put("aws/graph-scaling-activities.json", json.dumps({"ScalingActivities": run["graphActs"]}))
    if cpu:
        res = [cw_result(k, v, reverse=k.startswith("graph CPUUtilization Average")) for k, v in sorted(run["cpu"].items())]
        res.append({"Id": "graphtasksx", "Label": "graph LiveTaskCount Maximum", "Timestamps": [], "Values": [],
                    "StatusCode": "Complete"})
        put("aws/cloudwatch-metrics.json", json.dumps({"MetricDataResults": res, "Messages": []}))
        put("aws-calls.jsonl", lines([{"operation": "describe-services", "args": ["--cluster", "c"]},
                                      {"operation": "get-metric-data",
                                       "args": ["--metric-data-queries", json.dumps([cw_query(k) for k in sorted(CPU)]),
                                                "--start-time", "x"]}]))
    put("summary.json", json.dumps(summary if summary is not None else summary_of(run), indent=2))
    put("counters.json", json.dumps({"requestsSent": len(run["requests"])}))
    if sums:
        write_sums(root)
    return root


def write_sums(root):
    out = []
    for d, _, files in os.walk(root):
        for n in files:
            if n != "SHA256SUMS":
                p = os.path.join(d, n)
                out.append("%s  %s" % (hashlib.sha256(helpers.read_bytes(p)).hexdigest(), os.path.relpath(p, root)))
    with open(os.path.join(root, "SHA256SUMS"), "w") as f:
        f.write("\n".join(sorted(out, key=lambda x: x.split("  ", 1)[1])) + "\n")


def csv_rows(path):
    text = helpers.read_bytes(path).decode().splitlines()
    head = text[0].split(",")
    return [dict(zip(head, x.split(","))) for x in text[1:]]


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="sc-derive-g-")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def derive(self, raw, out_name="derived", extra=()):
        out = os.path.join(self.tmp, out_name)
        p = subprocess.run([sys.executable, "-I", SCRIPT, "--raw", raw, "--out", out] + list(extra),
                           capture_output=True, text=True, timeout=120)
        return p, out

    def good(self, **kw):
        return write_raw(os.path.join(self.tmp, "raw"), good_run(), **kw)

    def phase_row(self, out, phase, service, step=""):
        rows = [r for r in csv_rows(os.path.join(out, "phases.csv"))
                if r["phase"] == phase and r["service"] == service and r["graphStepClients"] == str(step)]
        self.assertEqual(len(rows), 1, (phase, service, step))
        return rows[0]


class OutputsTest(Base):
    def test_every_output_create_only_raw_unchanged_and_same_bytes_twice(self):
        raw = self.good()
        before = {n: helpers.read_bytes(os.path.join(raw, n)) for n in os.listdir(raw) if n != "aws"}
        p, out = self.derive(raw)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(sorted(os.listdir(out)), OUTPUTS)
        self.assertEqual({n: helpers.read_bytes(os.path.join(raw, n)) for n in before}, before)
        src = helpers.load_json(os.path.join(out, "SOURCES.json"))
        self.assertEqual(src["rule"], "experiment-derive-g/1")
        self.assertEqual(src["rawSha256Sums"], "verified for every input used")
        self.assertEqual(src["outputs"], OUTPUTS)
        for name, h in src["rawInputsSha256"].items():
            self.assertEqual(hashlib.sha256(helpers.read_bytes(os.path.join(raw, *name.split("/")))).hexdigest(), h)
        self.assertEqual(src["sourcesPerOutput"]["phases.csv"], ["requests.jsonl", "phases.jsonl"])
        self.assertEqual(src["sourcesPerOutput"]["per-minute.csv"], ["requests.jsonl"])
        self.assertIn("aws/cloudwatch-metrics.json", src["sourcesPerOutput"]["cpu.csv"])
        self.assertIn("aws/api-scaling-activities.json", src["sourcesPerOutput"]["tasks.csv"])
        self.assertEqual(src["runRecord"]["status"], NR)
        again, out2 = self.derive(raw, "derived-2")
        self.assertEqual(again.returncode, 0, again.stderr)
        for n in OUTPUTS:
            self.assertEqual(helpers.read_bytes(os.path.join(out, n)), helpers.read_bytes(os.path.join(out2, n)), n)
        refused, _ = self.derive(raw)  # a non-empty --out is refused
        self.assertNotEqual(refused.returncode, 0)
        for n in OUTPUTS[2:]:
            if n.endswith(".svg"):
                self.assertTrue(helpers.read_bytes(os.path.join(out, n)).startswith(b"<svg "), n)

    def test_run_record_status_is_carried(self):
        raw = self.good()
        rec = os.path.join(self.tmp, "run-record.json")
        with open(rec, "w") as f:
            json.dump({"status": "FAILED", "exitCode": 4, "outputDir": raw}, f)
        p, out = self.derive(raw, extra=["--run-record", rec])
        self.assertEqual(p.returncode, 0, p.stderr)
        rr = helpers.load_json(os.path.join(out, "SOURCES.json"))["runRecord"]
        self.assertEqual((rr["status"], rr["exitCode"]), ("FAILED", 4))


class PhaseSplitTest(Base):
    def test_phases_steps_rates_and_errors(self):
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        rows = csv_rows(os.path.join(out, "phases.csv"))
        self.assertEqual([(r["phase"], r["graphStepClients"], r["service"]) for r in rows],
                         [(ph, "", s) for ph in ("baseline", "burst", "low", "collection") for s in ("api", "graph")]
                         + [("burst", c, s) for c in ("2", "4") for s in ("api", "graph")])
        b = self.phase_row(out, "baseline", "api")
        self.assertEqual((b["requests"], b["requestsPerMinute"], b["p50Ms"], b["p95Ms"], b["p99Ms"]),
                         ("4", "2.0", "200", "400", "400"))
        self.assertEqual((b["seconds"], b["startedAt"], b["endedAt"]), ("120.0", z("10:00:00.000"), z("10:02:00.000")))
        ba = self.phase_row(out, "burst", "api")  # 20 step requests and the one sent before the first step
        self.assertEqual((ba["requests"], ba["requestsPerMinute"], ba["non2xx"], ba["errorRate"]), ("21", "10.5", "0", "0.0"))
        g = self.phase_row(out, "burst", "graph")  # one 503, one status 0 (no answer), one 429
        self.assertEqual((g["requests"], g["non2xx"], g["errorRate"], g["status429"], g["status5xxOrNoAnswer"]),
                         ("15", "3", "0.2", "1", "2"))
        s2 = self.phase_row(out, "burst", "api", 2)
        self.assertEqual((s2["requests"], s2["seconds"], s2["requestsPerMinute"]), ("20", "60.0", "20.0"))
        s4 = self.phase_row(out, "burst", "graph", 4)
        self.assertEqual((s4["requests"], s4["seconds"], s4["endedAt"]), ("5", "59.5", z("10:04:00.000")))
        self.assertAlmostEqual(float(s4["requestsPerMinute"]), 5 * 60 / 59.5)
        self.assertEqual(self.phase_row(out, "burst", "api", 4)["requests"], "0")
        lo = self.phase_row(out, "low", "graph")
        self.assertEqual((lo["requests"], lo["requestsPerMinute"]), ("1", "0.5"))
        c = self.phase_row(out, "collection", "api")
        self.assertEqual((c["requests"], c["requestsPerMinute"], c["p95Ms"], c["endedAt"], c["errorRate"]), ("0", NR, NR, NR, NR))
        cnt = helpers.load_json(os.path.join(out, "SOURCES.json"))["counters"]
        self.assertEqual(cnt["burstRequestsWithoutStep"], {"api": 1, "graph": 0})
        self.assertEqual(cnt["requestsRead"], 45)

    def test_per_minute_every_minute_with_zero_rows(self):
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        rows = csv_rows(os.path.join(out, "per-minute.csv"))
        self.assertEqual([r["minute"] for r in rows[::2]], [z("10:0%d:00" % m) for m in range(6)])
        by = {(r["minute"], r["service"]): r for r in rows}
        a0 = by[(z("10:00:00"), "api")]
        self.assertEqual((a0["requests"], a0["p50Ms"], a0["p95Ms"], a0["non2xx"], a0["ecsService"]), ("2", "100", "200", "0", "services"))
        g2 = by[(z("10:02:00"), "graph")]
        self.assertEqual((g2["requests"], g2["non2xx"], g2["p50Ms"], g2["p95Ms"]), ("10", "2", "50", "100"))
        z4 = by[(z("10:04:00"), "api")]
        self.assertEqual((z4["requests"], z4["p50Ms"], z4["p95Ms"], z4["non2xx"]), ("0", "", "", "0"))
        self.assertEqual(by[(z("10:03:00"), "graph")]["non2xx"], "1")
        svg = helpers.read_bytes(os.path.join(out, "latency.svg")).decode()
        for t in ("Latency per minute, api service services", "Latency per minute, graph service graph",
                  "Requests started per minute", "Non-2xx responses per minute", "burst start", "low start"):
            self.assertIn(t, svg)


class PercentileTest(Base):
    def test_nearest_rank_equals_the_summary_rule(self):
        m = load_module()
        for xs in ([5], [1, 2], list(range(1, 21)), [9, 1, 7, 3, 3, 8, 2], list(range(100, 0, -3)), [0.5, 2, 1.25]):
            for q in (50, 95, 99):
                self.assertEqual(m.percentile(xs, q), S.percentile(xs, q), (xs, q))
        self.assertEqual([m.percentile(list(range(1, 21)), q) for q in (50, 95, 99)], [10, 19, 20])
        self.assertEqual(m.percentile([], 50), NR)
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        s2 = self.phase_row(out, "burst", "api", 2)  # latencies 1..20
        self.assertEqual((s2["p50Ms"], s2["p95Ms"], s2["p99Ms"]), ("10", "19", "20"))
        g2 = self.phase_row(out, "burst", "graph", 2)  # latencies 10..100
        self.assertEqual((g2["p50Ms"], g2["p95Ms"], g2["p99Ms"]), ("50", "100", "100"))


class ScalingMarksTest(Base):
    def test_marks_are_utc_successful_and_inside_the_run_window(self):
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        acts = [r for r in csv_rows(os.path.join(out, "tasks.csv")) if r["kind"] == "scaling-activity"]
        self.assertEqual([(r["at"], r["atRaw"], r["fromDesired"], r["toDesired"], r["statusCode"], r["inRunWindow"],
                           r["marked"], r["phase"]) for r in acts],
                         [("2026-11-20T10:00:00.000000Z", "2026-11-20T04:00:00.000000-06:00", NR, "1", "Successful",
                           "False", "False", "before the run"),
                          ("2026-11-29T10:03:20.000000Z", "2026-11-29T04:03:20.000000-06:00", "1", "3", "Successful",
                           "True", "True", "burst"),
                          ("2026-11-29T10:05:00.000000Z", "2026-11-29T04:05:00.000000-06:00", "3", "2", "Failed",
                           "True", "False", "low"),
                          ("2026-11-29T10:05:20.000000Z", "2026-11-29T04:05:20.000000-06:00", "3", "2", "Successful",
                           "True", "True", "low")])
        samples = [r for r in csv_rows(os.path.join(out, "tasks.csv")) if r["kind"] == "sample"]
        self.assertEqual(len(samples), 20)
        s = [r for r in samples if r["service"] == "api" and r["at"] == z("10:03:30.000")][0]
        self.assertEqual((s["desired"], s["running"], s["pending"], s["phase"], s["ecsService"]), ("3", "1", "2", "burst", "services"))
        self.assertEqual([r["phase"] for r in samples if r["service"] == "graph"][-1], "collection")
        svg = helpers.read_bytes(os.path.join(out, "tasks.svg")).decode()
        self.assertIn("1-&gt;3 10:03:20Z", svg)
        self.assertIn("3-&gt;2 10:05:20Z", svg)
        self.assertNotIn("10:05:00Z", svg)  # the Failed activity is not marked
        self.assertEqual(svg.count('stroke="#d62728" stroke-width="1.6"'), 2)
        self.assertIn("red: 2 Successful scaling activities", svg)
        self.assertIn("red: 0 Successful scaling activities", svg)  # the graph panel
        marks = helpers.load_json(os.path.join(out, "SOURCES.json"))["scalingMarks"]
        self.assertEqual(marks["api"]["marked"], [{"at": "2026-11-29T10:03:20.000000Z", "from": 1, "to": 3},
                                                  {"at": "2026-11-29T10:05:20.000000Z", "from": 3, "to": 2}])
        self.assertEqual(marks["api"]["outsideRunWindow"], ["2026-11-20T10:00:00.000000Z"])
        self.assertEqual(marks["api"]["notSuccessfulInWindow"], ["2026-11-29T10:05:00.000000Z"])
        self.assertEqual(marks["graph"]["activities"], 0)


class CpuTest(Base):
    def test_cpu_rows_in_utc_with_the_graph_target_line(self):
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        rows = csv_rows(os.path.join(out, "cpu.csv"))
        self.assertEqual(len(rows), 12)
        g = [(r["at"], r["atRaw"], r["cpuPercent"]) for r in rows if r["service"] == "graph" and r["stat"] == "Average"]
        self.assertEqual(g, [(z("10:00:00"), "2026-11-29T04:00:00-06:00", "0.5"), (z("10:01:00"), "2026-11-29T04:01:00-06:00", "45.0"),
                             (z("10:02:00"), "2026-11-29T04:02:00-06:00", "61.0")])
        self.assertEqual({r["ecsService"] for r in rows if r["service"] == "api"}, {"services"})
        svg = helpers.read_bytes(os.path.join(out, "cpu.svg")).decode()
        self.assertIn("graph target 60 %", svg)
        self.assertIn("api (services) Average", svg)
        cpu = helpers.load_json(os.path.join(out, "SOURCES.json"))["cpu"]
        self.assertTrue(cpu["written"])
        self.assertEqual(cpu["graphCpuTargetPercent"], 60)
        self.assertIn("course.tfvars:46", cpu["graphCpuTargetSource"])
        self.assertEqual(cpu["series"]["graph CPUUtilization Average"]["periodSeconds"], 60)
        self.assertEqual(cpu["series"]["graph CPUUtilization Average"]["namespace"], "AWS/ECS")

    def test_target_line_value_is_the_terraform_value(self):
        tfvars = os.path.join(helpers.REPO, "infra", "terraform", "envs", "course", "course.tfvars")
        with open(tfvars) as f:
            line46 = f.read().splitlines()[45]
        self.assertEqual(line46.split("=")[0].strip(), "graph_cpu_target_percent")
        self.assertEqual(int(line46.split("=")[1].strip()), load_module().GRAPH_CPU_TARGET_PERCENT)

    def test_cpu_skipped_with_the_reason_when_a_series_is_missing(self):
        run = good_run()
        del run["cpu"]["graph CPUUtilization Average"]
        raw = write_raw(os.path.join(self.tmp, "raw"), run)
        p, out = self.derive(raw)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(sorted(os.listdir(out)), [n for n in OUTPUTS if not n.startswith("cpu.")])
        cpu = helpers.load_json(os.path.join(out, "SOURCES.json"))["cpu"]
        self.assertFalse(cpu["written"])
        self.assertIn("graph CPUUtilization Average", cpu["reason"])
        self.assertIn("::skipped:: cpu.csv, cpu.svg:", p.stdout)

    def test_cpu_skipped_when_the_metrics_file_is_absent(self):
        p, out = self.derive(self.good(cpu=False))
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertNotIn("cpu.csv", os.listdir(out))
        self.assertEqual(helpers.load_json(os.path.join(out, "SOURCES.json"))["cpu"]["reason"],
                         "aws/cloudwatch-metrics.json is absent")


class FailedAttemptTest(Base):
    def test_every_request_401_no_burst_end_and_no_mark(self):
        raw = write_raw(os.path.join(self.tmp, "raw"), failed_run())
        p, out = self.derive(raw)
        self.assertEqual(p.returncode, 0, p.stderr)
        self.assertEqual(sorted(os.listdir(out)), OUTPUTS)
        rows = csv_rows(os.path.join(out, "phases.csv"))
        self.assertEqual({r["errorRate"] for r in rows}, {"1.0"})
        self.assertTrue(all(r["non2xx"] == r["requests"] for r in rows))
        bg = self.phase_row(out, "burst", "graph")
        self.assertEqual((bg["requests"], bg["requestsPerMinute"], bg["seconds"], bg["endedAt"]), ("12", NR, NR, NR))
        st = self.phase_row(out, "burst", "graph", 2)
        self.assertEqual((st["seconds"], st["requestsPerMinute"], st["secondsSource"]),
                         (NR, NR, "no burst end event in phases.jsonl"))
        self.assertEqual(self.phase_row(out, "baseline", "graph")["requestsPerMinute"], "1.0")
        self.assertTrue(all(r["non2xx"] == r["requests"] for r in csv_rows(os.path.join(out, "per-minute.csv"))))
        marks = helpers.load_json(os.path.join(out, "SOURCES.json"))["scalingMarks"]
        self.assertEqual(marks["api"]["marked"], [])
        self.assertEqual(marks["api"]["outsideRunWindow"], ["2026-11-22T03:05:32.191000Z"])
        svg = helpers.read_bytes(os.path.join(out, "tasks.svg")).decode()
        self.assertNotIn('stroke="#d62728" stroke-width="1.6"', svg)
        checks = helpers.load_json(os.path.join(out, "checks.json"))
        self.assertEqual(checks["differCount"], 0, checks["differences"])


class ChecksTest(Base):
    def test_derived_numbers_agree_with_the_recorded_summary(self):
        p, out = self.derive(self.good())
        self.assertEqual(p.returncode, 0, p.stderr)
        c = helpers.load_json(os.path.join(out, "checks.json"))
        self.assertEqual((c["differCount"], c["differences"]), (0, []))
        whats = {x["what"]: x for x in c["comparisons"]}
        self.assertEqual(whats["phases.burst.api.latencyMs.p95"]["derived"], 19)
        self.assertEqual(whats["burstGraphSteps.2.requests"]["recorded"], 10)
        self.assertEqual(whats["counters.requestsSent"]["derived"], 45)
        ev = whats["services.api.scaling.events (in the run window)"]
        self.assertEqual([(e["at"], e["from"], e["to"]) for e in ev["derived"]],
                         [("2026-11-29T10:03:20.000000Z", 1, 3), ("2026-11-29T10:05:00.000000Z", 3, 2),
                          ("2026-11-29T10:05:20.000000Z", 3, 2)])
        self.assertEqual(ev["derived"], ev["recorded"])
        self.assertIn("::checks:: %d agree, 0 differ" % len(c["comparisons"]), p.stdout)

    def test_a_difference_is_reported_and_neither_side_is_adjusted(self):
        run = good_run()
        summ = summary_of(run)
        summ["phases"]["burst"]["api"]["latencyMs"]["p95"] = 999
        summ["phases"]["low"]["graph"]["ratePerMinute"] = 0.6  # derived 0.5: outside the 0.01 tolerance
        raw = write_raw(os.path.join(self.tmp, "raw"), run, summary=summ)
        p, out = self.derive(raw)
        self.assertEqual(p.returncode, 0, p.stderr)
        c = helpers.load_json(os.path.join(out, "checks.json"))
        self.assertEqual(c["differences"], ["phases.burst.api.latencyMs.p95", "phases.low.graph.ratePerMinute"])
        self.assertIn("::differs:: phases.burst.api.latencyMs.p95: derived 19, recorded 999", p.stdout)
        self.assertEqual(self.phase_row(out, "burst", "api")["p95Ms"], "19")
        self.assertEqual(helpers.load_json(os.path.join(raw, "summary.json"))["phases"]["burst"]["api"]["latencyMs"]["p95"], 999)


class RefusalTest(Base):
    def test_an_input_that_differs_from_the_raw_sums_is_refused(self):
        raw = self.good()
        with open(os.path.join(raw, "requests.jsonl"), "a") as f:
            f.write(json.dumps(req("10:05:40.000", "api", "low", None, 200, 1)) + "\n")
        p, out = self.derive(raw)
        self.assertNotEqual(p.returncode, 0)
        self.assertIn("differs from the raw SHA256SUMS", p.stderr)
        self.assertFalse(os.path.exists(out) and os.listdir(out))

    def test_a_timestamp_without_a_zone_is_refused(self):
        run = good_run()
        run["requests"][0]["at"] = DAY + "10:00:10.000"
        p, out = self.derive(write_raw(os.path.join(self.tmp, "raw"), run))
        self.assertEqual(p.returncode, 2, p.stderr)
        self.assertIn("without a zone", p.stderr)
        self.assertFalse(os.path.exists(out) and os.listdir(out))

    def test_out_inside_raw_is_refused(self):
        raw = self.good()
        p = subprocess.run([sys.executable, "-I", SCRIPT, "--raw", raw, "--out", os.path.join(raw, "derived")],
                           capture_output=True, text=True, timeout=60)
        self.assertNotEqual(p.returncode, 0)
        self.assertIn("--out is inside --raw", p.stderr)
        self.assertFalse(os.path.exists(os.path.join(raw, "derived")))


@unittest.skipUnless(os.path.isfile(os.path.join(REAL_R1, "requests.jsonl")), "the committed redacted copy of r1 is absent")
class RealRunTest(Base):
    """The run's own records (P17-RD-WO-05 item 2): aws/api-scaling-activities.json and summary.json."""

    def test_r1_marks_and_burst_numbers(self):
        p, out = self.derive(REAL_R1)
        self.assertEqual(p.returncode, 0, p.stderr)
        marks = helpers.load_json(os.path.join(out, "SOURCES.json"))["scalingMarks"]
        self.assertEqual([(m["at"][:19] + "Z", m["from"], m["to"]) for m in marks["api"]["marked"]],
                         [(z("11:34:38"), 1, 3), (z("11:56:26"), 3, 2), (z("11:59:26"), 2, 1)])
        self.assertEqual(marks["graph"]["marked"], [])
        api, graph = self.phase_row(out, "burst", "api"), self.phase_row(out, "burst", "graph")
        self.assertEqual(round(float(api["requestsPerMinute"]), 1), 246.7)
        self.assertEqual(api["p95Ms"], "248")
        self.assertEqual((graph["requests"], graph["p95Ms"]), ("12823", "403"))
        self.assertEqual(helpers.load_json(os.path.join(out, "checks.json"))["differCount"], 0)


if __name__ == "__main__":
    unittest.main()
