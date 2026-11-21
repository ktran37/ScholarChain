package org.scholarchain.core.config

import org.scholarchain.core.{ScholarPickler, TimeWindow}

/** Typed configuration contract (`config-v1`). Every deployment-specific value is a required field
  * with no default: bucket names, endpoints, thresholds, model IDs, the AWS account ID, graph
  * windows, and bridge-algorithm parameters. The only defaults are absent (`None`) values: the
  * secret references, and the storage-load values added by P7-WO-01e (`dynamoDb`,
  * `storage.reportsBucket`, `storage.logsBucket`, `neptune.loaderRoleArn`, `s3Vectors.dimension`,
  * `s3Vectors.distanceMetric`). `None` means "not configured", never a substitute value. Secret
  * fields hold Secrets Manager names or ARNs, never secret values. P13B-B3 added the live-client
  * fields (`ScholarChainConfig`); a few of them have documented non-`None` defaults that are not
  * deployment-specific (provider switches `local`, the Anthropic and Voyage model IDs and public
  * API base URLs, the token cap, timeout and retry limits).
  *
  * Field names are the keys of the configuration documents (README "Configuration" shape, plus
  * `graph`, `bridge`, `secrets`, and `application.awsAccountId`). The README values are examples,
  * not defaults.
  */
final case class ApplicationConfig(environment: String, region: String, awsAccountId: String)

object ApplicationConfig {
  given rw: ScholarPickler.ReadWriter[ApplicationConfig] = ScholarPickler.macroRW
}

/** S3 buckets of the data lake stages.
  *
  * `reportsBucket` and `logsBucket` (optional; added in place to `config-v1` by P7-WO-01e) are the
  * buckets of load reports, rejected-record files, and component logs. `None` means the deployment
  * has no separate bucket for them; where they go then is the consumer's documented choice (the
  * storage loader uses `curatedBucket`). A value follows the same bucket naming rule as the other
  * buckets.
  */
final case class StorageConfig(
    rawBucket: String,
    curatedBucket: String,
    graphBucket: String,
    ragBucket: String,
    reportsBucket: Option[String] = None,
    logsBucket: Option[String] = None
)

object StorageConfig {
  given rw: ScholarPickler.ReadWriter[StorageConfig] = ScholarPickler.macroRW
}

/** Neptune cluster endpoint: a host name only (no scheme, port, or path).
  *
  * `loaderRoleArn` (optional; added in place to `config-v1` by P7-WO-01e) is the ARN of the IAM
  * role the Neptune bulk loader assumes to read the staged files from S3 (the `iamRoleArn`
  * parameter of the loader API). It names a role; it is not a credential, so it lives here and
  * never in the `secrets` section or in Secrets Manager. Only its format is checked:
  * `arn:<partition>:iam::<12-digit account>:role/<optional path/><role name>`. A deployment that
  * runs a bulk load must set it.
  */
final case class NeptuneConfig(
    endpoint: String,
    port: Int,
    queryTimeoutMs: Int,
    loaderRoleArn: Option[String] = None
)

object NeptuneConfig {
  given rw: ScholarPickler.ReadWriter[NeptuneConfig] = ScholarPickler.macroRW
}

