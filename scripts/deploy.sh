#!/usr/bin/env bash
# deploy.sh - apply ONE reviewed plan file and verify the deployed revision (owner: infra-engineer;
# executed only by a human or by deploy-engineer under a human approval record; agents never run
# --execute).
#
# Usage:
#   scripts/deploy.sh --env course --plan-file target/plans/course/<...>.tfplan \
#     --approval-record docs/agent-runs/<phase>/human-gate-deploy-<...>.md \
#     [--push-image [--package-manifest target/package/<git-sha>/manifest.json]] [--skip-smoke]
#     [--smoke-question <q> [--smoke-year-from <y> --smoke-year-to <y>] [--smoke-topic <t>]... | --smoke-no-topic]
#     [--deployer-profile <AWS CLI profile>] [--report-dir <dir>] [--execute]
#
# Smoke question (Phase 14 follow-up): --smoke-question, --smoke-year-from, --smoke-year-to,
# --smoke-topic (repeatable) and --smoke-no-topic are passed to smoke-test.sh as --question,
# --year-from, --year-to, --topic and --no-topic (its defaults apply to what is not given). They
# are checked here with smoke-test.sh's own rules BEFORE any build, push or apply (a test ties the
# rules), so a bad value never fails only after the apply. deployment.json records them.
#
# Without --execute it is a dry run: every local check below runs, the full plan is shown and the
# actions are printed; nothing is built, pushed or applied, and no AWS call is made.
#
# The approval record binds the SOURCE commit the plan was made from (git-sha), not HEAD: a
# commit cannot contain its own hash, and the record quotes the sha256 of a plan made at that
# commit, so the human commits the record after running plan.sh. HEAD must be git-sha itself or a
# descendant whose only changes are under docs/agent-runs/ (lib/common.sh require_source_sha).
# Workflow: plan.sh at commit C -> human writes the record (git-sha: C, plan-sha256) and commits it
# (HEAD becomes C+1) -> deploy.sh --execute at C+1. The image is built from the HEAD tree, which
# equals C outside docs/agent-runs/, and is tagged C.
#
# Deploy order (item 29: the API service starts with api_min_tasks = 1, so its image must exist in
# ECR before the service is created or updated):
#   a. bootstrap plan (plan.sh --bootstrap): only the ECR repositories and their lifecycle
#      policies. deploy.sh applies it like any plan; no image, no service, no smoke test.
#   b. full plan (plan.sh): before applying, deploy.sh pushes the two images (--push-image) or
#      checks that <services repository>:<git-sha> and <batch repository>:<git-sha> already exist,
#      and refuses otherwise (the batch task definitions and the embedding worker run the batch
#      image, P13B-B7). The repository URLs come from the reviewed plan's planned outputs; if the
#      repositories are not in state the full plan cannot name them and deploy.sh refuses ("apply
#      the bootstrap plan first").
#   Anthropic secret only (P16-WO-01c; phase-16 prompt.md D2b): a plan from plan.sh
#   --anthropic-secret, recognised by its content (lib/common.sh plan_kind: every change is
#   module.identity.aws_secretsmanager_secret.this["anthropic"]). deploy.sh applies it like the
#   bootstrap plan: no image, no push, no revision check, no smoke test (--push-image and the
#   --smoke-* options are refused), under the same record checks as every plan (git-sha,
#   plan-sha256, allow-destructive, allow-scale-down, cost bounds). It also refuses the plan
#   unless it creates or updates that one resource only, imports nothing and keeps
#   recovery_window_in_days = 0 (lib/common.sh anthropic_secret_plan_check). The key VALUE is put
#   in place afterwards by the human (put-secret-value from a local file), never by this script.
#
# With --execute, in order:
#   1. refuses a dirty source tree or a gitignored Terraform override or auto.tfvars file under
#      infra/terraform (P12-R3-01), or any TF_VAR_* / TF_CLI_ARGS* environment variable
#      (P12-R4-05), or TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG or TF_DATA_DIR
#      (P12-R5-02); after terraform init, refuses a selected workspace other than "default"
#      (P12-R6-03); after the dry-run exit, refuses Terraform running as
#      ScholarChainReadOnly or the deployment role (P12-R3-09, before any push); requires the approval record (format below) to match the
#      environment, the source commit (git-sha, as above) and the sha256 of the plan file;
#   2. shows the FULL plan (terraform show) and its summary; refuses a plan with deletes or
#      replacements unless the record says allow-destructive: yes (replacements of ECS task
#      definitions, which every new image tag makes, are listed but not counted, P12-R5-06; every
#      other delete or replace, and a task definition deleted without a replacement, counts);
#      refuses ANY plan that deletes
#      or replaces the hand-made ScholarChainReadOnly role (no record can allow it); refuses a
#      plan that lowers a running service's autoscaling min/max capacity or desired count unless
#      the record says allow-scale-down: yes; refuses a plan whose image_tag is not git-sha;
#   3. full plan only: --push-image pushes <services repository>:<git-sha> and
#      <batch repository>:<git-sha> (P13B-B7); a tag that already exists in its repository is not
#      pushed again (tags are immutable), and when both exist nothing is built. The images come from
#      scripts/package.sh, the one build path (decision D4; both from the same services jar):
#      deploy.sh runs `scripts/package.sh --source-sha <git-sha> --platform <the plan's CPU
#      architecture>`, or, with --package-manifest, reuses a package that package.sh built earlier.
#      Either way the manifest must be manifestVersion 2 (it records both images), say dirty:
#      false, its tag and commit and both image tags must be git-sha (any "-dirty" tag is
#      refused), both image platforms must be the plan's, its jars must match its SHA256SUMS, each
#      local image ID must equal the manifest's, and each image's own labels must say
#      org.scholarchain.dirty=false and org.opencontainers.image.revision=<git-sha> (P13-R1-11);
#      then each local image is tagged <its repository>:<git-sha> and pushed. Then, with or without
#      --push-image, both images must exist in ECR (read-only describe-images) before the apply;
#   4. terraform apply <plan file> (the reviewed plan, nothing else; output shown in full);
#   5. full plan only: waits for ECS services-stable, then verifies the deployed revision: the
#      service's task definition is the one Terraform created and its image tag is git-sha, and
#      every running task runs that task definition; for the API service and then the graph
#      retrieval service (P10-LATE-01b; Terraform outputs graph_service_name and
#      graph_task_definition_arn), each checked the same way;
#   6. full plan only: runs scripts/smoke-test.sh through the CloudFront URL (unless --skip-smoke;
#      the smoke test reads the API token from Secrets Manager itself, item 21);
#   7. writes deployment.json (environment, plan kind, source SHA, HEAD, plan sha256, task
#      definition, the graph task definition graphTaskDefinition, the services and batch image digests, record path, and, when a package was
#      checked, the package manifest path and the two local image IDs) to the report directory.
#
# Timeouts: each AWS CLI call 120 s, `aws ecs wait services-stable` 1200 s, docker login 120 s,
# docker push 1800 s, package.sh's own sbt and docker build bounds, each with KILL 30 s after the
# TERM; the apply is not interrupted (lib/common.sh). No call is retried.
# Exit codes: 0 dry run passed, or deployment recorded; 1 refused or failed (the "::fail::" line
# says why).
#
# Credentials (human decision P12-R2-01, option b; README "Deployment role"):
#   - human's own credentials (the caller's environment): terraform init, show, apply and output,
#     i.e. every infrastructure, task-definition and service change;
#   - deployment role, through --deployer-profile <AWS CLI profile> (optional; without it these
#     calls also use the caller's environment): `aws ecr describe-images` (both repositories),
#     `aws ecr get-login-password` + `docker push` (both images), `aws ecs wait services-stable`, `describe-services`,
#     `describe-task-definition`, `list-tasks`, `describe-tasks`, and the smoke test's
#     `secretsmanager get-secret-value`. The profile is passed only to those AWS CLI calls (never
#     exported), so Terraform never runs under the deployment role, which cannot apply anything.
#
# A plan from plan.sh --review-only (made from a dirty tree; plan variable plan_review_only=true)
# is refused (P12-R2-03).
#
# Approval record (human-written; this script never writes it): a git-tracked, unmodified
# docs/agent-runs/**/human-gate*.md file with these key: value lines, each exactly once:
#   approval: deploy
#   environment: course
#   git-sha: <40-hex commit the plan was made from (plan.sh prints it as the image tag)>
#   plan-sha256: <sha256 printed by plan.sh>
#   allow-destructive: no            (yes only after reviewing every delete/replace other than
#                                     a task-definition replacement)
#   allow-scale-down: no             (yes only to lower a running service's capacity on purpose)
#   estimated-cost-usd: <n>
#   max-cost-usd: <n>                (estimated-cost-usd must not exceed it)
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

