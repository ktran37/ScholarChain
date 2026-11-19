## Verdict: APPROVE WITH CONDITIONS

P13B-B5 does what its work order asks, and none of it needs to be redone. Three things must be settled before the clients are used live:
- **Before any live synthesis or adjudication (Phase 14):** P13B-R5-01. With the default `models.maxOutputTokens` of 1024, live synthesis and probably adjudication will stop at the token limit.
- **Before the B6 review:** P13B-R5-02. The entity-resolution (ER) cache key and manifests would name a different prompt from the one actually sent.
- **Human decision at the Part B gate:** P13B-R5-03. Some client choices that change answers are not in the query provenance.

## What I verified (by reading the code; I ran no tests)

**Anthropic request** (`AnthropicLanguageModel.scala`):
- Path and headers: `/v1/messages` through `BaseUrls.join`; `x-api-key`, `anthropic-version: 2026-10-21`, `content-type` (106-110).
- The body has exactly `model`, `max_tokens`, `system`, `messages` and `output_config` (84-104). There are no sampling fields, no `fallbacks` and no prefill: one user turn, and it is the last turn (`ModelTurns.scala:36`).
- Only `text` blocks are read, so `thinking` blocks are skipped (315-318).
- Every stop reason is handled: `end_turn` succeeds; `max_tokens` is TRUNCATED; `refusal` is REFUSED with its category cleaned; any other value is UNEXPECTED_STOP. All failures are `Refused` and are not retried (181-212).
- Retried: 408, 409, 429, 500, 502, 503, 504, 529 and connection failures. Not retried: 400 and 413 (`Refused`), and 401, 403, 404 and any other status (`Unavailable`) (216-239).
- `retry-after` is honoured up to 20 s; a longer value ends the retries (`Http.scala:136-144`). Each of these cases has a test.

**The API key:**
- It is held as `Redacted` and revealed only into the header.
- Error text is built from fixed words, the status and the `error.type` (matching `[a-z_]`) only, and is scrubbed.
- The request ID is dropped if it holds the key. `toString` hides the key.
- The test echoes the key back in the body, the stop category and `request-id` (AnthropicLanguageModelSpec 284-312).

**Voyage** (`VoyageEmbedder.scala`):
- An unsupported dimension (anything but 256, 512, 1024, 2048) is refused at start (250-254). The factory also refuses a dimension other than `s3Vectors.dimension` (`EmbeddingModels.embedderFor`).
- Results are ordered by `index`, and every index 0..n-1 must appear exactly once (290-295). Dimension, finite values and all-zero vectors are checked.
- Batches split at 1,000 inputs or 1,000,000 bytes (218-232). Using bytes for the 1M-token limit is safe because a token is at least one byte.
- The response `detail` text is never copied into errors.

**Bedrock** (`BedrockLanguageModel.scala`):
- Synchronous `BedrockRuntimeClient` with an explicit `UrlConnectionHttpClient` (321-344); SDK retries are off (`AwsRetryStrategy.doNotRetry`, 334); the profile file is empty.
- The rag retry rule applies; `ServiceQuotaExceeded` is never retried. A throttled call with maxRetries 2 makes exactly 3 requests in the test.

**No test reaches a live endpoint:**
- `ClientAccess.Stub` needs a `127.0.0.1` or `localhost` URL for every live provider (ModelClients 152-161). `Deployed` is refused while MUnit is on the classpath (141-146).
- Every spec I read (Anthropic, Bedrock, ModelClients, AdjudicationRequests, and the setup parts of Voyage and EmbeddingWorker) uses a `LocalStub` on loopback or a dead local port. Bedrock tests use static fake credentials.

**Boundaries and keys:**
- In `build.sbt`, `rag` still depends on `core` and `storageApi` only. No rag file I read imports `org.scholarchain.storage` outside `storage.api`, and nothing names `LiveClients`.
- The AWS SDK types in rag (`AwsCredentialsProvider`, `DefaultCredentialsProvider`) come from the approved `bedrockruntime` dependency (see R5-10).
- R2-05 (a): each key is read once, and `reads(modelEndpointSecretId) == 0` is tested. (c): the base-URL rule `base-url-join/1` is tested. (d): the local embedder is sized from `s3Vectors.dimension`, tested with a 1024 index and `embeddingDimension` 256. R2-07 is done.

