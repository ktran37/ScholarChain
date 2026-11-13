package org.scholarchain.storage.api.schema

import java.nio.charset.StandardCharsets

import org.scholarchain.core.SummaryKind
import org.scholarchain.core.config.S3VectorsIndexes
import org.scholarchain.storage.api.{DistanceMetric, MetadataValue, ServiceLimits, StorageError}

/** Type of one metadata key. */
enum MetadataType {
  case STRING, NUMBER, BOOLEAN, STRING_LIST
}

/** One metadata key of an index. `maxBytes` bounds a string value (or each list element) in UTF-8
  * bytes; `maxItems` bounds a list. Every value is at most `VectorIndexes.MaxMetadataString` bytes,
  * so long text can never enter metadata.
  */
final case class MetadataKeySpec(
    name: String,
    tpe: MetadataType,
    filterable: Boolean,
    maxBytes: Int,
    maxItems: Int = 1
)

/** One vector index definition.
  *
  * @param summaryKind
  *   the `SemanticSummary.kind` whose summaries this index holds
  * @param subject
  *   for `PAPER_OR_TOPIC`, which subjects: `work` or `topic`; otherwise `any`
  */
final case class VectorIndexSpec(
    id: String,
    documentType: String,
    summaryKind: SummaryKind,
    subject: String,
    dimension: Int,
    metric: DistanceMetric,
    keys: Vector[MetadataKeySpec]
) {
  def filterableKeys: Vector[MetadataKeySpec] = keys.filter(_.filterable)
  def nonFilterableKeys: Vector[MetadataKeySpec] = keys.filterNot(_.filterable)
  def key(name: String): Option[MetadataKeySpec] = keys.find(_.name == name)
}

/** The five vector indexes (README Phase 7 "Required vector indexes") and the metadata rules.
  *
  * Each vector is one `SemanticSummary` of Spark job 10 embedded by Phase 8. Its metadata keeps
  * only short filter values and references; the summary itself (rendered text and facts) is stored
  * in ordinary S3 under `semantic-context/` and named by `textRef`, with `textHash` the sha256 of
  * the embedded text (without a renderer, the summary's `provenance.textHash`).
  *
  * Filterable keys (README: researcher, year window, source, topic, institution, community,
  * document type, where the summaries carry them): `documentType`, `runId`, `embeddingModel`,
  * `sourceDataset`, `sourceVersion`, `templateId`, `templateVersion`, `windowStart`, `windowEnd`,
  * `researcherId` / `researcherIds`, `communityId`, `componentId`, `workId`, `year`, `source`,
  * `venueId`, `topicId`, `institutionId`, `pathId`, `pathStatus`. Non-filterable keys (declared at
  * index creation, at most 10): `summaryId`, `textRef`, `textHash`, `schemaVersion`.
  *
  * Phase 8 (P8-WO-01) adds four filterable keys to every index: `sourceDataset` and `sourceVersion`
  * (the summary's `provenance.sourceDataset` and `sourceVersion`, the dataset snapshot), and
  * `templateId` / `templateVersion` (the template that rendered the embedded text,
  * `EmbeddingDocument`). `textHash` is the sha256 of the embedded text, and `schemaVersion` names
  * the format of the object at `textRef` (`semantic-context-v1` when a renderer was used,
  * `semantic-summary-v1` otherwise). The non-filterable keys are unchanged, so a live index created
  * from the Phase 7 definition still matches; the new filterable keys need no index change.
  *
  * `embeddingModel` is the model ID that produced the vector (`config-v1` `models.embeddingModel`),
  * at most `MaxModelIdBytes`; it is filterable so a query can keep to vectors of the model that
  * embedded the query, and it makes a vector embedded by another model differ from a stored one.
  *
  * `dimension` and `metric` come from `config-v1` `s3Vectors.dimension` and
  * `s3Vectors.distanceMetric` (only `cosine` today, `DistanceMetric.fromConfig`).
  *
  * `topic-institution-summary-v1` holds PAPER_OR_TOPIC summaries whose subject is a topic. Core has
  * no institution summary kind, so institution summaries do not exist yet; the index declares
  * `institutionId` for them.
  */
object VectorIndexes {

  val ResearcherProfile: String = "researcher-profile-v1"
  val CollaborationCommunity: String = "collaboration-community-v1"
  val PaperAbstract: String = "paper-abstract-v1"
  val CollaborationPath: String = "collaboration-path-v1"
  val TopicInstitutionSummary: String = "topic-institution-summary-v1"

  val ids: Vector[String] = Vector(
    ResearcherProfile,
    CollaborationCommunity,
    PaperAbstract,
    CollaborationPath,
    TopicInstitutionSummary
  )

  /** Longest string metadata value (UTF-8 bytes). Anything longer is long text and is refused. */
  val MaxMetadataString: Int = 256

