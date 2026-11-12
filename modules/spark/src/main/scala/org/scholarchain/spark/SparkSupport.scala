package org.scholarchain.spark

import scala.collection.mutable

import org.apache.spark.HashPartitioner
import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.apache.spark.sql.SparkSession
import org.scholarchain.core.*
import org.scholarchain.core.config.SparkAnalyticsSettings

/** Code and rule versions of the Spark analytics module. They are recorded in every record's
  * `provenance.ruleVersion` and in the run counters, and they are part of the Spark run ID.
  */
object SparkVersions {

  /** Version of the whole Spark analytics code; part of the run ID. */
  val CodeVersion: String = "spark-analytics/1"

  /** Job 1: canonical researcher, work, AUTHORED, venue, topic and institution tables. */
  val CanonicalTablesRule: String = "spark-canonical-tables/1"

  /** Job 2: temporal weighted coauthorship graph. */
  val CoauthorGraphRule: String = "spark-coauthor-graph/1"

  /** Job 3: breadth and team-size statistics and the uncertainty table. */
  val CollaborationStatsRule: String = "spark-collaboration-stats/1"

  /** Definitions of P_r, C_r, T_r, A_r, M_r and W_r (README "What must be measured"). */
  val MetricVersion: String = "collaboration-metrics/1"

  /** Definitions of the per-researcher uncertainty table. */
  val UncertaintyVersion: String = "researcher-uncertainty/1"

  /** Job 4: min-label propagation (hash-min) over the window graph. */
  val Components: String = "min-label-propagation/1"

  /** Job 6: the shipped community algorithm. Synchronous weighted label propagation in which a node
    * moves only to a SMALLER label (monotone), so it always converges.
    */
  val Communities: String = "monotone-label-propagation/1"

  /** Plain synchronous label propagation (kept for the oscillation test; not used by the pipeline).
    */
  val PlainLabelPropagation: String = "label-propagation/1"

  /** Job 8: distributed k-core by iterated neighbour h-index (fixed point = peeling coreness). */
  val KCore: String = "k-core-hindex/1"

  /** Job 5: bounded BFS for benchmark pairs, parent = smallest predecessor. */
  val Paths: String = "bounded-bfs/1"

  /** Job 5: per-component distance estimate from seeded sampled-source BFS. */
  val DistanceEstimate: String = "sampled-bfs-distance/1"

  /** Job 7: optional betweenness from seeded sampled sources (Brandes dependencies). */
  val Betweenness: String = "sampled-brandes/1"

  /** Job 7: definitions of the bridge measures (participation coefficient unweighted). */
  val BridgeMeasures: String = "bridge-measures/1"

  /** `ResearcherMetrics.bridgeAlgorithm`: what `bridgeScore` stores. */
  val BridgeScore: String = "participation-coefficient/1"

  /** Job 9: definitions of the temporal comparison (consecutive windows, overlap matching). */
  val Temporal: String = "temporal-changes/1"

  /** Code version of jobs 4 to 9. */
  val GraphAnalyticsRule: String = "spark-graph-analytics/1"

  /** Job 12 (Phase 7): the HAS_TOPIC links and the AFFILIATED_WITH edges, with their join and drop
    * rules (`LoaderEdgesJob`). Version 2 (repair 02 step B): graph-backed joins only, the join
    * basis on every AUTHOR_ENRICHMENT edge, HAS_TOPIC links moved to the representative work. Not
    * part of the run ID.
    */
  val LoaderEdgesRule: String = "spark-loader-edges/2"

  /** Job 13 (Phase 7): the loader-ready Neptune openCypher CSV and JSON-lines files
    * (`LoaderExport`).
    */
  val LoaderExportRule: String = "spark-loader-export/1"
}

/** The identity links a run may use: a link with at least one ACCEPTED decision of its own task
  * among the run's decisions (job 1 and job 12 share this one definition).
  */
object AcceptedLinks {

