# Review round 5a, P13B-A3b (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 5a of P13B-A3b (test-engineer). Scope is only the migration of `tests/adversarial/.../erpipeline/` (ErpReviewToolsSpec, ErpRound11BindingSpec, ErpRound15EvaluationSpec modified; ErpV7Kit.scala new) onto `evaluate-held-out` and the library. Check five things: no rule's coverage dropped, the retired-command assertions, the positive controls, the module-independent counts, and the TEST-ONLY fixtures and scope. Also comment on the `dangerouslyDisableSandbox` use and flag any assertion that conflicts with P13B-A3c.

VERDICT: APPROVE WITH CONDITIONS
- Condition A (blocking): the orchestrator's full `sbt check` must finish green, with real output pasted. Run it after P13B-A3c lands, because finding 1 will break once A3c changes the freeze record.
- Condition B (blocking for the Part A gate, not for this diff): route finding 1 to test-engineer when A3c lands, and have entity-resolution-engineer list it in its A3c report (the A3c work order asks for that).
- Condition C (non-blocking): the finding 2 follow-up, after A3c item 6.

FINDINGS (most severe first)

1. MEDIUM: this test will break when P13B-A3c H2 lands. File: `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15EvaluationSpec.scala:1474-1481`.
   - `recomputedSplit` reads `f("repositoryRoot").str` from the frozen manifest's `freeze` block and passes it to `StratifiedSplit.frozenFromDryRun(..., root, anchor)`.
   - A3c item 1 removes `repositoryRoot` from `freeze` and replaces it with `codeLocationRelativeToRoot`. This will probably change the signature too.
   - Failure: a compile error, or a ujson `NoSuchElementException` in the tests "control: a /7 manifest recomputed with the design seed..." (:1487-1495) and "a /7 split recomputed for another seed..." (:1497-1511).
   - Nothing else in the four files reads `repositoryRoot`. `assertHeldOutCommandReport` (Round11) and the fixture sanity test read only `repositoryRootAnchor`, which A3c keeps.
   - Owner: test-engineer follow-up after A3c. entity-resolution-engineer reports it.

