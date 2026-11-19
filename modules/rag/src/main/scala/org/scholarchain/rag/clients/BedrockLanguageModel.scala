package org.scholarchain.rag.clients

import java.io.ByteArrayInputStream
import java.net.URI
import java.time.Duration

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.core.exception.{SdkClientException, SdkServiceException}
import software.amazon.awssdk.http.SdkHttpClient
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.profiles.ProfileFile
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient
import software.amazon.awssdk.services.bedrockruntime.model.{
  ContentBlock,
  ConversationRole,
  ConverseRequest,
  ConverseResponse,
  InferenceConfiguration,
  Message,
  ServiceQuotaExceededException,
  SystemContentBlock
}

import org.scholarchain.rag.llm.*

/** Settings of the Bedrock client.
  *
  * @param invocationId
  *   `models.bedrock.invocationId`: the inference profile when set, else the model ID
  *   (configuration only; for example `anthropic.claude-haiku-5-5`)
  * @param region
  *   `application.region`
  * @param endpointOverride
  *   `awsEndpoints.bedrockRuntime`; tests aim it at a local stub, deployments leave it unset
  */
final case class BedrockSettings(
    invocationId: String,
    region: String,
    endpointOverride: Option[String],
    maxOutputTokens: Int,
    requestTimeoutMs: Int,
    retry: RetryPolicy
)

/** The `LanguageModel` port over Amazon Bedrock `Converse` (P13B-B5, decision 10), on the
  * SYNCHRONOUS `BedrockRuntimeClient` with an explicit `UrlConnectionHttpClient` (review
  * P13B-R1-09: no async HTTP client is on the classpath, so no `BedrockRuntimeAsyncClient`,
  * `ConverseStream` or `InvokeModelWithResponseStream`). Tested offline against a local stub only:
  * Bedrock quotas are 0 in the course account, and this client is NOT verified against the live
  * service.
  *
  *   - the request: `modelId` = the invocation ID, `system` = the system prompt, one user message
  *     (`ModelTurns`), `inferenceConfig.maxTokens` = the smaller of the request's budget and
  *     `models.maxOutputTokens`; no temperature, top-p or stop sequence;
  *   - only `text` content blocks of the output message are read (reasoning blocks are skipped);
  *   - `end_turn` is a success; `max_tokens` is a truncation error, `guardrail_intervened` and
  *     `content_filtered` are refusals, every other stop reason is unexpected: all `Refused`;
  *   - SDK retries are OFF (`AwsRetryStrategy.doNotRetry`, the same choice as storage in P13B-B4);
  *     this class applies `models.maxRetries` itself, to this idempotent request only, on a client
  *     failure (no response) and on HTTP 408, 429, 500, 502, 503 and 504; `ServiceQuotaExceeded` is
  *     never retried (a quota of 0 does not change);
  *   - credentials come from the caller (`ModelClients`: the default provider chain in a
  *     deployment; in tests a static provider that `ModelClients` builds itself from a rag
  *     `StubIdentity`, review P13B-R5-10); the SDK profile file is an empty in-memory file, so no
  *     `~/.aws` file is read for client settings.
  */
