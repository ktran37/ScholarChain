package org.scholarchain.rag.worker

import java.nio.charset.StandardCharsets

import scala.util.Try

import org.scholarchain.core.{Hashing, IdFormat}
import org.scholarchain.storage.api.{
  EmbeddingDocument,
  MessageAttribute,
  MetadataValue,
  OutgoingMessage
}
import org.scholarchain.storage.api.schema.VectorIndexes

/** One embedding job: the body of one message on the embedding queue (`embedding-job-v1`, schema
  * file `prompts/schemas/embedding-job-v1.schema.json`; P13B-B5 item 5, the Phase 12 follow-up).
  * The queue is the one at `queues.embeddingQueueUrl` (env
  * `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL`, P13B-B3); its dead-letter queue is
  * `queues.embeddingDlqUrl`.
  *
  * @param jobId
  *   the producer's ID of the job, 1 to 128 characters of `[A-Za-z0-9._:-]` (logged, never used as
  *   a key)
  * @param index
  *   the logical vector index, one of `VectorIndexes.ids`
  * @param vectorKey
  *   the stable vector key `<runId>/<summaryId>` (the loader's key): the worker's idempotency key
  * @param embeddingModel
  *   the model the producer expects (`models.embeddingModel`); the worker refuses another
  * @param text
  *   the text to embed (the rendered `EmbeddingDocument.text`), 1 to 8,192 characters
  * @param textHash
  *   `Hashing.textHash(text)`
  * @param metadata
  *   the vector's metadata except `embeddingModel` and `textHash`, which the worker sets; it must
  *   hold `documentType` (the index's), `runId`, `summaryId`, `textRef` and `schemaVersion`, and
  *   pass `VectorIndexes.checkMetadata` for the index
  */
final case class EmbeddingJob(
    jobId: String,
    index: String,
    vectorKey: String,
    embeddingModel: String,
    text: String,
    textHash: String,
    metadata: Map[String, MetadataValue]
)

object EmbeddingJob {

  val SchemaVersion: String = "embedding-job-v1"

  /** The message attribute every job carries (`schemaVersion`). */
  val SchemaAttribute: String = "schemaVersion"

  /** Metadata keys every job must carry (the semantic retriever reads them). */
  val RequiredMetadata: Vector[String] =
    Vector("documentType", "runId", "summaryId", "textRef", "schemaVersion")

  /** Metadata keys the worker sets itself; a job that carries them is refused. */
  val WorkerMetadata: Vector[String] = Vector("embeddingModel", "textHash")

  private val JobIdRe = "^[A-Za-z0-9._:-]{1,128}$".r
  private val Keys =
    Set(
      "schemaVersion",
      "jobId",
      "index",
      "vectorKey",
      "embeddingModel",
      "text",
      "textHash",
      "metadata"
    )

  /** A job with its text hash computed and the key `<runId>/<summaryId>`. */
  def of(
      jobId: String,
      index: String,
      runId: String,
      summaryId: String,
      embeddingModel: String,
      text: String,
      metadata: Map[String, MetadataValue]
  ): EmbeddingJob =
    EmbeddingJob(
      jobId,
      index,
      s"$runId/$summaryId",
      embeddingModel,
      text,
      Hashing.textHash(text),
      metadata
    )

  private def value(v: MetadataValue): ujson.Value = v match {
    case MetadataValue.Str(s)      => ujson.Str(s)
    case MetadataValue.Num(d)      => ujson.Num(d)
    case MetadataValue.Flag(b)     => ujson.Bool(b)
    case MetadataValue.StrList(xs) => ujson.Arr.from(xs.map(ujson.Str(_)))
  }

  /** The message body (keys in schema order, metadata keys sorted). */
  def write(j: EmbeddingJob): String =
    ujson.write(
      ujson.Obj(
        "schemaVersion" -> SchemaVersion,
        "jobId" -> j.jobId,
        "index" -> j.index,
        "vectorKey" -> j.vectorKey,
        "embeddingModel" -> j.embeddingModel,
        "text" -> j.text,
        "textHash" -> j.textHash,
        "metadata" -> ujson.Obj.from(j.metadata.toVector.sortBy(_._1).map((k, v) => k -> value(v)))
      )
    )

