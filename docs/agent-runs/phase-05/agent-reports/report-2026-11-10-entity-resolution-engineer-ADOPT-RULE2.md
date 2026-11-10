# Agent report: entity-resolution-engineer, P5-WO-ADOPT-RULE2

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript a00ed36b11cae5a64). The text below the rule is the agent's own words, unedited.

---

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P5-WO-ADOPT-RULE2. Make the committed queue under modules/entity-resolution/review-queue/ the rule-2 queue (bytes 33532e28…), produced by the committed builder. Keep batch-labels-reviewed.csv unchanged. Decide what happens to the batch files. Keep a frozen rule-1 copy. Re-measure the pins, update the README, and pass sbt check.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/review-queue-rule1/review-queue.jsonl
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/review-queue-rule1/review-queue-manifest.json
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/review-queue-rule1/review-queue-synthetic-excluded.jsonl
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/review-queue-rule1/review-sheet.csv
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/review-queue-rule1/labels-template.csv
(each a byte-exact copy of the rule-1 file previously in review-queue/; checked with `cmp`)

FILES MODIFIED:
- Queue data (replaced with builder output): modules/entity-resolution/review-queue/{review-queue.jsonl, review-queue-manifest.json, review-queue-synthetic-excluded.jsonl, review-sheet.csv, labels-template.csv}
- Tests, all under modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/:
  - review/HistoricalFixturesSpec.scala (rewritten)
  - review/ExpansionQueueSpec.scala
  - review/QueueSplitSpec.scala
  - review/ReviewPairsNegativesSpec.scala
  - review/Wo29ReviewSpec.scala
  - review/Round11ReviewSpec.scala
  - review/Round12ReviewSpec.scala
  - review/Round15ReviewSpec.scala
  - review/HeldOutRefusalSpec.scala
  - Round12ResolveSpec.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/README.md
- No main source, builder, rules, thresholds, pairId derivation or label file was changed.

COMMANDS RUN:
1. `sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue --repo-root /Users/ktran/Documents/GitHub/ScholarChain1 --out-dir <scratchpad>/adopt-rule2"`: exit 0, "wrote 5 files ...; main pairs 651".
2. `cmp` of each of the 5 outputs against scratchpad/queue-v2: all identical.
3. `sbt -batch entityResolution/test` with the new tests, BEFORE the files were placed: exit 1, Total 678, Failed 22. All 22 were the new or repointed pins; this is the failing-first evidence.
4. `mkdir review-queue-rule1`, then `cp -n` of the 5 rule-1 files from review-queue/ and `cmp`: exit 0.
5. `cp` of the 5 builder outputs from scratchpad/adopt-rule2 into review-queue/ and `cmp`: exit 0. Then `chmod 644 review-queue/*`, a mode-only no-op; no content change.
6. `sbt -batch entityResolution/test`: exit 1, Total 678, Failed 6 (the knock-on failures listed under pins below).
7. `sbt -batch entityResolution/test` after the fixes: exit 1, 1 failed. This run measured the A7 value.
8. `sbt -batch "entityResolution/testOnly ...Round12ResolveSpec"`: exit 1. This run measured the A7 pair IDs, which I then pinned.
9. `sbt -batch check`: exit 1. scalafmt reported 3 test files unformatted, because the format hook skipped them (scalafmt is not on PATH).
10. `sbt -batch "entityResolution/Test/scalafmtOnly <the 3 files>"`: exit 0. The diff was whitespace and line wrapping only (1 blank line, 2 wrapped lines).
11. `sbt -batch check`: exit 0.
12. `shasum -a 256` over every file in review-queue/ and review-queue-rule1/.

TEST RESULTS: `sbt -batch check` exit 0. Real output:
```
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648
[info] Passed: Total 680, Failed 0, Errors 0, Passed 679, Skipped 1
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[success] Total time: 311 s (0:05:11.0), completed Nov 10, 2026, 4:25:58 PM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
```
The suites are core 648, entity-resolution 680, adversarial 880, Hadoop 292 and meta-build 83, with 0 failed. The only change from the reference totals is entity-resolution: 661 to 680 (+19), with the same single skip (ER_FROZEN_SPLIT_MANIFEST is not set). The +19 tests:
- HistoricalFixturesSpec: 3 to 20 (+17).
- QueueSplitSpec: the labelled-split test now runs on both queues (+1).
- Wo29ReviewSpec: one NEW-5 test became two (+1).
- Round12ResolveSpec: one A7 test became two (+1).
- ExpansionQueueSpec, ReviewPairsNegativesSpec and the other specs: no change in count.

