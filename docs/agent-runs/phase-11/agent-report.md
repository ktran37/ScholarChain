# Phase 11 final agent report (assembled after the phase closed)

Assembled by the orchestrator on 2026-11-24, after the phase closed, so that the phase has one top-level report. It is an index, not a record made at the time, and it adds no claim about what an agent ran or found: the agents' own reports (listed at the end) and `human-gate.md` are the record. The file lists come from git, not from the agents: every file changed by the phase's commits (`46955da`, `4abe3a4`: the commits whose subject starts with this phase's label, plus those named in `commit.txt`), excluding `docs/agent-runs/`.

STATUS: COMPLETE (human gate decision: ACCEPT WITH CONDITIONS; accepted commit `46955da` in `commit.txt`)
OWNER: build-engineer, domain-engineer, hadoop-engineer, entity-resolution-engineer, spark-engineer, storage-engineer, rag-engineer, service-engineer, test-engineer, code-reviewer, infra-engineer, documentation-engineer
- The agents with a report, work order or review file in this phase's folder. `code-reviewer` reviewed only.
WORK ORDER: `docs/agent-runs/phase-11/prompt.md` (a copy of `work-orders/prompt.md`)

FILES CREATED:
- `modules/core/src/test/scala/org/scholarchain/core/CanonicalLinkUncertaintySpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/FlaggedMergeContractSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/LongBoundSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ClusterRejectedPairFlagSpec.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticFailure.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/safety/PortFaults.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair01Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair01TypedSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair13Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair13TypedSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair15Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair16Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair16TypedSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair18Spec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/P11Repair03Spec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/P11Repair14Spec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/P11Repair21Spec.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/RepairP11R09Spec.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/RepairP11R12Spec.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/LoaderVersionsSpec.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/LateKnownLoadSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/LateScanSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateAcceptanceSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateSweepSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneSubmitOutcomeSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/RecordVersionSpec.scala`
- `prompts/schemas/rag-evidence-fact-v4.schema.json`
- `prompts/schemas/rag-synthesis-input-v4.schema.json`
- `prompts/synthesis/answer-synthesis-v7.md`
- `scripts/emr/test-run-bounded-pipeline.sh`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11ApiSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11ConfigSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11FaultSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11FlaggedMergeSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11GraphRunnerSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11GraphSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11Http.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11IngestSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11LateAcceptanceSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11ModelHttpSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11PortTextHttpSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11RagSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11RedactionSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11SemanticDetailSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11StorageVersionSpec.scala`

FILES MODIFIED:
- `build.sbt`
- `docs/embeddings.md`
- `docs/entity-resolution.md`
- `docs/graph-analytics.md`
- `docs/rest-api.md`
- `docs/runtime-agents.md`
- `docs/storage.md`
- `modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/AnalyticsTablesModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/CollaborationModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/ResolutionModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala`
- `modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigResolver.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/HoconDocumentParser.scala`
- `modules/core/src/test/scala/org/scholarchain/core/ResolutionContractsSpec.scala`
- `modules/entity-resolution/README.md`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Resolver.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/GuardOptionBSpec.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/RunConfig.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/RunConfigSpec.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContextBuilder.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/embedding/Chunking.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/AnswerSynthesis.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceBuilder.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceFacts.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GapNotes.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphStages.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryAudit.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryPlanner.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ResearcherResolver.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RunScopedStore.scala`
- `modules/rag/src/main/scala/org/scholarchain/rag/safety/SafeText.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/embedding/ChunkingSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/llm/LanguageModelSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/CollaborationWorkflowSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair09Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair11Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair13Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair15Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair17Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/RuntimeFakes.scala`
- `modules/services/src/main/resources/fixtures/SOURCE.txt`
- `modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala`
- `modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/Operations.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/WorkflowRunner.scala`
- `modules/services/src/main/scala/org/scholarchain/services/http/HttpTypes.scala`
- `modules/services/src/main/scala/org/scholarchain/services/ports/FixtureLoader.scala`
- `modules/services/src/main/scala/org/scholarchain/services/resilience/Resilience.scala`
- `modules/services/src/test/resources/contract/evidence-response.json`
- `modules/services/src/test/resources/contract/explain-response.json`
- `modules/services/src/test/resources/contract/query-response-sync.json`
- `modules/services/src/test/resources/contract/readiness-response.json`
- `modules/services/src/test/scala/org/scholarchain/services/OperationsSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/ReviewRound3Spec.scala`
- `modules/spark/README.md`
- `modules/spark/src/main/scala/org/scholarchain/spark/Export.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/LocalRun.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/jobs/CollaborationStatsJob.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/jobs/SemanticSummariesJob.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/ExportSpec.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/StorageApiSpec.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/LoaderItems.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/fake/InMemoryVectorIndex.scala`
- `project/src/test/scala/VersionLedgerSpec.scala`
- `scripts/emr/README.md`
- `scripts/run-bounded-pipeline.sh`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair06Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair08Spec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair20Spec.scala`

COMMANDS RUN: see the agents' own reports (listed at the end).

TEST RESULTS: see the agents' own reports (listed at the end) and `verification/`, and `human-gate.md` for the gate result.

VALIDATION RESULTS: see the agents' own reports (listed at the end) and `verification/`, and `human-gate.md` for the human's decision.

ASSUMPTIONS: see the agents' own reports (listed at the end).

RISKS: see the agents' own reports (listed at the end) and `human-gate.md`.

MANUAL ACTION REQUIRED: none from this index; the phase's human actions and conditions are in `human-gate.md`.

BLOCKED-ON OWNER: none from this index; for blocked work and its routing see the agents' own reports (listed at the end).

BLOCKED-ON EVIDENCE: none from this index; see the agents' own reports (listed at the end) and `human-gate.md`.

NEXT GATE: none; the human gate for this phase is closed.

## Agents' own reports and reviews

- [agent-reports/p11-repair-01-doc-documentation-engineer-report.md](agent-reports/p11-repair-01-doc-documentation-engineer-report.md)
- [agent-reports/p11-repair-01-rag-engineer-report.md](agent-reports/p11-repair-01-rag-engineer-report.md)
- [agent-reports/p11-repair-02-infra-engineer-report.md](agent-reports/p11-repair-02-infra-engineer-report.md)
- [agent-reports/p11-repair-03-doc-documentation-engineer-report.md](agent-reports/p11-repair-03-doc-documentation-engineer-report.md)
- [agent-reports/p11-repair-03-service-engineer-report.md](agent-reports/p11-repair-03-service-engineer-report.md)
- [agent-reports/p11-repair-04-domain-engineer-report.md](agent-reports/p11-repair-04-domain-engineer-report.md)
- [agent-reports/p11-repair-05-hadoop-engineer-report.md](agent-reports/p11-repair-05-hadoop-engineer-report.md)
- [agent-reports/p11-repair-06-storage-engineer-report.md](agent-reports/p11-repair-06-storage-engineer-report.md)
- [agent-reports/p11-repair-07-entity-resolution-engineer-report.md](agent-reports/p11-repair-07-entity-resolution-engineer-report.md)
- [agent-reports/p11-repair-08-test-engineer-report.md](agent-reports/p11-repair-08-test-engineer-report.md)
- [agent-reports/p11-repair-09-spark-engineer-report.md](agent-reports/p11-repair-09-spark-engineer-report.md)
- [agent-reports/p11-repair-10-domain-engineer-report.md](agent-reports/p11-repair-10-domain-engineer-report.md)
- [agent-reports/p11-repair-11-storage-engineer-report.md](agent-reports/p11-repair-11-storage-engineer-report.md)
- [agent-reports/p11-repair-12-spark-engineer-report.md](agent-reports/p11-repair-12-spark-engineer-report.md)
- [agent-reports/p11-repair-13-rag-engineer-report.md](agent-reports/p11-repair-13-rag-engineer-report.md)
- [agent-reports/p11-repair-14-service-engineer-report-correction-D1-10.md](agent-reports/p11-repair-14-service-engineer-report-correction-D1-10.md)
- [agent-reports/p11-repair-14-service-engineer-report.md](agent-reports/p11-repair-14-service-engineer-report.md)
- [agent-reports/p11-repair-15-rag-engineer-report.md](agent-reports/p11-repair-15-rag-engineer-report.md)
- [agent-reports/p11-repair-16-rag-engineer-report.md](agent-reports/p11-repair-16-rag-engineer-report.md)
- [agent-reports/p11-repair-17-storage-engineer-report.md](agent-reports/p11-repair-17-storage-engineer-report.md)
- [agent-reports/p11-repair-18-rag-engineer-report.md](agent-reports/p11-repair-18-rag-engineer-report.md)
- [agent-reports/p11-repair-19-test-engineer-report.md](agent-reports/p11-repair-19-test-engineer-report.md)
- [agent-reports/p11-repair-20-storage-engineer-report.md](agent-reports/p11-repair-20-storage-engineer-report.md)
- [agent-reports/p11-repair-21-service-engineer-report.md](agent-reports/p11-repair-21-service-engineer-report.md)
- [agent-reports/p11-repair-22-storage-engineer-report.md](agent-reports/p11-repair-22-storage-engineer-report.md)
- [agent-reports/p11-repair-23-service-engineer-report.md](agent-reports/p11-repair-23-service-engineer-report.md)
- [agent-reports/p11-repair-24-test-engineer-report.md](agent-reports/p11-repair-24-test-engineer-report.md)
- [agent-reports/p11-repair-25-service-engineer-report.md](agent-reports/p11-repair-25-service-engineer-report.md)
- [agent-reports/p11-repair-docs-2-documentation-engineer-report.md](agent-reports/p11-repair-docs-2-documentation-engineer-report.md)
- [agent-reports/p11-repair-docs-3-documentation-engineer-report.md](agent-reports/p11-repair-docs-3-documentation-engineer-report.md)
- [agent-reports/p11-repair-docs-5-documentation-engineer-report.md](agent-reports/p11-repair-docs-5-documentation-engineer-report.md)
- [agent-reports/p11-repair-docs-6-documentation-engineer-report.md](agent-reports/p11-repair-docs-6-documentation-engineer-report.md)
- [agent-reports/p11-repair-docs-7-documentation-engineer-report.md](agent-reports/p11-repair-docs-7-documentation-engineer-report.md)
- [agent-reports/p11-repair-docs-8-documentation-engineer-report.md](agent-reports/p11-repair-docs-8-documentation-engineer-report.md)
- [agent-reports/p11-wo-01-build-engineer-report.md](agent-reports/p11-wo-01-build-engineer-report.md)
- [agent-reports/p11-wo-02-test-engineer-report.md](agent-reports/p11-wo-02-test-engineer-report.md)
- [reviews/docs-round-01-p11-wo-03-code-reviewer.md](reviews/docs-round-01-p11-wo-03-code-reviewer.md)
- [reviews/round-01-p11-wo-03-code-reviewer.md](reviews/round-01-p11-wo-03-code-reviewer.md)
- [reviews/round-02-p11-wo-03-code-reviewer.md](reviews/round-02-p11-wo-03-code-reviewer.md)
- [reviews/round-03-p11-wo-03-code-reviewer.md](reviews/round-03-p11-wo-03-code-reviewer.md)
- [reviews/round-04-p11-wo-03-code-reviewer.md](reviews/round-04-p11-wo-03-code-reviewer.md)
