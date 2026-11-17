package org.scholarchain.adversarial.p11

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*

import org.scholarchain.services.TestKit as Svc
import org.scholarchain.services.auth.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables}

/** P11-WO-02 (test-engineer), category 19: API authentication, authorization, malformed bodies and
  * timeouts, attacked through the REAL composed service (`ServiceComposition.build` -> `Router` ->
  * `Auth` -> `Routes` -> `QueryService` / `JobStore` / `WorkflowRunner` -> rag workflow) on an
  * ephemeral 127.0.0.1 port with the JDK HTTP client of the services test kit (reached through the
  * Phase 11 test-scope edge `tests/adversarial -> services`). No AWS, no outbound network: the only
  * socket is the loopback listener the test starts. Every token is a services test fixture token.
  */
class P11ApiSpec extends munit.FunSuite {
  import Svc.{AliceToken, BobToken, ReaderToken, BryantMetrics}

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val JobTable = "scholarchain-local-query-job"
  private val KeyTable = "scholarchain-local-idempotency-key"

  private def jobs(s: Svc.Running): Vector[QueryJobRecord] =
    s.rt.store
      .items(JobTable)
      .flatMap(i => QueryJobRecord.liveFromItem(Some(i), java.time.Instant.now()).toOption.flatten)

  private def bytes(s: String): Array[Byte] = s.getBytes(UTF_8)

  private def postRaw(
      s: Svc.Running,
      body: Array[Byte],
      contentType: Option[String] = Some("application/json"),
      headers: Vector[(String, String)] = Vector.empty,
      token: Option[String] = Some(AliceToken)
  ): Svc.Resp = {
    // the kit sets Content-Type from `contentType` only when a body is sent
    s.send("POST", "/v1/query", token, Some(body), headers, contentType)
  }

  // ---- authentication ----------------------------------------------------------------------

  test("P11-19a: bearer look-alikes never authenticate: tab, prefix, suffix, other schemes") {
    val auth = new Authenticator(Svc.tokens)
    val refused = Vector(
      s"Bearer\t$AliceToken",
      s"Bearer$AliceToken",
      s"Bearer  $AliceToken",
      s"Bearer $AliceToken ",
      s" Bearer $AliceToken",
      s"Bearer ${AliceToken.dropRight(1)}",
      s"Bearer ${AliceToken}0",
      s"Bearer ${AliceToken.toUpperCase}",
      s"Token $AliceToken",
      s"Basic $AliceToken",
      s"Bearer $AliceToken,Bearer $BobToken",
      s"Bearer ${AliceToken}\u0000",
      s"Bearer ${AliceToken.replace('0', '٠')}", // Arabic-Indic digit zero look-alike
      "Bearer " + AliceToken + "=" * 3 + "x",
      "Bearer " + "A" * (Credential.MaxTokenChars + 1)
    )
    refused.foreach { h =>
      assert(auth.authenticate(Some(h), 1).isLeft, s"authenticated: ${h.take(60)}")
    }
    // two headers, even both valid, are refused; zero headers with a value are refused
    assert(auth.authenticate(Some(s"Bearer $AliceToken"), 2).isLeft)
    assert(auth.authenticate(Some(s"Bearer $AliceToken"), 0).isLeft)
    // controls: exact token and a case variant of the scheme are accepted
    assert(auth.authenticate(Some(s"Bearer $AliceToken"), 1).isRight)
    assert(auth.authenticate(Some(s"BEARER $AliceToken"), 1).isRight)
  }

  test("P11-19b: a token outside the Authorization header (query, cookie, API key) is 401") {
    val s = Svc.running()
    try {
      val body = Some(bytes(ujson.write(ujson.Obj("question" -> BryantMetrics))))
      val viaQuery =
        s.send("POST", s"/v1/query?access_token=$AliceToken", None, body)
      Svc.assertErrorShape(viaQuery, 401, "UNAUTHENTICATED")
      val viaOther = Vector(
        "Cookie" -> s"access_token=$AliceToken",
        "X-Api-Key" -> AliceToken,
        "Proxy-Authorization" -> s"Bearer $AliceToken",
        "X-Authorization" -> s"Bearer $AliceToken"
      )
      viaOther.foreach { h =>
        val r = s.send("POST", "/v1/query", None, body, Vector(h))
        Svc.assertErrorShape(r, 401, "UNAUTHENTICATED")
        assert(!r.body.contains(AliceToken), r.body)
      }
      // nothing was admitted or written for any refused request
      assertEquals(s.rt.store.size(JobTable), 0)
      assertEquals(s.rt.store.size(KeyTable), 0)
    } finally s.close()
  }

