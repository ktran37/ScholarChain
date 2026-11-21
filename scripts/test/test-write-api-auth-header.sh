#!/usr/bin/env bash
# Offline tests of scripts/write-api-auth-header.sh (P15-WO-16 item 3): the dry run makes no AWS
# call and writes nothing; --execute makes one GetSecretValue call (fake aws, fixture value), writes
# exactly one "Authorization: Bearer <token>" line, mode 600, outside the repository, create-only
# (or --replace), and the token is never on a command line or in the output. Refusals: a path in
# the repository, a relative path, a symlink, a group- or other-writable directory, an existing
# file without --replace, a malformed or empty secret, a failed read (nothing written each time).
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
write_outputs
SECRET_ARN="$(jq -r .api_token_secret_arn "${FAKE_DIR}/outputs.json")"
export FAKE_TOKEN="hdr-token-abcdef0123456789abcdef0123456789"
printf '%s\n' "$FAKE_TOKEN" >"${FAKE_DIR}/secret-string"
PRIV="${T}/private"
mkdir -m 700 "$PRIV"
W=(bash scripts/write-api-auth-header.sh --env course)
mode_of() { find "$1" -maxdepth 0 -type f -perm 600 -print; }

# ---------------------------------------------------------------- dry run
reset_fake_logs
out="${T}/dry.out"
run_ok "dry run" "$out" "${W[@]}" --out "${PRIV}/api-auth.header"
has "$out" "DRY RUN: nothing was read or written"
no_aws_calls "dry run"
[[ ! -e "${PRIV}/api-auth.header" ]] || fail "the dry run wrote the header file"
ok "the dry run checks the inputs, makes no AWS call and writes nothing"

# ---------------------------------------------------------------- execute
reset_fake_logs
out="${T}/exec.out"
run_ok "execute" "$out" "${W[@]}" --out "${PRIV}/api-auth.header" --execute
has "$out" "header file ${PRIV}/api-auth.header written (mode 600, one Authorization line; the token is not shown)"
has "$out" "export SC_API_AUTH_HEADER_FILE=${PRIV}/api-auth.header"
[[ "$(cat "${PRIV}/api-auth.header")" == "Authorization: Bearer ${FAKE_TOKEN}" ]] || fail "header file content"
[[ -n "$(mode_of "${PRIV}/api-auth.header")" ]] || fail "header file mode: $(ls -l "${PRIV}/api-auth.header")"
[[ "$(aws_calls)" == "secretsmanager get-secret-value --secret-id ${SECRET_ARN} --query SecretString --output text" ]] ||
  fail "AWS calls: $(aws_calls)"
if grep -F "$FAKE_TOKEN" "$out" "${FAKE_DIR}/aws.log" >/dev/null; then fail "the token appeared in the output or in aws's argv"; fi
[[ -z "$(find "$PRIV" -name '.api-auth.header.*' -print)" ]] || fail "a temporary file was left behind"
ok "execute: one GetSecretValue on the Terraform output's api-token entry, one Authorization line, mode 600, no temporary file left; the token is not in the output or on a command line"
# The file passes the experiment package's own check (experiments/lib/sc_tools.py: regular file,
# not a symlink, outside the repository, mode 600) and curl's --header @file format (one header line).
grep -qxE 'Authorization: Bearer [A-Za-z0-9._~+/-]+=*' "${PRIV}/api-auth.header" || fail "not one curl header line"
ok "the file is one curl header line (curl --header @file, as smoke-test.sh and experiments/lib/sc_tools.py use it)"

# ---------------------------------------------------------------- create-only and --replace
reset_fake_logs
run_refused "existing file without --replace" "--out already exists (create-only); rerun with --replace" \
  "${W[@]}" --out "${PRIV}/api-auth.header" --execute
no_aws_calls "existing file"
printf '%s\n' "hdr-token-rotated0123456789abcdef0123456789" >"${FAKE_DIR}/secret-string"
run_ok "replace" "${T}/replace.out" "${W[@]}" --out "${PRIV}/api-auth.header" --replace --execute
[[ "$(cat "${PRIV}/api-auth.header")" == "Authorization: Bearer hdr-token-rotated0123456789abcdef0123456789" ]] || fail "--replace content"
[[ -n "$(mode_of "${PRIV}/api-auth.header")" ]] || fail "--replace mode"
ok "create-only: an existing file is refused before any AWS call; --replace writes a fresh mode-600 copy (idempotent rerun)"
printf '%s\n' "$FAKE_TOKEN" >"${FAKE_DIR}/secret-string"

