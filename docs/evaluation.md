# Evaluation of ScholarChain

This page reports the Phase 16 evaluation required by the course assignment (["Phase 16"](course-assignment.md#phase-16-evaluate-data-quality-retrieval-answers-and-the-agentic-factory), groups 1 to 7). It was written after the raw output was frozen, and it adds no measurement of its own. Numbers come from six places only: the frozen Phase 16 output [frozen], the local preflight [p0], the human rating sheet [sheet], the Phase 15 frozen and derived files [p15x] [p15d], the records that approved the runs, and one **post-hoc** comparison of ER files [er-fields], marked as post hoc wherever it is used. Two counts in section 13 (commands 5 and 7) were also made after the suite, so they are post-hoc counts like that comparison.

**Added after the Phase 16 gate (2026-11-24, P17-WO-06b, review P17-WO-08 A findings 3 and 17).** The definition of leak-free (section 1.2), the timed EMR releases (section 6.1, from [p15d]), item 14 of section 9, item 13 of section 11 and the first missing-data line of section 12. They add no measurement. Their extra sources are the two Phase 13b human records [g13a] and [split7] and the review [r13b7]. No evaluation was rerun.

Each group has two parts. **Measured facts** holds numbers and names the file and field each came from. **Interpretation** is opinion about those numbers and introduces none. Names in square brackets are defined in section 14. Field names such as `byPath.HELD_OUT` are JSON paths. Percentages are rounded to two decimals except where shown, intervals to four decimals at most. All times are UTC.

## 1. How to read this page

### 1.1 The runs and the freeze

| Run | What it did | Commit; record | UTC (2026-11-24) | Status |
|---|---|---|---|---|
| `p16-er-held-out` | The one held-out entity-resolution run, with the model path | `fa940f0`; [rec-held] | 13:09:20 to 13:11:31 | **SUCCEEDED**, exit 0; 48 model calls of at most 114 |
| `p16-evaluation` | Offline suite, groups 1 to 7 except the held-out run | `1020cc9`; [rec-eval] | 15:02:59 to 16:07:18 | **FAILED**, exit 1; 12 of 14 steps exited 0, `replay-1` and `replay-2` exited 1; not retried |
| `p16-replay` | Only the two local replays and their comparison | `313fc0f`; [rec-replay] | 16:58:46 to 17:04:30 | **SUCCEEDED**, exit 0 |

Source: `runner/run-record.json` (`commitSha`, `startedAt`, `endedAt`, `status`, `exitCode`, `totalQueries`) and `raw/steps.jsonl` of each run under [frozen]. The two offline runs made no AWS and no model call (`raw/run.json`, `awsCalls`, `modelCalls`).

The freeze is [frozen], with `FROZEN-SHA256SUMS` (sha256 `224c5a9549b50bcc0e8b2de132221765da6ce9a43fe00ff4eebb7dd8013ed2f6`). All 320 lines verified before writing (command 1). Files too large for the repository are named by sha256 in each run's `LOCAL-ONLY-SHA256SUMS`. The metric definitions were fixed before the run in [suite] (sha256 `3a730617400d20048bdf315ab937b696c355797d04bbb4efa05f9a89a1f9b17a`, named in [rec-eval]). In the paths below, `S/` means `frozen/p16-evaluation/raw/suite-run-01/`.

### 1.2 Benchmark versions

| Benchmark | Version | Content |
|---|---|---|
| E query set | `experiment-queryset/5`, sha256 `3bb3126e…a0ec5e5` | 42 questions: 24 graph-style, 10 text-style, 8 unsupported by design. 34 are labelled |
| ER split | `entity-work-grouped-split/7`, FROZEN, manifest sha256 `5425fc49…f52bb` | 283 labelled pairs, 114 held out, 77 of those leak-free |

**Leak-free** means "HELD_OUT pairs none of whose group keys appears on a CALIBRATION pair (from the frozen split manifest)" ([held-report], `definitions.leakFree`). Group keys are entity and work keys.

Source: [suite], `benchmark.eQuerySet` and `benchmark.erGoldSet`. The E labels are the DBLP authors of each question's source record, produced by a fixed rule and not by any model output. code-reviewer reviewed the rule and found that gate 1 holds [review-b]. The human's record states that all 42 labels were checked against their source keys and are correct [rec-eval].

### 1.3 Statistics

Proportions have Wilson 95 % intervals. Means over questions have percentile-bootstrap 95 % intervals (10,000 resamples, seed 16016). Percentiles use nearest rank. The suite states that units cluster, so its intervals are optimistic ([suite], `statistics`). Where only one run exists, this page says "one run".

## 2. Group 1: entity resolution

### 2.1 Measured facts

**Held-out results (one run, used once).** Unresolved and conflict pairs count as misses. No pair lacked a decision, so end-to-end recall equals recall.

| HELD_OUT cell | n (match / non-match) | TP | FP | TN | FN | Unresolved | Conflict | Precision | Recall | F1 |
|---|---|---|---|---|---|---|---|---|---|---|
| Researcher identity | 94 (64 / 30) | 56 | 0 | 27 | 0 | 9 | 2 | 1.0000 (56/56) [0.9358, 1.0000] | 0.8750 (56/64) [0.7723, 0.9353] | 0.9333 |
| Work resolution | 20 (11 / 9) | 7 | 0 | 5 | 0 | 0 | 8 | 1.0000 (7/7) [0.6457, 1.0000] | 0.6364 (7/11) [0.3538, 0.8483] | 0.7778 |
| Identity, leak-free subset | 57 (56 / 1) | 50 | 0 | 1 | 0 | 6 | 0 | 1.0000 (50/50) [0.9287, 1.0000] | 0.8929 (50/56) [0.7853, 0.9500] | 0.9434 |
| Work, leak-free subset | 20 (11 / 9) | 7 | 0 | 5 | 0 | 0 | 8 | 1.0000 (7/7) [0.6457, 1.0000] | 0.6364 (7/11) [0.3538, 0.8483] | 0.7778 |

Source: [held-report], `results.HELD_OUT` and `leakFreeHeldOut` (`confusion`, `precision`, `recall`, `f1`). F1 has no interval because it is not a binomial proportion (the report's note). The CALIBRATION cells are in the same file and are not held out.

**Metrics by matching path (held out).** This table includes the model row (D2b).

| Task, path | n (match / non-match) | TP | FP | TN | FN | Unresolved | Conflict | Precision | Recall |
|---|---|---|---|---|---|---|---|---|---|
| Identity, EXACT_IDENTIFIER | 5 (4 / 1) | 3 | 0 | 0 | 0 | 0 | 2 | 1.0000 (3/3) [0.4385, 1.0000] | 0.7500 (3/4) [0.3006, 0.9544] |
| Identity, DETERMINISTIC_BIBLIOGRAPHIC | 43 (38 / 5) | 38 | 0 | 5 | 0 | 0 | 0 | 1.0000 (38/38) [0.9082, 1.0000] | 1.0000 (38/38) [0.9082, 1.0000] |
| Identity, PROBABILISTIC | 9 (7 / 2) | 0 | 0 | 0 | 0 | 9 | 0 | n/a (0/0) | 0.0000 (0/7) [0.0000, 0.3543] |
| Identity, LLM_ADJUDICATED | 37 (15 / 22) | 15 | 0 | 22 | 0 | 0 | 0 | 1.0000 (15/15) [0.7961, 1.0000] | 1.0000 (15/15) [0.7961, 1.0000] |
| Work, EXACT_IDENTIFIER | 15 (11 / 4) | 7 | 0 | 0 | 0 | 0 | 8 | 1.0000 (7/7) [0.6457, 1.0000] | 0.6364 (7/11) [0.3538, 0.8483] |
| Work, DETERMINISTIC_BIBLIOGRAPHIC | 2 (0 / 2) | 0 | 0 | 2 | 0 | 0 | 0 | n/a (0/0) | n/a (0/0) |
| Work, LLM_ADJUDICATED | 3 (0 / 3) | 0 | 0 | 3 | 0 | 0 | 0 | n/a (0/0) | n/a (0/0) |

Source: [held-report], `byPath.HELD_OUT`. F1 per path is in the same file.

**LLM abstention and failures (held out).** The model was Claude Haiku 5.5. Identity: 45 pairs sent; 15 accepted, 22 rejected, 1 abstained, 7 failed closed (`LLM_MALFORMED`; 5 match pairs and 2 non-match pairs). 1 further pair was skipped by the cross-script guard. Work: 3 sent, 3 rejected. The two LLM rows above score only the 40 pairs the model accepted or rejected. The 7 failures and the abstention stay unresolved and are scored in the PROBABILISTIC row. Source: [held-report], `byPath.HELD_OUT.*.LLM_ADJUDICATED.adjudicationOutcomes`. Every failure has the detail "rationale too long" ([held-adj], `detail`). Phase 15 counters: A2-r5 had 91 decided, 9 failed closed, 24,693 skipped for the call budget; B2 had 91, 9 and 23,440 (`S/1-entity-resolution/er-summary.json`, `coverage.*.llm`). The suite lists 8 test-name pattern matches for "abstain" and "fail closed" (`abstentionTests`). Not all are about the model: one reads a label file, one checks a version value and one loads a fixture. The classes that hold them all report 0 failed in the fresh-clone log [log]; that log prints class results, not test names.

**Run disclosures (held out).** A WO-01 test launched the real held-out command once on 2026-11-24 at about 04:27 local, with no credentials and no record. It stopped at the precheck and wrote no claim ([run-status]; [review-c]). Review C says, by code reading, that it was refused at the missing evaluation record, before the git, claim and dry-run steps ([review-c]); the dry run is the in-memory pass. The precheck holds a rule-only in-memory pass by design ([run-status], WO-01b repair round 1). The run record shows one run, not retried, and one run claim exists; no second scored run is recorded. After the claim, `tests/run_tests.sh` ran twice; only refusals resulted, and the held-out raw files were verified again as unchanged ([wo03]).

**Error analysis (held out).** 0 false matches, 0 false non-matches, 12 missed matches: 8 identity and 4 work ([held-report], `heldOutErrors`). The cause classes were assigned here from each entry's features and reason codes.

| Cause class | Pairs | Evidence |
|---|---|---|
| The model reply failed the format check, so the pair stayed unresolved | 5 identity | `llm` is `FAILED_CLOSED:LLM_MALFORMED`; scores 0.5583 to 0.7174, inside the unresolved band (accept 0.8, reject 0.3) |
| An identifier conflict vetoes the match although names or titles agree | 1 identity (ORCID), 4 work (DOI) | `reasonCodes` `EXACT_ID_CONFLICT`; the 4 works have `title.similarity`, `year.distance` and `author.overlap` at 1.0 |
| The model abstained | 1 identity | `llm` is `abstain`; score 0.5570 |
| Different scripts, so the model was not asked | 1 identity | `GUARD_DIFFERENT_SCRIPT_SETS`; score 0.4736 |

**Coverage and unresolved rate on real data.** These are counters, not gold metrics. Decided = input minus invalid minus overflow.

| Run, task | Input | Invalid | Overflow | Decided | Coverage | Unresolved | Conflict |
|---|---|---|---|---|---|---|---|
| A2-r5, identity (10k) | 52,882 | 27,126 | 0 | 25,756 | 4.47 % [4.23, 4.73] | 95.52 % [95.26, 95.77] | 0.00 % (1 pair) |
| A2-r5, work (10k) | 465,985 | 22 | 365,963 | 100,000 | 11.01 % [10.82, 11.21] | 0.18 % [0.16, 0.21] | 88.81 % [88.61, 89.00] |
| B2, identity (50k) | 718,765 | 264,810 | 353,955 | 100,000 | 69.485 % [69.20, 69.77] | 23.01 % [22.75, 23.27] | 7.50 % [7.34, 7.67] |
| B2, work (50k) | 55,408 | 6 | 0 | 55,402 | 15.24 % [14.94, 15.54] | 0.82 % [0.75, 0.90] | 83.94 % [83.63, 84.24] |
| P0 local, identity (10k, no model) | 52,882 | 27,126 | 0 | 25,756 | 4.44 % [4.19, 4.70] | 95.56 % [95.30, 95.80] | 0.00 % (1 pair) |
| P0 local, work (10k, no model) | 465,985 | 22 | 365,963 | 100,000 | 11.01 % [10.82, 11.21] | 0.18 % [0.16, 0.21] | 88.81 % [88.61, 89.00] |

Source: `S/1-entity-resolution/er-summary.json`, `coverage.<run>.tasks` (`counters`, `coverage`, `unresolvedRate`, `conflictRate`); the production decisions by path are in `decisionsByPathProduction`. That file's `heldOut` section says "NOT RUN", because the offline suite ran without the held-out report. The held-out run manifest also keeps a general notice, "No real model was called; real-model metrics: NOT RUN" [held-manifest]. The call log and `held-out-run.json` (`reportProviderCalls` 48, 48 `model_call` lines with HTTP 200) show that the model was called.

### 2.2 Interpretation

- No held-out pair was accepted or rejected wrongly. The sets are small, so the lower interval bounds matter more than the point values, above all for works.
- The cost of that precision is recall. Most misses are refusals: identifier vetoes, malformed model replies, an abstention and a guard. The work recall is low because DOI conflicts veto pairs whose titles, years and authors agree.
- The LLM row is perfect only on the pairs the model decided. It says nothing about the pairs the model failed on, and the row is too small to claim a general accuracy.
- The leak-free identity subset holds one non-match, so it says almost nothing about false matches on pairs that share no group key with calibration.
- On real data most identity pairs stay unresolved at 10k, and most work pairs are conflicts. No gold labels exist for those pairs, so whether the conflicts are right is not measured.

## 3. Group 2: graph correctness

### 3.1 Measured facts

The graph is the local 10k Spark output of P0 (`run-1312cff6955d76b0bd27baf2978f972d`), not the deployed Neptune graph. It has 11,096 researchers, 10,553 works, 54 venues, 101 topics and 239 institutions; 11,702 AUTHORED, 6,893 COAUTHORED_WITH, 10,514 PUBLISHED_IN, 120 HAS_TOPIC and 0 AFFILIATED_WITH edges; and 7,250 edge-support rows (`S/2-graph-correctness/graph-correctness.json`, `counts`).

| Check | Result [95 % CI] | Field |
|---|---|---|
| Referential integrity: AUTHORED, COAUTHORED_WITH, PUBLISHED_IN, HAS_TOPIC, edge-support rows | 11,702/11,702, 6,893/6,893, 10,514/10,514, 120/120, 7,250/7,250; lower bounds 0.9997, 0.9994, 0.9996, 0.9690, 0.9995 | `referentialIntegrity` |
| Referential integrity: AFFILIATED_WITH | not applicable (0 edges) | same |
| Coauthor-edge support, all four conditions together | 6,893/6,893 [0.9994, 1.0000] | `coauthorEdgeSupport.allConditions` |
| Duplicate rate, IDs of every label and coauthor endpoint pairs per window | 0 in each | `duplicateRate` |
| Works that share title and year under different IDs (indicator only) | 47 groups, 98 works | `duplicateRate.Work.sameTitleAndYearGroups` |
| Orphan rate, Researcher and Venue | 0/11,096 and 0/54 | `orphanRate` |
| **Orphan rate, Work (no author)** | **3,195/10,553 = 30.28 %** [0.2941, 0.3116]; all 3,195 have author count 0 | same |
| **Orphan rate, Topic** | **67/101 = 66.34 %** [0.5667, 0.7480] | same |
| **Orphan rate, Institution** | **239/239 = 100 %** [0.9842, 1.0000] | same |
| Spark invariants in the P0, A3-r5 and B3 manifests | 110 checked in each, 0 failures in each | `phase15Counters` |

**Known small-graph tests: test-name pattern matches.** 18 Spark test names match the suite's keyword patterns for degree (2), components (4), paths (8), communities (4), bridges (7) and k-core (3); one name can match several. Some matches are not graph-analysis tests: `LoaderExportSpec` line 393, `RepairP15WrongFsSpec` line 141 and `RepairR3Spec` line 159 match "path" because they are about file paths, and `RepairR3Spec` lines 27 and 138 test configuration hashes. So the counts are upper bounds, and this page gives no smaller count. Source: `knownSmallGraphTests` (`tests`, `categoryPatterns`). All seven test classes that hold them finished with 0 failed in the fresh-clone log [log]. The log shows class results, not test names.

**Sampled provenance audit: done by script.** `graph_correctness.py` picked 20 of 86 evidence items by hash order (9 identity, 7 metric, 4 coauthor-edge items). All 20 are valid against the local graph, and none was absent from it. The 11 items that carry a work were traced to the pinned DBLP extract: in 11 of 11 the record exists, its year equals the work's year and the researchers are among its authors. The 9 identity items carry no work, so they were checked against the local graph only. Source: `provenanceAudit` and `S/2-graph-correctness/provenance-audit-sheet.csv`. No person added a verdict.

**Local graph against A3-r5.** 337 compared rows: 242 equal and 95 different. The different rows are 64 content hashes, 26 record counts, the run ID and 4 text fields. Researcher nodes are 11,090 in A3-r5 and 11,096 locally (`p0-local-preflight/spark/compare-phase15.json`). On the Hadoop side, 82 rows: 81 equal, 1 different, the `config` row, where the local side lists two newer keys (`p0-local-preflight/hadoop/compare-phase15.json`).

**Synthetic ORCID records in the measured graph.** The ORCID inputs are synthetic by design, and no real ORCID record is committed (`datasets/dataset-manifest.yaml`, the `sample_redistribution` line of the ORCID section; [experiments.md](experiments.md) sections 1.2 and 6). The measured local graph holds 5 Work rows of 10,553 with an `orcid-work:9999-…` ID. Five AUTHORED rows and four PUBLISHED_IN rows name one. One such pair is in the frozen title indicator (`duplicateRate.Work.sameTitleAndYearGroups.examples`). The row counts were read from the local Neptune CSV files (command 7), which are **local only**: they sit under the gitignored `target/`, and P0's checksum list [p0] is what names them. Their effect on the rates above was not computed.

### 3.2 Interpretation

- The edges that exist are internally consistent and fully supported by works. The weak point is completeness: works without authors, topics without links and institutions without affiliations.
- Institution questions cannot be answered from this graph, because it holds no affiliation edge.
- The zero duplicate rate holds for identifiers only. The title indicator suggests that some works may still be duplicated under different IDs.
- The graph measured is close to the deployed one but not identical to it.

## 4. Group 3: retrieval

### 4.1 Measured facts

Scored: 34 labelled questions of E-r2 (one run). Graph-only, vectors-only and fused are three views of one fused retrieval per question, not three independent systems (`ablationNote`). The headline leaves out the 9 connection questions. An empty list scores 0. Recall@K and precision@K exist for K = 1, 3, 5, 10; K = 1 and 5 are shown.

| Stratum (n) | Mode | Recall@1 | Recall@5 | Precision@1 | Precision@5 | MRR |
|---|---|---|---|---|---|---|
| Headline (25) | graph-only | 0.600 [0.400, 0.800] | 0.600 [0.400, 0.800] | 0.600 [0.400, 0.800] | 0.296 [0.192, 0.400] | 0.600 [0.400, 0.800] |
| Headline (25) | vectors-only | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 |
| Headline (25) | fused | 0.600 [0.400, 0.800] | 0.600 [0.400, 0.800] | 0.600 [0.400, 0.800] | 0.296 [0.192, 0.400] | 0.600 [0.400, 0.800] |
| Coauthors form (15) | graph-only; fused | 1.000 | 1.000 | 1.000 | 0.493 [0.427, 0.573] | 1.000 |
| Coauthors form (15) | vectors-only | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 |
| Text-style (10) | all three | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 |
| Connection, apart (9) | graph-only; fused | 1.000 | 1.000 | 1.000 | 0.600 | 1.000 |
| Connection, apart (9) | vectors-only | 0.056 [0.000, 0.167] | 0.056 [0.000, 0.167] | 0.111 [0.000, 0.333] | 0.022 [0.000, 0.067] | 0.111 [0.000, 0.333] |

Source: `S/3-retrieval/retrieval-metrics.csv` (`stratum`, `mode`, `metric`, `queries`, `mean`, `bootstrap95Lower`, `bootstrap95Upper`). Cells without an interval are degenerate in the file: the bounds equal the mean. Where one row covers several modes, their numbers are identical.

- **Connection questions are near-true by construction.** Their labels are the two people named in the question, so a hit shows that the subjects' evidence was retrieved, not that a connection was found (`connectionNote`; [review-b] finding 2).
- **nDCG: not applicable.** The labels are binary, so no graded relevance exists (`gradedNdcg`). The file's binary nDCG is a labelled extra whose ideal ranking uses only retrieved items; it is not shown here.
- **OpenSearch: missing.** It was not built (`openSearchComparison`).
- **Label check.** 202 frozen relevance flags were derived again; 0 disagreed (`relevanceConsistency`).
- **The ten text-style questions were refused at planning.** t01 to t04 and v01 to v06 carry the reason "planner: no allowlisted operation matches the question", and their lists are empty in all three modes ([e-queries], [e-lists] lines 25 to 34; command 6). The query set expects these title questions to abstain because no title-lookup operation exists ([suite], `selectionEffects`). They score 0 because an empty list scores 0.
- **Empty lists** (`queriesWithEmptyList`): headline graph-only 10, fused 10 and vectors-only 24 of 25; coauthors form 0, 0 and 14 of 15; connection 0, 0 and 8 of 9.
- **The headline is two parts:** 15 coauthor questions with recall@1 of 1.0 and 10 text-style questions not attempted, at 0.
- Plot (Phase 15 derived): [modes.svg](agent-runs/phase-15/verification/derived/runs/p15-e-retrieval-modes-r2_raw-run-01/modes.svg).

### 4.2 Interpretation

- Fusion added nothing measurable. Fused equals graph-only in recall, MRR and precision up to K = 5 in every stratum; it differs slightly in precision@10 and binary nDCG on the connection questions.
- The vector lists are empty for almost all headline questions, and the one that is not holds no labelled item. Only a capped subset of the summary vectors was loaded ([suite], `selectionEffects`), so this measures that subset, not vector retrieval in general.
- The text-style questions did not test retrieval. They were refused before it, so the zeros say nothing about how well the modes would find a title.
- With 25 headline questions from one run, 15 of them from forms that had passed a smoke test ([suite], `selectionEffects`) and 10 not attempted, no comparison between modes is powered.

## 5. Group 4: answer quality

### 5.1 Measured facts

The 42 frozen E-r2 answers were checked by script, with no LLM judge (`llmJudge`). 21 were answered and 21 abstained. Validity is checked against the local P0 graph, not Neptune.

| Measure | Result [95 % CI] | Field |
|---|---|---|
| Claim support, returned claims | 41/53 = 77.36 % [64.47, 86.55] | `claimSupportReturned` |
| Claim support, verifier claims, abstained answers included | 41/60 = 68.33 % [55.77, 78.69] | `claimSupportVerifier` |
| Verifier outcomes | 41 VERIFIED, 19 UNSUPPORTED, 0 PARTIALLY_SUPPORTED, 0 CONFLICTING | `verifierStatusCounts` |
| Contradiction rate | 0/60 [0.00, 6.02 %] | `contradictionRate` |
| Coauthor-edge validity, edges cited by verified claims | 20/20 [0.8388, 1.0000] | `coauthorEdgeValidity.citedByVerifiedClaims` |
| Graph-path validity: cited by verified claims; all in answered bundles | 5/5 [0.5655, 1.0000]; 8/8 [0.6756, 1.0000] | `graphPathValidity` |
| Supporting-publication validity | 29/29 [0.8830, 1.0000] | `supportingPublicationValidity` |
| Identifier accuracy: in the cited evidence; in the local graph | 69/69 [0.9473, 1.0000]; 66/66 [0.9450, 1.0000] | `identifierAccuracy` |
| Numerical accuracy | 144/144 [0.9740, 1.0000] | `numericalAccuracy` |
| Correct abstention, designed-unsupported questions | 8/8 [0.6756, 1.0000] | `abstention.correctAbstentions` |
| **False abstentions, graph-style questions that should be answered** | **3/24 = 12.50 %** [4.34, 31.00] (g03, g07, p04) | `abstention.falseAbstentions`, `perQuestion` |
| Title questions, expected to abstain | 10/10 abstained | `abstention.expectedAbstainQuestions` |
| All labelled questions, abstained (extra) | 13/34 = 38.24 % [23.90, 54.96] | `abstention.allLabelledIncludingExpectedAbstain` |

Source: `S/4-answer-quality/answer-quality.json`. In 12 of the 21 answered questions, the answer text says one claim was removed as "not supported by the evidence bundle" ([sheet], `answerSummary`; command 2).

**Why claims were not supported.** The system's own verifier judged 60 claims in the frozen E-r2 output: 41 VERIFIED and 19 UNSUPPORTED. All 19 have the same recorded reason: "claim text not bound to its assertions: the text is not the canonical rendering of its verified assertions (rag-claim-render/4)" ([e-queries], `explain.verification.claims[].reasons`; command 5). By question: c01 1, g02 1, g03 2, g04 1, g05 1, g06 1, g07 2, g08 1, g09 1, g10 1, g12 1, p03 1, p04 3, p07 1, p08 1. 12 of the 19 were in answered questions and 7 in the three abstained ones (g03, g07 and p04, whose recorded reason is "no claim of the answer is supported by the evidence bundle"). The removed claim in p03, p07 and p08 cites a GRAPH_PATH item, and a GRAPH_PATH item is in each of those bundles (`evidence.graphEvidence`). The text of removed claims is not kept: the returned claim reads "Removed: this claim is not supported by the evidence bundle." Nothing recorded says why the model's wording differed from the rendering.

No evidence ID was absent from the local graph, so the absent-ID case (`notInLocalGraph`) did not arise: 0 items in edges and paths. The suite gives absent IDs no verdict, so any such item would stay unverified ([review-b] N2).

**Human ratings.** The human rated the 21 answered questions from 1 to 5 for usefulness and clarity, on rubric anchors recorded before the ratings ([run-status], 2026-11-24): 5 fully answers, easy on first pass; 4 minor gap, small distraction; 3 in part, with effort; 2 mostly misses, hard to follow; 1 does not answer or misleads, not understandable. The sheet is [sheet] (sha256 `3bc752c94434d2b242c11e51bec22261eb6d7fda7ca1b6dbc203c39a95fed200`). Its non-rating columns equal the frozen template. The `rater` column is blank; the human supplied the sheet in chat.

| Questions | n | 5 / 4 / 3 / 2 / 1 | Mean | Median |
|---|---|---|---|---|
| All answered | 21 | 9 / 4 / 5 / 3 / 0 | 3.905 | 4 |
| Coauthors form | 13 | 6 / 2 / 5 / 0 / 0 | 4.077 | 4 |
| Connection form | 8 | 3 / 2 / 0 / 3 / 0 | 3.625 | 4 |

Each row holds for both usefulness and clarity: the two scores are equal in 21 of 21 rows. Forms come from `perQuestion.form` of `answer-quality.json`. Command 2 prints these values. The three scores of 2 are p03, p07 and p08. Their answer texts identify both researchers, and the connection claim is the removed one.

### 5.2 Interpretation

- Every edge, path, publication, identifier and number that was checked in verified claims is right. That says nothing about the removed claims.
- The removed claims failed a wording-binding check of the system's own verifier: their text was not the canonical rendering of the assertions. So the support rate and the contradiction rate measure that verifier, not truth. Because the removed text is not kept, whether any removed claim was true or false cannot be judged.
- For p03, p07 and p08 the path was in the evidence bundle and the claim about it was dropped. The ratings of 2 follow the answer texts, which lack the connection statement.
- g03, g07 and p04 abstained because every claim failed that same check, although the bundles held evidence.
- All designed-unsupported questions were refused, and no contradiction was found, but both sets are small.
- Equal usefulness and clarity in every row suggests the two scales were not judged separately (section 11).

## 6. Group 5: performance and elasticity

### 6.1 Measured facts

**Query load (D-r1, one run).** Percentiles have bootstrap intervals. Errors are queries minus answered queries; a synchronous HTTP 200 or a handed-off job that SUCCEEDED counts as answered.

| Clients | Queries | Errors [95 % upper bound] | Answered at once / handed off | Answered/s | p50 ms | p95 ms | p99 ms |
|---|---|---|---|---|---|---|---|
| 1 | 10 | 0 [0.278] | 8 / 2 | 0.0749 | 12,162 [10,457, 13,912] | 18,632 [12,764, 18,632] | 18,632 (max) |
| 3 | 24 | 0 [0.138] | 20 / 4 | 0.2085 | 12,081 [11,364, 14,021] | 21,530 [15,017, 24,623] | 24,623 (max) |
| 5 | 40 | 0 [0.088] | 26 / 14 | 0.3035 | 13,835 [12,664, 15,180] | 21,538 [18,520, 28,128] | 28,128 (max) |
| 10 | 80 | 0 [0.046] | 4 / 76 | 0.3092 | 31,018 [28,055, 31,285] | 37,467 [34,495, 40,392] | 49,654 (max) |

Source: `S/5-performance-elasticity/performance.json`, `queryLoad.levels`, and `query-load-levels.csv`. With n below 100, p99 is the maximum (`p99IsMax`). The synthesis stage takes p50 10,130 to 10,285 ms at every level (`stageLatencyMs.synthesis`); other stages are in the same file. Plots: [latency](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-latency.svg), [throughput](agent-runs/phase-15/verification/derived/runs/p15-d-query-load-r1_raw-run-01/levels-throughput.svg).

**API scaling: none.** Desired and running tasks stayed at 1; 0 scale-out and 0 scale-in events (`queryLoad.apiScaling`). It was not retested (human decision, [prompt] D6).

**Embedding worker (ECS), seconds.**

| Run | First scale-out after first send | Scale-out activity | Drain | Scale-in after last work | Messages/s | Run record |
|---|---|---|---|---|---|---|
| C-r2 | 222.282 | 33.988 | 291.866 | not recorded | 1.028 | FAILED, exit 3; summary says drained and scaled in |
| C-r3 | 182.884 | 32.945 | 267.007 | 344.416 | 1.124 | FAILED, exit 3; summary says drained and scaled in |

Both runs sent 300 messages with one worker at peak. Spread over 2 runs: first scale-out mean 202.583 (182.884 to 222.282), drain mean 279.4365 (267.007 to 291.866), throughput mean 1.076 (1.028 to 1.124). The C-r3 scale-in value is one run, and its activity was still InProgress in that summary. C attempt 1 has no summary: all 30 send batches exited 252 (`C-attempt-1`). Source: `embeddingWorker`. **Not used:** the row `C-r3-recheckScaling`. Its first scale-out is C-r2's event (the recheck list starts with it), so its delays are negative (-9657.165 and -9435.595 s); this is a defect of the suite's row, and the row has no meaning for C-r3. Plots: [C-r2](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r2_raw-run-01/timeline.svg), [C-r3](agent-runs/phase-15/verification/derived/runs/p15-c-embedding-backlog-r3_raw-run-01/timeline.svg).

**EMR, seconds.**

| Run | Peak instances | Initial capacity ready | Scale-out provisioning | Released events | Stage wall |
|---|---|---|---|---|---|
| A1-r5 | 2 | 226.409 | none | 2 | 801 |
| A3-r5 | 2 | 227.985 | none | 2 | 989 |
| B1 attempt 7 | 3 | 228.242 | 144.458 | 3 | 1,350 |
| B1 attempt 8 | 3 | 227.525 | 146.843 | 3 | 1,290 |
| B3 | 3 | 228.411 | 145.893 | 3 | 1,685 |

All five runs SUCCEEDED. The released events equal all instances of each run, and the file records no scale-in delay, so they show that instances ended, not a timed scale-in. The derived capacity tables do hold timed releases that the suite did not turn into a delay: running 2 at 06:54:38.270 in B1 attempt 7 (all released 06:59:12.740) and at 08:58:36.631 in B1 attempt 8 (all released 09:01:32.218), 2026-11-22, `capacity.csv` of each run in [p15d]; B3 has no release before its end. Over the two B1 attempts (2 runs), scale-out provisioning was 144.458 to 146.843 s and stage wall time 1,290 to 1,350 s. Source: `emr.runs` and `emr.spreadAcrossB1Attempts`. Plots: [B1 attempt 7](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-03/capacity.svg), [B1 attempt 8](agent-runs/phase-15/verification/derived/runs/p15-b1-hadoop-50k_raw-run-04/capacity.svg), [B3](agent-runs/phase-15/verification/derived/runs/p15-b3-spark-50k_raw-run-01/capacity.svg).

**Recovery (F, one run).** The poison message reached the dead-letter queue after 1,358.151 s. The recovery message drained 473.324 s after it was sent. Valid messages were processed 283.998 s after the send. The worker totals match the contract (written 3, invalid 3, already stored 1, DLQ delta 1). Scale-in started 352.888 s after the last work, and that activity is Successful. Source: `recovery`. Plot: [F](agent-runs/phase-15/verification/derived/runs/p15-f-failure-recovery_raw-run-01/timeline.svg).

**Failed runs.** Status FAILED in the frozen run records ([p15x], `runner/run-record.json`): A2 (first), A3-r2, A3-r3, A3-r4, A4-r5, A4-r5-r1, B1 raw-run-01 and raw-run-02, B4, B4-r1, B4-r2, B4-r3, C-r2 and C-r3. The Neptune load failure recorded for B's run says "Out of memory error. Resume load and try again." ([b4-diag]). [experiments.md](experiments.md) section 5 gives the causes.

**Estimated cost by experiment (not bills).**

| Experiment | USD | Field of `performance.json` |
|---|---|---|
| Combined B (50k chain) | 0.4083 | `estimatedCost.combinedB.costEstimateUsd` |
| D-r1 model calls | 0.381754 (call log); 0.381681 (collector) | `D-r1` |
| Combined A (10k chain) | 0.1695 | `estimatedCost.combinedA.costEstimateUsd` |
| E-r2 model calls | 0.064107 (call log); 0.064095 (collector) | `E-r2` |
| C-r2, C-r3 and F | no estimate; bounds 0.30, 0.30 and 0.10 | `C-r2`, `C-r3`, `F` |

Largest drivers: D-r1 model calls 0.381754, B Spark EMR 0.220599, B Hadoop EMR 0.138574, A Spark EMR 0.090903 (`largestCostDrivers`). A and B leave out ER model calls, Voyage, Neptune I/O, S3, DynamoDB and CloudWatch (`notEstimated`). Billed amounts and Phase 16's own line are in section 12.

### 6.2 Interpretation

- Between 5 and 10 clients throughput is nearly flat while the median latency more than doubles, so the one API task is the likely limit. Synthesis is the longest recorded stage, but its median does not grow with clients; time spent waiting or handed off is not recorded as a stage, so this is a reading and not a measurement.
- Worker elasticity is shown only as one worker going from 0 to 1 and back to 0; F's scale-in completed. EMR added one instance in B1 and B3, and the added capacity was released before the end in B1 and at the end in B3. The suite's own file records no timed scale-in; the release times come from the Phase 15 capacity tables (section 6.1), and [experiments.md](experiments.md) section 3 counts them as scale-in events. The API tier's elasticity is not shown, and nothing here should be read as if it were.
- No error was seen. The upper bounds in the table show how little the smaller levels can exclude.

## 7. Group 6: the agentic software factory

### 7.1 Measured facts

The counts are **by text rule over this project's own records** (679 files, Phases 0 to 15; 307 report units and 68 review units, 375 in all). They are counts, not quality. The rules are in [suite], `factoryCountingRules`; every matched line is in `S/6-agentic-factory/factory-matches.jsonl`. Results are in `S/6-agentic-factory/factory-metrics.json`.

| Course metric | Result | Field |
|---|---|---|
| First-pass acceptance by agent | table below | `M1_firstPassAcceptanceByAgent` |
| BLOCKED-ON events | 224: 98 OWNER, 126 EVIDENCE | `M2_blockedOnEvents` |
| Ownership violations caught | 63 matched lines; 0 declined units | `M3_ownershipViolationsCaught` |
| Reviewer findings | 1,144 in 156 review files: critical 1, high 40, medium 151, low 568, info 384 | `M4_reviewerFindings` |
| Repair iterations per phase | table below | `M5_repairIterationsPerPhase` |
| Manual interventions | 146 human-written records; 91 run-status lines that match the rule | `M6_manualInterventions` |
| Tests or hooks that prevented an unsafe action | 369 hook lines and 6 test lines | `M7_preventedUnsafeActions` |
| Agent artifacts that needed a substantial human rewrite | "none": the human's statement in chat, 2026-11-24, recorded in [run-status]. Not a script count; the frozen `human-rewrite-sheet.csv` holds its header only | `M8_substantialHumanRewrite` (value "supplied by the human at the gate") |

Review verdicts by file: APPROVE WITH CONDITIONS 85, REQUEST CHANGES 27, APPROVE 22, not recorded 22 (`reviewVerdicts`).

**First-pass acceptance (M1).** Strict: a repair or follow-up unit of the same agent and work order, or a repair in the phase with no work-order number, makes the first unit not accepted. Linked only: the second part is dropped.

| Agent | First-pass units | Strict accepted (rate) | Linked-only accepted (rate) | Repair units | BLOCKED-ON events |
|---|---|---|---|---|---|
| build-engineer | 6 | 4 (0.667) | 6 (1.000) | 5 | 5 |
| dataset-engineer | 1 | 0 (0.000) | 1 (1.000) | 1 | 0 |
| dependency-updater | 1 | 0 (0.000) | 1 (1.000) | 1 | 1 |
| deploy-engineer | 1 | 0 (0.000) | 0 (0.000) | 1 | 0 |
| documentation-engineer | 11 | 7 (0.636) | 8 (0.727) | 34 | 28 |
| domain-engineer | 8 | 5 (0.625) | 6 (0.750) | 11 | 6 |
| entity-resolution-engineer | 11 | 0 (0.000) | 11 (1.000) | 7 | 12 |
| factory-engineer | 4 | 4 (1.000) | 4 (1.000) | 0 | 3 |
| hadoop-engineer | 7 | 5 (0.714) | 7 (1.000) | 3 | 2 |
| infra-engineer | 9 | 4 (0.444) | 7 (0.778) | 15 | 10 |
| rag-engineer | 5 | 2 (0.400) | 5 (1.000) | 20 | 35 |
| service-engineer | 4 | 1 (0.250) | 4 (1.000) | 14 | 10 |
| spark-engineer | 3 | 2 (0.667) | 2 (0.667) | 6 | 5 |
| storage-engineer | 3 | 2 (0.667) | 3 (1.000) | 12 | 21 |
| test-engineer | 12 | 4 (0.333) | 11 (0.917) | 18 | 24 |
| unattributed | 56 | 51 (0.911) | 51 (0.911) | 2 | 3 |

Source: `M1_firstPassAcceptanceByAgent`, `reportUnitsByAgent`, `M2_blockedOnEvents.byAgent`. 59 BLOCKED-ON events are in code-reviewer units. 65 report units have no readable owner (63 of them in Phase 15; `factory-units.jsonl`). experiment-engineer, code-reviewer and incident-responder have no row.

**By phase (M2 to M7).** R = report units, Rep = repair units, RF = review files, HR = highest review round found in names, F = findings, B = BLOCKED-ON, O = ownership lines, U = hook or test lines, H = human records, L = human run-status lines.

| Phase | R | Rep | RF | HR | F | B | O | U | H | L |
|---|---|---|---|---|---|---|---|---|---|---|
| 00 | 0 | 0 | 0 | - | 0 | 0 | 0 | 1 | 2 | 0 |
| 01 | 1 | 0 | 0 | - | 0 | 0 | 1 | 12 | 3 | 0 |
| 02 | 2 | 1 | 1 | - | 18 | 3 | 2 | 12 | 3 | 0 |
| 03 | 11 | 5 | 4 | 3 | 26 | 2 | 2 | 17 | 4 | 0 |
| 04 | 10 | 3 | 10 | 2 | 23 | 0 | 1 | 5 | 3 | 0 |
| 05 | 20 | 2 | 19 | 17 | 168 | 9 | 3 | 16 | 9 | 11 |
| 06 | 10 | 1 | 4 | 4 | 45 | 4 | 2 | 20 | 2 | 0 |
| 07 | 22 | 16 | 17 | 15 | 122 | 16 | 5 | 41 | 2 | 1 |
| 08 | 12 | 8 | 3 | 3 | 32 | 9 | 0 | 18 | 2 | 0 |
| 09 | 31 | 28 | 6 | 6 | 36 | 47 | 5 | 42 | 2 | 0 |
| 10 | 14 | 10 | 7 | 5 | 60 | 6 | 3 | 15 | 2 | 6 |
| 11 | 35 | 33 | 5 | 4 | 54 | 52 | 6 | 16 | 3 | 1 |
| 12 | 8 | 5 | 6 | 6 | 84 | 15 | 4 | 30 | 3 | 1 |
| 13 | 8 | 4 | 4 | 4 | 32 | 12 | 2 | 9 | 2 | 0 |
| 13b | 47 | 33 | 21 | 13 | 167 | 38 | 13 | 88 | 14 | 9 |
| 14 | 11 | 1 | 8 | - | 21 | 6 | 4 | 5 | 16 | 5 |
| 15 | 65 | 0 | 41 | - | 256 | 5 | 10 | 28 | 74 | 57 |

Source: `M5_repairIterationsPerPhase` and the `byPhase` fields of M3 and M7. Follow-up units are in the same file. The 0 repair units of Phase 15 are an artefact of the naming rule: the phase has the top-level files `repair-01.md` to `repair-03.md` and 41 review files, but its report files do not match the rule's repair names.

### 7.2 Interpretation

- The strict and linked-only columns differ because the strict rule counts any numbered-less repair in the same phase against the agent. Neither column says the first output was wrong.
- M3 and M7 count lines that mention a boundary or a hook. They are upper bounds. The first M7 match, for example, is a requirement about the guard in a prompt, not a blocked action.
- The unattributed rows hide who wrote most Phase 15 units, so the per-agent figures should not be ranked. Because Phase 15 repairs do not count as repairs, its first-pass acceptance, mostly in the unattributed row, is inflated.
- The M8 answer is a statement by the person who built the system, and the record cannot check it.

## 8. Group 7: reproducibility

### 8.1 Measured facts

| Course item | Result | Source |
|---|---|---|
| Clean-checkout build | Fresh clone, `sbt clean check` exit 0; 10 test summary lines, each "Failed 0, Errors 0", two with one skipped test | `raw/steps.jsonl` step `fresh-clone-sbt-clean-check`; [log] |
| Full gate in the clone | `scripts/check.sh` exit 0, "ALL GATES PASSED (13 steps)" | `raw/logs/fresh-clone-check-sh.stdout` |
| Replay inside `p16-evaluation` | **FAILED**: both replays exited 1 before Spark. The two `determinism-replay-*` steps exited 0 over replays without Spark output and are **not citable** | `raw/steps.jsonl`; [rec-replay] |
| Replay in `p16-replay` | Both replays exit 0, all five stages exit 0 each | `frozen/p16-replay/raw/steps.jsonl`, `replay-*/logs/stages.jsonl` |
| Deployment from an approved plan | Phase 15, cited and not repeated: 12 deploy records carry a plan sha256 and a git SHA. For 10 of them the plan record with the same sha256 and git SHA is in the repository; for `repair-0e4f441` and `repair-c7886db` it is not | [p15x] parent folder, `human-gate-deploy-*.md`, `verification/plan-*/*.plan-record.json` |
| Regenerated tables and plots | Phase 15 derived set: 56 of 56 files byte-identical to the committed set | `raw/derive-regenerated-compare/determinism-tree.json` |
| Regenerated Phase 16 tables | Suite run twice: 27 of 27 files byte-identical | `raw/suite-rerun-compare/determinism-tree.json` |

**Replay compared with the local P0 tree (`p16-replay`, two replays, same counts in both).** Rule `p16-determinism/1`, 666 files on each side, none missing, none extra.

| Class | Files | Note |
|---|---|---|
| EQUAL_RAW | 223 | same sha256 |
| EQUAL_NORMALIZED | 29 | same after paths and run ID are replaced: 27 Spark and 2 Hadoop export files |
| EQUAL_MASKED | 2 | Hadoop job manifests, after the timing fields are removed |
| **DIFFERENT** | **412** | 144 Parquet and Parquet checksum files; 73 other Spark checksum files; 46 other Spark files; 139 Hadoop files; 10 ER files |

Source: `frozen/p16-replay/raw/determinism-replay-1` and `-2`, `determinism-replay.json` (`results`, `different`, `equalOnlyAfterNormalization`); command 4 counts the DIFFERENT split. No Spark `jsonl/` or `neptune/` data file is in DIFFERENT. 14 are in EQUAL_NORMALIZED; the rest are inferred EQUAL_RAW, because that class has no file list.

- **The stated limit** ([rec-replay] and the manifest's `knownLimit`, written before the run) says Spark run IDs, record digests and Parquet files differ by construction, so those differences neither show nor refute determinism, and equal row counts alone are not determinism. Measured as stated: `sparkLogicalEqual` is false in both replays. Of 57 tables, 57 have equal record counts, 15 have equal record digests and 10 have equal content hashes (`sparkTableDigests`). Four tables are empty (`affiliation-edges`, `drop-records`, `jsonl/affiliation-edges`, `neptune/AFFILIATED_WITH`; their digest is of 0 records) and are in both counts, so 4 of the 15 and 4 of the 10 are equal only because they hold nothing.
- **Where equality would have been informative.** The limit names three byte-copy tables. All three have equal record counts and different digests in both replays (`resolution-unresolved-decisions`, `resolution-conflict-decisions`, `resolution-non-linked-links`).
- **Not predicted by the limit: the ER stage.** In both replays the 9 decision and link files and the ER manifest differ from P0, and the ER run ID differs from P0's and between the two replays (`runIds`). The ER counts are equal in all three runs: identity 977 accepted, 166 rejected, 24,612 unresolved, 1 conflict; work 11,013 rejected, 88,806 conflict, 181 unresolved (`replay-*/logs/er-raw.stdout`; `p0-local-preflight/logs/er-raw.stdout`).
- **Post hoc: which ER fields differ.** This comparison was defined after the `p16-replay` comparison was seen and is not part of `suite.json` ([er-fields], `postHoc` true, `note`; rule `p16-er-fields/1`). It gives the same totals for all three pairs: P0 with replay 1, P0 with replay 2, and replay 1 with replay 2.

  | Per pair | Value | Field of `pairs.<pair>` |
  |---|---|---|
  | ER JSONL files compared; equal raw; different; missing | 14; 5; 9; 0 | `totals.filesCompared`, `filesEqualRaw`, `filesDifferentRaw`, `filesMissing` |
  | Lines on each side; equal raw; different raw | 641,631; 506,711; 134,920 | `totals.linesA`, `linesB`, `linesEqualRaw`, `linesDifferentRaw` |
  | Lines that differ outside the four listed fields | **0** | `totals.linesDifferOutsideFieldList` |
  | Lines in which each listed field differs | `provenance.runId`, `provenance.sourceVersion` and `provenance.inputPath` 134,920 each; `runId` 125,756 | `totals.fieldDifferences` |
  | Files whose record order is the same | 14 of 14 | `totals.filesOrderSame` |
  | `manifest.json`, differing fields (occurrences) | `runId` (1), `input.path` (1), `input.sha256` (1), `outputs[].sha256` (9) | `manifest.fieldsDiffer` |

  The four listed fields are `runId`, `provenance.runId`, `provenance.sourceVersion` and `provenance.inputPath` (`fieldList`).
- **Hadoop.** The two export files that differ raw (`match-candidates.jsonl`, `pair-candidates.jsonl`) are equal after path normalization; the 139 DIFFERENT Hadoop files are 70 checksum files, 64 binary or other files without an extension and 5 JSON manifests.
- **Locale.** The replays' stages ran under `LC_ALL=en_US.UTF-8`; the failed replays ran under C; P0's locale is not recorded ([rec-replay]; manifest `environment`).
- **Not compared, with reasons:** Spark checkpoints, logs, smoke output, class paths and the sums themselves (`notCompared`).

### 8.2 Interpretation

- The build and the derived tables are reproducible. The pipeline replays end to end on the same machine and gives the same counts, which is a replay result, not a proof of equal outputs.
- The post-hoc comparison narrows the ER difference: every differing ER line differs only in run and input provenance fields, so decisions, scores and links agree line by line and in the same order. It was defined after the difference was seen, so it describes these runs and is not a test that was planned.
- It does not show that the ER inputs were equal, and it does not say why they differ. `provenance.sourceVersion` is a truncated `input.sha256` ([held-manifest], `input.sourceVersionDefinition`), and the manifests' `input.sha256` itself differs.
- It compared ER files only. Spark Parquet was not compared field by field, and the digest difference of the three byte-copy tables is not explained by it: those tables were not part of the comparison.
- No AWS replay and no new deployment were made in Phase 16, by decision; the AWS evidence is Phase 15's.

## 9. Negative results

Each item is also in its section. None was removed.

1. `p16-evaluation` FAILED, its two replays stopped before Spark, and its two determinism steps are not citable (sections 1.1 and 8.1).
2. Parquet and digest differences between replays were expected by construction, as stated before the run, so they neither show nor refute determinism. The ER decision and link files and the three byte-copy tables also differ, and that was not predicted for ER. A post-hoc comparison found the ER lines differ only in run and input provenance fields; why the ER input hash differs, and the byte-copy tables' digests, are not explained (section 8).
3. Held-out recall is 0.8750 (identity) and 0.6364 (work). 12 held-out matches were missed, 7 of them at the model stage: 5 malformed, 1 abstention, 1 guarded (section 2.1).
4. The model failed closed on 7 of 48 held-out calls, and on 9 calls in A2-r5 and 9 in B2, all `LLM_MALFORMED` (section 2.1).
5. Most 10k researcher pairs stay unresolved, and most work pairs are identifier conflicts at both scales (section 2.1).
6. 30.28 % of works have no author edge, 66.34 % of topics and 100 % of institutions are orphans, and there are no affiliation edges (section 3.1).
7. In the headline questions the vector lists were empty for 24 of 25, fusion equals graph-only, and the 10 text-style questions were refused at planning, so no retrieval was tried for them (section 4.1).
8. 12 of 21 answers had a claim removed, and all 19 unsupported claims failed the verifier's wording check; false abstentions are 3 of 24; the lowest human ratings are 2, for p03, p07 and p08 (section 5.1).
9. The API never scaled out in Phase 15 (section 6.1); in Phase 17's Experiment G it scaled out 1 to 3 and back in to 1, and the graph service did not scale ([experiments.md](experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17)). B4 ran out of memory on `db.t4g.medium` ([p15-readme]). A and B attempts before the final chains failed. C-r2 and C-r3 have exit 3 although they drained; C attempt 1 has no record.
10. Graded nDCG is not applicable, and the OpenSearch comparison is missing (section 4.1).
11. The recheck row for C-r3 in the performance output has negative delays and is not used (section 6.1).
12. The held-out run manifest still carries the text that no real model was called (section 2.1).
13. The factory counts include lines that only mention a guard, and 65 report units have no readable owner (section 7.1).
14. **A human condition on the held-out run was not met.** The Phase 13b Part A gate (G1 (a), and condition 2) required two additions to the report before the run: per-source cells (24 rule-2 hard negatives apart from the 6 other identity negatives) and the fixed caveat sentence of the split record's D-B (a) ([g13a]). The report that ran, `er-held-out-report/3`, has neither: its `/3` added `byPath` and `heldOutErrors`. A search of the Markdown records under `docs/agent-runs/phase-16/` for "G1 (a)", "per-source" and "D-B (a)" finds nothing: no record of it being raised was found. The run is not repeated. Section 11, item 13, says what can and cannot be inferred.

## 10. Uncertainty

- Every interval is the suite's own, with the sample size beside the rate. They are optimistic, because claims cluster within questions and pairs within components. The question sets are small and were built for this project, so no interval speaks for other questions.
- **One run only:** D-r1, E-r2, F, A1-r5, A3-r5, B3, the held-out run, the human rating, and C-r3's scale-in. **Two runs:** C-r2 with C-r3, the two B1 attempts, and the two local replays; their spread is in sections 6.1 and 8.1 and is not a variance estimate.
- The p99 values are maxima, because every level has fewer than 100 queries.

## 11. Threats to validity

1. **Small sets.** 42 questions and 114 held-out pairs. The work task has 20 held-out pairs, and the leak-free identity subset has one non-match.
2. **Rule-derived labels and selected questions.** Only names the resolver can resolve alone, only the question forms that had passed a smoke test, and only titles whose vectors were loaded ([suite], `selectionEffects`; [review-b] findings 2 and 3). The set says nothing about ambiguous names, other forms or works without a loaded vector.
3. **Single-use held-out set.** It ran once, after a frozen configuration. No tuning follows from it and none is suggested.
4. **One rater who built the system.** The same person rated 21 answers, gave equal scores on both scales, and left the rater column blank. The rubric and the ratings are in uncommitted files at the time of writing, so their order is not independently dated.
5. **Disclosures about the runs** ([wo03]; the held-out launch and test runs are in section 2.1). Files were written in the tree and unit tests ran during the measured run. 126 held-out outcomes and some replay counts were printed by mistake before the freeze, not used. The fresh-clone check installed the Terraform provider under a manifest that says no network, and whether it was downloaded was not determined. Two helper commands were blocked by a guard in the replay stage; they were not repeated, but a later, different query read the same kind of field, and the agent flagged that for judgement. The locale differs between the runs (section 8.1).
6. **A 10k sample and a local graph, not the deployed one.** The answer and edge checks use the local P0 graph, which differs from A3-r5 in researcher counts. Replays are local, not AWS.
7. **Record dates.** All four records of the D2b window carry wrong dates: the deploy, cleanup and held-out records say 2026-11-22 and the evaluation record says `20226-11-22`. The deploy record names a plan made on 2026-11-24 at 12:54Z. The run records and [run-status] give 2026-11-24 ([rec-held], [rec-eval], [rec-deploy], [rec-clean]).
8. **Counts from the project's own records.** The factory numbers are text matches over documents the agents wrote. Their repair rule depends on file names (Phase 15 M5 is 0 although repair files exist), which also inflates first-pass acceptance for unattributed units.
9. **Estimated costs.** The model cost is summed from per-call estimates with a price table, not from a bill.
10. **A post-hoc measurement.** The ER field comparison ([er-fields]) was defined after the replay comparison was seen, outside the fixed suite, with its field list chosen then. It covers ER files of three local runs on one machine, and its `provenance.sourceVersion` field depends on an input hash that differs (section 8).
11. **The system's own verifier.** The claim-support and contradiction rates come from the verifier that is part of the system, and all 19 unsupported claims failed one wording-binding rule. They are not judgements of truth by an independent source, and the removed claims' text is not kept, so their truth cannot be judged.
12. **Synthetic ORCID records.** The measured graph holds a few synthetic ORCID works (section 3.1), and their effect on the orphan rates was not computed.
13. **Hard negatives and the independence of the held-out set.**
    - *Caveat the report omits (D-B (a), [split7]).* Hard-negative and other negative results are on all held-out pairs, and every held-out identity hard negative shares a name or work key with calibration pairs: 0 of the 24 are leak-free, so the leak-free subset measures matches only.
    - *Per-source cells.* Not reported (section 9, item 14). The one safe inference: the report has 0 false matches over all 30 identity negatives, so 0 over the 24 hard negatives among them. How the 24 divide into rejected, unresolved and conflict is not reported.
    - *Earlier exposure.* The committed Phase 5 evaluation reports already contained per-pair outcomes for 92 of the 114 held-out pairs; they were not to inform any threshold or prompt decision ([g13a] condition 5; [r13b7] item 9). That rests on routing discipline, not on a mechanism.
    - *Labels.* All 283 labels have adjudication status SINGLE_REVIEWER (no label was reviewed a second time), the pairs are clustered, and they were chosen by queue rules, not sampled at random from DBLP ([held-report], `limitations`). The figures describe this gold set, not a population.
    - *"Ran once."* One scored run exists. A test launched the real command once earlier, at about 04:27 local, and it was refused before any claim (section 2.1).

## 12. Cost summary and missing data

**Phase 15.** Two statements of the billed amount exist, and they differ. The Phase 15 README gives a reading of 2026-11-23: AWS $3.78 + Anthropic $0.63 + Voyage $0 = $4.41, a lower bound because of billing lag ([p15-readme]). The suite quotes the human's statement of the same day: "about $6 billed (a lower bound because of billing lag), estimated $8-10 in total" (`estimatedCost.phase15Billed`). The estimates by experiment and the largest drivers are in section 6.1. The manifests and the records bound every run ([p15x]).

**Phase 16, its own line.** The held-out model calls: 48 calls, 46,543 input and 22,051 output tokens, $0.0156798 by per-call estimate (command 3; `raw/sbt.stderr`). The record allowed at most 114 calls and $0.30 [rec-held]. The key store: the deploy record estimates $0.02 and caps $0.50 [rec-deploy]; its actual bill is not recorded. The two offline runs made no AWS or model call.

**Missing data.**

- Held-out identity cells per negative source (24 rule-2 hard negatives, 6 others): required by a human condition, not implemented (section 9, item 14).
- OpenSearch comparison (not built). Graded nDCG (no graded labels). API scale-out (never triggered).
- No new AWS replay or deployment in Phase 16; the AWS evidence is Phase 15's (decision D1).
- The inventory before the Phase 16 cleanup: no account-wide inventory was run before it, and the Terraform state lists and the after-checks stand in for it ([inventory] "Gap").
- The actual cost of the Phase 16 key store, and a final Phase 15 bill.
- A human spot-check of the factory counts: none is recorded.
- Why the ER input hash differs between P0 and the replays, what explains the three byte-copy tables' digests, and a field-level comparison of Spark Parquet (section 8.2).
- The text of the removed claims, so whether they were true or false cannot be judged (section 5.1).
- The effect of the synthetic ORCID records on the orphan rates: not computed (section 3.1).

## 13. Commands

All values were read from the files named above. These commands count or verify.

| # | Command, from the repository root | Use |
|---|---|---|
| 1 | `(cd docs/agent-runs/phase-16/verification/frozen && shasum -a 256 -c FROZEN-SHA256SUMS)` | freeze |
| 2 | `python3 -c "import csv,json,statistics as s;d='docs/agent-runs/phase-16/verification/';q={x['id']:x['form'] for x in json.load(open(d+'frozen/p16-evaluation/raw/suite-run-01/4-answer-quality/answer-quality.json'))['perQuestion']};R=list(csv.DictReader(open(d+'human-rating-sheet.csv')));[print(f,c,len(v),s.mean(v),s.median(v)) for f in (None,'coauthors','connection') for c in ('usefulness_1to5','clarity_1to5') for v in [[int(r[c]) for r in R if f is None or q[r['queryRef']]==f]]];print(sum('Removed claims' in r['answerSummary'] for r in R))"` | ratings; answers with a removed claim |
| 3 | `python3 -c "import json;L=[json.loads(l[l.find('{'):]) for l in open('docs/agent-runs/phase-16/verification/frozen/p16-er-held-out/raw/sbt.stderr') if '\"event\":\"model_call\"' in l];print(len(L),sum(x['estimatedCostUsd'] for x in L),sum(x['inputTokens'] for x in L),sum(x['outputTokens'] for x in L))"` | Phase 16 model cost |
| 4 | `python3 -c "import json,collections as c;r=json.load(open('docs/agent-runs/phase-16/verification/frozen/p16-replay/raw/determinism-replay-1/determinism-replay.json'));print(r['results'],c.Counter((p.split('/')[0],'parquet' if '.parquet' in p else 'crc' if p.endswith('.crc') else 'other') for p in r['different']))"` | replay classes |
| 5 | `python3 -c "import json,collections as c;E='docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl';C=[(q['queryRef'],x) for q in map(json.loads,open(E)) for x in q['explain']['verification']['claims']];print(c.Counter(x['status'] for _,x in C),c.Counter(str(x['reasons']) for _,x in C if x['status']=='UNSUPPORTED'),c.Counter(r for r,x in C if x['status']=='UNSUPPORTED'))"` | removal reasons |
| 6 | `python3 -c "import json;print([(r['id'],[len(v) for v in r['lists'].values()]) for r in map(json.loads,open('docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/retrieval-lists.jsonl')) if r['kind']=='text-style'])"` | text-style lists |
| 7 | `python3 -c "import csv,glob;print([(l,sum(len(list(csv.reader(open(f))))-1 for f in glob.glob('target/p16-local-preflight/spark/b-local-checkpoint/run-*/neptune/'+l+'/part-*.csv')),sum(any('9999-0000-0000' in y for y in x) for f in glob.glob('target/p16-local-preflight/spark/b-local-checkpoint/run-*/neptune/'+l+'/part-*.csv') for x in list(csv.reader(open(f)))[1:])) for l in ('Work','AUTHORED','PUBLISHED_IN')])"` | synthetic IDs (local only) |

The derived plots are regenerated with `python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out <new directory>`. The suite is run through `scripts/run-experiment.sh` with the human's record; it runs once.

## 14. Sources

| Name | Path |
|---|---|
| [frozen] | [`frozen/`](agent-runs/phase-16/verification/frozen/) |
| [held-report], [held-adj], [held-manifest] | [`held-out-evaluation-report.json`](agent-runs/phase-16/verification/frozen/p16-er-held-out/raw/held-out/held-out-evaluation-report.json); `adjudication/adjudications.jsonl` and `manifest.json` under its `run/` directory |
| [log] | `frozen/p16-evaluation/raw/logs/fresh-clone-sbt-clean-check.stdout` |
| [er-fields] (post hoc) | [`er-field-compare.json`](agent-runs/phase-16/verification/er-replay-fields/er-field-compare.json), sha256 `8541548232e04b8b5268c9c597e35ef34702f051e5b628beab0f2d4cf42dd0db`; code [`er_field_compare.py`](../experiments/p16-evaluation/er_field_compare.py) |
| [p0] | [`p0-local-preflight/`](agent-runs/phase-16/verification/p0-local-preflight/) |
| [sheet] | [`human-rating-sheet.csv`](agent-runs/phase-16/verification/human-rating-sheet.csv) |
| [rec-held], [rec-eval], [rec-replay] | [held-out](agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md), [evaluation](agent-runs/phase-16/human-gate-experiment-p16-evaluation.md), [replay](agent-runs/phase-16/human-gate-experiment-p16-replay.md) |
| [e-queries], [e-lists] | [`queries.jsonl`](agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl), [`retrieval-lists.jsonl`](agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/retrieval-lists.jsonl) |
| [review-c] | [Review C](agent-runs/phase-16/reviews/P16-WO-02-code-reviewer-C.md) |
| [g13a], [split7], [r13b7] | [Phase 13b Part A gate](agent-runs/phase-13b/human-gate-part-a.md), [split `/7` approval](agent-runs/phase-13b/human-gate-er-split-v7.md), [final Part A review](agent-runs/phase-13b/reviews/round-07-p13b-a4-final-code-reviewer.md) |
| [rec-clean] | [cleanup record](agent-runs/phase-16/human-gate-cleanup-anthropic-secret.md) |
| [rec-deploy] | [deploy record](agent-runs/phase-16/human-gate-deploy-anthropic-secret-dbd4633.md) |
| [inventory] | [inventory](agent-runs/phase-16/verification/inventory-cleanup/README.md) |
| [suite] | [`suite.json`](../experiments/p16-evaluation/suite.json) |
| [review-b] | [Review B](agent-runs/phase-16/reviews/P16-WO-02-code-reviewer-B.md) |
| [wo03] | [P16-WO-03 report](agent-runs/phase-16/agent-reports/P16-WO-03-experiment-engineer.md) |
| [run-status], [prompt] | [run status](agent-runs/phase-16/run-status.md), [prompt](agent-runs/phase-16/prompt.md) |
| [p15x], [p15d] | [Phase 15 experiments](agent-runs/phase-15/verification/experiments/), [derived set](agent-runs/phase-15/verification/derived/) |
| [p15-readme], [b4-diag] | [Phase 15 README](agent-runs/phase-15/README.md), [B4 diagnosis](agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json) |
| Phase 15 results report | [experiments.md](experiments.md) |
