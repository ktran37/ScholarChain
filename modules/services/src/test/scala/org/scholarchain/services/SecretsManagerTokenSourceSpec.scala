package org.scholarchain.services

import java.util.concurrent.atomic.AtomicLong

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.auth.*
import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

/** P13B-B6 item 1: the real `SecretsManagerTokenSource` over the storage `SecretReader` port, with
  * a scripted in-test reader (no SDK, no network).
  */
class SecretsManagerTokenSourceSpec extends FunSuite {

  private val Id = "scholarchain/test/api-token-ref"
  private val TokenA = "test-token-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa01"
  private val TokenB = "test-token-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb02"

  /** Answers with the next scripted result (the last one repeats); counts reads by ID. */
  final class Scripted(var answers: Vector[Either[SecretError, String]]) extends SecretReader {
    val reads = new AtomicLong(0)
    @volatile var ids: Vector[String] = Vector.empty
    def read(secretId: String): Either[SecretError, Redacted] = synchronized {
      reads.incrementAndGet(); ids :+= secretId
      val a = answers.head
      if (answers.size > 1) answers = answers.tail
      a.map(v => Redacted.of(v).get)
    }
  }

  final class Clock {
    val t = new AtomicLong(1000L); def advance(s: Long): Unit = { t.addAndGet(s * 1000000000L); () }
  }

  private def source(r: SecretReader, c: Clock) =
    new SecretsManagerTokenSource(
      Id,
      r,
      refreshSeconds = 300,
      retrySeconds = 15,
      maxStaleSeconds = 900,
      nanoTime = () => c.t.get,
      checkEveryMillis = 50
    )

  private def auth(src: TokenSource, token: String) = {
    val a = new Authenticator(src)
    try a.authenticate(Some("Bearer " + token), 1)
    finally a.close()
  }

  private def texts(src: SecretsManagerTokenSource): Vector[String] =
    Vector(
      src.toString,
      src.kind
    ) ++ src.cached.left.toOption ++ src.cached.toOption.toVector.flatten.map(_.toString)

  private def clean(all: Vector[String], values: String*): Unit =
    all.foreach(t => values.foreach(v => assert(!t.contains(v), s"leak of a value in: $t")))

  test("success: one read gives one credential for every scope; the value and ID never show") {
    val r = new Scripted(Vector(Right("  " + TokenA + "\n")))
    val src = source(r, new Clock)
    val got = src.load()
    assertEquals(got.map(_.map(_.principal)), Right(Vector(Principal("api-client", Scope.All))))
    assertEquals(r.ids, Vector(Id))
    assert(auth(src, TokenA).isRight)
    assert(auth(src, TokenB).isLeft)
    assert(src.refreshing)
    clean(texts(src), TokenA, Id)
  }

  test("not found and access denied: unavailable at once, fixed reasons, 503 on /v1") {
    for (e <- Vector(SecretError.NotFound, SecretError.AccessDenied("AccessDeniedException"))) {
      val src = source(new Scripted(Vector(Left(e))), new Clock)
      val got = src.load()
      assert(got.left.exists(_.startsWith("the API token secret was not read")), got.toString)
      val a = new Authenticator(src)
      try {
        assert(!a.available)
        val denied = a.authenticate(Some("Bearer " + TokenA), 1)
        assertEquals(denied.left.map(_.code.toString), Left("AUTH_UNAVAILABLE"))
      } finally a.close()
      clean(texts(src), Id, TokenA)
    }
  }

  test("throttled then ok: no tight loop (the retry waits retrySeconds), then available") {
    val r = new Scripted(Vector(Left(SecretError.Throttled("ThrottlingException")), Right(TokenA)))
    val c = new Clock
    val src = source(r, c)
    assert(src.load().isLeft)
    (1 to 5).foreach(_ => src.load())
    assertEquals(r.reads.get, 1L, "no read before the retry interval")
    c.advance(15)
    assert(src.load().isRight)
    assertEquals(r.reads.get, 2L)
  }

  test("refresh: reads again only after refreshSeconds; a rotated token replaces the old one") {
    val r = new Scripted(Vector(Right(TokenA), Right(TokenB)))
    val c = new Clock
    val src = source(r, c)
    src.load(); c.advance(299); src.load()
    assertEquals(r.reads.get, 1L)
    c.advance(1); src.load()
    assertEquals(r.reads.get, 2L)
    assert(auth(src, TokenB).isRight)
    assert(auth(src, TokenA).isLeft, "the rotated-out token no longer authenticates")
  }

  test(
    "a throttled refresh keeps the last good token for at most maxStaleSeconds; not-found drops it"
  ) {
    val c = new Clock
    val r = new Scripted(Vector(Right(TokenA), Left(SecretError.Throttled("ThrottlingException"))))
    val src = source(r, c)
    src.load(); c.advance(300)
    assert(src.load().isRight, "within maxStale: kept")
    c.advance(600)
    assert(src.load().isLeft, "past maxStale: fails closed")
    val r2 = new Scripted(Vector(Right(TokenA), Left(SecretError.NotFound)))
    val src2 = source(r2, c)
    src2.load(); c.advance(300)
    assert(src2.load().isLeft, "a removed secret fails closed at once")
  }

  test("a value that is not a well-formed token is refused, and the reason does not show it") {
    for (bad <- Vector("short", "has space " + TokenA, "{\"token\":\"" + TokenA + "\"}")) {
      val src = source(new Scripted(Vector(Right(bad))), new Clock)
      assertEquals(src.load(), Left(SecretsManagerTokenSource.InvalidValue))
      clean(texts(src), bad, TokenA)
    }
  }

  test("a reader that throws or returns null fails closed") {
    val throwing = new SecretReader { def read(id: String) = throw new RuntimeException(TokenA) }
    val src = source(throwing, new Clock)
    assert(src.load().isLeft)
    clean(texts(src), TokenA)
    val nulls = new SecretReader { def read(id: String) = null }
    assert(source(nulls, new Clock).load().isLeft)
  }

  test("a running service: 503 and not ready until the secret reads, then 200; no log line leaks") {
    val c = new Clock
    val r =
      new Scripted(Vector(Left(SecretError.Throttled("ThrottlingException")), Right(AliceToken)))
    val src = source(r, c)
    val s = running(tokenSource = src)
    try {
      assertErrorShape(s.query(BryantMetrics), 503, "AUTH_UNAVAILABLE")
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 503)
      assert(ready.json("checks").arr.exists(x => x("name").str == "token-source" && !x("ok").bool))
      c.advance(15)
      assert(
        waitFor(15000)(s.get("/readyz", token = None).status == 200),
        "the refresher reads the secret"
      )
      assertEquals(s.query(BryantMetrics).status, 200)
      clean(s.log.all, AliceToken, Id)
      assert(r.reads.get <= 3L, s"bounded reads: ${r.reads.get}")
    } finally s.close()
  }
}
