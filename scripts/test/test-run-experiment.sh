#!/usr/bin/env bash
# Offline tests of scripts/run-experiment.sh (decision D5; README Phase 13 work order item 7): the
# manifest schema and its jq validator (every field required, every bound checked, unknown fields
# and unsupported schema keywords refused); a refusal, before the command runs, for each condition
# (dirty tree, manifest not committed at HEAD or outside the repository, invalid manifest,
# non-empty outputDir, approval record missing a line, misnamed, quoting another sha256, id,
# manifest or commit, cost above the record's ceiling); dry run by default; with --execute the
# command runs exactly once (never retried) under its wall-clock timeout, and the run record holds
# the commit, manifest and record sha256s, bounds, Region, UTC times, exit code, timeout flag and
# metric and output locations; exit codes 3 (failed), 4 (timed out), 5 (query count missing or
# above the bound). Runs in a temporary git repository with the fixture manifest; the test writes
# the approval records there (it plays the human; never in this repository).
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
MF=scripts/test/fixtures/experiment-manifest.fixture.json
SCHEMA=scripts/experiment-manifest.schema.json
VAL=scripts/lib/json-schema-subset.jq
BASE_SHA="$(head_of)"
git_repo cat-file blob "HEAD:${MF}" >"${T}/mf-head.json"
MSHA="$(shasum -a 256 "${T}/mf-head.json" | cut -c1-64)"
REC=docs/agent-runs/test/human-gate-experiment-fixture-echo.md
OUT=target/experiments/fixture-echo/output
export FIXTURE_INVOCATIONS="${T}/invocations"

# rec <manifest-sha256> <git-sha> <max-cost> [extra line]: (re)writes and commits the record.
rec() {
  write_record "$REC" "approval: experiment" "experiment-id: fixture-echo" "manifest: ${MF}" \
    "manifest-sha256: $1" "git-sha: $2" "max-cost-usd: $3" ${4:+"$4"}
  commit_all "human: experiment record" >/dev/null
}
rec "$MSHA" "$BASE_SHA" 1
E=(bash scripts/run-experiment.sh --manifest "$MF" --approval-record "$REC")
run_status() { # run_status <out> <cmd...>: prints the exit status
  local out="$1" st=0
  shift
  "$@" >"$out" 2>&1 || st=$?
  echo "$st"
}
invocations() { if [[ -f "$FIXTURE_INVOCATIONS" ]]; then grep -c . "$FIXTURE_INVOCATIONS"; else echo 0; fi; }
fresh() { rm -rf "${REPO}/target/experiments" "$FIXTURE_INVOCATIONS"; unset FIXTURE_MODE FIXTURE_QUERIES; }

# ---------------------------------------------------------------- schema and validator
validate() { jq -r --slurpfile schema "${2:-$SCHEMA}" -f "$VAL" "$1"; }
[[ "$(validate "$MF")" == OK ]] || fail "the fixture manifest does not validate: $(validate "$MF")"
ok "the fixture manifest validates against scripts/experiment-manifest.schema.json"
[[ "$(jq -c '.required | sort' "$SCHEMA")" == "$(jq -c '.properties | keys | sort' "$SCHEMA")" ]] ||
  fail "not every schema property is required"
for f in schemaVersion id description region costBoundUsd wallClockBoundSeconds maxTotalQueries resourceLimits command metricLocations outputDir; do
  jq -e --arg f "$f" '.required | index($f) != null' "$SCHEMA" >/dev/null || fail "the schema does not require ${f}"
  jq --arg f "$f" 'del(.[$f])' "$MF" >"${T}/m.json"
  validate "${T}/m.json" | grep -qxF "\$.${f}: is required" || fail "missing ${f} not reported: $(validate "${T}/m.json")"