final class BedrockLanguageModel private (
    settings: BedrockSettings,
    client: BedrockRuntimeClient,
    closers: Vector[AutoCloseable],
    sink: ModelCallSink,
    prices: Vector[ModelPrice],
    sleep: Long => Unit,
    embedding: Option[(String, String)]
) extends LanguageModel
    with AutoCloseable {

  val modelId: String = settings.invocationId

  override val clientDescriptor: Option[ClientDescriptor] = Some(
    ClientDescriptor(
      ClientDescriptor.Version,
      BedrockLanguageModel.Provider,
      None,
      None,
      false,
      ModelTurns.RuleVersion,
      ModelTurns.RepairHintVersion,
      // Bedrock joins no base URL (the SDK endpoint); Voyage embeddings do
      embedding.map(_ => BaseUrls.RuleVersion),
      embedding.map(_._1),
      embedding.map(_._2)
    )
  )

  /** The Converse request of `r` (package private: no SDK type in rag's public API). */
  private[clients] def converseRequest(r: ModelRequest): ConverseRequest =
    ConverseRequest
      .builder()
      .modelId(settings.invocationId)
      .system(SystemContentBlock.fromText(r.systemPrompt))
      .messages(
        Message
          .builder()
          .role(ConversationRole.USER)
          .content(ModelTurns.userBlocks(r).map(ContentBlock.fromText).asJava)
          .build()
      )
      .inferenceConfig(
        InferenceConfiguration
          .builder()
          .maxTokens(math.max(1, math.min(r.maxOutputTokens, settings.maxOutputTokens)))
          .build()
      )
      .build()

  def complete(request: ModelRequest): Either[ModelError, ModelResponse] =
    if (request == null) Left(ModelError.Refused("no request"))
    else {
      val req = converseRequest(request)
      def log(
          n: Int,
          started: Long,
          outcome: CallOutcome,
          status: Option[Int],
          rid: Option[String],
          usage: Option[(Int, Int, Int, Int)],
          stop: Option[String]
      ): Unit = {
        val (in, out, cw, cr) = usage.getOrElse((0, 0, 0, 0))
        ModelCallSink.safely(
          sink,
          ModelCallLog(
            ModelCallLog.SchemaVersion,
            ModelCallLog.Event,
            BedrockLanguageModel.Provider,
            settings.invocationId,
            request.task.toString,
            Option(request.promptId),
            rid,
            request.attempt,
            n,
            1,
            in,
            out,
            cw,
            cr,
            usage.map(_ => TokenCountSource.MODEL),
            (System.nanoTime() - started) / 1000000L,
            outcome,
            status,
            ModelCallLog.stopReason(stop),
            usage.flatMap(_ =>
              PriceTable.estimateUsd(
                prices,
                BedrockLanguageModel.Provider,
                settings.invocationId,
                in,
                out,
                cw,
                cr
              )
            ),
            PriceTable.Version
          )
        )
      }
      def retryOr(n: Int, fail: => ModelError): Either[ModelError, ModelResponse] =
        settings.retry.delayBefore(n, None) match {
          case Some(ms) => sleep(ms); attempt(n + 1)
          case None     => Left(fail)
        }
      def attempt(n: Int): Either[ModelError, ModelResponse] = {
        val started = System.nanoTime()
        try {
          val resp: ConverseResponse = client.converse(req)
          val rid = ClientText.requestId(
            Option(resp.responseMetadata()).flatMap(m => Option(m.requestId()))
          )
          val usage = Option(resp.usage()).map(u =>
            (
              Option(u.inputTokens()).map(_.intValue).getOrElse(0),
              Option(u.outputTokens()).map(_.intValue).getOrElse(0),
              Option(u.cacheWriteInputTokens()).map(_.intValue).getOrElse(0),
              Option(u.cacheReadInputTokens()).map(_.intValue).getOrElse(0)
            )
          )
          val stop = Option(resp.stopReasonAsString())
          val text = Option(resp.output())
            .flatMap(o => Option(o.message()))
            .map(_.content().asScala.toVector.flatMap(b => Option(b.text())).mkString)
          val (outcome, result) = stop match {
            case Some("end_turn") if text.isDefined =>
              CallOutcome.OK -> Right(
                ModelResponse(
                  settings.invocationId,
                  ModelTurns.answerJson(text.get),
                  usage.map((i, o, w, c) => TokenUsage(i + w + c, o, TokenCountSource.MODEL))
                )
              )
            case Some("end_turn") =>
              CallOutcome.INVALID_RESPONSE -> Left(
                ModelError.Unavailable("bedrock: no output message")
              )
            case Some("max_tokens") =>
              CallOutcome.TRUNCATED -> Left(
                ModelError.Refused("bedrock: output truncated at max_tokens")
              )
            case Some(s @ ("guardrail_intervened" | "content_filtered")) =>
              CallOutcome.REFUSED -> Left(ModelError.Refused(s"bedrock: refused ($s)"))
            case other =>
              CallOutcome.UNEXPECTED_STOP -> Left(
                ModelError.Refused(
                  s"bedrock: unexpected stop reason ${ModelCallLog.stopReason(other).getOrElse("none")}"
                )
              )
          }
          log(n, started, outcome, Some(200), rid, usage, stop)
          result
        } catch {
          case e: ServiceQuotaExceededException =>
            log(
              n,
              started,
              CallOutcome.HTTP_ERROR,
              Option(e.statusCode()),
              BedrockLanguageModel.rid(e),
              None,
              None
            )
            Left(ModelError.Unavailable("bedrock: service quota exceeded"))
          case e: SdkServiceException =>
            val status = e.statusCode()
            val code = BedrockLanguageModel.errorCode(e)
            if (BedrockLanguageModel.RetryableStatus.contains(status)) {
              log(
                n,
                started,
                CallOutcome.HTTP_RETRYABLE,
                Some(status),
                BedrockLanguageModel.rid(e),
                None,
                None
              )
              retryOr(n, ModelError.Transient(s"bedrock: HTTP $status $code"))
            } else {
              log(
                n,
                started,
                CallOutcome.HTTP_ERROR,
                Some(status),
                BedrockLanguageModel.rid(e),
                None,
                None
              )
              Left(
                if (status == 400) ModelError.Refused(s"bedrock: HTTP $status $code")
                else ModelError.Unavailable(s"bedrock: HTTP $status $code")
              )
            }
          case _: SdkClientException =>
            log(n, started, CallOutcome.CONNECTION_ERROR, None, None, None, None)
            retryOr(n, ModelError.Transient("bedrock: no response (client failure)"))
          case NonFatal(e) =>
            log(n, started, CallOutcome.CONNECTION_ERROR, None, None, None, None)
            Left(ModelError.Unavailable(s"bedrock: ${e.getClass.getSimpleName}"))
        }
      }
      attempt(1)
    }

  /** Closes the SDK client and its HTTP client; later calls fail as unavailable. */
  def close(): Unit =
    closers.foreach(c =>
      try c.close()
      catch { case NonFatal(_) => () }
    )

  override def toString: String = s"BedrockLanguageModel($modelId, ${settings.region})"
}

