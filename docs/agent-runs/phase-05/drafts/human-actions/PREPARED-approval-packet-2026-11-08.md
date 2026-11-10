# Phase 5 approval packet — 2026-11-08 — DRAFT — NOT APPROVED

Prepared by the orchestrator. This packet asks for decisions only. Nothing here authorizes labels, a batch freeze, a commit, staging, network acquisition, cost, deployment or Phase 6. Phase 5 is NOT complete or accepted. Protected records are written only by you.

## 1. Review verdicts (current state)
- Independent review of WO-41 (retrieval metadata), WO-42 (validator v6 and split v6) and WO-43 (expansion opt-in): first review returned A APPROVE WITH CONDITIONS, B APPROVE WITH CONDITIONS, C REQUEST CHANGES, D (round-44 evidence) APPROVE as stated.
- Fixes for C were applied: output-folder guard on real paths (case and symlink), single read of the expansion data, output directory recorded, and the provenance pin updated to the sidecar change made by the dataset review fixes (A-1 to A-4). Dataset fixes: the committed files are written only after every check passes; ledger verification compares time, sha, bytes and URL.
- Technical check: round 46 `sbt check` exit 0 on the current tree (fingerprint df8476d3…); totals core 648, entityResolution 615, hadoop 288, adversarial 880, build 83, all 0 failed. Evidence: docs/agent-runs/phase-05/verification/round46-orchestrator-sbt-check.txt.
- PENDING: the code-reviewer re-check of the sidecar and the fixes (round 19). No verdict yet. No technical APPROVE exists for the final tree.

## 2. Match policy for expansion pairs (decision needed)
Source-metadata check (dataset-engineer, read-only; these are PROPOSED relationships, not labels): all 12 WORK_RESOLUTION HARD_NEGATIVE pairs in the expansion queue are notice/original pairs. Each has reciprocal Crossref relations (update-to / updated-by; one also a correction field). The notice title starts "Erratum:". Under your policy (a separately identified correction, erratum or comment is distinct from the original), every proposed outcome is NON_MATCH. Pair 12 also involves a comment on a 1985 paper that is not in the sample.

Pairs (DOIs; year of notice): 1 10.1063/1.871604 / 10.1063/1.872620; 2 10.1063/1.529488 / 10.1063/1.529562; 3 10.1063/1.1147584 / 10.1063/1.1148454; 4 10.1063/1.124934 / 10.1063/1.125853; 5 10.1063/1.532859 / 10.1063/1.533313; 6 10.1063/1.874176 / 10.1063/1.874221; 7 10.1063/1.531858 / 10.1063/1.531955; 8 10.1063/1.467170 / 10.1063/1.468520; 9 10.1063/1.1149416 / 10.1063/1.1149732; 10 10.1063/1.530561 / 10.1063/1.531022; 11 10.1063/1.531092 / 10.1063/1.531223; 12 10.1063/1.527663 (a comment) / 10.1063/1.529908.

Options:
- **M1 (recommended): record as source-relationship evidence only.** The pairs are annotated "notice of original, source-established"; no label is written; the queue stays unlabeled.
- **M2: approve as labels.** This needs an individual approval for each pair, in a record you write. A blanket approval is not accepted as human review of individual pairs.

## 3. Gold-set route (decision needed)
- Repository check: no human-reviewed labels exist. The label templates are empty (666 rows, 0 filled cells). No suitably licensed, source-traceable, human-reviewed gold set was found in the repository.
- **Option (a) — existing gold set:** not available now. Using one would need acquisition of external data, which is not authorized. Not actionable.
- **Option (b) — amendment (recommended):** state that the following claims remain UNSUPPORTED in the final report: precision, recall and F1 against human labels; confusion matrices by task and path; error analysis (10 false positives and 10 false negatives); threshold sensitivity on labels; calibration and held-out split on labels; the human-reviewed negative count (zero); the hard-negative and CJK coverage targets (CJK 0 in both tasks; some strata short); real-model LLM metrics (NOT RUN).
- Supported under (b): deterministic reproduction of the queue and batch; provenance and hashes; candidate-generation counts (candidates, not truth); validator and split mechanisms and their compatibility tests; source-metadata relationships above.
- Approving (b) authorizes only: a human-written amendment record (you write it), and the documentation of those unsupported claims. It does NOT authorize labels, a batch freeze, or any claim that the gate is met.

## 4. N/A reviewer decision (decision needed; the exact code)
Current code (modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Labels.scala, lines 333-344):
> `private val RawPlaceholders: Set[String] = Set("n/a")`
> `def reviewerProblem(reviewer: String): Option[String] = { val trimmed = reviewer.trim; if (trimmed.isEmpty) Some("reviewer is missing") else if (RawPlaceholders.contains(trimmed.toLowerCase(Locale.ROOT))) Some(s"reviewer '$trimmed' is a placeholder, not a person") ...`

Meaning: the reviewer field of a label row. The raw value "N/A" (any letter case, surrounding spaces allowed) is a placeholder, not a person. It is refused before the name normalisation, so the surname "Na" and "Na Kim" stay accepted.
Effect: a row whose reviewer is "N/A" is rejected by validate-labels and cannot count toward the human-reviewed total or enter the gold set as an authenticated reviewer.
- **N1 (recommended): keep refused.** Consistent with the choice you already made (A) and with the rule that a placeholder never counts as a human reviewer.
- **N2: accept.** Only if you specifically want "N/A" to mean an unreviewed example; that would still not count as human review and would need a separate field, which is not proposed.

## 5. Retrieval-date disclosure (accept or mark unverified)
- Request-log timestamps (request-ledger.jsonl, explicit UTC): the committed expansion records were retrieved between 2026-11-08T00:07:07Z and 2026-11-08T00:07:54Z (window basis: list pages seq 10 and 11; committed record seqs listed in the sidecar).
- Local Central time on the same moments: 2026-11-07 18:07 to 18:08. The "future" date is the UTC calendar date of that same instant, not a later event.
- Caveat (must be disclosed): the timestamps come from this machine's clock. No HTTP Date header was saved and the clock was not checked against an external time source.
- Effect: provenance metadata only (retrieval_date, timezone, window). No candidate, label or split depends on it.
- **D1 (recommended): accept the UTC date with the machine-clock caveat stated in the sidecar.** The sidecar already states it.
- **D2: mark the retrieval instant UNVERIFIED** in the sidecar, and keep the request-log values as the only evidence.

## 6. Batch and queue (decision needed)
- The original frozen queue and batch (review-queue/) are unchanged and remain the only frozen batch.
- The expansion queue (review-queue-expanded-v1/) is generated, unlabeled, and NOT frozen.
- A replacement batch is NOT frozen. Re-freezing does not satisfy the human-label requirement.
- **B1 (recommended): keep the original batch; do not freeze an expanded batch yet.** Freezing an expanded batch is allowed only after the human match-policy decision (section 2) and the evaluation route (section 3) are settled, in a new directory.

## 7. The specific action each approval authorizes
- Section 2 M1: annotate the 12 pairs as source-established relationships in a documentation record. No label.
- Section 3 b: a human-written amendment record, and documentation of the unsupported claims. No labels.
- Section 4 N1: no code change (current behaviour kept).
- Section 5 D1: no change (current sidecar kept).
- Section 6 B1: no freeze.
- Nothing here authorizes staging, a commit, network acquisition, cost, deployment or Phase 6.

## 8. Response
Reply with one choice for each of: section 2 (M1 or M2), section 3 (a or b), section 4 (N1 or N2), section 5 (D1 or D2), section 6 (B1 or a different instruction). Pending items (the round-19 re-review) will be reported before any further action.