done
ok "every field the work order names is required, and a manifest without any one of them is refused"
# bad <jq edit> <expected problem text>
bad() {
  jq "$1" "$MF" >"${T}/m.json"
  validate "${T}/m.json" >"${T}/v.out"
  grep -qF -- "$2" "${T}/v.out" || fail "edit '$1': expected '$2', got: $(cat "${T}/v.out")"
}
bad '.extra = 1' "\$: unknown field 'extra'"
bad '.schemaVersion = "experiment-manifest-v0"' '$.schemaVersion: must be "experiment-manifest-v1"'
bad '.id = "Bad_ID"' '$.id: does not match'
bad '.description = ""' '$.description: shorter than 1'
bad '.region = "useast1"' '$.region: does not match'
bad '.costBoundUsd = 0' '$.costBoundUsd: must be greater than 0'
bad '.costBoundUsd = 25.5' '$.costBoundUsd: above the maximum 25'
bad '.costBoundUsd = "1"' '$.costBoundUsd: must be of type number'
bad '.wallClockBoundSeconds = 1.5' '$.wallClockBoundSeconds: must be of type integer'
bad '.wallClockBoundSeconds = 0' '$.wallClockBoundSeconds: below the minimum 1'
bad '.wallClockBoundSeconds = 86401' '$.wallClockBoundSeconds: above the maximum 86400'
bad '.maxTotalQueries = "10"' '$.maxTotalQueries: must be of type integer'
bad '.maxTotalQueries = 0' '$.maxTotalQueries: below the minimum 1'
bad '.resourceLimits = {}' '$.resourceLimits.maxClients: is required'
bad '.resourceLimits.maxClients = 101' '$.resourceLimits.maxClients: above the maximum 100'
bad '.resourceLimits.other = [1]' '$.resourceLimits.other: must be of type number or string'
bad '.command = []' '$.command: fewer than 1 item(s)'
bad '.command[0] = "/bin/sh"' '$.command[0]: does not match'
bad '.command[0] = "scripts/../../bin/x"' '$.command[0]: does not match'
bad '.command[1] = "a\nb"' '$.command[1]: does not match'
bad '.command = "bash x.sh"' '$.command: must be of type array'
bad '.metricLocations = []' '$.metricLocations: fewer than 1 item(s)'
bad '.metricLocations = ["../x"]' '$.metricLocations[0]: does not match'
bad '.outputDir = "target/../x"' '$.outputDir: does not match'
bad '.outputDir = "/tmp/x"' '$.outputDir: does not match'
bad '.outputDir = "docs/x"' '$.outputDir: does not match'
ok "the validator refuses unknown fields, wrong types and every out-of-range bound, absolute or '..' paths and non-printable argv"
jq '.properties.id.format = "uuid"' "$SCHEMA" >"${T}/schema-x.json"
validate "$MF" "${T}/schema-x.json" | grep -qF '$.id: unsupported schema keyword(s) format' || fail "an unsupported schema keyword was ignored"
ok "a schema keyword outside the supported subset is reported, never silently ignored"

# ---------------------------------------------------------------- dry run (default)
fresh
out="${T}/dry.out"
st="$(run_status "$out" "${E[@]}")"
[[ "$st" == 0 ]] || fail "dry run: exit ${st}: $(tail -n 20 "$out")"
has "$out" "DRY RUN: nothing was run"
has "$out" "timeout -k 30 30 bash scripts/test/fixtures/experiment-fixture-command.sh --label fixture"
has "$out" "manifest committed at HEAD $(head_of); sha256 ${MSHA}"
[[ "$(invocations)" == 0 && ! -e "$OUT" ]] || fail "the dry run ran the command or created the output directory"
ok "without --execute every check runs, the command is printed and nothing runs"

# ---------------------------------------------------------------- execute: success and the run record
fresh
out="${T}/exec.out"
st="$(run_status "$out" "${E[@]}" --execute --report-dir "${T}/run-ok")"
[[ "$st" == 0 ]] || fail "execute: exit ${st}: $(tail -n 20 "$out")"
has "$out" "experiment fixture-echo SUCCEEDED"
[[ "$(invocations)" == 1 ]] || fail "expected one invocation, got $(invocations)"
R="${T}/run-ok/run-record.json"
jq -e --arg head "$(head_of)" --arg base "$BASE_SHA" --arg msha "$MSHA" --arg rsha "$(shasum -a 256 "$REC" | cut -c1-64)" --arg mf "$MF" --arg rec "$REC" '
  .schema == "experiment-run-v1" and .experimentId == "fixture-echo" and .commitSha == $head and .approvedCommitSha == $base
  and .manifestPath == $mf and .manifestSha256 == $msha and .approvalRecordPath == $rec and .approvalRecordSha256 == $rsha
  and .region == "us-east-1" and .costBoundUsd == 0.01 and .wallClockBoundSeconds == 30 and .maxTotalQueries == 10
  and .resourceLimits == {maxClients: 2, maxDurationNote: "fixture only"}
  and .command == ["bash", "scripts/test/fixtures/experiment-fixture-command.sh", "--label", "fixture"]
  and (.startedAt | test("^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$"))
  and (.endedAt | test("Z$")) and .exitCode == 0 and .timedOut == false and .totalQueries == 3 and .queryBoundRespected == true
  and .retried == false and .metricLocations == ["target/experiments/fixture-echo/output/metrics.json", "cloudwatch:ScholarChain/Fixture"]
  and .outputDir == "target/experiments/fixture-echo/output" and .status == "SUCCEEDED"' "$R" >/dev/null ||
  fail "run record: $(cat "$R")"
