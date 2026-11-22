#!/usr/bin/env python3
"""Offline: combines the four stage runs of Experiment A (or B) into ONE experiment report
(owner: experiment-engineer; rule experiment-combine/1). The stages are one experiment
(README Phase 15); this script checks that they form one unbroken chain and writes a derived
summary into a NEW directory. It reads only raw stage outputs and never changes them.

Usage: python3 -I experiments/pipeline/combine_stages.py --stage-dir <hadoop out> --stage-dir <er out>
       --stage-dir <spark out> --stage-dir <loader out> --out <new dir>
       [--emr-node-usd-per-hour 0.193] [--er-task-usd-per-hour 0.06586] [--loader-task-usd-per-hour 0.0283]

Checks (a failed check is reported in the summary as chainProblems; the summary is still written):
every stage's SHA256SUMS verifies; stages are hadoop, er, spark, loader in that order; each stage's
previousStage.outputDir is the stage before it; experiment, snapshot, attempt and capacity agree;
run IDs carried forward agree. Cost estimate (a calculation from public prices, not a bill):
EMR instance-hours from list-instances timelines x the node price, batch task minutes x the task
price; model, Voyage, Neptune I/O, S3 and DynamoDB are listed as not estimated here.
"""

import argparse
import datetime
import hashlib
import json
import os
import sys

ORDER = ("hadoop", "er", "spark", "loader")
NR = "not recorded"


