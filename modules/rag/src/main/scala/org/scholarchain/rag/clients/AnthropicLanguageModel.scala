package org.scholarchain.rag.clients

import java.net.URI
import java.time.Duration

import scala.util.Try

import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.Redacted

/** Settings of the Anthropic Messages API client.
  *
  * @param modelId
  *   `models.anthropic.modelId` (default `claude-haiku-5-5`, exact string, no date suffix)
  * @param baseUrl
  *   `models.anthropic.baseUrl`; joined with `/v1/messages` by `BaseUrls.join`
  * @param effort
  *   `output_config.effort`, one of `AnthropicLanguageModel.Efforts`; default `low` (a cost choice
  *   for the $25 course budget: Haiku 5.5 thinks adaptively, and `low` keeps the thinking short)
  * @param maxOutputTokens
  *   `models.maxOutputTokens`: `max_tokens` is the smaller of this and the request's own budget.
  *   Thinking tokens count against it
  * @param requestTimeoutMs
  *   `models.requestTimeoutMs`, per HTTP request
  * @param retry
  *   `models.maxRetries` and the backoff bounds
  * @param structuredOutputs
  *   when true and the request's output format has a resource copy (`OutputSchemas`), the request
  *   carries `output_config.format` = `{"type":"json_schema","schema":...}`; when false (the
  *   default) the JSON comes from the strict prompt and rag's validation (`StructuredCall`)
  */
final case class AnthropicSettings(
    modelId: String,
    baseUrl: String,
    effort: String = AnthropicLanguageModel.DefaultEffort,
    maxOutputTokens: Int,
    requestTimeoutMs: Int,
    retry: RetryPolicy,
    structuredOutputs: Boolean = false
)

/** The `LanguageModel` port over the Anthropic Messages API, on the JDK HTTP client (P13B-B5; human
  * decision 8: raw HTTP, no SDK). API facts from the Claude API reference bundled with Claude Code,
  * read by the orchestrator on 2026-11-17 and quoted in work order P13B-B5; not fetched here and
  * not verified against the live API in this build:
  *
  *   - `POST {baseUrl}/v1/messages` (`BaseUrls.join`); headers `x-api-key`, `anthropic-version:
  *     2026-10-21`, `content-type: application/json`; the response header `request-id` is logged;
  *   - no `temperature`, `top_p` or `top_k` (each returns 400 on `2026-10-21`); no assistant
  *     prefill (the messages end with the user turn, `ModelTurns`); no `fallbacks` field;
  *   - `output_config.effort` (`low` default here) and, optionally, `output_config.format`;
  *   - only `text` blocks of `content` are read (`thinking` blocks come first and are skipped);
  *   - `stop_reason` `end_turn` is a success; `max_tokens` is a truncation error
  *     (`ModelError.Refused`, outcome `TRUNCATED`); `refusal` (HTTP 200, `stop_details.category`)
  *     is `Refused`, not retried; `tool_use`, `pause_turn`, `stop_sequence` and any other value are
  *     `Refused` (outcome `UNEXPECTED_STOP`): no tool, server tool or stop sequence is sent;
  *   - usage `input_tokens`, `output_tokens`, `cache_creation_input_tokens`,
  *     `cache_read_input_tokens` give `TokenUsage` with `TokenCountSource.MODEL` (the input count
  *     is the sum of the three input fields);
  *   - retried within `retry`: connection failures and HTTP 408, 409, 429 (with `retry-after`),
  *     500, 502, 503, 504, 529; not retried: 400, 401, 403, 404, 413 and every other status. After
  *     the last retry the call is `ModelError.Transient` (a later call may succeed);
  *   - `model-retry/2` (review P13B-R5-04): a `TIMEOUT` is retried at most once
  *     (`MaxTimeoutRetries`); a `Transient` after a timed-out request, or after an answer whose
  *     `retry-after` was not waited out, has `reattempt = false`, so `StructuredCall` does not send
  *     its next attempt at once.
  *
  * The API key is given once (read by `ModelClients` through `SecretReader` from
  * `secrets.anthropicApiKeySecretId` only) and held in memory as `Redacted`; it is revealed only
  * into the `x-api-key` header. No error detail and no log record holds it (`ClientText.scrub` is a
  * second guard); error details hold the HTTP status and the provider's error `type` only.
  */
