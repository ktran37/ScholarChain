"""Read-only collector for Experiments A and B (owner: experiment-engineer; rule
experiment-pipeline-collect/3; 3: the whole EMR cluster ID from the execution history, P15-WO-33,
after A3-r4 cut j-01212931T7C0TDBQ0NXW to 16 characters and list-steps refused it as
MalformedClusterId). Called by stage_run.py after its stage, also after a failure.

Every AWS call is a read (sc_tools.Tools.aws_read / s3_get_object) under the read-only profile.
Raw API answers are stored create-only exactly as returned; the summaries next to them are
computed by sc_summarize from those raw files. Decompressed copies of the gzip step logs are
derived files (the .gz original is kept; archive-evidence.sh does not copy .gz files).

Collected per EMR cluster (Hadoop and Spark executions): describe-cluster, list-instance-fleets
or list-instance-groups, list-instances (provisioned and released capacity over time),
list-steps, every step's stdout.gz and stderr.gz (MaxHeapSize line, export lines, AccessDenied/403
under curated/hadoop/, TEMPORARY FILES REMAIN, tmp and spill paths), the AWS/ElasticMapReduce
metrics over the cluster's life (60 s), and the Step Functions execution history (whether
RunJobFlow accepted the request, for B the Spot task fleet at target 0). Then: the Hadoop run
manifest counters (frameworkCounters "not recorded" when absent), export-manifest.json presence,
the byte sizes of the three ER input files, the ER and loader batch_run summaries, and the Spark
load manifest (edge count, semantic summaries, whether the loader's --max-vectors lets the load
COMPLETE).
"""

import datetime
import gzip
import json
import re

from sc_experiment import NOT_RECORDED, iso
import sc_summarize as S

EMR_METRICS = ("TotalUnitsRequested", "TotalNodesRequested", "TotalUnitsRunning", "TotalNodesRunning",
               "CoreNodesRunning", "CoreNodesPending", "TaskNodesRunning", "TaskNodesPending",
               "ContainerPending", "ContainerAllocated", "AppsRunning", "AppsPending",
               "YARNMemoryAvailablePercentage", "IsIdle")
LOG_GROUPS = {"er": "/scholarchain-course/entity-resolution", "loader": "/scholarchain-course/loader"}
ER_INPUTS = ("selected-works.jsonl", "match-candidates.jsonl", "pair-candidates.jsonl")


def _parse_s3_uri(uri):
    if not uri or not uri.startswith("s3://"):
        return None, None
    rest = uri[5:]
    bucket, _, key = rest.partition("/")
    return bucket, key


def _ms(ts):
    t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=datetime.timezone.utc)
    return int(t.timestamp() * 1000)


def _shift(ts, minutes):
    t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S") + datetime.timedelta(minutes=minutes)
    return t.strftime("%Y-%m-%dT%H:%M:%SZ")


