# Agent report: code-reviewer, P5-WO-FINAL-REVIEW-2

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript ac3e8fb3244626719). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

VERDICT: APPROVE WITH CONDITIONS

This verdict is anchored to `/Users/ktran/Documents/GitHub/ScholarChain1/docs/agent-runs/phase-05/verification/round58-orchestrator-sbt-check-final.txt`. I read its lines 1233-1252: 661 entity-resolution (660 passed, 1 skipped), 292 Hadoop, 648 core, 880 adversarial, 83 meta-build, `SBT_EXIT_STATUS=0`, completed 15:29:55. I could not recompute its sha256 (`909efa59…`), because `shasum` is outside my allowlist. No HIGH finding. No leakage violation found. The conditions are about the record: five MEDIUM findings (M1-M5).

---

## PART 1: Label leakage into matching logic (for the gate record)

**Statement:** I found no path, by import or by file path, from evaluation labels, label types, split manifests or evaluation output into matching code. The evaluated run (`run-0109b636da94fba846cb97d3dc893c64`, queue mode) could not have used a label. Its queue carries label fields that are always empty, and the resolver's intake reads none of those fields. Limits: the split check is exact-key only and the code scan is by name; nine matching files were checked only through the automated scan; no hash of the code or policy from before labelling is on record.

**Matching side.** These are the 19 files pinned in `IndependenceSpec.scala:37-57` (all paths under `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/`):
- `adjudicate/Adjudication`, `blocking/CjkNameKeys`, `cluster/Clusterer`, `eval/Eval`
- `features/{FeatureDefs,Features,Similarity}`, `ids/IdRules`, `model/{SafeJson,Views}`
- `norm/{NameParser,Normalizer}`, `policy/Policy` (plus `src/main/resources/policy/*.json`)
- `resolve/Pipelines`, `run/{Intake,Outputs,Phase4Intake,ResolveCli,Resolver}`

**Evaluation side.** Everything under `review/`: Labels, Split, Evaluation, EvaluateCli, CandidateRecallTool, QueueIO, QueueSplit, ReviewPairs, ReviewCli, SourceRecords, Batch, Bindings, Csv, CliArgs, TextNorm.

Documented exception: `eval/Eval.scala` sits on the matching side but holds `thresholdSensitivity`, which takes a gold map as plain data. It reads no file. Only `Evaluation.scala` calls it, and only with calibration labels (`IndependenceSpec.scala:209-224`).

**1. By import.** I read the import blocks of Resolver, Intake, Phase4Intake, ResolveCli, Outputs, Policy, Pipelines, Adjudication, Eval and SafeJson. None imports `entityresolution.review` or names a label, split or evaluator type. The other nine files are covered only by the IndependenceSpec tests, which passed in round 58.

**2. By file path.** Matching code reads only three kinds of file:
- the `--queue` path or the `--phase4-*` paths (`ResolveCli.scala:119-150`);
- the bundled policy resources on the classpath (`Policy.scala:84-90`);
- its own run directory, to compare an existing run (`Outputs.scala:25-41`).

`ResolveCli` has no `--labels` or `--split` flag (`ResolveCli.scala:66-75`; `IndependenceSpec.scala:131-136`). The run manifest records `"labelsRead": false`.

**3. The evaluated run.** The manifest input is `scratchpad/queue-v2/review-queue.jsonl`, sha256 `33532e28…` (`manifest.json:7-13`). That equals the evaluation report's `inputs.queueSha256`.
- Each queue line has `label`, `reviewer`, `reviewedAt` and `adjudicationStatus` keys. `QueueIO.toJson` always writes them as `""` (`QueueIO.scala:65-68`), and `QueueIO.read` refuses any non-empty value (`:101-103`).
- I sampled line 1: all four fields empty, `agentSuggestionUnreviewed` null.
- At line level, Intake reads only `schemaVersion`, `pairId`, `task`, `sideA` and `sideB` (`Intake.scala:264-306`).
- Per side it reads only source facts: mention fields at `:147-204`, work fields at `:211-234`.
- It never reads `label`, `reviewer`, `reviewedAt`, `adjudicationStatus`, `state`, `categories`, `features`, `evidence`, `groupKeys`, `generationRules`, `foldedName` or `agentSuggestionUnreviewed`. So a label in the queue would not have been consumed even if one had been present.
- Policies are UNCALIBRATED, with no calibration binding. Their hashes (`aa734903…` / `94a7f097…`) match the bundled files and the 2026-11-09 diagnostic run (`supplemental-evaluation/diagnostic-evaluation-report.json:584-587`).
- LLM adjudication is off and `adjudications.jsonl` is empty.

