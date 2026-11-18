# Review round 2, P13B-A1 after REPAIR-01 (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 2 of P13B-A1 after REPAIR-01 (entity-resolution-engineer, uncommitted on main vs cd05e3f). Check that round-1 findings 1-8 are fixed in code, look for new defects in the repair, check that the changed specs were not weakened, confirm the dry run of record is unchanged, that no real held-out metric was computed, and that the boundaries held. Comment on implementer RISK 1. Give a verdict.

VERDICT: APPROVE WITH CONDITIONS
- Condition A: the orchestrator's full `sbt check` must finish green, with its real output pasted. When I read `docs/agent-runs/phase-13b/verification/p13b-a1-repair-01-sbt-check.txt` it had 1504 lines, its last lines were from the spark specs, and it had no final result.
- Condition B: the human decides on finding 1 (implementer RISK 1) at the split gate, before `freeze-split-v7`.
- Findings 2-6 are recommended. None of them blocks the human's review of the dry run. Finding 2 should be decided before P13B-A3.

All 8 round-1 findings are fixed in code. I found no defect that lets a self-hashing manifest, an off-path record or a forged provenance through.

PER ROUND-1 FINDING
1. VERIFIED FIXED. Approval record.
   - The loader is at `StratifiedSplit.scala:676-755`. It accepts only the canonical root-relative path, compared exactly after normalization. It refuses a symbolic link on any component below the root, a file that is not regular (links are not followed), and more than one hard link. Its constructor is private.
   - The text must contain the full 64-hex hash (`:683-684`).
   - FROZEN `verify` (`:984-1010`) requires the record, and re-checks `freeze.approvalRecordPath`, the record's current sha256, the hash text, `dryRunManifestSha256` against the regenerated file and `approvedManifestSha256`. It then compares the whole `freeze` object with the regenerated value.
   - The CLI uses it in `SplitV7Cli.scala:328-342`, `:418`, `:461-468` (freeze hash text), `:469-475` (freeze checks its own output) and `:802-804` (evaluate-held-out).
   - Tests: `SplitV7CliSpec.scala:189-354` (missing, off-path, outside the root, symlinked record, symlinked directory, no hash, forged FROZEN refused by check and by evaluate-held-out, edited after freeze) and `StratifiedSplitSpec.scala:237-301`.
2. VERIFIED FIXED. The /6 threshold path.
   - `Evaluation.scala:447-449`: `prepare` refuses /7 manifests and refuses `--sensitivity-partition` for any value.
   - `:657-659`: the partitions are HELD_OUT only.
   - `:804-806`: the sensitivity table is a withheld marker.
   - `:814-815`: no prediction line is written for a CALIBRATION pair.
   - `:905`: the `splitHistory` note.
   - `CandidateRecallTool.scala:457-467`: only HELD_OUT assignments are passed to `measure`.
   - The README firewall inventory is corrected.
   - By code reading, no CALIBRATION score, outcome or listing from a pre-/7 manifest can still reach `evaluate` or `candidate-recall` output. The only exception is in finding 5 (bare pairIds of labels outside a batch, with no scores).
   - Test: `EvaluationSpec`, "a /6 manifest: no CALIBRATION section …", which does a whole-text pairId search of the report and the predictions file.
3. VERIFIED FIXED. Self-hashing manifests.
   - A `VerifiedSplit` can only be built by `verifiedFrozen`, which runs the full `verify` (`StratifiedSplit.scala:757-803`).
   - It is required by `CalibrationInputs.scala:53-74` and by `SplitV7Cli.scala:504-519`, `:688-693` and `:804`.
   - Tests: `CalibrationFirewallSpec.scala:58-81` and `:136-149`, `LabelCorrectionsSpec.scala:450-469`.
4. VERIFIED FIXED. Provenance replay.
   - `SplitV7Cli.scala:559-646` replays the chain. For each link it checks the schema, the frozen file sha, `originalLabelsSha256` and `inputLabels` against the replayed input, reads the log by path and sha, runs `validate` again against the verified split, applies it again and checks `output.sha256`. It follows `previousProvenance` back, capped at 64 links.
   - Byte equality with the corrected file is required (`:813-820`). Apply uses the same replay (`:711-721`), via `LabelCorrections.scala:232-244`.
   - Tests: `LabelCorrectionsSpec.scala:343-448` (forged variants a-d, a valid two-step chain, a forged middle link). The "unbound correction" test (`SplitV7CliSpec.scala:395-440`) now passes both flags and expects exit 1 with the binding message.
