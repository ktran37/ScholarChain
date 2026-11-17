#!/usr/bin/env bash
# Offline tests of scripts/run-bounded-pipeline.sh, workflow engine --execute path and the Phase 12
# direct-engine widening (P12-R1-03, P12-R1-16). Runs the production script in a throw-away git
# repository (the approval record must be git-tracked) with the fake aws and sleep of
# scripts/test/fakes on PATH: no AWS call, no cluster, no credential.
#
# Covered: start-execution with the built input (the only write), read-only polling until the
# execution ends, output checks (one run directory, _SUCCESS, manifest executor and snapshot), the
# report files; refusals before start-execution (non-empty output prefix, missing input, record
# without engine: workflow, unset variables, attempt/snapshot bounds); failure after start (FAILED
# execution, bad outputs); --env course and m6g.xlarge on the direct engine.
#
# Input contract against the Terraform Validate state: the JSONata expression itself cannot be
# evaluated offline (no JSONata evaluator is installed; adding one is a new third-party dependency,
# and the only other evaluator is the AWS states:TestState API, an AWS call this round forbids).
# Instead the test reads the Validate block from infra/terraform/modules/workflow/main.tf and
# checks the script against it: the set of input fields it references equals the set of fields the
# script emits, and its attempt, snapshot-length, argument-count and key-prefix bounds equal the
# script's constants (the state machine's real evaluation happens at the first live execution).
# The single-quoted grep and sed patterns match the literal JSONata text ($in., $count); nothing
# in them is meant to expand.
# shellcheck disable=SC2016
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/../test/lib.sh"

setup_repo
cd "$REPO"
TF_WORKFLOW="${REAL_ROOT}/infra/terraform/modules/workflow/main.tf"
SCRIPT="scripts/run-bounded-pipeline.sh"
SM="arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline"
WF_ENV=(SC_PIPELINE_STATE_MACHINE_ARN="$SM" SC_ARTIFACT_BUCKET=example-artifact-bucket SC_EMR_INSTANCE_TYPE=m6g.xlarge
  SC_EMR_MAX_NODES=2 SC_PIPELINE_MAX_SECONDS=3600 SC_AWS_REGION=us-east-1)
WF=(--engine workflow --env course --snapshot snapshot-test --instance-type m6g.xlarge --max-instances 2 --max-minutes 60)

write_record docs/agent-runs/test/human-gate-pipeline.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 2" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.40" "max-cost-usd: 1" "engine: workflow"
write_record docs/agent-runs/test/human-gate-pipeline-no-engine.md "approval: bounded-pipeline-run" "environment: course" \
  "max-instances: 2" "max-minutes: 60" "instance-type: m6g.xlarge" "estimated-cost-usd: 0.40" "max-cost-usd: 1"
commit_all "human: pipeline records" >/dev/null
REC=docs/agent-runs/test/human-gate-pipeline.md

RUN_DIR="bounded-run/course/out/attempt-1/snapshot-test/run-20261116T000000Z-abcdef01/"
fake_success() {
  rm -f "${FAKE_DIR}"/{exec-poll,missing-keys,existing-count,start-input.json}
  printf 'RUNNING\nRUNNING\nSUCCEEDED\n' >"${FAKE_DIR}/exec-statuses"
  printf '%s\n' "$RUN_DIR" >"${FAKE_DIR}/run-prefixes"
  jq -n '{runId: "run-20261116T000000Z-abcdef01", executor: "hadoop-job-runner", datasetSnapshot: "snapshot-test"}' >"${FAKE_DIR}/manifest.json"
}
starts() { aws_calls | grep -c '^stepfunctions start-execution ' || true; }

