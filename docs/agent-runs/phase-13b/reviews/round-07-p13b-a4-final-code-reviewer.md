# Review P13B-A4 (final Part A review), code-reviewer

Saved verbatim by the orchestrator on 2026-11-18 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Final review P13B-A4 of Phase 13b Part A. (1) Check the orchestrator's freeze of record against round 6 Condition D and the round 5b conditions: every check passed, the frozen assignments equal the approved dry run, no absolute path and no `repositoryRoot`, `sbt check` started after the last source edit, and no held-out metric or resolver run (H1). (2) Review Part A as a whole: decisions D-A to D-E and H1 to H3 implemented as recorded, open findings from rounds 1 to 6, the provenance chain, ownership boundaries, and the residual risks the human must accept at the gate.

VERDICT: APPROVE WITH CONDITIONS

The freeze is sound. Every Condition D check is shown passing, in the logs or in the frozen manifest I read. No finding touches the frozen split or the code. The conditions concern evidence hygiene and one human decision that the held-out report format does not yet carry.
- **Condition A (orchestrator, before the gate):** fix findings 2 and 3 in `run-status.md`. Record full sha256 values in place of the truncated ones, and update the stale Steps table.
- **Condition B (human, at the gate):** decide on finding 1, then accept or reject the consolidated residual list below. That list includes round 6 Condition C (the shadow root, and the A3b runs with the sandbox disabled).

**Part (1): the freeze evidence**
- **Ordering.**
  - Last source edit: `SplitV7Cli.scala`, `StratifiedSplit.scala` and `P13bA3eSpec.scala` at 22:09:27; README at 22:09:14; adversarial specs no later than 21:53:42 (`ls -lT`).
  - `p13b-a3-sbt-check.txt` line 6 is the first completion at 10:20:24 PM. The run ends at line 2636, `[success] Total time: 1470 s ... 10:44:56 PM`, then `VersionLedgerSpec` 93 and `exit 0` (line 2651).
  - Totals: 933 + 47 + 786 (1 skipped) + 319 + 209 + 101 + 145 + 299 + 1284 + 93 = 4,216, with 0 failed (lines 2627-2643).
  - The three freeze steps follow one after another: completions at 10:45:21, 10:45:38 and 10:46:02 PM. None overlaps the check.
  - The module jar has mtime 22:15:02, so it was built after the last source edit and before the check. The code that froze the split is the final code.
- **D(1).** `freeze-step0-premeasure.log:14` is the expected line exactly, and the log ends `exit 0`.
- **D(2).** `freeze-step1-freeze.log:14` names record `439596a8…aad5`, dry-run file `2b2549bc…b7a4fa` and approved `aa49b8fd…19872`.
- **D(3).** Freeze line 4 (`:15`) is character-for-character the D(1) line.
- **D(4), read directly from `split-manifest-v7.json:6-14`.**
  - `status` is FROZEN, and `approvalRecordSha256` is `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`.
  - The anchor is `production`, and `codeLocationRelativeToRoot` is the measured jar path.
  - `freeze` has no `repositoryRoot`. Every recorded path is relative: `approvalRecordPath` and `inputs.*.path` (`:30-45`).
- **D(5).** `freeze-step2-check.log:12` equals the expected line in `run-status.md:122` exactly, and the log ends `exit 0`.
- **Assignments equal the approved dry run.**
  - By construction: freeze requires the dry-run file bytes to be the regenerated dry run. It records that file's sha `2b2549bc…`, which is the sha the human's record lists (record line 11). `check-split-v7` on a FROZEN manifest regenerates and compares the whole body and the `freeze` object (round 1 checks; round 2 item 1). D(5) passed.
  - By reading:
    - Lines 1-350 of both files match, apart from `status`, `statusNote` and the 9-line `freeze` block: counts 169/114, strata 64/6/24/11/9, leak-free 77 (57/20), the 15 shared keys and the divided component 143/41.
    - Spot checks of assignments at frozen `:2641-2740` against dry-run `:2632-2731`, and at `:3260-3299` against `:3251-3290`, are identical at a constant +9 line offset. Total lines are 3302 against 3293.
    - Only `manifestSha256` differs (`bcba7157…` against `aa49b8fd…`), as expected for a self-hash over the added `freeze` block.
  - The orchestrator's `jq -cS '.assignments'` hash equality (`60ce79a8…`) is consistent with this. I cannot hash.
