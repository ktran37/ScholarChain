# Phase 5 final human-gate worksheet — PREPARED DRAFT

DRAFT — NOT APPROVED. This worksheet collects evidence; it is not the gate. Missing evidence is marked PENDING. Written 2026-11-07.

**Destination (you complete it):** `docs/agent-runs/phase-05/human-gate.md`
**Only you fill:** your decision, name, date, signature. The orchestrator has not filled any decision field.

## 1. Current evidence

| Item | Status | Evidence |
|---|---|---|
| Latest captured `sbt check` | PASS (exit 0, captured) | [round 20](../../verification/round20-orchestrator-sbt-check.txt); fingerprint `3e2960155ae4e89fc66d0e53feaedd44523e90a31f553527aaf2a0c2cd241257` before and after |
| Round 19 exit status | NOT RECORDED (capture bug; not backfilled) | [round 19 log](../../verification/round19-orchestrator-sbt-check.txt), [note](../../verification/round19-evidence-note.md) |
| Technical review verdict on final tree | PENDING | fresh review requested 2026-11-07; result to be recorded |
| Full-gate independent review verdict | PENDING (must be exactly APPROVE) | none yet |

## 2. Requirement checklist

Status key: DONE = implemented and tested; PARTIAL; PENDING = needs evidence or human input.

| Requirement | Status |
|---|---|
| Exact identifier rules, normalization, features, versioned policy, thresholds, conflict detection | DONE (module and tests; see round 20) |
| LLM adjudication bounded, strict schema, candidate-bound IDs, cache keys | DONE structurally; live LLM metrics NOT RUN |
| At least 200 distinct manually reviewed pairs | PENDING (no labels; batch not final; expansion record missing) |
| Frozen calibration/held-out split and no-leakage review | PENDING (needs labels) |
| Precision, recall, F1, confusion matrices per task and path, with denominators | PENDING (needs labels) |
| Error analysis (10 FP, 10 FN when available) | PENDING (needs labels) |
| Threshold sensitivity analysis | PENDING (needs labels) |
| Repeat runs deterministic, provenance complete | PENDING for final batch |
| Phase 6 handoff and links | PENDING |
| Summary, evaluation report, handoff | PENDING |
| Human acceptance | PENDING (human only) |

## 3. Limitations already accepted or open

- Run-scoped canonical IDs; best-effort label guard; manual reviewer-authenticity checks; measured scale limit (human decisions 2026-11-06, item 9).
- Guarded pair and bridge-cluster decisions: see [PREPARED-unresolved-decisions.md](PREPARED-unresolved-decisions.md).
- Committed samples limit: see [PREPARED-data-expansion.md](PREPARED-data-expansion.md).

## 4. Constitutional items

- H7 ratification: PENDING your decision. Draft: [PREPARED-ratification-H7.md](PREPARED-ratification-H7.md).

## 5. Labels and reviewers

- Final batch: PENDING (after expansion and one regeneration).
- Reviewed labels file: PENDING. See [PREPARED-batch-labels-reviewed.PENDING.md](PREPARED-batch-labels-reviewed.PENDING.md).
- Reviewer identities and timestamps: PENDING (human-supplied only).

## 6. Decision (human only)

- [ ] Accept Phase 5 — *(not selected by this worksheet)*
- [ ] Do not accept
- [ ] Accept with listed conditions

Name: ______  Date: ______  Signature: ______
