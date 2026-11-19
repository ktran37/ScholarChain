#!/usr/bin/env bash
# stage1-apply.sh - Stage 1 (BONUS-EMU-WO-01 item 4). THE HUMAN RUNS THIS (rail R7); no agent does.
#
# Applies the project's real Terraform modules, through experiments/aws-emulator/terraform/, to a
# running AWS Emulator, then writes a per-resource inventory: CREATED, FAILED (raw error, HTTP
# status, error code) or NOT ATTEMPTED.
#
#   experiments/aws-emulator/bin/stage1-apply.sh [--step-timeout-seconds 600] [--only <step>]
#
# Why an ordered, module-by-module apply (README.md, "Stage 1 design"): the emulator is expected
# to lack some services (Neptune, CloudFront, ECS behaviour, ...). One plain `terraform apply`
# would (a) stop the whole plan at the first plan-time data-source error (for example the
# CloudFront managed cache policy read in modules/runtime) and (b) report only what failed, not
# what was never tried. So each step plans and applies one module (-target), in dependency order,
# with its own saved plan and its own raw logs; a step that fails does not stop the next one.
# Terraform pulls a step's dependencies into its plan, so a resource whose dependency failed is
# retried there and stays NOT ATTEMPTED if it cannot be reached. A last untargeted step ("all")
# plans and applies whatever is left. modules/runtime is split into "runtime-core" (everything
# except CloudFront) and "runtime" (the rest), so a CloudFront gap does not hide ECR, ECS, IAM and
# the ALB.
#
# Rails: R1 (provider block, preflight), R2 (preflight sourced first), R3 (state and .terraform/
# under target/aws-emulator/<UTC>/; terraform init -lockfile=readonly with the course lock file),
# R4 (dummy secret values, redacted raw output), R5 (no AWS call: the provider's account check and
# every endpoint point at the emulator), R6 (README start command), R7 (the human runs this).
#
# Network: `terraform init` downloads hashicorp/aws 6.73.0 from registry.terraform.io (about 700 MB
# unpacked) unless it is already in the human's plugin cache. That is the only internet access.
#
# Raw results: experiments/aws-emulator/results/<UTC>/stage1/ (never edited afterwards):
#   provenance.json preflight.json tool-versions.txt prefix-list-probe.{json,err}
#   init.{log,err} NN-<step>.plan.jsonl NN-<step>.plan.json NN-<step>.apply.jsonl steps.tsv
#   state.json state-list.txt outputs.json secrets-placeholder.tsv inventory.tsv
#   inventory-summary.json counters.json SHA256SUMS
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"

STEP_TIMEOUT=600
ONLY=""
usage() {
  sed -n '2,12p' "${BASH_SOURCE[0]}"
  exit 2
}
while [[ $# -gt 0 ]]; do
  case "$1" in
    --step-timeout-seconds) emu_need_value "$@"; STEP_TIMEOUT="$2"; shift 2 ;;
    --only) emu_need_value "$@"; ONLY="$2"; shift 2 ;;
    -h | --help) usage ;;
    *) emu_usage_error "unknown argument $1" ;;
  esac
done
emu_is_uint "$STEP_TIMEOUT" && ((STEP_TIMEOUT >= 60 && STEP_TIMEOUT <= 3600)) ||
  emu_usage_error "--step-timeout-seconds must be a whole number 60..3600"

# Ordered steps: "<name> <targets...>" (targets separated by spaces; "-" means no target).
STEPS=(
  "foundation module.foundation"
  "data-lake module.data_lake"
  "dynamodb module.dynamodb"
  "vectors module.vectors"
  "network module.network"
  "neptune module.neptune"
  "runtime-core module.runtime.aws_ecr_repository.this module.runtime.aws_ecr_lifecycle_policy.this module.runtime.aws_cloudwatch_log_group.this module.runtime.aws_iam_role.execution module.runtime.aws_iam_role_policy.execution module.runtime.aws_iam_role.task module.runtime.aws_iam_role_policy.task module.runtime.aws_ecs_cluster.this module.runtime.aws_ecs_cluster_capacity_providers.this module.runtime.aws_ecs_task_definition.services module.runtime.aws_ecs_task_definition.batch module.runtime.aws_lb.this module.runtime.aws_lb_target_group.services module.runtime.aws_lb_listener.http module.runtime.aws_ecs_service.services module.runtime.aws_appautoscaling_target.services module.runtime.aws_appautoscaling_policy.requests"
  "runtime module.runtime"
  "embedding-worker module.embedding_worker"
  "batch-runner module.batch_runner"
  "workflow module.workflow"
  "identity module.identity"
  "observability module.observability"
  "all -"
)
if [[ -n "$ONLY" ]]; then
  found=""
  for s in "${STEPS[@]}"; do [[ "${s%% *}" == "$ONLY" ]] && found="$s"; done
  [[ -n "$found" ]] || emu_usage_error "--only must name a step: $(for s in "${STEPS[@]}"; do printf '%s ' "${s%% *}"; done)"
  STEPS=("$found")
