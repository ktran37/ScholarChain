# Review round 5b, P13B-A3c (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 5b of P13B-A3c (entity-resolution-engineer, `modules/entity-resolution/**`, uncommitted on main against cd05e3f). Check: no absolute path on the success path; the shadow-root refusal and whether it can be bypassed; the `bgCopyClasspath` requirement; ambiguous joins; the 16 MiB stub cap; `BatchBinding.problems`; the empty `--run-dir`; the exit-code docs; dry-run byte identity; the revised freeze and check commands and Condition D. Confirm that no freeze happened and no held-out metric was computed.

VERDICT: APPROVE WITH CONDITIONS
- **Condition 1 (blocking, before step 1, the freeze).** Finding 1: the expected code location in freeze line 4, in the check line, in README:39 and in the new Condition D text is very likely wrong. The value must be measured before the freeze, and Condition D must be rewritten to compare against the measured value.
- **Condition 2 (blocking).** Round 4 Condition A still applies: after test-engineer's P13B-A3d, the orchestrator's full `sbt check` must pass, with the real output pasted.
- **Condition 3 (before step 4).** Condition D must rest on `freeze.approvalRecordSha256 = 439596a8…aad5`, on the mandatory step 2 (`check-split-v7 --approval-record` run from the real root), and on the captured sbt command line. The code-location prefix check does not tell a shadow root from the real one (finding 2).

No freeze, no metric: `docs/agent-runs/phase-13b/verification/` holds only `dry-run-of-record.log`, three sbt-check logs, and the dry-run json and md. There is no `split-manifest-v7.json`. `modules/entity-resolution/target/` holds only dry-run and log directories, with no frozen manifest, no held-out report and no marker files (`build.sbt`, `CLAUDE.md`). The record `human-gate-er-split-v7.md` has mtime 19:21, before this work, so it was not touched.

