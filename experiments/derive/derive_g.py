#!/usr/bin/env python3
"""Derived tables and plots of experiment G, elasticity (owner: experiment-engineer; rule
experiment-derive-g/1, P17-RD-WO-05). Offline; standard library only; hand-written SVG (the chart
style of derive_tables.py). Reads only the raw directory given and writes only into a NEW --out
directory (create-only; never inside --raw). The same inputs give the same bytes (no clock, no
absolute path). Every number is computed from the raw files; nothing is adjusted.

Usage: python3 -I experiments/derive/derive_g.py --raw <outputDir of one G run> --out <new dir>
       [--run-record target/experiments/<id>/<UTC>/run-record.json]

Inputs (raw-relative; each checked against the raw SHA256SUMS when it exists, exit 1 on a mismatch):
  phases.jsonl, service-samples.jsonl, requests.jsonl                 required
  aws/api-scaling-activities.json, aws/graph-scaling-activities.json   optional ("not recorded")
  aws/cloudwatch-metrics.json, aws-calls.jsonl                         optional (cpu.csv/.svg)
  summary.json, counters.json                                          optional (checks.json)

Writes:
  tasks.csv        one row per service sample (kind "sample": desired, running, pending) and per
                   scaling activity of the raw file (kind "scaling-activity": toDesired from the
                   Description, fromDesired from the previous in-window activity seeded by the first
                   sample's desired count, statusCode, inRunWindow, marked); the phase at that time
  tasks.svg        desired and running tasks over time, one panel per service; phase boundaries and
                   graph steps (grey), each Successful scaling activity inside the run window (red)
  per-minute.csv   per UTC minute (of the request start "at") and service: requests, p50, p95,
                   non-2xx; every minute from the first to the last request minute (0 rows included)
  latency.svg      p50 and p95 per minute per service, requests per minute, non-2xx per minute
  phases.csv       per phase (phases.jsonl start events) and service, then per burst graph step and
                   service: seconds, requests, requests per minute, p50, p95, p99, non-2xx, error
                   rate, 429 and 5xx-or-no-answer counts
  cpu.csv/.svg     only when aws/cloudwatch-metrics.json holds "<ecs service> CPUUtilization Average"
                   for both services (StatusCode Complete, at least one point): one row per service,
                   stat and point; the SVG draws the Average with the graph service's 60 % target
                   line. Otherwise both are skipped and SOURCES.json says why.
  checks.json      every derived number that summary.json (and counters.json) also records, side by
                   side, with "agree"; a difference is listed and printed (::differs::), never adjusted
  SOURCES.json     the rule version, the raw directory, the sha256 of every input, per output its
                   source files, the run record status (--run-record), the counters and the rules

Rules: a request belongs to the phase and step its own "phase" and "step" fields name (as
summary.json counts them; load-tests/elasticity_load.py group_stats); percentiles are nearest rank
(experiments/lib/sc_summarize.py percentile); non-2xx is a status that is not an integer 200..299
(status 0, no answer, included); error rate = non-2xx / requests; requests per minute = requests x
60 / seconds, with a phase's seconds from its phases.jsonl end event ("not recorded" without one) and
a step's seconds from its start to the next step or the burst end. Every timestamp written is UTC
(...Z); tasks.csv and cpu.csv keep the raw value in atRaw; a timestamp without a zone is refused
(exit 2). Every output is masked for AWS account IDs and checked fail closed (derived_output.py;
exit 3, nothing written).
"""

import argparse
import collections
import datetime
import json
import math
import os
import re
import sys
from xml.sax.saxutils import escape

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)
import derived_output as D  # noqa: E402
import derive_tables as T  # noqa: E402  (Out, csv_text, svg, nice_step, fmt, sha, read_sums, raw_label)

RULE = "experiment-derive-g/1"
NR = "not recorded"
# (role in requests.jsonl and service-samples.jsonl, default ECS service name, scaling file)
SERVICES = (("api", "services", "aws/api-scaling-activities.json"), ("graph", "graph", "aws/graph-scaling-activities.json"))
GRAPH_CPU_TARGET_PERCENT = 60
GRAPH_CPU_TARGET_SOURCE = ("infra/terraform/envs/course/course.tfvars:46 graph_cpu_target_percent = 60 "
                           "(ECSServiceAverageCPUUtilization target tracking, modules/runtime/main.tf:1024); "
                           "manifest graphScalingExpectation")
RATE_TOLERANCE = 0.01  # requests per minute: the recorded phase seconds are rounded to ms in phases.jsonl
TO_RE = re.compile(r"desired count to (\d+)")
PHASE_GREY, STEP_GREY, MARK_RED = "#777777", "#bbbbbb", "#d62728"
STYLE = {"desired": ("#1f77b4", 3.0, False), "running": ("#2ca02c", 1.6, True),
         "p50": ("#1f77b4", 2.2, False), "p95": ("#d62728", 1.6, True),
         "api": ("#1f77b4", 2.2, False), "graph": ("#ff7f0e", 1.6, True)}
EPOCH = datetime.datetime(1970, 1, 1)


