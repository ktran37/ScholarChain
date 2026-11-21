#!/usr/bin/env python3
"""Experiment C: embedding backlog, worker scale-out and scale-in (owner: experiment-engineer;
rule experiment-embedding-backlog/2). Run ONLY by scripts/run-experiment.sh.

1. Baseline (read-only): the job queue holds no visible or in-flight message and the worker's
   desired count is 0; otherwise the run refuses before sending anything (a dirty start would
   mix another workload into the measurement).
2. Enqueue --count embedding-job-v1 messages, built from the committed chunks file (real DBLP
   titles), through SQS SendMessageBatch (10 per call) under the submitter profile. Each message
   counts as one query against SC_EXPERIMENT_MAX_TOTAL_QUERIES (the cap cannot be passed) and as
   one vector against --vector-budget (this experiment's share of the 10,000-vector cap; distinct
   keys, so at most --count vectors).
3. Sample queue depth and worker task counts every --poll-seconds until the worker has scaled
   back to 0 with an empty queue, or the wall-clock reserve is reached. No desired-count change,
   no purge, no delete: the deployed step-scaling policies do the scaling.
4. Collect (read-only) metrics, scaling activities, alarm history, ECS events and the worker's run
   summaries; write summary.json, counters.json (totalQueries = messages sent) and SHA256SUMS.

Exit: 0 scale-out and scale-in observed and every sent message written or already stored;
3 refused or incomplete (the run is kept and labelled). Before exit 3 the run prints one
`::fail::` line with the failing values (status, scale-out and scale-in counts, the stored check).

Stored check (experiment-embedding-backlog/2, P15-WO-33): over the worker's counted batch_run
runs (sc_summarize.worker_runs), every accepted message must be written or already stored.
"pass" or "fail" only when both totals are recorded numbers. It fails only when messages are
missing (written + alreadyStored < accepted) or more vectors were written than messages accepted
(written > accepted). A sum ABOVE accepted with written <= accepted is a redelivery (a message
received again after its visibility timeout and then found already stored): it passes and is
reported as sumAboveAccepted. When either total is "not recorded" (no counted run: none
collected, or only runs that exited before the worker ran) the check is "not recorded" and does
not by itself fail the run, because the missing value is a collection gap, not an observed loss
(the queue drain, SQS NumberOfMessagesDeleted and the DLQ in the raw files stay the evidence
then). A recorded failure fails the run (exit 3).
"""

import argparse
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "lib"))
sys.path.insert(0, HERE)

from sc_experiment import (Context, ExperimentError, QueryBudget, iso, log,  # noqa: E402
                           main_wrapper, sleep, write_counters, NOT_RECORDED)
from sc_tools import Tools, head_sha, tf_output, REPO_ROOT  # noqa: E402
import common  # noqa: E402
import jobs  # noqa: E402
import sc_vectors  # noqa: E402
import sc_summarize as S  # noqa: E402

VERSION = "experiment-embedding-backlog/2"  # 2: the stored check and the ::fail:: line (P15-WO-33)
TF_NAMES = ("embedding_queue_url", "embedding_dlq_url", "ecs_cluster_name", "embedding_worker_service_name",
            "ecs_events_log_group_name")


def parse(argv):
    p = argparse.ArgumentParser()
    p.add_argument("--chunks", required=True)
    p.add_argument("--chunks-sha256", required=True)
    p.add_argument("--count", type=int, required=True)
    p.add_argument("--vector-budget", type=int, required=True)
    p.add_argument("--embedding-model", required=True)
    p.add_argument("--submit-profile", required=True)
    p.add_argument("--read-profile", required=True)
    p.add_argument("--poll-seconds", type=int, default=30)
    p.add_argument("--reserve-seconds", type=int, default=600)
    a = p.parse_args(argv)
    if a.count < 1 or a.count > a.vector_budget:
        raise ExperimentError("--count must be 1..--vector-budget", 2)
    return a