  /** link ID -> its ACCEPTED decision IDs of the same task, distinct and sorted (only links that
    * have at least one). Shuffles: decision ID, then link ID.
    */
  def perLink(
      links: RDD[CanonicalLink],
      decisions: RDD[ResolutionDecision],
      part: HashPartitioner
  ): RDD[(String, Vector[String])] = {
    val accepted = decisions
      .filter(_.outcome == MatchOutcome.ACCEPTED)
      .map(d => (d.decisionId, d.task))
    links
      .flatMap(l => l.decisionIds.map(d => (d, (l.linkId, l.task))))
      .join(accepted, part)
      .flatMap { case (d, ((linkId, linkTask), decisionTask)) =>
        if (linkTask == decisionTask) Some((linkId, d)) else None
      }
      .aggregateByKey(Vector.empty[String], part)(_ :+ _, _ ++ _)
      .mapValues(_.distinct.sorted)
  }
}

/** Builds Spark sessions. A local session is the only kind created here (tests and local sample
  * runs); cluster runs go through approved scripts (P6-WO-06), never through this object.
  */
object SparkSessions {

  /** A local session with `spark.sql.shuffle.partitions` and `spark.default.parallelism` both set
    * to the `shufflePartitions` ARGUMENT, not from the configuration: the session is built before
    * the configuration is read. `LocalRun` passes a fixed 4 and then resets only
    * `spark.sql.shuffle.partitions` from `partitions.shuffle`; `spark.default.parallelism` stays at
    * the argument (it is fixed when the context starts). No graph job depends on it: every keyed
    * shuffle names `RunContext.partitioner`. The UI is off so parallel test JVMs never compete for
    * a port.
    */
  def local(master: String, appName: String, shufflePartitions: Int): SparkSession =
    SparkSession
      .builder()
      .master(master)
      .appName(appName)
      .config("spark.sql.shuffle.partitions", shufflePartitions.toString)
      .config("spark.default.parallelism", shufflePartitions.toString)
      .config("spark.ui.enabled", "false")
      .config("spark.sql.session.timeZone", "UTC")
      .getOrCreate()
}

/** Everything a job needs to know about the run, small and serializable (it is captured by task
  * closures as plain values).
  *
  * @param sparkRunId
  *   `StableIds.runId("spark-analytics", CodeVersion, inputDigest, configDigest, attempt)`
  * @param datasetSnapshot
  *   the Hadoop run's dataset snapshot (`provenance.sourceVersion` of derived records)
  * @param hadoopRunId
  *   run ID of the Hadoop run directory read
  * @param resolutionRunId
  *   run ID of the entity-resolution run directory read
  * @param graphPolicyVersion
  *   `config-v1` `graph.policyVersion`, used in coauthor edge IDs
  * @param windows
  *   `config-v1` `graph.windows`, in configuration order
  * @param identityPolicyVersion
  *   the single `RESEARCHER_IDENTITY` link policy version of the resolution run
  * @param settings
  *   the `spark-analytics-config-v1` settings
  * @param hadoopInputPath
  *   the Hadoop run directory (for provenance)
  * @param resolutionInputPath
  *   the entity-resolution run directory (for provenance)
  */
final case class RunContext(
    sparkRunId: String,
    datasetSnapshot: String,
    hadoopRunId: String,
    resolutionRunId: String,
    graphPolicyVersion: String,
    windows: Vector[TimeWindow],
    identityPolicyVersion: String,
    settings: SparkAnalyticsSettings,
    hadoopInputPath: String,
    resolutionInputPath: String
) {

  /** The one partitioner of every keyed shuffle in jobs 1 to 3 (`partitions.graph`). */
  def partitioner: HashPartitioner = new HashPartitioner(settings.partitions.graph)

  /** The drop-record factory of this run. */
  def drops: Drops = Drops(sparkRunId, datasetSnapshot)

  def derivedProvenance(
      schema: SchemaVersion,
      sourceRecordId: String,
      inputPath: String,
      ruleVersion: String,
      counters: Map[String, Long] = Map.empty
  ): Provenance =
    Provenance(
      schemaVersion = schema.current,
      sourceDataset = SourceType.DERIVED,
      sourceVersion = datasetSnapshot,
      sourceRecordId = sourceRecordId,
      inputPath = inputPath,
      ruleVersion = ruleVersion,
      runId = sparkRunId,
      outputPath = None,
      counters = counters
    )
}

object RunContext {

  /** The Spark run ID. `inputDigest` hashes the input run manifests; `configDigest` hashes the
    * configuration values the jobs read.
    */
  def runId(inputDigest: String, configDigest: String, attempt: Int): Either[Violation, String] =
    StableIds.runId(
      "spark-analytics",
      SparkVersions.CodeVersion,
      inputDigest,
      configDigest,
      attempt
    )
}

