#!/bin/sh
# Runs the two affected core specs for one round and writes the log.
# Usage: run-round.sh <round-name> "<description>"
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 9
LOG="modules/core/target/p7-wo-01d/mutation-$1.log"
{
  echo "ROUND $1: $2"
  echo "STARTED $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  shasum -a 256 modules/core/src/main/scala/org/scholarchain/core/AffiliationModel.scala modules/core/src/main/scala/org/scholarchain/core/NeptuneCsv.scala
} > "$LOG"
sbt -batch "core/testOnly org.scholarchain.core.GraphEdgeLayoutsSpec org.scholarchain.core.NeptuneCsvSpec" >> "$LOG" 2>&1
echo "SBT_EXIT=$?" >> "$LOG"
grep -E "==> X|Passed: Total|Failed: Total|Tests: succeeded|SBT_EXIT|\[error\] .*error" "$LOG" | head -40