**4. What the recorded checks cover.**
- `Split.leakage` (`Split.scala:97-130`) flags four things: a pair assigned twice; a folded `work:`, `orcid:`, `oaauthor:` or `name:` key appearing in both partitions; a component key that differs from the whole-queue component; and a queue component spanning both partitions. It is exact-key only. A near-duplicate under different keys (a spelling variant, two DOIs of one work) is not detected.
- `IndependenceSpec` is a text scan for the package string, a list of type names and quoted JSON keys. It is not a compiler-level dependency check; for example, an alias such as `import …entityresolution.{review => r}` would not match.

**5. Where my check stops.**
- I did not read the bodies of Clusterer, Features, FeatureDefs, Similarity, IdRules, Views, NameParser, Normalizer or CjkNameKeys, nor the full bodies of Resolver, Pipelines or Adjudication.
- `modules/entity-resolution` is untracked, no pre-label code or policy hash exists, and file timestamps in this tree are unreliable (I3). So "the matcher was not tuned on labels" rests on circumstantial evidence:
  - the UNCALIBRATED status;
  - the policy hashes being equal on 2026-11-09 and 2026-11-10;
  - the human keeping `er-resolve/9` on 2026-11-07, before the first label artefacts on 2026-11-08;
  - the errors being abstentions, not tuning signatures.
- Flow in the other direction (not leakage into matching, but relevant to independence): see M3.

---

## PART 2: Round-17 fixes

- **N1 (`review/Wo14ReviewSpec.scala:173-210`): fixed, and the test can fail.** D4 and D5 now assert exit 1 exactly and the refusal text ("duplicated assignments"; "'calibrationPercent' must be an integer"). A usage-error exit (2) would fail the test.
- **N2 (`PipelineSpec.scala:185-213`): fixed, and the test can fail.** Line 212 (`assertNotEquals(withData…, s)`) fails if present evidence were ignored. Line 211 is still a tautology (I1).
- **N3 (`run/Intake.scala:357-366`, `:329`, `:393`; `Phase4Intake.scala:62-70`; test `IntakeDedupeSpec.scala:55-70`): fixed, and the test can fail.** Under the old (line, pairId) order, co-1 (line 3) would be kept and the test fails; under the file rank, cand-1 is kept. Residual: L7.
- **N5 (`review/SourceRecords.scala:332-346`; test `Wo29ReviewSpec.scala:131-144`): partly fixed, and the test can fail.** The `REFUSED.NOT_JSON` key did not exist before the fix. A plain syntax error is still counted only as UNUSABLE (I2).
- **N4 (`ErpReviewToolsSpec.scala:233-238`, `:260-264`, `:290-297`): fixed, and the test can fail.** These sites now assert the exact exit, the message, and that the output path does not exist. I sampled the `ErpRound11BindingSpec` siblings only at the header and did not locate the three changed sites, so the sibling claim is UNVERIFIED by me.

---

## PART 3: Does the record match the evidence

Checked against `evaluation-report.json`:
- All four per-partition rows (n, TP, FP, TN, FN, precision, recall, F1, coverage) match.
- The held-out byPath rows match: identity deterministic 14/14 and probabilistic 4 unresolved; work exact 2 TP, 2 MATCH-conflict, 1 NON_MATCH-conflict.
- Calibration byPath matches.
- The run counters match the run manifest (5 identity conflicts, 25 work conflicts).

Recall rows: identity 25/33 and 7/7 match `candidate-recall-report.json`. The "no WORK section" sentence is false (M2).

