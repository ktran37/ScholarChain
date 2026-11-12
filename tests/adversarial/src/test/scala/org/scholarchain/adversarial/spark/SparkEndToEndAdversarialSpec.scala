package org.scholarchain.adversarial.spark

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.*
import org.scholarchain.spark.jobs.*

/** P6-WO-07 cases 9, 12 and 13, and a Parquet round trip back into core records. These run the
  * whole pipeline (jobs 1 to 11) through `AnalyticsRunner.execute`, the code path of `LocalRun` and
  * `SparkAnalyticsMain`, with configuration documents written by the test.
  */
class SparkEndToEndAdversarialSpec extends SparkAdvSuite {

  private val NumberProblems = Vector("NaN", "Infinity")

  private def checkpoint(): String = tempDir("adv-checkpoints").toString

  /** Runs end to end and returns the run directory; any exception or Left fails the test with it.
    */
  private def mustComplete(
      h: HadoopRunInput,
      rr: ResolutionRunInput,
      windows: Vector[TimeWindow],
      sparkConf: Path => Path
  ): String = {
    val dir = tempDir("e2e-config")
    val main = mainConfig(dir, windows)
    val conf = sparkConf(dir)
    val out = tempDir("e2e-out")
    val result =
      try endToEnd(h, rr, main, conf, out)
      catch {
        case t: Throwable =>
          fail(
            s"the run threw ${t.getClass.getName}: ${t.getMessage}\n" +
              s"output root after the failure (2 levels): ${listing(out).take(40).mkString(", ")}",
            t
          )
      }
    result.fold(why => fail(s"the run returned an error: $why"), identity)
  }

  /** Writes a fixture and gives its resolver run the manifest counters a real resolver writes. */
  private def prepared(f: InputFixture, prefix: String): (HadoopRunInput, ResolutionRunInput) = {
    val (h, rr) = writeFixture(f, prefix)
    writeResolverCounters(rr)
    (h, rr)
  }

  /** Checks shared by every completed run: manifests valid, _SUCCESS, every table readable as its
    * core contract, no NaN or Infinity in any value.
    */
  private def assertValidRun(runDir: String): SparkRunManifest = {
    assert(Files.exists(Paths.get(runDir, "_SUCCESS")), runDir)
    val m = runManifest(runDir)
    assertEquals(m.runId, Paths.get(runDir).getFileName.toString)
    assert(loadManifest(runDir).isRight, loadManifest(runDir))
    m.outputs.foreach { o =>
      val lines = tableLines(m, o.name)
      assertEquals(lines.size.toLong, o.recordCount, o.name)
      val bad = lines.filter(l => NumberProblems.exists(l.contains))
      assert(bad.isEmpty, s"${o.name}: non-finite number in ${bad.take(2)}")
    }
    m
  }

  private def count(m: SparkRunManifest, name: String): Long =
    m.outputs.find(_.name == name).map(_.recordCount).getOrElse(fail(s"no table $name"))

  // ---- case 9 ---------------------------------------------------------------------------------

  test(
    "P6-07 case 9a: empty graph with NO works at all: every job completes, outputs and manifests valid"
  ) {
    val f = InputFixture() // no works -> empty Hadoop exports and an empty resolver run
    val (h, rr) = prepared(f, "case9a")
    val pairs = Vector(ResearcherPair(f.node("A"), f.node("B")))
    val runDir =
      mustComplete(h, rr, Windows, d => sparkConfig(d, pairs, checkpointDir = checkpoint()))
    val m = assertValidRun(runDir)
    Vector("researchers", "works", "authored", "coauthor-edges", "researcher-metrics").foreach(t =>
      assertEquals(count(m, t), 0L, t)
    )
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }

  test("P6-07 case 9b: works with no pairs: every job completes, no division by zero") {
    // e1 (2001) A; e2 (2002) B; e3 (2003) u:X; e4 (no year) C, D (its only pair has no year);
    // e1d (2001, DBLP) A, merged with e1 by an ACCEPTED WORK decision (so WORK has a decision)
    val f = InputFixture()
      .work("e1", 2001, "A")
      .work("e2", 2002, "B")
      .work("e3", 2003, "u:X")
      .work("e4", None, "C", "D")
      .dblpWork("e1d", 2001, "A")
      .sameWork("e1", "e1d")
    val (h, rr) = prepared(f, "case9b")
    val pairs = Vector(ResearcherPair(f.node("A"), f.node("B")))
    val runDir =
      mustComplete(h, rr, Windows, d => sparkConfig(d, pairs, checkpointDir = checkpoint()))
    val m = assertValidRun(runDir)
    // expected-value table
    //   table                 | rows
    //   researchers           | 5 (A, B, X@e3, C, D)
    //   coauthor-edges        | 0      edge-support | 0
    //   collaboration-stats   | 3 (A, B, X in W1)  researcher-metrics | 3
    //   components            | 3 (all singletons in W1)
    //   researcher-uncertainty| 3, both shares None (C = W = 0)
    //   component-summaries   | W1: 3 researchers, 3 components, 3 singletons, fraction 1/3
    //                         | W2: 0, 0, 0, fraction None
    //   path-evidence         | A -> B: W1 NO_PATH (both isolated), W2 ENDPOINT_NOT_IN_GRAPH
    assertEquals(count(m, "researchers"), 5L)
    assertEquals(count(m, "coauthor-edges"), 0L)
    assertEquals(count(m, "edge-support"), 0L)
    assertEquals(count(m, "collaboration-stats"), 3L)
    assertEquals(count(m, "researcher-metrics"), 3L)
    assertEquals(count(m, "components"), 3L)
    val u = tableRecords[ResearcherUncertainty](m, "researcher-uncertainty")
    assertEquals(u.size, 3)
    assert(u.forall(x => x.uncertainCoauthorShare.isEmpty && x.uncertainWeightShare.isEmpty), u)
    val cs =
      tableRecords[ComponentSummaryRecord](m, "component-summaries").map(s => s.window -> s).toMap
    assertEquals((cs(W1).researchers, cs(W1).components, cs(W1).singletons), (3L, 3L, 3L))
    assert(math.abs(cs(W1).largestComponentFraction.get - 1.0 / 3) < 1e-12, cs(W1))
    assertEquals(
      (cs(W2).researchers, cs(W2).components, cs(W2).largestComponentFraction),
      (0L, 0L, None)
    )
    val ws = tableRecords[WindowSummaryRecord](m, "window-summaries").map(s => s.window -> s).toMap
    assertEquals(ws(W2).meanDistinctCoauthorCount, None)
    assertEquals(ws(W2).meanParticipationCoefficient, None)
    val paths = tableRecords[PathEvidence](m, "path-evidence").map(p => p.window -> p.status).toMap
    assertEquals(paths, Map(W1 -> PathStatus.NO_PATH, W2 -> PathStatus.ENDPOINT_NOT_IN_GRAPH))
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
    assert(m.knownLimitations.exists(_.contains("without a year")), m.knownLimitations)
  }

  test(
    "P6-07 case 9c: no selected works but resolver links for unselected records: completes, empty"
  ) {
    // a resolver run that still links two positions whose record Phase 4 did not select
    val f = InputFixture()
      .work("gone", 2001, "A", "B")
      .dblpWork("gone2", 2001, "A", "B")
      .sameWork("gone", "gone2")
    val (h, rr) = prepared(f, "case9c")
    Vector("selected-works", "works", "author-papers", "pair-candidates").foreach(s =>
      rewriteLines(partFile(h, s))(_ => Vector.empty)
    )
    assertEquals(identityLinks(rr).size, 4)
    val pairs = Vector(ResearcherPair(f.node("A"), f.node("B")))
    val runDir =
      mustComplete(h, rr, Windows, d => sparkConfig(d, pairs, checkpointDir = checkpoint()))
    val m = assertValidRun(runDir)
    Vector("researchers", "works", "authored", "coauthor-edges", "researcher-metrics", "components")
      .foreach(t => assertEquals(count(m, t), 0L, t))
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }

  test("P6-07 case 9d: a resolver run with zero WORK decisions (input 0): every job completes") {
    // A real resolver reports `counters.WORK.input = 0` when no work pair was a candidate (for
    // example a single-source snapshot). w1 (2001) A, B; w2 (2002) B, C; no WORK link or decision.
    val f = InputFixture().work("w1", 2001, "A", "B").work("w2", 2002, "B", "C")
    val (h, rr) = prepared(f, "case9d")
    assertEquals(decisions(rr, ResolutionTask.WORK), Vector.empty[ResolutionDecision])
    val pairs = Vector(ResearcherPair(f.node("A"), f.node("C")))
    val runDir =
      mustComplete(h, rr, Windows, d => sparkConfig(d, pairs, checkpointDir = checkpoint()))
    val m = assertValidRun(runDir)
    assertEquals(count(m, "coauthor-edges"), 2L)
    // the disclosure still names the WORK task (with its zero denominator)
    assert(m.disclosures.resolutionRates.exists(_.task == ResolutionTask.WORK), m.disclosures)
  }

  // ---- case 12 --------------------------------------------------------------------------------

  // W1: diamond A-B, A-C, B-D, C-D (two shortest A->D paths: tie); triangle D-E-F with pendant G;
  //     4-clique H-I-J-K; isolated L; uncertain endpoints on d9; an F1 self-pair on d10 (drops).
  // W2: A-D twice, H-A, triangle B-C-E.
  private def rich() = InputFixture()
    .work("d1", 2001, "A", "B")
    .work("d2", 2001, "A", "C")
    .work("d3", 2002, "B", "D")
    .work("d4", 2002, "C", "D")
    .work("d5", 2003, "D", "E", "F")
    .work("d6", 2003, "F", "G")
    .work("d7", 2004, "H", "I", "J", "K")
    .work("d8", 2004, "L")
    .work("d9", 2002, "A", "u:X", "c:Y")
    .work("d10", 2003, "M", "B", "M")
    .work("d11", 2006, "A", "D")
    .work("d12", 2007, "A", "D")
    .work("d13", 2008, "H", "A")
    .work("d14", 2009, "B", "C", "E")
    .dblpWork("d15", 2008, "H", "A")
    .sameWork("d13", "d15")

  private def richPairs(f: InputFixture) = Vector(
    ResearcherPair(f.node("A"), f.node("D")),
    ResearcherPair(f.node("A"), f.node("G")),
    ResearcherPair(f.node("H"), f.node("L")),
    ResearcherPair(f.node("A"), f.node("K"))
  )

  test("P6-07 case 12: identical logical outputs with 1, 3 and 8 graph/shuffle partitions") {
    val f = rich()
    val (h, rr) = prepared(f, "case12")
    val cp = checkpoint()
    // (graph, output, shuffle) partitions; everything else equal
    val layouts = Vector((1, 1, 1), (3, 2, 3), (8, 3, 8))
    val runs = layouts.map { (g, o, s) =>
      val dir = mustComplete(
        h,
        rr,
        Windows,
        d =>
          sparkConfig(
            d,
            richPairs(f),
            graphPartitions = g,
            outputPartitions = o,
            shufflePartitions = s,
            checkpointDir = cp,
            distanceSampleSize = 2
          )
      )
      val m = assertValidRun(dir)
      assertEquals(m.invariantFailures, Vector.empty[InvariantFailure], s"layout $g/$o/$s")
      (dir, m)
    }
    // The run ID hashes the configuration (partition counts included), so each run has its own ID
    // and directory; mask both, then compare every table as a sorted multiset of canonical JSON.
    def logical(dir: String, m: SparkRunManifest): Map[String, Vector[String]] = {
      val root = Paths.get(dir).getParent.toString
      m.outputs
        .map(o =>
          o.name -> tableLines(m, o.name)
            .map(_.replace(m.runId, "<RUN>").replace(root, "<ROOT>"))
            .sorted
        )
        .toMap
    }
    val views = runs.map(logical)
    assertEquals(views.map(_.keySet).distinct.size, 1)
    assert(views.head.values.map(_.size).sum > 100, views.head.view.mapValues(_.size).toMap)
    val differing = views.tail.zipWithIndex.flatMap { (v, i) =>
      v.keys.toVector.sorted.filter(t => v(t) != views.head(t)).map { t =>
        val only1 = views.head(t).diff(v(t)).take(2)
        val onlyN = v(t).diff(views.head(t)).take(2)
        s"${layouts(i + 1)}: $t\n  only in ${layouts.head}: ${only1.mkString("\n    ")}" +
          s"\n  only in ${layouts(i + 1)}: ${onlyN.mkString("\n    ")}"
      }
    }
    assert(
      differing.isEmpty,
      s"tables differing from layout ${layouts.head}:\n${differing.mkString("\n")}"
    )
    // counts equal per table (also in the manifests)
    assertEquals(runs.map(_._2.outputs.map(o => o.name -> o.recordCount).toMap).distinct.size, 1)
  }

