#!/usr/bin/env bash
# Local regression test for scripts/run-bounded-spark.sh. No AWS CLI call, credential, approval
# record, cluster or network access is used: a fake `aws` on PATH fails and logs any call, and the
# execute-path functions are driven by sourcing the script with a shell AWS double.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
SCRIPT="$ROOT/scripts/run-bounded-spark.sh"
# The sourced execute-path functions (section 6) come from SC_TEST_SCRIPTS_SRC when it is set
# (another copy of scripts/, for mutation runs; scripts/test/mutants.sh). The dry-run sections
# always run the real script, which needs the real repository's tracked records.
SOURCED_SCRIPT="${SC_TEST_SCRIPTS_SRC:-$ROOT/scripts}/run-bounded-spark.sh"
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
unset SC_EMR_SERVICE_ROLE SC_EMR_INSTANCE_PROFILE SC_EMR_SUBNET_ID SC_EMR_LOG_URI SC_EMR_RELEASE SC_EMR_SECURITY_CONFIG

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

BASE=(
  --env dev --account 111122223333 --region us-east-1
  --max-instances 2 --instance-type m5.xlarge --max-minutes 40 --step-timeout-minutes 25 --max-cost-usd 5
  --main-class org.example.PlaceholderMain
  --jar s3://example-bucket/jars/placeholder.jar
  --hadoop-run-dir s3://example-bucket/in/hadoop/snapshot-x/run-aaaa
  --resolution-run-dir s3://example-bucket/in/resolve/run-bbbb
  --config s3://example-bucket/in/config/application.conf
  --spark-config s3://example-bucket/in/config/spark-analytics.conf
  --output-root s3://example-bucket/out/spark/attempt-1
  --evidence-dir "$TEST_DIR/evidence-dry"
)

