#!/usr/bin/env bash
# experiments/tests/wo55_logs.sh - the P15-WO-55 fail-before and pass-after runs of tests/test_wo55.py (owner:
# experiment-engineer). Offline: no AWS, no sbt. Both runs use the FINAL test text (this tests directory) against a
# fresh copy of experiments/ and load-tests/ (as tests/mutants.py does); "before" replaces the copy's production
# files changed by P15-WO-55 with their HEAD versions (git show HEAD:<path>, read-only) and removes the production
# files P15-WO-55 added (they do not exist at HEAD).
# Usage: experiments/tests/wo55_logs.sh before|after <log path>
# Exit: the unittest exit code (the log's footer records it too).
set -uo pipefail
mode="${1:?before|after}"; log="${2:?log path}"
[[ "$mode" == "before" || "$mode" == "after" ]] || { echo "mode must be before or after" >&2; exit 2; }
TESTS="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$TESTS/../.." && pwd -P)"
CHANGED=(experiments/derive/derive_tables.py experiments/derive/redact_raw.py experiments/pipeline/combine_stages.py)
ADDED=(experiments/derive/derived_output.py experiments/derive/derive_all.py experiments/derive/final-runs.json)
FINAL=("${CHANGED[@]}" "${ADDED[@]}" experiments/tests/test_wo55.py experiments/tests/wo55_logs.sh
       experiments/tests/mutants.py experiments/tests/test_wo53.py experiments/README.md)
tmp="$(mktemp -d "${TMPDIR:-/tmp}/sc-wo55-${mode}-XXXXXX")"
trap 'rm -rf "${tmp:?}"' EXIT
cp -R "$REPO/experiments" "$tmp/experiments"
cp -R "$REPO/load-tests" "$tmp/load-tests"
find "$tmp" -type d -name __pycache__ -prune -exec rm -rf {} +  # no stale bytecode in the copy
if [[ "$mode" == "before" ]]; then
  for f in "${CHANGED[@]}"; do git -C "$REPO" show "HEAD:$f" > "$tmp/$f" || exit 2; done
  for f in "${ADDED[@]}"; do
    if git -C "$REPO" cat-file -e "HEAD:$f" 2>/dev/null; then echo "$f exists at HEAD; not a P15-WO-55 addition" >&2; exit 2; fi
    rm -f "$tmp/$f"
  done
fi
cmd=(python3 -W default -m unittest test_wo55 -v)
{
  echo "# P15-WO-55 ${mode} log (experiment-engineer)"
  echo "# started (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "# HEAD: $(git -C "$REPO" rev-parse HEAD)"
  echo "# command: experiments/tests/wo55_logs.sh ${mode} <this log>, which runs"
  echo "#   (cd experiments/tests && SC_EXPERIMENT_LIB_DIR=<copy>/experiments/lib SC_EXPERIMENT_TEST_SCRIPTS_ROOT=<copy> PYTHONDONTWRITEBYTECODE=1 ${cmd[*]})"
  echo "# copy: a fresh copy of experiments/ and load-tests/ under ${TMPDIR:-/tmp} (removed after the run)"
  if [[ "$mode" == "before" ]]; then
    echo "# code under test: the copy, with these production files replaced by their HEAD versions:"
    for f in "${CHANGED[@]}"; do echo "#   $(shasum -a 256 "$tmp/$f" | cut -d' ' -f1)  $f (HEAD)"; done
    echo "# and these production files (added by P15-WO-55, absent at HEAD) removed from the copy:"
    for f in "${ADDED[@]}"; do echo "#   $f"; done
    echo "# tests: the FINAL working-tree text, run from experiments/tests/:"
  else
    echo "# code under test and tests: the FINAL working-tree text (the copy equals the working tree):"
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
