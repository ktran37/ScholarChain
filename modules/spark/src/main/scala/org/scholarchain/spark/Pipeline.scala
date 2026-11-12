package org.scholarchain.spark

import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.core.config.{BridgeConfig, GraphConfig, SparkAnalyticsSettings}
import org.scholarchain.spark.jobs.*

/** Everything jobs 1 to 3 produce, with the run context and the ledger. */
final case class PipelineResult(
    ctx: RunContext,
    inputs: AnalyticsInputs,
    tables: CanonicalTables,
    graph: CoauthorGraph,
    collaboration: CollaborationOutputs,
    ledger: Ledger,
    inputHashes: Map[String, String],
    configDigest: String
)

/** Runs jobs 1 to 3 in order on one Hadoop run and one entity-resolution run. P6-WO-03 and P6-WO-04
  * add jobs 4 to 11 after `run`, reusing `PipelineResult`.
  */
object Pipeline {

  /** The configuration digest (part of the run ID and the manifest `configHash`). It covers every
    * configuration value the run reads: `config-v1` `graph`, the Spark settings, and `extras`, the
    * other `config-v1` values the caller uses (for `AnalyticsRunner`: `bridge`, which drives
    * sampled betweenness, and `entityResolution.policyVersion`, the identity-policy fallback).
    * Repair R3.
    *
    * `sparkAnalytics.checkpointDir` is NOT hashed (repair R8, review round 2 finding 3): it is a
    * scratch location for iterative state and changes no output, so two runs that differ only in it
    * share a run ID and `configHash`. It is still recorded in the run manifest (input
    * `spark-checkpoint-dir`, and inside the hashed `spark-analytics-config-v1` document input).
    */
  def configDigest(
      graph: GraphConfig,
      settings: SparkAnalyticsSettings,
      extras: Map[String, String] = Map.empty
  ): String =
    Hashing.textHash(
      (Vector(
        ScholarPickler.write(graph),
        ScholarPickler.write(settings.copy(checkpointDir = UnhashedCheckpointDir))
      ) ++
        extras.toVector.sortBy(_._1).map((k, v) => s"$k=$v")).mkString("\n")
    )

  /** The value that stands in for `checkpointDir` in the configuration digest. */
  val UnhashedCheckpointDir: String = "<scratch: not hashed>"

  /** `policies.RESEARCHER_IDENTITY.version` of the resolver run manifest, when present. */
  def manifestIdentityPolicy(sc: SparkContext, resolution: ResolutionRunInput): Option[String] =
    Inputs
      .readText(sc, s"${resolution.runDir.stripSuffix("/")}/manifest.json")
      .flatMap(t =>
        scala.util.Try(ujson.read(t)("policies")("RESEARCHER_IDENTITY")("version").str).toOption
      )
      .filter(_.trim.nonEmpty)