without() { # without <flag>: BASE minus that flag and its value, into ARGS
  local drop="$1" i=0
  ARGS=()
  while ((i < ${#BASE[@]})); do
    if [[ "${BASE[$i]}" == "$drop" ]]; then
      i=$((i + 2))
      continue
    fi
    ARGS+=("${BASE[$i]}")
    i=$((i + 1))
  done
}

with() { # with <flag> <value>: BASE with that flag's value replaced, into ARGS
  without "$1"
  ARGS+=("$1" "$2")
}

expect_refusal() { # expect_refusal <description> <expected message part> <args...>
  local desc="$1" msg="$2" status=0
  shift 2
  (cd "$ROOT" && bash "$SCRIPT" "$@") >"$TEST_DIR/out" 2>&1 || status=$?
  ((status != 0)) || fail "$desc: expected a refusal, got exit 0: $(cat "$TEST_DIR/out")"
  grep -F -- "$msg" "$TEST_DIR/out" >/dev/null || fail "$desc: message '$msg' not in: $(cat "$TEST_DIR/out")"
  no_aws_calls "$desc"
  ok "$desc"
}

# 1. dry-run by default: plan printed, exit 0, no AWS call, nothing written
(cd "$ROOT" && bash "$SCRIPT" "${BASE[@]}") >"$TEST_DIR/dry.out" 2>&1 || fail "dry-run exited non-zero: $(cat "$TEST_DIR/dry.out")"
no_aws_calls "dry-run"
for want in 'DRY RUN (no AWS call made' '"ActionOnFailure":"TERMINATE_CLUSTER"' 'spark-submit --master yarn --deploy-mode client' \
  '--class org.example.PlaceholderMain' 'timeout --kill-after=120 1500' '--auto-terminate' 'Name=Spark' \
  'spark.yarn.maxAppAttempts=1' 'InstanceGroupType=CORE,InstanceCount=1,InstanceType=m5.xlarge' \
  '--output-root s3://example-bucket/out/spark/attempt-1' 'unset now        : SC_EMR_SERVICE_ROLE'; do
  grep -F -- "$want" "$TEST_DIR/dry.out" >/dev/null || fail "dry-run output lacks: $want"
done
[[ ! -e "$TEST_DIR/evidence-dry" ]] || fail "dry-run created the evidence directory"
ok "dry-run prints the exact plan, makes no AWS call and writes nothing"

# step JSON printed by the dry run is valid JSON with the expected shape
sed -n '/^Step JSON/{n;p;}' "$TEST_DIR/dry.out" >"$TEST_DIR/steps.json"
jq -e 'length == 2 and .[1].Args[0] == "timeout" and .[1].Args[3] == "spark-submit" and all(.[]; .Jar == "command-runner.jar")' \
  "$TEST_DIR/steps.json" >/dev/null || fail "dry-run step JSON is invalid or has the wrong shape"
# P13-R1-10: the fetch step's server-side timeout also kills after the grace period. The dry run
# above runs the real script (it needs the real repository's records), so the step definition is
# also checked in SOURCED_SCRIPT, the copy a mutation run edits.
jq -e '.[0].Args[0:4] == ["timeout", "--kill-after=120", "300", "bash"]' "$TEST_DIR/steps.json" >/dev/null ||
  fail "fetch step Args: $(jq -c '.[0].Args[0:4]' "$TEST_DIR/steps.json")"
# shellcheck disable=SC2016 # the pattern is literal script source
grep -qE '^ *FETCH_STEP_ARGS=\(timeout "--kill-after=\$\{KILL_AFTER_SECONDS\}" "\$FETCH_STEP_TIMEOUT_SECONDS" bash -c ' "$SOURCED_SCRIPT" ||
  fail "the fetch step in ${SOURCED_SCRIPT} is not bounded with timeout --kill-after"
with --config-arg-form s3
(cd "$ROOT" && bash "$SCRIPT" "${ARGS[@]}") >"$TEST_DIR/dry-s3.out" 2>&1 || fail "s3 config form dry-run failed"
sed -n '/^Step JSON/{n;p;}' "$TEST_DIR/dry-s3.out" | jq -e 'length == 1 and (.[0].Args | index("s3://example-bucket/in/config/application.conf")) != null' >/dev/null ||
  fail "s3 config form must have one step that passes the config URI"
no_aws_calls "s3 config form dry-run"
ok "step JSON is valid; local form has a fetch step, s3 form passes URIs"

# 2. missing bounds and arguments are refused (no defaults)
for flag in --env --account --region --max-instances --instance-type --max-minutes --step-timeout-minutes \
  --max-cost-usd --main-class --jar --hadoop-run-dir --resolution-run-dir --config --spark-config --output-root; do
  without "$flag"
  expect_refusal "missing $flag refused" "$flag is required" "${ARGS[@]}"
done

# 3. out-of-range and unknown values are refused
with --env prod; expect_refusal "unknown environment refused" "unknown environment 'prod'" "${ARGS[@]}"
with --max-instances 4; expect_refusal "instances above hard cap refused" "exceeds the hard cap 3" "${ARGS[@]}"
with --max-instances 0; expect_refusal "zero instances refused" "--max-instances must be a positive integer" "${ARGS[@]}"
with --instance-type m5.24xlarge; expect_refusal "instance type outside allowlist refused" "not in allowlist" "${ARGS[@]}"
with --max-minutes 61; expect_refusal "minutes above hard cap refused" "exceeds the hard cap 60" "${ARGS[@]}"
with --step-timeout-minutes 40; expect_refusal "step timeout not below wall clock refused" "must be below --max-minutes" "${ARGS[@]}"
with --max-cost-usd 26; expect_refusal "cost above hard cap refused" "exceeds the hard cap 25" "${ARGS[@]}"
with --max-cost-usd 0; expect_refusal "zero cost bound refused" "must be above 0" "${ARGS[@]}"
with --max-cost-usd abc; expect_refusal "non-numeric cost refused" "must be a number" "${ARGS[@]}"
with --account 12345; expect_refusal "malformed account refused" "12-digit" "${ARGS[@]}"
with --main-class 'Main;rm'; expect_refusal "unsafe main class refused" "fully qualified class name" "${ARGS[@]}"
with --jar s3://example-bucket/jars/x.zip; expect_refusal "non-jar refused" "must name a .jar object" "${ARGS[@]}"
with --output-root s3://example-bucket/in/hadoop; expect_refusal "output root containing an input refused" "overlaps input" "${ARGS[@]}"
with --output-root s3://example-bucket/in/resolve/run-bbbb/out; expect_refusal "output root inside an input refused" "overlaps input" "${ARGS[@]}"
with --output-root s3://example-bucket/out/../in; expect_refusal "dot-dot output root refused" "--output-root must be an s3://" "${ARGS[@]}"
with --hadoop-run-dir 'file:///tmp/x'; expect_refusal "non-S3 input refused" "--hadoop-run-dir must be an s3://" "${ARGS[@]}"
with --hadoop-format parquet; expect_refusal "unknown hadoop format refused" "--hadoop-format must be one of" "${ARGS[@]}"
with --evidence-dir "$ROOT/docs/agent-runs/phase-06/evidence"; expect_refusal "evidence dir under docs/agent-runs refused" "must not be under docs/agent-runs" "${ARGS[@]}"
expect_refusal "overwrite app arg refused" "never passes overwrite" "${BASE[@]}" --app-arg --overwrite
expect_refusal "delete app arg refused" "never passes overwrite" "${BASE[@]}" --app-arg mode=Delete
expect_refusal "app arg repeating a standard flag refused" "repeats a flag" "${BASE[@]}" --app-arg --output-root
expect_refusal "repeated option refused" "repeated option --env" "${BASE[@]}" --env dev
expect_refusal "unknown argument refused" "unknown argument" "${BASE[@]}" --force

# 4. approval record: required for --execute, exact path only
SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-0abc SC_EMR_LOG_URI=s3://example-logs/emr \
  expect_refusal "execute without approval record refused" "--approval-record is required with --execute" "${BASE[@]}" --execute
expect_refusal "execute with unset environment refused" "unset environment variables" "${BASE[@]}" --execute
SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-0abc SC_EMR_LOG_URI=s3://example-logs/emr \
  expect_refusal "other human-gate record refused" "approval record must be exactly docs/agent-runs/phase-06/human-gate-emr-spark-run.md" \
  "${BASE[@]}" --execute --approval-record docs/agent-runs/phase-04/human-gate.md
SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-0abc SC_EMR_LOG_URI=s3://example-logs/emr \
  expect_refusal "non-normalized record path refused" "approval record must be exactly" \
  "${BASE[@]}" --execute --approval-record docs/agent-runs/./phase-06/human-gate-emr-spark-run.md
SC_EMR_LOG_URI=s3://example-bucket/out/spark/attempt-1/logs \
  expect_refusal "log URI inside output root refused" "SC_EMR_LOG_URI overlaps --output-root" "${BASE[@]}"
if [[ ! -e "$ROOT/docs/agent-runs/phase-06/human-gate-emr-spark-run.md" ]]; then
  SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-0abc SC_EMR_LOG_URI=s3://example-logs/emr \
    expect_refusal "execute with absent record refused" "approval record not found" \
    "${BASE[@]}" --execute --approval-record docs/agent-runs/phase-06/human-gate-emr-spark-run.md
  (cd "$ROOT" && bash "$SCRIPT" "${BASE[@]}" --approval-record docs/agent-runs/phase-06/human-gate-emr-spark-run.md) >"$TEST_DIR/dry-rec.out" 2>&1 ||
    fail "dry-run with absent record should still print the plan"
  grep -F 'does not exist: --execute would be refused' "$TEST_DIR/dry-rec.out" >/dev/null || fail "dry-run does not report the absent record"
  no_aws_calls "dry-run with absent record"
  ok "dry-run reports the absent record and still makes no AWS call"
else
  echo "skip - the approval record exists; absent-record cases not run"
fi

# 5. static: no deletion or overwrite command in the script's code lines
if grep -nvE '^[[:space:]]*#' "$SCRIPT" | grep -nE '(^|[^[:alnum:]_.-])rm[[:space:]]|s3[[:space:]]+rm|--delete|--overwrite|s3[[:space:]]+sync|rmdir' >"$TEST_DIR/static.out"; then
  fail "deletion or overwrite command in code: $(cat "$TEST_DIR/static.out")"
fi
grep -qx 'set -o noclobber' "$SCRIPT" || fail "noclobber is not set"
ok "no rm, s3 rm, sync, --delete or --overwrite in code; noclobber set"

# 6. execute-path functions with a shell AWS double (sourced; main does not run when sourced)
run_sourced() { # run_sourced <name> <body>; body runs after sourcing, with the aws double defined
  local name="$1" body="$2" status=0
  mkdir -p "$TEST_DIR/$name/ev"
  (
    # shellcheck source=/dev/null
    source "$SOURCED_SCRIPT"
    # Variables below are read by the sourced functions.
    # shellcheck disable=SC2034
    {
      REGION=us-east-1
      OUT_BUCKET=example-bucket
      OUT_KEY=out/spark/attempt-1
      OUTPUT_ROOT=s3://example-bucket/out/spark/attempt-1
      EVIDENCE_ABS="$TEST_DIR/$name/ev"
      CALLS="$TEST_DIR/$name/calls"
      MAX_MINUTES=1
      EXPECTED_STEPS=2
      MANIFEST_NAME=_run-manifest.json
      LOG_URI=s3://example-logs/emr
    }
    eval "$body"
  ) >"$TEST_DIR/$name/out" 2>&1 || status=$?
  echo "$status" >"$TEST_DIR/$name/status"
}
status_of() { cat "$TEST_DIR/$1/status"; }
out_has() { grep -F -- "$2" "$TEST_DIR/$1/out" >/dev/null || fail "$1: output lacks '$2': $(cat "$TEST_DIR/$1/out")"; }
calls_of() { if [[ -f "$TEST_DIR/$1/calls" ]]; then grep -c -- "$2" "$TEST_DIR/$1/calls" || true; else echo 0; fi; }

# shellcheck disable=SC2016
run_sourced out-nonempty 'aws() { echo "$*" >>"$CALLS"; echo 1; }; check_output_root_empty'
[[ "$(status_of out-nonempty)" == 1 ]] || fail "non-empty output root must be refused"
out_has out-nonempty "is not empty; use a new --output-root"
ok "non-empty output root refused (nothing deleted)"

# shellcheck disable=SC2016
run_sourced out-listfail 'aws() { echo "$*" >>"$CALLS"; return 255; }; check_output_root_empty'
[[ "$(status_of out-listfail)" == 1 ]] || fail "failed listing must be refused"
out_has out-listfail "could not list"
ok "failed output listing fails closed"

# shellcheck disable=SC2016
run_sourced out-empty 'aws() { echo "$*" >>"$CALLS"; echo 0; }; check_output_root_empty; echo EMPTY-OK'
[[ "$(status_of out-empty)" == 0 ]] || fail "empty output root must pass: $(cat "$TEST_DIR/out-empty/out")"
out_has out-empty EMPTY-OK
ok "empty output root passes"

# Phase 13 rule 2: the script's own aws function runs every call under timeout (120 s; 2400 s for
# `aws emr wait`). The double here is `timeout`, so the script's aws wrapper itself is exercised.
# shellcheck disable=SC2016
run_sourced aws-timeout 'timeout() { echo "timeout $*" >>"$CALLS"; }; aws emr describe-cluster --cluster-id j-X; aws emr wait cluster-terminated --cluster-id j-X'
[[ "$(status_of aws-timeout)" == 0 ]] || fail "aws wrapper: $(cat "$TEST_DIR/aws-timeout/out")"
grep -qxF "timeout --foreground -k 30 120 aws emr describe-cluster --cluster-id j-X" "$TEST_DIR/aws-timeout/calls" ||
  fail "aws call not under timeout 120: $(cat "$TEST_DIR/aws-timeout/calls")"
grep -qxF "timeout --foreground -k 30 2400 aws emr wait cluster-terminated --cluster-id j-X" "$TEST_DIR/aws-timeout/calls" ||
  fail "aws emr wait not under timeout 2400: $(cat "$TEST_DIR/aws-timeout/calls")"
ok "every AWS CLI call runs under timeout --foreground -k 30 (120 s per call, 2400 s for aws emr wait; KILL 30 s after the TERM, P13-R1-10)"

# timeout branch, waiter succeeds: terminate once, report confirmed
# shellcheck disable=SC2016
run_sourced bound-ok '
aws() {
  echo "$*" >>"$CALLS"
  case "$*" in
    "emr describe-cluster "*) echo RUNNING ;;
    "emr terminate-clusters "*) : ;;
    "emr wait cluster-terminated "*) return 0 ;;
    *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
  esac
}
CLUSTER_ID=j-TEST123; CLUSTER_DONE=0; trap cleanup EXIT
START=$((SECONDS - 100000))
poll_cluster
handle_bound_exceeded'
[[ "$(status_of bound-ok)" == 1 ]] || fail "bound exceeded must exit 1"
out_has bound-ok "cluster termination confirmed"
[[ "$(calls_of bound-ok 'terminate-clusters')" == 1 ]] || fail "expected exactly one terminate request when confirmed"
ok "wall-clock bound terminates the created cluster and confirms termination"

