# Review round 7 (code-reviewer; CONDENSED by the orchestrator from the agent's hand-back; the agent has no write tools)

Tree reviewed: orchestrator `sbt check` round 11 (`verification/round11-orchestrator-sbt-check.txt`, exit 0, fingerprint `fcef651207b788a8bb9a5e838abc6b74fdc7d9b16edd2841c14dea08b7152052`). The reviewer could not run sbt, shasum or recompute the fingerprint; five of its shell commands were blocked by the read-only allowlist and were not retried.

CODE/TECHNICAL VERDICT: APPROVE WITH CONDITIONS
FULL PHASE 5 GATE VERDICT: REQUEST CHANGES

## Engineer-fixable findings
1. MEDIUM, documentation-engineer: `docs/entity-resolution.md` ~675-678 says the production label validator still accepts the synthetic TEST-ONLY reviewer (false: Labels.scala refuses it; the doc contradicts itself at ~703-705).
2. MEDIUM, entity-resolution-engineer + test-engineer (scope also a human decision, H3): cross-script guard covers only the Latin/Greek/Cyrillic class (`NameScript.LATIN`; Pipelines.scala `sameScriptClass`/`crossScript`/`guarded`). CJK/Arabic vs Latin pairs never meet RI-D2 but also not the guard, so a low-score pair can be probabilistically REJECTED by spelling difference, against human decision 6. `ErpResolvePipelineSpec` cross-script test passes only because its fixture pair scores high. Docs and `knownLimits` do not state the scope.
3. LOW, entity-resolution-engineer: `RepairRound2ReviewSpec` "evaluate: refused (exit 1)" cannot fail for the stated reason (split manifest missing, exits earlier).
4. LOW: weak assertions: `EvaluationSpec` ~247 (always true), ~386 (any `batch-*` file), `ErpPolicyAndIntakeSpec` ~217 (`code == 0 || code == 1`), `Round9ReviewSpec` no unmutated control.
5. LOW, documentation-engineer: truncated/duplicated/garbled text in `docs/entity-resolution.md` (~19-22, 164-169, 318-319, 557-558, 380), round-9 cited as latest, "being written" at ~642.
6. orchestrator: run-status stale (this file's header and next action).

## Human decisions
H1 work-version wording (README:107 meta-comment); H2 confirm README:103 is the verbatim text; H3 cross-script guard scope; H4 reviewer refusal list has no override (names containing Bard, Bot, Agent, Tool, Script, Mock, Opus, Qwen, Gemini are refused); H5 expansion record, labels, split, leakage review, metrics, gate record absent; H6 RI-D3; H7 factory-engineer + ratification for the `adversarial` project in CLAUDE.md/docs/agents.md.

## Covered / not covered
Covers the files named in the reviewer's report (Labels, Split, IdRules, Pipelines, Resolver, EvaluateCli, ReviewCli 1-330, build.sbt 1-228, NameParser 1-120; the previously unread review-package specs, CandidateRecallToolSpec, the erpipeline and er adversarial specs, queue hashes and empty templates by byte arithmetic). Does NOT cover Clusterer, Evaluation, CandidateRecallTool, Phase4Intake, Intake, Features, Normalizer, ResolveCli, Adjudication, BlockingLogic, Phase4JsonlExport, nor IndependenceSpec, Phase4IntakeSpec, ErDecisionAdversarialSpec, PipelineSpec, RepairRound1/2Spec, ResolverRepairSpec, ClustererSpec, rest of LabelsAndSplitSpec; nothing about real data, quality, calibration, scale, reviewer authenticity or human decisions.

No invented label, reviewer identity or metric found; queue templates empty (58 + 568*43 and 58 + 200*43 bytes).
