# Code review round 15 (final): P7-WO-06 step 2 and the P7-WO-08 combined-tree gate run

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** Nothing HIGH or MEDIUM. Round 13 findings 1, 2, 3, 4, 5, 7 and all NITs closed; round 14 C2 closed. The gate log is a full passing combined-tree `sbt check`, started after the last edit. Findings 1-4 are LOW, conditions before Part B; none blocks the Phase 7 Part A gate.

## Checks

- Round 13 finding 1 closed: DynamoDB added keys P7ExportToLoaderSpec.scala:626-650, vectors :652-681, shared assertion :526-576 (graph requests, loaded set, staged files, items, vectors, objects); B1a (mutation-B.log:82-111, :112-135). The "protected (proven)" claim corrected (:492-495; report line 74), consistent with mutation-B.log:56, :86.
- Finding 2 closed: :683-736 (changed run loads alone :718-720; both entries named; count 2 and support items kept); B1a (:136-159).
- Finding 3 closed, both resumes COMPLETE: 3a :740-786; 3b :828-867 (Parquet bytes, hashes, paths and manifest sha differ; ALREADY_LOADED; no graph request; run step bound to the new sha); B1b, B1c (:160-183).
- Finding 4 closed: no munit `.fail` (only `fail(...)` calls and the fake's `f.graph.fail("load-0001")`, P7LoaderContentionSpec.scala:453); P7Kit.scala hash unchanged (baseline-0-tests.sha256:28 = final.sha256:28); orchestrator grep empty.
- Finding 5 closed: :900-945 (own RFC 4180 reader agrees with core's, :923; 7 (layout, column) pairs vs Parquet; comma, quote, edge spaces; raw quoted bytes :939-940); B1d (:184-204).
- Finding 7 closed: foreign write between BatchGet and BatchWrite pinned P7LoaderContentionSpec.scala:548-579 (decorator :478-500); lease expiry mid-entry in DynamoDB (:612-659) and the last vector entry (:661-692): stores equal a clean load, run step COMPLETED, late loader PARTIAL LEASE_LOST, never activates; B2a, B2b, B2c (:211-250).
- NITs closed: swapped endpoints :197-213; helper-only teeth test labelled with an extra-ID case :217-235; single CSV_INVALID :410-422; vector doc (:53-60), prose pieces rejected (:78-91); byte boundary P7VectorMetadataSpec.scala:218-247 (min(declared, 256) = 32 for "source"; B2d :12-24); affiliation windows from the run manifest (P7AffiliationAdversarialSpec.scala:29-32); failure record and check count from Spark's Ledger (:90-109, :156-169).
- Mutation tally 12 = "Failed: Total 57, Failed 12" (mutation-B.log:253, SBT_EXIT=1); revert 39/39 OK; final.sha256 = baseline-1.sha256; only the four storage specs changed.
- Rewritten DynamoDB test (:604-624): REFUSED; prefix `RUN_CONTENT_CHANGED at RunLedger <run>/content: `; "differs in 1 ... (DYNAMODB/path-evidence/JSON_LINES changed)"; no entries; items equal pass 1; content step unchanged; nothing active; refused again on a third pass.
- No production change: production-check.log 167 OK, PROD_SHA_CHECK_EXIT=0; storage sources equal baseline-2.
- Gate (P7-WO-08) and round 14 C2: started 16:36:57Z; format checks at 10:37:00 local (sbt-check.log:6-11); 867, 17, 292, 682 (1 skipped), 88, 143, 969 with 0 failed (:1443-1449); `[success] Total time: 910 s` (:1450); meta-build 88/88 (:1457); "Recorded passing gate" (:1464); SBT_CHECK_EXIT=0 (:1465). The skipped test predates this work.

## Findings

1. **LOW.** P7LoaderContentionSpec.scala:581-591 `registryNamesTaker` does not check the named report is the taker's (doc and report line 62 say it does). Fix: assert the object's attempt equals `tk.attempt`, or compare with the active pointer's report reference. Owner: test-engineer, with the P7-WO-06b-1 fix. **Recorded in the Part B conditions.**
2. **LOW.** P7-WO-06b-1 rated correctly but understated: `done` built with `lease.version + 1` and registered before `release` (RunLoader.scala:1251-1252); failed release returns PARTIAL with `lease.version` (:1260) (attempt 17 vs 16, run-3.log:20). By code reading: the late loader can register first (IfAbsent), the taker's put returns Unchanged, the taker activates with its own report reference (:1259): registry and active pointer name different reports (provenance error). Data correct; LOW right; deferral right; the proposed fix covers both orderings. Owners: storage-engineer, test-engineer, orchestrator (wording). **Wording widened in `work-orders/p7-wo-05-storage-engineer.md`.**
3. **LOW.** The BatchWriteItem limit is rated and deferred correctly, but P7LoaderContentionSpec.scala:548-579 pins the overwrite as expected, so a future conditional-write fix turns adversarial red in storage-engineer's own check. Fix: route any such fix together with test-engineer. Owner: orchestrator. **Recorded.**
4. **LOW.** run-status.md:93 wrongly said the AWS suite is "written, tagged `aws`, NOT RUN"; no suite exists. Owner: orchestrator. **Corrected in run-status.md.**
5. **INFO.** The 167 production files are 146 live `modules/**/src/main` files plus 21 copies under `modules/storage/target/p7-wo-05a-r3/baseline/` (production-check.log:147-167); live files unchanged.
6. **INFO.** Stale status text in docs/storage.md:3-7, :24-26 (documentation-engineer; **routed**) and orchestrator-summary.md (orchestrator; **updated**).
7. **INFO.** The reviewer could not recompute sha256 or grep the tree.

## Final README Phase 7 gate table

| Gate item | Status | Evidence |
|---|---|---|
| Long text is not stuffed into vector metadata | PASS (fakes) | P7VectorMetadataSpec.scala:62-103, 189-247; B2d |
| Neptune graph identifiers match Spark output identifiers | PASS (fakes, real Spark export) | P7ExportToLoaderSpec.scala:125-172, 174-215 |
| COAUTHORED_WITH edges can be traced to supporting work evidence | PASS (fakes) | :239-335; same-run split refused :683-736 |
| DynamoDB keys support stated access patterns | PASS | round 12; storage sources unchanged since baseline-2 |
| Loaders are idempotent | PASS locally | :339-350, 3a/3b :740-867, contention suite, gate log; open before Part B: P7-WO-06b-1, BatchWriteItem limit, live Neptune RESUME and queue order |
| AWS integration tests are bounded and separately enabled | **NOT MET** | Part B not authorized; the four `human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata}.md` records do not exist; no suite written; bounded suite not run |
| The reviewer approves schema and failure-handling behavior | PARTIAL | Part A approved (rounds 12, 14, 15) with the conditions in `work-orders/p7-wo-05-storage-engineer.md`; Part B adapters do not exist |
| Work order: "Run sbt check and the bounded storage integration suite" | sbt check PASS; suite NOT RUN | sbt-check.log:1443-1465 |

## Blocks (verbatim; Read used instead)

"BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer" (grep on mutation-B.log; git show HEAD:README.md | grep with `\|`); "BLOCKED ... What: command not on the code-reviewer read-only allowlist: wc -l ..."; "BLOCKED ... What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --short --untracked-files=all tests/adversarial".
