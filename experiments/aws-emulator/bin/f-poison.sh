#!/usr/bin/env bash
# f-poison.sh - Stage 3, Experiment F rehearsal: one poison message to the DLQ and back
# (BONUS-EMU-WO-01 item 7). THE HUMAN RUNS THIS (rail R7).
#
#   experiments/aws-emulator/bin/f-poison.sh --target emulator --endpoint-url <url> --region <r> \
#     --queue-url <url> --dlq-url <url> --queue-arn <arn> --dlq-arn <arn> [--max-seconds 180] \
#     [--allow-nonempty] [--send-as-role <submitter role ARN>] [--as-role <worker role ARN>]
#
# Identity per step (review R2 finding N2; identity.json records each one with policyNamed):
#   send (step 2)            --send-as-role: the submitter role (Stage 1 output
#                            embedding_submitter_role_arn), the only principal the job-queue policy
#                            lets SendMessage (modules/embedding-worker/main.tf:193-199)
#   receive-delete (3, 4, 6) --as-role: the worker role (embedding_worker_role_arn), the only
#                            principal the queue policies let receive and delete (:201-207, :220-226)
#   queue-attributes (1, 3)  always the emulator caller, explicitly: GetQueueAttributes is not
#                            restricted by the queue policies, and the worker role has no
#                            GetQueueAttributes grant on AWS (its policy grants the consume actions only)
#   move-task (5)            always the emulator caller (the operator)
# A step without its role runs as the emulator caller and is labelled policyNamed false (it
# bypasses the queue policy). Each role's temporary credentials are held in memory and set for its
# own calls only; they are cleared after every call, so one role's credentials never sign another
# step's call. An assume that fails, returns no credentials or returns another caller stops the
# run at assume-role-<step> (no fallback).
#
# Every exit after the run started (review R1 finding 3) writes result.json (status COMPLETED or
# FAILED, the failed step, the CLI error code, and the HTTP status where the code implies it:
# NotImplemented = 501, fidelity.html), counters.json and SHA256SUMS, through an EXIT trap, so a
# failed or 501 run is kept and labelled, never dropped.
#
# Steps (each call's raw output is kept; a 501 or any other error is recorded, never hidden):
#   1. read the job queue's RedrivePolicy and VisibilityTimeout (course: maxReceiveCount 3,
#      modules/embedding-worker/main.tf:153-163; the Stage 1 root sets the visibility timeout,
#      default 10 s); refuse if the job queue or the DLQ is not empty (unless --allow-nonempty)
#   2. send ONE malformed message (truncated JSON with the embedding-job-v1 attribute)
#   3. receive it again and again WITHOUT deleting it; record each receive time and
#      ApproximateReceiveCount; after each receive wait for the visibility timeout to pass; check
#      the DLQ depth after each attempt. On AWS a standard queue moves a message to the DLQ once
#      its receive count exceeds maxReceiveCount, so 3 receives are expected, then the DLQ
#   4. confirm the message in the DLQ by MessageId (receive with visibility timeout 0: it stays
#      visible)
#   5. redrive: StartMessageMoveTask from the DLQ to the job queue (its source), poll
#      ListMessageMoveTasks until COMPLETED or FAILED, then check that the message is back
#   6. clean up: receive it from the job queue and delete it, so the queue is empty for the next
#      run (emulator data only)
# Bound: --max-seconds (30..900, default 180) for steps 3-5 together.
#
# Raw results: results/<UTC>/f-poison/ (or $SC_EXPERIMENT_OUTPUT_DIR/f-poison): provenance.json
# preflight.json identity.json params.json calls.jsonl errors.log timeline.csv result.json
# counters.json SHA256SUMS
# timeline.csv columns: utc,epoch,event,message_id,receive_count,detail
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"

