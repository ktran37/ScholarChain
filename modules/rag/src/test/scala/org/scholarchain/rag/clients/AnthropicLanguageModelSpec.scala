package org.scholarchain.rag.clients

import java.time.Duration

import munit.FunSuite

import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.storage.api.Redacted

/** P13B-B5 item 1: the Anthropic Messages API client against a local stub on 127.0.0.1. */
class AnthropicLanguageModelSpec extends FunSuite {

  import ClientFixtures.*

  private val key = Redacted.of(AnthropicKey).get

  private def request(
      task: ModelTask = ModelTask.PLAN_QUERY,
      maxOut: Int = 1000,
      attempt: Int = 1,
      hint: Option[String] = None,
      outputSchema: String = "rag-plan-output-v1"
  ) = ModelRequest(
    task,
    Prompts.Planner.id,
    Prompts.Planner.sha256,
    Prompts.PlannerText,
    "rag-planner-input-v1",
    outputSchema,
    """{"question":"Who coauthored with Example Person?"}""",
    maxOut,
    attempt,
    hint
  )

  private def model(
      url: String,
      sink: ModelCallSink = ModelCallSink.none,
      sleeps: Sleeps = new Sleeps,
      maxRetries: Int = 2,
      maxOutputTokens: Int = 4000,
      structured: Boolean = false,
      effort: String = "low"
  ): AnthropicLanguageModel =
    AnthropicLanguageModel
      .create(
        AnthropicSettings(
          HaikuId,
          url,
          effort,
          maxOutputTokens,
          5000,
          RetryPolicy(maxRetries),
          structured
        ),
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
    "request shape: path, headers, model, max_tokens, system, one user turn, effort; no sampling fields"
  ) {
    withStub(_ => StubAnswer.json(200, message("""{"operations":[]}"""))) { s =>
      val out = model(s.url).complete(request(maxOut = 1000))
      assert(out.isRight, out.toString)
      val r = s.requests.head
      assertEquals(r.method, "POST")
      assertEquals(r.path, "/v1/messages")
      assertEquals(r.header("x-api-key"), Some(AnthropicKey))
      assertEquals(r.header("anthropic-version"), Some("2026-10-21"))
      assertEquals(r.header("content-type"), Some("application/json"))
      val b = r.json.obj
      assertEquals(
        b.keySet.toSet,
        Set("model", "max_tokens", "system", "messages", "output_config")
      )
      Vector("temperature", "top_p", "top_k", "fallbacks", "tools", "stop_sequences").foreach(k =>
        assert(!b.contains(k), k)
      )
      assertEquals(b("model").str, HaikuId)
      assertEquals(b("max_tokens").num.toInt, 1000)
      assertEquals(b("system").str, Prompts.PlannerText)
      val msgs = b("messages").arr
      assertEquals(msgs.size, 1)
      assertEquals(msgs.last("role").str, "user")
      assertEquals(
        msgs.last("content").arr.map(_("text").str).toVector,
        Vector(request().inputJson)
      )
      assertEquals(b("output_config").obj.keySet.toSet, Set("effort"))
      assertEquals(b("output_config")("effort").str, "low")
    }
  }

  test("max_tokens is the smaller of the request budget and models.maxOutputTokens") {
    withStub(_ => StubAnswer.json(200, message("{}"))) { s =>
      model(s.url, maxOutputTokens = 1024).complete(request(maxOut = 16000))
      assertEquals(s.requests.head.json("max_tokens").num.toInt, 1024)
    }
  }

