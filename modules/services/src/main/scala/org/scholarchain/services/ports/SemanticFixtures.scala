package org.scholarchain.services.ports

import java.nio.charset.StandardCharsets

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.core.config.StorageConfig
import org.scholarchain.rag.embedding.{EmbeddingModels, LocalHashEmbedder, TemplateRenderer}
import org.scholarchain.rag.runtime.SemanticPorts
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{S3Layout, VectorIndexSpec, VectorIndexes}

/** A main-scope, thread-safe, in-memory `VectorIndex` with the S3 Vectors semantics the storageApi
  * port states: fixed indexes from their definitions, metadata checked with
  * `VectorIndexes.checkMetadata`, at most `ServiceLimits.VectorsPerPut` vectors per put and
  * `VectorsPerGet` keys per get, filters only on filterable keys, cosine distance, results by
  * ascending distance then key, `topK` within 1 to `ServiceLimits.VectorQueryMaxTopK`.
  */
final class MemoryVectorIndex(specs: Vector[VectorIndexSpec]) extends VectorIndex {

  private val byId = specs.map(s => s.id -> s).toMap
  private val data = mutable.Map.empty[String, mutable.LinkedHashMap[String, VectorRecord]]

  def count(index: String): Int = synchronized(data.get(index).map(_.size).getOrElse(0))

  private def spec(index: String) =
    byId.get(index).toRight(StorageError.NotFound(s"vector index $index"))

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    Right(
      byId
        .get(index)
        .map(s =>
          VectorIndexDescription(s.id, s.dimension, s.metric, s.nonFilterableKeys.map(_.name).toSet)
        )
    )

  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
    synchronized {
      for {
        s <- spec(index)
        _ <- Either.cond(
          vectors.size <= ServiceLimits.VectorsPerPut && vectors
            .map(_.key)
            .distinct
            .size == vectors.size,
          (),
          StorageError.Invalid("batch too large or repeated keys")
        )
        _ <- vectors
          .collectFirst {
            case v if v.data.size != s.dimension => StorageError.Invalid("wrong dimension")
          }
          .toLeft(())
        _ <- vectors
          .map(v => VectorIndexes.checkMetadata(s, v.metadata))
          .collectFirst { case Left(e) => e }
          .toLeft(())
      } yield {
        val m = data.getOrElseUpdate(index, mutable.LinkedHashMap.empty)
        vectors.foreach(v => m(v.key) = v)
      }
    }

  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    synchronized {
      if (keys.size > ServiceLimits.VectorsPerGet)
        Left(StorageError.LimitExceeded("VectorsPerGet", index))
      else spec(index).map(_ => keys.flatMap(k => data.get(index).flatMap(_.get(k))))
    }

  private def matches(f: MetadataFilter, md: Map[String, MetadataValue]): Boolean = f match {
    case MetadataFilter.Eq(k, v) =>
      (md.get(k), v) match {
        case (Some(MetadataValue.StrList(xs)), MetadataValue.Str(x)) => xs.contains(x)
        case (Some(x), _)                                            => x == v
        case _                                                       => false
      }
    case MetadataFilter.In(k, vs) => vs.exists(v => matches(MetadataFilter.Eq(k, v), md))
    case MetadataFilter.Gte(k, x) =>
      md.get(k).exists { case MetadataValue.Num(d) => d >= x; case _ => false }
    case MetadataFilter.Lte(k, x) =>
      md.get(k).exists { case MetadataValue.Num(d) => d <= x; case _ => false }
    case MetadataFilter.Exists(k) => md.contains(k)
    case MetadataFilter.And(fs)   => fs.forall(matches(_, md))
    case MetadataFilter.Or(fs)    => fs.exists(matches(_, md))
  }

  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]] = synchronized {
    for {
      s <- spec(index)
      _ <- Either.cond(
        topK >= 1 && topK <= ServiceLimits.VectorQueryMaxTopK,
        (),
        StorageError.Invalid("topK")
      )
      _ <- Either.cond(embedding.size == s.dimension, (), StorageError.Invalid("wrong dimension"))
      _ <- filter
        .map(MetadataFilter.keys)
        .getOrElse(Set.empty)
        .find(k => !s.key(k).exists(_.filterable)) match {
        case Some(k) => Left(StorageError.Invalid(s"metadata key $k is not filterable"))
        case None    => Right(())
      }
    } yield data
      .get(index)
      .map(_.values.toVector)
      .getOrElse(Vector.empty)
      .filter(v => filter.forall(matches(_, v.metadata)))
      .map(v => VectorMatch(v.key, LocalHashEmbedder.cosineDistance(embedding, v.data), v.metadata))
      .sortBy(m => (m.distance, m.key))
      .take(topK)
  }
}

