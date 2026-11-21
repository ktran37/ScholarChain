package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ScholarPickler, TestSupport, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** P7-WO-01e: the storage-load values added in place to `config-v1`: the optional `dynamoDb`
  * section (sixteen physical table names), `neptune.loaderRoleArn`, `s3Vectors.dimension` and
  * `s3Vectors.distanceMetric`, and `storage.reportsBucket` and `storage.logsBucket`. Every addition
  * is optional, so every earlier document still loads unchanged.
  */
class StorageLoadConfigSpec extends FunSuite with TestSupport {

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

  private def full(path: String, value: ujson.Value): ujson.Value =
    withFullValue(path, Some(value))

  private val hoconFull: String =
    """schemaVersion = config-v1
      |application { environment = dev, region = us-east-1, awsAccountId = "123456789012" }
      |storage {
      |  rawBucket = example-raw
      |  curatedBucket = example-curated
      |  graphBucket = example-graph
      |  ragBucket = example-rag
      |  reportsBucket = example-reports
      |  logsBucket = example-logs
      |}
      |neptune {
      |  endpoint = neptune.example.invalid
      |  port = 8182
      |  queryTimeoutMs = 5000
      |  loaderRoleArn = "arn:aws:iam::123456789012:role/example-neptune-loader"
      |}
      |s3Vectors {
      |  vectorBucket = example-vectors
      |  dimension = 1024
      |  distanceMetric = cosine
      |  indexes {
      |    researchers = researcher-profile-v1
      |    communities = collaboration-community-v1
      |    abstracts = paper-abstract-v1
      |    paths = collaboration-path-v1
      |    topicInstitutions = topic-institution-summary-v1
      |  }
      |}
      |dynamoDb {
      |  runLedger = example-run-ledger
      |  entityLinkCache = example-entity-link-cache
      |  querySession = example-query-session
      |  evidenceBundle = example-evidence-bundle
      |  artifactRegistry = example-artifact-registry
      |  researcherMetrics = example-researcher-metrics
      |  researcherResolution = example-researcher-resolution
      |  researcherUncertainty = example-researcher-uncertainty
      |  componentMembership = example-component-membership
      |  communityMembership = example-community-membership
      |  bridges = example-bridges
      |  coreness = example-coreness
      |  pathEvidence = example-path-evidence
      |  edgeSupport = example-edge-support
      |  affiliationEdges = example-affiliation-edges
      |  workTopicLinks = example-work-topic-links
      |  queryJob = example-query-job
      |  idempotencyKey = example-idempotency-key
      |  evidenceLookup = example-evidence-lookup
      |}
      |queues {
      |  embeddingQueueUrl = "https://sqs.us-east-1.amazonaws.com/123456789012/example-embedding"
      |  embeddingDlqUrl = "https://sqs.us-east-1.amazonaws.com/123456789012/example-embedding-dlq"
      |}
      |awsEndpoints {
      |  s3 = "http://localhost:4566"
      |  dynamoDb = "http://127.0.0.1:8000"
      |  s3Vectors = "http://localhost:4567/vectors"
      |  neptuneData = "http://127.0.0.1:8182"
      |  sqs = "http://localhost:9324"
      |  secretsManager = "http://localhost:4568"
      |  bedrockRuntime = "https://bedrock.example.invalid"
      |}
      |entityResolution { policyVersion = er-v1, acceptThreshold = 0.93, rejectThreshold = 0.35,
      |  llmBandMin = 0.65, llmBandMax = 0.93, maxEvidencePerDecision = 64 }
      |graph {
      |  policyVersion = coauthor-v1
      |  windows = [ { startYear = 2000, endYear = 2005 }, { startYear = 2006, endYear = 2010 } ]
      |}
      |bridge { algorithm = approxBetweenness, sampleSize = 64, maxIterations = 10, randomSeed = 42 }
      |retrieval { graphLimit = 100, vectorLimit = 50, contextTokenBudget = 12000, fusionPolicyVersion = fusion-v1 }
      |models {
      |  embeddingModel = example-embedding-model
      |  synthesisModel = example-synthesis-model
      |  verificationModel = example-synthesis-model
      |  llmProvider = anthropic
      |  embeddingProvider = voyage
      |  embeddingDimension = 1024
      |  maxOutputTokens = 2048
      |  requestTimeoutMs = 20000
      |  maxRetries = 3
      |  anthropic { modelId = example-synthesis-model, baseUrl = "https://anthropic.example.invalid" }
      |  voyage { modelId = example-embedding-model, baseUrl = "https://voyage.example.invalid" }
      |  bedrock {
      |    modelId = "example.synthesis-model-v1:0"
      |    inferenceProfileId = "us.example.synthesis-model-v1:0"
      |  }
      |}
      |operations { synchronousDeadlineMs = 15000, maxWorkflowRetries = 2, maxConcurrentLlmCalls = 8 }
      |secrets {
      |  modelEndpointSecretId = "scholarchain/dev/model-endpoint"
      |  openSearchSecretId = "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/opensearch-AbCdEf"
      |  apiTokenSecretId = "scholarchain/dev/api-token"
      |  anthropicApiKeySecretId = "scholarchain/dev/anthropic-api-key"
      |  voyageApiKeySecretId = "scholarchain/dev/voyage-api-key"
      |}
      |""".stripMargin

