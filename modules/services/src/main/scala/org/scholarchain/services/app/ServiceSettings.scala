package org.scholarchain.services.app

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

import org.scholarchain.core.config.ScholarChainConfig

/** Runtime policy of the services (timeouts, bounds, queue, TTLs). Defaults come from `config-v1`
  * where a value exists there (`operations.*`, `neptune.queryTimeoutMs`); the others are fixed
  * services defaults listed in the P10-WO-03 timeout policy (amended by P10-repair-01 and
  * P10-repair-02). The case-class defaults of the derived values (`graphTimeoutMs`,
  * `explorerTimeoutMs`, `storeMaxBytes`) equal what `from` derives for the local configuration
  * (`neptune.queryTimeoutMs` 5000) on the running JVM, so a default is never a second, different
  * policy.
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
  * @param jobTtlSeconds
  *   lifetime of a job item from its creation; must exceed `asyncDeadlineMs` plus
  *   `ServiceSettings.JobTtlMarginMs` (60 s), so a job never expires while it runs and its outcome
  *   stays readable after its deadline (P10-repair-03, R3-6). The local retention of evidence
  *   bundles and audit records equals it (`ServiceComposition.localRetention`)
  * @param kvTimeoutMs
  *   one key-value port call
  * @param graphTimeoutMs
  *   the whole guarded graph port call: one attempt of up to this long, and the budget that every
  *   retry and backoff must also fit in. Derived from `neptune.queryTimeoutMs` (rag's per-template
  *   timeout) minus a margin (`GraphBudget.of`: 4,500 ms locally), so it ends strictly before rag's
  *   timer and a slow graph counts against the graph breaker. A timed-out graph attempt is never
  *   retried (it counts once); only a fast transient failure is retried, inside the same budget
  *   (P10-repair-02 finding 3, human decision "No retry on timeout"). The composition refuses
  *   settings that do not end before rag's timer.
  * @param graphAttempts
  *   attempts of a graph read whose earlier attempts failed fast (fixed services default 3; not
  *   read from `operations.maxWorkflowRetries`)
  * @param readAttempts
  *   attempts of a retryable key-value or semantic read (1 + `operations.maxWorkflowRetries`; a
  *   value above 3 is refused at startup, not clamped); these per-attempt timeouts are retried
  * @param httpThreads
  *   HTTP worker threads for the `/v1` and `/metrics` routes
  * @param httpQueue
  *   exchanges waiting for an HTTP worker; beyond that a request is answered at once with 503
  *   `SERVER_BUSY` (no caller-runs, the dispatcher never runs a request, finding 5)
  * @param httpQueueWaitMs
  *   the longest an exchange may wait for an HTTP worker; one that waited longer is answered 503
  *   `SERVER_BUSY` (with its trace ID) instead of being run, before the JDK request timer
  *   (`httpMaxRequestSeconds`) could close it without a response (P10-repair-02, LOW 7)
  * @param httpMaxRequestSeconds
  *   JDK `sun.net.httpserver.maxReqTime`: from the first byte of a request until its body is read
  *   completely (request line, headers, body); past it the JDK closes the connection
  * @param httpMaxResponseSeconds
  *   JDK `sun.net.httpserver.maxRspTime`: from the end of the request until the response is sent
  * @param httpIdleSeconds
  *   JDK `sun.net.httpserver.idleInterval`
  * @param frontThreads
  *   the JDK server's executor: the JDK reads each request's line and headers on one of these
  *   threads (a stalled client holds one until `httpMaxRequestSeconds`), then a bodyless `GET` or
  *   `HEAD` of `/healthz` or `/readyz` is answered there and everything else goes to the work pool
  *   without reading a body (P10-repair-02 finding 1). Sized to absorb many stalled connections;
  *   for full isolation use the separate probe listener (`ServiceRuntime.start`)
  * @param maxSyncWaits
  *   synchronous queries that may hold an HTTP worker at once (strictly below `httpThreads`);
  *   beyond that a synchronous query is 429 `QUEUE_FULL` before anything is written
  * @param reconcileBaseMs
  *   first delay before a refused write of a job's decision in force is decided again (doubling, at
  *   most `reconcileMaxMs`, until the job is terminal or expired; finding 2, Phase 11 repair 21)
  * @param shutdownDrainMs
  *   on shutdown, how long running workflows and in-flight responses may take before every job
  *   still QUEUED or RUNNING is moved to FAILED, or to TIMED_OUT when the deadline's TIMED_OUT is
  *   already in force (finding 12, Phase 11 repair 21)
  * @param timedThreads
  *   bound of the thread pool that runs port calls under their deadlines
  * @param storeMaxItems
  *   capacity of the in-memory store (items); a write beyond it is refused with a typed 503
  * @param storeMaxBytes
  *   capacity of the in-memory store (summed accounted item bytes, `MemoryKeyValueStore`): the
  *   smaller of `StoreBudget.CeilingBytes` (512 MiB) and an eighth of the JVM's maximum heap
  *   (`Runtime.maxMemory`; P10-repair-02 finding 2)
  * @param storeReadyFillPercent
  *   readiness reports `store-capacity` false while the in-memory store is fuller than this (items
  *   or bytes, percent of capacity)
  * @param modelTimeoutMs
  *   one language model call (one attempt of rag's structured-call policy); every call also ends by
  *   the request deadline, whichever comes first (`GuardedModel`; Phase 11 repair 03, P11-R1-08). A
  *   fixed services default (config-v1 has no model timeout key)
  * @param modelThreads
  *   bound of the thread pool that runs language model calls, apart from the port pool
  *   (`timedThreads`), so hung model calls cannot starve graph and store calls; at least `workers`,
  *   so every running workflow can make its model call
  * @param syncHandOff
  *   (P13B-B6, review P13B-R6-05; true in the deployed composition, false in local mode) a
  *   synchronous `POST /v1/query` runs under the ASYNCHRONOUS job deadline and its HTTP wait ends
  *   at `syncDeadlineMs`: an answer ready by then is returned (200); otherwise the request is
  *   handed off to the asynchronous QueryJob path (202 with the job, which keeps running to
  *   `asyncDeadlineMs`), so no connection is held past the synchronous deadline (CloudFront
  *   `origin_read_timeout` 30 s, ALB `idle_timeout` 60 s) while a live model call may take up to
  *   `models.requestTimeoutMs`. False: the Phase 10 rule (a synchronous job times out at
  *   `syncDeadlineMs`, 504)
  */