/** Builds the core `DropRecord` (`drop-record-v1`) of one run: a record a job did not carry into
  * its output, with the reason.
  *
  * `category` is `INTEGRITY` (the input broke a contract or a cross-reference: the
  * rejected-integrity output) or `POLICY` (a documented drop: resolution self-pairs, a team above
  * `maxTeamSize`, the non-representative record of a merged work, a work without a year left out of
  * the windows). Nothing is dropped without one of these rows or a counter. Small and serializable:
  * task closures capture it.
  */
final case class Drops(runId: String, sourceVersion: String) {

  def make(
      category: DropCategory,
      stage: String,
      reason: String,
      kind: String,
      key: String,
      detail: String,
      sourceRef: String
  ): DropRecord =
    DropRecord(
      stage,
      category,
      reason,
      kind,
      key,
      sourceRef,
      Drops.cut(detail),
      Provenance(
        SchemaVersions.DropRecord.current,
        SourceType.DERIVED,
        sourceVersion,
        key,
        sourceRef,
        SparkVersions.CodeVersion,
        runId
      )
    )

  def integrity(
      stage: String,
      reason: String,
      kind: String,
      key: String,
      detail: String,
      sourceRef: String
  ): DropRecord =
    make(DropCategory.INTEGRITY, stage, reason, kind, key, detail, sourceRef)

  def policy(
      stage: String,
      reason: String,
      kind: String,
      key: String,
      detail: String,
      sourceRef: String
  ): DropRecord =
    make(DropCategory.POLICY, stage, reason, kind, key, detail, sourceRef)
}

object Drops {

  def describe(vs: Vector[Violation]): String =
    vs.take(3).map(v => s"${v.code}@${v.path}: ${v.message}").mkString("; ")

  /** `detail` is cut to `DropRecord.MaxDetail` characters (never the key). */
  def cut(s: String): String =
    if (s.length <= DropRecord.MaxDetail) s else s.take(DropRecord.MaxDetail)
}

/** Driver-side collector of counters, invariant results and bounded driver actions (operational
  * requirement: every job emits counters and invariant failures; every `count` and `take` is
  * listed).
  *
  * Only this class runs actions that return data to the driver, and every one is bounded: `count`
  * returns one number, `takeOrdered` and `take` return at most `driverRowLimit` rows and fail
  * loudly instead of returning more. Nothing collects a node, edge or authorship table.
  */
final class Ledger(val driverRowLimit: Int) {
  require(driverRowLimit >= 1, "driverRowLimit must be at least 1")

  private val inputs = mutable.LinkedHashMap.empty[String, Long]
  private val outputs = mutable.LinkedHashMap.empty[String, Long]
  private val dropped = mutable.LinkedHashMap.empty[String, mutable.TreeMap[String, Long]]
  private val counters = mutable.LinkedHashMap.empty[String, mutable.TreeMap[String, Long]]
  private val failures = mutable.ArrayBuffer.empty[InvariantFailure]
  private val checked = mutable.ArrayBuffer.empty[(String, String, Long)]
  private val actions = mutable.ArrayBuffer.empty[DriverAction]

  private def jobMap(
      m: mutable.LinkedHashMap[String, mutable.TreeMap[String, Long]],
      job: String
  ): mutable.TreeMap[String, Long] = m.getOrElseUpdate(job, mutable.TreeMap.empty[String, Long])

  /** A bounded `count` (one number to the driver). */
  def count(job: String, rdd: RDD[?], purpose: String): Long = {
    actions += DriverAction(job, DriverActionKind.COUNT, 1L, purpose)
    rdd.count()
  }

  /** The `n` smallest elements, `n <= driverRowLimit`. */
  def takeOrdered[T: Ordering](job: String, rdd: RDD[T], n: Int, purpose: String): Vector[T] = {
    require(
      n >= 1 && n <= driverRowLimit,
      s"take of $n rows exceeds driverRowLimit $driverRowLimit"
    )
    actions += DriverAction(job, DriverActionKind.TAKE, n.toLong, purpose)
    rdd.takeOrdered(n).toVector
  }

