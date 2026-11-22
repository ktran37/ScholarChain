#!/usr/bin/env bash
# Offline tests of scripts/run-batch-task.sh (P12-R3-04: one-off batch tasks run through the
# batch-task state machine, which holds the bound server side; the script uses only the deployment
# role's states:StartExecution and states:DescribeExecution). The record binds the task definition
# (family and revision) and the command (command-sha256), and starts at most one execution (its
# name). P12-R3-07: the client wait bound and the INT/TERM paths. P13B-B7: the command is
# [<family>, <args>...] for the batch image's fixed BatchMain dispatcher (--args-json; the removed
# --command-json is refused). P13B-B7-FOLLOW-02: each family's BatchMain argument list (P13B-B6)
# and the refusal of the one-off embedding family. P13B-B7-FOLLOW-03 (P13B-R8-01): BatchMain's
# --max-seconds stays at least 120 s below the state machine's maxSeconds. P13B-B7-FOLLOW-04
# (P13B-R9-01): --run-id is a run ID (^run-[0-9a-f]{32}$) for both families, and the
# entity-resolution dry run states the firewalled behaviour and its call budget.
# P13B-B7-FOLLOW-06 (P13B-B6-REPAIR-02): an entity-resolution run whose BatchMain --max-seconds is
# below 495 is refused before any AWS call. Fake aws and sleep; no AWS call reaches a real tool.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
export FAKE_SFN_UNIQUE_NAMES=1 # Standard execution names are unique (StartExecution API reference)
write_outputs "$(head_of)"
# P13B-B7-FOLLOW-02: the loader's BatchMain arguments (P13B-B6): --snapshot <S> --run-id <R>.
ARGS='["--snapshot", "dblp-2026-01", "--run-id", "run-11111111111111111111111111111111"]'
# P13B-R8-01: without --max-seconds the script appends --max-seconds <maxSeconds - 120> (1680 at the
# default 30 min), so BatchMain's TIMEOUT fires before the state machine's StopTask.
CMD='["loader","--snapshot","dblp-2026-01","--run-id","run-11111111111111111111111111111111","--max-seconds","1680"]'
ARGS_EXPLICIT='["--snapshot", "dblp-2026-01", "--run-id", "run-11111111111111111111111111111111", "--max-seconds", "1680"]'
CMD_SHA="$(printf '%s' "$CMD" | shasum -a 256 | cut -c1-64)"
SM="arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task"
TD="arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:3"
B=(bash scripts/run-batch-task.sh --env course --family loader --args-json "$ARGS")

echo 0 >"${T}/n"
# record [task-definition] [command-sha256] [attempt] [max-minutes]: writes and commits a record.
record() {
  local n rel
  n=$(($(cat "${T}/n") + 1))
  echo "$n" >"${T}/n"
  rel="docs/agent-runs/test/human-gate-batch-${n}.md"
  write_record "$rel" "approval: batch-task" "environment: course" "task-definition: ${1:-scholarchain-course-loader:3}" \
    "command-sha256: ${2:-$CMD_SHA}" "attempt: ${3:-1}" "max-minutes: ${4:-30}" "estimated-cost-usd: 0.05" "max-cost-usd: 0.50"
  commit_all "human: batch-task record ${n}" >/dev/null
  printf '%s' "$rel"
}
exec_reset() { rm -f "${FAKE_DIR}"/{exec-poll,exec-statuses,exec-detail.json,start-input.json}; }

# ---------------------------------------------------------------- dry run
reset_fake_logs
out="${T}/dry.out"
run_ok "dry run" "$out" "${B[@]}"
has "$out" "DRY RUN: nothing was started (no AWS call)"
has "$out" "task definition  : scholarchain-course-loader:3 (image, roles, CPU, memory and network from Terraform; not overridden)"
has "$out" "record lines     : task-definition: scholarchain-course-loader:3"
has "$out" "command-sha256: ${CMD_SHA}"
has "$out" "input            : {\"family\":\"loader\",\"taskDefinition\":\"${TD}\",\"command\":${CMD},\"maxSeconds\":1800}"
has "$out" "command          : ${CMD} (BatchMain family loader, then its arguments)"
has "$out" "BatchMain bound  : --max-seconds 1680 s (appended: maxSeconds 1800 - 120 s stop margin)"
no_aws_calls "dry run"
ok "dry run: prints the execution input, the task definition and the command-sha256 a record quotes; no AWS call"

# P13B-B7: the command is [<family>, <args>...] for the fixed BatchMain dispatcher, for each family
# that may run as a one-off task (P13B-B7-FOLLOW-02: each with its own BatchMain argument list).
for fam in loader entity-resolution; do
  fa='["--snapshot", "s2.x_y-z", "--run-id", "run-abcdef0123456789abcdef0123456789", "--max-seconds", "1680"]'
  want="[\"${fam}\",\"--snapshot\",\"s2.x_y-z\",\"--run-id\",\"run-abcdef0123456789abcdef0123456789\",\"--max-seconds\",\"1680\"]"
  run_ok "dry run ${fam}" "${T}/dry-${fam}.out" bash scripts/run-batch-task.sh --env course --family "$fam" --args-json "$fa"
  has "${T}/dry-${fam}.out" "\"command\":${want}"
  has "${T}/dry-${fam}.out" "command-sha256: $(printf '%s' "$want" | shasum -a 256 | cut -c1-64)"
done
no_aws_calls "dry runs per family"
ok "P13B-B7: command = [<family>, <args>...] for loader and entity-resolution; command-sha256 covers the family"

