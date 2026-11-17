package org.scholarchain.core

import ViolationCode.*

/** File format of an output table or load entry. Wire value: the case name. */
enum OutputFormat {
  case PARQUET, JSON_LINES, CSV
}

object OutputFormat {
  given rw: ScholarPickler.ReadWriter[OutputFormat] =
    ScholarPickler.enumRW("OutputFormat", values.toSeq)(_.toString)
}

/** Load target of a load-manifest entry (README Phase 6 job 11). Wire value: the case name. */
enum LoadTarget {
  case NEPTUNE, DYNAMODB, S3_VECTORS, S3
}

object LoadTarget {
  given rw: ScholarPickler.ReadWriter[LoadTarget] =
    ScholarPickler.enumRW("LoadTarget", values.toSeq)(_.toString)
}

/** A bounded action that brings rows to the Spark driver. Wire value: the case name. A full
  * `collect` of a node, edge, or metric table is not a kind: it is never allowed.
  */
enum DriverActionKind {

  /** `count()`: one number. */
  case COUNT

  /** `take(n)`, `head(n)`, `first()`, or `limit(n).collect()`: at most `n` rows. */
  case TAKE
}

object DriverActionKind {
  given rw: ScholarPickler.ReadWriter[DriverActionKind] =
    ScholarPickler.enumRW("DriverActionKind", values.toSeq)(_.toString)
}

/** The one definition of a content hash over a set of files (run inputs, output tables, load
  * entries), so a producer and a consumer compute the same value.
  *
  * {{{
  * contentHash = Hashing.textHash( join("\n", sorted( "<relative name>\t<file sha256:...>" )) )
  * }}}
  *
  * Relative names are the file paths below the table or input root, `/`-separated (for example
  * `window=2000-2005/part-00000.parquet`); files whose name starts with `_` or `.` (Spark and
  * Hadoop markers and checksums) are left out by the caller. The order of the input does not
  * matter; a duplicate name is refused.
  */
object ContentHash {

  def ofFiles(files: Seq[(String, String)]): Either[Violation, String] =
    if (files == null || files.isEmpty)
      Left(Violation(INVALID_VALUE, "files", "must list at least one file"))
    else
      files.zipWithIndex.collectFirst {
        case ((name, _), i)
            if name == null || name.trim.isEmpty || name.contains('\t') ||
              name.contains('\n') || name.startsWith("/") =>
          Violation(INVALID_VALUE, s"files[$i]", "name must be a non-blank relative path")
        case ((_, hash), i) if !IdFormat.isTextHash(hash) =>
          Violation(MALFORMED_ID, s"files[$i]", "hash must be sha256: and 64 lowercase hex")
      } match {
        case Some(v)                                             => Left(v)
        case None if files.map(_._1).distinct.size != files.size =>
          Left(Violation(INVALID_VALUE, "files", "must not name a file twice"))
        case None =>
          Right(Hashing.textHash(files.map((n, h) => s"$n\t$h").sorted.mkString("\n")))
      }
}

