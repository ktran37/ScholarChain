#!/usr/bin/env bash
# Offline tests of scripts/plan.sh (P12-R1-03): refusals before any Terraform call, the read-only
# caller check, the exact plan arguments (non-destructive, -lock=false, committed tfvars, HEAD
# image tag), init -lockfile=readonly (P12-R1-13), the plan file and its sha256 and git-sha lines
# (what an approval record quotes, P12-R1-01), and the destructive, protected-role, scale-down
# (P12-R1-04) and dirty-tree notes.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
HEAD_SHA="$(head_of)"
P=(bash scripts/plan.sh --env course --out-dir "${T}/plans")

# ---------------------------------------------------------------- positive: infrastructure plan
reset_fake_logs
out="${T}/plan.out"
run_ok "plan" "$out" "${P[@]}"
plan_file="$(sed -n 's/^plan file  : //p' "$out")"
[[ -f "$plan_file" && "$plan_file" == "${T}/plans/course-${HEAD_SHA:0:12}-infra-"*.tfplan ]] || fail "plan file: ${plan_file}"
has "$out" "plan sha256: $(shasum -a 256 "$plan_file" | cut -c1-64)"
has "$out" "git-sha    : ${HEAD_SHA} (the source commit an approval record names; tree clean)"
has "$out" "plan written; nothing was applied"
ok "plan.sh writes the plan file and prints its sha256 and the git-sha a record quotes"
tf_calls | grep -qx -- "plan -input=false -lock=false -refresh=true -no-color -var-file=${REPO}/infra/terraform/envs/course/course.tfvars -var=image_tag=${HEAD_SHA} -out=${plan_file}" ||
  fail "plan arguments: $(tf_calls)"
ok "plan arguments: committed tfvars, image_tag = HEAD, -lock=false, no -destroy, saved to a file"
tf_calls | grep -qx -- 'init -input=false -no-color -lockfile=readonly' || fail "init args: $(tf_calls)"
tf_calls | grep -qx -- 'fmt -check -recursive -no-color' || fail "no fmt -check"
tf_calls | grep -qx -- 'validate -no-color' || fail "no validate"
no_apply "plan"
ok "fmt -check, init -lockfile=readonly and validate run; nothing is applied"
[[ "$(aws_calls)" == "sts get-caller-identity --query Arn --output text" ]] || fail "AWS calls: $(aws_calls)"
ok "the only AWS call is the read-only sts get-caller-identity"

# README Phase 13 work order item 3: the plan record (plan file, checksum, commit, target account
# and Region, add/change/destroy, IAM and stateful-resource summary); never the full account ID.
record="${plan_file%.tfplan}.plan-record.json"
has "$out" "plan record: ${record}"
has "$out" "target     : account ********3333 (masked), Region us-east-1"
jq -e --arg sha "$(shasum -a 256 "$plan_file" | cut -c1-64)" --arg head "$HEAD_SHA" --arg f "$(basename "$plan_file")" '
  .schema == "plan-record-v1" and .environment == "course" and .kind == "infra" and .planFile == $f and .planSha256 == $sha
  and .gitSha == $head and .headSha == $head and .tree == "clean" and .targetAccount == "********3333" and .region == "us-east-1"
  and .callerRole == "ScholarChainReadOnly" and .counts == {create: 0, update: 0, replace: 0, delete: 0, import: 0}
  and .iamChanges == [] and .statefulChanges == [] and .applied == false and (.createdAt | test("Z$"))' "$record" >/dev/null ||
  fail "plan record: $(cat "$record")"