WHAT I VERIFIED
1. **No absolute path (H2).**
   - `freeze` (StratifiedSplit.scala:669-677) and the held-out `inputs` (SplitV7Cli.scala:968-984) now carry `repositoryRootAnchor` and `codeLocationRelativeToRoot`. `repositoryRoot` is gone.
   - `ApprovalRoot.real` is held in memory only.
   - Success lines print paths made relative to the anchored root (SplitV7Cli.scala:450, 551-554, 619, 846-847, 1004).
   - Root and record refusals print no root path: `productionRoot` prints only `codeLocation` (:269).
   - The whole-text test (P13bA3cSpec.scala:167-206) checks three temp-root forms and the repo path across every stdout, stderr and written file, with positive controls.
   - Verify rules (StratifiedSplit.scala:1257-1264) refuse a leading `/`, `:\` or a `..` component. A production anchor needs the `modules/entity-resolution/` prefix. The value is otherwise not compared (spec :250-275).
   - Exception: a path outside the root is still echoed as absolute (finding 3).
2. **Shadow root and bg-jobs.**
   - `productionAnchorOf` (StratifiedSplit.scala:791-812) refuses the round 4 layout, a flat root, the bare module directory and the bg-jobs copy (spec :489-532).
   - Refusing the bg-jobs copy is correct and conservative: it is a copy outside the module.
   - I listed `target/bg-jobs/sbt_670b2009/`. sbt runs from product JARS (`job-1/target/<h>/<h>/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar` and `scholarchain-core_3-…jar`), not from class directories. This matters for finding 1.
   - A launch form that passes the prefix rule while running from outside the module still exists (finding 2).
3. **Ambiguous joins.**
   - A pair is scored only from exactly one decision of its task (SplitV7Cli.scala:947-953).
   - The cell `ambiguousJoin` is separate from `noDecision` (HeldOutReport.scala:116-138).
   - `recallEndToEnd` counts an ambiguous MATCH as a miss (:151).
   - `heldOutPairs` lists HELD_OUT pairs only (:189, :202-212); CALIBRATION pairs are counted, not listed.
   - The versions are `er-held-out-report/2` and `held-out-report-v2`.
   - The test (P13bA3cSpec.scala:286-365) has a control run and a check that no CALIBRATION id is listed.
4. **Stub cap.** EvaluateCli.scala:175-200 reads only a regular file of at most 16 MiB (16777216 bytes), and never more than cap+1 bytes. `CandidateRecallTool` calls the same function. The test covers a directory, a file one byte over the cap through both commands, and the exact boundary.
5. **The other three fixes.**
   - `BatchBinding.problems` (Bindings.scala:172-183) refuses a supplied batch whose sha256 is not the recorded one; tested at the unit and library level.
   - `--run-dir ""` is refused with exit 2 before the walk (SplitV7Cli.scala:872-876; EvaluateCli.runFiles :50-56); tested.
   - The exit-code docs (SplitV7Cli.scala:50-54) match behaviour, apart from one small wording point (finding 5).
6. **Dry-run bytes.** The A3c dry-run files are 105355 and 4528 bytes, the same sizes as the files of record. For the sha256 values I rely on the orchestrator's (I cannot hash). Only Split.scala changed in a way that could matter; its change is doc text only.
7. **Commands.**
   - The freeze flags match `Required("freeze-split-v7")`.
   - Expected freeze lines 1-3 match the formats in the code (:551-553). Line 4 has the right format, but the value is likely wrong (finding 1).
   - The check line format matches :470-473.
   - The check command is written only as "the same queue, labels and rule-2 flags" (finding 8).
8. **Test evidence.**
   - `modules/entity-resolution/target/p13b-a3c/test-run-final-2.log` ends `[info] Passed: Total 783, Failed 0, Errors 0, Passed 782, Skipped 1` and `[success] Total time: 294 s (0:04:54.0), completed Nov 17, 2026, 9:41:00 PM`.
   - The last source edit (StratifiedSplit.scala) was at 21:36:00, before that run started (about 21:36:06).

FINDINGS (most severe first)

1. **MEDIUM: the expected code location is unmeasured and probably wrong.**
   - Where: implementer report commands 1-2; README.md diff line 39 ("keeps the classes directory modules/entity-resolution/target/scala-3.3.9/classes. Measured 2026-11-17."); StratifiedSplit.scala:756; the Condition D line-4 text.
   - Evidence that the value is a jar, not a classes directory:
     - The bg-jobs listing shows that `runMain` puts product jars on the run classpath.
     - `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar` was rewritten at 21:41:17, three seconds before the final dry-run outputs (21:41:20), which were made with the `set`.
     - `.../classes` appears only on the forked Test classpath, which is what the spec checks (StratifiedSplitSpec.scala:471-475, `endsWith("/classes")`).
     - The implementer states that "no command prints the exact value for a DRY_RUN".
   - So under `bgCopyClasspath := false` the recorded value will most likely be `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar`.
   - Failure scenario: the orchestrator compares freeze line 4 with the literal `…/classes` after an irreversible freeze. It must then either stop with a frozen manifest already written, or accept a mismatch by judgement. The README also states an unmeasured value as "Measured" (a provenance defect).
   - Fix, entity-resolution-engineer:
     - Make `check-split-v7` print the root anchor and the code location for a DRY_RUN loaded with `--approval-record` (today it prints them only for FROZEN, SplitV7Cli.scala:471-473). The value can then be measured on the dry run of record before the freeze.
     - Correct README:39, the StratifiedSplit.scala:756 doc and the expected lines.
   - Fix, orchestrator: Condition D compares line 4 with that pre-freeze measurement, not with a hard-coded literal.

2. **LOW (residual): the prefix rule closes only the simple shadow root (round 4 finding 2 is narrowed, not closed).**
   - Where: StratifiedSplit.scala:791-843; SplitV7Cli.scala:263-271; README diff lines 172-179.
   - Failure scenario (by code reading, not run):
     - Write `build.sbt`, `.git`, `CLAUDE.md`, `docs/agents.md` and a fake record under `D = modules/entity-resolution/target/shadow/`. This path is gitignored and outside `EVIDENCE_RE`; the writes go through Bash (Known gap 1A).
     - Run sbt with `set entityResolution / target := file("modules/entity-resolution/target/shadow/modules/entity-resolution/target")`, a forked run with `run / baseDirectory` set to D, and the `BgCopyOff` setting. Alternatively, run `java -cp` with the jar copied to `D/modules/entity-resolution/…`, from D.
     - The first ancestor holding `build.sbt` is D. The relative location is `modules/entity-resolution/target/scala-3.3.9/<jar>`, so the prefix passes and the working directory is inside D. Freeze and `evaluate-held-out` then run against the fake record and compute HELD_OUT metrics.
     - With H2, the recorded `codeLocationRelativeToRoot` is identical to a real freeze. No recorded field tells the two apart, and the round 4 premise ("a shadow root gives scala-3.3.9/classes") holds only for the simple layout.
   - What still holds: `approvalRecordSha256` differs unless the fake record is byte-identical to the real one, and in that case the freeze is equivalent to a real one. `check-split-v7` from the real root refuses the manifest.
   - Owners:
     - entity-resolution-engineer: README wording, so it does not imply the class is closed.
     - orchestrator: Condition 3.
     - human: accepts the residual.

3. **LOW: an output path outside the root is printed and recorded as an absolute path.**
   - Where: SplitV7Cli.scala:174-175 → ReviewCli.scala:643-649.
   - Evidence: test-run-final-2.log:1169 prints `held-out evaluation written to /private/var/folders/...`. Inputs or outputs outside the root are recorded the same way, in manifest `inputs.*.path` and in provenance.
   - This is the implementer's Assumption 1. No planned command uses a path outside the root, so there is no exposure for steps 1-4. Optional: refuse or redact such paths. Owner: entity-resolution-engineer.

4. **LOW: `--out-dir ""` on `evaluate-held-out` is not refused** (implementer RISK 3; SplitV7Cli.scala:878-886). `Paths.get("")` passes both output checks, so the report is written into the working directory (the repo root). This is inconsistent with the new `--run-dir ""` rule. Owner: entity-resolution-engineer (optional; not in this order).

5. **INFO: exit-code wording** (SplitV7Cli.scala:50-54). "EVERY problem with `--approval-record`: missing … is exit 1" means a missing FILE. A missing required FLAG is exit 2 (:306-307). The doc should say so.

6. **INFO: race in the stub cap** (EvaluateCli.scala:189-193). There is a window between `isRegularFile` and `newInputStream`; a file swapped for a FIFO in that window blocks the read. Nothing is written. Negligible.

7. **INFO: two different ambiguous-join counts.** The CLI's fourth line and `ambiguousJoins.*.total` count every label value, UNSURE and DISPUTED included (HeldOutReport.scala:183-188). The cell `ambiguousJoin` counts decisive rows only (:117). The two figures can therefore differ. This is documented in the code, but whoever reads the report should know.

8. **INFO: the check command is not written out.** The report gives step 2 only as "the same queue, labels and rule-2 flags". The orchestrator should write the full command into the plan and the step log.

FILES CREATED: none
FILES MODIFIED: none

COMMANDS RUN:
- `git status --short`: 0
- `ls -la …/phase-13b/verification`: 0
- `git diff --stat`: 0
- `grep -n … StratifiedSplit.scala`: BLOCKED (see RISKS)
- `git show HEAD:build.sbt | grep -n -i …`: 0
- `ls -la` on the a3c log, dry-run and scala-3.3.9 directories: 0
- `git diff --no-color --stat HEAD -- modules/entity-resolution/build.sbt project`: 0 (empty)
- `git diff` of EvaluateCli.scala: 0
- `git diff` of ReviewCli, Bindings and Split: 0
- `git diff --no-index …`: BLOCKED (see RISKS)
- `git diff modules/entity-resolution/README.md | grep …` (twice): 0
- `ls -lT` on target and log directories: 0
- `ls -lTt` on the main and test source directories: 0
- `ls -la` on the root `target`: 0
- `git diff --stat -- <log>`: 0
- `git status --short --ignored -- …`: 0
- `ls -la` on the module target, phase-13b and bg-jobs: 0
- `ls -laR target/bg-jobs/sbt_670b2009`: 0
- `git diff CandidateRecallTool.scala | grep …`: 0
- `git diff Evaluation.scala | grep …`: 0
- Read-tool reads: the work order, the implementer report, the round 4 review; StratifiedSplit.scala :640-1268; SplitV7Cli.scala (full); HeldOutReport.scala (full); EvaluateCli.scala :58-172; ReviewCli.scala :636-651; P13bA3cSpec.scala (full); StratifiedSplitSpec.scala :225-284 and :425-594; test-run-final-2.log (head, and lines 1000-1198).

TEST RESULTS: not run; law 14 does not allow me to run sbt. Evidence read: `modules/entity-resolution/target/p13b-a3c/test-run-final-2.log`, `[info] Passed: Total 783, Failed 0, Errors 0, Passed 782, Skipped 1`, `[success] Total time: 294 s … 9:41:00 PM`. The fail-before result (8 of 10 failing) and the adversarial result (7 failures) are as claimed by the author; I did not reproduce them.

VALIDATION RESULTS:
- Code reading of every path in items 1-7.
- Test-to-claim mapping for P13bA3cSpec and the StratifiedSplitSpec additions.
- The run ordering is consistent: last source edit 21:36:00, test start about 21:36:06.
- bg-jobs layout inspected: product jars.
- No frozen or held-out artifact anywhere listed.
- The implementer's changes stay inside `modules/entity-resolution/**`. The `tests/adversarial` diff is test-engineer's A3b/A3d work and out of scope.

ASSUMPTIONS:
1. The dry-run sha256 values (`2b2549bc…`, `3641fa32…`) and the record sha256 `439596a8…` rest on the orchestrator's `shasum`.
2. Finding 1 rests on sbt 1.12 `bgRunMain` using exported product jars. The basis is the bg-jobs listing and the jar timestamp, not a printed value.
3. Finding 2 is by code reading only; no shadow root was built.

RISKS (hook blocks, verbatim):
- `grep -n -e "productionAnchorOf" … StratifiedSplit.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n … Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner."
- `git diff --no-index --stat /dev/null …/StratifiedSplitSpec.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index … Why: Options such as --output, --ext-diff, --textconv, and --no-index can write files, run external drivers, or read paths outside the repository. Instead: Use plain git status, git diff, git log, or git show without those options." This was my error against law 14. I did not retry it and used the Read tool instead.
- Content risks: findings 1 and 2.

MANUAL ACTION REQUIRED:
- The human accepts or rejects the finding 2 residual, and notes that H2 removed the only recorded field that could tell a second checkout or shadow root apart.
- The orchestrator rewrites Condition D as in Conditions 1 and 3 before step 1.

BLOCKED-ON OWNER:
- entity-resolution-engineer, finding 1: a pre-freeze printout of the anchor and code location for a DRY_RUN check with `--approval-record`; corrected README:39, StratifiedSplit.scala:756 and expected lines.
- entity-resolution-engineer, finding 2: README wording about the residual.
- entity-resolution-engineer, optional: findings 3-5.
- test-engineer (P13B-A3d): the two `tests/adversarial` assertions the implementer named (`ErpV7Kit.scala:37` `/1`→`/2`; `ErpRound15EvaluationSpec.scala:1479` `repositoryRoot`→`codeLocationRelativeToRoot`).

BLOCKED-ON EVIDENCE:
- The orchestrator's full `sbt check` after A3d, with real output (Condition 2).
- A measured code-location value from an sbt `runMain` launch with the `BgCopyOff` setting, before the freeze (Condition 1).
- Independent sha256 values of the A3c dry-run files and the record (I rely on the orchestrator's).

NEXT GATE: entity-resolution-engineer fixes finding 1 (and the finding 2 wording) and code-reviewer re-reviews; P13B-A3d (test-engineer) and its review; the orchestrator's green `sbt check`; freeze steps 1-2 under the revised Condition D; the human's decision on round 4 finding 1 before step 4; then the gold-set evaluation and match-policy review gate (human).