ENVIRONMENT=""
PLAN_FILE=""
RECORD=""
PUSH_IMAGE=0
PACKAGE_MANIFEST=""
SKIP_SMOKE=0
SMOKE_ARGS=()
SMOKE_QUESTION=""
SMOKE_QUESTION_COUNT=0
SMOKE_YEAR_FROM=""
SMOKE_YEAR_TO=""
SMOKE_TOPICS=()
SMOKE_NO_TOPIC=0
smoke_value() { [[ $# -ge 2 && -n "$2" ]] || die "$1 needs a non-empty value"; }
DEPLOYER_PROFILE=""
REPORT_DIR=""
EXECUTE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --plan-file) PLAN_FILE="${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --push-image) PUSH_IMAGE=1; shift ;;
    --package-manifest) PACKAGE_MANIFEST="${2:-}"; shift 2 ;;
    --skip-smoke) SKIP_SMOKE=1; shift ;;
    --smoke-question) smoke_value "$@"; SMOKE_ARGS+=(--question "$2"); SMOKE_QUESTION="$2"; SMOKE_QUESTION_COUNT=$((SMOKE_QUESTION_COUNT + 1)); shift 2 ;;
    --smoke-year-from) smoke_value "$@"; SMOKE_ARGS+=(--year-from "$2"); SMOKE_YEAR_FROM="$2"; shift 2 ;;
    --smoke-year-to) smoke_value "$@"; SMOKE_ARGS+=(--year-to "$2"); SMOKE_YEAR_TO="$2"; shift 2 ;;
    --smoke-topic) smoke_value "$@"; SMOKE_ARGS+=(--topic "$2"); SMOKE_TOPICS+=("$2"); shift 2 ;;
    --smoke-no-topic) SMOKE_ARGS+=(--no-topic); SMOKE_NO_TOPIC=1; shift ;;
    --deployer-profile) DEPLOYER_PROFILE="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_env "$ENVIRONMENT"
