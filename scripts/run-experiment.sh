#!/usr/bin/env bash
# run-experiment.sh - runs ONE approved experiment manifest, once, under its bounds (owner:
# infra-engineer; decision D5; README Phase 13 work order item 7; run-status.md override O4: Phase
# 13 ships the runner, the schema and a test fixture; no real manifest exists or is run, the real
# manifests are experiment-engineer's in Phase 15).
#
# Usage:
#   scripts/run-experiment.sh --manifest <repo-relative manifest.json>
#     --approval-record docs/agent-runs/<phase>/human-gate-experiment-<id>.md
#     [--report-dir <dir>] [--execute]
#   scripts/run-experiment.sh --help
#
# DRY RUN BY DEFAULT: every check below runs and the command is printed; nothing is run. With
# --execute the command runs once.
#
# Checks, in order (each prints a "::step::" marker; any failure refuses before the command runs):
#   1. the source tree is clean (git status, untracked files included);
#   2. the manifest is a git-tracked file committed at HEAD; its sha256 is taken from the HEAD blob
#      (git cat-file), and the working copy must have the same sha256;
#   3. the manifest (the HEAD blob) validates against scripts/experiment-manifest.schema.json
#      (scripts/lib/json-schema-subset.jq, jq only), which requires every bound: costBoundUsd (at
#      most 25), wallClockBoundSeconds, maxTotalQueries (the LLM-cost bound at 50 and 100
#      clients), resourceLimits.maxClients (1..100), region, command (argv), metricLocations and
#      outputDir; outputDir must not exist or must be empty (raw results are never overwritten);
#   4. the approval record (human-written; this script never writes it) is a git-tracked,
#      unmodified file named exactly docs/agent-runs/<phase>/human-gate-experiment-<id>.md (that
#      name is guard-protected against agent writes) with these key: value lines, each once:
#        approval: experiment
#        experiment-id: <id>                     (the manifest's id)
#        manifest: <repo-relative manifest path>
#        manifest-sha256: <sha256 of the manifest at HEAD>
#        git-sha: <40-hex commit the manifest and the command's code were approved at>
#        max-cost-usd: <n>                       (the manifest's costBoundUsd must not exceed it)
#      git-sha must be HEAD or an ancestor whose only differences from HEAD are under
#      docs/agent-runs/ (lib/common.sh require_source_sha: the human commits the record after
#      the manifest, so HEAD is the next commit).
#
# With --execute: creates outputDir, then runs the manifest's argv from the repository root, not
# through a shell, under `timeout -k 30 <wallClockBoundSeconds>`, with stdout and stderr in
# <report dir>/command.log, and these variables added to the environment: SC_EXPERIMENT_ID,
# SC_EXPERIMENT_OUTPUT_DIR (absolute), SC_EXPERIMENT_MAX_TOTAL_QUERIES,
# SC_EXPERIMENT_MAX_CLIENTS, SC_EXPERIMENT_WALL_CLOCK_SECONDS, SC_EXPERIMENT_COST_BOUND_USD,
# SC_EXPERIMENT_REGION and AWS_REGION. The command is never retried, whatever its result. The
# command must honour SC_EXPERIMENT_MAX_TOTAL_QUERIES and report {"totalQueries": <n>} in
# <outputDir>/counters.json; the runner checks n <= maxTotalQueries afterwards (it cannot stop a
# command that ignores the cap; the wall-clock timeout is the hard stop).
#
# Run record (JSON), written on every path after the command started:
# <report dir>/run-record.json (default report dir target/experiments/<id>/<UTC>/) with commitSha,
# manifestPath, manifestSha256, approvalRecordPath, approvalRecordSha256, region, costBoundUsd,
# wallClockBoundSeconds, maxTotalQueries, resourceLimits, command, startedAt, endedAt (UTC),
# elapsedSeconds, exitCode, timedOut, totalQueries, queryBoundRespected, metricLocations,
# outputDir, commandLog and status. A copy of the manifest (HEAD blob) is kept as manifest.json.
#
# Exit codes: 0 dry run passed, or the command ran and exited 0 within every bound; 1 refused
# (nothing was run); 2 usage error; 3 the command exited non-zero; 4 the command hit the
# wall-clock bound (timedOut true); 5 the command exited 0 but counters.json is missing or
# invalid, or totalQueries exceeds maxTotalQueries.
# No AWS call is made by this script itself; the command may make its own (Phase 15 and later).
# Prints no secret; needs no environment variable.
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
usage_error() {
  echo "::fail:: $*" >&2
  exit 2
}

