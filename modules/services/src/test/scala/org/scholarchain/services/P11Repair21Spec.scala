package org.scholarchain.services

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables}

/** Phase 11 repair 21: one rule decides a job's terminal state, whatever order the store accepts
  * the competing writes in. Before the deadline the first terminal decision is in force, and it
  * stands only if its write lands before the deadline; at the deadline TIMED_OUT replaces any
  * decision whose write has not landed (finding 2; shutdown's FAILED NOT_READY likewise, unless
  * TIMED_OUT is already in force); after it no other decision is written or reconciled
  * (`QueryService.decisions`). A write already sent to the store when its decision is replaced can
  * still land first.
  *
  * Before this repair every terminal decision whose write the store refused started its own
  * reconcile loop (`reconcileBaseMs` doubling to `reconcileMaxMs`, on two reconcile threads). After
  * a deadline the job then had two loops, the deadline's TIMED_OUT and the worker's FAILED or
  * SUCCEEDED, and the loop that happened to run first after the store recovered decided the
  * terminal state. That is the full-suite failure of R4-1 (`ReviewRound4Spec.scala:122`: one job
  * FAILED `DOWNSTREAM_TIMEOUT` after the waiter had answered 504 `WORKFLOW_TIMEOUT`, "new key").
  *
  * Each test drives the store with a `RecoveryGate`: every terminal job write is refused until the
  * test releases it; after that the gate lets the `favoured` status land first if any writer still
  * tries to write it (the store recovering exactly between two writers' attempts, in the order that
  * loses the race). The favoured status is the one the old code could record wrongly, so each test
  * failed before the repair on every run and passes after it on every run; nothing depends on which
  * reconcile thread runs first.
  */
