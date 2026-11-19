package org.scholarchain.rag.clients

import java.time.Duration

import munit.FunSuite

import org.scholarchain.storage.api.{EmbedError, Redacted}

/** P13B-B5 item 2: the Voyage embeddings client against a local stub on 127.0.0.1. */
class VoyageEmbedderSpec extends FunSuite {

  import ClientFixtures.*

  private val key = Redacted.of(VoyageKey).get

  private def vec(seed: Int, d: Int = 256): Vector[Double] =
    Vector.tabulate(d)(i => ((i * 7 + seed) % 11 + 1).toDouble)

  /** A Voyage answer for `n` inputs, items in the given index order. */
  private def answer(order: Seq[Int], d: Int = 256, tokens: Int = 42): String = {
    val items = order.map(i =>
      s"""{"object":"embedding","embedding":${ujson.write(
          ujson.Arr.from(vec(i, d).map(ujson.Num(_)))
        )},"index":$i}"""
    )
    s"""{"object":"list","data":[${items.mkString(
        ","
      )}],"model":"voyage-4-lite","usage":{"total_tokens":$tokens}}"""
  }

  /** Answers every request with one vector per input, in reverse index order. */
  private val echoing: SeenRequest => StubAnswer = r => {
    val n = r.json("input").arr.size
    StubAnswer.json(200, answer((0 until n).reverse))
  }

  private def embedder(
      url: String,
      inputType: VoyageInputType = VoyageInputType.DOCUMENT,
      sink: ModelCallSink = ModelCallSink.none,
      sleeps: Sleeps = new Sleeps,
      dimension: Int = 256,
      maxRetries: Int = 2
  ): VoyageEmbedder =
    VoyageEmbedder
      .create(
        VoyageSettings("voyage-4-lite", url, dimension, inputType, 5000, RetryPolicy(maxRetries)),
        key,
        new JdkHttpTransport(Duration.ofSeconds(2)),
        sink,
        sleep = sleeps.sleep
      )
      .fold(e => fail(e), identity)

  private def withStub[A](h: SeenRequest => StubAnswer)(body: LocalStub => A): A = {
    val s = new LocalStub(h)
    try body(s)
    finally s.close()
  }

  test(
    "request shape: path, bearer header, model, input_type, output_dimension 256, truncation false"
  ) {
    withStub(echoing) { s =>
      val sink = new ModelCallSink.Collecting
      val out = embedder(s.url, sink = sink).embedBatch(Vector("first text", "second text"))
      assert(out.isRight, out.toString)
      val r = s.requests.single
      assertEquals(r.method, "POST")
      assertEquals(r.path, "/v1/embeddings")
      assertEquals(r.header("authorization"), Some(s"Bearer $VoyageKey"))
      val b = r.json.obj
      assertEquals(
        b.keySet.toSet,
        Set("input", "model", "input_type", "output_dimension", "truncation")
      )
      assertEquals(b("input").arr.map(_.str).toVector, Vector("first text", "second text"))
      assertEquals(b("model").str, "voyage-4-lite")
      assertEquals(b("input_type").str, "document")
      assertEquals(b("output_dimension").num.toInt, 256)
      assertEquals(b("truncation").bool, false)
      val log = sink.records.single
      assertEquals(
        (log.provider, log.task, log.inputCount, log.inputTokens),
        ("voyage", "EMBED_DOCUMENT", 2, 42)
      )
      // model-price-table/2 (review P13B-R5-06): 42 tokens at $0.02 per million, list price
      assertEqualsDouble(log.estimatedCostUsd.get, 42 * 0.02 / 1e6, 1e-15)
      assertEquals(log.priceTableVersion, "model-price-table/2")
    }
    withStub(echoing) { s =>
      embedder(s.url, VoyageInputType.QUERY).embed("a question")
      assertEquals(s.requests.single.json("input_type").str, "query")
    }
  }

  test("results are ordered by index, unit length, and of the configured dimension") {
    withStub(echoing) { s =>
      val vs = embedder(s.url).embedBatch(Vector("a", "b", "c")).fold(e => fail(e.detail), identity)
      assertEquals(vs.size, 3)
      vs.zipWithIndex.foreach { (v, i) =>
        assertEquals(v.size, 256)
        val raw = vec(i)
        val norm = math.sqrt(raw.map(x => x * x).sum)
        assertEqualsDouble(v.head.toDouble, raw.head / norm, 1e-6)
        assertEqualsDouble(math.sqrt(v.map(x => x.toDouble * x).sum), 1.0, 1e-5)
      }
    }
  }

