#!/usr/bin/env bash
# Offline tests of scripts/run-batch-task.sh (P12-R3-04: one-off batch tasks run through the
# batch-task state machine, which holds the bound server side; the script uses only the deployment
# role's states:StartExecution and states:DescribeExecution). The record binds the task definition
# (family and revision) and the command (command-sha256), and starts at most one execution (its
# name). P12-R3-07: the client wait bound and the INT/TERM paths. Fake aws and sleep; no AWS call
# reaches a real tool.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
export FAKE_SFN_UNIQUE_NAMES=1 # Standard execution names are unique (StartExecution API reference)
write_outputs "$(head_of)"
CMD='["java", "-cp", "/app/batch.jar", "org.scholarchain.storage.load.Main", "--run", "run-1"]'
CMD_SHA="$(printf '%s' "$(jq -c . <<<"$CMD")" | shasum -a 256 | cut -c1-64)"
SM="arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task"
TD="arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:3"
B=(bash scripts/run-batch-task.sh --env course --family loader --command-json "$CMD")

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
has "$out" "input            : {\"family\":\"loader\",\"taskDefinition\":\"${TD}\",\"command\":[\"java\",\"-cp\",\"/app/batch.jar\",\"org.scholarchain.storage.load.Main\",\"--run\",\"run-1\"],\"maxSeconds\":1800}"
no_aws_calls "dry run"
ok "dry run: prints the execution input, the task definition and the command-sha256 a record quotes; no AWS call"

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
# --max-minutes 1: (60 s bound + 600 s margin) / 30 s = 22 polls, then the script stops waiting.
run_refused "execution still running past the bound and margin" "the execution is still RUNNING after 22 polls; stopped waiting" \
  "${B[@]}" --max-minutes 1 --approval-record "$(record scholarchain-course-loader:3 "$CMD_SHA" 4)" --report-dir "${T}/r5" --execute
[[ "$(aws_calls | grep -c 'stepfunctions describe-execution')" == 22 && "$(grep -c . "${FAKE_DIR}/sleep.log")" == 21 ]] ||
  fail "poll count: $(aws_calls | grep -c describe-execution) describes, $(grep -c . "${FAKE_DIR}/sleep.log") sleeps"
jq -e '.maxSeconds == 60' "${FAKE_DIR}/start-input.json" >/dev/null || fail "the server bound sent is not 60 s"
if aws_calls | grep -q '^ecs \|stop-'; then fail "the script tried to stop something itself: $(aws_calls)"; fi
ok "time bound: the server bound (maxSeconds 60) is in the input; the client gives up after bound + margin polls and stops nothing itself"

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
run_refused "record for another command" "record command-sha256 differs from the sha256 of --command-json" \
  bash scripts/run-batch-task.sh --env course --family loader --command-json '["java","-cp","/app/batch.jar","org.scholarchain.storage.load.Main","--run","run-2"]' \
  --approval-record "$REC" --execute
run_refused "bad attempt" "record attempt must be 1..99" "${B[@]}" --approval-record "$(record scholarchain-course-loader:3 "$CMD_SHA" 0)" --execute
run_refused "bound above the record" "--max-minutes 45 exceeds the approved 30" "${B[@]}" --max-minutes 45 --approval-record "$REC" --execute
run_refused "execute without a record" "--approval-record is required" "${B[@]}" --execute
no_aws_calls "record refusals"
ok "every record refusal happens before any AWS call"

# ---------------------------------------------------------------- input refusals before any AWS call
run_refused "unknown env" "unknown environment 'dev'" bash scripts/run-batch-task.sh --env dev --family loader --command-json "$CMD"
run_refused "unknown family" "--family must be one of: loader embedding entity-resolution" bash scripts/run-batch-task.sh --env course --family services --command-json "$CMD"
run_refused "no command" "--command-json is required" bash scripts/run-batch-task.sh --env course --family loader
run_refused "command not a string array" "--command-json must be a JSON array" bash scripts/run-batch-task.sh --env course --family loader --command-json '["ok", 3]'
run_refused "bound above the server bound" "--max-minutes 121 exceeds the server bound of 120 min" "${B[@]}" --max-minutes 121
run_refused "bound not a number" "--max-minutes must be a whole number of minutes" "${B[@]}" --max-minutes 1.5
run_refused "bad deployer profile name" "--deployer-profile must be 1..64" "${B[@]}" --deployer-profile 'a b'
no_aws_calls "refusals"
ok "every input refusal happens before any AWS call"

echo "PASS: ${PASS} checks (scripts/run-batch-task.sh; offline, fakes only)"
