#!/usr/bin/env python3
"""Group 5, performance and elasticity (D6), from the frozen Phase 15 D-r1, C, C-r2, C-r3, F, A,
B1 and B3 data (owner: experiment-engineer; rule p16-performance/2). Offline, read-only; nothing
is re-run.

Definitions (written in the manifest before any run):
  * D-r1 per client level (levels.jsonl start and end events): queries; answered = postStatus 200
    (a synchronous answer: D-r1 records no resultStatus and no jobState for it) OR postStatus 202
    with resultStatus 200 AND jobState SUCCEEDED (a missing jobState is not success; review B
    finding 7); errors = queries - answered (any other outcome), error rate =
    errors / queries; throughput = answered / (level end - level start) in seconds (the
    collector's recorded throughputQueriesPerSecond is shown next to it); end-to-end latency
    (endToEndMs) p50, p95, p99 by p16-percentile/1 over answered queries, with p16-bootstrap/1
    intervals over queries; p99 equals the maximum when fewer than 100 queries; stage latencies
    (explain stageLatencyMs) p50 and p95 per stage.
  * API scaling: scale-out and scale-in activities of the API service in D-r1's collection
    window (summary.collected.apiScaling). None happened: reported as a documented limitation.
  * Embedding worker (C runs and F): scaleOutTriggerDelay = first scale-out activity start -
    first send; scaleOutActivityDuration = its end - start; sendToFirstWorkerStart = first worker
    run startedAt - first send; drainSeconds as recorded; scaleInDelay = scale-in activity start
    - finishedAt of the last worker run that received a message. "not recorded" when an input is
    missing, never 0.
  * Recovery (F): poisonToDeadLetter = phase 3-poison-in-dlq condition time - phase
    1-valid-and-poison send time; recoveryTime = phase 4-drained condition time - phase
    3-recovery send time; DLQ delta and worker totals as recorded.
  * EMR (A1-r5, A3-r5, B1 attempts 7 and 8 = raw-run-03 and raw-run-04, B3): per instance
    provisioningDelay = readyAt - createdAt; initialCapacityReady = latest readyAt of the instances
    created before the first readyAt - earliest createdAt; scaleOut = instances created after the
    first readyAt, each with its provisioning delay; scaleIn = released timeline events; stage
    wall time from the run record. Spread across the two B1 attempts: min, max and mean; a single
    run is labelled as one run.
  * Estimated cost: the combined A and B costEstimateUsd and their costNotes components (EMR
    instance-hours x price, ER and loader task windows), D and E model-call list-price
    estimates from the call log; C and F have no cost estimate in their raw data (their approved
    cost bounds are shown). Largest cost drivers: the parsed components sorted by USD.
  * Run status: every run carries its run-record status; FAILED runs are reported, not dropped.
"""

import argparse
import datetime
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import p16lib as L  # noqa: E402

RULE = "p16-performance/2"


def ts(s):
    if not isinstance(s, str) or not s or s == L.NOT_RECORDED:
        return None
    s = s.strip()
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    m = re.match(r"^(.*T\d\d:\d\d:\d\d)(\.\d+)?(.*)$", s)
    if m and m.group(2) and len(m.group(2)) > 7:
        s = m.group(1) + m.group(2)[:7] + m.group(3)
    try:
        d = datetime.datetime.fromisoformat(s)
    except ValueError:
        return None
    if d.tzinfo is None:
        return None
    return d


def secs(a, b):
    if a is None or b is None:
        return L.NOT_RECORDED
    return round((b - a).total_seconds(), 3)


def status_of(path):
    d = L.load_json(path)
    return {"status": d.get("status", L.NOT_RECORDED), "exitCode": d.get("exitCode", L.NOT_RECORDED),
            "startedAt": d.get("startedAt"), "endedAt": d.get("endedAt"), "costBoundUsd": d.get("costBoundUsd", L.NOT_RECORDED)}


