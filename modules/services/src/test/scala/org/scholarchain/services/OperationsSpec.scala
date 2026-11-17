package org.scholarchain.services

import java.util.concurrent.{CountDownLatch, TimeUnit}

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.ports.FixtureLoader

/** `/healthz`, `/readyz` and `/metrics`. */
class OperationsSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  /** Every configuration value a probe must never show. */
  private def configValues: Vector[String] = {
    val c = config
    Vector(
      c.application.awsAccountId,
      c.storage.rawBucket,
      c.storage.ragBucket,
      c.neptune.endpoint,
      c.s3Vectors.vectorBucket,
      c.dynamoDb.get.querySession,
      "scholarchain-local-query-job",
      "scholarchain/dev/api-token"
    )
  }

  test(
    "health and readiness distinction: live while loading, ready only once the runtime data is loaded"
  ) {
    val release = new CountDownLatch(1)
    val log = new CapturingLog
    val in = RuntimeInputs(
      config,
      settings,
      tokens,
      log = log,
      loadInBackground = true,
      loadFixtures = (kv, names) => {
        release.await(30, TimeUnit.SECONDS); FixtureLoader.load(kv, names)
      }
    )
    val s = TestKit.start(in, log)
    try {
      val health = s.get("/healthz", token = None)
      assertEquals(health.status, 200)
      assertEquals(health.body, """{"status":"UP"}""")
      val notReady = s.get("/readyz", token = None)
      assertEquals(notReady.status, 503, notReady.body)
      assertEquals(notReady.json("status").str, "NOT_READY")
      assert(
        notReady.json("checks").arr.exists(c => c("name").str == "runtime-data" && !c("ok").bool)
      )
      // the API refuses work until ready, with the typed error
      assertErrorShape(s.query(BryantMetrics), 503, "NOT_READY")
      assertEquals(s.query(BryantMetrics).header("retry-after"), Some("5"))
      release.countDown()
      val end = System.nanoTime() + 20000000000L
      var ready = s.get("/readyz", token = None)
      while (ready.status != 200 && System.nanoTime() < end) {
        Thread.sleep(20); ready = s.get("/readyz", token = None)
      }
      assertEquals(ready.status, 200, ready.body)
      assertEquals(
        ready.body,
        """{"status":"READY","checks":[{"name":"runtime-data","ok":true,"required":true},{"name":"token-source","ok":true,"required":true},{"name":"workers","ok":true,"required":true},{"name":"store-capacity","ok":true,"required":true},{"name":"breaker-graph","ok":true,"required":true},{"name":"breaker-key-value","ok":true,"required":true},{"name":"breaker-semantic","ok":true,"required":false},{"name":"breaker-model","ok":true,"required":false}]}"""
      )
      assertEquals(s.query(BryantMetrics).status, 200)
    } finally { release.countDown(); s.close() }
  }

  test("a fixture that fails verification keeps the service live but not ready") {
    val log = new CapturingLog
    val s = TestKit.start(
      RuntimeInputs(
        config,
        settings,
        tokens,
        log = log,
        loadFixtures = (_, _) => Left("fixture x: sha256 differs from the pinned value")
      ),
      log
    )
    try {
      assertEquals(s.get("/healthz", token = None).status, 200)
      val nr = s.get("/readyz", token = None, headers = Vector("X-Request-Id" -> "probe-1"))
      assertEquals(nr.status, 503)
      // finding 11: a 503 probe body carries the trace and request IDs like every error body
      assertEquals(nr.json("traceId").str, nr.header("x-trace-id").get, nr.body)
      assert(nr.json("traceId").str.matches("^trace-[0-9a-f]{32}$"))
      assertEquals(nr.json("requestId").str, "probe-1")
      assertErrorShape(s.get(s"/v1/graph/nodes/$Bryant"), 503, "NOT_READY")
      assert(log.all.exists(_.contains("fixture_load_failed")))
    } finally s.close()
  }

  test("health checks do not expose secrets or configuration values, and need no token") {
    val s = running()
    try {
      Vector("/healthz", "/readyz").foreach { p =>
        val r = s.get(p, token = None)
        assertEquals(r.status, 200, r.body)
        configValues.foreach(v => assert(!r.body.contains(v), s"$p shows $v"))
        assert(!r.body.contains(AliceToken))
        Vector("token", "secret", "password", "arn:").foreach(w =>
          assert(!r.body.toLowerCase.contains(w + "\""), r.body)
        )
      }
      // a token sent to an open probe is ignored, never echoed
      assert(!s.get("/healthz", token = Some(AliceToken)).body.contains(AliceToken))
    } finally s.close()
  }

  test("metrics: authenticated, counters by route ID and status only, no IDs or config values") {
    val s = running()
    try {
      val a = s.query(BryantMetrics).json
      s.get(s"/v1/jobs/job-${a("queryId").str.drop(4)}")
      s.get("/v1/evidence/ev-graph-path-00000000000000000000000000000000")
      val m = s.get("/metrics")
      assertEquals(m.status, 200)
      assert(m.header("content-type").exists(_.startsWith("text/plain; version=0.0.4")))
      val body = m.body
      assert(
        body.contains("""scholarchain_http_requests_total{route="query.v1",status="200"} 1"""),
        body
      )
      assert(
        body.contains(
          """scholarchain_http_requests_total{route="evidence.get.v1",status="404"} 1"""
        ),
        body
      )
      assert(body.contains("scholarchain_workflow_capacity"))
      assert(body.contains("""scholarchain_store_items{table="QueryJob"} 1"""), body)
      assert(!body.contains(a("queryId").str) && !body.contains("orcid:"))
      configValues.foreach(v => assert(!body.contains(v), s"metrics show $v"))
    } finally s.close()
  }
}