class P11Repair21Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val JobTable = "scholarchain-local-query-job"
  private val Terminal = Set("SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED")
  private val Grace = 30000L

  /** Terminal job writes: all refused while blocked. Once released, a terminal write whose status
    * is not `favoured` is refused until a `favoured` write was let through or `boundMs` has passed
    * since the release; every write after that lands.
    */
  final class RecoveryGate(favoured: String, boundMs: Long) {
    private val releasedAt = new AtomicReference[Option[Long]](None)
    private val favouredLanded = new AtomicBoolean(false)
    private val attempts = new ConcurrentLinkedQueue[String]()
    def release(): Unit = { releasedAt.compareAndSet(None, Some(System.nanoTime())); () }
    def refuse(status: String): Boolean = {
      attempts.add(status)
      releasedAt.get match {
        case None                          => true
        case Some(_) if status == favoured => favouredLanded.set(true); false
        case Some(at)                      =>
          !(favouredLanded.get || System.nanoTime() - at > boundMs * 1000000L)
      }
    }
    def seen: Vector[String] = attempts.asScala.toVector
  }

  private def jobs(s: Running): Vector[QueryJobRecord] =
    s.rt.store
      .items(JobTable)
      .map(i => QueryJobRecord.fromItem(i).fold(e => fail(e.message), identity))

  /** A service whose terminal job writes go through `gate`. */
  private def gated(
      gate: RecoveryGate,
      adjust: ServiceSettings => ServiceSettings,
      wrapGraph: GraphQuery => GraphQuery = identity,
      graceMs: Long = 0L
  ): Running = {
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust = adjust,
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f },
      wrapGraph = wrapGraph,
      syncWaitGraceMs = graceMs
    )
    st.get.failPut = (t, i) =>
      t == JobTable && i.string(Tables.Status).filter(Terminal).exists(gate.refuse)
    s
  }

  /** The R4-1 settings: a short deadline and fast reconcile loops. */
  private def short(deadlineMs: Long): ServiceSettings => ServiceSettings =
    _.copy(
      syncDeadlineMs = deadlineMs,
      asyncDeadlineMs = deadlineMs,
      breakerFailures = 1000,
      reconcileBaseMs = 50,
      reconcileMaxMs = 200
    )

  /** A graph call that takes 3 s: the deadline always comes first. */
  private val slowGraph: GraphQuery => GraphQuery = x =>
    new GraphQuery {
      def run(q: ParameterizedQuery) = { Thread.sleep(3000); x.run(q) }
    }

  private def settled(s: Running, gate: RecoveryGate): Vector[QueryJobRecord] = {
    assert(waitFor(20000)(jobs(s).forall(_.state.terminal)), s"${jobs(s)} ${gate.seen}")
    jobs(s)
  }

  /** The deadline decided first, the worker's late FAILED retries just as the store recovers. */
  private def deadlineFirst(graceMs: Long, key: String): Unit = {
    // a 500 ms sync deadline, a 3 s graph call. The deadline decides TIMED_OUT; the interrupted
    // worker then decides FAILED (DOWNSTREAM_TIMEOUT, its graph call was cut short). Both writes
    // are refused. The gate then lets a FAILED write land first if any writer still tries one:
    // before the repair the worker's own reconcile loop did, so the job ended FAILED and the key
    // replayed DOWNSTREAM_TIMEOUT, contradicting the first answer
    val gate = new RecoveryGate(favoured = "FAILED", boundMs = 3000)
    val s = gated(gate, short(500), slowGraph, graceMs)
    try {
      val keyed = Vector("Idempotency-Key" -> key)
      val body = ujson.Obj("question" -> BryantMetrics)
      val r = s.post("/v1/query", body, headers = keyed)
      assertErrorShape(r, 504, "WORKFLOW_TIMEOUT")
      assertEquals(
        r.json("message").str,
        "the workflow did not finish within its deadline" + QueryService.KeyUsedUpSuffix
      )
      // the worker has made its own late decision before the store recovers
      assert(waitFor(10000)(s.rt.runner.runningCount == 0), "the worker did not end")
      gate.release()
      val js = settled(s, gate)
      assert(js.forall(_.state == JobState.TIMED_OUT), s"$js ${gate.seen}")
      assert(js.forall(_.error.map(_.code).contains("WORKFLOW_TIMEOUT")), js.toString)
      // the key replays what the first answer promised: the timeout, not a downstream failure
      val replay = s.post("/v1/query", body, headers = keyed)
      assertErrorShape(replay, 504, "WORKFLOW_TIMEOUT")
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assertEquals(replay.json("retryable").bool, false)
      assert(waitFor(5000)(s.rt.services.queries.reconcilingJobs == 0), "a reconcile loop is left")
    } finally s.close()
  }

  test(
    "R21-1: the deadline watchdog's TIMED_OUT is recorded even when the store recovers just as the worker's late FAILED write retries"
  ) {
    deadlineFirst(graceMs = Grace, key = "r21-watchdog")
  }

  test(
    "R21-2: the waiter's own timeout is recorded even when the store recovers just as the worker's late FAILED write retries"
  ) {
    deadlineFirst(graceMs = 0L, key = "r21-waiter")
  }

  test(
    "R21-3: a worker result still unrecorded at the deadline loses to TIMED_OUT even when the store recovers just as the worker's write retries"
  ) {
    // the worker answers well inside the deadline but its SUCCEEDED write is refused: the waiter
    // says the outcome is still being recorded. The deadline then decides TIMED_OUT (finding 2: the
    // stored record decides, whatever the worker did). The gate lets a SUCCEEDED write land first
    // if any writer still tries one: before the repair the worker's reconcile loop did, so the job
    // ended SUCCEEDED or TIMED_OUT depending on which loop ran first after the store recovered
    val gate = new RecoveryGate(favoured = "SUCCEEDED", boundMs = 3000)
    val s = gated(gate, short(1500))
    try {
      val key = Vector("Idempotency-Key" -> "r21-worker-first")
      val body = ujson.Obj("question" -> BryantMetrics)
      val r = s.post("/v1/query", body, headers = key)
      assert(r.status >= 500, r.body)
      assert(r.json("message").str.endsWith(QueryService.OutcomePendingSuffix), r.body)
      assert(gate.seen.contains("SUCCEEDED"), gate.seen.toString)
      // the deadline has decided (its TIMED_OUT write was refused too)
      assert(waitFor(10000)(gate.seen.contains("TIMED_OUT")), gate.seen.toString)
      gate.release()
      val js = settled(s, gate)
      assertEquals(js.map(_.state), Vector(JobState.TIMED_OUT), s"$js ${gate.seen}")
      // the same key returns the recorded outcome, as the first answer said
      val replay = s.post("/v1/query", body, headers = key)
      assertErrorShape(replay, 504, "WORKFLOW_TIMEOUT")
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assert(waitFor(5000)(s.rt.services.queries.reconcilingJobs == 0), "a reconcile loop is left")
    } finally s.close()
  }

  test(
    "R21-4: shutdown records the deadline's TIMED_OUT that is still being reconciled, not FAILED NOT_READY"
  ) {
    // reconcile loops wait 60 s, so the shutdown pass is the only writer once the store recovers:
    // before the repair it wrote FAILED NOT_READY over the deadline's decision
    val gate = new RecoveryGate(favoured = "FAILED", boundMs = 0)
    val s = gated(
      gate,
      _.copy(
        syncDeadlineMs = 500,
        asyncDeadlineMs = 500,
        breakerFailures = 1000,
        reconcileBaseMs = 60000,
        reconcileMaxMs = 60000
      ),
      slowGraph
    )
    try {
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      assert(waitFor(10000)(gate.seen.contains("TIMED_OUT")), gate.seen.toString)
      assert(waitFor(10000)(s.rt.runner.runningCount == 0), "the worker did not end")
      assert(jobs(s).forall(!_.state.terminal), jobs(s).toString)
      gate.release()
      s.rt.stop()
      val js = jobs(s)
      assertEquals(js.map(_.state), Vector(JobState.TIMED_OUT), s"$js ${gate.seen}")
      assertEquals(js.flatMap(_.error.map(_.code)), Vector("WORKFLOW_TIMEOUT"))
    } finally s.close()
  }

  test(
    "R21-5: shutdown's FAILED NOT_READY is recorded even when the interrupted worker's FAILED write is attempted first"
  ) {
    // shutdown interrupts the running workflow; the worker then decides FAILED DOWNSTREAM_TIMEOUT
    // (its graph call was cut short). The store holds the first NOT_READY write until another
    // FAILED write has been attempted (at most 1.5 s): before the repair the worker's reconcile
    // loop wrote its FAILED DOWNSTREAM_TIMEOUT first, so the shutdown pass found the job terminal
    // (the R4-1 and finding 12 shutdown tests, which assume NOT_READY, failed under load with the
    // first version of this repair, whose shutdown pass preferred the worker's pending decision)
    val gate = new java.util.concurrent.CountDownLatch(1)
    val otherFailed = new java.util.concurrent.CountDownLatch(1)
    val held = new AtomicBoolean(false)
    val codes = new ConcurrentLinkedQueue[String]()
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust = _.copy(
        workers = 1,
        syncDeadlineMs = 20000,
        asyncDeadlineMs = 20000,
        shutdownDrainMs = 300,
        reconcileBaseMs = 50,
        reconcileMaxMs = 200
      ),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f },
      wrapGraph = x =>
        new GraphQuery {
          def run(q: ParameterizedQuery) = {
            gate.await(30, java.util.concurrent.TimeUnit.SECONDS); x.run(q)
          }
        }
    )
    st.get.beforePut = (t, i) =>
      if (t == JobTable && i.string(Tables.Status).contains("FAILED")) {
        val code = QueryJobRecord.fromItem(i).toOption.flatMap(_.error).map(_.code).getOrElse("")
        codes.add(code)
        if (code != "NOT_READY") otherFailed.countDown()
        else if (held.compareAndSet(false, true)) {
          if (otherFailed.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS))
            Thread.sleep(100) // let the other write land first
        }
      }
    try {
      assertEquals(s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous")).status, 202)
      assert(waitFor(10000)(s.rt.runner.runningCount == 1), "the workflow did not start")
      assert(waitFor(10000)(jobs(s).exists(_.state == JobState.RUNNING)), jobs(s).toString)
      s.rt.stop()
      val js = jobs(s)
      val seen = codes.asScala.toVector
      assertEquals(js.map(_.state), Vector(JobState.FAILED), s"$js $seen")
      assertEquals(js.flatMap(_.error.map(_.code)), Vector("NOT_READY"), s"$js $seen")
    } finally { gate.countDown(); s.close() }
  }
}
