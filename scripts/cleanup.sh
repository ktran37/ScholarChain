#!/usr/bin/env bash
# cleanup.sh - explicit course-environment teardown (owner: infra-engineer). HUMAN INVOCATION ONLY:
# agents never run --execute (and the guard denies agents terraform apply and destroy).
#
# Usage:
#   scripts/cleanup.sh --env course                       # list mode (default): read-only
#   scripts/cleanup.sh --env course --execute \
#     --approval-record docs/agent-runs/<phase>/human-gate-cleanup-<...>.md
#   scripts/cleanup.sh --env course --anthropic-secret    # targeted list mode (P16-WO-01c)
#   scripts/cleanup.sh --env course --anthropic-secret --execute \
#     --approval-record docs/agent-runs/<phase>/human-gate-cleanup-<...>.md
#
# Targeted teardown of the Anthropic secret (--anthropic-secret; P16-WO-01c, phase-16 prompt.md
# D2b). For the one Phase 16 window in which only that entry was applied (plan.sh
# --anthropic-secret). It refuses unless the state holds exactly
# module.identity.aws_secretsmanager_secret.this["anthropic"] (lib/common.sh
# SC_ANTHROPIC_SECRET_ADDR) and nothing else; a state holding anything else is the full cleanup's
# (without --anthropic-secret). An empty state is "nothing to do" (exit 0, nothing changed), so a
# rerun after a finished teardown is harmless. ScholarChainReadOnly is not in that state (the
# targeted plan never imports it), so no state rm is made and the role stays in AWS untouched.
#   List mode: prints the preserve list (the local state file, this run's logs), then
#   `terraform plan -destroy -target=<that address>` (shown in full; no apply), the DESTROY line
#   and its count (1), and the entry's recovery window, which must be 0 days.
#   --execute: the record must say approval: cleanup, environment, destroy-count: 1,
#   data-loss-acknowledged: yes and scope: anthropic-secret (a full-cleanup record, which has no
#   scope line, is refused here, and a record with a scope line is refused by the full cleanup);
#   then the same targeted destroy plan, saved and checked (exactly that address, delete only,
#   recovery_window_in_days = 0, not the read-only role), applied, and the state must be empty
#   afterwards. The secret is encrypted with the AWS-managed key aws/secretsmanager: no customer
#   KMS key exists, so there is no KMS pending-deletion window (AWS-managed keys are never
#   scheduled for deletion). With recovery_window_in_days = 0 (course.tfvars cleanup_mode = true)
#   the provider deletes the entry with ForceDeleteWithoutRecovery: no recovery window, the stored
#   key cannot be restored, and the name can be created again. THIS DESTROYS THE STORED KEY.
#   No S3, EMR, ECS or Step Functions call is made in this mode (none of them exists).
#
# The hand-made ScholarChainReadOnly role and its policy attachment carry prevent_destroy in
# Terraform (modules/foundation), so no destroy plan can include them: a plain `terraform destroy`
# fails before deleting anything. This script plans the destroy WITHOUT them (below) and keeps the
# role in AWS.
#
# Both modes first refuse Terraform environment inputs (TF_VAR_*, TF_CLI_ARGS*, TF_WORKSPACE,
# TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG, TF_DATA_DIR) and gitignored override or auto.tfvars files
# under infra/terraform; --execute also refuses Terraform running as ScholarChainReadOnly or the
# deployment role (P12-R4-04, -05, P12-R5-02), before any Terraform call. After terraform init the
# selected workspace must be "default" (P12-R6-03).
#
# KEPT (the preserve list, decision D7). Both modes print it as "PRESERVE" lines before any plan
# and before anything is removed:
#   1. the local Terraform state infra/terraform/envs/<env>/terraform.tfstate and Terraform's own
#      terraform.tfstate.backup: never deleted, moved or edited by this script except through
#      Terraform itself (state rm of the read-only role addresses, KEEP_ADDRESSES: the role, its
#      attachment and its inline policy; then the destroy plan's apply); after
#      cleanup the file still exists and holds no resources;
#   2. the reports bucket evidence prefix s3://<reports bucket>/evidence/ (where evidence archives
#      are uploaded): --execute downloads every object under it to
#      target/cleanup/<run>/preserved/evidence/ and checks the object count BEFORE any state change;
#      a failed or incomplete download refuses, and nothing is changed;
#   3. the final log exports s3://<reports bucket>/log-exports/ (CloudWatch log and metric exports
#      the human places there before teardown): downloaded and counted the same way, to
#      target/cleanup/<run>/preserved/log-exports/;
#   4. this run's own logs and plans under target/cleanup/<run>/ (init, plan and apply logs, the
#      destroy list);
#   5. the hand-made ScholarChainReadOnly role and its policy attachment, in AWS (removed from
#      state only).
# This script removes none of items 1 to 4 locally. The S3 objects of items 2 and 3 are destroyed
# in AWS with their bucket (cleanup_mode force_destroy): the local copies are what is kept. List
# mode only counts those objects (read-only list calls) and downloads nothing.
#
# REMOVED by --execute: every resource in the Terraform state except the read-only role addresses,
# exactly the DESTROY lines that list mode prints (count and addresses must match the record and
# the preview), with the data in them (see "THIS DESTROYS DATA" below).
#
# List mode (no change to the real state, no AWS write):
#   1. prints the preserve list (above), with the object count under each of the two S3 prefixes;
#   2. read-only check for resources OUTSIDE Terraform state that would break a destroy (RUNNING
#      executions of the pipeline and batch-task state machines, EMR clusters tagged Project=ScholarChain that are
#      not terminated, RUNNING one-off ECS tasks of the loader, embedding and entity-resolution
#      families): each is listed, and their presence makes list mode exit non-zero;
#   3. terraform plan -destroy against a COPY of the state from which the read-only role
#      addresses were removed (checked by a fresh state list of the copy: none is left and every
#      other address is unchanged, else it refuses before the plan, P14-WO-09), shown in full; then
#      every resource address that would be destroyed,
#      grouped by type, with the stateful ones marked (S3 buckets and their objects, DynamoDB
#      tables, Neptune, S3 Vectors, Secrets Manager entries, ECR images, log groups, SQS queues and their messages) and the count
#      a human approval record must quote.
#
# Execute mode, in order (each step stops on failure; nothing is changed before step 5):
#   1. checks the approval record (keys below, each exactly once);
#   2. the preserve list and the out-of-state check of list mode; any blocker refuses;
#   3. the destroy plan of list mode (state copy); refuses unless its DESTROY count equals the
#      record's destroy-count, so the human signed this exact list;
#   4. downloads preserve items 2 and 3 and checks their object counts;
#   5. terraform state rm of the read-only role addresses (state only; the role stays in AWS),
#      checked like the copy in list mode; a failed check refuses before the destroy plan;
#   6. terraform plan -destroy -out against the real state, shown in full; refuses if it contains
#      the read-only role, or if its destroy list differs from step 3 in count or addresses;
#   7. applies that destroy plan; prints what is left in state (should be nothing) and the
#      preserved paths.
# A failure from step 5 on leaves the read-only role out of the real state (state only; it stays
# in AWS); a failed apply may have destroyed part of the list. Every such failure message names
# infra/terraform/README.md, section "Teardown recovery", which says what to do (P14-WO-09a).
# The destroy plans (preview and real) are refused when they delete or replace a role named
# ScholarChainReadOnly or an attachment to it, matched by value (lib/common.sh
# plan_protected_deletes), so a role under another address is caught too.
# In cleanup mode (course.tfvars cleanup_mode = true) buckets are destroyed with their objects,
# Neptune skips its final snapshot, secrets are deleted without a recovery window and ECR
# repositories are deleted with their images: THIS DESTROYS DATA.
#
# Approval record keys (the Phase 12 confirmation mechanism, unchanged):
#   approval: cleanup
#   environment: course
#   destroy-count: <number of resources list mode printed as DESTROY>
#   data-loss-acknowledged: yes
#
# Timeouts: each AWS CLI call 120 s, each S3 prefix download 1800 s, each terraform plan 1800 s,
# each with KILL 30 s after the TERM; the apply is not interrupted (lib/common.sh). No call is
# retried. Object counts leave out keys ending in "/" (folder markers, which never become a
# downloaded file) and handle keys with spaces (P13-R1-09).
# Exit codes: 0 list mode without blockers, or cleanup complete; 1 refused or failed (the
# "::fail::" line says why, and whether anything was changed).
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

