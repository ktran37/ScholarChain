# Repair 05 storage-engineer final report (D1 and review round 13 findings 1-2: run content binding)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/storage/target/p7-wo-05a-r5/` to `verification/p7-wo-05a-r5/` (34 files).
- `sbt-check.log`: storage 143/143 and every module suite pass; adversarial "Failed: Total 959, Failed 2" in P7ExportToLoaderSpec exactly: (1) "3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph" "expected failure but test passed" (the proof of the fix), (2) "3. after a PARTIAL pass, a changed DynamoDB table for the same run ID is not overwritten" "no entry DYNAMODB path-evidence JSON_LINES in Vector()" (the whole run is now REFUSED, so the per-entry expectation no longer applies). `SBT_CHECK_EXIT=1` as predicted; the gate is not recorded until test-engineer updates these two tests. No Scala file newer than `sbt-check.started`.
- Mutation logs: M3 5/13, M4 1/13, M5 3/13, M6 3/13, M7 2/13, M8 3/13, M9 1/13, M10 1/13 (M1 2/5 and M2 1/5 on the superseded per-table design), matching the report.

```text
STATUS: PARTIAL
OWNER: storage-engineer
WORK ORDER: Repair 05 widened from review round 13: refuse, before ANY write (Neptune, DynamoDB, vectors), a later pass of the same run ID whose CSV or JSON-lines content differs (D1; finding 1 DynamoDB added keys; finding 2 relationship table changed with its evidence); still accept a resume where only Parquet hashes or absolute paths differ and a resume where a table withheld in pass 1 loads in pass 2; correct the "DynamoDB is protected" doc; module tests with killed mutations; confirm the pinned adversarial test now passes; storageApi/test, storage/test, sbt -batch check. Owned paths only; no library, no build file; Part B not authorized.

DESIGN:
- Run-level content binding. `RunContent.lines`: one line per CSV or JSON_LINES entry, `<target>/<name>/<format>[/<start>-<end>]\t<contentHash>`, sorted; Parquet entries and every path left out. `RunContent.hash` = sha256 of the lines. RunLedger step `content` (status PINNED) holds the hash; its detail holds the lines so a refusal names the changed entries.
- `checkContent` (read-only): after validation, before the run lease; mismatch = REFUSED RUN_CONTENT_CHANGED, nothing written.
- `bindContent` (write): right after `acquire`, before any data write; IfAbsent, never changed; another hash there (race) releases the lease PARTIAL; next pass REFUSED.
- Not per-table Neptune pins (first version, superseded): protect Neptune only. Not refusing a takeover with a different manifest: Parquet hashes and paths change the manifest sha, refusing legitimate resumes. Binding the manifest entries (not what a pass loads) accepts a table withheld in pass 1. The run manifest is not bound (the Work-position resume, where only the run manifest changes, is accepted).
- Defence in depth (finding 1): a DynamoDB or vector step COMPLETED with another hash is now FAILED and not written (before: written and reported LOADED).
- Rule version storage-loader/4.
- Refusal example: "RUN_CONTENT_CHANGED at RunLedger <run>/content: an earlier pass of run <run> bound it to text content sha256:...; this load manifest differs in 2 CSV or JSON-lines entries (DYNAMODB/edge-support/JSON_LINES changed, NEPTUNE/COAUTHORED_WITH/CSV changed). CSV and JSON-lines output is deterministic per Spark run ID, so nothing of this pass is written: re-run Spark under a new run ID (Parquet hashes and absolute paths are not compared)".

FILES CREATED:
- modules/storage/src/test/scala/org/scholarchain/storage/load/SameRunChangeSpec.scala (13 tests)
- Evidence (gitignored) modules/storage/target/p7-wo-05a-r5/: baseline-0.sha256 (38 files, before), baseline-1.sha256 (superseded design), baseline-2.sha256 (39, final); test-1..4.log; fmt-check.log, fmt-check-2.log; mutation-M1..M10.log, revert-M1..M10.log, mut.sh, revert.sh; adversarial-storage.log; sbt-check.started (2026-11-12T15:47:46Z); sbt-check.log

FILES MODIFIED:
- modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala (checkContent, bindContent, contentChanged, RunContent, DynamoDB and vector COMPLETED-with-another-hash skips, class doc order)
- modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala (`pin`, `ContentStep`, `Pinned`; class doc corrects the round 13 finding 1 premise: `record` refuses a new hash only after items were written; a FAILED step accepts any hash)
- modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala (RefusalCode.RUN_CONTENT_CHANGED; LoaderRuleVersion "storage-loader/4")
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala (RunLedger write-rule text names the content step)
- Not touched: tests/adversarial/**, docs/**, build.sbt, project/**, .claude/**

COMMANDS RUN:
- read-only cat, sed, grep, find, ls, shasum, pgrep, wait loops: exit 0
- sbt -batch storageApi/test storage/test (test-1, per-table design): exit 0, 17/17 and 135/135
- scalafmtCheckAll (fmt-check): exit 1, two files not formatted; scalafmtAll plus check (fmt-check-2): exit 0
- M1, M2 on the superseded design: SBT_EXIT=1 both; reverts SHA_CHECK_EXIT=0
- redesign; test-2: exit 1 (LoadGuardSpec "a run leased by another loader ... nothing written" saw 1 write, the content step written before the lease; moved after the lease with a read-only check before it)
- test-3: exit 0 (142); test-4 (scalafmtAll, scalafmtCheckAll, tests): exit 0, 17/17 and 143/143, 0 warnings
- M3..M10 (testOnly SameRunChangeSpec): SBT_EXIT=1 each; reverts SHA_CHECK_EXIT=0 against baseline-2
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.*": exit 1, Failed 2 of 47
- sbt -batch check (background): SBT_CHECK_EXIT=1

TEST RESULTS (sbt-check.log; 5 [error], 0 [warn]):
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 143, Failed 0, Errors 0, Passed 143
    [info] Passed: Total 17, Failed 0, Errors 0, Passed 17
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [error] Failed: Total 959, Failed 2, Errors 0, Passed 957
    [error] Failed tests:
    [error]   org.scholarchain.adversarial.storage.P7ExportToLoaderSpec
    [error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
    [error] Total time: 925 s (0:15:25.0), completed Nov 12, 2026, 10:03:16 AM
    SBT_CHECK_EXIT=1
The 2 adversarial failures, both expected: (1) ":508 expected failure but test passed" (proof; test-engineer removes `.fail`); (2) "java.lang.RuntimeException: no entry DYNAMODB path-evidence JSON_LINES in Vector()" (whole run REFUSED with no entry reports).

MODULE TESTS (SameRunChangeSpec) -> KILLING MUTATION: content step written once right after the lease, holds hash, lines and PINNED, no PARQUET entry or path (M5, M6, M8); changed Researcher node table after PARTIAL -> REFUSED, nothing written, refused again (M3); finding 2: COAUTHORED_WITH edge dropped with its edge-support record -> REFUSED, reason names both entries (M3); finding 1: coreness table with an added key -> REFUSED, new key never written, items equal pass 1's (2 tests, M3); race between check and lease -> PARTIAL with 2 run-step writes, no graph request; next pass REFUSED (M3, M4); resume with only Parquet hashes and paths different -> COMPLETED, nothing resubmitted, binding unchanged (M5, M6); AFFILIATED_WITH withheld in pass 1 (enrichment not curated), loaded in pass 2 -> COMPLETED (M7); withheld for missing Work-position check (only run manifest differs) -> COMPLETED (M7, M8); DynamoDB step COMPLETED with another hash -> FAILED, written 0 (M9); vector step COMPLETED with another hash -> FAILED, written 0 (M10); RunContent unit test (M5, M6); RunLedger.pin unit test. Mutations: M3 checkContent never refuses 5/13; M4 bindContent accepts another hash 1/13; M5 Parquet kept 3/13; M6 paths added 3/13; M7 withheld entries left out 2/13; M8 run manifest sha bound 3/13; M9 DynamoDB skip disabled 1/13; M10 vector skip disabled 1/13.

VALIDATION RESULTS: scalafmtCheckAll passes; 0 compiler warnings; storage-api imports only java.* and core; no literal names; every revert matches its baseline; only owned paths modified.

ASSUMPTIONS: (1) CSV and JSON-lines output deterministic per Spark run ID; only Parquet bytes and the export folder may differ on a legitimate resume; entry contentHash covers relative part names and sha256 only; (2) JSON_LINES entries not selected for loading (target S3) are bound too; (3) no storage-loader/3 ledger exists outside tests; a run step without a content step is bound by its next pass (crash window between acquire and pin, before any data write); (4) a race lost at bindContent returns PARTIAL (run step already written); (5) defence in depth covers vectors too.

RISKS:
- Guard block (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh What: storage-engineer may not write /private/tmp/claude-501/-Users-ktran--claude-spares-spare-zp4tmC/46022004-9fa2-41b0-a696-d35a14152817/scratchpad/mut.sh (outside its owned territory) Why: One artifact class has exactly one owning agent; storage-engineer owns only: ^modules/(storage|storage-api)/ Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." (same for revert.sh); scripts placed under modules/storage/target/p7-wo-05a-r5/.
- Stop hook blocked repeatedly during the background gate (expected; gate failed as predicted, marker not recorded, not touched).
- Edit and Write only; scalafmtAll reformatted four files; baseline-2 taken after.
- After a Spark code fix, a re-run under the same run ID is refused permanently and needs a new Spark run ID (or a human ledger reset per the runbook): intended.
- Content step detail about 30 lines (about 3 KB).

MANUAL ACTION REQUIRED: copy evidence (done); the four human-gate-library-awsSdk-*.md records before Part B.

BLOCKED-ON OWNER:
- test-engineer: in P7ExportToLoaderSpec.scala remove `.fail` from "3. after a PARTIAL pass, a changed table for the same run ID never reaches the graph"; rewrite "3. after a PARTIAL pass, a changed DynamoDB table for the same run ID is not overwritten" to expect REFUSED with refusal starting "RUN_CONTENT_CHANGED" and items unchanged; round 13 findings 1-3 variants.
- documentation-engineer: docs/storage.md needs storage-loader/4, the RunLedger `content` step (PINNED, created once after the lease and before any data write), RUN_CONTENT_CHANGED, and the DynamoDB and vector COMPLETED-with-another-hash rule (FAILED, not written); its RunLedger row (around line 484) is incomplete.

BLOCKED-ON EVIDENCE: a passing sbt check on the combined tree (needs the test-engineer edits); bounded load test not run (Part B not authorized).

NEXT GATE: test-engineer step 2 then the full combined-tree sbt check (P7-WO-08 gate run); code-reviewer re-review of repair 05; Phase 7 human gate.
```
