# Work order P13B-B3: configuration contract for the live clients (domain-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part B. Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 9-12 (accepted by the human 2026-11-17) and `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` condition 5 (Claude Haiku 5.5 via the Anthropic API for synthesis and ER adjudication; Voyage `voyage-4-lite` for embeddings; Bedrock kept configurable; models and their configuration documented).

$0: no network, no AWS, Anthropic or Voyage call. Territory: `modules/core/**` only. No new library (core keeps upickle and Typesafe Config).

## Context (read only)

- Typed config: `modules/core/src/main/scala/org/scholarchain/core/config/` (`ConfigModel.scala`, `ConfigSchema.scala`, `ConfigLoader.scala`, `ConfigValidator.scala`). Env names follow `ConfigSchema.envName` (`SCHOLARCHAIN_` + path segments in UPPER_SNAKE); Terraform derives the same names (`infra/terraform/envs/course/main.tf` around line 175).
- Today `SecretsConfig` has one model field, `modelEndpointSecretId`; Terraform sets it to the Voyage secret for `loader` and `embedding` and to the Anthropic secret for `entity-resolution` (`infra/terraform/modules/runtime/main.tf` lines 355-367, comment "a second field is a domain-engineer follow-up"). The services task needs both keys (synthesis: Anthropic; query embedding: Voyage).
- The embedding worker reads `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL` (`infra/terraform/modules/embedding-worker/main.tf` lines 286-289), outside the `SCHOLARCHAIN_` scheme.

## Changes (additive; schema version rule as the module already defines it)

1. **Secrets.** Add `anthropicApiKeySecretId: Option[String]` and `voyageApiKeySecretId: Option[String]` to `SecretsConfig`. Keep `modelEndpointSecretId` readable for compatibility; document precisely how it relates to the two new fields (your call: deprecated alias with a stated precedence, or kept for the Bedrock/other-endpoint case), and validate that a deployed configuration that selects the Anthropic provider has an Anthropic key ID and one that selects Voyage embeddings has a Voyage key ID. Secret IDs are identifiers (names or ARNs), never values; nothing in core reads a secret.
2. **Models (decision 12).** Extend `ModelsConfig` (or add a sibling) with: provider switch for synthesis and adjudication (`anthropic` | `bedrock` | `local`), Anthropic model ID (default `claude-haiku-5-5`), Bedrock model ID and optional inference-profile ID (configuration only, no default that implies a call), embedding provider (`voyage` | `local`), Voyage model (default `voyage-4-lite`), embedding dimension (default 256, must equal `S3VectorsConfig.dimension` when both are set), max output tokens, request timeout ms, max retries (retries apply to idempotent requests only; say so in the scaladoc), and the API base URLs (defaults `https://api.anthropic.com` and `https://api.voyageai.com`; overridable so tests can point at a local stub). Validate ranges and enums with clear violations.
3. **Queues and tables.** Add the embedding queue URL and DLQ URL (decide whether core accepts the existing `EMBEDDING_QUEUE_URL` / `EMBEDDING_DLQ_URL` names or a `SCHOLARCHAIN_` path; whichever you choose, state the exact env names so infra-engineer can match them in P13B-B7). Add the QueryJob and IdempotencyKey DynamoDB table names to `DynamoDbConfig` (optional, so existing configs still load). Check the Phase 12 Terraform for the table names it creates and report them; do not edit Terraform.
4. **Endpoint overrides for tests.** Optional per-service endpoint override fields (S3, DynamoDB, S3 Vectors, Neptune data, SQS, Secrets Manager, Bedrock runtime) so storage and rag can aim the SDK clients at a local stub. Validate that an override is an `http://localhost`, `http://127.0.0.1` or `https://` URL; document that deployed configuration leaves them unset.
5. **Docs in code.** Every new field has a scaladoc with its env name, default, and which module reads it.

## Tests

Module tests in `modules/core/src/test/**`: load and validate each new field from HOCON and from env names, defaults, every violation, the dimension-consistency rule, backwards compatibility (an existing Phase 12 config without the new fields still loads). A test that fails before your change and passes after for each behavior.

## Verification and report

`sbt -batch core/test` while you work; one final `sbt -batch check` in the foreground (one sbt at a time). Paste real counts and exit code. Report contract (STATUS ... NEXT GATE), with a table of every new field: HOCON path, env name, type, default, validation, consumer module. List the env names infra-engineer must set (P13B-B7).

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. sbt in the foreground, one at a time. Never set `dangerouslyDisableSandbox`. Bash commands containing "secret", "credentials" or ".key" are blocked by the guard; use Read, Grep and Glob for files with such names, and do not work around the guard.