ENVIRONMENT=""
RECORD=""
EXECUTE=0
ANTHROPIC_SECRET=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --anthropic-secret) ANTHROPIC_SECRET=1; shift ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

# P15-WO-06: the role's inline policy ScholarChainPlanReadS3Vectors (modules/foundation, Phase 14
# follow-up) is kept with the role. remove_keep_addresses removes only the addresses the state
# holds, so a state from before this change (two addresses) is handled the same way.
readonly KEEP_ADDRESSES=(
  "module.foundation.aws_iam_role.readonly"
  "module.foundation.aws_iam_role_policy_attachment.readonly"
  "module.foundation.aws_iam_role_policy.readonly_s3vectors"
)
# Preserve items 2 and 3: prefixes of the reports bucket, downloaded before any state change.
readonly PRESERVE_PREFIXES=("evidence/" "log-exports/")
readonly SC_S3_COPY_TIMEOUT=1800
readonly RECOVERY='see infra/terraform/README.md, section "Teardown recovery"'
# The note every failure after the real state rm (execute step 5) and before the apply carries.
readonly ROLE_OUT_OF_STATE="the read-only role addresses are now OUT of the real state (state only; the role stays in AWS); nothing was destroyed; rerun --execute with the same record, or if the teardown is abandoned terraform import both role addresses (${RECOVERY})"
readonly STATEFUL_TYPES='aws_s3_bucket|aws_dynamodb_table|aws_neptune_cluster|aws_neptune_cluster_instance|aws_s3vectors_vector_bucket|aws_s3vectors_index|aws_secretsmanager_secret|aws_ecr_repository|aws_cloudwatch_log_group|aws_sqs_queue'

