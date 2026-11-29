#!/usr/bin/env bash
# Offline tests of scripts/rollback.sh (P12-R1-03): a committed rollback record is satisfiable
# (it binds the environment and the target SHA, not HEAD; P12-R1-01 "same rule if shared"), the
# dry run and --execute paths, the plan restriction, and the refusals. init -lockfile=readonly
# (P12-R1-13). P12-R4-01: the plan the fake terraform returns is the one this configuration really
# plans for an image_tag change (scripts/test/fixtures/rollback-image-tag-plan.json, derived from
# the mock-provider apply-then-plan test and checked against it by test-terraform-offline.sh).
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
TARGET="$(head_of)" # an earlier, known-good revision
echo "# newer revision" >>scripts/README-rollback-test.txt
commit_all "newer revision" >/dev/null
DEPLOYED="$(head_of)" # the image_tag output in state: what is deployed now
write_outputs "$DEPLOYED"
# P12-R5-01: HEAD planned at the deployed image_tag changes nothing (no drift) unless a case
# below writes a drift into this file.
echo '[]' >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
printf '%s\n' "$TARGET" >"${FAKE_DIR}/ecr-tags"
TD="$(jq -r .services_task_definition_arn "${FAKE_DIR}/outputs.json")"
printf '%s\n' "$TD" >"${FAKE_DIR}/live-task-definition"
GRAPH_TD="$(jq -r .graph_task_definition_arn "${FAKE_DIR}/outputs.json")" # P10-LATE-01b
printf '%s\n' "$GRAPH_TD" >"${FAKE_DIR}/live-task-definition-graph"
printf '%s:%s\n' "$(jq -r .ecr_repository_urls.services "${FAKE_DIR}/outputs.json")" "$TARGET" >"${FAKE_DIR}/live-image"
ROLLBACK_PLAN="${TEST_LIB_DIR}/fixtures/rollback-image-tag-plan.json"
# P10-LATE-01b: 10 = six task definitions (plus graph), three services (plus graph), the state machine.
[[ "$(jq length "$ROLLBACK_PLAN")" == 10 ]] || fail "the rollback fixture should hold the 10 changes of an image_tag change"
for a in module.runtime.aws_ecs_task_definition.graph module.runtime.aws_ecs_service.graph; do
  jq -e --arg a "$a" 'any(.[]; .address == $a)' "$ROLLBACK_PLAN" >/dev/null || fail "the rollback fixture lacks ${a}"
done
cp "$ROLLBACK_PLAN" "${FAKE_DIR}/plan-changes.json"
# --execute runs Terraform under the human's own credentials (P12-R3-09); the fake caller is a
# human administrator role. The read-only and deployment roles are refused below.
HUMAN_ARN="arn:aws:sts::111122223333:assumed-role/HumanAdmin/someone"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"
STS_CALL="sts get-caller-identity --query Arn --output text"

echo 0 >"${T}/n"
record() { # record <target-sha> [estimated] [max] [approval]: writes and commits; prints the path
  local n rel
  n=$(($(cat "${T}/n") + 1))
  echo "$n" >"${T}/n"
  rel="docs/agent-runs/test/human-gate-rollback-${n}.md"
  write_record "$rel" "approval: ${4:-rollback}" "environment: course" "target-sha: $1" "estimated-cost-usd: ${2:-0.10}" "max-cost-usd: ${3:-1}"
  commit_all "human: rollback record ${n}" >/dev/null
  printf '%s' "$rel"
}
# record_with <target-sha> <extra line>...: a rollback record with extra key lines; prints the path.
record_with() {
  local n rel sha="$1"
  shift
  n=$(($(cat "${T}/n") + 1))
  echo "$n" >"${T}/n"
  rel="docs/agent-runs/test/human-gate-rollback-${n}.md"
  write_record "$rel" "approval: rollback" "environment: course" "target-sha: ${sha}" "estimated-cost-usd: 0.10" "max-cost-usd: 1" "$@"
  commit_all "human: rollback record ${n}" >/dev/null
  printf '%s' "$rel"
}
R=(bash scripts/rollback.sh --env course --to-sha "$TARGET")

