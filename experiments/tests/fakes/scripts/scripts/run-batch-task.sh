#!/usr/bin/env python3
"""Fake scripts/run-batch-task.sh for the offline tests. Dry run: prints the record lines the real
dry run prints (task-definition, command-sha256 of the compact command JSON with --max-seconds
appended as the real script does). --execute: requires --approval-record, writes batch-task.json."""
import hashlib
import json
import os
import sys

a = sys.argv[1:]


def v(name):
    return a[a.index(name) + 1] if name in a else None


with open(os.environ["SC_FAKE_SCRIPT_LOG"], "a") as f:
    f.write(json.dumps({"script": "run-batch-task.sh", "argv": a, "profile": os.environ.get("AWS_PROFILE")}) + "\n")
family = v("--family")
args = json.loads(v("--args-json"))
if "--max-seconds" not in args:
    args += ["--max-seconds", str(int(v("--max-minutes")) * 60 - 120)]
cmd = json.dumps([family] + args, separators=(",", ":"))
sha = hashlib.sha256(cmd.encode()).hexdigest()
td = "scholarchain-course-%s:4" % family
if "--execute" not in a:
    print("  record lines     : task-definition: %s" % td)
    print("                     command-sha256: %s" % sha)
    sys.exit(0)
assert v("--approval-record")
report = v("--report-dir")
os.makedirs(report, exist_ok=True)
with open(os.path.join(report, "batch-task.json"), "w") as f:
    json.dump({"family": family, "taskDefinition": td, "commandSha256": sha, "status": "SUCCEEDED"}, f)
if os.environ.get("SC_FAKE_BATCH_FAIL") == family:
    sys.exit(1)
print("OK")
