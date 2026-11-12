package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets

import org.scholarchain.core.{Contracts, IdFormat, SemanticSummary, SummaryKind}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{S3Layout, VectorIndexSpec, VectorIndexes}

/** One vector ready to write: the summary it embeds, its index, and the S3 object holding its text.
  */
final case class VectorCandidate(
    line: JsonLine,
    summary: SemanticSummary,
    spec: VectorIndexSpec,
    physicalIndex: String,
    record: VectorRecord,
    textKey: ObjectKey
)

/** A summary that did not become a vector, or a vector that was not written. */
final case class VectorRejection(
    line: JsonLine,
    key: Option[String],
    index: String,
    reason: RejectReason,
    detail: String
)

final case class VectorWriteResult(
    written: Long,
    unchanged: Long,
    textWritten: Long,
    textUnchanged: Long,
    rejected: Vector[VectorRejection],
    batches: Int,
    retries: Int
)

/** Semantic summaries (`semantic-summary-v1`, the S3_VECTORS JSON_LINES entry) to the five vector
  * indexes.
  *
  *   - Routing: RESEARCHER_PROFILE to `researcher-profile-v1`, COMMUNITY to
  *     `collaboration-community-v1`, COLLABORATION_PATH to `collaboration-path-v1`, PAPER_OR_TOPIC
  *     with a work subject to `paper-abstract-v1`, with a topic subject to
  *     `topic-institution-summary-v1`.
  *   - Key: `<runId>/<summaryId>` (stable: the summary ID hashes the subject, template and window,
  *     not the text). Run-scoped, so a new run never replaces an old vector; queries filter on
  *     `runId`.
  *   - Text: the whole summary line (rendered text and facts) is stored in ordinary S3 at
  *     `semantic-context/<index>/<run>/<summary id>.json`; metadata keeps `textRef` (its URI) and
  *     `textHash` only. Metadata is checked by `VectorIndexes.checkMetadata`, which refuses long
  *     text.
  *   - Duplicates: two summaries with one key are folded when their lines are identical, else the
  *     later one is rejected (`DUPLICATE_VECTOR_KEY`).
  *   - Embeddings: `Embedder.embed` is retried on `EmbedError.Transient` with the load's retry
  *     policy. `InvalidInput` rejects the summary as invalid input (`EMBEDDING_INPUT_INVALID`); a
  *     transient error after the last attempt or `Unavailable` is `EMBEDDING_FAILED`, and an
  *     unusable vector `EMBEDDING_INVALID`: both keep the entry FAILED so the next load retries.
  *   - Metadata carries `embeddingModel` (`LoadSettings.embeddingModel`) and the summary's required
  *     `provenance.textHash`; a summary without a valid `textHash` is invalid input.
  *   - Writes: GetVectors (100 keys) first; a stored vector with the same metadata (so the same
  *     run, text hash and embedding model) is `unchanged`; one with other metadata, for example the
  *     same summary embedded by another model, is rejected (`EXISTING_VECTOR_CONFLICT`) and never
  *     replaced; absent vectors go to PutVectors in batches of at most 500 and at most 20 MiB,
  *     retried on transient errors; a batch still failing is rejected (`WRITE_FAILED`); a
  *     GetVectors permanent error is `READ_FAILED`.
  */
object VectorLoad {

  def route(s: SemanticSummary, specs: Vector[VectorIndexSpec]): Option[VectorIndexSpec] = {
    val subject = s.subjectIds.headOption.getOrElse("")
    specs.find { spec =>
      spec.summaryKind == s.kind && (spec.subject match {
        case "work"  => IdFormat.isWorkId(subject)
        case "topic" => IdFormat.isTopicId(subject)
        case _       => true
      })
    }
  }

  def vectorKey(runId: String, summaryId: String): String = s"$runId/$summaryId"

  private def fact(s: SemanticSummary, key: String): Option[String] =
    s.facts.find(_.key == key).map(_.value)

