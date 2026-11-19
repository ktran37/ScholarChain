#!/usr/bin/env bash
# run-tests.sh - offline tests of the AWS Emulator rehearsal harness (BONUS-EMU-WO-01 item 9).
#
#   experiments/aws-emulator/test/run-tests.sh
#
# No network, no AWS, no emulator, no Docker, no terraform init: every script runs under `env -i`
# with test/stubs/ (fake aws and curl) first on PATH and WITHOUT the real AWS CLI on PATH, a fake
# HOME, and fake emulator files under target/aws-emulator/tests/ (gitignored; never a .aws path).
# Covers: every preflight refusal (R2) and that nothing runs after one; the enqueue cap and the
# argument checks of every script; the embedding-job-v1 message format; the depth collector, the
# stand-in consumer and the F script against stateful stubs; the Stage 1 inventory and the
# analysis on committed fixtures (and that both are reproducible); redaction (R4); static checks
# of rails R1, R3 and R6. Prints PASS/FAIL per case and a total; exits 1 on any failure.
# SC2016: single-quoted ${...} below are literal text searched for in the scripts.
# SC2086: $services is split on purpose (one service per line).
# shellcheck disable=SC2016,SC2086
set -uo pipefail

TEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
EMU="$(cd "${TEST_DIR}/.." && pwd -P)"
REPO="$(cd "${EMU}/../.." && pwd -P)"
BIN="${EMU}/bin"
STUBS="${TEST_DIR}/stubs"
FIX="${TEST_DIR}/fixtures"

T="${REPO}/target/aws-emulator/tests/run.$$"
mkdir -p "$T"
cleanup() { [[ -n "${T:-}" && "$T" == "${REPO}/target/aws-emulator/tests/run."* ]] && rm -rf "$T"; }
trap cleanup EXIT

PASS=0 FAIL=0
pass() { PASS=$((PASS + 1)); printf 'PASS  %s\n' "$1"; }
fail() { FAIL=$((FAIL + 1)); printf 'FAIL  %s\n      %s\n' "$1" "$2"; }

