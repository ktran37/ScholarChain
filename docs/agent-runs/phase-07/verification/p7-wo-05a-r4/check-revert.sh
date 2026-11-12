#!/bin/sh
# Checks every storage and storage-api Scala source against baseline-1.sha256 (after a revert).
cd /Users/ktran/Documents/GitHub/ScholarChain1 || exit 2
shasum -a 256 -c modules/storage/target/p7-wo-05a-r4/baseline-1.sha256 > modules/storage/target/p7-wo-05a-r4/check-revert-$1.log 2>&1
code=$?
now=$(find modules/storage/src modules/storage-api/src -type f -name '*.scala' | wc -l | tr -d ' ')
echo "files now: $now" >> modules/storage/target/p7-wo-05a-r4/check-revert-$1.log
echo "SHA_CHECK_EXIT=$code" >> modules/storage/target/p7-wo-05a-r4/check-revert-$1.log
grep -c ": OK" modules/storage/target/p7-wo-05a-r4/check-revert-$1.log
grep -v ": OK" modules/storage/target/p7-wo-05a-r4/check-revert-$1.log
