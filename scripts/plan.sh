#!/usr/bin/env bash
# plan.sh - non-destructive Terraform plan for one ScholarChain environment (owner: infra-engineer).
#
# Usage:
#   scripts/plan.sh --env course [--image-tag <40-hex sha>] [--bootstrap | --anthropic-secret] [--destroy]
#                   [--review-only] [--var-file <extra tfvars>] [--out-dir <dir>]
#
# Dirty tree (P12-R2-03): a saved plan carries its own copy of the configuration, so a plan made
# from uncommitted files is not the plan of any commit. plan.sh refuses a dirty tree, before any
# AWS or Terraform call, unless --review-only is given. A review-only plan is for reading: it
# records plan_review_only = true in the plan's variables, and deploy.sh refuses such a plan.
# A gitignored file that Terraform loads by itself (*override.tf, *override.tf.json,
# *.auto.tfvars, *.auto.tfvars.json, terraform.tfvars[.json]) anywhere under infra/terraform is
# uncommitted configuration that git status does not show; plan.sh, deploy.sh and rollback.sh
# refuse it the same way (P12-R3-01). The only extra variable file accepted is --var-file
# <path>.local.tfvars, which is named on the command line and recorded in the plan log.
# Terraform environment inputs are refused too, in every mode, because they change a plan without
# any file: TF_VAR_* and TF_CLI_ARGS* (P12-R4-05), and TF_WORKSPACE, TF_CLI_CONFIG_FILE,
# TERRAFORM_CONFIG and TF_DATA_DIR (P12-R5-02). After terraform init, a workspace selected with
# `terraform workspace select` (stored in .terraform/environment) is refused unless it is
# "default" (P12-R6-03). cleanup.sh applies the same checks (P12-R4-04).
#
# What it does, in order (every step prints a "::step::" marker):
#   1. checks tools, the environment name and the caller identity: the plan must be made by the
#      read-only role ScholarChainReadOnly (docs/agent-runs/phase-12/human-gate-aws-profile.md);
#   2. terraform fmt -check -recursive, terraform init -lockfile=readonly (local state; the committed
#      provider lock file is never rewritten), the workspace must be "default" (P12-R6-03),
#      terraform validate;
#   3. terraform plan -input=false -lock=false -refresh=true with the committed <env>.tfvars,
#      image_tag (default: HEAD), saved to a plan file. --bootstrap plans ONLY the two ECR
#      repositories and their lifecycle policies (-target), the first step of the deploy order
#      (item 29: the API starts with api_min_tasks = 1, so its image must exist before the service
#      is created; README "Deploy order"). --anthropic-secret (P16-WO-01c; phase-16 prompt.md D2b)
#      plans ONLY the Anthropic API key entry, -target=module.identity.aws_secretsmanager_secret
#      .this["anthropic"] (lib/common.sh SC_ANTHROPIC_SECRET_ADDR), for the one Phase 16 window in
#      which nothing else is deployed; the plan is refused unless it creates (or updates in place)
#      that one resource, imports nothing and keeps recovery_window_in_days = 0. Its teardown is
#      scripts/cleanup.sh --anthropic-secret. The destroy mode is --destroy. --destroy fails while the hand-made
#      ScholarChainReadOnly role is in state (prevent_destroy, modules/foundation); the teardown
#      preview is scripts/cleanup.sh list mode, which plans without that role;
#   4. prints the FULL plan (terraform show) and keeps it in a log, then prints a summary: counts,
#      resources by type, every delete or replace, every scale-down of the running service, every
#      IAM change (aws_iam_*) and every stateful-resource change (lib/common.sh
#      SC_STATEFUL_TYPES_JSON); the target account (masked to its last 4 digits, taken from the
#      sts ARN of step 1) and Region (the plan's region variable); and the plan file's sha256 and
#      the source commit (image tag), which a human approval record for deploy.sh must quote as
#      plan-sha256 and git-sha;
#   5. writes the plan record <plan base>.plan-record.json (schema plan-record-v1): plan file name
#      and sha256, git-sha, HEAD, tree state, masked account, Region, kind, UTC time, counts
#      (create, update, replace, delete, import), destructive and scale-down counts, the IAM and
#      stateful-resource changes with addresses and actions, and applied: false.
# It never applies, never changes state, and never prints a secret (no secret value exists in the
# configuration). Plan files, plan JSON, plan records and logs go to target/plans/<env>/ (gitignored).
# Exit codes: 0 plan written (nothing applied); 1 refused or failed (the "::fail::" line says why).
#
# Credentials: the caller's standard AWS environment. The approved plan identity is the
# scholarchain-readonly profile's role. If Terraform cannot load that profile directly (the
# provider SDK may not read the profile's source credentials), the human exports the role's session
# into the shell first; see infra/terraform/README.md, "Running a plan".
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

