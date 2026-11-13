package org.scholarchain.rag.context

import org.scholarchain.core.*
import org.scholarchain.rag.embedding.EmbeddingTemplates
import org.scholarchain.storage.api.*

/** One retrieved vector and the document read from its `textRef`, or why it was not obtained (the
  * fault decides the label: `DOCUMENT_UNAVAILABLE` or `DOCUMENT_INVALID`).
  */
final case class Candidate(
    indexId: String,
    matched: VectorMatch,
    document: Either[DocumentFault, SemanticContextDocument]
)

/** Builds the bounded `SemanticContext` from retrieved vectors (P8-WO-02 item 5).
  *
  * A vector is admitted only when its metadata, the document at its `textRef` and the template
  * agree. Rejection reasons:
  *   - `METADATA_INVALID`: a required metadata key (`textRef`, `textHash`, `summaryId`,
  *     `embeddingModel`, `documentType`, `templateId`, `templateVersion`) is missing, or the
  *     distance is not finite;
  *   - `MODEL_MISMATCH`: the vector was embedded by another model than the query;
  *   - `DOCUMENT_UNAVAILABLE`: the document at `textRef` could not be read (no or a non-S3
  *     `textRef`, an invalid object key, or the object store did not return it;
  *     `DocumentFault.Unavailable`);
  *   - `DOCUMENT_INVALID`: the object was read but is not a valid `semantic-context-v1` document
  *     (`DocumentFault.Invalid`, from `SemanticDocuments.get`), or a document passed in directly
  *     fails the validator;
  *   - `KEY_MISMATCH`: its vector key, index or summary ID differs from the vector's;
  *   - `TEXT_HASH_MISMATCH`: its embedded text is not the text the vector was made from (the same
  *     key never silently refers to other text);
  *   - `TEMPLATE_UNSUPPORTED`: its template is not one of `EmbeddingTemplates.all` (for example a
  *     Phase 7 vector of Spark's own text, which states metrics), so no excerpt is shown;
  *   - `TEMPLATE_MISMATCH`: the template named in metadata or the document does not re-render the
  *     stored text from the stored summary.
  *
  * Ordering: ascending distance, then index ID, then key; the first of a repeated (index, key) is
  * kept. Bounds: at most `maxHits` hits and `maxBytes` of JSON (later hits are counted in
  * `omittedHits`); at most `maxRejected` rejections listed, details cut to 160 characters.
  */
object SemanticContextBuilder {

  private val DetailChars = 160

  def build(
      queryModel: String,
      candidates: Vector[Candidate],
      limits: SemanticContextLimits = SemanticContextLimits.Default
  ): Either[String, SemanticContext] =
    if (queryModel == null || queryModel.trim.isEmpty) Left("query embedding model is required")
    else if (SemanticContextLimits.problems(limits).nonEmpty)
      Left(SemanticContextLimits.problems(limits).mkString("; "))
    else {
      val ordered = candidates
        .filter(c => c != null && c.matched != null)
        .sortBy(c =>
          (
            if (c.matched.distance.isNaN) Double.MaxValue else c.matched.distance,
            c.indexId,
            c.matched.key
          )
        )
        .distinctBy(c => (c.indexId, c.matched.key))
      val results = ordered.map(c => admit(queryModel, c, limits))
      val accepted = results.collect { case Right(h) => h }
      val rejected = results.collect { case Left(r) => r }
      val shownRejected = rejected.take(limits.maxRejected)
      val empty = SemanticContext(
        SemanticContext.SchemaVersion,
        SemanticContext.Authority,
        SemanticContext.Rule,
        queryModel,
        Vector.empty,
        accepted.size,
        shownRejected,
        rejected.size - shownRejected.size
      )
      val filled = accepted.take(limits.maxHits).foldLeft((empty, true)) { case ((ctx, open), h) =>
        if (!open) (ctx, false)
        else {
          val next = ctx.copy(
            hits = ctx.hits :+ h.copy(rank = ctx.hits.size + 1),
            omittedHits = ctx.omittedHits - 1
          )
          if (SemanticContext.bytes(next) <= limits.maxBytes) (next, true) else (ctx, false)
        }
      }
      Right(filled._1)
    }

  private def cut(s: String, n: Int): String =
    if (s == null) "" else if (s.length <= n) s else s.take(n)

  private def reject(c: Candidate, reason: String, detail: String) =
    RejectedHit(c.matched.key, c.indexId, reason, cut(detail, DetailChars))

  /** The excerpt of `text` at most `max` characters: the whole text, or a prefix cut at a space
    * with `...` appended; never between the halves of a surrogate pair.
    */
  def excerpt(text: String, max: Int): (String, Boolean) =
    if (text.length <= max) (text, false)
    else {
      val room = max - 3
      val space = text.lastIndexOf(' ', room)
      val raw = if (space > room / 2) space else room
      val at = if (raw > 0 && Character.isHighSurrogate(text.charAt(raw - 1))) raw - 1 else raw
      (text.substring(0, at).stripTrailing + "...", true)
    }