# ---------------------------------------------------------------- positive: dry run and execute
REC="$(record "$TARGET")"
reset_fake_logs
out="${T}/dry.out"
run_ok "rollback dry run" "$out" "${R[@]}" --approval-record "$REC" --report-dir "${T}/dry"
has "$out" "rollback plan only replaces the image task definitions, updates the three services and the batch-task state machine's definition"
has "$out" "DRY RUN: nothing applied"
no_apply "rollback dry run"
tf_calls | grep -q -- "-var=image_tag=${TARGET} -out=" || fail "rollback plan args: $(tf_calls)"
if tf_calls | grep -q -- 'runtime_service_enabled'; then fail "the removed runtime_service_enabled variable is still passed"; fi
tf_calls | grep -qx -- 'init -input=false -no-color -lockfile=readonly' || fail "init without -lockfile=readonly: $(tf_calls)"
if aws_calls | grep -v '^ecr describe-images ' | grep -q .; then fail "dry run made a non-read call: $(aws_calls)"; fi
ok "dry run: a committed record works; plan image_tag = target (the API runs api_min_tasks by default); only a read-only ECR lookup; no apply"
ok "P12-R4-01: the real image_tag-change plan (5 task definitions replaced, 2 services and the batch-task state machine updated) passes the filter"
has "$out" "no drift: HEAD at the deployed image_tag ${DEPLOYED} plans no change"
drift_line="$(tf_calls | grep -n -- "^plan .*-var=image_tag=${DEPLOYED} -out=${T}/dry/no-drift.tfplan" | head -n 1 | cut -d: -f1)"
target_line="$(tf_calls | grep -n -- "^plan .*-var=image_tag=${TARGET} -out=${T}/dry/rollback.tfplan" | head -n 1 | cut -d: -f1)"
if [[ -z "$drift_line" || -z "$target_line" ]] || ((drift_line >= target_line)); then
  fail "no-drift plan not made before the rollback plan: $(tf_calls)"
fi
ok "P12-R5-01: HEAD is planned at the deployed image_tag first (no change), then at the target"
# P13B-R3-01: the batch image is looked up too (read-only), before any plan.
aws_calls | grep -qF -- "ecr describe-images --repository-name scholarchain-course/batch --image-ids imageTag=${TARGET} " ||
  fail "no batch image lookup: $(aws_calls)"
has "$out" "target batch image scholarchain-course/batch:${TARGET} sha256:"
has "$out" "(batch image: present)"
batch_line="$(grep -n -F 'target batch image' "$out" | head -n 1 | cut -d: -f1)"
plan_line="$(grep -n -F 'no-drift check' "$out" | head -n 1 | cut -d: -f1)"
if [[ -z "$batch_line" || -z "$plan_line" ]] || ((batch_line >= plan_line)); then fail "the batch image is not checked before the plans"; fi
ok "P13B-R3-01: present: rollback.sh looks up <batch repository>:<target> (read-only) before any plan"

reset_fake_logs
export FAKE_TOKEN="smoke-token-abcdef0123456789abcdef0123456789"
printf '%s\n' "$FAKE_TOKEN" >"${FAKE_DIR}/secret-string"
bash "${TEST_LIB_DIR}/query-contract.sh" "${REAL_ROOT}/modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala" \
  >"${FAKE_DIR}/contract.json"
out="${T}/exec-smoke.out"
run_ok "rollback execute with the smoke test" "$out" "${R[@]}" --approval-record "$REC" --report-dir "${T}/exec-smoke" --execute
has "$out" "smoke test passed"
aws_calls | grep -q '^secretsmanager get-secret-value ' || fail "the smoke test did not read the token from Secrets Manager"
ok "rollback runs the smoke test, which reads the API token from Secrets Manager (item 21)"

# P12-R2-01: AWS CLI calls under the deployment-role profile; Terraform under the caller's own.
reset_fake_logs
rm -f "${FAKE_DIR}/terraform-env.log" "${FAKE_DIR}"/idem-*
run_ok "rollback execute with --deployer-profile" "${T}/exec-profile.out" "${R[@]}" --approval-record "$REC" \
  --deployer-profile scholarchain-deployer --report-dir "${T}/exec-profile" --execute
