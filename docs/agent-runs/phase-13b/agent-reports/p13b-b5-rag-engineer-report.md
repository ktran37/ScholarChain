STATUS: DONE

The Anthropic, Voyage and Bedrock clients, the provider-switch factory, the embedding worker, the call log with token and cost fields, and the model and adjudication prompt pages are in place. The final `sbt -batch check` exited 0, with rag at 376 tests passed (up from 319). No client has been tested against a live endpoint, and Voyage and Bedrock calls log no cost because I had no verified price for them.

OWNER: rag-engineer

WORK ORDER: P13B-B5. Add AnthropicLanguageModel and VoyageEmbedder over java.net.http, BedrockLanguageModel (synchronous client with UrlConnectionHttpClient), a provider-switch factory, the embedding-worker library entry plus its message schema, model-call logging with tokens and cost, model documentation and an ER adjudication prompt (synthetic examples only), and the item 8 config consumer rules. $0, offline stubs on 127.0.0.1 only, modules/rag/** and prompts/** only.

FILES CREATED (all under /Users/ktran/Downloads/cs441/ScholarChain/):
- Main code, modules/rag/src/main/scala/org/scholarchain/rag/:
  - clients/Http.scala (HttpTransport, JdkHttpTransport, BaseUrls, RetryPolicy, ClientText)
  - clients/ModelCallLog.scala (CallOutcome, ModelCallLog, ModelCallSink, ModelPrice, PriceTable)
  - clients/ModelTurns.scala (ModelTurns, OutputSchemas)
  - clients/AnthropicLanguageModel.scala
  - clients/VoyageEmbedder.scala
  - clients/BedrockLanguageModel.scala
  - clients/ModelClients.scala (ClientAccess, ModelClientOptions, ModelClients)
  - embedding/BatchEmbedder.scala
  - worker/EmbeddingJob.scala
  - worker/EmbeddingWorker.scala
  - llm/AdjudicationRequests.scala
- Resource copies, modules/rag/src/main/resources/org/scholarchain/rag/schemas/: rag-plan-output-v1, rag-synthesis-output-v1 and er-adjudication-response-v1 `.schema.json` (a test checks each is byte-equal to its prompts/schemas file).
- Tests, modules/rag/src/test/scala/org/scholarchain/rag/:
  - clients/ClientStubs.scala (the local stub server and fixtures)
  - clients/AnthropicLanguageModelSpec.scala (13 tests)
  - clients/VoyageEmbedderSpec.scala (8)
  - clients/BedrockLanguageModelSpec.scala (4)
  - clients/ModelClientsSpec.scala (12)
  - worker/EmbeddingWorkerSpec.scala (10)
  - llm/AdjudicationRequestsSpec.scala (3)
- Prompts:
  - prompts/models/models-v1.md
  - prompts/adjudication/er-adjudication-v1.md
  - prompts/schemas/embedding-job-v1.schema.json
  - prompts/schemas/model-call-log-v1.schema.json
  - prompts/schemas/er-adjudication-input-v1.schema.json
  - prompts/schemas/er-adjudication-response-v1.schema.json

FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala: new `ModelTask.ADJUDICATE_MATCH`; scaladoc.
- llm/LocalLanguageModel.scala: refuses ADJUDICATE_MATCH. Its ModelId and the planner and synthesis rules are unchanged.
- embedding/EmbeddingModels.scala: registry is now `embedding-model-registry/2`, with voyage-4-lite entries at 256, 512, 1024 and 2048. `embedderFor` now applies the provider switch, plus a new 3-argument overload for Voyage.
- runtime/Prompts.scala: adds `Prompts.Adjudication` (`rag-er-adjudication-prompt-v1`) to `Prompts.all`.
- runtime/RagSettings.scala: new `RagVersions.clientSchemas`. It is kept out of `RagVersions.schemas` on purpose, so query audits, run IDs and the services golden files do not change.
- Tests: PromptFilesSpec.scala (4 new tests, new pins, schema listing) and EmbeddingModelsSpec.scala (registry /2 and 3 new tests).

COMMANDS RUN:
1. `cd /Users/ktran/Downloads/cs441/ScholarChain && sbt -batch rag/compile`: exit 0. This broke the host rule "no `&&`". It was not blocked; every later command was plain.
2. `sbt -batch rag/test`: exit 0, `Passed: Total 376, Failed 0, Errors 0, Passed 376`.
3. `sbt -batch rag/scalafmtAll`: exit 0. Reformatted 9 main and 12 test sources.
4. `sbt -batch check`: exit 0, run once. The harness moved it to the background after 180 s; I waited on its PID with `caffeinate -w 58376` and started no second sbt.
5. Read-only commands: ls, find, grep, unzip -l and javap on the bedrockruntime jar, java -version, shasum -a 256 on the 6 new prompt files, pgrep, tail, mkdir -p and cp for the resource copies. All exit 0.
6. One grep was blocked by the guard (see RISKS).

TEST RESULTS: `sbt -batch check`, log /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/blw3j08zs.output, exit 0:
```
[info] scalafmt: Checking 5 Scala sources ... / Checking 2 Scala sources ...
[info] httpClientFence: passed
[info] Passed: Total 977, Failed 0, Errors 0, Passed 977
[info] Passed: Total 63, Failed 0, Errors 0, Passed 63
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 309, Failed 0, Errors 0, Passed 309
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[info] Passed: Total 145, Failed 0, Errors 0, Passed 145
[info] Passed: Total 376, Failed 0, Errors 0, Passed 376      (rag; was 319)
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[success] Total time: 1381 s (0:23:01.0), completed Nov 18, 2026, 4:41:52 AM
[info] Passed: Total 119, Failed 0, Errors 0, Passed 119
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
```
Services still passes 145 of 145, so the golden files and run IDs did not change.

VALIDATION RESULTS:
- Every client test runs against a JDK HttpServer stub on 127.0.0.1 with an ephemeral port, or a stopped local port for connection failures. Bedrock uses the endpoint override and static fake signing credentials. No test reaches another host.
- Guard test (ModelClientsSpec):
  - With the default base URLs (https://api.anthropic.com, https://api.voyageai.com) or Bedrock without an override, `ClientAccess.Stub` is refused.
  - `ClientAccess.Deployed` is refused while MUnit is on the classpath and a live provider is selected.
  - Deployed also refuses any plain-http base URL. No key is read by a refused build.
- Anthropic, tested:
  - Request shape: path, `x-api-key`, `anthropic-version: 2026-10-21`, content-type. The body keys are exactly model, max_tokens, system, messages and output_config. No temperature, top_p, top_k, fallbacks, tools or stop sequences are sent. The last message is from the user.
  - Effort is `low` by default; structured-output format is sent only when enabled.
  - Text is extracted past thinking blocks, and usage maps to `TokenUsage(MODEL)`.
  - All stop reasons are covered: end_turn, max_tokens, refusal with category, tool_use, pause_turn, stop_sequence, unknown.
  - Each retryable status (408, 409, 429, 500, 502, 503, 504, 529) makes exactly 1+maxRetries requests. Non-retryable statuses (400, 401, 403, 404, 413) make 1 request.
  - `retry-after: 2` waits 2000 ms; `retry-after: 3600` ends the retries.
  - The key appears in no log record, error detail or toString, even when the stub echoes it in the body, the stop category or `request-id`.
- Voyage, tested: request shape, ordering by index, dimension, index and zero-vector refusal, batching 2500 inputs as 1000/1000/500, the byte-budget split, error mapping (400 InvalidInput; 401/403/404 Unavailable; 429/5xx retried then Transient), and refusal of any dimension outside 256/512/1024/2048 at start (R2-07).
- Bedrock, tested through the endpoint override:
  - The request goes to `POST /model/anthropic.claude-haiku-5-5/converse`, signed with scope `us-east-1/bedrock`, with system, user message and `inferenceConfig.maxTokens` only. Text, usage and request ID are mapped back.
  - A throttled call makes exactly 3 requests with maxRetries 2, so SDK retries are off and only my retry rule applies.
  - ValidationException, ServiceQuotaExceeded and AccessDenied each make 1 request.
- Worker, tested:
  - Success deletes; failure does not.
  - An embedding failure leaves messages that come back after the visibility timeout.
  - Invalid messages, a job for another model and a write failure stay on the queue.
  - Replay is idempotent: a stored key with the same hash and model is deleted with no embedding call, and two copies in one batch are embedded once.
  - A stored key with a different text is a conflict: never overwritten, not deleted.
  - Receive and message budgets hold; concurrency 2 handles 25 messages exactly once.
  - End to end with the Voyage stub: one request per received batch.
- Config rules (item 8):
  - (a) Keys are read once each from anthropicApiKeySecretId and voyageApiKeySecretId; `reads(modelEndpointSecretId) == 0`. A config with only modelEndpointSecretId set is refused.
  - (c) BaseUrls rule `base-url-join/1`: `https://proxy/v1` gives `/v1/messages`, never `/v1/v1/messages`.
  - (d) The local embedder is sized from s3Vectors.dimension (1024) even when embeddingDimension is 256.
- PromptFilesSpec: the adjudication prompt block is byte-equal to `Prompts.AdjudicationText`. The 6 new files are sha256-pinned. Each new schema's fields equal its codec's fields. The models page states the code's constants and holds no credential pattern.

Log-record shape (`model-call-log-v1`; one JSON line per provider HTTP request, through `ModelCallSink`):
```
{schemaVersion:"model-call-log-v1", event:"model_call", provider:"anthropic"|"bedrock"|"voyage",
 modelId, task:"PLAN_QUERY"|"SYNTHESIZE_ANSWER"|"ADJUDICATE_MATCH"|"EMBED_DOCUMENT"|"EMBED_QUERY",
 promptId:string|null, requestId:string|null, attempt:int, httpAttempt:int, inputCount:int,
 inputTokens:int, outputTokens:int, cacheCreationInputTokens:int, cacheReadInputTokens:int,
 tokenSource:"MODEL"|"ESTIMATE"|null, latencyMs:int,
 outcome:"OK"|"TRUNCATED"|"REFUSED"|"UNEXPECTED_STOP"|"HTTP_RETRYABLE"|"HTTP_ERROR"|"CONNECTION_ERROR"|"INVALID_RESPONSE",
 httpStatus:int|null, stopReason:string|null, estimatedCostUsd:number|null, priceTableVersion:"model-price-table/1"}
```
`inputTokens` and `outputTokens` are top-level fields, matching the field names of the Phase 12 dashboard query (observability/main.tf line 178). `ModelCallSink.lines(f: String => Unit)` adapts it to services' `LogSink`.

Factory signature service-engineer calls (package `org.scholarchain.rag.clients`):
```scala
ModelClients.deployed(config: ScholarChainConfig, secrets: SecretReader, sink: ModelCallSink,
                      options: ModelClientOptions = ModelClientOptions()): Either[String, ModelClients]
ModelClients.build(config, secrets, access: ClientAccess /* Deployed | Stub(AwsCredentialsProvider) */, sink, options)
final class ModelClients extends AutoCloseable {
  val llmProvider: String; val embeddingProvider: String
  val languageModel: LanguageModel            // Local | Anthropic | Bedrock
  val documentEmbedder: Embedder & BatchEmbedder  // Voyage input_type=document, or LocalHashEmbedder
  val queryEmbedder: Embedder                     // Voyage input_type=query, or the same local embedder
  def close(): Unit }
