#!/usr/bin/env bash
# cleanup.sh - explicit course-environment teardown (owner: infra-engineer). HUMAN INVOCATION ONLY:
# agents never run --execute (and the guard denies agents terraform apply and destroy).
#
# Usage:
#   scripts/cleanup.sh --env course                       # list mode (default): read-only
#   scripts/cleanup.sh --env course --execute \
#     --approval-record docs/agent-runs/<phase>/human-gate-cleanup-<...>.md
#
# The hand-made ScholarChainReadOnly role and its policy attachment carry prevent_destroy in
# Terraform (modules/foundation), so no destroy plan can include them: a plain `terraform destroy`
# fails before deleting anything. This script plans the destroy WITHOUT them (below) and keeps the
# role in AWS.
#
# Both modes first refuse Terraform environment inputs (TF_VAR_*, TF_CLI_ARGS*, TF_WORKSPACE,
# TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG, TF_DATA_DIR) and gitignored override or auto.tfvars files
# under infra/terraform; --execute also refuses Terraform running as ScholarChainReadOnly or the
# deployment role (P12-R4-04, -05, P12-R5-02), before any Terraform call.
#
# List mode (no change to the real state, no AWS write):
#   1. read-only check for resources OUTSIDE Terraform state that would break a destroy (RUNNING
#      executions of the pipeline and batch-task state machines, EMR clusters tagged Project=ScholarChain that are
#      not terminated, RUNNING one-off ECS tasks of the loader, embedding and entity-resolution
#      families): each is listed, and their presence makes list mode exit non-zero;
#   2. terraform plan -destroy against a COPY of the state from which the two read-only role
#      addresses were removed, shown in full; then every resource address that would be destroyed,
#      grouped by type, with the stateful ones marked (S3 buckets and their objects, DynamoDB
#      tables, Neptune, S3 Vectors, Secrets Manager entries, ECR images, log groups, SQS queues and their messages) and the count
#      a human approval record must quote.
#
# Execute mode, in order (each step stops on failure; nothing is changed before step 4):
#   1. checks the approval record (keys below, each exactly once);
#   2. the out-of-state check of list mode; any blocker refuses;
#   3. the destroy plan of list mode (state copy); refuses unless its DESTROY count equals the
#      record's destroy-count, so the human signed this exact list;
#   4. terraform state rm of the two read-only role addresses (state only; the role stays in AWS);
#   5. terraform plan -destroy -out against the real state, shown in full; refuses if it contains
#      the read-only role, or if its destroy list differs from step 3 in count or addresses;
#   6. terraform apply of that destroy plan; prints what is left in state (should be nothing).
# In cleanup mode (course.tfvars cleanup_mode = true) buckets are destroyed with their objects,
# Neptune skips its final snapshot, secrets are deleted without a recovery window and ECR
# repositories are deleted with their images: THIS DESTROYS DATA.
#
# Approval record keys:
#   approval: cleanup
#   environment: course
#   destroy-count: <number of resources list mode printed as DESTROY>
#   data-loss-acknowledged: yes
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

ENVIRONMENT=""
RECORD=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

readonly KEEP_ADDRESSES=(
  "module.foundation.aws_iam_role.readonly"
  "module.foundation.aws_iam_role_policy_attachment.readonly"
)
readonly STATEFUL_TYPES='aws_s3_bucket|aws_dynamodb_table|aws_neptune_cluster|aws_neptune_cluster_instance|aws_s3vectors_vector_bucket|aws_s3vectors_index|aws_secretsmanager_secret|aws_ecr_repository|aws_cloudwatch_log_group|aws_sqs_queue'

step "check inputs"
require_env "$ENVIRONMENT"
require_tools terraform jq aws git # git: require_no_ignored_tf_inputs (P12-R5-03)
ROOT="$(tf_root "$ENVIRONMENT")"
TFVARS="${ROOT}/${ENVIRONMENT}.tfvars"
STATE="${ROOT}/terraform.tfstate"
OUT="${SC_REPO_ROOT}/target/cleanup/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"
# Before any Terraform call (P12-R4-04, -05): no Terraform environment inputs, no gitignored file
# that Terraform loads by itself, and with --execute (which applies the destroy) not the read-only
# or the deployment role.
require_no_tf_env
require_no_ignored_tf_inputs
if ((EXECUTE == 1)); then
  step "check the Terraform identity"
  refuse_terraform_identity "scholarchain-${ENVIRONMENT}-deployer"
fi
mkdir -p "$OUT"
tf_init "$ROOT" "${OUT}/init.log"
IMAGE_TAG="$(tf_output "$ROOT" image_tag | jq -r .)" || die "no image_tag output: nothing is deployed in ${ENVIRONMENT}"
is_sha "$IMAGE_TAG" || die "unexpected image_tag output"
[[ -f "$STATE" ]] || die "no local state at ${STATE}"