[[ "$(aws_calls | head -n 1)" == "$STS_CALL" ]] || fail "the identity check is not the first call: $(aws_calls)"
if aws_calls | grep -v '^--profile scholarchain-deployer ' | grep -vxF "$STS_CALL" | grep -q .; then fail "a call without the profile: $(aws_calls)"; fi
if aws_calls | grep '^--profile scholarchain-deployer ' | sed 's/^--profile scholarchain-deployer //' | grep -Ev '^(ecr describe-images|ecs wait|ecs describe-services|ecs describe-task-definition|secretsmanager get-secret-value) ' | grep -q .; then
  fail "a call outside the deployment role's actions: $(aws_calls)"
fi
if grep -q 'scholarchain-deployer' "${FAKE_DIR}/terraform.log" "${FAKE_DIR}/terraform-env.log"; then fail "Terraform saw the deployment-role profile"; fi
grep -q '^apply ' "${FAKE_DIR}/terraform.log" || fail "no apply"
ok "rollback: every AWS CLI call but the identity check runs under the deployment profile and is a deployer action; terraform plan and apply do not"

# P12-R3-03: --var-file <path>.local.tfvars exactly as plan.sh. The fixture holds a budget
# address built at test time, so no address is in any committed file.
printf 'budget_alert_emails = ["%s@%s"]\n' "ops" "example.org" >infra/terraform/envs/course/budget.local.tfvars
[[ -z "$(git_repo status --porcelain --untracked-files=normal)" ]] || fail "*.local.tfvars is not gitignored in the test repository"
reset_fake_logs
run_ok "rollback dry run with --var-file" "${T}/var.out" "${R[@]}" --approval-record "$REC" \
  --var-file infra/terraform/envs/course/budget.local.tfvars --report-dir "${T}/var"
tf_calls | grep -qx -- "plan -input=false -lock=false -refresh=true -no-color -var-file=${REPO}/infra/terraform/envs/course/course.tfvars -var=image_tag=${TARGET} -out=${T}/var/rollback.tfplan -var-file=${REPO}/infra/terraform/envs/course/budget.local.tfvars" ||
  fail "rollback plan args with --var-file: $(tf_calls)"
ok "--var-file *.local.tfvars reaches the rollback plan after the committed tfvars, as in plan.sh"
run_refused "--var-file that is not *.local.tfvars" "--var-file must be a gitignored *.local.tfvars file" "${R[@]}" --approval-record "$REC" \
  --var-file infra/terraform/envs/course/course.tfvars
run_refused "--var-file missing" "--var-file not found: nowhere.local.tfvars" "${R[@]}" --approval-record "$REC" --var-file nowhere.local.tfvars
rm infra/terraform/envs/course/budget.local.tfvars

# P12-R3-01: ignored overrides and auto.tfvars are refused before any call.
reset_fake_logs
echo '# local' >infra/terraform/envs/course/debug_override.tf
run_refused "ignored *_override.tf" "gitignored Terraform files that Terraform loads automatically exist" "${R[@]}" --approval-record "$REC"
rm infra/terraform/envs/course/debug_override.tf
echo '# local' >infra/terraform/envs/course/x.auto.tfvars
run_refused "ignored *.auto.tfvars" "gitignored Terraform files that Terraform loads automatically exist" "${R[@]}" --approval-record "$REC"
rm infra/terraform/envs/course/x.auto.tfvars
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "the ignored-file refusal called terraform or aws"
ok "rollback.sh refuses an ignored override or auto.tfvars before any Terraform or AWS call"

# P12-R3-09: with --execute, Terraform must not run as the read-only or the deployment role.
for role in ScholarChainReadOnly scholarchain-course-deployer; do
  echo "arn:aws:sts::111122223333:assumed-role/${role}/someone" >"${FAKE_DIR}/caller-arn"
  reset_fake_logs
  run_refused "rollback --execute as ${role}" "Terraform would run as the ${role} role, which cannot apply" \
    "${R[@]}" --approval-record "$REC" --deployer-profile scholarchain-deployer --report-dir "${T}/id-${role}" --execute
  [[ "$(aws_calls)" == "$STS_CALL" && ! -s "${FAKE_DIR}/terraform.log" ]] || fail "calls before the identity refusal: $(aws_calls) $(tf_calls)"