final class AnthropicLanguageModel private (
    settings: AnthropicSettings,
    val endpoint: URI,
    key: Redacted,
    transport: HttpTransport,
    sink: ModelCallSink,
    prices: Vector[ModelPrice],
    sleep: Long => Unit,
    embedding: Option[(String, String)]
) extends LanguageModel {

  val modelId: String = settings.modelId

  private def scrub(s: String) = ClientText.scrub(s, Some(key.reveal))

  /** The request body of `r` (no secret in it). */
  def body(r: ModelRequest): ujson.Obj = {
    val outputConfig = ujson.Obj("effort" -> ujson.Str(settings.effort))
    if (settings.structuredOutputs)
      OutputSchemas
        .forRequest(r.outputSchema)
        .foreach(s => outputConfig("format") = ujson.Obj("type" -> "json_schema", "schema" -> s))
    ujson.Obj(
      "model" -> ujson.Str(settings.modelId),
      "max_tokens" -> ujson.Num(math.max(1, math.min(r.maxOutputTokens, settings.maxOutputTokens))),
      "system" -> ujson.Str(r.systemPrompt),
      "messages" -> ujson.Arr(
        ujson.Obj(
          "role" -> "user",
          "content" -> ujson.Arr.from(
            ModelTurns.userBlocks(r).map(t => ujson.Obj("type" -> "text", "text" -> t))
          )
        )
      ),
      "output_config" -> outputConfig
    )
  }

  private def headers: Vector[(String, String)] = Vector(
    "x-api-key" -> key.reveal,
    "anthropic-version" -> AnthropicLanguageModel.ApiVersion,
    "content-type" -> "application/json"
  )

  def complete(request: ModelRequest): Either[ModelError, ModelResponse] =
    if (request == null) Left(ModelError.Refused("no request"))
    else {
      val payload = ujson.write(body(request))
      val timeout = Duration.ofMillis(settings.requestTimeoutMs.toLong)
      def log(
          n: Int,
          started: Long,
          outcome: CallOutcome,
          status: Option[Int],
          requestId: Option[String],
          usage: Option[AnthropicLanguageModel.Usage],
          stop: Option[String]
      ): Unit = {
        val u = usage.getOrElse(AnthropicLanguageModel.Usage(0, 0, 0, 0))
        ModelCallSink.safely(
          sink,
          ModelCallLog(
            ModelCallLog.SchemaVersion,
            ModelCallLog.Event,
            AnthropicLanguageModel.Provider,
            settings.modelId,
            request.task.toString,
            Option(request.promptId),
            requestId,
            request.attempt,
            n,
            1,
            u.input,
            u.output,
            u.cacheCreation,
            u.cacheRead,
            usage.map(_ => TokenCountSource.MODEL),
            (System.nanoTime() - started) / 1000000L,
            outcome,
            status,
            ModelCallLog.stopReason(stop),
            usage.flatMap(x =>
              PriceTable.estimateUsd(
                prices,
                AnthropicLanguageModel.Provider,
                settings.modelId,
                x.input,
                x.output,
                x.cacheCreation,
                x.cacheRead
              )
            ),
            PriceTable.Version
          )
        )
      }
      // `timeouts`: timed-out requests so far in this chain (review P13B-R5-04: a TIMEOUT is
      // retried at most once, and a chain with one ends `reattempt = false`)
      def attempt(n: Int, timeouts: Int): Either[ModelError, ModelResponse] = {
        val started = System.nanoTime()
        transport.post(endpoint, headers, payload, timeout) match {
          case Left(failure) =>
            log(n, started, CallOutcome.CONNECTION_ERROR, None, None, None, None)
            val t = timeouts + (if (failure == "TIMEOUT") 1 else 0)
            settings.retry.delayBefore(n, None) match {
              case Some(ms) if t <= AnthropicLanguageModel.MaxTimeoutRetries =>
                sleep(ms); attempt(n + 1, t)
              case _ =>
                Left(
                  ModelError.Transient(
                    scrub(s"anthropic: no response ($failure)"),
                    reattempt = t == 0
                  )
                )
            }
          case Right(reply) =>
            val rid = ClientText.requestId(reply.header("request-id"), Some(key.reveal))
            if (reply.status == 200)
              AnthropicLanguageModel.parse(reply.body) match {
                case Left(why) =>
                  log(n, started, CallOutcome.INVALID_RESPONSE, Some(200), rid, None, None)
                  Left(ModelError.Unavailable(scrub(s"anthropic: invalid response ($why)")))
                case Right(p) =>
                  val (outcome, result) = p.stopReason match {
                    case Some("end_turn") =>
                      CallOutcome.OK -> Right(
                        ModelResponse(
                          p.model.getOrElse(settings.modelId),
                          ModelTurns.answerJson(p.text),
                          p.usage.map(u =>
                            TokenUsage(
                              u.input + u.cacheCreation + u.cacheRead,
                              u.output,
                              TokenCountSource.MODEL
                            )
                          )
                        )
                      )
                    case Some("max_tokens") =>
                      CallOutcome.TRUNCATED -> Left(
                        ModelError.Refused("anthropic: output truncated at max_tokens")
                      )
                    case Some("refusal") =>
                      CallOutcome.REFUSED -> Left(
                        ModelError.Refused(
                          scrub(s"anthropic: refusal (${p.refusalCategory.getOrElse("unknown")})")
                        )
                      )
                    case other =>
                      CallOutcome.UNEXPECTED_STOP -> Left(
                        ModelError.Refused(
                          scrub(s"anthropic: unexpected stop_reason ${other.getOrElse("none")}")
                        )
                      )
                  }
                  log(n, started, outcome, Some(200), rid, p.usage, p.stopReason)
                  result
              }
            else if (AnthropicLanguageModel.RetryableStatus.contains(reply.status)) {
              log(n, started, CallOutcome.HTTP_RETRYABLE, Some(reply.status), rid, None, None)
              val retryAfter = reply.header("retry-after")
              settings.retry.delayBefore(n, retryAfter) match {
                case Some(ms) => sleep(ms); attempt(n + 1, timeouts)
                case None     =>
                  Left(
                    ModelError.Transient(
                      scrub(
                        s"anthropic: HTTP ${reply.status} ${AnthropicLanguageModel.errorType(reply.body)}"
                      ),
                      reattempt = timeouts == 0 && !RetryPolicy.asksToWait(retryAfter)
                    )
                  )
              }
            } else {
              log(n, started, CallOutcome.HTTP_ERROR, Some(reply.status), rid, None, None)
              val detail =
                scrub(
                  s"anthropic: HTTP ${reply.status} ${AnthropicLanguageModel.errorType(reply.body)}"
                )
              Left(
                if (reply.status == 400 || reply.status == 413) ModelError.Refused(detail)
                else ModelError.Unavailable(detail)
              )
            }
        }
      }
      attempt(1, 0)
    }

  override val clientDescriptor: Option[ClientDescriptor] = Some(
    ClientDescriptor(
      ClientDescriptor.Version,
      AnthropicLanguageModel.Provider,
      Some(AnthropicLanguageModel.ApiVersion),
      Some(settings.effort),
      settings.structuredOutputs,
      ModelTurns.RuleVersion,
      ModelTurns.RepairHintVersion,
      Some(BaseUrls.RuleVersion),
      embedding.map(_._1),
      embedding.map(_._2)
    )
  )

  override def toString: String = s"AnthropicLanguageModel($modelId, $endpoint, key hidden)"
}

