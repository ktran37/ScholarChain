package org.scholarchain.adversarial.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.core.config.*
import org.scholarchain.spark.*

/** P6-WO-07 (test-engineer): shared kit of the adversarial Spark specs.
  *
  * Fixtures are built with the Spark module's `InputFixture` (it writes the Hadoop and resolver run
  * directories in the layouts Spark reads) and are then MUTATED on disk where a case needs input
  * the fixture cannot express (a rewritten canonical ID, a duplicated pair candidate, an extra
  * all-source record, a deleted record). Expected values are derived by hand from the Phase 6
  * specification (`docs/agent-runs/phase-06/work-orders/prompt.md`, Identity rules, Required jobs)
  * and from the metric definitions in `modules/spark/README.md`; each test states its table.
  *
  * Every view below collects tiny fixture results on the test side BEFORE filtering, so no RDD
  * closure captures the suite (which is not serializable).
  */
trait SparkAdvSuite extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  /** Two adjacent windows with inclusive ends. */
  val W1: TimeWindow = TimeWindow(2000, 2004)
  val W2: TimeWindow = TimeWindow(2005, 2009)
  val Windows: Vector[TimeWindow] = Vector(W1, W2)

  // ---- running --------------------------------------------------------------------------------

  def writeFixture(f: InputFixture, prefix: String): (HadoopRunInput, ResolutionRunInput) =
    f.write(tempDir(prefix))

  /** Jobs 1 to 3 on already written (and possibly mutated) run directories. */
  def jobs13(
      h: HadoopRunInput,
      r: ResolutionRunInput,
      windows: Vector[TimeWindow] = Windows,
      s: SparkAnalyticsSettings = settings()
  ): PipelineResult = Pipeline.run(sc, h, r, graphConfig(windows), s, 1)

  /** Jobs 1 to 9 on already written run directories. */
  def jobs19(
      h: HadoopRunInput,
      r: ResolutionRunInput,
      windows: Vector[TimeWindow] = Windows,
      s: SparkAnalyticsSettings = settings(),
      bridge: BridgeConfig = bridgeConfig()
  ): (PipelineResult, GraphAnalyticsResult) = {
    val p = jobs13(h, r, windows, s)
    (p, GraphAnalytics.run(sc, p, bridge))
  }

  // ---- views (test-side collects of tiny fixtures) --------------------------------------------

  /** `(P, C, T, A, M, W)` of one statistics row. */
  final case class Stat(p: Long, c: Long, t: Long, a: Double, m: Long, w: Long)

  def statsIn(r: PipelineResult, w: TimeWindow): Map[String, CollaborationStatsRecord] =
    r.collaboration.stats.collect().filter(_.window == w).map(s => s.researcherId -> s).toMap

  def statTable(r: PipelineResult, w: TimeWindow): Map[String, Stat] =
    statsIn(r, w).map((id, s) =>
      id -> Stat(
        s.publicationCount,
        s.distinctCoauthorCount,
        s.totalCoauthorOccurrences,
        s.averageCoauthorsPerPaper,
        s.maximumCoauthorsOnOnePaper,
        s.weightedDegree
      )
    )

  /** Compares a statistics table with an expected one; `A` within 1e-9. */
  def assertStats(observed: Map[String, Stat], expected: Map[String, Stat], clue: String): Unit = {
    assertEquals(observed.keySet, expected.keySet, s"$clue: researchers with a statistics row")
    expected.foreach { (id, e) =>
      val o = observed(id)
      assertEquals((o.p, o.c, o.t, o.m, o.w), (e.p, e.c, e.t, e.m, e.w), s"$clue: P,C,T,M,W of $id")
      assert(math.abs(o.a - e.a) < 1e-9, s"$clue: A of $id: observed ${o.a}, expected ${e.a}")
    }
  }

  /** Unordered pair key. */
  def pairKey(a: String, b: String): (String, String) = if (a.compareTo(b) <= 0) (a, b) else (b, a)

  def edgesIn(r: PipelineResult, w: TimeWindow): Map[(String, String), CoauthorEdge] =
    r.graph.edges
      .collect()
      .filter(_.window == w)
      .map(e => pairKey(e.researcherA, e.researcherB) -> e)
      .toMap

  /** `(weight, first year, last year, representative work IDs)` per unordered pair. */
  def edgeTable(
      r: PipelineResult,
      w: TimeWindow
  ): Map[(String, String), (Long, Int, Int, Vector[String])] =
    edgesIn(r, w).map((k, e) =>
      k -> (
        e.jointPublicationCount,
        e.firstCollaborationYear,
        e.lastCollaborationYear,
        e.representativeWorkIds
      )
    )

  def supportIn(r: PipelineResult, w: TimeWindow): Vector[EdgeSupportRecord] =
    r.graph.support.collect().toVector.filter(_.window == w)

  /** Every drop record of jobs 1 to 3 (reader rejects included). */
  def dropsOf(r: PipelineResult): Vector[DropRecord] =
    (r.inputs.rejects.collect() ++ r.tables.dropped.collect() ++ r.graph.dropped.collect() ++
      r.collaboration.dropped.collect()).toVector

  def dropped(r: PipelineResult, job: String, reason: String): Long =
    r.ledger.droppedValue(job, reason)

  def checkedValue(r: PipelineResult, job: String, invariant: String): Option[Long] =
    r.ledger.invariantsChecked.collectFirst { case (j, n, v) if j == job && n == invariant => v }

  def statusesOf(r: PipelineResult): Map[String, ResearcherResolutionStatus] =
    r.tables.resolutions.collect().map(x => x.researcherId -> x.status).toMap

  // ---- on-disk mutation of written fixtures ---------------------------------------------------

  def partFile(h: HadoopRunInput, stream: String): Path =
    Paths.get(h.exportDir(stream), "part-00000")

  def readLines(file: Path): Vector[String] =
    Files.readAllLines(file, UTF_8).asScala.toVector.filter(_.nonEmpty)

  def rewriteLines(file: Path)(f: Vector[String] => Vector[String]): Unit =
    Files.writeString(file, f(readLines(file)).map(_ + "\n").mkString, UTF_8)

  def readRecord[T](line: String)(using ScholarPickler.ReadWriter[T], Validator[T]): T =
    Contracts.read[T](line).fold(vs => fail(s"fixture line does not read: $vs\n$line"), identity)

  def identityLinks(r: ResolutionRunInput): Vector[CanonicalLink] =
    readLines(Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY)))
      .map(readRecord[CanonicalLink])

  def decisions(r: ResolutionRunInput, task: ResolutionTask): Vector[ResolutionDecision] =
    r.decisionFiles(task).flatMap(f => readLines(Paths.get(f))).map(readRecord[ResolutionDecision])

  /** Rewrites the identity links of a resolver run directory (each link re-validated on write). */
  def rewriteIdentityLinks(r: ResolutionRunInput)(f: CanonicalLink => CanonicalLink): Unit =
    rewriteLines(Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY)))(
      _.map(l => InputFixture.json(f(readRecord[CanonicalLink](l))))
    )

  /** The same link with another external canonical ID (and the link ID that ID implies). */
  def relink(l: CanonicalLink, canonical: String): CanonicalLink =
    l.copy(
      canonicalId = canonical,
      linkId = StableIds
        .canonicalLinkId(l.task, canonical, l.memberId, l.policyVersion)
        .fold(v => fail(v.message), identity)
    )

  def mention(f: InputFixture, work: String, ordinal: Int): String =
    StableIds.mentionId(f.workId(work), ordinal).toOption.get

  /** Replaces the fixture's minimal resolver `manifest.json` (`{"runId": ...}`) by one with the
    * `counters.<task>.input/accepted/rejected/unresolved/conflict` block the real resolver writes
    * (shape of `run-0109b636da94fba846cb97d3dc893c64/manifest.json`), counted from the decision
    * files of the run. A task without decisions gets `input = 0`, as the resolver reports it.
    */
  def writeResolverCounters(r: ResolutionRunInput): Unit = {
    val p = Paths.get(r.runDir, "manifest.json")
    val m = ujson.read(Files.readString(p))
    val counters = ujson.Obj()
    ResolutionTask.values.foreach { task =>
      val ds = decisions(r, task)
      def n(o: MatchOutcome) = ds.count(_.outcome == o).toDouble
      counters(task.toString) = ujson.Obj(
        "input" -> ds.size.toDouble,
        "accepted" -> n(MatchOutcome.ACCEPTED),
        "rejected" -> n(MatchOutcome.REJECTED),
        "unresolved" -> n(MatchOutcome.UNRESOLVED),
        "conflict" -> n(MatchOutcome.CONFLICT),
        "overflow" -> 0.0,
        "invalid" -> 0.0
      )
    }
    m("counters") = counters
    Files.writeString(p, ujson.write(m), UTF_8)
  }

  /** Files under a directory, relative, at most `depth` levels (for failure messages). */
  def listing(root: Path, depth: Int = 2): Vector[String] =
    if (!Files.exists(root)) Vector.empty
    else
      Files
        .walk(root, depth)
        .iterator()
        .asScala
        .map(p => root.relativize(p).toString)
        .filter(_.nonEmpty)
        .toVector
        .sorted

  // ---- end-to-end runs (AnalyticsRunner, jobs 1 to 11) ----------------------------------------

  private def resource(name: String): String =
    new String(getClass.getResourceAsStream(name).readAllBytes(), UTF_8)

  /** A `config-v1` document: the Spark module's local-sample document with its `graph` block
    * replaced by these windows.
    */
  def mainConfig(dir: Path, windows: Vector[TimeWindow]): Path = {
    val base = resource("/config/local-sample-application.conf")
    val ws = windows
      .map(w => s"    { startYear = ${w.startYear}, endYear = ${w.endYear} }")
      .mkString(",\n")
    val graph = s"\ngraph {\n  policyVersion = coauthor-v1\n  windows = [\n$ws\n  ]\n}\n"
    val text = "(?s)\ngraph \\{.*?\n\\}\n".r
      .replaceFirstIn(base, java.util.regex.Matcher.quoteReplacement(graph))
    assert(text != base, "the graph block of the sample config was not found")
    val p = dir.resolve("application.conf")
    Files.writeString(p, text, UTF_8)
    p
  }

  /** A `spark-analytics-config-v1` document. */
  def sparkConfig(
      dir: Path,
      pairs: Vector[ResearcherPair],
      graphPartitions: Int = 4,
      outputPartitions: Int = 1,
      shufflePartitions: Int = 4,
      driverRowLimit: Int = 1000,
      checkpointDir: String,
      distanceSampleSize: Int = 4,
      maxTeamSize: Int = 100,
      depthBound: Int = 6,
      name: String = "spark-analytics.conf"
  ): Path = {
    val ps = pairs
      .map(p => s"""      { sourceId = "${p.sourceId}", targetId = "${p.targetId}" }""")
      .mkString(",\n")
    val text =
      s"""schemaVersion = spark-analytics-config-v1
         |sparkAnalytics {
         |  iterations { components = 30, labelPropagation = 20, kCore = 50, bfs = 8 }
         |  sampling { distanceSampleSize = $distanceSampleSize, distanceSeed = 7 }
         |  paths {
         |    depthBound = $depthBound
         |    benchmarkPairs = [
         |$ps
         |    ]
         |  }
         |  partitions { graph = $graphPartitions, output = $outputPartitions, shuffle = $shufflePartitions }
         |  checkpointDir = "$checkpointDir"
         |  maxRepresentativeWorkIds = 20
         |  maxTeamSize = $maxTeamSize
         |  driverRowLimit = $driverRowLimit
         |}
         |""".stripMargin
    val p = dir.resolve(name)
    Files.writeString(p, text, UTF_8)
    p
  }

  def endToEnd(
      h: HadoopRunInput,
      r: ResolutionRunInput,
      main: Path,
      sparkConf: Path,
      outputRoot: Path
  ): Either[String, String] =
    AnalyticsRunner.execute(
      spark,
      Map(
        "--hadoop-run-dir" -> h.runDir,
        "--hadoop-format" -> "jsonl",
        "--resolution-run-dir" -> r.runDir,
        "--config" -> main.toString,
        "--spark-config" -> sparkConf.toString,
        "--output-root" -> outputRoot.toString
      )
    )

  def runManifest(runDir: String): SparkRunManifest =
    Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(runDir, RunOutputs.RunManifestName)))
      .fold(vs => fail(s"run manifest does not read: $vs"), identity)

  def loadManifest(runDir: String): Either[Vector[Violation], LoadManifest] =
    Contracts.read[LoadManifest](Files.readString(Paths.get(runDir, RunOutputs.LoadManifestName)))

  /** Canonical JSON lines of one exported table, read back from Parquet. */
  def tableLines(m: SparkRunManifest, name: String): Vector[String] = {
    val o = m.outputs.find(_.name == name).getOrElse(fail(s"no output table $name"))
    ParquetExport.readJson(spark, o.path, o.partitionColumns).collect().toVector
  }

  /** One exported table read back into core records with `Contracts.read`. */
  def tableRecords[T](m: SparkRunManifest, name: String)(using
      ScholarPickler.ReadWriter[T],
      Validator[T]
  ): Vector[T] = tableLines(m, name).map(readRecord[T])
}