done
ok "rollback --execute refuses Terraform as ScholarChainReadOnly or the deployment role before any Terraform or other AWS call"
reset_fake_logs
run_ok "rollback dry run as the read-only role" "${T}/dry-ro.out" "${R[@]}" --approval-record "$REC" --report-dir "${T}/dry-ro"
if aws_calls | grep -q '^sts '; then fail "the dry run checked the Terraform identity"; fi
ok "a rollback dry run (a plan) is still possible as the read-only role"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"

reset_fake_logs
out="${T}/exec.out"
run_ok "rollback execute" "$out" "${R[@]}" --approval-record "$REC" --skip-smoke --report-dir "${T}/exec" --execute
has "$out" "service runs ${TARGET}"
jq -e --arg t "$TARGET" --arg td "$TD" '.rolledBackTo == $t and .taskDefinition == $td' "${T}/exec/rollback.json" >/dev/null ||
  fail "rollback.json: $(cat "${T}/exec/rollback.json")"
# P10-LATE-01b: the graph service is waited for and checked after the API service.
has "$out" "service services runs ${TARGET} (${TD})"
has "$out" "service graph runs ${TARGET} (${GRAPH_TD})"
for call in "ecs wait services-stable --cluster scholarchain-course --services graph" \
  "ecs describe-services --cluster scholarchain-course --services graph --query services[0].taskDefinition --output text" \
  "ecs describe-task-definition --task-definition ${GRAPH_TD} "; do
  aws_calls | grep -qF -- "$call" || fail "rollback.sh did not call: ${call}: $(aws_calls)"
done
jq -e --arg g "$GRAPH_TD" '.graphTaskDefinition == $g' "${T}/exec/rollback.json" >/dev/null ||
  fail "rollback.json lacks graphTaskDefinition: $(cat "${T}/exec/rollback.json")"
ok "P10-LATE-01b: rollback.sh waits for the graph service, checks its live task definition and image tag, and records graphTaskDefinition"
tf_calls | grep -qx -- "apply -input=false -no-color ${T}/exec/rollback.tfplan" || fail "apply of another file: $(tf_calls)"
ok "execute: applies exactly the restricted plan file, verifies the target revision, writes rollback.json"
jq -e '.batchImage == "present" and (.batchImageDigest | startswith("sha256:"))' "${T}/exec/rollback.json" >/dev/null ||
  fail "rollback.json lacks the batch image status: $(cat "${T}/exec/rollback.json")"
ok "P13B-R3-01: rollback.json records batchImage present and its digest"
# P12-R6-04: the record names the configuration commit (HEAD) and the image tag deployed before.
jq -e --arg h "$(head_of)" --arg p "$DEPLOYED" '.headSha == $h and .previousImageTag == $p' "${T}/exec/rollback.json" >/dev/null ||
  fail "rollback.json lacks headSha or previousImageTag: $(cat "${T}/exec/rollback.json")"
[[ "$(head_of)" != "$DEPLOYED" || "$DEPLOYED" != "$TARGET" ]] || fail "setup: HEAD, deployed and target tags must not all coincide"
ok "P12-R6-04: rollback.json records headSha $(head_of | cut -c1-12) (configuration applied) and previousImageTag ${DEPLOYED:0:12} (deployed before)"

# ---------------------------------------------------------------- refusals
reset_fake_logs
run_refused "no --env" "--env is required" bash scripts/rollback.sh --to-sha "$TARGET" --approval-record "$REC"
run_refused "unknown env" "unknown environment 'prod'" bash scripts/rollback.sh --env prod --to-sha "$TARGET" --approval-record "$REC"
run_refused "bad --to-sha" "--to-sha must be a 40-character lowercase Git SHA" bash scripts/rollback.sh --env course --to-sha abc --approval-record "$REC"
run_refused "the removed --token-file option" "unknown argument: --token-file" "${R[@]}" --approval-record "$REC" --token-file /tmp/x
run_refused "record for another target" "record target-sha differs from --to-sha" bash scripts/rollback.sh --env course \
  --to-sha 0123456789abcdef0123456789abcdef01234567 --approval-record "$REC"
