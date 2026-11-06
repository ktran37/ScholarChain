# code-reviewer: technical gate verdict (separate from procedural acceptance)

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only; no sbt; no hash recomputation; several greps blocked by its allowlist and not worked around. Tree = `verification/final8-orchestrator-sbt-check.txt` (hadoop 219, core 605, adversarial 205, build 83) plus `verification/final9-dataset-validator.txt` (29 passed, 0 failed, 0 skipped).

## Verdicts (as returned)
- **Technical gate: APPROVE.** No unmet Phase 4 technical requirement; no acceptance condition. Only non-blocking advice remains.
- **Procedural acceptance: OPEN** (human-owned: P1 re-sign or accept the delta of the signed `human-gate.md`; P2 accept or reject the new process deviations; P3 empty `ratification.md` / `commit.txt`, hash after the commit; P4 stage by path and commit; P5 optional wording nits in the library record).

## Evidence the reviewer read this pass
T1 (`LocalJobRunnerSpec`, 3 tests, fails rather than skips without the runner), T3, T4 (`Counters.scala`, `BlockingLogic.scala` counting and overflow), T5, T7 (adversarial directory: eight spec classes plus helper `Kit.scala`, 205 tests), T8 (final8), T9 (final9 summary line), T13 (script mtimes older than the final8 log). PLAUSIBLE (not re-read): T2 test bodies, T6, T11 README, T14 summary sections.

## Classification check
P1 to P5 correctly procedural; D1 (spaceless-name key policy; mentions are now counted, not dropped), D2, D3, D4 (cluster behaviour, "local only; no EMR") correctly deferred and must stay disclosed; advice items non-blocking.

## Corrections the reviewer asked for (all wording; DONE by the orchestrator)
- The adversarial suite is EIGHT spec classes plus the helper `Kit.scala` (not nine); the prompt Gate lists SIX categories (XML, Unicode, missing-field, duplicate-ID, common-name, giant-team); `CrossModuleSpec` and `DefectsSpec` are extra coverage.
- T10 is circular when written by the orchestrator: only a reviewer report can supply it (this file).
- The STRICT-mode expected failure lives outside the default `sbt check`: `Kit.expectedFail` registers the documented spaceless-CJK defect test; it passes as an expected failure in gate mode and runs as an ordinary (failing) test with `-Dadversarial.strict=true` (`STRICT=1 bash tests/adversarial/run-adversarial.sh`). Documented in `Kit.scala` and the handoff (H2).

## Reviewer's unverified items, and the orchestrator's follow-up evidence
- "No dataset, build or other-tree file newer than final8": CHECKED by the orchestrator after the review: 0 files under `datasets/`, `modules/`, `tests/`, `project/`, `build.sbt`, `scripts/` are newer than the final8 log.
- Hash values and "staged: 0" are the orchestrator's evidence (`verification/final-evidence-2.txt`), not independently recomputed by the reviewer.
