package org.scholarchain.rag.worker

import munit.FunSuite

import org.scholarchain.core.Hashing
import org.scholarchain.core.config.{ModelsConfig, QueuesConfig}
import org.scholarchain.rag.InMemoryVectorIndex
import org.scholarchain.rag.clients.*
import org.scholarchain.rag.embedding.{BatchEmbedder, LocalHashEmbedder}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemoryMessageQueue
import org.scholarchain.storage.api.schema.VectorIndexes

/** P13B-B5 item 5: the embedding worker over the in-memory `MessageQueue` and `VectorIndex`. */
class EmbeddingWorkerSpec extends FunSuite {

  import ClientFixtures.*

  private val Queue = "http://127.0.0.1:9324/000000000000/t-embedding"
  private val Dlq = "http://127.0.0.1:9324/000000000000/t-embedding-dlq"
  private val Run = "run-0123456789abcdef0123456789abcdef"

  private val cfg =
    config(queues = QueuesConfig(Some(Queue), Some(Dlq)))

  private val local = LocalHashEmbedder.of(256).toOption.get

  /** A counting embedder over the local one, that can be made to fail. */
  final class Counting(var fail: Boolean = false) extends BatchEmbedder {
    val modelId: String = local.modelId
    val dimension: Int = 256
    @volatile var batches: Vector[Int] = Vector.empty
    def embedBatch(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] =
      synchronized {
        batches = batches :+ texts.size
        if (fail) Left(EmbedError.Transient("down"))
        else BatchEmbedder.sequential(local).embedBatch(texts)
      }
  }

  private def specs = VectorIndexes.definitions(256, DistanceMetric.COSINE).toOption.get

  private def job(
      summary: String,
      text: String,
      index: String = VectorIndexes.ResearcherProfile
  ) = {
    val documentType = specs.find(_.id == index).get.documentType
    EmbeddingJob.of(
      s"job-$summary",
      index,
      Run,
      summary,
      local.modelId,
      text,
      Map(
        "documentType" -> MetadataValue.Str(documentType),
        "runId" -> MetadataValue.Str(Run),
        "summaryId" -> MetadataValue.Str(summary),
        "textRef" -> MetadataValue.Str(s"s3://t-rag/semantic-context/$index/$Run/$summary.json"),
        "schemaVersion" -> MetadataValue.Str("semantic-context-v1"),
        "sourceDataset" -> MetadataValue.Str("dblp"),
        "sourceVersion" -> MetadataValue.Str("dblp-2026-11"),
        "templateId" -> MetadataValue.Str("researcher-profile"),
        "templateVersion" -> MetadataValue.Num(1)
      )
    )
  }

  private final class Clock { @volatile var now = 0L; val f: () => Long = () => now }

  private def setup(
      embedder: BatchEmbedder = new Counting,
      limits: EmbeddingWorkerLimits =
        EmbeddingWorkerLimits(maxReceives = 20, maxMessages = 100, waitSeconds = 0)
  ) = {
    val clock = new Clock
    val q = new InMemoryMessageQueue(Set(Queue, Dlq), clock.f)
    val ix = new InMemoryVectorIndex(specs)
    def worker() = EmbeddingWorker.create(cfg, q, ix, embedder, limits).fold(e => fail(e), identity)
    (q, ix, clock, () => worker())
  }

  private def send(q: MessageQueue, j: EmbeddingJob): Unit =
    q.send(Queue, EmbeddingJob.message(j)).fold(e => fail(e.message), _ => ())

  test("the message codec round-trips and the schema attribute is set") {
    val j = job("rs-1", "Researcher profile: Example Person A. Topics: graph mining.")
    assertEquals(EmbeddingJob.read(EmbeddingJob.write(j)), Right(j))
    assertEquals(
      EmbeddingJob.message(j).attributes,
      Map("schemaVersion" -> MessageAttribute.Text("embedding-job-v1"))
    )
    assertEquals(j.vectorKey, s"$Run/rs-1")
    assertEquals(j.textHash, Hashing.textHash(j.text))
    val o = ujson.read(EmbeddingJob.write(j)).obj
    Vector(
      "text" -> ujson.Str("other"),
      "schemaVersion" -> ujson.Str("embedding-job-v2"),
      "index" -> ujson.Str("unknown-index"),
      "vectorKey" -> ujson.Str("other/key"),
      "extra" -> ujson.Str("x")
    ).foreach { (k, v) =>
      val m = ujson.Obj.from(o.toVector); m(k) = v
      assert(EmbeddingJob.read(ujson.write(m)).isLeft, k)
    }
    val reserved = j.copy(metadata = j.metadata + ("textHash" -> MetadataValue.Str(j.textHash)))
    assertEquals(
      EmbeddingJob.read(EmbeddingJob.write(reserved)),
      Left("EMBEDDING_JOB_METADATA_RESERVED")
    )
    val noRef = j.copy(metadata = j.metadata - "textRef")
    assertEquals(
      EmbeddingJob.read(EmbeddingJob.write(noRef)),
      Left("EMBEDDING_JOB_METADATA_REQUIRED")
    )
    assertEquals(EmbeddingJob.read("not json"), Left("EMBEDDING_JOB_NOT_JSON_OBJECT"))
  }