  test(
    "structured outputs: output_config.format carries the output schema without file annotations"
  ) {
    withStub(_ => StubAnswer.json(200, message("{}"))) { s =>
      model(s.url, structured = true, effort = "medium").complete(request())
      val oc = s.requests.head.json("output_config").obj
      assertEquals(oc("effort").str, "medium")
      assertEquals(oc("format")("type").str, "json_schema")
      val schema = oc("format")("schema").obj
      assert(schema.contains("properties") && schema("properties").obj.contains("operations"))
      Vector("$schema", "$id", "title", "x-owner", "x-version-rule").foreach(k =>
        assert(!schema.contains(k), k)
      )
      assertEquals(schema("additionalProperties").bool, false)
    }
    // an output format with no resource copy sends no format
    withStub(_ => StubAnswer.json(200, message("{}"))) { s =>
      model(s.url, structured = true).complete(request(outputSchema = "rag-unknown-v9"))
      assertEquals(s.requests.head.json("output_config").obj.keySet.toSet, Set("effort"))
    }
  }

  test(
    "a retry after malformed output adds the repair hint block and still ends with the user turn"
  ) {
    withStub(_ => StubAnswer.json(200, message("{}"))) { s =>
      model(s.url).complete(request(attempt = 2, hint = Some("$: DECODE_FAILED")))
      val content = s.requests.head.json("messages").arr.last("content").arr.map(_("text").str)
      assertEquals(content.size, 2)
      assertEquals(
        content(1),
        "The previous output was rejected with these violation codes: $: DECODE_FAILED. " +
          "Return one corrected JSON object of the format rag-plan-output-v1 and nothing else."
      )
    }
  }

  test(
    "text extraction skips thinking blocks; usage maps to TokenUsage(MODEL); a code fence is removed"
  ) {
    val text = "```json\n{\"operations\":[]}\n```"
    withStub(_ => StubAnswer.json(200, message(text), Map("request-id" -> "req_0123ABC"))) { s =>
      val sink = new ModelCallSink.Collecting
      val r = model(s.url, sink).complete(request()).fold(e => fail(e.toString), identity)
      assertEquals(r.outputJson, """{"operations":[]}""")
      assertEquals(r.modelId, HaikuId)
      assertEquals(r.usage, Some(TokenUsage(130, 40, TokenCountSource.MODEL)))
      val log = sink.records.single
      assertEquals(log.requestId, Some("req_0123ABC"))
      assertEquals((log.inputTokens, log.outputTokens, log.cacheReadInputTokens), (120, 40, 10))
      assertEquals(log.tokenSource, Some(TokenCountSource.MODEL))
      assertEquals(log.outcome, CallOutcome.OK)
      assertEquals(log.task, "PLAN_QUERY")
      assertEquals(log.promptId, Some(Prompts.Planner.id))
      // 120 * 0.10 + 10 * 0.10 * 0.1 + 40 * 0.50 per million
      assertEqualsDouble(log.estimatedCostUsd.get, (12.0 + 0.1 + 20.0) / 1e6, 1e-12)
    }
  }

  test(
    "every stop reason: end_turn succeeds; max_tokens, refusal, tool_use, pause_turn, stop_sequence fail without retry"
  ) {
    val cases = Vector(
      ("max_tokens", CallOutcome.TRUNCATED),
      ("refusal", CallOutcome.REFUSED),
      ("tool_use", CallOutcome.UNEXPECTED_STOP),
      ("pause_turn", CallOutcome.UNEXPECTED_STOP),
      ("stop_sequence", CallOutcome.UNEXPECTED_STOP),
      ("something_new", CallOutcome.UNEXPECTED_STOP)
    )
    cases.foreach { (stop, outcome) =>
      val extra = if (stop == "refusal") ""","stop_details":{"category":"cyber"}""" else ""
      withStub(_ => StubAnswer.json(200, message("{}", stop = stop, extra = extra))) { s =>
        val sink = new ModelCallSink.Collecting
        val r = model(s.url, sink).complete(request())
        assert(r.left.exists(_.isInstanceOf[ModelError.Refused]), s"$stop: $r")
        assert(!r.left.exists(_.retryable), stop)
        assertEquals(s.requests.size, 1, stop)
        assertEquals(sink.records.single.outcome, outcome, stop)
        assertEquals(sink.records.single.stopReason, Some(stop), stop)
        if (stop == "refusal") assert(r.left.exists(_.detail.contains("cyber")), r.toString)
        if (stop == "max_tokens") assert(r.left.exists(_.detail.contains("truncated")), r.toString)
      }
    }
  }