  /** Longest embedding model ID kept in metadata (UTF-8 bytes). */
  val MaxModelIdBytes: Int = 128

  private def str(name: String, max: Int, filterable: Boolean = true) =
    MetadataKeySpec(name, MetadataType.STRING, filterable, max)
  private def num(name: String) = MetadataKeySpec(name, MetadataType.NUMBER, true, 0)

  /** Longest template ID kept in metadata (core's template ID rule allows 64 characters). */
  val MaxTemplateIdBytes: Int = 64

  private val common: Vector[MetadataKeySpec] = Vector(
    str("documentType", 40),
    str("runId", 40),
    str("embeddingModel", MaxModelIdBytes),
    str("sourceDataset", 32),
    str("sourceVersion", 128),
    str("templateId", MaxTemplateIdBytes),
    num("templateVersion"),
    str("summaryId", 48, filterable = false),
    str("textRef", MaxMetadataString, filterable = false),
    str("textHash", 71, filterable = false),
    str("schemaVersion", 40, filterable = false)
  )

  private val windowKeys = Vector(num("windowStart"), num("windowEnd"))

  def definitions(
      dimension: Int,
      metric: DistanceMetric
  ): Either[StorageError, Vector[VectorIndexSpec]] =
    if (
      dimension < ServiceLimits.VectorMinDimension || dimension > ServiceLimits.VectorMaxDimension
    )
      Left(
        StorageError.Invalid(
          s"dimension must be within ${ServiceLimits.VectorMinDimension}.." +
            s"${ServiceLimits.VectorMaxDimension}"
        )
      )
    else if (metric == null) Left(StorageError.Invalid("metric is required"))
    else {
      val specs = Vector(
        VectorIndexSpec(
          ResearcherProfile,
          "researcher-profile",
          SummaryKind.RESEARCHER_PROFILE,
          "any",
          dimension,
          metric,
          common ++ windowKeys ++ Vector(
            str("researcherId", 128),
            str("communityId", 48),
            str("componentId", 48)
          )
        ),
        VectorIndexSpec(
          CollaborationCommunity,
          "collaboration-community",
          SummaryKind.COMMUNITY,
          "any",
          dimension,
          metric,
          common ++ windowKeys ++ Vector(str("communityId", 48), str("researcherId", 128))
        ),
        VectorIndexSpec(
          PaperAbstract,
          "paper-abstract",
          SummaryKind.PAPER_OR_TOPIC,
          "work",
          dimension,
          metric,
          common ++ Vector(
            str("workId", MaxMetadataString),
            num("year"),
            str("source", 32),
            str("venueId", 128)
          )
        ),
        VectorIndexSpec(
          CollaborationPath,
          "collaboration-path",
          SummaryKind.COLLABORATION_PATH,
          "any",
          dimension,
          metric,
          common ++ windowKeys ++ Vector(
            str("pathId", 48),
            str("pathStatus", 32),
            MetadataKeySpec("researcherIds", MetadataType.STRING_LIST, true, 128, maxItems = 2)
          )
        ),
        VectorIndexSpec(
          TopicInstitutionSummary,
          "topic-institution-summary",
          SummaryKind.PAPER_OR_TOPIC,
          "topic",
          dimension,
          metric,
          common ++ Vector(str("topicId", 128), str("institutionId", 128), str("source", 32))
        )
      )
      specs.flatMap(specViolations) match {
        case vs if vs.nonEmpty => Left(StorageError.Invalid(vs.mkString("; ")))
        case _                 => Right(specs)
      }
    }

  /** Definition problems against the S3 Vectors limits. */
  def specViolations(spec: VectorIndexSpec): Vector[String] = {
    val names = spec.keys.map(_.name)
    (if (names.distinct.size != names.size) Vector(s"${spec.id}: repeated metadata key")
     else Vector.empty) ++
      (if (spec.keys.size > ServiceLimits.MetadataKeysPerVector)
         Vector(s"${spec.id}: more than ${ServiceLimits.MetadataKeysPerVector} metadata keys")
       else Vector.empty) ++
      (if (spec.nonFilterableKeys.size > ServiceLimits.NonFilterableKeysPerIndex)
         Vector(
           s"${spec.id}: more than ${ServiceLimits.NonFilterableKeysPerIndex} non-filterable keys"
         )
       else Vector.empty) ++
      spec.nonFilterableKeys.collect {
        case k if k.name.length > ServiceLimits.NonFilterableKeyNameLength =>
          s"${spec.id}: non-filterable key ${k.name} is longer than " +
            s"${ServiceLimits.NonFilterableKeyNameLength}"
      } ++
      spec.keys.collect {
        case k if k.maxBytes > MaxMetadataString =>
          s"${spec.id}: ${k.name} allows more than $MaxMetadataString bytes"
      } ++
      (if (filterableBound(spec) > ServiceLimits.FilterableMetadataBytes)
         Vector(
           s"${spec.id}: filterable metadata can exceed ${ServiceLimits.FilterableMetadataBytes}"
         )
       else Vector.empty)
  }

