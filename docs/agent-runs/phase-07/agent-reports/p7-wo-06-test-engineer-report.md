# P7-WO-06 test-engineer final report (cross-module adversarial tests)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Logs copied from `tests/adversarial/target/p7-wo-06/` to `verification/p7-wo-06/` (14 files).
- `sbt-check.log`: 0 lines starting `[error]`; adversarial "Passed: Total 959, Failed 0"; `[success] Total time: 906 s ... 9:25:45 AM`; one "Recorded passing gate" line; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started`.
- Mutation logs M1 4/19, M2 5/28 failed, matching the report.
- `tests/adversarial/src` holds only `test`; no production file modified by this order.
- Defect D1 routed to storage-engineer: `repairs/repair-05-d1-neptune-same-run-change.md`.

```text
STATUS: DONE
OWNER: test-engineer
WORK ORDER: P7-WO-06. Cross-module adversarial tests under tests/adversarial/** only (test sources) for Spark export -> core file contract -> storage loader (fakes), items 1-7; show key tests would fail without the property; logs in tests/adversarial/target/p7-wo-06/; sbt -batch adversarial/test, then sbt -batch check; report production defects with their owner, without fixing them.

Summary: 47 new tests; 46 pass normally; 1 pinned as a known production defect (D1, owner storage-engineer, munit `.fail`). sbt check exit 0; the build recorded the gate. No production file touched.

D1 (MEDIUM, owner storage-engineer): after a PARTIAL load, a changed Neptune table under the same run ID still reaches the shared graph: the loader submits a new NEW load and the run reports COMPLETED with no refusal. DynamoDB entries are protected in the same situation (proven). Neptune tables are not: they have no per-entry RunLedger step, only the content-addressed `neptune#<kind>` steps. Realistic: the Spark run ID does not change while the code version stays spark-analytics/1, so a re-run after a code fix can produce new content under the same run ID.

FILES CREATED (tests/adversarial/src/test/scala/org/scholarchain/adversarial/storage/):
- P7Kit.scala (P7Export runs AnalyticsRunner.execute, jobs 1-13, once per JVM on a hand-checkable InputFixture with partitions.output = 2, cached as bytes; Hadoop run under snapshot-2026-11-10; RunFixture helpers keep the load manifest consistent; RealSample = vendored run-9e35908d..., snapshot-2026-11-05)
- P7ExportToLoaderSpec.scala (19 tests: items 1-3)
- P7VectorMetadataSpec.scala (9: item 4)
- P7LoaderContentionSpec.scala (13: items 5, 7)
- P7AffiliationAdversarialSpec.scala (6: item 6)
- Logs (gitignored) tests/adversarial/target/p7-wo-06/: run-1..3.log, scalafmt.log, baseline.sha256, mutation-M1/M2.log, revert-M1/M2.log, adversarial-test.started, adversarial-test.log, final.sha256, sbt-check.started, sbt-check.log
- No tests/adversarial/src/main.

FILES MODIFIED: none outside the new folder.

COMMANDS RUN:
- read-only cat, sed, grep, ls, find, git status, shasum: exit 0
- sbt -batch "adversarial/testOnly ...P7ExportToLoaderSpec" (run-1.log): exit 1, 2 failures (a wrong hand count AUTHORED 10 -> 11, corrected; and the D1 probe)
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.*" (run-2.log): exit 1, 2 test-side mistakes corrected (item lookup by runKey alone; a "changed" DynamoDB input that produced identical items)
- same (run-3.log): exit 0
- sbt -batch adversarial/Test/scalafmt adversarial/Test/scalafmtCheck: exit 0 (5 files reformatted)
- mutation M1 (mutation-M1.log): SBT_EXIT=1; reverted with Edit; shasum -c SHA_CHECK_EXIT=0
- mutation M2 (mutation-M2.log): SBT_EXIT=1; reverted with Edit; shasum -c SHA_CHECK_EXIT=0
- sbt -batch adversarial/test, background (adversarial-test.log): ADVERSARIAL_TEST_EXIT=0
- one test-name correction with Edit after that run (the run below is on final sources)
- sbt -batch check, background, started 2026-11-12T15:10:26Z after the last edit: SBT_CHECK_EXIT=0

TEST RESULTS (sbt-check.log; 0 [error]; final.sha256 matches):
    [info] Passed: Total 17, Failed 0, Errors 0, Passed 17
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 130, Failed 0, Errors 0, Passed 130
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 959, Failed 0, Errors 0, Passed 959
    [success] Total time: 906 s (0:15:06.0), completed Nov 12, 2026, 9:25:45 AM
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
adversarial 912 -> 959 (+47); sbt -batch adversarial/test "Passed: Total 959", 522 s.

PER TEST:
P7ExportToLoaderSpec (19: 18 PASS, 1 expected failure):
- 1. every staged Neptune node and edge :ID equals the Spark Parquet ID (all 10 layouts; hand counts Researcher 5, Work 5, Venue 1, Institution 2, Topic 2, AUTHORED 11, PUBLISHED_IN 2, HAS_TOPIC 3, AFFILIATED_WITH 3, COAUTHORED_WITH 7; staged bytes exactly the Spark part files, 2 per layout; no marker staged; fake loaded set equals staged; affiliation-edges and work-topic-links keys equal the Neptune :IDs): PASS
- 1. AUTHORED (:START_ID, :END_ID, mentionId) equal the Parquet row and :ID equals authoredEdgeId with coauthor-v1 (coauthor-v2 differs for every row): PASS
- 1. teeth: shifted, dropped or extra ID reported: PASS
- 2. every COAUTHORED_WITH edge has exactly jointPublicationCount edge-support items (each a Work node, matching the Parquet support set; years and representative works consistent; no orphan; B-C count 2): PASS
- 2. support line removed -> REFUSED COAUTHOR_EVIDENCE_MISMATCH, nothing written: PASS
- 2. count + 1 in a core-valid row -> REFUSED COAUTHOR_EVIDENCE_MISMATCH: PASS
- 2. supporting work not a Work node -> REFUSED COAUTHOR_EVIDENCE_MISMATCH: PASS
- 2. orphan support item -> REFUSED COAUTHOR_EVIDENCE_MISMATCH: PASS
- 3. second load -> ALREADY_LOADED, fake unchanged, 0 status calls, ALREADY_ACTIVE: PASS
- 3. after COMPLETED, changed manifest -> REFUSED RUN_MISMATCH, nothing written: PASS
- 3. one tampered CSV byte -> CONTENT_HASH_MISMATCH: PASS
- 3. changed manifest content hash -> CONTENT_HASH_MISMATCH: PASS
- 3. shifted node :ID (hash recomputed) -> DANGLING_ENDPOINT: PASS
- 3. shifted relationship :ID -> CSV_INVALID or DUPLICATE_ID_ACROSS_FILES: PASS
- 3. swapped columns -> CSV_INVALID: PASS
- 3. added part file -> CONTENT_HASH_MISMATCH; recomputed -> DUPLICATE_ID_ACROSS_FILES; notes.txt -> UNEXPECTED_DATA_FILE: PASS
- 3. non-empty _SUCCESS, garbage .crc, _temporary/.../part-00009.csv with a foreign row -> COMPLETED, none staged or loaded: PASS
- 3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph: PASS as munit `.fail` (defect D1)
- 3. after a PARTIAL pass, a changed DynamoDB table -> entry FAILED with written 0, items unchanged, not COMPLETED, no active run: PASS
P7VectorMetadataSpec (9 PASS): baseline one vector per summary keyed <run>/<summaryId>, metadata strings at most 256 bytes, none is the rendered text, textRef resolves; identical duplicate in the other part file (duplicatesIdentical 1, 0 rejected); same key other content -> later line DUPLICATE_VECTOR_KEY, first wins, run completes, reload writes nothing; 300 ASCII bytes in "source" -> VECTOR_METADATA_INVALID, no vector, value nowhere in metadata; 100 CJK chars (300 UTF-8 bytes) refused (bound in bytes); teeth: 11-byte source accepted; no textHash, broken JSON, foreign record -> 3 x RECORD_INVALID with s3:// inputPath and record number, entry stays LOADED; stored vector with same key but missing textRef and textHash -> EXISTING_VECTOR_CONFLICT, never replaced, PARTIAL, not activated; live index without declared non-filterable keys -> REFUSED INDEX_MISMATCH, nothing written.
P7LoaderContentionSpec (13 PASS; second loader run from inside the first loader's port calls): run lease -> REFUSED LOAD_IN_PROGRESS_ELSEWHERE; graph-writer lease: newer run M (11-20) during N's Neptune phase -> not COMPLETED, "graph-writer lease is held by adv-loader-1", 0 graph requests, mark stays N, nothing of M staged, no run-scoped items, M PARTIAL with lease released; after N, M completes and is active; older run O after mark N -> REFUSED RUN_NOT_NEWER_THAN_GRAPH; same-snapshot S (11-10) -> REFUSED "same snapshot"; pointer never moves back (reload O after N -> ALREADY_LOADED, NOT_ACTIVATED); older PARTIAL run resumed after N -> REFUSED; activation race (M completes inside N's pointer put -> M ACTIVATED, N NOT_ACTIVATED, pointer M at version 1); conflicting edge-support item -> entry FAILED for two loaders in a row, never overwritten, never active; crash during submit holding both leases: before expiry same run LOAD_IN_PROGRESS_ELSEWHERE and newer run gets nothing into the graph; after leaseSeconds + 1 a second loader completes; crashed loader returns ALREADY_LOADED and writes nothing; then M completes; 7. nodes FAILED twice -> PARTIAL, relationships not submitted, not active; pass 2 RESUME then relationships NEW -> COMPLETED and active; no AUTO; 7. relationships FAILED twice -> nodes LOADED, not resubmitted, graph holds node files only, not active; pass 2 RESUME -> COMPLETED; 7. FAILED nodes load that committed 3 files -> RESUME processes exactly the rest, active only at the end; 7. IN_PROGRESS then nodes FAIL (relationships fail with the dependency) -> PARTIAL, not active until COMPLETED; nodes RESUME; no AUTO.
P7AffiliationAdversarialSpec (6 PASS): Spark's mentionMappingViolations on real job 1 tables returns {} for exported edges and {<edgeId>|authorId} for the bug edge (B's x2 mention: LINKED, own link and ACCEPTED decisions, AUTHORED row, no OpenAlex ID); Ledger.invariant records InvariantFailure(loader-edges, MentionMappingInvariant, 1); run with the bug edge and Spark's failure record -> REFUSED RUN_HAS_INVARIANT_FAILURES, nothing written; boundary (teeth): without the failure record the loader loads the bug edge (accepted human decision "Spark checks it"); MENTION_MAPPING edge naming another researcher's mention -> WITHHELD MENTION_MAPPING_UNSUPPORTED; run manifest without the passed Work-position invariant in 4 forms (older wording, dropped, another job name, respaced phrase) -> AFFILIATED_WITH and affiliation-edges WITHHELD WORK_POSITION_CHECK_MISSING, AUTHORED LOADED, PARTIAL, not active; unmodified -> COMPLETED; phrase with violations but no failure record -> REFUSED RUN_MANIFEST_INVALID.

MUTATIONS (test code only, all killed): M1 "Failed: Total 19, Failed 4" (m1a expected AUTHORED IDs with coauthor-v2 -> fails :126; m1b count assertion inverted -> :239; m1c PARTIAL first load before the "writes nothing" check -> :326; m1d `.fail` removed from D1 -> :505 "a new graph load was submitted: COMPLETED None", obtained 3, expected 2). M2 "Failed: Total 28, Failed 5" (shared loader ID; older run with no newer mark; nodes failing once; 11-byte "long" value; no Spark failure record). Reverts verified (SHA_CHECK_EXIT=0).

VALIDATION RESULTS: scalafmtCheck passed; uses the approved test edges adversarial -> storage and -> sparkAnalytics; no build, library or production change; all edits with Edit or Write; deterministic (fixed clock, fixture, local Spark), about 30 s test time per targeted run.

ASSUMPTIONS: (1) "a changed input is caught" covers a changed table under the same run ID after a PARTIAL pass (Spark CSV and JSON-lines output is deterministic per run ID; only Parquet hashes and paths legitimately differ, not loaded); (2) relabelling the real sample's snapshot (M, S) is a test-input change; (3) a crash is an exception from the Neptune submit port; a FAILED-but-partly-committed load is modelled by marking files loaded in the fake; (4) D1 pinned with munit `.fail` keeps the gate green while visible.

RISKS:
- D1 (MEDIUM): after a PARTIAL pass, a changed Neptune table under the same run ID with a self-consistent manifest is staged as a new set and loaded NEW, overwriting the shared graph (updateSingleCardinalityProperties TRUE); the run reports COMPLETED. By code reading: RunLoader.scala:953-1022 (DynamoDB entry steps terminal on COMPLETED with a hash check); RunLedger.scala:283-284 (Loaded "not terminal"); RunLoader.scala:895-942 (stageAndLoad). Legitimate trigger: Spark re-run after a code change under spark-analytics/1.
- INFO (round 12 finding 3): two processes sharing one loaderId defeat the run lease (m2a); the composition root must make loaderId unique.
- INFO (accepted "Spark checks it"): a post-Spark tamper of AFFILIATED_WITH join fields pointing to a sibling LINKED mention, with consistent hashes and a clean manifest, is loaded (pinned by the item 6 boundary test).
- Guard blocks: none. Stop hook blocked stops three times during the background check (expected); marker untouched; the build recorded the gate.
- A few duplicate read-only background wait loops; all finished.

MANUAL ACTION REQUIRED: copy logs (done by the orchestrator).
BLOCKED-ON OWNER: storage-engineer, defect D1: refuse, or do not submit, a Neptune set whose table content hash differs from the one an earlier pass of the same run ID loaded (a per-entry Neptune ledger step with the COMPLETED-hash rule, or refusing a run-step takeover with a different load manifest once any Neptune set is LOADED); a legitimate resume (only Parquet hashes or paths differ) must still be accepted. Failing test: P7ExportToLoaderSpec "3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph"; remove `.fail` after the fix. Reproduce: remove `.fail`, run sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.P7ExportToLoaderSpec".
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer review of these tests and D1; storage-engineer fix; Phase 7 human gate.
```