  test(
    "retryable statuses 408 409 429 500 502 503 504 529: retried up to models.maxRetries, then Transient"
  ) {
    Vector(408, 409, 429, 500, 502, 503, 504, 529).foreach { st =>
      withStub(_ =>
        StubAnswer.json(
          st,
          """{"type":"error","error":{"type":"overloaded_error","message":"busy"}}"""
        )
      ) { s =>
        val sleeps = new Sleeps
        val sink = new ModelCallSink.Collecting
        val r = model(s.url, sink, sleeps, maxRetries = 2).complete(request())
        assert(r.left.exists(_.isInstanceOf[ModelError.Transient]), s"$st: $r")
        assertEquals(s.requests.size, 3, st.toString)
        assertEquals(sleeps.waits, Vector(500L, 1000L), st.toString)
        assertEquals(sink.records.map(_.httpAttempt), Vector(1, 2, 3))
        assert(sink.records.forall(_.outcome == CallOutcome.HTTP_RETRYABLE))
        assert(sink.records.forall(_.estimatedCostUsd.isEmpty))
        assert(r.left.exists(_.detail.contains(st.toString)), r.toString)
      }
    }
  }

  test("a retryable status then a success returns the success") {
    var n = 0
    withStub { _ =>
      n += 1
      if (n == 1) StubAnswer.json(529, """{"type":"error","error":{"type":"overloaded_error"}}""")
      else StubAnswer.json(200, message("{}"))
    } { s =>
      assert(model(s.url).complete(request()).isRight)
      assertEquals(s.requests.size, 2)
    }
  }

  test("not retried: 400 413 (Refused) and 401 403 404 (Unavailable)") {
    Vector(400 -> true, 413 -> true, 401 -> false, 403 -> false, 404 -> false).foreach {
      (st, refused) =>
        withStub(_ =>
          StubAnswer.json(
            st,
            """{"type":"error","error":{"type":"invalid_request_error","message":"m"}}"""
          )
        ) { s =>
          val r = model(s.url).complete(request())
          assertEquals(s.requests.size, 1, st.toString)
          if (refused) assert(r.left.exists(_.isInstanceOf[ModelError.Refused]), r.toString)
          else assert(r.left.exists(_.isInstanceOf[ModelError.Unavailable]), r.toString)
          assert(r.left.exists(_.detail.contains("invalid_request_error")), r.toString)
          assert(!r.left.exists(_.detail.contains(" m")), r.toString)
        }
    }
  }