hasnt "$out" "111122223333"
hasnt "$record" "111122223333"
ok "item 3: plan.sh writes a plan record with the plan file, its sha256, the commit, the masked account and the Region; no full account ID in the output or the record"
echo '[{"address":"module.identity.aws_iam_role_policy.deployer","type":"aws_iam_role_policy","change":{"actions":["update"],"before":{},"after":{}}},
  {"address":"module.data.aws_dynamodb_table.this[\"bridges\"]","type":"aws_dynamodb_table","change":{"actions":["delete","create"],"before":{},"after":{}}},
  {"address":"module.storage.aws_s3_bucket.this[\"raw\"]","type":"aws_s3_bucket","change":{"actions":["create"],"before":null,"after":{}}},
  {"address":"module.runtime.aws_ecs_service.services","type":"aws_ecs_service","change":{"actions":["update"],"before":{},"after":{}}},
  {"address":"module.storage.aws_s3_bucket_policy.this","type":"aws_s3_bucket_policy","change":{"actions":["no-op"],"before":{},"after":{}}}]' \
  >"${FAKE_DIR}/plan-changes.json"
run_ok "plan with IAM and stateful changes" "$out" "${P[@]}"
rm "${FAKE_DIR}/plan-changes.json"
has "$out" "IAM changes: 1"
has "$out" "stateful-resource changes: 2"
has "$out" "update	module.identity.aws_iam_role_policy.deployer"
has "$out" "delete,create	module.data.aws_dynamodb_table.this[\"bridges\"]"
record="$(sed -n 's/^plan record: //p' "$out")"
jq -e '.counts == {create: 1, update: 2, replace: 1, delete: 0, import: 0} and .destructive == 1
  and .iamChanges == [{address: "module.identity.aws_iam_role_policy.deployer", type: "aws_iam_role_policy", actions: ["update"]}]
  and ([.statefulChanges[].address] == ["module.data.aws_dynamodb_table.this[\"bridges\"]", "module.storage.aws_s3_bucket.this[\"raw\"]"])' \
  "$record" >/dev/null || fail "plan record with changes: $(cat "$record")"
ok "item 3: IAM and stateful-resource changes are printed and recorded with addresses and actions; counts exclude no-op entries"

reset_fake_logs
run_ok "plan --bootstrap" "$out" "${P[@]}" --bootstrap
tf_calls | grep -q -- '-out=.*-bootstrap-.*\.tfplan -target=module.runtime.aws_ecr_repository.this -target=module.runtime.aws_ecr_lifecycle_policy.this$' ||
  fail "--bootstrap targets: $(tf_calls)"
has "$out" "plan written; nothing was applied"
ok "--bootstrap plans only the ECR repositories and their lifecycle policies (item 29 deploy order)"
if tf_calls | grep -q -- 'runtime_service_enabled'; then fail "the removed runtime_service_enabled variable is still passed"; fi
ok "no plan passes the removed 0-task switch (runtime_service_enabled)"

# ---------------------------------------------------------------- P16-WO-01c: --anthropic-secret
# One -target, the Anthropic key entry; the plan must create (or update in place) exactly that
# resource, import nothing and keep recovery_window_in_days = 0. The fake terraform ignores
# -target, so each case writes the plan the real Terraform would make (or a wrong one).
ANTH_ADDR='module.identity.aws_secretsmanager_secret.this["anthropic"]'
anth_changes() { # anth_changes <actions JSON> <recovery window> [importing JSON]: one change of the entry
  jq -n --arg a "$ANTH_ADDR" --argjson act "$1" --argjson w "$2" --argjson imp "${3:-null}" \
    '[{address: $a, type: "aws_secretsmanager_secret", change: ({actions: $act, before: null,
       after: {name: "scholarchain-course/anthropic", recovery_window_in_days: $w}}
       + (if $imp == null then {} else {importing: $imp} end))}]'
}
anth_changes '["create"]' 0 >"${FAKE_DIR}/plan-changes.json"
reset_fake_logs
run_ok "plan --anthropic-secret" "$out" "${P[@]}" --anthropic-secret
anth_file="$(sed -n 's/^plan file  : //p' "$out")"
[[ -f "$anth_file" && "$anth_file" == "${T}/plans/course-${HEAD_SHA:0:12}-anthropic-secret-"*.tfplan ]] || fail "anthropic-secret plan file: ${anth_file}"
tf_calls | grep -qxF -- "plan -input=false -lock=false -refresh=true -no-color -var-file=${REPO}/infra/terraform/envs/course/course.tfvars -var=image_tag=${HEAD_SHA} -out=${anth_file} -target=${ANTH_ADDR}" ||
  fail "--anthropic-secret plan arguments: $(tf_calls)"
