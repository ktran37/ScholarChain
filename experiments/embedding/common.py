"""Shared sampling and read-only collection for Experiments C and F (owner: experiment-engineer;
rule experiment-embedding-collect/2; 2: P15-WO-33, the worker's real batch_run line and the
scaling window).

Sampling (every --poll-seconds, local UTC timestamps): SQS get-queue-attributes of the job queue
and the DLQ (visible, in flight, delayed) and ECS describe-services of the embedding worker
(desired, running, pending). After the run: CloudWatch get-metric-data over the whole window at
60 s (SQS visible, not visible, oldest age, sent, received, deleted; DLQ visible; ECS
LiveTaskCount, CPU and memory of the worker service), describe-scaling-activities of the worker's
scalable target, describe-alarm-history of the three scaling alarms and the DLQ alarm, the ECS
event log group, and the worker's own log lines (its batch_run summaries and model_call
records). All read-only; each answer stored create-only.

The worker writes the generic `batch_run` summary line of family `embedding` (modules/services
BatchMain.scala:477-503, schema batch-run-summary-v1; EmbeddingWorkerReport.toJson has no
caller), so the worker-run filter is the term filter WORKER_RUN_FILTER `"batch_run"`
(experiment-embedding-collect/1 filtered on the term "embedding_worker_run", which the deployed
worker never writes: C-r2 collected 0 runs, P15-WO-31). It is the term filter the ER and loader
collectors already use (collect_pipeline.collect_logs; proven live, A2-r4 er/batch-run-events.json),
chosen over an unverified JSON filter pattern; worker_runs keeps only lines whose `event` is
batch_run and whose `family` is embedding.
Scaling activities are counted only within the collection window [start - 5 min, end + 5 min]
(describe-scaling-activities has no time filter), with `from` seeded by the baseline desired
count.
"""

import datetime
import json

from sc_experiment import NOT_RECORDED, iso
import sc_summarize as S

ALARMS = ("scholarchain-course-embedding-start", "scholarchain-course-embedding-backlog",
          "scholarchain-course-embedding-queue-empty", "scholarchain-course-embedding-dlq-not-empty")
WORKER_LOG_GROUP = "/scholarchain-course/embedding-worker"
# the proven term filter of the ER and loader collectors; the family is checked by the parser
WORKER_RUN_FILTER = '"batch_run"'


def queue_name(url):
    return url.rstrip("/").split("/")[-1]


class Watcher:
    def __init__(self, tools, store, tf, journal_rel="samples.jsonl"):
        self.tools = tools
        self.tf = tf
        self.samples = []
        self.journal = store.journal(journal_rel)

    def sample(self, note=None):
        t = self.tools
        q, d = self.tf["embedding_queue_url"], self.tf["embedding_dlq_url"]
        names = ["ApproximateNumberOfMessages", "ApproximateNumberOfMessagesNotVisible",
                 "ApproximateNumberOfMessagesDelayed"]
        at = iso()
        rc1, qa = t.aws_read("sqs", "get-queue-attributes", ["--queue-url", q, "--attribute-names"] + names)
        rc2, da = t.aws_read("sqs", "get-queue-attributes", ["--queue-url", d, "--attribute-names"] + names)
        rc3, sv = t.aws_read("ecs", "describe-services", ["--cluster", self.tf["ecs_cluster_name"], "--services",
                                                           self.tf["embedding_worker_service_name"]])

        def attr(doc, k):
            v = ((doc or {}).get("Attributes") or {}).get(k)
            return int(v) if v is not None and str(v).isdigit() else NOT_RECORDED

        svc = ((sv or {}).get("services") or [{}])[0] if sv else {}
        s = {"at": at, "visible": attr(qa, names[0]), "inFlight": attr(qa, names[1]), "delayed": attr(qa, names[2]),
             "dlqVisible": attr(da, names[0]), "dlqInFlight": attr(da, names[1]),
             "desired": svc.get("desiredCount", NOT_RECORDED), "running": svc.get("runningCount", NOT_RECORDED),
             "pending": svc.get("pendingCount", NOT_RECORDED),
             "readErrors": [n for n, rc in (("queue", rc1), ("dlq", rc2), ("service", rc3)) if rc != 0]}
        if note:
            s["note"] = note
        self.samples.append(s)
        self.journal.append(s)
        return s

    def close(self):
        self.journal.close()


def _ms(ts):
    t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=datetime.timezone.utc)
    return int(t.timestamp() * 1000)


