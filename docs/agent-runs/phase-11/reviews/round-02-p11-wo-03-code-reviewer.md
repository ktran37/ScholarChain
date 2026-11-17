# P11-WO-03 review, round 2 (code-reviewer)

Saved by the orchestrator from the agent's final report. Verdict: **APPROVE**, with conditions. No CRITICAL or MAJOR finding; 1 new MINOR (P11-R2-01) and 5 NITs. Approval depends on the orchestrator's final full `sbt check` passing. Scope: build.sbt, project/src/test/**, modules/**, prompts/**, scripts/**, tests/**; docs/** and README.md excluded (separate docs round). The reviewer could not run sbt and relied on `verification/**` logs. No file edited.

## New findings (P11-R2), most severe first

**P11-R2-01 MINOR (storage-engineer): a load Neptune accepts late is never recorded or polled.**
- Where: `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala:116-141`, `RunLoader.scala:939` and `:964-973`.
- Failure input: a submit times out on the client while the request is still in flight; Neptune registers the load a moment later. `SubmitReconcile.reconcile` lists loads immediately, the load is not there yet, the listing has fewer than 100 entries, so `NotAccepted`; `accept` sleeps, takes a new `before` listing (now holding the late load) and submits again; the late load sits in `prior` and is never compared with the folder.
- Impact: the folder is submitted twice with mode NEW; the first accepted load ID is missing from the RunLedger and the load report and never polled (the P11-R1-07 symptom in a narrower window; rule 3, provenance).
- Second part (already reported by the owner, untested): a `SUBMIT_UNKNOWN` step whose set hash differs falls to `RunLoader.scala:1110` (`submit NEW`); the stored UNKNOWN attempt is never reconciled.
- Suggested fix: before resubmitting, check the fresh `before` listing against the folder's source, or re-list before deciding `NotAccepted`.
- Not tested: the fake `RecordingGraphBulkLoader.submit` only models a load accepted before the error is returned.
- Verified by code reading of `accept`, `unknown` and `reconcile`.

**P11-R2-02 NIT (rag-engineer):** `modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala:235-246`: the comment says no model text can reach the audit or repair hint "even if a decoder forgets the rule", but the `Code` regex accepts any identifier-shaped segment (a decoder skipping `ViolationCodes.path` would let `claims[0].skLiveKEY123: UNKNOWN_KEY` pass). Both decoders apply `path` today (`AnswerSynthesis.scala:84-96`, `QueryPlanner.scala:89-108`); only the comment needs correcting.

**P11-R2-03 NIT (rag-engineer):** the audit adds `rag-port-failure/1` only for semantic failures, STORE_ERROR and QUERY_REFUSED, key-value failures and bundle-write failures (`CollaborationWorkflow.scala:821-825`). Two text forms are named by no rule version: the `GraphCallFailure` form `<template>: <CODE>: <detail>` (`GraphTemplates.scala:366-368`, introduced in repair 01 while the workflow stayed `/10`) and the fixed DOCUMENT_UNAVAILABLE texts in `SemanticDocuments.StorageFaultTexts` (`SemanticRetriever.scala:39-61`). Provenance only.

**P11-R2-04 NIT (test-engineer):** `tests/adversarial/.../p11/P11SemanticDetailSpec.scala:118-175`: only the rag transient path is asserted; the services transient and permanent counts and the rag permanent count are printed, not asserted; the title still says "DEFECT" though the test is now a guard. Mitigation: `P11Repair15Spec` covers all five error kinds through rag.

**P11-R2-05 NIT (rag-engineer):** `GraphTemplates.scala:263-271`: if `f.cancel(true)` runs after `FutureTask.run` passed its state check but before `started.set(true)`, the slot is released while the body still runs; the slot count can briefly undercount; the thread bound still holds (fixed pool; extra calls queue and time out).

**P11-R2-06 NIT (spark-engineer, decision for the human):** `modules/spark/.../jobs/SemanticSummariesJob.scala:37-78`: `researcher-profile/1` now renders a flagged-merge clause and stays at version 1; text for non-flagged researchers is byte-identical. Whether `/2` is needed is the owner's open item.

No further verified findings on: the three model error codes and statuses, readiness states, startup refusal, idempotent replay of a model failure, the pass-through labelling and per-line version check, Spark shuffles and countByKey, the ER flag invariant, HOCON exact-token handling, the EMR read-back check, schema drift (frozen v3 schemas and v6 prompt unchanged; prompt v7 and schema v4 new; v1 data readable).

## Round 1 closure table

| ID | State | Evidence (file:line) | Guard tests |
|---|---|---|---|
| R1-01 MAJOR | CLOSED | `LanguageModel.scala:327-356`, `:215-229`; `CollaborationWorkflow.scala:282-289`, `:570-574`; services `QueryService.classify` fixed MODEL_* message | P11Repair01Spec, P11Repair01TypedSpec, P11RedactionSpec 20e, P11ModelHttpSpec 3a-1 |
| R1-02 | CLOSED (comment NIT R2-02) | `AnswerSynthesis.scala:84-96`; `QueryPlanner.scala:64-79`; `LanguageModel.scala:308-321`, `:375-384` | P11Repair01Spec R1-02, 20f |
| R1-03 | CLOSED | `RagSettings.scala:292-297` | 21l, P11Repair01Spec |
| R1-04 | CLOSED | `Chunking.scala:154-155` `(?U)`; chunking-v2 | ChunkingSpec, 12c |
| R1-05 | CLOSED | `ConfigResolver.scala:61-63`, `:328-330`, `:493`; `HoconDocumentParser.scala:254-295` | LongBoundSpec, 21p (three paths) |
| R1-06 | CLOSED | `RunConfig.scala:137-173`, `:207` | RunConfigSpec, 21n |
| R1-07 | CLOSED, residual R2-01 | `NeptuneSubmit.scala`; `RunLoader.scala:784-1111` | NeptuneSubmitOutcomeSpec, 15c, 15c' |
| R1-08 | CLOSED | `Resilience.scala:361-440`; `QueryService.scala` modelFailed and classify; `HttpTypes.scala:55-62` | P11Repair03Spec, 3a-1 to 3a-4 |
| R1-09 | CLOSED ("Stay ready") | `Operations.scala:40-61`, `:84-92`; `Routes.scala:158-172` | P11Repair03Spec, OperationsSpec, 17d |
| R1-10 | CLOSED | `ServiceSettings.scala:142-206` | P11Repair03Spec, 21j |
| R1-11 | CLOSED (race NIT R2-05) | `GraphTemplates.scala:198-302`; shared runner bounded at 128 | P11Repair01TypedSpec, 3b-1 to 3b-3 |
| R1-12 | CLOSED ("Flag it", "Carry it through", "Abstain") | `Resolver.scala:418-432`, `:668-736`; core LinkUncertainty, researcher-resolution-v2, researcher-uncertainty-v2; Spark jobs 1 and 3; `ResearcherResolver.scala` | ClusterRejectedPairFlagSpec, CanonicalLinkUncertaintySpec, FlaggedMergeContractSpec, RepairP11R12Spec, P11Repair13 specs, 3c |
| R1-13 | CLOSED | `P11IngestSpec.scala:209-228` | — |
| R1-14 | CLOSED | `P11ConfigSpec.scala:210-276` | — |
| R1-15 | CLOSED | 21j at `P11ConfigSpec.scala:418-449`; 15c, 17d, 19e, 17c, 20b per the test-engineer report (not re-read) | — |
| R1-16 | CLOSED, Phase 12 residual | `run-bounded-pipeline.sh:105-121`, `:192-209`, `:266-273`, `:463-493`, `:526`, `:534` (no reaper, provisioning unbounded, never run on EMR) | test-run-bounded-pipeline.sh 22 checks |
| R1-17 | CLOSED | `GraphTemplates.scala:44-50` | — |

## Ownership check

Every changed or new file is inside its writer's territory (build-engineer: build.sbt, VersionLedgerSpec; domain-engineer: modules/core/**; entity-resolution-engineer: modules/entity-resolution/**; hadoop-engineer: modules/hadoop/**; spark-engineer: modules/spark/** (README edited with `python3 -I`, in territory); storage-engineer: modules/storage-api/**, modules/storage/**; rag-engineer: modules/rag/**, prompts/**; service-engineer: modules/services/**; infra-engineer: scripts/**; test-engineer: tests/** only). No production file edited by test-engineer, the reviewer or documentation-engineer. `validate-agent-files.sh --all`: VALIDATION PASSED.

## Gate judgments

- G1 no CRITICAL or MAJOR finding remains: **MET**.
- G2 every production behaviour has a relevant test: **MET with conditions** (test-engineer's residual list judged item by item: LLM_ADJUDICATED flag acceptable (outcome-only path tested); U2 guarded UNRESOLVED pair a human item, not a Phase 11 change; crash between Neptune accept and ledger a gap accepted by the owner; SUBMIT_UNKNOWN with a different set hash a gap (R2-01); Neptune listing order needs live AWS (Phase 12); decimal config tokens, Spark profile wording and disclosure 3, GRAPH_INTERRUPTED, optional model breaker and FixtureLoader labels covered by module tests (acceptable); EMR bounds offline only (Phase 12)). New gap: late acceptance (R2-01).
- G3 all tests pass under their profiles: **NOT YET SHOWN** (P11-REPAIR-08 full run: every module 0 failed, adversarial 1263 with 1 failure, fixed by P11-REPAIR-15; afterwards only rag changed; p11-repair-16/gate.log rag 311/0, services 140/0, adversarial subset 294/0 (lines 918-919 read by the reviewer); final full run pending the orchestrator).
- G4 no reviewer wrote production code: **MET**.
- G5 repair records identify owners and rerun evidence: **MET**.

VERDICT: APPROVE. Conditions: R2-01 (MINOR, storage-engineer), R2-02 to R2-06 (NITs), and a green final full `sbt check`.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P11-WO-03 round 2: reread the complete non-docs Phase 11 diff after the repair loop; close or keep open P11-R1-01 to -17; adversarial 12-point review; ownership; gate judgments G1-G5; APPROVE or REQUEST_CHANGES.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git status --short (0); git diff --stat -- . ':!docs' ':!README.md' (0); git diff on rag, services, storage, storage-api, core config, hadoop RunConfig, ER Resolver, Spark jobs, scripts/run-bounded-pipeline.sh, build.sbt, VersionLedgerSpec, InMemoryVectorIndex (each 0); git diff --stat on three core files (0); ls on phase-11 records, verification, p11 tests, prompts, contract resources (0); git show HEAD:...Resilience.scala piped to grep (0); validate-agent-files.sh --all (0, VALIDATION PASSED); two commands BLOCKED (see RISKS)
TEST RESULTS: not run (sbt outside the allowlist); relied on logs as above.
VALIDATION RESULTS: validate-agent-files PASSED; ownership matches docs/agents.md; frozen prompt and schema files unmodified (mtimes); every finding checked against the cited lines.
ASSUMPTIONS: 1. Listed human decisions are given. 2. Local time UTC-6 for the file-time comparison. 3. R1-15 sub-items 15c, 17d, 19e, 17c, 20b accepted from the test-engineer report; 03a, 21p, 21j read. 4. Neptune may register a load after a client-side timeout (basis of R2-01; not verified against AWS behaviour).
RISKS: hook block, verbatim (twice): "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh  What: compound, substituting, redirecting, or escaping command for code-reviewer  Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things.  Instead: Issue one plain read-only command ..." Not retried; replaced by an allowed form. Without repository grep, "no other port or model text sink" rests on reading the changed files plus rag-engineer's 16-site check and the HTTP and log tests.
MANUAL ACTION REQUIRED: the human decides researcher-profile /2 (R2-06) and whether Phase 5 U2 stays open; service-engineer ASSUMPTIONS 1 and 3 remain open gate items.
BLOCKED-ON OWNER: storage-engineer P11-R2-01; rag-engineer P11-R2-02, -03, -05; test-engineer P11-R2-04; spark-engineer P11-R2-06 after the human decides.
BLOCKED-ON EVIDENCE: the final full sbt check (P11-WO-05).
NEXT GATE: orchestrator full sbt check; docs review round; human Phase 11 gate.
```
