# Phase 5 rule-2 evaluation (283 labels)

Written for: the human approver and the code reviewer. Assembled by the orchestrator on 2026-11-10. Evidence only; no gate claim.

## What this run is

The human chose route B on 2026-11-10: regenerate the review queue with negative-candidate rules so precision can be measured per task. `entity-resolution-engineer` added four rules (`review-queue-rules/2`), the orchestrator regenerated the queue, the assistant suggested labels for the 83 new candidates, and the labeler approved all 83 in conversation ("i approve all your suggestion"). This directory holds the resulting evaluation.

## Label provenance (read before citing any number)

| File | Rows | MATCH | NON_MATCH | sha256 |
|---|---:|---:|---:|---|
| `combined-labels-283.csv` (evaluated) | 283 | 187 | 96 | `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16` |
| `modules/.../batch-labels-reviewed.csv` (part 1, unchanged) | 200 | 186 | 14 | `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c` |
| `rule2-labels-approved.csv` (part 2, new) | 83 | 1 | 82 | `41c321917d6560a131c9838515002faac461e575f530cc04b525d5e97e87ec11` |

**All 283 labels were proposed by a model and reviewed by the human labeler.** They are human-reviewed; they are not independently produced. Two facts, both recorded:

1. **Origin.** Every label began as a model suggestion. Part 1's suggestions are preserved beside the labeler's decisions in `drafts/human-actions/REVIEW-21-200.md` and `.../ai-assisted-review-01/REVIEW-01.md`. Part 2's suggestions are in `drafts/human-actions/PREPARED-suggestions-rule2-negatives-2026-11-10.csv`, produced by the orchestrator's script `../scratch-scripts-2026-11-10/mk_sugg.py`. **Correction (final review M3):** an earlier version of this line said the suggestions came "with the assistant's written reasoning per pair". That overstated it. 71 of the 83 came from fixed templates: all 59 identity pairs received `NON_MATCH`/`HIGH` from one template, and 12 work pairs shared one default reason; only 12 work pairs had individually written reasons. The labeler's signed addendum (`../../human-gate-label-provenance-283-addendum.md`, 10 November) records the same correction against the signed provenance record. **Who wrote the label files** (corrected after post-acceptance review A3): no agent decided a label, but the orchestrator wrote `rule2-labels-approved.csv` itself, converting the labeler's single approval of the suggestion sheet into label rows with one timestamp and a generated note. The part-1 file `batch-labels-reviewed.csv` was produced in the labeling sessions of 8 November and has not been changed since.
2. **Review.** The labeler states that they reviewed every one of the gold labels themselves (stated to the orchestrator on 2026-11-10). The labeler's own attestation is the authority for this; no agent can verify it. For part 1 the per-pair decisions, including overrides, are recorded in the worksheets. For part 2 the approval reached the orchestrator as a single statement covering all 83 rows rather than as 83 separate records, so the artifacts show one approval event; the labeler's attestation covers the review behind it.

The `notes` column of `rule2-labels-approved.csv` was written before this attestation and describes part 2 as approved in bulk. It is left as written rather than edited after the fact; this section is the fuller account.

Effect on the gate: with the labeler's attestation, the README gate item "gold labels are human-reviewed" is **MET**. What remains is that the labels are not independently produced, which bears on independence between the labels and the matcher being measured, not on whether review took place. That limit is recorded in "What is still NOT established" below and belongs in the final report.

The signed 200-row file and its attestation (`human-gate-label-provenance.md`) are untouched; this run does not alter them.

## Commands (all reproducible from committed data)

```text
# 1. Phase 4, local, over the committed samples (see ../precondition3-endpoint-lookup-2026-11-10.md
#    for the full command; deterministic run id run-b0a79192d40ed5333bdd078e11be8650)
# 2. JSON-lines export, four files (works.jsonl is new: hadoop-jsonl-export/2)
# 3. Queue regeneration, rule 2, into a scratch directory
sbt "entityResolution/runMain ...ReviewCli queue --repo-root . --out-dir <S>/queue-v2"
# 4. Frozen split over the 283 labels
sbt "entityResolution/runMain ...ReviewCli freeze-split --queue <S>/queue-v2/review-queue.jsonl \
  --labels combined-labels-283.csv --out split-manifest-283.json"
# 5. Resolver, QUEUE mode (required: evaluate binds the run to the queue by sha256)
sbt "entityResolution/runMain ...ResolveCli --queue <S>/queue-v2/review-queue.jsonl --out-dir <S>/resolve-q2"
# 6. Evaluation
sbt "entityResolution/runMain ...ReviewCli evaluate --queue ... --labels ... --split-manifest ... \
  --run-dir <S>/resolve-q2/run-0109b636da94fba846cb97d3dc893c64 --out-dir <S>/eval-q2"
# 7. Candidate recall, with the ALL-SOURCE lookup
sbt "entityResolution/runMain ...ReviewCli candidate-recall --queue ... --labels ... --split-manifest ... \
  --works <S>/p3-jsonl/selected-works.jsonl --all-source-works <S>/p3-jsonl/works.jsonl \
  --match-candidates <S>/p3-jsonl/match-candidates.jsonl --run-dir ... --out-dir <S>/recall-q2"
```

