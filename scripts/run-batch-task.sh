#!/usr/bin/env bash
# run-batch-task.sh - run ONE bounded one-off Fargate task of a batch family (loader,
# entity-resolution; embedding is refused: it runs only as the embedding-worker service) through
# the Terraform-defined batch-task state machine, and wait for it
# (owner: infra-engineer). The BOUND IS SERVER-SIDE (P12-R3-04): the state machine stops the task
# at --max-minutes whether or not this script is still running (modules/batch-runner). This is the
# script step that uses the deployment role's states:StartExecution and states:DescribeExecution
# on that state machine; the role has no ecs:RunTask, ecs:StopTask or iam:PassRole.
#
# Usage:
#   scripts/run-batch-task.sh --env course --family loader|entity-resolution \
#     [--args-json '["--snapshot", "<S>", "--run-id", "<R>", ...]'] \
#     [--max-minutes 30] [--deployer-profile <AWS CLI profile>] [--report-dir <dir>] \
#     [--approval-record docs/agent-runs/<phase>/human-gate-batch-<...>.md --execute]
#
# The container command (P13B-B7): the batch image's ENTRYPOINT always runs the fixed dispatcher
# org.scholarchain.services.batch.BatchMain (docker/batch/Dockerfile; no run-time argument can
# become a JVM option), so the command is [<family>, <args>...]: the family from --family (one of
# the allowlist below, which equals BatchMain's), then the --args-json strings (default none; at
# most 63, each 1..1024 characters, no control characters). --command-json is removed. The
# batch-task state machine refuses a command whose first element is not the family.
#
# Per-family arguments (P13B-B7-FOLLOW-02; BatchMain's argument lists from service-engineer's
# P13B-B6 report, modules/services .../batch/BatchMain.scala). Arguments are `--name value` pairs,
# each name at most once; <S> matches ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ (P15-WO-06: the
# P15-WO-01 intersection of the Hadoop export segment, S3Layout and entity resolution; ":" is no
# longer accepted, no Hadoop run can carry it); <R> is a run ID and
# matches ^run-[0-9a-f]{32}$ (P13B-B7-FOLLOW-04: core IdFormat.isRunId, which storage-api S3Layout
# applies to the --run-id of both families, so BatchMain refuses any other value with exit 3,
# CONFIG, only after the task has started); a number is a plain decimal integer (no sign, no
# leading zero) within the range shown. The script checks this BEFORE any AWS call, so a task that
# BatchMain would refuse with exit 2 (USAGE) or, for <R>, exit 3 is never started:
#   loader             --snapshot <S> --run-id <R> [--max-vectors 1..100000] [--vector-cap 1..100000]
#                      [--max-seconds 1..86400]
#                      (<R> is the Spark run whose graph/spark/<S>/<R>/ folder is loaded;
#                      --max-vectors is the per-pass vector budget, --vector-cap the run's total
#                      vector cap, storage rule vector-cap-v1, P15-WO-15/P15-WO-18: summaries
#                      beyond it are withheld and reported, so the load can still complete)
#   entity-resolution  --snapshot <S> --run-id <R> [--max-pairs 1..10000] [--max-seconds 1..86400]
#                      (--max-seconds is further capped by the stop margin below, and must be at
#                      least 495: the run-time floor below)
#                      Firewalled adjudication (P13B-B6-ER-01, EntityResolutionJob): <R> is the
#                      Hadoop run whose Phase 4 JSON-lines export
#                      curated/hadoop/<S>/<R>/phase4-jsonl/ (curated bucket) is read. The bounded
#                      pipeline writes that export: scripts/run-bounded-pipeline.sh passes
#                      PipelineDriver --export-jsonl-root s3://<curated>/curated/hadoop (both
#                      engines, P15-WO-06), and its run-summary.json records the export URI and <R>
#                      (runIds.hadoopRunId). If that export
#                      is absent or does not match its export-manifest.json, or the bundled held-out
#                      firewall does not load, BatchMain exits 6 (REFUSED) with nothing written and
#                      no model call. HELD_OUT gold pairs are skipped by the firewall and never sent
#                      to a model. Call budget: at most min(100, --max-pairs) Anthropic adjudication
#                      calls (the task policies' llm.maxCalls is 100; --max-pairs defaults to 100).
#                      One counted call sends up to 3 HTTP requests (1 + the Anthropic client's
#                      maxRetries 2; P13B-B7-FOLLOW-05, review P13B-R10-01/02: the ER per-call
#                      timeout is derived from the model budget, P13B-B6-REPAIR-02), each with up
#                      to 2048 output tokens: at most calls x 3 x 2048 output tokens (614400 at
#                      100 calls), input tokens on top. Output is create-only under
#                      curated/entity-resolution/<S>/<erRunId>/ with manifest.json written last (a
#                      folder without it is incomplete). Task size (P15-WO-09, P15-WO-39): 4 vCPU /
#                      30 GB ARM Fargate (Terraform), heap 23040 MiB, so the job reads at most
#                      min(2147483639, max heap / 8) = 2147483639 bytes of export; the dry run
#                      prints the size, the input limit and the Fargate cost bound, $0.24132/hour
#                      with the public IPv4 x --max-minutes.
#   embedding          REFUSED as a one-off task: it runs only as the embedding-worker service. The
#                      one-off embedding task role cannot receive from the queue (P13B-B7, review
#                      P13B-R3-04 b), so such a task could only fail (exit 5).
#
# Stop margin (P13B-R8-01): the state machine stops the task (ecs:StopTask) at maxSeconds =
# --max-minutes x 60, counted from RunTask. BatchMain's own --max-seconds (default 3600) must end
# the run first, so that its TIMEOUT (exit 7) writes the batch_run summary with its provenance and
# counters; a StopTask kill writes none. So BatchMain's --max-seconds is kept at least 120 s below
# maxSeconds (container start, BatchMain's StopWaitMs of 10 s for the family thread, closing the
# clients and flushing the log, with room to spare): a larger --max-seconds is refused, and when
# --args-json has none, `--max-seconds <maxSeconds - 120>` is appended to the arguments (so it is
# part of the command and of its command-sha256; the dry run shows it). --max-minutes is therefore
# at least 3 (BatchMain gets at least 60 s). At the default 30 min BatchMain gets 1680 s.
#
# Entity-resolution run-time floor (P13B-B7-FOLLOW-06, P13B-B6-REPAIR-02): BatchMain derives one
# adjudication call's timeout from the model budget, 435 s at the deployed settings
# (requestTimeoutMs 120000, maxRetries 2), and exits 2 (USAGE) after the task has started if its
# --max-seconds is below 495 s (that call plus a 60 s reserve). So an entity-resolution run whose
# BatchMain --max-seconds (the given one, else the appended maxSeconds - 120) is below 495 is
# refused here, before any AWS call: --max-minutes is at least 11 for entity-resolution (BatchMain
# then gets 540 s), and a given --max-seconds is at least 495. The floor holds only for those
# deployed settings and must change with them. The loader has no such floor.
#
# DRY RUN BY DEFAULT: without --execute it checks the inputs, reads the Terraform outputs (local
# state, no AWS call) and prints the exact execution input, its command-sha256 and the task
# definition that a record must quote; nothing runs.
#
# With --execute, in order:
#   1. checks the approval record (keys below, each exactly once): environment; task-definition
#      equal to the family's CURRENT Terraform task definition (family and revision, so a record is
#      for one image); command-sha256 equal to the sha256 of the compact command JSON (jq -c of
#      [<family>, <args>...]);
#      --max-minutes not above the approved max-minutes nor the server bound; attempt 1..99;
#      estimated-cost-usd <= max-cost-usd (so the record binds the family's arguments too);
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
# P13B-R8-01: BatchMain's --max-seconds stays at least this far below the state machine's maxSeconds.
readonly STOP_MARGIN_SECONDS=120
# P13B-B7-FOLLOW-04: the entity-resolution call budget (P13B-B6-ER-01 report): the shipped task
# policies' llm.maxCalls, BatchMain's default --max-pairs, and adjudication's own max_tokens
# (AdjudicationRequests.DefaultMaxOutputTokens, prompts/models/models-v3.md; the deployed cap of
# 16000 does not lift it).
readonly ER_POLICY_MAX_CALLS=100
readonly ER_DEFAULT_MAX_PAIRS=100
readonly ER_MAX_OUTPUT_TOKENS=2048
# P13B-B7-FOLLOW-05 (review P13B-R10-01/02): HTTP requests per counted ER call, 1 + the Anthropic
# client's maxRetries (2); the ER per-call timeout is derived from the model budget (human decision
# of 2026-11-18, P13B-B6-REPAIR-02), so every retry of a counted call can be sent and billed.
readonly ER_HTTP_REQUESTS_PER_CALL=3
# P13B-B7-FOLLOW-06 (P13B-B6-REPAIR-02, ErCallTimeout rule services-er-call-timeout/1): the
# entity-resolution run-time floor. BatchMain derives one counted call's timeout from the model
# budget, (1 + maxRetries) x (requestTimeoutMs + 10000) + sum over the retries of max(20000,
# backoff) + 5000 = 3 x 130000 + 2 x 20000 + 5000 = 435000 ms, and exits 2 (USAGE), after the task
# has started, when its --max-seconds is below that call plus a 60 s reserve: 435 + 60 = 495 s.
# VALID ONLY FOR THE DEPLOYED SETTINGS: SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS 120000 on the
# entity-resolution task (modules/runtime task_model_limits) and maxRetries 2 (the default; the
# task does not set SCHOLARCHAIN_MODELS_MAX_RETRIES). A change to either changes 435 and 495 here
# (and ER_HTTP_REQUESTS_PER_CALL above for maxRetries); nothing ties them mechanically.
readonly ER_CALL_TIMEOUT_SECONDS=435
readonly ER_MIN_BATCH_MAX_SECONDS=495
# The least --max-minutes whose appended --max-seconds (--max-minutes x 60 - STOP_MARGIN_SECONDS)
# reaches the floor: ceil((495 + 120) / 60) = 11 (BatchMain then gets 540 s).
readonly ER_MIN_MAX_MINUTES=$(((ER_MIN_BATCH_MAX_SECONDS + STOP_MARGIN_SECONDS + 59) / 60))
# P15-WO-09 (human decision 2026-11-20, "bigger ER task") and P15-WO-39 (B2 at about 50,000 works):
# the entity-resolution task size, for the dry run and the record's cost lines. The task definition
# sets it (Terraform modules/runtime batch_sizes: 4 vCPU / 30 GB since P15-WO-39, was 1 vCPU / 8 GB;
# this script never overrides it); the heap is -XX:MaxRAMPercentage=75.0 of the task memory
# (docker/batch/Dockerfile) and the input limit min(MaxInputBytesCeiling, the JVM's max heap / 8)
# (services EntityResolutionJob.HeapPerInputByte and MaxInputBytesCeiling = Int.MaxValue - 8, rule
# services-er-input-limit/1). test-run-batch-task.sh ties all five to those files.
readonly ER_TASK_CPU_UNITS=4096
readonly ER_TASK_MEMORY_MIB=30720
readonly ER_HEAP_PERCENT=75
readonly ER_HEAP_PER_INPUT_BYTE=8
readonly ER_INPUT_CEILING_BYTES=2147483639
# Public prices in units of $0.00001 (Fargate Linux/ARM us-east-1 per vCPU-hour and per GB-hour,
# public IPv4 per hour; verified 2026-11-20, docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md).
readonly FARGATE_ARM_VCPU_HOUR_E5=3238
readonly FARGATE_ARM_GB_HOUR_E5=356
readonly PUBLIC_IPV4_HOUR_E5=500
usd_e5() { printf '%d.%05d' $(($1 / 100000)) $(($1 % 100000)); }