  /** Counts per key of a small key space (reasons, statuses, windows). Fails when the key space is
    * larger than `driverRowLimit`, so it can never become an unbounded collect.
    */
  def countByKey(job: String, keys: RDD[String], purpose: String): Map[String, Long] = {
    boundedTake(job, keys.map(k => (k, 1L)).reduceByKey(_ + _), purpose, "distinct keys").toMap
  }

  /** A `fold` of the whole RDD to one value (one row to the driver), recorded as a TAKE of 1. */
  def reduceOne[T: scala.reflect.ClassTag](job: String, rdd: RDD[T], zero: T, purpose: String)(
      op: (T, T) => T
  ): T = {
    actions += DriverAction(job, DriverActionKind.TAKE, 1L, purpose)
    rdd.fold(zero)(op)
  }

  /** Every element of an RDD known to be small (per-window or per-query summaries). Fails rather
    * than bring more than `driverRowLimit` rows to the driver.
    */
  def takeAll[T](job: String, rdd: RDD[T], purpose: String): Vector[T] = {
    boundedTake(job, rdd, purpose, "rows")
  }

  /** COUNT first (one number), refuse when the count exceeds `driverRowLimit`, then `take` at most
    * `driverRowLimit` rows: no more rows than the recorded `maxRows` can ever reach the driver
    * (repair R2; before it, `take(n + 1)` could bring `n + 1` rows while `n` was recorded).
    */
  private def boundedTake[T](job: String, rdd: RDD[T], purpose: String, what: String): Vector[T] = {
    val n = driverRowLimit
    val mine = rdd.getStorageLevel == StorageLevel.NONE
    if (mine) rdd.persist(StorageLevel.MEMORY_AND_DISK)
    val size = count(job, rdd, s"size of '$purpose' before bringing it to the driver")
    if (size > n)
      throw new IllegalStateException(
        s"$job: '$purpose' has $size $what, more than driverRowLimit $n; refusing to bring them to the driver"
      )
    actions += DriverAction(job, DriverActionKind.TAKE, n.toLong, purpose)
    val rows = rdd.take(n).toVector
    if (mine) rdd.unpersist(blocking = false)
    rows
  }

  def input(job: String, n: Long): Unit = inputs.update(job, inputs.getOrElse(job, 0L) + n)
  def output(job: String, n: Long): Unit = outputs.update(job, outputs.getOrElse(job, 0L) + n)

  def counter(job: String, name: String, n: Long): Unit = {
    val m = jobMap(counters, job)
    m.update(name, m.getOrElse(name, 0L) + n)
  }

  def drop(job: String, reason: String, n: Long): Unit = {
    val m = jobMap(dropped, job)
    m.update(reason, m.getOrElse(reason, 0L) + n)
  }

  /** Records the drops of a `DroppedRecord` dataset by reason (and the totals as counters). */
  def drops(job: String, rows: RDD[DropRecord], purpose: String): Map[String, Long] = {
    val byReason = countByKey(job, rows.map(r => s"${r.category}/${r.reasonCode}"), purpose)
    byReason.toVector.sortBy(_._1).foreach((k, n) => drop(job, k, n))
    byReason
  }

  /** Checks one invariant: `violatingKeys` lists the keys that break it (empty means it holds). The
    * result is recorded either way; a failure keeps up to `InvariantFailure.MaxSampleKeys` keys.
    */
  def invariant(job: String, name: String, violatingKeys: RDD[String]): Long = {
    val n = count(job, violatingKeys, s"invariant $name")
    checked += ((job, name, n))
    if (n > 0) {
      val k = math.min(InvariantFailure.MaxSampleKeys, driverRowLimit)
      val sample = takeOrdered(job, violatingKeys, k, s"invariant $name sample keys")
      failures += InvariantFailure(job, name, n, sample)
    }
    n
  }

  /** Records an invariant decided on the driver from counts already taken. */
  def invariantValue(job: String, name: String, violations: Long, sample: Vector[String]): Unit = {
    checked += ((job, name, violations))
    if (violations > 0)
      failures += InvariantFailure(
        job,
        name,
        violations,
        sample.take(InvariantFailure.MaxSampleKeys)
      )
  }

  def jobCounters: Vector[JobCounters] =
    (inputs.keys ++ outputs.keys ++ dropped.keys ++ counters.keys).toVector.distinct.map { job =>
      JobCounters(
        job,
        inputs.getOrElse(job, 0L),
        outputs.getOrElse(job, 0L),
        dropped.get(job).map(_.toMap).getOrElse(Map.empty),
        counters.get(job).map(_.toMap).getOrElse(Map.empty)
      )
    }

