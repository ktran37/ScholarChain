# P6-WO-05 build-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Evidence copied to `../verification/`: `p6-wo-05-build-engineer-sbt-check.log` (EXIT 0) and `p6-wo-05-adversarial-localrun.log`. Orchestrator checks: `git diff build.sbt` shows only the comment, the `sparkAnalytics % "compile->compile;test->test"` edge and the `sparkCore, sparkSql` entries in `adversarial`; no file under `modules/`, `tests/`, `project/` or `build.sbt` is newer than the gate log.

Authority: human chat approval on 2026-11-11 ("i go with yes"), recorded in `../run-status.md`. The human confirms it at the Phase 6 gate.

---

Short summary: `tests/adversarial` can now use the Spark module (`sparkAnalytics`) in its tests, including the Spark test helpers such as `SparkSuite`. `sbt -batch check` passed with exit 0 and the same test totals as the last gate. I also ran the Spark pipeline from the adversarial classpath, and every output table matched the Spark-module run byte for byte. One thing needs the human's attention: the adversarial test classpath now holds two Hadoop versions (details under RISKS). Recommended next step: send the diff to code-reviewer, then start spark-engineer and test-engineer. I am no longer running sbt.

STATUS: DONE
OWNER: build-engineer
WORK ORDER: P6-WO-05: let sbt project `adversarial` (tests/adversarial) depend on `sparkAnalytics` for tests, with the Spark jars on its Test classpath and Spark fork/javaOptions; no new library, coordinate or version, and no production-module dependsOn change; update any build check that assumed the old adversarial dependency list.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/build.sbt
- /Users/ktran/Documents/GitHub/ScholarChain1/project/src/test/scala/VersionLedgerSpec.scala

Exact build.sbt diff:
```
@@ -9,7 +9,9 @@
 //   storage           -> core, storageApi
 //   rag               -> core, storageApi
 //   services          -> core, rag
-//   adversarial       -> core, hadoop, entityResolution (test-only project, including their test helpers)
+//   adversarial       -> core, hadoop, entityResolution, sparkAnalytics (test-only project,
+//                        including their test helpers; the sparkAnalytics edge was approved by
+//                        the human on 2026-11-11, docs/agent-runs/phase-06/run-status.md)
 //
 // Environment input read by build code: SCHOLARCHAIN_IMAGE_TAG (optional), the image reference for
 // `dockerLocal`. Default: scholarchain-services:local. No other variable is read by build code.
@@ -147,13 +149,17 @@ lazy val adversarial = (project in file("tests/adversarial"))
   .dependsOn(
     core % "compile->compile;test->test",
     hadoop % "compile->compile;test->test",
-    entityResolution % "compile->compile;test->test"
+    entityResolution % "compile->compile;test->test",
+    sparkAnalytics % "compile->compile;test->test"
   )
   .settings(
     commonSettings,
     name := "scholarchain-adversarial",
     publish / skip := true,
-    libraryDependencies ++= Seq(hadoopCommon, hadoopMapReduce),
+    // Provided jars are not inherited through dependsOn, so the Hadoop and Spark APIs that the
+    // tested modules compile against are listed again here (same vals, no new coordinate). Fork and
+    // the Spark --add-opens options come from ThisBuild / Test.
+    libraryDependencies ++= Seq(hadoopCommon, hadoopMapReduce, sparkCore, sparkSql),
     Test / javaOptions += "-Xmx3g",
     Test / parallelExecution := false
   )
```
VersionLedgerSpec.scala diff (summary):
- `expectedEdges("adversarial")` is now `Set("core", "hadoop", "entityResolution", "sparkAnalytics")`, with a comment citing the approval.
- The adversarial block test is renamed to "adversarial tests are aggregated with test helpers, Hadoop and Spark APIs, bounded heap". It now asserts the `entityResolution` and `sparkAnalytics` `compile->compile;test->test` edges and `libraryDependencies ++= Seq(hadoopCommon, hadoopMapReduce, sparkCore, sparkSql)`. The `-Xmx3g` and `parallelExecution := false` assertions are unchanged.
- Test count is unchanged at 83.
- sha256 after the change: build.sbt 0d818710b9510ead99014db84ddacd62203c52cec9e246e918cb0e41ce980478; VersionLedgerSpec.scala 39da2b4eff77d89cab28cd47f27aeab3fea2212cd1826f17f6b53f24453fccd4.