object BedrockLanguageModel {

  val Provider: String = "bedrock"

  /** Statuses retried within the bound (no SDK retries). */
  val RetryableStatus: Set[Int] = Set(408, 429, 500, 502, 503, 504)

  val ConnectTimeout: Duration = Duration.ofSeconds(5)

  private[clients] def rid(e: SdkServiceException): Option[String] =
    ClientText.requestId(Option(e.requestId()))

  /** The AWS error code of `e` (`ThrottlingException`, ...), or `unknown`; never the message. */
  private[clients] def errorCode(e: SdkServiceException): String =
    (e match {
      case a: software.amazon.awssdk.awscore.exception.AwsServiceException =>
        Option(a.awsErrorDetails()).flatMap(d => Option(d.errorCode()))
      case _ => None
    }).filter(_.matches("^[A-Za-z]{1,64}$")).getOrElse("unknown")

  /** The client, or why the settings are refused. Builds the SDK client (no network call). Package
    * private (review P13B-R5-11): only `ModelClients`, which applies the `ClientAccess` rule and
    * chooses the identity (the task role, or a rag `StubIdentity`), and the client tests build one.
    */
  private[clients] def create(
      settings: BedrockSettings,
      credentials: AwsCredentialsProvider,
      sink: ModelCallSink,
      prices: Vector[ModelPrice] = PriceTable.entries,
      sleep: Long => Unit = (ms: Long) => Thread.sleep(ms),
      embedding: Option[(String, String)] = None
  ): Either[String, BedrockLanguageModel] =
    if (settings == null) Left("no Bedrock settings")
    else if (credentials == null) Left("no AWS credentials provider")
    else if (
      settings.invocationId == null || !settings.invocationId.matches("^[A-Za-z0-9._:/-]{1,2048}$")
    )
      Left("models.bedrock.modelId or inferenceProfileId must be an ID without white space")
    else if (settings.region == null || !settings.region.matches("^[a-z]{2}(-[a-z]+)+-[0-9]$"))
      Left("application.region must be an AWS region name")
    else if (
      settings.endpointOverride
        .exists(u => !org.scholarchain.core.config.ConfigValidator.endpointUrlAllowed(u))
    )
      Left(
        "awsEndpoints.bedrockRuntime must be an https:// URL or an http://localhost or " +
          "http://127.0.0.1 URL"
      )
    else if (settings.maxOutputTokens < 1) Left("models.maxOutputTokens must be positive")
    else if (settings.requestTimeoutMs < 1) Left("models.requestTimeoutMs must be positive")
    else if (settings.retry == null || settings.retry.maxRetries < 0)
      Left("models.maxRetries must not be negative")
    else
      try {
        val timeout = Duration.ofMillis(settings.requestTimeoutMs.toLong)
        val http: SdkHttpClient =
          UrlConnectionHttpClient
            .builder()
            .connectionTimeout(ConnectTimeout)
            .socketTimeout(timeout)
            .build()
        val emptyProfile = ProfileFile
          .builder()
          .content(new ByteArrayInputStream(Array.emptyByteArray))
          .`type`(ProfileFile.Type.CONFIGURATION)
          .build()
        val overrides = ClientOverrideConfiguration
          .builder()
          .retryStrategy(AwsRetryStrategy.doNotRetry())
          .apiCallTimeout(timeout.plus(ConnectTimeout).plusSeconds(5))
          .defaultProfileFile(emptyProfile)
          .defaultProfileName("default")
          .build()
        val b = BedrockRuntimeClient
          .builder()
          .httpClient(http)
          .region(Region.of(settings.region))
          .credentialsProvider(credentials)
          .overrideConfiguration(overrides)
        settings.endpointOverride.foreach(u => b.endpointOverride(URI.create(u)))
        val client =
          try b.build()
          catch { case NonFatal(e) => http.close(); throw e }
        Right(
          new BedrockLanguageModel(
            settings,
            client,
            Vector(client, http),
            sink,
            prices,
            sleep,
            embedding
          )
        )
      } catch {
        case NonFatal(e) => Left(s"the Bedrock client was not built: ${e.getClass.getSimpleName}")
      }
}
