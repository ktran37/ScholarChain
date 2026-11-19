STATUS: PARTIAL

The core work is complete and all 977 core tests pass. The full `sbt check` exits 1 on a single services golden-file test (`ContractExamplesSpec`). That test pins a query `runId`, and the runId changes because rag hashes the whole serialized configuration. The golden files belong to service-engineer, so I did not edit them.

OWNER: domain-engineer

WORK ORDER: P13B-B3. Add configuration-contract fields to `modules/core` for the live clients, all additive and backwards compatible, with module tests:
- separate Anthropic and Voyage secret IDs;
- a model/provider switch, with Claude Haiku 5.5, voyage-4-lite at 256 dims, and Bedrock IDs as configuration only;
- timeouts, retries and API base URLs;
- embedding queue and DLQ URLs;
- QueryJob and IdempotencyKey table names;
- endpoint overrides for tests.
$0, no network, no new library, `modules/core/**` only.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/LiveClientConfigSpec.scala (44 tests)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala
  - new: `AnthropicModelConfig`, `VoyageModelConfig`, `BedrockModelConfig`, `QueuesConfig`, `AwsEndpointsConfig`
  - extended: `ModelsConfig`, `SecretsConfig`, `DynamoDbConfig`, `ScholarChainConfig`
- /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala (25 new optional `FieldSpec`s)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidator.scala
  - new rules
  - new public `ConfigValidator.endpointUrlAllowed(url): Boolean`
- /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/main/scala/org/scholarchain/core/config/ConfigResolver.scala
  - `withoutNulls` before decode: a remaining `null` means unset, so the typed default applies
- Test files (updated for the new wire shape):
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/ConfigFixtures.scala (`fullSample` and `fullSampleJson` now set every new field; `p13bAddedForSample`)
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/ConfigResolverSpec.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/ApiTokenReferenceSpec.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/ConfigSchemaSpec.scala
  - /Users/ktran/Downloads/cs441/ScholarChain/modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala

COMMANDS RUN:
1. `sbt -batch core/compile`: exit 0.
2. `sbt -batch core/test`: exit 0. `[info] Passed: Total 977, Failed 0, Errors 0, Passed 977`
3. Fail-before probe: I temporarily removed the `withoutNulls` call in `ConfigResolver` and ran `sbt -batch core/test`: exit 1. `[error] Failed: Total 977, Failed 3, Errors 0, Passed 974`. All three failures were NullPointerExceptions in `LiveClientConfigSpec`. One of them, "secrets set to null ...", shows that `secrets = null` in a document threw an NPE out of `ConfigResolver.resolve` before this change. The call is restored.
4. `sbt -batch check` (first try): exit 1. `[error] scalafmt: 2 files must be formatted` and `3 files must be formatted` for core. The format hook did not apply.
5. `sbt -batch core/scalafmtAll`: exit 0. `Reformatted 2` and `Reformatted 3` Scala sources.
6. `sbt -batch check`: exit 1, `Total time: 1468 s`. It moved to the background after 180 s; I waited for it to finish. The Bash calls in between only read its output file and checked running processes; I started no second sbt.

TEST RESULTS (step 6, real summary lines, in output order):
```
[info] Passed: Total 977, Failed 0, Errors 0, Passed 977          (core)
[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 209, Failed 0, Errors 0, Passed 209
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 319, Failed 0, Errors 0, Passed 319
[error] Failed: Total 145, Failed 1, Errors 0, Passed 144        (services)
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[error] Failed tests:
[error] 	org.scholarchain.services.ContractExamplesSpec
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[error] (services / Test / test) sbt.TestsFailedException: Tests unsuccessful
```
The scalafmt check and every other module's compile and tests passed in that run.

The failure:
```
ContractExamplesSpec "examples: sync answer, async acknowledgement, job, evidence, explain, graph, errors, probes", query-response-sync.json
-  "runId": "run-639895bdf30bff14b0b154a7fa055e75"
+  "runId": "run-840b3ea831e298c77e84972888aded7a"
```
The only difference is `runId`, which appears 6 times.

Cause, read from the code: `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala:332` sets `configDigest = Hashing.textHash(ScholarPickler.write(config))`, and the query run ID includes it. `ScholarPickler` writes every field, defaults included (`serializeDefaults = true`), so any added config field changes every configuration's digest.

VALIDATION RESULTS:

New fields. All are optional and environment-overridable, none is required with a section, and each scaladoc names its env name, default and reader.

