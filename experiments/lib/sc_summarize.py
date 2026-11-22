"""Pure summarisers over RAW experiment files (owner: experiment-engineer; rule
experiment-summaries/1). No I/O beyond what the caller passes in, so every function is tested
offline against recorded sample inputs. A value the raw data does not contain is reported as the
string "not recorded", never as 0.
"""

import datetime
import math
import re

from sc_experiment import NOT_RECORDED

SUMMARY_VERSION = "experiment-summaries/1"

# ------------------------------------------------------------------ Hadoop run manifest
FRAMEWORK_KEYS = (
    "TOTAL_LAUNCHED_MAPS", "TOTAL_LAUNCHED_REDUCES", "REDUCE_SHUFFLE_BYTES", "MAP_OUTPUT_MATERIALIZED_BYTES",
    "NUM_FAILED_MAPS", "NUM_FAILED_REDUCES", "NUM_KILLED_MAPS", "NUM_KILLED_REDUCES", "SPILLED_RECORDS",
    "MAP_INPUT_RECORDS", "MAP_OUTPUT_RECORDS", "REDUCE_INPUT_RECORDS", "CPU_MILLISECONDS", "GC_TIME_MILLIS",
    "MILLIS_MAPS", "MILLIS_REDUCES",
)
WORK_COUNTERS = ("INPUT_RECORDS", "ACCEPTED", "REJECTED", "WORKS_EMITTED", "SELECTED_WORKS_EMITTED",
                 "EMITTED_PAIRS", "MENTIONS_EMITTED", "MATCH_CANDIDATES_EMITTED", "TEAMS_EMITTED")


def hadoop_summary(run_manifest):
    """Counters of a Hadoop `_run-manifest.json`: ScholarChain counters per job (jobGraph[].counters),
    framework counters per job (variable.frameworkCounters; "not recorded" when the key or the job is
    absent, never 0), elapsed time per job, and the run totals of the framework counters (only over
    jobs that recorded them, with the list of jobs that did not)."""
    jobs = {}
    for j in run_manifest.get("jobGraph", []) or []:
        name = j.get("job")
        if name:
            jobs[name] = dict(j.get("counters") or {})
    variable = run_manifest.get("variable") or {}
    fw_all = variable.get("frameworkCounters")
    framework = {}
    for name in sorted(jobs):
        if not isinstance(fw_all, dict) or name not in fw_all or not fw_all[name]:
            framework[name] = NOT_RECORDED
        else:
            framework[name] = {k: fw_all[name].get(k, NOT_RECORDED) for k in FRAMEWORK_KEYS}
    totals, missing = {}, []
    for name, fw in framework.items():
        if fw == NOT_RECORDED:
            missing.append(name)
            continue
        for k in FRAMEWORK_KEYS:
            v = fw.get(k)
            if isinstance(v, (int, float)):
                totals[k] = totals.get(k, 0) + v
    work = {}
    for c in WORK_COUNTERS:
        found = {name: cs[c] for name, cs in jobs.items() if c in cs}
        work[c] = found if found else NOT_RECORDED
    return {
        "summaryVersion": SUMMARY_VERSION,
        "runId": run_manifest.get("runId", NOT_RECORDED),
        "datasetSnapshot": run_manifest.get("datasetSnapshot", NOT_RECORDED),
        "codeVersion": run_manifest.get("codeVersion", NOT_RECORDED),
        "executor": run_manifest.get("executor", NOT_RECORDED),
        "workCounters": work,
        "countersPerJob": jobs,
        "frameworkCountersPerJob": framework if isinstance(fw_all, dict) else
        {name: NOT_RECORDED for name in sorted(jobs)},
        "frameworkTotals": totals if totals else NOT_RECORDED,
        "frameworkNotRecordedForJobs": sorted(missing) if isinstance(fw_all, dict) else sorted(jobs),
        "elapsedMillisPerJob": variable.get("elapsedMillisPerJob", NOT_RECORDED),
        "elapsedMillisTotal": variable.get("elapsedMillisTotal", NOT_RECORDED),
        "observed": run_manifest.get("observed", NOT_RECORDED),
    }