# check_family_args <family> <compact args JSON> <appended --max-seconds> <--max-minutes>: the
# per-family argument rules (header above; P13B-B7-FOLLOW-02, from P13B-B6 "Main classes and
# arguments"). The spec maps each allowed name to {req: required, id: an identifier value, run: a
# run ID value (P13B-B7-FOLLOW-04)} or {min, max}: an integer range. Messages name the argument or
# its position, never a value. <appended --max-seconds> is the value the stop-margin rule appends
# when the arguments carry none (BATCH_MAX_SECONDS = --max-minutes x 60 - STOP_MARGIN_SECONDS);
# with it, P13B-B7-FOLLOW-06 refuses an entity-resolution run whose BatchMain --max-seconds (the
# given one, else the appended one) is below ER_MIN_BATCH_MAX_SECONDS.
check_family_args() {
  local spec why
  case "$1" in
    loader)
      spec='{"--snapshot":{"req":true,"id":true},"--run-id":{"req":true,"run":true},"--max-vectors":{"min":1,"max":100000},"--vector-cap":{"min":1,"max":100000},"--max-seconds":{"min":1,"max":86400}}'
      ;;
    entity-resolution)
      spec='{"--snapshot":{"req":true,"id":true},"--run-id":{"req":true,"run":true},"--max-pairs":{"min":1,"max":10000},"--max-seconds":{"min":1,"max":86400}}'
      ;;
    embedding)
      die "the embedding family runs only as the embedding-worker service (one worker, concurrency 1); a one-off embedding task cannot receive from the queue (its role may not), so it is refused here (P13B-R3-04 b)"
      ;;
    *) die "no argument rules for family '$1'" ;;
  esac
  why="$(jq -r --argjson s "$spec" '
    . as $a
    | if (length % 2) != 0 then "the arguments must be --name value pairs (an odd number was given)"
      else
        [range(0; length; 2) as $i | {i: ($i + 1), n: $a[$i], v: $a[$i + 1]}] as $p
        | ([$p[] | select(.n as $n | $s | has($n) | not) | .i] | first) as $unknown
        | ([$p[].n] | group_by(.) | map(select(length > 1) | .[0]) | first) as $dup
        | ([$s | to_entries[] | select(.value.req == true) | .key] - [$p[].n] | first) as $missing
        | ([$p[] | select($s[.n].id == true and (.v | test("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$") | not)) | .n] | first) as $badid
        | ([$p[] | select($s[.n].run == true and (.v | test("^run-[0-9a-f]{32}$") | not)) | .n] | first) as $badrun
        | ([$p[] | select($s[.n].min != null and ((.v | test("^[1-9][0-9]{0,8}$") | not)
            or (.v | tonumber) < $s[.n].min or (.v | tonumber) > $s[.n].max)) | .n] | first) as $badint
        | if $unknown != null then "argument \($unknown) is not an allowed name for this family (allowed: \($s | keys_unsorted | join(", ")))"
          elif $dup != null then "\($dup) is given more than once"
          elif $missing != null then "\($missing) is required"
          elif $badid != null then "\($badid) must match ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$"
          elif $badrun != null then "\($badrun) must be a run ID matching ^run-[0-9a-f]{32}$"
          elif $badint != null then "\($badint) must be an integer within \($s[$badint].min)..\($s[$badint].max)"
          else "OK" end
      end' <<<"$2")" || die "cannot check the ${1} arguments"
  [[ "$why" == "OK" ]] || die "--args-json for ${1}: ${why} (BatchMain arguments, see --help)"
  # P13B-B7-FOLLOW-06: the entity-resolution run-time floor (constants above; P13B-B6-REPAIR-02).
  if [[ "$1" == "entity-resolution" ]]; then
    local given effective how
    given="$(jq -r '. as $a | [range(0; length; 2) | select($a[.] == "--max-seconds") | $a[. + 1]] | first // empty' <<<"$2")" ||
      die "cannot read --max-seconds from the ${1} arguments"
    if [[ -n "$given" ]]; then
      effective="$given"
      how="given in --args-json; use --max-seconds ${ER_MIN_BATCH_MAX_SECONDS} or more with --max-minutes ${ER_MIN_MAX_MINUTES} or more"
    else
      effective="$3"
      how="appended: --max-minutes ${4} x 60 - ${STOP_MARGIN_SECONDS} s stop margin; use --max-minutes ${ER_MIN_MAX_MINUTES} or more"
    fi
    ((effective >= ER_MIN_BATCH_MAX_SECONDS)) ||
      die "entity-resolution run-time floor: BatchMain's --max-seconds would be ${effective} s (${how}), below ${ER_MIN_BATCH_MAX_SECONDS} s, one adjudication call's derived timeout of ${ER_CALL_TIMEOUT_SECONDS} s plus a 60 s reserve at the deployed settings (requestTimeoutMs 120000, maxRetries 2), so BatchMain would exit 2 (USAGE) only after the task started (P13B-B6-REPAIR-02)"
  fi
}

