# P7-WO-07 documentation-engineer update-pass report (docs/storage.md after repairs 03 and 04)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks: `grep -c PENDING-REPAIR` gives 0 in docs/storage.md and README.md; 0 "draft" (case-insensitive) in docs/storage.md; docs/storage.md is 997 lines; README.md diff is 9 added lines (the Configuration note). Orchestrator note on the UNASSIGNED "repair runbook": `docs/` runbook is documentation-engineer's territory per its role file ("docs/ (architecture, data-lineage, threat-model, service-limits, runbook)"); it is recorded for a later phase (before Phase 14 live loads), not Phase 7.

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P7-WO-07 update pass (prose only, no sbt): bring docs/storage.md and the README "Configuration" note to the state after repair 03 and repair 04; replace every PENDING-REPAIR-03 marker with recorded behaviour, cite each claim, keep section 13 accurate, change the DRAFT status line, re-run the link check and read-only replays, update sample counts only from reports.

Summary: 0 PENDING-REPAIR-03 markers and 0 "DRAFT" labels left; every link resolves; every read-only replay matched. One number is the agent's own calculation, marked derived: 1,996 DynamoDB items (manifest record counts plus the RealSampleSpec assertion that items equal recordCount; no report states the total). The status line names what is still open for Part A: the P7-WO-08 combined-tree sbt check and the human Phase 7 gate.

FILES CREATED: none
FILES MODIFIED: docs/storage.md (rewritten with Write, then 4 Edits); README.md (one Edit: the Phase 7 storage-key paragraph under "## Configuration", line 2694)

