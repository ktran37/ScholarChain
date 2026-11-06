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
#   3. creates ONE EMR cluster that auto-terminates when its single step ends, with ONE custom-jar
#      step running org.scholarchain.hadoop.PipelineDriver on the bounded samples;
#   4. polls the cluster, and terminates the cluster it created if the runtime bound is exceeded
#      or the script is interrupted (trap);
#   5. checks _SUCCESS and _run-manifest.json (executor must be "hadoop-job-runner") and copies the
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
#   --max-instances <n>        total EMR instances, 1..HARD_MAX_INSTANCES (default 2)
#   --max-minutes <n>          runtime bound in minutes, 1..HARD_MAX_MINUTES (default 30)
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
# Runtime bound limits: the bound is enforced CLIENT-SIDE (a polling loop plus an EXIT/INT/TERM trap
# that terminates the cluster this script created). A SIGKILL (kill -9) of the script, a lost
# laptop or network, or a crashed shell skips the trap and leaves the cluster running until its
# single step ends (auto-terminate) or someone terminates it. No server-side step timeout or idle
# auto-termination is configured here. FOLLOW-UP: add an EMR auto-termination policy / step timeout
# once the installed AWS CLI release is confirmed to support it (a local help-page check was
# blocked by the guard hook during authoring, so it was not verified and no parameter was added).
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
set -euo pipefail

readonly MAIN_CLASS="org.scholarchain.hadoop.PipelineDriver"
readonly HARD_MAX_INSTANCES=3
readonly HARD_MAX_MINUTES=60
readonly DEFAULT_INSTANCES=2
readonly DEFAULT_MINUTES=30
readonly DEFAULT_TYPE="m5.xlarge"
readonly ALLOWED_TYPES=("m5.xlarge" "m5.2xlarge" "c5.xlarge")
readonly ALLOWED_ENVS=("dev" "staging")
readonly POLL_SECONDS=30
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

# ---------------------------------------------------------------- arguments
ENVIRONMENT=""
SNAPSHOT=""
ATTEMPT=1
MAX_INSTANCES="$DEFAULT_INSTANCES"
MAX_MINUTES="$DEFAULT_MINUTES"
INSTANCE_TYPE="$DEFAULT_TYPE"
REDUCERS=2
APPROVAL_RECORD=""
REPORT_DIR=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --snapshot) SNAPSHOT="${2:-}"; shift 2 ;;
    --attempt) ATTEMPT="${2:-}"; shift 2 ;;
    --max-instances) MAX_INSTANCES="${2:-}"; shift 2 ;;
    --max-minutes) MAX_MINUTES="${2:-}"; shift 2 ;;
    --instance-type) INSTANCE_TYPE="${2:-}"; shift 2 ;;
    --reducers) REDUCERS="${2:-}"; shift 2 ;;
    --approval-record) APPROVAL_RECORD="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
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
contains "$INSTANCE_TYPE" "${ALLOWED_TYPES[@]}" || die "instance type '$INSTANCE_TYPE' not in allowlist: ${ALLOWED_TYPES[*]}"

# ---------------------------------------------------------------- configuration (names only)
PREFIX="${SC_S3_PREFIX:-bounded-run}"
RELEASE="${SC_EMR_RELEASE:-emr-7.12.0}"
JAR_KEY="${SC_HADOOP_JAR_KEY:-jars/scholarchain-hadoop-assembly.jar}"
REGION="${SC_AWS_REGION:-${AWS_REGION:-}}"
BUCKET="${SC_ARTIFACT_BUCKET:-}"