def dist(values, seed, resamples, conf):
    out = {"count": len(values)}
    for p in (50, 95, 99):
        b = L.bootstrap(values, lambda xs, pp=p: L.percentile(xs, pp), seed, resamples, conf)
        out["p%d" % p] = b["estimate"]
        out["p%dBootstrap95" % p] = {"lower": b["lower"], "upper": b["upper"]}
    out["max"] = max(values) if values else None
    out["mean"] = L.r6(L.mean(values))
    out["p99IsMax"] = len(values) < 100
    return out


def d_levels(m, inp):
    bs = m["statistics"]["bootstrap"]
    queries = L.load_jsonl(inp.path("d.queries"))
    levels = L.load_jsonl(inp.path("d.levels"))
    summary = L.load_json(inp.path("d.summary"))
    win = {}
    for e in levels:
        w = win.setdefault(e["level"], {})
        w[e["event"]] = e
    out = {}
    for lv in sorted(win):
        rows = [q for q in queries if q.get("level") == lv]
        sync = [q for q in rows if q.get("postStatus") == 200]
        handed = [q for q in rows if q.get("postStatus") == 202 and q.get("resultStatus") == 200 and q.get("jobState") == "SUCCEEDED"]
        ans = sync + handed
        start, end = ts(win[lv].get("start", {}).get("at")), ts(win[lv].get("end", {}).get("at"))
        wall = (end - start).total_seconds() if start and end else None
        stages = {}
        keys = sorted({k for q in ans for k in (q.get("stageLatencyMs") or {})})
        for k in keys:
            vals = [q["stageLatencyMs"][k] for q in ans if isinstance((q.get("stageLatencyMs") or {}).get(k), (int, float))]
            stages[k] = {"count": len(vals), "p50": L.percentile(vals, 50), "p95": L.percentile(vals, 95)}
        rec = (summary.get("perLevel") or {}).get(str(lv), {})
        out[str(lv)] = {
            "clients": lv, "cap": win[lv].get("start", {}).get("cap"), "queries": len(rows), "answered": len(ans),
            "answeredSynchronous": len(sync), "answeredHandedOff": len(handed),
            "errors": len(rows) - len(ans), "errorRate": L.proportion(len(rows) - len(ans), len(rows)),
            "levelWallSeconds": wall,
            "throughputAnsweredPerSecond": L.r6(len(ans) / wall) if wall else L.NOT_RECORDED,
            "throughputRecordedByCollector": rec.get("throughputQueriesPerSecond", L.NOT_RECORDED),
            "endToEndMs": dist([q["endToEndMs"] for q in ans if isinstance(q.get("endToEndMs"), (int, float))],
                               bs["seed"], bs["resamples"], bs["confidence"]),
            "postStatusCounts": _count(q.get("postStatus") for q in rows),
            "stageLatencyMs": stages,
        }
    api = (summary.get("collected") or {}).get("apiScaling") or {}
    return {"levels": out, "status": status_of(inp.path("d.runRecord")),
            "apiScaling": {"scaleOut": api.get("scaleOut", L.NOT_RECORDED), "scaleIn": api.get("scaleIn", L.NOT_RECORDED),
                           "events": len(api.get("events") or []), "window": api.get("window"),
                           "baseline": summary.get("apiBaseline"), "afterLastLevel": summary.get("apiAfterLastLevel"),
                           "limitation": "the API service's autoscaling never triggered in D-r1 (one task throughout); reported, not retested (human, 2026-11-23)"},
            "modelCostUsdFromCallLog": summary.get("modelCostUsdFromCallLog", L.NOT_RECORDED),
            "modelCostUsdEstimate": summary.get("modelCostUsdEstimate", L.NOT_RECORDED)}


def _count(it):
    out = {}
    for x in it:
        out[str(x)] = out.get(str(x), 0) + 1
    return out


