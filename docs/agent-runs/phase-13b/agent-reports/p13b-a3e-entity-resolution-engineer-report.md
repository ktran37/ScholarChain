# P13B-A3e entity-resolution-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE (all four changes FIXED in `modules/entity-resolution/**`. No freeze, no held-out metric. The full `sbt check` was not run because the work order forbids it, so the Stop hook still blocks; see RISKS and BLOCKED-ON EVIDENCE.)
OWNER: entity-resolution-engineer
WORK ORDER: P13B-A3e, acting on code-reviewer round 5b findings 1, 2, 4 and 5. (1) `check-split-v7` on a DRY_RUN with `--approval-record` prints the anchor kind and `codeLocationRelativeToRoot` exactly as `freeze-split-v7` would record them. Measure the value once on the dry run of record with the real record, and correct README, the scaladoc and the expected lines to the measured value. (2) Wording on the shadow-root residual. (3) Refuse `evaluate-held-out --out-dir ""` with exit 2. (4) Exit-code docs: a missing flag (exit 2) and a missing or bad record file (exit 1) are different.

**Main result, measured:** the code location that `freeze-split-v7` will record under `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain …"` is the module JAR, not `classes`:
`modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar` (anchor `production`). The reviewer's prediction was right. The A3c "Measured … classes" text was wrong and is now corrected.

PER CHANGE
1. FIXED (finding 1).
   - SplitV7Cli now has one private function, `codeLocationLine(rec)`. It is used for freeze line 4 and for the new last line of `check-split-v7` on a DRY_RUN given `--approval-record`.
   - That check now prints three lines:
     - line 1 is unchanged;
     - line 2: `approval record <path> loaded (sha256 …); not frozen. A freeze-split-v7 launched the same way records freeze.repositoryRootAnchor '<kind>' and freeze.codeLocationRelativeToRoot '<loc>', and prints as its line 4:`;
     - line 3 is freeze line 4, verbatim.
   - The values come from the same `ApprovalRecord` fields (`rootAnchor`, `codeLocation`) that `freeze` passes to `frozenFromDryRun`.
   - Without the record, and for FROZEN, the check output is unchanged (one line).
   - Docs corrected to the measured value:
     - README /7 block comment (old line 39 of the diff; file lines 84-91);
     - the check-split-v7 command comment;
     - the "Status" paragraph;
     - the "No absolute path" paragraph;
     - `StratifiedSplit.ApprovalRoot.ProductionCodePrefix` scaladoc (old :756);
     - `BgCopyOff` scaladoc (it said "classes directory").
   - The `classes` directory is now described only as the forked test classpath, which StratifiedSplitSpec already checks.
2. FIXED (finding 2, wording). A new README bullet, "What the prefix rule does NOT close", and the `ProductionCodePrefix` scaladoc now say:
   - the prefix rule refuses the simple shadow root and the bg-jobs copy;
   - it does NOT close a constructed shadow root with a relocated target (markers and a fake record under D, the code at `D/modules/entity-resolution/…`, the JVM started in D);
   - no recorded field tells such a freeze apart (H2);
   - the residual rests on `freeze.approvalRecordSha256` and on `check-split-v7 --approval-record` run from the real root;
   - the human decides whether to accept it.
3. FIXED (finding 4). `evaluate-held-out --out-dir ""` gives exit 2, `--out-dir is empty: name the output directory`. The check sits right after the `--run-dir ""` check, before the root, any input or the run directory is read. Tested.
4. FIXED (finding 5).
   - The SplitV7Cli header and the README exit-code table now say:
     - exit 2 is a missing REQUIRED flag (including `--approval-record` for freeze, calibration-inputs, apply-corrections and evaluate-held-out) or a valueless flag;
     - exit 1 is any problem with the record FILE (missing file, unreadable, directory, empty value, not canonical, not approving), and a FROZEN `check-split-v7` without the flag (optional for that command).
   - The new empty `--out-dir` is listed under exit 2.
   - A test pins this. The behaviour is unchanged.

