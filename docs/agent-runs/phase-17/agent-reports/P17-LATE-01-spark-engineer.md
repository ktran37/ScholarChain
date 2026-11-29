# P17-LATE-01 spark-engineer report (assembled by the orchestrator, 2026-11-28)

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P17-LATE-01 (`../work-orders/P17-LATE-01-spark-engineer.md`). An explicit `munitTimeout` on `RepairR2Spec`, and on any other `modules/spark` suite that runs the full pipeline with a recent per-test maximum above about 10 s, from measured durations; no assertion or production change; testOnly only.

FILES MODIFIED (test configuration only; each gets one `override val munitTimeout = Duration(300, "s")` with a comment): `modules/spark/src/test/scala/org/scholarchain/spark/RepairR2Spec.scala`, `CourseCloudConfigSpec.scala`, `RepairP11R09Spec.scala`, `RepairR8Spec.scala`, `RepairR11Spec.scala`. FILES CREATED: none.

COMMANDS RUN: reads of the work order, logs and spark test sources; waits for 60 s with no sbt process before each sbt run (nothing killed); before the change, `sbt -Dsbt.color=false "sparkAnalytics/testOnly ...RepairR2Spec ...AnalyticsFixturesSpec ...CourseCloudConfigSpec ...LoaderEdgesSpec ...GraphFixturesSpec ...RepairR8Spec ...RealMinimizedSpec ...RepairP11R09Spec ...RepairR11Spec"` exit 0, "Passed: Total 74, Failed 0, Errors 0, Passed 74"; after the change, `sbt -Dsbt.color=false "sparkAnalytics/testOnly org.scholarchain.spark.RepairR2Spec org.scholarchain.spark.CourseCloudConfigSpec org.scholarchain.spark.RepairP11R09Spec org.scholarchain.spark.RepairR8Spec org.scholarchain.spark.RepairR11Spec"` exit 0; `git diff -- modules/spark`. No `sbt check`.

TEST RESULTS (after the change; per-test times from `modules/spark/target/test-reports/TEST-*.xml`, since forked runs do not print passing tests): "[info] Passed: Total 33, Failed 0, Errors 0, Passed 33". RepairR2Spec 8 tests, 35.368 s (F3 zero WORK decisions 13.018 s, F2 partitions 7.21, F4 empty input 8.056, F1 4.141, others under 2.2 s). CourseCloudConfigSpec 12 tests, 16.985 s (entry point end to end 11.331). RepairP11R09Spec 5 tests, 36.31 s (v1 11.178, v2 11.02, empty table 10.907). RepairR8Spec 5 tests, 11.603 s (finding 2 byte-for-byte 9.722). RepairR11Spec 3 tests, 20.558 s (finding 1 overcount 10.327, zero counts 10.098).

VALIDATION RESULTS: motivating evidence `docs/agent-runs/phase-17/verification/p17-wo-09/03-sbt-clean-check-attempt-1.log:1834`: "==> X org.scholarchain.spark.RepairR2Spec.F3: a resolver run with zero WORK decisions completes; WORK is disclosed with noDecisions 75.774s java.util.concurrent.TimeoutException: test timed out after 30 seconds". Suite totals in p10 final / p10 round1 / p17 attempt 2 (upper bounds per test): RepairR2Spec 35.331 / 35.881 / 37.541 s; RepairP11R09Spec 33.501 / 33.758 / 34.539; RepairR11Spec 19.929 / 22.114 / 18.778; CourseCloudConfigSpec 15.764 / 15.674 / 15.123; RepairR8Spec 11.41 / 11.252 / 11.179; AnalyticsFixturesSpec 22.327 / 24.1 / 22.848; GraphFixturesSpec 10.48 / 10.768 / 10.503; LoaderEdgesSpec 2.902 / 2.919 / 2.972; RealMinimizedSpec 0.703 / 0.713 / 0.705. RepairR2Spec: 300 s, the sibling convention (RepairR3Spec, RepairP11R12Spec, ExportSpec); per-test maximum 13.8 s, largest suite total 37.5 s; margin about 21 times the per-test maximum and 4 times the 75.8 s failure. Changed (per-test maximum above about 10 s before the change): CourseCloudConfigSpec 10.958 s, RepairP11R09Spec 10.863 s, RepairR8Spec 10.564 s, RepairR11Spec 10.387 s (a 5.5 times slowdown like attempt 1 would pass 30 s). Not changed: AnalyticsFixturesSpec 4.956 s, GraphFixturesSpec 1.716 s, LoaderEdgesSpec 0.935 s, RealMinimizedSpec 0.671 s. Skipped: InputsSpec and RepairP15WrongFsSpec (no pipeline call); ExportSpec, LoaderExportSpec, RepairR3Spec, RepairP11R12Spec (already overridden). format-scala.sh ran on each edit.

ASSUMPTIONS: per-test durations from this run's JUnit XML; "about a third of 30 s" read as about 10 s; 300 s follows the existing convention.

RISKS: a real hang in one of these five suites now takes up to 300 s per test to surface instead of 30 s. No hook or permission block.

MANUAL ACTION REQUIRED: none. BLOCKED-ON EVIDENCE: the orchestrator's `sbt check`.

NEXT GATE: `sbt check`, code-reviewer review, the human's approval.

## Round 2 (2026-11-28): code-reviewer finding 2, cite saved timings

The orchestrator saved the JUnit reports of its passing `sbt check` (21:43, exit 0, 4,998 tests) under `../verification/p17-late/spark-test-reports/` (nine suites), because the before-change per-test times of round 1 were never saved (the XML was overwritten).

STATUS: DONE. FILES MODIFIED (comments only; 300 s, assertions and production code unchanged): the same five suites. Each comment now cites `docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/` and its figure; "P17-LATE-01 testOnly" no longer appears. Saved per-test maxima, verified by the agent from the XML: RepairR2Spec F3 13.625 s (margin about 22 times, and 4 times the 75.8 s failure); CourseCloudConfigSpec 10.341; RepairP11R09Spec 9.891, 9.836, 9.562 (three task-1 tests); RepairR8Spec 9.935; RepairR11Spec 10.087, 9.585; not changed: AnalyticsFixturesSpec 5.627, GraphFixturesSpec 1.651, LoaderEdgesSpec 0.988, RealMinimizedSpec 0.623. All four secondary suites kept, each comment stating why: 9.9 to 10.3 s is at about a third of 30 s, two of them have two or three pipeline tests near 10 s, and Phase 17 attempt 1 slowed tests 5 to 8 times.

COMMANDS RUN: greps of the saved XML and the review; a 60 s quiet wait (nothing killed); `sbt -Dsbt.color=false "sparkAnalytics/scalafmtCheck" "sparkAnalytics/Test/scalafmtCheck" "sparkAnalytics/Test/compile"`: three "[success]" lines, no "[error]" ("done compiling", completed 9:45:18 PM). No test suite run, no `sbt check`. No hook or permission block.
