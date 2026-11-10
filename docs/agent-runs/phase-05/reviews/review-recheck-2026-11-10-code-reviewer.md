# Review: code-reviewer, P5-WO-RECHECK (records re-check)

Saved verbatim by the orchestrator on 2026-11-10 from the reviewer's final hand-back message (transcript a9d71b66862c3ace4). The text below the rule is the reviewer's own words, unedited. Corrections made in response are listed in `../orchestrator-summary.md` section 6.

---

VERDICT: RECORDS NEED CORRECTION

Every metric, hash and count I checked is correct. The two re-run reports match the first runs and bind queue `33532e28…`, and the adoption records agree with one another. What needs fixing is text. Four of the corrections were applied to some files and not others (M2, M3, L2, L8). One `verification/rule2-evaluation/README.md` sentence still says the committed queue is the rule-1 queue. The new false-negative analysis and the staging plan also contain a few factual errors. All paths below are under `docs/agent-runs/phase-05/` unless they start with `modules/`.

## 1. M1–M5 and L1–L8

- **M1: CORRECTED.** Gate draft line 61, `evaluation-summary.md` §6, `README.md` (rule2) line 74 and item 3, `orchestrator-summary.md` §6. Wording errors inside the analysis are listed under N2–N4.
- **M2: PARTLY.** The work recall rows are fixed in gate line 52, `evaluation-summary.md` §4 and `README.md` lines 84–89. Two places still say "40 evaluable pairs", which counts identity pairs only; with the work section it is 48 (33+7+6+2): `README.md` line 87 and `orchestrator-summary.md` line 36.
- **M3: PARTLY.** Fixed in gate lines 33 and 83, `README.md` line 19, `evaluation-summary.md` §7.2, `orchestrator-summary.md` §6, and the addendum. The overstated wording survives in `orchestrator-summary.md` line 26: "supplied suggested labels with per-pair reasoning and confidence".
- **M4: CORRECTED.** Six 2026-11-10 reports are in `agent-reports/`. The scripts are archived in `verification/scratch-scripts-2026-11-10/`. The P3-EXPORT report line 23 ("python3 -I <script> edit scripts") supports blaming `hadoop-engineer`. The exception is in gate line 92. Small mismatch: the scratch README says the agents reported a `diff -q` match, but the P3-EXPORT report says `git diff --no-index`.
- **M5: CORRECTED.** Gate condition 2, `README.md` line 63 (with the "not checked pair by pair" caveat), `evaluation-summary.md` §7.1, `orchestrator-summary.md` §4. The gate leaves out the caveat. That is minor.
- **L1: CORRECTED.** Gate line 30.
- **L2: PARTLY.** Fixed in gate condition 2, `evaluation-summary.md` §7.1, `orchestrator-summary.md` §4 and `README.md` line 99. Two places contradict it:
  - `README.md` line 100 still says HELD_OUT / WORK precision "is also 1.0 by construction".
  - `handoff-phase6.md` line 29 still says "in both held-out partitions it is 1.0 by construction".
- **L3: CORRECTED.** Gate line 39, `evaluation-summary.md` line 14, `README.md` line 76.
- **L4: PARTLY.** The gate draft's PENDING line and its round-57 line are gone, and `evaluation-summary.md` line 17 is fixed. Stale "final tree = round 56" text of the same kind remains in two places:
  - `orchestrator-summary.md` line 28 ("Ran sbt check on the final tree: exit 0, round 56").
  - `handoff-phase6.md` line 66 (points to `round56-…-rule2.txt`; the final run is round 59).
  - Also stale: `handoff-phase6.md` line 56 still lists the round-17 findings N1–N5 as an open item.
- **L5: CORRECTED.** `final-tree/check-split-and-resolve.log` line 2 reads "split verified: no leakage, hashes match". Cited at gate line 35.
- **L6: CORRECTED.** `rerun-final-tree.md`; gate line 41.
- **L7: CORRECTED as a recorded residual.** Gate line 93. The code is unchanged, as expected; this one belongs to `entity-resolution-engineer`.
- **L8: PARTLY.** Fixed in `evaluation-summary.md` §8 (correct `review-queue-rule1/` path) and `orchestrator-summary.md` §5.1. But `README.md` line 115 still puts the 2026-11-08 queue at `modules/entity-resolution/review-queue/review-queue.jsonl`, which now holds the rule-2 queue. See N1.

## 2. False-negative analysis

