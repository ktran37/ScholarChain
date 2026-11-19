package org.scholarchain.services.resilience

import java.util.concurrent.{
  Callable,
  ExecutionException,
  RejectedExecutionException,
  SynchronousQueue,
  ThreadFactory,
  ThreadPoolExecutor,
  TimeUnit,
  TimeoutException
}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.util.control.NonFatal

import org.scholarchain.rag.llm.{
  ClientDescriptor,
  LanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.storage.api.*

enum BreakerState {
  case CLOSED, OPEN, HALF_OPEN
}

/** A consecutive-failure circuit breaker around one downstream dependency. CLOSED: calls pass;
  * `failureThreshold` consecutive failures open it. OPEN: calls are refused at once for `openMs`,
  * then one trial call is let through (HALF_OPEN); its success closes the breaker, its failure
  * opens it again, and an abandoned trial (the caller was interrupted, `release`) lets the next
  * call be the trial. A trial that is never resolved at all is reclaimed after `trialLeaseMs`, so
  * the breaker can never stay HALF_OPEN with a lost trial (P10-repair-01 finding 1). A refused call
  * never reaches the dependency.
  *
  * Every admitted call holds a ticket (`admit`): 0 for a call admitted while CLOSED, else the
  * generation of the half-open trial it is. `release(ticket)` gives a trial back only when it is
  * still the current trial, so a stale trial (reclaimed after its lease) that is released late can
  * never clear the flag of a newer trial and admit a second one (P10-repair-02, LOW 10).
  */
final class CircuitBreaker(
    val name: String,
    failureThreshold: Int,
    openMs: Long,
    nowMs: () => Long = () => System.nanoTime() / 1000000L,
    trialLeaseMs: Long = -1L
) {
  require(failureThreshold >= 1 && openMs >= 1)

  private val lease: Long = if (trialLeaseMs >= 1) trialLeaseMs else openMs

  private var st: BreakerState = BreakerState.CLOSED
  private var consecutive = 0
  private var openedAt = 0L
  private var trialInFlight = false
  private var trialStartedAt = 0L
  private var trialGeneration = 0L
  private val opened = new AtomicLong(0)

  def state: BreakerState = synchronized {
    if (st == BreakerState.OPEN && nowMs() - openedAt >= openMs) BreakerState.HALF_OPEN else st
  }

  /** True when a call made now would be refused (OPEN within `openMs`, or a live half-open trial in
    * flight). Readiness reports a refusing required breaker as not ready, and a refusing optional
    * one (`QueryRuntime.optionalBreakers`) as degraded (Phase 11 repair 03, P11-R1-09).
    */
  def refusing: Boolean = synchronized {
    st match {
      case BreakerState.CLOSED    => false
      case BreakerState.OPEN      => nowMs() - openedAt < openMs
      case BreakerState.HALF_OPEN => trialInFlight && nowMs() - trialStartedAt < lease
    }
  }

  /** Times the breaker has opened (a counter for `/metrics`). */
  def openings: Long = opened.get

  private def startTrial(): Long = {
    st = BreakerState.HALF_OPEN; trialInFlight = true; trialStartedAt = nowMs()
    trialGeneration += 1
    trialGeneration
  }

  /** The ticket of a call that may go to the dependency now: `Breaker.Refused` (-1) when refused, 0
    * for a call admitted while CLOSED, else the generation (>= 1) of the half-open trial it is.
    */
  def admit(): Long = synchronized {
    st match {
      case BreakerState.CLOSED => 0L
      case BreakerState.OPEN   =>
        if (nowMs() - openedAt >= openMs) startTrial() else CircuitBreaker.Refused
      case BreakerState.HALF_OPEN =>
        if (!trialInFlight || nowMs() - trialStartedAt >= lease) startTrial()
        else CircuitBreaker.Refused
    }
  }

  /** True when a call may go to the dependency now (`admit` without keeping the ticket). */
  def acquire(): Boolean = admit() != CircuitBreaker.Refused

  def success(): Unit = synchronized {
    consecutive = 0; trialInFlight = false; st = BreakerState.CLOSED
  }

  def failure(): Unit = synchronized {
    consecutive += 1
    trialInFlight = false
    if (st == BreakerState.HALF_OPEN || consecutive >= failureThreshold) {
      if (st != BreakerState.OPEN) opened.incrementAndGet()
      st = BreakerState.OPEN; openedAt = nowMs()
    }
  }

  /** The admitted call with `ticket` ended without an answer that says anything about the
    * dependency (its caller was interrupted, or the call could not be started locally): neither a
    * success nor a failure. A half-open trial is given back, so the next call becomes the trial;
    * only the CURRENT trial can be given back (a stale ticket changes nothing, LOW 10).
    */
  def release(ticket: Long): Unit = synchronized {
    if (st == BreakerState.HALF_OPEN && ticket >= 1 && ticket == trialGeneration)
      trialInFlight = false
  }
}

object CircuitBreaker {

  /** The ticket of a refused call. */
  val Refused: Long = -1L
}

/** Bounded retries: at most `maxAttempts` attempts (1 = no retry), exponential backoff from
  * `baseBackoffMs`, capped at `maxBackoffMs`. Only retryable failures of read calls are retried.
  */
final case class RetryPolicy(maxAttempts: Int, baseBackoffMs: Long, maxBackoffMs: Long) {
  require(maxAttempts >= 1 && maxAttempts <= 5 && baseBackoffMs >= 0 && maxBackoffMs >= 0)
  def backoff(attempt: Int): Long =
    math.min(maxBackoffMs, baseBackoffMs << math.min(attempt - 1, 10))
}

/** What happened to the downstream calls of one request (per request, never shared). */
final class DownstreamMonitor {
  val calls = new AtomicInteger(0)
  val failures = new AtomicInteger(0)
  val timeouts = new AtomicInteger(0)
  val refusedOpen = new AtomicInteger(0)
  val retries = new AtomicInteger(0)

  /** Calls refused locally because the bounded downstream pool was full (`Timed.Failure.Rejected`;
    * the dependency was never called). Counted as trouble: an abstention it causes is not an answer
    * (P10-repair-02, LOW 5).
    */
  val rejected = new AtomicInteger(0)

  def troubled: Boolean =
    failures.get > 0 || timeouts.get > 0 || refusedOpen.get > 0 || rejected.get > 0

  def snapshot: Map[String, Long] = Map(
    "downstreamCalls" -> calls.get.toLong,
    "downstreamFailures" -> failures.get.toLong,
    "downstreamTimeouts" -> timeouts.get.toLong,
    "circuitOpenRefusals" -> refusedOpen.get.toLong,
    "localRejections" -> rejected.get.toLong,
    "retries" -> retries.get.toLong
  )
}

/** Runs calls on a bounded pool of daemon threads and abandons (interrupts) a call after its
  * deadline. At most `maxThreads` calls run at once; a call beyond that is refused at once
  * (`Failure.Rejected`, nothing started) instead of creating a thread, so calls that ignore the
  * interrupt cannot grow the thread count without bound (finding 12).
  */
final class TimedPool(val maxThreads: Int, prefix: String) {
  require(maxThreads >= 1)

  private val pool = new ThreadPoolExecutor(
    0,
    maxThreads,
    30L,
    TimeUnit.SECONDS,
    new SynchronousQueue[Runnable](),
    new ThreadFactory {
      private val n = new AtomicInteger(0)
      def newThread(r: Runnable): Thread = {
        val t = new Thread(r, s"$prefix-${n.incrementAndGet()}")
        t.setDaemon(true)
        t
      }
    },
    new ThreadPoolExecutor.AbortPolicy()
  )

  /** Calls running now (operations and tests). */
  def active: Int = pool.getActiveCount

  def call[A](timeoutMs: Long)(body: => A): Either[Timed.Failure, A] =
    (try Right(pool.submit(new Callable[A] { def call(): A = body }))
    catch { case _: RejectedExecutionException => Left(Timed.Failure.Rejected) }) match {
      case Left(r)  => Left(r)
      case Right(f) =>
        try Right(f.get(timeoutMs, TimeUnit.MILLISECONDS))
        catch {
          case _: TimeoutException     => f.cancel(true); Left(Timed.Failure.TimedOut)
          case _: ExecutionException   => Left(Timed.Failure.Threw)
          case _: InterruptedException =>
            f.cancel(true); Thread.currentThread().interrupt(); Left(Timed.Failure.Interrupted)
          case NonFatal(_) => f.cancel(true); Left(Timed.Failure.Threw)
        }
    }
}

object Timed {

  enum Failure {
    case TimedOut, Threw, Interrupted, Rejected
  }

  /** The default pool (tests and callers without a runtime). */
  val shared: TimedPool = new TimedPool(256, "services-downstream")

  def call[A](timeoutMs: Long)(body: => A): Either[Failure, A] = shared.call(timeoutMs)(body)
}

/** The per-dependency resilience policy: per-call timeout, bounded retry, circuit breaker.
  *
  * `budgetMs` (optional) bounds the whole call, every attempt and backoff included: each attempt's
  * timeout is the smaller of `timeoutMs` and what is left of the budget, so a guarded call never
  * outlasts its budget. `retryTimeouts = false` never retries an attempt that timed out (it counts
  * once against the breaker); with a budget, a failed attempt is retried only when it failed fast,
  * that is when the budget left after the backoff is at least half of `timeoutMs` (P10-repair-02,
  * finding 3, human decision "No retry on timeout"). The graph guard uses both; the key-value and
  * semantic guards keep per-attempt timeouts and retry timeouts (no budget).
  */
final case class Guard(
    breaker: CircuitBreaker,
    timeoutMs: Long,
    retry: RetryPolicy,
    pool: TimedPool = Timed.shared,
    budgetMs: Option[Long] = None,
    retryTimeouts: Boolean = true
) {

  /** Runs one port call under the policy. Failures become `StorageError.Transient` with a fixed
    * message (never exception text). Non-retryable store answers (`NotFound`, `ConditionFailed`,
    * `Invalid`, `LimitExceeded`) mean the dependency answered: they count as a success for the
    * breaker and are returned unchanged.
    */
  def run[A](op: String, monitor: DownstreamMonitor, idempotent: Boolean)(
      call: => Either[StorageError, A]
  ): Either[StorageError, A] = {
    val attempts = if (idempotent) retry.maxAttempts else 1
    val deadline = budgetMs.map(b => System.nanoTime() + b * 1000000L)
    def leftMs: Long = deadline.fold(Long.MaxValue)(d => (d - System.nanoTime()) / 1000000L)
    def attempt(n: Int): Either[StorageError, A] = {
      val ticket = breaker.admit()
      if (ticket == CircuitBreaker.Refused) {
        monitor.refusedOpen.incrementAndGet()
        Left(StorageError.Transient(op, s"${breaker.name} circuit open"))
      } else {
        monitor.calls.incrementAndGet()
        val limitMs = math.max(1L, math.min(timeoutMs, leftMs))
        var timedOut = false
        // every acquired call is resolved exactly once: success, failure or release (finding 1)
        var resolved = false
        def resolve(f: => Unit): Unit = { resolved = true; f }
        val out: Either[StorageError, A] =
          try
            pool.call(limitMs)(call) match {
              case Left(Timed.Failure.TimedOut) =>
                timedOut = true
                resolve(breaker.failure()); monitor.timeouts.incrementAndGet()
                Left(StorageError.Transient(op, s"${breaker.name} timeout after $limitMs ms"))
              case Left(Timed.Failure.Interrupted) =>
                // the caller was cancelled (its deadline passed): not a downstream failure, but a
                // half-open trial must be given back or the breaker refuses every call (finding 1)
                resolve(breaker.release(ticket))
                Left(StorageError.Transient(op, "caller interrupted"))
              case Left(Timed.Failure.Rejected) =>
                // local thread bound reached: the dependency was never called (LOW 5: counted)
                resolve(breaker.release(ticket)); monitor.rejected.incrementAndGet()
                Left(StorageError.Transient(op, s"${breaker.name} local capacity exhausted"))
              case Left(Timed.Failure.Threw) =>
                resolve(breaker.failure()); monitor.failures.incrementAndGet()
                Left(StorageError.Transient(op, s"${breaker.name} call failed"))
              case Right(Left(e)) if e.retryable =>
                resolve(breaker.failure()); monitor.failures.incrementAndGet()
                Left(StorageError.Transient(op, s"${breaker.name} transient failure"))
              case Right(other) => resolve(breaker.success()); other
            }
          finally if (!resolved) breaker.release(ticket)
        out match {
          case Left(e)
              if e.retryable && n < attempts && (retryTimeouts || !timedOut) &&
                breaker.state != BreakerState.OPEN && !Thread.currentThread().isInterrupted &&
                (deadline.isEmpty || leftMs - retry.backoff(n) >= timeoutMs / 2) =>
            monitor.retries.incrementAndGet()
            val pause = retry.backoff(n)
            if (pause > 0) Thread.sleep(pause)
            attempt(n + 1)
          case other => other
        }
      }
    }
    attempt(1)
  }
}

/** `GraphQuery` under a `Guard` (reads only, so retried when retryable). */
final class GuardedGraph(underlying: GraphQuery, guard: Guard, monitor: DownstreamMonitor)
    extends GraphQuery {
  def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] =
    guard.run("graph.run", monitor, idempotent = true)(underlying.run(q))
}