# P13B-B7-FOLLOW-04 (review P13B-R9-01): the entity-resolution dry run states the firewalled
# behaviour (P13B-B6-ER-01) and the call budget min(100, --max-pairs), never "exits 6 today".
ER_NOTE="entity-resolution (P13B-B6-ER-01): firewalled adjudication, HELD_OUT gold pairs are skipped and never sent to a model; --run-id is the Hadoop run whose curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/ export is read, and if that export is absent BatchMain exits 6 (REFUSED) with nothing written and no model call; output is create-only under curated/entity-resolution/<snapshot>/<erRunId>/, manifest.json last"
has "${T}/dry-entity-resolution.out" "$ER_NOTE"
# P13B-B7-FOLLOW-05 (review P13B-R10-02): N counted calls, up to 3 HTTP requests each (1 +
# maxRetries), so at most N x 3 x 2048 output tokens, with input tokens on top.
has "${T}/dry-entity-resolution.out" "ER call budget   : at most 100 counted Anthropic adjudication calls (min(100 llm.maxCalls, --max-pairs 100)), up to 3 HTTP requests each (1 + maxRetries), each request with up to 2048 output tokens: at most 614400 output tokens (100 x 3 x 2048), input tokens on top"
for f in "${T}/dry-entity-resolution.out" "${T}/dry-loader.out"; do
  hasnt "$f" "not available yet"
  hasnt "$f" "ends FAILED"
done
hasnt "${T}/dry-loader.out" "ER call budget"
hasnt "${T}/dry-loader.out" "firewalled adjudication"
er_budget() { # er_budget <label> <args JSON> <calls> <--max-pairs shown>
  run_ok "$1" "${T}/er-budget.out" bash scripts/run-batch-task.sh --env course --family entity-resolution --args-json "$2"
  has "${T}/er-budget.out" "ER call budget   : at most ${3} counted Anthropic adjudication calls (min(100 llm.maxCalls, --max-pairs ${4})), up to 3 HTTP requests each (1 + maxRetries), each request with up to 2048 output tokens: at most $(($3 * 3 * 2048)) output tokens (${3} x 3 x 2048), input tokens on top"
}
er_budget "--max-pairs 1: one call" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "1"]' 1 1
er_budget "--max-pairs 99: 99 calls" '["--max-pairs", "99", "--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' 99 99
er_budget "--max-pairs 100: 100 calls" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "100"]' 100 100
er_budget "--max-pairs 101: capped at 100" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "101"]' 100 101
er_budget "--max-pairs 10000: capped at 100" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "10000"]' 100 10000
no_aws_calls "entity-resolution dry runs"
ok "P13B-B7-FOLLOW-04: the entity-resolution dry run states the firewalled adjudication, the phase4-jsonl input of --run-id, exit 6 only for an absent export, the create-only output, and a call budget of min(100, --max-pairs) counted calls, up to 3 HTTP requests each at 2048 output tokens per request, input tokens on top (P13B-B7-FOLLOW-05); the loader dry run states none of it"

# P15-WO-09 (human decision 2026-11-20, "bigger ER task") and P15-WO-39 (B2 at about 50,000 works):
# the entity-resolution dry run states the task size, the input limit it gives and the Fargate cost
# bound for --max-minutes; the loader's does not. Prices: Fargate ARM $0.03238/vCPU-hour,
# $0.00356/GB-hour, public IPv4 $0.005/hour
# (docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md).
ER_SIZE_LINE="ER task size     : 4 vCPU / 30 GB (4096 CPU units, 30720 MiB), ARM64 Fargate, set by Terraform (modules/runtime batch_sizes; P15-WO-09, P15-WO-39), not overridden"
ER_LIMIT_LINE="ER input limit   : min(2147483639, the JVM's max heap / 8) (services-er-input-limit/1); heap at most 23040 MiB (-XX:MaxRAMPercentage=75.0 of 30720 MiB, docker/batch/Dockerfile), max heap / 8 at most 3019898880 bytes, so at most 2147483639 bytes of export read (the MaxInputBytesCeiling applies; an estimate, not measured on the task)"
er_cost_line() { # er_cost_line <--max-minutes> <bound in USD>
  printf '%s' "ER task cost     : \$0.23632/hour (4 x \$0.03238/vCPU-hour + 30 x \$0.00356/GB-hour, Fargate ARM, verified 2026-11-20) + public IPv4 \$0.00500/hour = \$0.24132/hour; at most \$${2} for --max-minutes ${1} (a calculation, not a measurement), model tokens on top"
}
has "${T}/dry-entity-resolution.out" "$ER_SIZE_LINE"
has "${T}/dry-entity-resolution.out" "$ER_LIMIT_LINE"
has "${T}/dry-entity-resolution.out" "$(er_cost_line 30 0.12066)"
for m in 11 60 120; do
  run_ok "ER cost at --max-minutes ${m}" "${T}/er-cost.out" bash scripts/run-batch-task.sh --env course --family entity-resolution --max-minutes "$m" \
    --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]'
  # ceil(24132 x m / 60) in units of $0.00001: 11 -> 4425 (0.04425), 60 -> 24132, 120 -> 48264
  case "$m" in 11) want=0.04425 ;; 60) want=0.24132 ;; 120) want=0.48264 ;; esac
  has "${T}/er-cost.out" "$(er_cost_line "$m" "$want")"
