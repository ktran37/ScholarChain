# P7-WO-07 follow-up: documentation-engineer report (review round 14 findings 1 and 2)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back.

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: Add round 14 findings 1 and 2 to docs/storage.md citing [r14]; update the review-status line (APPROVED; C1 closed by the orchestrator, 39 OK, 0 not OK); re-run the link check. Prose only, Edit only, no sbt.
FILES CREATED: none
FILES MODIFIED: docs/storage.md (1134 -> 1161 lines): status header (re-review done, round 14 APPROVE; test-engineer step 2 tied to C2); written-by and basis lines add [r14]; review status quotes "VERDICT: APPROVE (storage side)", C1 closed (39 OK, 0 not OK), C2 in progress; section 1 [r14] row and link definition; 9.1 refusal remedy "new run ID (attempt + 1)", new bullets "How to get a new run ID" (SparkSupport.scala 204-211; LocalRun `--attempt N`, default 1, LocalRun.scala 87-90), "Same run ID, other input location" (provenance.inputPath; safe RUN_CONTENT_CHANGED refusal), "Ledgers written before storage-loader/4" (human reset or inspection before resuming; none outside tests); section 12 content-step row "attempt + 1" and a new pre-/4 ledger row; section 13.1 runbook row, new LOW pre-/4 row, "Repair 05 re-review" Done; 13.2 note updated.
COMMANDS RUN: Read of [r14] and docs/storage.md; read-only grep and sed on docs/storage.md, SparkSupport.scala, RunOutputs.scala, LocalRun.scala: exit 0; link check script: exit 0; `shasum -a 256 -c modules/storage/target/p7-wo-05a-r5/baseline-2.sha256` (output to scratchpad): exit 0, 39 OK, 0 not OK; `git -C .. diff --stat -- docs/storage.md`: exit 0, no output (untracked).
TEST RESULTS: not run (prose only; sbt forbidden).
VALIDATION RESULTS: 33 reference definitions resolve (incl. [r14], used 21 times); evidence-table paths exist; undefined bracket tokens are code text; fences balanced. SparkSupport.scala 204-211 = `def runId(inputDigest, configDigest, attempt)` calling `StableIds.runId("spark-analytics", SparkVersions.CodeVersion, inputDigest, configDigest, attempt)`; LocalRun.scala 87-90 = `--attempt` with `.getOrElse(Right(1))`. C1 replay matches [r14].
ASSUMPTIONS: (1) other line numbers given as "[r14] cites", not re-verified; (2) "attempt + 1" is the reviewer's remedy; the `--attempt` detail covers LocalRun only (EMR entry point not checked); (3) docs/agent-runs links cited only.
RISKS: no hook or permission block; the C1 replay covers only the 39 baseline-2 files at the time it ran.
MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none (finding 1 also names storage-engineer; recorded as open).
BLOCKED-ON EVIDENCE: C2 (test-engineer step 2) and the P7-WO-08 combined-tree sbt check (stated as pending).
NEXT GATE: evidence review; the human Phase 7 gate after C2 and P7-WO-08.
```
