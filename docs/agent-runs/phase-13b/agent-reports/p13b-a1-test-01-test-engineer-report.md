# P13B-A1-TEST-01 test-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: test-engineer
WORK ORDER: P13B-A1-TEST-01. Update `ErpRound11BindingSpec` (and any other `tests/**` spec that depends on the removed CALIBRATION output or the `/5` tool versions) to the `er-evaluation/6` and `er-candidate-recall/6` HELD_OUT-only contract for pre-/7 splits, without weakening or deleting any test. No `modules/**` edits.

The 11 failing tests now pass and no test was deleted. The spec went from 83 tests to 84 (one added) and now passes 84 of 84. The whole `erpipeline` package passes 623 of 623. No module defect was found.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala (144 lines added, 15 removed)

CHANGED ASSERTIONS (old → new):
1. New shared helpers for the HELD_OUT-only contract:
   - `assertEvalCalibrationWithheld` checks that:
     - `tool` is `er-evaluation/6`;
     - `results` holds only `HELD_OUT` (the `status`/`invalidReasons` marker keys are ignored) and has no `CALIBRATION` key;
     - `splitHistory` and `calibrationThresholdSensitivity` are each exactly `{withheld: true, splitVersion: <the fixture split's version>, note containing "HISTORY"}`, plus the markers;
     - the predictions header `tool` is `er-evaluation/6`;
     - every prediction line has `partition` = `HELD_OUT`;
     - no CALIBRATION pairId from the fixture split manifest appears, as a JSON string, anywhere in the report or the predictions file. The helper also asserts that the fixture has CALIBRATION pairs at all, so this check always tests something.
   - `assertRecallCalibrationWithheld` checks the same for candidate-recall reports: `tool` is `er-candidate-recall/6`, `results` holds only `HELD_OUT`, `splitHistory` is the withheld marker, and no CALIBRATION pairId appears.
2. `refuseThenDiagnose` (used by all 11 failing tests):
   - Old: loop over `Seq("CALIBRATION", "HELD_OUT")` × tasks, asserting each section is INVALID with reasons.
   - New: `assertEvalCalibrationWithheld` on the INVALID report and predictions, then the same INVALID-plus-reasons loop over HELD_OUT × tasks. Added: `calibrationThresholdSensitivity` (the withheld marker) is itself marked `status` INVALID with non-empty `invalidReasons`.
   - Unchanged: the refusal leg (exit 1, `REFUSED`, the flag hint, nothing written, no output directory created), the diagnostic exit 3, the two `.INVALID` names only, top-level `status`/`invalidReasons`, `!passesGate`, and "no metrics node without status".
3. Predictions line count in `refuseThenDiagnose`:
   - Old: `lines.size == 1 + counts.pairsWithDecision` (46).
   - New: `counts.pairsWithDecision == 46` is still pinned (it counts both partitions). `heldOutWithDecision` is the sum of `results.HELD_OUT.<task>.pairsWithDecision` and is pinned at `HeldOutRowsPin = 20` (observed under `er-evaluation/6`). The test also asserts `heldOutWithDecision < withDecision` and `lines.size == 1 + heldOutWithDecision`. The header and the per-line INVALID checks are unchanged.
4. `evalTo` (valid path, used by the UNCALIBRATED, matching-binding, bare-digest, leftover-binding and no-batch tests): added `assertEvalCalibrationWithheld` on `evaluation-report.json` and `predictions.jsonl`. These tests previously asserted nothing about partitions; nothing was removed.
5. candidate-recall `--run-dir` test: added `assertRecallCalibrationWithheld` on the INVALID diagnostic report and on the VALID report. The existing per-partition INVALID walk and `sameExceptReportPath` are unchanged.
6. New test "P13B-A1 finding 2: --sensitivity-partition is refused (exit 1, nothing written) for every value…". It covers 40 combinations: valid and invalid binding × values {CALIBRATION, HELD_OUT, calibration, ALL, ""} × with and without `--allow-invalid-held-out`. Each must exit 1, print that value's own refusal text (CALIBRATION → "threshold-sensitivity table is withheld", HELD_OUT → "HELD_OUT labels are never used", the rest → "unknown partition '<v>'"), and create no output directory.

Every binding rule the work order lists is still asserted, on the HELD_OUT sections, `status`, `invalidReasons` and exit codes:
- other labels, another split, or both;
- binding missing, no hashes, one hash only;
- empty or non-string hashes;
- per-task invalidation;
- unknown or case-variant status;
- no policies block;
- determinism.

OTHER SPECS CHECKED:
- `ErpPolicyAndIntakeSpec.scala`: checked, unchanged. Its CALIBRATION mentions are in policy-manifest validation, not in an evaluate or candidate-recall report.
- `ErpReviewToolsSpec.scala`: checked, unchanged. Its candidate-recall call is a refusal test (exit 1, nothing written). Its CALIBRATION uses are the library-level `SplitDesign`, `CalibrationLabels.requirePartition` and `CalibrationLabels.from`, which the module change did not touch.
- `ErpRound15EvaluationSpec.scala`: checked, unchanged. It reads only `results.HELD_OUT`, `status`, `invalidReasons`, `heldOutValid` and the prediction-line markers, and pins no tool version; `er-evaluation/4` and `er-candidate-recall/3` appear only in its scaladoc. It passed in the failing run and passes now (82 of 82).
- A search of `tests/**` (target excluded) for `evalCli`, `candidate-recall`, `EvaluationTool`, `CandidateRecallTool` and `evaluation-report` found only these three specs plus `ErpRound11BindingSpec`.