Queue: 651 pairs, `ruleVersion review-queue-rules/2`, sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`. All 568 rule-1 pairIds are still generated and all 200 existing labels still join (verified: 200/200). Resolver run: identity input 516, accepted 369, rejected 19, unresolved 123, conflict 5, invalid 0; work input 135, accepted 104, rejected 3, unresolved 3, conflict 25, invalid 0. Evaluation `status VALID`, `heldOutValid true`, `invalidReasons []`.

## Split (`split-manifest-283.json`, `entity-work-grouped-split/6`, calibration 60%)

| Partition | Task | MATCH | NON_MATCH |
|---|---|---:|---:|
| CALIBRATION | RESEARCHER_IDENTITY | 141 | 73 |
| CALIBRATION | WORK_RESOLUTION | 24 | 22 |
| HELD_OUT | RESEARCHER_IDENTITY | 18 | **0** |
| HELD_OUT | WORK_RESOLUTION | 4 | 1 |

283 decisive, 0 UNSURE excluded. The split assigns partitions by work-grouped component key; it was frozen once and was NOT re-run with another seed or percentage to move labels between partitions.

**Held-out shrank, and this run caused it (final review M5).** The split builds its components over the whole queue, not only over labelled pairs. Regenerating the queue added 83 pairs that join previously separate components, so pairs whose components now connect to calibration-assigned keys moved to calibration. The 2026-11-08 split of the 200 original labels had 51 held-out pairs (`../corrected-evaluation-report.md`); this 283-label split has 23, all from the original 200. Held-out is therefore 8.1% of the labels against a 60/40 design. This is arithmetic across two records; the 2026-11-08 split file is not on record, so it was not checked pair by pair.

## Results (`evaluation-report.json`)

| Partition / task | n | Precision | Recall | F1 | TP | FP | TN | FN | Coverage |
|---|---:|---|---|---|---:|---:|---:|---:|---|
| CALIBRATION / RESEARCHER_IDENTITY | 214 | 1.0 (103/103) | 0.7305 (103/141) | 0.8443 | 103 | 0 | **19** | 0 | 0.5701 (122/214) |
| CALIBRATION / WORK | 46 | 1.0 (18/18) | 0.75 (18/24) | 0.8571 | 18 | 0 | **3** | 0 | 0.4565 (21/46) |
| HELD_OUT / RESEARCHER_IDENTITY | 18 | 1.0 (14/14) | 0.7778 (14/18) | 0.875 | 14 | 0 | **0** | 0 | 0.7778 (14/18) |
| HELD_OUT / WORK | 5 | 1.0 (2/2) | 0.5 (2/4) | 0.6667 | 2 | 0 | **0** | 0 | 0.4 (2/5) |

Zero false positives in every partition. Zero false negatives **under the report's narrow definition** (a labelled MATCH that was REJECTED); but 50 labelled MATCH pairs were missed by being left UNRESOLVED or raised as CONFLICT, and the recall figures above count them as misses. See `false-negative-analysis.md`.

Split binding: the evaluation binds the split's `manifestSha256` `0e4ea72939e2829a83482e973c06cff9fde3591c6da19a178dfeeacf23776175`; the split file's byte hash is `b532ff17a589c692763022e9252147e1f8de7dfc99211ba91dcf16005e1cf58d`. Both identify the same frozen split (final review L3).

## Candidate-generation recall (`candidate-recall-report.json`, `lookupSource: allSource`)

| Partition / task | Gold MATCH | endpointNotInWorks | collapsedSameId | Evaluated | Recalled | Recall |
|---|---:|---:|---:|---:|---:|---|
| CALIBRATION / RESEARCHER_IDENTITY | 141 | **0** | 108 | 33 | 25 | 0.758 (25/33) |
| HELD_OUT / RESEARCHER_IDENTITY | 18 | **0** | 11 | 7 | 7 | 1.0 (7/7) |
| CALIBRATION / WORK_RESOLUTION | 24 | **0** | 18 | 6 | 4 | 0.667 (4/6) |
| HELD_OUT / WORK_RESOLUTION | 4 | **0** | 2 | 2 | 2 | 1.0 (2/2) |

`endpointNotInWorks` is **0**, against 113 of 114 calibration pairs and all held-out pairs previously. 48 evaluable pairs (40 identity, 8 work) against roughly 1 before. This closes precondition 3 and supersedes BOTH earlier figures (the "1 evaluable pair" of `../corrected-evaluation-report.md` and the "47 of 186" in the gate record); neither was measured with the all-source lookup, which did not exist.

**Correction (final review M2):** an earlier version of this section said "No WORK section is reported". That was wrong: the report keys the task as `WORK_RESOLUTION` and the orchestrator's extraction looked up `WORK`, so it skipped the section. Work candidate recall is calibration 0.667 (4/6) and held-out 1.0 (2/2). Most work MATCH pairs are same-DOI and collapse to one Phase 4 work ID (`collapsedSameId` 18 and 2), so only 8 are evaluable. One of the two calibration misses is `pair-af876276253d819eb3d0c1fa359127f2`, the single MATCH among the 83 new candidates, which candidate generation also missed.

## What improved, stated precisely

1. **Work resolution has measured negatives for the first time.** Calibration work went from 0 to 22 NON_MATCH labels, 3 of them decided as true negatives. Before this run no false positive was observable for work resolution at all.
2. **Calibration identity true negatives went from 8 to 19.**
3. **Candidate recall became measurable** and is reported with denominators.

## What is still NOT established

1. **HELD_OUT / RESEARCHER_IDENTITY has no NON_MATCH label**, so its precision of 1.0 remains true by construction, exactly as before this run. The 83 new negatives all landed in CALIBRATION, and held-out shrank from 51 to 23 pairs (see Split above). This was not fixed, and re-running the split with another seed to move them would be split-shopping and was not done. **HELD_OUT / WORK is different** (final review L2): it has one NON_MATCH label, so a false positive was possible there; the resolver decided it CONFLICT rather than REJECTED, so TN is 0. Precision there is untested in practice but not vacuous by construction.
2. **HELD_OUT / WORK has one NON_MATCH label and it was decided CONFLICT, not REJECTED**, so TN is 0 and precision there is untested in practice, though not vacuous (see item 1). n is 5.
3. **Error analysis: the false-positive half has nothing to analyse; the false-negative half does** (corrected after final review M1). No labelled NON_MATCH was accepted anywhere, so no false positive exists. The 50 missed matches are analysed in `false-negative-analysis.md`: all 8 work misses are one cause (ACM and IEEE DOIs for one paper raised as CONFLICT), and the 42 identity misses split into four causes, none of them an outright rejection.
4. **The negatives are easy, not hard.** Every one of the 82 differs in given name (identity) or in DOI, title and author list (work). The matcher decides on identifier and DOI equality, so rejecting them is not a demanding test. Precision 1.0 with 19 and 3 true negatives is a real measurement over an undemanding sample, not evidence that the matcher resists hard cases.

4b. **Labels are not independent of the matcher.** The labels were model-proposed and human-reviewed (see Label provenance). A reviewing step shares the anchor of the proposal it reviews, so agreement between the labels and the matcher is not fully independent evidence; where a proposing model and the matcher would err alike, review may not catch it. This does not affect the "gold labels are human-reviewed" gate item, which the labeler's attestation satisfies.
5. **The system mostly abstains on negatives rather than rejecting them.** Of 73 calibration identity non-matches, 53 were UNRESOLVED and only 19 were rejected. Of 22 calibration work non-matches, 16 became CONFLICT and 3 were rejected. Coverage is 0.46 to 0.78. The honest summary is that the matcher avoids false positives largely by declining to decide.
6. **The probabilistic path still accepts nothing** and `LLM_ADJUDICATED` is still empty (no provider). Thresholds remain uncalibrated.
7. **No CJK coverage.** The samples contain no CJK author names.

## Reproducibility note on the earlier figures

**Correction (final review L8).** An earlier version of this section said the previous metrics came from a queue of about 666 pairs that "could not be identified or reproduced". That was wrong on both counts and conflated two earlier evaluations. Both are identifiable from committed files:

| Evaluation | Labels | Queue | Queue sha256 |
|---|---|---|---|
| 2026-11-08, `../corrected-evaluation-report.md` | the signed 200 | the rule-1 queue, 568 pairs; it was then at `modules/entity-resolution/review-queue/review-queue.jsonl` and is now preserved at `modules/entity-resolution/review-queue-rule1/review-queue.jsonl` | `07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3` |
| 2026-11-09, `../supplemental-evaluation/` | a 229-row set | the committed expansion-included queue, `modules/entity-resolution/review-queue-expanded-v1/review-queue.jsonl`, 666 pairs (541 identity, 125 work) | `47b5a131ef247d8f8f21adc8dd308d6237ca794a1f24ad7ac4166e606db38bb7` |

They are superseded because they evaluated different label sets on different queues, not because their inputs are unknown. Every number in this directory comes from the 283-label set on the rule-2 queue. The gate record's results should cite this run, not mix it with either earlier one.

## Files

`combined-labels-283.csv`, `rule2-labels-approved.csv`, `split-manifest-283.json`, `evaluation-report.json`, `predictions.jsonl`, `candidate-recall-report.json`, `review-queue-manifest-rule2.json`. The evaluation was first run on a regenerated queue in the session scratch directory. That queue has since been adopted as the committed queue: `modules/entity-resolution/review-queue/review-queue.jsonl` is now the 651-pair rule-2 queue (`33532e28…`), byte-identical to the evaluated one, and the 568-pair rule-1 queue is preserved in `modules/entity-resolution/review-queue-rule1/`. The final-tree re-run against the committed queue is in `final-tree/`.

## Not done by this run

No label was created or changed by an agent; the 83 were approved by the labeler. No commit, no Phase 6, no gate claim. The re-run of this evaluation on the committed queue and final tree is recorded in `rerun-final-tree.md`; results are identical.

## False negatives

`false-negative-analysis.md` in this directory analyses all 50 missed matches (final review M1) and gives 14 worked examples.
