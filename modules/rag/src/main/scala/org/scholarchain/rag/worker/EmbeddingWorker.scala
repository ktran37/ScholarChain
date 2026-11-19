package org.scholarchain.rag.worker

import java.util.concurrent.{Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong, AtomicReference}

import scala.collection.mutable
import scala.util.control.NonFatal

import org.scholarchain.core.config.ScholarChainConfig
import org.scholarchain.rag.embedding.BatchEmbedder
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{VectorIndexSpec, VectorIndexes}

/** Bounds of one embedding-worker run (all required to be within their ranges).
  *
  * @param maxReceives
  *   most `receive` calls of the run (1 to 100,000)
  * @param maxMessages
  *   most messages handled in the run (1 to 1,000,000)
  * @param receiveBatch
  *   messages asked for per receive (1 to 10, the SQS maximum): also the embedding batch size
  * @param waitSeconds
  *   long-poll wait (0 to 20)
  * @param visibilityTimeoutSeconds
  *   how long a received message stays hidden (30 to 43,200); it must exceed one batch's embedding
  *   and write time, else another receive may handle the same message (harmless: idempotent)
  * @param concurrency
  *   parallel receive-embed-write loops (1 to 8); the queue, embedder and index must be thread-safe
  *   for more than 1 (the SQS, Voyage and S3 Vectors adapters are). The course runs 1: above 1 the
  *   look-up-then-write of a key is not atomic (see `EmbeddingWorker`, review P13B-R5-09)
  * @param stopAfterEmptyReceives
  *   a loop stops after this many consecutive empty receives (1 to 100)
  */
final case class EmbeddingWorkerLimits(
    maxReceives: Int,
    maxMessages: Int,
    receiveBatch: Int = 10,
    waitSeconds: Int = 20,
    visibilityTimeoutSeconds: Int = 300,
    concurrency: Int = 1,
    stopAfterEmptyReceives: Int = 1
)

object EmbeddingWorkerLimits {
  def problems(l: EmbeddingWorkerLimits): Vector[String] = {
    def within(name: String, v: Int, lo: Int, hi: Int) =
      Option.when(v < lo || v > hi)(s"$name must be within $lo..$hi")
    if (l == null) Vector("no worker limits")
    else
      Vector(
        within("maxReceives", l.maxReceives, 1, 100000),
        within("maxMessages", l.maxMessages, 1, 1000000),
        within("receiveBatch", l.receiveBatch, 1, MessageQueue.MaxMessagesPerReceive),
        within("waitSeconds", l.waitSeconds, 0, MessageQueue.MaxWaitSeconds),
        within(
          "visibilityTimeoutSeconds",
          l.visibilityTimeoutSeconds,
          30,
          MessageQueue.MaxVisibilitySeconds
        ),
        within("concurrency", l.concurrency, 1, 8),
        within("stopAfterEmptyReceives", l.stopAfterEmptyReceives, 1, 100)
      ).flatten
  }
}

/** The counters and provenance of one run (one summary line for the batch entry in P13B-B6).
  *
  * Every received message ends in exactly one of: `written` (embedded, written, deleted),
  * `alreadyStored` (the same key, text hash and model were already in the index: deleted without a
  * call), or a failure, which is NOT deleted and returns to the queue after its visibility timeout;
  * after the queue's `maxReceiveCount` the queue's redrive policy moves it to the dead-letter
  * queue. `deleteFailed` counts messages whose work was done but whose delete failed (counted there
  * and not in `written` or `alreadyStored`; they are redelivered and then found `alreadyStored`).
  * `embedRefused` counts messages whose text the embedder refused as invalid input (embedded alone
  * after their batch was refused); `embedFailed` every other embedding failure. `embedRequests`
  * counts every embedder request, the per-text requests of an isolated batch included.
  */