| HOCON path | Env name | Type | Default | Validation | Consumer |
|---|---|---|---|---|---|
| secrets.anthropicApiKeySecretId | SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID | Option[String] | None | secret name or ARN rule; required when llmProvider=anthropic (MISSING_FIELD); differs from apiToken and voyage refs | services, then rag |
| secrets.voyageApiKeySecretId | SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID | Option[String] | None | same rule; required when embeddingProvider=voyage | services, then rag |
| models.llmProvider | SCHOLARCHAIN_MODELS_LLM_PROVIDER | String | local | anthropic, bedrock or local | rag, services |
| models.embeddingProvider | SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER | String | local | voyage or local | rag, services |
| models.embeddingDimension | SCHOLARCHAIN_MODELS_EMBEDDING_DIMENSION | Option[Int] | None (effective 256) | 1..4096; must equal s3Vectors.dimension when set, or when provider=voyage (INCONSISTENT_RECORD) | rag |
| models.maxOutputTokens | SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS | Int | 1024 | 1..64000 | rag |
| models.requestTimeoutMs | SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS | Int | 30000 | 1..600000 | rag |
| models.maxRetries | SCHOLARCHAIN_MODELS_MAX_RETRIES | Int | 2 | 0..10; idempotent requests only (scaladoc) | rag |
| models.anthropic.modelId | SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID | String | claude-haiku-5-5 | no whitespace, ≤2048; provider anthropic requires synthesisModel = verificationModel = this | rag |
| models.anthropic.baseUrl | SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL | String | https://api.anthropic.com | URL rule (below) | rag |
| models.voyage.modelId | SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID | String | voyage-4-lite | no whitespace; provider voyage requires embeddingModel = this | rag |
| models.voyage.baseUrl | SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL | String | https://api.voyageai.com | URL rule | rag |
| models.bedrock.modelId | SCHOLARCHAIN_MODELS_BEDROCK_MODEL_ID | Option[String] | None | no whitespace; required when llmProvider=bedrock | rag |
| models.bedrock.inferenceProfileId | SCHOLARCHAIN_MODELS_BEDROCK_INFERENCE_PROFILE_ID | Option[String] | None | no whitespace; the invocation ID is the profile if set, else modelId, and synthesisModel and verificationModel must equal it | rag |
| dynamoDb.queryJob | SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB | Option[String] | None | table name rule; distinct within the section; not required with the section | services |
| dynamoDb.idempotencyKey | SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY | Option[String] | None | same | services |
| queues.embeddingQueueUrl | SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL | Option[String] | None | SQS URL (`https://sqs.<region>.amazonaws.com[.cn]/<12 digits>/<name>`, the legacy `<region>.queue.` host, or `http://localhost` or `127.0.0.1[:port]/<12 digits>/<name>`) | storage (for the rag worker and its producers) |
| queues.embeddingDlqUrl | SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL | Option[String] | None | same; must differ from the queue URL | storage |
| awsEndpoints.s3 | SCHOLARCHAIN_AWS_ENDPOINTS_S3 | Option[String] | None | URL rule; deployed configs leave it unset | storage |
| awsEndpoints.dynamoDb | SCHOLARCHAIN_AWS_ENDPOINTS_DYNAMO_DB | Option[String] | None | same | storage |
| awsEndpoints.s3Vectors | SCHOLARCHAIN_AWS_ENDPOINTS_S3_VECTORS | Option[String] | None | same | storage |
| awsEndpoints.neptuneData | SCHOLARCHAIN_AWS_ENDPOINTS_NEPTUNE_DATA | Option[String] | None | same | storage |
| awsEndpoints.sqs | SCHOLARCHAIN_AWS_ENDPOINTS_SQS | Option[String] | None | same | storage |
| awsEndpoints.secretsManager | SCHOLARCHAIN_AWS_ENDPOINTS_SECRETS_MANAGER | Option[String] | None | same | storage |
| awsEndpoints.bedrockRuntime | SCHOLARCHAIN_AWS_ENDPOINTS_BEDROCK_RUNTIME | Option[String] | None | same | rag |

URL rule (`ConfigValidator.endpointUrlAllowed`):
- allowed: an `https://<host>` URL, or `http://localhost` / `http://127.0.0.1`, with an optional port (1..65535) and path segments;
- refused: user information, a query, a fragment, whitespace, a trailing `/`, and anything over 2048 characters;
- any other plain-`http` host is refused.

How `modelEndpointSecretId` relates to the two new fields: it stays readable with its old rule, but it is not an alias and not a fallback. In Phase 12 it held the Voyage key for some tasks and the Anthropic key for others, so a fallback could hand one provider the other's key. It is kept for any other instructor-approved endpoint. Bedrock needs no secret.

Queue env names: I used the `SCHOLARCHAIN_QUEUES_*` names. The Phase 12 names `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL` are not read; a test pins this.

Phase 12 table names (read only, `infra/terraform/modules/dynamodb/main.tf` lines 40-47 with `name_prefix = "scholarchain-${var.environment}"` and environment `course`):
- `QueryJob` → `scholarchain-course-query-job`
- `IdempotencyKey` → `scholarchain-course-idempotency-key`

Both have `config_key = null` today.

New accessors:
- `DynamoDbConfig.queryRuntimeByLogicalId` (keys `QueryJob` and `IdempotencyKey`) and `DynamoDbConfig.QueryRuntimeTables`. `Tables`, `LogicalTableIds`, `byFieldName` and `physicalByLogicalId` keep exactly 16 entries, so storage-api's `Tables.all` equality stays true.
- `AwsEndpointsConfig.byFieldName` and `AwsEndpointsConfig.overrides`.
- `ModelsConfig.effectiveEmbeddingDimension` and `BedrockModelConfig.invocationId`.