**Spot checks.** I checked these worked examples against `final-tree/evaluation-report.json` `abstainOrConflictMisses`; the right pair, partition, outcome and score appear for each:

| Example | Pair | Location in the report |
|---|---|---|
| #3 | pair-a593443c | line 3392 |
| #4 | pair-035fd164 | line 1232 |
| #5 | pair-4372e910 | line 2762 |
| #6 | pair-a912de84 | line 1400 |
| #7 | pair-4f595776 | line 2770 |
| #8 | pair-f9a63488 | line 1520 |
| #9 | pair-2c9a7c71 | line 1272 |
| #10 | pair-e9dc86a0 | line 1480 |
| #11 | pair-797fa833 | line 1352 |
| #12 | pair-5ffa945d | line 1312 |
| #13 | pair-e5eb1c5f | line 1472 |
| #14 | pair-69664dfa | line 1328 |

Against the committed queue `modules/entity-resolution/review-queue/review-queue.jsonl`:
- #4 (line 7): "L. Claesen" vs "Luc J. M. Claesen", R1 rule, same DOI, position 2.
- #12 (line 195): "Feng Guo", R1 rule, the two ORCIDs as stated.
- #14 (line 218): R1 rule, name relation DIFFERENT, Cyrillic name.
- Also checked: pair-b6c0ea71 (line 608) and pair-af876276 (line 605) are ACM/IEEE DOI pairs.

**Counts.** 8 + 14 + 17 + 8 + 3 = 50, and the split by task and outcome also holds:
- identity: 42 misses, 40 UNRESOLVED and 2 CONFLICT;
- work: 8 misses, all CONFLICT;
- this matches the report's confusion counts (unresolvedMatch 36 + 4; conflictMatch 2 + 6 + 2).

I also recomputed the 40 scores: the median is 0.6235, the range is 0.4736 to 0.7534, and ten scores are 0.70 or above. All as stated.

**"Policy gap" claims.**
- Cause B is described from outcomes, and the limits bullet covers it.
- Cause A's mechanism is stated as fact: "The matcher does not read OpenAlex locations as a DOI-alias relation" (analysis §3A; `evaluation-summary.md` line 74). The limits bullet names only causes B and C, so it does not cover this. The sampled queue work records carry no `locations` field, which is consistent with the claim, but the analysis traced no code.
- §5.2 ("policy gaps, not data limits") and gate condition 4 ("specific policy gaps found by the false-negative analysis") state the conclusion more firmly than the limits section supports.

## 3. Final-tree re-run

- `candidate-recall-report.json`: the `results` are identical, which I confirmed by reading both files in full. The final-tree `inputs.queue` is the committed path with sha256 `33532e28…`; the first run's is the scratch `queue-v2` path with the same hash.
- `evaluation-report.json`: both files are 134,840 bytes and `inputs.queueSha256` is `33532e28…` in both. I compared these sections and found them identical:
  - calibration identity confusion (lines 651–708);
  - the miss lists for calibration work (2117–2171) and held-out identity (2755–2794).
- The only `inputs` difference is `runManifestSha256`: `0e39e247…` in the first run, `661a5b8a…` in the final tree. I did not compare the whole `results` block.
- Small error in `rerun-final-tree.md` item 4: the evaluation `inputs` contain no paths, so they do not "record paths"; only the run-manifest hash and `predictionsSha256` differ.

## 4. Queue adoption

The adoption report and `modules/entity-resolution/README.md` lines 125–157 agree on all of these:
- `review-queue.jsonl` is `33532e28…`, built by the committed builder, and `cmp`-identical to the evaluated `queue-v2` files;
- the rule-1 queue is preserved as `07c89330…` in `review-queue-rule1/`;
- `batch-labels-reviewed.csv` is `14bd319c…` before and after, and is now pinned by a test.

Those values also match gate lines 74–75, `README.md` line 14 and the signed 283 record. The final-tree reports bind the committed path. As instructed, I did not compute any file hash myself.

## 5. Addendum

- The quoted sentence matches the signed record word for word (`human-gate-label-provenance-283.md` line 44).
- The 59 / 12 / 12 breakdown matches `mk_sugg.py` (lines 8–21, 22, 28, 31–42).
- "Read no resolver output" is supported.
- It does not edit or replace the signed record.
- One overreach, under "What this changes": it says the suggestions for "these pairs" (the 22 calibration true negatives) were a fixed function of the generating rules. That cannot hold for all 22:
  - `README.md` line 94 says 8 calibration-identity true negatives existed before part 2;
  - the 3 work true negatives may come from the 12 hand-written work suggestions.
  
  The claim should be limited to the part-2 true negatives, or say that at least 8 of the 22 predate part 2.
