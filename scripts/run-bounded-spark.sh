#!/usr/bin/env bash
# run-bounded-spark.sh - bounded EMR run of the Phase 6 Spark analytics (P6-WO-06).
#
# DRY-RUN BY DEFAULT. Without --execute the script makes NO AWS call (no CLI, no SDK, no credential
# lookup). It validates the arguments, reports environment variable NAMES as set or unset, checks
# the approval record locally when one is given, and prints the exact step JSON, the exact
# spark-submit command and the exact aws emr create-cluster command that --execute would use.
#
# With --execute it requires the human-written approval record
#   docs/agent-runs/phase-06/human-gate-emr-spark-run.md
# (exactly this path), refuses unless every bound given on the command line is within the bounds
# that record states, and then:
#   1. read-only: checks that the caller's AWS account equals --account (sts get-caller-identity);
#   2. read-only: checks that the jar, both config documents, the Hadoop run (_SUCCESS and
#      _run-manifest.json) and the resolver run (manifest.json) exist, and copies the two input
#      manifests to the evidence directory;
#   3. read-only: refuses if any object exists under --output-root (nothing is deleted or
#      overwritten; a new attempt needs a new output root);
#   4. creates ONE EMR cluster (Hadoop and Spark) that auto-terminates when its steps end, with
#      (a) a config-fetch step (config-arg-form local only) and (b) ONE Spark step, both with
#      ActionOnFailure=TERMINATE_CLUSTER. The Spark step runs spark-submit under `timeout`; that is
#      the server-side step timeout (--step-timeout-minutes);
#   5. polls the cluster, and terminates the cluster it created if --max-minutes is exceeded or the
#      script is interrupted (EXIT/INT/TERM trap);
#   6. read-only: requires every step COMPLETED and exactly one run directory under --output-root
#      holding _SUCCESS and the run manifest, whose run id equals the directory name;
#   7. copies the run manifest (and _counters.json when present) to the local evidence directory
#      and writes run-summary.json there with the provenance of the run.
# It never deletes or overwrites: no S3 deletion, no sync with deletion, no overwrite mode, and no
# local file replacement (noclobber is set and the evidence directory must be new). It never reads
# secrets and holds no credential; AWS credentials come from the caller's standard AWS environment.
#
# Usage:
#   scripts/run-bounded-spark.sh --env dev --account 111122223333 --region us-east-1 \
#     --max-instances 2 --instance-type m5.xlarge --max-minutes 45 --step-timeout-minutes 30 \
#     --max-cost-usd 5 --main-class <fully.qualified.Main> --jar s3://<bucket>/<key>.jar \
#     --hadoop-run-dir s3://<bucket>/<outputRoot>/<snapshot>/run-<id> \
#     --resolution-run-dir s3://<bucket>/<prefix>/run-<id> \
#     --config s3://<bucket>/<prefix>/application.conf \
#     --spark-config s3://<bucket>/<prefix>/spark-analytics.conf \
#     --output-root s3://<bucket>/<prefix>/spark/attempt-1 \
#     [--execute --approval-record docs/agent-runs/phase-06/human-gate-emr-spark-run.md]
#
# Required options (no defaults; a missing or out-of-range value is refused):
#   --env <dev|staging>             unknown environments are refused
#   --account <12 digits>           AWS account the run is approved for
#   --region <region>               AWS Region, passed explicitly to every AWS call
#   --max-instances <n>             total EMR instances, 1..3 (1 = master only)
#   --instance-type <type>          one of: m5.xlarge m5.2xlarge c5.xlarge
#   --max-minutes <n>               cluster wall-clock bound in minutes, 2..60 (client-side)
#   --step-timeout-minutes <n>      Spark step timeout in minutes, 1..(max-minutes - 1) (server-side)
#   --max-cost-usd <x>              cost ceiling for this run, at most 25 and at most the record's
#   --main-class <class>            Spark main class; required, never defaulted. The cluster entry
#                                   point is org.scholarchain.spark.SparkAnalyticsMain
#   --jar <s3 uri>                  application jar (key ends in .jar)
#   --hadoop-run-dir <s3 uri>       Hadoop run directory (<outputRoot>/<snapshot>/<runId>)
#   --resolution-run-dir <s3 uri>   entity-resolution run directory (run-<runId>)
#   --config <s3 uri>               config-v1 document
#   --spark-config <s3 uri>         spark-analytics-config-v1 document
#   --output-root <s3 uri>          Spark output root; must be empty
# Other options:
#   --hadoop-format <sequencefile|jsonl>  part format of the Hadoop run (default sequencefile)
#   --attempt <n>                   attempt number passed to the application (default 1)
#   --config-arg-form <local|s3>    local (default): a first step copies both config documents to
#                                   /home/hadoop/scholarchain-spark/config/ on the master, and the
#                                   application receives local paths; s3: the application receives
#                                   the s3:// URIs and no copy step runs. SparkAnalyticsMain reads
#                                   config documents through the Hadoop FileSystem API, so it
#                                   accepts either form
#   --app-arg <value>               extra application argument (repeatable; restricted characters)
#   --manifest-name <name>          run manifest file in the run directory (default _run-manifest.json)
#   --evidence-dir <dir>            local evidence directory; must not exist and must not be under
#                                   docs/agent-runs/ (default build/bounded-spark-report/<env>-<UTC>)
#   --approval-record <path>        required with --execute; exactly the path above
#   --execute                       actually create the cluster (cost is incurred)
#   -h, --help
#
# Application argument contract: the script passes these flags to --main-class, in this order:
#   --hadoop-run-dir --hadoop-format --resolution-run-dir --config --spark-config --output-root
#   --attempt
# They are the flags of the cluster entry point org.scholarchain.spark.SparkAnalyticsMain (P6-WO-04;
# defined in modules/spark/src/main/scala/org/scholarchain/spark/LocalRun.scala). It takes the
# master from spark-submit (none is hard-coded) and reads config documents through the Hadoop
# FileSystem API, so local paths and s3:// URIs both work (--config-arg-form local or s3).
# org.scholarchain.spark.LocalRun takes the same flags plus --master and is the local[4] entry point.
# --main-class stays an explicit, required argument. If the entry point's flags change, change the
# APP_FLAG_* constants below.
#
# Approval record (human-written; this script never writes it). Path: exactly
# docs/agent-runs/phase-06/human-gate-emr-spark-run.md; a regular, non-empty, non-symlink file,
# committed (tracked by git and unchanged from HEAD). It must contain each of these key: value
# lines exactly once (other prose is ignored):
#   approval: bounded-emr-spark-run
#   account: 111122223333          (must equal --account and the caller's account)
#   region: us-east-1              (must equal --region)
#   environment: dev               (must equal --env)
#   max-instances: 2               (--max-instances must not exceed it)
#   instance-type: m5.xlarge       (must equal --instance-type)
#   max-minutes: 45                (--max-minutes must not exceed it)
#   estimated-cost-usd: 3          (the human's estimate; at most max-cost-usd and --max-cost-usd)
#   max-cost-usd: 5                (the human's ceiling; --max-cost-usd must not exceed it)
# A missing, repeated or non-matching key refuses the run. The script holds no price table and does
# not compute cost: it compares the human's numbers with the command line and prints them.
#
# Runtime bound limits: the step timeout is server-side (`timeout` around spark-submit in client
# deploy mode; at expiry the driver is stopped, the step fails, and ActionOnFailure=TERMINATE_CLUSTER
# ends the cluster). The wall-clock bound (--max-minutes) is client-side: a SIGKILL of the script,
# a lost network, or an interruption during the create-cluster call itself skips it. Provisioning
# and bootstrapping are not covered by the step timeout.
#
# Environment variable NAMES (values supplied by the caller; dry-run reports set or unset only):
#   SC_EMR_SERVICE_ROLE       EMR service role name (Terraform output)
#   SC_EMR_INSTANCE_PROFILE   EMR EC2 instance profile name (Terraform output)
#   SC_EMR_SUBNET_ID          subnet id for the cluster (Terraform output)
#   SC_EMR_LOG_URI            s3:// URI for EMR logs (Terraform output); not inside --output-root
#   SC_EMR_RELEASE            optional EMR release label (default emr-7.12.0)
#   SC_EMR_SECURITY_CONFIG    optional EMR security configuration name
set -euo pipefail
set -o noclobber