ENVIRONMENT=""
IMAGE_TAG=""
BOOTSTRAP=0
ANTHROPIC_SECRET=0
DESTROY=0
REVIEW_ONLY=0
EXTRA_VAR_FILE=""
OUT_DIR=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --image-tag) IMAGE_TAG="${2:-}"; shift 2 ;;
    --bootstrap) BOOTSTRAP=1; shift ;;
    --anthropic-secret) ANTHROPIC_SECRET=1; shift ;;
    --destroy) DESTROY=1; shift ;;
    --review-only) REVIEW_ONLY=1; shift ;;
    --var-file) EXTRA_VAR_FILE="${2:-}"; shift 2 ;;
    --out-dir) OUT_DIR="${2:-}"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_env "$ENVIRONMENT"
require_tools terraform jq aws git timeout
ROOT="$(tf_root "$ENVIRONMENT")"
TFVARS="${ROOT}/${ENVIRONMENT}.tfvars"
[[ -f "$TFVARS" ]] || die "missing ${TFVARS}"
[[ -n "$IMAGE_TAG" ]] || IMAGE_TAG="$(head_sha)"
is_sha "$IMAGE_TAG" || die "--image-tag must be a 40-character lowercase Git SHA"
if [[ -n "$EXTRA_VAR_FILE" ]]; then
  EXTRA_VAR_FILE="$(resolve_local_var_file "$EXTRA_VAR_FILE")"
fi
((BOOTSTRAP == 0 || DESTROY == 0)) || die "--bootstrap and --destroy cannot be combined"
((ANTHROPIC_SECRET == 0 || BOOTSTRAP == 0)) || die "--anthropic-secret and --bootstrap cannot be combined"
# The teardown of the Anthropic secret is scripts/cleanup.sh --anthropic-secret (list mode, then
# --execute under a signed record), not a destroy plan for deploy.sh.
((ANTHROPIC_SECRET == 0 || DESTROY == 0)) ||
  die "--anthropic-secret and --destroy cannot be combined (the teardown is scripts/cleanup.sh --anthropic-secret)"
[[ -n "$OUT_DIR" ]] || OUT_DIR="${SC_REPO_ROOT}/target/plans/${ENVIRONMENT}"
mkdir -p "$OUT_DIR"
OUT_DIR="$(cd "$OUT_DIR" && pwd -P)"

TREE_STATE="clean"
[[ -z "$(git -C "$SC_REPO_ROOT" status --porcelain --untracked-files=normal)" ]] || TREE_STATE="dirty"
if [[ "$TREE_STATE" == "dirty" ]] && ((REVIEW_ONLY == 0)); then
  git -C "$SC_REPO_ROOT" status --porcelain --untracked-files=normal | head -n 40 >&2
  die "source tree is dirty (above): commit first, or pass --review-only for a plan that can be read but never deployed"
fi
# P12-R3-01: gitignored files that Terraform loads by itself are uncommitted configuration too.
# P12-R4-05: TF_VAR_* and TF_CLI_ARGS* change a plan without any file; refused in every mode.
require_no_tf_env
if ((REVIEW_ONLY == 0)); then
  require_no_ignored_tf_inputs
elif ! (require_no_ignored_tf_inputs) >/dev/null 2>&1; then
  TREE_STATE="${TREE_STATE}, gitignored override or auto.tfvars present"
