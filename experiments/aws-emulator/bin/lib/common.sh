# shellcheck shell=bash
# SC2034: EMU_ACCOUNT_ID, EMU_HARD_MAX_MESSAGES and EMU_LAST_ERROR_CODE are read by the sourcing scripts.
# shellcheck disable=SC2034
# Shared helpers for experiments/aws-emulator/bin/*.sh (BONUS-EMU-WO-01). Sourced, never run.
# Bash 3.2 compatible (the macOS /bin/bash): no associative arrays, no mapfile, no ${x,,}.
#
# Exit codes used by every script:
#   0 done   2 usage or argument error (nothing run)   3 preflight refused (nothing run)
#   4 a step failed (raw output kept)   5 a required tool is missing (nothing run)

EMU_ACCOUNT_ID="000000000000"
EMU_HARD_MAX_MESSAGES=1000

EMU_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
EMU_BIN_DIR="$(cd "${EMU_LIB_DIR}/.." && pwd -P)"
EMU_HOME="$(cd "${EMU_BIN_DIR}/.." && pwd -P)"                   # experiments/aws-emulator
EMU_REPO_ROOT="$(cd "${EMU_HOME}/../.." && pwd -P)"
EMU_RESULTS_ROOT="${EMU_RESULTS_ROOT:-${EMU_HOME}/results}"
EMU_TARGET_ROOT="${EMU_TARGET_ROOT:-${EMU_REPO_ROOT}/target/aws-emulator}"

emu_say() { printf '[%s] %s\n' "$(date -u +%H:%M:%SZ)" "$*"; }
emu_warn() { printf 'WARNING: %s\n' "$*" >&2; }
emu_usage_error() {
  printf 'USAGE ERROR: %s\n' "$*" >&2
  exit 2
}
emu_fail() {
  printf 'FAILED: %s\n' "$*" >&2
  exit 4
}

emu_utc() { date -u +%Y-%m-%dT%H:%M:%SZ; }
emu_utc_compact() { date -u +%Y%m%dT%H%M%SZ; }
emu_epoch() { date -u +%s; }

emu_is_uint() { [[ "$1" =~ ^[0-9]+$ ]]; }