That gives +20, but the arithmetic is 661 + 19 = 680. One of my per-spec counts is probably off by one; I did not resolve which. The totals above are the real output.

VALIDATION RESULTS:
- The adopted queue bytes equal the required hash. review-queue.jsonl is 33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e. The manifest (cbf280b0…), labels-template (d7500ced…) and review-sheet (365f3562…) equal the pinned hashes. review-queue-synthetic-excluded.jsonl is 2e40230bedc10597b2c5aa1b58ab2bc5e805eb73c7f5c1a467953190f00f5c6f, which equals the scratch file.
- batch-labels-reviewed.csv is unchanged: 14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c, both before and after. It is now also pinned by a test.
- Final sha256 of every file:
  - review-queue/batch-labeling-sheet.csv 4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0
  - review-queue/batch-labels-reviewed.csv 14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c
  - review-queue/batch-labels-template.csv 5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be
  - review-queue/batch-manifest.json 80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e
  - review-queue/labels-template.csv d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc
  - review-queue/regeneration-log.jsonl 04b45feb64ab261a59e1e2fc7f4d5e42dd9a9b695c3cdb72df21af3249f23645
  - review-queue/review-queue-manifest.json cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024
  - review-queue/review-queue-synthetic-excluded.jsonl 2e40230bedc10597b2c5aa1b58ab2bc5e805eb73c7f5c1a467953190f00f5c6f
  - review-queue/review-queue.jsonl 33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e
  - review-queue/review-sheet.csv 365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357
  - review-queue-rule1/labels-template.csv 5b4352d27b9d0ce98810fe1bdc75767be888f8be59c6bbdd40f5e896aa6cd6f8
  - review-queue-rule1/review-queue-manifest.json 092b1bff0804b127e9ceb223c73dcd7d377aa005e8a2188b5531627b52b6c439
  - review-queue-rule1/review-queue-synthetic-excluded.jsonl 72e66961464c9b86f2888a116255c7e7b6e246e1dedbc41ed12b4e80d37a80db
  - review-queue-rule1/review-queue.jsonl 07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3
  - review-queue-rule1/review-sheet.csv ab81f1539c27a846e751aa21733e4f9c55c9ce1e0962076f482b5b1df57e006f
- Pins changed (old to new):
  - HistoricalFixturesSpec "review-queue.jsonl": was 07c89330… at review-queue/. That value now applies at review-queue-rule1/review-queue.jsonl; review-queue/review-queue.jsonl is pinned to 33532e28…
  - HistoricalFixturesSpec new pins: the 4 other adopted files (cbf280b0, d7500ced, 365f3562, 2e40230b); the 4 other rule-1 files (092b1bff, 5b4352d2, ab81f153, 72e66961); batch-labeling-sheet (4dc682da); the signed labels (14bd319c).
  - HistoricalFixturesSpec new checks: a fresh build equals the committed bytes for all 5 files; 651 pairs under rules/2 and 568 under rules/1; the batch manifest binds 07c89330, resolves to the rule-1 copy and is refused against the adopted queue; all 200 batch pairs are in the adopted queue; the 200 signed labels validate (200 accepted, 0 rejected) against both queues.
  - Batch-manifest and batch-labels-template pins: unchanged (80dc698f, 5678da85).
  - QueueSplitSpec: literal `568` becomes two tests, 651 on the adopted queue and 568 on review-queue-rule1. The labelled-split equality is asserted on both. The skipped ER_FROZEN_SPLIT_MANIFEST test now reads review-queue-rule1 (that 200-row split was frozen over rule 1); its `200` is unchanged.
  - ExpansionQueueSpec "frozen batch bytes": renamed to "the frozen batch bytes reproduce from the frozen rule-1 queue". The input moved to review-queue-rule1/review-queue.jsonl; the values (80dc698f, 5678da85, 4dc682da) are unchanged. A comment in the flag-off test was updated.
  - ReviewPairsNegativesSpec: the `Committed` baseline became `Rule1Frozen` (review-queue-rule1, 568) plus `Adopted` (review-queue, 651). The pairId recomputation runs on both. The rule-1 field-for-field test also asserts that the adopted file equals the builder output. One test name changed from "committed pair set" to "rule-1 pair set".
  - Wo29ReviewSpec NEW-5: the old test expected exit 1 on the committed queue. Its meaning changed after adoption, so it is now: "default run over the labelled committed queue is a byte-identical no-op", exit 0, the message "byte-identical rerun; nothing written", directory unchanged. The refusal path is kept as a new test: the temp copy is loaded with the rule-1 bytes, and the run must exit 1, mention labels and change nothing.
  - Round11ReviewSpec, Round12ReviewSpec, Round15ReviewSpec, HeldOutRefusalSpec: `queuePath` now points at review-queue-rule1 (Round12 also points `templatePath` at review-queue-rule1/labels-template.csv), because their batch-binding tests need the queue the batch is bound to. These specs now run exactly as they did before adoption. HeldOutRefusalSpec passed on the adopted queue too, but only because a second reason (the queue mismatch) also refused it, which hid the reason under test; repointing removes that.
  - Round12ResolveSpec A7: (0,0) on the committed queue became two tests. Rule-1 copy: (0,0), unchanged. Adopted queue, RE-MEASURED: 2 name-score flips and 0 outcome flips, pinned by pair ID: pair-59f95d9e46ea759fd9727e5f22e69782 ("Fangxin Liu | Qi Liu 0017") and pair-d6b926826513eb3dcefbf5a1b8314278 ("Fangzhou Liu 0005 | Qi Liu 0017"). Both are new R5 hard-negative candidates; neither is in the rule-1 queue or the signed labels.

