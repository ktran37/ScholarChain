package org.scholarchain.storage.load

import org.scholarchain.storage.api.StorageError

/** Waits between retries. Tests pass a recording sleeper; production passes `Sleeper.real`. */
trait Sleeper {
  def sleep(millis: Long): Unit
}

object Sleeper {
  val real: Sleeper = (millis: Long) => Thread.sleep(millis)
}

/** Bounded exponential backoff for transient failures (`StorageError.retryable`).
  *
  * Attempt 1 runs at once; attempt `n >= 2` waits `min(maxDelayMillis, baseDelayMillis * 2^(n-2))`.
  * At most `maxAttempts` attempts, so the total wait is bounded by `(maxAttempts - 1) *
  * maxDelayMillis`. Delays are deterministic (no jitter) so a load is reproducible; the AWS SDK
  * adapters keep the SDK's own jittered retries off or bounded so the two do not multiply (Part B).
  * Permanent errors are never retried.
  */
final case class RetryPolicy private (
    maxAttempts: Int,
    baseDelayMillis: Long,
    maxDelayMillis: Long
) {

  def delayBefore(attempt: Int): Long =
    if (attempt <= 1) 0L
    else {
      val shift = math.min(attempt - 2, 30)
      math.min(maxDelayMillis, baseDelayMillis * (1L << shift))
    }

  /** The longest total wait of one retried call. */
  def maxTotalDelayMillis: Long = (2 to maxAttempts).map(delayBefore).sum
}

object RetryPolicy {

  /** 5 attempts, 100 ms doubling to at most 5 s (total wait at most 1.5 s). */
  val Default: RetryPolicy = new RetryPolicy(5, 100L, 5000L)

  def of(
      maxAttempts: Int,
      baseDelayMillis: Long,
      maxDelayMillis: Long
  ): Either[StorageError, RetryPolicy] =
    if (maxAttempts < 1 || maxAttempts > 10)
      Left(StorageError.Invalid("maxAttempts must be within 1..10"))
    else if (baseDelayMillis < 0 || maxDelayMillis < baseDelayMillis || maxDelayMillis > 60000)
      Left(StorageError.Invalid("delays must satisfy 0 <= base <= max <= 60000 ms"))
    else Right(new RetryPolicy(maxAttempts, baseDelayMillis, maxDelayMillis))
}

/** The result of a retried call with the number of attempts made and the waits between them. */
final case class Attempted[A](
    result: Either[StorageError, A],
    attempts: Int,
    delays: Vector[Long]
) {
  def retries: Int = attempts - 1
}

object Retry {

  /** Runs `op`, retrying only retryable errors, at most `policy.maxAttempts` times. */
  def run[A](
      policy: RetryPolicy,
      sleeper: Sleeper
  )(op: => Either[StorageError, A]): Attempted[A] = {
    val (result, attempts, delays) = runWith(policy, sleeper)((e: StorageError) => e.retryable)(op)
    Attempted(result, attempts, delays)
  }

  /** The same bounded backoff for any error type: `retryable` decides which errors are retried.
    * Returns the result, the number of attempts and the waits.
    */
  def runWith[E, A](
      policy: RetryPolicy,
      sleeper: Sleeper
  )(retryable: E => Boolean)(op: => Either[E, A]): (Either[E, A], Int, Vector[Long]) = {
    var attempt = 1
    var delays = Vector.empty[Long]
    var result = op
    while (result.left.exists(retryable) && attempt < policy.maxAttempts) {
      attempt += 1
      val d = policy.delayBefore(attempt)
      delays :+= d
      sleeper.sleep(d)
      result = op
    }
    (result, attempt, delays)
  }
}
