package org.scholarchain.rag.clients

import java.time.Duration

import scala.util.control.NonFatal

import software.amazon.awssdk.auth.credentials.{
  AwsBasicCredentials,
  AwsCredentialsProvider,
  DefaultCredentialsProvider,
  StaticCredentialsProvider
}

import org.scholarchain.core.config.{ConfigValidator, ModelsConfig, ScholarChainConfig}
import org.scholarchain.rag.embedding.{BatchEmbedder, EmbeddingModels}
import org.scholarchain.rag.llm.{ClientDescriptor, LanguageModel, LocalLanguageModel}
import org.scholarchain.storage.api.{Embedder, Redacted, SecretReader}

/** Where `ModelClients` may connect.
  *
  *   - `Deployed`: the configured base URLs (`https://` only: a plain-http base URL or Bedrock
  *     endpoint is refused) and, for Bedrock, the default AWS credentials chain (the ECS task
  *     role). Refused when a live provider is selected while a test framework (MUnit) is on the
  *     classpath, so no test can build a client that reaches Anthropic, Voyage or AWS.
  *   - `Stub(identity)`: offline tests. Every selected live provider must be aimed at a local stub:
  *     `models.anthropic.baseUrl` / `models.voyage.baseUrl` and, for Bedrock,
  *     `awsEndpoints.bedrockRuntime` must be set to an `http://127.0.0.1` or `http://localhost`
  *     URL; the default `https://api.anthropic.com` and `https://api.voyageai.com` are refused.
  *     Bedrock signs with a static provider that `ModelClients` builds itself from the rag-owned
  *     `StubIdentity` (review P13B-R5-10): no SDK type is in this API, and stub mode can never use
  *     the default credentials chain.
  */
enum ClientAccess {
  case Deployed
  case Stub(identity: StubIdentity = StubIdentity.Default)
}

/** Choices of the clients that the configuration contract does not carry (P13B-B3 has no field for
  * them; a configuration field would be a domain-engineer change).
  *
  * @param effort
  *   Anthropic `output_config.effort` (default `low`)
  * @param structuredOutputs
  *   send `output_config.format` with the output schema (default false: strict prompt plus rag's
  *   validation)
  * @param prices
  *   the price table of the cost estimate (default `PriceTable.entries`)
  * @param sleep
  *   the wait between retries (tests pass a recorder)
  */
final case class ModelClientOptions(
    effort: String = AnthropicLanguageModel.DefaultEffort,
    structuredOutputs: Boolean = false,
    prices: Vector[ModelPrice] = PriceTable.entries,
    sleep: Long => Unit = (ms: Long) => Thread.sleep(ms)
)

/** The language model and the embedders of one configuration, built once per process by
  * `ModelClients.build` (P13B-B5 item 4) and closed together on shutdown.
  *
  * @param languageModel
  *   synthesis, planning and ER adjudication (`models.llmProvider`): `LocalLanguageModel`,
  *   `AnthropicLanguageModel` or `BedrockLanguageModel`
  * @param documentEmbedder
  *   indexing (the loader and the embedding worker): Voyage `input_type: document`, or the local
  *   hash embedder
  * @param queryEmbedder
  *   retrieval (the semantic retriever): Voyage `input_type: query`, or the same local embedder
  */
final class ModelClients private (
    val llmProvider: String,
    val embeddingProvider: String,
    val languageModel: LanguageModel,
    val documentEmbedder: Embedder & BatchEmbedder,
    val queryEmbedder: Embedder,
    closers: Vector[AutoCloseable]
) extends AutoCloseable {

  @volatile private var closed = false

  /** The language model's client descriptor (`None` for the local model): what the query audit
    * records as `client` and hashes into the run ID (review P13B-R5-03).
    */
  def clientDescriptor: Option[ClientDescriptor] = languageModel.clientDescriptor

  def close(): Unit = synchronized {
    if (!closed) {
      closed = true
      closers.foreach(c =>
        try c.close()
        catch { case NonFatal(_) => () }
      )
    }
  }

  override def toString: String =
    s"ModelClients(llm=$llmProvider ${languageModel.modelId}, embedding=$embeddingProvider " +
      s"${documentEmbedder.modelId}/${documentEmbedder.dimension}, keys hidden)"
}

/** The provider switch (P13B-B5 item 4; the factory service-engineer calls in P13B-B6).
  *
  * Keys: the Anthropic key is read ONLY from `secrets.anthropicApiKeySecretId` and the Voyage key
  * ONLY from `secrets.voyageApiKeySecretId`, each once per `build`, through `SecretReader` (review
  * P13B-R2-05 (a)); `secrets.modelEndpointSecretId` is never read, not even as a fallback. Bedrock
  * needs no key. A key lives only inside the client, as `Redacted`.
  *
  * Refused, with a clear message that never holds a value: an unknown provider; a live provider
  * without its secret ID; an unreadable key; a Bedrock provider without `models.bedrock.modelId`; a
  * Voyage dimension other than 256, 512, 1024 or 2048 (review P13B-R2-07) or other than
  * `s3Vectors.dimension`; recorded model IDs that are not the called ones; and every `ClientAccess`
  * rule.
  */