def collect_cluster(tools, label, cluster_id, exec_arn, log_uri, window):
    out = {"clusterId": cluster_id or NOT_RECORDED, "executionArn": exec_arn or NOT_RECORDED}
    base = "emr/%s" % label
    if exec_arn:
        rc, hist = tools.aws_read("stepfunctions", "get-execution-history",
                                  ["--execution-arn", exec_arn, "--max-items", "1000"],
                                  raw_rel="%s/execution-history.json" % base)
        out["executionHistory"] = summarize_execution_history(hist) if hist else NOT_RECORDED
        if not cluster_id and hist:
            cluster_id = out["executionHistory"].get("clusterIdFromHistory")
            out["clusterId"] = cluster_id or NOT_RECORDED
    if not cluster_id:
        out["note"] = "no cluster ID: the execution did not create a cluster, or it is not recorded"
        return out
    rc, desc = tools.aws_read("emr", "describe-cluster", ["--cluster-id", cluster_id],
                              raw_rel="%s/describe-cluster.json" % base)
    rc_f, fleets = tools.aws_read("emr", "list-instance-fleets", ["--cluster-id", cluster_id],
                                  raw_rel="%s/list-instance-fleets.json" % base)
    rc_g, groups = tools.aws_read("emr", "list-instance-groups", ["--cluster-id", cluster_id],
                                  raw_rel="%s/list-instance-groups.json" % base)
    rc, insts = tools.aws_read("emr", "list-instances", ["--cluster-id", cluster_id],
                               raw_rel="%s/list-instances.json" % base)
    out["capacity"] = S.emr_capacity_timeline(insts or {}, fleets if rc_f == 0 else None) if insts else NOT_RECORDED
    rc, steps = tools.aws_read("emr", "list-steps", ["--cluster-id", cluster_id], raw_rel="%s/list-steps.json" % base)
    out["steps"] = []
    bucket, prefix = _parse_s3_uri(log_uri)
    for st in (steps or {}).get("Steps", []) or []:
        sid = st.get("Id")
        entry = {"stepId": sid, "name": st.get("Name"), "state": (st.get("Status") or {}).get("State"),
                 "timeline": (st.get("Status") or {}).get("Timeline", NOT_RECORDED)}
        texts = {}
        for stream in ("stdout", "stderr"):
            rel = "%s/steps/%s/%s.gz" % (base, sid, stream)
            if not bucket:
                texts[stream] = None
                continue
            rc = tools.s3_get_object(bucket, "%s%s/steps/%s/%s.gz" % (prefix, cluster_id, sid, stream), rel)
            if rc != 0:
                texts[stream] = None
                continue
            with open(tools.store.path(rel), "rb") as f:
                raw = f.read()
            try:
                text = gzip.decompress(raw).decode("utf-8", "replace")
            except (OSError, EOFError):
                text = raw.decode("utf-8", "replace")
            tools.store.write_text("%s/steps/%s/%s.decompressed.txt" % (base, sid, stream), text)
            texts[stream] = text
        entry["checks"] = S.scan_step_logs(texts["stdout"], texts["stderr"])
        out["steps"].append(entry)
    created = ((((desc or {}).get("Cluster") or {}).get("Status") or {}).get("Timeline") or {})
    start = window.get("start") if window else None
    end = window.get("end") if window else None
    if start and end:
        queries = [{"Id": "m%d" % i, "MetricStat": {"Metric": {"Namespace": "AWS/ElasticMapReduce",
                                                               "MetricName": m,
                                                               "Dimensions": [{"Name": "JobFlowId", "Value": cluster_id}]},
                                                    "Period": 60, "Stat": "Maximum"}, "Label": m}
                   for i, m in enumerate(EMR_METRICS)]
        tools.aws_read("cloudwatch", "get-metric-data",
                       ["--metric-data-queries", json.dumps(queries), "--start-time", _shift(start, -5),
                        "--end-time", _shift(end, 10), "--scan-by", "TimestampAscending"],
                       raw_rel="%s/cloudwatch-emr-metrics.json" % base)
        out["metrics"] = "%s/cloudwatch-emr-metrics.json" % base
    out["clusterTimeline"] = created if created else NOT_RECORDED
    return out


# An EMR cluster ID: "j-" and upper-case letters and digits (13 characters in older IDs, 20 in
# A3-r4's j-01212931T7C0TDBQ0NXW), not preceded by a letter, digit, "_" or "-" (so the "j-" of
# "proj-x" is not one) and taken whole (experiment-pipeline-collect/2 cut it to 16 characters).
CLUSTER_ID_RE = re.compile(r"(?<![A-Za-z0-9_-])j-[0-9A-Z]{8,}(?![0-9A-Za-z])")


def summarize_execution_history(hist):
    """Task states of the pipeline state machine: which CreateCluster* state ran, whether it
    succeeded (RunJobFlow accepted the request), failures with their error codes, and the cluster
    ID (the first whole CLUSTER_ID_RE match in an event detail that names ClusterId)."""
    states, failures, cluster = [], [], None
    for ev in (hist or {}).get("events", []) or []:
        t = ev.get("type", "")
        if t.endswith("StateEntered"):
            states.append((ev.get("stateEnteredEventDetails") or {}).get("name"))
        if "Failed" in t or "TimedOut" in t:
            d = {k: v for k, v in ev.items() if k.endswith("EventDetails")}
            failures.append({"type": t, "details": d})
        for k, v in ev.items():
            if k.endswith("EventDetails") and isinstance(v, dict):
                txt = json.dumps(v)
                m = CLUSTER_ID_RE.search(txt) if cluster is None and "ClusterId" in txt else None
                if m:
                    cluster = m.group(0)
    create = [s for s in states if s and s.startswith("CreateCluster")]
    return {"statesEntered": states, "createClusterStates": create,
            "createClusterAccepted": bool(create) and not any("CreateCluster" in json.dumps(f) for f in failures),
            "failures": failures, "clusterIdFromHistory": cluster}


