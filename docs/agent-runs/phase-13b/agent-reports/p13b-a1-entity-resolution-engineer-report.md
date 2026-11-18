# P13B-A1 entity-resolution-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P13B-A1. Build the stratified split `entity-work-grouped-split/7` (seed `scholarchain-er-split-seed/v2`) as a DRY RUN only, with its manifest, a Markdown report and the CLI for both. Make every held-out metric command refuse a DRY_RUN manifest. Add the calibration firewall (D2), label-correction tooling (D3), the held-out report format with Wilson intervals tested on TEST-ONLY data (D4), module tests and the module README. Write only under `modules/entity-resolution/**`, compute no metric on real held-out pairs, and do not run `sbt check`.

Summary: the dry run meets every stratum target exactly (114 held-out: 75 positive, 39 negative). 15 group keys appear on both sides, and 77 of the 114 held-out pairs are leak-free. However, none of the 24 held-out identity hard negatives is leak-free (see RISKS 1); the human should weigh this before approving the split.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/StratifiedSplit.scala (strata, targets, search, manifest, verify, /7 leakage check, freeze body, dry-run report)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala (commands `dry-run-split-v7`, `check-split-v7`, `freeze-split-v7`, `calibration-inputs`, `apply-corrections`, `evaluate-held-out`)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/CalibrationInputs.scala (D2 firewall)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/LabelCorrections.scala (D3)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/HeldOutReport.scala (D4)
- Tests, same directory under src/test/scala/.../review/: V7TestFixtures.scala, StratifiedSplitSpec.scala (16 tests), SplitV7CliSpec.scala (12), CalibrationFirewallSpec.scala (8), LabelCorrectionsSpec.scala (9), HeldOutReportSpec.scala (6)
- Scratch, gitignored, not deliverables:
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-dry-run/ (run 1)
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-dry-run-2/ (run 2, final)
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-explore/ (exploration Python scripts and test logs)

FILES MODIFIED:
- .../review/Split.scala: `SplitDesign` scaladoc "Version 7" and constants `Version7` and `Seed7`. The /6 `Version`, `Seed` and `verify` are unchanged.
- .../review/Evaluation.scala: new `EvaluationTool.heldOutMetricsRefusal`, called first in `prepare` (evaluate) and `prepareLabelsOnly` (candidate-recall).
- .../review/ReviewCli.scala: dispatches the new commands; usage text.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/README.md: commands 8-10, an exit-code row, and the section "Split /7" with Firewall, Label corrections and Held-out report.
- Not touched: the input labels, queue and old split files, and anything outside the module.

COMMANDS RUN (all from the repo root):
- Reads with `grep`, `sed`, `ls`, `head`, `cat`: exit 0.
- Exploration: `python3 -I .../target/p13b-explore/explore.py` (0), `proto.py 4` (0), and `sa.py` variants (0; one run exited 1 on an IndexError in the prototype). These read the queue and labels only, to see the component structure and compare search heuristics; no metric was computed.
- Host-rule deviation: once I ran `cd /Users/ktran/Downloads/cs441/ScholarChain && sbt -batch entityResolution/scalafmt` (exit 0), which uses `&&`. Every later call was a single command.
- Build and tests:
  - `sbt -batch entityResolution/Test/compile`: 0, later 1 (a test compile error, fixed), then 0.
  - `sbt -batch entityResolution/scalafmt entityResolution/Test/scalafmt`: run several times, exit 0 each.
  - `sbt -batch "entityResolution/testOnly ...StratifiedSplitSpec ...HeldOutReportSpec"`: 0.
  - `sbt -batch "entityResolution/testOnly ...SplitV7CliSpec ...CalibrationFirewallSpec ...LabelCorrectionsSpec"`: 1 (2 fixture bugs), then 0.
  - Fail-before probe: `sbt -batch "entityResolution/testOnly ...SplitV7CliSpec -- *refuses*"` with the refusal temporarily disabled: exit 1, 3 failed as expected; the change was reverted.
  - `sbt -batch entityResolution/test`: 0 (output too large; see RISKS 7).
  - `sbt -batch entityResolution/test > modules/entity-resolution/target/p13b-explore/test-run-1.log 2>&1`: 0.
  - `sbt -batch entityResolution/scalafmtCheckAll`: 0.
  - Dry run 1 (`--out modules/entity-resolution/target/p13b-dry-run/...`): 0.
  - `sbt -batch "entityResolution/testOnly ...StratifiedSplitSpec -- *report*"`: 1. This was the new Markdown-table test failing before its fix.
  - `sbt -batch entityResolution/test > .../test-run-2.log 2>&1`: 0.
  - `sbt -batch entityResolution/scalafmtCheckAll`: 0.
  - Dry run 2 (final; command below): 0.
  - `check-split-v7` on dry run 2: 0.
  - `shasum -a 256 ...`: 0 (twice). `git status --short`: 0.
- Final dry-run command; the orchestrator can rerun it with only `--out` changed:
  `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli dry-run-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --out modules/entity-resolution/target/p13b-dry-run-2/split-manifest-v7-dry-run.json"`
  The output path is not written into either file, so a rerun into another directory should give the same bytes.