done
for l in "ER task size" "ER input limit" "ER task cost"; do hasnt "${T}/dry-loader.out" "$l"; done
no_aws_calls "entity-resolution size and cost dry runs"
# The stated size is the Terraform size, the heap percentage is the batch image's, and the divisor
# and the ceiling are the services rule's (read from the real repository; a change to any of them
# fails here).
SCRIPT_CONSTS="$(grep -E '^readonly ER_(TASK_CPU_UNITS|TASK_MEMORY_MIB|HEAP_PERCENT|HEAP_PER_INPUT_BYTE|INPUT_CEILING_BYTES)=' scripts/run-batch-task.sh)"
eval "$SCRIPT_CONSTS"
tf_er="$(sed -n 's/^    entity-resolution = { cpu = \([0-9]*\), memory = \([0-9]*\) }$/\1 \2/p' "${REAL_ROOT}/infra/terraform/modules/runtime/main.tf")"
[[ "$tf_er" == "${ER_TASK_CPU_UNITS:-} ${ER_TASK_MEMORY_MIB:-}" ]] ||
  fail "ER size: script '${ER_TASK_CPU_UNITS:-} ${ER_TASK_MEMORY_MIB:-}', Terraform batch_sizes '${tf_er}'"
img_pct="$(sed -n 's/^ENV JAVA_OPTS=".*-XX:MaxRAMPercentage=\([0-9]*\)\.0 .*$/\1/p' "${REAL_ROOT}/docker/batch/Dockerfile")"
[[ "$img_pct" == "${ER_HEAP_PERCENT:-}" ]] || fail "ER heap: script ${ER_HEAP_PERCENT:-}%, batch image '${img_pct}'%"
ER_JOB="${REAL_ROOT}/modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala"
svc_div="$(sed -n 's/^  val HeapPerInputByte: Long = \([0-9]*\)L$/\1/p' "$ER_JOB")"
[[ "$svc_div" == "${ER_HEAP_PER_INPUT_BYTE:-}" ]] || fail "ER input limit: script / ${ER_HEAP_PER_INPUT_BYTE:-}, services HeapPerInputByte '${svc_div}'"
# P15-WO-39: MaxInputBytesCeiling is Int.MaxValue.toLong - 8L = 2147483647 - 8.
svc_ceil_minus="$(sed -n 's/^  val MaxInputBytesCeiling: Long = Int\.MaxValue\.toLong - \([0-9]*\)L$/\1/p' "$ER_JOB")"
[[ -n "$svc_ceil_minus" && $((2147483647 - svc_ceil_minus)) == "${ER_INPUT_CEILING_BYTES:-}" ]] ||
  fail "ER input ceiling: script ${ER_INPUT_CEILING_BYTES:-}, services MaxInputBytesCeiling Int.MaxValue - '${svc_ceil_minus}'"
ok "P15-WO-39: the entity-resolution dry run states 4 vCPU / 30 GB ARM64 Fargate, the input limit min(2147483639, max heap / 8) (heap / 8 at most 3019898880 bytes, so the ceiling 2147483639 applies) and the cost bound ceil(\$0.24132/hour x --max-minutes); the size equals Terraform batch_sizes, the heap percentage the batch image's, the divisor and the ceiling the services rule's; the loader dry run states none of it"

# ---------------------------------------------------------------- P13B-B7-FOLLOW-02: per-family arguments
# The BatchMain argument lists of the P13B-B6 report, checked before any AWS call.
reset_fake_logs
ok_args() { # ok_args <label> <family> <args JSON>
  run_ok "$1" "${T}/args-ok.out" bash scripts/run-batch-task.sh --env course --family "$2" --args-json "$3"
  has "${T}/args-ok.out" "DRY RUN: nothing was started"
}
bad_args() { # bad_args <label> <family> <args JSON> <message>
  run_refused "$1" "--args-json for ${2}: ${4}" bash scripts/run-batch-task.sh --env course --family "$2" --args-json "$3"
}
ID128="a$(printf 'b%.0s' {1..127})"
ID129="${ID128}c"
ok_args "loader, every argument at its upper bound (--max-seconds at the 30 min stop margin)" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "100000", "--max-seconds", "1680"]'
ok_args "loader, every argument at its lower bound, any order" loader '["--max-seconds", "1", "--max-vectors", "1", "--run-id", "run-0123456789abcdef0123456789abcdef", "--snapshot", "s"]'
# P15-WO-18: the loader's --vector-cap (storage rule vector-cap-v1) is accepted at 1..100000.
ok_args "loader, --vector-cap at its upper bound" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "100000", "--vector-cap", "100000"]'
ok_args "loader, --vector-cap at its lower bound" loader '["--vector-cap", "1", "--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]'
ok_args "loader, the A4 form (--max-vectors 1000 --vector-cap 1000)" loader '["--snapshot", "snapshot-2026-11-20", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "1000", "--vector-cap", "1000"]'
has "${T}/args-ok.out" '"--vector-cap"'
bad_args "--vector-cap 0" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--vector-cap", "0"]' "--vector-cap must be an integer within 1..100000"
bad_args "--vector-cap 100001" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--vector-cap", "100001"]' "--vector-cap must be an integer within 1..100000"
bad_args "--vector-cap with a leading zero" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--vector-cap", "01000"]' "--vector-cap must be an integer within 1..100000"
bad_args "--vector-cap twice" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--vector-cap", "5", "--vector-cap", "6"]' "--vector-cap is given more than once"
bad_args "--vector-cap on entity-resolution" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--vector-cap", "5"]' "argument 5 is not an allowed name"
ok "P15-WO-18: the loader accepts --vector-cap 1..100000 (bounds, the A4 form, any order) and refuses 0, 100001, a leading zero, a repeat, and the flag on entity-resolution, before any AWS call"
ok_args "loader, a 128-character snapshot" loader "[\"--snapshot\", \"${ID128}\", \"--run-id\", \"run-0123456789abcdef0123456789abcdef\"]"
ok_args "entity-resolution, --max-pairs at its upper bound" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "10000", "--max-seconds", "1680"]'
bad_args "loader without arguments" loader '[]' "--snapshot is required"
bad_args "loader without --run-id" loader '["--snapshot", "s"]' "--run-id is required"
bad_args "entity-resolution without --snapshot" entity-resolution '["--run-id", "run-0123456789abcdef0123456789abcdef"]' "--snapshot is required"
bad_args "an odd number of arguments" loader '["--snapshot", "s", "--run-id"]' "the arguments must be --name value pairs"
bad_args "a repeated name" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--snapshot", "t"]' "--snapshot is given more than once"
bad_args "an unknown name" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--limit", "5"]' "argument 5 is not an allowed name for this family"
bad_args "the entity-resolution bound on the loader" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "5"]' "argument 5 is not an allowed name"
bad_args "the loader bound on entity-resolution" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "5"]' "argument 5 is not an allowed name"
bad_args "an embedding argument on the loader" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-receives", "5"]' "argument 5 is not an allowed name"
bad_args "a --name=value form" loader '["--snapshot=s", "--run-id=r"]' "argument 1 is not an allowed name"
bad_args "a JVM option as a name" loader '["-Xmx8g", "x", "--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' "argument 1 is not an allowed name"
bad_args "a flag as the value" loader '["--snapshot", "--run-id", "--run-id", "run-0123456789abcdef0123456789abcdef"]' '--snapshot must match ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$'
# P15-WO-06: the snapshot rule is the P15-WO-01 intersection (no ":"), the same as the pipeline's.
bad_args "a colon in the snapshot" entity-resolution '["--snapshot", "snapshot:2026-11-20", "--run-id", "run-0123456789abcdef0123456789abcdef"]' "--snapshot must match"
if ! { grep -qF "readonly SNAPSHOT_RE='^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\$'" scripts/run-bounded-pipeline.sh &&
  grep -qF 'test("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")' scripts/run-batch-task.sh; }; then
  fail "the batch-task snapshot rule differs from the pipeline's"
