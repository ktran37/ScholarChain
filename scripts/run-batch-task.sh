#!/usr/bin/env bash
# run-batch-task.sh - run ONE bounded one-off Fargate task of a batch family (loader, embedding,
# entity-resolution) through the Terraform-defined batch-task state machine, and wait for it
# (owner: infra-engineer). The BOUND IS SERVER-SIDE (P12-R3-04): the state machine stops the task
# at --max-minutes whether or not this script is still running (modules/batch-runner). This is the
# script step that uses the deployment role's states:StartExecution and states:DescribeExecution
# on that state machine; the role has no ecs:RunTask, ecs:StopTask or iam:PassRole.
#
# Usage:
#   scripts/run-batch-task.sh --env course --family loader|embedding|entity-resolution \
#     --command-json '["java","-cp","/app/batch.jar","<main class>","<arg>"]' \
#     [--max-minutes 30] [--deployer-profile <AWS CLI profile>] [--report-dir <dir>] \
#     [--approval-record docs/agent-runs/<phase>/human-gate-batch-<...>.md --execute]
#
# DRY RUN BY DEFAULT: without --execute it checks the inputs, reads the Terraform outputs (local
# state, no AWS call) and prints the exact execution input, its command-sha256 and the task
# definition that a record must quote; nothing runs.
#
# With --execute, in order:
#   1. checks the approval record (keys below, each exactly once): environment; task-definition
#      equal to the family's CURRENT Terraform task definition (family and revision, so a record is
#      for one image); command-sha256 equal to the sha256 of the compact command JSON (jq -c);
#      --max-minutes not above the approved max-minutes nor the server bound; attempt 1..99;
#      estimated-cost-usd <= max-cost-usd;
#   2. `aws stepfunctions start-execution` with the name <family>-a<attempt>-<record sha256, 40
#      hex>. A Standard execution name cannot be reused for 90 days after it closes, so a record
#      starts at most one task; a retry needs a new record (for example attempt: 2). The same name
#      and input while the execution runs returns that execution (the script re-attaches);
#   3. polls `aws stepfunctions describe-execution` every 30 s. It stops waiting after the bound
#      plus the state machine's margin (a poll count, not the server bound). On INT or TERM, or if
#      this shell dies, nothing is lost: the execution keeps running and stops the task at its bound;
#   4. SUCCEEDED (exit code 0) or fail with the execution's error and cause; writes batch-task.json
#      (family, task definition, command, command-sha256, execution, status, record).
# The task's own logs go to its CloudWatch log group (/scholarchain-course/<family>).
#
# Credentials: both calls are AWS CLI calls that the deployment role may make; pass
# --deployer-profile <profile that assumes terraform output deployer_role_arn> (or run with the
# caller's own credentials). No Terraform runs here.
#
# Approval record keys (human-written, git-tracked docs/agent-runs/**/human-gate*.md):
#   approval: batch-task
#   environment: course
#   task-definition: <family>:<revision>   (the dry run prints it, e.g. scholarchain-course-loader:3)
#   command-sha256: <64 hex>               (the dry run prints it)
#   attempt: <1..99>
#   max-minutes: <n>
#   estimated-cost-usd: <n>
#   max-cost-usd: <n>
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

readonly FAMILIES=("loader" "embedding" "entity-resolution")
readonly POLL_SECONDS=30

ENVIRONMENT=""
FAMILY=""
COMMAND_JSON=""
MAX_MINUTES=30
RECORD=""
REPORT_DIR=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --family) FAMILY="${2:-}"; shift 2 ;;
    --command-json) COMMAND_JSON="${2:-}"; shift 2 ;;
    --max-minutes) MAX_MINUTES="${2:-}"; shift 2 ;;
    --deployer-profile) set_deployer_profile "${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_env "$ENVIRONMENT"
require_tools terraform jq
contains "$FAMILY" "${FAMILIES[@]}" || die "--family must be one of: ${FAMILIES[*]}"
[[ "$MAX_MINUTES" =~ ^[1-9][0-9]{0,2}$ ]] || die "--max-minutes must be a whole number of minutes"
[[ -n "$COMMAND_JSON" ]] || die "--command-json is required (a JSON array of strings: the container command)"
jq -e 'type == "array" and length >= 1 and length <= 64
  and all(type == "string" and length >= 1 and length <= 1024 and (explode | all(. >= 32 and . != 127)))' \
  <<<"$COMMAND_JSON" >/dev/null 2>&1 ||
  die "--command-json must be a JSON array of 1..64 non-empty strings (at most 1024 characters, no control characters)"
