package org.scholarchain.rag.clients

import munit.FunSuite

import org.scholarchain.core.config.{ModelsConfig, SecretsConfig}
import org.scholarchain.rag.embedding.{EmbeddingModels, LocalHashEmbedder}
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.storage.api.SecretError

/** P13B-B5 items 4 and 8: the provider switch, the config consumer rules (review P13B-R2-05 (a),
  * (c), (d) and R2-07) and the guard that no test can build a live client.
  */
class ModelClientsSpec extends FunSuite {

  import ClientFixtures.*

  // the rag-owned stub identity (review P13B-R5-10): no SDK type in this test
  private val stub = ClientAccess.Stub(StubIdentity.Default)

  private def withStub[A](h: SeenRequest => StubAnswer)(body: LocalStub => A): A = {
    val s = new LocalStub(h)
    try body(s)
    finally s.close()
  }

  private val planRequest = ModelRequest(
    ModelTask.PLAN_QUERY,
    Prompts.Planner.id,
    Prompts.Planner.sha256,
    Prompts.PlannerText,
    "rag-planner-input-v1",
    "rag-plan-output-v1",
    "{}",
    1000,
    1,
    None
  )

  private val both: SeenRequest => StubAnswer = r =>
    if (r.path == "/v1/messages") StubAnswer.json(200, message("{}"))
    else {
      val n = r.json("input").arr.size
      val items = (0 until n).map(i =>
        s"""{"object":"embedding","embedding":${ujson.write(
            ujson.Arr.from(Vector.fill(256)(ujson.Num(i + 1.0)))
          )},"index":$i}"""
      )
      StubAnswer.json(
        200,
        s"""{"object":"list","data":[${items.mkString(",")}],"usage":{"total_tokens":3}}"""
      )
    }

  test("guard: the default base URLs cannot build a live client in a test, stubbed or deployed") {
    val cfg = config(ModelsConfig.Anthropic, ModelsConfig.Voyage)
    val stubbed = ModelClients.build(cfg, reader(), stub, ModelCallSink.none)
    assert(
      stubbed.left.exists(_.contains("models.anthropic.baseUrl must be http://127.0.0.1")),
      stubbed
    )
    assert(
      stubbed.left.exists(_.contains("models.voyage.baseUrl must be http://127.0.0.1")),
      stubbed
    )
    assert(ModelClients.testFrameworkPresent)
    val deployed = ModelClients.deployed(cfg, reader(), ModelCallSink.none)
    assert(deployed.left.exists(_.contains("test framework")), deployed)
    // Bedrock: no endpoint override in a test is refused; the deployed path is refused too
    val bedrock = config(ModelsConfig.Bedrock)
    assert(
      ModelClients
        .build(bedrock, reader(), stub, ModelCallSink.none)
        .left
        .exists(_.contains("awsEndpoints.bedrockRuntime must be set")),
      "bedrock without override"
    )
    assert(
      ModelClients
        .deployed(bedrock, reader(), ModelCallSink.none)
        .left
        .exists(_.contains("test framework"))
    )
    // no key was read by any refused build
    val r = reader()
    ModelClients.build(cfg, r, stub, ModelCallSink.none)
    assertEquals((r.reads(AnthropicKeyId), r.reads(VoyageKeyId)), (0, 0))
  }

  test("deployed access refuses a plain-http base URL even outside a test framework check") {
    val cfg = config(ModelsConfig.Anthropic, anthropicUrl = "http://127.0.0.1:9")
    val problems = ModelClients.accessProblems(cfg, ClientAccess.Deployed)
    assert(
      problems.exists(_.contains("models.anthropic.baseUrl must be an https:// URL")),
      problems
    )
  }