# ------------------------------------------------------------------ EMR step logs
_HEAP_RE = re.compile(r"-XX:MaxHeapSize=(\d+)")
_JSONL_RE = re.compile(r"^jsonl (\S+) lines=(\d+) sha256=([0-9a-f]{64})\s*$")
_EXPORT_RE = re.compile(r"^jsonl export: (\S+)\s*$")
_COMPLETE_RE = re.compile(r"^complete: (\S+)\s*$")
_DENIED_RE = re.compile(r"(AccessDenied|Access Denied|Status Code: 403|\b403 Forbidden\b|HTTP 403)")
_TMP_RE = re.compile(r"(java\.io\.tmpdir\S*|/tmp/\S+|/mnt\S*)")
TEMP_FILES_MARKER = "TEMPORARY FILES REMAIN"


def scan_step_logs(stdout_text, stderr_text):
    """First-run checks over one EMR step's stdout and stderr (review C2 and finding B):
    the MaxHeapSize line, the export lines, AccessDenied/403 lines that name curated/hadoop/, the
    `TEMPORARY FILES REMAIN` line (stderr), and any temporary or spill path mentioned.
    A log that was not fetched is passed as None and reported as "not recorded"."""
    out = {"summaryVersion": SUMMARY_VERSION}
    if stdout_text is None:
        out["stdout"] = NOT_RECORDED
    else:
        heap = _HEAP_RE.findall(stdout_text)
        jsonl, export, complete = [], None, None
        for line in stdout_text.splitlines():
            m = _JSONL_RE.match(line.strip())
            if m:
                jsonl.append({"file": m.group(1), "lines": int(m.group(2)), "sha256": m.group(3)})
            m = _EXPORT_RE.match(line.strip())
            if m:
                export = m.group(1)
            m = _COMPLETE_RE.match(line.strip())
            if m:
                complete = m.group(1)
        out["stdout"] = {
            "maxHeapSizeBytes": int(heap[0]) if heap else NOT_RECORDED,
            "maxHeapSizeLine": ("-XX:MaxHeapSize=%s" % heap[0]) if heap else NOT_RECORDED,
            "jsonlFiles": jsonl if jsonl else NOT_RECORDED,
            "jsonlExportUri": export or NOT_RECORDED,
            "completeLine": complete or NOT_RECORDED,
        }
    denied = []
    for name, text in (("stdout", stdout_text), ("stderr", stderr_text)):
        if text is None:
            continue
        for i, line in enumerate(text.splitlines(), 1):
            if _DENIED_RE.search(line):
                denied.append({"log": name, "line": i, "curatedHadoop": "curated/hadoop" in line,
                               "text": line.strip()[:300]})
    out["accessDenied"] = {
        "checked": [n for n, t in (("stdout", stdout_text), ("stderr", stderr_text)) if t is not None],
        "lines": denied,
        "curatedHadoopDenied": any(d["curatedHadoop"] for d in denied),
    }
    if stderr_text is None:
        out["temporaryFilesRemain"] = NOT_RECORDED
    else:
        hits = [i for i, line in enumerate(stderr_text.splitlines(), 1) if TEMP_FILES_MARKER in line]
        out["temporaryFilesRemain"] = {"found": bool(hits), "lines": hits}
    paths = set()
    for text in (stdout_text, stderr_text):
        if text:
            paths.update(_TMP_RE.findall(text))
    out["tempOrSpillPathsMentioned"] = sorted(paths) if paths else NOT_RECORDED
    return out


# ------------------------------------------------------------------ batch_run summaries (ER, loader)
def find_batch_runs(log_events, family):
    """batch_run events of one family from filter-log-events output (events[].message JSON)."""
    found = []
    for ev in log_events:
        msg = ev.get("message", "")
        i = msg.find("{")
        if i < 0 or '"batch_run"' not in msg:
            continue
        try:
            import json
            doc = json.loads(msg[i:])
        except ValueError:
            continue
        if doc.get("event") == "batch_run" and doc.get("family") == family:
            doc["_logTimestamp"] = ev.get("timestamp")
            found.append(doc)
    return found


PEAK_HEAP_KEYS = ("peakHeapUsedBytes", "heapPeakBytes", "jvmPeakHeapUsedBytes", "peakHeapBytes")