object ModelClients {

  /** True when a test framework (MUnit) is on the classpath. */
  def testFrameworkPresent: Boolean =
    try { Class.forName("munit.Suite", false, getClass.getClassLoader); true }
    catch { case _: ClassNotFoundException | _: LinkageError => false }

  /** The deployed factory: `build(config, secrets, ClientAccess.Deployed, sink)`. */
  def deployed(
      config: ScholarChainConfig,
      secrets: SecretReader,
      sink: ModelCallSink,
      options: ModelClientOptions = ModelClientOptions()
  ): Either[String, ModelClients] =
    build(config, secrets, ClientAccess.Deployed, sink, options)

  /** The base URLs and endpoints the selected providers would connect to, by configuration key. */
  def targets(config: ScholarChainConfig): Vector[(String, Option[String])] = {
    val m = config.models
    (if (m.llmProvider == ModelsConfig.Anthropic)
       Vector("models.anthropic.baseUrl" -> Option(m.anthropic.baseUrl))
     else Vector.empty) ++
      (if (m.llmProvider == ModelsConfig.Bedrock)
         Vector("awsEndpoints.bedrockRuntime" -> config.awsEndpoints.bedrockRuntime)
       else Vector.empty) ++
      (if (m.embeddingProvider == ModelsConfig.Voyage)
         Vector("models.voyage.baseUrl" -> Option(m.voyage.baseUrl))
       else Vector.empty)
  }

  /** True when the configuration selects a provider that makes network calls. */
  def live(config: ScholarChainConfig): Boolean =
    config.models.llmProvider != ModelsConfig.Local ||
      config.models.embeddingProvider != ModelsConfig.Local

  /** The `ClientAccess` problems of `config`; empty when the clients may be built. */
  def accessProblems(config: ScholarChainConfig, access: ClientAccess): Vector[String] =
    access match {
      case ClientAccess.Deployed =>
        Option
          .when(live(config) && testFrameworkPresent)(
            "deployed model clients are refused while a test framework is on the classpath; " +
              "tests use ClientAccess.Stub with local base URLs and endpoints"
          )
          .toVector ++
          targets(config).collect {
            case (k, Some(u))
                if !ConfigValidator.endpointUrlAllowed(u) || !u.startsWith("https://") =>
              s"$k must be an https:// URL in a deployment"
          }
      case ClientAccess.Stub(identity) =>
        targets(config).collect {
          case (k, None) => s"$k must be set to a local stub URL for a stubbed client"
          case (k, Some(u)) if !BaseUrls.isLocal(u) || !ConfigValidator.endpointUrlAllowed(u) =>
            s"$k must be http://127.0.0.1 or http://localhost for a stubbed client"
        } ++ Option
          .when(identity == null)("a stubbed client needs a StubIdentity")
          .toVector
    }

  /** The static provider of a stub identity: the only SDK credentials stub mode can sign with. */
  private def stubProvider(identity: StubIdentity): AwsCredentialsProvider =
    StaticCredentialsProvider.create(
      AwsBasicCredentials.create(identity.keyId, identity.signingText)
    )

  /** The embedding provider and model a live language model records in its `ClientDescriptor`
    * (review P13B-R5-03), when the embedding provider is not local.
    */
  private def embeddingUse(m: ModelsConfig): Option[(String, String)] =
    Option.when(m.embeddingProvider != ModelsConfig.Local)(m.embeddingProvider -> m.embeddingModel)

  private def key(
      secrets: SecretReader,
      id: Option[String],
      what: String
  ): Either[String, Redacted] =
    id match {
      case None    => Left(s"secrets.${what}ApiKeySecretId is required for the $what provider")
      case Some(i) =>
        if (secrets == null) Left("no secret reader")
        else
          (try secrets.read(i)
          catch {
            case NonFatal(_) =>
              Left(org.scholarchain.storage.api.SecretError.Failed("Thrown", false))
          }) match {
            case Right(r) if r != null => Right(r)
            case Right(_)              => Left(s"the $what API key was not read (no value)")
            case Left(e)               => Left(s"the $what API key was not read: ${e.message}")
          }
    }

