import json, os, datetime as dt
runs = {
 "p15-a1-hadoop-10k-r5_raw-run-01": "target/experiments/p15-a1-hadoop-10k-r5/raw-run-01/emr/hadoop",
 "p15-a3-spark-10k-r5_raw-run-01": "target/experiments/p15-a3-spark-10k-r5/raw-run-01/emr/spark",
 "p15-b1-hadoop-50k_raw-run-03": "target/experiments/p15-b1-hadoop-50k/raw-run-03/emr/hadoop",
 "p15-b1-hadoop-50k_raw-run-04": "target/experiments/p15-b1-hadoop-50k/raw-run-04/emr/hadoop",
 "p15-b3-spark-50k_raw-run-01": "target/experiments/p15-b3-spark-50k/raw-run-01/emr/spark",
}
base = "target/post-run/emr-ec2-cpu"
for name, d in runs.items():
    inst = json.load(open(d + "/list-instances.json"))["Instances"]
    starts = [dt.datetime.fromisoformat(i["Status"]["Timeline"]["CreationDateTime"]) for i in inst]
    ends = [dt.datetime.fromisoformat(i["Status"]["Timeline"]["EndDateTime"]) for i in inst]
    q = []
    for k, i in enumerate(inst):
        for s in ("Average", "Maximum"):
            q.append({"Id": f"m{k}{s[0].lower()}", "Label": f"{i['Ec2InstanceId']} {s}",
                      "MetricStat": {"Metric": {"Namespace": "AWS/EC2", "MetricName": "CPUUtilization",
                                                "Dimensions": [{"Name": "InstanceId", "Value": i["Ec2InstanceId"]}]},
                                     "Period": 60, "Stat": s}})
    req = {"MetricDataQueries": q,
           "StartTime": (min(starts) - dt.timedelta(minutes=5)).astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "EndTime": (max(ends) + dt.timedelta(minutes=5)).astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "ScanBy": "TimestampAscending"}
    os.makedirs(f"{base}/{name}", exist_ok=True)
    json.dump(req, open(f"{base}/{name}/request.json", "w"), indent=1)
    print(name, req["StartTime"], req["EndTime"], len(q), "queries")
