# models-v4

Owner: rag-engineer (P13B-B5; professor approval 2026-11-17, condition 5; this version: P13B-B5-REPAIR-04, the ER admission rule of services P13B-B6-REPAIR-03 (review P13B-R11-01, human decision "Fix it now") and the versions after services P13B-B6-REPAIR-04 (review P13B-R12-03), edited in place before this page was first committed; P13B-B5-REPAIR-03, review round 10 finding P13B-R10-01 (b), and the human's ER call timeout decision of 2026-11-18; before it P13B-B5-REPAIR-02, review round 6 findings P13B-R6-03, -04 and -08, and the human's deployed job deadline decision of 2026-11-18). The models the runtime may call, how each request is formed, the retry bounds, the price table of the cost ledger, and how answers record the client. `PromptFilesSpec` checks that the constants quoted here equal the code (`modules/rag/src/main/scala/org/scholarchain/rag/clients/`). A change of any value is a new file with a new version. `models-v1.md`, `models-v2.md` and `models-v3.md` are kept unchanged as history.

Changes from `models-v3`: the entity-resolution bullet of "Time bounds at the deployed values" is replaced (review P13B-R10-01 (b)). `models-v3` said the ER path had no job deadline and gave a 9 × 120 s bound per structured call; services now derives the ER per-call timeout from the model budget (rule `services-er-call-timeout/1`, human decision 2026-11-18; services P13B-B6-REPAIR-02), and the bullet states that rule, its deployed value, the `--max-seconds` minimum and the worst case per 100 counted calls. It also states the admission rule of `services-er-job/3` (a call starts only when one call's timeout plus the 60 s reserve is left; review P13B-R11-01) and the adapter version `services-er-adjudicator/4` with its single-prefix `promptVersion` (review P13B-R12-03). No other fact, and no constant of the code, price, budget, retry bound or configuration default, changed.

Changes from `models-v2` to `models-v3`: a live model (any model ID other than `LocalLanguageModel.ModelId`) that reports no client descriptor is audited with the fixed `invalid` descriptor (review P13B-R6-03); the planner and adjudication output budgets stated next to the deployed cap, with their Phase 14 smoke-test checks (review P13B-R6-04; no budget changed); the Bedrock retry gap (review P13B-R6-08); the per-call and per-query time bounds under the deployed job deadline `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` = 360 s (human decision 2026-11-18; services P13B-B6-REPAIR-01). No constant of the code, price, budget, retry bound or configuration default changed.

Changes from `models-v1` to `models-v2`: the retry rule `model-retry/2` (retry-after across layers, at most one timeout retry, the worst-case request count); the price table `model-price-table/2` (voyage-4-lite priced, cache creation at a stated upper bound) and the call log `model-call-log-v2`; the cost-ledger statement; the client descriptor in the audit (`rag-query-audit-v2`); the stub identity; package-private client constructors; the embedding worker's batch isolation and concurrency limit.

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
- `max_tokens` is the smaller of the request's own budget and `models.maxOutputTokens` (default 1024). The request budgets are planner 1000, synthesis 16000 and adjudication 2048. Thinking tokens count against `max_tokens`. With the default cap of 1024, a large synthesis output is truncated (`TRUNCATED`), so a deployment that synthesises live must raise `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS` together with `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS` (review P13B-R5-01). See "Deployed token cap and timeout" below; the raised cap does not lift the planner (1000) or adjudication (2048) budgets (review P13B-R6-04).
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
- Retry gap, NOT fixed (review P13B-R6-08): the Bedrock client does not yet apply the timeout-retry limit or the `reattempt` marks of the retry rule below. A client failure (`SdkClientException`, timeouts included) is retried up to `models.maxRetries` times like any other retryable failure, with no separate limit for timeouts, and every `Transient` it returns keeps `reattempt = true`, so `StructuredCall` sends its next attempt at once; `retry-after` is not read. Up to 9 timed-out requests per structured call are therefore possible, each of which may be billed. Both rules (at most one timeout retry per call; `reattempt = false` after a timed-out request or a `retry-after` the client did not wait out) must be added to `BedrockLanguageModel`, with tests, before `models.llmProvider = bedrock` is enabled anywhere.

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
- Across layers (review P13B-R5-04): when the retries end on an answer whose `retry-after` the client did not wait out (above the 20000 ms bound, or the retries ran out), the Anthropic client returns `Transient` with `reattempt = false` (not yet Bedrock, see the retry gap above), and `StructuredCall` stops at once with `MODEL_TRANSIENT` (still retryable: a later call may succeed). A 429 with `retry-after: 60` therefore makes exactly 1 request per structured call, not 3 within milliseconds.
- Timeouts (Anthropic Messages; not yet Bedrock, see the retry gap above): a `TIMEOUT` (no response within `models.requestTimeoutMs`) is retried at most once per call (`AnthropicLanguageModel.MaxTimeoutRetries` = 1), because a request that timed out on the client side may still finish, and be billed, on the server. A call whose HTTP chain had a timed-out request ends as `Transient` with `reattempt = false`, so `StructuredCall` sends no further attempt.
- Worst case per structured call: at most `maxModelAttempts` × (1 + `models.maxRetries`) HTTP requests, 3 × 3 = 9 with the defaults (reached only when every attempt but the last returns malformed output after retryable statuses with no `retry-after`, or every chain ends on such statuses). Of these, with Anthropic, at most `maxModelAttempts` + 1 = 4 timed out (with Bedrock all 9 may have timed out, see the retry gap above) (each attempt that continues the call had at most one timeout, and the last at most two). After a `retry-after` the client did not wait out, no further request is sent. For the cost, see the call log below: every one of these requests has its own log record.

## Deployed token cap and timeout (review P13B-R5-01; PENDING the Part B human gate)

| Setting | Configuration default (unchanged) | Deployed value on the services and entity-resolution tasks only |
|---|---|---|
| `models.maxOutputTokens` (`SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`) | 1024 | 16000 |
| `models.requestTimeoutMs` (`SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS`) | 30000 | 120000 |

- The deployed values are set by infra-engineer (work order P13B-B7-FOLLOW-01) through the per-task Terraform map, on the services and entity-resolution tasks only. They are a pending human gate decision (Part B gate). No other task, and no test, uses them. rag's configuration defaults stay 1024 and 30000; rag does not change them.
- The request-count bounds of the retry rule above hold at the deployed values unchanged: they depend only on `maxModelAttempts` (3) and `models.maxRetries` (2), not on the token cap or the timeout. At most 9 HTTP requests per structured call, of which (Anthropic) at most 4 timed out, and none after a `retry-after` the client did not wait out.
- The cost bound at the deployed values, from `model-price-table/2` (a calculation, not a measurement): one Haiku request costs at most input tokens × $0.10/M + 16000 × $0.50/M = input × $0.10/M + $0.008, for a prompt of at most 100K tokens (above 100K tokens every token is priced at $0.50 / $2.50 per million). With a 20000-token prompt that is $0.010 per request, so at most 9 × $0.010 = $0.090 per structured call. A request that timed out may still be billed; it is counted among the 9.
### Output budgets under the deployed cap (review P13B-R6-04; Phase 14 smoke-test checks; no budget changed)

`max_tokens` is min(request budget, `models.maxOutputTokens`). The deployed cap of 16000 lifts the synthesis call only; the planner and adjudication calls keep their own, smaller budgets:

| Call | Request budget (rag constant, unchanged) | Task | Deployed cap | `max_tokens` sent at the deployed cap | `max_tokens` at the default cap 1024 |
|---|---|---|---|---|---|
| Query planning (`PLAN_QUERY`) | 1000 (`RagLimits.plannerOutputTokens`) | services | 16000 | 1000 | 1000 |
| Answer synthesis (`SYNTHESIZE_ANSWER`) | 16000 (`RagLimits.synthesisOutputTokens`) | services | 16000 | 16000 | 1024 |
| ER adjudication (`ADJUDICATE_MATCH`) | 2048 (`AdjudicationRequests.DefaultMaxOutputTokens`) | entity-resolution | 16000 | 2048 | 1024 |

- The deployed cap (16000 on the services and entity-resolution tasks) is itself PENDING the Part B human gate. On the entity-resolution task it changes the request timeout but not adjudication's `max_tokens`.
- Risk, by code reading and NOT verified live: Claude Haiku 5.5 thinks adaptively at `output_config.effort` `low`, and thinking tokens count against `max_tokens`. A planner call at 1000 tokens or an adjudication call at 2048 tokens may therefore stop at `max_tokens` and fail as `TRUNCATED` (`ModelError.Refused`, not retried). A truncated planner call makes the query abstain (`MODEL_REFUSED`); a truncated adjudication call returns no verdict (`MODEL_REFUSED`); how the ER adapter records that pair is service-engineer's and is not checked here.
- Phase 14 smoke-test checks (before any live use counts): (1) one live planner call on a sample question ends `end_turn`, not `max_tokens`, and its `model_call` record's `outputTokens` is well below 1000; (2) one live adjudication call on a sample pair ends `end_turn`, not `max_tokens`, with `outputTokens` well below 2048. If either truncates, the fix is a versioned change of that budget (`RagLimits.plannerOutputTokens`, `AdjudicationRequests.DefaultMaxOutputTokens`) that the human decides, with a new version of this page; rag does not change a budget on its own.

### Time bounds at the deployed values (human decision 2026-11-18, review P13B-R7-01; services P13B-B6-REPAIR-01)

- Each HTTP request: at most `models.requestTimeoutMs` = 120 s (connect timeout 5 s).
- Services query path (by code reading of service-engineer's `DeployedComposition` and `QueryService`, not run here and not run live): in deployed mode a query that is not answered within `operations.synchronousDeadlineMs` is handed off to the asynchronous QueryJob path (202). The job deadline is `min(600 s, max(4 × operations.synchronousDeadlineMs, 3 × models.requestTimeoutMs))` = `min(600 s, max(4 × 15 s, 3 × 120 s))` = 360 s at the Terraform values (90 s at the 30000 ms default timeout). Every model call of the query, every StructuredCall attempt and every HTTP retry inside it, goes through services' `GuardedModel` and ends by the job deadline less a 200 ms margin (`QueryService.ModelDeadlineMarginMs`).
- Per call (services): at most min(125 s, the job time left less the margin); 125 s is `models.requestTimeoutMs` + 5 s. So a structured call's 9 × 120 s of the retry rule can never be reached on this path.
- Per query (services): at most 360 s for all its model calls together. A query makes two structured calls (planner, then synthesis); claim verification is deterministic in rag and sends no model request. Two full 120 s requests and a third of up to 119.8 s fit in one job. The request-count bound (at most 9 HTTP requests per structured call, so 18 per query) and the cost bound above are unchanged; a request cut off at the deadline may still be billed.
- Entity-resolution task (adjudication; by reading service-engineer's `ErCallTimeout` and its P13B-B6-REPAIR-02 report, not run here and not run live; the bound is service-engineer's): the per-call timeout of a live adjudication (`anthropic` or `bedrock`; the local provider keeps the policy's value) is derived from the model budget (human decision 2026-11-18, rule `services-er-call-timeout/1`): `(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000, backoff) + 5000`, the sum taken over each retry, which is 435000 ms at the deployed settings (`models.requestTimeoutMs` 120000 ms, `models.maxRetries` 2): 3 × 130000 + 2 × 20000 + 5000. One counted call is one `LanguageModel.complete` and sends up to 3 HTTP requests of up to 120 s each (the first attempt and `models.maxRetries` retries). The job does not start a new call once it is interrupted (`--max-seconds` passed), or when less than one call's timeout plus the 60 s reserve (435 s + 60 s = 495 s) of job time is left (`services-er-job/3`, review P13B-R11-01; services P13B-B6-REPAIR-03); such a pair fails closed as `LLM_UNAVAILABLE: not started` and is counted in `adjudicationCallsNotStarted`. `--max-seconds` must be at least 495 (one call of 435 s plus a 60 s reserve), or the job exits 2 before any client is built; the default 3600 passes. At exactly `--max-seconds 495` no call starts in practice, because some milliseconds pass before the first call is asked for, so every pair is `LLM_UNAVAILABLE: not started` (service-engineer's reading; the job still ends normally). The `run-batch-task.sh` floor of `--max-minutes 11` appends `--max-seconds` 540 (11 × 60 − 120 s stop margin), which leaves 45 s for reading the input before the first call. Versions: the job is `services-er-job/3` and the adapter is `services-er-adjudicator/4`; the adjudication `promptVersion` is `<prompt id>@sha256:<64 hex>`, with a single `sha256:` prefix (review P13B-R12-03; services P13B-B6-REPAIR-04). Worst case per 100 counted calls: 300 HTTP requests and 614,400 output tokens (2048 each, the adjudication `max_tokens` at the deployed cap), with input tokens on top. A call abandoned at the derived bound may still be billed, and lines written after the run's log closes are dropped.
- Whether a 16000-token synthesis output fits in one 120 s request is NOT measured; it stays part of the Part B gate decision and a Phase 14 smoke-test check.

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
- With the local model there is no descriptor: the audit is `rag-query-audit-v1`, byte for byte as before (it has no `client` key), and the run ID is unchanged. This holds only when the model ID is `LocalLanguageModel.ModelId`, for the local model itself and for a wrapper of it.
- A descriptor that breaks the token rule (every text 1 to 128 of `[A-Za-z0-9._:/-]`), or a client that throws, is recorded as the fixed `invalid` descriptor, so no client text reaches the audit.
- A model whose ID is not `LocalLanguageModel.ModelId` (a null ID, or one that throws, included) and that reports no descriptor is also recorded as the fixed `invalid` descriptor (review P13B-R6-03): the audit is `rag-query-audit-v2` and the `invalid` descriptor enters the run ID. Without this rule, a wrapper of a live client that does not forward `clientDescriptor` (for example a concurrency limiter) would silently give a `rag-query-audit-v1` record with a local-style run ID. A wrapper of a live client must forward `clientDescriptor` to keep the real descriptor.

## Embedding worker (`rag-embedding-worker/2`)

- Batch isolation (review P13B-R5-08): when Voyage refuses a batch as invalid input (HTTP 400, `EmbedError.InvalidInput`), the worker embeds each text of the batch alone, one request per text. Only the refused messages stay on the queue (`embedRefused`), and their healthy batchmates are written and deleted, so they are not received, embedded and billed again.
- Concurrency (review P13B-R5-09): the look-up of a key and its write are NOT atomic, because S3 Vectors has no conditional put. With `concurrency` above 1, or with two worker tasks, two jobs for the same key with different texts can both find the key not stored, and the later write wins. The course runs ONE worker task at `concurrency` 1. `stoppedBy` keeps the most severe stop reason of all loops.

## Test guard

`ModelClients.build` with `ClientAccess.Stub(identity)` requires a local stub URL for every selected live provider (`models.anthropic.baseUrl`, `models.voyage.baseUrl`, `awsEndpoints.bedrockRuntime`). `ClientAccess.Deployed` is refused while a test framework is on the classpath, and also refuses any plain-http base URL or endpoint. So the default configuration (`https://api.anthropic.com`, `https://api.voyageai.com`) cannot build a live client in a test.

The stub identity is rag's own `StubIdentity` (review P13B-R5-10): a key ID of `AKIDSTUB` plus 12 of `[A-Z0-9]` (`StubIdentity.Default` is `AKIDSTUBFAKE00000000`). `ModelClients` builds the static AWS provider from it itself, so `ClientAccess` carries no SDK type and stub mode can never use the default credentials chain.