# ---------------------------------------------------------------- positive: execute
# A logging shim in front of the real timeout (Phase 13 rule 2: every AWS call under timeout).
REAL_TIMEOUT="$(command -v timeout)"
mkdir -p "${T}/shim"
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"${FAKE_DIR}/timeout.log"\nexec %q "$@"\n' "$REAL_TIMEOUT" >"${T}/shim/timeout"
chmod +x "${T}/shim/timeout"
fake_success
reset_fake_logs
rm -f "${FAKE_DIR}/timeout.log"
out="${T}/wf-exec.out"
run_ok "workflow execute" "$out" env PATH="${T}/shim:${PATH}" "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/report"
n_aws="$(grep -c . "${FAKE_DIR}/aws.log")"
n_timed="$(grep -c '^--foreground -k 30 120 aws ' "${FAKE_DIR}/timeout.log" || true)"
[[ "$n_aws" -gt 0 && "$n_aws" == "$n_timed" ]] || fail "AWS calls ${n_aws}, under timeout ${n_timed}: $(cat "${FAKE_DIR}/timeout.log" 2>/dev/null)"
ok "every one of the ${n_aws} AWS CLI calls of the execute path runs under timeout --foreground -k 30 120 (KILL 30 s after the TERM, P13-R1-10)"
has "$out" "SUCCEEDED; report ${T}/report; the state machine terminated its cluster"
has "$out" "hadoop run: run-20261116T000000Z-abcdef01"
[[ "$(starts)" == 1 ]] || fail "expected exactly one start-execution: $(aws_calls)"
aws_calls | grep -q "^stepfunctions start-execution --region us-east-1 --state-machine-arn ${SM} --name course-snapshot-test-a1-" ||
  fail "start-execution arguments: $(aws_calls)"
cmp -s "${FAKE_DIR}/start-input.json" "${T}/report/execution-input.json" || fail "the started input differs from the reported input"
[[ "$(grep -c '^stepfunctions describe-execution .*--query status ' "${FAKE_DIR}/aws.log")" == 3 ]] || fail "expected 3 status polls: $(aws_calls)"
[[ "$(wc -l <"${FAKE_DIR}/sleep.log" | tr -d ' ')" == 2 && "$(sort -u "${FAKE_DIR}/sleep.log")" == 30 ]] || fail "polling sleeps: $(cat "${FAKE_DIR}/sleep.log")"
ok "execute: one start-execution with the reported input, polled every 30 s until SUCCEEDED (3 polls, 2 sleeps)"
if aws_calls | grep -Ev '^(s3api head-object|s3api list-objects-v2|stepfunctions start-execution|stepfunctions describe-execution|s3 cp) ' | grep -q .; then
  fail "unexpected AWS call: $(aws_calls)"
fi
aws_calls | grep -q "^s3api head-object --region us-east-1 --bucket example-artifact-bucket --key ${RUN_DIR}_SUCCESS$" || fail "no _SUCCESS check"
aws_calls | grep -q "^s3 cp --region us-east-1 s3://example-artifact-bucket/${RUN_DIR}_run-manifest.json " || fail "no manifest copy"
ok "the only write is start-execution; outputs checked read-only (_SUCCESS, manifest copy)"
jq -e --arg sm "$SM" '.engine == "workflow" and .environment == "course" and .datasetSnapshot == "snapshot-test" and .attempt == 1
  and (.executionArn | startswith("arn:aws:states:")) and .approvalRecord == "docs/agent-runs/test/human-gate-pipeline.md"
  and .execution.status == "SUCCEEDED"' "${T}/report/run-summary.json" >/dev/null || fail "run-summary.json: $(cat "${T}/report/run-summary.json")"
[[ "$(jq -r .executor "${T}/report/_run-manifest.json")" == hadoop-job-runner ]] || fail "manifest not copied"
ok "report: run-summary.json (execution, record, cost) and _run-manifest.json"
# README Phase 13 work order item 6: dataset snapshot, run IDs, configuration, output locations.
jq -e --arg sm "$SM" --arg head "$(head_of)" --arg run "s3://example-artifact-bucket/${RUN_DIR}" '
  .gitSha == $head and .region == "us-east-1" and .stateMachineArn == $sm
  and .configuration == {instanceType: "m6g.xlarge", maxNodes: 2, maxMinutes: 60, executionTimeoutSeconds: 3600, runHadoop: true,
    runSpark: false, hadoopJarKey: "jars/scholarchain-hadoop-assembly.jar", sparkJarKey: null, executionInput: "execution-input.json"}
  and .runIds.executionArn == .executionArn and .runIds.hadoopRunId == "run-20261116T000000Z-abcdef01"
  and .outputs == {outputRoot: "s3://example-artifact-bucket/bounded-run/course/out/attempt-1", hadoopRunUri: $run, hadoopManifest: "_run-manifest.json"}' \
  "${T}/report/run-summary.json" >/dev/null || fail "item 6 fields of run-summary.json: $(cat "${T}/report/run-summary.json")"
ok "item 6: run-summary.json records the commit, Region, state machine, configuration (bounds, steps, jar, input file), run IDs and output locations"

