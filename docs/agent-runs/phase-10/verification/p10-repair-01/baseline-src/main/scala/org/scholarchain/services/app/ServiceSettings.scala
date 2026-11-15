package org.scholarchain.services.app

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

import org.scholarchain.core.config.ScholarChainConfig

/** Runtime policy of the services (timeouts, bounds, queue, TTLs). Defaults come from `config-v1`
  * where a value exists there (`operations.*`, `neptune.queryTimeoutMs`); the others are fixed
  * services defaults listed in the P10-WO-03 timeout policy.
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
  *   one graph port call; `neptune.queryTimeoutMs`
  * @param readAttempts
  *   attempts of a retryable read (1 + `operations.maxWorkflowRetries`, at most 3)
  */
final case class ServiceSettings(
    syncDeadlineMs: Long,
    asyncDeadlineMs: Long,
    workers: Int,
    queueCapacity: Int,
    httpThreads: Int = 16,
    maxBodyBytes: Int = 64 * 1024,
    jobTtlSeconds: Long = 24L * 3600,
    idempotencyTtlSeconds: Long = 24L * 3600,
    kvTimeoutMs: Long = 2000L,
    graphTimeoutMs: Long = 5000L,
    readAttempts: Int = 3,
    backoffMs: Long = 20L,
    maxBackoffMs: Long = 200L,
    breakerFailures: Int = 5,
    breakerOpenMs: Long = 5000L,
    explorerTimeoutMs: Long = 3000L,
    explorerMaxVisited: Int = 500,
    explorerMaxCalls: Int = 16,
    evidenceIndexEntries: Int = 100000,
    retryAfterSeconds: Int = 2
) {
  def problems: Vector[String] = Vector(
    Option.when(syncDeadlineMs < 100 || syncDeadlineMs > 120000)("syncDeadlineMs 100..120000"),
    Option.when(asyncDeadlineMs < syncDeadlineMs || asyncDeadlineMs > 600000)(
      "asyncDeadlineMs syncDeadlineMs..600000"
    ),
    Option.when(workers < 1 || workers > 64)("workers 1..64"),
    Option.when(queueCapacity < 0 || queueCapacity > 1024)("queueCapacity 0..1024"),
    Option.when(httpThreads < 2 || httpThreads > 256)("httpThreads 2..256"),
    Option.when(maxBodyBytes < 1024 || maxBodyBytes > 1024 * 1024)("maxBodyBytes 1 KiB..1 MiB"),
    Option.when(idempotencyTtlSeconds > jobTtlSeconds)(
      "idempotencyTtlSeconds must not exceed jobTtlSeconds (a replay must find its job)"
    ),
    Option.when(jobTtlSeconds < 60 || jobTtlSeconds > 30L * 24 * 3600)("jobTtlSeconds 60..30 days"),
    Option.when(idempotencyTtlSeconds < 60 || idempotencyTtlSeconds > 7L * 24 * 3600)(
      "idempotencyTtlSeconds 60..7 days"
    ),
    Option.when(readAttempts < 1 || readAttempts > 3)("readAttempts 1..3")
  ).flatten
}

object ServiceSettings {

  /** The settings of a configuration. */
  def from(c: ScholarChainConfig): ServiceSettings = {
    val sync = math.max(100L, math.min(120000L, c.operations.synchronousDeadlineMs.toLong))
    ServiceSettings(
      syncDeadlineMs = sync,
      asyncDeadlineMs = math.min(600000L, sync * 4),
      workers = math.max(1, math.min(64, c.operations.maxConcurrentLlmCalls)),
      queueCapacity = 32,
      graphTimeoutMs = math.max(1L, c.neptune.queryTimeoutMs.toLong),
      readAttempts = math.max(1, math.min(3, 1 + c.operations.maxWorkflowRetries)),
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