**Embedding worker** (`EmbeddingWorker.scala`):
- A message is deleted only after its vector is written (373-374) or found already stored (339). Invalid messages, conflicts, embedding failures and write failures stay on the queue for the dead-letter queue.
- Replay is idempotent on the key `<runId>/<summaryId>`, the same key as the loader (`VectorLoad.scala:140`, HEAD). A stored key with a different text hash or model is a conflict and is never overwritten (sequentially; see R5-09).
- The worker never sends to a queue and never deletes a vector.

**Log record and price table:**
- `model-call-log-v1` has top-level `inputTokens` and `outputTokens`, matching the Phase 12 dashboard query (`observability/main.tf:178`, HEAD). It holds no prompt, answer or key.
- The price table is one constant with its source and date (`ModelCallLog.scala:182-197`). The 1.0x cache-creation multiplier is stated as not coming from the source. Voyage and Bedrock costs are `null`, not invented.

**`RagVersions.clientSchemas`** is kept out of `schemas`. `git log -S` shows `Prompts.all` and `EmbeddingModels.RegistryVersion` are used only by tests, so run IDs and goldens do not move, and services still passes 145 of 145. The new formats are not query-workflow formats, so excluding them hides no schema change. It does leave the client rules out of provenance (R5-03).

**Firewall (condition 3):**
- The prompt and its tests use only placeholder, all-zero and all-one IDs and invented names. The prompt header states the firewall.
- Nothing I read in rag opens a path under `docs/agent-runs`, a split manifest or a label file. `AdjudicationRequests` takes only the rendered prompt string.

**Check log:** `docs/agent-runs/phase-13b/part-b/verification/p13b-b5-sbt-check.txt` lines 2937-2962:
- Every module has Failed 0; rag is 376 of 376.
- `[success] Total time: 1381 s`, completed 4:41:52 AM; VersionLedgerSpec 119 passed; "Recorded passing gate"; exited with code 0.
- The marker is dated 04:41, and every B5 file is dated 04:18 or earlier.

## Findings, most severe first

**P13B-R5-01 MEDIUM (condition before any live synthesis or adjudication). Owner: the human decides; then infra-engineer (task environment) or domain-engineer (the default).**
- **Where:**
  - `max_tokens` = min(request budget, `models.maxOutputTokens`): `AnthropicLanguageModel.scala:92`, `BedrockLanguageModel.scala:100`, `ModelClients.scala:236`.
  - The request budgets: synthesis 16000 (`RagSettings.scala:240`), adjudication 2048 (`AdjudicationRequests.scala:40`).
  - The default 1024 is documented at `prompts/models/models-v1.md:25`.
- **Problem:**
  - The working-tree Terraform sets only the provider switches. A grep of `git diff -- infra/terraform` finds no `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS` or `..._REQUEST_TIMEOUT_MS`.
  - So the services task will call Haiku with `max_tokens` 1024, and thinking counts against it.
  - A large synthesis ends `max_tokens` → `Refused` → `MODEL_REFUSED`, and the query abstains. Adjudication (up to 4,096 characters plus thinking) is at risk too.
  - Raising the cap without raising `requestTimeoutMs` (default 30000) turns slow generations into timeouts. A timeout is retried as a connection error (see R5-04).
- **Fix:**
  - Set the token cap and the timeout together for the services and entity-resolution tasks, sized for synthesis (for example 16000 tokens with a matching timeout), with a cost note.
  - Or have domain-engineer change the default.
  - Either way, record the choice in models-v1 (a new version if a value changes).

**P13B-R5-02 MEDIUM (condition before the B6 review). Owner: service-engineer (B6 adapter). Optionally rag-engineer exposes one constant; test-engineer adds a cross-module test.**
- **Where:**
  - ER `Adjudication.scala` (HEAD): `AdjudicationConfig.disabled` sets `promptVersion = PromptV1.Version` (`adjudication-prompt/1`, line 68).
  - The cache key and manifests use `cfg.promptVersion` and `cfg.modelVersion` (199-206).
  - `AdjudicationRequests.candidateJson` (`AdjudicationRequests.scala:43-58`) keeps only the JSON block and throws away PromptV1's instructions. The system prompt sent is `rag-er-adjudication-prompt-v1`.