ENVIRONMENT=""
FAMILY=""
ARGS_JSON="[]"
MAX_MINUTES=30
RECORD=""
REPORT_DIR=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --family) FAMILY="${2:-}"; shift 2 ;;
    --args-json) ARGS_JSON="${2:-}"; shift 2 ;;
    --command-json) die "--command-json was removed (P13B-B7): the batch image runs the fixed BatchMain dispatcher; pass the family's arguments with --args-json (the command is [<family>, <args>...])" ;;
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
jq -e 'type == "array" and length <= 63
  and all(type == "string" and length >= 1 and length <= 1024 and (explode | all(. >= 32 and . != 127)))' \
  <<<"$ARGS_JSON" >/dev/null 2>&1 ||
  die "--args-json must be a JSON array of 0..63 non-empty strings (at most 1024 characters, no control characters)"
ARGS_COMPACT="$(jq -c . <<<"$ARGS_JSON")"
# P13B-R8-01: the stop margin (header). BatchMain's TIMEOUT must fire before the state machine's StopTask.
MAX_SECONDS=$((MAX_MINUTES * 60))
BATCH_MAX_SECONDS=$((MAX_SECONDS - STOP_MARGIN_SECONDS))
((BATCH_MAX_SECONDS >= 60)) ||
  die "--max-minutes ${MAX_MINUTES} is too short: BatchMain's --max-seconds must stay ${STOP_MARGIN_SECONDS} s below the state machine's bound, so --max-minutes must be at least 3 (P13B-R8-01)"