fi
[[ "$IMAGE_TAG" == "$(head_sha)" ]] || TREE_STATE="${TREE_STATE}, image tag is not HEAD"

KIND="infra"
((BOOTSTRAP == 1)) && KIND="bootstrap"
((ANTHROPIC_SECRET == 1)) && KIND="anthropic-secret"
((DESTROY == 1)) && KIND="destroy"
((REVIEW_ONLY == 1)) && KIND="${KIND}-review"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
BASE="${OUT_DIR}/${ENVIRONMENT}-${IMAGE_TAG:0:12}-${KIND}-${STAMP}"
PLAN_FILE="${BASE}.tfplan"
PLAN_LOG="${BASE}.plan.log"
PLAN_JSON="${BASE}.plan.json"
ok "environment ${ENVIRONMENT}; image tag ${IMAGE_TAG}; kind ${KIND}"

step "check caller identity (read-only plan role)"
require_caller_role "$SC_READONLY_ROLE"

step "terraform fmt -check -recursive"
terraform -chdir="${SC_REPO_ROOT}/infra/terraform" fmt -check -recursive -no-color ||
  die "terraform fmt -check failed (files listed above)"
ok "formatted"

step "terraform init"
tf_init "$ROOT" "${BASE}.init.log"
ok "init (log ${BASE}.init.log)"
require_default_workspace "$ROOT"

step "terraform validate"
terraform -chdir="$ROOT" validate -no-color || die "terraform validate failed"

step "terraform plan (${KIND})"
plan_args=(plan -input=false -lock=false -refresh=true -no-color
  "-var-file=${TFVARS}" "-var=image_tag=${IMAGE_TAG}" "-out=${PLAN_FILE}")
[[ -n "$EXTRA_VAR_FILE" ]] && plan_args+=("-var-file=${EXTRA_VAR_FILE}")
# Bootstrap: only the repositories (and their lifecycle policies), so the image can be pushed
# before any plan creates the API service. -target is meant for exceptional cases; this is one.
((BOOTSTRAP == 1)) && plan_args+=("-target=module.runtime.aws_ecr_repository.this" "-target=module.runtime.aws_ecr_lifecycle_policy.this")
# Anthropic secret (P16-WO-01c, D2b): one -target, the key entry itself. Nothing else is needed: it
# uses the AWS-managed key aws/secretsmanager (no customer KMS key or alias to create), has no
# resource policy and no version (the human puts the value in place after the apply), and its only
# inputs are variables (name_prefix, cleanup_mode). The read-only role's import blocks (main.tf)
# are not targeted, so they are not planned
# (infra/terraform/envs/course/tests/anthropic_secret_target.tftest.hcl).
((ANTHROPIC_SECRET == 1)) && plan_args+=("-target=${SC_ANTHROPIC_SECRET_ADDR}")
((DESTROY == 1)) && plan_args+=(-destroy)
((REVIEW_ONLY == 1)) && plan_args+=("-var=plan_review_only=true")
# The plan output is never hidden: it goes to the terminal and to the log.
set +e
tf_plan_t -chdir="$ROOT" "${plan_args[@]}" 2>&1 | tee "$PLAN_LOG"
rc=${PIPESTATUS[0]}
set -e
((rc == 0)) || die "terraform plan failed (exit ${rc}); full output above and in ${PLAN_LOG}"

