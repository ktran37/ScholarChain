package org.scholarchain.rag.embedding

import org.scholarchain.core.config.{ModelsConfig, S3VectorsConfig}
import org.scholarchain.storage.api.{DistanceMetric, Embedder}

/** How an embedding model's vectors are normalized. */
enum Normalization {

  /** Unit L2 length (cosine distance equals 1 minus the dot product). */
  case L2_UNIT
}

/** One entry of the embedding model registry.
  *
  * @param modelId
  *   the exact model ID stored on every vector (`embeddingModel` metadata) and equal to `config-v1`
  *   `models.embeddingModel`
  * @param provider
  *   `bedrock` for an Amazon Bedrock model, `local` for the deterministic in-process embedder
  * @param dimension
  *   the vector length; equal to `config-v1` `s3Vectors.dimension`
  * @param metric
  *   the index distance metric the vectors are made for; equal to `s3Vectors.distanceMetric`
  * @param version
  *   the registry entry version: any change of model, dimension, metric, normalization or local
  *   feature formula is a new version
  * @param maxInputChars
  *   the longest text this build sends to the model, in UTF-16 characters
  * @param implemented
  *   false when this build has no client for the model (the Bedrock client needs a human-approved
  *   Bedrock runtime library, a later step)
  */
final case class EmbeddingModelSpec(
    modelId: String,
    provider: String,
    dimension: Int,
    metric: DistanceMetric,
    normalization: Normalization,
    version: String,
    maxInputChars: Int,
    implemented: Boolean
)

/** The embedding model registry (Phase 8, P8-WO-02), version `RegistryVersion`.
  *
  * Entries:
  *   - `amazon.titan-embed-text-v2:0` (Amazon Titan Text Embeddings V2 on Bedrock), 1024
  *     dimensions, cosine, unit-normalized (the request's `normalize` flag set to true): the
  *     configured target chosen by the human on 2026-11-12. NOT implemented in this build: no
  *     Bedrock client exists, and `embedderFor` refuses it rather than substituting anything.
  *   - `local.scholarchain-feature-hash-v1` (`LocalHashEmbedder`): deterministic feature hashing,
  *     any dimension in 8..4096 (one entry per dimension, `localHash`), cosine, unit-normalized;
  *     for local tests and nearest-neighbour smoke tests only. Its ID is in the `local.` namespace,
  *     which no Bedrock model uses, so a locally made vector is never stored under the Titan ID.
  *
  * Both cap the text at `EmbeddingDocument.MaxTextLength` (8,192 characters) because that is the
  * longest document the renderer and the loader accept; chunks of longer text follow
  * `ChunkingPolicy.Current` (`chunking-v2`, at most 2,000 characters).
  */
object EmbeddingModels {

  val RegistryVersion: String = "embedding-model-registry/1"

  val TitanTextV2Id: String = "amazon.titan-embed-text-v2:0"
  val LocalHashId: String = "local.scholarchain-feature-hash-v1"

  /** Smallest and largest dimension the local embedder accepts. */
  val LocalMinDimension: Int = 8
  val LocalMaxDimension: Int = 4096

  private val MaxChars = org.scholarchain.storage.api.EmbeddingDocument.MaxTextLength

  val TitanTextV2: EmbeddingModelSpec = EmbeddingModelSpec(
    TitanTextV2Id,
    "bedrock",
    1024,
    DistanceMetric.COSINE,
    Normalization.L2_UNIT,
    "titan-embed-text-v2:0/1024/cosine/l2-unit/1",
    MaxChars,
    implemented = false
  )

  /** The configured target (human decision 2026-11-12). */
  val ConfiguredTarget: EmbeddingModelSpec = TitanTextV2

  /** The local entry at one dimension. */
  def localHash(dimension: Int): Either[String, EmbeddingModelSpec] =
    if (dimension < LocalMinDimension || dimension > LocalMaxDimension)
      Left(
        s"$LocalHashId supports dimensions $LocalMinDimension..$LocalMaxDimension, not $dimension"
      )
    else
      Right(
        EmbeddingModelSpec(
          LocalHashId,
          "local",
          dimension,
          DistanceMetric.COSINE,
          Normalization.L2_UNIT,
          s"${LocalHashEmbedder.FeatureVersion}/$dimension/cosine/l2-unit/1",
          MaxChars,
          implemented = true
        )
      )

  /** The registry entry a configuration names: model ID, dimension and metric must all match one
    * entry. An unknown model, an unset dimension or metric, a dimension the model does not produce
    * or a metric other than the entry's is refused, never replaced by a default.
    */
  def resolve(
      modelId: String,
      dimension: Option[Int],
      metric: Option[String]
  ): Either[String, EmbeddingModelSpec] =
    for {
      d <- dimension.toRight("s3Vectors.dimension is not configured")
      m <- metric
        .toRight("s3Vectors.distanceMetric is not configured")
        .flatMap(x =>
          DistanceMetric.fromConfig(x).toRight(s"distance metric '$x' is not supported")
        )
      spec <- modelId match {
        case TitanTextV2Id =>
          Either.cond(
            d == TitanTextV2.dimension,
            TitanTextV2,
            s"$TitanTextV2Id is registered at ${TitanTextV2.dimension} dimensions, not $d"
          )
        case LocalHashId => localHash(d)
        case other       => Left(s"embedding model '$other' is not in $RegistryVersion")
      }
      _ <- Either.cond(
        spec.metric == m,
        (),
        s"${spec.modelId} vectors are made for ${spec.metric}, not $m"
      )
    } yield spec

  /** `resolve` over the `config-v1` sections that carry the model and the index shape. */
  def resolve(models: ModelsConfig, vectors: S3VectorsConfig): Either[String, EmbeddingModelSpec] =
    resolve(models.embeddingModel, vectors.dimension, vectors.distanceMetric)

  /** Refuses an embedder that is not the configured model: its `modelId` and `dimension` must equal
    * the registry entry the configuration resolves to.
    */
  def bind(
      models: ModelsConfig,
      vectors: S3VectorsConfig,
      embedder: Embedder
  ): Either[String, EmbeddingModelSpec] =
    resolve(models, vectors).flatMap(spec => check(spec, embedder).map(_ => spec))

  /** The embedder matches the entry (model ID and dimension). */
  def check(spec: EmbeddingModelSpec, embedder: Embedder): Either[String, Unit] =
    if (embedder == null) Left("no embedder")
    else if (embedder.modelId != spec.modelId)
      Left(s"embedder model '${embedder.modelId}' differs from configured '${spec.modelId}'")
    else if (embedder.dimension != spec.dimension)
      Left(s"embedder dimension ${embedder.dimension} differs from configured ${spec.dimension}")
    else Right(())

  /** The embedder for a configuration. Only implemented entries yield one: the Titan target is
    * refused here because this build has no Bedrock client.
    */
  def embedderFor(models: ModelsConfig, vectors: S3VectorsConfig): Either[String, Embedder] =
    resolve(models, vectors).flatMap { spec =>
      if (!spec.implemented)
        Left(
          s"${spec.modelId} has no client in this build (a Bedrock runtime client needs a " +
            "human-approved library); configure a local model for local runs"
        )
      else LocalHashEmbedder.of(spec.dimension)
    }
}
