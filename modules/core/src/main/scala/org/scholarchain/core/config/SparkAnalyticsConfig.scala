package org.scholarchain.core.config

import org.scholarchain.core.{IdFormat, ScholarPickler, SchemaVersion, SchemaVersions, Violation}
import org.scholarchain.core.ViolationCode

import ViolationCode.*

/** One benchmark path query: a shortest path is searched from `sourceId` to `targetId`. */
final case class ResearcherPair(sourceId: String, targetId: String)

object ResearcherPair {
  given rw: ScholarPickler.ReadWriter[ResearcherPair] = ScholarPickler.macroRW
}

/** Iteration caps of the iterative Spark algorithms, each at least 1.
  *
  * @param components
  *   connected components (min-label propagation or large-star/small-star rounds)
  * @param labelPropagation
  *   community label propagation; reaching the cap is recorded as not converged
  * @param kCore
  *   k-core peeling rounds
  * @param bfs
  *   frontier expansions of any BFS (benchmark paths and sampled-source distance estimation)
  */
final case class SparkIterationLimits(
    components: Int,
    labelPropagation: Int,
    kCore: Int,
    bfs: Int
)

object SparkIterationLimits {
  given rw: ScholarPickler.ReadWriter[SparkIterationLimits] = ScholarPickler.macroRW
}

/** Sampled-source distance estimation (average path length or effective diameter per component).
  * Betweenness sampling is NOT configured here: it uses the existing `config-v1` `bridge` section
  * (`bridge.algorithm`, `bridge.sampleSize`, `bridge.randomSeed`, `bridge.maxIterations`), so one
  * value never has two sources.
  *
  * @param distanceSampleSize
  *   number of sampled BFS sources, at least 1
  * @param distanceSeed
  *   seed of the source sample, within +/- 2^53
  */
final case class SparkSampling(distanceSampleSize: Int, distanceSeed: Long)

object SparkSampling {
  given rw: ScholarPickler.ReadWriter[SparkSampling] = ScholarPickler.macroRW
}

/** Benchmark path queries.
  *
  * @param depthBound
  *   largest number of hops a materialized path may have, at least 1 and at most `iterations.bfs`
  * @param benchmarkPairs
  *   at least one; each two different valid researcher IDs; no pair listed twice in either order
  */
final case class SparkPathConfig(depthBound: Int, benchmarkPairs: Vector[ResearcherPair])

object SparkPathConfig {
  given rw: ScholarPickler.ReadWriter[SparkPathConfig] = ScholarPickler.macroRW
}

/** Partition counts, each at least 1.
  *
  * @param graph
  *   repartition count of the node and edge datasets (by researcher or edge key)
  * @param output
  *   files per output partition directory (coalesce target before a write)
  * @param shuffle
  *   `spark.sql.shuffle.partitions`
  */
final case class SparkPartitionConfig(graph: Int, output: Int, shuffle: Int)

object SparkPartitionConfig {
  given rw: ScholarPickler.ReadWriter[SparkPartitionConfig] = ScholarPickler.macroRW
}

/** The Spark analytics parameters (the `sparkAnalytics` section).
  *
  * @param checkpointDir
  *   checkpoint directory of every iterative algorithm: a local path or a URI, no whitespace, at
  *   most 2048 characters
  * @param maxRepresentativeWorkIds
  *   bound of `CoauthorEdge.representativeWorkIds` per edge, at least 1 (the full support set is
  *   kept behind a stable pointer)
  * @param maxTeamSize
  *   team-size guard: the largest author team whose pairs Spark expands, at least 2. A larger work
  *   is counted and reported, never dropped silently
  * @param driverRowLimit
  *   largest number of rows any bounded driver action (`take`, `count`) may return, at least 1;
  *   recorded as `SparkRunManifest.driverRowLimit`
  */
final case class SparkAnalyticsSettings(
    iterations: SparkIterationLimits,
    sampling: SparkSampling,
    paths: SparkPathConfig,
    partitions: SparkPartitionConfig,
    checkpointDir: String,
    maxRepresentativeWorkIds: Int,
    maxTeamSize: Int,
    driverRowLimit: Int
)

