package org.scholarchain.services.app

import java.util.concurrent.{
  Callable,
  Executors,
  FutureTask,
  ScheduledExecutorService,
  ScheduledFuture,
  Semaphore,
  ThreadFactory,
  TimeUnit
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

/** The in-process bounded queue and worker pool of human decision D3 (no SQS or Step Functions in
  * this phase). At most `workers` workflows run at once and at most `queueCapacity` more wait;
  * admission takes one of `workers + queueCapacity` permits BEFORE anything is written, so a full
  * runner refuses a query (429 `QUEUE_FULL`) without leaving a job or idempotency record behind. A
  * permit is returned when the task finishes, or at once when it is cancelled before it started. A
  * watchdog thread runs the job deadlines and the reconciliation of refused job writes.
  *
  * Shutdown (`drain`) stops admission, cancels every task that has not started, gives running tasks
  * up to a bound to finish, then interrupts them (finding 12).
  */
final class WorkflowRunner(val workers: Int, val queueCapacity: Int) {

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
  private val watchdog: ScheduledExecutorService =
    Executors.newSingleThreadScheduledExecutor(factory("services-watchdog"))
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

  /** Runs `body` on the watchdog thread after `delayMs`; `None` once the runner is stopped. */
  def schedule(delayMs: Long)(body: () => Unit): Option[ScheduledFuture[?]] =
    try
      Some(
        watchdog.schedule(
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
    * then interrupts what is left. Returns true when every task ended within the bound. The
    * watchdog keeps running (the caller settles jobs, then calls `shutdown`).
    */
  def drain(boundMs: Long): Boolean = {
    stopped.set(true)
    live.forEach(s => if (!s.hasStarted) s.cancel(false))
    pool.shutdown()
    val clean = pool.awaitTermination(math.max(0L, boundMs), TimeUnit.MILLISECONDS)
    if (!clean) pool.shutdownNow()
    clean
  }

  def shutdown(): Unit = {
    stopped.set(true)
    pool.shutdownNow()
    watchdog.shutdownNow()
  }
}
