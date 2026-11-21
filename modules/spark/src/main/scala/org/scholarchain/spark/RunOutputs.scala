package org.scholarchain.spark

import java.nio.charset.StandardCharsets

import org.apache.hadoop.fs.Path
import org.apache.spark.sql.SparkSession
import org.apache.spark.sql.functions.{col, concat_ws}
import org.apache.spark.sql.types.StringType
import org.scholarchain.core.*
import org.scholarchain.core.config.BridgeConfig
import org.scholarchain.spark.jobs.*

/** Everything one end-to-end run produced, before writing. */
final case class EndToEnd(
    pipeline: PipelineResult,
    analytics: GraphAnalyticsResult,
    summaries: SemanticSummariesJob.Output,
    configs: Vector[(String, String, String)],
    bridge: BridgeConfig
) {

  /** Run facts for the limitations, computed once (bounded driver actions, recorded). */
  lazy val facts: RunFacts = RunFacts.compute(this)
}

/** Job 11 (export) and the run outputs: the Parquet tables, `_load-manifest.json` (core
  * `LoadManifest`) and `_run-manifest.json` (core `SparkRunManifest`, `provenance.runId` equal to
  * the run directory name). The run directory is `<outputRoot>/<sparkRunId>/`; `outputRoot` may be
  * a local path or any Hadoop file-system URI.
  */
object RunOutputs {

  val RunManifestName = "_run-manifest.json"
  val LoadManifestName = "_load-manifest.json"
  val JobName = "spark-analytics"

  // ---- the exported tables ---------------------------------------------------------------------

  /** Every exported table, its contract and its partition columns (`window_label` for a
    * window-scoped table, `window_pair` for consecutive-window tables, `summary_kind` and
    * `window_label` for semantic summaries, `drop_category` for drop records; none otherwise).
    */
  /** The PUBLISHED_IN edges (work -> venue) as core `GraphEdge` records. The ID is
    * `StableIds.publishedInEdgeId(workId, venueId, graph policy)` (review P7-WO-01 round 1 finding
    * 7), the same value as the Phase 6 inline `graphEdgeId(PUBLISHED_IN, w, v, policy, [w])`. Both
    * the `published-in` Parquet table and the PUBLISHED_IN Neptune CSV use this RDD.
    */
  def publishedIn(e: EndToEnd): org.apache.spark.rdd.RDD[GraphEdge] = {
    val ctx = e.pipeline.ctx
    val policy = ctx.graphPolicyVersion
    e.pipeline.tables.publishedIn.map { (w, v) =>
      val id = StableIds
        .publishedInEdgeId(w, v, policy)
        .fold(
          x => throw new IllegalStateException(s"PUBLISHED_IN $w -> $v: ${x.path} ${x.message}"),
          identity
        )
      GraphEdge(
        id,
        w,
        GraphEdgeType.PUBLISHED_IN,
        v,
        policy,
        Vector(w),
        Map.empty,
        ctx.derivedProvenance(
          SchemaVersions.GraphEdge,
          id,
          ctx.hadoopInputPath,
          SparkVersions.CanonicalTablesRule
        )
      )
    }
  }

  def tables(e: EndToEnd): Vector[TableSpec] = {
    import ParquetExport.*
    val r = e.pipeline
    val a = e.analytics
    val t = r.tables
    val publishedIn = RunOutputs.publishedIn(e)
    val metricsWindow = Vector(
      WindowLabel -> concat_ws(
        "-",
        col("windowStartYear").cast(StringType),
        col("windowEndYear").cast(StringType)
      )
    )
    val drops = r.inputs.rejects
      .union(t.dropped)
      .union(r.graph.dropped)
      .union(r.collaboration.dropped)
      .union(a.components.dropped)
      .union(a.paths.dropped)
      .union(a.metricsDropped)
      .union(e.summaries.dropped)
    val windowSummaries = r.inputs.selectedWorks.sparkContext.parallelize(a.temporal.summaries, 1)
    val componentSummaries =
      r.inputs.selectedWorks.sparkContext.parallelize(a.components.summaries, 1)
    Vector(
      // nodes
      table(
        "researchers",
        SchemaVersions.CanonicalResearcher,
        t.researchers,
        Vector.empty,
        Contracts.write[CanonicalResearcher]
      ),
      table(
        "researcher-resolution",
        SchemaVersions.ResearcherResolution,
        t.resolutions,
        Vector.empty,
        Contracts.write[ResearcherResolution]
      ),
      table("works", SchemaVersions.Work, t.works, Vector.empty, Contracts.write[WorkRecord]),
      table(
        "work-resolution",
        SchemaVersions.WorkResolutionRecord,
        t.workResolution,
        Vector.empty,
        Contracts.write[WorkResolutionRecord]
      ),
      table("venues", SchemaVersions.Venue, t.venues, Vector.empty, Contracts.write[Venue]),
      table("topics", SchemaVersions.Topic, t.topics, Vector.empty, Contracts.write[Topic]),
      table(
        "institutions",
        SchemaVersions.Institution,
        t.institutions,
        Vector.empty,
        Contracts.write[Institution]
      ),
      // edges
      table(
        "authored",
        SchemaVersions.AuthorshipRecord,
        t.authored,
        Vector.empty,
        Contracts.write[AuthorshipRecord]
      ),
      table(
        "published-in",
        SchemaVersions.GraphEdge,
        publishedIn,
        Vector.empty,
        Contracts.write[GraphEdge]
      ),
      table(
        "coauthor-edges",
        SchemaVersions.CoauthorEdge,
        r.graph.edges,
        byWindow(),
        Contracts.write[CoauthorEdge]
      ),
      table(
        "edge-support",
        SchemaVersions.EdgeSupportRecord,
        r.graph.support,
        byWindow(),
        Contracts.write[EdgeSupportRecord]
      ),
      // metrics
      table(
        "collaboration-stats",
        SchemaVersions.CollaborationStatsRecord,
        r.collaboration.stats,
        byWindow(),
        Contracts.write[CollaborationStatsRecord]
      ),
      table(
        "researcher-uncertainty",
        SchemaVersions.ResearcherUncertainty,
        r.collaboration.uncertainty,
        byWindow(),
        Contracts.write[ResearcherUncertainty]
      ),
      table(
        "researcher-metrics",
        SchemaVersions.ResearcherMetrics,
        a.metrics,
        metricsWindow,
        Contracts.write[ResearcherMetrics]
      ),
      // components, paths, communities, bridges, coreness
      table(
        "component-membership",
        SchemaVersions.ComponentMembership,
        a.components.memberships,
        byWindow(),
        Contracts.write[ComponentMembership]
      ),
      table(
        "components",
        SchemaVersions.ComponentRecord,
        a.components.records,
        byWindow(),
        Contracts.write[ComponentRecord]
      ),
      table(
        "component-summaries",
        SchemaVersions.ComponentSummaryRecord,
        componentSummaries,
        byWindow(),
        Contracts.write[ComponentSummaryRecord]
      ),
      table(
        "path-evidence",
        SchemaVersions.PathEvidence,
        a.paths.evidence,
        byWindow(),
        Contracts.write[PathEvidence]
      ),
      table(
        "distance-estimates",
        SchemaVersions.DistanceEstimateRecord,
        a.paths.distances,
        byWindow(),
        Contracts.write[DistanceEstimateRecord]
      ),
      table(
        "community-membership",
        SchemaVersions.CommunityMembership,
        a.communities.memberships,
        byWindow(),
        Contracts.write[CommunityMembership]
      ),
      table(
        "communities",
        SchemaVersions.CommunityRecord,
        a.communities.records,
        byWindow(),
        Contracts.write[CommunityRecord]
      ),
      table(
        "cross-community-edges",
        SchemaVersions.CrossCommunityEdge,
        a.communities.crossEdges,
        byWindow(),
        Contracts.write[CrossCommunityEdge]
      ),
      table(
        "bridges",
        SchemaVersions.BridgeRecord,
        a.bridges.records,
        byWindow(),
        Contracts.write[BridgeRecord]
      ),
      table(
        "coreness",
        SchemaVersions.CorenessRecord,
        a.kcore.records,
        byWindow(),
        Contracts.write[CorenessRecord]
      ),
      // temporal
      table(
        "temporal-changes",
        SchemaVersions.TemporalChangeRecord,
        a.temporal.changes,
        byWindowPair,
        Contracts.write[TemporalChangeRecord]
      ),
      table(
        "community-matches",
        SchemaVersions.CommunityMatchRecord,
        a.temporal.matches,
        byWindowPair,
        Contracts.write[CommunityMatchRecord]
      ),
      table(
        "window-summaries",
        SchemaVersions.WindowSummaryRecord,
        windowSummaries,
        byWindow(),
        Contracts.write[WindowSummaryRecord]
      ),
      // semantic summaries and drops
      table(
        "semantic-summaries",
        SchemaVersions.SemanticSummary,
        e.summaries.summaries,
        byKindAndWindow,
        Contracts.write[SemanticSummary]
      ),
      table(
        "drop-records",
        SchemaVersions.DropRecord,
        drops,
        Vector("drop_category" -> col("category")),
        Contracts.write[DropRecord]
      )
    )
  }

