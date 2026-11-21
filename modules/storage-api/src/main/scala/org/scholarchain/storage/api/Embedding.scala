package org.scholarchain.storage.api

import org.scholarchain.core.*
import org.scholarchain.core.ViolationCode.*
import org.scholarchain.storage.api.schema.VectorIndexes

/** Why an embedding was not produced (Phase 8 port; implemented by rag-engineer).
  *
  * The loader maps each case to a rejected-record reason: `InvalidInput` rejects the one summary as
  * invalid input (it never loads and does not keep its batch open); `Transient` is retried with the
  * load's bounded retry policy and, still failing, keeps the batch FAILED; `Unavailable` is not
  * retried in the pass and keeps the batch FAILED, so the next load retries it.
  */
sealed trait EmbedError {
  def detail: String
  def retryable: Boolean = false
}

object EmbedError {

  /** The text itself cannot be embedded (for example longer than the model accepts). */
  final case class InvalidInput(detail: String) extends EmbedError

  /** A transient failure (throttling, timeout, 5xx); retried with the load's retry policy. */
  final case class Transient(detail: String) extends EmbedError {
    override def retryable: Boolean = true
  }

  /** A permanent failure that is not the input's fault (model unavailable, access denied). */
  final case class Unavailable(detail: String) extends EmbedError
}

/** Text to embedding (Phase 8 port; implemented by rag-engineer, for example on Bedrock
  * `amazon.titan-embed-text-v2:0`, 1024 dimensions; storage only stores the vectors).
  *
  * Contract:
  *   - `modelId` is the exact model version that produces the vectors. It must equal the configured
  *     `models.embeddingModel` (a loader refuses the run otherwise) and is stored on every vector
  *     (`embeddingModel` metadata) and in the embedding-reuse key.
  *   - `dimension` must equal the configured `s3Vectors.dimension`; every returned vector has
  *     exactly `dimension` finite values, not all zero (the indexes use cosine). A vector that
  *     breaks this is rejected as `EMBEDDING_INVALID`, never stored.
  *   - `embed` is deterministic for a model version as far as the model allows; the loader embeds a
  *     given (text hash, model, dimension) once and reuses the stored result afterwards, so the
  *     same text is never sent twice.
  *   - `embed` never throws; every failure is an `EmbedError`. An adapter wraps every SDK
  *     exception. As a guard only, the loader takes a non-fatal throwable as `Unavailable`
  *     (`EMBEDDING_FAILED`, the batch stays FAILED and the next load retries it) and never catches
  *     a fatal one.
  */
trait Embedder {
  def modelId: String
  def dimension: Int
  def embed(text: String): Either[EmbedError, Vector[Float]]

  /** Many texts at once, in one provider request where the adapter can, with the number of provider
    * requests made for them (P15-WO-04, counted since P15-WO-04a; the loader calls it with at most
    * `EmbedLimits.forModel(modelId).maxInputs` texts and `maxTextBytes` UTF-8 bytes).
    *
    * Contract, as `embed` per text: exactly one result per input, in input order; every vector has
    * exactly `dimension` finite values, not all zero; never throws. An error that concerns one text
    * is that text's result only. A request-level error is every text's result, except that an
    * `InvalidInput` of a request of several texts must not be reported for every text (it does not
    * say which text is invalid, and the loader takes `InvalidInput` as the text's own fault): the
    * adapter then embeds the texts one by one (`Embedder.batching` does this).
    *
    * `requests` (see `EmbedAllResult`) is the number of provider requests this call made: one per
    * call of a single-text or batch operation of the adapter, every one-by-one call of a fallback
    * included. Retries an adapter makes INSIDE one such call are not counted.
    *
    * Default: `embed` once per text, in order (one request per text, so `requests` is the text
    * count), a non-fatal throwable taken as that text's `Unavailable`, so an adapter without a
    * batch request behaves exactly as before. An adapter with a batch request overrides this method
    * (`embedAll` is derived from it and cannot be overridden, so the count always belongs to the
    * results).
    */
  def embedAllCounted(texts: Vector[String]): EmbedAllResult =
    EmbedAllResult(texts.map(t => Embedder.guarded(embed(t))), texts.size)

  /** The results of `embedAllCounted`, without the request count. */
  final def embedAll(texts: Vector[String]): Vector[Either[EmbedError, Vector[Float]]] =
    embedAllCounted(texts).results
}

