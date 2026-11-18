# Work order P13B-A1-TEST-01: adversarial spec follow-up to the /6 "HELD_OUT only" change (test-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Owner: `test-engineer`. Territory: `tests/**` only.

## Why

P13B-A1-REPAIR-01 (entity-resolution-engineer; report `docs/agent-runs/phase-13b/agent-reports/p13b-a1-repair-01-entity-resolution-engineer-report.md`, finding 2) changed `ReviewCli evaluate` and `candidate-recall` on pre-/7 split manifests (`/5`, `/6`): the report now holds HELD_OUT results only, the CALIBRATION section and the threshold-sensitivity table are replaced by a `withheld` marker, `predictions.jsonl` has no CALIBRATION line, `--sensitivity-partition` is refused for any value, tool versions are `er-evaluation/6` and `er-candidate-recall/6`, and a `splitHistory` note is added. Reason: the `/6` CALIBRATION partition contains 92 of the 114 `/7` HELD_OUT pairs, so its metrics and threshold grid would be threshold-selection input on held-out data (professor condition 3). code-reviewer round 2 (`docs/agent-runs/phase-13b/reviews/round-02-p13b-a1-code-reviewer.md`) verified this change as correct.

The full `sbt check` of record after the repair (`docs/agent-runs/phase-13b/verification/p13b-a1-repair-01-sbt-check.txt`) failed in `adversarial`: 11 tests in `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala` with `java.util.NoSuchElementException: key not found: CALIBRATION` (they read the old CALIBRATION section, for example the loop at line 264). The other 3 failures in that run (`P11GraphSpec`, `SparkIdentityAdversarialSpec`, `P7LoaderContentionSpec`) were `sparkDriver` BindException in `beforeAll`, a host network issue, not in scope.

## Task

1. Update `ErpRound11BindingSpec` to the new contract without weakening what each test proves: every binding rule it checks (CALIBRATED policy bound to other labels or another split, missing or partial hashes, empty or non-string hashes, per-task invalidation, unknown status, missing policies block, determinism) must still be asserted on the HELD_OUT sections, `status`, `invalidReasons` and exit codes. Where a test asserted something about the CALIBRATION section, replace it with an assertion that the CALIBRATION section is absent or withheld. Do not delete a test.
2. Check the other adversarial specs that mention CALIBRATION (`ErpPolicyAndIntakeSpec.scala`, `ErpReviewToolsSpec.scala`, and any other under `tests/**` that reads an `evaluate` or `candidate-recall` report or pins `er-evaluation/5` / `er-candidate-recall/5`) and update them the same way only if they depend on the removed output. Report each one you checked and whether it changed.
3. Do not edit anything under `modules/**`. If a test shows a real defect in the module, report it as `BLOCKED-ON OWNER: entity-resolution-engineer` with the failure, do not work around it.

## Commands

One plain Bash command per call (no `;`, `&&`, `||`, pipes, no `cd … &&`; you start in the repo root). sbt in the foreground only, one sbt at a time. Format with `sbt -batch adversarial/Test/scalafmt`. Run `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"` and `sbt -batch adversarial/Test/scalafmtCheck` (or `scalafmtCheckAll`). Do not run the full `sbt check`; the orchestrator will. A Spark BindException in a non-ER spec is a host issue: do not try to fix it. Avoid the words "secret", "credentials", ".key" in commands.

## Report

You cannot write report files; end with the report contract (STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS with real counts, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE), listing each changed assertion old → new.