  test(
    "local providers: the local model and the local embedder at s3Vectors.dimension (R2-05 (d))"
  ) {
    // models.embeddingDimension 256 must not size the local embedder of a 1024 index
    val cfg = config(indexDimension = Some(1024), embeddingDimension = Some(256))
    val c = ModelClients.build(cfg, reader(), stub, ModelCallSink.none).fold(e => fail(e), identity)
    try {
      assert(c.languageModel.isInstanceOf[LocalLanguageModel])
      assertEquals(c.documentEmbedder.modelId, EmbeddingModels.LocalHashId)
      assertEquals(c.documentEmbedder.dimension, 1024)
      assertEquals(c.queryEmbedder.dimension, 1024)
      assertEquals(c.documentEmbedder.embed("graph neural networks").map(_.size), Right(1024))
      assertEquals(
        c.documentEmbedder.embedBatch(Vector("a b", "c d")).map(_.map(_.size)),
        Right(Vector(1024, 1024))
      )
      // local providers are allowed in the deployed path: they make no call
      assert(ModelClients.deployed(cfg, reader(), ModelCallSink.none).isRight)
    } finally c.close()
  }

  test(
    "R2-05 (a): keys only from anthropicApiKeySecretId and voyageApiKeySecretId, once; modelEndpointSecretId never read"
  ) {
    withStub(both) { s =>
      val r = reader()
      val cfg =
        config(ModelsConfig.Anthropic, ModelsConfig.Voyage, anthropicUrl = s.url, voyageUrl = s.url)
      val c = ModelClients.build(cfg, r, stub, ModelCallSink.none).fold(e => fail(e), identity)
      try {
        assert(c.languageModel.isInstanceOf[AnthropicLanguageModel])
        assertEquals(c.languageModel.modelId, HaikuId)
        (1 to 3).foreach(_ => assert(c.languageModel.complete(planRequest).isRight))
        assert(c.documentEmbedder.embed("text").isRight)
        assert(c.queryEmbedder.embed("question").isRight)
        assertEquals(r.reads(AnthropicKeyId), 1)
        assertEquals(r.reads(VoyageKeyId), 1)
        assertEquals(r.reads(ModelEndpointId), 0)
        val sent = s.requests
        assert(
          sent.filter(_.path == "/v1/messages").forall(_.header("x-api-key").contains(AnthropicKey))
        )
        assert(
          sent
            .filter(_.path == "/v1/embeddings")
            .forall(_.header("authorization").contains(s"Bearer $VoyageKey"))
        )
        assert(sent.forall(q => !q.headers.values.flatten.exists(_.contains(EndpointValue))))
        assertEquals(
          sent.filter(_.path == "/v1/embeddings").map(_.json("input_type").str),
          Vector("document", "query")
        )
        assert(!c.toString.contains(AnthropicKey) && !c.toString.contains(VoyageKey))
      } finally c.close()
    }
  }

  test(
    "R2-05 (a): a live provider with only modelEndpointSecretId set is refused; that ID is not a fallback"
  ) {
    val only = SecretsConfig(modelEndpointSecretId = Some(ModelEndpointId))
    withStub(both) { s =>
      Vector(
        config(
          ModelsConfig.Anthropic,
          anthropicUrl = s.url,
          secrets = only
        ) -> "anthropicApiKeySecretId",
        config(
          embedding = ModelsConfig.Voyage,
          voyageUrl = s.url,
          secrets = only
        ) -> "voyageApiKeySecretId"
      ).foreach { (cfg, field) =>
        val r = reader()
        val out = ModelClients.build(cfg, r, stub, ModelCallSink.none)
        assert(out.left.exists(_.contains(s"secrets.$field is required")), out)
        assertEquals(r.reads(ModelEndpointId), 0)
      }
      assertEquals(s.requests.size, 0)
    }
  }

  test("an unreadable key is refused with the reader's fixed text, never the ID or a value") {
    withStub(both) { s =>
      val r = reader()
      r.failNext(SecretError.AccessDenied("AccessDeniedException"), 1)
      val out = ModelClients.build(
        config(ModelsConfig.Anthropic, anthropicUrl = s.url),
        r,
        stub,
        ModelCallSink.none
      )
      assert(out.left.exists(_.contains("secret access denied (AccessDeniedException)")), out)
      assert(!out.left.exists(_.contains(AnthropicKeyId)))
    }
  }

