package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets

import scala.util.control.NonFatal

import org.scholarchain.core.{Contracts, IdFormat, SemanticSummary, SummaryKind}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{S3Layout, VectorIndexSpec, VectorIndexes}

/** One summary ready to embed: its index, vector key and metadata, the document whose text is
  * embedded, and the S3 object (`textKey`, `objectBytes` in format `objectSchema`) that `textRef`
  * names. Everything but the embedding; nothing here calls the embedder.
  */
final case class VectorUnit(
    line: JsonLine,
    summary: SemanticSummary,
    spec: VectorIndexSpec,
    physicalIndex: String,
    vectorKey: String,
    metadata: Map[String, MetadataValue],
    textKey: ObjectKey,
    document: EmbeddingDocument,
    objectBytes: Array[Byte],
    objectSchema: String
) {
  def withData(data: Vector[Float]): VectorCandidate =
    VectorCandidate(
      line,
      summary,
      spec,
      physicalIndex,
      VectorRecord(vectorKey, data, metadata),
      textKey,
      document,
      objectBytes,
      objectSchema
    )
}

/** One vector ready to write: the summary it embeds, its index, and the S3 object holding its text.
  */
final case class VectorCandidate(
    line: JsonLine,
    summary: SemanticSummary,
    spec: VectorIndexSpec,
    physicalIndex: String,
    record: VectorRecord,
    textKey: ObjectKey,
    document: EmbeddingDocument,
    objectBytes: Array[Byte],
    objectSchema: String
)

/** What the preparation made of one summary line. */
enum LineOutcome {

  /** Ready to embed. */
  case Ready(unit: VectorUnit)

  /** Not a vector (`rejection.reason` says why). */
  case Rejected(rejection: VectorRejection)

