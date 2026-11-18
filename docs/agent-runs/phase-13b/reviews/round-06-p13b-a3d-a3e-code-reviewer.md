# Review round 6, P13B-A3d and P13B-A3e (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 6 of Phase 13b Part A: test-engineer P13B-A3d (`tests/adversarial/.../erpipeline/`) and entity-resolution-engineer P13B-A3e (`modules/entity-resolution/**`). Verify the round 5a and 5b fixes, look for new defects and weakened tests, check that the DRY_RUN printout and the freeze use the same values, judge the measured line as a basis for Condition D, check the freeze and post-freeze commands with their expected output, and confirm no freeze and no held-out metric.

VERDICT: APPROVE WITH CONDITIONS
- **Condition A (blocking):** the orchestrator's full `sbt check` must finish green, with real output. It started at 22:20:24, after the last source edit (22:09:27), so it covers the final tree. At 22:24 the file was 48 KB and still at the core tests; earlier full runs reached about 530 KB.
- **Condition B (blocking, before the freeze):** finding 1. Tighten Condition D(5) to compare the whole post-freeze check line, not just exit 0 and FROZEN.
- **Condition C (human, at the Part A gate):** accept or reject the shadow-root residual (round 5b finding 2) and the earlier sandbox-disabled A3b runs (round 5a finding 8).

**Bottom line**
- Every claimed fix is verified.
- No test was weakened.
- The DRY_RUN printout and the freeze use the same values from the same code.
- The measured line is a sound basis for Condition D as a "launched the same way" check. It does not help against a constructed shadow root (finding 2 residual).
- The freeze and post-freeze commands and their expected lines match the code.
- Nothing is frozen and no held-out metric was computed.

**Round 5a findings (A3d)**
1. VERIFIED FIXED. `ErpRound15EvaluationSpec.scala:1487-1494` passes `f("codeLocationRelativeToRoot")` as the 5th argument of `frozenFromDryRun`, which matches the signature at `StratifiedSplit.scala:655-662`.
   - New test (:1522-1554) walks every JSON key and finds no `repositoryRoot`. Positive control: the same walk finds `repositoryRootAnchor` and `codeLocationRelativeToRoot`.
   - It checks the TEST-ONLY anchor and code location, and that no form of the approval-root path appears.
   - Positive control for the path search: the fixture's own temp root is found, because inputs outside the root are recorded absolute.
   - `assertHeldOutCommandReport` (`ErpRound11BindingSpec.scala:226-231`) asserts `inputs` has no `repositoryRoot`.
2. VERIFIED FIXED. `ErpRound11BindingSpec.scala:1024-1079`: inputs record batch X, and each of the 6 parsable variants Y≠X gets:
   - `assertNotEquals(sha(y), xSha)`;
   - INVALID with "is not the batch the split was frozen with", naming both sha256 values;
   - the Unbound reason absent, INVALID file names, `suppliedBatchManifestMatches=false`, `recordedBatchManifestSha256=X`, and the gate failed.
   - Control: X itself is VALID.
   - It matches the module text at `Bindings.scala:178-181`. The older unbound-/7 test (:967-1018) is unchanged.
3. Resolved, no conflict. An empty `--approval-record` is still exit 1 (`Round15:884-889`). An empty `--run-dir` is exit 2 and the message is now checked (:878-879), which is a tightening.
4. VERIFIED FIXED (comment only): `ErpReviewToolsSpec.scala:294-297`.
5. VERIFIED FIXED: `Round15:479-486`. The same `contains("batchManifest")` search finds the key in a batch-bearing library report.
6. VERIFIED FIXED: `Round15:1448-1451` asserts `!cr.wrote`.
- Item 1 of the order: `ErpV7Kit.scala:38` reads `HeldOutReport.Version`, and `Round11:220` pins the literal `er-held-out-report/2`, so a silent version change is still caught.

