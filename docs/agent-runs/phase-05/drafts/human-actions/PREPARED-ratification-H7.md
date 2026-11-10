# H7 ratification — PREPARED DRAFT

DRAFT — NOT APPROVED. Draft text only. Not a ratification. Written by the orchestrator, 2026-11-07.

**Destination (you save it):** `docs/agent-runs/phase-05/ratification-H7.md`
**Only you fill:** your decision (accept or decline), name, date, signature. No agent writes that file.

## Patch under ratification

- Patch: `docs/agent-runs/phase-05/drafts/PROPOSED-H7-adversarial-project-amendment.patch`
- Full SHA-256 (verified 2026-11-07 with `shasum -a 256`): `90dbd6fee6bb99591ae714f76207502a165566c4b9e4c64599b1805382050bd6`
- The earlier hash `bff1dd03...` is superseded (redrafted after review round 11, finding 9). Do not ratify `bff1dd03...`.
- Re-check before you sign: `shasum -a 256 docs/agent-runs/phase-05/drafts/PROPOSED-H7-adversarial-project-amendment.patch`. If the hash differs, this draft is stale; ask the orchestrator to refresh it.
- Explanation: [PROPOSED-H7-explanation.md](../PROPOSED-H7-explanation.md).

## Scope and affected files (from the patch explanation)

1. `CLAUDE.md`, module dependency boundaries: adds a test-only block `adversarial -> core, hadoop, entity-resolution`, and one bullet saying it is test-only and aggregated into `check`.
2. `docs/agents.md`, module-local tests note: one sentence on test-engineer ownership of the `adversarial` project, build.sbt definition staying with build-engineer, and `check` aggregation.

Facts it documents, which are already in `build.sbt`: `adversarial` depends on `core`, `hadoop`, `entityResolution` (`compile->compile;test->test`); it is aggregated into `root`, so `sbt check` runs it; no production project depends on it.

No agent's tools, ownership or autonomy is widened.

## Application and restart sequence (after you ratify)

1. You apply the patch yourself, or instruct factory-engineer to apply exactly this patch, verifying the hash first.
2. You commit it yourself, separately from other work.
3. Start a fresh session. The constitutional text takes effect only after the restart.

Until then, `CLAUDE.md` and `docs/agents.md` do not describe the `adversarial` project.

## Decision

- [ ] Ratify exactly the patch with the hash above — *(you tick; not selected by the draft)*
- [ ] Decline
- [ ] Request change

Name: ______  Date: ______  Signature: ______
