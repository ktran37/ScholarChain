"""The project-wide 10,000-vector cap as a pre-flight check (owner: experiment-engineer; rule
experiment-vector-ledger/1; review P15-WO-07-16 finding 4).

Before every loader stage and before C and F, vectors already written by earlier Phase 15 runs are
counted from their recorded outputs: raw outputs under <root>/target/experiments/*/raw-run-*/ and
the committed redacted copies under <root>/docs/agent-runs/phase-15/verification/experiments/, in
both layouts (ledger /3, P15-WO-53): A, C, D, E and F keep one copy's files directly in <id>/ (flat);
B keeps them under <id>/raw-run-NN/ (nested), one per raw run. A run is counted once (key:
experiment ID and start time from run-context.json, which redaction keeps; a loader pass by its Spark
run, or by experiment ID and start time when no Spark run is recorded), so a raw dir and its redacted
copy never count twice. Counting is conservative: when a run's written count is not recorded, its upper bound is
counted instead:
  loader stage  counted per Spark run (P15-WO-18): the loader's --vector-cap is the TOTAL of the
                run's vectors over all passes (storage LoadSettings.vectorCap, rule vector-cap-v1,
                pinned in the RunLedger), so the passes of one Spark run count max(their caps), or
                the collected portVectorsPut (modules/services BatchMain.scala:150) when that is
                larger; 0 when the stage was refused before its script ran;
  C             summary workerTotals.written; else messagesAcceptedBySqs (one vector per distinct key);
  F             summary observedWorkerTotals.written; else 3 (V1, V2, V3).
  C without a summary (killed before its finally): --count, minus the entries of every journalled
                send that the AWS CLI refused BEFORE making a request (exit 252 in sent.jsonl AND
                the paired send-message-batch line of aws-calls.jsonl, same order, with exit 252
                and "ParamValidation" in its stderr; ledger /2, P15-WO-27: C attempt 1 sent 0 of
                300 that way). Every other send, and every entry not journalled, still counts.
The cap applies to Phase 15's real vectors (the Phase 14 sample index was destroyed at teardown).
"""

import glob
import json
import os

from sc_experiment import ExperimentError

LEDGER_VERSION = "experiment-vector-ledger/3"  # 2: C sends refused by the CLI before any request; 3: B's nested
# redacted copies (<id>/raw-run-NN/) are read, and a missing raw dir is excused only by ITS copy (P15-WO-53)
PROJECT_CAP = 10000
MIN_LOADER_CAP = 50  # LoadSettings.vectorBatchSize: --max-vectors must be at least one batch


