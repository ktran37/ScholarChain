#!/usr/bin/env python3
"""Derived tables and plots from RAW experiment output (owner: experiment-engineer; rule
experiment-derive/3). Offline; standard library only; reads only the raw directory given and writes
only into a NEW --out directory (create-only), so derived files can be regenerated at any time and
never touch the raw files. The same raw directory gives the same bytes (no clock, no absolute path).

Usage: python3 -I experiments/derive/derive_tables.py --raw <outputDir of one run> --out <new dir>
       [--run-record target/experiments/<id>/<UTC>/run-record.json]

Writes, depending on what the raw directory holds:
  provenance.json        the raw directory (as given when relative, else repository-relative), the
                         sha256 of every raw input used (checked against the raw SHA256SUMS when it
                         exists), this rule version, and per output the timestamps converted to UTC
                         and the account IDs masked; with --run-record, the run's status and exit
                         code from its run record (runRecord), so a copied run folder shows on its own
                         that the run FAILED; without it, runRecord.status is "not recorded"
  timeline.csv/.svg      C/F: samples.jsonl (at, visible, inFlight, dlqVisible, desired, running,
                         pending); queue depth (top panel) and worker counts (bottom panel) over time
  levels.csv             D: per client level: queries, error rate, end-to-end p50/p95/p99, throughput
  levels-latency.svg     D: end-to-end p50, p95 and p99 latency by clients
  levels-throughput.svg  D: throughput (queries per second) by clients
  modes.csv              E: per query group and mode (graph-only, vectors-only, fused): queries, mean
                         recall, hit rate and every other metric the summary records (MRR, recall@k,
                         precision@k, nDCG@k)
  answers.csv            E (summary v2/v3): per query group: queries, answered, abstained; the
                         unsupported group's abstained, withClaims, abstentionNotRecorded
  modes.svg              E: mean recall and hit rate per query group and mode
  capacity.csv/.svg      A/B: EMR instances over time from collected-summary.json: requested or
                         running, running (provisioned and not released), provisioned (cumulative)
  emr-metrics.csv        A/B: every CloudWatch EMR metric in emr/<cluster>/cloudwatch-emr-metrics.json
                         (GetMetricData output): one row per label and timestamp (cluster, label, at
                         in UTC, atRaw, value); every label is written, and provenance.json
                         (emrMetrics) lists every label with its point count (0 included), status
                         code, maximum and the first UTC time of that maximum
  emr-metrics.svg        A/B: per cluster, on one shared UTC time axis: pending work (ContainerPending,
                         AppsPending, CoreNodesPending, TaskNodesPending), capacity (TotalUnitsRequested,
                         TotalUnitsRunning, CoreNodesRunning) and YARN memory available (percent); a
                         label with 0 points is named in the legend as "(0 points)"

Experiment-derive/2 (P15-WO-55): every timestamp in the output is UTC (`...Z`; capacity.csv keeps
the raw value in atRaw); a timestamp without a zone is refused (exit 2). Every output is masked
for AWS account IDs and checked fail closed (derived_output.py; exit 3, the output is not written).
A raw input that differs from the raw SHA256SUMS is refused (exit 1).

Experiment-derive/3 (P15-WO-57): adds emr-metrics.csv and emr-metrics.svg. The outputs of
experiment-derive/2 are unchanged byte for byte; provenance.json changes only in deriveVersion,
except for a raw directory with EMR metrics, whose provenance.json also lists the new outputs, the
metrics input, its counters (emrMetrics) and names emr-metrics.csv atRaw in "timezone". A metrics
file whose labels repeat, or whose Timestamps and Values are not equal-length lists of numbers, is
refused (exit 2), as is a timestamp without a zone.
"""

import argparse
import csv
import hashlib
import io
import json
import math
import os
import sys
from xml.sax.saxutils import escape

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)
import derived_output as D  # noqa: E402