5. VERIFIED FIXED. `SplitV7Cli.scala:450-459`; test `SplitV7CliSpec.scala:247-261`.
6. VERIFIED FIXED.
   - `HeldOutReport.scala:167-224`: the reviewer statement and status counts are derived from the label rows, with no names printed. There is a clustering and optimism sentence. The smallest denominator covers the HELD_OUT and leak-free cells and names the cell.
   - Tests: `HeldOutReportSpec.scala:136-177`.
7. VERIFIED FIXED. `LabelCorrections.scala:63-113`: `ModelFamilies` minus generic words, plus voyage, bedrock, titan, embedding, similarity and confidence. Test: `LabelCorrectionsSpec.scala:103-139`.
8. VERIFIED FIXED by code reading. The new tests exercise what their names say. The fail-before runs are reported by the author; I did not reproduce them.

FINDINGS (most severe first)

1. MEDIUM, a decision for the human (this is implementer RISK 1; not a defect against REPAIR-01, which allowed HELD_OUT history numbers).
   - Where: `Evaluation.scala:664-747` and `:815`. For a /6 manifest, `evaluate` still writes the HELD_OUT metrics, the per-pair `falsePositives`, `falseNegatives` and `abstainOrConflictMisses` items with `score`, and the HELD_OUT prediction lines with scores.
   - The fact: 22 of the 23 /6 HELD_OUT pairs are /7 HELD_OUT pairs. I spot-checked 5 of the 23 /6 HELD_OUT pairIds (from `git show HEAD:…/split-manifest-283.json`) in the dry run of record: `0cce9ca9…`, `189f4ad0…`, `1def0423…`, `1e45af8e…` and `1eec030e…` are all HELD_OUT and leak-free there.
   - Failure scenario: after the freeze, someone changes a policy or prompt, reruns `evaluate` on the /6 manifest and watches the /6 HELD_OUT numbers and per-pair scores. That is repeated evaluation on 22 /7 held-out pairs, done outside `evaluate-held-out` and without its gate. It is adaptive tuning on held-out data, which goes against the intent of professor condition 3. The Phase 5 reports already show these 22 pairs' outcomes and scores.
   - Options for the human:
     - (a) Accept it as history, with a rule that `evaluate` and `candidate-recall` on /5-/6 are run after the freeze only to reproduce the recorded Phase 5 run.
     - (b) Have both commands refuse pre-/7 manifests outright (the other option REPAIR-01 offered).
     - (c) Also withhold per-pair listings and scores for /6 HELD_OUT pairs.
   - Owner: the human decides; entity-resolution-engineer implements (b) or (c) if chosen.

2. LOW: the approval root is taken from the working directory and can be injected.
   - Where:
     - `SplitV7Cli.scala:157-158`: `root = ReviewCli.findRepoRoot(Paths.get("."))`.
     - `ReviewCli.scala:666-671`: the root is the first ancestor directory that holds a `build.sbt`.
     - `StratifiedSplit.scala:695`: `ApprovalRecord.load(root, …)` is public and takes any root, so a `VerifiedSplit` only proves a canonical record relative to the root it was given.
   - Failure scenario (by code reading, not probed): an agent writes an empty `modules/entity-resolution/target/r/build.sbt` and `modules/entity-resolution/target/r/docs/agent-runs/phase-13b/human-gate-er-split-v7.md` containing `aa49b8fd…`. Per my round-1 reading, `EVIDENCE_RE` is anchored at `^docs/agent-runs/`, so this write is not blocked; I did not probe it. The agent then starts the CLI JVM with that directory as its working directory (a `cd`, which the work order forbids). `freeze-split-v7` then succeeds, and `evaluate-held-out` run from there computes real held-out metrics.
   - Mitigation that already holds: the recorded `approvalRecordSha256` will not match the real record, so `check-split-v7` from the real root refuses that frozen manifest.
   - Fix (recommended before P13B-A3):
     - anchor the production root (for example, require `.git`, `CLAUDE.md` and `docs/agents.md` at the root, or derive the root from the code source location);
     - record the resolved real root path in `freeze` and in the held-out report `inputs`;
     - narrow the injectable-root entry point.
   - At the gate, the human can compare the report's `approvalRecordSha256` with the sha256 of the real record.
   - Owner: entity-resolution-engineer.