/** Physical DynamoDB table names, one per logical table (the `dynamoDb` section; optional as a
  * whole, added in place to `config-v1` by P7-WO-01e).
  *
  * The section is optional, but once a document or an environment variable sets anything in it,
  * every one of the sixteen names is required (`FieldSpec.requiredWithSection`). Each name follows
  * the DynamoDB table naming rule (3 to 255 characters of `A-Za-z0-9_.-`), and the sixteen names
  * are distinct.
  *
  * The logical IDs (`DynamoDbConfig.LogicalTableIds`, the keys of `physicalByLogicalId`) are the
  * five control tables (`RunLedger`, `EntityLinkCache`, `QuerySession`, `EvidenceBundle`,
  * `ArtifactRegistry`) and the eleven Spark loader tables, named by their `load-manifest-v1`
  * DYNAMODB entry names (`researcher-metrics`, ..., `work-topic-links`). They are the IDs storage
  * uses for its table schemas; this contract fixes the spelling.
  *
  * P13B-B3 added two optional names, in place and additively: `queryJob` (logical table `QueryJob`,
  * environment `SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB`) and `idempotencyKey` (logical table
  * `IdempotencyKey`, environment `SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY`), the query runtime
  * tables (`DynamoDbConfig.QueryRuntimeTables`). Default `None`; they are NOT required with the
  * section, so every earlier `dynamoDb` section still loads. Read by `services` (the deployed
  * composition that today uses local default names). They are not in `Tables`, `LogicalTableIds`,
  * `byFieldName`, `byLogicalId` or `physicalByLogicalId`, which keep exactly the sixteen tables;
  * use `queryRuntimeByLogicalId`. A set name follows the same naming rule and must differ from
  * every other name in the section. Setting one of them (in a document or through its environment
  * variable) makes the section present, so the sixteen names are then required.
  *
  * P15-WO-11 added one more optional name the same way: `evidenceLookup` (logical table
  * `EvidenceLookup`, environment `SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP`;
  * `DynamoDbConfig.EvidenceLookupTable`), the shared evidence ID to bundle lookup that the API
  * writes and reads (design `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-
  * lookup.md`; partition key `StableIds.evidenceLookupKey`). Default `None`, NOT required with the
  * section, appended after `idempotencyKey` so every positional constructor call still compiles.
  * Like the query runtime tables it is in none of the sixteen-table views and not in
  * `queryRuntimeByLogicalId`; use `evidenceLookupByLogicalId`. A set name follows the same naming
  * rule and must differ from every other name in the section, and setting it makes the section
  * present.
  */
final case class DynamoDbConfig(
    runLedger: String,
    entityLinkCache: String,
    querySession: String,
    evidenceBundle: String,
    artifactRegistry: String,
    researcherMetrics: String,
    researcherResolution: String,
    researcherUncertainty: String,
    componentMembership: String,
    communityMembership: String,
    bridges: String,
    coreness: String,
    pathEvidence: String,
    edgeSupport: String,
    affiliationEdges: String,
    workTopicLinks: String,
    queryJob: Option[String] = None,
    idempotencyKey: Option[String] = None,
    evidenceLookup: Option[String] = None
) {

  /** Field name (the configuration key under `dynamoDb`) and physical name of the sixteen required
    * tables, in declaration order (`DynamoDbConfig.Tables` order).
    */
  def byFieldName: Vector[(String, String)] = {
    val all = productElementNames.toVector.zip(productIterator.toVector).toMap
    DynamoDbConfig.Tables.map((field, _) => field -> all(field).asInstanceOf[String])
  }

  /** Field name and physical name of the query runtime tables that are set, in
    * `DynamoDbConfig.QueryRuntimeTables` order.
    */
  def queryRuntimeByFieldName: Vector[(String, String)] =
    Vector("queryJob" -> queryJob, "idempotencyKey" -> idempotencyKey).collect {
      case (field, Some(name)) => field -> name
    }

  /** Physical name by logical table ID (`QueryJob`, `IdempotencyKey`) of the query runtime tables
    * that are set; empty when neither is set.
    */
  def queryRuntimeByLogicalId: Map[String, String] = {
    val logical = DynamoDbConfig.QueryRuntimeTables.toMap
    queryRuntimeByFieldName.map((field, name) => logical(field) -> name).toMap
  }

  /** Field name and physical name of the shared evidence lookup table (P15-WO-11), when set. */
  def evidenceLookupByFieldName: Vector[(String, String)] =
    evidenceLookup.toVector.map(DynamoDbConfig.EvidenceLookupTable._1 -> _)

  /** Physical name by logical table ID (`EvidenceLookup`) of the shared evidence lookup table;
    * empty when it is not set.
    */
  def evidenceLookupByLogicalId: Map[String, String] =
    evidenceLookup.map(DynamoDbConfig.EvidenceLookupTable._2 -> _).toMap

  /** Logical table ID and physical name, in `DynamoDbConfig.Tables` order (sixteen entries). */
  def byLogicalId: Vector[(String, String)] = {
    val byField = byFieldName.toMap
    DynamoDbConfig.Tables.map((field, logicalId) => logicalId -> byField(field))
  }

  /** Physical name by logical table ID (sixteen entries). */
  def physicalByLogicalId: Map[String, String] = byLogicalId.toMap
}

object DynamoDbConfig {
  given rw: ScholarPickler.ReadWriter[DynamoDbConfig] = ScholarPickler.macroRW