  // ---- compatibility --------------------------------------------------------------------------

  test("an earlier config-v1 document, without any added value, still loads to the same values") {
    val c = okAll(resolve(sampleTree))
    assertEquals(c, sample)
    assertEquals(c.dynamoDb, None)
    assertEquals(c.storage.reportsBucket, None)
    assertEquals(c.storage.logsBucket, None)
    assertEquals(c.neptune.loaderRoleArn, None)
    assertEquals(c.s3Vectors.dimension, None)
    assertEquals(c.s3Vectors.distanceMetric, None)
  }

  test("the codec reads an earlier config-v1 JSON document that has none of the new keys") {
    assertEquals(ScholarPickler.read[ScholarChainConfig](sampleJson), sample)
  }

  test("the added values are optional: no MISSING_FIELD for them when absent") {
    val vs = violations(ConfigResolver.resolve(Vector.empty, Map.empty))
    val missing = vs.filter(_.code == MISSING_FIELD).map(_.path).toSet
    (addedKeysUnset.filterNot(_ == "dynamoDb") ++
      DynamoDbConfig.Tables.map((f, _) => s"dynamoDb.$f")).foreach { p =>
      assert(!missing.contains(p), s"$p must not be required")
    }
  }

  test("the Spark run-ID configuration inputs (graph, bridge) encode exactly as before") {
    // Pipeline.configDigest hashes ScholarPickler.write(graph), the Spark settings, bridge and
    // entityResolution.policyVersion; none of them changed.
    val graph =
      """{"policyVersion":"coauthor-v1","windows":[{"startYear":2000,"endYear":2005},{"startYear":2006,"endYear":2010}]}"""
    val bridge =
      """{"algorithm":"approxBetweenness","sampleSize":64,"maxIterations":10,"randomSeed":42}"""
    assertEquals(ScholarPickler.write(fullSample.graph), graph)
    assertEquals(ScholarPickler.write(sample.graph), graph)
    assertEquals(ScholarPickler.write(fullSample.bridge), bridge)
    assertEquals(fullSample.entityResolution, sample.entityResolution)
  }

  // ---- positive and round trip ----------------------------------------------------------------

  test("a full document with every added value resolves to the typed configuration") {
    assertEquals(resolve(fullSampleTree), Right(fullSample))
  }

  test("the full HOCON document loads through the HOCON parser") {
    assertEquals(
      ConfigLoader.load(
        Vector(ConfigDocument("application.conf", hoconFull)),
        HoconDocumentParser,
        Map.empty
      ),
      Right(fullSample)
    )
  }