object SparkAnalyticsSettings {
  given rw: ScholarPickler.ReadWriter[SparkAnalyticsSettings] = ScholarPickler.macroRW
}

/** The Spark analytics configuration document (`spark-analytics-config-v1`). It is a separate
  * document from the main `config-v1` document so that `config-v1` (and with it the Hadoop producer
  * versions and run IDs, which fold `SchemaVersions.all`) is unchanged. A Spark run loads both: the
  * graph policy version and windows come from `ScholarChainConfig.graph`, the betweenness sampling
  * parameters from `ScholarChainConfig.bridge`, everything else from here.
  *
  * Loading: `ConfigLoader.loadSparkAnalytics` (documents) or
  * `ConfigLoader.sparkAnalyticsFromEnvironment` (environment only). Every field is required, with
  * no built-in default; `SCHOLARCHAIN_SPARK_ANALYTICS_<PATH>` overrides a field
  * (`SparkAnalyticsConfigSchema.fields` lists them).
  */
final case class SparkAnalyticsConfig(schemaVersion: String, sparkAnalytics: SparkAnalyticsSettings)

object SparkAnalyticsConfig {
  given rw: ScholarPickler.ReadWriter[SparkAnalyticsConfig] = ScholarPickler.macroRW
}

/** The one list of Spark analytics configuration fields (the counterpart of `ConfigSchema.fields`).
  */
object SparkAnalyticsConfigSchema {

  private def field(dotted: String, kind: FieldKind, envOverridable: Boolean = true): FieldSpec =
    FieldSpec(dotted.split('.').toVector, kind, required = true, envOverridable = envOverridable)

  import FieldKind.*

  val fields: Vector[FieldSpec] = Vector(
    field("schemaVersion", Text, envOverridable = false),
    field("sparkAnalytics.iterations.components", Integer),
    field("sparkAnalytics.iterations.labelPropagation", Integer),
    field("sparkAnalytics.iterations.kCore", Integer),
    field("sparkAnalytics.iterations.bfs", Integer),
    field("sparkAnalytics.sampling.distanceSampleSize", Integer),
    field("sparkAnalytics.sampling.distanceSeed", Long),
    field("sparkAnalytics.paths.depthBound", Integer),
    field("sparkAnalytics.paths.benchmarkPairs", ResearcherPairs),
    field("sparkAnalytics.partitions.graph", Integer),
    field("sparkAnalytics.partitions.output", Integer),
    field("sparkAnalytics.partitions.shuffle", Integer),
    field("sparkAnalytics.checkpointDir", Text),
    field("sparkAnalytics.maxRepresentativeWorkIds", Integer),
    field("sparkAnalytics.maxTeamSize", Integer),
    field("sparkAnalytics.driverRowLimit", Integer)
  )
}

/** Value rules of the Spark analytics configuration. Like `ConfigValidator`, a message names the
  * rule and the path and never echoes the rejected value.
  */
object SparkAnalyticsConfigValidator {

  private val PathRe = "^\\S{1,2048}$".r

  private def bad(code: ViolationCode, path: String, rule: String): Vector[Violation] =
    Vector(Violation(code, path, rule))

  private def atLeast(path: String, n: Long, min: Long): Vector[Violation] =
    if (n >= min) Vector.empty else bad(INVALID_VALUE, path, s"must be at least $min")

  private def pairs(path: String, ps: Vector[ResearcherPair]): Vector[Violation] = {
    val each = ps.zipWithIndex.flatMap { (p, i) =>
      val at = s"$path[$i]"
      (if (IdFormat.isResearcherId(p.sourceId)) Vector.empty
       else bad(INVALID_VALUE, s"$at.sourceId", "must be a researcher ID")) ++
        (if (IdFormat.isResearcherId(p.targetId)) Vector.empty
         else bad(INVALID_VALUE, s"$at.targetId", "must be a researcher ID")) ++
        (if (p.sourceId == p.targetId)
           bad(INVALID_VALUE, at, "sourceId and targetId must differ")
         else Vector.empty)
    }
    val unordered = ps.map(p => Set(p.sourceId, p.targetId))
    (if (ps.isEmpty) bad(INVALID_VALUE, path, "must list at least one researcher pair")
     else Vector.empty) ++ each ++
      (if (unordered.distinct.size != unordered.size)
         bad(INVALID_VALUE, path, "must not list one pair twice, in either order")
       else Vector.empty)
  }

