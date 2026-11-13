# P8-REPAIR-01 spark-engineer final report

Saved verbatim by the orchestrator on 2026-11-12. Defect source: P8-WO-01 `sbt -batch check` (`../verification/p8-wo-01/sbt-check.log` line 1201).

ExportSpec now has a 300 s timeout and passes run alone: 6 of 6 tests, exit 0. The format check also passes. I did not run the full `sbt check`; the next agent does that.

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P8-REPAIR-01. Give ExportSpec a timeout with a clear margin over the 30 s munit default (test-only, `modules/spark/**` only). Verify with a single-suite `testOnly` and `scalafmtCheckAll`. No full `sbt check`.
FILES CREATED: none
FILES MODIFIED: /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/src/test/scala/org/scholarchain/spark/ExportSpec.scala (4 lines added right after `class ExportSpec extends SparkSuite {`. It uses the same pattern and the same value as RepairR3Spec:
```scala
  // the end-to-end test runs the whole pipeline twice (31-34 s locally, over the 30 s default)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")
```
No production code, test assertion, or other module was changed.)
COMMANDS RUN:
1. `sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.ExportSpec"`: exit 0
2. `sbt -batch sparkAnalytics/scalafmtCheckAll`: exit 0
3. `git status --short modules/spark modules/core` and `git diff --stat modules/spark`: exit 0
TEST RESULTS: `sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.ExportSpec"`, tail:
```
[info] compiling 1 Scala source to .../modules/spark/target/scala-3.3.9/test-classes ...
[info] done compiling
Test run org.scholarchain.spark.ExportSpec started
org.scholarchain.spark.ExportSpec: finished 54.891s
Test run org.scholarchain.spark.ExportSpec finished: 0 failed, 0 ignored, 6 total 54.895s
[info] Passed: Total 6, Failed 0, Errors 0, Passed 6
[success] Total time: 58 s, completed Nov 12, 2026, 8:58:02 PM
```
Before the fix, the two rerun logs showed `Failed: Total 6, Failed 1`.
VALIDATION RESULTS:
- `sbt -batch sparkAnalytics/scalafmtCheckAll`: `[info] scalafmt: Checking 1 Scala sources (.../modules/spark)...` then `[success] Total time: 1 s`. Only the changed file was re-checked, because scalafmt checks incrementally; the unchanged files had been checked before.
- `git status` shows only `M modules/spark/src/test/scala/org/scholarchain/spark/ExportSpec.scala` under `modules/spark` and `modules/core` (1 file, 4 insertions).
- Output invariants and provenance are unchanged; no job or assertion was touched.
ASSUMPTIONS:
1. The cause is machine timing, not a code change. Reason: the failing test calls `runEndToEnd` twice, about 15 s per run, which comes to 31-34 s on this machine. `modules/core` and `modules/spark` had no working-tree changes before this edit. I did not profile further and found no separate slowness cause.
2. 300 s gives a margin of about 9x over the 33.6 s worst case seen, and it matches the value already in RepairR3Spec.
RISKS: No hook or permission blocks. The longer timeout would also hide a real slowdown of up to 300 s in any ExportSpec test. That is an accepted trade-off for a test-only timing fix.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: The full `sbt check` was not run, as the work order said. It must be run by the next agent.
NEXT GATE: Full `sbt -batch check` by the next agent (serialized: one sbt user at a time), then code-reviewer review, then the human gate for P8-REPAIR-01.
