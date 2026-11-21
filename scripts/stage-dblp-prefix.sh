#!/usr/bin/env bash
# stage-dblp-prefix.sh - stage ONE local DBLP prefix file (a prefix of the pinned release
# dblp/snapshot_date=2026-11-01/, made by dataset-engineer under the gitignored datasets/.cache/)
# as the bounded pipeline's DBLP input, create-only (owner: infra-engineer; P15-WO-06, P15-WO-02
# item 2). HUMAN INVOCATION ONLY for --execute: the deployment role has no s3:PutObject, so the
# upload runs with the human's own AWS credentials (infra/terraform/README.md "Deploy order" step 5).
#
# DRY RUN BY DEFAULT: without --execute it reads only the local file (sha256, byte count) and makes
# NO AWS call; it prints the target object and the record lines to sign.
#
# Usage:
#   scripts/stage-dblp-prefix.sh --env course --file datasets/.cache/<prefix>.xml \
#     --object dblp-2026-11-01-prefix-10k.xml [--report-dir <dir>]
#   scripts/stage-dblp-prefix.sh ... --approval-record docs/agent-runs/<phase>/human-gate-stage-<...>.md --execute
#
# Options:
#   --env <course>             required; unknown environments are refused
#   --file <path>              the local prefix file (regular file, not a symlink, 1..MAX_BYTES bytes)
#   --object <name>            object name under bounded-run/<env>/inputs/dblp/; must match
#                              ^dblp-2026-11-01-[A-Za-z0-9._-]+\.xml$ (the rule of
#                              run-bounded-pipeline.sh --dblp-object; a test ties them)
#   --report-dir <dir>         default target/stage-input/<env>-<UTC>/
#   --approval-record <path>   human-written, git-tracked docs/agent-runs/**/human-gate*.md
#   --execute                  upload (create-only)
#
# Approval record keys (each exactly once; lib/common.sh record_value):
#   approval: stage-input
#   environment: course
#   object: dblp-2026-11-01-prefix-10k.xml       (must equal --object)
#   sha256: <64 hex>                             (must equal the local file's sha256)
#   bytes: <n>                                   (must equal the local file's size)
#
# Execute, in order (each step stops on failure):
#   1. read-only head-object of s3://<SC_ARTIFACT_BUCKET>/bounded-run/<env>/inputs/dblp/<object>
#      (--checksum-mode ENABLED). If it exists with the same SHA-256 and size: nothing is written
#      ("already staged, identical"; idempotent rerun). If it exists otherwise, or the head fails
#      for any reason other than 404: refuse (never overwritten).
#   2. put-object --if-none-match "*" --checksum-sha256 <base64 of the local sha256>: S3 writes the
#      object only if the key does not exist (conditional write,
#      https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html) and only if
#      the received bytes have that SHA-256 (a mismatch is refused by S3). ONE request: the AWS
#      CLI's own retries are switched off for it (AWS_MAX_ATTEMPTS=1; "the initial call counts
#      toward the value", https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-retries.html),
#      and this script does not retry. Its timeout is PUT_TIMEOUT_SECONDS (1800 s, KILL 30 s later),
#      not the 120 s of the other calls: the 64 MiB bound then needs about 0.3 Mbit/s; a slower
#      link times out, nothing is retried and S3 keeps no partial object (a single PUT is
#      all-or-nothing). If S3 answers 412 PreconditionFailed (the key exists: another writer, or an
#      earlier attempt of the same request whose answer was lost), the object is read back: the
#      same SHA-256 and size is reported as already present; anything else is refused.
#   3. read-only head-object again: the stored SHA-256 and size must equal the local file's.
# Checksums: the stored ChecksumSHA256 must be the whole-object form (base64 of 32 bytes). A
# composite checksum ("<base64>-<parts>", from a multipart upload, for example a large `aws s3 cp`)
# cannot be compared with a file's sha256 and is refused with a message (never decoded).
# Evidence: <report dir>/stage-record.json (provenance: local file, sha256, bytes, object URI, DBLP
# release, approval record, git HEAD, UTC times, result uploaded|already-present,
# writtenByThisInvocation, counters.objectsWrittenByThisInvocation). The bounded
# pipeline then runs with --dblp-object <object> --dblp-sha256 <sha256>.
#
# Environment variable NAMES: SC_ARTIFACT_BUCKET (terraform output bucket_names.artifact),
# SC_AWS_REGION (or AWS_REGION). Credentials: the caller's own AWS environment; never read,
# printed or stored. Every AWS call runs under timeout: the one put-object under
# PUT_TIMEOUT_SECONDS (1800 s), every head-object under SC_AWS_CALL_TIMEOUT (120 s); KILL 30 s
# after the TERM in both cases.
# Already present (P15-WO-06b, re-review R3): when the object exists with the approved SHA-256 and
# size (found before the put, or read back after a 412), the record says result already-present,
# writtenByThisInvocation false and counters.objectsWrittenByThisInvocation 0, and states that the
# writer is not known: it may be an earlier invocation of this script (for example one whose put
# timed out after S3 had stored the object) or another writer. It never claims who wrote it.
# Lifecycle: everything under bounded-run/ expires after 14 days (data-lake rule); stage again for
# a later run. Nothing is ever deleted by this script.
# Exit codes: 0 dry run, uploaded, or already present and identical; 1 refused or failed.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