final case class ServiceSettings(
    syncDeadlineMs: Long,
    asyncDeadlineMs: Long,
    workers: Int,
    queueCapacity: Int,
    httpThreads: Int = 16,
    httpQueue: Int = 64,
    httpQueueWaitMs: Long = 10000L,
    httpMaxRequestSeconds: Int = 30,
    httpMaxResponseSeconds: Int = 120,
    httpIdleSeconds: Int = 30,
    frontThreads: Int = 64,
    maxSyncWaits: Int = 12,
    maxBodyBytes: Int = 64 * 1024,
    jobTtlSeconds: Long = 24L * 3600,
    idempotencyTtlSeconds: Long = 24L * 3600,
    kvTimeoutMs: Long = 2000L,
    graphTimeoutMs: Long = GraphBudget.of(5000L),
    graphAttempts: Int = 3,
    readAttempts: Int = 3,
    backoffMs: Long = 20L,
    maxBackoffMs: Long = 200L,
    breakerFailures: Int = 5,
    breakerOpenMs: Long = 5000L,
    explorerTimeoutMs: Long = 10000L,
    explorerMaxVisited: Int = 500,
    explorerMaxCalls: Int = 16,
    evidenceIndexEntries: Int = 100000,
    reconcileBaseMs: Long = 200L,
    reconcileMaxMs: Long = 30000L,
    shutdownDrainMs: Long = 10000L,
    timedThreads: Int = 256,
    storeMaxItems: Int = 500000,
    storeMaxBytes: Long = StoreBudget.bytes(Runtime.getRuntime.maxMemory),
    storeReadyFillPercent: Int = 90,
    modelTimeoutMs: Long = 10000L,
    modelThreads: Int = 128,
    syncHandOff: Boolean = false
) {

  /** The longest a guarded graph call can take, every attempt and backoff included: the guard
    * enforces `graphTimeoutMs` as the budget of the whole call (`Guard.budgetMs`).
    */
  def graphBudgetMs: Long = graphTimeoutMs

  /** Every rule these settings break, as fixed text naming the setting (and, for a value read from
    * `config-v1`, its configuration key) and the allowed range; never the value itself. `from`
    * copies the configured values unchanged, so an out-of-range configuration value is refused here
    * at startup, never clamped (Phase 11 repair 03, P11-R1-10).
    */
  def problems: Vector[String] = Vector(
    Option.when(syncDeadlineMs < 100 || syncDeadlineMs > 120000)(
      "syncDeadlineMs (operations.synchronousDeadlineMs) 100..120000"
    ),
    Option.when(asyncDeadlineMs < syncDeadlineMs || asyncDeadlineMs > 600000)(
      "asyncDeadlineMs syncDeadlineMs..600000"
    ),
    Option.when(workers < 1 || workers > 64)("workers (operations.maxConcurrentLlmCalls) 1..64"),
    Option.when(queueCapacity < 0 || queueCapacity > 1024)("queueCapacity 0..1024"),
    Option.when(httpThreads < 2 || httpThreads > 256)("httpThreads 2..256"),
    Option.when(httpQueue < 0 || httpQueue > 4096)("httpQueue 0..4096"),
    Option.when(frontThreads < 2 || frontThreads > 512)("frontThreads 2..512"),
    Option.when(httpMaxRequestSeconds < 2 || httpMaxRequestSeconds > 600)(
      "httpMaxRequestSeconds 2..600"
    ),
    Option.when(httpQueueWaitMs < 1 || httpQueueWaitMs * 2 > httpMaxRequestSeconds * 1000L)(
      "httpQueueWaitMs 1..half of httpMaxRequestSeconds (a queued request is answered before " +
        "the JDK request timer can close it)"
    ),
    Option.when(
      httpMaxResponseSeconds < 1 ||
        httpQueueWaitMs + math.max(syncDeadlineMs, explorerTimeoutMs) >=
        httpMaxResponseSeconds * 1000L
    )(
      "httpMaxResponseSeconds must exceed httpQueueWaitMs plus the longest request deadline"
    ),
    Option.when(httpIdleSeconds < 1 || httpIdleSeconds > 3600)("httpIdleSeconds 1..3600"),
    Option.when(maxSyncWaits < 1 || maxSyncWaits >= httpThreads)(
      "maxSyncWaits 1..httpThreads - 1 (a synchronous wait never takes every HTTP worker)"
    ),
    Option.when(maxBodyBytes < 1024 || maxBodyBytes > 1024 * 1024)("maxBodyBytes 1 KiB..1 MiB"),
    Option.when(idempotencyTtlSeconds > jobTtlSeconds)(
      "idempotencyTtlSeconds must not exceed jobTtlSeconds (a replay must find its job)"
    ),
    Option.when(jobTtlSeconds < 60 || jobTtlSeconds > 30L * 24 * 3600)("jobTtlSeconds 60..30 days"),
    Option.when(jobTtlSeconds * 1000L <= asyncDeadlineMs + ServiceSettings.JobTtlMarginMs)(
      "jobTtlSeconds must exceed asyncDeadlineMs plus " +
        s"${ServiceSettings.JobTtlMarginMs / 1000} s (a job must not expire while it runs or " +
        "before its outcome can be read)"
    ),
    Option.when(idempotencyTtlSeconds < 60 || idempotencyTtlSeconds > 7L * 24 * 3600)(
      "idempotencyTtlSeconds 60..7 days"
    ),
    Option.when(readAttempts < 1 || readAttempts > 3)(
      "operations.maxWorkflowRetries 0..2 (readAttempts is one more)"
    ),
    Option.when(graphAttempts < 1 || graphAttempts > 3)("graphAttempts 1..3"),
    Option.when(graphTimeoutMs < 1)("graphTimeoutMs must be positive"),
    Option.when(reconcileBaseMs < 1 || reconcileMaxMs < reconcileBaseMs)(
      "reconcileBaseMs 1..reconcileMaxMs"
    ),
    Option.when(shutdownDrainMs < 0 || shutdownDrainMs > 120000)("shutdownDrainMs 0..120000"),
    Option.when(timedThreads < 8 || timedThreads > 4096)("timedThreads 8..4096"),
    Option.when(storeMaxItems < 1 || storeMaxBytes < 1)("storeMaxItems and storeMaxBytes positive"),
    Option.when(storeReadyFillPercent < 1 || storeReadyFillPercent > 100)(
      "storeReadyFillPercent 1..100"
    ),
    Option.when(modelTimeoutMs < 100 || modelTimeoutMs > 600000)("modelTimeoutMs 100..600000"),
    Option.when(modelThreads < workers || modelThreads > 4096)("modelThreads workers..4096")
  ).flatten

  /** Problems against rag's per-template graph timeout: a guarded graph call (all attempts) must
    * end strictly before rag abandons it, or a slow graph never counts against the graph breaker.
    */
  def graphProblems(ragQueryTimeoutMs: Int): Vector[String] =
    Option
      .when(graphBudgetMs >= ragQueryTimeoutMs.toLong)(
        s"graphTimeoutMs, the budget of a whole graph call ($graphBudgetMs ms), must be below " +
          s"neptune.queryTimeoutMs ($ragQueryTimeoutMs ms)"
      )
      .toVector
}

