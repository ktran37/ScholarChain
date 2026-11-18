# Work order P13B-A3b: adversarial specs onto the /7 path (test-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Owner: `test-engineer`. Territory: `tests/**` only.

## Why

The human chose D-C (b) in `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` and confirmed it in chat after being told the cost: `ReviewCli evaluate` and `candidate-recall` now refuse every call (exit 1, nothing written); `/7` is evaluated only by `evaluate-held-out` on a verified FROZEN manifest. entity-resolution-engineer did this in P13B-A3a; read its report `docs/agent-runs/phase-13b/agent-reports/p13b-a3a-entity-resolution-engineer-report.md`, in particular "FOR TEST-ENGINEER (P13B-A3b)" (fixtures in `V7TestFixtures`, library entries, removed members, tool versions `/7`, `splitHistory` renamed `calibrationWithheld`, 300 s munit timeout) and its migration table, which shows how the module specs were moved.

## Task

1. Migrate `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala`, `ErpRound15EvaluationSpec.scala` and `ErpReviewToolsSpec.scala` (and any other `tests/**` spec that calls `evaluate`, `candidate-recall`, `EvaluateCli` or the removed members) so that every rule they prove is still proved: through `evaluate-held-out` on TEST-ONLY frozen `/7` fixtures in temporary roots, or at library level (`EvaluationTool.prepare` / `evaluate` over a `VerifiedSplit`, `CandidateRecallTool.report`) where the command capability is gone. Add assertions that the retired commands exit 1 and write nothing. Do not delete a rule's coverage; where a rule no longer applies, say why. Report a table: spec, test, old path → new path.
2. Round 3 findings 1-2 (`docs/agent-runs/phase-13b/reviews/round-03-p13b-a1-test-01-code-reviewer.md`): a positive control for every whole-text absence check (the same search finds HELD_OUT ids), and a module-independent check for any self-derived row-count pin (for example prediction pairIds ⊆ the manifest's HELD_OUT pairIds).
3. Do not edit `modules/**`; a real module defect is `BLOCKED-ON OWNER: entity-resolution-engineer` with the failure. Never touch `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` or run anything against the real record or real labels; compute no metric on real held-out pairs.

## Commands

One plain Bash command per call (no `;`, `&&`, `||`, pipes, no `cd … &&`; you start in the repo root). sbt in the foreground only, one sbt at a time (a code-reviewer may be reading in parallel; it never runs sbt). `sbt -batch adversarial/Test/scalafmt`, `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"` (redirect large output into `tests/adversarial/target/p13b-a3b/`), `sbt -batch adversarial/Test/scalafmtCheck`. Do not run the full `sbt check`. Avoid the words "secret", "credentials", ".key" in commands. A Spark `sparkDriver` BindException in a non-ER spec is a host issue: ignore it.

## Report

You cannot write report files; end with the report contract (STATUS … NEXT GATE), with the migration table, the round-3 items, exact commands and real test counts.