**Round 5b findings (A3e)**
1. VERIFIED FIXED (module side).
   - Freeze line 4 (`SplitV7Cli.scala:581`) and the DRY_RUN check's last line (:498) both call `codeLocationLine(rec)` (:476-477).
   - Both take `rootAnchor` and `codeLocation` from `approval(o, ctx)` → `ApprovalRecord.load(productionRoot, …)`. Its fields are copied from `ApprovalRoot.production`, a lazy val built by `productionAnchorOf` from the code source (`StratifiedSplit.scala:868-881, 994-995`).
   - `frozenFromDryRun` writes those two arguments unchanged (:674-675).
   - So the printout and the recorded values come from the same function and the same object.
   - The verbatim output in the report matches the templates at :497 and :477 character for character.
   - Docs corrected: README diff lines 36-44 and 145-147, `StratifiedSplit.scala:754-771` and the `BgCopyOff` doc (:788-795).
   - Fail-before is real: `target/p13b-a3e/fail-before.log` shows 2 of 3 failing at P13bA3eSpec:74 and :143.
   - Orchestrator side: Condition D is rewritten (`run-status.md:122`); see finding 1.
2. VERIFIED FIXED (wording): README diff lines 190-201 and `StratifiedSplit.scala:764-770` say plainly that a constructed shadow root with a relocated target is not closed. The residual itself remains for the human (Condition C).
3. Not in scope; unchanged, as the report says.
4. VERIFIED FIXED: `SplitV7Cli.scala:906-910`, exit 2. Tested in `P13bA3eSpec.scala:135-161`, with a working-directory listing before and after and a control. See finding 3 for a wording point.
5. VERIFIED FIXED: `SplitV7Cli.scala:55-63` and the README exit-code row. `P13bA3eSpec.scala:165-195` pins the flag as exit 2 (missing or valueless) and the file as exit 1 (missing file, or FROZEN check without the flag).
8. VERIFIED FIXED: commands 1-3 are written out in full in the A3e report.

**Commands and expected output (checked against the code)**
- Freeze flags equal `Required("freeze-split-v7")` (:129-136).
- Expected freeze lines match the code (:578-581):
  - line 1 is the root-relative `--out`;
  - line 2 is `sha256 <hex>  split-manifest-v7.json` (two spaces);
  - line 3 has the right format and values;
  - line 4 is `codeLocationLine`.
  - The format is confirmed by the TEST-ONLY freeze in fail-before.log:24-27.
- The expected post-freeze check line matches the FROZEN branch at :488-491. It is one line, because the extra lines print only for a DRY_RUN (:495).
- Production is not exercised by any test, but the A3e measurement shows that `ApprovalRecordPath` = `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` and that the version is `entity-work-grouped-split/7`.

**No freeze, no metric**
- `docs/agent-runs/phase-13b/verification/` holds only `dry-run-of-record.log`, four sbt-check files (one still being written) and the dry-run json (105355 bytes) and md (4528 bytes). There is no `split-manifest-v7.json`.
- `modules/entity-resolution/target/` holds only log and dry-run directories; there is no frozen manifest and no held-out report.
- The record `human-gate-er-split-v7.md` still has mtime 19:21.
- A3e touched real data only through the dry run and the one ordered `check-split-v7` (verification only).
- Every A3d and A3e test uses TEST-ONLY tmp fixtures.
- The one production-entry `evaluate-held-out` call (`ErpReviewToolsSpec:268-291`) refuses at the labels (`SplitV7Cli.scala:923`) before the record is loaded (:924). Its record path is a tmp path outside the root, which `load` refuses without reading.

**No test weakened**
- A3d: counts rose (Round11 85→87, Round15 94→95, ReviewTools 88). The one assertion change to an existing test is the `--run-dir` tightening. `hit.nonEmpty` sits in a new test.
- A3e: no existing spec file changed. The test-file mtimes are all ≤21:35 except the new `P13bA3eSpec.scala`, and the count went 783→786.

