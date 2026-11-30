# P17-RD-WO-12 documentation-engineer: move the course assignment out of the README

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`.

Decision (the human, in chat, 2026-11-30): "Move to docs file". The README still carries the original course assignment (`README.md:464` "# Course assignment (kept for reference)" to the end, line 3827). Move it to a docs file.

## Do

1. Create `docs/course-assignment.md` holding README lines 464 to 3827 **verbatim** (the text, the two dated correction notes, every table), with only these changes:
   - A short first paragraph saying it was moved from `README.md` on 2026-11-30 (P17-RD-WO-12), unchanged apart from the link fixes below, and that earlier evidence citing README line numbers refers to the README at the commit cited there.
   - The section "## Agent authority and ownership matrix" (README lines 791 to 819, up to but not including "## Required factory artifacts") is NOT moved: in the new file, replace its body with one line linking to `../README.md#agent-authority-and-ownership-matrix`. Keep the heading so its anchor still exists.
   - Relative links inside the moved text were written relative to the repository root; rewrite each so it resolves from `docs/` (for example `docs/x.md` becomes `x.md`, `scripts/README.md` becomes `../scripts/README.md`). In-file anchors (`#...`) stay as they are when the target heading moved too.
2. In `README.md`, delete lines 464 to the end, except the "## Agent authority and ownership matrix" section, which stays in `README.md` verbatim (same heading text, so the anchor `#agent-authority-and-ownership-matrix` is unchanged; `CLAUDE.md` and `docs/agents.md` name that README section as the authority). Put it at the end of the README, under a short lead-in sentence that it is the ratified matrix kept from the course assignment.
3. Update README line 5 and every other link in the submission part that points into the moved text (`#course-assignment-kept-for-reference`, `#demonstration-requirements`, phase or requirement anchors, deliverable rows) to `docs/course-assignment.md#...`.
4. Update links and plain references to README assignment sections in `docs/**` (except `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`) and `reports/final/**`, for example `docs/demo-script.md` "README \"Demonstration requirements\"". Do not touch `docs/agent-runs/**`, `CLAUDE.md`, `docs/agents.md` or `.claude/**`; if a link there breaks, list it in RISKS (they are evidence or constitutional files and cite the README at a commit).

## Check

- `git show HEAD:README.md | sed -n '464,3827p'` compared with `docs/course-assignment.md` differs only in the intro paragraph, the matrix stub, and rewritten relative link targets. Paste a summary of that diff (counts of changed lines by kind).
- The README matrix section is byte-identical to `git show HEAD:README.md | sed -n '791,819p'`.
- A relative link and anchor check over `README.md`, `docs/course-assignment.md`, and every other file you changed: 0 bad. Paste the result line. Also report how many links from `docs/**` (outside agent-runs) and `reports/**` pointed into the moved README sections before, and that none is left broken.
- Use the Edit and Write tools for prose; a script may extract the verbatim lines. Do not commit. End with the standard report contract.
