#!/usr/bin/env bash
# run-bounded-pipeline.sh - bounded EMR smoke run of the Hadoop PipelineDriver (Phase 4).
#
# DRY-RUN BY DEFAULT. Without --execute the script makes NO AWS call (no CLI, no SDK, no
# credential lookup); it validates arguments and environment variable NAMES locally and prints the
# exact actions it would take.
#
# With --execute (and an approval record, and explicit bounds) it:
#   1. verifies the inputs exist in S3 (read-only head/list calls);
#   2. refuses if the output prefix for this attempt is not empty (idempotency; nothing is
#      deleted or overwritten);
#   3. creates ONE EMR cluster that auto-terminates when its single step ends, with an EMR
#      auto-termination policy (IdleTimeout, server-side) and ONE command-runner step that runs
#      org.scholarchain.hadoop.PipelineDriver under `timeout` (server-side step timeout;
#      ActionOnFailure=TERMINATE_CLUSTER), on the bounded samples;
#   4. reads the server-side bounds back from EMR (read-only) and terminates the cluster it created
#      if any bound is missing or differs (fail closed);
#   5. polls the cluster, and terminates the cluster it created if the runtime bound is exceeded
#      or the script is interrupted (trap);
#   6. checks _SUCCESS and _run-manifest.json (executor must be "hadoop-job-runner") and copies the
#      manifest and counters to a local report directory.
# It never deletes S3 data, never uses --force, never reads secrets, and holds no credential.
# AWS credentials come from the caller's standard AWS environment (profile or role); they are
# never read, printed or stored by this script.
#
# Usage:
#   scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05 [options]
#   scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05 --execute \
#       --approval-record docs/agent-runs/phase-04/human-gate-emr-smoke.md \
#       --max-instances 2 --max-minutes 30 --instance-type m5.xlarge
#
# Options:
#   --env <dev|staging>        required; unknown environments are refused
#   --snapshot <id>            required; dataset snapshot id (goes into the output path)
#   --attempt <n>              attempt number (default 1); a new attempt gives a new output root
#                              (workflow engine: 1..99, the state machine's input contract)
#   --max-instances <n>        total EMR instances, 1..HARD_MAX_INSTANCES (default 2)
#   --max-minutes <n>          wall-clock bound in minutes, 2..HARD_MAX_MINUTES (default 30; client-side)
#   --step-timeout-minutes <n> step timeout in minutes, 1..(max-minutes - 1); server-side. Default
#                              max-minutes - PROVISIONING_ALLOWANCE_MINUTES (10) when max-minutes > 10,
#                              else max-minutes - 1, so the server-side worst case stays near the
#                              approved wall-clock bound
#   --instance-type <type>     one of the allowlist below (default m5.xlarge)
#   --reducers <n>             reducers per job (default 2)
#   --approval-record <path>   human-written record; required with --execute
#   --report-dir <dir>         local report directory (default build/bounded-run-report/<env>-<ts>)
#   --execute                  actually create the cluster (cost is incurred)
#   -h, --help
#
# Approval record format (human-written, git-tracked; this script never writes it). Key: value lines:
#   approval: bounded-pipeline-run
#   environment: dev                 (must equal --env)
#   max-instances: 2                 (--max-instances must not exceed it)
#   max-minutes: 30                  (--max-minutes must not exceed it)
#   instance-type: m5.xlarge         (must equal --instance-type)
#   estimated-cost-usd: 5            (the human's estimate; numeric)
#   max-cost-usd: 10                 (the human's ceiling; numeric; estimated-cost-usd must be <= it)
# The file must be a regular, non-empty, non-symlink file, tracked by git, whose canonical path is
# inside <repo>/docs/agent-runs/ and whose basename matches ^human-gate[^/]*\.md$. Tracked is
# required so the record is reviewable history, not an ad-hoc local file. The script holds no price
# table: it compares the human's two stated numbers and prints both; it does not compute cost.
#
# Runtime bounds. Server-side (hold after a SIGKILL of this script, a lost laptop or network):
#   - step timeout: the single step is `timeout --kill-after=KILL_AFTER_SECONDS <step seconds> bash -c
#     <copy jar to the master; exec hadoop jar ...>` run by command-runner.jar on the master. At
#     expiry the step process group gets TERM, then KILL after KILL_AFTER_SECONDS; the step fails and
#     ActionOnFailure=TERMINATE_CLUSTER ends the cluster (and its YARN jobs with it). The jar copy is
#     inside the timeout.
#   - idle auto-termination: --auto-termination-policy IdleTimeout=<min(IDLE_TIMEOUT_CAP_SECONDS,
#     max-minutes*60)> seconds, in addition to --auto-terminate (terminate after the last step).
#   - fail closed: --execute refuses an EMR release below MIN_RELEASE (auto-termination is
#     available from 6.14.0 in every listed Region); a CLI that does not know the option rejects
#     create-cluster before a cluster exists; after create-cluster the script reads back
#     get-auto-termination-policy, Cluster.AutoTerminate and the step's Args and terminates the
#     cluster if any of them differs from the plan.
# Client-side (kept): --max-minutes wall-clock polling loop plus an EXIT/INT/TERM trap that
# terminates the cluster this script created.
# Not covered server-side: provisioning and bootstrapping time before the step starts (EMR's own
# failure handling only), and the gap between the approved --max-minutes and the server-side
# worst case (provisioning + step timeout + KILL_AFTER_SECONDS + termination). A cluster that EMR
# marks idle mid-step (no YARN application for IdleTimeout seconds while the driver works locally)
# is terminated: that fails the run, it does not add cost. Bound tags (BoundMaxMinutes,
# BoundStepTimeoutMinutes, BoundDeadlineUtc) are set for a server-side reaper that does not exist
# yet (Phase 12, Terraform).
#
# Environment variable NAMES (values are supplied by the caller; none is read in dry-run except to
# report set/unset; values are never printed except non-secret resource names in execute mode):
#   SC_ARTIFACT_BUCKET        S3 bucket name holding jar, inputs and output (from terraform output)
#   SC_EMR_SERVICE_ROLE       EMR service role name (terraform output)
#   SC_EMR_INSTANCE_PROFILE   EMR EC2 instance profile name (terraform output)
#   SC_EMR_SUBNET_ID          subnet id for the cluster (terraform output)
#   SC_EMR_LOG_URI            s3:// log URI for EMR logs (terraform output)
#   SC_AWS_REGION             AWS Region (falls back to AWS_REGION)
#   SC_S3_PREFIX              optional key prefix (default bounded-run)
#   SC_EMR_RELEASE            optional EMR release label (default emr-7.12.0)
#   SC_EMR_SECURITY_CONFIG    optional EMR security configuration name (encryption at rest/in transit)
#   SC_HADOOP_JAR_KEY         optional jar key under the env inputs prefix (default jars/scholarchain-hadoop-assembly.jar)
#
# Engines (--engine, default direct):
#   direct    the behaviour above: this script creates and polls the cluster itself.
#   workflow  (Phase 12) the script starts ONE execution of the Terraform-defined Step Functions
#             state machine and polls it read-only. The state machine creates the cluster in the
#             private subnets, runs the Hadoop step and/or the Spark step under server-side
#             `timeout`, and terminates the cluster on success, failure and timeout without any
#             client (infra/terraform/modules/workflow). The instance type, node bound, step
#             timeouts and the execution worst case come from Terraform, not from this command
#             line: --instance-type and --max-instances must equal them, --step-timeout-minutes is
#             refused, and --max-minutes must cover the state machine's worst case. --env must be
#             course and SC_S3_PREFIX bounded-run (the state machine only reads bounded-run/ keys).
#             The approval record must also contain "engine: workflow".
#             Workflow options: --no-hadoop (Spark only), --run-spark, --spark-jar-key <key under
#             <prefix>/<env>/inputs/>, --spark-arg <value> (repeatable; [A-Za-z0-9._=:/,+-] only).
#             Workflow environment variable NAMES (terraform output values):
#               SC_PIPELINE_STATE_MACHINE_ARN   pipeline_state_machine_arn
#               SC_ARTIFACT_BUCKET              bucket_names.artifact
#               SC_EMR_INSTANCE_TYPE            emr_bounds.instance_type
#               SC_EMR_MAX_NODES                emr_bounds.max_nodes
#               SC_PIPELINE_MAX_SECONDS         emr_bounds.execution_timeout_seconds
#               SC_AWS_REGION                   region
set -euo pipefail