/** A main-scope, thread-safe, in-memory create-only `ObjectStore` (no delete, no overwrite). */
final class MemoryObjectStore extends ObjectStore {
  private val objects = mutable.Map.empty[ObjectKey, StoredObject]

  def size: Int = synchronized(objects.size)

  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome] =
    synchronized {
      ObjectMeta.check(meta, bytes).flatMap { _ =>
        objects.get(key) match {
          case Some(o) if o.meta.sha256 == meta.sha256 => Right(PutOutcome.Unchanged)
          case Some(_) => Left(StorageError.ConditionFailed(key.uri, "other content"))
          case None    => objects(key) = StoredObject(key, bytes, meta); Right(PutOutcome.Created)
        }
      }
    }

  def get(key: ObjectKey): Either[StorageError, StoredObject] =
    synchronized(objects.get(key).toRight(StorageError.NotFound(key.uri)))

  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] = synchronized(
    Right(objects.get(key).map(_.meta))
  )

  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage] =
    synchronized {
      if (maxKeys < 1 || maxKeys > 1000)
        Left(StorageError.Invalid("maxKeys must be within 1..1000"))
      else {
        val all = objects.keys
          .filter(k => k.bucket == bucket && k.key.startsWith(prefix))
          .toVector
          .sortBy(_.key)
        val after = continuation.fold(all)(c => all.filter(_.key > c))
        val page = after.take(maxKeys)
        Right(ListPage(page, Option.when(after.size > maxKeys)(page.last.key)))
      }
    }
}

/** What the semantic fixture load produced (provenance counters). */
final case class SemanticLoad(
    ports: SemanticPorts,
    summaries: Int,
    vectorsByIndex: Map[String, Int],
    objects: Int
)

/** Loads the frozen semantic summaries into the in-memory vector index and object store the way the
  * storage loader does (`storage.load.VectorLoad`: routing by kind and subject, key
  * `<run>/<summary>`, the `semantic-context-v1` document at `textRef`, the same metadata keys per
  * index), using rag's renderer and the local hash embedder. Rule `services-semantic-load/1`. Fail
  * closed like `FixtureLoader`: pinned sha256, at most `FixtureLoader.MaxFileBytes` and
  * `MaxRowsPerFile`, every summary through `Contracts.read`.
  */
object SemanticFixtures {

  val RuleVersion: String = "services-semantic-load/1"

  val file: FixtureFile = FixtureFile(
    "/fixtures/p7-wo-02b/jsonl/semantic-summaries/part-00000.jsonl",
    "5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06",
    FixtureKind.LoaderLines("semantic-summaries")
  )

  private def fact(s: SemanticSummary, key: String) = s.facts.find(_.key == key).map(_.value)

  def metadata(
      spec: VectorIndexSpec,
      s: SemanticSummary,
      textRef: String,
      doc: EmbeddingDocument,
      embeddingModel: String
  ): Map[String, MetadataValue] = {
    import MetadataValue.*
    val subject = s.subjectIds.head
    val common = Map(
      "documentType" -> Str(spec.documentType),
      "runId" -> Str(s.provenance.runId),
      "embeddingModel" -> Str(embeddingModel),
      "sourceDataset" -> Str(s.provenance.sourceDataset.id),
      "sourceVersion" -> Str(s.provenance.sourceVersion),
      "templateId" -> Str(doc.templateId),
      "templateVersion" -> Num(doc.templateVersion.toDouble),
      "summaryId" -> Str(s.summaryId),
      "textRef" -> Str(textRef),
      "textHash" -> Str(doc.textHash),
      "schemaVersion" -> Str(SemanticContextDocument.SchemaVersion)
    )
    val window = s.window.toVector.flatMap(w =>
      Vector("windowStart" -> Num(w.startYear.toDouble), "windowEnd" -> Num(w.endYear.toDouble))
    )
    val specific: Vector[(String, MetadataValue)] = spec.id match {
      case VectorIndexes.ResearcherProfile =>
        Vector("researcherId" -> Str(subject)) ++
          s.sourceEvidenceIds.find(IdFormat.isCommunityId).map("communityId" -> Str(_)) ++
          s.sourceEvidenceIds.find(IdFormat.isComponentId).map("componentId" -> Str(_))
      case VectorIndexes.CollaborationCommunity =>
        Vector("communityId" -> Str(subject)) ++ fact(s, "anchorResearcherId").map(
          "researcherId" -> Str(_)
        )
      case VectorIndexes.PaperAbstract =>
        Vector("workId" -> Str(subject)) ++
          fact(s, "year").flatMap(_.toIntOption).map(y => "year" -> Num(y.toDouble)) ++
          fact(s, "source").map("source" -> Str(_)) ++
          s.sourceEvidenceIds.find(IdFormat.isVenueId).map("venueId" -> Str(_))
      case VectorIndexes.CollaborationPath =>
        Vector("pathId" -> Str(subject)) ++ fact(s, "status").map("pathStatus" -> Str(_)) ++
          Vector(
            "researcherIds" -> StrList(
              Vector(fact(s, "sourceResearcherId"), fact(s, "targetResearcherId")).flatten
            )
          )
      case _ => Vector("topicId" -> Str(subject)) ++ fact(s, "source").map("source" -> Str(_))
    }
    common ++ window ++ specific
  }