  // ---- case 13 --------------------------------------------------------------------------------

  /** A deterministic generated graph: 600 people, 500 works of 3 to 6 authors over 2000-2009. */
  private def generated(): InputFixture = {
    val rnd = new scala.util.Random(20261111L)
    val f = InputFixture()
    val first = (0 until 500).map { i =>
      val k = 3 + rnd.nextInt(4)
      val authors = rnd.shuffle((0 until 600).toVector).take(k).map(p => s"P$p")
      val year = 2000 + rnd.nextInt(10)
      f.work(s"x$i", year, authors*)
      (year, authors)
    }.head
    // one DBLP copy of x0 merged with it (so the WORK task has a decision, as on real inputs)
    f.dblpWork("x0d", first._1, first._2*).sameWork("x0", "x0d")
  }

  test("P6-07 case 13: the pipeline completes with driverRowLimit 50 on a graph far above it") {
    val f = generated()
    val (h, rr) = prepared(f, "case13")
    val limit = 50
    val pairs =
      Vector(ResearcherPair(f.node("P0"), f.node("P1")), ResearcherPair(f.node("P2"), f.node("P3")))
    val runDir = mustComplete(
      h,
      rr,
      Windows,
      d =>
        sparkConfig(
          d,
          pairs,
          outputPartitions = 2,
          driverRowLimit = limit,
          checkpointDir = checkpoint()
        )
    )
    val m = runManifest(runDir)
    assert(Files.exists(Paths.get(runDir, "_SUCCESS")))
    assertEquals(m.driverRowLimit, limit.toLong)
    // the graph is far above the bound
    val nodes = count(m, "researchers")
    val edges = count(m, "coauthor-edges")
    val metrics = count(m, "researcher-metrics")
    System.err.println(
      s"[P6-07 case 13] researchers=$nodes coauthor-edges=$edges researcher-metrics=$metrics " +
        s"driverActions=${m.driverActions.size} maxRecordedRows=${m.driverActions.map(_.maxRows).max} " +
        s"limit=$limit"
    )
    assert(
      nodes > 10L * limit && edges > 50L * limit && metrics > 10L * limit,
      (nodes, edges, metrics)
    )
    // every recorded driver action is within the bound
    val over = m.driverActions.filter(a => a.maxRows > limit || a.maxRows < 1)
    assert(over.isEmpty, s"driver actions above $limit rows: $over")
    assert(m.driverActions.size > 100, m.driverActions.size)
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }

  /** Cliques of 1 to 27 authors, one work each in W1 and again in W2: coreness 0..26 in BOTH
    * windows, so the per-window coreness distribution has 2 x 27 = 54 distinct keys. 378 people, 2
    * x C(28, 3) = 6,552 edges.
    */
  private def cliqueLadder(): InputFixture = {
    val f = InputFixture()
    var next = 0
    (1 to 27).foreach { size =>
      val people = (next until next + size).map(p => s"Q$p").toVector
      next += size
      f.work(s"k${size}a", 2001, people*)
      f.work(s"k${size}b", 2006, people*)
    }
    f.dblpWork("k2d", 2001, "Q1", "Q2").sameWork("k2a", "k2d")
  }

