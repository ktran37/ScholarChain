# models-v1

Owner: rag-engineer (P13B-B5; professor approval 2026-11-17, condition 5). The models the runtime may call, how each request is formed, and the price table of the cost ledger. `PromptFilesSpec` checks that the constants quoted here equal the code (`modules/rag/src/main/scala/org/scholarchain/rag/clients/`). A change of any value is a new file with a new version.

**Nothing on this page has been verified against a live endpoint.** Every client is tested offline only, against local stubs on 127.0.0.1. The API facts come from the orchestrator's reference reads on 2026-11-17, quoted in work order P13B-B5. They were not fetched by the client author.

## Models

| Use | Provider (`models.llmProvider` / `models.embeddingProvider`) | Model ID (configuration) | Client |
|---|---|---|---|
| Query planning, answer synthesis, ER adjudication | `anthropic` | `claude-haiku-5-5` (`models.anthropic.modelId`; exact string, no date suffix) | `AnthropicLanguageModel` |
| Same, alternative | `bedrock` | `models.bedrock.inferenceProfileId`, else `models.bedrock.modelId` (configuration only, no default; for example `anthropic.claude-haiku-5-5`) | `BedrockLanguageModel` |
| Same, offline | `local` (default) | `LocalLanguageModel.ModelId` (deterministic rules, no call; it does not adjudicate) | `LocalLanguageModel` |
| Document and query embeddings | `voyage` | `voyage-4-lite` (`models.voyage.modelId` = `models.embeddingModel`), 256 dimensions, cosine | `VoyageEmbedder` |
| Same, offline | `local` (default) | `local.scholarchain-feature-hash-v1` at `s3Vectors.dimension` (never sized from `models.embeddingDimension`) | `LocalHashEmbedder` |

The provider switch is `ModelClients.build`. It reads the Anthropic key only from `secrets.anthropicApiKeySecretId` and the Voyage key only from `secrets.voyageApiKeySecretId`, each once per process, through `SecretReader`. It never reads `secrets.modelEndpointSecretId`. Bedrock uses the task role and needs no key.

## Anthropic Messages API (`anthropic`)

- `POST {models.anthropic.baseUrl}/v1/messages`. Headers: `x-api-key`, `anthropic-version: 2026-10-21`, `content-type: application/json`. The `request-id` response header is logged.
- Body: `model`, `max_tokens`, `system`, one user turn in `messages`, and `output_config`. Nothing else is sent: no `temperature`, no `top_p`, no `top_k`, no `fallbacks`, no tools, no stop sequences and no `cache_control`.
- `output_config.effort`: `low` by default (`ModelClientOptions.effort`; one of `low`, `medium`, `high`, `xhigh`, `max`). Haiku 5.5 thinks adaptively, and `low` keeps the thinking short and cheap.
- Structured output: off by default (`ModelClientOptions.structuredOutputs = false`). The JSON then comes from the strict prompt plus rag's validation and its bounded repair retries (`StructuredCall`). When it is turned on, `output_config.format` is `{"type":"json_schema","schema":...}`, holding the output schema without `$schema`, `$id`, `title` or `x-*` keys. Which JSON-schema keywords the live feature accepts is NOT verified. If it refuses one, the call returns 400 and fails as `MODEL_REFUSED`; turn the option off.
- `max_tokens` is the smaller of the request's own budget and `models.maxOutputTokens` (default 1024). The request budgets are planner 1000, synthesis 16000 and adjudication 2048. Thinking tokens count against `max_tokens`. With the default cap of 1024, a large synthesis output is truncated (`TRUNCATED`), so a deployment that synthesises live should raise `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`.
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
- Region: `application.region`. Endpoint override: `awsEndpoints.bedrockRuntime` (tests only; deployments leave it unset). The credentials are the default chain (the task role).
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

## Retry rule (idempotent requests only)

Every request these clients send is idempotent: a Messages, Embeddings or Converse call changes no state on the provider side. A repeat may still cost tokens, and every attempt is logged.

- At most `models.maxRetries` retries (default 2) after the first attempt.
- Anthropic retries connection failures and HTTP 408, 409, 429, 500, 502, 503, 504 and 529. It does not retry 400, 401, 403, 404, 413 or any other status.
- Voyage retries connection failures, 429 and 5xx. A 400 is invalid input; every other status means unavailable.
- Bedrock retries client failures and HTTP 408, 429, 500, 502, 503 and 504.
- Waits: a `retry-after` value of at most 20000 ms (whole or decimal seconds) is honoured. A larger value ends the retries. Otherwise the wait is 500 ms × 2^(retry-1), capped at 8000 ms, with no jitter.
- After the last retry the call fails as retryable (`Transient`). `StructuredCall` may then try again, up to `RagLimits.maxModelAttempts` (3). So one structured call makes at most 3 × (1 + `models.maxRetries`) HTTP requests: 9 with the defaults.

## Price table (`model-price-table/1`)

| Provider | Model | Input USD / M tokens | Output USD / M tokens | Above 100K prompt tokens (input / output) | Cache reads | Source | Read on |
|---|---|---|---|---|---|---|---|
| anthropic | claude-haiku-5-5 | 0.10 | 0.50 | 0.50 / 2.50 | 0.1x input | Claude API reference bundled with Claude Code (orchestrator read, work order P13B-B5) | 2026-11-17 |

- Cache-creation tokens are priced at 1.0x the input rate. That multiplier is NOT from the source, which gives none. The clients send no `cache_control`, so the count is expected to be 0.
- `voyage-4-lite` and every Bedrock model have NO verified price in this build. Their calls log `estimatedCostUsd: null`; no price is invented. A verified price with its source and date is a new version of this page and of `PriceTable`.

## Call log (`model-call-log-v1`)

One JSON record is written per provider HTTP request (schema `prompts/schemas/model-call-log-v1.schema.json`). It has these fields: `schemaVersion`, `event` (`model_call`), `provider`, `modelId`, `task`, `promptId`, `requestId`, `attempt`, `httpAttempt`, `inputCount`, `inputTokens`, `outputTokens`, `cacheCreationInputTokens`, `cacheReadInputTokens`, `tokenSource`, `latencyMs`, `outcome`, `httpStatus`, `stopReason`, `estimatedCostUsd` and `priceTableVersion`. A record never holds the API key, a header other than the request ID, the prompt, the input text or the answer text.

## Test guard

`ModelClients.build` with `ClientAccess.Stub` requires a local stub URL for every selected live provider (`models.anthropic.baseUrl`, `models.voyage.baseUrl`, `awsEndpoints.bedrockRuntime`). `ClientAccess.Deployed` is refused while a test framework is on the classpath, and also refuses any plain-http base URL or endpoint. So the default configuration (`https://api.anthropic.com`, `https://api.voyageai.com`) cannot build a live client in a test.