cmp -s "${T}/run-ok/manifest.json" "${T}/mf-head.json" || fail "the report's manifest copy is not the HEAD blob"
has "${T}/run-ok/command.log" "fixture experiment fixture-echo: region us-east-1, max queries 10, clients 2"
[[ -f "${OUT}/metrics.json" ]] || fail "the command's output is missing"
ok "--execute runs the command once; the run record has commit, manifest and record sha256s, bounds, Region, UTC times, exit code, timeout flag, query count, metric and output locations"
ok "the command gets the bounds in its environment (SC_EXPERIMENT_REGION, SC_EXPERIMENT_MAX_TOTAL_QUERIES, SC_EXPERIMENT_MAX_CLIENTS)"
out="${T}/exec-again.out"
st="$(run_status "$out" "${E[@]}" --execute --report-dir "${T}/run-again")"
[[ "$st" == 1 ]] || fail "rerun into a non-empty outputDir: exit ${st}"
has "$out" "outputDir target/experiments/fixture-echo/output is not empty; raw results are never overwritten"
[[ "$(invocations)" == 1 ]] || fail "the refused rerun ran the command"
ok "a second run into the same, non-empty outputDir is refused before the command runs"

# ---------------------------------------------------------------- execute: failure, missing or exceeded query count
# outcome <label> <env...> -- <expected exit> <expected status>
outcome() {
  local label="$1" want_rc="$2" want_status="$3" st
  shift 3
  fresh
  out="${T}/outcome.out"
  st="$(run_status "$out" env "$@" "${E[@]}" --execute --report-dir "${T}/run-${want_status}")"
  [[ "$st" == "$want_rc" ]] || fail "${label}: exit ${st}, expected ${want_rc}: $(tail -n 10 "$out")"
  [[ "$(jq -r .status "${T}/run-${want_status}/run-record.json")" == "$want_status" ]] || fail "${label}: status $(jq -r .status "${T}/run-${want_status}/run-record.json")"
  [[ "$(invocations)" == 1 ]] || fail "${label}: the command ran $(invocations) times (never retried means once)"
  ok "${label}: exit ${want_rc}, status ${want_status}, the command ran exactly once"
}
outcome "command fails" 3 FAILED FIXTURE_MODE=fail
[[ "$(jq .exitCode "${T}/run-FAILED/run-record.json")" == 7 && "$(jq .retried "${T}/run-FAILED/run-record.json")" == false ]] || fail "failed run record"
outcome "no counters.json" 5 QUERY_BOUND_UNVERIFIED FIXTURE_MODE=nocounters
outcome "query count above maxTotalQueries" 5 QUERY_BOUND_EXCEEDED FIXTURE_QUERIES=11
[[ "$(jq .queryBoundRespected "${T}/run-QUERY_BOUND_EXCEEDED/run-record.json")" == false ]] || fail "queryBoundRespected"
ok "the run record says queryBoundRespected false when the command reports more queries than the bound"

# The wall-clock bound: a committed manifest with a 2 s bound and its own approval record.
jq '.id = "fixture-timeout" | .wallClockBoundSeconds = 2 | .outputDir = "target/experiments/fixture-timeout/output"
  | .metricLocations = ["target/experiments/fixture-timeout/output/metrics.json"]' "$MF" >experiments-fixture-timeout.json
mkdir -p experiments
mv experiments-fixture-timeout.json experiments/fixture-timeout.json
commit_all "manifest: fixture-timeout" >/dev/null
TO_SHA="$(head_of)"
TO_MSHA="$(shasum -a 256 experiments/fixture-timeout.json | cut -c1-64)"
write_record docs/agent-runs/test/human-gate-experiment-fixture-timeout.md "approval: experiment" "experiment-id: fixture-timeout" \
  "manifest: experiments/fixture-timeout.json" "manifest-sha256: ${TO_MSHA}" "git-sha: ${TO_SHA}" "max-cost-usd: 1"