# timeout branch, waiter fails: termination unconfirmed, EXIT trap retries
# shellcheck disable=SC2016
run_sourced bound-unconfirmed '
aws() {
  echo "$*" >>"$CALLS"
  case "$*" in
    "emr describe-cluster "*) echo RUNNING ;;
    "emr terminate-clusters "*) : ;;
    "emr wait cluster-terminated "*) return 255 ;;
    *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
  esac
}
CLUSTER_ID=j-TEST123; CLUSTER_DONE=0; trap cleanup EXIT
START=$((SECONDS - 100000))
poll_cluster
handle_bound_exceeded'
[[ "$(status_of bound-unconfirmed)" == 1 ]] || fail "unconfirmed termination must exit 1"
out_has bound-unconfirmed "termination of j-TEST123 is unconfirmed; cleanup will retry"
grep -F 'cluster termination confirmed' "$TEST_DIR/bound-unconfirmed/out" >/dev/null && fail "must not claim confirmed termination"
[[ "$(calls_of bound-unconfirmed 'terminate-clusters')" == 2 ]] || fail "expected the EXIT trap to retry termination"
ok "failed waiter leaves termination unconfirmed and the trap retries"

# a failed step is refused
# shellcheck disable=SC2016
run_sourced step-failed 'aws() { echo "$*" >>"$CALLS"; printf "COMPLETED\tFAILED\n"; }; CLUSTER_ID=j-TEST123; verify_steps'
[[ "$(status_of step-failed)" == 1 ]] || fail "failed step must be refused"
out_has step-failed "a step did not complete"
ok "a failed step is refused"