# ---------------------------------------------------------------- refusals (nothing written)
reset_fake_logs
mkdir -p "${REPO}/target"
run_refused "inside the repository" "--out must be outside the repository" "${W[@]}" --out "${REPO}/target/api-auth.header" --execute
run_refused "relative path" "--out must be an absolute path" "${W[@]}" --out api-auth.header --execute
ln -s "${PRIV}/api-auth.header" "${PRIV}/link.header"
run_refused "symlink" "--out is a symlink; refusing" "${W[@]}" --out "${PRIV}/link.header" --replace --execute
ln -s "$REPO" "${T}/repo-link"
run_refused "directory symlink" "must exist and be a real directory, not a symlink" "${W[@]}" --out "${T}/repo-link/api-auth.header" --execute
mkdir -m 777 "${T}/open"
run_refused "world-writable directory" "is writable by group or others" "${W[@]}" --out "${T}/open/api-auth.header" --execute
mkdir -m 770 "${T}/group"
run_refused "group-writable directory" "is writable by group or others" "${W[@]}" --out "${T}/group/api-auth.header" --execute
run_refused "missing directory" "must exist and be a real directory" "${W[@]}" --out "${T}/nope/api-auth.header" --execute
run_refused "unknown environment" "unknown environment 'prod'" bash scripts/write-api-auth-header.sh --env prod --out "${PRIV}/x.header"
run_refused "no environment" "--env is required" bash scripts/write-api-auth-header.sh --out "${PRIV}/x.header"
run_refused "bad secret id" "--secret-id must be a Secrets Manager secret ARN" "${W[@]}" --out "${PRIV}/x.header" --secret-id nope
no_aws_calls "local refusals"
[[ ! -e "${REPO}/target/api-auth.header" && ! -e "${T}/open/api-auth.header" && ! -e "${T}/group/api-auth.header" ]] ||
  fail "a refused run wrote a file"
ok "local refusals: inside the repository, relative, symlink file or directory, group- or other-writable directory, missing directory, unknown or missing environment, a malformed secret ARN; no AWS call, nothing written"
set +e
bash scripts/write-api-auth-header.sh --env course >"${T}/usage.out" 2>&1
st=$?
set -e
[[ "$st" == 2 ]] || fail "missing --out exits ${st}, not 2"
ok "a missing --out is a usage error (exit 2)"

for c in "not-a-token" "None" "REPLACE_ME short"; do
  printf '%s\n' "$c" >"${FAKE_DIR}/secret-string"
  rm -f "${PRIV}/bad.header"
  run_refused "secret '${c}'" "nothing written" "${W[@]}" --out "${PRIV}/bad.header" --execute
  [[ ! -e "${PRIV}/bad.header" ]] || fail "a malformed secret wrote the header file"
  hasnt "${T}/refused.out" "$c"
done
rm -f "${FAKE_DIR}/secret-string"
run_refused "no such secret" "cannot read the api-token secret" "${W[@]}" --out "${PRIV}/bad.header" --execute
[[ ! -e "${PRIV}/bad.header" && -z "$(find "$PRIV" -name '.bad.header.*' -print)" ]] || fail "a failed read left a file"
ok "a malformed, empty or unreadable secret is refused with nothing written and the value not shown"

# The deployer profile goes to the one AWS call.
printf '%s\n' "$FAKE_TOKEN" >"${FAKE_DIR}/secret-string"
reset_fake_logs
run_ok "deployer profile" "${T}/prof.out" "${W[@]}" --out "${PRIV}/prof.header" --deployer-profile scholarchain-tf --execute
[[ "$(aws_calls)" == "--profile scholarchain-tf secretsmanager get-secret-value --secret-id ${SECRET_ARN} --query SecretString --output text" ]] ||
  fail "AWS calls with the deployer profile: $(aws_calls)"
ok "--deployer-profile is passed to the GetSecretValue call only"

echo "PASS: ${PASS} checks (write-api-auth-header.sh; offline, fakes only)"