  test("round trip: every added section encodes and decodes to the same value") {
    def roundTrip[T: ScholarPickler.ReadWriter](t: T): Unit =
      assertEquals(ScholarPickler.read[T](ScholarPickler.write(t)), t)
    roundTrip(fullSample)
    roundTrip(sample)
    roundTrip(sampleDynamoDb)
    roundTrip(fullSample.storage)
    roundTrip(fullSample.neptune)
    roundTrip(fullSample.s3Vectors)
    roundTrip(sample.storage)
    roundTrip(sample.neptune)
    roundTrip(sample.s3Vectors)
    // and through the resolver: the encoded tree resolves back to the configuration
    assertEquals(resolve(ujson.read(ScholarPickler.write(fullSample))), Right(fullSample))
    assertEquals(resolve(ujson.read(ScholarPickler.write(sample))), Right(sample))
  }

  test("the DynamoDB section maps each configuration key to one logical table ID") {
    // P13B-B3 appended the two optional query runtime tables after the sixteen; P15-WO-11 then
    // appended the optional evidenceLookup.
    assertEquals(
      DynamoDbConfig.Tables.map(_._1) ++ DynamoDbConfig.QueryRuntimeTables.map(_._1) :+
        DynamoDbConfig.EvidenceLookupTable._1,
      sampleDynamoDb.productElementNames.toVector
    )
    assertEquals(sampleDynamoDb.byFieldName.map(_._1), DynamoDbConfig.Tables.map(_._1))
    assertEquals(
      DynamoDbConfig.ControlTableIds,
      Vector("RunLedger", "EntityLinkCache", "QuerySession", "EvidenceBundle", "ArtifactRegistry")
    )
    assertEquals(
      DynamoDbConfig.LoaderTableIds,
      Vector(
        "researcher-metrics",
        "researcher-resolution",
        "researcher-uncertainty",
        "component-membership",
        "community-membership",
        "bridges",
        "coreness",
        "path-evidence",
        "edge-support",
        "affiliation-edges",
        "work-topic-links"
      )
    )
    val m = sampleDynamoDb.physicalByLogicalId
    assertEquals(m.size, 16)
    assertEquals(m("RunLedger"), "example-run-ledger")
    assertEquals(m("ArtifactRegistry"), "example-artifact-registry")
    assertEquals(m("researcher-metrics"), "example-researcher-metrics")
    assertEquals(m("affiliation-edges"), "example-affiliation-edges")
    assertEquals(m("work-topic-links"), "example-work-topic-links")
    assertEquals(
      ConfigSchema.fields.filter(_.path.head == "dynamoDb").map(_.path(1)),
      DynamoDbConfig.Tables.map(_._1) ++ DynamoDbConfig.QueryRuntimeTables.map(_._1) :+
        DynamoDbConfig.EvidenceLookupTable._1
    )
  }

  test("an environment variable overrides one DynamoDB table name") {
    val c = okAll(
      resolve(fullSampleTree, Map("SCHOLARCHAIN_DYNAMO_DB_EDGE_SUPPORT" -> "prod.edge_support-2"))
    )
    assertEquals(c.dynamoDb.map(_.edgeSupport), Some("prod.edge_support-2"))
    assertEquals(c.dynamoDb.map(_.runLedger), Some("example-run-ledger"))
  }

