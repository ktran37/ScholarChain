#!/usr/bin/env bash
# preflight.sh - rail R2 (BONUS-EMU-WO-01). Every other script sources this file before any aws or
# terraform command; it can also be run on its own (the demo shows it passing and refusing).
#
#   . experiments/aws-emulator/bin/preflight.sh || exit 3      (sourced: returns 3 on refusal)
#   experiments/aws-emulator/bin/preflight.sh                  (run: exits 0 or 3)
#
# It refuses (status 3, one "PREFLIGHT REFUSED [Pnn]" line, nothing run) unless ALL of these hold.
# P01-P07 read only the environment and file names; P08 talks only to 127.0.0.1; P09 is the first
# signed call and goes only to the checked endpoint.
#   P01 the tools aws, jq and curl are on PATH
#   P02 AWS_ENDPOINT_URL is exactly https://127.0.0.1:<port>, port 1..65535
#   P03 no AWS_ENDPOINT_URL_<SERVICE> variable is set (they win over AWS_ENDPOINT_URL and could send
#       one service to AWS) and AWS_IGNORE_CONFIGURED_ENDPOINT_URLS is not set (it would make the
#       SDK ignore AWS_ENDPOINT_URL)
#   P04 no real-credential source: AWS_SESSION_TOKEN, AWS_SECURITY_TOKEN, AWS_ROLE_ARN,
#       AWS_WEB_IDENTITY_TOKEN_FILE and AWS_CONTAINER_CREDENTIALS_* are unset; AWS_PROFILE is unset
#       or "default"; AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY are unset, or equal to the keys in
#       the emulator's own credentials file (compared, never printed)
#   P05 AWS_SHARED_CREDENTIALS_FILE, AWS_CONFIG_FILE and AWS_CA_BUNDLE are the emulator's files for
#       this port: <root>/<port>/emulator_credentials, config and ca.pem, and they exist. <root> is
#       $HOME/.aws/emulator (the documented location); AWS_EMULATOR_FILES_ROOT overrides it (used by
#       the offline tests, which never create a .aws path)
#   P06 AWS_EC2_METADATA_DISABLED is true (no instance-metadata credentials)
#   P07 AWS_REGION is set (and AWS_DEFAULT_REGION, when set, is the same)
#   P08 GET <endpoint>/__admin/health with the emulator CA returns the body "ok"
#   P09 aws sts get-caller-identity --endpoint-url <endpoint> returns Account 000000000000 (a
#       different account is NOT printed: rail R4)
# Sources (quoted in README.md): point-sdk-to-emulator.html ("To point your SDK at a local
# emulator", "To check that you're using the emulator"), cli-reference.html ("Control routes",
# "Local files", "Credentials and authentication").
#
# On success it exports EMU_ENDPOINT, EMU_PORT, EMU_REGION, EMU_FILES_DIR, EMU_CALLER_ARN and
# EMU_PREFLIGHT_AT, and prints "PREFLIGHT PASSED".