COMMAND_COMPACT="$(jq -c . <<<"$COMMAND_JSON")"
COMMAND_SHA="$(printf '%s' "$COMMAND_COMPACT" | shasum -a 256 | cut -c1-64)"
ROOT="$(tf_root "$ENVIRONMENT")"
REGION="$(tf_output "$ROOT" region | jq -r .)" || die "no Terraform outputs: nothing is deployed"
STATE_MACHINE="$(tf_output "$ROOT" batch_task_state_machine_arn | jq -r .)"
[[ "$STATE_MACHINE" =~ ^arn:aws[a-z-]*:states:[a-z0-9-]+:[0-9]{12}:stateMachine:[A-Za-z0-9_-]+$ ]] ||
  die "no batch-task state machine in the Terraform outputs (got '${STATE_MACHINE}')"
SERVER_MAX_SECONDS="$(tf_output "$ROOT" batch_task_bounds | jq -r '.max_task_seconds')"
MARGIN_SECONDS="$(tf_output "$ROOT" batch_task_bounds | jq -r '.execution_timeout_seconds - .max_task_seconds')"
[[ "$SERVER_MAX_SECONDS" =~ ^[0-9]+$ && "$MARGIN_SECONDS" =~ ^[0-9]+$ ]] || die "no batch-task bounds in the Terraform outputs"
MAX_SECONDS=$((MAX_MINUTES * 60))
((MAX_SECONDS <= SERVER_MAX_SECONDS)) || die "--max-minutes ${MAX_MINUTES} exceeds the server bound of $((SERVER_MAX_SECONDS / 60)) min"
TASK_DEF="$(tf_output "$ROOT" batch_task_definition_arns | jq -r --arg f "$FAMILY" '.[$f] // empty')"
[[ "$TASK_DEF" =~ :task-definition/[A-Za-z0-9_-]+:[0-9]+$ ]] || die "no task definition for ${FAMILY} in the Terraform outputs"
TASK_DEF_NAME="${TASK_DEF##*/}"
INPUT="$(jq -cn --arg f "$FAMILY" --arg td "$TASK_DEF" --argjson c "$COMMAND_COMPACT" --argjson s "$MAX_SECONDS" \
  '{family: $f, taskDefinition: $td, command: $c, maxSeconds: $s}')"
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/batch-tasks/${ENVIRONMENT}-${FAMILY}-$(date -u +%Y%m%dT%H%M%SZ)"
ok "family ${FAMILY}; task definition ${TASK_DEF_NAME}; bound ${MAX_MINUTES} min (server-side, at most $((SERVER_MAX_SECONDS / 60)) min)"

echo "batch-task execution:"
echo "  state machine    : ${STATE_MACHINE##*:}"
echo "  task definition  : ${TASK_DEF_NAME} (image, roles, CPU, memory and network from Terraform; not overridden)"
echo "  input            : ${INPUT}"
echo "  record lines     : task-definition: ${TASK_DEF_NAME}"
echo "                     command-sha256: ${COMMAND_SHA}"

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing was started (no AWS call). Pass --approval-record and --execute to run it."
  exit 0
fi

