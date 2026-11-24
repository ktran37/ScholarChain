# Phase 15 agent report (assembled by the orchestrator from the agents' final reports)

This is the combined Phase 15 report, in the report contract.
- Each work order's own final report is under `agent-reports/`, as condensed excerpts. The full texts are in the session transcripts.
- The results, costs, failures and limitations are in [`docs/experiments.md`](../../experiments.md).
- The step-by-step log of every run and decision is in [`run-status.md`](run-status.md).

STATUS: COMPLETE.
- Experiments A to F ran.
- Experiment B (attempt 8) FAILED at its loader stage B4: Neptune ran out of memory on `db.t4g.medium`. That is B's result as designed.
- The B4 fix was a separate follow-up run, and it COMPLETED.
- Teardown is complete.
- Billed cost read by the human: $4.41.

OWNER: hadoop-engineer, dataset-engineer, infra-engineer, build-engineer, domain-engineer, storage-engineer, service-engineer, rag-engineer, spark-engineer, test-engineer, experiment-engineer, documentation-engineer, code-reviewer
- `code-reviewer` reviewed only. Every live AWS action was run by the human under a signed approval record.

WORK ORDER: README "Phase 15: run the data pipeline and elasticity experiments" (`prompt.md`; README.md:2048-2120), with these work orders under `work-orders/`:
- **Offline preparation:** P15-WO-01 to P15-WO-18 and the shared evidence-lookup design P15-WO-EV. This covered:
  - the Hadoop export;
  - the infrastructure prerequisites;
  - the dataset prefixes;
  - the loader lease and the Voyage batching;
  - the shared evidence lookup;
  - the experiment manifests and collectors;
  - the capped vector load;
  - the run-day inputs;
  - the Spark cloud configuration;
  - the vector-cap wiring.
- **Live-day repairs and retries:** P15-WO-19 to P15-WO-47 (see `repair-01.md` to `repair-03.md`).
- **The B4 diagnosis and fix:** P15-WO-48 to P15-WO-52.
- **Follow-ups and evidence:** P15-WO-53 to P15-WO-55.
- **The write-up:** P15-WO-56.
- **EMR pending work, after the write-up:** P15-WO-57 (experiment-engineer: `emr-metrics.csv` and `.svg`, experiment-derive/3) and P15-WO-58 (documentation-engineer: `docs/experiments.md`). Both were uncommitted when this report was first written; they were committed later in `294d968`. Their two new files, `experiments/tests/test_wo57.py` and `experiments/tests/wo57_logs.sh`, were added to FILES CREATED on 2026-11-23. Every other file that `294d968` changed outside `docs/agent-runs/` is already listed below.

The file lists below are derived from git: every file changed by a commit whose subject starts with `phase-15` (108 commits, `5f9c399` to `4e3e902`), excluding the evidence under `docs/agent-runs/phase-15/`, which is described in "Main areas changed" at the end. Each work order's report lists its own files with sha256.