/** The graph call budget: rag runs each template call under `neptune.queryTimeoutMs`; the services
  * guard inside it gets that timeout less a margin of a tenth (at least 10 ms) for the WHOLE call:
  * one attempt of up to the budget, and any retry of a fast failure inside what is left
  * (P10-repair-02 finding 3). It does not depend on the number of attempts.
  */
object GraphBudget {

  def of(ragTimeoutMs: Long): Long =
    math.max(1L, ragTimeoutMs - math.max(10L, ragTimeoutMs / 10))
}

/** The in-memory store's byte capacity: an eighth of the JVM's maximum heap, never above the
  * ceiling. Accounted bytes are item bytes plus a fixed per-item overhead
  * (`MemoryKeyValueStore.ItemOverheadBytes`), an estimate; the eighth leaves the rest of the heap
  * for the JVM's real per-object overhead, the fixtures and the request work (P10-repair-02 finding
  * 2: the container runs with `MaxRAMPercentage=75` and `ExitOnOutOfMemoryError`).
  */
object StoreBudget {

  val CeilingBytes: Long = 512L * 1024 * 1024

  val HeapDivisor: Long = 8L

  def bytes(maxHeapBytes: Long, ceiling: Long = CeilingBytes): Long =
    math.max(1L, math.min(ceiling, maxHeapBytes / HeapDivisor))
}

