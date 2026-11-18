# Work order P13B-A3d: adversarial follow-up to P13B-A3c and review round 5a (test-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Owner: `test-engineer`. Territory: `tests/**` only. Host rules, limits and TEST-ONLY rules of `work-orders/P13B-A3b-test-engineer.md` apply unchanged.

Read: `docs/agent-runs/phase-13b/agent-reports/p13b-a3c-entity-resolution-engineer-report.md` (BLOCKED-ON OWNER section and the changes) and `docs/agent-runs/phase-13b/reviews/round-05a-p13b-a3b-code-reviewer.md` (findings 1-6).

## Required

1. `ErpV7Kit.scala:37`: the held-out report tool is now `er-held-out-report/2` (`HeldOutReport.Version`); prefer reading the module constant over a literal. Fixes 5 tests in `ErpRound11BindingSpec`.
2. `ErpRound15EvaluationSpec.scala` `recomputedSplit` (round 5a finding 1): `freeze.repositoryRoot` no longer exists; pass `freeze.codeLocationRelativeToRoot` to `frozenFromDryRun` as its fifth parameter. Fixes the tests near :1487 and :1497. Add an assertion that no `repositoryRoot` field and no temporary-root path appears in a TEST-ONLY frozen manifest.
3. Round 5a finding 2: restore the discriminating batch-mismatch case now that the module marks it INVALID (A3c change 6): inputs that record batch X, each parsable variant Y≠X supplied, expect INVALID with the module's new mismatch reason; keep a control with X itself.
4. Check every other assertion against A3c's changes (ambiguous-join fields and the fourth `evaluate-held-out` line; `--run-dir ""` now exit 2 before any walk; `--approval-record` problems exit 1; retired-stub size cap). Update only where the module behaviour legitimately changed, and say so.

## Optional (round 5a, advisory)

Findings 4 (overstated control comment), 5 (positive control for the `batchManifest` absence check), 6 (assert "nothing written" at `ErpRound15EvaluationSpec.scala:1438`).

## Sandbox

If a sandboxed sbt run hangs again, do not disable the sandbox on your own: stop, kill only your own sbt, and report `BLOCKED-ON EVIDENCE` with the thread-dump facts. (The human will be asked about the earlier sandbox-disabled runs at the Part A gate.)

## Commands and report

`sbt -batch adversarial/Test/scalafmt`, `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"` (output into `tests/adversarial/target/p13b-a3d/`), `sbt -batch adversarial/Test/scalafmtCheck`. One plain command per call, foreground, one sbt at a time; no full `sbt check`. End with the report contract and an old → new list of changed assertions.
