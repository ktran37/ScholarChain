package org.scholarchain.rag.clients

import scala.util.control.NonFatal

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.llm.TokenCountSource

/** The outcome of one provider HTTP request, as the call log records it. */
enum CallOutcome {

  /** A complete answer (`end_turn`, `END_TURN`, or an embeddings list that passed every check). */
  case OK

  /** The answer stopped at the output token limit (`max_tokens`): a truncation error. */
  case TRUNCATED

  /** The model refused (`refusal`, a guardrail or a content filter). Not retried. */
  case REFUSED

  /** Any other stop reason (`tool_use`, `pause_turn`, `stop_sequence`, ...): not a usable answer.
    */
  case UNEXPECTED_STOP

  /** A retryable HTTP status (408, 409, 429, 5xx, 529). Retried within the bound. */
  case HTTP_RETRYABLE

  /** A non-retryable HTTP status (400, 401, 403, 404, 413, ...). */
  case HTTP_ERROR

  /** No status line: connection refused or reset, or a timeout. Retried within the bound. */
  case CONNECTION_ERROR

  /** A 200 answer that broke the response contract (not JSON, wrong shape, wrong dimension). */
  case INVALID_RESPONSE
}

object CallOutcome {
  given rw: ScholarPickler.ReadWriter[CallOutcome] =
    ScholarPickler.enumRW("CallOutcome", values.toSeq)(_.toString)
}

/** One structured log record per provider HTTP request (`model-call-log-v2`, schema file
  * `prompts/schemas/model-call-log-v2.schema.json`; P13B-B5 item 6; `/2` since repair 01 prices
  * with `model-price-table/2`). The $25 cost ledger is the sum of `estimatedCostUsd` over these
  * records (one per HTTP request, failed and retried requests included), never the query audit,
  * whose token counts are per structured-call attempt and do not see HTTP retries (review
  * P13B-R5-05). The B6 dashboard events are built from it too. It never holds the API key, a header
  * value other than the provider's request ID, the prompt, the input text or the answer text.
  *
  * @param provider
  *   `anthropic`, `bedrock` or `voyage`
  * @param modelId
  *   the model ID sent in the request (for Bedrock the invocation ID)
  * @param task
  *   the `ModelTask` name (`PLAN_QUERY`, `SYNTHESIZE_ANSWER`, `ADJUDICATE_MATCH`) or
  *   `EMBED_DOCUMENT` / `EMBED_QUERY`
  * @param promptId
  *   the versioned prompt ID (no prompt text); `None` for embeddings
  * @param requestId
  *   the provider's request ID (Anthropic `request-id`, Bedrock `x-amzn-RequestId`, Voyage
  *   `request-id` or `x-request-id` when present), only when it matches `[A-Za-z0-9_.:-]{1,128}`
  * @param attempt
  *   the structured-call attempt (`ModelRequest.attempt`); 1 for embeddings
  * @param httpAttempt
  *   1 for the first HTTP request of this call, then 2 and up for client retries
  * @param inputCount
  *   texts embedded by the request; 1 for a language-model request
  * @param tokenSource
  *   `MODEL` when the provider reported usage, `ESTIMATE` when rag estimated it, `None` when no
  *   usage applies (an HTTP error or a connection failure)
  * @param estimatedCostUsd
  *   from `PriceTable` (`priceTableVersion`); `None` when the table has no verified price for the
  *   model or no usage applies
  */
final case class ModelCallLog(
    schemaVersion: String,
    event: String,
    provider: String,
    modelId: String,
    task: String,
    promptId: Option[String],
    requestId: Option[String],
    attempt: Int,
    httpAttempt: Int,
    inputCount: Int,
    inputTokens: Int,
    outputTokens: Int,
    cacheCreationInputTokens: Int,
    cacheReadInputTokens: Int,
    tokenSource: Option[TokenCountSource],
    latencyMs: Long,
    outcome: CallOutcome,
    httpStatus: Option[Int],
    stopReason: Option[String],
    estimatedCostUsd: Option[Double],
    priceTableVersion: String
)

