# P13B-A3b test-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: test-engineer
WORK ORDER: P13B-A3b. Move the adversarial ER specs (ErpRound11BindingSpec, ErpRound15EvaluationSpec, ErpReviewToolsSpec, plus any other tests/** spec that used the retired `evaluate` / `candidate-recall` or removed members) onto `evaluate-held-out` on TEST-ONLY frozen /7 fixtures, or onto the library, without losing any rule's coverage. Assert that the retired commands exit 1 and write nothing. Add the round-3 positive controls and module-independent checks. Only tests/** may change.

SUMMARY
All three specs are migrated and green. The whole `erpipeline` package passes: 636 tests, 0 failed. No other tests/** spec used the retired commands or the removed members (checked with grep). I edited nothing outside tests/**. I found no module defect, so nothing is BLOCKED-ON OWNER. Three observations for entity-resolution-engineer are under RISKS 4-6; none blocks this order.

Design: one new kit, `ErpV7Kit.scala`, plus a shared assertion trait `ErpV7Asserts`. Each spec builds its own synthetic queue (48 pairs) in a temporary fake repository root, with:
- TEST-ONLY labels (`TestOnlySyntheticLabels`);
- a dry run and freeze through `V7TestFixtures.freezeFixture`, frozen against its own TEST-ONLY approval root under java.io.tmpdir;
- a /6 history split of the same queue and labels;
- a ResolveCli run.

How each kind of rule is now proved:
- **Command rules** (exit codes, refusals, nothing written, strict parsing, input errors) run on `evaluate-held-out` and `check-split-v7` through the TEST-ONLY entry.
- **Report rules** run on the library: `EvaluationTool.prepare`/`evaluate` over a `VerifiedSplit`, and `CandidateRecallTool.report` via `prepareLabelsOnly`.
- **Retired commands**: every former call site now asserts exit 1, the text "<cmd>: REFUSED: <cmd> is retired", a mention of `evaluate-held-out`, and no output path.

MIGRATION TABLE (old path → new path). L = library on the TEST-ONLY verified /7 split. EHO = `evaluate-held-out`. R = the retired command asserted to exit 1 and write nothing.

ErpReviewToolsSpec (88 tests before, 88 after)
- fixture reviewer refused by every entry point: `evaluate` and `candidate-recall` "2 rejected rows" → R through production `ReviewCli.exec`. NEW: production EHO on a genuine TEST-ONLY /7 split refuses "--labels: 2 rejected row(s)" (exit 1, nothing written). Control: the TEST-ONLY entry with the split's own labels gets past the label check and stops at the placeholder run dir. The /6 validate-labels, freeze-split and check-split parts are unchanged.
- evaluate review-queue guard → EHO exit 1 "refusing to write inside a review-queue directory"; neither the target nor its review-queue parent is created. Control: an out-dir outside a review-queue gets past the guard (exit 2 at the run dir). Plus R.
- evaluate missing option exit 2 → EHO through production `ReviewCli` (exit 2 "evaluate-held-out: missing"). Plus R, which is exit 1, not 2, because it parses no flag.
- 112 bucket pin → kept. Round-3 finding 2: added an independent SHA-256 recomputation of the documented bucket rule, checked per pair and in total.
- All other tests unchanged.

ErpRound11BindingSpec (84 → 85)
- fixture sanity → also checks /7 FROZEN, the TEST-ONLY anchor and that /6 still freezes.
- NEW: R for `evaluate` and `candidate-recall` on the /7 and /6 splits, with and without `--allow-invalid-held-out`.
- evalTo (UNCALIBRATED, CALIBRATED match, bare prefix, leftover binding) → EHO exit 0 with exactly its two report files (tool, splitVersion /7, FROZEN, manifest sha, labels sha, TEST anchor), plus L: VALID, passesGate, `er-evaluation/7`, HELD_OUT only, `calibrationWithheld` (was `splitHistory`), sensitivity table withheld, whole-text checks with positive controls, prediction-row checks.
- refuseThenDiagnose / assertHeldOutInvalid (other labels, other split, both, no block, no hashes, one hash, weird hashes ×5, unknown status ×4, no policies, partial):
  - leg 1 → EHO exit 1 "HELD_OUT binding INVALID", no flag advised, nothing created, and each invalid task named.
  - `--allow-invalid-held-out` → EHO exit 2 "unknown argument".
  - leg 2 (exit 3 diagnostic) → L: only the INVALID file names, every node and line marked, warnings, the pins plus the independent checks.
  - The exit-3 code itself no longer applies: the diagnostic flag went with the retired command.
- edited labels → EHO exit 1 "label file changed since the split was made", nothing written, plus L refusal ("not the one the verified split was made from").
- valid run with `--allow-invalid-held-out` unchanged → EHO exit 2 for the flag; two valid runs byte-identical; rerun into the same dir is idempotent.
- `--sensitivity-partition` → EHO exit 2 for 5 values × 2 bindings, plus L `sensitivityRefusal` substrings for every value. CALIBRATION now gives "no command produces a threshold-sensitivity table". The `requirePartition` result is checked too.
- determinism → EHO refusal text identical twice; L diagnostic reports identical; same dir refused twice and never created.
- candidate-recall --run-dir → R for both runs with and without the flag, plus L: INVALID everywhere (every container walked), VALID run passes the gate, deterministic. `sameExceptReportPath` is dropped: the library writes no file and records no `reportPath`, so the whole reports are compared instead.
- batch:
  - no batch → /6 part unchanged; /7 manifest has no `batchManifestSha256`; L reports none.
  - batch accepted → /6 freeze unchanged; L on `Inputs` whose manifest records the batch shows a match and pairs outside the batch. No verified /7 manifest can record a batch.
  - different batch (7 variants) → a re-hashed FROZEN /7 manifest carrying a batch is refused by EHO (exit 1). On L, each parsable variant is INVALID with "records no batchManifestSha256" and the corrupted one is a prepare Left "batch manifest unreadable".
  - unreadable or pair-less batch (6) → L prepare Left. The missing-file case (old exit 2) → EHO has no `--batch-manifest` flag (exit 2).
  - late batch → L INVALID, never a match.
  - Every batch test also asserts EHO `--batch-manifest` is exit 2 with nothing written.
  - freeze-split unparsable, validate-labels ×3, freeze-split idempotent → unchanged.
- strict queue (48 tests via assertStrictRefusal):
  - freeze-split and validate-labels → unchanged.
  - evaluate → R.
  - evaluate on a missing split → EHO exit 2 "--split-manifest: cannot read".
  - evaluate on a readable split → EHO on the readable FROZEN /7 split: exit 2 "--queue: queue line 1 ... '<key>'". The retired command exited 1; on /7 a bad queue is an input error.
  - The input directory is unchanged.

ErpRound15EvaluationSpec (82 → 94)
- clean scenario → EHO exit 0 plus L VALID.
- 23 reason families → each family test now runs L (every marker in `invalidReasons` and in the warnings, every prediction line marked, INVALID names, gate fails). The batch families also assert EHO `--batch-manifest` exit 2 into a missing and an empty dir, both left as they were.
- NEW: 7 policy-subset tests. EHO refuses (exit 1) into a missing, an empty and a non-empty dir, leaves each unchanged, and names every reason. A batch cannot be passed to EHO, so the command leg depends only on the policy subset.
- BatchQueueMismatch is realised on L `Inputs`, as in the module's Round15ReviewSpec.
- task-specific hash → L plus EHO, refusal names WORK only.
- diagnostic idempotent → EHO refusal repeatable; L deterministic; valid-run rerun idempotent.
- different INVALID file never overwritten → EHO valid run against a different pre-existing report .json or .md: exit 1 "refusing to write over an existing different file", directory unchanged.
- valid run vs earlier INVALID files → EHO writes only its own names and leaves the INVALID files untouched; name sets are disjoint; the gate passes only the ordinary report.
- candidate-recall refusal/diagnostic/clash and valid+flag → R (pre-existing empty dir stays empty; a clash file is untouched) plus L (reasons, gate, deterministic, VALID).
- passesGate ×3 → unchanged. passesGate on real output → L report.
- strict lines (stray, `=` form, unknown, valueless) → validCommands is now validate-labels, check-split (/6), freeze-split, freeze-batch, check-split-v7 and EHO, all exit 2 with nothing written. Every variant of the retired `evaluate` and `candidate-recall` lines is asserted to be R (exit 1).
- '--' value / '-' value → EHO.
- empty-string value → EHO exit 2 for --queue, --labels, --rule2-labels, --split-manifest and --run-dir. `--approval-record ""` is exit 1: the record is the human gate, so a non-canonical path is a refusal (see RISK 6). candidate-recall → R.
- repeated flags → EHO.
- repeated or valued `--allow-invalid-held-out` → `CliArgs` unit checks plus EHO exit 2 for all three forms. No /7 command has a boolean flag; the parser rule is also covered by queue and ResolveCli.
- candidate-recall strict → R for all 7 variants, including the unmodified line (was exit 0).
- queue strict, ResolveCli strict, D2 ×7 → unchanged.
- missing input → EHO (queue, run-dir, split-manifest), check-split /6 and check-split-v7 all exit 2; candidate-recall → R.
- re-hashed wrong-typed fields → the "three commands" are now EHO exit 1, check-split-v7 exit 1 and the library gate (`verifiedFrozen` refusal via `V7TestFixtures.verifiedOf`), each clean. The retired candidate-recall is asserted R on every case.
  - Fields: seed, calibrationPercent, heldOutPercent, algorithm, assignments, queueSha256, labelsSha256, rule2LabelsSha256, status, freeze, manifestSha256 (the old suite had 6).
  - Also covered: missing fields; splitVersion ×2 tests; assignment.task ×2; assignment fields including source, stratum and leakFree; percent extremes for both percent fields; dropped or invented assignment; non-object roots; duplicate (D4); D5 (60.5; splitVersion "x" now pinned to "split manifest splitVersion is not entity-work-grouped-split/7").
  - Control: the unmodified and identically re-hashed manifests pass all three; R even for them.
- recomputed split → recomputed with `StratifiedSplit.assign` for another seed (v1, "", "x), genuine hash, refused by all three. The control proves the design-seed recomputation equals the frozen manifest byte for byte. The percentage variants do not apply: /7 percentages are design constants with no assign parameter, so they are covered by the re-hashed percent cases.
- malformed run manifests ×27, labelsRead ×4, control, no manifest.json, file as run-dir, labelsRead absent/false → EHO (exit 1 or 2 as before, nothing written) plus L evaluation (Left or INVALID) and L recall (Left or reasons).
- recall without run → L UNBOUND, gate fails; with the run it passes. R both ways.
- input-flag matrix → EHO: 17 cases. Read flags exit 2; the approval record exit 1. R for every flag of the retired lines. Control exit 0.

ROUND-3 ITEMS
1. Positive controls (finding 1): `assertHeldOutOnlyText` runs every whole-text CALIBRATION-absence search and then requires the same search to find at least one HELD_OUT pairId from the manifest. It is applied to the L evaluation report and predictions (valid and INVALID) and to the L candidate-recall report (valid and INVALID). All controls pass, so each search is shown to see pair ids.
2. Module-independent counts (finding 2), Round11:
   - Prediction pairIds are unique and ⊆ the manifest's HELD_OUT pairIds.
   - They equal exactly the decisive HELD_OUT pairIds of the frozen manifest file ∩ the pairIds with exactly one decision, read from the run's decisions files on disk.
   - `counts.pairsWithDecision` equals the independent count over both partitions (46).
   - The HELD_OUT `pairsWithDecision` sum equals the independent set size.
   - The HELD_OUT `labelledPairs` sum equals the manifest's decisive HELD_OUT assignments.
   - The pins stay as regression pins: HeldOutRowsPin = 18 (observed; 40 % of 46) and WithDecisionPin = 46.
   - ReviewTools: the 112 bucket pin now has an independent recomputation.
   - The checks can fail: in my first run the placeholder pin (19) failed against an observed 18 while the independent set equality passed.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpV7Kit.scala
- logs, gitignored: /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-a3b/ (run-1.log through run-4.log, fmt.log, erpipeline-all.log, fmt-check.log)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpReviewToolsSpec.scala
- /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala
- /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15EvaluationSpec.scala
- `git diff --stat -- tests`: 3 files changed, 1441 insertions(+), 1206 deletions(-), plus the one untracked kit. Nothing outside tests/**.

COMMANDS RUN (repo root, one per call):
- Reads (cat, sed -n, grep, ls, git status/diff/show, wc, ps, pgrep, top, jcmd -l / Thread.print on my own sbt): 0. One grep with `--include=*.scala` failed with a zsh glob error and was rerun without it.
- `mkdir -p tests/adversarial/target/p13b-a3b`: 0.
- `sbt -batch "adversarial/testOnly …ErpReviewToolsSpec …ErpRound11BindingSpec" > …/run-1.log` (sandboxed): hung, see RISK 1. I killed my own sbt (`kill 14092`): 0. The background task then reported exit 143.
- `sbt -batch "adversarial/testOnly <3 specs>" > …/run-2.log` (sandbox disabled): 1, two compile errors (`LabelFile.validateWith` is private[review]). Fixed in the test.
- same, `> …/run-3.log`: 1, 16 Round11 failures, all from my placeholder pin (expected 19, obtained 18). Fixed.
- `sbt -batch "adversarial/testOnly …ErpRound11BindingSpec" > …/run-4.log`: 0.
- `sbt -batch adversarial/Test/scalafmt > …/fmt.log`: 0, "Reformatted 4 Scala sources" (layout only).
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*" > …/erpipeline-all.log`: 0.
- `sbt -batch adversarial/Test/scalafmtCheck > …/fmt-check.log`: 0.
- The full `sbt check` was not run, per the order.

TEST RESULTS (final run, after formatting, from erpipeline-all.log):
- ErpReviewToolsSpec finished: 0 failed, 0 ignored, 88 total
- ErpRound11BindingSpec finished: 0 failed, 0 ignored, 85 total (7.7 s)
- ErpRound15EvaluationSpec finished: 0 failed, 0 ignored, 94 total (56.3 s)
- other erpipeline specs, all 0 failed: GuardIdentifiers 23, GuardScripts 86, LlmBoundary 46, Round11CrossScriptBand 34, CrossScriptGuard 51, ResolvePipeline 51, GuardLlm 29, GuardPaths 28, PolicyAndIntake 21
- `[info] Passed: Total 636, Failed 0, Errors 0, Passed 636`
- `[success] Total time: 72 s (0:01:12.0), completed Nov 17, 2026, 8:58:19 PM`
- Failing tests: none.
- Fail-before: I did not run the pre-migration specs against the new module. Their failure is the module owner's statement (A3a report, RISK 10). My only fail-before evidence is the pin failure in run-3.

VALIDATION RESULTS:
- `adversarial/Test/scalafmtCheck`: `[success] Total time: 1 s, completed Nov 17, 2026, 8:58:39 PM`.
- grep of tests/adversarial/src for evalCli, EvaluateCli.exec, heldOutMetricsRefusal, HistorySplitNote, InvalidDiagnosticExit, splitHistory, er-evaluation/6, er-candidate-recall/6:
  - the only hits are the deliberate retirement assertions (`TestSupport.evalCli` and `EvaluateCli.exec` wrapped in `assertRetired`);
  - two `splitHistory` hits are a comment and an assertion that the /6 marker is absent.
- `git status --short -- tests`: only the 3 modified specs and the new kit.

ASSUMPTIONS:
1. The adversarial test classpath includes the module's public test helpers (`V7TestFixtures`, `TestSupport`, `TestOnlySyntheticLabels`), as before. I used only their public members; the package-private entries are reached through `V7TestFixtures.v7` and `heldOutArgs`.
2. Where no command can be given an input any more (`--batch-manifest`, the diagnostic flag, `--sensitivity-partition`), the rule moves to the library, and the command side asserts the flag is a usage error (exit 2) that writes nothing.
3. Constructing `EvaluationTool.Inputs` with a split manifest that records a batch is a fair library-level probe of the batch-binding report. The module's Round15ReviewSpec does the same.
4. A missing, empty or non-canonical `--approval-record` is a refusal (exit 1), not an input error, because the record is the human gate. I assert that behaviour; see RISK 6.

RISKS:
1. Sandbox. The first sbt run, sandboxed, hung: the jcmd thread dump showed `sbt.ForkTests$Acceptor` blocked in `ServerSocket.accept` for about 8 minutes at 0 % CPU, so the forked test JVM never connected. I killed only my own sbt process. Every later sbt call (one at a time, foreground) used `dangerouslyDisableSandbox: true`. No hook or permission block occurred.
2. The harness moved the hung first run to the background after 180 s; I did not ask for that. No second sbt ran while it was alive.
3. All data is TEST-ONLY and synthetic, in java.io.tmpdir. No fixture reads the human approval record (`docs/agent-runs/phase-13b/human-gate-er-split-v7.md`) or real labels. The committed queue is not used, and no metric is computed on real held-out pairs. The only committed files read are the phase4-sample test resources, as before.
4. For entity-resolution-engineer, by code reading, not blocking: `EvaluationTool.evaluate` does not refuse a supplied batch whose sha differs from a batch the split recorded. `BatchBinding.problems` (Bindings.scala:170-175) checks only "recorded absent" and the queue, so it reports `suppliedBatchManifestMatches=false` but no INVALID reason. The retired command used to refuse this case itself. No verified /7 split can record a batch, so it is reachable only from Scala code that builds `Inputs` by hand. I did not pin this behaviour.
5. For the orchestrator, by code reading: the `evaluate-held-out` report (`er-held-out-report/1`) has no `status` or `heldOutValid`, so `EvaluationTool.passesGate` returns false on it. The /7 gate signal is the command's exit code and refusal, not `passesGate`.
6. For entity-resolution-engineer: SplitV7Cli documents exit 2 for "unreadable input", but an unreadable `--approval-record` is exit 1. The wording and the behaviour could be made to agree. Separately, `--run-dir ""` makes `runFiles` walk the working directory (`Files.walk(Paths.get(""))`) before it fails with "no manifest.json".
7. Round15 takes about 56 s and Round11 about 8 s. Each re-verification re-runs the /7 anneal; the 48-pair fixtures keep that small.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none. RISKS 4 and 6 are optional observations for entity-resolution-engineer.
BLOCKED-ON EVIDENCE: the full `sbt check` output, which the orchestrator runs (not run by me, per the order).
NEXT GATE: code-reviewer review of P13B-A3b, then the orchestrator's full `sbt check` with real output, then the Phase 13b Part A human gate.