No stale number from the superseded 2026-11-09 evaluation is presented as current in section 3. Stale TEXT remains (L4).

On error analysis: I disagree with the disposition (M1). On precision being informative in two of four partitions: I agree in practice, but one wording correction is needed (L2).

---

## Findings (most severe first)

**M1 MEDIUM: error analysis is not vacuous for false negatives. Owner: orchestrator (gate draft and summary); human decides.**
- Where: gate draft lines 60 and 84; `evaluation-summary.md:74`.
- The report counts FN as REJECTED MATCH only. The recall figures in the same tables count UNRESOLVED and CONFLICT as misses.
- 50 labelled MATCH pairs were missed (187 − 137 TP: 38 calibration identity, 6 calibration work, 4 held-out identity, 2 held-out work). They are listed with path and score in `evaluation-report.json` `abstainOrConflictMisses` (around lines 1225-1536 and 2117-2171).
- The FP half is vacuous (0 FP under any definition). The FN half has material available.
- Fix: either analyse at least 10 misses, or record that the FN analysis was not done although material exists. Do not cite "when available" for both halves.

**M2 MEDIUM: work candidate recall is misreported. Owner: orchestrator.**
- Where: `rule2-evaluation/README.md:81`, `evaluation-summary.md:66`, gate draft line 51 all say "No WORK section".
- `candidate-recall-report.json:44-67` and `:93-113` report CALIBRATION WORK 0.667 (4/6, missed `pair-2eec415c…` and `pair-af876276…`) and HELD_OUT WORK 1.0 (2/2).
- `pair-af876276…` is the one new MATCH, and candidate generation also missed it.

**M3 MEDIUM: the 83 label suggestions were mostly script-generated. Owner: orchestrator (wording); human accepts.**
- The record (`README.md:19`) says the suggestions came "with the assistant's written reasoning per pair".
- The script `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/03d3809f-a2ce-45ba-875a-bcd276e08c01/scratchpad/mk_sugg.py` suggested NON_MATCH/HIGH for all 59 R5 identity pairs unconditionally (`:31-42`). It applied one default NON_MATCH template to 12 of the 24 work pairs (`:22,28`). Only 12 work pairs got hand-written reasons (`:8-21`).
- So 71 of 83 suggestions are a fixed function of the generation rule's own selection criterion. The 22 calibration true negatives therefore largely measure agreement between two name/DOI-difference rules.
- No matcher output was read: the script reads only the two queues and ran at 14:17, before the resolver run at 14:25.
- This strengthens conditions 3 and 4; it is not leakage into matching. The scratchpad is outside the repository and temporary, so the script should be archived or its content summarised in the record.

**M4 MEDIUM: provenance and ownership of the 2026-11-10 code changes are not on record. Owner: orchestrator; human if the authorship is not an owner's.**
- The newest file in `agent-reports/` is dated Nov 7 12:57.
- `precondition3-endpoint-lookup-2026-11-10.md:19` says "The agent report is in agent-reports/", and gate draft lines 87 and 91 cite fail-before evidence in entity-resolution-engineer and test-engineer reports. None of these reports is saved.
- The scratchpad holds `edit1.py` to `edit5.py`. They rewrote `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala`, `Phase4JsonlExportSpec.scala` and `modules/hadoop/README.md` through Python, which bypasses the Write/Edit fences and the scalafmt hook (Known gap 1A).
- `edit4.py` filled the golden values (`works.jsonl` -> 158, the digest) from observed output.
- The scratchpad also holds `.bak` copies of the round-17 files.
- From the record I cannot tell which agent ran these, so CLAUDE.md rules 1 and 3 cannot be verified for these files.

**M5 MEDIUM: regenerating the queue changed held-out membership. Owner: orchestrator (wording).**
- Split v5/6 builds components over the whole queue (`Split.scala:47-52, 89`), so the 83 new pairs can bridge components.
- The 2026-11-08 split of 200 labels had 51 held-out pairs (`corrected-evaluation-report.md:29-30`). The 283-label split has 23, all from the original 200.
- So about 28 previously held-out pairs moved to calibration. Held-out is now 8.1% of the labels against a 60/40 design.
- `README.md:61,91` and gate condition 2 describe the split only as "frozen once / keys already assigned".
- This is arithmetic across two records, not checked pair by pair (the old split file is not on record).

