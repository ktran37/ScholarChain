#!/bin/bash
# Thin wrapper for the adversarial suite. The suite is the sbt project `adversarial`
# (directory tests/adversarial, defined in build.sbt). It depends on core, hadoop and
# entityResolution including their test helpers, so sbt owns the classpath, the Scala version
# and the compiler; this script does not compile anything itself.
#
# Usage:
#   bash tests/adversarial/run-adversarial.sh
#       runs `sbt adversarial/test` (default mode).
#
# Touches no production file. The aggregate gate remains `sbt check`.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

exec sbt adversarial/test