# ---------------------------------------------------------------- tools for the clean environment
# A PATH of symlinks to the system tools the scripts need, plus the stubs. The real AWS CLI and
# terraform are NOT linked, so no test can reach AWS or run terraform.
SYS="$T/sysbin"
mkdir -p "$SYS"
for tool in bash sh env sed awk grep head tail cut tr wc sort find date dirname basename cat mkdir rm \
  od shasum sha256sum jq git sleep ls printf seq uname cp mv cmp diff touch xargs; do
  p="$(command -v "$tool" 2>/dev/null || true)"
  [[ -n "$p" && "$p" == /* ]] && ln -sf "$p" "$SYS/$tool"
done
chmod +x "$STUBS/aws" "$STUBS/curl" 2>/dev/null || true

PORT=9297
FILES="$T/emu"
mkdir -p "$FILES/$PORT" "$T/home"
KEY_ID="EMULATOR$(od -An -tx1 -N6 /dev/urandom | tr -d ' \n' | tr 'a-f' 'A-F')"
SECRET="$(od -An -tx1 -N20 /dev/urandom | tr -d ' \n' | tr 'a-f' 'A-F')"
printf '[default]\naws_access_key_id = %s\naws_secret_access_key = %s\n' "$KEY_ID" "$SECRET" >"$FILES/$PORT/emulator_credentials"
printf '[default]\nregion = us-east-1\nendpoint_url = https://127.0.0.1:%s\n' "$PORT" >"$FILES/$PORT/config"
printf 'TEST CERTIFICATE PLACEHOLDER\n' >"$FILES/$PORT/ca.pem"

# run_clean <log> <extra env assignments...> -- <command...>
# Runs the command with a clean, emulator-pointed environment; extra assignments override it
# (VAR= with no value is passed as set-but-empty; UNSET:VAR removes it).
run_clean() {
  local log="$1"
  shift
  local -a envs=(
    "HOME=$T/home" "PATH=$STUBS:$SYS" "LANG=C" "LC_ALL=C" "TMPDIR=$T"
    "AWS_ENDPOINT_URL=https://127.0.0.1:$PORT"
    "AWS_SHARED_CREDENTIALS_FILE=$FILES/$PORT/emulator_credentials"
    "AWS_CONFIG_FILE=$FILES/$PORT/config"
    "AWS_CA_BUNDLE=$FILES/$PORT/ca.pem"
    "AWS_EC2_METADATA_DISABLED=true"
    "AWS_DISABLE_HOST_PREFIX_INJECTION=true"
    "AWS_REGION=us-east-1" "AWS_DEFAULT_REGION=us-east-1"
    "AWS_EMULATOR_FILES_ROOT=$FILES"
    "EMU_RESULTS_ROOT=$T/results" "EMU_TARGET_ROOT=$T/target"
    "STUB_LOG=$log" "STUB_STATE=$T/state.$RANDOM$RANDOM"
  )
  while [[ $# -gt 0 && "$1" != "--" ]]; do
    if [[ "$1" == UNSET:* ]]; then
      local name="${1#UNSET:}" k
      local -a kept=()
      for k in "${envs[@]}"; do [[ "${k%%=*}" == "$name" ]] || kept+=("$k"); done
      envs=("${kept[@]}")
    else
      envs+=("$1")
    fi
    shift
  done
  shift
  : >"$log"
  env -i "${envs[@]}" "$@"
}

# expect <name> <expected exit> <stdout+stderr file> <exit> [grep pattern]
expect() {
  local name="$1" want="$2" out="$3" got="$4" pat="${5:-}"
  if [[ "$got" != "$want" ]]; then
    fail "$name" "exit $got, expected $want: $(head -c 400 "$out" | tr '\n' ' ')"
    return 1
  fi
  if [[ -n "$pat" ]] && ! grep -E -q -- "$pat" "$out"; then
    fail "$name" "output lacks /$pat/: $(head -c 400 "$out" | tr '\n' ' ')"
    return 1
  fi
  pass "$name"
}

nothing_ran() { # nothing_ran <name> <stub log>
  if [[ -s "$2" ]]; then fail "$1" "a command ran: $(head -3 "$2" | tr '\n' ' ')"; else pass "$1"; fi
}

# ================================================================= R2 preflight
pf() { # pf <name> <expected exit> <pattern> <env changes...>
  local name="$1" want="$2" pat="$3"
  shift 3
  local log="$T/pf.log" out="$T/pf.out" rc
  run_clean "$log" "$@" -- bash "$BIN/preflight.sh" >"$out" 2>&1
  rc=$?
  expect "preflight: $name" "$want" "$out" "$rc" "$pat"
}
pf_nothing() { # a refusal before P08 runs neither curl nor aws
  pf "$@" && nothing_ran "preflight: $1 -> nothing ran" "$T/pf.log"
}

pf "passes on the emulator" 0 'PREFLIGHT PASSED: endpoint https://127\.0\.0\.1:9297, account 000000000000'
if grep -q '^curl ' "$T/pf.log" && grep -q '^aws sts get-caller-identity --endpoint-url https://127.0.0.1:9297' "$T/pf.log"; then
  pass "preflight: health first, then STS on the checked endpoint only"
else
  fail "preflight: health first, then STS on the checked endpoint only" "$(tr '\n' ' ' <"$T/pf.log")"
fi
pf_nothing "P02 endpoint unset" 3 'PREFLIGHT REFUSED \[P02\].*unset' UNSET:AWS_ENDPOINT_URL
pf_nothing "P02 localhost" 3 'PREFLIGHT REFUSED \[P02\]' "AWS_ENDPOINT_URL=https://localhost:$PORT"
pf_nothing "P02 plain http" 3 'PREFLIGHT REFUSED \[P02\]' "AWS_ENDPOINT_URL=http://127.0.0.1:$PORT"
pf_nothing "P02 real AWS endpoint" 3 'PREFLIGHT REFUSED \[P02\]' "AWS_ENDPOINT_URL=https://sqs.us-east-1.amazonaws.com"
pf_nothing "P02 trailing path" 3 'PREFLIGHT REFUSED \[P02\]' "AWS_ENDPOINT_URL=https://127.0.0.1:$PORT/x"
pf_nothing "P02 port out of range" 3 'PREFLIGHT REFUSED \[P02\].*1\.\.65535' "AWS_ENDPOINT_URL=https://127.0.0.1:70000"
pf_nothing "P03 per-service endpoint" 3 'PREFLIGHT REFUSED \[P03\].*AWS_ENDPOINT_URL_SQS' "AWS_ENDPOINT_URL_SQS=https://sqs.us-east-1.amazonaws.com"
pf_nothing "P03 ignore-endpoints flag" 3 'PREFLIGHT REFUSED \[P03\].*AWS_IGNORE_CONFIGURED_ENDPOINT_URLS' "AWS_IGNORE_CONFIGURED_ENDPOINT_URLS=true"
pf_nothing "P04 session token" 3 'PREFLIGHT REFUSED \[P04\].*AWS_SESSION_TOKEN' "AWS_SESSION_TOKEN=x"
pf_nothing "P04 legacy security token" 3 'PREFLIGHT REFUSED \[P04\].*AWS_SECURITY_TOKEN' "AWS_SECURITY_TOKEN=x"
pf_nothing "P04 role ARN" 3 'PREFLIGHT REFUSED \[P04\].*AWS_ROLE_ARN' "AWS_ROLE_ARN=arn:aws:iam::000000000000:role/x"
pf_nothing "P04 web identity" 3 'PREFLIGHT REFUSED \[P04\].*AWS_WEB_IDENTITY_TOKEN_FILE' "AWS_WEB_IDENTITY_TOKEN_FILE=/x"
pf_nothing "P04 container credentials" 3 'PREFLIGHT REFUSED \[P04\].*AWS_CONTAINER_CREDENTIALS_FULL_URI' "AWS_CONTAINER_CREDENTIALS_FULL_URI=http://169.254.170.2/x"
pf_nothing "P04 named profile" 3 'PREFLIGHT REFUSED \[P04\].*AWS_PROFILE' "AWS_PROFILE=scholarchain-readonly"
pf_nothing "P04 foreign access key" 3 'PREFLIGHT REFUSED \[P04\].*not the emulator' "AWS_ACCESS_KEY_ID=FOREIGN0KEY" "AWS_SECRET_ACCESS_KEY=x"
pf_nothing "P04 emulator key with a wrong secret" 3 'PREFLIGHT REFUSED \[P04\]' "AWS_ACCESS_KEY_ID=$KEY_ID" "AWS_SECRET_ACCESS_KEY=wrong"
pf "P04 the emulator's own keys in the environment pass" 0 'PREFLIGHT PASSED' "AWS_ACCESS_KEY_ID=$KEY_ID" "AWS_SECRET_ACCESS_KEY=$SECRET"
pf "P04 AWS_PROFILE=default passes" 0 'PREFLIGHT PASSED' "AWS_PROFILE=default"
if grep -q -- "$SECRET" "$T/pf.out" || grep -q -- "$KEY_ID" "$T/pf.out"; then
  fail "preflight: never prints a key" "key material in the output"
else
  pass "preflight: never prints a key"
fi
mkdir -p "$T/elsewhere"
cp "$FILES/$PORT/emulator_credentials" "$FILES/$PORT/config" "$FILES/$PORT/ca.pem" "$T/elsewhere/"
pf_nothing "P05 credentials file elsewhere" 3 'PREFLIGHT REFUSED \[P05\].*AWS_SHARED_CREDENTIALS_FILE' "AWS_SHARED_CREDENTIALS_FILE=$T/elsewhere/emulator_credentials"
pf_nothing "P05 config file elsewhere" 3 'PREFLIGHT REFUSED \[P05\].*AWS_CONFIG_FILE' "AWS_CONFIG_FILE=$T/elsewhere/config"
pf_nothing "P05 CA bundle elsewhere" 3 'PREFLIGHT REFUSED \[P05\].*AWS_CA_BUNDLE' "AWS_CA_BUNDLE=$T/elsewhere/ca.pem"
pf_nothing "P05 files of another port" 3 'PREFLIGHT REFUSED \[P05\]' "AWS_ENDPOINT_URL=https://127.0.0.1:9300"
mkdir -p "$FILES/9301"
cp "$FILES/$PORT/emulator_credentials" "$FILES/$PORT/config" "$FILES/9301/"
pf_nothing "P05 a missing emulator file" 3 'PREFLIGHT REFUSED \[P05\].*ca\.pem.*does not exist' "AWS_ENDPOINT_URL=https://127.0.0.1:9301" \
  "AWS_SHARED_CREDENTIALS_FILE=$FILES/9301/emulator_credentials" "AWS_CONFIG_FILE=$FILES/9301/config" "AWS_CA_BUNDLE=$FILES/9301/ca.pem"
pf_nothing "P06 instance metadata not disabled" 3 'PREFLIGHT REFUSED \[P06\]' UNSET:AWS_EC2_METADATA_DISABLED
pf_nothing "P07 region unset" 3 'PREFLIGHT REFUSED \[P07\]' UNSET:AWS_REGION
pf_nothing "P07 default region differs" 3 'PREFLIGHT REFUSED \[P07\]' "AWS_DEFAULT_REGION=us-west-2"
pf "P08 health not ok" 3 'PREFLIGHT REFUSED \[P08\]' "STUB_HEALTH=starting"
if grep -q '^aws ' "$T/pf.log"; then fail "preflight: P08 -> no AWS CLI call" "$(cat "$T/pf.log")"; else pass "preflight: P08 -> no AWS CLI call"; fi
pf "P08 health unreachable" 3 'PREFLIGHT REFUSED \[P08\]' "STUB_HEALTH_FAIL=1"
OTHER_ACCOUNT="1234""56789012"
pf "P09 another account" 3 'PREFLIGHT REFUSED \[P09\].*value withheld' "STUB_ACCOUNT=$OTHER_ACCOUNT"
if grep -q "$OTHER_ACCOUNT" "$T/pf.out"; then fail "preflight: P09 does not print the other account (R4)" "printed"; else pass "preflight: P09 does not print the other account (R4)"; fi
pf "P09 STS call fails" 3 'PREFLIGHT REFUSED \[P09\].*failed' "STUB_STS_FAIL=1"
NOCURL="$T/nocurl"
mkdir -p "$NOCURL"
for f in "$SYS"/*; do ln -sf "$(readlink "$f")" "$NOCURL/$(basename "$f")"; done
ln -sf "$STUBS/aws" "$NOCURL/aws"
pf_nothing "P01 missing curl" 3 'PREFLIGHT REFUSED \[P01\].*curl' "PATH=$NOCURL"
run_clean "$T/src.log" UNSET:AWS_ENDPOINT_URL -- bash -c ". '$BIN/preflight.sh' || exit 3; echo SHOULD-NOT-RUN" >"$T/src.out" 2>&1
rc=$?
if [[ $rc -eq 3 ]] && ! grep -q SHOULD-NOT-RUN "$T/src.out"; then pass "preflight sourced: a refusal stops the caller (exit 3)"; else fail "preflight sourced: a refusal stops the caller (exit 3)" "exit $rc: $(cat "$T/src.out")"; fi

# ================================================================= argument checks (nothing runs)
Q="https://127.0.0.1:$PORT/000000000000/scholarchain-emulator-embedding-jobs"
D="${Q}-dlq"
COMMON=(--target emulator --endpoint-url "https://127.0.0.1:$PORT" --region us-east-1)
arg() { # arg <name> <expected exit> <pattern> <script> <args...>
  local name="$1" want="$2" pat="$3" script="$4" rc
  shift 4
  run_clean "$T/arg.log" -- bash "$BIN/$script" "$@" >"$T/arg.out" 2>&1
  rc=$?
  expect "$name" "$want" "$T/arg.out" "$rc" "$pat" && nothing_ran "$name -> nothing ran" "$T/arg.log"
}
arg "enqueue: count 1001 above the hard cap" 2 'hard cap 1000' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --count 1001
arg "enqueue: count 0" 2 'at least 1' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --count 0
arg "enqueue: count not a number" 2 'whole number' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --count 12x
arg "enqueue: count negative" 2 'whole number' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --count -5
arg "enqueue: --target aws is disabled" 2 'disabled in this harness' c-enqueue.sh --target aws --endpoint-url "https://127.0.0.1:$PORT" --region us-east-1 --queue-url "$Q"
arg "enqueue: --target missing" 2 'must be emulator' c-enqueue.sh --endpoint-url "https://127.0.0.1:$PORT" --region us-east-1 --queue-url "$Q"
arg "enqueue: queue URL on an AWS host" 2 'rail R1' c-enqueue.sh "${COMMON[@]}" --queue-url "https://sqs.us-east-1.amazonaws.com/000000000000/q"
arg "enqueue: queue URL missing" 2 'queue-url is required' c-enqueue.sh "${COMMON[@]}"
arg "enqueue: endpoint differs from AWS_ENDPOINT_URL" 2 'must equal AWS_ENDPOINT_URL' c-enqueue.sh --target emulator --endpoint-url "https://127.0.0.1:9999" --region us-east-1 --queue-url "https://127.0.0.1:9999/000000000000/q"
arg "enqueue: endpoint on an AWS host" 2 'exactly https://127.0.0.1' c-enqueue.sh --target emulator --endpoint-url "https://sqs.us-east-1.amazonaws.com" --region us-east-1 --queue-url "$Q"
arg "enqueue: region differs" 2 'must equal AWS_REGION' c-enqueue.sh --target emulator --endpoint-url "https://127.0.0.1:$PORT" --region eu-west-1 --queue-url "$Q"
arg "enqueue: unknown argument" 2 'unknown argument' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --bogus
arg "enqueue: option without a value" 2 'needs a value' c-enqueue.sh "${COMMON[@]}" --queue-url
# The cap boundary: 1000 passes every argument check; the preflight (health down) then refuses.
run_clean "$T/cap.log" "STUB_HEALTH=down" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1000 >"$T/cap.out" 2>&1
rc=$?
expect "enqueue: count 1000 passes the argument checks (then preflight refuses on health)" 3 "$T/cap.out" "$rc" 'PREFLIGHT REFUSED \[P08\]'
arg "collector: interval 0" 2 'interval-seconds' c-depth-collector.sh "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" --interval-seconds 0
arg "collector: duration above 3600" 2 'duration-seconds' c-depth-collector.sh "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" --duration-seconds 3601
arg "collector: DLQ URL missing" 2 'dlq-url is required' c-depth-collector.sh "${COMMON[@]}" --queue-url "$Q"
arg "collector: --target aws is disabled" 2 'disabled' c-depth-collector.sh --target aws --endpoint-url "https://127.0.0.1:$PORT" --region us-east-1 --queue-url "$Q" --dlq-url "$D"
arg "consumer: rate 0" 2 'rate must be' c-standin-consumer.sh "${COMMON[@]}" --queue-url "$Q" --rate 0
arg "consumer: rate 51" 2 'rate must be' c-standin-consumer.sh "${COMMON[@]}" --queue-url "$Q" --rate 51
arg "consumer: max messages 1001" 2 'max-messages must be' c-standin-consumer.sh "${COMMON[@]}" --queue-url "$Q" --max-messages 1001
arg "consumer: max seconds 0" 2 'max-seconds must be' c-standin-consumer.sh "${COMMON[@]}" --queue-url "$Q" --max-seconds 0
arg "F: max seconds 10" 2 'max-seconds must be' f-poison.sh "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" \
  --queue-arn arn:aws:sqs:us-east-1:000000000000:q --dlq-arn arn:aws:sqs:us-east-1:000000000000:q-dlq --max-seconds 10
arg "F: ARN of another account" 2 'account 000000000000' f-poison.sh "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" \
  --queue-arn "arn:aws:sqs:us-east-1:${OTHER_ACCOUNT}:q" --dlq-arn arn:aws:sqs:us-east-1:000000000000:q-dlq
arg "stage1: step timeout 5" 2 'step-timeout-seconds' stage1-apply.sh --step-timeout-seconds 5
arg "stage1: unknown step" 2 'must name a step' stage1-apply.sh --only nonsense
arg "stage1: no terraform on PATH -> missing tool, before preflight" 5 'MISSING TOOL: terraform' stage1-apply.sh
arg "iam probe: unexpected argument" 2 'no arguments expected' stage1-iam-probe.sh extra
run_clean "$T/iam.log" UNSET:AWS_ENDPOINT_URL -- bash "$BIN/stage1-iam-probe.sh" >"$T/iam.out" 2>&1
rc=$?
expect "iam probe: preflight refusal (exit 3)" 3 "$T/iam.out" "$rc" 'PREFLIGHT REFUSED \[P02\]' && nothing_ran "iam probe: refusal -> nothing ran" "$T/iam.log"

# ================================================================= enqueue: message format
run_clean "$T/enq.log" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 23 >"$T/enq.out" 2>&1
rc=$?
expect "enqueue: 23 messages against the stub" 0 "$T/enq.out" "$rc" 'enqueue done: 23 sent, 0 failed, 3 batches'
ED="$(find "$T/results" -type d -path '*c-backlog/enqueue' | head -1)"
if [[ -n "$ED" && "$(wc -l <"$ED/messages.jsonl" | tr -d ' ')" == 23 ]]; then pass "enqueue: messages.jsonl has 23 bodies"; else fail "enqueue: messages.jsonl has 23 bodies" "dir ${ED:-none}"; fi
if [[ "$(grep -c -E '^aws --endpoint-url https://127\.0\.0\.1:9297 --region us-east-1 --output json sqs send-message-batch ' "$T/enq.log")" == 3 ]] &&
  jq -e -s 'map(length) == [10, 10, 3]' "$(find "$T" -name batches.jsonl | head -1)" >/dev/null; then
  pass "enqueue: 3 SendMessageBatch calls (10, 10, 3), each with the explicit emulator endpoint"
else
  fail "enqueue: 3 SendMessageBatch calls" "$(grep -c send-message-batch "$T/enq.log") calls: $(grep send-message-batch "$T/enq.log" | head -1 | cut -c1-120)"
fi
bad=0
while IFS= read -r b; do
  keys="$(printf '%s' "$b" | jq -c 'keys_unsorted')"
  [[ "$keys" == '["schemaVersion","jobId","index","vectorKey","embeddingModel","text","textHash","metadata"]' ]] || { bad=1; echo "keys $keys"; }
  mkeys="$(printf '%s' "$b" | jq -c '.metadata | keys_unsorted')"
  [[ "$mkeys" == "$(printf '%s' "$b" | jq -c '.metadata | keys')" ]] || { bad=1; echo "metadata not sorted $mkeys"; }
  printf '%s' "$b" | jq -e '.schemaVersion == "embedding-job-v1" and (.jobId | test("^[A-Za-z0-9._:-]{1,128}$"))
    and .index == "researcher-profile-v1" and .metadata.documentType == "researcher-profile"
    and (.metadata.runId | test("^run-[0-9a-f]{32}$")) and .vectorKey == (.metadata.runId + "/" + .metadata.summaryId)
    and (.metadata.summaryId | length) <= 48 and (.text | length) >= 1 and (.text | length) <= 8192
    and (.textHash | test("^sha256:[0-9a-f]{64}$")) and .metadata.schemaVersion == "semantic-context-v1"
    and (.metadata | has("embeddingModel") or has("textHash") | not)' >/dev/null || { bad=1; echo "field rule"; }
  text="$(printf '%s' "$b" | jq -j '.text')"
  want="sha256:$(printf '%s' "$text" | shasum -a 256 | cut -d' ' -f1)"
  [[ "$(printf '%s' "$b" | jq -r '.textHash')" == "$want" ]] || { bad=1; echo "textHash mismatch"; }
done <"$ED/messages.jsonl"
if [[ $bad -eq 0 ]]; then pass "enqueue: every body follows embedding-job-v1 (key order, sorted metadata, textHash, vectorKey, runId)"; else fail "enqueue: embedding-job-v1 body format" "see above"; fi
SD="$(find "$T" -name batches.jsonl | head -1)"
if [[ -n "$SD" ]] && jq -e -s 'map(.[]) | length == 23 and all(.MessageAttributes.schemaVersion == {DataType: "String", StringValue: "embedding-job-v1"})' "$SD" >/dev/null; then
  pass "enqueue: every message carries the schemaVersion attribute"
else
  fail "enqueue: every message carries the schemaVersion attribute" "${SD:-no batches file}"
fi
if jq -e '. == {totalQueries: 0}' "$ED/counters.json" >/dev/null && [[ -s "$ED/SHA256SUMS" ]] && [[ -f "$ED/preflight.json" && -f "$ED/provenance.json" ]]; then
  pass "enqueue: counters.json {\"totalQueries\": 0}, SHA256SUMS, preflight and provenance records"
else
  fail "enqueue: result records" "$(ls "$ED")"
fi
if (cd "$ED" && shasum -a 256 -c SHA256SUMS >/dev/null 2>&1); then pass "enqueue: SHA256SUMS verifies"; else fail "enqueue: SHA256SUMS verifies" "mismatch"; fi
run_clean "$T/enq2.log" "EMU_RUN_UTC=$(basename "$(dirname "$(dirname "$ED")")")" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1 >"$T/enq2.out" 2>&1
rc=$?
expect "enqueue: an existing results directory is never reused" 2 "$T/enq2.out" "$rc" 'never overwritten'

# ================================================================= collector against a depth sequence
printf '5 0 0\n2 3 0\n0 1 1\n0 0 1\n0 0 1\n0 0 1\n' >"$T/depth.seq"
run_clean "$T/dep.log" "STUB_MODE=depth" "STUB_DEPTH_SEQ=$T/depth.seq" -- bash "$BIN/c-depth-collector.sh" "${COMMON[@]}" \
  --queue-url "$Q" --dlq-url "$D" --interval-seconds 1 --duration-seconds 30 --stop-when-drained >"$T/dep.out" 2>&1
rc=$?
expect "collector: stops when drained" 0 "$T/dep.out" "$rc" 'queue drained'
DD="$(find "$T/results" -type d -path '*c-backlog/depth' | head -1)"
rows="$(tail -n +2 "$DD/depth.csv" | wc -l | tr -d ' ')"
if [[ "$rows" == 5 ]] && head -1 "$DD/depth.csv" | grep -q '^utc,epoch,sample,visible,not_visible,delayed,dlq_visible,dlq_not_visible,queue_exit,dlq_exit$' &&
  sed -n 2p "$DD/depth.csv" | grep -E -q '^20[0-9-]+T[0-9:]+Z,[0-9]+,1,5,0,0,0,0,0,0$' && sed -n 4p "$DD/depth.csv" | grep -q ',3,0,1,0,1,0,0,0$'; then
  pass "collector: 5 UTC-stamped rows (non-empty, then two empty samples) with the DLQ column"
else
  fail "collector: CSV rows" "$(cat "$DD/depth.csv" | tr '\n' '|')"
fi

# ================================================================= stand-in consumer
mk_msg() { # mk_msg <id> <body json string>
  jq -cn --arg id "$1" --arg b "$2" '{MessageId: $id, ReceiptHandle: ("rh-" + $id), Body: $b, Attributes: {ApproximateReceiveCount: "1"}}'
}
B1="$(sed -n 1p "$ED/messages.jsonl")"
B2="$(sed -n 2p "$ED/messages.jsonl")"
{
  jq -cn --argjson a "$(mk_msg m1 "$B1")" --argjson b "$(mk_msg m2 '{"schemaVersion":"embedding-job-v1","jobId":"poison"')" '{Messages: [$a, $b]}'
  jq -cn --argjson a "$(mk_msg m3 "$B2")" '{Messages: [$a]}'
} >"$T/receive.seq"
run_clean "$T/con.log" "STUB_MODE=consumer" "STUB_RECEIVE_FILE=$T/receive.seq" -- bash "$BIN/c-standin-consumer.sh" "${COMMON[@]}" \
  --queue-url "$Q" --rate 50 --wait-seconds 0 --empty-receives-to-stop 2 >"$T/con.out" 2>&1
rc=$?
expect "consumer: drains valid messages, leaves the malformed one" 0 "$T/con.out" "$rc" 'STAND-IN consumer done: 2 deleted, 1 left on the queue'
CD="$(find "$T/results" -type d -path '*c-backlog/consumer' | head -1)"
if [[ "$(grep -c ',yes,deleted,0$' "$CD/consumed.csv")" == 2 && "$(grep -c ',no,left-on-queue,-$' "$CD/consumed.csv")" == 1 ]] &&
  jq -e '.consumer | startswith("STAND-IN")' "$CD/params.json" >/dev/null; then
  pass "consumer: consumed.csv (2 deleted, 1 left) and the STAND-IN label"
else
  fail "consumer: consumed.csv" "$(tr '\n' '|' <"$CD/consumed.csv")"
fi

# ================================================================= F against a stateful stub
run_clean "$T/f.log" "STUB_MODE=f" -- bash "$BIN/f-poison.sh" "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" \
  --queue-arn arn:aws:sqs:us-east-1:000000000000:scholarchain-emulator-embedding-jobs \
  --dlq-arn arn:aws:sqs:us-east-1:000000000000:scholarchain-emulator-embedding-jobs-dlq --max-seconds 60 >"$T/f.out" 2>&1
rc=$?
expect "F: poison message to the DLQ and back" 0 "$T/f.out" "$rc" 'receives before DLQ 3, reached DLQ yes, move task COMPLETED, back yes'
FD="$(find "$T/results" -type d -path '*f-poison/run' | head -1)"
if jq -e '.receivesBeforeDlq == 3 and .reachedDlq and .sameMessageIdInDlq and .moveTaskStatus == "COMPLETED" and .backInSourceQueue and (.notImplemented501 | not)' "$FD/result.json" >/dev/null &&
  [[ "$(grep -c ',received,poison-mid-1,' "$FD/timeline.csv")" == 3 ]]; then
  pass "F: result.json and three receive rows with ApproximateReceiveCount"
else
  fail "F: result.json" "$(cat "$FD/result.json" 2>/dev/null | tr '\n' ' ')"
fi
if grep -q 'start-message-move-task --source-arn arn:aws:sqs:us-east-1:000000000000:scholarchain-emulator-embedding-jobs-dlq' "$T/f.log"; then
  pass "F: redrive uses StartMessageMoveTask from the DLQ"
else
  fail "F: redrive call" "$(grep move "$T/f.log")"
fi

# ================================================================= Stage 1 inventory on the fixture
mkdir -p "$T/inv1" "$T/inv2"
run_clean "$T/inv.log" -- bash "$BIN/stage1-inventory.sh" "$FIX/stage1" --out "$T/inv1" >"$T/inv.out" 2>&1
rc=$?
expect "inventory: runs on the fixture" 0 "$T/inv.out" "$rc" 'inventory:'
inv_status() { awk -F'\t' -v a="$1" '$1 == a { print $5 "|" $6 "|" $7 "|" $8 }' "$T/inv1/inventory.tsv"; }
check_inv() { # check_inv <address> <status|http|code|attempts>
  local got
  got="$(inv_status "$1")"
  if [[ "$got" == "$2" ]]; then pass "inventory: $1 -> $2"; else fail "inventory: $1" "got '$got', expected '$2'"; fi
}
check_inv 'module.foundation.aws_sns_topic.alerts' 'CREATED|||0'
check_inv 'module.foundation.aws_budgets_budget.monthly["cost-before-credits"]' 'FAILED|501|NotImplemented|1'
check_inv 'module.foundation.aws_sns_topic_policy.alerts' 'NOT ATTEMPTED|||0'
check_inv 'module.foundation.aws_iam_role.readonly' 'CREATED|500|ServiceFailure|1'
check_inv 'module.runtime.data.aws_cloudfront_cache_policy.disabled' 'FAILED|501|NotImplemented|1'
check_inv 'module.runtime' 'NOT ATTEMPTED (plan failed)|501|NotImplemented|0'
check_inv 'module.data_lake.aws_s3_bucket.this["raw"]' 'FAILED|||0'
if jq -e '.byStatus == {"CREATED": 2, "FAILED": 3, "NOT ATTEMPTED": 1, "NOT ATTEMPTED (plan failed)": 1} and .httpStatusOfFailures == {"501": 3}' "$T/inv1/inventory-summary.json" >/dev/null; then
  pass "inventory: summary counts by status and HTTP status"
else
  fail "inventory: summary counts" "$(jq -c '.byStatus, .httpStatusOfFailures' "$T/inv1/inventory-summary.json" | tr '\n' ' ')"
fi
if ! grep -q 'aws_iam_policy_document' "$T/inv1/inventory.tsv"; then pass "inventory: data reads that did not fail are not rows"; else fail "inventory: data reads" "listed"; fi
run_clean "$T/inv.log" -- bash "$BIN/stage1-inventory.sh" "$FIX/stage1" --out "$T/inv2" >/dev/null 2>&1
if cmp -s "$T/inv1/inventory.tsv" "$T/inv2/inventory.tsv" && cmp -s "$T/inv1/inventory-summary.json" "$T/inv2/inventory-summary.json"; then
  pass "inventory: reproducible (byte-identical on a second run)"
else
  fail "inventory: reproducible" "differs"
fi

# ================================================================= analysis on the committed fixture
S="$FIX/session/20261119T000000Z"
run_clean "$T/an.log" -- bash "$BIN/analyse.sh" "$S" --out "$T/summary1.md" >"$T/an.out" 2>&1
rc=$?
expect "analysis: runs on the fixture session" 0 "$T/an.out" "$rc" 'wrote'
an_has() {
  if grep -F -q -- "$2" "$T/summary1.md"; then pass "analysis: $1"; else fail "analysis: $1" "missing: $2"; fi
}
an_has "messages requested" '| messages requested | 23 |'
an_has "messages sent and failed" '| messages sent (Successful) | 21 |'
an_has "depth samples skip the failed sample" '| depth samples (with both values) | 9 |'
an_has "peak backlog" '| peak backlog (visible + in flight) | 200 |'
an_has "first sample at the peak" '| first sample at the peak (UTC) | 2026-11-19T00:00:05Z |'
an_has "first drained sample" '| first drained sample (UTC) | 2026-11-19T00:00:40Z |'
an_has "drain start is the first stand-in delete (R1 finding 6)" '| drain start: first stand-in delete (UTC) | 2026-11-19T00:00:10Z |'
an_has "drain seconds from the first delete (R1 finding 6)" '| drain seconds (first delete to first drained sample) | 30 |'
an_has "drain definition stated in summary.md (R1 finding 6)" 'Drain seconds = the first depth sample with visible 0 and in flight 0 at or after the first stand-in delete'
an_has "max DLQ" '| max DLQ visible | 1 |'
an_has "deleted count excludes the failed delete" '| messages deleted by the stand-in | 10 |'
an_has "achieved rate" '| achieved delete rate (msg/s) | 0.45 |'
an_has "F receives" '| receives before the DLQ | 3 | 3 (maxReceiveCount 3) |'
an_has "F redrive" '| StartMessageMoveTask status | COMPLETED | COMPLETED |'
an_has "IAM real-AWS cell is cited" 'run-status.md:74'
an_has "absent stage reported, not dropped" 'Stage 1 was not run in this session'
an_has "raw file list with sha256" "| \`c-backlog/depth/depth.csv\` | \`$(shasum -a 256 "$S/c-backlog/depth/depth.csv" | cut -d' ' -f1)\` |"
run_clean "$T/an.log" -- bash "$BIN/analyse.sh" "$S" --out "$T/summary2.md" >/dev/null 2>&1
if cmp -s "$T/summary1.md" "$T/summary2.md"; then pass "analysis: reproducible (byte-identical)"; else fail "analysis: reproducible" "$(diff "$T/summary1.md" "$T/summary2.md" | head -5)"; fi
run_clean "$T/an.log" -- bash "$BIN/analyse.sh" "$S" --out "$T/summary1.md" >"$T/an3.out" 2>&1
rc=$?
expect "analysis: refuses to overwrite an existing summary" 2 "$T/an3.out" "$rc" 'never overwritten'
if [[ ! -e "$S/summary.md" ]]; then pass "analysis: the fixture directory is not modified"; else fail "analysis: fixture modified" "summary.md appeared"; fi

# ================================================================= R4 redaction
RAW="key ${KEY_ID} secret ${SECRET} sha 0b1d7d39b09790bf97336b7d467fbfc1fb03536d acct 000000000000
{\"AccessKeyId\": \"ASIA$(printf 'A%.0s' $(seq 16))\", \"SecretAccessKey\": \"abc/def+ghi\", \"SessionToken\": \"tok-xyz\"}
aws_secret_access_key = ${SECRET}
Credential=${KEY_ID}/20261119/us-east-1/s3/aws4_request, path $T/home/.config/x"
RED="$(env -i HOME="$T/home" PATH="$SYS" bash -c ". '$BIN/lib/common.sh'; emu_redact" <<<"$RAW")"
if ! grep -q -- "$KEY_ID" <<<"$RED" && ! grep -q -- "$SECRET" <<<"$RED" && ! grep -q 'tok-xyz' <<<"$RED" &&
  ! grep -q 'abc/def' <<<"$RED" && ! grep -q "$T/home" <<<"$RED" && ! grep -q 'ASIAAAAA' <<<"$RED" &&
  grep -q '0b1d7d39b09790bf97336b7d467fbfc1fb03536d' <<<"$RED" && grep -q 'acct 000000000000' <<<"$RED" && grep -q 'path ~/.config/x' <<<"$RED"; then
  pass "redaction: keys, secrets, session token, SigV4 scope and home path removed; Git SHA and 000000000000 kept"
else
  fail "redaction" "$RED"
fi
mkdir -p "$T/rc-clean" "$T/rc-dirty"
printf 'nothing to see, account 000000000000\n' >"$T/rc-clean/a.txt"
printf 'line one\nleaked %s here\n' "$KEY_ID" >"$T/rc-dirty/b.txt"
run_clean "$T/rc.log" -- bash "$BIN/redact-check.sh" "$T/rc-clean" >"$T/rc.out" 2>&1
expect "redact-check: clean directory passes" 0 "$T/rc.out" "$?" 'no finding'
run_clean "$T/rc.log" -- bash "$BIN/redact-check.sh" "$T/rc-dirty" >"$T/rc.out" 2>&1
rc=$?
if [[ $rc -eq 4 ]] && grep -q 'b.txt:2' "$T/rc.out" && ! grep -q -- "$KEY_ID" "$T/rc.out"; then
  pass "redact-check: finding reported by file:line, matched text not printed (exit 4)"
else
  fail "redact-check: dirty directory" "exit $rc: $(cat "$T/rc.out")"
fi
printf 'arn:aws:iam::%s:role/x\n' "$OTHER_ACCOUNT" >"$T/rc-dirty/c.txt"
run_clean "$T/rc.log" -- bash "$BIN/redact-check.sh" "$T/rc-dirty" >"$T/rc.out" 2>&1
if grep -q 'other 12-digit account ID.*c.txt:1' "$T/rc.out"; then pass "redact-check: another 12-digit account ID is a finding"; else fail "redact-check: account ID" "$(cat "$T/rc.out")"; fi

# ================================================================= static rails R1, R3, R6
TF="$EMU/terraform"
nc() { grep -h -v -E '^[[:space:]]*#' "$@"; } # non-comment lines
if nc "$TF/providers.tf" | grep -q 'allowed_account_ids = \["000000000000"\]'; then pass "R1: provider allowed_account_ids = [\"000000000000\"]"; else fail "R1: allowed_account_ids" "missing"; fi
if nc "$TF"/*.tf | grep -E -q 'skip_requesting_account_id|skip_credentials_validation'; then fail "R1: the account check is never skipped" "a skip_* setting is present"; else pass "R1: the account check is never skipped (no skip_requesting_account_id, no skip_credentials_validation)"; fi
if nc "$TF"/*.tf | grep -E -q '(access_key|secret_key|token|profile|shared_credentials_files)[[:space:]]*='; then fail "R1/R4: no credential setting in the provider" "found"; else pass "R1/R4: no credential setting in the provider"; fi
# Every service the modules (and this root) call must have an endpoints {} entry.
svc_of() {
  case "$1" in
    aws_cloudwatch_log_*) echo logs ;;
    aws_cloudwatch_event_*) echo events ;;
    aws_cloudwatch_metric_alarm | aws_cloudwatch_dashboard) echo cloudwatch ;;
    aws_sqs_*) echo sqs ;;
    aws_iam_*) echo iam ;;
    aws_ecs_*) echo ecs ;;
    aws_appautoscaling_*) echo appautoscaling ;;
    aws_secretsmanager_*) echo secretsmanager ;;
    aws_sfn_*) echo sfn ;;
    aws_vpc | aws_vpc_* | aws_default_security_group | aws_internet_gateway | aws_subnet | aws_route | aws_route_table | aws_route_table_association | aws_flow_log | aws_ec2_* | aws_security_group) echo ec2 ;;
    aws_ecr_*) echo ecr ;;
    aws_lb | aws_lb_*) echo elbv2 ;;
    aws_elb_service_account) echo elb ;;
    aws_cloudfront_*) echo cloudfront ;;
    aws_neptune_*) echo neptune ;;
    aws_sns_*) echo sns ;;
    aws_budgets_*) echo budgets ;;
    aws_ce_*) echo ce ;;
    aws_dynamodb_*) echo dynamodb ;;
    aws_s3vectors_*) echo s3vectors ;;
    aws_s3_*) echo s3 ;;
    aws_cloudtrail) echo cloudtrail ;;
    aws_caller_identity) echo sts ;;
    aws_partition) echo none ;;
    *) echo UNMAPPED ;;
  esac
}
types="$(cat "$REPO"/infra/terraform/modules/*/main.tf "$TF"/*.tf | grep -o -E '^(resource|data) "aws_[a-z0-9_]+"' | sed -E 's/^(resource|data) "//; s/"$//' | sort -u)"
missing=""
services=""
for t in $types; do
  s="$(svc_of "$t")"
  if [[ "$s" == UNMAPPED ]]; then missing="${missing} ${t}(unmapped)"; continue; fi
  [[ "$s" == none ]] && continue
  services="${services} ${s}"
  nc "$TF/providers.tf" | grep -E -q "^[[:space:]]+${s}[[:space:]]+= var\.emulator_endpoint$" || missing="${missing} ${t}->${s}"
done
if [[ -z "$missing" ]]; then
  pass "R1: every service the modules call has endpoints {} = var.emulator_endpoint ($(printf '%s\n' $services | sort -u | tr '\n' ' '))"
else
  fail "R1: endpoints {} coverage" "$missing"
fi
# Also STS for the provider's own account check, and RDS (the Neptune API family).
for s in sts rds; do
  if nc "$TF/providers.tf" | grep -E -q "^[[:space:]]+${s}[[:space:]]+= var\.emulator_endpoint$"; then pass "R1: endpoints {} has ${s}"; else fail "R1: endpoints {} has ${s}" "missing"; fi
done
if nc "$TF/providers.tf" | awk '/endpoints \{/,/\}/' | grep -E '=' | grep -v -q 'var\.emulator_endpoint'; then
  fail "R1: every endpoints {} value is var.emulator_endpoint" "another value"
else
  pass "R1: every endpoints {} value is var.emulator_endpoint"
fi
if nc "$TF/variables.tf" | grep -F -q 'regex("^https://127\\.0\\.0\\.1:[0-9]{1,5}$", var.emulator_endpoint)'; then pass "R1: emulator_endpoint is validated as https://127.0.0.1:<port>"; else fail "R1: emulator_endpoint validation" "missing"; fi
bad_src="$(nc "$TF/main.tf" | grep -E '^[[:space:]]*source[[:space:]]*=' | grep -v -E 'source[[:space:]]*= "\.\./\.\./\.\./infra/terraform/modules/[a-z-]+"' || true)"
nsrc="$(nc "$TF/main.tf" | grep -c -E '^[[:space:]]*source[[:space:]]*=')"
if [[ -z "$bad_src" && "$nsrc" == 12 ]]; then pass "R3: the 12 course modules by relative source"; else fail "R3: module sources" "${nsrc} sources; bad: ${bad_src}"; fi
for m in $(nc "$TF/main.tf" | sed -n -E 's#^[[:space:]]*source[[:space:]]*= "\.\./\.\./\.\./(infra/terraform/modules/[a-z-]+)"#\1#p'); do
  [[ -f "$REPO/$m/main.tf" ]] || fail "R3: module $m exists" "missing"
done
if nc "$TF"/*.tf | grep -E -q 'envs/course|course\.local\.tfvars|course\.tfvars|terraform\.tfstate|(^|[^a-z_])import[[:space:]]*\{'; then
  fail "R3: no course state, tfvars or import" "found a reference"
else
  pass "R3: no reference to envs/course, course tfvars, a state file or an import block"
fi
if nc "$TF/versions.tf" | grep -E -q 'backend "local" \{\}' && ! nc "$TF/versions.tf" | grep -q 'path'; then pass "R3: local backend with the path given at init (target/aws-emulator/<UTC>)"; else fail "R3: backend" "not an empty local backend"; fi
if grep -q 'TF_DATA_DIR="${STATE_DIR}/.terraform"' "$BIN/stage1-apply.sh" && grep -q 'STATE_DIR="${EMU_TARGET_ROOT}/${RUN_UTC}"' "$BIN/stage1-apply.sh" &&
  grep -q 'EMU_TARGET_ROOT="${EMU_TARGET_ROOT:-${EMU_REPO_ROOT}/target/aws-emulator}"' "$BIN/lib/common.sh"; then
  pass "R3: state and .terraform/ under target/aws-emulator/<UTC>/"
else
  fail "R3: state location" "stage1-apply.sh does not set it"
fi
if (cd "$REPO" && git check-ignore -q target/aws-emulator/x/terraform.tfstate); then pass "R3: target/aws-emulator/ is gitignored by the existing target/ rule"; else fail "R3: gitignore" "not ignored"; fi
if cmp -s "$TF/.terraform.lock.hcl" "$REPO/infra/terraform/envs/course/.terraform.lock.hcl"; then pass "R3: provider lock file equals the course lock file (init -lockfile=readonly)"; else fail "R3: lock file" "differs"; fi
if grep -q -- '-lockfile=readonly' "$BIN/stage1-apply.sh"; then pass "R3: init uses -lockfile=readonly"; else fail "R3: init lockfile" "missing"; fi
if grep -q -- '-auto-approve' "$BIN"/*.sh; then fail "R7: no auto-approve" "found"; else pass "R7: stage1 applies only its saved plans (no auto-approve)"; fi
# R2: every script that calls aws or terraform sources the preflight before its first such call.
for s in stage1-apply.sh stage1-iam-probe.sh c-enqueue.sh c-depth-collector.sh c-standin-consumer.sh f-poison.sh; do
  pl="$(grep -n 'preflight.sh" || exit 3' "$BIN/$s" | head -1 | cut -d: -f1)"
  fl="$(grep -n -E '^[^#]*(emu_aws_to |terraform -chdir|aws (sqs|s3api|iam|sts|ec2|secretsmanager) |^[[:space:]]*call )' "$BIN/$s" | head -1 | cut -d: -f1)"
  if [[ -n "$pl" && -n "$fl" && "$pl" -lt "$fl" ]]; then pass "R2: $s sources preflight (line $pl) before its first AWS/Terraform call (line $fl)"; else fail "R2: $s preflight order" "preflight ${pl:-none}, first call ${fl:-none}"; fi
done
# R6: telemetry off in every documented start command.
for f in "$EMU/README.md" "$EMU/demo-checklist.md"; do
  n_run="$(grep -c 'docker run' "$f" || true)"
  n_off="$(grep 'docker run' "$f" | grep -c -- '--telemetry off' || true)"
  n_env="$(grep 'docker run' "$f" | grep -c 'EMULATOR_TELEMETRY=off' || true)"
  if [[ "$n_run" -ge 1 && "$n_run" == "$n_off" && "$n_run" == "$n_env" ]]; then
    pass "R6: $(basename "$f"): every docker run line has --telemetry off and EMULATOR_TELEMETRY=off ($n_run)"
  else
    fail "R6: $(basename "$f") telemetry" "docker run ${n_run}, --telemetry off ${n_off}, env ${n_env}"
  fi
done
if grep -E -q '^ARG EMULATOR_VERSION=[0-9]+\.[0-9]+\.[0-9]+$' "$EMU/Dockerfile" && ! nc "$EMU/Dockerfile" | grep -q 'latest'; then
  pass "Dockerfile: the emulator version is pinned (no floating latest)"
else
  fail "Dockerfile: version pin" "not pinned"
fi
if nc "$EMU/Dockerfile" | grep -q '^FROM public.ecr.aws/amazonlinux/amazonlinux:2023-minimal$'; then pass "Dockerfile: documented base image"; else fail "Dockerfile: base image" "differs"; fi

# ================================================================= repair R1 (code-reviewer findings 1-8)
# --- finding 1: redact-check allow-lists named AWS-owned principals; quoted account values count
mkdir -p "$T/rc-stage1" "$T/rc-acct1" "$T/rc-acct2" "$T/rc-acct3"
printf '{"principals":[{"identifiers":["arn:aws:iam::127311923021:root"],"type":"AWS"}],"resources":["arn:aws:s3:::b/logs/alb/AWSLogs/000000000000/*"]}\n' >"$T/rc-stage1/01-data-lake.plan.json"
run_clean "$T/rc.log" -- bash "$BIN/redact-check.sh" "$T/rc-stage1" >"$T/rc.out" 2>&1
rc=$?
if [[ $rc -eq 0 ]] && grep -q 'INFO (AWS-owned principal: Elastic Load Balancing, us-east-1).*01-data-lake.plan.json:1' "$T/rc.out" && grep -q 'no finding' "$T/rc.out"; then
  pass "R1-1 redact-check: the provider's us-east-1 ELB principal in a Stage 1 plan is INFO, not a finding"
else
  fail "R1-1 redact-check: ELB principal" "exit $rc: $(tr '\n' ' ' <"$T/rc.out")"
fi
printf '{"UserId":"x","Account":"%s","Arn":"arn:aws:iam::000000000000:user/emulator"}\n' "$OTHER_ACCOUNT" >"$T/rc-acct1/ident.json"
printf '{"Account": "%s"}\n' "$OTHER_ACCOUNT" >"$T/rc-acct2/ident.json"
printf '{"owner":"127311923021"}\n' >"$T/rc-acct3/x.json"
for d in rc-acct1 rc-acct2 rc-acct3; do
  run_clean "$T/rc.log" -- bash "$BIN/redact-check.sh" "$T/$d" >"$T/rc.out" 2>&1
  rc=$?
  if [[ $rc -eq 4 ]] && grep -q 'FINDING (other 12-digit account ID)' "$T/rc.out" && ! grep -q "$OTHER_ACCOUNT" "$T/rc.out"; then
    pass "R1-1 redact-check: quoted account value is a finding ($d)"
  else
    fail "R1-1 redact-check: quoted account value ($d)" "exit $rc: $(tr '\n' ' ' <"$T/rc.out")"
  fi
done

# --- finding 2: optional assume-role path; the identity of every run is recorded
SUBMITTER="arn:aws:iam::000000000000:role/scholarchain-emulator-embedding-job-submitter"
WORKER="arn:aws:iam::000000000000:role/scholarchain-emulator-embedding-worker-task"
run_clean "$T/role.log" "EMU_RUN_UTC=20261119T010101Z" "STUB_TEMP_SECRET=stub-temp-secret-$$" "STUB_TEMP_TOKEN=stub-temp-token-$$" -- \
  bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 3 --as-role "$SUBMITTER" >"$T/role.out" 2>&1
rc=$?
RD="$T/results/20261119T010101Z/c-backlog/enqueue"
if [[ $rc -eq 0 ]] && jq -e --arg r "$SUBMITTER" '.mode == "assumed-role" and .roleArn == $r and .policyNamed == true and (.callerArn | startswith("arn:aws:sts::000000000000:assumed-role/scholarchain-emulator-embedding-job-submitter/"))' "$RD/identity.json" >/dev/null 2>&1; then
  pass "R1-2 enqueue --as-role: identity.json records the assumed submitter role (policyNamed true)"
else
  fail "R1-2 enqueue --as-role identity" "exit $rc: $(tr '\n' ' ' <"$T/role.out" | cut -c1-300)"
fi
if [[ "$(grep -c 'sqs send-message-batch .* \[session-token\]$' "$T/role.log")" == 1 ]] && ! grep 'sqs send-message-batch' "$T/role.log" | grep -v -q 'session-token' &&
  grep -q 'sts assume-role .*--role-arn '"$SUBMITTER" "$T/role.log"; then
  pass "R1-2 enqueue --as-role: every SendMessageBatch is signed with the assumed role's temporary credentials"
else
  fail "R1-2 enqueue --as-role calls" "$(tr '\n' '|' <"$T/role.log" | cut -c1-400)"
fi
if [[ -d "$RD" ]] && ! grep -R -q -e "stub-temp-secret-$$" -e "stub-temp-token-$$" "$RD"; then
  pass "R1-2 enqueue --as-role: the temporary credentials are written nowhere"
else
  fail "R1-2 temporary credentials" "found in $RD (or no results)"
fi
run_clean "$T/role2.log" "EMU_RUN_UTC=20261119T010102Z" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1 >"$T/role2.out" 2>&1
if jq -e '.mode == "emulator-user" and (.queuePolicy | test("bypasses"))' "$T/results/20261119T010102Z/c-backlog/enqueue/identity.json" >/dev/null 2>&1; then
  pass "R1-2 enqueue without --as-role: identity.json records the emulator user and the policy bypass"
else
  fail "R1-2 identity without --as-role" "$(cat "$T/results/20261119T010102Z/c-backlog/enqueue/identity.json" 2>&1 | head -3)"
fi
arg "R1-2 enqueue --as-role of another account" 2 'as-role must be' c-enqueue.sh "${COMMON[@]}" --queue-url "$Q" --as-role "arn:aws:iam::${OTHER_ACCOUNT}:role/x"
run_clean "$T/role3.log" "EMU_RUN_UTC=20261119T010103Z" "STUB_ASSUME_FAIL=1" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1 --as-role "$SUBMITTER" >"$T/role3.out" 2>&1
rc=$?
if [[ $rc -eq 4 ]] && jq -e '.mode == "assume-failed" and .errorCode == "AccessDenied"' "$T/results/20261119T010103Z/c-backlog/enqueue/identity.json" >/dev/null 2>&1 &&
  ! grep -q 'send-message-batch' "$T/role3.log"; then
  pass "R1-2 enqueue --as-role, assume refused: exit 4, recorded, no message sent (no silent fallback)"
else
  fail "R1-2 assume refused" "exit $rc: $(tr '\n' ' ' <"$T/role3.out" | cut -c1-300)"
fi
: >"$T/empty.seq"
run_clean "$T/role4.log" "EMU_RUN_UTC=20261119T010104Z" "STUB_MODE=consumer" "STUB_RECEIVE_FILE=$T/empty.seq" -- bash "$BIN/c-standin-consumer.sh" "${COMMON[@]}" \
  --queue-url "$Q" --rate 5 --wait-seconds 0 --empty-receives-to-stop 1 --as-role "$WORKER" >"$T/role4.out" 2>&1
rc=$?
if [[ $rc -eq 0 ]] && grep -q 'sqs receive-message .* \[session-token\]$' "$T/role4.log" &&
  jq -e --arg r "$WORKER" '.mode == "assumed-role" and .roleArn == $r' "$T/results/20261119T010104Z/c-backlog/consumer/identity.json" >/dev/null 2>&1; then
  pass "R1-2 consumer --as-role: receives with the worker role; identity recorded"
else
  fail "R1-2 consumer --as-role" "exit $rc: $(tr '\n' ' ' <"$T/role4.out" | cut -c1-300)"
fi
if grep -q 'is not evidence that the calls pass the queue policy on AWS' "$EMU/README.md" && grep -q -- '--as-role' "$EMU/README.md"; then
  pass "R1-2 README: documents the policy bypass and the --as-role path"
else
  fail "R1-2 README" "missing"
fi

# --- finding 3 (and 2 for F): an F run that fails still writes result.json, counters.json, SHA256SUMS
FA=(--queue-arn arn:aws:sqs:us-east-1:000000000000:scholarchain-emulator-embedding-jobs --dlq-arn arn:aws:sqs:us-east-1:000000000000:scholarchain-emulator-embedding-jobs-dlq)
run_clean "$T/f501.log" "EMU_RUN_UTC=20261119T020202Z" "STUB_MODE=f" "STUB_F_SEND_501=1" -- bash "$BIN/f-poison.sh" "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" \
  "${FA[@]}" --max-seconds 30 --as-role "$WORKER" >"$T/f501.out" 2>&1
rc=$?
F5D="$T/results/20261119T020202Z/f-poison/run"
if [[ $rc -eq 4 ]] && jq -e '.status == "FAILED" and .failedStep == "send-message" and .errorCode == "NotImplemented" and .httpStatus == "501"' "$F5D/result.json" >/dev/null 2>&1; then
  pass "R1-3 F 501 on send-message: exit 4, result.json FAILED at send-message, NotImplemented, 501"
else
  fail "R1-3 F 501 result" "exit $rc: $(cat "$F5D/result.json" 2>&1 | tr '\n' ' ' | cut -c1-300)"
fi
if jq -e '. == {totalQueries: 0}' "$F5D/counters.json" >/dev/null 2>&1 && grep -q ' result.json$' "$F5D/SHA256SUMS" 2>/dev/null &&
  (cd "$F5D" && shasum -a 256 -c SHA256SUMS >/dev/null 2>&1); then
  pass "R1-3 F 501: counters.json and a verifying SHA256SUMS that covers result.json"
else
  fail "R1-3 F 501 records" "$(ls "$F5D" 2>&1 | tr '\n' ' ')"
fi
if jq -e --arg r "$WORKER" '.mode == "per-step" and .steps["receive-delete"].identity == "assumed-role" and .steps["receive-delete"].roleArn == $r
    and .steps["receive-delete"].policyNamed == true and .steps.send.identity == "emulator-user" and .steps.send.policyNamed == false
    and .steps["queue-attributes"].identity == "emulator-user" and .steps["move-task"].identity == "emulator-user"' "$F5D/identity.json" >/dev/null 2>&1; then
  pass "R2-N2 F --as-role only: the worker signs receive/delete; the send is recorded as the emulator user (policyNamed false); attributes and move task as the emulator user"
else
  fail "R1-2 F --as-role identity" "$(cat "$F5D/identity.json" 2>&1 | head -3)"
fi
run_clean "$T/an5.log" -- bash "$BIN/analyse.sh" "$T/results/20261119T020202Z" --out "$T/summary-f501.md" >/dev/null 2>&1
if grep -F -q 'run started but failed at send-message (NotImplemented, HTTP 501)' "$T/summary-f501.md" 2>/dev/null && ! grep -q 'Experiment F was not rehearsed' "$T/summary-f501.md" &&
  grep -F -q '| run status | FAILED at send-message | COMPLETED |' "$T/summary-f501.md"; then
  pass "R1-3 analysis: a failed F run is reported as started-but-failed, not dropped"
else
  fail "R1-3 analysis of a failed F run" "$(grep -A3 'Experiment F' "$T/summary-f501.md" 2>&1 | tr '\n' ' ' | cut -c1-300)"
fi
mkdir -p "$T/sess-crash/20261119T030303Z/f-poison/run"
printf 'utc,epoch,event,message_id,receive_count,detail\n2026-11-19T03:03:03Z,1795057383,sent,m,,x\n' >"$T/sess-crash/20261119T030303Z/f-poison/run/timeline.csv"
run_clean "$T/an6.log" -- bash "$BIN/analyse.sh" "$T/sess-crash/20261119T030303Z" --out "$T/summary-crash.md" >/dev/null 2>&1
if grep -F -q 'run started but failed before writing result.json' "$T/summary-crash.md" 2>/dev/null; then
  pass "R1-3 analysis: an F directory without result.json is reported as started-but-failed"
else
  fail "R1-3 analysis of an F crash" "$(grep -A2 'Experiment F' "$T/summary-crash.md" 2>&1 | tr '\n' ' ')"
fi
run_clean "$T/fne.log" "EMU_RUN_UTC=20261119T020203Z" "STUB_MODE=f" "STUB_F_QDEPTH=3" -- bash "$BIN/f-poison.sh" "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" \
  "${FA[@]}" --max-seconds 30 >"$T/fne.out" 2>&1
rc=$?
if [[ $rc -eq 4 ]] && jq -e '.status == "FAILED" and .failedStep == "precheck-not-empty"' "$T/results/20261119T020203Z/f-poison/run/result.json" >/dev/null 2>&1 &&
  ! grep -q 'sqs send-message ' "$T/fne.log"; then
  pass "R2-N3 F refusal on a non-empty queue: exit 4 (failed after start), result.json FAILED at precheck-not-empty, nothing sent"
else
  fail "R1-3 F non-empty refusal" "exit $rc: $(tr '\n' ' ' <"$T/fne.out" | cut -c1-300)"
fi

# --- finding 4: a failed DLQ read never reports the job queue's depth as the DLQ's
run_clean "$T/fdlq.log" "EMU_RUN_UTC=20261119T020204Z" "STUB_MODE=f" "STUB_F_QDEPTH=7" "STUB_F_DLQ_ATTR_FAIL=1" -- bash "$BIN/f-poison.sh" "${COMMON[@]}" \
  --queue-url "$Q" --dlq-url "$D" "${FA[@]}" --max-seconds 30 --allow-nonempty >"$T/fdlq.out" 2>&1
rc=$?
FDD="$T/results/20261119T020204Z/f-poison/run"
if [[ $rc -eq 4 ]] && ! grep -q 'dlqDepth=7' "$FDD/timeline.csv" 2>/dev/null &&
  jq -e '.failedStep == "dlq-attributes" and .errorCode == "NotImplemented"' "$FDD/result.json" >/dev/null 2>&1 && ! grep -q 'sqs send-message ' "$T/fdlq.log"; then
  pass "R1-4 F: a failed DLQ read stops the run at dlq-attributes; the job queue depth (7) is not reported as the DLQ's"
else
  fail "R1-4 F DLQ read" "exit $rc: $(cat "$FDD/timeline.csv" 2>&1 | tr '\n' '|' | cut -c1-300)"
fi

# ================================================================= repair R2 (re-review N1-N3)
# --- N1: an assume that "succeeds" without usable credentials, or as another caller, is a failure
for case in "EMPTY:STUB_ASSUME_EMPTY=1:EmptyCredentials:20261119T050501Z" "MISMATCH:STUB_ASSUME_CALLER_MISMATCH=1:CallerMismatch:20261119T050502Z"; do
  IFS=: read -r cname cenv ccode cutc <<<"$case"
  run_clean "$T/n1.log" "EMU_RUN_UTC=$cutc" "$cenv" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1 --as-role "$SUBMITTER" >"$T/n1.out" 2>&1
  rc=$?
  if [[ $rc -eq 4 ]] && jq -e --arg c "$ccode" '.mode == "assume-failed" and .errorCode == $c' "$T/results/$cutc/c-backlog/enqueue/identity.json" >/dev/null 2>&1 &&
    ! grep -q 'send-message-batch' "$T/n1.log"; then
    pass "R2-N1 assume-role ${cname}: exit 4, identity.json assume-failed ${ccode}, no message sent"
  else
    fail "R2-N1 assume-role ${cname}" "exit $rc; identity: $(tr '\n' ' ' <"$T/results/$cutc/c-backlog/enqueue/identity.json" 2>&1 | cut -c1-200); sends: $(grep -c send-message-batch "$T/n1.log")"
  fi
done
run_clean "$T/n1c.log" "EMU_RUN_UTC=20261119T050503Z" "STUB_MODE=consumer" "STUB_RECEIVE_FILE=$T/empty.seq" "STUB_ASSUME_EMPTY=1" -- bash "$BIN/c-standin-consumer.sh" "${COMMON[@]}" \
  --queue-url "$Q" --rate 5 --wait-seconds 0 --empty-receives-to-stop 1 --as-role "$WORKER" >"$T/n1c.out" 2>&1
rc=$?
if [[ $rc -eq 4 ]] && ! grep -q 'sqs receive-message' "$T/n1c.log"; then
  pass "R2-N1 consumer: empty assume-role credentials -> exit 4, no receive with a fallback identity"
else
  fail "R2-N1 consumer empty credentials" "exit $rc; receives: $(grep -c receive-message "$T/n1c.log")"
fi

# --- N2: F sends as the submitter and consumes as the worker; no credential crosses between them
run_clean "$T/n2.log" "EMU_RUN_UTC=20261119T060601Z" "STUB_MODE=f" "STUB_TEMP_SECRET=stub-temp-secret-$$" "STUB_TEMP_TOKEN=stub-temp-token-$$" -- \
  bash "$BIN/f-poison.sh" "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" "${FA[@]}" --max-seconds 60 \
  --send-as-role "$SUBMITTER" --as-role "$WORKER" >"$T/n2.out" 2>&1
rc=$?
N2D="$T/results/20261119T060601Z/f-poison/run"
expect "R2-N2 F with --send-as-role and --as-role completes" 0 "$T/n2.out" "$rc" 'receives before DLQ 3, reached DLQ yes, move task COMPLETED, back yes'
SK="key=STUBKEY-scholarchain-emulator-embedding-job-submitter"
WK="key=STUBKEY-scholarchain-emulator-embedding-worker-task"
n2bad=""
grep 'sqs send-message ' "$T/n2.log" | grep -q -F "[$SK]" || n2bad="${n2bad} send-not-submitter"
grep 'sqs send-message ' "$T/n2.log" | grep -q -F "$WK" && n2bad="${n2bad} send-has-worker-key"
[[ "$(grep -c 'sqs receive-message ' "$T/n2.log")" -ge 4 ]] || n2bad="${n2bad} too-few-receives"
grep -E 'sqs (receive|delete)-message ' "$T/n2.log" | grep -v -q -F "[$WK]" && n2bad="${n2bad} consume-not-worker"
grep -E 'sqs (receive|delete)-message ' "$T/n2.log" | grep -q -F "$SK" && n2bad="${n2bad} consume-has-submitter-key"
[[ "$(grep -c -E 'sqs delete-message ' "$T/n2.log")" -ge 1 ]] || n2bad="${n2bad} no-cleanup-delete"
grep -E 'sqs (get-queue-attributes|start-message-move-task|list-message-move-tasks) ' "$T/n2.log" | grep -q 'session-token' && n2bad="${n2bad} operator-call-has-role-key"
if [[ -z "$n2bad" ]]; then
  pass "R2-N2 F: send signed by the submitter only, receive/delete by the worker only, attributes and move task by the emulator caller (no key crosses)"
else
  fail "R2-N2 F per-step signing" "$n2bad"
fi
if jq -e --arg s "$SUBMITTER" --arg w "$WORKER" '.mode == "per-step"
    and .steps.send.identity == "assumed-role" and .steps.send.roleArn == $s and .steps.send.policyNamed == true
    and .steps["receive-delete"].roleArn == $w and .steps["receive-delete"].policyNamed == true
    and .steps["queue-attributes"].identity == "emulator-user" and (.steps["queue-attributes"].callerArn | endswith(":user/emulator"))
    and .steps["move-task"].identity == "emulator-user"' "$N2D/identity.json" >/dev/null 2>&1; then
  pass "R2-N2 F identity.json: one identity per step, policyNamed only where the queue policy names it"
else
  fail "R2-N2 F identity.json" "$(tr '\n' ' ' <"$N2D/identity.json" 2>&1 | cut -c1-400)"
fi
if [[ -d "$N2D" ]] && ! grep -R -q -e "stub-temp-secret-$$" -e "stub-temp-token-$$" -e 'STUBKEY-' "$N2D"; then
  pass "R2-N2 F: neither role's temporary credentials are written"
else
  fail "R2-N2 F credentials" "found in $N2D (or no results)"
fi
run_clean "$T/an7.log" -- bash "$BIN/analyse.sh" "$T/results/20261119T060601Z" --out "$T/summary-n2.md" >/dev/null 2>&1
if grep -F -q '| identity (send) | assumed-role arn:aws:iam::000000000000:role/scholarchain-emulator-embedding-job-submitter (the role the queue policy names) |' "$T/summary-n2.md" 2>/dev/null &&
  grep -F -q '| identity (receive-delete) | assumed-role arn:aws:iam::000000000000:role/scholarchain-emulator-embedding-worker-task (the role the queue policy names) |' "$T/summary-n2.md" &&
  grep -F -q '| identity (queue-attributes) | emulator-user arn:aws:iam::000000000000:user/emulator (not restricted by the queue policy) |' "$T/summary-n2.md"; then
  pass "R2-N2 analysis: F identity shown per step"
else
  fail "R2-N2 analysis identity" "$(grep 'identity' "$T/summary-n2.md" 2>&1 | tr '\n' ' ' | cut -c1-300)"
fi
arg "R2-N2 F --send-as-role of another account" 2 'send-as-role must be' f-poison.sh "${COMMON[@]}" --queue-url "$Q" --dlq-url "$D" "${FA[@]}" \
  --send-as-role "arn:aws:iam::${OTHER_ACCOUNT}:role/x"
run_clean "$T/n2w.log" "EMU_RUN_UTC=20261119T060602Z" -- bash "$BIN/c-enqueue.sh" "${COMMON[@]}" --queue-url "$Q" --count 1 --as-role "$WORKER" >"$T/n2w.out" 2>&1
if jq -e '.mode == "assumed-role" and .policyNamed == false and (.queuePolicy | test("NOT the role"))' \
  "$T/results/20261119T060602Z/c-backlog/enqueue/identity.json" >/dev/null 2>&1; then
  pass "R2-N2 enqueue with the worker role: policyNamed false, the note says it is NOT the role the policy names"
else
  fail "R2-N2 enqueue with the wrong role" "$(tr '\n' ' ' <"$T/results/20261119T060602Z/c-backlog/enqueue/identity.json" 2>&1 | cut -c1-300)"
fi
if grep -q -- '--send-as-role' "$EMU/README.md" && grep -q -- '--send-as-role' "$EMU/demo-checklist.md" &&
  ! grep -q 'Calls signed with the role the queue policy names' "$BIN/lib/common.sh"; then
  pass "R2-N2 README and demo-checklist document --send-as-role; no unconditional policy-named label"
else
  fail "R2-N2 docs" "missing --send-as-role, or the unconditional label remains"
fi
if grep -q '4 a step failed after the run started' "$EMU/README.md"; then
  pass "R2-N3 README exit-code table: 4 covers a failure after start (F's non-empty precheck)"
else
  fail "R2-N3 README exit codes" "not updated"
fi

# --- finding 5: the consumer's batch never outlasts half the visibility timeout
batch_case() { # batch_case <rate> <vt> <expected batch>
  local utc
  utc="20261119T0405$(printf '%02d' "$BATCH_N")Z"
  BATCH_N=$((BATCH_N + 1))
  run_clean "$T/b.log" "EMU_RUN_UTC=$utc" "STUB_MODE=consumer" "STUB_VT=$2" "STUB_RECEIVE_FILE=$T/empty.seq" -- bash "$BIN/c-standin-consumer.sh" "${COMMON[@]}" \
    --queue-url "$Q" --rate "$1" --wait-seconds 0 --empty-receives-to-stop 1 >"$T/b.out" 2>&1
  local rc=$? got pb
  got="$(grep 'sqs receive-message' "$T/b.log" | head -1 | sed -n -E 's/.*--max-number-of-messages ([0-9]+).*/\1/p')"
  pb="$(jq -r '.batchSize' "$T/results/$utc/c-backlog/consumer/params.json" 2>/dev/null)"
  if [[ $rc -eq 0 && "$got" == "$3" && "$pb" == "$3" ]]; then
    pass "R1-5 consumer: rate $1/s, visibility $2 s -> batch $3 (floor(rate x visibility / 2), 1..10)"
  else
    fail "R1-5 consumer batch rate $1 vt $2" "exit $rc, receive batch '${got}', params '${pb}', expected $3"
  fi
}
BATCH_N=0
batch_case 0.4 10 2
batch_case 0.1 10 1
batch_case 1.9 10 9
batch_case 2 10 10
batch_case 5 10 10
batch_case 5 1 2

# --- finding 7: README says plan and apply run only through bin/stage1-apply.sh
if grep -F -q 'Plan and apply in `terraform/` run only through `bin/stage1-apply.sh`' "$EMU/README.md"; then
  pass "R1-7 README: plan and apply only through bin/stage1-apply.sh (preflight first), never directly"
else
  fail "R1-7 README" "missing"
fi

# --- finding 8: telemetry off for the build-time aws-emulator -v
envl="$(grep -n '^ENV EMULATOR_TELEMETRY=off$' "$EMU/Dockerfile" | head -1 | cut -d: -f1)"
runl="$(grep -n '^RUN ' "$EMU/Dockerfile" | head -1 | cut -d: -f1)"
if [[ -n "$envl" && -n "$runl" && "$envl" -lt "$runl" ]]; then
  pass "R1-8 Dockerfile: ENV EMULATOR_TELEMETRY=off before the RUN line (line $envl < $runl)"
else
  fail "R1-8 Dockerfile" "ENV line '${envl}', RUN line '${runl}'"
fi

printf '\n%d passed, %d failed\n' "$PASS" "$FAIL"
((FAIL == 0))
