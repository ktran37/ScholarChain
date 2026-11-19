# Work order P13B-B10-DOCS-02: docs follow-up after the ER timeout repair (documentation-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources:
- your own report, `agent-reports/p13b-b10-docs-documentation-engineer-report.md`, RISKS 2-6;
- `agent-reports/p13b-b6-repair-02-service-engineer-report.md`;
- `agent-reports/p13b-b7-follow-06-infra-engineer-report.md`;
- `agent-reports/p13b-b5-repair-03-rag-engineer-report.md`.

All limits of `work-orders/P13B-B10-DOCS-documentation-engineer.md` apply.

## Changes

1. **The ER per-call timeout, now known.** `docs/entity-resolution.md` section 14 and `docs/runtime-agents.md` section 0B: replace "see the current models page / B6-REPAIR-02 had not reported" with the facts.
   - Rule `services-er-call-timeout/1`; 435 s at the deployed settings.
   - `--max-seconds` of at least 495, or the job exits 2. `run-batch-task.sh` refuses entity-resolution below `--max-minutes` 11.
   - No call starts after an interrupt or when less than one call's timeout is left.
   - Worst case 300 requests and 614,400 output tokens per 100 calls, input tokens on top.
   - A call abandoned at the bound may still be billed.
   - Version bumps: `services-er-adjudicator/3`, `services-er-job/2`, `services-batch-main/3`.
   - Point to `prompts/models/models-v4.md` as the current page.
2. **Stale cross-references.** Point every "current models page" link you added at `models-v4.md`. Fix line numbers that moved in `BatchMain.scala` and `EntityResolutionJob.scala`; prefer citing names to line numbers.
3. **`docs/rest-api.md` section 20, check M.** The replay block is stale (`.dependsOn(core, rag)`). Mark it superseded and point to the current graph in `build.sbt`. Add a plain replacement command that needs no pipes or subshells, if one exists. If none does, state that the block cannot be replayed under this pass's host rules.
4. **`docs/entity-resolution.md` header and section 10.** Split `/6` is called "current" there, and "no human labels" is stated. Mark both as Phase 5 history. Point to the frozen `/7` (Part A, `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` and the frozen manifest). Give no metric; no held-out evaluation has run (H1).

## Verification and report

- Path check on every cited path.
- Replay every replay block you change.
- Run `bash scripts/test/test-doc-citations.sh`.
- No sbt: test-engineer's gate is running.
- End with the report contract (STATUS ... NEXT GATE).
