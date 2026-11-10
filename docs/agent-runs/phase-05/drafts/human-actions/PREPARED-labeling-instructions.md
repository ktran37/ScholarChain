# Labeling instructions — PREPARED DRAFT (final text pending the final batch)

DRAFT — NOT APPROVED. Written 2026-11-07. Final sha256 values are filled in only when the final batch exists.

**Destination for labels:** `modules/entity-resolution/review-queue/batch-labels-reviewed.csv` (pending; see [PREPARED-batch-labels-reviewed.PENDING.md](PREPARED-batch-labels-reviewed.PENDING.md)).

## Instruction text (adopted by you, verbatim)

> For each pair, decide whether the records describe the same person or the same work. Consider the source evidence together; identifiers, names, titles and author positions may contain errors. Label MATCH when the evidence supports the same entity, NON_MATCH when it supports different entities, and UNSURE when evidence is insufficient or contradictory. Record supporting evidence or checked sources in notes. Do not use resolver predictions as labels.

## Work-version convention (adopted by you, verbatim)

> Label MATCH when source evidence establishes that both records describe the same intellectual work, including a preprint, accepted manuscript or published version. Do not assume conference and journal papers are the same work merely because they are related. Label NON_MATCH for separate works, including corrections, comments, replies, separate numbered parts, and a thesis versus an article derived from it. Label UNSURE when the relationship cannot be established or an extension may represent a separate work. Different DOIs alone do not determine the human label. Record the supporting evidence and version relationship in notes.

## Counting rules (already in the module)

- UNSURE counts as manually reviewed but is excluded from binary calibration and metrics.
- Report reviewed, decisive (MATCH/NON_MATCH) and UNSURE counts separately. Never force decisive labels to reach a count.
- Reviewer names must be real; test-only, synthetic and fixture reviewers are refused.

## Source hashes (to be filled for the final batch)

- batch-manifest sha256: PENDING
- batch-labels-template sha256: PENDING
- queue sha256: PENDING