  /** The Parquet tables of job 12 (Phase 7): `work-topic-links` (the exported HAS_TOPIC source
    * records, Hadoop `WorkTopicLink`s unchanged), `affiliation-edges` (core `AffiliationEdge`) and
    * `loader-drop-records` (job 12's drops; a table of its own, so the Phase 6 `drop-records` table
    * and its record digest are unchanged).
    */
  def loaderEdgeTables(x: LoaderEdges): Vector[TableSpec] = {
    import ParquetExport.*
    Vector(
      table(
        LoaderEdgesJob.WorkTopicLinks,
        SchemaVersions.WorkTopicLink,
        x.workTopicLinks,
        Vector.empty,
        Contracts.write[WorkTopicLink]
      ),
      table(
        AffiliationEdgesTable,
        SchemaVersions.AffiliationEdge,
        x.affiliationEdges,
        Vector.empty,
        Contracts.write[AffiliationEdge]
      ),
      table(
        LoaderDropsTable,
        SchemaVersions.DropRecord,
        x.dropped,
        Vector("drop_category" -> col("category")),
        Contracts.write[DropRecord]
      )
    )
  }

  val AffiliationEdgesTable = "affiliation-edges"
  val LoaderDropsTable = "loader-drop-records"

  def preflight(
      spark: SparkSession,
      e: EndToEnd,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      runDir: String,
      specs: Vector[TableSpec]
  ): Option[String] = Preflight.check(spark, e, hadoop, resolution, runDir, specs)

  // ---- load manifest -------------------------------------------------------------------------

  /** Which table feeds which target (README "Load manifests"; storage-engineer may refine it):
    *   - NEPTUNE: the property graph. Vertex labels Researcher, Work, Venue, Topic, Institution;
    *     edge labels AUTHORED, PUBLISHED_IN, COAUTHORED_WITH (per window), and since Phase 7
    *     HAS_TOPIC and AFFILIATED_WITH;
    *   - DYNAMODB: per-key lookups the runtime answers from (metrics, resolution status,
    *     uncertainty, memberships, bridge and coreness values, path evidence, the edge support sets
    *     behind `edge-support/<edgeId>`, and since Phase 7 the evidence records behind HAS_TOPIC
    *     and AFFILIATED_WITH edges, keyed by edge ID);
    *   - S3_VECTORS: the semantic summaries (the only text to embed);
    *   - S3: every Parquet and pass-through table (the curated analytical copy; Athena and audit).
    *
    * Each target entry is listed twice in `_load-manifest.json`: as PARQUET (the Phase 6 entry,
    * kept) and in its loader format (NEPTUNE: CSV `neptune/<layout>`; DYNAMODB and S3_VECTORS:
    * JSON_LINES `jsonl/<table>`).
    */
  val Targets: Vector[(LoadTarget, String, String)] = Vector(
    (LoadTarget.NEPTUNE, "Researcher", "researchers"),
    (LoadTarget.NEPTUNE, "Work", "works"),
    (LoadTarget.NEPTUNE, "Venue", "venues"),
    (LoadTarget.NEPTUNE, "Topic", "topics"),
    (LoadTarget.NEPTUNE, "Institution", "institutions"),
    (LoadTarget.NEPTUNE, "AUTHORED", "authored"),
    (LoadTarget.NEPTUNE, "PUBLISHED_IN", "published-in"),
    (LoadTarget.NEPTUNE, "COAUTHORED_WITH", "coauthor-edges"),
    (LoadTarget.NEPTUNE, "HAS_TOPIC", LoaderEdgesJob.WorkTopicLinks),
    (LoadTarget.NEPTUNE, "AFFILIATED_WITH", AffiliationEdgesTable),
    (LoadTarget.DYNAMODB, "researcher-metrics", "researcher-metrics"),
    (LoadTarget.DYNAMODB, "researcher-resolution", "researcher-resolution"),
    (LoadTarget.DYNAMODB, "researcher-uncertainty", "researcher-uncertainty"),
    (LoadTarget.DYNAMODB, "component-membership", "component-membership"),
    (LoadTarget.DYNAMODB, "community-membership", "community-membership"),
    (LoadTarget.DYNAMODB, "bridges", "bridges"),
    (LoadTarget.DYNAMODB, "coreness", "coreness"),
    (LoadTarget.DYNAMODB, "path-evidence", "path-evidence"),
    (LoadTarget.DYNAMODB, "edge-support", "edge-support"),
    (LoadTarget.DYNAMODB, AffiliationEdgesTable, AffiliationEdgesTable),
    (LoadTarget.DYNAMODB, LoaderEdgesJob.WorkTopicLinks, LoaderEdgesJob.WorkTopicLinks),
    (LoadTarget.S3_VECTORS, "semantic-summaries", "semantic-summaries")
  )

