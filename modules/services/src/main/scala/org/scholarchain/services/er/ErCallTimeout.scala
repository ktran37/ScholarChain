package org.scholarchain.services.er

import org.scholarchain.core.config.ModelsConfig
import org.scholarchain.rag.clients.RetryPolicy

/** The per-call timeout of a live entity-resolution adjudication, derived from the model client
  * budget (review P13B-R10-01; human decision of 2026-11-18, work order P13B-B6-REPAIR-02: "Derive
  * from model budget").
  *
  * One counted adjudication is ONE `LanguageModel.complete`, and inside it the rag client sends up
  * to `1 + models.maxRetries` HTTP requests, each bounded by `models.requestTimeoutMs`, with a wait
  * before each retry. The entity-resolution `BoundedAdjudicator` abandons a call at
  * `AdjudicationConfig.timeoutMillis` (the shipped policies say 10000 ms) without stopping its HTTP
  * chain, so a billed call could be recorded `LLM_TIMEOUT` and its later `model_call` lines lost.
  * Rule `services-er-call-timeout/1` makes the per-call timeout at least the whole chain:
  *
  * {{{
  * callTimeoutMs = (1 + maxRetries) * (requestTimeoutMs + PerRequestOverheadMs)
  *               + sum over retries r = 1..maxRetries of max(maxRetryAfterMs, backoff(r))
  *               + MarginMs
  * }}}
  *
  *   - `PerRequestOverheadMs` (10000): what one request can take beyond `requestTimeoutMs`. The
  *     Anthropic transport has a separate connect timeout of `min(5000, requestTimeoutMs)`; the
  *     Bedrock client's per-attempt API-call timeout is `requestTimeoutMs + 5 s connect + 5 s`.
  *   - the retry waits are those of the `RetryPolicy(models.maxRetries)` that `ModelClients` builds
  *     (`model-retry/2`): backoff `500 ms * 2^(r-1)` capped at 8000 ms, or a `retry-after` the
  *     client honours up to `maxRetryAfterMs` (20000), so each wait is at most 20000 ms;
  *   - `MarginMs` (5000): scheduling and response parsing.
  *
  * Deployed settings (`requestTimeoutMs` 120000, `maxRetries` 2, the default): 3 * 130000 + 2 *
  * 20000 + 5000 = 435000 ms.
  *
  * The job's `--max-seconds` must hold one such call plus `ReserveMs` (60000: reading the input,
  * resolving, uploading): `minMaxSeconds`. A smaller value is refused before anything is built. The
  * job also starts each model call only when `callTimeoutMs + ReserveMs` of job time is left
  * (`services-er-job/3`, review P13B-R11-01).
  *
  * Applies to the live providers (`anthropic`, `bedrock`) only; the local provider keeps the
  * policy's value.
  */
object ErCallTimeout {

  val RuleVersion: String = "services-er-call-timeout/1"

  val PerRequestOverheadMs: Long = 10000L
  val MarginMs: Long = 5000L
  val ReserveMs: Long = 60000L

  /** The derived budget of one counted adjudication call. */
  final case class Budget(
      requestTimeoutMs: Long,
      maxRetries: Int,
      retryWaitsMs: Long,
      callTimeoutMs: Int
  ) {

    /** HTTP requests one counted call can send (the first attempt plus the client's retries). */
    def requestsPerCall: Int = 1 + maxRetries

    /** The smallest `--max-seconds` that holds one call plus `ReserveMs`, in whole seconds. */
    def minMaxSeconds: Long = (callTimeoutMs.toLong + ReserveMs + 999L) / 1000L
  }

  /** True when `models` selects a provider that makes network calls (the rule applies). */
  def live(models: ModelsConfig): Boolean =
    models != null &&
      (models.llmProvider == ModelsConfig.Anthropic || models.llmProvider == ModelsConfig.Bedrock)

  /** The budget of `models`, or why it cannot be derived (fixed texts). */
  def derive(models: ModelsConfig): Either[String, Budget] =
    if (models == null) Left("no models configuration")
    else if (models.requestTimeoutMs < 1) Left("models.requestTimeoutMs must be positive")
    else if (models.maxRetries < 0) Left("models.maxRetries must not be negative")
    else {
      val retries = models.maxRetries
      // the policy ModelClients builds for every client of this configuration
      val retry = RetryPolicy(retries)
      val waits = (1 to retries).iterator
        .map(r => math.max(retry.maxRetryAfterMs, retry.delayBefore(r, None).getOrElse(0L)))
        .sum
      val total = (1L + retries) * (models.requestTimeoutMs.toLong + PerRequestOverheadMs) +
        waits + MarginMs
      if (total > Int.MaxValue.toLong)
        Left("the derived adjudication call timeout does not fit (requestTimeoutMs, maxRetries)")
      else Right(Budget(models.requestTimeoutMs.toLong, retries, waits, total.toInt))
    }
}