Backwards compatibility is tested:
- `sampleJson` loads unchanged.
- A Terraform-shaped Phase 12 environment loads through `fromEnvironment` with local providers and defaults.
- An earlier `dynamoDb` section with no runtime tables loads.
- No new field is ever reported as MISSING_FIELD.
- The Spark run-ID inputs (`graph`, `bridge`) encode byte for byte as before.

Env names infra-engineer must set in P13B-B7:
1. `SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID` = the anthropic secret ARN, on every task whose config selects `llmProvider=anthropic` (services, entity-resolution).
2. `SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID` = the voyage secret ARN, on every task whose config selects `embeddingProvider=voyage` (services, embedding, and loader if it embeds).
3. `SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic` and `SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=voyage` where live calls are intended.
4. `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL` and `SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL`, replacing `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL`.
5. `SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB` and `SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY`. Setting `config_key = "queryJob"` and `"idempotencyKey"` in `modules/dynamodb` lets them flow through `config_table_names`.
6. Optional: `SCHOLARCHAIN_MODELS_EMBEDDING_DIMENSION=256`; the default is already 256 and equals `vector_dimension`.

Never set any `SCHOLARCHAIN_AWS_ENDPOINTS_*` in a deployment. Stop relying on `SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID` for Anthropic or Voyage. The course `app_config` already has synthesis and verification = `claude-haiku-5-5` and embedding = `voyage-4-lite`, which matches the defaults and the new consistency rules.

ASSUMPTIONS:
1. One `llmProvider` switch covers synthesis, verification and ER adjudication. Both provider switches default to `local` so that earlier configurations keep their behaviour and no default implies a call.
2. When a provider is selected, the recorded model IDs (`synthesisModel`, `verificationModel`, `embeddingModel`) must equal the IDs actually called. This is my design choice; it is not in the work order.
3. The `embeddingDimension` default of 256 is applied through `effectiveEmbeddingDimension` rather than stored as `Some(256)`, so that earlier configurations with other index dimensions still validate.
4. 64000 output tokens, 600000 ms and 10 retries are contract bounds, not model facts. I did not check Voyage's supported output dimensions; the dimension only has to be in 1..4096 and equal the index.
5. A `null` for any optional value or section now means "unset, use the typed default". For `Option` fields this matches the old behaviour, and it fixes the earlier NPE on `secrets = null`.
6. Chosen section names: `queues` and `awsEndpoints`.

RISKS:
1. Stop hook block, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala modules/core/src/main/scala/org/scholarchain/core/config/ConfigResolver.scala modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidat ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." I did not touch the marker. `sbt check` cannot pass until the services golden files are updated by their owner.
2. Breaking change: every configuration's JSON, and therefore rag's `configDigest` and query run IDs, changes, even when none of the new fields is set. Consuming modules:
   - services: `SecretsConfig` toString and wire shape; `queryRuntimeByLogicalId` should replace `ServiceComposition.DefaultRuntimeTables`; the golden files `query-response-sync.json` and `explain-response.json` (the latter also holds the old runId; the spec stopped at its first failing example).
   - rag: `ModelsConfig` additions; the `configDigest` change; `EmbeddingModels` has no voyage registry entry yet.
   - storage: endpoint overrides and queues. `DynamoDbConfig.byFieldName` is now restricted to the 16 tables; its result for existing callers is unchanged.
   - storage-api: unaffected; its tests pass.
   - entity-resolution, hadoop, spark: unaffected; Spark's digest inputs are unchanged.
   - tests/**: 1284 passed.
   - infra: the env names above.
3. If Terraform puts `llmProvider=anthropic` in the common env, every task (loader and embedding included) must also carry the Anthropic key reference, or config validation refuses to start the task. The same applies to voyage.
4. The scalafmt PostToolUse hook did not format my edits; I ran `core/scalafmtAll` myself.
5. `ConfigLoaderSpec.scala:116` has a non-exhaustive-match warning (ResearcherPairs). I did not edit that line.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER:
- service-engineer: update the `runId` in `modules/services/src/test/resources/contract/query-response-sync.json` (6 occurrences) and `explain-response.json`, from `run-639895bdf30bff14b0b154a7fa055e75` to the value the current code produces (`run-840b3ea831e298c77e84972888aded7a` for the sync example; regenerate both), then rerun `sbt check`.
- Alternative if the orchestrator prefers: rag-engineer changes `RagSettings.configDigest` so that defaulted additions do not move the digest. That is rag's decision, not core's.

BLOCKED-ON EVIDENCE: a passing `sbt check`. The only remaining failure is the service-owned golden-file assertion above.

NEXT GATE: once service-engineer has updated the golden files, a passing `sbt check`, then the contract tests and a code-reviewer verdict on P13B-B3 (code-reviewer was reviewing B1/B2 in parallel), then the human gate.
