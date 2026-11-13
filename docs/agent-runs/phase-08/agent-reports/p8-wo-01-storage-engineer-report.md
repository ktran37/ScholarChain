# P8-WO-01 storage-engineer final report

Saved verbatim by the orchestrator on 2026-11-12. Evidence copies: `../verification/p8-wo-01/` (from `modules/storage/target/p8-wo-01/`).

## Summary
P8-WO-01 is built and tested inside my two modules, but the gate did not pass. storageApi 25/25, storage 163/163 and the adversarial suite 969/969 (the Phase 7 storage specs I can't edit) all pass. `sbt -batch check` exited 1 because one Spark test, `ExportSpec` "end to end on the minimized real copy", runs past its 30 s timeout (33.6 s in the gate, 31.1 s and 33.1 s alone). That module depends only on `core`, and `core`, `modules/spark`, `build.sbt` and `project/` have no changes in the working tree, so my change cannot cause it. There are no iCloud dataless files. I can't fix it: it is spark-engineer's. The Stop hook will keep blocking until a full check passes.

Recommended next step: route the Spark test timeout to spark-engineer, then rerun `sbt -batch check`.

```text
STATUS: PARTIAL
OWNER: storage-engineer
WORK ORDER: P8-WO-01: move the Embedder/EmbedError hooks into storageApi and add a renderer port; RunLedger-tracked embedding batches with resume; store the rendered document in S3; compact metadata; reuse embeddings by text hash, model and dimension; close round 11 N4; local bounded ingestion (real sample plus 10,000 synthetic) over the fakes; tests; sbt check.
FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage-api/src/test/scala/org/scholarchain/storage/api/EmbeddingPortsSpec.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/src/main/scala/org/scholarchain/storage/load/EmbeddingCache.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/src/test/scala/org/scholarchain/storage/load/VectorBatchSpec.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/src/test/scala/org/scholarchain/storage/load/Phase8IngestionSpec.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/src/test/scala/org/scholarchain/storage/load/SyntheticSummaries.scala
- evidence in /Users/ktran/Documents/GitHub/ScholarChain1/modules/storage/target/p8-wo-01/: sbt-check.log, sbt-check.started, storage-test.log, p8-evidence.txt, synthetic-semantic-summaries.part-0000{0,1}.jsonl, spark-exportspec-rerun.log, spark-exportspec-rerun-2.log, compile/fmt/test-*.log
FILES MODIFIED:
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/{VectorIndexes,S3Layout,Tables}.scala
- modules/storage/src/main/scala/org/scholarchain/storage/load/{LoadModel,VectorLoad,RunLedger,RunLoader}.scala
- modules/storage/src/test/scala/org/scholarchain/storage/load/{TestKit,VectorLoadSpec,DynamoLoadSpec,LoadGuardSpec}.scala
- (all paths under /Users/ktran/Documents/GitHub/ScholarChain1/)
COMMANDS RUN:
- sbt -batch storage/compile: exit 0
- sbt -batch storageApi/test storage/test, five runs while fixing my new tests: exit 1 four times, then exit 0
- sbt -batch scalafmtCheckAll: exit 1 (4 storage-api files); scalafmtAll then scalafmtCheckAll: exit 0
- P8_EVIDENCE_DIR=.../p8-wo-01 sbt -batch storageApi/scalafmtAll storage/scalafmtAll storageApi/test storage/test: exit 0
- sbt -batch check (background, log at modules/storage/target/p8-wo-01/sbt-check.log): SBT_CHECK_EXIT=1
- sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.ExportSpec", twice: exit 1 both times (31.1 s, 33.1 s)
- find for dataless files in modules/spark and modules/core: 0; read-only grep, sed and git status calls
TEST RESULTS:
- sbt -batch check, real tail:
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [error] Failed: Total 88, Failed 1, Errors 0, Passed 87
    [error] Failed tests:
    [error]   org.scholarchain.spark.ExportSpec
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
    [info] Passed: Total 163, Failed 0, Errors 0, Passed 163
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 969, Failed 0, Errors 0, Passed 969
    [error] (sparkAnalytics / Test / test) sbt.TestsFailedException: Tests unsuccessful
    [error] Total time: 966 s (0:16:06.0), completed Nov 12, 2026, 8:51:31 PM
    SBT_CHECK_EXIT=1
- The failing test (log line 1201): "==> X org.scholarchain.spark.ExportSpec.end to end on the minimized real copy: run manifest, load manifest, hashes, and a double run 33.626s java.util.concurrent.TimeoutException: test timed out after 30 seconds"
- storage: 163/163 (was 143; 19 new tests in VectorBatchSpec and Phase8IngestionSpec; one older test file changed, see below). storageApi: 25/25 (was 17; 8 new in EmbeddingPortsSpec).
- Fail-before evidence: the new specs use APIs that do not exist at HEAD (Embedder in storageApi, prepare, VectorBatches, renderer, BatchEntry), so they cannot pass there. The changed LoadGuardSpec N4 expectation (exactly 362 embedder calls) fails on HEAD's behaviour, which made 368 calls. I did not run a mutation round.
VALIDATION RESULTS:
- scalafmtCheckAll clean for storageApi and storage.
- All five index definitions pass specViolations. Filterable bound / total bound, in bytes: researcher-profile 816/1268; collaboration-community 757/1209; paper-abstract 969/1421; collaboration-path 923/1375; topic-institution 836/1288. Limits: 2,048 filterable, 40,960 total, at most 16 keys per index (limit 50), 4 non-filterable (limit 10, unchanged).
- git status: changes only under modules/storage/** and modules/storage-api/**. The untracked docs/agent-runs/phase-08/ is not mine and was not touched.
ASSUMPTIONS:
1. N4 was already closed in Phase 7 repair 04 (storage-loader/3). The code embedded only after the lease and skipped a COMPLETED vector step, and LoadGuardSpec already had two "round 11 N4" tests. This order keeps that and extends it to batches: a COMPLETED batch or an already-stored text is never embedded again, and a lease lost before a batch means no embedding (new tests).
2. Embedding-reuse store: ordinary S3, not DynamoDB. Key: curated/embeddings/<model>/<dimension>/<sha256 hex>.f32 in the curated bucket. Format embedding-f32le-v1 (raw float32, little-endian; 4,096 bytes at 1,024 dimensions). Create-only via putIfAbsent; provenance in ObjectMeta (runId, sourceRef = the textRef, schemaVersion).
   - Why: a new DynamoDB table needs a new logical table in core's config-v1 contract (DynamoDbConfig.LogicalTableIds is asserted equal to Tables.all), which is domain-engineer's, plus a Terraform table.
   - Trade-off: one GetObject per distinct text per batch (S3 has no batch read).
3. Without a renderer, Phase 7 behaviour is kept: the vector embeds the summary's renderedText and textRef names the summary line. Metadata schemaVersion is then semantic-summary-v1, and semantic-context-v1 when a renderer is used. I kept both because the adversarial spec (not mine) reads the object at textRef as a SemanticSummary.
4. The stand-in embedders (SHA-256, model "test-stand-in-sha256-v1" or "test-embedding-model-v1") and the stand-in renderer are test-only and not semantic. The configured target amazon.titan-embed-text-v2:0 (1,024, cosine) was not called.
5. A batch ID names its exact content. A changed renderer or template version gives new IDs, and the old vectors then refuse the new text key by key.
RISKS:
- Hook block, verbatim (a false positive on the text "u.key" in a Bash python script; nothing was applied; I used Write/Edit from then on and did not rephrase the command): "PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: command references secret material: u.key / Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context. / Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value."
- Stop hook: verify-tests-ran.sh keeps blocking ("the test marker is older than your source changes") because no full check has passed.
- PutVectors calls are split per batch per index. In the synthetic run (routes interleaved) that was 2,004 PutVectors calls of at most 10 vectors for 20,000 vectors; the real sample's grouped order gave at most 32 per call. Not a correctness problem, but relevant to live throughput.
- The reuse cache is not scoped to a run and has no TTL, so it grows; cleanup is a human action. A corrupted cached object is refused (EMBEDDING_CACHE_INVALID) and never replaced.
- Renderer determinism is a contract, not enforced. A non-deterministic renderer gets new batch IDs on every pass and ends FAILED, which is safe but never completes.
- The prepared documents of the whole entry are held in memory (see the memory-bound note in LoadSettings).
- Live AWS ingestion of 10,000 vectors and the bounded AWS load test were NOT RUN (human decision). No prices were checked; only call and object counts are given.
MANUAL ACTION REQUIRED: none from storage. A passing sbt check is needed after the Spark timeout is handled.
BLOCKED-ON OWNER:
- spark-engineer: ExportSpec "end to end on the minimized real copy" times out at 30 s (31 to 34 s on this machine, with no changes in core or spark). Needs a timeout margin or a faster test; this blocks sbt check.
- Follow-ups, not blocking this order:
  - infra-engineer (Phase 12): the loader role needs s3:GetObject/PutObject on curated/embeddings/. The vector indexes are unchanged (the new keys are filterable; the non-filterable set is as before).
  - documentation-engineer (P8-WO-04): docs/storage.md sections 7, 9 and 13.
  - rag-engineer (P8-WO-02): implement the two ports.
  - test-engineer (P8-WO-03): cross-module wiring tests.
BLOCKED-ON EVIDENCE: a passing `sbt -batch check` (latest SBT_CHECK_EXIT=1, only from the Spark test above). Live AWS bounded load: NOT RUN.
NEXT GATE: contract tests and bounded load test (storage-engineer primary gate) after a passing sbt check; then code-reviewer review (P8-WO-05) and the human.
```

## Port signatures as written (package `org.scholarchain.storage.api`)
```scala
sealed trait EmbedError { def detail: String; def retryable: Boolean = false }
object EmbedError {
  final case class InvalidInput(detail: String) extends EmbedError   // the summary is rejected as input
  final case class Transient(detail: String) extends EmbedError      // retryable = true
  final case class Unavailable(detail: String) extends EmbedError
}
trait Embedder { def modelId: String; def dimension: Int; def embed(text: String): Either[EmbedError, Vector[Float]] }

sealed trait RenderError { def detail: String }
object RenderError {
  final case class InvalidInput(detail: String) extends RenderError  // RENDER_INPUT_INVALID, input-invalid
  final case class Failed(detail: String) extends RenderError        // RENDER_FAILED, the batch stays FAILED
}
final case class EmbeddingDocument(summaryId: String, templateId: String, templateVersion: Int, text: String, textHash: String)
object EmbeddingDocument {
  val MaxTextLength = 8192
  def of(summaryId, templateId, templateVersion, text): EmbeddingDocument   // computes textHash
  def ofSummary(s): EmbeddingDocument
  def problems(doc, summary): Vector[String]
}
trait DocumentRenderer { def render(summary: SemanticSummary): Either[RenderError, EmbeddingDocument] }   // pure, deterministic

final case class SemanticContextDocument(schemaVersion: String /* "semantic-context-v1" */, vectorKey: String,
  indexId: String, runId: String, document: EmbeddingDocument, summary: SemanticSummary)   // read/write via Contracts
```
Wiring: `LoadInputs(embedder, enrichmentSource, renderer: Option[DocumentRenderer] = None)`. The first two positions are unchanged, so the adversarial callers still compile.

## Metadata schema (every index)
| Key | Type, bound | Filterable | Source |
|---|---|---|---|
| documentType | str 40 | yes | index |
| runId | str 40 | yes | run |
| embeddingModel | str 128 | yes | `models.embeddingModel` (equals `Embedder.modelId`) |
| sourceDataset (new) | str 32 | yes | summary `provenance.sourceDataset` |
| sourceVersion (new) | str 128 | yes | summary `provenance.sourceVersion` (snapshot) |
| templateId (new) | str 64 | yes | document |
| templateVersion (new) | num | yes | document |
| summaryId | str 48 | no | summary |
| textRef | str 256 | no | `s3://<rag>/semantic-context/<index>/<run>/<summaryId>.json` |
| textHash | str 71 | no | sha256 of the embedded text |
| schemaVersion | str 40 | no | format of the object at textRef |

Keys per index on top of the common ones (all filterable):
- researcher-profile, community and path: windowStart and windowEnd.
- researcher-profile: researcherId, communityId, componentId.
- community: communityId, researcherId.
- paper: workId, year, source, venueId.
- path: pathId, pathStatus, researcherIds (list of at most 2).
- topic-institution: topicId, institutionId, source.

Long text never goes in metadata; the existing checkMetadata is unchanged.

## Batches and retry policy
- **Plan:** consecutive slices of the manifest-ordered lines, one batch per `vectorBatchSize` lines. Default 50; allowed 1 to 500. The size is also refused when the worst-case batch time is not below the lease: `(5n + min(n,5) + n/100 + min(n,5) + n/500 + 7)` retried calls × (1.5 s + 0.2 s) + 30 s. That is 483.9 s for 50 against the 900 s lease.
- **Per-pass budget:** `maxVectorsPerLoad`, default 10,000, allowed from the batch size up to 1,000,000. Batches beyond it are left for the next pass; the entry is DEFERRED and its ledger step PARTIAL.
- **Batch ID:** `vb-<5-digit position>-<16 hex of the batch content hash>`.
- **Ledger step:** `vector-batch#<id>`. Created with IfAbsent, then moved with IfVersion: STARTED, then FAILED or COMPLETED (terminal). It stores attempts, cumulative retries, members, written/unchanged/rejected/embedded/reused counts and `failureReasons` (`REASON=n`).
- **Retries:** RetryPolicy.Default, 5 attempts, 100 ms doubling to at most 5 s (at most 1.5 s of waiting per call). Transient embedder and storage errors are retried; Unavailable and permanent errors are not. A FAILED or STARTED batch is retried by the next pass with attempt + 1; a COMPLETED batch is skipped.
- **Write order per index:** GetVectors (100) first, so a conflicting key is refused before its document is touched. Then the document puts, then PutVectors (500, at most 20 MiB).

## Measured, item 7 (in-memory fakes only, not AWS; 1,024 dimensions; stand-in embedder and renderer)
- **(a) Real sample run-9e35908d… (368 summaries)**
  - Whole load took 149.3 ms, about 2,465 vectors/s.
  - 8 batches of 50; 368 embedded with 368 calls; 0 rejected; 0 duplicates.
  - Index counts: researcher 207, community 66, paper 86, path 9, topic 0.
  - Objects: 368 semantic-context objects (1,056,643 B), 368 stored embeddings (1,507,328 B), 24 RunLedger rows (8 of them batch rows).
  - Port calls: ObjectStore put 749 / get 396; PutVectors 29 and GetVectors 29.
  - Query p50 / p95, in-memory: researcher 5.0 / 27.1 ms; community 1.5 / 1.6 ms; paper 2.0 / 3.7 ms; path 0.34 / 0.37 ms.
  - Reload: ALREADY_LOADED, no writes.
- **(b) SYNTHETIC (generated, not DBLP)**
  - Input: 10,000 summaries plus 45 injected lines (10,045 lines, 2 part files), 201 batches of 50.
  - Pass 1, with 4 injected embedder failures: 1,551 ms, 9,996 vectors (about 6,445/s), 197 batches COMPLETED, 4 FAILED.
  - Pass 2 (resume): 801 ms; 197 skipped, 4 completed; 4 embedder calls; 196 embeddings reused; COMPLETED.
  - Pass 3: ALREADY_LOADED, 0 writes.
  - Second run over the same texts: 0 embedder calls, 10,000 reused, 10,000 vectors in 1,024 ms (about 9,768/s).
  - Rejected (final): RECORD_INVALID 10, DUPLICATE_VECTOR_KEY 10, VECTOR_METADATA_INVALID 5. EMBEDDING_FAILED 4 in pass 1, resolved by the resume.
  - Duplicates: 20 identical lines folded; 10 same-key lines with other text rejected.
  - Index counts: 2,000 each in all five indexes.
  - Ledger: 201 batch rows; 197 at attempt 1, 4 at attempt 2.
  - After both runs: 20,000 semantic-context objects (36,369,760 B), 10,000 stored embeddings (40,960,000 B), 20,000 vectors.
  - Port calls: ObjectStore put 30,222 / get 20,260; PutVectors 2,004 (at most 10 per call); GetVectors 2,020.
  - Query p50, in-memory, 4,000 vectors per index: about 50 ms (p95 51 to 85 ms).

## Phase 7 behaviour changed by this order
1. LoaderRuleVersion is now storage-loader/5. Embedder and EmbedError moved to storageApi with the same shape.
2. Identical text is embedded once. The LoadGuardSpec N4 expectation changed from "at least 368" to exactly 362 distinct texts.
3. New validated settings `vectorBatchSize` and `maxVectorsPerLoad`. The LoadGuardSpec N3 test now sets vectorBatchSize = 1 under its 60 s lease.
4. New RejectReasons. RENDER_INPUT_INVALID is the only new input-invalid one, so the DynamoLoadSpec expected set gained it. The others: RENDER_FAILED, DOCUMENT_INVALID, EMBEDDING_CACHE_FAILED, EMBEDDING_CACHE_INVALID.
5. Four new filterable metadata keys (sourceDataset, sourceVersion, templateId, templateVersion).
6. GetVectors now runs before the document writes.
7. `EntryReport.vectorBatches` is a new optional field, so it appears in the LoadReport JSON.
8. RunLedger has one more row per batch.
9. The vector entry can now be DEFERRED.
10. Objects are now written under `curated/embeddings/`.
11. After a lost lease the vector rejection object is not written.
