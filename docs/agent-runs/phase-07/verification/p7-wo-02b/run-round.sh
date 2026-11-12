#!/bin/sh
# Mutation round runner (P7-WO-02b). Usage: sh run-round.sh <round-name>
# Records the mutated hunk (diff against the baseline copy), then runs LoaderEdgesSpec against the
# current (mutated) sources; the log keeps the full sbt output.
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 9
D=modules/spark/target/p7-wo-02b
LOG="$D/mutation-$1.log"
{
  echo "==== MUTATION $1: diff baseline -> mutated source"
  diff "$D/baseline/LoaderEdgesJob.scala" modules/spark/src/main/scala/org/scholarchain/spark/jobs/LoaderEdgesJob.scala
  diff "$D/baseline/LoaderEdgesSpec.scala" modules/spark/src/test/scala/org/scholarchain/spark/LoaderEdgesSpec.scala
  echo "==== sbt"
} > "$LOG" 2>&1
sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.LoaderEdgesSpec" >> "$LOG" 2>&1
echo "SBT_EXIT=$?" >> "$LOG"
grep -E "==> X|Passed: Total|Failed: Total|Failed [0-9]|SBT_EXIT|\[error\] [^ ]*Spec" "$LOG"
