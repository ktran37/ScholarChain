package org.scholarchain.adversarial.p13b

import java.net.{InetAddress, InetSocketAddress, Socket, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.time.Duration

import org.scholarchain.adversarial.p13b.P13bKit.*
import org.scholarchain.storage.api.EmbedError
import org.scholarchain.services.TestKit.{BryantMetrics, CapturingLog, Running}
import org.scholarchain.services.deployed.{Access, DeployedComposition, ProcessClients}
import org.scholarchain.services.observe.ModelUsageEvents

/** P13B-B8 items 2, 3 and 6 (runtime half): the DEPLOYED composition
  * (`DeployedComposition.compose`, the B6 path `Main` takes in deployed mode) over the real live
  * adapters, against local stubs only: the storage `LiveClients` SDK clients (S3, DynamoDB, S3
  * Vectors, Neptune, Secrets Manager) on one 127.0.0.1 stub, the rag Anthropic and Voyage clients
  * on two more. The only test seam is `Access.Stub` (loopback endpoints and a synthetic signing
  * identity instead of the task role).
  *
  * Item 6, runtime half: the whole suite runs under `P13bKit.LoopbackGuard`, a JVM-wide
  * `SecurityManager` that refuses (and records) every `connect` or `resolve` of a non-loopback
  * host; every test ends by asserting nothing was refused, and the first test shows the guard
  * refuses a name lookup, a raw socket and a JDK HTTP client request to a non-loopback address.
  */
class P13bDeployedQuerySpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  override def beforeAll(): Unit = LoopbackGuard.install()
  override def afterAll(): Unit = LoopbackGuard.uninstall()

  override def afterEach(context: AfterEach): Unit =
    try assertEquals(LoopbackGuard.refused, Vector.empty, "a non-loopback connection was attempted")
    finally LoopbackGuard.clear()

  private def events(log: CapturingLog): Vector[ujson.Value] =
    log.all.flatMap(l => scala.util.Try(ujson.read(l)).toOption).filter(_.objOpt.isDefined)

  private def ofEvent(log: CapturingLog, name: String): Vector[ujson.Value] =
    events(log).filter(_.obj.get("event").exists(_.strOpt.contains(name)))

  private def noStubValues(texts: Iterable[String]): Unit =
    texts.foreach(t =>
      StubValues.foreach(v => assert(!t.contains(v), s"a stub value leaked: ${t.take(300)}"))
    )

  /** The final answer of a query: the synchronous response, or, after a hand-off (202), the job's
    * result once the job is terminal.
    */
  private def finalOf(
      s: Running,
      r: org.scholarchain.services.TestKit.Resp
  ): org.scholarchain.services.TestKit.Resp =
    if (r.status != 202) r
    else {
      val id = r.json("jobId").str
      s.awaitJob(id, token = Some(ApiToken), timeoutMs = 120000)
      s.get(s"/v1/jobs/$id/result", token = Some(ApiToken))
    }

  private def withService[A](w: World, log: CapturingLog)(body: Running => A): A = {
    val rt = DeployedComposition.compose(w.config, Access.Stub, log).fold(e => fail(e), identity)
    assert(rt.isLive)
    val s = new Running(rt, log)
    try body(s)
    finally s.close()
  }

  private def ask(s: Running) =
    finalOf(s, s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken)))

  /** The fixed gap-note prefix the rag workflow states when the semantic stage fails (`GapNote("No
    * semantic context: ...")`, `CollaborationWorkflow`).
    */
  private val SemanticGap = "No semantic context:"

  /** Where a client can see the semantic gap note of answer `r` (review P13B-R12-02): in the answer
    * summary, and in the `/v1/explain` record of the same query. Returns (in summary, in explain,
    * the summary sentence from the note on, the explain retrievalModes).
    */
  private def semanticGapSeen(
      s: Running,
      r: org.scholarchain.services.TestKit.Resp
  ): (Boolean, Boolean, String, String) = {
    val summary = r.json("answer")("summary").str
    val ex = s.get(r.json("links")("explain").str, token = Some(ApiToken))
    assertEquals(ex.status, 200, ex.body)
    noStubValues(Vector(ex.body))
    val at = summary.indexOf(SemanticGap)
    val excerpt = if (at < 0) "" else summary.substring(at).take(200)
    val modes = scala.util
      .Try(ex.json("retrievalModes").arr.map(_.str).mkString(","))
      .getOrElse("?")
    (at >= 0, ex.body.contains(SemanticGap), excerpt, modes)
  }

  // ---- item 6, runtime half ---------------------------------------------------------------------

  test("item 6: the loopback guard is installed and refuses non-loopback lookups and connections") {
    assert(LoopbackGuard.isInstalled, "the SecurityManager guard is not installed")
    // a name lookup is refused before any DNS query
    intercept[SecurityException](InetAddress.getByName("p13b-guard.example.invalid"))
    // a raw socket to a non-loopback address (TEST-NET-1, RFC 5737) is refused before connecting
    val sock = new Socket()
    try
      intercept[SecurityException](
        sock.connect(
          new InetSocketAddress(
            InetAddress.getByAddress("p13b", Array[Byte](192.toByte, 0, 2, 1)),
            443
          ),
          500
        )
      )
    finally sock.close()
    // the JDK HTTP client (the transport of the Anthropic and Voyage clients) is refused too
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build()
    val outcome = scala.util.Try(
      client.send(
        HttpRequest
          .newBuilder(URI.create("http://192.0.2.1:9/p13b"))
          .timeout(Duration.ofSeconds(2))
          .build(),
        HttpResponse.BodyHandlers.discarding()
      )
    )
    assert(outcome.isFailure, outcome.toString)
    val seen = LoopbackGuard.refused
    assert(seen.exists(_.contains("p13b-guard.example.invalid")), seen.toString)
    assert(seen.count(_.contains("192.0.2.1")) >= 2, seen.toString)
    // loopback stays open
    val w = new World()
    try {
      val r = client.send(
        HttpRequest.newBuilder(URI.create(w.storage.url + "/t-curated/none")).build(),
        HttpResponse.BodyHandlers.ofString()
      )
      assertEquals(r.statusCode, 404)
    } finally w.close()
    LoopbackGuard.clear()
  }

  // ---- item 2 -------------------------------------------------------------------------------------

  test("item 2: one /v1/query through the deployed composition returns an evidence-backed answer") {
    val w = new World()
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val ready = s.get("/readyz", token = None)
        assertEquals(ready.status, 200, ready.body)
        val r = ask(s)
        assertEquals(r.status, 200, r.body)
        val claims = r.json("claims").arr.toVector
        assert(claims.nonEmpty, r.body)
        // every claim links at least one evidence ID, and every ID is in the evidence bundle
        claims.foreach(c => assert(c("evidenceIds").arr.nonEmpty, s"a claim without evidence: $c"))
        val ev = s.get(r.json("links")("evidence").str, token = Some(ApiToken))
        assertEquals(ev.status, 200, ev.body)
        val ids = claims.flatMap(_("evidenceIds").arr.map(_.str)).distinct
        ids.foreach(id => assert(ev.body.contains(id), s"evidence ID $id is not in the bundle"))
        println(
          s"[P13B-B8] item 2: ${claims.size} claims, ${ids.size} distinct evidence IDs, all in the bundle"
        )
        // R12-02 baseline (non-vacuous): with semantic retrieval working, no semantic gap note is
        // stated, so the degradation checks below can only pass on a real gap note
        val (gapInSummary, gapInExplain, _, modes) = semanticGapSeen(s, r)
        assert(!gapInSummary, r.json("answer")("summary").str)
        assert(!gapInExplain, "a semantic gap note in /v1/explain without a degradation")
        println(s"[P13B-B8] R12-02 baseline: no semantic gap note; explain retrievalModes=$modes")

        // model-usage events: one per provider HTTP request, with tokens and an estimated cost
        val calls = ofEvent(log, "model_call")
        assertEquals(calls.size, w.anthropicRequests.size + w.voyageRequests.size, calls.toString)
        assert(w.anthropicRequests.nonEmpty && w.voyageRequests.nonEmpty)
        calls.foreach { c =>
          assertEquals(c("schemaVersion").str, "model-call-log-v2")
          Vector(
            "provider",
            "modelId",
            "inputTokens",
            "outputTokens",
            "estimatedCostUsd",
            "outcome"
          )
            .foreach(k => assert(c.obj.contains(k), s"$k missing: $c"))
          Vector("prompt", "input", "answer", "text")
            .foreach(k => assert(!c.obj.contains(k), s"$k logged: $c"))
        }
        val anthropicCalls = calls.filter(_("provider").str == "anthropic")
        assert(anthropicCalls.nonEmpty)
        anthropicCalls.foreach { c =>
          assertEquals(c("outcome").str, "OK")
          assertEquals(c("inputTokens").num, 120.0, c.toString)
          assertEquals(c("outputTokens").num, 40.0, c.toString)
          assert(c("estimatedCostUsd").numOpt.exists(_ > 0.0), s"no estimated cost: $c")
        }
        // Voyage: tokens and an estimated cost (model-price-table/2 prices voyage-4-lite)
        val voyageCalls = calls.filter(_("provider").str == "voyage")
        assert(voyageCalls.nonEmpty)
        voyageCalls.foreach { c =>
          assertEquals(c("outcome").str, "OK")
          assertEquals(c("inputTokens").num, 12.0, c.toString)
          assert(c("estimatedCostUsd").numOpt.exists(_ > 0.0), s"no estimated cost: $c")
        }
        val ledger = calls.map(_("estimatedCostUsd").num).sum
        println(
          f"[P13B-B8] item 2: ${calls.size} model_call lines (${anthropicCalls.size} anthropic, ${voyageCalls.size} voyage), " +
            f"estimated cost $$${ledger}%.8f (stub token counts), price table ${calls.head("priceTableVersion").str}"
        )

        // vector-client events
        val vectors = ofEvent(log, "vector_call")
        assert(vectors.nonEmpty, log.all.mkString("\n"))
        vectors.foreach { v =>
          assertEquals(v("schemaVersion").str, "vector-call-log-v1")
          assertEquals(v("operation").str, "query")
          assertEquals(v("outcome").str, "OK")
          Vector("index", "count", "resultCount", "latencyMs")
            .foreach(k => assert(v.obj.contains(k), k))
        }
        assertEquals(vectors.size, w.storage.requests.count(_.rawPath == "/QueryVectors"))

        // the Anthropic requests carry the Anthropic key, read once from its own reference
        assert(w.anthropicRequests.forall(_.header("x-api-key").contains(AnthropicKey)))
        assertEquals(w.reads.of(AnthropicRef), 1L)
        assertEquals(w.reads.of(VoyageRef), 1L)
        assertEquals(w.reads.of(ModelEndpointRef), 0L)
        // no log line and no response holds a stub key or the API token
        noStubValues(log.all ++ Vector(r.body, ev.body, ready.body))
        // every request went to the loopback stubs
        assert(w.hostsSeen.forall(h => h.startsWith("127.0.0.1:")), w.hostsSeen.toString)
      }
    finally w.close()
  }

  // ---- item 3: failure paths -----------------------------------------------------------------

  test("item 3: Anthropic 429 then 200 is retried within the bound and the query answers") {
    val w = new World(
      anthropicScript =
        n => Option.when(n == 0)(anthropicError(429, "rate_limit_error", Some("0"))),
      maxRetries = 2
    )
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val r = ask(s)
        assertEquals(r.status, 200, r.body)
        assert(r.json("claims").arr.nonEmpty, r.body)
        val reqs = w.anthropicRequests
        assert(reqs.size >= 2)
        assertEquals(reqs(1).text, reqs(0).text, "the retry resends the same request")
        val calls = ofEvent(log, "model_call").filter(_("provider").str == "anthropic")
        assertEquals(calls.head("outcome").str, "HTTP_RETRYABLE", calls.head.toString)
        assertEquals(calls.head("httpStatus").num, 429.0)
        assertEquals(calls(1)("outcome").str, "OK", calls(1).toString)
        assertEquals(calls(1)("httpAttempt").num, 2.0, calls(1).toString)
        assertEquals(calls.count(_("outcome").str == "HTTP_RETRYABLE"), 1)
        noStubValues(log.all :+ r.body)
      }
    finally w.close()
  }

  test(
    "item 3: Anthropic 529 throughout is retryable, bounded, and answers 503 MODEL_TRANSIENT_FAILURE"
  ) {
    val w = new World(
      anthropicScript = _ => Some(anthropicError(529, "overloaded_error", Some("0"))),
      maxRetries = 1
    )
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val r = ask(s)
        assertEquals(r.status, 503, r.body)
        assertEquals(r.json("error").str, "MODEL_TRANSIENT_FAILURE", r.body)
        assert(r.json("retryable").bool, r.body)
        assert(r.header("retry-after").isDefined, r.headers.toString)
        assert(!r.json.obj.contains("claims") && !r.json.obj.contains("answer"), r.body)
        // bounded: at most (structured attempts 3) x (1 + maxRetries) HTTP requests for the planner
        val n = w.anthropicRequests.size
        assert(n >= 2 && n <= 3 * (1 + 1), s"$n Anthropic requests")
        val calls = ofEvent(log, "model_call").filter(_("provider").str == "anthropic")
        assertEquals(calls.size, n)
        calls.foreach(c => assertEquals(c("httpStatus").num, 529.0, c.toString))
        println(
          s"[P13B-B8] item 3: 529 -> ${r.status} ${r.json("error").str} after $n Anthropic requests"
        )
        noStubValues(log.all :+ r.body)
      }
    finally w.close()
  }

  test("item 3: Anthropic 400 is not retried and answers 502 MODEL_FAILURE (MODEL_REFUSED)") {
    val w = new World(
      anthropicScript = _ => Some(anthropicError(400, "invalid_request_error")),
      maxRetries = 2
    )
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val r = ask(s)
        assertEquals(r.status, 502, r.body)
        assertEquals(r.json("error").str, "MODEL_FAILURE", r.body)
        assert(!r.json("retryable").bool, r.body)
        assert(r.json("message").str.contains("MODEL_REFUSED"), r.body)
        assert(!r.body.contains("invalid_request_error"), "no provider text in the response")
        assertEquals(w.anthropicRequests.size, 1, "a 400 is never retried")
        val calls = ofEvent(log, "model_call").filter(_("provider").str == "anthropic")
        assertEquals(calls.map(_("outcome").str), Vector("HTTP_ERROR"))
        noStubValues(log.all :+ r.body)
      }
    finally w.close()
  }

  test("item 3: stop_reason refusal is a typed non-retryable failure with no answer") {
    val w = new World(anthropicScript = _ => Some(anthropicRefusal), maxRetries = 2)
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val r = ask(s)
        assertEquals(r.status, 502, r.body)
        assertEquals(r.json("error").str, "MODEL_FAILURE", r.body)
        assert(r.json("message").str.contains("MODEL_REFUSED"), r.body)
        assert(!r.json.obj.contains("claims") && !r.json.obj.contains("answer"), r.body)
        assertEquals(w.anthropicRequests.size, 1, "a refusal is never retried")
        val calls = ofEvent(log, "model_call").filter(_("provider").str == "anthropic")
        assertEquals(calls.map(_("outcome").str), Vector("REFUSED"))
        assertEquals(calls.head("stopReason").str, "refusal")
        noStubValues(log.all :+ r.body)
      }
    finally w.close()
  }

  test("item 3: a Voyage answer of another dimension is refused (not retried, not stored)") {
    val w = new World(voyageDimension = 128, maxRetries = 2)
    val log = new CapturingLog
    try {
      val c = ProcessClients
        .build(w.config, Access.Stub, ModelUsageEvents.sink(log.line), withModels = true)
        .fold(e => fail(e), identity)
      try {
        val m = c.models.get
        val out = m.queryEmbedder.embed("Who are the coauthors of a synthetic person?")
        assert(out.left.exists(_.isInstanceOf[EmbedError.Unavailable]), out.toString)
        assert(out.left.exists(_.toString.contains("another dimension")), out.toString)
        assertEquals(w.voyageRequests.size, 1, "a refused response is not retried")
        val calls = ofEvent(log, "model_call").filter(_("provider").str == "voyage")
        assertEquals(calls.map(_("outcome").str), Vector("INVALID_RESPONSE"))
        val docs = m.documentEmbedder.embedBatch(Vector("synthetic a", "synthetic b"))
        assert(docs.isLeft, docs.toString)
      } finally c.close()
      // through the service: the query does not answer from a wrong-dimension vector
      val log2 = new CapturingLog
      withService(w, log2) { s =>
        val r = ask(s)
        println(s"[P13B-B8] item 3: Voyage dimension mismatch -> ${r.status} ${r.body.take(240)}")
        // observed contract: semantic context is dropped, the graph evidence still answers
        assertEquals(r.status, 200, r.body)
        assert(r.json("claims").arr.forall(_("evidenceIds").arr.nonEmpty), r.body)
        assertEquals(
          w.storage.requests.count(_.rawPath == "/QueryVectors"),
          0,
          "no vector query with a refused embedding"
        )
        // R12-02: the client can see the degradation (the semantic gap note reaches the answer
        // summary or /v1/explain)
        val (inSummary, inExplain, excerpt, modes) = semanticGapSeen(s, r)
        println(
          s"[P13B-B8] R12-02 Voyage mismatch: gap note in summary=$inSummary, in explain=$inExplain, " +
            s"explain retrievalModes=$modes; summary: $excerpt"
        )
        assert(
          inSummary || inExplain,
          s"the semantic gap note reaches neither the summary nor /v1/explain: ${r.body.take(600)}"
        )
        noStubValues(log2.all :+ r.body)
      }
    } finally w.close()
  }

  test(
    "item 3: Secrets Manager access denied on the API token leaves the service not ready (503)"
  ) {
    val w = new World(deniedRefs = Set(ApiTokenRef))
    val log = new CapturingLog
    try {
      withService(w, log) { s =>
        val ready = s.get("/readyz", token = None)
        assertEquals(ready.status, 503, ready.body)
        val q = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken))
        assertEquals(q.status, 503, q.body)
        val job = s.get("/v1/jobs/job-p13b-none", token = Some(ApiToken))
        assertEquals(job.status, 503, job.body)
        assertEquals(w.anthropicRequests.size, 0, "no model call without an authenticated request")
        assert(w.reads.of(ApiTokenRef) >= 1L)
        noStubValues(log.all ++ Vector(ready.body, q.body, job.body))
        assert(
          !(log.all ++ Vector(ready.body, q.body)).exists(_.contains(ApiTokenRef)),
          "the reference is not logged"
        )
      }
      // the model keys: access denied means no composition at all, and the reason names no value
      val w2 = new World(deniedRefs = Set(AnthropicRef))
      try {
        val composed = DeployedComposition.compose(w2.config, Access.Stub, new CapturingLog)
        assert(composed.isLeft, "composed without the Anthropic key")
        val why = composed.left.toOption.get
        assert(!why.contains(AnthropicRef) && !why.contains(AnthropicKey), why)
        println(s"[P13B-B8] item 3: Anthropic key access denied -> compose refused: $why")
        assertEquals(w2.anthropicRequests.size, 0)
      } finally w2.close()
    } finally w.close()
  }

  test(
    "item 3: S3 Vectors throttling is a Transient vector call, one HTTP request per call, no leak"
  ) {
    val w = new World(vectorQueryThrottled = true)
    val log = new CapturingLog
    try
      withService(w, log) { s =>
        val r = ask(s)
        println(s"[P13B-B8] item 3: S3 Vectors throttled -> ${r.status} ${r.body.take(240)}")
        val vectors = ofEvent(log, "vector_call")
        assert(vectors.nonEmpty, log.all.mkString("\n"))
        vectors.foreach(v => assertEquals(v("outcome").str, "Transient", v.toString))
        // no SDK retry: every logged vector call is exactly one /QueryVectors request
        assertEquals(w.storage.requests.count(_.rawPath == "/QueryVectors"), vectors.size)
        assert(!r.body.contains("ThrottlingException") && !r.body.contains("Exception"), r.body)
        // observed contract: a throttled vector query drops semantic context; the graph evidence
        // still answers, every claim with evidence
        assertEquals(r.status, 200, r.body)
        assert(r.json("claims").arr.forall(_("evidenceIds").arr.nonEmpty), r.body)
        // R12-02: the client can see the degradation (the semantic gap note reaches the answer
        // summary or /v1/explain)
        val (inSummary, inExplain, excerpt, modes) = semanticGapSeen(s, r)
        println(
          s"[P13B-B8] R12-02 S3 Vectors throttled: gap note in summary=$inSummary, in explain=$inExplain, " +
            s"explain retrievalModes=$modes; summary: $excerpt"
        )
        assert(
          inSummary || inExplain,
          s"the semantic gap note reaches neither the summary nor /v1/explain: ${r.body.take(600)}"
        )
        noStubValues(log.all :+ r.body)
      }
    finally w.close()
  }
}