  def run(
      sc: SparkContext,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      graph: GraphConfig,
      settings: SparkAnalyticsSettings,
      attempt: Int,
      identityPolicyFallback: Option[String] = None,
      configExtras: Map[String, String] = Map.empty
  ): PipelineResult = {
    val ledger = new Ledger(settings.driverRowLimit)
    val (hadoopRunId, snapshot, hadoopManifestHash) = HadoopRunInput.check(sc, hadoop)
    val (resolutionRunId, resolutionManifestHash) = ResolutionRunInput.check(sc, resolution)
    val digest = configDigest(graph, settings, configExtras)
    val inputDigest =
      Hashing.textHash(s"hadoop=$hadoopManifestHash;resolution=$resolutionManifestHash")
    val sparkRunId = RunContext
      .runId(inputDigest, digest, attempt)
      .fold(v => throw new IllegalArgumentException(v.message), identity)
    val inputs =
      AnalyticsInputs.read(
        sc,
        hadoop,
        resolution,
        settings.partitions.graph,
        Drops(sparkRunId, snapshot)
      )

    val policies = ledger.takeOrdered(
      AnalyticsInputs.Job,
      inputs.identityLinks.map(_.policyVersion).distinct(),
      math.min(2, settings.driverRowLimit),
      "distinct identity-link policy versions (at most 2)"
    )
    val identityPolicy = policies match {
      case Vector(p) => p
      case Vector()  =>
        // No identity link at all (for example an empty resolver run): the policy version comes from
        // the resolver manifest (`policies.RESEARCHER_IDENTITY.version`), else from the caller
        // (`config-v1` `entityResolution.policyVersion`). Two different link versions stay refused.
        manifestIdentityPolicy(sc, resolution)
          .orElse(identityPolicyFallback)
          .getOrElse(
            throw new InputException(
              s"${resolution.runDir}: no RESEARCHER_IDENTITY link and no identity policy version in the resolver manifest or the configuration"
            )
          )
      case ps =>
        throw new InputException(
          s"${resolution.runDir}: several identity policy versions ${ps.mkString(", ")}"
        )
    }
    val ctx = RunContext(
      sparkRunId,
      snapshot,
      hadoopRunId,
      resolutionRunId,
      graph.policyVersion,
      graph.windows,
      identityPolicy,
      settings,
      hadoop.runDir,
      resolution.runDir
    )
    sc.setJobGroup(AnalyticsInputs.Job, AnalyticsInputs.Job, false)
    val readRejects = inputs.rejects.persist()
    val rejected = ledger
      .drops(AnalyticsInputs.Job, readRejects, "input records failing their contract, by reason")
      .values
      .sum
    val streams = Vector(
      "selected-works" -> inputs.selectedWorks,
      "works" -> inputs.allSourceWorks,
      "author-papers" -> inputs.authorPapers,
      "pair-candidates" -> inputs.pairCandidates,
      "venues" -> inputs.venues,
      "topics" -> inputs.topics,
      "institutions" -> inputs.institutions,
      "identity-links" -> inputs.identityLinks,
      "work-links" -> inputs.workLinks,
      "decisions" -> inputs.decisions
    )
    val read = streams.map { (name, rdd) =>
      val n = ledger.count(AnalyticsInputs.Job, rdd, s"$name records read")
      ledger.counter(AnalyticsInputs.Job, s"records/$name", n)
      n
    }.sum
    ledger
      .countByKey(
        AnalyticsInputs.Job,
        inputs.decisions.map(d => s"decisions/${d.task}/${d.outcome}"),
        "decisions read per task and outcome"
      )
      .foreach((k, n) => ledger.counter(AnalyticsInputs.Job, k, n))
    ledger
      .countByKey(
        AnalyticsInputs.Job,
        inputs.decisions.map(d => s"decisionPaths/${d.task}/${d.path}/${d.outcome}"),
        "decisions read per task, path and outcome"
      )
      .foreach((k, n) => ledger.counter(AnalyticsInputs.Job, k, n))
    ledger.input(AnalyticsInputs.Job, read + rejected)
    ledger.output(AnalyticsInputs.Job, read)

    sc.setJobGroup(CanonicalTablesJob.Job, CanonicalTablesJob.Job, false)
    val tables = CanonicalTablesJob.run(ctx, inputs, ledger)
    sc.setJobGroup(CoauthorGraphJob.Job, CoauthorGraphJob.Job, false)
    val coauthor = CoauthorGraphJob.run(ctx, inputs, tables, ledger)
    sc.setJobGroup(CollaborationStatsJob.Job, CollaborationStatsJob.Job, false)
    val collaboration = CollaborationStatsJob.run(ctx, tables, coauthor, ledger)
    PipelineResult(
      ctx,
      inputs,
      tables,
      coauthor,
      collaboration,
      ledger,
      Map(
        "hadoopRunManifest" -> hadoopManifestHash,
        "resolutionRunManifest" -> resolutionManifestHash,
        "inputDigest" -> inputDigest
      ),
      digest
    )
  }
}

/** Everything jobs 4 to 9 produce. */
final case class GraphAnalyticsResult(
    graph: WindowGraph,
    components: ComponentsOutput,
    paths: PathsOutput,
    communities: CommunitiesOutput,
    bridges: BridgesOutput,
    kcore: KCoreOutput,
    metrics: RDD[ResearcherMetrics],
    metricsDropped: RDD[DropRecord],
    temporal: TemporalOutput,
    algorithmRuns: Vector[AlgorithmRun]
)

