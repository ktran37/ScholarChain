#!/usr/bin/env bash
# Local regression test for the server-side runtime bounds of scripts/run-bounded-pipeline.sh
# (review finding P11-R1-16). No AWS CLI call, credential, approval record, cluster or network
# access is used: a fake `aws` on PATH fails and logs any call during dry runs, and the execute-path
# pieces (step JSON, step script, read-back verification) are extracted from the production script
# and driven with shell doubles.
# The single-quoted '$(touch PWNED)' strings are deliberate literal payloads (they must NOT expand).
# shellcheck disable=SC2016
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
SCRIPT="$ROOT/scripts/run-bounded-pipeline.sh"
TEST_DIR="$(mktemp -d)"
trap 'rm -rf "$TEST_DIR"' EXIT

mkdir -p "$TEST_DIR/bin"
cat >"$TEST_DIR/bin/aws" <<'EOF'
#!/usr/bin/env bash
echo "$*" >>"$AWS_CALL_LOG"
exit 99
EOF
chmod +x "$TEST_DIR/bin/aws"
export AWS_CALL_LOG="$TEST_DIR/aws-calls.log"
export PATH="$TEST_DIR/bin:$PATH"
unset SC_EMR_RELEASE SC_EMR_SECURITY_CONFIG SC_ARTIFACT_BUCKET

PASS=0
fail() {
  echo "FAIL: $*" >&2
  exit 1
}
ok() {
  PASS=$((PASS + 1))
  echo "ok - $*"
}
no_aws_calls() { [[ ! -s "$AWS_CALL_LOG" ]] || fail "$1: an AWS CLI call was made: $(cat "$AWS_CALL_LOG")"; }
has() { grep -F -- "$2" "$1" >/dev/null || fail "expected '$2' in output: $(cat "$1")"; }

BASE=(--env dev --snapshot snapshot-test --report-dir "$TEST_DIR/report")

# ---------------------------------------------------------------- dry run shows the server-side bound
out="$TEST_DIR/dry-default.out"
bash "$SCRIPT" "${BASE[@]}" >"$out" 2>&1 || fail "default dry run exited non-zero: $(cat "$out")"
no_aws_calls "default dry run"
has "$out" "server-side bound: step timeout 20 min (1200s, kill after +60s; ActionOnFailure=TERMINATE_CLUSTER)"
has "$out" "server-side bound: --auto-termination-policy IdleTimeout=600 (idle seconds) and --auto-terminate"
has "$out" "--auto-termination-policy IdleTimeout=600,"
has "$out" "ONE command-runner.jar step (ActionOnFailure=TERMINATE_CLUSTER): timeout --kill-after=60 1200"
has "$out" "step (command-runner.jar) args: timeout --kill-after=60 1200 bash -c "
has "$out" "BoundMaxMinutes=30 BoundStepTimeoutMinutes=20"
has "$out" "client-side bound: wall clock 30 min"
ok "default dry run prints the server-side step timeout and idle auto-termination policy, no AWS call"

out="$TEST_DIR/dry-small.out"
bash "$SCRIPT" "${BASE[@]}" --max-minutes 5 >"$out" 2>&1 || fail "small dry run exited non-zero: $(cat "$out")"
no_aws_calls "small dry run"
has "$out" "step timeout 4 min (240s"
has "$out" "IdleTimeout=300 (idle seconds)"
ok "--max-minutes 5: idle timeout capped by the wall-clock bound (300s), step timeout 240s"

out="$TEST_DIR/dry-explicit.out"
bash "$SCRIPT" "${BASE[@]}" --max-minutes 45 --step-timeout-minutes 15 >"$out" 2>&1 ||
  fail "explicit dry run exited non-zero: $(cat "$out")"
has "$out" "timeout --kill-after=60 900"
has "$out" "IdleTimeout=600 (idle seconds)"
ok "explicit --step-timeout-minutes 15 gives 900s; idle timeout capped at 600s"

# ---------------------------------------------------------------- refusals (local, before any AWS call)
refuse() { # refuse <label> <expected message> -- <args...>
  local label="$1" msg="$2" status=0
  shift 3
  out="$TEST_DIR/refuse.out"
  "$@" >"$out" 2>&1 || status=$?
  [[ "$status" != 0 ]] || fail "$label: expected refusal, got exit 0"
  has "$out" "$msg"
  no_aws_calls "$label"
  ok "$label refused"
}
refuse "--max-minutes 1" "--max-minutes must be at least 2" -- bash "$SCRIPT" "${BASE[@]}" --max-minutes 1
refuse "step timeout equal to max-minutes" "must be below --max-minutes 30" -- bash "$SCRIPT" "${BASE[@]}" --step-timeout-minutes 30
refuse "step timeout zero" "--step-timeout-minutes must be a positive integer" -- bash "$SCRIPT" "${BASE[@]}" --step-timeout-minutes 0
refuse "release emr-6.13.0" "below emr-6.14.0; the server-side auto-termination bound cannot be set" -- env SC_EMR_RELEASE=emr-6.13.0 bash "$SCRIPT" "${BASE[@]}"
refuse "release emr-5.36.0" "below emr-6.14.0" -- env SC_EMR_RELEASE=emr-5.36.0 bash "$SCRIPT" "${BASE[@]}"
refuse "execute release emr-6.3.1" "below emr-6.14.0" -- env SC_EMR_RELEASE=emr-6.3.1 bash "$SCRIPT" "${BASE[@]}" --execute