readonly MAIN_CLASS="org.scholarchain.hadoop.PipelineDriver"
readonly HARD_MAX_INSTANCES=3
readonly HARD_MAX_MINUTES=60
readonly DEFAULT_INSTANCES=2
readonly DEFAULT_MINUTES=30
readonly DEFAULT_TYPE="m5.xlarge"
readonly ALLOWED_TYPES=("m5.xlarge" "m5.2xlarge" "c5.xlarge" "m6g.xlarge")
readonly ALLOWED_ENVS=("dev" "staging" "course")
readonly ALLOWED_ENGINES=("direct" "workflow")
readonly WORKFLOW_MAX_ATTEMPT=99 # equals the attempt bound of the state machine's Validate state (a test ties them)
readonly WORKFLOW_MAX_SNAPSHOT_CHARS=64 # equals the snapshot bound of the Validate state (a test ties them)
readonly WORKFLOW_MAX_ARGS=64           # equals the argument-count bound of the Validate state (a test ties them)
readonly POLL_SECONDS=30
# Server-side bounds (see "Runtime bounds" above).
readonly KILL_AFTER_SECONDS=60
readonly PROVISIONING_ALLOWANCE_MINUTES=10 # assumed cluster start-up time, for the default step timeout
readonly IDLE_TIMEOUT_MIN_SECONDS=60       # EMR minimum
readonly IDLE_TIMEOUT_CAP_SECONDS=600
readonly MIN_RELEASE_MAJOR=6
readonly MIN_RELEASE_MINOR=14
readonly MIN_RELEASE="emr-${MIN_RELEASE_MAJOR}.${MIN_RELEASE_MINOR}.0"
readonly NODE_JAR="/home/hadoop/scholarchain-hadoop-assembly.jar"
readonly STEP_NAME="scholarchain-pipeline-driver"
# Constant step script; data is passed as positional parameters, never interpolated into it.
# The $ references below are expanded by bash on the EMR master, not here.
# shellcheck disable=SC2016
readonly STEP_SCRIPT='set -euo pipefail; jar_uri="$1"; node_jar="$2"; shift 2; test ! -e "$node_jar"; aws s3 cp "$jar_uri" "$node_jar" --only-show-errors; exec hadoop jar "$node_jar" "$@"'
readonly DTD_LOCAL="/home/hadoop/dblp-2023-06-28.dtd"
readonly DTD_FILE="dblp-2023-06-28.dtd"

# Input files (names under the committed bounded samples; uploaded by a human/dataset step).
readonly DBLP_FILE="dblp-2026-11-01-sample.xml"
readonly OPENALEX_WORKS_FILE="openalex-works-sample.jsonl"
readonly OPENALEX_AUTHORS_FILE="openalex-authors-sample.jsonl"
readonly CROSSREF_FILE="crossref-works-sample.jsonl"
readonly ORCID_GLOB="orcid-synthetic-9999-0000-0000-00*.xml"
readonly ORCID_PREFIX_FILTER="orcid-synthetic-9999-0000-0000-00"

die() {
  echo "ERROR: $*" >&2
  exit 1
}

usage() {
  sed -n '2,/^set -euo pipefail/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'
}

contains() {
  local needle="$1"
  shift
  local x
  for x in "$@"; do
    [[ "$x" == "$needle" ]] && return 0
  done
  return 1
}

is_pos_int() { [[ "$1" =~ ^[1-9][0-9]*$ ]]; }

# Timeouts on cloud calls (Phase 13 rule 2): every AWS CLI call of this script goes through this
# function and runs under timeout: AWS_CALL_TIMEOUT_SECONDS per call, AWS_WAIT_TIMEOUT_SECONDS for
# `aws emr wait` (the CLI waiter itself stops after 60 polls of 30 s). `timeout` runs the aws
# executable found on PATH, not this function. A timed-out call exits 124 (137 when the KILL
# AWS_KILL_AFTER_SECONDS after the TERM was needed) and fails like any failed call; the EXIT trap
# still terminates a cluster this script created. No call is retried. --foreground stays: the
# workflow engine runs with AWS_PROFILE=<deployment-role profile>, which may ask for an MFA code
# on the terminal (P13-R1-10; lib/common.sh explains the two timeout forms).
readonly AWS_CALL_TIMEOUT_SECONDS=120
readonly AWS_WAIT_TIMEOUT_SECONDS=2400
readonly AWS_KILL_AFTER_SECONDS=30
aws() {
  local t="$AWS_CALL_TIMEOUT_SECONDS"
  [[ "${2:-}" != wait ]] || t="$AWS_WAIT_TIMEOUT_SECONDS"
  timeout --foreground -k "$AWS_KILL_AFTER_SECONDS" "$t" aws "$@"
}
require_aws_cli() { # the executable, not the function above, plus timeout
  type -P aws >/dev/null 2>&1 || die "aws CLI not found"
  command -v timeout >/dev/null 2>&1 || die "timeout not found (every AWS call runs under timeout)"
}

# ---------------------------------------------------------------- arguments
ENVIRONMENT=""
SNAPSHOT=""
ATTEMPT=1
MAX_INSTANCES="$DEFAULT_INSTANCES"
MAX_MINUTES="$DEFAULT_MINUTES"
STEP_TIMEOUT_MINUTES=""
INSTANCE_TYPE="$DEFAULT_TYPE"
REDUCERS=2
APPROVAL_RECORD=""
REPORT_DIR=""
EXECUTE=0
ENGINE="direct"
RUN_HADOOP=1
RUN_SPARK=0
SPARK_JAR_KEY=""
SPARK_ARGS=()
STEP_TIMEOUT_GIVEN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --snapshot) SNAPSHOT="${2:-}"; shift 2 ;;
    --attempt) ATTEMPT="${2:-}"; shift 2 ;;
    --max-instances) MAX_INSTANCES="${2:-}"; shift 2 ;;
    --max-minutes) MAX_MINUTES="${2:-}"; shift 2 ;;
    --step-timeout-minutes) STEP_TIMEOUT_MINUTES="${2:-}"; STEP_TIMEOUT_GIVEN=1; shift 2 ;;
    --instance-type) INSTANCE_TYPE="${2:-}"; shift 2 ;;
    --reducers) REDUCERS="${2:-}"; shift 2 ;;
    --approval-record) APPROVAL_RECORD="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    --engine) ENGINE="${2:-}"; shift 2 ;;
    --no-hadoop) RUN_HADOOP=0; shift ;;
    --run-spark) RUN_SPARK=1; shift ;;
    --spark-jar-key) SPARK_JAR_KEY="${2:-}"; shift 2 ;;
    --spark-arg) SPARK_ARGS+=("${2:-}"); shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

