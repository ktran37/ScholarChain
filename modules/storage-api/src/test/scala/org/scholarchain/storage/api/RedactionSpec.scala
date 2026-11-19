package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.storage.api.memory.InMemorySecretReader

/** P13B-B4 secret hygiene (work order change 5): a read value and every read failure print, log and
  * serialize without the value. The value used here is a synthetic test marker, not a credential.
  */
class RedactionSpec extends FunSuite {

  private val marker = "TEST-MARKER-7f3a9c-not-a-real-value"

  private def printed(x: Any): Vector[String] = Vector(
    x.toString,
    s"$x",
    String.valueOf(x),
    Vector(x).toString,
    Some(x).toString,
    Right(x).toString,
    Map("k" -> x).toString,
    (x, 1).toString
  )

  private def assertHidden(x: Any): Unit =
    printed(x).foreach(p => assert(!p.contains(marker), s"printed the value: $p"))

  test("a Redacted value prints as Redacted(<redacted>) in every common form") {
    val r = Redacted.of(marker).get
    assertHidden(r)
    assertEquals(r.toString, "Redacted(<redacted>)")
    assertEquals(r.reveal, marker, "only the explicit accessor gives the text")
    assertEquals(r.length, marker.length)
  }

  test("a Redacted value is written to JSON as <redacted>, alone and inside a collection") {
    val r = Redacted.of(marker).get
    assertEquals(ScholarPickler.write(r), "\"<redacted>\"")
    val nested = ScholarPickler.write(Vector(r, r))
    assert(!nested.contains(marker), nested)
    assertEquals(nested, "[\"<redacted>\",\"<redacted>\"]")
  }

  test("equality compares the value; the hash code is a constant that reveals nothing") {
    val a = Redacted.of(marker).get
    assertEquals(a, Redacted.of(marker).get)
    assertNotEquals(a, Redacted.of(marker + "x").get)
    assertEquals(a.hashCode, Redacted.of("other").get.hashCode)
    assert(!a.equals(marker), "a Redacted never equals the plain text")
  }

  test("an empty or null value is not a secret value") {
    assertEquals(Redacted.of(""), None)
    assertEquals(Redacted.of(null), None)
  }

  test("a successful in-memory read prints without the value") {
    val reader = new InMemorySecretReader(Map("scholarchain/api-token" -> marker))
    val got = reader.read("scholarchain/api-token")
    assertHidden(got)
    assertHidden(reader)
    assertEquals(got.map(_.reveal), Right(marker))
    assertEquals(reader.reads("scholarchain/api-token"), 1)
  }

  test("every read failure prints without the value and without the ID") {
    val id = "arn:aws:secretsmanager:us-east-1:000000000000:secret:scholarchain/token-AbCdEf"
    val reader = new InMemorySecretReader(Map(id -> marker), denied = Set("denied"))
    val failures: Vector[SecretError] = Vector(
      reader.read("missing").swap.toOption.get,
      reader.read("denied").swap.toOption.get,
      reader.read("").swap.toOption.get,
      SecretError.Throttled("ThrottlingException"),
      SecretError.Failed("InternalServiceError", retryable = true)
    )
    failures.foreach { e =>
      assertHidden(e)
      assert(!e.message.contains(marker) && !e.message.contains(id), e.message)
    }
    assertEquals(failures.map(_.retryable), Vector(false, false, false, true, true))
    assertEquals(failures(0), SecretError.NotFound)
    assertEquals(failures(1), SecretError.AccessDenied("AccessDeniedException"))
  }

  test("an injected failure is returned once, then the value is read") {
    val reader = new InMemorySecretReader(Map("s" -> marker))
    reader.failNext(SecretError.Throttled("ThrottlingException"), 1)
    assertEquals(reader.read("s").left.map(_.retryable), Left(true))
    assertEquals(reader.read("s").map(_.reveal), Right(marker))
  }

  test("an empty stored value is refused, never returned") {
    val reader = new InMemorySecretReader(Map("s" -> ""))
    assertEquals(reader.read("s"), Left(SecretError.Failed("EmptySecretString", false)))
  }
}