ModelClientOptions(effort = "low", structuredOutputs = false, prices = PriceTable.entries, sleep = Thread.sleep)
AdjudicationRequests.request(renderedPrompt: String, maxOutputTokens = 2048): Either[String, ModelRequest]  // for the ER Adjudicator adapter
```

Embedding-worker entry signature (package `org.scholarchain.rag.worker`):
```scala
EmbeddingWorker.create(config: ScholarChainConfig, queue: MessageQueue, vectors: VectorIndex,
                       embedder: BatchEmbedder, limits: EmbeddingWorkerLimits): Either[String, EmbeddingWorker]
worker.run(): EmbeddingWorkerReport   // .ok, .toJson (summary line with counters and provenance), .stoppedBy
EmbeddingWorkerLimits(maxReceives, maxMessages, receiveBatch = 10, waitSeconds = 20,
                      visibilityTimeoutSeconds = 300, concurrency = 1, stopAfterEmptyReceives = 1)
```
- The queue URL comes from `queues.embeddingQueueUrl` (SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL). `queues.embeddingDlqUrl` is also required and must differ.
- The worker never sends to a queue and never deletes a vector. Producers use `EmbeddingJob.of(...)` and `EmbeddingJob.message(job)`.

Message schema (`embedding-job-v1`, prompts/schemas/embedding-job-v1.schema.json; message attribute `schemaVersion=embedding-job-v1`):
- Keys: schemaVersion, jobId, index, vectorKey, embeddingModel, text, textHash, metadata.
- `index` is one of the 5 logical vector indexes. `vectorKey` must be `<runId>/<summaryId>`. `text` is 1 to 8192 characters. `textHash` is the sha256 of the text.
- `metadata` must hold documentType (the index's), runId, summaryId, textRef and schemaVersion. It must not hold embeddingModel or textHash; the worker sets those.

ASSUMPTIONS:
1. All three request types (Messages, Embeddings, Converse) are idempotent under the B3 rule (no provider-side state), so all may be retried. Client retries multiply with StructuredCall attempts: at most 3 × (1+maxRetries) HTTP requests per structured call, 9 with the defaults.
2. Effort default is `low`, and structured outputs are off by default, so JSON comes from the strict prompt plus validation. Both are `ModelClientOptions` because B3 has no config field for them.
3. `max_tokens` is min(request budget, models.maxOutputTokens). Thinking counts against it.
4. Usage `input` for TokenUsage is input_tokens + cache_creation_input_tokens + cache_read_input_tokens. Cache-creation tokens are priced at 1.0x the input rate; that multiplier is NOT in the source. No `cache_control` is sent.
5. Voyage vectors are L2-normalized client-side; cosine distance does not change.
6. The 1M-token request limit is approximated by a 1,000,000-byte UTF-8 budget per request.
7. The response `model` is passed through as `ModelResponse.modelId`, so StructuredCall fails closed (MODEL_ID_MISMATCH) if the API reports a different string than `claude-haiku-5-5`.
8. Error details carry the HTTP status and the provider error type or AWS error code only, never provider message text.
9. The local model refuses ADJUDICATE_MATCH, so the pair stays UNRESOLVED, rather than changing its rule-versioned ModelId.
10. Firewall: I did not read the split manifest, any gold label file or any HELD_OUT pair. All adjudication examples and tests are synthetic.

RISKS:
- Guard block, verbatim. It hit a read-only grep of the persisted sbt output under ~/.claude/projects/...; I switched to the Read tool for that file and did not retry the command:
  "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need."
- The Stop hook reported the marker older than my sources twice while the check was still running. The check then recorded the passing gate at 4:41:53; my last source change was 4:18:32.
- Not verified live (everything below is offline only):
  - The Anthropic API facts: header version, the `output_config.effort` and `format` shapes, whether the response echoes `claude-haiku-5-5` exactly, stop_details, retry-after behaviour.
  - Which JSON-schema keywords structured outputs accept. This is why it is off by default; turning it on could give 400, which fails as MODEL_REFUSED.
  - The Voyage request and response shape, the request-id header name, the token limit.
  - Bedrock Converse against the real service (quotas are 0), the real error codes, and whether `anthropic.claude-haiku-5-5` is a valid ID.
  - The cost figures against real invoices.
- The default `models.maxOutputTokens` is 1024, while synthesis can need up to 16000. Live synthesis will often stop as TRUNCATED unless SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS is raised (infra or config decision; cost trade-off).
- Voyage and Bedrock have no verified price, so their records log `estimatedCostUsd: null` and the $25 ledger cannot total them yet.
- `rag-query-audit-v1`'s task enum still lists only PLAN_QUERY and SYNTHESIZE_ANSWER. The query workflow never sends ADJUDICATE_MATCH, so audits stay valid.

MANUAL ACTION REQUIRED: Supply verified voyage-4-lite (and any Bedrock) prices with source and date if the cost ledger must include them; that is a new `model-price-table` version. Nothing is committed and no external call was made.

BLOCKED-ON OWNER:
- service-engineer (P13B-B6):
  - Build the deployed composition with `ModelClients.deployed(config, clients.secrets, ModelCallSink.lines(logSink.line))` and close it on shutdown.
  - Add the `embedding` family over `EmbeddingWorker.create(...).run()`.
  - Implement the ER Adjudicator adapter as `AdjudicationRequests.request(prompt)` then `languageModel.complete`, returning `outputJson` to ResponseCheck, after the ER held-out firewall.
  - Map ModelCallLog to the dashboard events.
- domain-engineer (optional): config fields for Anthropic effort and structured-output enablement, if they should come from configuration rather than `ModelClientOptions`.

BLOCKED-ON EVIDENCE: A verified Voyage (and Bedrock) price source for the cost ledger. Retrieval and groundedness metrics were not re-measured: this order changed clients, not retrieval or synthesis logic, and the existing smoke evaluation inside the rag tests passed unchanged.

NEXT GATE: Retrieval and groundedness evaluation (rag-engineer gate), plus the code-reviewer P13B-B9 review of B5, then the human Part B gate. The live smoke checks of every item above are for Phase 14 under a human cost approval.