/** `KeyValueStore` under a `Guard`: reads are retried when retryable, writes never (a refused
  * conditional write is re-read and decided again by its caller, never retried blind).
  */
final class GuardedStore(underlying: KeyValueStore, guard: Guard, monitor: DownstreamMonitor)
    extends KeyValueStore {
  def put(
      table: String,
      item: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] =
    guard.run("kv.put", monitor, idempotent = false)(underlying.put(table, item, condition))
  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] =
    guard.run("kv.get", monitor, idempotent = true)(underlying.get(table, key))
  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    guard.run("kv.batchGet", monitor, idempotent = true)(underlying.batchGet(table, keys))
  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
    guard.run("kv.batchPut", monitor, idempotent = false)(underlying.batchPut(table, items))
  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage] =
    guard.run("kv.query", monitor, idempotent = true)(
      underlying.query(table, partition, sortPrefix, limit, startAfter)
    )
}

/** `VectorIndex` under a `Guard` (the semantic dependency): queries and gets retried, puts never.
  */
final class GuardedVectorIndex(underlying: VectorIndex, guard: Guard, monitor: DownstreamMonitor)
    extends VectorIndex {
  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    guard.run("vector.describe", monitor, idempotent = true)(underlying.describe(index))
  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
    guard.run("vector.put", monitor, idempotent = false)(underlying.putBatch(index, vectors))
  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    guard.run("vector.get", monitor, idempotent = true)(underlying.get(index, keys))
  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]] =
    guard.run("vector.query", monitor, idempotent = true)(
      underlying.query(index, embedding, topK, filter)
    )
}

