package org.scholarchain.core.config

import org.scholarchain.core.{ScholarPickler, TimeWindow}

/** Typed configuration contract (`config-v1`). Every deployment-specific value is a required field
  * with no default: bucket names, endpoints, thresholds, model IDs, the AWS account ID, graph
  * windows, and bridge-algorithm parameters. The only defaults are absent secret references. Secret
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

/** S3 buckets of the data lake stages. */
final case class StorageConfig(
    rawBucket: String,
    curatedBucket: String,
    graphBucket: String,
    ragBucket: String
)

object StorageConfig {
  given rw: ScholarPickler.ReadWriter[StorageConfig] = ScholarPickler.macroRW
}

/** Neptune cluster endpoint: a host name only (no scheme, port, or path). */
final case class NeptuneConfig(endpoint: String, port: Int, queryTimeoutMs: Int)

object NeptuneConfig {
  given rw: ScholarPickler.ReadWriter[NeptuneConfig] = ScholarPickler.macroRW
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

final case class S3VectorsConfig(vectorBucket: String, indexes: S3VectorsIndexes)

object S3VectorsConfig {
  given rw: ScholarPickler.ReadWriter[S3VectorsConfig] = ScholarPickler.macroRW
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
  * value. Both are optional.
  *
  * A reference is a name, not a value, so the accepted character set (`A-Za-z0-9/_+=.@-`, or an
  * ARN) cannot tell a name from a pasted credential; it only keeps obviously wrong text out. A
  * reference still names infrastructure (an ARN carries the account ID), so `toString` prints
  * `<set>` or `<unset>` instead of the reference: a logged configuration never shows one. The
  * references stay readable through the fields, and equality is unchanged.
  */
final case class SecretsConfig(
    modelEndpointSecretId: Option[String] = None,
    openSearchSecretId: Option[String] = None
) {
  override def toString: String = {
    def shown(reference: Option[String]): String = if (reference.isDefined) "<set>" else "<unset>"
    s"SecretsConfig(modelEndpointSecretId=${shown(modelEndpointSecretId)}, " +
      s"openSearchSecretId=${shown(openSearchSecretId)})"
  }
}

object SecretsConfig {
  given rw: ScholarPickler.ReadWriter[SecretsConfig] = ScholarPickler.macroRW
}

/** The whole configuration. `schemaVersion` is `config-v1`. */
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
    secrets: SecretsConfig = SecretsConfig()
)

object ScholarChainConfig {
  given rw: ScholarPickler.ReadWriter[ScholarChainConfig] = ScholarPickler.macroRW
}