def worker_scaling(summary, recheck=None):
    col = summary.get("collected") or {}
    ev = list((col.get("scaling") or {}).get("events") or [])
    if recheck is not None:
        ev = [{"description": a.get("Description"), "cause": a.get("Cause"), "startTime": a.get("StartTime"),
               "endTime": a.get("EndTime"), "statusCode": a.get("StatusCode")}
              for a in (recheck.get("ScalingActivities") or [])]
    first_send = ts(summary.get("firstSendAt"))
    outs = sorted([e for e in ev if "desired count to 1" in (e.get("description") or "")], key=lambda e: e.get("startTime") or "")
    ins = sorted([e for e in ev if "desired count to 0" in (e.get("description") or "")], key=lambda e: e.get("startTime") or "")
    runs = ((col.get("worker") or {}).get("runDetails")) or []
    starts = sorted(ts(r.get("startedAt")) for r in runs if ts(r.get("startedAt")))
    busy = [r for r in runs if ((r.get("counters") or {}).get("received") or 0) > 0]
    last_busy_end = max((ts(r.get("finishedAt")) for r in busy if ts(r.get("finishedAt"))), default=None)
    so = outs[0] if outs else {}
    si = ins[0] if ins else {}
    return {
        "firstSendAt": summary.get("firstSendAt", L.NOT_RECORDED),
        "scaleOutTriggerDelaySeconds": secs(first_send, ts(so.get("startTime"))),
        "scaleOutActivityDurationSeconds": secs(ts(so.get("startTime")), ts(so.get("endTime"))),
        "sendToFirstWorkerStartSeconds": secs(first_send, starts[0] if starts else None),
        "drainSeconds": summary.get("drainSeconds", L.NOT_RECORDED),
        "scaleInDelaySeconds": secs(last_busy_end, ts(si.get("startTime"))),
        "scaleInActivityStatus": si.get("statusCode", L.NOT_RECORDED),
        "workerRunsRecorded": len(runs),
        "throughputMessagesPerSecond": summary.get("throughputMessagesPerSecond", L.NOT_RECORDED),
        "messagesSent": summary.get("messagesSent", L.NOT_RECORDED),
        "peakRunningWorkers": summary.get("peakRunningWorkers", L.NOT_RECORDED),
        "summaryStatus": summary.get("status", L.NOT_RECORDED),
        "scalingEventsSource": "recheck" if recheck is not None else "summary",
    }


def recovery(m, inp):
    s = L.load_json(inp.path("f.summary"))
    ph = L.load_jsonl(inp.path("f.phases"))
    at = {}
    for p in ph:
        key = p.get("phase") + ("/" + p["event"] if p.get("event") else "")
        at.setdefault(key, ts(p.get("at")))
    out = worker_scaling(s)
    out.update({
        "poisonToDeadLetterSeconds": secs(at.get("1-valid-and-poison"), at.get("3-poison-in-dlq/condition-met")),
        "validProcessedAfterSendSeconds": secs(at.get("1-valid-and-poison"), at.get("2-valid-processed/condition-met")),
        "recoveryTimeSeconds": secs(at.get("3-recovery"), at.get("4-drained/condition-met")),
        "dlqDelta": (s.get("dlqVisibleAtEnd") - s.get("dlqVisibleBaseline")) if isinstance(s.get("dlqVisibleAtEnd"), int) and isinstance(s.get("dlqVisibleBaseline"), int) else L.NOT_RECORDED,
        "expectedFromContract": s.get("expectedFromContract"), "observedWorkerTotals": s.get("observedWorkerTotals"),
        "status": status_of(inp.path("f.runRecord")),
    })
    return out


def emr(collected, cluster_key, run_record):
    cap = ((collected.get(cluster_key) or {}).get("capacity")) or {}
    inst = cap.get("instances") or []
    ready = sorted(ts(i.get("readyAt")) for i in inst if ts(i.get("readyAt")))
    first_ready = ready[0] if ready else None
    initial = [i for i in inst if ts(i.get("createdAt")) and first_ready and ts(i.get("createdAt")) <= first_ready]
    later = [i for i in inst if ts(i.get("createdAt")) and first_ready and ts(i.get("createdAt")) > first_ready]
    per = [{"instanceType": i.get("instanceType"), "market": i.get("market"),
            "provisioningDelaySeconds": secs(ts(i.get("createdAt")), ts(i.get("readyAt")))} for i in inst]
    init_ready = secs(min((ts(i["createdAt"]) for i in initial), default=None),
                      max((ts(i.get("readyAt")) for i in initial if ts(i.get("readyAt"))), default=None)) if initial else L.NOT_RECORDED
    rel = [t for t in (cap.get("timeline") or []) if t.get("event") == "released"]
    st = status_of(run_record)
    return {"instances": len(inst), "peakInstancesRunning": cap.get("peakInstancesRunning", L.NOT_RECORDED),
            "initialCapacityReadySeconds": init_ready,
            "scaleOut": [{"provisioningDelaySeconds": secs(ts(i.get("createdAt")), ts(i.get("readyAt")))} for i in later],
            "scaleInReleasedEvents": len(rel), "perInstance": per,
            "stageWallSeconds": secs(ts(st["startedAt"]), ts(st["endedAt"])), "status": st}