out="$TEST_DIR/dry-614.out"
SC_EMR_RELEASE=emr-6.14.0 bash "$SCRIPT" "${BASE[@]}" >"$out" 2>&1 || fail "emr-6.14.0 refused: $(cat "$out")"
has "$out" "emr release      : emr-6.14.0"
ok "release emr-6.14.0 accepted"

# ---------------------------------------------------------------- step JSON carries the timeout
# Extract the production constants and the steps.json builder rather than re-implementing them.
grep -E '^readonly (KILL_AFTER_SECONDS|NODE_JAR|STEP_NAME|STEP_SCRIPT)=' "$SCRIPT" >"$TEST_DIR/consts.sh"
awk '/^STEP_ARGS=\(/ { copying=1 } copying { print } copying && /^\)$/ { exit }' "$SCRIPT" >"$TEST_DIR/step-args.sh"
awk '/^printf .%s\\0. "\$\{STEP_ARGS\[@\]\}" \| jq / { copying=1 } copying { print } copying && /steps\.json"$/ { exit }' \
  "$SCRIPT" >"$TEST_DIR/steps-json.sh"
awk '/^verify_server_side_bounds\(\) \{/ { copying=1 } copying { print } copying && /^\}/ { exit }' \
  "$SCRIPT" >"$TEST_DIR/verify.sh"
[[ -s "$TEST_DIR/consts.sh" && -s "$TEST_DIR/step-args.sh" && -s "$TEST_DIR/steps-json.sh" && -s "$TEST_DIR/verify.sh" ]] ||
  fail "could not extract production code from $SCRIPT"
[[ "$(wc -l <"$TEST_DIR/consts.sh" | tr -d ' ')" == 4 ]] || fail "expected 4 extracted constants"

# shellcheck disable=SC2034
(
  MAIN_CLASS=org.example.Main
  JAR_URI=s3://example-bucket/jars/app.jar
  STEP_TIMEOUT_SECONDS=1200
  WORK_DIR="$TEST_DIR"
  DRIVER_ARGS=(--orcid-xml 's3://example-bucket/orcid/x-00*.xml' --attempt 1 --name 'a b;$(touch PWNED)')
  # shellcheck source=/dev/null
  source "$TEST_DIR/consts.sh"
  # shellcheck source=/dev/null
  source "$TEST_DIR/step-args.sh"
  # shellcheck source=/dev/null
  source "$TEST_DIR/steps-json.sh"
) || fail "steps.json builder failed"
jq -e 'length == 1 and .[0].Jar == "command-runner.jar" and .[0].ActionOnFailure == "TERMINATE_CLUSTER"
  and .[0].Args[0:3] == ["timeout", "--kill-after=60", "1200"] and .[0].Args[3:5] == ["bash", "-c"]
  and .[0].Args[6:9] == ["scholarchain-pipeline-driver", "s3://example-bucket/jars/app.jar", "/home/hadoop/scholarchain-hadoop-assembly.jar"]
  and .[0].Args[9] == "org.example.Main" and .[0].Args[10:12] == ["--orcid-xml", "s3://example-bucket/orcid/x-00*.xml"]
  and (.[0] | has("MainClass") | not)' \
  "$TEST_DIR/steps.json" >/dev/null || fail "steps.json does not carry the server-side timeout: $(cat "$TEST_DIR/steps.json")"
ok "steps.json: one command-runner.jar step, Args start with timeout --kill-after=60 1200, TERMINATE_CLUSTER"

# ---------------------------------------------------------------- the step script passes data as argv
# Run the production STEP_SCRIPT locally with doubles for aws (jar copy) and hadoop (echo argv).
mkdir -p "$TEST_DIR/node/bin" "$TEST_DIR/node/cwd"
cat >"$TEST_DIR/node/bin/aws" <<'EOF'
#!/usr/bin/env bash
[[ "$1 $2" == "s3 cp" ]] || exit 98
: >"$4"
EOF
cat >"$TEST_DIR/node/bin/hadoop" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$@"
EOF
chmod +x "$TEST_DIR/node/bin/aws" "$TEST_DIR/node/bin/hadoop"
: >"$TEST_DIR/node/cwd/x-00match.xml" # a glob in a driver argument must not expand against this
# shellcheck source=/dev/null
source "$TEST_DIR/consts.sh"
node_jar="$TEST_DIR/node/app.jar"
step_out="$(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  timeout "--kill-after=${KILL_AFTER_SECONDS}" 30 bash -c "$STEP_SCRIPT" "$STEP_NAME" \
  s3://example-bucket/jars/app.jar "$node_jar" org.example.Main --orcid-xml 'x-00*.xml' --name 'a b;$(touch PWNED)')" ||
  fail "step script failed locally"