final case class EmbeddingWorkerReport(
    codeVersion: String,
    queueName: String,
    deadLetterQueueName: String,
    embeddingModel: String,
    dimension: Int,
    indexes: Vector[String],
    receives: Long,
    receiveErrors: Long,
    received: Long,
    written: Long,
    alreadyStored: Long,
    invalid: Long,
    conflicts: Long,
    embedFailed: Long,
    embedRefused: Long,
    writeFailed: Long,
    deleteFailed: Long,
    embedRequests: Long,
    workerErrors: Long,
    stoppedBy: String
) {

  /** Messages handled without a failure. */
  def succeeded: Long = written + alreadyStored

  /** Messages left on the queue for a retry or the dead-letter queue. */
  def failed: Long = invalid + conflicts + embedFailed + embedRefused + writeFailed

  /** True when nothing failed: no message failure, no failed delete, no receive error, no worker
    * error.
    */
  def ok: Boolean = failed == 0 && deleteFailed == 0 && receiveErrors == 0 && workerErrors == 0

  def toJson: String = ujson.write(
    ujson.Obj(
      "event" -> "embedding_worker_run",
      "codeVersion" -> codeVersion,
      "queueName" -> queueName,
      "deadLetterQueueName" -> deadLetterQueueName,
      "embeddingModel" -> embeddingModel,
      "dimension" -> dimension,
      "indexes" -> ujson.Arr.from(indexes.map(ujson.Str(_))),
      "receives" -> receives.toDouble,
      "receiveErrors" -> receiveErrors.toDouble,
      "received" -> received.toDouble,
      "written" -> written.toDouble,
      "alreadyStored" -> alreadyStored.toDouble,
      "invalid" -> invalid.toDouble,
      "conflicts" -> conflicts.toDouble,
      "embedFailed" -> embedFailed.toDouble,
      "embedRefused" -> embedRefused.toDouble,
      "writeFailed" -> writeFailed.toDouble,
      "deleteFailed" -> deleteFailed.toDouble,
      "embedRequests" -> embedRequests.toDouble,
      "workerErrors" -> workerErrors.toDouble,
      "stoppedBy" -> stoppedBy,
      "ok" -> ok
    )
  )
}

/** The embedding worker (P13B-B5 item 5): a library entry, not a `main` (service-engineer adds the
  * `embedding` batch family in P13B-B6). It reads `embedding-job-v1` messages through
  * `MessageQueue`, embeds their texts with a `BatchEmbedder` (Voyage `input_type: document` in a
  * deployment), writes the vectors through `VectorIndex`, and deletes a message only after its
  * vector is stored. It never sends to any queue, never deletes a vector and never purges.
  *
  * Per receive (at most `receiveBatch` messages): parse each body (`EmbeddingJob.read`); refuse a
  * job for another model or whose metadata the index refuses; look up the jobs' keys (`get`, at
  * most 100 keys per call); a stored vector with the same text hash and model is `alreadyStored`
  * (deleted, no call: replay is idempotent), one with another hash or model is a conflict (never
  * overwritten); embed the rest in one batch (one Voyage request for up to 10 texts); check every
  * vector (dimension, finite, not all zero); write them per index (`putBatch`, at most 500); delete
  * each written message. Two messages with the same key and hash in one batch are embedded once.
  * Every failure leaves its message to the queue (`EmbeddingWorkerReport`). When the embedder
  * refuses the batch as `InvalidInput` (Voyage 400), each text is embedded alone (one request per
  * text), so only the refused messages stay on the queue (`embedRefused`) and their healthy
  * batchmates are written and deleted (review P13B-R5-08).
  *
  * Concurrency limit (review P13B-R5-09): the look-up (`get`) and the write (`putBatch`) of a key
  * are NOT atomic, because S3 Vectors has no conditional put. With `concurrency` above 1, or with
  * two worker tasks on one queue, two jobs for the same key with different texts in different
  * batches can both find the key not stored, and the later write wins; "a conflict is never
  * overwritten" holds only when one loop handles the queue. The course therefore runs ONE worker
  * task at `concurrency` 1 (a B6 deployment contract). Two copies of one job (same key and text)
  * stay harmless at any concurrency: they write the same vector. The counters are atomic, and
  * `stoppedBy` keeps the most severe reason of all loops (`StopRank`).
  */
