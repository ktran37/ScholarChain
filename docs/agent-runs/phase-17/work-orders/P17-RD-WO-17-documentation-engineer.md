# P17-RD-WO-17 documentation-engineer: README tag lines without a commit hash

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`. File: `README.md` only.

Decision (the human, in chat, 2026-11-30): "change final tag", then chose "Fix README, then tag": the tag `final` moves from `fa509d5` to the commit that carries this README change. The human moves the tag (a tag force push, before the deadline of 2026-11-30 23:00 CST); no agent pushes. A commit cannot name its own hash, so the README must stop naming the tag's commit.

## Change

1. `README.md:3` (header): `**Final tag:** \`final\` (on commit \`fa509d5\`; this README line was updated in a later commit).` Replace the parenthesis with wording that names no hash, for example: the tag marks the submitted commit; `git rev-list -n 1 final` shows it.
2. `README.md:307` (replay step 1): same, no hash; keep "check out the submitted tag `final`".
3. `README.md:441` (row D01): "the final tag `final` is on `fa509d5` (header line)" becomes the same idea without a hash; the rest of the row unchanged.
4. `README.md:437` (the state note above the deliverable index): it says rows D01, D03, D17 and D18 were updated "after the final tag". Keep it true: after this change the tag is placed after these edits, so reword that clause minimally (for example "before the final tag was placed"), or leave it if you judge it still true; say which in your report.

No other line, no other file. Do not state where the tag points now; do not state that it was moved (the run status records that). Edit tool only; check that the links on the changed lines resolve. Do not commit. End with the report contract and the old and new text of each changed line.