TEST RESULTS:
- `sbt -batch entityResolution/test`, final run: `[info] Passed: Total 743, Failed 0, Errors 0, Passed 742, Skipped 1` and `[success] Total time: 59 s`.
  - The skipped test is in QueueSplitSpec ("queue-only partition reproduces every pair of the frozen split manifest"). I did not change that spec; I assume the skip was already there.
- `sbt -batch entityResolution/scalafmtCheckAll`: `[success]`.
- Fail-before:
  - The five new specs exercise APIs that did not exist before.
  - For the changed existing behaviour I disabled `heldOutMetricsRefusal` and reran. Three tests failed: evaluate and candidate-recall refusing DRY_RUN, and evaluate refusing a FROZEN /7. Before the change, evaluate only printed the old message "split check failed: split manifest seed ... is not the frozen design seed".
  - The Markdown-table test failed (11 vs 9 cells) before its fix.
- Full `sbt check`: not run, per the work order; the orchestrator runs it.

VALIDATION RESULTS (dry run 2, real inputs; no metric computed):
- Inputs (sha256 recorded in the manifest; all match the work order): queue `33532e28…6bc2e`, labels `b02dc5e4…d21d16`, rule-2 labels `41c32191…7ec11`. `split-manifest-283.json` is unchanged (`b532ff17…cf58d`).
- Outputs:
  - `split-manifest-v7-dry-run.json` sha256 `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa` (same bytes in run 1 and run 2)
  - `split-manifest-v7-dry-run.md` sha256 `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482` (run 1 md was `68c7719f…3fb9f`, before the table fix)
  - `manifestSha256` field `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`
- Per stratum (target, achieved, difference, leak-free held-out). My counts match the work-order table exactly:

| Stratum | Total | In giant | Target | Achieved | Diff | Leak-free |
|---|---:|---:|---:|---:|---:|---:|
| RESEARCHER_IDENTITY MATCH (all sources) | 159 | 95 | 64 | 64 | 0 | 56 |
| RESEARCHER_IDENTITY NON_MATCH 200-batch | 14 | 6 | 6 | 6 | 0 | 1 |
| RESEARCHER_IDENTITY NON_MATCH rule-2 | 59 | 59 | 24 | 24 | 0 | 0 |
| WORK_RESOLUTION MATCH (27 + 1 rule-2) | 28 | 14 | 11 | 11 | 0 | 11 |
| WORK_RESOLUTION NON_MATCH rule-2 | 23 | 10 | 9 | 9 | 0 | 9 |

- Partitions:
  - Identity: calibration 138 (95 MATCH, 43 NON_MATCH), held-out 94 (64, 30).
  - Work: calibration 31 (17, 14), held-out 20 (11, 9).
  - Total 169 calibration, 114 held-out.
- Divided component `name:andrzej j strojwas`: 184 labelled pairs, 41 held-out and 143 calibration. The other 19 components stayed whole; 14 of them are held-out.
- Shared group keys: 15 (7 entity, 8 work), shown as calibration / held-out pairs carrying each key:
  - Entity: `name:fangxin liu` 3/5, `name:fangzhou liu 0005` 6/4, `name:jiawei liu 0006` 6/5, `name:jiwen liu` 7/5, `name:kang liu 0017` 6/4, `name:zihao liu 0015` 3/5, `orcid:0009-0008-9370-4504` 6/4.
  - Work (DOIs): `work:doi:10.1109/dac.1997.597148` 8/1, `…dac18072.2020.9218675` 31/5, `…dac63849.2025.11132646` 16/13, `…dac63849.2025.11132843` 6/3, `…10.1145/266021.266071` 11/4, `…3489517.3530592` 16/15, `…3649329.3656243` 10/6, `…3770743.3803897` 10/9.
- Leak-free subset: 77 of 114 held-out pairs (identity 57 of 94, work 20 of 20). The pairIds are in `leakFree.pairIds` and in a flag on each assignment.
- Search: 8 restarts gave 21, 16, 16, 15, 16, 16, 17 and 18 shared keys; restart 3 won (15 keys, 37 held-out pairs touching a shared key).
- `check-split-v7` on dry run 2: "split verified: entity-work-grouped-split/7 status DRY_RUN; listed shared keys equal the recomputed keys; no refused leak".
- Firewall inventory (D2):
  - `review/Evaluation.scala:264` `CalibrationLabels` is built from calibration pairs only (`from`); it is used at `:629` and `:785` for the threshold-sensitivity table.
  - `review/Evaluation.scala:277` `requirePartition` refuses `--sensitivity-partition HELD_OUT`; it is called at `:417`.
  - `policy/Policy.scala:215`: a CALIBRATED policy must record partition CALIBRATION.
  - DRY_RUN refusal: `Evaluation.scala:390` (`heldOutMetricsRefusal`), called at `:416` (evaluate) and `:527` (candidate-recall, via `CandidateRecallTool.scala:450`); and `SplitV7Cli.scala:556` (evaluate-held-out).
  - No calibration, threshold, prompt or recheck command exists. Any future one must go through `CalibrationInputs.require` (`CalibrationInputs.scala:64`) or `requirePairs` (`:57`); the command `calibration-inputs` is at `SplitV7Cli.scala:389` and `:402`.