step "check inputs"
require_env "$ENVIRONMENT"
require_tools terraform jq aws git timeout # git: require_no_ignored_tf_inputs (P12-R5-03)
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
require_default_workspace "$ROOT"

# refuse_full <message> (P16-WO-01c review finding 4): the full cleanup's refusal when an output
# it needs is missing. A targeted apply (plan.sh --anthropic-secret) writes only the outputs that
# depend on variables or on that entry (region, image_tag, secret_arns, ...), so the full cleanup
# on such a state stops at the first missing output (bucket_names), before any change; this names
# the right command then. The state list goes to a file, never into a pipe (P14-WO-09).
refuse_full() {
  local list="${OUT}/full-cleanup-state.txt"
  if terraform -chdir="$ROOT" state list >"$list" 2>/dev/null && [[ "$(cat "$list")" == "$SC_ANTHROPIC_SECRET_ADDR" ]]; then
    die "the state holds only ${SC_ANTHROPIC_SECRET_ADDR}; the full cleanup does not remove it ($1); nothing was changed; run scripts/cleanup.sh --env ${ENVIRONMENT} --anthropic-secret"
  fi
  die "$1"
}

# ------------------------------------------------------------------ targeted: the Anthropic secret
# P16-WO-01c (see the header). Every step stops on failure; nothing is changed before the apply.
# Defined here, called below once the shared helpers (state_addresses, refuse_protected) exist.
anthropic_secret_cleanup() {
  local state_now plan="${OUT}/anthropic-secret.destroy.tfplan" rc tag n addrs window
  [[ -f "$STATE" ]] || die "no local state at ${STATE}"
  if ((EXECUTE == 1)); then
    step "check approval record (scope: anthropic-secret)"
    check_record_file "$RECORD"
    [[ "$(record_value "$SC_RECORD_CANON" approval)" == "cleanup" ]] || die "record lacks 'approval: cleanup'"
    [[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs"
    [[ "$(record_value "$SC_RECORD_CANON" scope)" == "anthropic-secret" ]] ||
      die "record scope is not anthropic-secret (a full-cleanup record cannot remove the Anthropic secret alone)"
    [[ "$(record_value "$SC_RECORD_CANON" data-loss-acknowledged)" == "yes" ]] || die "record lacks data-loss-acknowledged: yes"
    [[ "$(record_value "$SC_RECORD_CANON" destroy-count)" == 1 ]] || die "record destroy-count must be 1 for --anthropic-secret"
  fi

  step "preserve list"
  echo "---- preserve list: kept by cleanup; this script never removes these ----"
  printf 'PRESERVE\tlocal-state\t%s (and terraform.tfstate.backup): never deleted; holds no resources after cleanup\n' "${STATE#"${SC_REPO_ROOT}/"}"
  printf 'PRESERVE\trun-logs\t%s/ (init, plan and apply logs, the destroy list)\n' "${OUT#"${SC_REPO_ROOT}/"}"
  printf 'PRESERVE\tiam-role\t%s (in AWS; not in this state, not touched)\n' "$SC_READONLY_ROLE"
  echo "--------------------------------------------------------------------------"

  step "check the state holds only the Anthropic secret"
  state_addresses "${OUT}/state-before.txt" "" "nothing was changed"
  state_now="$(cat "${OUT}/state-before.txt")"
  if [[ -z "$state_now" ]]; then
    ok "the state holds no resources: nothing to do (nothing was changed)"
    exit 0
  fi
  if [[ "$state_now" != "$SC_ANTHROPIC_SECRET_ADDR" ]]; then
    sed 's/^/  /' "${OUT}/state-before.txt" >&2
    die "the state holds resources other than ${SC_ANTHROPIC_SECRET_ADDR} (above); --anthropic-secret removes that entry only; use the full cleanup (without --anthropic-secret); nothing was changed"
  fi
  ok "the state holds ${SC_ANTHROPIC_SECRET_ADDR} only"

  step "terraform plan -destroy -target (the Anthropic secret only)"
  # image_tag is a required variable; a destroy of this entry does not read it (HEAD is passed).
  tag="$(head_sha)"
  set +e
  tf_plan_t -chdir="$ROOT" plan -destroy -input=false -lock=false -refresh=true -no-color \
    "-var-file=${TFVARS}" "-var=image_tag=${tag}" "-target=${SC_ANTHROPIC_SECRET_ADDR}" "-out=${plan}" 2>&1 | tee "${OUT}/anthropic-secret.plan.log"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "terraform plan -destroy failed (exit ${rc}); nothing was changed"
  terraform -chdir="$ROOT" show -json "$plan" >"${plan}.json" || die "terraform show -json of the destroy plan failed; nothing was changed"
  echo "---- resources destroyed by cleanup --anthropic-secret ----"
  jq -r --arg st "^(${STATEFUL_TYPES})$" '.resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"])
    | "\(if .change.actions == ["delete"] then "DESTROY" else "UNEXPECTED(\(.change.actions | join(",")))" end)\t\(if (.type | test($st)) then "stateful" else "-" end)\t\(.type)\t\(.address)"' "${plan}.json"
  n="$(jq '[.resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"])] | length' "${plan}.json")"
  addrs="$(jq -r '[.resource_changes[]? | select(.change.actions == ["delete"]) | .address] | .[]' "${plan}.json")"
  echo "DESTROY count: ${n}"
  echo "-----------------------------------------------------------"
  [[ "$n" == 1 && "$addrs" == "$SC_ANTHROPIC_SECRET_ADDR" ]] ||
    die "the targeted destroy plan changes ${n} resource(s), not exactly the delete of ${SC_ANTHROPIC_SECRET_ADDR}; nothing was changed"
  refuse_protected "${plan}.json" "nothing was changed"
  window="$(jq -r --arg a "$SC_ANTHROPIC_SECRET_ADDR" '.resource_changes[] | select(.address == $a) | .change.before.recovery_window_in_days | tostring' "${plan}.json")"
  [[ "$window" == 0 ]] ||
    die "the Anthropic secret has recovery_window_in_days = ${window}, not 0: the delete would schedule it for deletion with a ${window}-day window; plan and apply cleanup_mode = true first (plan.sh --anthropic-secret); nothing was changed"
  echo "recovery window: 0 days (ForceDeleteWithoutRecovery; the stored key cannot be restored); KMS: AWS-managed key aws/secretsmanager (no pending-deletion window)"

  if ((EXECUTE == 0)); then
    ok "nothing changed. To remove it, a human writes the approval record with destroy-count: 1 and scope: anthropic-secret and runs --anthropic-secret --execute"
    exit 0
  fi

  step "terraform apply (targeted destroy plan)"
  set +e
  terraform -chdir="$ROOT" apply -input=false -no-color "$plan" 2>&1 | tee "${OUT}/anthropic-secret.apply.log"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "destroy of ${SC_ANTHROPIC_SECRET_ADDR} failed (exit ${rc}); check terraform state list and rerun with the same record; ${RECOVERY}"

  step "remaining state"
  state_addresses "${OUT}/remaining.state.txt" "" "the destroy plan was applied; whether the entry remains is unknown; ${RECOVERY}"
  if [[ -s "${OUT}/remaining.state.txt" ]]; then
    cat "${OUT}/remaining.state.txt"
    die "resources remain in state after cleanup --anthropic-secret (listed above); ${RECOVERY}"
  fi
  [[ -f "$STATE" ]] || die "the local state file ${STATE} is missing after the destroy (preserve item 1)"
  echo "preserved: ${STATE#"${SC_REPO_ROOT}/"} (no resources), ${OUT#"${SC_REPO_ROOT}/"}/"
  ok "cleanup --anthropic-secret complete: state empty; ScholarChainReadOnly untouched"
  exit 0
}