Config chosen: `sparkAnalytics % "compile->compile;test->test"`. It matches the other three adversarial edges and puts `org.scholarchain.spark.SparkSuite` and `InputFixture` (sparkAnalytics test sources) on the adversarial Test classpath. A narrower `test->compile` would drop those helpers, and test-engineer would have to rebuild the local-session setup.

Fork and javaOptions: nothing new was needed. `ThisBuild / Test / fork := true` and `ThisBuild / Test / javaOptions ++= sparkJavaOpens` (the Java 17 `--add-opens` set) already apply to every project, including `adversarial`. `sparkAnalytics` sets nothing extra. `adversarial` keeps its `-Xmx3g` and `parallelExecution := false`.

COMMANDS RUN:
1. `sbt -batch adversarial/Test/compile "show adversarial/Test/fullClasspath"`: exit 0
2. `sbt -batch "adversarial/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir <repo>/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 --hadoop-format sequencefile --resolution-run-dir <repo>/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 --config <repo>/modules/spark/src/test/resources/config/local-sample-application.conf --spark-config <repo>/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf --output-root <scratchpad>/adv-localrun"`: exit 0. This was a runtime smoke test. Its output went to the scratchpad, not the repo.
3. `shasum -a 256` comparison of that output against `target/phase6/spark-p6-wo-03/run-95c4ab5d269ea0b4d456ad802237f630`: done
4. `git diff --check build.sbt project/src/test/scala/VersionLedgerSpec.scala`: exit 0
5. `sbt -batch check` (in the background): exit 0

TEST RESULTS:
`sbt -batch check`: exit 0. Raw log: agent scratchpad `p6-wo-05-sbt-check.log` (sha256 1206d2b35d9cdc9f872a923c8b61776443ca3d959d45acea1b501607e3d6b881; copied to `../verification/p6-wo-05-build-engineer-sbt-check.log`).
Steps in order:
- scalafmtCheckAll: [success], lines 6-8
- scalafmtSbtCheck: [success], line 9
- Test/compile: [success], line 10
- test: [success], 347 s
- reload plugins, then meta-build test: 83/83
- reload return
- marker recorded