[[ -z "$DEPLOYER_PROFILE" ]] || set_deployer_profile "$DEPLOYER_PROFILE"
# Smoke options: smoke-test.sh's rules (question 1..500 characters, years 1900..2099 in order,
# topics 1..100 of [A-Za-z0-9 ._-]), checked before anything is built, pushed or applied.
if ((${#SMOKE_ARGS[@]} > 0)); then
  ((SKIP_SMOKE == 0)) || die "--smoke-* options and --skip-smoke exclude each other"
  ((SMOKE_QUESTION_COUNT == 0)) || ((${#SMOKE_QUESTION} >= 1 && ${#SMOKE_QUESTION} <= 500)) || die "--smoke-question must be 1..500 characters"
  ((SMOKE_QUESTION_COUNT <= 1)) || die "--smoke-question may be given once"
  for y in "$SMOKE_YEAR_FROM" "$SMOKE_YEAR_TO"; do
    [[ -z "$y" || "$y" =~ ^(19|20)[0-9]{2}$ ]] || die "--smoke-year-from and --smoke-year-to must be years 1900..2099"
  done
  # smoke-test.sh defaults the other year (2015..2026); both or neither keeps the range explicit.
  [[ -n "$SMOKE_YEAR_FROM" || -z "$SMOKE_YEAR_TO" ]] && [[ -n "$SMOKE_YEAR_TO" || -z "$SMOKE_YEAR_FROM" ]] ||
    die "--smoke-year-from and --smoke-year-to go together"
  [[ -z "$SMOKE_YEAR_FROM" || -z "$SMOKE_YEAR_TO" ]] || ((SMOKE_YEAR_FROM <= SMOKE_YEAR_TO)) ||
    die "--smoke-year-from ${SMOKE_YEAR_FROM} is after --smoke-year-to ${SMOKE_YEAR_TO}"
  smoke_topic_re='^[A-Za-z0-9 ._-]{1,100}$'
  for t in ${SMOKE_TOPICS[@]+"${SMOKE_TOPICS[@]}"}; do
    [[ "$t" =~ $smoke_topic_re ]] || die "--smoke-topic must be 1..100 of [A-Za-z0-9 ._-]"
  done
  ((SMOKE_NO_TOPIC == 0 || ${#SMOKE_TOPICS[@]} == 0)) || die "--smoke-topic and --smoke-no-topic exclude each other"
  ok "smoke options: ${SMOKE_ARGS[*]}"
fi
require_tools terraform jq git
ROOT="$(tf_root "$ENVIRONMENT")"
[[ -n "$PLAN_FILE" && -f "$PLAN_FILE" ]] || die "--plan-file is required and must exist"
PLAN_FILE="$(cd "$(dirname "$PLAN_FILE")" && pwd -P)/$(basename "$PLAN_FILE")"
HEAD="$(head_sha)"
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/deployments/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"

step "check source tree"
require_clean_tree
require_no_ignored_tf_inputs
require_no_tf_env

step "check approval record"
check_record_file "$RECORD"
[[ "$(record_value "$SC_RECORD_CANON" approval)" == "deploy" ]] || die "record lacks 'approval: deploy'"
[[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs from --env"
require_source_sha "$(record_value "$SC_RECORD_CANON" git-sha)"
SOURCE_SHA="$SC_SOURCE_SHA"
PLAN_SHA="$(sha256_of "$PLAN_FILE")"
[[ "$(record_value "$SC_RECORD_CANON" plan-sha256)" == "$PLAN_SHA" ]] ||
  die "record plan-sha256 differs from the plan file (${PLAN_SHA}); the reviewed plan is not this file"
ALLOW_DESTRUCTIVE="$(record_value "$SC_RECORD_CANON" allow-destructive)"
[[ "$ALLOW_DESTRUCTIVE" == "yes" || "$ALLOW_DESTRUCTIVE" == "no" ]] || die "allow-destructive must be yes or no"
ALLOW_SCALE_DOWN="$(record_value "$SC_RECORD_CANON" allow-scale-down)"
[[ "$ALLOW_SCALE_DOWN" == "yes" || "$ALLOW_SCALE_DOWN" == "no" ]] || die "allow-scale-down must be yes or no"
EST="$(record_value "$SC_RECORD_CANON" estimated-cost-usd)"
MAX="$(record_value "$SC_RECORD_CANON" max-cost-usd)"
[[ "$EST" =~ ^[0-9]+(\.[0-9]{1,2})?$ && "$MAX" =~ ^[0-9]+(\.[0-9]{1,2})?$ ]] || die "cost values must be numeric"
awk -v a="$EST" -v b="$MAX" 'BEGIN { exit !(a + 0 <= b + 0) }' || die "estimated-cost-usd ${EST} exceeds max-cost-usd ${MAX}"
ok "approval record ${SC_RECORD_CANON} (estimated ${EST} <= max ${MAX} USD)"

step "check plan"
mkdir -p "$REPORT_DIR"
PLAN_JSON="${REPORT_DIR}/plan.json"
tf_init "$ROOT" "${REPORT_DIR}/init.log"
require_default_workspace "$ROOT"
terraform -chdir="$ROOT" show -json "$PLAN_FILE" >"$PLAN_JSON" || die "cannot read the plan file"
show_plan_text "$ROOT" "$PLAN_FILE" "${REPORT_DIR}/plan.txt"
plan_summary "$PLAN_JSON"
PROTECTED="$(plan_protected_deletes "$PLAN_JSON")"
((PROTECTED == 0)) ||
  die "the plan deletes or replaces the hand-made ${SC_READONLY_ROLE} role, its policy attachment or its inline policy (${PROTECTED} entries); no approval record can allow that"
if ((SC_PLAN_DESTRUCTIVE > 0)) && [[ "$ALLOW_DESTRUCTIVE" != "yes" ]]; then
  die "the plan deletes or replaces ${SC_PLAN_DESTRUCTIVE} resource(s) and the record says allow-destructive: no"
fi
plan_scale_down "$PLAN_JSON"
if ((SC_PLAN_SCALE_DOWN > 0)) && [[ "$ALLOW_SCALE_DOWN" != "yes" ]]; then
  die "the plan lowers a running service's capacity (${SC_PLAN_SCALE_DOWN} entries above) and the record says allow-scale-down: no; check api_min_tasks/api_max_tasks/max_workers, or approve the scale-down"
fi
[[ "$(jq -r '.variables.plan_review_only.value // false' "$PLAN_JSON")" != "true" ]] ||
  die "this plan was made with plan.sh --review-only (from a dirty tree); it can be read, never applied"
PLAN_TAG="$(jq -r '.variables.image_tag.value' "$PLAN_JSON")"
[[ "$PLAN_TAG" == "$SOURCE_SHA" ]] || die "plan image_tag ${PLAN_TAG} is not the approved source ${SOURCE_SHA}"
KIND="$(plan_kind "$PLAN_JSON")"
[[ "$KIND" != "none" ]] || die "the plan changes nothing; there is nothing to deploy"
ARCH="$(jq -r '.variables.cpu_architecture.value' "$PLAN_JSON")"
REGION="$(jq -r '.variables.region.value' "$PLAN_JSON")"
case "$ARCH" in
  ARM64) PLATFORM="linux/arm64" ;;
  X86_64) PLATFORM="linux/amd64" ;;
  *) die "unexpected cpu_architecture ${ARCH}" ;;
esac
REPO_URL=""
BATCH_REPO_URL=""
if [[ "$KIND" == "bootstrap" ]]; then
  ((PUSH_IMAGE == 0)) || die "--push-image goes with the full plan; apply this bootstrap plan first, then plan.sh without --bootstrap"
elif [[ "$KIND" == "anthropic-secret" ]]; then
  # P16-WO-01c: the key entry only; nothing to build, push, read back or smoke-test.
  ((PUSH_IMAGE == 0)) || die "--push-image goes with the full plan; an anthropic-secret plan creates no service and runs no image"
  ((${#SMOKE_ARGS[@]} == 0)) || die "the --smoke-* options go with the full plan; an anthropic-secret plan has no service to smoke-test"
  anthropic_secret_plan_check "$PLAN_JSON"
else
  # Item 29: the images must exist before the service and the task definitions are created or
  # updated (P13B-B7: the batch task definitions and the embedding worker run the batch image).
  REPO_URL="$(plan_output "$PLAN_JSON" ecr_repository_urls | jq -r '.services // empty' 2>/dev/null || true)"
  [[ -n "$REPO_URL" ]] ||
    die "the plan does not know the services repository URL: the ECR repositories are not in state; apply the bootstrap plan first (plan.sh --bootstrap)"
  BATCH_REPO_URL="$(plan_output "$PLAN_JSON" ecr_repository_urls | jq -r '.batch // empty' 2>/dev/null || true)"
  [[ -n "$BATCH_REPO_URL" ]] ||
    die "the plan does not know the batch repository URL: the ECR repositories are not in state; apply the bootstrap plan first (plan.sh --bootstrap)"
  [[ "${BATCH_REPO_URL%%/*}" == "${REPO_URL%%/*}" ]] ||
    die "the services and batch repositories are in different registries (${REPO_URL%%/*}, ${BATCH_REPO_URL%%/*})"
fi
ok "${KIND} plan for ${SOURCE_SHA} (HEAD ${HEAD}); platform ${PLATFORM}; region ${REGION}"

# check_package_manifest <manifest.json> (decision D4): a package that scripts/package.sh built for
# the approved source. Local checks only (no docker, no AWS call). Refuses a dirty build (a "-dirty"
# tag or "dirty": true), a package of another commit or platform, jars that differ from the
# manifest, and a manifest without the batch image (manifestVersion 1, before P13B-B7). Sets
# PKG_MANIFEST_CANON, PKG_IMAGE_REF, PKG_IMAGE_ID, PKG_BATCH_IMAGE_REF and PKG_BATCH_IMAGE_ID.
check_package_manifest() {
  local m="$1" dir tag n=0 sum path
  [[ -f "$m" && ! -L "$m" ]] || die "package manifest not found, or a symlink: ${m}"
  m="$(cd "$(dirname "$m")" && pwd -P)/$(basename "$m")"
  dir="$(dirname "$m")"
  [[ "$dir" == "${SC_REPO_ROOT}/target/package/"?* ]] || die "the package manifest must be under target/package/ (got ${m})"
  jq -e 'type == "object"' "$m" >/dev/null 2>&1 || die "the package manifest is not a JSON object: ${m}"
  [[ "$(jq -r '.manifestVersion // empty' "$m")" == 2 ]] ||
    die "the package manifest is version '$(jq -r '.manifestVersion // empty' "$m")', not 2 (version 2 records the batch image, P13B-B7); rerun scripts/package.sh"
  jq -e '(.image | type) == "object" and (.batchImage | type) == "object"' "$m" >/dev/null 2>&1 ||
    die "the package manifest lacks the services image or the batch image; rerun scripts/package.sh"
  tag="$(jq -r '.tag // empty' "$m")"
  if [[ "$tag" == *-dirty || "$(jq -r '.image.tag // empty' "$m")" == *-dirty || "$(jq -r '.batchImage.tag // empty' "$m")" == *-dirty || "$(basename "$dir")" == *-dirty ]]; then
    die "package ${tag} is a -dirty build (package.sh --allow-dirty); deploy.sh never deploys a dirty build"
  fi
  [[ "$(jq -r '.dirty' "$m")" == "false" ]] ||
    die "the package manifest says dirty: $(jq -r '.dirty' "$m"); deploy.sh never deploys a dirty build"
  [[ "$tag" == "$SOURCE_SHA" && "$(jq -r '.commitSha // empty' "$m")" == "$SOURCE_SHA" && "$(jq -r '.image.tag // empty' "$m")" == "$SOURCE_SHA" &&
    "$(jq -r '.batchImage.tag // empty' "$m")" == "$SOURCE_SHA" ]] ||
    die "the package (tag '${tag}', commit '$(jq -r '.commitSha // empty' "$m")') is not of the approved source ${SOURCE_SHA}"
  [[ "$(jq -r '.image.platform // empty' "$m")" == "$PLATFORM" ]] ||
    die "the package image platform '$(jq -r '.image.platform // empty' "$m")' is not the plan's ${PLATFORM}"
  [[ "$(jq -r '.batchImage.platform // empty' "$m")" == "$PLATFORM" ]] ||
    die "the package batch image platform '$(jq -r '.batchImage.platform // empty' "$m")' is not the plan's ${PLATFORM}"
  while IFS=$'\t' read -r sum path; do
    n=$((n + 1))
    [[ "$path" == jars/* && -f "${dir}/${path}" && "$(sha256_of "${dir}/${path}")" == "$sum" ]] ||
      die "packaged jar ${path} is missing or differs from the manifest's sha256 ${sum}"
  done < <(jq -r '.jars[]? | "\(.sha256)\t\(.path)"' "$m")
  ((n == 3)) || die "the package manifest lists ${n} jar(s), expected 3 (hadoop, sparkAnalytics, services)"
  PKG_IMAGE_REF="$(jq -r '.image.reference // empty' "$m")"
  [[ "$PKG_IMAGE_REF" == "scholarchain-services:${SOURCE_SHA}" ]] || die "unexpected package image reference '${PKG_IMAGE_REF}'"
  PKG_IMAGE_ID="$(jq -r '.image.localImageId // empty' "$m")"
  [[ "$PKG_IMAGE_ID" =~ ^sha256:[0-9a-f]{64}$ ]] || die "unexpected package image ID '${PKG_IMAGE_ID}'"
  PKG_BATCH_IMAGE_REF="$(jq -r '.batchImage.reference // empty' "$m")"
  [[ "$PKG_BATCH_IMAGE_REF" == "scholarchain-batch:${SOURCE_SHA}" ]] || die "unexpected package batch image reference '${PKG_BATCH_IMAGE_REF}'"
  PKG_BATCH_IMAGE_ID="$(jq -r '.batchImage.localImageId // empty' "$m")"
  [[ "$PKG_BATCH_IMAGE_ID" =~ ^sha256:[0-9a-f]{64}$ ]] || die "unexpected package batch image ID '${PKG_BATCH_IMAGE_ID}'"
  [[ "$PKG_BATCH_IMAGE_ID" != "$PKG_IMAGE_ID" ]] || die "the package's services and batch images have the same image ID ${PKG_IMAGE_ID}"
  PKG_MANIFEST_CANON="$m"
  ok "package ${tag} (${PLATFORM}; 3 jars match the manifest; image ${PKG_IMAGE_REF} ${PKG_IMAGE_ID}; batch image ${PKG_BATCH_IMAGE_REF} ${PKG_BATCH_IMAGE_ID})"
}
# check_image_labels <local image reference> (P13-R1-11): the image's own labels, which
# scripts/package.sh sets at build time, must say org.scholarchain.dirty=false and
# org.opencontainers.image.revision=<the approved source>. This ties the image to the source, not
# only to the manifest: a hand-edited manifest of a -dirty build that was retagged <git-sha> is
# refused here. Local docker only (no AWS call).
check_image_labels() {
  local labels dirty rev
  labels="$(docker image inspect --format '{{json .Config.Labels}}' "$1" 2>/dev/null | tr -d '\r')" ||
    die "cannot read the labels of the local image $1; rerun scripts/package.sh"
  dirty="$(jq -r 'if type == "object" then .["org.scholarchain.dirty"] // "" else "" end' <<<"$labels" 2>/dev/null || true)"
  rev="$(jq -r 'if type == "object" then .["org.opencontainers.image.revision"] // "" else "" end' <<<"$labels" 2>/dev/null || true)"
  [[ "$dirty" == "false" ]] ||
    die "the local image $1 has the label org.scholarchain.dirty='${dirty}', not false; deploy.sh never deploys a dirty build (rerun scripts/package.sh from a clean tree)"
  [[ "$rev" == "$SOURCE_SHA" ]] ||
    die "the local image $1 has the label org.opencontainers.image.revision='${rev}', not the approved source ${SOURCE_SHA}; rerun scripts/package.sh"
  ok "image labels: org.scholarchain.dirty=false, org.opencontainers.image.revision=${SOURCE_SHA}"
}
PKG_MANIFEST_CANON=""
PKG_IMAGE_ID=""
PKG_IMAGE_REF=""
PKG_BATCH_IMAGE_ID=""
PKG_BATCH_IMAGE_REF=""
# The two images of a full plan, by key (bash 3.2: no associative arrays). P13B-B7.
repo_url_of() { if [[ "$1" == batch ]]; then printf '%s' "$BATCH_REPO_URL"; else printf '%s' "$REPO_URL"; fi; }
pkg_ref_of() { if [[ "$1" == batch ]]; then printf '%s' "$PKG_BATCH_IMAGE_REF"; else printf '%s' "$PKG_IMAGE_REF"; fi; }
pkg_id_of() { if [[ "$1" == batch ]]; then printf '%s' "$PKG_BATCH_IMAGE_ID"; else printf '%s' "$PKG_IMAGE_ID"; fi; }
if [[ -n "$PACKAGE_MANIFEST" ]]; then
  [[ "$KIND" == "full" && "$PUSH_IMAGE" == 1 ]] || die "--package-manifest goes with --push-image and a full plan"
  step "check the package manifest"
  check_package_manifest "$PACKAGE_MANIFEST"
fi

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing built, pushed or applied. With --execute:"
  if [[ "$KIND" == "full" ]]; then
    if ((PUSH_IMAGE == 1)) && [[ -n "$PKG_MANIFEST_CANON" ]]; then
      echo "  1. push ${PKG_IMAGE_REF} and ${PKG_BATCH_IMAGE_REF} (package ${PKG_MANIFEST_CANON#"${SC_REPO_ROOT}/"}) as <services repository>:${SOURCE_SHA} and <batch repository>:${SOURCE_SHA} (skip each tag that exists)"
    elif ((PUSH_IMAGE == 1)); then
      echo "  1. scripts/package.sh --source-sha ${SOURCE_SHA} --platform ${PLATFORM}, then push <services repository>:${SOURCE_SHA} and <batch repository>:${SOURCE_SHA} (skip each tag that exists; no build if both exist)"
    else
      echo "  1. require <services repository>:${SOURCE_SHA} and <batch repository>:${SOURCE_SHA} to exist in ECR (read-only); refuse otherwise"
    fi
    echo "  2. terraform apply ${PLAN_FILE}"
    echo "  3. wait for ECS services-stable and verify the running revision is ${SOURCE_SHA}"
    ((SKIP_SMOKE == 1)) || echo "  4. scripts/smoke-test.sh --env ${ENVIRONMENT}${SMOKE_ARGS[*]:+ ${SMOKE_ARGS[*]}} through the CloudFront URL"
  elif [[ "$KIND" == "anthropic-secret" ]]; then
    echo "  1. terraform apply ${PLAN_FILE} (anthropic-secret: the metadata of ${SC_ANTHROPIC_SECRET_ADDR} only; no image, no service, no smoke test)"
    echo "  then the human puts the key in place outside Terraform (put-secret-value from a local file; this script never handles it)"
  else
    echo "  1. terraform apply ${PLAN_FILE} (bootstrap: ECR repositories and lifecycle policies only)"
  fi
  exit 0
fi

require_tools aws timeout
export AWS_REGION="$REGION"

# P12-R3-09: Terraform (apply, output) runs under the caller's own credentials; the read-only role
# and the deployment role cannot apply, so they are refused here, before anything is pushed.
step "check the Terraform identity"
refuse_terraform_identity "scholarchain-${ENVIRONMENT}-deployer"

IMAGE_DIGEST="n/a"
BATCH_IMAGE_DIGEST="n/a"
if [[ "$KIND" == "full" ]]; then
  REPO_NAME="${REPO_URL#*/}"
  BATCH_REPO_NAME="${BATCH_REPO_URL#*/}"
  if ((PUSH_IMAGE == 1)); then
    step "push the services and batch images ${SOURCE_SHA}"
    require_tools docker
    # P13B-B7: each image is pushed only when its tag is not yet in its repository (immutable tags).
    TO_PUSH=""
    for key in services batch; do
      url="$(repo_url_of "$key")"
      if awsd ecr describe-images --repository-name "${url#*/}" --image-ids "imageTag=${SOURCE_SHA}" >/dev/null 2>&1; then
        note "image ${url#*/}:${SOURCE_SHA} already exists (immutable tag); not pushed again"
      else
        TO_PUSH="${TO_PUSH:+${TO_PUSH} }${key}"
      fi
    done
    if [[ -z "$TO_PUSH" ]]; then
      note "both images already exist (immutable tags); not built or pushed again"
    else
      if [[ -z "$PKG_MANIFEST_CANON" ]]; then
        # Decision D4: one build path. The HEAD tree equals SOURCE_SHA outside docs/agent-runs/
        # (checked above), so package.sh --source-sha builds SOURCE_SHA and tags it so.
        step "package (scripts/package.sh --source-sha ${SOURCE_SHA} --platform ${PLATFORM})"
        "${SC_REPO_ROOT}/scripts/package.sh" --source-sha "$SOURCE_SHA" --platform "$PLATFORM" ||
          die "scripts/package.sh failed; nothing was pushed or applied"
        check_package_manifest "${SC_REPO_ROOT}/target/package/${SOURCE_SHA}/manifest.json"
      fi
      step "push the services and batch images to ECR (${TO_PUSH}: local image checks, docker login, tag, push)"
      # Every local image is checked before anything is pushed.
      for key in $TO_PUSH; do
        ref="$(pkg_ref_of "$key")"
        want="$(pkg_id_of "$key")"
        local_id="$(docker image inspect --format '{{.Id}}' "$ref" 2>/dev/null | tr -d '\r')" ||
          die "the local image ${ref} is not present; rerun scripts/package.sh"
        [[ "$local_id" == "$want" ]] ||
          die "the local image ${ref} is ${local_id}, not the manifest's ${want}; rerun scripts/package.sh"
        check_image_labels "$ref"
      done
      awsd ecr get-login-password | timeout -k "$SC_TIMEOUT_KILL_AFTER" "$SC_AWS_CALL_TIMEOUT" docker login --username AWS --password-stdin "${REPO_URL%%/*}" >/dev/null ||
        die "ECR login failed"
      for key in $TO_PUSH; do
        url="$(repo_url_of "$key")"
        ref="$(pkg_ref_of "$key")"
        docker tag "$ref" "${url}:${SOURCE_SHA}" || die "docker tag failed"
        run_timed "$SC_DOCKER_PUSH_TIMEOUT" docker push "${url}:${SOURCE_SHA}" || die "docker push of ${ref} failed (or timed out)"
      done
    fi
  fi
  step "check that the images exist before the apply (item 29 deploy order)"
  IMAGE_DIGEST="$(awsd ecr describe-images --repository-name "$REPO_NAME" --image-ids "imageTag=${SOURCE_SHA}" \
    --query 'imageDetails[0].imageDigest' --output text 2>/dev/null)" ||
    die "image ${REPO_NAME}:${SOURCE_SHA} is not in ECR; nothing was applied (pass --push-image)"
  ok "image ${REPO_NAME}:${SOURCE_SHA} digest ${IMAGE_DIGEST}"
  BATCH_IMAGE_DIGEST="$(awsd ecr describe-images --repository-name "$BATCH_REPO_NAME" --image-ids "imageTag=${SOURCE_SHA}" \
    --query 'imageDetails[0].imageDigest' --output text 2>/dev/null)" ||
    die "batch image ${BATCH_REPO_NAME}:${SOURCE_SHA} is not in ECR; nothing was applied (pass --push-image)"
  ok "batch image ${BATCH_REPO_NAME}:${SOURCE_SHA} digest ${BATCH_IMAGE_DIGEST}"
fi

step "terraform apply (the reviewed plan file)"
set +e
terraform -chdir="$ROOT" apply -input=false -no-color "$PLAN_FILE" 2>&1 | tee "${REPORT_DIR}/apply.log"
rc=${PIPESTATUS[0]}
set -e
((rc == 0)) || die "terraform apply failed (exit ${rc}); see ${REPORT_DIR}/apply.log"
ok "applied (${KIND} plan)"
if [[ "$KIND" == "anthropic-secret" ]]; then
  note "the entry $(jq -r --arg a "$SC_ANTHROPIC_SECRET_ADDR" '.resource_changes[] | select(.address == $a) | .change.after.name' "$PLAN_JSON") exists with no value; the human puts the key in place now (put-secret-value from a local file), and removes the entry the same day with scripts/cleanup.sh --env ${ENVIRONMENT} --anthropic-secret"
fi

TASK_DEF="n/a"
GRAPH_TASK_DEF="n/a"
if [[ "$KIND" == "full" ]]; then
  step "verify the deployed revision"
  CLUSTER="$(tf_output "$ROOT" ecs_cluster_name | jq -r .)"
  SERVICE="$(tf_output "$ROOT" ecs_service_name | jq -r .)"
  TASK_DEF="$(tf_output "$ROOT" services_task_definition_arn | jq -r .)"
  # P10-LATE-01b: the graph retrieval service (same image) is checked the same way, after the API.
  GRAPH_SERVICE="$(tf_output "$ROOT" graph_service_name 2>/dev/null | jq -r '. // empty' 2>/dev/null || true)"
  GRAPH_TASK_DEF="$(tf_output "$ROOT" graph_task_definition_arn 2>/dev/null | jq -r '. // empty' 2>/dev/null || true)"
  [[ -n "$GRAPH_SERVICE" && -n "$GRAPH_TASK_DEF" ]] ||
    die "no graph_service_name or graph_task_definition_arn output after the apply; the graph service cannot be verified"
  for svc_td in "${SERVICE}|${TASK_DEF}" "${GRAPH_SERVICE}|${GRAPH_TASK_DEF}"; do
    svc="${svc_td%%|*}"
    want_td="${svc_td#*|}"
    awsd_wait ecs wait services-stable --cluster "$CLUSTER" --services "$svc" ||
      die "service ${svc} did not become stable; the circuit breaker may have rolled back (aws ecs describe-services)"
    live_td="$(awsd ecs describe-services --cluster "$CLUSTER" --services "$svc" --query 'services[0].taskDefinition' --output text)"
    [[ "$live_td" == "$want_td" ]] || die "service ${svc} runs ${live_td}, expected ${want_td}"
    live_image="$(awsd ecs describe-task-definition --task-definition "$live_td" --query 'taskDefinition.containerDefinitions[0].image' --output text)"
    [[ "$live_image" == *":${SOURCE_SHA}" ]] || die "service ${svc} image ${live_image} is not tagged ${SOURCE_SHA}"
    tasks="$(awsd ecs list-tasks --cluster "$CLUSTER" --service-name "$svc" --desired-status RUNNING --query 'taskArns' --output text)"
    [[ -n "$tasks" && "$tasks" != "None" ]] || die "no running task for ${svc}"
    # shellcheck disable=SC2086 # task ARNs are word-split on purpose
    bad="$(awsd ecs describe-tasks --cluster "$CLUSTER" --tasks $tasks --query "tasks[?taskDefinitionArn!='${want_td}'].taskArn" --output text)"
    [[ -z "$bad" || "$bad" == "None" ]] || die "service ${svc}: tasks run another revision: ${bad}"
    ok "service ${svc}: deployed revision ${SOURCE_SHA} (${want_td})"
  done
  ok "deployed revision ${SOURCE_SHA} (${TASK_DEF}; graph ${GRAPH_TASK_DEF})"

  if ((SKIP_SMOKE == 0)); then
    step "smoke test"
    "${SC_REPO_ROOT}/scripts/smoke-test.sh" --env "$ENVIRONMENT" ${DEPLOYER_PROFILE:+--deployer-profile "$DEPLOYER_PROFILE"} \
      ${SMOKE_ARGS[@]+"${SMOKE_ARGS[@]}"} ||
      die "smoke test failed after deploying ${SOURCE_SHA}; consider scripts/rollback.sh"
  fi
fi

jq -n --arg env "$ENVIRONMENT" --arg kind "$KIND" --arg sha "$SOURCE_SHA" --arg head "$HEAD" --arg plan "$PLAN_SHA" --arg td "$TASK_DEF" --arg gtd "$GRAPH_TASK_DEF" \
  --arg digest "$IMAGE_DIGEST" --arg record "${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  --arg pkg "${PKG_MANIFEST_CANON#"${SC_REPO_ROOT}/"}" --arg lid "$PKG_IMAGE_ID" --arg region "$REGION" \
  --arg bdigest "$BATCH_IMAGE_DIGEST" --arg blid "$PKG_BATCH_IMAGE_ID" \
  --argjson smokeArgs "$(printf '%s\0' ${SMOKE_ARGS[@]+"${SMOKE_ARGS[@]}"} | jq -Rs 'split("\u0000") | .[:-1]')" \
  --argjson skipSmoke "$( ((SKIP_SMOKE == 1)) && echo true || echo false)" \
  '{environment:$env, region:$region, planKind:$kind, gitSha:$sha, headSha:$head, planSha256:$plan, taskDefinition:$td, graphTaskDefinition:$gtd,
    smoke:(if $kind != "full" then null else {skipped:$skipSmoke, arguments:$smokeArgs} end),
    imageDigest:$digest, batchImageDigest:$bdigest, approvalRecord:$record, finishedAt:$at,
    packageManifest:(if $pkg == "" then null else $pkg end), localImageId:(if $lid == "" then null else $lid end),
    batchLocalImageId:(if $blid == "" then null else $blid end)}' >"${REPORT_DIR}/deployment.json"
ok "deployment record ${REPORT_DIR}/deployment.json"