2. MEDIUM: the batch-mismatch rule lost its discriminating coverage. File: `ErpRound11BindingSpec.scala:853-935` (test "a batch manifest cannot be recorded in, or bound to, a /7 split...").
   - Old rule: the split recorded batch X, and each of seven variants Y≠X was refused with "is not the one the split was frozen with".
   - New test: the variants run against inputs that record no batch, so every parsable variant hits "records no batchManifestSha256". The exact recorded file would produce the same result, so the seven variants no longer test anything variant-specific.
   - The "recorded X, supplied Y" case is now asserted nowhere in `tests/**`. Yet the matching positive test (:828-851) builds exactly those `Inputs`, with a batch recorded on a hand-built `splitManifest`, where the mismatch would arise.
   - The implementer disclosed the module gap (RISK 4: `BatchBinding.problems` reports `suppliedBatchManifestMatches=false` but no INVALID reason) and chose not to pin it. A3c item 6 fixes the module side.
   - Failure scenario: the library accepts a different batch on inputs that record a batch (today's behaviour), and every adversarial test still passes.
   - Fix: after A3c item 6, add the negative case: recorded X as in :839-842, each parsable variant supplied, expect INVALID with the new mismatch reason. Owner: test-engineer.

3. LOW: two exit codes may conflict with A3c item 6 (`ErpRound15EvaluationSpec.scala`).
   - `--approval-record` that is empty, missing or a directory is pinned to exit 1 (:872-879, :1728-1730). A3c will make the documentation and the behaviour agree for an unreadable record. If it chooses exit 2, these lines break.
   - `--run-dir ""` is pinned to exit 2 with no message check (:863-871, and the matrix at :1714-1720). A3c will refuse it before any directory walk. If that becomes a refusal (exit 1), these lines break.
   - Owner: entity-resolution-engineer to list any change in the A3c report; test-engineer follows up.
   - Other A3c items I checked do not conflict:
     - Item 4 (retired stubs read `--split-manifest` only as a capped regular file): the specs pass only missing and empty paths to the stubs, never a directory or an oversize file.
     - Item 3 (ambiguous-join counts are added fields): the byte comparisons are run against run, which is still fine.
     - Item 2 (anchored root used for the review-queue check): the guard test's target is outside the TEST-ONLY root, so the full-path check still refuses it.

4. LOW: the control proves less than its comment says. File: `ErpReviewToolsSpec.scala:292-300`.
   - The comment says the refusal at :289-291 "is caused by the reviewer name in `labels` and by nothing else". The control changes two things at once: the entry point (production → TEST-ONLY) and the label file.
   - The pinned text "--labels: 2 rejected row(s)" already identifies which refusal fired, so coverage is fine. The comment overstates it.
   - Owner: test-engineer. Advisory.

5. LOW: one whole-text absence check has no positive control (the round-3 finding 1 pattern). File: `ErpRound15EvaluationSpec.scala:478`, `!ujson.write(j).contains("batchManifest")`.
   - Suggested control: the same search finds `recordedBatchManifestSha256` in a batch-bearing library evaluation report.
   - All CALIBRATION-id absence checks do have their control (`ErpV7Kit.scala:292-302`, applied to the evaluation report, the predictions and the recall report, valid and INVALID).
   - Owner: test-engineer. Advisory.

6. LOW: one retired call does not check "nothing written". File: `ErpRound15EvaluationSpec.scala:1438`.
   - `runRecall(split).map(x => (x.code, x.text))` discards the `wrote` flag, and `assertRetired` is called without `out`. The same pattern at :1187-1190 does check `wrote`.
   - Owner: test-engineer. Advisory.

7. INFO: how independent the round-3 finding 2 counts are.
   - The ReviewTools bucket check (`ErpReviewToolsSpec.scala:815-835`) is fully independent: it uses `MessageDigest` and the documented rule, checked per pair and in total.
   - The Round11 checks (`ErpRound11BindingSpec.scala:209-227, 394-421`) use `ErpV7Kit.decisiveIdsIn`/`idsIn`, which read the frozen manifest file, and `uniquelyDecided`, which reads the decision files on disk. They are independent of `EvaluationTool`, but not of the split writer.
   - `expectedHeldOutRows` ignores the module's task filter on decisions (`decision.filter(_.task == taskOf(l.task))`). That gives the same result for this fixture, where each pair has one task.
   - The pins stay as regression pins. Acceptable.

8. INFO: process facts on `dangerouslyDisableSandbox`.
   - Evidence: `tests/adversarial/target/p13b-a3b/run-1.log` ends at "done compiling" with no test output. That fits the implementer's account of the sandboxed run hanging (the forked test JVM never connected). The next five sbt runs used `dangerouslyDisableSandbox: true`.
   - It was not a hook or permission block, so law 7 (no workaround) was not engaged. The commands were the ones the work order lists, run one at a time in the foreground.
   - But the work order did not authorize running outside the sandbox, and the report does not say whether the human was prompted or approved. Running outside the sandbox widens the execution envelope; under the security escalation row it should be human-reviewed.
   - Recommendation: the human records acceptance at the Part A gate. Then either `factory-engineer` proposes a ratified sandbox setting for sbt forked tests (for example, loopback allowed), or future work orders say "stop and return BLOCKED-ON EVIDENCE" instead of disabling the sandbox.
   - Also outside the listed commands, and benign: `kill 14092` (its own sbt process), `jcmd`, `ps`, `pgrep` and `top`. The report gives one aggregate exit status for all its read commands, not one per command.

9. INFO: the tests ran against the module as it stood before A3c. `erpipeline-all.log` matches the report: Total 636, Failed 0; ErpReviewToolsSpec 88, ErpRound11BindingSpec 85, ErpRound15EvaluationSpec 94; `[success]` at 8:58:19 PM. `fmt-check.log` shows `[success]` at 8:58:39 PM. That run predates the concurrent A3c module edits, so it does not show the tests pass against the final module (Condition A).

WHAT I VERIFIED (code reading and diff)
- Scope: `git diff --stat -- tests` shows 3 files (+1441/-1206), and `git status` shows one untracked file under tests, `ErpV7Kit.scala`. The `modules/**` changes in the tree belong to A3a/A3c; git alone cannot attribute them to an order.
- No test deleted:
  - Every HEAD test name in Round15 has a successor; I compared them with `git show HEAD:` against the new file.
  - The counts add up: 88→88, 84→85 (one new retired-command test), and 82→94 (7 new policy-subset tests, plus 5 new wrong-typed fields: 6→11).
  - The Round11 diff shows renames and re-pointed legs, no removals except `sameExceptReportPath`. Dropping it is justified: the library records no `reportPath`, so whole reports are compared instead.
- Retired-command assertions are real:
  - `assertRetired` (`ErpV7Kit.scala:279-285`) checks exit code exactly 1, the text "<cmd>: REFUSED: <cmd> is retired", a mention of `evaluate-held-out`, and that the out path is absent.
  - Calls go through the production `ReviewCli.exec`, the TEST-ONLY `TestSupport.cli`/`evalCli`, and `EvaluateCli.exec` directly.
  - The strict-line variants also check the product path and the working-directory listing.
- TEST-ONLY fixtures:
  - `ErpKit.fakeRoot`, `V7TestFixtures.freezeFixture` and `approvalRoot` all use `Files.createTempDirectory`.
  - The kit passes its own queue to `freezeFixture`, so none of the lazy fixtures `V7TestFixtures.setup`, `full` or `runDir` is triggered. The committed queue and real labels are therefore not read; the only committed files read are the phase4-sample test resources.
  - The one production `evaluate-held-out` call (`ErpReviewToolsSpec.scala:268-291`) refuses at the labels (`SplitV7Cli.scala:861`) before `requiredApproval` (:862), and its `--approval-record` is a tmp path. So the human record is not loaded, by code reading.
  - No metric is computed on real held-out pairs.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --short`: 0
- `git diff --stat -- tests`: 0
- `git diff -- tests/.../ErpReviewToolsSpec.scala`: 0
- `git diff -- tests/.../ErpRound11BindingSpec.scala`: 0 (output persisted and read)
- `git show HEAD:tests/.../ErpRound15EvaluationSpec.scala | grep -n -A1 "test("`: 0
- `git diff -U9999 -- tests/.../ErpRound15EvaluationSpec.scala | grep -A1 "test("`: 0
- `git diff --no-color --stat HEAD -- modules/.../SplitV7Cli.scala`: 0 (no output; the file is untracked)
- `git diff --stat -- modules/.../EvaluateCli.scala`: 0
- `git diff -U99999 -- modules/.../Evaluation.scala | grep -n -i -e "now" -e "generatedAt" -e "Instant"`: 0
- `ls /Users/ktran/Downloads/cs441/ScholarChain/docs/agent-runs/phase-13b/reviews/`: 0
- `ls -la /Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-a3b/`: 0
- Six commands were blocked (see RISKS).
- Read-tool reads:
  - the work orders P13B-A3b and P13B-A3c, the A3b report and the round-3 review;
  - `ErpV7Kit.scala`, `ErpKit.scala`, the current Round15 spec, and parts of the ReviewTools and Round11 specs;
  - `V7TestFixtures.scala`, `SplitV7Cli.scala`, `HeldOutReport.scala`, part of `EvaluateCli.scala` and part of `StratifiedSplit.scala`;
  - the logs `erpipeline-all.log`, `fmt-check.log` and `run-1.log`.
TEST RESULTS: not run; the reviewer may not run sbt (law 14). Implementer evidence, read from `/Users/ktran/Downloads/cs441/ScholarChain/tests/adversarial/target/p13b-a3b/erpipeline-all.log`: `[info] Passed: Total 636, Failed 0, Errors 0, Passed 636` and `[success] Total time: 72 s`. That run predates the A3c changes.
VALIDATION RESULTS: code reading only. Diff scope confirmed as tests/** for this order. Test-name successor mapping and counts are consistent with the report.
ASSUMPTIONS:
1. `StratifiedSplit.ApprovalRoot.production` resolves markers from the code location and does not read the record. I did not read its body in full.
2. A3c will remove `freeze.repositoryRoot`, as its work order item 1 states.
RISKS: hook blocks, verbatim.
- `grep -n "def \|tmpdir\|createTemp\|human-gate\|approval" .../V7TestFixtures.scala` and `grep -n "def fakeRoot\|def write\|def captured\|createTemp" -A6 .../ErpKit.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things."
- `grep -n -A1 "test(" .../ErpRound15EvaluationSpec.scala`: "BLOCKED ... What: command not on the code-reviewer read-only allowlist ... Instead: Report the needed command as BLOCKED-ON EVIDENCE."
- `git diff -- .../EvaluateCli.scala | grep -n "retired\|split-manifest\|..."`: the same "compound, substituting, redirecting, or escaping" block.
- `git diff -- .../EvaluateCli.scala | grep -n -E "retired|split-manifest|REFUSED|def exec|readString"`: "BLOCKED ... What: piped command not allowed for code-reviewer: split-manifest Why: Pipes are limited to read-only filters."
- `git diff --no-index --stat /dev/null /dev/null`: "BLOCKED ... What: git option that writes files, runs external programs, or reads outside the repository". This was my error: law 14 forbids `--no-index`, and I should not have issued it. I did not retry it.
- I did not try to get around any block; I used the Read tool for those files instead.
MANUAL ACTION REQUIRED: the human records acceptance (or not) of the implementer's sandbox-disabled sbt runs at the Part A gate (finding 8).
BLOCKED-ON OWNER:
- test-engineer: findings 1 and 2 after A3c; findings 4-6 optional.
- entity-resolution-engineer: list findings 1 and 3 in the A3c report.
- factory-engineer, optional: a ratified sandbox rule for sbt forked tests (finding 8).
BLOCKED-ON EVIDENCE: the orchestrator's full `sbt check` output after A3c lands, with the adversarial ErpReviewToolsSpec, ErpRound11BindingSpec and ErpRound15EvaluationSpec finished lines and the final `[success]`.
NEXT GATE: A3c review, then the test-engineer follow-up for findings 1-2, then the orchestrator's full `sbt check` with real output, then the Phase 13b Part A human gate.