run_refused "wrong approval kind" "record lacks 'approval: rollback'" "${R[@]}" --approval-record "$(record "$TARGET" 1 2 deploy)"
run_refused "estimate above the ceiling" "estimated-cost-usd exceeds max-cost-usd" "${R[@]}" --approval-record "$(record "$TARGET" 3 2)"
touch scripts/stray
run_refused "dirty tree" "source tree is dirty" "${R[@]}" --approval-record "$REC"
rm scripts/stray
: >"${FAKE_DIR}/ecr-tags"
run_refused "target image not in ECR" "not found in ECR" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r1"
printf '%s\n' "$TARGET" >"${FAKE_DIR}/ecr-tags"

# P13B-R3-01: <services repository>:<target> exists, <batch repository>:<target> does not (a
# commit before P13B-B7, or an expired batch tag).
printf '%s\n' "scholarchain-course/services:${TARGET}" >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
run_refused "batch image not in ECR" "batch image scholarchain-course/batch:${TARGET} not found in ECR" \
  "${R[@]}" --approval-record "$REC" --report-dir "${T}/b1" --execute
has "${T}/refused.out" "the human may accept it with 'allow-missing-batch-image: yes' in the approval record"
if tf_calls | grep -Eq '^(plan|apply) '; then fail "planned or applied without the batch image: $(tf_calls)"; fi
ok "P13B-R3-01: missing, refused: no plan and no apply without the batch image when the record does not allow it"
run_refused "batch image missing, record says no" "batch image scholarchain-course/batch:${TARGET} not found in ECR" \
  "${R[@]}" --approval-record "$(record_with "$TARGET" "allow-missing-batch-image: no")" --report-dir "${T}/b2"
ALLOW_REC="$(record_with "$TARGET" "allow-missing-batch-image: yes")"
reset_fake_logs
run_ok "batch image missing, allowed (dry run)" "${T}/b3.out" "${R[@]}" --approval-record "$ALLOW_REC" --report-dir "${T}/b3"
has "${T}/b3.out" "approval record ${REPO}/${ALLOW_REC} (allow-missing-batch-image: yes)"
has "${T}/b3.out" "going ahead because the record says allow-missing-batch-image: yes"
has "${T}/b3.out" "(batch image: missing-allowed)"
no_apply "batch image missing, allowed (dry run)"
reset_fake_logs
run_ok "batch image missing, allowed (execute)" "${T}/b4.out" "${R[@]}" --approval-record "$ALLOW_REC" --skip-smoke --report-dir "${T}/b4" --execute
tf_calls | grep -qx -- "apply -input=false -no-color ${T}/b4/rollback.tfplan" || fail "allowed rollback did not apply its plan: $(tf_calls)"
jq -e '.batchImage == "missing-allowed" and .batchImageDigest == null' "${T}/b4/rollback.json" >/dev/null ||
  fail "rollback.json does not record the allowed missing batch image: $(cat "${T}/b4/rollback.json")"
ok "P13B-R3-01: missing, allowed: 'allow-missing-batch-image: yes' lets the rollback go ahead, with a note and batchImage missing-allowed in rollback.json"
# The key does not relax the services image check.
: >"${FAKE_DIR}/ecr-tags"
run_refused "services image missing, missing batch image allowed" "image scholarchain-course/services:${TARGET} not found in ECR" \
  "${R[@]}" --approval-record "$ALLOW_REC" --report-dir "${T}/b5"
# Only ImageNotFoundException counts as missing: a denied lookup is refused even when allowed, and
# the CLI's error text (which can name the caller) is not printed.
printf '%s\n' "$TARGET" >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
run_refused "batch image lookup denied, missing allowed" "cannot look up batch image scholarchain-course/batch:${TARGET} (AccessDeniedException;" \
  env FAKE_ECR_DENY_REPO=scholarchain-course/batch "${R[@]}" --approval-record "$ALLOW_REC" --report-dir "${T}/b6" --execute