Real tail:
```
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 765, Failed 0, Errors 0, Passed 765
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 34, Failed 0, Errors 0, Passed 34
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 347 s (0:05:47.0), completed Nov 10, 2026, 11:32:31 PM
...
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 83 total
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 3 s, completed Nov 10, 2026, 11:32:34 PM
...
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
The totals are the same as the orchestrator's earlier gate (target/phase6/orch-sbt-check-3.log: 34, 765, 682/1 skipped, 292, 880, meta 83).

`adversarial/Test/compile`: [success], exit 0. Log: agent scratchpad `p6-wo-05-adversarial-compile.log`

`show adversarial/Test/fullClasspath`, filtered:
```
modules/spark/target/scala-3.3.9/classes
modules/spark/target/scala-3.3.9/test-classes
.../org/apache/spark/spark-core_2.13/3.5.9/spark-core_2.13-3.5.9.jar
.../org/apache/spark/spark-sql-api_2.13/3.5.9/spark-sql-api_2.13-3.5.9.jar
.../org/apache/spark/spark-sql_2.13/3.5.9/spark-sql_2.13-3.5.9.jar
```

Runtime smoke run (`LocalRun`, jobs 1 to 9) from the adversarial Test classpath: exit 0. It reported `complete: <scratchpad>/adv-localrun/run-95c4ab5d269ea0b4d456ad802237f630`, the same run ID as the sparkAnalytics run. Every invariant reported violations=0, with driverActions=125. Log: agent scratchpad `p6-wo-05-adversarial-localrun.log` (copied to `../verification/p6-wo-05-adversarial-localrun.log`)

Compared with target/phase6/spark-p6-wo-03/run-95c4ab5d269ea0b4d456ad802237f630, file by file (83 files each, excluding .crc):
- All data table files, `_counters.json` and `_SUCCESS` are byte-identical.
- Only 15 `_lineage/*.txt` files differ, and only in source line numbers (for example `ComponentsJob.scala:259` vs `:183`). RDD ids and structure match. The reference run used an earlier working-tree revision of spark-engineer's ComponentsJob.scala.

VALIDATION RESULTS:
- Module-graph check (`checkEdges`): passes. It now expects the new adversarial edge.
- Production edges are unchanged in build.sbt: core none; hadoop, entityResolution, sparkAnalytics and storageApi -> core; storage -> core, storageApi; rag -> core, storageApi; services -> core, rag.
- Dependency scope and family checks pass:
  - spark-core and spark-sql are still declared once each and still Provided. `adversarial` reuses the existing `sparkCore` and `sparkSql` vals.
  - No new coordinate and no version change. project/Dependencies.scala, project/Versions.scala and project/plugins.sbt are untouched.
- scalafmtCheckAll and scalafmtSbtCheck pass.
- `git diff --check` is clean.
- My new lines are at most 100 characters. Line 1069 of the spec, at 103 characters, was already there.

ASSUMPTIONS:
1. The authority for the graph change is the chat approval recorded in docs/agent-runs/phase-06/run-status.md (Authorization): "i go with yes", test scope only. I relied on that record and on the work order. There is no human-gate file for it, and the human confirms it at the Phase 6 gate.
2. Listing the existing `Provided` vals `sparkCore` and `sparkSql` in a second project is not a new library coordinate under law 14. The coordinates, versions and scope are unchanged, and the same pattern is already used for `hadoopCommon` and `hadoopMapReduce` in `adversarial`.
3. `test->test` is wanted so test-engineer can reuse `SparkSuite` and `InputFixture`. This also brings every sparkAnalytics test class onto the adversarial Test classpath. sbt runs only the tests defined in adversarial itself, so the Spark module's specs do not run twice. The adversarial totals are unchanged.

RISKS:
1. Module graph change, for human review (law 11): adversarial -> sparkAnalytics (test project only). No production module's dependsOn changed.
2. The adversarial Test classpath now holds two Hadoop lines:
   - hadoop-common, hadoop-mapreduce-client-core and the others at 3.4.1, from the existing adversarial Hadoop deps
   - hadoop-client-api and hadoop-client-runtime at 3.3.4, from Spark 3.5.9
   hadoop-common 3.4.1 comes first, so its unshaded org.apache.hadoop classes win. The sparkAnalytics project's own Test classpath has only the 3.3.4 client jars. The smoke run produced byte-identical tables, so the sample path works. A Spark code path that hits a Hadoop API that changed between 3.3.4 and 3.4.1 could still behave differently in adversarial than in sparkAnalytics. If test-engineer sees `NoSuchMethodError` or a classpath problem in Hadoop classes, route it back to build-engineer.
3. Hook feedback (verbatim, several times while the background gate was still running): "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: build.sbt project/src/test/scala/VersionLedgerSpec.scala Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." I did not touch the marker. It was written by the gate's own `markTestRunRecord` after `sbt check` passed.
4. Spark's stderr hostname WARN lines show up with an sbt `[error]` prefix in forked output ("WARN Utils: Your hostname ... resolves to a loopback address"). They are not failures.
5. The gate ran against a working tree that also holds other agents' uncommitted changes (modules/core, modules/spark, docs, scripts). The result covers that whole tree, not only my two files.

MANUAL ACTION REQUIRED: The human confirms the adversarial -> sparkAnalytics test-scope edge at the Phase 6 gate.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer review of the build.sbt and VersionLedgerSpec.scala diff, then human confirmation at the Phase 6 gate. After that, spark-engineer and test-engineer (P6-WO-07) can use sbt.