def main():
    ctx = Context()
    a = parse(sys.argv[1:])
    budget = QueryBudget(ctx.max_total_queries)
    if a.count > ctx.max_total_queries:
        raise ExperimentError("--count %d is above maxTotalQueries %d" % (a.count, ctx.max_total_queries), 2)
    chunks_path = os.path.join(REPO_ROOT, a.chunks)
    chunks = jobs.load_chunks(chunks_path, a.chunks_sha256)
    if len(chunks) < a.count:
        raise ExperimentError("the chunks file holds %d chunks, fewer than --count" % len(chunks), 3)
    led = sc_vectors.preflight(sc_vectors.ledger_root(), a.count)  # review finding 4: project-wide 10,000 cap
    ctx.record_start(sys.argv, {"version": VERSION, "headSha": head_sha(), "vectorLedger": led,
                                "experimentRunId": jobs.experiment_run_id(ctx.experiment_id),
                                "chunks": {"path": a.chunks, "sha256": a.chunks_sha256, "used": a.count}})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    tf = {n: tf_output(n) for n in TF_NAMES}
    store.write_json("terraform-outputs-used.json", {"outputs": tf})
    watcher = common.Watcher(tools, store, tf)
    sent = store.journal("sent.jsonl")
    status, sent_at, failure = "STARTED", None, None
    accepted = 0
    try:
        base = watcher.sample("baseline")
        if not common.baseline_ok(base):
            status = "REFUSED_DIRTY_BASELINE"
            raise ExperimentError("baseline not clean (visible, in flight or desired count not 0)", 3)
        batch = []
        for i, c in enumerate(chunks[:a.count], 1):
            if not budget.acquire():
                break
            body = jobs.job_body(ctx.experiment_id, "x15c", c, "p15c-%04d" % i, a.chunks, a.embedding_model)
            batch.append(jobs.entry("e%04d" % i, body))
            if len(batch) == 10 or i == a.count:
                at = iso()
                sent_at = sent_at or at
                rc, res = tools.aws_send_jobs(tf["embedding_queue_url"], batch, a.submit_profile)
                ok = len((res or {}).get("Successful", []) or [])
                accepted += ok
                sent.append({"at": at, "entries": [e["Id"] for e in batch], "exitCode": rc,
                             "successful": ok, "failed": (res or {}).get("Failed", NOT_RECORDED)})
                batch = []
        log("sent %d messages (%d accepted by SQS)" % (budget.issued, accepted))
        scaled_out = False
        while ctx.seconds_left(reserve=a.reserve_seconds) > 0:
            sleep(a.poll_seconds)
            s = watcher.sample()
            if isinstance(s["desired"], int) and s["desired"] > 0:
                scaled_out = True
            if scaled_out and s["visible"] == 0 and s["inFlight"] == 0 and s["desired"] == 0 and s["running"] == 0:
                status = "DRAINED_AND_SCALED_IN"
                break
        else:
            status = "WALL_CLOCK_RESERVE_REACHED"
    except ExperimentError as e:
        failure = e
    finally:
        watcher.close()
        sent.close()
        end = iso()
        collected = {}
        try:
            base_desired = watcher.samples[0].get("desired", NOT_RECORDED) if watcher.samples else NOT_RECORDED
            collected = common.collect_after(tools, tf, ctx.started_at, end, baseline_desired=base_desired)
        except ExperimentError as e:
            collected = {"collectorError": str(e)}
        worker = collected.get("worker")
        totals = worker.get("totals", {}) if isinstance(worker, dict) else {}
        stored = stored_check(totals, accepted)
        scaling = collected.get("scaling") if isinstance(collected.get("scaling"), dict) else {}
        peak = max([x["running"] for x in watcher.samples if isinstance(x.get("running"), int)] or [0])
        drain = S.drain_time(watcher.samples[1:], sent_at) if sent_at else NOT_RECORDED
        written = totals.get("written", NOT_RECORDED)
        summary = {
            "schema": "experiment-c-summary-v1", "version": VERSION, "status": status,
            "failure": str(failure) if failure else None, "messagesSent": budget.issued,
            "messagesAcceptedBySqs": accepted, "firstSendAt": sent_at or NOT_RECORDED, "endedAt": end,
            "peakRunningWorkers": peak, "drainSeconds": drain,
            "throughputMessagesPerSecond": (round(accepted / drain, 3) if isinstance(drain, float) and drain > 0
                                            else NOT_RECORDED),
            "scaleOutEvents": scaling.get("scaleOut", NOT_RECORDED), "scaleInEvents": scaling.get("scaleIn", NOT_RECORDED),
            "workerTotals": totals or NOT_RECORDED,
            "workerRunsCounted": worker.get("runsCounted", NOT_RECORDED) if isinstance(worker, dict) else NOT_RECORDED,
            "workerRunsExcludedNoCounters": (worker.get("runsExcludedNoCounters", NOT_RECORDED) if isinstance(worker, dict)
                                             else NOT_RECORDED),
            "storedCheck": stored,
            "retriesObserved": ("receives beyond the first per message are not visible per message; see "
                                "NumberOfMessagesReceived vs NumberOfMessagesDeleted in cloudwatch-metrics.json and "
                                "the worker's invalid/embedFailed/writeFailed totals"),
            "vectorsWrittenByThisExperiment": written, "vectorBudget": a.vector_budget,
            "collected": collected,
        }
        store.write_json("summary.json", summary)
        write_counters(store, budget.issued, {"unit": "SQS messages (one embedding text each)",
                                              "messagesAcceptedBySqs": accepted})
        tools.close()
        store.seal()
    if failure:
        raise failure
    so, si = summary["scaleOutEvents"], summary["scaleInEvents"]
    ok = (status == "DRAINED_AND_SCALED_IN" and isinstance(so, int) and so > 0 and isinstance(si, int) and si > 0
          and stored["result"] != "fail")
    if not ok:
        log("::fail:: status %s (needs DRAINED_AND_SCALED_IN); scaleOutEvents %s, scaleInEvents %s (each needs > 0); "
            "stored check %s: written %s + alreadyStored %s vs accepted %s; worker runs counted %s, excluded (no counters) %s"
            % (status, so, si, stored["result"], stored["written"], stored["alreadyStored"], accepted,
               summary["workerRunsCounted"], summary["workerRunsExcludedNoCounters"]))
    return 0 if ok else 3


def stored_check(totals, accepted):
    """Fails only when messages are missing (written + alreadyStored < accepted) or written >
    accepted, over the counted worker runs; a sum above accepted from redelivery passes and is
    reported; "not recorded" (never a failure by itself) when either total is not a recorded
    number (see the module docstring)."""
    w = totals.get("written", NOT_RECORDED) if isinstance(totals, dict) else NOT_RECORDED
    a = totals.get("alreadyStored", NOT_RECORDED) if isinstance(totals, dict) else NOT_RECORDED

    def num(v):
        return isinstance(v, (int, float)) and not isinstance(v, bool)

    above = NOT_RECORDED
    if num(w) and num(a):
        missing = w + a < accepted
        over_written = w > accepted
        result = "fail" if (missing or over_written) else "pass"
        above = w + a > accepted
    else:
        result = NOT_RECORDED
    return {"rule": "fail when written + alreadyStored < messagesAcceptedBySqs or written > messagesAcceptedBySqs "
                    "(counted worker runs); a sum above accepted (redelivery) is reported, not failed",
            "written": w, "alreadyStored": a, "accepted": accepted, "result": result, "sumAboveAccepted": above}


if __name__ == "__main__":
    main_wrapper(main)
