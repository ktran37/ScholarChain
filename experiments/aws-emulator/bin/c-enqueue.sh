#!/usr/bin/env bash
# c-enqueue.sh - Stage 3, Experiment C rehearsal: fill the embedding job queue with N synthetic
# embedding-job-v1 messages (BONUS-EMU-WO-01 item 6). THE HUMAN RUNS THIS (rail R7).
#
#   experiments/aws-emulator/bin/c-enqueue.sh --target emulator --endpoint-url <url> --region <r> \
#     --queue-url <url> [--count 200] [--as-role <submitter role ARN>]
#
# --as-role: sign the SendMessageBatch calls with the submitter role (Stage 1 output
# embedding_submitter_role_arn), the only principal the job queue policy lets send
# (modules/embedding-worker/main.tf:193-199). Without it the emulator caller sends, which the
# policy would deny on AWS; identity.json records which identity was used (bin/lib/common.sh).
# --count: default 200, hard cap 1000 (refused above it, before anything runs). No default for
# the endpoint, region or queue: they are parameters, so a later Phase 15 wrapper can call the same
# code; this harness accepts only --target emulator (rails R1, R5).
#
# Message format: the real embedding-job-v1 contract.
#   - body: modules/rag/src/main/scala/org/scholarchain/rag/worker/EmbeddingJob.scala:105-117
#     (EmbeddingJob.write: keys in schema order, metadata keys sorted) and the schema
#     prompts/schemas/embedding-job-v1.schema.json; every key required, no other key
#   - message attribute schemaVersion = embedding-job-v1 (EmbeddingJob.scala:54-55, :120-121)
#   - textHash = "sha256:" + hex sha256 of the UTF-8 text (modules/core/.../Hashing.scala:48-51)
#   - vectorKey = <runId>/<summaryId> (EmbeddingJob.scala:86-95), runId = run- + 32 hex
#     (IdFormat.scala:231, :296-298)
#   - metadata: documentType of the index (researcher-profile for researcher-profile-v1,
#     VectorIndexes.scala:136-148), runId, summaryId, textRef, schemaVersion (required,
#     EmbeddingJob.scala:58-59) plus sourceDataset, sourceVersion, templateId, templateVersion as in
#     modules/rag/src/test/.../EmbeddingWorkerSpec.scala:42-66
# Every text, ID and reference is synthetic (rail R5); nothing is embedded.
#
# Raw results: results/<UTC>/c-backlog/enqueue/ (or $SC_EXPERIMENT_OUTPUT_DIR/enqueue):
#   provenance.json preflight.json identity.json params.json messages.jsonl (every body sent)
#   sent.tsv responses.jsonl errors.log counters.json SHA256SUMS
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"

TARGET="" ENDPOINT="" REGION="" QUEUE="" COUNT=200 AS_ROLE=""
INDEX="researcher-profile-v1" DOC_TYPE="researcher-profile" MODEL="voyage-4-lite"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --target) emu_need_value "$@"; TARGET="$2"; shift 2 ;;
    --as-role) emu_need_value "$@"; AS_ROLE="$2"; shift 2 ;;
    --endpoint-url) emu_need_value "$@"; ENDPOINT="$2"; shift 2 ;;
    --region) emu_need_value "$@"; REGION="$2"; shift 2 ;;
    --queue-url) emu_need_value "$@"; QUEUE="$2"; shift 2 ;;
    --count) emu_need_value "$@"; COUNT="$2"; shift 2 ;;
    -h | --help) sed -n '2,10p' "${BASH_SOURCE[0]}"; exit 2 ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done