fi
run_ok "the Phase 15 snapshot label" "${T}/snap15.out" bash scripts/run-batch-task.sh --env course --family entity-resolution \
  --args-json '["--snapshot", "snapshot-2026-11-20", "--run-id", "run-0123456789abcdef0123456789abcdef"]'
ok "P15-WO-06: run-batch-task.sh accepts snapshot-2026-11-20 and refuses a colon; its snapshot rule equals run-bounded-pipeline.sh's"
bad_args "a path in the snapshot" loader '["--snapshot", "a/../b-XYZ", "--run-id", "run-0123456789abcdef0123456789abcdef"]' "--snapshot must match"
hasnt "${T}/refused.out" "a/../b-XYZ"
bad_args "an identifier starting with a dot" loader '["--snapshot", ".s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' "--snapshot must match"
bad_args "a 129-character identifier" loader "[\"--snapshot\", \"${ID129}\", \"--run-id\", \"run-0123456789abcdef0123456789abcdef\"]" "--snapshot must match"
# P13B-B7-FOLLOW-04: --run-id is a run ID, ^run-[0-9a-f]{32}$ (core IdFormat.isRunId, applied by
# storage-api S3Layout to the --run-id of both families; BatchMain would refuse it with exit 3
# only after the task started). Each refusal names the argument, never the value.
RUN_WHY='--run-id must be a run ID matching ^run-[0-9a-f]{32}$'
for fam in entity-resolution loader; do
  bad_args "${fam}: a short identifier as --run-id" "$fam" '["--snapshot", "s", "--run-id", "r"]' "$RUN_WHY"
  bad_args "${fam}: run- with 31 hex digits" "$fam" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcde"]' "$RUN_WHY"
  bad_args "${fam}: run- with 33 hex digits" "$fam" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef0"]' "$RUN_WHY"
  bad_args "${fam}: upper-case hex" "$fam" '["--snapshot", "s", "--run-id", "run-0123456789ABCDEF0123456789abcdef"]' "$RUN_WHY"
  bad_args "${fam}: a non-hex letter" "$fam" '["--snapshot", "s", "--run-id", "run-0123456789abcdeg0123456789abcdef"]' "$RUN_WHY"
  bad_args "${fam}: another prefix" "$fam" '["--snapshot", "s", "--run-id", "job-0123456789abcdef0123456789abcdef"]' "$RUN_WHY"
  bad_args "${fam}: the bare hex digits" "$fam" '["--snapshot", "s", "--run-id", "0123456789abcdef0123456789abcdef"]' "$RUN_WHY"
  bad_args "${fam}: a leading space" "$fam" '["--snapshot", "s", "--run-id", " run-0123456789abcdef0123456789abcdef"]' "$RUN_WHY"
  bad_args "${fam}: a trailing suffix" "$fam" '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef/x"]' "$RUN_WHY"
  hasnt "${T}/refused.out" "0123456789abcdef0123456789abcdef/x"
done
bad_args "a space in an identifier" entity-resolution '["--snapshot", "s 1", "--run-id", "run-0123456789abcdef0123456789abcdef"]' "--snapshot must match"
bad_args "--max-vectors 0" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "0"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-vectors 100001" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "100001"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-vectors with a leading zero" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "010"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-vectors with a sign" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "+5"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-vectors in exponent form" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "1e3"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-vectors with ten digits" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-vectors", "1000000000"]' "--max-vectors must be an integer within 1..100000"
bad_args "--max-seconds 86401" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "86401"]' "--max-seconds must be an integer within 1..86400"
bad_args "--max-pairs 10001" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "10001"]' "--max-pairs must be an integer within 1..10000"
bad_args "--max-pairs 0" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-pairs", "0"]' "--max-pairs must be an integer within 1..10000"
bad_args "--max-seconds 0 on entity-resolution" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "0"]' "--max-seconds must be an integer within 1..86400"
# embedding runs only as the worker service (the one-off role cannot receive from the queue).
run_refused "embedding as a one-off task" "the embedding family runs only as the embedding-worker service" \
  bash scripts/run-batch-task.sh --env course --family embedding --args-json '["--max-receives", "1", "--max-messages", "1"]'
