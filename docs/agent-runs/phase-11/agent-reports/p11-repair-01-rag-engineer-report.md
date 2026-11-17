# P11-REPAIR-01 rag-engineer report (findings P11-R1-01, -02, -03, -04, -11, -17)

Saved by the orchestrator from the agent's final report (2026-11-16). Evidence: `../verification/p11-repair-01/` (`before.log`, `gate.log`, `diff.patch`, the two new specs, `SHA256SUMS`).

Orchestrator verification of `gate.log` (ANSI stripped): rag/test `Passed: Total 279, Failed 0`; services/test `Passed: Total 118, Failed 0`; scalafmt checks `[success]`; adversarial testOnly (P11 specs, runtime.*, embedding.*) `Failed: Total 243, Failed 2, Passed 241`, the two `==> X` lines being P11-21p (domain-engineer) and P11-21n (hadoop-engineer), expected. `git status` shows rag changes under `modules/rag/**` only.

```text
STATUS: DONE
OWNER: rag-engineer
WORK ORDER: P11-REPAIR-01, round 1. Fix P11-R1-01, -02, -03, -04, -11, -17 in modules/rag/** with rag module tests that fail before and pass after; run the one-invocation repair gate.

FILES CREATED: modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair01Spec.scala (5 behaviour tests written against the pre-fix API); modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair01TypedSpec.scala (7 tests of the new typed API); logs in target/p11-repair-01/.
FILES MODIFIED (modules/rag/** only; prompts/** untouched): llm/LanguageModel.scala; runtime/AnswerSynthesis.scala; runtime/QueryPlanner.scala; runtime/CollaborationWorkflow.scala; runtime/RagSettings.scala; runtime/GraphTemplates.scala; embedding/Chunking.scala; embedding/EmbeddingModels.scala (comment only); test embedding/ChunkingSpec.scala (V1 -> V2, "chunking-v2"); test llm/LanguageModelSpec.scala (the "model error" assertion now checks for the code).

PER FINDING:
1. P11-R1-01 MAJOR. Before: ModelError.detail went into AttemptRecord.violations and the reason `model error: <detail>`, then the abstention, summary, audit.plannerFailure, audit.abstentionReason and modelCalls (pre-fix run showed `synthesis: model error: 401 invalid api key sk-P11RONEzK7 account 123456789012`). After: detail never leaves StructuredCall; the reason is fixed text `model failure <CODE>: <text>`; the failing attempt's only violation is the code; a thrown exception and Left(null) both become MODEL_UNAVAILABLE.
2. P11-R1-02 MINOR. Before: model JSON key names, unknown operation and metric names, and the response's model ID reached the audit and the repair hint; the port's model ID was echoed in the reason. After: ViolationCodes.path replaces every non-schema path segment with `?` (field sets SynthesisOutput.FieldNames and PlanDraft.FieldNames, derived from the case classes); the planner reports `operations[i]: UNKNOWN_OPERATION` and `rankingMetric: UNKNOWN_METRIC`; ViolationCodes.safe replaces any violation not shaped `<schema path>: <RULE>` or `<RULE>` with UNRECOGNIZED_VIOLATION; a response naming another model records MODEL_ID_MISMATCH; ModelCallRecord.modelId is the configured ID or `not-configured`.
3. P11-R1-03 MINOR. Before: `retrieval.fusionPolicyVersion '<value>' is not the implemented fusion-v1`. After: `retrieval.fusionPolicyVersion must be the implemented fusion-v1`.
4. P11-R1-04 MINOR. `[\s\p{Cntrl}]` -> `(?U)[\s\p{Cntrl}]` (Unicode White_Space plus Cc, includes U+00A0); format characters such as U+200B kept, as the updated contract comment says. Chunk text, textHash and chunkId change for such input, so the policy is renamed ChunkingPolicy.V2 ("chunking-v2", same bounds), ChunkingPolicy.Current = V2 is the default, chunking-v1 retired. No stored data affected: no runtime or pipeline code calls Chunker; the Phase 7 sample has no abstracts.
5. P11-R1-11 MINOR. New GraphCallRunner(maxInFlight): a fixed pool of at most maxInFlight daemon threads (idle end after 30 s) with a semaphore slot per call, released only when the body really ends (or on cancel before start). All slots held -> immediate GRAPH_SATURATED. InterruptedException -> cancel, restore the interrupt flag, GRAPH_INTERRUPTED. Typed GraphCallFailure: GRAPH_TIMEOUT, GRAPH_SATURATED, GRAPH_FAILED, GRAPH_INTERRUPTED. BoundedGraph.run error text `<template>: <CODE>: <detail>`; audit outcome stays TIMEOUT_OR_FAILURE. BoundedGraph.Shared bounded at MaxInFlight = 128; optional `runner` constructor parameter, so services GraphExplorer compiles unchanged.
6. P11-R1-17 NIT. Comment now says the /1 texts were replaced in Phase 9 repair 01, before Phase 9 was first committed as 820ee3d (checked with git log and git show).

SIGNAL FOR SERVICE-ENGINEER: RagOutcome.modelFailure: Option[org.scholarchain.rag.llm.ModelFailure] (new last field, default None). Some(code) exactly when the planner or synthesis model call ended without usable output; None for an answer and for every evidence, identity, coverage, budget or verification abstention; when set, abstained is true. enum ModelFailure(val retryable: Boolean): MODEL_MISSING, MODEL_NOT_CONFIGURED, MODEL_ID_MISMATCH, MODEL_UNAVAILABLE, MODEL_REFUSED, MODEL_TRANSIENT (retryable = true, the only one), MODEL_INVALID_OUTPUT. Reason text `planner: ` / `synthesis: ` + ModelFailure.reason(code, attempts). Also StructuredCallFailure.code, PlannerResult.modelFailure (new QueryPlanner.run; QueryPlanner.plan unchanged), ModelFailure.RuleVersion = "rag-model-failure/1", a ScholarPickler ReadWriter.

TESTS ADDED: P11Repair01Spec: R1-01 provider text across 7 cases (synthesis Unavailable, Refused, Transient x3, throw; planner Unavailable, Refused, Transient x3) checked in the answer, reason, plannerFailure, abstentionReason, modelCalls and stored audit; code present in reason, summary and attempt record. R1-02 across 7 cases (unknown, nested and root keys; bad enum; unknown operation and metric; response model ID; port model ID) in the audit and repair hints; code shape of a malformed attempt. R1-03 refusal names key and expected value without the value. R1-04 29 separator characters, trimming, format characters kept, chunk text. P11Repair01TypedSpec: 10 StructuredCall failure modes -> one code each; RagOutcome.modelFailure Some/None cases; audit names rag-model-failure/1 exactly when an attempt was not VALID; ViolationCodes units; FieldNames; planner codes; BoundedGraph with a blocking, interrupt-ignoring GraphQuery (bound 2): two calls GRAPH_TIMEOUT, then 20 calls GRAPH_SATURATED in under 1 s without starting the port, threads <= 2, slots return after release; interrupted caller gets GRAPH_INTERRUPTED with flag kept and call cancelled; shared runner bound; chunking-v2 default.

COMMANDS RUN:
1. `sbt "rag/testOnly org.scholarchain.rag.runtime.P11Repair01Spec"` before the fix: exit 1, `[error] Failed: Total 5, Failed 4, Errors 0, Passed 1` (R1-01, R1-02 leak, R1-03, R1-04 failed; the shape-only test passed).
2. `sbt "rag/scalafmtAll" "rag/testOnly ...6 specs..."`: exit 0, Passed: Total 39.
3. First gate attempt: exit 1, services ContractExamplesSpec failed after a rag-workflow/10 -> /11 bump (changes services golden examples, service-engineer's files); bump reverted.
4. `sbt "rag/scalafmtAll"`: exit 0.
5. The gate as given, to target/p11-repair-01/gate.log: exit 1 from the two expected other-owner failures only.
6. git status, git diff --stat, `pgrep -l java` (NO_JAVA): exit 0.

TEST RESULTS: rag/test Passed: Total 279, Failed 0; services/test Passed: Total 118, Failed 0; scalafmt [success]; adversarial Failed: Total 243, Failed 2, Passed 241 (P11RedactionSpec 0 failed of 6; P11RagSpec 0 failed of 14; P11ConfigSpec 2 failed of 16: 21p and 21n; 21l passes). No adversarial test needed editing.

VALIDATION RESULTS: scalafmt passes; changes under modules/rag/** only; audit schema prompts/schemas/rag-query-audit-v1.schema.json unchanged.

ASSUMPTIONS: 1. Workflow version stays rag-workflow/10 (stages, answers and non-model abstentions byte-identical); changed failure text is versioned by rag-model-failure/1, named in the audit's ruleVersions whenever a model call had a non-VALID attempt. 2. MaxInFlight = 128 (twice services' 64 workers). 3. Retiring chunking-v1 is safe (no Chunker caller).

RISKS: no hook block. docs/embeddings.md (documentation-engineer) still describes chunking-v1 and the open Chunker follow-up (section 10, around lines 797-799 and 1246-1248). Saturation is recorded as TIMEOUT_OR_FAILURE, so services' classify reports DOWNSTREAM_TIMEOUT, not a distinct busy state. Unverified observation outside the work order: SemanticContextBuilder (line ~184) passes storage DocumentFault.detail into semantic rejection details; not checked whether it reaches the audit.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: service-engineer (P11-R1-08): classify RagOutcome.modelFailure = Some(_) as a model failure, not SUCCEEDED; use retryable for a retry hint. documentation-engineer: update docs/embeddings.md to chunking-v2 and close the Chunker follow-up.
BLOCKED-ON EVIDENCE: full sbt check cannot pass until P11-21p and P11-21n are fixed.
NEXT GATE: code-reviewer re-review, then the full sbt check after the other owners' repairs.
```
