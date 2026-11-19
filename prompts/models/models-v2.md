# models-v2

Owner: rag-engineer (P13B-B5; professor approval 2026-11-17, condition 5; this version: P13B-B5-REPAIR-01, review round 5 findings P13B-R5-03 to -06 and -08 to -11). The models the runtime may call, how each request is formed, the retry bounds, the price table of the cost ledger, and how answers record the client. `PromptFilesSpec` checks that the constants quoted here equal the code (`modules/rag/src/main/scala/org/scholarchain/rag/clients/`). A change of any value is a new file with a new version. `models-v1.md` is kept unchanged as history.

Changes from `models-v1`: the retry rule `model-retry/2` (retry-after across layers, at most one timeout retry, the worst-case request count); the price table `model-price-table/2` (voyage-4-lite priced, cache creation at a stated upper bound) and the call log `model-call-log-v2`; the cost-ledger statement; the client descriptor in the audit (`rag-query-audit-v2`); the stub identity; package-private client constructors; the embedding worker's batch isolation and concurrency limit.

**Nothing on this page has been verified against a live endpoint.** Every client is tested offline only, against local stubs on 127.0.0.1. The API facts come from the orchestrator's reference reads on 2026-11-17 and 2026-11-18, quoted in work orders P13B-B5 and P13B-B5-REPAIR-01. They were not fetched by the client author.

## Models

| Use | Provider (`models.llmProvider` / `models.embeddingProvider`) | Model ID (configuration) | Client |
|---|---|---|---|
| Query planning, answer synthesis, ER adjudication | `anthropic` | `claude-haiku-5-5` (`models.anthropic.modelId`; exact string, no date suffix) | `AnthropicLanguageModel` |
| Same, alternative | `bedrock` | `models.bedrock.inferenceProfileId`, else `models.bedrock.modelId` (configuration only, no default; for example `anthropic.claude-haiku-5-5`) | `BedrockLanguageModel` |
| Same, offline | `local` (default) | `LocalLanguageModel.ModelId` (deterministic rules, no call; it does not adjudicate) | `LocalLanguageModel` |
| Document and query embeddings | `voyage` | `voyage-4-lite` (`models.voyage.modelId` = `models.embeddingModel`), 256 dimensions, cosine | `VoyageEmbedder` |
| Same, offline | `local` (default) | `local.scholarchain-feature-hash-v1` at `s3Vectors.dimension` (never sized from `models.embeddingDimension`) | `LocalHashEmbedder` |

The provider switch is `ModelClients.build`. It reads the Anthropic key only from `secrets.anthropicApiKeySecretId` and the Voyage key only from `secrets.voyageApiKeySecretId`, each once per process, through `SecretReader`. It never reads `secrets.modelEndpointSecretId`. Bedrock uses the task role and needs no key.

Only `ModelClients` builds a client: `AnthropicLanguageModel.create`, `VoyageEmbedder.create` and `BedrockLanguageModel.create` are `private[clients]` (review P13B-R5-11), so code outside `org.scholarchain.rag.clients` cannot skip the `ClientAccess` rule below.

## Anthropic Messages API (`anthropic`)

- `POST {models.anthropic.baseUrl}/v1/messages`. Headers: `x-api-key`, `anthropic-version: 2026-10-21`, `content-type: application/json`. The `request-id` response header is logged.
- Body: `model`, `max_tokens`, `system`, one user turn in `messages`, and `output_config`. Nothing else is sent: no `temperature`, no `top_p`, no `top_k`, no `fallbacks`, no tools, no stop sequences and no `cache_control`.
- `output_config.effort`: `low` by default (`ModelClientOptions.effort`; one of `low`, `medium`, `high`, `xhigh`, `max`). Haiku 5.5 thinks adaptively, and `low` keeps the thinking short and cheap.
- Structured output: off by default (`ModelClientOptions.structuredOutputs = false`). The JSON then comes from the strict prompt plus rag's validation and its bounded repair retries (`StructuredCall`). When it is turned on, `output_config.format` is `{"type":"json_schema","schema":...}`, holding the output schema without `$schema`, `$id`, `title` or `x-*` keys. Which JSON-schema keywords the live feature accepts is NOT verified. If it refuses one, the call returns 400 and fails as `MODEL_REFUSED`; turn the option off.
- `max_tokens` is the smaller of the request's own budget and `models.maxOutputTokens` (default 1024). The request budgets are planner 1000, synthesis 16000 and adjudication 2048. Thinking tokens count against `max_tokens`. With the default cap of 1024, a large synthesis output is truncated (`TRUNCATED`), so a deployment that synthesises live must raise `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS` together with `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS` (review P13B-R5-01). See "Deployed token cap and timeout" below.
- Only the `text` blocks of `content` are read; `thinking` blocks are skipped. When the whole text is one fenced code block, the fence is removed. Nothing else is changed: rag validates the JSON.
- Stop reasons: `end_turn` is a success. `max_tokens` is a truncation error. `refusal` (HTTP 200, with `stop_details.category`) is a refusal and is not retried. `tool_use`, `pause_turn`, `stop_sequence` and any other value are unexpected stops. Every non-success stop is `ModelError.Refused`.
- Usage: the input count is `input_tokens` + `cache_creation_input_tokens` + `cache_read_input_tokens`, plus `output_tokens`, with `TokenCountSource.MODEL`.
- Timeout: `models.requestTimeoutMs` (default 30000) per HTTP request. The connect timeout is the smaller of 5 s and that value.