FINDINGS (most severe first)
1. **LOW: Condition D(5) is weaker than the evidence allows.** `docs/agent-runs/phase-13b/run-status.md:122`.
   - (5) asks only for exit 0 and status FROZEN.
   - Verify does not compare the recorded `codeLocationRelativeToRoot` with the verifying checkout's (README diff lines 178-180). The FROZEN check only prints both values ("code location X relative to the root; frozen with code location Y", `SplitV7Cli.scala:490`).
   - Failure scenario: the post-freeze check runs from a different layout (another jar name after a version bump, or a different launch). It exits 0 with FROZEN while X≠Y, and (5) passes.
   - Fix (orchestrator): (5) requires the full line to equal the A3e report's expected line verbatim, sha256 and both code locations included.
   - Also make these preconditions explicit:
     - no freeze or measurement while the background `sbt check` runs (one sbt at a time; that run rebuilds the module jar, and `target/scala-3.3.9` mtime is 22:20);
     - `pwd` is captured as the repository root;
     - the command line is exactly the report's, with no extra `set`.
2. **INFO: the measured line checks consistency, not authenticity.** It is the right basis for D(1), (3) and (4), because the same code yields the same value under the same launch. A constructed shadow root yields the same string (round 5b finding 2), so authenticity still rests on D(2) and D(4) (`approvalRecordSha256 = 439596a8…aad5`) and on D(5) run from the real root. Owner: human (Condition C).
3. **INFO: report wording.** The A3e report says the empty-`--out-dir` check sits "before the root, any input or the run directory is read". `--split-manifest` is read and parsed first (`SplitV7Cli.scala:884-885`). The code comment (:904-905) makes no such claim, and behaviour is fine. Owner: none needed.
4. **INFO: `--out-dir .` and `--run-dir .` still name the working directory** (the repository root in production). They are explicit values, not silent defaults, so they are not refused. Owner: entity-resolution-engineer, optional.
5. **INFO: the DRY_RUN printout does not check approval.** It says the record was "loaded" but does not check that the record approves this dry run (A3e Assumption 3). Do not read it as an approval check. Freeze enforces approval (`SplitV7Cli.scala:553-560`), and D(2) checks freeze line 3.
6. **INFO: the measurement predates the last edits.** It ran at 22:08:26, before the final scalafmt and doc edits (22:09:14-22:09:27). The printed text equals the current templates, and the value depends only on the jar path, so it stands. D(1) re-measures anyway.
7. **INFO: run directories are not hash-checked (older behaviour, surfaced by the A3d test).** `evaluate-held-out` accepts a run whose decision files were edited after the run: the ambiguous-join test at `ErpRound11BindingSpec.scala:480-499` relies on it. `loadRun` and `runManifestShape` (`Evaluation.scala:188-217`) check the run manifest's shape, schema and `labelsRead`, and :955-958 check the queue sha256. Nothing checks decision-file hashes. For the one-time held-out evaluation (H1), run integrity rests on the run directory not being edited (H3 commits only `manifest.json` and sha256 values). Owner: human or entity-resolution-engineer, before that later run.
8. **INFO: evidence ordering.**
   - A3d's run-2 (21:55:01) predates A3e.
   - A3e's adversarial rerun (`target/p13b-a3e/adversarial-erpipeline.log`: Passed 639, Failed 0, `[success]` 10:16:27 PM) and `entityResolution/test` (786, 0 failed, 1 skipped; it started about 22:09:35, after the 22:09:27 edits) cover the final module.