DERIVE_VERSION = "experiment-derive/3"
REPO = os.path.realpath(os.path.join(HERE, "..", ".."))
MODE_ORDER = ("graph-only", "vectors-only", "fused")
E_METRICS = ("mrr", "recall@5", "recall@10", "precision@5", "precision@10", "ndcg@5", "ndcg@10")
COLOURS = ["#1f77b4", "#d62728", "#2ca02c", "#9467bd", "#ff7f0e", "#8c564b"]
EMR_METRICS_FILE = "cloudwatch-emr-metrics.json"
# the panels of emr-metrics.svg: (name, y unit, labels); every label is in emr-metrics.csv either way
EMR_PANELS = (("pending work", "count (containers, applications, nodes)",
               ("ContainerPending", "AppsPending", "CoreNodesPending", "TaskNodesPending")),
              ("capacity", "units or nodes", ("TotalUnitsRequested", "TotalUnitsRunning", "CoreNodesRunning")),
              ("YARN memory", "percent available", ("YARNMemoryAvailablePercentage",)))
TZ_NOTE = "every timestamp in these outputs is UTC (...Z); capacity.csv atRaw holds the raw value"
TZ_NOTE_EMR = "every timestamp in these outputs is UTC (...Z); capacity.csv and emr-metrics.csv atRaw hold the raw value"


