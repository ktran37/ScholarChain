# Code review round 12: repair 04 (storage-engineer activation, high-water mark, graph-writer lease)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE WITH CONDITIONS** (APPROVE in two-way terms). Every routed item CLOSED with a test and a killed mutation. Nothing HIGH or MEDIUM. Three LOW items close before Part B or any live load; they do not block the Part A gate.

Gate evidence: verification/p7-wo-05a-r4/sbt-check.log storageApi 17/17 (:1430), storage 130/130 (:1432), `[success] Total time: 867 s` (:1437), `SBT_CHECK_EXIT=0` (:1452); check-revert-B.log 38/38. build.sbt and VersionLedgerSpec.scala are now modified by build-engineer's parallel edit, after this gate: the combined tree needs a fresh `sbt check`.

## Routed items (all CLOSED)

| Item | Evidence (load/ paths) |
|---|---|
| Activation on COMPLETED | Order RunLoader.scala:1136-1151; IfAbsent ActiveRun.scala:70, IfVersion :83-93; lost race :119 (5 rounds); never backwards `RunOrder.mayLoad` :84; malformed left alone :95-100; refusal not registered RunLoader.scala:551-552; ActivationSpec:26-150; M12, M13, M14, M15, M16, M19 |
| N1 high-water mark | One conditional put GraphWriter.scala:127-186 at RunLoader.scala:876-894 before staging; pre-check :462-463, :566; scenario 2 refused LoadGuardSpec:181-191 (M1); mark under lease at each submit :226-244 (M2); race lost :246-268; malformed fails closed :208-224 |
| N2 graph-writer lease | GraphWriter.scala:153-160; LoadGuardSpec:272-332; M3, M4 (residual: finding 2) |
| N3 renewal and settings | Before every submit RunLoader.scala:674-679 and poll :756-765; `holdGraph` :819-829; LoadModel.scala:484-502; LoadGuardSpec:77-78 (M5), :90-112 (M6), :114-128 (M7) (residual: finding 1) |
| N4 embedding | `VectorPlan` lines only RunLoader.scala:152-162; after `hold()`, skipped when COMPLETED :1035-1056; LoadGuardSpec:132-156; corrected M8 |
| N5 retries and read-back | ConditionalPut.scala:25-44, used by RunLedger.scala:58-59, :83-87, GraphWriter.scala:89-98, ActiveRun.scala:68, :112; ActivationSpec:154-217; M9, M10 (see finding 3) |
| N6 UNREGISTERED | RunLoader.scala:537-552; RealSampleSpec:117-134 (`g.mutations == 0`); M11, M19 |
| Finding 6 size check and bound | CuratedEnrichment.scala:82-111 (`head` before `get`, FILE_TOO_LARGE); bound LoadModel.scala:321-343; RealSampleSpec:334-357; M17 |
| LOW notes | RunOrder.scala:19-27; residual 2C RunLedger.scala:44-45, NeptuneLoad.scala:441-443; snapshot cross-check ManifestReader.scala:55-60, RefusalSpec:39-52, M18 |

Graph read contract consistent (Tables.scala:167-177, NeptuneLoad.scala:432-440, GraphWriter.scala:20-37, RunOrder.scala:14-17); exceptions: finding 2 overstatement and docs/storage.md (finding 5).

Regressions: none. Identical reload writes nothing and makes no status calls (RealSampleSpec:275-287); a pointer already naming the run writes nothing (ActivationSpec:145-149). Test adjustments justified (DynamoLoadSpec:228-231, RealSampleSpec:94-100). Assumption 5 acceptable (tables and vectors never ahead of the graph; pointer never backwards), bounded in kind but not time (finding 6). M8 disclosure honest (mutation-B.log failures all belong to other mutations; corrected M8 killed in mutation-C.log:123-146).

## Findings

