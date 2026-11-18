# P13B-A1-REPAIR-01 entity-resolution-engineer final report

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (subagents cannot write report files).

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P13B-A1-REPAIR-01. Fix code-reviewer round 1 findings 1-8 on my P13B-A1 change (the /7 approval record, the /6 threshold path, self-hashing manifests, provenance replay, freeze byte check, the limitations paragraph, the word list, fail-before evidence). Keep the dry-run JSON byte-identical. $0, no network, no metric on real held-out pairs, write only under modules/entity-resolution/**.

All 8 findings are fixed and the dry run of record is unchanged byte for byte (JSON and .md). The full module suite passes: 759 tests, 0 failed, 1 skipped (the skip was already there).

PER-FINDING
- Finding 1 (HIGH), approval record: FIXED.
  - A new loader, `StratifiedSplit.ApprovalRecord.load(root, path)`, accepts only `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`.
    - The path is resolved against the repository root (tests inject a temporary root through `SplitV7Cli.run(..., approvalRoot = ...)`), normalized, and compared exactly, case included.
    - It is refused if any component below the root is a symbolic link, if it is not a regular file, or if it has more than one hard link.
    - The record class has a private constructor, so the loader is the only way to build one.
  - `freeze-split-v7` also requires the record's text to contain the dry run's full `manifestSha256`. For the real dry run that is `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`.
  - The frozen manifest now also records `freeze.approvedManifestSha256`.
  - `verify` of a FROZEN manifest:
    - requires the record (none given is refused);
    - re-checks the canonical path, both of the record given and of `freeze.approvalRecordPath`;
    - compares the record's current sha256 with the one recorded at freeze, and re-checks the hash text inside it;
    - checks `dryRunManifestSha256` and `approvedManifestSha256` against the regenerated dry run.
  - New tests cover every case the work order named: an off-path record with the right name, a symlinked record and a symlinked directory, a record without the hash, a forged FROZEN manifest (status edited, `freeze` added, rehashed; refused by `check-split-v7` and by `evaluate-held-out`), and a record edited after freeze. Loader unit tests cover relative and non-normalized forms, case variants, outside the root, a missing file, a directory, a hard link and symbolic links.
- Finding 2 (HIGH), /6 threshold path: FIXED. I took the reviewer's "omit" option: for every pre-/7 manifest, only the HELD_OUT history numbers are reported.
  - `evaluate` (now `er-evaluation/6`):
    - `results` holds HELD_OUT only;
    - `calibrationThresholdSensitivity` is replaced by a `withheld` marker;
    - `predictions.jsonl` has no line for a CALIBRATION pair;
    - the report carries a `splitHistory` note saying /6 is history, superseded by /7, and that its CALIBRATION partition contains most /7 HELD_OUT pairs;
    - `--sensitivity-partition` is refused (exit 1) for any value.
  - `candidate-recall` (now `er-candidate-recall/6`): HELD_OUT sections only, plus the `splitHistory` note.
  - Exact overlap, measured on split assignments only with `jq` (no labels or predictions read): 92 of the 114 /7 HELD_OUT pairs are /6 CALIBRATION pairs; the other 22 are /6 HELD_OUT. (/6 has 260 CALIBRATION and 23 HELD_OUT.)
  - The README firewall inventory is corrected.
  - New test "a /6 manifest: no CALIBRATION section, no sensitivity table, no CALIBRATION pair listed" checks that no /6 CALIBRATION pairId appears anywhere in the report or predictions file, and that `--sensitivity-partition` is refused.
- Finding 3 (MEDIUM), self-hashing manifests: FIXED.
  - A new type, `StratifiedSplit.VerifiedSplit`, can only be built by `verifiedFrozen`, which runs the full `verify`: regeneration from queue, labels and rule-2 labels, plus the finding-1 record checks.
  - `CalibrationInputs.require` and `requirePairs` now take a `VerifiedSplit`; so do `apply-corrections` and `evaluate-held-out`. The firewall's output schema is now `calibration-inputs/2`.
  - New flags:
    - `calibration-inputs` needs `--split-labels`, `--rule2-labels` and `--approval-record`;
    - `apply-corrections` needs `--queue`, `--rule2-labels` and `--approval-record`, and accepts an optional `--split-labels` (defaults to `--labels`).
  - Tests: HELD_OUT rows flipped to CALIBRATION and rehashed are refused by `calibration-inputs` and by `apply-corrections`, and at library level.
- Finding 4 (MEDIUM), provenance replay: FIXED.
  - `evaluate-held-out` (and `apply-corrections --previous-provenance`) replay the chain:
    - each correction log is read by path and sha256, validated again with `LabelCorrections.validate` against the verified split, and applied again;
    - `previousProvenance` is followed back to the frozen manifest's original labels, with every recorded hash checked;
    - the result must equal `--corrected-labels` byte for byte.
  - Tests:
    - a hand-edited labels file plus a forged provenance carrying the three matching hashes, in four variants: real log, forged CALIBRATION claim, no log, log edited later;
    - a valid two-step chain that is accepted, and a forged middle link that is refused.
  - The test named "refuses … an unbound correction" now passes both flags with a provenance that does not bind and expects exit 1. The one-flag usage error is checked separately.
- Finding 5 (LOW): FIXED. `freeze-split-v7` refuses when the dry-run file bytes differ from the rendered regenerated dry run. It also verifies the frozen manifest before writing it. Test: a compact-JSON dry run with equal fields passes `check-split-v7` but freeze refuses it.
- Finding 6 (LOW): FIXED. The limitations paragraph now:
  - derives the reviewer statement from the label rows (number of distinct reviewer values and count per adjudication status; no names printed);
  - says that pairs are clustered, so the Wilson intervals are optimistic;
  - gives the "one pair moves X points" figure for the smallest denominator across the HELD_OUT and leak-free cells, naming that cell.
- Finding 7 (LOW): FIXED.
  - The word list now reuses `LabelFile.ModelFamilies` minus its generic words: bot, script, tool and similar would refuse ordinary text as substrings (`bot` in "both", `script` in "manuscript").
  - That gives anthropic, chatgpt, claude, copilot, deepseek, gemini, gpt, grok, haiku, llama, mistral, openai, opus, qwen and sonnet. I added bedrock, titan, voyage, embedding, similarity and confidence.
  - Each added word is tested in both fields. Tool version is now `label-corrections/2`.
- Finding 8 (LOW): FIXED. For each fix I disabled it, ran its spec, then restored it (no edit left behind; grep for the markers is empty):
  - 1, path check off: the off-path test and the forged-manifest test fail.
  - 1, hash-text check: freeze's own check and verify's check (a second layer that freeze's self-verification hits) both had to be disabled before the no-hash test failed; freeze then exited 0.
  - 5, byte check off: its test fails.
  - 3, `verifiedFrozen` reduced to the old hash-only check: all three finding-3 tests fail. `calibration-inputs` then wrote 144 "CALIBRATION" pairs from the flipped manifest, and `apply-corrections` accepted the forged CALIBRATION claim.
  - 4, replay bypassed: both finding-4 tests fail, because reports were written from the forged chains.
  - 2, both partitions restored: the /6 test fails.
  - 6, leak-free cells dropped: the smallest-denominator test fails.
  - 7, added words removed: the word test fails.

FILES CREATED:
- Scratch only, gitignored, not deliverables:
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-repair/ (SplitV7CliSpec-tail.scala.txt, test-run-1.log, test-run-2.log, test-run-final.log)
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/target/p13b-repair-dry-run/split-manifest-v7-dry-run.json and .md

FILES MODIFIED (all under /Users/ktran/Downloads/cs441/ScholarChain/modules/entity-resolution/):
- main, src/main/scala/org/scholarchain/entityresolution/review/: StratifiedSplit.scala, SplitV7Cli.scala (rewritten), CalibrationInputs.scala (rewritten), LabelCorrections.scala, HeldOutReport.scala, Evaluation.scala, EvaluateCli.scala, CandidateRecallTool.scala, Split.scala (scaladoc only)
- test, src/test/scala/org/scholarchain/entityresolution/review/: V7TestFixtures.scala, SplitV7CliSpec.scala, CalibrationFirewallSpec.scala (rewritten), LabelCorrectionsSpec.scala, StratifiedSplitSpec.scala, HeldOutReportSpec.scala, EvaluationSpec.scala, Round12ReviewSpec.scala, Round7ReviewSpec.scala, HeldOutRefusalSpec.scala, CandidateRecallToolSpec.scala
- README.md: command block 8-10, a new "Approval record" section, corrected Firewall inventory, Label corrections binding and word list, Held-out report limitations, a superseding note in Evaluation, Versions row.
- Not touched: ReviewCli.scala in this repair, all inputs, anything outside the module.

SPECS WHOSE OLD EXPECTATION I CHANGED, AND WHY:
- Finding 2 (the old expectation was CALIBRATION output from /6 manifests):
  - EvaluationSpec: the per-partition loops and the prediction count now read HELD_OUT. The test "threshold sensitivity uses the CALIBRATION partition only" is replaced by the /6-withheld test. F5 now gives its 10 mutated pairs HELD_OUT group keys; group keys are split metadata only, and the resolver counts are identical to the original mutation (accepted 361, invalid 21).
  - Round12ReviewSpec B10: the half about in-band rows in the sensitivity table is removed, because the table is withheld. The F1-denominator half stays, on HELD_OUT.
  - Round7ReviewSpec "item 4/5": HELD_OUT only.
  - HeldOutRefusalSpec `--allow-invalid-held-out`: HELD_OUT only; the sensitivity check is now on the withheld marker.
  - CandidateRecallToolSpec: the version pin is now /6; review fix A(1) gives the loser pair a HELD_OUT component key.
- Finding 1 (the old expectation trusted same-named or absent records):
  - StratifiedSplitSpec: `verify(frozen)` now passes a record; the freeze-record test expects the canonical path, the real record sha and `approvedManifestSha256`.
  - SplitV7CliSpec: the freeze tests are rewritten for the canonical path.
  - V7TestFixtures: the in-memory `frozen` uses a TEST-ONLY canonical record in a temporary root instead of "a"*64.
- Finding 3: CalibrationFirewallSpec's tamper test now uses `verifiedFrozen` and adds the rehashed case.

COMMANDS RUN (repo root; one command per call):
- Reads (grep, sed -n, git diff, git status, ls): 0.
- Build and format:
  - `sbt -batch entityResolution/compile`: 1 (I had used the Scala keyword `given` as a parameter name; renamed), then 0.
  - `sbt -batch entityResolution/Test/compile`: 0.
  - `sbt -batch entityResolution/scalafmt entityResolution/Test/scalafmt`: 0, twice.
- Full test runs:
  - `sbt -batch entityResolution/test > .../target/p13b-repair/test-run-1.log 2>&1`: 1 (11 old-expectation failures).
  - `... > test-run-2.log`: 1 (F5 only).
  - `... > test-run-final.log`: 0.
- Targeted runs:
  - `sbt -batch "entityResolution/testOnly ...EvaluationSpec"`: 1. Then `-- *F5*`: 1, then 0.
  - Fail-before runs, 6 targeted `testOnly`: 1 each, as intended.
- Edits:
  - `python3 -I -c` source edits inside the module: 0. One failed with FileNotFoundError before writing anything.
  - `sed -i ''` toggles for the fail-before checks and their restores: 0.
- `jq -n --slurpfile ... '<program>'` for the /6 and /7 overlap: 0. The `|` characters are inside the jq program, not shell pipes.
- `sbt -batch entityResolution/scalafmtCheckAll`: 0.
- `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli dry-run-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --out modules/entity-resolution/target/p13b-repair-dry-run/split-manifest-v7-dry-run.json"`: 0.
- Same command with `check-split-v7 ... --manifest modules/entity-resolution/target/p13b-repair-dry-run/split-manifest-v7-dry-run.json`: 0.
- `shasum -a 256` (5 files): 0.
- The full `sbt check` was not run, per the work order.

TEST RESULTS:
- `sbt -batch entityResolution/test` (final): `[info] Passed: Total 759, Failed 0, Errors 0, Passed 758, Skipped 1`, `[success] Total time: 109 s`. The skip is the existing QueueSplitSpec `assume`.
- Specs (count now, count at P13B-A1):

| Spec | Now | At P13B-A1 |
|---|---:|---:|
| SplitV7CliSpec | 18 | 12 |
| StratifiedSplitSpec | 18 | 16 |
| CalibrationFirewallSpec | 10 | 8 |
| LabelCorrectionsSpec | 13 | 9 |
| HeldOutReportSpec | 8 | 6 |
| EvaluationSpec | 15 | — |
| Round12ReviewSpec | 20 | — |
| HeldOutRefusalSpec | 8 | — |
| CandidateRecallToolSpec | 17 | — |

  All pass.
- `sbt -batch entityResolution/scalafmtCheckAll`: `[success]`.

VALIDATION RESULTS:
- Dry run of record, rerun into the new scratch directory, both files byte-identical to the record:
  - json `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`
  - md `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`
  - manifestSha256 `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`
  - Counts unchanged: 169 CALIBRATION, 114 HELD_OUT, 15 shared keys, 77 leak-free, every stratum difference 0. No wording change to the .md.
- `check-split-v7` on it: "split verified: entity-work-grouped-split/7 status DRY_RUN; listed shared keys equal the recomputed keys; no refused leak".
- Inputs unchanged: `split-manifest-283.json` is `b532ff17…cf58d`; git status shows no change to the queue or label files.
- No real held-out metric was computed. No frozen /7 manifest exists. The real approval record does not exist, and freeze was not run on real data. Every held-out report in the tests uses TEST-ONLY labels in temporary directories.

ASSUMPTIONS:
1. Option chosen for finding 2: omit CALIBRATION output for every manifest without a `status` field (/6, /5 and earlier), not only /5 and /6.
2. "Resolved against the repository root": a relative `--approval-record` is relative to the root, not the working directory, and an absolute path must lie under the root.
3. "Contains the dry-run manifestSha256" means the full 64-hex string appears anywhere in the record's text.
4. calibration-inputs and apply-corrections now get `--split-labels` (the label file the split was made from). `calibration-inputs` reads it, held-out rows included, only to verify the split; nothing from it is written.
5. New provenance files record paths repository-relative when inside the repository; replay resolves relative paths against the root.
6. Tool versions bumped because the output changed: `er-evaluation/6`, `er-candidate-recall/6`, `calibration-inputs/2`, `label-corrections/2`.

RISKS:
1. `evaluate` on the /6 manifest still lists per-pair HELD_OUT results (allowed as history by the work order). 22 of those pairs are /7 HELD_OUT pairs. They are evaluation outputs, not tuning inputs, but anyone reading /6 HELD_OUT lists sees /7 held-out predictions. The human may want those withheld as well.
2. The record check makes the path canonical; that the file is human-written still rests on the guard (`EVIDENCE_RE`). A Bash write to the canonical path is not caught by the guard (docs/agents.md Known gap 1A), and the code cannot detect it.
3. The hash-text rule is a substring check: a record that mentions the hash while rejecting the split would pass. The human is the authority on what the record says.
4. `CandidateRecallTool.measure`, `CalibrationLabels.from` and `sensitivity` remain library functions that can report CALIBRATION when called directly. No command passes them pre-/7 CALIBRATION data any more.
5. Incident, not a guard block: one inline `python3 -I -c "..."` edit had a backtick pair in comment text, so the shell tried to run `measure` ("(eval):1: command not found: measure"). Nothing executed. I repaired the comment and used the Edit tool after that.
6. No hook or permission block occurred in this run.
7. The new word rule also refuses a HELD_OUT correction that cites a person named, for example, Claude. The README tells the reviewer to rephrase.

MANUAL ACTION REQUIRED:
- The human decides at the split gate whether the /6 HELD_OUT per-pair listings (risk 1) are acceptable as history.
- When writing `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`, the human must include the full dry-run manifestSha256 `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`, or freeze refuses. The human also still decides on the reviewer's RISK 1 options (a)-(c), which were not in scope here.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: the full `sbt check` output (the orchestrator runs it).
NEXT GATE: the orchestrator's `sbt check`, then code-reviewer round 2, then the human split gate (`human-gate-er-split-v7.md`, gold-set and match-policy review) before any `freeze-split-v7` or held-out evaluation (P13B-A3).