FILES CREATED:
- `datasets/scripts/test_fetch_dblp_range.py`
- `docs/experiments.md`
- `experiments/README.md`
- `experiments/derive/derive_all.py`
- `experiments/derive/derive_tables.py`
- `experiments/derive/derived_output.py`
- `experiments/derive/final-runs.json`
- `experiments/derive/redact_raw.py`
- `experiments/embedding/backlog.py`
- `experiments/embedding/common.py`
- `experiments/embedding/failure.py`
- `experiments/embedding/jobs.py`
- `experiments/embedding/make_chunks.py`
- `experiments/lib/sc_experiment.py`
- `experiments/lib/sc_query.py`
- `experiments/lib/sc_summarize.py`
- `experiments/lib/sc_tools.py`
- `experiments/lib/sc_vectors.py`
- `experiments/p15-a1-hadoop-10k-r2/manifest.json`
- `experiments/p15-a1-hadoop-10k-r3/manifest.json`
- `experiments/p15-a1-hadoop-10k-r4/manifest.json`
- `experiments/p15-a1-hadoop-10k-r5/manifest.json`
- `experiments/p15-a1-hadoop-10k/manifest.json`
- `experiments/p15-a2-er-10k-r2/manifest.json`
- `experiments/p15-a2-er-10k-r3/manifest.json`
- `experiments/p15-a2-er-10k-r4/manifest.json`
- `experiments/p15-a2-er-10k-r5/manifest.json`
- `experiments/p15-a2-er-10k/manifest.json`
- `experiments/p15-a3-spark-10k-r2/manifest.json`
- `experiments/p15-a3-spark-10k-r3/manifest.json`
- `experiments/p15-a3-spark-10k-r4/manifest.json`
- `experiments/p15-a3-spark-10k-r5/manifest.json`
- `experiments/p15-a3-spark-10k/manifest.json`
- `experiments/p15-a4-loader-10k-r2/manifest.json`
- `experiments/p15-a4-loader-10k-r3/manifest.json`
- `experiments/p15-a4-loader-10k-r4/manifest.json`
- `experiments/p15-a4-loader-10k-r5-r1/manifest.json`
- `experiments/p15-a4-loader-10k-r5-r2/manifest.json`
- `experiments/p15-a4-loader-10k-r5/manifest.json`
- `experiments/p15-a4-loader-10k/manifest.json`
- `experiments/p15-b1-hadoop-50k/manifest.json`
- `experiments/p15-b2-er-50k/manifest.json`
- `experiments/p15-b3-spark-50k/manifest.json`
- `experiments/p15-b4-loader-50k-r1/manifest.json`
- `experiments/p15-b4-loader-50k-r2/manifest.json`
- `experiments/p15-b4-loader-50k-r3/manifest.json`
- `experiments/p15-b4-loader-50k/manifest.json`
- `experiments/p15-c-embedding-backlog-r2/manifest.json`
- `experiments/p15-c-embedding-backlog-r3/manifest.json`
- `experiments/p15-c-embedding-backlog/chunks.jsonl`
- `experiments/p15-c-embedding-backlog/manifest.json`
- `experiments/p15-d-query-load-r1/manifest.json`
- `experiments/p15-d-query-load/manifest.json`
- `experiments/p15-e-retrieval-modes-r1/manifest.json`
- `experiments/p15-e-retrieval-modes-r1/queryset.json`
- `experiments/p15-e-retrieval-modes-r2/loaded-work-ids.json`
- `experiments/p15-e-retrieval-modes-r2/manifest.json`
- `experiments/p15-e-retrieval-modes-r2/queryset.json`
- `experiments/p15-e-retrieval-modes/manifest.json`
- `experiments/p15-e-retrieval-modes/queryset.json`
- `experiments/p15-f-failure-recovery/chunks.jsonl`
- `experiments/p15-f-failure-recovery/manifest.json`
- `experiments/pipeline/collect_pipeline.py`
- `experiments/pipeline/combine_stages.py`
- `experiments/pipeline/next_record.py`
- `experiments/pipeline/stage_run.py`
- `experiments/retrieval/build_queryset.py`
- `experiments/retrieval/modes.py`
- `experiments/tests/fakes/aws`
- `experiments/tests/fakes/curl`
- `experiments/tests/fakes/git`
- `experiments/tests/fakes/scripts/scripts/run-batch-task.sh`
- `experiments/tests/fakes/scripts/scripts/run-bounded-pipeline.sh`
- `experiments/tests/fixtures/c-r2-scaling-activities.json`
- `experiments/tests/fixtures/c-r2-worker-model-call-events.json`
- `experiments/tests/fixtures/embedding-batch-run-events.json`
- `experiments/tests/fixtures/run-manifest-local-20261120.json`
- `experiments/tests/helpers.py`
- `experiments/tests/mutants.py`
- `experiments/tests/run_tests.sh`
- `experiments/tests/test_derive.py`
- `experiments/tests/test_e2e.py`
- `experiments/tests/test_jobs.py`
- `experiments/tests/test_lib.py`
- `experiments/tests/test_manifests.py`
- `experiments/tests/test_redact.py`
- `experiments/tests/test_retrieval.py`
- `experiments/tests/test_retry.py`
- `experiments/tests/test_retry_a_r2.py`
- `experiments/tests/test_retry_a_r3.py`
- `experiments/tests/test_retry_a_r4.py`
- `experiments/tests/test_retry_a_r5.py`
- `experiments/tests/test_retry_b4_r1.py`
- `experiments/tests/test_retry_b4_r2.py`
- `experiments/tests/test_retry_b4_r3.py`
- `experiments/tests/test_retry_c_r2.py`
- `experiments/tests/test_retry_c_r3.py`
- `experiments/tests/test_stages.py`
- `experiments/tests/test_summarize.py`
- `experiments/tests/test_wo33_fixes.py`
- `experiments/tests/test_wo37_d_e_on_a.py`
- `experiments/tests/test_wo37c_e_r2.py`
- `experiments/tests/test_wo40_b_cap.py`
- `experiments/tests/test_wo40b_attempt.py`
- `experiments/tests/test_wo57.py` (P15-WO-57, committed in `294d968`)
- `experiments/tests/wo57_logs.sh` (P15-WO-57, committed in `294d968`)
- `experiments/tests/test_wo59.py` (P15-WO-59, committed after the gate in `38e4e22`; listed here on 2026-11-24)
- `experiments/tests/wo59_logs.sh` (P15-WO-59, committed after the gate in `38e4e22`; listed here on 2026-11-24)
- `experiments/tests/test_wo40c_attempt7.py`
- `experiments/tests/test_wo44_attempt8.py`
- `experiments/tests/test_wo53.py`
- `experiments/tests/test_wo55.py`
- `experiments/tests/wo53_logs.sh`
- `experiments/tests/wo55_logs.sh`
- `infra/terraform/modules/dynamodb/tests/offline.tftest.hcl`
- `infra/terraform/modules/workflow/tests/offline.tftest.hcl`
- `load-tests/query_load.py`
- `modules/core/src/test/scala/org/scholarchain/core/EvidenceLookupKeySpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/EvidenceLookupConfigSpec.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/LargeText.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/LargeInputOverflowSpec.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/LargeTextSpec.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/ExternalRowSort.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/CandidateCapSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/ExportHeapProbe.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/ExternalRowSortSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/FakeObjectStoreFs.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/PipelineDriverExportSpec.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/EvidenceLookups.scala`
- `modules/services/src/test/scala/org/scholarchain/services/EntityResolutionHeapSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/ErHeapProbe.scala`
- `modules/services/src/test/scala/org/scholarchain/services/EvidenceAcrossTasksSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/EvidenceLookupsSpec.scala`
- `modules/spark/conf/course/application.conf`
- `modules/spark/conf/course/spark-analytics.conf`
- `modules/spark/src/test/scala/org/scholarchain/spark/CloudConfigInputTool.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/CourseCloudConfigSpec.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/RepairP15WrongFsSpec.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/EvidenceLookups.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/EmbedAllSpec.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/EvidenceLookupTableSpec.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneFailure.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/VectorCap.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/EmbedBatchSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/FileSizeLimitSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/LeaseReleaseSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneFailureEdgeSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneFailureSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneParallelismSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/RunLedgerCreateSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/VectorCapLoadSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/VectorCapSpec.scala`
- `scripts/render-spark-config.sh`
- `scripts/stage-dblp-prefix.sh`
- `scripts/test/test-render-spark-config.sh`
- `scripts/test/test-stage-dblp-prefix.sh`
- `scripts/test/test-write-api-auth-header.sh`
- `scripts/write-api-auth-header.sh`