commit_all "human: timeout record" >/dev/null
fresh
export FIXTURE_MODE=hang
out="${T}/timeout.out"
start=$SECONDS
st="$(run_status "$out" bash scripts/run-experiment.sh --manifest experiments/fixture-timeout.json \
  --approval-record docs/agent-runs/test/human-gate-experiment-fixture-timeout.md --execute --report-dir "${T}/run-timeout")"
unset FIXTURE_MODE
((SECONDS - start < 25)) || fail "the timeout did not end the command near its 2 s bound"
[[ "$st" == 4 ]] || fail "timeout: exit ${st}, expected 4: $(tail -n 10 "$out")"
jq -e '.timedOut == true and .status == "TIMED_OUT" and .wallClockBoundSeconds == 2' "${T}/run-timeout/run-record.json" >/dev/null ||
  fail "timeout run record: $(cat "${T}/run-timeout/run-record.json")"
[[ "$(invocations)" == 1 ]] || fail "the timed-out command was retried"
has "$out" "hit the wall-clock bound of 2 s"
ok "a command that runs past wallClockBoundSeconds is stopped by timeout: exit 4, timedOut true, not retried"

# ---------------------------------------------------------------- refusals before the command runs
# refused <label> <message> <cmd...>: exit 1 with the message; the command never ran.
refused() {
  local label="$1" msg="$2" st
  shift 2
  fresh
  st="$(run_status "${T}/refused.out" "$@")"
  [[ "$st" == 1 ]] || fail "${label}: exit ${st}, expected 1: $(tail -n 10 "${T}/refused.out")"
  has "${T}/refused.out" "$msg"
  [[ "$(invocations)" == 0 && ! -e "$OUT" ]] || fail "${label}: the command ran or the output directory was created"
  ok "${label}: refused before the command (${msg})"
}
touch untracked.txt
refused "dirty tree" "source tree is dirty" "${E[@]}" --execute
rm untracked.txt
mkdir -p target
cp "$MF" target/manifest-copy.json
refused "manifest not tracked (gitignored path)" "the manifest is not tracked by git" bash scripts/run-experiment.sh --manifest target/manifest-copy.json --approval-record "$REC"
cp "$MF" "${T}/outside.json"
refused "manifest outside the repository" "the manifest must be inside the repository" bash scripts/run-experiment.sh --manifest "${T}/outside.json" --approval-record "$REC"
refused "manifest missing" "manifest not found" bash scripts/run-experiment.sh --manifest experiments/none.json --approval-record "$REC"
jq 'del(.wallClockBoundSeconds)' "$MF" >experiments/no-bound.json
commit_all "manifest without a wall-clock bound" >/dev/null
refused "manifest without a bound" "does not validate against the schema" bash scripts/run-experiment.sh --manifest experiments/no-bound.json --approval-record "$REC"
has "${T}/refused.out" '$.wallClockBoundSeconds: is required'
refused "no such record" "approval record missing" "${E[@]:0:4}" --approval-record docs/agent-runs/test/human-gate-experiment-none.md
write_record docs/agent-runs/test/human-gate-experiment-other.md "approval: experiment" "experiment-id: fixture-echo" "manifest: ${MF}" \
  "manifest-sha256: ${MSHA}" "git-sha: ${BASE_SHA}" "max-cost-usd: 1"
write_record docs/agent-runs/human-gate-experiment-fixture-echo.md "approval: experiment" "experiment-id: fixture-echo" "manifest: ${MF}" \
  "manifest-sha256: ${MSHA}" "git-sha: ${BASE_SHA}" "max-cost-usd: 1"