hasnt "${T}/refused.out" "when calling the DescribeImages operation"
no_apply "batch image lookup denied"
# The key: yes or no, at most once; checked with the record, before any Terraform or AWS call.
reset_fake_logs
run_refused "allow-missing-batch-image: maybe" "approval record 'allow-missing-batch-image:' must be yes or no (got 'maybe')" \
  "${R[@]}" --approval-record "$(record_with "$TARGET" "allow-missing-batch-image: maybe")" --report-dir "${T}/b7"
run_refused "allow-missing-batch-image twice" "approval record must contain at most one 'allow-missing-batch-image:' line (found 2)" \
  "${R[@]}" --approval-record "$(record_with "$TARGET" "allow-missing-batch-image: yes" "allow-missing-batch-image: yes")" --report-dir "${T}/b8"
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a bad allow-missing-batch-image key reached terraform or aws: $(tf_calls) $(aws_calls)"
ok "P13B-R3-01: a bad allow-missing-batch-image value or a repeated key is refused before any Terraform or AWS call"
# Each case: the real image_tag-change plan plus or with one change. The refusal names the entry.
MSG="the rollback plan changes more than an image_tag change may"
plan_with() { jq --argjson extra "$1" '. + $extra' "$ROLLBACK_PLAN" >"${FAKE_DIR}/plan-changes.json"; }
plan_edit() { jq "$1" "$ROLLBACK_PLAN" >"${FAKE_DIR}/plan-changes.json"; }
plan_with '[{"address":"module.runtime.aws_lb.this","type":"aws_lb","change":{"actions":["update"],"before":{},"after":{}}}]'
run_refused "rollback plan touching the ALB" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2"
has "${T}/refused.out" "update	module.runtime.aws_lb.this"
# The pre-R4-01 shape: the batch-task role policy updated with the new revisions.
plan_with '[{"address":"module.batch_runner.aws_iam_role_policy.sfn","type":"aws_iam_role_policy","change":{"actions":["update"],"before":{"policy":"before"},"after":{},"after_unknown":{"policy":true}}}]'
run_refused "rollback plan updating the batch-task IAM policy" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2b"
has "${T}/refused.out" "update	module.batch_runner.aws_iam_role_policy.sfn"
plan_edit 'map(if .address == "module.batch_runner.aws_sfn_state_machine.batch" then .change.before.role_arn = "before" | .change.after.role_arn = "after" else . end)'
run_refused "state machine update that also changes its role" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2c"
has "${T}/refused.out" "update	module.batch_runner.aws_sfn_state_machine.batch"
# P12-R5-05: the second clause of only_definition_changes (a key that appears only in "after";
# every key of "after" in the fixture is also in "before", so the first clause cannot catch it).
jq -e '.[] | select(.address == "module.batch_runner.aws_sfn_state_machine.batch") | .change.before | has("added_in_head") | not' "$ROLLBACK_PLAN" >/dev/null ||
  fail "the fixture already has the probe key"
plan_edit 'map(if .address == "module.batch_runner.aws_sfn_state_machine.batch" then .change.after.added_in_head = "after" else . end)'
run_refused "state machine update that adds an attribute" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2f"
has "${T}/refused.out" "update	module.batch_runner.aws_sfn_state_machine.batch"
plan_edit 'map(if .address == "module.batch_runner.aws_sfn_state_machine.batch" then .change.actions = ["delete","create"] else . end)'
run_refused "state machine replaced" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2d"
plan_with '[{"address":"module.other.aws_ecs_task_definition.services","type":"aws_ecs_task_definition","change":{"actions":["delete","create"],"before":{},"after":{}}}]'
run_refused "a task definition at another address" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r2e"
plan_edit 'map(if .address == "module.runtime.aws_ecs_service.services" then .change.actions = ["delete","create"] else . end)'
run_refused "rollback plan replacing the service" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r3"
plan_edit 'map(if .address == "module.runtime.aws_ecs_task_definition.services" then .change.actions = ["delete"] else . end)'
run_refused "a task definition deleted, not replaced" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r3b"
no_apply "rollback refusals"
ok "no refusal reached terraform apply"

