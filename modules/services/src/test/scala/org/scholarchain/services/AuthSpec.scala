package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import munit.FunSuite

import org.scholarchain.core.config.SecretsConfig
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.auth.*

/** Bearer authentication and scope authorization (human decision D2). */
class AuthSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  test(
    "unauthorized request: missing, malformed and wrong tokens are 401 with a trace ID, never echoed"
  ) {
    val s = running()
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val missing = s.post("/v1/query", body, token = None)
      assertErrorShape(missing, 401, "UNAUTHENTICATED")
      assertEquals(missing.header("www-authenticate"), Some("Bearer realm=\"scholarchain\""))
      val wrong = s.post("/v1/query", body, token = Some(WrongToken))
      assertErrorShape(wrong, 401, "UNAUTHENTICATED")
      assert(wrong.header("www-authenticate").exists(_.contains("invalid_token")))
      assert(!wrong.body.contains(WrongToken) && !wrong.headers.toString.contains(WrongToken))
      // the same message for a missing and a wrong token: nothing tells them apart
      assertEquals(missing.json("message"), wrong.json("message"))
      val basic = s.send(
        "POST",
        "/v1/query",
        None,
        Some("{}".getBytes),
        Vector("Authorization" -> "Basic YWxpY2U6eA==")
      )
      assertErrorShape(basic, 401, "UNAUTHENTICATED")
      val twice = s.send(
        "GET",
        "/v1/evidence/ev-graph-path-00000000000000000000000000000000",
        None,
        None,
        Vector("Authorization" -> s"Bearer $AliceToken", "Authorization" -> s"Bearer $AliceToken")
      )
      assertErrorShape(twice, 401, "UNAUTHENTICATED")
      // every /v1 route is protected
      Vector(
        "/v1/jobs/job-00000000000000",
        "/v1/jobs/job-00000000000000/result",
        "/v1/queries/qry-1234567890123abcd/evidence",
        "/v1/evidence/ev-graph-path-00000000000000000000000000000000",
        s"/v1/graph/nodes/${Bryant}",
        s"/v1/graph/nodes/${Bryant}/neighbors",
        "/v1/explain/qry-1234567890123abcd",
        "/metrics"
      ).foreach(p => assertErrorShape(s.get(p, token = None), 401, "UNAUTHENTICATED"))
      // nothing was written for a refused request
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 0)
    } finally s.close()
  }

  test("authorization: a token without the route's scope is 403; another caller's job is 404") {
    val s = running()
    try {
      val q = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ReaderToken))
      assertErrorShape(q, 403, "FORBIDDEN")
      val ok = s.query(BryantMetrics)
      val queryId = ok.json("queryId").str
      assertErrorShape(s.get(s"/v1/explain/$queryId", token = Some(ReaderToken)), 403, "FORBIDDEN")
      assertErrorShape(s.get("/metrics", token = Some(ReaderToken)), 403, "FORBIDDEN")
      // the reader may read graph and evidence routes
      assertEquals(s.get(s"/v1/graph/nodes/$Bryant", token = Some(ReaderToken)).status, 200)
      // a job belongs to its caller only
      val jobId = "job-" + queryId.drop(4)
      assertErrorShape(s.get(s"/v1/jobs/$jobId", token = Some(BobToken)), 404, "JOB_NOT_FOUND")
      assertErrorShape(
        s.get(s"/v1/explain/$queryId", token = Some(BobToken)),
        404,
        "QUERY_NOT_FOUND"
      )
      assertEquals(s.get(s"/v1/jobs/$jobId").status, 200)
    } finally s.close()
  }

  test("no token, digest or Authorization header in responses or logs") {
    val s = running()
    try {
      s.query(BryantMetrics)
      s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(WrongToken))
      s.get("/healthz"); s.get("/readyz"); s.get("/metrics")
      val digests = Vector(AliceToken, WrongToken).map(t =>
        Credential.digestOf(t).map(b => f"${b & 0xff}%02x").mkString
      )
      val logs = s.log.all.mkString("\n")
      assert(logs.contains("\"route\":\"query.v1\""), logs)
      Vector(AliceToken, WrongToken, "Bearer", "authorization", "Authorization").foreach(x =>
        assert(!logs.contains(x), s"log holds $x")
      )
      digests.foreach(d => assert(!logs.contains(d)))
      assert(!s.get("/metrics").body.contains(AliceToken))
    } finally s.close()
  }

  test("constant-time comparison: every credential digest is compared, match or not") {
    val auth = new Authenticator(tokens)
    assert(auth.authenticate(Some(s"Bearer $AliceToken"), 1).isRight)
    assertEquals(auth.authenticate(Some(s"Bearer $BobToken"), 1).map(_.name), Right("bob"))
    assert(
      auth.authenticate(Some(s"bearer $AliceToken"), 1).isRight,
      "the scheme is case-insensitive"
    )
    assert(auth.authenticate(Some(s"Bearer ${AliceToken}x"), 1).isLeft)
    assert(auth.authenticate(Some("Bearer "), 1).isLeft)
    assert(auth.authenticate(Some("Bearer a b"), 1).isLeft)
    assert(auth.authenticate(Some("Bearer " + "a" * 5000), 1).isLeft)
    // the source code compares with MessageDigest.isEqual over fixed-length SHA-256 digests
    val src = new String(
      Files.readAllBytes(moduleFile("src/main/scala/org/scholarchain/services/auth/Auth.scala")),
      StandardCharsets.UTF_8
    )
    assert(src.contains("MessageDigest.isEqual(digest, presented)"))
    assert(src.contains("credentials.foreach"), "every credential is visited")
    assert(
      !src.contains("token == ") && !src.contains(".equals(token"),
      "no plain token comparison"
    )
    // a credential's text form never shows the digest
    val digest = Credential.digestOf(AliceToken).map(b => f"${b & 0xff}%02x").mkString
    assertEquals(credentials.head.toString, "Credential(alice, <redacted>)")
    assert(!credentials.head.toString.contains(digest))
  }

  test("configured tokens are validated; the credential keeps no token") {
    assert(Credential.of(Principal("alice", Scope.All), "short").isLeft)
    assert(Credential.of(Principal("alice", Scope.All), "has space " + "x" * 40).isLeft)
    assert(Credential.of(Principal("bad name", Scope.All), AliceToken).isLeft)
    assert(Credential.of(Principal("alice", Set.empty), AliceToken).isLeft)
    val c = Credential.of(Principal("alice", Scope.All), AliceToken).toOption.get
    assert(!c.toString.contains(AliceToken))
    assert(
      c.getClass.getDeclaredFields.forall(_.getType != classOf[String]),
      "no String field holds the token"
    )
  }

  test("the approved local placeholder never authenticates; a local token file does") {
    val example = moduleFile("local/api-token.example")
    assert(Files.isRegularFile(example))
    val text = new String(Files.readAllBytes(example), StandardCharsets.UTF_8)
    val tokenLines =
      text.linesIterator.map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#")).toVector
    assertEquals(tokenLines, Vector("REPLACE_WITH_A_LOCAL_RANDOM_TOKEN"), "placeholder text only")
    val refused = new LocalFileTokenSource(example).load()
    assert(refused.isLeft && refused.left.toOption.get.contains("placeholder"), refused.toString)
    assert(!refused.left.toOption.get.contains(example.toString), "no path in the error")
    val tmp = Files.createTempFile("services-token-test", ".txt")
    try {
      Files.writeString(tmp, "# test-only fixture token\n" + AliceToken + "\n")
      val loaded = new LocalFileTokenSource(tmp).load()
      assertEquals(loaded.map(_.map(_.principal.name)), Right(Vector("local-developer")))
      Files.writeString(tmp, AliceToken + "\n" + BobToken + "\n")
      assert(new LocalFileTokenSource(tmp).load().isLeft, "exactly one token line")
    } finally Files.deleteIfExists(tmp)
    assert(new LocalFileTokenSource(moduleFile("local/does-not-exist")).load().isLeft)
  }

  test(
    "deployed mode: no secrets.apiTokenSecretId refuses startup; with it, auth is unavailable (503), not ready"
  ) {
    val c = config
    assertEquals(c.secrets.apiTokenSecretId, None)
    val refused = Startup.tokenSource(Startup.Mode.deployed, c, Map.empty)
    assert(
      refused.left.exists(_.contains("refusing to start the authenticated /v1 routes")),
      refused.toString
    )
    val withRef =
      c.copy(secrets = SecretsConfig(apiTokenSecretId = Some("scholarchain/dev/api-token")))
    // P13B-B6: the deployed source reads through the storage secret reader; without one it is
    // refused, and with one whose secret does not exist it stays unavailable (fail closed)
    assert(Startup.tokenSource(Startup.Mode.deployed, withRef, Map.empty).isLeft)
    val empty = new org.scholarchain.storage.api.memory.InMemorySecretReader(Map.empty)
    val src =
      Startup.tokenSource(Startup.Mode.deployed, withRef, Map.empty, Some(empty)).toOption.get
    assertEquals(src.kind, "secrets-manager")
    assert(!src.toString.contains("scholarchain/dev/api-token"))
    val s = running(tokenSource = src)
    try {
      val r = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics))
      assertErrorShape(r, 503, "AUTH_UNAVAILABLE")
      assertEquals(r.header("retry-after"), Some("30"))
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 503)
      assert(ready.json("checks").arr.exists(c => c("name").str == "token-source" && !c("ok").bool))
      assert(!ready.body.contains("scholarchain/dev/api-token"))
      assertEquals(s.get("/healthz", token = None).status, 200)
    } finally s.close()
    // local mode without a token file is refused too
    assert(Startup.tokenSource(Startup.Mode.local, c, Map.empty).isLeft)
    assert(Startup.mode(Map.empty) == Right(Startup.Mode.deployed), "the default mode fails closed")
    assert(Startup.mode(Map("SCHOLARCHAIN_SERVICES_MODE" -> "debug")).isLeft)
  }
}