def er_summary(batch_run, input_sizes):
    """ER evidence before B (human decision "Accept, check after A"): bytes of the three ER input
    files (head-object sizes), decisions in all and per resolution task, the input limit, and the
    peak heap if the summary carries one (it does not today: "not recorded")."""
    sizes = {}
    for name in ("selected-works.jsonl", "match-candidates.jsonl", "pair-candidates.jsonl"):
        v = input_sizes.get(name)
        sizes[name] = v if isinstance(v, int) else NOT_RECORDED
    known = [v for v in sizes.values() if isinstance(v, int)]
    total = sum(known) if len(known) == 3 else NOT_RECORDED
    mix = NOT_RECORDED
    if isinstance(total, int) and total > 0:
        mix = {k: round(v / total, 6) for k, v in sizes.items()}
    if batch_run is None:
        return {"summaryVersion": SUMMARY_VERSION, "inputBytes": sizes, "inputBytesTotal": total,
                "inputShare": mix, "batchRun": NOT_RECORDED, "decisions": NOT_RECORDED,
                "decisionsPerTask": NOT_RECORDED, "peakHeapBytes": NOT_RECORDED}
    c = batch_run.get("counters") or {}
    per_task = {}
    for k, v in c.items():
        if "." in k:
            task, what = k.split(".", 1)
            per_task.setdefault(task, {})[what] = v
    peak = NOT_RECORDED
    for k in PEAK_HEAP_KEYS:
        if k in c:
            peak = c[k]
            break
    return {
        "summaryVersion": SUMMARY_VERSION,
        "inputBytes": sizes, "inputBytesTotal": total, "inputShare": mix,
        "outcome": batch_run.get("outcome", NOT_RECORDED), "exitCode": batch_run.get("exitCode", NOT_RECORDED),
        "durationMs": batch_run.get("durationMs", NOT_RECORDED),
        "decisions": c.get("decisions", NOT_RECORDED),
        "decisionsPerTask": per_task if per_task else NOT_RECORDED,
        "inputBytesRead": c.get("inputBytesRead", NOT_RECORDED),
        "inputLimitBytes": c.get("inputLimitBytes", NOT_RECORDED),
        "inputLimitMaxHeapBytes": c.get("inputLimitMaxHeapBytes", NOT_RECORDED),
        "peakHeapBytes": peak,
        "erRunId": (batch_run.get("provenance") or {}).get("erRunId", NOT_RECORDED),
        "batchRun": "present",
    }


# ------------------------------------------------------------------ Spark load manifest
def load_manifest_summary(load_manifest, max_vectors):
    """Record counts of a Spark `_load-manifest.json` by (name, target, format); the graph edge count
    of record (COAUTHORED_WITH, NEPTUNE CSV); the semantic summary count (S3_VECTORS JSON_LINES), and
    whether a loader pass with --max-vectors can COMPLETE (every summary embedded) or will stay
    PARTIAL (RunLoader: a vector entry with batches left is DEFERRED, the run step PARTIAL, and the
    active-run pointer is not moved)."""
    rows = []
    edge_counts, summary_counts = [], []
    for e in load_manifest.get("entries", []) or []:
        rec = e.get("recordCount", NOT_RECORDED)
        rows.append({"name": e.get("name"), "target": e.get("target"), "format": e.get("format"),
                     "window": e.get("window"), "records": rec})
        if e.get("name") == "COAUTHORED_WITH" and e.get("target") == "NEPTUNE" and e.get("format") == "CSV":
            edge_counts.append(rec)
        if e.get("target") == "S3_VECTORS" and e.get("format") == "JSON_LINES":
            summary_counts.append(rec)
    # summed over windows; "not recorded" if no such entry or any count is missing
    edges = sum(edge_counts) if edge_counts and all(isinstance(x, int) for x in edge_counts) else NOT_RECORDED
    summaries = (sum(summary_counts) if summary_counts and all(isinstance(x, int) for x in summary_counts)
                 else NOT_RECORDED)
    can_complete = NOT_RECORDED
    withheld = NOT_RECORDED
    if isinstance(summaries, int):
        can_complete = summaries <= max_vectors
        withheld = max(0, summaries - max_vectors)
    return {"summaryVersion": SUMMARY_VERSION, "entries": rows, "coauthoredWithEdges": edges,
            "semanticSummaries": summaries, "loaderMaxVectors": max_vectors,
            "loadCanCompleteWithinMaxVectors": can_complete,
            "expectedVectorsWithheldByCap": withheld,
            "capNote": "with --vector-cap (P15-WO-15/18) the load COMPLETEs with a deterministic subset of at most the "
                       "cap; the rest is withheld and counted in vectorsWithheldByCap"}