  /** The loader-format table of one target entry: `neptune/<name>` for NEPTUNE, `jsonl/<table>` for
    * DYNAMODB and S3_VECTORS, none for S3.
    */
  def loaderTableOf(target: LoadTarget, name: String, table: String): Option[String] =
    target match {
      case LoadTarget.NEPTUNE                          => Some(LoaderExport.csvName(name))
      case LoadTarget.DYNAMODB | LoadTarget.S3_VECTORS => Some(LoaderExport.jsonLinesName(table))
      case LoadTarget.S3                               => None
    }

  def loadManifest(ctx: RunContext, runDir: String, written: Vector[WrittenTable]): LoadManifest = {
    val byName = written.map(w => w.spec.name -> w).toMap
    def entry(target: LoadTarget, name: String, w: WrittenTable) =
      LoadEntry(
        target,
        name,
        w.spec.format,
        Vector(w.path),
        w.spec.partitionColumns,
        None,
        w.recordCount,
        w.contentHash,
        w.spec.schemaVersion
      )
    def table(name: String) =
      byName.getOrElse(name, throw new IllegalArgumentException(s"no written table $name"))
    // Phase 6 PARQUET target entries, then the loader-format entries (P7-WO-02), then S3 for every
    // Parquet and pass-through table.
    val entries = Targets.map((t, n, tb) => entry(t, n, table(tb))) ++
      Targets.flatMap((t, n, tb) => loaderTableOf(t, n, tb).map(l => entry(t, n, table(l)))) ++
      written
        .filterNot(w => LoaderExport.isLoaderName(w.spec.name))
        .map(w => entry(LoadTarget.S3, w.spec.name, w))
    LoadManifest(
      ctx.sparkRunId,
      s"${runDir.stripSuffix("/")}/$RunManifestName",
      ctx.graphPolicyVersion,
      entries,
      ctx
        .derivedProvenance(
          SchemaVersions.LoadManifest,
          ctx.sparkRunId,
          runDir,
          SparkVersions.CodeVersion
        )
        .copy(outputPath = Some(s"${runDir.stripSuffix("/")}/$LoadManifestName"))
    )
  }

  // ---- run manifest --------------------------------------------------------------------------

  private def inputOf(
      spark: SparkSession,
      name: String,
      runId: Option[String],
      dir: String,
      files: Vector[String],
      count: Option[Long]
  ): RunInput = {
    val conf = spark.sparkContext.hadoopConfiguration
    val base = new Path(dir).toUri.getPath.stripSuffix("/") + "/"
    // each file is read with the FileSystem of its own path (S3A binds a FileSystem to one bucket)
    val hashed = files.map { f =>
      val p = new Path(f)
      (p.toUri.getPath.stripPrefix(base), ParquetExport.sha256(p.getFileSystem(conf), p))
    }
    RunInput(
      name,
      runId,
      dir,
      ContentHash.ofFiles(hashed).fold(v => throw new IllegalStateException(v.message), identity),
      count
    )
  }

  def inputs(
      spark: SparkSession,
      e: EndToEnd,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput
  ): Vector[RunInput] = {
    val sc = spark.sparkContext
    val l = e.pipeline.ledger
    val ctx = e.pipeline.ctx
    val c = CanonicalTablesJob.Job
    val counts = Map(
      HadoopRunInput.SelectedWorks -> l.counterValue(AnalyticsInputs.Job, "records/selected-works"),
      HadoopRunInput.Works -> l.counterValue(AnalyticsInputs.Job, "records/works"),
      HadoopRunInput.AuthorPapers -> l.counterValue(AnalyticsInputs.Job, "records/author-papers"),
      HadoopRunInput.PairCandidates -> l
        .counterValue(AnalyticsInputs.Job, "records/pair-candidates"),
      HadoopRunInput.Venues -> l.counterValue(AnalyticsInputs.Job, "records/venues"),
      HadoopRunInput.Topics -> l.counterValue(AnalyticsInputs.Job, "records/topics"),
      HadoopRunInput.Institutions -> l.counterValue(AnalyticsInputs.Job, "records/institutions"),
      // read by job 12 (Phase 7)
      LoaderEdgesJob.WorkTopicLinks -> l
        .counterValue(LoaderEdgesJob.Job, s"records/${LoaderEdgesJob.WorkTopicLinks}"),
      LoaderEdgesJob.Enrichment -> l
        .counterValue(LoaderEdgesJob.Job, s"records/${LoaderEdgesJob.Enrichment}")
    )
    val run = hadoop.runDir.stripSuffix("/")
    val hadoopStreams = counts.toVector.sortBy(_._1).map { (stream, n) =>
      inputOf(
        spark,
        s"hadoop-$stream",
        Some(ctx.hadoopRunId),
        hadoop.exportDir(stream),
        Inputs.partFiles(sc, hadoop.exportDir(stream)),
        Some(n)
      )
    }
    val er = resolution.runDir.stripSuffix("/")
    val resolverInputs = Vector(
      inputOf(
        spark,
        "resolution-identity-links",
        Some(ctx.resolutionRunId),
        er,
        Vector(resolution.linksFile(ResolutionTask.RESEARCHER_IDENTITY)),
        Some(l.counterValue(AnalyticsInputs.Job, "records/identity-links"))
      ),
      inputOf(
        spark,
        "resolution-work-links",
        Some(ctx.resolutionRunId),
        er,
        Vector(resolution.linksFile(ResolutionTask.WORK)),
        Some(l.counterValue(AnalyticsInputs.Job, "records/work-links"))
      ),
      inputOf(
        spark,
        "resolution-decisions",
        Some(ctx.resolutionRunId),
        er,
        ResolutionTask.values.toVector.flatMap(resolution.decisionFiles),
        Some(l.counterValue(AnalyticsInputs.Job, "records/decisions"))
      ),
      inputOf(
        spark,
        "resolution-run-manifest",
        Some(ctx.resolutionRunId),
        er,
        Vector(s"$er/manifest.json"),
        None
      )
    )
    val hadoopManifest = inputOf(
      spark,
      "hadoop-run-manifest",
      Some(ctx.hadoopRunId),
      run,
      Vector(s"$run/_run-manifest.json"),
      None
    )
    val configs = e.configs.map { (name, path, text) =>
      RunInput(
        name,
        None,
        path,
        ContentHash.ofFiles(Vector((new Path(path).getName, Hashing.textHash(text)))).toOption.get,
        None
      )
    }
    // the scratch checkpoint directory: recorded, not hashed into the run ID (repair R8). Its
    // contentHash is over the path text, not over checkpoint files (scratch, not an input).
    val checkpoint = RunInput(
      CheckpointInputName,
      None,
      ctx.settings.checkpointDir,
      ContentHash
        .ofFiles(Vector(("checkpointDir", Hashing.textHash(ctx.settings.checkpointDir))))
        .toOption
        .get,
      None
    )
    (hadoopManifest +: hadoopStreams) ++ resolverInputs ++ configs :+ checkpoint
  }

  /** Run manifest input entry naming the scratch checkpoint directory. */
  val CheckpointInputName: String = "spark-checkpoint-dir"