9. **INFO: minor doc gap.** The `SplitV7Cli.scala:55-58` header omits "an empty value" from the record-file problems; the README row includes it. Behaviour (exit 1) is pinned at `Round15:886-887`.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --short`: 0
- `ls -la …/phase-13b/verification` (3 times): 0
- `grep -n -e … SplitV7Cli.scala`: BLOCKED (see RISKS)
- `git diff --stat`: 0
- `git diff -- modules/entity-resolution/README.md`: 0 (output persisted and read)
- `git diff -U0 -- …/ErpRound15EvaluationSpec.scala | grep -n …`: 0
- `git diff -U0 -- …/ErpRound11BindingSpec.scala | grep -n …` (twice, once with `| head -60`): 0
- `ls -lT` on target/p13b-a3e, p13b-a3e-dry-run and p13b-a3e-dry-run-final: 0
- `ls -lTt` on the module main and test source dirs and the README: 0
- `ls -lTt` on the erpipeline test dir and tests/adversarial/target/p13b-a3d: 0
- `git diff --stat -- …/test-run-final.log`: 0 (empty; gitignored)
- `ls -la` on the module target/scala-3.3.9 and target: 0
- `ls -laR …/docs/agent-runs/phase-13b`: 0
- `git diff -U3 -- …/Evaluation.scala | grep -n …`: 0
- `git show HEAD:…/Evaluation.scala | grep -n …`: 0
- Read-tool reads:
  - the round 5a and 5b reviews, both work orders, both reports, and `run-status.md`;
  - `SplitV7Cli.scala` :1-618 and :860-958;
  - `StratifiedSplit.scala` :640-998;
  - `P13bA3eSpec.scala` (full) and `ErpV7Kit.scala` (full);
  - `ErpRound15EvaluationSpec.scala` :440-489, :855-899, :1430-1579;
  - `ErpRound11BindingSpec.scala` :205-284, :470-549, :905-1092;
  - `ErpReviewToolsSpec.scala` :262-311;
  - `Bindings.scala` :160-194 and `Evaluation.scala` :170-219;
  - logs: adversarial-erpipeline.log, fail-before.log, the head of test-run-final.log, and the head of p13b-a3-sbt-check.txt.
TEST RESULTS: not run; law 14 does not allow me to run sbt. Evidence read:
- `modules/entity-resolution/target/p13b-a3e/adversarial-erpipeline.log`: "[info] Passed: Total 639, Failed 0, Errors 0, Passed 639" and "[success] Total time: 72 s … 10:16:27 PM".
- `fail-before.log`: "[error] Failed: Total 3, Failed 2, Errors 0, Passed 1".
- The module total of 786 and A3d run-2 (639) are as reported; I read only the head of test-run-final.log.
- The full `sbt check` is in progress (it started 10:20:24 PM).
VALIDATION RESULTS:
- Same-function check for the DRY_RUN printout and freeze line 4: passed, by code reading.
- Expected freeze and check lines against the code templates: match.
- Ownership: the A3d edits are under `tests/**` and the A3e edits under `modules/entity-resolution/**` (mtimes and `git status`).
- No frozen manifest and no held-out report in any listed directory.
ASSUMPTIONS:
1. The dry-run sha256 values (`2b2549bc…`, `3641fa32…`) and the record sha256 (`439596a8…`) rest on the implementer's `cmp`/`shasum` and the orchestrator's; I cannot hash. The file sizes match the files of record.
2. A3d edits relative to the uncommitted A3b state are taken from the report's old → new list, the test counts and the current file text. Git cannot diff against an uncommitted intermediate state.
RISKS:
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -e "codeLocationLine" -e "out-dir is empty" -e "run-dir is empty" -e "not frozen" -e "def check" -e "rootAnchor" -e "codeLocation" /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner." This was my error (a bare grep). I did not retry it and used the Read tool instead.
- Content risks: finding 1 (D(5) too loose), finding 2 (the residual is only accepted, not closed), and finding 7 (run-directory integrity before the later held-out run).
MANUAL ACTION REQUIRED:
- The orchestrator tightens Condition D(5) and adds the preconditions in finding 1 before the freeze.
- The human decides on the shadow-root residual and the A3b sandbox-disabled runs at the Part A gate.
BLOCKED-ON OWNER:
- orchestrator: finding 1 (the Condition D text in `run-status.md`).
- entity-resolution-engineer, optional: findings 4 and 9; finding 7 before the held-out run.
BLOCKED-ON EVIDENCE: the full `sbt check` output in `docs/agent-runs/phase-13b/verification/p13b-a3-sbt-check.txt`, finished, with the per-project totals (entityResolution 786, adversarial including ErpRound11BindingSpec 87 and ErpRound15EvaluationSpec 95), 0 failed, no `==> X` lines, and the final `[success]` (Condition A).
NEXT GATE: green full `sbt check` (Condition A) → Condition D tightened (finding 1) → the orchestrator re-measures with D(1), then freezes and runs the post-freeze check under Condition D, with all output captured → Phase 13b Part A human gate (Condition C). No `evaluate-held-out` runs in Part A (H1).