run_refused "embedding without arguments" "the embedding family runs only as the embedding-worker service" \
  bash scripts/run-batch-task.sh --env course --family embedding
no_aws_calls "per-family argument refusals"
ok "P13B-B7-FOLLOW-02: loader and entity-resolution take exactly their BatchMain arguments (pairs, each once, identifiers, integer bounds); embedding is refused; every refusal is before any AWS call and names no value"

# ---------------------------------------------------------------- P13B-R8-01: the stop margin
# BatchMain's --max-seconds stays at least 120 s below maxSeconds (--max-minutes x 60), so its own
# TIMEOUT (exit 7, with the batch_run summary) fires before the state machine's StopTask.
reset_fake_logs
margin_ok() { # margin_ok <label> <family> <args JSON> <want command JSON> <note> [<more options>...]
  local label="$1" fam="$2" args="$3" want="$4" note="$5"
  shift 5
  run_ok "$label" "${T}/margin.out" bash scripts/run-batch-task.sh --env course --family "$fam" --args-json "$args" "$@"
  has "${T}/margin.out" "command          : ${want} (BatchMain family ${fam}, then its arguments)"
  has "${T}/margin.out" "\"command\":${want},"
  has "${T}/margin.out" "command-sha256: $(printf '%s' "$want" | shasum -a 256 | cut -c1-64)"
  has "${T}/margin.out" "BatchMain bound  : --max-seconds ${note}"
}
margin_ok "no --max-seconds at 30 min: 1680 is appended" loader "$ARGS" "$CMD" "1680 s (appended: maxSeconds 1800 - 120 s stop margin)"
# (P13B-B7-FOLLOW-06: entity-resolution at 3 min is now below its run-time floor, so the 3 min and
# --max-seconds 1 cases use the loader, which has no floor.)
margin_ok "no --max-seconds at 3 min: 60 is appended" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' \
  '["loader","--snapshot","s","--run-id","run-0123456789abcdef0123456789abcdef","--max-seconds","60"]' "60 s (appended: maxSeconds 180 - 120 s stop margin)" --max-minutes 3
margin_ok "no --max-seconds at the 120 min server bound: 7080 is appended" loader "$ARGS" \
  '["loader","--snapshot","dblp-2026-01","--run-id","run-11111111111111111111111111111111","--max-seconds","7080"]' "7080 s (appended: maxSeconds 7200 - 120 s stop margin)" --max-minutes 120
margin_ok "--max-seconds exactly 120 s below the bound is kept, not appended again" loader "$ARGS_EXPLICIT" "$CMD" \
  "1680 s (given; at most maxSeconds 1800 - 120 s stop margin)"
margin_ok "a smaller --max-seconds is kept where it was given" loader '["--max-seconds", "1", "--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' \
  '["loader","--max-seconds","1","--snapshot","s","--run-id","run-0123456789abcdef0123456789abcdef"]' "1 s (given; at most maxSeconds 1800 - 120 s stop margin)"
margin_ok "--max-seconds 7080 at 120 min" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "7080"]' \
  '["entity-resolution","--snapshot","s","--run-id","run-0123456789abcdef0123456789abcdef","--max-seconds","7080"]' "7080 s (given; at most maxSeconds 7200 - 120 s stop margin)" --max-minutes 120
MARGIN_WHY="(maxSeconds 1800 - 120 s stop margin, so BatchMain's TIMEOUT writes its batch_run summary before the state machine stops the task; P13B-R8-01)"
run_refused "--max-seconds 1681 at 30 min (119 s margin)" "--args-json for loader: --max-seconds must be at most 1680 with --max-minutes 30 ${MARGIN_WHY}" \
  bash scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "1681"]'
run_refused "--max-seconds 1800 at 30 min (BatchMain's TIMEOUT races StopTask)" "--args-json for entity-resolution: --max-seconds must be at most 1680 with --max-minutes 30" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "1800"]'
run_refused "BatchMain's default 3600 given explicitly at 30 min" "--args-json for loader: --max-seconds must be at most 1680 with --max-minutes 30" \
  bash scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "3600"]'
run_refused "--max-seconds 61 at 3 min" "--args-json for loader: --max-seconds must be at most 60 with --max-minutes 3" \
  bash scripts/run-batch-task.sh --env course --family loader --max-minutes 3 --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "61"]'
run_refused "--max-seconds 7081 at 120 min" "--args-json for loader: --max-seconds must be at most 7080 with --max-minutes 120" \
  bash scripts/run-batch-task.sh --env course --family loader --max-minutes 120 --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "7081"]'
for mm in 1 2; do
  run_refused "--max-minutes ${mm} leaves no stop margin" "--max-minutes ${mm} is too short: BatchMain's --max-seconds must stay 120 s below the state machine's bound, so --max-minutes must be at least 3 (P13B-R8-01)" \
    bash scripts/run-batch-task.sh --env course --family loader --max-minutes "$mm" --args-json "$ARGS"
