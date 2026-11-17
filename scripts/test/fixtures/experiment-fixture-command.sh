#!/usr/bin/env bash
# experiment-fixture-command.sh - the command of the fixture experiment manifest
# (scripts/test/fixtures/experiment-manifest.fixture.json), for the offline tests of
# scripts/run-experiment.sh only. No network, no AWS. It writes <SC_EXPERIMENT_OUTPUT_DIR>/
# counters.json ({totalQueries}) and metrics.json, and appends one line per invocation to
# $FIXTURE_INVOCATIONS when that is set (the tests check that the runner never retries).
# FIXTURE_MODE: ok (default) | fail (exit 7) | hang (sleeps 60 s; the runner's timeout ends it) |
# nocounters (exit 0 without counters.json). FIXTURE_QUERIES: the totalQueries to report (default 3).
set -euo pipefail
: "${SC_EXPERIMENT_OUTPUT_DIR:?run by scripts/run-experiment.sh only}"
[[ -z "${FIXTURE_INVOCATIONS:-}" ]] || printf '%s %s\n' "${SC_EXPERIMENT_ID:-}" "$*" >>"$FIXTURE_INVOCATIONS"
echo "fixture experiment ${SC_EXPERIMENT_ID:-?}: region ${SC_EXPERIMENT_REGION:-?}, max queries ${SC_EXPERIMENT_MAX_TOTAL_QUERIES:-?}, clients ${SC_EXPERIMENT_MAX_CLIENTS:-?}"
case "${FIXTURE_MODE:-ok}" in
  fail) echo "fixture: failing on purpose" >&2; exit 7 ;;
  hang) exec /bin/sleep 60 ;;
  nocounters) exit 0 ;;
  ok) ;;
  *) echo "fixture: unknown FIXTURE_MODE" >&2; exit 64 ;;
esac
printf '{"totalQueries": %s}\n' "${FIXTURE_QUERIES:-3}" >"${SC_EXPERIMENT_OUTPUT_DIR}/counters.json"
printf '{"p50Ms": 12, "p95Ms": 30, "errors": 0}\n' >"${SC_EXPERIMENT_OUTPUT_DIR}/metrics.json"