## Voyage embeddings (`voyage`)

- `POST {models.voyage.baseUrl}/v1/embeddings`. Header: `Authorization: Bearer <key>`.
- Body: `{"input":[...],"model":"voyage-4-lite","input_type":"document"|"query","output_dimension":256,"truncation":false}`. `output_dtype` is left at its default, `float`.
- `input_type` is `document` for indexing (the loader and the embedding worker) and `query` for retrieval.
- `output_dimension` is `models.embeddingDimension` (default 256). The client refuses at start any value other than 256, 512, 1024 or 2048, and any value other than `s3Vectors.dimension`.
- Batching: at most 1000 inputs per request. A request also holds at most 1000000 bytes of UTF-8 input text, a conservative stand-in for the 1M-token limit, because no tokenizer is available here. No single text is ever split.
- Response checks: vectors are ordered by `index`, and every index from 0 to n-1 must appear exactly once. Every vector must have exactly the configured dimension, with finite values, not all zero. Each vector is scaled to unit length, which leaves the cosine distance unchanged. A response that breaks any check is refused (`EmbedError.Unavailable`).
- Usage: `usage.total_tokens` is logged as `inputTokens`, with `TokenCountSource.MODEL`.

## Bedrock (`bedrock`)

- The synchronous `BedrockRuntimeClient` on an explicit `UrlConnectionHttpClient`, using the `Converse` operation. No async client and no streaming.
- Region: `application.region`. Endpoint override: `awsEndpoints.bedrockRuntime` (tests only; deployments leave it unset). The credentials are the default chain (the task role) in a deployment.
- Request: `modelId` is the invocation ID, plus `system`, one user message and `inferenceConfig.maxTokens` (the same cap rule as Anthropic). No temperature and no top-p.
- Stop reasons: `end_turn` is a success. `max_tokens` is a truncation error. `guardrail_intervened` and `content_filtered` are refusals. Every other value is an unexpected stop.
- SDK retries are OFF (`AwsRetryStrategy.doNotRetry`). The client applies the retry rule below itself. `ServiceQuotaExceededException` is never retried. Bedrock quotas are 0 in the course account, so this client has never answered a live request.

## Turns and repair hint (`model-turns/1`, `repair-hint-v1`)

Every request has the versioned system prompt and exactly one user turn, and the conversation ends with that user turn (no assistant prefill). The user turn's first text block is `ModelRequest.inputJson`, verbatim. On a retry after malformed output, a second text block is sent:

```text
The previous output was rejected with these violation codes: @@CODES@@. Return one corrected JSON object of the format @@FORMAT@@ and nothing else.
```

`@@CODES@@` is replaced by the violation codes only, never the previous output's text. `@@FORMAT@@` is replaced by the output format ID.

## Base URL rule (`base-url-join/1`)

The base URL must be an `https://` URL, or `http://localhost` / `http://127.0.0.1` for tests. It may have a port and a path, but no user information, query, fragment or trailing `/`. If the base URL's path already ends with `/v1`, only `/messages` or `/embeddings` is appended; otherwise `/v1/messages` or `/v1/embeddings` is appended. For example, `https://proxy.example/v1` gives `https://proxy.example/v1/messages`, never `/v1/v1/messages`.

## Retry rule (`model-retry/2`; idempotent requests only)

Every request these clients send is idempotent: a Messages, Embeddings or Converse call changes no state on the provider side. A repeat may still cost tokens, and every attempt is logged.