fi

emu_require_tools terraform aws jq curl timeout git

# Rail R2: nothing below runs unless the preflight passes.
# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RUN_UTC="${EMU_RUN_UTC:-$(emu_utc_compact)}"
export EMU_RUN_UTC="$RUN_UTC"
RES="$(emu_results_dir stage1)" || exit 2
STATE_DIR="${EMU_TARGET_ROOT}/${RUN_UTC}"
mkdir -p "$STATE_DIR"
TF_ROOT="${EMU_HOME}/terraform"

export TF_DATA_DIR="${STATE_DIR}/.terraform"
export TF_IN_AUTOMATION=1 TF_INPUT=0 CHECKPOINT_DISABLE=1
unset TF_LOG TF_LOG_PATH TF_CLI_ARGS TF_CLI_ARGS_plan TF_CLI_ARGS_apply TF_CLI_ARGS_init

emu_say "Stage 1: results ${RES#"${EMU_REPO_ROOT}/"}; state ${STATE_DIR#"${EMU_REPO_ROOT}/"}"
emu_write_provenance "$RES" stage1
emu_preflight_record "$RES/preflight.json"
{
  terraform version
  aws --version 2>&1
  jq --version
  printf 'step timeout %s s\n' "$STEP_TIMEOUT"
} 2>&1 | emu_redact >"$RES/tool-versions.txt"

# ---------------------------------------------------------------- CloudFront prefix list (D3)
PL_MODE="lookup"
if emu_run "$RES/prefix-list-probe.json" "$RES/prefix-list-probe.err" \
  aws ec2 describe-managed-prefix-lists --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json \
  --filters Name=prefix-list-name,Values=com.amazonaws.global.cloudfront.origin-facing; then
  n="$(jq '.PrefixLists | length' "$RES/prefix-list-probe.json" 2>/dev/null || echo 0)"
  [[ "$n" -ge 1 ]] || PL_MODE="standin"
else
  PL_MODE="standin"
fi
emu_say "CloudFront origin-facing prefix list in the emulator: mode ${PL_MODE} (lookup = the module's data source; standin = labelled emulator-only list)"

jq -n --arg ep "$EMU_ENDPOINT" --arg region "$EMU_REGION" --arg pl "$PL_MODE" \
  '{emulator_endpoint: $ep, region: $region, cloudfront_prefix_list_mode: $pl}' >"$STATE_DIR/emulator.tfvars.json"
cp "$STATE_DIR/emulator.tfvars.json" "$RES/emulator.tfvars.json"

# ---------------------------------------------------------------- init (downloads the provider)
emu_say "terraform init (lock file read-only; may download hashicorp/aws 6.73.0)"
if ! emu_run "$RES/init.log" "$RES/init.err" \
  terraform -chdir="$TF_ROOT" init -input=false -no-color -lockfile=readonly \
  -backend-config="path=${STATE_DIR}/terraform.tfstate"; then
  emu_write_counters "$RES"
  emu_write_checksums "$RES"
  emu_fail "terraform init failed; see ${RES#"${EMU_REPO_ROOT}/"}/init.err (nothing was planned)"
fi