[[ "$PREFIX" =~ ^[A-Za-z0-9._/-]+$ && "$PREFIX" != /* && "$PREFIX" != *..* ]] || die "SC_S3_PREFIX has unsafe characters"
[[ "$JAR_KEY" =~ ^[A-Za-z0-9._/-]+$ && "$JAR_KEY" != /* && "$JAR_KEY" != *..* ]] || die "SC_HADOOP_JAR_KEY has unsafe characters"
[[ "$RELEASE" =~ ^emr-[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "SC_EMR_RELEASE must look like emr-7.12.0"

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

# ---------------------------------------------------------------- dry-run
print_plan() {
  local mode="$1"
  echo "== run-bounded-pipeline: ${mode} =="
  echo "environment      : ${ENVIRONMENT}"
  echo "dataset snapshot : ${SNAPSHOT}"
  echo "attempt          : ${ATTEMPT}"
  echo "bounds           : instances<=${MAX_INSTANCES} (hard cap ${HARD_MAX_INSTANCES}), minutes<=${MAX_MINUTES} (hard cap ${HARD_MAX_MINUTES}), type=${INSTANCE_TYPE}"
  echo "emr release      : ${RELEASE}"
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
  echo
  echo "Planned actions (in order):"
  echo "  1. check approval record covers env/instances/minutes/type (local file read only)"
  echo "  2. read-only S3 checks: head-object for jar, bootstrap script, DTD and each input file; list orcid inputs"
  echo "  3. refuse if ${OUTPUT_ROOT}/ already has any object (no delete, no overwrite)"
  echo "  4. aws emr create-cluster: 1 master + $((MAX_INSTANCES - 1)) core of ${INSTANCE_TYPE}, --auto-terminate,"
  echo "     bootstrap action fetch-dtd.sh (${DTD_URI} -> ${DTD_LOCAL} on every node),"
  echo "     ONE step (ActionOnFailure=TERMINATE_CLUSTER) running ${MAIN_CLASS}"
  echo "  5. poll every ${POLL_SECONDS}s; at ${MAX_MINUTES} min or on interrupt: aws emr terminate-clusters (the created cluster only)"
  echo "  6. read-only: find the single run directory under ${SNAPSHOT_PREFIX_URI}; require _SUCCESS and _run-manifest.json"
  echo "  7. require executor == hadoop-job-runner and datasetSnapshot == ${SNAPSHOT}"
  echo "  8. copy manifest, counters and a run summary to ${REPORT_DIR}/"
  echo "  9. verify the cluster is TERMINATED; print cleanup status"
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
command -v aws >/dev/null 2>&1 || die "aws CLI not found"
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

# Step definition as JSON (avoids comma escaping in shorthand).
jq -n --arg jar "$JAR_URI" --arg main "$MAIN_CLASS" --args \
  '[{Type:"CUSTOM_JAR",Name:"scholarchain-pipeline-driver",ActionOnFailure:"TERMINATE_CLUSTER",Jar:$jar,MainClass:$main,Args:$ARGS.positional}]' \
  "${DRIVER_ARGS[@]}" >"${WORK_DIR}/steps.json"

if ((MAX_INSTANCES > 1)); then
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE} InstanceGroupType=CORE,InstanceCount=$((MAX_INSTANCES - 1)),InstanceType=${INSTANCE_TYPE}"
else
  IG="InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE}"
fi

sec_args=()
if [[ -n "${SC_EMR_SECURITY_CONFIG:-}" ]]; then
  sec_args=(--security-configuration "$SC_EMR_SECURITY_CONFIG")
fi

echo "-- creating cluster (auto-terminates when the step ends)"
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
  --no-termination-protected \
  --tags "Project=ScholarChain" "Environment=${ENVIRONMENT}" "Purpose=bounded-smoke-run" "Snapshot=${SNAPSHOT}" \
  "${sec_args[@]}" \
  --query 'ClusterId' --output text)"
[[ "$CLUSTER_ID" =~ ^j-[A-Z0-9]+$ ]] || die "unexpected cluster id from create-cluster"
echo "cluster: ${CLUSTER_ID}"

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
[[ "$STEP_STATE" == "COMPLETED" ]] || die "step did not complete (state ${STEP_STATE}); see EMR logs at ${SC_EMR_LOG_URI}"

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
  '{environment:$env, datasetSnapshot:$snap, runId:$run, clusterId:$cluster, outputUri:$out, region:$region,
    instanceType:$type, maxInstances:$inst, maxMinutes:$minutes, emrRelease:$release, jarObject:$jar,
    approvalRecord:$record, approvedEstimatedCostUsd:$cost, finalClusterState:$final,
    elapsedSeconds:$elapsed, executorChecked:"hadoop-job-runner"}' >"${REPORT_DIR}/run-summary.json"

FINAL="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
[[ "$FINAL" == "TERMINATED" || "$FINAL" == "TERMINATED_WITH_ERRORS" ]] || die "cluster ${CLUSTER_ID} state is ${FINAL}, expected terminated"
echo "OK: run ${RUN_ID}; output ${RUN_URI}; report ${REPORT_DIR}; cluster ${CLUSTER_ID} ${FINAL}"
