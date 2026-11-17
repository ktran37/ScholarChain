package org.scholarchain.rag.context

import java.nio.charset.StandardCharsets

import org.scholarchain.core.IdFormat
import org.scholarchain.rag.embedding.{EmbeddingModelSpec, EmbeddingModels}
import org.scholarchain.storage.api.*

/** Why the document behind a vector was not obtained (P8-REPAIR-02). */
enum DocumentFault {

  /** The document could not be read: the `textRef` is missing, is not an `s3://bucket/key` pointer,
    * names an invalid object key, or the object store did not return the object. Admission label
    * `DOCUMENT_UNAVAILABLE`. `SemanticDocuments.get` gives fixed text only (`StorageFaultTexts` or
    * "textRef is not an s3:// pointer"), never a storage error message (Phase 11 repair 15).
    */
  case Unavailable(detail: String)

  /** The object was read, but its bytes are not a valid `semantic-context-v1` document (not JSON,
    * another shape, or a rule broken, for example a `vectorKey` that is not `<run>/<summary>`).
    * Admission label `DOCUMENT_INVALID`.
    */
  case Invalid(detail: String)

  def detail: String

  /** The admission rejection reason for this fault. */
  def reason: String = this match {
    case Unavailable(_) => "DOCUMENT_UNAVAILABLE"
    case Invalid(_)     => "DOCUMENT_INVALID"
  }
}

/** Reads the authoritative document behind a vector from its ordinary S3 pointer. */
object SemanticDocuments {

  private val S3Uri = "^s3://([^/]+)/(.+)$".r

  /** Fixed texts of a document that could not be read (Phase 11 repair 15, P11-R08-3d-2). */
  val InvalidKeyText: String = "textRef names an invalid object key"
  val NotFoundText: String = "the object store has no object at textRef"
  val TransientText: String = "the object store read failed (retryable)"
  val RefusedText: String = "the object store refused the read"

  /** Every fixed text a storage failure can give; part of `rag-port-failure/1`, which the audit
    * names when a rejected hit states one (Phase 11 repair 18, P11-R2-03).
    */
  val StorageFaultTexts: Vector[String] =
    Vector(InvalidKeyText, NotFoundText, TransientText, RefusedText)

  /** The fixed text of an object-store failure, chosen by its kind only. The store's own message
    * (with a live adapter: the provider's error text, which can name the account and the role ARN)
    * is never used: the detail goes into `RejectedHit.detail`, which is part of the synthesis input
    * sent to the language model (Phase 11 repair 15, P11-R08-3d-2; the rule P11-R1-01 applied to
    * provider errors).
    */
  private def storageFault(e: StorageError): DocumentFault =
    DocumentFault.Unavailable(e match {
      case _: StorageError.NotFound  => NotFoundText
      case _: StorageError.Transient => TransientText
      case _                         => RefusedText
    })

  /** The `semantic-context-v1` document at `textRef` (`s3://bucket/key`), read and checked; a
    * failure says whether the object could not be read (`Unavailable`, with a fixed text from
    * `StorageFaultTexts` when the key is invalid or the store failed, never the store's message) or
    * was read and is not a valid document (`Invalid`).
    */
  def get(objects: ObjectStore, textRef: String): Either[DocumentFault, SemanticContextDocument] =
    textRef match {
      case S3Uri(bucket, key) =>
        for {
          k <- ObjectKey.of(bucket, key).left.map(_ => DocumentFault.Unavailable(InvalidKeyText))
          o <- objects.get(k).left.map(storageFault)
          d <- SemanticContextDocument
            .read(new String(o.bytes, StandardCharsets.UTF_8))
            .left
            .map(vs =>
              DocumentFault.Invalid(vs.take(2).map(v => s"${v.path} ${v.code}").mkString(", "))
            )
        } yield d
      case _ => Left(DocumentFault.Unavailable("textRef is not an s3:// pointer"))
    }

  /** `get` with the fault's detail only (for callers that need no label). */
  def fetch(objects: ObjectStore, textRef: String): Either[String, SemanticContextDocument] =
    get(objects, textRef).left.map(_.detail)
}

/** One index to query, with its own optional metadata filter. */
final case class IndexRequest(indexId: String, filter: Option[MetadataFilter] = None)