  test(
    "unknown providers, a missing Bedrock model ID and mismatched recorded model IDs are refused"
  ) {
    val base = config()
    val badLlm = base.copy(models = base.models.copy(llmProvider = "openai"))
    assert(
      ModelClients
        .build(badLlm, reader(), stub, ModelCallSink.none)
        .left
        .exists(_.contains("models.llmProvider"))
    )
    val badEmb = base.copy(models = base.models.copy(embeddingProvider = "cohere"))
    assert(
      ModelClients
        .build(badEmb, reader(), stub, ModelCallSink.none)
        .left
        .exists(_.contains("models.embeddingProvider"))
    )
    val noBedrockId = config(
      ModelsConfig.Bedrock,
      bedrockEndpoint = Some("http://127.0.0.1:9"),
      bedrockModel = None
    )
    assert(
      ModelClients
        .build(noBedrockId, reader(), stub, ModelCallSink.none)
        .left
        .exists(_.contains("models.bedrock.modelId is required"))
    )
    withStub(both) { s =>
      val a = config(ModelsConfig.Anthropic, anthropicUrl = s.url)
      val other = a.copy(models = a.models.copy(synthesisModel = "claude-other"))
      assert(
        ModelClients
          .build(other, reader(), stub, ModelCallSink.none)
          .left
          .exists(_.contains("synthesisModel"))
      )
    }
  }

  test(
    "R2-07 at the factory: a Voyage dimension outside 256/512/1024/2048 or unequal to the index is refused"
  ) {
    withStub(both) { s =>
      val d300 = config(
        embedding = ModelsConfig.Voyage,
        voyageUrl = s.url,
        indexDimension = Some(300),
        embeddingDimension = Some(300)
      )
      assert(
        ModelClients
          .build(d300, reader(), stub, ModelCallSink.none)
          .left
          .exists(_.contains("256, 512, 1024, 2048"))
      )
      val unequal =
        config(embedding = ModelsConfig.Voyage, voyageUrl = s.url, indexDimension = Some(512))
      assert(
        ModelClients
          .build(unequal, reader(), stub, ModelCallSink.none)
          .left
          .exists(_.contains("s3Vectors.dimension")),
        "the default 256 is not the 512 index"
      )
      val ok = config(
        embedding = ModelsConfig.Voyage,
        voyageUrl = s.url,
        indexDimension = Some(512),
        embeddingDimension = Some(512)
      )
      val c =
        ModelClients.build(ok, reader(), stub, ModelCallSink.none).fold(e => fail(e), identity)
      try assertEquals(c.documentEmbedder.dimension, 512)
      finally c.close()
    }
  }

  test("a stubbed Bedrock provider is built through the endpoint override") {
    withStub(_ =>
      StubAnswer.json(
        200,
        """{"output":{"message":{"role":"assistant","content":[{"text":"{}"}]}},"stopReason":"end_turn","usage":{"inputTokens":1,"outputTokens":1,"totalTokens":2}}"""
      )
    ) { s =>
      val cfg = config(ModelsConfig.Bedrock, bedrockEndpoint = Some(s.url))
      val r = reader()
      val c = ModelClients.build(cfg, r, stub, ModelCallSink.none).fold(e => fail(e), identity)
      try {
        assert(c.languageModel.isInstanceOf[BedrockLanguageModel])
        assertEquals(c.languageModel.modelId, BedrockId)
        assert(c.languageModel.complete(planRequest).isRight)
        assertEquals(s.requests.single.path, s"/model/$BedrockId/converse")
        assertEquals(
          (r.reads(AnthropicKeyId), r.reads(ModelEndpointId)),
          (0, 0),
          "Bedrock needs no key"
        )
      } finally c.close()
    }
  }

  test("R2-05 (c): a base URL may carry a path; the API path is never doubled") {
    def j(base: String, res: String = "messages") = BaseUrls.join(base, res).map(_.toString)
    assertEquals(j("https://api.anthropic.com"), Right("https://api.anthropic.com/v1/messages"))
    assertEquals(j("https://proxy.example/v1"), Right("https://proxy.example/v1/messages"))
    assertEquals(
      j("https://proxy.example/anthropic"),
      Right("https://proxy.example/anthropic/v1/messages")
    )
    assertEquals(
      j("https://proxy.example/anthropic/v1"),
      Right("https://proxy.example/anthropic/v1/messages")
    )
    assertEquals(j("https://proxy.example/v10"), Right("https://proxy.example/v10/v1/messages"))
    assertEquals(
      j("https://api.voyageai.com", "embeddings"),
      Right("https://api.voyageai.com/v1/embeddings")
    )
    assertEquals(
      j("http://127.0.0.1:8080/v1", "embeddings"),
      Right("http://127.0.0.1:8080/v1/embeddings")
    )
    Vector(
      "https://proxy.example/v1/",
      "https://proxy.example?a=1",
      "https://u:p@proxy.example",
      "http://proxy.example",
      "ftp://x"
    )
      .foreach(b => assert(j(b).isLeft, b))
    withStub(_ => StubAnswer.json(200, message("{}"))) { s =>
      val c = ModelClients
        .build(
          config(ModelsConfig.Anthropic, anthropicUrl = s"${s.url}/v1"),
          reader(),
          stub,
          ModelCallSink.none
        )
        .fold(e => fail(e), identity)
      try c.languageModel.complete(planRequest)
      finally c.close()
      assertEquals(s.requests.single.path, "/v1/messages")
    }
  }