  test("success: every job is embedded in one batch, written with its metadata, and deleted") {
    val e = new Counting
    val (q, ix, _, worker) = setup(e)
    val jobs = (1 to 3).map(i => job(s"rs-$i", s"Researcher profile number $i on graph mining"))
    jobs.foreach(send(q, _))
    val rep = worker().run()
    assertEquals((rep.received, rep.written, rep.failed, rep.ok), (3L, 3L, 0L, true))
    assertEquals(e.batches, Vector(3))
    assertEquals(q.bodies(Queue), Vector.empty)
    assertEquals(ix.count(VectorIndexes.ResearcherProfile), 3)
    val stored = ix.get(VectorIndexes.ResearcherProfile, Vector(s"$Run/rs-2")).toOption.get.single
    assertEquals(stored.metadata("embeddingModel"), MetadataValue.Str(local.modelId))
    assertEquals(stored.metadata("textHash"), MetadataValue.Str(jobs(1).textHash))
    assertEquals(stored.data, local.embed(jobs(1).text).toOption.get)
    assertEquals(rep.stoppedBy, "EMPTY_QUEUE")
    val js = ujson.read(rep.toJson).obj
    assertEquals(js("codeVersion").str, "rag-embedding-worker/2")
    assertEquals(js("queueName").str, "t-embedding")
    assertEquals(js("deadLetterQueueName").str, "t-embedding-dlq")
  }

  test(
    "failure does not delete: an embedding failure leaves every message for the queue's redrive"
  ) {
    val e = new Counting(fail = true)
    val (q, ix, clock, worker) = setup(e)
    (1 to 2).foreach(i => send(q, job(s"rs-$i", s"text number $i")))
    val rep = worker().run()
    assertEquals((rep.embedFailed, rep.written, rep.ok), (2L, 0L, false))
    assertEquals(q.bodies(Queue).size, 2)
    assertEquals(ix.count(VectorIndexes.ResearcherProfile), 0)
    // after the visibility timeout the messages come back (receiveCount 2), as SQS redrive expects
    clock.now = 301000L
    e.fail = false
    val again = worker().run()
    assertEquals(again.written, 2L)
    assertEquals(q.bodies(Queue), Vector.empty)
  }

  /** Refuses (InvalidInput) any batch that holds a text containing `bad`, like a Voyage 400. */
  final class Refusing(bad: String) extends BatchEmbedder {
    val modelId: String = local.modelId
    val dimension: Int = 256
    @volatile var batches: Vector[Vector[String]] = Vector.empty
    def embedBatch(texts: Vector[String]): Either[EmbedError, Vector[Vector[Float]]] =
      synchronized {
        batches = batches :+ texts
        if (texts.exists(_.contains(bad))) Left(EmbedError.InvalidInput("refused"))
        else BatchEmbedder.sequential(local).embedBatch(texts)
      }
  }

  test(
    "P13B-R5-08: one refused text fails alone; its healthy batchmates are embedded alone, written and deleted"
  ) {
    val e = new Refusing("BAD")
    val (q, ix, clock, worker) = setup(e)
    val texts = Vector("profile one", "profile BAD two", "profile three", "profile four")
    texts.zipWithIndex.foreach((t, i) => send(q, job(s"rs-$i", t)))
    val rep = worker().run()
    assertEquals(
      (rep.received, rep.written, rep.embedRefused, rep.embedFailed, rep.failed),
      (4L, 3L, 1L, 0L, 1L)
    )
    // one refused batch request, then one request per text
    assertEquals(e.batches.map(_.size), Vector(4, 1, 1, 1, 1))
    assertEquals(rep.embedRequests, 5L)
    assertEquals(ix.count(VectorIndexes.ResearcherProfile), 3)
    // only the refused message is left on the queue
    assertEquals(q.bodies(Queue).size, 1)
    assert(q.bodies(Queue).head.contains("profile BAD two"))
    assertEquals(ujson.read(rep.toJson)("embedRefused").num, 1.0)
    // redelivered alone, it is refused again in one request and its batchmates are not re-embedded
    clock.now = 301000L
    val again = worker().run()
    assertEquals((again.received, again.embedRefused, again.written), (1L, 1L, 0L))
    assertEquals(e.batches.drop(5).map(_.size), Vector(1))
    // a single refused text is not embedded twice
    val e2 = new Refusing("BAD")
    val (q2, _, _, worker2) = setup(e2)
    send(q2, job("rs-1", "BAD only"))
    val r2 = worker2().run()
    assertEquals((r2.embedRefused, r2.embedRequests, e2.batches.size), (1L, 1L, 1))
  }

