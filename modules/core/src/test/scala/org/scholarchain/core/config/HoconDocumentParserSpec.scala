package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

class HoconDocumentParserSpec extends FunSuite {

  private val hoconSample: String =
    """# full sample in HOCON: comments, unquoted keys, dotted keys, trailing commas
      |schemaVersion = config-v1
      |application { environment = dev, region = us-east-1, awsAccountId = "123456789012" }
      |storage { rawBucket = example-raw, curatedBucket = example-curated }
      |storage.graphBucket = example-graph
      |storage.ragBucket = example-rag
      |neptune { endpoint = "neptune.example.invalid", port = 8182, queryTimeoutMs = 5000 }
      |s3Vectors {
      |  vectorBucket = example-vectors
      |  indexes {
      |    researchers = researcher-profile-v1
      |    communities = collaboration-community-v1
      |    abstracts = paper-abstract-v1
      |    paths = collaboration-path-v1
      |    topicInstitutions = topic-institution-summary-v1
      |  }
      |}
      |entityResolution { policyVersion = er-v1, acceptThreshold = 0.93, rejectThreshold = 0.35,
      |  llmBandMin = 0.65, llmBandMax = 0.93, maxEvidencePerDecision = 64 }
      |graph {
      |  policyVersion = coauthor-v1
      |  windows = [ { startYear = 2000, endYear = 2005 }, { startYear = 2006, endYear = 2010 }, ]
      |}
      |bridge { algorithm = approxBetweenness, sampleSize = 64, maxIterations = 10, randomSeed = 42 }
      |retrieval { graphLimit = 100, vectorLimit = 50, contextTokenBudget = 12000, fusionPolicyVersion = fusion-v1 }
      |models {
      |  embeddingModel = example-embedding-model
      |  synthesisModel = example-synthesis-model
      |  verificationModel = example-verification-model
      |}
      |operations { synchronousDeadlineMs = 15000, maxWorkflowRetries = 2, maxConcurrentLlmCalls = 8 }
      |secrets {
      |  modelEndpointSecretId = "scholarchain/dev/model-endpoint"
      |  openSearchSecretId = "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/opensearch-AbCdEf"
      |}
      |""".stripMargin

  private def load(docs: (String, String)*)(env: Map[String, String] = Map.empty) =
    ConfigLoader.load(
      docs.toVector.map((n, t) => ConfigDocument(n, t)),
      HoconDocumentParser,
      env
    )

  private def violations(r: Either[Vector[Violation], ?]): Vector[Violation] =
    r.left.getOrElse(fail("expected violations"))

  private def assertNoLeak(vs: Vector[Violation], secret: String): Unit =
    vs.foreach { v =>
      assert(!v.message.contains(secret), v.message)
      assert(!v.path.contains(secret), v.path)
    }

  test("a full HOCON document produces the same config as the sample fixture") {
    assertEquals(load("application.conf" -> hoconSample)(), Right(sample))
  }

  test("HOCON and the JSON fixture parse to the same tree for the same content") {
    val hocon = HoconDocumentParser.parse("a.conf", hoconSample)
    val json = HoconDocumentParser.parse("a.conf", sampleJson)
    assertEquals(hocon, json)
  }

  test("a later document overrides an earlier one; objects merge") {
    val dev = "neptune { port = 9000 }\nsecrets { openSearchSecretId = null }"
    val r = load("application.conf" -> hoconSample, "application-dev.conf" -> dev)()
    assertEquals(r.map(_.neptune.port), Right(9000))
    assertEquals(r.map(_.neptune.endpoint), Right("neptune.example.invalid"))
    assertEquals(r.map(_.secrets.openSearchSecretId), Right(None))
  }

  test("the environment overlay still wins over both documents") {
    val dev = "neptune { port = 9000 }"
    val r = load("application.conf" -> hoconSample, "application-dev.conf" -> dev)(
      Map("SCHOLARCHAIN_NEPTUNE_PORT" -> "7000")
    )
    assertEquals(r.map(_.neptune.port), Right(7000))
  }

  test("a quoted placeholder stays a string and is resolved by the allowlisted resolver") {
    val doc = hoconSample.replace(
      "rawBucket = example-raw",
      "rawBucket = \"${SCHOLARCHAIN_RAW}\""
    )
    val r = load("a.conf" -> doc)(Map("SCHOLARCHAIN_RAW" -> "bucket-from-env"))
    assertEquals(r.map(_.storage.rawBucket), Right("bucket-from-env"))
  }

