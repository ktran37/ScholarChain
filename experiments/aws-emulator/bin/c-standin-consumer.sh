#!/usr/bin/env bash
# c-standin-consumer.sh - Stage 3, Experiment C rehearsal: drain the job queue at a fixed rate
# with a clearly labelled STAND-IN consumer (BONUS-EMU-WO-01 item 6). THE HUMAN RUNS THIS.
#
#   experiments/aws-emulator/bin/c-standin-consumer.sh --target emulator --endpoint-url <url> \
#     --region <r> --queue-url <url> [--rate 5] [--max-messages 1000] [--max-seconds 900] \
#     [--wait-seconds 1] [--empty-receives-to-stop 3] [--as-role <worker role ARN>] \
#     [--visibility-timeout-seconds <n>]
#
# --as-role: sign the receive and delete calls with the worker role (Stage 1 output
# embedding_worker_role_arn), the only principal the queue policy lets consume
# (modules/embedding-worker/main.tf:201-207). Without it the emulator caller consumes, which the
# policy would deny on AWS; identity.json records which identity was used.
# Batch size (review R1 finding 5): a received batch must be deleted well inside the visibility
# timeout, or valid messages reappear, count receives and reach the DLQ. The batch is
# floor(rate x visibility timeout / 2), at least 1 and at most 10, so its last delete comes at most
# half a visibility timeout after the receive. The visibility timeout is read from the queue
# (GetQueueAttributes VisibilityTimeout) unless --visibility-timeout-seconds gives it (needed when
# the identity used may not read queue attributes; the worker role has no GetQueueAttributes grant).
#
# STAND-IN, NOT THE EMBEDDING WORKER: the application cannot target the emulator as built
# (deployed mode refuses every awsEndpoints.* override, DeployedComposition.scala:107-112, used by
# BatchMain.scala:548; stub mode accepts only http://127.0.0.1 or http://localhost,
# LiveClients.scala:108, :140-150), so no embedding, no vector write and no model call happen. The
# stand-in copies the worker's queue contract only: a message that parses as embedding-job-v1 (the
# eight keys, schemaVersion) is deleted; any other message is left on the queue, as the worker
# leaves a failure to return after its visibility timeout (EmbeddingWorker.scala:69-71).
# Fixed rate: at most --rate deletions per second (0.1..50), by a sleep of 1/rate after each one.
# It stops at --max-messages (1..1000), --max-seconds (1..3600) or after --empty-receives-to-stop
# empty receives in a row (1..20).
#
# Raw results: results/<UTC>/c-backlog/consumer/ (or $SC_EXPERIMENT_OUTPUT_DIR/consumer):
#   provenance.json preflight.json identity.json queue-attributes.jsonl params.json consumed.csv
#   receives.jsonl errors.log counters.json SHA256SUMS
# consumed.csv columns: utc,epoch,message_id,job_id,receive_count,valid,action,delete_exit
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"

TARGET="" ENDPOINT="" REGION="" QUEUE="" RATE=5 MAXM=1000 MAXS=900 WAIT=1 EMPTY_STOP=3 AS_ROLE="" VT_ARG=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --target) emu_need_value "$@"; TARGET="$2"; shift 2 ;;
    --as-role) emu_need_value "$@"; AS_ROLE="$2"; shift 2 ;;
    --visibility-timeout-seconds) emu_need_value "$@"; VT_ARG="$2"; shift 2 ;;
    --endpoint-url) emu_need_value "$@"; ENDPOINT="$2"; shift 2 ;;
    --region) emu_need_value "$@"; REGION="$2"; shift 2 ;;
    --queue-url) emu_need_value "$@"; QUEUE="$2"; shift 2 ;;
    --rate) emu_need_value "$@"; RATE="$2"; shift 2 ;;
    --max-messages) emu_need_value "$@"; MAXM="$2"; shift 2 ;;
    --max-seconds) emu_need_value "$@"; MAXS="$2"; shift 2 ;;
    --wait-seconds) emu_need_value "$@"; WAIT="$2"; shift 2 ;;
    --empty-receives-to-stop) emu_need_value "$@"; EMPTY_STOP="$2"; shift 2 ;;
    -h | --help) sed -n '2,10p' "${BASH_SOURCE[0]}"; exit 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done