  test("P13B-R5-09: stoppedBy keeps the most severe stop reason of concurrent loops") {
    assertEquals(EmbeddingWorker.StopRank("RECEIVE_ERROR"), 3)
    assert(EmbeddingWorker.StopRank("RECEIVE_BUDGET") > EmbeddingWorker.StopRank("EMPTY_QUEUE"))
    assert(EmbeddingWorker.StopRank("MESSAGE_BUDGET") > EmbeddingWorker.StopRank("EMPTY_QUEUE"))
    // 4 loops, receive budget 6, 100 messages: some loops stop on the budget; whichever thread
    // stops last, the report states the budget, never EMPTY_QUEUE
    final class Locked(inner: MessageQueue) extends MessageQueue {
      def send(u: String, m: OutgoingMessage) = synchronized(inner.send(u, m))
      def receive(u: String, n: Int, w: Int, v: Int) = synchronized(inner.receive(u, n, w, v))
      def delete(u: String, h: String) = synchronized(inner.delete(u, h))
      def changeVisibility(u: String, h: String, t: Int) =
        synchronized(inner.changeVisibility(u, h, t))
    }
    (1 to 5).foreach { _ =>
      val inner = new InMemoryMessageQueue(Set(Queue, Dlq))
      val q = new Locked(inner)
      (1 to 100).foreach(i => send(q, job(s"rs-$i", s"profile text $i")))
      val ix = new InMemoryVectorIndex(specs)
      val w = EmbeddingWorker
        .create(
          cfg,
          q,
          new InMemoryLockedIndex(ix),
          new Counting,
          EmbeddingWorkerLimits(6, 1000, receiveBatch = 2, waitSeconds = 0, concurrency = 4)
        )
        .fold(e => fail(e), identity)
      val rep = w.run()
      assertEquals(rep.receives, 6L)
      assertEquals(rep.stoppedBy, "RECEIVE_BUDGET")
    }
  }

