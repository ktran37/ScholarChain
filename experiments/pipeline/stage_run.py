#!/usr/bin/env python3
"""Experiments A and B, ONE stage per run (owner: experiment-engineer; rule experiment-pipeline/4).
Run ONLY by scripts/run-experiment.sh; one manifest per stage. The four stage runs of A (and of B)
are ONE experiment, reported together (combine_stages.py), with no code or configuration change
between stages (README Phase 15: "Do not tune the implementation during a run and report the
result as one experiment"); this command refuses a stage when that rule is broken.

Stages and the approved script each runs (each with its own human record, signed after the
previous stage finished; nothing waits for a record during a run):
  hadoop  scripts/run-bounded-pipeline.sh --engine workflow (Hadoop step)        record approval: bounded-pipeline-run
  er      scripts/run-batch-task.sh --family entity-resolution --run-id <Hadoop>  record approval: batch-task
  spark   scripts/run-bounded-pipeline.sh --engine workflow --no-hadoop --run-spark record approval: bounded-pipeline-run
  loader  scripts/run-batch-task.sh --family loader --run-id <Spark>             record approval: batch-task

Run IDs come ONLY from the previous stage's recorded output (--previous, a fixed outputDir in the
manifest): its stage-result.json, after its SHA256SUMS verifies and after the runner's
run-record.json for that output says SUCCEEDED. No run ID is typed during a run.

Same-experiment checks (refuse with exit 3 before any script runs):
  * the previous stage SUCCEEDED, its raw files match its SHA256SUMS, and its run record agrees;
  * snapshot, attempt and capacity equal the previous stage's;
  * no file outside docs/agent-runs/ changed between the commit the previous stage ran at and HEAD
    (git diff; the human's record commits touch docs/agent-runs/ only);
  * the Terraform outputs this stage reads equal the ones the previous stage read;
  * every staged input the earlier stages recorded still has its S3 SHA-256 (head-object
    --checksum-mode ENABLED). A read that fails is refused as "could not be read" and listed under
    "unreadable" in stages/<stage>/input-checksum-check.json; a checksum that differs is refused as
    "changed" and listed under "differences" (experiment-pipeline/4, P15-WO-53; before it, a failed
    read was counted as a difference, as in B4-r1);
  * spark: the run-summary.json of the Spark run records the S3 SHA-256 checksum of at least one
    staged Spark-runtime object (SPARK_RUNTIME_PREFIX, P15-WO-24/25); the loader stage re-reads
    them with the other inputs; a live EMR stage of A or B refuses while the approved script does
    not stage them (the spark stage of the same chain would refuse, and no change is allowed
    between stages);
  * er and loader: the committed batch record quotes the task-definition and command-sha256 that
    run-batch-task.sh's dry run prints for exactly this command (print them first with
    pipeline/next_record.py);
  * hadoop with --hadoop-max-candidates-per-member K > 0 (P15-WO-40; the Hadoop job's
    --max-candidates-per-member, P15-WO-38/39): the stage record quotes the line
    "hadoop-max-candidates-per-member: K" (the human's re-approval of the cap, a policy deviation),
    a live run refuses while scripts/run-bounded-pipeline.sh does not name the flag, and every run
    refuses unless the Terraform output emr_bounds.execution_timeout_seconds is 8940 (P15-WO-39's state
    machine deployed; P15-WO-40a). After the run, the Hadoop _run-manifest.json must record
    ruleVersions.blocking hadoop-blocking/2+blocking-candidate-cap/1 and config.maxCandidatesPerMember
    K, else the stage is FAILED. K = 0 (the default) passes nothing: the script's command line is
    exactly the one without the flag, and none of these checks applies.
  * hadoop (P15-WO-40b), first of all, local files only: the Hadoop output root
    bounded-run/course/out/attempt-<n>/ is keyed by the attempt only, so the stage refuses when a
    hadoop stage-result.json under target/experiments/*/raw-run-*/ whose script started (any
    experiment, any snapshot, any status) or a claim build/bounded-run-report/claims/course/*/attempt-<n>.json
    records the same attempt. The script's S3 emptiness check remains the authority.

Then the read-only collector for this stage (collect_pipeline.py), also after a failure (a failed
stage is kept and labelled). totalQueries is 0 (no API query).
Exit: 0 the stage SUCCEEDED; 3 refused, failed or timed out (see stage-result.json).
"""

import argparse
import glob
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "lib"))
sys.path.insert(0, HERE)

from sc_experiment import (Context, ExperimentError, iso, log, main_wrapper, sha256_file,  # noqa: E402
                           write_counters, NOT_RECORDED)
from sc_tools import Tools, git_record_ready, head_sha, record_root, tf_output, REPO_ROOT  # noqa: E402
import sc_summarize as S  # noqa: E402
import sc_vectors  # noqa: E402
import collect_pipeline  # noqa: E402

PIPELINE_VERSION = "experiment-pipeline/4"  # 4: an unreadable staged input is refused as unreadable, not as changed (P15-WO-53)
STAGES = ("hadoop", "er", "spark", "loader")
PREVIOUS = {"er": "hadoop", "spark": "er", "loader": "spark"}
SNAPSHOT_RE = re.compile(r"^snapshot-\d{4}-\d{2}-\d{2}$")
RUN_ID_RE = re.compile(r"^run-[0-9a-f]{32}$")
RECORD_RE = re.compile(r"^docs/agent-runs/phase-15/human-gate[^/]*\.md$")
OUT_RE = re.compile(r"^target/experiments/[a-z0-9][a-z0-9-]{0,62}/raw-run-[0-9]{2}$")
TF_NAMES = ("bucket_names", "emr_bounds", "pipeline_state_machine_arn", "emr_log_uri", "region",
            "batch_task_definition_arns", "services_task_definition_arn")  # task definitions: review finding 14