readonly HARD_MAX_INSTANCES=3
readonly HARD_MAX_MINUTES=60
readonly HARD_MAX_COST_USD=25
readonly ALLOWED_TYPES=("m5.xlarge" "m5.2xlarge" "c5.xlarge")
readonly ALLOWED_ENVS=("dev" "staging")
readonly ALLOWED_HADOOP_FORMATS=("sequencefile" "jsonl")
readonly ALLOWED_CONFIG_ARG_FORMS=("local" "s3")
readonly POLL_SECONDS=30
readonly APPROVAL_RECORD_REL="docs/agent-runs/phase-06/human-gate-emr-spark-run.md"
readonly APPROVAL_KIND="bounded-emr-spark-run"
readonly NODE_CONFIG_DIR="/home/hadoop/scholarchain-spark/config"
readonly FETCH_STEP_TIMEOUT_SECONDS=300
readonly KILL_AFTER_SECONDS=120
readonly DEFAULT_RELEASE="emr-7.12.0"
readonly DEFAULT_MANIFEST_NAME="_run-manifest.json"
readonly COUNTERS_NAME="_counters.json"
readonly REQUIRED_VARS=(SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI)

# Application flags of the cluster entry point SparkAnalyticsMain (the same as LocalRun's, without
# --master). Change here if the entry point's flags change.
readonly APP_FLAG_HADOOP_RUN_DIR="--hadoop-run-dir"
readonly APP_FLAG_HADOOP_FORMAT="--hadoop-format"
readonly APP_FLAG_RESOLUTION_RUN_DIR="--resolution-run-dir"
readonly APP_FLAG_CONFIG="--config"
readonly APP_FLAG_SPARK_CONFIG="--spark-config"
readonly APP_FLAG_OUTPUT_ROOT="--output-root"
readonly APP_FLAG_ATTEMPT="--attempt"

# s3://<bucket>/<key>: no trailing slash, no empty segment; "." and ".." segments refused separately.
readonly S3_URI_RE='^s3://[a-z0-9][a-z0-9.-]{1,61}[a-z0-9](/[A-Za-z0-9._=+-]+)+$'

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
readonly REPO_ROOT

die() {
  echo "ERROR: $*" >&2
  exit 1
}

usage() {
  sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'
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
# profile may assume a role with MFA, and the CLI then reads the code from the terminal
# (P13-R1-10; lib/common.sh explains the two timeout forms).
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
is_money() { [[ "$1" =~ ^[0-9]+(\.[0-9]{1,2})?$ ]]; }
money_le() { awk -v a="$1" -v b="$2" 'BEGIN { exit !(a + 0 <= b + 0) }'; }
lower() { printf '%s' "$1" | tr '[:upper:]' '[:lower:]'; }

valid_s3_uri() {
  [[ "$1" =~ $S3_URI_RE ]] || return 1
  case "$1/" in
    */./* | */../*) return 1 ;;
  esac
  return 0
}

s3_bucket() {
  local r="${1#s3://}"
  printf '%s' "${r%%/*}"
}

s3_key() {
  local r="${1#s3://}"
  printf '%s' "${r#*/}"
}