  /** The unresolved and conflict rates with their denominators, for both tasks, from the resolver
    * run manifest (`counters.<task>.input/unresolved/conflict`, including invalid and overflow
    * input) when it has them, from the decision files read (always), and the identity rate over the
    * graph's positions.
    */
  def resolutionRates(
      spark: SparkSession,
      e: EndToEnd,
      resolution: ResolutionRunInput
  ): Vector[ResolutionRate] = {
    val ref = s"${resolution.runDir.stripSuffix("/")}/manifest.json"
    val manifest = ujson.read(
      Inputs.readText(spark.sparkContext, ref).getOrElse(throw new InputException(s"$ref missing"))
    )
    val fromManifest = ResolutionTask.values.toVector.flatMap { task =>
      for {
        c <- manifest.obj.get("counters").flatMap(_.obj.get(task.toString))
        input <- c.obj.get("input").map(_.num.toLong)
      } yield {
        val u = c.obj.get("unresolved").map(_.num.toLong).getOrElse(0L)
        val k = c.obj.get("conflict").map(_.num.toLong).getOrElse(0L)
        val scope = s"resolver decisions of ${e.pipeline.ctx.resolutionRunId}"
        // A task the resolver decided nothing for is disclosed with denominator 0 and the
        // noDecisions marker (its 0.0 rates are placeholders, not measured rates; repair R2).
        if (input == 0)
          ResolutionRate(
            task,
            scope,
            0L,
            0L,
            0L,
            0.0,
            0.0,
            s"$ref counters.$task",
            noDecisions = true
          )
        else
          ResolutionRate(
            task,
            s"resolver decisions of ${e.pipeline.ctx.resolutionRunId}",
            input,
            u,
            k,
            u.toDouble / input,
            k.toDouble / input,
            s"$ref counters.$task"
          )
      }
    }
    val l = e.pipeline.ledger
    val read = AnalyticsInputs.Job
    // From the decision files actually read (always present): denominator = decisions of the task.
    val fromDecisions = ResolutionTask.values.toVector.flatMap { task =>
      val n = MatchOutcome.values.toVector.map(o => l.counterValue(read, s"decisions/$task/$o")).sum
      val scope = s"decisions read from ${e.pipeline.ctx.resolutionRunId}"
      val source = s"${resolution.runDir.stripSuffix("/")}/decisions/task=$task"
      if (n == 0)
        Some(ResolutionRate(task, scope, 0L, 0L, 0L, 0.0, 0.0, source, noDecisions = true))
      else {
        val u = l.counterValue(read, s"decisions/$task/${MatchOutcome.UNRESOLVED}")
        val k = l.counterValue(read, s"decisions/$task/${MatchOutcome.CONFLICT}")
        Some(
          ResolutionRate(
            task,
            s"decisions read from ${e.pipeline.ctx.resolutionRunId}",
            n,
            u,
            k,
            u.toDouble / n,
            k.toDouble / n,
            s"${resolution.runDir.stripSuffix("/")}/decisions/task=$task"
          )
        )
      }
    }
    val c = CanonicalTablesJob.Job
    val positions =
      l.counterValue(c, "positions/LINKED") + l.counterValue(c, "positions/UNLINKED") + l
        .counterValue(c, "positions/UNRESOLVED") + l.counterValue(c, "positions/CONFLICT")
    val graph =
      if (positions == 0) Vector.empty
      else {
        val u = l.counterValue(c, "positions/UNRESOLVED")
        val k = l.counterValue(c, "positions/CONFLICT")
        Vector(
          ResolutionRate(
            ResolutionTask.RESEARCHER_IDENTITY,
            "graph positions (selected works, accepted AUTHORED rows)",
            positions,
            u,
            k,
            u.toDouble / positions,
            k.toDouble / positions,
            s"$JobName counters $c positions/*"
          )
        )
      }
    fromManifest ++ fromDecisions ++ graph
  }

  // ---- disclosures and limitations, derived from this run's inputs and outputs (repair R3) ----

  /** The resolver run manifest as JSON (`None` when it cannot be read). */
  private def resolverManifest(
      spark: SparkSession,
      resolution: ResolutionRunInput
  ): (String, Option[ujson.Value]) = {
    val ref = s"${resolution.runDir.stripSuffix("/")}/manifest.json"
    (
      ref,
      Inputs.readText(spark.sparkContext, ref).flatMap(t => scala.util.Try(ujson.read(t)).toOption)
    )
  }

  private def num(v: ujson.Value): String = {
    val d = v.num
    if (d == math.rint(d) && math.abs(d) < 1e15) d.toLong.toString else d.toString
  }

  /** Disclosure 1. Policy versions, statuses and thresholds come from the resolver run manifest
    * `policies` (with its path as the source); the PROBABILISTIC accept counts from the decisions
    * read. A value the inputs do not hold is stated as not available. The `config-v1`
    * `entityResolution` thresholds are not used: the resolver run that produced the inputs decides.
    */
  def thresholdSensitivity(
      spark: SparkSession,
      e: EndToEnd,
      resolution: ResolutionRunInput
  ): String = {
    val (ref, manifest) = resolverManifest(spark, resolution)
    val policies = manifest.flatMap(m => scala.util.Try(m("policies")).toOption)
    val perTask = ResolutionTask.values.toVector.map { t =>
      policies.flatMap(p => scala.util.Try(p(t.toString)).toOption) match {
        case None    => s"$t: policy not available in the resolver run manifest"
        case Some(p) =>
          def field(path: String*): String =
            scala.util
              .Try(path.foldLeft(p)((v, k) => v(k)))
              .toOption
              .map(v => scala.util.Try(v.str).getOrElse(num(v)))
              .getOrElse("not available")
          s"$t: policy ${field("version")}, status ${field("status")}, accept threshold ${field("thresholds", "accept")}, reject threshold ${field("thresholds", "reject")}"
      }
    }
    val l = e.pipeline.ledger
    val read = AnalyticsInputs.Job
    val probabilistic = ResolutionTask.values.toVector.map { t =>
      val all = MatchOutcome.values.toVector
        .map(o => l.counterValue(read, s"decisionPaths/$t/${ResolutionPath.PROBABILISTIC}/$o"))
        .sum
      val accepted = l.counterValue(
        read,
        s"decisionPaths/$t/${ResolutionPath.PROBABILISTIC}/${MatchOutcome.ACCEPTED}"
      )
      s"$t: $accepted of $all PROBABILISTIC decisions accepted"
    }
    s"Results depend on the entity-resolution policies and thresholds of the resolver run that produced the inputs (source: $ref policies): " +
      perTask.mkString("; ") + s". In the decisions read: " + probabilistic.mkString("; ") +
      ". A different threshold would change which positions merge and therefore every graph metric."
  }