  test("environment variables set the scalar additions and parse dimension as an integer") {
    val c = okAll(
      resolve(
        sampleTree,
        Map(
          "SCHOLARCHAIN_S3_VECTORS_DIMENSION" -> "256",
          "SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC" -> "cosine",
          "SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN" -> sampleLoaderRoleArn,
          "SCHOLARCHAIN_STORAGE_REPORTS_BUCKET" -> "env-reports"
        )
      )
    )
    assertEquals(c.s3Vectors.dimension, Some(256))
    assertEquals(c.s3Vectors.distanceMetric, Some("cosine"))
    assertEquals(c.neptune.loaderRoleArn, Some(sampleLoaderRoleArn))
    assertEquals(c.storage.reportsBucket, Some("env-reports"))
    assertEquals(c.storage.logsBucket, None)
    val bad = violations(resolve(sampleTree, Map("SCHOLARCHAIN_S3_VECTORS_DIMENSION" -> "lots")))
    assertEquals(bad.map(v => (v.code, v.path)), Vector((INVALID_VALUE, "s3Vectors.dimension")))
  }

  // ---- (a) DynamoDB ---------------------------------------------------------------------------

  test("a present dynamoDb section must name every table: one MISSING_FIELD per absent name") {
    val vs = rejects(withFullValue("dynamoDb.coreness", None), MISSING_FIELD, "dynamoDb.coreness")
    assertEquals(vs.map(v => (v.code, v.path)), Vector((MISSING_FIELD, "dynamoDb.coreness")))
    assert(vs.head.message.contains("SCHOLARCHAIN_DYNAMO_DB_CORENESS"), vs.head.message)
    assert(vs.head.message.contains("section dynamoDb"), vs.head.message)
  }

  test("an empty dynamoDb section is sixteen MISSING_FIELD violations") {
    val vs = violations(resolve(withValue("dynamoDb", Some(ujson.Obj()))))
    assertEquals(
      vs.map(v => (v.code, v.path)),
      DynamoDbConfig.Tables.map((f, _) => (MISSING_FIELD, s"dynamoDb.$f"))
    )
    // Every violation comes from the resolver's present-section rule, not from the decoder: each
    // message names the section, so this test alone fails if that rule is bypassed.
    vs.foreach(v => assert(v.message.contains("section dynamoDb"), s"${v.path}: ${v.message}"))
  }

  test("a null leaf in a present dynamoDb section counts as missing") {
    rejects(full("dynamoDb.bridges", ujson.Null), MISSING_FIELD, "dynamoDb.bridges")
  }

  test("a dynamoDb section set to null, or unset by a later document, is absent") {
    assertEquals(resolve(withValue("dynamoDb", Some(ujson.Null))).map(_.dynamoDb), Right(None))
    val later = ujson.Obj("dynamoDb" -> ujson.Null)
    assertEquals(
      ConfigResolver
        .resolve(Vector(ConfigLayer("base", fullSampleTree), ConfigLayer("dev", later)), Map.empty)
        .map(_.dynamoDb),
      Right(None)
    )
  }

  test("a later document overrides one table name and keeps the others") {
    val later = ujson.Obj("dynamoDb" -> ujson.Obj("querySession" -> ujson.Str("dev-query-session")))
    val c = okAll(
      ConfigResolver
        .resolve(Vector(ConfigLayer("base", fullSampleTree), ConfigLayer("dev", later)), Map.empty)
    )
    assertEquals(c.dynamoDb.map(_.querySession), Some("dev-query-session"))
    assertEquals(c.dynamoDb.map(_.workTopicLinks), Some("example-work-topic-links"))
  }

  test("dynamoDb must be an object and accepts no unknown table key") {
    val notObject = violations(resolve(withValue("dynamoDb", Some(ujson.Str("tables")))))
    assert(
      notObject.exists(v => v.code == INVALID_VALUE && v.path == "test:dynamoDb"),
      notObject.mkString("; ")
    )
    val unknown = violations(resolve(full("dynamoDb.researcherMetricCache", ujson.Str("x-y-z"))))
    assert(
      unknown.exists(v =>
        v.code == UNKNOWN_CONFIG_KEY && v.path == "test:dynamoDb.researcherMetricCache"
      ),
      unknown.mkString("; ")
    )
  }

