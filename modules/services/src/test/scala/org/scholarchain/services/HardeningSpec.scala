package org.scholarchain.services

import java.io.OutputStream
import java.net.{InetSocketAddress, Socket, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.time.{Duration, Instant}
import java.util.concurrent.{
  Callable,
  CountDownLatch,
  Executors,
  ScheduledExecutorService,
  TimeUnit
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import munit.FunSuite

import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.runtime.{
  CollaborationWorkflow,
  RagLimits,
  RagPorts,
  RagRequest,
  RagSettings
}
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.Authenticator
import org.scholarchain.services.http.*
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.services.resilience.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, TableNames, Tables}

/** P10-repair-02 (code review round 2): stalled connections never block probes (finding 1), the
  * in-memory store recovers from full and readiness shows it (finding 2), the graph budget without
  * retry on timeout (finding 3), the "new key" message (finding 4), and LOW 5, 7, 8, 9, 10 and
  * items a, b, c of the docs follow-up.
  */
class HardeningSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val JobTable = "scholarchain-local-query-job"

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

  /** GET with a client timeout; `None` when no answer came in time. */
  private def timedGet(port: Int, path: String, timeoutMs: Long): Option[(Int, String, Long)] = {
    val t0 = System.nanoTime()
    try {
      val r = client.send(
        HttpRequest
          .newBuilder(URI.create(s"http://127.0.0.1:$port$path"))
          .timeout(Duration.ofMillis(timeoutMs))
          .GET()
          .build(),
        HttpResponse.BodyHandlers.ofString()
      )
      Some((r.statusCode, r.body, (System.nanoTime() - t0) / 1000000L))
    } catch { case _: java.net.http.HttpTimeoutException => None }
  }

  /** A raw connection that has sent `prefix` and nothing more (it stalls). */
  private def stalled(port: Int, prefix: String): Socket = {
    val so = new Socket()
    so.connect(new InetSocketAddress("127.0.0.1", port), 5000)
    val out = so.getOutputStream
    out.write(prefix.getBytes(StandardCharsets.US_ASCII)); out.flush()
    so
  }

  /** Sends one body byte every 200 ms to each stream (a slowly dribbled body). */
  private def dribble(ex: ScheduledExecutorService, outs: Vector[OutputStream]): Unit = {
    ex.scheduleAtFixedRate(
      () => outs.foreach(o => scala.util.Try { o.write('x'); o.flush() }),
      200,
      200,
      TimeUnit.MILLISECONDS
    )
    ()
  }

  private val PartialHeaders = "GET /healthz HTTP/1.1\r\nHost: localhost\r\nX-Stall: "
  private val DribbledPost =
    "POST /healthz HTTP/1.1\r\nHost: localhost\r\nContent-Length: 100000\r\n\r\nx"
  private val DribbledGet =
    "GET /readyz HTTP/1.1\r\nHost: localhost\r\nContent-Length: 100000\r\n\r\nx"

  // ---- finding 1 -------------------------------------------------------------------------------

  test(
    "finding 1: 16 stalled connections (partial headers) and 6 dribbled bodies do not block /healthz or /readyz"
  ) {
    val s = running()
    val ex = Executors.newSingleThreadScheduledExecutor()
    val sockets = scala.collection.mutable.ArrayBuffer.empty[Socket]
    try {
      (1 to 16).foreach(_ => sockets += stalled(s.port, PartialHeaders))
      val bodies = (1 to 4).map(_ => stalled(s.port, DribbledPost)) ++
        (1 to 2).map(_ => stalled(s.port, DribbledGet))
      sockets ++= bodies
      dribble(ex, bodies.map(_.getOutputStream).toVector)
      // the stalled headers hold front threads; the dribbled bodies are read on work threads
      assert(
        waitFor(10000)(s.rt.frontActive >= 16 && s.rt.workActive >= 6),
        s"front ${s.rt.frontActive} work ${s.rt.workActive}"
      )
      assert(s.rt.workActive <= 6, "no dribbled body is read on a front thread")
      Vector("/healthz", "/readyz").foreach { p =>
        val r = timedGet(s.port, p, 3000)
        assert(r.isDefined, s"$p did not answer while connections stall")
        assertEquals(r.get._1, 200, r.get._2)
        assert(r.get._3 < 1500, s"$p took ${r.get._3} ms")
      }
      // the API is still served too
      assertEquals(s.get("/v1/jobs/job-1794758291951abcd").status, 404)
    } finally {
      ex.shutdownNow(); sockets.foreach(so => scala.util.Try(so.close())); s.close()
    }
  }

  test(
    "finding 1: the probe listener answers while every front thread of the main port is stalled; it serves nothing else"
  ) {
    val s = running(adjust = _.copy(frontThreads = 2), withProbePort = true)
    val sockets = (1 to 4).map(_ => stalled(s.port, PartialHeaders))
    try {
      val probe = s.rt.probePort.get
      assert(probe != s.port)
      assert(waitFor(10000)(s.rt.frontActive == 2), s"front ${s.rt.frontActive}")
      // the limit the separate listener exists for: the main port's probes wait behind them
      assertEquals(timedGet(s.port, "/healthz", 1000), None)
      Vector("/healthz", "/readyz").foreach { p =>
        val r = timedGet(probe, p, 3000)
        assert(r.isDefined, s"probe-port $p did not answer")
        assertEquals(r.get._1, 200, r.get._2)
        assert(r.get._3 < 1500, s"probe-port $p took ${r.get._3} ms")
      }
      val other = timedGet(probe, "/v1/jobs/job-1794758291951abcd", 3000).get
      assertEquals(other._1, 404)
      assertEquals(ujson.read(other._2)("error").str, "ROUTE_NOT_FOUND")
      assert(ujson.read(other._2)("traceId").str.startsWith("trace-"))
      // a request with a body is closed without being read
      val withBody = stalled(probe, DribbledPost)
      try {
        withBody.setSoTimeout(5000)
        val first = scala.util.Try(withBody.getInputStream.read())
        assert(first.toOption.forall(_ == -1), s"closed without a response: $first")
      } finally withBody.close()
    } finally { sockets.foreach(so => scala.util.Try(so.close())); s.close() }
  }

  test("finding 1: startup reads an optional probe port") {
    assertEquals(Startup.probePort(Map.empty), Right(None))
    assertEquals(
      Startup.probePort(Map("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "8081")),
      Right(Some(8081))
    )
    assert(Startup.probePort(Map("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "x")).isLeft)
    assert(Startup.probePort(Map("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "70000")).isLeft)
  }

  // ---- LOW 7 -----------------------------------------------------------------------------------

  test(
    "LOW 7: a request queued longer than httpQueueWaitMs gets 503 SERVER_BUSY with its trace ID"
  ) {
    val release = new CountDownLatch(1)
    val routes = Vector(
      Route(
        "GET",
        Route.pattern("/slow"),
        "slow",
        None,
        (_, _) => {
          release.await(60, TimeUnit.SECONDS); Right(ApiResponse.json(200, ujson.Obj()))
        }
      ),
      Route(
        "GET",
        Route.pattern("/fast"),
        "fast",
        None,
        (_, _) => Right(ApiResponse.json(200, ujson.Obj()))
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
      threads = 1,
      maxBodyBytes = 65536,
      queue = 4,
      frontThreads = 2,
      queueWaitMs = 300
    ).start()
    val ex = Executors.newFixedThreadPool(2)
    try {
      val port = host.boundPort
      val slow = ex.submit(new Callable[Option[(Int, String, Long)]] {
        def call() = timedGet(port, "/slow", 30000)
      })
      assert(waitFor(10000)(host.workActive == 1))
      val queued = ex.submit(new Callable[Option[(Int, String, Long)]] {
        def call() = timedGet(port, "/fast", 30000)
      })
      assert(waitFor(10000)(host.workQueued == 1))
      val t0 = System.nanoTime()
      assert(waitFor(5000)((System.nanoTime() - t0) / 1000000L > 500)) // past the 300 ms bound
      release.countDown()
      val (status, body, _) = queued.get(30, TimeUnit.SECONDS).get
      assertEquals(status, 503, body)
      assertEquals(ujson.read(body)("error").str, "SERVER_BUSY")
      assert(ujson.read(body)("traceId").str.startsWith("trace-"))
      assertEquals(slow.get(30, TimeUnit.SECONDS).get._1, 200)
      // a request that did not wait that long is served
      assertEquals(timedGet(port, "/fast", 5000).get._1, 200)
    } finally { release.countDown(); ex.shutdownNow(); host.stop() }
  }

  test(
    "LOW 7: the queue wait is bounded below the JDK request timer; Main sets the JDK limits from the settings"
  ) {
    val st = settings
    assert(st.problems.isEmpty, st.problems.toString)
    assert(st.httpQueueWaitMs * 2 <= st.httpMaxRequestSeconds * 1000L)
    assert(st.copy(httpQueueWaitMs = 20000).problems.exists(_.contains("httpQueueWaitMs")))
    assert(
      st.copy(httpMaxResponseSeconds = 20).problems.exists(_.contains("httpMaxResponseSeconds"))
    )
    assertEquals(
      HttpHost.jdkLimitProperties(
        st.httpMaxRequestSeconds,
        st.httpMaxResponseSeconds,
        st.httpIdleSeconds
      ),
      Vector(
        "sun.net.httpserver.maxReqTime" -> "30",
        "sun.net.httpserver.maxRspTime" -> "120",
        "sun.net.httpserver.idleInterval" -> "30"
      )
    )
  }

  // ---- finding 2 -------------------------------------------------------------------------------

  test(
    "finding 2: a capacity refusal with nothing expired does not sweep; a sweep visits only expired items"
  ) {
    val now = Instant.parse("2026-11-15T12:00:00Z")
    val jobT = names.of(Tables.QueryJob).toOption.get
    def job(id: String, exp: Long) =
      Item(Map("jobId" -> AttributeValue.S(id), "expiresAt" -> AttributeValue.num(exp)))
    val nowS = now.getEpochSecond
    val kv = new MemoryKeyValueStore(names, () => now, maxItems = 1001, sweepIntervalMs = 3600000)
    (1 to 1000).foreach(n =>
      assert(kv.put(jobT, job(f"job-$n%08d", nowS + 3600), PutCondition.IfAbsent).isRight)
    )
    assert(kv.put(jobT, job("job-99999999", nowS), PutCondition.IfAbsent).isRight) // expired now
    val (sweeps, visited) = (kv.sweeps, kv.sweepVisited)
    assertEquals(sweeps, 1L, "the first write swept (an empty store)")
    // full, one item expired: the refusal sweeps once, visiting only the expired item
    assert(kv.put(jobT, job("job-a0000001", nowS + 3600), PutCondition.IfAbsent).isRight)
    assertEquals(kv.sweeps, sweeps + 1)
    assertEquals(kv.sweepVisited, visited + 1)
    // full, nothing expired: 200 refusals sweep nothing
    (1 to 200).foreach { n =>
      val r = kv.put(jobT, job(f"job-b$n%07d", nowS + 3600), PutCondition.IfAbsent)
      assertEquals(r, Left(StorageError.LimitExceeded(MemoryKeyValueStore.CapacityLimit, jobT)))
    }
    assertEquals(kv.sweeps, sweeps + 1, "no sweep per refusal")
    assertEquals(kv.sweepVisited, visited + 1, "no rescan under the lock")
    assertEquals(kv.fill, 1.0)
  }

  test("finding 2: the byte cap is derived from Runtime.maxMemory under a ceiling") {
    assertEquals(StoreBudget.bytes(8L << 30), StoreBudget.CeilingBytes)
    assertEquals(StoreBudget.bytes(1L << 30), (1L << 30) / 8)
    assertEquals(StoreBudget.bytes(Long.MaxValue), StoreBudget.CeilingBytes)
    // the settings follow the heap (a 1 GiB heap: 128 MiB), whatever this test JVM's heap is
    assertEquals(ServiceSettings.from(config, 1L << 30).storeMaxBytes, 128L << 20)
    assertEquals(ServiceSettings.from(config, 16L << 30).storeMaxBytes, StoreBudget.CeilingBytes)
    val derived = StoreBudget.bytes(Runtime.getRuntime.maxMemory)
    assertEquals(settings.storeMaxBytes, derived)
    assertEquals(ServiceSettings(1000, 1000, 1, 0).storeMaxBytes, derived)
    assert(derived <= Runtime.getRuntime.maxMemory / 8)
    val s = running()
    try assertEquals(s.rt.store.maxBytes, derived)
    finally s.close()
    // accounted bytes include a per-item overhead
    val kv = new MemoryKeyValueStore(names)
    val jobT = names.of(Tables.QueryJob).toOption.get
    val i = Item(Map("jobId" -> AttributeValue.S("job-00000001")))
    assert(kv.put(jobT, i, PutCondition.IfAbsent).isRight)
    assertEquals(kv.totalBytes, i.sizeBytes.toLong + MemoryKeyValueStore.ItemOverheadBytes)
  }

  test(
    "finding 2: local retention removes evidence bundles and audit records one job TTL after they were written; a full store recovers and readiness shows it"
  ) {
    val probe = new MemoryKeyValueStore(names)
    FixtureLoader.load(probe, names).fold(e => fail(e), identity)
    val n = probe.totalItems
    // room for q queries (each writes a job, an audit record and an evidence bundle), with q
    // chosen so that the store with the fixtures alone is at most 99 % full
    val q = math.ceil((n / 0.99 - n) / 3).toInt
    // P15-WO-05a item 4: the first answer also writes one EvidenceLookup item per evidence ID; the
    // same question asked again cites the same IDs, whose lookups are kept or replaced in place
    // (P15-WO-14, amendment 1: a later expiresAt replaces), never added: the count stays e
    val e = {
      val p = running()
      try {
        assertEquals(p.query(BryantMetrics).status, 200)
        p.rt.store.size(p.rt.tables.of(Tables.EvidenceLookup).toOption.get)
      } finally p.close()
    }
    assert(e > 0, "the answer has evidence")
    val clock = new ShiftedClock
    val s = running(
      // the shortest job TTL the settings accept with the 60 s async deadline (R3-6): > 120 s
      adjust = _.copy(
        jobTtlSeconds = 180,
        idempotencyTtlSeconds = 60,
        storeMaxItems = n + 3 * q + e,
        storeReadyFillPercent = 99
      ),
      clock = clock
    )
    def storeCheck(r: Resp): Boolean =
      r.json("checks").arr.find(_("name").str == "store-capacity").get("ok").bool
    try {
      val ready0 = s.get("/readyz", token = None)
      assertEquals(ready0.status, 200, ready0.body)
      assert(storeCheck(ready0))
      (1 to q).foreach(k => assertEquals(s.query(BryantMetrics).status, 200, s"query $k"))
      assertEquals(s.rt.store.totalItems, n + 3 * q + e)
      val bundles = s.rt.tables.of(Tables.EvidenceBundle).toOption.get
      val audits = s.rt.tables.of(Tables.QuerySession).toOption.get
      val lookups = s.rt.tables.of(Tables.EvidenceLookup).toOption.get
      assertEquals((s.rt.store.size(bundles), s.rt.store.size(audits)), (q, q))
      assertEquals(s.rt.store.size(lookups), e)
      // full: readiness says so, and the next query is refused
      val full = s.get("/readyz", token = None)
      assertEquals(full.status, 503, full.body)
      assert(!storeCheck(full), full.body)
      assert(full.json("traceId").str.startsWith("trace-"))
      val metrics = s.get("/metrics").body
      assert(metrics.contains("scholarchain_store_fill_percent 100"), metrics)
      assertErrorShape(s.query(BryantMetrics), 503, "CAPACITY_EXCEEDED")
      // one job TTL later every job has expired and its bundle and audit record are unreachable;
      // the readiness check runs the due sweep, which removes all of them
      clock.advance(Duration.ofSeconds(181))
      val after = s.get("/readyz", token = None)
      assertEquals(after.status, 200, after.body)
      assert(storeCheck(after))
      assertEquals((s.rt.store.size(bundles), s.rt.store.size(audits)), (0, 0))
      assertEquals(s.rt.store.size(lookups), 0, "the lookups expire with their job")
      assertEquals(s.rt.store.totalItems, n)
      assertEquals(s.query(BryantMetrics).status, 200, "the store recovered")
    } finally s.close()
  }

  // ---- finding 3 -------------------------------------------------------------------------------

  test("finding 3: a timed-out graph attempt is not retried and counts once against the breaker") {
    val b = new CircuitBreaker("graph", 2, 60000)
    // a budget larger than one attempt, so only `retryTimeouts = false` stops the retry
    val guard = Guard(b, 200, RetryPolicy(3, 0, 0), budgetMs = Some(1000), retryTimeouts = false)
    val m = new DownstreamMonitor
    val n = new AtomicInteger(0)
    val t0 = System.nanoTime()
    val out = guard.run[Int]("graph.run", m, idempotent = true) {
      n.incrementAndGet(); Thread.sleep(5000); Right(1)
    }
    val ms = (System.nanoTime() - t0) / 1000000L
    assert(out.left.exists(_.message.contains("timeout")), out.toString)
    assertEquals(n.get, 1, "one attempt")
    assertEquals(m.timeouts.get, 1)
    assertEquals(b.state, BreakerState.CLOSED, "one failure of a threshold of 2")
    assert(ms < 1500, s"$ms ms")
    // the production shape (budget = one attempt) does not retry a timeout either
    val n2 = new AtomicInteger(0)
    Guard(b, 200, RetryPolicy(3, 0, 0), budgetMs = Some(200), retryTimeouts = false)
      .run[Int]("graph.run", new DownstreamMonitor, idempotent = true) {
        n2.incrementAndGet(); Thread.sleep(5000); Right(1)
      }
    assertEquals(n2.get, 1)
  }

  test(
    "finding 3: fast transient graph failures are retried inside the budget; a slow failure is not"
  ) {
    val fast = Guard(
      new CircuitBreaker("graph", 100, 1000),
      400,
      RetryPolicy(3, 5, 10),
      budgetMs = Some(400),
      retryTimeouts = false
    )
    val n = new AtomicInteger(0)
    val ok = fast.run[Int]("graph.run", new DownstreamMonitor, idempotent = true) {
      if (n.incrementAndGet() < 3) Left(StorageError.Transient("g", "x")) else Right(7)
    }
    assertEquals((ok, n.get), (Right(7), 3))
    // a failure after more than half the budget is not retried
    n.set(0)
    val slow = fast.run[Int]("graph.run", new DownstreamMonitor, idempotent = true) {
      n.incrementAndGet(); Thread.sleep(250); Left(StorageError.Transient("g", "x"))
    }
    assert(slow.isLeft)
    assertEquals(n.get, 1)
    // retries never outlast the budget
    n.set(0)
    val t0 = System.nanoTime()
    fast.run[Int]("graph.run", new DownstreamMonitor, idempotent = true) {
      n.incrementAndGet(); Thread.sleep(150); Left(StorageError.Transient("g", "x"))
    }
    assert((System.nanoTime() - t0) / 1000000L < 400 + 200)
    assertEquals(n.get, 2, "150 ms + backoff leaves >= 200 ms once, not twice")
  }

  test(
    "finding 3: one graph call of about 4.5 s, inside rag's 5 s; graph attempts do not depend on operations.maxWorkflowRetries"
  ) {
    val st = settings
    assertEquals(config.neptune.queryTimeoutMs, 5000)
    assertEquals(st.graphTimeoutMs, 4500L)
    assertEquals(st.graphBudgetMs, 4500L)
    assert(st.graphProblems(config.neptune.queryTimeoutMs).isEmpty)
    assertEquals(st.graphAttempts, 3)
    val noRetries = config.copy(operations = config.operations.copy(maxWorkflowRetries = 0))
    val st0 = ServiceSettings.from(noRetries)
    assertEquals((st0.graphTimeoutMs, st0.graphAttempts), (4500L, 3))
    assertEquals(st0.readAttempts, 1, "key-value and semantic reads still follow the key")
    assert(st.copy(graphTimeoutMs = 5000).graphProblems(5000).nonEmpty)
  }

  // ---- finding 4 -------------------------------------------------------------------------------

  test(
    "finding 4: the first failure of a keyed request says a retry needs a new key; an unkeyed failure keeps its message"
  ) {
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; f }
    )
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val keyed = s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "first-fail"))
      assertErrorShape(keyed, 502, "DOWNSTREAM_FAILURE")
      assert(keyed.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), keyed.body)
      assertEquals(keyed.json("retryable").bool, true)
      assertEquals(keyed.header("retry-after"), Some("2"))
      val plain = s.post("/v1/query", body)
      assertErrorShape(plain, 502, "DOWNSTREAM_FAILURE")
      assertEquals(plain.json("message").str, "a downstream store failed")
    } finally s.close()
  }

  test(
    "finding 4 (d): a failed re-read after an ambiguous key write cancels the job and asks for a new key; the key replays 409 JOB_CANCELLED"
  ) {
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f }
    )
    try {
      val KeyTable = "scholarchain-local-idempotency-key"
      val once = new AtomicBoolean(false)
      val reread = new AtomicBoolean(false)
      st.get.ambiguousPut = (t, _) => t == KeyTable && once.compareAndSet(false, true)
      // the first key read (decision) passes; the re-read after the ambiguous write fails
      val reads = new AtomicInteger(0)
      // (reads 2 to 4: the re-read and the guard's two retries of it)
      st.get.failGet = t =>
        t == KeyTable && {
          val n = reads.incrementAndGet()
          if (n == 2) reread.set(true)
          n >= 2 && n <= 4
        }
      val body = ujson.Obj("question" -> BryantMetrics)
      val key = Vector("Idempotency-Key" -> "ambiguous-reread")
      val r = s.post("/v1/query", body, headers = key)
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(once.get && reread.get)
      assert(r.json("message").str.endsWith(QueryService.KeyMayBeUsedSuffix), r.body)
      assertEquals(r.json("retryable").bool, true)
      val stored = s.rt.store.items(JobTable).map(i => QueryJobRecord.fromItem(i).toOption.get)
      assertEquals(stored.map(_.state), Vector(JobState.CANCELLED))
      val replay = s.post("/v1/query", body, headers = key)
      assertErrorShape(replay, 409, "JOB_CANCELLED")
      assertEquals(replay.json("retryable").bool, false)
      assertEquals(replay.header("idempotency-replayed"), Some("true"))
    } finally s.close()
  }

  // ---- LOW 5 -----------------------------------------------------------------------------------

  test(
    "LOW 5: a local pool refusal is counted, and an abstention it causes is FAILED, not SUCCEEDED"
  ) {
    // unit: the monitor counts the refusal as trouble
    val full = new TimedPool(1, "test-low5")
    val gate = new CountDownLatch(1)
    val ex = Executors.newSingleThreadExecutor()
    try {
      ex.submit(new Callable[Either[Timed.Failure, Int]] {
        def call() = full.call(30000) { gate.await(); 1 }
      })
      assert(waitFor(5000)(full.active == 1))
      val m = new DownstreamMonitor
      val guard =
        Guard(new CircuitBreaker("key-value", 1000, 1000), 1000, RetryPolicy(1, 0, 0), full)
      assert(guard.run[Int]("kv.get", m, idempotent = true)(Right(1)).isLeft)
      assertEquals(m.rejected.get, 1)
      assert(m.troubled)
      assertEquals(m.snapshot("localRejections"), 1L)
      // a real workflow whose key-value reads are refused locally (its writes pass)
      val base = new MemoryKeyValueStore(names)
      val load = FixtureLoader.load(base, names).fold(e => fail(e), identity)
      val reads = new GuardedStore(base, guard, m)
      val store = new KeyValueStore {
        def put(t: String, i: Item, c: PutCondition) = base.put(t, i, c)
        def batchPut(t: String, i: Vector[Item]) = base.batchPut(t, i)
        def get(t: String, k: ItemKey) = reads.get(t, k)
        def batchGet(t: String, k: Vector[ItemKey]) = reads.batchGet(t, k)
        def query(
            t: String,
            p: (String, AttributeValue),
            sp: Option[String],
            l: Int,
            a: Option[ItemKey]
        ) = reads.query(t, p, sp, l, a)
      }
      val rag = RagSettings.from(config, RagLimits()).fold(e => fail(e), identity)
      val cmd = QueryCommand.parse(ujson.Obj("question" -> BryantMetrics)).toOption.get
      val at = Instant.parse("2026-11-15T12:00:00Z")
      val o = new CollaborationWorkflow(
        RagPorts(load.graph, store, new LocalLanguageModel, None),
        rag,
        () => at,
        () => System.nanoTime()
      ).answer(
        RagRequest("s1", cmd.question, cmd.constraints, cmd.analysis, cmd.retrieval, cmd.output)
      )
      assert(o.abstained, "rag abstains when its lookups fail")
      assert(o.auditStored.isRight)
      assert(m.rejected.get > 1 && m.failures.get == 0 && m.timeouts.get == 0, m.snapshot.toString)
      val job = QueryJobRecord
        .create(
          "job-" + o.queryId.drop(4),
          o.queryId,
          "s1",
          "alice",
          "query.v1",
          org.scholarchain.core.Hashing.textHash("x"),
          at,
          3600
        )
        .toOption
        .get
        .record
      val move = QueryService.classify(o, job, m)
      assertEquals(move.to, JobState.FAILED)
      assertEquals(move.error.map(_.code), Some("SERVER_BUSY"))
      // the code is answered consistently
      assertEquals(
        Downstream
          .error(StorageError.Transient("kv.get", "key-value local capacity exhausted"), "x")
          .code,
        ErrorCode.SERVER_BUSY
      )
    } finally { gate.countDown(); ex.shutdownNow() }
  }

  // ---- LOW 8 -----------------------------------------------------------------------------------

  test("LOW 8: a request admitted after shutdown's pass settles its own job (never left QUEUED)") {
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust = _.copy(shutdownDrainMs = 200, syncDeadlineMs = 20000, asyncDeadlineMs = 20000),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f }
    )
    try {
      val once = new AtomicBoolean(false)
      st.get.beforePut = (t, i) =>
        if (t == JobTable && i.long(Tables.Version).contains(1L) && once.compareAndSet(false, true))
          s.rt.services.queries.shutdown() // the whole shutdown pass runs before this job exists
      val r = s.query(BryantMetrics)
      assert(once.get)
      assertErrorShape(r, 503, "NOT_READY")
      val stored = s.rt.store.items(JobTable).map(i => QueryJobRecord.fromItem(i).toOption.get)
      assertEquals(stored.map(_.state), Vector(JobState.FAILED), stored.toString)
      assertEquals(stored.head.error.map(_.code), Some("NOT_READY"))
      assertEquals(s.rt.services.queries.activeJobs, 0)
    } finally s.close()
  }

  // ---- LOW 9 -----------------------------------------------------------------------------------

  test("LOW 9: a slow reconcile never delays a deadline; cancelled timers leave the queue") {
    val runner = new WorkflowRunner(1, 0)
    val hold = new CountDownLatch(1)
    try {
      val busy = new CountDownLatch(2)
      (1 to 2).foreach(_ =>
        runner.scheduleReconcile(0) { () =>
          busy.countDown(); hold.await(30, TimeUnit.SECONDS); ()
        }
      )
      assert(busy.await(5, TimeUnit.SECONDS), "both reconcile threads are busy")
      val fired = new CountDownLatch(1)
      val t0 = System.nanoTime()
      runner.schedule(50)(() => fired.countDown())
      assert(fired.await(5, TimeUnit.SECONDS), "the deadline ran")
      assert((System.nanoTime() - t0) / 1000000L < 1000)
      val many = (1 to 500).flatMap(_ => runner.schedule(3600000)(() => ()))
      assertEquals(runner.timersWaiting, 500)
      many.foreach(_.cancel(false))
      assertEquals(runner.timersWaiting, 0, "remove on cancel")
    } finally { hold.countDown(); runner.shutdown() }
  }

  // ---- LOW 10 ----------------------------------------------------------------------------------

  test("LOW 10: a stale trial's release after a lease reclaim cannot admit a second trial") {
    var now = 0L
    val b = new CircuitBreaker("t", 1, 100, () => now, trialLeaseMs = 1000)
    assert(b.acquire()); b.failure()
    now = 100
    val stale = b.admit()
    assert(stale >= 1)
    now = 1100 // the stale trial is reclaimed after its lease
    val current = b.admit()
    assert(current > stale)
    b.release(stale) // the old caller finally gives its trial back
    assert(b.refusing, "the current trial is still in flight")
    assertEquals(b.admit(), CircuitBreaker.Refused, "no second trial")
    b.release(current)
    assert(b.admit() >= 1, "the current trial given back: the next call is the trial")
  }

  // ---- items a, b, c ---------------------------------------------------------------------------

  test(
    "item a: the result of a FAILED job is final: retryable false, no Retry-After, a new-query hint"
  ) {
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; f }
    )
    try {
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val jobId = ack.json("jobId").str
      assertEquals(s.awaitJob(jobId)("state").str, "FAILED")
      val r = s.get(s"/v1/jobs/$jobId/result")
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assertEquals(r.json("retryable").bool, false, r.body)
      assertEquals(r.header("retry-after"), None)
      assert(r.json("message").str.endsWith(QueryService.FinalFailureSuffix), r.body)
    } finally s.close()
  }

  test(
    "item b: a refused start stores CAPACITY_EXCEEDED and answers it with the same code, status and Retry-After 30"
  ) {
    val st = new AtomicReference[FaultyStore]()
    val s = running(wrapStore = x => { val f = new FaultyStore(x); st.set(f); f })
    try {
      st.get.refusal = StorageError.LimitExceeded(MemoryKeyValueStore.CapacityLimit, JobTable)
      st.get.failPut = (t, i) => t == JobTable && i.string(Tables.Status).contains("RUNNING")
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 503, "CAPACITY_EXCEEDED")
      assertEquals(r.header("retry-after"), Some("30"))
      val job = s.rt.store.items(JobTable).map(i => QueryJobRecord.fromItem(i).toOption.get).head
      assertEquals(job.state, JobState.FAILED)
      assertEquals(job.error.map(_.code), Some("CAPACITY_EXCEEDED"))
      val answered = QueryService.errorOf(job)
      assertEquals(
        (answered.code, answered.status, answered.retryAfterSeconds),
        (ErrorCode.CAPACITY_EXCEEDED, 503, Some(30))
      )
      // the direct answers are checked against the contract values in ReviewRound3Spec (R3-5)
      assertEquals(Downstream.retryAfter(ErrorCode.DOWNSTREAM_UNAVAILABLE), Some(5))
      assertEquals(Downstream.retryAfter(ErrorCode.INTERNAL_ERROR), None)
    } finally s.close()
  }

  test("item c: a synchronous same-key replay is answered while every sync-wait permit is taken") {
    val gate = new CountDownLatch(1)
    val blockNext = new AtomicBoolean(false)
    val s = running(
      adjust = _.copy(maxSyncWaits = 1, syncDeadlineMs = 30000, asyncDeadlineMs = 30000),
      wrapGraph = x =>
        new GraphQuery {
          def run(q: ParameterizedQuery) = {
            if (blockNext.get) gate.await(30, TimeUnit.SECONDS)
            x.run(q)
          }
        }
    )
    val ex = Executors.newSingleThreadExecutor()
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val key = Vector("Idempotency-Key" -> "replay-no-permit")
      val first = s.post("/v1/query", body, headers = key)
      assertEquals(first.status, 200, first.body)
      blockNext.set(true)
      val holder = ex.submit(new Callable[Resp] { def call() = s.query(BryantCoauthors) })
      assert(waitFor(10000)(s.rt.services.queries.syncWaitsInUse == 1))
      val replay = s.post("/v1/query", body, headers = key)
      assertEquals(replay.status, 200, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"))
      // a new workflow still needs the permit
      assertErrorShape(
        s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "new-one")),
        429,
        "QUEUE_FULL"
      )
      gate.countDown()
      assertEquals(holder.get(60, TimeUnit.SECONDS).status, 200)
    } finally { gate.countDown(); ex.shutdownNow(); s.close() }
  }
}