3. LOW: the hash-text rule is a substring check (implementer RISK 3).
   - Where: `StratifiedSplit.scala:683-684`. A record that quotes the hash while rejecting the split passes.
   - Fix: either the code requires a fixed line (for example `APPROVED dry-run manifestSha256: <hash>`), or the human's record template carries that line and the orchestrator's draft proposal uses it.
   - Owner: entity-resolution-engineer for the code, or the human for the process.

4. LOW: correction-log authorship is not enforced.
   - Replay checks a log's content, not who wrote it. `corrections.path` can be any file (`SplitV7Cli.scala:578`, `:628`).
   - `label-corrections.csv` is not a guarded evidence name: `EVIDENCE_RE` covers `human-gate*.md`, `ratification*.md` and `commit.txt`.
   - The reviewer rule accepts any value that looks like a person's name.
   - So a valid-looking HELD_OUT correction log can be written by a non-human writer, and replay will accept it.
   - Fix options:
     - the human writes logs under a guarded name (for example `docs/agent-runs/<phase>/human-gate-label-corrections-*.csv`, which needs `EVIDENCE_RE` to cover `.csv`; that is a guard change owned by factory-engineer);
     - the code requires that canonical path for HELD_OUT rows.
   - Owner: the human decides; factory-engineer and/or entity-resolution-engineer.

5. LOW: test gaps.
   - `CandidateRecallToolSpec` checks only that the `CALIBRATION` key is missing. Unlike EvaluationSpec, it has no whole-text check that no /6 CALIBRATION pairId appears.
   - The `Round12ReviewSpec` B10 removal (`:536-555`) is legitimate, because the table no longer exists. But it drops the only coverage of the rule that the sensitivity table does not re-threshold guarded in-band cross-script decisions (the removed `isGuardedInBand` filter). Any future /7 threshold tool must state that rule again and test it.
   - Informational: `outsideBatchPairIds` (`Evaluation.scala:979-981`) can list CALIBRATION pairIds, as bare ids with no scores, when `--batch-manifest` is given. The README sentence "no … listing of a CALIBRATION pair" is slightly broader than this, and the EvaluationSpec whole-text check holds only without a batch manifest.
   - Owner: entity-resolution-engineer (recommended).

6. INFO, fact for the human: the firewall governs this module's commands only. Resolver run directories (`decisions.jsonl`) hold scores for every queue pair, including /7 HELD_OUT pairs, and the label files are in the repository. A manual join outside these commands is not prevented by code. This is routing discipline, as in Known gap 1A.

SPEC CHANGES (were they legitimate, or a weakening?)
- EvaluationSpec:
  - the partition loops now cover HELD_OUT only;
  - the prediction-count test now checks that HELD_OUT prediction lines equal HELD_OUT pairs with a decision, and that this is fewer than all pairs with a decision (strengthened);
  - the sensitivity test is replaced by a stricter negative test;
  - F5 now gives its mutated pairs HELD_OUT group keys, so the guard test still covers a reported partition. The author reports that the resolver counts are unchanged; I did not re-run it.
  - Legitimate.
- Round7ReviewSpec and HeldOutRefusalSpec: HELD_OUT only, with added CALIBRATION-absent assertions. Legitimate.
- Round12ReviewSpec B10: see finding 5. Legitimate, with a coverage note.
- CandidateRecallToolSpec: the loser pair moved to a HELD_OUT key, with the move asserted; the version pin is /6. Legitimate (gap in finding 5).
- StratifiedSplitSpec, SplitV7CliSpec and V7TestFixtures: they moved to canonical records in temporary roots, and the tests are stronger.
- CalibrationFirewallSpec: a rehashed-flip case was added; stronger.
- No spec was weakened to hide a defect.

DRY RUN, METRICS, BOUNDARIES
- Dry run of record:
  - `split-manifest-v7-dry-run.json` and `.md` in `docs/agent-runs/phase-13b/verification/` still have the 15:30 mtime from round 1. Their sizes are 105355 and 4528 bytes, identical to `modules/entity-resolution/target/p13b-repair-dry-run/`.
  - I cannot compute sha256 (shasum is not on my allowlist). For byte identity I rely on the orchestrator's measurement (json `2b2549bc…b7a4fa`, md `3641fa32…49482`).
