# Phase 8 commit plan (orchestrator draft; used only after the human writes human-gate.md)

## Paths to stage (by path, never `git add -A`)

Modified (15):
- build.sbt
- project/src/test/scala/VersionLedgerSpec.scala
- docs/storage.md
- modules/spark/src/test/scala/org/scholarchain/spark/ExportSpec.scala
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/{S3Layout,Tables,VectorIndexes}.scala
- modules/storage/src/main/scala/org/scholarchain/storage/load/{LoadModel,RunLedger,RunLoader,VectorLoad}.scala
- modules/storage/src/test/scala/org/scholarchain/storage/load/{DynamoLoadSpec,LoadGuardSpec,TestKit,VectorLoadSpec}.scala

New:
- docs/embeddings.md
- docs/agent-runs/phase-08/ (including the human's human-gate.md)
- modules/rag/src/main/scala/org/ and modules/rag/src/test/ (scala and resources)
- prompts/synthesis/semantic-context-v1.md
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala
- modules/storage-api/src/test/scala/org/scholarchain/storage/api/EmbeddingPortsSpec.scala
- modules/storage/src/main/scala/org/scholarchain/storage/load/{EmbeddingCache,VectorBatches}.scala
- modules/storage/src/test/scala/org/scholarchain/storage/load/{Phase8IngestionSpec,PortFaultSpec,SyntheticSummaries,VectorBatchSpec}.scala
- tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/

Not staged: anything under `target/`.

## Commit message

```text
phase-08 storage-engineer, rag-engineer: embeddings and S3 Vectors ingestion (local)

Embedder and DocumentRenderer ports in storageApi; manifest-driven
embedding batches in RunLedger with resume and embedding reuse;
rag embedding templates, model registry (Titan V2 target, local
embedder), chunking-v1, semantic-context format; test-only edge
tests/adversarial -> rag; cross-module gate tests; docs.
Live AWS ingestion not run (human decision).

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```
