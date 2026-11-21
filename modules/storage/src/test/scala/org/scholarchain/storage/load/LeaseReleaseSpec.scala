package org.scholarchain.storage.load

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-04 item 1 (Phase 14 human gate follow-up "the loader does not release its 900 s run lease
  * on exit"): a load that is stopped (the batch dispatcher's `--max-seconds` cancels the loader
  * thread with an interrupt) releases the run lease it holds, so the next run need not wait for the
  * lease to expire; a release never frees a lease another loader holds; a crash (a port throws on a
  * thread that is not interrupted) keeps the lease until it expires, as before (the adversarial
  * P7LoaderContentionSpec test 5 relies on that). All over the in-memory fakes with the stand-in
  * embedder (not rag's).
  */
class LeaseReleaseSpec extends FunSuite {

  private val Lease: Long = settings().leaseSeconds

  /** Every test leaves the test thread uninterrupted. */
  override def afterEach(context: AfterEach): Unit = { Thread.interrupted(); () }

  private def vec(r: LoadReport) =
    entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)

  private def runStep(f: Fakes): Option[Item] = ledgerItem(f, RunLedger.RunStep)
  private def owner(f: Fakes): Option[String] = runStep(f).flatMap(_.string(RunLedger.LeaseOwner))
  private def status(f: Fakes): Option[String] = runStep(f).flatMap(_.string(Tables.Status))

  private def otherLoader(f: Fakes, now: java.time.Instant = Now): RunLoader =
    loader(f, settings(now = now).copy(loaderId = "test-loader-2"))

  /** The stand-in embedder, with `onCall(n)` run before call `n` (1-based). */
  private final class Hooked(onCall: Int => Unit) extends Embedder {
    var calls = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(t: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      onCall(calls)
      HashEmbedder.embed(t)
    }
  }

  /** Runs `body`; returns the InterruptedException it threw (munit's `intercept` matches NonFatal
    * throwables only, and InterruptedException is not one).
    */
  private def interruptedBy(body: => LoadReport): Option[InterruptedException] =
    try { body; None }
    catch { case e: InterruptedException => Some(e) }

  /** A KeyValueStore that refuses every call made while the calling thread is interrupted, as the
    * AWS SDK aborts a call on an interrupted thread; otherwise `inner`.
    */
  private final class AbortsWhenInterrupted(inner: KeyValueStore) extends KeyValueStore {
    var aborted = 0
    private def gate[A](op: => Either[StorageError, A]): Either[StorageError, A] =
      if (Thread.currentThread().isInterrupted) {
        aborted += 1; Left(StorageError.Transient("dynamodb", "aborted: the thread is interrupted"))
      } else op
    def put(table: String, item: Item, condition: PutCondition) =
      gate(inner.put(table, item, condition))
    def get(table: String, key: ItemKey) = gate(inner.get(table, key))
    def batchGet(table: String, keys: Vector[ItemKey]) = gate(inner.batchGet(table, keys))
    def batchPut(table: String, items: Vector[Item]) = gate(inner.batchPut(table, items))
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = gate(inner.query(table, partition, sortPrefix, limit, startAfter))
  }

  /** The dispatcher's second interrupt (`pool.shutdownNow()` after `fut.cancel(true)`, BatchMain)
    * arriving DURING the first put that `isRelease` matches: the flag is set inside the call and
    * the call fails, as the AWS SDK aborts it. Every other call goes to `inner`.
    */
  private final class SecondInterruptDuring(inner: KeyValueStore, isRelease: Item => Boolean)
      extends KeyValueStore {
    var fired = 0
    def put(table: String, item: Item, condition: PutCondition) =
      if (fired == 0 && isRelease(item)) {
        fired += 1
        Thread.currentThread().interrupt()
        Left(StorageError.Transient("dynamodb", "aborted: interrupted during the call"))
      } else inner.put(table, item, condition)
    def get(table: String, key: ItemKey) = inner.get(table, key)
    def batchGet(table: String, keys: Vector[ItemKey]) = inner.batchGet(table, keys)
    def batchPut(table: String, items: Vector[Item]) = inner.batchPut(table, items)
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = inner.query(table, partition, sortPrefix, limit, startAfter)
  }

  /** `inner`, with a put refused with `refuse(item)` (when it answers) before it reaches `inner`.
    */
  private final class PutFilter(inner: KeyValueStore, refuse: Item => Option[StorageError])
      extends KeyValueStore {
    def put(table: String, item: Item, condition: PutCondition) =
      refuse(item).map(Left(_)).getOrElse(inner.put(table, item, condition))
    def get(table: String, key: ItemKey) = inner.get(table, key)
    def batchGet(table: String, keys: Vector[ItemKey]) = inner.batchGet(table, keys)
    def batchPut(table: String, items: Vector[Item]) = inner.batchPut(table, items)
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = inner.query(table, partition, sortPrefix, limit, startAfter)
  }

  /** A put that frees the run lease (the run step without a lease owner). */
  private def runRelease(i: Item): Boolean =
    i.string("step").contains(RunLedger.RunStep) && i.string(RunLedger.LeaseOwner).isEmpty

  /** A put that frees the graph-writer lease (the graph-writer item without a lease owner). */
  private def graphRelease(i: Item): Boolean =
    i.string("artifactType").contains(Tables.GraphWriterType) &&
      i.string(Tables.LeaseOwnerAttr).isEmpty

  /** `f.graph`, with `onSubmit(n)` run before submit `n` (1-based). */
  private final class HookedGraph(f: Fakes, onSubmit: Int => Unit) extends GraphBulkLoader {
    var submits = 0
    def submit(request: GraphLoadRequest) = {
      submits += 1; onSubmit(submits); f.graph.submit(request)
    }
    def status(loadId: String) = f.graph.status(loadId)
    override def listLoads(limit: Int) = f.graph.listLoads(limit)
  }

  private def graphLeaseOwner(f: Fakes): Option[String] =
    graphWriterItem(f).flatMap(_.string(Tables.LeaseOwnerAttr))

  // ---- P15-WO-04a (review P15-WO-04 findings 3 and 4) -----------------------------------------

  test(
    "finding 3: a second interrupt during the run-lease release (the put is aborted) is answered by one more release; the lease is freed"
  ) {
    val base = seeded()
    val second = new SecondInterruptDuring(base.tables, runRelease)
    val tables = new AbortsWhenInterrupted(second)
    val e = new Hooked(n => if (n == 1) throw new InterruptedException("--max-seconds"))
    val thrown = interruptedBy(
      new RunLoader(base.ports.copy(tables = tables), settings(), new RecordingSleeper)
        .load(location, fullInputs.copy(embedder = Some(e)))
    )
    assertEquals(thrown.map(_.getMessage), Some("--max-seconds"))
    assertEquals(second.fired, 1, "the second interrupt hit the first release attempt")
    assert(Thread.interrupted(), "the second interrupt is kept for the caller")
    assertEquals((status(base), owner(base)), (Some(RunLedger.Partial), None), runStep(base))
    assertEquals(otherLoader(base).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test(
    "finding 3: a second interrupt during the graph-writer release (real sleeper: the retry wait throws) is answered by one more release; both leases are freed"
  ) {
    val base = seeded()
    val second = new SecondInterruptDuring(base.tables, graphRelease)
    val tables = new AbortsWhenInterrupted(second)
    val graph = new HookedGraph(base, n => if (n == 1) throw new InterruptedException("stop"))
    val thrown = interruptedBy(
      new RunLoader(base.ports.copy(tables = tables, graph = graph), settings(), Sleeper.real)
        .load(location, fullInputs)
    )
    assertEquals(thrown.map(_.getMessage), Some("stop"))
    assertEquals(second.fired, 1, "the second interrupt hit the first graph-writer release")
    Thread.interrupted()
    assertEquals(graphLeaseOwner(base), None, graphWriterItem(base))
    assertEquals((status(base), owner(base)), (Some(RunLedger.Partial), None), runStep(base))
    assertEquals(otherLoader(base).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test(
    "finding 3: RunLoader.releasing sends a release once more only when an interrupt arrived during a failed attempt; the flag is kept"
  ) {
    val no = LoadRefusal(RefusalCode.STORAGE_FAILURE, "t", "x")
    var calls = 0
    // success: one attempt, even when an interrupt arrives during it
    assertEquals(
      RunLoader.releasing { calls += 1; Thread.currentThread().interrupt(); Right(1) },
      Right(1)
    )
    assertEquals(calls, 1)
    assert(Thread.interrupted(), "the interrupt that arrived is kept")
    // a failure without an interrupt: not repeated
    calls = 0
    assertEquals(RunLoader.releasing { calls += 1; Left(no) }, Left(no))
    assertEquals(calls, 1)
    assert(!Thread.interrupted())
    // a failure while an interrupt arrived: one more attempt, with the flag cleared
    calls = 0
    var flagSeen = Vector.empty[Boolean]
    val r = RunLoader.releasing {
      calls += 1
      flagSeen :+= Thread.currentThread().isInterrupted
      if (calls == 1) { Thread.currentThread().interrupt(); Left(no) }
      else Right(2)
    }
    assertEquals((r, calls, flagSeen), (Right(2), 2, Vector(false, false)))
    assert(Thread.interrupted())
    // an InterruptedException from the first attempt: one more attempt; a third never happens
    calls = 0
    val r2 = RunLoader.releasing[Int] {
      calls += 1
      if (calls == 1) throw new InterruptedException("retry wait") else Left(no)
    }
    assertEquals((r2, calls), (Left(no), 2))
    assert(Thread.interrupted())
    // set before: cleared for the attempt, set again after
    Thread.currentThread().interrupt()
    calls = 0
    assertEquals(
      RunLoader.releasing { calls += 1; Right(Thread.currentThread().isInterrupted) },
      Right(false)
    )
    assertEquals(calls, 1)
    assert(Thread.interrupted())
  }

  test(
    "finding 4: a load interrupted in the Neptune phase (thrown) releases the graph-writer lease and the run lease; another loader completes at once"
  ) {
    val f = seeded()
    val graph = new HookedGraph(f, n => if (n == 1) throw new InterruptedException("--max-seconds"))
    val thrown = interruptedBy(
      new RunLoader(f.ports.copy(graph = graph), settings(), new RecordingSleeper)
        .load(location, fullInputs)
    )
    assertEquals(thrown.map(_.getMessage), Some("--max-seconds"))
    assertEquals(graph.submits, 1)
    assertEquals(graphLeaseOwner(f), None, graphWriterItem(f))
    assertEquals(
      graphWriterItem(f).flatMap(_.string(Tables.HighWaterRunIdAttr)),
      Some(RunId),
      "the high-water mark stays"
    )
    assertEquals((status(f), owner(f)), (Some(RunLedger.Partial), None), runStep(f))
    assertEquals(otherLoader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test(
    "finding 4: an interrupt a Neptune call swallows (flag kept) stops the load at the next renewal; both leases are released"
  ) {
    val f = seeded()
    val graph = new HookedGraph(f, n => if (n == 1) Thread.currentThread().interrupt())
    val r1 = new RunLoader(f.ports.copy(graph = graph), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assert(Thread.interrupted(), "the loader leaves the interrupt flag set for its caller")
    assertEquals(r1.status, RunStatus.PARTIAL, r1.refusal)
    assert(r1.refusal.exists(_.contains("INTERRUPTED")), r1.refusal)
    assertEquals(graphLeaseOwner(f), None, graphWriterItem(f))
    assertEquals((status(f), owner(f)), (Some(RunLedger.Partial), None), runStep(f))
    assertEquals(otherLoader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test(
    "finding 4: a renewal that fails with a storage error while the lease is still held releases it PARTIAL; another loader starts at once"
  ) {
    val base = seeded()
    // The first put of the run step with a lease owner is the acquisition; every later one (each
    // renewal) is refused with a permanent storage error before it reaches the store.
    var leased = 0
    val tables = new PutFilter(
      base.tables,
      item =>
        if (
          item.string("step").contains(RunLedger.RunStep) &&
          item.string(RunLedger.LeaseOwner).isDefined
        ) {
          leased += 1
          Option.when(leased > 1)(StorageError.Invalid("injected: the renewal put failed"))
        } else None
    )
    val r1 = new RunLoader(base.ports.copy(tables = tables), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assert(leased >= 2, s"a renewal was attempted: $leased")
    assertEquals(r1.status, RunStatus.PARTIAL, r1.refusal)
    assert(
      r1.refusal.exists(r =>
        r.contains("STORAGE_FAILURE") && r.contains("the lease was still held and is released")
      ),
      r1.refusal
    )
    assertEquals((status(base), owner(base)), (Some(RunLedger.Partial), None), runStep(base))
    // no 900 s wait: the next loader takes the run at the same instant
    assertEquals(otherLoader(base).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test(
    "a load interrupted in the embedder (--max-seconds) releases the run lease; another loader completes at once"
  ) {
    val f = seeded()
    val e = new Hooked(n => if (n == 1) throw new InterruptedException("--max-seconds"))
    val thrown = interruptedBy(loader(f).load(location, fullInputs.copy(embedder = Some(e))))
    assertEquals(thrown.map(_.getMessage), Some("--max-seconds"), "the interrupt is not swallowed")
    assertEquals((status(f), owner(f)), (Some(RunLedger.Partial), None), runStep(f))
    // no 900 s wait: a second loader takes the run at the same instant and completes it
    val r2 = otherLoader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
  }

  test(
    "an interrupt a port swallows (flag kept) stops the load at the next renewal; the lease is released even though the store aborts calls of an interrupted thread"
  ) {
    val base = seeded()
    val tables = new AbortsWhenInterrupted(base.tables)
    val e = new Hooked(n => if (n == 1) Thread.currentThread().interrupt())
    val r1 = new RunLoader(base.ports.copy(tables = tables), settings(), new RecordingSleeper)
      .load(location, fullInputs.copy(embedder = Some(e)))
    assert(Thread.interrupted(), "the loader leaves the interrupt flag set for its caller")
    assertEquals(r1.status, RunStatus.PARTIAL, r1.refusal)
    assert(r1.refusal.exists(_.contains("interrupted")), r1.refusal)
    assertEquals(vec(r1).status, EntryStatus.FAILED, vec(r1).detail)
    val c = vec(r1).vectorBatches.get
    assertEquals(c.left, c.planned - 1, "no embedding batch after the interrupted one is started")
    assertEquals((status(base), owner(base)), (Some(RunLedger.Partial), None), runStep(base))
    val r2 = otherLoader(base).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
  }

  test(
    "a real --max-seconds stop: the dispatcher cancels the loader thread (real sleeper) and the lease is released before the thread ends"
  ) {
    val f = seeded()
    val entered = new CountDownLatch(1)
    val ended = new CountDownLatch(1)
    val e = new Hooked(n =>
      if (n == 1) { entered.countDown(); Thread.sleep(60000) } // interrupted by cancel(true)
    )
    val pool = Executors.newSingleThreadExecutor()
    try {
      val fut = pool.submit(new Runnable {
        def run(): Unit =
          try {
            new RunLoader(f.ports, settings(), Sleeper.real)
              .load(location, fullInputs.copy(embedder = Some(e))); ()
          } catch { case _: InterruptedException => () }
          finally ended.countDown()
      })
      assert(entered.await(60, TimeUnit.SECONDS), "the load reached the embedder")
      fut.cancel(true)
      // BatchMain waits StopWaitMs (10 s) for the family thread after cancelling it
      assert(ended.await(10, TimeUnit.SECONDS), "the loader thread ended after the interrupt")
    } finally { pool.shutdownNow(); () }
    assertEquals((status(f), owner(f)), (Some(RunLedger.Partial), None), runStep(f))
    assertEquals(otherLoader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
  }

  test("a stopped loader never releases a lease another loader took over (thrown interrupt)") {
    val f = seeded()
    val later = Now.plusSeconds(Lease + 1)
    var taken: Option[LedgerEntry] = None
    val e = new Hooked(n =>
      if (n == 1) {
        val hash = runStep(f).flatMap(_.string(Tables.ContentHash)).get
        val b = new RunLedger(
          f.tables,
          physical(Tables.RunLedger),
          () => later,
          RetryPolicy.Default,
          new RecordingSleeper
        )
        taken = b.acquire(RunId, hash, "test-loader-2", Lease).toOption
        throw new InterruptedException("--max-seconds")
      }
    )
    assert(interruptedBy(loader(f).load(location, fullInputs.copy(embedder = Some(e)))).isDefined)
    val b = taken.getOrElse(fail("the takeover did not happen"))
    assertEquals(owner(f), Some("test-loader-2"))
    assertEquals(runStep(f).flatMap(_.long(Tables.Version)), Some(b.version), "nothing written")
    assertEquals(runStep(f).flatMap(_.long(RunLedger.LeaseExpiresAt)), b.leaseExpiresAt)
  }

  test("a loader whose renewal finds another holder leaves that lease untouched") {
    val f = seeded()
    val later = Now.plusSeconds(Lease + 1)
    var taken: Option[LedgerEntry] = None
    val e = new Hooked(n =>
      if (n == 1) {
        val hash = runStep(f).flatMap(_.string(Tables.ContentHash)).get
        val b = new RunLedger(
          f.tables,
          physical(Tables.RunLedger),
          () => later,
          RetryPolicy.Default,
          new RecordingSleeper
        )
        taken = b.acquire(RunId, hash, "test-loader-2", Lease).toOption
      }
    )
    val r1 = loader(f).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals(r1.status, RunStatus.PARTIAL)
    assert(r1.refusal.exists(_.contains("LEASE_LOST")), r1.refusal)
    val b = taken.getOrElse(fail("the takeover did not happen"))
    assertEquals(owner(f), Some("test-loader-2"))
    assertEquals(runStep(f).flatMap(_.long(Tables.Version)), Some(b.version), "nothing written")
  }

  test(
    "a crash (a port throws on a thread that is not interrupted) keeps the lease until it expires, as before"
  ) {
    val f = seeded()
    val e = new Hooked(n => if (n == 1) throw new LinkageError("process died"))
    val died =
      try { loader(f).load(location, fullInputs.copy(embedder = Some(e))); None }
      catch { case x: LinkageError => Some(x) }
    assertEquals(died.map(_.getMessage), Some("process died"))
    assertEquals(owner(f), Some(LoaderId))
    val refused = otherLoader(f).load(location, fullInputs)
    assertEquals(refused.status, RunStatus.REFUSED)
    val r2 = otherLoader(f, Now.plusSeconds(Lease + 1)).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
  }

  // ---- RunLedger.releaseHeld: conditional on the holder token ---------------------------------

  test("releaseHeld frees the holder's lease, also after a renewal it did not see acknowledged") {
    val f = fakes()
    val now = Now
    val l = new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => now,
      RetryPolicy.Default,
      new RecordingSleeper
    )
    val a = l.acquire(RunId, "sha256:m", "loader-a", 600).fold(r => fail(r.toString), identity)
    // the renewal was stored, but the holder kept `a` (its answer was lost)
    val a2 = l.renew(a, 600).fold(r => fail(r.toString), identity)
    assertEquals(l.release(a, RunLedger.Partial, "").left.map(_.code), Left(RefusalCode.LEASE_LOST))
    val done = l.releaseHeld(a, RunLedger.Partial, "stopped").fold(r => fail(r.toString), identity)
    assertEquals(
      done.map(e => (e.status, e.version, e.leaseOwner, e.leaseExpiresAt, e.detail)),
      Some((RunLedger.Partial, a2.version + 1, None, None, "stopped"))
    )
    // the freed lease is taken at once by another loader
    assert(l.acquire(RunId, "sha256:m", "loader-b", 600).isRight)
  }

  test("releaseHeld never frees another holder's lease, a freed lease, or a COMPLETED run step") {
    val f = fakes()
    var now = Now
    val l = new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => now,
      RetryPolicy.Default,
      new RecordingSleeper
    )
    def stored = l.get(RunId, RunLedger.RunStep).toOption.flatten
    val a = l.acquire(RunId, "sha256:m", "loader-a", 600).fold(r => fail(r.toString), identity)
    now = Now.plusSeconds(601)
    val b = l.acquire(RunId, "sha256:m", "loader-b", 600).fold(r => fail(r.toString), identity)
    val before = f.tables.mutations
    assertEquals(l.releaseHeld(a, RunLedger.Partial, "a stops"), Right(None))
    assertEquals(stored, Some(b), "b's lease is untouched")
    assertEquals(f.tables.mutations, before, "nothing written")
    // b releases; a's late release finds a freed lease and writes nothing
    val freed = l.releaseHeld(b, RunLedger.Partial, "b stops").toOption.flatten.get
    assertEquals(l.releaseHeld(a, RunLedger.Partial, "a again"), Right(None))
    assertEquals(stored, Some(freed))
    // a COMPLETED run step is never moved back
    val c = l.acquire(RunId, "sha256:m", "loader-c", 600).fold(r => fail(r.toString), identity)
    val completed = l.release(c, RunLedger.Completed, "").fold(r => fail(r.toString), identity)
    assertEquals(l.releaseHeld(c, RunLedger.Partial, "late"), Right(None))
    assertEquals(stored, Some(completed))
    // an entry without a lease owner is no holder
    assertEquals(l.releaseHeld(completed, RunLedger.Partial, ""), Right(None))
  }

  test(
    "releaseHeld sent again after its own release was stored (answer lost) finds that release and writes nothing"
  ) {
    val f = fakes()
    val l = new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => Now,
      RetryPolicy.Default,
      new RecordingSleeper
    )
    def stored = l.get(RunId, RunLedger.RunStep).toOption.flatten
    val a = l.acquire(RunId, "sha256:m", "loader-a", 600).fold(r => fail(r.toString), identity)
    val first = l.releaseHeld(a, RunLedger.Partial, "stopped").toOption.flatten.get
    val before = f.tables.mutations
    assertEquals(l.releaseHeld(a, RunLedger.Partial, "stopped"), Right(Some(first)))
    assertEquals(f.tables.mutations, before, "nothing written")
    // another outcome is not this holder's release: nothing is claimed and nothing written
    assertEquals(l.releaseHeld(a, RunLedger.Partial, "other detail"), Right(None))
    assertEquals(l.releaseHeld(a, RunLedger.Completed, "stopped"), Right(None))
    assertEquals(stored, Some(first))
  }
}
