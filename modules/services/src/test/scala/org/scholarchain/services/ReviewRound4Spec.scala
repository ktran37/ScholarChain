package org.scholarchain.services

import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables}

/** P10-repair-04 (code review round 4): the wording of a keyed synchronous query that times out
  * when the deadline watchdog cancels the workflow before the waiter's own timeout fires (R4-1),
  * and of a failed job read after a timeout versus outside one (R4-2). The watchdog is made to win
  * with the `syncWaitGraceMs` seam: the waiter waits 30 s past its deadline, so only the watchdog's
  * cancellation can end its wait in time.
  */
class ReviewRound4Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val JobTable = "scholarchain-local-query-job"
  private val Terminal = Set("SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED")
  private val Grace = 30000L

  private def jobs(s: Running): Vector[QueryJobRecord] =
    s.rt.store
      .items(JobTable)
      .map(i => QueryJobRecord.fromItem(i).fold(e => fail(e.message), identity))

  /** A sync query (500 ms deadline) whose workflow runs 3 s, while every terminal job write is
    * refused, so the TIMED_OUT write is still being reconciled when the response is formed. With
    * `blockReads` every job read fails from the moment the workflow starts.
    */
  private def timeoutScenario(
      graceMs: Long,
      blockReads: Boolean
  ): (Running, AtomicBoolean, AtomicBoolean) = {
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
            if (blockReads) readsBlocked.set(true)
            Thread.sleep(3000)
            x.run(q)
          }
        },
      syncWaitGraceMs = graceMs
    )
    val f = st.get
    f.failPut = (t, i) =>
      t == JobTable && blockTerminal.get && i.string(Tables.Status).exists(Terminal)
    f.failGet = t => t == JobTable && readsBlocked.get
    (s, blockTerminal, readsBlocked)
  }

  private def timed[A](body: => A): (A, Long) = {
    val t0 = System.nanoTime()
    val a = body
    (a, (System.nanoTime() - t0) / 1000000L)
  }

  private def shape(r: Resp): (Int, String, String, Boolean, Option[String]) =
    (
      r.status,
      r.json("error").str,
      r.json("message").str,
      r.json("retryable").bool,
      r.header("retry-after")
    )

  // ---- R4-1 ------------------------------------------------------------------------------------

  test(
    "R4-1: a keyed sync timeout ended by the deadline watchdog answers like the waiter's own timeout: 504 WORKFLOW_TIMEOUT, a new key"
  ) {
    val body = ujson.Obj("question" -> BryantMetrics)
    // the waiter's own timeout (no grace; the R3-3 path)
    val waiterWins = {
      val (s, _, _) = timeoutScenario(graceMs = 0, blockReads = false)
      try s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "r4-waiter"))
      finally s.close()
    }
    assertErrorShape(waiterWins, 504, "WORKFLOW_TIMEOUT")
    val (s, blockTerminal, _) = timeoutScenario(graceMs = Grace, blockReads = false)
    try {
      val key = Vector("Idempotency-Key" -> "r4-watchdog")
      val (r, ms) = timed(s.post("/v1/query", body, headers = key))
      // the waiter waits 30 s past the deadline: an answer well before that was ended by the
      // watchdog's cancellation, not by the waiter's own timeout
      assert(ms < 10000, s"answered after $ms ms")
      assertErrorShape(r, 504, "WORKFLOW_TIMEOUT")
      assertEquals(
        r.json("message").str,
        "the workflow did not finish within its deadline" + QueryService.KeyUsedUpSuffix
      )
      assert(!r.json("message").str.contains(QueryService.OutcomePendingSuffix), r.body)
      assertEquals(r.json("retryable").bool, true)
      assertEquals(r.header("retry-after"), Some("2"))
      assertEquals(shape(r), shape(waiterWins))
      assert(jobs(s).forall(!_.state.terminal), "the terminal write was still pending")
      // unkeyed: the plain timeout message, as before
      val (plain, plainMs) = timed(s.post("/v1/query", body))
      assert(plainMs < 10000, s"answered after $plainMs ms")
      assertErrorShape(plain, 504, "WORKFLOW_TIMEOUT")
      assertEquals(plain.json("message").str, "the workflow did not finish within its deadline")
      // once reconciled, the same key replays the recorded failure: "new key" was right
      blockTerminal.set(false)
      assert(waitFor(15000)(jobs(s).forall(_.state.terminal)), jobs(s).toString)
      assert(jobs(s).forall(_.state == JobState.TIMED_OUT), jobs(s).toString)
      val replay = s.post("/v1/query", body, headers = key)
      assertErrorShape(replay, 504, "WORKFLOW_TIMEOUT")
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assertEquals(replay.json("retryable").bool, false)
    } finally s.close()
  }

  test(
    "R4-1: shutdown cancelling a queued keyed sync query still answers 503 NOT_READY, never a timeout"
  ) {
    val gate = new CountDownLatch(1)
    val s = running(
      adjust = _.copy(
        workers = 1,
        queueCapacity = 2,
        syncDeadlineMs = 20000,
        asyncDeadlineMs = 20000,
        shutdownDrainMs = 1000
      ),
      wrapGraph = x =>
        new GraphQuery {
          def run(q: ParameterizedQuery) = { gate.await(30, TimeUnit.SECONDS); x.run(q) }
        },
      syncWaitGraceMs = Grace
    )
    val ex = Executors.newSingleThreadExecutor()
    try {
      assertEquals(s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous")).status, 202)
      assertEquals(s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous")).status, 202)
      val sync = ex.submit(new Callable[Resp] {
        def call() = s.post(
          "/v1/query",
          ujson.Obj("question" -> BryantMetrics),
          headers = Vector("Idempotency-Key" -> "r4-shutdown")
        )
      })
      assert(waitFor(10000)(jobs(s).size == 3), jobs(s).toString)
      s.rt.stop()
      val r = sync.get(10, TimeUnit.SECONDS)
      assertErrorShape(r, 503, "NOT_READY")
      assert(r.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), r.body)
      assertEquals(r.json("retryable").bool, true)
      assertEquals(r.header("retry-after"), Some("5"))
      val js = jobs(s)
      assert(js.forall(_.state == JobState.FAILED), js.toString)
      assert(js.forall(_.error.map(_.code).contains("NOT_READY")), js.toString)
    } finally { gate.countDown(); ex.shutdownNow(); s.close() }
  }

  test(
    "R4-1: a watchdog-ended sync timeout during shutdown answers like the waiter's own timeout (failed job read: a new key)"
  ) {
    val gate = new CountDownLatch(1)
    val st = new AtomicReference[FaultyStore]()
    val readsBlocked = new AtomicBoolean(false)
    val s = running(
      adjust = _.copy(
        syncDeadlineMs = 1500,
        asyncDeadlineMs = 1500,
        breakerFailures = 1000,
        shutdownDrainMs = 4000
      ),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f },
      wrapGraph = x =>
        new GraphQuery {
          def run(q: ParameterizedQuery) = {
            readsBlocked.set(true) // from here every job read fails
            gate.await(30, TimeUnit.SECONDS)
            x.run(q)
          }
        },
      syncWaitGraceMs = Grace
    )
    st.get.failGet = t => t == JobTable && readsBlocked.get
    val ex = Executors.newFixedThreadPool(2)
    try {
      val sync = ex.submit(new Callable[Resp] {
        def call() = s.post(
          "/v1/query",
          ujson.Obj("question" -> BryantMetrics),
          headers = Vector("Idempotency-Key" -> "r4-shutdown-watchdog")
        )
      })
      assert(waitFor(10000)(readsBlocked.get), "the workflow did not start")
      // shutdown starts before the 1.5 s deadline and drains for 4 s, so the watchdog fires (and
      // cancels the running slot) while the service is stopping
      val stopper = ex.submit(new Runnable { def run(): Unit = s.rt.stop() })
      assert(waitFor(5000)(s.rt.services.queries.isStopping), "shutdown did not start")
      val r = sync.get(20, TimeUnit.SECONDS)
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(r.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), r.body)
      assert(!r.json("message").str.contains(QueryService.OutcomePendingSuffix), r.body)
      stopper.get(20, TimeUnit.SECONDS)
    } finally { gate.countDown(); ex.shutdownNow(); s.close() }
  }

  // ---- R4-2 ------------------------------------------------------------------------------------

  test(
    "R4-2: a failed job read after a watchdog-ended sync timeout says a retry needs a new Idempotency-Key"
  ) {
    val (s, blockTerminal, readsBlocked) = timeoutScenario(graceMs = Grace, blockReads = true)
    try {
      val (r, ms) = timed(
        s.post(
          "/v1/query",
          ujson.Obj("question" -> BryantMetrics),
          headers = Vector("Idempotency-Key" -> "r4-watchdog-read-failed")
        )
      )
      assert(ms < 10000, s"answered after $ms ms")
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(r.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), r.body)
      assert(!r.json("message").str.contains(QueryService.OutcomePendingSuffix), r.body)
      assertEquals(r.json("retryable").bool, true)
      assertEquals(r.header("retry-after"), Some("2"))
      readsBlocked.set(false); blockTerminal.set(false)
      assert(waitFor(15000)(jobs(s).forall(_.state.terminal)), jobs(s).toString)
      assert(jobs(s).forall(_.state == JobState.TIMED_OUT), jobs(s).toString)
    } finally s.close()
  }

  test(
    "R4-2: a failed job read outside a timeout keeps the same-key wording, and the same key then returns the answer"
  ) {
    val st = new AtomicReference[FaultyStore]()
    val readsBlocked = new AtomicBoolean(false)
    val s = running(
      adjust = _.copy(syncDeadlineMs = 20000, asyncDeadlineMs = 20000, breakerFailures = 1000),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f }
    )
    val f = st.get
    // the SUCCEEDED write lands; from then on every job read fails (the outcome is recorded but
    // cannot be read back)
    f.failPut = (t, i) => {
      if (t == JobTable && i.string(Tables.Status).contains("SUCCEEDED")) readsBlocked.set(true)
      false
    }
    f.failGet = t => t == JobTable && readsBlocked.get
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val key = Vector("Idempotency-Key" -> "r4-read-failed")
      val r = s.post("/v1/query", body, headers = key)
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assert(r.json("message").str.endsWith(QueryService.OutcomePendingSuffix), r.body)
      assert(!r.json("message").str.contains(QueryService.KeyUsedUpSuffix), r.body)
      assertEquals(r.json("retryable").bool, true)
      assertEquals(r.header("retry-after"), Some("2"))
      assert(jobs(s).forall(_.state == JobState.SUCCEEDED), jobs(s).toString)
      // the wording was right: once reads work, a same-key retry returns the recorded answer
      readsBlocked.set(false)
      val replay = s.post("/v1/query", body, headers = key)
      assertEquals(replay.status, 200, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
    } finally s.close()
  }
}
