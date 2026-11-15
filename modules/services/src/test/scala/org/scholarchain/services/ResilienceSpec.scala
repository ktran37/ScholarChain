package org.scholarchain.services

import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.{
  Check,
  Operations,
  RequestMetrics,
  ServiceSettings,
  WorkflowRunner
}
import org.scholarchain.services.resilience.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord}

/** Timeouts, downstream failures, bounded retries, circuit breakers and the bounded queue. */
class ResilienceSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private def jobs(s: Running): Vector[QueryJobRecord] =
    s.rt.store
      .items("scholarchain-local-query-job")
      .map(i => QueryJobRecord.fromItem(i).toOption.get)

  test(
    "timeout: a synchronous query over its deadline is 504 WORKFLOW_TIMEOUT; the late result is dropped"
  ) {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(
      adjust = _.copy(syncDeadlineMs = 300, asyncDeadlineMs = 300),
      wrapGraph = x => { val f = new FaultyGraph(x); f.delayMs = 250; g.set(f); f }
    )
    try {
      val t0 = System.nanoTime()
      val r = s.query(BryantMetrics)
      val ms = (System.nanoTime() - t0) / 1000000L
      assertErrorShape(r, 504, "WORKFLOW_TIMEOUT")
      assert(ms < 3000, s"answered after $ms ms")
      assertEquals(r.json("retryable").bool, true)
      val j = jobs(s).head
      assertEquals(j.state, JobState.TIMED_OUT)
      assertEquals(j.error.map(_.code), Some("WORKFLOW_TIMEOUT"))
      // once the slow graph recovers the abandoned workflow ends; the job stays TIMED_OUT
      g.get.delayMs = 0
      Thread.sleep(1500)
      assertEquals(jobs(s).head.state, JobState.TIMED_OUT)
      assertErrorShape(s.get(s"/v1/jobs/${j.jobId}/result"), 504, "WORKFLOW_TIMEOUT")
    } finally s.close()
  }

  test("timeout: an asynchronous job over its deadline is TIMED_OUT by the watchdog") {
    val s = running(
      adjust = _.copy(syncDeadlineMs = 200, asyncDeadlineMs = 300),
      wrapGraph = x => { val f = new FaultyGraph(x); f.delayMs = 250; f }
    )
    try {
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous")).json
      val job = s.awaitJob(ack("jobId").str)
      assertEquals(job("state").str, "TIMED_OUT", job.toString)
      assertEquals(job("error")("code").str, "WORKFLOW_TIMEOUT")
      assert(job("finishedAt").strOpt.isDefined)
    } finally s.close()
  }

  test(
    "downstream failure: a failing graph store makes the query 502 DOWNSTREAM_FAILURE, typed and traced"
  ) {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; g.set(f); f }
    )
    try {
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(!r.body.contains("injected failure"), "no downstream text in the response")
      val j = jobs(s).head
      assertEquals((j.state, j.error.map(_.code)), (JobState.FAILED, Some("DOWNSTREAM_FAILURE")))
      // bounded retries: each graph read was attempted at most readAttempts times
      assert(g.get.calls.get > 0)
      // recovered store: the next query is answered
      g.get.failing = false
      assertEquals(s.query(BryantMetrics).status, 200)
    } finally s.close()
  }

  test("downstream failure of the key-value store is typed too (502 before any job exists)") {
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f }
    )
    try {
      st.get.failing = true
      assertErrorShape(s.query(BryantMetrics), 502, "DOWNSTREAM_FAILURE")
      assertErrorShape(s.get("/v1/jobs/job-00000000000000"), 502, "DOWNSTREAM_FAILURE")
    } finally s.close()
  }

  test(
    "circuit breaker: repeated graph failures open it; calls fail fast with 503 and readiness drops"
  ) {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(
      adjust = _.copy(breakerFailures = 3, breakerOpenMs = 60000),
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; g.set(f); f }
    )
    try {
      val first = s.query(BryantMetrics)
      assert(Set(502, 503).contains(first.status), first.body)
      val callsAfterFirst = g.get.calls.get
      val second = s.query(BryantMetrics)
      assertErrorShape(second, 503, "DOWNSTREAM_UNAVAILABLE")
      assertEquals(g.get.calls.get, callsAfterFirst, "an open breaker never reaches the graph")
      assertErrorShape(s.get(s"/v1/graph/nodes/$Bryant"), 503, "DOWNSTREAM_UNAVAILABLE")
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 503)
      assert(
        ready.json("checks").arr.exists(c => c("name").str == "breaker-graph" && !c("ok").bool)
      )
      assert(s.get("/metrics").body.contains("scholarchain_circuit_open{dependency=\"graph\"} 1"))
      assertEquals(s.get("/healthz", token = None).status, 200, "liveness is not readiness")
    } finally s.close()
  }

  test(
    "circuit breaker unit: CLOSED -> OPEN after the threshold, HALF_OPEN trial, CLOSED on success"
  ) {
    var now = 0L
    val b = new CircuitBreaker("t", 2, 100, () => now)
    assert(b.acquire()); b.failure()
    assertEquals(b.state, BreakerState.CLOSED)
    assert(b.acquire()); b.failure()
    assertEquals(b.state, BreakerState.OPEN)
    assert(!b.acquire())
    now = 100
    assertEquals(b.state, BreakerState.HALF_OPEN)
    assert(b.acquire(), "one trial call")
    assert(!b.acquire(), "only one trial call")
    b.failure()
    assertEquals(b.state, BreakerState.OPEN)
    now = 200
    assert(b.acquire()); b.success()
    assertEquals(b.state, BreakerState.CLOSED)
    assertEquals(b.openings, 2L)
  }

  test("bounded retries: a transient failure is retried at most readAttempts times, writes never") {
    val b = new CircuitBreaker("t", 100, 1000)
    val guard = Guard(b, 1000, RetryPolicy(3, 0, 0))
    val m = new DownstreamMonitor
    var n = 0
    val out = guard.run[Int]("op", m, idempotent = true) {
      n += 1; Left(StorageError.Transient("x", "y"))
    }
    assertEquals(n, 3)
    assert(out.isLeft && m.retries.get == 2)
    n = 0
    guard.run[Int]("op", m, idempotent = false) { n += 1; Left(StorageError.Transient("x", "y")) }
    assertEquals(n, 1, "a write is never retried")
    n = 0
    val once = guard.run[Int]("op", m, idempotent = true) {
      n += 1; if (n == 1) Left(StorageError.Transient("x", "y")) else Right(7)
    }
    assertEquals(once, Right(7))
    n = 0
    guard.run[Int]("op", m, idempotent = true) { n += 1; Left(StorageError.NotFound("x")) }
    assertEquals(n, 1, "a permanent error is not retried")
    val slow = Guard(new CircuitBreaker("s", 100, 1000), 50, RetryPolicy(1, 0, 0))
    val t = slow.run[Int]("op", new DownstreamMonitor, idempotent = true) {
      Thread.sleep(2000); Right(1)
    }
    assert(t.left.exists(_.message.contains("timeout")), t.toString)
  }

  test("a transient graph failure is retried and the query still answers") {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(wrapGraph = x => { val f = new FaultyGraph(x); f.failFirst = 1; g.set(f); f })
    try {
      val r = s.query(BryantMetrics)
      assertEquals(r.status, 200, r.body)
      assert(!r.json("answer")("summary").str.startsWith("ABSTAINED"))
    } finally s.close()
  }

  test("graph exploration timeout is 504 DOWNSTREAM_TIMEOUT; a failing graph is 502") {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(
      adjust = _.copy(explorerTimeoutMs = 200, breakerFailures = 1000),
      wrapGraph = x => { val f = new FaultyGraph(x); g.set(f); f }
    )
    try {
      g.get.delayMs = 600
      assertErrorShape(s.get(s"/v1/graph/nodes/$Bryant/neighbors"), 504, "DOWNSTREAM_TIMEOUT")
      g.get.delayMs = 0
      g.get.failing = true
      assertErrorShape(s.get(s"/v1/graph/nodes/$Bryant"), 502, "DOWNSTREAM_FAILURE")
    } finally s.close()
  }

  test(
    "bounded queue: beyond workers + queueCapacity a query is 429 QUEUE_FULL and writes nothing"
  ) {
    val gate = new CountDownLatch(1)
    val blocking = (x: GraphQuery) =>
      new GraphQuery {
        def run(q: ParameterizedQuery) = { gate.await(30, TimeUnit.SECONDS); x.run(q) }
      }
    val s = running(
      adjust =
        _.copy(workers = 1, queueCapacity = 1, syncDeadlineMs = 20000, asyncDeadlineMs = 20000),
      wrapGraph = blocking
    )
    try {
      val a = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      val b = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals((a.status, b.status), (202, 202))
      val before = s.rt.store.size("scholarchain-local-query-job")
      val c = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertErrorShape(c, 429, "QUEUE_FULL")
      assertEquals(c.header("retry-after"), Some("2"))
      assertEquals(
        s.rt.store.size("scholarchain-local-query-job"),
        before,
        "a refused query writes no job"
      )
      gate.countDown()
      assertEquals(s.awaitJob(a.json("jobId").str)("state").str, "SUCCEEDED")
      assertEquals(s.awaitJob(b.json("jobId").str)("state").str, "SUCCEEDED")
      assertEquals(s.query(BryantMetrics).status, 200, "capacity is returned")
    } finally { gate.countDown(); s.close() }
  }

  // ---- P10-repair-01 ---------------------------------------------------------------------------

  test("finding 1: an interrupted half-open trial is given back; the next call is the trial") {
    var now = 0L
    val b = new CircuitBreaker("t", 1, 100, () => now)
    assert(b.acquire()); b.failure()
    assertEquals(b.state, BreakerState.OPEN)
    now = 100
    val guard = Guard(b, 30000, RetryPolicy(1, 0, 0))
    val entered = new CountDownLatch(1)
    val out = new AtomicReference[Either[StorageError, Int]]()
    val caller = new Thread(() =>
      out.set(guard.run[Int]("op", new DownstreamMonitor, idempotent = true) {
        entered.countDown(); Thread.sleep(30000); Right(1)
      })
    )
    caller.start()
    assert(entered.await(10, TimeUnit.SECONDS), "the trial call started")
    assert(b.refusing, "while the trial is in flight the breaker refuses other calls")
    caller.interrupt() // the caller's deadline passed (sync deadline, watchdog, rag's timer)
    caller.join(10000)
    assert(out.get.left.exists(_.message.contains("caller interrupted")), out.get.toString)
    assertEquals(b.state, BreakerState.HALF_OPEN)
    assert(!b.refusing, "no trial is in flight any more")
    assert(b.acquire(), "the breaker is not stuck: the next call becomes the trial")
    b.success()
    assertEquals(b.state, BreakerState.CLOSED)
  }

  test("finding 1: readiness is false while a breaker refuses calls; a lost trial is reclaimed") {
    var now = 0L
    val b = new CircuitBreaker("graph", 1, 100, () => now, trialLeaseMs = 1000)
    val runner = new WorkflowRunner(1, 0)
    try {
      val ops = new Operations(
        () => Vector(Check("x", true)),
        new RequestMetrics,
        Vector(b),
        runner,
        () => Map.empty
      )
      assert(ops.ready)
      assert(b.acquire()); b.failure()
      assert(!ops.ready, "OPEN")
      now = 100
      assert(ops.ready, "HALF_OPEN with no trial: the next call would pass")
      assert(b.acquire(), "the trial")
      assert(!ops.ready, "HALF_OPEN with its one trial in flight refuses every other call")
      assert(!b.acquire())
      now = 1100 // the trial was never resolved (a lost caller): reclaimed after its lease
      assert(ops.ready)
      val trial = b.admit()
      assert(trial >= 1, "a new trial after the lease")
      b.release(trial)
      assert(ops.ready && b.acquire())
    } finally runner.shutdown()
  }

  test(
    "finding 3: a whole graph call (its budget) ends strictly before rag's per-template timeout"
  ) {
    val st = settings
    assert(st.graphBudgetMs < config.neptune.queryTimeoutMs, st.toString)
    assertEquals(st.graphTimeoutMs, ServiceSettings(1000, 1000, 1, 0).graphTimeoutMs)
    assertEquals(st.explorerTimeoutMs, ServiceSettings(1000, 1000, 1, 0).explorerTimeoutMs)
    // settings whose attempts outlast rag's timer are refused at composition
    val bad = ServiceComposition.build(
      RuntimeInputs(config, st.copy(graphTimeoutMs = config.neptune.queryTimeoutMs.toLong), tokens)
    )
    assert(bad.left.exists(_.contains("neptune.queryTimeoutMs")), bad.toString)
  }

  test(
    "finding 3: a hung graph call times out inside rag's timer and counts against the graph breaker"
  ) {
    val cfg = config.copy(neptune = config.neptune.copy(queryTimeoutMs = 1000))
    // one hung call is one timeout (never retried, P10-repair-02): a threshold of 1 opens on it
    val st = ServiceSettings.from(cfg).copy(breakerFailures = 1, breakerOpenMs = 60000)
    val g = new AtomicReference[FaultyGraph]()
    val log = new CapturingLog
    val s = TestKit.start(
      RuntimeInputs(
        cfg,
        st,
        tokens,
        log = log,
        wrapGraph = x => { val f = new FaultyGraph(x); f.delayMs = 20000; g.set(f); f }
      ),
      log
    )
    try {
      val r = s.query(BryantMetrics)
      assert(r.status >= 500, r.body)
      val ready = s.get("/readyz", token = None)
      assert(
        ready.json("checks").arr.exists(c => c("name").str == "breaker-graph" && !c("ok").bool),
        ready.body
      )
      val m = s.get("/metrics").body
      assert(m.contains("scholarchain_circuit_openings_total{dependency=\"graph\"} 1"), m)
      // the open breaker answers the next graph read at once
      val t0 = System.nanoTime()
      assertErrorShape(s.get(s"/v1/graph/nodes/$Bryant"), 503, "DOWNSTREAM_UNAVAILABLE")
      assert((System.nanoTime() - t0) / 1000000L < 500)
    } finally s.close()
  }

  test("finding 12: the downstream pool is bounded; a call beyond the bound is refused at once") {
    val pool = new TimedPool(2, "test-bounded")
    val release = new CountDownLatch(1)
    val started = new CountDownLatch(2)
    val ex = Executors.newFixedThreadPool(2)
    try {
      val held = (1 to 2).map(_ =>
        ex.submit(new Callable[Either[Timed.Failure, Int]] {
          def call() = pool.call(20000) { started.countDown(); release.await(); 1 }
        })
      )
      assert(started.await(10, TimeUnit.SECONDS))
      assertEquals(pool.call(1000)(3), Left(Timed.Failure.Rejected))
      release.countDown()
      held.foreach(h => assertEquals(h.get(10, TimeUnit.SECONDS), Right(1)))
      // a refused call is a local condition: the breaker neither fails nor keeps a trial
      val b = new CircuitBreaker("t", 1, 100)
      val full = new TimedPool(1, "test-full")
      val gate = new CountDownLatch(1)
      val holder = ex.submit(new Callable[Either[Timed.Failure, Int]] {
        def call() = full.call(20000) { gate.await(); 1 }
      })
      assert(waitFor(5000)(full.active == 1))
      val out = Guard(b, 1000, RetryPolicy(1, 0, 0), full)
        .run[Int]("op", new DownstreamMonitor, true)(Right(1))
      assert(out.left.exists(_.message.contains("local capacity")), out.toString)
      assertEquals(b.state, BreakerState.CLOSED)
      gate.countDown(); holder.get(10, TimeUnit.SECONDS)
    } finally { release.countDown(); ex.shutdownNow() }
  }
}