FILES MODIFIED:
- `.gitignore`
- `README.md`
- `datasets/dataset-manifest.yaml`
- `datasets/scripts/fetch_dblp_sample.py`
- `datasets/scripts/validate_manifest.py`
- `docs/storage.md`
- `infra/terraform/README.md`
- `infra/terraform/envs/course/course.tfvars`
- `infra/terraform/envs/course/main.tf`
- `infra/terraform/envs/course/tests/deployment_env.tftest.hcl`
- `infra/terraform/envs/course/tests/image_tag_change.tftest.hcl`
- `infra/terraform/envs/course/tests/offline.tftest.hcl`
- `infra/terraform/envs/course/variables.tf`
- `infra/terraform/modules/dynamodb/main.tf`
- `infra/terraform/modules/embedding-worker/main.tf`
- `infra/terraform/modules/embedding-worker/tests/offline.tftest.hcl`
- `infra/terraform/modules/foundation/main.tf`
- `infra/terraform/modules/neptune/main.tf`
- `infra/terraform/modules/runtime/main.tf`
- `infra/terraform/modules/runtime/tests/offline.tftest.hcl`
- `infra/terraform/modules/workflow/main.tf`
- `modules/core/src/main/scala/org/scholarchain/core/IdFormat.scala`
- `modules/core/src/main/scala/org/scholarchain/core/StableIds.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala`
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidator.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigFixtures.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigSchemaSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/LiveClientConfigSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala`
- `modules/entity-resolution/README.md`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Outputs.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/ResolveEntry.scala`
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Resolver.scala`
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/IndependenceSpec.scala`
- `modules/hadoop/README.md`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJob.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingLogic.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Counters.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/JobSupport.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/PipelineDriver.scala`
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/RunConfig.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala`
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P13BRepair02DescriptorFallbackSpec.scala`
- `modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala`
- `modules/services/src/main/scala/org/scholarchain/services/app/ReadServices.scala`
- `modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala`
- `modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala`
- `modules/services/src/main/scala/org/scholarchain/services/deployed/DeployedComposition.scala`
- `modules/services/src/main/scala/org/scholarchain/services/ports/MemoryKeyValueStore.scala`
- `modules/services/src/test/resources/contract/explain-response.json`
- `modules/services/src/test/resources/contract/query-response-sync.json`
- `modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/DeployedCompositionSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/DeployedStubs.scala`
- `modules/services/src/test/scala/org/scholarchain/services/ErBatchJobSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/HardeningSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/PortsSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/TestKit.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/Export.scala`
- `modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/InputFixture.scala`
- `modules/spark/src/test/scala/org/scholarchain/spark/RepairR8Spec.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/KeyValueStore.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/LoaderVersionsSpec.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/QueryRuntimeTablesSpec.scala`
- `modules/storage-api/src/test/scala/org/scholarchain/storage/api/StorageApiSpec.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoKeyValueStore.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/aws/LiveClients.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneGraph.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneLoad.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala`
- `modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/DynamoKeyValueStoreSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/KeyValueStoreContractSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/LiveClientsFactorySpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/NeptuneGraphSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/aws/StubKit.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/fake/InMemoryKeyValueStore.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/fake/InMemoryVectorIndex.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/DirectAcceptKnownSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/LateKnownLoadSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/LateScanSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateAcceptanceSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateSweepSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneSubmitOutcomeSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/RealSampleSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/SerializationSpec.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/TestKit.scala`
- `modules/storage/src/test/scala/org/scholarchain/storage/load/VectorBatchSpec.scala`
- `scripts/README.md`
- `scripts/archive-evidence.sh`
- `scripts/cleanup.sh`
- `scripts/deploy.sh`
- `scripts/emr/test-run-bounded-pipeline-workflow.sh`
- `scripts/emr/test-run-bounded-pipeline.sh`
- `scripts/lib/common.sh`
- `scripts/run-batch-task.sh`
- `scripts/run-bounded-pipeline.sh`
- `scripts/test/fail-before-terraform.sh`
- `scripts/test/fakes/aws`
- `scripts/test/fakes/terraform`
- `scripts/test/mutants.sh`
- `scripts/test/test-archive-evidence.sh`
- `scripts/test/test-cleanup.sh`
- `scripts/test/test-common.sh`
- `scripts/test/test-deploy.sh`
- `scripts/test/test-run-batch-task.sh`
- `scripts/test/test-terraform-offline.sh`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bSourceBoundarySpec.scala`