IMAGE_TAG=""
if ((ANTHROPIC_SECRET == 0)); then
  IMAGE_TAG="$(tf_output "$ROOT" image_tag | jq -r .)" || refuse_full "no image_tag output: nothing is deployed in ${ENVIRONMENT}"
  is_sha "$IMAGE_TAG" || die "unexpected image_tag output"
  [[ -f "$STATE" ]] || die "no local state at ${STATE}"
fi

if ((EXECUTE == 1 && ANTHROPIC_SECRET == 0)); then
  step "check approval record"
  check_record_file "$RECORD"
  # P16-WO-01c: a record with a scope line (scope: anthropic-secret) approves the targeted
  # teardown only, never the full one.
  if grep -qE '^scope:' "$SC_RECORD_CANON"; then
    die "record has a scope line ($(record_value "$SC_RECORD_CANON" scope)); it approves a targeted teardown (--anthropic-secret), not the full cleanup"
  fi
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
    execs="$(aws_t stepfunctions list-executions --region "$region" --state-machine-arn "$sm" --status-filter RUNNING \
      --query 'executions[].executionArn' --output text)" || die "cannot list executions of ${sm##*:} (read-only call failed); refusing"
    while IFS= read -r id; do
      blocker "step-functions execution RUNNING" "$id"
    done < <(each_word "$execs")
  done < <(each_word "$sms")

  ids="$(aws_t emr list-clusters --region "$region" --active --query 'Clusters[].Id' --output text)" ||
    die "cannot list active EMR clusters (read-only call failed); refusing"
  while IFS= read -r id; do
    project="$(aws_t emr describe-cluster --region "$region" --cluster-id "$id" \
      --query "Cluster.Tags[?Key=='Project'].Value | [0]" --output text)" || die "cannot describe EMR cluster ${id}; refusing"
    [[ "$project" != "ScholarChain" ]] || blocker "EMR cluster not terminated (Project=ScholarChain)" "$id"
  done < <(each_word "$ids")

  while IFS= read -r fam; do
    tasks="$(aws_t ecs list-tasks --region "$region" --cluster "$cluster" --family "$fam" --desired-status RUNNING \
      --query 'taskArns' --output text)" || die "cannot list tasks of ${fam} (read-only call failed); refusing"
    while IFS= read -r id; do
      blocker "one-off ECS task RUNNING (${fam})" "$id"
    done < <(each_word "$tasks")
  done < <(each_word "$families")
  echo "blockers: ${BLOCKERS}"
  echo "----------------------------------------------------------------"
}