def _load(p):
    try:
        with open(p, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def _num(v):
    return v if isinstance(v, (int, float)) and not isinstance(v, bool) else None


def ledger_root():
    """The repository (tests point SC_EXPERIMENT_PREVIOUS_ROOT at a sandbox; a test-only override)."""
    here = os.path.dirname(os.path.abspath(__file__))
    return os.environ.get("SC_EXPERIMENT_PREVIOUS_ROOT", os.path.realpath(os.path.join(here, "..", "..")))


def redacted_root(root):
    return os.path.join(root, "docs", "agent-runs", "phase-15", "verification", "experiments")


def _nested(d):
    """The raw-run-NN directories of a nested (B-layout) redacted copy <id>/raw-run-NN/; [] for a flat one."""
    return [x for x in sorted(glob.glob(os.path.join(d, "raw-run-*"))) if os.path.isdir(x)]


def redacted_dirs(root):
    """The committed redacted copies, one directory per copied run: <id>/ when flat (A, C, D, E, F),
    each <id>/raw-run-NN/ when nested (B); an <id>/ that holds raw-run-NN/ directories is a container,
    not a run (P15-WO-46 review finding 3, P15-WO-53)."""
    out = []
    for d in sorted(glob.glob(os.path.join(redacted_root(root), "*"))):
        if os.path.isdir(d):
            out.extend(_nested(d) or [d])
    return out


def run_dirs(root):
    """Every recorded run output: target/experiments/*/raw-run-*, the committed redacted copies (flat
    and nested, redacted_dirs), and the outputDir of every runner run record
    (target/experiments/*/*/run-record.json), whatever its form (review P15-WO-07c finding 1)."""
    out = [d for d in sorted(glob.glob(os.path.join(root, "target", "experiments", "*", "raw-run-*"))) if os.path.isdir(d)]
    out.extend(redacted_dirs(root))
    for p in sorted(glob.glob(os.path.join(root, "target", "experiments", "*", "*", "run-record.json"))):
        od = (_load(p) or {}).get("outputDir")
        if od and not os.path.isabs(od) and ".." not in od.split("/"):
            d = os.path.join(root, od)
            if os.path.isdir(d) and all(os.path.realpath(d) != os.path.realpath(x) for x in out):
                out.append(d)
    return out


def _jsonl(p):
    try:
        with open(p, "r", encoding="utf-8") as f:
            return [json.loads(x) for x in f if x.strip()]
    except (OSError, ValueError):
        return None


def never_sent(d):
    """Entries of C's journalled sends that the AWS CLI refused before making any request: exit 252
    (CLI parameter validation) in sent.jsonl and in the paired send-message-batch journal line
    (the i-th send of aws-calls.jsonl), whose stderr names ParamValidation. 0 when the journals
    are missing, unreadable or do not pair (more sent.jsonl lines than journalled sends)."""
    rows = _jsonl(os.path.join(d, "sent.jsonl"))
    calls = _jsonl(os.path.join(d, "aws-calls.jsonl"))
    if not rows or calls is None:
        return 0
    sends = [c for c in calls if isinstance(c, dict) and c.get("operation") == "send-message-batch"]
    if len(rows) > len(sends):
        return 0
    n = 0
    for row, call in zip(rows, sends):
        if (isinstance(row, dict) and row.get("exitCode") == 252 and call.get("exitCode") == 252
                and "ParamValidation" in str(call.get("stderrHead") or "") and isinstance(row.get("entries"), list)):
            n += len(row["entries"])
    return n


def counted(d):
    """(key, vectors, basis) of one recorded run, or None when it wrote no vectors."""
    ctx = _load(os.path.join(d, "run-context.json")) or {}
    key = (ctx.get("experimentId"), ctx.get("startedAt"))
    res = _load(os.path.join(d, "stage-result.json"))
    if res and res.get("stage") == "loader":
        run = ("loader-run", (res.get("ids") or {}).get("sparkRunId"))
        if not res.get("window") or res.get("window") == "not recorded":
            return run, 0, "loader stage refused before its script ran"
        c = (_load(os.path.join(d, "collected-summary.json")) or {}).get("loader")
        put = _num((c.get("counters") or {}).get("portVectorsPut")) if isinstance(c, dict) else None
        cap = _num(res.get("effectiveVectorCap"))
        bound = int(cap) if cap is not None else PROJECT_CAP
        if put is not None and put > bound:
            return run, int(put), "portVectorsPut (above the recorded cap)"
        return run, bound, "the run's --vector-cap (total over all passes)" if cap is not None else "no cap recorded"
    argv = ctx.get("argv") or []
    if res is None and "--stage" in argv and argv[argv.index("--stage") + 1:argv.index("--stage") + 2] == ["loader"]:
        # a loader stage that left no stage-result.json (killed before its finally, or raw dir
        # partly lost): its upper bound, the cap it ran with (finding F3b)
        led = _load(os.path.join(d, "vector-ledger.json")) or {}
        cap = _num(led.get("effectiveVectorCap"))
        if cap is None and "--vector-cap" in argv:
            cap = _num(int(argv[argv.index("--vector-cap") + 1]))
        return (("loader-run", led.get("sparkRunId")), int(cap if cap is not None else PROJECT_CAP),
                "upper bound: no stage-result.json; the cap it ran with")
    summ = _load(os.path.join(d, "summary.json")) or {}
    if summ.get("schema") == "experiment-c-summary-v1":
        # max(written, sent, accepted): a run stopped with messages still queued writes them later
        # (F3a; review P15-WO-07c finding 3: count what was SENT, not only what SQS acknowledged)
        t = summ.get("workerTotals")
        w = _num(t.get("written")) if isinstance(t, dict) else None
        sent = _num(summ.get("messagesSent"))
        acc = _num(summ.get("messagesAcceptedBySqs"))
        n = max(int(w or 0), int(sent or 0), int(acc or 0))
        return key, n, "max(worker written %s, messages sent %s, accepted %s)" % (w, sent, acc)
    if summ.get("schema") == "experiment-f-summary-v1":
        # only V1, V2 and V3 can write a vector (the duplicate repeats V1, the poison never writes)
        t = summ.get("observedWorkerTotals")
        w = _num(t.get("written")) if isinstance(t, dict) else None
        sent = _num(summ.get("messagesSent"))
        n = max(int(w or 0), min(int(sent if sent is not None else 3), 3))
        return key, n, "max(worker written %s, valid jobs sent, at most 3)" % w
    # a C or F run that left no summary.json (killed before its finally): its upper bound from argv
    # (review P15-WO-07c finding 2): --count for C, 3 for F
    prog = os.path.basename(str(argv[0])) if argv else ""
    if not summ and prog == "backlog.py":
        cnt = int(argv[argv.index("--count") + 1]) if "--count" in argv else PROJECT_CAP
        refused = min(never_sent(d), cnt)
        if refused:
            return key, cnt - refused, ("upper bound: no summary.json; --count %d minus %d entries the AWS CLI refused "
                                        "before any request (exit 252 ParamValidation)" % (cnt, refused))
        return key, cnt, "upper bound: no summary.json; --count"
    if not summ and prog == "failure.py":
        return key, 3, "upper bound: no summary.json; V1, V2, V3"
    return None


def has_redacted_copy(root, eid, od):
    """The committed redacted copy of the run record's outputDir od exists: <id>/<basename of od>/ in the
    nested layout (B), or a flat <id>/ (A, C, D, E, F; it holds no raw-run-NN/). A nested copy of
    ANOTHER raw run of the same experiment does not excuse od (P15-WO-53)."""
    if not eid or "/" in eid or eid in (".", ".."):
        return False
    d = os.path.join(redacted_root(root), eid)
    if not os.path.isdir(d):
        return False
    if _nested(d):
        return os.path.isdir(os.path.join(d, os.path.basename(od.rstrip("/"))))
    return True


def missing_raw_dirs(root):
    """Run records (scripts/run-experiment.sh, target/experiments/<id>/<UTC>/run-record.json) whose
    outputDir is missing and that have no committed redacted copy (has_redacted_copy; finding F3c: an
    `sbt clean` deletes target/). The ledger refuses then: it cannot count what it cannot see."""
    out = []
    for p in sorted(glob.glob(os.path.join(root, "target", "experiments", "*", "*", "run-record.json"))):
        rr = _load(p) or {}
        od, eid = rr.get("outputDir"), rr.get("experimentId")
        if not od or os.path.isdir(os.path.join(root, od)):
            continue
        if has_redacted_copy(root, eid, od):
            continue
        out.append(od)
    return out


def ledger(root, exclude_spark_run=None, exclude_dir=None):
    """{"used": n, "runs": [...]}: every recorded run once; the loader passes of one Spark run once,
    at the largest count (their cap is one total). exclude_spark_run leaves that run out (a resume
    of it reuses its pinned cap)."""
    lost = missing_raw_dirs(root)
    if lost:
        raise ExperimentError("vector ledger: run record(s) name raw output that is gone and has no committed "
                              "redacted copy: %s (no `sbt clean` on the experiment day)" % ", ".join(lost), 3)
    seen, runs, best = set(), [], {}
    for d in run_dirs(root):
        if exclude_dir and os.path.realpath(d) == os.path.realpath(exclude_dir):
            continue  # the run that is asking (its own output dir is not an earlier run)
        c = counted(d)
        if c is None:
            continue
        key, n, basis = c
        if key[0] == "loader-run":
            if key[1] == exclude_spark_run and exclude_spark_run:
                continue
            k = key if key[1] else ("loader-dir", d)
            ctx = _load(os.path.join(d, "run-context.json")) or {}
            if not key[1] and ctx.get("experimentId") and ctx.get("startedAt"):
                # no Spark run recorded: the pass itself, so its raw dir and its redacted copy count once
                k = ("loader-pass", ctx["experimentId"], ctx["startedAt"])
            if k not in best or n > best[k][0]:
                best[k] = (n, d, basis)
            continue
        if key in seen and key != (None, None):
            continue
        seen.add(key)
        runs.append({"dir": os.path.relpath(d, root), "run": list(key), "vectors": n, "basis": basis})
    for k, (n, d, basis) in sorted(best.items(), key=lambda kv: str(kv[0])):
        runs.append({"dir": os.path.relpath(d, root), "run": list(k), "vectors": n, "basis": basis})
    return {"ledgerVersion": LEDGER_VERSION, "projectCap": PROJECT_CAP, "used": sum(r["vectors"] for r in runs), "runs": runs}


def writing_pass(root, spark_run, exclude_dir=None):
    """The recorded loader pass of this Spark run that wrote its vectors (portVectorsPut > 0 and the
    cap counters present), the latest one when several did; None when no recorded pass did. A later
    pass whose vector step is already COMPLETED (ALREADY_LOADED, RunLoader.scala:2211-2219) carries
    no cap counters of its own (review final finding 2)."""
    best = None
    for d in run_dirs(root):
        if exclude_dir and os.path.realpath(d) == os.path.realpath(exclude_dir):
            continue
        res = _load(os.path.join(d, "stage-result.json")) or {}
        if res.get("stage") != "loader" or (res.get("ids") or {}).get("sparkRunId") != spark_run:
            continue
        c = ((_load(os.path.join(d, "collected-summary.json")) or {}).get("loader") or {})
        counters = c.get("counters") if isinstance(c, dict) else None
        if not isinstance(counters, dict):
            continue
        put = _num(counters.get("portVectorsPut"))
        if put and put > 0 and _num(counters.get("vectorCap")) is not None:
            wh = _num(counters.get("vectorsWithheldByCap"))
            cand = {"dir": os.path.relpath(d, root), "pass": counters.get("attempt"),
                    "vectorsWithheldByCap": wh if wh is not None else "not recorded", "vectorCap": counters.get("vectorCap"),
                    "portVectorsPut": put, "finishedAt": res.get("finishedAt")}
            if best is None or str(cand["finishedAt"]) > str(best["finishedAt"]):
                best = cand
    return best


def pinned_cap(root, spark_run):
    """The --vector-cap an earlier loader pass of this Spark run ran with, or None."""
    caps = []
    for d in run_dirs(root):
        res = _load(os.path.join(d, "stage-result.json")) or {}
        if res.get("stage") == "loader" and (res.get("ids") or {}).get("sparkRunId") == spark_run \
                and res.get("window") not in (None, "not recorded") and _num(res.get("effectiveVectorCap")) is not None:
            caps.append(int(res["effectiveVectorCap"]))
    return max(caps) if caps else None


def preflight(root, this_run_max):
    """Refuses when the vectors already counted plus this run's maximum would pass the cap."""
    led = ledger(root)
    if led["used"] + this_run_max > PROJECT_CAP:
        raise ExperimentError("vector cap: %d already counted + %d for this run > %d" % (
            led["used"], this_run_max, PROJECT_CAP), 3)
    return led


def loader_cap(root, manifest_cap, spark_run=None, exclude_dir=None):
    """The loader stage's effective --vector-cap (the run's vector total): a resume of a Spark run
    that already ran a loader pass reuses that pinned cap (the RunLedger refuses another one);
    otherwise min(the manifest's cap, the remaining budget). Refuses below one batch (50) or when a
    pinned cap is above the manifest's. next_record.py and stage_run.py compute the same value, so
    the command the record binds is the command that runs."""
    pinned = pinned_cap(root, spark_run) if spark_run else None
    led = ledger(root, exclude_spark_run=spark_run, exclude_dir=exclude_dir)
    if pinned is not None:
        if pinned > manifest_cap or led["used"] + pinned > PROJECT_CAP:
            raise ExperimentError("vector cap: the pinned cap %d of Spark run %s no longer fits (manifest %d, "
                                  "%d already counted)" % (pinned, spark_run, manifest_cap, led["used"]), 3)
        return pinned, dict(led, pinnedCap=pinned)
    eff = min(manifest_cap, PROJECT_CAP - led["used"])
    if eff < MIN_LOADER_CAP:
        raise ExperimentError("vector cap: only %d of %d vectors left; a loader pass needs at least %d" % (
            PROJECT_CAP - led["used"], PROJECT_CAP, MIN_LOADER_CAP), 3)
    return eff, led
