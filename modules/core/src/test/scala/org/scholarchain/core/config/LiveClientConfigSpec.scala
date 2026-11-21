package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ScholarPickler, TestSupport, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** P13B-B3: the live-client configuration added in place to `config-v1`: the Anthropic and Voyage
  * API key references, the model provider switches and limits, the Anthropic, Voyage and Bedrock
  * sections, the QueryJob and IdempotencyKey table names, the embedding queue URLs and the AWS SDK
  * endpoint overrides. Every addition is optional, so every earlier document still loads.
  *
  * Every secret reference here is a fictional Secrets Manager name or ARN (the AWS documentation
  * account ID); no key value appears anywhere. Every URL is fictional (`.invalid`, `localhost`) or
  * a provider's public API host used as the documented default.
  */
class LiveClientConfigSpec extends FunSuite with TestSupport {

  private def resolve(
      tree: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(Vector(ConfigLayer("test", tree)), env)

  private def violations(r: Either[Vector[Violation], ScholarChainConfig]): Vector[Violation] =
    r.left.getOrElse(fail(s"expected violations, got: $r"))

  private def rejects(tree: ujson.Value, code: ViolationCode, path: String): Vector[Violation] = {
    val vs = violations(resolve(tree))
    assert(
      vs.exists(v => v.code == code && v.path == path),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )
    vs
  }

  /** A copy of `tree` with `dotted` set to `value`, creating intermediate objects. */
  private def put(tree: ujson.Value, dotted: String, value: ujson.Value): ujson.Value = {
    val parts = dotted.split('.').toVector
    val parent = parts.init.foldLeft(tree) { (node, key) =>
      node.obj.get(key) match {
        case Some(o: ujson.Obj) => o
        case _                  =>
          val created = ujson.Obj()
          node.obj.put(key, created)
          created
      }
    }
    parent.obj.put(parts.last, value)
    tree
  }

  /** The sample (local providers, no new value) with the given values set. */
  private def sampleWith(values: (String, ujson.Value)*): ujson.Value =
    values.foldLeft(sampleTree)((t, kv) => put(t, kv._1, kv._2))

  /** The full sample (Anthropic and Voyage providers, every new value set) with values set. */
  private def fullWith(values: (String, ujson.Value)*): ujson.Value =
    values.foldLeft(fullSampleTree)((t, kv) => put(t, kv._1, kv._2))

  private def s(v: String): ujson.Value = ujson.Str(v)
  private def n(v: Int): ujson.Value = ujson.Num(v)

  // ---- schema ---------------------------------------------------------------------------------

  test("every added field: path, environment name, kind; optional and env-overridable") {
    val specs = LiveClientConfigSpec.AddedFields.map { (path, env, kind) =>
      val spec = ConfigSchema.spec(path.split('.').toVector).getOrElse(fail(s"no spec for $path"))
      assertEquals(spec.envName, env, path)
      assertEquals(spec.kind, kind, path)
      assert(!spec.required, path)
      assert(spec.envOverridable, path)
      assertEquals(spec.requiredWithSection, None, path)
      spec
    }
    assertEquals(specs.size, 25)
    assertEquals(LiveClientConfigSpec.AddedPaths.size, 25)
  }

  test("the typed defaults are the documented values") {
    val m = ModelsConfig("e", "s", "v")
    assertEquals(m.llmProvider, "local")
    assertEquals(m.embeddingProvider, "local")
    assertEquals(m.embeddingDimension, None)
    assertEquals(m.effectiveEmbeddingDimension, 256)
    assertEquals(m.maxOutputTokens, 1024)
    assertEquals(m.requestTimeoutMs, 30000)
    assertEquals(m.maxRetries, 2)
    assertEquals(m.anthropic, AnthropicModelConfig("claude-haiku-5-5", "https://api.anthropic.com"))
    assertEquals(m.voyage, VoyageModelConfig("voyage-4-lite", "https://api.voyageai.com"))
    assertEquals(m.bedrock, BedrockModelConfig(None, None))
    assertEquals(m.bedrock.invocationId, None)
    assertEquals(ModelsConfig.LlmProviders, Vector("anthropic", "bedrock", "local"))
    assertEquals(ModelsConfig.EmbeddingProviders, Vector("voyage", "local"))
    assertEquals(
      (
        ModelsConfig.MaxOutputTokensLimit,
        ModelsConfig.MaxRequestTimeoutMs,
        ModelsConfig.MaxRetries
      ),
      (64000, 600000, 10)
    )
    assertEquals(SecretsConfig().anthropicApiKeySecretId, None)
    assertEquals(SecretsConfig().voyageApiKeySecretId, None)
    assertEquals(QueuesConfig(), QueuesConfig(None, None))
    assertEquals(AwsEndpointsConfig().overrides, Vector.empty)
    assertEquals(sampleDynamoDb.queryJob, None)
    assertEquals(sampleDynamoDb.idempotencyKey, None)
  }

  test("Bedrock invocation ID: the inference profile when set, else the model ID") {
    assertEquals(BedrockModelConfig(Some("m"), None).invocationId, Some("m"))
    assertEquals(BedrockModelConfig(Some("m"), Some("p")).invocationId, Some("p"))
    assertEquals(BedrockModelConfig(None, Some("p")).invocationId, Some("p"))
  }

  // ---- backwards compatibility ----------------------------------------------------------------

  /** A Phase 12 task environment, shaped like `infra/terraform/envs/course` derives it: every
    * `config-v1` field Terraform sets, the non-schema `SCHOLARCHAIN_SERVICES_MODE`, and the Phase
    * 12 queue names outside the `SCHOLARCHAIN_` scheme. Fictional names; no secret value.
    */
  private val phase12Env: Map[String, String] = {
    def kebab(id: String) = id.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase
    val tables = DynamoDbConfig.Tables.map((field, logical) =>
      ConfigSchema.envName(Vector("dynamoDb", field)) -> s"scholarchain-course-${kebab(logical)}"
    )
    Map(
      "SCHOLARCHAIN_APPLICATION_ENVIRONMENT" -> "course",
      "SCHOLARCHAIN_APPLICATION_REGION" -> "us-east-1",
      "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID" -> "123456789012",
      "SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> "example-course-raw",
      "SCHOLARCHAIN_STORAGE_CURATED_BUCKET" -> "example-course-curated",
      "SCHOLARCHAIN_STORAGE_GRAPH_BUCKET" -> "example-course-graph",
      "SCHOLARCHAIN_STORAGE_RAG_BUCKET" -> "example-course-rag",
      "SCHOLARCHAIN_STORAGE_REPORTS_BUCKET" -> "example-course-reports",
      "SCHOLARCHAIN_STORAGE_LOGS_BUCKET" -> "example-course-logs",
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.example.invalid",
      "SCHOLARCHAIN_NEPTUNE_PORT" -> "8182",
      "SCHOLARCHAIN_NEPTUNE_QUERY_TIMEOUT_MS" -> "5000",
      "SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN" -> sampleLoaderRoleArn,
      "SCHOLARCHAIN_S3_VECTORS_VECTOR_BUCKET" -> "example-course-vectors",
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_RESEARCHERS" -> "researcher-profile-v1",
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_COMMUNITIES" -> "collaboration-community-v1",
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_ABSTRACTS" -> "paper-abstract-v1",
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_PATHS" -> "collaboration-path-v1",
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_TOPIC_INSTITUTIONS" -> "topic-institution-summary-v1",
      "SCHOLARCHAIN_S3_VECTORS_DIMENSION" -> "256",
      "SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC" -> "cosine",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_POLICY_VERSION" -> "researcher-identity-policy/2",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_ACCEPT_THRESHOLD" -> "0.9",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_REJECT_THRESHOLD" -> "0.2",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_LLM_BAND_MIN" -> "0.4",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_LLM_BAND_MAX" -> "0.8",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_MAX_EVIDENCE_PER_DECISION" -> "64",
      "SCHOLARCHAIN_GRAPH_POLICY_VERSION" -> "coauthor-v1",
      "SCHOLARCHAIN_GRAPH_WINDOWS" -> "1960-1995,1996-2009,2010-2029",
      "SCHOLARCHAIN_BRIDGE_ALGORITHM" -> "sampled-brandes/1",
      "SCHOLARCHAIN_BRIDGE_SAMPLE_SIZE" -> "64",
      "SCHOLARCHAIN_BRIDGE_MAX_ITERATIONS" -> "10",
      "SCHOLARCHAIN_BRIDGE_RANDOM_SEED" -> "42",
      "SCHOLARCHAIN_RETRIEVAL_GRAPH_LIMIT" -> "100",
      "SCHOLARCHAIN_RETRIEVAL_VECTOR_LIMIT" -> "30",
      "SCHOLARCHAIN_RETRIEVAL_CONTEXT_TOKEN_BUDGET" -> "12000",
      "SCHOLARCHAIN_RETRIEVAL_FUSION_POLICY_VERSION" -> "fusion-v1",
      "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL" -> "voyage-4-lite",
      "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL" -> "claude-haiku-5-5",
      "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL" -> "claude-haiku-5-5",
      "SCHOLARCHAIN_OPERATIONS_SYNCHRONOUS_DEADLINE_MS" -> "15000",
      "SCHOLARCHAIN_OPERATIONS_MAX_WORKFLOW_RETRIES" -> "2",
      "SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS" -> "4",
      "SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID" ->
        "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain-course/api-token-AbCdEf",
      "SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID" ->
        "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain-course/anthropic-AbCdEf",
      "SCHOLARCHAIN_SERVICES_MODE" -> "deployed",
      "EMBEDDING_QUEUE_URL" -> sampleQueueUrl,
      "EMBEDDING_DLQ_URL" -> sampleDlqUrl
    ) ++ tables
  }

  test("a Phase 12 task environment, with none of the new names, still loads with the defaults") {
    val c = okAll(ConfigLoader.fromEnvironment(phase12Env))
    assertEquals(c.models.embeddingModel, "voyage-4-lite")
    assertEquals(c.models.llmProvider, "local")
    assertEquals(c.models.embeddingProvider, "local")
    assertEquals(
      c.models.copy(embeddingModel = "e", synthesisModel = "s", verificationModel = "v"),
      ModelsConfig("e", "s", "v")
    )
    assertEquals(c.secrets.anthropicApiKeySecretId, None)
    assertEquals(c.secrets.voyageApiKeySecretId, None)
    assert(c.secrets.modelEndpointSecretId.isDefined)
    // The Phase 12 queue names are outside the SCHOLARCHAIN_ scheme and are not read.
    assertEquals(c.queues, QueuesConfig())
    assertEquals(c.awsEndpoints, AwsEndpointsConfig())
    val d = c.dynamoDb.getOrElse(fail("no dynamoDb"))
    assertEquals((d.queryJob, d.idempotencyKey), (None, None))
    assertEquals(d.queryRuntimeByLogicalId, Map.empty[String, String])
    assertEquals(d.physicalByLogicalId.size, 16)
  }

  test("an earlier config-v1 document loads to the same values; the codec reads it too") {
    assertEquals(resolve(sampleTree), Right(sample))
    assertEquals(ScholarPickler.read[ScholarChainConfig](sampleJson), sample)
    assertEquals(
      sample.models,
      ModelsConfig(
        "example-embedding-model",
        "example-synthesis-model",
        "example-verification-model"
      )
    )
    // The earlier document names models that no provider rule ties to anything: local providers.
    assertNotEquals(sample.models.synthesisModel, sample.models.anthropic.modelId)
  }

  test("an earlier dynamoDb section without the query runtime tables still loads") {
    val t = fullWith()
    t("dynamoDb").obj.remove("queryJob")
    t("dynamoDb").obj.remove("idempotencyKey")
    t("dynamoDb").obj.remove("evidenceLookup") // P15-WO-11; see EvidenceLookupConfigSpec
    val d = okAll(resolve(t)).dynamoDb.getOrElse(fail("no dynamoDb"))
    assertEquals(d, sampleDynamoDb)
    assertEquals(d.byFieldName.size, 16)
    assertEquals(d.queryRuntimeByLogicalId, Map.empty[String, String])
  }

  test("no MISSING_FIELD for any added value when nothing sets it") {
    val vs = violations(ConfigResolver.resolve(Vector.empty, Map.empty))
    val missing = vs.filter(_.code == MISSING_FIELD).map(_.path).toSet
    LiveClientConfigSpec.AddedPaths.foreach(p => assert(!missing.contains(p), p))
  }

  // ---- positive: documents, HOCON, environment ------------------------------------------------

  test("the full document resolves to the typed configuration, every added value set") {
    val c = okAll(resolve(fullSampleTree))
    assertEquals(c, fullSample)
    assertEquals(c.models, fullModels)
    assertEquals(c.awsEndpoints, fullEndpoints)
    assertEquals(
      c.dynamoDb.map(_.queryRuntimeByLogicalId),
      Some(Map("QueryJob" -> "example-query-job", "IdempotencyKey" -> "example-idempotency-key"))
    )
    assertEquals(c.awsEndpoints.overrides.map(_._1), fullEndpoints.byFieldName.map(_._1))
  }

  test("a HOCON document selects the providers and sets the new values") {
    val dev =
      """models {
        |  embeddingModel = voyage-4-lite
        |  synthesisModel = claude-haiku-5-5
        |  verificationModel = claude-haiku-5-5
        |  llmProvider = anthropic
        |  embeddingProvider = voyage
        |  embeddingDimension = 256
        |  maxRetries = 0
        |  anthropic.baseUrl = "http://127.0.0.1:18080"
        |  voyage { baseUrl = "http://localhost:18081/stub" }
        |}
        |s3Vectors { dimension = 256, distanceMetric = cosine }
        |secrets {
        |  anthropicApiKeySecretId = "scholarchain/dev/anthropic-api-key"
        |  voyageApiKeySecretId = "arn:aws:secretsmanager:us-east-1:123456789012:secret:voyage-AbCdEf"
        |}
        |queues.embeddingQueueUrl = "http://localhost:9324/000000000000/embedding"
        |awsEndpoints.sqs = "http://localhost:9324"
        |""".stripMargin
    val c = okAll(
      ConfigLoader.load(
        Vector(
          ConfigDocument("application.conf", sampleJson),
          ConfigDocument("application-dev.conf", dev)
        ),
        HoconDocumentParser,
        Map.empty
      )
    )
    assertEquals(c.models.llmProvider, "anthropic")
    assertEquals(c.models.embeddingProvider, "voyage")
    assertEquals(
      c.models.anthropic,
      AnthropicModelConfig("claude-haiku-5-5", "http://127.0.0.1:18080")
    )
    assertEquals(c.models.voyage, VoyageModelConfig("voyage-4-lite", "http://localhost:18081/stub"))
    assertEquals(c.models.maxRetries, 0)
    assertEquals(c.models.maxOutputTokens, 1024)
    assertEquals(c.queues.embeddingQueueUrl, Some("http://localhost:9324/000000000000/embedding"))
    assertEquals(c.queues.embeddingDlqUrl, None)
    assertEquals(c.awsEndpoints.overrides, Vector("sqs" -> "http://localhost:9324"))
    assertEquals(c.secrets.anthropicApiKeySecretId, Some("scholarchain/dev/anthropic-api-key"))
  }

  test("every added value can be set from its environment variable alone") {
    val env = Map(
      "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID" -> "env/anthropic-key-ref",
      "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID" -> "env/voyage-key-ref",
      "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL" -> "env-voyage-model",
      "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL" -> "us.env.bedrock-profile",
      "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL" -> "us.env.bedrock-profile",
      "SCHOLARCHAIN_MODELS_LLM_PROVIDER" -> "bedrock",
      "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER" -> "voyage",
      "SCHOLARCHAIN_MODELS_EMBEDDING_DIMENSION" -> "512",
      "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS" -> "4000",
      "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS" -> "45000",
      "SCHOLARCHAIN_MODELS_MAX_RETRIES" -> "5",
      "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID" -> "env-anthropic-model",
      "SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL" -> "https://anthropic-proxy.example.invalid/v1",
      "SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID" -> "env-voyage-model",
      "SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL" -> "http://127.0.0.1:18081",
      "SCHOLARCHAIN_MODELS_BEDROCK_MODEL_ID" -> "env.bedrock-model-v1:0",
      "SCHOLARCHAIN_MODELS_BEDROCK_INFERENCE_PROFILE_ID" -> "us.env.bedrock-profile",
      "SCHOLARCHAIN_S3_VECTORS_DIMENSION" -> "512",
      "SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC" -> "cosine",
      "SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL" -> sampleQueueUrl,
      "SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL" -> sampleDlqUrl,
      "SCHOLARCHAIN_AWS_ENDPOINTS_S3" -> "http://localhost:1001",
      "SCHOLARCHAIN_AWS_ENDPOINTS_DYNAMO_DB" -> "http://localhost:1002",
      "SCHOLARCHAIN_AWS_ENDPOINTS_S3_VECTORS" -> "http://localhost:1003",
      "SCHOLARCHAIN_AWS_ENDPOINTS_NEPTUNE_DATA" -> "http://localhost:1004",
      "SCHOLARCHAIN_AWS_ENDPOINTS_SQS" -> "http://localhost:1005",
      "SCHOLARCHAIN_AWS_ENDPOINTS_SECRETS_MANAGER" -> "http://localhost:1006",
      "SCHOLARCHAIN_AWS_ENDPOINTS_BEDROCK_RUNTIME" -> "http://localhost:1007"
    )
    val c = okAll(
      ConfigLoader.fromEnvironment(
        phase12Env ++ env + (
          "SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB" -> "scholarchain-course-query-job"
        ) + ("SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY" -> "scholarchain-course-idempotency-key")
      )
    )
    assertEquals(
      c.secrets.copy(modelEndpointSecretId = None, apiTokenSecretId = None),
      SecretsConfig(
        anthropicApiKeySecretId = Some("env/anthropic-key-ref"),
        voyageApiKeySecretId = Some("env/voyage-key-ref")
      )
    )
    assertEquals(
      c.models,
      ModelsConfig(
        embeddingModel = "env-voyage-model",
        synthesisModel = "us.env.bedrock-profile",
        verificationModel = "us.env.bedrock-profile",
        llmProvider = "bedrock",
        embeddingProvider = "voyage",
        embeddingDimension = Some(512),
        maxOutputTokens = 4000,
        requestTimeoutMs = 45000,
        maxRetries = 5,
        anthropic = AnthropicModelConfig(
          "env-anthropic-model",
          "https://anthropic-proxy.example.invalid/v1"
        ),
        voyage = VoyageModelConfig("env-voyage-model", "http://127.0.0.1:18081"),
        bedrock = BedrockModelConfig(Some("env.bedrock-model-v1:0"), Some("us.env.bedrock-profile"))
      )
    )
    assertEquals(c.queues, QueuesConfig(Some(sampleQueueUrl), Some(sampleDlqUrl)))
    assertEquals(
      c.awsEndpoints.overrides.map(_._2),
      (1001 to 1007).map(p => s"http://localhost:$p").toVector
    )
    assertEquals(
      c.dynamoDb.map(_.queryRuntimeByLogicalId),
      Some(
        Map(
          "QueryJob" -> "scholarchain-course-query-job",
          "IdempotencyKey" -> "scholarchain-course-idempotency-key"
        )
      )
    )
  }

  test("an environment variable overrides a document value; an empty one counts as unset") {
    val env = Map("SCHOLARCHAIN_MODELS_MAX_RETRIES" -> "7", "SCHOLARCHAIN_AWS_ENDPOINTS_S3" -> "")
    val c = okAll(resolve(fullSampleTree, env))
    assertEquals(c.models.maxRetries, 7)
    assertEquals(c.awsEndpoints.s3, fullEndpoints.s3)
  }

  test("an integer from the environment is parsed; a non-integer is INVALID_VALUE by name") {
    Seq(
      "models.embeddingDimension",
      "models.maxOutputTokens",
      "models.requestTimeoutMs",
      "models.maxRetries"
    )
      .foreach { p =>
        val env = Map(ConfigSchema.envName(p.split('.').toVector) -> "lots")
        val vs = violations(resolve(sampleTree, env))
        assertEquals(vs.map(v => (v.code, v.path)), Vector((INVALID_VALUE, p)))
        assert(
          vs.head.message.contains(ConfigSchema.envName(p.split('.').toVector)),
          vs.head.message
        )
      }
  }

  // ---- null and defaults ----------------------------------------------------------------------

  test("null for a defaulted value or section means unset: the typed default applies") {
    val t = fullWith(
      "models.maxRetries" -> ujson.Null,
      "models.anthropic" -> ujson.Null,
      "queues" -> ujson.Null,
      "awsEndpoints" -> ujson.Null
    )
    // The anthropic section reverts to its default model ID, so the recorded IDs must follow.
    put(t, "models.synthesisModel", s("claude-haiku-5-5"))
    put(t, "models.verificationModel", s("claude-haiku-5-5"))
    val c = okAll(resolve(t))
    assertEquals(c.models.maxRetries, 2)
    assertEquals(c.models.anthropic, AnthropicModelConfig())
    assertEquals(c.queues, QueuesConfig())
    assertEquals(c.awsEndpoints, AwsEndpointsConfig())
  }

  test("a later document can unset an earlier value with null") {
    val later = ujson.read("""{"models": {"embeddingDimension": null, "bedrock": null}}""")
    val c = okAll(
      ConfigResolver.resolve(
        Vector(
          ConfigLayer("base", put(fullSampleTree, "s3Vectors.dimension", n(256))),
          ConfigLayer("dev", later)
        ),
        Map.empty
      )
    )
    assertEquals(c.models.embeddingDimension, None)
    assertEquals(c.models.effectiveEmbeddingDimension, 256)
    assertEquals(c.models.bedrock, BedrockModelConfig())
  }

  test("secrets set to null is the empty SecretsConfig, not a null reference") {
    val c = okAll(resolve(sampleWith("secrets" -> ujson.Null)))
    assertEquals(c.secrets, SecretsConfig())
  }

  test("unknown keys in the new sections are UNKNOWN_CONFIG_KEY; a section must be an object") {
    Seq(
      "models.anthropic.apiKey",
      "models.voyage.key",
      "models.bedrock.region",
      "queues.jobQueueUrl",
      "awsEndpoints.neptune",
      "secrets.anthropicApiKey",
      "dynamoDb.queryJobs"
    ).foreach { p =>
      rejects(fullWith(p -> s("fake-placeholder")), UNKNOWN_CONFIG_KEY, s"test:$p")
    }
    rejects(sampleWith("queues" -> s("x")), INVALID_VALUE, "test:queues")
    rejects(sampleWith("models.anthropic" -> s("x")), INVALID_VALUE, "test:models.anthropic")
  }

  // ---- (1) enums and ranges -------------------------------------------------------------------

  test("llmProvider and embeddingProvider accept only their listed values") {
    Seq("anthropic", "bedrock", "local").foreach { p =>
      val t = sampleWith(
        "models.llmProvider" -> s(p),
        "models.synthesisModel" -> s("m"),
        "models.verificationModel" -> s("m"),
        "models.anthropic.modelId" -> s("m"),
        "models.bedrock.modelId" -> s("m"),
        "secrets.anthropicApiKeySecretId" -> s("ref/anthropic")
      )
      assertEquals(resolve(t).map(_.models.llmProvider), Right(p))
    }
    Seq("Anthropic", "ANTHROPIC", "openai", "voyage", "", " local").foreach { p =>
      rejects(sampleWith("models.llmProvider" -> s(p)), INVALID_VALUE, "models.llmProvider")
    }
    Seq("Voyage", "bedrock", "anthropic", "", "local ").foreach { p =>
      rejects(
        sampleWith("models.embeddingProvider" -> s(p)),
        INVALID_VALUE,
        "models.embeddingProvider"
      )
    }
    rejects(sampleWith("models.llmProvider" -> n(1)), INVALID_VALUE, "models.llmProvider")
  }

  test("numeric limits: accepted at their bounds, rejected outside them") {
    def ok(path: String, v: Int): Unit =
      assert(resolve(sampleWith(path -> n(v))).isRight, s"$path = $v")
    def no(path: String, v: Int): Unit = rejects(sampleWith(path -> n(v)), INVALID_VALUE, path)
    ok("models.embeddingDimension", 1)
    ok("models.embeddingDimension", 4096)
    no("models.embeddingDimension", 0)
    no("models.embeddingDimension", 4097)
    ok("models.maxOutputTokens", 1)
    ok("models.maxOutputTokens", 64000)
    no("models.maxOutputTokens", 0)
    no("models.maxOutputTokens", 64001)
    ok("models.requestTimeoutMs", 1)
    ok("models.requestTimeoutMs", 600000)
    no("models.requestTimeoutMs", 0)
    no("models.requestTimeoutMs", 600001)
    ok("models.maxRetries", 0)
    ok("models.maxRetries", 10)
    no("models.maxRetries", -1)
    no("models.maxRetries", 11)
    rejects(sampleWith("models.maxRetries" -> ujson.Num(1.5)), INVALID_VALUE, "models.maxRetries")
  }

  test("model IDs have no whitespace; Bedrock IDs are checked only when set") {
    Seq("", "has space", "tab\tid", "x" * 2049).foreach { id =>
      rejects(
        sampleWith("models.anthropic.modelId" -> s(id)),
        INVALID_VALUE,
        "models.anthropic.modelId"
      )
      rejects(sampleWith("models.voyage.modelId" -> s(id)), INVALID_VALUE, "models.voyage.modelId")
      rejects(
        sampleWith("models.bedrock.modelId" -> s(id)),
        INVALID_VALUE,
        "models.bedrock.modelId"
      )
      rejects(
        sampleWith("models.bedrock.inferenceProfileId" -> s(id)),
        INVALID_VALUE,
        "models.bedrock.inferenceProfileId"
      )
    }
    val arn = "arn:aws:bedrock:us-east-1:123456789012:inference-profile/us.example.model-v1:0"
    assertEquals(
      resolve(sampleWith("models.bedrock.inferenceProfileId" -> s(arn)))
        .map(_.models.bedrock.inferenceProfileId),
      Right(Some(arn))
    )
  }

  // ---- (2) URLs -------------------------------------------------------------------------------

  private val goodUrls = Seq(
    "https://api.anthropic.com",
    "https://api.voyageai.com",
    "https://example.invalid:8443",
    "https://example.invalid/v1/proxy",
    "https://EXAMPLE.invalid",
    "http://localhost",
    "http://localhost:1",
    "http://localhost:65535",
    "http://127.0.0.1:18080",
    "http://127.0.0.1:18080/stub/v1"
  )

  private val badUrls = Seq(
    "",
    "api.anthropic.com",
    "http://api.anthropic.com",
    "http://localhost.example.invalid",
    "http://127.0.0.2:8080",
    "http://0.0.0.0:8080",
    "http://[::1]:8080",
    "ftp://localhost",
    "HTTPS://api.anthropic.com",
    "https://",
    "https://api.anthropic.com/",
    "https://api.anthropic.com//v1",
    "https://user:pw@api.anthropic.com",
    "https://api.anthropic.com?x=1",
    "https://api.anthropic.com#fragment",
    "https://api.anthropic.com/v1 x",
    " https://api.anthropic.com",
    "http://localhost:0",
    "http://localhost:65536",
    "https://example.invalid:99999",
    "https://-bad.example.invalid",
    "https://a..b",
    "https://" + "a" * 2100
  )

  test("endpointUrlAllowed: https anywhere, plain http only to localhost or 127.0.0.1") {
    goodUrls.foreach(u => assert(ConfigValidator.endpointUrlAllowed(u), u))
    badUrls.foreach(u => assert(!ConfigValidator.endpointUrlAllowed(u), u))
    assert(!ConfigValidator.endpointUrlAllowed(null))
  }

  test("the base URLs and every endpoint override follow the URL rule") {
    val paths = Seq("models.anthropic.baseUrl", "models.voyage.baseUrl") ++
      AwsEndpointsConfig().byFieldName.map((f, _) => s"awsEndpoints.$f")
    assertEquals(paths.size, 9)
    paths.foreach { p =>
      goodUrls.foreach(u => assert(resolve(sampleWith(p -> s(u))).isRight, s"$p = $u"))
      badUrls.foreach(u => rejects(sampleWith(p -> s(u)), INVALID_VALUE, p))
    }
  }

  test("a deployed configuration sets no endpoint override: the sample has none") {
    assertEquals(sample.awsEndpoints.overrides, Vector.empty)
    assertEquals(
      okAll(ConfigLoader.fromEnvironment(phase12Env)).awsEndpoints.overrides,
      Vector.empty
    )
  }

  // ---- (3) providers need their key reference and matching recorded IDs -----------------------

  test(
    "the anthropic provider needs an Anthropic key reference; modelEndpointSecretId is no fallback"
  ) {
    val t = fullWith("secrets.anthropicApiKeySecretId" -> ujson.Null)
    val vs = rejects(t, MISSING_FIELD, "secrets.anthropicApiKeySecretId")
    assertEquals(vs.size, 1, vs.mkString("; "))
    assert(
      vs.head.message.contains("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID"),
      vs.head.message
    )
    assert(vs.head.message.contains("models.llmProvider is anthropic"), vs.head.message)
    assert(fullSample.secrets.modelEndpointSecretId.isDefined)
  }

  test("the voyage provider needs a Voyage key reference; modelEndpointSecretId is no fallback") {
    val vs =
      rejects(
        fullWith("secrets.voyageApiKeySecretId" -> ujson.Null),
        MISSING_FIELD,
        "secrets.voyageApiKeySecretId"
      )
    assertEquals(vs.size, 1, vs.mkString("; "))
    assert(
      vs.head.message.contains("SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID"),
      vs.head.message
    )
  }

  test("local providers and the bedrock provider need no API key reference") {
    val local = okAll(resolve(sampleWith("secrets" -> ujson.Obj())))
    assertEquals((local.models.llmProvider, local.models.embeddingProvider), ("local", "local"))
    val bedrock = sampleWith(
      "secrets" -> ujson.Obj(),
      "models.llmProvider" -> s("bedrock"),
      "models.bedrock.modelId" -> s("example-synthesis-model")
    )
    put(bedrock, "models.verificationModel", s("example-synthesis-model"))
    assertEquals(resolve(bedrock).map(_.models.llmProvider), Right("bedrock"))
  }

  test("anthropic provider: synthesisModel and verificationModel must equal anthropic.modelId") {
    rejects(
      fullWith("models.synthesisModel" -> s("other-model")),
      INCONSISTENT_RECORD,
      "models.synthesisModel"
    )
    rejects(
      fullWith("models.verificationModel" -> s("other-model")),
      INCONSISTENT_RECORD,
      "models.verificationModel"
    )
    val vs = rejects(
      fullWith("models.anthropic.modelId" -> s("claude-other")),
      INCONSISTENT_RECORD,
      "models.synthesisModel"
    )
    assert(vs.exists(_.path == "models.verificationModel"), vs.mkString("; "))
  }

  test("bedrock provider: needs bedrock.modelId; the recorded IDs equal the invocation ID") {
    val base = sampleWith("models.llmProvider" -> s("bedrock"))
    val missing = rejects(base, MISSING_FIELD, "models.bedrock.modelId")
    assert(
      missing.head.message.contains("SCHOLARCHAIN_MODELS_BEDROCK_MODEL_ID"),
      missing.head.message
    )
    // A profile alone is not enough.
    rejects(
      sampleWith(
        "models.llmProvider" -> s("bedrock"),
        "models.bedrock.inferenceProfileId" -> s("p")
      ),
      MISSING_FIELD,
      "models.bedrock.modelId"
    )
    // With the model ID only, the recorded IDs equal it.
    val modelOnly = sampleWith(
      "models.llmProvider" -> s("bedrock"),
      "models.bedrock.modelId" -> s("example.model-v1:0")
    )
    rejects(modelOnly, INCONSISTENT_RECORD, "models.synthesisModel")
    put(modelOnly, "models.synthesisModel", s("example.model-v1:0"))
    put(modelOnly, "models.verificationModel", s("example.model-v1:0"))
    assert(resolve(modelOnly).isRight, resolve(modelOnly).toString)
    // With a profile, the recorded IDs equal the profile.
    put(modelOnly, "models.bedrock.inferenceProfileId", s("us.example.model-v1:0"))
    rejects(modelOnly, INCONSISTENT_RECORD, "models.synthesisModel")
    put(modelOnly, "models.synthesisModel", s("us.example.model-v1:0"))
    put(modelOnly, "models.verificationModel", s("us.example.model-v1:0"))
    assert(resolve(modelOnly).isRight, resolve(modelOnly).toString)
  }

  test("voyage provider: embeddingModel must equal voyage.modelId") {
    rejects(
      fullWith("models.voyage.modelId" -> s("voyage-other")),
      INCONSISTENT_RECORD,
      "models.embeddingModel"
    )
  }

  test("local providers tie no recorded ID to a provider section") {
    val t = sampleWith(
      "models.anthropic.modelId" -> s("unrelated"),
      "models.voyage.modelId" -> s("unrelated-too")
    )
    assert(resolve(t).isRight, resolve(t).toString)
  }

  // ---- (4) the embedding dimension equals the index dimension ---------------------------------

  test("embeddingDimension must equal s3Vectors.dimension when both are set") {
    val t = sampleWith(
      "models.embeddingDimension" -> n(512),
      "s3Vectors.dimension" -> n(256),
      "s3Vectors.distanceMetric" -> s("cosine")
    )
    val vs = rejects(t, INCONSISTENT_RECORD, "models.embeddingDimension")
    assertEquals(vs.size, 1, vs.mkString("; "))
    put(t, "models.embeddingDimension", n(256))
    assert(resolve(t).isRight)
  }

  test("the voyage provider with no embeddingDimension uses 256, which must equal the index") {
    val at1024 = fullWith("models.embeddingDimension" -> ujson.Null)
    rejects(at1024, INCONSISTENT_RECORD, "models.embeddingDimension")
    val at256 = put(at1024, "s3Vectors.dimension", n(256))
    assertEquals(resolve(at256).map(_.models.effectiveEmbeddingDimension), Right(256))
  }

  test("the dimension rule does not fire without an index dimension, or for an unset local one") {
    assert(resolve(sampleWith("models.embeddingDimension" -> n(512))).isRight)
    val local =
      sampleWith("s3Vectors.dimension" -> n(1024), "s3Vectors.distanceMetric" -> s("cosine"))
    assert(resolve(local).isRight)
    // An invalid index dimension is reported once, at its own path.
    val vs = violations(resolve(put(fullWith(), "s3Vectors.dimension", n(0))))
    assertEquals(vs.map(v => (v.code, v.path)), Vector((INVALID_VALUE, "s3Vectors.dimension")))
  }

  // ---- (5) secret references ------------------------------------------------------------------

  test("the two key references follow the secret reference rule") {
    Seq(
      "",
      "has space",
      "Bearer fake-placeholder-0000",
      "x-api-key: fake-placeholder",
      "https://example.invalid/key",
      "arn:aws:s3:::not-a-secret"
    ).foreach { ref =>
      rejects(
        sampleWith("secrets.anthropicApiKeySecretId" -> s(ref)),
        INVALID_VALUE,
        "secrets.anthropicApiKeySecretId"
      )
      rejects(
        sampleWith("secrets.voyageApiKeySecretId" -> s(ref)),
        INVALID_VALUE,
        "secrets.voyageApiKeySecretId"
      )
    }
    val arn = "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/voyage-AbCdEf"
    assertEquals(
      resolve(sampleWith("secrets.voyageApiKeySecretId" -> s(arn)))
        .map(_.secrets.voyageApiKeySecretId),
      Right(Some(arn))
    )
  }

  test("the API token and the two key references must name different entries") {
    rejects(
      fullWith("secrets.voyageApiKeySecretId" -> s(sampleAnthropicKeyRef)),
      INCONSISTENT_RECORD,
      "secrets"
    )
    rejects(
      fullWith("secrets.anthropicApiKeySecretId" -> s(sampleApiTokenSecretId)),
      INCONSISTENT_RECORD,
      "secrets"
    )
    // modelEndpointSecretId keeps its own rule and may name the same entry (Phase 12 did).
    assert(resolve(fullWith("secrets.modelEndpointSecretId" -> s(sampleAnthropicKeyRef))).isRight)
  }

  test("toString never prints the key references") {
    val text = fullSample.toString
    assert(!text.contains(sampleAnthropicKeyRef), text)
    assert(!text.contains(sampleVoyageKeyRef), text)
    assert(text.contains("anthropicApiKeySecretId=<set>"), text)
    assert(text.contains("voyageApiKeySecretId=<set>"), text)
    assert(SecretsConfig().toString.contains("voyageApiKeySecretId=<unset>"))
    assertNotEquals(
      SecretsConfig(anthropicApiKeySecretId = Some("a")),
      SecretsConfig(anthropicApiKeySecretId = Some("b"))
    )
  }

  // ---- (6) queues -----------------------------------------------------------------------------

  test("queue URLs: SQS regional, legacy and local stub forms are accepted") {
    Seq(
      sampleQueueUrl,
      "https://sqs.us-east-1.amazonaws.com/123456789012/embedding.fifo",
      "https://us-east-1.queue.amazonaws.com/123456789012/embedding",
      "https://sqs.cn-north-1.amazonaws.com.cn/123456789012/embedding",
      "https://sqs.us-gov-west-1.amazonaws.com/123456789012/q_1-2",
      "http://localhost:9324/000000000000/embedding",
      "http://127.0.0.1/123456789012/embedding",
      "https://sqs.us-east-1.amazonaws.com/123456789012/" + "q" * 80
    ).foreach { u =>
      assertEquals(
        resolve(sampleWith("queues.embeddingQueueUrl" -> s(u))).map(_.queues.embeddingQueueUrl),
        Right(Some(u))
      )
      assertEquals(
        resolve(sampleWith("queues.embeddingDlqUrl" -> s(u))).map(_.queues.embeddingDlqUrl),
        Right(Some(u))
      )
    }
  }

  test("queue URLs: anything else is rejected") {
    Seq(
      "",
      "embedding",
      "arn:aws:sqs:us-east-1:123456789012:embedding",
      "http://sqs.us-east-1.amazonaws.com/123456789012/embedding",
      "https://sqs.us-east-1.amazonaws.com/12345/embedding",
      "https://sqs.us-east-1.amazonaws.com/123456789012/",
      "https://sqs.us-east-1.amazonaws.com/123456789012/embedding/extra",
      "https://sqs.us-east-1.amazonaws.com/123456789012/has space",
      "https://sqs.evil.example.invalid/123456789012/embedding",
      "https://sqs.US-EAST-1.amazonaws.com/123456789012/embedding",
      "https://sqs.us-east-1.amazonaws.com/123456789012/" + "q" * 81,
      "http://localhost:0/123456789012/embedding",
      "http://localhost:70000/123456789012/embedding",
      "http://example.invalid:9324/123456789012/embedding"
    ).foreach { u =>
      rejects(
        sampleWith("queues.embeddingQueueUrl" -> s(u)),
        INVALID_VALUE,
        "queues.embeddingQueueUrl"
      )
      rejects(sampleWith("queues.embeddingDlqUrl" -> s(u)), INVALID_VALUE, "queues.embeddingDlqUrl")
    }
  }

  test("the queue and its dead-letter queue must differ; either may be set alone") {
    rejects(fullWith("queues.embeddingDlqUrl" -> s(sampleQueueUrl)), INCONSISTENT_RECORD, "queues")
    assertEquals(
      resolve(sampleWith("queues.embeddingQueueUrl" -> s(sampleQueueUrl))).map(_.queues),
      Right(QueuesConfig(Some(sampleQueueUrl), None))
    )
  }

  // ---- (7) query runtime tables ---------------------------------------------------------------

  test("queryJob and idempotencyKey follow the table name rule and must be distinct") {
    Seq("ab", "has space", "slash/name", "a" * 256).foreach { name =>
      rejects(fullWith("dynamoDb.queryJob" -> s(name)), INVALID_VALUE, "dynamoDb.queryJob")
      rejects(
        fullWith("dynamoDb.idempotencyKey" -> s(name)),
        INVALID_VALUE,
        "dynamoDb.idempotencyKey"
      )
    }
    val clash = rejects(
      fullWith("dynamoDb.queryJob" -> s("example-idempotency-key")),
      INCONSISTENT_RECORD,
      "dynamoDb"
    )
    assertEquals(clash.size, 1, clash.mkString("; "))
    val withSixteen =
      rejects(
        fullWith("dynamoDb.queryJob" -> s("example-run-ledger")),
        INCONSISTENT_RECORD,
        "dynamoDb"
      )
    assertEquals(withSixteen.size, 1, withSixteen.mkString("; "))
  }

  test("a query runtime name alone makes the dynamoDb section present: the sixteen are required") {
    val vs = violations(
      resolve(
        sampleTree,
        Map("SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB" -> "scholarchain-course-query-job")
      )
    )
    assertEquals(
      vs.map(v => (v.code, v.path)),
      DynamoDbConfig.Tables.map((f, _) => (MISSING_FIELD, s"dynamoDb.$f"))
    )
  }

  test("the query runtime tables stay out of the sixteen-table views") {
    val d = fullSample.dynamoDb.get
    assertEquals(d.byFieldName.size, 16)
    assertEquals(d.physicalByLogicalId.size, 16)
    assert(!d.physicalByLogicalId.contains("QueryJob"))
    assertEquals(DynamoDbConfig.LogicalTableIds.size, 16)
    assertEquals(DynamoDbConfig.QueryRuntimeTables.map(_._2), Vector("QueryJob", "IdempotencyKey"))
    assertEquals(
      d.copy(idempotencyKey = None).queryRuntimeByLogicalId,
      Map("QueryJob" -> "example-query-job")
    )
  }

  // ---- (8) messages and serialization ---------------------------------------------------------

  test("violations of the added values report every problem and never echo a rejected value") {
    val sentinel = "SENTINEL-B3-QQ"
    val t = fullWith(
      "models.llmProvider" -> s(sentinel),
      "models.embeddingProvider" -> s(sentinel),
      "models.anthropic.baseUrl" -> s(s"http://$sentinel"),
      "models.bedrock.modelId" -> s(s"$sentinel x"),
      "secrets.voyageApiKeySecretId" -> s(s"Bearer $sentinel"),
      "queues.embeddingQueueUrl" -> s(sentinel),
      "awsEndpoints.sqs" -> s(s"http://$sentinel.invalid"),
      "dynamoDb.queryJob" -> s(s"$sentinel x")
    )
    val vs = violations(resolve(t))
    assertEquals(
      vs.map(_.path).toSet,
      Set(
        "models.llmProvider",
        "models.embeddingProvider",
        "models.anthropic.baseUrl",
        "models.bedrock.modelId",
        "secrets.voyageApiKeySecretId",
        "queues.embeddingQueueUrl",
        "awsEndpoints.sqs",
        "dynamoDb.queryJob"
      )
    )
    vs.foreach(v => assert(!v.toString.contains(sentinel), v.toString))
  }

  test("round trip: every added section through the codec and the resolver") {
    def roundTrip[T: ScholarPickler.ReadWriter](t: T): Unit =
      assertEquals(ScholarPickler.read[T](ScholarPickler.write(t)), t)
    roundTrip(fullModels)
    roundTrip(ModelsConfig("e", "s", "v"))
    roundTrip(fullModels.anthropic)
    roundTrip(fullModels.voyage)
    roundTrip(fullModels.bedrock)
    roundTrip(BedrockModelConfig())
    roundTrip(fullSample.secrets)
    roundTrip(fullSample.queues)
    roundTrip(QueuesConfig())
    roundTrip(fullEndpoints)
    roundTrip(AwsEndpointsConfig())
    roundTrip(fullSample.dynamoDb.get)
    roundTrip(fullSample)
    roundTrip(sample)
    assertEquals(resolve(ujson.read(ScholarPickler.write(fullSample))), Right(fullSample))
    assertEquals(resolve(ujson.read(ScholarPickler.write(sample))), Right(sample))
  }

  test("wire form: the defaulted values are always written, an unset Option as null") {
    val m = ujson.read(ScholarPickler.write(ModelsConfig("e", "s", "v")))
    assertEquals(
      m,
      ujson.read(
        """{"embeddingModel":"e","synthesisModel":"s","verificationModel":"v",
          |"llmProvider":"local","embeddingProvider":"local","embeddingDimension":null,
          |"maxOutputTokens":1024,"requestTimeoutMs":30000,"maxRetries":2,
          |"anthropic":{"modelId":"claude-haiku-5-5","baseUrl":"https://api.anthropic.com"},
          |"voyage":{"modelId":"voyage-4-lite","baseUrl":"https://api.voyageai.com"},
          |"bedrock":{"modelId":null,"inferenceProfileId":null}}""".stripMargin
      )
    )
  }
}

object LiveClientConfigSpec {

