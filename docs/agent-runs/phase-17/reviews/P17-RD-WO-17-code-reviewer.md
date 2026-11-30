# P17-RD-WO-17 code-reviewer: README tag lines without a commit hash

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.**

## Condition (finding 1)

README.md:437 says rows D01, D03, D17 and D18 were updated "before the final tag was placed". That is true once `final` is moved to the commit carrying this change. As long as the tag still sits on `fa509d5`, the line is false. The human must move the tag before 2026-11-30 23:00 CST.

## Passes

- **Scope (2):** exactly 4 changed lines (3, 307, 437, 441), each as the work order asks. No line says where the tag points or that it was moved.
- **No stale tie (3):** in `git show HEAD:README.md`, `fa509d5` appeared only at lines 3, 307 and 441, and all three are fixed. The other "tag" hits are AWS resource tags or image tags.
- **Replay commands (4):** `git checkout final` and `git rev-list -n 1 final` are correct for an annotated tag. A clone made before the move needs `git fetch --tags --force`.
- **Links (5):** the four relative links on line 437 resolve.
- **Report only (6):** no file in `docs/` outside `docs/agent-runs/`, and nothing in `reports/final/final-report.md`, names `fa509d5` or the final tag. The search used history (`git log -S` and `-G`), because `git grep` is not on the reviewer allowlist.

## Hook blocks (reported, not worked around)

- `git -C ... diff` and `git grep` are not on the code-reviewer allowlist.
- Patterns with `|`, a backtick or a backslash were rejected as piped or compound commands.
- The reviewer reran with plain allowlisted forms.
