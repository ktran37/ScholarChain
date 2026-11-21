#!/usr/bin/env bash
# write-api-auth-header.sh - write the API Authorization header file that experiments D and E pass
# to curl (SC_API_AUTH_HEADER_FILE), the way smoke-test.sh obtains the token (owner:
# infra-engineer; P15-WO-16 item 3).
#
# Usage:
#   scripts/write-api-auth-header.sh --env course --out <absolute path outside the repository>
#     [--secret-id <api-token secret ARN>] [--deployer-profile <AWS CLI profile>] [--replace]
#     [--execute]
#   scripts/write-api-auth-header.sh --help
#
# DRY RUN BY DEFAULT: every local check runs, nothing is read from AWS and nothing is written.
# With --execute it makes ONE read-only AWS call, `aws secretsmanager get-secret-value` on the
# api-token entry (default: the Terraform output api_token_secret_arn of the environment, read from
# the local state; no AWS call), under the deployer profile when --deployer-profile is given (the
# deployment role may read that one secret, modules/identity; the same call as smoke-test.sh).
#
# Output: ONE file, mode 600, holding exactly one line, `Authorization: Bearer <token>`, which is
# what curl reads with `--header @<file>` (experiments/lib/sc_tools.py; smoke-test.sh writes the
# same line into its temporary header file). The token is the bare SecretString
# (services auth/Auth.scala), checked against the Credential.of rule (32..4096 of
# [A-Za-z0-9._~+/-] with optional '=' padding) without showing it. The token is never printed,
# logged or put on a command line (only the builtin printf sees it), and xtrace is off while it is
# in a variable. CLI errors are not shown (an AccessDenied message would print the account ID).
#
# --out rules (refused otherwise, before any AWS call): an absolute path; its directory exists,
# is a real directory (not a symlink), is outside this repository (canonical path), and is not
# writable by group or others (for example `mkdir -m 700 ~/.scholarchain`). Create-only: an
# existing --out is refused unless --replace, which writes a new mode-600 file in the same
# directory and renames it over the old one (an idempotent rerun, for example after a rotation).
# A symlink at --out is always refused.
#
# Then: export SC_API_AUTH_HEADER_FILE=<--out> before scripts/run-experiment.sh for D and E. The
# file is a credential: delete it after the experiments (`rm <--out>`); the teardown makes the
# token useless anyway.
#
# Exit codes: 0 dry run passed, or the file was written; 1 refused or failed (nothing written);
# 2 usage error.
# Step markers: "::step:: <name>", "::ok:: <what>", "::note:: <what>", "::fail:: <why>".
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  exit 2
}

ENVIRONMENT=""
OUT=""
SECRET_ID=""
REPLACE=0
EXECUTE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --out) OUT="${2:-}"; shift 2 ;;
    --secret-id) SECRET_ID="${2:-}"; shift 2 ;;
    --deployer-profile) set_deployer_profile "${2:-}"; shift 2 ;;
    --replace) REPLACE=1; shift ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1 (see --help)" ;;
  esac
done
[[ -n "$OUT" ]] || usage_error "--out is required (an absolute path outside the repository)"