cp "$ROLLBACK_PLAN" "${FAKE_DIR}/plan-changes.json"

# P12-R5-01: drift between HEAD and what is deployed is refused before the rollback plan. The
# drift is a committed but unapplied change of the batch-task state machine and of the API
# service, at addresses the rollback filter would otherwise allow.
echo '[{"address":"module.batch_runner.aws_sfn_state_machine.batch","type":"aws_sfn_state_machine","change":{"actions":["update"],"before":{"definition":"before"},"after":{"definition":"after"},"after_unknown":{}}},
  {"address":"module.runtime.aws_ecs_service.services","type":"aws_ecs_service","change":{"actions":["update"],"before":{"network_configuration":"before"},"after":{"network_configuration":"after"},"after_unknown":{}}}]' \
  >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
reset_fake_logs
run_refused "HEAD differs from what is deployed" "HEAD's configuration differs from what is deployed (the plan at the deployed image_tag ${DEPLOYED}" \
  "${R[@]}" --approval-record "$REC" --report-dir "${T}/drift" --execute
has "${T}/refused.out" "update	module.batch_runner.aws_sfn_state_machine.batch"
has "${T}/refused.out" "update	module.runtime.aws_ecs_service.services"
if tf_calls | grep -q -- "-var=image_tag=${TARGET} "; then fail "the rollback plan was made despite the drift: $(tf_calls)"; fi
no_apply "drift"
ok "P12-R5-01: a drift (even at allowed addresses) is refused before the rollback plan and any apply"
echo '[{"address":"module.runtime.aws_lb.this","type":"aws_lb","change":{"actions":["update"],"before":{},"after":{}}}]' >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
run_refused "drift at another address" "HEAD's configuration differs from what is deployed" "${R[@]}" --approval-record "$REC" --report-dir "${T}/drift2"
# P12-R6-05: an entry that imports a resource is drift even when its action is no-op (an
# unapplied import block at HEAD would be executed by the rollback apply).
echo '[{"address":"module.foundation.aws_iam_role.readonly","type":"aws_iam_role","change":{"actions":["no-op"],"before":{},"after":{},"importing":{"id":"ScholarChainReadOnly"}}}]' \
  >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
reset_fake_logs
run_refused "no-drift plan with an import-only entry" "HEAD's configuration differs from what is deployed" \
  "${R[@]}" --approval-record "$REC" --report-dir "${T}/drift-import" --execute
has "${T}/refused.out" "no-op+import	module.foundation.aws_iam_role.readonly"
if tf_calls | grep -q -- "-var=image_tag=${TARGET} "; then fail "the rollback plan was made despite the import: $(tf_calls)"; fi
no_apply "import-only drift"
ok "P12-R6-05: an import-only (no-op) entry in the no-drift plan is refused as drift, before the rollback plan"
echo '[]' >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
# ... and in the rollback plan, at an allowed address (with an allowed action) and as a no-op elsewhere.
plan_edit 'map(if .address == "module.runtime.aws_ecs_service.services" then .change.importing = {"id": "x"} else . end)'
run_refused "rollback plan importing at an allowed address" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r-import1"
has "${T}/refused.out" "update+import	module.runtime.aws_ecs_service.services"
plan_with '[{"address":"module.network.aws_vpc.this","type":"aws_vpc","change":{"actions":["no-op"],"before":{},"after":{},"importing":{"id":"vpc-1"}}}]'
run_refused "rollback plan with an import-only entry" "$MSG" "${R[@]}" --approval-record "$REC" --report-dir "${T}/r-import2"
has "${T}/refused.out" "no-op+import	module.network.aws_vpc.this"
no_apply "import in the rollback plan"
cp "$ROLLBACK_PLAN" "${FAKE_DIR}/plan-changes.json"
ok "P12-R6-05: the rollback filter refuses any importing entry, at an allowed address or as a no-op"