  /** Every field P13B-B3 added: dotted path, environment variable, kind. */
  val AddedFields: Vector[(String, String, FieldKind)] = Vector(
    (
      "secrets.anthropicApiKeySecretId",
      "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID",
      FieldKind.Text
    ),
    (
      "secrets.voyageApiKeySecretId",
      "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID",
      FieldKind.Text
    ),
    ("models.llmProvider", "SCHOLARCHAIN_MODELS_LLM_PROVIDER", FieldKind.Text),
    ("models.embeddingProvider", "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER", FieldKind.Text),
    ("models.embeddingDimension", "SCHOLARCHAIN_MODELS_EMBEDDING_DIMENSION", FieldKind.Integer),
    ("models.maxOutputTokens", "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS", FieldKind.Integer),
    ("models.requestTimeoutMs", "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS", FieldKind.Integer),
    ("models.maxRetries", "SCHOLARCHAIN_MODELS_MAX_RETRIES", FieldKind.Integer),
    ("models.anthropic.modelId", "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID", FieldKind.Text),
    ("models.anthropic.baseUrl", "SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL", FieldKind.Text),
    ("models.voyage.modelId", "SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID", FieldKind.Text),
    ("models.voyage.baseUrl", "SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL", FieldKind.Text),
    ("models.bedrock.modelId", "SCHOLARCHAIN_MODELS_BEDROCK_MODEL_ID", FieldKind.Text),
    (
      "models.bedrock.inferenceProfileId",
      "SCHOLARCHAIN_MODELS_BEDROCK_INFERENCE_PROFILE_ID",
      FieldKind.Text
    ),
    ("dynamoDb.queryJob", "SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB", FieldKind.Text),
    ("dynamoDb.idempotencyKey", "SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY", FieldKind.Text),
    ("queues.embeddingQueueUrl", "SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL", FieldKind.Text),
    ("queues.embeddingDlqUrl", "SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL", FieldKind.Text),
    ("awsEndpoints.s3", "SCHOLARCHAIN_AWS_ENDPOINTS_S3", FieldKind.Text),
    ("awsEndpoints.dynamoDb", "SCHOLARCHAIN_AWS_ENDPOINTS_DYNAMO_DB", FieldKind.Text),
    ("awsEndpoints.s3Vectors", "SCHOLARCHAIN_AWS_ENDPOINTS_S3_VECTORS", FieldKind.Text),
    ("awsEndpoints.neptuneData", "SCHOLARCHAIN_AWS_ENDPOINTS_NEPTUNE_DATA", FieldKind.Text),
    ("awsEndpoints.sqs", "SCHOLARCHAIN_AWS_ENDPOINTS_SQS", FieldKind.Text),
    ("awsEndpoints.secretsManager", "SCHOLARCHAIN_AWS_ENDPOINTS_SECRETS_MANAGER", FieldKind.Text),
    ("awsEndpoints.bedrockRuntime", "SCHOLARCHAIN_AWS_ENDPOINTS_BEDROCK_RUNTIME", FieldKind.Text)
  )

  val AddedPaths: Set[String] = AddedFields.map(_._1).toSet
}