def spread(values):
    v = [x for x in values if isinstance(x, (int, float))]
    if not v:
        return {"runs": 0}
    return {"runs": len(v), "min": min(v), "max": max(v), "mean": L.r6(L.mean(v)),
            "label": "one run" if len(v) == 1 else "%d runs" % len(v)}


COST_RE = re.compile(r"^(?P<what>[a-z]+ (?:EMR instance-hours|task window)) (?P<qty>[0-9.]+)(?: h)? x (?P<price>[0-9.]+) USD")


def costs(m, inp, d_res):
    out, drivers = {}, []
    for name in ("combinedA", "combinedB"):
        s = L.load_json(inp.path(name + ".summary"))
        comp = []
        for note in s.get("costNotes") or []:
            mm = COST_RE.match(note)
            if mm:
                usd = float(mm.group("qty")) * float(mm.group("price"))
                comp.append({"component": mm.group("what"), "quantity": float(mm.group("qty")),
                             "usdPerUnit": float(mm.group("price")), "usd": L.r6(usd), "note": note})
                drivers.append({"experiment": name, "component": mm.group("what"), "usd": L.r6(usd)})
        out[name] = {"costEstimateUsd": s.get("costEstimateUsd", L.NOT_RECORDED), "components": comp,
                     "notEstimated": [n for n in (s.get("costNotes") or []) if not COST_RE.match(n)]}
    e = L.load_json(inp.path("e.summary"))
    out["E-r2"] = {"modelCostUsdFromCallLog": e.get("modelCostUsdFromCallLog", L.NOT_RECORDED),
                   "modelCostUsdEstimate": e.get("modelCostUsdEstimate", L.NOT_RECORDED)}
    out["D-r1"] = {"modelCostUsdFromCallLog": d_res["modelCostUsdFromCallLog"], "modelCostUsdEstimate": d_res["modelCostUsdEstimate"]}
    for name in ("E-r2", "D-r1"):
        v = out[name]["modelCostUsdFromCallLog"]
        if isinstance(v, (int, float)):
            drivers.append({"experiment": name, "component": "model calls (list-price estimate from the call log)", "usd": L.r6(v)})
    for key, label in (("c2.runRecord", "C-r2"), ("c3.runRecord", "C-r3"), ("f.runRecord", "F")):
        out[label] = {"estimate": L.NOT_RECORDED, "costBoundUsd": status_of(inp.path(key))["costBoundUsd"]}
    out["largestCostDrivers"] = sorted(drivers, key=lambda x: -x["usd"])
    out["phase15Billed"] = {"value": "about $6 billed (a lower bound because of billing lag), estimated $8-10 in total",
                            "source": "the human's statement of 2026-11-23 quoted in docs/agent-runs/phase-16/prompt.md; not raw data of this suite"}
    return out