  /** The message a producer sends (standard queue: no group or deduplication ID). */
  def message(j: EmbeddingJob): OutgoingMessage =
    OutgoingMessage(write(j), Map(SchemaAttribute -> MessageAttribute.Text(SchemaVersion)))

  private def readValue(v: ujson.Value): Option[MetadataValue] = v match {
    case ujson.Str(s)                                          => Some(MetadataValue.Str(s))
    case ujson.Num(d) if !d.isNaN && !d.isInfinite             => Some(MetadataValue.Num(d))
    case ujson.Bool(b)                                         => Some(MetadataValue.Flag(b))
    case ujson.Arr(xs) if xs.forall(_.isInstanceOf[ujson.Str]) =>
      Some(MetadataValue.StrList(xs.toVector.map(_.str)))
    case _ => None
  }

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

  /** Parses and checks one message body. The `Left` is a fixed rule code (`EMBEDDING_JOB_<RULE>`),
    * never message text.
    */
  def read(body: String): Either[String, EmbeddingJob] =
    Try(ujson.read(body)).toOption match {
      case Some(o: ujson.Obj) =>
        def s(k: String): Option[String] = o.value.get(k).collect { case ujson.Str(x) => x }
        if (o.value.keySet.toSet != Keys) Left("EMBEDDING_JOB_KEYS")
        else if (!s("schemaVersion").contains(SchemaVersion)) Left("EMBEDDING_JOB_SCHEMA_VERSION")
        else
          (
            s("jobId"),
            s("index"),
            s("vectorKey"),
            s("embeddingModel"),
            s("text"),
            s("textHash"),
            o("metadata")
          ) match {
            case (
                  Some(id),
                  Some(ix),
                  Some(key),
                  Some(model),
                  Some(text),
                  Some(hash),
                  md: ujson.Obj
                ) =>
              val meta = md.value.toVector.map((k, v) => k -> readValue(v))
              if (!JobIdRe.matches(id)) Left("EMBEDDING_JOB_ID")
              else if (!VectorIndexes.ids.contains(ix)) Left("EMBEDDING_JOB_INDEX")
              else if (
                model.isEmpty || model
                  .getBytes(StandardCharsets.UTF_8)
                  .length > VectorIndexes.MaxModelIdBytes
              )
                Left("EMBEDDING_JOB_MODEL")
              else if (
                text.trim.isEmpty || text.length > EmbeddingDocument.MaxTextLength || !wellFormed(
                  text
                )
              ) Left("EMBEDDING_JOB_TEXT")
              else if (hash != Hashing.textHash(text)) Left("EMBEDDING_JOB_TEXT_HASH")
              else if (meta.exists(_._2.isEmpty)) Left("EMBEDDING_JOB_METADATA_TYPE")
              else {
                val m = meta.map((k, v) => k -> v.get).toMap
                def str(k: String) = m.get(k).collect { case MetadataValue.Str(x) => x }
                if (WorkerMetadata.exists(m.contains)) Left("EMBEDDING_JOB_METADATA_RESERVED")
                else if (RequiredMetadata.exists(k => str(k).forall(_.isEmpty)))
                  Left("EMBEDDING_JOB_METADATA_REQUIRED")
                else if (!str("runId").exists(IdFormat.isRunId)) Left("EMBEDDING_JOB_RUN_ID")
                else if (!str("runId").zip(str("summaryId")).exists((r, sid) => key == s"$r/$sid"))
                  Left("EMBEDDING_JOB_VECTOR_KEY")
                else Right(EmbeddingJob(id, ix, key, model, text, hash, m))
              }
            case _ => Left("EMBEDDING_JOB_FIELD_TYPES")
          }
      case _ => Left("EMBEDDING_JOB_NOT_JSON_OBJECT")
    }
}