readonly SCHEMA="${SC_REPO_ROOT}/scripts/experiment-manifest.schema.json"
readonly VALIDATOR="${SC_REPO_ROOT}/scripts/lib/json-schema-subset.jq"
readonly KILL_AFTER_SECONDS=30

need_value() { [[ $# -ge 2 && -n "$2" ]] || usage_error "$1 needs a value"; }

MANIFEST=""
RECORD=""
REPORT_DIR=""
EXECUTE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --manifest) need_value "$@"; MANIFEST="$2"; shift 2 ;;
    --approval-record) need_value "$@"; RECORD="$2"; shift 2 ;;
    --report-dir) need_value "$@"; REPORT_DIR="$2"; shift 2 ;;
    --execute) EXECUTE=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) usage_error "unknown argument: $1 (see --help)" ;;
  esac
done
[[ -n "$MANIFEST" ]] || usage_error "--manifest is required"
[[ -n "$RECORD" ]] || usage_error "--approval-record is required"

step "check inputs"
require_tools git jq timeout
[[ -f "$SCHEMA" && -f "$VALIDATOR" ]] || die "missing ${SCHEMA#"${SC_REPO_ROOT}/"} or ${VALIDATOR#"${SC_REPO_ROOT}/"}"
[[ -f "$MANIFEST" && ! -L "$MANIFEST" ]] || die "manifest not found, or a symlink: ${MANIFEST}"
MANIFEST_CANON="$(cd "$(dirname "$MANIFEST")" && pwd -P)/$(basename "$MANIFEST")"
[[ "$MANIFEST_CANON" == "${SC_REPO_ROOT}/"* ]] || die "the manifest must be inside the repository (got ${MANIFEST_CANON})"
MANIFEST_REL="${MANIFEST_CANON#"${SC_REPO_ROOT}/"}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
ok "manifest ${MANIFEST_REL}"

step "check source tree"
require_clean_tree
HEAD="$(head_sha)"

step "check that the manifest is committed at HEAD"
git -C "$SC_REPO_ROOT" ls-files --error-unmatch -- "$MANIFEST_REL" >/dev/null 2>&1 ||
  die "the manifest is not tracked by git (commit it first): ${MANIFEST_REL}"
git -C "$SC_REPO_ROOT" cat-file blob "HEAD:${MANIFEST_REL}" >"${WORK}/manifest.json" 2>/dev/null ||
  die "the manifest is not in the HEAD commit: ${MANIFEST_REL}"
MANIFEST_SHA="$(sha256_of "${WORK}/manifest.json")"
[[ "$(sha256_of "$MANIFEST_CANON")" == "$MANIFEST_SHA" ]] || die "the manifest differs from its HEAD version: ${MANIFEST_REL}"
ok "manifest committed at HEAD ${HEAD}; sha256 ${MANIFEST_SHA}"

step "validate the manifest (scripts/experiment-manifest.schema.json)"
jq empty "${WORK}/manifest.json" 2>/dev/null || die "the manifest is not valid JSON"
jq empty "$SCHEMA" 2>/dev/null || die "the schema is not valid JSON"
verdict="$(jq -r --slurpfile schema "$SCHEMA" -f "$VALIDATOR" "${WORK}/manifest.json")" || die "the manifest validator failed"
if [[ "$verdict" != "OK" ]]; then
  printf '  %s\n' "$verdict" >&2
  die "the manifest does not validate against the schema (problems above)"
