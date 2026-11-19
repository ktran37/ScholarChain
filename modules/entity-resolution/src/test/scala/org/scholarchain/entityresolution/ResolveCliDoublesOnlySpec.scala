package org.scholarchain.entityresolution

import java.nio.file.Files

import org.scholarchain.entityresolution.adjudicate.*
import org.scholarchain.entityresolution.run.ResolveCli

/** P13B-ER1-REPAIR-01 item 2 (review round 9, finding P13B-R9-03): the `ResolveCli` adjudicator
  * path is not firewalled (a plain `BoundedAdjudicator`, default input the gold review queue), so
  * it must accept test doubles only. This spec pins that `Doubles.byName` accepts exactly
  * `Doubles.Names` (`none` and two local doubles) and refuses every other name, including every
  * real provider name in any spelling, and that the CLI refuses such a name as a usage error before
  * it reads or writes anything. No model, network or file outside a temporary directory is used.
  */
class ResolveCliDoublesOnlySpec extends munit.FunSuite {

  test("Doubles.Names is exactly none and the two local test doubles") {
    assertEquals(Doubles.Names, Vector("none", "double:abstain", "double:threshold"))
  }

  test("every accepted name builds nothing or a local TEST_DOUBLE, never a provider") {
    Doubles.Names.foreach { n =>
      Doubles.byName(n) match {
        case Left(e)        => fail(s"$n was refused: $e")
        case Right(None)    => assertEquals(n, "none")
        case Right(Some(a)) =>
          assert(
            a.isInstanceOf[AbstainDouble] || a.isInstanceOf[ThresholdDouble],
            s"$n built ${a.getClass.getName}"
          )
          assert(a.describe.startsWith("TEST_DOUBLE:"), a.describe)
      }
    }
  }

  /** Real provider names and spellings a caller might try, plus near-misses of the double names. */
  private val providerish: Vector[String] = {
    val vendors = Vector(
      "anthropic",
      "bedrock",
      "claude",
      "claude-sonnet",
      "claude-haiku",
      "openai",
      "gpt-4o",
      "voyage",
      "vertex",
      "ollama",
      "model",
      "real",
      "live",
      "default",
      "llm"
    )
    val forms = vendors.flatMap(v =>
      Vector(
        v,
        v.toUpperCase,
        s"provider:$v",
        s"double:$v",
        s"$v:double:abstain",
        s"anthropic:$v",
        s"bedrock:$v",
        s"https://$v.example/v1"
      )
    )
    val nearMisses = Doubles.Names.flatMap(n =>
      Vector(n.toUpperCase, " " + n, n + " ", n + "\n", n + ":x", n + "!", "x" + n) ++
        Vector(n.capitalize).filterNot(_ == n)
    )
    val otherDoubles = Vector(
      "double:",
      "double:scripted",
      "double:slow",
      "double:injection-echo",
      "double",
      "provider:",
      "provider",
      "",
      " ",
      "null"
    )
    (forms ++ nearMisses ++ otherDoubles).distinct.filterNot(Doubles.Names.contains)
  }

  test("Doubles.byName refuses every name that is not in Doubles.Names") {
    assert(providerish.size > 100, providerish.size.toString)
    val accepted = providerish.filter(n => Doubles.byName(n).isRight)
    assertEquals(accepted, Vector.empty[String])
    // the refusal of a real provider name says that no provider is available
    assert(
      Doubles.byName("provider:anthropic").left.exists(_.contains("real model providers")),
      Doubles.byName("provider:anthropic").toString
    )
  }

  test("ResolveCli states the doubles-only scope and refuses a provider name before any I/O") {
    val s = ResolveCli.AdjudicatorScope
    assert(s.contains("test doubles only"), s)
    assert(s.contains("BoundedAdjudicator.firewalled"), s)
    assert(s.contains("not firewalled"), s)
    Doubles.Names.foreach(n => assert(s.contains(n), s"$n is not named in the scope text"))
    val msg = ResolveCli.adjudicatorUsageError("x")
    assert(msg.startsWith("usage error: x. "), msg)
    assert(msg.endsWith(s), msg)
    val tmp = Files.createTempDirectory("er-cli-doubles-only")
    for {
      name <- Vector("provider:anthropic", "anthropic", "bedrock", "claude", "double:scripted")
      extra <- Vector(Vector.empty[String], Vector("--llm-policy-override"))
    } {
      val out = tmp.resolve("out-" + Integer.toHexString(name.hashCode))
      val args = Array("--adjudicator", name, "--out-dir", out.toString) ++ extra
      assertEquals(ResolveCli.exec(args), 2, name)
      assert(!Files.exists(out), s"$name: the CLI wrote output")
    }
  }
}
