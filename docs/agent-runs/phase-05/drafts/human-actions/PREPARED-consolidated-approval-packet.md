# Phase 5 consolidated approval packet — DRAFT — NOT APPROVED

Prepared by the orchestrator, 2026-11-07. This packet is a set of decisions for you. It is not an approval, and nothing in it authorizes a commit, staging, deployment, cost, labels, or Phase 6. Do not sign or select anything on the agents' behalf. The protected final record, `docs/agent-runs/phase-05/human-gate.md`, is written only by you.

## 1. Current state (evidence you can check)

- Current tree: fingerprint `f8254443a35f16d3fb92426a87dfe41a8285dc63c1cff49bcd2bf44ee92aefa0`.
- Current `sbt check`: round 39, exit 0 captured, before and after the same fingerprint. Totals: core 648, entityResolution 575, hadoop 288, adversarial 881, build 83, all 0 failed. Log: `docs/agent-runs/phase-05/verification/round39-orchestrator-sbt-check.txt`.
- Technical review: closing review round 22 gives **APPROVE WITH CONDITIONS** (the condition is recording one low-severity known limit, now routed to the owners). The full Phase 5 gate is NOT passed. The technical verdict is not a human acceptance.
- Requirement traceability: `docs/agent-runs/phase-05/traceability.md`. Requirements still PENDING or HUMAN-INPUT: labels (at least 200 human-reviewed pairs), evaluation metrics, frozen split, leakage review for labels, Phase 6 handoff, summary, human acceptance.

## 2. Decisions that need you

### D1. Data expansion authorization (REQUIRED before any new data is fetched)
- Draft text: `drafts/PREPARED-data-expansion-approval-record-text.md` (between the BEGIN and END markers). Summary: at most 400 works; at most 10,000,000 downloaded payload bytes; at most 1,000,000 bytes per committed file; at most 3,000,000 bytes across committed samples; source terms, provenance, no paid access, no cloud cost, no ORCID expansion.
- Measured: committed samples are 1,091,230 bytes. About 100 more works fit under the committed total. 400 untrimmed works need about 7.3 MB more.
- Choose: (A) approve as drafted (coverage is capped by what fits), (B) approve with a higher committed total (4,000,000 suggested), (C) approve with trimmed-record projections (you name the fields), or (D) decline.
- If you approve: you save the record yourself at `docs/agent-runs/phase-05/human-gate-data-expansion.md`, filling only your name, date and signature. Nothing is fetched until that file exists.

### D2. Labels for the final 200-pair batch (REQUIRED for the gate)
- No human-reviewed labels exist anywhere in the repository. The current template is empty; no compliant existing gold set was found.
- Process: after D1 (if approved), one queue regeneration, then the final hashed batch is announced. You label it using `drafts/human-actions/PREPARED-labeling-instructions.md`. Destination: `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`. The agents will not create or fill it.
- Choose: (A) you will label the batch; (B) defer labeling and accept that the gate cannot pass. (A requirement-change alternative would need a separate, explicit packet; none is proposed here.)

### D3. Surname policy for reviewer names (OPEN)
- Current behaviour (traced and tested): these whole values are REFUSED as reviewer names: Na, Bard, Opus, Haiku, Human, Model, Name, System, Test, Auto, Entity, Resolution, Claude, Mistral, Bot, Agent, Tool, Gemini, Copilot. The fixture words Mock, Dummy, Synthetic and Fixture are refused as any token.
- Options: (A) keep the refusals; (B) narrow them (name which words stay refused); (C) add an allowlist of real names that are never refused.
- Practical effect: a real person whose name is one of these words cannot sign labels until this is decided. Name validation is best-effort and cannot prove a person is human.

### D4. Whether "ai" counts as a tool word for spaced and joined forms (OPEN, low severity)
- "AI Bot" is refused; "AIBot", "AIEngineer" and "AI Engineer" are accepted. Options: (A) keep as a recorded known limit; (B) count "ai" as a tool word (behaviour change, with a test).

### D5. Configured evidence bound is not read at runtime (OPEN)
- Decision already made: the configuration field `entityResolution.maxEvidencePerDecision` is REQUIRED with no implicit default. The code-level limit of 64 entries (rejected, never truncated) applies to the default decision validator.
- Gap: no production code reads the configured value; the configured bound is currently informational.
- Options: (A) keep it documented as informational until a later phase; (B) wire the configured value into the production decision validator (a behaviour change, to be implemented and tested).

### D6. Resolver version and manifest format (decided; confirm nothing else)
- Decided 2026-11-07: resolver `er-resolve/9` (YES); manifest `resolution-manifest-v2` with v1 refused.

### D7. Review-tool version (decided: record now, bump later)
- `er-review-tooling/1` is NOT bumped. The reviewer-validation change is recorded in the documentation. The bump happens at the planned regeneration after data expansion. Committed queue files still carry their 2026-11-06 hashes and are not regenerated now.

### D8. Adversarial test dependency (decided: keep; does NOT ratify H7)
- `adversarial -> entityResolution` stays as a test-only dependency (`build.sbt` lines ~146-151). This does not ratify the constitutional patch and does not authorize a commit.

### D9. Constitutional patch H7 (separate; not decided here)
- Patch: `drafts/PROPOSED-H7-adversarial-project-amendment.patch`. Verified SHA-256 at the time of this packet: `90dbd6fee6bb99591ae714f76207502a165566c4b9e4c64599b1805382050bd6`.
- Draft ratification text: `drafts/human-actions/PREPARED-ratification-H7.md`. Destination if you ratify: `docs/agent-runs/phase-05/ratification-H7.md` (yours to write). Re-check the hash before signing.

### D10. Identity rule for one source record (decided: FORBID)
- Two distinct author positions of one source record sharing an identifier are a CONFLICT for review, never ACCEPTED or merged. Exact repeated copies still collapse as duplicates. Implemented and tested. Resolver version `er-resolve/9` reflects this.

## 3. Requirements still open (what the gate needs)

1. D1 decision, then the expansion record saved by you, then dataset acquisition within bounds, then one queue regeneration.
2. D2: 200 human-reviewed pairs (task counts, strata and independent groups reported after labeling).
3. Frozen calibration/held-out split and independent leakage review after labels.
4. Evaluation (precision, recall, F1, confusion, coverage per task and path), error analysis, sensitivity analysis, repeat runs, real-model LLM metrics (NOT RUN unless separately authorized).
5. Phase 6 handoff, orchestrator summary, evaluation summary, and a closing review that returns exactly APPROVE on the final tree.
6. Your human acceptance in `docs/agent-runs/phase-05/human-gate.md`.

## 4. Do now / do later

**Do now (decisions only):** D1 (choose A–D), D2 (choose A or B), D3 (choose A–C), D4 (A or B), D5 (A or B), and confirm D6–D10.

**Do later:** save the expansion record (only if D1 is approved); label the final 200-pair batch; write the human gate record after evaluation and a final APPROVE.

## 5. What you must NOT expect from the agents

- No labels, reviewer identities, signatures, approvals, or decisions are created by agents.
- No protected record (`human-gate*`, `ratification*`, `commit.txt`) is written by agents.
- No commit, stage, deployment, cost, or Phase 6 start is authorized by this packet.
