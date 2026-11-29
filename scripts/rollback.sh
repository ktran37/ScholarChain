#!/usr/bin/env bash
# rollback.sh - roll the ECS service back to an earlier Git-SHA image (owner: infra-engineer;
# executed only by a human, by deploy-engineer, or by incident-responder during an OPEN incident,
# always under a human approval record covering the environment and the target SHA).
#
# Usage:
#   scripts/rollback.sh --env course --to-sha <40-hex> \
#     --approval-record docs/agent-runs/<phase>/human-gate-rollback-<...>.md \
#     [--var-file <path>.local.tfvars] [--skip-smoke] [--deployer-profile <AWS CLI profile>]
#     [--report-dir <dir>] [--execute]
#
# --var-file: the same gitignored *.local.tfvars file plan.sh accepts (for example the budget
# notification addresses, which are never committed); it is passed to the rollback plan so the
# plan does not see those variables change (P12-R3-03).
#
# Scope: the application revision (image tag) only; an infrastructure rollback is a normal
# plan.sh + deploy.sh of an earlier commit. What the code guarantees (P12-R5-01): the Terraform
# configuration is HEAD's, and step 3 first plans HEAD at the DEPLOYED image_tag (the image_tag
# output in state) and refuses unless that plan changes nothing, so HEAD has no unapplied change
# against what is deployed. Only then is the target tag planned, and every change in that plan
# comes from the image_tag variable; the filter also limits it, by address, to the resources an
# image_tag change touches. What it does not guarantee: the content of those changes beyond what
# the image_tag change implies (for example the new task definitions use HEAD's roles and
# environment, which the no-drift plan has shown equal to the deployed ones).
#
# In order (dry run stops after step 4 and makes no AWS write):
#   1. refuses a dirty tree or a gitignored Terraform override or auto.tfvars file under
#      infra/terraform (P12-R3-01), or any TF_VAR_* / TF_CLI_ARGS* environment variable
#      (P12-R4-05, P12-R5-02: also TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG,
#      TF_DATA_DIR); after terraform init, refuses a selected workspace other than "default"
#      (P12-R6-03); checks the record: approval: rollback, environment,
#      target-sha, estimated-cost-usd <= max-cost-usd (each key exactly once); with --execute,
#      refuses Terraform running as ScholarChainReadOnly or the deployment role before any AWS
#      or Terraform call (P12-R3-09);
#   2. read-only: the target image <services repository>:<target-sha> must exist in ECR; so must
#      <batch repository>:<target-sha> (P13B-R3-01: the rollback plan points the three batch task
#      definitions and the embedding worker at it, and no batch tag was pushed for a commit before
#      P13B-B7). A missing batch tag is refused unless the record says
#      `allow-missing-batch-image: yes`; any other lookup error (access denied, timeout) is refused
#      in every case;
#   3. no-drift check (P12-R5-01): terraform plan at the deployed image_tag (same tfvars and
#      --var-file); refuses unless it has no resource change, where an entry that would import a
#      resource (change.importing set, even with action no-op) counts as a change (P12-R6-05;
#      an unapplied import block at HEAD would otherwise be executed by the rollback apply). A drift means HEAD has a committed
#      but unapplied change (or AWS changed outside Terraform): deploy it with plan.sh + deploy.sh
#      first, or roll back from the deployed commit;
#   4. terraform plan with image_tag=<target-sha>, saved and shown in full; refuses unless every
#      change is one an image_tag change makes, by address (P12-R4-01): replacement (or update) of
#      the six task definitions whose image follows image_tag, update of the API, graph
#      (P10-LATE-01b) and worker services, and update of the batch-task state machine in which only `definition` changes
#      (nothing else, nothing deleted, no import: an importing entry is refused, P12-R6-05). The
#      set is the one the offline apply-then-plan test
#      plans (infra/terraform/envs/course/tests/image_tag_change.tftest.hcl);
#   5. --execute: terraform apply of that plan file; waits for services-stable; verifies the
#      service runs the target SHA, for the API service and then the graph retrieval service
#      (P10-LATE-01b); runs the smoke test; writes rollback.json (environment, target
#      SHA, the previously deployed image tag previousImageTag, the HEAD commit whose
#      configuration was applied headSha (P12-R6-04), task definition, the graph task definition
#      graphTaskDefinition (P10-LATE-01b), image digest, the batch
#      image's status and digest batchImage / batchImageDigest (P13B-R3-01), record path).
#
# Credentials (human decision P12-R2-01, option b; README "Deployment role"): terraform init,
# plan, show, apply and output run under the human's own credentials (the caller's environment);
# the AWS CLI calls `aws ecr describe-images`, `aws ecs wait services-stable`, `describe-services`,
# `describe-task-definition` and the smoke test's `secretsmanager get-secret-value` run under the
# deployment role when --deployer-profile <AWS CLI profile> is given (never exported).
#
# The record binds the environment and the TARGET image SHA (docs/agents.md, Rollback). It is not
# bound to HEAD, so it is satisfiable when committed: the human commits it and runs this script at
# that commit. The Terraform configuration used is HEAD's; step 3 refuses when HEAD differs from
# what is deployed, and step 4 limits the plan to the addresses an image_tag change touches.
#
# Approval record keys (each exactly once):
#   approval: rollback
#   environment: course
#   target-sha: <40-hex>
#   estimated-cost-usd: <n>
#   max-cost-usd: <n>
# Optional key (at most once; absent means no; P13B-R3-01):
#   allow-missing-batch-image: yes | no
#     yes: the human accepts that <batch repository>:<target-sha> is not in ECR. The rollback then
#     goes ahead and the batch tasks and the embedding worker point at a missing image: a batch run
#     and any worker that starts (or runs during the rollback) fail to pull it until a later deploy.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

