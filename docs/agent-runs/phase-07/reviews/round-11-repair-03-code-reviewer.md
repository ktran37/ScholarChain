# Code review round 11: repair 03 step 3 (storage-engineer)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE WITH CONDITIONS.** Every routed item CLOSED with tests and killed mutations; nothing HIGH. New MEDIUM N1 and N2 concern the cross-run "Latest run wins" design; they wait on the human decision about the active-pointer writer and must close before any live load (Part B or Phase 11) and before rag relies on the runtime contract.

Evidence: sbt-check.log:1432 `[success] Total time: 871 s`, storage 111/111 (:1429), storageApi 16/16 (:1427), `SBT_CHECK_EXIT=0` (:1447); mutation-A.log read in full (8 mutations, each attributable, :104-391); B and C hunks read; fixture 46/46 sha256 equal SOURCE.txt:32-55.

## Routed items (all CLOSED)

| Item | Evidence |
|---|---|
| R8 F1 Neptune completion | RunLoader.scala:626-738, :822-830, :1007-1010; Graph.scala:125-133; NeptuneStatusSpec:21-93, 157-192; A1, B1, B2 |
| R8 F2 staged-set folders | NeptuneLoad.scala:308-351; S3Layout.scala:140-184; RunLoader.scala:725-736; NeptuneStatusSpec:95-155; A2, B3. Residual 2C (after a human graph repair the ledger still says LOADED): human ledger reset, put in the repair runbook |
| R8 F3 + "Latest run wins" | NeptuneLoad.scala:432-438, :455; RunOrder.scala:20-60; RunLoader.scala:440-469 (before plan at :537); Tables.scala:154-162; LoadGuardSpec:87-139; B4, D4. Effectiveness: N1, N2 |
| R8 F4 lease, STARTED stop, ConsistentRead | RunLedger.scala:134-216; RunLoader.scala:540-547, :757-766; KeyValueStore.scala:119-125; LoadGuardSpec:35-81; A3, B5, B6, D5. See N3 |
| R8 F5 embedder and rejections | LoadModel.scala:56-82, :232-250; VectorLoad.scala:151-166; RunLoader.scala:908-910, :978-979; A4, B7, D3 |
| R8 F6 condition | Bound accurate (2,652,473 bytes re-summed; largest 771,724). Omission: CuratedEnrichment.scala:82-94 reads the whole enrichment export with no `maxFileBytes` check; every embedding (dimension x 4 bytes) is held in memory. Add both to the bound |
| R8 F7 report and registry first | RunLoader.scala:1039-1050, :1058-1099, :472-499; RealSampleSpec:89-139; B8, C1 |
| R8 F8 hash before copy | CuratedEnrichment.scala:117-121; RealSampleSpec:315-336; A5 |
| R8 F9 fakes | InMemoryVectorIndex.scala:154-280; InMemoryKeyValueStore.scala:135-217 |
| R8 F10 read errors | TableWriter.scala:88-93; VectorLoad.scala:366-371; ManifestReader.scala:97-102; A8, C2, C6, D1 |
| R8 F11 idSets, textHash, model | RunLoader.scala:315-351, :399-408; VectorLoad.scala:205-212, :100, :381-390; C4, C5 |
| "Spark checks it" | RunLoader.scala:257-297; NeptuneLoad.scala:257-286; RealSampleSpec:36-87, :419-441; C7 |
| R10 F1 invariant presence | NeptuneLoad.scala:225-248; RealSampleSpec:338-376, :378-385; A6 |
| R9 F2 config refusals | LoadModel.scala:325-373; StorageApiSpec:207-208; LoadGuardSpec:209-246; A7, C8, C9, D2 |
| R9 F3 role ARN | LoadModel.scala:311-313, :392-395; LoadGuardSpec:265-278 |

## Judgments

- **Staged-set tag after the kind: sound, better than the suggested layout** (no cross-kind reloads; endpoint checks run on the whole run before staging, NeptuneLoad.scala:115-155; no prefix capture, S3Layout.scala:86-102, :153-158; a tag collision fails closed).
- **"Older" by snapshot date: sound fail-closed order.** Failure modes: (a) only compared with the active pointer, which nothing writes (N1); (b) a legitimate same-snapshot re-run is refused permanently; a human-authorized override naming the expected active run ID would be better (LOW); (c) `provenance.sourceVersion` not cross-checked with `location.snapshot` (INFO); (d) code version ignored, so newer data built by older code wins (state it).
- **Lease: sound for one run** (RunLedger.scala:159-184). Crash holding the lease blocks until expiry (900 s); crash between submit and SUBMITTED resubmits NEW (harmless); crash after register before release writes a second report and the registry still points at the first, whose `attempt` will not match the final ledger version (LOW). Gaps: N2, N3.
- **Fakes now faithful** (Neptune QUEUED/IN_PROGRESS/FAILED, dependency failure, NEW/RESUME/AUTO, 64-load cap; DynamoDB UnprocessedKeys, 16 MB, IfVersion on absent item, permanent errors). Unmodelled, acceptable for Part A: FAILED Neptune job modelled as loading nothing (real may commit partly; harmless with stable IDs); load-status retention assumed forever; conservative RESUME reading unverified live; reads never eventually consistent by contract (Part B must set `ConsistentRead = true`).