# ------------------------------------------------------------------ EMR capacity over time
_FRACTION_RE = re.compile(r"(T\d{2}:\d{2}:\d{2})\.(\d+)")


def _ts(v):
    """AWS CLI timestamps: ISO-8601 strings (any offset; a fraction of any length, cut or padded to
    the 6 digits Python 3.9 parses, for example the JVM's nanosecond `startedAt` of a batch_run
    line) or epoch seconds."""
    if v is None:
        return None
    if isinstance(v, (int, float)):
        return datetime.datetime.fromtimestamp(v, datetime.timezone.utc)
    s = str(v).replace("Z", "+00:00")
    s = _FRACTION_RE.sub(lambda m: "%s.%s" % (m.group(1), (m.group(2) + "000000")[:6]), s, count=1)
    try:
        t = datetime.datetime.fromisoformat(s)
    except ValueError:
        return None
    return t if t.tzinfo else t.replace(tzinfo=datetime.timezone.utc)


def emr_capacity_timeline(list_instances, fleets=None):
    """Provisioned and released EMR capacity over time from `aws emr list-instances` (each
    instance's Status.Timeline CreationDateTime, ReadyDateTime, EndDateTime), and the requested
    capacity from `list-instance-fleets` (Target/Provisioned On-Demand and Spot capacity)."""
    events = []
    per = []
    for inst in list_instances.get("Instances", []) or []:
        tl = (inst.get("Status") or {}).get("Timeline") or {}
        created, ready, ended = _ts(tl.get("CreationDateTime")), _ts(tl.get("ReadyDateTime")), _ts(tl.get("EndDateTime"))
        group = inst.get("InstanceFleetId") or inst.get("InstanceGroupId") or NOT_RECORDED
        market = inst.get("Market", NOT_RECORDED)
        per.append({"instanceId": inst.get("Ec2InstanceId", inst.get("Id")), "group": group, "market": market,
                    "instanceType": inst.get("InstanceType", NOT_RECORDED),
                    "createdAt": created.isoformat() if created else NOT_RECORDED,
                    "readyAt": ready.isoformat() if ready else NOT_RECORDED,
                    "endedAt": ended.isoformat() if ended else NOT_RECORDED})
        if created:
            events.append((created, "requested", +1, group, market))
        if ready:
            events.append((ready, "provisioned", +1, group, market))
        if ended:
            events.append((ended, "released", -1, group, market))
    events.sort(key=lambda e: (e[0], e[1]))
    series, running, requested = [], 0, 0
    for t, kind, d, group, market in events:
        if kind == "requested":
            requested += 1
        elif kind == "provisioned":
            running += 1
        else:
            running -= 1
            requested -= 1
        series.append({"at": t.isoformat(), "event": kind, "group": group, "market": market,
                       "instancesRequestedOrRunning": requested, "instancesRunning": running})
    req = NOT_RECORDED
    if fleets is not None:
        req = []
        for f in fleets.get("InstanceFleets", []) or []:
            req.append({k: f.get(k, NOT_RECORDED) for k in (
                "Id", "Name", "InstanceFleetType", "TargetOnDemandCapacity", "TargetSpotCapacity",
                "ProvisionedOnDemandCapacity", "ProvisionedSpotCapacity")})
    return {"summaryVersion": SUMMARY_VERSION, "instances": per, "timeline": series,
            "peakInstancesRunning": max([s["instancesRunning"] for s in series] or [0]) if series else NOT_RECORDED,
            "requestedCapacityByFleet": req}


# ------------------------------------------------------------------ latency statistics
def percentile(values, p):
    """Nearest-rank percentile (p in 0..100) of a non-empty list; "not recorded" when empty."""
    xs = sorted(v for v in values if isinstance(v, (int, float)))
    if not xs:
        return NOT_RECORDED
    k = max(1, int(math.ceil(p / 100.0 * len(xs))))
    return xs[k - 1]


