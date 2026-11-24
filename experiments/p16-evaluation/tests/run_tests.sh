#!/usr/bin/env bash
# experiments/p16-evaluation/tests/run_tests.sh - every offline test of the Phase 16 evaluation suite
# (owner: experiment-engineer; P16-WO-01). No AWS, no network, no model call, no sbt: the tests run
# the suite's scripts on the synthetic fixture world of tests/fixtures.py in temporary directories,
# plus read-only checks of the committed suite.json and the three experiment manifests.
# Needs python3 (3.9 or later); jq for the schema check (skipped without it).
# Exit: 0 every test passed; 1 otherwise.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
export PYTHONDONTWRITEBYTECODE=1
echo "::step:: Phase 16 suite tests (python3 -m unittest discover)"
(cd "$here" && python3 -W default -m unittest discover -s . -p 'test_*.py' -v)
echo "::ok:: Phase 16 suite tests passed"