fi
m() { jq -r "$1" "${WORK}/manifest.json"; }
ID="$(m .id)"
REGION="$(m .region)"
COST="$(m .costBoundUsd)"
WALL="$(m .wallClockBoundSeconds)"
MAXQ="$(m .maxTotalQueries)"
CLIENTS="$(m .resourceLimits.maxClients)"
OUT_REL="$(m .outputDir)"
OUT_DIR="${SC_REPO_ROOT}/${OUT_REL}"
CMD=()
while IFS= read -r -d '' a; do CMD+=("$a"); done < <(jq -j '.command[] | (., "\u0000")' "${WORK}/manifest.json")
((${#CMD[@]} == $(m '.command | length'))) || die "could not read the command argv"
if [[ -e "$OUT_DIR" ]]; then
  [[ -d "$OUT_DIR" && ! -L "$OUT_DIR" ]] || die "outputDir ${OUT_REL} exists and is not a directory"
  [[ -z "$(ls -A "$OUT_DIR")" ]] || die "outputDir ${OUT_REL} is not empty; raw results are never overwritten (use a new outputDir)"
fi
ok "manifest ${ID}: region ${REGION}; cost bound ${COST} USD; wall clock ${WALL} s; max ${MAXQ} queries; max ${CLIENTS} clients; output ${OUT_REL}"

step "check approval record"
check_record_file "$RECORD"
record_rel="${SC_RECORD_CANON#"${SC_REPO_ROOT}/docs/agent-runs/"}"
[[ "$record_rel" =~ ^[^/]+/human-gate-experiment-${ID}\.md$ ]] ||
  die "the approval record must be docs/agent-runs/<phase>/human-gate-experiment-${ID}.md (got ${SC_RECORD_CANON#"${SC_REPO_ROOT}/"})"
[[ "$(record_value "$SC_RECORD_CANON" approval)" == "experiment" ]] || die "record lacks 'approval: experiment'"
[[ "$(record_value "$SC_RECORD_CANON" experiment-id)" == "$ID" ]] || die "record experiment-id differs from the manifest id ${ID}"
[[ "$(record_value "$SC_RECORD_CANON" manifest)" == "$MANIFEST_REL" ]] || die "record manifest differs from ${MANIFEST_REL}"
[[ "$(record_value "$SC_RECORD_CANON" manifest-sha256)" == "$MANIFEST_SHA" ]] ||
  die "record manifest-sha256 differs from the manifest at HEAD (${MANIFEST_SHA}); the approved manifest is not this one"
require_source_sha "$(record_value "$SC_RECORD_CANON" git-sha)"
APPROVED_SHA="$SC_SOURCE_SHA"
MAX_COST="$(record_value "$SC_RECORD_CANON" max-cost-usd)"
[[ "$MAX_COST" =~ ^[0-9]+(\.[0-9]{1,2})?$ ]] || die "max-cost-usd must be numeric"
awk -v a="$COST" -v b="$MAX_COST" 'BEGIN { exit !(a + 0 <= b + 0) }' || die "the manifest's costBoundUsd ${COST} exceeds the record's max-cost-usd ${MAX_COST}"
RECORD_REL="${SC_RECORD_CANON#"${SC_REPO_ROOT}/"}"
RECORD_SHA="$(sha256_of "$SC_RECORD_CANON")"
ok "approval record ${RECORD_REL} (sha256 ${RECORD_SHA}; approved commit ${APPROVED_SHA}; cost bound ${COST} <= ${MAX_COST} USD)"

if ((EXECUTE == 0)); then
  echo "DRY RUN: nothing was run. With --execute, once (never retried), from the repository root:"
  printf '  timeout -k %s %s' "$KILL_AFTER_SECONDS" "$WALL"
  printf ' %q' "${CMD[@]}"
  echo
  exit 0
fi

[[ -n "$REPORT_DIR" ]] || REPORT_DIR="${SC_REPO_ROOT}/target/experiments/${ID}/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$REPORT_DIR"
REPORT_DIR="$(cd "$REPORT_DIR" && pwd -P)"
[[ -z "$(ls -A "$REPORT_DIR")" ]] || die "--report-dir ${REPORT_DIR} is not empty"
cp "${WORK}/manifest.json" "${REPORT_DIR}/manifest.json"
mkdir -p "$OUT_DIR"
LOG="${REPORT_DIR}/command.log"

step "run the experiment command (once; timeout ${WALL} s)"
STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
start=$SECONDS
set +e
(
  cd "$SC_REPO_ROOT" &&
    SC_EXPERIMENT_ID="$ID" SC_EXPERIMENT_OUTPUT_DIR="$OUT_DIR" SC_EXPERIMENT_MAX_TOTAL_QUERIES="$MAXQ" \
      SC_EXPERIMENT_MAX_CLIENTS="$CLIENTS" SC_EXPERIMENT_WALL_CLOCK_SECONDS="$WALL" SC_EXPERIMENT_COST_BOUND_USD="$COST" \
      SC_EXPERIMENT_REGION="$REGION" AWS_REGION="$REGION" \
      timeout -k "$KILL_AFTER_SECONDS" "$WALL" "${CMD[@]}"
) >"$LOG" 2>&1 </dev/null
rc=$?
set -e
ELAPSED=$((SECONDS - start))
ENDED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
TIMED_OUT=false
if ((rc == 124)) || { ((rc == 137)) && ((ELAPSED >= WALL)); }; then TIMED_OUT=true; fi

TOTAL="null"
BOUND_OK="null"
if [[ -f "${OUT_DIR}/counters.json" ]] && jq -e '(.totalQueries | type) == "number" and .totalQueries >= 0 and .totalQueries == (.totalQueries | floor)' \
  "${OUT_DIR}/counters.json" >/dev/null 2>&1; then
  TOTAL="$(jq '.totalQueries' "${OUT_DIR}/counters.json")"
  if ((TOTAL <= MAXQ)); then BOUND_OK=true; else BOUND_OK=false; fi
fi

if [[ "$TIMED_OUT" == true ]]; then
  STATUS="TIMED_OUT"
  EXIT=4
elif ((rc != 0)); then
  STATUS="FAILED"
  EXIT=3
elif [[ "$BOUND_OK" != true ]]; then
  STATUS="QUERY_BOUND_UNVERIFIED"
  [[ "$BOUND_OK" != false ]] || STATUS="QUERY_BOUND_EXCEEDED"
  EXIT=5
else
  STATUS="SUCCEEDED"
  EXIT=0
fi

jq -n --arg id "$ID" --arg sha "$HEAD" --arg approved "$APPROVED_SHA" --arg mpath "$MANIFEST_REL" --arg msha "$MANIFEST_SHA" \
  --arg rpath "$RECORD_REL" --arg rsha "$RECORD_SHA" --arg start "$STARTED_AT" --arg end "$ENDED_AT" \
  --argjson elapsed "$ELAPSED" --argjson rc "$rc" --argjson timedOut "$TIMED_OUT" --argjson total "$TOTAL" \
  --argjson boundOk "$BOUND_OK" --arg status "$STATUS" --arg log "${LOG#"${SC_REPO_ROOT}/"}" \
  --slurpfile m "${WORK}/manifest.json" \
  '$m[0] as $man | {schema: "experiment-run-v1", experimentId: $id, commitSha: $sha, approvedCommitSha: $approved,
    manifestPath: $mpath, manifestSha256: $msha, approvalRecordPath: $rpath, approvalRecordSha256: $rsha,
    region: $man.region, costBoundUsd: $man.costBoundUsd, wallClockBoundSeconds: $man.wallClockBoundSeconds,
    maxTotalQueries: $man.maxTotalQueries, resourceLimits: $man.resourceLimits, command: $man.command,
    startedAt: $start, endedAt: $end, elapsedSeconds: $elapsed, exitCode: $rc, timedOut: $timedOut,
    totalQueries: $total, queryBoundRespected: $boundOk, retried: false,
    metricLocations: $man.metricLocations, outputDir: $man.outputDir, commandLog: $log, status: $status}' \
  >"${REPORT_DIR}/run-record.json"
echo "run record: ${REPORT_DIR}/run-record.json"
fail_with() { # fail_with <exit code> <message>: like die, with the documented exit code
  echo "::fail:: $2" >&2
  exit "$1"
}
case "$STATUS" in
  SUCCEEDED) ok "experiment ${ID} SUCCEEDED in ${ELAPSED} s; ${TOTAL} of ${MAXQ} queries; output ${OUT_REL}" ;;
  TIMED_OUT) fail_with "$EXIT" "experiment ${ID} hit the wall-clock bound of ${WALL} s (exit ${rc}); not retried; log ${LOG}" ;;
  FAILED) fail_with "$EXIT" "experiment ${ID} exited ${rc}; not retried; log ${LOG}" ;;
  QUERY_BOUND_EXCEEDED) fail_with "$EXIT" "experiment ${ID} reported ${TOTAL} queries, above maxTotalQueries ${MAXQ}" ;;
  *) fail_with "$EXIT" "experiment ${ID} exited 0 but ${OUT_REL}/counters.json with an integer totalQueries is missing; the query bound is unverified" ;;
esac
exit "$EXIT"