  test("DynamoDB table names: 3 to 255 characters of letters, digits, underscore, dot, hyphen") {
    Seq("abc", "A" * 255, "Prod_Table.v1-2", "123", "a.b", "___").foreach { n =>
      assertEquals(
        resolve(full("dynamoDb.pathEvidence", ujson.Str(n))).map(_.dynamoDb.map(_.pathEvidence)),
        Right(Some(n))
      )
    }
    Seq("ab", "a" * 256, "", "has space", "slash/name", "colon:name", "star*", "é-table")
      .foreach { n =>
        rejects(full("dynamoDb.pathEvidence", ujson.Str(n)), INVALID_VALUE, "dynamoDb.pathEvidence")
      }
    rejects(full("dynamoDb.runLedger", ujson.Num(12345)), INVALID_VALUE, "dynamoDb.runLedger")
  }

  test("the sixteen DynamoDB table names must be distinct") {
    val vs = rejects(
      full("dynamoDb.workTopicLinks", ujson.Str("example-run-ledger")),
      INCONSISTENT_RECORD,
      "dynamoDb"
    )
    assertEquals(vs.size, 1)
    // a control table and a loader table may not share a physical table either
    rejects(
      full("dynamoDb.edgeSupport", ujson.Str("example-evidence-bundle")),
      INCONSISTENT_RECORD,
      "dynamoDb"
    )
  }

  // ---- (b) Neptune loader role ----------------------------------------------------------------

  test("neptune.loaderRoleArn accepts IAM role ARNs, with a path and in other partitions") {
    Seq(
      "arn:aws:iam::123456789012:role/example-neptune-loader",
      "arn:aws:iam::123456789012:role/service-role/neptune/loader+role=a,b.c@d_e-f",
      "arn:aws-cn:iam::123456789012:role/loader",
      "arn:aws-us-gov:iam::123456789012:role/loader",
      "arn:aws:iam::123456789012:role/" + "r" * 64
    ).foreach { arn =>
      assertEquals(
        resolve(full("neptune.loaderRoleArn", ujson.Str(arn))).map(_.neptune.loaderRoleArn),
        Right(Some(arn))
      )
    }
  }

  test("neptune.loaderRoleArn rejects anything that is not an IAM role ARN") {
    Seq(
      "",
      "example-neptune-loader",
      "arn:aws:iam::123456789012:user/loader",
      "arn:aws:iam::123456789012:role/",
      "arn:aws:iam::123456789012:role/" + "r" * 65,
      "arn:aws:iam:us-east-1:123456789012:role/loader",
      "arn:aws:iam::12345:role/loader",
      "arn:aws:sts::123456789012:assumed-role/loader/session",
      "arn:aws:secretsmanager:us-east-1:123456789012:secret:loader-AbCdEf",
      "arn:aws:iam::123456789012:role/has space",
      "arn:aws:iam::123456789012:role/a//b",
      " arn:aws:iam::123456789012:role/loader",
      "arn:aws:iam::123456789012:role/" + "p/" * 1100 + "r"
    ).foreach { arn =>
      rejects(full("neptune.loaderRoleArn", ujson.Str(arn)), INVALID_VALUE, "neptune.loaderRoleArn")
    }
  }

  test("the loader role is a neptune value, not a secret reference") {
    val inSecrets = ujson.Str(sampleLoaderRoleArn)
    rejects(
      withValue("secrets.loaderRoleArn", Some(inSecrets)),
      UNKNOWN_CONFIG_KEY,
      "test:secrets.loaderRoleArn"
    )
    assert(
      !ConfigSchema.fields.exists(f => f.path.head == "secrets" && f.path.last.contains("Role"))
    )
  }

  // ---- (c) S3 Vectors dimension and distance metric -------------------------------------------

