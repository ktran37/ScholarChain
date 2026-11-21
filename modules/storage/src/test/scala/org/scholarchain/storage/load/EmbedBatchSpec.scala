package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-04 item 2 (Phase 14 human gate follow-up "batch the loader's Voyage calls"): the vector
  * load sends the texts of an embedding batch in requests within `LoadSettings.embedRequestLimits`
  * (`Embedder.embedAllCounted`). The vectors, keys, metadata and their order are those of the
  * one-by-one path; every text keeps its own outcome (a failed request rejects each of its texts,
  * none is dropped); `maxVectorsPerLoad` (`--max-vectors`) is unchanged. P15-WO-04a: the bounds are
  * keyed by the embedding model (`EmbedLimits.forModel`; these tests configure `voyage-4-lite`, the
  * deployed model, and an unknown model gets one text per request), and `embedCalls` counts
  * provider requests. All over the in-memory fakes on the real sample's 368 semantic summaries,
  * with a stand-in embedder named like the deployed model (SHA-256 vectors, not rag's or Voyage's).
  */
class EmbedBatchSpec extends FunSuite {

  /** The deployed embedding model ID, whose request limits are known (`EmbedLimits.byModel`). */
  private val Model = "voyage-4-lite"

  /** The stand-in vectors under `Model` (NOT Voyage's). */
  private val Hash: Embedder = new HashEmbedderOf(Model)

  /** The test settings with `Model` as the configured embedding model. */
  private def vs(): LoadSettings = settings().copy(embeddingModel = Model)

  private val key =
    ObjectKey.of("test-graph", "jsonl/semantic-summaries/part-00000.jsonl").toOption.get

  private lazy val sampleLines: Vector[JsonLine] = {
    val texts = jsonl("semantic-summaries").split("\n").toVector
    val b = bytes(texts.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    texts.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }

  private val physicalNames =
    Specs.map(s => s.id -> VectorIndexes.physicalName(s.id, IndexNames).toOption.get).toMap

  private def ledgerOf(f: Fakes) =
    new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => Now,
      RetryPolicy.Default,
      new RecordingSleeper
    )

  private def prepared(s: LoadSettings) =
    VectorLoad.prepare(sampleLines, Specs, physicalNames, s, RunId, None)

