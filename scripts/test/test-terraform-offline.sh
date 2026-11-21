#!/usr/bin/env bash
# Offline Terraform tests (P12-WO-02b; items 23, 24, 27, 28, 29, 30): `terraform test` with a mock
# AWS provider (`mock_provider "aws"` in each *.tftest.hcl, plans only; no credentials, no AWS
# call, no state). It copies infra/terraform to a temporary directory and initialises each tested
# directory from the provider binary that `terraform init` already installed in envs/course
# (-plugin-dir; no registry download), so nothing is written under infra/.
#
# Tested directories: envs/course (root plan: variable validations, operations env, envName;
# tests/deployment_env.tftest.hcl applies to the mock provider and checks every task's environment,
# P13B-R2-01),
# modules/identity (the deployment role), modules/observability (events pattern, task counts),
# modules/runtime, modules/dynamodb (the tables; P15-WO-10 EvidenceLookup), modules/embedding-worker,
# modules/batch-runner (the batch-task state machine,
# P12-R3-04), modules/workflow (EMR capacity modes, snapshot rule, client heap; P15-WO-06).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
PLUGINS="${ROOT}/infra/terraform/envs/course/.terraform/providers"
[[ -d "${PLUGINS}/registry.terraform.io/hashicorp/aws" ]] || {
  echo "FAIL: no local provider at ${PLUGINS}; run terraform init in infra/terraform/envs/course first (plan.sh does)" >&2
  exit 1
}
command -v terraform >/dev/null || { echo "FAIL: terraform not found" >&2; exit 1; }

