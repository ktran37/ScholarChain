# Phase 00 human gate

Reviewed: `.claude/agents/factory-engineer.md`, read line by line against the Phase 0 gate in README.md.

Decision: ACCEPTED

Manual changes: none to the seed file. The file was produced by an earlier Claude Code session that followed the Phase 0 work order in `prompt.md`.

Remaining risk: the agent declares `Bash`, which is broader than the eventual least-privilege target. Phase 1 must add the deterministic hooks (dangerous-command guard, secret-read denial, test-stop) before the agent is used for real work. Until then the seed agent is only used for Phase 1.

Gate checklist:
- [x] Frontmatter `name: factory-engineer`, explicit `tools:` field (checked).
- [x] Owns only control-plane artifacts; grants no application, data, build, or infrastructure authority.
- [x] States it cannot self-ratify and that changes take effect only after human ratification and a session restart.
- [x] Requires least privilege, the three audits, JSON and shell validation, and a complete diff report.
- [x] Lists the seven floor invariants.
- [x] Ends with a report contract.
- [x] Session restart. Pending: Phase 1 must start in a new `claude` session so this agent is loaded.

Accepted commit: recorded in `commit.txt` in Phase 1, since a commit cannot contain its own hash.

Accepted commit: `597741246654360d24a265f51a3980b27cbbf79f` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