ASSUMPTIONS:
1. Route used: I generated into a scratch directory outside the repo with the committed builder, then placed the files with `cp` and verified them with `cmp`. The CLI has no in-place route (in-place regeneration refuses because labels exist, and `--out-dir` refuses review-queue paths). The Write tool cannot reasonably reproduce exact bytes for a 1.75 MB file. All source and README edits used Edit/Write; the only shell writes are these data copies, the `mkdir`, and the scalafmt run (step 10).
2. Batch files: kept in place and unchanged, as the historical record of the batch selected from the rule-1 queue. To make the binding still resolve, the rule-1 queue is kept byte for byte in review-queue-rule1/ (the sibling, following the review-queue-expanded-v1 precedent and the work order's example). Moving or rewriting batch-manifest.json would break the hash binding, the attestation context and many tests.
3. Evaluation path: the rule-2 evaluation (docs/agent-runs/phase-05/verification/rule2-evaluation/README.md, read only) did not pass `--batch-manifest`, so it is unaffected. Supplying review-queue/batch-manifest.json together with the adopted queue is correctly refused, and this is now documented and tested.
4. regeneration-log.jsonl was not appended, because only the tool writes it and this was not a `--force-regenerate`. The README section "Adopted rule-2 queue" is the record of the adoption.
5. Historical README measurements dated before 2026-11-10 that name review-queue/review-queue.jsonl were not rewritten. A note in the README says they refer to the rule-1 bytes, now in review-queue-rule1/.

RISKS:
- No hook or permission block occurred.
- review-queue-rule1/ is not named `review-queue`, so the CLI's `--out-dir` refusal does not protect it. For example, `queue --out-dir modules/entity-resolution/review-queue-rule1` would overwrite it, since there is no filled label file and no binding json there. sbt check would catch this through the HistoricalFixturesSpec sha256 pins, but would not prevent it.
- A7 finding: name similarity depends on side order for 2 adopted R5 pairs. Decisions are unaffected (0 outcome flips), and the pipeline orders sides by id. The README says this asymmetry applies to names of 3+ tokens; these look like 2-token names plus a DBLP suffix. I did not investigate further or change any scoring.
- The data copies and the formatter run were shell writes, so the Write/Edit path fences did not apply to them (residual risk 1A).
- The entity-resolution total delta of +19 has a per-spec reconciliation I did not finish (see TEST RESULTS).
- The whole module is still untracked in git; nothing was committed.

MANUAL ACTION REQUIRED: The human should confirm the decision to keep the batch files in review-queue/ bound to the rule-1 queue, with the rule-1 copy in review-queue-rule1/, before signing the evaluation. Committing is left to the human or orchestrator.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Gold-set evaluation and match-policy review: a code-reviewer pass over the pin changes, then the human gate on the rule-2 evaluation, which the committed tree now reproduces (queue 33532e28…).
