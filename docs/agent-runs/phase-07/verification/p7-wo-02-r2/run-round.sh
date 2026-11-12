#!/bin/sh
# Mutation round runner (repair 02 step B). Usage: sh run-round.sh <round-name>
# Runs LoaderEdgesSpec against the current (mutated) sources; the log keeps the full sbt output.
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 9
LOG="modules/spark/target/p7-wo-02-r2/mutation-$1.log"
sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.LoaderEdgesSpec" > "$LOG" 2>&1
echo "SBT_EXIT=$?" >> "$LOG"
grep -E "==> X|Passed: Total|Failed: Total|Failed [0-9]|SBT_EXIT|\[error\] [^ ]*Spec" "$LOG"