# within A B: A equals B or lies under B (path-segment aware).
within() { [[ "$1" == "$2" || "$1" == "$2"/* ]]; }
overlaps() { within "$1" "$2" || within "$2" "$1"; }

# JSON helpers. Every value is validated to restricted characters first; json_safe refuses quotes,
# backslashes and control characters so plain interpolation is valid JSON.
json_safe() {
  case "$1" in
    *'"'* | *\\* | *[[:cntrl:]]*) die "value not allowed in step JSON: $1" ;;
  esac
}

json_array() {
  local out="[" sep="" x
  for x in "$@"; do
    json_safe "$x"
    out+="${sep}\"${x}\""
    sep=","
  done
  printf '%s]' "$out"
}

step_json() { # step_json <name> <arg>...
  local name="$1"
  shift
  json_safe "$name"
  printf '{"Type":"CUSTOM_JAR","Name":"%s","ActionOnFailure":"TERMINATE_CLUSTER","Jar":"command-runner.jar","Args":%s}' \
    "$name" "$(json_array "$@")"
}

# ---------------------------------------------------------------- arguments
ENVIRONMENT=""
ACCOUNT=""
REGION=""
MAX_INSTANCES=""
INSTANCE_TYPE=""
MAX_MINUTES=""
STEP_TIMEOUT_MINUTES=""
MAX_COST_USD=""
MAIN_CLASS=""
JAR_URI=""
HADOOP_RUN_DIR=""
HADOOP_FORMAT="sequencefile"
RESOLUTION_RUN_DIR=""
CONFIG_URI=""
SPARK_CONFIG_URI=""
OUTPUT_ROOT=""
ATTEMPT=1
CONFIG_ARG_FORM="local"
EXTRA_APP_ARGS=()
MANIFEST_NAME="$DEFAULT_MANIFEST_NAME"
EVIDENCE_DIR=""
APPROVAL_RECORD=""
EXECUTE=0

need_value() { # need_value <flag> [value]
  [[ $# -ge 2 && -n "$2" && "$2" != --* ]] || die "$1 needs a value"
}

parse_args() {
  local seen=" "
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --app-arg | --execute | -h | --help) ;;
      *)
        [[ "$seen" != *" $1 "* ]] || die "repeated option $1"
        seen+="$1 "
        ;;
    esac
    case "$1" in
      --env) need_value "$@"; ENVIRONMENT="$2"; shift 2 ;;
      --account) need_value "$@"; ACCOUNT="$2"; shift 2 ;;
      --region) need_value "$@"; REGION="$2"; shift 2 ;;
      --max-instances) need_value "$@"; MAX_INSTANCES="$2"; shift 2 ;;
      --instance-type) need_value "$@"; INSTANCE_TYPE="$2"; shift 2 ;;
      --max-minutes) need_value "$@"; MAX_MINUTES="$2"; shift 2 ;;
      --step-timeout-minutes) need_value "$@"; STEP_TIMEOUT_MINUTES="$2"; shift 2 ;;
      --max-cost-usd) need_value "$@"; MAX_COST_USD="$2"; shift 2 ;;
      --main-class) need_value "$@"; MAIN_CLASS="$2"; shift 2 ;;
      --jar) need_value "$@"; JAR_URI="$2"; shift 2 ;;
      --hadoop-run-dir) need_value "$@"; HADOOP_RUN_DIR="${2%/}"; shift 2 ;;
      --hadoop-format) need_value "$@"; HADOOP_FORMAT="$2"; shift 2 ;;
      --resolution-run-dir) need_value "$@"; RESOLUTION_RUN_DIR="${2%/}"; shift 2 ;;
      --config) need_value "$@"; CONFIG_URI="$2"; shift 2 ;;
      --spark-config) need_value "$@"; SPARK_CONFIG_URI="$2"; shift 2 ;;
      --output-root) need_value "$@"; OUTPUT_ROOT="${2%/}"; shift 2 ;;
      --attempt) need_value "$@"; ATTEMPT="$2"; shift 2 ;;
      --config-arg-form) need_value "$@"; CONFIG_ARG_FORM="$2"; shift 2 ;;
      --app-arg)
        # an application flag value starts with "--", so only emptiness is checked here
        [[ $# -ge 2 && -n "$2" ]] || die "--app-arg needs a value"
        EXTRA_APP_ARGS+=("$2")
        shift 2
        ;;
      --manifest-name) need_value "$@"; MANIFEST_NAME="$2"; shift 2 ;;
      --evidence-dir) need_value "$@"; EVIDENCE_DIR="${2%/}"; shift 2 ;;
      --approval-record) need_value "$@"; APPROVAL_RECORD="$2"; shift 2 ;;
      --execute) EXECUTE=1; shift ;;
      -h | --help) usage; exit 0 ;;
      *) die "unknown argument: $1 (see --help)" ;;
    esac
  done
}

require_set() { # require_set <option> <value>
  [[ -n "$2" ]] || die "$1 is required (no default; see --help)"
}

validate_args() {
  require_set --env "$ENVIRONMENT"
  contains "$ENVIRONMENT" "${ALLOWED_ENVS[@]}" || die "unknown environment '$ENVIRONMENT' (allowed: ${ALLOWED_ENVS[*]})"
  require_set --account "$ACCOUNT"
  [[ "$ACCOUNT" =~ ^[0-9]{12}$ ]] || die "--account must be a 12-digit AWS account id"
  require_set --region "$REGION"
  [[ "$REGION" =~ ^[a-z]{2}(-[a-z]+)+-[0-9]+$ ]] || die "--region '$REGION' does not look like an AWS Region (for example us-east-1)"

  require_set --max-instances "$MAX_INSTANCES"
  is_pos_int "$MAX_INSTANCES" || die "--max-instances must be a positive integer"
  ((MAX_INSTANCES <= HARD_MAX_INSTANCES)) || die "--max-instances $MAX_INSTANCES exceeds the hard cap $HARD_MAX_INSTANCES"
  require_set --instance-type "$INSTANCE_TYPE"
  contains "$INSTANCE_TYPE" "${ALLOWED_TYPES[@]}" || die "instance type '$INSTANCE_TYPE' not in allowlist: ${ALLOWED_TYPES[*]}"
  require_set --max-minutes "$MAX_MINUTES"
  is_pos_int "$MAX_MINUTES" || die "--max-minutes must be a positive integer"
  ((MAX_MINUTES >= 2)) || die "--max-minutes must be at least 2 (the step timeout must be below it)"
  ((MAX_MINUTES <= HARD_MAX_MINUTES)) || die "--max-minutes $MAX_MINUTES exceeds the hard cap $HARD_MAX_MINUTES"
  require_set --step-timeout-minutes "$STEP_TIMEOUT_MINUTES"
  is_pos_int "$STEP_TIMEOUT_MINUTES" || die "--step-timeout-minutes must be a positive integer"
  ((STEP_TIMEOUT_MINUTES < MAX_MINUTES)) ||
    die "--step-timeout-minutes $STEP_TIMEOUT_MINUTES must be below --max-minutes $MAX_MINUTES"
  require_set --max-cost-usd "$MAX_COST_USD"
  is_money "$MAX_COST_USD" || die "--max-cost-usd must be a number with at most 2 decimals"
  awk -v c="$MAX_COST_USD" 'BEGIN { exit !(c + 0 > 0) }' || die "--max-cost-usd must be above 0"
  money_le "$MAX_COST_USD" "$HARD_MAX_COST_USD" || die "--max-cost-usd $MAX_COST_USD exceeds the hard cap $HARD_MAX_COST_USD"

  require_set --main-class "$MAIN_CLASS"
  [[ "$MAIN_CLASS" =~ ^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+$ ]] ||
    die "--main-class must be a fully qualified class name (package.Class)"

  local opt val
  for opt in --jar --hadoop-run-dir --resolution-run-dir --config --spark-config --output-root; do
    case "$opt" in
      --jar) val="$JAR_URI" ;;
      --hadoop-run-dir) val="$HADOOP_RUN_DIR" ;;
      --resolution-run-dir) val="$RESOLUTION_RUN_DIR" ;;
      --config) val="$CONFIG_URI" ;;
      --spark-config) val="$SPARK_CONFIG_URI" ;;
      --output-root) val="$OUTPUT_ROOT" ;;
    esac
    require_set "$opt" "$val"
    valid_s3_uri "$val" || die "$opt must be an s3://bucket/key URI with letters, digits and ._=+- only (got: $val)"
  done
  [[ "$JAR_URI" == *.jar ]] || die "--jar must name a .jar object"
  [[ "$(basename "$CONFIG_URI")" != "$(basename "$SPARK_CONFIG_URI")" ]] ||
    die "--config and --spark-config must have different file names (both are copied into one directory)"
  [[ "$CONFIG_URI" != "$SPARK_CONFIG_URI" ]] || die "--config and --spark-config must differ"

  local input
  for input in "$JAR_URI" "$HADOOP_RUN_DIR" "$RESOLUTION_RUN_DIR" "$CONFIG_URI" "$SPARK_CONFIG_URI"; do
    ! overlaps "$OUTPUT_ROOT" "$input" || die "--output-root $OUTPUT_ROOT overlaps input $input (inputs are never written)"
  done
  ! overlaps "$HADOOP_RUN_DIR" "$RESOLUTION_RUN_DIR" || die "--hadoop-run-dir and --resolution-run-dir overlap"

  contains "$HADOOP_FORMAT" "${ALLOWED_HADOOP_FORMATS[@]}" || die "--hadoop-format must be one of: ${ALLOWED_HADOOP_FORMATS[*]}"
  contains "$CONFIG_ARG_FORM" "${ALLOWED_CONFIG_ARG_FORMS[@]}" || die "--config-arg-form must be one of: ${ALLOWED_CONFIG_ARG_FORMS[*]}"
  is_pos_int "$ATTEMPT" || die "--attempt must be a positive integer"
  [[ "$MANIFEST_NAME" =~ ^[A-Za-z0-9_][A-Za-z0-9._-]*\.json$ ]] || die "--manifest-name must be a plain .json file name"

  local a la std
  std=("$APP_FLAG_HADOOP_RUN_DIR" "$APP_FLAG_HADOOP_FORMAT" "$APP_FLAG_RESOLUTION_RUN_DIR" "$APP_FLAG_CONFIG"
    "$APP_FLAG_SPARK_CONFIG" "$APP_FLAG_OUTPUT_ROOT" "$APP_FLAG_ATTEMPT")
  for a in ${EXTRA_APP_ARGS[@]+"${EXTRA_APP_ARGS[@]}"}; do
    [[ "$a" =~ ^[A-Za-z0-9._:=/@+,-]+$ ]] || die "--app-arg '$a' has characters outside [A-Za-z0-9._:=/@+,-]"
    la="$(lower "$a")"
    case "$la" in
      *overwrite* | *delete* | *purge* | *truncate* | *force*)
        die "--app-arg '$a' is refused: this script never passes overwrite, delete, purge, truncate or force options"
        ;;
    esac
    ! contains "$a" "${std[@]}" || die "--app-arg '$a' repeats a flag the script already passes"
  done

  # Environment configuration (names are reported; values are non-secret resource names).
  RELEASE="${SC_EMR_RELEASE:-$DEFAULT_RELEASE}"
  [[ "$RELEASE" =~ ^emr-[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "SC_EMR_RELEASE must look like emr-7.12.0"
  if [[ -n "${SC_EMR_SERVICE_ROLE:-}" ]]; then
    [[ "$SC_EMR_SERVICE_ROLE" =~ ^[A-Za-z0-9+=,.@_-]+$ ]] || die "SC_EMR_SERVICE_ROLE is not an IAM role name"
  fi
  if [[ -n "${SC_EMR_INSTANCE_PROFILE:-}" ]]; then
    [[ "$SC_EMR_INSTANCE_PROFILE" =~ ^[A-Za-z0-9+=,.@_-]+$ ]] || die "SC_EMR_INSTANCE_PROFILE is not an instance profile name"
  fi
  if [[ -n "${SC_EMR_SUBNET_ID:-}" ]]; then
    [[ "$SC_EMR_SUBNET_ID" =~ ^subnet-[0-9a-f]+$ ]] || die "SC_EMR_SUBNET_ID is not a subnet id"
  fi
  if [[ -n "${SC_EMR_SECURITY_CONFIG:-}" ]]; then
    [[ "$SC_EMR_SECURITY_CONFIG" =~ ^[A-Za-z0-9._-]+$ ]] || die "SC_EMR_SECURITY_CONFIG has unsafe characters"
  fi
  LOG_URI=""
  if [[ -n "${SC_EMR_LOG_URI:-}" ]]; then
    LOG_URI="${SC_EMR_LOG_URI%/}"
    valid_s3_uri "$LOG_URI" || die "SC_EMR_LOG_URI must be an s3://bucket/key URI"
    ! overlaps "$LOG_URI" "$OUTPUT_ROOT" || die "SC_EMR_LOG_URI overlaps --output-root (logs would make the output prefix non-empty)"
  fi
  MISSING=()
  local v
  for v in "${REQUIRED_VARS[@]}"; do
    [[ -n "${!v:-}" ]] || MISSING+=("$v")
  done

  if [[ -z "$EVIDENCE_DIR" ]]; then
    EVIDENCE_DIR="build/bounded-spark-report/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"
  fi
  case "$EVIDENCE_DIR" in
    /*) EVIDENCE_ABS="$EVIDENCE_DIR" ;;
    *) EVIDENCE_ABS="$(pwd -P)/$EVIDENCE_DIR" ;;
  esac
  case "/$EVIDENCE_ABS/" in
    */./* | */../*) die "--evidence-dir must not contain . or .. segments" ;;
  esac
  ! within "$EVIDENCE_ABS" "$REPO_ROOT/docs/agent-runs" ||
    die "--evidence-dir must not be under docs/agent-runs/ (the orchestrator assembles evidence there)"
}

# ---------------------------------------------------------------- plan
build_plan() {
  local out_rest
  OUT_BUCKET="$(s3_bucket "$OUTPUT_ROOT")"
  out_rest="$(s3_key "$OUTPUT_ROOT")"
  OUT_KEY="$out_rest"
  STEPS_FILE="${EVIDENCE_ABS}/steps.json"
  APP_NAME="scholarchain-spark-${ENVIRONMENT}-a${ATTEMPT}"
  CLUSTER_NAME="scholarchain-spark-bounded-${ENVIRONMENT}-a${ATTEMPT}"
  STEP_TIMEOUT_SECONDS=$((STEP_TIMEOUT_MINUTES * 60))
  if ((MAX_INSTANCES > 1)); then
    NUM_EXECUTORS=$((MAX_INSTANCES - 1))
  else
    NUM_EXECUTORS=1
  fi

  NODE_CONFIG="${NODE_CONFIG_DIR}/$(basename "$CONFIG_URI")"
  NODE_SPARK_CONFIG="${NODE_CONFIG_DIR}/$(basename "$SPARK_CONFIG_URI")"
  if [[ "$CONFIG_ARG_FORM" == "local" ]]; then
    CONFIG_ARG="$NODE_CONFIG"
    SPARK_CONFIG_ARG="$NODE_SPARK_CONFIG"
  else
    CONFIG_ARG="$CONFIG_URI"
    SPARK_CONFIG_ARG="$SPARK_CONFIG_URI"
  fi

  APP_ARGS=(
    "$APP_FLAG_HADOOP_RUN_DIR" "$HADOOP_RUN_DIR"
    "$APP_FLAG_HADOOP_FORMAT" "$HADOOP_FORMAT"
    "$APP_FLAG_RESOLUTION_RUN_DIR" "$RESOLUTION_RUN_DIR"
    "$APP_FLAG_CONFIG" "$CONFIG_ARG"
    "$APP_FLAG_SPARK_CONFIG" "$SPARK_CONFIG_ARG"
    "$APP_FLAG_OUTPUT_ROOT" "$OUTPUT_ROOT"
    "$APP_FLAG_ATTEMPT" "$ATTEMPT"
  )
  APP_ARGS+=(${EXTRA_APP_ARGS[@]+"${EXTRA_APP_ARGS[@]}"})

  # yarn client mode keeps the driver inside the spark-submit process on the master, so `timeout`
  # stopping spark-submit stops the application. One application attempt: a retry could write a
  # second time under the output root.
  SPARK_SUBMIT=(
    spark-submit
    --master yarn
    --deploy-mode client
    --name "$APP_NAME"
    --class "$MAIN_CLASS"
    --num-executors "$NUM_EXECUTORS"
    --conf spark.dynamicAllocation.enabled=false
    --conf spark.yarn.maxAppAttempts=1
    "$JAR_URI"
    "${APP_ARGS[@]}"
  )
  SPARK_STEP_ARGS=(timeout "--kill-after=${KILL_AFTER_SECONDS}" "$STEP_TIMEOUT_SECONDS" "${SPARK_SUBMIT[@]}")

  FETCH_CMD="set -euo pipefail; mkdir -p ${NODE_CONFIG_DIR}; test ! -e ${NODE_CONFIG}; test ! -e ${NODE_SPARK_CONFIG}; aws s3 cp ${CONFIG_URI} ${NODE_CONFIG} --only-show-errors; aws s3 cp ${SPARK_CONFIG_URI} ${NODE_SPARK_CONFIG} --only-show-errors; chmod 0444 ${NODE_CONFIG} ${NODE_SPARK_CONFIG}"
  FETCH_STEP_ARGS=(timeout "--kill-after=${KILL_AFTER_SECONDS}" "$FETCH_STEP_TIMEOUT_SECONDS" bash -c "$FETCH_CMD")

  local spark_step
  spark_step="$(step_json scholarchain-spark-analytics "${SPARK_STEP_ARGS[@]}")"
  if [[ "$CONFIG_ARG_FORM" == "local" ]]; then
    STEPS_JSON="[$(step_json scholarchain-spark-fetch-config "${FETCH_STEP_ARGS[@]}"),${spark_step}]"
    EXPECTED_STEPS=2
  else
    STEPS_JSON="[${spark_step}]"
    EXPECTED_STEPS=1
  fi

  IG_ARGS=("InstanceGroupType=MASTER,InstanceCount=1,InstanceType=${INSTANCE_TYPE}")
  if ((MAX_INSTANCES > 1)); then
    IG_ARGS+=("InstanceGroupType=CORE,InstanceCount=$((MAX_INSTANCES - 1)),InstanceType=${INSTANCE_TYPE}")
  fi

  CREATE_ARGS=(
    emr create-cluster
    --region "$REGION"
    --name "$CLUSTER_NAME"
    --release-label "$RELEASE"
    --applications Name=Hadoop Name=Spark
    --instance-groups "${IG_ARGS[@]}"
    --service-role "${SC_EMR_SERVICE_ROLE:-<SC_EMR_SERVICE_ROLE>}"
    --ec2-attributes "InstanceProfile=${SC_EMR_INSTANCE_PROFILE:-<SC_EMR_INSTANCE_PROFILE>},SubnetId=${SC_EMR_SUBNET_ID:-<SC_EMR_SUBNET_ID>}"
    --log-uri "${LOG_URI:-<SC_EMR_LOG_URI>}"
    --steps "file://${STEPS_FILE}"
    --auto-terminate
    --no-termination-protected
    --tags "Project=ScholarChain" "Environment=${ENVIRONMENT}" "Purpose=bounded-spark-run"
    "Attempt=${ATTEMPT}" "WorkOrder=P6-WO-06"
  )
  if [[ -n "${SC_EMR_SECURITY_CONFIG:-}" ]]; then
    CREATE_ARGS+=(--security-configuration "$SC_EMR_SECURITY_CONFIG")
  fi
  CREATE_ARGS+=(--query ClusterId --output text)
}

print_cmd() { # prints argv as one copy-pasteable shell line (plain word, '...' or %q)
  local first=1 x
  for x in "$@"; do
    if ((first)); then first=0; else printf ' '; fi
    if [[ "$x" =~ ^[A-Za-z0-9_./:=,@+%-]+$ ]]; then
      printf '%s' "$x"
    elif [[ "$x" != *"'"* ]]; then
      printf "'%s'" "$x"
    else
      printf '%q' "$x"
    fi
  done
  printf '\n'
}

print_plan() {
  local mode="$1"
  echo "== run-bounded-spark: ${mode} =="
  echo "environment      : ${ENVIRONMENT}"
  echo "account / region : ${ACCOUNT} / ${REGION}"
  echo "bounds           : instances<=${MAX_INSTANCES} (hard cap ${HARD_MAX_INSTANCES}), type=${INSTANCE_TYPE},"
  echo "                   wall clock<=${MAX_MINUTES} min (hard cap ${HARD_MAX_MINUTES}, client-side),"
  echo "                   step timeout ${STEP_TIMEOUT_MINUTES} min (${STEP_TIMEOUT_SECONDS}s, server-side, kill after +${KILL_AFTER_SECONDS}s)"
  echo "cost ceiling     : ${MAX_COST_USD} USD (hard cap ${HARD_MAX_COST_USD}); record estimate=${APPROVED_COST} ceiling=${APPROVED_MAX_COST}"
  echo "emr release      : ${RELEASE} (applications Hadoop, Spark)"
  echo "main class       : ${MAIN_CLASS}"
  echo "jar              : ${JAR_URI}"
  echo "hadoop run dir   : ${HADOOP_RUN_DIR} (format ${HADOOP_FORMAT})"
  echo "resolution run   : ${RESOLUTION_RUN_DIR}"
  echo "config-v1        : ${CONFIG_URI}"
  echo "spark config     : ${SPARK_CONFIG_URI}"
  echo "config arg form  : ${CONFIG_ARG_FORM} (application receives ${CONFIG_ARG} and ${SPARK_CONFIG_ARG})"
  echo "output root      : ${OUTPUT_ROOT}/ (must be empty; the application writes <output-root>/<sparkRunId>/)"
  echo "run manifest     : ${MANIFEST_NAME} (copied back to ${EVIDENCE_ABS}/)"
  echo "evidence dir     : ${EVIDENCE_ABS} (must not exist)"
  echo "approval record  : ${APPROVAL_RECORD:-<none>} (required with --execute: ${APPROVAL_RECORD_REL})"
  echo "env var names    : required ${REQUIRED_VARS[*]}; optional SC_EMR_RELEASE SC_EMR_SECURITY_CONFIG"
  if ((${#MISSING[@]} > 0)); then
    echo "unset now        : ${MISSING[*]}"
  else
    echo "unset now        : none"
  fi
  if [[ "$MAIN_CLASS" == "org.scholarchain.spark.LocalRun" ]]; then
    echo "NOTE             : LocalRun is the local[4] entry point; the cluster entry point is org.scholarchain.spark.SparkAnalyticsMain"
  fi
  if ((MAX_MINUTES - STEP_TIMEOUT_MINUTES < 10)); then
    echo "NOTE             : less than 10 min between step timeout and wall-clock bound; provisioning may use it up"
  fi
  echo
  echo "Step JSON (exact content of ${STEPS_FILE}):"
  printf '%s\n' "$STEPS_JSON"
  echo
  echo "Spark step command (command-runner.jar runs it on the master node):"
  print_cmd "${SPARK_STEP_ARGS[@]}"
  if [[ "$CONFIG_ARG_FORM" == "local" ]]; then
    echo
    echo "Config-fetch step command (runs first on the master node):"
    print_cmd "${FETCH_STEP_ARGS[@]}"
  fi
  echo
  echo "Cluster command:"
  print_cmd aws "${CREATE_ARGS[@]}"
  echo
  echo "The step JSON above is also valid input for 'aws emr add-steps --steps file://...'. This script does"
  echo "not add steps to an existing cluster: it could neither bound that cluster's size nor terminate it."
  echo
  echo "Planned actions with --execute (in order):"
  echo "  1. local: approval record ${APPROVAL_RECORD_REL} exists, is committed and unchanged, and covers"
  echo "     account, region, environment, instances, type, minutes and cost"
  echo "  2. read-only: aws sts get-caller-identity; the account must be ${ACCOUNT}"
  echo "  3. read-only: head-object for the jar, both configs, ${HADOOP_RUN_DIR}/_SUCCESS,"
  echo "     ${HADOOP_RUN_DIR}/_run-manifest.json and ${RESOLUTION_RUN_DIR}/manifest.json; copy both manifests to the evidence dir"
  echo "  4. read-only: refuse if ${OUTPUT_ROOT}/ holds any object (no delete, no overwrite)"
  echo "  5. write ${STEPS_FILE} and plan.txt; aws emr create-cluster as above (${EXPECTED_STEPS} step(s), each TERMINATE_CLUSTER on failure)"
  echo "  6. poll every ${POLL_SECONDS}s; at ${MAX_MINUTES} min or on interrupt: aws emr terminate-clusters (the created cluster only)"
  echo "  7. read-only: every step COMPLETED; exactly one run directory under ${OUTPUT_ROOT}/ with _SUCCESS and ${MANIFEST_NAME}"
  echo "  8. copy ${MANIFEST_NAME} (and ${COUNTERS_NAME} if present) to ${EVIDENCE_ABS}/; require its run id to equal the directory name"
  echo "  9. write run-summary.json (provenance); verify the cluster is TERMINATED"
  echo "Not done by this script: building or uploading the jar, uploading inputs or configs, creating roles,"
  echo "buckets or subnets (Terraform), any deletion, any reuse of a non-empty output root."
}

# ---------------------------------------------------------------- approval record
APPROVED_COST="n/a"
APPROVED_MAX_COST="n/a"
APPROVAL_SHA256=""
APPROVAL_COMMIT=""

check_approval_path() {
  [[ -n "$APPROVAL_RECORD" ]] || die "--approval-record is required with --execute (exactly ${APPROVAL_RECORD_REL})"
  [[ "$APPROVAL_RECORD" == "$APPROVAL_RECORD_REL" || "$APPROVAL_RECORD" == "${REPO_ROOT}/${APPROVAL_RECORD_REL}" ]] ||
    die "approval record must be exactly ${APPROVAL_RECORD_REL} (got: ${APPROVAL_RECORD})"
  local d canon
  d="$(dirname -- "$APPROVAL_RECORD")"
  [[ -d "$d" ]] || die "approval record directory not found: $d (run from the repository root)"
  canon="$(cd "$d" && pwd -P)/$(basename -- "$APPROVAL_RECORD")"
  [[ "$canon" == "${REPO_ROOT}/${APPROVAL_RECORD_REL}" ]] ||
    die "approval record must resolve to ${REPO_ROOT}/${APPROVAL_RECORD_REL} (resolved: $canon; run from the repository root)"
  APPROVAL_RECORD_ABS="$canon"
}

record_value() { # record_value <key>: the value of the single "key: value" line; refuses repeats
  local key="$1" n
  n="$(grep -cE "^${key}:" "$APPROVAL_RECORD_ABS" || true)"
  [[ "$n" == "1" ]] || die "approval record must contain exactly one '${key}:' line (found ${n:-0})"
  grep -E "^${key}:" "$APPROVAL_RECORD_ABS" | sed -E "s/^${key}:[[:space:]]*//; s/[[:space:]]+\$//"
}

check_approval_record() {
  local f="$APPROVAL_RECORD_ABS"
  if [[ -L "$f" ]]; then die "approval record must not be a symlink: $f"; fi
  [[ -f "$f" && -r "$f" ]] || die "approval record not found or unreadable: ${APPROVAL_RECORD_REL} (the human writes it; no run without it)"
  [[ -s "$f" ]] || die "approval record is empty: $f"
  git -C "$REPO_ROOT" ls-files --error-unmatch -- "$APPROVAL_RECORD_REL" >/dev/null 2>&1 ||
    die "approval record is not tracked by git (the human commits it first): ${APPROVAL_RECORD_REL}"
  git -C "$REPO_ROOT" diff --quiet HEAD -- "$APPROVAL_RECORD_REL" ||
    die "approval record differs from HEAD (commit it unchanged first): ${APPROVAL_RECORD_REL}"

  local a acct reg e mi it mm cost maxcost
  a="$(record_value approval)"
  acct="$(record_value account)"
  reg="$(record_value region)"
  e="$(record_value environment)"
  mi="$(record_value max-instances)"
  it="$(record_value instance-type)"
  mm="$(record_value max-minutes)"
  cost="$(record_value estimated-cost-usd)"
  maxcost="$(record_value max-cost-usd)"
  [[ "$a" == "$APPROVAL_KIND" ]] || die "record lacks 'approval: ${APPROVAL_KIND}' (got '$a')"
  [[ "$acct" == "$ACCOUNT" ]] || die "record account '$acct' does not match --account '$ACCOUNT'"
  [[ "$reg" == "$REGION" ]] || die "record region '$reg' does not match --region '$REGION'"
  [[ "$e" == "$ENVIRONMENT" ]] || die "record environment '$e' does not match --env '$ENVIRONMENT'"
  is_pos_int "$mi" || die "record max-instances '$mi' is not a positive integer"
  is_pos_int "$mm" || die "record max-minutes '$mm' is not a positive integer"
  is_money "$cost" || die "record estimated-cost-usd '$cost' is not numeric"
  is_money "$maxcost" || die "record max-cost-usd '$maxcost' is not numeric"
  ((MAX_INSTANCES <= mi)) || die "--max-instances $MAX_INSTANCES exceeds approved $mi"
  [[ "$it" == "$INSTANCE_TYPE" ]] || die "--instance-type '$INSTANCE_TYPE' differs from approved '$it'"
  ((MAX_MINUTES <= mm)) || die "--max-minutes $MAX_MINUTES exceeds approved $mm"
  money_le "$cost" "$maxcost" || die "record estimated-cost-usd $cost exceeds its own max-cost-usd $maxcost"
  money_le "$MAX_COST_USD" "$maxcost" || die "--max-cost-usd $MAX_COST_USD exceeds approved max-cost-usd $maxcost"
  money_le "$cost" "$MAX_COST_USD" || die "record estimated-cost-usd $cost exceeds --max-cost-usd $MAX_COST_USD"
  APPROVED_COST="$cost"
  APPROVED_MAX_COST="$maxcost"
  APPROVAL_SHA256="$(shasum -a 256 "$f" | cut -d ' ' -f 1)"
  APPROVAL_COMMIT="$(git -C "$REPO_ROOT" log -1 --format=%H -- "$APPROVAL_RECORD_REL")"
}

# ---------------------------------------------------------------- execute steps
CLUSTER_ID=""
CLUSTER_DONE=0
BOUND_EXCEEDED=0
STATE=""
START=0

cleanup() {
  local rc=$?
  if [[ -n "$CLUSTER_ID" && "$CLUSTER_DONE" -eq 0 ]]; then
    echo "cleanup: terminating cluster ${CLUSTER_ID} created by this script" >&2
    aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null 2>&1 ||
      echo "WARNING: could not terminate ${CLUSTER_ID}; terminate it manually" >&2
  fi
  exit "$rc"
}

prepare_evidence_dir() {
  [[ ! -e "$EVIDENCE_ABS" ]] || die "evidence directory exists (nothing is overwritten): $EVIDENCE_ABS"
  mkdir -p "$(dirname "$EVIDENCE_ABS")"
  mkdir "$EVIDENCE_ABS" || die "could not create evidence directory $EVIDENCE_ABS"
  mkdir "$EVIDENCE_ABS/inputs"
}

check_caller_account() { # read-only; the first AWS call of --execute
  local acct
  require_aws_cli
  acct="$(aws sts get-caller-identity --region "$REGION" --query Account --output text 2>>"$EVIDENCE_ABS/aws-errors.log")" ||
    die "could not read the caller identity (read-only call failed; see $EVIDENCE_ABS/aws-errors.log)"
  [[ "$acct" == "$ACCOUNT" ]] || die "caller account '$acct' differs from the approved account '$ACCOUNT'"
}

head_info() { # read-only; prints {size, etag, modified, versionId} as JSON
  aws s3api head-object --region "$REGION" --bucket "$(s3_bucket "$1")" --key "$(s3_key "$1")" \
    --query '{size:ContentLength,etag:ETag,modified:LastModified,versionId:VersionId}' --output json
}

copy_new() { # copy_new <s3 uri> <new local file>; refuses an existing local file
  [[ ! -e "$2" ]] || die "local file exists (nothing is overwritten): $2"
  aws s3 cp --region "$REGION" "$1" "$2" --only-show-errors
}

check_inputs() {
  local label uri info
  INPUT_OBJECTS_JSON='{}'
  for label in jar config sparkConfig hadoopSuccess hadoopManifest resolverManifest; do
    case "$label" in
      jar) uri="$JAR_URI" ;;
      config) uri="$CONFIG_URI" ;;
      sparkConfig) uri="$SPARK_CONFIG_URI" ;;
      hadoopSuccess) uri="${HADOOP_RUN_DIR}/_SUCCESS" ;;
      hadoopManifest) uri="${HADOOP_RUN_DIR}/_run-manifest.json" ;;
      resolverManifest) uri="${RESOLUTION_RUN_DIR}/manifest.json" ;;
    esac
    info="$(head_info "$uri" 2>>"$EVIDENCE_ABS/aws-errors.log")" ||
      die "missing or unreadable input (read-only head-object failed): $uri"
    INPUT_OBJECTS_JSON="$(jq -c --arg k "$label" --arg u "$uri" --argjson v "$info" '. + {($k): ($v + {uri: $u})}' <<<"$INPUT_OBJECTS_JSON")"
  done
  copy_new "${HADOOP_RUN_DIR}/_run-manifest.json" "$EVIDENCE_ABS/inputs/hadoop-run-manifest.json"
  copy_new "${RESOLUTION_RUN_DIR}/manifest.json" "$EVIDENCE_ABS/inputs/resolution-manifest.json"
  jq empty "$EVIDENCE_ABS/inputs/hadoop-run-manifest.json" "$EVIDENCE_ABS/inputs/resolution-manifest.json" ||
    die "an input manifest is not valid JSON"
}

