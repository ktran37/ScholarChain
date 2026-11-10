# Evaluation-requirement amendment 

---

Approver: Kim Ngan Tran
Date: 7 Nov
Signature: KNT

## Decision

I choose option (b) from the approval packet of 2026-11-07: I amend the Phase 5 evaluation requirement as stated below.

## What is amended

The following claims are NOT supported in this phase and must be reported as unsupported in the final Phase 5 report:

1. Precision, recall and F1 against human-reviewed labels.
2. Confusion matrices by task and by match path.
3. Error analysis with 10 false positives and 10 false negatives.
4. Threshold sensitivity on human labels.
5. Calibration and a held-out split on human labels (both policies remain uncalibrated).
6. The human-reviewed negative count (currently zero).
7. The CJK and hard-negative coverage targets (CJK is zero in both tasks; the hard-negative target is not met by human review).
8. Real-model LLM metrics (not run).

## What this does not authorize

- No labels are created, filled, or inferred.
- No batch is frozen, and no replacement batch is produced.
- No claim is made that the Phase 5 gate is met.
- No final acceptance, staging, commit, network acquisition, cost, deployment, or Phase 6.

## Source of the list

The unsupported-claims section of `docs/entity-resolution.md` (section 12a), and the decisions record `docs/agent-runs/phase-05/human-decisions-2026-11-07.md` ("Approval packet choices").