- Report format (D4):
  - Reused: `eval.Confusion`, `eval.StratumMetrics`, `EvaluationTool.loadRun` and `disputedDecisiveIds`, `PolicyBinding`.
  - New: Wilson intervals (z = 1.959963984540054, checked against hand-computed values such as 8/10 → [0.490162, 0.943318]), leak-free cells, the before/after-corrections section, the filled limitations paragraph, the Phase 5 "/6, 23 held-out pairs" line, and the Markdown rendering.

ASSUMPTIONS:
1. Source = `rule-2` exactly when the pairId is in `rule2-labels-approved.csv`. Every rule-2 row must also appear in the label file with the same label, otherwise the command refuses (here all 83 do).
2. Any MATCH, whichever source, joins its task's MATCH stratum. NON_MATCH and UNSURE keep their source (the data has no UNSURE).
3. "Minimising" means a stated heuristic, not an exact optimum. The search minimises, in order: deviation from the per-stratum targets, the number of shared keys (entity and work keys counted equally), then the number of held-out pairs touching a shared key. Parameters: 8 restarts × 200,000 annealing steps, whole-component move probability 0.1. I picked annealing after prototyping on the real queue and labels: plain greedy plus swaps reached about 23 shared keys, annealing about 16. That choice used split structure only, no metric.
4. The divided component is the one with the most labelled pairs; ties go to the smallest component key.
5. `freeze-split-v7` requires the approval file to be named exactly `human-gate-er-split-v7.md`.
6. Recorded paths are repository-relative when the file is inside the repo.
7. A corrected label row takes the new label, the correcting reviewer, `reviewedAt = <date>T00:00:00Z` and an appended note.
8. `evaluate` and `candidate-recall` now refuse every /7 manifest, or any manifest with a `status` field, and point to `evaluate-held-out`. /5 and /6 manifests behave as before.

RISKS:
1. The leak-free subset contains 0 of the 24 held-out identity hard negatives and 1 of the 6 held-out identity 200-batch non-matches. So the leak-free identity numbers rest on 56 MATCH and 1 NON_MATCH pair; negatives can only be judged on the leaky set. I did not change the objective to fix this. It is a human decision at the split gate.
2. The search is a heuristic: restarts ranged from 15 to 21 shared keys, and 15 is not proven optimal.
3. Byte identity depends on `java.util.Random`, whose algorithm is fixed by its specification, and on `StrictMath`. I checked it only within this JVM: two runs and the tests gave identical bytes. The orchestrator's rerun is the cross-check.
4. The held-out independence rule for corrections is a text rule (word list: predict, model, resolver, score, llm, adjudicat, classifier, threshold, assistant, suggest, agent). It cannot prove independence; the human reviewer is the authority.
5. `calibration-inputs` and `apply-corrections` check only that the manifest is FROZEN and its hash is intact. A full regeneration check is `check-split-v7`.
6. Two guard blocks, quoted verbatim:
   - Write to the scratchpad: "PreToolUse:Write hook error: [\"$CLAUDE_PROJECT_DIR\"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: entity-resolution-engineer may not write /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/835eaee6-db72-4e86-ac6d-bb5dd193fff4/scratchpad/explore/explore.py (outside its owned territory) / Why: One artifact class has exactly one owning agent; entity-resolution-engineer owns only: ^modules/entity-resolution/ / Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." I put exploration files under `modules/entity-resolution/target/` instead.
   - Bash `grep` on the persisted sbt output under `/Users/ktran/.claude/projects/...`: "PreToolUse:Bash hook error: [\"$CLAUDE_PROJECT_DIR\"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need." I did not read that file; I reran the tests with output redirected into `modules/entity-resolution/target/p13b-explore/`.
7. The dry run ran twice, not once. Run 1 exposed a Markdown defect (`|` in stratum names broke the table columns). I fixed it test-first and ran again into a new directory. The manifest JSON bytes are identical in both runs; only the `.md` changed. Report the run 2 hashes.
8. The `evaluate-held-out` success path is tested only with TEST-ONLY synthetic labels on the committed queue plus a local resolver run, as the existing evaluation specs do. No real held-out metric was computed.
9. One host-rule deviation: the single `cd … && sbt` command listed under COMMANDS RUN.

MANUAL ACTION REQUIRED:
- The orchestrator reruns the dry-run command with `--out docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json` and compares the sha256 values above.
- The human reviews the dry-run report, in particular RISKS 1 and 2. If acceptable, the human writes `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`. Only after that may `freeze-split-v7` run (P13B-A3).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none for this work order. The full `sbt check` output comes from the orchestrator's run.
NEXT GATE: the orchestrator's `sbt check` and byte comparison of the dry run; `code-reviewer` review; then the human split gate `human-gate-er-split-v7.md` (gold-set and match-policy review) before any freeze or held-out evaluation.
