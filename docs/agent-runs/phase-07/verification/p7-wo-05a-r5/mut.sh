#!/bin/sh
# usage: mut.sh <name> <description>  -- runs SameRunChangeSpec against the current (mutated) tree
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 2
L=modules/storage/target/p7-wo-05a-r5/mutation-$1.log
echo "$1: $2" > "$L"
sbt -batch "storage/testOnly org.scholarchain.storage.load.SameRunChangeSpec" >> "$L" 2>&1
echo "SBT_EXIT=$?" >> "$L"
grep -n "==> X\|Failed:\|Passed:\|SBT_EXIT\|\[error\] -- \|\[error\] [^ ]*\.scala:" "$L" | sed 's/\x1b\[[0-9;]*m//g' | cut -c1-230
