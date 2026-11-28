# Phase 8 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-13

## Decision
- [x] ACCEPT WITH CONDITIONS. Live AWS ingestion deferred.

## Scope accepted
- storageApi: Embedder and DocumentRenderer ports. storage: manifest-driven embedding batches in RunLedger with resume, embedding reuse by text hash, model and dimension, conflict check before embedding, guarded embedder and renderer errors, compact vector metadata, documents in ordinary S3 (storage-loader/5).
- rag: five embedding templates embed-*/1, number policy, chunking-v1, model registry (Titan Text Embeddings V2, 1024, cosine, as the target; not implemented; local embedder for tests), rag-semantic-context-v1, retrieval smoke tests.
- Build: test-scope edge tests/adversarial -> rag. Spark: ExportSpec timeout. Tests: 50 cross-module gate tests. Docs: docs/embeddings.md, docs/storage.md.
- Gate evidence: full sbt check passed (verification/p8-repair-04/sbt-check.log, SBT_CHECK_EXIT=0; re-run verification/p8-recheck/sbt-check.log, SBT_CHECK_EXIT=0); code review round 1 APPROVE; docs review round 3 APPROVE.

## Confirmations
- [x] Phase 8 authorized in chat on 2026-11-12 (no human-gate-authorize.md); I confirm it.
- [x] My decisions in run-status.md are as I meant them: local now, live later; Titan Text Embeddings V2 (1024, cosine) as the target; manifest batches; ports moved to storageApi.
- [x] Test-scope edge tests/adversarial -> rag (`compile->compile;test->test`) approved.
- [x] Templates embed-*/1 and rag-embedding-templates/1 are frozen from this commit on.

## Deferred / NOT MET
- Bounded AWS ingestion of at least 10,000 vectors: NOT RUN (my decision, "local now, live later"). It needs the AWS SDK and Bedrock runtime approval records, the Phase 7 Part B adapters, and Terraform resources.
- Cost: object and call counts reported; unit prices not verified (docs/embeddings.md section 7.3 placeholder).

## Conditions
1. Before the Bedrock adapter: review round 1 findings 1 (batch time bound with a per-call timeout), 2 (skip embedding for unchanged keys), 3 (output-changing parameters in the model ID or reuse key).
2. Before any live load: the open Phase 7 conditions; write access to curated/embeddings/ limited to the loader role (finding 8); verified unit prices.
3. Phase 9 (rag-engineer): the production job always passes rag's renderer (finding 5); retrieval filtered to the active run (finding 6); context byte bound with large rejections (finding 4).
4. Later: Chunker.normalize control rule (finding 7); researcher and community summaries gain topic, venue and institution facts (spark-engineer and rag-engineer, new template versions).

## Decisions on process findings
- Guard false positives (`u.key`, `f.key`, a `.claude/` or `docs/agents.md` path in a read-only command): noted; no command was rephrased to get around a block.
- rag mutation 2 denied by the permission classifier and not run: accepted; covered by a direct test (review round 1 finding 9a).
- Gate table wording in docs/embeddings.md section 16 still says the docs re-review is pending (round 3 approved it): wording only, fix in a later docs pass.

## Accepted residual risks
Everything is proven against in-memory fakes with a lexical local embedder; no real S3 Vectors, Bedrock or Titan behaviour is shown, and the timings do not predict AWS. The sample is small (368 summaries) and the 10,000 run is synthetic. Real-data researcher and community text is a name and a time window only.

Accepted commit: `8e5fdd4` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