- **No absolute path in the manifest.** Every field is either regenerated and compared by the FROZEN verify, or is the relative `freeze` block. D(5) passing therefore excludes any extra field. The orchestrator's "no `/Users/`" check agrees.
- **H1.**
  - `verification/` holds only the files listed in the work order. There is no `resolve-v7` or held-out output.
  - `modules/entity-resolution/target/` has no directory newer than `p13b-a3e*` (22:15), and its mtime is 22:23:45.
  - Root `target/` changed at 22:46:02 only in `bg-jobs`, `global-logging` and `task-temp-directory` (sbt runtime).
  - No `evaluate-held-out` and no resolver run.

**Part (2): Part A as a whole**
- **Decisions.**
  - D-A: approved, and the freeze is done.
  - D-B (a): only partly carried into the report format; see finding 1.
  - D-C (b): implemented more broadly than recorded. Both commands refuse every manifest, and `/7` goes only through `evaluate-held-out`. The human chose "Keep (b)" knowing the impact (`run-status.md:102`).
  - D-D: round 2 findings 2, 3 and 5, and round 3 findings 1 and 2, are fixed. This was verified in rounds 4, 5a and 6.
  - D-E: deferred, and no correction exists.
  - H1: held. H2: the manifest records `codeLocationRelativeToRoot` and no `repositoryRoot`. H3: no resolver run yet, and `modules/entity-resolution/target/` is gitignored.
- **Open findings from rounds 1-6.** All blocking findings are fixed. The optional or forward-looking ones that are not fixed are in the residual list below. The only gap I found is finding 1, which is not listed for the human anywhere.
- **Provenance.**
  - There are 8 work orders, 8 agent reports and 7 reviews (rounds 1, 2, 3, 4, 5a, 5b, 6), which together cover A1, REPAIR-01, TEST-01 and A3a-A3e.
  - There are four sbt-check logs, the dry-run log, three freeze logs and the frozen manifest, with its full sha256 in the log and in `run-status`.
  - Gaps are in finding 2.
- **Ownership.** `git status --short --ignored` shows tracked or untracked changes only under `modules/entity-resolution/**`, `tests/adversarial/.../erpipeline/**` and `docs/agent-runs/phase-13b/`. Everything else is ignored build output plus `.claude/.last-test-run` (written by the gate hook). Nothing under `.claude/`, `project/`, `build.sbt` or another module has changed.

FINDINGS (most severe first)
1. **MEDIUM: D-B (a) is not carried into the held-out report format.** Owner: the human decides, and entity-resolution-engineer implements before the one later held-out run. The final-report wording belongs to documentation-engineer. This does not block Part A, because no held-out run happens in Part A (H1).
   - The record (`human-gate-er-split-v7.md:29`) says: "Hard-negative and other negative results are reported on all held-out pairs, with the caveat that every held-out identity hard negative shares a name or work key with calibration pairs; the leak-free subset measures matches only."
   - `HeldOutReport.scala` builds cells per task × partition only (`:162-176`). `Row` has no source or stratum field (`:69-80`). So identity HELD_OUT NON_MATCH lumps 6 negatives from the 200-pair batch with the 24 rule-2 hard negatives, and no hard-negative result can be separated.
   - The limitations text (`:278-285`) and the module README diff carry no such caveat. A grep of the README diff for "hard neg" or "negative" finds only line 209, which is about the divided component.
   - Failure scenario: the one held-out run produces an identity TN/FP figure that silently includes the leaky hard negatives, with no stated caveat. That goes against the human's recorded condition for accepting the leak.
   - Options: (a) add per-source cells (rule-2 hard negative against 200-batch) and the fixed caveat sentence in a new report version `/3`; or (b) the human states that per-task cells plus a caveat in the final write-up satisfy D-B (a).
2. **LOW: Condition D(6) evidence is partly narrated and the hashes are truncated.** Owner: orchestrator (`run-status.md:125-131`).
   - The three freeze-log sha256 values (`7c33d906…f5`, `32dc1bbd…dd`, `1761e40a…29`), the assignments canonical hash (`60ce79a8…26cf4`) and the earlier sbt logs (`6fa7014d…f854`, `83c1c755…5ff8`) are shown truncated.
   - The precondition outputs (`pgrep`, `pwd` and `git rev-parse`, the six re-hashes) and the D(4) `jq` outputs exist only as prose, not as captured files.
   - The exact outer `sbt -batch "set …" "…runMain …"` line is not captured. Each log does show `Defining ThisBuild / bgCopyClasspath` and the echoed program arguments, so the launch form can be reconstructed and matches the A3e commands.
   - Fix: write the full sha256 values into `run-status.md`, or into a sums file under `verification/`, before the gate.
