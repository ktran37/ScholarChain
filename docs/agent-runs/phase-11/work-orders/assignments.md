# Phase 11 routed work orders

**STATUS: AUTHORIZED IN CHAT; NOT STARTED** (2026-11-15, "start phase 11 follow work order in README"; see `../run-status.md`, including "Session handoff": routing starts at P11-WO-01 in a fresh session). Work order text: `prompt.md`. Every owner returns the structured report contract from its role file; the orchestrator saves reports under `agent-reports/`. Agents never call one another. Only one agent runs sbt at a time. Owners write logs in their own territory; the orchestrator copies them to `verification/`.

| Order | Owner | Deliverable and gate |
|---|---|---|
| P11-WO-00 | orchestrator | Baseline, human decisions (`../run-status.md`), this routing |
| P11-WO-01 | build-engineer | `build.sbt`: add `services % "compile->compile;test->test"` to the `adversarial` project's `dependsOn`, and update the module-graph comment with the approval reference (`docs/agent-runs/phase-11/run-status.md`, section "Module-graph decision: tests/adversarial -> services (test scope)"). No other change. `sbt check` |
| P11-WO-02 | test-engineer | After 01: adversarial tests under `tests/**` for every category in `prompt.md`, without production edits; all local tests run; live AWS integration tests not run (see `../run-status.md`). `sbt check`; exact counts, failures, coverage by requirement, residual risks; production defects reported as BLOCKED-ON OWNER, failing tests left in place |
| P11-WO-03 | code-reviewer | After 02: the read-only adversarial review of the complete repository and the full current diff, in the 12-point order of `prompt.md`; APPROVE or REQUEST_CHANGES |
| P11-WO-04 | owners, by finding | Repair loop of `prompt.md`: findings grouped by owner, owner fixes and runs its gate, test-engineer reruns relevant tests, code-reviewer rereads the diff, until APPROVE or human escalation |
| P11-WO-05 | orchestrator | Current-tree `sbt check`, evidence assembly, gate proposal under `drafts/` |