  test(
    "every call through the factory emits one log record to the sink; the sink cannot fail a call"
  ) {
    withStub(both) { s =>
      val sink = new ModelCallSink.Collecting
      val cfg =
        config(ModelsConfig.Anthropic, ModelsConfig.Voyage, anthropicUrl = s.url, voyageUrl = s.url)
      val c = ModelClients.build(cfg, reader(), stub, sink).fold(e => fail(e), identity)
      try {
        c.languageModel.complete(planRequest)
        c.documentEmbedder.embedBatch(Vector("a", "b"))
        assertEquals(
          sink.records.map(r => (r.provider, r.task)),
          Vector("anthropic" -> "PLAN_QUERY", "voyage" -> "EMBED_DOCUMENT")
        )
        sink.records.map(ModelCallLog.toJson).foreach { j =>
          assert(
            !j.contains(AnthropicKey) && !j.contains(VoyageKey) && !j
              .contains(Prompts.PlannerText.take(40)),
            j
          )
        }
      } finally c.close()
      val throwing: ModelCallSink = _ => throw new RuntimeException("sink down")
      val c2 = ModelClients.build(cfg, reader(), stub, throwing).fold(e => fail(e), identity)
      try assert(c2.languageModel.complete(planRequest).isRight)
      finally c2.close()
    }
  }

  test(
    "P13B-R5-10: no public member of ModelClients, ClientAccess or StubIdentity carries an AWS SDK type"
  ) {
    val classes: Vector[Class[?]] = Vector(
      classOf[ModelClients],
      ModelClients.getClass,
      classOf[ClientAccess],
      ClientAccess.getClass,
      classOf[ClientAccess.Stub],
      ClientAccess.Stub.getClass,
      classOf[StubIdentity],
      StubIdentity.getClass,
      classOf[ModelClientOptions]
    )
    def sdk(c: Class[?]) = c.getName.startsWith("software.amazon.awssdk")
    val leaks = classes.flatMap { c =>
      c.getMethods.toVector.collect {
        case m if sdk(m.getReturnType) || m.getParameterTypes.exists(sdk) =>
          s"${c.getName}.${m.getName}"
      } ++ c.getConstructors.toVector.collect {
        case k if k.getParameterTypes.exists(sdk) => s"${c.getName}.<init>"
      } ++ c.getFields.toVector.collect {
        case f if sdk(f.getType) => s"${c.getName}.${f.getName}"
      }
    }
    assertEquals(leaks, Vector.empty)
  }

  test("P13B-R5-10: a stub key ID must be AKIDSTUB plus 12 of [A-Z0-9]; the refusal never echoes") {
    assertEquals(StubIdentity.Default.keyId, "AKIDSTUBFAKE00000000")
    assertEquals(
      StubIdentity.of("AKIDSTUBTEST00000001").map(_.keyId),
      Right("AKIDSTUBTEST00000001")
    )
    Vector(
      "AKIAABCDEFGHIJKLMNOP",
      "ASIAABCDEFGHIJKLMNOP",
      "AKIDSTUBshort",
      "AKIDSTUBfake00000000",
      "AKIDSTUBFAKE000000001",
      "",
      null
    ).foreach { k =>
      val r = StubIdentity.of(k)
      assert(r.isLeft, String.valueOf(k))
      if (k != null && k.nonEmpty) assert(!r.left.exists(_.contains(k)), k)
    }
    assert(!StubIdentity.Default.toString.contains(StubIdentity.Default.signingText))
    assertEquals(ClientAccess.Stub(), ClientAccess.Stub(StubIdentity.Default))
    assert(
      ModelClients
        .accessProblems(config(), ClientAccess.Stub(null))
        .exists(_.contains("StubIdentity"))
    )
  }