/** The answer of `Embedder.embedAllCounted` (P15-WO-04a): one result per text, in input order, and
  * the provider requests made for them (at least 0).
  */
final case class EmbedAllResult(
    results: Vector[Either[EmbedError, Vector[Float]]],
    requests: Int
)

object Embedder {

  /** `op`, with a non-fatal throwable (outside the port contract) as `Unavailable`; a fatal one is
    * never caught.
    */
  private[api] def guarded(
      op: => Either[EmbedError, Vector[Float]]
  ): Either[EmbedError, Vector[Float]] =
    try op
    catch {
      case scala.util.control.NonFatal(t) =>
        Left(EmbedError.Unavailable(s"the embedder threw $t (outside its port contract)"))
    }

  /** `single` with `embedAllCounted` sent through `batch`, an all-or-nothing request of many texts
    * (for example rag's `BatchEmbedder.embedBatch`): one call of `batch` per `embedAllCounted` call
    * with at least one text, none for no text.
    *   - `Right` with one vector per text: each text gets its vector (the loader still checks each
    *     one);
    *   - `Left(InvalidInput)` for several texts: the texts are embedded one by one with
    *     `single.embed`, so a valid text is never rejected for another text's fault and the invalid
    *     one is still found;
    *   - any other `Left` (`Transient`, `Unavailable`): that error for every text (the loader
    *     retries `Transient` texts and reports each failed text; none is dropped);
    *   - a `Right` with another number of vectors, `null`, or a non-fatal throwable: `Unavailable`
    *     for every text.
    *
    * Requests counted (P15-WO-04a): 1 for the `batch` call, plus 1 per text in the one-by-one
    * fallback (so 1 + n for a refused request of n texts); 0 for no text.
    */
  def batching(
      single: Embedder,
      batch: Vector[String] => Either[EmbedError, Vector[Vector[Float]]]
  ): Embedder = new Embedder {
    val modelId: String = single.modelId
    val dimension: Int = single.dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = single.embed(text)
    override def embedAllCounted(texts: Vector[String]): EmbedAllResult =
      if (texts.isEmpty) EmbedAllResult(Vector.empty, 0)
      else {
        val answer =
          try batch(texts)
          catch {
            case scala.util.control.NonFatal(t) =>
              Left(EmbedError.Unavailable(s"the embedder threw $t (outside its port contract)"))
          }
        answer match {
          case Right(vs) if vs != null && vs.size == texts.size =>
            EmbedAllResult(vs.map(Right(_)), 1)
          case Right(vs) =>
            val n = Option(vs).map(_.size.toString).getOrElse("no")
            EmbedAllResult(
              Vector.fill(texts.size)(
                Left(
                  EmbedError.Unavailable(
                    s"the embedder returned $n vectors for ${texts.size} texts (outside its port contract)"
                  )
                )
              ),
              1
            )
          case Left(EmbedError.InvalidInput(_)) if texts.size > 1 =>
            EmbedAllResult(texts.map(t => guarded(single.embed(t))), 1 + texts.size)
          case Left(e) => EmbedAllResult(Vector.fill(texts.size)(Left(e)), 1)
        }
      }
    override def toString: String = s"Embedder.batching($single)"
  }
}

/** The request bounds of one embedding model: at most `maxInputs` texts and at most `maxTextBytes`
  * UTF-8 bytes of input text per `Embedder.embedAllCounted` request. A single text is never split,
  * so a request always holds at least one text.
  */
final case class EmbedRequestLimits(maxInputs: Int, maxTextBytes: Long) {
  require(maxInputs >= 1 && maxTextBytes >= 1, "request bounds must be positive")
}

/** Request bounds of `Embedder.embedAllCounted` by embedding model ID (P15-WO-04; keyed by model
  * since P15-WO-04a, review P15-WO-04 finding 5, because the token limit is model-specific).
  *
  * Known models (exact model ID, no case folding):
  *   - `voyage-4-lite`, the configured embedding model: the Voyage embeddings API limits as read by
  *     the orchestrator on 2026-11-17 and quoted in work order P13B-B5
  *     (https://docs.voyageai.com/reference/embeddings-api; not fetched by storage-engineer): at
  *     most 1,000 inputs and at most 1M tokens per request. No tokenizer is available, so the token
  *     bound is enforced as 1,000,000 UTF-8 bytes of input text (a token covers at least one byte),
  *     the same stand-in rag's `VoyageEmbedder` uses.
  *
  * Any other model ID gets `UnknownModel`: ONE text per request, the behaviour before P15-WO-04. It
  * assumes nothing about an unknown provider's batch limits; a model is batched only after its
  * limits are quoted from its provider and added here. A single text is never split (at most
  * `EmbeddingDocument.MaxTextLength` UTF-16 characters, at most 3 UTF-8 bytes each, so at most
  * 24,576 bytes).
  */