  test("a quoted placeholder outside the allowlist is rejected by name only") {
    val doc = hoconSample.replace("rawBucket = example-raw", "rawBucket = \"${HOME}\"")
    val vs = violations(load("a.conf" -> doc)(Map("HOME" -> "/very/secret/home")))
    assertEquals(vs.map(_.code), Vector(UNRESOLVED_PLACEHOLDER))
    assertEquals(vs.head.path, "storage.rawBucket")
    assert(vs.head.message.contains("HOME"))
    assertNoLeak(vs, "/very/secret/home")
  }

  test("an unquoted HOCON substitution is never resolved, even for a set variable") {
    for (sub <- Seq("${SCHOLARCHAIN_RAW}", "${?SCHOLARCHAIN_RAW}", "${HOME}", "${user.home}")) {
      val doc = hoconSample.replace("rawBucket = example-raw", s"rawBucket = $sub")
      val vs = violations(
        load("a.conf" -> doc)(
          Map("SCHOLARCHAIN_RAW" -> "leak-me-123", "HOME" -> "leak-me-123")
        )
      )
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE), sub)
      assertEquals(vs.head.path, "a.conf")
      assertNoLeak(vs, "leak-me-123")
    }
  }

  test("a substitution that would read a system property is not resolved") {
    val key = "scholarchain.test.sysprop"
    System.setProperty(key, "sysprop-secret-777")
    try {
      val doc = hoconSample.replace(
        "rawBucket = example-raw",
        s"rawBucket = $${$key}"
      )
      val vs = violations(load("a.conf" -> doc)())
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
      assertNoLeak(vs, "sysprop-secret-777")
    } finally System.clearProperty(key)
  }

  test("an include directive is rejected and reads nothing") {
    for (
      inc <- Seq(
        "include \"other.conf\"",
        "include file(\"/etc/hosts\")",
        "include classpath(\"x\")",
        "include url(\"http://example.invalid/x\")"
      )
    ) {
      val vs = violations(load("a.conf" -> (inc + "\n" + hoconSample))())
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE), inc)
      assertEquals(vs.head.path, "a.conf")
      assert(vs.head.message.contains("include"), vs.head.message)
    }
  }

  test("malformed HOCON is rejected without echoing its content") {
    val vs = violations(load("broken.conf" -> "storage { rawBucket = hush-hush-value\n")())
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "broken.conf")
    assertNoLeak(vs, "hush-hush-value")
  }

  test("an unknown key is rejected with the document name") {
    val vs = violations(load("a.conf" -> (hoconSample + "\nextra { thing = 1 }\n"))())
    assertEquals(vs.map(_.code), Vector(UNKNOWN_CONFIG_KEY))
    assertEquals(vs.head.path, "a.conf:extra")
  }

  test("a wrong type is rejected and does not leak the value") {
    val doc = hoconSample.replace("port = 8182", "port = [\"leak-me-456\"]")
    val vs = violations(load("a.conf" -> doc)())
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "neptune.port")
    assertNoLeak(vs, "leak-me-456")
  }

  test("a number given for a text field is a wrong type, not a string") {
    val doc = hoconSample.replace("region = us-east-1", "region = 12345")
    val vs = violations(load("a.conf" -> doc)())
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "application.region")
  }

  test("an integer beyond 2^53 is rejected, not rounded") {
    val doc = hoconSample.replace("randomSeed = 42", "randomSeed = 9007199254740993")
    val vs = violations(load("a.conf" -> doc)())
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "bridge.randomSeed")
  }

  test("a missing required key is reported") {
    val doc = hoconSample.replace("rawBucket = example-raw,", "")
    val vs = violations(load("a.conf" -> doc)())
    assertEquals(vs.map(_.code), Vector(MISSING_FIELD))
    assertEquals(vs.head.path, "storage.rawBucket")
  }

  test("an empty document is a valid empty object; required fields are then missing") {
    val vs = violations(load("a.conf" -> "")())
    assert(vs.nonEmpty && vs.forall(_.code == MISSING_FIELD))
  }

  test("a document whose root is not an object is rejected") {
    val vs = violations(load("a.conf" -> "[1, 2, 3]")())
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "a.conf")
  }

  // Finding 1: depth and size bounds.
  private def assertRejectedWithoutEcho(doc: String, marker: String = "leak-marker-xyz"): Unit = {
    val r = HoconDocumentParser.parse("deep.conf", doc)
    val vs = violations(r)
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "deep.conf")
    assertNoLeak(vs, marker)
    assert(vs.head.message.length < 300, vs.head.message)
  }

  test("very deep object nesting is rejected, not a crash (10_000 levels)") {
    assertRejectedWithoutEcho("a = " + ("{ k = " * 10000) + "leak-marker-xyz" + ("}" * 10000))
  }

  test("very deep array nesting is rejected, not a crash (10_000 levels)") {
    assertRejectedWithoutEcho("a = " + ("[" * 10000) + "leak-marker-xyz" + ("]" * 10000))
  }

  test("nesting just past the depth limit is rejected by the bound itself") {
    val n = HoconDocumentParser.MaxNestingDepth + 1
    val doc = "a = " + ("[" * n) + ("]" * n)
    val r = HoconDocumentParser.parse("deep.conf", doc)
    assert(violations(r).head.message.contains("deeper"), r.toString)
  }

  test("nesting at the depth limit is still accepted") {
    val n = HoconDocumentParser.MaxNestingDepth - 1
    val doc = "a = " + ("[" * n) + ("]" * n)
    assert(HoconDocumentParser.parse("deep.conf", doc).isRight)
  }

  test("brackets inside quoted strings and comments do not count toward depth") {
    val doc = "a = \"" + ("{" * 500) + "\"\n# " + ("[" * 500) + "\n// " + ("{" * 500) + "\nb = 1\n"
    assert(HoconDocumentParser.parse("q.conf", doc).isRight)
  }

  test("an oversize document is rejected without echoing content") {
    val doc = "a = leak-marker-xyz\n" + ("# padding\n" * 200000)
    assert(doc.length > HoconDocumentParser.MaxDocumentChars)
    assertRejectedWithoutEcho(doc)
  }

  // Finding 3: integer bounds.
  test("Long.MinValue and Long.MaxValue are rejected for integer and decimal fields") {
    for (
      v <- Seq(
        "-9223372036854775808",
        "9223372036854775807",
        "9007199254740993",
        "-9007199254740993"
      )
    ) {
      val seed = hoconSample.replace("randomSeed = 42", s"randomSeed = $v")
      val sv = violations(load("a.conf" -> seed)())
      assertEquals(sv.map(_.code), Vector(INVALID_VALUE), v)
      assertEquals(sv.head.path, "bridge.randomSeed", v)
      val dec = hoconSample.replace("acceptThreshold = 0.93", s"acceptThreshold = $v")
      val dv = violations(load("a.conf" -> dec)())
      assert(dv.nonEmpty, v)
      assert(dv.exists(_.path == "entityResolution.acceptThreshold"), dv.toString)
    }
  }

  test("the 2^53 boundary values are exact; one beyond is the infinity sentinel") {
    def num(v: String) =
      HoconDocumentParser.parse("n.conf", s"x = $v").toOption.get("x").num
    assertEquals(num("9007199254740992"), 9007199254740992.0)
    assertEquals(num("-9007199254740992"), -9007199254740992.0)
    assertEquals(num("9007199254740993"), Double.PositiveInfinity)
    assertEquals(num("-9007199254740993"), Double.PositiveInfinity)
    assertEquals(num("-9223372036854775808"), Double.PositiveInfinity)
    assertEquals(num("9223372036854775807"), Double.PositiveInfinity)
  }

  test("ordinary and boundary integers are still accepted") {
    for (v <- Seq("0", "-1", "42", "9007199254740992", "-9007199254740992")) {
      val doc = hoconSample.replace("randomSeed = 42", s"randomSeed = $v")
      assertEquals(load("a.conf" -> doc)().map(_.bridge.randomSeed), Right(v.toLong), v)
    }
  }

  // Observed library behaviour (probed): a 100,000-digit integer overflows both long and double,
  // so the library returns it as a STRING (not Infinity, not an exception).
  test("a 100,000-digit number is a plain string at parser level") {
    val digits = "9" * 100000
    val r = HoconDocumentParser.parse("n.conf", s"x = $digits")
    assertEquals(r.map(t => t("x").str), Right(digits))
  }

  test("a 100,000-digit number is rejected by the resolver for numeric and text fields") {
    val digits = "9" * 100000
    val seed = violations(
      load("a.conf" -> hoconSample.replace("randomSeed = 42", s"randomSeed = $digits"))()
    )
    assertEquals(seed.map(_.code), Vector(INVALID_VALUE))
    assertEquals(seed.map(_.path), Vector("bridge.randomSeed"))
    assertNoLeak(seed, digits.take(50))
    val region = violations(
      load("a.conf" -> hoconSample.replace("region = us-east-1", s"region = $digits"))()
    )
    assertEquals(region.map(_.code), Vector(INVALID_VALUE))
    assertEquals(region.map(_.path), Vector("application.region"))
    assertNoLeak(region, digits.take(50))
  }

  // N1: triple-quoted strings are outside the supported subset and rejected by the pre-scan.
  private val tripleQuoteMessage = "contains a triple-quoted string"

  test("triple-quoted strings are rejected by the pre-scan, including the nesting bypass forms") {
    val deep = ("[" * 10000) + ("]" * 10000)
    for (
      doc <- Seq(
        "a = \"\"\"\\\"\"\"\n" + "b = " + deep,
        "a = \"\"\"a\"b\"\"\"\n" + "b = " + deep,
        "a = \"\"\"plain\"\"\"",
        "a = \"\"\"\"\"\"",
        "a = \"\"\"\"x\"\"\"\"",
        "a = \"\"\"leak-marker-xyz"
      )
    ) {
      val vs = violations(HoconDocumentParser.parse("t.conf", doc))
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE), doc.take(30))
      assertEquals(vs.head.path, "t.conf")
      assert(vs.head.message.contains(tripleQuoteMessage), vs.head.message)
      assertNoLeak(vs, "leak-marker-xyz")
    }
  }

  test("an empty string followed by a space and a quoted string is not triple-quoted") {
    assert(HoconDocumentParser.parse("t.conf", "a = \"\" \"x\"").isRight)
    assert(HoconDocumentParser.parse("t.conf", "a = \"\"").isRight)
    assert(HoconDocumentParser.parse("t.conf", "a = \"say \\\"hi\\\"\"").isRight)
  }

  // N2a: dotted-key segment bound.
  private def dotted(segments: Int, tail: String = " = 1"): String =
    (1 to segments).map(i => s"k$i").mkString(".") + tail

  test("a dotted key with thousands of segments is rejected by the segment bound") {
    val doc = dotted(100000)
    assert(doc.length < HoconDocumentParser.MaxDocumentChars)
    val vs = violations(HoconDocumentParser.parse("k.conf", doc))
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "k.conf")
    assert(vs.head.message.contains("dot-separated segments"), vs.head.message)
    assert(vs.head.message.length < 300)
  }

  test("a dotted key at the segment limit is accepted and one segment more is rejected") {
    val max = HoconDocumentParser.MaxKeySegments
    assert(HoconDocumentParser.parse("k.conf", dotted(max)).isRight)
    assert(HoconDocumentParser.parse("k.conf", dotted(max, " : 1")).isRight)
    assert(HoconDocumentParser.parse("k.conf", dotted(max, " { x = 1 }")).isRight)
    for (tail <- Seq(" = 1", " : 1", " { x = 1 }")) {
      val vs = violations(HoconDocumentParser.parse("k.conf", dotted(max + 1, tail)))
      assert(vs.head.message.contains("dot-separated segments"), tail)
    }
  }

  test("dots in quoted keys, values, strings and comments are not counted as key segments") {
    val many = (1 to 500).map(i => s"p$i").mkString(".")
    val docs = Seq(
      s"""a."$many" = 1""",
      s"""\"$many\" = 1""",
      s"x = $many",
      s"x = [ $many, $many ]",
      s"x = \"$many\"",
      s"# $many = 1",
      s"// $many = 1",
      s"x = 1.5\ny = 2.25\nz = 0.1"
    )
    for (doc <- docs)
      assert(HoconDocumentParser.parse("k.conf", doc).isRight, doc.take(40))
  }

  // N2b: the StackOverflowError backstop, reached through the injected build function.
  test("a StackOverflowError from parse or convert is contained and reported without echo") {
    val doc = "a = leak-marker-xyz"
    var called = false
    val r = HoconDocumentParser.parseWith(
      "so.conf",
      doc,
      (_, _) => { called = true; throw new StackOverflowError("leak-marker-xyz") }
    )
    assert(called)
    val vs = violations(r)
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "so.conf")
    assertNoLeak(vs, "leak-marker-xyz")
  }

  test("an unexpected non-fatal exception from parse or convert is contained without echo") {
    val r = HoconDocumentParser.parseWith(
      "ex.conf",
      "a = 1",
      (_, _) => throw new IllegalStateException("leak-marker-xyz")
    )
    val vs = violations(r)
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertNoLeak(vs, "leak-marker-xyz")
  }

  // N3 / N4: pin the behaviour the scaladoc describes.
  test("an unquoted substitution that is overridden later is dropped by the library, never read") {
    System.setProperty("scholarchain.test.override", "override-secret-555")
    try {
      val r = HoconDocumentParser.parse("o.conf", "a = ${scholarchain.test.override}\na = 5")
      assertEquals(r, Right(ujson.Obj("a" -> ujson.Num(5))))
      val doc = hoconSample.replace(
        "rawBucket = example-raw",
        "rawBucket = ${HOME}, rawBucket = final-bucket"
      )
      assertEquals(
        load("a.conf" -> doc)(Map("HOME" -> "override-secret-555")).map(_.storage.rawBucket),
        Right("final-bucket")
      )
    } finally System.clearProperty("scholarchain.test.override")
  }

  test("an unquoted substitution merged with a later object survives and is rejected") {
    val vs = violations(HoconDocumentParser.parse("o.conf", "a = ${HOME}\na = { x = 1 }"))
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "o.conf")
  }

  test("the parser returns +Infinity for an integer beyond 2^53 and the resolver rejects it") {
    val r = HoconDocumentParser.parse("n.conf", "x = 9007199254740993")
    assertEquals(r.map(_("x").num), Right(Double.PositiveInfinity))
    val doc = hoconSample.replace("randomSeed = 42", "randomSeed = 9007199254740993")
    val vs = violations(load("a.conf" -> doc)())
    assertEquals(vs.map(_.path), Vector("bridge.randomSeed"))
  }

  test("supported HOCON features parse as documented") {
    def p(text: String) = HoconDocumentParser.parse("f.conf", text).toOption.get
    assertEquals(p("f : 1"), ujson.Obj("f" -> 1))
    assertEquals(p("g { h = 1 }"), ujson.Obj("g" -> ujson.Obj("h" -> 1)))
    assertEquals(p("g.h.i = 1"), ujson.Obj("g" -> ujson.Obj("h" -> ujson.Obj("i" -> 1))))
    assertEquals(p("a = 1 // c\n# d\nb = 2"), ujson.Obj("a" -> 1, "b" -> 2))
    assertEquals(p("a = [1, 2,]"), ujson.Obj("a" -> ujson.Arr(1, 2)))
    assertEquals(p("""{ "a": 1, "b": "x" }"""), ujson.Obj("a" -> 1, "b" -> "x"))
    assertEquals(p("h = 1\nh = 2"), ujson.Obj("h" -> 2))
    assertEquals(
      p("g { x = 1 }\ng { y = 2 }"),
      ujson.Obj("g" -> ujson.Obj("x" -> 1, "y" -> 2))
    )
    assertEquals(p("a = foo bar"), ujson.Obj("a" -> "foo bar"))
    assertEquals(p("a = 1 2"), ujson.Obj("a" -> "1 2"))
    assertEquals(p("a = [1] [2]"), ujson.Obj("a" -> ujson.Arr(1, 2)))
    assertEquals(
      p("a = {x=1} {y=2}"),
      ujson.Obj("a" -> ujson.Obj("x" -> 1, "y" -> 2))
    )
    assertEquals(p("a = 10s"), ujson.Obj("a" -> "10s"))
    assertEquals(p("a = true\nb = null"), ujson.Obj("a" -> true, "b" -> ujson.Null))
    assertEquals(p("a = \"${X}\""), ujson.Obj("a" -> "${X}"))
  }

  // Finding 4: the enforced subset.
  test("include required(...) is rejected and the target file is neither read nor merged") {
    val secret = "required-include-secret-999"
    val f = java.io.File.createTempFile("hocon-required-", ".conf")
    try {
      java.nio.file.Files.writeString(f.toPath, s"neptune { port = 4321 }\nleaked = $secret\n")
      assert(f.exists())
      val path = f.getAbsolutePath.replace("\\", "/")
      for (
        inc <- Seq(
          s"""include required(file("$path"))""",
          s"""include required("$path")""",
          s"""include file("$path")"""
        )
      ) {
        val r = HoconDocumentParser.parse("a.conf", inc + "\n" + hoconSample)
        val vs = violations(r)
        assertEquals(vs.map(_.code), Vector(INVALID_VALUE), inc)
        assertEquals(vs.head.path, "a.conf")
        assert(vs.head.message.contains("include"), vs.head.message)
        assertNoLeak(vs, secret)
        assertNoLeak(vs, "4321")
        // Through the loader: no config is produced, so nothing from the file was merged.
        assert(load("a.conf" -> (inc + "\n" + hoconSample))().isLeft, inc)
      }
    } finally f.delete()
  }

  // N5: includes of NONEXISTENT targets. If the library's default includer ran, a required include
  // would fail with a file-not-found parse error and a plain include would be silently ignored.
  // Both must instead be rejected by OUR policy, with our exact message.
  private val includeMessage = "include directives are not supported in configuration documents"

  test("includes of nonexistent targets are rejected by policy, not by the library") {
    val missing = "/nonexistent/scholarchain-n5/never-there.conf"
    for (
      inc <- Seq(
        s"""include required(file("$missing"))""",
        s"""include file("$missing")""",
        s"""include required("$missing")""",
        """include "nonexistent.conf"""",
        """include required("nonexistent.conf")""",
        """include classpath("nonexistent/never-there.conf")""",
        """include required(classpath("nonexistent/never-there.conf"))""",
        """include url("http://nonexistent.invalid/never-there.conf")""",
        """include required(url("http://nonexistent.invalid/never-there.conf"))"""
      )
    ) {
      val vs = violations(HoconDocumentParser.parse("a.conf", inc + "\n" + hoconSample))
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE), inc)
      assertEquals(vs.head.path, "a.conf", inc)
      assertEquals(vs.head.message, includeMessage, inc)
      assert(!vs.head.message.contains("nonexistent"), vs.head.message)
      // Same through the loader.
      val lv = violations(load("a.conf" -> (inc + "\n" + hoconSample))())
      assertEquals(lv.map(_.message), Vector(includeMessage), inc)
    }
  }

  test("the += append operator is rejected, not applied") {
    val doc = hoconSample + "\nlist = [1]\nlist += 2\n"
    val vs = violations(load("a.conf" -> doc)(Map("SCHOLARCHAIN_X" -> "leak-me-789")))
    assertEquals(vs.map(_.code), Vector(INVALID_VALUE))
    assertEquals(vs.head.path, "a.conf")
    assertNoLeak(vs, "leak-me-789")
  }

  test("a substitution inside a concatenation or inside a list is rejected") {
    val env = Map("SCHOLARCHAIN_RAW" -> "leak-me-321")
    for (
      value <- Seq(
        "prefix-${SCHOLARCHAIN_RAW}",
        "${SCHOLARCHAIN_RAW}-suffix",
        "a ${?SCHOLARCHAIN_RAW} b",
        "[ ${SCHOLARCHAIN_RAW} ]",
        "[ one, ${?SCHOLARCHAIN_RAW} ]"
      )
    ) {
      val doc = hoconSample.replace("rawBucket = example-raw", s"rawBucket = $value")
      val vs = violations(load("a.conf" -> doc)(env))
      assertEquals(vs.map(_.code), Vector(INVALID_VALUE), value)
      assertEquals(vs.head.path, "a.conf", value)
      assertNoLeak(vs, "leak-me-321")
    }
  }

  test("a secret-bearing field keeps its redacted toString") {
    val r = load("a.conf" -> hoconSample)()
    assert(!r.toOption.get.secrets.toString.contains("scholarchain/dev"))
  }
}
