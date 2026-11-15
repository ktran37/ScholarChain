package org.scholarchain.core.config

import org.scholarchain.core.{ScholarPickler, TimeWindow}

/** Typed configuration contract (`config-v1`). Every deployment-specific value is a required field
  * with no default: bucket names, endpoints, thresholds, model IDs, the AWS account ID, graph
  * windows, and bridge-algorithm parameters. The only defaults are absent (`None`) values: the
  * secret references, and the storage-load values added by P7-WO-01e (`dynamoDb`,
  * `storage.reportsBucket`, `storage.logsBucket`, `neptune.loaderRoleArn`, `s3Vectors.dimension`,
  * `s3Vectors.distanceMetric`). `None` means "not configured", never a substitute value. Secret
  * fields hold Secrets Manager names or ARNs, never secret values.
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
    workTopicLinks: String
) {

  /** Field name (the configuration key under `dynamoDb`) and physical name, in declaration order.
    */
  def byFieldName: Vector[(String, String)] =
    productElementNames.toVector.zip(productIterator.toVector.map(_.asInstanceOf[String]))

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

/** Model identifiers (Bedrock model or inference-profile IDs, or an approved endpoint ID). */
final case class ModelsConfig(
    embeddingModel: String,
    synthesisModel: String,
    verificationModel: String
)

object ModelsConfig {
  given rw: ScholarPickler.ReadWriter[ModelsConfig] = ScholarPickler.macroRW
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
  */
final case class SecretsConfig(
    modelEndpointSecretId: Option[String] = None,
    openSearchSecretId: Option[String] = None,
    apiTokenSecretId: Option[String] = None
) {
  override def toString: String = {
    def shown(reference: Option[String]): String = if (reference.isDefined) "<set>" else "<unset>"
    s"SecretsConfig(modelEndpointSecretId=${shown(modelEndpointSecretId)}, " +
      s"openSearchSecretId=${shown(openSearchSecretId)}, " +
      s"apiTokenSecretId=${shown(apiTokenSecretId)})"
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
    dynamoDb: Option[DynamoDbConfig] = None
)

object ScholarChainConfig {
  given rw: ScholarPickler.ReadWriter[ScholarChainConfig] = ScholarPickler.macroRW
}
