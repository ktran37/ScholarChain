# P13B-A3a entity-resolution-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P13B-A3a. Pre-freeze fixes chosen at the split gate: D-C (b), so `evaluate` and `candidate-recall` refuse pre-/7 manifests outright; migrate the module specs from the old /6 path onto the /7 path or the library without dropping any rule's coverage; anchor the production approval root (round 2 finding 2); require the exact `APPROVED dry-run manifestSha256: <hash>` line (finding 3); close the test gaps (finding 5); fix the refusal wording (round 3 finding 3); give the freeze and evaluation commands the orchestrator will run. $0, no network, no freeze or held-out metric on real data, module territory only, and the dry run must stay byte-identical.

All six fixes are done and the module suite is green: 773 tests, 0 failed, 1 skipped (the existing skip). The dry run is still byte-identical to the one of record. No freeze and no held-out metric was run on real data. Fixing this also found and fixed one bug I had introduced: the frozen manifest's rule text would have read `null` (details under fix 4).

PER FIX
1. FIXED. `evaluate` and `candidate-recall` are now stubs that refuse every call: any manifest (/5, /6, /7 DRY_RUN or FROZEN) and any flags, usage errors included. They exit 1 and write nothing. The message names `evaluate-held-out` and says that /5-/6 results stay in the committed Phase 5 reports (`EvaluationTool.retiredCommandRefusal`); for a DRY_RUN it adds the existing missing-record message.
   - My call: I kept them as refusing stubs and did not fold them into `evaluate-held-out`. Folding would add per-pair held-out listings, scores and an INVALID diagnostic to a held-out command; that is a policy decision for the human, and the order says to report gaps rather than add features.
   - Their report code stays as a library that takes only a fully verified FROZEN /7 split (`StratifiedSplit.VerifiedSplit`), so a /6 manifest cannot reach it even from Scala code. It reports HELD_OUT only, and the threshold-sensitivity table stays withheld. Versions are now `er-evaluation/7` and `er-candidate-recall/7`.
   - `freeze-split` and `check-split` (/6) are kept so the Phase 5 history split can still be verified.
2. FIXED. Every listed spec is migrated; the table is below. Tests that each old command refuses a /6 manifest were added (SplitV7CliSpec "D-C (b) …", "every invocation of the retired commands is exit 1").
   - Capabilities the old tests relied on that `evaluate-held-out` does not have (none added):
     - the `--allow-invalid-held-out` diagnostic and exit code 3;
     - `--batch-manifest` binding (a /7 manifest records no batch);
     - the threshold-sensitivity grid;
     - the per-path breakdown, the cross-script guard breakout, candidate-generation coverage, false-positive, false-negative and abstain listings, `predictions.jsonl`, label counts, coverage, the reviewer list, the `policyCalibration` JSON and the ambiguous-join warning;
     - any /7 candidate-recall (blocking recall against Phase 4) command.
     These rules are now proved on the library.
3. FIXED. The production root is derived from where the module's compiled code lives, never from the working directory or a flag (`StratifiedSplit.ApprovalRoot.production`).
   - The first ancestor holding `build.sbt` must also hold `.git`, `CLAUDE.md` and `docs/agents.md`, and the working directory must lie inside that root.
   - The injectable root is now test-only (`SplitV7Cli.runForTests` → `ApprovalRoot.forTests`): it must be under `java.io.tmpdir` and outside the repository. `SplitV7Cli.run` no longer takes a root.
   - `freeze` now records `repositoryRoot` (the resolved real path) and `repositoryRootAnchor` (`production` or `TEST-ONLY temporary root`); the held-out report `inputs` record the same two fields.
   - Verify compares the anchor kind, not the path. A split frozen against a test root therefore never verifies in production, while a checkout at another path still does.
   - Tests:
     - a fake root holding only `build.sbt` plus a record is refused;
     - a fake root inside the repository is refused by both the production and the test entry;
     - the production root equals the repository root;
     - the anchor kind is checked, and the path is recorded for audit but not compared.
   - Under `sbt runMain`, `check-split-v7 --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md` on the scratch dry run exits 0, so the production anchor resolves there too.
