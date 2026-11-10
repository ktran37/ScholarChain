# Phase 5 evaluation summary

Written for: the human approver and the code reviewer. Assembled by the orchestrator; rewritten on 2026-11-10 after the final review, which found errors in the first version (M1, M2, L3, L4, L8). Every number is traceable to a saved artifact in `verification/rule2-evaluation/`. No gate claim is made.

## 1. What was evaluated

Both entity-resolution tasks, researcher identity and work resolution, against a 283-pair human-reviewed gold set on a frozen calibration/held-out split.

| Input | Value |
|---|---|
| Gold labels | 283 (187 MATCH, 96 NON_MATCH, 0 UNSURE), sha256 `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16` |
| Label provenance | `human-gate-label-provenance-283.md` and its addendum `human-gate-label-provenance-283-addendum.md`, both signed 10 November |
| Review queue | the committed `modules/entity-resolution/review-queue/review-queue.jsonl`, 651 pairs, `review-queue-rules/2`, sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e` |
| Frozen split | `entity-work-grouped-split/6`, calibration 60%, bound `manifestSha256` `0e4ea72939e2829a83482e973c06cff9fde3591c6da19a178dfeeacf23776175` (file bytes `b532ff17a589c692763022e9252147e1f8de7dfc99211ba91dcf16005e1cf58d`) |
| Resolver run | `run-0109b636da94fba846cb97d3dc893c64`, queue mode |
| Status | `status VALID`, `heldOutValid true`, `invalidReasons []` |
| Reproduced on the final tree | `verification/rule2-evaluation/rerun-final-tree.md`: identical results |

Versions: features `features/1`; split `entity-work-grouped-split/6`; label validator `review-label-validator/1`; evaluation `er-evaluation/5`; candidate recall `er-candidate-recall/5`; queue rules `review-queue-rules/2`; Phase 4 export `hadoop-jsonl-export/2`. Thresholds: identity accept 0.80, reject 0.30. Policies UNCALIBRATED. No LLM provider configured.

## 2. Classification results

| Partition / task | n | Precision | Recall | F1 | TP | FP | TN | Missed | Coverage | Unresolved | Conflict |
|---|---:|---|---|---|---:|---:|---:|---:|---|---|---|
| CALIBRATION / RESEARCHER_IDENTITY | 214 | 1.0 (103/103) | 0.7305 (103/141) | 0.8443 | 103 | 0 | 19 | 38 | 0.5701 | 0.4159 (89/214) | 0.014 (3/214) |
| CALIBRATION / WORK | 46 | 1.0 (18/18) | 0.75 (18/24) | 0.8571 | 18 | 0 | 3 | 6 | 0.4565 | 0.0652 (3/46) | 0.4783 (22/46) |
| HELD_OUT / RESEARCHER_IDENTITY | 18 | 1.0 (14/14) | 0.7778 (14/18) | 0.875 | 14 | 0 | 0 | 4 | 0.7778 | 0.2222 (4/18) | 0 |
| HELD_OUT / WORK | 5 | 1.0 (2/2) | 0.5 (2/4) | 0.6667 | 2 | 0 | 0 | 2 | 0.4 | 0 | 0.6 (3/5) |

"Missed" is labelled MATCH left UNRESOLVED or raised as CONFLICT; recall counts these as misses. No labelled MATCH was REJECTED, so the report's narrow FN count is 0.

## 3. By match path

| Partition / task | Path | n | Precision | Recall | TN |
|---|---|---:|---|---|---:|
| CALIBRATION / IDENTITY | EXACT_IDENTIFIER | 26 | 1.0 (23/23) | 0.92 (23/25) | 0 |
| | DETERMINISTIC_BIBLIOGRAPHIC | 99 | 1.0 (80/80) | 1.0 (80/80) | 19 |
| | PROBABILISTIC | 89 | n/a (0/0) | 0 (0/36) | 0 |
| | LLM_ADJUDICATED | 0 | n/a | n/a | 0 |
| CALIBRATION / WORK | EXACT_IDENTIFIER | 40 | 1.0 (18/18) | 0.75 (18/24) | 0 |
| | DETERMINISTIC_BIBLIOGRAPHIC | 3 | n/a (0/0) | n/a | 3 |
| | PROBABILISTIC | 3 | n/a | n/a | 0 |
| HELD_OUT / IDENTITY | DETERMINISTIC_BIBLIOGRAPHIC | 14 | 1.0 (14/14) | 1.0 (14/14) | 0 |
| | PROBABILISTIC | 4 | n/a (0/0) | 0 (0/4) | 0 |
| HELD_OUT / WORK | EXACT_IDENTIFIER | 5 | 1.0 (2/2) | 0.5 (2/4) | 0 |

Paths not shown have n = 0. The probabilistic path accepts nothing anywhere; `LLM_ADJUDICATED` is empty; work resolution is effectively exact-identifier equality.

## 4. Candidate-generation recall (all-source lookup)

| Partition / task | Gold MATCH | endpointNotInWorks | collapsedSameId | Evaluated | Recalled | Recall |
|---|---:|---:|---:|---:|---:|---|
| CALIBRATION / RESEARCHER_IDENTITY | 141 | 0 | 108 | 33 | 25 | 0.758 |
| HELD_OUT / RESEARCHER_IDENTITY | 18 | 0 | 11 | 7 | 7 | 1.0 |
| CALIBRATION / WORK_RESOLUTION | 24 | 0 | 18 | 6 | 4 | 0.667 |
| HELD_OUT / WORK_RESOLUTION | 4 | 0 | 2 | 2 | 2 | 1.0 |

`endpointNotInWorks` is 0, against 113 of 114 calibration identity pairs before the Phase 4 export gained `works.jsonl`. These figures supersede both earlier recall numbers on record. (The first version of this summary said there was no work section; that was an extraction error, final review M2.)

## 5. Threshold sensitivity

`calibrationThresholdSensitivity`, both tasks, probabilistic-path decisions only. At accept 0.80 no probabilistic decision is accepted; the highest-scoring miss is 0.7534. No threshold change is recommended or made.

## 6. Error analysis

Full analysis: `verification/rule2-evaluation/false-negative-analysis.md`.

**False positives: none.** No labelled NON_MATCH was accepted in any partition under any definition, so this half of the requirement is satisfied only by the work order's "when available".

**False negatives: 50 missed matches, all abstentions or conflicts, none rejected.** Five causes:

| Cause | Misses | Note |
|---|---:|---|
| A. One paper with an ACM and an IEEE DOI, raised as CONFLICT | 8 | All of the work misses. The queue's work records carry no OpenAlex `locations` field, consistent with the matcher not seeing same-work evidence (inferred, not traced) |
| B. Same paper and author position, name not exact or initials only | 14 | Of 81 such pairs with exact names, 78 were accepted, 1 abstained (an initials-only name, counted here) and 2 were raised as ORCID conflicts (cause E) |
| C. Same name across different works, no shared identifier | 17 | Scores 0.56 to 0.75; this is where calibration would act |
| D. One record whose sources disagree on the author list | 8 | A single data condition, `10.1145/337292.337434`: one source adds an author at position 1, shifting the rest |
| E. Specified behaviour | 3 | Two conflicting ORCIDs on one author; one cross-script pair held by the guard |

Causes A and B (22 misses) look like specific policy gaps with testable remedies. Both are inferred from outcomes, not traced in code, and are routed to match-policy review to confirm.

## 7. What is NOT established

1. **Held-out precision.** HELD_OUT / RESEARCHER_IDENTITY has no NON_MATCH label (true by construction). HELD_OUT / WORK has one, decided CONFLICT, so TN is 0 (untested, not vacuous). Held-out shrank from 51 to 23 pairs when the regenerated queue joined components.
2. **Independence.** Every label began as a model suggestion; 71 of the 83 new suggestions were not individually reasoned: the 59 identity suggestions came from one template filled from the same name-difference facts the identity rule selected on, and 12 work suggestions shared one fixed string.
3. **Hard cases.** The negatives are easy; no false positive was available to observe.
4. **LLM metrics**, **CJK coverage**, **Semantic Scholar and repository-URL rules**: none exercised.
5. **Adjudication and scale:** single reviewer; 156 non-synthetic sample works; no cluster run.
6. **External benchmarks:** none used.

## 8. Earlier evaluations

Both earlier evaluations are identifiable from committed files and are superseded because they used different labels and queues. (The first version of this summary said one "could not be identified or reproduced"; that was wrong, final review L8.)

| Date | Labels | Queue | sha256 |
|---|---|---|---|
| 2026-11-08 (`verification/corrected-evaluation-report.md`) | 200 | rule-1, now `modules/entity-resolution/review-queue-rule1/review-queue.jsonl`, 568 pairs | `07c89330…` |
| 2026-11-09 (`verification/supplemental-evaluation/`) | 229 | `modules/entity-resolution/review-queue-expanded-v1/review-queue.jsonl`, 666 pairs | `47b5a131…` |