readonly DBLP_RELEASE="2026-11-01"
readonly DBLP_OBJECT_RE="^dblp-${DBLP_RELEASE}-[A-Za-z0-9._-]+\\.xml$"
readonly MAX_BYTES=67108864 # 64 MiB: the ~50k prefix comes from the 8 MiB head (datasets/dataset-manifest.yaml)
readonly PREFIX="bounded-run"
readonly PUT_TIMEOUT_SECONDS=1800 # the upload only; every other call keeps SC_AWS_CALL_TIMEOUT (120 s)

ENVIRONMENT=""
FILE=""
OBJECT=""
REPORT_DIR=""
RECORD=""
EXECUTE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --env) ENVIRONMENT="${2:-}"; shift 2 ;;
    --file) FILE="${2:-}"; shift 2 ;;
    --object) OBJECT="${2:-}"; shift 2 ;;
    --report-dir) REPORT_DIR="${2:-}"; shift 2 ;;
    --approval-record) RECORD="${2:-}"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_env "$ENVIRONMENT"
require_tools jq git od base64
[[ "$OBJECT" =~ $DBLP_OBJECT_RE ]] || die "--object must match ${DBLP_OBJECT_RE} (an object of the pinned DBLP release ${DBLP_RELEASE})"
[[ -n "$FILE" ]] || die "--file is required"
[[ ! -L "$FILE" ]] || die "--file must not be a symlink: ${FILE}"
[[ -f "$FILE" && -r "$FILE" ]] || die "--file not found or unreadable: ${FILE}"
BYTES="$(wc -c <"$FILE" | tr -d ' ')"
if ! [[ "$BYTES" =~ ^[0-9]+$ ]] || ((BYTES == 0)); then die "--file is empty: ${FILE}"; fi
((BYTES <= MAX_BYTES)) || die "--file has ${BYTES} bytes, above the bound ${MAX_BYTES} (64 MiB)"
SHA="$(sha256_of "$FILE")"
[[ "$SHA" =~ ^[0-9a-f]{64}$ ]] || die "cannot compute the sha256 of ${FILE}"
# The SHA-256 as S3 takes and returns it (base64 of the 32 bytes).
hex_to_b64() { printf '%b' "$(printf '%s' "$1" | sed 's/../\\x&/g')" | base64 | tr -d '\n'; }
b64_to_hex() { printf '%s' "$1" | base64 --decode 2>/dev/null | od -An -tx1 | tr -d ' \n'; }
B64="$(hex_to_b64 "$SHA")"
[[ "$(b64_to_hex "$B64")" == "$SHA" ]] || die "base64 conversion of the sha256 failed"
FILE_CANON="$(cd "$(dirname "$FILE")" && pwd -P)/$(basename "$FILE")"
FILE_LABEL="${FILE_CANON#"${SC_REPO_ROOT}/"}"
BUCKET="${SC_ARTIFACT_BUCKET:-}"
REGION="${SC_AWS_REGION:-${AWS_REGION:-}}"
[[ -z "$BUCKET" || "$BUCKET" =~ ^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$ ]] || die "SC_ARTIFACT_BUCKET is not an S3 bucket name"
KEY="${PREFIX}/${ENVIRONMENT}/inputs/dblp/${OBJECT}"
URI="s3://${BUCKET:-<SC_ARTIFACT_BUCKET>}/${KEY}"
[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/stage-input/${ENVIRONMENT}-$(date -u +%Y%m%dT%H%M%SZ)"
ok "local file ${FILE_LABEL}: ${BYTES} bytes, sha256 ${SHA}"

echo "== stage-dblp-prefix: $( ((EXECUTE == 1)) && echo EXECUTE || echo 'DRY RUN (no AWS call made)') =="
echo "target object    : ${URI} (create-only; never overwritten or deleted)"
echo "release          : DBLP ${DBLP_RELEASE} (run-bounded-pipeline.sh --sv dblp=${DBLP_RELEASE})"
echo "record lines     : approval: stage-input / environment: ${ENVIRONMENT} / object: ${OBJECT} / sha256: ${SHA} / bytes: ${BYTES}"
echo "then             : scripts/run-bounded-pipeline.sh ... --dblp-object ${OBJECT} --dblp-sha256 ${SHA}"

check_record() {
  check_record_file "$RECORD"
  [[ "$(record_value "$SC_RECORD_CANON" approval)" == "stage-input" ]] || die "record lacks 'approval: stage-input'"
  [[ "$(record_value "$SC_RECORD_CANON" environment)" == "$ENVIRONMENT" ]] || die "record environment differs from --env"
  [[ "$(record_value "$SC_RECORD_CANON" object)" == "$OBJECT" ]] || die "record object differs from --object ${OBJECT}"
  [[ "$(record_value "$SC_RECORD_CANON" sha256)" == "$SHA" ]] || die "record sha256 differs from the local file's ${SHA}; the approved file is not this file"
  [[ "$(record_value "$SC_RECORD_CANON" bytes)" == "$BYTES" ]] || die "record bytes differ from the local file's ${BYTES}"
  ok "approval record ${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}"
}

if ((EXECUTE == 0)); then
  [[ -z "$RECORD" ]] || check_record
  echo "DRY RUN: nothing was uploaded (no AWS call). Pass --approval-record and --execute to stage it."
  exit 0
fi

[[ -n "$BUCKET" ]] || die "unset environment variable: SC_ARTIFACT_BUCKET"
[[ -n "$REGION" ]] || die "unset environment variable: SC_AWS_REGION (or AWS_REGION)"
check_record
require_tools aws timeout
mkdir -p "$REPORT_DIR"
STARTED="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

# head_meta <out file>: 0 and the head-object JSON when the object exists, 2 when S3 says 404, 1
# for any other failure (denied, throttled, timed out: never read as "absent").
head_meta() {
  local rc=0
  aws_t s3api head-object --region "$REGION" --bucket "$BUCKET" --key "$KEY" --checksum-mode ENABLED --output json \
    >"$1" 2>"${REPORT_DIR}/head.err" || rc=$?
  ((rc == 0)) && return 0
  if grep -Eq '\(404\)|Not Found' "${REPORT_DIR}/head.err"; then return 2; fi
  return 1
}

record_json() { # record_json <uploaded|already-present> [<how an existing object was found>]
  jq -n --arg file "$FILE_LABEL" --arg sha "$SHA" --argjson bytes "$BYTES" --arg uri "$URI" --arg release "$DBLP_RELEASE" \
    --arg record "${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}" --arg head "$(head_sha)" --arg env "$ENVIRONMENT" --arg region "$REGION" \
    --arg started "$STARTED" --arg finished "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg result "$1" --arg found "${2:-}" \
    '($result == "uploaded") as $up |
     {schema:"stage-input-v1", tool:"scripts/stage-dblp-prefix.sh", environment:$env, region:$region,
      source:{dataset:"dblp", release:$release, localFile:$file, sha256:$sha, bytes:$bytes},
      output:{uri:$uri, checksumSha256:$sha, createOnly:true}, approvalRecord:$record, gitHead:$head,
      startedAt:$started, finishedAt:$finished, result:$result, writtenByThisInvocation:$up,
      existingObject:(if $up then null else {foundBy:$found, storedSha256EqualsRecord:true, storedBytesEqualRecord:true,
        writer:"unknown",
        note:"this invocation wrote nothing; the stored object has the approved record'"'"'s sha256 and bytes; it may have been written by an earlier invocation of this script (for example one whose put timed out after S3 had stored it) or by another writer; who wrote it is not known"} end),
      counters:{objectsWrittenByThisInvocation:(if $up then 1 else 0 end)}}' \
    >"${REPORT_DIR}/stage-record.json"
}

# check_stored <head json>: the stored object has the local file's SHA-256 (whole-object form) and
# size. A composite checksum dies with its own message; any other mismatch returns 1.
check_stored() {
  local b64 len
  b64="$(jq -r '.ChecksumSHA256 // empty' "$1")"
  len="$(jq -r '.ContentLength // empty' "$1")"
  if [[ "$b64" =~ -[0-9]+$ ]]; then
    die "${URI} has a composite (multipart) SHA-256 checksum '${b64}', which cannot be compared with the file's sha256; it is never overwritten (choose another --object)"
  fi
  [[ "$b64" =~ ^[A-Za-z0-9+/]{43}=$ ]] || return 1
  [[ "$(b64_to_hex "$b64")" == "$SHA" && "$len" == "$BYTES" ]]
}

step "check the target object (read-only)"
st=0
head_meta "${REPORT_DIR}/head-before.json" || st=$?
case "$st" in
  0)
    check_stored "${REPORT_DIR}/head-before.json" ||
      die "${URI} already exists with another content, size or no SHA-256 checksum; it is never overwritten (choose another --object)"
    record_json already-present head-object-before-put
    ok "already present, identical (sha256 ${SHA}, ${BYTES} bytes); this invocation wrote nothing; writer not known (an earlier invocation of this script or another writer); ${REPORT_DIR}/stage-record.json"
    exit 0
    ;;
  2) ok "${URI} does not exist yet" ;;
  *) die "head-object of ${URI} failed (not a 404: denied, throttled or timed out); nothing written; see ${REPORT_DIR}/head.err" ;;
