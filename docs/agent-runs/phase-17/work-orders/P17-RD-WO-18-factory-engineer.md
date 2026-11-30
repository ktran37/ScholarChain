# P17-RD-WO-18 factory-engineer: state the one-fresh-session-per-phase rule in the constitution

Orchestrator work order, 2026-11-30. Owner: `factory-engineer`. Files: `CLAUDE.md` and `docs/agents.md` only.

Decision (the human, in chat, 2026-11-30): "fix factory-01". The process rule "One project phase uses one fresh orchestrator session and normally one commit" is in the course assignment (`docs/course-assignment.md`, line 308, rule 9 of the agent-constitution list, with related text at 742 and 3013; this work order first said "around line 769", which code-reviewer found to be wrong) and in the evidence format (`docs/agent-runs/README.md:32`), but in neither constitutional file. The practice already followed it (one session or `/clear` per phase; README replay steps 7 and 11).

## Change

1. `CLAUDE.md`, "Rules for every agent": add the rule in the same style as the others, either as a new numbered rule or inside rule 9 (hub and spoke), your call. Content: one project phase uses one fresh orchestrator session (or `/clear`) and normally one commit; a clearly labelled late-fix or repair commit is the exception. Say nothing that the evidence does not support; do not claim it was enforced by a hook.
2. `docs/agents.md`, "Topology": one sentence with the same rule, pointing to `CLAUDE.md`.

No other line, no other file. No authority, tool, ownership or hook change: this states an existing process rule. Status PROPOSED until the human ratifies; it takes effect after ratification, the commit and a fresh session. Run `.claude/hooks/validate-agent-files.sh --all` and report its output. Do not commit. End with the standard report contract and the exact old and new text of each change.
