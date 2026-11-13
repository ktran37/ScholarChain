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