  def validate(c: SparkAnalyticsConfig): Vector[Violation] = {
    val s = c.sparkAnalytics
    val p = "sparkAnalytics"
    (if (SchemaVersions.SparkAnalyticsConfig.supports(c.schemaVersion)) Vector.empty
     else
       bad(
         UNSUPPORTED_SCHEMA_VERSION,
         "schemaVersion",
         "is not a supported Spark analytics configuration schema version"
       )) ++
      atLeast(s"$p.iterations.components", s.iterations.components.toLong, 1L) ++
      atLeast(s"$p.iterations.labelPropagation", s.iterations.labelPropagation.toLong, 1L) ++
      atLeast(s"$p.iterations.kCore", s.iterations.kCore.toLong, 1L) ++
      atLeast(s"$p.iterations.bfs", s.iterations.bfs.toLong, 1L) ++
      atLeast(s"$p.sampling.distanceSampleSize", s.sampling.distanceSampleSize.toLong, 1L) ++
      atLeast(s"$p.paths.depthBound", s.paths.depthBound.toLong, 1L) ++
      (if (
         s.paths.depthBound >= 1 && s.iterations.bfs >= 1 && s.paths.depthBound > s.iterations.bfs
       )
         bad(INCONSISTENT_RECORD, s"$p.paths.depthBound", "must not exceed iterations.bfs")
       else Vector.empty) ++
      pairs(s"$p.paths.benchmarkPairs", s.paths.benchmarkPairs) ++
      atLeast(s"$p.partitions.graph", s.partitions.graph.toLong, 1L) ++
      atLeast(s"$p.partitions.output", s.partitions.output.toLong, 1L) ++
      atLeast(s"$p.partitions.shuffle", s.partitions.shuffle.toLong, 1L) ++
      (if (s.checkpointDir != null && PathRe.matches(s.checkpointDir)) Vector.empty
       else
         bad(
           INVALID_VALUE,
           s"$p.checkpointDir",
           "must be a path or URI of 1 to 2048 characters without whitespace"
         )) ++
      atLeast(s"$p.maxRepresentativeWorkIds", s.maxRepresentativeWorkIds.toLong, 1L) ++
      atLeast(s"$p.maxTeamSize", s.maxTeamSize.toLong, 2L) ++
      atLeast(s"$p.driverRowLimit", s.driverRowLimit.toLong, 1L)
  }
}

/** A configuration document kind: its field list, schema version, codec, and value rules.
  * `ConfigResolver` resolves every kind with the same precedence, overlay, placeholder, and
  * unknown-key rules.
  */
final case class ConfigContract[T](
    fields: Vector[FieldSpec],
    version: SchemaVersion,
    validate: T => Vector[Violation]
)(using val rw: ScholarPickler.ReadWriter[T]) {

  /** True if `path` is a value (not a section) of this document kind. */
  def isLeaf(path: Vector[String]): Boolean = fields.exists(_.path == path)

  /** True if `path` is a section: a proper prefix of some field path. */
  def isSection(path: Vector[String]): Boolean =
    fields.exists(f => f.path.length > path.length && f.path.startsWith(path))
}

object ConfigContract {

  /** The main configuration document (`config-v1`). */
  val Main: ConfigContract[ScholarChainConfig] =
    ConfigContract(ConfigSchema.fields, SchemaVersions.Config, ConfigValidator.validate)

  /** The Spark analytics configuration document (`spark-analytics-config-v1`). */
  val SparkAnalytics: ConfigContract[SparkAnalyticsConfig] =
    ConfigContract(
      SparkAnalyticsConfigSchema.fields,
      SchemaVersions.SparkAnalyticsConfig,
      SparkAnalyticsConfigValidator.validate
    )
}