write_record docs/agent-runs/test/approval-experiment-fixture-echo.md "approval: experiment"
commit_all "misnamed records" >/dev/null
# From here the approved commit is the current one: the experiments/ manifests committed above are
# outside docs/agent-runs/, so BASE_SHA would be refused for that reason, not the one under test.
APPROVED="$(head_of)"
refused "record for another id" "must be docs/agent-runs/<phase>/human-gate-experiment-fixture-echo.md" "${E[@]:0:4}" --approval-record docs/agent-runs/test/human-gate-experiment-other.md
refused "record outside a phase directory" "must be docs/agent-runs/<phase>/human-gate-experiment-fixture-echo.md" "${E[@]:0:4}" --approval-record docs/agent-runs/human-gate-experiment-fixture-echo.md
refused "record not named human-gate*" "approval record name must match human-gate*.md" "${E[@]:0:4}" --approval-record docs/agent-runs/test/approval-experiment-fixture-echo.md
rec "0000000000000000000000000000000000000000000000000000000000000000" "$APPROVED" 1
refused "record quotes another manifest sha256" "record manifest-sha256 differs from the manifest at HEAD" "${E[@]}" --execute
rec "$MSHA" "$APPROVED" 0
refused "cost bound above the record's max-cost-usd" "costBoundUsd 0.01 exceeds the record's max-cost-usd 0" "${E[@]}" --execute
rec "$MSHA" "1111111111111111111111111111111111111111" 1
refused "record git-sha is not a commit" "is not a commit in this repository" "${E[@]}" --execute
write_record "$REC" "approval: experiment" "experiment-id: other" "manifest: ${MF}" "manifest-sha256: ${MSHA}" "git-sha: ${APPROVED}" "max-cost-usd: 1"
commit_all "record with another id" >/dev/null
refused "record experiment-id differs" "record experiment-id differs from the manifest id fixture-echo" "${E[@]}" --execute
write_record "$REC" "approval: experiment" "experiment-id: fixture-echo" "manifest: experiments/other.json" "manifest-sha256: ${MSHA}" "git-sha: ${APPROVED}" "max-cost-usd: 1"
commit_all "record for another manifest path" >/dev/null
refused "record names another manifest" "record manifest differs from ${MF}" "${E[@]}" --execute
write_record "$REC" "approval: deploy" "experiment-id: fixture-echo" "manifest: ${MF}" "manifest-sha256: ${MSHA}" "git-sha: ${APPROVED}" "max-cost-usd: 1"
commit_all "record of another kind" >/dev/null
refused "record is not an experiment approval" "record lacks 'approval: experiment'" "${E[@]}" --execute
write_record "$REC" "approval: experiment" "experiment-id: fixture-echo" "manifest: ${MF}" "manifest-sha256: ${MSHA}" "git-sha: ${APPROVED}"
commit_all "record without a cost line" >/dev/null
refused "record without max-cost-usd" "exactly one 'max-cost-usd:' line (found 0)" "${E[@]}" --execute
# The command's code changed after the approval: HEAD differs from git-sha outside docs/agent-runs/.
rec "$MSHA" "$APPROVED" 1
echo "# changed after the approval" >>scripts/test/fixtures/experiment-fixture-command.sh
commit_all "code change after approval" >/dev/null
refused "code changed after the approved commit" "differs from the approved source ${APPROVED} outside docs/agent-runs/" "${E[@]}" --execute
has "${T}/refused.out" "  scripts/test/fixtures/experiment-fixture-command.sh"
git_repo revert --no-edit HEAD >/dev/null
fresh
st="$(run_status "${T}/back.out" "${E[@]}")"
[[ "$st" == 0 ]] || fail "after the revert the approved manifest should pass the dry run again: $(tail -n 5 "${T}/back.out")"
ok "with the change reverted (HEAD equals the approved commit outside docs/agent-runs/) the dry run passes again"
echo "x" >>"$REC"
refused "record modified (not committed)" "source tree is dirty" "${E[@]}" --execute
git_repo checkout -q -- "$REC"

# ---------------------------------------------------------------- usage
for args in "" "--manifest ${MF}" "--frobnicate"; do
  # shellcheck disable=SC2086 # word lists on purpose
  st="$(run_status "${T}/usage.out" bash scripts/run-experiment.sh $args)"
  [[ "$st" == 2 ]] || fail "usage '${args}': exit ${st}, expected 2"
done
st="$(run_status "${T}/help.out" bash scripts/run-experiment.sh --help)"
[[ "$st" == 0 ]] || fail "--help exit ${st}"
has "${T}/help.out" "Exit codes: 0 dry run passed"
has "${T}/help.out" "human-gate-experiment-<id>.md"
ok "usage errors exit 2; --help documents the record format and the exit codes"
no_aws_calls "run-experiment.sh"

echo "PASS: ${PASS} checks (scripts/run-experiment.sh; offline, fixture command only)"
