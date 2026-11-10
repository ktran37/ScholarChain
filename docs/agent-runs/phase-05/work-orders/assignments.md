# Phase 5 routed work orders

Every owner returns the exact structured report contract in its role file. The orchestrator saves reports under `agent-reports/`; the code-reviewer never writes its own report file.

| Order | Owner | Deliverable and gate |
|---|---|---|
| P5-WO-00 | orchestrator | Baseline, git inventory, Phase 4 prerequisite assessment, run-status, dependency/label blockers and artifact map |
| P5-WO-01 | domain-engineer | Audit existing core contracts; add necessary versioned decisions, evidence, canonical links and validation with serialization/negative tests; no Hadoop/Spark types |
| P5-WO-02 | entity-resolution-engineer | Early source-traceable human review queue, labeling instructions, evaluation schema and leakage-resistant split design; human supplies reviewed labels |
| P5-WO-03 | entity-resolution-engineer | Both resolution pipelines, policy/features/thresholds, bounded CJK policy, conflict-safe links, optional local-tested LLM boundary/cache, deterministic outputs and module-owned README/reproduction entry point |
| P5-WO-04 | hadoop-engineer, only if needed | Owner-scoped candidate-key changes for H2 with bounds, counters, regeneration and recall evidence; report downstream impact |
| P5-WO-05 | build-engineer, only if needed | Existing-module test/build wiring inside approved graph; route versions to dependency-updater only under required approval records |
| P5-WO-06 | test-engineer | Independent adversarial cases: Unicode/CJK, collisions, conflict chains, missing evidence, threshold boundaries, split leakage, overflow, malicious/malformed LLM output, cache invalidation, determinism and unresolved retention |
| P5-WO-07 | entity-resolution-engineer | Frozen human-reviewed gold-set evaluation, task/path metrics, sensitivity, raw predictions and error analysis; no invented labels |
| P5-WO-08 | documentation-engineer | User-facing documentation in owned paths; link actual commands, schemas, policy and evidence; no edits to agent-run records |
| P5-WO-09 | orchestrator | Current-tree checks and evidence assembly; read-only code-reviewer review, then owner repair and re-review until full APPROVE |

Route dataset acquisition/manifest changes to dataset-engineer only after required scope approval. Route external scripts to infra-engineer. Keep module-local reproduction/evaluation tools with entity-resolution-engineer. No constitutional change is implicit in any order. Parallel owner work is allowed only after contracts and ownership dependencies are settled; agents never call one another.
