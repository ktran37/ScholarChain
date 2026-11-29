package org.scholarchain.services.deployed

import java.util.concurrent.atomic.AtomicBoolean

import scala.util.control.NonFatal

import org.scholarchain.core.config.*
import org.scholarchain.rag.clients.{ClientAccess, ModelCallSink, ModelClients}
import org.scholarchain.rag.embedding.EmbeddingModels
import org.scholarchain.rag.runtime.SemanticPorts
import org.scholarchain.services.api.ServiceRole
import org.scholarchain.services.{LivePorts, RuntimeInputs, ServiceComposition, ServiceRuntime}
import org.scholarchain.services.app.{Check, LogSink, ServiceClock, ServiceSettings}
import org.scholarchain.services.auth.SecretsManagerTokenSource
import org.scholarchain.services.observe.{LoggedVectorIndex, ModelUsageEvents, VectorCallEvent}
import org.scholarchain.storage.aws.LiveClients

/** How the live clients are built: `Deployed` (the ECS task: storage `LiveClients.deployed`, rag
  * `ClientAccess.Deployed`; both refuse while a test framework is on the classpath) or `Stub`
  * (offline tests only: `LiveClients.stubbed` and `ClientAccess.Stub()`, which accept only
  * `http://127.0.0.1` / `http://localhost` endpoints and base URLs).
  */
enum Access {
  case Deployed, Stub
}

/** The rules a deployed composition applies before it builds any client (rule
  * `services-deployed-refusals/2`; review P13B-R2-05 (b), P13B-R5-12; `/2`: the loopback set of
  * P13B-R7-08 and the batch provider checks of P13B-R7-03). Core accepts these values in any mode
  * (they exist for offline tests), so the composition refuses them in `deployed` mode:
  *   - any `awsEndpoints.*` override (the SDK regional endpoints only);
  *   - a `models.anthropic.baseUrl` or `models.voyage.baseUrl` other than the default
  *     (`https://api.anthropic.com`, `https://api.voyageai.com`), which also refuses every
  *     `http://` base URL;
  *   - a queue URL that is `http://` or names a loopback or unspecified host (`loopbackHost`:
  *     `localhost`, `127.0.0.0/8`, `[::1]`, `0.0.0.0`, `[::]`; review P13B-R7-08).
  *
  * Every message names the key and never the value. Keys come only from
  * `secrets.anthropicApiKeySecretId` and `secrets.voyageApiKeySecretId` (rag `ModelClients`);
  * `secrets.modelEndpointSecretId` is never read by any deployed path.
  */
object DeployedRules {

  val RuleVersion: String = "services-deployed-refusals/2"

  /** The provider switches a `deployed` process gets when its environment does not set them
    * (P13B-B6 item 2: Anthropic and Voyage by default; Bedrock when selected; `local` stays the
    * default of `local` mode only). Only for the HTTP service: a batch family states its own needs.
    */
  val ServiceProviderDefaults: Vector[(String, String)] = Vector(
    "SCHOLARCHAIN_MODELS_LLM_PROVIDER" -> ModelsConfig.Anthropic,
    "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER" -> ModelsConfig.Voyage
  )

  def withServiceProviderDefaults(env: Map[String, String]): Map[String, String] =
    env ++ ServiceProviderDefaults.filterNot((k, _) => env.get(k).exists(_.nonEmpty))

  private val Loopback4 = "^127(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}$".r

  /** A loopback or unspecified host (review P13B-R7-08): `localhost` (and `*.localhost`), every
    * address of `127.0.0.0/8`, `[::1]` (in any spelling the URI parser keeps), `0.0.0.0` and
    * `[::]`. A URL whose host cannot be parsed counts as local, so it is refused (fail closed).
    */
  def loopbackHost(url: String): Boolean =
    try
      Option(new java.net.URI(url).getHost) match {
        case None    => true
        case Some(h) =>
          val host = h.toLowerCase(java.util.Locale.ROOT).stripPrefix("[").stripSuffix("]")
          host == "localhost" || host.endsWith(".localhost") || Loopback4.matches(host) ||
          host == "0.0.0.0" || {
            host.contains(":") &&
            (try {
              val a = java.net.InetAddress.getByName(host) // an IPv6 literal: no DNS lookup
              a.isLoopbackAddress || a.isAnyLocalAddress
            } catch { case NonFatal(_) => true })
          }
      }
    catch { case NonFatal(_) => true }

