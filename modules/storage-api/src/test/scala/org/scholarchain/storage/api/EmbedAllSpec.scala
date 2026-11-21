package org.scholarchain.storage.api

import munit.FunSuite

/** P15-WO-04: the batch operation of the `Embedder` port (`embedAllCounted`, and `embedAll` derived
  * from it), its default (one `embed` per text, so an adapter without a batch request is
  * unchanged), `Embedder.batching` over an all-or-nothing batch request (rag's
  * `BatchEmbedder.embedBatch` shape), and the request bounds `EmbedLimits`. P15-WO-04a: the
  * provider requests each call makes (`EmbedAllResult.requests`) and the bounds keyed by model ID.
  */
class EmbedAllSpec extends FunSuite {

  private def vec(t: String): Vector[Float] = Vector(t.length.toFloat, 1f)

  /** An `embed`-only adapter: `Transient` for "busy", `InvalidInput` for "bad", throws for "boom".
    */
  private final class Single extends Embedder {
    var calls: Vector[String] = Vector.empty
    val modelId = "m"
    val dimension = 2
    def embed(t: String): Either[EmbedError, Vector[Float]] = {
      calls :+= t
      t match {
        case "busy" => Left(EmbedError.Transient("throttled"))
        case "bad"  => Left(EmbedError.InvalidInput("too long"))
        case "boom" => throw new IllegalStateException("injected")
        case _      => Right(vec(t))
      }
    }
  }

  test("default embedAll: one embed per text, in order, each text its own result") {
    val e = new Single
    val out = e.embedAll(Vector("a", "busy", "bad", "boom", "ccc"))
    assertEquals(e.calls, Vector("a", "busy", "bad", "boom", "ccc"))
    assertEquals(out.size, 5)
    assertEquals(out(0), Right(vec("a")))
    assertEquals(out(1), Left(EmbedError.Transient("throttled")))
    assertEquals(out(2), Left(EmbedError.InvalidInput("too long")))
    assertEquals(
      out(3),
      Left(
        EmbedError.Unavailable(
          "the embedder threw java.lang.IllegalStateException: injected (outside its port contract)"
        )
      ),
      "a non-fatal throw is that text's Unavailable; the other texts are still embedded"
    )
    assertEquals(out(4), Right(vec("ccc")))
    assertEquals(e.embedAll(Vector.empty), Vector.empty)
    // P15-WO-04a: one provider request per text, the throwing one included
    val c = new Single
    val counted = c.embedAllCounted(Vector("a", "busy", "boom"))
    assertEquals(counted.requests, 3)
    assertEquals(counted.requests, c.calls.size)
    assertEquals(new Single().embedAllCounted(Vector.empty), EmbedAllResult(Vector.empty, 0))
  }

  test("default embedAll never catches a fatal throwable") {
    val e = new Embedder {
      val modelId = "m"
      val dimension = 2
      def embed(t: String) = throw new LinkageError("fatal")
    }
    val caught =
      try { e.embedAll(Vector("a")); None }
      catch { case x: LinkageError => Some(x.getMessage) }
    assertEquals(caught, Some("fatal"))
  }

  test("batching: one batch request per embedAll call; a vector per text in order") {
    var requests = Vector.empty[Vector[String]]
    val single = new Single
    val e = Embedder.batching(
      single,
      ts => { requests :+= ts; Right(ts.map(vec)) }
    )
    assertEquals((e.modelId, e.dimension), ("m", 2))
    assertEquals(
      e.embedAll(Vector("a", "bb", "ccc")),
      Vector("a", "bb", "ccc").map(t => Right(vec(t)))
    )
    assertEquals(requests, Vector(Vector("a", "bb", "ccc")))
    assertEquals(e.embedAll(Vector.empty), Vector.empty, "no request for no text")
    assertEquals(requests.size, 1)
    // P15-WO-04a: the batched call is one provider request; no text is no request
    assertEquals(e.embedAllCounted(Vector("a", "bb")).requests, 1)
    assertEquals(e.embedAllCounted(Vector.empty), EmbedAllResult(Vector.empty, 0))
    assertEquals(requests.size, 2)
    assertEquals(e.embed("x"), Right(vec("x")), "embed is the single adapter's")
    assertEquals(single.calls, Vector("x"))
  }