- At most `models.maxRetries` retries (default 2) after the first attempt.
- Anthropic retries connection failures and HTTP 408, 409, 429, 500, 502, 503, 504 and 529. It does not retry 400, 401, 403, 404, 413 or any other status.
- Voyage retries connection failures, 429 and 5xx. A 400 is invalid input; every other status means unavailable.
- Bedrock retries client failures and HTTP 408, 429, 500, 502, 503 and 504.
- Waits: a `retry-after` value of at most 20000 ms (whole or decimal seconds) is honoured. A larger value ends the retries. Otherwise the wait is 500 ms × 2^(retry-1), capped at 8000 ms, with no jitter.
- After the last retry the call fails as retryable (`Transient`). `StructuredCall` may then try again, up to `RagLimits.maxModelAttempts` (3), except in the two cases below.
- Across layers (review P13B-R5-04): when the retries end on an answer whose `retry-after` the client did not wait out (above the 20000 ms bound, or the retries ran out), the language-model clients return `Transient` with `reattempt = false`, and `StructuredCall` stops at once with `MODEL_TRANSIENT` (still retryable: a later call may succeed). A 429 with `retry-after: 60` therefore makes exactly 1 request per structured call, not 3 within milliseconds.
- Timeouts (Anthropic Messages): a `TIMEOUT` (no response within `models.requestTimeoutMs`) is retried at most once per call (`AnthropicLanguageModel.MaxTimeoutRetries` = 1), because a request that timed out on the client side may still finish, and be billed, on the server. A call whose HTTP chain had a timed-out request ends as `Transient` with `reattempt = false`, so `StructuredCall` sends no further attempt.
- Worst case per structured call: at most `maxModelAttempts` × (1 + `models.maxRetries`) HTTP requests, 3 × 3 = 9 with the defaults (reached only when every attempt but the last returns malformed output after retryable statuses with no `retry-after`, or every chain ends on such statuses). Of these, at most `maxModelAttempts` + 1 = 4 timed out (each attempt that continues the call had at most one timeout, and the last at most two). After a `retry-after` the client did not wait out, no further request is sent. For the cost, see the call log below: every one of these requests has its own log record.

## Deployed token cap and timeout (review P13B-R5-01; PENDING the Part B human gate)

| Setting | Configuration default (unchanged) | Deployed value on the services and entity-resolution tasks only |
|---|---|---|
| `models.maxOutputTokens` (`SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`) | 1024 | 16000 |
| `models.requestTimeoutMs` (`SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS`) | 30000 | 120000 |

- The deployed values are set by infra-engineer (work order P13B-B7-FOLLOW-01) through the per-task Terraform map, on the services and entity-resolution tasks only. They are a pending human gate decision (Part B gate). No other task, and no test, uses them. rag's configuration defaults stay 1024 and 30000; rag does not change them.
- The request-count bounds of the retry rule below hold at the deployed values unchanged: they depend only on `maxModelAttempts` (3) and `models.maxRetries` (2), not on the token cap or the timeout. At most 9 HTTP requests per structured call, of which at most 4 timed out, and none after a `retry-after` the client did not wait out.
- The cost bound at the deployed values, from `model-price-table/2` (a calculation, not a measurement): one Haiku request costs at most input tokens × $0.10/M + 16000 × $0.50/M = input × $0.10/M + $0.008, for a prompt of at most 100K tokens (above 100K tokens every token is priced at $0.50 / $2.50 per million). With a 20000-token prompt that is $0.010 per request, so at most 9 × $0.010 = $0.090 per structured call. A request that timed out may still be billed; it is counted among the 9.
- Wall time at the deployed values: each request may take up to 120 s, so a structured call may take up to 9 × 120 s plus its waits (backoff of at most 500 + 1000 ms per attempt, or `retry-after` waits of at most 20 s each). rag does not bound that total time; a caller-side deadline is service-engineer's (not verified here).

## Price table (`model-price-table/2`)

| Provider | Model | Input USD / M tokens | Output USD / M tokens | Above 100K prompt tokens (input / output) | Cache reads | Cache creation | Source | Read on |
|---|---|---|---|---|---|---|---|---|
| anthropic | claude-haiku-5-5 | 0.10 | 0.50 | 0.50 / 2.50 | 0.1x input | 2x input (upper bound) | Claude API reference bundled with Claude Code (orchestrator read, work order P13B-B5) | 2026-11-17 |
| voyage | voyage-4-lite | 0.02 | none (embeddings) | no tier | none | none | https://docs.voyageai.com/docs/pricing (orchestrator web-fetch read, page updatedAt 2026-09-29, work order P13B-B5-REPAIR-01) | 2026-11-18 |

- Cache creation: counted at 2x the input rate, the documented 1-hour cache-write multiplier for Claude Haiku 5.5 in the Claude API reference the orchestrator read on 2026-11-17 (quoted in work order P13B-B5-REPAIR-01). It is the higher cache-write multiplier, so the estimate is an upper bound. `model-price-table/1` used an unsourced 1.0x. The clients send no `cache_control`, so the count is expected to be 0.
- Voyage free tier: the pricing page notes 200 million free tokens per account and that free credits do not apply to the Batch API. The estimate does NOT subtract the free tier: it is the list price, so the ledger is an upper bound.
- Bedrock: every Bedrock model stays unpriced (`estimatedCostUsd: null`). Bedrock is unused, and its quotas are 0 in the course account. A Bedrock price would need a verified source and a new version of this page and of `PriceTable`.

