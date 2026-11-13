package org.scholarchain.rag

import java.nio.charset.StandardCharsets

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.core.config.StorageConfig
import org.scholarchain.rag.embedding.LocalHashEmbedder
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{S3Layout, VectorIndexSpec, VectorIndexes}

/** An in-memory `VectorIndex` for rag tests (S3 Vectors semantics as the storageApi port states
  * them): fixed indexes from their definitions, metadata checked with
  * `VectorIndexes.checkMetadata`, at most `VectorsPerPut` per put, filters only on filterable keys,
  * cosine distance, results by ascending distance then key.
  */
final class InMemoryVectorIndex(specs: Vector[VectorIndexSpec]) extends VectorIndex {

  private val byId = specs.map(s => s.id -> s).toMap
  private val data = mutable.Map.empty[String, mutable.LinkedHashMap[String, VectorRecord]]

  def count(index: String): Int = data.get(index).map(_.size).getOrElse(0)

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    Right(
      byId
        .get(index)
        .map(s =>
          VectorIndexDescription(s.id, s.dimension, s.metric, s.nonFilterableKeys.map(_.name).toSet)
        )
    )

  private def spec(index: String) =
    byId.get(index).toRight(StorageError.NotFound(s"vector index $index"))

  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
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
        .collectFirst { case Left(e) =>
          e
        }
        .toLeft(())
    } yield {
      val m = data.getOrElseUpdate(index, mutable.LinkedHashMap.empty)
      vectors.foreach(v => m(v.key) = v)
    }

  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    spec(index).map(_ => keys.flatMap(k => data.get(index).flatMap(_.get(k))))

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
  ): Either[StorageError, Vector[VectorMatch]] =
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

/** An in-memory create-only `ObjectStore`. */
final class InMemoryObjectStore extends ObjectStore {
  private val objects = mutable.Map.empty[ObjectKey, StoredObject]

  def size: Int = objects.size

  /** Replaces an object regardless of content: only for tests that simulate a corrupted store. */
  def overwrite(key: ObjectKey, bytes: Array[Byte]): Unit =
    objects(key) = StoredObject(key, bytes, meta(bytes))

  def meta(bytes: Array[Byte]): ObjectMeta =
    ObjectMeta("sha256:" + Fixtures.sha256Hex(bytes), bytes.length.toLong)

  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome] =
    ObjectMeta.check(meta, bytes).flatMap { _ =>
      objects.get(key) match {
        case Some(o) if o.meta.sha256 == meta.sha256 => Right(PutOutcome.Unchanged)
        case Some(_) => Left(StorageError.ConditionFailed(key.uri, "other content"))
        case None    =>
          objects(key) = StoredObject(key, bytes, meta)
          Right(PutOutcome.Created)
      }
    }

  def get(key: ObjectKey): Either[StorageError, StoredObject] =
    objects.get(key).toRight(StorageError.NotFound(key.uri))

  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] =
    Right(objects.get(key).map(_.meta))

  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage] =
    Right(
      ListPage(
        objects.keys
          .filter(k => k.bucket == bucket && k.key.startsWith(prefix))
          .toVector
          .sortBy(_.key)
          .take(maxKeys),
        None
      )
    )
}

/** Loads summaries into the fakes the way the storage loader does (routing, key `<run>/<summary>`,
  * the `semantic-context-v1` document at `textRef`, compact metadata), using rag's renderer and an
  * embedder. Test-only: rag never depends on `modules/storage`, so this mirrors the documented
  * storageApi contract instead of calling the loader (the cross-module wiring test is
  * test-engineer's, P8-WO-03).
  */
final class TestLoad(val embedder: Embedder, renderer: DocumentRenderer) {

  val storage: StorageConfig = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag")
  val specs: Vector[VectorIndexSpec] =
    VectorIndexes.definitions(embedder.dimension, DistanceMetric.COSINE).toOption.get
  val index = new InMemoryVectorIndex(specs)
  val objects = new InMemoryObjectStore
  val summaries = mutable.Map.empty[String, SemanticSummary]