## Findings

- **N1 MEDIUM (blocked on the human).** The ordering guard does nothing today, and the runtime contract does not fit a shared overwritten graph. RunLoader.scala:440-469 compares only with `active/spark-run`; Tables.scala:157-162 says the loader never writes it and reads filter on its `runId`; every node and edge carries a single-cardinality `runId`; `updateSingleCardinalityProperties` TRUE (NeptuneLoad.scala:455). Scenario 1: A active, N loads; shared elements carry `runId=N`, reads filtering on A lose them while the pointer stays on A (in Phase 7 indefinitely: with no embedder vectors are DEFERRED, the run stays PARTIAL and is never registered, RealSampleSpec:443-453). Scenario 2: A active (11-01), N (11-10) loads unactivated, M (11-05) passes the guard and overwrites N. Scenario 3: no pointer, any order loads. Fix after the decision: a loader-maintained high-water mark (newest run that started writing the graph, IfVersion at lease time before any graph write); restate the graph read contract. Owner: human, then storage-engineer; tell rag-engineer.
- **N2 MEDIUM.** Lease is per run (RunLedger.scala:134-185) but the graph is shared: two runs can load concurrently and interleave writes. Fix: a graph-writer lease (one item, IfVersion) across the Neptune phase, or the N1 high-water mark under the same condition. Owner: storage-engineer.
- **N3 LOW.** Renewal too coarse in the Neptune phase (RunLoader.scala:811 one `hold()`; :821-834 run without renewal; LoadModel.scala:417-421 allows polling time to exceed `leaseSeconds`; ledger writes not tied to the current lease, RunLedger.scala:92-123). LoadGuardSpec:62-81 still submits relationships after the lease is lost. Fix: `hold()` before each submit and in the poll loop, or refuse settings where polling time plus margin is not below `leaseSeconds`. Owner: storage-engineer.
- **N4 LOW (condition before Phase 8).** Embeddings computed in `plan()` on every pass, before the lease and regardless of the vector step's state (RunLoader.scala:249, :370-421, :417, :540, :945-958). Fix: skip when COMPLETED; embed after the lease. Owner: storage-engineer.
- **N5 LOW.** Ledger calls (`acquire`, `renew`, `release`, step `record`/`get`) not retried on transient errors (RunLoader.scala:650-660, :725, :1046); a throttled release leaves the run STARTED until expiry. Owner: storage-engineer.
- **N6 LOW.** ALREADY_LOADED returned when the registration check fails (RunLoader.scala:514-523; RealSampleSpec:109-120); activation must treat a non-empty `refusal` as not registered. Owner: storage-engineer and the activation owner.
- **N7 INFO.** Embedding-model change keeps the run PARTIAL (needs a new index version or a human); old staging folders accumulate (human cleanup); self-reported python edit (1A residual).

No regressions (identical reload still writes nothing and makes no status calls, RealSampleSpec:256-268).

## README Phase 7 gate (re-judged)

| Gate item | Result |
|---|---|
| Long text not in vector metadata | PASS (VectorLoad.scala:87-133; RealSampleSpec:218-254) |
| Neptune IDs match Spark IDs | PASS (RealSampleSpec:141-193) |
| COAUTHORED_WITH traces to works | PASS (NeptuneLoad.scala:163-217; RunLoader.scala:196-210; RealSampleSpec:195-216) |
| DynamoDB keys fit access patterns | PASS (Tables.scala:85-275) |
| Loaders idempotent | PASS locally for one run; live RESUME unverified; cross-run ordering is N1 |
| AWS integration tests bounded and separately enabled | NOT MET (Part B not authorized; bounded load test not run) |
| Reviewer approves schema and failure handling | PARTIAL (schema and single-run yes; shared graph waits on N1, N2 and the pointer decision) |

## Active-pointer writer (reviewer's view)

With one shared graph and overwrite TRUE, loading already changes what the graph serves; an activation step can gate only DynamoDB and vectors.
- **A: loader writes it on COMPLETED (IfVersion replace, IfAbsent first).** Consistent with "Latest run wins". Failure modes: (1) during a load, shared elements already carry the new run ID; (2) no human gate before serving; (3) graph rollback to an older run impossible; (4) two runs completing together race (loser re-reads and re-checks); (5) widens the loader's write authority (needs explicit authorization).
- **B: separate activation step.** Human gate. Failure modes: (1) the A(1) window lasts until activation; (2) N1 scenario 2 unless a high-water mark; (3) activating a non-COMPLETED or unregistered run unless checked; (4) no owner today. Coherent only with blue/green graphs or run-scoped elements.
- **Recommendation: A, plus the N1 high-water mark and the N2 graph-writer lease; restate the graph read contract to "latest loaded run" (DynamoDB and vectors stay filtered by run). B only with blue/green Neptune.**

## Blocks (verbatim; the reviewer's own allowlist errors; not retried)

`git -C ... diff --no-color --stat HEAD -- ...`; a compound grep on sbt-check.log; `wc -l .../sbt-check.log`; `git -C ... status --short -- ...`; `git diff --no-index --stat /dev/null ...` (Read or the plain form used instead).
