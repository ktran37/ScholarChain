# Human-reviewed gold set: options for approval — DRAFT — NOT APPROVED

Prepared by the orchestrator, 2026-11-07. This packet does not change any requirement and authorizes nothing. Choose one option, or none. No agent will create human labels.

## What exists today (checked)
- The repository contains NO human-reviewed labels. The label templates (`labels-template.csv`, `batch-labels-template.csv`) are empty; the review queue entries are `UNREVIEWED` by design.
- No existing compliant gold set was found in the repository or in the Phase 3 and Phase 4 records.
- The Phase 5 gate requires at least 200 distinct manually reviewed candidate pairs (README, Phase 5 evaluation requirements; acceptance checklist).

## Option A — you label the final 200-pair batch (RECOMMENDED)
- The requirement stays exactly as written.
- Prerequisites: the retry outcome (or the fallback you choose) and one queue regeneration, then the batch is announced with hashes.
- You label it with `drafts/human-actions/PREPARED-labeling-instructions.md`; destination `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`.
- Effect: the gate can pass if the evaluation is valid. Negatives come from labels you assign; no label is inferred by any tool.

## Option B — change the evaluation requirement to a smaller reviewed set (requires explicit approval)
- Proposed wording to replace "at least 200": a minimum of N distinct reviewed pairs, with N chosen by you (for example 100), with the reduced evidence stated as a limitation in the final report.
- Effect: a smaller sample gives wider uncertainty on precision and recall; the gate text must be changed by you, not by an agent.
- The change itself is a requirement change and must be recorded as your decision before any batch work.

## Option C — use an existing external gold set (NOT authorized; listed for completeness)
- No external set has been identified or evaluated for licence, provenance, or identity-label quality. Using one would require a separate approval packet covering its licence, its label provenance, its overlap with the expansion data, and a human review of the labels it provides.
- Not proposed by the orchestrator at this time.

## Decision (human only; leave blank until you choose)
- [ ] Option A (keep the 200-pair requirement; you label)
- [ ] Option B (reduce to N = ____ with the limitation stated)
- [ ] Option C (separate packet required first)

Name: ______  Date: ______  Signature: ______