def compute(m, inp):
    bs = m["statistics"]["bootstrap"]
    d_res = d_levels(m, inp)
    c2 = L.load_json(inp.path("c2.summary"))
    c3 = L.load_json(inp.path("c3.summary"))
    c3re = L.load_json(inp.path("c3.recheck"))
    c1_sent = L.load_jsonl(inp.path("c1.sent"))
    worker = {
        "C-attempt-1": {"summary": L.MISSING, "sendBatches": len(c1_sent),
                        "entriesSuccessful": sum(x.get("successful") or 0 for x in c1_sent if isinstance(x.get("successful"), int)),
                        "sendExitCodes": _count(x.get("exitCode") for x in c1_sent),
                        "status": "runner cut off before it sealed the raw directory (Phase 15 README, --no-raw-sums); no summary and no run record; not in the spread"},
        "C-r2": dict(worker_scaling(c2), status=status_of(inp.path("c2.runRecord"))),
        "C-r3": dict(worker_scaling(c3), status=status_of(inp.path("c3.runRecord"))),
        "C-r3-recheckScaling": worker_scaling(c3, c3re),
    }
    keys = ("scaleOutTriggerDelaySeconds", "sendToFirstWorkerStartSeconds", "drainSeconds", "scaleInDelaySeconds",
            "throughputMessagesPerSecond")
    worker["spreadAcrossC"] = {k: spread([worker[r][k] for r in ("C-r2", "C-r3")]) for k in keys}
    emr_runs = {
        "A1-r5": emr(L.load_json(inp.path("a1r5.collected")), "hadoopCluster", inp.path("a1r5.runRecord")),
        "A3-r5": emr(L.load_json(inp.path("a3r5.collected")), "sparkCluster", inp.path("a3r5.runRecord")),
        "B1-attempt-7": emr(L.load_json(inp.path("b1r3.collected")), "hadoopCluster", inp.path("b1r3.runRecord")),
        "B1-attempt-8": emr(L.load_json(inp.path("b1r4.collected")), "hadoopCluster", inp.path("b1r4.runRecord")),
        "B3": emr(L.load_json(inp.path("b3.collected")), "sparkCluster", inp.path("b3.runRecord")),
    }
    b1 = ("B1-attempt-7", "B1-attempt-8")
    emr_spread = {
        "initialCapacityReadySeconds": spread([emr_runs[r]["initialCapacityReadySeconds"] for r in b1]),
        "scaleOutProvisioningDelaySeconds": spread([x["provisioningDelaySeconds"] for r in b1 for x in emr_runs[r]["scaleOut"]]),
        "stageWallSeconds": spread([emr_runs[r]["stageWallSeconds"] for r in b1]),
    }
    return {"rule": RULE, "group": "5-performance-elasticity", "statistics": bs,
            "queryLoad": d_res, "embeddingWorker": worker, "recovery": recovery(m, inp),
            "emr": {"runs": emr_runs, "spreadAcrossB1Attempts": emr_spread},
            "estimatedCost": costs(m, inp, d_res)}


def main(argv):
    ap = L.common_args(argparse.ArgumentParser(description=__doc__.split("\n")[0]))
    a = ap.parse_args(argv)
    m = L.load_manifest(a.manifest)
    inp = L.Inputs(m, os.path.abspath(a.root))
    res = compute(m, inp)
    out = L.Output(a.out)
    out.json("performance.json", res)
    rows = []
    for lv, r in sorted(res["queryLoad"]["levels"].items(), key=lambda x: int(x[0])):
        e = r["endToEndMs"]
        rows.append([lv, r["queries"], r["answered"], r["errors"], r["throughputAnsweredPerSecond"],
                     e["p50"], e["p95"], e["p99"], e["p50Bootstrap95"]["lower"], e["p50Bootstrap95"]["upper"],
                     e["p95Bootstrap95"]["lower"], e["p95Bootstrap95"]["upper"]])
    out.csv("query-load-levels.csv", ["clients", "queries", "answered", "errors", "throughputPerSecond", "p50Ms", "p95Ms",
                                      "p99Ms", "p50Lower", "p50Upper", "p95Lower", "p95Upper"], rows)
    out.json("provenance.json", {"rule": RULE, "lib": L.LIB_VERSION, "inputs": inp.used,
                                 "code": L.code_provenance(os.path.abspath(__file__), os.path.abspath(L.__file__))})
    out.close()
    print("::ok:: performance: %d query-load levels, %d EMR runs; %s" % (
        len(res["queryLoad"]["levels"]), len(res["emr"]["runs"]), a.out))
    return 0


if __name__ == "__main__":
    L.run_main(main)
