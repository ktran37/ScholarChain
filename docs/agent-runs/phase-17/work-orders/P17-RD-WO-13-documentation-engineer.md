# P17-RD-WO-13 documentation-engineer: billed cost reading of 2026-11-30

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`. Run after P17-RD-WO-12 (same files).

## Fact (from the human, in chat, 2026-11-30)

The human read the bills and wrote: "update coset: aws 6.18, anthoropic 0.71, voyage 0". Recorded as billed spend to date, read by the human on 2026-11-30, the same basis as the 2026-11-23 reading (AWS $3.78, Anthropic $0.63, Voyage $0, total $4.41):

| Line | 2026-11-23 | 2026-11-30 | Change (derived) |
|---|---|---|---|
| AWS | $3.78 | $6.18 | +$2.40 |
| Anthropic | $0.63 | $0.71 | +$0.08 |
| Voyage | $0 | $0 | $0 |
| Total | $4.41 (17.6 % of $25) | $6.89 (27.56 % of $25) | +$2.48 |

The change since 2026-11-23 covers the Phase 17 redeploy window (2026-11-29 to 2026-11-30) and anything else billed in between; do not attribute it wholly to the redeploy. The reading is a lower bound: AWS billing lags up to about a day and the cleanup ended about 2026-11-30T06:47Z. No account cost call was made by any agent; the human read the bills.

## Do

Update the cost statements to this reading, keeping the 2026-11-23 reading as history:

- `reports/final/final-report.md` section 20 (cost table, the "Phase 17 redeploy (an estimate; the bill was not read)" paragraph: compare the window estimate with the +$2.48 change, labelled derived), and the limitations line "No final bill, and the Phase 17 window's bill was not read".
- `docs/experiments.md` sections 4.1 and 4.4 (billed readings and the Phase 17 cost), and any other "bill was not read" statement for Phase 17.
- `README.md` submission part: any cost figure or "bill not read" statement (Results in brief, Known limitations).
- Grep for `3.78`, `4.41`, `17.6`, `bill was not read`, `not read` across `README.md`, `docs/**` (except `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`) and `reports/final/**` to find the rest.

## Also: stale deliverable-index rows (README "Deliverable index")

Checked by the orchestrator against the course "Required deliverables", "README requirements" and "Submission logistics" lists (the human pasted them in chat on 2026-11-30): every README item is present; these rows are stale:

- D01 "partial: the final tag and instructor access are the human's": the tag `final` exists on `fa509d5` (pushed 2026-11-30); instructor access is still the human's and has no evidence in the repository.
- D03 "done to Phase 16; Phase 17 open": the Phase 17 human gate is signed (`docs/agent-runs/phase-17/human-gate.md`, 2026-11-28, accepted commit `b1425ab`); the redeploy results gate is `human-gate-redeploy-results.md`.
- D17 and D18 "accepted only after the final review": the final review and the Phase 17 gate are done; cite them.

Also update the "State on 2026-11-24 ..." sentence above the table to name the rows changed on 2026-11-30.

Do not touch `docs/agent-runs/**`. No other number. Edit tool. Link check over changed files (0 bad). Do not commit. End with the standard report contract and the changed lines.