  test("P13B-R5-10: a stubbed Bedrock client signs with the given stub identity's key ID") {
    val answer =
      """{"output":{"message":{"role":"assistant","content":[{"text":"{}"}]}},"stopReason":"end_turn","usage":{"inputTokens":1,"outputTokens":1,"totalTokens":2}}"""
    val other = StubIdentity.of("AKIDSTUBOTHER0000001").fold(e => fail(e), identity)
    Vector(ClientAccess.Stub() -> StubIdentity.Default, ClientAccess.Stub(other) -> other).foreach {
      (access, id) =>
        withStub(_ => StubAnswer.json(200, answer)) { s =>
          val cfg = config(ModelsConfig.Bedrock, bedrockEndpoint = Some(s.url))
          val c =
            ModelClients
              .build(cfg, reader(), access, ModelCallSink.none)
              .fold(e => fail(e), identity)
          try assert(c.languageModel.complete(planRequest).isRight)
          finally c.close()
          val auth = s.requests.single.header("authorization").getOrElse("")
          assert(auth.contains(s"Credential=${id.keyId}/"), auth)
          assert(!auth.contains("AKIA") && !auth.contains("ASIA"), auth)
        }
    }
  }

  test(
    "P13B-R5-03: the factory's language model reports a client descriptor with the embedding provider"
  ) {
    withStub(both) { s =>
      val cfg =
        config(ModelsConfig.Anthropic, ModelsConfig.Voyage, anthropicUrl = s.url, voyageUrl = s.url)
      val c = ModelClients
        .build(cfg, reader(), stub, ModelCallSink.none, ModelClientOptions(effort = "high"))
        .fold(e => fail(e), identity)
      try {
        val d = c.clientDescriptor.get
        assertEquals(c.languageModel.clientDescriptor, Some(d))
        assertEquals(
          (d.provider, d.effort, d.embeddingProvider, d.embeddingModel),
          ("anthropic", Some("high"), Some("voyage"), Some(EmbeddingModels.VoyageLiteId))
        )
      } finally c.close()
    }
    withStub(_ =>
      StubAnswer.json(
        200,
        """{"output":{"message":{"role":"assistant","content":[{"text":"{}"}]}},"stopReason":"end_turn","usage":{"inputTokens":1,"outputTokens":1,"totalTokens":2}}"""
      )
    ) { s =>
      val c = ModelClients
        .build(
          config(ModelsConfig.Bedrock, bedrockEndpoint = Some(s.url)),
          reader(),
          stub,
          ModelCallSink.none
        )
        .fold(e => fail(e), identity)
      try {
        val d = c.clientDescriptor.get
        assertEquals(
          (d.provider, d.apiVersion, d.effort, d.structuredOutputs, d.baseUrlRule),
          ("bedrock", None, None, false, None)
        )
        assert(ClientDescriptor.valid(d))
      } finally c.close()
    }
    val local =
      ModelClients.build(config(), reader(), stub, ModelCallSink.none).fold(e => fail(e), identity)
    try assertEquals(local.clientDescriptor, None)
    finally local.close()
  }

  test("the local embedder is LocalHashEmbedder and the local model refuses adjudication") {
    val c =
      ModelClients.build(config(), reader(), stub, ModelCallSink.none).fold(e => fail(e), identity)
    try {
      assertEquals(c.documentEmbedder.modelId, LocalHashEmbedder.of(256).toOption.get.modelId)
      val adj = AdjudicationRequests
        .request(
          "rules\n<untrusted_candidate_data>\n" +
            """{"task":"WORK","leftId":"w1","rightId":"w2","idVerdict":"NONE","baseScore":0.5,"allowedEvidence":[],"left":{},"right":{}}""" +
            "\n</untrusted_candidate_data>\n"
        )
        .fold(e => fail(e), identity)
      assert(c.languageModel.complete(adj).left.exists(_.isInstanceOf[ModelError.Refused]))
    } finally c.close()
  }
}
