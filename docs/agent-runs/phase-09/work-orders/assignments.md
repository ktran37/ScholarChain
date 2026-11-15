# Phase 9 routed work orders

**STATUS: AUTHORIZED IN CHAT** (2026-11-14, see `../run-status.md`). Work order text: `prompt.md`. Every owner returns the structured report contract from its role file; the orchestrator saves reports under `agent-reports/`. Agents never call one another. Only one agent runs sbt at a time.

| Order | Owner | Deliverable and gate |
|---|---|---|
| P9-WO-00 | orchestrator | Baseline, human decisions, this routing |
| P9-WO-01 | rag-engineer | `modules/rag` and `prompts/**`: the ten runtime stages of `prompt.md` (planner, resolver, metrics, path finder, community analyst, semantic context, evidence builder, synthesis, claim verification, audit) against `storageApi` ports, with a language-model port and a deterministic local model; versioned prompts and JSON schemas; bounded structured-output retry; context and token budgets; abstention; prompt-injection tests; Phase 7 condition 3 and Phase 8 condition 3 (findings 4, 6). Contract gaps in `modules/core` or `modules/storage-api` are returned as BLOCKED-ON OWNER, not edited. No new library. `sbt check` |
| P9-WO-01x | domain-engineer or storage-engineer | Only if P9-WO-01 returns BLOCKED-ON OWNER for a contract gap |
| P9-WO-02 | test-engineer | After P9-WO-01: versioned benchmark-query suite (30+ questions across the README categories) with labels derived from the frozen Phase 6/7 sample outputs, a human spot-check list, and cross-module gate tests (no user text becomes database code; ambiguous names abstain; every numerical and path claim has evidence IDs; unsupported claims removed or labeled; prompt injection; graph and semantic retrieval evaluated separately). Under `tests/**` |
| P9-WO-03 | documentation-engineer | Runtime agent documentation from recorded evidence: prompt versions, schemas, operations, templates, verification and abstention rules, benchmark results, known failure modes. Prose only |
| P9-WO-04 | orchestrator | Current-tree `sbt check`, evidence assembly, read-only `code-reviewer` review, owner repair and re-review until APPROVE |

Order: P9-WO-01 (and any 01x), then P9-WO-02, then P9-WO-03, then P9-WO-04. No constitutional change is implied.
