# Review round 4, P13B-A3a (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Round 4 review of P13B-A3a (entity-resolution-engineer, uncommitted on main vs cd05e3f, `modules/entity-resolution/**` only). Check: (1) the retired `evaluate`/`candidate-recall` and the absence of any other held-out metric path; (2) the production approval-root anchor and the test-only root, and the anchor-kind comparison; (3) the exact approval-line rule and its tests; (4) the migration table for weakening; (5) the orchestrator's freeze, resolver and evaluate-held-out commands; (6) implementer RISK 5 (absolute path in evidence). Confirm that no freeze happened and no held-out metric was computed.

VERDICT: APPROVE WITH CONDITIONS
- Condition A (blocking): the orchestrator's full `sbt check` must pass after P13B-A3b, with the real output pasted. Until then `tests/adversarial` is expected to fail.
- Condition B (before step 4, `evaluate-held-out`): the human decides on finding 1, meaning when the one held-out evaluation of record is run.
- Condition C (before step 1, the freeze): the human decides on RISK 5 (finding 6). The freeze record cannot be changed afterwards without a new freeze.
- Condition D (before step 4): the orchestrator checks the freeze output (finding 2).

Findings 3-5 and 7-9 are optional. I found no defect that lets a retired command compute or write anything. I also found no CLI path to the TEST-ONLY root and no approval-line form that approves without the exact line.

WHAT I VERIFIED
(1) Retired commands
- `EvaluateCli.scala:167-179` and `CandidateRecallTool.run` (around `:280-299`) parse no flag. Each one only tries to read the `--split-manifest` file to pick an explanation (`EvaluationTool.retiredCommandRefusal`, Evaluation.scala around `:449-470`), prints the refusal and returns 1. Nothing else is read and nothing is written.
- `ReviewCli` still dispatches `evaluate` and `candidate-recall` to these stubs (the git diff of ReviewCli.scala).
- The report code now takes only a `StratifiedSplit.VerifiedSplit` (`prepare` and `prepareLabelsOnly`). That type is built only by `verifiedFrozen`, which runs the full verify (StratifiedSplit.scala:927-968).
- Other main code that could read a run: `ResolveCli` reads no labels. `ReviewCli` routes only to EvaluateCli, CandidateRecallTool and SplitV7Cli. In SplitV7Cli only `evaluateHeldOut` (`:833-965`) reads a run directory, and it requires status FROZEN plus `verified(...)`.
- `calibration-inputs`, `apply-corrections`, `check-split-v7` and `dry-run-split-v7` read no decisions.
- Tests: SplitV7CliSpec `:484-573` covers a /6 manifest across 8 entry and flag variants (exit 1, the message, the out dir not created). `:575-590` covers usage errors (exit 1). `:157-178` covers FROZEN /7 with `evaluate`.

(2) Approval root
- Production root (`StratifiedSplit.scala:792-805`): derived from the code source location. It is the first ancestor holding `build.sbt`, and that directory must also hold `.git`, `CLAUDE.md` and `docs/agents.md` (`:758-786`, links not followed). `SplitV7Cli.productionRoot` (`:255-263`) also requires the working directory to be inside the root.
- `forTests` (`:812-829`) and `runForTests` (`SplitV7Cli.scala:279-285`) are `private[review]`, and no CLI path reaches them. `forTests` refuses `java.io.tmpdir` itself, anything not under it, and anything that holds or lies inside the production root.
- Verify compares `freeze.repositoryRootAnchor` with the anchor of the loaded record (`:1177-1178`), in both directions. The path is recorded but not compared (`:1180-1187`; StratifiedSplitSpec `:237-249`).
- Tests: StratifiedSplitSpec `:418-463`; SplitV7CliSpec `:594-648`. No leftover fake root exists under `modules/entity-resolution/target/` (listed).

(3) Approval line
- Lines are split on LF. A line counts only if it starts with `APPROVED dry-run manifestSha256:` and fully matches `APPROVED dry-run manifestSha256: ([0-9a-f]{64})\s*` (`StratifiedSplit.scala:686-727`).
- A prefixed line in any other form, or one naming another hash, refuses the record. An indented, quoted or prose occurrence is not an approval.
- Freeze checks the line (`SplitV7Cli.scala:510-517`), and verify checks it again (`:1172-1174`).
- Tests (StratifiedSplitSpec `:348-414`) cover 7 prose forms, a wrong hash, a second line, 5 malformed lines, 5 accepted forms including CRLF, and a copy of line 5 of the human's record.
- Read-only check of the record: line 5 is the only line that starts with the prefix. `FreezeRule` is defined after `ApprovalLinePrefix` (`:68`, `:645`), so the `null` bug is fixed.