  def route(s: SemanticSummary): Option[VectorIndexSpec] = {
    val subject = s.subjectIds.headOption.getOrElse("")
    specs.find { spec =>
      spec.summaryKind == s.kind && (spec.subject match {
        case "work"  => IdFormat.isWorkId(subject)
        case "topic" => IdFormat.isTopicId(subject)
        case _       => true
      })
    }
  }

  private def fact(s: SemanticSummary, key: String) = s.facts.find(_.key == key).map(_.value)

  def metadata(
      spec: VectorIndexSpec,
      s: SemanticSummary,
      textRef: String,
      doc: EmbeddingDocument
  ): Map[String, MetadataValue] = {
    import MetadataValue.*
    val subject = s.subjectIds.head
    val common = Map(
      "documentType" -> Str(spec.documentType),
      "runId" -> Str(s.provenance.runId),
      "embeddingModel" -> Str(embedder.modelId),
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
    // Mirrors storage's VectorLoad.metadata (modules/storage/.../load/VectorLoad.scala, read
    // 2026-11-12 for P8-REPAIR-02): the same keys per index, including componentId (researcher),
    // source and venueId (paper) and source (topic), which the P8-WO-03 mirror check found missing.
    val specific: Vector[(String, MetadataValue)] = spec.id match {
      case VectorIndexes.ResearcherProfile =>
        Vector("researcherId" -> Str(subject)) ++
          s.sourceEvidenceIds.find(IdFormat.isCommunityId).map("communityId" -> Str(_)) ++
          s.sourceEvidenceIds.find(IdFormat.isComponentId).map("componentId" -> Str(_))
      case VectorIndexes.CollaborationCommunity =>
        Vector("communityId" -> Str(subject)) ++
          fact(s, "anchorResearcherId").map("researcherId" -> Str(_))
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
      case _ =>
        Vector("topicId" -> Str(subject)) ++ fact(s, "source").map("source" -> Str(_))
    }
    common ++ window ++ specific
  }

  /** Loads every summary; returns the number of vectors written. Fails the test on any error. */
  def load(all: Seq[SemanticSummary]): Int = {
    val records = all.map { s =>
      val spec = route(s).getOrElse(sys.error(s"no index for ${s.summaryId}"))
      val doc = renderer.render(s).fold(e => sys.error(e.detail), identity)
      val vector = embedder.embed(doc.text).fold(e => sys.error(e.detail), identity)
      val key = s"${s.provenance.runId}/${s.summaryId}"
      val objKey =
        S3Layout.semanticContext(storage, spec.id, s.provenance.runId, s.summaryId).toOption.get
      val stored = SemanticContextDocument(
        SemanticContextDocument.SchemaVersion,
        key,
        spec.id,
        s.provenance.runId,
        doc,
        s
      )
      val json = SemanticContextDocument.write(stored).fold(vs => sys.error(vs.mkString), identity)
      val bytes = json.getBytes(StandardCharsets.UTF_8)
      objects
        .putIfAbsent(objKey, bytes, objects.meta(bytes))
        .fold(e => sys.error(e.message), identity)
      summaries(key) = s
      spec.id -> VectorRecord(key, vector, metadata(spec, s, objKey.uri, doc))
    }
    records.groupBy(_._1).foreach { (id, rs) =>
      rs.map(_._2).grouped(ServiceLimits.VectorsPerPut).foreach { batch =>
        index.putBatch(id, batch.toVector).fold(e => sys.error(e.message), identity)
      }
    }
    records.size
  }

  /** The top `k` matches of `query` in one index. */
  def nearest(
      indexId: String,
      query: String,
      k: Int = 5,
      filter: Option[MetadataFilter] = None
  ): Vector[(VectorMatch, SemanticSummary)] = {
    val q = embedder.embed(query).fold(e => sys.error(e.detail), identity)
    index
      .query(indexId, q, k, filter)
      .fold(e => sys.error(e.message), identity)
      .map(m => (m, summaries(m.key)))
  }
}

object TestLoad {
  def fact(s: SemanticSummary, key: String): String =
    s.facts.find(_.key == key).map(_.value).getOrElse("")
}
