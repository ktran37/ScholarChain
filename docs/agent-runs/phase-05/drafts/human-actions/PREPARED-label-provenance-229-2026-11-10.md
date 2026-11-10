# Phase 5 label provenance, combined 229-row set — PREPARED DRAFT — NOT APPROVED

Written for: the human approver and labeler. Drafted by the orchestrator on 2026-11-10. This is a draft for you to copy, check and sign; it is not a record and it attests to nothing. No agent signs it.

**Destination:** `docs/agent-runs/phase-05/human-gate-label-provenance-229.md` (the protected `human-gate*` name; agents cannot write it).
**Supersedes nothing.** The existing `human-gate-label-provenance.md` stays as written; it covers the 200-row file only. This record covers the combined set and discloses the method for both parts.

**Before you sign, check these yourself:**

```
shasum -a 256 docs/agent-runs/phase-05/verification/supplemental-evaluation/combined-labels.csv
shasum -a 256 docs/agent-runs/phase-05/verification/supplemental-evaluation/supplemental-labels-confirmed.csv
shasum -a 256 modules/entity-resolution/review-queue/batch-labels-reviewed.csv
```

---

# Phase 5 label provenance: combined 229-row evaluation set

## 1. What this record covers

| File | Rows | MATCH | NON_MATCH | UNSURE | sha256 |
|---|---:|---:|---:|---:|---|
| `verification/supplemental-evaluation/combined-labels.csv` (the evaluation set) | 229 | 198 | 28 | 3 | `39c5c2946997f21e1354cc55baf1e4cb179f522494e2bb9c291089dcc518ac7a` |
| `modules/entity-resolution/review-queue/batch-labels-reviewed.csv` (part 1) | 200 | 186 | 14 | 0 | `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c` |
| `verification/supplemental-evaluation/supplemental-labels-confirmed.csv` (part 2) | 29 | 12 | 14 | 3 | `ff944a8e319a37e0da00c79b04edf8b19709dee24ec389f3ca1613ddf00c4c39` |

Part 1 plus part 2 is the combined set. All rows record a single reviewer and `adjudicationStatus SINGLE_REVIEWER`; there are 0 ADJUDICATED and 0 DISPUTED rows.

## 2. How the labels were produced (disclosure)

Both parts were produced the same way, and this record states that method plainly so no reader infers a stronger process than took place.

**For every pair in both parts, a model proposed a label and I confirmed, corrected or overrode it in conversation after checking the archived source records.** No label was written to a file by an agent. The decisions are mine; the initial proposals were not.

Part 1 (the 200-row batch):
- Worksheets: `drafts/human-actions/ai-assisted-review-01/REVIEW-01.md` (pairs 1–20) and `drafts/human-actions/REVIEW-21-200.md` (pairs 21–200). Both preserve the model's suggestion beside my decision.
- For pairs 21–200 (180 pairs) the model's suggestions were 149 MATCH, 6 NON_MATCH and 25 UNSURE. My final decisions across all 200 were 186 MATCH, 14 NON_MATCH and 0 UNSURE.
- I resolved every UNSURE suggestion to a definite label rather than leaving it UNSURE. Where I overrode a suggestion the worksheet records it, for example pair 25, which the model suggested UNSURE and I confirmed as MATCH, identifying the person as Junghwan Park.
- `REVIEW-21-200.md` records that I accepted the proposed labels for the remaining 170 pairs in chat and confirmed checking the sources for each pair.
- My earlier attestation `human-gate-label-provenance.md` (signed 8 November) covers this file and states that I personally reviewed the 200 pairs. That statement stands. It did not describe the model-proposal step; this record adds that disclosure.

Part 2 (the 29 supplemental rows):
- Produced on 9 November. Each row carries the note "Assistant-suggested and confirmed by the user in chat."
- 14 of the 29 are NON_MATCH, and they supply the work-resolution and held-out non-match labels that part 1 lacked.
- 3 are UNSURE and are excluded from every decisive metric by the evaluation engine.

## 3. Limits a reader must keep in view

1. **The labels are model-proposed and human-confirmed, not independently produced.** A confirmation step shares the anchor of the proposal it reviews. Agreement between the labels and the system is therefore not fully independent evidence, and where the matcher and the proposing model reason alike, a shared error would not be caught by this process.
2. **Single reviewer, no adjudication.** 229 SINGLE_REVIEWER rows, 0 ADJUDICATED, 0 DISPUTED. There is no second opinion on any pair and no disagreement rate to report.
3. **The labeler and the gate approver are the same person.** Reviewer authenticity is a self-attestation; no independent check exists.
4. **UNSURE suggestions were resolved to definite labels** in part 1 (25 of 180 proposals). A reader should not treat the 0 UNSURE count in part 1 as evidence that every pair was clear-cut.
5. **Part 2 was reviewed in a single session** on 9 November, recorded with one timestamp, rather than pair by pair over time.

## 4. What I attest

I, Kim Ngan Tran, confirm that:

- [ ] I checked the archived source records for each of the 229 pairs and the label recorded is my decision.
- [ ] Section 2 describes accurately how the labels were produced, including the model-proposal step for both parts.
- [ ] I accept the limits in section 3 as recorded limits of this evidence.
- [ ] The three sha256 values in section 1 are ones I computed myself.

If any box is left unticked, this record does not support the combined set and the evaluation falls back to the 200-row file alone.

## 5. What this record does not do

- It does not claim the labels are independently produced, double-reviewed or adjudicated.
- It does not change any label; the two source files stay exactly as they are.
- It does not establish reviewer authenticity, which stays a separate decision in the human gate.
- It does not accept the Phase 5 gate, authorize a commit, or authorize Phase 6.

Name: Kim Ngan Tran
Date: Nov 10
Signature: KNT
