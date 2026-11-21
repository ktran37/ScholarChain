#!/usr/bin/env python3
"""Experiment F: one safe failure (a poison message), retry, dead-letter, idempotency and
recovery (owner: experiment-engineer; rule experiment-failure-recovery/2). Run ONLY by
scripts/run-experiment.sh.

Phases (each message counts as one query against SC_EXPERIMENT_MAX_TOTAL_QUERIES):
  1 send valid jobs V1, V2 and one poison P (textHash does not match its text; the worker refuses
    it as EMBEDDING_JOB_TEXT_HASH before any model call and leaves it on the queue);
  2 when V1 and V2 are gone from the queue (only P left), send D = a copy of V1 (same key and
    text, new jobId): the worker must find it already stored (alreadyStored, no model call);
  3 wait until P reaches the DLQ (redrive after maxReceiveCount 3), then send V3 (recovery: the
    corrected job for P's key and text, with the right textHash, is processed normally after the
    failure);
  4 wait until the queue is empty and the worker scaled back to 0; collect (read-only).
Expected, from the deployed contract (not asserted as a pass): worker totals written 3,
alreadyStored >= 1, invalid 3 (one per receive of P), DLQ visible +1. The poison message is left
in the DLQ (never deleted, never redriven: a redrive of P would only fail again).

Exit: 0 when the DLQ gained P and the queue drained; 3 otherwise (kept and labelled).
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

VERSION = "experiment-failure-recovery/2"  # 2: collector /2 (batch_run worker runs, scaling window; P15-WO-33)
TF_NAMES = ("embedding_queue_url", "embedding_dlq_url", "ecs_cluster_name", "embedding_worker_service_name",
            "ecs_events_log_group_name")
MESSAGES = 5  # V1, V2, P, D, V3


def parse(argv):
    p = argparse.ArgumentParser()
    p.add_argument("--chunks", required=True)
    p.add_argument("--chunks-sha256", required=True)
    p.add_argument("--embedding-model", required=True)
    p.add_argument("--submit-profile", required=True)
    p.add_argument("--read-profile", required=True)
    p.add_argument("--poll-seconds", type=int, default=30)
    p.add_argument("--reserve-seconds", type=int, default=600)
    return p.parse_args(argv)


def main():
    ctx = Context()
    a = parse(sys.argv[1:])
    if ctx.max_total_queries < MESSAGES:
        raise ExperimentError("F sends %d messages; maxTotalQueries is %d" % (MESSAGES, ctx.max_total_queries), 2)
    budget = QueryBudget(ctx.max_total_queries)
    chunks = jobs.load_chunks(os.path.join(REPO_ROOT, a.chunks), a.chunks_sha256)
    if len(chunks) < 3:
        raise ExperimentError("F needs 3 chunks", 3)
    led = sc_vectors.preflight(sc_vectors.ledger_root(), 3)  # review finding 4: project-wide 10,000 cap
    ctx.record_start(sys.argv, {"version": VERSION, "headSha": head_sha(), "vectorLedger": led,
                                "experimentRunId": jobs.experiment_run_id(ctx.experiment_id)})
    store = ctx.store
    tools = Tools(store, ctx.region, read_profile=a.read_profile)
    tf = {n: tf_output(n) for n in TF_NAMES}
    store.write_json("terraform-outputs-used.json", {"outputs": tf})
    watcher = common.Watcher(tools, store, tf)
    phases = store.journal("phases.jsonl")
    eid = ctx.experiment_id
    v1 = jobs.job_body(eid, "x15f", chunks[0], "p15f-v1", a.chunks, a.embedding_model)
    v2 = jobs.job_body(eid, "x15f", chunks[1], "p15f-v2", a.chunks, a.embedding_model)
    pz = jobs.poison_body(eid, "x15f", chunks[2], "p15f-poison", a.chunks, a.embedding_model)
    dup = dict(v1)
    dup["jobId"] = "p15f-v1-duplicate"
    v3 = jobs.job_body(eid, "x15f", chunks[2], "p15f-v3-recovery", a.chunks, a.embedding_model)
    status, failure, dlq_base = "STARTED", None, None

    def send(label, bodies):
        entries = []
        for name, body in bodies:
            if not budget.acquire():
                raise ExperimentError("query cap reached before sending %s" % name, 3)
            entries.append(jobs.entry(name, body))
        at = iso()
        rc, res = tools.aws_send_jobs(tf["embedding_queue_url"], entries, a.submit_profile)
        phases.append({"at": at, "phase": label, "entries": [e["Id"] for e in entries], "exitCode": rc,
                       "successful": len((res or {}).get("Successful", []) or []),
                       "failed": (res or {}).get("Failed", NOT_RECORDED)})
        if rc != 0:
            raise ExperimentError("SendMessageBatch failed in phase %s (not resent)" % label, 3)

    def wait(label, cond):
        while ctx.seconds_left(reserve=a.reserve_seconds) > 0:
            sleep(a.poll_seconds)
            s = watcher.sample(label)
            if cond(s):
                phases.append({"at": iso(), "phase": label, "event": "condition-met"})
                return True
        phases.append({"at": iso(), "phase": label, "event": "wall-clock-reserve-reached"})
        return False

    try:
        base = watcher.sample("baseline")
        if not common.baseline_ok(base) or not isinstance(base.get("dlqVisible"), int):
            status = "REFUSED_DIRTY_BASELINE"
            raise ExperimentError("baseline not clean (queue not empty, desired count not 0, or DLQ unreadable)", 3)
        dlq_base = base["dlqVisible"]
        send("1-valid-and-poison", [("v1", v1), ("v2", v2), ("poison", pz)])
        # only P left: visible + in flight == 1 and at least one worker has run
        if not wait("2-valid-processed", lambda s: s["visible"] + s["inFlight"] == 1 if isinstance(s["visible"], int)
                    and isinstance(s["inFlight"], int) else False):
            status = "VALID_NOT_PROCESSED_IN_TIME"
            raise ExperimentError("V1 and V2 were not processed within the bound", 3)
        send("2-duplicate", [("dup", dup)])
        if not wait("3-poison-in-dlq", lambda s: isinstance(s["dlqVisible"], int) and s["dlqVisible"] >= dlq_base + 1):
            status = "POISON_NOT_IN_DLQ_IN_TIME"
            raise ExperimentError("the poison message did not reach the DLQ within the bound", 3)
        send("3-recovery", [("v3", v3)])
        if not wait("4-drained", lambda s: s["visible"] == 0 and s["inFlight"] == 0 and s["desired"] == 0
                    and s["running"] == 0):
            status = "NOT_DRAINED_IN_TIME"
            raise ExperimentError("the queue did not drain and scale in within the bound", 3)
        status = "POISON_DEAD_LETTERED_AND_RECOVERED"
    except ExperimentError as e:
        failure = e
        log("::fail:: %s" % e)
    finally:
        watcher.close()
        phases.close()
        end = iso()
        try:
            base_desired = watcher.samples[0].get("desired", NOT_RECORDED) if watcher.samples else NOT_RECORDED
            collected = common.collect_after(tools, tf, ctx.started_at, end, baseline_desired=base_desired)
        except ExperimentError as e:
            collected = {"collectorError": str(e)}
        last = watcher.samples[-1] if watcher.samples else {}
        worker = collected.get("worker") if isinstance(collected.get("worker"), dict) else {}
        scaling = collected.get("scaling") if isinstance(collected.get("scaling"), dict) else {}
        summary = {
            "schema": "experiment-f-summary-v1", "version": VERSION, "status": status,
            "failure": str(failure) if failure else None, "messagesSent": budget.issued,
            "dlqVisibleBaseline": dlq_base if dlq_base is not None else NOT_RECORDED,
            "dlqVisibleAtEnd": last.get("dlqVisible", NOT_RECORDED),
            "expectedFromContract": {"written": 3, "alreadyStoredAtLeast": 1, "invalid": 3, "dlqDelta": 1},
            "observedWorkerTotals": worker.get("totals", NOT_RECORDED),
            "workerRunsCounted": worker.get("runsCounted", NOT_RECORDED),
            "workerRunsExcludedNoCounters": worker.get("runsExcludedNoCounters", NOT_RECORDED),
            "scaleOutEvents": scaling.get("scaleOut", NOT_RECORDED), "scaleInEvents": scaling.get("scaleIn", NOT_RECORDED),
            "poisonLeftInDlq": "yes, by design (never deleted or redriven)",
            "endedAt": end, "collected": collected,
        }
        store.write_json("summary.json", summary)
        write_counters(store, budget.issued, {"unit": "SQS messages"})
        tools.close()
        store.seal()
    return 3 if failure else 0


if __name__ == "__main__":
    main_wrapper(main)