1. **LOW (N3 residual).** `RetriedCallsPerRenewal = 5` (LoadModel.scala:495-502) undercounts: the FAILED-then-RESUME path has up to 8 retried calls (ConditionalPut.scala:37-41 adds read-backs) and call latency is uncounted. Defaults safe (8 x 1.5 s = 12 s within the 30 s margin). Scenario: `RetryPolicy.of(10, 60000, 60000)`, `leaseSeconds = 3000`, `statusPollMillis = 0` passes the check but the worst gap is about 4,320 s; the lease expires; IfVersion stops this loader at its next renew, but a job may already be in flight. Fix: count the worst path or cap the retry policy relative to `leaseSeconds`. Owner: storage-engineer. **Condition before Part B.**
2. **LOW (before Part B).** The lease is not a fencing token for Neptune; NeptuneLoad.scala:437-440 ("A load never reverts newer values...") overclaims. (a) RunLoader.scala:889-893 releases the lease while SUBMITTED jobs still run (normal with `statusPolls = 1`, LoadModel.scala:362); order then depends on Neptune running queued loads FIFO (unverified). (b) A loader paused at least `leaseSeconds` between `holdGraph()` and `ports.graph.submit` (RunLoader.scala:675-682) can queue an older set after a newer one. Fix: qualify the wording; in Part B re-read the graph-writer item after each submit and cancel if the holder changed; verify FIFO in the bounded suite. Owner: storage-engineer. **Condition before Part B.**
3. **LOW (read-back safety).** Safe against another writer writing an identical item provided `loaderId` is unique per process (items built once per call; strict version sequence; clock fields; `leaseOwner = loaderId`). Breaks if two processes share a `loaderId` under a coarse or fixed clock (same hazard as the same-owner shortcut, RunLedger.scala:176, GraphWriter.scala:154). Fix: state the precondition in ConditionalPut.scala:5-13; the composition root adds a random nonce to `loaderId`. Owner: storage-engineer; composition root in Part B. **Condition before Part B.**
4. **INFO.** LoadModel.scala:208-213 `UNREGISTERED` doc says "a human repairs the registration", but a still-failing registry or S3 read also yields UNREGISTERED (RunLoader.scala:487-514). Fails closed; wording only.
5. **LOW.** docs/storage.md is still a DRAFT (PENDING-REPAIR-03, line 3) predating activation, the graph-writer item, the restated contract and the new memory bound. Owner: documentation-engineer, before the Phase 7 gate. **Routed.**
6. **INFO.** The assumption-5 window has no time limit; Phase 7 has no active run at all (without an embedder S3_VECTORS is DEFERRED, RunLoader.scala:394-396, :1104-1107); rag must fail closed when a graph element has no run-scoped evidence under the active `runId`. Tell rag-engineer; human runbook.
7. **INFO.** Tables.scala:157-158 lists fewer pointer attributes than ActiveRun.scala:44-56 writes; activation outcome only in the returned report (stored holds None, LoadModel.scala:248-251); `RunLocation.root` not checked against `S3Layout.sparkRun` (:277-278); CuratedEnrichment.scala:96-110 does not re-check body length after `head` (the content-hash check catches changes).

## README Phase 7 gate (re-judged; Part B not authorized)

| Gate item | Result |
|---|---|
| Long text not in vector metadata | PASS (RealSampleSpec:255-272) |
| Neptune IDs match Spark IDs | PASS |
| COAUTHORED_WITH traces to works | PASS |
| DynamoDB keys fit access patterns | PASS (Tables.scala:85-152, incl. GetItem(graph-writer, neptune) :147-148) |
| Loaders idempotent | PASS locally incl. cross-run ordering (RealSampleSpec:275-287, LoadGuardSpec:162-268); live RESUME and Neptune queue order unverified (finding 2) |
| AWS integration tests bounded and separately enabled | NOT MET (Part B not authorized; the 4 awsSdk records not written; bounded load test not run) |
| Reviewer approves schema and failure handling | PASS for Part A with conditions (findings 1-3); PARTIAL overall (Part B adapters not reviewable yet) |

## Blocks (verbatim; not retried)

- "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -A40 "Active-run activation" .../run-status.md"
- "What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff README.md"
- "What: piped command not allowed for code-reviewer: pointer ... Pipes are limited to read-only filters." (a `|` inside a regex)