  private def localOrPlain(url: String): Boolean =
    url.regionMatches(true, 0, "http://", 0, 7) || loopbackHost(url)

  /** `models.embeddingProvider` must be `voyage` (deployed HTTP service, loader, embedding worker:
    * review P13B-R7-03, a local hash vector must never reach a live index).
    */
  def embeddingProviderProblems(config: ScholarChainConfig): Vector[String] =
    Option
      .when(config == null || config.models.embeddingProvider != ModelsConfig.Voyage)(
        "deployed mode needs models.embeddingProvider voyage (local is for local mode only)"
      )
      .toVector

  /** `models.llmProvider` must be `anthropic` or `bedrock` (deployed HTTP service and the
    * entity-resolution job, review P13B-R7-03).
    */
  def llmProviderProblems(config: ScholarChainConfig): Vector[String] =
    Option
      .when(
        config == null || (config.models.llmProvider != ModelsConfig.Anthropic &&
          config.models.llmProvider != ModelsConfig.Bedrock)
      )(
        "deployed mode needs models.llmProvider anthropic or bedrock (local is for local mode only)"
      )
      .toVector

  /** The deployed-mode refusals of `config`; empty when it may be composed. */
  def problems(config: ScholarChainConfig): Vector[String] =
    if (config == null) Vector("no configuration")
    else
      config.awsEndpoints.overrides.map((field, _) =>
        s"awsEndpoints.$field must not be set in deployed mode (endpoint overrides are for offline tests)"
      ) ++
        Option
          .when(config.models.anthropic.baseUrl != AnthropicModelConfig.DefaultBaseUrl)(
            s"models.anthropic.baseUrl must be the default ${AnthropicModelConfig.DefaultBaseUrl} " +
              "in deployed mode"
          )
          .toVector ++
        Option
          .when(config.models.voyage.baseUrl != VoyageModelConfig.DefaultBaseUrl)(
            s"models.voyage.baseUrl must be the default ${VoyageModelConfig.DefaultBaseUrl} in " +
              "deployed mode"
          )
          .toVector ++
        Vector(
          "queues.embeddingQueueUrl" -> config.queues.embeddingQueueUrl,
          "queues.embeddingDlqUrl" -> config.queues.embeddingDlqUrl
        ).collect {
          case (k, Some(u)) if localOrPlain(u) =>
            s"$k must not be an http:// or localhost URL in deployed mode"
        }

  /** What the deployed HTTP service needs beyond `problems`. */
  def serviceProblems(config: ScholarChainConfig): Vector[String] =
    if (config == null) Vector("no configuration")
    else
      llmProviderProblems(config) ++
        embeddingProviderProblems(config) ++
        Option
          .when(config.secrets.apiTokenSecretId.isEmpty)(
            "refusing to start the authenticated /v1 routes: secrets.apiTokenSecretId is not configured"
          )
          .toVector ++
        Option
          .when(
            config.dynamoDb
              .forall(_.queryRuntimeByLogicalId.size != DynamoDbConfig.QueryRuntimeTables.size)
          )(
            "deployed mode needs dynamoDb.queryJob and dynamoDb.idempotencyKey (the live QueryJob and " +
              "IdempotencyKey tables)"
          )
          .toVector
}

/** The storage and model clients of one process, closed together (`close`: the model clients, then
  * the storage clients; each once).
  */
final class ProcessClients private[deployed] (
    val storage: LiveClients,
    val models: Option[ModelClients]
) extends AutoCloseable {
  private val closed = new AtomicBoolean(false)

  def isClosed: Boolean = closed.get

  def close(): Unit = if (closed.compareAndSet(false, true)) {
    models.foreach(m =>
      try m.close()
      catch { case NonFatal(_) => () }
    )
    try storage.close()
    catch { case NonFatal(_) => () }
  }

  override def toString: String =
    s"ProcessClients(${storage}, ${models.fold("no model clients")(_.toString)})"
}