COMMANDS RUN:
- **Agents ran offline commands only:**
  - `sbt check`, the definition of done;
  - `experiments/tests/run_tests.sh --mutants`;
  - `terraform fmt`, `terraform validate` and the offline Terraform suite;
  - `redact_raw.py`, `combine_stages.py` and `derive_all.py`;
  - read-only `git` and file reads.
- **The human ran every AWS action:** `scripts/plan.sh`, `deploy.sh`, `run-experiment.sh`, `run-batch-task.sh` and `cleanup.sh`, the dry runs, and the read-only inspection commands. Each ran under its own signed record.
- **The orchestrator ran:**
  - read-only AWS reads that the human approved in chat or in a record (run-ledger queries, load reports, inventory status);
  - `redact_raw.py` and `derive_all.py`;
  - commits by path, made only when the human said so.

TEST RESULTS: see `test-report.md`.
- Every code change passed `sbt check` (the last full run: `verification/test-logs/sbt-check-wo54.log`, 4,910 tests, 0 failed, exit 0).
- The experiment suite ends at 404 tests OK, with 269 of 269 mutants killed (`experiment-tests-wo57.log`).

VALIDATION RESULTS:
- **README Phase 15 gate:** met (see the draft gate record). This covers:
  - the scale-out and scale-in events: ECS embedding worker in C-r3, C-r2 and F; EMR in B1 attempt 7;
  - UTC-synchronized derived output;
  - raw data preserved: a redacted copy of every run, failed runs included;
  - costs and limits stated: `docs/experiments.md` §4;
  - failures reported: `docs/experiments.md` §5.