  /** Configuration key under `dynamoDb` and logical table ID, one row per table. The first five are
    * the control tables; the other eleven are the Spark loader tables, named by their
    * `load-manifest-v1` DYNAMODB entry names.
    */
  val Tables: Vector[(String, String)] = Vector(
    "runLedger" -> "RunLedger",
    "entityLinkCache" -> "EntityLinkCache",
    "querySession" -> "QuerySession",
    "evidenceBundle" -> "EvidenceBundle",
    "artifactRegistry" -> "ArtifactRegistry",
    "researcherMetrics" -> "researcher-metrics",
    "researcherResolution" -> "researcher-resolution",
    "researcherUncertainty" -> "researcher-uncertainty",
    "componentMembership" -> "component-membership",
    "communityMembership" -> "community-membership",
    "bridges" -> "bridges",
    "coreness" -> "coreness",
    "pathEvidence" -> "path-evidence",
    "edgeSupport" -> "edge-support",
    "affiliationEdges" -> "affiliation-edges",
    "workTopicLinks" -> "work-topic-links"
  )

  /** Every logical table ID, in `Tables` order. */
  val LogicalTableIds: Vector[String] = Tables.map(_._2)

  /** The five control tables. */
  val ControlTableIds: Vector[String] = LogicalTableIds.take(5)

  /** The eleven Spark loader tables (the `load-manifest-v1` DYNAMODB entry names). */
  val LoaderTableIds: Vector[String] = LogicalTableIds.drop(5)

  /** Configuration key under `dynamoDb` and logical table ID of the two optional query runtime
    * tables (P13B-B3). The logical IDs are storage-api's `Tables.QueryJob` and
    * `Tables.IdempotencyKey`.
    */
  val QueryRuntimeTables: Vector[(String, String)] = Vector(
    "queryJob" -> "QueryJob",
    "idempotencyKey" -> "IdempotencyKey"
  )

  /** Configuration key under `dynamoDb` and logical table ID of the optional shared evidence lookup
    * table (P15-WO-11). The names are binding: Terraform's `config_key = "evidenceLookup"` for
    * table `EvidenceLookup` (`infra/terraform/modules/dynamodb/main.tf`), and storage-api's schema
    * of the same logical ID.
    */
  val EvidenceLookupTable: (String, String) = "evidenceLookup" -> "EvidenceLookup"
}

/** Names of the S3 Vectors indexes, one per semantic document type. */
final case class S3VectorsIndexes(
    researchers: String,
    communities: String,
    abstracts: String,
    paths: String,
    topicInstitutions: String
)

object S3VectorsIndexes {
  given rw: ScholarPickler.ReadWriter[S3VectorsIndexes] = ScholarPickler.macroRW
}

/** The S3 Vectors bucket and indexes.
  *
  * `dimension` and `distanceMetric` (optional; added in place to `config-v1` by P7-WO-01e) describe
  * every index: the embedding dimension, within 1..4096 (the S3 Vectors limit, page
  * `s3-vectors-limitations.html`), and the distance metric, one of
  * `S3VectorsConfig.SupportedDistanceMetrics`. They are set together or not at all. A deployment
  * that creates or loads indexes must set them.
  */
final case class S3VectorsConfig(
    vectorBucket: String,
    indexes: S3VectorsIndexes,
    dimension: Option[Int] = None,
    distanceMetric: Option[String] = None
)

object S3VectorsConfig {
  given rw: ScholarPickler.ReadWriter[S3VectorsConfig] = ScholarPickler.macroRW

  /** Smallest and largest index dimension S3 Vectors accepts. */
  val MinDimension: Int = 1
  val MaxDimension: Int = 4096

  /** Accepted `distanceMetric` values, as S3 Vectors spells them. Only `cosine`. S3 Vectors itself
    * offers cosine or euclidean, set when an index is created and immutable afterwards (Phase 7
    * service-limits addendum 4, from a documentation search summary of page
    * `s3-vectors-create-index.html`). Accepting `cosine` only is deliberately stricter than the
    * service. Adding `euclidean` is an additive change; re-read that page before adding it.
    */
  val SupportedDistanceMetrics: Vector[String] = Vector("cosine")
}

/** Entity-resolution policy. Thresholds are confidences within [0, 1] with
  * `rejectThreshold <= llmBandMin <= llmBandMax <= acceptThreshold`.
  *
  * `maxEvidencePerDecision` is the largest number of evidence entries one `ResolutionDecision` may
  * carry (at least 1). A larger decision is rejected with `EVIDENCE_LIMIT_EXCEEDED`, never
  * truncated. It is a required field like every other bound, with no built-in default: the
  * documented recommended value is `ResolutionDecision.DefaultMaxEvidence` (64), and the value a
  * deployment uses is applied with `ResolutionDecision.evidenceLimitValidator`.
  */
