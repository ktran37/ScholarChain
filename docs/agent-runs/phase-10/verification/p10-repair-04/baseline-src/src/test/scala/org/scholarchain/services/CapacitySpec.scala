package org.scholarchain.services

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.time.{Duration, Instant}
import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.{Downstream, ServiceSettings}
import org.scholarchain.services.auth.Authenticator
import org.scholarchain.services.http.*
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, Tables}

/** P10-repair-01: probes never starve behind API requests and synchronous waits are bounded
  * (finding 5); the in-memory store emulates TTL deletion and has a capacity cap (finding 6).
  */
class CapacitySpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private def names: TableNames =
    TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get

  private val client =
    HttpClient
      .newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .connectTimeout(Duration.ofSeconds(5))
      .build()

  private def get(port: Int, path: String, timeoutMs: Long): (Int, String) = {
    val r = client.send(
      HttpRequest
        .newBuilder(URI.create(s"http://127.0.0.1:$port$path"))
        .timeout(Duration.ofMillis(timeoutMs))
        .GET()
        .build(),
      HttpResponse.BodyHandlers.ofString()
    )
    (r.statusCode, r.body)
  }

  test(
    "finding 5: with every HTTP worker busy and the queue full, probes answer at once and API requests get 503 SERVER_BUSY"
  ) {
    val release = new CountDownLatch(1)
    val inSlow = new AtomicInteger(0)
    val routes = Vector(
      Route(
        "GET",
        Route.pattern("/slow"),
        "slow",
        None,
        (_, _) => {
          inSlow.incrementAndGet(); release.await(60, TimeUnit.SECONDS)
          Right(ApiResponse.json(200, ujson.Obj("ok" -> true)))
        }
      ),
      Route(
        "GET",
        Route.pattern("/healthz"),
        "healthz",
        None,
        (_, _) => Right(ApiResponse.json(200, ujson.Obj("status" -> "UP")))
      )
    )
    val observer = new RequestObserver {
      def finished(
          m: String,
          r: String,
          s: Int,
          ms: Long,
          q: String,
          t: String,
          p: Option[String],
          e: Option[String]
      ): Unit = ()
    }
    val host = new HttpHost(
      new Router(routes, new Authenticator(tokens)),
      observer,
      "127.0.0.1",
      0,
      threads = 2,
      maxBodyBytes = 65536,
      queue = 2,
      frontThreads = 2
    ).start()
    val ex = Executors.newFixedThreadPool(4)
    try {
      val port = host.boundPort
      val held = (1 to 4).map(_ =>
        ex.submit(new Callable[(Int, String)] { def call() = get(port, "/slow", 60000) })
      )
      assert(waitFor(10000)(host.workActive == 2 && host.workQueued == 2))
      assertEquals(inSlow.get, 2)
      val t0 = System.nanoTime()
      val (busy, busyBody) = get(port, "/slow", 3000)
      assertEquals(busy, 503, busyBody)
      assertEquals(ujson.read(busyBody)("error").str, "SERVER_BUSY")
      assert(ujson.read(busyBody)("traceId").str.startsWith("trace-"))
      val (health, _) = get(port, "/healthz", 3000)
      assertEquals(health, 200)
      assert((System.nanoTime() - t0) / 1000000L < 3000)
      release.countDown()
      held.foreach(h => assertEquals(h.get(30, TimeUnit.SECONDS)._1, 200))
    } finally { release.countDown(); ex.shutdownNow(); host.stop() }
  }

  test(
    "finding 5: concurrent synchronous waits are bounded below the HTTP thread count; the extra one is 429 and writes nothing"
  ) {
    val gate = new CountDownLatch(1)
    val blocking = (x: GraphQuery) =>
      new GraphQuery {
        def run(q: ParameterizedQuery) = { gate.await(30, TimeUnit.SECONDS); x.run(q) }
      }
    val s = running(
      adjust =
        _.copy(httpThreads = 4, maxSyncWaits = 1, syncDeadlineMs = 30000, asyncDeadlineMs = 30000),
      wrapGraph = blocking
    )
    val ex = Executors.newSingleThreadExecutor()
    try {
      val first = ex.submit(new Callable[Resp] { def call() = s.query(BryantMetrics) })
      assert(waitFor(10000)(s.rt.services.queries.syncWaitsInUse == 1))
      val jobsBefore = s.rt.store.size("scholarchain-local-query-job")
      val second = s.query(BryantCoauthors)
      assertErrorShape(second, 429, "QUEUE_FULL")
      assert(second.json("message").str.contains("synchronous"), second.body)
      assertEquals(second.header("retry-after"), Some("2"))
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), jobsBefore)
      // asynchronous queries, job reads and probes are still served
      val ack = s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      assertEquals(s.get(s"/v1/jobs/${ack.json("jobId").str}").status, 200)
      assertEquals(s.get("/healthz", token = None).status, 200)
      gate.countDown()
      assertEquals(first.get(60, TimeUnit.SECONDS).status, 200)
      assertEquals(s.query(BryantMetrics).status, 200, "the permit came back")
    } finally { gate.countDown(); ex.shutdownNow(); s.close() }
  }

  test("finding 5: settings keep a synchronous wait from taking every HTTP worker") {
    val base = ServiceSettings(1000, 1000, 1, 0)
    assert(base.problems.isEmpty, base.problems.toString)
    assert(base.maxSyncWaits < base.httpThreads)
    assert(base.copy(maxSyncWaits = base.httpThreads).problems.exists(_.contains("maxSyncWaits")))
  }

  test(
    "finding 6: TTL deletion is emulated for expiresAt <= now, by a sweep at most every 60 s of store time; tables without TTL are kept"
  ) {
    var now = Instant.parse("2026-11-15T12:00:00Z")
    val kv = new MemoryKeyValueStore(names, () => now, sweepIntervalMs = 60000)
    val jobT = names.of(Tables.QueryJob).toOption.get
    val bundleT = names.of(Tables.EvidenceBundle).toOption.get
    def job(id: String, exp: Option[Long]) =
      Item(Map("jobId" -> AttributeValue.S(id)) ++ exp.map("expiresAt" -> AttributeValue.num(_)))
    val nowS = now.getEpochSecond
    assert(kv.put(jobT, job("job-00000001", Some(nowS + 10)), PutCondition.IfAbsent).isRight)
    assert(kv.put(jobT, job("job-00000002", None), PutCondition.IfAbsent).isRight)
    assert(kv.put(jobT, job("job-00000003", Some(nowS + 100)), PutCondition.IfAbsent).isRight)
    val bundle =
      Item(Map("bundleId" -> AttributeValue.S("eb-1"), "expiresAt" -> AttributeValue.num(nowS)))
    assert(kv.put(bundleT, bundle, PutCondition.IfAbsent).isRight)
    now = now.plusSeconds(10) // expiresAt == now: expired
    // not swept yet: an expired item is still returned (the reader filters, as with DynamoDB)
    assertEquals(kv.size(jobT), 3)
    now = now.plusSeconds(60)
    assert(kv.put(jobT, job("job-00000004", None), PutCondition.IfAbsent).isRight) // sweeps
    assertEquals(
      kv.items(jobT).flatMap(_.string("jobId")).toSet,
      Set("job-00000002", "job-00000003", "job-00000004")
    )
    assertEquals(
      kv.size(bundleT),
      1,
      "EvidenceBundle has no TTL attribute: swept only under a local retention rule (none here)"
    )
    assertEquals(kv.purged, 1L)
    assertEquals(kv.sweep(), 0)
  }

  test(
    "finding 6: a capacity cap refuses writes with a typed limit (503 CAPACITY_EXCEEDED); a sweep frees room"
  ) {
    var now = Instant.parse("2026-11-15T12:00:00Z")
    val kv = new MemoryKeyValueStore(names, () => now, maxItems = 2, sweepIntervalMs = 3600000)
    val jobT = names.of(Tables.QueryJob).toOption.get
    def job(id: String, exp: Long) =
      Item(
        Map(
          "jobId" -> AttributeValue.S(id),
          "expiresAt" -> AttributeValue.num(exp),
          "version" -> AttributeValue.num(1)
        )
      )
    val nowS = now.getEpochSecond
    assert(kv.put(jobT, job("job-00000001", nowS + 5), PutCondition.IfAbsent).isRight)
    assert(kv.put(jobT, job("job-00000002", nowS + 500), PutCondition.IfAbsent).isRight)
    val full = kv.put(jobT, job("job-00000003", nowS + 500), PutCondition.IfAbsent)
    assertEquals(full, Left(StorageError.LimitExceeded(MemoryKeyValueStore.CapacityLimit, jobT)))
    assertEquals(kv.totalItems, 2)
    // replacing an existing item adds no item
    val v2 = Item(job("job-00000002", nowS + 500).attributes + ("version" -> AttributeValue.num(2)))
    assert(kv.put(jobT, v2, PutCondition.IfVersion("version", 1)).isRight)
    // once one item has expired, the sweep before the refusal frees room
    now = now.plusSeconds(6)
    assert(kv.put(jobT, job("job-00000003", nowS + 500), PutCondition.IfAbsent).isRight)
    assertEquals(kv.totalItems, 2)
    // bytes are capped too
    val tiny = new MemoryKeyValueStore(names, () => now, maxBytes = 10)
    assert(tiny.put(jobT, job("job-00000009", nowS + 500), PutCondition.IfAbsent).isLeft)
    // the typed REST error
    assertEquals(Downstream.CapacityLimit, MemoryKeyValueStore.CapacityLimit)
    val e = Downstream.error(full.left.toOption.get, "the job store")
    assertEquals((e.code, e.status, e.retryable), (ErrorCode.CAPACITY_EXCEEDED, 503, true))
  }

  test("finding 6: a full store answers POST /v1/query with 503 CAPACITY_EXCEEDED") {
    val probe = new MemoryKeyValueStore(names)
    FixtureLoader.load(probe, names).fold(e => fail(e), identity)
    val s = running(adjust = _.copy(storeMaxItems = probe.totalItems))
    try {
      assertEquals(s.rt.store.totalItems, probe.totalItems)
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 503, "CAPACITY_EXCEEDED")
      assertEquals(r.header("retry-after"), Some("30"))
      assertEquals(s.get("/healthz", token = None).status, 200)
    } finally s.close()
  }
}
