# P13B-A3d test-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: test-engineer
WORK ORDER: P13B-A3d. Bring the adversarial ER specs in line with P13B-A3c: the held-out tool `/2`, `codeLocationRelativeToRoot` replacing `repositoryRoot`, and round 5a findings 1 and 2. Check every other assertion against A3c's changes. Optional: findings 4, 5 and 6.

Summary: the two failing assertions are fixed, and the 7 tests they broke now pass. The batch-mismatch case is discriminating again. Every changed assertion follows a real module change. The erpipeline suite passes 639 of 639, and the format check passes. No module defect was found, and nothing outside `tests/**` was edited.

FILES CREATED: none in source.
- Logs (scratch, gitignored): /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-a3d/run-1.log and /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-a3d/run-2.log

FILES MODIFIED (all in /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/; all four were already uncommitted A3b work):
- ErpV7Kit.scala
- ErpRound11BindingSpec.scala
- ErpRound15EvaluationSpec.scala
- ErpReviewToolsSpec.scala (comment only)

COMMANDS RUN (repository root, one at a time, foreground, sandboxed; no sbt run hung):
- Reads (`ls`, `grep`, `sed -n`, `git status --short -- tests`): all exit 0.
- `mkdir -p tests/adversarial/target/p13b-a3d`: 0
- `sbt -batch adversarial/Test/scalafmt`: 0 (reformatted 1 file)
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*" > …/p13b-a3d/run-1.log 2>&1`: 0
- `sbt -batch adversarial/Test/scalafmt`: 0 (reformatted 1 file, after adding the ambiguous-join test)
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*" > …/p13b-a3d/run-2.log 2>&1`: 0
- `sbt -batch adversarial/Test/scalafmtCheck`: 0
- The full `sbt check` was not run, as the work order says.

TEST RESULTS:
- run-1 (items 1 and 2, the batch-mismatch test, findings 4, 5 and 6, and the `--run-dir` tightening): `[info] Passed: Total 638, Failed 0, Errors 0, Passed 638` and `[success] Total time: 74 s (0:01:14.0), completed Nov 17, 2026, 9:52:31 PM`.
- run-2 (final; adds the ambiguous-join test): `[info] Passed: Total 639, Failed 0, Errors 0, Passed 639` and `[success] Total time: 73 s (0:01:13.0), completed Nov 17, 2026, 9:55:01 PM`.
- Per spec in run-2, all with 0 failed:

| Spec | Tests | Before |
|---|---|---|
| ErpReviewToolsSpec | 88 | 88 |
| ErpRound11BindingSpec | 87 | 85 |
| ErpRound15EvaluationSpec | 95 | 94 |
| ErpRound15GuardIdentifiersSpec | 23 | |
| ErpRound15GuardScriptsSpec | 86 | |
| ErpLlmBoundarySpec | 46 | |
| ErpRound11CrossScriptBandSpec | 34 | |
| ErpCrossScriptGuardSpec | 51 | |
| ErpResolvePipelineSpec | 51 | |
| ErpRound15GuardLlmSpec | 29 | |
| ErpRound15GuardPathsSpec | 28 | |
| ErpPolicyAndIntakeSpec | 21 | |

- Before this order: A3c's report shows `Failed: Total 636, Failed 7, Errors 0, Passed 629`, all from the two assertions fixed in items 1 and 2.
- `scalafmtCheck`: `[success] Total time: 1 s, completed Nov 17, 2026, 9:55:21 PM`.

CHANGED ASSERTIONS (old → new)
1. Item 1, `ErpV7Kit.scala:37`: `HeldOutTool = "er-held-out-report/1"` → `HeldOutTool: String = HeldOutReport.Version`. `assertHeldOutCommandReport` also pins the literal `"er-held-out-report/2"`, so a silent version change is caught. This fixes the 5 failing ErpRound11BindingSpec tests.
2. Item 2 (round 5a finding 1), `ErpRound15EvaluationSpec.recomputedSplit`: the fifth argument of `frozenFromDryRun` was `f("repositoryRoot").str` and is now `f("codeLocationRelativeToRoot").str`. This fixes the "control: a /7 manifest recomputed…" and "a /7 split recomputed for another seed…" tests.
   - New test (Round15 :1522, "P13B-A3d: a TEST-ONLY frozen /7 manifest … has no repositoryRoot field anywhere and names no path of its temporary approval root…"). It checks the fixture manifest and its recomputation:
     - there is no `repositoryRoot` key anywhere in the JSON tree. Positive control: the same key walk finds `repositoryRootAnchor` and `codeLocationRelativeToRoot`;
     - the anchor is `TestAnchor` and the code location is `TestCodeLocation`;
     - none of the three forms of the approval-root path (as created, absolute normalized, real path) appears in the text;
     - `approvalRecordPath` is relative, has no `..`, and resolves under the root to the fixture record;
     - positive control: the same search does find a form of the fixture's own temporary directory, where the inputs outside the root are recorded as absolute paths.
   - Added to `assertHeldOutCommandReport` (Round11): `inputs` has no `repositoryRoot`, and `inputs.codeLocationRelativeToRoot == TestCodeLocation`.