object ModelCallLog {
  given rw: ScholarPickler.ReadWriter[ModelCallLog] = ScholarPickler.macroRW

  val SchemaVersion: String = "model-call-log-v2"
  val Event: String = "model_call"

  def toJson(r: ModelCallLog): String = ScholarPickler.write(r)

  /** A stop reason as logged: at most 40 characters of `[a-z_A-Z]`, else `other`. */
  def stopReason(raw: Option[String]): Option[String] =
    raw.map(s => if (s.matches("^[A-Za-z_]{1,40}$")) s else "other")
}

/** Where the clients send their log records. A sink failure never fails a call. */
trait ModelCallSink {
  def record(r: ModelCallLog): Unit
}

object ModelCallSink {

  /** Drops every record. */
  val none: ModelCallSink = (_: ModelCallLog) => ()

  /** Writes each record as one JSON line through `line` (service-engineer passes its `LogSink`). */
  def lines(line: String => Unit): ModelCallSink = (r: ModelCallLog) => line(ModelCallLog.toJson(r))

  /** `sink.record(r)`, with any non-fatal failure of the sink swallowed. */
  def safely(sink: ModelCallSink, r: ModelCallLog): Unit =
    if (sink != null)
      try sink.record(r)
      catch { case NonFatal(_) => () }

  /** Keeps every record in memory (tests and in-process ledgers). Thread-safe. */
  final class Collecting extends ModelCallSink {
    private val buf = new java.util.concurrent.ConcurrentLinkedQueue[ModelCallLog]()
    def record(r: ModelCallLog): Unit = { buf.add(r); () }
    def records: Vector[ModelCallLog] = {
      import scala.jdk.CollectionConverters.*
      buf.asScala.toVector
    }
  }
}

/** The price of one model, in USD per million tokens.
  *
  * @param longContextThresholdTokens
  *   when set, a request whose prompt (input plus cache-creation plus cache-read tokens) is above
  *   it is priced at the `long*` rates for every token of the request
  * @param cacheReadMultiplier
  *   cache-read tokens cost this multiple of the input rate
  * @param cacheWriteMultiplier
  *   cache-creation tokens cost this multiple of the input rate (see `PriceTable.ClaudeHaiku55`)
  * @param note
  *   what the price does not include or how it bounds the cost (free tiers, multipliers)
  */
final case class ModelPrice(
    provider: String,
    modelId: String,
    inputUsdPerMTok: Double,
    outputUsdPerMTok: Double,
    longContextThresholdTokens: Option[Int],
    longInputUsdPerMTok: Double,
    longOutputUsdPerMTok: Double,
    cacheReadMultiplier: Double,
    cacheWriteMultiplier: Double,
    source: String,
    readOn: String,
    note: String = ""
)

/** The price table of the cost ledger (`model-price-table/2`, P13B-B5 repair 01, review
  * P13B-R5-06), one documented constant (`prompts/models/models-v4.md`, and `models-v2.md` and
  * `models-v3.md` before it, list the same values). A model with no verified price has no entry,
  * and its calls log `estimatedCostUsd: null`: no price is invented. Every estimate is at list
  * price, so the ledger is an upper bound.
  *
  * Entries:
  *   - `anthropic` `claude-haiku-5-5`: $0.10 input / $0.50 output per million tokens for prompts of
  *     100K tokens or fewer, $0.50 / $2.50 above; cache reads 0.1x the input rate. Source: the
  *     Claude API reference bundled with Claude Code, read by the orchestrator on 2026-11-17 and
  *     quoted in work order P13B-B5. Cache-creation tokens are counted at 2x the input rate (`/1`:
  *     an unsourced 1.0x): 2x is the documented 1-hour cache-write multiplier for Claude Haiku 5.5
  *     in the same reference (orchestrator read, 2026-11-17, work order P13B-B5-REPAIR-01), the
  *     higher of the cache-write multipliers, so it is an upper bound. The clients send no
  *     `cache_control`, so the count is expected to be 0.
  *   - `voyage` `voyage-4-lite`: $0.02 per million tokens (input only; embeddings have no output
  *     tokens). Source: `https://docs.voyageai.com/docs/pricing`, read by the orchestrator's
  *     web-fetch agent on 2026-11-18 (page updatedAt 2026-09-29), quoted in work order
  *     P13B-B5-REPAIR-01. The page notes 200 million free tokens per account and that free credits
  *     do not apply to the Batch API; the estimate ignores the free tier (list price, an upper
  *     bound).
  *
  * Not priced: every Bedrock model (unused; the course account's Bedrock quotas are 0), so a
  * Bedrock call logs `estimatedCostUsd: null`.
  */