object ProcessClients {

  /** Builds the storage clients and, when `withModels`, the model clients over the storage secret
    * reader (`ModelClients` reads the Anthropic and Voyage keys through it). A model-client failure
    * closes the storage clients again. Messages are fixed texts without values.
    */
  def build(
      config: ScholarChainConfig,
      access: Access,
      sink: ModelCallSink,
      withModels: Boolean
  ): Either[String, ProcessClients] = {
    val storage = access match {
      case Access.Deployed => LiveClients.deployed(config)
      case Access.Stub     => LiveClients.stubbed(config)
    }
    storage.left.map(e => s"storage clients not built: ${e.message}").flatMap { s =>
      if (!withModels) Right(new ProcessClients(s, None))
      else {
        val m = access match {
          case Access.Deployed => ModelClients.deployed(config, s.secrets, sink)
          case Access.Stub     => ModelClients.build(config, s.secrets, ClientAccess.Stub(), sink)
        }
        m match {
          case Right(mc) => Right(new ProcessClients(s, Some(mc)))
          case Left(why) =>
            s.close()
            Left(s"model clients not built: $why")
        }
      }
    }
  }
}

/** The deployed HTTP composition (P13B-B6 item 2): the live ports from storage `LiveClients`
  * (Neptune, DynamoDB, S3 Vectors, S3, Secrets Manager), the language model and the query embedder
  * from rag `ModelClients` under the provider switch, the API token from Secrets Manager
  * (`SecretsManagerTokenSource` over `LiveClients.secrets`), and the QueryJob and IdempotencyKey
  * tables from `dynamoDb.queryJob` / `dynamoDb.idempotencyKey` (`queryRuntimeByLogicalId`) instead
  * of `ServiceComposition.DefaultRuntimeTables`, and the shared `EvidenceLookup` table from
  * `dynamoDb.evidenceLookup` (`evidenceLookupByLogicalId`, P15-WO-05a item 4) when it is set;
  * without it `GET /v1/evidence/{evidenceId}` answers only on the task that built the answer.
  *
  * Events: every model HTTP request is one `model_call` line (`model-call-log-v2`) and every vector
  * call one `vector_call` line on the process log (`observe.Events`).
  *
  * Readiness adds `storage-clients` and `model-clients` (open, in process) to `token-source` and
  * `workers`; no probe calls any service. The runtime closes both client holders when it stops.
  */
object DeployedComposition {

  /** How many model requests of `models.requestTimeoutMs` a deployed job must have room for (review
    * P13B-R7-01, human decision 2026-11-18 "Derive from model budget"): planner, synthesis and
    * verification.
    */
  val JobModelCalls: Long = 3L

  /** The deployed job deadline (ms): `min(600000, max(4 x synchronousDeadlineMs, 3 x
    * models.requestTimeoutMs))` (review P13B-R7-01, human decision 2026-11-18). 360 s at the
    * Terraform defaults (`operations_synchronous_deadline_ms` 15000, a 120 s request timeout).
    */
  def asyncDeadlineMs(config: ScholarChainConfig): Long =
    math.min(
      600000L,
      math.max(
        4L * config.operations.synchronousDeadlineMs.toLong,
        JobModelCalls * config.models.requestTimeoutMs.toLong
      )
    )

