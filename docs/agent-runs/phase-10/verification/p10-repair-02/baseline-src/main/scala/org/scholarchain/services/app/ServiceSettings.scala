package org.scholarchain.services.app

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

import org.scholarchain.core.config.ScholarChainConfig

/** Runtime policy of the services (timeouts, bounds, queue, TTLs). Defaults come from `config-v1`
  * where a value exists there (`operations.*`, `neptune.queryTimeoutMs`); the others are fixed
  * services defaults listed in the P10-WO-03 timeout policy (amended by P10-repair-01). The
  * case-class defaults of the derived values (`graphTimeoutMs`, `explorerTimeoutMs`) equal what
  * `from` derives for the local configuration (`neptune.queryTimeoutMs` 5000, 3 read attempts), so
  * a default is never a second, different policy.
  *
  * @param syncDeadlineMs
  *   the whole synchronous `POST /v1/query` (queue wait plus workflow);
  *   `operations.synchronousDeadlineMs`
  * @param asyncDeadlineMs
  *   an asynchronous job, from creation to a terminal state (watchdog)
  * @param workers
  *   concurrent workflows; `operations.maxConcurrentLlmCalls` (every workflow makes model calls)
  * @param queueCapacity
  *   admitted workflows waiting for a worker; beyond `workers + queueCapacity` a query is refused
  *   with 429 `QUEUE_FULL` before anything is written
  * @param kvTimeoutMs
  *   one key-value port call
  * @param graphTimeoutMs
  *   one attempt of one graph port call. Derived from `neptune.queryTimeoutMs` (rag's per-template
  *   timeout) so that every attempt plus the backoffs ends strictly before rag's timer
  *   (`GraphBudget.perAttempt`); a slow graph then counts against the graph breaker instead of
  *   being interrupted by rag (finding 3). The composition refuses settings that break this.
  * @param readAttempts
  *   attempts of a retryable read (1 + `operations.maxWorkflowRetries`, at most 3)
  * @param httpThreads
  *   HTTP worker threads for the `/v1` and `/metrics` routes
  * @param httpQueue
  *   exchanges waiting for an HTTP worker; beyond that a request is answered at once with 503
  *   `SERVER_BUSY` (no caller-runs, the dispatcher never runs a request, finding 5)
  * @param probeThreads
  *   threads that parse every request and answer `/healthz` and `/readyz` themselves, so probes
  *   never wait behind API requests
  * @param maxSyncWaits
  *   synchronous queries that may hold an HTTP worker at once (strictly below `httpThreads`);
  *   beyond that a synchronous query is 429 `QUEUE_FULL` before anything is written
  * @param reconcileBaseMs
  *   first delay before a job state change that the store refused is decided again (doubling, at
  *   most `reconcileMaxMs`, until the job is terminal or expired; finding 2)
  * @param shutdownDrainMs
  *   on shutdown, how long running workflows and in-flight responses may take before every job
  *   still QUEUED or RUNNING is moved to FAILED (finding 12)
  * @param timedThreads
  *   bound of the thread pool that runs port calls under their deadlines
  * @param storeMaxItems
  *   capacity of the in-memory store (items); a write beyond it is refused with a typed 503
  * @param storeMaxBytes
  *   capacity of the in-memory store (summed item bytes)
  */
