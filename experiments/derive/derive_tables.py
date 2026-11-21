#!/usr/bin/env python3
"""Derived tables and plots from RAW experiment output (owner: experiment-engineer; rule
experiment-derive/1). Offline; reads only the raw directory given and writes only into a NEW
--out directory (create-only), so derived files can be regenerated at any time and never touch the
raw files.

Usage: python3 -I experiments/derive/derive_tables.py --raw <outputDir of one run> --out <new dir>

Writes, depending on what the raw directory holds:
  provenance.json     the raw directory, the sha256 of every raw input used, this rule version
  timeline.csv        C/F: samples.jsonl as CSV (at, visible, inFlight, dlqVisible, desired, running)
  timeline.svg        C/F: queue depth and worker counts over time (UTC)
  levels.csv          D: per-level queries, error rate, p50/p95/p99 end-to-end latency, throughput
  modes.csv           E: per query kind and mode, mean recall and hit rate
  capacity.csv        A/B: EMR instances requested and running over time (collected-summary.json)
"""

import argparse
import csv
import datetime
import hashlib
import io
import json
import os
import sys

DERIVE_VERSION = "experiment-derive/1"


def sha(path):
    return hashlib.sha256(open(path, "rb").read()).hexdigest()


class Out:
    def __init__(self, root):
        if os.path.exists(root) and os.listdir(root):
            sys.exit("--out %s exists and is not empty; derived output is written to a new directory" % root)
        os.makedirs(root, exist_ok=True)
        self.root = root
        self.written = []

    def write(self, name, text):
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


def ts(s):
    return datetime.datetime.strptime(s[:19], "%Y-%m-%dT%H:%M:%S")


def svg_timeline(samples, series, title):
    """A minimal line chart (stdlib only): x = seconds since the first sample, one polyline per
    series; values that are not numbers are skipped."""
    if not samples:
        return None
    t0 = ts(samples[0]["at"])
    xs = [(ts(s["at"]) - t0).total_seconds() for s in samples]
    ymax = max([s.get(k) for s in samples for k, _ in series if isinstance(s.get(k), int)] or [1]) or 1
    xmax = max(xs) or 1
    W, H, L, B = 760, 320, 50, 40
    colours = ["#1f77b4", "#d62728", "#2ca02c", "#9467bd", "#ff7f0e"]
    parts = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" font-family="sans-serif" font-size="11">' % (W, H),
             '<text x="%d" y="16">%s (x: seconds after %sZ; y max %d)</text>' % (L, title, samples[0]["at"][:19], ymax),
             '<line x1="%d" y1="%d" x2="%d" y2="%d" stroke="black"/>' % (L, H - B, W - 10, H - B),
             '<line x1="%d" y1="30" x2="%d" y2="%d" stroke="black"/>' % (L, L, H - B)]
    for i, (key, label) in enumerate(series):
        pts = ["%.1f,%.1f" % (L + x / xmax * (W - L - 20), (H - B) - s[key] / ymax * (H - B - 40))
               for x, s in zip(xs, samples) if isinstance(s.get(key), int)]
        if pts:
            parts.append('<polyline fill="none" stroke="%s" stroke-width="1.5" points="%s"/>' % (colours[i % 5], " ".join(pts)))
        parts.append('<text x="%d" y="%d" fill="%s">%s</text>' % (W - 200, 40 + 14 * i, colours[i % 5], label))
    parts.append("</svg>\n")
    return "\n".join(parts)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--raw", required=True)
    p.add_argument("--out", required=True)
    a = p.parse_args()
    raw = os.path.realpath(a.raw)
    out = Out(a.out)
    used = {}

    samples_p = os.path.join(raw, "samples.jsonl")
    if os.path.isfile(samples_p):
        used["samples.jsonl"] = sha(samples_p)
        s = jsonl(samples_p)
        keys = ["at", "visible", "inFlight", "dlqVisible", "desired", "running", "pending"]
        out.write("timeline.csv", csv_text(keys, [[x.get(k, "") for k in keys] for x in s]))
        svg = svg_timeline(s, [("visible", "queue visible"), ("inFlight", "in flight"), ("running", "workers running"),
                               ("desired", "workers desired"), ("dlqVisible", "DLQ visible")], "Embedding queue and workers")
        if svg:
            out.write("timeline.svg", svg)

    summary_p = os.path.join(raw, "summary.json")
    summary = json.load(open(summary_p)) if os.path.isfile(summary_p) else {}
    if summary:
        used["summary.json"] = sha(summary_p)
    if summary.get("schema") == "experiment-d-summary-v1":
        rows = []
        for lvl, d in sorted(summary["perLevel"].items(), key=lambda kv: int(kv[0])):
            e = d["endToEndMs"]
            rows.append([lvl, d["queries"], d["answered"], d["errorRate"], e["p50"], e["p95"], e["p99"],
                         d["throughputQueriesPerSecond"], d["llmSynthesisMs"]["p95"], d["vectorQueryMs"]["p95"],
                         d["neptuneGraphCallsMs"]["p95"]])
        out.write("levels.csv", csv_text(["clients", "queries", "answered", "errorRate", "p50Ms", "p95Ms", "p99Ms",
                                          "throughputQps", "llmP95Ms", "vectorP95Ms", "neptuneP95Ms"], rows))
    if summary.get("schema") == "experiment-e-summary-v1":
        rows = []
        for kind, modes in summary["aggregate"].items():
            for mode, v in modes.items():
                rows.append([kind, mode, v["queries"], v["meanRecall"], v["hitRate"]])
        out.write("modes.csv", csv_text(["queryKind", "mode", "queries", "meanRecall", "hitRate"], rows))
    coll_p = os.path.join(raw, "collected-summary.json")
    if os.path.isfile(coll_p):
        used["collected-summary.json"] = sha(coll_p)
        c = json.load(open(coll_p))
        rows = []
        for label in ("hadoopCluster", "sparkCluster"):
            cap = (c.get(label) or {}).get("capacity")
            if isinstance(cap, dict):
                for e in cap.get("timeline", []):
                    rows.append([label, e["at"], e["event"], e["group"], e["market"], e["instancesRequestedOrRunning"],
                                 e["instancesRunning"]])
        out.write("capacity.csv", csv_text(["cluster", "at", "event", "group", "market", "requestedOrRunning", "running"], rows))
    out.write("provenance.json", json.dumps({"deriveVersion": DERIVE_VERSION, "rawDirectory": raw, "rawInputsSha256": used,
                                             "outputs": sorted(out.written + ["provenance.json"])}, indent=2) + "\n")
    for n in sorted(out.written):
        print(n)


if __name__ == "__main__":
    main()