  final class InMemoryLockedIndex(inner: VectorIndex) extends VectorIndex {
    def describe(i: String) = synchronized(inner.describe(i))
    def putBatch(i: String, v: Vector[VectorRecord]) = synchronized(inner.putBatch(i, v))
    def get(i: String, k: Vector[String]) = synchronized(inner.get(i, k))
    def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) =
      synchronized(inner.query(i, e, k, f))
  }

  test("an invalid message, a job for another model and a write failure are not deleted") {
    val (q, ix, _, worker) = setup()
    q.send(Queue, OutgoingMessage("{not json")).fold(e => fail(e.message), identity)
    send(q, job("rs-9", "some text").copy(embeddingModel = "voyage-4-lite"))
    val wrongType = job("rs-8", "some text")
    send(
      q,
      wrongType.copy(metadata =
        wrongType.metadata + ("documentType" -> MetadataValue.Str("paper-abstract"))
      )
    )
    val rep = worker().run()
    assertEquals((rep.invalid, rep.written), (3L, 0L))
    assertEquals(q.bodies(Queue).size, 3)

    val failingIndex = new VectorIndex {
      def describe(i: String) = ix.describe(i)
      def putBatch(i: String, v: Vector[VectorRecord]) =
        Left(StorageError.Transient("put", "throttled"))
      def get(i: String, k: Vector[String]) = ix.get(i, k)
      def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) =
        ix.query(i, e, k, f)
    }
    val q2 = new InMemoryMessageQueue(Set(Queue, Dlq))
    send(q2, job("rs-1", "some text"))
    val w = EmbeddingWorker
      .create(cfg, q2, failingIndex, new Counting, EmbeddingWorkerLimits(5, 10, waitSeconds = 0))
      .fold(e => fail(e), identity)
    val r2 = w.run()
    assertEquals((r2.writeFailed, r2.written), (1L, 0L))
    assertEquals(q2.bodies(Queue).size, 1)
  }

  test(
    "replay is idempotent: a redelivered job is found stored and deleted without an embedding call"
  ) {
    val e = new Counting
    val (q, ix, _, worker) = setup(e)
    val j = job("rs-1", "Researcher profile on databases")
    send(q, j)
    assertEquals(worker().run().written, 1L)
    val before = ix.get(VectorIndexes.ResearcherProfile, Vector(j.vectorKey)).toOption.get
    send(q, j) // the same job delivered again (at-least-once)
    send(q, j)
    val rep = worker().run()
    assertEquals((rep.alreadyStored, rep.written, rep.ok), (2L, 0L, true))
    assertEquals(e.batches, Vector(1), "no second embedding call")
    assertEquals(ix.get(VectorIndexes.ResearcherProfile, Vector(j.vectorKey)).toOption.get, before)
    assertEquals(q.bodies(Queue), Vector.empty)
    // two copies in one batch are embedded once and both deleted
    val e2 = new Counting
    val (q2, ix2, _, worker2) = setup(e2)
    val k = job("rs-2", "another profile text")
    send(q2, k); send(q2, k)
    val r2 = worker2().run()
    assertEquals((r2.written, e2.batches), (2L, Vector(1)))
    assertEquals(ix2.count(VectorIndexes.ResearcherProfile), 1)
  }

  test(
    "a stored vector with another text under the same key is a conflict: never overwritten, not deleted"
  ) {
    val (q, ix, _, worker) = setup()
    val j = job("rs-1", "first text")
    send(q, j)
    worker().run()
    val before = ix.get(VectorIndexes.ResearcherProfile, Vector(j.vectorKey)).toOption.get
    send(q, job("rs-1", "a different text for the same key"))
    val rep = worker().run()
    assertEquals((rep.conflicts, rep.written, rep.ok), (1L, 0L, false))
    assertEquals(ix.get(VectorIndexes.ResearcherProfile, Vector(j.vectorKey)).toOption.get, before)
    assertEquals(q.bodies(Queue).size, 1)
  }

  test("bounds: maxReceives, maxMessages and receiveBatch hold") {
    val e = new Counting
    val limits =
      EmbeddingWorkerLimits(maxReceives = 2, maxMessages = 100, receiveBatch = 3, waitSeconds = 0)
    val (q, _, _, worker) = setup(e, limits)
    (1 to 10).foreach(i => send(q, job(s"rs-$i", s"text $i")))
    val rep = worker().run()
    assertEquals((rep.receives, rep.received, rep.stoppedBy), (2L, 6L, "RECEIVE_BUDGET"))
    assertEquals(e.batches, Vector(3, 3))
    val limits2 =
      EmbeddingWorkerLimits(maxReceives = 100, maxMessages = 4, receiveBatch = 3, waitSeconds = 0)
    val (q2, _, _, worker2) = setup(new Counting, limits2)
    (1 to 10).foreach(i => send(q2, job(s"rs-$i", s"text $i")))
    val r2 = worker2().run()
    assertEquals((r2.received, r2.stoppedBy), (4L, "MESSAGE_BUDGET"))
    assert(EmbeddingWorkerLimits.problems(EmbeddingWorkerLimits(0, 1)).nonEmpty)
    assert(EmbeddingWorkerLimits.problems(EmbeddingWorkerLimits(1, 1, receiveBatch = 11)).nonEmpty)
    assert(EmbeddingWorkerLimits.problems(EmbeddingWorkerLimits(1, 1, concurrency = 9)).nonEmpty)
  }

  test("concurrency 2 handles every message exactly once") {
    final class Locked(inner: MessageQueue) extends MessageQueue {
      def send(u: String, m: OutgoingMessage) = synchronized(inner.send(u, m))
      def receive(u: String, n: Int, w: Int, v: Int) = synchronized(inner.receive(u, n, w, v))
      def delete(u: String, h: String) = synchronized(inner.delete(u, h))
      def changeVisibility(u: String, h: String, t: Int) =
        synchronized(inner.changeVisibility(u, h, t))
    }
    final class LockedIndex(inner: VectorIndex) extends VectorIndex {
      def describe(i: String) = synchronized(inner.describe(i))
      def putBatch(i: String, v: Vector[VectorRecord]) = synchronized(inner.putBatch(i, v))
      def get(i: String, k: Vector[String]) = synchronized(inner.get(i, k))
      def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) =
        synchronized(inner.query(i, e, k, f))
    }
    val inner = new InMemoryMessageQueue(Set(Queue, Dlq))
    val q = new Locked(inner)
    val ix = new InMemoryVectorIndex(specs)
    (1 to 25).foreach(i => send(q, job(s"rs-$i", s"profile text $i")))
    val w = EmbeddingWorker
      .create(
        cfg,
        q,
        new LockedIndex(ix),
        new Counting,
        EmbeddingWorkerLimits(100, 100, receiveBatch = 4, waitSeconds = 0, concurrency = 2)
      )
      .fold(e => fail(e), identity)
    val rep = w.run()
    assertEquals((rep.written, rep.ok), (25L, true))
    assertEquals(ix.count(VectorIndexes.ResearcherProfile), 25)
    assertEquals(inner.bodies(Queue), Vector.empty)
  }

  test(
    "create refuses missing or equal queue URLs, another model, another dimension and bad limits"
  ) {
    val q = new InMemoryMessageQueue(Set(Queue, Dlq))
    val ix = new InMemoryVectorIndex(specs)
    val lim = EmbeddingWorkerLimits(1, 1)
    def c(
        conf: org.scholarchain.core.config.ScholarChainConfig,
        e: BatchEmbedder = new Counting,
        l: EmbeddingWorkerLimits = lim
    ) =
      EmbeddingWorker.create(conf, q, ix, e, l)
    assert(c(config()).left.exists(_.contains("queues.embeddingQueueUrl")))
    assert(
      c(config(queues = QueuesConfig(Some(Queue), None))).left
        .exists(_.contains("queues.embeddingDlqUrl"))
    )
    assert(
      c(config(queues = QueuesConfig(Some(Queue), Some(Queue)))).left
        .exists(_.contains("must differ"))
    )
    val voyageCfg =
      config(embedding = ModelsConfig.Voyage, queues = QueuesConfig(Some(Queue), Some(Dlq)))
    assert(c(voyageCfg).left.exists(_.contains("models.embeddingModel")))
    val dim512 = config(indexDimension = Some(512), queues = QueuesConfig(Some(Queue), Some(Dlq)))
    assert(c(dim512).left.exists(_.contains("dimension")))
    assert(c(cfg, l = EmbeddingWorkerLimits(0, 0)).isLeft)
    assert(c(cfg).isRight)
  }

  test(
    "end to end with the Voyage client on a local stub: one request per received batch, document input type"
  ) {
    val stub = new LocalStub(r => {
      val n = r.json("input").arr.size
      val items = (0 until n).map(i =>
        s"""{"object":"embedding","embedding":${ujson.write(
            ujson.Arr.from(Vector.tabulate(256)(k => ujson.Num(((k + i) % 5 + 1).toDouble)))
          )},"index":$i}"""
      )
      StubAnswer.json(
        200,
        s"""{"object":"list","data":[${items.mkString(",")}],"usage":{"total_tokens":9}}"""
      )
    })
    try {
      val sink = new ModelCallSink.Collecting
      val vcfg =
        config(
          embedding = ModelsConfig.Voyage,
          voyageUrl = stub.url,
          maxRetries = 0,
          queues = QueuesConfig(Some(Queue), Some(Dlq))
        )
      // built through ModelClients (the client constructors are package private, P13B-R5-11)
      val voyage = ModelClients
        .build(vcfg, reader(), ClientAccess.Stub(), sink)
        .fold(e => fail(e), identity)
        .documentEmbedder
      val q = new InMemoryMessageQueue(Set(Queue, Dlq))
      val ix = new InMemoryVectorIndex(specs)
      (1 to 3).foreach(i =>
        send(q, job(s"rs-$i", s"profile $i").copy(embeddingModel = "voyage-4-lite"))
      )
      val w = EmbeddingWorker
        .create(vcfg, q, ix, voyage, EmbeddingWorkerLimits(5, 10, waitSeconds = 0))
        .fold(e => fail(e), identity)
      val rep = w.run()
      assertEquals((rep.written, rep.ok), (3L, true))
      assertEquals(stub.requests.size, 1)
      assertEquals(stub.requests.head.json("input_type").str, "document")
      assertEquals(sink.records.single.inputCount, 3)
      val v = ix.get(VectorIndexes.ResearcherProfile, Vector(s"$Run/rs-1")).toOption.get.single
      assertEquals(v.metadata("embeddingModel"), MetadataValue.Str("voyage-4-lite"))
    } finally stub.close()
  }
}
