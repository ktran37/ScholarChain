# P7-WO-01f domain-engineer final report (deferred core NIT cleanup)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/core/target/p7-wo-01f/` to `verification/p7-wo-01f/` (21 files).
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 872 s ... 5:26:25 AM`; one "Recorded passing gate" line; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started`.
- Mutations M2 3/26, M3 1/30, M4 1/30, M5 1/6, matching the report.
- `report-real-sample.log`: `HASHES_CORRESPOND true`, `VALIDATE_FILE Right(50)`.

```text
STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P7-WO-01f, deferred core cleanup in modules/core/** only: review round 9 findings 1 (stale euclidean comment) and 5 (stronger empty-section test; split page name); review round 7 NITs 2 (order check skipped when a decision list holds a null), 3 (null joinDecisionIds list throws) and 4 (AffiliatedWithFileReport shows the entry contentHash next to the file sha256 and whether they correspond).

FILES CREATED:
- modules/core/src/test/scala/org/scholarchain/core/AffiliatedWithFileReportSpec.scala (6 tests)
- Evidence under modules/core/target/p7-wo-01f/ (baseline/ and baseline-sha256.txt taken 11:02:21Z before any edit; pre-mutation-sha256.txt; core-test-1/2.log; fmt-check-1.log; fmt-scratch.log; mutation-M2..M5.log; revert-M2..M5-check.log; report-real-sample.log; sbt-check.started; sbt-check.log; post-check-sha256-check.log; ConfigModel.scala.diff, StorageLoadConfigSpec.scala.diff, AffiliationModel.scala.diff)

FILES MODIFIED:
- config/ConfigModel.scala (scaladoc only): `SupportedDistanceMetrics` comment says S3 Vectors offers cosine or euclidean, set at index creation and immutable (source: addendum 4, a search summary of s3-vectors-create-index.html); cosine-only is stricter; re-read the page before adding euclidean. Page name s3-vectors-limitations.html no longer split.
- AffiliationModel.scala: NIT 2 `Check.strictlyAscending(at("joinDecisionIds"), joinDecisionIds.filter(_ != null))`; NIT 3 `joinViolations` reports one MISSING_FIELD at joinDecisionIds ("must not be null (no decision is an empty list)") for a null list, then runs the other rules as for an empty list without repeating that path (old body now private `joinRules`).
- config/StorageLoadConfigSpec.scala: empty-dynamoDb-section test also asserts each of the 16 messages contains "section dynamoDb".
- GraphEdgeLayoutsSpec.scala: 2 new tests (NIT 2 under 4 researcherJoin values; NIT 3 for MENTION_MAPPING, CANONICAL_ID, RESEARCHER_RECORD, no join).
- AffiliatedWithFileReport.scala (test-scope tool): new lines ENTRY, ENTRY_CONTENT_HASH, HASH_COVERAGE, ENTRY_DATA_FILES, FILE_IN_ENTRY, ENTRY_CONTENT_HASH_RECOMPUTED, HASHES_CORRESPOND. FILE_SHA256 covers the one part file's bytes; the entry contentHash is ContentHash.ofFiles over every data file under the entry path (names starting with `_` or `.` left out, as the producer's dataFiles does); "corresponds" = the file is one of the entry's data files with the same sha256 and the recomputed ContentHash.ofFiles equals the manifest value. Existing lines unchanged.
- ConfigResolver.scala edited only for mutation M2 and reverted; byte-identical to the baseline.

COMMANDS RUN:
- read-only grep/sed/cat of the work order, reviews 7 and 9, addendum 4: exit 0
- baseline copy and shasum: exit 0
- sbt -batch core/test (core-test-1.log): exit 0
- sbt -batch core/scalafmtCheckAll: exit 1, three files not formatted
- sbt -batch "core/scalafmtOnly <scratchpad copies>": exit 0 (scratchpad copies only; result applied to sources with Edit)
- sbt -batch core/scalafmtCheckAll core/test (core-test-2.log): exit 0
- mutations: M2 "core/testOnly ...config.StorageLoadConfigSpec"; M3 and M4 "core/testOnly ...GraphEdgeLayoutsSpec"; M5 "core/testOnly ...AffiliatedWithFileReportSpec": exit 1 each as intended
- shasum -a 256 -c pre-mutation-sha256.txt after each revert: exit 0, 7 files OK
- sbt -batch "core/Test/runMain org.scholarchain.core.AffiliatedWithFileReport <part.csv> <_load-manifest.json>" on the p7-wo-02b real sample (read-only): exit 0
- sbt -batch check in the background (sbt-check.log): SBT_CHECK_EXIT=0
- final stat and shasum check: first attempt blocked by the guard (see RISKS); rerun without the marker path exit 0

TEST RESULTS:
- core/test: "[info] Passed: Total 867, Failed 0, Errors 0, Passed 867"
- sbt -batch check, started 2026-11-12T11:11:49Z (last source edit 11:11:14Z), log lines 1427-1449: Passed 867; 16; 292; 682 (1 skipped); 111; 88; 912; [success] Total time: 872 s (0:14:32.0), completed Nov 12, 2026, 5:26:25 AM; Passed 83; SBT_CHECK_EXIT=0
- Mutations (all killed, reverted with Edit, checked against the sha256 baseline): M2 item 2, bypass of the present-section rule, killed at StorageLoadConfigSpec.scala:261 ("dynamoDb.runLedger: required field 'runLedger' is missing"), 3 of 26; M3 item 3, old skip restored, killed "a null decision ID does not skip the order of the others", 1 of 30; M4 item 4, null-list branch disabled, killed "a null joinDecisionIds list is MISSING_FIELD, not a throw" (NullPointerException on Vector.isEmpty()), 1 of 30; M5 item 5, `corresponds` changed to `fileInEntry` only, killed "a manifest hash that does not match the files does not correspond", 1 of 6.

VALIDATION RESULTS: formatting passes; versus the session-start baseline only ConfigModel.scala, AffiliationModel.scala, StorageLoadConfigSpec.scala and AffiliatedWithFileReport.scala differ (plus GraphEdgeLayoutsSpec.scala, 2 new tests, not in that baseline list); SchemaVersions.scala and StableIds.scala byte-identical; no MUTATION text in src/. Real sample: inputs modules/spark/target/p7-wo-02b/sample-run-2/run-9e35908d2405e70f02d7e11b7fb56137/neptune/AFFILIATED_WITH/part-00000.csv (sha256 5a6d5a1f...dcb0b) and its _load-manifest.json (sha256 412a2a47...1de1b); ENTRY_CONTENT_HASH sha256:68e576cf...e572 equal to the recomputed value; FILE_IN_ENTRY true; HASHES_CORRESPOND true; VALIDATE_FILE Right(50); ROWS 50; RESEARCHER_JOIN CANONICAL_ID=23 MENTION_MAPPING=27.

ASSUMPTIONS:
1. The report prints whether hashes correspond but does not fail when they don't (the file may be a copy outside the run); exit rule unchanged.
2. Recomputing the entry hash works only for an entry with exactly one local directory path; an S3 URI or several paths prints `<none: reason>` and HASHES_CORRESPOND false.
3. A null joinDecisionIds list gets MISSING_FIELD, matching NullScan; the CSV path never passes a null list.
4. The euclidean wording relies on the addendum 4 search summary.

RISKS:
- Guard block (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it." False positive (a read-only stat naming the marker in the same command as tee); not retried; rerun leaves the marker out.
- Stop hook blocked three times during the background check (expected).
- Not a contract change; behaviour change for direct callers of AffiliationEdge.validator and NeptuneCsv.validateFile (a list with a null plus an out-of-order or duplicate pair also reports INCONSISTENT_RECORD; a null list returns MISSING_FIELD instead of throwing; such records were already refused). spark and storage compiled and passed inside sbt check.

MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer verdict on P7-WO-01f; then the P7-WO-08 combined-tree check.
```