if ((EXECUTE == 1)); then
  step "check approval record"
  check_record_file "$RECORD"
  [[ "$(record_value "$SC_RECORD_CANON" approval)" == "cleanup" ]] || die "record lacks 'approval: cleanup'"
  [[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs"
  [[ "$(record_value "$SC_RECORD_CANON" data-loss-acknowledged)" == "yes" ]] || die "record lacks data-loss-acknowledged: yes"
  WANT="$(record_value "$SC_RECORD_CANON" destroy-count)"
  [[ "$WANT" =~ ^[0-9]+$ ]] || die "destroy-count must be a number"
fi

# ------------------------------------------------------------------ resources outside state
# Read-only list/describe calls. A failed call is a refusal: the environment cannot be shown clear.
# each_word <aws text output>: one word per line; the CLI prints "None" for an absent value.
each_word() { printf '%s\n' "$1" | tr -s '[:space:]' '\n' | sed -e '/^$/d' -e '/^None$/d'; }

blocker() { # blocker <what> <id>
  printf 'BLOCKER\t%s\t%s\n' "$1" "$2"
  BLOCKERS=$((BLOCKERS + 1))
}

out_of_state_blockers() {
  local region sm sms cluster families fam ids id project tasks execs
  BLOCKERS=0
  region="$(tf_output "$ROOT" region | jq -r .)" || die "no region output"
  sms="$(tf_output "$ROOT" pipeline_state_machine_arn | jq -r .)" || die "no pipeline_state_machine_arn output"
  # P12-R3-04: a running batch-task execution owns (or is about to start) a one-off task.
  sms="${sms} $(tf_output "$ROOT" batch_task_state_machine_arn | jq -r .)" || die "no batch_task_state_machine_arn output"
  cluster="$(tf_output "$ROOT" ecs_cluster_name | jq -r .)" || die "no ecs_cluster_name output"
  families="$(tf_output "$ROOT" batch_task_definition_arns | jq -r '.[] | sub("^.*:task-definition/"; "") | sub(":[0-9]+$"; "")')" ||
    die "no batch_task_definition_arns output"
  [[ -n "$families" ]] || die "batch_task_definition_arns output is empty"
  echo "---- resources outside Terraform state that block a destroy ----"

  while IFS= read -r sm; do
    execs="$(aws stepfunctions list-executions --region "$region" --state-machine-arn "$sm" --status-filter RUNNING \
      --query 'executions[].executionArn' --output text)" || die "cannot list executions of ${sm##*:} (read-only call failed); refusing"
    while IFS= read -r id; do
      blocker "step-functions execution RUNNING" "$id"
    done < <(each_word "$execs")
  done < <(each_word "$sms")

  ids="$(aws emr list-clusters --region "$region" --active --query 'Clusters[].Id' --output text)" ||
    die "cannot list active EMR clusters (read-only call failed); refusing"
  while IFS= read -r id; do
    project="$(aws emr describe-cluster --region "$region" --cluster-id "$id" \
      --query "Cluster.Tags[?Key=='Project'].Value | [0]" --output text)" || die "cannot describe EMR cluster ${id}; refusing"
    [[ "$project" != "ScholarChain" ]] || blocker "EMR cluster not terminated (Project=ScholarChain)" "$id"
  done < <(each_word "$ids")

  while IFS= read -r fam; do
    tasks="$(aws ecs list-tasks --region "$region" --cluster "$cluster" --family "$fam" --desired-status RUNNING \
      --query 'taskArns' --output text)" || die "cannot list tasks of ${fam} (read-only call failed); refusing"
    while IFS= read -r id; do
      blocker "one-off ECS task RUNNING (${fam})" "$id"
    done < <(each_word "$tasks")
  done < <(each_word "$families")
  echo "blockers: ${BLOCKERS}"
  echo "----------------------------------------------------------------"
}

# ------------------------------------------------------------------ destroy plans
destroy_plan() { # destroy_plan <plan file> <log> [state file]
  local rc state_args=()
  [[ -n "${3:-}" ]] && state_args=("-state=$3")
  set +e
  terraform -chdir="$ROOT" plan -destroy -input=false -lock=false -refresh=true -no-color \
    "-var-file=${TFVARS}" "-var=image_tag=${IMAGE_TAG}" ${state_args[@]+"${state_args[@]}"} "-out=$1" 2>&1 | tee "$2"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "terraform plan -destroy failed (exit ${rc})"
  terraform -chdir="$ROOT" show -json "$1" >"$1.json"
}

list_destroy() { # list_destroy <plan json>: prints the list, sets DESTROY_COUNT and DESTROY_ADDRESSES
  echo "---- resources destroyed by cleanup ----"
  jq -r --arg st "^(${STATEFUL_TYPES})$" '
    .resource_changes[]? | select(.change.actions | index("delete"))
    | "DESTROY\t\(if (.type | test($st)) then "stateful" else "-" end)\t\(.type)\t\(.address)"' "$1" | sort -k3,3 -k4,4
  printf 'KEEP\t-\t%s\t(removed from state before the destroy; stays in AWS)\n' "${KEEP_ADDRESSES[@]}"
  DESTROY_COUNT="$(jq '[.resource_changes[]? | select(.change.actions | index("delete"))] | length' "$1")"
  DESTROY_ADDRESSES="$(jq -r '[.resource_changes[]? | select(.change.actions | index("delete")) | .address] | sort | .[]' "$1")"
  echo "DESTROY count: ${DESTROY_COUNT}"
  echo "----------------------------------------"
}

# Plan the destroy on a copy of the state without the read-only role addresses (prevent_destroy).
# The real state is not touched; the copy is deleted afterwards.
preview_destroy() {
  local copy="${OUT}/preview.tfstate" a
  cp "$STATE" "$copy"
  for a in "${KEEP_ADDRESSES[@]}"; do
    if terraform -chdir="$ROOT" state list "-state=${copy}" 2>/dev/null | grep -qxF "$a"; then
      terraform -chdir="$ROOT" state rm -no-color "-state=${copy}" -backup=- "$a" >/dev/null
    fi
  done
  destroy_plan "${OUT}/preview.destroy.tfplan" "${OUT}/preview.plan.log" "$copy"
  rm -f "$copy"
  list_destroy "${OUT}/preview.destroy.tfplan.json"
}

step "check for resources outside Terraform state (read-only)"
out_of_state_blockers

if ((EXECUTE == 0)); then
  step "list mode: terraform plan -destroy on a state copy (the real state is not changed)"
  preview_destroy
  ((BLOCKERS == 0)) || die "${BLOCKERS} resource(s) outside Terraform state would break the destroy (listed above); stop or wait for them first"
  ok "nothing changed. To tear down, a human writes the approval record with destroy-count: ${DESTROY_COUNT} and runs --execute"
  exit 0
fi

((BLOCKERS == 0)) || die "${BLOCKERS} resource(s) outside Terraform state would break the destroy (listed above); nothing was changed"

step "preview the destroy (state copy) and check it against the record"
preview_destroy
[[ "$DESTROY_COUNT" == "$WANT" ]] ||
  die "the destroy plan has ${DESTROY_COUNT} resources; the record approved ${WANT}; nothing was changed"
PREVIEW_ADDRESSES="$DESTROY_ADDRESSES"

step "remove the hand-made read-only role from state (state only; the role stays in AWS)"
for a in "${KEEP_ADDRESSES[@]}"; do
  if terraform -chdir="$ROOT" state list 2>/dev/null | grep -qxF "$a"; then
    terraform -chdir="$ROOT" state rm -no-color "$a"
  fi
done

step "terraform plan -destroy (execute)"
PLAN="${OUT}/destroy.tfplan"
destroy_plan "$PLAN" "${OUT}/destroy.plan.log"
list_destroy "${PLAN}.json"
if jq -e --arg r "$SC_READONLY_ROLE" '.resource_changes[]? | select(.type == "aws_iam_role" and .change.before.name == $r)' "${PLAN}.json" >/dev/null; then
  die "the destroy plan still contains ${SC_READONLY_ROLE}; refusing"
fi
[[ "$DESTROY_COUNT" == "$WANT" ]] || die "the destroy plan has ${DESTROY_COUNT} resources; the record approved ${WANT}"
[[ "$DESTROY_ADDRESSES" == "$PREVIEW_ADDRESSES" ]] || die "the destroy plan's addresses differ from the previewed list; refusing"

step "terraform apply (destroy plan)"
set +e
terraform -chdir="$ROOT" apply -input=false -no-color "$PLAN" 2>&1 | tee "${OUT}/destroy.apply.log"
rc=${PIPESTATUS[0]}
set -e
((rc == 0)) || die "destroy failed (exit ${rc}); resources may remain: terraform state list"

step "remaining state"
left="$(terraform -chdir="$ROOT" state list 2>/dev/null || true)"
if [[ -n "$left" ]]; then
  echo "$left"
  die "resources remain in state after cleanup (listed above)"
fi
ok "cleanup complete; ScholarChainReadOnly kept"