CHANGED SECTIONS AND SOURCES ([s03] repair-03 report, [s04] repair-04 report, [r11]/[r12] review rounds 11 and 12, [wo05] p7-wo-05 work order, [graph]/[tables]/[sample] Graph.scala, Tables.scala, RealSampleSpec.scala):
- Header and status: "Phase 7 Part A ... as repaired by repair 03 and repair 04; Part B ... pending"; the two open items; review status line (round 12 APPROVE WITH CONDITIONS) [r12]
- 1 Evidence: [wo05], [s03], [r11], [rep04], [s04], [r12], [graph], [tables], [sample]
- 3.1: source version snapshot-2026-11-05, RUN_MISMATCH cross-check [s04]; Work-position phrase in invariantsChecked (replayed)
- 4 S3 key layout: staging key with per-kind set tag; content-addressed load-report.<tag16>.json; reportsBucket/logsBucket with curatedBucket fallback [s03]
- 5.1 Settings: NEW/RESUME never AUTO; statusPolls; lease 900 s (60-86400); poll-versus-lease check; config-v1 refusals; storage-loader/3; round 12 finding 1 as a Part B condition [s03], [s04] N3, [r12], [graph]
- 5.2 Staged-set folders: set hash rule; reviewer's tag-position judgment; 10 files staged on the sample; residual 2C [s03], [r11], [sample] 72-75
- 5.3 Neptune status step [s03] finding 1 and ASSUMPTIONS 4-6; [r11]
- 5.4 Latest run wins: both human decisions (the second changes the first's graph read rule); "older"; high-water mark; graph-writer lease; activation on COMPLETED; accepted consequences; remaining risks incl. round 12 finding 2 [run-status], [s03], [s04], [tables], [r12] findings 2, 6, 7
- 5.5 Runtime read contract (new): graph reads not filtered by runId; DynamoDB loader tables and vectors filtered by the active runId; ConsistentRead; rag notice; no active run in Phase 7 [s04], [tables], [r11], [r12] finding 6
- 5.6 AFFILIATED_WITH: WITHHELD path removed; WORK_POSITION_CHECK_MISSING; sample loads 50 rows (NEPTUNE) and 50 items (affiliation-edges) [s03], [sample] 37-51
- 5.7 Runtime graph queries (new): ParameterizedQuery (read-only clauses only, no string literals, every value a parameter); StorageApiSpec 18-69; read-only credentials are Part B plus Terraform [graph], [wo05], [05a]
- 6.1 Control tables: RunLedger lease and Neptune step states; ArtifactRegistry items (spark-run-load, active/spark-run, graph-writer/neptune) [s03], [s04], [tables] 143-151
- 6.2: 11 tables LOADED, written = recordCount, 0 rejected ([sample] 57-68); 1,996 items derived; names from config [s03]
- 7.1, 7.2: metric from config; embedding after the lease; filterable embeddingModel key (at most 128 bytes) and model rules [s03], [s04] N4, [r11] N7
- 8 Validation: table of repair 03 and 04 checks with mutation labels; memory bound per [s04]
- 9.1-9.3: idempotency list, UNREGISTERED, 16 MB limits, retry coverage, embedder error types, ConditionalPut read-back, round 12 finding 3 as a condition [s03], [s04] N5, N6, [r12] findings 3, 4
- 10: rejection and refusal codes; report stored before COMPLETED; activation field; enrichment hash and size checks; fixture at fixtures/p7-wo-02b [s03], [s04], [r11]
- 11: UNVERIFIED-HERE removed; AUTO question gone; RESUME and FIFO unverified [s03], [r12] finding 2
- 12 Cleanup: old staging tag folders; RunLedger reset after a human graph repair [s03], [r11] N7, [s04]
- 13.1 Open items: Part B SDK adapters (four approval records do not exist; ls gives 0); AWS integration suite not written, NOT RUN; bounded load test not run; read-only credentials; Part B conditions (round 12 findings 1-3, plus 4 and 7 as wording); full-scale memory condition plus round 10 finding 2; no active run in Phase 7; Terraform (Phase 12); repair runbook (not written); combined-tree sbt check; human gate
- 13.2 (new): round 12's re-judged gate table, labelled as the reviewer's judgment
- 14: recorded totals (storageApi 17, storage 130, full sbt-check lines) and mutation counts; not replayed (sbt forbidden)
- 15: replays updated and added
- README Configuration note: "DRAFT" and "still being written in repair 03" removed; keys optional in config-v1 but the loader treats a missing dynamoDb, neptune.loaderRoleArn, s3Vectors.dimension or s3Vectors.distanceMetric as a CONFIGURATION refusal at that key; metric from config; models.embeddingModel rule [s03], [r11]

COMMANDS RUN (read-only; exit 0 unless noted): wc, ls, grep, sed -n, cat, head on docs/storage.md, README.md, phase-07 records, storage sources and tests; git diff README.md, git diff --stat README.md, git status --short README.md docs/; jq on the p7-wo-02b manifests; shasum on the fixture manifests; find | wc -l on the fixture; header loop over fixture and Spark output (scratch file headers.txt in the session scratchpad) compared with diff against doc-headers.txt: exit 0; link check loop: exit 0; `ls docs/agent-runs/phase-07/ | grep -c '^human-gate-library-awsSdk'` printed 0 (grep exit 1, expected: no records).

TEST RESULTS: not run (sbt forbidden in this pass); section 14 quotes [s04] totals without claiming a replay.

VALIDATION RESULTS: PENDING-REPAIR markers 0 (storage.md and README); "DRAFT" 0; all 29 reference-link targets exist; every used label defined and every defined label used (undefined bracketed tokens are code literals); 5 inline README links exist; every "section N.N" cross-reference exists. Replays: load manifest run-9e35908d2405e70f02d7e11b7fb56137, coauthor-v1, 79 entries, snapshot-2026-11-05, 8 groups; DynamoDB JSON_LINES "11 1996"; run manifest invariantFailures [], 109 invariants, Work-position phrase count 1; load manifest sha256 ddf45938... and 500773632...; fixture 46 files, _load-manifest ddf45938..., _run-manifest f0fb67b6... (equal to [s03] and SOURCE.txt); all 10 CSV headers equal the section 3.3 table (each seen twice); Spark AFFILIATED_WITH folder has 4 files, fixture has _SUCCESS and part-00000.csv (as SOURCE.txt explains); approval records 0.

ASSUMPTIONS: (1) RealSampleSpec 37-82 passed in the repair 04 gate ([s04] storage 130/130); (2) 1,996 = sum of manifest recordCounts of the 11 DynamoDB JSON_LINES entries (derived); (3) mutation IDs C4 and C5 cover finding 11 as a whole; (4) "repair runbook" is the one named in [r11] and [s04]; no such file under docs/.

RISKS: no guard or permission block; all repository changes with Write and Edit; two scratch files written by shell redirect into the session scratchpad only. Discrepancies recorded in docs/storage.md, not fixed: (a) round 12 finding 7 pointer attribute list; (b) round 12 finding 2 overclaiming comment; (c) round 12 finding 4 UNREGISTERED wording; (d) "Latest run wins" says runtime answers filter on runId, changed for graph reads by "Loader on completion" (both stated); (e) round 8 "at most 11 keys per vector" predates embeddingModel; no new count reported; (f) the cited repair runbook does not exist. The round 12 gate predates build-engineer's build.sbt and VersionLedgerSpec edit.

MANUAL ACTION REQUIRED: the four human-gate-library-awsSdk-*.md records before Part B; the Phase 7 gate decision; optionally an owner for the repair runbook.

BLOCKED-ON OWNER: none for this order; repair runbook UNASSIGNED in the evidence.
BLOCKED-ON EVIDENCE: none for the docs; recorded missing: P7-WO-08 combined-tree sbt check, bounded load test, AWS integration suite run, the four approval records.
NEXT GATE: link check, command replay and evidence review of docs/storage.md and the README note by the orchestrator and code-reviewer; then the Phase 7 human gate.
```