  /** Disclosure 3, with this run's share of uncertain positions: the non-LINKED positions and
    * (P11-REPAIR-12, contract P11-REPAIR-10 E) the LINKED positions of flagged merges (counter
    * `positions/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR`); LINKED positions whose merge was not
    * assessed (`positions/LINKED/mergeUncertaintyNotAssessed`, canonical-link-v1 links) are named.
    */
  def inheritedUncertainty(e: EndToEnd): String = {
    val l = e.pipeline.ledger
    val c = CanonicalTablesJob.Job
    val by = ResearcherResolutionStatus.values.toVector
      .map(s => s -> l.counterValue(c, s"positions/$s"))
      .toMap
    val all = by.values.sum
    val notLinked = all - by(ResearcherResolutionStatus.LINKED)
    val reason = LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR
    val flagged = l.counterValue(c, s"positions/LINKED/$reason")
    val notAssessed = l.counterValue(c, "positions/LINKED/mergeUncertaintyNotAssessed")
    val uncertain = notLinked + flagged
    val r = RejectedMappings.of(e)
    "Graph metrics inherit the uncertainty of entity resolution in BOTH directions. UNLINKED, UNRESOLVED and CONFLICT positions stay unmerged singleton nodes, so one person can appear as several nodes: that person's own C_r, W_r, components, communities, paths, bridges and coreness can be split or understated, AND each coauthor of that person sees several coauthor nodes for one person, which OVERSTATES the coauthor's C_r and W_r (and can add edges and paths between nodes of one person). " +
      s"A flagged merge (a LINKED node whose resolver cluster contains a REJECTED pair, $reason; ResearcherResolution.isFlaggedMerge, its REJECTED decisions in rejectedPairDecisionIds) is kept merged, so one node can be two or more people: its own C_r, W_r and structural metrics can be OVERSTATED, and it can join coauthors of different people. " +
      s"In this run $uncertain of $all graph positions are uncertain: $notLinked are not LINKED (UNLINKED ${by(ResearcherResolutionStatus.UNLINKED)}, UNRESOLVED ${by(ResearcherResolutionStatus.UNRESOLVED)}, CONFLICT ${by(ResearcherResolutionStatus.CONFLICT)}) and $flagged are LINKED positions of flagged merges ($reason). " +
      (if (notAssessed > 0)
         s"$notAssessed LINKED position(s) rest on canonical-link-v1 links, which were not assessed for flagged merges (ResearcherResolution.rejectedPairDecisionIds absent); they are counted as LINKED and may include flagged merges. "
       else "") +
      s"${r.sentence} " +
      "The researcher-uncertainty table states, per researcher and window, the share of C_r and W_r resting on such coauthors (non-LINKED coauthors and, where assessed, flagged-merge coauthors; researcherFlaggedMerge marks the researcher's own flag)."
  }

  /** Disclosure 4. Each metric names the partitions whose precision supports it. Every metric of
    * this run depends on BOTH partitions (repair R8, review round 2 finding 1):
    *   - identity links decide which positions are one researcher (one coauthor node);
    *   - accepted WORK links decide which record of a merged work is the representative. Positions
    *     on the other records get no node and their pairs are excluded, so the set of included
    *     works, and with it the coauthor graph, rests on work-link precision too. This holds for
    *     the counting metrics (P_r, T_r, A_r, M_r, W_r, edge weights) and equally for C_r and every
    *     structural metric (components, communities, bridges, coreness, paths, distances, temporal
    *     changes).
    *
    * Precision values are not inputs of this run.
    */
  def metricSupport(spark: SparkSession, resolution: ResolutionRunInput): Vector[MetricSupport] = {
    val (ref, manifest) = resolverManifest(spark, resolution)
    val labels = manifest.flatMap(m => scala.util.Try(m("labelsRead").bool).toOption) match {
      case Some(b) => s"labelsRead=$b in $ref"
      case None    => s"labelsRead not available in $ref"
    }
    val both = s"${MetricPartitions.Identity}; ${MetricPartitions.Work}"
    val workRule =
      "Accepted WORK links choose the representative record of a merged work; positions on the other records get no node and their pairs are excluded, so this metric also depends on work-link precision."
    def s(metric: String, extra: String) =
      MetricSupport(
        metric,
        both,
        s"Rests on accepted links whose precision is measured only on the $both partition(s) of the Phase 5 evaluation; the measured value is not an input of this run ($labels). $extra $workRule"
      )
    MetricPartitions.Metrics.map((m, what) => s(m, what))
  }

  /** The known limitations, each stated with this run's own numbers (no sample-specific text). */
  def knownLimitations(e: EndToEnd): Vector[String] = {
    val f = e.facts
    val l = e.pipeline.ledger
    val ctx = e.pipeline.ctx
    val read = AnalyticsInputs.Job
    val c1 = CanonicalTablesJob.Job
    val unresolvedIdentity = l.counterValue(
      read,
      s"decisions/${ResolutionTask.RESEARCHER_IDENTITY}/${MatchOutcome.UNRESOLVED}"
    )
    val linksRead = l.counterValue(c1, "identityLinksRead")
    val linksUsed = l.counterValue(c1, "identityLinksOnSelectedPositions")
    val windows = ctx.windows
    val equalWindows = windows.count(w =>
      l.counterValue(ComponentsJob.Job, s"components/${w.label}") == l.counterValue(
        CommunitiesJob.Job,
        s"communities/${w.label}"
      )
    )
    val overlapping = windows.combinations(2).exists {
      case Vector(a, b) => a.startYear <= b.endYear && b.startYear <= a.endYear; case _ => false
    }
    val paths =
      if (f.pathsOnConflictPairs.isEmpty) "" else s" (${f.pathsOnConflictPairs.mkString(", ")})"
    Vector(
      s"Missed work merges: the resolver run raised ${f.workConflictDecisions} WORK decision(s) as CONFLICT; they join ${f.workConflictPairsSelected} distinct pair(s) of two different works of this run. Two records of one paper raised as CONFLICT (for example an ACM and an IEEE DOI) stay two works, which OVERCOUNTS joint publications and P_r. In this run ${f.edgesOnConflictPairs} coauthor edge(s) rest on both records of such a CONFLICT pair, and ${f.pathsOnConflictPairs.size} benchmark path(s) run through both records of one$paths.",
      s"Unmerged identities: the resolver run left $unresolvedIdentity RESEARCHER_IDENTITY decision(s) UNRESOLVED (for example same-paper, same-position names that are not exact or are initials only); those positions stay singleton nodes, which can understate C_r and W_r of one person and OVERSTATE C_r and W_r of that person's coauthors (each coauthor sees several nodes for one person). ${RejectedMappings.of(e).sentence}",
      s"Only resolver links on Phase 4 selected-works records are used: ${math.max(0L, linksRead - linksUsed)} of $linksRead identity link(s) are on other source records and never become nodes.",
      s"Works without a year (${l.counterValue(c1, "worksWithoutYear")}) and dated representative works outside every configured window (${l.counterValue(c1, "worksOutsideEveryWindow")}) are counted and left out of every windowed output.",
      s"Communities use monotone label propagation (a node moves only to a smaller label), so the result depends on the researcher ID order. In this run communities equal components in $equalWindows of ${windows.size} window(s); where they do, community and bridge results add little beyond connectivity.",
      "Sampled betweenness is an estimate with relative sampling error of order 1/sqrt(sampleSize), not reported per researcher; it equals exact betweenness only when every node is a source and no BFS was truncated (a truncated BFS is recorded as converged=false).",
      s"Distance estimates: ${f.nonExactDistanceEstimates} of ${f.distanceEstimates} component estimate(s) come from a sample of sources (distanceSampleSize) and have no confidence interval.",
      "AuthorshipRecord.resolutionConfidence and CanonicalResearcher.identityConfidence are 0.0: the resolver produces no calibrated confidence; use ResearcherResolution.isUncertain / rejectedPairDecisionIds (the status alone shows a flagged merge as LINKED).",
      if (overlapping)
        "The configured windows overlap, so works in the overlap count in both and temporal changes between them are not independent."
      else "The configured windows do not overlap; a work counts in at most one window.",
      loaderEdgesLimitation(l)
    )
  }