  test("s3Vectors.dimension is accepted within 1..4096 and rejected outside it") {
    // The full sample sets models.embeddingDimension, which must equal s3Vectors.dimension
    // (P13B-B3), so an accepted index dimension is set in both places.
    Seq(1, 8, 1024, 4096).foreach { d =>
      val t = full("s3Vectors.dimension", ujson.Num(d))
      t("models")("embeddingDimension") = ujson.Num(d)
      assertEquals(resolve(t).map(_.s3Vectors.dimension), Right(Some(d)))
    }
    Seq(0, -1, 4097, Int.MaxValue).foreach { d =>
      rejects(full("s3Vectors.dimension", ujson.Num(d)), INVALID_VALUE, "s3Vectors.dimension")
    }
    rejects(full("s3Vectors.dimension", ujson.Num(1.5)), INVALID_VALUE, "s3Vectors.dimension")
    rejects(full("s3Vectors.dimension", ujson.Str("big")), INVALID_VALUE, "s3Vectors.dimension")
  }

  test("s3Vectors.distanceMetric accepts cosine only") {
    assertEquals(S3VectorsConfig.SupportedDistanceMetrics, Vector("cosine"))
    Seq("euclidean", "COSINE", "Cosine", "dotProduct", "", " cosine").foreach { m =>
      rejects(
        full("s3Vectors.distanceMetric", ujson.Str(m)),
        INVALID_VALUE,
        "s3Vectors.distanceMetric"
      )
    }
  }

  test("dimension and distanceMetric are set together or not at all") {
    rejects(withFullValue("s3Vectors.distanceMetric", None), INCONSISTENT_RECORD, "s3Vectors")
    rejects(withFullValue("s3Vectors.dimension", None), INCONSISTENT_RECORD, "s3Vectors")
    val neither = withFullValue("s3Vectors.dimension", None)
    neither("s3Vectors").obj.remove("distanceMetric")
    assertEquals(
      resolve(neither).map(c => (c.s3Vectors.dimension, c.s3Vectors.distanceMetric)),
      Right((None, None))
    )
  }

  // ---- (d) reports and logs buckets -----------------------------------------------------------

  test("reportsBucket and logsBucket are optional, independent, and follow the bucket rules") {
    val onlyReports = withValue("storage.reportsBucket", Some(ujson.Str("my.reports-1")))
    assertEquals(
      resolve(onlyReports).map(c => (c.storage.reportsBucket, c.storage.logsBucket)),
      Right((Some("my.reports-1"), None))
    )
    val onlyLogs = withValue("storage.logsBucket", Some(ujson.Str("abc")))
    assertEquals(
      resolve(onlyLogs).map(c => (c.storage.reportsBucket, c.storage.logsBucket)),
      Right((None, Some("abc")))
    )
    Seq("ab", "UPPER", "has_underscore", "-leading", "double..dot", "192.168.0.1", "x" * 64, "")
      .foreach { b =>
        rejects(full("storage.reportsBucket", ujson.Str(b)), INVALID_VALUE, "storage.reportsBucket")
        rejects(full("storage.logsBucket", ujson.Str(b)), INVALID_VALUE, "storage.logsBucket")
      }
  }

  // ---- messages -------------------------------------------------------------------------------

  test("violations of the added values report every problem and never echo a rejected value") {
    val sentinel = "SENTINEL-VALUE-QQ"
    val t = fullSampleTree
    t("dynamoDb")("runLedger") = ujson.Str(sentinel + " x")
    t("neptune")("loaderRoleArn") = ujson.Str(sentinel)
    t("s3Vectors")("distanceMetric") = ujson.Str(sentinel)
    t("s3Vectors")("dimension") = ujson.Num(99999)
    t("storage")("logsBucket") = ujson.Str(sentinel)
    val vs = violations(resolve(t))
    assertEquals(
      vs.map(_.path).toSet,
      Set(
        "dynamoDb.runLedger",
        "neptune.loaderRoleArn",
        "s3Vectors.distanceMetric",
        "s3Vectors.dimension",
        "storage.logsBucket"
      )
    )
    vs.foreach(v => assert(!v.toString.contains(sentinel), v.toString))
    vs.foreach(v => assert(!v.toString.contains("99999"), v.toString))
  }
}