# What an image_tag change may change (step 4; P12-R4-01). Terraform addresses in envs/<env>.
# P10-LATE-01b: plus the graph retrieval service and its task definition (same services image).
readonly ROLLBACK_TASK_DEFINITIONS=(
  'module.runtime.aws_ecs_task_definition.services'
  'module.runtime.aws_ecs_task_definition.graph'
  'module.runtime.aws_ecs_task_definition.batch["loader"]'
  'module.runtime.aws_ecs_task_definition.batch["embedding"]'
  'module.runtime.aws_ecs_task_definition.batch["entity-resolution"]'
  'module.embedding_worker.aws_ecs_task_definition.worker'
)
readonly ROLLBACK_SERVICES=('module.runtime.aws_ecs_service.services' 'module.runtime.aws_ecs_service.graph' 'module.embedding_worker.aws_ecs_service.worker')
readonly ROLLBACK_STATE_MACHINE='module.batch_runner.aws_sfn_state_machine.batch'

# record_flag <file> <key>: an optional yes/no record key. Prints "yes" or "no" (absent: "no");
# dies when the key is repeated or has another value.
record_flag() {
  local n v
  n="$(grep -cE "^$2:" "$1" || true)"
  case "$n" in
    0) echo no; return 0 ;;
    1) ;;
    *) die "approval record must contain at most one '$2:' line (found ${n})" ;;
  esac
  v="$(record_value "$1" "$2")"
  [[ "$v" == yes || "$v" == no ]] || die "approval record '$2:' must be yes or no (got '${v}')"
  echo "$v"
}

ENVIRONMENT=""
TARGET=""
RECORD=""
SKIP_SMOKE=0
DEPLOYER_PROFILE=""
EXTRA_VAR_FILE=""
REPORT_DIR=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --to-sha) TARGET="${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --skip-smoke) SKIP_SMOKE=1; shift ;;
    --deployer-profile) DEPLOYER_PROFILE="${2:-}"; shift 2 ;;
    --var-file) EXTRA_VAR_FILE="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_env "$ENVIRONMENT"
[[ -z "$DEPLOYER_PROFILE" ]] || set_deployer_profile "$DEPLOYER_PROFILE"
require_tools terraform jq git aws timeout
is_sha "$TARGET" || die "--to-sha must be a 40-character lowercase Git SHA"
ROOT="$(tf_root "$ENVIRONMENT")"
TFVARS="${ROOT}/${ENVIRONMENT}.tfvars"
if [[ -n "$EXTRA_VAR_FILE" ]]; then
  EXTRA_VAR_FILE="$(resolve_local_var_file "$EXTRA_VAR_FILE")"
fi
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/rollbacks/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"

step "check source tree"
require_clean_tree
require_no_ignored_tf_inputs
require_no_tf_env