[[ -n "$ENVIRONMENT" ]] || die "--env is required (one of: ${ALLOWED_ENVS[*]})"
contains "$ENVIRONMENT" "${ALLOWED_ENVS[@]}" || die "unknown environment '$ENVIRONMENT' (allowed: ${ALLOWED_ENVS[*]})"
[[ -n "$SNAPSHOT" ]] || die "--snapshot is required"
[[ "$SNAPSHOT" =~ ^[A-Za-z0-9._-]+$ ]] || die "--snapshot may contain only letters, digits, dot, underscore, hyphen"
is_pos_int "$ATTEMPT" || die "--attempt must be a positive integer"
is_pos_int "$MAX_INSTANCES" || die "--max-instances must be a positive integer"
is_pos_int "$MAX_MINUTES" || die "--max-minutes must be a positive integer"
is_pos_int "$REDUCERS" || die "--reducers must be a positive integer"
((MAX_INSTANCES <= HARD_MAX_INSTANCES)) || die "--max-instances $MAX_INSTANCES exceeds the hard cap $HARD_MAX_INSTANCES"
((MAX_MINUTES <= HARD_MAX_MINUTES)) || die "--max-minutes $MAX_MINUTES exceeds the hard cap $HARD_MAX_MINUTES"
((MAX_MINUTES >= 2)) || die "--max-minutes must be at least 2 (the server-side step timeout must be below it)"
if [[ -z "$STEP_TIMEOUT_MINUTES" ]]; then
  if ((MAX_MINUTES > PROVISIONING_ALLOWANCE_MINUTES)); then
    STEP_TIMEOUT_MINUTES=$((MAX_MINUTES - PROVISIONING_ALLOWANCE_MINUTES))
  else
    STEP_TIMEOUT_MINUTES=$((MAX_MINUTES - 1))
  fi
fi
is_pos_int "$STEP_TIMEOUT_MINUTES" || die "--step-timeout-minutes must be a positive integer"
((STEP_TIMEOUT_MINUTES < MAX_MINUTES)) ||
  die "--step-timeout-minutes $STEP_TIMEOUT_MINUTES must be below --max-minutes $MAX_MINUTES"
STEP_TIMEOUT_SECONDS=$((STEP_TIMEOUT_MINUTES * 60))
IDLE_TIMEOUT_SECONDS=$((MAX_MINUTES * 60))
((IDLE_TIMEOUT_SECONDS <= IDLE_TIMEOUT_CAP_SECONDS)) || IDLE_TIMEOUT_SECONDS="$IDLE_TIMEOUT_CAP_SECONDS"
((IDLE_TIMEOUT_SECONDS >= IDLE_TIMEOUT_MIN_SECONDS)) || die "idle timeout ${IDLE_TIMEOUT_SECONDS}s is below the EMR minimum ${IDLE_TIMEOUT_MIN_SECONDS}s"
contains "$INSTANCE_TYPE" "${ALLOWED_TYPES[@]}" || die "instance type '$INSTANCE_TYPE' not in allowlist: ${ALLOWED_TYPES[*]}"

# ---------------------------------------------------------------- configuration (names only)
PREFIX="${SC_S3_PREFIX:-bounded-run}"
RELEASE="${SC_EMR_RELEASE:-emr-7.12.0}"
JAR_KEY="${SC_HADOOP_JAR_KEY:-jars/scholarchain-hadoop-assembly.jar}"
REGION="${SC_AWS_REGION:-${AWS_REGION:-}}"
BUCKET="${SC_ARTIFACT_BUCKET:-}"