def _shift(ts, minutes):
    t = datetime.datetime.strptime(ts[:19], "%Y-%m-%dT%H:%M:%S") + datetime.timedelta(minutes=minutes)
    return t.strftime("%Y-%m-%dT%H:%M:%SZ")


def collect_after(tools, tf, start, end, prefix="aws", baseline_desired=NOT_RECORDED):
    """Read-only collection over [start - 5 min, end + 5 min]; returns summaries. baseline_desired is
    the worker's desired count in the run's baseline sample (seeds the scaling events' `from`)."""
    out = {}
    s0, s1 = _shift(start, -5), _shift(end, 5)
    qn, dn = queue_name(tf["embedding_queue_url"]), queue_name(tf["embedding_dlq_url"])
    cluster, svc = tf["ecs_cluster_name"], tf["embedding_worker_service_name"]

    def m(i, ns, name, dims, stat="Maximum"):
        return {"Id": "m%d" % i, "Label": "%s %s" % (name, dims[0]["Value"]),
                "MetricStat": {"Metric": {"Namespace": ns, "MetricName": name, "Dimensions": dims},
                               "Period": 60, "Stat": stat}}

    qd = [{"Name": "QueueName", "Value": qn}]
    dd = [{"Name": "QueueName", "Value": dn}]
    ed = [{"Name": "ClusterName", "Value": cluster}, {"Name": "ServiceName", "Value": svc}]
    queries = [m(0, "AWS/SQS", "ApproximateNumberOfMessagesVisible", qd),
               m(1, "AWS/SQS", "ApproximateNumberOfMessagesNotVisible", qd),
               m(2, "AWS/SQS", "ApproximateAgeOfOldestMessage", qd),
               m(3, "AWS/SQS", "NumberOfMessagesSent", qd, "Sum"),
               m(4, "AWS/SQS", "NumberOfMessagesReceived", qd, "Sum"),
               m(5, "AWS/SQS", "NumberOfMessagesDeleted", qd, "Sum"),
               m(6, "AWS/SQS", "ApproximateNumberOfMessagesVisible", dd),
               m(7, "AWS/ECS", "LiveTaskCount", ed),
               m(8, "AWS/ECS", "CPUUtilization", ed, "Average"),
               m(9, "AWS/ECS", "MemoryUtilization", ed, "Average")]
    tools.aws_read("cloudwatch", "get-metric-data", ["--metric-data-queries", json.dumps(queries), "--start-time", s0,
                                                     "--end-time", s1, "--scan-by", "TimestampAscending"],
                   raw_rel="%s/cloudwatch-metrics.json" % prefix)
    rc, acts = tools.aws_read("application-autoscaling", "describe-scaling-activities",
                              ["--service-namespace", "ecs", "--resource-id", "service/%s/%s" % (cluster, svc)],
                              raw_rel="%s/scaling-activities.json" % prefix)
    out["scaling"] = (S.scaling_events(acts or {}, baseline_desired=baseline_desired, window=(s0, s1)) if rc == 0
                      else NOT_RECORDED)
    for a in ALARMS:
        tools.aws_read("cloudwatch", "describe-alarm-history",
                       ["--alarm-name", a, "--start-date", s0, "--end-date", s1, "--history-item-type", "StateUpdate"],
                       raw_rel="%s/alarm-history-%s.json" % (prefix, a))
    tools.aws_read("logs", "filter-log-events", ["--log-group-name", tf["ecs_events_log_group_name"],
                                                 "--start-time", str(_ms(s0)), "--end-time", str(_ms(s1))],
                   raw_rel="%s/ecs-events.json" % prefix)
    rc, wl = tools.aws_read("logs", "filter-log-events", ["--log-group-name", WORKER_LOG_GROUP,
                                                          "--start-time", str(_ms(s0)), "--end-time", str(_ms(s1)),
                                                          "--filter-pattern", WORKER_RUN_FILTER],
                            raw_rel="%s/worker-run-summaries.json" % prefix)
    out["worker"] = S.worker_runs((wl or {}).get("events", []), not_before=start) if rc == 0 else NOT_RECORDED
    rc, ml = tools.aws_read("logs", "filter-log-events", ["--log-group-name", WORKER_LOG_GROUP,
                                                          "--start-time", str(_ms(s0)), "--end-time", str(_ms(s1)),
                                                          "--filter-pattern", '"model_call"'],
                            raw_rel="%s/worker-model-calls.json" % prefix)
    out["modelCallRecords"] = len((ml or {}).get("events", [])) if rc == 0 else NOT_RECORDED
    return out


def baseline_ok(sample):
    return sample.get("visible") == 0 and sample.get("inFlight") == 0 and sample.get("desired") == 0
