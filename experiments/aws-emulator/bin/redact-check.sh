#!/usr/bin/env bash
# redact-check.sh - read-only check before a results directory is committed (rail R4).
#
#   experiments/aws-emulator/bin/redact-check.sh <results/<UTC>>
#
# Every raw file is already written through emu_redact (bin/lib/common.sh), so this should find
# nothing. It never edits a file: on a finding it prints the file and line NUMBER (never the
# matched text) and exits 4; the human then keeps that run out of the commit (raw results are not
# edited) and reports it. Patterns: emulator access key IDs, AWS-format key IDs, 40 upper-case hex
# runs, unredacted secret/session/key fields, the user's home directory path, 12-digit account IDs
# other than 000000000000.
#
# Account IDs (review BONUS-EMU-WO-01 R1 finding 1): a 12-digit run between ":", "/" or '"'
# delimiters counts, so ARNs, paths and quoted JSON values ("Account":"<12 digits>") are covered.
# 000000000000 (the emulator account) is never a finding. Named AWS-owned principals in the
# ALLOWED list below are reported as INFO, not as findings, and only in their full principal-ARN
# form (the same 12 digits anywhere else are still a finding):
#   arn:aws:iam::127311923021:root  the Elastic Load Balancing account of us-east-1, which the
#     data-lake logs bucket policy names through data.aws_elb_service_account
#     (infra/terraform/modules/data-lake/main.tf:207, :249; the provider's static table; listed for
#     US East (N. Virginia) in the ELB access-log docs,
#     https://docs.aws.amazon.com/elasticloadbalancing/latest/application/enable-access-logging.html).
#     It is public AWS data, not the user's account, so it appears in every Stage 1 plan and state.
set -uo pipefail

ALLOWED=(
  'arn:aws:iam::127311923021:root|Elastic Load Balancing, us-east-1'
)

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"
[[ $# -eq 1 && -d "$1" ]] || emu_usage_error "give one results directory"

found=0
DIR="${1%/}"
patterns=(
  'emulator access key ID|EMULATOR[0-9A-F]{12}'
  'AWS-format key ID|(AKIA|ASIA|AROA|AIDA)[A-Z0-9]{16}'
  '40 upper-case hex|(^|[^0-9A-Za-z])[0-9A-F]{40}([^0-9A-Za-z]|$)'
  'unredacted secret field|"(SecretAccessKey|SessionToken|AccessKeyId|SecretString)"[[:space:]]*:[[:space:]]*"[^[]'
  'unredacted ini key|aws_(secret_access_key|session_token|access_key_id)[[:space:]]*=[[:space:]]*[^[[:space:]]'
  'other 12-digit account ID|(:|/|")[0-9]{12}(:|/|")'
)
infos=0
for p in "${patterns[@]}"; do
  label="${p%%|*}"
  re="${p#*|}"
  while IFS= read -r hit; do
    [[ -n "$hit" ]] || continue
    if [[ "$label" == "other 12-digit account ID" ]]; then
      # Only a 12-digit ID other than the emulator account and the allowed principals counts.
      line="$(sed -n "${hit##*:}p" "${hit%:*}")"
      for a in "${ALLOWED[@]}"; do
        arn="${a%%|*}"
        if [[ "$line" == *"$arn"* ]]; then
          printf 'INFO (AWS-owned principal: %s): %s %s\n' "${a#*|}" "${hit#"${DIR}/"}" "$arn"
          infos=$((infos + 1))
          line="${line//"$arn"/}"
        fi
      done
      others="$(printf '%s\n' "$line" | grep -E -o '(:|/|")[0-9]{12}(:|/|")' | grep -v -c '000000000000' || true)"
      [[ "${others:-0}" -gt 0 ]] || continue
    fi
    printf 'FINDING (%s): %s\n' "$label" "${hit#"${DIR}/"}"
    found=$((found + 1))
  done < <(grep -R -n -E -I -- "$re" "$DIR" 2>/dev/null | cut -d: -f1,2)
done
if [[ -n "${HOME:-}" && "$HOME" != "/" ]]; then
  while IFS= read -r hit; do
    [[ -n "$hit" ]] || continue
    printf 'FINDING (home directory path): %s\n' "${hit#"${DIR}/"}"
    found=$((found + 1))
  done < <(grep -R -n -F -I -- "$HOME" "$DIR" 2>/dev/null | cut -d: -f1,2)
fi
if ((found > 0)); then
  printf 'redact-check: %d finding(s) in %s. Do not commit this run; report it.\n' "$found" "$DIR" >&2
  exit 4
fi
printf 'redact-check: no finding in %s (%d INFO line(s) for allowed AWS-owned principals)\n' "$DIR" "$infos"