done
no_aws_calls "stop-margin checks"
ok "P13B-R8-01: BatchMain's --max-seconds is at least 120 s below maxSeconds: a larger one is refused, a missing one is appended as maxSeconds - 120 (part of the command and its sha256); --max-minutes below 3 is refused; all before any AWS call"

# ---------------------------------------------------------------- P13B-B7-FOLLOW-06: the ER run-time floor
# P13B-B6-REPAIR-02: at the deployed settings (requestTimeoutMs 120000, maxRetries 2) one counted
# adjudication call's derived timeout is 435 s, and BatchMain exits 2 (USAGE) after the task
# started when its --max-seconds is below 495 (435 + 60 s reserve). The script refuses such an
# entity-resolution run first, using its own appending rule (--max-minutes x 60 - 120).
reset_fake_logs
ER_A='["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]'
ER_C='"entity-resolution","--snapshot","s","--run-id","run-0123456789abcdef0123456789abcdef"'
FLOOR_WHY="below 495 s, one adjudication call's derived timeout of 435 s plus a 60 s reserve at the deployed settings (requestTimeoutMs 120000, maxRetries 2), so BatchMain would exit 2 (USAGE) only after the task started (P13B-B6-REPAIR-02)"
# At the floor and above it: accepted.
margin_ok "entity-resolution --max-seconds 495 (the floor) at 30 min" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "495"]' \
  "[${ER_C},\"--max-seconds\",\"495\"]" "495 s (given; at most maxSeconds 1800 - 120 s stop margin)"
margin_ok "entity-resolution --max-seconds 495 (the floor) at 11 min" entity-resolution '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "495"]' \
  "[${ER_C},\"--max-seconds\",\"495\"]" "495 s (given; at most maxSeconds 660 - 120 s stop margin)" --max-minutes 11
margin_ok "entity-resolution without --max-seconds at 11 min (the least): 540 is appended" entity-resolution "$ER_A" \
  "[${ER_C},\"--max-seconds\",\"540\"]" "540 s (appended: maxSeconds 660 - 120 s stop margin)" --max-minutes 11
has "${T}/margin.out" "ER run-time floor: BatchMain --max-seconds at least 495 s (one call's derived timeout of 435 s plus a 60 s reserve at requestTimeoutMs 120000, maxRetries 2; --max-minutes at least 11; P13B-B6-REPAIR-02)"
hasnt "${T}/dry-loader.out" "ER run-time floor"
# Below the floor: refused, both for an appended and for a given --max-seconds.
run_refused "entity-resolution without --max-seconds at 10 min (480 appended)" \
  "entity-resolution run-time floor: BatchMain's --max-seconds would be 480 s (appended: --max-minutes 10 x 60 - 120 s stop margin; use --max-minutes 11 or more), ${FLOOR_WHY}" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --max-minutes 10 --args-json "$ER_A"
for mm in 3 4 9; do
  run_refused "entity-resolution without --max-seconds at ${mm} min" \
    "entity-resolution run-time floor: BatchMain's --max-seconds would be $((mm * 60 - 120)) s (appended: --max-minutes ${mm} x 60 - 120 s stop margin; use --max-minutes 11 or more)" \
    bash scripts/run-batch-task.sh --env course --family entity-resolution --max-minutes "$mm" --args-json "$ER_A"
done
run_refused "entity-resolution --max-seconds 494 at 30 min (one below the floor)" \
  "entity-resolution run-time floor: BatchMain's --max-seconds would be 494 s (given in --args-json; use --max-seconds 495 or more with --max-minutes 11 or more), ${FLOOR_WHY}" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "494"]'
run_refused "entity-resolution --max-seconds 1 at 120 min" "BatchMain's --max-seconds would be 1 s (given in --args-json" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --max-minutes 120 --args-json '["--max-seconds", "1", "--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]'
hasnt "${T}/refused.out" "would be 7080 s"
# At the floor but above the stop margin of 10 min (480): the stop-margin rule still refuses it.
run_refused "entity-resolution --max-seconds 495 at 10 min" "--args-json for entity-resolution: --max-seconds must be at most 480 with --max-minutes 10" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --max-minutes 10 --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "495"]'
# The argument rules still come first (0 is no integer within 1..86400), and the loader has no floor.
run_refused "entity-resolution --max-seconds 0" "--max-seconds must be an integer within 1..86400" \
  bash scripts/run-batch-task.sh --env course --family entity-resolution --args-json '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef", "--max-seconds", "0"]'
hasnt "${T}/refused.out" "run-time floor"
margin_ok "the loader at 10 min: 480 is appended (no floor)" loader '["--snapshot", "s", "--run-id", "run-0123456789abcdef0123456789abcdef"]' \
  '["loader","--snapshot","s","--run-id","run-0123456789abcdef0123456789abcdef","--max-seconds","480"]' "480 s (appended: maxSeconds 600 - 120 s stop margin)" --max-minutes 10
hasnt "${T}/margin.out" "run-time floor"
no_aws_calls "entity-resolution run-time floor checks"
ok "P13B-B7-FOLLOW-06: an entity-resolution run whose BatchMain --max-seconds (given, else --max-minutes x 60 - 120) is below 495 is refused before any AWS call, citing P13B-B6-REPAIR-02; 495 given and --max-minutes 11 (540 appended) are accepted; the dry run states the floor; the loader has none"

# ---------------------------------------------------------------- execute under the deployment-role profile
REC="$(record)"
REC_SHA="$(shasum -a 256 "$REC" | cut -c1-64)"
NAME="loader-a1-${REC_SHA:0:40}"
exec_reset
printf 'RUNNING\nRUNNING\nSUCCEEDED\n' >"${FAKE_DIR}/exec-statuses"
echo '{"output": "{\"taskArn\":\"arn:aws:ecs:us-east-1:111122223333:task/scholarchain-course/feedfacecafebeef\",\"exitCode\":0,\"stoppedReason\":\"Essential container in task exited\",\"family\":\"loader\"}"}' \
  >"${FAKE_DIR}/exec-detail.json"