  /** The known limitation of job 12 (Phase 7), with this run's counters. */
  def loaderEdgesLimitation(l: Ledger): String = {
    val j = LoaderEdgesJob.Job
    def c(name: String) = l.counterValue(j, name)
    val mentions = c("authorMentions")
    val mapped = c(s"authorMentions/${LoaderEdgesJob.Mapped}")
    s"HAS_TOPIC and AFFILIATED_WITH (job 12): ${c("hasTopic")} of ${c(s"records/${LoaderEdgesJob.WorkTopicLinks}")} work-topic link(s) are exported (links on unexported works or topics, derived or duplicate links are dropped and counted; ${c("hasTopic/moved")} link(s) on non-representative records of merged works moved to the representative work, ${c("hasTopic/movedDuplicates")} of them dropped as duplicates). " +
      s"${c("authorsJoined")} of ${c("enrichmentAuthors")} enrichment author(s) join exactly one researcher through graph-backed identity only (recorded basis CANONICAL_ID ${c(s"authorsJoined/basis/${ResearcherJoin.CANONICAL_ID.wire}")}, MENTION_MAPPING ${c(s"authorsJoined/basis/${ResearcherJoin.MENTION_MAPPING.wire}")}; a mention mapping is a job 1 LINKED position with its AUTHORED row; $mapped of $mentions graph position(s) carrying an enrichment author ID give one, links on records that are not Work nodes are never used); " +
      s"${l.droppedValue(j, s"${DropCategory.POLICY}/ENRICHMENT_AUTHOR_UNMATCHED")} are unmatched and ${l.droppedValue(j, s"${DropCategory.POLICY}/ENRICHMENT_AUTHOR_AMBIGUOUS")} ambiguous (dropped and counted), so researchers without such a decision have no AFFILIATED_WITH edge. " +
      s"${l.counterValue(j, "affiliatedWith")} AFFILIATED_WITH edge(s), ${l.counterValue(j, s"affiliatedWith/${AffiliationBasis.RESEARCHER_RECORD}")} of them from CanonicalResearcher.affiliationIds (job 1 fills none). Affiliation years are the years the source lists, not intervals."
  }

  def runManifest(
      spark: SparkSession,
      e: EndToEnd,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      runDir: String,
      written: Vector[WrittenTable]
  ): SparkRunManifest = {
    val r = e.pipeline
    val ctx = r.ctx
    val l = r.ledger
    SparkRunManifest(
      ctx.sparkRunId,
      JobName,
      SparkVersions.CodeVersion,
      Map(
        "canonicalTables" -> SparkVersions.CanonicalTablesRule,
        "coauthorGraph" -> SparkVersions.CoauthorGraphRule,
        "collaborationStats" -> SparkVersions.CollaborationStatsRule,
        "metrics" -> SparkVersions.MetricVersion,
        "uncertainty" -> SparkVersions.UncertaintyVersion,
        "graphAnalytics" -> SparkVersions.GraphAnalyticsRule,
        "components" -> SparkVersions.Components,
        "communities" -> SparkVersions.Communities,
        "kCore" -> SparkVersions.KCore,
        "paths" -> SparkVersions.Paths,
        "distanceEstimate" -> SparkVersions.DistanceEstimate,
        "betweenness" -> SparkVersions.Betweenness,
        "bridgeMeasures" -> SparkVersions.BridgeMeasures,
        "temporal" -> SparkVersions.Temporal,
        "loaderEdges" -> SparkVersions.LoaderEdgesRule,
        "loaderExport" -> SparkVersions.LoaderExportRule,
        "neptuneCsvLayout" -> NeptuneCsv.LayoutVersion.current,
        "summaryTemplates" -> Vector(
          SummaryTemplates.ResearcherProfile,
          SummaryTemplates.Community,
          SummaryTemplates.CollaborationPath,
          SummaryTemplates.PaperOrTopic
        ).map((n, v) => s"$n/$v").mkString(",")
      ),
      inputs(spark, e, hadoop, resolution),
      r.configDigest,
      ctx.graphPolicyVersion,
      ctx.windows,
      Map(
        "sampling.distanceSeed" -> ctx.settings.sampling.distanceSeed,
        "bridge.randomSeed" -> e.bridge.randomSeed
      ),
      ctx.settings.driverRowLimit.toLong,
      written.map(w =>
        OutputTable(
          w.spec.name,
          w.path,
          w.spec.format,
          w.spec.schemaVersion,
          w.spec.partitionColumns,
          None,
          w.recordCount,
          w.contentHash
        )
      ),
      l.jobCounters,
      e.analytics.algorithmRuns,
      l.invariantFailures,
      l.invariantsChecked.map((j, n, c) => InvariantCheck(j, n, c)),
      l.driverActions,
      RunDisclosures(
        thresholdSensitivity(spark, e, resolution),
        resolutionRates(spark, e, resolution),
        inheritedUncertainty(e),
        metricSupport(spark, resolution)
      ),
      knownLimitations(e),
      ctx
        .derivedProvenance(
          SchemaVersions.SparkRunManifest,
          ctx.sparkRunId,
          s"${hadoop.runDir},${resolution.runDir}",
          SparkVersions.CodeVersion
        )
        .copy(outputPath = Some(s"${runDir.stripSuffix("/")}/$RunManifestName"))
    )
  }

  /** Writes a small text file with the Hadoop file-system API (no overwrite). */
  def writeText(spark: SparkSession, path: String, text: String): Unit = {
    val p = new Path(path)
    val fs = p.getFileSystem(spark.sparkContext.hadoopConfiguration)
    val out = fs.create(p, false)
    try out.write(text.getBytes(StandardCharsets.UTF_8))
    finally out.close()
  }
}

/** The manifest checks run before any output is written (repair R2). */
object Preflight {