step "check approval record"
require_tools aws timeout
check_record_file "$RECORD"
[[ "$(record_value "$SC_RECORD_CANON" approval)" == "batch-task" ]] || die "record lacks 'approval: batch-task'"
[[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs from --env"
[[ "$(record_value "$SC_RECORD_CANON" task-definition)" == "$TASK_DEF_NAME" ]] ||
  die "record task-definition differs from the current ${TASK_DEF_NAME} (a record approves one family and revision)"
[[ "$(record_value "$SC_RECORD_CANON" command-sha256)" == "$COMMAND_SHA" ]] ||
  die "record command-sha256 differs from the sha256 of --command-json (${COMMAND_SHA})"
ATTEMPT="$(record_value "$SC_RECORD_CANON" attempt)"
[[ "$ATTEMPT" =~ ^[1-9][0-9]?$ ]] || die "record attempt must be 1..99"
APPROVED_MINUTES="$(record_value "$SC_RECORD_CANON" max-minutes)"
[[ "$APPROVED_MINUTES" =~ ^[1-9][0-9]*$ ]] || die "record max-minutes must be a positive integer"
((MAX_MINUTES <= APPROVED_MINUTES)) || die "--max-minutes ${MAX_MINUTES} exceeds the approved ${APPROVED_MINUTES}"
EST="$(record_value "$SC_RECORD_CANON" estimated-cost-usd)"
MAX="$(record_value "$SC_RECORD_CANON" max-cost-usd)"
[[ "$EST" =~ ^[0-9]+(\.[0-9]{1,2})?$ && "$MAX" =~ ^[0-9]+(\.[0-9]{1,2})?$ ]] || die "cost values must be numeric"
awk -v a="$EST" -v b="$MAX" 'BEGIN { exit !(a + 0 <= b + 0) }' || die "estimated-cost-usd ${EST} exceeds max-cost-usd ${MAX}"
RECORD_SHA="$(sha256_of "$SC_RECORD_CANON")"
NAME="${FAMILY}-a${ATTEMPT}-${RECORD_SHA:0:40}"
ok "approval record ${SC_RECORD_CANON}; execution name ${NAME}"

mkdir -p "$REPORT_DIR"
printf '%s\n' "$INPUT" >"${REPORT_DIR}/input.json"

EXEC_ARN=""
# INT/TERM: this script only waits. The execution keeps running and stops the task at its bound.
on_signal() {
  echo "::note:: interrupted: ${EXEC_ARN:-the execution} keeps running; the state machine stops the task at its server-side bound (${MAX_MINUTES} min). Check it with: aws stepfunctions describe-execution --execution-arn ${EXEC_ARN:-<arn>}" >&2
  exit 130
}
trap on_signal INT TERM

step "aws stepfunctions start-execution (${FAMILY})"
set +e
start_out="$(awsd stepfunctions start-execution --region "$REGION" --state-machine-arn "$STATE_MACHINE" \
  --name "$NAME" --input "file://${REPORT_DIR}/input.json" --query executionArn --output text 2>&1)"
rc=$?
set -e
if ((rc != 0)); then
  printf '%s\n' "$start_out" >&2
  [[ "$start_out" != *ExecutionAlreadyExists* ]] ||
    die "this record already started execution ${NAME} (a record runs one task); write a new record (for example attempt: $((ATTEMPT + 1)))"
  die "start-execution failed"
fi
EXEC_ARN="$start_out"
[[ "$EXEC_ARN" =~ ^arn:aws[a-z-]*:states:[a-z0-9-]+:[0-9]{12}:execution:[A-Za-z0-9_-]+:${NAME}$ ]] ||
  die "start-execution returned no execution ARN (got '${EXEC_ARN}')"
ok "execution ${EXEC_ARN##*:} started"

# Client wait bound: the server bound plus the state machine's margin, as a poll count.
MAX_POLLS=$(((MAX_SECONDS + MARGIN_SECONDS + POLL_SECONDS - 1) / POLL_SECONDS))
step "wait for the execution (server-side bound ${MAX_MINUTES} min; polling every ${POLL_SECONDS} s, at most ${MAX_POLLS} polls)"
STATUS=""
polls=0
while true; do
  STATUS="$(awsd stepfunctions describe-execution --region "$REGION" --execution-arn "$EXEC_ARN" \
    --query status --output text)" || die "describe-execution failed; the execution still runs and stops the task at its bound"
  polls=$((polls + 1))
  echo "  $(date -u +%H:%M:%S)Z status=${STATUS} poll=${polls}/${MAX_POLLS}"
  [[ "$STATUS" == "RUNNING" ]] || break
  ((polls < MAX_POLLS)) ||
    die "the execution is still RUNNING after ${MAX_POLLS} polls; stopped waiting (its own timeout ends it; check it with describe-execution)"
  sleep "$POLL_SECONDS"
done

DETAIL="$(awsd stepfunctions describe-execution --region "$REGION" --execution-arn "$EXEC_ARN" --output json)" ||
  die "describe-execution failed after the execution ended (${STATUS})"
jq -n --arg env "$ENVIRONMENT" --arg family "$FAMILY" --arg td "$TASK_DEF" --argjson command "$COMMAND_COMPACT" \
  --arg csha "$COMMAND_SHA" --arg exec "$EXEC_ARN" --arg status "$STATUS" --argjson detail "$DETAIL" \
  --arg record "${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}" --argjson max "$MAX_SECONDS" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  '{environment:$env, family:$family, taskDefinition:$td, command:$command, commandSha256:$csha, executionArn:$exec,
    status:$status, maxSeconds:$max, output:(($detail.output // "null") | fromjson? // null),
    error:($detail.error // null), cause:($detail.cause // null), approvalRecord:$record, finishedAt:$at}' \
  >"${REPORT_DIR}/batch-task.json"
[[ "$STATUS" == "SUCCEEDED" ]] ||
  die "execution ${STATUS}: $(jq -r '[.error // "", .cause // ""] | join(": ")' <<<"$DETAIL"); report ${REPORT_DIR}/batch-task.json"
ok "task finished with exit code 0; report ${REPORT_DIR}/batch-task.json"
