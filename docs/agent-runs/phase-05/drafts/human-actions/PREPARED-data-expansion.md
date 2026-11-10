# Data-expansion authorization — PREPARED DRAFT

DRAFT — NOT APPROVED. This is not a record and grants no authority. Written by the orchestrator, 2026-11-07. The full proposed record text, which you can paste, is in [../PREPARED-data-expansion-approval-record-text.md](../PREPARED-data-expansion-approval-record-text.md) (between `=== BEGIN RECORD TEXT ===` and `=== END RECORD TEXT ===`).

**Destination (you save it):** `docs/agent-runs/phase-05/human-gate-data-expansion.md`
**Only you fill:** approver name, signing date, signature. Do not let any agent fill them.

## Proposed bounds (exact)

| Bound | Value | Source |
|---|---|---|
| Works, total | at most 400 | your recorded decision (2026-11-06, item 4) |
| Downloaded record payload | at most 10,000,000 bytes (response bodies of every record-returning request, including retries and discarded responses) | same |
| Per committed sample file | at most 1,000,000 bytes | same |
| Committed samples, total | at most 3,000,000 bytes | your recorded decision; see shortfall below |
| Source terms, provenance, no paid access, no cloud cost, no ORCID expansion | unchanged | your decision |

Raw downloads stay in untracked `datasets/.cache/`. Only the selected subset may be committed.

## Measured current state (checked 2026-11-07)

- Committed samples under `datasets/samples/`: **1,091,230 bytes** total (the larger JSONL files: OpenAlex works 528,307 bytes for 40 works; Crossref 204,832 bytes for 40 works).
- Headroom under the 3,000,000-byte committed total: about **1,908,770 bytes**, which fits roughly **100 more works** at the current density (about 18.3 KB per OpenAlex-plus-Crossref work), not 400.
- 400 untrimmed works would need about **7.3 MB more** committed samples (about 8.4 MB total).

## Shortfall, stated plainly

The 400-work ceiling cannot be fully committed under the 3,000,000-byte committed total without field-trimmed records. Trimming is a design choice for you; this draft does not authorize it. The agent will report the measured shortfall and the smallest necessary increase. It will NOT raise any limit.

## Decision for you

- **A.** Approve as drafted (committed total 3,000,000; coverage capped by what fits).
- **B.** Approve with a higher committed total (the orchestrator suggests 4,000,000 if you want near-full coverage without trimming; the arithmetic is in the measured state above).
- **C.** Approve with trimmed-record projections (you name the fields).
- **D.** Decline.

Mark your choice in your own record. This draft does not select one.

## Prerequisite and effect

Nothing is fetched until your record exists and matches its bounds. Then dataset-engineer acquires, records byte totals, hashes and selection, and reports shortfalls. The queue is regenerated once, and the labeling batch is regenerated before any labels exist.