3. Item 3 (round 5a finding 2): new test in Round11 (:1020), "library: inputs that record batch X and are given a different batch Y are INVALID with the mismatch reason…". The inputs record X as in the positive test.
   - Each of the 6 parsable variants Y≠X is checked: trailing newline, trailing space, one pairId removed, pairs reordered, queueSha256 changed, unrelated batch.
   - For each Y the evaluation is INVALID, and a reason containing "is not the batch the split was frozen with" names both sha256 values. The "records no batchManifestSha256" reason is absent, so the result is specific to the variant. The output uses only the INVALID file names, `suppliedBatchManifestMatches=false`, `recordedBatchManifestSha256=X`, and it fails the gate.
   - Control: X itself is VALID, uses the ordinary file names, gives no mismatch reason, and has `suppliedBatchManifestMatches=true`.
   - The older "cannot be recorded in, or bound to, a /7 split" test is unchanged; it still covers the unbound /7 case.
4. Item 4, checked against A3c:
   - `--run-dir ""` (Round15, empty-value test): the old check was exit 2 with `t.contains(flag) || flag == "--run-dir"`, so it did not check the message. It now requires `t.contains(flag)` for every flag, plus `"--run-dir is empty"` for `--run-dir`. This is a legitimate tightening: A3c now refuses an empty run dir by name before any walk. The exit-code matrix (:1714 area, exit 2) is unchanged, which agrees with A3c.
   - `--approval-record` problems stay exit 1. No change, which agrees with A3c item 6 ("already the behaviour").
   - Retired-stub size cap: no change. The specs pass only missing or empty paths to the stubs, never a directory or an oversize file.
   - Ambiguous joins and the fourth `evaluate-held-out` line: no existing assertion conflicted (no stdout line count is pinned, and nothing reads `noDecision` from the held-out report). New coverage:
     - `assertHeldOutCommandReport(out, run, text)`, which was `(out)`, runs on every VALID `evalTo`. The listed `ambiguousJoins.heldOutPairs` must be HELD_OUT pairIds whose count equals the per-task totals. The listed multipleDecisions pairs are cross-checked against decision counts read from disk (new module-independent `ErpV7Kit.multiplyDecided` / `decisionCounts`), in both directions for decisive HELD_OUT pairs. The fourth line must carry the same totals.
     - New test (Round11 :478): one decisive HELD_OUT pair's decision is doubled and another's tripled in a copy of the run. Expected: fourth line `2 (multipleDecisions 2, wrongTaskDecision 0)`, exactly those two pairs listed, ambiguousJoin cells sum to 2, noDecision unchanged, and pairsWithDecision down by 2. Control: the unmodified run gives `0 (multipleDecisions 0, wrongTaskDecision 0)`.
5. Optional findings:
   - Finding 4 (ErpReviewToolsSpec :292): comment only. It now says the control changes two things at once, and that the pinned text "--labels: 2 rejected row(s)" plus "no rejected row" in the control is what identifies the refusal.
   - Finding 5 (Round15 :478): new positive control. The same `contains("batchManifest")` search finds the key in a batch-bearing library evaluation report of the same run.
   - Finding 6 (Round15 :1438): `runRecall(split)` now also asserts `!cr.wrote`, which was not checked before.

VALIDATION RESULTS:
- `adversarial/Test/scalafmtCheck` passes.
- `git status --short -- tests`: only the four erpipeline files listed above; nothing under `modules/**` was touched by me.
- No test was deleted or weakened; the only loosening of `hit.size == 1` → `hit.nonEmpty` is in my own new test, before it ran. The module may add the batch reason once per section as well as at the top level.
- Provenance:
  - inputs: TEST-ONLY synthetic queues and labels built by `ErpV7Kit.build` and `V7TestFixtures.freezeFixture` in `java.io.tmpdir`, plus the committed phase4-sample test resources;
  - code: the working tree (A3c module plus this change);
  - outputs: the logs in `tests/adversarial/target/p13b-a3d/`;
  - counters: 639 tests, 0 failed.
- The human approval record and the real labels were not read, and no metric was computed on real held-out pairs. No network.

ASSUMPTIONS:
1. "No temporary-root path" in item 2 means the TEST-ONLY approval root, the "repository root" that A3c removed from the freeze record. Inputs outside that root (the fixture queue and labels in other temporary directories) are still recorded as absolute paths by design (`recordedOutputDir`). My positive control relies on exactly that.
2. Doubling or tripling a decision line in a copied run leaves the run acceptable to `evaluate-held-out`. A3c's module test does the same edit, and run-2 confirms exit 0.
3. For pass/fail evidence on the new batch-mismatch and ambiguous-join tests, I rely on A3c's own fail-before run (`Failed 8` with the batch and ambiguous-kind toggles off). I cannot reproduce a fail-before here without editing `modules/**`.

RISKS:
- No hook or permission block occurred.
- The sandbox was not disabled, and all sbt runs finished in the foreground (73–74 s).
- For the fixture's own run, the independent multipleDecisions cross-check in `assertHeldOutCommandReport` compares 0 with 0. The new doubled/tripled test is what makes that check bite.

MANUAL ACTION REQUIRED: none for this order. The human still has to rule at the Part A gate on the earlier A3b sandbox-disabled runs (round 5a finding 8).

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: the orchestrator's full `sbt check` with real output (round 5a Condition A, after A3c and A3d).

NEXT GATE: code-reviewer review of P13B-A3d (and A3c), then the orchestrator's green full `sbt check`, then the Phase 13b Part A human gate.