def latency_stats(values):
    xs = [v for v in values if isinstance(v, (int, float))]
    return {"count": len(xs), "p50": percentile(xs, 50), "p95": percentile(xs, 95), "p99": percentile(xs, 99),
            "max": max(xs) if xs else NOT_RECORDED, "mean": (sum(xs) / len(xs)) if xs else NOT_RECORDED}


# ------------------------------------------------------------------ queue and scaling timelines
SCALING_RULE = "experiment-scaling-events/3"
_DESIRED_RE = re.compile(r"desired count (?:from (\d+) )?to (\d+)")


def scaling_events(activities, baseline_desired=NOT_RECORDED, window=None, not_before=None):
    """Scale-out and scale-in events from `application-autoscaling describe-scaling-activities`
    (rule experiment-scaling-events/3; /2 P15-WO-33; /3 P15-WO-37a, review finding 4).

    /3: with `not_before` (the baseline sample's time) the counted window starts at the baseline:
    an activity inside `window` but before it is listed apart (preBaseline, preBaselineExcluded) and
    never seeds or moves `from`, because the baseline desired count already reflects it. Events
    whose kind cannot be derived are counted (kindNotRecorded) instead of disappearing into the
    scale-out and scale-in counts. Without `not_before` the counts equal /2's.

    Application Auto Scaling writes "Setting desired count to N." (no "from"; C-r2 raw-run-01), so:
    activities are ordered by their PARSED StartTime (it carries an offset, for example -06:00;
    text order is wrong across offsets); only those whose StartTime lies in `window`
    (start, end; ISO-8601; both ends included; None keeps every activity) are counted, because the
    call has no time filter and returns earlier runs' activities too; `from` is the description's
    own "from N" when present, else the `to` of the previous Successful activity in the window,
    seeded with `baseline_desired` (the run's baseline sample); a failed activity does not move it.
    A `from` that cannot be derived is "not recorded", and so is its kind."""
    lo = _ts(window[0]) if window else None
    hi = _ts(window[1]) if window else None
    nb = _ts(not_before) if not_before else None
    rows, excluded, pre = [], 0, []
    for a in activities.get("ScalingActivities", []) or []:
        t = _ts(a.get("StartTime"))
        if window and (t is None or (lo and t < lo) or (hi and t > hi)):
            excluded += 1
            continue
        if nb is not None and (t is None or t < nb):
            pre.append({"startTime": a.get("StartTime"), "statusCode": a.get("StatusCode"),
                        "description": a.get("Description")})
            continue
        rows.append((t, a))
    rows.sort(key=lambda r: (r[0] is None, r[0] or datetime.datetime.min.replace(tzinfo=datetime.timezone.utc)))
    base = baseline_desired if isinstance(baseline_desired, int) and not isinstance(baseline_desired, bool) else None
    prev, prev_source = base, "baseline desired count"
    out = []
    for t, a in rows:
        m = _DESIRED_RE.search(a.get("Description", "") or "")
        to = int(m.group(2)) if m else None
        if m and m.group(1) is not None:
            f, source = int(m.group(1)), "description"
        elif m and prev is not None:
            f, source = prev, prev_source
        else:
            f, source = None, NOT_RECORDED
        kind = NOT_RECORDED
        if f is not None and to is not None:
            kind = "scale-out" if to > f else ("scale-in" if to < f else "no-change")
        out.append({"startTime": a.get("StartTime"),
                    "startTimeUtc": t.astimezone(datetime.timezone.utc).isoformat() if t else NOT_RECORDED,
                    "endTime": a.get("EndTime", NOT_RECORDED),
                    "statusCode": a.get("StatusCode"), "description": a.get("Description"),
                    "cause": a.get("Cause", NOT_RECORDED), "kind": kind,
                    "from": f if f is not None else NOT_RECORDED, "fromSource": source,
                    "to": to if to is not None else NOT_RECORDED})
        if to is not None and a.get("StatusCode") == "Successful":
            prev, prev_source = to, "previous activity"
    return {"summaryVersion": SUMMARY_VERSION, "rule": SCALING_RULE, "events": out,
            "baselineDesired": base if base is not None else NOT_RECORDED,
            "window": {"start": window[0], "end": window[1]} if window else NOT_RECORDED,
            "excludedOutsideWindow": excluded,
            "notBefore": not_before if not_before else NOT_RECORDED,
            "preBaselineExcluded": len(pre), "preBaseline": pre,
            "kindNotRecorded": sum(1 for e in out if e["kind"] == NOT_RECORDED),
            "scaleOut": sum(1 for e in out if e["kind"] == "scale-out" and e["statusCode"] == "Successful"),
            "scaleIn": sum(1 for e in out if e["kind"] == "scale-in" and e["statusCode"] == "Successful")}