TARGET="" ENDPOINT="" REGION="" QUEUE="" DLQ="" QARN="" DARN="" MAXS=180 ALLOW_NONEMPTY=0 AS_ROLE="" SEND_ROLE=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --target) emu_need_value "$@"; TARGET="$2"; shift 2 ;;
    --as-role) emu_need_value "$@"; AS_ROLE="$2"; shift 2 ;;
    --send-as-role) emu_need_value "$@"; SEND_ROLE="$2"; shift 2 ;;
    --endpoint-url) emu_need_value "$@"; ENDPOINT="$2"; shift 2 ;;
    --region) emu_need_value "$@"; REGION="$2"; shift 2 ;;
    --queue-url) emu_need_value "$@"; QUEUE="$2"; shift 2 ;;
    --dlq-url) emu_need_value "$@"; DLQ="$2"; shift 2 ;;
    --queue-arn) emu_need_value "$@"; QARN="$2"; shift 2 ;;
    --dlq-arn) emu_need_value "$@"; DARN="$2"; shift 2 ;;
    --max-seconds) emu_need_value "$@"; MAXS="$2"; shift 2 ;;
    --allow-nonempty) ALLOW_NONEMPTY=1; shift ;;
    -h | --help) sed -n '2,8p' "${BASH_SOURCE[0]}"; exit 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done