[[ "$PREFIX" =~ ^[A-Za-z0-9._/-]+$ && "$PREFIX" != /* && "$PREFIX" != *..* ]] || die "SC_S3_PREFIX has unsafe characters"
[[ "$JAR_KEY" =~ ^[A-Za-z0-9._/-]+$ && "$JAR_KEY" != /* && "$JAR_KEY" != *..* ]] || die "SC_HADOOP_JAR_KEY has unsafe characters"
[[ "$RELEASE" =~ ^emr-([0-9]+)\.([0-9]+)\.[0-9]+$ ]] || die "SC_EMR_RELEASE must look like emr-7.12.0"
# The server-side idle bound needs an auto-termination-capable release; refuse (in every mode) rather
# than run with a client-side bound only. 10# forces base 10 for components such as "08".
release_major=$((10#${BASH_REMATCH[1]}))
release_minor=$((10#${BASH_REMATCH[2]}))
if ((release_major < MIN_RELEASE_MAJOR || (release_major == MIN_RELEASE_MAJOR && release_minor < MIN_RELEASE_MINOR))); then
  die "SC_EMR_RELEASE ${RELEASE} is below ${MIN_RELEASE}; the server-side auto-termination bound cannot be set, refusing"
fi

if [[ -z "$REPORT_DIR" ]]; then
  REPORT_DIR="build/bounded-run-report/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"
fi

readonly REQUIRED_VARS=(SC_ARTIFACT_BUCKET SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI)

missing=()
for v in "${REQUIRED_VARS[@]}"; do
  [[ -n "${!v:-}" ]] || missing+=("$v")
done
[[ -n "$REGION" ]] || missing+=("SC_AWS_REGION")

INPUT_BASE="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/inputs"
OUTPUT_ROOT="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}"
JAR_URI="${INPUT_BASE}/${JAR_KEY}"
BOOTSTRAP_URI="${INPUT_BASE}/bootstrap/fetch-dtd.sh"
DTD_URI="${INPUT_BASE}/dtd/${DTD_FILE}"
SNAPSHOT_PREFIX_URI="${OUTPUT_ROOT}/${SNAPSHOT}/"

# Driver arguments. Source versions are fixed by the committed sample provenance files.
DRIVER_ARGS=(
  --output-root "$OUTPUT_ROOT"
  --snapshot "$SNAPSHOT"
  --dtd "$DTD_LOCAL"
  --dblp "${INPUT_BASE}/dblp/${DBLP_FILE}"
  --openalex-works "${INPUT_BASE}/openalex/${OPENALEX_WORKS_FILE}"
  --openalex-authors "${INPUT_BASE}/openalex/${OPENALEX_AUTHORS_FILE}"
  --crossref-works "${INPUT_BASE}/crossref/${CROSSREF_FILE}"
  --orcid-xml "${INPUT_BASE}/orcid/${ORCID_GLOB}"
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC
  --reducers "$REDUCERS"
  --max-team-size 100
  --max-block-size 500
  --attempt "$ATTEMPT"
)

# Step argv for command-runner.jar (server-side step timeout). Positional parameters of the
# constant STEP_SCRIPT: $0 step name, $1 jar URI, $2 node jar path, then hadoop jar's main class and
# driver arguments. Everything after STEP_SCRIPT is data, never parsed as shell on the master.
STEP_ARGS=(
  timeout "--kill-after=${KILL_AFTER_SECONDS}" "$STEP_TIMEOUT_SECONDS"
  bash -c "$STEP_SCRIPT" "$STEP_NAME" "$JAR_URI" "$NODE_JAR" "$MAIN_CLASS" "${DRIVER_ARGS[@]}"
)
AUTO_TERMINATION_POLICY="IdleTimeout=${IDLE_TIMEOUT_SECONDS}"

# ---------------------------------------------------------------- approval record
# Format (key: value lines), written by the human; this script never writes it:
#   approval: bounded-pipeline-run
#   environment: dev
#   max-instances: 2
#   max-minutes: 30
#   instance-type: m5.xlarge
#   estimated-cost-usd: 5
#   max-cost-usd: 10
# (full description in the header comment)
record_value() {
  # prints the value of "key: value" from the record (first match), empty if absent
  local key="$1"
  grep -E "^${key}:[[:space:]]*" "$APPROVAL_RECORD" | head -n 1 | sed -E "s/^${key}:[[:space:]]*//; s/[[:space:]]+\$//" || true
}

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"

check_approval_record() {
  [[ -n "$APPROVAL_RECORD" ]] || die "--approval-record is required with --execute"
  if [[ -L "$APPROVAL_RECORD" ]]; then die "approval record must not be a symlink: $APPROVAL_RECORD"; fi
  [[ -f "$APPROVAL_RECORD" && -r "$APPROVAL_RECORD" ]] || die "approval record not found or unreadable: $APPROVAL_RECORD"
  [[ -s "$APPROVAL_RECORD" ]] || die "approval record is empty: $APPROVAL_RECORD"
  local rdir rbase canon
  rdir="$(cd "$(dirname "$APPROVAL_RECORD")" && pwd -P)" || die "cannot resolve approval record directory"
  rbase="$(basename "$APPROVAL_RECORD")"
  canon="${rdir}/${rbase}"
  [[ "$canon" == "${REPO_ROOT}/docs/agent-runs/"* ]] ||
    die "approval record must be inside ${REPO_ROOT}/docs/agent-runs/ (canonical path: $canon)"
  [[ "$rbase" =~ ^human-gate[^/]*\.md$ ]] || die "approval record basename must match human-gate*.md (got: $rbase)"
  git -C "$REPO_ROOT" ls-files --error-unmatch -- "$canon" >/dev/null 2>&1 ||
    die "approval record is not tracked by git (commit the human gate record first): $canon"
  local a e mi mm it cost maxcost
  a="$(record_value approval)"
  e="$(record_value environment)"
  mi="$(record_value max-instances)"
  mm="$(record_value max-minutes)"
  it="$(record_value instance-type)"
  cost="$(record_value estimated-cost-usd)"
  maxcost="$(record_value max-cost-usd)"
  [[ "$a" == "bounded-pipeline-run" ]] || die "record lacks 'approval: bounded-pipeline-run'"
  [[ "$e" == "$ENVIRONMENT" ]] || die "record environment '$e' does not match --env '$ENVIRONMENT'"
  is_pos_int "$mi" || die "record lacks a numeric max-instances"
  is_pos_int "$mm" || die "record lacks a numeric max-minutes"
  [[ "$cost" =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "record lacks a numeric estimated-cost-usd"
  [[ "$maxcost" =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "record lacks a numeric max-cost-usd"
  awk -v c="$cost" -v m="$maxcost" 'BEGIN { exit !(c + 0 <= m + 0) }' ||
    die "estimated-cost-usd ${cost} exceeds approved ceiling max-cost-usd ${maxcost}"
  ((MAX_INSTANCES <= mi)) || die "--max-instances $MAX_INSTANCES exceeds approved $mi"
  ((MAX_MINUTES <= mm)) || die "--max-minutes $MAX_MINUTES exceeds approved $mm"
  [[ "$it" == "$INSTANCE_TYPE" ]] || die "--instance-type '$INSTANCE_TYPE' differs from approved '$it'"
  APPROVED_COST="$cost"
  APPROVED_MAX_COST="$maxcost"
}
APPROVED_COST="n/a"
APPROVED_MAX_COST="n/a"

# ---------------------------------------------------------------- workflow engine (Phase 12)
# Starts one execution of the Terraform-defined state machine; the cluster lifecycle and every
# server-side bound live in the state machine (infra/terraform/modules/workflow). Read-only polling.
build_workflow_input() { # prints the execution input JSON (the state machine input contract)
  local base="${PREFIX}/${ENVIRONMENT}/inputs"
  local hadoop_json='[]' spark_json='[]'
  if ((RUN_HADOOP == 1)); then
    hadoop_json="$(printf '%s\0' "${DRIVER_ARGS[@]}" | jq -Rs 'split("\u0000") | .[:-1]')"
  fi
  if ((RUN_SPARK == 1)) && ((${#SPARK_ARGS[@]} > 0)); then
    spark_json="$(printf '%s\0' "${SPARK_ARGS[@]}" | jq -Rs 'split("\u0000") | .[:-1]')"
  fi
  jq -n --arg snap "$SNAPSHOT" --argjson attempt "$ATTEMPT" \
    --argjson runHadoop "$([[ $RUN_HADOOP == 1 ]] && echo true || echo false)" \
    --argjson runSpark "$([[ $RUN_SPARK == 1 ]] && echo true || echo false)" \
    --arg hjar "${base}/${JAR_KEY}" --arg boot "${base}/bootstrap/fetch-dtd.sh" --arg dtd "${base}/dtd/${DTD_FILE}" \
    --arg sjar "${base}/${SPARK_JAR_KEY}" --argjson hargs "$hadoop_json" --argjson sargs "$spark_json" \
    '{snapshot:$snap, attempt:$attempt, runHadoop:$runHadoop, runSpark:$runSpark}
     + (if $runHadoop then {hadoopJarKey:$hjar, bootstrapKey:$boot, dtdKey:$dtd, hadoopArgs:$hargs} else {} end)
     + (if $runSpark then {sparkJarKey:$sjar, sparkArgs:$sargs} else {} end)'
}

workflow_main() {
  [[ "$ENVIRONMENT" == "course" ]] || die "--engine workflow needs --env course (the Terraform environment)"
  [[ "$PREFIX" == "bounded-run" ]] || die "--engine workflow needs SC_S3_PREFIX=bounded-run (the state machine reads bounded-run/ keys only)"
  ((STEP_TIMEOUT_GIVEN == 0)) || die "--step-timeout-minutes is fixed by Terraform in workflow mode (emr_bounds); remove it"
  # The state machine's Validate state accepts attempt 1..WORKFLOW_MAX_ATTEMPT only; refuse here,
  # before start-execution, instead of failing inside the execution (P12-R1-16).
  # The length test comes first so that an over-long number never reaches arithmetic (overflow).
  if ! [[ "$ATTEMPT" =~ ^[1-9][0-9]*$ && ${#ATTEMPT} -le ${#WORKFLOW_MAX_ATTEMPT} ]] || ((ATTEMPT > WORKFLOW_MAX_ATTEMPT)); then
    die "--attempt ${ATTEMPT} is outside the state machine's range 1..${WORKFLOW_MAX_ATTEMPT}"
  fi
  ((${#SNAPSHOT} <= WORKFLOW_MAX_SNAPSHOT_CHARS)) ||
    die "--snapshot is longer than the state machine's ${WORKFLOW_MAX_SNAPSHOT_CHARS} characters"
  ((${#DRIVER_ARGS[@]} <= WORKFLOW_MAX_ARGS)) || die "more than ${WORKFLOW_MAX_ARGS} Hadoop driver arguments"
  ((RUN_HADOOP == 1 || RUN_SPARK == 1)) || die "nothing to run: --no-hadoop without --run-spark"
  if ((RUN_SPARK == 1)); then
    [[ -n "$SPARK_JAR_KEY" ]] || die "--run-spark needs --spark-jar-key"
    [[ "$SPARK_JAR_KEY" =~ ^[A-Za-z0-9._/=-]+\.jar$ && "$SPARK_JAR_KEY" != /* && "$SPARK_JAR_KEY" != *..* && "$SPARK_JAR_KEY" != *//* ]] ||
      die "--spark-jar-key must be a relative .jar key without '..'"
    ((${#SPARK_ARGS[@]} <= WORKFLOW_MAX_ARGS)) || die "at most ${WORKFLOW_MAX_ARGS} --spark-arg values"
    local a
    for a in ${SPARK_ARGS[@]+"${SPARK_ARGS[@]}"}; do
      [[ "$a" =~ ^[A-Za-z0-9._=:/,+-]+$ ]] || die "--spark-arg has characters outside [A-Za-z0-9._=:/,+-]"
    done
  else
    [[ -z "$SPARK_JAR_KEY" && ${#SPARK_ARGS[@]} -eq 0 ]] || die "--spark-jar-key/--spark-arg need --run-spark"
  fi
  # Both keys are already limited to [A-Za-z0-9._/=-] without ".." (no glob characters), so the
  # unquoted split on "/" below is safe. The Validate state also refuses a "." segment.
  local seg
  # shellcheck disable=SC2086
  for seg in ${JAR_KEY//\// } ${SPARK_JAR_KEY//\// }; do
    [[ "$seg" != "." ]] || die "a jar key may not contain a '.' segment (the state machine refuses it)"
  done
  local wf_missing=() v
  for v in SC_PIPELINE_STATE_MACHINE_ARN SC_ARTIFACT_BUCKET SC_EMR_INSTANCE_TYPE SC_EMR_MAX_NODES SC_PIPELINE_MAX_SECONDS; do
    [[ -n "${!v:-}" ]] || wf_missing+=("$v")
  done
  [[ -n "$REGION" ]] || wf_missing+=("SC_AWS_REGION")
  if ((${#wf_missing[@]} == 0)); then
    [[ "$SC_EMR_INSTANCE_TYPE" == "$INSTANCE_TYPE" ]] ||
      die "--instance-type ${INSTANCE_TYPE} differs from the state machine's ${SC_EMR_INSTANCE_TYPE} (terraform output emr_bounds)"
    [[ "$SC_EMR_MAX_NODES" =~ ^[1-3]$ && "$SC_EMR_MAX_NODES" == "$MAX_INSTANCES" ]] ||
      die "--max-instances ${MAX_INSTANCES} differs from the state machine's node bound ${SC_EMR_MAX_NODES}"
    [[ "$SC_PIPELINE_MAX_SECONDS" =~ ^[1-9][0-9]*$ ]] || die "SC_PIPELINE_MAX_SECONDS must be a positive integer"
    ((SC_PIPELINE_MAX_SECONDS <= MAX_MINUTES * 60)) ||
      die "--max-minutes ${MAX_MINUTES} is below the state machine's worst case ${SC_PIPELINE_MAX_SECONDS}s"
    [[ "$SC_PIPELINE_STATE_MACHINE_ARN" =~ ^arn:aws[a-z-]*:states:[a-z0-9-]+:[0-9]{12}:stateMachine:[A-Za-z0-9_-]+$ ]] ||
      die "SC_PIPELINE_STATE_MACHINE_ARN is not a state machine ARN"
  fi

  local exec_name input_file
  exec_name="$(printf '%s' "${ENVIRONMENT}-${SNAPSHOT}-a${ATTEMPT}-$(date -u +%Y%m%dT%H%M%SZ)" | tr -c 'A-Za-z0-9_-' '-' | cut -c1-80)"
  input_file="$(mktemp)"
  build_workflow_input >"$input_file"

  echo "== run-bounded-pipeline (engine workflow): $( ((EXECUTE == 1)) && echo EXECUTE || echo 'DRY RUN (no AWS call made)') =="
  echo "environment      : ${ENVIRONMENT}"
  echo "dataset snapshot : ${SNAPSHOT}"
  echo "attempt          : ${ATTEMPT}"
  echo "steps            : hadoop=$( ((RUN_HADOOP == 1)) && echo yes || echo no) spark=$( ((RUN_SPARK == 1)) && echo yes || echo no)"
  echo "state machine    : ${SC_PIPELINE_STATE_MACHINE_ARN:-<unset: SC_PIPELINE_STATE_MACHINE_ARN>}"
  echo "execution name   : ${exec_name}"
  echo "server-side bound: state machine (Task TimeoutSeconds, step timeout, provisioning bound, Catch -> terminateCluster, IdleTimeout); worst case ${SC_PIPELINE_MAX_SECONDS:-<unset>}s"
  echo "client-side bound: read-only polling for ${MAX_MINUTES} min; the client never creates or terminates the cluster"
  echo "bounds           : nodes=${SC_EMR_MAX_NODES:-<unset>} (cli ${MAX_INSTANCES}), type=${SC_EMR_INSTANCE_TYPE:-<unset>} (cli ${INSTANCE_TYPE})"
  if ((${#wf_missing[@]} > 0)); then echo "unset now        : ${wf_missing[*]}"; else echo "unset now        : none"; fi
  echo "execution input  :"
  jq . "$input_file"
  echo "Planned actions (in order):"
  echo "  1. check the approval record (also 'engine: workflow'); read-only head-object for each input key"
  echo "  2. refuse if ${OUTPUT_ROOT}/ already has any object (no delete, no overwrite)"
  echo "  3. aws stepfunctions start-execution --name ${exec_name} (the only write)"
  echo "  4. poll describe-execution every ${POLL_SECONDS}s (read-only) until it ends or ${MAX_MINUTES} min pass"
  echo "  5. on SUCCEEDED: require one run directory with _SUCCESS and _run-manifest.json (hadoop runs), copy the manifest and a run summary to ${REPORT_DIR}/"

  if ((EXECUTE == 0)); then
    if [[ -n "$APPROVAL_RECORD" ]]; then
      check_approval_record
      [[ "$(record_value engine)" == "workflow" ]] || die "record lacks 'engine: workflow'"
      echo "approval record OK (local check): estimated-cost-usd=${APPROVED_COST} max-cost-usd=${APPROVED_MAX_COST}"
    fi
    rm -f "$input_file"
    exit 0
  fi

  ((${#wf_missing[@]} == 0)) || die "unset environment variables: ${wf_missing[*]}"
  check_approval_record
  [[ "$(record_value engine)" == "workflow" ]] || die "record lacks 'engine: workflow'"
  require_aws_cli
  mkdir -p "$REPORT_DIR"
  cp "$input_file" "${REPORT_DIR}/execution-input.json"

  echo "-- read-only input checks"
  local key
  for key in $(jq -r '[.hadoopJarKey, .bootstrapKey, .dtdKey, .sparkJarKey] | map(select(. != null)) | .[]' "$input_file"); do
    aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "$key" >/dev/null 2>&1 ||
      die "missing input in S3: s3://${BUCKET}/${key}"
  done
  local existing
  # shellcheck disable=SC2016 # JMESPath literal
  existing="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
    --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/" --max-keys 1 \
    --query 'length(Contents || `[]`)' --output text)" || die "could not list the output prefix (AWS call failed)"
  [[ "$existing" =~ ^[0-9]+$ ]] || die "unexpected listing result '${existing}'"
  ((existing == 0)) || die "output prefix ${OUTPUT_ROOT}/ is not empty; use a new --attempt"

  echo "-- starting execution ${exec_name}"
  local exec_arn status="" start=$SECONDS
  exec_arn="$(aws stepfunctions start-execution --region "$REGION" --state-machine-arn "$SC_PIPELINE_STATE_MACHINE_ARN" \
    --name "$exec_name" --input "file://${input_file}" --query executionArn --output text)" || die "start-execution failed"
  echo "execution: ${exec_arn}"
  while ((SECONDS - start <= MAX_MINUTES * 60)); do
    status="$(aws stepfunctions describe-execution --region "$REGION" --execution-arn "$exec_arn" --query status --output text)" ||
      die "describe-execution failed; the state machine still bounds and terminates the cluster: ${exec_arn}"
    echo "  $(date -u +%H:%M:%S)Z status=${status} elapsed=$((SECONDS - start))s"
    [[ "$status" == "RUNNING" ]] || break
    sleep "$POLL_SECONDS"
  done
  aws stepfunctions describe-execution --region "$REGION" --execution-arn "$exec_arn" \
    --query '{status:status, startDate:startDate, stopDate:stopDate, error:error, cause:cause, output:output}' \
    --output json >"${REPORT_DIR}/execution.json" || true
  [[ "$status" == "SUCCEEDED" ]] ||
    die "execution ended ${status:-unknown} (or polling bound reached); evidence ${REPORT_DIR}/execution.json; cluster logs under SC_EMR_LOG_URI; the state machine terminates the cluster on every failure path"

  local run_uri="" run_id=""
  if ((RUN_HADOOP == 1)); then
    echo "-- verifying Hadoop outputs"
    local run_prefixes runs
    run_prefixes="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
      --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/${SNAPSHOT}/" --delimiter / \
      --query 'CommonPrefixes[].Prefix' --output text)"
    read -r -a runs <<<"$run_prefixes"
    ((${#runs[@]} == 1)) || die "expected exactly one run directory under ${SNAPSHOT_PREFIX_URI}, found ${#runs[@]}"
    run_uri="s3://${BUCKET}/${runs[0]}"
    run_id="$(basename "${runs[0]}")"
    aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "${runs[0]}_SUCCESS" >/dev/null || die "_SUCCESS missing under ${run_uri}"
    aws s3 cp --region "$REGION" "${run_uri}_run-manifest.json" "${REPORT_DIR}/_run-manifest.json" --only-show-errors ||
      die "_run-manifest.json missing under ${run_uri}"
    [[ "$(jq -r '.executor // ""' "${REPORT_DIR}/_run-manifest.json")" == "hadoop-job-runner" ]] || die "manifest executor is not hadoop-job-runner"
    [[ "$(jq -r '.datasetSnapshot // ""' "${REPORT_DIR}/_run-manifest.json")" == "$SNAPSHOT" ]] || die "manifest datasetSnapshot differs"
    echo "hadoop run: ${run_id} (${run_uri})"
  fi
  # README Phase 13 work order item 6: dataset snapshot, run IDs (execution ARN, Hadoop run ID),
  # configuration (Region, state machine, bounds, steps, the execution input file) and output
  # locations (output root, Hadoop run URI), plus the commit the run was started from.
  jq -n --arg env "$ENVIRONMENT" --arg snap "$SNAPSHOT" --arg exec "$exec_arn" --arg record "$APPROVAL_RECORD" \
    --arg cost "$APPROVED_COST" --argjson attempt "$ATTEMPT" --slurpfile out "${REPORT_DIR}/execution.json" \
    --arg region "$REGION" --arg sm "$SC_PIPELINE_STATE_MACHINE_ARN" --arg git "$(git -C "$REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)" \
    --arg type "$INSTANCE_TYPE" --argjson nodes "$MAX_INSTANCES" --argjson minutes "$MAX_MINUTES" \
    --argjson maxSeconds "$SC_PIPELINE_MAX_SECONDS" --argjson hadoop "$( ((RUN_HADOOP == 1)) && echo true || echo false)" \
    --argjson spark "$( ((RUN_SPARK == 1)) && echo true || echo false)" --arg sparkJar "$SPARK_JAR_KEY" --arg jar "$JAR_KEY" \
    --arg outRoot "$OUTPUT_ROOT" --arg runId "$run_id" --arg runUri "$run_uri" \
    '{engine:"workflow", environment:$env, datasetSnapshot:$snap, attempt:$attempt, executionArn:$exec,
      approvalRecord:$record, approvedEstimatedCostUsd:$cost, execution:$out[0],
      gitSha:$git, region:$region, stateMachineArn:$sm,
      configuration:{instanceType:$type, maxNodes:$nodes, maxMinutes:$minutes, executionTimeoutSeconds:$maxSeconds,
        runHadoop:$hadoop, runSpark:$spark, hadoopJarKey:(if $hadoop then $jar else null end),
        sparkJarKey:(if $spark then $sparkJar else null end), executionInput:"execution-input.json"},
      runIds:{executionArn:$exec, hadoopRunId:(if $runId == "" then null else $runId end)},
      outputs:{outputRoot:$outRoot, hadoopRunUri:(if $runUri == "" then null else $runUri end),
        hadoopManifest:(if $runUri == "" then null else "_run-manifest.json" end)}}' >"${REPORT_DIR}/run-summary.json"
  rm -f "$input_file"
  echo "OK: execution ${exec_arn} SUCCEEDED; report ${REPORT_DIR}; the state machine terminated its cluster"
  exit 0
}

contains "$ENGINE" "${ALLOWED_ENGINES[@]}" || die "unknown engine '$ENGINE' (allowed: ${ALLOWED_ENGINES[*]})"
if [[ "$ENGINE" == "workflow" ]]; then
  workflow_main
fi
if ((RUN_HADOOP == 0 || RUN_SPARK == 1)) || [[ -n "$SPARK_JAR_KEY" ]] || ((${#SPARK_ARGS[@]} > 0)); then
  die "--no-hadoop, --run-spark, --spark-jar-key and --spark-arg need --engine workflow"
fi

# ---------------------------------------------------------------- dry-run
print_plan() {
  local mode="$1"
  echo "== run-bounded-pipeline: ${mode} =="
  echo "environment      : ${ENVIRONMENT}"
  echo "dataset snapshot : ${SNAPSHOT}"
  echo "attempt          : ${ATTEMPT}"
  echo "bounds           : instances<=${MAX_INSTANCES} (hard cap ${HARD_MAX_INSTANCES}), minutes<=${MAX_MINUTES} (hard cap ${HARD_MAX_MINUTES}), type=${INSTANCE_TYPE}"
  echo "server-side bound: step timeout ${STEP_TIMEOUT_MINUTES} min (${STEP_TIMEOUT_SECONDS}s, kill after +${KILL_AFTER_SECONDS}s; ActionOnFailure=TERMINATE_CLUSTER)"
  echo "server-side bound: --auto-termination-policy ${AUTO_TERMINATION_POLICY} (idle seconds) and --auto-terminate"
  echo "server-side bound: worst case after a lost client = provisioning + ${STEP_TIMEOUT_SECONDS}s + ${KILL_AFTER_SECONDS}s + termination (provisioning not bounded by this script)"
  echo "client-side bound: wall clock ${MAX_MINUTES} min from create-cluster (polling loop and EXIT/INT/TERM trap)"
  if ((MAX_MINUTES - STEP_TIMEOUT_MINUTES < PROVISIONING_ALLOWANCE_MINUTES)); then
    echo "NOTE             : less than ${PROVISIONING_ALLOWANCE_MINUTES} min between step timeout and wall-clock bound; provisioning may use it up, so the client-side bound may fire first"
  fi
  echo "emr release      : ${RELEASE} (minimum ${MIN_RELEASE} for the server-side idle bound)"
  echo "region           : ${REGION:-<unset: SC_AWS_REGION>}"
  echo "jar              : ${JAR_URI}"
  echo "main class       : ${MAIN_CLASS}"
  echo "output root      : ${OUTPUT_ROOT} (driver appends /${SNAPSHOT}/<runId>/)"
  echo "report dir       : ${REPORT_DIR}"
  echo "approval record  : ${APPROVAL_RECORD:-<none>}"
  echo "env var names    : required ${REQUIRED_VARS[*]} SC_AWS_REGION (or AWS_REGION)"
  if ((${#missing[@]} > 0)); then
    echo "unset now        : ${missing[*]}"
  else
    echo "unset now        : none"
  fi
  echo "driver arguments : ${DRIVER_ARGS[*]}"
  echo "step (command-runner.jar) args: ${STEP_ARGS[*]}"
  echo
  echo "Planned actions (in order):"
  echo "  1. check approval record covers env/instances/minutes/type (local file read only)"
  echo "  2. read-only S3 checks: head-object for jar, bootstrap script, DTD and each input file; list orcid inputs"
  echo "  3. refuse if ${OUTPUT_ROOT}/ already has any object (no delete, no overwrite)"
  echo "  4. aws emr create-cluster: 1 master + $((MAX_INSTANCES - 1)) core of ${INSTANCE_TYPE}, --auto-terminate,"
  echo "     --auto-termination-policy ${AUTO_TERMINATION_POLICY},"
  echo "     tags BoundMaxMinutes=${MAX_MINUTES} BoundStepTimeoutMinutes=${STEP_TIMEOUT_MINUTES} BoundDeadlineUtc=<create time + ${MAX_MINUTES} min>,"
  echo "     bootstrap action fetch-dtd.sh (${DTD_URI} -> ${DTD_LOCAL} on every node),"
  echo "     ONE command-runner.jar step (ActionOnFailure=TERMINATE_CLUSTER): timeout --kill-after=${KILL_AFTER_SECONDS} ${STEP_TIMEOUT_SECONDS}"
  echo "     around [copy ${JAR_URI} -> ${NODE_JAR}; hadoop jar ${NODE_JAR} ${MAIN_CLASS} <driver arguments>]"
  echo "  5. read-only: get-auto-termination-policy must return IdleTimeout=${IDLE_TIMEOUT_SECONDS}, Cluster.AutoTerminate must be"
  echo "     true, and the step Args must start with timeout --kill-after=${KILL_AFTER_SECONDS} ${STEP_TIMEOUT_SECONDS}; otherwise terminate the created cluster and stop"
  echo "  6. poll every ${POLL_SECONDS}s; at ${MAX_MINUTES} min or on interrupt: aws emr terminate-clusters (the created cluster only)"
  echo "  7. read-only: find the single run directory under ${SNAPSHOT_PREFIX_URI}; require _SUCCESS and _run-manifest.json"
  echo "  8. require executor == hadoop-job-runner and datasetSnapshot == ${SNAPSHOT}"
  echo "  9. copy manifest, counters and a run summary to ${REPORT_DIR}/"
  echo " 10. verify the cluster is TERMINATED; print cleanup status"
  echo "Not done by this script: building the jar (sbt hadoop/assembly), uploading jar/samples/DTD/bootstrap script,"
  echo "creating roles/bucket/log bucket (Terraform), any S3 deletion."
}

if ((EXECUTE == 0)); then
  if [[ -n "$APPROVAL_RECORD" ]]; then
    check_approval_record
    echo "approval record OK (local check): estimated-cost-usd=${APPROVED_COST} max-cost-usd=${APPROVED_MAX_COST}"
  fi
  print_plan "DRY RUN (no AWS call made; pass --execute with --approval-record to run)"
  exit 0
fi

# ---------------------------------------------------------------- execute
if ((${#missing[@]} > 0)); then
  die "unset environment variables: ${missing[*]}"
fi
check_approval_record
require_aws_cli
command -v jq >/dev/null 2>&1 || die "jq not found"
print_plan "EXECUTE (cost bound approved: estimated-cost-usd=${APPROVED_COST} <= max-cost-usd=${APPROVED_MAX_COST})"

mkdir -p "$REPORT_DIR"
WORK_DIR="$(mktemp -d)"
CLUSTER_ID=""
CLUSTER_DONE=0

cleanup() {
  local rc=$?
  if [[ -n "$CLUSTER_ID" && "$CLUSTER_DONE" -eq 0 ]]; then
    echo "cleanup: terminating cluster ${CLUSTER_ID} created by this script" >&2
    aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null 2>&1 ||
      echo "WARNING: could not terminate ${CLUSTER_ID}; terminate it manually" >&2
  fi
  rm -rf "$WORK_DIR"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

s3_exists() { # read-only
  local uri="$1" rest bucket key
  rest="${uri#s3://}"
  bucket="${rest%%/*}"
  key="${rest#*/}"
  aws s3api head-object --region "$REGION" --bucket "$bucket" --key "$key" >/dev/null 2>&1
}

echo "-- read-only input checks"
for uri in "$JAR_URI" "$BOOTSTRAP_URI" "$DTD_URI" \
  "${INPUT_BASE}/dblp/${DBLP_FILE}" \
  "${INPUT_BASE}/openalex/${OPENALEX_WORKS_FILE}" \
  "${INPUT_BASE}/openalex/${OPENALEX_AUTHORS_FILE}" \
  "${INPUT_BASE}/crossref/${CROSSREF_FILE}"; do
  s3_exists "$uri" || die "missing input in S3: $uri"
done
# Fail closed: a failed AWS call (AccessDenied, throttling, network) aborts; it is never read as "empty".
# The backticks below are JMESPath literals, not shell command substitution.
# shellcheck disable=SC2016
orcid_count="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/inputs/orcid/${ORCID_PREFIX_FILTER}" \
  --query 'length(Contents || `[]`)' --output text 2>"${WORK_DIR}/orcid-list.err")" ||
  die "could not list ORCID inputs (AWS call failed; aborting before create-cluster): $(head -c 300 "${WORK_DIR}/orcid-list.err")"
[[ "$orcid_count" =~ ^[1-9][0-9]*$ ]] || die "no ORCID synthetic inputs under ${INPUT_BASE}/orcid/"

# Successful listing with count 0 means empty. A failed listing aborts before create-cluster.
# shellcheck disable=SC2016
existing="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/" --max-keys 1 \
  --query 'length(Contents || `[]`)' --output text 2>"${WORK_DIR}/existing-list.err")" ||
  die "could not list output prefix ${OUTPUT_ROOT}/ (AWS call failed; aborting before create-cluster): $(head -c 300 "${WORK_DIR}/existing-list.err")"
[[ "$existing" =~ ^[0-9]+$ ]] || die "unexpected listing result '${existing}' for ${OUTPUT_ROOT}/; aborting before create-cluster"
if ((existing > 0)); then
  die "output prefix ${OUTPUT_ROOT}/ is not empty; use a new --attempt (nothing is deleted or overwritten)"
fi

jar_info="$(aws s3api head-object --region "$REGION" --bucket "$BUCKET" --key "${PREFIX}/${ENVIRONMENT}/inputs/${JAR_KEY}" \
  --query '{size:ContentLength,etag:ETag,modified:LastModified}' --output json)"

# Step definition as JSON (avoids comma escaping in shorthand). command-runner.jar runs STEP_ARGS on
# the master; `timeout` there is the server-side step bound. The argv goes to jq NUL-separated on
# stdin, not through `jq --args`: jq parses later words that start with "--" (for example
# --kill-after=60 or --output-root) as its own options and fails.
printf '%s\0' "${STEP_ARGS[@]}" | jq -Rs --arg name "$STEP_NAME" \
  'split("\u0000") | .[:-1] | [{Type:"CUSTOM_JAR",Name:$name,ActionOnFailure:"TERMINATE_CLUSTER",Jar:"command-runner.jar",Args:.}]' \
  >"${WORK_DIR}/steps.json"

utc_after_minutes() { # prints now + $1 minutes as ISO-8601 UTC (GNU date, then BSD date)
  local epoch=$(($(date -u +%s) + $1 * 60))
  date -u -d "@${epoch}" +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -r "$epoch" +%Y-%m-%dT%H:%M:%SZ
}

# Read the server-side bounds back from EMR (read-only calls) and fail closed. Any failed call or
# mismatch dies; the EXIT trap then terminates the cluster this script created (CLUSTER_DONE=0).
verify_server_side_bounds() {
  local idle auto args_head want
  idle="$(aws emr get-auto-termination-policy --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'AutoTerminationPolicy.IdleTimeout' --output text)" ||
    die "could not read the auto-termination policy of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  [[ "$idle" == "$IDLE_TIMEOUT_SECONDS" ]] ||
    die "auto-termination policy of ${CLUSTER_ID} is IdleTimeout='${idle}', expected ${IDLE_TIMEOUT_SECONDS}; terminating"
  auto="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'Cluster.AutoTerminate' --output text)" ||
    die "could not read Cluster.AutoTerminate of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  [[ "$auto" == "True" || "$auto" == "true" ]] ||
    die "Cluster.AutoTerminate of ${CLUSTER_ID} is '${auto}', expected true; terminating"
  args_head="$(aws emr list-steps --region "$REGION" --cluster-id "$CLUSTER_ID" \
    --query 'Steps[].[Config.Jar, Config.Args[0], Config.Args[1], Config.Args[2]]' --output text)" ||
    die "could not read the step configuration of ${CLUSTER_ID}; terminating (server-side bound unverified)"
  want="$(printf '%s\t%s\t%s\t%s' command-runner.jar timeout "--kill-after=${KILL_AFTER_SECONDS}" "$STEP_TIMEOUT_SECONDS")"
  [[ "$args_head" == "$want" ]] ||
    die "step of ${CLUSTER_ID} does not carry the server-side timeout (got '${args_head}'); terminating"
  echo "server-side bounds verified: IdleTimeout=${idle}s, AutoTerminate=${auto}, step timeout ${STEP_TIMEOUT_SECONDS}s (+${KILL_AFTER_SECONDS}s kill)"
}

if ((MAX_INSTANCES > 1)); then
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE} InstanceGroupType=CORE,InstanceCount=$((MAX_INSTANCES - 1)),InstanceType=${INSTANCE_TYPE}"
else
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE}"
fi

sec_args=()
if [[ -n "${SC_EMR_SECURITY_CONFIG:-}" ]]; then
  sec_args=(--security-configuration "$SC_EMR_SECURITY_CONFIG")
fi

DEADLINE_UTC="$(utc_after_minutes "$MAX_MINUTES")"
[[ "$DEADLINE_UTC" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]] ||
  die "could not compute the bound deadline tag; aborting before create-cluster"

echo "-- creating cluster (auto-terminates when the step ends; ${AUTO_TERMINATION_POLICY}; step timeout ${STEP_TIMEOUT_SECONDS}s)"
# If the installed CLI does not know --auto-termination-policy it rejects the call before any
# cluster exists, and set -e stops here (fail closed).
# IG is intentionally word-split into one argument per instance group.
# shellcheck disable=SC2086
CLUSTER_ID="$(aws emr create-cluster --region "$REGION" \
  --name "scholarchain-bounded-${ENVIRONMENT}-${SNAPSHOT}-a${ATTEMPT}" \
  --release-label "$RELEASE" \
  --applications Name=Hadoop \
  --instance-groups $IG \
  --service-role "$SC_EMR_SERVICE_ROLE" \
  --ec2-attributes "InstanceProfile=${SC_EMR_INSTANCE_PROFILE},SubnetId=${SC_EMR_SUBNET_ID}" \
  --log-uri "$SC_EMR_LOG_URI" \
  --bootstrap-actions "Path=${BOOTSTRAP_URI},Name=fetch-dtd,Args=[${DTD_URI},${DTD_LOCAL}]" \
  --steps "file://${WORK_DIR}/steps.json" \
  --auto-terminate \
  --auto-termination-policy "$AUTO_TERMINATION_POLICY" \
  --no-termination-protected \
  --tags "Project=ScholarChain" "Environment=${ENVIRONMENT}" "Purpose=bounded-smoke-run" "Snapshot=${SNAPSHOT}" \
  "BoundMaxMinutes=${MAX_MINUTES}" "BoundStepTimeoutMinutes=${STEP_TIMEOUT_MINUTES}" "BoundDeadlineUtc=${DEADLINE_UTC}" \
  ${sec_args[@]+"${sec_args[@]}"} \
  --query 'ClusterId' --output text)"
[[ "$CLUSTER_ID" =~ ^j-[A-Z0-9]+$ ]] || die "unexpected cluster id from create-cluster"
echo "cluster: ${CLUSTER_ID}"
verify_server_side_bounds

echo "-- polling (bound ${MAX_MINUTES} min)"
START=$SECONDS
STATE=""
while true; do
  STATE="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
  echo "  $(date -u +%H:%M:%S)Z state=${STATE} elapsed=$((SECONDS - START))s"
  case "$STATE" in
    TERMINATED | TERMINATED_WITH_ERRORS)
      CLUSTER_DONE=1
      break
      ;;
  esac
  if ((SECONDS - START > MAX_MINUTES * 60)); then
    echo "runtime bound of ${MAX_MINUTES} min exceeded; terminating ${CLUSTER_ID}" >&2
    aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null
    BOUND_EXCEEDED=1
    break
  fi
  sleep "$POLL_SECONDS"
done
BOUND_EXCEEDED="${BOUND_EXCEEDED:-0}"

if ((BOUND_EXCEEDED == 1)); then
  # wait (bounded) for termination so cleanup status is truthful
  if aws emr wait cluster-terminated --region "$REGION" --cluster-id "$CLUSTER_ID"; then
    CLUSTER_DONE=1
    die "runtime bound exceeded; cluster termination confirmed; no output is trusted"
  else
    # Leave CLUSTER_DONE unset so the EXIT trap retries termination. A failed waiter does not
    # establish the cluster's state (it may still be running or the status call may have failed).
    die "runtime bound exceeded; termination of ${CLUSTER_ID} is unconfirmed; cleanup will retry; verify termination manually; no output is trusted"
  fi
fi

STEP_STATE="$(aws emr list-steps --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Steps[0].Status.State' --output text)"
echo "step state: ${STEP_STATE}; cluster state: ${STATE}"
[[ "$STEP_STATE" == "COMPLETED" ]] ||
  die "step did not complete (state ${STEP_STATE}; exit 124 or 137 in the step log means the ${STEP_TIMEOUT_SECONDS}s server-side timeout fired); see EMR logs at ${SC_EMR_LOG_URI}"

echo "-- verifying outputs"
run_prefixes="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$BUCKET" \
  --prefix "${PREFIX}/${ENVIRONMENT}/out/attempt-${ATTEMPT}/${SNAPSHOT}/" --delimiter / \
  --query 'CommonPrefixes[].Prefix' --output text)"
read -r -a runs <<<"$run_prefixes"
((${#runs[@]} == 1)) || die "expected exactly one run directory under ${SNAPSHOT_PREFIX_URI}, found ${#runs[@]}"
RUN_KEY_PREFIX="${runs[0]}"
RUN_ID="$(basename "$RUN_KEY_PREFIX")"
RUN_URI="s3://${BUCKET}/${RUN_KEY_PREFIX}"
s3_exists "${RUN_URI}_SUCCESS" || die "_SUCCESS missing under ${RUN_URI}"
s3_exists "${RUN_URI}_run-manifest.json" || die "_run-manifest.json missing under ${RUN_URI}"

aws s3 cp --region "$REGION" "${RUN_URI}_run-manifest.json" "${REPORT_DIR}/_run-manifest.json" --only-show-errors
EXECUTOR="$(jq -r '.executor // ""' "${REPORT_DIR}/_run-manifest.json")"
MSNAP="$(jq -r '.datasetSnapshot // ""' "${REPORT_DIR}/_run-manifest.json")"
[[ "$EXECUTOR" == "hadoop-job-runner" ]] || die "manifest executor is '${EXECUTOR}', expected hadoop-job-runner"
[[ "$MSNAP" == "$SNAPSHOT" ]] || die "manifest datasetSnapshot '${MSNAP}' != '${SNAPSHOT}'"
jq '{runId, executor, datasetSnapshot, codeVersion, skippedJobs, jobs: [.jobGraph[]? | {job, counters}], observed}' \
  "${REPORT_DIR}/_run-manifest.json" >"${REPORT_DIR}/counters.json"

jq -n --arg env "$ENVIRONMENT" --arg snap "$SNAPSHOT" --arg run "$RUN_ID" --arg cluster "$CLUSTER_ID" \
  --arg out "$RUN_URI" --arg region "$REGION" --arg type "$INSTANCE_TYPE" --arg release "$RELEASE" \
  --arg record "$APPROVAL_RECORD" --arg cost "$APPROVED_COST" --arg final "$STATE" \
  --argjson inst "$MAX_INSTANCES" --argjson minutes "$MAX_MINUTES" --argjson jar "$jar_info" \
  --argjson elapsed "$((SECONDS - START))" \
  --argjson stepTimeout "$STEP_TIMEOUT_SECONDS" --argjson killAfter "$KILL_AFTER_SECONDS" \
  --argjson idle "$IDLE_TIMEOUT_SECONDS" --arg deadline "$DEADLINE_UTC" \
  --arg git "$(git -C "$REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)" \
  '{engine:"direct", gitSha:$git, environment:$env, datasetSnapshot:$snap, runId:$run, clusterId:$cluster, outputUri:$out, region:$region,
    instanceType:$type, maxInstances:$inst, maxMinutes:$minutes, emrRelease:$release, jarObject:$jar,
    serverSideBounds:{stepTimeoutSeconds:$stepTimeout, killAfterSeconds:$killAfter,
      autoTerminationIdleTimeoutSeconds:$idle, autoTerminate:true, boundDeadlineUtc:$deadline},
    approvalRecord:$record, approvedEstimatedCostUsd:$cost, finalClusterState:$final,
    elapsedSeconds:$elapsed, executorChecked:"hadoop-job-runner"}' >"${REPORT_DIR}/run-summary.json"

FINAL="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
[[ "$FINAL" == "TERMINATED" || "$FINAL" == "TERMINATED_WITH_ERRORS" ]] || die "cluster ${CLUSTER_ID} state is ${FINAL}, expected terminated"
echo "OK: run ${RUN_ID}; output ${RUN_URI}; report ${REPORT_DIR}; cluster ${CLUSTER_ID} ${FINAL}"