# P12-R6-03: a workspace other than default is refused after init, before any plan.
echo "empty" >"${FAKE_DIR}/workspace"
reset_fake_logs
run_refused "rollback in a non-default workspace" "the selected Terraform workspace is 'empty', not 'default'" \
  "${R[@]}" --approval-record "$REC" --report-dir "${T}/ws" --execute
if tf_calls | grep -Eq '^(plan|output|apply) '; then fail "rollback planned, read outputs or applied in a non-default workspace: $(tf_calls)"; fi
if aws_calls | grep -v '^sts ' | grep -q .; then fail "an AWS call besides the identity check in a non-default workspace: $(aws_calls)"; fi
rm "${FAKE_DIR}/workspace"
ok "P12-R6-03: rollback.sh refuses a non-default workspace before any output read, plan or apply"

echo '[]' >"${FAKE_DIR}/plan-changes-${DEPLOYED}.json"
jq '.image_tag = "not-a-sha"' "${FAKE_DIR}/outputs.json" >"${T}/o.json" && cp "${T}/o.json" "${FAKE_DIR}/outputs.json"
run_refused "deployed image_tag output not a SHA" "the deployed image_tag output is not a Git SHA" "${R[@]}" --approval-record "$REC" --report-dir "${T}/drift3"
write_outputs "$DEPLOYED"

# P12-R4-05: Terraform environment inputs are refused before any call.
reset_fake_logs
run_refused "TF_VAR_ set" "Terraform environment inputs are set" env TF_VAR_max_workers=3 "${R[@]}" --approval-record "$REC"
has "${T}/refused.out" "  TF_VAR_max_workers"
run_refused "TF_CLI_ARGS_plan set" "Terraform environment inputs are set" env TF_CLI_ARGS_plan=-target=x "${R[@]}" --approval-record "$REC"
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "the environment refusal called terraform or aws"
ok "rollback.sh refuses TF_VAR_* and TF_CLI_ARGS* before any Terraform or AWS call"

printf '%s:%s\n' "$(jq -r .ecr_repository_urls.services "${FAKE_DIR}/outputs.json")" "$(head_of)" >"${FAKE_DIR}/live-image"
run_refused "service still on another image after apply" "is not tagged ${TARGET}" "${R[@]}" --approval-record "$REC" --skip-smoke --report-dir "${T}/r4" --execute
printf '%s:%s\n' "$(jq -r .ecr_repository_urls.services "${FAKE_DIR}/outputs.json")" "$TARGET" >"${FAKE_DIR}/live-image"

# P10-LATE-01b: the graph service, refused like the API service; and the graph addresses are part
# of the rollback filter (a plan that also changes something else at a graph address is refused).
printf '%s\n' "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-graph:3" >"${FAKE_DIR}/live-task-definition-graph"
run_refused "graph service still on the old task definition" \
  "service graph runs arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-graph:3, expected ${GRAPH_TD}" \
  "${R[@]}" --approval-record "$REC" --skip-smoke --report-dir "${T}/r5" --execute
printf '%s\n' "$GRAPH_TD" >"${FAKE_DIR}/live-task-definition-graph"
export FAKE_ECS_WAIT_FAIL_SERVICE=graph
run_refused "graph service does not become stable" "service graph did not become stable" \
  "${R[@]}" --approval-record "$REC" --skip-smoke --report-dir "${T}/r6" --execute
unset FAKE_ECS_WAIT_FAIL_SERVICE
jq 'map(if .address == "module.runtime.aws_ecs_service.graph" then .change.actions = ["delete","create"] else . end)' "$ROLLBACK_PLAN" >"${FAKE_DIR}/plan-changes.json"
run_refused "graph service replaced in the rollback plan" "the rollback plan changes more than an image_tag change may" \
  "${R[@]}" --approval-record "$REC" --report-dir "${T}/r7"
has "${T}/refused.out" "delete,create	module.runtime.aws_ecs_service.graph"
cp "$ROLLBACK_PLAN" "${FAKE_DIR}/plan-changes.json"
ok "P10-LATE-01b: rollback.sh refuses a graph service on the old task definition, one that does not become stable, and a plan that replaces the graph service"

echo "PASS: ${PASS} checks (scripts/rollback.sh; offline, fakes only)"