final case class EntityResolutionConfig(
    policyVersion: String,
    acceptThreshold: Double,
    rejectThreshold: Double,
    llmBandMin: Double,
    llmBandMax: Double,
    maxEvidencePerDecision: Int
)

object EntityResolutionConfig {
  given rw: ScholarPickler.ReadWriter[EntityResolutionConfig] = ScholarPickler.macroRW
}

/** Coauthorship graph policy: the policy version used in coauthor edge IDs and the graph windows
  * the analytics are computed for (at least one; each start year not after its end year).
  */
final case class GraphConfig(policyVersion: String, windows: Vector[TimeWindow])

object GraphConfig {
  given rw: ScholarPickler.ReadWriter[GraphConfig] = ScholarPickler.macroRW
}

/** Bridge-measure parameters. `randomSeed` is within the JSON-safe integer range (+/- 2^53). */
final case class BridgeConfig(
    algorithm: String,
    sampleSize: Int,
    maxIterations: Int,
    randomSeed: Long
)

object BridgeConfig {
  given rw: ScholarPickler.ReadWriter[BridgeConfig] = ScholarPickler.macroRW
}

final case class RetrievalConfig(
    graphLimit: Int,
    vectorLimit: Int,
    contextTokenBudget: Int,
    fusionPolicyVersion: String
)

object RetrievalConfig {
  given rw: ScholarPickler.ReadWriter[RetrievalConfig] = ScholarPickler.macroRW
}

/** Anthropic Messages API settings: the `models.anthropic` section (optional; added in place to
  * `config-v1` by P13B-B3). Read by `rag` (the Anthropic language-model client) and, through rag's
  * `LanguageModel`, by the `services` ER adjudicator adapter. Used only when `models.llmProvider`
  * is `anthropic`.
  *
  * @param modelId
  *   the model ID sent in each request. Environment `SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID`;
  *   default `claude-haiku-5-5` (professor approval 2026-11-17, condition 5). No whitespace, at
  *   most 2048 characters. When the provider is `anthropic`, `models.synthesisModel` and
  *   `models.verificationModel` must equal it, so the recorded model is the called model.
  * @param baseUrl
  *   the API base URL, without a trailing `/`; the client appends the API path. Environment
  *   `SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL`; default `https://api.anthropic.com`. Must be an
  *   `https://` URL, or an `http://localhost` or `http://127.0.0.1` URL so tests can aim the client
  *   at a local stub (`ConfigValidator.endpointUrlAllowed`).
  */
final case class AnthropicModelConfig(
    modelId: String = AnthropicModelConfig.DefaultModelId,
    baseUrl: String = AnthropicModelConfig.DefaultBaseUrl
)

object AnthropicModelConfig {
  given rw: ScholarPickler.ReadWriter[AnthropicModelConfig] = ScholarPickler.macroRW

  val DefaultModelId: String = "claude-haiku-5-5"
  val DefaultBaseUrl: String = "https://api.anthropic.com"
}

/** Voyage AI embeddings API settings: the `models.voyage` section (optional; added in place to
  * `config-v1` by P13B-B3). Read by `rag` (the Voyage embedding client used by the embedding worker
  * and by query embedding in `services`). Used only when `models.embeddingProvider` is `voyage`.
  *
  * @param modelId
  *   the model ID sent in each request. Environment `SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID`; default
  *   `voyage-4-lite`. No whitespace, at most 2048 characters. When the provider is `voyage`,
  *   `models.embeddingModel` (the model ID stored on every vector) must equal it.
  * @param baseUrl
  *   the API base URL, without a trailing `/`. Environment `SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL`;
  *   default `https://api.voyageai.com`. Same URL rule as `AnthropicModelConfig.baseUrl`.
  */
final case class VoyageModelConfig(
    modelId: String = VoyageModelConfig.DefaultModelId,
    baseUrl: String = VoyageModelConfig.DefaultBaseUrl
)

object VoyageModelConfig {
  given rw: ScholarPickler.ReadWriter[VoyageModelConfig] = ScholarPickler.macroRW

