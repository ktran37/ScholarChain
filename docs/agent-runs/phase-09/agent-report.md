# Phase 09 final agent report (assembled after the phase closed)

Assembled by the orchestrator on 2026-11-24, after the phase closed, so that the phase has one top-level report. It is an index, not a record made at the time, and it adds no claim about what an agent ran or found: the agents' own reports (listed at the end) and `human-gate.md` are the record. The file lists come from git, not from the agents: every file changed by the phase's commits (`820ee3d`, `bffc9b8`: the commits whose subject starts with this phase's label, plus those named in `commit.txt`), excluding `docs/agent-runs/`.

STATUS: COMPLETE (human gate decision: ACCEPT WITH CONDITIONS; accepted commit `820ee3d` in `commit.txt`)
OWNER: rag-engineer, test-engineer, code-reviewer, documentation-engineer
- The agents with a report, work order or review file in this phase's folder. `code-reviewer` reviewed only.
WORK ORDER: `docs/agent-runs/phase-09/prompt.md` (a copy of `work-orders/prompt.md`)

FILES CREATED:
- `docs/runtime-agents.md`
- `modules/rag/src/main/resources/org/scholarchain/rag/coverage/common-words-v1.txt`
- `modules/rag/src/main/resources/org/scholarchain/rag/coverage/places-v1.txt`
- `modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/AnswerSynthesis.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimText.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/CoverageLists.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceBuilder.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceFacts.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GapNotes.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphStages.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/NameFold.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryAudit.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryPlanner.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ResearcherResolver.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RunScopedStore.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/safety/SafeText.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/safety/UntrustedText.scala`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/bridges/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/community-membership/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/component-membership/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/coreness/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/edge-support/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/path-evidence/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/researcher-metrics/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/jsonl/researcher-resolution/part-00000.jsonl`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/AFFILIATED_WITH/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/AUTHORED/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/COAUTHORED_WITH/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/HAS_TOPIC/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/Institution/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/Researcher/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/Topic/part-00000.csv`
- `modules/rag/src/test/resources/fixtures/p7-wo-02b/neptune/Work/part-00000.csv`
- `modules/rag/src/test/scala/org/scholarchain/rag/context/SemanticContextV2Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/llm/LanguageModelSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/ClaimVerifierSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/CollaborationWorkflowSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/GraphTemplatesSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/PromptInjectionSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/QueryPlannerSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair01Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair03Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair05Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair07Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair09Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair11Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair13Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair15Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair17Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/ResearcherResolverSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/RuntimeBehaviourSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/RuntimeFakes.scala`
- `prompts/graph-templates/rag-graph-templates-v1.md`
- `prompts/planner/query-plan-v1.md`
- `prompts/schemas/rag-evidence-fact-v1.schema.json`
- `prompts/schemas/rag-evidence-fact-v2.schema.json`
- `prompts/schemas/rag-evidence-fact-v3.schema.json`
- `prompts/schemas/rag-plan-output-v1.schema.json`
- `prompts/schemas/rag-planner-input-v1.schema.json`
- `prompts/schemas/rag-query-audit-v1.schema.json`
- `prompts/schemas/rag-synthesis-input-v1.schema.json`
- `prompts/schemas/rag-synthesis-input-v2.schema.json`
- `prompts/schemas/rag-synthesis-input-v3.schema.json`
- `prompts/schemas/rag-synthesis-output-v1.schema.json`
- `prompts/synthesis/answer-synthesis-v1.md`
- `prompts/synthesis/answer-synthesis-v2.md`
- `prompts/synthesis/answer-synthesis-v3.md`
- `prompts/synthesis/answer-synthesis-v4.md`
- `prompts/synthesis/answer-synthesis-v5.md`
- `prompts/synthesis/answer-synthesis-v6.md`
- `prompts/synthesis/semantic-context-v2.md`
- `tests/adversarial/benchmark/derive_labels_v1.py`
- `tests/adversarial/benchmark/spot-check-list.md`
- `tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v1.jsonl`
- `tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v2.jsonl`
- `tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v3.jsonl`
- `tests/adversarial/src/test/resources/benchmark/benchmark-queries-v1.jsonl`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Bench.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9BenchmarkLabelsSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9BenchmarkRunnerSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateClaimsSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateIdentitySpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateInjectionSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateQuerySafetySpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateRetryBudgetSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateRunScopeSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Oracle.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair02ClaimTextSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair02OracleSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair04RenderSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair06Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair08Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair12Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair14Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair16Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair18Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair20Spec.scala`

FILES MODIFIED:
- `docs/embeddings.md`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContext.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContextBuilder.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala`
- `modules/rag/src/test/resources/fixtures/SOURCE.txt`
- `modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/RetrievalSmokeSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/context/SemanticContextSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8AdversarialInputSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8FetchAdmissionSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8KeyTextModelSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8MetricBoundarySpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8RetrievalThroughLoaderSpec.scala`

COMMANDS RUN: see the agents' own reports (listed at the end).

TEST RESULTS: see the agents' own reports (listed at the end) and `verification/`, and `human-gate.md` for the gate result.

VALIDATION RESULTS: see the agents' own reports (listed at the end) and `verification/`, and `human-gate.md` for the human's decision.

ASSUMPTIONS: see the agents' own reports (listed at the end).

RISKS: see the agents' own reports (listed at the end) and `human-gate.md`.

MANUAL ACTION REQUIRED: none from this index; the phase's human actions and conditions are in `human-gate.md`.

BLOCKED-ON OWNER: none from this index; for blocked work and its routing see the agents' own reports (listed at the end) and `repairs/`.

BLOCKED-ON EVIDENCE: none from this index; see the agents' own reports (listed at the end) and `human-gate.md`.

NEXT GATE: none; the human gate for this phase is closed.

## Agents' own reports and reviews

- [agent-reports/p9-repair-01-rag-engineer-report.md](agent-reports/p9-repair-01-rag-engineer-report.md)
- [agent-reports/p9-repair-02-test-engineer-report.md](agent-reports/p9-repair-02-test-engineer-report.md)
- [agent-reports/p9-repair-03-rag-engineer-report.md](agent-reports/p9-repair-03-rag-engineer-report.md)
- [agent-reports/p9-repair-04-test-engineer-report.md](agent-reports/p9-repair-04-test-engineer-report.md)
- [agent-reports/p9-repair-05-rag-engineer-report.md](agent-reports/p9-repair-05-rag-engineer-report.md)
- [agent-reports/p9-repair-06-test-engineer-report.md](agent-reports/p9-repair-06-test-engineer-report.md)
- [agent-reports/p9-repair-07-rag-engineer-report.md](agent-reports/p9-repair-07-rag-engineer-report.md)
- [agent-reports/p9-repair-08-test-engineer-report.md](agent-reports/p9-repair-08-test-engineer-report.md)
- [agent-reports/p9-repair-09-rag-engineer-report.md](agent-reports/p9-repair-09-rag-engineer-report.md)
- [agent-reports/p9-repair-10-test-engineer-report.md](agent-reports/p9-repair-10-test-engineer-report.md)
- [agent-reports/p9-repair-11-rag-engineer-report.md](agent-reports/p9-repair-11-rag-engineer-report.md)
- [agent-reports/p9-repair-12-test-engineer-report.md](agent-reports/p9-repair-12-test-engineer-report.md)
- [agent-reports/p9-repair-13-rag-engineer-report.md](agent-reports/p9-repair-13-rag-engineer-report.md)
- [agent-reports/p9-repair-14-test-engineer-report.md](agent-reports/p9-repair-14-test-engineer-report.md)
- [agent-reports/p9-repair-15-rag-engineer-report.md](agent-reports/p9-repair-15-rag-engineer-report.md)
- [agent-reports/p9-repair-16-test-engineer-report.md](agent-reports/p9-repair-16-test-engineer-report.md)
- [agent-reports/p9-repair-17-rag-engineer-report.md](agent-reports/p9-repair-17-rag-engineer-report.md)
- [agent-reports/p9-repair-18-test-engineer-report.md](agent-reports/p9-repair-18-test-engineer-report.md)
- [agent-reports/p9-repair-19-rag-engineer-report.md](agent-reports/p9-repair-19-rag-engineer-report.md)
- [agent-reports/p9-repair-20-test-engineer-report.md](agent-reports/p9-repair-20-test-engineer-report.md)
- [agent-reports/p9-wo-01-rag-engineer-report.md](agent-reports/p9-wo-01-rag-engineer-report.md)
- [agent-reports/p9-wo-02-test-engineer-report.md](agent-reports/p9-wo-02-test-engineer-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-draft-report.md](agent-reports/p9-wo-03-documentation-engineer-draft-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-final-report.md](agent-reports/p9-wo-03-documentation-engineer-final-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass3-report.md](agent-reports/p9-wo-03-documentation-engineer-pass3-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass4-report.md](agent-reports/p9-wo-03-documentation-engineer-pass4-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass5-report.md](agent-reports/p9-wo-03-documentation-engineer-pass5-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass6-report.md](agent-reports/p9-wo-03-documentation-engineer-pass6-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass7-report.md](agent-reports/p9-wo-03-documentation-engineer-pass7-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass8-report.md](agent-reports/p9-wo-03-documentation-engineer-pass8-report.md)
- [agent-reports/p9-wo-03-documentation-engineer-pass9-report.md](agent-reports/p9-wo-03-documentation-engineer-pass9-report.md)
- [reviews/round-01-p9-wo-04-code-reviewer.md](reviews/round-01-p9-wo-04-code-reviewer.md)
- [reviews/round-02-p9-wo-04-code-reviewer.md](reviews/round-02-p9-wo-04-code-reviewer.md)
- [reviews/round-03-p9-wo-04-code-reviewer.md](reviews/round-03-p9-wo-04-code-reviewer.md)
- [reviews/round-04-p9-wo-04-code-reviewer.md](reviews/round-04-p9-wo-04-code-reviewer.md)
- [reviews/round-05-p9-wo-04-code-reviewer.md](reviews/round-05-p9-wo-04-code-reviewer.md)
- [reviews/round-06-p9-wo-04-code-reviewer.md](reviews/round-06-p9-wo-04-code-reviewer.md)
