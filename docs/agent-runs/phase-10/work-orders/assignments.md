# Phase 10 routed work orders

**STATUS: AUTHORIZED IN CHAT** (2026-11-15, "start phase 10 follow work order in README"; see `../run-status.md`). Work order text: `prompt.md`. Every owner returns the structured report contract from its role file; the orchestrator saves reports under `agent-reports/`. Agents never call one another. Only one agent runs sbt at a time. Owners write logs in their own territory (for example `modules/<m>/target/p10-wo-NN/`); the orchestrator copies them to `verification/`.

| Order | Owner | Deliverable and gate |
|---|---|---|
| P10-WO-00 | orchestrator | Baseline, human decisions (`../run-status.md`), this routing |
| P10-WO-01 | domain-engineer | `modules/core`: an API-token secret reference (Secrets Manager name or ARN, never a value) in the `SecretsConfig` config contract, with validation and contract tests (decision 2). Module tests, then `sbt check` |
| P10-WO-02 | storage-engineer | `modules/storage-api`: `QueryJob` (IfVersion state machine, like `RunLedger`) and `IdempotencyKey` (IfAbsent, TTL) table schemas in `schema.Tables`, with contract tests (decision 3). Module tests, then `sbt check` |
| P10-WO-03 | service-engineer | After 01 and 02: `modules/services`: the six services of `prompt.md` on the JDK `com.sun.net.httpserver` (decision 1), bearer-token auth (decision 2), in-process bounded queue and worker pool with the new KV tables (decision 3), main-scope in-memory storageApi port implementations seeded from bounded fixtures (decision 4), every required test, an `*.example` token placeholder. No new library, no module-graph change. `sbt check`; report route table, status-code mapping, timeout policy, dependency graph, auth method, exact test counts |
| P10-WO-04 | documentation-engineer | After 03: API docs from recorded evidence, plus Phase 9 gate condition 4 (`docs/runtime-agents.md` section 20 check AH). Prose only |
| P10-WO-05 | orchestrator | Current-tree `sbt check`, evidence assembly, read-only `code-reviewer` review, owner repair and re-review until APPROVE |

Order: P10-WO-01 and P10-WO-02 in parallel (different modules; sbt runs serialized), then P10-WO-03, then P10-WO-04, then P10-WO-05. No constitutional change and no build change is implied.