def drain_time(samples, sent_at, depth_key="visible", inflight_key="inFlight"):
    """Seconds from the first send to the first sample after it with an empty queue (visible and in
    flight both 0); "not recorded" if the queue never emptied in the samples."""
    t0 = _ts(sent_at)
    for s in samples:
        t = _ts(s.get("at"))
        if t and t0 and t >= t0 and s.get(depth_key) == 0 and s.get(inflight_key) == 0:
            return (t - t0).total_seconds()
    return NOT_RECORDED


WORKER_RUNS_RULE = "experiment-worker-runs/2"
WORKER_COUNTER_KEYS = ("received", "written", "alreadyStored", "invalid", "conflicts", "embedFailed", "embedRefused",
                       "writeFailed", "deleteFailed", "embedRequests", "receives", "receiveErrors", "workerErrors")


def worker_runs(log_events, not_before=None):
    """The embedding worker's run summaries (rule experiment-worker-runs/2, P15-WO-33): the generic
    `batch_run` line of family `embedding` (modules/services BatchMain.scala:477-503; schema
    batch-run-summary-v1), one per worker task run. Counters come from `counters`
    (EmbeddingFamily.countersOf, BatchMain.scala:915-929), `stoppedBy` from `provenance.stoppedBy`;
    each run's outcome, exitCode and detail are kept.

    A run with EMPTY counters exited before the worker ran (DEPENDENCY, CONFIG or USAGE:
    BatchMain.fail) and has nothing to add; it is listed under excludedRuns with its detail and
    left out of the totals (a failed start must not turn the totals into "not recorded"). So is a
    run whose own startedAt is before `not_before` (the experiment's start: it cannot hold this
    experiment's messages). Over the counted runs, a total is a number only when every counted run
    reports the key (review finding 10): no counted run, or one without the key, gives
    "not recorded", never 0."""
    t0 = _ts(not_before) if not_before else None
    details, counted, excluded = [], [], []
    for ev in log_events:
        found = find_batch_runs([ev], "embedding")  # the same line parser as the ER and loader summaries
        if not found:
            continue
        doc = found[0]
        prov = doc.get("provenance") if isinstance(doc.get("provenance"), dict) else {}
        c = doc.get("counters") if isinstance(doc.get("counters"), dict) else {}
        row = {"logStreamName": ev.get("logStreamName", NOT_RECORDED),
               "logTimestamp": doc.get("_logTimestamp"), "startedAt": doc.get("startedAt", NOT_RECORDED),
               "finishedAt": doc.get("finishedAt", NOT_RECORDED), "durationMs": doc.get("durationMs", NOT_RECORDED),
               "outcome": doc.get("outcome", NOT_RECORDED), "exitCode": doc.get("exitCode", NOT_RECORDED),
               "detail": doc.get("detail"), "stoppedBy": prov.get("stoppedBy", NOT_RECORDED), "counters": c}
        details.append(row)
        started = _ts(doc.get("startedAt"))
        if t0 is not None and started is not None and started < t0:
            excluded.append(dict(row, reason="started before this experiment's start (%s)" % not_before))
        elif not c:
            excluded.append(dict(row, reason="no counters (exit before the worker ran)"))
        else:
            counted.append(row)
    totals = {}
    for k in WORKER_COUNTER_KEYS:
        vals = [r["counters"].get(k) for r in counted]
        totals[k] = (sum(int(v) for v in vals) if counted and all(isinstance(v, (int, float)) and not isinstance(v, bool)
                                                                    for v in vals) else NOT_RECORDED)
    outcomes = {}
    for r in details:
        outcomes[str(r["outcome"])] = outcomes.get(str(r["outcome"]), 0) + 1
    return {"summaryVersion": SUMMARY_VERSION, "rule": WORKER_RUNS_RULE, "runs": len(details),
            "runsCounted": len(counted),
            "runsExcludedNoCounters": sum(1 for r in excluded if r["reason"].startswith("no counters")),
            "runsStartedBeforeExperiment": sum(1 for r in excluded if r["reason"].startswith("started before")),
            "totals": totals, "stoppedBy": sorted({str(r["stoppedBy"]) for r in counted}), "outcomes": outcomes,
            "excludedRuns": excluded, "runDetails": details}