  /** The metadata of one summary's vector (references and short filter values only). */
  def metadata(
      spec: VectorIndexSpec,
      s: SemanticSummary,
      runId: String,
      textKey: ObjectKey,
      textHash: String,
      embeddingModel: String
  ): Map[String, MetadataValue] = {
    import MetadataValue.*
    val subject = s.subjectIds.head
    val common = Map(
      "documentType" -> Str(spec.documentType),
      "runId" -> Str(runId),
      "embeddingModel" -> Str(embeddingModel),
      "summaryId" -> Str(s.summaryId),
      "textRef" -> Str(textKey.uri),
      "textHash" -> Str(textHash),
      "schemaVersion" -> Str(s.provenance.schemaVersion)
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

  private def embeddingProblem(spec: VectorIndexSpec, v: Vector[Float]): Option[String] =
    if (v == null) Some("no embedding")
    else if (v.size != spec.dimension)
      Some(s"embedding has ${v.size} values, index needs ${spec.dimension}")
    else if (v.exists(x => x.isNaN || x.isInfinite)) Some("embedding has a non-finite value")
    else if (spec.metric == DistanceMetric.COSINE && v.forall(_ == 0f))
      Some("a zero embedding has no cosine direction")
    else None

  final case class Built(
      candidates: Vector[VectorCandidate],
      rejected: Vector[VectorRejection],
      identical: Long,
      embedRetries: Int = 0
  )

  private def embedded(
      embedder: Embedder,
      text: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): (Either[(RejectReason, String), Vector[Float]], Int) = {
    val (result, attempts, _) =
      Retry.runWith(settings.retry, sleeper)((e: EmbedError) => e.retryable)(embedder.embed(text))
    val mapped = result.left.map {
      case EmbedError.InvalidInput(d) => (RejectReason.EMBEDDING_INPUT_INVALID, d)
      case EmbedError.Transient(d)    =>
        (RejectReason.EMBEDDING_FAILED, s"transient after $attempts attempts: $d")
      case EmbedError.Unavailable(d) => (RejectReason.EMBEDDING_FAILED, d)
    }
    (mapped, attempts - 1)
  }

  /** Summaries to vector candidates. */
  def build(
      lines: Vector[JsonLine],
      specs: Vector[VectorIndexSpec],
      physical: Map[String, String],
      settings: LoadSettings,
      runId: String,
      embedder: Embedder,
      sleeper: Sleeper
  ): Built = {
    val seen = scala.collection.mutable.LinkedHashMap.empty[String, VectorCandidate]
    val rejected = Vector.newBuilder[VectorRejection]
    var identical = 0L
    var embedRetries = 0
    lines.foreach { line =>
      Contracts.read[SemanticSummary](line.text) match {
        case Left(vs) =>
          rejected += VectorRejection(
            line,
            None,
            "",
            RejectReason.RECORD_INVALID,
            vs.take(3).mkString("; ")
          )
        case Right(s) =>
          route(s, specs) match {
            case None =>
              rejected += VectorRejection(
                line,
                Some(s.summaryId),
                "",
                RejectReason.NO_INDEX_FOR_SUMMARY,
                s"no index holds ${s.kind} summaries of ${s.subjectIds.headOption.getOrElse("?")}"
              )
            case Some(spec) =>
              val key = vectorKey(runId, s.summaryId)
              val built = for {
                textHash <- s.provenance.textHash
                  .filter(IdFormat.isTextHash)
                  .toRight(
                    (
                      RejectReason.RECORD_INVALID,
                      "the summary has no valid provenance.textHash (sha256: and 64 hex)"
                    )
                  )
                textKey <- S3Layout
                  .semanticContext(settings.storage, spec.id, runId, s.summaryId)
                  .left
                  .map(e => (RejectReason.TEXT_STORE_FAILED, e.message))
                data <- {
                  val (r, retries) = embedded(embedder, s.renderedText, settings, sleeper)
                  embedRetries += retries
                  r
                }
                _ <- embeddingProblem(spec, data)
                  .map(d => (RejectReason.EMBEDDING_INVALID, d))
                  .toLeft(())
                meta = metadata(spec, s, runId, textKey, textHash, settings.embeddingModel)
                _ <- VectorIndexes
                  .checkMetadata(spec, meta)
                  .left
                  .map(e => (RejectReason.VECTOR_METADATA_INVALID, e.message))
              } yield VectorCandidate(
                line,
                s,
                spec,
                physical(spec.id),
                VectorRecord(key, data, meta),
                textKey
              )
              built match {
                case Left((reason, d)) =>
                  rejected += VectorRejection(line, Some(key), spec.id, reason, d)
                case Right(c) =>
                  seen.get(s"${spec.id}|$key") match {
                    case Some(prev) if prev.line.text == line.text => identical += 1
                    case Some(prev)                                =>
                      rejected += VectorRejection(
                        line,
                        Some(key),
                        spec.id,
                        RejectReason.DUPLICATE_VECTOR_KEY,
                        s"same vector key as line ${prev.line.number} with other content"
                      )
                    case None => seen.update(s"${spec.id}|$key", c)
                  }
              }
          }
      }
    }
    Built(seen.values.toVector, rejected.result(), identical, embedRetries)
  }

  /** The configured physical index of every definition, each confirmed against the live index:
    * present, same dimension and metric, and the same non-filterable keys.
    */
  def checkIndexes(
      index: VectorIndex,
      specs: Vector[VectorIndexSpec],
      settings: LoadSettings
  ): Either[LoadRefusal, Map[String, String]] =
    specs.foldLeft[Either[LoadRefusal, Map[String, String]]](Right(Map.empty)) { (acc, spec) =>
      acc.flatMap { m =>
        VectorIndexes
          .physicalName(spec.id, settings.vectorIndexNames)
          .left
          .map(e => LoadRefusal(RefusalCode.CONFIGURATION, spec.id, e.message))
          .flatMap { name =>
            index.describe(name) match {
              case Left(e)     => Left(LoadRefusal.storage(spec.id, e))
              case Right(None) =>
                Left(
                  LoadRefusal(RefusalCode.INDEX_MISMATCH, spec.id, s"index $name does not exist")
                )
              case Right(Some(d))
                  if d.dimension != spec.dimension || d.metric != spec.metric ||
                    d.nonFilterableKeys != spec.nonFilterableKeys.map(_.name).toSet =>
                Left(
                  LoadRefusal(
                    RefusalCode.INDEX_MISMATCH,
                    spec.id,
                    s"index $name is ${d.dimension}/${d.metric}/${d.nonFilterableKeys.toVector.sorted
                        .mkString(",")}, the definition needs ${spec.dimension}/${spec.metric}/" +
                      spec.nonFilterableKeys.map(_.name).sorted.mkString(",")
                  )
                )
              case Right(Some(_)) => Right(m + (spec.id -> name))
            }
          }
      }
    }

  private def payloadBytes(v: VectorRecord): Long =
    v.key.getBytes(StandardCharsets.UTF_8).length.toLong + 4L * v.data.size +
      v.metadata.map((k, x) => VectorIndexes.entryBytes(k, x).toLong).sum

  /** Batches of at most `VectorsPerPut` vectors and `VectorPutPayloadBytes` bytes. */
  def batches(vs: Vector[VectorCandidate]): Vector[Vector[VectorCandidate]] =
    vs.foldLeft(Vector.empty[Vector[VectorCandidate]]) { (acc, c) =>
      acc.lastOption match {
        case Some(last)
            if last.size < ServiceLimits.VectorsPerPut &&
              last.map(x => payloadBytes(x.record)).sum + payloadBytes(c.record) <=
              ServiceLimits.VectorPutPayloadBytes =>
          acc.init :+ (last :+ c)
        case _ => acc :+ Vector(c)
      }
    }

  def write(
      store: ObjectStore,
      index: VectorIndex,
      candidates: Vector[VectorCandidate],
      runId: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): VectorWriteResult = {
    var written, unchanged, textWritten, textUnchanged = 0L
    var batchCount, retries = 0
    val rejected = Vector.newBuilder[VectorRejection]
    // Counts vector API calls (GetVectors, PutVectors) as batches; text puts only as retries.
    def retried[A](vectorCall: Boolean)(op: => Either[StorageError, A]): Either[StorageError, A] = {
      val a = Retry.run(settings.retry, sleeper)(op)
      if (vectorCall) batchCount += a.attempts
      retries += a.retries
      a.result
    }
    // 1. The long text, in ordinary S3.
    val withText = candidates.filter { c =>
      val bytes = c.line.text.getBytes(StandardCharsets.UTF_8)
      val meta = ObjectMeta(
        RunFiles.sha256(bytes),
        bytes.length.toLong,
        Some(c.line.file.key.uri),
        Some(runId),
        Some(c.summary.provenance.schemaVersion)
      )
      retried(false)(store.putIfAbsent(c.textKey, bytes, meta)) match {
        case Right(PutOutcome.Created)   => textWritten += 1; true
        case Right(PutOutcome.Unchanged) => textUnchanged += 1; true
        case Left(e)                     =>
          rejected += VectorRejection(
            c.line,
            Some(c.record.key),
            c.spec.id,
            RejectReason.TEXT_STORE_FAILED,
            e.message
          )
          false
      }
    }
    // 2. Per index: what exists, then put the absent vectors.
    withText.groupBy(_.physicalIndex).toVector.sortBy(_._1).foreach { (name, cs) =>
      val existing = scala.collection.mutable.HashMap.empty[String, VectorRecord]
      val unknown = scala.collection.mutable.HashMap.empty[String, (RejectReason, String)]
      cs.map(_.record.key).grouped(ServiceLimits.VectorsPerGet).foreach { keys =>
        retried(true)(index.get(name, keys)) match {
          case Right(found) => found.foreach(v => existing.update(v.key, v))
          case Left(e)      =>
            val why =
              if (e.retryable)
                (RejectReason.UNPROCESSED_AFTER_RETRIES, s"GetVectors still failing: ${e.message}")
              else (RejectReason.READ_FAILED, s"GetVectors failed: ${e.message}")
            keys.foreach(k => unknown.update(k, why))
        }
      }
      val absent = cs.filter { c =>
        if (unknown.contains(c.record.key)) {
          val (reason, detail) = unknown(c.record.key)
          rejected += VectorRejection(c.line, Some(c.record.key), c.spec.id, reason, detail)
          false
        } else
          existing.get(c.record.key) match {
            case Some(old) if old.metadata == c.record.metadata => unchanged += 1; false
            case Some(_)                                        =>
              rejected += VectorRejection(
                c.line,
                Some(c.record.key),
                c.spec.id,
                RejectReason.EXISTING_VECTOR_CONFLICT,
                "a stored vector with this key has other metadata; not replaced"
              )
              false
            case None => true
          }
      }
      batches(absent).foreach { batch =>
        retried(true)(index.putBatch(name, batch.map(_.record))) match {
          case Right(_) => written += batch.size
          case Left(e)  =>
            batch.foreach(c =>
              rejected += VectorRejection(
                c.line,
                Some(c.record.key),
                c.spec.id,
                RejectReason.WRITE_FAILED,
                e.message
              )
            )
        }
      }
    }
    VectorWriteResult(
      written,
      unchanged,
      textWritten,
      textUnchanged,
      rejected.result(),
      batchCount,
      retries
    )
  }

  /** The summary kind an index holds (for reports). */
  def kindOf(spec: VectorIndexSpec): SummaryKind = spec.summaryKind
}
