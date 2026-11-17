package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{TestSupport, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** P11-REPAIR-04 Part 1 (code review finding P11-R1-05): a `FieldKind.Long` value is an integer
  * within +/- 2^53, checked on the exact value BEFORE any conversion to a double, on every path:
  * environment variable, document string, and document number (through `HoconDocumentParser`, which
  * sees the raw token). In range: stored exactly. Out of range: `INVALID_VALUE` at the field path,
  * and the message never contains the value.
  *
  * Limit (documented on `ConfigResolver`): a `ConfigLayer` tree built by a caller from a JSON
  * library that already rounded a number to a double (for example `ujson.read`) cannot be checked
  * against the written token; the resolver sees only the double.
  */
class LongBoundSpec extends FunSuite with TestSupport {

  private val Max = "9007199254740992" // 2^53
  private val MaxNeg = "-9007199254740992"
  private val Over = "9007199254740993" // 2^53 + 1
  private val OverNeg = "-9007199254740993"
  private val SeedEnv = "SCHOLARCHAIN_BRIDGE_RANDOM_SEED"
  private val SeedPath = "bridge.randomSeed"

  private def assertRefused(r: Either[Vector[Violation], ?], path: String, raw: String): Unit =
    r match {
      case Right(c) => fail(s"expected INVALID_VALUE at $path for $raw, got a configuration: $c")
      case Left(vs) =>
        assert(vs.exists(v => v.code == INVALID_VALUE && v.path == path), vs.toString)
        val digits = raw.stripPrefix("-").stripPrefix("+")
        vs.foreach { v =>
          assert(!v.message.contains(digits), s"value echoed: ${v.message}")
          assert(!v.path.contains(digits), s"value echoed: ${v.path}")
        }
    }

  // ---- environment ----------------------------------------------------------------------------

  private def fromEnv(raw: String) =
    ConfigResolver.resolve(Vector(ConfigLayer("t", sampleTree)), Map(SeedEnv -> raw))

  test("environment: +/- 2^53 is accepted and stored exactly") {
    assertEquals(okAll(fromEnv(Max)).bridge.randomSeed, 9007199254740992L)
    assertEquals(okAll(fromEnv(MaxNeg)).bridge.randomSeed, -9007199254740992L)
    assertEquals(okAll(fromEnv("9007199254740991")).bridge.randomSeed, 9007199254740991L)
    assertEquals(okAll(fromEnv(" -9007199254740991 ")).bridge.randomSeed, -9007199254740991L)
  }

  test("environment: 2^53+1 and -(2^53+1) are refused at the key without echoing the value") {
    for (raw <- Vector(Over, OverNeg, "9007199254740994", "9223372036854775807")) {
      val r = fromEnv(raw)
      assertRefused(r, SeedPath, raw)
      assert(
        r.left.exists(_.exists(_.message.contains(SeedEnv))),
        s"the violation names the variable: $r"
      )
    }
  }

  test("environment: the Spark analytics distance seed follows the same bound") {
    val env = "SCHOLARCHAIN_SPARK_ANALYTICS_SAMPLING_DISTANCE_SEED"
    // the env overlay is applied before the (absent) document is checked, so the seed violation
    // is reported even though the other Spark analytics fields are missing
    for (raw <- Vector(Over, OverNeg)) {
      val r = ConfigLoader.sparkAnalyticsFromEnvironment(Map(env -> raw))
      assertRefused(r, "sparkAnalytics.sampling.distanceSeed", raw)
    }
  }

  // ---- document string ------------------------------------------------------------------------

  private def withSeed(v: ujson.Value) = withValue(SeedPath, Some(v))

  private def fromTree(t: ujson.Value) =
    ConfigResolver.resolve(Vector(ConfigLayer("t", t)), Map.empty)

  test("document string: +/- 2^53 is accepted and stored exactly") {
    assertEquals(okAll(fromTree(withSeed(ujson.Str(Max)))).bridge.randomSeed, 9007199254740992L)
    assertEquals(okAll(fromTree(withSeed(ujson.Str(MaxNeg)))).bridge.randomSeed, -9007199254740992L)
  }

  test("document string: 2^53+1 and -(2^53+1) are refused at the key without echoing the value") {
    for (raw <- Vector(Over, OverNeg, "9007199254740994")) {
      assertRefused(fromTree(withSeed(ujson.Str(raw))), SeedPath, raw)
    }
  }

  // ---- document number (HOCON / JSON text through HoconDocumentParser) ------------------------

  private def fromText(token: String) = {
    val doc = sampleJson.replace("\"randomSeed\": 42", s"\"randomSeed\": $token")
    assert(doc != sampleJson, "fixture still contains the seed literal")
    ConfigLoader.load(Vector(ConfigDocument("a.conf", doc)), HoconDocumentParser, Map.empty)
  }

  test("document number: +/- 2^53 is accepted and stored exactly, in integer and decimal form") {
    for (
      (token, expected) <- Vector(
        Max -> 9007199254740992L,
        MaxNeg -> -9007199254740992L,
        "9007199254740992.0" -> 9007199254740992L,
        "-9.007199254740992e15" -> -9007199254740992L,
        "42.0" -> 42L,
        "4.2e1" -> 42L
      )
    )
      assertEquals(okAll(fromText(token)).bridge.randomSeed, expected, token)
  }

  test("document number: 2^53+1 and -(2^53+1) are refused in integer form") {
    for (token <- Vector(Over, OverNeg)) assertRefused(fromText(token), SeedPath, token)
  }

  test(
    "document number: a decimal or exponent token beyond 2^53 that a double rounds to 2^53 is refused"
  ) {
    // 9007199254740993.0 and 9.007199254740993e15 are 2^53+1; as doubles they round to 2^53.
    for (
      token <- Vector(
        "9007199254740993.0",
        "-9007199254740993.0",
        "9.007199254740993e15",
        "-9.007199254740993e15",
        "9007199254740992.5"
      )
    )
      assertRefused(fromText(token), SeedPath, token.stripSuffix(".0").takeWhile(_ != 'e'))
  }

  test("document number: a fractional token that a double rounds to a whole number is refused") {
    // 9007199254740991.5 rounds to 2^53 and 42.000000000000000001 rounds to 42.0 as doubles.
    for (token <- Vector("9007199254740991.5", "42.000000000000000001"))
      assertRefused(fromText(token), SeedPath, token)
  }

  test("parser: the exact value of a number token decides, not its double") {
    def num(v: String) = HoconDocumentParser.parse("n.conf", s"x = $v").toOption.get("x").num
    assertEquals(num("9007199254740992.0"), 9007199254740992.0)
    assertEquals(num("9007199254740993.0"), Double.PositiveInfinity)
    assertEquals(num("-9.007199254740993e15"), Double.PositiveInfinity)
    assertEquals(num("9007199254740991.5"), Double.PositiveInfinity)
    // ordinary decimals are unchanged: not whole, or exactly representable
    assertEquals(num("0.93"), 0.93)
    assertEquals(num("0.1"), 0.1)
    assertEquals(num("1.5"), 1.5)
    assertEquals(num("2.0"), 2.0)
    assertEquals(num("1e2"), 100.0)
    assertEquals(num("-0.35"), -0.35)
  }

  test("parser: a long whole-valued token is compared exactly and quickly") {
    def num(v: String) = HoconDocumentParser.parse("n.conf", s"x = $v").toOption.get("x").num
    val started = System.nanoTime()
    assertEquals(num("1." + "0" * 500000), 1.0)
    assertEquals(num("1." + "0" * 500000 + "1"), Double.PositiveInfinity)
    val seconds = (System.nanoTime() - started) / 1e9
    assert(seconds < 10.0, s"took $seconds s")
  }

  test("ordinary decimal fields still resolve from a HOCON document") {
    val doc = sampleJson.replace("\"acceptThreshold\": 0.93", "\"acceptThreshold\": 0.930")
    assertNotEquals(doc, sampleJson)
    val c = okAll(
      ConfigLoader.load(Vector(ConfigDocument("a.conf", doc)), HoconDocumentParser, Map.empty)
    )
    assertEquals(c.entityResolution.acceptThreshold, 0.93)
  }

  // ---- document number already rounded by the caller's JSON library (documented limit) --------

  test("document number tree: a whole double within +/- 2^53 is accepted; beyond is refused") {
    assertEquals(
      okAll(fromTree(withSeed(ujson.Num(9007199254740992.0)))).bridge.randomSeed,
      9007199254740992L
    )
    assertEquals(
      okAll(fromTree(withSeed(ujson.Num(-9007199254740992.0)))).bridge.randomSeed,
      -9007199254740992L
    )
    // 2^53 + 2 is the next double: refused
    assertRefused(fromTree(withSeed(ujson.Num(9007199254740994.0))), SeedPath, "9007199254740994")
    assertRefused(
      fromTree(withSeed(ujson.Num(-9007199254740994.0))),
      SeedPath,
      "9007199254740994"
    )
  }
}