# no run directory ("None" from the CLI) is refused
# shellcheck disable=SC2016
run_sourced no-run 'aws() { echo "$*" >>"$CALLS"; echo None; }; locate_run_dir'
[[ "$(status_of no-run)" == 1 ]] || fail "missing run directory must be refused"
out_has no-run "expected exactly one run directory under s3://example-bucket/out/spark/attempt-1/, found 0"
ok "no run directory is refused"

# copy-back: manifest copied to the evidence dir, run id checked, counters copied when present
# shellcheck disable=SC2016
run_sourced copy-ok '
aws() {
  echo "$*" >>"$CALLS"
  case "$*" in
    "s3api list-objects-v2 "*) printf "out/spark/attempt-1/run-abc123/\n" ;;
    "s3api head-object "*) echo "{}" ;;
    "s3 cp "*)
      # aws s3 cp --region <r> <src> <dst> --only-show-errors: the destination is $6
      case "$6" in
        *_run-manifest.json) echo "{\"provenance\":{\"runId\":\"run-abc123\"}}" >"$6" ;;
        *_counters.json) echo "{}" >"$6" ;;
      esac ;;
    *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
  esac
}
locate_run_dir; copy_back; echo "RUN=$RUN_ID COUNTERS=$COUNTERS_COPIED"'
[[ "$(status_of copy-ok)" == 0 ]] || fail "copy-back failed: $(cat "$TEST_DIR/copy-ok/out")"
out_has copy-ok "RUN=run-abc123 COUNTERS=true"
[[ -s "$TEST_DIR/copy-ok/ev/_run-manifest.json" && -s "$TEST_DIR/copy-ok/ev/_counters.json" ]] || fail "manifest or counters not copied"
ok "run manifest and counters copied back to the evidence directory"