# Argument checks first: a refusal here runs nothing.
emu_check_target "$TARGET"
[[ -n "$ENDPOINT" ]] || emu_usage_error "--endpoint-url is required"
[[ -n "$REGION" ]] || emu_usage_error "--region is required"
emu_is_uint "$COUNT" || emu_usage_error "--count must be a whole number"
COUNT=$((10#$COUNT))
((COUNT >= 1)) || emu_usage_error "--count must be at least 1"
((COUNT <= EMU_HARD_MAX_MESSAGES)) || emu_usage_error "--count ${COUNT} is above the hard cap ${EMU_HARD_MAX_MESSAGES}"
emu_check_endpoint_arg "$ENDPOINT"
[[ "$REGION" == "${AWS_REGION:-}" ]] || emu_usage_error "--region must equal AWS_REGION"
emu_check_queue_url --queue-url "$QUEUE"
[[ -z "$AS_ROLE" ]] || emu_check_role_arg "$AS_ROLE"
emu_require_tools aws jq curl

# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RES="$(emu_out_dir c-backlog enqueue)" || exit 2
emu_write_provenance "$RES" c-enqueue
emu_preflight_record "$RES/preflight.json"
if ! emu_use_identity "$RES" "$AS_ROLE" emu-c-enqueue submitter; then
  emu_write_counters "$RES"
  emu_write_checksums "$RES"
  emu_fail "could not assume ${AS_ROLE}; nothing was sent (identity.json)"
fi
RUN_ID="run-$(emu_rand_hex 16)"
SHORT="${RUN_ID:4:8}"
jq -n --arg q "$QUEUE" --argjson n "$COUNT" --arg run "$RUN_ID" --arg index "$INDEX" --arg model "$MODEL" \
  '{schema: "aws-emulator-c-enqueue-v1", queueUrl: $q, count: $n, cap: 1000, batchSize: 10,
    runId: $run, index: $index, embeddingModel: $model, messageSchema: "embedding-job-v1",
    data: "synthetic", standIn: "no embedding worker runs; bin/c-standin-consumer.sh drains the queue"}' >"$RES/params.json"

# body <n>: one embedding-job-v1 body (compact JSON, keys in EmbeddingJob.write order).
body() {
  local n="$1" sid text hash
  sid="$(printf 'emu-%06d' "$n")"
  text="Synthetic researcher profile ${sid} for the AWS Emulator rehearsal (BONUS-EMU-WO-01). Not real data; never embedded."
  hash="sha256:$(emu_sha256_string "$text")"
  jq -cn --arg jobId "job-emu-${SHORT}-${sid}" --arg index "$INDEX" --arg run "$RUN_ID" --arg sid "$sid" \
    --arg model "$MODEL" --arg text "$text" --arg hash "$hash" --arg doc "$DOC_TYPE" \
    --arg ref "s3://scholarchain-emulator-rag-synthetic/semantic-context/${INDEX}/${RUN_ID}/${sid}.json" \
    '{schemaVersion: "embedding-job-v1", jobId: $jobId, index: $index, vectorKey: ($run + "/" + $sid),
      embeddingModel: $model, text: $text, textHash: $hash,
      metadata: {documentType: $doc, runId: $run, schemaVersion: "semantic-context-v1",
                 sourceDataset: "synthetic", sourceVersion: "emulator-rehearsal", summaryId: $sid,
                 templateId: "researcher-profile", templateVersion: 1, textRef: $ref}}'
}

printf 'batch\tutc\tepoch\trequested\tsuccessful\tfailed\texit\terror_code\n' >"$RES/sent.tsv"
: >"$RES/responses.jsonl"
: >"$RES/errors.log"
emu_say "enqueue ${COUNT} synthetic embedding-job-v1 messages to ${QUEUE}"
n=0 batch=0 total_ok=0 total_failed=0
while ((n < COUNT)); do
  batch=$((batch + 1))
  entries="[]"
  k=0
  while ((k < 10 && n < COUNT)); do
    n=$((n + 1))
    k=$((k + 1))
    b="$(body "$n")"
    printf '%s\n' "$b" >>"$RES/messages.jsonl"
    entries="$(jq -c --arg id "m$(printf '%06d' "$n")" --arg body "$b" \
      '. + [{Id: $id, MessageBody: $body, MessageAttributes: {schemaVersion: {DataType: "String", StringValue: "embedding-job-v1"}}}]' <<<"$entries")"
  done
  before="$(wc -l <"$RES/responses.jsonl" | tr -d ' ')"
  emu_aws_to "$RES/responses.jsonl" "$RES/errors.log" sqs send-message-batch --queue-url "$QUEUE" --entries "$entries"
  rc=$?
  after="$(wc -l <"$RES/responses.jsonl" | tr -d ' ')"
  ok=0 failed="$k"
  if ((after > before)); then
    ok="$(tail -1 "$RES/responses.jsonl" | jq '(.Successful // []) | length')"
    failed="$(tail -1 "$RES/responses.jsonl" | jq '(.Failed // []) | length')"
  fi
  total_ok=$((total_ok + ok))
  total_failed=$((total_failed + failed))
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$batch" "$(emu_utc)" "$(emu_epoch)" "$k" "$ok" "$failed" "$rc" "${EMU_LAST_ERROR_CODE:--}" >>"$RES/sent.tsv"
done
emu_write_counters "$RES"
emu_write_checksums "$RES"
emu_say "enqueue done: ${total_ok} sent, ${total_failed} failed, ${batch} batches. Results ${RES#"${EMU_REPO_ROOT}/"}"
((total_failed == 0)) || exit 4
exit 0