private[core] object ManifestCheck {

  def v(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  private val NameRe = "^[A-Za-z][A-Za-z0-9_.:/=-]{0,127}$".r

  def name(path: String, s: String): Vector[Violation] =
    if (s != null && NameRe.matches(s)) Vector.empty
    else
      v(
        INVALID_VALUE,
        path,
        "must be a name: a letter, then up to 127 letters, digits, or _ . : / = -"
      )

  def hash(path: String, s: String): Vector[Violation] =
    Check.id(path, s, IdFormat.isTextHash, "content hash (sha256: and 64 lowercase hex)")

  /** True if `version` is the current version of a known core contract or file layout, or an older
    * version that the contract still reads (for example `canonical-link-v1` after the additive bump
    * to `canonical-link-v2`, so a table of stored v1 records stays describable).
    */
  def knownSchema(version: String): Boolean =
    (SchemaVersions.allKnown ++ SchemaVersions.fileLayouts).exists(_.supports(version))

  /** Format and schema agree: the Neptune openCypher CSV layout is the only CSV contract in core,
    * so a CSV table carries `neptune-opencypher-csv-v1`, and that version is carried by CSV only.
    * PARQUET and JSON_LINES carry the schema version of the record they hold.
    */
  def formatSchema(at: String, format: OutputFormat, version: String): Vector[Violation] = {
    val csvLayout = version == SchemaVersions.NeptuneOpenCypherCsv.current
    if (format == null || version == null) Vector.empty
    else if (format == OutputFormat.CSV && !csvLayout)
      v(
        INCONSISTENT_RECORD,
        s"$at.schemaVersion",
        s"a CSV table must carry ${SchemaVersions.NeptuneOpenCypherCsv.current}"
      )
    else if (format != OutputFormat.CSV && csvLayout)
      v(INCONSISTENT_RECORD, s"$at.format", s"$version is a CSV layout; format must be CSV")
    else Vector.empty
  }

  /** True when two locations overlap: equal, or one is a directory above the other. A trailing `/`
    * is ignored; no other normalization is done (`a//b` and `a/./b` are not equal to `a/b`).
    */
  def pathsOverlap(p: String, q: String): Boolean =
    p != null && q != null && {
      val a = p.stripSuffix("/")
      val b = q.stripSuffix("/")
      a == b || b.startsWith(a + "/") || a.startsWith(b + "/")
    }

  /** Distinct-path rule (Phase 7, code-review P7-WO-01 finding 6). Each item is (the entry's
    * violation path, its paths each with its own violation path, its file-set key). Two items with
    * different keys hold different files, so none of their paths may overlap (`pathsOverlap`); two
    * items with equal keys describe the same files (for example one table listed for NEPTUNE and
    * for S3) and may share paths. Reported once per offending path, at the later item.
    */
  def disjointPaths[K](items: Vector[(String, Vector[(String, String)], K)]): Vector[Violation] =
    items.indices.toVector.flatMap { j =>
      val (_, pathsJ, keyJ) = items(j)
      pathsJ.flatMap { (at, p) =>
        (0 until j)
          .collectFirst {
            case i if items(i)._3 != keyJ && items(i)._2.exists(x => pathsOverlap(x._2, p)) =>
              items(i)._1
          }
          .toVector
          .flatMap { other =>
            v(
              INVALID_VALUE,
              at,
              s"overlaps a path of $other, which holds other files (another format, schema, " +
                "window, or content); two file sets must not share or nest paths"
            )
          }
      }
    }

  def schema(path: String, version: String): Vector[Violation] =
    if (knownSchema(version)) Vector.empty
    else
      v(UNSUPPORTED_SCHEMA_VERSION, path, "is not a current or readable version of a core contract")

  def counters(path: String, m: Map[String, Long]): Vector[Violation] =
    m.toVector.sortBy(_._1).flatMap { (k, n) =>
      (if (k == null || k.trim.isEmpty) v(INVALID_VALUE, path, "keys must not be blank")
       else Vector.empty) ++ Check.nonNegative(s"$path.$k", n)
    }

  def windowsIn(path: String, w: Option[TimeWindow], windows: Vector[TimeWindow]) =
    w.toVector.flatMap(x =>
      if (x != null && windows != null && !windows.contains(x))
        v(INCONSISTENT_RECORD, path, "is not one of the run's windows")
      else Vector.empty
    )
}

/** One input of a Spark run: a Hadoop run directory, an entity-resolution run directory, or a
  * configuration document. `contentHash` follows `ContentHash.ofFiles`.
  *
  * @param name
  *   input role, for example `hadoop-selected-works` or `resolution-links-researcher`
  * @param runId
  *   the run that produced the input (`run-<32 hex>`), when it has one
  */
final case class RunInput(
    name: String,
    runId: Option[String] = None,
    path: String,
    contentHash: String,
    recordCount: Option[Long] = None
)

object RunInput {
  given rw: ScholarPickler.ReadWriter[RunInput] = ScholarPickler.macroRW
}

/** One output table of a Spark run (one table, or one window partition of it). */
final case class OutputTable(
    name: String,
    path: String,
    format: OutputFormat,
    schemaVersion: String,
    partitionColumns: Vector[String] = Vector.empty,
    window: Option[TimeWindow] = None,
    recordCount: Long,
    contentHash: String
)

object OutputTable {
  given rw: ScholarPickler.ReadWriter[OutputTable] = ScholarPickler.macroRW
}

/** Counters of one job. `droppedByReason` counts input records that did not reach the output, by
  * reason code (for example `SELF_PAIR_AFTER_RESOLUTION`, `NO_YEAR`, `DANGLING_RESEARCHER`); their
  * sum is at most `inputRecords`. `counters` holds any other named count.
  */
final case class JobCounters(
    job: String,
    inputRecords: Long,
    outputRecords: Long,
    droppedByReason: Map[String, Long] = Map.empty,
    counters: Map[String, Long] = Map.empty
)

object JobCounters {
  given rw: ScholarPickler.ReadWriter[JobCounters] = ScholarPickler.macroRW
}

/** One violated invariant: how many records broke it and a bounded sample of their keys (at most
  * `InvariantFailure.MaxSampleKeys`).
  */
final case class InvariantFailure(
    job: String,
    invariant: String,
    count: Long,
    sampleKeys: Vector[String] = Vector.empty
)

object InvariantFailure {
  given rw: ScholarPickler.ReadWriter[InvariantFailure] = ScholarPickler.macroRW

  /** Largest number of sample keys one failure may list. */
  val MaxSampleKeys: Int = 20
}

/** One invariant that a job checked, with its number of violations (0 when it holds). The run
  * manifest lists every check, not only failures, so a reader can tell "held" from "not checked". A
  * check with violations has a matching `InvariantFailure` (same job, invariant and count).
  */
final case class InvariantCheck(job: String, invariant: String, violations: Long)

object InvariantCheck {
  given rw: ScholarPickler.ReadWriter[InvariantCheck] = ScholarPickler.macroRW
}

/** One iterative or sampled algorithm run of one job in one window, with its convergence. */
final case class AlgorithmRun(job: String, window: TimeWindow, parameters: AlgorithmParameters)

object AlgorithmRun {
  given rw: ScholarPickler.ReadWriter[AlgorithmRun] = ScholarPickler.macroRW
}

/** One bounded driver action: what it was for and how many rows it could return at most. A `COUNT`
  * returns one row. Every `maxRows` is at most the run's `driverRowLimit`.
  */
final case class DriverAction(
    job: String,
    action: DriverActionKind,
    maxRows: Long,
    purpose: String
)

object DriverAction {
  given rw: ScholarPickler.ReadWriter[DriverAction] = ScholarPickler.macroRW
}

/** Unresolved and conflict rates of one entity-resolution task in one scope, with the denominator
  * (handoff disclosure 2). Both tasks are always disclosed, including a task with no decisions.
  *
  * Two shapes:
  *   - decisions present: `denominator >= 1`, `noDecisions = false`, counts within [0, denominator]
  *     with `unresolvedCount + conflictCount <= denominator`, and each rate equal to its count
  *     divided by the denominator;
  *   - no decisions (the resolver run decided nothing for the task, for example
  *     `counters.WORK.input = 0`): `denominator = 0`, `noDecisions = true`, both counts 0, and both
  *     rates exactly 0.0. The rates are then PLACEHOLDERS, not measured rates (0/0 is undefined): a
  *     reader checks `noDecisions` (or `denominator`) before quoting a rate, and a report says "no
  *     decisions" rather than "0%".
  *
  * `noDecisions` must be true exactly when `denominator` is 0. It was added (with default `false`)
  * by Phase 6 repair R1; a manifest written without the key reads as `false`, so its decisions
  * shape is unchanged (`spark-run-manifest-v1` kept).
  *
  * @param scope
  *   which population the counts describe, for example `resolver-run` or `calibration-partition`
  * @param denominator
  *   the population size (decided pairs of the task in the scope), at least 0
  * @param unresolvedRate
  *   `unresolvedCount / denominator`; 0.0 placeholder when `noDecisions`
  * @param conflictRate
  *   `conflictCount / denominator`; 0.0 placeholder when `noDecisions`
  * @param sourceRef
  *   where the counts come from (a manifest or report path)
  * @param noDecisions
  *   true exactly when the task had no decisions in the scope (`denominator == 0`)
  */
final case class ResolutionRate(
    task: ResolutionTask,
    scope: String,
    denominator: Long,
    unresolvedCount: Long,
    conflictCount: Long,
    unresolvedRate: Double,
    conflictRate: Double,
    sourceRef: String,
    noDecisions: Boolean = false
)

object ResolutionRate {
  given rw: ScholarPickler.ReadWriter[ResolutionRate] = ScholarPickler.macroRW
}

/** For one metric that depends on accepted links, the partition whose measured precision supports
  * it (handoff disclosure 4).
  */
final case class MetricSupport(metric: String, supportingPartition: String, statement: String)

object MetricSupport {
  given rw: ScholarPickler.ReadWriter[MetricSupport] = ScholarPickler.macroRW
}

/** The four disclosures every Phase 6 run carries (Phase 5 handoff section 4). Each is a required
  * field, so a manifest without them does not decode.
  *
  * @param thresholdSensitivity
  *   (1) that results depend on uncalibrated resolution thresholds
  * @param resolutionRates
  *   (2) unresolved and conflict rates with denominators; both tasks must be listed, a task with no
  *   decisions as a `noDecisions` entry with denominator 0 (see `ResolutionRate`)
  * @param inheritedUncertainty
  *   (3) that graph results inherit the uncertainty of entity resolution
  * @param metricSupport
  *   (4) the supporting partition of each metric that depends on accepted links; at least one
  */
final case class RunDisclosures(
    thresholdSensitivity: String,
    resolutionRates: Vector[ResolutionRate],
    inheritedUncertainty: String,
    metricSupport: Vector[MetricSupport]
)

object RunDisclosures {
  given rw: ScholarPickler.ReadWriter[RunDisclosures] = ScholarPickler.macroRW
}

/** The manifest of one Spark analytics run (`spark-run-manifest-v1`), from which the run can be
  * reproduced (CLAUDE.md rule 3). `runId` is `StableIds.runId(jobName, codeVersion, inputDigest,
  * configDigest, attempt)` and equals `provenance.runId`.
  *
  * Invariants: inputs at least one, names distinct, hashes per `ContentHash`; `configHash` is a
  * `sha256:` hash; `windows` at least one and distinct; every seed within +/- 2^53; outputs have
  * distinct `(name, format, window)` (Phase 7: a table may be exported in two formats), paths that
  * are pairwise distinct and not nested (`ManifestCheck.disjointPaths`; so a PARQUET and a CSV
  * output of one table never share a directory), known schema versions agreeing with the format
  * (`ManifestCheck.formatSchema`) and windows of the run; jobs at least one, names distinct,
  * dropped counts summing to at most the input; algorithm runs in run windows; invariant failures
  * count at least 1 with at most `InvariantFailure.MaxSampleKeys` sample keys; when
  * `invariantsChecked` is not empty, its `(job, invariant)` pairs are distinct and every check with
  * violations matches exactly one failure with the same count, and every failure one such check;
  * every driver action at most `driverRowLimit` rows (a `COUNT` exactly 1); the disclosures
  * complete; at least one known limitation.
  *
  * @param ruleVersions
  *   rule or algorithm version per job
  * @param graphPolicyVersion
  *   `GraphConfig.policyVersion` of the run
  * @param seeds
  *   every random seed used, by purpose (for example `distanceSampling`, `betweennessSampling`)
  * @param driverRowLimit
  *   the configured bound on rows any driver action may return, at least 1
  * @param knownLimitations
  *   for example the Phase 5 undercount sources (ACM and IEEE DOI pairs raised as CONFLICT;
  *   initials-only names that abstain) and works without a year excluded from windows
  */
final case class SparkRunManifest(
    runId: String,
    jobName: String,
    codeVersion: String,
    ruleVersions: Map[String, String] = Map.empty,
    inputs: Vector[RunInput],
    configHash: String,
    graphPolicyVersion: String,
    windows: Vector[TimeWindow],
    seeds: Map[String, Long] = Map.empty,
    driverRowLimit: Long,
    outputs: Vector[OutputTable] = Vector.empty,
    jobs: Vector[JobCounters],
    algorithms: Vector[AlgorithmRun] = Vector.empty,
    invariantFailures: Vector[InvariantFailure] = Vector.empty,
    invariantsChecked: Vector[InvariantCheck] = Vector.empty,
    driverActions: Vector[DriverAction] = Vector.empty,
    disclosures: RunDisclosures,
    knownLimitations: Vector[String],
    provenance: Provenance
)

object SparkRunManifest {
  import ManifestCheck.*

  given rw: ScholarPickler.ReadWriter[SparkRunManifest] = ScholarPickler.macroRW

  private val Epsilon = 1e-9

  private def distinctBy[A](path: String, xs: Seq[A]): Vector[Violation] =
    if (xs.distinct.size == xs.size) Vector.empty
    else v(INVALID_VALUE, path, "must not contain duplicates")

  private def inputViolations(i: RunInput, at: String): Vector[Violation] =
    name(s"$at.name", i.name) ++
      Check.idOpt(s"$at.runId", i.runId, IdFormat.isRunId, "run ID") ++
      Check.nonBlank(s"$at.path", i.path) ++ hash(s"$at.contentHash", i.contentHash) ++
      i.recordCount.toVector.flatMap(Check.nonNegative(s"$at.recordCount", _))

  private def outputViolations(
      o: OutputTable,
      at: String,
      windows: Vector[TimeWindow]
  ): Vector[Violation] =
    name(s"$at.name", o.name) ++ Check.nonBlank(s"$at.path", o.path) ++
      (if (o.format == null) v(MISSING_FIELD, s"$at.format", "is required") else Vector.empty) ++
      schema(s"$at.schemaVersion", o.schemaVersion) ++
      formatSchema(at, o.format, o.schemaVersion) ++
      Check.nonBlankAll(s"$at.partitionColumns", o.partitionColumns) ++
      Check.distinct(s"$at.partitionColumns", o.partitionColumns) ++
      windowsIn(s"$at.window", o.window, windows) ++
      Check.nonNegative(s"$at.recordCount", o.recordCount) ++ hash(
        s"$at.contentHash",
        o.contentHash
      )

  private def jobViolations(j: JobCounters, at: String): Vector[Violation] =
    name(s"$at.job", j.job) ++ Check.nonNegative(s"$at.inputRecords", j.inputRecords) ++
      Check.nonNegative(s"$at.outputRecords", j.outputRecords) ++
      counters(s"$at.droppedByReason", j.droppedByReason) ++
      counters(s"$at.counters", j.counters) ++
      (if (j.droppedByReason != null && j.droppedByReason.values.sum > j.inputRecords)
         v(INCONSISTENT_RECORD, s"$at.droppedByReason", "sums to more than inputRecords")
       else Vector.empty)

  private def rateViolations(r: ResolutionRate, at: String): Vector[Violation] = {
    def rate(field: String, value: Double, count: Long) =
      if (value.isNaN || value.isInfinite || value < 0.0 || value > 1.0)
        v(INVALID_VALUE, s"$at.$field", "must be a rate within [0, 1]")
      else if (r.denominator == 0L && value != 0.0)
        v(
          INCONSISTENT_RECORD,
          s"$at.$field",
          "must be the 0.0 placeholder when the task has no decisions (denominator 0)"
        )
      else if (
        r.denominator > 0 && math.abs(value - count.toDouble / r.denominator.toDouble) > Epsilon
      )
        v(INCONSISTENT_RECORD, s"$at.$field", s"must equal $count / ${r.denominator}")
      else Vector.empty
    (if (r.task == null) v(MISSING_FIELD, s"$at.task", "is required") else Vector.empty) ++
      Check.nonBlank(s"$at.scope", r.scope) ++
      Check.nonNegative(s"$at.denominator", r.denominator) ++
      (if (r.noDecisions != (r.denominator == 0L))
         v(
           INCONSISTENT_RECORD,
           s"$at.noDecisions",
           "must be true exactly when denominator is 0"
         )
       else Vector.empty) ++
      Check.nonNegative(s"$at.unresolvedCount", r.unresolvedCount) ++
      Check.nonNegative(s"$at.conflictCount", r.conflictCount) ++
      (if (r.unresolvedCount + r.conflictCount > r.denominator)
         v(INCONSISTENT_RECORD, s"$at.denominator", "is below unresolvedCount + conflictCount")
       else Vector.empty) ++
      rate("unresolvedRate", r.unresolvedRate, r.unresolvedCount) ++
      rate("conflictRate", r.conflictRate, r.conflictCount) ++
      Check.nonBlank(s"$at.sourceRef", r.sourceRef)
  }

  private def disclosureViolations(d: RunDisclosures): Vector[Violation] =
    if (d == null) v(MISSING_FIELD, "disclosures", "is required")
    else {
      val rates = d.resolutionRates.zipWithIndex.flatMap { (r, i) =>
        if (r == null) v(MISSING_FIELD, s"disclosures.resolutionRates[$i]", "is required")
        else rateViolations(r, s"disclosures.resolutionRates[$i]")
      }
      val tasks = d.resolutionRates.filter(_ != null).map(_.task).toSet
      val missingTasks = ResolutionTask.values.toVector.filterNot(tasks.contains).flatMap { t =>
        v(INCONSISTENT_RECORD, "disclosures.resolutionRates", s"must list the $t task")
      }
      val support = d.metricSupport.zipWithIndex.flatMap { (m, i) =>
        val at = s"disclosures.metricSupport[$i]"
        if (m == null) v(MISSING_FIELD, at, "is required")
        else
          Check.nonBlank(s"$at.metric", m.metric) ++
            Check.nonBlank(s"$at.supportingPartition", m.supportingPartition) ++
            Check.nonBlank(s"$at.statement", m.statement)
      }
      Check.nonBlank("disclosures.thresholdSensitivity", d.thresholdSensitivity) ++
        Check.nonBlank("disclosures.inheritedUncertainty", d.inheritedUncertainty) ++ rates ++
        missingTasks ++
        distinctBy(
          "disclosures.resolutionRates",
          d.resolutionRates.filter(_ != null).map(r => (r.task, r.scope))
        ) ++
        (if (d.metricSupport.isEmpty)
           v(INVALID_VALUE, "disclosures.metricSupport", "must list at least one metric")
         else Vector.empty) ++ support ++
        distinctBy("disclosures.metricSupport", d.metricSupport.filter(_ != null).map(_.metric))
    }

  given validator: Validator[SparkRunManifest] = m => {
    val windows = Option(m.windows).getOrElse(Vector.empty)
    val inputs = m.inputs.zipWithIndex.flatMap { (i, n) =>
      if (i == null) v(MISSING_FIELD, s"inputs[$n]", "is required")
      else inputViolations(i, s"inputs[$n]")
    }
    val outputs = m.outputs.zipWithIndex.flatMap { (o, n) =>
      if (o == null) v(MISSING_FIELD, s"outputs[$n]", "is required")
      else outputViolations(o, s"outputs[$n]", windows)
    }
    val jobs = m.jobs.zipWithIndex.flatMap { (j, n) =>
      if (j == null) v(MISSING_FIELD, s"jobs[$n]", "is required")
      else jobViolations(j, s"jobs[$n]")
    }
    val algorithms = m.algorithms.zipWithIndex.flatMap { (a, n) =>
      val at = s"algorithms[$n]"
      if (a == null) v(MISSING_FIELD, at, "is required")
      else
        name(s"$at.job", a.job) ++ AnalyticsCheck.window(s"$at.window", a.window) ++
          windowsIn(s"$at.window", Option(a.window), windows) ++
          AnalyticsCheck.algorithm(s"$at.parameters", a.parameters)
    }
    val failures = m.invariantFailures.zipWithIndex.flatMap { (f, n) =>
      val at = s"invariantFailures[$n]"
      if (f == null) v(MISSING_FIELD, at, "is required")
      else
        name(s"$at.job", f.job) ++ Check.nonBlank(s"$at.invariant", f.invariant) ++
          Check.atLeast(s"$at.count", f.count, 1L) ++
          Check.nonBlankAll(s"$at.sampleKeys", f.sampleKeys) ++
          (if (f.sampleKeys.size > InvariantFailure.MaxSampleKeys)
             v(
               EVIDENCE_LIMIT_EXCEEDED,
               s"$at.sampleKeys",
               s"holds more than ${InvariantFailure.MaxSampleKeys} keys (rejected, not truncated)"
             )
           else Vector.empty) ++
          (if (f.sampleKeys.size.toLong > f.count)
             v(INCONSISTENT_RECORD, s"$at.sampleKeys", "lists more keys than count")
           else Vector.empty)
    }
    val checks = m.invariantsChecked.zipWithIndex.flatMap { (c, n) =>
      val at = s"invariantsChecked[$n]"
      if (c == null) v(MISSING_FIELD, at, "is required")
      else
        name(s"$at.job", c.job) ++ Check.nonBlank(s"$at.invariant", c.invariant) ++
          Check.nonNegative(s"$at.violations", c.violations)
    }
    val checkKeys = m.invariantsChecked.filter(_ != null).map(c => (c.job, c.invariant))
    val failing = m.invariantsChecked
      .filter(c => c != null && c.violations > 0)
      .map(c => (c.job, c.invariant, c.violations))
      .sorted
    val failed = m.invariantFailures
      .filter(_ != null)
      .map(f => (f.job, f.invariant, f.count))
      .sorted
    val checksMatch =
      if (m.invariantsChecked.isEmpty) Vector.empty
      else
        distinctBy("invariantsChecked", checkKeys) ++
          (if (failing != failed)
             v(
               INCONSISTENT_RECORD,
               "invariantFailures",
               "must match the invariantsChecked entries with violations (job, invariant, count)"
             )
           else Vector.empty)
    val actions = m.driverActions.zipWithIndex.flatMap { (a, n) =>
      val at = s"driverActions[$n]"
      if (a == null) v(MISSING_FIELD, at, "is required")
      else
        name(s"$at.job", a.job) ++
          (if (a.action == null) v(MISSING_FIELD, s"$at.action", "is required")
           else Vector.empty) ++
          Check.atLeast(s"$at.maxRows", a.maxRows, 1L) ++
          (if (a.action == DriverActionKind.COUNT && a.maxRows != 1L)
             v(INCONSISTENT_RECORD, s"$at.maxRows", "a COUNT returns exactly one row")
           else Vector.empty) ++
          (if (m.driverRowLimit >= 1 && a.maxRows > m.driverRowLimit)
             v(INCONSISTENT_RECORD, s"$at.maxRows", "exceeds driverRowLimit")
           else Vector.empty) ++
          Check.nonBlank(s"$at.purpose", a.purpose)
    }
    val runConsistency =
      if (m.provenance != null && IdFormat.isRunId(m.runId) && m.provenance.runId != m.runId)
        v(INCONSISTENT_RECORD, "runId", "must equal provenance.runId")
      else Vector.empty
    Check.id("runId", m.runId, IdFormat.isRunId, "run ID") ++ runConsistency ++
      name("jobName", m.jobName) ++ Check.nonBlank("codeVersion", m.codeVersion) ++
      Check.keys("ruleVersions", m.ruleVersions) ++
      m.ruleVersions.toVector
        .sortBy(_._1)
        .flatMap((k, x) => Check.nonBlank(s"ruleVersions.$k", x)) ++
      (if (m.inputs.isEmpty) v(INVALID_VALUE, "inputs", "must list at least one input")
       else Vector.empty) ++ inputs ++
      distinctBy("inputs", m.inputs.filter(_ != null).map(_.name)) ++
      hash("configHash", m.configHash) ++ Check.nonBlank(
        "graphPolicyVersion",
        m.graphPolicyVersion
      ) ++
      (if (windows.isEmpty) v(INVALID_VALUE, "windows", "must list at least one window")
       else Vector.empty) ++ distinctBy("windows", windows) ++
      m.seeds.toVector.sortBy(_._1).flatMap { (k, s) =>
        (if (k == null || k.trim.isEmpty) v(INVALID_VALUE, "seeds", "keys must not be blank")
         else Vector.empty) ++ AnalyticsCheck.seed(s"seeds.$k", s)
      } ++
      Check.atLeast("driverRowLimit", m.driverRowLimit, 1L) ++ outputs ++
      distinctBy("outputs", m.outputs.filter(_ != null).map(o => (o.name, o.format, o.window))) ++
      disjointPaths(m.outputs.zipWithIndex.collect {
        case (o, n) if o != null => (s"outputs[$n]", Vector((s"outputs[$n].path", o.path)), n)
      }) ++
      (if (m.jobs.isEmpty) v(INVALID_VALUE, "jobs", "must list at least one job")
       else Vector.empty) ++ jobs ++ distinctBy("jobs", m.jobs.filter(_ != null).map(_.job)) ++
      algorithms ++ failures ++ checks ++ checksMatch ++ actions ++
      disclosureViolations(m.disclosures) ++
      (if (m.knownLimitations.isEmpty)
         v(INVALID_VALUE, "knownLimitations", "must list at least one known limitation")
       else Check.nonBlankAll("knownLimitations", m.knownLimitations)) ++
      Check.provenance(m.provenance, SchemaVersions.SparkRunManifest)
  }
}

/** One entry of a load manifest: one table or label for one target.
  *
  * @param name
  *   the table, index, label, or prefix name in the target (for example the Neptune vertex label
  *   `Researcher`, a DynamoDB table name, an S3 Vectors index, or an S3 table name)
  * @param paths
  *   the partitioned output paths (directories or URIs) the loader reads; at least one, distinct,
  *   and disjoint from the paths of every entry that holds other files (see `LoadManifest`)
  * @param partitionColumns
  *   the Hive-style partition columns encoded in the paths (for example `window`), in path order;
  *   distinct and non-blank. Added in P6-WO-01b before any producer existed; a manifest without the
  *   key reads as no partition columns
  * @param contentHash
  *   `ContentHash.ofFiles` over the files under `paths`
  * @param schemaVersion
  *   the current schema version of the core contract the records follow
  */
final case class LoadEntry(
    target: LoadTarget,
    name: String,
    format: OutputFormat,
    paths: Vector[String],
    partitionColumns: Vector[String] = Vector.empty,
    window: Option[TimeWindow] = None,
    recordCount: Long,
    contentHash: String,
    schemaVersion: String
)

object LoadEntry {
  given rw: ScholarPickler.ReadWriter[LoadEntry] = ScholarPickler.macroRW
}

/** The load manifest of one Spark run (`load-manifest-v1`), consumed by Phase 7 storage loaders.
  * `runId` is the Spark run (equal to `provenance.runId`); `sparkRunManifestPath` locates its
  * `SparkRunManifest`. Entries: at least one for EACH of the four targets, distinct
  * `(target, name, format, window)`, each a known current schema version.
  *
  * Phase 7 (P7-WO-01) loader-ready entries, next to the Phase 6 PARQUET entries of the same name:
  *   - NEPTUNE + CSV: `schemaVersion` is `neptune-opencypher-csv-v1` and `name` is the name of one
  *     of the ten `NeptuneCsv.layouts` (`NeptuneCsv.layoutFor`): the node labels `Researcher`,
  *     `Work`, `Venue`, `Institution`, `Topic` and the relationship types `AUTHORED`,
  *     `PUBLISHED_IN`, `COAUTHORED_WITH`, `HAS_TOPIC`, `AFFILIATED_WITH`; the files follow that
  *     layout (`NeptuneCsv.validateFile`);
  *   - DYNAMODB or S3_VECTORS + JSON_LINES: one `Contracts.write` record per line; `schemaVersion`
  *     is the record's own version (for example `researcher-metrics-v1`);
  *   - any CSV entry carries the CSV layout version and only a CSV entry carries it;
  *   - distinct-path rule (`ManifestCheck.disjointPaths`): entries that hold different files (a
  *     different format, schema version, path list, partition columns, window, record count, or
  *     content hash) have no path in common and no path nested under another's, so a PARQUET and a
  *     CSV entry of one table cannot share a directory. Entries that list the same files (one table
  *     for NEPTUNE and for S3, as in Phase 6) may share paths.
  * The key includes the format so a PARQUET and a CSV (or JSON_LINES) entry of one table coexist; a
  * Phase 6 manifest (PARQUET only) is still valid, so `load-manifest-v1` is kept. Whether any other
  * format suits a target is the loader's decision, not checked here.
  */
final case class LoadManifest(
    runId: String,
    sparkRunManifestPath: String,
    graphPolicyVersion: String,
    entries: Vector[LoadEntry],
    provenance: Provenance
)

object LoadManifest {
  import ManifestCheck.*

  given rw: ScholarPickler.ReadWriter[LoadManifest] = ScholarPickler.macroRW

  given validator: Validator[LoadManifest] = m => {
    val entries = m.entries.zipWithIndex.flatMap { (e, n) =>
      val at = s"entries[$n]"
      if (e == null) v(MISSING_FIELD, at, "is required")
      else
        (if (e.target == null) v(MISSING_FIELD, s"$at.target", "is required")
         else Vector.empty) ++
          name(s"$at.name", e.name) ++
          (if (e.format == null) v(MISSING_FIELD, s"$at.format", "is required")
           else Vector.empty) ++
          (if (e.paths.isEmpty) v(INVALID_VALUE, s"$at.paths", "must list at least one path")
           else Vector.empty) ++
          Check.nonBlankAll(s"$at.paths", e.paths) ++ Check.distinct(s"$at.paths", e.paths) ++
          Check.nonBlankAll(s"$at.partitionColumns", e.partitionColumns) ++
          Check.distinct(s"$at.partitionColumns", e.partitionColumns) ++
          Check.nonNegative(s"$at.recordCount", e.recordCount) ++
          hash(s"$at.contentHash", e.contentHash) ++
          schema(s"$at.schemaVersion", e.schemaVersion) ++
          formatSchema(at, e.format, e.schemaVersion) ++
          (if (
             e.target == LoadTarget.NEPTUNE && e.format == OutputFormat.CSV &&
             e.name != null && NeptuneCsv.layoutFor(e.name).isEmpty
           )
             v(
               INVALID_VALUE,
               s"$at.name",
               "a NEPTUNE CSV entry must name a NeptuneCsv layout (node label or relationship type)"
             )
           else Vector.empty)
    }
    val present = m.entries.filter(_ != null).map(_.target).toSet
    val targets = LoadTarget.values.toVector.filterNot(present.contains).flatMap { t =>
      v(INCONSISTENT_RECORD, "entries", s"must include at least one $t entry")
    }
    val keys = m.entries.filter(_ != null).map(e => (e.target, e.name, e.format, e.window))
    // File-set key: entries with equal keys list the same files and may share paths.
    val paths = disjointPaths(m.entries.zipWithIndex.collect {
      case (e, n) if e != null =>
        (
          s"entries[$n]",
          e.paths.zipWithIndex.map((p, k) => (s"entries[$n].paths[$k]", p)),
          (
            e.format,
            e.schemaVersion,
            e.paths,
            e.partitionColumns,
            e.window,
            e.recordCount,
            e.contentHash
          )
        )
    })
    val runConsistency =
      if (m.provenance != null && IdFormat.isRunId(m.runId) && m.provenance.runId != m.runId)
        v(INCONSISTENT_RECORD, "runId", "must equal provenance.runId")
      else Vector.empty
    Check.id("runId", m.runId, IdFormat.isRunId, "run ID") ++ runConsistency ++
      Check.nonBlank("sparkRunManifestPath", m.sparkRunManifestPath) ++
      Check.nonBlank("graphPolicyVersion", m.graphPolicyVersion) ++ entries ++ targets ++
      (if (keys.distinct.size == keys.size) Vector.empty
       else v(INVALID_VALUE, "entries", "must not repeat a (target, name, format, window)")) ++
      paths ++
      Check.provenance(m.provenance, SchemaVersions.LoadManifest)
  }
}
