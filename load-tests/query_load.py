#!/usr/bin/env python3
"""Experiment D: query load at stepped concurrency (owner: experiment-engineer; rule
experiment-query-load/3). Run ONLY by scripts/run-experiment.sh.

Levels (--levels "clients:queries,..."; default of the manifest 1:20,5:40,10:60,20:80): at each
level N client threads send synchronous POST /v1/query requests (sc_query.run_query: 202 hand-off
polled to the end, evidence and explain read) until the level's query cap is used. Caps hold
exactly: a thread takes a permit from the shared QueryBudget (total cap = SC_EXPERIMENT_MAX_TOTAL_QUERIES,
per-level cap = the level's queries) BEFORE each POST, so neither cap can be passed. Clients above
SC_EXPERIMENT_MAX_CLIENTS are refused before any request.

Cost stop rule: before each POST a thread reserves the worst case per query
(--worst-case-usd-per-query) against --model-budget-usd; after the query the reservation is
replaced by the explain-counter cost (or kept at the worst case without explain counters). A
query that could pass the budget is not sent. Between levels the run pauses --level-gap-seconds so
the 60 s metrics of one level do not mix with the next.

Per query (raw, queries.jsonl): submit time, HTTP status, synchronous and end-to-end latency,
hand-off, claims, explain stage latencies (planner, resolver, semantic = vector query, synthesis =
LLM, graph calls = Neptune), model tokens. After the run (read-only, CloudWatch at 60 s over the
whole window): ALB TargetResponseTime p50/p95/p99, RequestCount, 4xx/5xx; ECS CPU, memory and
LiveTaskCount of the API service and its scaling activities; Neptune CPU and request rates;
DynamoDB ThrottledRequests, read and write throttle events and consumed capacity per table; and the
API log lines evidence_lookup_write (rule services-evidence-lookup/2, P15-WO-14; counters per
answer: created, unchanged, replaced, kept, invalid, failed, skipped; no principal), vector_call and
model_call.

Known factor (recorded in summary.json "knownFactors"): every answered query performs up to about
200 sequential DynamoDB PutItems for the shared EvidenceLookup before the synchronous response.

/2 (P15-WO-37, review P15-WO-32-33 finding F3 / condition C3): the API service is sampled read-only
(ecs describe-services: desired, running, pending) once before the first level (the BASELINE), at
the start and end of every level and after the last one (service-samples.jsonl); the scaling
activities are counted like Experiments C and F (rule experiment-scaling-events/2): only those
inside the collection window [start - 5 min, end + 5 min], with `from` seeded by the baseline's
desired count. /1 counted every activity the call returned (it has no time filter, so earlier runs'
activities too) and left the first `from` "not recorded". Clients that stop on the model budget are
counted per level (budgetStoppedClients), because they lower that level's real concurrency.

/3 (P15-WO-37a, review conditions C1 and finding 4): a query is settled at its explain counters only
when every model call succeeded in one attempt (sc_query experiment-query/2), else at the worst
case, because audit tokens are not billed tokens (prompts/models/models-v4.md "Cost ledger"); after
the run the model_call log lines' estimatedCostUsd are added up (summary.json
modelCostUsdFromCallLog, a list-price estimate from the call log, next to the counter estimate modelCostUsdEstimate).
The scaling activities are counted from the baseline sample's time (earlier ones in the window are
pre-baseline), and events of an underivable kind are counted (kindNotRecorded).
P15-WO-37b: the call-log figure is a list-price estimate, "not recorded" when workflows ran but no
model_call line was found, flagged a lower bound when a line has no cost (sc_summarize
experiment-model-call-cost/2); the collector waits --log-settle-seconds (default 60) after the last
query before reading CloudWatch and the log group, and records the re-collection note.
"""

import argparse
import json
import os
import sys
import threading

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "experiments", "lib"))

from sc_experiment import (Context, ExperimentError, QueryBudget, iso, log,  # noqa: E402
                           main_wrapper, sha256_file, sleep, write_counters, NOT_RECORDED)
from sc_tools import Api, Tools, head_sha, tf_output, REPO_ROOT  # noqa: E402
import sc_query  # noqa: E402
import sc_summarize as S  # noqa: E402

VERSION = "experiment-query-load/3"  # 2: baseline sample, scaling window (P15-WO-37); 3: cost settle, call-log sum (P15-WO-37a)
API_LOG_GROUP = "/scholarchain-course/services"


