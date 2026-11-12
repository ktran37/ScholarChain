#!/bin/sh
R=/Users/ktran/Documents/GitHub/ScholarChain1
cd $R && shasum -a 256 -c modules/storage/target/p7-wo-05a-r3/baseline-1.sha256 > modules/storage/target/p7-wo-05a-r3/revert-$1.log 2>&1
echo "SHA_CHECK_EXIT=$?" >> modules/storage/target/p7-wo-05a-r3/revert-$1.log
tail -1 modules/storage/target/p7-wo-05a-r3/revert-$1.log; grep -v ": OK$" modules/storage/target/p7-wo-05a-r3/revert-$1.log | head
