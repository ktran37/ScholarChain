#!/usr/bin/env bash
# experiments/tests/wo53_logs.sh - the P15-WO-53 fail-before and pass-after runs of tests/test_wo53.py (owner:
# experiment-engineer). Offline: no AWS, no sbt. Both runs use the FINAL test text (this tests directory) against a
# fresh copy of experiments/ and load-tests/ (as tests/mutants.py does); "before" replaces the copy's production
# files changed by P15-WO-53 with their HEAD versions (git show HEAD:<path>, read-only).
# Usage: experiments/tests/wo53_logs.sh before|after <log path>
# Exit: the unittest exit code (the log's footer records it too).
set -uo pipefail
mode="${1:?before|after}"; log="${2:?log path}"
[[ "$mode" == "before" || "$mode" == "after" ]] || { echo "mode must be before or after" >&2; exit 2; }
TESTS="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$TESTS/../.." && pwd -P)"
PROD=(experiments/pipeline/stage_run.py experiments/lib/sc_vectors.py experiments/lib/sc_tools.py)
FINAL=("${PROD[@]}" experiments/tests/test_wo53.py experiments/tests/wo53_logs.sh experiments/tests/fakes/aws
       experiments/tests/mutants.py experiments/tests/test_retry_a_r3.py experiments/tests/test_retry_c_r2.py
       experiments/README.md)
tmp="$(mktemp -d "${TMPDIR:-/tmp}/sc-wo53-${mode}-XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
cp -R "$REPO/experiments" "$tmp/experiments"
cp -R "$REPO/load-tests" "$tmp/load-tests"
find "$tmp" -type d -name __pycache__ -prune -exec rm -rf {} +  # no stale bytecode in the copy
if [[ "$mode" == "before" ]]; then
  for f in "${PROD[@]}"; do git -C "$REPO" show "HEAD:$f" > "$tmp/$f" || exit 2; done
fi
cmd=(python3 -W default -m unittest test_wo53 -v)
{
  echo "# P15-WO-53 ${mode} log (experiment-engineer)"
  echo "# started (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "# HEAD: $(git -C "$REPO" rev-parse HEAD)"
  echo "# command: experiments/tests/wo53_logs.sh ${mode} <this log>, which runs"
  echo "#   (cd experiments/tests && SC_EXPERIMENT_LIB_DIR=<copy>/experiments/lib SC_EXPERIMENT_TEST_SCRIPTS_ROOT=<copy> PYTHONDONTWRITEBYTECODE=1 ${cmd[*]})"
  echo "# copy: a fresh copy of experiments/ and load-tests/ under ${TMPDIR:-/tmp} (removed after the run)"
  if [[ "$mode" == "before" ]]; then
    echo "# code under test: the copy, with these production files replaced by their HEAD versions:"
    for f in "${PROD[@]}"; do echo "#   $(shasum -a 256 "$tmp/$f" | cut -d' ' -f1)  $f (HEAD)"; done
    echo "# tests and fakes: the FINAL working-tree text, run from experiments/tests/:"
  else
    echo "# code under test, tests and fakes: the FINAL working-tree text (the copy equals the working tree):"
  fi
  for f in "${FINAL[@]}"; do echo "#   $(shasum -a 256 "$REPO/$f" | cut -d' ' -f1)  $f (final)"; done
  echo "# ---- output ----"
} > "$log"
(cd "$TESTS" && SC_EXPERIMENT_LIB_DIR="$tmp/experiments/lib" SC_EXPERIMENT_TEST_SCRIPTS_ROOT="$tmp" \
  PYTHONDONTWRITEBYTECODE=1 "${cmd[@]}") >> "$log" 2>&1
rc=$?
{
  echo "# ---- end ----"
  echo "# finished (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "# exit code: $rc"
} >> "$log"
exit "$rc"