# ------------------------------------------------------------------ destroy plans
destroy_plan() { # destroy_plan <plan file> <log> <state file or ""> <note for a failure>
  local rc state_args=()
  [[ -n "${3:-}" ]] && state_args=("-state=$3")
  set +e
  tf_plan_t -chdir="$ROOT" plan -destroy -input=false -lock=false -refresh=true -no-color \
    "-var-file=${TFVARS}" "-var=image_tag=${IMAGE_TAG}" ${state_args[@]+"${state_args[@]}"} "-out=$1" 2>&1 | tee "$2"
  rc=${PIPESTATUS[0]}
  set -e
  ((rc == 0)) || die "terraform plan -destroy failed (exit ${rc}); $4"
  terraform -chdir="$ROOT" show -json "$1" >"$1.json" || die "terraform show -json of the destroy plan failed; $4"
}

# refuse_protected <plan json> <note>: dies when the plan deletes or replaces a role named
# ScholarChainReadOnly or an attachment to it, matched by value (lib/common.sh), so a role or an
# attachment under an address other than KEEP_ADDRESSES is refused too (P14-WO-09a).
refuse_protected() {
  local n
  n="$(plan_protected_deletes "$1")" || die "cannot read the destroy plan $1; $2"
  [[ "$n" == 0 ]] ||
    die "the destroy plan deletes or replaces the hand-made ${SC_READONLY_ROLE} role, its policy attachment or its inline policy (${n} entries, matched by value); refusing; $2"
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

# ------------------------------------------------------------------ state rm of the read-only role
# state_addresses <out file> <state file or ""> <note>: the whole `terraform state list` of the
# real state (or of the given state file) into <out file>, sorted; dies when Terraform fails, with
# <note> saying what has changed so far. The list is never
# piped into `grep -q`: grep exits at the first match, Terraform then dies of SIGPIPE (exit 141),
# and under pipefail the address read as absent, so the state rm was skipped and the live destroy
# plan hit prevent_destroy (P14-WO-09; reproduced with Terraform 1.16.5 on a state copy).
state_addresses() {
  local rc args=() what="the real state"
  if [[ -n "${2:-}" ]]; then
    args=("-state=$2")
    what="the state copy"
  fi
  set +e
  terraform -chdir="$ROOT" state list ${args[@]+"${args[@]}"} >"$1.raw" 2>"$1.err"
  rc=$?
  set -e
  if ((rc != 0)); then
    cat "$1.err" >&2
    die "terraform state list of ${what} failed (exit ${rc}); $3"
  fi
  LC_ALL=C sort "$1.raw" >"$1"
  rm -f "$1.raw" "$1.err"
}

# remove_keep_addresses <label> [state file]: removes the KEEP_ADDRESSES that the real state (or
# the given state file, the preview copy) holds, in one state rm (state only; the role stays in
# AWS), then checks with a fresh state list that none of them is left and that every other address
# is unchanged; dies otherwise, before any plan. A rerun after the role is already out of state
# removes nothing and passes the same check ("removed now: 0"). For the copy, the backup
# Terraform writes goes to <copy>.backup; preview_destroy deletes it, and any other
# <copy>*.backup, with the copy (`-backup=-` is not honoured by `state rm` on 1.16.5: it still
# wrote <copy>.<timestamp>.backup). Lists and the state rm output are kept in the run directory:
# <label>.state-before.txt, <label>.state-after.txt, <label>.state-rm.log. Each failure message
# says what has changed so far (P14-WO-09a).
remove_keep_addresses() {
  local label="$1" state="${2:-}" before after expected log a rc present=() args=() what
  local n_before n_rm n_after n_still n_more
  before="${OUT}/${label}.state-before.txt"
  after="${OUT}/${label}.state-after.txt"
  expected="${OUT}/${label}.state-expected.txt"
  log="${OUT}/${label}.state-rm.log"
  if [[ -n "$state" ]]; then
    what="the state copy"
    args=("-state=${state}" "-backup=${state}.backup")
    n_before="the real state was not changed"
    n_rm="$n_before" n_after="$n_before" n_still="$n_before" n_more="$n_before"
  else
    what="the real state"
    n_before="the real state was not changed; nothing was destroyed"
    n_rm="the real state may have lost the read-only role addresses (state only; the role stays in AWS; see ${log#"${SC_REPO_ROOT}/"}); nothing was destroyed; ${RECOVERY}"
    n_after="the state rm reported success, so the read-only role addresses may already be OUT of the real state (state only; the role stays in AWS); nothing was destroyed; rerun --execute with the same record, or ${RECOVERY}"
    n_still="the real state may still have changed (compare ${before#"${SC_REPO_ROOT}/"} with ${after#"${SC_REPO_ROOT}/"}); nothing was destroyed; ${RECOVERY}"
    n_more="the real state LOST MORE than the read-only role addresses (the lines marked '<' above are gone from it); nothing was destroyed; do not rerun: restore the lost addresses first (${RECOVERY})"
  fi
  state_addresses "$before" "$state" "$n_before"
  for a in "${KEEP_ADDRESSES[@]}"; do
    if grep -qxF -- "$a" "$before"; then present+=("$a"); fi
  done
  if ((${#present[@]} > 0)); then
    set +e
    terraform -chdir="$ROOT" state rm -no-color ${args[@]+"${args[@]}"} "${present[@]}" >"$log" 2>&1
    rc=$?
    set -e
    cat "$log"
    ((rc == 0)) || die "terraform state rm of the read-only role from ${what} failed (exit ${rc}); ${n_rm}"
  fi
  state_addresses "$after" "$state" "$n_after"
  for a in "${KEEP_ADDRESSES[@]}"; do
    if grep -qxF -- "$a" "$after"; then
      die "terraform state rm reported success but ${a} is still in ${what}; refusing before any plan; ${n_still}"
    fi
  done
  printf '%s\n' "${KEEP_ADDRESSES[@]}" >"${OUT}/keep-addresses.txt"
  grep -vxF -f "${OUT}/keep-addresses.txt" "$before" >"$expected" || [[ $? == 1 ]] ||
    die "cannot compute the expected address list of ${what}; ${n_still}"
  if ! cmp -s "$expected" "$after"; then
    diff "$expected" "$after" >&2 || true
    die "${what} changed beyond the ${#KEEP_ADDRESSES[@]} read-only role address(es) (diff above: < expected, > found); refusing before any plan; ${n_more}"
  fi
  ok "${what} no longer holds the ${#KEEP_ADDRESSES[@]} read-only role address(es); its other $(wc -l <"$after" | tr -d ' ') address(es) are unchanged (removed now: ${#present[@]})"
}

# Plan the destroy on a copy of the state without the read-only role addresses (prevent_destroy).
# The real state is not touched. At the end of the preview the copy and every backup Terraform
# wrote next to it (<copy>*.backup, whatever the name: <copy>.backup or <copy>.<timestamp>.backup)
# are deleted, and the run directory is checked to hold no preview.tfstate* file (P14-WO-09a).
# When a step fails they are kept, for diagnosis (under the gitignored target/; a human deletes
# them).
preview_destroy() {
  local copy="${OUT}/preview.tfstate" left
  cp "$STATE" "$copy"
  remove_keep_addresses preview "$copy"
  destroy_plan "${OUT}/preview.destroy.tfplan" "${OUT}/preview.plan.log" "$copy" "the real state was not changed"
  rm -f -- "$copy" "$copy"*.backup
  left="$(find "$OUT" -maxdepth 1 -name 'preview.tfstate*')"
  [[ -z "$left" ]] || die "state copies or backups are left in the run directory: ${left}; the real state was not changed"
  list_destroy "${OUT}/preview.destroy.tfplan.json"
  refuse_protected "${OUT}/preview.destroy.tfplan.json" "the real state was not changed"
}

# P16-WO-01c: the targeted teardown ends here (it exits); it reads no output and lists no S3 prefix.
((ANTHROPIC_SECRET == 0)) || anthropic_secret_cleanup

# ------------------------------------------------------------------ preserve list (decision D7)
REGION="$(tf_output "$ROOT" region | jq -r .)" || refuse_full "no region output"
REPORTS_BUCKET="$(tf_output "$ROOT" bucket_names | jq -r '.reports // empty')" || refuse_full "no bucket_names output"
[[ -n "$REPORTS_BUCKET" ]] || die "the bucket_names output has no reports bucket"
PRESERVED_DIR="${OUT}/preserved"

# prefix_count <prefix>: the number of objects under s3://<reports bucket>/<prefix> (read-only
# ListObjectsV2; the CLI follows the pages and returns one JSON list of keys, or null when there
# are none). Keys ending in "/" are zero-byte folder markers (a console "Create folder"): a local
# path ending in "/" cannot be a regular file, so the download never yields a file for them (it
# makes a directory or skips the key); they are left out here, and preserve_prefixes counts
# regular files only (P13-R1-09). A key may hold spaces: JSON keeps it whole. Runs in a command
# substitution, so a failed call exits that subshell non-zero and every caller refuses on it
# (`|| exit 1`; the reason is printed).
prefix_count() {
  local keys n
  keys="$(aws_t s3api list-objects-v2 --region "$REGION" --bucket "$REPORTS_BUCKET" --prefix "$1" \
    --query 'Contents[].Key' --output json)" || die "cannot list s3://${REPORTS_BUCKET}/${1} (read-only call failed); refusing"
  n="$(jq -r 'if . == null then 0 elif type == "array" and all(.[]; type == "string")
    then [.[] | select(endswith("/") | not)] | length else error("not a key list") end' <<<"$keys" 2>/dev/null)" ||
    die "the listing of s3://${REPORTS_BUCKET}/${1} is not a JSON list of keys; refusing"
  [[ "$n" =~ ^[0-9]+$ ]] || die "the listing of s3://${REPORTS_BUCKET}/${1} gave no object count; refusing"
  printf '%s\n' "$n"
}

# file_count <dir>: the number of regular files under <dir> (NUL-separated, so a name with a space
# or a newline counts once).
file_count() { find "$1" -type f -print0 | tr -dc '\000' | wc -c | tr -d ' '; }

print_preserve_list() {
  local p n
  echo "---- preserve list: kept by cleanup; this script never removes these ----"
  printf 'PRESERVE\tlocal-state\t%s (and terraform.tfstate.backup): never deleted; holds no resources after cleanup\n' "${STATE#"${SC_REPO_ROOT}/"}"
  for p in "${PRESERVE_PREFIXES[@]}"; do
    n="$(prefix_count "$p")" || exit 1
    printf 'PRESERVE\ts3-prefix\ts3://%s/%s (%s object(s)) -> %s/%s (downloaded and counted by --execute before any state change)\n' \
      "$REPORTS_BUCKET" "$p" "$n" "${PRESERVED_DIR#"${SC_REPO_ROOT}/"}" "${p%/}"
  done
  printf 'PRESERVE\trun-logs\t%s/ (init, plan and apply logs, the destroy list)\n' "${OUT#"${SC_REPO_ROOT}/"}"
  printf 'PRESERVE\tiam-role\t%s (in AWS; removed from state only)\n' "${KEEP_ADDRESSES[@]}"
  echo "--------------------------------------------------------------------------"
}

# preserve_prefixes: downloads preserve items 2 and 3 and checks that every listed object arrived.
# Read-only on AWS (ListObjectsV2, GetObject); writes only under target/cleanup/<run>/preserved/.
preserve_prefixes() {
  local p want got dest rc
  for p in "${PRESERVE_PREFIXES[@]}"; do
    dest="${PRESERVED_DIR}/${p%/}"
    mkdir -p "$dest"
    want="$(prefix_count "$p")" || exit 1
    if ((want > 0)); then
      set +e
      timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$SC_S3_COPY_TIMEOUT" aws s3 cp --region "$REGION" --recursive --only-show-errors \
        "s3://${REPORTS_BUCKET}/${p}" "${dest}/" >"${OUT}/preserve-${p%/}.log" 2>&1
      rc=$?
      set -e
      ((rc == 0)) || {
        cat "${OUT}/preserve-${p%/}.log" >&2
        die "download of s3://${REPORTS_BUCKET}/${p} failed (exit ${rc}); nothing was changed"
      }
    fi
    got="$(file_count "$dest")"
    [[ "$got" == "$want" ]] ||
      die "s3://${REPORTS_BUCKET}/${p} lists ${want} object(s) but ${got} file(s) are in ${dest}; nothing was changed"
    ok "preserved s3://${REPORTS_BUCKET}/${p}: ${got} object(s) in ${dest#"${SC_REPO_ROOT}/"}"
  done
}

step "preserve list (decision D7)"
print_preserve_list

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

step "preserve the evidence and log-export prefixes (downloaded before any state change)"
preserve_prefixes

step "remove the hand-made read-only role from state (state only; the role stays in AWS)"
remove_keep_addresses execute

step "terraform plan -destroy (execute)"
PLAN="${OUT}/destroy.tfplan"
destroy_plan "$PLAN" "${OUT}/destroy.plan.log" "" "$ROLE_OUT_OF_STATE"
list_destroy "${PLAN}.json"
refuse_protected "${PLAN}.json" "$ROLE_OUT_OF_STATE"
[[ "$DESTROY_COUNT" == "$WANT" ]] || die "the destroy plan has ${DESTROY_COUNT} resources; the record approved ${WANT}; ${ROLE_OUT_OF_STATE}"
[[ "$DESTROY_ADDRESSES" == "$PREVIEW_ADDRESSES" ]] || die "the destroy plan's addresses differ from the previewed list; refusing; ${ROLE_OUT_OF_STATE}"

step "terraform apply (destroy plan)"
set +e
terraform -chdir="$ROOT" apply -input=false -no-color "$PLAN" 2>&1 | tee "${OUT}/destroy.apply.log"
rc=${PIPESTATUS[0]}
set -e
((rc == 0)) || die "destroy failed (exit ${rc}); the destroy may be PARTLY APPLIED: some resources may be destroyed and others remain (terraform state list); the read-only role is out of state (it stays in AWS); a rerun with this record is expected to refuse; ${RECOVERY}"

step "remaining state"
state_addresses "${OUT}/remaining.state.txt" "" "the destroy plan was applied; whether resources remain is unknown; ${RECOVERY}"
if [[ -s "${OUT}/remaining.state.txt" ]]; then
  cat "${OUT}/remaining.state.txt"
  die "resources remain in state after cleanup (listed above); ${RECOVERY}"
fi
[[ -f "$STATE" ]] || die "the local state file ${STATE} is missing after the destroy (preserve item 1)"
echo "preserved: ${STATE#"${SC_REPO_ROOT}/"} (no resources), ${PRESERVED_DIR#"${SC_REPO_ROOT}/"}/, ${OUT#"${SC_REPO_ROOT}/"}/"
ok "cleanup complete; ScholarChainReadOnly kept"