  def counterValue(job: String, name: String): Long =
    counters.get(job).flatMap(_.get(name)).getOrElse(0L)

  def droppedValue(job: String, reason: String): Long =
    dropped.get(job).flatMap(_.get(reason)).getOrElse(0L)

  def invariantFailures: Vector[InvariantFailure] = failures.toVector

  /** Every invariant checked: (job, invariant, violations). */
  def invariantsChecked: Vector[(String, String, Long)] = checked.toVector

  def driverActions: Vector[DriverAction] = actions.toVector
}

/** Small helpers shared by the jobs. */
object Keys {

  /** The source-qualified record reference `<source id>:<sourceRecordId>` (raw record ID), the
    * prefix of the resolver's `sourceQualifiedIds` (entity-resolution `Views.sourceQualified`).
    */
  def sourceRecordKey(w: WorkRecord): String = s"${w.source.id}:${w.sourceRecordId}"

  /** The resolver's WORK member ID of one source record: `StableIds.workId(source id,
    * sourceRecordId)` (entity-resolution `MentionIds.sourceWorkId`), which normalizes the record ID
    * (for example an `https://openalex.org/` prefix or surrounding whitespace). `None` when that is
    * not a valid work ID.
    */
  def resolverWorkMemberId(w: WorkRecord): Option[String] =
    StableIds.workId(w.source.id, w.sourceRecordId).toOption

  /** The resolver's mention member ID of position `ordinal` (zero-based) on a source record:
    * `StableIds.resolverMemberMentionId(source, sourceRecordId, ordinal + 1)` (the core definition
    * of entity-resolution `MentionIds.mentionId`, one-based position). The record ID is normalized
    * as the resolver does, so a record ID with a URL prefix or surrounding whitespace still matches
    * its link. `None` when the normalized record ID is not a valid work ID (for example a synthetic
    * ORCID work), and the position then stays UNLINKED.
    */
  def resolverMentionId(w: WorkRecord, ordinal: Int): Option[String] =
    StableIds.resolverMemberMentionId(w.source, w.sourceRecordId, ordinal + 1).toOption

  /** The source-qualified reference the resolver lists in `sourceQualifiedIds` for that mention:
    * `<source id>:<sourceRecordId>#<one-based position>`.
    */
  def sourceQualifiedRef(w: WorkRecord, ordinal: Int): String =
    s"${sourceRecordKey(w)}#${ordinal + 1}"

  /** Stable pointer to the full support set of one coauthor edge: the rows of the `edge-support`
    * table whose `edgeId` equals the edge's ID.
    */
  def supportPointer(edgeId: String): String = EdgeSupportRecord.pointer(edgeId)
}

/** Fixed buckets for distribution counters, so a counter's key space is `windows x 7` whatever the
  * graph (repair R2: one key per distinct value could exceed `driverRowLimit` on a valid graph).
  */
object Buckets {
  val Labels: Vector[String] = Vector("0", "1", "2", "3-5", "6-10", "11-50", ">50")

  def of(n: Long): String =
    if (n <= 0) "0"
    else if (n == 1) "1"
    else if (n == 2) "2"
    else if (n <= 5) "3-5"
    else if (n <= 10) "6-10"
    else if (n <= 50) "11-50"
    else ">50"
}

/** Order-independent sums of doubles (repair R2). Each double is converted to its exact decimal
  * value and added with `java.math.BigDecimal.add`, which never rounds, so the sum is the same for
  * every order, partitioning and parallelism. Only the final division is rounded (DECIMAL128, then
  * to the nearest double). A floating-point `reduceByKey(_ + _)` is not order-independent: the same
  * values could give 1.8214285714285714 or 1.8214285714285712.
  */
object ExactSum {
  type Sum = java.math.BigDecimal

  val Zero: Sum = java.math.BigDecimal.ZERO

  def of(d: Double): Sum = new java.math.BigDecimal(d)

  def add(a: Sum, b: Sum): Sum = a.add(b)

  def toDouble(s: Sum): Double = s.doubleValue

  def mean(s: Sum, n: Long): Double =
    s.divide(java.math.BigDecimal.valueOf(n), java.math.MathContext.DECIMAL128).doubleValue
}
