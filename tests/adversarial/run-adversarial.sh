#!/bin/bash
# Runner for tests/adversarial until build-engineer wires the sources into an sbt project.
# Touches no production file and no repository file: sources are compiled into a temporary
# directory with the Scala 3 compiler found in the Coursier cache, against the classpath that sbt
# exports for hadoop/Test (its test classes provide MrHarness, TestSupport, PipelineChecks).
#
# Usage:  bash tests/adversarial/run-adversarial.sh [suite class names...]
#         STRICT=1 bash tests/adversarial/run-adversarial.sh   # EXPECTED-FAIL tests run as plain tests
# Needs a prior `sbt hadoop/Test/compile` (the script runs it).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="${ADV_WORK:-$(mktemp -d)}"
CACHE="${COURSIER_CACHE:-$HOME/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2}"

(cd "$ROOT" && sbt -batch hadoop/Test/compile >/dev/null)
CP="$(cd "$ROOT" && sbt -batch "export hadoop/Test/fullClasspath" 2>/dev/null | tail -1)"

V=3.3.9
CCP="$CACHE/org/scala-lang/scala3-compiler_3/$V/scala3-compiler_3-$V.jar"
CCP="$CCP:$CACHE/org/scala-lang/scala3-interfaces/$V/scala3-interfaces-$V.jar"
CCP="$CCP:$CACHE/org/scala-lang/tasty-core_3/$V/tasty-core_3-$V.jar"
CCP="$CCP:$(ls "$CACHE"/org/scala-lang/modules/scala-asm/*/scala-asm-*.jar | grep -v sources | tail -1)"
CCP="$CCP:$(ls "$CACHE"/org/scala-sbt/compiler-interface/*/compiler-interface-*.jar | grep -v sources | tail -1)"
CCP="$CCP:$CACHE/org/scala-lang/scala3-library_3/$V/scala3-library_3-$V.jar"
CCP="$CCP:$(ls "$CACHE"/org/scala-lang/scala-library/2.13.*/scala-library-2.13.*.jar | grep -v sources | tail -1)"

mkdir -p "$WORK/classes"
java -cp "$CCP" dotty.tools.dotc.Main -usejavacp:false -classpath "$CP" -d "$WORK/classes" \
  -deprecation -feature $(find "$ROOT/tests/adversarial/src/test/scala" -name '*.scala')

OPENS=""
for p in java.lang java.lang.invoke java.lang.reflect java.io java.net java.nio java.util \
  java.util.concurrent java.util.concurrent.atomic; do
  OPENS="$OPENS --add-opens=java.base/$p=ALL-UNNAMED"
done
STRICTOPT=""
if [ "${STRICT:-0}" = "1" ]; then STRICTOPT="-Dadversarial.strict=true"; fi

SUITES=("$@")
if [ ${#SUITES[@]} -eq 0 ]; then
  while IFS= read -r f; do
    SUITES+=("org.scholarchain.hadoop.adversarial.$(basename "$f" .scala)")
  done < <(find "$ROOT/tests/adversarial/src/test/scala" -name '*Spec.scala' | sort)
fi
cd "$ROOT"
java $OPENS $STRICTOPT -Xmx3g -cp "$WORK/classes:$CP" org.junit.runner.JUnitCore "${SUITES[@]}"
