# Repair 01: Spark ExportSpec timeout

- Defect: P8-WO-01 `sbt -batch check` exit 1; `ExportSpec` "end to end on the minimized real copy" exceeded the munit 30 s default (33.6 s; 31.1 s and 33.1 s alone). No core or spark change in the tree.
- Owner: spark-engineer (test-only change).
- Fix: `override val munitTimeout = 300 s` in ExportSpec (same as RepairR3Spec). Report: `../agent-reports/p8-repair-01-spark-engineer-report.md`.
- Verification: targeted `testOnly` 6/6 pass; full `sbt check` pending (next sbt user).
- Re-review: included in the P8-WO-05 code review.