def parse_levels(spec):
    out = []
    for part in spec.split(","):
        c, _, q = part.partition(":")
        if not (c.isdigit() and q.isdigit()) or int(c) < 1 or int(q) < 1:
            raise ExperimentError("--levels must look like 1:20,5:40", 2)
        out.append((int(c), int(q)))
    return out


class CostGate:
    def __init__(self, budget_usd, worst):
        self.budget, self.worst, self.spent, self.reserved = budget_usd, worst, 0.0, 0.0
        self.lock = threading.Lock()

    def reserve(self):
        with self.lock:
            if self.spent + self.reserved + self.worst > self.budget:
                return False
            self.reserved += self.worst
            return True

    def settle(self, usd):
        with self.lock:
            self.reserved -= self.worst
            self.spent += usd


def parse(argv):
    p = argparse.ArgumentParser()
    p.add_argument("--queryset", required=True)
    p.add_argument("--queryset-sha256", required=True)
    p.add_argument("--levels", required=True)
    p.add_argument("--graph-limit", type=int, required=True)
    p.add_argument("--vector-limit", type=int, required=True)
    p.add_argument("--max-path-depth", type=int, required=True)
    p.add_argument("--worst-case-usd-per-query", type=float, required=True)
    p.add_argument("--model-budget-usd", type=float, required=True)
    p.add_argument("--level-gap-seconds", type=int, default=180)
    p.add_argument("--log-settle-seconds", type=int, default=60,
                   help="wait after the last query before reading metrics and logs (ingestion delay)")
    p.add_argument("--read-profile", required=True)
    p.add_argument("--job-max-seconds", type=int, default=420)
    p.add_argument("--kinds", default="graph-style,text-style",
                   help="question kinds of the query set to cycle over (the unsupported group is E's, not D's)")
    return p.parse_args(argv)


def service_sample(tools, tf, journal, note):
    """One read-only sample of the API service (desired, running, pending), journalled."""
    rc, sv = tools.aws_read("ecs", "describe-services", ["--cluster", tf["ecs_cluster_name"], "--services",
                                                          tf["ecs_service_name"]])
    svc = (((sv or {}).get("services") or [{}])[0] or {}) if rc == 0 and isinstance(sv, dict) else {}
    s = {"at": iso(), "note": note, "desired": svc.get("desiredCount", NOT_RECORDED),
         "running": svc.get("runningCount", NOT_RECORDED), "pending": svc.get("pendingCount", NOT_RECORDED),
         "readError": rc != 0}
    journal.append(s)
    return s