  /** `None` when both manifests would be valid; else the reason. The run manifest is checked with
    * no outputs yet; the load manifest with every table at its final path, count 0 and the empty
    * content hash (the table list, names, targets and schema versions are what can fail).
    */
  def check(
      spark: SparkSession,
      e: EndToEnd,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      runDir: String,
      specs: Vector[TableSpec]
  ): Option[String] = {
    val run = RunOutputs.runManifest(spark, e, hadoop, resolution, runDir, Vector.empty)
    val placeholders = specs.map(s =>
      WrittenTable(
        s,
        s"${runDir.stripSuffix("/")}/${s.name}",
        0L,
        Vector.empty,
        Hashing.textHash(""),
        ""
      )
    )
    val load = RunOutputs.loadManifest(e.pipeline.ctx, runDir, placeholders)
    val vs =
      SparkRunManifest.validator.validate(run).map(v => s"run manifest ${v.path}: ${v.message}") ++
        LoadManifest.validator.validate(load).map(v => s"load manifest ${v.path}: ${v.message}")
    if (vs.isEmpty) None
    else Some(s"preflight refused the run before writing anything: ${vs.take(5).mkString("; ")}")
  }
}

/** The pass-through tables of the resolver run (repair R3), byte-equal JSON lines partitioned by
  * `task`. A byte copy keeps each record's own `provenance.schemaVersion`, so a table's
  * schema-version label is the version of the records it copies, not the reader's current version
  * (P11-REPAIR-09):
  *   - `resolution-unresolved-decisions`: every UNRESOLVED decision of both tasks
  *     (`resolution-decision-v1`, the only readable version, so the label is always that one);
  *   - `resolution-conflict-decisions`: every CONFLICT decision of both tasks (same label);
  *   - `resolution-non-linked-links`: every canonical link of both tasks whose `linkStatus` is not
  *     LINKED (SINGLETON, UNRESOLVED, CONFLICTED). `canonical-link-v1` and `canonical-link-v2` are
  *     both readable (additive bump), so the label comes from the copied records (`linkLabel`): the
  *     one version they all carry; with no record copied, the one version of every link record read
  *     from the two link files; with no link record at all, the current version. A set of two
  *     versions is refused with an `InputException` before the preflight and before anything is
  *     written (one table, one schema version; the run is not split). Counters
  *     `passThrough/resolution-non-linked-links/copiedSchemaVersion/<v>` and
  *     `.../inputSchemaVersion/<v>` (job `export`) record the counts per version.
  */
object PassThroughTables {

  val NonLinkedLinks = "resolution-non-linked-links"

  def nonLinked(line: String): Boolean =
    Contracts.read[CanonicalLink](line).exists(_.linkStatus != LinkStatus.LINKED)

  /** `copied\t<version>` for a valid non-LINKED link line, `linked\t<version>` for a valid LINKED
    * one, `None` for a blank or invalid line (an invalid line is not copied: `nonLinked` is false).
    */
  def versionKey(line: String): Option[String] =
    if (line.trim.isEmpty) None
    else
      Contracts
        .read[CanonicalLink](line)
        .toOption
        .map(l =>
          (if (l.linkStatus != LinkStatus.LINKED) "copied" else "linked") + "\t" +
            l.provenance.schemaVersion
        )

  /** The label rule of `resolution-non-linked-links` (see the object comment) from the counts per
    * schema version of the copied records and of every link record read. `Left`: the refusal.
    */
  def labelOf(copied: Map[String, Long], read: Map[String, Long]): Either[String, String] = {
    val (basis, of) =
      if (copied.nonEmpty) (copied, "the non-LINKED links it would copy")
      else (read, "the resolver links read (no non-LINKED link to copy)")
    basis.keys.toVector.sorted match {
      case Vector()  => Right(SchemaVersions.CanonicalLink.current)
      case Vector(v) => Right(v)
      case vs        =>
        Left(
          s"$NonLinkedLinks: $of carry ${vs.size} schema versions " +
            vs.map(v => s"$v (${basis(v)})").mkString(", ") +
            "; a pass-through table is a byte copy with one schema version, so the run is refused"
        )
    }
  }

  /** Reads the two link files once, records the counters, and returns the table's label. */
  def linkLabel(spark: SparkSession, resolution: ResolutionRunInput, ledger: Ledger): String = {
    val files = ResolutionTask.values.toVector.map(resolution.linksFile)
    // one row per (copied or linked, schema version): at most 2 x readable versions keys
    val counts = ledger.countByKey(
      ParquetExport.Job,
      spark.sparkContext.textFile(files.mkString(","), 1).flatMap(versionKey),
      s"$NonLinkedLinks: link records per schema version"
    )
    def byVersion(kept: Boolean) =
      counts.toVector
        .flatMap { (k, n) =>
          val tab = k.indexOf('\t')
          val (kind, v) = (k.take(tab), k.drop(tab + 1))
          if (!kept || kind == "copied") Vector(v -> n) else Vector.empty
        }
        .groupMapReduce(_._1)(_._2)(_ + _)
    val copied = byVersion(kept = true)
    val read = byVersion(kept = false)
    copied.foreach((v, n) =>
      ledger.counter(ParquetExport.Job, s"passThrough/$NonLinkedLinks/copiedSchemaVersion/$v", n)
    )
    read.foreach((v, n) =>
      ledger.counter(ParquetExport.Job, s"passThrough/$NonLinkedLinks/inputSchemaVersion/$v", n)
    )
    labelOf(copied, read).fold(
      why => throw new InputException(s"${resolution.runDir.stripSuffix("/")}: $why"),
      identity
    )
  }

  def specs(
      spark: SparkSession,
      resolution: ResolutionRunInput,
      ledger: Ledger
  ): Vector[(TableSpec, Vector[PassThroughSource])] = {
    def decisions(outcome: MatchOutcome) = ResolutionTask.values.toVector.map { t =>
      PassThroughSource(
        s"task=$t",
        resolution.decisionFiles(t).find(_.contains(s"/outcome=$outcome/")).get,
        None // keep the whole file: the copy is the resolver file byte for byte
      )
    }
    val links = ResolutionTask.values.toVector.map(t =>
      PassThroughSource(s"task=$t", resolution.linksFile(t), Some(nonLinked))
    )
    // resolution-decision-v1 is the only readable version: every copied decision carries it
    val decisionVersion = SchemaVersions.ResolutionDecision.current
    Vector(
      PassThrough.spec(
        spark,
        "resolution-unresolved-decisions",
        decisionVersion,
        decisions(MatchOutcome.UNRESOLVED)
      ),
      PassThrough.spec(
        spark,
        "resolution-conflict-decisions",
        decisionVersion,
        decisions(MatchOutcome.CONFLICT)
      ),
      PassThrough.spec(spark, NonLinkedLinks, linkLabel(spark, resolution, ledger), links)
    )
  }
}

/** Facts about one run for its known limitations, computed from its inputs and outputs (repair R3:
  * no sample-specific text in a manifest).
  *
  * @param workConflictDecisions
  *   WORK decisions read with outcome CONFLICT
  * @param workConflictPairsSelected
  *   distinct pairs of two different works of this run (selected work IDs; endpoint records looked
  *   up in the all-source works) joined by such a decision
  * @param edgesOnConflictPairs
  *   coauthor edges (window-scoped) whose support set holds both records of such a pair
  * @param pathsOnConflictPairs
  *   path-evidence IDs whose hops' supporting works hold both records of such a pair
  */