  val DefaultModelId: String = "voyage-4-lite"
  val DefaultBaseUrl: String = "https://api.voyageai.com"
}

/** Amazon Bedrock settings: the `models.bedrock` section (optional; added in place to `config-v1`
  * by P13B-B3). Configuration only: neither field has a default, so no value here implies a call.
  * Read by `rag` (the Bedrock language-model client). Used only when `models.llmProvider` is
  * `bedrock`, which then requires `modelId`.
  *
  * @param modelId
  *   the Bedrock model ID. Environment `SCHOLARCHAIN_MODELS_BEDROCK_MODEL_ID`; default `None`. No
  *   whitespace, at most 2048 characters.
  * @param inferenceProfileId
  *   an optional inference-profile ID or ARN. Environment
  *   `SCHOLARCHAIN_MODELS_BEDROCK_INFERENCE_PROFILE_ID`; default `None`. Same character rule.
  */
final case class BedrockModelConfig(
    modelId: Option[String] = None,
    inferenceProfileId: Option[String] = None
) {

  /** The ID a Bedrock invocation names: the inference profile when set, else the model ID. When the
    * provider is `bedrock`, `models.synthesisModel` and `models.verificationModel` must equal it.
    */
  def invocationId: Option[String] = inferenceProfileId.orElse(modelId)
}

object BedrockModelConfig {
  given rw: ScholarPickler.ReadWriter[BedrockModelConfig] = ScholarPickler.macroRW
}

/** Model identifiers and the model-client contract (the `models` section).
  *
  * The first three fields are required, as before: the model IDs recorded with answers, checks and
  * vectors (`embeddingModel` is the ID stored on every vector; rag's embedding registry resolves
  * it).
  *
  * P13B-B3 added, in place and additively (every new field is optional, so every earlier
  * `config-v1` document loads to the same values plus the defaults below):
  *
  *   - `llmProvider`: `anthropic`, `bedrock` or `local` (`ModelsConfig.LlmProviders`); the one
  *     switch for synthesis, verification and ER adjudication. Environment
  *     `SCHOLARCHAIN_MODELS_LLM_PROVIDER`; default `local` (the in-process model; no call). Read by
  *     `rag` and `services`. `anthropic` requires `secrets.anthropicApiKeySecretId`; `bedrock`
  *     requires `models.bedrock.modelId`.
  *   - `embeddingProvider`: `voyage` or `local` (`ModelsConfig.EmbeddingProviders`). Environment
  *     `SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER`; default `local` (the local hash embedder; no
  *     call). Read by `rag` and `services`. `voyage` requires `secrets.voyageApiKeySecretId`.
  *   - `embeddingDimension`: the output dimension requested from the embedding model, within
  *     1..4096. Environment `SCHOLARCHAIN_MODELS_EMBEDDING_DIMENSION`; default `None`, read as
  *     `ModelsConfig.DefaultEmbeddingDimension` (256) by `effectiveEmbeddingDimension`. When it is
  *     set, or when the provider is `voyage`, the effective dimension must equal
  *     `s3Vectors.dimension` whenever that is set. Read by `rag`.
  *   - `maxOutputTokens`: the cap on generated tokens per language-model request, within
  *     1..`MaxOutputTokensLimit` (64000; a contract bound, not a model fact). Environment
  *     `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`; default 1024. Read by `rag`.
  *   - `requestTimeoutMs`: the timeout of one model HTTP request (Anthropic, Voyage, Bedrock),
  *     within 1..`MaxRequestTimeoutMs` (600000). Environment
  *     `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS`; default 30000. Read by `rag`.
  *   - `maxRetries`: retries after the first attempt of one model request, within 0..`MaxRetries`
  *     (10). Retries apply to idempotent requests only: a client retries a request only when
  *     repeating it changes no state on the provider side (it may still cost tokens, and every
  *     attempt is logged for the cost ledger), and never retries a request whose repeat could
  *     change state. Environment `SCHOLARCHAIN_MODELS_MAX_RETRIES`; default 2. Read by `rag`.
  *   - `anthropic`, `voyage`, `bedrock`: the provider sections above.
  *
  * Bedrock IDs are configuration only. Model IDs and URLs are not secrets; API keys live in Secrets
  * Manager and are named by `secrets.anthropicApiKeySecretId` and `secrets.voyageApiKeySecretId`.
  */
