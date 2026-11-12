#!/bin/sh
# Usage: sh round.sh <name>. Runs the storage tests against the mutated tree; logs the diff first.
R=/Users/ktran/Documents/GitHub/ScholarChain1
E=$R/modules/storage/target/p7-wo-05a-r3
cd $R
LOG=$E/mutation-$1.log
: > $LOG
for f in $(cut -c67- $E/baseline-1.sha256); do diff -u $E/baseline/$f $f >> $LOG; done
echo "==== sbt storageApi/test storage/test" >> $LOG
sbt -batch storageApi/test storage/test >> $LOG 2>&1
echo "SBT_EXIT=$?" >> $LOG