# copy-back refuses a manifest whose run id differs from the directory
# shellcheck disable=SC2016
run_sourced copy-mismatch '
aws() {
  echo "$*" >>"$CALLS"
  case "$*" in
    "s3api list-objects-v2 "*) printf "out/spark/attempt-1/run-abc123/\n" ;;
    "s3api head-object "*) echo "{}" ;;
    "s3 cp "*) echo "{\"provenance\":{\"runId\":\"run-other\"}}" >"$6" ;;
    *) return 99 ;;
  esac
}
locate_run_dir; copy_back'
[[ "$(status_of copy-mismatch)" == 1 ]] || fail "manifest run id mismatch must be refused"
out_has copy-mismatch "differs from the run directory"
ok "manifest run id mismatch refused"

# copy-back never replaces an existing local file
# shellcheck disable=SC2016
run_sourced copy-exists '
echo old >"$EVIDENCE_ABS/_run-manifest.json"
aws() { echo "$*" >>"$CALLS"; echo "{}"; }
RUN_URI=s3://example-bucket/out/spark/attempt-1/run-abc123/; RUN_ID=run-abc123
copy_back'
[[ "$(status_of copy-exists)" == 1 ]] || fail "existing local manifest must be refused"
out_has copy-exists "local file exists (nothing is overwritten)"
[[ "$(cat "$TEST_DIR/copy-exists/ev/_run-manifest.json")" == old ]] || fail "existing local file was changed"
ok "existing local evidence file is never replaced"

no_aws_calls "whole test (fake CLI)"
echo "PASS: ${PASS} checks; no AWS CLI call was made"