final case class ModelsConfig(
    embeddingModel: String,
    synthesisModel: String,
    verificationModel: String,
    llmProvider: String = ModelsConfig.DefaultLlmProvider,
    embeddingProvider: String = ModelsConfig.DefaultEmbeddingProvider,
    embeddingDimension: Option[Int] = None,
    maxOutputTokens: Int = ModelsConfig.DefaultMaxOutputTokens,
    requestTimeoutMs: Int = ModelsConfig.DefaultRequestTimeoutMs,
    maxRetries: Int = ModelsConfig.DefaultMaxRetries,
    anthropic: AnthropicModelConfig = AnthropicModelConfig(),
    voyage: VoyageModelConfig = VoyageModelConfig(),
    bedrock: BedrockModelConfig = BedrockModelConfig()
) {

  /** `embeddingDimension`, or `ModelsConfig.DefaultEmbeddingDimension` (256) when unset. */
  def effectiveEmbeddingDimension: Int =
    embeddingDimension.getOrElse(ModelsConfig.DefaultEmbeddingDimension)
}

object ModelsConfig {
  given rw: ScholarPickler.ReadWriter[ModelsConfig] = ScholarPickler.macroRW

  val Anthropic: String = "anthropic"
  val Bedrock: String = "bedrock"
  val Voyage: String = "voyage"
  val Local: String = "local"

  /** Accepted `llmProvider` values. */
  val LlmProviders: Vector[String] = Vector(Anthropic, Bedrock, Local)

  /** Accepted `embeddingProvider` values. */
  val EmbeddingProviders: Vector[String] = Vector(Voyage, Local)

  val DefaultLlmProvider: String = Local
  val DefaultEmbeddingProvider: String = Local
  val DefaultEmbeddingDimension: Int = 256
  val DefaultMaxOutputTokens: Int = 1024
  val DefaultRequestTimeoutMs: Int = 30000
  val DefaultMaxRetries: Int = 2

  val MaxOutputTokensLimit: Int = 64000
  val MaxRequestTimeoutMs: Int = 600000
  val MaxRetries: Int = 10
}

/** SQS queue URLs: the `queues` section (optional; added in place to `config-v1` by P13B-B3).
  *
  *   - `embeddingQueueUrl`: the embedding job queue. Environment
  *     `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL`; default `None`. Read by `storage` (the SQS
  *     `MessageQueue` adapter), on behalf of the embedding worker (`rag`) and its producers.
  *   - `embeddingDlqUrl`: that queue's dead-letter queue. Environment
  *     `SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL`; default `None`. Read by `storage`.
  *
  * The names follow the `SCHOLARCHAIN_` scheme; the Phase 12 names `EMBEDDING_QUEUE_URL` and
  * `EMBEDDING_DLQ_URL` are not read. A value is an SQS queue URL,
  * `https://sqs.<region>.amazonaws.com[.cn]/<12-digit account>/<queue name>` (or the legacy host
  * `<region>.queue.amazonaws.com`), or for a local stub
  * `http://localhost[:port]/<12-digit account>/<queue name>` (`127.0.0.1` likewise). The queue name
  * is 1 to 80 letters, digits, hyphens or underscores, with an optional `.fifo` suffix. The two
  * URLs must differ when both are set. A worker or producer that needs a URL refuses to start
  * without it.
  */
final case class QueuesConfig(
    embeddingQueueUrl: Option[String] = None,
    embeddingDlqUrl: Option[String] = None
)

object QueuesConfig {
  given rw: ScholarPickler.ReadWriter[QueuesConfig] = ScholarPickler.macroRW
}

/** Per-service AWS SDK endpoint overrides: the `awsEndpoints` section (optional; added in place to
  * `config-v1` by P13B-B3). Every field defaults to `None`, which means "the SDK's regional
  * endpoint". They exist so that tests can aim the SDK clients at a local stub; a deployed
  * configuration leaves every one of them unset.
  *
  * Fields (environment names in parentheses), all read by `storage` except `bedrockRuntime`, which
  * is read by `rag`: `s3` (`SCHOLARCHAIN_AWS_ENDPOINTS_S3`), `dynamoDb`
  * (`SCHOLARCHAIN_AWS_ENDPOINTS_DYNAMO_DB`), `s3Vectors` (`SCHOLARCHAIN_AWS_ENDPOINTS_S3_VECTORS`),
  * `neptuneData` (`SCHOLARCHAIN_AWS_ENDPOINTS_NEPTUNE_DATA`; replaces the URL built from
  * `neptune.endpoint` and `neptune.port`), `sqs` (`SCHOLARCHAIN_AWS_ENDPOINTS_SQS`),
  * `secretsManager` (`SCHOLARCHAIN_AWS_ENDPOINTS_SECRETS_MANAGER`), `bedrockRuntime`
  * (`SCHOLARCHAIN_AWS_ENDPOINTS_BEDROCK_RUNTIME`).
  *
  * A value must be an `http://localhost` or `http://127.0.0.1` URL, or an `https://` URL, with an
  * optional port and path, and no user information, query, fragment or trailing `/`
  * (`ConfigValidator.endpointUrlAllowed`).
  */
