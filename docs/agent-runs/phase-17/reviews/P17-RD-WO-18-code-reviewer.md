# P17-RD-WO-18 code-reviewer: one-phase, one-session rule in the constitution

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** The diff is exactly the two lines the work order asks for. It changes no authority, tool, ownership, hook or permission, and `.claude/hooks/validate-agent-files.sh --all` passed ("VALIDATION PASSED", 18 agents).

## Findings

1. **LOW, the condition: "normally one commit" is overstated next to the history** (`CLAUDE.md:52`, `docs/agents.md:7`).
   - The wording is the course's own: `docs/course-assignment.md:308` and `:742`, and `docs/agent-runs/README.md:32`.
   - Phases 01 to 13 mostly fit one implementation commit plus one human commit that records the hash. The rule's exception clause does not name that hash-record commit (`git log --oneline | grep -c "record accepted"` = 23).
   - Phases 14 and 17 have many commits. `git log --oneline | grep -c phase-17` = 27, of which 12 are not human commits, and only 2 of those 12 are labelled late fix.
   - Options: (a) amend the wording, or (b) the human knowingly accepts the course wording in the ratification statement.
   - Human decision, in chat on 2026-11-30: option (b), "Accept in ratification".
2. **INFO: "no hook enforces it" is true.** No hook has a session or commit-count rule. `guard-dangerous.sh:16`, `:162` and `:294` mention sessions only for the override and for ratification. `settings.json:37` asks before each `git commit`, which is not a per-phase check.
3. **INFO: the late-fix and repair exception matches the course and the history.**
   - The course says, at `docs/course-assignment.md:3013`, to use one phase per commit "unless a repair requires a clearly labeled follow-up commit".
   - The labelled late fixes are `ee922ce`, `0571b51`, `b3466a9`, `8e332b8` and `188caf2`.
   - `/clear` matches the course text at line 742.
4. **INFO: scope.** `git diff --stat` shows 2 files, 2 insertions and 1 deletion. Rule 12 continues the numbering. The Topology text is kept and gains one sentence.
5. **INFO: no contradiction** with rule 8, rule 11, the "fresh contexts" sentence in Topology, or the amendment A "ONE commit" step.
6. **INFO: an error in the work order, not in the diff.** It cited the course rule at "around line 769"; the rule is at line 308. The orchestrator corrected the work order.

## Hook blocks (reported, not worked around)

- `git -C ... diff` is not on the code-reviewer allowlist.
- Alternation and escaped patterns were rejected as piped or compound commands. The reviewer reran them as one-pattern greps.
