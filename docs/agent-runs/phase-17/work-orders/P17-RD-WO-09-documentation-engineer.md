# P17-RD-WO-09 documentation-engineer: demonstration video link

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`.

## Facts (from the human, in chat, 2026-11-30)

- The human recorded the demonstration video on 2026-11-30 and gave its link: <https://youtu.be/5lEImj1jUN8>.
- It was recorded with no live stack (torn down 2026-11-30): it shows archived evidence of the 2026-11-29 redeploy and of Phase 15, plus commands run locally at recording time (the offline replay aid is a gitignored recording aid, not committed).
- The API responses captured on 2026-11-29 about 12:10-12:15Z (run-status line 75, then under `target/`) are now in the repository at `docs/agent-runs/phase-17/verification/p17-redeploy/live/demo-check/` (9 JSON files: `readyz`, `query-evidence`, `evidence-d2`, `evidence-identity`, `explain`, `d4`, `d5`, `node`, `neighbors`).
- Nobody other than the human has watched the video. Do not state its duration, and do not claim which demonstration items it covers.

## Do

Replace each "not recorded yet / to be recorded / link added by the human" statement about the video with: recorded by the human on 2026-11-30 from archived evidence (no live stack), plus the link. Places found (check for others with `grep -n -i 'video\|to be recorded\|not recorded yet'`):

1. `README.md:3` (keep "Final tag: to be added by the human"; add the video link).
2. `README.md:268` (Known limitations, "No live stack").
3. `README.md:302` ("Video: to be added by the human").
4. `README.md:459` (row D19: status and link columns). Status may become "done" only in the sense of "recorded and linked"; say it was recorded from archived evidence with no live stack.
5. `reports/final/final-report.md:164` (section 6.2, Demonstration row).
6. `docs/experiments.md:810-812` (item 14).
7. `docs/demo-script.md:3`, `:5`, `:247` (tick the checkbox at 247). In `docs/demo-script.md`, add one sentence that the API responses shown for 2026-11-29 are in the `demo-check/` folder above (relative link).

Only the submission part of `README.md`; do not change the course assignment text or the authority matrix. Use the Edit tool, not Bash, for edits.

## Do not

- Do not quote or cite anything from the instructor.
- Do not touch `docs/agent-runs/**` (orchestrator and human evidence).
- No result, number, or claim not in the facts above.

## Done when

Every place above says the video is recorded and gives the link; a relative link check over the changed files reports 0 bad links (paste the line). End with the standard report contract.
