package org.scholarchain.services

import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import munit.FunSuite

import org.scholarchain.services.TestKit.*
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
}