CHANGE_EXCLUDE = ":(exclude)docs/agent-runs"
# P15-WO-25: the Apache Spark 3.5.9 / Scala 2.13 runtime objects staged by the human under
# bounded-run/<env>/inputs/spark-runtime/ (P15-WO-24; the Spark step runs on them instead of EMR's own
# Spark 3.5.6 / Scala 2.12). Matched by PREFIX: the exact key names are infra-engineer's (fixed names in
# scripts/run-bounded-pipeline.sh). The stages always run with --env course and SC_S3_PREFIX bounded-run.
SPARK_RUNTIME_PREFIX = "bounded-run/course/inputs/spark-runtime/"
SPARK_RUNTIME_SCRIPT_MARK = "spark-runtime/"
# P15-WO-40: the per-member candidate cap of the Hadoop job (hadoop-engineer --max-candidates-per-member,
# P15-WO-38), passed through scripts/run-bounded-pipeline.sh (infra-engineer, P15-WO-39). 0 = off.
CANDIDATE_CAP_FLAG = "--hadoop-max-candidates-per-member"
CANDIDATE_CAP_RECORD_KEY = "hadoop-max-candidates-per-member"
# P15-WO-40a (review F3): a capped hadoop stage needs the state machine of P15-WO-39 deployed (its execution
# worst case 840 + 2,880 + 60 + 4,200 + 120 + 2 x 120 + 600 s, Terraform output emr_bounds), and its Hadoop
# run must record the cap (hadoop-engineer P15-WO-38: _run-manifest.json ruleVersions.blocking and
# config.maxCandidatesPerMember)
CANDIDATE_CAP_EXECUTION_TIMEOUT_SECONDS = 8940
CANDIDATE_CAP_BLOCKING_RULE = "hadoop-blocking/2+blocking-candidate-cap/1"
# P15-WO-40b: the Hadoop output root s3://<artifact>/bounded-run/course/out/attempt-<n>/ is keyed by the
# attempt ONLY (scripts/run-bounded-pipeline.sh OUTPUT_ROOT, :490), not by snapshot or experiment, and the
# script refuses a non-empty one. B1 attempt 1 was refused there because A1 had used attempt 1. Local
# evidence of a used root, read before anything else runs: a hadoop stage-result.json under
# target/experiments/*/raw-run-*/ whose script started (window recorded), or the script's own claim
# ledger build/bounded-run-report/claims/course/<any snapshot>/attempt-<n>.json (run-bounded-pipeline.sh:683).
HADOOP_OUTPUT_ROOT_FORM = "bounded-run/course/out/attempt-%d/"
ATTEMPT_CLAIM_KIND = "bounded-pipeline-attempt-claim"


def parse_args(argv):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--experiment", required=True, choices=["a", "b"])
    p.add_argument("--stage", required=True, choices=STAGES)
    p.add_argument("--previous", help="outputDir of the previous stage (er, spark, loader)")
    p.add_argument("--previous-id", help="experiment ID of the previous stage")
    p.add_argument("--snapshot", required=True)
    p.add_argument("--attempt", type=int, required=True)
    p.add_argument("--spark-attempt", type=int, help="the Spark run's --attempt (default --attempt); a retry of the "
                                                         "spark stage alone takes a new value (README retry procedure)")
    p.add_argument("--capacity", required=True, choices=["fixed", "managed"])
    p.add_argument("--max-instances", type=int, required=True)
    p.add_argument("--pipeline-max-minutes", type=int, default=60)
    p.add_argument("--dblp-object")
    p.add_argument("--dblp-sha256")
    p.add_argument("--dblp-bytes", type=int)
    p.add_argument("--spark-jar-key")
    p.add_argument("--app-config-key")
    p.add_argument("--spark-config-key")
    p.add_argument("--hadoop-format", default="sequencefile", choices=["sequencefile", "jsonl"])
    p.add_argument("--er-max-pairs", type=int, default=100)
    p.add_argument("--batch-max-minutes", type=int, default=30)
    p.add_argument("--loader-max-vectors", type=int, required=True,
                   help="the loader's per-pass budget (--max-vectors); at least --vector-cap")
    p.add_argument("--vector-cap", type=int,
                   help="loader stage: the run's vector total (--vector-cap, P15-WO-15/18); the effective value is "
                        "min(this, the remaining 10,000 budget), or the cap pinned by an earlier pass of the same run")
    p.add_argument(CANDIDATE_CAP_FLAG, type=int, default=None, dest="hadoop_max_candidates_per_member",
                   help="hadoop stage only: K >= 0, passed to run-bounded-pipeline.sh as %s K when K > 0 "
                        "(0 = off, the default: nothing is passed)" % CANDIDATE_CAP_FLAG)
    p.add_argument("--record", required=True, help="the approved script's human record for this stage")
    p.add_argument("--write-profile", required=True)
    p.add_argument("--read-profile", required=True)
    a = p.parse_args(argv)
    if not SNAPSHOT_RE.match(a.snapshot):
        raise ExperimentError("--snapshot must be snapshot-YYYY-MM-DD (RunOrder)", 2)
    if not 1 <= a.attempt <= 99:
        raise ExperimentError("--attempt must be 1..99", 2)
    if not RECORD_RE.match(a.record):
        raise ExperimentError("--record must be docs/agent-runs/phase-15/human-gate*.md", 2)
    if not 50 <= a.loader_max_vectors <= 10000:
        raise ExperimentError("--loader-max-vectors must be 50..10000", 2)
    if a.stage == "loader":
        if a.vector_cap is None or not 50 <= a.vector_cap <= 10000:
            raise ExperimentError("the loader stage needs --vector-cap 50..10000", 2)
        if a.loader_max_vectors < a.vector_cap:
            raise ExperimentError("--loader-max-vectors (the per-pass budget) must be at least --vector-cap", 2)
    if not 1 <= a.er_max_pairs <= 100:
        raise ExperimentError("--er-max-pairs must be 1..100", 2)
    if a.stage == "hadoop":
        if a.previous or a.previous_id:
            raise ExperimentError("the hadoop stage has no previous stage", 2)
        if not (a.dblp_object and re.match(r"^dblp-2026-11-01-[A-Za-z0-9._-]+\.xml$", a.dblp_object)
                and a.dblp_sha256 and re.match(r"^[0-9a-f]{64}$", a.dblp_sha256) and a.dblp_bytes):
            raise ExperimentError("the hadoop stage needs --dblp-object, --dblp-sha256 and --dblp-bytes", 2)
    else:
        if not (a.previous and OUT_RE.match(a.previous) and a.previous_id):
            raise ExperimentError("--previous (target/experiments/<id>/raw-run-NN) and --previous-id are required", 2)
        if not a.previous.startswith("target/experiments/%s/" % a.previous_id):
            raise ExperimentError("--previous must be the outputDir of --previous-id", 2)
    if a.stage == "spark" and not (a.spark_jar_key and a.app_config_key and a.spark_config_key):
        raise ExperimentError("the spark stage needs --spark-jar-key, --app-config-key and --spark-config-key", 2)
    if a.hadoop_max_candidates_per_member is not None:
        if a.stage != "hadoop":
            raise ExperimentError("%s belongs to the hadoop stage only" % CANDIDATE_CAP_FLAG, 2)
        if a.hadoop_max_candidates_per_member < 0:
            raise ExperimentError("%s must be an integer >= 0 (0 = off)" % CANDIDATE_CAP_FLAG, 2)
    a.candidate_cap = (a.hadoop_max_candidates_per_member or 0) if a.stage == "hadoop" else None
    return a