- No real held-out metric:
  - `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` does not exist, so the CLI cannot freeze or evaluate in the real root.
  - There is no frozen manifest or held-out report under `modules/entity-resolution/target/**` (listed `p13b-dry-run`, `p13b-dry-run-2`, `p13b-explore`, `p13b-repair`, `p13b-repair-dry-run`) or under `docs/agent-runs/phase-13b/**`.
  - The tests use TEST-ONLY labels in temporary directories.
- Boundaries: `git status` shows changes only under `modules/entity-resolution/**`, plus orchestrator evidence under `docs/agent-runs/phase-13b/`. The phase-05 inputs are unmodified.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --short --untracked-files=all`: 0
- `git diff --stat`: 0
- `git diff …/ReviewCli.scala`: 0
- `git show HEAD:…/ReviewCli.scala | grep -n -e findRepoRoot -e "def recordedOutputDir"`: 0
- `git diff …/Evaluation.scala …/EvaluateCli.scala`: 0
- `git diff …/CandidateRecallTool.scala …/Split.scala`: 0
- `git diff …/EvaluationSpec.scala`: 0
- `git diff …/Round12ReviewSpec.scala …/Round7ReviewSpec.scala …/HeldOutRefusalSpec.scala`: 0
- `git diff …/CandidateRecallToolSpec.scala`: 0
- `git diff modules/entity-resolution/README.md`: 0
- `git show HEAD:<file> | grep -n …` on Labels, Evaluation, QueueSplit, Bindings, Batch, ReviewPairs, Split and CandidateRecallTool: 0 each
- `git diff -U0 …/Evaluation.scala | grep -n …`: 0
- `git show HEAD:…/split-manifest-283.json | jq -c '.assignments[]' | grep HELD_OUT | cut -c1-60`: 0 (23 rows)
- `ls` on module and target directories, phase-13b and verification: 0
- 2 commands were blocked (see RISKS).
TEST RESULTS: not run; the reviewer may not run sbt. The orchestrator's `sbt check` output was incomplete when read (1504 lines, no final result). The implementer reports `entityResolution/test` Total 759, Failed 0, Skipped 1 (author-reported; not verified).
VALIDATION RESULTS:
- Code reading of all repaired paths.
- The /6-to-/7 overlap was spot-checked on 5 of 23 pairs; all are /7 HELD_OUT, consistent with the implementer's 22 of 23.
- Dry-run file sizes and mtimes are unchanged.
ASSUMPTIONS:
1. `EVIDENCE_RE` anchoring is taken from my round-1 reading; not probed.
2. The fail-before claims (finding 8) and the F5 resolver-count claim are author-reported.
3. Dry-run byte identity rests on the orchestrator's sha256 measurement.
RISKS: guard blocks, verbatim:
- `grep -n -A 25 "def findRepoRoot" …/ReviewCli.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -A 25 "def findRepoRoot" …"
- `git grep -n -e "def coverage" -e "def perStratumSplit" -- modules/entity-resolution/src/main`: "What: command not on the code-reviewer read-only allowlist: git grep …"
I used the Read tool and the allowed forms instead. Also see findings 2, 4 and 6.
MANUAL ACTION REQUIRED:
- The human decides finding 1 (a, b or c) and the round-1 RISK 1 options (a)-(c) at the split gate.
- The human's `human-gate-er-split-v7.md` must contain the full `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`, ideally on a fixed "APPROVED … manifestSha256:" line (finding 3).
- The human decides where human-written correction logs live (finding 4).
BLOCKED-ON OWNER: entity-resolution-engineer for findings 2, 3 and 5 (recommended) and for finding 1 if the human chooses (b) or (c). factory-engineer for finding 4 if a guard change is chosen.
BLOCKED-ON EVIDENCE: the completed `docs/agent-runs/phase-13b/verification/p13b-a1-repair-01-sbt-check.txt` with a final `[success]` (Condition A). Independent sha256 of the dry-run files: I could not compute it; I rely on the orchestrator's measurement.
NEXT GATE: the completed `sbt check` (orchestrator), then the human split gate `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (dry-run approval, RISK 1 and finding 1 decisions) before any `freeze-split-v7` or held-out evaluation (P13B-A3).