EVIDENCE_LOOKUP_RULE = "services-evidence-lookup/2"
EVIDENCE_LOOKUP_COUNTERS = ("created", "unchanged", "replaced", "kept", "invalid", "failed", "skipped")


def evidence_lookup_writes(log_events):
    """`evidence_lookup_write` lines (rule services-evidence-lookup/2, P15-WO-14: counters per answer,
    no principal; modules/services EvidenceLookups.scala) from the API log group: per answer and in
    total, for each of created, unchanged, replaced, kept, invalid, failed and skipped, plus the
    evidence IDs per answer; a counter absent from a line is "not recorded"."""
    import json
    per = []
    for ev in log_events:
        msg = ev.get("message", "")
        i = msg.find("{")
        if i < 0 or "evidence_lookup_write" not in msg:
            continue
        try:
            doc = json.loads(msg[i:])
        except ValueError:
            continue
        if doc.get("event") == "evidence_lookup_write":
            doc["_logTimestamp"] = ev.get("timestamp")
            per.append(doc)
    if not per:
        return {"summaryVersion": SUMMARY_VERSION, "rule": EVIDENCE_LOOKUP_RULE, "answers": 0, "counters": NOT_RECORDED,
                "rulesSeen": []}
    counters = {}
    for k in EVIDENCE_LOOKUP_COUNTERS + ("evidenceIds",):
        vals = [d.get(k) for d in per]
        nums = [v for v in vals if isinstance(v, (int, float)) and not isinstance(v, bool)]
        counters[k] = ({"sum": sum(nums), "max": max(nums), "p50": percentile(nums, 50)} if len(nums) == len(vals)
                       else NOT_RECORDED)
    return {"summaryVersion": SUMMARY_VERSION, "rule": EVIDENCE_LOOKUP_RULE, "answers": len(per), "counters": counters,
            "rulesSeen": sorted({str(d.get("rule")) for d in per})}


MODEL_CALL_COST_RULE = "experiment-model-call-cost/2"


def model_call_costs(log_events, model_ids=None, workflows=None):
    """A list-price estimate from the call log (prompts/models/models-v4.md "Cost ledger", price
    table model-price-table/2; rule experiment-model-call-cost/2): the sum of estimatedCostUsd over
    the `model_call` lines
    (model-call-log-v2, one per provider HTTP request, failed and retried ones included) of the
    collection window, with the record count, the records without a cost (Bedrock or an absent
    field), outcomes and price-table versions. Every line of the log group in the window is counted,
    also requests of other callers in that window (stated, not filtered). /2 (P15-WO-37b N2): with
    `workflows` (queries whose POST started a workflow) > 0 and no record found, the sum is "not
    recorded" (missing lines, not a zero cost); with records lacking a cost the sum is flagged a
    lower bound."""
    import json
    recs = []
    for ev in log_events:
        msg = ev.get("message", "")
        i = msg.find("{")
        if i < 0 or "model_call" not in msg:
            continue
        try:
            doc = json.loads(msg[i:])
        except ValueError:
            continue
        if doc.get("event") == "model_call" and (model_ids is None or doc.get("modelId") in model_ids):
            recs.append(doc)
    costs = [d.get("estimatedCostUsd") for d in recs]
    nums = [c for c in costs if isinstance(c, (int, float)) and not isinstance(c, bool)]
    outcomes = {}
    for d in recs:
        k = str(d.get("outcome"))
        outcomes[k] = outcomes.get(k, 0) + 1
    missing = not recs and isinstance(workflows, int) and workflows > 0
    return {"summaryVersion": SUMMARY_VERSION, "rule": MODEL_CALL_COST_RULE, "records": len(recs),
            "estimatedCostUsd": NOT_RECORDED if missing else (round(sum(nums), 6) if recs else 0.0),
            "missingRecords": missing, "workflows": workflows if workflows is not None else NOT_RECORDED,
            "isLowerBound": len(costs) != len(nums),
            "basis": "list-price estimate (model-price-table/2) from the call log; not a bill",
            "recordsWithoutCost": len(costs) - len(nums), "outcomes": outcomes,
            "priceTableVersions": sorted({str(d.get("priceTableVersion")) for d in recs}),
            "scope": "every model_call line of the API log group in the collection window (other callers included)"}