object AnthropicLanguageModel {

  val Provider: String = "anthropic"

  /** The API version header value (work order P13B-B5 API facts, 2026-11-17). */
  val ApiVersion: String = "2026-10-21"

  val Efforts: Vector[String] = Vector("low", "medium", "high", "xhigh", "max")
  val DefaultEffort: String = "low"

  /** Statuses retried within the bound (P13B-B5 API facts). */
  val RetryableStatus: Set[Int] = Set(408, 409, 429, 500, 502, 503, 504, 529)

  /** Retries after a timed-out request, per call (review P13B-R5-04): a request that timed out on
    * the client side may still finish, and be billed, on the server.
    */
  val MaxTimeoutRetries: Int = 1

  /** The client, or why the settings are refused (model ID, effort, base URL, limits). Package
    * private (review P13B-R5-11): only `ModelClients`, which applies the `ClientAccess` rule, and
    * the client tests build one.
    *
    * @param embedding
    *   the embedding provider and model recorded in `clientDescriptor`, when they are not local
    */
  private[clients] def create(
      settings: AnthropicSettings,
      key: Redacted,
      transport: HttpTransport,
      sink: ModelCallSink,
      prices: Vector[ModelPrice] = PriceTable.entries,
      sleep: Long => Unit = (ms: Long) => Thread.sleep(ms),
      embedding: Option[(String, String)] = None
  ): Either[String, AnthropicLanguageModel] =
    if (settings == null) Left("no Anthropic settings")
    else if (key == null) Left("no Anthropic API key")
    else if (transport == null) Left("no HTTP transport")
    else if (settings.modelId == null || !settings.modelId.matches("^[A-Za-z0-9._:-]{1,256}$"))
      Left("models.anthropic.modelId must be a model ID without white space")
    else if (!Efforts.contains(settings.effort))
      Left(s"the Anthropic effort must be one of ${Efforts.mkString(", ")}")
    else if (settings.maxOutputTokens < 1) Left("models.maxOutputTokens must be positive")
    else if (settings.requestTimeoutMs < 1) Left("models.requestTimeoutMs must be positive")
    else if (settings.retry == null || settings.retry.maxRetries < 0)
      Left("models.maxRetries must not be negative")
    else
      BaseUrls
        .join(settings.baseUrl, "messages")
        .left
        .map(e => s"models.anthropic.baseUrl: $e")
        .map(uri =>
          new AnthropicLanguageModel(settings, uri, key, transport, sink, prices, sleep, embedding)
        )