# emu_need_value <option> <args...>: the option has a value.
emu_need_value() {
  [[ $# -ge 2 && -n "$2" && "$2" != --* ]] || emu_usage_error "$1 needs a value"
}

# emu_require_tools <tool...>: refuse (exit 5) if one is missing.
emu_require_tools() {
  local t
  for t in "$@"; do
    command -v "$t" >/dev/null 2>&1 || {
      printf 'MISSING TOOL: %s is not installed or not on PATH\n' "$t" >&2
      exit 5
    }
  done
}

emu_sha256() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | cut -d' ' -f1
  else
    sha256sum "$1" | cut -d' ' -f1
  fi
}

# sha256 of a string (UTF-8 bytes, no trailing newline), lowercase hex.
emu_sha256_string() {
  if command -v shasum >/dev/null 2>&1; then
    printf '%s' "$1" | shasum -a 256 | cut -d' ' -f1
  else
    printf '%s' "$1" | sha256sum | cut -d' ' -f1
  fi
}

# Random lowercase hex of N bytes (no external library; /dev/urandom and od).
emu_rand_hex() {
  od -An -tx1 -N"${1:-16}" /dev/urandom | tr -d ' \n'
}

# ------------------------------------------------------------------ redaction (rail R4)
# Every raw result is written THROUGH this filter, so a credential never reaches a results file and
# no raw file is edited afterwards. What it replaces:
#   - emulator access key IDs: EMULATOR + 12 upper-case hex (cli-reference.html, "Credentials and
#     authentication": "It starts with EMULATOR, followed by 12 uppercase hexadecimal characters")
#   - AWS-format access key IDs and unique IDs (AKIA, ASIA, AROA, AIDA and similar + 16 characters),
#     which temporary credentials from AssumeRole use
#   - a standalone run of exactly 40 upper-case hex characters (the emulator's secret key format:
#     "40 uppercase hexadecimal characters"); Git SHAs are lower case and unaffected
#   - the values of JSON fields SecretAccessKey, SessionToken, AccessKeyId, SecretString and of the
#     ini keys aws_access_key_id, aws_secret_access_key, aws_session_token
#   - SigV4 Credential= scopes and x-amz-security-token headers
#   - the user's home directory path, replaced by ~ (it contains the user name)
emu_redact() {
  local home_re
  local -a home_args=()
  if [[ -n "${HOME:-}" && "${HOME}" != "/" ]]; then
    home_re="$(printf '%s' "$HOME" | sed -e 's/[][\.*^$#|+?(){}]/\\&/g')"
    home_args=(-e "s#${home_re}#~#g")
  fi
  sed -E \
    -e 's/EMULATOR[0-9A-F]{12}/[REDACTED-ACCESS-KEY-ID]/g' \
    -e 's/(A3T[A-Z0-9]|AKIA|ASIA|AROA|AIDA|AGPA|AIPA|ANPA|ANVA|APKA)[A-Z0-9]{16}/[REDACTED-KEY-ID]/g' \
    -e 's/(^|[^0-9A-Za-z])[0-9A-F]{40}([^0-9A-Za-z]|$)/\1[REDACTED-40HEX]\2/g' \
    -e 's/("(SecretAccessKey|SessionToken|AccessKeyId|SecretString|secretAccessKey|sessionToken|accessKeyId)"[[:space:]]*:[[:space:]]*")[^"]*"/\1[REDACTED]"/g' \
    -e 's/^([[:space:]]*(aws_access_key_id|aws_secret_access_key|aws_session_token)[[:space:]]*=).*/\1 [REDACTED]/' \
    -e 's/(Credential=)[^,[:space:]]+/\1[REDACTED]/g' \
    -e 's/([Xx]-[Aa]mz-[Ss]ecurity-[Tt]oken[":[:space:]]+)[^",[:space:]]+/\1[REDACTED]/g' \
    ${home_args[@]+"${home_args[@]}"}
}

# emu_run <stdout-file> <stderr-file> <command...>
# Runs the command once; stdout and stderr each pass through emu_redact before they are written.
# The files are created new (noclobber): a raw result is never overwritten. Returns the command's
# exit status.
emu_run() {
  local out="$1" err="$2" rc errtext
  shift 2
  errtext="$( { "$@" | emu_redact >"$out"; exit "${PIPESTATUS[0]}"; } 2>&1)"
  rc=$?
  if [[ -n "$errtext" ]]; then
    printf '%s\n' "$errtext" | emu_redact >"$err"
  else
    : >"$err"
  fi
  return "$rc"
}

# AWS CLI error code from a stderr file ("An error occurred (Code) when calling ...").
emu_error_code() {
  sed -n -E 's/.*An error occurred \(([A-Za-z0-9._:-]+)\).*/\1/p' "$1" | head -1
}

# ------------------------------------------------------------------ results layout
# emu_results_dir <stage>: experiments/aws-emulator/results/<UTC>/<stage>/, created new.
# EMU_RUN_UTC (YYYYMMDDTHHMMSSZ) groups several stages of one session under one <UTC>; otherwise a
# new <UTC> is taken. A stage directory that already exists is refused: raw results are append-only.
emu_results_dir() {
  local stage="$1" run="${EMU_RUN_UTC:-}"
  if [[ -z "$run" ]]; then
    run="$(emu_utc_compact)"
  elif [[ ! "$run" =~ ^20[0-9]{6}T[0-9]{6}Z$ ]]; then
    emu_usage_error "EMU_RUN_UTC must look like 20261119T120000Z"
  fi
  local dir="${EMU_RESULTS_ROOT}/${run}/${stage}"
  if [[ -e "$dir" ]]; then
    printf 'REFUSED: %s already exists; raw results are never overwritten (use a new EMU_RUN_UTC)\n' "$dir" >&2
    exit 2
  fi
  mkdir -p "$dir"
  printf '%s' "$dir"
}

# counters.json for scripts/run-experiment.sh: these experiments make no LLM query.
emu_write_counters() {
  printf '{"totalQueries": 0}\n' >"$1/counters.json"
}

# SHA256SUMS of every file in a stage directory (written last; the file list is the raw result).
emu_write_checksums() {
  local dir="$1" f
  (
    cd "$dir" || exit 4
    for f in $(find . -type f ! -name SHA256SUMS | sed 's#^\./##' | LC_ALL=C sort); do
      printf '%s  %s\n' "$(emu_sha256 "$f")" "$f"
    done
  ) >"$dir/SHA256SUMS"
}

# Provenance block shared by every stage (no secret: versions, commit, paths).
emu_write_provenance() {
  local dir="$1" stage="$2"
  local sha dirty
  sha="$(git -C "$EMU_REPO_ROOT" rev-parse HEAD 2>/dev/null || echo unknown)"
  dirty="$(git -C "$EMU_REPO_ROOT" status --porcelain 2>/dev/null | wc -l | tr -d ' ')"
  jq -n \
    --arg stage "$stage" \
    --arg startedAt "$(emu_utc)" \
    --arg commit "$sha" \
    --arg dirtyFiles "$dirty" \
    --arg script "${0#"${EMU_REPO_ROOT}/"}" \
    --arg endpoint "${EMU_ENDPOINT:-}" \
    --arg region "${EMU_REGION:-}" \
    --arg aws "$(aws --version 2>&1 | head -1)" \
    --arg emulatorVersion "${EMU_EMULATOR_VERSION:-not recorded (set EMU_EMULATOR_VERSION from aws-emulator -v)}" \
    '{schema: "aws-emulator-provenance-v1", stage: $stage, startedAt: $startedAt,
      commitSha: $commit, dirtyFileCount: ($dirtyFiles | tonumber), script: $script,
      endpoint: $endpoint, region: $region, awsCli: $aws, emulatorVersion: $emulatorVersion,
      account: "000000000000", data: "synthetic only", note: "emulator results are not AWS measurements"}' \
    | emu_redact >"$dir/provenance.json"
}

