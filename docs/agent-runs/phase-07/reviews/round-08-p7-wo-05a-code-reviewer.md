# Code review round 8: P7-WO-05 Part A (storage-engineer)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: REQUEST CHANGES.** Schema work and pre-write validation good; real-sample tests and mutation evidence strong. Blocking: failure handling (finding 1, HIGH) and findings 2, 4, 5 (MEDIUM). Finding 3 needs a human decision.

## README Phase 7 gate items

| Gate item | Result | Evidence |
|---|---|---|
| Long text not in vector metadata | PASS | VectorIndexes.scala:84-85 (256-byte cap), checkMetadata :235-271; VectorLoad.scala:79-122; RealSampleSpec:148-184, VectorLoadSpec:69-88; M8 |
| Neptune IDs match Spark IDs | PASS | Staged bytes are Spark's (NeptuneLoad.scala:342-372; RealSampleSpec:101-105); userProvidedEdgeIds TRUE; HAS_TOPIC and AFFILIATED_WITH IDs equal DynamoDB keys (RunLoader.scala:308-328; RealSampleSpec:108-122); M11, M13, M17 |
| COAUTHORED_WITH traces to works | PASS | NeptuneLoad.scala:175-229; run without edge-support refused (RunLoader.scala:186-200); RealSampleSpec:124-146, RefusalSpec:231-270; M6 |
| DynamoDB keys fit access patterns | PASS | Tables.scala:85-258 (one GetItem or one Query with `begins_with run#`); window labels equal core `TimeWindow.label` |
| Loaders idempotent | PARTIAL | Identical reloads write nothing (RealSampleSpec:186-203, 302-357; M7, M10, M15, M16); recovery and changed-input reloads unsafe (findings 1, 2, 4) |
| AWS integration tests bounded and separately enabled | NOT JUDGEABLE | Part B, not authorized, not written |
| Reviewer approves schema and failure handling | Schema yes (LOW notes); failure handling **no** | Findings 1, 2, 4, 5 |

Other checks: module boundary holds (storage-api imports java.* and core only; build.sbt:176-195; fakes in the storage test tree). No literal endpoints or names. S3 layout sound (S3Layout.scala:41-54, 80-93; create-only). TTL only on disposable tables. Vector limits respected (4 non-filterable, at most 11 keys, filterable well under 2 KB; fakes enforce 500/100/20 MiB). All loader checks present. Batching and retry as reported. Rejected records carry provenance. Cleanup human-only (ports have no delete). Vendored 2.7 MB fixture acceptable (per-file sha256 in SOURCE.txt; synthetic .crc markers in TestKit.scala:151-180); must be regenerated if a CSV layout or record contract changes. sbt check verified (sbt-check.log:1412-1434); gate predates the parallel core config edits, so storage needs a fresh check after them.

WITHHELD when no works entry exists: correct (NeptuneLoad.scala:271-278; RunLoader.scala:574-579). Consequence: in the sample AFFILIATED_WITH is not in Neptune, the run stays PARTIAL and can never be registered.

## Findings