  private def ingest(
      f: Fakes,
      embedder: Embedder,
      s: LoadSettings,
      sleeper: Sleeper = new RecordingSleeper
  ): VectorBatches.IngestResult =
    VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledgerOf(f),
      RunId,
      prepared(s),
      embedder,
      s,
      sleeper,
      () => true
    )

  private def allVectors(f: Fakes): Vector[(String, Vector[VectorRecord])] =
    physicalNames.values.toVector.sorted.map(n => n -> f.vectors.vectors(n))

  private def ledgerBatches(f: Fakes, s: LoadSettings) =
    VectorBatches
      .plan(prepared(s), s.vectorBatchSize, Model, Dimension)
      .map(b => ledgerOf(f).getBatch(RunId, b.id).toOption.flatten.map(x => (x.status, x.members)))

  /** The stand-in embedder behind `Embedder.batching`: records the size of every request and
    * answers it with `answer` (by default the stand-in vectors, all or nothing like rag's
    * `BatchEmbedder.embedBatch`); `single` counts the one-by-one calls.
    */
  private final class Requests(
      answer: (Int, Vector[String]) => Option[Either[EmbedError, Vector[Vector[Float]]]] = (_, _) =>
        None,
      singleAnswer: String => Option[Either[EmbedError, Vector[Float]]] = _ => None,
      model: String = Model
  ) {
    var sizes: Vector[Int] = Vector.empty
    var texts: Vector[String] = Vector.empty
    var singles = 0

    /** The single-text embedder alone (the default, per-text `embedAllCounted`). */
    object single {
      var calls = 0
      val embedder: Embedder = new Embedder {
        val modelId: String = model
        val dimension: Int = Dimension
        def embed(t: String): Either[EmbedError, Vector[Float]] = {
          calls += 1; Hash.embed(t)
        }
      }
    }
    private val one: Embedder = new Embedder {
      val modelId: String = model
      val dimension: Int = Dimension
      def embed(t: String): Either[EmbedError, Vector[Float]] = {
        singles += 1
        singleAnswer(t).getOrElse(Hash.embed(t))
      }
    }
    val embedder: Embedder = Embedder.batching(
      one,
      ts => {
        sizes :+= ts.size
        texts ++= ts
        answer(sizes.size, ts).getOrElse(
          Right(ts.map(t => Hash.embed(t).toOption.get))
        )
      }
    )
  }

  private def counts(r: VectorBatches.IngestResult) =
    (r.counters.completed, r.counters.failed, r.counters.left)

  /** The reference: every batch loaded with one text per request. */
  private lazy val onePerRequest: (Fakes, VectorBatches.IngestResult, Requests) = {
    val f = fakes()
    val q = new Requests()
    val r = ingest(f, q.embedder, vs().copy(embedBatchSize = 1))
    (f, r, q)
  }

  test(
    "batched: the same vectors, keys, metadata and order as one text per request, in fewer requests"
  ) {
    val (ref, refResult, refRequests) = onePerRequest
    assertEquals(counts(refResult), (8, 0, 0))
    assert(refRequests.sizes.forall(_ == 1), refRequests.sizes)
    Vector(50, 7, 1000).foreach { n =>
      val f = fakes()
      val q = new Requests()
      val s = vs().copy(embedBatchSize = n)
      val r = ingest(f, q.embedder, s)
      assertEquals(counts(r), (8, 0, 0), s"embedBatchSize $n")
      assertEquals(allVectors(f), allVectors(ref), s"embedBatchSize $n: vectors differ")
      assertEquals(
        (r.written, r.rejected, r.counters.embedded),
        (refResult.written, refResult.rejected, refResult.counters.embedded),
        s"embedBatchSize $n"
      )
      assertEquals(ledgerBatches(f, s), ledgerBatches(ref, s), s"embedBatchSize $n")
      assertEquals(q.texts, refRequests.texts, s"embedBatchSize $n: texts in the same order")
      assert(q.sizes.forall(_ <= math.min(n, s.vectorBatchSize)), q.sizes)
      // a request never spans two embedding batches: at most one per batch of 50 at n >= 50
      if (n >= 50) assert(q.sizes.size <= 8, q.sizes)
      assertEquals(r.counters.embedCalls, q.sizes.size.toLong, "embedCalls counts requests")
      assertEquals(q.singles, 0)
    }
    // the unit-level one-by-one path (`VectorLoad.build`) gives the same keys and vectors
    val built = VectorLoad.build(
      sampleLines,
      Specs,
      physicalNames,
      vs(),
      RunId,
      Hash,
      new RecordingSleeper
    )
    val byKey = allVectors(ref).flatMap(_._2).map(v => v.key -> v.data).toMap
    assertEquals(built.candidates.map(c => c.record.key -> c.record.data).toMap, byKey)
  }

  test(
    "a failed request is reported, not dropped: each of its texts is EMBEDDING_FAILED, the batch is FAILED, and the next pass stores them"
  ) {
    val f = fakes()
    // the first request (all fresh texts of batch 0) fails as a whole, permanently
    val q = new Requests(answer =
      (n, _) => Option.when(n == 1)(Left(EmbedError.Unavailable("voyage: HTTP 403")))
    )
    val s = vs()
    val r1 = ingest(f, q.embedder, s)
    assertEquals(counts(r1), (7, 1, 0))
    val rejected = r1.rejected.map(_._2).filter(_.reason == RejectReason.EMBEDDING_FAILED)
    assert(rejected.size >= q.sizes.head, "one rejection per summary of the failed request")
    assert(rejected.forall(_.detail == "voyage: HTTP 403"), rejected.head.detail)
    assertEquals(
      r1.rejected.size - rejected.size,
      onePerRequest._2.rejected.size,
      "no other rejection"
    )
    val b0 = ledgerBatches(f, s).head
    assertEquals(b0.map(_._1), Some(RunLedger.Failed))
    // every line of batch 0 is accounted for: rejected, or a fold of a rejected line
    val batch0 = VectorBatches.plan(prepared(s), s.vectorBatchSize, Model, Dimension).head
    val ready0 = batch0.lines.count(_._2.isInstanceOf[LineOutcome.Ready])
    assertEquals(rejected.size, ready0, "no ready line of the failed batch is silently left out")
    // the next pass retries only batch 0 and ends with the one-by-one result
    val r2 = ingest(f, new Requests().embedder, s)
    assertEquals(counts(r2), (1, 0, 0))
    assertEquals(r2.counters.skipped, 7)
    assertEquals(allVectors(f), allVectors(onePerRequest._1))
  }

  test(
    "a transient request is sent again with the retry policy; still failing after 5 attempts, each text is EMBEDDING_FAILED"
  ) {
    val f = fakes()
    val q = new Requests(answer =
      (n, _) => Option.when(n <= 2)(Left(EmbedError.Transient("voyage: HTTP 429")))
    )
    val sleeper = new RecordingSleeper
    val r = ingest(f, q.embedder, vs(), sleeper)
    assertEquals(counts(r), (8, 0, 0))
    assertEquals(sleeper.slept.take(2), Vector(100L, 200L), "one wait per retried request")
    assertEquals(q.sizes.take(3), Vector.fill(3)(q.sizes.head), "the whole request is sent again")
    assertEquals(r.counters.embedCalls, q.sizes.size.toLong)
    assertEquals(allVectors(f), allVectors(onePerRequest._1))

    val g = fakes()
    val always =
      new Requests(answer = (_, _) => Some(Left(EmbedError.Transient("voyage: HTTP 429"))))
    val r2 = ingest(g, always.embedder, vs())
    assertEquals(counts(r2), (0, 8, 0))
    assert(
      always.sizes.size >= 8 && always.sizes.size % RetryPolicy.Default.maxAttempts == 0,
      s"5 attempts per request: ${always.sizes.size}"
    )
    val details = r2.rejected.map(_._2.detail).distinct
    assertEquals(details, Vector("transient after 5 attempts: voyage: HTTP 429"))
    assert(r2.rejected.forall(_._2.reason == RejectReason.EMBEDDING_FAILED))
    assertEquals(allVectors(g).flatMap(_._2), Vector.empty, "nothing is written without a vector")
  }

  test(
    "invalid input of a request of several texts: the texts are embedded one by one, only the invalid one is EMBEDDING_INPUT_INVALID"
  ) {
    val victim = prepared(vs()).collectFirst { case (_, LineOutcome.Ready(u)) =>
      u.document.text
    }.get
    val f = fakes()
    val q = new Requests(
      answer = (_, ts) =>
        Option.when(ts.contains(victim))(Left(EmbedError.InvalidInput("voyage: HTTP 400"))),
      singleAnswer =
        t => Option.when(t == victim)(Left(EmbedError.InvalidInput("text too long for the model")))
    )
    val r = ingest(f, q.embedder, vs())
    assertEquals(counts(r), (8, 0, 0), "an invalid input keeps its batch COMPLETED")
    val rejected = r.rejected.map(_._2).filter(_.reason == RejectReason.EMBEDDING_INPUT_INVALID)
    assertEquals(
      rejected.map(_.detail).distinct,
      Vector("text too long for the model"),
      "the single-text answer, not the request's"
    )
    assertEquals(r.rejected.size - rejected.size, onePerRequest._2.rejected.size)
    assert(q.singles >= q.sizes.head, "the refused request was embedded one text at a time")
    assertEquals(r.counters.embedCalls, q.sizes.size.toLong + q.singles.toLong, "1 + n requests")
    val stored = allVectors(f).flatMap(_._2).map(_.key).toSet
    val expected = allVectors(onePerRequest._1).flatMap(_._2).map(_.key).toSet
    assertEquals(stored, expected -- rejected.flatMap(_.key).toSet)
    assert(rejected.nonEmpty)
  }

  test(
    "an embedder breaking the embedAllCounted contract (wrong count, throws) is EMBEDDING_FAILED for every text of the request, counted as one request per text"
  ) {
    def run(e: Embedder) = {
      val f = fakes()
      (f, ingest(f, e, vs()))
    }
    var sent = 0L
    val short = new Embedder {
      val modelId: String = Model
      val dimension: Int = Dimension
      def embed(t: String) = Hash.embed(t)
      override def embedAllCounted(ts: Vector[String]) = {
        sent += ts.size; EmbedAllResult(ts.drop(1).map(Hash.embed), 1)
      }
    }
    val (f1, r1) = run(short)
    assertEquals(counts(r1), (0, 8, 0))
    assert(
      r1.rejected.forall(x =>
        x._2.reason == RejectReason.EMBEDDING_FAILED && x._2.detail
          .contains("outside its port contract")
      ),
      r1.rejected.head
    )
    assertEquals(allVectors(f1).flatMap(_._2), Vector.empty)
    assertEquals(r1.counters.embedCalls, sent, "outside the contract: one request per text sent")
    val throwing = new Embedder {
      val modelId: String = Model
      val dimension: Int = Dimension
      def embed(t: String) = Hash.embed(t)
      override def embedAllCounted(ts: Vector[String]) =
        throw new IllegalStateException("injected")
    }
    val (_, r2) = run(throwing)
    assertEquals(counts(r2), (0, 8, 0))
    assert(r2.rejected.forall(_._2.detail.contains("IllegalStateException: injected")))
    assertEquals(r2.counters.embedCalls, sent, "the same texts, the same count")
    // a negative request count is outside the contract too; the results themselves are kept
    val negative = new Embedder {
      val modelId: String = Model
      val dimension: Int = Dimension
      def embed(t: String) = Hash.embed(t)
      override def embedAllCounted(ts: Vector[String]) =
        EmbedAllResult(ts.map(Hash.embed), -3)
    }
    val (f3, r3) = run(negative)
    assertEquals(counts(r3), (8, 0, 0))
    assertEquals(allVectors(f3), allVectors(onePerRequest._1))
    assertEquals(r3.counters.embedCalls, r3.counters.embedded, "one request per text")
  }

  test(
    "embedCalls counts provider requests: one per batched request, plus each single-text call of the HTTP 400 fallback (1 + n), and one per text without a batch request"
  ) {
    // batched: one request per batch of at most 50 texts, no single call
    val q = new Requests()
    val r = ingest(fakes(), q.embedder, vs())
    assertEquals(q.singles, 0)
    assertEquals(r.counters.embedCalls, q.sizes.size.toLong)
    assert(q.sizes.size.toLong < r.counters.embedded, "fewer requests than texts")

    // the HTTP 400 fallback: the refused request (1) and each of its texts one by one (n)
    val victim = prepared(vs()).collectFirst { case (_, LineOutcome.Ready(u)) =>
      u.document.text
    }.get
    val fb = new Requests(answer =
      (_, ts) => Option.when(ts.contains(victim))(Left(EmbedError.InvalidInput("voyage: HTTP 400")))
    )
    val rf = ingest(fakes(), fb.embedder, vs())
    val refused = fb.sizes.head
    assert(refused > 1, "the refused request held several texts")
    assertEquals(fb.singles, refused, "one single-text call per text of the refused request")
    assertEquals(rf.counters.embedCalls, fb.sizes.size.toLong + fb.singles.toLong)
    assertEquals(rf.counters.embedCalls, r.counters.embedCalls + refused, "1 + n for that request")

    // the default embedAllCounted (no batch request): one request per text, as the embed calls
    val counting = new Requests().single
    val rd = ingest(fakes(), counting.embedder, vs())
    assertEquals(rd.counters.embedCalls, counting.calls.toLong)
    assertEquals(rd.counters.embedCalls, rd.counters.embedded)
  }

  test(
    "a model whose request limits are not known gets one text per request (the conservative default), whatever embedBatchSize says"
  ) {
    val unknown = "test-embedding-model-v1"
    assertEquals(EmbedLimits.forModel(unknown), EmbedLimits.UnknownModel)
    assertEquals(EmbedLimits.UnknownModel.maxInputs, 1)
    val s = settings().copy(embeddingModel = unknown, embedBatchSize = 50)
    assertEquals(LoadSettings.embedRequestLimits(s).maxInputs, 1)
    assertEquals(LoadSettings.embedRequestLimits(vs()).maxInputs, 50)
    assertEquals(LoadSettings.embedRequestLimits(vs().copy(embedBatchSize = 1000)).maxInputs, 1000)
    val q = new Requests(model = unknown)
    val f = fakes()
    val r = VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledgerOf(f),
      RunId,
      VectorLoad.prepare(sampleLines, Specs, physicalNames, s, RunId, None),
      q.embedder,
      s,
      new RecordingSleeper,
      () => true
    )
    assert(q.sizes.nonEmpty && q.sizes.forall(_ == 1), q.sizes)
    assertEquals(r.counters.embedCalls, q.sizes.size.toLong)
    assertEquals(r.counters.embedded, q.sizes.size.toLong)
  }

  test(
    "the bound: a request holds at most embedBatchSize texts and 1,000,000 UTF-8 bytes; the setting is checked"
  ) {
    def sizes(
        texts: Vector[String],
        n: Int,
        bytes: Long = EmbedLimits.VoyageFourLite.maxTextBytes
    ) =
      VectorLoad.embedRequests(texts, n, bytes).map(_.size)
    assertEquals(sizes(Vector.fill(120)("t"), 50), Vector(50, 50, 20))
    assertEquals(sizes(Vector.empty, 50), Vector.empty)
    // 8,192 three-byte characters = 24,576 bytes per text: 40 fit in 1,000,000 bytes
    val wide = Vector.fill(50)("€" * EmbeddingDocument.MaxTextLength)
    assertEquals(wide.head.getBytes(StandardCharsets.UTF_8).length, 24576)
    assertEquals(sizes(wide, 50), Vector(40, 10))
    assert(
      VectorLoad
        .embedRequests(wide, 50, EmbedLimits.VoyageFourLite.maxTextBytes)
        .forall(r =>
          r.map(i => wide(i).getBytes(StandardCharsets.UTF_8).length.toLong).sum <=
            EmbedLimits.VoyageFourLite.maxTextBytes
        )
    )
    // a single text is never split, even above the byte bound
    assertEquals(sizes(Vector("x" * 20, "y", "z" * 20), 50, 10), Vector(1, 1, 1))
    assertEquals(
      VectorLoad.embedRequests(Vector("a", "b", "c"), 2, 10).map(r => (r.start, r.end)),
      Vector((0, 2), (2, 3)),
      "consecutive, in order"
    )
    // the setting: 1..1,000 (the Voyage inputs-per-request limit); default 50
    def at(s: LoadSettings) = LoadSettings.check(s).left.map(r => (r.code, r.at))
    assertEquals(vs().embedBatchSize, 50)
    Vector(0, -1, EmbedLimits.MaxInputsPerRequest + 1).foreach(n =>
      assertEquals(
        at(vs().copy(embedBatchSize = n)),
        Left((RefusalCode.CONFIGURATION, "embedBatchSize")),
        n
      )
    )
    Vector(1, EmbedLimits.MaxInputsPerRequest).foreach(n =>
      assertEquals(at(vs().copy(embedBatchSize = n)).map(_ => ()), Right(()), n)
    )
    // in the loader: no request above the configured size
    val q = new Requests()
    ingest(fakes(), q.embedder, vs().copy(embedBatchSize = 3))
    assert(q.sizes.nonEmpty && q.sizes.forall(_ <= 3), q.sizes)
    assert(q.sizes.count(_ == 3) > 1)
  }

  test(
    "--max-vectors stays exact: a budget of 100 summaries processes the same 2 batches as one text per request and embeds nothing beyond them"
  ) {
    val s = vs().copy(maxVectorsPerLoad = 100)
    val plan = VectorBatches.plan(prepared(s), s.vectorBatchSize, Model, Dimension)
    val inBudget = plan
      .take(2)
      .flatMap(_.lines)
      .collect { case (_, LineOutcome.Ready(u)) =>
        u.document.text
      }
      .toSet
    val results = Vector(50, 1).map { n =>
      val f = fakes()
      val q = new Requests()
      val r = ingest(f, q.embedder, s.copy(embedBatchSize = n))
      assertEquals(counts(r), (2, 0, 6), s"embedBatchSize $n")
      assert(q.texts.toSet.subsetOf(inBudget), s"embedBatchSize $n: a text beyond the budget")
      (allVectors(f), r.written, q.texts.distinct.size)
    }
    assertEquals(results(0), results(1))
    assert(results(0)._2 > 0 && results(0)._2 <= 100L, results(0)._2.toString)
  }
}
