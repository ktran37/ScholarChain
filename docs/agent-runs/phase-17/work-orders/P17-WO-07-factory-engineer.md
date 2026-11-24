# P17-WO-07 factory-engineer: amendment patch (PROPOSED, not applied)

Common rules: `P17-COMMON-rules.md`. Do not edit any constitutional file. Produce one patch and return its text in your final message inside one fenced block, so that `git apply --check` passes at the current HEAD; the orchestrator saves it as `docs/agent-runs/phase-17/amendment-B.patch`.

1. `CLAUDE.md` "Module dependency boundaries": make the `services` line match `build.sbt` (`services -> core, rag, storage, entity-resolution`; gate item G1 (a), `docs/agent-runs/phase-13b/human-gate-part-b.md`), and only the sentences that contradict it.
2. `reports/final-report.md` (the path the README Phase 17 work order names): add it to the documentation-engineer row of `docs/agents.md` and, as an exact anchored path, to the documentation-engineer pattern of `allowed_write_re` in `.claude/hooks/guard-dangerous.sh`; the documentation-engineer role file only if it lists its paths.

Nothing else. Say what each hunk widens or narrows, what the README matrix text needs (it already names "the final report"), and the ratification steps. If you cannot produce exact hunks without editing files, work on copies in a temporary directory outside the repository.