check_output_root_empty() { # read-only; fail closed: a failed listing is never read as "empty"
  local existing
  # The backticks are a JMESPath literal, not shell command substitution.
  # shellcheck disable=SC2016
  existing="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$OUT_BUCKET" \
    --prefix "${OUT_KEY}/" --max-keys 1 \
    --query 'length(Contents || `[]`)' --output text 2>>"$EVIDENCE_ABS/aws-errors.log")" ||
    die "could not list ${OUTPUT_ROOT}/ (AWS call failed; aborting before create-cluster)"
  [[ "$existing" =~ ^[0-9]+$ ]] || die "unexpected listing result '${existing}' for ${OUTPUT_ROOT}/; aborting before create-cluster"
  ((existing == 0)) || die "output root ${OUTPUT_ROOT}/ is not empty; use a new --output-root (nothing is deleted or overwritten)"
}

create_cluster() {
  CLUSTER_ID="$(aws "${CREATE_ARGS[@]}")"
  [[ "$CLUSTER_ID" =~ ^j-[A-Z0-9]+$ ]] || die "unexpected cluster id from create-cluster: ${CLUSTER_ID}"
  echo "cluster: ${CLUSTER_ID}"
}

poll_cluster() {
  STATE=""
  BOUND_EXCEEDED=0
  while true; do
    STATE="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
    echo "  $(date -u +%H:%M:%S)Z state=${STATE} elapsed=$((SECONDS - START))s"
    case "$STATE" in
      TERMINATED | TERMINATED_WITH_ERRORS)
        CLUSTER_DONE=1
        return 0
        ;;
    esac
    if ((SECONDS - START > MAX_MINUTES * 60)); then
      echo "wall-clock bound of ${MAX_MINUTES} min exceeded; terminating ${CLUSTER_ID}" >&2
      aws emr terminate-clusters --region "$REGION" --cluster-ids "$CLUSTER_ID" >/dev/null
      BOUND_EXCEEDED=1
      return 0
    fi
    sleep "$POLL_SECONDS"
  done
}

