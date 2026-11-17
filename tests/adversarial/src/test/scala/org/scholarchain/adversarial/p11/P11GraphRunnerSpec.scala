package org.scholarchain.adversarial.p11

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.VerificationStatus
import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.runtime.*
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.storage.api.*

/** P11-REPAIR-08 (test-engineer), task 3b: review finding P11-R1-11 (rag-engineer P11-REPAIR-01:
  * `GraphCallRunner`, the bounded executor behind `BoundedGraph`) re-tested under CONCURRENT load
  * with a graph port that blocks and ignores every interrupt (a Neptune client stuck in
  * non-interruptible I/O). rag's module test (`P11Repair01TypedSpec`) drives one caller thread and
  * a bound of 2; this suite adds:
  *   - 32 caller threads on a dedicated runner: the port never runs more than the bound at once,
  *     the executor never has more threads, every call past the bound fails fast as
  *     `GRAPH_SATURATED` without reaching the port, and after the port is released every slot
  *     returns and the same runner answers again;
  *   - a storm of calls with a 1 ms timeout (cancel before start, cancel while running): no slot
  *     leaks;
  *   - the real `CollaborationWorkflow` on the SHARED runner (`BoundedGraph.Shared`, 128 slots)
  *     over the Phase 7 sample graph: saturated, a question abstains in bounded time and states
  *     nothing; released, the workflow answers again.
  * Inputs: rag's vendored Phase 7 sample (`RuntimeFixtures`), synthetic researcher IDs.
  */
