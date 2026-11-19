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
  *   `bedrock` for an Amazon Bedrock model, `voyage` for a Voyage AI model, `local` for the
  *   deterministic in-process embedder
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
  *   - `voyage-4-lite` (Voyage AI, `org.scholarchain.rag.clients.VoyageEmbedder`; P13B-B5,
  *     professor approval condition 5): one entry per documented output dimension (256, 512, 1024,
  *     2048; `voyageLite`), cosine, unit-normalized by the client. The course indexes use 256.
  *
  * Every entry caps the text at `EmbeddingDocument.MaxTextLength` (8,192 characters) because that
  * is the longest document the renderer and the loader accept; chunks of longer text follow
  * `ChunkingPolicy.Current` (`chunking-v2`, at most 2,000 characters).
  *
  * `/2` (P13B-B5): adds the `voyage-4-lite` entries and the provider switch of `embedderFor`; the
  * Titan and local entries are unchanged.
  */
object EmbeddingModels {

  val RegistryVersion: String = "embedding-model-registry/2"

  val TitanTextV2Id: String = "amazon.titan-embed-text-v2:0"
  val LocalHashId: String = "local.scholarchain-feature-hash-v1"
  val VoyageLiteId: String = "voyage-4-lite"

  /** The output dimensions Voyage documents for `voyage-4-lite` (2026-11-17, work order P13B-B5).
    */
  val VoyageLiteDimensions: Vector[Int] = Vector(256, 512, 1024, 2048)

  /** The `voyage-4-lite` entry at one dimension. */
  def voyageLite(dimension: Int): Either[String, EmbeddingModelSpec] =
    if (!VoyageLiteDimensions.contains(dimension))
      Left(
        s"$VoyageLiteId supports dimensions ${VoyageLiteDimensions.mkString(", ")}, not $dimension"
      )
    else
      Right(
        EmbeddingModelSpec(
          VoyageLiteId,
          "voyage",
          dimension,
          DistanceMetric.COSINE,
          Normalization.L2_UNIT,
          s"$VoyageLiteId/$dimension/cosine/l2-unit/1",
          MaxChars,
          implemented = true
        )
      )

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
        case LocalHashId  => localHash(d)
        case VoyageLiteId => voyageLite(d)
        case other        => Left(s"embedding model '$other' is not in $RegistryVersion")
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

  /** The embedder for a configuration whose `models.embeddingProvider` is `local` (the default).
    * Only the local entry yields one, at `s3Vectors.dimension`: the local embedder is never sized
    * from `models.embeddingDimension` / `effectiveEmbeddingDimension` (review P13B-R2-05 (d): for
    * the local provider core does not tie that value to the index). The Titan target has no client
    * in this build; `voyage-4-lite` needs `embeddingProvider = voyage` and the Voyage client, which
    * the other `embedderFor` builds.
    */
  def embedderFor(models: ModelsConfig, vectors: S3VectorsConfig): Either[String, Embedder] =
    if (models == null || vectors == null) Left("no models or s3Vectors section")
    else if (models.embeddingProvider == ModelsConfig.Voyage)
      Left(
        "models.embeddingProvider is voyage: the Voyage embedder needs its API key " +
          "(org.scholarchain.rag.clients.ModelClients builds it)"
      )
    else if (models.embeddingProvider != ModelsConfig.Local)
      Left("models.embeddingProvider must be voyage or local")
    else
      resolve(models, vectors).flatMap { spec =>
        if (!spec.implemented)
          Left(
            s"${spec.modelId} has no client in this build; configure a local model for local runs"
          )
        else if (spec.provider != "local")
          Left(s"${spec.modelId} needs models.embeddingProvider = ${spec.provider}")
        else LocalHashEmbedder.of(spec.dimension)
      }

  /** The embedder for a configuration under the provider switch (`models.embeddingProvider`):
    *   - `local`: `embedderFor(models, vectors)` (the local hash embedder at
    *     `s3Vectors.dimension`);
    *   - `voyage`: `models.embeddingModel` must be `voyage-4-lite` and equal
    *     `models.voyage.modelId`, `models.effectiveEmbeddingDimension` must be one of
    *     `VoyageLiteDimensions` and equal `s3Vectors.dimension`, and the metric cosine; then
    *     `voyage(spec)` builds the client.
    * Anything else is refused, never replaced by a default.
    */
  def embedderFor(
      models: ModelsConfig,
      vectors: S3VectorsConfig,
      voyage: EmbeddingModelSpec => Either[String, Embedder]
  ): Either[String, Embedder] =
    if (models == null || vectors == null) Left("no models or s3Vectors section")
    else
      models.embeddingProvider match {
        case ModelsConfig.Local  => embedderFor(models, vectors)
        case ModelsConfig.Voyage =>
          val d = models.effectiveEmbeddingDimension
          for {
            _ <- Either.cond(
              models.embeddingModel == VoyageLiteId,
              (),
              s"models.embeddingModel must be $VoyageLiteId for the voyage provider"
            )
            _ <- Either.cond(
              models.voyage.modelId == models.embeddingModel,
              (),
              "models.voyage.modelId must equal models.embeddingModel"
            )
            _ <- voyageLite(d).map(_ => ())
            _ <- Either.cond(
              vectors.dimension.contains(d),
              (),
              "models.embeddingDimension (default 256) must equal s3Vectors.dimension"
            )
            spec <- resolve(models, vectors)
            e <- voyage(spec)
            _ <- check(spec, e)
          } yield e
        case _ => Left("models.embeddingProvider must be voyage or local")
      }
}