- **Problem:**
  - Unless B6 sets them, ER provenance names `adjudication-prompt/1` for verdicts made under a different text.
  - A later `rag-er-adjudication-prompt-v2` would not change the ER cache key, so cached verdicts from the old prompt would be reused.
  - The adjudication path also skips `StructuredCall`, so nothing checks the response `modelId` against the configured one.
- **Fix:** The B6 adapter must:
  - set `promptVersion` to `Prompts.Adjudication.id` plus its sha256;
  - set `modelVersion` to `languageModel.modelId`;
  - refuse a `ModelResponse` whose `modelId` differs from the configured one.
  - Add a test that a change of the rag prompt text changes the ER cache key.

**P13B-R5-03 MEDIUM (human decision at the Part B gate). Owner: rag-engineer (audit descriptor) or domain-engineer (config fields); the human chooses.**
- **Where:** the query run ID hashes only the config (`RagSettings.scala:350`). These live-client inputs are outside it and outside the audit:
  - `effort` and `structuredOutputs`, which are `ModelClientOptions`, not config (`ModelClients.scala:44-49`);
  - the Anthropic API version (`AnthropicLanguageModel.scala:253`);
  - `model-turns/1` and the repair-hint text, which is new model input since B5 (`ModelTurns.scala:24-36`) and is not covered by `promptSha256`.
- **Problem:** two answers made with effort `low` and effort `high`, or with structured outputs on and off, get the same `runId` and the same audit. This breaks CLAUDE.md rule 3, which requires the rule or code version of every transformation.
- **Fix, either one:**
  - When `llmProvider != local`, add a client descriptor to the audit: provider, API version, effort, structuredOutputs, `ModelTurns.RuleVersion`, the repair-hint version, `BaseUrls.RuleVersion`. Local goldens stay unchanged.
  - Or have domain-engineer add config fields for effort and structured outputs, so the digest covers them.

**P13B-R5-04 LOW. Owner: rag-engineer.** Retries multiply, and `retry-after` is not respected across layers.
- **Where:** `LanguageModel.scala:400` (StructuredCall loops on `Transient` immediately, with no wait); `Http.scala:140` (a `retry-after` over 20 s returns `None`); `AnthropicLanguageModel.scala:167-172` (`TIMEOUT` is retried like any connection failure).
- **Problem:**
  - A 429 with `retry-after: 60` makes 1 request, then StructuredCall sends attempts 2 and 3 at once: 3 requests within milliseconds, against the server's instruction.
  - With the defaults (3 attempts, maxRetries 2), the worst case is 9 HTTP requests per structured call.
  - Errors are normally not billed. A request that times out on the client side may still finish and be billed on the server.
- **Cost (my calculation from the table, not measured):**
  - 9 × (20k input × $0.10/M + 1024 output × $0.50/M) ≈ $0.023 per call.
  - About $0.09 with a 16000-token cap.
  - Small against $25, but it is a pure multiplier.
- **Fix:**
  - Mark a retry-after-over-bound `Transient` so StructuredCall does not re-attempt, or carry a not-before delay.
  - Retry `TIMEOUT` on Messages at most once.
  - Document the bound in models-v1.

**P13B-R5-05 LOW. Owner: rag-engineer (documentation); service-engineer (B6 ledger).**
- **Where:** `LanguageModel.scala:389-401`.
- **Problem:**
  - For any `Left` (TRUNCATED, REFUSED, Transient), StructuredCall records the estimated input and 0 output tokens.
  - A truncated call is billed for its full `max_tokens` output, and HTTP retries inside one attempt cannot be seen in the audit.
  - So audit token counts are not billed tokens.
- **Fix:** state in models-v1 that the $25 ledger is built from `model-call-log-v1` `estimatedCostUsd` (one record per HTTP request), never from the audit. Optionally carry usage on `ModelError`.

**P13B-R5-06 LOW. Owner: the human (price source); then rag-engineer (`model-price-table/2`).**
- **Where:** `ModelCallLog.scala:182-197`.
- **Problem:**
  - Voyage and Bedrock calls log `estimatedCostUsd: null`, so the ledger cannot total them. Condition 5 requires them in the $25.
  - `cacheWriteMultiplier = 1.0` has no source. The count is expected to be 0 (no `cache_control` is sent), but if the API ever reports cache-creation tokens, 1.0x would under-estimate.