def collect_logs(tools, family, window, rel):
    if not window or "start" not in window:
        return []
    rc, doc = tools.aws_read("logs", "filter-log-events",
                             ["--log-group-name", LOG_GROUPS[family], "--start-time", str(_ms(window["start"]) - 60000),
                              "--end-time", str(_ms(window.get("end") or iso()) + 300000),
                              "--filter-pattern", '"batch_run"'], raw_rel=rel)
    return (doc or {}).get("events", []) if rc == 0 else []


def collect(run, args):
    """Read-only collection for ONE stage (rule experiment-pipeline-collect/3): only the evidence of
    what this stage ran. The stage summaries are combined into one experiment report by
    combine_stages.py."""
    tools, ids, tf, store, stage = run.tools, run.ids, run.tf, run.store, args.stage
    if not tf:
        return {"note": "Terraform outputs were not read; nothing to collect"}
    b = tf.get("bucket_names", {})
    res = {"collectorVersion": "experiment-pipeline-collect/3", "stage": stage, "collectedAt": iso()}
    log_uri = tf.get("emr_log_uri")
    if stage == "hadoop":
        res["hadoopCluster"] = collect_cluster(tools, "hadoop", ids.get("hadoopClusterId"),
                                               ids.get("hadoopExecutionArn"), log_uri, run.windows.get("hadoop"))
        try:
            with open(store.path("stages/hadoop/report/_run-manifest.json"), "r", encoding="utf-8") as f:
                res["hadoop"] = S.hadoop_summary(json.load(f))
        except (OSError, ValueError):
            res["hadoop"] = NOT_RECORDED
        hr = ids.get("hadoopRunId")
        if hr:
            export = "curated/hadoop/%s/%s/phase4-jsonl/" % (args.snapshot, hr)
            rc, _ = tools.aws_read("s3api", "head-object", ["--bucket", b["curated"], "--key", export + "export-manifest.json"],
                                   raw_rel="hadoop/export-manifest.head.json")
            res["exportManifestPresent"] = rc == 0
            if rc == 0:
                tools.s3_get_object(b["curated"], export + "export-manifest.json", "hadoop/export-manifest.json")
            sizes = {}
            for name in ER_INPUTS:
                rc, h = tools.aws_read("s3api", "head-object", ["--bucket", b["curated"], "--key", export + name],
                                       raw_rel="hadoop/%s.head.json" % name)
                sizes[name] = int(h["ContentLength"]) if rc == 0 and h and "ContentLength" in h else NOT_RECORDED
            res["erInputBytes"] = sizes
        else:
            res["exportManifestPresent"] = NOT_RECORDED
            res["erInputBytes"] = NOT_RECORDED
    elif stage == "er":
        events = run.er_events if getattr(run, "er_events", None) is not None else \
            collect_logs(tools, "er", run.windows.get("er"), "er/batch-run-events.json")
        runs = [r for r in S.find_batch_runs(events, "entity-resolution")
                if (r.get("provenance") or {}).get("runId") == ids.get("hadoopRunId")]
        sizes = run.previous_collected.get("erInputBytes") if isinstance(run.previous_collected, dict) else None
        res["er"] = S.er_summary(runs[-1] if runs else None, sizes if isinstance(sizes, dict) else {})
    elif stage == "spark":
        res["sparkCluster"] = collect_cluster(tools, "spark", ids.get("sparkClusterId"), ids.get("sparkExecutionArn"),
                                              log_uri, run.windows.get("spark"))
        sr = ids.get("sparkRunId")
        if sr:
            base = "graph/spark/%s/%s/" % (args.snapshot, sr)
            for name in ("_load-manifest.json", "_run-manifest.json", "_spark-metrics.json"):
                tools.s3_get_object(b["graph"], base + name, "spark/%s" % name)
            try:
                with open(store.path("spark/_load-manifest.json"), "r", encoding="utf-8") as f:
                    res["spark"] = S.load_manifest_summary(json.load(f), args.loader_max_vectors)
            except (OSError, ValueError):
                res["spark"] = NOT_RECORDED
        else:
            res["spark"] = NOT_RECORDED
    elif stage == "loader":
        events = collect_logs(tools, "loader", run.windows.get("loader"), "loader/batch-run-events.json")
        runs = S.find_batch_runs(events, "loader")
        import sc_vectors
        writer = sc_vectors.writing_pass(sc_vectors.ledger_root(), ids.get("sparkRunId"), exclude_dir=store.root)
        res["loader"] = S.loader_summary(runs[-1] if runs else None, getattr(run, "effective_vector_cap", None), writer)
    store.write_json("collected-summary.json", res)
    return {"summaryFile": "collected-summary.json"}
