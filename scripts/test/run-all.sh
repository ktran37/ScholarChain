#!/usr/bin/env bash
# run-all.sh - runs every offline script test (scripts/test/test-*.sh and scripts/emr/test-*.sh)
# and prints one PASS/FAIL line per file with its last line. No AWS call, no network, no sbt.
# Usage: scripts/test/run-all.sh [log dir]   (default: target/script-tests)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
LOG_DIR="${1:-${ROOT}/target/script-tests}"
mkdir -p "$LOG_DIR"
failed=0
for t in "${ROOT}"/scripts/test/test-*.sh "${ROOT}"/scripts/emr/test-*.sh; do
  name="$(basename "$t" .sh)"
  status=0
  bash "$t" >"${LOG_DIR}/${name}.log" 2>&1 || status=$?
  if ((status == 0)); then
    echo "PASS ${name}: $(tail -n 1 "${LOG_DIR}/${name}.log")"
  else
    echo "FAIL ${name} (exit ${status}): $(tail -n 1 "${LOG_DIR}/${name}.log")"
    failed=$((failed + 1))
  fi
done
echo "script test files failed: ${failed} (logs in ${LOG_DIR})"
((failed == 0))
