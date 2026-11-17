#!/usr/bin/env bash
# Offline tests of scripts/lib/common.sh (P12-R1-03): environment checks, approval-record checks,
# the source-commit binding (P12-R1-01), plan summaries, scale-down and protected-role detection
# (P12-R1-04, -10), the caller-role check and tf_init (P12-R1-13). Each case sources the library
# in a subshell inside a throw-away repository; no AWS or Terraform call reaches a real tool.
# The single-quoted test bodies are bash code run by `lib` with the library sourced; their $ must
# expand there, not here.
# shellcheck disable=SC2016
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
LIB="${REPO}/scripts/lib/common.sh"
# lib <bash code>: runs the code with the library sourced, in the test repository.
lib() { (cd "$REPO" && bash -c "source '$LIB'; $1"); }
lib_ok() { # lib_ok <label> <code>
  local out="${T}/lib.out"
  lib "$2" >"$out" 2>&1 || fail "$1: expected success: $(cat "$out")"
  ok "$1"
}
lib_refused() { # lib_refused <label> <message> <code>
  run_refused "$1" "$2" lib "$3"
}

# ---------------------------------------------------------------- environment
lib_ok "require_env course" 'require_env course'
lib_refused "require_env empty" "--env is required" 'require_env ""'
lib_refused "require_env prod" "unknown environment 'prod'" 'require_env prod'
lib_ok "is_sha accepts 40 lowercase hex" 'is_sha 0123456789abcdef0123456789abcdef01234567'
lib_refused "is_sha refuses a short or upper-case SHA" "not-a-sha" 'is_sha ABCDEF || die not-a-sha'

# ---------------------------------------------------------------- approval record file
write_record docs/agent-runs/test/human-gate-ok.md "approval: deploy" "environment: course" "git-sha: x"
commit_all "record"
lib_ok "check_record_file: tracked, unmodified human-gate record" \
  'check_record_file docs/agent-runs/test/human-gate-ok.md && [[ "$SC_RECORD_CANON" == */docs/agent-runs/test/human-gate-ok.md ]]'
write_record docs/agent-runs/test/human-gate-untracked.md "approval: deploy"
lib_refused "check_record_file: untracked" "not tracked by git" 'check_record_file docs/agent-runs/test/human-gate-untracked.md'
rm "${REPO}/docs/agent-runs/test/human-gate-untracked.md"
echo "max-cost-usd: 999" >>"${REPO}/docs/agent-runs/test/human-gate-ok.md"
lib_refused "check_record_file: modified after commit" "differs from HEAD" 'check_record_file docs/agent-runs/test/human-gate-ok.md'
git_repo checkout -q -- docs/agent-runs/test/human-gate-ok.md
write_record docs/human-gate-outside.md "approval: deploy"
commit_all "outside"
lib_refused "check_record_file: outside docs/agent-runs" "must be inside docs/agent-runs/" 'check_record_file docs/human-gate-outside.md'
write_record docs/agent-runs/test/approval-deploy.md "approval: deploy"
commit_all "bad name"
lib_refused "check_record_file: name not human-gate*.md" "must match human-gate*.md" 'check_record_file docs/agent-runs/test/approval-deploy.md'
ln -s human-gate-ok.md "${REPO}/docs/agent-runs/test/human-gate-link.md"
lib_refused "check_record_file: symlink" "must not be a symlink" 'check_record_file docs/agent-runs/test/human-gate-link.md'
rm "${REPO}/docs/agent-runs/test/human-gate-link.md"
lib_refused "check_record_file: missing" "missing, unreadable or empty" 'check_record_file docs/agent-runs/test/human-gate-none.md'
lib_refused "check_record_file: no path" "--approval-record is required" 'check_record_file ""'

# ---------------------------------------------------------------- record values
write_record docs/agent-runs/test/human-gate-values.md "approval: deploy  " "environment:course" "dup: 1" "dup: 2"
lib_ok "record_value trims and reads 'key: value' and 'key:value'" \
  'f=docs/agent-runs/test/human-gate-values.md; [[ "$(record_value $f approval)" == deploy && "$(record_value $f environment)" == course ]]'
