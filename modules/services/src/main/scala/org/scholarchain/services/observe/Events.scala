package org.scholarchain.services.observe

import scala.util.control.NonFatal

import org.scholarchain.core.config.S3VectorsIndexes
import org.scholarchain.rag.clients.ModelCallSink
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes

/** The structured log events the Phase 12 CloudWatch dashboards read (P13B-B6 item 5).
  *
  * Model usage: every provider HTTP request of the rag clients is ONE `model-call-log-v2` record
  * (`org.scholarchain.rag.clients.ModelCallLog`, `event = "model_call"`), written unchanged as one
  * JSON line to the task's log (`ModelUsageEvents.sink`). It carries `provider`, `modelId`, `task`,
  * `inputTokens`, `outputTokens`, the cache token counts, `latencyMs`, `outcome` and
  * `estimatedCostUsd`, the field names of the dashboard query `filter event = 'model_call' | stats
  * sum(inputTokens), sum(outputTokens), sum(estimatedCostUsd), count(*) by provider, modelId,
  * outcome` (`infra/terraform/modules/observability/main.tf`). It never holds a key, a prompt, an
  * input text or an answer. The $25 cost ledger is the sum of `estimatedCostUsd` over these records
  * (one per HTTP request), never the query audit (review P13B-R5-05).
  *
  * Vector client: every `VectorIndex` call of a live composition is one `vector_call` line
  * (`LoggedVectorIndex`, schema `vector-call-log-v1`).
  */
object ModelUsageEvents {

  /** The rag call sink that writes each record as one line through `line`. */
  def sink(line: String => Unit): ModelCallSink = ModelCallSink.lines(line)
}

/** One vector-client event (`vector-call-log-v1`).
  *
  * @param index
  *   the LOGICAL index ID (`researcher-profile`, ...) of the physical index called, or `unknown`;
  *   the physical name (a configuration value) is never logged
  * @param operation
  *   `describe`, `putBatch`, `get` or `query`
  * @param count
  *   items sent: vectors put, keys asked for, `topK` of a query, 1 for `describe`
  * @param resultCount
  *   items returned (records found, matches); 0 for a put, a describe or a failure
  * @param outcome
  *   `OK`, or the `StorageError` kind (`NotFound`, `Invalid`, `Transient`, `ConditionFailed`,
  *   `LimitExceeded`), or `THROWN`
  *
  * The dashboard widget (`infra/terraform/modules/observability/main.tf`, P13B-B7-FOLLOW-02) reads
  * `filter event = 'vector_call' | stats count(*), sum(resultCount), avg(latencyMs), pct(latencyMs,
  * 95) by index, operation, outcome` over the services, loader and embedding-worker log groups. The
  * former `status` field (a copy of `outcome` for the old widget, which grouped by it) is dropped
  * (P13B-B6-REPAIR-01): nothing reads it any more. The schema stays `vector-call-log-v1`: every
  * field a reader uses is unchanged.
  */
final case class VectorCallEvent(
    index: String,
    operation: String,
    count: Int,
    resultCount: Int,
    latencyMs: Long,
    outcome: String
) {
  def toJson: String = ujson.write(
    ujson.Obj(
      "schemaVersion" -> VectorCallEvent.SchemaVersion,
      "event" -> VectorCallEvent.Event,
      "index" -> index,
      "operation" -> operation,
      "count" -> count,
      "resultCount" -> resultCount,
      "latencyMs" -> latencyMs.toDouble,
      "outcome" -> outcome
    )
  )
}

object VectorCallEvent {
  val SchemaVersion: String = "vector-call-log-v1"
  val Event: String = "vector_call"

  /** The fixed outcome name of a result. */
  def outcomeOf(e: Either[StorageError, ?]): String = e match {
    case Right(_)                              => "OK"
    case Left(_: StorageError.NotFound)        => "NotFound"
    case Left(_: StorageError.Invalid)         => "Invalid"
    case Left(_: StorageError.Transient)       => "Transient"
    case Left(_: StorageError.ConditionFailed) => "ConditionFailed"
    case Left(_: StorageError.LimitExceeded)   => "LimitExceeded"
  }

  /** The logical index ID of a physical index name under `names`, else `unknown`. */
  def logicalOf(names: S3VectorsIndexes): String => String = {
    val m = VectorIndexes.ids
      .flatMap(id => VectorIndexes.physicalName(id, names).toOption.map(_ -> id))
      .toMap
    (physical: String) =>
      m.getOrElse(physical, if (VectorIndexes.ids.contains(physical)) physical else "unknown")
  }
}

/** A `VectorIndex` that writes one `vector_call` event per call through `line` and otherwise passes
  * every call through unchanged. A failing sink never fails a call. No vector, key, metadata value
  * or filter is logged.
  */
final class LoggedVectorIndex(
    underlying: VectorIndex,
    line: String => Unit,
    logical: String => String,
    nanoTime: () => Long = () => System.nanoTime()
) extends VectorIndex {

  private def timed[A](op: String, index: String, count: Int, found: A => Int)(
      f: => Either[StorageError, A]
  ): Either[StorageError, A] = {
    val start = nanoTime()
    val out =
      try f
      catch {
        case NonFatal(e) =>
          emit(
            VectorCallEvent(name(index), op, count, 0, (nanoTime() - start) / 1000000L, "THROWN")
          )
          throw e
      }
    emit(
      VectorCallEvent(
        name(index),
        op,
        count,
        out.fold(_ => 0, found),
        (nanoTime() - start) / 1000000L,
        VectorCallEvent.outcomeOf(out)
      )
    )
    out
  }

  private def name(index: String): String =
    try logical(index)
    catch { case NonFatal(_) => "unknown" }

  private def emit(e: VectorCallEvent): Unit =
    try line(e.toJson)
    catch { case NonFatal(_) => () }

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    timed[Option[VectorIndexDescription]]("describe", index, 1, _.size)(underlying.describe(index))

  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
    timed[Unit]("putBatch", index, Option(vectors).map(_.size).getOrElse(0), _ => 0)(
      underlying.putBatch(index, vectors)
    )

  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    timed[Vector[VectorRecord]]("get", index, Option(keys).map(_.size).getOrElse(0), _.size)(
      underlying.get(index, keys)
    )

  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]] =
    timed[Vector[VectorMatch]]("query", index, topK, _.size)(
      underlying.query(index, embedding, topK, filter)
    )
}
