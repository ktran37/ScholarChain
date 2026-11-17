package org.scholarchain.services.app

import java.util.concurrent.{
  Callable,
  Executors,
  FutureTask,
  ScheduledFuture,
  ScheduledThreadPoolExecutor,
  Semaphore,
  ThreadFactory,
  TimeUnit
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

/** The in-process bounded queue and worker pool of human decision D3 (no SQS or Step Functions in
  * this phase). At most `workers` workflows run at once and at most `queueCapacity` more wait;
  * admission takes one of `workers + queueCapacity` permits BEFORE anything is written, so a full
  * runner refuses a query (429 `QUEUE_FULL`) without leaving a job or idempotency record behind. A
  * permit is returned when the task finishes, or at once when it is cancelled before it started.
  *
  * Two small schedulers (P10-repair-02, LOW 9): `schedule` runs job deadlines, `scheduleReconcile`
  * the reconciliation of refused job writes. Both do store I/O, so a slow reconcile never delays a
  * deadline, and each has `deadlineThreads` threads so one slow move does not hold every timer. A
  * cancelled timer is removed from its queue at once (`setRemoveOnCancelPolicy(true)`).
  *
  * Shutdown (`drain`) stops admission, cancels every task that has not started, gives running tasks
  * up to a bound to finish, then interrupts them (finding 12).
  */
final class WorkflowRunner(
    val workers: Int,
    val queueCapacity: Int,
    timerThreads: Int = 2
) {

  private def factory(prefix: String): ThreadFactory = new ThreadFactory {
    private val n = new AtomicInteger(0)
    def newThread(r: Runnable): Thread = {
      val t = new Thread(r, s"$prefix-${n.incrementAndGet()}")
      t.setDaemon(true)
      t
    }
  }

  private val permits = new Semaphore(workers + queueCapacity)
  private val running = new AtomicInteger(0)
  private val pool = Executors.newFixedThreadPool(workers, factory("services-workflow"))
  private def scheduler(prefix: String): ScheduledThreadPoolExecutor = {
    val e = new ScheduledThreadPoolExecutor(math.max(1, timerThreads), factory(prefix))
    e.setRemoveOnCancelPolicy(true)
    e
  }
  private val watchdog = scheduler("services-watchdog")
  private val reconciler = scheduler("services-reconcile")
  private val stopped = new AtomicBoolean(false)
  private val live = java.util.concurrent.ConcurrentHashMap.newKeySet[Slot]()

  /** One admitted task. */
  final class Slot private[WorkflowRunner] (body: () => Unit)
      extends FutureTask[Unit](new Callable[Unit] { def call(): Unit = body() }) {
    private val started = new AtomicBoolean(false)
    private val released = new AtomicBoolean(false)
    private def release(): Unit = if (released.compareAndSet(false, true)) permits.release()
    def hasStarted: Boolean = started.get
    override def run(): Unit =
      if (started.compareAndSet(false, true)) {
        running.incrementAndGet()
        try super.run()
        finally { running.decrementAndGet(); release(); live.remove(this) }
      }
    override protected def done(): Unit =
      if (isCancelled && !started.get) { release(); live.remove(this) }
  }

  /** Admits and starts `body`, or `None` when the runner is full or stopped. */
  def trySubmit(body: () => Unit): Option[Slot] =
    if (stopped.get || !permits.tryAcquire()) None
    else {
      val slot = new Slot(body)
      live.add(slot)
      try { pool.execute(slot); Some(slot) }
      catch {
        case _: java.util.concurrent.RejectedExecutionException =>
          slot.cancel(false); None
      }
    }

  /** Runs the deadline `body` on a watchdog thread after `delayMs`; `None` once stopped. */
  def schedule(delayMs: Long)(body: () => Unit): Option[ScheduledFuture[?]] =
    on(watchdog, delayMs, body)

  /** Runs the reconcile `body` on a reconcile thread after `delayMs`; `None` once stopped. */
  def scheduleReconcile(delayMs: Long)(body: () => Unit): Option[ScheduledFuture[?]] =
    on(reconciler, delayMs, body)

  /** Timers waiting in both schedulers (operations and tests; cancelled timers are removed). */
  def timersWaiting: Int = watchdog.getQueue.size + reconciler.getQueue.size

  private def on(
      ex: ScheduledThreadPoolExecutor,
      delayMs: Long,
      body: () => Unit
  ): Option[ScheduledFuture[?]] =
    try
      Some(
        ex.schedule(
          new Runnable {
            def run(): Unit = try body()
            catch { case scala.util.control.NonFatal(_) => () }
          },
          math.max(0L, delayMs),
          TimeUnit.MILLISECONDS
        )
      )
    catch { case _: java.util.concurrent.RejectedExecutionException => None }

  /** Admitted tasks that have not finished (running plus waiting). */
  def inFlight: Int = workers + queueCapacity - permits.availablePermits()

  def runningCount: Int = running.get

  def queuedCount: Int = math.max(0, inFlight - runningCount)

  def isRunning: Boolean = !stopped.get && !pool.isShutdown

  def isStopped: Boolean = stopped.get

  /** Stops admission, cancels every task not yet started, waits up to `boundMs` for running tasks,
    * then runs `beforeInterrupt` and interrupts what is left. Returns true when every task ended
    * within the bound. The watchdog keeps running (the caller settles jobs, then calls `shutdown`).
    * `beforeInterrupt` lets the caller record its decision for the tasks it is about to interrupt
    * before they can react to the interrupt (Phase 11 repair 21).
    */
  def drain(boundMs: Long, beforeInterrupt: () => Unit = () => ()): Boolean = {
    stopped.set(true)
    live.forEach(s => if (!s.hasStarted) s.cancel(false))
    pool.shutdown()
    val clean = pool.awaitTermination(math.max(0L, boundMs), TimeUnit.MILLISECONDS)
    if (!clean) {
      try beforeInterrupt()
      finally { pool.shutdownNow(); () }
    }
    clean
  }

  def shutdown(): Unit = {
    stopped.set(true)
    pool.shutdownNow()
    watchdog.shutdownNow()
    reconciler.shutdownNow()
    ()
  }
}