# P13B-B7-FOLLOW-06: the family rules see the --max-seconds this rule would append.
check_family_args "$FAMILY" "$ARGS_COMPACT" "$BATCH_MAX_SECONDS" "$MAX_MINUTES"
GIVEN_MAX_SECONDS="$(jq -r '. as $a | [range(0; length; 2) | select($a[.] == "--max-seconds") | $a[. + 1]] | first // empty' <<<"$ARGS_COMPACT")" ||
  die "cannot read --max-seconds from the ${FAMILY} arguments"
if [[ -z "$GIVEN_MAX_SECONDS" ]]; then
  ARGS_COMPACT="$(jq -c --arg s "$BATCH_MAX_SECONDS" '. + ["--max-seconds", $s]' <<<"$ARGS_COMPACT")"
  MAX_SECONDS_NOTE="${BATCH_MAX_SECONDS} s (appended: maxSeconds ${MAX_SECONDS} - ${STOP_MARGIN_SECONDS} s stop margin)"
elif ((GIVEN_MAX_SECONDS > BATCH_MAX_SECONDS)); then
  die "--args-json for ${FAMILY}: --max-seconds must be at most ${BATCH_MAX_SECONDS} with --max-minutes ${MAX_MINUTES} (maxSeconds ${MAX_SECONDS} - ${STOP_MARGIN_SECONDS} s stop margin, so BatchMain's TIMEOUT writes its batch_run summary before the state machine stops the task; P13B-R8-01)"