  /** The largest filterable metadata a vector of this index can carry, by its key bounds. */
  def filterableBound(spec: VectorIndexSpec): Int =
    spec.filterableKeys.map { k =>
      utf8(k.name) + (k.tpe match {
        case MetadataType.STRING      => k.maxBytes
        case MetadataType.NUMBER      => 8
        case MetadataType.BOOLEAN     => 1
        case MetadataType.STRING_LIST => k.maxBytes * k.maxItems
      })
    }.sum

  private def utf8(s: String): Int = s.getBytes(StandardCharsets.UTF_8).length

  /** Size of one metadata entry as counted here: key name plus value bytes (a number 8 bytes, a
    * boolean 1). AWS does not publish its exact formula; this count is an upper estimate.
    */
  def entryBytes(key: String, value: MetadataValue): Int = utf8(key) + (value match {
    case MetadataValue.Str(s)      => utf8(s)
    case MetadataValue.Num(_)      => 8
    case MetadataValue.Flag(_)     => 1
    case MetadataValue.StrList(vs) => vs.map(utf8).sum
  })

  /** Checks one vector's metadata against its index: only declared keys, matching types, every
    * string within its key bound and `MaxMetadataString` (long text refused), at most
    * `MetadataKeysPerVector` keys, filterable bytes within 2 KB and total within 40 KB.
    */
  def checkMetadata(
      spec: VectorIndexSpec,
      metadata: Map[String, MetadataValue]
  ): Either[StorageError, Unit] = {
    def limit(what: String) = Left(StorageError.LimitExceeded(what, spec.id))
    if (metadata == null) Left(StorageError.Invalid("metadata is required"))
    else if (metadata.size > ServiceLimits.MetadataKeysPerVector) limit("MetadataKeysPerVector")
    else
      metadata.toVector.sortBy(_._1).collectFirst {
        case (k, _) if spec.key(k).isEmpty =>
          StorageError.Invalid(s"metadata key '$k' is not declared by ${spec.id}")
        case (k, v) if v == null => StorageError.Invalid(s"metadata key '$k' has no value")
        case (k, v) if !typeOk(spec.key(k).get, v) =>
          StorageError.Invalid(s"metadata key '$k' has the wrong type for ${spec.id}")
        case (k, v) if tooLong(spec.key(k).get, v) =>
          StorageError.LimitExceeded(
            "MaxMetadataString",
            s"metadata key '$k' of ${spec.id} holds text longer than its bound " +
              s"(${spec.key(k).get.maxBytes} bytes); long text belongs in semantic-context/"
          )
      } match {
        case Some(e) => Left(e)
        case None    =>
          val filterable = metadata.collect {
            case (k, v) if spec.key(k).exists(_.filterable) => entryBytes(k, v)
          }.sum
          val total = metadata.map((k, v) => entryBytes(k, v)).sum
          if (filterable > ServiceLimits.FilterableMetadataBytes)
            limit("FilterableMetadataBytes")
          else if (total > ServiceLimits.TotalMetadataBytes) limit("TotalMetadataBytes")
          else Right(())
      }
  }

  private def typeOk(k: MetadataKeySpec, v: MetadataValue): Boolean = (k.tpe, v) match {
    case (MetadataType.STRING, MetadataValue.Str(s))           => s != null
    case (MetadataType.NUMBER, MetadataValue.Num(d))           => !d.isNaN && !d.isInfinite
    case (MetadataType.BOOLEAN, MetadataValue.Flag(_))         => true
    case (MetadataType.STRING_LIST, MetadataValue.StrList(vs)) =>
      vs != null && vs.size <= k.maxItems && !vs.contains(null)
    case _ => false
  }

  private def tooLong(k: MetadataKeySpec, v: MetadataValue): Boolean = v match {
    case MetadataValue.Str(s)      => utf8(s) > math.min(k.maxBytes, MaxMetadataString)
    case MetadataValue.StrList(vs) =>
      vs.exists(s => utf8(s) > math.min(k.maxBytes, MaxMetadataString))
    case _ => false
  }

  /** The physical index name of a logical index, from `config-v1` `s3Vectors.indexes`. */
  def physicalName(id: String, names: S3VectorsIndexes): Either[StorageError, String] = {
    val n = id match {
      case ResearcherProfile       => Some(names.researchers)
      case CollaborationCommunity  => Some(names.communities)
      case PaperAbstract           => Some(names.abstracts)
      case CollaborationPath       => Some(names.paths)
      case TopicInstitutionSummary => Some(names.topicInstitutions)
      case _                       => None
    }
    n.filter(x => x != null && x.trim.nonEmpty)
      .toRight(StorageError.Invalid(s"no configured index name for $id"))
  }
}
