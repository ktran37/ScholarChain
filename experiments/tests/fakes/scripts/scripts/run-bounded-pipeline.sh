#!/usr/bin/env python3
"""Fake scripts/run-bounded-pipeline.sh (workflow engine) for the offline tests. Writes the files the
real script writes into --report-dir: run-summary.json (and _run-manifest.json for a Hadoop run,
copied from SC_FAKE_RUN_MANIFEST). SC_FAKE_PIPELINE_FAIL=hadoop|spark makes that stage exit 1."""
import json
import os
import shutil
import sys

a = sys.argv[1:]


def v(name):
    return a[a.index(name) + 1] if name in a else None


with open(os.environ["SC_FAKE_SCRIPT_LOG"], "a") as f:
    f.write(json.dumps({"script": "run-bounded-pipeline.sh", "argv": a, "profile": os.environ.get("AWS_PROFILE"),
                        "env": {k: os.environ.get(k) for k in ("SC_CURATED_BUCKET", "SC_EMR_FIXED_NODES",
                                                               "SC_PIPELINE_STATE_MACHINE_ARN")}}) + "\n")
spark = "--no-hadoop" in a
stage = "spark" if spark else "hadoop"
assert "--execute" in a and v("--approval-record")
report = v("--report-dir")
os.makedirs(report, exist_ok=True)
print("execution: arn:aws:states:us-east-1:111122223333:execution:fake:%s" % stage)
if os.environ.get("SC_FAKE_PIPELINE_FAIL") == stage:
    sys.stderr.write("ERROR: execution ended FAILED\n")
    sys.exit(1)
cluster = "j-FAKE%sCLUSTER" % stage.upper()
run_id = None
if not spark:
    shutil.copyfile(os.environ["SC_FAKE_RUN_MANIFEST"], os.path.join(report, "_run-manifest.json"))
    run_id = "run-" + "a" * 32
summary = {"engine": "workflow", "executionArn": "arn:aws:states:us-east-1:111122223333:execution:fake:%s" % stage,
           "runIds": {"hadoopRunId": run_id, "emrClusterId": cluster}}
# inputs.checksumsSha256 (P15-WO-16a): S3 key -> base64 ChecksumSHA256, from SC_FAKE_CHECKSUMS_<STAGE> (JSON)
cs = os.environ.get("SC_FAKE_CHECKSUMS_%s" % stage.upper())
if cs:
    summary["inputs"] = {"checksumsSha256": json.loads(cs)}
with open(os.path.join(report, "run-summary.json"), "w") as f:
    if os.environ.get("SC_FAKE_BAD_SUMMARY") == stage:
        f.write("{not json")
    else:
        json.dump(summary, f)
print("OK")