  final case class Usage(input: Int, output: Int, cacheCreation: Int, cacheRead: Int)

  final case class Parsed(
      model: Option[String],
      text: String,
      stopReason: Option[String],
      refusalCategory: Option[String],
      usage: Option[Usage]
  )

  private def int(o: ujson.Obj, k: String): Int =
    o.value.get(k) match {
      case Some(ujson.Num(n)) if n >= 0 && n <= Int.MaxValue => n.toInt
      case _                                                 => 0
    }

  private def str(v: Option[ujson.Value]): Option[String] = v.collect { case ujson.Str(s) => s }

  /** A 200 body: the model, the concatenated `text` blocks (thinking blocks skipped), the stop
    * reason, the refusal category and the usage. `Left` with a fixed reason when it is not a
    * Messages response.
    */
  def parse(body: String): Either[String, Parsed] =
    Try(ujson.read(body)).toOption match {
      case Some(o: ujson.Obj) =>
        o.value.get("content") match {
          case Some(ujson.Arr(blocks)) =>
            val text = blocks.toVector.collect {
              case b: ujson.Obj if str(b.value.get("type")).contains("text") =>
                str(b.value.get("text")).getOrElse("")
            }.mkString
            val usage = o.value.get("usage").collect { case u: ujson.Obj =>
              Usage(
                int(u, "input_tokens"),
                int(u, "output_tokens"),
                int(u, "cache_creation_input_tokens"),
                int(u, "cache_read_input_tokens")
              )
            }
            val category = o.value
              .get("stop_details")
              .collect { case d: ujson.Obj =>
                str(d.value.get("category"))
              }
              .flatten
            Right(
              Parsed(
                str(o.value.get("model")),
                text,
                str(o.value.get("stop_reason")),
                category.map(c => if (c.matches("^[A-Za-z_]{1,40}$")) c else "other"),
                usage
              )
            )
          case _ => Left("no content list")
        }
      case _ => Left("not a JSON object")
    }

  /** The `error.type` of an error body (`invalid_request_error`, ...), or `unknown`. Never the
    * message.
    */
  def errorType(body: String): String =
    Try(ujson.read(body)).toOption
      .flatMap(_.objOpt)
      .flatMap(_.get("error"))
      .flatMap(_.objOpt)
      .flatMap(e => str(e.get("type")))
      .filter(_.matches("^[a-z_]{1,64}$"))
      .getOrElse("unknown")
}
