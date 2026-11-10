# Phase 5 evaluation evidence (corrected wording) — DRAFT FOR REVIEW

Status: evidence only. This report does not claim the Phase 5 gate is met. The gate decision belongs to the human approver.
Written for: the human approver and the code reviewer.
Scratch evidence root: scratchpad/er-phase5/ (run on 2026-11-08). Recall tool rerun on the batch export: scratchpad/recall-batch/.

## 1. Reviewed artifact hashes (sha256)

| Artifact | Path | sha256 |
|---|---|---|
| Labels (single reviewer, unadjudicated) | modules/entity-resolution/review-queue/batch-labels-reviewed.csv | 14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c |
| Queue | modules/entity-resolution/review-queue/review-queue.jsonl | 07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3 |
| Batch manifest | modules/entity-resolution/review-queue/batch-manifest.json | 80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e |
| Split FILE (bytes) | scratchpad/er-phase5/split/split-manifest.json | 45201c7041e369436c8c1cad75e224d537b4ccfac2a05ac8d424299a309476e3 |
| Evaluation report, original (before the DISPUTED change) | scratchpad/er-phase5/eval/evaluation-report.json | 77760148a06f5fab642750f1b313f29c76822ee0ea5d1fc11ff7fdae7d8fbcbb |
| Evaluation report, after the DISPUTED change (same inputs, rerun; gained labelCounts.disputedExcluded, decisiveForMetrics and perTaskPartition.disputedExcluded) | scratchpad/er-phase5-corrected/eval-after/evaluation-report.json | cea179b1dbb4dc3e28d9ef9aa533fc97f6bcd33fd8f0ffd19bd1efce0642e315 |
| Predictions | scratchpad/er-phase5/eval/predictions.jsonl | 957de4f10aca07fe09f2c22f02a7c87d01c1c70b09bcf1d7f7446ca8b895ebab |
| Candidate-recall report (fixture) | scratchpad/er-phase5/recall/candidate-recall-report.json | d9a7b9f94ace3e496f783eb7c664a4273d1aa93406ed39d1d606c148b6b9d032 |

## 2. Two split hashes, identified separately

- **Split BODY hash** `56382234fa2ee67cc9e340e2c44235085a70f0542ef896dd023915d1aeb12c63` is the `manifestSha256` field inside the split file. The evaluation binds this value (`splitManifestSha256` is read from `manifestSha256`, Evaluation.scala).
- **Split FILE sha256** `45201c7041e369436c8c1cad75e224d537b4ccfac2a05ac8d424299a309476e3` is the sha256 of the file bytes. The evaluation does not bind it.

## 3. Results (unchanged by the DISPUTED change; compared before and after)

- Calibration, researcher identity: n 128; TP 77, FP 0, TN 8, FN 0; precision 1.0 (77/77); recall 0.675 (77/114); F1 0.806.
- Calibration, work resolution: n 21; TP 16, FP 0; precision 1.0 (16/16); recall 0.762 (16/21); F1 0.865.
- Held-out, researcher identity: n 45; TP 40, FP 0; precision 1.0 (40/40); recall 0.889 (40/45); F1 0.941.
- Held-out, work resolution: n 6; TP 4, FP 0; precision 1.0 (4/4); recall 0.667 (4/6); F1 0.800.

## 4. Limits the reader must keep in view

- **Precision 1.0 is uninformative where there are no non-matches.** Held-out researcher identity (45) and every work-resolution partition are labelled MATCH only, so no false positive is possible there. Only calibration researcher identity has non-matches (8 rejected, 6 unresolved among the NON_MATCH labels).
- **Leakage checking is exact-key checking only.** Split.leakage flags a folded grouping key (work:, orcid:, oaauthor:, name:) in both partitions, a queue component spanning both partitions, or a pair in both partitions. It is not a general no-leakage proof.
- **Labels are single-reviewer and unadjudicated.** All 200 rows are SINGLE_REVIEWER, with 0 ADJUDICATED and 0 DISPUTED. Counts: 186 MATCH, 14 NON_MATCH, 0 UNSURE.
- **Candidate coverage is counted in pairs.** The batch-specific export (scratchpad/hadoop-batch-export/) is missing at least one endpoint for:
  - 113 of 114 calibration researcher-identity MATCH pairs;
  - all 21 calibration work-resolution MATCH pairs;
  - all 45 held-out researcher-identity MATCH pairs and all 6 held-out work-resolution MATCH pairs.
  That leaves one evaluable pair across the whole batch (the 1/1 in calibration researcher identity, from the fixture). The observed 1/1 cannot support a batch-wide recall estimate. Candidate recall is not measurable on this batch yet.

## 5. DISPUTED handling (code change)

A decisive row with adjudicationStatus DISPUTED is excluded from every decisive metric and counted separately in labelCounts.disputedExcluded. It re-enters only after a final status is recorded by a designated human adjudicator. The current batch has 0 DISPUTED rows, so no number changes. A new test (EvaluationSpec, "a DISPUTED decisive label is counted apart and is excluded from every decisive metric") failed before the change and passes after it.

## 6. Threshold observation (diagnostic only; no threshold recommended)

The shipped researcher-identity policy (accept 0.80, reject 0.30) accepts none of the 41 calibration probabilistic decisions. The maximum score is 0.753; none is ACCEPTED. 35 MATCH-labelled pairs and 6 NON_MATCH-labelled pairs are UNRESOLVED. Routed to match-policy review as a diagnostic. The shipped threshold stays pending calibration evidence that supports a change.

## 7. Split counts (pending approval)

Requested: keep DISPUTED rows in partition membership and total counts, shown separately, and exclude them from decisive class counts and metric denominators. The current split format counts DISPUTED rows as decisive and is frozen. This change needs a split-format version change and human approval. Not made yet. No DISPUTED rows exist, so no count changes today.

## 8. Verification

sbt check (orchestrator run on the settled tree): exit 0. Totals: entity-resolution 628, core 648, adversarial 880, hadoop 288, build 83; 0 failed.