  test(
    "P6-07 case 13b: the pipeline completes with driverRowLimit 50 when a counter key space (coreness values x windows) exceeds it"
  ) {
    val f = cliqueLadder()
    val (h, rr) = prepared(f, "case13b")
    val limit = 50
    val pairs = Vector(ResearcherPair(f.node("Q0"), f.node("Q1")))
    val runDir = mustComplete(
      h,
      rr,
      Windows,
      d => sparkConfig(d, pairs, driverRowLimit = limit, checkpointDir = checkpoint())
    )
    val m = runManifest(runDir)
    assertEquals(count(m, "coauthor-edges"), 6552L)
    // coreness 0..26 in each window
    val core = tableRecords[CorenessRecord](m, "coreness")
    assertEquals(
      core.groupBy(_.window).view.mapValues(_.map(_.coreness).toSet).toMap,
      Map(W1 -> (0 to 26).toSet, W2 -> (0 to 26).toSet)
    )
    assert(m.driverActions.forall(_.maxRows <= limit), m.driverActions.filter(_.maxRows > limit))
  }

  // ---- Parquet round trip back into core records ------------------------------------------------

  test(
    "P6-07 extra: Parquet round trip of exported tables back to core records via Contracts.read"
  ) {
    val f = rich()
    val (h, rr) = writeFixture(f, "roundtrip")
    val (r, a) = jobs19(
      h,
      rr,
      s = settings(pairs = richPairs(f), distanceSampleSize = 2),
      bridge = bridgeConfig(sampleSize = 4)
    )
    val summaries = SemanticSummariesJob.run(r.ctx, r.tables, r.collaboration.stats, a, r.ledger)
    val e = EndToEnd(
      r,
      a,
      summaries,
      Vector(("config-v1", "adv.conf", "adversarial")),
      bridgeConfig(sampleSize = 4)
    )
    val specs = RunOutputs.tables(e).map(s => s.name -> s).toMap
    val root = tempDir("roundtrip-out").resolve("run").toString

    def roundTrip[T](
        name: String
    )(using ScholarPickler.ReadWriter[T], Validator[T]): (Int, Boolean) = {
      val s = specs(name)
      val original = s.json.collect().toVector.map(readRecord[T])
      val w = ParquetExport.write(spark, s, root, 2, r.ledger)
      val back = ParquetExport
        .readJson(spark, w.path, s.partitionColumns)
        .collect()
        .toVector
        .map(readRecord[T])
      assertEquals(w.recordCount, original.size.toLong, name)
      (original.size, original.size == back.size && original.toSet == back.toSet)
    }
    // table -> (records, equal after the round trip). Tables chosen for Option[Double] (None and
    // repeating fractions such as 1/3), nested hops, maps and enums.
    val result = Map(
      "researcher-uncertainty" -> roundTrip[ResearcherUncertainty]("researcher-uncertainty"),
      "researcher-metrics" -> roundTrip[ResearcherMetrics]("researcher-metrics"),
      "coauthor-edges" -> roundTrip[CoauthorEdge]("coauthor-edges"),
      "path-evidence" -> roundTrip[PathEvidence]("path-evidence"),
      "drop-records" -> roundTrip[DropRecord]("drop-records"),
      "component-summaries" -> roundTrip[ComponentSummaryRecord]("component-summaries"),
      "distance-estimates" -> roundTrip[DistanceEstimateRecord]("distance-estimates"),
      "researcher-resolution" -> roundTrip[ResearcherResolution]("researcher-resolution")
    )
    assert(result.values.forall(_._2), result.filter(!_._2._2))
    assert(result.values.forall(_._1 > 0), result)
    // the F1 self-pair on d10 is in the drop records that went through Parquet
    assert(result("drop-records")._1 >= 3, result)
  }
}