reset_fake_logs
out="${T}/exec.out"
run_ok "execute" "$out" "${B[@]}" --deployer-profile scholarchain-deployer --approval-record "$REC" --report-dir "${T}/r1" --execute
has "$out" "task finished with exit code 0"
aws_calls | grep -qx -- "--profile scholarchain-deployer stepfunctions start-execution --region us-east-1 --state-machine-arn ${SM} --name ${NAME} --input file://${T}/r1/input.json --query executionArn --output text" ||
  fail "start-execution call: $(aws_calls)"
jq -e --arg td "$TD" --argjson c "$CMD" '. == {family: "loader", taskDefinition: $td, command: $c, maxSeconds: 1800}' "${FAKE_DIR}/start-input.json" >/dev/null ||
  fail "execution input: $(cat "${FAKE_DIR}/start-input.json")"
ok "execute: start-execution of the batch-task state machine, named <family>-a<attempt>-<record sha256>, input {family, taskDefinition, command, maxSeconds}"
if aws_calls | grep -v '^--profile scholarchain-deployer ' | grep -q .; then fail "a call without the profile: $(aws_calls)"; fi
[[ "$(aws_calls | sed 's/^--profile scholarchain-deployer //' | awk '{print $1" "$2}' | sort -u | tr '\n' ',')" == "stepfunctions describe-execution,stepfunctions start-execution," ]] ||
  fail "AWS calls: $(aws_calls)"
ok "every call carries --profile scholarchain-deployer and is states:StartExecution or DescribeExecution (no ecs run-task, stop-task or PassRole)"
jq -e --arg s "$CMD_SHA" --arg n "$NAME" '.status == "SUCCEEDED" and .commandSha256 == $s and (.executionArn | endswith(":" + $n))
  and .output.exitCode == 0 and .taskDefinition == "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:3"' \
  "${T}/r1/batch-task.json" >/dev/null || fail "batch-task.json: $(cat "${T}/r1/batch-task.json")"
[[ "$(grep -c . "${FAKE_DIR}/sleep.log")" == 2 ]] || fail "polls: $(cat "${FAKE_DIR}/sleep.log")"
ok "polls describe-execution until SUCCEEDED and writes batch-task.json (command-sha256, execution, task output)"

# One record, one execution: the name cannot be reused (Standard executions, 90 days).
run_refused "the same record again" "this record already started execution ${NAME} (a record runs one task); write a new record (for example attempt: 2)" \
  "${B[@]}" --approval-record "$REC" --report-dir "${T}/r2" --execute

# ---------------------------------------------------------------- the execution fails (task exit code 1)
REC2="$(record scholarchain-course-loader:3 "$CMD_SHA" 2)"
exec_reset
printf 'RUNNING\nFAILED\n' >"${FAKE_DIR}/exec-statuses"
echo '{"error": "TaskFailed", "cause": "exit code 1: Essential container in task exited"}' >"${FAKE_DIR}/exec-detail.json"
run_refused "task exit code 1" "execution FAILED: TaskFailed: exit code 1: Essential container in task exited" \
  "${B[@]}" --approval-record "$REC2" --report-dir "${T}/r3" --execute
jq -e '.status == "FAILED" and .error == "TaskFailed"' "${T}/r3/batch-task.json" >/dev/null || fail "report of a failed execution"
exec_reset
printf 'TIMED_OUT\n' >"${FAKE_DIR}/exec-statuses"
run_refused "execution timed out (server backstop)" "execution TIMED_OUT" \
  "${B[@]}" --approval-record "$(record scholarchain-course-loader:3 "$CMD_SHA" 3)" --report-dir "${T}/r4" --execute
ok "a failed or timed-out execution fails the script and is reported"

# ---------------------------------------------------------------- P12-R3-07: the client wait bound
exec_reset
printf 'RUNNING\n' >"${FAKE_DIR}/exec-statuses"
reset_fake_logs
# --max-minutes 3 (the least, P13B-R8-01): ceil((180 s bound + 600 s margin) / 30 s) = 26 polls,
# then the script stops waiting. BatchMain gets --max-seconds 60 (appended).
CMD3='["loader","--snapshot","dblp-2026-01","--run-id","run-11111111111111111111111111111111","--max-seconds","60"]'
run_refused "execution still running past the bound and margin" "the execution is still RUNNING after 26 polls; stopped waiting" \
  "${B[@]}" --max-minutes 3 --approval-record "$(record scholarchain-course-loader:3 "$(printf '%s' "$CMD3" | shasum -a 256 | cut -c1-64)" 4)" --report-dir "${T}/r5" --execute
[[ "$(aws_calls | grep -c 'stepfunctions describe-execution')" == 26 && "$(grep -c . "${FAKE_DIR}/sleep.log")" == 25 ]] ||
  fail "poll count: $(aws_calls | grep -c describe-execution) describes, $(grep -c . "${FAKE_DIR}/sleep.log") sleeps"
jq -e --argjson c "$CMD3" '.maxSeconds == 180 and .command == $c' "${FAKE_DIR}/start-input.json" >/dev/null ||
  fail "the input sent is not maxSeconds 180 with BatchMain --max-seconds 60: $(cat "${FAKE_DIR}/start-input.json")"