esac

step "upload (create-only, SHA-256 checked by S3; one request, CLI retries off, timeout ${PUT_TIMEOUT_SECONDS} s)"
put_rc=0
timeout --foreground -k "$SC_TIMEOUT_KILL_AFTER" "$PUT_TIMEOUT_SECONDS" env AWS_MAX_ATTEMPTS=1 \
  aws s3api put-object --region "$REGION" --bucket "$BUCKET" --key "$KEY" --body "$FILE_CANON" \
  --if-none-match "*" --checksum-sha256 "$B64" --output json >"${REPORT_DIR}/put.json" 2>"${REPORT_DIR}/put.err" || put_rc=$?
if ((put_rc != 0)); then
  if grep -Eq 'PreconditionFailed|\(412\)' "${REPORT_DIR}/put.err"; then
    # 412: the key exists now. Read it back before saying anything about it.
    st=0
    head_meta "${REPORT_DIR}/head-412.json" || st=$?
    if ((st == 0)) && check_stored "${REPORT_DIR}/head-412.json"; then
      record_json already-present read-back-after-412
      ok "the key exists with the same sha256 ${SHA} and ${BYTES} bytes (412 PreconditionFailed); this invocation wrote nothing; writer not known; ${REPORT_DIR}/stage-record.json"
      exit 0
    fi
    die "put-object of ${URI} was refused with 412 PreconditionFailed: the key exists and does not hold this file (or could not be read back); nothing was overwritten; see ${REPORT_DIR}/put.err"
  fi
  ((put_rc != 124 && put_rc != 137)) ||
    die "put-object of ${URI} timed out after ${PUT_TIMEOUT_SECONDS} s (exit ${put_rc}); not retried; a single PUT stores nothing unless it completes, but S3 may have completed it after the timeout; run this script again: an identical stored object is then recorded as already-present (writer not known), any other is refused"
  die "put-object of ${URI} failed (exit ${put_rc}; BadDigest: the bytes did not match the checksum); not retried; see ${REPORT_DIR}/put.err"
fi

step "verify the stored object (read-only)"
st=0
head_meta "${REPORT_DIR}/head-after.json" || st=$?
if ((st != 0)) || ! check_stored "${REPORT_DIR}/head-after.json"; then
  die "${URI} was written but its stored SHA-256 or size does not match the local file (or could not be read back); do not run the pipeline on it"
fi
record_json uploaded
ok "staged ${URI} (sha256 ${SHA}, ${BYTES} bytes); ${REPORT_DIR}/stage-record.json"