# emu_check_endpoint_arg <value>: the --endpoint-url argument is the preflight-checked endpoint.
emu_check_endpoint_arg() {
  [[ "$1" =~ ^https://127\.0\.0\.1:[0-9]{1,5}$ ]] ||
    emu_usage_error "--endpoint-url must be exactly https://127.0.0.1:<port> for --target emulator (got a different value)"
  [[ "$1" == "${AWS_ENDPOINT_URL:-}" ]] ||
    emu_usage_error "--endpoint-url must equal AWS_ENDPOINT_URL (the endpoint bin/preflight.sh checks)"
}

# emu_check_queue_url <option> <url>: an SQS queue URL of the emulator's account, on the checked
# endpoint's host (so no request can be sent anywhere else, rail R1).
emu_check_queue_url() {
  local opt="$1" url="$2"
  [[ -n "$url" ]] || emu_usage_error "$opt is required"
  [[ "$url" =~ ^https://127\.0\.0\.1:[0-9]{1,5}/[A-Za-z0-9/_.-]{1,200}$ ]] ||
    emu_usage_error "$opt must be an emulator queue URL https://127.0.0.1:<port>/... (from terraform output in results/<UTC>/stage1/outputs.json); a URL on any other host is refused (rail R1)"
  [[ -z "${AWS_ENDPOINT_URL:-}" || "$url" == "${AWS_ENDPOINT_URL}/"* ]] ||
    emu_usage_error "$opt must be on the endpoint ${AWS_ENDPOINT_URL:-}"
}

# emu_out_dir <experiment> <part>: the raw-result directory of one script. Under
# scripts/run-experiment.sh (SC_EXPERIMENT_OUTPUT_DIR set) it is <that dir>/<part>; otherwise
# results/<UTC>/<experiment>/<part>. Never reused.
emu_out_dir() {
  local exp="$1" part="$2" dir
  if [[ -n "${SC_EXPERIMENT_OUTPUT_DIR:-}" ]]; then
    dir="${SC_EXPERIMENT_OUTPUT_DIR}/${part}"
    [[ ! -e "$dir" ]] || {
      printf 'REFUSED: %s already exists; raw results are never overwritten\n' "$dir" >&2
      exit 2
    }
    mkdir -p "$dir"
    printf '%s' "$dir"
  else
    emu_results_dir "${exp}/${part}"
  fi
}

EMU_SCRATCH="${EMU_TARGET_ROOT}/scratch"

# emu_aws_to <stdout-append-file> <stderr-append-file> <aws args...>
# One AWS CLI call to the checked endpoint. Its JSON output (compacted) and its stderr (with a UTC
# prefix) are APPENDED, redacted, to the two files; EMU_LAST_ERROR_CODE holds the CLI error code.
emu_aws_to() {
  local out="$1" err="$2" rc tmp
  shift 2
  mkdir -p "$EMU_SCRATCH"
  tmp="${EMU_SCRATCH}/err.$$.${RANDOM}"
  rm -f "$tmp"
  aws --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json "$@" 2>"$tmp" |
    jq -c . 2>/dev/null | emu_redact >>"$out"
  rc=${PIPESTATUS[0]}
  EMU_LAST_ERROR_CODE=""
  if [[ -s "$tmp" ]]; then
    EMU_LAST_ERROR_CODE="$(emu_error_code "$tmp")"
    { printf '[%s] exit %s: ' "$(emu_utc)" "$rc"; emu_redact <"$tmp"; } >>"$err"
  fi
  rm -f "$tmp"
  return "$rc"
}

# ------------------------------------------------------------------ identity (review R1 finding 2)
# The embedding queue policies (infra/terraform/modules/embedding-worker/main.tf:193-207, :220-226)
# deny SendMessage on the job queue to every principal except the submitter role, and the consume
# actions on both queues to every principal except the worker role. The emulator caller
# (arn:aws:iam::000000000000:user/emulator) is neither, and the emulator "doesn't evaluate ... IAM
# policies and resource-based policies the way AWS does" (what-is-service.html, Limitations).
# --as-role <arn> makes a script sign its SQS calls with that role's temporary credentials
# (sts assume-role at the checked endpoint). Every run writes identity.json saying which identity
# it used and whether that identity is the one the queue policy names for those calls
# (policyNamed). The label is computed from the role name, never assumed (review R2 finding N2).
#
# Review R2 finding N1: an assume counts only if AccessKeyId, SecretAccessKey and SessionToken are
# all non-empty AND sts get-caller-identity with those credentials returns
# arn:aws:sts::000000000000:assumed-role/<role name>/...; otherwise it is assume-failed
# (EmptyCredentials or CallerMismatch) and nothing is exported, so the CLI can never fall back to
# the emulator's credentials file while identity.json claims a role.

# Role-name suffixes of the two principals the queue policies name (the module's role names:
# "${name_prefix}-embedding-job-submitter", main.tf:235; "${name_prefix}-embedding-worker-task", :271).
EMU_SUBMITTER_SUFFIX="-embedding-job-submitter"
EMU_WORKER_SUFFIX="-embedding-worker-task"
EMU_NOT_EVIDENCE="The emulator does not evaluate resource policies the way AWS does (what-is-service.html, Limitations), so a clean result is not evidence that the queue policy allows the calls on AWS."

# emu_check_role_arg <value> [option name]: an IAM role ARN of the emulator account.
emu_check_role_arg() {
  [[ "$1" =~ ^arn:aws:iam::000000000000:role/[A-Za-z0-9+=,.@_/-]{1,128}$ ]] ||
    emu_usage_error "${2:---as-role} must be an IAM role ARN of account 000000000000 (terraform output embedding_submitter_role_arn or embedding_worker_role_arn in results/<UTC>/stage1/outputs.json)"
}

# emu_policy_label <kind> <identity> [role ARN]
# kind: submitter (SendMessage on the job queue), worker (receive, delete and visibility changes on
# both queues) or none (calls the queue policies do not restrict). Sets EMU_POLICY_NAMED (true,
# false or null) and EMU_POLICY_NOTE.
emu_policy_label() {
  local kind="$1" ident="$2" role="${3:-}" name suffix action
  case "$kind" in
    submitter) suffix="$EMU_SUBMITTER_SUFFIX" action="SendMessage on the job queue (modules/embedding-worker/main.tf:193-199)" ;;
    worker) suffix="$EMU_WORKER_SUFFIX" action="receive, delete and ChangeMessageVisibility on both queues (modules/embedding-worker/main.tf:201-207, :220-226)" ;;
    *)
      EMU_POLICY_NAMED="null"
      EMU_POLICY_NOTE="${EMU_NONE_NOTE:-These calls are not restricted by the queue policies (which deny only SendMessage and the consume actions); on AWS the caller still needs an IAM grant for them.}"
      return 0
      ;;
  esac
  name="${role##*/}"
  if [[ "$ident" == "assumed-role" && "$name" == *"$suffix" ]]; then
    EMU_POLICY_NAMED="true"
    EMU_POLICY_NOTE="This is the role the queue policy names for ${action}. ${EMU_NOT_EVIDENCE}"
  elif [[ "$ident" == "assumed-role" ]]; then
    EMU_POLICY_NAMED="false"
    EMU_POLICY_NOTE="This is NOT the role the queue policy names for ${action} (it names the role ending in ${suffix}); on AWS the policy would deny these calls. ${EMU_NOT_EVIDENCE}"
  else
    EMU_POLICY_NAMED="false"
    EMU_POLICY_NOTE="The emulator caller is NOT the role the queue policy names for ${action} (it names the role ending in ${suffix}). This run bypasses the queue policy, so a clean result is not evidence that the calls pass the queue policy on AWS. Use the Stage 1 output embedding_submitter_role_arn or embedding_worker_role_arn."
  fi
}

# emu_assume <results dir> <role ARN> <session name> <stderr file name>
# On success sets EMU_A_KEY, EMU_A_SECRET, EMU_A_TOKEN (in memory only), EMU_A_EXP and EMU_A_CALLER
# (redacted) and returns 0. On failure clears them, sets EMU_A_CODE (the CLI error code,
# EmptyCredentials or CallerMismatch) and returns 4. Exports nothing.
emu_assume() {
  local dir="$1" role="$2" session="$3" errname="$4" creds tmp raw
  EMU_A_KEY="" EMU_A_SECRET="" EMU_A_TOKEN="" EMU_A_EXP="" EMU_A_CALLER="" EMU_A_CODE=""
  mkdir -p "$EMU_SCRATCH"
  tmp="${EMU_SCRATCH}/assume.$$.${RANDOM}"
  rm -f "$tmp"
  if ! creds="$(aws sts assume-role --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json \
    --role-arn "$role" --role-session-name "$session" 2>"$tmp")"; then
    EMU_A_CODE="$(emu_error_code "$tmp")"
    EMU_A_CODE="${EMU_A_CODE:-unknown}"
    emu_redact <"$tmp" >"$dir/$errname"
    rm -f "$tmp"
    return 4
  fi
  rm -f "$tmp"
  EMU_A_KEY="$(printf '%s' "$creds" | jq -r '.Credentials.AccessKeyId // empty' 2>/dev/null)"
  EMU_A_SECRET="$(printf '%s' "$creds" | jq -r '.Credentials.SecretAccessKey // empty' 2>/dev/null)"
  EMU_A_TOKEN="$(printf '%s' "$creds" | jq -r '.Credentials.SessionToken // empty' 2>/dev/null)"
  EMU_A_EXP="$(printf '%s' "$creds" | jq -r '.Credentials.Expiration // ""' 2>/dev/null)"
  creds=""
  if [[ -z "$EMU_A_KEY" || -z "$EMU_A_SECRET" || -z "$EMU_A_TOKEN" ]]; then
    EMU_A_KEY="" EMU_A_SECRET="" EMU_A_TOKEN="" EMU_A_CODE="EmptyCredentials"
    return 4
  fi
  # The caller check uses the new credentials for this one command only (prefix assignments).
  raw="$(AWS_ACCESS_KEY_ID="$EMU_A_KEY" AWS_SECRET_ACCESS_KEY="$EMU_A_SECRET" AWS_SESSION_TOKEN="$EMU_A_TOKEN" \
    aws sts get-caller-identity --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json 2>/dev/null |
    jq -r '.Arn // ""' 2>/dev/null)"
  EMU_A_CALLER="$(printf '%s' "$raw" | emu_redact)"
  if [[ "$raw" != "arn:aws:sts::000000000000:assumed-role/${role##*/}/"* ]]; then
    EMU_A_KEY="" EMU_A_SECRET="" EMU_A_TOKEN="" EMU_A_CODE="CallerMismatch"
    return 4
  fi
  return 0
}

