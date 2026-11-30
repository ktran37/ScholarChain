# P17-RD-WO-14 code-reviewer: assignment move and billed cost reading

Orchestrator work order, 2026-11-30. Owner: `code-reviewer`. Read-only.

Review the uncommitted change from two documentation-engineer work orders (`git diff` plus the untracked `docs/course-assignment.md`):

1. **P17-RD-WO-12** (`work-orders/P17-RD-WO-12-documentation-engineer.md`): the course assignment moved from `README.md` (HEAD lines 464 to 3827) to `docs/course-assignment.md`. Check: the move is verbatim apart from the intro, the matrix stub, and relative link targets rewritten for `docs/`; the "Agent authority and ownership matrix" section stays in `README.md` byte-identical (`CLAUDE.md` and `docs/agents.md` name it there); every link into the moved text from the README submission part, `docs/**` (outside agents.md, agent-runs, incidents) and `reports/final/**` resolves; renamed headings left no broken inbound link; plain "README" references that now mean the course text are correct and quotations were left alone; the README still has every item of the course "README requirements" list.
2. **P17-RD-WO-13** (`work-orders/P17-RD-WO-13-documentation-engineer.md`): the human's billed reading of 2026-11-30 (AWS $6.18, Anthropic $0.71, Voyage $0; recorded in the last `run-status.md` entries) in README, `docs/experiments.md` 4.1 and 4.4, final report section 20, summary row and limitations; arithmetic; no claim that the +$2.48 change is the window's cost alone; the 2026-11-23 reading kept as history. Deliverable rows D01, D03, D17, D18 and the "State on ..." sentence: each claim matches the cited gate and review records.
3. The orchestrator's appended `run-status.md` lines.

Return a verdict with findings ranked by severity and the standard report contract.