3. **LOW: the status page is stale.** Owner: orchestrator. `run-status.md:43-45` still says P13B-A2 "pending", A3 "not started" and A4 "not started", which contradicts the log (`:95-133`). `:134` keeps superseded "Next" text. The human reads this page at the gate.
4. **INFO: the split approval record is now immutable.** `human-gate-er-split-v7.md` is pinned by `freeze.approvalRecordSha256`. Any edit makes `check-split-v7` refuse the frozen manifest, including deleting the leftover "How to make this your record" section (lines 46-54). The human must leave it byte-identical. The professor record (lines 53-61) is not pinned by the freeze and can still be cleaned up, but its baseline sha256 in `run-status.md:17` would then be stale.
5. **INFO: absolute local paths in the evidence to be committed.** The freeze logs (lines 3, 5 and 10 of each) and the sbt-check logs contain the absolute repository path, which includes the account name. H2 covered the manifest and report only, and HEAD already carries the same pattern (round 4 finding 6). The human accepts this, or redacts before the commit. Redacting changes the recorded hashes.
6. **INFO: the check of record predates the freeze.** The freeze added only a data file under `docs/`. Per rounds 4-6, every test uses TEST-ONLY temporary fixtures, and `ApprovalRoot.production` is exercised only by the freeze and check runs themselves (round 6). I did not confirm by search that no test reads the real `verification/` path, because my allowlist cannot grep untracked files.
7. **INFO: harmless directory touch.** The `scala-3.3.9` directory mtime is 22:45:59, during the step-2 launch, but the jar itself was not rewritten (mtime 22:15:02).

CONSOLIDATED RESIDUAL RISKS FOR THE HUMAN AT THE PART A GATE
1. Finding 1: D-B (a) caveat and hard-negative separation are missing from the report format. Decide before the held-out run.
2. 0 of the 24 held-out identity hard negatives are leak-free. The leak-free identity cell is 56 MATCH and 1 NON_MATCH, so it cannot measure false-positive behaviour (accepted under D-B (a); round 1 RISK 1).
3. The split search is a heuristic (15 shared keys, not a proven optimum). Accepted in the record.
4. Shadow root, round 5b finding 2 / round 6 Condition C: a constructed shadow root with a relocated target is not refused, and no recorded field tells it apart from a real freeze (H2 removed `repositoryRoot`). Protection rests on `approvalRecordSha256` and on `check-split-v7` run from the real root.
5. The A3b test-engineer sbt runs had the sandbox disabled without work-order authority (round 5a finding 8 / round 6 Condition C). One call waited about 27 minutes on a permission prompt. Optional follow-up: a ratified sandbox rule through factory-engineer.
6. Verify does not compare the recorded code location with the verifying checkout's (round 6 finding 1). After a Scala or project version bump, the jar name changes and a FROZEN check still exits 0. Future checks must compare the full line, as D(5) did.
7. Run directories are not hash-checked (round 6 finding 7). The integrity of the later held-out run rests on its run directory not being edited (H3 commits only `manifest.json` and sha256 values).
8. The firewall governs this module's commands only. Resolver decisions plus committed labels and assignments allow a manual join (round 2 finding 6; accepted in the record).
9. The committed Phase 5 reports already contain CALIBRATION sections and per-pair outcomes covering 92 of the 114 `/7` HELD_OUT pairs (round 1 finding 2; round 2 finding 1). D-C (b) stops new output, but those reports must not inform any threshold or prompt decision.
10. Label-correction logs (D-E deferred; round 2 finding 4): authorship is not enforced, and a log under a non-guarded name is accepted by replay. The independence rule is a text rule.
11. Forward obligations from moved coverage:
    - Round 2 finding 5: any future `/7` threshold tool must restate and test the rule that guarded in-band cross-script decisions are not re-thresholded (the old B10 rule).
    - Round 4 finding 5: per-path and guard rules are now proved only on library code that no command calls.
12. Optional findings left unfixed:
    - Round 5b finding 3: paths outside the root are recorded and printed as absolute paths.
    - Round 6 finding 4: `--out-dir .` and `--run-dir .` are accepted.
    - Round 6 finding 9: minor doc gap.
    - Round 5b finding 7: two different ambiguous-join counts.
