# Phase 5 label provenance, 283-row gold set — PREPARED DRAFT — NOT APPROVED

Written for: the human labeler and approver. Drafted by the orchestrator on 2026-11-10. A draft for you to copy, check and sign. It attests to nothing until you sign it, and no agent signs it.

**Destination:** `docs/agent-runs/phase-05/human-gate-label-provenance-283.md` (the protected `human-gate*` name; agents cannot write it).

**Supersedes** the earlier draft `PREPARED-label-provenance-229-2026-11-10.md`, which covered a 229-row set that is no longer the evaluation basis. Your signed `human-gate-label-provenance.md` (the 200-row file, 8 November) stays as written; this record adds the 83 and states the method for the whole set.

**Verify these yourself before signing:**

```
shasum -a 256 docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv
shasum -a 256 docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv
shasum -a 256 modules/entity-resolution/review-queue/batch-labels-reviewed.csv
```

---

# Phase 5 label provenance: the 283-row gold set

## 1. What this record covers

| File | Rows | MATCH | NON_MATCH | sha256 |
|---|---:|---:|---:|---|
| `verification/rule2-evaluation/combined-labels-283.csv` (the evaluated gold set) | 283 | 187 | 96 | `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16` |
| `modules/entity-resolution/review-queue/batch-labels-reviewed.csv` (part 1) | 200 | 186 | 14 | `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c` |
| `verification/rule2-evaluation/rule2-labels-approved.csv` (part 2) | 83 | 1 | 82 | `41c321917d6560a131c9838515002faac461e575f530cc04b525d5e97e87ec11` |

All rows record a single reviewer and `SINGLE_REVIEWER`; 0 ADJUDICATED, 0 DISPUTED, 0 UNSURE.

## 2. How the labels were produced

Both parts were produced the same way and this record states it plainly, so that no reader infers a stronger or a weaker process than took place.

**A model proposed a label for every pair. I reviewed each one against the source records and the label recorded is my decision.**

Part 1, the 200-row batch:
- Suggestions are preserved beside my decisions in `drafts/human-actions/ai-assisted-review-01/REVIEW-01.md` (pairs 1-20) and `drafts/human-actions/REVIEW-21-200.md` (pairs 21-200).
- For pairs 21-200 the suggestions were 149 MATCH, 6 NON_MATCH and 25 UNSURE. My decisions across all 200 were 186 MATCH, 14 NON_MATCH and 0 UNSURE: I resolved every UNSURE suggestion to a definite label and changed the non-match count from 6 to 14.
- Overrides are recorded, for example pair 25, suggested UNSURE and decided MATCH, where I identified the person as Junghwan Park.

Part 2, the 83 new hard-negative candidates (9-10 November):
- These pairs exist because the queue was regenerated with negative-generating rules (`review-queue-rules/2`); before that, work resolution had no candidate that could be a non-match.
- The assistant supplied a suggested label with written reasoning and a confidence mark for each of the 83, and flagged three rows as needing closer attention: the one suggested MATCH (`pair-af876276253d819eb3d0c1fa359127f2`, two DOI registrations of one 1998 DAC paper) and two proceedings-volume-against-paper rows. The sheet carried no rule name and no category tag.
- I reviewed all 83 and my decisions are those recorded. My approval reached the orchestrator as one statement covering the sheet rather than as 83 separate messages, so the session artifacts show a single approval event; this record is the account of the review behind it.
- The `notes` column of `rule2-labels-approved.csv` was generated before I gave this account and describes the rows as approved in bulk. It has deliberately not been rewritten after the fact. This record is the fuller account and takes precedence over that column.

## 3. Limits a reader must keep in view

1. **The labels are not independent of the system they measure.** They were model-proposed and human-reviewed. A review step shares the anchor of the proposal it reviews, so agreement between labels and matcher is not fully independent evidence. Where a proposing model and the matcher would make the same error, review may not catch it.
2. **Single reviewer, no adjudication.** 283 rows, 0 ADJUDICATED, 0 DISPUTED. There is no second opinion on any pair and no inter-reviewer disagreement rate to report.
3. **The labeler and the gate approver are the same person.** Reviewer authenticity rests on this attestation; no independent check exists.
4. **The part-1 UNSURE suggestions were all resolved to definite labels** (25 of 180 proposals), so the 0 UNSURE count should not be read as every pair having been clear-cut.
5. **The part-2 negatives are easy, not hard.** Each differs in given name, or in DOI, title and author list. They make precision measurable; they do not stress the matcher.

## 4. What I attest

I, ____________, confirm that:

- [ ] I reviewed every one of the 283 gold labels myself, against the source records, and each recorded label is my own decision.
- [ ] Section 2 describes accurately how the labels were produced, including that a model proposed a label for every pair.
- [ ] I accept the limits in section 3 as recorded limits of this evidence.
- [ ] The three sha256 values in section 1 are ones I computed myself.

If any box is left unticked, this record does not support the 283-row set and the evaluation falls back to whatever a signed record does cover.

## 5. What this record does not do

- It does not claim the labels are independently produced, double-reviewed or adjudicated.
- It does not change any label; the two source files stay exactly as they are.
- It does not accept Phase 5, adopt the regenerated rule-2 queue as the committed queue, authorize a commit, or authorize Phase 6.

Name: ____________
Date: ____________
Signature: ____________