(4) Migration
- I compared every removed and added `test(` line in `git diff modules/entity-resolution/src/test` and read the EvaluationSpec, HeldOutRefusalSpec, Round12, Round15, CandidateRecallToolSpec and RepairRound2 diffs.
- No rule was dropped to hide a defect. Retired legitimately, because the thing they tested is gone:
  - the `--allow-invalid-held-out` exit-3 diagnostic (replaced by "INVALID everywhere" at library level, plus a test that the flag is a usage error on evaluate-held-out);
  - the candidate-recall command's out-dir, `reportPath` and idempotence checks;
  - `--sensitivity-partition`.
- Weaker in kind but acceptable:
  - F5 (EvaluationSpec `:235-289`) moves the guarded pairs into HELD_OUT in the test's library `Inputs` only, never in a manifest. It has a control without the move that shows 0, and the committed queue has no guarded decision (`:202-206`).
  - Round12 B9 deep nesting changed from exit 1 to 2. Both write nothing.
  - Round15's boolean-flag test became a `CliArgs` unit test.
  - The R9-4 "batch matches" case cannot occur on /7.
- The rules now live in a library that no command calls (finding 5).

Real-run evidence I read: `modules/entity-resolution/target/p13b-a3a/test-run-final.log` ends `[info] Passed: Total 773, Failed 0, Errors 0, Passed 772, Skipped 1` and `[success] Total time: 298 s ... 8:24:40 PM`. The last source edit was at 20:19:34 (`ls -lT`), before that run started at about 20:19:42. `check-split-anchored.log` shows exit 0 with the record loaded.

No freeze and no metric: `docs/agent-runs/phase-13b/verification/` holds only the dry-run json and md, the dry-run log and three sbt-check logs. There is no `split-manifest-v7.json`, `resolve-v7` or `held-out-v7`. Under `modules/entity-resolution/target/` there is no frozen manifest or held-out report, only dry-run directories and logs.

FINDINGS (most severe first)

1. MEDIUM, a decision for the human: when the single held-out evaluation happens (orchestrator steps 3-4).
   - Steps 3-4 evaluate HELD_OUT right after the freeze, with `--adjudicator none` and the shipped `*-policy-2.json` (UNCALIBRATED; `drafts/preparation.md` baseline row "Thresholds").
   - Part B adds Claude Haiku ER adjudication, and later phases may calibrate on CALIBRATION.
   - Failure scenario: the held-out figures and per-pair outcomes are seen now. Calibration, threshold or prompt work follows, and the held-out set is evaluated again for the final report. That is a second, informed look, which goes against the intent of professor condition 3 ("independent estimate") even if HELD_OUT is never an input to tuning.
   - The plan the human accepted (preparation.md P13B-A3) does say "freeze; held-out evaluation". So this is not a defect, but the human should choose knowingly. Either:
     - (a) run step 4 now and label it the pre-calibration baseline (rules only, adjudicator none, UNCALIBRATED), with a written rule that the final figure comes from one later run of a configuration fixed from CALIBRATION only; or
     - (b) run only steps 1-2 now (freeze and check) and run steps 3-4 once, for the final configuration.
   - Owner: the human; the orchestrator records the choice.

