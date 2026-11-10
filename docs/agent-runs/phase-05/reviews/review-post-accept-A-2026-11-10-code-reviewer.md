# Review: code-reviewer, P5-WO-POST-ACCEPT-A (record corrections and queue-adoption code)

Saved verbatim by the orchestrator on 2026-11-10 from the reviewer's final hand-back message (transcript a00fb25d71c8bb419). The text below the rule is the reviewer's own words, unedited.

---

VERDICT: APPROVE WITH CONDITIONS

Part A (record corrections): APPROVE WITH CONDITIONS. Every item the re-check named is corrected in the files it named. Some of the same errors survive in files the re-check did not name, and three small errors sit in the signed gate. None of the signed-record errors changes what was signed.
Part B (queue-adoption code review): APPROVE WITH CONDITIONS. I found no weakened assertion. The repointing is justified, the signed labels are pinned, the batch arrangement is sound and tested, and the +19 reconciles. Three LOW follow-ups for `entity-resolution-engineer`.

All paths are under `docs/agent-runs/phase-05/` unless they start with `modules/`.

## Part A: item-by-item

| Item | Status | Where |
|---|---|---|
| M2, "40 evaluable" | CORRECTED | rule2 `README.md` l.87 "48 evaluable pairs (40 identity, 8 work)"; `orchestrator-summary.md` l.36 |
| M3, "per-pair reasoning" | CORRECTED | `orchestrator-summary.md` l.26 |
| L2, README l.100 | CORRECTED | rule2 `README.md` l.99–100 (item 2 now repeats item 1: INFO) |
| L2, handoff l.29 | CORRECTED | `handoff-phase6.md` l.29 |
| L4, summary "round 56" | CORRECTED | `orchestrator-summary.md` l.28 |
| L4, handoff l.66 | CORRECTED | `handoff-phase6.md` l.66 cites round59 |
| L4, handoff N1–N5 open | CORRECTED | `handoff-phase6.md` l.56 "fixed" plus residuals |
| L8, README l.115 | CORRECTED | rule2 `README.md` l.115 |
| M4, `diff -q` vs `git diff --no-index` | CORRECTED | scratch `README.md` l.34 |
| M5 caveat missing in gate | CORRECTED | signed gate l.71 |
| Cause A mechanism stated as fact | CORRECTED | analysis l.31, l.94; `evaluation-summary.md` l.74 |
| §5.2 / gate condition 4 too firm | CORRECTED in named files | analysis l.86; gate l.73. Residue: `handoff-phase6.md` l.49 "Two policy gaps found" has no "inferred" |
| `rerun-final-tree.md` item 4 | CORRECTED | l.28. I confirmed with jq that both `inputs` blocks carry hashes only and differ only in `runManifestSha256` |
| N1 | CORRECTED | rule2 `README.md` l.115, l.122, l.126 |
| N2 | CORRECTED | analysis l.29 |
| N3 | CORRECTED | analysis l.31. INFO: example #2 (l.69) says "(the pair the location rule cites)". The location-rule note cites row 45, which is `pair-2d37de8f…`, not this pair. This pair is row 60, cited in `verification/flagged-label-supporting-evidence.md` l.27 |
| N4 | CORRECTED | analysis l.55; `evaluation-summary.md` l.77; gate l.50 |
| N5 | CORRECTED in named files | gate l.50; `evaluation-summary.md` l.75. Residue: `handoff-phase6.md` l.49 "non-exact names … (14 misses)" and analysis l.86 "name not exact". The 14 include the exact, initials-only Chelotti pair |
| N6 | CORRECTED | staging plan l.13 |
| N7 | CORRECTED | `rerun-final-tree.md` l.45 now resolves to `verification/precondition3-…`, and the file exists |
| N8 | CORRECTED | `orchestrator-summary.md` l.11, l.68 |
| N9 | CORRECTED | gate l.72 |
| INFO, staging plan l.74 | CORRECTED | staging plan l.70–74 (`git ls-files --others`) |
| Addendum overreach on the 22 true negatives | CORRECTED | addendum l.22 "at least 8 come from part 1" |
| Addendum "fixed string" wording | CORRECTED | addendum l.17. Survives elsewhere: see A1 |
| Item 7, earlier coverage understated | CORRECTED | staging plan l.18–19 |
| Item 7, group A implied reviewed | CORRECTED | staging plan l.11 |
| Item 7, uneven split | CORRECTED | staging plan l.17, l.24 |