13. Finding 4: the split record is now immutable. Finding 5: absolute paths in committed logs.
14. Standing control-plane gaps (`docs/agents.md` Known gaps 1A, HIGH-3): human-gate records are protected for path-bearing tools only, not for Bash writes or non-normalized paths.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain`: 0
- `ls -lT …/phase-13b/verification`: 0
- `ls -lTR …/phase-13b`: 0
- `ls -lTt` on the module main and test review directories and the adversarial `erpipeline` directory: 0 (3 calls)
- `ls -lT …/modules/entity-resolution/README.md`: 0
- `grep -nE "…" …/p13b-a3-sbt-check.txt`: BLOCKED (see RISKS)
- `ls -lT …/modules/entity-resolution/target/scala-3.3.9`: 0
- `ls -laT …/modules/entity-resolution/target`: 0
- `git -C … status --short --ignored`: BLOCKED (see RISKS)
- `git status --short --ignored`: 0
- `git diff -- …/README.md | grep -n -i -e "hard neg" -e "D-B" -e "leak-free"`: 0
- `git diff -U0 -- …/README.md | grep -n -i -e "negative" -e "rule-2 non"`: 0
- `ls -laT …/ScholarChain/target`: 0
- `ls -laT …/phase-13b/work-orders`: 0
- Read-tool reads:
  - `run-status.md` (full), the three freeze logs (full), and `p13b-a3-sbt-check.txt` lines 1-30 and 2600-2652;
  - `split-manifest-v7.json` lines 1-350, 2400-2800 and 3200-3302, and `split-manifest-v7-dry-run.json` lines 1-60, 2632-2741 and 3260-3294;
  - `human-gate-er-split-v7.md` and `human-gate-professor-approval-2026-11-17.md` (read-only);
  - reviews round 1, 2, 3, 4, 5a, 5b and 6 (full);
  - the A3e report (full) and the A3c report lines 1-60;
  - `HeldOutReport.scala` (full).
TEST RESULTS: not run; law 14 does not allow me to run sbt. Evidence read: `docs/agent-runs/phase-13b/verification/p13b-a3-sbt-check.txt` has `[success] Total time: 1470 s (0:24:30.0), completed Nov 17, 2026, 10:44:56 PM`. Per-project totals are 933, 47, 786 (785 passed, 1 skipped), 319, 209, 101, 145, 299 and 1284, then VersionLedgerSpec 93: 4,216 tests, 0 failed. The file ends `Recorded passing gate … exit 0`. The first completion is at 10:20:24 PM, after the last source edit at 22:09:27.
VALIDATION RESULTS:
- Condition D(1)-(5): passed, by reading the logs and the manifest.
- D(6): partly met (finding 2).
- Frozen and dry-run manifests: structurally identical apart from the `freeze` block, `status`, `statusNote` and the self-hash; assignments spot-checked as equal.
- No `repositoryRoot`, and no absolute path in the recorded paths.
- No held-out or resolver output anywhere listed.
- Ownership: changes only in the three permitted trees.
- Provenance chain: 8 work orders, 8 reports and 7 reviews present.
ASSUMPTIONS:
1. Every sha256 value (record `439596a8…`, dry run `2b2549bc…` and `3641fa32…`, inputs, logs) rests on the orchestrator's `shasum` and on the CLI's own printed values. I cannot hash.
2. Assignment equality beyond my spot checks rests on the code's freeze and verify byte and body regeneration (rounds 1, 2 and 6) and on the orchestrator's `jq` hash.
3. No test reads the real `docs/agent-runs/phase-13b/verification/` files (finding 6). Not confirmed by search.
RISKS:
- Hook block 1, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." This was my error: a bare `grep` with `$` in the pattern. I did not retry it and read the file with the Read tool instead.
- Hook block 2, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short --ignored Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner." This was my error (`-C`). I used the allowed plain `git status --short --ignored` from the working directory, which is inside the repository.
- Content risks: finding 1 and the residual list above.
MANUAL ACTION REQUIRED:
- The human decides finding 1 at the gate, and accepts or rejects residuals 1-14, including round 6 Condition C.
- The human must not edit `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (finding 4).
- The human decides on the absolute paths in the logs before the commit (finding 5).
- At the commit, stage by path: `modules/entity-resolution/**`, the four `erpipeline` files and `docs/agent-runs/phase-13b/**`. Nothing under `target/`.
BLOCKED-ON OWNER:
- orchestrator: findings 2 and 3 (`run-status.md`; Condition A).
- entity-resolution-engineer: finding 1 option (a), if the human chooses it, before `evaluate-held-out`.
- documentation-engineer: the caveat in the final report under either option.
BLOCKED-ON EVIDENCE: none for the verdict. The full sha256 values in finding 2 are requested for the record.
NEXT GATE: the orchestrator fixes findings 2 and 3 (Condition A). Then the Phase 13b Part A human gate, with the finding 1 decision and residual acceptance (Condition B). Then the Part A commit by path, the human's commit-hash record, and Part B. No `evaluate-held-out` runs before the final configuration is fixed from CALIBRATION only (H1).