- Small wording point: the 12 default work reasons are one fixed string, not something "follow[ing] mechanically from … facts".

## 6. New findings

- **N1 MEDIUM, `verification/rule2-evaluation/README.md` line 122.** It says "the committed queue under modules/entity-resolution/review-queue/ is unchanged and still holds the 568-pair rule-1 queue". Since the adoption this is false, and it contradicts `rerun-final-tree.md`, the adoption report and the gate. Line 115 has the same problem (L8 above), and line 126 ("once complete") is stale. The handoff cites this README as the full evaluation evidence.
- **N2 LOW, analysis §3A.** It says of every work miss: "Titles agree after normalisation, years agree, author lists agree". pair-af876276 has title Jaccard 0.071, because OpenAlex truncates the title to "ftd" (queue line 605), and its author spellings differ ("Lawrence T." vs "Larry" Pileggi).
- **N3 LOW, analysis §3A.** It credits the observation that both DOIs appear in one OpenAlex work's `locations` to "the labeler's signed OpenAlex location rule (`human-direction-2026-11-09-location-rule.md`)". The signed record states only the general rule. The row-level observation (row 45) is in the unsigned `verification/openalex-location-rule-2026-11-09.md`. I did not confirm that example #2 is row 45.
- **N4 LOW, cause D wording.** Analysis §3D, `evaluation-summary.md` line 77 and gate line 61 all say the sources "disagree on author order". The queue (lines 217 and 603) shows a 4-author Crossref list against a 5-author DBLP list, with A. Richard Newton added at position 1. The shared authors keep the same relative order, so this is a membership difference, not a reordering.
- **N5 LOW, cause B wording.** Gate line 61 says "non-exact name (14)", but the 14 include one exact, initials-only name (Chelotti). `evaluation-summary.md` line 75 says exact names are "accepted 78 times out of 79", while the analysis table gives 78 / 1 / 2, which is 81 pairs (79 only if the two ORCID conflicts are left out).
- **N6 LOW, `drafts/human-actions/PREPARED-staging-plan-2026-11-10.md` line 43.** It says "the final review read only `Phase4JsonlExport` among them". Wrong on two counts: `Phase4JsonlExport` is in group A, and the final review's own coverage list says it did not read that source. See item 7.
- **N7 LOW, `rerun-final-tree.md` line 45.** The link `../../precondition3-endpoint-lookup-2026-11-10.md` resolves to `phase-05/`. The file is in `verification/`, so the link should be `../precondition3-…`.
- **N8 LOW, `orchestrator-summary.md`.**
  - Line 11 says five of six README gate bullets are MET, but the gate draft marks all six MET.
  - Line 68 says the reviewer re-check was "run" before its result exists; gate line 73 correctly says "(to be added)".
- **N9 LOW, gate condition 3.** "Every negative differs in given name, or in DOI, title and author list" widens `README.md` line 102's "every one of the 82" to all 96 negatives. I did not check the 14 part-1 negatives.
- **INFO, staging plan line 74.** The last check filters out `??` lines, so it shows only the two tracked group D files, not the untracked phase-03 directories.

## 7. Staging plan, group C

"No saved review covers group C in full" is accurate only because of "in full", and it misleads in two ways.

- **It understates earlier coverage.** Rounds 1 and 2 reviewed parts of group C:
  - round 1 F7 and F8: the Hadoop CJK blocking change, the duplicate `CjkNameKeys`, and the `hadoop-blocking/1` version bump;
  - round 2 F8: the golden-vector parity check, which is `CjkGoldenParitySpec`;
  - round 1 F5: the adversarial suite.
  
  Its supporting sentence (N6) is also wrong.
- **It implies group A is reviewed.** Group A ("covered by the final review or by `sbt check` evidence") contains work done after the final review that no saved review covers either:
  - the ADOPT-RULE2 edits to 10 entity-resolution test specs, the module README, the replaced queue files and `review-queue-rule1/`;
  - the adoption agent's NEXT GATE asks for "a code-reviewer pass over the pin changes".
  
  The plan's own rule for group A ("or by `sbt check` evidence") is also met by group C.