emu_check_target "$TARGET"
[[ -n "$ENDPOINT" ]] || emu_usage_error "--endpoint-url is required"
[[ -n "$REGION" ]] || emu_usage_error "--region is required"
[[ "$RATE" =~ ^[0-9]+(\.[0-9]+)?$ ]] && awk -v r="$RATE" 'BEGIN { exit !(r >= 0.1 && r <= 50) }' ||
  emu_usage_error "--rate must be a number 0.1..50 (messages per second)"
emu_is_uint "$MAXM" && ((10#$MAXM >= 1 && 10#$MAXM <= EMU_HARD_MAX_MESSAGES)) || emu_usage_error "--max-messages must be 1..${EMU_HARD_MAX_MESSAGES}"
emu_is_uint "$MAXS" && ((10#$MAXS >= 1 && 10#$MAXS <= 3600)) || emu_usage_error "--max-seconds must be 1..3600"
emu_is_uint "$WAIT" && ((10#$WAIT <= 20)) || emu_usage_error "--wait-seconds must be 0..20"
emu_is_uint "$EMPTY_STOP" && ((10#$EMPTY_STOP >= 1 && 10#$EMPTY_STOP <= 20)) || emu_usage_error "--empty-receives-to-stop must be 1..20"
MAXM=$((10#$MAXM)) MAXS=$((10#$MAXS)) WAIT=$((10#$WAIT)) EMPTY_STOP=$((10#$EMPTY_STOP))
emu_check_endpoint_arg "$ENDPOINT"
[[ "$REGION" == "${AWS_REGION:-}" ]] || emu_usage_error "--region must equal AWS_REGION"
emu_check_queue_url --queue-url "$QUEUE"
[[ -z "$AS_ROLE" ]] || emu_check_role_arg "$AS_ROLE"
[[ -z "$VT_ARG" ]] || { emu_is_uint "$VT_ARG" && ((10#$VT_ARG >= 1 && 10#$VT_ARG <= 43200)); } ||
  emu_usage_error "--visibility-timeout-seconds must be 1..43200"
emu_require_tools aws jq curl awk

# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RES="$(emu_out_dir c-backlog consumer)" || exit 2
emu_write_provenance "$RES" c-standin-consumer
emu_preflight_record "$RES/preflight.json"
stop_failed() { # stop_failed <message>: keep what exists, label it, exit 4
  emu_write_counters "$RES"
  emu_write_checksums "$RES"
  emu_fail "$1"
}
emu_use_identity "$RES" "$AS_ROLE" emu-c-consumer worker || stop_failed "could not assume ${AS_ROLE}; nothing was received (identity.json)"
: >"$RES/receives.jsonl"
: >"$RES/errors.log"

# Visibility timeout and batch size (finding 5).
if [[ -n "$VT_ARG" ]]; then
  VT=$((10#$VT_ARG))
  VT_SRC="--visibility-timeout-seconds"
else
  : >"$RES/queue-attributes.jsonl"
  emu_aws_to "$RES/queue-attributes.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$QUEUE" --attribute-names VisibilityTimeout ||
    stop_failed "cannot read the queue's VisibilityTimeout (${EMU_LAST_ERROR_CODE:-error}); pass --visibility-timeout-seconds"
  VT="$(tail -1 "$RES/queue-attributes.jsonl" | jq -r '.Attributes.VisibilityTimeout // ""' 2>/dev/null)"
  emu_is_uint "$VT" || stop_failed "the queue returned no VisibilityTimeout; pass --visibility-timeout-seconds"
  VT=$((10#$VT))
  VT_SRC="GetQueueAttributes"
fi
BATCH="$(awk -v r="$RATE" -v v="$VT" 'BEGIN { b = int(r * v / 2); if (b < 1) b = 1; if (b > 10) b = 10; print b }')"

PAUSE="$(awk -v r="$RATE" 'BEGIN { printf "%.3f", 1 / r }')"
jq -n --arg q "$QUEUE" --arg rate "$RATE" --arg pause "$PAUSE" --argjson m "$MAXM" --argjson s "$MAXS" \
  --argjson w "$WAIT" --argjson e "$EMPTY_STOP" --argjson vt "$VT" --arg vts "$VT_SRC" --argjson b "$BATCH" \
  '{schema: "aws-emulator-c-consumer-v1", consumer: "STAND-IN (not the embedding worker; BONUS-EMU-WO-01 fact 2)",
    queueUrl: $q, ratePerSecond: ($rate | tonumber), pauseSecondsAfterDelete: ($pause | tonumber),
    maxMessages: $m, maxSeconds: $s, waitSeconds: $w, emptyReceivesToStop: $e,
    visibilityTimeoutSeconds: $vt, visibilityTimeoutSource: $vts,
    batchSize: $b, batchRule: "floor(rate x visibilityTimeout / 2), 1..10 (review R1 finding 5)",
    deletes: "valid embedding-job-v1 bodies only; others are left for the redrive policy"}' >"$RES/params.json"

printf 'utc,epoch,message_id,job_id,receive_count,valid,action,delete_exit\n' >"$RES/consumed.csv"
emu_say "STAND-IN consumer: draining ${QUEUE} at ${RATE}/s, batch ${BATCH} (visibility ${VT} s), max ${MAXM} messages, ${MAXS} s"

start="$(emu_epoch)"
deleted=0 left=0 empty=0
while ((deleted < MAXM)) && (($(emu_epoch) - start < MAXS)); do
  want=$((MAXM - deleted))
  ((want > BATCH)) && want=$BATCH
  before="$(wc -l <"$RES/receives.jsonl" | tr -d ' ')"
  emu_aws_to "$RES/receives.jsonl" "$RES/errors.log" sqs receive-message --queue-url "$QUEUE" \
    --max-number-of-messages "$want" --wait-time-seconds "$WAIT" \
    --message-system-attribute-names ApproximateReceiveCount SentTimestamp --message-attribute-names All
  rc=$?
  after="$(wc -l <"$RES/receives.jsonl" | tr -d ' ')"
  resp=""
  ((after > before)) && resp="$(tail -1 "$RES/receives.jsonl")"
  count=0
  if [[ -n "$resp" ]]; then
    count="$(printf '%s' "$resp" | jq '(.Messages // []) | length' 2>/dev/null || echo 0)"
  fi
  if [[ $rc -ne 0 || "$count" == "0" ]]; then
    empty=$((empty + 1))
    ((empty >= EMPTY_STOP)) && { emu_say "${empty} empty receives in a row: stop"; break; }
    continue
  fi
  empty=0
  i=0
  while ((i < count)); do
    m="$(printf '%s' "$resp" | jq -c --argjson i "$i" '.Messages[$i]')"
    i=$((i + 1))
    mid="$(printf '%s' "$m" | jq -r '.MessageId // ""')"
    rh="$(printf '%s' "$m" | jq -r '.ReceiptHandle // ""')"
    rcount="$(printf '%s' "$m" | jq -r '.Attributes.ApproximateReceiveCount // ""')"
    valid="$(printf '%s' "$m" | jq -r '(.Body | fromjson? ) as $b
      | if ($b | type) == "object" and ($b | keys) == ["embeddingModel","index","jobId","metadata","schemaVersion","text","textHash","vectorKey"]
           and $b.schemaVersion == "embedding-job-v1" then "yes" else "no" end' 2>/dev/null || echo no)"
    job="$(printf '%s' "$m" | jq -r '(.Body | fromjson? | .jobId?) // ""' 2>/dev/null || true)"
    if [[ "$valid" == "yes" ]]; then
      emu_aws_to "$RES/receives.jsonl" "$RES/errors.log" sqs delete-message --queue-url "$QUEUE" --receipt-handle "$rh"
      drc=$?
      [[ $drc -eq 0 ]] && deleted=$((deleted + 1))
      printf '%s,%s,%s,%s,%s,yes,deleted,%s\n' "$(emu_utc)" "$(emu_epoch)" "$mid" "$job" "$rcount" "$drc" >>"$RES/consumed.csv"
      sleep "$PAUSE"
    else
      left=$((left + 1))
      printf '%s,%s,%s,%s,%s,no,left-on-queue,-\n' "$(emu_utc)" "$(emu_epoch)" "$mid" "$job" "$rcount" >>"$RES/consumed.csv"
    fi
  done
done
emu_write_counters "$RES"
emu_write_checksums "$RES"
emu_say "STAND-IN consumer done: ${deleted} deleted, ${left} left on the queue, $(($(emu_epoch) - start)) s. Results ${RES#"${EMU_REPO_ROOT}/"}"
exit 0
