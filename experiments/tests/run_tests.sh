#!/usr/bin/env bash
# experiments/tests/run_tests.sh - every offline test of the experiment package (owner:
# experiment-engineer). No AWS, no network, no model call: the commands run against the fakes in
# experiments/tests/fakes/. Needs python3 (3.9 or later) and jq (the runner's schema validator).
#
# Usage: experiments/tests/run_tests.sh [--mutants]
#   --mutants  also run experiments/tests/mutants.py (fail-before evidence by mutation)
# Exit: 0 every test passed (and every mutant was killed with --mutants); 1 otherwise.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
export PYTHONDONTWRITEBYTECODE=1
echo "::step:: unit and end-to-end tests (python3 -m unittest discover)"
(cd "$here" && python3 -W default -m unittest discover -s . -p 'test_*.py' -v)
echo "::ok:: experiment tests passed"
if [[ "${1:-}" == "--mutants" ]]; then
  echo "::step:: mutation runs (fail-before)"
  python3 "$here/mutants.py"
  echo "::ok:: every mutant killed"
fi