  private def admit(
      model: String,
      c: Candidate,
      limits: SemanticContextLimits
  ): Either[RejectedHit, SemanticHit] = {
    val md = Option(c.matched.metadata).getOrElse(Map.empty)
    def str(k: String): Either[RejectedHit, String] =
      md.get(k)
        .collect { case MetadataValue.Str(x) if x != null => x }
        .toRight(reject(c, "METADATA_INVALID", s"metadata $k is missing"))
    def num(k: String): Either[RejectedHit, Double] =
      md.get(k)
        .collect { case MetadataValue.Num(x) => x }
        .toRight(reject(c, "METADATA_INVALID", s"metadata $k is missing"))
    def check(ok: Boolean, reason: String, detail: => String): Either[RejectedHit, Unit] =
      if (ok) Right(()) else Left(reject(c, reason, detail))
    for {
      textRef <- str("textRef")
      textHash <- str("textHash")
      summaryId <- str("summaryId")
      vectorModel <- str("embeddingModel")
      documentType <- str("documentType")
      templateId <- str("templateId")
      templateVersion <- num("templateVersion")
      _ <- check(
        !c.matched.distance.isNaN && !c.matched.distance.isInfinite,
        "METADATA_INVALID",
        "distance is not finite"
      )
      _ <- check(
        vectorModel == model,
        "MODEL_MISMATCH",
        s"vector model $vectorModel, query model $model"
      )
      doc <- Option(c.document)
        .getOrElse(Left(DocumentFault.Unavailable("no document")))
        .left
        .map(e =>
          Option(e).fold(reject(c, "DOCUMENT_UNAVAILABLE", "no fault detail"))(f =>
            reject(c, f.reason, f.detail)
          )
        )
      _ <- summon[Validator[SemanticContextDocument]].validate(doc) match {
        case vs if vs.nonEmpty =>
          Left(
            reject(
              c,
              "DOCUMENT_INVALID",
              vs.take(2).map(v => s"${v.path} ${v.code}").mkString(", ")
            )
          )
        case _ => Right(())
      }
      _ <- check(
        doc.vectorKey == c.matched.key && doc.indexId == c.indexId &&
          doc.summary.summaryId == summaryId,
        "KEY_MISMATCH",
        "the document names another vector key, index or summary"
      )
      _ <- check(
        doc.document.textHash == textHash,
        "TEXT_HASH_MISMATCH",
        "the document's embedded text is not the text this vector was made from"
      )
      _ <- check(
        doc.document.templateId == templateId &&
          doc.document.templateVersion.toDouble == templateVersion,
        "TEMPLATE_MISMATCH",
        "metadata and document name different templates"
      )
      _ <- check(
        EmbeddingTemplates.all.exists(t =>
          t.id == doc.document.templateId && t.version == doc.document.templateVersion
        ),
        "TEMPLATE_UNSUPPORTED",
        s"${doc.document.templateId}/${doc.document.templateVersion} is not an embedding template"
      )
      rendering <- EmbeddingTemplates
        .render(doc.summary)
        .left
        .map(e => reject(c, "TEMPLATE_MISMATCH", e.detail))
      _ <- check(
        rendering.document == doc.document,
        "TEMPLATE_MISMATCH",
        "the template does not re-render the stored text from the stored summary"
      )
      evidenceId <- StableIds
        .evidenceId(
          EvidenceType.PROFILE_SUMMARY,
          doc.summary.provenance.sourceDataset,
          doc.summary.summaryId,
          doc.summary.provenance.sourceVersion,
          doc.document.textHash
        )
        .left
        .map(v => reject(c, "DOCUMENT_INVALID", v.message))
    } yield {
      val (text, truncated) = excerpt(doc.document.text, limits.maxExcerptChars)
      SemanticHit(
        rank = 0,
        vectorKey = c.matched.key,
        indexId = c.indexId,
        documentType = documentType,
        summaryId = summaryId,
        kind = doc.summary.kind,
        subjectIds = doc.summary.subjectIds,
        window = doc.summary.window.map(_.label),
        excerpt = text,
        excerptTruncated = truncated,
        textRef = textRef,
        textHash = textHash,
        embeddingModel = vectorModel,
        templateId = templateId,
        templateVersion = doc.document.templateVersion,
        retrievalDistance = BigDecimal(c.matched.distance)
          .setScale(6, BigDecimal.RoundingMode.HALF_EVEN)
          .toDouble,
        evidenceId = evidenceId,
        sourceEvidenceIds = doc.summary.sourceEvidenceIds,
        withheldFacts = rendering.withheldFacts,
        fetchFrom = MetricPointers.forSummary(doc.summary, rendering.withheldFacts)
      )
    }
  }
}
