# Phase 5: data expansion request (SUPERSEDED by the human's 2026-11-06 session decision; see PREPARED-data-expansion-approval-record-text.md; kept as history)

(Original text follows.)

# Phase 5: data expansion request (DRAFT, NOT APPROVED, NOT EXECUTED)

Prepared by the orchestrator, 2026-11-06, from review rounds 1 and 2 (findings F6 and N11) and the batch manifest `modules/entity-resolution/review-queue/batch-manifest.json`. Nothing in this file is an approval. No dataset has been fetched or changed. Dataset acquisition belongs to `dataset-engineer`, and only after you approve scope, size and licence handling in writing (a human-written record, not this file).

## Why it is requested (measured, not assumed)

The committed samples (`datasets/samples/**`: DBLP 76 records, Crossref 40, OpenAlex works 40, OpenAlex authors 30, three synthetic ORCID files) give a 568-pair queue that collapses to 34 independent components. The frozen 200-pair labeling batch has these shortfalls (manifest `shortfalls`):

| Gap | Current | Consequence |
|---|---|---|
| CJK pairs, either task | 0 | The H2 spaceless-CJK key (`name-keys-cjk/1`) and CJK name handling cannot be evaluated on real data. Recall is NOT RUN. |
| Work hard negatives (similar title, different DOI) | 0 | Work precision / false-positive behaviour is unmeasurable; every non-conflict work pair is a same-DOI copy. |
| Work common names / other non-trivial work pairs | 0; only 17 non-trivial work pairs in total | A 60/40 split of the work task leaves held-out strata too small for meaningful metrics. |
| Independent components | 34 (effective independent sample size) | Held-out results will be coarse whatever the label count. |

## Smallest request that would close the gaps (for your edit)

1. **CJK author names (about 150 works).** OpenAlex works whose authorships contain Han, Kana or Hangul display names, with the matching Crossref record for each DOI present, and the DBLP record where the DOI also exists in DBLP. Purpose: CJK pairs for both tasks and a real-data candidate-recall check of the CJK keys.
2. **Work hard negatives (about 30 works).** Same-venue, similar-title works with different DOIs (multi-part papers, proceedings front matter, erratum/reply pairs) from the sources already in the manifest.
3. **Common-surname authors (about 100 works).** Works by authors sharing common surname blocks (for example Wang, Li, Zhang, Liu, Chen, Kim, Lee), across at least two sources, to add independent components and non-trivial researcher pairs.
4. **Bounds to confirm or change.** At most about 300 to 400 works in total, at most a few MB of JSON, fetched once with the existing scripts under `datasets/scripts/` and recorded in the dataset manifest with source, date, version, query and hashes. No ORCID personal-data expansion beyond what `datasets/schemas/personal-data.md` already permits.

## Acceptance targets (so "closed" is testable; edit as you wish)

After expansion and regeneration: at least 60 independent components in the queue (now 34); at least 30 CJK pairs in the researcher task and at least 10 in the work task; at least 20 work hard negatives (similar title, different DOI); at least 40 non-trivial work pairs (now 17). If a target cannot be met from the selected sources, the evaluation summary must say so.

## Consequences you should know

- Expansion invalidates the frozen queue, batch and every hash. The sheets are regenerated deterministically BEFORE any label is collected (the current sheet wording is already fixed after review rounds 3 and 4; the sheets would be regenerated once more only if you change the labeling-instruction wording or approve this expansion); labels collected earlier would be orphaned.
- Selection must be recorded: source, query, filters, date and a fixed seed, in the dataset manifest, with record hashes.
- The approval record is written by you, not by an agent, and must use a protected name such as `docs/agent-runs/phase-05/human-gate-data-expansion.md` (the guard protects `human-gate*.md`); an unprotected name does not count.

## What I cannot decide or assert

- Licence and terms for each source and the exact query selection are for `dataset-engineer` to check against `datasets/dataset-manifest.yaml` and the source terms and to report. I have not verified them.
- Whether the expansion is worth doing before labeling, or whether you prefer to label the current batch first and accept the CJK and work-hard-negative gaps, is your call. Labeling the current corrected batch is possible without any expansion; the gaps would then be recorded as limits in the evaluation summary.

## Your options

- A. Approve (edit scope above, then write the approval record yourself). I then route a bounded fetch to `dataset-engineer`, regenerate the queue and a new stratified batch (only before any label exists), and re-run review.
- B. Decline. Label the current batch; CJK and work hard negatives stay documented as unmeasured.
- C. Approve a smaller subset (state which numbered items).

Reply with the option (and edits). I will not fetch data, change the manifest, or alter the frozen batch until a written approval exists.