  test("batching: a request-level Transient or Unavailable is every text's result (none dropped)") {
    Vector(EmbedError.Transient("HTTP 429"), EmbedError.Unavailable("HTTP 403")).foreach { err =>
      val e = Embedder.batching(new Single, _ => Left(err))
      assertEquals(e.embedAll(Vector("a", "b", "c")), Vector.fill(3)(Left(err)))
      assertEquals(e.embedAllCounted(Vector("a", "b", "c")).requests, 1, "one failed request")
    }
  }

  test("batching: InvalidInput of several texts falls back to one embed per text") {
    val single = new Single
    val e = Embedder.batching(single, _ => Left(EmbedError.InvalidInput("HTTP 400")))
    val out = e.embedAll(Vector("a", "bad", "cc"))
    assertEquals(single.calls, Vector("a", "bad", "cc"))
    assertEquals(
      out,
      Vector(Right(vec("a")), Left(EmbedError.InvalidInput("too long")), Right(vec("cc")))
    )
    // P15-WO-04a: the refused request (1) and one single-text call per text (n): 1 + n
    val again = new Single
    val fb = Embedder.batching(again, _ => Left(EmbedError.InvalidInput("HTTP 400")))
    assertEquals(fb.embedAllCounted(Vector("a", "bad", "cc")).requests, 1 + 3)
    assertEquals(again.calls.size, 3)
    // one text: the request's answer is that text's own (one request, no fallback)
    val one = Embedder.batching(new Single, _ => Left(EmbedError.InvalidInput("HTTP 400")))
    assertEquals(one.embedAll(Vector("a")), Vector(Left(EmbedError.InvalidInput("HTTP 400"))))
    assertEquals(one.embedAllCounted(Vector("a")).requests, 1)
  }

  test("batching: a wrong vector count, null or a non-fatal throw is Unavailable for every text") {
    def all(e: Embedder) = e.embedAll(Vector("a", "b"))
    val short = all(Embedder.batching(new Single, ts => Right(ts.take(1).map(vec))))
    assert(
      short.forall {
        case Left(EmbedError.Unavailable(d)) => d.contains("returned 1 vectors for 2 texts")
        case _                               => false
      },
      short
    )
    val none = all(Embedder.batching(new Single, _ => Right(null)))
    assert(none.forall(_.left.exists(_.detail.contains("returned no vectors"))), none)
    val threw = all(Embedder.batching(new Single, _ => throw new RuntimeException("x")))
    assert(threw.forall(_.left.exists(_.detail.contains("RuntimeException: x"))), threw)
    // each is still one request made
    Vector[Vector[String] => Either[EmbedError, Vector[Vector[Float]]]](
      ts => Right(ts.take(1).map(vec)),
      _ => Right(null),
      _ => throw new RuntimeException("x")
    ).foreach(b =>
      assertEquals(Embedder.batching(new Single, b).embedAllCounted(Vector("a", "b")).requests, 1)
    )
  }

  test(
    "EmbedLimits by model ID: voyage-4-lite 1,000 inputs and 1M tokens as 1,000,000 bytes; any other model one text per request"
  ) {
    assertEquals(EmbedLimits.forModel("voyage-4-lite"), EmbedRequestLimits(1000, 1000000L))
    assertEquals(EmbedLimits.forModel("voyage-4-lite"), EmbedLimits.VoyageFourLite)
    // exact model ID only: no case folding, no prefix match
    Vector("Voyage-4-Lite", "voyage-4", "voyage-4-lite-v2", "amazon.titan-embed-text-v2:0", "", "m")
      .foreach(m => assertEquals(EmbedLimits.forModel(m), EmbedLimits.UnknownModel, m))
    assertEquals(EmbedLimits.UnknownModel.maxInputs, 1)
    assertEquals(EmbedLimits.MaxInputsPerRequest, 1000)
    // one text of the longest allowed length always fits a request on its own, for every model
    (EmbedLimits.byModel.values.toVector :+ EmbedLimits.UnknownModel).foreach(l =>
      assert(3L * EmbeddingDocument.MaxTextLength <= l.maxTextBytes, l)
    )
    intercept[IllegalArgumentException](EmbedRequestLimits(0, 1L))
    intercept[IllegalArgumentException](EmbedRequestLimits(1, 0L))
  }
}