def collect(tools, start, end, tf, baseline_desired=NOT_RECORDED, baseline_at=None, workflows=None):
    def shift(ts, m):
        import datetime
        t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S") + datetime.timedelta(minutes=m)
        return t.strftime("%Y-%m-%dT%H:%M:%SZ")

    s0, s1 = shift(start, -5), shift(end, 5)
    cl, svc = tf["ecs_cluster_name"], tf["ecs_service_name"]
    exprs = [
        ("albp50", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"TargetResponseTime\" scholarchain', 'p50', 60)"),
        ("albp95", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"TargetResponseTime\" scholarchain', 'p95', 60)"),
        ("albp99", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"TargetResponseTime\" scholarchain', 'p99', 60)"),
        ("albreq", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"RequestCount\" scholarchain', 'Sum', 60)"),
        ("alb5xx", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"HTTPCode_Target_5XX_Count\" scholarchain', 'Sum', 60)"),
        ("alb4xx", "SEARCH('{AWS/ApplicationELB,LoadBalancer} MetricName=\"HTTPCode_Target_4XX_Count\" scholarchain', 'Sum', 60)"),
        ("ecscpu", "SEARCH('{AWS/ECS,ClusterName,ServiceName} ClusterName=\"%s\" ServiceName=\"%s\" MetricName=\"CPUUtilization\"', 'Average', 60)" % (cl, svc)),
        ("ecsmem", "SEARCH('{AWS/ECS,ClusterName,ServiceName} ClusterName=\"%s\" ServiceName=\"%s\" MetricName=\"MemoryUtilization\"', 'Average', 60)" % (cl, svc)),
        ("ecstasks", "SEARCH('{AWS/ECS,ClusterName,ServiceName} ClusterName=\"%s\" ServiceName=\"%s\" MetricName=\"LiveTaskCount\"', 'Maximum', 60)" % (cl, svc)),
        ("npcpu", "SEARCH('{AWS/Neptune,DBClusterIdentifier} MetricName=\"CPUUtilization\"', 'Maximum', 60)"),
        ("npreq", "SEARCH('{AWS/Neptune,DBClusterIdentifier} MetricName=\"openCypherRequestsPerSec\" OR MetricName=\"GremlinRequestsPerSec\"', 'Maximum', 60)"),
        ("ddbthr", "SEARCH('{AWS/DynamoDB,TableName,Operation} MetricName=\"ThrottledRequests\"', 'Sum', 60)"),
        ("ddbrte", "SEARCH('{AWS/DynamoDB,TableName} MetricName=\"ReadThrottleEvents\" OR MetricName=\"WriteThrottleEvents\"', 'Sum', 60)"),
        ("ddbwcu", "SEARCH('{AWS/DynamoDB,TableName} MetricName=\"ConsumedWriteCapacityUnits\"', 'Sum', 60)"),
    ]
    queries = [{"Id": i, "Expression": e, "Period": 60} for i, e in exprs]
    tools.aws_read("cloudwatch", "get-metric-data", ["--metric-data-queries", json.dumps(queries), "--start-time", s0,
                                                     "--end-time", s1, "--scan-by", "TimestampAscending"],
                   raw_rel="aws/cloudwatch-metrics.json")
    rc, acts = tools.aws_read("application-autoscaling", "describe-scaling-activities",
                              ["--service-namespace", "ecs", "--resource-id", "service/%s/%s" % (cl, svc)],
                              raw_rel="aws/api-scaling-activities.json")
    out = {"apiScaling": (S.scaling_events(acts or {}, baseline_desired=baseline_desired, window=(s0, s1),
                                            not_before=baseline_at) if rc == 0
                          else NOT_RECORDED)}

    def ms(ts):
        import datetime
        return str(int(datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S").replace(
            tzinfo=datetime.timezone.utc).timestamp() * 1000))

    for name in ("evidence_lookup_write", "vector_call", "model_call"):
        rc, doc = tools.aws_read("logs", "filter-log-events", ["--log-group-name", API_LOG_GROUP, "--start-time", ms(s0),
                                                               "--end-time", ms(s1), "--filter-pattern", '"%s"' % name],
                                 raw_rel="aws/api-log-%s.json" % name)
        events = (doc or {}).get("events", []) if rc == 0 else None
        if name == "evidence_lookup_write":
            out["evidenceLookupWrites"] = S.evidence_lookup_writes(events) if events is not None else NOT_RECORDED
        else:
            out["%sRecords" % name] = len(events) if events is not None else NOT_RECORDED
        if name == "model_call":
            out["modelCallCosts"] = (S.model_call_costs(events, workflows=workflows) if events is not None
                                     else NOT_RECORDED)
    return out