- **Fix:**
  - Supply a verified voyage-4-lite price with its source and date before live embedding.
  - Or record that Voyage spend is taken from the provider invoice or dashboard.
  - Use a higher, sourced multiplier, or count cache creation at a stated upper bound.

**P13B-R5-07 LOW. Owners: infra-engineer (dashboard) and service-engineer (B6 event mapping).**
- **Where:** `infra/terraform/modules/observability/main.tf:178` (HEAD): `filter ispresent(inputTokens) or ispresent(outputTokens) | stats sum(inputTokens) ... count(*) as calls by bin(1h)`.
- **Problem:**
  - Voyage `total_tokens` and Haiku input tokens are summed together.
  - Every failed HTTP attempt counts as a call.
  - The log's `inputTokens` excludes cache tokens, while `TokenUsage` includes them.
  - Worker records go to whatever log group the worker writes to, and I did not check that `local.lg` covers it.
- **Fix:** `filter event = 'model_call' | stats sum(inputTokens), sum(outputTokens), sum(estimatedCostUsd), count(*) by provider, modelId, outcome`. Confirm the worker's log group is in the query.

**P13B-R5-08 LOW. Owner: rag-engineer.**
- **Where:** `EmbeddingWorker.scala:352-378`.
- **Problem:**
  - One text that Voyage refuses (400 `InvalidInput`) fails the whole batch: `embedFailed += pending.size`.
  - Up to 9 healthy batchmates are re-received, re-embedded (billed) and can reach `maxReceiveCount`, which sends them to the dead-letter queue.
- **Fix:** on `InvalidInput`, embed one message at a time (or split the batch in halves) so only the bad message fails. Add a test.

**P13B-R5-09 LOW. Owner: rag-engineer (documentation).**
- **Where:** `EmbeddingWorker.scala:312-345` (get) and `358-376` (put).
- **Problem:**
  - Look-up then write is not atomic.
  - With `concurrency > 1`, or two worker tasks, two jobs for the same key with different texts in different batches can both see "not stored", and the later write wins.
  - So "a conflict is never overwritten" holds only for sequential handling. `stoppedBy` (175) is also written by several threads, and the last writer wins.
- **Fix:** document the limit (S3 Vectors has no conditional put), or recommend one task at concurrency 1 for the course. Note it in the report contract for B6.

**P13B-R5-10 LOW (the R4-03 question). Owner: rag-engineer; or the human records it as accepted.**
- **Where:** `ModelClients.scala:26-29` and `259-262`.
- **Problem:**
  - `ClientAccess.Stub(credentials: AwsCredentialsProvider)` puts an SDK type in rag's public API, so the B6 services tests will need SDK imports.
  - Stub mode accepts any provider, including `DefaultCredentialsProvider`. The endpoint is local, so no AWS call is made. But such a test would read local AWS credentials and send a SigV4 `Authorization` header with the access key ID to the stub.
  - Today both specs use `StaticCredentialsProvider` with fake values, so this rests on convention, as in R4-03.
- **Fix:** have rag take a stub identity it owns and build the `StaticCredentialsProvider` itself, refusing anything else. Or accept it together with R4-03.

**P13B-R5-11 LOW. Owners: rag-engineer and test-engineer.**
- **Where:** `AnthropicLanguageModel.create` (262), `VoyageEmbedder.create` (237), `BedrockLanguageModel.create` (291).
- **Problem:** these are public and have no test-framework check. "No test can reach a live endpoint" holds only through `ModelClients`. Every current test passes a loopback URL, but a future test calling `create` with the default URL would go live.
- **Fix:**
  - Make the constructors `private[clients]`, or apply the Stub/Deployed rule inside `create`.
  - Add to the R1-02 source-boundary test that no test source passes `https://api.anthropic.com` or `https://api.voyageai.com` except as refused input.

**P13B-R5-12 INFO. Routed to service-engineer (B6).** R2-05 (b) is only partly done in B5.
- `Deployed` refuses plain http, but accepts an `https://` `awsEndpoints.bedrockRuntime` override and any `https://` base URL (`ModelClients.scala:147-151`).
- `EmbeddingWorker.create` accepts a `http://127.0.0.1` queue URL (411-413).
- The deployed composition in B6 must refuse every `awsEndpoints.*` override, any non-default base URL it has not approved, and localhost queue URLs.