VERBATIM check-split-v7 OUTPUT (run once; stdout and stderr together as sbt printed them; exit 0; on the code before the final scalafmt and doc-only edits, see ASSUMPTION 2)
Command: `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --manifest docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md"`
```
[info] welcome to sbt 1.12.15 (Homebrew Java 17.0.20.1)
[info] loading settings for project scholarchain-build from plugins.sbt...
[info] loading project definition from /Users/ktran/Downloads/cs441/ScholarChain/project
[info] loading settings for project root from build.sbt...
[info] set current project to scholarchain (in build file:/Users/ktran/Downloads/cs441/ScholarChain/)
[info] Defining ThisBuild / bgCopyClasspath
[info] The new value will be used by Compile / bgRun, Compile / bgRunMain and 37 others.
[info] 	Run `last` for details.
[info] Reapplying settings...
[info] set current project to scholarchain (in build file:/Users/ktran/Downloads/cs441/ScholarChain/)
[info] running org.scholarchain.entityresolution.review.ReviewCli check-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --manifest docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md
split verified: entity-work-grouped-split/7 status DRY_RUN; listed shared keys equal the recomputed keys; no refused leak
approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md loaded (sha256 439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5); not frozen. A freeze-split-v7 launched the same way records freeze.repositoryRootAnchor 'production' and freeze.codeLocationRelativeToRoot 'modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar', and prints as its line 4:
code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the repository root (anchor: production)
[success] Total time: 3 s, completed Nov 17, 2026, 10:08:26 PM
```

COMMANDS FOR THE ORCHESTRATOR (repository root, one at a time; not run by me)
1. Pre-freeze measurement: the check-split-v7 command above. Expected last line, the value Condition D should compare against:
   `code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the repository root (anchor: production)`
2. Freeze:
   `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --dry-run-manifest docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md --out docs/agent-runs/phase-13b/verification/split-manifest-v7.json"`
   Expected:
   - `status FROZEN: wrote docs/agent-runs/phase-13b/verification/split-manifest-v7.json`
   - `sha256 <hex>  split-manifest-v7.json`
   - `approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md sha256 439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5; dry-run manifest file sha256 2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa; approved manifestSha256 aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`
   - line 4: the same text as the last line of command 1 (measured value above).
3. Check after the freeze:
   `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --manifest docs/agent-runs/phase-13b/verification/split-manifest-v7.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md"`
   Expected, one line:
   `split verified: entity-work-grouped-split/7 status FROZEN; listed shared keys equal the recomputed keys; no refused leak; approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md verified (path, sha256 439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5, approval line for the dry-run manifestSha256, root anchored production, code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the root; frozen with code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar)`

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/P13bA3eSpec.scala (3 tests)
- scratch, gitignored:
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-a3e/ (fail-before.log, targeted-1.log, test-run-final.log, adversarial-erpipeline.log)
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-a3e-dry-run/
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-a3e-dry-run-final/

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SplitV7Cli.scala (`codeLocationLine`, the DRY_RUN check lines, the empty `--out-dir` refusal, the header doc and exit codes)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/StratifiedSplit.scala (scaladoc only: `ProductionCodePrefix`, `BgCopyOff`)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/README.md

COMMANDS RUN (repository root, one per call, sbt in the foreground, one at a time):
- Reads (grep, wc, ls, git status/diff, shasum, cmp, tail, ps, pgrep): 0. Exceptions:
  - one grep with a bad regex: exit 2, rerun with `-E`;
  - `pgrep -fl ForkMain`: exit 1 (no match).
- `mkdir -p …/target/p13b-a3e`: 0
- `sbt -batch "entityResolution/testOnly *P13bA3eSpec"` (fail-before, before the main change), log fail-before.log: 1, as intended.
- `sbt -batch "entityResolution/testOnly *P13bA3eSpec *P13bA3cSpec"`, log targeted-1.log: 0
- Dry run with the `set`, into target/p13b-a3e-dry-run/: 0
- The check-split-v7 command of the work order, once: 0 (output above)
- `sbt -batch entityResolution/scalafmt entityResolution/Test/scalafmt`: 0 (reformatted 2 main files and 1 test file)
- `sbt -batch entityResolution/test`, log test-run-final.log: 0. I started it in the foreground; the harness moved it to the background after 180 s. No other sbt ran until it finished.
- `sbt -batch entityResolution/scalafmtCheckAll`: 0
- Dry run with the `set` on the final code, into target/p13b-a3e-dry-run-final/: 0
- `cmp` of the final dry-run json and md against the files of record: 0 (identical)
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.*"`, log adversarial-erpipeline.log: 0
- Not run: the full `sbt check`, `freeze-split-v7`, `evaluate-held-out` on real data.

TEST RESULTS:
- Fail-before (`testOnly *P13bA3eSpec`): `[error] Failed: Total 3, Failed 2, Errors 0, Passed 1`.
  - Finding 1 failed at P13bA3eSpec.scala:74 (DRY_RUN check printed 1 line, not 3).
  - Finding 4 failed at :143 (no "--out-dir is empty"). The empty-out-dir write was never reached, because the assertion stopped the test first.
  - The finding 5 test passed; it pins existing behaviour, and the change there is docs only.
