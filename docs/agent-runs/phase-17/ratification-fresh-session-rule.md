# Phase 17: ratification of the one-phase, one-session rule (P17-RD-WO-18)

Constitutional change, made on 2026-11-30 after the Phase 17 gate. It writes an existing process rule into the constitution and does not change any authority.

Change:
- `CLAUDE.md`, "Rules for every agent": new rule 12, "One phase, one session." One project phase uses one fresh orchestrator session (or `/clear`) and normally one commit. A clearly labelled late-fix or repair commit is the exception. This is a process rule; no hook enforces it.
- `docs/agents.md`, Topology: one sentence with the same rule, pointing to `CLAUDE.md` rule 12.
- No other line changed.

Source of the rule: the course assignment (`docs/course-assignment.md:308` and `:742`) and the evidence format (`docs/agent-runs/README.md:32`).

Effect:
- No tool, ownership, permission, hook, MCP or autonomy change for any agent.
- `.claude/hooks/validate-agent-files.sh --all` passed.

Author: factory-engineer ([report](agent-reports/P17-RD-WO-18-factory-engineer.md)).

Review: code-reviewer, APPROVE WITH CONDITIONS ([review](reviews/P17-RD-WO-18-code-reviewer.md)). The condition is finding 1: "normally one commit" is overstated next to this repository's history. Every phase also has a separate human commit that records the accepted hash, and Phases 14 to 17 have many commits (Phase 17 has 27).

I accept the course's own wording knowingly, as a stated norm and not as a description of past phases. Phases 14 to 17 did not follow it: their extra commits are labelled work-order, approval-record, late-fix and hash-record commits, and the history shows them.

The change takes effect after this ratification, the commit and a fresh session.

I reviewed the diff. Decision: ratified.

Name: Kim Ngan Tran   Date: 2026-11-30   Signature: KNT
