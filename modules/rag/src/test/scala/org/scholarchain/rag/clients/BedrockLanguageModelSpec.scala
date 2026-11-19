package org.scholarchain.rag.clients

import munit.FunSuite
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}

import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.Prompts

/** P13B-B5 item 3: the Bedrock `Converse` client against a local stub through the endpoint override
  * (`awsEndpoints.bedrockRuntime`). Offline only; Bedrock quotas are 0 in the course account.
  */
class BedrockLanguageModelSpec extends FunSuite {

  import ClientFixtures.*

  /** Static FAKE signing identity for the stub: not a credential of any account. */
  private val fake =
    StaticCredentialsProvider.create(
      AwsBasicCredentials.create("AKIDSTUBFAKE00000000", "stub-fake-signing-material")
    )

  private val request = ModelRequest(
    ModelTask.SYNTHESIZE_ANSWER,
    Prompts.Synthesis.id,
    Prompts.Synthesis.sha256,
    "system prompt text",
    "rag-synthesis-input-v4",
    "rag-synthesis-output-v1",
    """{"schemaVersion":"rag-synthesis-input-v4"}""",
    16000,
    1,
    None
  )

  private def converse(text: String, stop: String = "end_turn"): String =
    s"""{"output":{"message":{"role":"assistant","content":[{"reasoningContent":{"reasoningText":{"text":"steps","signature":"s"}}},{"text":${ujson
        .write(
          ujson.Str(text)
        )}}]}},"stopReason":"$stop","usage":{"inputTokens":11,"outputTokens":7,"totalTokens":18},"metrics":{"latencyMs":5}}"""

  private def error(status: Int, code: String): StubAnswer =
    StubAnswer.json(status, s"""{"message":"stub $code"}""", Map("x-amzn-ErrorType" -> code))

  private def model(
      url: String,
      sink: ModelCallSink = ModelCallSink.none,
      sleeps: Sleeps = new Sleeps
  ) =
    BedrockLanguageModel
      .create(
        BedrockSettings(BedrockId, "us-east-1", Some(url), 2048, 5000, RetryPolicy(2)),
        fake,
        sink,
        sleep = sleeps.sleep
      )
      .fold(e => fail(e), identity)

  private def withStub[A](h: SeenRequest => StubAnswer)(body: LocalStub => A): A = {
    val s = new LocalStub(h)
    try body(s)
    finally s.close()
  }

  test("Converse through the endpoint override: request and response mapping") {
    withStub(_ =>
      StubAnswer.json(
        200,
        converse("""{"claims":[]}"""),
        Map("x-amzn-RequestId" -> "rid-bedrock-1")
      )
    ) { s =>
      val sink = new ModelCallSink.Collecting
      val m = model(s.url, sink)
      try {
        val r = m.complete(request).fold(e => fail(e.toString), identity)
        assertEquals(r.modelId, BedrockId)
        assertEquals(r.outputJson, """{"claims":[]}""")
        assertEquals(r.usage, Some(TokenUsage(11, 7, TokenCountSource.MODEL)))
        val req = s.requests.single
        assertEquals(req.method, "POST")
        assertEquals(req.path, s"/model/$BedrockId/converse")
        assert(
          req.header("authorization").exists(_.contains("/us-east-1/bedrock/aws4_request")),
          req.header("authorization").toString
        )
        val b = req.json.obj
        assertEquals(b("system").arr.map(_("text").str).toVector, Vector("system prompt text"))
        val msgs = b("messages").arr
        assertEquals(msgs.size, 1)
        assertEquals(msgs.head("role").str, "user")
        assertEquals(
          msgs.head("content").arr.map(_("text").str).toVector,
          Vector(request.inputJson)
        )
        assertEquals(b("inferenceConfig").obj.keySet.toSet, Set("maxTokens"))
        assertEquals(b("inferenceConfig")("maxTokens").num.toInt, 2048)
        val log = sink.records.single
        assertEquals(
          (log.provider, log.modelId, log.requestId),
          ("bedrock", BedrockId, Some("rid-bedrock-1"))
        )
        assertEquals((log.inputTokens, log.outputTokens, log.outcome), (11, 7, CallOutcome.OK))
        assertEquals(log.estimatedCostUsd, None, "no verified Bedrock price")
      } finally m.close()
    }
  }

  test("stop reasons: max_tokens, guardrail_intervened and tool_use are refused, not retried") {
    Vector(
      "max_tokens" -> CallOutcome.TRUNCATED,
      "guardrail_intervened" -> CallOutcome.REFUSED,
      "content_filtered" -> CallOutcome.REFUSED,
      "tool_use" -> CallOutcome.UNEXPECTED_STOP
    ).foreach { (stop, outcome) =>
      withStub(_ => StubAnswer.json(200, converse("{}", stop))) { s =>
        val sink = new ModelCallSink.Collecting
        val m = model(s.url, sink)
        try {
          val r = m.complete(request)
          assert(r.left.exists(_.isInstanceOf[ModelError.Refused]), s"$stop $r")
          assertEquals(s.requests.size, 1)
          assertEquals(sink.records.single.outcome, outcome)
        } finally m.close()
      }
    }
  }

  test(
    "SDK retries are off: a throttled call is retried only by models.maxRetries; 400 and quota errors are not retried"
  ) {
    withStub(_ => error(429, "ThrottlingException")) { s =>
      val sleeps = new Sleeps
      val sink = new ModelCallSink.Collecting
      val m = model(s.url, sink, sleeps)
      try {
        val r = m.complete(request)
        assert(r.left.exists(_.isInstanceOf[ModelError.Transient]), r.toString)
        assertEquals(s.requests.size, 3)
        assertEquals(sleeps.waits, Vector(500L, 1000L))
        assert(sink.records.forall(_.outcome == CallOutcome.HTTP_RETRYABLE))
        assert(r.left.exists(_.detail.contains("ThrottlingException")), r.toString)
      } finally m.close()
    }
    withStub(_ => error(400, "ValidationException")) { s =>
      val m = model(s.url)
      try {
        assert(m.complete(request).left.exists(_.isInstanceOf[ModelError.Refused]))
        assertEquals(s.requests.size, 1)
      } finally m.close()
    }
    withStub(_ => error(400, "ServiceQuotaExceededException")) { s =>
      val m = model(s.url)
      try {
        assert(m.complete(request).left.exists(_.isInstanceOf[ModelError.Unavailable]))
        assertEquals(s.requests.size, 1)
      } finally m.close()
    }
    withStub(_ => error(403, "AccessDeniedException")) { s =>
      val m = model(s.url)
      try {
        assert(m.complete(request).left.exists(_.isInstanceOf[ModelError.Unavailable]))
        assertEquals(s.requests.size, 1)
      } finally m.close()
    }
  }

  test("create refuses a missing invocation ID, a bad region and a plain-http remote endpoint") {
    def s(id: String = BedrockId, region: String = "us-east-1", ep: Option[String] = None) =
      BedrockSettings(id, region, ep, 100, 1000, RetryPolicy(0))
    assert(BedrockLanguageModel.create(s(id = ""), fake, ModelCallSink.none).isLeft)
    assert(BedrockLanguageModel.create(s(id = "has space"), fake, ModelCallSink.none).isLeft)
    assert(BedrockLanguageModel.create(s(region = "mars"), fake, ModelCallSink.none).isLeft)
    assert(
      BedrockLanguageModel
        .create(s(ep = Some("http://example.com")), fake, ModelCallSink.none)
        .isLeft
    )
    assert(BedrockLanguageModel.create(s(), null, ModelCallSink.none).isLeft)
  }
}