final case class AwsEndpointsConfig(
    s3: Option[String] = None,
    dynamoDb: Option[String] = None,
    s3Vectors: Option[String] = None,
    neptuneData: Option[String] = None,
    sqs: Option[String] = None,
    secretsManager: Option[String] = None,
    bedrockRuntime: Option[String] = None
) {

  /** Field name (the configuration key under `awsEndpoints`) and override, in declaration order. */
  def byFieldName: Vector[(String, Option[String])] = Vector(
    "s3" -> s3,
    "dynamoDb" -> dynamoDb,
    "s3Vectors" -> s3Vectors,
    "neptuneData" -> neptuneData,
    "sqs" -> sqs,
    "secretsManager" -> secretsManager,
    "bedrockRuntime" -> bedrockRuntime
  )

  /** Field name and override of the overrides that are set, in declaration order. */
  def overrides: Vector[(String, String)] =
    byFieldName.collect { case (name, Some(url)) => name -> url }
}

object AwsEndpointsConfig {
  given rw: ScholarPickler.ReadWriter[AwsEndpointsConfig] = ScholarPickler.macroRW
}

final case class OperationsConfig(
    synchronousDeadlineMs: Int,
    maxWorkflowRetries: Int,
    maxConcurrentLlmCalls: Int
)

object OperationsConfig {
  given rw: ScholarPickler.ReadWriter[OperationsConfig] = ScholarPickler.macroRW
}

/** References to entries in AWS Secrets Manager: an entry name or an entry ARN, never the stored
  * value. All three are optional, with the typed default `None` ("not configured").
  *
  *   - `modelEndpointSecretId`: the model endpoint credentials.
  *   - `openSearchSecretId`: the optional OpenSearch credentials.
  *   - `apiTokenSecretId` (added in place to `config-v1` by P10-WO-01; environment variable
  *     `SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID`): the entry that holds the REST API bearer token
  *     the services module compares `Authorization: Bearer <token>` against. Core only carries the
  *     reference; reading the entry is the deployed runtime's job. `None` means no reference is
  *     configured; a deployment that serves the authenticated `/v1` routes from Secrets Manager
  *     must set it, and the consumer refuses to start those routes without it (never a substitute
  *     token).
  *
  * Every reference gets the same rule: when set, it is non-empty and is either a name of 1 to 512
  * characters of `A-Za-z0-9/_+=.@-` or a Secrets Manager ARN
  * `arn:<aws partition>:secretsmanager:<region>:<12-digit account>:secret:<name>`. That character
  * set excludes whitespace, `:` outside an ARN, quotes, braces, `%`, `&`, `,` and `;`, so header
  * forms (`Bearer ...`), `key:value` and `key=value&...` pairs, JSON, PEM headers and URLs are
  * rejected. It cannot tell a name from a pasted credential that uses only those characters; it
  * only keeps obviously wrong text out. A reference still names infrastructure (an ARN carries the
  * account ID), so `toString` prints `<set>` or `<unset>` instead of the reference: a logged
  * configuration never shows one. The references stay readable through the fields, and equality is
  * unchanged.
  *
  * P13B-B3 added two references, in place and additively (optional, `None` when absent):
  *
  *   - `anthropicApiKeySecretId` (environment `SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID`):
  *     the entry that holds the Anthropic API key. Required when `models.llmProvider` is
  *     `anthropic`. Read by `services` (through storage's Secrets Manager `SecretReader`) and
  *     handed to rag's Anthropic client.
  *   - `voyageApiKeySecretId` (environment `SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID`): the
  *     entry that holds the Voyage AI API key. Required when `models.embeddingProvider` is
  *     `voyage`. Read the same way, for rag's Voyage client.
  *
  * Relation to `modelEndpointSecretId`: it stays readable and keeps its rule, but it is NOT an
  * alias and NOT a fallback for either new field. A task that selects the Anthropic or Voyage
  * provider reads only `anthropicApiKeySecretId` or `voyageApiKeySecretId`; Bedrock needs no secret
  * (it uses the task role). `modelEndpointSecretId` is kept for an instructor-approved model
  * endpoint other than Anthropic, Voyage or Bedrock, and is deprecated for Anthropic and Voyage
  * use. It is not a fallback because one Phase 12 task environment set it to the Voyage key and
  * another to the Anthropic key, so a fallback could hand one provider the other's key.
  *
  * `apiTokenSecretId`, `anthropicApiKeySecretId` and `voyageApiKeySecretId` must name different
  * entries when set (one key per entry).
  */