expected="$(printf '%s\n' jar "$node_jar" org.example.Main --orcid-xml 'x-00*.xml' --name 'a b;$(touch PWNED)')"
[[ "$step_out" == "$expected" ]] || fail "step script changed the argv: $step_out"
[[ ! -e "$TEST_DIR/node/cwd/PWNED" ]] || fail "step script evaluated a driver argument as shell"
ok "step script copies the jar then execs hadoop jar with the argv unchanged (no glob, no eval)"

status=0
(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  bash -c "$STEP_SCRIPT" "$STEP_NAME" s3://example-bucket/jars/app.jar "$node_jar" org.example.Main) >/dev/null 2>&1 || status=$?
[[ "$status" != 0 ]] || fail "step script overwrote an existing node jar"
ok "step script refuses when the node jar already exists"

# The timeout wrapper ends a hung step: a hadoop double that sleeps is killed at the bound.
cat >"$TEST_DIR/node/bin/hadoop" <<'EOF'
#!/usr/bin/env bash
sleep 30
EOF
rm -f "$node_jar"
status=0
SECONDS=0
(cd "$TEST_DIR/node/cwd" && PATH="$TEST_DIR/node/bin:$PATH" \
  timeout --kill-after=1 2 bash -c "$STEP_SCRIPT" "$STEP_NAME" s3://example-bucket/jars/app.jar "$node_jar" org.example.Main) \
  >/dev/null 2>&1 || status=$?
((status == 124 || status == 137)) || fail "hung step was not ended by timeout (exit $status)"
((SECONDS < 10)) || fail "hung step ran ${SECONDS}s, past the 2s bound"
ok "a hung step is ended by the timeout wrapper (exit ${status}), so ActionOnFailure=TERMINATE_CLUSTER applies"

# ---------------------------------------------------------------- read-back verification fails closed
verify_case() { # verify_case <label> <expect pass|fail> <idle> <auto> <steps text> [get-policy status]
  # dbl_* names: the production function declares locals idle/auto, which would shadow these
  # inside the aws double (bash dynamic scoping).
  local label="$1" expect="$2" dbl_idle="$3" dbl_auto="$4" dbl_steps="$5" dbl_get_status="${6:-0}" status=0
  # shellcheck disable=SC2034,SC2329
  (
    CLUSTER_ID=j-TEST123
    REGION=test-region
    IDLE_TIMEOUT_SECONDS=600
    STEP_TIMEOUT_SECONDS=1200
    [[ "$KILL_AFTER_SECONDS" == 60 ]] || exit 3 # readonly production value, sourced from consts.sh above
    aws() {
      case "$*" in
        'emr get-auto-termination-policy '*)
          ((dbl_get_status == 0)) || return "$dbl_get_status"
          echo "$dbl_idle"
          ;;
        'emr describe-cluster '*"Cluster.AutoTerminate"*) echo "$dbl_auto" ;;
        'emr list-steps '*) printf '%b\n' "$dbl_steps" ;;
        *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
      esac
    }
    die() { echo "ERROR: $*" >&2; exit 1; }
    # shellcheck source=/dev/null
    source "$TEST_DIR/verify.sh"
    verify_server_side_bounds
  ) >"$TEST_DIR/verify.out" 2>&1 || status=$?
  if [[ "$expect" == pass ]]; then
    [[ "$status" == 0 ]] || fail "$label: expected pass: $(cat "$TEST_DIR/verify.out")"
    has "$TEST_DIR/verify.out" "server-side bounds verified: IdleTimeout=600s"
  else
    [[ "$status" == 1 ]] || fail "$label: expected die (exit 1), got $status: $(cat "$TEST_DIR/verify.out")"
    has "$TEST_DIR/verify.out" "terminating"
  fi
  ok "verify: $label -> $expect"
}
GOOD_STEPS='command-runner.jar\ttimeout\t--kill-after=60\t1200'
verify_case "all bounds present" pass 600 True "$GOOD_STEPS"
verify_case "policy IdleTimeout differs" fail 3600 True "$GOOD_STEPS"
verify_case "no policy (None)" fail None True "$GOOD_STEPS"
verify_case "policy read fails" fail 600 True "$GOOD_STEPS" 254
verify_case "AutoTerminate false" fail 600 False "$GOOD_STEPS"
verify_case "step without timeout" fail 600 True 's3://b/app.jar\t--output-root\ts3://b/out\t--snapshot'
verify_case "step timeout differs" fail 600 True 'command-runner.jar\ttimeout\t--kill-after=60\t3600'
verify_case "two steps" fail 600 True "${GOOD_STEPS}\n${GOOD_STEPS}"

echo "PASS: ${PASS} checks (server-side step timeout and idle auto-termination are planned, built and verified; no AWS call)"