1. **HIGH.** COMPLETED and registered without confirming the Neptune loads: SUBMITTED counted complete (RunLoader.scala:832-835); run recorded COMPLETED, report written, registered (:842-860); COMPLETED returns ALREADY_LOADED (:479-490); SUBMITTED load ID reused regardless of outcome (:616-619); `GraphBulkLoader.status` (Graph.scala:139) never called. Failure: a relationships load fails (e.g. LOAD_DATA_DEADLOCK); ledger COMPLETED, registry lists the run, every reload ALREADY_LOADED; no automated recovery. Fix: status step; LOADED only on Neptune COMPLETED; FAILED reopens for resubmission; register only when every Neptune step is LOADED; fake status must return FAILED and IN_PROGRESS; tests and a mutation. Owner: storage-engineer.
2. **MEDIUM.** One mutable staging folder per run with mode AUTO (NeptuneLoad.scala:342-411, 415-417, 439; S3Layout.scala:128-155; RunLoader.scala:556-573, 606-621). A: a later pass adds AFFILIATED_WITH to the same folder; AUTO resumes and "only tries to process failed files", so the new file may never load. B: a table staged earlier is later withheld; unexpected object nobody may delete; permanent STAGING_MISMATCH. C: after a human graph repair, AUTO reloads nothing. Fix: staged-set hash in the key (`graph/neptune-load/<run>/<setHash16>/<kind>/...`), NEW for a new folder, resume only the same folder; test both transitions. Owner: storage-engineer.
3. **MEDIUM (human policy).** `updateSingleCardinalityProperties` TRUE (NeptuneLoad.scala:423-426): one graph holds the union of every run; last-loaded run wins on shared IDs; loading an older run after a newer one reverts values and `runId`; optional properties can never be cleared; elements dropped by a newer run remain; DynamoDB and vectors are per run, so stores can disagree. TRUE suits "latest run wins". Fix: ordering guard (refuse a run older than the ArtifactRegistry active pointer); document the runtime contract (rag filters on `runId`); record that stale elements need human repair. Owner: storage-engineer after the human decision.
4. **MEDIUM.** One loader at a time not enforced (RunLoader.scala:542-546 records a failed STARTED IfAbsent and continues; STARTED/FAILED/PARTIAL entered without a lease; Tables.scala:168-169, KeyValueStore.scala:116-117 "never overwritten" holds only under one writer). Two loaders both submit Neptune loads. Port does not require strongly consistent reads. Fix: stop when STARTED fails; ledger lease with owner and expiry via `IfVersion`; state `ConsistentRead` in the port contract. Owner: storage-engineer.
5. **MEDIUM.** COMPLETED despite retryable rejections (RunLoader.scala:722-725, 792-796; LoadModel.scala:183-184 `Embedder.embed` returns `Either[String, ...]`). Throttled embeddings rejected as EMBEDDING_INVALID; entry LOADED; never retried; EXISTING_ITEM_CONFLICT also finishes COMPLETED. Fix: retryable error type for the embedder; any non-invalid-input rejection keeps the entry FAILED or PARTIAL; tests. Owner: storage-engineer.
6. **MEDIUM (condition before Part B / full scale).** Whole run held in memory (RunLoader.scala:162-305; `maxFileBytes` LoadModel.scala:209 limits per file only). Fix: streaming or set-based checks. Owner: storage-engineer.
7. **LOW.** Report and registry written after the ledger is COMPLETED (RunLoader.scala:842-901); registry put at :881 not retried. Owner: storage-engineer.
8. **LOW.** Enrichment export copied before its hash is checked (CuratedEnrichment.scala:68-94); a wrong source fills the create-only folder permanently. Verify `ContentHash.ofFiles` first. `resolve` (:131-155) proves folder, not record: acceptable, documented. Owner: storage-engineer.
9. **LOW.** Fakes miss semantics the loader relies on: `RecordingGraphBulkLoader.status` always COMPLETED, no AUTO/RESUME source semantics (InMemoryVectorIndex.scala:152-181); `InMemoryKeyValueStore.batchGet` never returns UnprocessedKeys, no 16 MB limit (InMemoryKeyValueStore.scala:135-153); all reads strongly consistent. Modelled faithfully: conditional puts, BatchWrite unprocessed items, create-only objects, vector replacement. Part B notes: S3 412/409, sha256 storage on S3 objects, GetVectors returnMetadata/returnData. Owner: storage-engineer.
10. **LOW.** Read errors swallowed or not retried (TableWriter.scala:75-91 drops a permanent BatchGet error, mislabelled UNPROCESSED_AFTER_RETRIES; RunFiles.scala:140-153, ManifestReader.scala:87 not retried). Fail-closed but misleading. Owner: storage-engineer.
11. **LOW.** `idSets` passes with one side of a pair present (RunLoader.scala:325); `textHash` defaults to "" (VectorLoad.scala:92); no embedding-model key in vector metadata (VectorIndexes.scala:91-98); "unchanged" compares metadata only, so re-embedding with another model counts as unchanged (VectorLoad.scala:341). Owner: storage-engineer.
12. **INFO.** QuerySession order needs time-sortable `queryId`; TTL readers must filter expired items (addendum 3); no community-to-members lookup (not a stated pattern); cleanup "scan on runId" is a full-table Scan.

## Owner gaps

- (a) Core config fields: agree (domain-engineer), with `S3VectorsConfig.dimension` and `distanceMetric` validated against `models.embeddingModel`; then storage builds `LoadSettings` from config and re-runs `sbt check`.
- (b) A full Spark `works` JSON-lines entry works but is heavy at scale and worsens finding 6. Better: spark-engineer adds `externalIds(source) == sourceAuthorId` to the job-12 invariants (covered by the existing `invariantFailures` refusal), optionally with a narrow join-positions export or columns in `affiliation-edges` (needs a core contract and a human decision).

## Blocks (verbatim; Read used instead; none retried)

- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --porcelain --untracked-files=all modules/storage modules/storage-api build.sbt / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (three times)
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: piped command not allowed for code-reviewer: dependsOn\" / Why: Pipes are limited to read-only filters." (a `|` inside a quoted grep pattern)
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git grep -n \"def label\" -- modules/core/src/main/scala"
