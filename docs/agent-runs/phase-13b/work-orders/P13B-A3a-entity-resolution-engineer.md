# Work order P13B-A3a: pre-freeze fixes chosen at the split gate (entity-resolution-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Authority: the human's record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (sha256 `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5` when this order was written): D-A approve, D-B (a), **D-C (b)**, **D-D yes**, D-E decide later. On 2026-11-17 the human confirmed D-C (b) in chat after being told its cost ("Keep (b) (Recommended)": about 140 test call sites in 16 spec files move onto `/7` fixtures).

All limits and host rules of `work-orders/P13B-A1-entity-resolution-engineer.md` still apply: $0, no network; **no freeze and no held-out metric on real data in this order** (the orchestrator freezes after review); territory `modules/entity-resolution/**`; inputs read-only; one plain Bash command per call (no `;`, `&&`, `||`, pipes, no `cd … &&`); sbt in the foreground, one at a time; do not run the full `sbt check`. **The dry-run JSON and `.md` must stay byte-identical** (`2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`, `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`); if a fix would change them, stop and report.

Read first: `reviews/round-02-p13b-a1-code-reviewer.md` (findings 1, 2, 3, 5) and `reviews/round-03-p13b-a1-test-01-code-reviewer.md` (finding 3).

## Fixes

1. **D-C (b): pre-`/7` manifests refused outright.** `evaluate` and `candidate-recall` refuse any split manifest that is not a verified FROZEN `/7` (exit 1, nothing written, a message naming `evaluate-held-out` and stating that `/5`-`/6` are history whose results stay in the committed Phase 5 reports). Decide and state whether `evaluate` / `candidate-recall` remain as commands at all for `/7` (they refuse every `/7` manifest today); if both now refuse everything, say so and keep them only as refusing stubs, or fold their remaining duties into `evaluate-held-out`; your call, stated. `check-split` / `freeze-split` (`/6`) may stay for verifying history; say what you keep.
2. **Migrate the module specs** that exercised behaviour through the old `/6` `evaluate` / `candidate-recall` path (orchestrator count, `grep`: EvaluationSpec, Round11ReviewSpec, Round12ReviewSpec, HeldOutRefusalSpec, Round15ReviewSpec, Wo22ReviewSpec, Wo17ReviewSpec, Round12FilesSpec, CandidateRecallToolSpec, SplitV7CliSpec, Round7ReviewSpec, RepairRound2ReviewSpec, TestSupport). Every rule they prove (policy binding to labels and split, missing or partial hashes, per-task invalidation, unknown status, refusal and diagnostic exits, determinism, guarded in-band cross-script handling, denominators, candidate-recall lookups) must still be proved, now on the `/7` path (`evaluate-held-out` over TEST-ONLY frozen `/7` fixtures in temporary roots), or at library level where the command is gone. Add a test that each old command refuses a `/6` manifest. Do not delete a rule's coverage; if a rule no longer applies, say why. Report a table: spec, test, old path → new path.
   - If `evaluate-held-out` lacks a capability the old tests relied on (for example the `--allow-invalid-held-out` diagnostic, the batch-manifest binding, the threshold-sensitivity grid on CALIBRATION of a frozen `/7`), report it; do not add calibration or threshold features (none are in scope).
3. **Round 2 finding 2: anchor the approval root.** The production root must be the real repository root: require `.git`, `CLAUDE.md` and `docs/agents.md` at the root (or derive it from the code source location; your call), record the resolved real root path in `freeze` and in the held-out report `inputs`, and narrow the injectable-root entry point to tests. Test a fake root holding only `build.sbt` plus a record.
4. **Round 2 finding 3: fixed approval line.** The record must contain a line exactly `APPROVED dry-run manifestSha256: <64 lowercase hex>` (trailing whitespace allowed), equal to the dry run's `manifestSha256`; a substring elsewhere is not enough. The human's record has this line at its line 5. Tests: hash only in prose, wrong hash on the line, line present.
5. **Round 2 finding 5: test gaps.** Whole-text absence checks for CALIBRATION pairIds wherever they still apply; restate and test the guarded in-band cross-script rule wherever a sensitivity-like table remains (or say none remains); fix the README sentence about `outsideBatchPairIds`.
6. **Round 3 finding 3: refusal wording.** Messages must not advise a flag value that is itself refused.

## Commands you run

`sbt -batch entityResolution/scalafmt`, `sbt -batch entityResolution/Test/scalafmt`, `sbt -batch entityResolution/test` (redirect large output into `modules/entity-resolution/target/p13b-a3a/`), `sbt -batch entityResolution/scalafmtCheckAll`, the dry-run command into a new scratch directory under `modules/entity-resolution/target/`, and `check-split-v7` on it. Do not run `freeze-split-v7` or `evaluate-held-out` on the real record or real labels.

Also report: the exact `freeze-split-v7` command and the exact sequence (resolver run in QUEUE mode on the committed queue, then `evaluate-held-out`) that the orchestrator will run after review to freeze and evaluate, with every flag, output path under `docs/agent-runs/phase-13b/verification/`, and what each prints.

## Note for the next order

`tests/adversarial` specs (`ErpRound15EvaluationSpec`, `ErpRound11BindingSpec`, `ErpReviewToolsSpec`) will fail after fix 1; test-engineer migrates them in P13B-A3b after your report. List in your report what they need to know (new commands, flags, fixtures).

## Report

End with the report contract (STATUS … NEXT GATE), a FIXED / NOT FIXED line per fix, the migration table, exact commands, real test counts, and the dry-run sha256 values.