# ---------------------------------------------------------------- ordered steps
printf 'step\tname\ttargets\tplan_exit\tapply_exit\tstarted_utc\tended_utc\n' >"$RES/steps.tsv"
i=0
for s in "${STEPS[@]}"; do
  i=$((i + 1))
  name="${s%% *}"
  targets="${s#* }"
  nn="$(printf '%02d' "$i")"
  tflags=()
  if [[ "$targets" != "-" ]]; then
    for t in $targets; do tflags+=("-target=$t"); done
  fi
  started="$(emu_utc)"
  emu_say "step ${nn} ${name}: plan"
  plan_file="${STATE_DIR}/${nn}-${name}.tfplan"
  emu_run "$RES/${nn}-${name}.plan.jsonl" "$RES/${nn}-${name}.plan.err" \
    timeout --signal INT --kill-after 60 "$STEP_TIMEOUT" \
    terraform -chdir="$TF_ROOT" plan -input=false -json -var-file="$STATE_DIR/emulator.tfvars.json" \
    -out="$plan_file" ${tflags[@]+"${tflags[@]}"}
  prc=$?
  arc="-"
  if [[ $prc -eq 0 ]]; then
    emu_run "$RES/${nn}-${name}.plan.json" "$RES/${nn}-${name}.show.err" \
      terraform -chdir="$TF_ROOT" show -json "$plan_file" || true
    emu_say "step ${nn} ${name}: apply the saved plan"
    emu_run "$RES/${nn}-${name}.apply.jsonl" "$RES/${nn}-${name}.apply.err" \
      timeout --signal INT --kill-after 60 "$STEP_TIMEOUT" \
      terraform -chdir="$TF_ROOT" apply -input=false -json "$plan_file"
    arc=$?
  fi
  ended="$(emu_utc)"
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$nn" "$name" "$targets" "$prc" "$arc" "$started" "$ended" >>"$RES/steps.tsv"
  emu_say "step ${nn} ${name}: plan exit ${prc}, apply exit ${arc} (124 = step timeout)"
  # Show this step's error summaries on the terminal (the raw stream is in the files).
  for f in "$RES/${nn}-${name}.plan.jsonl" "$RES/${nn}-${name}.apply.jsonl"; do
    [[ -s "$f" ]] || continue
    jq -r 'select(.type == "diagnostic" and .diagnostic.severity == "error")
      | "    ERROR " + (.diagnostic.address // "-") + ": " + (.diagnostic.summary | .[0:220])' "$f" 2>/dev/null | head -20
  done
done

# ---------------------------------------------------------------- final state and outputs
emu_run "$RES/state.json" "$RES/state.err" terraform -chdir="$TF_ROOT" show -json || true
emu_run "$RES/state-list.txt" "$RES/state-list.err" terraform -chdir="$TF_ROOT" state list || true
emu_run "$RES/outputs.json" "$RES/outputs.err" terraform -chdir="$TF_ROOT" output -json || true

# ---------------------------------------------------------------- rail R4: dummy secret values
# modules/identity creates secret METADATA only. In the emulator each existing secret gets a
# generated dummy value (never a real token or key); the value itself is not recorded.
printf 'secret_arn\tput_exit\terror_code\n' >"$RES/secrets-placeholder.tsv"
for arn in $(jq -r '.secret_arns.value // {} | .[]' "$RES/outputs.json" 2>/dev/null); do
  dummy="emulator-placeholder-$(emu_rand_hex 12)"
  emu_run "$STATE_DIR/put-secret.out" "$STATE_DIR/put-secret.err" \
    aws secretsmanager put-secret-value --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" \
    --secret-id "$arn" --secret-string "$dummy" --output json
  rc=$?
  dummy=""
  printf '%s\t%s\t%s\n' "$arn" "$rc" "$(emu_error_code "$STATE_DIR/put-secret.err")" >>"$RES/secrets-placeholder.tsv"
  rm -f "$STATE_DIR/put-secret.out" "$STATE_DIR/put-secret.err"
done

# ---------------------------------------------------------------- inventory
"${BIN}/stage1-inventory.sh" "$RES" || emu_warn "the inventory step failed; the raw files are kept"
emu_write_counters "$RES"
emu_write_checksums "$RES"
emu_say "Stage 1 done. Inventory: ${RES#"${EMU_REPO_ROOT}/"}/inventory.tsv"
jq -r '.byStatus | to_entries[] | "  \(.key): \(.value)"' "$RES/inventory-summary.json" 2>/dev/null || true
q="$(jq -r '.embedding_queue_url.value // empty' "$RES/outputs.json" 2>/dev/null)"
if [[ -n "$q" ]]; then
  emu_say "Stage 3 inputs: export EMU_RUN_UTC=${RUN_UTC}; queue $(jq -r '.embedding_queue_url.value' "$RES/outputs.json"), DLQ $(jq -r '.embedding_dlq_url.value // "-"' "$RES/outputs.json")"
fi
exit 0