  test("retry-after is honoured within its bound; a larger value ends the retries") {
    var n = 0
    withStub { _ =>
      n += 1
      if (n == 1) StubAnswer.json(429, "{}", Map("retry-after" -> "2"))
      else StubAnswer.json(200, message("{}"))
    } { s =>
      val sleeps = new Sleeps
      assert(model(s.url, sleeps = sleeps).complete(request()).isRight)
      assertEquals(sleeps.waits, Vector(2000L))
    }
    withStub(_ => StubAnswer.json(429, "{}", Map("retry-after" -> "3600"))) { s =>
      val sleeps = new Sleeps
      val r = model(s.url, sleeps = sleeps).complete(request())
      assert(r.left.exists(_.isInstanceOf[ModelError.Transient]))
      assertEquals(s.requests.size, 1)
      assertEquals(sleeps.waits, Vector.empty)
    }
    assertEquals(RetryPolicy.parseRetryAfterMs("1.5"), Some(1500L))
    assertEquals(RetryPolicy.parseRetryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT"), None)
  }

  /** A transport that answers from a script (no socket), counting requests. */
  private final class Scripted(answers: Int => Either[String, HttpReply]) extends HttpTransport {
    @volatile var n = 0
    def post(
        uri: java.net.URI,
        headers: Vector[(String, String)],
        body: String,
        timeout: Duration
    ): Either[String, HttpReply] = synchronized { n += 1; answers(n) }
  }

  private def scripted(t: HttpTransport, maxRetries: Int = 2, sleeps: Sleeps = new Sleeps) =
    AnthropicLanguageModel
      .create(
        AnthropicSettings(
          HaikuId,
          "http://127.0.0.1:9",
          "low",
          4000,
          5000,
          RetryPolicy(maxRetries)
        ),
        key,
        t,
        ModelCallSink.none,
        sleep = sleeps.sleep
      )
      .fold(e => fail(e), identity)

  private def structured(m: LanguageModel) =
    StructuredCall.run(
      "planner",
      m,
      HaikuId,
      request(),
      3,
      _ => Right(()),
      ViolationCodes.Vocabulary.of(Set.empty, Set.empty)
    )

  private val ok = HttpReply(200, Map.empty, message("{}"))

  test(
    "P13B-R5-04: a retry-after above the bound is not re-attempted by StructuredCall: 1 request, not 3"
  ) {
    val t = new Scripted(_ => Right(HttpReply(429, Map("retry-after" -> Vector("60")), "{}")))
    val sleeps = new Sleeps
    val m = scripted(t, sleeps = sleeps)
    val direct = m.complete(request())
    assert(
      direct.left.exists {
        case tr: ModelError.Transient => !tr.reattempt
        case _                        => false
      },
      direct.toString
    )
    t.n = 0
    val f = structured(m).left.toOption.get
    assertEquals(t.n, 1, "the server said wait 60 s: no immediate second or third request")
    assertEquals(f.code, ModelFailure.MODEL_TRANSIENT)
    assertEquals(sleeps.waits, Vector.empty)
    // retry-after within the bound on every answer: the client waits and retries; when its
    // retries run out on such an answer, StructuredCall does not re-attempt at once either
    val t2 = new Scripted(_ => Right(HttpReply(429, Map("retry-after" -> Vector("1")), "{}")))
    val s2 = new Sleeps
    assert(structured(scripted(t2, sleeps = s2)).isLeft)
    assertEquals(t2.n, 3)
    assertEquals(s2.waits, Vector(1000L, 1000L))
    // a retryable status with no retry-after keeps the old rule: re-attempted by StructuredCall
    val t3 = new Scripted(_ => Right(HttpReply(503, Map.empty, "{}")))
    assert(structured(scripted(t3)).isLeft)
    assertEquals(t3.n, 9, "3 attempts x (1 + maxRetries 2): the documented worst case")
  }

  test("P13B-R5-04: a TIMEOUT is retried at most once, and a timed-out chain is not re-attempted") {
    val always = new Scripted(_ => Left("TIMEOUT"))
    val sleeps = new Sleeps
    val f = structured(scripted(always, sleeps = sleeps)).left.toOption.get
    assertEquals(always.n, 2, "one request, one retry after its timeout, then stop")
    assertEquals(sleeps.waits, Vector(500L))
    assertEquals(f.code, ModelFailure.MODEL_TRANSIENT)
    // one timeout, then success: the retry is allowed
    val once = new Scripted(n => if (n == 1) Left("TIMEOUT") else Right(ok))
    assert(scripted(once).complete(request()).isRight)
    assertEquals(once.n, 2)
    // a timeout, then a retryable status until the retries run out: no re-attempt either
    val mixed =
      new Scripted(n => if (n == 1) Left("TIMEOUT") else Right(HttpReply(503, Map.empty, "{}")))
    assert(structured(scripted(mixed)).isLeft)
    assertEquals(mixed.n, 3)
    // maxRetries 0: one timed-out request in all
    val zero = new Scripted(_ => Left("TIMEOUT"))
    assert(structured(scripted(zero, maxRetries = 0)).isLeft)
    assertEquals(zero.n, 1)
    // other connection failures keep the old rule (retried within maxRetries, then re-attempted)
    val reset = new Scripted(_ => Left("IO:ConnectException"))
    assert(structured(scripted(reset)).isLeft)
    assertEquals(reset.n, 9)
    assertEquals(AnthropicLanguageModel.MaxTimeoutRetries, 1)
    assertEquals(RetryPolicy.RuleVersion, "model-retry/2")
  }

  test("P13B-R5-03: the client descriptor records the client choices, no key or URL") {
    val m = scripted(new Scripted(_ => Right(ok)))
    val d = m.clientDescriptor.get
    assert(ClientDescriptor.valid(d))
    assertEquals(
      (d.provider, d.apiVersion, d.effort, d.structuredOutputs),
      ("anthropic", Some("2026-10-21"), Some("low"), false)
    )
    assertEquals(
      (d.turnsRule, d.repairHintVersion, d.baseUrlRule),
      ("model-turns/1", "repair-hint-v1", Some("base-url-join/1"))
    )
    assertEquals((d.embeddingProvider, d.embeddingModel), (None, None))
    val js = ClientDescriptor.canonical(d)
    assert(!js.contains(AnthropicKey) && !js.contains("127.0.0.1"), js)
  }

  test("connection failures are retried and end as Transient") {
    val sleeps = new Sleeps
    val sink = new ModelCallSink.Collecting
    val r = model(LocalStub.deadUrl(), sink, sleeps, maxRetries = 1).complete(request())
    assert(r.left.exists(_.isInstanceOf[ModelError.Transient]), r.toString)
    assertEquals(sink.records.map(_.outcome), Vector.fill(2)(CallOutcome.CONNECTION_ERROR))
    assertEquals(sleeps.waits.size, 1)
  }

  test(
    "the key never appears in a log record, an error detail or toString, even when the stub echoes it"
  ) {
    val echo =
      s"""{"type":"error","error":{"type":"authentication_error","message":"bad key $AnthropicKey"}}"""
    Vector(200, 401, 429, 500).foreach { st =>
      withStub { r =>
        if (st == 200)
          StubAnswer.json(
            200,
            message(
              r.header("x-api-key").getOrElse(""),
              stop = "refusal",
              extra = s""","stop_details":{"category":"${r.header("x-api-key").getOrElse("")}"}"""
            )
          )
        else StubAnswer.json(st, echo, Map("request-id" -> AnthropicKey))
      } { s =>
        val sink = new ModelCallSink.Collecting
        val m = model(s.url, sink)
        val r = m.complete(request())
        assert(r.isLeft)
        val texts =
          sink.records.map(ModelCallLog.toJson) ++ r.left.toOption.map(_.detail) :+ m.toString
        texts.foreach(t => assert(!t.contains(AnthropicKey), s"$st: $t"))
        assert(!m.toString.contains(AnthropicKey))
      }
    }
  }

  test("create refuses a bad effort, a trailing slash or a query in the base URL") {
    def settings(url: String, effort: String = "low") =
      AnthropicSettings(HaikuId, url, effort, 100, 1000, RetryPolicy(0))
    val t = new JdkHttpTransport(Duration.ofSeconds(1))
    assert(
      AnthropicLanguageModel
        .create(settings("http://127.0.0.1:9", "extreme"), key, t, ModelCallSink.none)
        .isLeft
    )
    assert(
      AnthropicLanguageModel
        .create(settings("http://127.0.0.1:9/"), key, t, ModelCallSink.none)
        .isLeft
    )
    assert(
      AnthropicLanguageModel
        .create(settings("http://127.0.0.1:9?x=1"), key, t, ModelCallSink.none)
        .isLeft
    )
    assert(
      AnthropicLanguageModel
        .create(settings("http://example.com"), key, t, ModelCallSink.none)
        .isLeft
    )
  }
}