object ServiceSettings {

  /** How much longer than the async deadline a job must live (P10-repair-03, R3-6): a job reaches a
    * terminal state by its deadline (watchdog); its item then stays readable for at least this
    * long, which also covers two reconcile rounds at the longest default delay (`reconcileMaxMs` 30
    * s) of a terminal write the store refused at the deadline.
    */
  val JobTtlMarginMs: Long = 60000L

  /** The settings of a configuration on a JVM whose maximum heap is `maxHeapBytes`.
    *
    * The three `operations` values are copied unchanged (Phase 11 repair 03, P11-R1-10): before, an
    * out-of-range `synchronousDeadlineMs`, `maxConcurrentLlmCalls` or `maxWorkflowRetries` was
    * clamped silently, so the effective value differed from the configured one with no violation.
    * Now `problems` refuses it at startup (`ServiceComposition.build`, logged by `Main` as
    * `startup_refused`), naming the key and the allowed range, never the value. core's
    * `ConfigValidator` checks only the lower bounds (at least 1, 0 and 1); the services ranges are
    * `synchronousDeadlineMs` 100..120000, `maxConcurrentLlmCalls` 1..64, `maxWorkflowRetries` 0..2.
    * `readAttempts` is computed in `Long` and saturated to `Int`, so a huge value is refused, not
    * wrapped into range. The async deadline is derived (four times the synchronous one, at most
    * 600,000 ms; the bound never applies to an accepted synchronous deadline).
    */
  def from(
      c: ScholarChainConfig,
      maxHeapBytes: Long = Runtime.getRuntime.maxMemory
  ): ServiceSettings = {
    val sync = c.operations.synchronousDeadlineMs.toLong
    val attempts = math.min(Int.MaxValue.toLong, 1L + c.operations.maxWorkflowRetries).toInt
    ServiceSettings(
      syncDeadlineMs = sync,
      asyncDeadlineMs = math.min(600000L, sync * 4),
      workers = c.operations.maxConcurrentLlmCalls,
      queueCapacity = 32,
      graphTimeoutMs = GraphBudget.of(math.max(1L, c.neptune.queryTimeoutMs.toLong)),
      readAttempts = attempts,
      storeMaxBytes = StoreBudget.bytes(maxHeapBytes),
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