lib_refused "record_value: key absent" "exactly one 'git-sha:' line (found 0)" 'record_value docs/agent-runs/test/human-gate-values.md git-sha'
lib_refused "record_value: key repeated" "exactly one 'dup:' line (found 2)" 'record_value docs/agent-runs/test/human-gate-values.md dup'
rm "${REPO}/docs/agent-runs/test/human-gate-values.md"

# ---------------------------------------------------------------- source-commit binding (P12-R1-01)
SRC="$(head_of)"
lib_ok "require_source_sha: HEAD itself" "require_source_sha ${SRC} && [[ \"\$SC_SOURCE_SHA\" == ${SRC} ]]"
write_record docs/agent-runs/test/human-gate-later.md "approval: deploy"
commit_all "record commit after the plan"
lib_ok "require_source_sha: HEAD is a descendant that changes only docs/agent-runs/" "require_source_sha ${SRC}"
echo "# change" >>"${REPO}/scripts/plan.sh"
commit_all "a script change"
lib_refused "require_source_sha: HEAD changes a script" "differs from the approved source ${SRC} outside docs/agent-runs/" "require_source_sha ${SRC}"
SRC2="$(head_of)"
git_repo mv infra/terraform/envs/course/course.tfvars docs/agent-runs/test/course.tfvars
commit_all "move tfvars into docs/agent-runs"
lib_refused "require_source_sha: a rename out of infra/ into docs/agent-runs/ is not hidden" \
  "infra/terraform/envs/course/course.tfvars" "require_source_sha ${SRC2}"
git_repo mv docs/agent-runs/test/course.tfvars infra/terraform/envs/course/course.tfvars
commit_all "move it back"
lib_refused "require_source_sha: unknown commit" "is not a commit in this repository" \
  'require_source_sha 0123456789abcdef0123456789abcdef01234567'
git_repo checkout -q -b side "$SRC"
echo side >"${REPO}/docs/agent-runs/test/side.md"
commit_all "side branch"
SIDE="$(head_of)"
git_repo checkout -q main
lib_refused "require_source_sha: not an ancestor of HEAD" "neither HEAD nor an ancestor of HEAD" "require_source_sha ${SIDE}"
lib_refused "require_source_sha: not a SHA" "must be a 40-character lowercase Git SHA" 'require_source_sha HEAD'

# ---------------------------------------------------------------- clean tree
lib_ok "require_clean_tree: clean" 'require_clean_tree'
touch "${REPO}/scripts/stray"
lib_refused "require_clean_tree: untracked file" "source tree is dirty" 'require_clean_tree'
rm "${REPO}/scripts/stray"
mkdir -p "${REPO}/target"
touch "${REPO}/target/ignored"
lib_ok "require_clean_tree: gitignored target/ does not count" 'require_clean_tree'

# ---------------------------------------------------------------- plan summaries
PJ="${T}/plan.json"
make_plan "$PJ" "$SRC" '[
  {"address":"a.create","type":"aws_s3_bucket","change":{"actions":["create"],"before":null,"after":{}}},
  {"address":"a.update","type":"aws_ecs_service","change":{"actions":["update"],"before":{"desired_count":1},"after":{"desired_count":1}}},
  {"address":"a.replace","type":"aws_ecs_task_definition","change":{"actions":["delete","create"],"before":{},"after":{}}},
  {"address":"a.delete","type":"aws_sns_topic","change":{"actions":["delete"],"before":{},"after":null}},
  {"address":"a.read","type":"aws_iam_policy_document","change":{"actions":["read"]}},
  {"address":"a.import","type":"aws_iam_role","change":{"actions":["no-op"],"importing":{"id":"x"}}}]'