def percentile(values, p):
    """Nearest rank (p in 0..100), the rule of experiments/lib/sc_summarize.py percentile."""
    xs = sorted(v for v in values if T.num(v))
    if not xs:
        return NR
    return xs[max(1, int(math.ceil(p / 100.0 * len(xs)))) - 1]


def is_2xx(status):
    return isinstance(status, int) and not isinstance(status, bool) and 200 <= status <= 299


def minute_of(seconds):
    return (EPOCH + datetime.timedelta(seconds=int(seconds // 60) * 60)).strftime("%Y-%m-%dT%H:%M:%SZ")


def jsonl(path):
    with open(path, "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()]


# ------------------------------------------------------------------ chart with time markers
def tchart(title, ylabel, series, xlo, xhi, vlines=(), hlines=(), y0=0, W=1000, H=340, R=260, step=False, notes=(),
           ytop_min=0):
    """One line chart; x in minutes (may be negative), y >= 0. series: [(label, [(x, y)], (colour,
    width, dashed))]; vlines: [(x, label, colour, dashed, row)]; hlines: [(y, label, colour)]; x ticks every
    half of derive_tables.nice_step of the span (5 minutes for a 40-minute run)."""
    L, TOP, B = 64, 40, 46
    xs = T.nice_step(xhi - xlo) / 2.0
    a = math.floor(xlo / xs + 1e-9) * xs
    b = math.ceil(xhi / xs - 1e-9) * xs
    if b <= a:
        b = a + xs
    ymx = max([y for _, ps, _ in series for _, y in ps] + [h[0] for h in hlines] + [ytop_min] or [1]) or 1
    ys = T.nice_step(ymx)
    ytop = math.ceil(ymx / ys - 1e-9) * ys or ys
    px = lambda x: L + (x - a) / (b - a) * (W - L - R)  # noqa: E731
    py = lambda y: y0 + (H - B) - y / ytop * (H - B - TOP)  # noqa: E731
    out = ['<text x="%d" y="%d" font-weight="bold">%s</text>' % (L, y0 + 18, escape(title)),
           '<line x1="%d" y1="%.1f" x2="%.1f" y2="%.1f" stroke="black"/>' % (L, py(0), px(b), py(0)),
           '<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="black"/>' % (L, py(0), L, py(ytop))]
    k = 0
    while a + k * xs <= b + 1e-9:
        v = round(a + k * xs, 9)
        out.append('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="black"/>' % (px(v), py(0), px(v), py(0) + 4))
        out.append('<text x="%.1f" y="%.1f" text-anchor="middle">%s</text>' % (px(v), py(0) + 16, T.fmt(v)))
        k += 1
    k = 0
    while k * ys <= ytop + 1e-9:
        v = k * ys
        out.append('<line x1="%d" y1="%.1f" x2="%.1f" y2="%.1f" stroke="#eeeeee"/>' % (L, py(v), px(b), py(v)))
        out.append('<text x="%d" y="%.1f" text-anchor="end">%s</text>' % (L - 6, py(v) + 4, T.fmt(v)))
        k += 1
    out.append('<text x="%.1f" y="%.1f" text-anchor="middle">%s</text>'
               % ((L + px(b)) / 2, y0 + H - 8, "minutes after the run start (UTC; shared by every panel)"))
    out.append('<text x="14" y="%.1f" transform="rotate(-90 14 %.1f)" text-anchor="middle">%s</text>'
               % (y0 + (H - B + TOP) / 2, y0 + (H - B + TOP) / 2, escape(ylabel)))
    for x, label, colour, dashed, row in vlines:
        if not a <= x <= b:
            continue
        out.append('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-width="%s"%s/>'
                   % (px(x), py(0), px(x), py(ytop), colour, "1.6" if colour == MARK_RED else "1",
                      ' stroke-dasharray="4,3"' if dashed else ""))
        out.append('<text x="%.1f" y="%.1f" font-size="9" fill="%s">%s</text>'
                   % (px(x) + 2, y0 + TOP + 9 + 10 * row, colour, escape(label)))
    for y, label, colour in hlines:
        out.append('<line x1="%d" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-dasharray="8,4"/>'
                   % (L, py(y), px(b), py(y), colour))
        out.append('<text x="%d" y="%.1f" font-size="9" fill="%s">%s</text>' % (L + 4, py(y) - 3, colour, escape(label)))
    for i, (label, ps, (colour, width, dashed)) in enumerate(series):
        line = []
        for j, (x, y) in enumerate(ps):
            if step and j:
                line.append("%.1f,%.1f" % (px(x), py(ps[j - 1][1])))
            line.append("%.1f,%.1f" % (px(x), py(y)))
        if line:
            out.append('<polyline fill="none" stroke="%s" stroke-width="%.1f"%s points="%s"/>'
                       % (colour, width, ' stroke-dasharray="7,4"' if dashed else "", " ".join(line)))
        out.append('<text x="%d" y="%d" fill="%s">%s%s</text>'
                   % (W - R + 20, y0 + TOP + 14 + 16 * i, colour, escape(label), "" if ps else " (no points)"))
    for i, t in enumerate(notes):
        out.append('<text x="%d" y="%d" font-size="9">%s</text>' % (W - R + 20, y0 + TOP + 14 + 16 * len(series) + 12 * i,
                                                                   escape(t)))
    return out


# ------------------------------------------------------------------ the run's phases
class Phases:
    def __init__(self, events):
        self.starts, self.ends, self.steps = [], {}, []
        for e in events:
            at = D.to_utc(e["at"])
            if e.get("event") == "start":
                self.starts.append((e["phase"], at, D.utc_seconds(at), e.get("plannedSeconds", NR)))
            elif e.get("event") == "end":
                self.ends[e["phase"]] = (at, D.utc_seconds(at), e.get("seconds", NR), e.get("reason", NR))
            elif e.get("event") == "graph step":
                self.steps.append((e.get("clients"), at, D.utc_seconds(at), e.get("plannedSeconds", NR)))
        if not self.starts:
            raise ValueError("phases.jsonl has no start event")
        self.t0 = self.starts[0][2]

    def at(self, t):
        cur = None
        for name, _, s, _ in self.starts:
            if s <= t:
                cur = name
        if cur is None:
            return "before the run"
        end = self.ends.get(cur)
        if end is not None and t > end[1] + 1e-9:
            return "after " + cur
        return cur

    def step_windows(self):
        """[(clients, start at, start s, end at or None, end s or None)]: a step ends at the next step or
        the burst end."""
        burst_end = self.ends.get("burst")
        out = []
        for i, (c, at, s, _) in enumerate(self.steps):
            nxt = self.steps[i + 1][1:3] if i + 1 < len(self.steps) else (burst_end[:2] if burst_end else (None, None))
            out.append((c, at, s) + tuple(nxt))
        return out

    def vlines(self):
        v = [((s - self.t0) / 60.0, "%s start" % n, PHASE_GREY, True, i % 2) for i, (n, _, s, _) in enumerate(self.starts)]
        v += [((s - self.t0) / 60.0, "%s clients" % c, STEP_GREY, True, 2 + i % 2) for i, (c, _, s, _) in enumerate(self.steps)]
        last = self.starts[-1][0]
        if last in self.ends:
            v.append(((self.ends[last][1] - self.t0) / 60.0, "%s end" % last, PHASE_GREY, True, len(self.starts) % 2))
        return v


# ------------------------------------------------------------------ the derivations
def stats(rows):
    lat = [r.get("latencyMs") for r in rows]
    non2 = sum(1 for r in rows if not is_2xx(r.get("status")))
    return {"requests": len(rows), "p50": percentile(lat, 50), "p95": percentile(lat, 95), "p99": percentile(lat, 99),
            "non2xx": non2, "errorRate": (non2 / len(rows)) if rows else NR,
            "status429": sum(1 for r in rows if r.get("status") == 429),
            "status5xxOrNoAnswer": sum(1 for r in rows if r.get("status") in (0, None) or
                                       (is_int(r.get("status")) and 500 <= r["status"] <= 599)),
            "statusCounts": dict(sorted(collections.Counter(str(r.get("status")) for r in rows).items()))}


def is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def rate(n, seconds):
    return (n * 60.0 / seconds) if T.num(seconds) and seconds > 0 else NR


def scaling(doc, rel, seed, lo, hi):
    """Rows of one service's scaling activities (sorted by StartTime): (UTC at, raw at, UTC end, from, to,
    status, in window, marked)."""
    acts = doc.get("ScalingActivities") if isinstance(doc, dict) else None
    if not isinstance(acts, list):
        raise ValueError("%s: no ScalingActivities list" % rel)
    parsed = []
    for a in acts:
        if not isinstance(a, dict) or not isinstance(a.get("StartTime"), str):
            raise ValueError("%s: an activity has no StartTime" % rel)
        m = TO_RE.search(a.get("Description") or "")
        end = a.get("EndTime")
        parsed.append((D.utc_seconds(a["StartTime"]), D.to_utc(a["StartTime"]), a["StartTime"],
                       D.to_utc(end) if isinstance(end, str) else NR, int(m.group(1)) if m else NR,
                       a.get("StatusCode", NR)))
    parsed.sort(key=lambda p: p[0])
    rows, prev = [], seed
    for s, at, raw, end, to, status, in_win in [p + (lo <= p[0] <= hi,) for p in parsed]:
        frm = NR
        if in_win:
            frm = prev
            if status == "Successful" and is_int(to):
                prev = to
        rows.append({"s": s, "at": at, "atRaw": raw, "endAt": end, "from": frm, "to": to, "statusCode": status,
                     "inRunWindow": in_win, "marked": in_win and status == "Successful"})
    return rows


def cpu_series(doc, calls, names):
    """({(role, stat): [(s, at, raw, v)]}, query metadata, None) or (None, None, reason)."""
    results = doc.get("MetricDataResults") if isinstance(doc, dict) else None
    if not isinstance(results, list):
        return None, None, "aws/cloudwatch-metrics.json has no MetricDataResults list"
    by_label = {}
    for r in results:
        if isinstance(r, dict) and isinstance(r.get("Label"), str):
            by_label.setdefault(r["Label"], []).append(r)
    queries = {}
    for c in calls:
        if not isinstance(c, dict) or c.get("operation") != "get-metric-data":
            continue
        args = c.get("args")
        if isinstance(args, list) and "--metric-data-queries" in args:
            i = args.index("--metric-data-queries")
            try:
                for q in json.loads(args[i + 1]):
                    if isinstance(q, dict) and isinstance(q.get("Label"), str):
                        queries[q["Label"]] = q
            except (IndexError, ValueError, TypeError):
                pass
    series, meta = {}, {}
    for role, name in names:
        for stat in ("Average", "Maximum"):
            label = "%s CPUUtilization %s" % (name, stat)
            rs = by_label.get(label, [])
            if len(rs) > 1:
                return None, None, "label %r is repeated in aws/cloudwatch-metrics.json" % label
            if not rs:
                if stat == "Average":
                    return None, None, "aws/cloudwatch-metrics.json holds no %r series" % label
                continue
            r = rs[0]
            ts, vs = r.get("Timestamps"), r.get("Values")
            if not isinstance(ts, list) or not isinstance(vs, list) or len(ts) != len(vs) or not all(T.finite(v) for v in vs):
                return None, None, "%r: Timestamps and Values are not paired lists of finite numbers" % label
            if r.get("StatusCode") != "Complete":
                return None, None, "%r: StatusCode %r is not Complete" % (label, r.get("StatusCode"))
            if stat == "Average" and not ts:
                return None, None, "%r has no point" % label
            q = queries.get(label)
            ms = (q or {}).get("MetricStat") if isinstance((q or {}).get("MetricStat"), dict) else {}
            metric = ms.get("Metric") if isinstance(ms.get("Metric"), dict) else {}
            dims = {d.get("Name"): d.get("Value") for d in metric.get("Dimensions") or [] if isinstance(d, dict)}
            if q is not None and (metric.get("Namespace") != "AWS/ECS" or metric.get("MetricName") != "CPUUtilization"
                                  or dims.get("ServiceName") != name or ms.get("Stat") != stat):
                return None, None, "%r: the recorded query is not AWS/ECS CPUUtilization %s of service %s" % (label, stat, name)
            meta[label] = ({"namespace": metric.get("Namespace"), "metricName": metric.get("MetricName"),
                            "serviceName": dims.get("ServiceName"), "stat": ms.get("Stat"),
                            "periodSeconds": ms.get("Period", NR), "points": len(ts)} if q is not None else
                           {"query": "not recorded in aws-calls.jsonl", "points": len(ts)})
            series[(role, stat)] = sorted(((D.utc_seconds(t), D.to_utc(t), t, v) for t, v in zip(ts, vs)), key=lambda p: p[0])
    return series, meta, None


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--raw", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--run-record", help="the run's run-record.json; its status goes into SOURCES.json")
    a = p.parse_args()
    raw = os.path.realpath(a.raw)
    out_real = os.path.realpath(a.out)
    if out_real == raw or out_real.startswith(raw + os.sep):
        sys.exit("--out is inside --raw; derived output is never written into a raw directory")
    run_record = {"status": NR, "from": "no --run-record given"}
    if a.run_record:
        with open(a.run_record) as f:
            rec = json.load(f)
        od = rec.get("outputDir")
        if od is not None and os.path.realpath(od) != raw:
            sys.exit("the run record names outputDir %r, not --raw: refusing" % od)
        run_record = {"status": rec.get("status", NR), "exitCode": rec.get("exitCode", NR),
                      "from": T.raw_label(a.run_record), "sha256": T.sha(a.run_record)}
    out = T.Out(a.out, D.known_accounts_in_dirs([raw]))
    used, unlisted = {}, []
    try:
        sums = T.read_sums(os.path.join(raw, "SHA256SUMS")) if os.path.isfile(os.path.join(raw, "SHA256SUMS")) else None
    except ValueError as e:
        print("::fail:: %s" % e, file=sys.stderr)
        return 2

    def use(name, required=False):
        path = os.path.join(raw, *name.split("/"))
        if not os.path.isfile(path):
            if required:
                raise ValueError("required raw input %s is missing" % name)
            return None
        h = T.sha(path)
        if sums is not None:
            if name not in sums:
                unlisted.append(name)
            elif sums[name] != h:
                sys.exit("raw file %s differs from the raw SHA256SUMS: refusing" % name)
        used[name] = h
        return path

    def load(name):
        path = use(name)
        if not path:
            return None
        with open(path) as f:
            return json.load(f)

    try:
        ph = Phases(jsonl(use("phases.jsonl", True)))
        samples = jsonl(use("service-samples.jsonl", True))
        reqs = jsonl(use("requests.jsonl", True))
        sources = {}
        counters = {"requestsRead": len(reqs), "samplesRead": len(samples)}
        stamps = [ph.starts[-1][2]] + [x[1] for x in ph.ends.values()] + [D.utc_seconds(s["at"]) for s in samples]
        lo, hi = ph.t0, max(stamps)
        names = []
        for role, default, _ in SERVICES:
            first = next((s[role] for s in samples if isinstance(s.get(role), dict)), {})
            names.append((role, first.get("service", default)))

        # tasks.csv / tasks.svg
        trows, panels, marks_prov = [], [], {}
        for (role, name), (_, _, srel) in zip(names, SERVICES):
            ss = [s for s in samples if isinstance(s.get(role), dict)]
            for s in ss:
                at = D.to_utc(s["at"])
                d = s[role]
                trows.append((D.utc_seconds(at), role, 0, [at, s["at"], role, name, "sample", ph.at(D.utc_seconds(at)),
                                                           d.get("desired", ""), d.get("running", ""), d.get("pending", ""),
                                                           s.get("readError", ""), "", "", "", "", "", "", s.get("note", "")]))
            doc = load(srel)
            seed = next((s[role]["desired"] for s in ss if is_int(s[role].get("desired"))), NR)
            acts = scaling(doc, srel, seed, lo, hi) if doc is not None else None
            for x in acts or []:
                trows.append((x["s"], role, 1, [x["at"], x["atRaw"], role, name, "scaling-activity", ph.at(x["s"]), "", "", "",
                                                "", x["from"], x["to"], x["statusCode"], x["inRunWindow"], x["marked"],
                                                x["endAt"], ""]))
            marks_prov[role] = (NR + " (%s absent)" % srel if acts is None else
                                {"activities": len(acts), "inRunWindow": sum(x["inRunWindow"] for x in acts),
                                 "marked": [{"at": x["at"], "from": x["from"], "to": x["to"]} for x in acts if x["marked"]],
                                 "outsideRunWindow": [x["at"] for x in acts if not x["inRunWindow"]],
                                 "notSuccessfulInWindow": [x["at"] for x in acts if x["inRunWindow"] and not x["marked"]]})
            vl = ph.vlines() + [((x["s"] - ph.t0) / 60.0, "%s->%s %s" % (x["from"], x["to"], x["at"][11:19] + "Z"),
                                 MARK_RED, False, 4 + i % 2) for i, x in enumerate([x for x in acts or [] if x["marked"]])]
            pts = {k: [((D.utc_seconds(s["at"]) - ph.t0) / 60.0, s[role][k]) for s in ss if T.num(s[role].get(k))]
                   for k in ("desired", "running")}
            note = (["scaling activities: not recorded"] if acts is None else
                    ["red: %d Successful scaling activit%s" % (len(marks_prov[role]["marked"]),
                                                              "y" if len(marks_prov[role]["marked"]) == 1 else "ies"),
                     "in the run window (StartTime, UTC)", "grey: phases and graph steps"])
            panels.append(("ECS tasks, %s service %s (x: minutes after %s)" % (role, name, ph.starts[0][1]), "tasks",
                           [("desired", pts["desired"], STYLE["desired"]), ("running", pts["running"], STYLE["running"])],
                           vl, note))
        trows.sort(key=lambda r: (r[0], r[1], r[2]))
        out.add("tasks.csv", T.csv_text(["at", "atRaw", "service", "ecsService", "kind", "phase", "desired", "running",
                                         "pending", "readError", "fromDesired", "toDesired", "statusCode", "inRunWindow",
                                         "marked", "endAt", "note"], [r[3] for r in trows]))
        xs_all = [x for _, _, ser, vl, _ in panels for _, ps, _ in ser for x, _ in ps] + [v[0] for _, _, _, vl, _ in panels for v in vl]
        xlo, xhi = min(xs_all + [0.0]), max(xs_all + [1.0])
        parts = []
        for i, (title, unit, ser, vl, notes) in enumerate(panels):
            parts += tchart(title, unit, ser, xlo, xhi, vlines=vl, y0=340 * i, step=True, notes=notes, ytop_min=4)
        out.add("tasks.svg", T.svg(parts, 1000, 340 * len(panels)))
        sources["tasks.csv"] = sources["tasks.svg"] = ["service-samples.jsonl", "phases.jsonl"] + [
            s for _, _, s in SERVICES if s in used]
        counters["tasksCsvRows"] = len(trows)

        # per-minute.csv / latency.svg
        by_min = collections.defaultdict(list)
        for r in reqs:
            by_min[(int(D.utc_seconds(r["at"]) // 60), r.get("service"))].append(r)
        mrows, lat_pts = [], {(role, k): [] for role, _ in names for k in ("p50", "p95", "requests", "non2xx")}
        if reqs:
            mins = [k[0] for k in by_min]
            for m in range(min(mins), max(mins) + 1):
                for role, name in names:
                    st = stats(by_min.get((m, role), []))
                    mrows.append([minute_of(m * 60), role, name, st["requests"], "" if st["p50"] == NR else st["p50"],
                                  "" if st["p95"] == NR else st["p95"], st["non2xx"]])
                    x = (m * 60 + 30 - ph.t0) / 60.0  # the middle of the minute
                    for k in ("p50", "p95"):
                        if T.num(st[k]):
                            lat_pts[(role, k)].append((x, st[k]))
                    lat_pts[(role, "requests")].append((x, st["requests"]))
                    lat_pts[(role, "non2xx")].append((x, st["non2xx"]))
        other = sorted({str(k[1]) for k in by_min if k[1] not in [n[0] for n in names]})
        counters["requestsOfOtherServices"] = sum(len(v) for k, v in by_min.items() if k[1] not in [n[0] for n in names])
        out.add("per-minute.csv", T.csv_text(["minute", "service", "ecsService", "requests", "p50Ms", "p95Ms", "non2xx"], mrows))
        allx = [x for ps in lat_pts.values() for x, _ in ps] + [v[0] for v in ph.vlines()]
        mlo, mhi = min(allx + [0.0]), max(allx + [1.0])
        lparts = []
        for i, (role, name) in enumerate(names):
            lparts += tchart("Latency per minute, %s service %s (x: minutes after %s)" % (role, name, ph.starts[0][1]),
                             "latency (ms)", [("p50", lat_pts[(role, "p50")], STYLE["p50"]),
                                              ("p95", lat_pts[(role, "p95")], STYLE["p95"])],
                             mlo, mhi, vlines=ph.vlines(), y0=340 * i,
                             notes=["nearest-rank percentiles of the requests", "started in each UTC minute (plotted",
                                    "at the middle of the minute); every", "route, real POST /v1/query included"])
        lparts += tchart("Requests started per minute", "requests", [
            ("%s (%s)" % (r, n), lat_pts[(r, "requests")], STYLE[r]) for r, n in names], mlo, mhi, vlines=ph.vlines(), y0=680)
        lparts += tchart("Non-2xx responses per minute (status 0 = no answer included)", "responses", [
            ("%s (%s)" % (r, n), lat_pts[(r, "non2xx")], STYLE[r]) for r, n in names], mlo, mhi, vlines=ph.vlines(), y0=1020)
        out.add("latency.svg", T.svg(lparts, 1000, 1360))
        sources["per-minute.csv"] = ["requests.jsonl"]
        sources["latency.svg"] = ["requests.jsonl", "phases.jsonl"]
        counters["perMinuteRows"] = len(mrows)

        # phases.csv
        prow, derived = [], {}
        outside = collections.Counter()
        windows = {}
        for i, (n, at, s, _) in enumerate(ph.starts):
            end = ph.ends.get(n)
            windows[n] = (s, end[1] if end else (ph.starts[i + 1][2] if i + 1 < len(ph.starts) else None))
        for r in reqs:
            w = windows.get(r.get("phase"))
            t = D.utc_seconds(r["at"])
            if w is None or t < w[0] - 1e-9 or (w[1] is not None and t > w[1] + 1e-9):
                outside[str(r.get("phase"))] += 1
        for n, at, s, _ in ph.starts:
            end = ph.ends.get(n)
            secs = end[2] if end and T.num(end[2]) else NR
            for role, name in names:
                st = stats([r for r in reqs if r.get("phase") == n and r.get("service") == role])
                st["ratePerMinute"] = rate(st["requests"], secs)
                derived[(n, None, role)] = st
                prow.append([n, "", role, name, at, end[0] if end else NR, secs,
                             "phases.jsonl end event seconds" if secs != NR else "no end event in phases.jsonl",
                             st["requests"], st["ratePerMinute"], st["p50"], st["p95"], st["p99"], st["non2xx"],
                             st["errorRate"], st["status429"], st["status5xxOrNoAnswer"]])
        for c, at, s, nxt_at, nxt in ph.step_windows():
            secs = round(nxt - s, 3) if nxt is not None else NR
            for role, name in names:
                st = stats([r for r in reqs if r.get("phase") == "burst" and r.get("step") == c and r.get("service") == role])
                st["ratePerMinute"] = rate(st["requests"], secs)
                derived[("burst", c, role)] = st
                prow.append(["burst", c, role, name, at, nxt_at if nxt is not None else NR, secs,
                             "step start to the next step or the burst end (phases.jsonl timestamps)" if nxt is not None
                             else "no burst end event in phases.jsonl", st["requests"], st["ratePerMinute"], st["p50"],
                             st["p95"], st["p99"], st["non2xx"], st["errorRate"], st["status429"], st["status5xxOrNoAnswer"]])
        counters["burstRequestsWithoutStep"] = {role: sum(1 for r in reqs if r.get("phase") == "burst" and r.get("service") == role
                                                          and r.get("step") is None) for role, _ in names}
        counters["requestsOfNoListedPhase"] = sum(1 for r in reqs if r.get("phase") not in windows)
        counters["requestsStartedOutsideTheirPhaseWindow"] = dict(sorted(outside.items()))
        out.add("phases.csv", T.csv_text(["phase", "graphStepClients", "service", "ecsService", "startedAt", "endedAt",
                                          "seconds", "secondsSource", "requests", "requestsPerMinute", "p50Ms", "p95Ms",
                                          "p99Ms", "non2xx", "errorRate", "status429", "status5xxOrNoAnswer"], prow))
        sources["phases.csv"] = ["requests.jsonl", "phases.jsonl"]

        # cpu.csv / cpu.svg
        cw = load("aws/cloudwatch-metrics.json")
        calls_p = use("aws-calls.jsonl")
        cpu_prov = {"written": False}
        if cw is None:
            cpu_prov["reason"] = "aws/cloudwatch-metrics.json is absent"
        else:
            series, meta, why = cpu_series(cw, jsonl(calls_p) if calls_p else [], names)
            if why:
                cpu_prov["reason"] = why
            else:
                crows = []
                for (role, stat), ps in sorted(series.items()):
                    name = dict(names)[role]
                    for s, at, rawt, v in ps:
                        crows.append((s, role, stat, [at, rawt, role, name, stat, v]))
                crows.sort(key=lambda r: (r[0], r[1], r[2]))
                out.add("cpu.csv", T.csv_text(["at", "atRaw", "service", "ecsService", "stat", "cpuPercent"], [r[3] for r in crows]))
                avg = [("%s (%s) Average" % (r, n), [((s - ph.t0) / 60.0, v) for s, _, _, v in series[(r, "Average")]], STYLE[r])
                       for r, n in names]
                xs_c = [x for _, ps, _ in avg for x, _ in ps] + [v[0] for v in ph.vlines()]
                out.add("cpu.svg", T.svg(tchart("ECS CPUUtilization Average per minute (x: minutes after %s)" % ph.starts[0][1],
                                                "CPU utilization (percent)", avg, min(xs_c), max(xs_c), vlines=ph.vlines(),
                                                hlines=[(GRAPH_CPU_TARGET_PERCENT, "graph target %d %%" % GRAPH_CPU_TARGET_PERCENT,
                                                         "#ff7f0e")], ytop_min=GRAPH_CPU_TARGET_PERCENT + 10,
                                                notes=["CloudWatch timestamps are period starts",
                                                       "(60 s periods); orange dashed line: the",
                                                       "graph service's CPU target tracking",
                                                       "value (course.tfvars:46)"]), 1000, 340))
                sources["cpu.csv"] = sources["cpu.svg"] = ["aws/cloudwatch-metrics.json"] + (["aws-calls.jsonl"] if calls_p else [])
                cpu_prov = {"written": True, "series": meta, "rows": len(crows),
                            "graphCpuTargetPercent": GRAPH_CPU_TARGET_PERCENT, "graphCpuTargetSource": GRAPH_CPU_TARGET_SOURCE,
                            "timestamps": "CloudWatch timestamps are period starts (UTC in at; the raw value in atRaw)"}

        # checks.json
        summary = load("summary.json")
        cnt = load("counters.json")
        comps = []

        def cmp(what, d, r, tol=None):
            if tol is not None and T.num(d) and T.num(r):
                ok = abs(d - r) <= tol
            else:
                ok = d == r
            comps.append({"what": what, "derived": d, "recorded": r, "agree": ok,
                          "rule": "exact" if tol is None else "absolute difference <= %s" % tol})

        if isinstance(summary, dict):
            for n, _, _, _ in ph.starts:
                rec = (summary.get("phases") or {}).get(n)
                if not isinstance(rec, dict):
                    continue
                for role, _ in names:
                    rs, ds = rec.get(role) or {}, derived[(n, None, role)]
                    lat = rs.get("latencyMs") or {}
                    cmp("phases.%s.%s.requests" % (n, role), ds["requests"], rs.get("requests", NR))
                    cmp("phases.%s.%s.ratePerMinute" % (n, role), ds["ratePerMinute"], rs.get("ratePerMinute", NR), RATE_TOLERANCE)
                    for q in ("p50", "p95", "p99"):
                        cmp("phases.%s.%s.latencyMs.%s" % (n, role, q), ds[q], lat.get(q, NR))
                    cmp("phases.%s.%s.statusCounts" % (n, role), ds["statusCounts"], rs.get("statusCounts", NR))
                    if ds["requests"]:
                        cmp("phases.%s.%s.fraction5xxOrNoAnswer" % (n, role), ds["status5xxOrNoAnswer"] / ds["requests"],
                            rs.get("fraction5xxOrNoAnswer", NR), 1e-12)
                        cmp("phases.%s.%s.fraction429" % (n, role), ds["status429"] / ds["requests"],
                            rs.get("fraction429", NR), 1e-12)
            for stp in summary.get("burstGraphSteps") or []:
                ds = derived.get(("burst", stp.get("clients"), "graph"))
                if ds is None:
                    cmp("burstGraphSteps.%s.requests" % stp.get("clients"), "no such step in phases.jsonl", stp.get("requests"))
                    continue
                cmp("burstGraphSteps.%s.requests" % stp.get("clients"), ds["requests"], stp.get("requests", NR))
                for q in ("p50", "p95", "p99"):
                    cmp("burstGraphSteps.%s.latencyMs.%s" % (stp.get("clients"), q), ds[q], (stp.get("latencyMs") or {}).get(q, NR))
            for role, _ in names:
                sc = ((summary.get("services") or {}).get(role) or {}).get("scaling")
                if not isinstance(sc, dict):
                    continue
                rec_ev = [{"at": iso_us(e["startTimeUtc"]) if D.is_timestamp(e.get("startTimeUtc")) else e.get("startTimeUtc"),
                           "from": e.get("from"), "to": e.get("to"), "statusCode": e.get("statusCode")} for e in sc.get("events", [])]
                mp = marks_prov.get(role)
                der_ev = ([{"at": iso_us(x[0]), "from": x[10], "to": x[11], "statusCode": x[12]} for _, rl, kind, x in trows
                           if rl == role and kind == 1 and x[13]] if isinstance(mp, dict) else NR)
                cmp("services.%s.scaling.events (in the run window)" % role, der_ev, rec_ev)
        if isinstance(cnt, dict):
            cmp("counters.requestsSent", len(reqs), cnt.get("requestsSent", NR))
        diffs = [c["what"] for c in comps if not c["agree"]]
        out.add("checks.json", json.dumps({
            "rule": RULE, "against": [x for x in ("summary.json", "counters.json") if x in used],
            "note": "derived from the raw files beside the values the run recorded; a difference is reported, never adjusted",
            "comparisons": comps, "agreeCount": len(comps) - len(diffs), "differCount": len(diffs), "differences": diffs},
            indent=2, sort_keys=True) + "\n")
        sources["checks.json"] = sorted(set(["requests.jsonl", "phases.jsonl", "service-samples.jsonl"] +
                                            [x for x in ("summary.json", "counters.json") if x in used] +
                                            [s for _, _, s in SERVICES if s in used]))

        outputs = sorted([n for n, _ in out.pending] + ["SOURCES.json"])
        out.add("SOURCES.json", json.dumps({
            "rule": RULE, "derivedOutputRule": D.RULE, "rawDirectory": T.raw_label(a.raw),
            "rawSha256Sums": ("verified for every input used" if sums is not None and not unlisted else
                              "absent (inputs hashed at derive time)" if sums is None else
                              "inputs not listed in the raw SHA256SUMS: %s" % ", ".join(unlisted)),
            "rawInputsSha256": used, "runRecord": run_record, "outputs": outputs,
            "sourcesPerOutput": {k: sources[k] for k in sorted(sources)},
            "runWindow": {"start": ph.starts[0][1], "end": iso_ms(hi),
                          "rule": "first phases.jsonl start event to the latest phases.jsonl or service-samples.jsonl time"},
            "phases": [{"phase": n, "startedAt": at, "plannedSeconds": pl,
                        "endedAt": ph.ends[n][0] if n in ph.ends else NR,
                        "seconds": ph.ends[n][2] if n in ph.ends else NR,
                        "endReason": ph.ends[n][3] if n in ph.ends else NR} for n, at, _, pl in ph.starts],
            "graphSteps": [{"clients": c, "startedAt": at, "plannedSeconds": pl} for c, at, _, pl in ph.steps],
            "scalingMarks": marks_prov, "cpu": cpu_prov, "counters": counters,
            "otherServicesInRequests": other,
            "rules": {"phase": "a request's own phase and step fields (load-tests/elasticity_load.py group_stats)",
                      "percentile": "nearest rank (experiments/lib/sc_summarize.py percentile)",
                      "non2xx": "status not an integer 200..299 (status 0, no answer, included)",
                      "errorRate": "non2xx / requests", "requestsPerMinute": "requests x 60 / seconds",
                      "minute": "UTC minute of the request start (at); every minute from the first to the last",
                      "scaling": ("toDesired from the Description; fromDesired from the previous Successful in-window "
                                  "activity, seeded by the first sample's desired count; marked = Successful and in the run window"),
                      "timezone": "every timestamp written is UTC (...Z); tasks.csv and cpu.csv atRaw hold the raw value"},
            "accountIdsMasked": dict(out.masked), "knownAccountIdCount": len(out.known)},
            indent=2, sort_keys=True) + "\n")
    except ValueError as e:
        print("::fail:: %s" % e, file=sys.stderr)
        return 2
    except (KeyError, TypeError) as e:
        print("::fail:: a raw record lacks a field or has the wrong type: %r" % (e,), file=sys.stderr)
        return 2
    except D.AccountIdLeak as e:
        print("::fail:: %s; nothing written" % e, file=sys.stderr)
        return 3
    out.write_all()
    for n in sorted(out.written):
        print(n)
    if "cpu.csv" not in out.written:
        print("::skipped:: cpu.csv, cpu.svg: %s" % cpu_prov.get("reason"))
    for c in comps:
        if not c["agree"]:
            print("::differs:: %s: derived %s, recorded %s" % (c["what"], json.dumps(c["derived"]), json.dumps(c["recorded"])))
    print("::checks:: %d agree, %d differ" % (len(comps) - len(diffs), len(diffs)))
    return 0


def iso_us(ts):
    """The instant of a zoned timestamp as UTC with 6 fractional digits (so 10:03:20+00:00 and
    04:03:20.000000-06:00 compare equal in checks.json)."""
    return (EPOCH + datetime.timedelta(seconds=round(D.utc_seconds(ts), 6))).strftime("%Y-%m-%dT%H:%M:%S.%fZ")


def iso_ms(seconds):
    """A UTC timestamp (millisecond precision) of epoch seconds."""
    t = EPOCH + datetime.timedelta(seconds=round(seconds, 3))
    return t.strftime("%Y-%m-%dT%H:%M:%S.") + "%03dZ" % (t.microsecond // 1000)


if __name__ == "__main__":
    sys.exit(main())