def pick_er_run(batch_runs, hadoop_run_id):
    """The ER run ID of THIS chain (review finding 1): from the ER batch_run summaries of this
    stage's window whose provenance runId is this chain's Hadoop run and which name an erRunId.
    Returns (erRunId or None, reason)."""
    ids = sorted({(b.get("provenance") or {}).get("erRunId") for b in batch_runs
                  if (b.get("provenance") or {}).get("runId") == hadoop_run_id and (b.get("provenance") or {}).get("erRunId")})
    if len(ids) == 1:
        return ids[0], "batch_run summary"
    if not ids:
        return None, "no ER batch_run summary of Hadoop run %s names an erRunId" % hadoop_run_id
    return None, "more than one ER run of Hadoop run %s in this stage's window: %s" % (hadoop_run_id, ", ".join(ids))


def spark_run_matches(run_manifest, hadoop_run_id, er_run_id):
    """True when a Spark `_run-manifest.json` lists this chain's Hadoop AND ER run IDs as inputs."""
    ins = {i.get("runId") for i in (run_manifest.get("inputs") or []) if isinstance(i, dict)}
    return hadoop_run_id in ins and er_run_id in ins


def loader_summary(batch_run, vector_cap, writer=None):
    """The loader's batch_run summary with the capped-load counters (P15-WO-15/18): vectorCap (the
    run's total cap; absent when the load had no cap, never 0) and vectorsWithheldByCap (summaries
    not embedded because of the cap; "not recorded" when absent).

    The cap counters are taken only from the pass that WROTE the vectors (portVectorsPut > 0). A
    later pass whose vector step is already COMPLETED (ALREADY_LOADED) carries vectorsWithheldByCap
    0 although nothing was withheld by it (review final finding 2); its summary says "not recorded
    in this pass (see pass <n>)" and names the writing pass (`writer`, from
    sc_vectors.writing_pass), never 0. The raw counters stay unchanged under "counters"."""
    if batch_run is None:
        return {"summaryVersion": SUMMARY_VERSION, "batchRun": NOT_RECORDED, "outcome": NOT_RECORDED,
                "vectorsWithheldByCap": NOT_RECORDED, "vectorCap": NOT_RECORDED, "requestedVectorCap": vector_cap}
    c = batch_run.get("counters") or {}
    put = c.get("portVectorsPut")
    wrote = isinstance(put, (int, float)) and not isinstance(put, bool) and put > 0
    base = {"summaryVersion": SUMMARY_VERSION, "batchRun": "present", "outcome": batch_run.get("outcome", NOT_RECORDED),
            "exitCode": batch_run.get("exitCode", NOT_RECORDED), "durationMs": batch_run.get("durationMs", NOT_RECORDED),
            "counters": c, "requestedVectorCap": vector_cap, "passWroteVectors": wrote}
    if not wrote:
        ref = ("see pass %s (%s)" % (writer.get("pass"), writer.get("dir")) if writer
               else "no recorded pass of this run wrote vectors")
        note = "not recorded in this pass (%s)" % ref
        base.update({"vectorsWithheldByCap": note, "vectorCap": note, "capMatchesRequest": NOT_RECORDED,
                     "withheldFromWritingPass": writer if writer else NOT_RECORDED})
        return base
    cap = c.get("vectorCap")
    withheld = c.get("vectorsWithheldByCap")
    # a missing OR null counter is "not recorded", never null or 0 (review P15-WO-07c finding 7)
    base.update({"vectorsWithheldByCap": withheld if isinstance(withheld, (int, float)) and not isinstance(withheld, bool)
                 else NOT_RECORDED,
                 "vectorCap": cap if cap is not None else "absent (the load ran without a cap)",
                 "capMatchesRequest": (cap == vector_cap) if (cap is not None and vector_cap is not None) else NOT_RECORDED})
    return base