# emu_identity_entry <identity> <role> <caller> <expiration> <kind>: one identity as JSON.
emu_identity_entry() {
  emu_policy_label "$5" "$1" "$2"
  jq -cn --arg i "$1" --arg r "$2" --arg c "$3" --arg e "$4" --argjson p "$EMU_POLICY_NAMED" --arg n "$EMU_POLICY_NOTE" '
    {identity: $i} + (if $r == "" then {} else {roleArn: $r} end) + {callerArn: $c}
    + (if $i == "assumed-role" then {credentialsExpiration: $e, credentials: "temporary, in memory only, never written"} else {} end)
    + {policyNamed: $p, queuePolicy: $n}'
}

# emu_use_identity <results dir> <role ARN or empty> <session name> <kind> [note for kind none]
# For a script with ONE identity. Empty role: records the emulator caller. A role: emu_assume, then
# exports its temporary credentials into THIS process's environment only. Writes
# <dir>/identity.json either way ({mode: ...} plus the entry fields). Returns 4 if the assume fails
# (no fallback to the emulator caller).
emu_use_identity() {
  local dir="$1" role="$2" session="$3" kind="$4" entry
  EMU_NONE_NOTE="${5:-}"
  if [[ -z "$role" ]]; then
    entry="$(emu_identity_entry emulator-user "" "${EMU_CALLER_ARN:-}" "" "$kind")"
    printf '%s' "$entry" | jq '{schema: "aws-emulator-identity-v1", mode: .identity} + del(.identity)' >"$dir/identity.json"
    emu_say "identity: the emulator caller (${EMU_CALLER_ARN:-unknown}); policy-named: $(printf '%s' "$entry" | jq -r '.policyNamed')"
    return 0
  fi
  if ! emu_assume "$dir" "$role" "$session" assume-role.err; then
    jq -n --arg r "$role" --arg code "$EMU_A_CODE" --arg c "${EMU_A_CALLER:-}" \
      '{schema: "aws-emulator-identity-v1", mode: "assume-failed", roleArn: $r, errorCode: $code,
        callerSeen: (if $c == "" then null else $c end),
        note: "nothing was sent with any identity (no fallback to the emulator caller)"}' >"$dir/identity.json"
    printf 'FAILED: sts assume-role %s: %s\n' "$role" "$EMU_A_CODE" >&2
    return 4
  fi
  export AWS_ACCESS_KEY_ID="$EMU_A_KEY" AWS_SECRET_ACCESS_KEY="$EMU_A_SECRET" AWS_SESSION_TOKEN="$EMU_A_TOKEN"
  EMU_A_KEY="" EMU_A_SECRET="" EMU_A_TOKEN=""
  entry="$(emu_identity_entry assumed-role "$role" "$EMU_A_CALLER" "$EMU_A_EXP" "$kind")"
  printf '%s' "$entry" | jq '{schema: "aws-emulator-identity-v1", mode: .identity} + del(.identity)' >"$dir/identity.json"
  emu_say "identity: assumed ${role} (caller ${EMU_A_CALLER}); policy-named: $(printf '%s' "$entry" | jq -r '.policyNamed')"
  return 0
}

# emu_check_target <value>: only the emulator is a target in this harness (rails R1, R5).
emu_check_target() {
  case "$1" in
    emulator) ;;
    aws) emu_usage_error "--target aws is disabled in this harness (rails R1 and R5: never real AWS). A Phase 15 work order with a human cost approval enables it." ;;
    *) emu_usage_error "--target must be emulator" ;;
  esac
}
