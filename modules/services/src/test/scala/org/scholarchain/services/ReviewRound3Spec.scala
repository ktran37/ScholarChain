package org.scholarchain.services

import java.io.{BufferedReader, InputStreamReader}
import java.net.{InetAddress, InetSocketAddress, ServerSocket, Socket, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.{Duration, Instant}
import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.rag.llm.{LanguageModel, LocalLanguageModel, ModelError, ModelRequest}
import org.scholarchain.rag.llm.ModelResponse
import org.scholarchain.rag.runtime.{CollaborationWorkflow, RagLimits, RagPorts, RagRequest}
import org.scholarchain.rag.runtime.RagSettings
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.{Authenticator, Credential, TokenSource}
import org.scholarchain.services.http.*
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.services.resilience.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, TableNames, Tables}

/** P10-repair-03 (code review round 3): the split "pending" wording (R3-3, human decision "Split by
  * case"), HEAD probes (R3-1), the probe listener's bind host, port and bind failures (R3-2), a
  * locally refused graph call (R3-4), the one Retry-After table (R3-5), job TTL and retention
  * (R3-6), and the bounded sweep (R3-8).
  */
class ReviewRound3Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val JobTable = "scholarchain-local-query-job"

  private def names: TableNames =
    TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get

  private def jobs(s: Running): Vector[QueryJobRecord] =
    s.rt.store
      .items(JobTable)
      .map(i => QueryJobRecord.fromItem(i).fold(e => fail(e.message), identity))

  private val Terminal = Set("SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED")

  /** A model that blocks while `block` is set, until `gate` opens (a workflow held RUNNING). */
  final class GatedModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val block = new AtomicBoolean(false)
    val gate = new CountDownLatch(1)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      if (block.get) gate.await(60, TimeUnit.SECONDS)
      local.complete(r)
    }
  }

  // ---- R3-3 ------------------------------------------------------------------------------------

  /** A sync query that times out while every terminal job write is refused (`blockTerminal`), so
    * the TIMED_OUT write is still being reconciled when the response is formed.
    */
  private def timeoutScenario(
      blockReads: Boolean
  ): (Running, FaultyStore, AtomicBoolean, AtomicBoolean) = {
    val st = new AtomicReference[FaultyStore]()
    val blockTerminal = new AtomicBoolean(true)
    val readsBlocked = new AtomicBoolean(false)
    val s = running(
      adjust = _.copy(
        syncDeadlineMs = 500,
        asyncDeadlineMs = 500,
        breakerFailures = 1000,
        reconcileBaseMs = 50,
        reconcileMaxMs = 200
      ),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f },
      wrapGraph = x =>
        new GraphQuery {
          def run(q: ParameterizedQuery) = {
            if (blockReads) readsBlocked.set(true) // from here every job read fails
            Thread.sleep(3000)
            x.run(q)
          }
        }
    )
    val f = st.get
    f.failPut = (t, i) =>
      t == JobTable && blockTerminal.get && i.string(Tables.Status).exists(Terminal)
    f.failGet = t => t == JobTable && readsBlocked.get
    (s, f, blockTerminal, readsBlocked)
  }

  test(
    "R3-3: a sync timeout whose TIMED_OUT write is still reconciling says a retry needs a new Idempotency-Key; unkeyed keeps its message"
  ) {
    val (s, _, blockTerminal, _) = timeoutScenario(blockReads = false)
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val key = Vector("Idempotency-Key" -> "timeout-pending")
      val r = s.post("/v1/query", body, headers = key)
      assertErrorShape(r, 504, "WORKFLOW_TIMEOUT")
      assert(r.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), r.body)
      assert(!r.json("message").str.contains(QueryService.OutcomePendingSuffix), r.body)
      // retryable and Retry-After as before (retry, with a new key)
      assertEquals(r.json("retryable").bool, true)
      assertEquals(r.header("retry-after"), Some("2"))
      assert(jobs(s).forall(!_.state.terminal), "the terminal write was still pending")
      val plain = s.post("/v1/query", body)
      assertErrorShape(plain, 504, "WORKFLOW_TIMEOUT")
      assertEquals(plain.json("message").str, "the workflow did not finish within its deadline")
      // once reconciled, the same key replays the recorded failure: the message was right
      blockTerminal.set(false)
      assert(waitFor(15000)(jobs(s).forall(_.state.terminal)), jobs(s).toString)
      val replay = s.post("/v1/query", body, headers = key)
      assert(replay.status >= 400, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assertEquals(replay.json("retryable").bool, false)
    } finally s.close()
  }

  // P10-repair-04, R4-2 (human decision "Fix both now"): after a sync timeout a failed job read
  // says "new key" too; outside a timeout it keeps the same-key wording (ReviewRound4Spec)
  test(
    "R3-3: a failed read of the job after a sync timeout says a retry needs a new Idempotency-Key (R4-2)"
  ) {
    val (s, _, blockTerminal, readsBlocked) = timeoutScenario(blockReads = true)
    try {
      val r = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        headers = Vector("Idempotency-Key" -> "timeout-read-failed")
      )
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(r.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), r.body)
      assert(!r.json("message").str.contains(QueryService.OutcomePendingSuffix), r.body)
      readsBlocked.set(false); blockTerminal.set(false)
      assert(waitFor(15000)(jobs(s).forall(_.state.terminal)), jobs(s).toString)
    } finally s.close()
  }

  // ---- R3-1 ------------------------------------------------------------------------------------

  private val http11 =
    HttpClient
      .newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .connectTimeout(Duration.ofSeconds(5))
      .build()

  private def head(port: Int, path: String): HttpResponse[String] =
    http11.send(
      HttpRequest
        .newBuilder(URI.create(s"http://127.0.0.1:$port$path"))
        .timeout(Duration.ofSeconds(10))
        .method("HEAD", HttpRequest.BodyPublishers.noBody())
        .build(),
      HttpResponse.BodyHandlers.ofString()
    )

  /** The status line of a raw request (a HEAD that announces a body goes to the work pool). */
  private def rawStatus(port: Int, request: String): String = {
    val so = new Socket()
    try {
      so.connect(new InetSocketAddress("127.0.0.1", port), 5000)
      so.setSoTimeout(10000)
      so.getOutputStream.write(request.getBytes(StandardCharsets.US_ASCII))
      so.getOutputStream.flush()
      new BufferedReader(new InputStreamReader(so.getInputStream, StandardCharsets.US_ASCII))
        .readLine()
    } finally so.close()
  }

  test(
    "R3-1: HEAD /healthz and /readyz are answered like GET without a body, on the main port (front and work pool) and the probe listener"
  ) {
    val s = running(withProbePort = true)
    try {
      val probe = s.rt.probePort.get
      Vector(s.port, probe).foreach { port =>
        Vector("/healthz", "/readyz").foreach { p =>
          val r = head(port, p)
          assertEquals(r.statusCode, 200, s"HEAD $p on $port")
          assertEquals(r.body, "", s"HEAD $p has no body")
          assert(r.headers.firstValue("x-trace-id").orElse("").startsWith("trace-"))
          assertEquals(
            r.headers.firstValue("content-type").orElse(""),
            "application/json; charset=utf-8"
          )
        }
      }
      // a HEAD that announces a body is not a front probe: the work pool answers it the same way
      assertEquals(
        rawStatus(
          s.port,
          "HEAD /healthz HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\nConnection: close\r\n\r\nab"
        ),
        "HTTP/1.1 200 OK"
      )
      // HEAD is listed in Allow for the probes only
      val post = s.post("/healthz", ujson.Obj(), token = None)
      assertErrorShape(post, 405, "METHOD_NOT_ALLOWED")
      assertEquals(post.header("allow"), Some("GET, HEAD"))
      assertEquals(head(s.port, "/v1/query").statusCode, 405)
      assertEquals(head(s.port, "/v1/query").headers.firstValue("allow").orElse(""), "POST")
      assertEquals(head(s.port, "/metrics").statusCode, 405, "only the probes answer HEAD")
      // not ready: HEAD /readyz carries the 503 status
      s.rt.services.queries.shutdown()
      assertEquals(head(s.port, "/readyz").statusCode, 503)
      assertEquals(head(probe, "/readyz").statusCode, 503)
      assertEquals(head(s.port, "/healthz").statusCode, 200)
    } finally s.close()
  }

  // ---- R3-2 ------------------------------------------------------------------------------------

  test(
    "R3-2: startup refuses a probe port equal to the main port and reads an optional probe host"
  ) {
    def env(kv: (String, String)*) = kv.toMap
    assertEquals(Startup.probeListener(env(), 8080), Right(None))
    assert(
      Startup.probeListener(env("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "8080"), 8080).isLeft,
      "equal ports are refused"
    )
    assertEquals(
      Startup.probeListener(env("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "0"), 0),
      Right(Some((None, 0))),
      "two ephemeral ports never collide"
    )
    assertEquals(
      Startup.probeListener(
        env(
          "SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "8081",
          "SCHOLARCHAIN_SERVICES_PROBE_HOST" -> "10.0.0.5"
        ),
        8080
      ),
      Right(Some((Some("10.0.0.5"), 8081)))
    )
    val why =
      Startup.probeListener(env("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "8080"), 8080).left.get
    assert(!why.contains("8080"), "fixed text, no values")
  }

  private def freePort(): Int = {
    val so = new ServerSocket(0, 1, InetAddress.getLoopbackAddress)
    try so.getLocalPort
    finally so.close()
  }

  /** True when `port` on 127.0.0.1 can be bound now (nothing holds it). */
  private def bindable(port: Int): Boolean =
    scala.util.Try {
      val so = new ServerSocket()
      try so.bind(new InetSocketAddress(InetAddress.getLoopbackAddress, port), 1)
      finally so.close()
    }.isSuccess

  private def composed(): ServiceRuntime =
    ServiceComposition
      .build(RuntimeInputs(config, settings, tokens, log = new CapturingLog))
      .fold(e => fail(e), identity)

  private def noStackTrace(why: String): Unit =
    assert(
      !why.contains("Exception") && !why.contains("\tat ") && !why.contains(".java:"),
      why
    )

  test(
    "R3-2: a probe bind failure is a typed refusal that leaves the main port unbound; the probe listener binds its own host"
  ) {
    val taken = new ServerSocket(0, 1, InetAddress.getLoopbackAddress)
    try {
      val main = freePort()
      val rt = composed()
      val out = Startup.serve(rt, "127.0.0.1", main, Some((Some("127.0.0.1"), taken.getLocalPort)))
      assertEquals(out, Left("the probe listener could not be bound"))
      noStackTrace(out.left.get)
      assert(bindable(main), "the main port was not left bound")
      assertEquals(rt.services.ready(), false, "the refused runtime was stopped")
    } finally taken.close()
    // the probe host setting is used for the probe listener
    val rt = composed()
    try {
      val port = rt.start("127.0.0.1", 0, Some(0), Some("127.0.0.1"))
      assert(rt.probePort.exists(_ != port))
      assertEquals(head(rt.probePort.get, "/healthz").statusCode, 200)
    } finally rt.stop()
  }

  test(
    "R3-2: a main-port bind failure after the probe listener was bound is a typed refusal that releases the probe port"
  ) {
    val taken = new ServerSocket(0, 1, InetAddress.getLoopbackAddress)
    try {
      val probe = freePort()
      val rt = composed()
      val out = Startup.serve(rt, "127.0.0.1", taken.getLocalPort, Some((None, probe)))
      assertEquals(out, Left("the main listener could not be bound"))
      noStackTrace(out.left.get)
      assert(waitFor(5000)(bindable(probe)), "the probe port was released")
    } finally taken.close()
  }

  // ---- R3-4 ------------------------------------------------------------------------------------

  test(
    "R3-4: a graph call refused by a saturated local pool makes the abstention FAILED SERVER_BUSY, not DOWNSTREAM_FAILURE"
  ) {
    val full = new TimedPool(1, "test-r3-4")
    val gate = new CountDownLatch(1)
    val ex = Executors.newSingleThreadExecutor()
    try {
      ex.submit(new Callable[Either[Timed.Failure, Int]] {
        def call() = full.call(60000) { gate.await(); 1 }
      })
      assert(waitFor(5000)(full.active == 1))
      val store = new MemoryKeyValueStore(names)
      val load = FixtureLoader.load(store, names).fold(e => fail(e), identity)
      val m = new DownstreamMonitor
      val guard = Guard(
        new CircuitBreaker("graph", 1000, 1000),
        1000,
        RetryPolicy(3, 0, 0),
        full,
        budgetMs = Some(1000),
        retryTimeouts = false
      )
      val graph = new GuardedGraph(load.graph, guard, m)
      val rag = RagSettings.from(config, RagLimits()).fold(e => fail(e), identity)
      val cmd = QueryCommand.parse(ujson.Obj("question" -> BryantMetrics)).toOption.get
      val at = Instant.parse("2026-11-15T12:00:00Z")
      val o = new CollaborationWorkflow(
        RagPorts(graph, store, new LocalLanguageModel, None),
        rag,
        () => at,
        () => System.nanoTime()
      ).answer(
        RagRequest("s1", cmd.question, cmd.constraints, cmd.analysis, cmd.retrieval, cmd.output)
      )
      assert(o.abstained, "rag abstains without graph facts")
      assert(o.audit.graphCalls.exists(_.outcome == "STORE_ERROR"), o.audit.graphCalls.toString)
      assert(m.rejected.get > 0 && m.failures.get == 0 && m.timeouts.get == 0, m.snapshot.toString)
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
      // a real graph failure is still DOWNSTREAM_FAILURE (counted by the guard as a failure)
      val m2 = new DownstreamMonitor
      val failing = new FaultyGraph(load.graph); failing.failing = true
      val o2 = new CollaborationWorkflow(
        RagPorts(
          new GuardedGraph(failing, guard.copy(pool = new TimedPool(8, "test-r3-4b")), m2),
          store,
          new LocalLanguageModel,
          None
        ),
        rag,
        () => at.plusSeconds(1),
        () => System.nanoTime()
      ).answer(
        RagRequest("s1", cmd.question, cmd.constraints, cmd.analysis, cmd.retrieval, cmd.output)
      )
      val job2 = QueryJobRecord
        .create(
          "job-" + o2.queryId.drop(4),
          o2.queryId,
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
      assertEquals(
        QueryService.classify(o2, job2, m2).error.map(_.code),
        Some("DOWNSTREAM_FAILURE")
      )
    } finally { gate.countDown(); ex.shutdownNow() }
  }

  // ---- R3-5 ------------------------------------------------------------------------------------

  /** The contract's Retry-After values (pinned here, not read from the table under test). */
  private val ExpectedHint: Map[ErrorCode, Int] = Map(
    ErrorCode.REQUEST_IN_PROGRESS -> 1,
    ErrorCode.JOB_NOT_FINISHED -> 1,
    ErrorCode.SERVER_BUSY -> 1,
    ErrorCode.QUEUE_FULL -> 2,
    ErrorCode.DOWNSTREAM_FAILURE -> 2,
    ErrorCode.DOWNSTREAM_TIMEOUT -> 2,
    ErrorCode.WORKFLOW_TIMEOUT -> 2,
    ErrorCode.NOT_READY -> 5,
    ErrorCode.DOWNSTREAM_UNAVAILABLE -> 5,
    ErrorCode.MODEL_TRANSIENT_FAILURE -> 5,
    ErrorCode.MODEL_TIMEOUT -> 2,
    ErrorCode.CAPACITY_EXCEEDED -> 30,
    ErrorCode.AUTH_UNAVAILABLE -> 30
  )

  private def hinted(r: Resp, status: Int, code: ErrorCode): Unit = {
    assertErrorShape(r, status, code.toString)
    assertEquals(r.header("retry-after"), Some(ExpectedHint(code).toString), s"$code: ${r.body}")
    assertEquals(RetryHints.of(code), Some(ExpectedHint(code)), code.toString)
  }

  test("R3-5: the one table: every retryable code has its contract hint, no other code has one") {
    ErrorCode.values.foreach { c =>
      assertEquals(RetryHints.of(c), ExpectedHint.get(c), c.toString)
      assertEquals(RetryHints.of(c).isDefined, c.retryable, c.toString)
      assertEquals(Downstream.retryAfter(c), RetryHints.of(c), c.toString)
    }
    assertEquals(QueryService.timeoutApiError.retryAfterSeconds, Some(2))
    assertEquals(QueryService.stoppingApiError.retryAfterSeconds, Some(5))
    // no main source sets a literal hint outside the table
    val root = moduleFile("src/main/scala")
    val files = Files.walk(root).iterator.asScala.filter(_.toString.endsWith(".scala")).toVector
    assert(files.size > 10, root.toString)
    val literal = "Some\\(\\s*\\d+\\s*\\)".r
    val offenders = files
      .filterNot(_.getFileName.toString == "HttpTypes.scala")
      .flatMap(f =>
        Files.readAllLines(f).asScala.zipWithIndex.collect {
          case (line, i) if literal.findFirstIn(line).isDefined => s"${root.relativize(f)}:${i + 1}"
        }
      )
    assertEquals(offenders, Vector.empty[String])
  }

  test(
    "R3-5: direct answers carry the table's hint: JOB_NOT_FINISHED 1 (three routes), QUEUE_FULL 2 (sync permit and runner), NOT_READY 5"
  ) {
    val model = new GatedModel
    val s = running(
      adjust = _.copy(workers = 2, queueCapacity = 0, maxSyncWaits = 1),
      model = model
    )
    val ex = Executors.newSingleThreadExecutor()
    try {
      model.block.set(true)
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val (jobId, queryId) = (ack.json("jobId").str, ack.json("queryId").str)
      assert(waitFor(10000)(s.get(s"/v1/jobs/$jobId").json("state").str == "RUNNING"))
      hinted(s.get(s"/v1/jobs/$jobId/result"), 409, ErrorCode.JOB_NOT_FINISHED)
      hinted(s.get(s"/v1/queries/$queryId/evidence"), 409, ErrorCode.JOB_NOT_FINISHED)
      hinted(s.get(s"/v1/explain/$queryId"), 409, ErrorCode.JOB_NOT_FINISHED)
      // a synchronous query holds the only sync-wait permit (and the second worker)
      val holder = ex.submit(new Callable[Resp] { def call() = s.query(BryantCoauthors) })
      assert(waitFor(10000)(s.rt.services.queries.syncWaitsInUse == 1))
      assert(waitFor(10000)(s.rt.services.queries.activeJobs == 2))
      hinted(s.query(BryantCoauthors), 429, ErrorCode.QUEUE_FULL) // the sync-wait permit
      val async = s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous"))
      hinted(async, 429, ErrorCode.QUEUE_FULL) // the runner gate
      assert(async.json("message").str.contains("queue is full"), async.body)
      model.gate.countDown()
      assertEquals(holder.get(60, TimeUnit.SECONDS).status, 200)
      s.rt.services.queries.shutdown()
      hinted(s.get(s"/v1/jobs/$jobId"), 503, ErrorCode.NOT_READY)
    } finally { model.gate.countDown(); ex.shutdownNow(); s.close() }
  }

  test("R3-5: direct answers carry the table's hint: AUTH_UNAVAILABLE 30, SERVER_BUSY 1 (host)") {
    val broken = new TokenSource {
      val kind = "broken"
      def load(): Either[String, Vector[Credential]] = Left("unavailable")
    }
    val s = running(tokenSource = broken)
    try hinted(s.get("/v1/jobs/job-1794758291951abcd"), 503, ErrorCode.AUTH_UNAVAILABLE)
    finally s.close()
    // the host's own refusal: one worker, no queue, the worker held
    val release = new CountDownLatch(1)
    val routes = Vector(
      Route(
        "GET",
        Route.pattern("/slow"),
        "slow",
        None,
        (_, _) => { release.await(60, TimeUnit.SECONDS); Right(ApiResponse.json(200, ujson.Obj())) }
      )
    )
    val observer = new RequestObserver {
      def finished(
          m: String,
          r: String,
          st: Int,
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
      queue = 0,
      frontThreads = 2
    ).start()
    val ex = Executors.newSingleThreadExecutor()
    try {
      val port = host.boundPort
      val held = ex.submit(new Callable[Int] {
        def call() = http11
          .send(
            HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:$port/slow")).GET().build(),
            HttpResponse.BodyHandlers.ofString()
          )
          .statusCode
      })
      assert(waitFor(10000)(host.workActive == 1))
      val r = http11.send(
        HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:$port/slow")).GET().build(),
        HttpResponse.BodyHandlers.ofString()
      )
      val busy = Resp(
        r.statusCode,
        r.headers.map.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector),
        r.body
      )
      hinted(busy, 503, ErrorCode.SERVER_BUSY)
      release.countDown()
      held.get(30, TimeUnit.SECONDS)
    } finally { release.countDown(); ex.shutdownNow(); host.stop() }
  }

  // ---- R3-6 ------------------------------------------------------------------------------------

  test(
    "R3-6: the job TTL must exceed the async deadline plus the margin; retention at least the TTL"
  ) {
    val st = settings
    assert(st.problems.isEmpty, st.problems.toString)
    assertEquals(ServiceSettings.JobTtlMarginMs, 60000L)
    // 60 s jobs with a 60 s async deadline would expire while running
    assertEquals(st.asyncDeadlineMs, 60000L)
    assert(
      st.copy(jobTtlSeconds = 60, idempotencyTtlSeconds = 60)
        .problems
        .exists(_.contains("jobTtlSeconds must exceed"))
    )
    assert(
      st.copy(jobTtlSeconds = 120, idempotencyTtlSeconds = 60)
        .problems
        .exists(_.contains("jobTtlSeconds must exceed"))
    )
    assert(st.copy(jobTtlSeconds = 121, idempotencyTtlSeconds = 60).problems.isEmpty)
    assert(
      st.copy(jobTtlSeconds = 600, asyncDeadlineMs = 600000)
        .problems
        .exists(_.contains("jobTtlSeconds must exceed"))
    )
    // the composition's retention is the job TTL; a shorter one is refused
    val r = ServiceComposition.localRetention(st, "b", "s")
    assertEquals(r, Map("b" -> st.jobTtlSeconds, "s" -> st.jobTtlSeconds))
    assert(ServiceComposition.retentionProblems(r, st).isEmpty)
    assert(ServiceComposition.retentionProblems(r + ("b" -> (st.jobTtlSeconds - 1)), st).nonEmpty)
    val refused = ServiceComposition.build(
      RuntimeInputs(config, st.copy(jobTtlSeconds = 60, idempotencyTtlSeconds = 60), tokens)
    )
    assert(refused.left.exists(_.contains("jobTtlSeconds must exceed")), refused.toString)
  }

  test(
    "R3-6: a sweep forced just before the job expires leaves the result, explain and evidence answering 200"
  ) {
    val clock = new ShiftedClock
    val s = running(clock = clock)
    try {
      val r = s.query(BryantMetrics)
      assertEquals(r.status, 200, r.body)
      val queryId = r.json("queryId").str
      val jobId = "job-" + queryId.drop(4)
      val a = org.scholarchain.core.Contracts
        .read[org.scholarchain.core.AnswerResponse](r.body)
        .toOption
        .get
      val evidenceId = a.claims.flatMap(_.evidenceIds).head
      val bundles = s.rt.tables.of(Tables.EvidenceBundle).toOption.get
      val audits = s.rt.tables.of(Tables.QuerySession).toOption.get
      // two seconds before the job's expiry the job still answers, so its bundle and audit must stay
      clock.advance(Duration.ofSeconds(s.rt.settings.jobTtlSeconds - 2))
      s.rt.store.sweep()
      assertEquals((s.rt.store.size(bundles), s.rt.store.size(audits)), (1, 1))
      assertEquals(s.get(s"/v1/jobs/$jobId/result").status, 200)
      assertEquals(s.get(s"/v1/explain/$queryId").status, 200)
      assertEquals(s.get(s"/v1/queries/$queryId/evidence").status, 200)
      assertEquals(s.get(s"/v1/evidence/${Paths.encode(evidenceId)}").status, 200)
      // past the job's expiry everything is unreachable and the sweep removes it
      clock.advance(Duration.ofSeconds(3))
      assertErrorShape(s.get(s"/v1/explain/$queryId"), 404, "QUERY_NOT_FOUND")
      s.rt.store.sweep()
      assertEquals((s.rt.store.size(bundles), s.rt.store.size(audits)), (0, 0))
    } finally s.close()
  }

  // ---- R3-8 ------------------------------------------------------------------------------------

  test("R3-8: one sweep removes at most maxSweepRemovals items; the next call continues at once") {
    val now = Instant.parse("2026-11-15T12:00:00Z")
    val nowS = now.getEpochSecond
    val jobT = names.of(Tables.QueryJob).toOption.get
    val kv =
      new MemoryKeyValueStore(names, () => now, sweepIntervalMs = 3600000, maxSweepRemovals = 10)
    // the first write runs the first sweep (an empty store); then 25 expired items and 3 live ones
    (1 to 25).foreach { n =>
      val i = Item(
        Map("jobId" -> AttributeValue.S(f"job-$n%08d"), "expiresAt" -> AttributeValue.num(nowS))
      )
      assert(kv.put(jobT, i, PutCondition.IfAbsent).isRight)
    }
    (1 to 3).foreach { n =>
      val i = Item(
        Map(
          "jobId" -> AttributeValue.S(f"job-l$n%07d"),
          "expiresAt" -> AttributeValue.num(nowS + 60)
        )
      )
      assert(kv.put(jobT, i, PutCondition.IfAbsent).isRight)
    }
    assertEquals(kv.totalItems, 28)
    val sweeps0 = kv.sweeps
    // within the interval nothing is due; a forced sweep removes at most 10
    kv.maintain()
    assertEquals(kv.sweeps, sweeps0, "no sweep is due")
    assertEquals(kv.sweep(), 10)
    assert(kv.sweepBacklog)
    // with a backlog the next readiness check sweeps without waiting for the interval
    kv.maintain()
    assertEquals(kv.totalItems, 8)
    kv.maintain()
    assertEquals(kv.totalItems, 3)
    assert(!kv.sweepBacklog)
    val sweeps1 = kv.sweeps
    kv.maintain()
    assertEquals(kv.sweeps, sweeps1, "no backlog: back to the interval")
    assertEquals(kv.sweepVisited, 25L, "each sweep visited only what it removed")
    // the composed store uses the default cap
    val s = running()
    try assertEquals(s.rt.store.maxSweepRemovals, MemoryKeyValueStore.DefaultMaxSweepRemovals)
    finally s.close()
  }
}