### Part A findings

- **A1 LOW (orchestrator).** "71 of 83 … from templates keyed on the same differences the rules selected on" (`evaluation-summary.md` l.85). Scratch `README.md` l.30 has "follow mechanically from the same name-difference and DOI-difference facts". This is the wording the re-check flagged in the addendum. 12 of the 71 got one fixed string (`mk_sugg.py` l.22). That string itself says the rule selected on "Same venue and year" (W4, `ReviewPairsNegativesSpec` l.125), not on a DOI difference.
- **A2 LOW (orchestrator).** The committed records are stale after acceptance. These were committed in `37bf476`:
  - `orchestrator-summary.md` l.5 says "NOT ACCEPTED. The gate is open", and §7 says "Remaining before the gate can be signed".
  - `evaluation-summary.md` l.12 and rule2 `README.md` l.19 point to the addendum "for signature" (the rule2 README cites the draft path). It is now signed at `human-gate-label-provenance-283-addendum.md`.
  - Staging plan l.3 says "Nothing has been staged or committed."
- **A3 LOW (orchestrator).** rule2 `README.md` l.19 says "No label was written to a file by an agent." This is an inference, not checked against a session record: `rule2-labels-approved.csv` looks machine-written. Every row I read carries the same `reviewedAt` (`2026-11-10T20:22:04Z`) and a generated "Assistant-suggested; approved in bulk" note, so the orchestrator probably wrote the file from the labeler's single approval. That is not the same as an agent deciding a label. State who wrote the file.
- **A4 LOW (orchestrator).** The same errors live on in files the re-check did not name: `handoff-phase6.md` l.49 (N5, plus "policy gaps found" with no "inferred") and analysis l.86 (N5).

### Signed records (for the human; no agent can change them)

- **G1 LOW.** Gate l.72, condition 3, says "the calibration true negatives largely measure agreement between two name- or DOI-difference rules (addendum)". That is broader than the signed addendum. By counts: at least 8 of the 22 are part 1, about 11 are templated identity, and the 3 work true negatives have unknown suggestion type. So templated true negatives are roughly 11 to 14 of 22. "Templates keyed on the same differences" also misdescribes the 12 fixed-string work suggestions. **Substance:** no change. It states an accepted limit more pessimistically than the evidence.
- **G2 LOW.** Gate l.85 says "No decision changes, because the pipeline orders sides by id." Ordering by id makes the result deterministic. No decision changes because 0 outcome flips were measured. **Substance:** no change.
- **G3 INFO.** Gate l.30 says "all 1,408 resolver records identical" but drops "once the recorded input path is normalised" (`rerun-final-tree.md` l.27). Also l.77 still says "in this draft". No substance change.
- **G4 INFO.** Addendum l.22 calls the W rules "DOI-difference rules". They select on title band, venue/year and shared authors. No substance change.
- Gate l.62 says corrections were made "in every file it named". For the named files I found that true; residues remain in other files (A1, A4).
- Verified: gate l.61 matches the round-59 log l.1316–1335 (648/880/680 with 679 passed and 1 skipped/292/83, 317 s, 16:33:52, `SBT_EXIT_STATUS=0`).
- INFO, provenance: `mk_sugg.py` l.9 told the labeler "Your signed OpenAlex location rule supports MATCH" for a part-2 pair. The signed direction says it "applies only to the flagged rows in this batch".

## Part B: queue adoption