- Targeted after the fix: `[info] Passed: Total 11, Failed 0, Errors 0, Passed 11`.
- `sbt -batch entityResolution/test` (final): `[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1` and `[success] Total time: 309 s (0:05:09.0), completed Nov 17, 2026, 10:14:44 PM`. That is 783 before plus the 3 new tests. The skip is the existing QueueSplitSpec one.
- `scalafmtCheckAll`: `[success] Total time: 1 s, completed Nov 17, 2026, 10:14:55 PM`.
- Adversarial erpipeline on this change: `[info] Passed: Total 639, Failed 0, Errors 0, Passed 639` and `[success] Total time: 72 s (0:01:12.0), completed Nov 17, 2026, 10:16:27 PM`.

ADVERSARIAL ASSERTIONS AFFECTED: none.
- No `tests/adversarial` assertion reads the DRY_RUN `check-split-v7` stdout or passes `--out-dir ""` to `evaluate-held-out`. I checked with grep for "split verified", "status DRY_RUN", `Vector("")` and the `--out-dir` arguments.
- The empty-value loop at ErpRound15EvaluationSpec.scala:871 covers input flags only. The suite passes 639/639.
- `tests/**` was not edited.

VALIDATION RESULTS:
- Dry run on the final code (with the `set`):
  - json `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`
  - md `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`
  - manifestSha256 `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`
  - `cmp` against the files of record is clean; the earlier rerun (target/p13b-a3e-dry-run/) has the same sha256 values.
- Provenance of the measurement and the dry run:
  - inputs: queue `modules/entity-resolution/review-queue/review-queue.jsonl`, labels `docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv`, rule-2 labels `…/rule2-labels-approved.csv`, manifest `docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json`, record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`;
  - code: working tree, `entity-work-grouped-split/7`;
  - outputs: stdout above; dry runs in `modules/entity-resolution/target/p13b-a3e-dry-run{,-final}/`;
  - counters: labelled 283 (CALIBRATION 169, HELD_OUT 114), shared keys 15 (entity 7, work 8), leak-free 77, every stratum difference 0.
- The record's sha256 is still `439596a8…aad5`; it was only read.
- No frozen manifest exists: `docs/agent-runs/phase-13b/verification/` holds only the dry-run json and md, dry-run-of-record.log and three sbt-check logs.
- `git status`: my edits are only under `modules/entity-resolution/**`.

ASSUMPTIONS:
1. Measuring with `check-split-v7` gives the same value a freeze will record only if the freeze is launched the same way (same sbt form, same `set`, same Scala and project version, from the repository root). The jar name changes with the project or Scala version.
2. The single measurement ran before the final scalafmt pass and the doc-only edits. Those changed no behaviour and no path, and the final dry run is byte-identical. I did not rerun the check, because the order says once.
3. The new DRY_RUN check lines report the values only. They do not check that the record approves this dry run; freeze still does that.
4. "Forked test classpath uses the classes directory" rests on the existing StratifiedSplitSpec assertion (`endsWith("/classes")`), which passes.

RISKS:
- Stop hook block (verbatim, repeated at each stop attempt): "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/entity-resolution/README.md modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Bindings.scala modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/CandidateRecallTool.scala modules/entity-resolution/src/main/scala/org/scholarchain/ Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." I did not run the full `sbt check`, because the work order forbids it. I did not touch the marker and did not work around the hook.
- The harness moved the full `entityResolution/test` to the background after 180 s without my asking. I started no other sbt until it completed with exit 0.
- Finding 2 residual stays open by design. It now has a README bullet; the human decides whether to accept it.
- Review finding 3 (an absolute path is echoed for outputs outside the root) is not in this order and is unchanged.

MANUAL ACTION REQUIRED:
- The orchestrator rewrites Condition D (review conditions 1 and 3): freeze line 4 must equal the measured line above, alongside `freeze.approvalRecordSha256 = 439596a8…aad5`, the mandatory step-2 check from the real root, and the captured sbt command line.
- The human accepts or rejects the finding 2 residual.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: the full `sbt check` with real output (the orchestrator's run, after A3c, A3d and A3e). It also clears the Stop hook.

NEXT GATE: code-reviewer re-review of P13B-A3e (finding 1 measurement and docs, findings 2, 4 and 5). Then the orchestrator's green full `sbt check`, the freeze steps 1-2 under the revised Condition D, the human's decision on round 4 finding 1 before step 4, and the gold-set evaluation and match-policy review gate (human).