object PriceTable {

  val Version: String = "model-price-table/2"

  val ClaudeHaiku55: ModelPrice = ModelPrice(
    provider = "anthropic",
    modelId = "claude-haiku-5-5",
    inputUsdPerMTok = 0.10,
    outputUsdPerMTok = 0.50,
    longContextThresholdTokens = Some(100000),
    longInputUsdPerMTok = 0.50,
    longOutputUsdPerMTok = 2.50,
    cacheReadMultiplier = 0.1,
    cacheWriteMultiplier = 2.0,
    source =
      "Claude API reference bundled with Claude Code (orchestrator read, work order P13B-B5)",
    readOn = "2026-11-17",
    note = "cache creation at 2x input: the documented 1-hour cache-write multiplier for " +
      "Claude Haiku 5.5 (same reference, orchestrator read 2026-11-17), an upper bound"
  )

  val Voyage4Lite: ModelPrice = ModelPrice(
    provider = "voyage",
    modelId = "voyage-4-lite",
    inputUsdPerMTok = 0.02,
    outputUsdPerMTok = 0.0,
    longContextThresholdTokens = None,
    longInputUsdPerMTok = 0.02,
    longOutputUsdPerMTok = 0.0,
    cacheReadMultiplier = 1.0,
    cacheWriteMultiplier = 1.0,
    source = "https://docs.voyageai.com/docs/pricing (orchestrator web-fetch read, page " +
      "updatedAt 2026-09-29, work order P13B-B5-REPAIR-01)",
    readOn = "2026-11-18",
    note = "list price; the page notes 200 million free tokens per account (not applied to " +
      "the Batch API); the estimate ignores the free tier, so it is an upper bound"
  )

  val entries: Vector[ModelPrice] = Vector(ClaudeHaiku55, Voyage4Lite)

  /** The estimated USD cost of one request, or `None` when `prices` has no entry for the model. */
  def estimateUsd(
      prices: Vector[ModelPrice],
      provider: String,
      modelId: String,
      inputTokens: Int,
      outputTokens: Int,
      cacheCreationInputTokens: Int,
      cacheReadInputTokens: Int
  ): Option[Double] =
    Option(prices)
      .getOrElse(Vector.empty)
      .find(p => p.provider == provider && p.modelId == modelId)
      .map { p =>
        val prompt = inputTokens.toLong + cacheCreationInputTokens + cacheReadInputTokens
        val long = p.longContextThresholdTokens.exists(t => prompt > t)
        val in = if (long) p.longInputUsdPerMTok else p.inputUsdPerMTok
        val out = if (long) p.longOutputUsdPerMTok else p.outputUsdPerMTok
        (inputTokens.toDouble * in +
          cacheCreationInputTokens.toDouble * in * p.cacheWriteMultiplier +
          cacheReadInputTokens.toDouble * in * p.cacheReadMultiplier +
          outputTokens.toDouble * out) / 1e6
      }
}