**P13B-R5-13 INFO, the answer R4-01 asked for.** The B5 worker calls only `VectorIndex.get` and `putBatch` (`EmbeddingWorker.scala:318, 366`). It never calls `describe`, so it needs `s3vectors:GetVectors` and `PutVectors`. Both are granted to `WriteVectors` in the working-tree embedding-worker and runtime roles. B6 must say again if its `embedding` family adds an index check.

**P13B-R5-14 INFO.** `ModelTask.ADJUDICATE_MATCH` is not in the `rag-query-audit-v1` task enum. This is consistent today because the query workflow never sends it. If audits ever record adjudication, that is a new schema version.

**P13B-R5-15 INFO, outside B5 scope, for the orchestrator.** The `build.sbt` diff changes `services` to `.dependsOn(core, rag, storage, entityResolution)`. The CLAUDE.md module graph says `services -> core, rag`, and a change to that graph needs human review. Please confirm a human-reviewed decision covers it (B2 territory); I did not review it here.

**P13B-R5-16 INFO, process.** The B5 report says its first command used `cd ... && sbt`, which breaks the host rule. It was not blocked, and every later command was plain. No effect on this verdict.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P13B-B9-R5, a read-only review of P13B-B5 (rag-engineer), uncommitted: the Anthropic, Voyage and Bedrock clients, the provider factory, the embedding worker, model-call logging and the price table, and the prompts and schemas, including the ER adjudication prompt (condition 3 firewall).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain -- modules/rag prompts` (exit 0)
- `grep -n -A 30 "R2-05\|R2-07" <round-02 review>` (BLOCKED, see RISKS; read with Read instead)
- `ls -la <phase-13b reviews, part-b/verification, rag clients, worker, client tests>` (exit 0)
- `git diff -- <LanguageModel.scala, LocalLanguageModel.scala, RagSettings.scala, Prompts.scala>` (exit 0)
- `git log -S "EmbeddingModels.RegistryVersion" --oneline --name-only` (exit 0)
- `git log -S "Prompts.all" --oneline --name-only` (exit 0)
- `git diff -- modules/rag/.../EmbeddingModels.scala` (exit 0)
- `git diff -- infra/terraform | grep -n -i "max_output\|..."` (BLOCKED, see RISKS)
- `git diff -- infra/terraform | grep -n -i -e max_output -e MAX_RETRIES -e REQUEST_TIMEOUT -e LLM_PROVIDER -e EMBEDDING_PROVIDER` (exit 0)
- `ls <storage-api schema dir>` (exit 0)
- `git log -S "PromptV1" --oneline --name-only` (exit 0)
- `git show HEAD:<entity-resolution Adjudication.scala> | grep -n -i -e ...` (exit 0)
- `git show HEAD:<entity-resolution Adjudication.scala> | head -200` (exit 0)
- `grep -n -A 12 "R4-03" <round-04 review>` (BLOCKED, see RISKS; read with Read instead)
- `git diff -- <embedding-worker main.tf> <runtime main.tf> | grep -n -i -e "s3vectors:" -e "WriteVectors" -e "sqs:"` (exit 0)
- `git show HEAD:infra/terraform/modules/observability/main.tf | grep -n -i -e ...` (exit 0)
- `.claude/hooks/validate-agent-files.sh --all` (exit 0, VALIDATION PASSED)
- `git status --porcelain -- CLAUDE.md docs/agents.md .claude .mcp.json build.sbt project modules/rag/build.sbt` (exit 0)
- `git diff -- build.sbt | grep -n -i -e ...` (exit 0)
- `git diff -- modules/rag/.../PromptFilesSpec.scala` (exit 0)
- `ls -la <worker test dir> <schema resources> .claude/.last-test-run` (exit 0)
- `git show HEAD:<storage VectorLoad.scala> | grep -n -i -e ...` (exit 0)
- With Read: both work orders (R5 and B5), the B5 report, the professor record, the round-02 review, the round-04 review (lines 1-90), every new or changed B5 main source (Http, Anthropic, Voyage, Bedrock, ModelClients, ModelCallLog, ModelTurns, EmbeddingWorker, EmbeddingJob, AdjudicationRequests, LanguageModel, RagSettings), storage-api VectorIndexes, models-v1.md, er-adjudication-v1.md, the model-call-log-v1 and er-adjudication-response-v1 schemas, ClientStubs, the Anthropic, Bedrock, ModelClients and AdjudicationRequests specs in full, the start of the Voyage and EmbeddingWorker specs, and check-log lines 2800-2879 and 2935-2963.
TEST RESULTS: Not run by me; sbt is outside my allowlist and the work order forbids it while storage-engineer's sbt runs. I read the real output in `docs/agent-runs/phase-13b/part-b/verification/p13b-b5-sbt-check.txt` lines 2937-2962: core 977, 63, 786 (1 skipped), 309, 101, 299, services 145, rag 376, adversarial 1284, all Failed 0; `[success] Total time: 1381 s`, completed 4:41:52 AM; VersionLedgerSpec 119 passed; "Recorded passing gate"; exited with code 0. The JDK in the log is 17.0.20.1.
VALIDATION RESULTS:
- validate-agent-files.sh --all: VALIDATION PASSED.
- No constitutional file is changed in the working tree.
- rag dependsOn is core and storageApi only.
- Every B5 file I listed is dated 04:18 or earlier; the passing marker is dated 04:41.
- The embedding IAM grants cover the worker's calls (GetVectors, PutVectors).
ASSUMPTIONS:
1. The Anthropic, Voyage and Bedrock API facts are as quoted in work order P13B-B5. I did not check them against the providers; nothing was verified live.
2. `B3`'s defaults are maxRetries 2, requestTimeoutMs 30000 and maxOutputTokens 1024, as the B5 models page and report state. I did not re-read ConfigModel.scala.
3. The parts of the Voyage and EmbeddingWorker specs I did not read follow the same loopback-stub pattern as the parts I did read. The B5 report says so, but I did not see it myself.
4. The cost figures in R5-04 are my own calculations from the price table at assumed token counts, not measurements.
5. B6 has not yet decided the ER `AdjudicationConfig.promptVersion` and `modelVersion` (R5-02).
RISKS:
- Blocked, quoted exactly: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This hit `grep -n -A 30 "R2-05\|R2-07" ...` and `git diff -- infra/terraform | grep -n -i "max_output\|..."`. I did not rephrase them to get around the block: I read the review with Read, and reran the Terraform search as a plain `grep -e` pipe with no backslash.
- Blocked, quoted exactly: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -A 12 "R4-03" /Users/ktran/Downloads/cs441/ScholarChain/docs/agent-runs/phase-13b/reviews/part-b-round-04-b4-b7r-b1r-code-reviewer.md". I used Read instead.
- The Grep and Glob tools were not available in this session. The claims that nothing references the split manifest or `LiveClients` therefore rest on reading the files listed above, not on a full search of the untracked files.
- Residual risks: R5-01 (live synthesis truncates with the defaults) and R5-04 (retry multiplication and possible billing of timed-out requests).
MANUAL ACTION REQUIRED:
- The human decides the live `maxOutputTokens` and `requestTimeoutMs` (R5-01) and how effort and structured-output choices enter provenance (R5-03).
- The human supplies a verified voyage-4-lite price with source and date, or states the invoice-based method for the ledger (R5-06).
- Optionally, the human accepts R5-10 together with R4-03.
BLOCKED-ON OWNER: none for this verdict. Routed follow-ups:
- infra-engineer or domain-engineer: R5-01;
- service-engineer: R5-02, R5-05 ledger, R5-07 events, R5-12;
- rag-engineer: R5-03, R5-04, R5-06 (table v2), R5-08, R5-09, R5-10, R5-11;
- infra-engineer: R5-07 dashboard;
- test-engineer: R5-11 boundary test, R5-02 cross-module test.
BLOCKED-ON EVIDENCE: none for this verdict. Before the commit: a fresh `sbt check` of the final combined tree (R2-03 is still open, and storage-engineer's sbt is running now).
NEXT GATE: The orchestrator routes R5-01 to R5-03 (R5-02 before the B6 review), then the Part B human gate. The live smoke checks of every client stay in Phase 14, under a human cost approval.