- **The split is uneven.** `EvidenceLimitSpec` and `EvidenceLimitConfigSpec` are in group A, while the config contract code the plan links to them (`ConfigModel`, `ConfigSchema`, `ConfigValidator`) is in group C. The plan does say that committing A without C has not been tested.
- **The path count is right.** `git status --porcelain | wc -l` gives 74.

## Coverage

**Read in full:**
- the final review, the gate draft, `evaluation-summary.md`, `orchestrator-summary.md`, `handoff-phase6.md`, and `verification/rule2-evaluation/README.md`;
- `false-negative-analysis.md` and `rerun-final-tree.md`;
- the addendum and the signed 283 record;
- the staging plan, the scratch-scripts README and `mk_sugg.py`;
- the ADOPT-RULE2 and P3-EXPORT reports;
- the location-rule direction and note;
- both candidate-recall reports, the check-split log, and review rounds 1 and 2.

**Sampled:**
- final-tree `evaluation-report.json`: lines 1–370, 440–768, 1180–1549, 2080–2218, 2690–4823;
- first-run `evaluation-report.json`: lines 1–60, 280–370, 569–670, 2117–2172, 2755–2794;
- queue lines 1, 7–10, 89–90, 190, 193–195, 212–218, 243–244, 601–610;
- `modules/entity-resolution/README.md` lines 1–159;
- the round-59 log, lines 1–25 and 1235–1336 (648 / 880 / 680, of which 679 passed and 1 skipped / 292 / 83, `SBT_EXIT_STATUS=0`, completed 16:33:52).

**Not read:** the R17-FIX, R17-N4, R17-N4b and B1-NEGATIVES reports; `predictions.jsonl`; the resolver manifest; the label CSVs; the suggestions CSV; review rounds 3–17; group C code. I could not recompute any sha256.

---

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P5-WO-RECHECK, a read-only re-check of the corrected Phase 5 records (M1–M5 and L1–L8, the false-negative analysis, the final-tree re-run, the queue adoption, the addendum, new overstatements, and the staging plan's group C claim).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `ls -R` on `docs/agent-runs/phase-05`: exit 0
- `ls -la` on `rule2-evaluation` and `final-tree`: exit 0
- `git status --porcelain --untracked-files=all <paths>`: exit 0
- `ls -la` on `reviews` and `repairs`: exit 0
- `ls -la` on four record files: exit 0
- `git status --porcelain | wc -l`: exit 0 (74)
- `git status --porcelain`: exit 0
- `ls -la` on the round-59 log: exit 0
- `ls -R` on the entity-resolution test tree piped to `grep -i pipeline`: exit 0
- Two calls were blocked; both are quoted under RISKS.
TEST RESULTS: not run (`sbt` is outside my allowlist). I relied on `verification/round59-orchestrator-sbt-check-final.txt` lines 1316–1335 as quoted in Coverage.
VALIDATION RESULTS: I cross-checked the record numbers against both evaluation reports, both recall reports, the check-split log, the committed queue lines, `mk_sugg.py` and the signed records. Mismatches are listed in items 1, 5 and 6.
ASSUMPTIONS:
1. The queue is ordered by task, then pairId. I used this only to find lines; every pairId I cite was read on the line given.
2. Equal file sizes plus the sampled sections stand in for a full diff of the two evaluation reports.
RISKS:
- Guard block 1, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --porcelain --untracked-files=all docs/agent-runs/phase-05 modules/entity-resolution/review-queue modules/entity-resolution/review-queue-rule1 / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." I ran plain `git status` afterwards; that is the allowed form, not a rewording to get around the block.
- Guard block 2, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: piped command not allowed for code-reviewer: fixtures\" / Why: Pipes are limited to read-only filters." The guard read the `|` inside a quoted grep pattern as a pipe. I re-ran with a single plain pattern.
MANUAL ACTION REQUIRED: none from me. The human should not sign the addendum or the gate until N1, the four PARTLY items and the addendum's true-negative sentence are corrected or knowingly accepted, and should decide group C knowing that group A also contains post-review changes.
BLOCKED-ON OWNER: the orchestrator, for every record fix above (M2, M3, L2, L4, L8 residues; N1–N9; the addendum wording; the staging-plan wording). `entity-resolution-engineer` for L7, already recorded as a residual.
BLOCKED-ON EVIDENCE: none for this verdict. For a fuller check: independent sha256 values of the final-tree files and the round-59 log, and a full diff of the two evaluation-report `results` blocks.
NEXT GATE: the orchestrator corrects the records, then the Phase 5 human gate (`docs/agent-runs/phase-05/human-gate.md`).