  /** An identical repeat of the line `first` (same vector key, same line): written once. */
  case Folded(first: Long)
}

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
  *   - Text (P8-WO-01): the embedded text is the `DocumentRenderer` output when the load has a
  *     renderer, else the summary's own `renderedText` (`EmbeddingDocument.ofSummary`). The
  *     authoritative document is stored in ordinary S3 at
  *     `semantic-context/<index>/<run>/<summary id>.json`: with a renderer a
  *     `SemanticContextDocument` (`semantic-context-v1`: the rendered document and the summary with
  *     its facts and provenance), without one the summary line itself (`semantic-summary-v1`).
  *     Metadata keeps `textRef` (its URI), `textHash` (sha256 of the embedded text) and
  *     `schemaVersion` (the object's format) only. Metadata is checked by
  *     `VectorIndexes.checkMetadata`, which refuses long text.
  *   - Duplicates: two summaries with one key are folded when their lines are identical, else the
  *     later one is rejected (`DUPLICATE_VECTOR_KEY`).
  *   - Embeddings: `Embedder.embed` is retried on `EmbedError.Transient` with the load's retry
  *     policy. `InvalidInput` rejects the summary as invalid input (`EMBEDDING_INPUT_INVALID`); a
  *     transient error after the last attempt, `Unavailable`, or a non-fatal throwable from the
  *     embedder or the renderer (P8-REPAIR-03; `RENDER_FAILED` for the renderer) is
  *     `EMBEDDING_FAILED`, and an unusable vector `EMBEDDING_INVALID`: both keep the entry FAILED
  *     so the next load retries. The loader embeds in batches with reuse (`VectorBatches`,
  *     `EmbeddingCache`), sending the texts of a batch in requests of at most
  *     `LoadSettings.embedRequestLimits` texts (`embedRequests`, `embeddedAll`, P15-WO-04); `build`
  *     below is the one-text-per-call path.
  *   - Metadata carries `embeddingModel` (`LoadSettings.embeddingModel`), the document's
  *     `templateId` and `templateVersion`, the summary's `provenance.sourceDataset` and
  *     `sourceVersion`; a summary without a valid `textHash` is invalid input.
  *   - Writes: GetVectors (100 keys) first (in the loader before any embedding, so a refused key
  *     costs no embedder call; P8-REPAIR-03); a stored vector with the same metadata (so the same
  *     run, text hash, template and embedding model) is `unchanged`; one with other metadata, for
  *     example another text hash (other text under the same key) or another embedding model, is
  *     rejected (`EXISTING_VECTOR_CONFLICT`, the detail names the differing keys) and never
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
      document: EmbeddingDocument,
      embeddingModel: String,
      objectSchema: String
  ): Map[String, MetadataValue] = {
    import MetadataValue.*
    val subject = s.subjectIds.head
    val common = Map(
      "documentType" -> Str(spec.documentType),
      "runId" -> Str(runId),
      "embeddingModel" -> Str(embeddingModel),
      "sourceDataset" -> Str(s.provenance.sourceDataset.id),
      "sourceVersion" -> Str(s.provenance.sourceVersion),
      "templateId" -> Str(document.templateId),
      "templateVersion" -> Num(document.templateVersion.toDouble),
      "summaryId" -> Str(s.summaryId),
      "textRef" -> Str(textKey.uri),
      "textHash" -> Str(document.textHash),
      "schemaVersion" -> Str(objectSchema)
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

  /** Why an embedding cannot be stored in `spec`'s index, if it cannot. */
  def embeddingProblem(spec: VectorIndexSpec, v: Vector[Float]): Option[String] =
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

  /** One embedder call with the load's retry policy; returns the result and the retries made.
    *
    * P8-REPAIR-03 (G7f): a non-fatal throwable from `embed` (outside its port contract) is taken as
    * `EmbedError.Unavailable` (EMBEDDING_FAILED, not retried in the pass, the batch stays FAILED
    * and the next pass retries it); a fatal one (`NonFatal` does not match) is never caught.
    */
  def embedded(
      embedder: Embedder,
      text: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): (Either[(RejectReason, String), Vector[Float]], Int) = {
    def call(): Either[EmbedError, Vector[Float]] =
      try embedder.embed(text)
      catch {
        case NonFatal(t) =>
          Left(EmbedError.Unavailable(s"the embedder threw $t (outside its port contract)"))
      }
    val (result, attempts, _) =
      Retry.runWith(settings.retry, sleeper)((e: EmbedError) => e.retryable)(call())
    val mapped = result.left.map {
      case EmbedError.InvalidInput(d) => (RejectReason.EMBEDDING_INPUT_INVALID, d)
      case EmbedError.Transient(d)    =>
        (RejectReason.EMBEDDING_FAILED, s"transient after $attempts attempts: $d")
      case EmbedError.Unavailable(d) => (RejectReason.EMBEDDING_FAILED, d)
    }
    (mapped, attempts - 1)
  }

  /** Consecutive requests of `texts` (P15-WO-04): order kept, each with at most `maxInputs` texts
    * and at most `maxBytes` UTF-8 bytes of text, except that a single text is never split (a
    * request always holds at least one text). Returns the index ranges into `texts`.
    */
  def embedRequests(texts: Vector[String], maxInputs: Int, maxBytes: Long): Vector[Range] = {
    require(maxInputs >= 1 && maxBytes >= 1, "bounds must be positive")
    val out = Vector.newBuilder[Range]
    var start = 0
    var bytes = 0L
    texts.indices.foreach { i =>
      val b = texts(i).getBytes(StandardCharsets.UTF_8).length.toLong
      if (i > start && (i - start >= maxInputs || bytes + b > maxBytes)) {
        out += (start until i); start = i; bytes = 0L
      }
      bytes += b
    }
    if (texts.nonEmpty) out += (start until texts.size)
    out.result()
  }

  /** The result of `embeddedAll`: per text, in input order, the embedding or why there is none; the
    * provider requests made (retries included; the sum of `EmbedAllResult.requests` of every round,
    * P15-WO-04a) and the texts sent again (retries).
    */
  final case class EmbeddedAll(
      results: Vector[Either[(RejectReason, String), Vector[Float]]],
      requests: Int,
      retries: Int
  )

  /** One request of `texts` (`Embedder.embedAllCounted`; the caller keeps it within `embedRequests`
    * bounds), with the load's retry policy per text (P15-WO-04). Each round sends the texts whose
    * last result was `Transient`, once, after the policy's wait; a text still transient after
    * `maxAttempts` rounds is `EMBEDDING_FAILED` ("transient after n attempts"). The mapping per
    * text is that of `embedded`: `InvalidInput` is EMBEDDING_INPUT_INVALID, `Unavailable` (not
    * retried in the pass) and a transient error after the last attempt EMBEDDING_FAILED. Nothing is
    * dropped: every text gets a result. A non-fatal throwable from `embedAllCounted`, `null`, or a
    * result count that is not the text count (all outside its port contract) is `Unavailable` for
    * every text of that round; a fatal throwable is never caught.
    *
    * Requests (P15-WO-04a, review P15-WO-04 finding 2): each round adds the provider requests the
    * embedder reports (`EmbedAllResult.requests`). An answer outside the port contract (a
    * throwable, `null`, `null` results, a wrong result count or a negative request count) adds one
    * request per text of the round, the count of the default per-text implementation.
    *
    * With an adapter that keeps the default `embedAll` (one `embed` per text) the calls, retries
    * and results per text are those of `embedded`; only the waits are shared by a round.
    */
  def embeddedAll(
      embedder: Embedder,
      texts: Vector[String],
      settings: LoadSettings,
      sleeper: Sleeper
  ): EmbeddedAll = {
    def call(ts: Vector[String]): (Vector[Either[EmbedError, Vector[Float]]], Int) = {
      def all(why: String) = Vector.fill(ts.size)(Left(EmbedError.Unavailable(why)))
      val answer: Either[String, EmbedAllResult] =
        try Right(embedder.embedAllCounted(ts))
        catch {
          case NonFatal(t) => Left(s"the embedder threw $t (outside its port contract)")
        }
      answer match {
        case Left(why) => (all(why), ts.size)
        case Right(a) if a == null || a.results == null || a.results.size != ts.size =>
          val n = Option(a).flatMap(x => Option(x.results)).map(_.size.toString).getOrElse("no")
          (
            all(
              s"the embedder returned $n results for ${ts.size} texts (outside its port contract)"
            ),
            ts.size
          )
        case Right(a) =>
          (
            a.results.map(r =>
              if (r == null)
                Left(EmbedError.Unavailable("the embedder returned no result for a text"))
              else r
            ),
            if (a.requests >= 0) a.requests else ts.size
          )
      }
    }
    val results = Array.fill[Either[(RejectReason, String), Vector[Float]]](texts.size)(null)
    var pending = texts.indices.toVector
    var attempt = 1
    var requests, retries = 0
    while (pending.nonEmpty) {
      val (answers, made) = call(pending.map(texts))
      requests += made
      val again = Vector.newBuilder[Int]
      pending.zip(answers).foreach {
        case (i, Left(e)) if e.retryable && attempt < settings.retry.maxAttempts => again += i
        case (i, Right(v)) => results(i) = Right(v)
        case (i, Left(e))  =>
          results(i) = Left(e match {
            case EmbedError.InvalidInput(d) => (RejectReason.EMBEDDING_INPUT_INVALID, d)
            case EmbedError.Transient(d)    =>
              (RejectReason.EMBEDDING_FAILED, s"transient after $attempt attempts: $d")
            case EmbedError.Unavailable(d) => (RejectReason.EMBEDDING_FAILED, d)
          })
      }
      pending = again.result()
      if (pending.nonEmpty) {
        attempt += 1
        sleeper.sleep(settings.retry.delayBefore(attempt))
        retries += pending.size
      }
    }
    EmbeddedAll(results.toVector, requests, retries)
  }

  /** The summary lines of the vector entry to units ready to embed, in line order (P8-WO-01).
    * Parses each line (core rules), routes it, renders its document (`renderer`, else the summary's
    * own text), builds its S3 object and its metadata, and folds or rejects repeated vector keys.
    * Pure apart from the renderer; no embedding, no I/O.
    */
  def prepare(
      lines: Vector[JsonLine],
      specs: Vector[VectorIndexSpec],
      physical: Map[String, String],
      settings: LoadSettings,
      runId: String,
      renderer: Option[DocumentRenderer]
  ): Vector[(JsonLine, LineOutcome)] = {
    val seen = scala.collection.mutable.HashMap.empty[String, JsonLine]
    def reject(line: JsonLine, k: Option[String], index: String, r: RejectReason, d: String) =
      LineOutcome.Rejected(VectorRejection(line, k, index, r, d))
    lines.map { line =>
      val outcome = Contracts.read[SemanticSummary](line.text) match {
        case Left(vs) =>
          reject(line, None, "", RejectReason.RECORD_INVALID, vs.take(3).mkString("; "))
        case Right(s) =>
          route(s, specs) match {
            case None =>
              reject(
                line,
                Some(s.summaryId),
                "",
                RejectReason.NO_INDEX_FOR_SUMMARY,
                s"no index holds ${s.kind} summaries of ${s.subjectIds.headOption.getOrElse("?")}"
              )
            case Some(spec) =>
              val vk = vectorKey(runId, s.summaryId)
              unitOf(line, s, spec, physical(spec.id), vk, settings, runId, renderer) match {
                case Left((reason, d)) => reject(line, Some(vk), spec.id, reason, d)
                case Right(u)          =>
                  seen.get(s"${spec.id}|$vk") match {
                    case Some(prev) if prev.text == line.text => LineOutcome.Folded(prev.number)
                    case Some(prev)                           =>
                      reject(
                        line,
                        Some(vk),
                        spec.id,
                        RejectReason.DUPLICATE_VECTOR_KEY,
                        s"same vector key as line ${prev.number} with other content"
                      )
                    case None =>
                      seen.update(s"${spec.id}|$vk", line)
                      LineOutcome.Ready(u)
                  }
              }
          }
      }
      (line, outcome)
    }
  }

  private def rendered(
      s: SemanticSummary,
      renderer: Option[DocumentRenderer]
  ): Either[(RejectReason, String), EmbeddingDocument] =
    renderer match {
      case None    => Right(EmbeddingDocument.ofSummary(s))
      case Some(r) =>
        // P8-REPAIR-03 (G7f): any non-fatal throwable, checked exceptions included, is a renderer
        // fault (RENDER_FAILED); a fatal one is never caught.
        val out =
          try r.render(s)
          catch { case NonFatal(e) => Left(RenderError.Failed(e.toString)) }
        out match {
          case Left(RenderError.InvalidInput(d)) => Left((RejectReason.RENDER_INPUT_INVALID, d))
          case Left(RenderError.Failed(d))       => Left((RejectReason.RENDER_FAILED, d))
          case Right(doc)                        =>
            EmbeddingDocument.problems(doc, s) match {
              case ps if ps.nonEmpty => Left((RejectReason.DOCUMENT_INVALID, ps.mkString("; ")))
              case _                 => Right(doc)
            }
        }
    }

  /** The S3 object at `textRef` and its format (see the object comment). */
  private def stored(
      line: JsonLine,
      s: SemanticSummary,
      spec: VectorIndexSpec,
      vk: String,
      runId: String,
      document: EmbeddingDocument,
      renderer: Option[DocumentRenderer]
  ): Either[(RejectReason, String), (String, String)] =
    renderer match {
      case None    => Right((line.text, s.provenance.schemaVersion))
      case Some(_) =>
        SemanticContextDocument
          .write(
            SemanticContextDocument(
              SemanticContextDocument.SchemaVersion,
              vk,
              spec.id,
              runId,
              document,
              s
            )
          )
          .left
          .map(vs => (RejectReason.DOCUMENT_INVALID, vs.take(3).mkString("; ")))
          .map(json => (json, SemanticContextDocument.SchemaVersion))
    }

  private def unitOf(
      line: JsonLine,
      s: SemanticSummary,
      spec: VectorIndexSpec,
      physicalIndex: String,
      vk: String,
      settings: LoadSettings,
      runId: String,
      renderer: Option[DocumentRenderer]
  ): Either[(RejectReason, String), VectorUnit] =
    for {
      _ <- s.provenance.textHash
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
      document <- rendered(s, renderer)
      obj <- stored(line, s, spec, vk, runId, document, renderer)
      meta = metadata(spec, s, runId, textKey, document, settings.embeddingModel, obj._2)
      _ <- VectorIndexes
        .checkMetadata(spec, meta)
        .left
        .map(e => (RejectReason.VECTOR_METADATA_INVALID, e.message))
    } yield VectorUnit(
      line,
      s,
      spec,
      physicalIndex,
      vk,
      meta,
      textKey,
      document,
      obj._1.getBytes(StandardCharsets.UTF_8),
      obj._2
    )

  /** Summaries to vector candidates in one step: `prepare`, then the embedder for every ready unit
    * (no batches, no ledger, no reuse). The loader uses `prepare` with `VectorBatches`; this is the
    * unit-level path for contract tests.
    */
  def build(
      lines: Vector[JsonLine],
      specs: Vector[VectorIndexSpec],
      physical: Map[String, String],
      settings: LoadSettings,
      runId: String,
      embedder: Embedder,
      sleeper: Sleeper,
      renderer: Option[DocumentRenderer] = None
  ): Built = {
    val candidates = Vector.newBuilder[VectorCandidate]
    val rejected = Vector.newBuilder[VectorRejection]
    var identical = 0L
    var embedRetries = 0
    prepare(lines, specs, physical, settings, runId, renderer).foreach {
      case (_, LineOutcome.Rejected(r)) => rejected += r
      case (_, LineOutcome.Folded(_))   => identical += 1
      case (_, LineOutcome.Ready(u))    =>
        val (r, retries) = embedded(embedder, u.document.text, settings, sleeper)
        embedRetries += retries
        r.flatMap(data =>
          embeddingProblem(u.spec, data).map(d => (RejectReason.EMBEDDING_INVALID, d)).toLeft(data)
        ) match {
          case Left((reason, d)) =>
            rejected += VectorRejection(u.line, Some(u.vectorKey), u.spec.id, reason, d)
          case Right(data) => candidates += u.withData(data)
        }
    }
    Built(candidates.result(), rejected.result(), identical, embedRetries)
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

  /** The metadata keys whose values differ, the text hash and model first (for the gate: a vector
    * key never silently refers to other text or another model).
    */
  def conflict(stored: Map[String, MetadataValue], now: Map[String, MetadataValue]): String = {
    val keys = (stored.keySet ++ now.keySet).toVector.filter(k => stored.get(k) != now.get(k))
    val named = Vector(
      Option.when(keys.contains("textHash"))("different text: textHash"),
      Option.when(keys.contains("embeddingModel"))("different model: embeddingModel")
    ).flatten
    (named ++ keys.filterNot(k => k == "textHash" || k == "embeddingModel").sorted).mkString(", ")
  }

  /** What GetVectors found for a set of (physical index, vector key) pairs: the stored vectors, the
    * keys whose state is unknown (GetVectors failed) with their rejection, and the GetVectors calls
    * made (attempts) and retried.
    */
  final case class Existing(
      found: Map[(String, String), VectorRecord],
      unknown: Map[(String, String), (RejectReason, String)],
      calls: Int,
      retries: Int
  ) {

    /** Why a vector with `metadata` under `key` cannot be written: its state is unknown, or a
      * stored vector with other metadata holds the key (`EXISTING_VECTOR_CONFLICT`, never
      * replaced).
      */
    def refusal(
        physicalIndex: String,
        key: String,
        metadata: Map[String, MetadataValue]
    ): Option[(RejectReason, String)] =
      unknown
        .get((physicalIndex, key))
        .orElse(found.get((physicalIndex, key)).collect {
          case old if old.metadata != metadata =>
            (
              RejectReason.EXISTING_VECTOR_CONFLICT,
              "a stored vector with this key has other metadata (" +
                conflict(old.metadata, metadata) + "); not replaced"
            )
        })

    /** A stored vector with exactly `metadata` holds the key (the vector is unchanged). */
    def holds(physicalIndex: String, key: String, metadata: Map[String, MetadataValue]): Boolean =
      found.get((physicalIndex, key)).exists(_.metadata == metadata)
  }

  /** GetVectors (at most `VectorsPerGet` keys per call, per physical index in name order, keys in
    * the given order), retried on transient errors.
    */
  def existing(
      index: VectorIndex,
      keys: Vector[(String, String)],
      settings: LoadSettings,
      sleeper: Sleeper
  ): Existing = {
    val found = Map.newBuilder[(String, String), VectorRecord]
    val unknown = Map.newBuilder[(String, String), (RejectReason, String)]
    var calls, retries = 0
    keys.groupBy(_._1).toVector.sortBy(_._1).foreach { (name, ks) =>
      ks.map(_._2).distinct.grouped(ServiceLimits.VectorsPerGet).foreach { group =>
        val a = Retry.run(settings.retry, sleeper)(index.get(name, group))
        calls += a.attempts
        retries += a.retries
        a.result match {
          case Right(vs) => vs.foreach(v => found += ((name, v.key) -> v))
          case Left(e)   =>
            val why =
              if (e.retryable)
                (RejectReason.UNPROCESSED_AFTER_RETRIES, s"GetVectors still failing: ${e.message}")
              else (RejectReason.READ_FAILED, s"GetVectors failed: ${e.message}")
            group.foreach(k => unknown += ((name, k) -> why))
        }
      }
    }
    Existing(found.result(), unknown.result(), calls, retries)
  }

  /** Writes `candidates` (see the object comment). `known`, when given, is the GetVectors result
    * for these keys, read by the caller before embedding (`VectorBatches.process`, P8-REPAIR-03
    * G1b); its calls are the caller's to count. Otherwise GetVectors runs here first.
    */
  def write(
      store: ObjectStore,
      index: VectorIndex,
      candidates: Vector[VectorCandidate],
      runId: String,
      settings: LoadSettings,
      sleeper: Sleeper,
      known: Option[Existing] = None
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
    // The authoritative document, in ordinary S3 (create-only; other bytes under the key refused).
    def keepText(c: VectorCandidate): Boolean = {
      val bytes = c.objectBytes
      val meta = ObjectMeta(
        RunFiles.sha256(bytes),
        bytes.length.toLong,
        Some(c.line.file.key.uri),
        Some(runId),
        Some(c.objectSchema)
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
    // What exists first (a conflicting key is refused before its document is touched), then per
    // index the documents, then the absent vectors (P8-WO-01 order; Phase 7 wrote the documents
    // first).
    val look = known.getOrElse {
      val e =
        existing(index, candidates.map(c => (c.physicalIndex, c.record.key)), settings, sleeper)
      batchCount += e.calls
      retries += e.retries
      e
    }
    candidates.groupBy(_.physicalIndex).toVector.sortBy(_._1).foreach { (name, cs) =>
      val absent = cs.filter { c =>
        look.refusal(name, c.record.key, c.record.metadata) match {
          case Some((reason, detail)) =>
            rejected += VectorRejection(c.line, Some(c.record.key), c.spec.id, reason, detail)
            false
          // Unchanged: the document is confirmed too (it must be stored with the same bytes).
          case None if look.holds(name, c.record.key, c.record.metadata) =>
            if (keepText(c)) unchanged += 1
            false
          case None => keepText(c)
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