if tf_calls | grep -F -- '-target=module.runtime' >/dev/null; then fail "--anthropic-secret also targets the ECR repositories"; fi
has "$out" "anthropic-secret plan: create ${ANTH_ADDR} only (recovery window 0 days, AWS-managed key aws/secretsmanager)"
has "$out" "the teardown is scripts/cleanup.sh --env course --anthropic-secret"
jq -e --arg a "$ANTH_ADDR" '.kind == "anthropic-secret" and .counts == {create: 1, update: 0, replace: 0, delete: 0, import: 0}
  and .destructive == 0 and .iamChanges == [] and .statefulChanges == [{address: $a, type: "aws_secretsmanager_secret", actions: ["create"]}]
  and .applied == false' "${anth_file%.tfplan}.plan-record.json" >/dev/null || fail "anthropic-secret plan record: $(cat "${anth_file%.tfplan}.plan-record.json")"
[[ "$(aws_calls)" == "sts get-caller-identity --query Arn --output text" ]] || fail "AWS calls: $(aws_calls)"
no_apply "plan --anthropic-secret"
ok "P16-WO-01c: --anthropic-secret plans with exactly -target=${ANTH_ADDR}, checks the plan, records kind anthropic-secret (1 create, stateful); only sts is called, nothing is applied"
# Wrong plans are refused after the plan is shown (the plan file stays for reading; no record says it is good).
jq -s 'add' <(anth_changes '["create"]' 0) <(echo '[{"address":"module.foundation.aws_iam_role.readonly","type":"aws_iam_role",
  "change":{"actions":["no-op"],"before":{},"after":{},"importing":{"id":"ScholarChainReadOnly"}}}]') >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan that also imports the read-only role" \
  "the anthropic-secret plan changes or imports resources other than ${ANTH_ADDR} (above); refusing" "${P[@]}" --anthropic-secret
has "${T}/refused.out" "  no-op	module.foundation.aws_iam_role.readonly"
jq -s 'add' <(anth_changes '["create"]' 0) <(echo '[{"address":"module.runtime.aws_ecr_repository.this[\"services\"]","type":"aws_ecr_repository",
  "change":{"actions":["create"],"before":null,"after":{}}}]') >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan with another resource" "changes or imports resources other than ${ANTH_ADDR}" "${P[@]}" --anthropic-secret
anth_changes '["create"]' 7 >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan with a 7-day recovery window" "would have recovery_window_in_days = 7, not 0" "${P[@]}" --anthropic-secret
anth_changes '["delete","create"]' 0 >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan that replaces the entry" "would delete,create ${ANTH_ADDR}; only create or an in-place update is allowed" "${P[@]}" --anthropic-secret
anth_changes '["no-op"]' 0 '{"id":"scholarchain-course/anthropic"}' >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan that imports the entry" "the anthropic-secret plan imports ${ANTH_ADDR}; refusing" "${P[@]}" --anthropic-secret
echo '[]' >"${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret plan that changes nothing" "the anthropic-secret plan has 0 change(s), expected exactly 1" "${P[@]}" --anthropic-secret
rm "${FAKE_DIR}/plan-changes.json"
run_refused "--anthropic-secret with --bootstrap" "--anthropic-secret and --bootstrap cannot be combined" "${P[@]}" --anthropic-secret --bootstrap
run_refused "--anthropic-secret with --destroy" "--anthropic-secret and --destroy cannot be combined (the teardown is scripts/cleanup.sh --anthropic-secret)" \
  "${P[@]}" --anthropic-secret --destroy