object EmbedLimits {

  /** `voyage-4-lite`: 1,000 inputs and 1M tokens (as 1,000,000 UTF-8 bytes) per request. */
  val VoyageFourLite: EmbedRequestLimits = EmbedRequestLimits(1000, 1000000L)

  /** The models whose request limits are known, by exact model ID. */
  val byModel: Map[String, EmbedRequestLimits] = Map("voyage-4-lite" -> VoyageFourLite)

  /** The conservative default for a model not in `byModel`: one text per request. */
  val UnknownModel: EmbedRequestLimits =
    EmbedRequestLimits(1, 3L * EmbeddingDocument.MaxTextLength)

  /** The bounds for `modelId`: its known limits, else `UnknownModel`. */
  def forModel(modelId: String): EmbedRequestLimits = byModel.getOrElse(modelId, UnknownModel)

  /** The most texts any known model takes per request (1,000): the upper bound of the loader's
    * `embedBatchSize` setting.
    */
  val MaxInputsPerRequest: Int = (byModel.values.map(_.maxInputs) ++ Seq(1)).max
}

/** Why a summary was not rendered into an embedding document. */
sealed trait RenderError {
  def detail: String
}

object RenderError {

  /** This summary cannot be rendered by the renderer's templates (for example a kind no template
    * covers, or a fact a template needs is absent): rejected as invalid input.
    */
  final case class InvalidInput(detail: String) extends RenderError

  /** A renderer fault: the summary is not rejected as input; its batch stays FAILED and is retried
    * by the next load.
    */
  final case class Failed(detail: String) extends RenderError
}

/** The text one vector embeds, as a renderer produced it from one `SemanticSummary`.
  *
  * @param summaryId
  *   the summary it was rendered from (`SemanticSummary.summaryId`)
  * @param templateId
  *   the deterministic template, `[a-z][a-z0-9-]{0,63}`
  * @param templateVersion
  *   the template version, at least 1; any wording change is a new version
  * @param text
  *   the rendered text: non-blank, at most `EmbeddingDocument.MaxTextLength` characters
  * @param textHash
  *   `Hashing.textHash(text)`; it is the `textHash` vector metadata and the embedding-reuse key
  */
final case class EmbeddingDocument(
    summaryId: String,
    templateId: String,
    templateVersion: Int,
    text: String,
    textHash: String
)

object EmbeddingDocument {
  given rw: ScholarPickler.ReadWriter[EmbeddingDocument] = ScholarPickler.macroRW

  /** Longest rendered text (the same bound as `SemanticSummary.MaxRenderedTextLength`). */
  val MaxTextLength: Int = SemanticSummary.MaxRenderedTextLength

  private val TemplateIdRe = "^[a-z][a-z0-9-]{0,63}$".r

  /** A document with its text hash computed. */
  def of(
      summaryId: String,
      templateId: String,
      templateVersion: Int,
      text: String
  ): EmbeddingDocument =
    EmbeddingDocument(summaryId, templateId, templateVersion, text, Hashing.textHash(text))

  /** The document Spark job 10 already rendered: the summary's own `renderedText` with its
    * template. Used when a load is given no renderer (the Phase 7 behaviour).
    */
  def ofSummary(s: SemanticSummary): EmbeddingDocument =
    of(s.summaryId, s.templateId, s.templateVersion, s.renderedText)

  /** True when every surrogate in `s` is paired (the text is valid UTF-16, so valid UTF-8). */
  private def wellFormed(s: String): Boolean = {
    var i = 0
    var ok = true
    while (ok && i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        ok = i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1)); i += 2
      } else { ok = !Character.isLowSurrogate(c); i += 1 }
    }
    ok
  }

  /** Problems of `doc` as the rendering of `summary`; empty when it may be embedded. */
  def problems(doc: EmbeddingDocument, summary: SemanticSummary): Vector[String] =
    if (doc == null) Vector("no document")
    else
      Vector(
        Option.when(summary != null && doc.summaryId != summary.summaryId)(
          "summaryId differs from the summary's"
        ),
        Option.when(doc.templateId == null || !TemplateIdRe.matches(doc.templateId))(
          "templateId must match [a-z][a-z0-9-]{0,63}"
        ),
        Option.when(doc.templateVersion < 1)("templateVersion must be at least 1"),
        Option.when(doc.text == null || doc.text.trim.isEmpty)("text must not be blank"),
        Option.when(doc.text != null && doc.text.length > MaxTextLength)(
          s"text is longer than $MaxTextLength characters"
        ),
        Option.when(doc.text != null && !wellFormed(doc.text))(
          "text contains an unpaired surrogate"
        ),
        Option.when(doc.text != null && doc.textHash != Hashing.textHash(doc.text))(
          "textHash is not the sha256 of the text"
        )
      ).flatten
}