handle_bound_exceeded() {
  ((BOUND_EXCEEDED == 1)) || return 0
  if aws emr wait cluster-terminated --region "$REGION" --cluster-id "$CLUSTER_ID"; then
    CLUSTER_DONE=1
    die "wall-clock bound exceeded; cluster termination confirmed; no output is trusted (nothing was deleted)"
  fi
  # CLUSTER_DONE stays 0, so the EXIT trap retries the termination request.
  die "wall-clock bound exceeded; termination of ${CLUSTER_ID} is unconfirmed; cleanup will retry; verify termination manually; no output is trusted"
}

verify_steps() { # read-only
  local states s
  local -a arr
  states="$(aws emr list-steps --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Steps[].Status.State' --output text)"
  read -r -a arr <<<"$states"
  ((${#arr[@]} == EXPECTED_STEPS)) || die "expected ${EXPECTED_STEPS} step(s), found ${#arr[@]} (${states}); see EMR logs at ${LOG_URI}"
  for s in "${arr[@]}"; do
    [[ "$s" == "COMPLETED" ]] || die "a step did not complete (states: ${states}); see EMR logs at ${LOG_URI}"
  done
}

locate_run_dir() { # read-only; sets RUN_ID and RUN_URI (ends with /)
  local prefixes
  local -a runs
  prefixes="$(aws s3api list-objects-v2 --region "$REGION" --bucket "$OUT_BUCKET" \
    --prefix "${OUT_KEY}/" --delimiter / --query 'CommonPrefixes[].Prefix' --output text)" ||
    die "could not list ${OUTPUT_ROOT}/ after the run"
  [[ "$prefixes" != "None" ]] || prefixes=""
  read -r -a runs <<<"$prefixes"
  ((${#runs[@]} == 1)) || die "expected exactly one run directory under ${OUTPUT_ROOT}/, found ${#runs[@]}"
  RUN_ID="$(basename "${runs[0]}")"
  [[ "$RUN_ID" =~ ^[A-Za-z0-9._-]+$ ]] || die "unexpected run directory name '${RUN_ID}'"
  RUN_URI="s3://${OUT_BUCKET}/${runs[0]}"
  head_info "${RUN_URI}_SUCCESS" >/dev/null 2>>"$EVIDENCE_ABS/aws-errors.log" || die "_SUCCESS missing under ${RUN_URI}"
  head_info "${RUN_URI}${MANIFEST_NAME}" >/dev/null 2>>"$EVIDENCE_ABS/aws-errors.log" || die "${MANIFEST_NAME} missing under ${RUN_URI}"
}

copy_back() {
  local mrun
  copy_new "${RUN_URI}${MANIFEST_NAME}" "$EVIDENCE_ABS/${MANIFEST_NAME}"
  mrun="$(jq -r '(.provenance.runId // .runId // .sparkRunId // "") | tostring' "$EVIDENCE_ABS/${MANIFEST_NAME}")" ||
    die "${MANIFEST_NAME} is not valid JSON"
  [[ "$mrun" == "$RUN_ID" ]] || die "manifest run id '${mrun}' differs from the run directory '${RUN_ID}'"
  COUNTERS_COPIED=false
  if [[ "$MANIFEST_NAME" != "$COUNTERS_NAME" ]] && head_info "${RUN_URI}${COUNTERS_NAME}" >/dev/null 2>&1; then
    copy_new "${RUN_URI}${COUNTERS_NAME}" "$EVIDENCE_ABS/${COUNTERS_NAME}"
    COUNTERS_COPIED=true
  fi
}

write_summary() {
  local script_sha script_commit script_clean=true manifest_sha
  script_sha="$(shasum -a 256 "${BASH_SOURCE[0]}" | cut -d ' ' -f 1)"
  script_commit="$(git -C "$REPO_ROOT" log -1 --format=%H -- scripts/run-bounded-spark.sh 2>/dev/null || true)"
  git -C "$REPO_ROOT" diff --quiet HEAD -- scripts/run-bounded-spark.sh 2>/dev/null || script_clean=false
  manifest_sha="$(shasum -a 256 "$EVIDENCE_ABS/${MANIFEST_NAME}" | cut -d ' ' -f 1)"
  jq -n \
    --arg env "$ENVIRONMENT" --arg account "$ACCOUNT" --arg region "$REGION" \
    --arg cluster "$CLUSTER_ID" --arg release "$RELEASE" --arg type "$INSTANCE_TYPE" \
    --argjson inst "$MAX_INSTANCES" --argjson minutes "$MAX_MINUTES" --argjson stepTimeout "$STEP_TIMEOUT_MINUTES" \
    --arg maxCost "$MAX_COST_USD" --arg estCost "$APPROVED_COST" --arg approvedMax "$APPROVED_MAX_COST" \
    --arg record "$APPROVAL_RECORD_REL" --arg recordSha "$APPROVAL_SHA256" --arg recordCommit "$APPROVAL_COMMIT" \
    --arg main "$MAIN_CLASS" --arg hadoopRun "$HADOOP_RUN_DIR" --arg hadoopFormat "$HADOOP_FORMAT" \
    --arg resolutionRun "$RESOLUTION_RUN_DIR" --arg configForm "$CONFIG_ARG_FORM" \
    --argjson inputs "$INPUT_OBJECTS_JSON" --arg output "$RUN_URI" --arg runId "$RUN_ID" \
    --arg manifest "$EVIDENCE_ABS/${MANIFEST_NAME}" --arg manifestSha "$manifest_sha" \
    --argjson countersCopied "$COUNTERS_COPIED" --arg finalState "$STATE" \
    --argjson elapsed "$((SECONDS - START))" --arg scriptSha "$script_sha" \
    --arg scriptCommit "$script_commit" --argjson scriptClean "$script_clean" \
    --arg startedUtc "$STARTED_UTC" --arg finishedUtc "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
    '{environment:$env, account:$account, region:$region, clusterId:$cluster, emrRelease:$release,
      instanceType:$type, maxInstances:$inst, maxMinutes:$minutes, stepTimeoutMinutes:$stepTimeout,
      maxCostUsd:$maxCost, recordEstimatedCostUsd:$estCost, recordMaxCostUsd:$approvedMax,
      approvalRecord:{path:$record, sha256:$recordSha, commit:$recordCommit},
      mainClass:$main, hadoopRunDir:$hadoopRun, hadoopFormat:$hadoopFormat,
      resolutionRunDir:$resolutionRun, configArgForm:$configForm, inputObjects:$inputs,
      outputRunUri:$output, sparkRunId:$runId,
      runManifest:{localPath:$manifest, sha256:$manifestSha}, countersCopied:$countersCopied,
      finalClusterStateAtPoll:$finalState, elapsedSeconds:$elapsed,
      script:{path:"scripts/run-bounded-spark.sh", sha256:$scriptSha, commit:$scriptCommit, unchangedFromHead:$scriptClean},
      startedUtc:$startedUtc, finishedUtc:$finishedUtc}' >"$EVIDENCE_ABS/run-summary.json"
}

execute_run() {
  if ((${#MISSING[@]} > 0)); then
    die "unset environment variables: ${MISSING[*]}"
  fi
  check_approval_path
  check_approval_record
  local tool
  for tool in aws jq git shasum; do
    command -v "$tool" >/dev/null 2>&1 || die "$tool not found"
  done
  prepare_evidence_dir
  STARTED_UTC="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  print_plan "EXECUTE (record ${APPROVAL_RECORD_REL}; estimated-cost-usd=${APPROVED_COST} <= max-cost-usd=${MAX_COST_USD} <= approved ${APPROVED_MAX_COST})" >"$EVIDENCE_ABS/plan.txt"
  cat "$EVIDENCE_ABS/plan.txt"
  printf '%s\n' "$STEPS_JSON" >"$STEPS_FILE"
  jq empty "$STEPS_FILE" || die "generated step JSON is invalid"

  echo "-- read-only checks"
  check_caller_account
  check_inputs
  check_output_root_empty

  trap cleanup EXIT
  trap 'exit 130' INT TERM
  echo "-- creating cluster (auto-terminates when its steps end)"
  create_cluster
  START=$SECONDS
  echo "-- polling (wall-clock bound ${MAX_MINUTES} min; step timeout ${STEP_TIMEOUT_MINUTES} min)"
  poll_cluster
  handle_bound_exceeded

  verify_steps
  echo "-- verifying outputs (read-only) and copying the run manifest"
  locate_run_dir
  copy_back
  write_summary

  local final
  final="$(aws emr describe-cluster --region "$REGION" --cluster-id "$CLUSTER_ID" --query 'Cluster.Status.State' --output text)"
  [[ "$final" == "TERMINATED" || "$final" == "TERMINATED_WITH_ERRORS" ]] || die "cluster ${CLUSTER_ID} state is ${final}, expected terminated"
  echo "OK: run ${RUN_ID}; output ${RUN_URI}; evidence ${EVIDENCE_ABS}; cluster ${CLUSTER_ID} ${final}"
}

main() {
  parse_args "$@"
  validate_args
  build_plan
  if ((EXECUTE == 0)); then
    if [[ -n "$APPROVAL_RECORD" ]]; then
      check_approval_path
      if [[ -e "$APPROVAL_RECORD_ABS" || -L "$APPROVAL_RECORD_ABS" ]]; then
        check_approval_record
        echo "approval record OK (local checks only): estimated-cost-usd=${APPROVED_COST} max-cost-usd=${APPROVED_MAX_COST}"
      else
        echo "approval record ${APPROVAL_RECORD_REL} does not exist: --execute would be refused"
      fi
    fi
    if [[ -e "$EVIDENCE_ABS" ]]; then
      echo "evidence directory ${EVIDENCE_ABS} exists: --execute would be refused"
    fi
    print_plan "DRY RUN (no AWS call made; --execute needs --approval-record ${APPROVAL_RECORD_REL})"
    return 0
  fi
  execute_run
}

# Sourcing the file (the local regression test does) defines the functions without running.
if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