ok "P16-WO-01c: an anthropic-secret plan with an import, another resource, a recovery window other than 0, a replace, an import of the entry or no change is refused; so are --bootstrap and --destroy with it"
# Review finding 5: an in-place update of the entry, when the state holds only it, is accepted.
prior_state() { # prior_state <managed addresses JSON array>: the fake plan's .prior_state
  jq -n --argjson p "$1" '{values: {root_module: {child_modules: [{address: "module.identity",
    resources: [$p[] | {address: ., mode: "managed"}]}]}}}' >"${FAKE_DIR}/prior-state.json"
}
prior_state "[\"${ANTH_ADDR//\"/\\\"}\"]"
anth_changes '["update"]' 0 >"${FAKE_DIR}/plan-changes.json"
reset_fake_logs
run_ok "plan --anthropic-secret, in-place update" "$out" "${P[@]}" --anthropic-secret
has "$out" "anthropic-secret plan: update ${ANTH_ADDR} only (recovery window 0 days, AWS-managed key aws/secretsmanager)"
jq -e '.kind == "anthropic-secret" and .counts.update == 1 and .counts.create == 0' "$(sed -n 's/^plan record: //p' "$out")" >/dev/null ||
  fail "update plan record"
ok "P16-WO-01c review finding 5: an in-place update of the Anthropic entry (state holds only it) is a valid anthropic-secret plan"
# Review finding 1: on a state that holds anything else, --anthropic-secret is refused.
prior_state "[\"${ANTH_ADDR//\"/\\\"}\", \"module.runtime.aws_ecs_service.services\"]"
run_refused "plan --anthropic-secret on a deployed state" \
  "the state already holds resources other than ${ANTH_ADDR} (first 20 above); --anthropic-secret is only for an otherwise empty state" "${P[@]}" --anthropic-secret
has "${T}/refused.out" "  module.runtime.aws_ecs_service.services"
rm "${FAKE_DIR}/prior-state.json" "${FAKE_DIR}/plan-changes.json"
ok "P16-WO-01c review finding 1: plan.sh --anthropic-secret refuses a prior state with any other managed resource"

# ---------------------------------------------------------------- notes on dangerous plans
echo '[{"address":"x.sg","type":"aws_security_group","change":{"actions":["delete","create"],"before":{},"after":{}}},
  {"address":"module.foundation.aws_iam_role.readonly","type":"aws_iam_role","change":{"actions":["delete"],"before":{"name":"ScholarChainReadOnly"}}},
  {"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
   "change":{"actions":["update"],"before":{"min_capacity":1,"max_capacity":3},"after":{"min_capacity":0,"max_capacity":0}}}]' \
  >"${FAKE_DIR}/plan-changes.json"
run_ok "plan with dangerous changes" "$out" "${P[@]}"
has "$out" "this plan deletes or replaces 2 resource(s) (task-definition replacements not counted); deploy.sh requires 'allow-destructive: yes'"
has "$out" "deletes or replaces the hand-made ScholarChainReadOnly role; deploy.sh refuses it under any record"
has "$out" "lowers the running service"
ok "plan.sh flags destructive, protected-role and scale-down changes"
# P12-R5-06: a new image tag replaces the task definitions; that is not flagged as destructive.
cp "${TEST_LIB_DIR}/fixtures/rollback-image-tag-plan.json" "${FAKE_DIR}/plan-changes.json"
run_ok "plan of a new image tag" "$out" "${P[@]}"
has "$out" "task-definition replacements: 6"
has "$out" "destructive entries: 0"
hasnt "$out" "deploy.sh requires 'allow-destructive: yes'"
ok "P12-R5-06: a plan of a new image tag (6 task-definition replacements, with graph since P10-LATE-01b) is not flagged destructive"
rm "${FAKE_DIR}/plan-changes.json"