final case class ServiceSettings(
    syncDeadlineMs: Long,
    asyncDeadlineMs: Long,
    workers: Int,
    queueCapacity: Int,
    httpThreads: Int = 16,
    httpQueue: Int = 64,
    probeThreads: Int = 2,
    maxSyncWaits: Int = 12,
    maxBodyBytes: Int = 64 * 1024,
    jobTtlSeconds: Long = 24L * 3600,
    idempotencyTtlSeconds: Long = 24L * 3600,
    kvTimeoutMs: Long = 2000L,
    graphTimeoutMs: Long = GraphBudget.perAttempt(5000L, 3, 20L, 200L),
    readAttempts: Int = 3,
    backoffMs: Long = 20L,
    maxBackoffMs: Long = 200L,
    breakerFailures: Int = 5,
    breakerOpenMs: Long = 5000L,
    explorerTimeoutMs: Long = 10000L,
    explorerMaxVisited: Int = 500,
    explorerMaxCalls: Int = 16,
    evidenceIndexEntries: Int = 100000,
    retryAfterSeconds: Int = 2,
    reconcileBaseMs: Long = 200L,
    reconcileMaxMs: Long = 30000L,
    shutdownDrainMs: Long = 10000L,
    timedThreads: Int = 256,
    storeMaxItems: Int = 500000,
    storeMaxBytes: Long = 512L * 1024 * 1024
) {

  /** The longest a guarded graph call can take: every attempt at its timeout plus the backoffs. */
  def graphBudgetMs: Long = GraphBudget.total(graphTimeoutMs, readAttempts, backoffMs, maxBackoffMs)

  def problems: Vector[String] = Vector(
    Option.when(syncDeadlineMs < 100 || syncDeadlineMs > 120000)("syncDeadlineMs 100..120000"),
    Option.when(asyncDeadlineMs < syncDeadlineMs || asyncDeadlineMs > 600000)(
      "asyncDeadlineMs syncDeadlineMs..600000"
    ),
    Option.when(workers < 1 || workers > 64)("workers 1..64"),
    Option.when(queueCapacity < 0 || queueCapacity > 1024)("queueCapacity 0..1024"),
    Option.when(httpThreads < 2 || httpThreads > 256)("httpThreads 2..256"),
    Option.when(httpQueue < 0 || httpQueue > 4096)("httpQueue 0..4096"),
    Option.when(probeThreads < 1 || probeThreads > 16)("probeThreads 1..16"),
    Option.when(maxSyncWaits < 1 || maxSyncWaits >= httpThreads)(
      "maxSyncWaits 1..httpThreads - 1 (a synchronous wait never takes every HTTP worker)"
    ),
    Option.when(maxBodyBytes < 1024 || maxBodyBytes > 1024 * 1024)("maxBodyBytes 1 KiB..1 MiB"),
    Option.when(idempotencyTtlSeconds > jobTtlSeconds)(
      "idempotencyTtlSeconds must not exceed jobTtlSeconds (a replay must find its job)"
    ),
    Option.when(jobTtlSeconds < 60 || jobTtlSeconds > 30L * 24 * 3600)("jobTtlSeconds 60..30 days"),
    Option.when(idempotencyTtlSeconds < 60 || idempotencyTtlSeconds > 7L * 24 * 3600)(
      "idempotencyTtlSeconds 60..7 days"
    ),
    Option.when(readAttempts < 1 || readAttempts > 3)("readAttempts 1..3"),
    Option.when(graphTimeoutMs < 1)("graphTimeoutMs must be positive"),
    Option.when(reconcileBaseMs < 1 || reconcileMaxMs < reconcileBaseMs)(
      "reconcileBaseMs 1..reconcileMaxMs"
    ),
    Option.when(shutdownDrainMs < 0 || shutdownDrainMs > 120000)("shutdownDrainMs 0..120000"),
    Option.when(timedThreads < 8 || timedThreads > 4096)("timedThreads 8..4096"),
    Option.when(storeMaxItems < 1 || storeMaxBytes < 1)("storeMaxItems and storeMaxBytes positive")
  ).flatten

  /** Problems against rag's per-template graph timeout: a guarded graph call (all attempts) must
    * end strictly before rag abandons it, or a slow graph never counts against the graph breaker.
    */
  def graphProblems(ragQueryTimeoutMs: Int): Vector[String] =
    Option
      .when(graphBudgetMs >= ragQueryTimeoutMs.toLong)(
        s"graphTimeoutMs x readAttempts + backoffs ($graphBudgetMs ms) must be below " +
          s"neptune.queryTimeoutMs ($ragQueryTimeoutMs ms)"
      )
      .toVector
}

/** The graph call budget: rag runs each template call under `neptune.queryTimeoutMs`; the services
  * guard inside it runs up to `attempts` attempts with backoffs between them. The per-attempt
  * timeout leaves a margin of a tenth of rag's timeout (at least 10 ms).
  */
object GraphBudget {

  def backoffs(attempts: Int, baseMs: Long, maxMs: Long): Long =
    (1 until attempts).map(n => math.min(maxMs, baseMs << math.min(n - 1, 10))).sum

  def total(perAttemptMs: Long, attempts: Int, baseMs: Long, maxMs: Long): Long =
    perAttemptMs * attempts + backoffs(attempts, baseMs, maxMs)

  def perAttempt(ragTimeoutMs: Long, attempts: Int, baseMs: Long, maxMs: Long): Long = {
    val margin = math.max(10L, ragTimeoutMs / 10)
    math.max(1L, (ragTimeoutMs - margin - backoffs(attempts, baseMs, maxMs)) / attempts)
  }
}

object ServiceSettings {

  /** The settings of a configuration. */
  def from(c: ScholarChainConfig): ServiceSettings = {
    val sync = math.max(100L, math.min(120000L, c.operations.synchronousDeadlineMs.toLong))
    val attempts = math.max(1, math.min(3, 1 + c.operations.maxWorkflowRetries))
    val base = ServiceSettings(syncDeadlineMs = sync, asyncDeadlineMs = sync, workers = 1, 0)
    ServiceSettings(
      syncDeadlineMs = sync,
      asyncDeadlineMs = math.min(600000L, sync * 4),
      workers = math.max(1, math.min(64, c.operations.maxConcurrentLlmCalls)),
      queueCapacity = 32,
      graphTimeoutMs = GraphBudget.perAttempt(
        math.max(1L, c.neptune.queryTimeoutMs.toLong),
        attempts,
        base.backoffMs,
        base.maxBackoffMs
      ),
      readAttempts = attempts,
      explorerTimeoutMs = math.max(1000L, 2L * c.neptune.queryTimeoutMs)
    )
  }
}

/** The service clock: wall time for timestamps and a strictly increasing millisecond instant for
  * query IDs (two queries never share a creation instant, so they never share a query ID).
  */
trait ServiceClock {
  def now(): Instant
  def nanoTime(): Long

  private val last = new AtomicLong(Long.MinValue)

  /** `now()` truncated to milliseconds, strictly after every earlier result. */
  def uniqueInstant(): Instant = {
    val ms = last.updateAndGet(prev => math.max(prev + 1, now().toEpochMilli))
    Instant.ofEpochMilli(ms)
  }
}

object ServiceClock {
  val system: ServiceClock = new ServiceClock {
    def now(): Instant = Instant.now()
    def nanoTime(): Long = System.nanoTime()
  }
}
