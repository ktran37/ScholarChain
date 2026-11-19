# Work order P13B-B5: Anthropic, Voyage and Bedrock clients; embedding worker (rag-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part B. Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 8, 10, 12 (accepted by the human 2026-11-17, verbatim "accept all decisions, implement bedrock client"); `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` condition 5; the `bedrockruntime` and `url-connection-client` records `docs/agent-runs/phase-13b/human-gate-library-awsSdk-{bedrockruntime,url-connection-client}.md` (wired into `rag` by P13B-B2); config fields from P13B-B3 and `SecretReader` / `MessageQueue` from P13B-B4 (read their agent reports under `docs/agent-runs/phase-13b/agent-reports/` for exact names).

**$0: no Anthropic, Voyage, Bedrock or other AWS call of any kind.** Every client is tested against a local HTTP stub on `127.0.0.1` (ephemeral port) via the configured base URL or SDK endpoint override. A test that could reach a real endpoint is a defect.

Territory: `modules/rag/**` and `prompts/**`. `rag` depends on `core` and `storageApi` only (never `storage`). No new library: Anthropic and Voyage use the JDK `java.net.http.HttpClient` (decision 8; this is the human's explicit choice of raw HTTP over an SDK, and an SDK would need its own approval record); JSON with uPickle (the one JSON library).

## API facts (from the orchestrator's reference reads on 2026-11-17; cite them in code comments; do not fetch anything yourself)

Anthropic Messages API (Claude API reference bundled with Claude Code, read 2026-11-17):
- `POST {anthropicBaseUrl}/v1/messages`; headers `x-api-key: <key>`, `anthropic-version: 2026-10-21`, `content-type: application/json`. The response header `request-id` identifies the request; log it.
- Model `claude-haiku-5-5` (exact string, no date suffix). Pricing used for the cost ledger: $0.10 input / $0.50 output per million tokens for prompts of 100K tokens or fewer, $0.50 / $2.50 above; cache reads 0.1x input. Put the price table in configuration or a documented constant with its source and date, not scattered literals.
- On `2026-10-21` any `temperature`, `top_p` or `top_k` returns 400: send none. An assistant prefill (last message from the assistant) returns 400 on Haiku 5.5: end `messages` with a user turn; get JSON with structured outputs (`output_config: {"format": {...}}` with the response JSON schema) or a strict prompt plus validation, not prefill.
- Haiku 5.5 runs adaptive thinking by default; `output_config.effort` (`low` | `medium` | `high` | `xhigh` | `max`, default `medium`) controls depth and cost. Make effort configurable; default `low` for synthesis and adjudication is a reasonable cost choice for a $25 budget (state your default). Response `content` may contain `thinking` blocks before the `text` block: read only `text` blocks.
- `stop_reason`: `end_turn`, `max_tokens`, `refusal`, `tool_use`, `pause_turn`, `stop_sequence`. `refusal` is HTTP 200 with `stop_details.category`; it is a non-retryable model error (no server-side fallback exists for Haiku 5.5; do not send a `fallbacks` field). `max_tokens` is a truncation error, not a success.
- `usage.input_tokens`, `usage.output_tokens`, `usage.cache_creation_input_tokens`, `usage.cache_read_input_tokens` feed `TokenUsage` with `TokenCountSource` set to provider-reported.
- Retryable: connection errors, 408, 409, 429 (honour `retry-after`), 500, 502, 503, 504, 529 (overloaded). Not retryable: 400, 401, 403, 404, 413. Retries only for the idempotent request; bounded by the B3 max-retries field.

Voyage embeddings (https://docs.voyageai.com/reference/embeddings-api, read 2026-11-17):
- `POST {voyageBaseUrl}/v1/embeddings`; header `Authorization: Bearer <key>`; body `{"input": [...], "model": "voyage-4-lite", "input_type": "document" | "query", "output_dimension": 256, "truncation": false}` (`output_dtype` default `float`).
- `voyage-4-lite` supports `output_dimension` 2048, 1024 (default), 512, 256. Limits: at most 1,000 inputs per request and 1M total tokens per request for `voyage-4-lite`.
- Response `{"object": "list", "data": [{"object": "embedding", "embedding": [...], "index": n}], "model": "...", "usage": {"total_tokens": n}}`. Order results by `index`, check every vector has 256 dimensions, and refuse a mismatch.
- Errors: 4XX (body has `detail`), 5XX. Treat 429 and 5XX as retryable.

Bedrock (decision 10): use `bedrockruntime` with `UrlConnectionHttpClient`, region and endpoint override from config. Use the synchronous `BedrockRuntimeClient` with `UrlConnectionHttpClient` set explicitly (review P13B-R1-09: no async HTTP client is on the classpath, so no `BedrockRuntimeAsyncClient`, `ConverseStream` or `InvokeModelWithResponseStream`). Prefer the model-agnostic `Converse` operation; the Bedrock model ID (for example `anthropic.claude-haiku-5-5`) and optional inference-profile ID come from configuration only. Tested offline against the stub only (Bedrock quotas are 0 in the course account). Do not claim it works live.

## Changes

1. **`AnthropicLanguageModel`** implementing `LanguageModel` (`rag/llm/LanguageModel.scala`), mapping to and from `ModelRequest` / `ModelResponse` / `ModelError` (retryable vs not as above), API key obtained once per process through `SecretReader` (storage-api) by the configured secret ID and held in memory only.
2. **`VoyageEmbedder`** implementing the existing `Embedder` contract and selected by `EmbeddingModels.embedderFor` when the B3 provider is `voyage` (keep `LocalHashEmbedder` for `local`); `input_type` `document` for indexing and `query` for retrieval.
3. **`BedrockLanguageModel`** behind the same switch (provider `bedrock`).
4. **Provider switch**: one factory that returns the `LanguageModel` and `Embedder` for the B3 config (`anthropic` | `bedrock` | `local`; `voyage` | `local`), refusing an unknown provider or missing secret ID with a clear error.
5. **Embedding worker program** and the queue contract (Phase 12 follow-up): a library entry (a function or class, not a `main`; service-engineer adds the `main` in P13B-B6) that reads messages through `MessageQueue`, embeds with `VoyageEmbedder`, writes through `VectorIndex`, deletes on success, leaves failures to the queue's redrive (DLQ), bounded batch and concurrency, idempotent by a stable vector key. Write the message JSON schema under `prompts/schemas/` (for example `embedding-job-v1.schema.json`) and match `EMBEDDING_QUEUE_URL` / `EMBEDDING_DLQ_URL` as B3 defines them.
6. **Model-call logging and cost.** Every model and embedding call emits one structured log record (model ID, provider, task, request ID, input and output tokens, token source, latency, outcome, estimated cost in USD from the price table), never the API key, never the full prompt or answer text. Service-engineer turns these into the dashboard log events in B6; agree the record shape by documenting it in your report.
7. **Prompts and configuration documentation (condition 5)** under `prompts/**`: a `models/` page (or similar) listing each model, provider, model ID, request parameters, effort, max tokens, timeouts, retry rule, and the price table with its source and date. Add an ER adjudication prompt and its output schema if the adjudicator needs one (service-engineer wires it in B6). **Firewall (condition 3):** do not read `docs/agent-runs/phase-13b/verification/split-manifest-v7*.json`, the gold-set label files, or any HELD_OUT pair while writing or testing the adjudication prompt; use synthetic examples only, and say so in the prompt file header.

8. **Config consumer rules (review `reviews/part-b-round-02-b3-code-reviewer.md`, P13B-R2-05 and -07).** (a) The Anthropic client takes its key only from `secrets.anthropicApiKeySecretId` and the Voyage client only from `secrets.voyageApiKeySecretId`; a test shows `modelEndpointSecretId` is never read. (c) Define how `baseUrl` joins the API path (a `baseUrl` may carry a path, for example `https://proxy/v1`; the result must never be `/v1/v1/messages`), with tests. (d) The local embedder must not size its vectors from `effectiveEmbeddingDimension` when the provider is `local`. R2-07: the Voyage client refuses at start any `embeddingDimension` other than 256, 512, 1024 or 2048 (the values Voyage documents for `voyage-4-lite`). B3's field names: `models.llmProvider` (`anthropic` | `bedrock` | `local`), `models.embeddingProvider` (`voyage` | `local`), `models.anthropic.{modelId,baseUrl}`, `models.voyage.{modelId,baseUrl}`, `models.bedrock.{modelId,inferenceProfileId}`, `models.{maxOutputTokens,requestTimeoutMs,maxRetries,embeddingDimension}`, `awsEndpoints.bedrockRuntime`, `queues.{embeddingQueueUrl,embeddingDlqUrl}` (full table in `agent-reports/p13b-b3-domain-engineer-report.md`).

9. **B4 interfaces available now** (`agent-reports/p13b-b4-storage-engineer-report.md`): `org.scholarchain.storage.api.SecretReader` (values come back as `Redacted`; only an explicit accessor exposes the string), `org.scholarchain.storage.api.MessageQueue`, and in-memory implementations in `org.scholarchain.storage.api.memory` (`InMemorySecretReader`, `InMemoryMessageQueue`) for your tests. rag depends on `storageApi` only: never on `storage` or its `LiveClients` factory (service-engineer wires those in B6). B4 turned SDK retries off in storage; for the Bedrock client make the same choice explicit (SDK retries off, the B3 `maxRetries` rule applied by you to idempotent requests only) and say so.

## Tests (module tests, offline)

- Stub-server tests for Anthropic: request shape (path, headers, no sampling fields, model, effort, schema), text extraction past thinking blocks, usage mapping, every stop reason, retryable vs not for each status above, `retry-after` honoured within a bound, the key never appears in logs or error text.
- Stub-server tests for Voyage: request shape, ordering by `index`, dimension check, batching at 1,000 inputs, error mapping.
- Bedrock: endpoint-override stub test of the request and response mapping.
- Embedding worker: in-memory `MessageQueue` and `VectorIndex`; success deletes, failure does not, replay is idempotent.
- A guard test that the default config cannot build a live client without an explicit base URL / endpoint override in tests.

## Verification and report

`sbt -batch rag/test` while you work; one final `sbt -batch check` in the foreground (one sbt at a time). Paste real counts and exit codes. Report contract (STATUS ... NEXT GATE), including the log-record shape (item 6), the factory signature service-engineer will call, and a list of everything not verified live.

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. sbt in the foreground, one at a time. Never set `dangerouslyDisableSandbox`. Bash commands containing "secret", "credentials" or ".key" are blocked by the guard: run whole-module test tasks rather than `testOnly` patterns with those words, read such files with Read, and do not work around the guard. No network access beyond the local stubs.
