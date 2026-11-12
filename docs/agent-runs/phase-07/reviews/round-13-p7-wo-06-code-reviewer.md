# Code review round 13: P7-WO-06 (test-engineer cross-module adversarial tests)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: REQUEST CHANGES** (findings 1-3). The 47 tests are well built (real Spark export via `AnalyticsRunner.execute`, core file contract, storage `RunLoader` over fakes; expected IDs read back from Spark's Parquet, not re-derived) and stay as they are. D1 is real and MEDIUM is the floor, but understated, and the report wrongly says DynamoDB entries are "protected (proven)". A cross-module legitimate-resume test is missing.

## Coverage (assignments.md row P7-WO-06)

| Item | Tests | Mutation |
|---|---|---|
| Neptune IDs equal Spark IDs | P7ExportToLoaderSpec.scala:120-202 | m1a :126 |
| COAUTHORED_WITH traces to work evidence | :220-316 | m1b :239 |
| Idempotent reload | :320-331; P7VectorMetadataSpec.scala:137-140; P7LoaderContentionSpec.scala:177-189, 305-309; changed inputs :333-469, 510-536; D1 pinned :479-508 | m1c :326; m1d :505 |
| Duplicate vector keys | P7VectorMetadataSpec.scala:96-141 | none |
| Long text refused | :180-207 | m2d |
| Missing and malformed metadata | :209-287 | none |
| DynamoDB conditional writes | P7LoaderContentionSpec.scala:87-313 | m2a, m2b |
| AFFILIATED_WITH (extra) | P7AffiliationAdversarialSpec | m2e |
| Neptune failure path (extra) | P7LoaderContentionSpec.scala:356-467 | m2c |

End to end confirmed (P7Kit.scala:441-483, :467-473; StableIds used only for AUTHORED and HAS_TOPIC, which have no Parquet ID field, P7ExportToLoaderSpec.scala:77-102). Hand counts re-derived from P7Kit.scala:62-86 (AUTHORED 11; COAUTHORED_WITH 7; AFFILIATED_WITH 3; PUBLISHED_IN 2; HAS_TOPIC 3); run-1 "AUTHORED 10" was a corrected slip. Deterministic (fixed clock, sorted part files P7Kit.scala:251-259, cached export; three runs agree). No production change in the test window (08:49-09:25); later storage changes are repair 05 (09:31-09:32).

## Findings

1. **MEDIUM (probable second defect).** "DynamoDB entries are protected (proven)" is overstated (report lines 17, 88; repair-05 line 7). RunLoader.scala:967-968 skips only on COMPLETED with the same hash; a different hash falls through to `TableWriter.write` (:979), which writes every absent key (TableWriter.scala:100-142); `RunLedger.record` (:127-135) refuses the new hash only after the write; the entry is still reported LOADED (:996, :1008). The test at P7ExportToLoaderSpec.scala:510-536 changes only existing keys. Scenario: after a PARTIAL pass, a same-run-ID re-run adds lines (new keys); new items are written, LOADED is reported, and the run can never reach COMPLETED without human repair. Vectors likely the same (RunLoader.scala:1031-1035). RunLedger.scala:44-48 doc repeats the premise. Owners: test-engineer (added-lines test, correct the claim); storage-engineer (fix). **Routed: sent to the running repair 05 (widened to the whole run).**
2. **MEDIUM.** D1 real (mutation-M1.log:55-66; RunLoader.scala:810-821 submits NEW whenever the set hash differs); trigger realistic (p7-wo-02b/sample-run-compare.txt:2, 24, 428-432). Worse than reported: the Neptune phase runs before DynamoDB (RunLoader.scala:943-946, 948), so changing COAUTHORED_WITH and edge-support together gives the graph new edge properties while evidence stays old, breaking "COAUTHORED_WITH edges can be traced to supporting work evidence". The pinned test changes only Researcher (:491-493). Owner: test-engineer (relationship + evidence variant). **Fix scope sent to repair 05.**
3. **LOW.** Legitimate-resume caveat right but untested cross-module: (a) pass 1 PARTIAL with AFFILIATED_WITH withheld, pass 2 COMPLETED; (b) a resume where only Parquet hashes or paths differ. Without these, an over-refusing fix passes. Owner: test-engineer.
4. **LOW.** `.fail` acceptable as a short-lived tracker, not at a gate: it passes on any failure (setup :484-497 or fixture exceptions); sbt-check.log:1448 counts it as passed; after the fix storage-engineer's own check goes red in adversarial ("expected failure but test passed") and storage-engineer cannot edit tests/adversarial. Gate condition: no `.fail` in tests/adversarial at the P7-WO-08 run. Owner: orchestrator, then test-engineer.
5. **LOW.** No quoted-CSV-value round-trip check: the fixture's quoting names (P7Kit.scala:70-72, :60) are never compared to Parquet in test 1 (:120-167). Owner: test-engineer.
6. **LOW.** Evidence: the P7-WO-06 work order text was not saved under work-orders/ (report's item numbering differs from assignments.md); sha256 files cover only test files. Owner: orchestrator. **Closed: `work-orders/p7-wo-06-test-engineer.md`.**
7. **LOW.** Loader tables use BatchGet then BatchWriteItem (no condition); "never overwrite" rests on the run lease; no test interleaves a write between get and put (the `f.tables.beforePut` hook at P7LoaderContentionSpec.scala:216 would allow it) or a lease expiring mid-entry. Real DynamoDB conditions are Part B. Owner: test-engineer.
8. **INFO.** The suite reuses storage-engineer's TestKit, fakes and settings (P7Kit.scala:20, 130-142, 377-382): shared fake blind spots.

NITs: P7ExportToLoaderSpec.scala:192-193 comment claims "endpoints swapped" tested (not); :204-216 a "teeth" test exercises only the test helper; :391-408 accepts two refusal codes though deterministic; P7VectorMetadataSpec.scala:53 names a nonexistent `extra` parameter; :79 catches only the full rendered text; no 256/257-byte boundary test; P7AffiliationAdversarialSpec.scala:28-29, 44 hard-coded windows; :139-148 builds the failure record itself.

## README Phase 7 required tests

Idempotent reload, missing/malformed metadata, duplicate vector keys, Neptune coauthor-edge endpoint and evidence validation (P7ExportToLoaderSpec.scala:220-316, 379-389), local fakes: covered. DynamoDB conditional writes: covered against fakes (finding 7). Serialization: indirect only (finding 5). Bounded AWS integration tests behind a profile: Part B (not P7-WO-06), recorded NOT RUN.

## Blocks (verbatim; Read and plain git status used instead)

- "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n "P7-WO-06" .../assignments.md"
- "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --short --untracked-files=all modules/storage modules/storage-api tests/adversarial/src"
