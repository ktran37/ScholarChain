# P17-LATE-01 spark-engineer: a realistic timeout for the RepairR2Spec end-to-end tests

Issued by the orchestrator on 2026-11-28, after P10-LATE-01, at the human's request ("Yes, start them": the cheap fixes against the README's evaluation deductions; "Program does not build with documented commands" costs up to 4 points). Branch `deduction-fixes`; it reaches `main` only after review and the human's approval.

## Problem

In the Phase 17 final run the first `sbt clean check` failed on one test (`docs/agent-runs/phase-17/verification/p17-wo-09/03-sbt-clean-check-attempt-1.log`, line 1834): `RepairR2Spec` "F3: a resolver run with zero WORK decisions completes; WORK is disclosed with noDecisions" took 75.774 s and failed with `java.util.concurrent.TimeoutException: test timed out after 30 seconds`. The second attempt passed. The power log of that run (`02b-power-log-sleep-wake-windows.txt`) shows the laptop sleeping in that window, so the slow run is explained by the host, but the 30 s MUnit default is still too tight for a test that runs the whole Spark pipeline: a grader on a slower machine can hit the same failure.

`RepairR2Spec` (`modules/spark/src/test/scala/org/scholarchain/spark/RepairR2Spec.scala`) does not override `munitTimeout`. Sibling suites that also run the production path do: `RepairR3Spec.scala:18` (300 s, "the production-path tests run the whole pipeline two or three times"), `RepairP11R12Spec.scala:36`, `ExportSpec.scala:18`, `LoaderExportSpec.scala:17`.

## Required change (owner: spark-engineer; `modules/spark/**` only)

1. Give `RepairR2Spec` an explicit `munitTimeout` that fits its end-to-end tests, following the sibling pattern, with a comment that says why (production-path runs; the Phase 17 attempt-1 failure at 75.8 s on a sleeping host). Choose the value from the measured durations of its tests in recent passing logs (`docs/agent-runs/phase-10/verification/p10-late-01/sbt-check-final.log` and `sbt-check-round1.log`, `docs/agent-runs/phase-17/verification/p17-wo-09/04-sbt-clean-check-attempt-2.log`); state the measured maxima and the margin.
2. Check every other suite under `modules/spark/src/test` that runs the full pipeline (calls the same execute path) without a `munitTimeout` override, list them with their recent measured durations, and give each the same treatment only where its recent maximum is above about a third of 30 s. Do not change any assertion or production code.
3. This is a test-configuration change, not a behaviour change, so no fail-before test is required; instead quote the attempt-1 failure line as the motivating evidence.

Run `sbt "sparkAnalytics/testOnly org.scholarchain.spark.RepairR2Spec"` (and the testOnly of any other suite you change) and paste the real summary, with each test's duration. Do not run `sbt check` (the orchestrator runs it). Only one sbt at a time: before any sbt command, wait until no sbt process has run for 60 s (`pgrep -f "[s]bt-launch|[F]orkMain"`), and never kill a process. Use the Write/Edit tools for Scala edits. No AWS call. Do not commit.

## Report

End with the standard report contract: files changed, the chosen timeout values with the measured durations behind them, commands run, results.
