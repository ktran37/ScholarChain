package org.scholarchain.rag.context

import java.nio.charset.StandardCharsets

import org.scholarchain.rag.embedding.{EmbeddingModelSpec, EmbeddingModels}
import org.scholarchain.storage.api.*

/** Why the document behind a vector was not obtained (P8-REPAIR-02). */
enum DocumentFault {

  /** The document could not be read: the `textRef` is missing, is not an `s3://bucket/key` pointer,
    * names an invalid object key, or the object store did not return the object. Admission label
    * `DOCUMENT_UNAVAILABLE`.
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

  /** The `semantic-context-v1` document at `textRef` (`s3://bucket/key`), read and checked; a
    * failure says whether the object could not be read (`Unavailable`) or was read and is not a
    * valid document (`Invalid`).
    */
  def get(objects: ObjectStore, textRef: String): Either[DocumentFault, SemanticContextDocument] =
    textRef match {
      case S3Uri(bucket, key) =>
        for {
          k <- ObjectKey.of(bucket, key).left.map(e => DocumentFault.Unavailable(e.message))
          o <- objects.get(k).left.map(e => DocumentFault.Unavailable(e.message))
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

/** Query-time semantic retrieval over the storageApi ports: embed the query with the configured
  * embedder, query each logical index (with an optional metadata filter, restricted to vectors of
  * the same embedding model), read each hit's document from its `textRef`, and build the bounded
  * `SemanticContext`.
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

  def retrieve(
      query: String,
      indexIds: Vector[String],
      topK: Int,
      filter: Option[MetadataFilter] = None,
      limits: SemanticContextLimits = SemanticContextLimits.Default
  ): Either[String, SemanticContext] =
    for {
      _ <- EmbeddingModels.check(spec, embedder)
      _ <- Either.cond(
        topK >= 1 && topK <= ServiceLimits.VectorQueryMaxTopK,
        (),
        s"topK must be within 1..${ServiceLimits.VectorQueryMaxTopK}"
      )
      q <- embedder.embed(query).left.map(e => s"query not embedded: ${e.detail}")
      sameModel = MetadataFilter.Eq("embeddingModel", MetadataValue.Str(spec.modelId))
      f = filter.fold(sameModel)(x => MetadataFilter.And(Vector(sameModel, x)))
      candidates <- indexIds.foldLeft[Either[String, Vector[Candidate]]](Right(Vector.empty)) {
        (acc, id) =>
          for {
            got <- acc
            name <- physicalName(id)
            matches <- index.query(name, q, topK, Some(f)).left.map(_.message)
          } yield got ++ matches.map { m =>
            val ref = m.metadata.get("textRef").collect { case MetadataValue.Str(x) => x }
            Candidate(
              id,
              m,
              ref
                .toRight(DocumentFault.Unavailable("metadata textRef is missing"))
                .flatMap(SemanticDocuments.get(objects, _))
            )
          }
      }
      ctx <- SemanticContextBuilder.build(spec.modelId, candidates, limits)
    } yield ctx
}