/** One `SemanticSummary` (core) to the document its vector embeds (Phase 8 port; implemented by
  * rag-engineer with deterministic, versioned templates).
  *
  * Contract: pure and deterministic (the same summary always gives the same document; no model
  * call, no clock, no I/O); every value the text states comes from the summary's `facts`; the
  * returned document passes `EmbeddingDocument.problems` (a document that does not is rejected as
  * `DOCUMENT_INVALID`, a renderer fault, and its batch stays FAILED); `render` never throws (as a
  * guard only, the loader takes a non-fatal throwable, checked exceptions included, as
  * `RenderError.Failed`, so `RENDER_FAILED`, and never catches a fatal one).
  */
trait DocumentRenderer {
  def render(summary: SemanticSummary): Either[RenderError, EmbeddingDocument]
}

/** The authoritative document behind one vector, stored in ordinary S3 at the vector's `textRef`
  * (`semantic-context/<index>/<run>/<summary id>.json`) when the load used a `DocumentRenderer`:
  * the rendered document (the text that was embedded) and the summary it was rendered from, with
  * its facts and provenance, verbatim.
  *
  * Without a renderer (the Phase 7 behaviour) the object at `textRef` is the summary's own
  * `semantic-summary-v1` JSON line, whose `renderedText` is the embedded text. A reader tells the
  * two apart by the vector's `schemaVersion` metadata (`semantic-context-v1` or
  * `semantic-summary-v1`); in both, the vector's `textHash` is the sha256 of the embedded text.
  */
final case class SemanticContextDocument(
    schemaVersion: String,
    vectorKey: String,
    indexId: String,
    runId: String,
    document: EmbeddingDocument,
    summary: SemanticSummary
)

object SemanticContextDocument {
  given rw: ScholarPickler.ReadWriter[SemanticContextDocument] = ScholarPickler.macroRW

  val SchemaVersion: String = "semantic-context-v1"

  private def v(code: ViolationCode, path: String, message: String) =
    Vector(Violation(code, path, message))

  /** Every rule of the stored document: the schema version, a run ID, the vector key
    * `<runId>/<summaryId>`, a known index, a valid document of a valid summary.
    */
  given validator: Validator[SemanticContextDocument] = d =>
    (if (d.schemaVersion == SchemaVersion) Vector.empty
     else v(UNSUPPORTED_SCHEMA_VERSION, "schemaVersion", s"must be $SchemaVersion")) ++
      (if (IdFormat.isRunId(d.runId)) Vector.empty
       else v(MALFORMED_ID, "runId", "is not a run ID")) ++
      (if (VectorIndexes.ids.contains(d.indexId)) Vector.empty
       else v(INVALID_VALUE, "indexId", "is not one of the five vector indexes")) ++
      (if (d.summary != null && d.vectorKey == s"${d.runId}/${d.summary.summaryId}") Vector.empty
       else v(INCONSISTENT_RECORD, "vectorKey", "must be <runId>/<summaryId>")) ++
      EmbeddingDocument
        .problems(d.document, d.summary)
        .map(p => Violation(INCONSISTENT_RECORD, "document", p)) ++
      (if (d.summary == null) v(MISSING_FIELD, "summary", "is required")
       else
         summon[Validator[SemanticSummary]]
           .validate(d.summary)
           .map(x => x.copy(path = s"summary.${x.path}")))

  /** Reads and checks a stored document (`Contracts.read`). */
  def read(json: String): Either[Vector[Violation], SemanticContextDocument] =
    Contracts.read[SemanticContextDocument](json)

  /** Writes a checked document (`Contracts.write`). */
  def write(d: SemanticContextDocument): Either[Vector[Violation], String] = Contracts.write(d)
}
