# Phase 7 commit plan (orchestrator draft; used only after the human writes human-gate.md)

## Paths to stage (by path, never `git add -A`)

Modified (28):
- README.md
- build.sbt
- project/src/test/scala/VersionLedgerSpec.scala
- modules/core/src/main/scala/org/scholarchain/core/{AnalyticsTablesModel,GraphModel,SchemaVersions,SparkManifestModel,StableIds,Validator}.scala
- modules/core/src/main/scala/org/scholarchain/core/config/{ConfigLoader,ConfigModel,ConfigResolver,ConfigSchema,ConfigValidator}.scala
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsTablesSpec.scala
- modules/core/src/test/scala/org/scholarchain/core/config/{ConfigFixtures,ConfigLoaderSpec,ConfigResolverSpec,ConfigSchemaSpec}.scala
- modules/spark/README.md
- modules/spark/src/main/scala/org/scholarchain/spark/{Export,LocalRun,RunOutputs,SparkSupport}.scala
- modules/spark/src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala
- modules/spark/src/test/resources/fixtures/real-minimized/SOURCE.txt
- modules/spark/src/test/scala/org/scholarchain/spark/{ExportSpec,InputFixture}.scala

New:
- docs/storage.md
- docs/agent-runs/phase-07/ (including the human's human-gate.md)
- modules/core/src/main/scala/org/scholarchain/core/{AffiliationModel,NeptuneCsv}.scala
- modules/core/src/test/scala/org/scholarchain/core/{AffiliatedWithFileReport,AffiliatedWithFileReportSpec,GraphEdgeLayoutsSpec,NeptuneCsvSpec}.scala
- modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala
- modules/spark/src/main/scala/org/scholarchain/spark/LoaderExport.scala
- modules/spark/src/main/scala/org/scholarchain/spark/jobs/LoaderEdgesJob.scala
- modules/spark/src/test/resources/fixtures/real-minimized/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/{enrichment,work-topic-links}/
- modules/spark/src/test/scala/org/scholarchain/spark/{LoaderEdgesSpec,LoaderExportSpec,StreamDump}.scala
- modules/storage-api/src/main/scala/org/ and modules/storage-api/src/test/scala/org/
- modules/storage/src/main/scala/org/, modules/storage/src/test/scala/org/, modules/storage/src/test/resources/
- tests/adversarial/src/test/scala/org/scholarchain/adversarial/storage/

Size: about 9 MB (docs/agent-runs/phase-07 6.6 MB of evidence; storage test fixtures 2.7 MB; largest file 772 KB). Not checked by the orchestrator: a scan for secret-looking file names (the guard blocks that command text); the human should glance at `git status` before committing.

`commit.txt` is written by the human after the commit, in a separate commit (the Phase 6 pattern).

## Commit message

```text
Phase 07: storage adapters and loading (Part A)

Core: Neptune openCypher CSV contract for 10 layouts with IDs equal to
the Spark StableIds and a file check with cross-field rules;
AffiliationEdge with a required join basis; config-v1 storage fields.
Spark: job 12 (HAS_TOPIC; graph-backed AFFILIATED_WITH with a recorded
join basis and a Work-position invariant) and job 13 (Neptune CSV and
JSON-lines loader exports). Phase 6 run ID and record digests unchanged.
Storage Part A: storage-api ports, S3 layout, DynamoDB tables, five
S3 Vectors indexes, and a loader over in-memory fakes (Neptune status
polling, latest-run-wins high-water mark, graph-writer and run leases,
activation on COMPLETED, run content binding).
Build: test-scope edge tests/adversarial -> storage.
Tests: 57 cross-module adversarial tests. Docs: docs/storage.md.

Gate: sbt check passed on the combined tree (P7-WO-08); code review
round 15 APPROVE. Human gate: "Accept Part A, defer B". Part B (AWS SDK
adapters, bounded AWS integration suite) deferred pending the four
library approval records. Evidence: docs/agent-runs/phase-07/.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```
