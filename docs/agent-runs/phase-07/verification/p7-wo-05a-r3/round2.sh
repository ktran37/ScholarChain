#!/bin/sh
# Usage: sh round2.sh <name>. Like round.sh, but runs storageApi/test and storage/test as two sbt
# invocations so a storageApi failure does not hide the storage results.
R=/Users/ktran/Documents/GitHub/ScholarChain1
E=$R/modules/storage/target/p7-wo-05a-r3
cd $R
LOG=$E/mutation-$1.log
: > $LOG
for f in $(cut -c67- $E/baseline-1.sha256); do diff -u $E/baseline/$f $f >> $LOG; done
echo "==== sbt storageApi/test" >> $LOG
sbt -batch storageApi/test >> $LOG 2>&1
echo "SBT_EXIT=$?" >> $LOG
echo "==== sbt storage/test" >> $LOG
sbt -batch storage/test >> $LOG 2>&1
echo "SBT_EXIT=$?" >> $LOG
