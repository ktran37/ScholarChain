#!/bin/sh
# After reverting a mutation round with Edit: every baseline file must be byte-identical.
cd /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark || exit 9
shasum -a 256 -c target/p7-wo-02-r2/baseline/baseline.sha256
echo "SHA_CHECK_EXIT=$?"
