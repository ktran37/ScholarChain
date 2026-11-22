#!/usr/bin/env python3
"""Offline helper between stages (owner: experiment-engineer; rule experiment-next-record/1):
prints the record lines the human needs to sign the NEXT stage of A or B. No AWS call: it reads
the previous stage's recorded output (after its SHA256SUMS verifies) and, for the er and loader
stages, runs scripts/run-batch-task.sh WITHOUT --execute (its dry run reads the Terraform outputs
from the local state and makes no AWS call). It writes nothing and never writes a record.

Usage: python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a2-er-10k/manifest.json

Prints:
  * for docs/agent-runs/phase-15/human-gate-experiment-<id>.md: approval, experiment-id, manifest,
    manifest-sha256 (of the manifest blob at HEAD), git-sha (HEAD), and the manifest's cost bound
    (max-cost-usd must be at least it);
  * for the stage's own record (the manifest's --record): for er and loader the batch-task lines
    (task-definition and command-sha256 from the dry run, max-minutes); for hadoop and spark the
    bounded-pipeline-run lines, and for a hadoop stage with --hadoop-max-candidates-per-member K > 0
    the line "hadoop-max-candidates-per-member: K" that stage_run.py requires (P15-WO-40). For the
    loader, --vector-cap is the effective run total
    of experiments/lib/sc_vectors.py (min(manifest cap, 10,000 - vectors already counted), or the cap
    pinned by an earlier pass of the same Spark run), the value stage_run.py will compute and check
    against this record; --max-vectors is the manifest's per-pass budget.
  * for a hadoop stage, first: the attempt check of stage_run.py (P15-WO-40b); it exits non-zero
    without printing any record line when a local hadoop stage result or attempt claim already used
    the attempt's Hadoop output root bounded-run/course/out/attempt-<n>/.
The human writes the remaining lines (attempt, estimated-cost-usd, max-cost-usd) and the checks.
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "lib"))
sys.path.insert(0, HERE)

from sc_tools import REPO_ROOT, head_sha  # noqa: E402
import stage_run  # noqa: E402


def flag(cmd, name):
    return cmd[cmd.index(name) + 1] if name in cmd else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--manifest", required=True)
    a = ap.parse_args()
    git = os.environ.get("SC_EXPERIMENT_GIT_BIN", "git")
    p = subprocess.run([git, "-C", REPO_ROOT, "show", "HEAD:%s" % a.manifest], capture_output=True)
    if p.returncode != 0:
        sys.exit("the manifest is not committed at HEAD: %s" % a.manifest)
    blob = p.stdout
    m = json.loads(blob.decode("utf-8"))
    cmd = m["command"]
    stage = flag(cmd, "--stage")
    attempt_note = None
    if stage == "hadoop":
        # P15-WO-40b: the same local check stage_run.py makes first; refuse before the human signs anything
        n = int(flag(cmd, "--attempt"))
        used = stage_run.hadoop_attempt_uses(stage_run.previous_root(), n)
        if used:
            sys.exit("attempt %d's Hadoop output root %s was already used (%s); stage_run.py would refuse this "
                     "stage; use a new --attempt" % (n, stage_run.HADOOP_OUTPUT_ROOT_FORM % n, ", ".join(used[:3])))
        attempt_note = ("# attempt %d: no local hadoop stage result or attempt claim uses %s (stage_run.py checks "
                        "again; the script's S3 emptiness check is the authority)" % (n, stage_run.HADOOP_OUTPUT_ROOT_FORM % n))
    print("# %s (record lines; the human writes the rest)" % m["id"])
    if attempt_note:
        print(attempt_note)
    print("## docs/agent-runs/phase-15/human-gate-experiment-%s.md" % m["id"])
    print("approval: experiment\nexperiment-id: %s\nmanifest: %s\nmanifest-sha256: %s\ngit-sha: %s\n"
          "max-cost-usd: <at least %s>" % (m["id"], a.manifest, hashlib.sha256(blob).hexdigest(), head_sha(),
                                           m["costBoundUsd"]))
    print("## %s" % flag(cmd, "--record"))
    if stage in ("hadoop", "spark"):
        print("approval: bounded-pipeline-run\nenvironment: course\nengine: workflow\ncapacity: %s\nmax-instances: %s\n"
              "max-minutes: %s\ninstance-type: <terraform output emr_bounds.instance_type>\n"
              "estimated-cost-usd: <human>\nmax-cost-usd: <human>" % (flag(cmd, "--capacity"), flag(cmd, "--max-instances"),
                                                                      flag(cmd, "--pipeline-max-minutes") or 60))
        k = flag(cmd, stage_run.CANDIDATE_CAP_FLAG)
        if stage == "hadoop" and k and int(k) > 0:
            # P15-WO-40: the human's approval of the candidate cap (a policy deviation); stage_run.py
            # refuses the hadoop stage unless the record quotes exactly this line
            print("%s: %s" % (stage_run.CANDIDATE_CAP_RECORD_KEY, k))
            print("# %s %s is passed to scripts/run-bounded-pipeline.sh (a stated policy deviation; see the "
                  "manifest's candidateCapDeviation)" % (stage_run.CANDIDATE_CAP_FLAG, k))
        return 0
    prev_root = os.path.join(stage_run.previous_root(), flag(cmd, "--previous"))
    stage_run.verify_sums(prev_root)
    with open(os.path.join(prev_root, "stage-result.json"), "r", encoding="utf-8") as f:
        prev = json.load(f)
    if prev.get("status") != "SUCCEEDED":
        sys.exit("the previous stage did not succeed (%s)" % prev.get("status"))
    ns = argparse.Namespace(stage=stage, snapshot=flag(cmd, "--snapshot"), er_max_pairs=int(flag(cmd, "--er-max-pairs") or 100),
                            loader_max_vectors=int(flag(cmd, "--loader-max-vectors")),
                            vector_cap=int(flag(cmd, "--vector-cap")) if flag(cmd, "--vector-cap") else None)
    eff = None
    if stage == "loader":
        import sc_vectors
        eff, led = sc_vectors.loader_cap(sc_vectors.ledger_root(), ns.vector_cap, spark_run=prev["ids"].get("sparkRunId"))
        print("# vector ledger: %d of %d already counted; this loader's --vector-cap: %d (manifest cap %d%s); "
              "--max-vectors %d (per pass)" % (led["used"], led["projectCap"], eff, ns.vector_cap,
                                               ", pinned by an earlier pass" if led.get("pinnedCap") else "",
                                               ns.loader_max_vectors))
    family, args = stage_run.batch_args(ns, prev["ids"], eff)
    minutes = flag(cmd, "--batch-max-minutes") or "30"
    base = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR", REPO_ROOT)
    dry = [os.path.join(base, "scripts/run-batch-task.sh"), "--env", "course", "--family", family,
           "--args-json", json.dumps(args), "--max-minutes", minutes]
    assert "--execute" not in dry
    r = subprocess.run(dry, capture_output=True, text=True, timeout=300, cwd=REPO_ROOT)
    td = re.search(r"task-definition: (\S+)", r.stdout)
    cs = re.search(r"command-sha256: ([0-9a-f]{64})", r.stdout)
    if r.returncode != 0 or not td or not cs:
        sys.exit("the run-batch-task.sh dry run failed or printed no record lines")
    print("approval: batch-task\nenvironment: course\ntask-definition: %s\ncommand-sha256: %s\nattempt: <1..99>\n"
          "max-minutes: %s\nestimated-cost-usd: <human>\nmax-cost-usd: <human>" % (td.group(1), cs.group(1), minutes))
    print("# command bound by command-sha256: [%s] + %s (+ the --max-seconds the script appends)" % (family, json.dumps(args)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