emu_check_target "$TARGET"
[[ -n "$ENDPOINT" ]] || emu_usage_error "--endpoint-url is required"
[[ -n "$REGION" ]] || emu_usage_error "--region is required"
emu_is_uint "$MAXS" && ((10#$MAXS >= 30 && 10#$MAXS <= 900)) || emu_usage_error "--max-seconds must be 30..900"
MAXS=$((10#$MAXS))
emu_check_endpoint_arg "$ENDPOINT"
[[ "$REGION" == "${AWS_REGION:-}" ]] || emu_usage_error "--region must equal AWS_REGION"
emu_check_queue_url --queue-url "$QUEUE"
emu_check_queue_url --dlq-url "$DLQ"
for a in "$QARN" "$DARN"; do
  [[ "$a" =~ ^arn:aws:sqs:[a-z0-9-]+:000000000000:[A-Za-z0-9_-]{1,80}$ ]] ||
    emu_usage_error "--queue-arn and --dlq-arn must be SQS ARNs of account 000000000000"
done
[[ -z "$AS_ROLE" ]] || emu_check_role_arg "$AS_ROLE" --as-role
[[ -z "$SEND_ROLE" ]] || emu_check_role_arg "$SEND_ROLE" --send-as-role
emu_require_tools aws jq curl

# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RES="$(emu_out_dir f-poison run)" || exit 2

# ---- result on every exit path from here on (finding 3)
STATUS="STARTED" FAILED_STEP="" FAILED_CODE=""
MID="" MRC="" receives=0 in_dlq=0 dlq_mid="" move_status="NOT RUN" back=0 ERRS=""
write_result() {
  [[ -f "$RES/result.json" ]] && return 0
  local http=""
  [[ "$FAILED_CODE" == "NotImplemented" ]] && http="501"
  jq -n --arg status "$STATUS" --arg step "$FAILED_STEP" --arg code "$FAILED_CODE" --arg http "$http" \
    --arg mid "$MID" --argjson rec "$receives" --argjson dlq "$in_dlq" --arg dmid "${dlq_mid:-}" --arg mrc "$MRC" \
    --arg move "$move_status" --argjson back "$back" --arg errs "$ERRS" '
    {schema: "aws-emulator-f-result-v1",
     status: (if $status == "COMPLETED" then "COMPLETED" else "FAILED" end),
     failedStep: (if $status == "COMPLETED" then null else $step end),
     errorCode: (if $code == "" then null else $code end),
     httpStatus: (if $http == "" then null else $http end),
     httpStatusSource: "implied by the CLI error code (NotImplemented = HTTP 501, fidelity.html); the AWS CLI does not print the status",
     messageId: $mid, receivesBeforeDlq: $rec, reachedDlq: ($dlq == 1),
     sameMessageIdInDlq: ($dmid == $mid and $mid != ""), maxReceiveCount: $mrc, moveTaskStatus: $move,
     backInSourceQueue: ($back == 1), errorCodes: ($errs | split(" ") | map(select(. != ""))),
     notImplemented501: (($errs + " " + $code) | test("NotImplemented")),
     expectedOnAws: {receivesBeforeDlq: 3, source: "modules/embedding-worker/main.tf:159-162 maxReceiveCount 3; SQS redrive semantics; real behaviour pending Phase 15 Experiment F"}}' \
    >"$RES/result.json"
}
finish() {
  local rc=$?
  if [[ "$STATUS" != "COMPLETED" && -z "$FAILED_STEP" ]]; then FAILED_STEP="unexpected exit ${rc}"; fi
  write_result
  [[ -f "$RES/counters.json" ]] || emu_write_counters "$RES"
  [[ -f "$RES/SHA256SUMS" ]] || emu_write_checksums "$RES"
}
trap finish EXIT
# f_fail <step> <exit code> <message>: label the run FAILED at <step> and exit (the trap writes the records).
f_fail() {
  FAILED_STEP="$1"
  [[ -n "$FAILED_CODE" ]] || FAILED_CODE="${EMU_LAST_ERROR_CODE:-}"
  printf 'FAILED at %s: %s\n' "$1" "$3" >&2
  exit "$2"
}

emu_write_provenance "$RES" f-poison
emu_preflight_record "$RES/preflight.json"
: >"$RES/calls.jsonl"
: >"$RES/errors.log"
printf 'utc,epoch,event,message_id,receive_count,detail\n' >"$RES/timeline.csv"
ev() { printf '%s,%s,%s,%s,%s,%s\n' "$(emu_utc)" "$(emu_epoch)" "$1" "${2:-}" "${3:-}" "${4:-}" >>"$RES/timeline.csv"; }
last() { tail -1 "$RES/calls.jsonl"; }
note_err() { [[ -n "${EMU_LAST_ERROR_CODE:-}" ]] && ERRS="${ERRS}${ERRS:+ }$1:${EMU_LAST_ERROR_CODE}"; }
lines() { wc -l <"$RES/calls.jsonl" | tr -d ' '; }

# ---- identities per step (finding N2)
S_KEY="" S_SECRET="" S_TOKEN="" W_KEY="" W_SECRET="" W_TOKEN=""
unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN
# assume_slot <send|consume> <role or empty> <kind>: prints the step's identity entry (JSON).
assume_slot() {
  local slot="$1" role="$2" kind="$3"
  if [[ -z "$role" ]]; then
    SLOT_ENTRY="$(emu_identity_entry emulator-user "" "${EMU_CALLER_ARN:-}" "" "$kind")"
    return 0
  fi
  if ! emu_assume "$RES" "$role" "emu-f-${slot}" "assume-role-${slot}.err"; then
    FAILED_CODE="$EMU_A_CODE"
    jq -n --arg r "$role" --arg s "$slot" --arg code "$EMU_A_CODE" --arg c "${EMU_A_CALLER:-}" \
      '{schema: "aws-emulator-identity-v1", mode: "assume-failed", step: $s, roleArn: $r, errorCode: $code,
        callerSeen: (if $c == "" then null else $c end),
        note: "nothing was sent with any identity (no fallback to the emulator caller)"}' >"$RES/identity.json"
    f_fail "assume-role-${slot}" 4 "could not assume ${role} (${EMU_A_CODE}); nothing was sent"
  fi
  SLOT_ENTRY="$(emu_identity_entry assumed-role "$role" "$EMU_A_CALLER" "$EMU_A_EXP" "$kind")"
  if [[ "$slot" == send ]]; then
    S_KEY="$EMU_A_KEY" S_SECRET="$EMU_A_SECRET" S_TOKEN="$EMU_A_TOKEN"
  else
    W_KEY="$EMU_A_KEY" W_SECRET="$EMU_A_SECRET" W_TOKEN="$EMU_A_TOKEN"
  fi
  EMU_A_KEY="" EMU_A_SECRET="" EMU_A_TOKEN=""
}
assume_slot send "$SEND_ROLE" submitter
SEND_ENTRY="$SLOT_ENTRY"
assume_slot consume "$AS_ROLE" worker
CONSUME_ENTRY="$SLOT_ENTRY"
ATTR_ENTRY="$(EMU_NONE_NOTE="GetQueueAttributes runs as the emulator caller on purpose: the queue policies do not restrict it, and the worker role has no GetQueueAttributes grant on AWS (modules/embedding-worker/main.tf:281, ConsumeEmbeddingJobs grants the consume actions only). On AWS the reader needs its own IAM grant." \
  emu_identity_entry emulator-user "" "${EMU_CALLER_ARN:-}" "" none)"
MOVE_ENTRY="$(EMU_NONE_NOTE="StartMessageMoveTask and ListMessageMoveTasks run as the emulator caller (the operator). The queue policies do not deny them; on AWS the operator needs IAM grants for the move task, and whether the move's sends into the job queue are checked against its SendMessage-only-to-the-submitter policy is not verified here." \
  emu_identity_entry emulator-user "" "${EMU_CALLER_ARN:-}" "" none)"
jq -n --argjson a "$ATTR_ENTRY" --argjson s "$SEND_ENTRY" --argjson c "$CONSUME_ENTRY" --argjson m "$MOVE_ENTRY" \
  '{schema: "aws-emulator-identity-v1", mode: "per-step",
    steps: {"queue-attributes": $a, "send": $s, "receive-delete": $c, "move-task": $m}}' >"$RES/identity.json"
emu_say "identities: send $(jq -r '.steps.send | .identity + " " + (.roleArn // "") + " (policyNamed " + (.policyNamed | tostring) + ")"' "$RES/identity.json"); receive-delete $(jq -r '.steps["receive-delete"] | .identity + " " + (.roleArn // "") + " (policyNamed " + (.policyNamed | tostring) + ")"' "$RES/identity.json"); attributes and move task: emulator caller"

# as_id <send|consume|operator> <command...>: run ONE command with that step's identity. The
# credential variables are cleared before and after, so nothing carries over to the next call.
as_id() {
  local slot="$1" rc
  shift
  unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN
  if [[ "$slot" == send && -n "$S_KEY" ]]; then
    export AWS_ACCESS_KEY_ID="$S_KEY" AWS_SECRET_ACCESS_KEY="$S_SECRET" AWS_SESSION_TOKEN="$S_TOKEN"
  elif [[ "$slot" == consume && -n "$W_KEY" ]]; then
    export AWS_ACCESS_KEY_ID="$W_KEY" AWS_SECRET_ACCESS_KEY="$W_SECRET" AWS_SESSION_TOKEN="$W_TOKEN"
  fi
  "$@"
  rc=$?
  unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN
  return "$rc"
}

# ---- 1. queue settings and emptiness (operator identity)
b="$(lines)"
if ! as_id operator emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$QUEUE" --attribute-names All || (($(lines) <= b)); then
  note_err get-queue-attributes
  f_fail get-queue-attributes 4 "cannot read the job queue attributes (see errors.log)"
fi
qattr="$(last)"
VT="$(printf '%s' "$qattr" | jq -r '.Attributes.VisibilityTimeout // "30"')"
MRC="$(printf '%s' "$qattr" | jq -r '(.Attributes.RedrivePolicy // "{}") | fromjson | .maxReceiveCount // "" | tostring')"
QN="$(printf '%s' "$qattr" | jq -r '((.Attributes.ApproximateNumberOfMessages // "0") | tonumber) + ((.Attributes.ApproximateNumberOfMessagesNotVisible // "0") | tonumber)')"
# Finding 4: the DLQ depth comes only from a line this call appended, never from the job queue's line.
b="$(lines)"
if ! as_id operator emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$DLQ" --attribute-names All || (($(lines) <= b)); then
  note_err dlq-attributes
  ev settings "" "" "VisibilityTimeout=${VT} maxReceiveCount=${MRC:-none} queueDepth=${QN} dlqDepth=unknown (read failed)"
  f_fail dlq-attributes 4 "cannot read the DLQ attributes (see errors.log); F needs the DLQ depth"
fi
DN="$(last | jq -r '((.Attributes.ApproximateNumberOfMessages // "0") | tonumber) + ((.Attributes.ApproximateNumberOfMessagesNotVisible // "0") | tonumber)' 2>/dev/null || echo unknown)"
jq -n --arg q "$QUEUE" --arg d "$DLQ" --arg vt "$VT" --arg mrc "$MRC" --argjson m "$MAXS" \
  '{schema: "aws-emulator-f-poison-v1", queueUrl: $q, dlqUrl: $d, visibilityTimeoutSeconds: $vt,
    maxReceiveCount: $mrc, maxSeconds: $m, expectedOnAws: "moved to the DLQ after maxReceiveCount (3) receives; StartMessageMoveTask returns it to the source queue"}' >"$RES/params.json"
ev settings "" "" "VisibilityTimeout=${VT} maxReceiveCount=${MRC:-none} queueDepth=${QN} dlqDepth=${DN}"
if [[ "$QN" != "0" || "$DN" != "0" ]] && ((ALLOW_NONEMPTY == 0)); then
  # Review R2 finding N3: exit 4 (a step failed after the run started; calls already ran), not 2.
  f_fail precheck-not-empty 4 "the job queue (${QN}) or the DLQ (${DN}) is not empty; run the C consumer first or pass --allow-nonempty"
fi
[[ -n "$MRC" ]] || emu_warn "the job queue has no RedrivePolicy: no DLQ move is expected"

# ---- 2. one malformed message (send identity)
BODY='{"schemaVersion":"embedding-job-v1","jobId":"poison-'"$(emu_rand_hex 4)"'","index":'
as_id send emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs send-message --queue-url "$QUEUE" --message-body "$BODY" \
  --message-attributes '{"schemaVersion":{"DataType":"String","StringValue":"embedding-job-v1"}}' ||
  { note_err send-message; f_fail send-message 4 "send-message failed (see errors.log)"; }
MID="$(last | jq -r '.MessageId // ""')"
ev sent "$MID" "" "malformed body (truncated JSON)"
emu_say "sent poison message ${MID}; visibility timeout ${VT} s, maxReceiveCount ${MRC:-none}"

# ---- 3. receive without deleting until it is in the DLQ
start="$(emu_epoch)"
while (($(emu_epoch) - start < MAXS)); do
  b="$(lines)"
  as_id consume emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs receive-message --queue-url "$QUEUE" --max-number-of-messages 1 \
    --wait-time-seconds 2 --message-system-attribute-names All || note_err receive-message
  if (($(lines) > b)); then
    got="$(last | jq -r --arg id "$MID" '(.Messages // [])[] | select(.MessageId == $id) | .Attributes.ApproximateReceiveCount // "?"')"
    if [[ -n "$got" ]]; then
      receives=$((receives + 1))
      ev received "$MID" "$got" "not deleted"
      emu_say "receive ${receives}: ApproximateReceiveCount ${got} (not deleted)"
    else
      ev receive-empty "" "" ""
    fi
  fi
  b="$(lines)"
  as_id operator emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$DLQ" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible || note_err dlq-depth
  if (($(lines) > b)); then
    d="$(last | jq -r '((.Attributes.ApproximateNumberOfMessages // "0") | tonumber) + ((.Attributes.ApproximateNumberOfMessagesNotVisible // "0") | tonumber)')"
    if [[ "$d" != "0" ]]; then
      in_dlq=1
      ev dlq-depth "" "" "dlqDepth=${d}"
      break
    fi
  fi
  sleep "$((VT + 1))"
done

if ((in_dlq == 1)); then
  # ---- 4. confirm by MessageId (visibility 0: it stays visible in the DLQ)
  b="$(lines)"
  as_id consume emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs receive-message --queue-url "$DLQ" --max-number-of-messages 10 \
    --visibility-timeout 0 --wait-time-seconds 2 --message-system-attribute-names All || note_err dlq-receive
  if (($(lines) > b)); then
    dlq_mid="$(last | jq -r --arg id "$MID" '(.Messages // [])[] | select(.MessageId == $id) | .MessageId')"
    rc_dlq="$(last | jq -r --arg id "$MID" '(.Messages // [])[] | select(.MessageId == $id) | .Attributes.ApproximateReceiveCount // ""')"
    ev in-dlq "$dlq_mid" "${rc_dlq:-}" "$([[ "$dlq_mid" == "$MID" ]] && echo 'same MessageId' || echo 'MessageId not seen')"
  fi
  emu_say "in the DLQ after ${receives} receives (expected on AWS: ${MRC:-3})"
else
  ev dlq-timeout "$MID" "" "not in the DLQ within ${MAXS} s"
  emu_say "the message did not reach the DLQ within ${MAXS} s (recorded)"
fi

# ---- 5. redrive back to the source queue
if ((in_dlq == 1)); then
  b="$(lines)"
  if as_id operator emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs start-message-move-task --source-arn "$DARN" --destination-arn "$QARN"; then
    handle="$(last | jq -r '.TaskHandle // ""')"
    ev move-task-started "" "" "handle recorded in calls.jsonl"
    move_status="STARTED"
    while (($(emu_epoch) - start < MAXS)); do
      sleep 2
      b="$(lines)"
      as_id operator emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs list-message-move-tasks --source-arn "$DARN" || { note_err list-message-move-tasks; break; }
      if (($(lines) > b)); then
        st="$(last | jq -r --arg h "$handle" '((.Results // []) | map(select(.TaskHandle == $h or $h == "")) | first | .Status) // ""')"
        [[ -n "$st" ]] && move_status="$st"
        ev move-task-status "" "" "$move_status"
        [[ "$move_status" == "COMPLETED" || "$move_status" == "FAILED" || "$move_status" == "CANCELLED" ]] && break
      fi
    done
  else
    note_err start-message-move-task
    move_status="ERROR ${EMU_LAST_ERROR_CODE:-unknown}"
    ev move-task-error "" "" "$move_status"
  fi

  # ---- 6. back in the source queue? receive and delete it (cleanup of emulator data)
  if [[ "$move_status" == "COMPLETED" ]]; then
    b="$(lines)"
    as_id consume emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs receive-message --queue-url "$QUEUE" --max-number-of-messages 10 \
      --wait-time-seconds 5 --message-system-attribute-names All || note_err receive-after-redrive
    if (($(lines) > b)); then
      m="$(last | jq -c '(.Messages // []) | map(select(.Body | startswith("{\"schemaVersion\":\"embedding-job-v1\",\"jobId\":\"poison-"))) | first // empty')"
      if [[ -n "$m" ]]; then
        back=1
        ev back-in-source "$(printf '%s' "$m" | jq -r '.MessageId')" "$(printf '%s' "$m" | jq -r '.Attributes.ApproximateReceiveCount // ""')" "redriven"
        if as_id consume emu_aws_to "$RES/calls.jsonl" "$RES/errors.log" sqs delete-message --queue-url "$QUEUE" \
          --receipt-handle "$(printf '%s' "$m" | jq -r '.ReceiptHandle')"; then
          ev deleted "" "" "cleanup"
        else
          note_err delete-message
        fi
      fi
    fi
  fi
fi

# The run went through every step (its outcome fields say what happened); the trap writes
# counters.json and SHA256SUMS after result.json.
STATUS="COMPLETED"
write_result
emu_say "F done: receives before DLQ ${receives}, reached DLQ $([[ $in_dlq == 1 ]] && echo yes || echo no), move task ${move_status}, back $([[ $back == 1 ]] && echo yes || echo no)${ERRS:+, errors: ${ERRS}}. Results ${RES#"${EMU_REPO_ROOT}/"}"
exit 0