**L1 LOW: "0 silent merges" is overstated. Owner: orchestrator.**
- Where: gate draft line 33.
- Cluster-level merges are not evaluated (`evaluation-report` `metricScope`; run manifest `knownLimits`, cross-work bridge). Suggested wording: "30 conflicts raised; canonical-ID uniqueness holds; transitive merges not evaluated".

**L2 LOW: HELD_OUT / WORK precision is not true by construction. Owner: orchestrator.**
- Where: gate condition 2; summary §7.1.
- One NON_MATCH label existed, so a false positive was possible; it was decided CONFLICT.
- Correct wording: vacuous in held-out identity, one negative in held-out work, 73 and 22 negatives in the calibration partitions.

**L3 LOW: the split hash cited is not the one the evaluation binds. Owner: orchestrator.**
- Where: gate draft line 42; summary line 14.
- Both give `b532ff17…`, the file-bytes hash. The evaluation binds `manifestSha256` `0e4ea729…` (`split-manifest-283.json:2553`). Cite both, as `corrected-evaluation-report.md` §2 did.

**L4 LOW: stale text in the gate draft and summary. Owner: orchestrator.**
- Draft line 9: "Two rows below are marked PENDING", but the sbt row is filled.
- Draft line 87: "sbt check … (round 57). N4 is with test-engineer; if it is not fixed…" is contradicted by line 91.
- Summary line 17 cites round 56.

**L5 LOW: no saved leakage-check output for the 283-label split. Owner: orchestrator.**
- Gate line 38 says "Split freeze reports no leakage", but no freeze-split or check-split output for `split-manifest-283.json` is saved. The 229-label split has `validate-and-freeze.log`.

**L6 LOW: the evaluation ran before the last code changes. Owner: orchestrator.**
- The resolver run was at 14:25. Intake changed at 14:48, Phase4Intake at 14:56, SourceRecords at 14:49. The evaluation was not re-run on the round-58 tree.
- By code reading the changes do not alter the outputs: in queue mode every record has file `queue`, so the file rank is constant. Say this in the record.

**L7 LOW: cross-file provenance in Intake. Owner: entity-resolution-engineer.**
- `Intake.scala:340`: the CONFLICTING_ENDPOINT detail says "first occurrence at line $at" without naming the file, although line numbers are per file.
- `:353` sorts by (line, pairId) and `:379` by (file-name string, …), not by `fileRank`. The order is deterministic, so this is cosmetic.

**L8 LOW: conflicting account of which queue the earlier metrics used. Owner: orchestrator.**
- `rule2-evaluation/README.md:103` says the earlier metrics came from a queue of about 666 pairs.
- `corrected-evaluation-report.md` §1 names the committed queue (`07c89330…`). Reconcile the two.

**I1 INFO.** `PipelineSpec.scala:211` compares two identical constructions: the Fixtures defaults are already empty (`Fixtures.scala:27,33`).

**I2 INFO.** `SourceRecords.scala:345`: a line that fails `ujson` parsing gets no reason counter.

**I3 INFO.** File timestamps are unreliable as a timeline. `IntakeDedupeSpec.scala` (mtime 2026-11-07 15:08:12) contains the round-17 N3 test, which by code reading fails without the 2026-11-10 fix.

**I4 INFO.** Moving `eval/Eval.scala` into `review/` remains a human decision.

**I5 INFO.**
- `ReviewPairsNegativesSpec` covers firing and non-firing for R5, W3, W4 and W5, keeps rule-1 pairs byte-identical, and checks determinism and empty labels.
- The yield counts are pinned from measured output.
- Untested boundaries: year delta exactly 5, Jaccard exactly 0.2, and R5 corroborated by venue alone.
- The `works.jsonl` count and digest are characterization pins (M4).