_emu_pf_main() {
  # shellcheck source=lib/common.sh
  . "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)/lib/common.sh"

  _emu_refuse() {
    printf 'PREFLIGHT REFUSED [%s]: %s\n' "$1" "$2" >&2
    printf 'Nothing was run. See experiments/aws-emulator/README.md, "Point the shell at the emulator".\n' >&2
    return 3
  }

  local t
  for t in aws jq curl; do
    command -v "$t" >/dev/null 2>&1 || {
      _emu_refuse P01 "required tool not found: $t"
      return 3
    }
  done

  local ep="${AWS_ENDPOINT_URL:-}" port
  if [[ ! "$ep" =~ ^https://127\.0\.0\.1:([0-9]{1,5})$ ]]; then
    _emu_refuse P02 "AWS_ENDPOINT_URL must be exactly https://127.0.0.1:<port> (it is $([[ -n "$ep" ]] && echo 'set to another value' || echo 'unset'))"
    return 3
  fi
  port="${BASH_REMATCH[1]}"
  if ((10#$port < 1 || 10#$port > 65535)); then
    _emu_refuse P02 "AWS_ENDPOINT_URL port must be 1..65535"
    return 3
  fi

  local v
  for v in $(env | sed -n -E 's/^(AWS_ENDPOINT_URL_[A-Za-z0-9_]+)=.*/\1/p'); do
    _emu_refuse P03 "$v is set; a service-specific endpoint wins over AWS_ENDPOINT_URL and could reach AWS. Unset it."
    return 3
  done
  if [[ -n "${AWS_IGNORE_CONFIGURED_ENDPOINT_URLS+x}" ]]; then
    _emu_refuse P03 "AWS_IGNORE_CONFIGURED_ENDPOINT_URLS is set; it makes the SDK ignore AWS_ENDPOINT_URL. Unset it."
    return 3
  fi

  for v in AWS_SESSION_TOKEN AWS_SECURITY_TOKEN AWS_ROLE_ARN AWS_WEB_IDENTITY_TOKEN_FILE \
    AWS_CONTAINER_CREDENTIALS_FULL_URI AWS_CONTAINER_CREDENTIALS_RELATIVE_URI AWS_CONTAINER_AUTHORIZATION_TOKEN; do
    if [[ -n "${!v+x}" ]]; then
      _emu_refuse P04 "$v is set (a real-credential source; the emulator issues no session token). Unset it."
      return 3
    fi
  done
  if [[ -n "${AWS_PROFILE+x}" && "${AWS_PROFILE}" != "default" ]]; then
    _emu_refuse P04 "AWS_PROFILE is set to a profile other than default. Unset it (the emulator config file has only [default])."
    return 3
  fi

  local root="${AWS_EMULATOR_FILES_ROOT:-${HOME}/.aws/emulator}"
  local fdir="${root}/${port}"
  if [[ "${AWS_SHARED_CREDENTIALS_FILE:-}" != "${fdir}/emulator_credentials" ]]; then
    _emu_refuse P05 "AWS_SHARED_CREDENTIALS_FILE must be the emulator's file for port ${port} (<emulator files>/${port}/emulator_credentials)"
    return 3
  fi
  if [[ "${AWS_CONFIG_FILE:-}" != "${fdir}/config" ]]; then
    _emu_refuse P05 "AWS_CONFIG_FILE must be the emulator's file for port ${port} (<emulator files>/${port}/config)"
    return 3
  fi
  if [[ "${AWS_CA_BUNDLE:-}" != "${fdir}/ca.pem" ]]; then
    _emu_refuse P05 "AWS_CA_BUNDLE must be the emulator's certificate for port ${port} (<emulator files>/${port}/ca.pem)"
    return 3
  fi
  local f
  for f in emulator_credentials config ca.pem; do
    if [[ ! -f "${fdir}/${f}" ]]; then
      _emu_refuse P05 "the emulator file ${f} for port ${port} does not exist (is the emulator running with auth on, on this port, with the documented -v mount?)"
      return 3
    fi
  done

  # P04 continued: keys in the environment must be the emulator's (compared, never printed).
  local file_key file_secret
  if [[ -n "${AWS_ACCESS_KEY_ID+x}" || -n "${AWS_SECRET_ACCESS_KEY+x}" ]]; then
    file_key="$(sed -n -E 's/^[[:space:]]*aws_access_key_id[[:space:]]*=[[:space:]]*([^[:space:]]+).*/\1/p' "${fdir}/emulator_credentials" | head -1)"
    file_secret="$(sed -n -E 's/^[[:space:]]*aws_secret_access_key[[:space:]]*=[[:space:]]*([^[:space:]]+).*/\1/p' "${fdir}/emulator_credentials" | head -1)"
    if [[ -z "$file_key" || "${AWS_ACCESS_KEY_ID:-}" != "$file_key" || "${AWS_SECRET_ACCESS_KEY:-}" != "$file_secret" ]]; then
      file_key=""
      file_secret=""
      _emu_refuse P04 "AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY are set and are not the emulator's keys for port ${port}. Unset them (environment keys win over the credentials file)."
      return 3
    fi
    file_key=""
    file_secret=""
  fi

  if [[ "${AWS_EC2_METADATA_DISABLED:-}" != "true" ]]; then
    _emu_refuse P06 "AWS_EC2_METADATA_DISABLED must be true"
    return 3
  fi

  if [[ -z "${AWS_REGION:-}" ]]; then
    _emu_refuse P07 "AWS_REGION must be set (the documented exports use us-east-1)"
    return 3
  fi
  if [[ -n "${AWS_DEFAULT_REGION:-}" && "${AWS_DEFAULT_REGION}" != "${AWS_REGION}" ]]; then
    _emu_refuse P07 "AWS_DEFAULT_REGION differs from AWS_REGION"
    return 3
  fi

  local health
  health="$(curl -sS --max-time 5 --cacert "${AWS_CA_BUNDLE}" "${ep}/__admin/health" 2>/dev/null)"
  if [[ "$health" != "ok" ]]; then
    _emu_refuse P08 "the health route ${ep}/__admin/health did not return ok (is the emulator running on this port?)"
    return 3
  fi

  local ident account arn
  if ! ident="$(aws sts get-caller-identity --endpoint-url "$ep" --region "$AWS_REGION" --output json 2>/dev/null)"; then
    _emu_refuse P09 "aws sts get-caller-identity against ${ep} failed"
    return 3
  fi
  account="$(printf '%s' "$ident" | jq -r '.Account // empty' 2>/dev/null)"
  arn="$(printf '%s' "$ident" | jq -r '.Arn // empty' 2>/dev/null)"
  if [[ "$account" != "$EMU_ACCOUNT_ID" ]]; then
    _emu_refuse P09 "the caller's account is not ${EMU_ACCOUNT_ID} (value withheld: rail R4). The shell does not reach the emulator."
    return 3
  fi

  export EMU_ENDPOINT="$ep" EMU_PORT="$port" EMU_REGION="$AWS_REGION" EMU_FILES_DIR="$fdir"
  EMU_CALLER_ARN="$(printf '%s' "$arn" | emu_redact)"
  EMU_PREFLIGHT_AT="$(emu_utc)"
  export EMU_CALLER_ARN EMU_PREFLIGHT_AT
  printf 'PREFLIGHT PASSED: endpoint %s, account %s, caller %s, region %s, health ok (%s)\n' \
    "$ep" "$account" "$EMU_CALLER_ARN" "$AWS_REGION" "$EMU_PREFLIGHT_AT"
  return 0
}

# Writes the preflight result of this shell (call after a pass) as a raw result file.
emu_preflight_record() {
  jq -n --arg at "${EMU_PREFLIGHT_AT:-}" --arg ep "${EMU_ENDPOINT:-}" --arg port "${EMU_PORT:-}" \
    --arg region "${EMU_REGION:-}" --arg caller "${EMU_CALLER_ARN:-}" \
    '{schema: "aws-emulator-preflight-v1", passed: true, at: $at, endpoint: $ep, port: ($port | tonumber),
      region: $region, account: "000000000000", caller: $caller,
      checks: ["P01 tools", "P02 endpoint https://127.0.0.1:<port>", "P03 no per-service endpoint, no ignore flag",
               "P04 no real-credential source", "P05 emulator files for this port", "P06 IMDS disabled",
               "P07 region", "P08 health ok", "P09 account 000000000000"]}' >"$1"
}

if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
  _emu_pf_main
  exit $?
else
  _emu_pf_main || return 3
fi