# P12-R2-03: a dirty tree is refused before any call, unless --review-only.
echo "# local edit" >>"${REPO}/infra/terraform/envs/course/course.tfvars"
reset_fake_logs
run_refused "plan from a dirty tree" "source tree is dirty (above): commit first, or pass --review-only" "${P[@]}"
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a dirty-tree refusal called terraform or aws"
ok "a dirty-tree plan is refused before any Terraform or AWS call"
run_ok "review-only plan from a dirty tree" "$out" "${P[@]}" --review-only
has "$out" "REVIEW-ONLY plan (tree dirty; plan_review_only = true): it can be read, and deploy.sh refuses it"
tf_calls | grep -q -- '-var=plan_review_only=true' || fail "review-only flag not passed: $(tf_calls)"
review_file="$(sed -n 's/^plan file  : //p' "$out")"
[[ "$review_file" == *-infra-review-*.tfplan ]] || fail "review-only plan file name: ${review_file}"
[[ "$(jq -r .variables.plan_review_only.value "$review_file")" == true ]] || fail "the review-only plan does not record plan_review_only = true"
ok "--review-only plans a dirty tree with plan_review_only = true in the plan's variables and a -review- file name"
git_repo checkout -q -- infra/terraform/envs/course/course.tfvars
reset_fake_logs
run_ok "plan from a clean tree" "$out" "${P[@]}"
if tf_calls | grep -q 'plan_review_only'; then fail "a normal plan carries plan_review_only"; fi
ok "a plan from a clean tree is a normal (deployable) plan"