final case class RunFacts(
    workConflictDecisions: Long,
    workConflictPairsSelected: Long,
    edgesOnConflictPairs: Long,
    pathsOnConflictPairs: Vector[String],
    distanceEstimates: Long,
    nonExactDistanceEstimates: Long
)

object RunFacts {

  val Job = "run-facts"

  def compute(e: EndToEnd): RunFacts = {
    val r = e.pipeline
    val a = e.analytics
    val l = r.ledger
    val part = r.ctx.partitioner
    val conflicts = r.inputs.decisions
      .filter(d => d.task == ResolutionTask.WORK && d.outcome == MatchOutcome.CONFLICT)
      .map(d => (d.leftId, d.rightId))
    val nConflicts = l.count(Job, conflicts, "WORK CONFLICT decisions read")
    // A decision endpoint is a SOURCE RECORD (resolver WORK member key). It is mapped to its Phase 4
    // work ID through the all-source works stream, keyed by the record. The two records of one
    // paper raised as CONFLICT are often a non-selected copy (for example the DBLP record that
    // carries one DOI) and a record of the other DOI, so the selected stream alone misses them.
    // Only pairs of two different works that are both selected in this run are kept.
    // (shuffle: member key, then work ID)
    val keyToWork = r.inputs.allSourceWorks
      .flatMap(w => Keys.resolverWorkMemberId(w).map(k => (k, w.workId)))
      .distinct(part.numPartitions)
    val selected = r.tables.works.map(w => (w.workId, ()))
    val pairs = conflicts
      .join(keyToWork, part)
      .map { case (_, (right, wl)) => (right, wl) }
      .join(keyToWork, part)
      .map { case (_, (wl, wr)) => (wl, wr) }
      .filter((a, b) => a != b)
      .join(selected, part)
      .map { case (wl, (wr, _)) => (wr, wl) }
      .join(selected, part)
      .map { case (wr, (wl, _)) => if (wl.compareTo(wr) < 0) (wl, wr) else (wr, wl) }
      .distinct(part.numPartitions)
      .persist()
    val nPairs =
      l.count(Job, pairs, "distinct pairs of two selected works joined by a WORK CONFLICT decision")
    // keys (edge or path IDs) whose work set holds both works of a CONFLICT pair
    def resting(byWork: org.apache.spark.rdd.RDD[(String, String)]) =
      pairs
        .join(byWork, part)
        .map { case (_, (wr, key)) => ((key, wr), ()) }
        .join(byWork.map((w, k) => ((k, w), ())), part)
        .map(_._1._1)
        .distinct(part.numPartitions)
    val edges = l.count(
      Job,
      resting(r.graph.support.map(s => (s.workId, s.edgeId))),
      "coauthor edges resting on both records of a WORK CONFLICT pair"
    )
    val pathWorks = a.paths.evidence.flatMap(p =>
      p.hops.flatMap(_.supportingWorkIds).distinct.map(w => (w, p.pathId))
    )
    val paths = l
      .takeAll(
        Job,
        resting(pathWorks),
        "benchmark paths through both records of a WORK CONFLICT pair (bounded by the benchmark queries)"
      )
      .sorted
    val distances = l.count(Job, a.paths.distances, "distance estimates")
    val nonExact =
      l.count(Job, a.paths.distances.filter(!_.exact), "sampled (non-exact) distance estimates")
    pairs.unpersist(blocking = false)
    RunFacts(nConflicts, nPairs, edges, paths, distances, nonExact)
  }
}

/** The metrics listed in disclosure 4 and the two Phase 5 calibration partitions. */
object MetricPartitions {
  val Identity = "CALIBRATION / RESEARCHER_IDENTITY"
  val Work = "CALIBRATION / WORK"

  /** metric -> what it measures (each depends on both partitions). */
  val Metrics: Vector[(String, String)] = Vector(
    "publicationCount" -> "P_r counts representative works of a canonical researcher.",
    "distinctCoauthorCount" -> "C_r counts coauthor nodes of a canonical researcher over the included works.",
    "totalCoauthorOccurrences" -> "T_r sums the coauthors per paper (team size - 1) over the representative works of a canonical researcher.",
    "averageCoauthorsPerPaper" -> "A_r = T_r / P_r for a canonical researcher.",
    "maximumCoauthorsOnOnePaper" -> "M_r maximises the coauthors per paper (team size - 1) over the representative works of a canonical researcher.",
    "weightedDegree" -> "W_r counts joint publications per coauthor node.",
    "jointPublicationCount" -> "Edge weights: distinct representative works of a pair of coauthor nodes.",
    "componentId" -> "Components of the window graph.",
    "componentSize" -> "Component sizes of the window graph.",
    "communityId" -> "Communities of the window graph.",
    "communitySize" -> "Community sizes of the window graph.",
    "crossCommunityDegree" -> "Coauthor nodes in other communities.",
    "participationCoefficient" -> "Bridge measure over communities of coauthor nodes.",
    "sampledBetweenness" -> "Sampled estimate over the window graph; see knownLimitations.",
    "coreness" -> "k-core of the window graph.",
    "pathDistance" -> "Shortest paths between coauthor nodes.",
    "distanceEstimate" -> "Average path length and effective diameter per component.",
    "temporalChange" -> "Per-researcher deltas and community matches between windows."
  )
}

/** The rejected identity mappings of one run (F1 and node-ID collisions) and the resolution
  * self-pairs dropped because of them, read from the ledger (repair R11, review round 3 finding 1).
  */
final case class RejectedMappings(
    f1Positions: Long,
    collisionPositions: Long,
    selfPairsDropped: Long
) {

  /** One sentence for the disclosures, with this run's counts. */
  def sentence: String =
    s"Rejected mappings: $f1Positions position(s) had their identity mapping rejected because it put two positions of one record on one researcher (F1, INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER) and $collisionPositions because their canonical ID equals a singleton's node ID (INTEGRITY/NODE_ID_COLLISION); they stay separate UNLINKED singletons, so the record's other authors count them as separate coauthors (an OVERSTATED C_r and W_r for those coauthors), and $selfPairsDropped mutual pair(s) between positions that would be one researcher were dropped and counted as POLICY/RESOLUTION_SELF_PAIR, never kept as edges."
}

object RejectedMappings {
  def of(e: EndToEnd): RejectedMappings = {
    val l = e.pipeline.ledger
    RejectedMappings(
      l.droppedValue(
        CanonicalTablesJob.Job,
        s"${DropCategory.INTEGRITY}/SAME_RECORD_POSITIONS_ONE_RESEARCHER"
      ),
      l.droppedValue(CanonicalTablesJob.Job, s"${DropCategory.INTEGRITY}/NODE_ID_COLLISION"),
      l.counterValue(CoauthorGraphJob.Job, "resolutionSelfPairsDropped")
    )
  }
}