step "plan summary"
terraform -chdir="$ROOT" show -json "$PLAN_FILE" >"$PLAN_JSON"
plan_summary "$PLAN_JSON"
plan_scale_down "$PLAN_JSON"
plan_sensitive_changes "$PLAN_JSON"
((ANTHROPIC_SECRET == 0)) || anthropic_secret_plan_check "$PLAN_JSON"
PROTECTED="$(plan_protected_deletes "$PLAN_JSON")"
PLAN_SHA="$(sha256_of "$PLAN_FILE")"
REGION="$(jq -r '.variables.region.value // "unknown"' "$PLAN_JSON")"
echo "plan file  : ${PLAN_FILE}"
echo "plan sha256: ${PLAN_SHA}"
echo "git-sha    : ${IMAGE_TAG} (the source commit an approval record names; tree ${TREE_STATE})"
echo "target     : account ${SC_CALLER_ACCOUNT_MASKED} (masked), Region ${REGION}"
echo "plan log   : ${PLAN_LOG}"
# The plan record (README Phase 13 work order item 3): one JSON file next to the plan with the plan
# file and its checksum, the commit, the target account (masked) and Region, and the summary of
# add/change/destroy, IAM and stateful-resource actions. scripts/archive-evidence.sh gathers it.
jq -n --arg env "$ENVIRONMENT" --arg kind "$KIND" --arg file "$(basename "$PLAN_FILE")" --arg sha "$PLAN_SHA" \
  --arg git "$IMAGE_TAG" --arg head "$(head_sha)" --arg tree "$TREE_STATE" --arg region "$REGION" \
  --arg acct "$SC_CALLER_ACCOUNT_MASKED" --arg role "$SC_READONLY_ROLE" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  --arg log "$(basename "$PLAN_LOG")" --argjson destructive "$SC_PLAN_DESTRUCTIVE" --argjson td "$SC_PLAN_TASKDEF_REPLACEMENTS" \
  --argjson scale "$SC_PLAN_SCALE_DOWN" --argjson protected "$PROTECTED" --argjson st "$SC_STATEFUL_TYPES_JSON" \
  --slurpfile p "$PLAN_JSON" '
  [$p[0].resource_changes[]? | select(.change.actions != ["no-op"] and .change.actions != ["read"])] as $c
  | ($c | map(.change.actions | join(","))) as $a
  | {schema: "plan-record-v1", environment: $env, kind: $kind, planFile: $file, planSha256: $sha, gitSha: $git, headSha: $head,
     tree: $tree, targetAccount: $acct, region: $region, callerRole: $role, createdAt: $at, planLog: $log,
     counts: {create: ($a | map(select(. == "create")) | length), update: ($a | map(select(. == "update")) | length),
              replace: ($a | map(select(. == "delete,create" or . == "create,delete")) | length),
              delete: ($a | map(select(. == "delete")) | length),
              import: ([$p[0].resource_changes[]? | select(.change.importing != null)] | length)},
     destructive: $destructive, taskDefinitionReplacements: $td, scaleDown: $scale, protectedRoleDeletes: $protected,
     iamChanges: [$c[] | select(.type | startswith("aws_iam_")) | {address, type, actions: .change.actions}],
     statefulChanges: [$c[] | select(.type as $t | $st | index($t) != null) | {address, type, actions: .change.actions}],
     applied: false}' >"${BASE}.plan-record.json"
echo "plan record: ${BASE}.plan-record.json"
if ((DESTROY == 0 && SC_PLAN_DESTRUCTIVE > 0)); then
  note "this plan deletes or replaces ${SC_PLAN_DESTRUCTIVE} resource(s) (task-definition replacements not counted); deploy.sh requires 'allow-destructive: yes' in the approval record"
fi
if ((DESTROY == 0 && PROTECTED > 0)); then
  note "this plan deletes or replaces the hand-made ${SC_READONLY_ROLE} role; deploy.sh refuses it under any record"
fi
if ((ANTHROPIC_SECRET == 1)); then
  note "anthropic-secret plan: deploy.sh applies it with no image, no push and no smoke test; the human then puts the key in place outside Terraform; the teardown is scripts/cleanup.sh --env ${ENVIRONMENT} --anthropic-secret"
fi
if ((REVIEW_ONLY == 1)); then
  note "REVIEW-ONLY plan (tree ${TREE_STATE}; plan_review_only = true): it can be read, and deploy.sh refuses it"
elif [[ "$TREE_STATE" != "clean" ]]; then
  note "tree ${TREE_STATE}: the record's git-sha must equal the image tag, and deploy.sh refuses HEAD if it differs from that commit outside docs/agent-runs/"
fi
if ((SC_PLAN_SCALE_DOWN > 0)); then
  note "this plan lowers the running service's capacity; deploy.sh requires 'allow-scale-down: yes' (check api_min_tasks and api_max_tasks)"
fi
ok "plan written; nothing was applied"
