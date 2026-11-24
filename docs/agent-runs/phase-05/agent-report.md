# Phase 05 final agent report (assembled after the phase closed)

Assembled by the orchestrator on 2026-11-24, after the phase closed, so that the phase has one top-level report. It is an index, not a record made at the time, and it adds no claim about what an agent ran or found: the agents' own reports (listed at the end) and `human-gate.md` are the record. The file lists come from git, not from the agents: every file changed by the phase's commits (`37bf476`, `30da482`: the commits whose subject starts with this phase's label, plus those named in `commit.txt`), excluding `docs/agent-runs/`.

STATUS: COMPLETE (human gate decision: ACCEPT WITH CONDITIONS; accepted commit `37bf476` in `commit.txt`)
OWNER: build-engineer, domain-engineer, hadoop-engineer, entity-resolution-engineer, test-engineer, code-reviewer, documentation-engineer
- The agents with a report, work order or review file in this phase's folder. `code-reviewer` reviewed only.
WORK ORDER: `docs/agent-runs/phase-05/prompt.md` (a copy of `work-orders/prompt.md`)

FILES CREATED:
- `datasets/samples/expansion/crossref-works-expansion.jsonl`
- `datasets/samples/expansion/crossref-works-expansion.provenance.json`
- `datasets/scripts/expansion_ledger.py`
- `datasets/scripts/fetch_crossref_author_retry.py`
- `datasets/scripts/fetch_expansion_sample.py`
- `datasets/scripts/openalex_retry_attempt.py`
- `datasets/scripts/test_expansion_commit.py`
- `docs/entity-resolution.md`
- `modules/core/src/main/scala/org/scholarchain/core/ExactIdentifiers.scala`
- `modules/core/src/main/scala/org/scholarchain/core/ResolutionModel.scala`
- `modules/core/src/test/scala/org/scholarchain/core/EvidenceLimitSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/ResolutionContractsSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/EvidenceLimitConfigSpec.scala`
- `modules/entity-resolution/README.md`
- `modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl`
- `modules/entity-resolution/review-queue-expanded-v1/labels-template.csv`
- `modules/entity-resolution/review-queue-expanded-v1/review-queue-manifest.json`
- `modules/entity-resolution/review-queue-expanded-v1/review-queue-synthetic-excluded.jsonl`
- `modules/entity-resolution/review-queue-expanded-v1/review-queue.jsonl`
- `modules/entity-resolution/review-queue-expanded-v1/review-sheet.csv`
- `modules/entity-resolution/review-queue-rule1/labels-template.csv`
- `modules/entity-resolution/review-queue-rule1/review-queue-manifest.json`
- `modules/entity-resolution/review-queue-rule1/review-queue-synthetic-excluded.jsonl`
- `modules/entity-resolution/review-queue-rule1/review-queue.jsonl`
- `modules/entity-resolution/review-queue-rule1/review-sheet.csv`
- `modules/entity-resolution/review-queue/batch-labeling-sheet.csv`
- `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`
- `modules/entity-resolution/review-queue/batch-labels-template.csv`
- `modules/entity-resolution/review-queue/batch-manifest.json`
- `modules/entity-resolution/review-queue/labels-template.csv`
- `modules/entity-resolution/review-queue/regeneration-log.jsonl`
- `modules/entity-resolution/review-queue/review-queue-manifest.json`
- `modules/entity-resolution/review-queue/review-queue-synthetic-excluded.jsonl`
- `modules/entity-resolution/review-queue/review-queue.jsonl`
- `modules/entity-resolution/review-queue/review-sheet.csv`
- `modules/entity-resolution/src/main/resources/policy/researcher-identity-policy-2.json`
- `modules/entity-resolution/src/main/resources/policy/work-policy-2.json`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudicate/Adjudication.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/blocking/CjkNameKeys.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/cluster/Clusterer.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/eval/Eval.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/features/FeatureDefs.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/features/Features.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/features/Similarity.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/ids/IdRules.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/model/SafeJson.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/model/Views.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/norm/NameParser.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/norm/Normalizer.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/policy/Policy.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/resolve/Pipelines.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Batch.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Bindings.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/CandidateRecallTool.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/CliArgs.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Csv.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/EvaluateCli.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Evaluation.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Labels.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/QueueIO.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/QueueSplit.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/ReviewCli.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/ReviewPairs.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/SourceRecords.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Split.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/TextNorm.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Intake.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Outputs.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Phase4Intake.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/ResolveCli.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Resolver.scala`
- `modules/entity-resolution/src/test/resources/phase4-sample/SOURCE.txt`
- `modules/entity-resolution/src/test/resources/phase4-sample/export-manifest.json`
- `modules/entity-resolution/src/test/resources/phase4-sample/match-candidates.jsonl`
- `modules/entity-resolution/src/test/resources/phase4-sample/pair-candidates.jsonl`
- `modules/entity-resolution/src/test/resources/phase4-sample/selected-works.jsonl`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/AdjudicationSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/CjkNameKeysSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ClustererSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/EndToEndSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/FeaturesSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Fixtures.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/GoldenVectors.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/GuardOptionBSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/HumanDecisionsRound15Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/IdRulesSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/IndependenceSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/IntakeDedupeSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/IntakeSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/MetricsSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/NormalizationSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Phase4IntakeSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/PipelineSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/PolicySpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/RepairRound1Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/RepairRound2Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ResolverRepairSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Round10Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Round11Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Round12ResolveSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Round7Spec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Round9ScriptSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ScaleBoundsSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/Wo17ResolverSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/BatchSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/CandidateRecallToolSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/EvaluationSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ExpansionQueueSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/HeldOutRefusalSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/HistoricalFixturesSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/KernelBudgetSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/LabelsAndSplitSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/QueueSplitSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/RepairRound2ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ReviewPairsNegativesSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ReviewQueueSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round11ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round12FilesSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round12ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round15ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round7ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round8ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Round9ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/SplitBridgeSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/TestSupport.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ValidatorVersionSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo14ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo17ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo22ReviewSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo29ReviewSpec.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/CjkNameKeys.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/CjkBlockingSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/CjkGoldenParitySpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/PipelineDriverArgsSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/SecureXmlHostileSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/er/ErDecisionAdversarialSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/er/ErIdentifierAdversarialSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/er/ErKit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/er/ErPositionAndIdAdversarialSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/Erp15Kit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpCrossScriptGuardSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpKit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpLlmBoundarySpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpPolicyAndIntakeSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpResolvePipelineSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpReviewToolsSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11CrossScriptBandSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15EvaluationSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15GuardIdentifiersSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15GuardLlmSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15GuardPathsSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15GuardScriptsSpec.scala`

FILES MODIFIED:
- `README.md`
- `build.sbt`
- `datasets/dataset-manifest.yaml`
- `datasets/schemas/personal-data.md`
- `datasets/scripts/lib/sc_common.py`
- `modules/core/src/main/scala/org/scholarchain/core/IdFormat.scala`
- `modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala`
- `modules/core/src/main/scala/org/scholarchain/core/StableIds.scala`
- `modules/core/src/main/scala/org/scholarchain/core/Validator.scala`
- `modules/core/src/main/scala/org/scholarchain/core/Violation.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidator.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigFixtures.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/HoconDocumentParserSpec.scala`
- `modules/hadoop/README.md`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingLogic.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Counters.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/PipelineDriver.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/SecureXml.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockingLogicSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/PipelineSpec.scala`
- `project/src/test/scala/VersionLedgerSpec.scala`
- `tests/adversarial/run-adversarial.sh`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/CommonNameSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/CrossModuleSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/DefectsSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/DuplicateIdSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/Kit.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/MissingFieldSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/UnicodeAdversarialSpec.scala`
- `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/XmlAdversarialSpec.scala`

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

- [agent-reports/build-engineer-adversarial-edge-report.md](agent-reports/build-engineer-adversarial-edge-report.md)
- [agent-reports/domain-engineer-d1-repair-report.md](agent-reports/domain-engineer-d1-repair-report.md)
- [agent-reports/domain-engineer-wo01-report.md](agent-reports/domain-engineer-wo01-report.md)
- [agent-reports/entity-resolution-engineer-wo02-report.md](agent-reports/entity-resolution-engineer-wo02-report.md)
- [agent-reports/entity-resolution-engineer-wo03-pass1-report.md](agent-reports/entity-resolution-engineer-wo03-pass1-report.md)
- [agent-reports/entity-resolution-engineer-wo03-report.md](agent-reports/entity-resolution-engineer-wo03-report.md)
- [agent-reports/entity-resolution-engineer-wo28-labeling-restore-report.md](agent-reports/entity-resolution-engineer-wo28-labeling-restore-report.md)
- [agent-reports/hadoop-engineer-rule-bump-and-export-report.md](agent-reports/hadoop-engineer-rule-bump-and-export-report.md)
- [agent-reports/hadoop-engineer-wo04-report.md](agent-reports/hadoop-engineer-wo04-report.md)
- [agent-reports/report-2026-11-10-documentation-engineer-POST-ACCEPT-M2.md](agent-reports/report-2026-11-10-documentation-engineer-POST-ACCEPT-M2.md)
- [agent-reports/report-2026-11-10-entity-resolution-engineer-ADOPT-RULE2.md](agent-reports/report-2026-11-10-entity-resolution-engineer-ADOPT-RULE2.md)
- [agent-reports/report-2026-11-10-entity-resolution-engineer-B1-NEGATIVES.md](agent-reports/report-2026-11-10-entity-resolution-engineer-B1-NEGATIVES.md)
- [agent-reports/report-2026-11-10-entity-resolution-engineer-POST-ACCEPT-B.md](agent-reports/report-2026-11-10-entity-resolution-engineer-POST-ACCEPT-B.md)
- [agent-reports/report-2026-11-10-entity-resolution-engineer-R17-FIX.md](agent-reports/report-2026-11-10-entity-resolution-engineer-R17-FIX.md)
- [agent-reports/report-2026-11-10-hadoop-engineer-P3-EXPORT.md](agent-reports/report-2026-11-10-hadoop-engineer-P3-EXPORT.md)
- [agent-reports/report-2026-11-10-hadoop-engineer-POST-ACCEPT-M1.md](agent-reports/report-2026-11-10-hadoop-engineer-POST-ACCEPT-M1.md)
- [agent-reports/report-2026-11-10-test-engineer-R17-N4.md](agent-reports/report-2026-11-10-test-engineer-R17-N4.md)
- [agent-reports/report-2026-11-10-test-engineer-R17-N4b.md](agent-reports/report-2026-11-10-test-engineer-R17-N4b.md)
- [agent-reports/test-engineer-wo06-pass1-report.md](agent-reports/test-engineer-wo06-pass1-report.md)
- [reviews/review-final-2026-11-10-code-reviewer.md](reviews/review-final-2026-11-10-code-reviewer.md)
- [reviews/review-post-accept-A-2026-11-10-code-reviewer.md](reviews/review-post-accept-A-2026-11-10-code-reviewer.md)
- [reviews/review-post-accept-C-2026-11-10-code-reviewer.md](reviews/review-post-accept-C-2026-11-10-code-reviewer.md)
- [reviews/review-recheck-2026-11-10-code-reviewer.md](reviews/review-recheck-2026-11-10-code-reviewer.md)
- [reviews/review-round-1.md](reviews/review-round-1.md)
- [reviews/review-round-11-fresh-code-reviewer.md](reviews/review-round-11-fresh-code-reviewer.md)
- [reviews/review-round-12-code-reviewer.md](reviews/review-round-12-code-reviewer.md)
- [reviews/review-round-14-code-reviewer.md](reviews/review-round-14-code-reviewer.md)
- [reviews/review-round-15-code-reviewer.md](reviews/review-round-15-code-reviewer.md)
- [reviews/review-round-16-code-reviewer.md](reviews/review-round-16-code-reviewer.md)
- [reviews/review-round-17-code-reviewer.md](reviews/review-round-17-code-reviewer.md)
- [reviews/review-round-2.md](reviews/review-round-2.md)
- [reviews/review-round-3.md](reviews/review-round-3.md)
- [reviews/review-round-4.md](reviews/review-round-4.md)
- [reviews/review-round-5.md](reviews/review-round-5.md)
- [reviews/review-round-6.md](reviews/review-round-6.md)
- [reviews/review-round-7.md](reviews/review-round-7.md)
- [reviews/review-round-8.md](reviews/review-round-8.md)
- [reviews/review-round-9-and-10.md](reviews/review-round-9-and-10.md)