1. **No weakened assertion.**
   - `HistoricalFixturesSpec`: the rule-1 pin moved to `review-queue-rule1/` with the same value, and new pins were added.
   - `QueueSplitSpec` l.133–157: 651 and 568, with the equality asserted on both queues.
   - `ExpansionQueueSpec` l.79–101: same values, input now rule-1.
   - `ReviewPairsNegativesSpec` l.49–54 and l.85: both queues, plus an adopted-equals-builder check.
   - `Round12ResolveSpec`: the rule-1 (0,0) pin is kept and the adopted queue is pinned.
   - The Wo29 split keeps a real refusal: `Wo29ReviewSpec` l.294–323 copies the repository, loads the rule-1 bytes plus the signed labels, and asserts exit 1 with no change. The no-op test (l.270–292) checks the stdout message and the snapshot.
   - **B1 LOW (entity-resolution-engineer).** In the refusal test, the assertion `err.toLowerCase.contains("label")` with exit 1 is also satisfied by the binding guard (`ReviewCli.scala` l.925, "…only before any label exists"). In this setup both the label guard and the binding guard fire, so a regression in the label guard would be hidden. This is the same masking the agent removed from `HeldOutRefusalSpec`, and it already existed in the old test. Fix: assert "labelling has begun" (l.917).
2. **Repointing is justified.** All four specs pass a batch manifest bound to `07c89330…`. The committed queue is still exercised end to end: `EvaluationSpec` l.44 runs freeze-split, resolve and evaluate on `review-queue/`, and `HistoricalFixturesSpec`, `QueueSplitSpec`, `ReviewPairsNegativesSpec` and `Wo29ReviewSpec` read it too.
   - **B2 LOW (entity-resolution-engineer).** `Round11ReviewSpec` l.332, "R9-5: the committed queue still reads", now reads the rule-1 copy. Rename it. The strict read of the adopted queue is already covered at `HistoricalFixturesSpec` l.68–79.
3. **Signed labels.** `HistoricalFixturesSpec` l.134–139 pins `14bd319c…`. The file mtime is 8 Nov 21:33, `git status` does not show it as modified, and round 59 passed with the pin. I did not compute a sha256 myself.
4. **Batch manifest.**
   - Sound. `batch-manifest.json` binds by hash only (`queueSha256 07c89330…`; jq shows no path field). The rule-1 copy is pinned to that hash, and silent rebinding is refused.
   - Tested at function level in `HistoricalFixturesSpec` l.141–161 (`BatchBinding.queueProblems`, `Bindings.scala` l.170–188).
   - Tested at the CLI for the same code path (`ReviewCli` l.1009) with a fabricated hash in `Round15ReviewSpec` l.244–290 and l.338–375.
   - Mapping the hash to `review-queue-rule1/` is a convention (README l.144–148 and the test), not CLI resolution. Accepted in gate decision 1.