# P15-WO-21a: the local embedding model ID that modules/runtime gives the roles without a Voyage key
# must be rag's EmbeddingModels.LocalHashId (read only; the Terraform tests pin the Terraform side).
EM_SCALA="${ROOT}/modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala"
EM_TF="${ROOT}/infra/terraform/modules/runtime/main.tf"
em_scala="$(sed -n 's/^ *val LocalHashId: String = "\([^"]*\)".*/\1/p' "$EM_SCALA" 2>/dev/null || true)"
em_tf="$(sed -n 's/^ *local_embedding_model *= *"\([^"]*\)".*/\1/p' "$EM_TF" 2>/dev/null || true)"
if [[ -z "$em_scala" || "$em_scala" != "$em_tf" ]]; then
  echo "FAIL: modules/runtime local_embedding_model (${em_tf:-missing}) differs from rag EmbeddingModels.LocalHashId (${em_scala:-missing})" >&2
  exit 1
fi
echo "modules/runtime local_embedding_model = rag EmbeddingModels.LocalHashId (${em_scala})"

T="$(cd "$(mktemp -d)" && pwd -P)"
trap 'rm -rf "$T"' EXIT
mkdir -p "${T}/tf"
(cd "${ROOT}/infra/terraform" && tar --exclude .terraform --exclude .terraform.lock.hcl --exclude 'terraform.tfstate*' -cf - .) | (cd "${T}/tf" && tar -xf -)

PASS=0
run_dir() { # run_dir <dir relative to infra/terraform> [terraform test args...]
  local d="$1" out
  shift
  out="${T}/$(echo "$d" | tr / _).log"
  terraform -chdir="${T}/tf/${d}" init -input=false -no-color -backend=false "-plugin-dir=${PLUGINS}" >"${out}.init" 2>&1 ||
    { cat "${out}.init" >&2; echo "FAIL: init ${d}" >&2; exit 1; }
  if ! terraform -chdir="${T}/tf/${d}" test -no-color "$@" >"$out" 2>&1; then
    cat "$out" >&2
    echo "FAIL: terraform test in ${d}" >&2
    exit 1
  fi
  grep -E '^  run "' "$out" | sed "s#^#${d}: #"
  local n
  n="$(sed -n 's/^Success! \([0-9]*\) passed, 0 failed\.$/\1/p' "$out")"
  [[ -n "$n" ]] || { cat "$out" >&2; echo "FAIL: no success line in ${d}" >&2; exit 1; }
  PASS=$((PASS + n))
}

run_dir envs/course -var-file=course.tfvars

# P12-R4-01: the rollback plan fixture is what this configuration really plans for an image_tag
# change. tests/image_tag_change.tftest.hcl applies tag A to the mock provider, plans tag A again
# (the no-drift plan, which must be empty; P12-R6-02) and plans tag B;
# its plan (the "test_plan" message of `terraform test -json -verbose`), normalized by
# normalize-plan-changes.jq, must equal scripts/test/fixtures/rollback-image-tag-plan.json, which
# test-rollback.sh feeds to rollback.sh. SC_REGENERATE_ROLLBACK_FIXTURE=1 rewrites the fixture
# (review the diff before committing it).
FIXTURE="${ROOT}/scripts/test/fixtures/rollback-image-tag-plan.json"
terraform -chdir="${T}/tf/envs/course" test -json -verbose -var-file=course.tfvars -filter=tests/image_tag_change.tftest.hcl \
  >"${T}/image-tag.json" 2>&1 || { tail -n 40 "${T}/image-tag.json" >&2; echo "FAIL: image_tag_change test" >&2; exit 1; }
jq -s --arg run rollback_plan_to_revision_b -f "${ROOT}/scripts/test/normalize-plan-changes.jq" "${T}/image-tag.json" >"${T}/image-tag-plan.json" ||
  { echo "FAIL: cannot normalize the image_tag_change plan" >&2; exit 1; }
# P12-R6-02: after the apply at revision A, a plan at revision A again (the no-drift plan that
# rollback.sh makes first) must change nothing: no create, update, delete, replace or import.
jq -s --arg run no_drift_plan_at_revision_a -f "${ROOT}/scripts/test/normalize-plan-changes.jq" "${T}/image-tag.json" >"${T}/no-drift-plan.json" ||
  { echo "FAIL: no plan for run no_drift_plan_at_revision_a in tests/image_tag_change.tftest.hcl" >&2; exit 1; }
if [[ "$(jq length "${T}/no-drift-plan.json")" != 0 ]]; then
  jq -r '.[] | "  \(.change.actions | join(","))\t\(.address)"' "${T}/no-drift-plan.json" >&2
  echo "FAIL: the no-drift plan (revision A again after the apply of revision A) changes resources (above); every rollback would be refused" >&2
  exit 1
fi
echo "envs/course: the no-drift plan (revision A planned again after its apply) changes nothing (P12-R6-02)"
[[ "$(jq length "${T}/image-tag-plan.json")" -gt 0 ]] || { echo "FAIL: the image_tag_change test produced no plan" >&2; exit 1; }
if [[ "${SC_REGENERATE_ROLLBACK_FIXTURE:-0}" == 1 ]]; then
  cp "${T}/image-tag-plan.json" "$FIXTURE"
  echo "fixture rewritten: ${FIXTURE}"
fi
if ! diff <(jq -r '.[] | "\(.change.actions | join(","))\t\(.address)"' "$FIXTURE") \
  <(jq -r '.[] | "\(.change.actions | join(","))\t\(.address)"' "${T}/image-tag-plan.json") >&2 ||
  ! cmp -s "$FIXTURE" "${T}/image-tag-plan.json"; then
  echo "FAIL: an image_tag change plans something other than scripts/test/fixtures/rollback-image-tag-plan.json (above: < fixture, > now)" >&2
  exit 1
fi
echo "envs/course: image_tag change plans exactly the $(jq length "$FIXTURE") changes of the rollback fixture:"
jq -r '.[] | "  \(.change.actions | join(","))\t\(.address)"' "$FIXTURE"
run_dir modules/runtime
run_dir modules/dynamodb
run_dir modules/embedding-worker
run_dir modules/batch-runner
run_dir modules/identity
run_dir modules/observability
run_dir modules/workflow
echo "PASS: ${PASS} terraform test runs (mock provider: plans, plus one apply to the mock provider in image_tag_change and one in deployment_env; no AWS call)"