  /** The services settings of a deployed configuration: `ServiceSettings.from`, with
    *   - `syncHandOff` on (review P13B-R6-05): a synchronous query not answered within
    *     `operations.synchronousDeadlineMs` is handed off to the asynchronous QueryJob path (202),
    *     so no connection outlives the CloudFront (30 s) and ALB (60 s) timeouts;
    *   - the job deadline from the model budget (`asyncDeadlineMs` above, review P13B-R7-01; the
    *     `jobTtlSeconds` rule of `ServiceSettings.problems` still applies to it);
    *   - the per-call model timeout raised to cover one model request (`models.requestTimeoutMs`
    *     plus 5 s, at least the services default, at most 600 s).
    *
    * Bounds (corrected, review P13B-R7-01): every model call goes through `GuardedModel` under the
    * job deadline less `QueryService.ModelDeadlineMarginMs`. So the whole query (planner,
    * synthesis, verification, every StructuredCall attempt and the client's HTTP retries) ends by
    * `asyncDeadlineMs` after the job started, and each single call by min(`modelTimeoutMs`, the job
    * time left less the margin). At the Terraform defaults that is a 360 s job and at most 125 s
    * per call; a full 120 s request still fits after 239.8 s of the job (the margin is 200 ms), so
    * two full-length calls and a third of up to 119.8 s fit in one job. Before this repair the job
    * deadline was 4 x the synchronous deadline (60 s at the defaults), so the 125 s per-call bound
    * never applied.
    */
  def settings(config: ScholarChainConfig): ServiceSettings = {
    val base = ServiceSettings.from(config)
    base.copy(
      asyncDeadlineMs = asyncDeadlineMs(config),
      modelTimeoutMs = math.min(
        600000L,
        math.max(base.modelTimeoutMs, config.models.requestTimeoutMs.toLong + 5000L)
      ),
      syncHandOff = true
    )
  }

  def compose(
      config: ScholarChainConfig,
      access: Access,
      log: LogSink,
      clock: ServiceClock = ServiceClock.system,
      adjust: ServiceSettings => ServiceSettings = identity,
      tokenNanoTime: () => Long = () => System.nanoTime(),
      // P10-LATE-01a: the routes this process serves; the deployed refusals do not depend on it
      role: ServiceRole = ServiceRole.all
  ): Either[String, ServiceRuntime] = {
    val refusals =
      (if (access == Access.Deployed) DeployedRules.problems(config) else Vector.empty) ++
        DeployedRules.serviceProblems(config)
    if (refusals.nonEmpty) Left(refusals.mkString("; "))
    else
      ProcessClients
        .build(config, access, ModelUsageEvents.sink(log.line), withModels = true)
        .flatMap { clients =>
          val built =
            try composeWith(config, clients, log, clock, adjust, tokenNanoTime, role)
            catch { case NonFatal(e) => Left(s"composition failed (${e.getClass.getSimpleName})") }
          built.left.foreach(_ => clients.close())
          built
        }
  }

  private def composeWith(
      config: ScholarChainConfig,
      clients: ProcessClients,
      log: LogSink,
      clock: ServiceClock,
      adjust: ServiceSettings => ServiceSettings,
      tokenNanoTime: () => Long,
      role: ServiceRole
  ): Either[String, ServiceRuntime] =
    for {
      models <- clients.models.toRight("model clients not built")
      spec <- EmbeddingModels.bind(config.models, config.s3Vectors, models.queryEmbedder)
      tokenId <- config.secrets.apiTokenSecretId.toRight("secrets.apiTokenSecretId is required")
      // the query runtime tables and, when set, the shared EvidenceLookup (P15-WO-05a item 4)
      runtimeTables = config.dynamoDb
        .map(d => d.queryRuntimeByLogicalId ++ d.evidenceLookupByLogicalId)
        .getOrElse(Map.empty)
      vectors = new LoggedVectorIndex(
        clients.storage.vectors,
        log.line,
        VectorCallEvent.logicalOf(config.s3Vectors.indexes)
      )
      live = LivePorts(
        clients.storage.graph,
        clients.storage.keyValues,
        Some(SemanticPorts(vectors, clients.storage.objects, models.queryEmbedder, spec)),
        () =>
          Vector(
            Check("storage-clients", !clients.isClosed && !clients.storage.isClosed),
            Check("model-clients", !clients.isClosed)
          ),
        Vector(clients)
      )
      rt <- ServiceComposition.build(
        RuntimeInputs(
          config,
          adjust(settings(config)),
          new SecretsManagerTokenSource(tokenId, clients.storage.secrets, nanoTime = tokenNanoTime),
          clock = clock,
          log = log,
          model = models.languageModel,
          runtimeTables = runtimeTables,
          live = Some(live),
          role = role
        )
      )
    } yield rt
}
