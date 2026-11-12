# Repair 04 storage-engineer final report (activation, high-water mark, graph-writer lease)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/storage/target/p7-wo-05a-r4/` to `verification/p7-wo-05a-r4/` (17 files).
- `sbt-check.log`: 0 lines starting `[error]`, 0 starting `[warn]`; `[success] Total time: 867 s ... 8:13:05 AM`; one "Recorded passing gate" line; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started` (13:58:31Z).
- Mutation logs: A 19/130 failed; B 8/130; C 8/130; B-n4 (the broken M8, disclosed) has no failure line, consistent with the report; M8 rewritten and killed in round C.
- No build file or project/ change (`git status`).
- rag-engineer notice for Phase 9: graph reads do not filter on the active runId (latest loaded run); DynamoDB loader tables and vectors filter on the pointer's runId; LoadReport has `activation` and status UNREGISTERED.

```text
STATUS: DONE
OWNER: storage-engineer
WORK ORDER: Repair 04 (P7-WO-05 Part A, review round 11): loader activation on COMPLETED (human "Loader on completion (Recommended)"), N1-N6, the finding-6 omission, the LOW notes. modules/storage-api/** and modules/storage/** only; no library, no build file; Part B not authorized.

FILES CREATED:
- modules/storage/src/main/scala/org/scholarchain/storage/load/ConditionalPut.scala (retried conditional put; after a retried attempt is refused, reads the item back)
- modules/storage/src/main/scala/org/scholarchain/storage/load/GraphWriter.scala (high-water mark and graph-writer lease)
- modules/storage/src/main/scala/org/scholarchain/storage/load/ActiveRun.scala (active-pointer writer)
- modules/storage/src/test/scala/org/scholarchain/storage/load/ActivationSpec.scala (8 tests)
- Evidence (gitignored) modules/storage/target/p7-wo-05a-r4/: baseline-0.sha256 (34 files, before any edit), baseline-1.sha256 (38, after), baseline-final.sha256; compile-1.log, test-1.log, test-2.log, fmt-check.log; mutation-A.log, mutation-B.log, mutation-B-n4.log, mutation-C.log; check-revert.sh, check-revert-A/B/C.log; sbt-check.started (2026-11-12T13:58:31Z), sbt-check.log

FILES MODIFIED:
- storage-api main: schema/Tables.scala (graph-writer item constants, ArtifactRegistry access pattern and write rule, restated runtime read contract, pointer writer)
- storage-api test: StorageApiSpec.scala (16 -> 17)
- storage main: LoadModel.scala (rule version storage-loader/3; RUN_NOT_NEWER_THAN_GRAPH replaces RUN_NOT_NEWER_THAN_ACTIVE; RunStatus.UNREGISTERED; ActivationStatus, ActivationReport, LoadReport.activation default None; poll-versus-lease settings check; memory-bound doc), RunLedger.scala, RunLoader.scala, RunOrder.scala, ManifestReader.scala, CuratedEnrichment.scala, NeptuneLoad.scala
- storage test: TestKit.scala (seedGraphWriter, loadRecords, activeItem, graphWriterItem, FlakyTables, CountingEmbedder), LoadGuardSpec.scala, RealSampleSpec.scala, NeptuneStatusSpec.scala, DynamoLoadSpec.scala, VectorLoadSpec.scala, PortContractSpec.scala, RefusalSpec.scala, SerializationSpec.scala
- Not touched: build.sbt, project/**, docs/**, modules/core/**, modules/spark/**, .claude/**

COMMANDS RUN:
- shasum baseline-0 (34 storage sources): exit 0
- sbt -batch storageApi/compile storage/compile: exit 0, no warnings
- sbt -batch scalafmtAll + storageApi/test storage/test (test-1.log): exit 1, two tests failed for an expected reason (the graph-writer item lives in ArtifactRegistry: DynamoLoadSpec counted 2 more writes; failTable(registry) also blocked the graph writer); both tests adjusted to target what they meant
- same again (test-2.log): exit 0, storageApi 17/17, storage 130/130, 0 warnings
- sbt -batch scalafmtCheckAll (both modules) + scalafmtSbtCheck: exit 0
- mutation round A: SBT_EXIT=1, 7/7 killed; check-revert A SHA_CHECK_EXIT=0 (38/38)
- mutation round B: SBT_EXIT=1, 6 of 7 killed; M8 was broken (run ID "eager" failed the semantic-context key check before any embedding; testOnly N4, mutation-B-n4.log, passed); reverted; check-revert B SHA_CHECK_EXIT=0 (38/38); M8 rewritten for round C
- mutation round C: first try did not compile (M4 mutation text lost its type, fixed); second try SBT_EXIT=1, 6/6 killed incl. corrected M8; check-revert C SHA_CHECK_EXIT=0 (38/38)
- sbt -batch check in the background: SBT_CHECK_EXIT=0
- read-only grep, sed, find, shasum, stat, cmp; own leftover `tail -F` watchers stopped with kill

TEST RESULTS (sbt-check.log):
    [info] Passed: Total 17, Failed 0, Errors 0, Passed 17
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 130, Failed 0, Errors 0, Passed 130
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 867 s (0:14:27.0), completed Nov 12, 2026, 8:13:05 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
storageApi 16 -> 17; storage 111 -> 130; 0 [error], 0 [warn]; no .scala newer than sbt-check.started; baseline-final equals baseline-1.

ITEM -> FIX -> TEST (killing mutation):
- Human "Loader on completion" (ActiveRun.scala; RunLoader completion branch): runs only after register() stored the report and the spark-run-load record and the run step was released COMPLETED; IfAbsent for the first pointer (version 1), IfVersion after; fields runId, sourceVersion, contentHash, reportRef, activatedAt, ruleVersion; lost race re-reads, re-checks with RunOrder.mayLoad, retries (at most 5 rounds); never moves to an older run, a same-snapshot run, or past a malformed pointer (fail closed); outcome in LoadReport.activation (ACTIVATED, ALREADY_ACTIVE, NOT_ACTIVATED + detail; the stored report, written before activation, holds None); a registered ALREADY_LOADED run is activated if the pointer lags, nothing written if it already names it. Tests (ActivationSpec): first COMPLETED run creates with IfAbsent (M12); activation only after report, registry record and COMPLETED step (M15); moves from older with IfVersion, never to older (M13); lost race re-reads and re-checks (M13, M14); PARTIAL never activated, ALREADY_LOADED activates a lagging registered run (M16).
- N1 (GraphWriter; RunLoader.orderGuard, neptunePhase): guard uses a loader-maintained high-water mark in ArtifactRegistry (graph-writer, neptune): newest run that started writing the graph; the active pointer no longer gates loading. Pre-check before plan() refuses with nothing written (RUN_NOT_NEWER_THAN_GRAPH); same snapshot or malformed item refused. GraphWriter.acquire re-checks, then moves the mark and takes the lease in ONE IfAbsent/IfVersion put, before staging or any graph write. Graph read contract restated (Tables.scala ActiveType doc, NeptuneLoad.request): graph serves the latest LOADED run, graph reads do not filter on the pointer's runId; DynamoDB loader tables and vectors filter by the active runId. Tests (LoadGuardSpec): older refused, same snapshot refused, reviewer's scenario 2 (active A 11-01, N 11-10 started, M 11-05 refused), race lost to a newer mark (next pass REFUSED) (M1); "the mark moves", "the high-water mark names the run, under its lease, before any graph write" checked at each submit (M2); malformed item refuses every run.
- N2: one graph-wide writer lease (owner, run, expiry; IfVersion) from just before staging to the end of the Neptune phase, then released (mark stays); busy, refused or lost: nothing more written, run lease released PARTIAL with the reason. Tests: "while another loader holds the graph-writer lease, nothing reaches the graph" (M3); "a graph-writer lease lost in the Neptune phase stops every later write" (M4, M5).
- N3: neptuneSet takes a hold function renewing both leases before every submit and status poll; LoadSettings.check refuses statusPollMillis + 5 x retry.maxTotalDelayMillis + 30 s >= leaseSeconds. LoadGuardSpec:62-81 now asserts exactly one request (the nodes load) (M5); new "both leases are renewed before every status poll; a lost lease stops polling" (polls == 1) (M6); new "a status-poll wait that is not well below the lease is refused" (M7).
- N4: VectorPlan holds validated lines only; VectorLoad.build (embedding) runs in the write phase after hold(), never when the vector step is COMPLETED. Tests: "nothing is embedded before the lease is held", "a vector step already COMPLETED is not embedded again" (corrected M8).
- N5: RunLedger takes (retry, sleeper); get, record, acquire, renew, release, and every GraphWriter and ActiveRun call go through ConditionalPut; a retried attempt refused by its own condition reads the item back, and if it is this call's item the put counts as done (lost response); a first-attempt refusal is never re-read. Tests (ActivationSpec): "every RunLedger and ArtifactRegistry call is retried on transient errors" (M9); "a release applied but answered with a transient error counts as done" (M10); "a refusal on the first attempt is a real conflict and is never re-read".
- N6: a COMPLETED ledger with a failed registration check returns RunStatus.UNREGISTERED with the refusal text, writes nothing, never activated. Test: RealSampleSpec "finding 7 and round 11 N6: ... is UNREGISTERED" (M11, M19).
- Finding 6 omission: CuratedEnrichment heads each export file and refuses FILE_TOO_LARGE above maxFileBytes before reading. Memory bound recorded in the LoadSettings doc: per file at most maxFileBytes, but the whole run's selected files, parsed rows, the whole enrichment export and every embedding (dimension x 4 bytes per summary) are held at once; unbounded beyond the per-file cap; streaming needed before full scale. Test: RealSampleSpec "an enrichment export file above maxFileBytes is refused before it is read" (parts 2,717 and 4,748 bytes; cap 3,000; 1 get, nothing copied) (M17).
- LOW notes: provenance.sourceVersion vs location.snapshot cross-check added (ManifestReader; RUN_MISMATCH), test RefusalSpec "round 11 LOW: ..." (M18); recorded in RunOrder doc: same-snapshot re-runs refused permanently (a human-authorized override naming the expected run ID is a possible later addition), code version ignored (newer data built by older code wins); residual 2C (after a human graph repair the ledger says LOADED: human ledger reset per the runbook) in RunLedger and NeptuneLoad docs; N7 unchanged.

README REPORT FIELDS (changed only):
- Keys: new ArtifactRegistry item (graph-writer, neptune): highWaterRunId, highWaterSourceVersion, leaseOwner, leaseRunId, leaseExpiresAt (epoch s), version; IfAbsent then IfVersion; loader only. active/spark-run now WRITTEN by the loader on COMPLETED (IfAbsent, then IfVersion) with runId, sourceVersion, contentHash, reportRef, activatedAt, ruleVersion; never to an older run. ArtifactRegistry access patterns gain GetItem(graph-writer, neptune).
- Runtime read contract: graph = latest loaded run, no runId filter on graph reads; DynamoDB loader tables and vectors filtered by the active runId.
- Retry also covers every RunLedger call, the graph-writer item and the pointer, with read-back after a retried conditional put.
- Idempotency: reload of a COMPLETED run writes nothing when the pointer names it, activates it when the pointer lags; a COMPLETED run with a missing report or registry record is UNREGISTERED; embeddings only for a vector step not COMPLETED.
- Load report: field activation; status UNREGISTERED; rule version storage-loader/3.
- Settings: statusPollMillis must leave a 30 s margin plus retry waits below leaseSeconds; maxFileBytes also applies to enrichment export files.
- Refusals: RUN_NOT_NEWER_THAN_GRAPH replaces RUN_NOT_NEWER_THAN_ACTIVE; RUN_MISMATCH at loadManifest.provenance.sourceVersion.

VALIDATION RESULTS: scalafmtCheckAll passes (both modules); storage-api imports only java.* and core; no new library, no build change; no literal table, bucket or endpoint names in main sources; every revert matches baseline-1 (38/38); sources equal baseline-1 after the gate; only owned paths modified.

ASSUMPTIONS:
1. The graph-writer item lives in ArtifactRegistry next to the pointer, not in RunLedger.
2. The graph-writer lease covers staging through the Neptune phase; DynamoDB and vectors (run-scoped) run after its release.
3. A run older than the mark is refused even for its run-scoped entries (superseded).
4. A refused or busy graph writer returns PARTIAL (run lease already written); the next pass of a superseded run returns REFUSED.
5. Activation checks only the pointer's order, not whether the run is still the high-water run, so a completed A can become active while a newer B is mid-load (the accepted A(1) window).
6. Five lost races per activation, then NOT_ACTIVATED; the next load retries.
7. "Renewal gap" = one poll wait + 5 retried calls + 30 s.

RISKS:
- Guard blocks: none. Stop hook blocked stops during the background gate ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes."); marker untouched; the build recorded the gate.
- No python or sed source edits this run; all changes and reverts with Edit or Write.
- Lease renewal per phase and per Neptune call; one long phase is bounded only by leaseSeconds (measure in Part B).
- Accepted consequences of the human decision: no human review before serving; graph cannot return to an older run; the graph can show the new run while tables and vectors still answer for the active run.
- A crash holding the graph lease blocks every graph writer until expiry (default 900 s).
- Memory bound remains a condition before Part B and full scale.
- ActivationSpec "never to an older run" seeds a pointer newer than the mark (a state the loader never produces itself).

MANUAL ACTION REQUIRED: copy evidence (done by the orchestrator); the four human-gate-library-awsSdk-*.md records before Part B.

BLOCKED-ON OWNER: rag-engineer (informational, read contract above); documentation-engineer (docs/storage.md still describes the pointer as not written by the loader and has the old memory-bound row); infra-engineer nothing new.

BLOCKED-ON EVIDENCE: bounded load test not run (no approved AWS environment, no cost approval); AWS integration suite is Part B (not authorized).

NEXT GATE: code-reviewer round 12 of repair 04; re-judge the README Phase 7 gate table; Phase 7 human gate.
```