final case class SecretsConfig(
    modelEndpointSecretId: Option[String] = None,
    openSearchSecretId: Option[String] = None,
    apiTokenSecretId: Option[String] = None,
    anthropicApiKeySecretId: Option[String] = None,
    voyageApiKeySecretId: Option[String] = None
) {
  override def toString: String = {
    def shown(reference: Option[String]): String = if (reference.isDefined) "<set>" else "<unset>"
    s"SecretsConfig(modelEndpointSecretId=${shown(modelEndpointSecretId)}, " +
      s"openSearchSecretId=${shown(openSearchSecretId)}, " +
      s"apiTokenSecretId=${shown(apiTokenSecretId)}, " +
      s"anthropicApiKeySecretId=${shown(anthropicApiKeySecretId)}, " +
      s"voyageApiKeySecretId=${shown(voyageApiKeySecretId)})"
  }
}

object SecretsConfig {
  given rw: ScholarPickler.ReadWriter[SecretsConfig] = ScholarPickler.macroRW
}

/** The whole configuration. `schemaVersion` is `config-v1`.
  *
  * P7-WO-01e added, in place and additively, the optional `dynamoDb` section,
  * `storage.reportsBucket`, `storage.logsBucket`, `neptune.loaderRoleArn`, `s3Vectors.dimension`
  * and `s3Vectors.distanceMetric`. Every new value is optional, so every `config-v1` document that
  * loaded before still loads, to the same values plus `None` for the new ones. An absent value is
  * "not configured", never a default: the consumer that needs it refuses to run without it.
  * P10-WO-01 added `secrets.apiTokenSecretId` the same way (optional, `None` when absent).
  *
  * P13B-B3 added, the same way, the configuration of the live clients: `secrets`
  * `anthropicApiKeySecretId` and `voyageApiKeySecretId`; in `models` the provider switches, the
  * embedding dimension, the token cap, timeout and retry limits, and the `anthropic`, `voyage` and
  * `bedrock` sections; `dynamoDb.queryJob` and `dynamoDb.idempotencyKey`; the `queues` section; and
  * the `awsEndpoints` section. Unlike the earlier additions, some of these have built-in defaults
  * (documented on each field, for example `models.anthropic.modelId = claude-haiku-5-5`); none is a
  * deployment-specific value, the provider switches default to `local` (no call), and every
  * deployment-specific value (buckets, endpoints, account, secrets, queue URLs, table names,
  * Bedrock IDs) still has no default.
  *
  * P15-WO-11 added `dynamoDb.evidenceLookup` the same way (optional, `None` when absent).
  *
  * A `null` for an optional value or an optional section means "not set": the value then takes its
  * default (`None` for an `Option`).
  */
final case class ScholarChainConfig(
    schemaVersion: String,
    application: ApplicationConfig,
    storage: StorageConfig,
    neptune: NeptuneConfig,
    s3Vectors: S3VectorsConfig,
    entityResolution: EntityResolutionConfig,
    graph: GraphConfig,
    bridge: BridgeConfig,
    retrieval: RetrievalConfig,
    models: ModelsConfig,
    operations: OperationsConfig,
    secrets: SecretsConfig = SecretsConfig(),
    dynamoDb: Option[DynamoDbConfig] = None,
    queues: QueuesConfig = QueuesConfig(),
    awsEndpoints: AwsEndpointsConfig = AwsEndpointsConfig()
)

object ScholarChainConfig {
  given rw: ScholarPickler.ReadWriter[ScholarChainConfig] = ScholarPickler.macroRW
}