**Already-accepted items.** I agree with their dispositions except error analysis (M1). M3 adds detail to the label-provenance and easy-negatives items; it does not change the decision to accept them.

---

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P5-WO-FINAL-REVIEW-2, a read-only final review of Phase 5 before the human gate.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (all exit 0, none blocked):
- `ls -R` and `ls -lR` on the entity-resolution main source tree
- `ls -R` on `docs/agent-runs/phase-05`
- `ls -la` and `ls -laR` on the scratchpad, `queue-v2` and `resolve-q2`
- `ls -laT` on the entity-resolution module, the policy files, review-queue, review-queue-expanded-v1, golden, label artefacts, the phase-05 top level, agent-reports, repairs, supplemental-evaluation, the entity-resolution test and review-test directories, the Hadoop test directory, `Phase4JsonlExport.scala` and `build.sbt`
- `ls -la` on the round57/58 logs, the adversarial erpipeline directory and three specs
TEST RESULTS: not run (`sbt` is outside my allowlist). I relied on round 58 as quoted above.
VALIDATION RESULTS: I cross-checked the gate and summary numbers against `evaluation-report.json`, `candidate-recall-report.json`, the run `manifest.json` and `split-manifest-283.json`. Mismatches are in M2 and L3.
ASSUMPTIONS:
1. The scratchpad files are the ones the record's runs used: their sha256 values and run IDs match the reports.
2. My M5 arithmetic assumes the 2026-11-08 split was over the same 200 labels.
RISKS: no hook blocks. The scratchpad evidence (M3, M4) is temporary and outside the repository.
MANUAL ACTION REQUIRED: the human decides M1 and M3 wording, and decides M4 if the edits were not made by the owning agent.
BLOCKED-ON OWNER: orchestrator: M1-M5, L1-L6, L8 (record text, plus saving the missing reports and the leakage-check output). entity-resolution-engineer: L7.
BLOCKED-ON EVIDENCE: the round-17, P3-EXPORT, B1-NEGATIVES and N4 agent reports with fail-before output; the freeze-split or check-split output for `split-manifest-283.json`; an independent sha256 of `round58-orchestrator-sbt-check-final.txt`.
NEXT GATE: Phase 5 human gate (`docs/agent-runs/phase-05/human-gate.md`).

**Coverage.**
- Read in full: Intake, Phase4Intake, ResolveCli, Outputs, SafeJson, QueueIO, IndependenceSpec, Wo14ReviewSpec, IntakeDedupeSpec, ReviewPairsNegativesSpec, PolicySpec, the round-17 review, the gate draft, `evaluation-summary.md`, `rule2-evaluation/README.md`, `candidate-recall-report.json`, the run `manifest.json`, the precondition-3 note, the corrected evaluation report, human decisions, the location rule, `mk_sugg.py`, `edit1.py`, `edit4.py`, `edit5.py`.
- Sampled: Resolver (1-120), Policy (1-90), Pipelines, Adjudication and Eval headers, ReviewPairs (1-200), SourceRecords (230-370), Wo29ReviewSpec, PipelineSpec (150-259), Fixtures, ErpReviewToolsSpec (190-298), the ErpRound11BindingSpec header, EvaluateCli (1-140), Split (1-130), `evaluation-report.json` (1-2260, 2294-2413, 2860-2939), `split-manifest-283.json`, the round-58 log (1-30, 1180-1252), the queue line 1, the diagnostic report (560-599), the Hadoop agent report, `Phase4JsonlExportSpec` (1-40), `build.sbt` (120-179), `edit2.py`, `edit3.py`.
- Not read: Clusterer, Features, FeatureDefs, Similarity, IdRules, Views, NameParser, Normalizer, CjkNameKeys, the rest of Resolver and Pipelines, Labels, Evaluation, CandidateRecallTool, the bodies of ReviewCli and QueueSplit, the Phase4JsonlExport source, the ErpRound11BindingSpec changed sites, `run-status.md`, the module README, the label CSVs, `predictions.jsonl`, and core and Hadoop sources other than those named.