def record_lines(path):
    vals = {}
    with open(os.path.join(record_root(), path), "r", encoding="utf-8") as f:
        for line in f:
            m = re.match(r"^([a-z0-9-]+):\s*(.*?)\s*$", line)
            if m:
                vals.setdefault(m.group(1), []).append(m.group(2))
    return vals


def previous_root():
    """Root under which --previous and the runner's run records are found: the repository (tests
    point SC_EXPERIMENT_PREVIOUS_ROOT at a sandbox; recorded as a tool override)."""
    return os.environ.get("SC_EXPERIMENT_PREVIOUS_ROOT", REPO_ROOT)


def verify_sums(root):
    """Every file listed in root/SHA256SUMS has that sha256, and no listed file is missing."""
    p = os.path.join(root, "SHA256SUMS")
    if not os.path.isfile(p):
        raise ExperimentError("previous stage output has no SHA256SUMS: %s" % root, 3)
    listed = 0
    with open(p, "r", encoding="utf-8") as f:
        for line in f:
            h, _, rel = line.rstrip("\n").partition("  ")
            fp = os.path.join(root, rel)
            if not os.path.isfile(fp) or sha256_file(fp) != h:
                raise ExperimentError("previous stage raw file changed or missing: %s" % rel, 3)
            listed += 1
    return listed


def previous_run_record(prev_id, prev_out):
    """The runner's run-record.json for the previous stage's outputDir, status SUCCEEDED."""
    found = []
    for p in sorted(glob.glob(os.path.join(previous_root(), "target", "experiments", prev_id, "*", "run-record.json"))):
        try:
            with open(p, "r", encoding="utf-8") as f:
                rr = json.load(f)
        except (OSError, ValueError):
            continue
        if rr.get("outputDir") == prev_out:
            found.append((p, rr))
    if len(found) != 1:
        raise ExperimentError("expected exactly one run record of %s for %s, found %d" % (prev_id, prev_out, len(found)), 3)
    path, rr = found[0]
    if rr.get("status") != "SUCCEEDED":
        raise ExperimentError("the previous stage's run record says %s, not SUCCEEDED" % rr.get("status"), 3)
    return path, rr


# Retry rule (review P15-WO-15-17-18-final finding 1). Between the previous stage's commit and HEAD,
# the ONLY change allowed outside docs/agent-runs/ is an ADDED retry manifest
# experiments/<canonical id>-r<N>/manifest.json of this same experiment whose command equals the
# command of the CANONICAL stage manifest <canonical id> (unchanged; same --experiment and
# --stage) except for these flags and their values, with the same bounds and an outputDir
# target/experiments/<canonical id>-r<N>/raw-run-NN (OUT_RE, the form the vector ledger scans).
# Any modified, deleted or renamed file, any other added file, or a retry manifest that changes
# anything else (another flag, a value, the cost, wall-clock or query bounds, the Region) refuses
# the stage: the stages would not be one experiment.
RETRY_FREE_FLAGS = ("--previous", "--previous-id", "--spark-attempt", "--record")
RETRY_MANIFEST_RE = re.compile(r"^experiments/p15-[a-z0-9-]+/manifest\.json$")
RETRY_SUFFIX_RE = re.compile(r"-r[0-9]+$")


def _strip_flags(argv):
    out, skip = [], False
    for x in argv:
        if skip:
            skip = False
            continue
        if x in RETRY_FREE_FLAGS:
            skip = True
            continue
        out.append(x)
    return out


def _flag(argv, name):
    return argv[argv.index(name) + 1] if name in argv else None


def changes_since(sha):
    """[(status, path)] of the changes outside docs/agent-runs/ between sha and HEAD."""
    git = os.environ.get("SC_EXPERIMENT_GIT_BIN", "git")
    p = subprocess.run([git, "-C", REPO_ROOT, "diff", "--name-status", "--no-renames", sha, "HEAD", "--", ".",
                        CHANGE_EXCLUDE], capture_output=True, text=True)
    if p.returncode != 0:
        raise ExperimentError("git diff against the previous stage's commit %s failed" % sha, 3)
    out = []
    for line in p.stdout.splitlines():
        if line.strip():
            status, _, path = line.partition("\t")
            out.append((status.strip(), path.strip()))
    return out


def retry_rule_problems(changes, experiment, root):
    """[] when every change is an allowed retry manifest (rule above), else the reasons."""
    problems = []
    changed = {p for s, p in changes}  # a changed manifest is never an original to compare against
    originals = []
    for path in sorted(glob.glob(os.path.join(root, "experiments", "p15-*", "manifest.json"))):
        rel = os.path.relpath(path, root).replace(os.sep, "/")
        if rel not in changed:
            with open(path, "r", encoding="utf-8") as f:
                originals.append(json.load(f))
    for status, path in changes:
        if status != "A":
            problems.append("%s %s (only added retry manifests are allowed between stages)" % (status, path))
            continue
        if not RETRY_MANIFEST_RE.match(path):
            problems.append("A %s (not an experiment manifest)" % path)
            continue
        with open(os.path.join(root, path), "r", encoding="utf-8") as f:
            m = json.load(f)
        cmd = m.get("command") or []
        if _flag(cmd, "--experiment") != experiment:
            problems.append("A %s (a manifest of another experiment)" % path)
            continue
        # the retry is compared with the CANONICAL stage manifest only: its ID without the retry
        # suffix -r<N> (review P15-WO-07c finding 4: a second retry of one stage is a retry of the
        # canonical manifest, not of the first retry)
        mid = str(m.get("id", ""))
        canonical = RETRY_SUFFIX_RE.sub("", mid)
        if canonical == mid:
            problems.append("A %s (a retry manifest's ID is <stage manifest ID>-r<N>)" % path)
            continue
        same = [o for o in originals if o.get("id") == canonical and _flag(o.get("command") or [], "--experiment") == experiment
                and _flag(o.get("command") or [], "--stage") == _flag(cmd, "--stage")]
        if len(same) != 1:
            problems.append("A %s (no unchanged canonical manifest %s of stage %s)" % (path, canonical, _flag(cmd, "--stage")))
            continue
        o = same[0]
        if _strip_flags(cmd) != _strip_flags(o.get("command") or []):
            problems.append("A %s (its command differs from %s beyond %s)" % (path, o.get("id"), ", ".join(RETRY_FREE_FLAGS)))
            continue
        for k in ("region", "costBoundUsd", "wallClockBoundSeconds", "maxTotalQueries", "schemaVersion"):
            if m.get(k) != o.get(k):
                problems.append("A %s (%s differs from %s)" % (path, k, o.get("id")))
        out = str(m.get("outputDir", ""))
        # OUT_RE: target/experiments/<id>/raw-run-NN, the form the vector ledger scans (finding 1)
        if out == o.get("outputDir") or not OUT_RE.match(out) or not out.startswith("target/experiments/%s/" % mid):
            problems.append("A %s (its outputDir must be new and target/experiments/<its id>/raw-run-NN)" % path)
    return problems