# P12-R5-06: the task-definition replacement is listed and counted apart; the SNS delete counts.
lib_ok "plan_summary counts create/update/replace/delete/import and the destructive entries" \
  "plan_summary ${PJ} >${T}/summary.out; out=\$(cat ${T}/summary.out); [[ \$SC_PLAN_DESTRUCTIVE == 1 && \$SC_PLAN_TASKDEF_REPLACEMENTS == 1 ]] && grep -q 'create: 1' <<<\"\$out\" && grep -q 'update: 1' <<<\"\$out\" \
   && grep -q 'replace: 1' <<<\"\$out\" && grep -q 'delete: 1' <<<\"\$out\" && grep -q 'import: 1' <<<\"\$out\" && grep -q 'a.replace' <<<\"\$out\""
make_plan "$PJ" "$SRC" '[
  {"address":"b.sg","type":"aws_security_group","change":{"actions":["create","delete"],"before":{},"after":{}}},
  {"address":"b.td","type":"aws_ecs_task_definition","change":{"actions":["delete"],"before":{},"after":null}}]'
lib_ok "plan_summary: a non-task-definition replace and a task-definition delete both count as destructive" \
  "plan_summary ${PJ} >/dev/null; [[ \$SC_PLAN_DESTRUCTIVE == 2 && \$SC_PLAN_TASKDEF_REPLACEMENTS == 0 ]]"

make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
   "change":{"actions":["update"],"before":{"min_capacity":1,"max_capacity":3},"after":{"min_capacity":0,"max_capacity":0}}}]'
lib_ok "plan_scale_down: autoscaling min/max lowered on a running service" \
  "plan_scale_down ${PJ} >/dev/null; [[ \$SC_PLAN_SCALE_DOWN == 1 ]]"
make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_ecs_service.services","type":"aws_ecs_service",
   "change":{"actions":["update"],"before":{"desired_count":2},"after":{"desired_count":1}}},
  {"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
   "change":{"actions":["update"],"before":{"min_capacity":1,"max_capacity":3},"after":{"min_capacity":1,"max_capacity":2}}}]'
lib_ok "plan_scale_down: desired_count and max_capacity reductions both count" \
  "plan_scale_down ${PJ} >/dev/null; [[ \$SC_PLAN_SCALE_DOWN == 2 ]]"
make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
   "change":{"actions":["update"],"before":{"min_capacity":0,"max_capacity":0},"after":{"min_capacity":1,"max_capacity":3}}}]'
lib_ok "plan_scale_down: enabling the service (0 -> 1..3) is not a scale-down" \
  "plan_scale_down ${PJ} >/dev/null; [[ \$SC_PLAN_SCALE_DOWN == 0 ]]"
make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
   "change":{"actions":["update"],"before":{"min_capacity":1,"max_capacity":3},"after":{"min_capacity":null,"max_capacity":3}}}]'
lib_ok "plan_scale_down: an unknown new capacity counts as a scale-down" \
  "plan_scale_down ${PJ} >/dev/null; [[ \$SC_PLAN_SCALE_DOWN == 1 ]]"

make_plan "$PJ" "$SRC" '[
  {"address":"module.moved.aws_iam_role.ro","type":"aws_iam_role","change":{"actions":["delete"],"before":{"name":"ScholarChainReadOnly"}}},
  {"address":"module.foundation.aws_iam_role_policy_attachment.readonly","type":"aws_iam_role_policy_attachment",
   "change":{"actions":["delete","create"],"before":{"role":"ScholarChainReadOnly"}}},
  {"address":"module.runtime.aws_iam_role.task[\"loader\"]","type":"aws_iam_role","change":{"actions":["delete"],"before":{"name":"scholarchain-course-loader-task"}}}]'
lib_ok "plan_protected_deletes: the read-only role and attachment by value, not by address" \
  "[[ \$(plan_protected_deletes ${PJ}) == 2 ]]"

# ---------------------------------------------------------------- plan kind and planned outputs (item 29)
make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_ecr_repository.this[\"services\"]","type":"aws_ecr_repository","change":{"actions":["create"]}},
  {"address":"module.runtime.aws_ecr_lifecycle_policy.this[\"services\"]","type":"aws_ecr_lifecycle_policy","change":{"actions":["create"]}},
  {"address":"module.foundation.aws_iam_role.readonly","type":"aws_iam_role","change":{"actions":["no-op"]}}]' no