def main():
    ctx = Context()
    a = parse(sys.argv[1:])
    levels = parse_levels(a.levels)
    if max(c for c, _ in levels) > ctx.max_clients:
        raise ExperimentError("a level has more clients than SC_EXPERIMENT_MAX_CLIENTS", 2)
    if sum(q for _, q in levels) > ctx.max_total_queries:
        raise ExperimentError("the level caps add up to more than maxTotalQueries", 2)
    if a.model_budget_usd > ctx.cost_bound_usd:
        raise ExperimentError("--model-budget-usd is above costBoundUsd", 2)
    qpath = os.path.join(REPO_ROOT, a.queryset)
    if sha256_file(qpath) != a.queryset_sha256:
        raise ExperimentError("the query set differs from the frozen sha256 in the manifest", 3)
    with open(qpath, "r", encoding="utf-8") as f:
        kinds = set(a.kinds.split(","))
        questions = [q for q in json.load(f)["queries"] if q["kind"] in kinds]
    if not questions:
        raise ExperimentError("no question of the kinds %s in the query set" % a.kinds, 2)
    tf = {n: tf_output(n) for n in ("cloudfront_url", "ecs_cluster_name", "ecs_service_name")}
    api = Api(tf["cloudfront_url"], os.environ.get("SC_API_AUTH_HEADER_FILE", ""))
    ctx.record_start(sys.argv, {"version": VERSION, "headSha": head_sha(),
                                "levels": [{"clients": c, "queries": q} for c, q in levels],
                                "questionsInRotation": len(questions), "questionKinds": sorted(kinds)})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    budget = QueryBudget(ctx.max_total_queries)
    gate = CostGate(a.model_budget_usd, a.worst_case_usd_per_query)
    raw = store.journal("queries.jsonl")
    marks = store.journal("levels.jsonl")
    samples = store.journal("service-samples.jsonl")
    base = service_sample(tools, tf, samples, "baseline")
    level_samples = {}
    budget_stops = {}
    retrieval = {"graphLimit": a.graph_limit, "vectorLimit": a.vector_limit, "maxPathDepth": a.max_path_depth}
    counter = {"n": 0}
    lock = threading.Lock()
    stopped = {"by": None}

    def client(level_idx, clients, cid):
        while ctx.seconds_left(reserve=900) > 0:
            if not gate.reserve():
                stopped["by"] = stopped["by"] or "model budget"
                with lock:
                    budget_stops[clients] = budget_stops.get(clients, 0) + 1
                return
            if not budget.acquire(level=level_idx):
                gate.settle(0.0)
                return
            with lock:
                counter["n"] += 1
                n = counter["n"]
            q = questions[(n - 1) % len(questions)]
            rec = sc_query.run_query(api, q, retrieval, "p15d-l%d-c%d" % (clients, cid),
                                     "p15d-%04d" % n, job_max_seconds=a.job_max_seconds)
            usd, basis = sc_query.model_cost_usd(rec, a.worst_case_usd_per_query)
            gate.settle(usd)
            rec.update({"level": clients, "client": cid, "seq": n, "modelCostUsd": usd, "modelCostBasis": basis,
                        "stageLatencyMs": sc_query.stage_latencies(rec)})
            rec.pop("answer", None)  # the answer text is kept in E; D keeps statuses, timings and evidence counts
            raw.append(rec)
        stopped["by"] = stopped["by"] or "wall-clock reserve"

    try:
        for li, (clients, cap) in enumerate(levels):
            budget.set_level_cap(li, cap)
            marks.append({"at": iso(), "level": clients, "event": "start", "cap": cap})
            level_samples[clients] = {"start": service_sample(tools, tf, samples, "level %d start" % clients)}
            ts = [threading.Thread(target=client, args=(li, clients, c), daemon=True) for c in range(clients)]
            for t in ts:
                t.start()
            for t in ts:
                t.join()
            level_samples[clients]["end"] = service_sample(tools, tf, samples, "level %d end" % clients)
            marks.append({"at": iso(), "level": clients, "event": "end", "issued": budget.level_issued(li)})
            log("level %d: %d queries" % (clients, budget.level_issued(li)))
            if stopped["by"] in ("model budget", "wall-clock reserve"):
                break
            if li + 1 < len(levels):
                sleep(a.level_gap_seconds)
    finally:
        raw.close()
        marks.close()
        try:
            final = service_sample(tools, tf, samples, "after the last level")
        except ExperimentError as e:
            final = {"error": str(e)}
        samples.close()
        end = iso()
        rows = []
        with open(store.path("queries.jsonl"), "r", encoding="utf-8") as f:
            rows = [json.loads(x) for x in f if x.strip()]
        workflows = sum(1 for r in rows if r.get("postStatus") in (200, 202))
        sleep(a.log_settle_seconds)
        try:
            collected = collect(tools, ctx.started_at, end, tf, baseline_desired=base.get("desired", NOT_RECORDED),
                                baseline_at=base.get("at") if isinstance(base.get("desired"), int) else None,
                                workflows=workflows)
        except ExperimentError as e:
            collected = {"collectorError": str(e)}
        collected["logSettleSeconds"] = a.log_settle_seconds
        collected["logCollectionNote"] = "log lines ingested after the settle delay are not in the collection; re-collect read-only with aws logs filter-log-events --log-group-name /scholarchain-course/services --filter-pattern \"model_call\" over the recorded window"
        per_level = {}
        for clients, _ in levels:
            sel = [r for r in rows if r.get("level") == clients]
            ok = [r for r in sel if r.get("queryId") and r.get("postStatus") in (200, 202) and r.get("claims") is not None]
            first = min((r["submittedAt"] for r in sel), default=None)
            last = max((r["completedAt"] for r in sel), default=None)
            dur = NOT_RECORDED
            if first and last:
                import datetime
                f0 = datetime.datetime.strptime(first[:23], "%Y-%m-%dT%H:%M:%S.%f")
                f1 = datetime.datetime.strptime(last[:23], "%Y-%m-%dT%H:%M:%S.%f")
                dur = (f1 - f0).total_seconds()
            per_level[str(clients)] = {
                "queries": len(sel), "answered": len(ok),
                "errorRate": (1 - len(ok) / len(sel)) if sel else NOT_RECORDED,
                "statusCounts": {str(s): sum(1 for r in sel if r.get("postStatus") == s)
                                 for s in sorted({r.get("postStatus") for r in sel}, key=str)},
                "endToEndMs": S.latency_stats([r.get("endToEndMs") for r in sel]),
                "synchronousMs": S.latency_stats([r.get("postMs") for r in sel]),
                "throughputQueriesPerSecond": (len(sel) / dur) if isinstance(dur, float) and dur > 0 else NOT_RECORDED,
                "llmSynthesisMs": S.latency_stats([(r.get("stageLatencyMs") or {}).get("synthesis") for r in sel]),
                "vectorQueryMs": S.latency_stats([(r.get("stageLatencyMs") or {}).get("semantic") for r in sel]),
                "neptuneGraphCallsMs": S.latency_stats([(r.get("stageLatencyMs") or {}).get("graphCallsElapsedMsSum")
                                                       for r in sel]),
                "apiTasks": {k: {"desired": v.get("desired"), "running": v.get("running")}
                             for k, v in level_samples.get(clients, {}).items()} or NOT_RECORDED,
                "budgetStoppedClients": budget_stops.get(clients, 0),
            }
        store.write_json("summary.json", {
            "schema": "experiment-d-summary-v1", "version": VERSION, "queriesSent": budget.issued,
            "stoppedBy": stopped["by"] or "all level caps used", "modelCostUsdEstimate": round(gate.spent, 6),
            "modelCostBasis": "explain counters only for queries whose model calls all succeeded in one attempt, "
                              "else the worst case (experiment-query/2); a counter estimate, not billed tokens",
            "modelCostUsdFromCallLog": ((collected.get("modelCallCosts") or {}).get("estimatedCostUsd", NOT_RECORDED)
                                        if isinstance(collected.get("modelCallCosts"), dict) else NOT_RECORDED),
            "queriesSettledAtWorstCase": sum(1 for r in rows if str(r.get("modelCostBasis", "")).startswith("worst case")),
            "perLevel": per_level, "collected": collected, "endedAt": end,
            "apiBaseline": {"desired": base.get("desired"), "running": base.get("running"), "at": base.get("at")},
            "apiAfterLastLevel": {"desired": final.get("desired", NOT_RECORDED), "running": final.get("running", NOT_RECORDED)},
            "scaleOutEvents": (collected.get("apiScaling") or {}).get("scaleOut", NOT_RECORDED)
            if isinstance(collected.get("apiScaling"), dict) else NOT_RECORDED,
            "scaleInEvents": (collected.get("apiScaling") or {}).get("scaleIn", NOT_RECORDED)
            if isinstance(collected.get("apiScaling"), dict) else NOT_RECORDED,
            "servedRuns": sorted({str(((r.get("explain") or {}).get("versions") or {}).get("graphRunId"))
                                  for r in rows if isinstance(r.get("explain"), dict)}),
            "knownFactors": ["each answered query performs up to about 200 sequential DynamoDB PutItems "
                             "(shared EvidenceLookup, services-evidence-lookup/2) before the synchronous response",
                             "one API service: graph retrieval, vector retrieval and synthesis run in-process "
                             "(amendment 3)", "questions cycle over the E questions of the kinds %s (%d in rotation)"
                             % (",".join(sorted(kinds)), len(questions)),
                             "ALBRequestCountPerTarget (the scaling metric) counts every request of the run: the POST, "
                             "the job polls of a 202 hand-off and the evidence and explain reads"]})
        write_counters(store, budget.issued, {"unit": "POST /v1/query"})
        tools.close()
        store.seal()
    return 0


if __name__ == "__main__":
    main_wrapper(main)
