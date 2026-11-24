# P17-WO-01c and P17-WO-03c documentation-engineer: repair round 1 (review B)

Source: `docs/agent-runs/phase-17/reviews/P17-WO-08-code-reviewer-B.md` (APPROVE WITH CONDITIONS). Common rules: `P17-COMMON-rules.md`. Check each finding against its evidence before changing text. Text only.

- **WO-01c (author of the pages): `docs/architecture.md`, `docs/data-lineage.md`.** Findings 2 (cite `UnicodeAdversarialSpec.scala`, state the split-boundary limit), 3 (architecture line 184: committed defaults against the Phase 15 override, and which was deployed), 8 (counter and reject lists of 4.3 to 4.7). Also one dated note in `docs/entity-resolution.md` at the sentence of finding 7.
- **WO-03c (author of the pages): `docs/threat-model.md`, `docs/runbook.md`, `docs/api-reference.md`.** Findings 3 (threat-model 182, runbook 71), 4 (`docs/api-reference.md:211`, and the same error at `docs/rest-api.md:303`), 9. Also one dated note in `docs/rest-api.md` section 4 (finding 7). Keep line counts of `docs/rest-api.md` and `docs/entity-resolution.md` stable where a test or page cites them by line (`scripts/test/test-doc-citations.sh` is the check; run it).

Finish with the report contract and a per-finding table.
