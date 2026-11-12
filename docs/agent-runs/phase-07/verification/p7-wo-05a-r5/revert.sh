#!/bin/sh
# usage: revert.sh <name>  -- checks the sources against baseline-2 after a revert
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 2
D=modules/storage/target/p7-wo-05a-r5
shasum -a 256 -c "$D/baseline-2.sha256" > "$D/revert-$1.log" 2>&1
echo "SHA_CHECK_EXIT=$?" | tee -a "$D/revert-$1.log"
grep -v ": OK$" "$D/revert-$1.log"
