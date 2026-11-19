#!/usr/bin/env bash
# c-depth-collector.sh - Stage 3, Experiment C rehearsal: sample the job queue and the DLQ depth
# every k seconds to CSV with UTC timestamps (BONUS-EMU-WO-01 item 6). THE HUMAN RUNS THIS.
#
#   experiments/aws-emulator/bin/c-depth-collector.sh --target emulator --endpoint-url <url> \
#     --region <r> --queue-url <url> --dlq-url <url> [--interval-seconds 2] \
#     [--duration-seconds 600] [--stop-when-drained]
#
# Per sample: GetQueueAttributes ApproximateNumberOfMessages, ApproximateNumberOfMessagesNotVisible
# and ApproximateNumberOfMessagesDelayed on the job queue, ApproximateNumberOfMessages and
# ApproximateNumberOfMessagesNotVisible on the DLQ. --stop-when-drained ends the run after the job
# queue was non-empty and then read visible = 0 and not visible = 0 on two samples in a row.
# --interval-seconds 1..60; --duration-seconds 1..3600 (hard stop).
# Emulator depths are emulator behaviour, not SQS measurements (the "Approximate" attributes are
# eventually consistent on AWS).
#
# Raw results: results/<UTC>/c-backlog/depth/ (or $SC_EXPERIMENT_OUTPUT_DIR/depth): provenance.json
# preflight.json params.json depth.csv attributes.jsonl errors.log counters.json SHA256SUMS
# depth.csv columns: utc,epoch,sample,visible,not_visible,delayed,dlq_visible,dlq_not_visible,queue_exit,dlq_exit
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"

TARGET="" ENDPOINT="" REGION="" QUEUE="" DLQ="" INTERVAL=2 DURATION=600 STOP_DRAINED=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --target) emu_need_value "$@"; TARGET="$2"; shift 2 ;;
    --endpoint-url) emu_need_value "$@"; ENDPOINT="$2"; shift 2 ;;
    --region) emu_need_value "$@"; REGION="$2"; shift 2 ;;
    --queue-url) emu_need_value "$@"; QUEUE="$2"; shift 2 ;;
    --dlq-url) emu_need_value "$@"; DLQ="$2"; shift 2 ;;
    --interval-seconds) emu_need_value "$@"; INTERVAL="$2"; shift 2 ;;
    --duration-seconds) emu_need_value "$@"; DURATION="$2"; shift 2 ;;
    --stop-when-drained) STOP_DRAINED=1; shift ;;
    -h | --help) sed -n '2,12p' "${BASH_SOURCE[0]}"; exit 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done

emu_check_target "$TARGET"
[[ -n "$ENDPOINT" ]] || emu_usage_error "--endpoint-url is required"
[[ -n "$REGION" ]] || emu_usage_error "--region is required"
emu_is_uint "$INTERVAL" && ((10#$INTERVAL >= 1 && 10#$INTERVAL <= 60)) || emu_usage_error "--interval-seconds must be 1..60"
emu_is_uint "$DURATION" && ((10#$DURATION >= 1 && 10#$DURATION <= 3600)) || emu_usage_error "--duration-seconds must be 1..3600"
INTERVAL=$((10#$INTERVAL))
DURATION=$((10#$DURATION))
emu_check_endpoint_arg "$ENDPOINT"
[[ "$REGION" == "${AWS_REGION:-}" ]] || emu_usage_error "--region must equal AWS_REGION"
emu_check_queue_url --queue-url "$QUEUE"
emu_check_queue_url --dlq-url "$DLQ"
emu_require_tools aws jq curl

# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RES="$(emu_out_dir c-backlog depth)" || exit 2
emu_write_provenance "$RES" c-depth-collector
emu_preflight_record "$RES/preflight.json"
emu_use_identity "$RES" "" emu-c-depth none \
  "GetQueueAttributes only. The queue policies (modules/embedding-worker/main.tf:187-229) restrict SendMessage and the consume actions, not GetQueueAttributes, so the emulator caller is a fair identity here; on AWS the reader also needs an IAM grant for it."
jq -n --arg q "$QUEUE" --arg d "$DLQ" --argjson i "$INTERVAL" --argjson t "$DURATION" --argjson s "$STOP_DRAINED" \
  '{schema: "aws-emulator-c-depth-v1", queueUrl: $q, dlqUrl: $d, intervalSeconds: $i, durationSeconds: $t,
    stopWhenDrained: ($s == 1)}' >"$RES/params.json"

printf 'utc,epoch,sample,visible,not_visible,delayed,dlq_visible,dlq_not_visible,queue_exit,dlq_exit\n' >"$RES/depth.csv"
: >"$RES/attributes.jsonl"
: >"$RES/errors.log"
emu_say "sampling every ${INTERVAL} s for at most ${DURATION} s ($([[ $STOP_DRAINED == 1 ]] && echo 'stops when drained' || echo 'fixed duration'))"

attr() { # attr <json line> <name>
  printf '%s' "$1" | jq -r --arg k "$2" '.Attributes[$k] // ""' 2>/dev/null
}

start="$(emu_epoch)"
sample=0 seen_nonempty=0 empty_in_row=0
while :; do
  sample=$((sample + 1))
  now_utc="$(emu_utc)"
  now="$(emu_epoch)"
  emu_aws_to "$RES/attributes.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$QUEUE" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible ApproximateNumberOfMessagesDelayed
  qrc=$?
  qline=""
  [[ $qrc -eq 0 ]] && qline="$(tail -1 "$RES/attributes.jsonl")"
  emu_aws_to "$RES/attributes.jsonl" "$RES/errors.log" sqs get-queue-attributes --queue-url "$DLQ" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible
  drc=$?
  dline=""
  [[ $drc -eq 0 ]] && dline="$(tail -1 "$RES/attributes.jsonl")"
  vis="$(attr "$qline" ApproximateNumberOfMessages)"
  nvis="$(attr "$qline" ApproximateNumberOfMessagesNotVisible)"
  dly="$(attr "$qline" ApproximateNumberOfMessagesDelayed)"
  dvis="$(attr "$dline" ApproximateNumberOfMessages)"
  dnvis="$(attr "$dline" ApproximateNumberOfMessagesNotVisible)"
  printf '%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n' "$now_utc" "$now" "$sample" "$vis" "$nvis" "$dly" "$dvis" "$dnvis" "$qrc" "$drc" >>"$RES/depth.csv"
  printf '  %s visible %s, in flight %s, DLQ %s\n' "$now_utc" "${vis:-?}" "${nvis:-?}" "${dvis:-?}"

  if [[ -n "$vis" && -n "$nvis" ]]; then
    if ((vis + nvis > 0)); then
      seen_nonempty=1
      empty_in_row=0
    else
      empty_in_row=$((empty_in_row + 1))
    fi
  fi
  if ((STOP_DRAINED == 1 && seen_nonempty == 1 && empty_in_row >= 2)); then
    emu_say "queue drained (two empty samples in a row)"
    break
  fi
  (($(emu_epoch) - start + INTERVAL <= DURATION)) || break
  sleep "$INTERVAL"
done
emu_write_counters "$RES"
emu_write_checksums "$RES"
emu_say "collector done: ${sample} samples. Results ${RES#"${EMU_REPO_ROOT}/"}"
exit 0
