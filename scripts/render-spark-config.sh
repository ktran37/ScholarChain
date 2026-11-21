#!/usr/bin/env bash
# render-spark-config.sh - render the course Spark configuration template for staging (owner:
# infra-engineer; P15-WO-16b; rule cloud-config-render/1, defined in the header of
# modules/spark/conf/course/application.conf by spark-engineer, P15-WO-17).
#
# Usage:
#   scripts/render-spark-config.sh --env course --out <path> [--replace] [--execute]
#   scripts/render-spark-config.sh --help
#
# DRY RUN BY DEFAULT: every check runs and the rendered document is built in a temporary file, its
# sha256 is printed, and nothing is written. With --execute it is written to --out.
#
# Template: modules/spark/conf/course/application.conf, which must be git-tracked and unchanged
# from HEAD (the rendered bytes are then tied to a commit; its sha256 is printed).
# Values (read from the local Terraform state with `terraform -chdir=infra/terraform/envs/course
# output -json <name>`, one output at a time; no AWS call):
#   ${RAW_BUCKET} ${CURATED_BUCKET} ${GRAPH_BUCKET} ${RAG_BUCKET}  bucket_names.raw/.curated/.graph/.rag
#   ${NEPTUNE_ENDPOINT}                                            neptune_endpoint
#   ${VECTOR_BUCKET}                                               vector_bucket_name
#   ${SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID}                     the 5th ":" field of pipeline_state_machine_arn
# Exactly these seven tokens are replaced, textually (perl, byte for byte; nothing else changes).
# Refused: a missing or empty value; a bucket name, endpoint or account ID of the wrong form (so
# no value can carry a quote, a dollar sign or a newline into the HOCON); one of the seven tokens
# absent from the template; any "${" left after rendering; neptune_port other than 8182 (the
# template's port); vector_index_names whose index names differ from the template's
# s3Vectors.indexes names.
#
# --out: an absolute path, outside the repository or under a gitignored path of it (for example
# <repo>/target/spark-config/application.conf); its directory must exist. Create-only: an
# existing --out is refused unless --replace (a fresh copy renamed into place; an idempotent rerun,
# for example after a re-apply). The rendered file holds the account ID: this script never prints
# its content or any value, only token names, byte counts and sha256 values, and it is never
# committed. File mode 600.
#
# Then (scripts/README.md, "Staging before Experiment A", step 7):
#   put_in <--out> config/application.conf
#   put_in modules/spark/conf/course/spark-analytics.conf config/spark-analytics.conf
#
# Exit codes: 0 dry run passed or file written; 1 refused or failed (nothing written); 2 usage.
# Step markers: "::step:: <name>", "::ok:: <what>", "::note:: <what>", "::fail:: <why>".
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  exit 2
}

readonly RULE="cloud-config-render/1"
readonly TEMPLATE_REL="modules/spark/conf/course/application.conf"
readonly TOKENS=(RAW_BUCKET CURATED_BUCKET GRAPH_BUCKET RAG_BUCKET NEPTUNE_ENDPOINT VECTOR_BUCKET SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID)
readonly NEPTUNE_PORT=8182
readonly BUCKET_RE='^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$'
readonly HOST_RE='^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$'
readonly ACCOUNT_RE='^[0-9]{12}$'

ENVIRONMENT=""
OUT=""
REPLACE=0
EXECUTE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --out) OUT="${2:-}"; shift 2 ;;
    --replace) REPLACE=1; shift ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1 (see --help)" ;;
  esac
done
[[ -n "$OUT" ]] || usage_error "--out is required (an absolute path outside the repository or under a gitignored path)"