# P12-R3-01: gitignored files Terraform loads by itself are refused like a dirty tree, before any
# call; git status shows the tree clean, so only the ignored-file check catches them.
for ignored in infra/terraform/modules/runtime/debug_override.tf infra/terraform/envs/course/override.tf.json \
  infra/terraform/envs/course/x.auto.tfvars; do
  mkdir -p "$(dirname "${REPO}/${ignored}")"
  echo '# local' >"${REPO}/${ignored}"
  [[ -z "$(git_repo status --porcelain --untracked-files=normal)" ]] || fail "${ignored} is not gitignored in the test repository"
  reset_fake_logs
  run_refused "plan with ${ignored}" "gitignored Terraform files that Terraform loads automatically exist" "${P[@]}"
  has "${T}/refused.out" "  ${ignored}"
  [[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "the ignored-file refusal called terraform or aws"
  rm "${REPO}/${ignored}"
done
ok "an ignored *_override.tf, override.tf.json or *.auto.tfvars is refused before any Terraform or AWS call"
echo '# local' >"${REPO}/infra/terraform/envs/course/x.auto.tfvars"
run_ok "review-only plan with an ignored auto.tfvars" "$out" "${P[@]}" --review-only
has "$out" "REVIEW-ONLY plan (tree clean, gitignored override or auto.tfvars present; plan_review_only = true)"
rm "${REPO}/infra/terraform/envs/course/x.auto.tfvars"
ok "--review-only still plans with such a file present, and says so"
# The other way: a gitignored *.local.tfvars is not auto-loaded and does not block a plan; it is
# passed only when named with --var-file. The fixture is built at test time (no address in a file).
printf 'budget_alert_emails = ["%s@%s"]\n' "ops" "example.org" >"${REPO}/infra/terraform/envs/course/budget.local.tfvars"
[[ -z "$(git_repo status --porcelain --untracked-files=normal)" ]] || fail "*.local.tfvars is not gitignored in the test repository"
reset_fake_logs
run_ok "plan with a local tfvars file present and passed" "$out" "${P[@]}" --var-file infra/terraform/envs/course/budget.local.tfvars
has "$out" "no gitignored override or auto-loaded variable file under infra/terraform"
tf_calls | grep -q -- "-out=.* -var-file=${REPO}/infra/terraform/envs/course/budget.local.tfvars$" || fail "local var file not passed: $(tf_calls)"
rm "${REPO}/infra/terraform/envs/course/budget.local.tfvars"
ok "a gitignored *.local.tfvars passes the check and reaches the plan only through --var-file"

# ---------------------------------------------------------------- P12-R6-03: selected workspace
# `terraform workspace select` stores the choice in .terraform/environment (gitignored); after
# init, plan.sh requires the workspace "default", in every mode, before validate or any plan.
reset_fake_logs
run_ok "plan in the default workspace" "$out" "${P[@]}"
init_l="$(line_in "${FAKE_DIR}/terraform.log" "init -input=false")"
ws_l="$(line_in "${FAKE_DIR}/terraform.log" "workspace show")"
plan_l="$(line_in "${FAKE_DIR}/terraform.log" "plan -input=false")"
if ! { [[ -n "$init_l" && -n "$ws_l" && -n "$plan_l" ]] && ((init_l < ws_l && ws_l < plan_l)); }; then
  fail "workspace check not between init and plan: $(tf_calls)"
fi
has "$out" "Terraform workspace default"
ok "P12-R6-03: plan.sh checks the workspace after init and before the plan"
echo "empty" >"${FAKE_DIR}/workspace"
for mode in normal --review-only; do
  reset_fake_logs
  args=("${P[@]}")
  [[ "$mode" == normal ]] || args+=("$mode")
  run_refused "plan in a non-default workspace (${mode})" "the selected Terraform workspace is 'empty', not 'default'" "${args[@]}"
  if tf_calls | grep -Eq '^(plan|validate) '; then fail "validate or plan ran in a non-default workspace: $(tf_calls)"; fi
done
rm "${FAKE_DIR}/workspace"
export FAKE_TF_WORKSPACE_RC=1
run_refused "terraform workspace show fails" "terraform workspace show failed" "${P[@]}"
unset FAKE_TF_WORKSPACE_RC
if tf_calls | grep -q '^plan '; then fail "planned although the workspace could not be shown"; fi
ok "P12-R6-03: a non-default workspace (normal and --review-only), or a failing workspace show, is refused before validate and plan"

# ---------------------------------------------------------------- refusals
reset_fake_logs
run_refused "no --env" "--env is required" bash scripts/plan.sh
run_refused "unknown environment" "unknown environment 'staging'" bash scripts/plan.sh --env staging
run_refused "bad --image-tag" "--image-tag must be a 40-character lowercase Git SHA" "${P[@]}" --image-tag main
run_refused "--var-file that is not *.local.tfvars" "--var-file must be a gitignored *.local.tfvars file" "${P[@]}" --var-file infra/terraform/envs/course/course.tfvars
run_refused "--bootstrap with --destroy" "--bootstrap and --destroy cannot be combined" "${P[@]}" --bootstrap --destroy
run_refused "the removed --enable-service option" "unknown argument: --enable-service" "${P[@]}" --enable-service
run_refused "unknown argument" "unknown argument: --auto-approve" "${P[@]}" --auto-approve
# P12-R4-05: Terraform environment inputs, in every mode.
run_refused "TF_VAR_ set" "Terraform environment inputs are set" env TF_VAR_batch_max_task_minutes=120 "${P[@]}"
has "${T}/refused.out" "  TF_VAR_batch_max_task_minutes"
run_refused "TF_CLI_ARGS_plan set" "Terraform environment inputs are set" env TF_CLI_ARGS_plan=-target=module.x "${P[@]}"
run_refused "TF_WORKSPACE set (P12-R5-02)" "Terraform environment inputs are set" env TF_WORKSPACE=empty "${P[@]}"
has "${T}/refused.out" "  TF_WORKSPACE"
run_refused "TF_CLI_CONFIG_FILE set (P12-R5-02)" "Terraform environment inputs are set" env TF_CLI_CONFIG_FILE=/dev/null "${P[@]}"
run_refused "TF_CLI_ARGS set with --review-only" "Terraform environment inputs are set" env TF_CLI_ARGS=-no-color "${P[@]}" --review-only
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a refusal called terraform or aws"
ok "input refusals happen before any terraform or AWS call"
echo "arn:aws:sts::111122223333:assumed-role/AdminRole/someone" >"${FAKE_DIR}/caller-arn"
run_refused "caller is not the read-only role" "caller is not the ScholarChainReadOnly role (got role 'AdminRole')" "${P[@]}"
if tf_calls | grep -q '^plan '; then fail "planned with a non-read-only caller"; fi
rm "${FAKE_DIR}/caller-arn"
ok "no plan runs under another identity"
export FAKE_TF_PLAN_RC=1
run_refused "terraform plan fails" "terraform plan failed (exit 1)" "${P[@]}"
unset FAKE_TF_PLAN_RC

echo "PASS: ${PASS} checks (scripts/plan.sh; offline, fakes only)"
