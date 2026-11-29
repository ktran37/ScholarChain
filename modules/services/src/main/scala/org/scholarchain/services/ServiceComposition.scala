package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

import scala.util.control.NonFatal

import org.scholarchain.core.config.*
import org.scholarchain.rag.embedding.EmbeddingModels
import org.scholarchain.rag.llm.{LanguageModel, LocalLanguageModel}
import org.scholarchain.rag.runtime.{RagLimits, RagSettings, SemanticPorts}
import org.scholarchain.services.api.{Routes, ServiceRole, Services}
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.*
import org.scholarchain.services.http.*
import org.scholarchain.services.ports.*
import org.scholarchain.services.resilience.DownstreamMonitor
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, Tables}

/** A `GraphQuery` whose target is swapped once the fixtures are loaded (empty before). */
final class SwitchGraph(initial: GraphQuery) extends GraphQuery {
  private val target = new AtomicReference[GraphQuery](initial)
  def set(g: GraphQuery): Unit = target.set(g)
  def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] =
    target.get.run(q)
}

/** Everything the composition needs. Tests replace the token source, settings, clock, log sink,
  * model, fixture loader, and wrap the base ports to inject faults. `syncWaitGraceMs` is a test
  * seam only (`QueryService`; P10-repair-04, R4-1): `Main` never sets it, so it is 0 in service.
  * `afterAuthenticator` is a test seam as well (review P13B-R7-08): it runs right after the
  * `Authenticator` is built, so a test can fail the composition there; `Main` never sets it. `role`
  * picks the routes the router serves (`Routes.forRole`, P10-LATE-01a; default `all`).
  */
final case class RuntimeInputs(
    config: ScholarChainConfig,
    settings: ServiceSettings,
    tokens: TokenSource,
    clock: ServiceClock = ServiceClock.system,
    log: LogSink = LogSink.stderr,
    model: LanguageModel = new LocalLanguageModel,
    ragLimits: RagLimits = RagLimits(),
    wrapGraph: GraphQuery => GraphQuery = identity,
    wrapStore: KeyValueStore => KeyValueStore = identity,
    loadFixtures: (KeyValueStore, TableNames) => Either[String, FixtureLoad] = FixtureLoader.load,
    loadSemantic: (StorageConfig, Int) => Either[String, SemanticLoad] = SemanticFixtures.load,
    loadInBackground: Boolean = false,
    runtimeTables: Map[String, String] = ServiceComposition.DefaultRuntimeTables,
    syncWaitGraceMs: Long = 0L,
    live: Option[LivePorts] = None,
    afterAuthenticator: () => Unit = () => (),
    role: ServiceRole = ServiceRole.all
)

/** The live ports of a deployed composition (P13B-B6, `deployed.DeployedComposition`): Neptune,
  * DynamoDB, S3 Vectors and S3 from storage `LiveClients`, the query embedder from rag
  * `ModelClients`. With them `ServiceComposition.build` loads no fixture and builds no in-memory
  * store: the job, idempotency, session and evidence tables are the configured DynamoDB tables, and
  * the graph and semantic context are the loaded Neptune graph and S3 Vectors indexes.
  *
  * @param checks
  *   extra readiness checks (in-process only: no call to any service)
  * @param closers
  *   closed once, in order, when the runtime stops (the model clients, then the storage clients)
  */
final case class LivePorts(
    graph: GraphQuery,
    store: KeyValueStore,
    semantic: Option[SemanticPorts],
    checks: () => Vector[Check] = () => Vector.empty,
    closers: Vector[AutoCloseable] = Vector.empty
)