  test("a dimension mismatch, a missing or repeated index, or a zero vector is refused") {
    Vector(
      answer(Seq(0, 1), d = 255),
      answer(Seq(0, 0)),
      answer(Seq(0)),
      answer(Seq(0, 2)),
      """{"object":"list","data":[{"object":"embedding","embedding":[0,0],"index":0}]}""",
      """{"object":"list"}""",
      "not json"
    ).foreach { body =>
      withStub(_ => StubAnswer.json(200, body)) { s =>
        val sink = new ModelCallSink.Collecting
        val r = embedder(s.url, sink = sink).embedBatch(Vector("a", "b"))
        assert(r.left.exists(_.isInstanceOf[EmbedError.Unavailable]), body.take(60))
        assertEquals(sink.records.single.outcome, CallOutcome.INVALID_RESPONSE)
      }
    }
    val zero = """{"object":"list","data":[{"object":"embedding","embedding":[0,0],"index":0}]}"""
    assert(VoyageEmbedder.parse(zero, 1, 2).left.exists(_.contains("zero")))
    assert(VoyageEmbedder.parse(answer(Seq(0), d = 3), 1, 2).left.exists(_.contains("dimension")))
  }

  test("batching: at most 1000 inputs per request; order kept across requests") {
    withStub(echoing) { s =>
      val texts = Vector.tabulate(2500)(i => s"text $i")
      val vs = embedder(s.url).embedBatch(texts).fold(e => fail(e.detail), identity)
      assertEquals(vs.size, 2500)
      assertEquals(s.requests.map(_.json("input").arr.size), Vector(1000, 1000, 500))
      assertEquals(s.requests(1).json("input").arr.head.str, "text 1000")
    }
    // the byte budget splits too: 200 texts of 8,000 bytes is 1.6 MB
    val big = Vector.fill(200)("x" * 8000)
    assertEquals(VoyageEmbedder.requests(big).map(_.size), Vector(125, 75))
    assertEquals(VoyageEmbedder.requests(Vector.empty), Vector.empty)
  }

  test(
    "errors: 400 is InvalidInput, 401 403 404 Unavailable (no retry); 429 and 5xx retried then Transient"
  ) {
    Vector(400, 401, 403, 404).foreach { st =>
      withStub(_ => StubAnswer.json(st, s"""{"detail":"echo of the input: secret text"}""")) { s =>
        val r = embedder(s.url).embed("a")
        assertEquals(s.requests.size, 1, st.toString)
        if (st == 400) assert(r.left.exists(_.isInstanceOf[EmbedError.InvalidInput]), r.toString)
        else assert(r.left.exists(_.isInstanceOf[EmbedError.Unavailable]), r.toString)
        assert(!r.left.exists(_.detail.contains("echo")), "the detail text is never copied")
      }
    }
    Vector(429, 500, 502, 503).foreach { st =>
      withStub(_ => StubAnswer.json(st, "{}")) { s =>
        val sleeps = new Sleeps
        val r = embedder(s.url, sleeps = sleeps, maxRetries = 2).embed("a")
        assert(r.left.exists(_.isInstanceOf[EmbedError.Transient]), r.toString)
        assert(r.left.exists(_.retryable))
        assertEquals(s.requests.size, 3, st.toString)
        assertEquals(sleeps.waits, Vector(500L, 1000L))
      }
    }
    var n = 0
    withStub { r =>
      n += 1
      if (n == 1) StubAnswer.json(503, "{}") else echoing(r)
    } { s =>
      assert(embedder(s.url).embed("a").isRight)
      assertEquals(s.requests.size, 2)
    }
  }

  test("blank or over-long text is refused before any request") {
    withStub(echoing) { s =>
      val e = embedder(s.url)
      assert(e.embedBatch(Vector("ok", " ")).left.exists(_.isInstanceOf[EmbedError.InvalidInput]))
      assert(e.embed("x" * 8193).left.exists(_.isInstanceOf[EmbedError.InvalidInput]))
      assert(e.embed(null).left.exists(_.isInstanceOf[EmbedError.InvalidInput]))
      assertEquals(s.requests.size, 0)
    }
  }

  test("review P13B-R2-07: only output dimensions 256, 512, 1024 and 2048 are accepted at start") {
    val t = new JdkHttpTransport(Duration.ofSeconds(1))
    def create(d: Int) =
      VoyageEmbedder.create(
        VoyageSettings(
          "voyage-4-lite",
          "http://127.0.0.1:9",
          d,
          VoyageInputType.DOCUMENT,
          1000,
          RetryPolicy(0)
        ),
        key,
        t,
        ModelCallSink.none
      )
    Vector(256, 512, 1024, 2048).foreach(d => assert(create(d).isRight, d.toString))
    Vector(1, 128, 255, 300, 768, 1536, 4096).foreach(d =>
      assert(create(d).left.exists(_.contains("256, 512, 1024, 2048")), d.toString)
    )
  }

  test("the key never appears in a log record, an error detail or toString") {
    withStub(_ =>
      StubAnswer.json(401, s"""{"detail":"bad key $VoyageKey"}""", Map("request-id" -> VoyageKey))
    ) { s =>
      val sink = new ModelCallSink.Collecting
      val e = embedder(s.url, sink = sink)
      val r = e.embed("a")
      (sink.records.map(ModelCallLog.toJson) ++ r.left.toOption.map(_.detail) :+ e.toString)
        .foreach(t => assert(!t.contains(VoyageKey), t))
    }
  }
}