2. LOW, residual: the production anchor can be shadowed (`StratifiedSplit.scala:758-805`, `SplitV7Cli.scala:255-263`).
   - The anchor is the FIRST ancestor of the code location that holds `build.sbt`. The classes live in `modules/entity-resolution/target/scala-3.3.9/classes`.
   - Failure scenario (by code reading, not run): an agent uses Bash to write `build.sbt`, `.git`, `CLAUDE.md`, `docs/agents.md` and a same-named record under `modules/entity-resolution/target/` (gitignored, below the evidence guard's `^docs/` anchor). It then runs sbt with `set entityResolution / run / fork := true` and `run / baseDirectory := file("modules/entity-resolution/target")`, or a copied classpath started from that directory.
   - Freeze and evaluate-held-out then succeed with anchor `production` against the fake record, so held-out metrics are computed.
   - What still holds: the recorded `approvalRecordSha256` would not be `439596a8…`, so `check-split-v7` from the real root refuses that manifest. `repositoryRoot` shows the fake path.
   - This narrows round-2 finding 2 (markers plus a launch override are now needed) but does not close it.
   - Condition D: before step 4 the orchestrator confirms that freeze line 4 reads `repository root <the repo root> (anchor: production)` and that the frozen manifest's `freeze.approvalRecordSha256` is `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`.
   - Optional hardening (entity-resolution-engineer): take the OUTERMOST ancestor that holds the markers, or record the code location relative to the root (expected `modules/entity-resolution/target/scala-3.3.9/classes`; a shadow root gives `scala-3.3.9/classes`).

3. LOW: two roots in one command (`SplitV7Cli.scala:163-173`, `:215`, `:855`).
   - `root` still comes from the working directory (`ReviewCli.findRepoRoot`). It is used for recorded paths, the review-queue output check and resolving paths in the provenance chain, while the approval record uses the anchored root.
   - The two differ only if a nested `build.sbt` sits on the working-directory path. No effect today.
   - Option: use the anchored root everywhere. Check first that the dry-run bytes cannot change (they cannot while the two roots are equal).
   - Owner: entity-resolution-engineer.

4. LOW: evaluate-held-out drops ambiguous joins silently (`SplitV7Cli.scala:910-911`).
   - A pair with two decisions, or with a decision of the wrong task, becomes `outcome = None` and is counted under `noDecision`, with no warning or count. The B12 ambiguous-join warning now exists only in the library (Round12ReviewSpec B12).
   - This is P13B-A1 behaviour, and the implementer lists it as a capability gap.
   - For the real run: before step 4, the orchestrator should check that the resolver run has no duplicate `provenance.sourceRecordId` in `decisions/**/decisions.jsonl`, or entity-resolution-engineer adds a count to the report later.

5. INFO: coverage moved to an unused library.
   - The per-path, guard-breakout, FP/FN, abstain, candidate-generation and sensitivity rules are now proved only on `EvaluationTool` and `CandidateRecallTool`, which no command calls. They no longer protect any production report.
   - On the committed queue no guard fires (EvaluationSpec `:202-206`), so the real held-out report loses nothing on that point.

6. INFO, answer to implementer RISK 5: recording the absolute path is not needed for verification. A username-free record suffices.
   - Verify ignores `repositoryRoot` (`StratifiedSplit.scala:1105-1107`; StratifiedSplitSpec `:245-249`); only the anchor kind is checked.
   - The path's only value is the audit in finding 2, and a username-free form gives that too:
     - the code location relative to the root (finding 2); or
     - a home-relative path (`~/Downloads/cs441/ScholarChain`); or
     - the anchor kind only, plus the existing `approvalRecordSha256`. A fake-root freeze can only verify in production with a byte-identical copy of the human's record, and that is equivalent to a real freeze.
   - Fact for the human: committed evidence already holds the absolute path. `git show HEAD:docs/agent-runs/phase-13/verification/p13-wo-04d/05-sbt-check.log | grep -c /Users/ktran` returns 80. So this would not be a new kind of exposure.
   - If the human wants a change, it must be made before step 1 (Condition C). It does not touch the dry-run bytes.
   - Owner: the human decides; entity-resolution-engineer implements if chosen.

7. INFO: resolver output in committed evidence.
   - Step 3 writes `docs/agent-runs/phase-13b/verification/resolve-v7/run-*/decisions/**`, which holds per-pair scores for every queue pair, including the 114 HELD_OUT pairs. Together with the committed labels this makes the manual join of round-2 finding 6 trivial.
   - Option: write the run under gitignored `modules/entity-resolution/target/` and commit only its `manifest.json` plus sha256 values.
   - Owner: the human decides.

8. INFO: the retired stubs can hang (`EvaluateCli.scala:168-174`, `CandidateRecallTool.run`).
   - They `Files.readString` any `--split-manifest` path with no size cap, so a FIFO or a huge file hangs or exhausts memory. Nothing is written either way.
   - Option: skip non-regular files or cap the read.

9. INFO: stale wording.
   - `Split.scala:79-80` says the record "must name the dry run's manifestSha256"; it now needs the fixed line.
   - Line 7 of the human's record still describes the old "text contains this hash" rule. It is the human's file and harmless (it is not an approval line); any edit must come before the freeze.

ORCHESTRATOR COMMANDS (item 5)
The flags in steps 1-4 match `SplitV7Cli.Required` and the `ResolveCli` parser. The freeze inputs are the ones the dry run of record used. The commands are correct. To make the sequence complete:
- (a) Precondition: `shasum -a 256` of the record, the dry-run json, the queue, the labels and the rule-2 labels, plus `git status`.
- (b) Make step 2 (`check-split-v7` with `--approval-record`) mandatory.
- (c) Condition D checks.
- (d) Capture stdout and stderr of every step into `verification/*.log` with sha256 values (provenance).
- (e) Record the resolver `manifestSha256` and the counter lines.
- (f) Run step 4 only after the finding 1 decision, and never again after a policy, prompt or threshold change without a new human record.
- (g) Settle finding 7 before step 3.
Nothing in steps 1-2 computes a metric. Steps 3-4 do, and finding 1 is about when they run.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (each exit 0 unless noted):
- `git status --short`
- `git diff --stat`
- `ls -la` on `phase-13b/verification`, `phase-13b`, `phase-13b/reviews`
- `wc -l <files>`: BLOCKED (see RISKS)
- `git diff` of ReviewCli.scala, Evaluation.scala, CandidateRecallTool.scala, Split.scala + TestSupport.scala, Round12ReviewSpec, Round15ReviewSpec, CandidateRecallToolSpec, RepairRound2ReviewSpec
- `ls -R` of the module main sources
- `git show HEAD:…/eval/Eval.scala | grep -n -e …`
- `git show HEAD:…/run/ResolveCli.scala | grep -n -e … -e "\"--"`: BLOCKED (backslash)
- the same with `-e "case \""`: BLOCKED (backslash)
- `git show HEAD:…/ResolveCli.scala | grep -n -i -e …`
- `git show HEAD:…/ReviewCli.scala | grep -n -e …`
- `git diff HEAD --stat -- modules/entity-resolution/build.sbt build.sbt project`
- `git show HEAD:…/Bindings.scala | grep -n -i -e …`
- `ls` of module resources and the module dir
- `git show HEAD:build.sbt | grep -n -i -e …`
- `ls -R …/resources/policy`
- `ls -la` of drafts and work-orders
- `git diff modules/entity-resolution/src/test | grep -n -e … test( lines`
- `git diff modules/entity-resolution/README.md | grep -n -i -e …`
- `git log --oneline -3 --stat -- docs/agent-runs/phase-13`
- `git show HEAD:…/p13-wo-04d/05-sbt-check.log | grep -c /Users/ktran` (80)
- `ls -la` of the module `target`, `target/p13b-a3a-dry-run`, `target/p13b-a3a` and the final log
- `ls -lT` of source files and logs
- `git show HEAD:…/ResolveCli.scala` (full)
Read-tool reads: the work order; the implementer report; `human-gate-er-split-v7.md` (read-only); the round-2 and round-3 reviews; `human-gate-professor-approval-2026-11-17.md`; run-status.md; preparation.md; EvaluateCli.scala; SplitV7Cli.scala; StratifiedSplit.scala `:1-120` and `:640-1199`; HeldOutReport.scala; V7TestFixtures, SplitV7CliSpec, StratifiedSplitSpec `:230-510`, EvaluationSpec, HeldOutRefusalSpec; `check-split-anchored.log`; `test-run-final.log` (head and tail).
TEST RESULTS: not run; the reviewer may not run sbt (law 14). Evidence read: `modules/entity-resolution/target/p13b-a3a/test-run-final.log`, `Passed: Total 773, Failed 0, Errors 0, Passed 772, Skipped 1`, `[success] Total time: 298 s`. Fail-before results are claimed by the author; I did not reproduce them.
VALIDATION RESULTS:
- Code reading of every retired, anchor, approval-line and held-out path.
- Migration diffs checked test by test.
- Record line 5 is the only approval line.
- No frozen manifest or held-out output exists anywhere listed.
- No source file is newer than the final test run.
- Changes are confined to `modules/entity-resolution/**` (the `tests/adversarial` diff is TEST-01 / A3b, out of scope).
ASSUMPTIONS:
1. Dry-run byte identity (`2b2549bc…`, `3641fa32…`) and record sha `439596a8…` rest on the orchestrator's `shasum`; my allowlist cannot hash.
2. I assume the guard's `EVIDENCE_RE` and `CONST_RE` anchoring is as in round 2. Finding 2's Bash route does not depend on it (Known gap 1A).
3. sbt `run` is not forked by default (only `Test / fork := true` in build.sbt:79), so `runMain` runs with the repository root as the working directory, consistent with `check-split-anchored.log`.
RISKS: three hook blocks, verbatim:
- `wc -l …`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: wc -l … Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. Instead: Report the needed command as BLOCKED-ON EVIDENCE."
- `git show HEAD:…/ResolveCli.scala | grep … -e "\"--"` and the `-e "case \""` variant: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things."
I used the Read tool and plain forms instead. Content risks are in findings 1, 2 and 7.
MANUAL ACTION REQUIRED:
- The human decides finding 1 (baseline now, or one final evaluation later) before step 4.
- The human decides RISK 5 (finding 6) before step 1.
- The human decides finding 7 (commit the full resolver run or only its manifest) before step 3.
- Any edit to `human-gate-er-split-v7.md` must happen before the freeze.
BLOCKED-ON OWNER: none required. Optional: entity-resolution-engineer for findings 2 (hardening), 3, 4, 8 and 9, and finding 6 if the human chooses a username-free record.
BLOCKED-ON EVIDENCE: the orchestrator's full `sbt check` after P13B-A3b, with real output (the final `[success]`, per-project totals, `==> X` count) (Condition A). Independent sha256 values of the dry-run files and the record (I rely on the orchestrator's).
NEXT GATE: P13B-A3b (test-engineer) and its review, then the orchestrator's green `sbt check`. Then the human's decisions on findings 1, 6 and 7. Then freeze steps 1-2 with the Condition D checks, then steps 3-4 as decided, then P13B-A4 review and the Part A human gate.
