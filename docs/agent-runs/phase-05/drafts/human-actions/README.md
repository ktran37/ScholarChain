# Phase 5 human-action packet: do now / do later

DRAFT — NOT APPROVED. Drafts are not authorization. Nothing here is signed, decided or labeled. Written 2026-11-07 by the orchestrator.

Current evidence: [round 20 sbt check](../../verification/round20-orchestrator-sbt-check.txt) (exit 0 captured, fingerprint `3e2960155ae4e89fc66d0e53feaedd44523e90a31f553527aaf2a0c2cd241257` before and after).

## DO NOW

1. **Confirm the labeling wording.** Read the "Labeling instructions" and "Work-version convention" paragraphs in [modules/entity-resolution/README.md](../../../../../modules/entity-resolution/README.md) (near lines 143-158). Confirm they match your adopted text. Nothing to fill in the repo; reply to the orchestrator "wording confirmed" or give a correction.
2. **Decide data expansion.** Read [PREPARED-data-expansion.md](PREPARED-data-expansion.md). If you approve, you save the record yourself at **`docs/agent-runs/phase-05/human-gate-data-expansion.md`** (the protected `human-gate*` name; agents cannot write it). Fill only your name, the signing date and signature. Nothing is fetched until that file exists and matches the bounds.
3. **Decide the H7 ratification.** Read [PREPARED-ratification-H7.md](PREPARED-ratification-H7.md). Verify the patch hash yourself (`shasum -a 256 docs/agent-runs/phase-05/drafts/PROPOSED-H7-adversarial-project-amendment.patch`). If you ratify, you save **`docs/agent-runs/phase-05/ratification-H7.md`** and fill the decision, name, date and signature. A ratified constitutional change then needs a fresh session.
4. **Decide the open choices.** Read [PREPARED-unresolved-decisions.md](PREPARED-unresolved-decisions.md) and write your decisions in your own record. Agents will not select them.

## DO LATER (after the prerequisites)

5. **Final labels (after expansion and one batch regeneration).** When the orchestrator announces the final hashed 200-pair batch, label a copy of its template. Destination: **`modules/entity-resolution/review-queue/batch-labels-reviewed.csv`**. Prerequisite: [PREPARED-batch-labels-reviewed.PENDING.md](PREPARED-batch-labels-reviewed.PENDING.md) becomes a real template only after the final batch exists. Read [PREPARED-labeling-instructions.md](PREPARED-labeling-instructions.md) first.
6. **Final human gate.** After evaluation and the final-tree review verdict is APPROVE, you complete **`docs/agent-runs/phase-05/human-gate.md`** from [PREPARED-final-human-gate.md](PREPARED-final-human-gate.md). Only you write it. Prerequisite: all PENDING rows resolved by evidence.
7. **Commit record.** After any commit, you record its hash in your own commit record (never agent-written).

## Prerequisites summary

| Step | Needs |
|---|---|
| 2 | nothing beyond your reading |
| 5 | step 2 saved, expansion done, final batch announced, one regeneration |
| 6 | labels, evaluation, final-tree APPROVE |