step "check inputs"
require_env "$ENVIRONMENT"
require_tools aws jq timeout
[[ "$OUT" == /* ]] || die "--out must be an absolute path (got '${OUT}')"
out_dir="$(dirname "$OUT")"
out_name="$(basename "$OUT")"
[[ "$out_name" =~ ^[A-Za-z0-9._-]{1,128}$ && "$out_name" != . && "$out_name" != .. ]] ||
  die "--out file name must be 1..128 of [A-Za-z0-9._-]"
[[ -d "$out_dir" && ! -L "$out_dir" ]] || die "the directory of --out must exist and be a real directory, not a symlink: ${out_dir}"
out_dir_canon="$(cd "$out_dir" && pwd -P)"
[[ "$out_dir_canon" != "$SC_REPO_ROOT" && "$out_dir_canon" != "${SC_REPO_ROOT}/"* ]] ||
  die "--out must be outside the repository (got ${out_dir_canon}); the header file is a credential"
OUT="${out_dir_canon}/${out_name}"
# Group- or other-writable directory: another user could replace the file (find -perm with octal
# bits works with BSD and GNU find).
[[ -z "$(find "$out_dir_canon" -maxdepth 0 \( -perm -020 -o -perm -002 \) -print)" ]] ||
  die "the directory of --out is writable by group or others; use a private directory, for example: mkdir -m 700 ~/.scholarchain"
[[ ! -L "$OUT" ]] || die "--out is a symlink; refusing: ${OUT}"
if [[ -e "$OUT" ]]; then
  [[ -f "$OUT" ]] || die "--out exists and is not a regular file: ${OUT}"
  ((REPLACE == 1)) || die "--out already exists (create-only); rerun with --replace to write a fresh copy: ${OUT}"
fi
if [[ -z "$SECRET_ID" ]]; then
  require_tools terraform
  SECRET_ID="$(tf_output "$(tf_root "$ENVIRONMENT")" api_token_secret_arn | jq -r .)" ||
    die "no api_token_secret_arn output; pass --secret-id"
fi
[[ "$SECRET_ID" =~ ^arn:aws[a-z-]*:secretsmanager:[a-z0-9-]+:[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]+$ ]] ||
  die "--secret-id must be a Secrets Manager secret ARN"
ok "environment ${ENVIRONMENT}; header file ${OUT}$( ((REPLACE == 1)) && echo ' (replace)' || true); api-token entry from $( [[ -n "${SC_AWS_PROFILE_ARGS[*]:-}" ]] && echo 'the deployer profile' || echo 'the caller credentials')"

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing was read or written. With --execute: one read-only secretsmanager get-secret-value on the api-token entry, then a mode-600 file ${OUT} with one 'Authorization: Bearer <token>' line (the token is never shown)."
  exit 0
fi

step "read the API token from Secrets Manager (api-token secret; the value is never shown)"
tmp="$(mktemp "${out_dir_canon}/.${out_name}.XXXXXX")"
trap 'rm -f "$tmp"' EXIT
status=0
(
  # No xtrace inside this subshell, as in smoke-test.sh (P12-R2-07).
  set +x
  umask 077
  token="$(awsd secretsmanager get-secret-value --secret-id "$SECRET_ID" --query SecretString --output text 2>/dev/null)" || exit 4
  token="${token//$'\r'/}"
  token="${token//$'\n'/}"
  [[ -n "$token" && "$token" != "None" ]] || exit 3
  [[ "$token" =~ ^[A-Za-z0-9._~+/-]+=*$ && ${#token} -ge 32 && ${#token} -le 4096 ]] || exit 5
  printf 'Authorization: Bearer %s\n' "$token" >"$tmp"
) || status=$?
case "$status" in
  0) ;;
  3) die "the api-token secret has no value yet (MANUAL ACTION: put the token into Secrets Manager); nothing written" ;;
  4) die "cannot read the api-token secret (no GetSecretValue permission, no credentials, or no such secret; CLI error not shown); nothing written" ;;
  5) die "the api-token secret value is not a well-formed token (32..4096 of [A-Za-z0-9._~+/-]); value not shown; nothing written" ;;
  *) die "reading the api-token secret failed (exit ${status}); nothing written" ;;
esac
chmod 600 "$tmp"

step "write the header file (mode 600)"
if ((REPLACE == 1)); then
  [[ ! -L "$OUT" ]] || die "--out became a symlink; refusing: ${OUT}"
  mv -f "$tmp" "$OUT"
else
  # Create-only: ln fails when OUT exists (also one created since the check above).
  ln "$tmp" "$OUT" 2>/dev/null || die "--out appeared while the script ran (create-only); nothing replaced: ${OUT}"
  rm -f "$tmp"
fi
trap - EXIT
[[ -n "$(find "$OUT" -maxdepth 0 -type f -perm 600 -print)" ]] || die "the header file is not a regular file of mode 600: ${OUT}"
[[ "$(wc -l <"$OUT" | tr -d ' ')" == 1 ]] || die "the header file does not hold exactly one line: ${OUT}"
ok "header file ${OUT} written (mode 600, one Authorization line; the token is not shown)"
note "next: export SC_API_AUTH_HEADER_FILE=${OUT} (experiments D and E); delete the file after them"