5. **+19 reconciled.** `HistoricalFixturesSpec` has 19 tests, not 20: 5 adopted pins, the builder test, the 651 test, 5 rule-1 pins, the 568 test, 4 batch/label pins, the binding test and the labels test. So 3 → 19 is +16, and +16 +1 (QueueSplit) +1 (Wo29) +1 (A7) = +19. The old count of 3 comes from README l.508 and the report; there is no baseline. INFO: the fail-first run had 678 tests and the final run 680, so 2 tests were added after it. The adopted A7 pin is a characterisation value (report steps 7–8).
6. **A7 (B3 LOW, entity-resolution-engineer).** Pinning is the right disposition for this work order: 0 outcome flips, and ordering is deterministic. The explanation is wrong, though. In `Features.scala` l.103–109, the swapped term `jaroWinkler(flip(a), b.looseFull)` is asymmetric for any pair with given names on both sides, whatever the token count.
   - The "three or more tokens" scope in `modules/entity-resolution/README.md` l.932–933 is therefore inaccurate.
   - So is the "two-token names are symmetric" comment and assertion in `Round12ResolveSpec` l.332–340. Its example is an exact swap, which scores 1.0 both ways.
   - Route a correction to the docs and test, and leave whether to make the similarity symmetric (a scoring and version change) to match-policy review. README l.942 ("not investigated") can be closed by reading the code.
   - INFO: `review-queue-rule1/` is not protected by the `--out-dir` refusal; an overwrite is detected but not prevented (recorded in the gate).

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P5-WO-POST-ACCEPT-A, a read-only re-verification of the Phase 5 record corrections against the re-check report and the signed records, and a code review of the P5-WO-ADOPT-RULE2 test, README and queue-layout changes.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- ls (4 calls): exit 0
- git show HEAD:<file> piped to grep (Features, README, Bindings, ReviewCli, EvaluateCli, Intake, NameParser, EvaluationSpec, PipelineSpec, round59 log): exit 0
- git show HEAD:<json> piped to jq (batch manifest, two evaluation reports: keys, inputs, size): exit 0
- git show HEAD:rule2-labels-approved.csv piped to head: exit 0
- git show --stat=200 37bf476 piped to grep: exit 0
- 8 calls blocked, quoted under RISKS.
TEST RESULTS: not run (`sbt` is outside my allowlist). I relied on `verification/round59-orchestrator-sbt-check-final.txt` l.1316–1335 and the ADOPT-RULE2 report.
VALIDATION RESULTS: The signed gate's test totals match the log. The evaluation `inputs` differ only in `runManifestSha256`. With `inputs` and `predictionsSha256` removed, the two reports are the same size (68,639 bytes); content equality is unverified. The batch manifest binds by hash only. The test count reconciles.
ASSUMPTIONS:
1. Before the adoption, `HistoricalFixturesSpec` had 3 tests (README l.508 and the report; there is no git baseline).
2. The authorship of `rule2-labels-approved.csv` is inferred from its notes and timestamps.
RISKS: Guard blocks, verbatim:
1. "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." Three calls hit this: the Features.scala grep with `\|`, the README grep run as a first command, and the stat grep with `\.`.
2. "What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 show HEAD:modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/features/Features.scala / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
3. "What: command not on the code-reviewer read-only allowlist: git grep -n queueProblems HEAD -- modules/entity-resolution/src/main / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
4. "What: piped command not allowed for code-reviewer: \" / Why: Pipes are limited to read-only filters."
5. "What: piped command not allowed for code-reviewer: tostring / Why: Pipes are limited to read-only filters." (two calls; the jq content checksum was abandoned).
After blocks 1–3 I used plain allowlisted `git show` and the Read tool, which is the allowed form, not a rewording.
MANUAL ACTION REQUIRED: The human should read G1–G4. None changes what was signed. Any correction would be a new human-written note, since the signed files cannot be changed by an agent.
BLOCKED-ON OWNER: orchestrator: A1–A4 and the N3 INFO. entity-resolution-engineer: B1 (tighten the Wo29 refusal assertion), B2 (rename the Round11 R9-5 test), B3 (correct the A7 scope in README l.932–933 and Round12ResolveSpec l.332–340; route symmetry to match-policy review).
BLOCKED-ON EVIDENCE: none for this verdict. For a fuller check: a byte diff of the two evaluation-report `results` blocks, and an independent sha256 of `batch-labels-reviewed.csv`.
NEXT GATE: the orchestrator routes the LOW fixes; then Phase 6 authorization by the human.

Coverage.
- Read in full: the re-check report; the ADOPT-RULE2 report; `orchestrator-summary.md`, `evaluation-summary.md`, `handoff-phase6.md`; rule2 `README.md`, `false-negative-analysis.md`, `rerun-final-tree.md`; scratch `README.md` and `mk_sugg.py`; the staging plan; the signed gate, addendum and 283 record; the location-rule direction and note; `flagged-label-supporting-evidence.md` and the worksheet; the specs HistoricalFixtures, QueueSplit, ExpansionQueue, Wo29, HeldOutRefusal, Round11, Round12Review, Round15, ReviewPairsNegatives, Round12Resolve and TestSupport.
- Sampled: module README l.110–169, 505–529, 740–769, 928–943; Features.scala l.80–129; ReviewCli l.880–929; Intake l.160–195; EvaluationSpec l.40–84; greps of Bindings, NameParser and the round-59 log; jq of the batch manifest and both evaluation reports.
- Not read: INDEX.md, drafts other than the staging plan, other specs, `predictions.jsonl`, the queue files, the evaluation `results` bodies, review rounds 3–17.
