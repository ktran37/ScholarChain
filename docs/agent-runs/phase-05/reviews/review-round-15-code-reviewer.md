# Review round 15 — code-reviewer, technical verdict (saved by orchestrator 2026-11-07)

VERDICT: REQUEST CHANGES. Covers only the files read in full (coverage gap remains). Full Phase 5 gate: human decision.
Tree: fingerprint 2ddbd24103974b157fbc8f944973811c7483671bd16f68e4db64443740fe0fc2 (round 29 sbt check, exit 0 captured).

## Findings
F1 MEDIUM — modules/entity-resolution/.../run/Intake.scala:255-256, 364-388. dedupe runs before refuseConflictingEndpoints and keeps the smallest pairId, not the first line. A duplicate pair whose endpoint content conflicts is dropped as DUPLICATE_PAIR before the conflict check, so the decision uses a later line's content. This violates the documented rule (lines 322-330, 68-70). Failure: line 1 pair "b" (content c2), line 5 pair "a" (content c1) on the same endpoints; "a" is kept, "b" is dropped; the decision uses c1. Owner: entity-resolution-engineer.
F2 LOW-MEDIUM — review/CandidateRecallTool.scala:88-93 (parseRef), :141-152, :339. `pos.toInt` throws NumberFormatException on a suffix of 10 or more digits; no catch on the path, so the CLI exits with an uncaught exception instead of a per-line refusal. Reachability depends on QueueIO refA/refB validation (not read). Owner: entity-resolution-engineer.
F3 LOW — IntakeDedupeSpec.scala: single case, identical content only; no test for F1. Owner: entity-resolution-engineer.
F4 LOW — tests/adversarial/.../erpipeline/ErpRound15GuardScriptsSpec.scala:224-245 (conditional guard assertion `if (ds.nonEmpty)` at :234). Owner: test-engineer.
F5 LOW — IndependenceSpec.scala:161-162 matches only the literal "LabelFile.validate"; other label readers are not caught. Owner: entity-resolution-engineer.
F6 LOW — EndToEndSpec.scala:381-389: assertion holds trivially when runFailuresByReason is empty; no fixture produces a run-level failure. Owner: entity-resolution-engineer.
F7 LOW — EndToEndSpec.scala:148-160: name "input line order does not change decisions or links" is broader than the conflict-free assertion. Owner: entity-resolution-engineer.
F8 OBSERVATION — Resolver.scala:427-431: inputDigest and run id supplied by the caller and not verified in Resolver. Check ResolveCli computes them from bytes (not read). Owner: entity-resolution-engineer.
F9 OBSERVATION — Eval.scala is in the matching-side set in IndependenceSpec but holds thresholdSensitivity, which takes gold labels as a Map. No file read, no review import; the rule depends on callers. Consider moving it or documenting the exception. Owner: entity-resolution-engineer (human decision if moved).

## Coverage gap (NOT closed by round 15)
Not read: module main resolve/Pipelines, features (FeatureDefs, Features, Similarity), cluster/Clusterer, adjudicate/Adjudication, policy/Policy, model/Views and SafeJson, norm/NameParser and Normalizer, blocking/CjkNameKeys, ids/IdRules, run/Outputs, Phase4Intake, ResolveCli, review/Batch, Bindings, CliArgs, EvaluateCli, Evaluation, Labels, QueueIO, ReviewCli, ReviewPairs, Split. Module tests: about 33 files (see reviewer report). Adversarial: er/* (4 files), erpipeline ErpKit, CrossScript, LlmBoundary, PolicyAndIntake, ResolvePipeline, ReviewTools, RoundBinding, Round11CrossScriptBand; ErpRound15EvaluationSpec (entire file). build.sbt and the round-29 sbt output were not read by this reviewer.

## Leakage: no defect in files read. Matching-side reads (Resolver, Intake, Eval) import no review code and read no label file. The other matching-side files are not verified (text checks only).
## Boundary: no violation in files read; build.sbt not read by this reviewer (IndependenceSpec asserts dependsOn core only).
## Weakened tests: IntakeDedupeSpec (single case); IndependenceSpec:161-162 (F5); EndToEndSpec:381-389 (F6), :105-113 (conditional), :148-160 (F7); ErpRound15GuardScriptsSpec:234-237 (F4); ErpRound15GuardPathsSpec:71 (conditional, minor). Pinned open human decisions, not defects: RI-D1/RI-D4 guarded pairs (GuardPathsSpec:315-357); bridge cluster (:228-260).

## Orchestrator routing (2026-11-07): F1, F2, F3, F5, F6, F7, F8 and F9 to entity-resolution-engineer; F4 to test-engineer. Re-review required that reads the uncovered files before any APPROVE.