  def load(storage: StorageConfig, dimension: Int): Either[String, SemanticLoad] =
    for {
      bytes <- FixtureLoader.resourceBytes(file.path)
      _ <- Either.cond(
        FixtureLoader.sha256Hex(bytes) == file.sha256,
        (),
        s"fixture ${file.path}: sha256 differs from the pinned value"
      )
      lines = new String(bytes, StandardCharsets.UTF_8).split("\n").toVector.filter(_.trim.nonEmpty)
      _ <- Either.cond(
        lines.size <= FixtureLoader.MaxRowsPerFile,
        (),
        s"fixture ${file.path} exceeds ${FixtureLoader.MaxRowsPerFile} rows"
      )
      summaries <- lines.foldLeft[Either[String, Vector[SemanticSummary]]](Right(Vector.empty)) {
        (acc, l) =>
          acc.flatMap(v =>
            Contracts
              .read[SemanticSummary](l)
              .left
              .map(_ => "a semantic summary is invalid")
              .map(v :+ _)
          )
      }
      embedder <- LocalHashEmbedder.of(dimension)
      model <- EmbeddingModels.localHash(dimension)
      specs <- VectorIndexes.definitions(dimension, DistanceMetric.COSINE).left.map(_.toString)
      index = new MemoryVectorIndex(specs)
      objects = new MemoryObjectStore
      records <- summaries
        .foldLeft[Either[String, Vector[(String, VectorRecord)]]](Right(Vector.empty)) { (acc, s) =>
          acc.flatMap { done =>
            val subject = s.subjectIds.headOption.getOrElse("")
            for {
              spec <- specs
                .find(sp =>
                  sp.summaryKind == s.kind && (sp.subject match {
                    case "work"  => IdFormat.isWorkId(subject)
                    case "topic" => IdFormat.isTopicId(subject)
                    case _       => true
                  })
                )
                .toRight(s"no vector index for summary ${s.summaryId}")
              doc <- TemplateRenderer
                .render(s)
                .left
                .map(_ => s"summary ${s.summaryId} does not render")
              vector <- embedder
                .embed(doc.text)
                .left
                .map(_ => s"summary ${s.summaryId} does not embed")
              key = s"${s.provenance.runId}/${s.summaryId}"
              objKey <- S3Layout
                .semanticContext(storage, spec.id, s.provenance.runId, s.summaryId)
                .left
                .map(_.message)
              json <- SemanticContextDocument
                .write(
                  SemanticContextDocument(
                    SemanticContextDocument.SchemaVersion,
                    key,
                    spec.id,
                    s.provenance.runId,
                    doc,
                    s
                  )
                )
                .left
                .map(_ => s"summary ${s.summaryId}: context document invalid")
              jsonBytes = json.getBytes(StandardCharsets.UTF_8)
              _ <- objects
                .putIfAbsent(
                  objKey,
                  jsonBytes,
                  ObjectMeta(Hashing.textHash(json), jsonBytes.length.toLong)
                )
                .left
                .map(_.message)
            } yield done :+ (spec.id -> VectorRecord(
              key,
              vector,
              metadata(spec, s, objKey.uri, doc, embedder.modelId)
            ))
          }
        }
      _ <- records
        .groupBy(_._1)
        .toVector
        .sortBy(_._1)
        .flatMap((id, rs) =>
          rs.map(_._2).grouped(ServiceLimits.VectorsPerPut).map(b => index.putBatch(id, b.toVector))
        )
        .collectFirst { case Left(e) => e.message }
        .toLeft(())
    } yield SemanticLoad(
      SemanticPorts(index, objects, embedder, model),
      summaries.size,
      records.groupBy(_._1).map((k, v) => k -> v.size),
      objects.size
    )
}