4. FIXED. The record must hold a line exactly `APPROVED dry-run manifestSha256: <64 lower-case hex>`. Trailing whitespace, including a CR, is allowed. A prefixed line in any other form, or one naming another hash, refuses the record (`StratifiedSplit.approvalProblem`).
   - Tests: the hash only in prose (7 forms), a wrong or malformed hash on the line (6 forms, plus a second line), and the exact line (5 forms, plus a copy of the human record's line 5).
   - The real record has exactly one such line, line 5, with `aa49b8fd…19872`: `grep -c` on the exact form returns 1.
   - The bug: `FreezeRule` quoted the line prefix before it was defined, so the frozen manifest's rule would have read `null`. A test caught it, and the definition was moved up.
5. FIXED.
   - Whole-text checks that no CALIBRATION pairId appears anywhere in the evaluation report and predictions text, and in the candidate-recall report text. Each has a positive control: the same search finds HELD_OUT ids.
   - A module-independent check that every prediction pairId is a HELD_OUT pairId read from the manifest file.
   - The guarded in-band cross-script rule is restated in `EvaluationTool.sensitivityScored`, the only input builder for the one remaining sensitivity function, and tested ("sensitivityScored: …").
   - The README sentence on `outsideBatchPairIds` is fixed: it lists bare pairIds of either partition, with no score, and only with a supplied batch, which on /7 is always INVALID.
6. FIXED. `requirePartition` and `sensitivityRefusal` name no flag value. The pinned substrings "HELD_OUT labels are never used" and "unknown partition '<v>'" are kept. The `evaluate-held-out` binding refusal advises no flag (tested).

MIGRATION TABLE (spec: test → new path; L = library on a TEST-ONLY verified /7 split, EHO = `evaluate-held-out` on TEST-ONLY frozen /7 fixtures in temporary roots)
- EvaluationSpec:
  - byte-identical rerun → L plus EHO (two output dirs, and a rerun into the same dir);
  - denominators and null strata → L;
  - prediction hashes and counts → L, plus the subset of manifest HELD_OUT ids;
  - F6 counts → L;
  - F5 guard breakout → L. Real guarded decisions from a resolver run on a mutated queue copy; because under /7 every guarded pair is CALIBRATION, those pairs are moved to HELD_OUT in the test's library `Inputs` (never in a manifest), and a control without the move shows 0;
  - candidate-generation coverage, FP/FN lists, N5 abstain misses → L;
  - "/6 no CALIBRATION output" → L whole text with positive controls (the /6 refusal itself is in SplitV7CliSpec);
  - tuning on HELD_OUT → the partition guard plus CalibrationLabels on /7 (the `--sensitivity-partition` flag went with the command);
  - review-queue out-dir, changed or flipped labels, another-queue run, overwrite → EHO (plus L refusing other labels);
  - chain-converted origin → L;
  - review-queue directory untouched → unchanged;
  - DISPUTED → L on its own freeze;
  - NEW: sensitivityScored.
- HeldOutRefusalSpec:
  - mismatch refused, every invalid variant, valid passes → EHO plus L;
  - INVALID everywhere and VALID names → L (exit 3 no longer applies: retired);
  - "later valid run not blocked by a diagnostic" → EHO (refused, then a valid run into the same dir);
  - NEW: `--allow-invalid-held-out` is a usage error on EHO;
  - batch for a split with none → L;
  - candidate-recall binding → L (`CandidateRecallTool.report`).
- Round11ReviewSpec:
  - R9-3 (×6) → EHO plus L;
  - R9-4 freeze-split → unchanged (/6 history);
  - R9-4 outside-batch → validate-labels unchanged, the evaluation part → L. The "batch matches" case cannot occur on /7; it is covered by the Wo29 F5 unit test and check-split B2;
  - R9-5 (×3) → unchanged.
- Round12ReviewSpec:
  - B1, B2, B5, B6, B7, B8 → unchanged (/6 commands kept);
  - B3 (×2) → L;
  - B4 → /6 part unchanged, label counts → L;
  - B9 run files and symlinks → EHO;
  - B9 invalid out-dir → EHO (the candidate-recall half went with the command);
  - B9 deep nesting → EHO (queue exit 2, split exit 1; was 1 and 1);
  - B10 → L;
  - B11, B12 → L (plus EHO for the another-queue run).
- Round15ReviewSpec:
  - passesGate on real output → L plus EHO;
  - valueless flags → EHO and the /7 commands;
  - boolean flag → `CliArgs` unit (no /7 command has a boolean flag);
  - re-hashed wrong-typed fields → EHO on re-hashed FROZEN /7 manifests;
  - suppliedBatchQueueMatchesQueue=false → L (BatchBinding, plus library Inputs whose manifest records the batch);
  - the rest unchanged.
- Wo22ReviewSpec: labelsRead → EHO plus L; run-dir without a manifest and directory-as-file → EHO (the candidate-recall halves went with the command); runManifestShape unchanged.
- Wo17ReviewSpec:
  - 1 → /6 checks unchanged, the old commands refuse; NEW /7 seed and algorithm test on EHO;
  - 2 → EHO plus L;
  - 3 → unchanged;
  - 4 → EHO.
- CandidateRecallToolSpec:
  - the `measure` tests → unchanged;
  - the command report, all-source naming, A(1), characterization → L;
  - version pin → /7;
  - NEW: the whole-text check.
- Round7EvaluationSpec → L.
- RepairRound2ReviewSpec: N4 → `SplitDesign.verify`, plus a /7 hand edit refused by EHO; item 5 → the production `evaluate-held-out` refuses the TEST-ONLY reviewer before loading the record.
- Wo29ReviewSpec: F8 → `AtomicFiles.writeAll` (what EHO uses); N-7 and N-1 → EHO.
- SplitV7CliSpec: NEW D-C (b), retired-exit-1, production-root and anchor tests; message updates.
- StratifiedSplitSpec: approval-line (×3), anchor (×3) and anchor-kind tests.
- Round12FilesSpec, KernelBudgetSpec, TestSupport: no change needed (the retained helpers `runFiles` and `kernelResolve`; `evalCli` now reaches the stub).

FILES CREATED: scratch only, gitignored:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-a3a/ (logs, splice.py, assemble.py, the spliced text parts)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-a3a-dry-run/split-manifest-v7-dry-run.json and .md

FILES MODIFIED (under /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/):
- main, `src/main/scala/org/scholarchain/entityresolution/review/`: StratifiedSplit.scala, SplitV7Cli.scala, Evaluation.scala, EvaluateCli.scala, CandidateRecallTool.scala, ReviewCli.scala (doc comments only)
- test, `src/test/scala/org/scholarchain/entityresolution/review/`: V7TestFixtures, TestSupport, EvaluationSpec, HeldOutRefusalSpec, Round11ReviewSpec, Round12ReviewSpec, Round15ReviewSpec, Wo22ReviewSpec, Wo17ReviewSpec, CandidateRecallToolSpec, Round7ReviewSpec, RepairRound2ReviewSpec, Wo29ReviewSpec, SplitV7CliSpec, StratifiedSplitSpec, plus a 300 s munit timeout in CalibrationFirewallSpec and LabelCorrectionsSpec
- README.md: command block 6-10, exit-code table, Split /7 status, Approval record, Firewall, Held-out report, Evaluation superseding note, Versions row

COMMANDS RUN (repo root, one command per call):
- Reads: grep, sed -n, cat, ls, git status, shasum (record and dry run): 0.
- Inline `python3 -I -c "…"` edit of EvaluateCli: 0, but the shell expanded backticks in it (see RISKS). Repaired with Edit.
- `python3 -I …/target/p13b-a3a/splice.py` and `assemble.py`, 9 runs: 0. One splice cut the R9-5 tests out of Round11ReviewSpec; I rewrote the file in full.
- `sed -i ''` edits: 0.
- `sbt -batch entityResolution/compile`: 0. `sbt -batch entityResolution/Test/compile`: 0.
- `sbt -batch entityResolution/scalafmt`, `entityResolution/Test/scalafmt`, and both together: 0.
- `sbt -batch entityResolution/test > …/test-run-1.log`: 1 (5 of 773 failed: 3 test bugs and the real FreezeRule bug, all fixed).
- `sbt -batch "entityResolution/testOnly *Round15ReviewSpec *StratifiedSplitSpec *SplitV7CliSpec *EvaluationSpec *Wo17ReviewSpec"`: 1 (F5 only).
- `sbt -batch "entityResolution/testOnly *EvaluationSpec -- *F5*"`, 4 runs: 1 each (a 30 s timeout, then no guarded pair in HELD_OUT).
- `sbt -batch "entityResolution/testOnly *EvaluationSpec"`: 0.
- Fail-before run, `testOnly *StratifiedSplitSpec *SplitV7CliSpec` with five fixes disabled: 1, as intended. The toggles were then removed; a grep for the FAILBEFORE marker is empty.
- `sbt -batch entityResolution/test > …/test-run-final.log`: 0.
- `sbt -batch entityResolution/scalafmtCheckAll`: 0.
- `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli dry-run-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --out modules/entity-resolution/target/p13b-a3a-dry-run/split-manifest-v7-dry-run.json"`: 0.
- The same arguments with `check-split-v7 … --manifest modules/entity-resolution/target/p13b-a3a-dry-run/split-manifest-v7-dry-run.json`: 0. Again with `--approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md`: 0.
- The full `sbt check` was not run, per the order.

TEST RESULTS:
- `sbt -batch entityResolution/test` (final): `[info] Passed: Total 773, Failed 0, Errors 0, Passed 772, Skipped 1`, `[success] Total time: 298 s`. It was 759 tests at REPAIR-01.
- Per spec, now (REPAIR-01 count): SplitV7Cli 22 (18), StratifiedSplit 24 (18), EvaluationSpec 16 (15), HeldOutRefusal 9 (8), CandidateRecallTool 18 (17), Wo17 5 (4).
- Unchanged counts: Round15 7, Round11 11, Round12Review 20, Wo22 4, Round7Review 3, Round7Evaluation 1, RepairRound2 14, Wo29 22, Round12Files 4, LabelCorrections 13, CalibrationFirewall 10, HeldOutReport 8.
- Fail-before evidence: `Failed: Total 46, Failed 7`, one disabled fix per test:
  - the substring approval rule fails 2 approval-line tests;
  - markers not required fails the fake-root test;
  - an unrestricted test root fails the TEST-ONLY-root test and the production-entry test;
  - no anchor-kind check fails the verify (FROZEN) test;
  - `evaluate` returning 0 on /6 fails the D-C (b) test.
- `scalafmtCheckAll`: `[success]`.

VALIDATION RESULTS:
- The dry-run rerun is byte-identical to the record: json `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`, md `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`, manifestSha256 `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`.
- Counts unchanged: 283 labelled (169 CALIBRATION, 114 HELD_OUT), 15 shared keys (7 entity, 8 work), 77 leak-free, every stratum difference 0.
- `check-split-v7`: "split verified: entity-work-grouped-split/7 status DRY_RUN; listed shared keys equal the recomputed keys; no refused leak". Same result with the record loaded through the anchored root.
- Record sha256 `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`, unchanged. Record line 5 matches the exact approval form, and it is the only approval line.
- `git status`: my changes are only under `modules/entity-resolution/**`. The `tests/adversarial` change is test-engineer's earlier TEST-01 edit, which I did not touch.

EXACT COMMANDS FOR THE ORCHESTRATOR (after review; repository root; one at a time). Precondition: the record and the dry-run file still hash to the values above.
1. Freeze:
   `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --dry-run-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --out docs/agent-runs/phase-13b/verification/split-manifest-v7.json"`
   It prints four lines:
   - `status FROZEN: wrote docs/agent-runs/phase-13b/verification/split-manifest-v7.json`
   - `sha256 <hex>  split-manifest-v7.json`
   - `approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md sha256 439596a8…; dry-run manifest file sha256 2b2549bc…; approved manifestSha256 aa49b8fd…`
   - `repository root /Users/ktran/Downloads/cs441/ScholarChain (anchor: production)`
2. Optional re-check: the same flags with `check-split-v7 --manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md` in place of the freeze-only flags. It prints "split verified: … status FROZEN; …; approval record … verified (path, sha256 439596a8…, approval line for the dry-run manifestSha256, root … anchored production)".
3. Resolver, QUEUE mode on the committed queue ($0; adjudicator none; default decided-at 2026-11-06T00:00:00Z):
   `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli --queue modules/entity-resolution/review-queue/review-queue.jsonl --out-dir docs/agent-runs/phase-13b/verification/resolve-v7"`
   It prints `run <runId>: <status> <runDir>`, one counter line per task, and `unattributedInvalid=… reviewItems=… manifestSha256=…`.
4. Held-out evaluation:
   `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli evaluate-held-out --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --split-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --run-dir docs/agent-runs/phase-13b/verification/resolve-v7/run-<runId from step 3> --out-dir docs/agent-runs/phase-13b/verification/held-out-v7"`
   It prints `held-out evaluation written to docs/agent-runs/phase-13b/verification/held-out-v7`, then `sha256 <hex>  held-out-evaluation-report.json` and `sha256 <hex>  held-out-evaluation-report.md`.

FOR TEST-ENGINEER (P13B-A3b):
- What will fail:
  - `ErpRound11BindingSpec`, `ErpRound15EvaluationSpec` and `ErpReviewToolsSpec` call `evaluate` and `candidate-recall` (`TestSupport.evalCli`, `TestSupport.cli`, `ReviewCli.exec`, `EvaluateCli.exec`). Every call now exits 1.
  - Tool versions are `/7`; `splitHistory` is now `calibrationWithheld`.
  - `sensitivityRefusal("CALIBRATION")` now says "no command produces a threshold-sensitivity table".
- Unchanged: the HELD_OUT and unknown-partition substrings. By grep the tree uses only members that still exist; I did not compile it.
- Fixtures to use (public test object `V7TestFixtures`, package `review`):
  - splits: `freezeFixture`, `setup` (150 TEST-ONLY labels), `full` (every reviewable pair), `verifiedOf`, `setupVerified`, `fullVerified`;
  - runs: `runDir`, `resolve`, `fabricatedRun`, `labelsBinding`, `splitBinding`, `copyDir`;
  - command helpers: `heldOutArgs`, `heldOut`, `v7`;
  - library helpers: `libEvaluate`, `reportOf`, `predictionsOf`, `idsIn`;
  - approval helpers: `approvalText` (writes the fixed line), `approvalRoot`, `testRoot`, `rehash`, `withStderr`.
- Library entries:
  - `EvaluationTool.prepare(queueText, labelsText, VerifiedSplit, runFiles, now, reviewerCheck, batch)`, `EvaluationTool.evaluate`, `EvaluationTool.prepareLabelsOnly(…, VerifiedSplit, …)`;
  - `CandidateRecallTool.report(in, queueText, worksText, candidatesText, allSource, runManifest, inputs)` and `CandidateRecallTool.provenance(pathsMap, …)`;
  - `EvaluationTool.retiredCommandRefusal`, `sensitivityScored`, `StratifiedSplit.approvalProblem`;
  - `frozenFromDryRun` now takes 6 parameters (root and anchor).
- `SplitV7Cli.runForTests` and `ApprovalRoot.forTests` are package-private: reach them through `V7TestFixtures.v7` and `V7TestFixtures.heldOut`.
- Removed: `heldOutMetricsRefusal`, `HistorySplitNote`, `InvalidDiagnosticExit`, `EvaluateCli.write`.
- Use a munit timeout of about 300 s; the /7 freezes are slow.

ASSUMPTIONS:
1. D-C (b) together with "/7 is evaluated only by evaluate-held-out" means the old commands refuse every manifest; I kept them as stubs.
2. The library keeps the HELD_OUT-only report and the withheld sensitivity table on /7, since no calibration or threshold feature is in scope.
3. The recorded root path is for audit, and the anchor kind is what verify checks, so that other checkouts still verify. Production additionally requires the working directory to be inside the root.
4. The approval line is matched per LF-separated line: trailing whitespace allowed, no leading whitespace, exactly one space after the colon.
5. `evaluate-held-out` now validates the labels before loading the record. Outcomes for valid inputs are unchanged.

RISKS:
1. Guard blocks, verbatim. Two Write calls to the session scratchpad:
   "PreToolUse:Write hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: entity-resolution-engineer may not write /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/835eaee6-db72-4e86-ac6d-bb5dd193fff4/scratchpad/cr-tail.scala (outside its owned territory) Why: One artifact class has exactly one owning agent; entity-resolution-engineer owns only: ^modules/entity-resolution/ Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." The same block hit `…/scratchpad/splice.py`. I did not retry that path; I wrote scratch files under `modules/entity-resolution/target/p13b-a3a/` instead, which is my own territory.
2. Incident, not a block: an inline `python3 -I -c "…"` edit contained backticks, so zsh tried to run the quoted words as commands. Output included "(eval):1: command not found: evaluate" and "(eval):1: permission denied: docs/agent-runs/phase-13b/human-gate-er-split-v7.md". Nothing ran, and the record's sha256 was rechecked and is unchanged. Edits after that went through files or the Edit tool.
3. The harness moved two long `sbt … test` runs to the background after 180 s; I did not ask for that. I started no other sbt until each finished.
4. The library (`EvaluationTool.evaluate`, `CandidateRecallTool.report`) can still compute HELD_OUT figures from a VerifiedSplit if Scala code calls it directly. No command does; this rests on routing discipline, as in round 2 finding 6.
5. The frozen manifest and the held-out report will record the absolute local path `/Users/ktran/Downloads/cs441/ScholarChain`, which includes a username, in committed evidence. The order requires this.
6. A Scala caller inside the module could still build a test root under /tmp. Anything frozen there records the TEST-ONLY anchor and never verifies in production.
7. F5 is now proved by moving pairs between partitions in the test's library input, not end to end, because no guard fires on HELD_OUT pairs of this queue.
8. The module suite now takes about 298 s instead of 109 s, because of the /7 freezes; a 300 s munit timeout was added in 16 specs.
9. `evaluate-held-out` exits 2 on a deeply nested queue (the old command exited 1). Both are clean refusals with nothing written.
10. The `tests/adversarial` specs will fail at `sbt check` until P13B-A3b.

MANUAL ACTION REQUIRED: none for this order. The human may want to know that the frozen manifest will record the local absolute repository path (risk 5).
BLOCKED-ON OWNER: test-engineer (P13B-A3b, already planned): migrate `ErpRound11BindingSpec`, `ErpRound15EvaluationSpec` and `ErpReviewToolsSpec` per the notes above.
BLOCKED-ON EVIDENCE: the full `sbt check` output (the orchestrator runs it; expected to fail in `tests/adversarial` until P13B-A3b).
NEXT GATE: code-reviewer review of P13B-A3a, then P13B-A3b and the orchestrator's `sbt check`. After that the orchestrator runs the freeze and the held-out evaluation above, and the human holds the gold-set evaluation and match-policy review gate.