/** A composed, startable service: router, host and the readiness state. */
final class ServiceRuntime private[services] (
    val router: Router,
    val services: Services,
    val operations: Operations,
    val authenticator: Authenticator,
    val runner: WorkflowRunner,
    memory: Option[MemoryKeyValueStore],
    val tables: TableNames,
    fixtures: AtomicReference[Either[String, FixtureLoad]],
    inputs: RuntimeInputs,
    loader: () => Unit
) {
  @volatile private var host: Option[HttpHost] = None

  /** The in-memory store of a local composition. A deployed composition (`RuntimeInputs.live`) has
    * none: its tables are the live DynamoDB tables.
    */
  def store: MemoryKeyValueStore =
    memory.getOrElse(
      throw new IllegalStateException("a deployed runtime has no in-memory store")
    )

  /** True when this runtime serves the live ports (deployed mode). */
  def isLive: Boolean = inputs.live.isDefined

  def fixtureState: Either[String, FixtureLoad] = fixtures.get

  def settings: ServiceSettings = inputs.settings

  /** The process role this runtime serves (P10-LATE-01a; `Routes.forRole`). */
  def role: ServiceRole = inputs.role

  /** HTTP front threads and work-pool workers busy now (operations and tests). */
  def frontActive: Int = host.map(_.frontActive).getOrElse(0)
  def workActive: Int = host.map(_.workActive).getOrElse(0)

  /** The bound probe-listener port, when `start` was given one. */
  def probePort: Option[Int] = host.flatMap(_.boundProbePort)

  /** `bind`, throwing when a listener cannot be bound (tests). */
  def start(
      bindHost: String,
      port: Int,
      probePort: Option[Int] = None,
      probeHost: Option[String] = None
  ): Int = bind(bindHost, port, probePort, probeHost).fold(why => sys.error(why), identity)

  /** Starts serving on `host:port` (0: an ephemeral port), then loading (when not yet loaded). With
    * `probePort`, a second listener on `probeHost` (default: `bindHost`) serves only `/healthz` and
    * `/readyz` (P10-repair-02 finding 1). A listener that cannot be bound is a fixed-text `Left`
    * and leaves no listener bound (P10-repair-03, R3-2).
    */
  def bind(
      bindHost: String,
      port: Int,
      probePort: Option[Int] = None,
      probeHost: Option[String] = None
  ): Either[String, Int] = {
    val observer = new RequestObserver {
      def finished(
          method: String,
          routeId: String,
          status: Int,
          millis: Long,
          requestId: String,
          traceId: String,
          principal: Option[String],
          error: Option[String]
      ): Unit = {
        operations.metrics.record(routeId, status, millis)
        inputs.log.line(
          ujson.write(
            ujson.Obj(
              "event" -> "http_request",
              "method" -> method,
              "route" -> routeId,
              "status" -> status,
              "latencyMs" -> millis.toDouble,
              "requestId" -> requestId,
              "traceId" -> traceId,
              "principal" -> principal.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
              "error" -> error.fold[ujson.Value](ujson.Null)(ujson.Str(_))
            )
          )
        )
      }
    }
    val created =
      try
        Right(
          new HttpHost(
            router,
            observer,
            bindHost,
            port,
            inputs.settings.httpThreads,
            inputs.settings.maxBodyBytes,
            inputs.settings.httpQueue,
            inputs.settings.frontThreads,
            inputs.settings.httpQueueWaitMs,
            probePort,
            probeHost
          )
        )
      catch { case e: HttpHost.BindRefused => Left(e.getMessage) }
    created.map { h =>
      h.start()
      host = Some(h)
      if (inputs.loadInBackground) {
        val t = new Thread(() => loader(), "services-fixture-load")
        t.setDaemon(true)
        t.start()
      }
      h.boundPort
    }
  }

  /** Graceful stop (finding 12): `/v1` refuses new work at once (503 `NOT_READY`, readiness false);
    * queued workflows are cancelled and running ones get `shutdownDrainMs`; every job still QUEUED
    * or RUNNING is then moved to FAILED, or to TIMED_OUT when the deadline's TIMED_OUT is already
    * in force (`QueryService.shutdown`); in-flight responses get a short grace before the listener
    * and connections close; last, the runner's watchdog stops.
    */
  private val stopped = new java.util.concurrent.atomic.AtomicBoolean(false)

  def stop(): Unit = if (stopped.compareAndSet(false, true)) {
    services.queries.shutdown()
    host.foreach(_.stop(math.min(2000L, inputs.settings.shutdownDrainMs)))
    runner.shutdown()
    authenticator.close()
    // the live clients last (P13B-B6): nothing uses them once the runner has stopped
    inputs.live.toVector
      .flatMap(_.closers)
      .foreach(c =>
        try c.close()
        catch { case NonFatal(_) => () }
      )
  }
}