/** Query-time semantic retrieval over the storageApi ports: embed the query with the configured
  * embedder, query each logical index (with an optional metadata filter, ALWAYS also restricted to
  * vectors of the same embedding model AND of the active run, `runId` metadata equal to the active
  * run ID: Phase 7 condition 3 and Phase 8 review round 1 finding 6), read each hit's document from
  * its `textRef`, and build the bounded `SemanticContext`, which checks the run a second time.
  *
  * @param physicalName
  *   logical index ID to the configured physical index name (`VectorIndexes.physicalName`)
  */
final class SemanticRetriever(
    index: VectorIndex,
    objects: ObjectStore,
    embedder: Embedder,
    spec: EmbeddingModelSpec,
    physicalName: String => Either[String, String]
) {

  /** Every index in `indexIds` with the same optional filter, limited to the run `runId`. */
  def retrieveInRun(
      query: String,
      runId: String,
      indexIds: Vector[String],
      topK: Int,
      filter: Option[MetadataFilter] = None,
      limits: SemanticContextLimits = SemanticContextLimits.Default
  ): Either[String, SemanticContext] =
    retrieveEach(query, runId, indexIds.map(IndexRequest(_, filter)), topK, limits)

  /** Each index with its own filter; every query is also filtered by model and active run. The
    * failure is the fixed text of `retrieveEachTyped`'s failure (Phase 11 repair 16).
    */
  def retrieveEach(
      query: String,
      runId: String,
      requests: Vector[IndexRequest],
      topK: Int,
      limits: SemanticContextLimits = SemanticContextLimits.Default
  ): Either[String, SemanticContext] =
    retrieveEachTyped(query, runId, requests, topK, limits).left.map(_.text)

  /** `retrieveEach` with a typed failure (`rag-port-failure/1`, Phase 11 repair 16). A failure is
    * chosen by its kind only: the embedder's `detail`, the vector index's `message`, the
    * physical-name lookup's text and the context builder's text are never kept, because with a live
    * adapter they are the provider's error text (P11-R1-01, P11-R08-3d-2).
    */
  def retrieveEachTyped(
      query: String,
      runId: String,
      requests: Vector[IndexRequest],
      topK: Int,
      limits: SemanticContextLimits = SemanticContextLimits.Default
  ): Either[SemanticFailure, SemanticContext] =
    for {
      _ <- EmbeddingModels.check(spec, embedder).left.map(_ => SemanticFailure.EMBEDDER_MISMATCH)
      _ <- Either.cond(IdFormat.isRunId(runId), (), SemanticFailure.RUN_ID_INVALID)
      _ <- Either.cond(
        topK >= 1 && topK <= ServiceLimits.VectorQueryMaxTopK,
        (),
        SemanticFailure.TOP_K_OUT_OF_RANGE
      )
      q <- embedder.embed(query).left.map(SemanticFailure.ofEmbed)
      sameModel = MetadataFilter.Eq("embeddingModel", MetadataValue.Str(spec.modelId))
      sameRun = MetadataFilter.Eq("runId", MetadataValue.Str(runId))
      candidates <- requests.foldLeft[Either[SemanticFailure, Vector[Candidate]]](
        Right(Vector.empty)
      ) { (acc, r) =>
        val f = MetadataFilter.And(Vector(sameModel, sameRun) ++ r.filter.toVector)
        for {
          got <- acc
          name <- physicalName(r.indexId).left.map(_ => SemanticFailure.INDEX_NAME_INVALID)
          matches <- index.query(name, q, topK, Some(f)).left.map(SemanticFailure.ofIndex)
        } yield got ++ matches.map { m =>
          val ref = m.metadata.get("textRef").collect { case MetadataValue.Str(x) => x }
          Candidate(
            r.indexId,
            m,
            ref
              .toRight(DocumentFault.Unavailable("metadata textRef is missing"))
              .flatMap(SemanticDocuments.get(objects, _))
          )
        }
      }
      ctx <- SemanticContextBuilder
        .build(spec.modelId, runId, candidates, limits)
        .left
        .map(_ => SemanticFailure.CONTEXT_INVALID)
    } yield ctx
}