def sha(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def num(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool)


class Out:
    def __init__(self, root, known):
        if os.path.exists(root) and os.listdir(root):
            sys.exit("--out %s exists and is not empty; derived output is written to a new directory" % root)
        self.root = root
        self.known = known
        self.written = []
        self.masked = {}
        self.pending = []

    def add(self, name, text):
        """Masks and checks one output (raises D.AccountIdLeak); nothing is written before every
        output has passed (write_all)."""
        red, n, _ = D.mask_accounts(text, self.known, name)
        self.masked[name] = n
        self.pending.append((name, red))

    def write_all(self):
        os.makedirs(self.root, exist_ok=True)
        for name, text in self.pending:
            fd = os.open(os.path.join(self.root, name), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                f.write(text)
            self.written.append(name)


def jsonl(path):
    with open(path, "r", encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()]


def csv_text(header, rows):
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(header)
    for r in rows:
        w.writerow(r)
    return buf.getvalue()


# ------------------------------------------------------------------ SVG (standard library only)
def nice_step(span):
    raw = (span if span > 0 else 1) / 5.0
    mag = 10 ** math.floor(math.log10(raw))
    for m in (1, 2, 2.5, 5, 10):
        if raw <= m * mag + 1e-12:
            return m * mag
    return 10 * mag


def fmt(v):
    return ("%.6g" % v) if isinstance(v, float) else str(v)


def chart(title, xlabel, ylabel, series, step=False, markers=False, W=760, H=340, y0=0, xspan=None):
    """One line chart as SVG elements, origin at (0, y0). series: [(label, [(x, y), ...])], x and y
    numbers >= 0; the axes start at 0. step=True draws a step line (the value holds until the next
    point). xspan: the x axis length to use instead of this chart's largest x (a time axis shared by
    several panels)."""
    pts = [p for _, ps in series for p in ps]
    xmax = (xspan if xspan is not None else max([x for x, _ in pts] or [1])) or 1
    ymax = max([y for _, y in pts] or [1]) or 1
    xs, ys = nice_step(xmax), nice_step(ymax)
    xtop, ytop = math.ceil(xmax / xs - 1e-9) * xs or xs, math.ceil(ymax / ys - 1e-9) * ys or ys
    L, R, T, B = 64, 190, 34, 46
    px = lambda x: L + x / xtop * (W - L - R)  # noqa: E731
    py = lambda y: y0 + (H - B) - y / ytop * (H - B - T)  # noqa: E731
    out = ['<text x="%d" y="%d" font-weight="bold">%s</text>' % (L, y0 + 18, escape(title)),
           '<line x1="%d" y1="%.1f" x2="%.1f" y2="%.1f" stroke="black"/>' % (L, py(0), px(xtop), py(0)),
           '<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="black"/>' % (L, py(0), L, py(ytop))]
    k = 0
    while k * xs <= xtop + 1e-9:
        v = k * xs
        out.append('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="black"/>' % (px(v), py(0), px(v), py(0) + 4))
        out.append('<text x="%.1f" y="%.1f" text-anchor="middle">%s</text>' % (px(v), py(0) + 16, fmt(v)))
        k += 1
    k = 0
    while k * ys <= ytop + 1e-9:
        v = k * ys
        out.append('<line x1="%d" y1="%.1f" x2="%.1f" y2="%.1f" stroke="#dddddd"/>' % (L, py(v), px(xtop), py(v)))
        out.append('<text x="%d" y="%.1f" text-anchor="end">%s</text>' % (L - 6, py(v) + 4, fmt(v)))
        k += 1
    out.append('<text x="%.1f" y="%.1f" text-anchor="middle">%s</text>' % ((L + px(xtop)) / 2, y0 + H - 8, escape(xlabel)))
    out.append('<text x="14" y="%.1f" transform="rotate(-90 14 %.1f)" text-anchor="middle">%s</text>'
               % (y0 + (H - B + T) / 2, y0 + (H - B + T) / 2, escape(ylabel)))
    for i, (label, ps) in enumerate(series):
        c = COLOURS[i % len(COLOURS)]
        line = []
        for j, (x, y) in enumerate(ps):
            if step and j:
                line.append("%.1f,%.1f" % (px(x), py(ps[j - 1][1])))
            line.append("%.1f,%.1f" % (px(x), py(y)))
        if line:  # widths fall and every second series is dashed, so overlapping series stay visible
            out.append('<polyline fill="none" stroke="%s" stroke-width="%.1f"%s points="%s"/>'
                       % (c, max(1.2, 3.5 - 1.0 * i), ' stroke-dasharray="7,4"' if i % 2 else "", " ".join(line)))
        if markers:
            out.extend('<circle cx="%.1f" cy="%.1f" r="3" fill="%s"/>' % (px(x), py(y), c) for x, y in ps)
        out.append('<text x="%d" y="%d" fill="%s">%s</text>' % (W - R + 14, y0 + T + 14 + 16 * i, c, escape(label)))
    return out


def svg(parts, W, H):
    return "\n".join(['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" font-family="sans-serif" '
                      'font-size="11">' % (W, H), '<rect width="%d" height="%d" fill="white"/>' % (W, H)]
                     + parts + ["</svg>"]) + "\n"


def bars(title, groups, modes, metrics):
    """Horizontal grouped bars: one panel per metric, one block per group, one bar per mode.
    groups: [(group, {mode: {metric: value}})]; values in [0, 1]; a value that is not a number is
    printed as "not recorded" with no bar."""
    LW, PW, BH, GAP, T = 190, 300, 9, 10, 56
    W = LW + PW * len(metrics) + 20
    H = T + len(groups) * (BH * len(modes) + GAP) + 30
    out = ['<text x="10" y="18" font-weight="bold">%s</text>' % escape(title)]
    for i, m in enumerate(modes):
        out.append('<rect x="%d" y="26" width="10" height="10" fill="%s"/><text x="%d" y="35">%s</text>'
                   % (LW + 140 * i, COLOURS[i % len(COLOURS)], LW + 140 * i + 14, escape(m)))
    for pi, (metric, label) in enumerate(metrics):
        x0 = LW + PW * pi
        out.append('<text x="%d" y="%d">%s (0 to 1)</text>' % (x0, T - 6, escape(label)))
        out.append('<line x1="%d" y1="%d" x2="%d" y2="%d" stroke="black"/>' % (x0, T, x0, H - 30))
        for t in (0.0, 0.5, 1.0):
            out.append('<text x="%.1f" y="%d" text-anchor="middle">%s</text>' % (x0 + t * (PW - 60), H - 16, fmt(t)))
        y = T
        for g, vals in groups:
            for mi, mode in enumerate(modes):
                v = (vals.get(mode) or {}).get(metric)
                if num(v):
                    w = max(0.0, min(1.0, float(v))) * (PW - 60)
                    out.append('<rect x="%d" y="%d" width="%.1f" height="%d" fill="%s"/>'
                               % (x0, y, w, BH - 1, COLOURS[mi % len(COLOURS)]))
                    out.append('<text x="%.1f" y="%d" font-size="8">%.3f</text>' % (x0 + w + 3, y + BH - 2, v))
                else:
                    out.append('<text x="%d" y="%d" font-size="8">not recorded</text>' % (x0 + 3, y + BH - 2))
                y += BH
            y += GAP
    y = T
    for g, _ in groups:
        out.append('<text x="%d" y="%d" text-anchor="end">%s</text>' % (LW - 8, y + BH * len(modes) / 2 + 4, escape(g)))
        y += BH * len(modes) + GAP
    return svg(out, W, H)


# ------------------------------------------------------------------ the derivations
def timeline(samples, out, conv):
    keys = ["at", "visible", "inFlight", "dlqVisible", "desired", "running", "pending"]
    rows, n = [], 0
    for x in samples:
        at = D.to_utc(x["at"])
        n += at != x["at"]
        rows.append([at] + [x.get(k, "") for k in keys[1:]])
    out.add("timeline.csv", csv_text(keys, rows))
    conv["timeline.csv"] = n
    if not samples:
        return
    t0 = D.utc_seconds(samples[0]["at"])
    xs = [D.utc_seconds(s["at"]) - t0 for s in samples]
    parts = []
    for i, (what, unit, keys) in enumerate((
            ("Embedding queue", "messages", (("visible", "queue visible"), ("inFlight", "in flight"),
                                             ("dlqVisible", "DLQ visible"))),
            ("Embedding workers", "ECS tasks", (("desired", "workers desired"), ("running", "workers running"),
                                                ("pending", "workers pending"))))):
        series = [(label, [(x, s[key]) for x, s in zip(xs, samples) if num(s.get(key))]) for key, label in keys]
        parts += chart("%s (x: seconds after %s)" % (what, D.to_utc(samples[0]["at"])),
                       "seconds after the first sample (UTC)", unit, series, step=True, y0=340 * i)
    out.add("timeline.svg", svg(parts, 760, 680))


def levels(summary, out):
    rows, lat, thr = [], {"p50": [], "p95": [], "p99": []}, []
    for lvl, d in sorted(summary["perLevel"].items(), key=lambda kv: int(kv[0])):
        e = d["endToEndMs"]
        rows.append([lvl, d["queries"], d["answered"], d["errorRate"], e["p50"], e["p95"], e["p99"],
                     d["throughputQueriesPerSecond"], d["llmSynthesisMs"]["p95"], d["vectorQueryMs"]["p95"],
                     d["neptuneGraphCallsMs"]["p95"]])
        for p in lat:
            if num(e.get(p)):
                lat[p].append((int(lvl), e[p]))
        if num(d.get("throughputQueriesPerSecond")):
            thr.append((int(lvl), d["throughputQueriesPerSecond"]))
    out.add("levels.csv", csv_text(["clients", "queries", "answered", "errorRate", "p50Ms", "p95Ms", "p99Ms",
                                    "throughputQps", "llmP95Ms", "vectorP95Ms", "neptuneP95Ms"], rows))
    out.add("levels-latency.svg", svg(chart("End-to-end latency by concurrent clients", "concurrent clients",
                                            "end-to-end latency (ms)",
                                            [("p50", lat["p50"]), ("p95", lat["p95"]), ("p99", lat["p99"])],
                                            markers=True), 760, 340))
    out.add("levels-throughput.svg", svg(chart("Throughput by concurrent clients", "concurrent clients",
                                               "throughput (queries per second)", [("throughput", thr)],
                                               markers=True), 760, 340))


def modes(summary, out):
    agg = summary.get("aggregate") or {}
    groups, rows, extra = [], [], [k for k in E_METRICS]
    present = set()
    for kind, ms in agg.items():
        if not isinstance(ms, dict) or not ms or not all(isinstance(v, dict) for v in ms.values()):
            continue  # the unsupported group holds counts, not per-mode metrics (answers.csv)
        order = [m for m in MODE_ORDER if m in ms] + sorted(m for m in ms if m not in MODE_ORDER)
        groups.append((kind, {m: {"recall": ms[m].get("meanRecall", ms[m].get("recall")),
                                  "hitRate": ms[m].get("hitRate")} for m in order}))
        for m in order:
            v = ms[m]
            present.update(k for k in extra if k in v)
            rows.append((kind, m, v))
    cols = [k for k in extra if k in present]
    out.add("modes.csv", csv_text(["queryKind", "mode", "queries", "meanRecall", "hitRate"] + cols,
                                  [[k, m, v.get("queries", ""), v.get("meanRecall", v.get("recall", "")), v.get("hitRate", "")]
                                   + [v.get(c, "") for c in cols] for k, m, v in rows]))
    mode_names = [m for m in MODE_ORDER if any(m in g[1] for g in groups)] + sorted(
        {m for _, g in groups for m in g if m not in MODE_ORDER})
    if groups:
        out.add("modes.svg", bars("Retrieval modes per query group (%s)" % summary.get("version", summary.get("schema")),
                                  groups, mode_names, [("recall", "mean recall"), ("hitRate", "hit rate")]))
    answered = summary.get("answeredByGroup")
    uns = agg.get("unsupported")
    if isinstance(answered, dict) or isinstance(uns, dict):
        arows = [[g, v.get("queries", ""), v.get("answered", ""), v.get("abstained", ""), "", ""]
                 for g, v in (answered or {}).items() if isinstance(v, dict)]
        if isinstance(uns, dict):
            arows.append(["unsupported", uns.get("queries", ""), "", uns.get("abstained", ""), uns.get("withClaims", ""),
                          uns.get("abstentionNotRecorded", "")])
        out.add("answers.csv", csv_text(["queryGroup", "queries", "answered", "abstained", "withClaims",
                                         "abstentionNotRecorded"], arows))


def capacity(c, out, conv):
    rows, panels, n = [], [], 0
    for label in ("hadoopCluster", "sparkCluster"):
        cap = (c.get(label) or {}).get("capacity")
        if not isinstance(cap, dict):
            continue
        tl = cap.get("timeline", [])
        prov, req, run, provc = 0, [], [], []
        t0 = D.utc_seconds(tl[0]["at"]) if tl else 0.0
        for e in tl:
            at = D.to_utc(e["at"])
            n += at != e["at"]
            prov += e["event"] == "provisioned"
            rows.append([label, at, e["at"], e["event"], e["group"], e["market"], e["instancesRequestedOrRunning"],
                         e["instancesRunning"], prov])
            x = D.utc_seconds(e["at"]) - t0
            req.append((x, e["instancesRequestedOrRunning"]))
            run.append((x, e["instancesRunning"]))
            provc.append((x, prov))
        if tl:
            panels.append(("%s (x: seconds after %s)" % (label, D.to_utc(tl[0]["at"])),
                           [("requested or running", req), ("provisioned (cumulative)", provc),
                            ("running (provisioned, not released)", run)]))
    out.add("capacity.csv", csv_text(["cluster", "at", "atRaw", "event", "group", "market", "requestedOrRunning",
                                      "running", "provisionedCumulative"], rows))
    conv["capacity.csv"] = n
    if panels:
        parts = []
        for i, (title, series) in enumerate(panels):
            parts += chart("EMR capacity: " + title, "seconds after the first instance event (UTC)", "instances",
                           series, step=True, y0=340 * i)
        out.add("capacity.svg", svg(parts, 760, 340 * len(panels)))


def emr_metrics(sources, out, conv):
    """sources: [(cluster, raw-relative path, parsed GetMetricData output)]. Writes emr-metrics.csv
    (every label, every point) and emr-metrics.svg; returns the provenance counters per cluster."""
    rows, n, prov, parts, k = [], 0, {}, [], 0
    for cluster, rel, doc in sources:
        results = doc.get("MetricDataResults") if isinstance(doc, dict) else None
        if not isinstance(results, list):
            raise ValueError("%s: no MetricDataResults list" % rel)
        series, labels = {}, {}
        for r in results:
            label = r.get("Label") if isinstance(r, dict) else None
            if not isinstance(label, str) or not label or label in labels:
                raise ValueError("%s: a metric label is missing or repeated: %r" % (rel, label))
            ts, vs = r.get("Timestamps"), r.get("Values")
            if not isinstance(ts, list) or not isinstance(vs, list) or len(ts) != len(vs) or not all(num(v) for v in vs):
                raise ValueError("%s: %s: Timestamps and Values are not equal-length lists of numbers" % (rel, label))
            pts = sorted(((D.utc_seconds(t), D.to_utc(t), t, v) for t, v in zip(ts, vs)), key=lambda p: p[0])
            for _, at, at_raw, v in pts:
                n += at != at_raw
                rows.append([cluster, label, at, at_raw, v])
            series[label] = pts
            peak = max(pts, key=lambda p: p[3]) if pts else None  # the first point (in time) with the maximum
            labels[label] = {"points": len(pts), "statusCode": r.get("StatusCode", "not recorded"),
                             "max": peak[3] if peak else "not recorded",
                             "firstMaxAt": peak[1] if peak else "not recorded"}
        prov[cluster] = {"source": rel, "labels": labels, "labelCount": len(labels),
                         "pointCount": sum(x["points"] for x in labels.values()),
                         "labelsWithNoPoints": [lb for lb in labels if labels[lb]["points"] == 0],
                         "messages": doc.get("Messages", "not recorded")}
        first = min((p for ps in series.values() for p in ps), key=lambda p: p[0], default=None)
        if first is None:
            continue  # no point at all: the CSV and provenance.json say so; there is nothing to plot
        span = max(p[0] for ps in series.values() for p in ps) - first[0]
        for name, unit, wanted in EMR_PANELS:
            panel = []
            for lb in wanted:
                ps = series.get(lb)
                legend = lb if ps else ("%s (0 points)" % lb if ps is not None else "%s (not in the raw file)" % lb)
                panel.append((legend, [(p[0] - first[0], p[3]) for p in ps or []]))
            parts += chart("EMR %s, %s (x: seconds after %s)" % (name, cluster, first[1]),
                           "seconds after the first CloudWatch point (UTC; shared by the panels)", unit, panel,
                           markers=True, y0=340 * k, xspan=span)
            k += 1
    out.add("emr-metrics.csv", csv_text(["cluster", "label", "at", "atRaw", "value"], rows))
    conv["emr-metrics.csv"] = n
    if parts:
        out.add("emr-metrics.svg", svg(parts, 760, 340 * k))
    return prov


def raw_label(arg):
    if not os.path.isabs(arg) and ".." not in arg.split(os.sep):
        return os.path.normpath(arg)
    real = os.path.realpath(arg)
    return os.path.relpath(real, REPO) if real.startswith(REPO + os.sep) else "<outside the repository>/" + os.path.basename(real)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--raw", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--run-record", help="the run's run-record.json; its status goes into provenance.json")
    a = p.parse_args()
    raw = os.path.realpath(a.raw)
    out_real = os.path.realpath(a.out)
    if out_real == raw or out_real.startswith(raw + os.sep):
        sys.exit("--out is inside --raw; derived output is never written into a raw directory")
    sums = None
    if os.path.isfile(os.path.join(raw, "SHA256SUMS")):
        sums = {}
        with open(os.path.join(raw, "SHA256SUMS")) as f:
            for line in f:
                h, _, rel = line.rstrip("\n").partition("  ")
                sums[rel] = h
    run_record = {"status": "not recorded", "from": "no --run-record given"}
    if a.run_record:
        with open(a.run_record) as f:
            rec = json.load(f)
        od = rec.get("outputDir")
        if od is not None and os.path.realpath(od) != raw:
            sys.exit("the run record names outputDir %r, not --raw: refusing" % od)
        run_record = {"status": rec.get("status", "not recorded"), "exitCode": rec.get("exitCode", "not recorded"),
                      "from": raw_label(a.run_record), "sha256": sha(a.run_record)}
    out = Out(a.out, D.known_accounts_in_dirs([raw]))
    used, conv, unlisted = {}, {}, []

    def use(name):
        path = os.path.join(raw, name)
        if not os.path.isfile(path):
            return None
        h = sha(path)
        if sums is not None:
            if name not in sums:
                unlisted.append(name)
            elif sums[name] != h:
                sys.exit("raw file %s differs from the raw SHA256SUMS: refusing" % name)
        used[name] = h
        return path

    try:
        samples_p = use("samples.jsonl")
        if samples_p:
            timeline(jsonl(samples_p), out, conv)
        summary_p = use("summary.json")
        summary = {}
        if summary_p:
            with open(summary_p) as f:
                summary = json.load(f)
        if summary.get("schema") == "experiment-d-summary-v1":
            levels(summary, out)
        if summary.get("schema") in ("experiment-e-summary-v1", "experiment-e-summary-v2", "experiment-e-summary-v3"):
            modes(summary, out)
        coll_p = use("collected-summary.json")
        if coll_p:
            with open(coll_p) as f:
                capacity(json.load(f), out, conv)
        emr_sources = []
        if os.path.isdir(os.path.join(raw, "emr")):
            for sub in sorted(os.listdir(os.path.join(raw, "emr"))):
                rel = "emr/%s/%s" % (sub, EMR_METRICS_FILE)
                metrics_p = use(rel)
                if metrics_p:
                    with open(metrics_p) as f:
                        emr_sources.append((sub + "Cluster", rel, json.load(f)))
        emr_prov = emr_metrics(emr_sources, out, conv) if emr_sources else None
        prov = {"deriveVersion": DERIVE_VERSION, "derivedOutputRule": D.RULE, "rawDirectory": raw_label(a.raw),
                "rawSha256Sums": "verified for every input used" if sums is not None and not unlisted else
                ("absent (inputs hashed at derive time)" if sums is None else
                 "inputs not listed in the raw SHA256SUMS: %s" % ", ".join(unlisted)),
                "rawInputsSha256": used, "runRecord": run_record, "outputs": sorted([n for n, _ in out.pending] + ["provenance.json"]),
                "timezone": TZ_NOTE_EMR if emr_prov is not None else TZ_NOTE,
                "timestampsConvertedToUtc": conv, "accountIdsMasked": dict(out.masked),
                "knownAccountIdCount": len(out.known)}
        if emr_prov is not None:
            prov["emrMetrics"] = emr_prov
        out.add("provenance.json", json.dumps(prov, indent=2, sort_keys=True) + "\n")
    except ValueError as e:
        print("::fail:: %s" % e, file=sys.stderr)
        return 2
    except D.AccountIdLeak as e:
        print("::fail:: %s; nothing written" % e, file=sys.stderr)
        return 3
    out.write_all()
    for n in sorted(out.written):
        print(n)
    return 0


if __name__ == "__main__":
    sys.exit(main())