  /** Builds the clients of `config` under `access`. Reads each needed key once; makes no model
    * call. Every client built before a failure is closed again.
    */
  def build(
      config: ScholarChainConfig,
      secrets: SecretReader,
      access: ClientAccess,
      sink: ModelCallSink,
      options: ModelClientOptions = ModelClientOptions()
  ): Either[String, ModelClients] =
    if (config == null) Left("no configuration")
    else if (access == null) Left("no client access")
    else {
      val m = config.models
      val opts = Option(options).getOrElse(ModelClientOptions())
      val problems =
        Option
          .when(!ModelsConfig.LlmProviders.contains(m.llmProvider))(
            s"models.llmProvider must be one of ${ModelsConfig.LlmProviders.mkString(", ")}"
          )
          .toVector ++
          Option
            .when(!ModelsConfig.EmbeddingProviders.contains(m.embeddingProvider))(
              s"models.embeddingProvider must be one of ${ModelsConfig.EmbeddingProviders.mkString(", ")}"
            )
            .toVector
      if (problems.nonEmpty) Left(problems.mkString("; "))
      else {
        val ap = accessProblems(config, access)
        if (ap.nonEmpty) Left(ap.mkString("; "))
        else {
          var built = Vector.empty[AutoCloseable]
          val retry = RetryPolicy(m.maxRetries)
          lazy val transport: HttpTransport = new JdkHttpTransport(
            Duration.ofMillis(math.min(5000L, math.max(1L, m.requestTimeoutMs.toLong)))
          )
          val llm: Either[String, LanguageModel] = m.llmProvider match {
            case ModelsConfig.Local     => Right(new LocalLanguageModel)
            case ModelsConfig.Anthropic =>
              for {
                _ <- Either.cond(
                  m.synthesisModel == m.anthropic.modelId && m.verificationModel == m.anthropic.modelId,
                  (),
                  "models.synthesisModel and models.verificationModel must equal models.anthropic.modelId"
                )
                k <- key(secrets, config.secrets.anthropicApiKeySecretId, "anthropic")
                lm <- AnthropicLanguageModel.create(
                  AnthropicSettings(
                    m.anthropic.modelId,
                    m.anthropic.baseUrl,
                    opts.effort,
                    m.maxOutputTokens,
                    m.requestTimeoutMs,
                    retry,
                    opts.structuredOutputs
                  ),
                  k,
                  transport,
                  sink,
                  opts.prices,
                  opts.sleep,
                  embeddingUse(m)
                )
              } yield lm
            case _ => // bedrock
              for {
                id <- m.bedrock.invocationId.toRight(
                  "models.bedrock.modelId is required for the bedrock provider"
                )
                _ <- Either.cond(
                  m.synthesisModel == id && m.verificationModel == id,
                  (),
                  "models.synthesisModel and models.verificationModel must equal the Bedrock " +
                    "invocation ID (inferenceProfileId, else modelId)"
                )
                credentials = access match {
                  case ClientAccess.Stub(identity) => stubProvider(identity)
                  case ClientAccess.Deployed       => DefaultCredentialsProvider.builder().build()
                }
                lm <- BedrockLanguageModel.create(
                  BedrockSettings(
                    id,
                    config.application.region,
                    config.awsEndpoints.bedrockRuntime,
                    m.maxOutputTokens,
                    m.requestTimeoutMs,
                    retry
                  ),
                  credentials,
                  sink,
                  opts.prices,
                  opts.sleep,
                  embeddingUse(m)
                )
              } yield {
                built :+= lm
                if (access == ClientAccess.Deployed) credentials match {
                  case c: AutoCloseable => built :+= c
                  case _                => ()
                }
                lm
              }
          }
          val embedders: Either[String, (Embedder & BatchEmbedder, Embedder)] =
            llm.flatMap { _ =>
              m.embeddingProvider match {
                case ModelsConfig.Voyage =>
                  key(secrets, config.secrets.voyageApiKeySecretId, "voyage").flatMap { k =>
                    def voyage(t: VoyageInputType) =
                      VoyageEmbedder.create(
                        VoyageSettings(
                          m.voyage.modelId,
                          m.voyage.baseUrl,
                          m.effectiveEmbeddingDimension,
                          t,
                          m.requestTimeoutMs,
                          retry
                        ),
                        k,
                        transport,
                        sink,
                        opts.prices,
                        opts.sleep
                      )
                    for {
                      doc <- voyage(VoyageInputType.DOCUMENT)
                      _ <- EmbeddingModels.embedderFor(m, config.s3Vectors, _ => Right(doc))
                      query <- voyage(VoyageInputType.QUERY)
                    } yield (doc, query)
                  }
                case _ =>
                  EmbeddingModels.embedderFor(m, config.s3Vectors).flatMap {
                    case e: (Embedder & BatchEmbedder) => Right((e, e))
                    case e                             =>
                      val b = BatchEmbedder.sequential(e)
                      Right(
                        (
                          new Embedder with BatchEmbedder {
                            val modelId: String = e.modelId
                            val dimension: Int = e.dimension
                            def embed(text: String) = e.embed(text)
                            def embedBatch(texts: Vector[String]) = b.embedBatch(texts)
                          },
                          e
                        )
                      )
                  }
              }
            }
          (llm, embedders) match {
            case (Right(lm), Right((doc, query))) =>
              Right(new ModelClients(m.llmProvider, m.embeddingProvider, lm, doc, query, built))
            case (Left(e), _) =>
              closeAll(built); Left(e)
            case (_, Left(e)) =>
              closeAll(built); Left(e)
          }
        }
      }
    }

  private def closeAll(cs: Vector[AutoCloseable]): Unit =
    cs.foreach(c =>
      try c.close()
      catch { case NonFatal(_) => () }
    )
}