def unchanged_since(sha, experiment=None, root=None):
    """True when nothing outside docs/agent-runs/ differs between sha and HEAD except allowed retry
    manifests of this experiment (RETRY rule above)."""
    unchanged_since.problems = []
    changes = changes_since(sha)
    if not changes:
        return True
    if experiment is None:
        return False
    problems = retry_rule_problems(changes, experiment, root or REPO_ROOT)
    unchanged_since.problems = problems
    return not problems


def batch_args(a, ids, vector_cap=None):
    if a.stage == "er":
        return "entity-resolution", ["--snapshot", a.snapshot, "--run-id", ids["hadoopRunId"],
                                     "--max-pairs", str(a.er_max_pairs)]
    if vector_cap is None:
        raise ExperimentError("the loader command needs its effective --vector-cap", 3)
    return "loader", ["--snapshot", a.snapshot, "--run-id", ids["sparkRunId"],
                      "--max-vectors", str(a.loader_max_vectors), "--vector-cap", str(vector_cap)]


def script_records_checksums():
    """True when the approved pipeline script writes inputs.checksumsSha256 into run-summary.json
    (P15-WO-16a). Read from the script text, before anything runs."""
    base = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR", REPO_ROOT)
    try:
        with open(os.path.join(base, "scripts", "run-bounded-pipeline.sh"), "r", encoding="utf-8") as f:
            return "checksumsSha256" in f.read()
    except OSError:
        return False


def script_records_spark_runtime():
    """True when the approved pipeline script stages the Spark-runtime objects (P15-WO-24): its text
    names the spark-runtime/ input prefix. Read from the script text, before anything runs."""
    base = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR", REPO_ROOT)
    try:
        with open(os.path.join(base, "scripts", "run-bounded-pipeline.sh"), "r", encoding="utf-8") as f:
            return SPARK_RUNTIME_SCRIPT_MARK in f.read()
    except OSError:
        return False


def script_supports_candidate_cap():
    """True when the approved pipeline script takes --hadoop-max-candidates-per-member (P15-WO-39):
    its text names the flag. Read from the script text, before anything runs."""
    base = os.environ.get("SC_EXPERIMENT_SCRIPTS_DIR", REPO_ROOT)
    try:
        with open(os.path.join(base, "scripts", "run-bounded-pipeline.sh"), "r", encoding="utf-8") as f:
            return CANDIDATE_CAP_FLAG in f.read()
    except OSError:
        return False


def candidate_cap_problems(run_manifest, k):
    """[] when a Hadoop _run-manifest.json records the cap k (P15-WO-38), else the reasons."""
    if not isinstance(run_manifest, dict):
        return ["the Hadoop run wrote no readable _run-manifest.json into the report directory"]
    out = []
    rule = (run_manifest.get("ruleVersions") or {}).get("blocking")
    if rule != CANDIDATE_CAP_BLOCKING_RULE:
        out.append("ruleVersions.blocking is %r, not %r" % (rule, CANDIDATE_CAP_BLOCKING_RULE))
    got = (run_manifest.get("config") or {}).get("maxCandidatesPerMember")
    if not (isinstance(got, int) and not isinstance(got, bool) and got == k):
        out.append("config.maxCandidatesPerMember is %r, not %d" % (got, k))
    return out


