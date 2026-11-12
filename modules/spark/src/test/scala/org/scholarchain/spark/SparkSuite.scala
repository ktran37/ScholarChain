package org.scholarchain.spark

import java.nio.file.{Files, Path}

import org.apache.spark.SparkContext
import org.apache.spark.sql.SparkSession
import org.scholarchain.core.*
import org.scholarchain.core.config.*

/** A suite with one local Spark session: `local[4]` and `spark.sql.shuffle.partitions` 4 (above 1,
  * as the Phase 6 work order requires), shared by its tests.
  */
trait SparkSuite extends munit.FunSuite {

  private var session: SparkSession = scala.compiletime.uninitialized

  def spark: SparkSession = session
  def sc: SparkContext = session.sparkContext

  override def beforeAll(): Unit = {
    super.beforeAll()
    session = SparkSessions.local("local[4]", getClass.getSimpleName, 4)
  }

  override def afterAll(): Unit = {
    if (session != null) session.stop()
    super.afterAll()
  }

  def tempDir(prefix: String): Path = Files.createTempDirectory(s"scholarchain-spark-$prefix-")

  /** Windows of the fixtures: two adjacent windows with inclusive ends. */
  val FixtureWindows: Vector[TimeWindow] = Vector(TimeWindow(2000, 2005), TimeWindow(2006, 2010))

  def graphConfig(windows: Vector[TimeWindow] = FixtureWindows): GraphConfig =
    GraphConfig("coauthor-v1", windows)

  private lazy val checkpoints = tempDir("checkpoints")

  def settings(
      maxTeamSize: Int = 100,
      maxRepresentativeWorkIds: Int = 20,
      graphPartitions: Int = 4,
      pairs: Vector[ResearcherPair] = Vector(
        ResearcherPair(
          StableIds.identityId("benchmark/a").toOption.get,
          StableIds.identityId("benchmark/b").toOption.get
        )
      ),
      componentsCap: Int = 10,
      labelPropagationCap: Int = 10,
      kCoreCap: Int = 10,
      depthBound: Int = 4,
      distanceSampleSize: Int = 4,
      driverRowLimit: Int = 1000,
      shufflePartitions: Int = 4
  ): SparkAnalyticsSettings = {
    SparkAnalyticsSettings(
      SparkIterationLimits(componentsCap, labelPropagationCap, kCoreCap, 8),
      SparkSampling(distanceSampleSize, 7L),
      SparkPathConfig(depthBound, pairs),
      SparkPartitionConfig(graphPartitions, 1, shufflePartitions),
      checkpoints.toString,
      maxRepresentativeWorkIds,
      maxTeamSize,
      driverRowLimit
    )
  }

  /** Runs jobs 1 to 3 on a fixture. */
  def runFixture(
      f: InputFixture,
      windows: Vector[TimeWindow] = FixtureWindows,
      s: SparkAnalyticsSettings = settings()
  ): PipelineResult = {
    val (h, r) = f.write(tempDir("fixture"))
    Pipeline.run(sc, h, r, graphConfig(windows), s, 1)
  }

  def bridgeConfig(sampleSize: Int = 64, maxIterations: Int = 10): BridgeConfig =
    BridgeConfig("approxBetweenness", sampleSize, maxIterations, 42L)

  /** Runs jobs 1 to 9 on a fixture. */
  def runAll(
      f: InputFixture,
      windows: Vector[TimeWindow] = FixtureWindows,
      s: SparkAnalyticsSettings = settings(),
      bridge: BridgeConfig = bridgeConfig()
  ): (PipelineResult, GraphAnalyticsResult) = {
    val r = runFixture(f, windows, s)
    (r, GraphAnalytics.run(sc, r, bridge))
  }

  // ---- small views of the results for expected-value tables (test-side collects of tiny data) --

  /** `(P, C, T, A, M, W, maximumTeamWorkIds)` per researcher label in one window. */
  def statsTable(
      r: PipelineResult,
      f: InputFixture,
      window: TimeWindow
  ): Map[String, (Long, Long, Long, Double, Long, Long, Vector[String])] = {
    val labels = f.labelsByNode
    r.collaboration.stats
      .filter(_.window == window)
      .collect()
      .map(s =>
        labels.getOrElse(s.researcherId, s.researcherId) -> (
          s.publicationCount,
          s.distinctCoauthorCount,
          s.totalCoauthorOccurrences,
          s.averageCoauthorsPerPaper,
          s.maximumCoauthorsOnOnePaper,
          s.weightedDegree,
          s.maximumTeamWorkIds.map(f.workNameOf)
        )
      )
      .toMap
  }

  /** `(weight, first year, last year, representative work names)` per label pair "A-B". */
  def edgeTable(
      r: PipelineResult,
      f: InputFixture,
      window: TimeWindow
  ): Map[String, (Long, Int, Int, Vector[String])] = {
    val labels = f.labelsByNode
    r.graph.edges
      .filter(_.window == window)
      .collect()
      .map { e =>
        val pair = Vector(
          labels.getOrElse(e.researcherA, e.researcherA),
          labels.getOrElse(e.researcherB, e.researcherB)
        ).sorted
        pair.mkString("-") -> (
          e.jointPublicationCount,
          e.firstCollaborationYear,
          e.lastCollaborationYear,
          e.representativeWorkIds.map(f.workNameOf)
        )
      }
      .toMap
  }

  def droppedByReason(r: PipelineResult): Map[String, Long] =
    r.ledger.jobCounters.flatMap(_.droppedByReason.toVector).groupMapReduce(_._1)(_._2)(_ + _)

  def statusOf(r: PipelineResult): Map[String, ResearcherResolutionStatus] =
    r.tables.resolutions.collect().map(x => x.researcherId -> x.status).toMap

  def failures(r: PipelineResult): Vector[InvariantFailure] = r.ledger.invariantFailures
}