object ServiceComposition {

  /** `fixtureState` of a deployed runtime: it serves the live stores and loads no fixture. */
  val LiveNoFixtures: String = "deployed mode serves the live stores; no fixture is loaded"

  /** Local retention of the in-memory store (P10-repair-02 finding 2): evidence bundles and audit
    * records are removed one job TTL after they were written. They are written after their job was
    * created, and the job expires one job TTL after its creation, so nothing reachable is removed.
    */
  def localRetention(s: ServiceSettings, bundleTable: String, sessionTable: String) =
    Map(bundleTable -> s.jobTtlSeconds, sessionTable -> s.jobTtlSeconds)

  /** Problems of a retention map: every retention must be at least the job TTL (R3-6), or a bundle
    * or audit record could be removed while its job still answers.
    */
  def retentionProblems(retention: Map[String, Long], s: ServiceSettings): Vector[String] =
    Option
      .when(retention.values.exists(_ < s.jobTtlSeconds))(
        "local retention must be at least jobTtlSeconds (evidence and audit records must outlive " +
          "their job)"
      )
      .toVector

  /** Readiness `store-capacity`: the store is not fuller than `storeReadyFillPercent`. */
  def storeHasRoom(store: MemoryKeyValueStore, s: ServiceSettings): Boolean =
    store.fill * 100.0 <= s.storeReadyFillPercent.toDouble

  /** Local physical names of the two query runtime tables and of the shared evidence lookup
    * (P15-WO-05a item 4) for a local composition. A deployed composition takes them from
    * `dynamoDb.queryJob`, `dynamoDb.idempotencyKey` and `dynamoDb.evidenceLookup` instead
    * (`DeployedComposition`); a configured `dynamoDb.evidenceLookup` replaces the local default.
    */
  val DefaultRuntimeTables: Map[String, String] = Map(
    Tables.QueryJob.id -> "scholarchain-local-query-job",
    Tables.IdempotencyKey.id -> "scholarchain-local-idempotency-key",
    Tables.EvidenceLookup.id -> "scholarchain-local-evidence-lookup"
  )

  /** The environment of the local configuration: the caller's environment plus the three model
    * placeholders of `services-local.conf`, set to the in-process model IDs.
    */
  def localEnvironment(env: Map[String, String], dimension: Int = 256): Map[String, String] =
    env ++ Map(
      "EMBEDDING_MODEL_ID" -> EmbeddingModels.LocalHashId,
      "SYNTHESIS_MODEL_ID" -> LocalLanguageModel.ModelId,
      "VERIFICATION_MODEL_ID" -> LocalLanguageModel.ModelId
    )

  /** `services-local.conf` from the classpath, resolved with `env` (core `ConfigLoader`). */
  def localConfig(env: Map[String, String]): Either[String, ScholarChainConfig] =
    Option(getClass.getResourceAsStream("/services-local.conf"))
      .toRight("services-local.conf is missing")
      .flatMap { in =>
        val text =
          try new String(in.readAllBytes(), StandardCharsets.UTF_8)
          finally in.close()
        ConfigLoader
          .load(
            Vector(ConfigDocument("services-local.conf", text)),
            HoconDocumentParser,
            localEnvironment(env)
          )
          .left
          .map(vs =>
            "configuration invalid: " + vs.take(5).map(v => s"${v.path} ${v.code}").mkString("; ")
          )
      }

  def build(in: RuntimeInputs): Either[String, ServiceRuntime] =
    try buildUnsafe(in)
    catch { case NonFatal(e) => Left(s"composition failed (${e.getClass.getSimpleName})") }