lib_ok "plan_kind: ECR repositories and lifecycle policies only -> bootstrap" "[[ \$(plan_kind ${PJ}) == bootstrap ]]"
lib_ok "plan_output: absent before the repositories exist" "[[ -z \$(plan_output ${PJ} ecr_repository_urls) ]]"
make_plan "$PJ" "$SRC" '[
  {"address":"module.runtime.aws_ecr_repository.this[\"services\"]","type":"aws_ecr_repository","change":{"actions":["create"]}},
  {"address":"module.runtime.aws_ecs_service.services","type":"aws_ecs_service","change":{"actions":["create"]}}]'
lib_ok "plan_kind: anything else -> full" "[[ \$(plan_kind ${PJ}) == full ]]"
lib_ok "plan_output: the planned services repository URL" \
  "[[ \$(plan_output ${PJ} ecr_repository_urls | jq -r .services) == 111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/services ]]"
make_plan "$PJ" "$SRC" '[{"address":"x","type":"aws_s3_bucket","change":{"actions":["no-op"]}}]'
lib_ok "plan_kind: no change -> none" "[[ \$(plan_kind ${PJ}) == none ]]"

# ---------------------------------------------------------------- caller role (read-only sts call)
lib_ok "require_caller_role: assumed ScholarChainReadOnly" 'out=$(require_caller_role ScholarChainReadOnly); [[ "$out" == "::ok:: caller role ScholarChainReadOnly" ]]'
echo "arn:aws:iam::111122223333:user/somebody" >"${FAKE_DIR}/caller-arn"
lib_refused "require_caller_role: an IAM user" "got role '<not an assumed role>'" 'require_caller_role ScholarChainReadOnly'
hasnt "${T}/refused.out" "111122223333"
ok "require_caller_role prints no account ID"
echo "arn:aws:sts::111122223333:assumed-role/Admin/x" >"${FAKE_DIR}/caller-arn"
lib_refused "require_caller_role: another role" "got role 'Admin'" 'require_caller_role ScholarChainReadOnly'
rm -f "${FAKE_DIR}/caller-arn"

# ---------------------------------------------------------------- refuse_terraform_identity (P12-R3-09)
lib_refused "Terraform identity: the read-only role (fake default)" "Terraform would run as the ScholarChainReadOnly role, which cannot apply" \
  'refuse_terraform_identity scholarchain-course-deployer'
echo "arn:aws:sts::111122223333:assumed-role/scholarchain-course-deployer/x" >"${FAKE_DIR}/caller-arn"
lib_refused "Terraform identity: the deployment role" "Terraform would run as the scholarchain-course-deployer role" \
  'refuse_terraform_identity scholarchain-course-deployer'
hasnt "${T}/refused.out" "111122223333"
echo "arn:aws:sts::111122223333:assumed-role/HumanAdmin/x" >"${FAKE_DIR}/caller-arn"
lib_ok "Terraform identity: a human role passes" 'refuse_terraform_identity scholarchain-course-deployer'
echo "arn:aws:iam::111122223333:user/somebody" >"${FAKE_DIR}/caller-arn"
lib_ok "Terraform identity: an IAM user passes" 'refuse_terraform_identity scholarchain-course-deployer'
rm -f "${FAKE_DIR}/caller-arn"
lib_refused "Terraform identity: no credentials" "no usable AWS credentials for Terraform" \
  'FAKE_AWS_FAIL="sts get-caller-identity" refuse_terraform_identity scholarchain-course-deployer'

