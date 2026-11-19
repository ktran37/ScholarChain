package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{TestSupport, TimeWindow, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** The pure configuration resolver: layering, environment overlay, placeholders, schema checks, and
  * value validation. No file or environment access happens here; callers pass parsed trees and an
  * environment map.
  */
class ConfigResolverSpec extends FunSuite with TestSupport {

  private def layer(name: String, tree: ujson.Value): ConfigLayer = ConfigLayer(name, tree)

  private def resolve(
      tree: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(Vector(layer("test", tree)), env)

  private def violationsOf(
      result: Either[Vector[Violation], ScholarChainConfig]
  ): Vector[Violation] =
    result match {
      case Left(vs) => vs
      case Right(c) => fail(s"expected violations, got a configuration: $c")
    }

  private def assertRejects(
      result: Either[Vector[Violation], ScholarChainConfig],
      code: ViolationCode,
      path: String
  ): Unit = {
    val vs = violationsOf(result)
    assert(
      vs.exists(v => v.code == code && v.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )
  }

  // ---- baseline -------------------------------------------------------------------------------

  test("a complete document resolves to the typed configuration") {
    assertEquals(resolve(sampleTree), Right(sample))
  }

  test("the typed configuration encodes back to the same tree (frozen config-v1 wire example)") {
    assertEquals(ujson.read(org.scholarchain.core.ScholarPickler.write(fullSample)), fullSampleTree)
  }

  test(
    "a configuration without the P7-WO-01e, P10-WO-01 and P13B-B3 values encodes as the earlier wire example plus nulls and defaults"
  ) {
    // The codec writes every field (serializeDefaults); an unset optional value is null, and a
    // P13B-B3 defaulted value is written with its default.
    val expected = sampleTree
    ((addedKeysUnset ++ p10AddedKeysUnset).map(_ -> ujson.Null) ++ p13bAddedForSample).foreach {
      (dotted, value) =>
        val parts = dotted.split('.').toVector
        parts.init.foldLeft(expected)((n, k) => n(k))(parts.last) = value
    }
    assertEquals(ujson.read(org.scholarchain.core.ScholarPickler.write(sample)), expected)
  }

  test("every field in the schema exists in the typed configuration and the reverse") {
    def leaves(v: ujson.Value, prefix: Vector[String]): Vector[Vector[String]] = v match {
      case o: ujson.Obj => o.obj.toVector.flatMap((k, c) => leaves(c, prefix :+ k))
      case _            => Vector(prefix)
    }
    val encoded = ujson.read(org.scholarchain.core.ScholarPickler.write(fullSample))
    assertEquals(leaves(encoded, Vector.empty).toSet, ConfigSchema.fields.map(_.path).toSet)
  }

  // ---- no hardcoded defaults ------------------------------------------------------------------

  test("with no document and no environment every required field is reported missing") {
    val vs = violationsOf(ConfigResolver.resolve(Vector.empty, Map.empty))
    val missing = vs.filter(_.code == MISSING_FIELD).map(_.path).toSet
    val required = ConfigSchema.fields.filter(_.required).map(_.dotted).toSet
    assertEquals(missing, required)
    // The deployment-specific values the work order lists are all required, so none has a default.
    Seq(
      "storage.rawBucket",
      "storage.curatedBucket",
      "storage.graphBucket",
      "storage.ragBucket",
      "neptune.endpoint",
      "application.awsAccountId",
      "models.embeddingModel",
      "models.synthesisModel",
      "models.verificationModel",
      "graph.windows",
      "bridge.algorithm",
      "bridge.sampleSize",
      "bridge.maxIterations",
      "bridge.randomSeed",
      "entityResolution.acceptThreshold",
      "entityResolution.rejectThreshold"
    ).foreach(p => assert(required.contains(p), s"$p must be required"))
  }

  test("a missing field's message names the environment variable that can supply it") {
    val vs = violationsOf(resolve(withValue("storage.rawBucket", None)))
    val v = vs.find(_.path == "storage.rawBucket").get
    assertEquals(v.code, MISSING_FIELD)
    assert(v.message.contains("SCHOLARCHAIN_STORAGE_RAW_BUCKET"), v.message)
  }

  // ---- precedence -----------------------------------------------------------------------------

  test("a later document overrides an earlier one field by field and objects merge") {
    val base = sampleTree
    val over =
      ujson.read("""{"neptune": {"port": 9000}, "storage": {"rawBucket": "override-raw"}}""")
    val c =
      okAll(ConfigResolver.resolve(Vector(layer("base", base), layer("env", over)), Map.empty))
    assertEquals(c.neptune.port, 9000)
    assertEquals(c.neptune.endpoint, "neptune.example.invalid")
    assertEquals(c.storage.rawBucket, "override-raw")
    assertEquals(c.storage.curatedBucket, "example-curated")
  }

  test("a list in a later document replaces the earlier list as a whole") {
    val over = ujson.read("""{"graph": {"windows": [{"startYear": 2020, "endYear": 2026}]}}""")
    val c = okAll(
      ConfigResolver.resolve(Vector(layer("base", sampleTree), layer("env", over)), Map.empty)
    )
    assertEquals(c.graph.windows, Vector(TimeWindow(2020, 2026)))
  }

  test("an environment variable overrides every document") {
    val base = withValue("neptune.port", Some(ujson.Num(1000)))
    val over = ujson.read("""{"neptune": {"port": 2000}}""")
    val layers = Vector(layer("base", base), layer("env", over))
    val files = ConfigResolver.resolve(layers, Map.empty)
    assertEquals(files.map(_.neptune.port), Right(2000))
    val withEnv = ConfigResolver.resolve(layers, Map("SCHOLARCHAIN_NEPTUNE_PORT" -> "3000"))
    assertEquals(withEnv.map(_.neptune.port), Right(3000))
  }

  test("documented precedence: environment variable, then later document, then earlier document") {
    val one = ujson.read("""{"retrieval": {"graphLimit": 1, "vectorLimit": 1}}""")
    val two = ujson.read("""{"retrieval": {"graphLimit": 2}}""")
    val layers = Vector(layer("base", sampleTree), layer("one", one), layer("two", two))
    val env = Map("SCHOLARCHAIN_RETRIEVAL_VECTOR_LIMIT" -> "7")
    val c = okAll(ConfigResolver.resolve(layers, env))
    assertEquals(c.retrieval.graphLimit, 2) // later document over earlier
    assertEquals(c.retrieval.vectorLimit, 7) // environment over all documents
    assertEquals(c.retrieval.contextTokenBudget, 12000) // only the base document sets it
  }

  test("an environment variable can supply a field that no document has") {
    val tree = withValue("storage.rawBucket", None)
    val result = resolve(tree, Map("SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> "from-env-raw"))
    assertEquals(result.map(_.storage.rawBucket), Right("from-env-raw"))
  }

  test("an empty environment variable counts as unset") {
    val result = resolve(sampleTree, Map("SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> ""))
    assertEquals(result.map(_.storage.rawBucket), Right("example-raw"))
  }

  test("a null in a later document unsets the earlier value") {
    val over = ujson.read("""{"secrets": {"openSearchSecretId": null}}""")
    val c = okAll(
      ConfigResolver.resolve(Vector(layer("base", sampleTree), layer("env", over)), Map.empty)
    )
    assertEquals(c.secrets.openSearchSecretId, None)
    assertEquals(c.secrets.modelEndpointSecretId, sample.secrets.modelEndpointSecretId)
  }

  test("environment variables of other names and the schema version are not overlays") {
    val env =
      Map("NEPTUNE_PORT" -> "1", "SCHOLARCHAIN_SCHEMA_VERSION" -> "config-v9", "HOME" -> "/x")
    assertEquals(resolve(sampleTree, env), Right(sample))
  }

  test("environment values parse by field type: integer, long, decimal, text, and windows") {
    val env = Map(
      "SCHOLARCHAIN_NEPTUNE_PORT" -> "9182",
      "SCHOLARCHAIN_BRIDGE_RANDOM_SEED" -> "123456789012",
      "SCHOLARCHAIN_ENTITY_RESOLUTION_ACCEPT_THRESHOLD" -> "0.95",
      "SCHOLARCHAIN_APPLICATION_ENVIRONMENT" -> "prod",
      "SCHOLARCHAIN_GRAPH_WINDOWS" -> "1990-1999, 2000-2010"
    )
    val c = okAll(resolve(sampleTree, env))
    assertEquals(c.neptune.port, 9182)
    assertEquals(c.bridge.randomSeed, 123456789012L)
    assertEquals(c.entityResolution.acceptThreshold, 0.95)
    assertEquals(c.application.environment, "prod")
    assertEquals(c.graph.windows, Vector(TimeWindow(1990, 1999), TimeWindow(2000, 2010)))
  }

  test("an environment value of the wrong type is rejected without echoing the value") {
    val result = resolve(sampleTree, Map("SCHOLARCHAIN_NEPTUNE_PORT" -> "SENTINEL_VALUE_XYZ"))
    assertRejects(result, INVALID_VALUE, "neptune.port")
    violationsOf(result).foreach(v => assert(!v.message.contains("SENTINEL_VALUE_XYZ"), v.toString))
    val windows = resolve(sampleTree, Map("SCHOLARCHAIN_GRAPH_WINDOWS" -> "2000_2005"))
    assertRejects(windows, INVALID_VALUE, "graph.windows")
  }

  test("environment windows with start after end are rejected as INVALID_TIME_WINDOW") {
    assertRejects(
      resolve(sampleTree, Map("SCHOLARCHAIN_GRAPH_WINDOWS" -> "2010-2000")),
      INVALID_TIME_WINDOW,
      "graph.windows"
    )
  }

  // ---- placeholders ---------------------------------------------------------------------------

  test("${NAME} placeholders in document strings are replaced from the environment") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${RAW_BUCKET}")))
    assertEquals(
      resolve(tree, Map("RAW_BUCKET" -> "placeholder-raw")).map(_.storage.rawBucket),
      Right("placeholder-raw")
    )
    val partial =
      withValue("neptune.endpoint", Some(ujson.Str("db-${SCHOLARCHAIN_STAGE}.example.invalid")))
    assertEquals(
      resolve(partial, Map("SCHOLARCHAIN_STAGE" -> "dev")).map(_.neptune.endpoint),
      Right("db-dev.example.invalid")
    )
  }

  test("a placeholder inside a numeric field is coerced after substitution") {
    val tree = withValue("neptune.port", Some(ujson.Str("${SCHOLARCHAIN_PORT_TEXT}")))
    assertEquals(
      resolve(tree, Map("SCHOLARCHAIN_PORT_TEXT" -> "8183")).map(_.neptune.port),
      Right(8183)
    )
  }

  test("an unset placeholder variable is reported by name, never by value") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${RAW_BUCKET}")))
    val result = resolve(tree, Map.empty)
    assertRejects(result, UNRESOLVED_PLACEHOLDER, "storage.rawBucket")
    assert(violationsOf(result).exists(_.message.contains("RAW_BUCKET")))
  }

  test("a placeholder resolved from an empty variable is an unset variable") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${RAW_BUCKET}")))
    assertRejects(
      resolve(tree, Map("RAW_BUCKET" -> "")),
      UNRESOLVED_PLACEHOLDER,
      "storage.rawBucket"
    )
  }

  test("an environment overlay wins over a placeholder in the document") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${RAW_BUCKET}")))
    val env =
      Map("RAW_BUCKET" -> "from-placeholder", "SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> "from-overlay")
    assertEquals(resolve(tree, env).map(_.storage.rawBucket), Right("from-overlay"))
  }

  test("a placeholder in a document that the overlay replaces is not an error") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${RAW_BUCKET}")))
    val env = Map("SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> "from-overlay")
    assertEquals(resolve(tree, env).map(_.storage.rawBucket), Right("from-overlay"))
  }

  // ---- schema: versions and unknown keys ------------------------------------------------------

  test("an unsupported schema version is rejected") {
    assertRejects(
      resolve(withValue("schemaVersion", Some(ujson.Str("config-v2")))),
      UNSUPPORTED_SCHEMA_VERSION,
      "schemaVersion"
    )
    assertRejects(
      resolve(withValue("schemaVersion", Some(ujson.Str("")))),
      UNSUPPORTED_SCHEMA_VERSION,
      "schemaVersion"
    )
  }

  test("a missing schema version is rejected") {
    assertRejects(resolve(withValue("schemaVersion", None)), MISSING_FIELD, "schemaVersion")
  }

  test("an unsupported schema version in any layer is rejected, naming the layer") {
    val bad = ujson.read("""{"schemaVersion": "config-v0"}""")
    val result =
      ConfigResolver.resolve(Vector(layer("base", sampleTree), layer("env-file", bad)), Map.empty)
    val v = violationsOf(result).find(_.code == UNSUPPORTED_SCHEMA_VERSION).get
    assert(v.path.contains("env-file"), v.path)
  }

  test("an unknown key is rejected, with the layer and the dotted path") {
    val tree = withValue("neptune.endpoint", Some(ujson.Str("neptune.example.invalid")))
    tree("neptune")("queryTimeout") = ujson.Num(1)
    val result = ConfigResolver.resolve(Vector(layer("base.conf", tree)), Map.empty)
    val v = violationsOf(result).find(_.code == UNKNOWN_CONFIG_KEY).get
    assertEquals(v.path, "base.conf:neptune.queryTimeout")
  }

  test("an unknown top-level section and an object where a value belongs are rejected") {
    val tree = sampleTree
    tree("extra") = ujson.Obj("x" -> 1)
    assertRejects(resolve(tree), UNKNOWN_CONFIG_KEY, "extra")
    assertRejects(
      resolve(withValue("neptune.port", Some(ujson.Obj("v" -> 1)))),
      INVALID_VALUE,
      "neptune.port"
    )
    assertRejects(resolve(withValue("neptune", Some(ujson.Num(1)))), INVALID_VALUE, "neptune")
  }

  test("a document that is not an object is rejected") {
    assertRejects(
      ConfigResolver.resolve(Vector(layer("base", ujson.Arr())), Map.empty),
      INVALID_VALUE,
      "base"
    )
  }

  // ---- value validation -----------------------------------------------------------------------

  private def bad(path: String, value: ujson.Value, code: ViolationCode): Unit =
    assertRejects(resolve(withValue(path, Some(value))), code, path)

  test("application values: environment name, region, and a 12-digit AWS account ID") {
    bad("application.environment", ujson.Str("Dev Env"), INVALID_VALUE)
    bad("application.region", ujson.Str("useast1"), INVALID_VALUE)
    bad("application.awsAccountId", ujson.Str("12345"), INVALID_VALUE)
    bad("application.awsAccountId", ujson.Str("12345678901a"), INVALID_VALUE)
  }

  test("bucket names follow S3 naming rules") {
    Seq("ab", "UPPER", "has_underscore", "-leading", "trailing-", "double..dot", "x" * 64, "")
      .foreach { b =>
        bad("storage.curatedBucket", ujson.Str(b), INVALID_VALUE)
      }
    bad("s3Vectors.vectorBucket", ujson.Str("Bad Bucket"), INVALID_VALUE)
  }

  test(
    "the Neptune endpoint is a host name with no scheme, port, or path; port and timeout are positive"
  ) {
    Seq(
      "https://neptune.example.invalid",
      "neptune.example.invalid:8182",
      "neptune.example.invalid/x",
      "",
      "has space"
    ).foreach { e =>
      bad("neptune.endpoint", ujson.Str(e), INVALID_VALUE)
    }
    bad("neptune.port", ujson.Num(0), INVALID_VALUE)
    bad("neptune.port", ujson.Num(70000), INVALID_VALUE)
    bad("neptune.queryTimeoutMs", ujson.Num(0), INVALID_VALUE)
  }

  test("S3 Vectors index names are valid and distinct") {
    bad("s3Vectors.indexes.paths", ujson.Str("Bad Name"), INVALID_VALUE)
    assertRejects(
      resolve(withValue("s3Vectors.indexes.paths", Some(ujson.Str("researcher-profile-v1")))),
      INCONSISTENT_RECORD,
      "s3Vectors.indexes"
    )
  }

  test("entity-resolution thresholds are confidences and ordered reject <= band <= accept") {
    bad("entityResolution.acceptThreshold", ujson.Num(1.5), INVALID_CONFIDENCE)
    bad("entityResolution.rejectThreshold", ujson.Num(-0.1), INVALID_CONFIDENCE)
    bad("entityResolution.rejectThreshold", ujson.Num(0.99), INCONSISTENT_RECORD)
    bad("entityResolution.llmBandMin", ujson.Num(0.2), INCONSISTENT_RECORD)
    bad("entityResolution.llmBandMax", ujson.Num(0.99), INCONSISTENT_RECORD)
    bad("entityResolution.llmBandMin", ujson.Num(0.94), INCONSISTENT_RECORD)
    bad("entityResolution.policyVersion", ujson.Str(""), INVALID_VALUE)
  }

  test("graph windows: at least one, each start not after end, no duplicates") {
    bad("graph.windows", ujson.Arr(), INVALID_VALUE)
    bad(
      "graph.windows",
      ujson.read("""[{"startYear": 2010, "endYear": 2000}]"""),
      INVALID_TIME_WINDOW
    )
    bad(
      "graph.windows",
      ujson.read(
        """[{"startYear": 2000, "endYear": 2005}, {"startYear": 2000, "endYear": 2005}]"""
      ),
      INVALID_VALUE
    )
    bad("graph.windows", ujson.read("""[{"startYear": 2000}]"""), INVALID_VALUE)
    bad(
      "graph.windows",
      ujson.read("""[{"startYear": 2000, "endYear": 2005, "extra": 1}]"""),
      INVALID_VALUE
    )
    bad("graph.policyVersion", ujson.Str(" "), INVALID_VALUE)
    assertEquals(
      resolve(
        withValue("graph.windows", Some(ujson.read("""[{"startYear": 2020, "endYear": 2020}]""")))
      ).map(_.graph.windows),
      Right(Vector(TimeWindow(2020, 2020)))
    )
  }

  test("bridge parameters are positive and the algorithm is named") {
    bad("bridge.algorithm", ujson.Str(""), INVALID_VALUE)
    bad("bridge.sampleSize", ujson.Num(0), INVALID_VALUE)
    bad("bridge.maxIterations", ujson.Num(0), INVALID_VALUE)
    bad("bridge.randomSeed", ujson.Num(1e20), INVALID_VALUE)
  }

  test("retrieval, model, and operations values") {
    bad("retrieval.graphLimit", ujson.Num(0), INVALID_VALUE)
    bad("retrieval.vectorLimit", ujson.Num(-1), INVALID_VALUE)
    bad("retrieval.contextTokenBudget", ujson.Num(0), INVALID_VALUE)
    bad("retrieval.fusionPolicyVersion", ujson.Str(""), INVALID_VALUE)
    bad("models.embeddingModel", ujson.Str(""), INVALID_VALUE)
    bad("models.synthesisModel", ujson.Str("has space"), INVALID_VALUE)
    bad("operations.synchronousDeadlineMs", ujson.Num(0), INVALID_VALUE)
    bad("operations.maxWorkflowRetries", ujson.Num(-1), INVALID_VALUE)
    bad("operations.maxConcurrentLlmCalls", ujson.Num(0), INVALID_VALUE)
    assertEquals(
      resolve(withValue("operations.maxWorkflowRetries", Some(ujson.Num(0))))
        .map(_.operations.maxWorkflowRetries),
      Right(0)
    )
  }

  test("secret fields hold a Secrets Manager name or ARN and are optional") {
    bad("secrets.modelEndpointSecretId", ujson.Str("has space"), INVALID_VALUE)
    bad("secrets.modelEndpointSecretId", ujson.Str("arn:aws:s3:::not-a-secret"), INVALID_VALUE)
    bad("secrets.openSearchSecretId", ujson.Str(""), INVALID_VALUE)
    val noSecrets = withValue("secrets", None)
    assertEquals(resolve(noSecrets).map(_.secrets), Right(SecretsConfig(None, None)))
  }

  test("validation reports every problem at once and never echoes a rejected value") {
    val tree = withValue("application.awsAccountId", Some(ujson.Str("SENTINEL_VALUE_XYZ")))
    tree("neptune")("port") = ujson.Num(0)
    tree("storage")("rawBucket") = ujson.Str("SENTINEL_BUCKET_UPPER")
    val vs = violationsOf(resolve(tree))
    assert(vs.size >= 3, vs.mkString("; "))
    vs.foreach { v =>
      assert(
        !v.message.contains("SENTINEL_VALUE_XYZ") && !v.message.contains("SENTINEL_BUCKET_UPPER"),
        v.toString
      )
    }
  }

  // ---- F17: placeholders read only SCHOLARCHAIN_* variables and the README allowlist -----------

  test("a placeholder may read a SCHOLARCHAIN_ variable") {
    val tree = withValue("storage.rawBucket", Some(ujson.Str("${SCHOLARCHAIN_MY_RAW}")))
    assertEquals(
      resolve(tree, Map("SCHOLARCHAIN_MY_RAW" -> "scoped-raw")).map(_.storage.rawBucket),
      Right("scoped-raw")
    )
  }

  test("the placeholder allowlist is exactly the README configuration variable names") {
    assertEquals(
      ConfigSchema.placeholderAllowlist,
      Set(
        "RAW_BUCKET",
        "CURATED_BUCKET",
        "GRAPH_BUCKET",
        "RAG_BUCKET",
        "NEPTUNE_ENDPOINT",
        "VECTOR_BUCKET",
        "EMBEDDING_MODEL_ID",
        "SYNTHESIS_MODEL_ID",
        "VERIFICATION_MODEL_ID"
      )
    )
    val tree = withValue("neptune.endpoint", Some(ujson.Str("${NEPTUNE_ENDPOINT}")))
    assertEquals(
      resolve(tree, Map("NEPTUNE_ENDPOINT" -> "allowed.example.invalid")).map(_.neptune.endpoint),
      Right("allowed.example.invalid")
    )
  }

  test("a placeholder naming any other variable is UNRESOLVED_PLACEHOLDER even when it is set") {
    Seq("HOME", "PATH", "STAGE", "AWS_PROFILE").foreach { name =>
      val tree = withValue("storage.rawBucket", Some(ujson.Str("${" + name + "}")))
      val result = resolve(tree, Map(name -> "SENTINEL_VALUE_XYZ"))
      assertRejects(result, UNRESOLVED_PLACEHOLDER, "storage.rawBucket")
      val v = violationsOf(result).find(_.code == UNRESOLVED_PLACEHOLDER).get
      assert(v.message.contains(name), v.message)
      assert(!v.message.contains("SENTINEL_VALUE_XYZ"), v.message)
    }
  }

  test("a placeholder inside a longer string cannot read a non-prefixed variable either") {
    val tree = withValue("neptune.endpoint", Some(ujson.Str("a-${HOME}.example.invalid")))
    assertRejects(resolve(tree, Map("HOME" -> "x")), UNRESOLVED_PLACEHOLDER, "neptune.endpoint")
  }

  test("a configuration's toString does not print secret references") {
    val text = sample.toString
    assert(!text.contains("scholarchain/dev/model-endpoint"), text)
    assert(!text.contains("opensearch-AbCdEf"), text)
    assert(text.contains("modelEndpointSecretId=<set>"), text)
    assertEquals(
      SecretsConfig().toString,
      "SecretsConfig(modelEndpointSecretId=<unset>, openSearchSecretId=<unset>, apiTokenSecretId=<unset>, " +
        "anthropicApiKeySecretId=<unset>, voyageApiKeySecretId=<unset>)"
    )
    assertEquals(SecretsConfig(Some("a"), None), SecretsConfig(Some("a"), None))
    assertNotEquals(SecretsConfig(Some("a"), None), SecretsConfig(Some("b"), None))
  }

  // ---- F8: boundaries -------------------------------------------------------------------------

  test("entity-resolution thresholds are accepted at exactly 0.0 and 1.0") {
    val tree = withValue("entityResolution.rejectThreshold", Some(ujson.Num(0.0)))
    tree("entityResolution")("llmBandMin") = ujson.Num(0.0)
    tree("entityResolution")("llmBandMax") = ujson.Num(1.0)
    tree("entityResolution")("acceptThreshold") = ujson.Num(1.0)
    val c = okAll(resolve(tree))
    assertEquals(
      (
        c.entityResolution.rejectThreshold,
        c.entityResolution.llmBandMin,
        c.entityResolution.llmBandMax,
        c.entityResolution.acceptThreshold
      ),
      (0.0, 0.0, 1.0, 1.0)
    )
  }

  test("a bucket name of 3 and 63 characters is accepted; 2 and 64 are rejected") {
    Seq("abc", "a" * 63, "a-b", "1" + "b" * 61 + "2").foreach { b =>
      assertEquals(
        resolve(withValue("storage.rawBucket", Some(ujson.Str(b)))).map(_.storage.rawBucket),
        Right(b)
      )
      assertEquals(
        resolve(withValue("s3Vectors.vectorBucket", Some(ujson.Str(b))))
          .map(_.s3Vectors.vectorBucket),
        Right(b)
      )
    }
    Seq("ab", "a" * 64).foreach { b =>
      bad("storage.rawBucket", ujson.Str(b), INVALID_VALUE)
      bad("s3Vectors.vectorBucket", ujson.Str(b), INVALID_VALUE)
    }
  }

  test(
    "an IP-address-like bucket name is rejected, a dotted name that is not an address is accepted"
  ) {
    bad("storage.rawBucket", ujson.Str("192.168.0.1"), INVALID_VALUE)
    bad("storage.rawBucket", ujson.Str("10.0.0.255"), INVALID_VALUE)
    assertEquals(
      resolve(withValue("storage.rawBucket", Some(ujson.Str("my.bucket.1"))))
        .map(_.storage.rawBucket),
      Right("my.bucket.1")
    )
  }

  test("a host name of 253 characters is accepted and 254 is rejected") {
    val host253 = ("a" * 63 + ".") * 3 + "a" * 61
    assertEquals(host253.length, 253)
    assertEquals(
      resolve(withValue("neptune.endpoint", Some(ujson.Str(host253)))).map(_.neptune.endpoint),
      Right(host253)
    )
    bad("neptune.endpoint", ujson.Str(host253 + "a"), INVALID_VALUE)
  }

  test("port and index-name boundaries") {
    assertEquals(
      resolve(withValue("neptune.port", Some(ujson.Num(1)))).map(_.neptune.port),
      Right(1)
    )
    assertEquals(
      resolve(withValue("neptune.port", Some(ujson.Num(65535)))).map(_.neptune.port),
      Right(65535)
    )
    bad("neptune.port", ujson.Num(65536), INVALID_VALUE)
    bad("neptune.port", ujson.Num(-1), INVALID_VALUE)
    val index3 = "abc"
    val index63 = "a" * 63
    assertEquals(
      resolve(withValue("s3Vectors.indexes.paths", Some(ujson.Str(index63))))
        .map(_.s3Vectors.indexes.paths),
      Right(index63)
    )
    assertEquals(
      resolve(withValue("s3Vectors.indexes.paths", Some(ujson.Str(index3))))
        .map(_.s3Vectors.indexes.paths),
      Right(index3)
    )
    bad("s3Vectors.indexes.paths", ujson.Str("ab"), INVALID_VALUE)
    bad("s3Vectors.indexes.paths", ujson.Str("a" * 64), INVALID_VALUE)
  }
}