/** The language model port under its own breaker, a per-call timeout and the request deadline
  * (Phase 11 repair 03, P11-R1-08). Each `complete` runs on the bounded `pool`, never on the
  * workflow worker, for at most the smaller of `timeoutMs` and what is left until `deadlineNanos`
  * (`System.nanoTime`), so a model that hangs, even one that ignores interrupts, cannot hold a
  * worker past the request deadline; a hung call holds one thread of the bounded model pool, and a
  * call beyond that bound is refused locally. One `GuardedModel` is built per request, with its own
  * `monitor`, which `QueryService.classify` reads to tell the services' own refusals apart.
  *
  *   - A call after the deadline, a refused call (breaker open), a timed-out call, a local refusal
  *     (pool full), an interrupted call and a call that threw answer `ModelError.Unavailable` with
  *     a fixed detail, so rag does not retry them; the monitor records which it was.
  *   - The model's own answer passes through unchanged. `Transient` and `Unavailable` (and a
  *     `Left(null)`, which becomes `Unavailable`) count as failures for the breaker; `Refused` and
  *     every response count as a success (the model answered; rag validates the output).
  *
  * The breaker is not retried here: rag's structured-call policy (`StructuredCall`) owns the
  * attempts, so a transient error is retried by rag, each attempt passing through this guard.
  */
