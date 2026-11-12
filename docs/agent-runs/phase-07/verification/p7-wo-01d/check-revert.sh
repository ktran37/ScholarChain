#!/bin/sh
# Appends the sha256 comparison against the saved baseline to a round log.
# Usage: check-revert.sh <round-name>
cd /Users/ktran/Documents/GitHub/ScholarChain1/modules/core || exit 9
LOG="target/p7-wo-01d/mutation-$1.log"
echo "REVERT CHECK $(date -u +%Y-%m-%dT%H:%M:%SZ)" >> "$LOG"
shasum -a 256 -c target/p7-wo-01d/baseline.sha256 >> "$LOG" 2>&1
echo "SHA_CHECK_EXIT=$?" >> "$LOG"
tail -9 "$LOG"