final class EmbeddingWorker private (
    queue: MessageQueue,
    vectors: VectorIndex,
    embedder: BatchEmbedder,
    queueUrl: String,
    dlqUrl: String,
    specs: Map[String, VectorIndexSpec],
    physical: Map[String, String],
    limits: EmbeddingWorkerLimits
) {

  private val receives = new AtomicLong
  private val receiveErrors = new AtomicLong
  private val received = new AtomicLong
  private val written = new AtomicLong
  private val alreadyStored = new AtomicLong
  private val invalid = new AtomicLong
  private val conflicts = new AtomicLong
  private val embedFailed = new AtomicLong
  private val embedRefused = new AtomicLong
  private val writeFailed = new AtomicLong
  private val deleteFailed = new AtomicLong
  private val embedRequests = new AtomicLong
  private val workerErrors = new AtomicLong
  private val receivesLeft = new AtomicInteger(limits.maxReceives)
  private val messagesLeft = new AtomicInteger(limits.maxMessages)

  // review P13B-R5-09: every loop states why it stopped; the report keeps the most severe reason
  // (EmbeddingWorker.StopRank), whichever thread stops last, so concurrent loops cannot overwrite
  // one another's reason
  private val stopReason = new AtomicReference[String](null)
  private def stoppedBy_=(reason: String): Unit = {
    stopReason.updateAndGet(cur =>
      if (cur == null || EmbeddingWorker.StopRank(reason) > EmbeddingWorker.StopRank(cur)) reason
      else cur
    )
    ()
  }
  private def stoppedBy: String = Option(stopReason.get).getOrElse("EMPTY_QUEUE")

  private def name(url: String) = url.split('/').lastOption.getOrElse("")

  /** Runs until every loop stopped (empty queue, receive or message budget, or a permanent receive
    * error); returns the counters. Call once per instance.
    */
  def run(): EmbeddingWorkerReport = {
    if (limits.concurrency <= 1) loop()
    else {
      val pool = Executors.newFixedThreadPool(limits.concurrency)
      try {
        val fs =
          (1 to limits.concurrency).map(_ => pool.submit(new Runnable { def run(): Unit = loop() }))
        fs.foreach(f =>
          try f.get()
          catch { case NonFatal(_) => workerErrors.incrementAndGet(); () }
        )
      } finally {
        pool.shutdown()
        pool.awaitTermination(1, TimeUnit.MINUTES)
        ()
      }
    }
    report
  }

  def report: EmbeddingWorkerReport = EmbeddingWorkerReport(
    EmbeddingWorker.CodeVersion,
    name(queueUrl),
    name(dlqUrl),
    embedder.modelId,
    embedder.dimension,
    physical.toVector.sortBy(_._1).map(_._2),
    receives.get,
    receiveErrors.get,
    received.get,
    written.get,
    alreadyStored.get,
    invalid.get,
    conflicts.get,
    embedFailed.get,
    embedRefused.get,
    writeFailed.get,
    deleteFailed.get,
    embedRequests.get,
    workerErrors.get,
    stoppedBy
  )

  private def reserve(counter: AtomicInteger, want: Int): Int = {
    var got = 0
    var done = false
    while (!done) {
      val cur = counter.get
      val take = math.min(cur, want)
      if (take <= 0) done = true
      else if (counter.compareAndSet(cur, cur - take)) { got = take; done = true }
    }
    got
  }

  private def loop(): Unit = {
    var empties = 0
    var go = true
    while (go) {
      if (reserve(receivesLeft, 1) == 0) { stoppedBy = "RECEIVE_BUDGET"; go = false }
      else {
        val want = reserve(messagesLeft, limits.receiveBatch)
        if (want == 0) { stoppedBy = "MESSAGE_BUDGET"; go = false }
        else {
          receives.incrementAndGet()
          val got =
            try
              queue.receive(queueUrl, want, limits.waitSeconds, limits.visibilityTimeoutSeconds)
            catch { case NonFatal(_) => Left(StorageError.Transient("receive", "the queue threw")) }
          got match {
            case Left(e) =>
              messagesLeft.addAndGet(want)
              receiveErrors.incrementAndGet()
              if (!e.retryable) { stoppedBy = "RECEIVE_ERROR"; go = false }
            case Right(ms) =>
              if (ms.size < want) messagesLeft.addAndGet(want - ms.size)
              if (ms.isEmpty) {
                empties += 1
                if (empties >= limits.stopAfterEmptyReceives) {
                  stoppedBy = "EMPTY_QUEUE"; go = false
                }
              } else {
                empties = 0
                received.addAndGet(ms.size.toLong)
                try handle(ms)
                catch { case NonFatal(_) => workerErrors.incrementAndGet(); () }
              }
          }
        }
      }
    }
  }

  private def delete(m: ReceivedMessage): Boolean =
    (try queue.delete(queueUrl, m.receiptHandle)
    catch { case NonFatal(_) => Left(StorageError.Transient("delete", "the queue threw")) }) match {
      case Right(_) => true
      case Left(_)  => deleteFailed.incrementAndGet(); false
    }

  private def str(md: Map[String, MetadataValue], k: String): Option[String] =
    md.get(k).collect { case MetadataValue.Str(s) => s }

  private def okVector(v: Vector[Float]): Boolean =
    v != null && v.size == embedder.dimension && v.forall(x => !x.isNaN && !x.isInfinite) &&
      v.exists(_ != 0f)

  /** One received batch. */
  private def handle(ms: Vector[ReceivedMessage]): Unit = {
    // 1. parse and check each job
    val jobs =
      mutable.ArrayBuffer.empty[(ReceivedMessage, EmbeddingJob, Map[String, MetadataValue])]
    ms.foreach { m =>
      EmbeddingJob.read(m.body) match {
        case Left(_)                                          => invalid.incrementAndGet()
        case Right(j) if j.embeddingModel != embedder.modelId => invalid.incrementAndGet()
        case Right(j)                                         =>
          val spec = specs(j.index)
          val md = j.metadata ++ Map(
            "embeddingModel" -> MetadataValue.Str(embedder.modelId),
            "textHash" -> MetadataValue.Str(j.textHash)
          )
          if (!str(md, "documentType").contains(spec.documentType)) invalid.incrementAndGet()
          else if (VectorIndexes.checkMetadata(spec, md).isLeft) invalid.incrementAndGet()
          else jobs += ((m, j, md))
      }
    }
    // 2. look up the keys of each index (idempotency)
    val byIndex = jobs.toVector.groupBy(_._2.index)
    val pending =
      mutable.ArrayBuffer.empty[(ReceivedMessage, EmbeddingJob, Map[String, MetadataValue])]
    byIndex.toVector.sortBy(_._1).foreach { (ix, js) =>
      val keys = js.map(_._2.vectorKey).distinct
      val found = keys
        .grouped(ServiceLimits.VectorsPerGet)
        .foldLeft[Either[StorageError, Vector[VectorRecord]]](Right(Vector.empty)) { (acc, ks) =>
          acc.flatMap(done =>
            (try vectors.get(physical(ix), ks)
            catch { case NonFatal(_) => Left(StorageError.Transient("get", "the index threw")) })
              .map(done ++ _)
          )
        }
      found match {
        case Left(_)       => writeFailed.addAndGet(js.size.toLong)
        case Right(stored) =>
          val existing = stored.map(r => r.key -> r).toMap
          // keys whose jobs in this batch disagree on the text are conflicts
          val disagreeing = js
            .groupBy(_._2.vectorKey)
            .collect {
              case (k, group) if group.map(_._2.textHash).distinct.size > 1 => k
            }
            .toSet
          js.foreach { case t @ (m, j, _) =>
            existing.get(j.vectorKey) match {
              case Some(r)
                  if str(r.metadata, "textHash").contains(j.textHash) &&
                    str(r.metadata, "embeddingModel").contains(embedder.modelId) =>
                if (delete(m)) alreadyStored.incrementAndGet() else ()
              case Some(_)                                   => conflicts.incrementAndGet()
              case None if disagreeing.contains(j.vectorKey) => conflicts.incrementAndGet()
              case None                                      => pending += t
            }
          }
      }
    }
    if (pending.nonEmpty) {
      // 3. embed each distinct (key, text) once
      val distinct = pending.toVector.map(_._2).distinctBy(_.vectorKey)
      def embedOnce(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] = {
        embedRequests.incrementAndGet()
        try embedder.embedBatch(texts)
        catch { case NonFatal(_) => Left(EmbedError.Unavailable("the embedder threw")) }
      }
      def usable(vs: Vector[Vector[Float]], n: Int) =
        vs != null && vs.size == n && vs.forall(okVector)
      // by vector key: Right(vector), or Left(true) for a text the embedder refused as invalid
      // input, Left(false) for any other embedding failure
      val outcome: Map[String, Either[Boolean, Vector[Float]]] =
        embedOnce(distinct.map(_.text)) match {
          case Right(vs) if usable(vs, distinct.size) =>
            distinct.map(_.vectorKey).zip(vs.map(Right(_))).toMap
          case Left(_: EmbedError.InvalidInput) if distinct.size > 1 =>
            // review P13B-R5-08: one refused text must not fail its healthy batchmates (they
            // would be received, embedded and billed again, and could reach the dead-letter
            // queue); embed each text alone, so only the refused one stays on the queue
            distinct.map { j =>
              j.vectorKey -> (embedOnce(Vector(j.text)) match {
                case Right(vs) if usable(vs, 1)       => Right(vs.head)
                case Left(_: EmbedError.InvalidInput) => Left(true)
                case _                                => Left(false)
              })
            }.toMap
          case Left(_: EmbedError.InvalidInput) => distinct.map(_.vectorKey -> Left(true)).toMap
          case _                                => distinct.map(_.vectorKey -> Left(false)).toMap
        }
      val ready = pending.toVector.filter(t => outcome(t._2.vectorKey).isRight)
      pending.foreach { t =>
        outcome(t._2.vectorKey) match {
          case Left(true)  => embedRefused.incrementAndGet()
          case Left(false) => embedFailed.incrementAndGet()
          case Right(_)    => ()
        }
      }
      // 4. write per index, then delete the messages of each written index
      ready.groupBy(_._2.index).toVector.sortBy(_._1).foreach { (ix, js) =>
        val records = js
          .distinctBy(_._2.vectorKey)
          .map((_, j, md) => VectorRecord(j.vectorKey, outcome(j.vectorKey).toOption.get, md))
        val put = records
          .grouped(ServiceLimits.VectorsPerPut)
          .foldLeft[Either[StorageError, Unit]](Right(())) { (acc, batch) =>
            acc.flatMap(_ =>
              try vectors.putBatch(physical(ix), batch)
              catch {
                case NonFatal(_) => Left(StorageError.Transient("put", "the index threw"))
              }
            )
          }
        put match {
          case Right(_) =>
            js.foreach((m, _, _) => if (delete(m)) written.incrementAndGet() else ())
          case Left(_) => writeFailed.addAndGet(js.size.toLong)
        }
      }
    }
  }

  override def toString: String =
    s"EmbeddingWorker(${name(queueUrl)}, ${embedder.modelId}/${embedder.dimension}, $limits)"
}