## Cost ledger (review P13B-R5-05)

The $25 cost ledger is built from the call log's `estimatedCostUsd` (`model-call-log-v2`; one record per provider HTTP request, failed and retried requests included), never from the query audit. The audit's token counts are per structured-call attempt: a failed attempt records the estimated input and 0 output tokens (a truncated call is billed its full `max_tokens` output), and HTTP retries inside one attempt are not visible there. So audit token counts are not billed tokens.

## Call log (`model-call-log-v2`)

One JSON record is written per provider HTTP request (schema `prompts/schemas/model-call-log-v2.schema.json`). It has these fields: `schemaVersion`, `event` (`model_call`), `provider`, `modelId`, `task`, `promptId`, `requestId`, `attempt`, `httpAttempt`, `inputCount`, `inputTokens`, `outputTokens`, `cacheCreationInputTokens`, `cacheReadInputTokens`, `tokenSource`, `latencyMs`, `outcome`, `httpStatus`, `stopReason`, `estimatedCostUsd` and `priceTableVersion` (`model-price-table/2`). A record never holds the API key, a header other than the request ID, the prompt, the input text or the answer text. `model-call-log-v1` (the same fields with `model-price-table/1`) was never emitted outside tests and is frozen.

## Client descriptor in the audit (`rag-client-descriptor/1`, `rag-query-audit-v2`)

Some client choices change answers but are not configuration fields, so the configuration digest does not cover them (review P13B-R5-03). A live language model reports them as a `ClientDescriptor`: `provider`, `apiVersion` (the `anthropic-version` header), `effort`, `structuredOutputs`, `turnsRule` (`model-turns/1`), `repairHintVersion` (`repair-hint-v1`), `baseUrlRule` (`base-url-join/1`, when a base URL is joined), and `embeddingProvider` and `embeddingModel` when the embedding provider is not local.

- A query answered by a live client is audited as `rag-query-audit-v2`: the `rag-query-audit-v1` fields plus `client`. Its `schemaVersions` names `rag-query-audit-v2` instead of `rag-query-audit-v1`.
- The descriptor also enters the query run ID: the run ID's digest input is `sha256` of the configuration digest and the descriptor's canonical JSON. So two answers made with effort `low` and `high`, or with structured outputs on and off, get different run IDs, and the answer's provenance (which carries only the run ID) tells them apart.
- With the local model there is no descriptor: the audit is `rag-query-audit-v1`, byte for byte as before (it has no `client` key), and the run ID is unchanged.
- A descriptor that breaks the token rule (every text 1 to 128 of `[A-Za-z0-9._:/-]`), or a client that throws, is recorded as the fixed `invalid` descriptor, so no client text reaches the audit.

## Embedding worker (`rag-embedding-worker/2`)

- Batch isolation (review P13B-R5-08): when Voyage refuses a batch as invalid input (HTTP 400, `EmbedError.InvalidInput`), the worker embeds each text of the batch alone, one request per text. Only the refused messages stay on the queue (`embedRefused`), and their healthy batchmates are written and deleted, so they are not received, embedded and billed again.
- Concurrency (review P13B-R5-09): the look-up of a key and its write are NOT atomic, because S3 Vectors has no conditional put. With `concurrency` above 1, or with two worker tasks, two jobs for the same key with different texts can both find the key not stored, and the later write wins. The course runs ONE worker task at `concurrency` 1. `stoppedBy` keeps the most severe stop reason of all loops.

## Test guard

`ModelClients.build` with `ClientAccess.Stub(identity)` requires a local stub URL for every selected live provider (`models.anthropic.baseUrl`, `models.voyage.baseUrl`, `awsEndpoints.bedrockRuntime`). `ClientAccess.Deployed` is refused while a test framework is on the classpath, and also refuses any plain-http base URL or endpoint. So the default configuration (`https://api.anthropic.com`, `https://api.voyageai.com`) cannot build a live client in a test.

The stub identity is rag's own `StubIdentity` (review P13B-R5-10): a key ID of `AKIDSTUB` plus 12 of `[A-Z0-9]` (`StubIdentity.Default` is `AKIDSTUBFAKE00000000`). `ModelClients` builds the static AWS provider from it itself, so `ClientAccess` carries no SDK type and stub mode can never use the default credentials chain.