  private def buildUnsafe(in: RuntimeInputs): Either[String, ServiceRuntime] =
    for {
      _ <- Either.cond(
        in.settings.problems.isEmpty,
        (),
        "service settings: " + in.settings.problems.mkString("; ")
      )
      rag <- RagSettings.from(in.config, in.ragLimits)
      _ <- Either.cond(
        in.settings.graphProblems(rag.queryTimeoutMs).isEmpty,
        (),
        "service settings: " + in.settings.graphProblems(rag.queryTimeoutMs).mkString("; ")
      )
      dynamo <- in.config.dynamoDb.toRight("config dynamoDb section is required")
      tables <- TableNames
        .of(dynamo.physicalByLogicalId ++ in.runtimeTables ++ dynamo.evidenceLookupByLogicalId)
        .left
        .map(_.message)
      jobTable <- tables.of(Tables.QueryJob).left.map(_.message)
      keyTable <- tables.of(Tables.IdempotencyKey).left.map(_.message)
      sessionTable <- tables.of(Tables.QuerySession).left.map(_.message)
      bundleTable <- tables.of(Tables.EvidenceBundle).left.map(_.message)
      // optional (P15-WO-05a item 4): without it the evidence route uses the in-process index only
      lookupTable = tables.of(Tables.EvidenceLookup).toOption
      retention = localRetention(in.settings, bundleTable, sessionTable)
      _ <- Either.cond(
        in.live.isDefined || retentionProblems(retention, in.settings).isEmpty,
        (),
        "service settings: " + retentionProblems(retention, in.settings).mkString("; ")
      )
    } yield {
      // local retention (finding 2): bundles and audit records are reachable only through their
      // job, which has expired one job TTL after they were written (MemoryKeyValueStore). A
      // deployed composition (P13B-B6) has no in-memory store: DynamoDB TTL expires its items.
      val memory = Option.when(in.live.isEmpty)(
        new MemoryKeyValueStore(
          tables,
          () => in.clock.now(),
          in.settings.storeMaxItems,
          in.settings.storeMaxBytes,
          localRetentionSeconds = retention
        )
      )
      val switch = new SwitchGraph(new FixtureGraph(Vector.empty, Vector.empty))
      val fixtures =
        new AtomicReference[Either[String, FixtureLoad]](
          Left(
            if (in.live.isDefined) ServiceComposition.LiveNoFixtures
            else "the runtime data is loading"
          )
        )
      val semantic = new AtomicReference[Option[SemanticLoad]](None)
      val dimension = in.config.s3Vectors.dimension.getOrElse(256)
      val loader: () => Unit =
        if (in.live.isDefined) () => ()
        else
          () => {
            val store = memory.get
            val r =
              try
                for {
                  l <- in.loadFixtures(store, tables)
                  sl <- in.loadSemantic(in.config.storage, dimension)
                } yield { semantic.set(Some(sl)); l }
              catch {
                case NonFatal(e) => Left(s"fixture load failed (${e.getClass.getSimpleName})")
              }
            r.foreach(l => switch.set(l.graph))
            fixtures.set(r)
            r.left.foreach(why =>
              in.log.line(ujson.write(ujson.Obj("event" -> "fixture_load_failed", "reason" -> why)))
            )
            r.foreach(l =>
              in.log.line(
                ujson.write(
                  ujson.Obj(
                    "event" -> "fixture_load",
                    "rule" -> FixtureLoader.RuleVersion,
                    "runId" -> l.runId,
                    "sourceVersion" -> l.sourceVersion,
                    "nodes" -> l.nodes,
                    "relationships" -> l.relationships,
                    "items" -> l.items,
                    "semanticRule" -> SemanticFixtures.RuleVersion,
                    "semanticSummaries" -> semantic.get.map(_.summaries).getOrElse(0),
                    "semanticObjects" -> semantic.get.map(_.objects).getOrElse(0)
                  )
                )
              )
            )
          }
      if (!in.loadInBackground && in.live.isEmpty) loader()

      val baseGraph: GraphQuery = in.live.fold[GraphQuery](switch)(_.graph)
      val baseStore: KeyValueStore = in.live.fold[KeyValueStore](memory.get)(_.store)
      val semanticPorts: () => Option[SemanticPorts] =
        in.live.fold(() => semantic.get.map(_.ports))(l => () => l.semantic)
      val runtime = new QueryRuntime(
        in.wrapGraph(baseGraph),
        in.wrapStore(baseStore),
        in.model,
        semanticPorts,
        rag,
        in.settings,
        in.clock
      )
      val serviceMonitor = new DownstreamMonitor
      val serviceStore = runtime.guardedStore(serviceMonitor)
      val jobStore =
        new JobStore(
          serviceStore,
          jobTable,
          keyTable,
          in.clock,
          in.settings.jobTtlSeconds,
          in.settings.idempotencyTtlSeconds
        )
      val runner = new WorkflowRunner(in.settings.workers, in.settings.queueCapacity)
      val index = new EvidenceIndex(in.settings.evidenceIndexEntries)
      val lookups =
        new EvidenceLookups(lookupTable.map(serviceStore -> _), () => in.clock.now(), in.log)
      val queries =
        new QueryService(runtime, jobStore, runner, index, in.syncWaitGraceMs, in.log, lookups)
      val jobs = new JobsService(jobStore)
      val evidence =
        new EvidenceService(serviceStore, bundleTable, index, jobs, queries.jobIdOf, lookups)
      val explain = new ExplainService(serviceStore, sessionTable, evidence, jobs, queries.jobIdOf)
      val explorer = new GraphExplorer(
        () => { val m = new DownstreamMonitor; (runtime.guardedGraph(m), m) },
        in.settings,
        rag.queryTimeoutMs,
        runtime.timed
      )
      val auth = new Authenticator(in.tokens)
      // review P13B-R7-08: a composition that fails from here on stops what it started (the
      // token refresher thread and the workflow runner) before `build` returns the failure
      try {
        in.afterAuthenticator()
        val loaded = () => in.live.isDefined || fixtures.get.isRight
        val acceptsWork = () => loaded() && !queries.isStopping
        val operations = new Operations(
          () =>
            in.live match {
              case Some(l) =>
                // deployed: in-process checks only (law 12: no call to any service on a probe)
                Vector(
                  Check("token-source", auth.available),
                  Check("workers", runner.isRunning && !queries.isStopping)
                ) ++ l.checks()
              case None =>
                val store = memory.get
                Vector(
                  Check("runtime-data", loaded()),
                  Check("token-source", auth.available),
                  Check("workers", runner.isRunning && !queries.isStopping),
                  Check("store-capacity", { store.maintain(); storeHasRoom(store, in.settings) })
                )
            },
          new RequestMetrics,
          runtime.breakers,
          runner,
          () =>
            memory.fold(Map.empty[String, Long])(store =>
              Vector(
                Tables.QueryJob,
                Tables.IdempotencyKey,
                Tables.QuerySession,
                Tables.EvidenceBundle,
                Tables.EvidenceLookup
              )
                .flatMap(t => tables.of(t).toOption.map(p => t.id -> store.size(p).toLong))
                .toMap
            ),
          () =>
            Vector(
              (
                "scholarchain_jobs_reconciling",
                "Job writes the store refused that wait to be decided again.",
                queries.reconcilingJobs.toLong
              ),
              (
                "scholarchain_sync_waits",
                "Synchronous queries holding an HTTP worker.",
                queries.syncWaitsInUse.toLong
              )
            ) ++ memory.toVector.flatMap(store =>
              Vector(
                (
                  "scholarchain_store_purged",
                  "Items removed from the in-memory store by TTL sweeps and local retention.",
                  store.purged
                ),
                (
                  "scholarchain_store_fill_percent",
                  "Fill of the in-memory store, the fuller of items and bytes, in percent.",
                  store.fillPercent.toLong
                ),
                (
                  "scholarchain_store_bytes",
                  "Accounted bytes held by the in-memory store.",
                  store.totalBytes
                ),
                (
                  "scholarchain_store_capacity_bytes",
                  "Byte capacity of the in-memory store.",
                  store.maxBytes
                )
              )
            ),
          runtime.optionalBreakers
        )
        val services =
          Services(queries, jobs, evidence, explorer, explain, operations, rag.windows, acceptsWork)
        val router = new Router(Routes.forRole(in.role, services), auth, Routes.HeadAsGet)
        new ServiceRuntime(
          router,
          services,
          operations,
          auth,
          runner,
          memory,
          tables,
          fixtures,
          in,
          loader
        )
      } catch {
        case NonFatal(e) =>
          try auth.close()
          catch { case NonFatal(_) => () }
          try runner.shutdown()
          catch { case NonFatal(_) => () }
          throw e
      }
    }
}