else
  MAX_SECONDS_NOTE="${GIVEN_MAX_SECONDS} s (given; at most maxSeconds ${MAX_SECONDS} - ${STOP_MARGIN_SECONDS} s stop margin)"
fi
# P13B-B7: [<family>, <args>...] for the fixed BatchMain dispatcher.
COMMAND_COMPACT="$(jq -c --arg f "$FAMILY" '[$f] + .' <<<"$ARGS_COMPACT")"
COMMAND_SHA="$(printf '%s' "$COMMAND_COMPACT" | shasum -a 256 | cut -c1-64)"
ROOT="$(tf_root "$ENVIRONMENT")"
REGION="$(tf_output "$ROOT" region | jq -r .)" || die "no Terraform outputs: nothing is deployed"
STATE_MACHINE="$(tf_output "$ROOT" batch_task_state_machine_arn | jq -r .)"
[[ "$STATE_MACHINE" =~ ^arn:aws[a-z-]*:states:[a-z0-9-]+:[0-9]{12}:stateMachine:[A-Za-z0-9_-]+$ ]] ||
  die "no batch-task state machine in the Terraform outputs (got '${STATE_MACHINE}')"
SERVER_MAX_SECONDS="$(tf_output "$ROOT" batch_task_bounds | jq -r '.max_task_seconds')"
MARGIN_SECONDS="$(tf_output "$ROOT" batch_task_bounds | jq -r '.execution_timeout_seconds - .max_task_seconds')"
[[ "$SERVER_MAX_SECONDS" =~ ^[0-9]+$ && "$MARGIN_SECONDS" =~ ^[0-9]+$ ]] || die "no batch-task bounds in the Terraform outputs"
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
echo "  command          : ${COMMAND_COMPACT} (BatchMain family ${FAMILY}, then its arguments)"
echo "  input            : ${INPUT}"
echo "  BatchMain bound  : --max-seconds ${MAX_SECONDS_NOTE}"
echo "  record lines     : task-definition: ${TASK_DEF_NAME}"
echo "                     command-sha256: ${COMMAND_SHA}"
# P13B-B7-FOLLOW-04 (review P13B-R9-01): what an approved entity-resolution execution does and
# its call budget, min(llm.maxCalls 100, --max-pairs; BatchMain's default 100), for the record.
if [[ "$FAMILY" == "entity-resolution" ]]; then
  ER_MAX_PAIRS="$(jq -r --arg d "$ER_DEFAULT_MAX_PAIRS" '. as $a | [range(0; length; 2) | select($a[.] == "--max-pairs") | $a[. + 1]] | first // $d' <<<"$ARGS_COMPACT")" ||
    die "cannot read --max-pairs from the entity-resolution arguments"
  ER_CALLS=$((ER_MAX_PAIRS < ER_POLICY_MAX_CALLS ? ER_MAX_PAIRS : ER_POLICY_MAX_CALLS))
  echo "  ER run-time floor: BatchMain --max-seconds at least ${ER_MIN_BATCH_MAX_SECONDS} s (one call's derived timeout of ${ER_CALL_TIMEOUT_SECONDS} s plus a 60 s reserve at requestTimeoutMs 120000, maxRetries 2; --max-minutes at least ${ER_MIN_MAX_MINUTES}; P13B-B6-REPAIR-02)"
  echo "  ER call budget   : at most ${ER_CALLS} counted Anthropic adjudication calls (min(${ER_POLICY_MAX_CALLS} llm.maxCalls, --max-pairs ${ER_MAX_PAIRS})), up to ${ER_HTTP_REQUESTS_PER_CALL} HTTP requests each (1 + maxRetries), each request with up to ${ER_MAX_OUTPUT_TOKENS} output tokens: at most $((ER_CALLS * ER_HTTP_REQUESTS_PER_CALL * ER_MAX_OUTPUT_TOKENS)) output tokens (${ER_CALLS} x ${ER_HTTP_REQUESTS_PER_CALL} x ${ER_MAX_OUTPUT_TOKENS}), input tokens on top"
  # P15-WO-09: size, input limit and Fargate cost bound (a calculation from public prices; the
  # task is billed per second while it runs, at most --max-minutes because the state machine stops it).
  ER_VCPU_E5=$((FARGATE_ARM_VCPU_HOUR_E5 * ER_TASK_CPU_UNITS / 1024))
  ER_GB_E5=$((FARGATE_ARM_GB_HOUR_E5 * ER_TASK_MEMORY_MIB / 1024))
  ER_HOUR_E5=$((ER_VCPU_E5 + ER_GB_E5))
  ER_HOUR_IP_E5=$((ER_HOUR_E5 + PUBLIC_IPV4_HOUR_E5))
  ER_BOUND_E5=$(((ER_HOUR_IP_E5 * MAX_MINUTES + 59) / 60))
  ER_HEAP_MIB=$((ER_TASK_MEMORY_MIB * ER_HEAP_PERCENT / 100))
  ER_HEAP_DIV=$((ER_HEAP_MIB * 1048576 / ER_HEAP_PER_INPUT_BYTE))
  ER_LIMIT=$((ER_HEAP_DIV < ER_INPUT_CEILING_BYTES ? ER_HEAP_DIV : ER_INPUT_CEILING_BYTES))
  if ((ER_LIMIT == ER_INPUT_CEILING_BYTES)); then ER_LIMIT_BY="the MaxInputBytesCeiling applies"; else ER_LIMIT_BY="max heap / ${ER_HEAP_PER_INPUT_BYTE} applies; the JVM reports a little less than its maximum heap"; fi
  echo "  ER task size     : $((ER_TASK_CPU_UNITS / 1024)) vCPU / $((ER_TASK_MEMORY_MIB / 1024)) GB (${ER_TASK_CPU_UNITS} CPU units, ${ER_TASK_MEMORY_MIB} MiB), ARM64 Fargate, set by Terraform (modules/runtime batch_sizes; P15-WO-09, P15-WO-39), not overridden"
  echo "  ER input limit   : min(${ER_INPUT_CEILING_BYTES}, the JVM's max heap / ${ER_HEAP_PER_INPUT_BYTE}) (services-er-input-limit/1); heap at most ${ER_HEAP_MIB} MiB (-XX:MaxRAMPercentage=${ER_HEAP_PERCENT}.0 of ${ER_TASK_MEMORY_MIB} MiB, docker/batch/Dockerfile), max heap / ${ER_HEAP_PER_INPUT_BYTE} at most ${ER_HEAP_DIV} bytes, so at most ${ER_LIMIT} bytes of export read (${ER_LIMIT_BY}; an estimate, not measured on the task)"
  echo "  ER task cost     : \$$(usd_e5 "$ER_HOUR_E5")/hour ($((ER_TASK_CPU_UNITS / 1024)) x \$$(usd_e5 "$FARGATE_ARM_VCPU_HOUR_E5")/vCPU-hour + $((ER_TASK_MEMORY_MIB / 1024)) x \$$(usd_e5 "$FARGATE_ARM_GB_HOUR_E5")/GB-hour, Fargate ARM, verified 2026-11-20) + public IPv4 \$$(usd_e5 "$PUBLIC_IPV4_HOUR_E5")/hour = \$$(usd_e5 "$ER_HOUR_IP_E5")/hour; at most \$$(usd_e5 "$ER_BOUND_E5") for --max-minutes ${MAX_MINUTES} (a calculation, not a measurement), model tokens on top"
  note "entity-resolution (P13B-B6-ER-01): firewalled adjudication, HELD_OUT gold pairs are skipped and never sent to a model; --run-id is the Hadoop run whose curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/ export is read, and if that export is absent BatchMain exits 6 (REFUSED) with nothing written and no model call; output is create-only under curated/entity-resolution/<snapshot>/<erRunId>/, manifest.json last"
fi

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
  die "record command-sha256 differs from the sha256 of the command [<family>, <args>...] (${COMMAND_SHA})"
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
