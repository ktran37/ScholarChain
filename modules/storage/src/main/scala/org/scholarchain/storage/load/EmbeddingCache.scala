package org.scholarchain.storage.load

import java.nio.{ByteBuffer, ByteOrder}

import org.scholarchain.core.config.StorageConfig
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.S3Layout

/** Embedding reuse by (text hash, embedding model, dimension) (P8-WO-01 item 5).
  *
  * Store choice: ordinary S3, one create-only object per key at
  * `curated/embeddings/<model id>/<dimension>/<text sha256 hex>.f32` (`S3Layout.embeddingCache`),
  * not a DynamoDB table:
  *   - the key is the whole identity (text hash, model version, dimension) and the object is the
  *     embedding itself, so `ObjectStore.putIfAbsent` gives exactly the rule needed: written once,
  *     confirmed when identical, refused when different, never replaced;
  *   - a new DynamoDB table would need a new logical table in core's `config-v1` contract
  *     (`DynamoDbConfig.LogicalTableIds`, domain-engineer) and a new Terraform table; the curated
  *     bucket already exists and is configured;
  *   - size: `dimension` x 4 bytes (4,096 bytes at 1,024 dimensions), far below any S3 limit;
  *   - cost of a lookup is one GetObject per distinct text per pass (S3 has no batch read; a
  *     DynamoDB BatchGetItem would read 100 keys per call). That is acceptable at the bounded scale
  *     of this phase (10,000 texts: 10,000 reads per load) and is a stated trade-off.
  *
  * Format `embedding-f32le-v1`: the values as IEEE-754 float32, little-endian, nothing else.
  * `ObjectMeta.schemaVersion` names the format, `sha256` the bytes, `runId` the run that computed
  * it and `sourceRef` the semantic-context object of the text (provenance). A stored object of
  * another format, size or hash is `EMBEDDING_CACHE_INVALID` and is left as it is for a human.
  */
final class EmbeddingCache(
    store: ObjectStore,
    storage: StorageConfig,
    modelId: String,
    dimension: Int,
    retry: RetryPolicy,
    sleeper: Sleeper
) {

  /** Retried calls made so far (for the batch and entry counters). */
  var retries: Int = 0

  private def retried[A](op: => Either[StorageError, A]): Either[StorageError, A] = {
    val a = Retry.run(retry, sleeper)(op)
    retries += a.retries
    a.result
  }

  def key(textHash: String): Either[StorageError, ObjectKey] =
    S3Layout.embeddingCache(storage, modelId, dimension, textHash)

  private def failed(e: StorageError) = (RejectReason.EMBEDDING_CACHE_FAILED, e.message)

  /** The stored embedding of `textHash`, `None` when there is none, or why it cannot be used. */
  def lookup(textHash: String): Either[(RejectReason, String), Option[Vector[Float]]] =
    key(textHash).left.map(failed).flatMap { k =>
      retried(store.get(k)) match {
        case Left(StorageError.NotFound(_)) => Right(None)
        case Left(e)                        => Left(failed(e))
        case Right(o)                       => EmbeddingCache.decode(o, dimension).map(Some(_))
      }
    }

  /** Stores `data` for `textHash` (create-only). Returns the embedding now stored: `data`, or the
    * one another writer stored first (a lost race; the stored one wins and is used, so the cache
    * and the vectors agree).
    */
  def keep(
      textHash: String,
      data: Vector[Float],
      runId: String,
      sourceRef: String
  ): Either[(RejectReason, String), (Vector[Float], Boolean)] =
    key(textHash).left.map(failed).flatMap { k =>
      val bytes = EmbeddingCache.encode(data)
      val meta = ObjectMeta(
        RunFiles.sha256(bytes),
        bytes.length.toLong,
        Some(sourceRef),
        Some(runId),
        Some(EmbeddingCache.Format)
      )
      retried(store.putIfAbsent(k, bytes, meta)) match {
        case Right(PutOutcome.Created)                => Right((data, true))
        case Right(PutOutcome.Unchanged)              => Right((data, false))
        case Left(StorageError.ConditionFailed(_, _)) =>
          lookup(textHash).flatMap {
            case Some(stored) => Right((stored, false))
            case None         =>
              Left((RejectReason.EMBEDDING_CACHE_FAILED, s"${k.uri} refused but not readable"))
          }
        case Left(e) => Left(failed(e))
      }
    }
}

object EmbeddingCache {

  /** `ObjectMeta.schemaVersion` of a stored embedding. */
  val Format: String = "embedding-f32le-v1"

  def encode(v: Vector[Float]): Array[Byte] = {
    val b = ByteBuffer.allocate(4 * v.size).order(ByteOrder.LITTLE_ENDIAN)
    v.foreach(b.putFloat)
    b.array()
  }

  /** The embedding of a stored object, or why it is unusable. */
  def decode(o: StoredObject, dimension: Int): Either[(RejectReason, String), Vector[Float]] = {
    def bad(d: String) = Left((RejectReason.EMBEDDING_CACHE_INVALID, s"${o.key.uri}: $d"))
    if (!o.meta.schemaVersion.contains(Format)) bad(s"format is not $Format")
    else if (o.bytes.length != 4 * dimension)
      bad(s"${o.bytes.length} bytes, $dimension dimensions need ${4 * dimension}")
    else if (RunFiles.sha256(o.bytes) != o.meta.sha256) bad("sha256 does not match the bytes")
    else {
      val b = ByteBuffer.wrap(o.bytes).order(ByteOrder.LITTLE_ENDIAN)
      Right(Vector.fill(dimension)(b.getFloat))
    }
  }
}