def sha(p):
    with open(p, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def verify(root):
    bad = []
    with open(os.path.join(root, "SHA256SUMS")) as f:
        for line in f:
            h, _, rel = line.rstrip("\n").partition("  ")
            p = os.path.join(root, rel)
            if not os.path.isfile(p) or sha(p) != h:
                bad.append(rel)
    return bad


def ts(s):
    return datetime.datetime.fromisoformat(str(s).replace("Z", "+00:00"))


def hours(a, b):
    try:
        return max(0.0, (ts(b) - ts(a)).total_seconds() / 3600.0)
    except (ValueError, TypeError):
        return None


def withheld_of(loader):
    """The experiment's withheld-by-cap count: from the loader pass that wrote the vectors; a pass
    that found the vector step already COMPLETED points at that pass (review final finding 2)."""
    if not isinstance(loader, dict):
        return {"value": NR, "from": NR}
    v = loader.get("vectorsWithheldByCap")
    if isinstance(v, (int, float)) and not isinstance(v, bool):
        return {"value": v, "vectorCap": loader.get("vectorCap"), "from": "this experiment's loader pass"}
    w = loader.get("withheldFromWritingPass")
    if isinstance(w, dict):
        wv = w.get("vectorsWithheldByCap")
        return {"value": wv if isinstance(wv, (int, float)) and not isinstance(wv, bool) else NR,
                "vectorCap": w.get("vectorCap") if w.get("vectorCap") is not None else NR,
                "from": "the writing pass %s (%s)" % (w.get("pass"), w.get("dir"))}
    return {"value": NR, "from": str(v)}


def load(p):
    with open(p) as f:
        return json.load(f)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--stage-dir", action="append", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--emr-node-usd-per-hour", type=float, default=0.193)
    ap.add_argument("--er-task-usd-per-hour", type=float, default=0.06586)
    ap.add_argument("--loader-task-usd-per-hour", type=float, default=0.0283)
    ap.add_argument("--allow-offline-test-run", action="store_true",
                    help="combine offline test runs anyway (they stay flagged in offlineTestRuns)")
    a = ap.parse_args()
    if os.path.exists(a.out) and os.listdir(a.out):
        sys.exit("--out exists and is not empty")
    problems, stages, inputs = [], [], {}
    for d in a.stage_dir:
        bad = verify(d)
        if bad:
            problems.append("%s: files differ from SHA256SUMS: %s" % (d, ", ".join(bad)))
        r = load(os.path.join(d, "stage-result.json"))
        c = load(os.path.join(d, "collected-summary.json")) if os.path.isfile(os.path.join(d, "collected-summary.json")) else {}
        inputs[d] = {"stageResultSha256": sha(os.path.join(d, "stage-result.json")), "sha256sumsSha256": sha(os.path.join(d, "SHA256SUMS"))}
        stages.append((d, r, c))
    offline = []
    for d, _, _ in stages:
        p = os.path.join(d, "run-context.json")
        ctx = load(p) if os.path.isfile(p) else {}
        if ctx.get("offlineTestRun") or ctx.get("toolOverridesPresent"):
            offline.append({"dir": d, "toolOverridesPresent": ctx.get("toolOverridesPresent")})
    if offline and not a.allow_offline_test_run:
        problems.append("%d stage run(s) are OFFLINE TEST runs with tool overrides; not experiment evidence" % len(offline))
    sums = {}
    for _, r, _ in stages:
        for k, v in (r.get("inputChecksums") or {}).items() if isinstance(r.get("inputChecksums"), dict) else []:
            sums.setdefault(k, set()).add(v)
    for k, vs in sorted(sums.items()):
        if len(vs) > 1:
            problems.append("staged input %s has different checksums across stages" % k)
    names = [r.get("stage") for _, r, _ in stages]
    if tuple(names) != ORDER:
        problems.append("stages are %s, expected %s" % (names, list(ORDER)))
    for k in ("experiment", "snapshot", "attempt", "capacity"):
        vals = {json.dumps(r.get(k)) for _, r, _ in stages}
        if len(vals) != 1:
            problems.append("%s differs between stages: %s" % (k, sorted(vals)))
    for (d0, r0, _), (d1, r1, _) in zip(stages, stages[1:]):
        prev = (r1.get("previousStage") or {}).get("outputDir")
        if not prev or not os.path.realpath(d0).endswith(prev):
            problems.append("%s does not name %s as its previous stage (%s)" % (r1.get("stage"), d0, prev))
        for k, v in (r0.get("ids") or {}).items():
            if v and (r1.get("ids") or {}).get(k) != v:
                problems.append("run ID %s changed between %s and %s" % (k, r0.get("stage"), r1.get("stage")))
    by = {r.get("stage"): (r, c) for _, r, c in stages}
    cost, notes = 0.0, []
    for label in ("hadoop", "spark"):
        cap = ((by.get(label, ({}, {}))[1].get("%sCluster" % label) or {}).get("capacity"))
        if isinstance(cap, dict):
            h = 0.0
            for i in cap.get("instances", []):
                x = hours(i.get("createdAt"), i.get("endedAt"))
                if x is None:
                    notes.append("%s instance %s has no end time; not costed" % (label, i.get("instanceId")))
                else:
                    h += x
            cost += h * a.emr_node_usd_per_hour
            notes.append("%s EMR instance-hours %.3f x %.3f USD" % (label, h, a.emr_node_usd_per_hour))
    for label, price in (("er", a.er_task_usd_per_hour), ("loader", a.loader_task_usd_per_hour)):
        w = by.get(label, ({}, {}))[0].get("window")
        if isinstance(w, dict) and hours(w.get("start"), w.get("end")) is not None:
            h = hours(w["start"], w["end"])
            cost += h * price
            notes.append("%s task window %.3f h x %.5f USD (upper bound: the window includes polling)" % (label, h, price))
    hc = by.get("hadoop", ({}, {}))[1]
    summary = {
        "schema": "experiment-combined-v1", "rule": "experiment-combine/1",
        "oneExperiment": "the four stages are one experiment, reported together; no code or configuration change "
                         "between stages (checked by stage_run.py and here)",
        "experiment": stages[0][1].get("experiment") if stages else NR,
        "chainProblems": problems, "offlineTestRuns": offline,
        "inputChecksums": {k: sorted(v) for k, v in sorted(sums.items())} if sums else NR, "stageStatus": {r.get("stage"): r.get("status") for _, r, _ in stages},
        "labels": {r.get("stage"): r.get("label") for _, r, _ in stages},
        "headShas": {r.get("stage"): r.get("headSha") for _, r, _ in stages},
        "ids": stages[-1][1].get("ids") if stages else NR,
        "windows": {r.get("stage"): r.get("window") for _, r, _ in stages},
        "hadoop": {k: (hc.get("hadoop") or {}).get(k, NR) if isinstance(hc.get("hadoop"), dict) else NR
                   for k in ("workCounters", "frameworkTotals", "frameworkNotRecordedForJobs", "elapsedMillisPerJob")},
        "firstRunChecks": [s.get("checks") for s in ((hc.get("hadoopCluster") or {}).get("steps") or [])],
        "exportManifestPresent": hc.get("exportManifestPresent", NR),
        # P15-WO-40: the Hadoop stage's candidate cap K (0 = off); "not recorded" for a stage result
        # written before the flag existed
        "hadoopMaxCandidatesPerMember": by.get("hadoop", ({}, {}))[0].get("hadoopMaxCandidatesPerMember", NR),
        "er": by.get("er", ({}, {}))[1].get("er", NR),
        "spark": by.get("spark", ({}, {}))[1].get("spark", NR),
        "sparkFirstRunChecks": [s.get("checks") for s in (((by.get("spark", ({}, {}))[1]).get("sparkCluster") or {}).get("steps") or [])],
        "capacity": {lbl: (by.get(lbl, ({}, {}))[1].get("%sCluster" % lbl) or {}).get("capacity", NR) for lbl in ("hadoop", "spark")},
        "loader": by.get("loader", ({}, {}))[1].get("loader", NR),
        "vectorsWithheldByCap": withheld_of(by.get("loader", ({}, {}))[1].get("loader")),
        "costEstimateUsd": round(cost, 4), "costNotes": notes + [
            "not estimated here: Anthropic (ER adjudication), Voyage, Neptune I/O, S3, DynamoDB, CloudWatch; see the "
            "provider consoles and the model-call logs"],
        "inputs": inputs,
    }
    os.makedirs(a.out, exist_ok=True)
    fd = os.open(os.path.join(a.out, "experiment-summary.json"), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
    with os.fdopen(fd, "w") as f:
        f.write(json.dumps(summary, indent=2, sort_keys=True) + "\n")
    print("chain problems: %d; stages %s; cost estimate %.4f USD" % (len(problems), summary["stageStatus"], cost))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