object EmbeddingWorker {

  /** `/2` (P13B-B5 repair 01): per-message isolation on `InvalidInput` (`embedRefused`), and the
    * most severe stop reason of concurrent loops in `stoppedBy`.
    */
  val CodeVersion: String = "rag-embedding-worker/2"

  /** The severity of a stop reason: a receive error outranks a budget, a budget outranks an empty
    * queue. With concurrency 1 the one loop's reason is reported, as before.
    */
  val StopRank: Map[String, Int] =
    Map("EMPTY_QUEUE" -> 0, "MESSAGE_BUDGET" -> 1, "RECEIVE_BUDGET" -> 2, "RECEIVE_ERROR" -> 3)
      .withDefaultValue(4)

  /** The worker for `config`, or why it cannot run: the queue URLs (`queues.embeddingQueueUrl` and
    * `queues.embeddingDlqUrl`, both required and different), the embedder (its model must be
    * `models.embeddingModel` and its dimension `s3Vectors.dimension`), the index definitions
    * (`s3Vectors.dimension`, `distanceMetric` cosine) and their physical names, and the limits.
    */
  def create(
      config: ScholarChainConfig,
      queue: MessageQueue,
      vectors: VectorIndex,
      embedder: BatchEmbedder,
      limits: EmbeddingWorkerLimits
  ): Either[String, EmbeddingWorker] =
    if (config == null) Left("no configuration")
    else if (queue == null || vectors == null || embedder == null)
      Left("the worker needs a message queue, a vector index and an embedder")
    else {
      val lp = EmbeddingWorkerLimits.problems(limits)
      if (lp.nonEmpty) Left(lp.mkString("; "))
      else
        for {
          q <- config.queues.embeddingQueueUrl.toRight("queues.embeddingQueueUrl is required")
          d <- config.queues.embeddingDlqUrl.toRight("queues.embeddingDlqUrl is required")
          _ <- Either.cond(q != d, (), "the embedding queue and its dead-letter queue must differ")
          _ <- Either.cond(
            embedder.modelId == config.models.embeddingModel,
            (),
            "the embedder is not models.embeddingModel"
          )
          dim <- config.s3Vectors.dimension.toRight("s3Vectors.dimension is required")
          _ <- Either.cond(
            embedder.dimension == dim,
            (),
            "the embedder dimension is not s3Vectors.dimension"
          )
          metric <- config.s3Vectors.distanceMetric
            .flatMap(DistanceMetric.fromConfig)
            .toRight("s3Vectors.distanceMetric must be cosine")
          defs <- VectorIndexes.definitions(dim, metric).left.map(_.message)
          names <- defs
            .map(s => VectorIndexes.physicalName(s.id, config.s3Vectors.indexes).map(s.id -> _))
            .foldLeft[Either[StorageError, Vector[(String, String)]]](Right(Vector.empty))(
              (acc, x) => acc.flatMap(v => x.map(v :+ _))
            )
            .left
            .map(_.message)
        } yield new EmbeddingWorker(
          queue,
          vectors,
          embedder,
          q,
          d,
          defs.map(s => s.id -> s).toMap,
          names.toMap,
          limits
        )
    }
}