# ---------------------------------------------------------------- Terraform environment inputs (P12-R4-05)
lib_ok "no TF_VAR_* or TF_CLI_ARGS*" 'require_no_tf_env'
lib_refused "TF_VAR_ exported" "Terraform environment inputs are set" 'export TF_VAR_max_workers=3; require_no_tf_env'
has "${T}/refused.out" "  TF_VAR_max_workers"
hasnt "${T}/refused.out" "=3"
lib_refused "TF_CLI_ARGS exported" "Terraform environment inputs are set" 'export TF_CLI_ARGS=-var=x=1; require_no_tf_env'
lib_refused "TF_CLI_ARGS_plan exported" "Terraform environment inputs are set" 'export TF_CLI_ARGS_plan=-target=x; require_no_tf_env'
lib_ok "an unexported shell variable is not seen by Terraform" 'TF_VAR_local_only=1; require_no_tf_env'
lib_ok "other TF_ variables are not refused" 'export TF_LOG=INFO; require_no_tf_env'
# P12-R5-02: the other environment inputs that change what a plan is made from.
for v in TF_WORKSPACE=other TF_CLI_CONFIG_FILE=/dev/null TERRAFORM_CONFIG=/dev/null TF_DATA_DIR=/tmp/elsewhere; do
  lib_refused "${v%%=*} exported" "Terraform environment inputs are set" "export ${v}; require_no_tf_env"
  has "${T}/refused.out" "  ${v%%=*}"
done
lib_ok "TF_PLUGIN_CACHE_DIR is not refused (cached providers are checked against the lock file)" 'export TF_PLUGIN_CACHE_DIR=/tmp/cache; require_no_tf_env'
lib_ok "a name that only starts like an input is not refused" 'export TF_WORKSPACE_NOTE=x TF_DATA_DIRS=x; require_no_tf_env'
ok "require_no_tf_env prints the names only, never a value"

# ---------------------------------------------------------------- ignored Terraform inputs (P12-R3-01)
lib_ok "no ignored Terraform input in a clean tree" 'require_no_ignored_tf_inputs'
# P12-R5-03: fail closed when git cannot list the ignored files.
mkdir -p "${T}/badgit"
printf '#!/bin/sh\necho "fatal: fake git failure" >&2\nexit 128\n' >"${T}/badgit/git"
chmod +x "${T}/badgit/git"
lib_refused "git ls-files fails" "cannot list gitignored files under infra/terraform (git ls-files failed); refusing" \
  "PATH='${T}/badgit':\"\$PATH\"; require_no_ignored_tf_inputs"
hasnt "${T}/refused.out" "no gitignored override"
ok "require_no_ignored_tf_inputs refuses (does not print ok) when git fails"
mkdir -p "${REPO}/infra/terraform/modules/x"
for f in infra/terraform/modules/x/override.tf infra/terraform/modules/x/a_override.tf.json infra/terraform/envs/course/b.auto.tfvars; do
  echo '# local' >"${REPO}/${f}"
  lib_refused "ignored ${f##*/}" "gitignored Terraform files that Terraform loads automatically exist" 'require_no_ignored_tf_inputs'
  rm "${REPO}/${f}"
done
echo '# local' >"${REPO}/infra/terraform/envs/course/x.local.tfvars"
echo '# local' >"${REPO}/infra/terraform/envs/course/x.tfplan"
lib_ok "a gitignored *.local.tfvars or plan file is not an auto-loaded input" 'require_no_ignored_tf_inputs'
rm "${REPO}/infra/terraform/envs/course/x.local.tfvars" "${REPO}/infra/terraform/envs/course/x.tfplan"
lib_refused "resolve_local_var_file: not *.local.tfvars" "--var-file must be a gitignored *.local.tfvars file" \
  'resolve_local_var_file infra/terraform/envs/course/course.tfvars'

# ---------------------------------------------------------------- tf_init (P12-R1-13)
reset_fake_logs
lib_ok "tf_init runs init with -lockfile=readonly" "tf_init ${REPO}/infra/terraform/envs/course ${T}/init.log"
tf_calls | grep -q -- '^init -input=false -no-color -lockfile=readonly$' || fail "tf_init args: $(tf_calls)"
ok "tf_init passes -lockfile=readonly (no rewrite of .terraform.lock.hcl)"

echo "PASS: ${PASS} checks (scripts/lib/common.sh; offline, fakes only)"
