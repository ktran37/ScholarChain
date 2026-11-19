package org.scholarchain.rag.embedding

import org.scholarchain.storage.api.{EmbedError, Embedder}

/** An embedder that embeds many texts in one provider request where it can (P13B-B5; the embedding
  * worker uses it). Contract as `Embedder`, per text: the result has one vector per input, in input
  * order, each of exactly `dimension` finite values, not all zero; `embedBatch` never throws; one
  * failure fails the whole batch (the caller keeps every input for a later attempt).
  */
trait BatchEmbedder {
  def modelId: String
  def dimension: Int
  def embedBatch(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]]
}

object BatchEmbedder {

  /** A single-text `Embedder` as a `BatchEmbedder` (one call per text, in order). */
  def sequential(e: Embedder): BatchEmbedder = e match {
    case b: BatchEmbedder => b
    case _                =>
      new BatchEmbedder {
        val modelId: String = e.modelId
        val dimension: Int = e.dimension
        def embedBatch(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] =
          texts.foldLeft[Either[EmbedError, Vector[Vector[Float]]]](Right(Vector.empty)) {
            (acc, t) =>
              acc.flatMap(vs =>
                (try e.embed(t)
                catch {
                  case scala.util.control.NonFatal(_) =>
                    Left(EmbedError.Unavailable("the embedder threw"))
                }).map(vs :+ _)
              )
          }
      }
  }
}