# ---------------------------------------------------------------- failure after start
fake_success
printf 'RUNNING\nFAILED\n' >"${FAKE_DIR}/exec-statuses"
run_refused "execution FAILED" "execution ended FAILED" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-failed"
[[ "$(jq -r .status "${T}/r-failed/execution.json")" == FAILED ]] || fail "execution.json not written on failure"
ok "a failed execution leaves execution.json as evidence"
fake_success
printf '%s\n%s\n' "$RUN_DIR" "bounded-run/course/out/attempt-1/snapshot-test/run-other/" | tr '\n' '\t' >"${FAKE_DIR}/run-prefixes"
run_refused "two run directories" "expected exactly one run directory" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-two"
fake_success
echo "${RUN_DIR}_SUCCESS" >"${FAKE_DIR}/missing-keys"
run_refused "no _SUCCESS" "_SUCCESS missing under" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-nosuccess"
fake_success
jq -n '{executor: "local", datasetSnapshot: "snapshot-test"}' >"${FAKE_DIR}/manifest.json"
run_refused "manifest executor" "manifest executor is not hadoop-job-runner" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-exec"
fake_success
jq -n '{executor: "hadoop-job-runner", datasetSnapshot: "other"}' >"${FAKE_DIR}/manifest.json"
run_refused "manifest snapshot" "manifest datasetSnapshot differs" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r-snap"

# ---------------------------------------------------------------- refusals before start-execution
fake_success
reset_fake_logs
echo 1 >"${FAKE_DIR}/existing-count"
run_refused "output prefix not empty" "is not empty; use a new --attempt" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r1"
fake_success
echo "bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd" >"${FAKE_DIR}/missing-keys"
run_refused "missing input" "missing input in S3: s3://example-artifact-bucket/bounded-run/course/inputs/dtd/dblp-2023-06-28.dtd" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC" --report-dir "${T}/r2"
fake_success
run_refused "record without engine: workflow" "record lacks 'engine: workflow'" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute \
  --approval-record docs/agent-runs/test/human-gate-pipeline-no-engine.md --report-dir "${T}/r3"
run_refused "unset variables" "unset environment variables: SC_PIPELINE_STATE_MACHINE_ARN" bash "$SCRIPT" "${WF[@]}" --execute --approval-record "$REC"
run_refused "no approval record" "--approval-record is required with --execute" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --execute
run_refused "attempt above the state machine's bound (P12-R1-16)" "--attempt 100 is outside the state machine's range 1..99" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 100
run_refused "attempt far above the bound" "outside the state machine's range 1..99" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 99999999999999999999
run_refused "snapshot longer than 64" "--snapshot is longer than the state machine's 64 characters" \
  env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --snapshot "$(printf 's%.0s' {1..65})"
run_refused "a '.' key segment" "may not contain a '.' segment" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key jars/./s.jar
[[ "$(starts)" == 0 ]] || fail "a refusal started an execution: $(aws_calls)"
ok "no refusal started an execution"
out="${T}/wf-99.out"
run_ok "attempt 99" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --attempt 99
has "$out" '"attempt": 99'
ok "--attempt 99 (the bound) is accepted"

# ---------------------------------------------------------------- input contract vs the Validate state
awk '/^  validate = <<-EOT$/ { on = 1; next } on && /^  EOT$/ { exit } on { print }' "$TF_WORKFLOW" >"${T}/validate.jsonata"
[[ -s "${T}/validate.jsonata" ]] || fail "Validate block not found in ${TF_WORKFLOW}"
grep -o '\$in\.[A-Za-z]*' "${T}/validate.jsonata" | sed 's/^\$in\.//' | sort -u >"${T}/validate-fields"
out="${T}/wf-dry-h.out"
run_ok "hadoop dry run" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}"
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"${T}/in-hadoop.json"
out="${T}/wf-dry-s.out"
run_ok "spark dry run" "$out" env "${WF_ENV[@]}" bash "$SCRIPT" "${WF[@]}" --run-spark --spark-jar-key jars/spark.jar --spark-arg --x
sed -n '/^execution input  :$/,/^Planned actions/p' "$out" | sed '1d;$d' >"${T}/in-both.json"
jq -r 'keys[]' "${T}/in-hadoop.json" "${T}/in-both.json" | sort -u >"${T}/script-fields"
diff "${T}/validate-fields" "${T}/script-fields" >"${T}/fields.diff" || fail "Validate fields and script fields differ: $(cat "${T}/fields.diff")"
ok "the script emits exactly the input fields the Validate state reads: $(tr '\n' ' ' <"${T}/script-fields")"
jq -e '[.hadoopJarKey, .bootstrapKey, .dtdKey, .sparkJarKey] | map(select(. != null)) | all(startswith("bounded-run/"))
  and all(split("/") | all(test("^[A-Za-z0-9._=-]+$") and . != "." and . != ".."))' "${T}/in-both.json" >/dev/null ||
  fail "keys break the Validate key rule: $(cat "${T}/in-both.json")"