  // ---- authorization -----------------------------------------------------------------------

  test("P11-19c: a reader token cannot submit; a refused submit writes no job and no key") {
    val s = Svc.running()
    try {
      val r = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        token = Some(ReaderToken),
        headers = Vector("Idempotency-Key" -> "p11-reader-key-1")
      )
      Svc.assertErrorShape(r, 403, "FORBIDDEN")
      assertEquals(s.rt.store.size(JobTable), 0)
      assertEquals(s.rt.store.size(KeyTable), 0)
      // a reader cannot read metrics or explain either
      Svc.assertErrorShape(s.get("/metrics", token = Some(ReaderToken)), 403, "FORBIDDEN")
    } finally s.close()
  }

  test(
    "P11-19d: tenants are isolated: Bob's same Idempotency-Key and body never replay Alice's job; Alice's job, result and evidence are 404 for Bob"
  ) {
    val s = Svc.running()
    try {
      val key = "p11-shared-key-0001"
      val body = ujson.Obj("question" -> BryantMetrics)
      val a = s.post("/v1/query", body, Some(AliceToken), Vector("Idempotency-Key" -> key))
      assertEquals(a.status, 200, a.body)
      val aq = a.json("queryId").str
      // before Bob asks anything himself: Alice's evidence IDs are not found through Bob's index
      // (evidence IDs are deterministic, so after Bob asks the same question his own bundle
      // legitimately holds the same IDs)
      val evIds = ujson
        .read(a.body)
        .obj
        .get("claims")
        .toVector
        .flatMap(_.arr)
        .flatMap(c => c.obj.get("evidenceIds").toVector.flatMap(_.arr.map(_.str)))
        .distinct
      assert(evIds.nonEmpty, s"the fixture answer cites evidence: ${a.body.take(400)}")
      evIds.take(5).foreach { id =>
        assertEquals(s.get(s"/v1/evidence/$id", Some(AliceToken)).status, 200, id)
        val r = s.get(s"/v1/evidence/$id", Some(BobToken))
        Svc.assertErrorShape(r, 404, "EVIDENCE_NOT_FOUND")
      }
      val b = s.post("/v1/query", body, Some(BobToken), Vector("Idempotency-Key" -> key))
      assertEquals(b.status, 200, b.body)
      val bq = b.json("queryId").str
      assertNotEquals(aq, bq, "Bob received Alice's query")
      assertEquals(b.header("idempotency-replayed"), None, "Bob's request was a replay")
      // Alice's replay is a replay of her own job
      val a2 = s.post("/v1/query", body, Some(AliceToken), Vector("Idempotency-Key" -> key))
      assertEquals(a2.json("queryId").str, aq)
      assertEquals(a2.header("idempotency-replayed"), Some("true"))
      // Bob cannot read Alice's job, result, evidence list or explanation
      val aj = "job-" + aq.drop(4)
      Svc.assertErrorShape(s.get(s"/v1/jobs/$aj", Some(BobToken)), 404, "JOB_NOT_FOUND")
      Svc.assertErrorShape(s.get(s"/v1/jobs/$aj/result", Some(BobToken)), 404, "JOB_NOT_FOUND")
      val ev = s.get(s"/v1/queries/$aq/evidence", Some(BobToken))
      assertEquals(ev.status, 404, ev.body)
      Svc.assertErrorShape(s.get(s"/v1/explain/$aq", Some(BobToken)), 404, "QUERY_NOT_FOUND")
      // two jobs, one per caller; two idempotency records
      assertEquals(jobs(s).map(_.principal).sorted, Vector("alice", "bob"))
      assertEquals(s.rt.store.size(KeyTable), 2)
    } finally s.close()
  }

  // ---- malformed bodies --------------------------------------------------------------------

  test("P11-19e: malformed bodies are typed 4xx with the error shape, never 500, nothing written") {
    val s = Svc.running()
    try {
      val q = "\"question\":\"" + BryantMetrics + "\""
      val deep = "{" + q + ",\"constraints\":" + "[" * 20000 + "]" * 20000 + "}"
      val deepObj = "{" + q + ",\"constraints\":" + "{\"a\":" * 9000 + "1" + "}" * 9000 + "}"
      val cases: Vector[(String, Array[Byte], Set[Int])] = Vector(
        ("deep array nesting (20,000)", bytes(deep), Set(400)),
        ("deep object nesting (9,000)", bytes(deepObj), Set(400)),
        (
          "invalid UTF-8 inside a string",
          bytes("{\"question\":\"") ++ Array[Byte](0xc3.toByte, 0x28) ++ bytes("\"}"),
          Set(400)
        ),
        (
          "overlong UTF-8 encoding of '/'",
          bytes("{\"question\":\"a") ++ Array[Byte](0xc0.toByte, 0xaf.toByte) ++ bytes("\"}"),
          Set(400)
        ),
        (
          "lone surrogate escape",
          bytes("{\"question\":\"\\ud800 Randal E. Bryant\"}"),
          Set(200, 400, 422)
        ),
        (
          "UTF-8 BOM before the object",
          Array[Byte](0xef.toByte, 0xbb.toByte, 0xbf.toByte) ++ bytes("{" + q + "}"),
          Set(400)
        ),
        ("top-level array", bytes("[{" + q + "}]"), Set(400)),
        ("top-level string", bytes("\"" + BryantMetrics + "\""), Set(400)),
        ("trailing garbage", bytes("{" + q + "} trailing"), Set(400)),
        ("two concatenated objects", bytes("{" + q + "}{" + q + "}"), Set(400)),
        ("empty body", Array.emptyByteArray, Set(400)),
        ("truncated object", bytes("{" + q), Set(400)),
        (
          "number beyond double",
          bytes(
            "{" + q + ",\"retrieval\":{\"graphLimit\":1e400,\"vectorLimit\":1,\"maxPathDepth\":1}}"
          ),
          Set(400)
        ),
        (
          "NaN literal",
          bytes(
            "{" + q + ",\"retrieval\":{\"graphLimit\":NaN,\"vectorLimit\":1,\"maxPathDepth\":1}}"
          ),
          Set(400)
        ),
        ("negative zero year", bytes("{" + q + ",\"constraints\":{\"yearFrom\":-0}}"), Set(400)),
        ("fractional year", bytes("{" + q + ",\"constraints\":{\"yearFrom\":1999.5}}"), Set(400)),
        (
          "string-typed boolean",
          bytes(
            "{" + q + ",\"output\":{\"includeEvidence\":\"true\",\"includeScores\":true,\"includeUncertainty\":true}}"
          ),
          Set(400)
        ),
        (
          "unknown key with control characters",
          bytes("{" + q + ",\"\\u0000\\u001b[31m\":1}"),
          Set(400)
        ),
        ("question of 2,001 characters", bytes("{\"question\":\"" + "a" * 2001 + "\"}"), Set(400)),
        (
          "question of zero-width spaces only",
          bytes("{\"question\":\"\\u200b\\u200b\\u200b\"}"),
          Set(200, 400)
        ),
        (
          "question of Unicode white space only (U+3000, U+00A0, U+2028)",
          bytes("{\"question\":\"\\u3000\\u00a0\\u2028\"}"),
          Set(200, 400)
        )
      )
      val results = cases.map { (name, body, ok) =>
        val r = postRaw(s, body)
        (name, r, ok)
      }
      val bad = results.filterNot((_, r, ok) => ok.contains(r.status))
      assert(
        bad.isEmpty,
        bad.map((n, r, _) => s"$n -> ${r.status} ${r.body.take(200)}").mkString("\n")
      )
      // review P11-R1-15: a question with no visible text may be accepted (the services blank
      // rule is `trim`, and U+200B is not white space), but then it must never be ANSWERED: a 200
      // is an abstention with no claim
      val invisible = results.filter((n, _, _) =>
        n == "question of zero-width spaces only" || n.startsWith("question of Unicode white space")
      )
      assertEquals(invisible.size, 2)
      invisible.foreach { (n, r, _) =>
        if (r.status == 200) {
          val j = ujson.read(r.body)
          assert(
            j("answer")("summary").str.startsWith("ABSTAINED"),
            s"$n answered: ${r.body.take(400)}"
          )
          assertEquals(j("claims").arr.size, 0, s"$n: ${r.body.take(400)}")
        } else assertEquals(ujson.read(r.body)("error").str, "INVALID_FIELD", r.body)
        println(s"P11 PROVENANCE 19e: '$n' -> ${r.status}")
      }
      results.filter(_._2.status >= 400).foreach { (name, r, _) =>
        val j = ujson.read(r.body)
        assertEquals(
          j.obj.keySet.toSet,
          Set("error", "message", "traceId", "requestId", "retryable"),
          name
        )
        assert(!r.body.contains("Exception") && !r.body.contains(".scala"), s"$name: ${r.body}")
        // the message never echoes a control character
        assert(!j("message").str.exists(c => c < ' '), s"$name: ${j("message").str}")
      }
      // every refused body left nothing behind
      val refused = results.count(_._2.status >= 400)
      val answered = results.count(_._2.status < 400)
      assertEquals(s.rt.store.size(JobTable), answered, s"refused=$refused")
      assert(!s.log.all.exists(_.contains("\"status\":500")), s.log.all.mkString("\n"))
    } finally s.close()
  }

  test("P11-19f: content types and body bounds: only application/json, 413 beyond maxBodyBytes") {
    val s = Svc.running()
    try {
      val body = bytes(ujson.write(ujson.Obj("question" -> BryantMetrics)))
      Vector(
        None,
        Some("text/plain"),
        Some("application/jsonp"),
        Some("application/x-json"),
        Some("multipart/form-data; boundary=x")
      )
        .foreach { ct =>
          val r = postRaw(s, body, contentType = ct)
          Svc.assertErrorShape(r, 415, "UNSUPPORTED_MEDIA_TYPE")
        }
      // a declared charset that the service does not decode: a UTF-16 body is malformed, not 500
      val utf16 = ujson.write(ujson.Obj("question" -> BryantMetrics)).getBytes("UTF-16")
      val r16 = postRaw(s, utf16, contentType = Some("application/json; charset=utf-16"))
      Svc.assertErrorShape(r16, 400, "MALFORMED_JSON")
      // exactly at the bound (padded with JSON whitespace) is read; one byte more is 413
      val max = s.rt.settings.maxBodyBytes
      val atBound = body ++ Array.fill[Byte](max - body.length)(' '.toByte)
      assertEquals(atBound.length, max)
      val ok = postRaw(s, atBound)
      assertNotEquals(ok.status, 413, ok.body.take(200))
      val over = postRaw(s, atBound :+ ' '.toByte)
      Svc.assertErrorShape(over, 413, "PAYLOAD_TOO_LARGE")
      val huge = postRaw(s, Array.fill[Byte](4 * max)('{'.toByte))
      Svc.assertErrorShape(huge, 413, "PAYLOAD_TOO_LARGE")
    } finally s.close()
  }

  test("P11-19g: hostile paths and query strings are 400/404/405, never 500 or another route") {
    val s = Svc.running()
    try {
      // request lines the JDK client refuses to build go over a raw loopback socket
      val raw = Vector(
        "/v1/jobs/%ZZ",
        "/v1/jobs/%",
        "/v1/jobs/%C3%28",
        "/v1/jobs/job-00000000000000?%ZZ=1",
        "/v1/jobs/job-00000000000000?a=%E2%82"
      ).flatMap { p =>
        val (status, body) =
          P11Http.raw(s.port, "GET", p, Vector("Authorization" -> s"Bearer $AliceToken"))
        Option.when(status != 400)(s"GET $p -> $status ${body.take(160)}")
      }
      assert(raw.isEmpty, raw.mkString("\n"))
      val cases: Vector[(String, String, Set[Int])] = Vector(
        ("GET", "/v1/jobs/%C3%28", Set(400)),
        ("GET", "/v1/jobs/..%2F..%2Fmetrics", Set(400, 404)),
        ("GET", "/v1/jobs/%2e%2e/result", Set(400, 404)),
        ("GET", "/v1//jobs/job-00000000000000", Set(404)),
        ("GET", "/V1/jobs/job-00000000000000", Set(404)),
        ("POST", "/v1/query/extra", Set(404)),
        ("GET", "/v1/query", Set(405)),
        ("DELETE", "/v1/jobs/job-00000000000000", Set(405)),
        ("PUT", "/v1/query", Set(405)),
        ("GET", "/v1/jobs/job-00000000000000?x=1", Set(400)),
        ("GET", "/v1/jobs/" + "a" * 8000, Set(400, 404)),
        ("GET", "/v1/graph/nodes/%00", Set(400, 404)),
        ("GET", "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?depth=999", Set(400)),
        ("GET", "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?depth=1&depth=2", Set(400)),
        ("GET", "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=-1", Set(400)),
        (
          "GET",
          "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=99999999999999999999",
          Set(400)
        )
      )
      val bad = cases.flatMap { (m, p, ok) =>
        val r = s.send(m, p, Some(AliceToken), None)
        Option.when(!ok.contains(r.status))(s"$m $p -> ${r.status} ${r.body.take(160)}")
      }
      assert(bad.isEmpty, bad.mkString("\n"))
    } finally s.close()
  }

  // ---- timeouts ----------------------------------------------------------------------------

  test(
    "P11-19h: a graph that never answers: the sync query is a typed 504 within its deadline, the job TIMED_OUT, and a same-key retry replays it without a new workflow"
  ) {
    val model = new Svc.CountingModel
    val g = new AtomicReference[Svc.FaultyGraph]()
    val s = Svc.running(
      adjust = _.copy(syncDeadlineMs = 1500, asyncDeadlineMs = 1500),
      model = model,
      wrapGraph = x => { val f = new Svc.FaultyGraph(x); f.delayMs = 8000; g.set(f); f }
    )
    try {
      val t0 = System.nanoTime()
      val r = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        headers = Vector("Idempotency-Key" -> "p11-timeout-key-1")
      )
      val ms = (System.nanoTime() - t0) / 1000000L
      assert(Set(504).contains(r.status), s"${r.status} ${r.body}")
      Svc.assertErrorShape(r, 504, r.json("error").str)
      assert(ms < 6000, s"answered after $ms ms (deadline 1500)")
      assert(r.header("retry-after").isDefined, "a timeout carries Retry-After")
      val js = jobs(s)
      assertEquals(js.size, 1)
      assert(
        Svc.waitFor(5000)(jobs(s).head.state == JobState.TIMED_OUT),
        jobs(s).head.toString
      )
      val callsBefore = model.calls.get
      val graphBefore = g.get.calls.get
      val again = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        headers = Vector("Idempotency-Key" -> "p11-timeout-key-1")
      )
      assertEquals(again.status, 504, again.body)
      assertEquals(model.calls.get, callsBefore, "the replay ran the model again")
      assertEquals(g.get.calls.get, graphBefore, "the replay queried the graph again")
      assertEquals(jobs(s).size, 1, "the replay created a job")
      // a new key after the graph recovers is answered
      g.get.delayMs = 0
      val fresh = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        headers = Vector("Idempotency-Key" -> "p11-timeout-key-2")
      )
      assertEquals(fresh.status, 200, fresh.body.take(300))
    } finally s.close()
  }

  // ---- concurrency with one Idempotency-Key -------------------------------------------------

  test(
    "P11-19i: 12 concurrent asynchronous requests with one Idempotency-Key make exactly one job and one workflow"
  ) {
    val model = new Svc.CountingModel
    val s = Svc.running(model = model)
    val pool = Executors.newFixedThreadPool(12)
    try {
      val start = new CountDownLatch(1)
      val body = ujson.Obj("question" -> BryantMetrics, "mode" -> "asynchronous")
      val futures = (1 to 12).map { _ =>
        pool.submit(new Callable[Svc.Resp] {
          def call(): Svc.Resp = {
            start.await()
            s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "p11-race-key-1"))
          }
        })
      }
      start.countDown()
      val rs = futures.map(_.get(60, TimeUnit.SECONDS))
      val statuses = rs.map(_.status).groupBy(identity).view.mapValues(_.size).toMap
      assert(rs.forall(r => r.status == 202 || r.status == 409), statuses.toString)
      val accepted = rs.filter(_.status == 202)
      assert(accepted.nonEmpty, statuses.toString)
      assertEquals(
        accepted.map(_.json("jobId").str).distinct.size,
        1,
        accepted.map(_.body).mkString("\n")
      )
      rs.filter(_.status == 409).foreach(r => Svc.assertErrorShape(r, 409, "REQUEST_IN_PROGRESS"))
      val jobId = accepted.head.json("jobId").str
      val done = s.awaitJob(jobId)
      assertEquals(done("state").str, "SUCCEEDED", done.toString)
      // one job, one key; no CANCELLED leftovers from lost races are visible to the caller
      val live = jobs(s)
      assertEquals(live.count(_.state == JobState.SUCCEEDED), 1, live.map(_.state).toString)
      assertEquals(s.rt.store.size(KeyTable), 1)
      // exactly one workflow ran: the local model is called once to plan and once to synthesize
      val single = {
        val m2 = new Svc.CountingModel
        val s2 = Svc.running(model = m2)
        try { s2.query(BryantMetrics); m2.calls.get }
        finally s2.close()
      }
      assertEquals(
        model.calls.get,
        single,
        s"model calls: ${model.calls.get} vs one workflow $single"
      )
    } finally { pool.shutdownNow(); s.close() }
  }
}