if aws_calls | grep -q '^ecs \|stop-'; then fail "the script tried to stop something itself: $(aws_calls)"; fi
ok "time bound: the server bound (maxSeconds 180) and BatchMain's --max-seconds 60 are in the input; the client gives up after bound + margin polls and stops nothing itself"

# ---------------------------------------------------------------- P12-R3-07: INT and TERM
for sig in TERM INT; do
  exec_reset
  printf 'RUNNING\n' >"${FAKE_DIR}/exec-statuses"
  reset_fake_logs
  rec="$(record scholarchain-course-loader:3 "$CMD_SHA" "$([[ "$sig" == TERM ]] && echo 5 || echo 6)")"
  out="${T}/sig-${sig}.out"
  # Job control gives the background script its own process group, so SIGINT is not ignored.
  set -m
  FAKE_SLEEP_REAL=2 "${B[@]}" --approval-record "$rec" --report-dir "${T}/r-${sig}" --execute >"$out" 2>&1 &
  pid=$!
  set +m
  for _ in $(seq 1 100); do
    [[ -s "${FAKE_DIR}/sleep.log" ]] && break
    /bin/sleep 0.1
  done
  [[ -s "${FAKE_DIR}/sleep.log" ]] || fail "${sig}: the script never reached its wait"
  kill "-${sig}" "$pid"
  status=0
  wait "$pid" || status=$?
  [[ "$status" == 130 ]] || fail "${sig}: exit ${status}: $(cat "$out")"
  has "$out" "interrupted: arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-batch-task:loader-a"
  has "$out" "keeps running; the state machine stops the task at its server-side bound (30 min)"
  if aws_calls | grep -q '^ecs \|stop-'; then fail "${sig}: the script tried to stop something: $(aws_calls)"; fi
  ok "${sig}: the script exits 130 and says the execution keeps running and stops the task at its server-side bound"
done

# ---------------------------------------------------------------- record checks
exec_reset
reset_fake_logs
run_refused "record for another revision" "record task-definition differs from the current scholarchain-course-loader:3" \
  "${B[@]}" --approval-record "$(record scholarchain-course-loader:2)" --execute
run_refused "record for another family" "record task-definition differs from the current scholarchain-course-loader:3" \
  "${B[@]}" --approval-record "$(record scholarchain-course-embedding:3)" --execute
run_refused "record for other arguments" "record command-sha256 differs from the sha256 of the command [<family>, <args>...]" \
  bash scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot", "dblp-2026-01", "--run-id", "run-22222222222222222222222222222222"]' \
  --approval-record "$REC" --execute
run_refused "bad attempt" "record attempt must be 1..99" "${B[@]}" --approval-record "$(record scholarchain-course-loader:3 "$CMD_SHA" 0)" --execute
# An explicit --max-seconds 1680 keeps the command (and its sha256) of REC at --max-minutes 45.
run_refused "bound above the record" "--max-minutes 45 exceeds the approved 30" \
  bash scripts/run-batch-task.sh --env course --family loader --args-json "$ARGS_EXPLICIT" --max-minutes 45 --approval-record "$REC" --execute
run_refused "execute without a record" "--approval-record is required" "${B[@]}" --execute
no_aws_calls "record refusals"
ok "every record refusal happens before any AWS call"

# ---------------------------------------------------------------- input refusals before any AWS call
run_refused "unknown env" "unknown environment 'dev'" bash scripts/run-batch-task.sh --env dev --family loader --args-json "$ARGS"
run_refused "unknown family" "--family must be one of: loader embedding entity-resolution" bash scripts/run-batch-task.sh --env course --family services --args-json "$ARGS"
run_refused "a family that is a JVM option" "--family must be one of: loader embedding entity-resolution" bash scripts/run-batch-task.sh --env course --family -Xmx1g
run_refused "the removed --command-json" "--command-json was removed (P13B-B7)" bash scripts/run-batch-task.sh --env course --family loader --command-json '["java","-cp","/app/batch.jar","x"]'
run_refused "args not a string array" "--args-json must be a JSON array of 0..63 non-empty strings" bash scripts/run-batch-task.sh --env course --family loader --args-json '["ok", 3]'
run_refused "args not an array" "--args-json must be a JSON array" bash scripts/run-batch-task.sh --env course --family loader --args-json '"--run"'
run_refused "an empty argument" "--args-json must be a JSON array" bash scripts/run-batch-task.sh --env course --family loader --args-json '[""]'
run_refused "a control character" "--args-json must be a JSON array" bash scripts/run-batch-task.sh --env course --family loader --args-json '["a\nb"]'
run_refused "64 arguments (65 with the family)" "--args-json must be a JSON array of 0..63" bash scripts/run-batch-task.sh --env course --family loader \
  --args-json "$(jq -cn '[range(64) | "a"]')"
# 63 strings pass the generic bound (64 with the family) and then meet the loader's own rules.
run_refused "63 arguments (64 with the family) reach the family rules" "--args-json for loader: the arguments must be --name value pairs" \
  bash scripts/run-batch-task.sh --env course --family loader --args-json "$(jq -cn '[range(63) | "a"]')"
run_refused "bound above the server bound" "--max-minutes 121 exceeds the server bound of 120 min" "${B[@]}" --max-minutes 121
run_refused "bound not a number" "--max-minutes must be a whole number of minutes" "${B[@]}" --max-minutes 1.5
run_refused "bad deployer profile name" "--deployer-profile must be 1..64" "${B[@]}" --deployer-profile 'a b'
no_aws_calls "refusals"
ok "every input refusal happens before any AWS call"

echo "PASS: ${PASS} checks (scripts/run-batch-task.sh; offline, fakes only)"
