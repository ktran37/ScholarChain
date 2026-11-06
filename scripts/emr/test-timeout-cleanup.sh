#!/usr/bin/env bash
# Local regression test: execute the production timeout branch and EXIT cleanup with a shell
# AWS double. No CLI, credentials, approval record, cluster or network access is used.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TEST_DIR="$(mktemp -d)"
trap 'rm -rf "$TEST_DIR"' EXIT

# Extract the actual branch and cleanup function rather than maintaining a second implementation.
awk '/^cleanup\(\) \{/ { copying=1 } copying { print } copying && /^\}/ { exit }' \
  "$ROOT/scripts/run-bounded-pipeline.sh" >"$TEST_DIR/cleanup.sh"
awk '/^if \(\(BOUND_EXCEEDED == 1\)\); then/ { copying=1 } copying { print } copying && /^fi$/ { exit }' \
  "$ROOT/scripts/run-bounded-pipeline.sh" >"$TEST_DIR/timeout.sh"
[[ -s "$TEST_DIR/cleanup.sh" && -s "$TEST_DIR/timeout.sh" ]]

run_case() {
  local waiter_status="$1" expected_retries="$2" expected_message="$3"
  local case_dir="$TEST_DIR/case-$waiter_status" status=0 retries
  mkdir -p "$case_dir/work"
  # Variables and function doubles below are consumed by the extracted production code.
  # shellcheck disable=SC2034,SC2329
  (
    CLUSTER_ID=j-TEST123
    CLUSTER_DONE=0
    REGION=test-region
    WORK_DIR="$case_dir/work"
    BOUND_EXCEEDED=1
    aws() {
      case "$*" in
        'emr wait cluster-terminated '*) return "$waiter_status" ;;
        'emr terminate-clusters '*) echo retry >>"$case_dir/retries" ;;
        *) echo "unexpected AWS double call: $*" >&2; return 99 ;;
      esac
    }
    die() { echo "ERROR: $*" >&2; exit 1; }
    # shellcheck source=/dev/null
    source "$TEST_DIR/cleanup.sh"
    trap cleanup EXIT
    # shellcheck source=/dev/null
    source "$TEST_DIR/timeout.sh"
  ) >"$case_dir/output" 2>&1 || status=$?
  [[ "$status" == 1 ]] || { cat "$case_dir/output"; return 1; }
  retries=0
  if [[ -f "$case_dir/retries" ]]; then retries="$(wc -l <"$case_dir/retries" | tr -d ' ')"; fi
  [[ "$retries" == "$expected_retries" ]] || { cat "$case_dir/output"; return 1; }
  grep -F "$expected_message" "$case_dir/output" >/dev/null
  [[ ! -d "$case_dir/work" ]]
  if ((waiter_status != 0)); then
    if grep -F 'cluster termination confirmed' "$case_dir/output" >/dev/null; then return 1; fi
  fi
}

run_case 255 1 'termination of j-TEST123 is unconfirmed; cleanup will retry'
run_case 0 0 'cluster termination confirmed'
echo 'PASS: failed waiter retries cleanup without claiming termination; successful waiter confirms termination'