grep -qF "\$substring(\$k, 0, 12) = 'bounded-run/'" "${T}/validate.jsonata" || fail "Validate key prefix changed"
grep -qF "/^[A-Za-z0-9._=-]+\$/" "${T}/validate.jsonata" || fail "Validate key segment rule changed"
ok "every emitted key satisfies the Validate key rule (bounded-run/ prefix, [A-Za-z0-9._=-] segments, no . or ..)"
tf_attempt="$(sed -n 's/.*\$in\.attempt <= \([0-9]*\).*/\1/p' "${T}/validate.jsonata")"
tf_snap="$(sed -n 's/.*\[A-Za-z0-9._-\]{1,\([0-9]*\)}.*/\1/p' "${T}/validate.jsonata")"
tf_args="$(sed -n 's/.*\$count(\$a) <= \([0-9]*\).*/\1/p' "${T}/validate.jsonata")"
sc() { sed -n "s/^readonly $1=\([0-9]*\).*/\1/p" "$SCRIPT"; }
[[ -n "$tf_attempt" && "$tf_attempt" == "$(sc WORKFLOW_MAX_ATTEMPT)" ]] || fail "attempt bound: Terraform '${tf_attempt}' vs script '$(sc WORKFLOW_MAX_ATTEMPT)'"
[[ -n "$tf_snap" && "$tf_snap" == "$(sc WORKFLOW_MAX_SNAPSHOT_CHARS)" ]] || fail "snapshot bound: Terraform '${tf_snap}' vs script '$(sc WORKFLOW_MAX_SNAPSHOT_CHARS)'"
[[ -n "$tf_args" && "$tf_args" == "$(sc WORKFLOW_MAX_ARGS)" ]] || fail "argument bound: Terraform '${tf_args}' vs script '$(sc WORKFLOW_MAX_ARGS)'"
ok "the script's bounds equal the Validate state's: attempt <= ${tf_attempt}, snapshot <= ${tf_snap} chars, <= ${tf_args} args"
jq -e '(.hadoopArgs | length) <= 64 and (.sparkArgs | length) <= 64 and (.attempt | . >= 1 and . <= 99)
  and .runHadoop == true and .runSpark == true' "${T}/in-both.json" >/dev/null || fail "argument arrays: $(cat "${T}/in-both.json")"
ok "Hadoop and Spark argument arrays fit the bound"

# ---------------------------------------------------------------- direct engine widening (Phase 12)
reset_fake_logs
out="${T}/direct-course.out"
run_ok "direct engine on course with m6g.xlarge" "$out" bash "$SCRIPT" --env course --snapshot snapshot-test --instance-type m6g.xlarge --report-dir "${T}/d"
has "$out" "environment      : course"
has "$out" "type=m6g.xlarge"
has "$out" "DRY RUN (no AWS call made"
no_aws_calls "direct dry run"
ok "direct engine dry run accepts --env course and --instance-type m6g.xlarge; no AWS call"
run_refused "direct engine type outside the allowlist" "instance type 'm6g.2xlarge' not in allowlist" bash "$SCRIPT" --env course --snapshot s --instance-type m6g.2xlarge
run_refused "direct engine unknown env" "unknown environment 'prod'" bash "$SCRIPT" --env prod --snapshot s
run_refused "direct engine course without a record" "--approval-record is required with --execute" \
  env SC_ARTIFACT_BUCKET=b SC_EMR_SERVICE_ROLE=r SC_EMR_INSTANCE_PROFILE=p SC_EMR_SUBNET_ID=subnet-1 SC_EMR_LOG_URI=s3://l/ SC_AWS_REGION=us-east-1 \
  bash "$SCRIPT" --env course --snapshot s --instance-type m6g.xlarge --execute
no_aws_calls "direct refusals"
ok "direct engine refusals make no AWS call"

echo "PASS: ${PASS} checks (run-bounded-pipeline.sh workflow --execute and direct widening; offline, fakes only)"