- **Deliverables present:** raw data, plots (11 SVG), a results summary and a limitations section.
- **Reproducibility:** the derived set is reproducible; the replay was byte-identical (`verification/test-logs/derive-all-replay-wo56.log`).
- **Teardown:** 242 resources destroyed; the inventory after cleanup finds no live billable resource (`verification/inventory-after-cleanup/`).

ASSUMPTIONS:
1. Experiment D used concurrency levels 1, 3, 5 and 10 instead of 1, 10, 50 and 100, adjusted for budget (D manifest).
2. Experiments D and E ran on A's data (P15-WO-37, human decision).
3. The 50k-scale B4 fix ran as direct batch tasks, not as a stage_run stage (human: "Commit, direct task"). This is a recorded departure.

RISKS:
- **B4 departure:** the loader code (storage-loader/13 and /14) and the Neptune class (`db.r6g.large`) changed after B3, so B's Neptune load is not like-for-like with A's.
- **API scaling:** the API autoscaling never fired in D, because the load was too short.
- **One ECS service:** the graph, vector, rank and synthesis services are one ECS service.
- **OpenSearch** was not built.
- **The demo video** is still to be recorded; it needs a redeploy (human decision: not part of this gate).
- **Billing lag:** the cost is stated as billed on 2026-11-23, a lower bound.
- **Inventory gap:** the before-cleanup `get-resources` was not run.
- Full list: `docs/experiments.md` §6.

MANUAL ACTION REQUIRED:
- The human writes `human-gate.md`, from `drafts/gate-record-proposal.md`, signs it and commits it.
- After the commit, the human writes `commit.txt`.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: the Phase 15 human gate.

## Main areas changed

- **Code and tests:**
  - `modules/hadoop/**` (the Phase 4 JSON-lines export, the per-block candidate cap);
  - `modules/storage/**` (the lease release, Voyage batching, capped vector load, storage-loader/13 failure capture, /14 parallelism LOW, `emit` hardening);
  - `modules/storage-api/**`;
  - `modules/services/**` (the shared evidence lookup, the gated loader events);
  - `modules/core/**` (the evidence-lookup config contract);
  - `modules/rag/**` (run-ID goldens);
  - `modules/spark/**` (cloud configuration).
- **Infrastructure:** `infra/terraform/**` and `scripts/**`. This covered the pipeline state machine, the per-task embedding model, Spark 3.5.9 on EMR, the Spark runtime and permissions, the S3A filesystem and committer, the ER and loader task sizes, managed EMR capacity, the bounds, the Neptune class for the B4 reload and then back, and the run-day scripts.
- **Experiments:** `experiments/**`. This covered the manifests A to F and every retry manifest, the stage runner (`stage_run.py`), collectors, the redactor, the derived tables and plots (`derive_all.py`, `final-runs.json`), the vector ledger, and the tests and mutants.
- **Datasets:** `datasets/**` (the ~10k and ~50k DBLP prefixes, provenance).
- **Documentation:** `docs/experiments.md` (new), `docs/storage.md`, `README.md` (one link).
- **Evidence (human-owned, assembled by the orchestrator):** `docs/agent-runs/phase-15/**`. This covers:
  - the 72 approval records `human-gate-*.md`, written and signed by the human;
  - drafts, work orders, agent reports, reviews and run-status;
  - `verification/`: the redacted raw copies of every run, the derived set, the B4 diagnosis and rerun, the inventory after cleanup, the plan evidence and the test logs.