step "check inputs"
require_env "$ENVIRONMENT"
require_tools terraform jq perl git
[[ "$OUT" == /* ]] || die "--out must be an absolute path (got '${OUT}')"
out_dir="$(dirname "$OUT")"
out_name="$(basename "$OUT")"
[[ "$out_name" =~ ^[A-Za-z0-9._-]{1,128}$ && "$out_name" != . && "$out_name" != .. ]] || die "--out file name must be 1..128 of [A-Za-z0-9._-]"
[[ -d "$out_dir" && ! -L "$out_dir" ]] || die "the directory of --out must exist and be a real directory, not a symlink: ${out_dir}"
OUT="$(cd "$out_dir" && pwd -P)/${out_name}"
if [[ "$OUT" == "${SC_REPO_ROOT}/"* ]]; then
  git -C "$SC_REPO_ROOT" check-ignore -q -- "${OUT#"${SC_REPO_ROOT}/"}" ||
    die "--out is inside the repository and not gitignored (the rendered file holds the account ID; use <repo>/target/... or a path outside the repository): ${OUT}"
fi
[[ ! -L "$OUT" ]] || die "--out is a symlink; refusing: ${OUT}"
if [[ -e "$OUT" ]]; then
  [[ -f "$OUT" ]] || die "--out exists and is not a regular file: ${OUT}"
  ((REPLACE == 1)) || die "--out already exists (create-only); rerun with --replace to write a fresh copy: ${OUT}"
fi

step "check the template (${TEMPLATE_REL})"
TEMPLATE="${SC_REPO_ROOT}/${TEMPLATE_REL}"
[[ -f "$TEMPLATE" && ! -L "$TEMPLATE" ]] || die "template not found or a symlink: ${TEMPLATE_REL}"
git -C "$SC_REPO_ROOT" ls-files --error-unmatch -- "$TEMPLATE_REL" >/dev/null 2>&1 || die "the template is not tracked by git (commit it first): ${TEMPLATE_REL}"
git -C "$SC_REPO_ROOT" diff --quiet HEAD -- "$TEMPLATE_REL" || die "the template differs from HEAD (commit or restore it): ${TEMPLATE_REL}"
TEMPLATE_SHA="$(sha256_of "$TEMPLATE")"
for t in "${TOKENS[@]}"; do
  grep -qF "\${${t}}" "$TEMPLATE" || die "the template has no \${${t}} token (rule ${RULE} names seven tokens)"
done
# The template's s3Vectors.indexes names (the lines "<key> = <name>" inside "indexes { ... }").
template_indexes="$(awk '/^[[:space:]]*indexes[[:space:]]*\{/ { on = 1; next } on && /\}/ { exit } on && /=/ { sub(/#.*/, ""); split($0, a, "="); gsub(/[[:space:]"]/, "", a[2]); if (a[2] != "") print a[2] }' "$TEMPLATE" | LC_ALL=C sort)"
[[ "$(grep -c . <<<"$template_indexes")" == 5 ]] || die "the template's s3Vectors.indexes block does not list five index names"
ok "template committed at HEAD, sha256 ${TEMPLATE_SHA}; seven tokens present; five index names"

step "read the Terraform outputs (local state; no AWS call)"
ROOT_DIR="$(tf_root "$ENVIRONMENT")"
out_json() { tf_output "$ROOT_DIR" "$1" 2>/dev/null || die "no Terraform output ${1} (apply the environment first)"; }
buckets="$(out_json bucket_names)"
endpoint="$(out_json neptune_endpoint | jq -r 'if type == "string" then . else "" end')"
port="$(out_json neptune_port | jq -r 'tostring')"
vector_bucket="$(out_json vector_bucket_name | jq -r 'if type == "string" then . else "" end')"
indexes="$(out_json vector_index_names | jq -r 'if type == "object" then .[] elif type == "array" then .[] else empty end' | LC_ALL=C sort)"
sm_arn="$(out_json pipeline_state_machine_arn | jq -r 'if type == "string" then . else "" end')"
account="$(cut -d: -f5 <<<"$sm_arn")"
bucket() { jq -r --arg k "$1" '.[$k] // "" | if type == "string" then . else "" end' <<<"$buckets"; }
# The V_<token> variables are read by name ("${!v}") below.
declare V_RAW_BUCKET V_CURATED_BUCKET V_GRAPH_BUCKET V_RAG_BUCKET V_NEPTUNE_ENDPOINT V_VECTOR_BUCKET V_SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID
{
  # shellcheck disable=SC2034
  V_RAW_BUCKET="$(bucket raw)" V_CURATED_BUCKET="$(bucket curated)" V_GRAPH_BUCKET="$(bucket graph)" V_RAG_BUCKET="$(bucket rag)"
  V_NEPTUNE_ENDPOINT="$endpoint"
  # shellcheck disable=SC2034
  V_VECTOR_BUCKET="$vector_bucket"
  V_SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID="$account"
}
for t in "${TOKENS[@]}"; do
  v="V_${t}"
  [[ -n "${!v}" ]] || die "the value for \${${t}} is empty (Terraform output missing or empty; value not shown)"
done
for t in RAW_BUCKET CURATED_BUCKET GRAPH_BUCKET RAG_BUCKET VECTOR_BUCKET; do
  v="V_${t}"
  [[ "${!v}" =~ $BUCKET_RE ]] || die "the value for \${${t}} is not a bucket name (value not shown)"
done
[[ "$V_NEPTUNE_ENDPOINT" =~ $HOST_RE ]] || die "the value for \${NEPTUNE_ENDPOINT} is not a host name (value not shown)"
[[ "$V_SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID" =~ $ACCOUNT_RE ]] ||
  die "the 5th field of pipeline_state_machine_arn is not a 12-digit account ID (value not shown)"
[[ "$port" == "$NEPTUNE_PORT" ]] || die "neptune_port is ${port}, not ${NEPTUNE_PORT} (the template's neptune.port)"
[[ "$indexes" == "$template_indexes" ]] ||
  die "vector_index_names differ from the template's s3Vectors.indexes names (template: $(tr '\n' ' ' <<<"$template_indexes"); Terraform: $(tr '\n' ' ' <<<"$indexes"))"
ok "seven values read and checked (not shown); neptune_port ${port}; index names equal the template's"

step "render (rule ${RULE})"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
(
  umask 077
  for t in "${TOKENS[@]}"; do v="V_${t}"; export "SC_RENDER_${t}=${!v}"; done
  perl -pe 's/\$\{(RAW_BUCKET|CURATED_BUCKET|GRAPH_BUCKET|RAG_BUCKET|NEPTUNE_ENDPOINT|VECTOR_BUCKET|SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID)\}/$ENV{"SC_RENDER_$1"}/g' "$TEMPLATE" >"${WORK}/rendered"
)
# shellcheck disable=SC2016 # a literal dollar-brace, searched for, not expanded
! grep -qF '${' "${WORK}/rendered" || die "a \${ remains after rendering (a token the rule does not name); nothing written"
RENDERED_SHA="$(sha256_of "${WORK}/rendered")"
BYTES="$(wc -c <"${WORK}/rendered" | tr -d ' ')"
ok "rendered ${BYTES} bytes, sha256 ${RENDERED_SHA} (content not shown: it holds the account ID)"

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing was written. With --execute: ${OUT} (mode 600$( ((REPLACE == 1)) && echo ', replacing an existing file' || true))."
  exit 0
fi

step "write ${OUT}"
tmp="$(mktemp "$(dirname "$OUT")/.${out_name}.XXXXXX")"
trap 'rm -rf "$WORK"; rm -f "$tmp"' EXIT
cp "${WORK}/rendered" "$tmp"
chmod 600 "$tmp"
if ((REPLACE == 1)); then
  [[ ! -L "$OUT" ]] || die "--out became a symlink; refusing: ${OUT}"
  mv -f "$tmp" "$OUT"
else
  ln "$tmp" "$OUT" 2>/dev/null || die "--out appeared while the script ran (create-only); nothing replaced: ${OUT}"
  rm -f "$tmp"
fi
[[ "$(sha256_of "$OUT")" == "$RENDERED_SHA" ]] || die "the written file's sha256 differs from the rendered one: ${OUT}"
ok "wrote ${OUT} (sha256 ${RENDERED_SHA}; template sha256 ${TEMPLATE_SHA}; rule ${RULE})"
note "next: put_in ${OUT} config/application.conf; put_in modules/spark/conf/course/spark-analytics.conf config/spark-analytics.conf (scripts/README.md, staging step 7)"