class P11GraphRunnerSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  /** Blocks until `release` and ignores interrupts while `stuck`; else delegates (or returns no
    * rows). Counts the calls running at once.
    */
  final class StuckGraph(inner: Option[GraphQuery]) extends GraphQuery {
    @volatile var stuck: Boolean = true
    val release = new CountDownLatch(1)
    val entered = new AtomicInteger(0)
    val running = new AtomicInteger(0)
    val peak = new AtomicInteger(0)
    val interrupts = new AtomicInteger(0)
    def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
      val now = running.incrementAndGet()
      peak.accumulateAndGet(now, math.max)
      try {
        if (stuck) {
          entered.incrementAndGet()
          var done = false
          while (!done)
            try { release.await(120, TimeUnit.SECONDS); done = true }
            catch { case _: InterruptedException => interrupts.incrementAndGet() }
        }
        inner.fold[Either[StorageError, Vector[Map[String, GraphValue]]]](Right(Vector.empty))(
          _.run(q)
        )
      } finally running.decrementAndGet()
    }
  }

  private def threadsNamed(name: String): Int =
    Thread.getAllStackTraces.keySet.asScala.count(t => t.isAlive && t.getName == name)

  private val Params: Map[String, GraphValue] =
    Map(
      "researcherIds" -> GraphValue.GList(Vector(GraphValue.GString("orcid:0000-0001-5024-6613")))
    )

  private def waitUntil(ms: Long)(cond: => Boolean): Boolean = Svc.waitFor(ms)(cond)

  test(
    "P11-R08-3b-1: 32 concurrent callers on a runner of 4 over an interrupt-ignoring graph: at most 4 port calls and 4 threads, the rest GRAPH_SATURATED fast without reaching the port; released, every slot returns and the runner answers again"
  ) {
    val Bound = 4
    val name = "p11-r08-3b1-graph"
    val runner = new GraphCallRunner(Bound, name)
    val port = new StuckGraph(None)
    val callers = Executors.newFixedThreadPool(32)
    try {
      val futures = (1 to 32).map { _ =>
        callers.submit(() => {
          val g = new BoundedGraph(port, 150, () => System.nanoTime(), runner)
          (1 to 5).map { _ =>
            val t0 = System.nanoTime()
            val r = g.run(GraphTemplates.ResearcherById, Params, 10)
            (r, (System.nanoTime() - t0) / 1000000L)
          }.toVector -> g.records
        })
      }
      val out = futures.map(_.get(60, TimeUnit.SECONDS)).toVector
      val results = out.flatMap(_._1)
      val records = out.flatMap(_._2)
      val timeouts = results.count(_._1.left.exists(_.contains("GRAPH_TIMEOUT")))
      val saturated = results.filter(_._1.left.exists(_.contains("GRAPH_SATURATED")))
      println(
        s"P11 PROVENANCE 3b-1: calls=${results.size} timeouts=$timeouts saturated=${saturated.size} " +
          s"portEntered=${port.entered.get} portPeak=${port.peak.get} runnerThreads=${runner.threads} " +
          s"namedThreads=${threadsNamed(name)} inFlight=${runner.inFlight} interrupts=${port.interrupts.get} " +
          s"slowestSaturatedMs=${saturated.map(_._2).maxOption.getOrElse(0L)}"
      )
      assertEquals(results.size, 160)
      assert(results.forall(_._1.isLeft), results.filter(_._1.isRight).take(3).toString)
      // exactly the bound reached the port; each timed out and kept its slot (ignored interrupt)
      assertEquals(port.entered.get, Bound)
      assert(port.peak.get <= Bound, s"${port.peak.get} port calls at once")
      assertEquals(timeouts, Bound)
      assertEquals(saturated.size, results.size - Bound)
      assert(runner.threads <= Bound, s"${runner.threads} executor threads")
      assert(threadsNamed(name) <= Bound, s"${threadsNamed(name)} threads named $name")
      assertEquals(runner.inFlight, Bound)
      // fast fail: a saturated call never waits for the timeout
      assert(saturated.forall(_._2 < 100L), saturated.map(_._2).sorted.takeRight(5).toString)
      // every failure is recorded with the outcome services classify on, with a fixed text
      assertEquals(records.size, 160)
      assert(records.forall(_.outcome == "TIMEOUT_OR_FAILURE"), records.take(3).toString)
      assert(
        results.forall(
          _._1.left.exists(_.startsWith(GraphTemplates.ResearcherById.name + ": GRAPH_"))
        ),
        results.take(3).toString
      )
      // released: the stalled bodies end, every slot returns
      port.stuck = false
      port.release.countDown()
      assert(waitUntil(5000)(runner.inFlight == 0), s"inFlight=${runner.inFlight} after release")
      assertEquals(port.running.get, 0)
      // recovery: the same runner serves 32 concurrent callers again, still within the bound
      val again = (1 to 32)
        .map(_ =>
          callers.submit(() =>
            new BoundedGraph(port, 2000, () => System.nanoTime(), runner)
              .run(GraphTemplates.ResearcherById, Params, 10)
          )
        )
        .map(_.get(60, TimeUnit.SECONDS))
      val refused = again.filter(_.isLeft)
      // with no stalled call left, a call is refused only while all 4 slots run (fast calls)
      assert(again.count(_.isRight) >= Bound, refused.take(3).toString)
      assert(
        refused.forall(_.left.exists(_.contains("GRAPH_SATURATED"))),
        refused.take(3).toString
      )
      assert(waitUntil(5000)(runner.inFlight == 0))
      assert(runner.threads <= Bound)
      val sequential =
        new BoundedGraph(port, 2000, () => System.nanoTime(), runner)
          .run(GraphTemplates.ResearcherById, Params, 10)
      assert(sequential.isRight, sequential.toString)
    } finally {
      port.release.countDown()
      callers.shutdownNow()
    }
  }

  test(
    "P11-R08-3b-2: 3,200 calls with a 1 ms timeout from 16 threads (cancelled before start or while running) leak no slot and no thread"
  ) {
    val Bound = 2
    val name = "p11-r08-3b2-graph"
    val runner = new GraphCallRunner(Bound, name)
    val bodies = new AtomicInteger(0)
    val peak = new AtomicInteger(0)
    object fast {
      def run(): Either[StorageError, Vector[Map[String, GraphValue]]] = {
        val n = bodies.incrementAndGet()
        peak.accumulateAndGet(n, math.max)
        try {
          Thread.sleep(1); Right(Vector.empty)
        } catch {
          case _: InterruptedException => Thread.currentThread().interrupt(); Right(Vector.empty)
        } finally bodies.decrementAndGet()
      }
    }
    val callers = Executors.newFixedThreadPool(16)
    try {
      val codes = (1 to 16)
        .map(_ =>
          callers.submit(() =>
            (1 to 200).map { _ =>
              runner.call(1)(fast.run()) match {
                case Left((code, _)) => code.toString
                case Right(_)        => "OK"
              }
            }.toVector
          )
        )
        .flatMap(_.get(120, TimeUnit.SECONDS))
        .groupBy(identity)
        .view
        .mapValues(_.size)
        .toMap
      println(
        s"P11 PROVENANCE 3b-2: outcomes=$codes peakBodies=${peak.get} threads=${runner.threads} inFlightAfter=${runner.inFlight}"
      )
      assertEquals(codes.values.sum, 3200)
      assert(codes.keySet.subsetOf(Set("OK", "GRAPH_TIMEOUT", "GRAPH_SATURATED")), codes.toString)
      assert(peak.get <= Bound, s"${peak.get} bodies at once")
      assert(waitUntil(3000)(runner.inFlight == 0), s"leaked slots: inFlight=${runner.inFlight}")
      assert(runner.threads <= Bound)
      assert(threadsNamed(name) <= Bound)
      // the runner still serves a normal call after the storm
      assert(
        runner.call(2000)(fast.run()).isRight
      )
    } finally callers.shutdownNow()
  }

  test(
    "P11-R08-3b-3: the real workflow on the shared runner over a stalled, interrupt-ignoring graph: the 128 shared slots fill, never more threads; then a question abstains in bounded time with no verified claim; released, the workflow answers again"
  ) {
    val shared = BoundedGraph.Shared
    val before = shared.inFlight
    assertEquals(before, 0, "the shared runner holds slots before the test")
    val base = RuntimeFixtures.config()
    val cfg = base.copy(neptune = base.neptune.copy(queryTimeoutMs = 200))
    val settings = RagSettings.from(cfg).fold(e => sys.error(e), identity)
    val sample = RuntimeFixtures.sampleGraph()
    val store = RuntimeFixtures.sampleStore(settings.tables)
    val port = new StuckGraph(Some(sample))
    def ask(): RagOutcome = {
      var t = 0L
      new CollaborationWorkflow(
        RagPorts(port, store, new LocalLanguageModel, None),
        settings,
        () => java.time.Instant.parse("2026-11-16T12:00:00Z"),
        () => { t += 1000000L; t }
      ).answer(RagRequest("p11-r08-3b3", Svc.BryantMetrics))
    }
    val callers = Executors.newFixedThreadPool(16)
    try {
      val end = System.nanoTime() + 60L * 1000000000L
      while (shared.inFlight < BoundedGraph.MaxInFlight && System.nanoTime() < end) {
        (1 to 16).map(_ => callers.submit(() => ask())).foreach(_.get(60, TimeUnit.SECONDS))
        assert(shared.threads <= BoundedGraph.MaxInFlight, s"${shared.threads} shared threads")
      }
      val named = threadsNamed("rag-graph-query")
      println(
        s"P11 PROVENANCE 3b-3: sharedInFlight=${shared.inFlight} sharedThreads=${shared.threads} named=$named " +
          s"portEntered=${port.entered.get} portPeak=${port.peak.get}"
      )
      assertEquals(shared.inFlight, BoundedGraph.MaxInFlight, "the shared slots did not fill")
      assert(shared.threads <= BoundedGraph.MaxInFlight, s"${shared.threads} threads")
      assert(named <= BoundedGraph.MaxInFlight, s"$named rag-graph-query threads")
      assert(port.peak.get <= BoundedGraph.MaxInFlight, s"${port.peak.get} port calls at once")
      // saturated: a question is answered at once (no call waits for its timeout), abstains and
      // states nothing as verified
      val entered = port.entered.get
      val t0 = System.nanoTime()
      val o = ask()
      val ms = (System.nanoTime() - t0) / 1000000L
      assert(o.abstained, o.response.answer.summary)
      assert(
        o.response.claims.forall(_.verificationStatus != VerificationStatus.VERIFIED),
        o.response.claims.toString
      )
      assert(o.audit.graphCalls.nonEmpty)
      assert(
        o.audit.graphCalls.forall(_.outcome == "TIMEOUT_OR_FAILURE"),
        o.audit.graphCalls.toString
      )
      assert(ms < 1000, s"a saturated question took $ms ms")
      assertEquals(port.entered.get, entered, "a saturated call reached the port")
      // released: every shared slot returns and the workflow answers again
      port.stuck = false
      port.release.countDown()
      assert(waitUntil(10000)(shared.inFlight == before), s"shared inFlight=${shared.inFlight}")
      val ok = ask()
      assert(!ok.abstained, ok.abstentionReason.toString)
      assert(ok.response.claims.exists(_.verificationStatus == VerificationStatus.VERIFIED))
    } finally {
      port.release.countDown()
      callers.shutdownNow()
      Svc.waitFor(10000)(BoundedGraph.Shared.inFlight == 0)
    }
  }
}
