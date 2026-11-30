# P17-RD-WO-18 factory-engineer report (saved by the orchestrator, 2026-11-30)

- STATUS: DONE (PROPOSED until the human ratifies). OWNER: factory-engineer. FILES CREATED: none.
- FILES MODIFIED:
  - `CLAUDE.md`: new rule 12, "One phase, one session." One project phase uses one fresh orchestrator session (or `/clear`) and normally one commit. A clearly labelled late-fix or repair commit is the exception. This is a process rule; no hook enforces it. Rules 1 to 11 are unchanged.
  - `docs/agents.md`, Topology: one sentence appended, "One project phase uses one fresh orchestrator session (or `/clear`) and normally one commit (`CLAUDE.md` rule 12)."
- PRIVILEGE DELTA: none for the 18 agents and the orchestrator. No tool, ownership, permission, MCP, hook, `settings.json` or role-file change. All seven floor invariants are intact.
- COMMANDS RUN:
  - `.claude/hooks/validate-agent-files.sh --all`: exit 0, "VALIDATION PASSED" (JSON parses, names unique, frontmatter of 18 agents, hooks, commands).
  - `python3 -m json.tool` on `settings.json` and `.mcp.json`: both parse.
  - `bash -n` and `test -x` on the 4 hooks: pass.
  - `shellcheck`: exit 1, 7 info-level findings, all in files this change did not touch (SC2016 and SC2015/SC2013 in `guard-dangerous.sh` and `validate-agent-files.sh`).
- EVIDENCE: the rule's course source is `docs/course-assignment.md:308` and `:742`, not line 769 as the work order first said. The late-fix exception matches `188caf2`, `8e332b8`, `b3466a9`, `0571b51` and `ee922ce`.
- RISKS: none beyond the open wording question (rule 12 as a new number, and the human's hash-record commits being covered by "normally").
- MANUAL ACTION REQUIRED: the human ratifies, commits by path and starts a fresh session.
- BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
- NEXT GATE: code-reviewer, then the human's ratification.