step "check approval record"
check_record_file "$RECORD"
[[ "$(record_value "$SC_RECORD_CANON" approval)" == "rollback" ]] || die "record lacks 'approval: rollback'"
[[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs from --env"
[[ "$(record_value "$SC_RECORD_CANON" target-sha)" == "$TARGET" ]] || die "record target-sha differs from --to-sha"
EST="$(record_value "$SC_RECORD_CANON" estimated-cost-usd)"
MAX="$(record_value "$SC_RECORD_CANON" max-cost-usd)"
[[ "$EST" =~ ^[0-9]+(\.[0-9]{1,2})?$ && "$MAX" =~ ^[0-9]+(\.[0-9]{1,2})?$ ]] || die "cost values must be numeric"
awk -v a="$EST" -v b="$MAX" 'BEGIN { exit !(a + 0 <= b + 0) }' || die "estimated-cost-usd exceeds max-cost-usd"
ALLOW_MISSING_BATCH="$(record_flag "$SC_RECORD_CANON" allow-missing-batch-image)"
ok "approval record ${SC_RECORD_CANON} (allow-missing-batch-image: ${ALLOW_MISSING_BATCH})"

if ((EXECUTE == 1)); then
  # P12-R3-09: the plan made below is applied in this run, so its identity must be able to apply.
  step "check the Terraform identity"
  refuse_terraform_identity "scholarchain-${ENVIRONMENT}-deployer"
fi

mkdir -p "$REPORT_DIR"
tf_init "$ROOT" "${REPORT_DIR}/init.log"
require_default_workspace "$ROOT"
HEAD="$(head_sha)"
REGION="$(tf_output "$ROOT" region | jq -r .)" || die "no Terraform outputs: nothing is deployed"
export AWS_REGION="$REGION"

step "check that the target image exists (read-only)"
REPO_URL="$(tf_output "$ROOT" ecr_repository_urls | jq -r '.services')"
REPO_NAME="${REPO_URL#*/}"
DIGEST="$(awsd ecr describe-images --repository-name "$REPO_NAME" --image-ids "imageTag=${TARGET}" --query 'imageDetails[0].imageDigest' --output text 2>/dev/null)" ||
  die "image ${REPO_NAME}:${TARGET} not found in ECR (only the 5 most recent images are kept; item 27)"
ok "target image ${REPO_NAME}:${TARGET} ${DIGEST}"

# P13B-R3-01: the rollback plan also points the batch task definitions and the embedding worker at
# <batch repository>:<target>. Only ImageNotFoundException counts as missing; the AWS CLI's error
# text stays in the report directory (it can name the caller's ARN) and only its code is printed.
step "check that the target batch image exists (read-only)"
BATCH_URL="$(tf_output "$ROOT" ecr_repository_urls | jq -r '.batch // empty')"
[[ -n "$BATCH_URL" ]] || die "the ecr_repository_urls output has no batch repository"
BATCH_REPO_NAME="${BATCH_URL#*/}"
BATCH_ERR="${REPORT_DIR}/batch-image-lookup.err"
if BATCH_DIGEST="$(awsd ecr describe-images --repository-name "$BATCH_REPO_NAME" --image-ids "imageTag=${TARGET}" --query 'imageDetails[0].imageDigest' --output text 2>"$BATCH_ERR")"; then
  BATCH_IMAGE_STATUS="present"
  ok "target batch image ${BATCH_REPO_NAME}:${TARGET} ${BATCH_DIGEST}"
elif grep -q 'ImageNotFoundException' "$BATCH_ERR"; then
  BATCH_DIGEST=""
  [[ "$ALLOW_MISSING_BATCH" == yes ]] ||
    die "batch image ${BATCH_REPO_NAME}:${TARGET} not found in ECR: the rollback would point the batch task definitions and the embedding worker at a missing image (no batch tag exists for a commit before P13B-B7; only the 5 most recent images are kept). Refusing; the human may accept it with 'allow-missing-batch-image: yes' in the approval record"
  BATCH_IMAGE_STATUS="missing-allowed"
  note "batch image ${BATCH_REPO_NAME}:${TARGET} not found in ECR; going ahead because the record says allow-missing-batch-image: yes. Batch runs and any embedding worker that starts will fail to pull their image until a deploy pushes it"
else
  code="$(sed -nE 's/.*An error occurred \(([A-Za-z]+)\).*/\1/p' "$BATCH_ERR" | head -n 1)"
  die "cannot look up batch image ${BATCH_REPO_NAME}:${TARGET} (${code:-no error code}; full text in ${BATCH_ERR}); refusing whatever the record says"
fi

# rollback_plan <image tag> <plan file> <log>: the plan this script makes, at one image tag.
rollback_plan() {
  local args=(plan -input=false -lock=false -refresh=true -no-color
    "-var-file=${TFVARS}" "-var=image_tag=$1" "-out=$2") rc
  [[ -n "$EXTRA_VAR_FILE" ]] && args+=("-var-file=${EXTRA_VAR_FILE}")
  set +e
  tf_plan_t -chdir="$ROOT" "${args[@]}" 2>&1 | tee "$3"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "terraform plan failed (exit ${rc})"
}

# P12-R5-01: HEAD planned at the deployed image tag must change nothing.
DEPLOYED_TAG="$(tf_output "$ROOT" image_tag | jq -r .)" || die "no image_tag output: nothing is deployed"
is_sha "$DEPLOYED_TAG" || die "the deployed image_tag output is not a Git SHA (got '${DEPLOYED_TAG}')"
step "no-drift check: terraform plan of HEAD at the deployed image_tag ${DEPLOYED_TAG}"
rollback_plan "$DEPLOYED_TAG" "${REPORT_DIR}/no-drift.tfplan" "${REPORT_DIR}/no-drift.log"
terraform -chdir="$ROOT" show -json "${REPORT_DIR}/no-drift.tfplan" >"${REPORT_DIR}/no-drift.json"
# P12-R6-05: an entry that imports a resource is a change even when its action is no-op.
drift="$(jq -r '.resource_changes[]?
  | select((.change.actions != ["no-op"] and .change.actions != ["read"]) or .change.importing != null)
  | "\(.change.actions | join(","))\(if .change.importing != null then "+import" else "" end)\t\(.address)"' "${REPORT_DIR}/no-drift.json")"
[[ -z "$drift" ]] || {
  echo "$drift" >&2
  die "HEAD's configuration differs from what is deployed (the plan at the deployed image_tag ${DEPLOYED_TAG} changes the resources above); a rollback would apply those changes too. Deploy HEAD first (plan.sh + deploy.sh), or roll back from the deployed commit; refusing"
}
ok "no drift: HEAD at the deployed image_tag ${DEPLOYED_TAG} plans no change"

step "terraform plan (image_tag=${TARGET})"
PLAN_FILE="${REPORT_DIR}/rollback.tfplan"
rollback_plan "$TARGET" "$PLAN_FILE" "${REPORT_DIR}/plan.log"
terraform -chdir="$ROOT" show -json "$PLAN_FILE" >"${REPORT_DIR}/plan.json"
plan_summary "${REPORT_DIR}/plan.json"
# P12-R4-01: exactly the resources an image_tag change touches, by address (the set that
# infra/terraform/envs/course/tests/image_tag_change.tftest.hcl plans, checked by
# scripts/test/test-terraform-offline.sh): the six task definitions whose image follows image_tag
# are replaced (or updated); the API, graph and worker services are updated (their task definition);
# the batch-task state machine is updated, and only its definition may change (it embeds the
# batch task-definition ARNs). Anything else, at any other address, is refused.
unexpected="$(jq -r \
  --argjson task_defs "$(printf '%s\n' "${ROLLBACK_TASK_DEFINITIONS[@]}" | jq -R . | jq -s .)" \
  --argjson services "$(printf '%s\n' "${ROLLBACK_SERVICES[@]}" | jq -R . | jq -s .)" \
  --arg state_machine "$ROLLBACK_STATE_MACHINE" '
  def replaced: (.change.actions | sort) == ["create", "delete"];
  def updated: .change.actions == ["update"];
  def only_definition_changes:
    (.change.before // {}) as $b | (.change.after // {}) as $a | (.change.after_unknown // {}) as $u
    | ([$b | keys[] | select(. != "definition" and ($u[.] != true) and ($b[.] != $a[.]))] | length) == 0
      and ([$a | keys[] as $k | select(($b | has($k)) | not)] | length) == 0;
  def importing: .change.importing != null;
  .resource_changes[]?
  | select((.change.actions != ["no-op"] and .change.actions != ["read"]) or importing)
  | .address as $addr
  | select(
      (importing | not) and (
      (.type == "aws_ecs_task_definition" and any($task_defs[]; . == $addr) and (updated or replaced)) or
      (.type == "aws_ecs_service" and any($services[]; . == $addr) and updated) or
      (.type == "aws_sfn_state_machine" and $addr == $state_machine and updated and only_definition_changes))
      | not)
  | "\(.change.actions | join(","))\(if importing then "+import" else "" end)\t\($addr)"' "${REPORT_DIR}/plan.json")"
[[ -z "$unexpected" ]] || {
  echo "$unexpected" >&2
  die "the rollback plan changes more than an image_tag change may (listed above): only the six task definitions, the API, graph and worker services and the batch-task state machine's definition; refusing"
}
ok "rollback plan only replaces the image task definitions, updates the three services and the batch-task state machine's definition"

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing applied. --execute applies ${PLAN_FILE} and verifies revision ${TARGET} (batch image: ${BATCH_IMAGE_STATUS})."
  exit 0
fi

step "terraform apply (rollback plan)"
set +e
terraform -chdir="$ROOT" apply -input=false -no-color "$PLAN_FILE" 2>&1 | tee "${REPORT_DIR}/apply.log"
rc=${PIPESTATUS[0]}
set -e
((rc == 0)) || die "terraform apply failed (exit ${rc})"

step "verify the deployed revision"
CLUSTER="$(tf_output "$ROOT" ecs_cluster_name | jq -r .)"
SERVICE="$(tf_output "$ROOT" ecs_service_name | jq -r .)"
TASK_DEF="$(tf_output "$ROOT" services_task_definition_arn | jq -r .)"
# P10-LATE-01b: the graph retrieval service is rolled back by the same plan and checked the same way.
GRAPH_SERVICE="$(tf_output "$ROOT" graph_service_name 2>/dev/null | jq -r '. // empty' 2>/dev/null || true)"
GRAPH_TASK_DEF="$(tf_output "$ROOT" graph_task_definition_arn 2>/dev/null | jq -r '. // empty' 2>/dev/null || true)"
[[ -n "$GRAPH_SERVICE" && -n "$GRAPH_TASK_DEF" ]] ||
  die "no graph_service_name or graph_task_definition_arn output after the apply; the graph service cannot be verified"
for svc_td in "${SERVICE}|${TASK_DEF}" "${GRAPH_SERVICE}|${GRAPH_TASK_DEF}"; do
  svc="${svc_td%%|*}"
  want_td="${svc_td#*|}"
  awsd_wait ecs wait services-stable --cluster "$CLUSTER" --services "$svc" || die "service ${svc} did not become stable"
  live_td="$(awsd ecs describe-services --cluster "$CLUSTER" --services "$svc" --query 'services[0].taskDefinition' --output text)"
  [[ "$live_td" == "$want_td" ]] || die "service ${svc} runs ${live_td}, expected ${want_td}"
  live_image="$(awsd ecs describe-task-definition --task-definition "$live_td" --query 'taskDefinition.containerDefinitions[0].image' --output text)"
  [[ "$live_image" == *":${TARGET}" ]] || die "service ${svc} image ${live_image} is not tagged ${TARGET}"
  ok "service ${svc} runs ${TARGET} (${want_td})"
done
ok "service runs ${TARGET}"

if ((SKIP_SMOKE == 0)); then
  step "smoke test"
  "${SC_REPO_ROOT}/scripts/smoke-test.sh" --env "$ENVIRONMENT" ${DEPLOYER_PROFILE:+--deployer-profile "$DEPLOYER_PROFILE"} ||
    die "smoke test failed after rollback"
fi

# P12-R6-04: after a rollback the image_tag output no longer names the configuration commit, so
# the record keeps both: headSha (whose configuration was applied) and previousImageTag (the
# image tag deployed before this rollback).
jq -n --arg env "$ENVIRONMENT" --arg sha "$TARGET" --arg head "$HEAD" --arg prev "$DEPLOYED_TAG" --arg td "$TASK_DEF" --arg gtd "$GRAPH_TASK_DEF" \
  --arg digest "$DIGEST" --arg bstatus "$BATCH_IMAGE_STATUS" --arg bdigest "$BATCH_DIGEST" \
  --arg record "${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  '{environment:$env, rolledBackTo:$sha, previousImageTag:$prev, headSha:$head, taskDefinition:$td, graphTaskDefinition:$gtd, imageDigest:$digest,
    batchImage:$bstatus, batchImageDigest:(if $bdigest == "" then null else $bdigest end),
    approvalRecord:$record, finishedAt:$at}' \
  >"${REPORT_DIR}/rollback.json"
ok "rollback record ${REPORT_DIR}/rollback.json"