final class GuardedModel(
    underlying: LanguageModel,
    breaker: CircuitBreaker,
    timeoutMs: Long,
    pool: TimedPool,
    deadlineNanos: Long,
    monitor: DownstreamMonitor
) extends LanguageModel {

  /** The port's model ID; a port whose `modelId` throws reports none (rag: not configured). */
  val modelId: String =
    try underlying.modelId
    catch { case NonFatal(_) => null }

  /** Forwarded (review P13B-R6-03): a wrapper that dropped it would turn a live query back into a
    * `rag-query-audit-v1` record with a local-style run ID. A port whose descriptor throws reports
    * `ClientDescriptor.Invalid`.
    */
  override val clientDescriptor: Option[ClientDescriptor] =
    try underlying.clientDescriptor
    catch { case NonFatal(_) => Some(ClientDescriptor.Invalid) }

  private def unavailable(detail: String): Either[ModelError, ModelResponse] =
    Left(ModelError.Unavailable(detail))

  def complete(request: ModelRequest): Either[ModelError, ModelResponse] = {
    val leftMs = (deadlineNanos - System.nanoTime()) / 1000000L
    if (leftMs <= 0) {
      monitor.timeouts.incrementAndGet()
      unavailable("model request deadline passed")
    } else {
      val ticket = breaker.admit()
      if (ticket == CircuitBreaker.Refused) {
        monitor.refusedOpen.incrementAndGet()
        unavailable(s"${breaker.name} circuit open")
      } else {
        monitor.calls.incrementAndGet()
        val limitMs = math.max(1L, math.min(timeoutMs, leftMs))
        // every admitted call is resolved exactly once: success, failure or release
        var resolved = false
        def resolve(f: => Unit): Unit = { resolved = true; f }
        try
          pool.call(limitMs)(underlying.complete(request)) match {
            case Left(Timed.Failure.TimedOut) =>
              resolve(breaker.failure()); monitor.timeouts.incrementAndGet()
              unavailable(s"${breaker.name} timeout after $limitMs ms")
            case Left(Timed.Failure.Interrupted) =>
              resolve(breaker.release(ticket))
              unavailable("caller interrupted")
            case Left(Timed.Failure.Rejected) =>
              resolve(breaker.release(ticket)); monitor.rejected.incrementAndGet()
              unavailable(s"${breaker.name} local capacity exhausted")
            case Left(Timed.Failure.Threw) =>
              resolve(breaker.failure()); monitor.failures.incrementAndGet()
              unavailable(s"${breaker.name} call failed")
            case Right(Left(null)) =>
              resolve(breaker.failure()); monitor.failures.incrementAndGet()
              unavailable(s"${breaker.name} call failed")
            case Right(Left(e @ ModelError.Refused(_))) =>
              resolve(breaker.success()); Left(e)
            case Right(Left(e)) =>
              resolve(breaker.failure()); monitor.failures.incrementAndGet()
              Left(e)
            case Right(ok) => resolve(breaker.success()); ok
          }
        finally if (!resolved) breaker.release(ticket)
      }
    }
  }
}

/** `ObjectStore` under the same semantic `Guard`: reads retried, the create-only put never. */
final class GuardedObjectStore(underlying: ObjectStore, guard: Guard, monitor: DownstreamMonitor)
    extends ObjectStore {
  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome] =
    guard.run("object.put", monitor, idempotent = false)(underlying.putIfAbsent(key, bytes, meta))
  def get(key: ObjectKey): Either[StorageError, StoredObject] =
    guard.run("object.get", monitor, idempotent = true)(underlying.get(key))
  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] =
    guard.run("object.head", monitor, idempotent = true)(underlying.head(key))
  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage] =
    guard.run("object.list", monitor, idempotent = true)(
      underlying.list(bucket, prefix, maxKeys, continuation)
    )
}