def _read_json(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def _same_int(v, n):
    return isinstance(v, int) and not isinstance(v, bool) and v == n


def hadoop_attempt_uses(root, attempt, exclude_dir=None):
    """Repository-relative paths of the local evidence that attempt's Hadoop output root
    (HADOOP_OUTPUT_ROOT_FORM) was already used; [] when none. Local files only, no AWS call. The S3
    emptiness check of scripts/run-bounded-pipeline.sh stays the authority: this only refuses earlier."""
    uses = []
    skip = os.path.realpath(exclude_dir) if exclude_dir else None
    for p in sorted(glob.glob(os.path.join(root, "target", "experiments", "*", "raw-run-*", "stage-result.json"))):
        if skip and os.path.realpath(os.path.dirname(p)) == skip:
            continue
        doc = _read_json(p)
        if (isinstance(doc, dict) and doc.get("stage") == "hadoop" and _same_int(doc.get("attempt"), attempt)
                and isinstance(doc.get("window"), dict)):
            uses.append(os.path.relpath(p, root).replace(os.sep, "/"))
    for p in sorted(glob.glob(os.path.join(root, "build", "bounded-run-report", "claims", "course", "*",
                                           "attempt-%d.json" % attempt))):
        doc = _read_json(p)
        if (isinstance(doc, dict) and doc.get("kind") == ATTEMPT_CLAIM_KIND and doc.get("runHadoop") is True
                and _same_int(doc.get("attempt"), attempt)):
            uses.append(os.path.relpath(p, root).replace(os.sep, "/"))
    return uses


def spark_runtime_subset(checksums):
    """The staged Spark-runtime entries (SPARK_RUNTIME_PREFIX) of an S3 key -> ChecksumSHA256 map."""
    if not isinstance(checksums, dict):
        return {}
    return {k: v for k, v in sorted(checksums.items()) if isinstance(k, str) and k.startswith(SPARK_RUNTIME_PREFIX)}


def _err_head(entry):
    """The first non-empty stderr line of an unreadable input-checksum read (at most 200 characters), or its
    exit code when the read printed nothing (P15-WO-53)."""
    for line in str(entry.get("stderrHead") or "").splitlines():
        if line.strip():
            return line.strip()[:200]
    return "exit %s, no stderr" % entry.get("exitCode")


class Stage:
    def __init__(self, ctx, args):
        self.ctx, self.a, self.store = ctx, args, ctx.store
        self.tools = Tools(self.store, ctx.region, read_profile=args.read_profile)
        self.events = ctx.store.journal("stage-events.jsonl")
        self.ids = {k: None for k in ("hadoopRunId", "hadoopClusterId", "hadoopExecutionArn", "erRunId",
                                      "sparkRunId", "sparkClusterId", "sparkExecutionArn")}
        self.windows, self.status, self.tf = {}, NOT_RECORDED, {}
        self.previous_collected, self.previous_info = {}, None
        self.input_checksums, self.effective_vector_cap, self.er_events, self.checksum_check = NOT_RECORDED, None, None, NOT_RECORDED
        self.last_summary = None
        self.cap_check = None  # hadoop stage with K > 0: what its _run-manifest.json records (P15-WO-40a)
        # this EMR stage's own run-summary.json inputs.checksumsSha256 as the script wrote it, recorded
        # whatever the exit code ("not recorded" when the script wrote no run-summary.json; today it
        # writes one only for a SUCCEEDED execution)
        self.stage_checksums = NOT_RECORDED

    def out(self, rel):
        return self.store.path(rel)

    def event(self, event, **kw):
        doc = {"at": iso(), "stage": self.a.stage, "event": event}
        doc.update(kw)
        self.events.append(doc)
        log("%s %s %s" % (self.a.stage, event, json.dumps(kw, sort_keys=True)))

    # -------------------------------------------------------------- same-experiment checks
    def load_previous(self):
        a = self.a
        root = os.path.join(previous_root(), a.previous)
        n = verify_sums(root)
        with open(os.path.join(root, "stage-result.json"), "r", encoding="utf-8") as f:
            prev = json.load(f)
        if prev.get("stage") != PREVIOUS[a.stage] or prev.get("status") != "SUCCEEDED":
            raise ExperimentError("the previous stage is %s with status %s; need %s SUCCEEDED" % (
                prev.get("stage"), prev.get("status"), PREVIOUS[a.stage]), 3)
        for k in ("experiment", "snapshot", "attempt", "capacity"):
            mine = {"experiment": a.experiment, "snapshot": a.snapshot, "attempt": a.attempt, "capacity": a.capacity}[k]
            if prev.get(k) != mine:
                raise ExperimentError("%s differs from the previous stage (%s vs %s)" % (k, prev.get(k), mine), 3)
        rr_path, rr = previous_run_record(a.previous_id, a.previous)
        if not unchanged_since(prev["headSha"], a.experiment, previous_root()):
            raise ExperimentError("code or configuration outside docs/agent-runs/ changed since the previous stage "
                                  "(%s): the stages would not be one experiment (%s)" % (
                                      prev["headSha"], "; ".join(getattr(unchanged_since, "problems", [])[:3])), 3)
        for k, v in prev.get("terraformOutputs", {}).items():
            if self.tf.get(k) != v:
                raise ExperimentError("Terraform output %s differs from the previous stage's" % k, 3)
        self.ids.update({k: v for k, v in prev.get("ids", {}).items() if v})
        self.input_checksums = prev.get("inputChecksums", NOT_RECORDED)
        try:
            with open(os.path.join(root, "collected-summary.json"), "r", encoding="utf-8") as f:
                self.previous_collected = json.load(f)
        except (OSError, ValueError):
            self.previous_collected = {}
        self.previous_info = {"outputDir": a.previous, "filesVerified": n,
                              "stageResultSha256": sha256_file(os.path.join(root, "stage-result.json")),
                              "runRecord": os.path.relpath(rr_path, previous_root()), "runRecordSha256": sha256_file(rr_path),
                              "previousHeadSha": prev["headSha"]}
        self.store.write_json("previous-stage.json", self.previous_info)

    # -------------------------------------------------------------- staged-input checksums (review 2b)
    def verify_inputs_unchanged(self):
        """Before a stage after the first: every staged input the earlier stages recorded still has the
        same S3 SHA-256 checksum (read-only head-object --checksum-mode ENABLED)."""
        prev = self.input_checksums
        if not isinstance(prev, dict) or not prev:
            if not self.ctx.offline_test:
                raise ExperimentError("the earlier stages recorded no input checksums (run-summary.json "
                                      "inputs.checksumsSha256, P15-WO-16a); refusing a live stage", 3)
            self.checksum_check = NOT_RECORDED
            return
        bucket = self.tf["bucket_names"]["artifact"]
        # P15-WO-53 (experiment-pipeline/4): a read that FAILED (exit code != 0, or output that is not a JSON
        # object) is "unreadable", not a difference: it says nothing about the object (B4-r1: 16 reads failed
        # on an expired session and were reported as 16 changed inputs). Both refuse; neither ever passes.
        diffs, unreadable = [], []
        for key, want in sorted(prev.items()):
            rc, h = self.tools.aws_read("s3api", "head-object", ["--bucket", bucket, "--key", key, "--checksum-mode", "ENABLED"])
            if rc != 0 or not isinstance(h, dict):
                call = getattr(self.tools, "last_call", None) or {}
                why = call.get("stderrHead") if rc != 0 else "head-object output is not a JSON object"
                unreadable.append({"key": key, "recorded": want, "exitCode": rc, "stderrHead": why})
                continue
            got = (h or {}).get("ChecksumSHA256")
            if got != want:
                diffs.append({"key": key, "recorded": want, "now": got or NOT_RECORDED})
        self.store.write_json("stages/%s/input-checksum-check.json" % self.a.stage,
                              {"compared": len(prev), "read": len(prev) - len(unreadable), "differences": diffs,
                               "unreadable": unreadable})
        problems = []
        if unreadable:
            problems.append("%d staged input(s) could not be read (first: %s; %s); refusing: an unread checksum is "
                            "not a comparison" % (len(unreadable), unreadable[0]["key"], _err_head(unreadable[0])))
        if diffs:
            problems.append("%d staged input(s) changed since the earlier stages (first: %s); the stages would "
                            "not be one experiment" % (len(diffs), diffs[0]["key"]))
        if problems:
            raise ExperimentError("; ".join(problems), 3)
        self.checksum_check = "equal (%d inputs)" % len(prev)

    def merge_checksums(self, summary):
        cur = ((summary or {}).get("inputs") or {}).get("checksumsSha256")
        if not isinstance(cur, dict) or not cur:
            if not self.ctx.offline_test:
                raise ExperimentError("run-summary.json has no inputs.checksumsSha256 (P15-WO-16a); the stage "
                                      "cannot be tied to its inputs", 3)
            return
        prev = self.input_checksums if isinstance(self.input_checksums, dict) else {}
        diffs = [k for k in cur if k in prev and prev[k] != cur[k]]
        if diffs:
            raise ExperimentError("staged input(s) %s differ from the earlier stages' checksums" % ", ".join(sorted(diffs)), 3)
        merged = dict(prev)
        merged.update(cur)
        self.input_checksums = merged

    def require_spark_runtime(self, summary):
        """The spark stage ran on the staged Spark runtime (P15-WO-24/25): its run-summary.json
        inputs.checksumsSha256 holds at least one SPARK_RUNTIME_PREFIX key. merge_checksums put
        them into inputChecksums, so the loader stage re-reads them like every other input."""
        cur = ((summary or {}).get("inputs") or {}).get("checksumsSha256")
        if self.ctx.offline_test and not (isinstance(cur, dict) and cur):
            return  # the offline "not recorded" case of merge_checksums
        if not spark_runtime_subset(cur):
            raise ExperimentError("run-summary.json inputs.checksumsSha256 records no staged Spark-runtime object "
                                  "under %s (P15-WO-24); the Spark stage cannot be tied to the runtime it ran on"
                                  % SPARK_RUNTIME_PREFIX, 3)

    # -------------------------------------------------------------- stages
    def pipeline_env(self):
        b, e = self.tf["bucket_names"], self.tf["emr_bounds"]
        return {"AWS_PROFILE": self.a.write_profile, "SC_PIPELINE_STATE_MACHINE_ARN": self.tf["pipeline_state_machine_arn"],
                "SC_ARTIFACT_BUCKET": b["artifact"], "SC_CURATED_BUCKET": b["curated"],
                "SC_EMR_INSTANCE_TYPE": str(e["instance_type"]), "SC_EMR_MAX_NODES": str(e["max_nodes"]),
                "SC_EMR_FIXED_NODES": str(e["fixed_max_nodes"]), "SC_EMR_HADOOP_CLIENT_HEAP_MB": str(e["hadoop_client_heap_mb"]),
                "SC_PIPELINE_MAX_SECONDS": str(e["execution_timeout_seconds"]), "SC_AWS_REGION": self.ctx.region,
                "SC_S3_PREFIX": "bounded-run"}

    def emr(self, spark_args=None):
        a, stage = self.a, self.a.stage
        report = self.out("stages/%s/report" % stage)
        args = ["--engine", "workflow", "--env", "course", "--snapshot", a.snapshot, "--attempt", str(a.attempt),
                "--capacity", a.capacity, "--max-instances", str(a.max_instances), "--max-minutes", str(a.pipeline_max_minutes),
                "--instance-type", str(self.tf["emr_bounds"]["instance_type"]), "--report-dir", report]
        if spark_args is None:
            args += ["--dblp-object", a.dblp_object, "--dblp-sha256", a.dblp_sha256]
            if a.candidate_cap > 0:  # K = 0: nothing added, the command line of A (P15-WO-40)
                args += [CANDIDATE_CAP_FLAG, str(a.candidate_cap)]
        else:
            args += ["--no-hadoop", "--run-spark", "--spark-jar-key", a.spark_jar_key]
            for s in spark_args:
                args += ["--spark-arg", s]
        args += ["--approval-record", a.record, "--execute"]
        self.event("start", script="scripts/run-bounded-pipeline.sh")
        self.windows[stage] = {"start": iso()}
        rc, out, err = self.tools.run_approved("scripts/run-bounded-pipeline.sh", args, self.pipeline_env(),
                                               "stages/%s/command.log" % stage,
                                               min(int(self.ctx.seconds_left(reserve=900)), a.pipeline_max_minutes * 60 + 600))
        self.windows[stage]["end"] = iso()
        m = re.search(r"^execution: (arn:\S+)$", out, re.M)
        summary = None
        if os.path.isfile(os.path.join(report, "run-summary.json")):
            with open(os.path.join(report, "run-summary.json"), "r", encoding="utf-8") as f:
                summary = json.load(f)
        self.last_summary = summary
        cs = ((summary or {}).get("inputs") or {}).get("checksumsSha256")
        self.stage_checksums = cs if isinstance(cs, dict) and cs else NOT_RECORDED
        exec_arn = (summary or {}).get("executionArn") or (m.group(1) if m else None)
        cluster = ((summary or {}).get("runIds") or {}).get("emrClusterId")
        if stage == "hadoop":
            self.ids["hadoopExecutionArn"], self.ids["hadoopClusterId"] = exec_arn, cluster
            self.ids["hadoopRunId"] = ((summary or {}).get("runIds") or {}).get("hadoopRunId")
        else:
            self.ids["sparkExecutionArn"], self.ids["sparkClusterId"] = exec_arn, cluster
        self.event("end", exitCode=rc, executionArn=exec_arn or NOT_RECORDED, clusterId=cluster or NOT_RECORDED)
        return rc

    def check_candidate_cap(self):
        """After a capped Hadoop run: its _run-manifest.json (copied into the report directory by the
        script) records the blocking rule with the cap and K; otherwise the stage is FAILED."""
        try:
            with open(self.out("stages/hadoop/report/_run-manifest.json"), "r", encoding="utf-8") as f:
                rm = json.load(f)
        except (OSError, ValueError):
            rm = None
        problems = candidate_cap_problems(rm, self.a.candidate_cap)
        ok = isinstance(rm, dict)
        self.cap_check = {"expectedBlockingRule": CANDIDATE_CAP_BLOCKING_RULE, "expectedK": self.a.candidate_cap,
                          "recordedBlockingRule": ((rm.get("ruleVersions") or {}).get("blocking", NOT_RECORDED)
                                                   if ok else NOT_RECORDED),
                          "recordedK": (rm.get("config") or {}).get("maxCandidatesPerMember", NOT_RECORDED)
                          if ok else NOT_RECORDED,
                          "problems": problems}
        if problems:
            raise ExperimentError("hadoop stage: the run does not record the candidate cap (%s)" % "; ".join(problems), 3)

    def batch(self):
        a, stage = self.a, self.a.stage
        family, args_list = batch_args(a, self.ids, self.effective_vector_cap)
        dry = ["--env", "course", "--family", family, "--args-json", json.dumps(args_list),
               "--max-minutes", str(a.batch_max_minutes)]
        env = {"AWS_PROFILE": a.write_profile}
        rc, out, err = self.tools.run_approved("scripts/run-batch-task.sh", dry, env, "stages/%s/dry-run.log" % stage, 300)
        td, cs = re.search(r"task-definition: (\S+)", out), re.search(r"command-sha256: ([0-9a-f]{64})", out)
        if rc != 0 or not td or not cs:
            raise ExperimentError("%s: the run-batch-task.sh dry run failed or printed no record lines" % stage, 3)
        lines = record_lines(a.record)
        for k, want in (("task-definition", td.group(1)), ("command-sha256", cs.group(1))):
            if lines.get(k) != [want]:
                self.status = "RECORD_MISMATCH"
                raise ExperimentError("%s: record %s does not quote the dry run's %s %s (print the lines with "
                                      "experiments/pipeline/next_record.py)" % (stage, a.record, k, want), 3)
        self.event("start", script="scripts/run-batch-task.sh", taskDefinition=td.group(1), commandSha256=cs.group(1))
        self.windows[stage] = {"start": iso()}
        rc, out, err = self.tools.run_approved("scripts/run-batch-task.sh", dry + [
            "--report-dir", self.out("stages/%s/report" % stage), "--approval-record", a.record, "--execute"], env,
            "stages/%s/command.log" % stage, min(int(self.ctx.seconds_left(reserve=600)), a.batch_max_minutes * 60 + 600))
        self.windows[stage]["end"] = iso()
        self.event("end", exitCode=rc)
        return rc

    def chain_er_run(self):
        """This chain's ER run ID from the ER task's own batch_run summary (provenance runId = this
        chain's Hadoop run), never "the only run under the snapshot" (review finding 1)."""
        self.er_events = collect_pipeline.collect_logs(self.tools, "er", self.windows.get("er"), "er/batch-run-events.json")
        er, why = S.pick_er_run(S.find_batch_runs(self.er_events, "entity-resolution"), self.ids["hadoopRunId"])
        if not er:
            raise ExperimentError("er stage: %s" % why, 3)
        key = "curated/entity-resolution/%s/%s/manifest.json" % (self.a.snapshot, er)
        rc, _ = self.tools.aws_read("s3api", "head-object", ["--bucket", self.tf["bucket_names"]["curated"], "--key", key],
                                    raw_rel="stages/er/er-manifest.head.json")
        if rc != 0:
            raise ExperimentError("er stage: the ER run %s named by its summary has no manifest.json" % er, 3)
        return er

    def chain_spark_run(self):
        """This chain's Spark run: the complete run under the snapshot whose _run-manifest.json lists
        this chain's Hadoop AND ER run IDs as inputs; refuses 0 or more than 1 (review finding 1)."""
        bucket, prefix = self.tf["bucket_names"]["graph"], "graph/spark/%s/" % self.a.snapshot
        rc, doc = self.tools.aws_read("s3api", "list-objects-v2", ["--bucket", bucket, "--prefix", prefix, "--delimiter", "/"],
                                      raw_rel="stages/spark/spark-runs.json")
        if rc != 0 or doc is None:
            raise ExperimentError("cannot list s3://%s/%s" % (bucket, prefix), 3)
        found = []
        for cp in doc.get("CommonPrefixes", []) or []:
            run = cp["Prefix"][len(prefix):].strip("/")
            if not RUN_ID_RE.match(run):
                continue
            rc2, _ = self.tools.aws_read("s3api", "head-object", ["--bucket", bucket, "--key", cp["Prefix"] + "_SUCCESS"])
            if rc2 != 0:
                continue
            rel = "stages/spark/candidates/%s/_run-manifest.json" % run
            if self.tools.s3_get_object(bucket, cp["Prefix"] + "_run-manifest.json", rel) != 0:
                continue
            try:
                with open(self.out(rel), "r", encoding="utf-8") as f:
                    rm = json.load(f)
            except (OSError, ValueError):
                continue
            if S.spark_run_matches(rm, self.ids["hadoopRunId"], self.ids["erRunId"]) and rm.get("runId") in (None, run):
                found.append(run)
        if len(found) != 1:
            raise ExperimentError("expected exactly one complete Spark run of this chain (Hadoop %s, ER %s) under "
                                  "s3://%s/%s, found %d" % (self.ids["hadoopRunId"], self.ids["erRunId"], bucket, prefix,
                                                             len(found)), 3)
        return found[0]

    def run(self):
        a = self.a
        if a.stage == "hadoop":
            used = hadoop_attempt_uses(previous_root(), a.attempt, exclude_dir=self.ctx.output_dir)
            if used:
                raise ExperimentError("hadoop stage: attempt %d's Hadoop output root %s is keyed by the attempt only and "
                                      "was already used (%s); scripts/run-bounded-pipeline.sh would refuse it as not "
                                      "empty; use a new --attempt (P15-WO-40b); nothing ran"
                                      % (a.attempt, HADOOP_OUTPUT_ROOT_FORM % a.attempt, ", ".join(used[:3])), 3)
        self.tf = {n: tf_output(n) for n in TF_NAMES}
        self.store.write_json("terraform-outputs-used.json", {"outputs": self.tf})
        if a.stage == "hadoop" and a.candidate_cap > 0:
            got = (self.tf.get("emr_bounds") or {}).get("execution_timeout_seconds")
            if got != CANDIDATE_CAP_EXECUTION_TIMEOUT_SECONDS:
                raise ExperimentError("hadoop with %s %d needs the P15-WO-39 state machine deployed: Terraform output "
                                      "emr_bounds.execution_timeout_seconds is %r, not %d; refusing before any AWS call"
                                      % (CANDIDATE_CAP_FLAG, a.candidate_cap, got,
                                         CANDIDATE_CAP_EXECUTION_TIMEOUT_SECONDS), 3)
        if a.stage != "hadoop":
            self.load_previous()
        if a.stage in ("hadoop", "spark") and not self.ctx.offline_test and not script_records_checksums():
            raise ExperimentError("scripts/run-bounded-pipeline.sh does not record inputs.checksumsSha256 yet "
                                  "(P15-WO-16a); refusing a live EMR stage", 3)
        if a.stage in ("hadoop", "spark") and not self.ctx.offline_test and not script_records_spark_runtime():
            raise ExperimentError("scripts/run-bounded-pipeline.sh does not stage the Spark runtime under %s yet "
                                  "(P15-WO-24); refusing a live EMR stage (the chain's spark stage would refuse)"
                                  % SPARK_RUNTIME_PREFIX, 3)
        if a.stage != "hadoop":
            self.verify_inputs_unchanged()
        if a.stage == "loader":
            self.effective_vector_cap, led = sc_vectors.loader_cap(sc_vectors.ledger_root(), a.vector_cap,
                                                                   spark_run=self.ids.get("sparkRunId"),
                                                                   exclude_dir=self.ctx.output_dir)
            self.store.write_json("vector-ledger.json", dict(led, effectiveVectorCap=self.effective_vector_cap,
                                                             sparkRunId=self.ids.get("sparkRunId"),
                                                             manifestVectorCap=a.vector_cap,
                                                             perPassMaxVectors=a.loader_max_vectors))
        if not git_record_ready(a.record):
            raise ExperimentError("the approval record %s is not git-tracked and unmodified" % a.record, 3)
        if a.stage == "hadoop" and a.candidate_cap > 0:
            if not self.ctx.offline_test and not script_supports_candidate_cap():
                raise ExperimentError("scripts/run-bounded-pipeline.sh does not take %s yet (P15-WO-39); refusing "
                                      "a live hadoop stage with a candidate cap" % CANDIDATE_CAP_FLAG, 3)
            if record_lines(a.record).get(CANDIDATE_CAP_RECORD_KEY) != [str(a.candidate_cap)]:
                self.status = "RECORD_MISMATCH"
                raise ExperimentError("hadoop: record %s does not quote '%s: %d' (the human's approval of the "
                                      "candidate cap; print the lines with experiments/pipeline/next_record.py)"
                                      % (a.record, CANDIDATE_CAP_RECORD_KEY, a.candidate_cap), 3)
        b = self.tf["bucket_names"]
        if a.stage == "hadoop":
            rc = self.emr()
            if rc == 0:
                if not (self.ids["hadoopRunId"] and RUN_ID_RE.match(self.ids["hadoopRunId"])):
                    raise ExperimentError("hadoop stage: run-summary.json has no Hadoop run ID", 3)
                self.merge_checksums(self.last_summary)
                if a.candidate_cap > 0:
                    self.check_candidate_cap()
        elif a.stage == "er":
            rc = self.batch()
            if rc == 0:
                self.ids["erRunId"] = self.chain_er_run()
        elif a.stage == "spark":
            art = "s3://%s/bounded-run/course" % b["artifact"]
            spark_args = ["--hadoop-run-dir", "%s/out/attempt-%d/%s/%s" % (art, a.attempt, a.snapshot, self.ids["hadoopRunId"]),
                          "--hadoop-format", a.hadoop_format,
                          "--resolution-run-dir", "s3://%s/curated/entity-resolution/%s/%s" % (b["curated"], a.snapshot,
                                                                                               self.ids["erRunId"]),
                          "--config", "%s/inputs/%s" % (art, a.app_config_key),
                          "--spark-config", "%s/inputs/%s" % (art, a.spark_config_key),
                          "--output-root", "s3://%s/graph/spark/%s" % (b["graph"], a.snapshot),
                          "--attempt", str(a.spark_attempt or a.attempt)]
            self.store.write_json("stages/spark/spark-args.json", {"sparkArgs": spark_args})
            rc = self.emr(spark_args)
            if rc == 0:
                self.merge_checksums(self.last_summary)
                self.require_spark_runtime(self.last_summary)
                self.ids["sparkRunId"] = self.chain_spark_run()
        else:
            rc = self.batch()
        self.status = "SUCCEEDED" if rc == 0 else ("TIMED_OUT" if rc == 124 else "FAILED")
        if rc != 0:
            raise ExperimentError("%s stage ended with exit %d (kept and labelled; not retried)" % (a.stage, rc), 3)


def main():
    ctx = Context()
    args = parse_args(sys.argv[1:])
    head = head_sha()
    ctx.record_start(sys.argv, {"pipelineVersion": PIPELINE_VERSION, "headSha": head, "stage": args.stage,
                                "experiment": args.experiment, "snapshot": args.snapshot,
                                "oneExperimentRule": "the four stages of this experiment are one experiment; no code or "
                                                     "configuration change between stages (checked)"})
    st = Stage(ctx, args)
    failure = None
    try:
        st.run()
    except Exception as e:  # review finding 6: any failure after (or before) the script is labelled, never SUCCEEDED
        failure = e
        if st.status in (NOT_RECORDED, "SUCCEEDED"):
            st.status = "REFUSED" if args.stage not in st.windows else "FAILED"
        log("::fail:: %s: %s" % (type(e).__name__, e))
    finally:
        try:
            collected = collect_pipeline.collect(st, args) if st.windows else {"note": "nothing ran; nothing collected"}
        except Exception as e:
            collected = {"collectorError": "%s: %s" % (type(e).__name__, e)}
        st.store.write_json("stage-result.json", {
            "schema": "experiment-stage-result-v1", "pipelineVersion": PIPELINE_VERSION, "experiment": args.experiment,
            "stage": args.stage, "status": st.status, "snapshot": args.snapshot, "attempt": args.attempt,
            "capacity": args.capacity, "ids": st.ids, "headSha": head, "terraformOutputs": st.tf,
            "previousStage": st.previous_info, "window": st.windows.get(args.stage, NOT_RECORDED),
            "failure": ("%s: %s" % (type(failure).__name__, failure)) if failure else None,
            "sparkAttempt": (args.spark_attempt or args.attempt) if args.stage == "spark" else None,
            "inputChecksums": st.input_checksums, "inputChecksumCheck": st.checksum_check,
            "stageInputChecksums": st.stage_checksums if args.stage in ("hadoop", "spark") else None,
            "sparkRuntimeChecksums": (spark_runtime_subset(st.stage_checksums) or NOT_RECORDED)
            if args.stage == "spark" else None,
            "effectiveVectorCap": st.effective_vector_cap,
            "hadoopMaxCandidatesPerMember": args.candidate_cap,
            "candidateCapCheck": st.cap_check,
            "label": "FAILED STAGE (kept, not discarded)" if failure else "SUCCEEDED", "collected": collected,
            "dataset": {"object": args.dblp_object, "sha256": args.dblp_sha256, "bytes": args.dblp_bytes}
            if args.stage == "hadoop" else "see the hadoop stage", "finishedAt": iso()})
        write_counters(st.store, 0, {"note": "no API query; ER model calls bounded by --er-max-pairs", "stage": args.stage})
        st.events.close()
        st.tools.close()
        st.store.seal()
    if failure is not None and not isinstance(failure, ExperimentError):
        return 4
    return 3 if failure else 0


if __name__ == "__main__":
    main_wrapper(main)