COMMANDS RUN:
- `grep` and `sed -n` reads of the work order, the failing sbt log, the module sources and the specs: exit 0. One `grep … --include=*.scala` returned zsh "no matches found" and was rerun without the flag.
- `sbt -batch adversarial/Test/scalafmt`: exit 0, run twice.
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.ErpRound11BindingSpec"`: exit 1, then exit 0.
  - The exit-1 run was deliberate. The pin started at -1 so the run would report the real HELD_OUT row count (obtained 20). In that run one message assertion in the new test was also too broad (lower-case 'calibration' gets the "unknown partition" message); I tightened it to per-value messages.
- `sed -i ''` to set `HeldOutRowsPin` to 20 (test file only): exit 0.
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"`: exit 0.
- `sbt -batch adversarial/Test/scalafmtCheck`: exit 0.
- `git diff --stat -- tests` and `git diff -U0` on the spec: exit 0.
- The full `sbt check` was not run, per the work order.

TEST RESULTS:
- Before (from `docs/agent-runs/phase-13b/verification/p13b-a1-repair-01-sbt-check.txt`): `ErpRound11BindingSpec finished: 11 failed, 0 ignored, 83 total`, each with `key not found: CALIBRATION`.
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.ErpRound11BindingSpec"` (final): `finished: 0 failed, 0 ignored, 84 total`; `[info] Passed: Total 84, Failed 0, Errors 0, Passed 84`; `[success]`.
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"`: `[info] Passed: Total 623, Failed 0, Errors 0, Passed 623`; `[success] Total time: 6 s`. Per spec:

| Spec | Total |
|---|---:|
| ErpReviewToolsSpec | 88 |
| ErpRound15GuardIdentifiersSpec | 23 |
| ErpRound15GuardScriptsSpec | 86 |
| ErpLlmBoundarySpec | 46 |
| ErpRound11CrossScriptBandSpec | 34 |
| ErpCrossScriptGuardSpec | 51 |
| ErpRound11BindingSpec | 84 |
| ErpRound15EvaluationSpec | 82 |
| ErpResolvePipelineSpec | 51 |
| ErpRound15GuardLlmSpec | 29 |
| ErpRound15GuardPathsSpec | 28 |
| ErpPolicyAndIntakeSpec | 21 |

  All 0 failed.

VALIDATION RESULTS:
- `sbt -batch adversarial/Test/scalafmtCheck`: `[success]`.
- `git diff --stat -- tests`: one file changed, 144 insertions, 15 deletions. No file under `modules/**` was edited by me.

ASSUMPTIONS:
1. The fixture split from `freeze-split` is pre-/7. The module treats every manifest without a `status` field as history, and the observed reports agree: `results` holds HELD_OUT only and both markers are present.
2. `counts.pairsWithDecision` still counting both partitions (46) is intended: the module reports finding 2 removes CALIBRATION sections and prediction lines, not split-level counts. `labelCounts.perTaskPartition` still lists CALIBRATION reviewed and decisive counts. These are counts, not metrics or pairIds, and I did not assert on them.
3. The pin of 20 HELD_OUT rows with a decision comes from the module's current output on this synthetic fixture, not from an independent calculation. It is backed by the independent checks `20 < 46` and the pairId-absence check against the split manifest.
4. That the new absence assertions would have failed before the module change is established by reading the code only (the old report had `results.CALIBRATION`, the sensitivity rows and CALIBRATION prediction lines). I did not run them against the old module, because that would need a `modules/**` revert.

RISKS:
1. Low, wording only, not a defect: `--sensitivity-partition HELD_OUT` still prints "use --sensitivity-partition CALIBRATION", and an unknown value prints "only CALIBRATION is allowed for tuning", although CALIBRATION is now refused too. Both are refused with exit 1 and nothing is written. The module scaladoc says on purpose that a HELD_OUT request keeps its own message. The new test pins the current messages, so a later wording fix by entity-resolution-engineer will require a matching test update.
2. The pairId-absence check compares quoted JSON strings, so it would miss a pairId embedded inside a longer string. Fixture pairIds are separate JSON values in the report, so I judged this acceptable.
3. No hook or permission block occurred.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: the full `sbt check` of record after this change (the orchestrator runs it). The three `sparkDriver` BindException failures in `beforeAll` (`P11GraphSpec`, `SparkIdentityAdversarialSpec`, `P7LoaderContentionSpec`) were a host network problem, out of scope, and were not looked at.

NEXT GATE: the orchestrator's full `sbt check`, then code-reviewer review of this test change, then the human gate.
