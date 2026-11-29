# Phase 17 late fixes P17-LATE-01 to 03: human approval

Late fixes, made on 2026-11-28 after P10-LATE-01 (branch `deduction-fixes`, from `e021ac2`), against the README "Evaluation deductions and failure conditions". Not part of the original Phase 17 work.

Changes:
- P17-LATE-01 (spark-engineer): an explicit 300 s `munitTimeout` in five Spark test suites that run the whole pipeline (RepairR2Spec, CourseCloudConfigSpec, RepairP11R09Spec, RepairR8Spec, RepairR11Spec), after the Phase 17 first `sbt clean check` failed on RepairR2Spec F3 (75.8 s against the 30 s default, host asleep). Test configuration only.
- P17-LATE-02 (dataset-engineer): `datasets/dataset-manifest.yaml` line 1 and the `status` value; "DRAFT" replaced by which human gate records accepted which manifest version, their quoted limits, and four 2026-11-20 chat decisions with no human-written record before them.
- P17-LATE-03 (documentation-engineer): README D05 updated to match; still "partial".
- Not done: G1 (a) per-source held-out cells (needs a replay of the held-out evaluation, which H1 forbids without a new record); it stays a recorded limitation.

Evidence: `sbt check` exit 0, 4,998 tests, 0 failed, 1 skipped, 29 min 11 s (`verification/p17-late/sbt-check-final.log`); `validate_manifest.py` "25 passed, 0 failed" (`agent-reports/P17-LATE-02-dataset-engineer.md`); saved JUnit timings, host and user details redacted (`verification/p17-late/spark-test-reports/`); code-reviewer APPROVE WITH CONDITIONS, findings fixed, C1 met by the final `sbt check` (`reviews/P17-LATE-code-reviewer.md`).

Decision: ACCEPTED.
- [x] I accept the 300 s timeout on the five suites: a real hang there now takes up to 300 s per test to surface.
- [x] I accept the manifest status wording, including that no human-written record approves the 2026-11-20 DBLP Range request itself.
- [x] I accept that two dataset checks fail offline for a missing gitignored cache (the ORCID XSD check under `--xml-checks`, `test_expansion_commit.py`), as before this change; restoring the cache needs a network fetch I have not approved.
- [x] I accept committing the JUnit XML with the host and user details redacted.

Name: Kim Ngan Tran    Date: 2026-11-28  Signature: KNT