/** Runs jobs 4 to 9 after `Pipeline.run`. Iterative jobs checkpoint to
  * `sparkAnalytics.checkpointDir`, which this sets on the Spark context.
  */
object GraphAnalytics {

  def run(sc: SparkContext, r: PipelineResult, bridge: BridgeConfig): GraphAnalyticsResult = {
    val ctx = r.ctx
    val ledger = r.ledger
    sc.setCheckpointDir(ctx.settings.checkpointDir)
    val g = WindowGraph.build(ctx, r.collaboration.stats, r.graph.edges)
    sc.setJobGroup(ComponentsJob.Job, ComponentsJob.Job, false)
    val components = ComponentsJob.run(ctx, g, ledger)
    sc.setJobGroup(SampledBfs.Job, SampledBfs.Job, false)
    val paths = SampledBfs.paths(ctx, g, components, ledger)
    sc.setJobGroup(CommunitiesJob.Job, CommunitiesJob.Job, false)
    val communities = CommunitiesJob.run(ctx, g, ledger)
    sc.setJobGroup(BridgesJob.Job, BridgesJob.Job, false)
    val bridges = BridgesJob.run(ctx, g, communities, bridge, ledger)
    sc.setJobGroup(KCoreJob.Job, KCoreJob.Job, false)
    val kcore = KCoreJob.run(ctx, g, ledger)
    sc.setJobGroup("researcher-metrics", "researcher-metrics", false)
    val extras = communities.memberships
      .map(m => ((m.researcherId, m.window.label), m.communityId))
      .fullOuterJoin(
        bridges.records.map(b => ((b.researcherId, b.window.label), b.participationCoefficient)),
        ctx.partitioner
      )
      .fullOuterJoin(
        kcore.records.map(c => ((c.researcherId, c.window.label), c.coreness)),
        ctx.partitioner
      )
      .mapValues { case (cb, k) =>
        MetricExtras(cb.flatMap(_._1), cb.flatMap(_._2).flatten, k)
      }
    val (metrics, metricsDropped) =
      CollaborationStatsJob.toMetrics(
        ctx,
        r.collaboration.stats,
        components.memberships,
        Some(extras)
      )
    val m = metrics.persist(StorageLevel.MEMORY_AND_DISK)
    ledger.input(
      "researcher-metrics",
      ledger.count("researcher-metrics", r.collaboration.stats, "statistics rows to assemble")
    )
    val nMetrics = ledger.count("researcher-metrics", m, "ResearcherMetrics rows")
    ledger.counter("researcher-metrics", "rows", nMetrics)
    ledger.output("researcher-metrics", nMetrics)
    ledger.drops("researcher-metrics", metricsDropped, "metrics rows dropped by reason")
    val edgeCounts = ctx.windows
      .map(w => w.label -> ledger.counterValue(CoauthorGraphJob.Job, s"edges/${w.label}"))
      .toMap
    sc.setJobGroup(TemporalJob.Job, TemporalJob.Job, false)
    val temporal = TemporalJob.run(
      ctx,
      r.collaboration.stats,
      components,
      communities,
      bridges,
      kcore,
      edgeCounts,
      ledger
    )
    val runs = ctx.windows.indices.toVector.flatMap { w =>
      val window = ctx.windows(w)
      Vector(
        AlgorithmRun(ComponentsJob.Job, window, components.summaries(w).algorithm),
        AlgorithmRun(CommunitiesJob.Job, window, communities.parameters(w)),
        AlgorithmRun(
          KCoreJob.Job,
          window,
          Iterate.parameters(SparkVersions.KCore, ctx.settings.iterations.kCore, kcore.outcomes(w))
        )
      ) ++ bridges.betweenness.get(w).map(p => AlgorithmRun(BridgesJob.Job, window, p))
    }
    GraphAnalyticsResult(
      g,
      components,
      paths,
      communities,
      bridges,
      kcore,
      m,
      metricsDropped,
      temporal,
      runs
    )
  }
}
