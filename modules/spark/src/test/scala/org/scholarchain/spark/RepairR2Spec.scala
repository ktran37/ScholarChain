package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.jobs.*

/** Repair R2 (findings F1 to F4 of P6-WO-07 and the driver-bound observation). Each test fails on
  * the code before the repair and passes after it.
  */
class RepairR2Spec extends SparkSuite {

  // most tests here (F1, F2 partitions, F3, F4) run the whole production pipeline (Pipeline.run
  // plus the analytics). Measured maxima: F3 13.625 s
  // (docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/), suite total 37.5 s
  // (Phase 17 attempt 2). Phase 17 attempt 1 failed F3 at 75.8 s on a sleeping host against the
  // 30 s default. 300 s is about 22 times the per-test maximum and 4 times the 75.8 s case.
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val W1 = TimeWindow(2000, 2005)

  // ---- F1: a counter key space bounded independently of the graph ---------------------------

  test(
    "F1: the coreness distribution counter is bucketed: 14 distinct corenesses run under driverRowLimit 10"
  ) {
    // cliques of 1..14 people, one paper each, all in 2001: coreness 0..13 (14 distinct values)
    val f = InputFixture()
    (1 to 14).foreach(i => f.work(s"k$i", 2001, (0 until i).map(j => s"${('A' + i).toChar}$j")*))
    val (r, a) = runAll(
      f,
      s = settings(driverRowLimit = 10, pairs = Vector(pair(f, "B0", "C0"))),
      bridge = bridgeConfig(sampleSize = 4)
    )
    val w1 = W1
    assertEquals(
      a.kcore.records.filter(_.window == w1).map(_.coreness).collect().toSet,
      (0 to 13).toSet
    )
    val k = r.ledger.jobCounters.find(_.job == KCoreJob.Job).get.counters
    // clique of size i has coreness i - 1: buckets 0 (1), 1 (1), 2 (1), 3-5 (3 cliques: 12 people), ...
    assertEquals(
      k.filter(_._1.startsWith("coreness/2000-2005/")),
      Map(
        "coreness/2000-2005/0" -> 1L,
        "coreness/2000-2005/1" -> 2L,
        "coreness/2000-2005/2" -> 3L,
        "coreness/2000-2005/3-5" -> (4L + 5L + 6L),
        "coreness/2000-2005/6-10" -> (7L + 8L + 9L + 10L + 11L),
        "coreness/2000-2005/11-50" -> (12L + 13L + 14L)
      )
    )
    assertEquals(k.get("maxCoreness/2000-2005"), Some(13L))
    assert(
      r.ledger.driverActions.forall(_.maxRows <= 10),
      r.ledger.driverActions.filter(_.maxRows > 10)
    )
  }

  private def pair(f: InputFixture, a: String, b: String) = ResearcherPair(f.node(a), f.node(b))

  // ---- F2: order-independent double aggregations ----------------------------------------------

  test("F2: ExactSum is order-independent where a floating-point sum is not") {
    val xs = Vector(0.1, 0.2, 0.3, 1.0 / 3, 2.0 / 7, 1e-17, 5.5)
    assertNotEquals((0.1 + 0.2) + 0.3, 0.1 + (0.2 + 0.3)) // the floating-point sum depends on order
    val sums = xs.permutations
      .take(200)
      .map(p => ExactSum.toDouble(p.map(ExactSum.of).reduce(ExactSum.add)))
      .toSet
    assertEquals(sums.size, 1)
    assertEqualsDouble(
      ExactSum.mean(Vector(1.5, 2.0, 1.0 / 3).map(ExactSum.of).reduce(ExactSum.add), 3L),
      23.0 / 18,
      1e-15
    )
  }

  // W1: diamond A-B, A-C, B-D, C-D; triangle D-E-F with pendant G; 4-clique H-I-J-K; isolated L;
  //     uncertain endpoints; an F1 self-pair. W2: A-D twice, H-A, triangle B-C-E (the case 12 shape).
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

  test("F2: window-summary means, PC and betweenness are identical with 1 and 8 partitions") {
    val f = rich()
    val (h, e) = f.write(tempDir("r2-f2"))
    def run(p: Int) = {
      val r = Pipeline.run(
        sc,
        h,
        e,
        graphConfig(),
        settings(graphPartitions = p, shufflePartitions = p, pairs = Vector(pair(f, "A", "G"))),
        1
      )
      val a = GraphAnalytics.run(sc, r, bridgeConfig(sampleSize = 5))
      val summaries = a.temporal.summaries.map(s =>
        (
          s.window.label,
          s.meanDistinctCoauthorCount,
          s.meanAverageCoauthorsPerPaper,
          s.meanMaximumCoauthorsOnOnePaper,
          s.meanParticipationCoefficient
        )
      )
      val bridges = a.bridges.records
        .map(b =>
          (b.researcherId, b.window.label, b.participationCoefficient, b.sampledBetweenness)
        )
        .collect()
        .toVector
        .sortBy(x => (x._1, x._2))
      (summaries, bridges)
    }
    val one = run(1)
    assertEquals(run(8), one)
    // W1 mean A_r over the 15 researchers with a W1 publication (exactly 27/15 in rationals)
    assert(one._1.head._3.isDefined)
  }

  // ---- F3, F4: end-to-end runs that must complete -----------------------------------------------

  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  /** Writes resolver-style `counters` into the fixture's resolver manifest (as a real resolver
    * does).
    */
  private def writeCounters(
      r: ResolutionRunInput,
      override0: Map[String, (Long, Long, Long)] = Map.empty
  ): Unit = {
    val p = Paths.get(r.runDir, "manifest.json")
    val m = ujson.read(Files.readString(p))
    val counters = ujson.Obj()
    ResolutionTask.values.foreach { task =>
      val ds = MatchOutcome.values.toVector.flatMap { o =>
        Files
          .readAllLines(Paths.get(r.decisionFiles(task).find(_.contains(s"outcome=$o/")).get))
          .size
          .toLong match {
          case n => Vector(o -> n)
        }
      }.toMap
      val (input, unresolved, conflict) =
        override0.getOrElse(
          task.toString,
          (ds.values.sum, ds(MatchOutcome.UNRESOLVED), ds(MatchOutcome.CONFLICT))
        )
      counters(task.toString) = ujson.Obj(
        "input" -> input.toDouble,
        "unresolved" -> unresolved.toDouble,
        "conflict" -> conflict.toDouble
      )
    }
    m("counters") = counters
    Files.writeString(p, ujson.write(m), UTF_8)
  }

  private def execute(h: HadoopRunInput, r: ResolutionRunInput, out: Path): Either[String, String] =
    AnalyticsRunner.execute(
      spark,
      Map(
        "--hadoop-run-dir" -> h.runDir,
        "--hadoop-format" -> "jsonl",
        "--resolution-run-dir" -> r.runDir,
        "--config" -> config("local-sample-application.conf"),
        "--spark-config" -> config("local-sample-spark-analytics.conf"),
        "--output-root" -> out.toString
      )
    )

  private def manifestOf(dir: String) =
    Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(dir, RunOutputs.RunManifestName)))
      .fold(vs => fail(vs.toString), identity)

  test(
    "F3: a resolver run with zero WORK decisions completes; WORK is disclosed with noDecisions"
  ) {
    val f = InputFixture()
      .work("w1", 2001, "A", "B")
      .work("w2", 2002, "B", "C") // no WORK link or decision
    val (h, r) = f.write(tempDir("r2-f3"))
    writeCounters(r)
    val dir = execute(h, r, tempDir("r2-f3-out")).fold(why => fail(why), identity)
    assert(Files.exists(Paths.get(dir, "_SUCCESS")))
    val work = manifestOf(dir).disclosures.resolutionRates.filter(_.task == ResolutionTask.WORK)
    // (scope prefix, denominator, noDecisions): from the resolver manifest and from the decisions read
    assertEquals(
      work
        .map(x =>
          (
            x.scope.takeWhile(_ != ' '),
            x.denominator,
            x.noDecisions,
            x.unresolvedRate,
            x.conflictRate
          )
        )
        .toSet,
      Set(("resolver", 0L, true, 0.0, 0.0), ("decisions", 0L, true, 0.0, 0.0))
    )
  }

  test("F3: an invalid disclosure is refused by the preflight before ANY output is written") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r2-f3b"))
    // a resolver manifest whose WORK counts are inconsistent (5 unresolved of 1 decision)
    writeCounters(r, Map("WORK" -> (1L, 5L, 0L)))
    val out = tempDir("r2-f3b-out")
    val e = intercept[IllegalStateException](execute(h, r, out))
    assert(e.getMessage.contains("preflight refused"), e.getMessage)
    // nothing at all was written: no run directory, so a rerun needs no new --attempt
    assertEquals(Files.list(out).count(), 0L)
  }

  test("F4: a completely empty input (no works, empty resolver run) completes with empty outputs") {
    val f = InputFixture()
    val (h, r) = f.write(tempDir("r2-f4"))
    writeCounters(r)
    val dir = execute(h, r, tempDir("r2-f4-out")).fold(why => fail(why), identity)
    assert(Files.exists(Paths.get(dir, "_SUCCESS")))
    val m = manifestOf(dir)
    Vector(
      "researchers",
      "works",
      "authored",
      "coauthor-edges",
      "researcher-metrics",
      "communities"
    ).foreach(t => assertEquals(m.outputs.find(_.name == t).get.recordCount, 0L, t))
    // the only summaries: one COLLABORATION_PATH per benchmark query (3 pairs x 3 windows), each
    // ENDPOINT_NOT_IN_GRAPH
    assertEquals(m.outputs.find(_.name == "semantic-summaries").get.recordCount, 9L)
    assertEquals(m.outputs.find(_.name == "path-evidence").get.recordCount, 9L)
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
    assert(
      m.disclosures.resolutionRates.filter(_.task == ResolutionTask.WORK).forall(_.noDecisions)
    )
  }

  test("F4: two different identity-link policy versions are still refused") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r2-f4b"))
    val file = Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY))
    val lines = Files.readAllLines(file).toArray(Array.empty[String]).toVector
    val first = Contracts.read[CanonicalLink](lines.head).toOption.get
    val other = first.copy(
      policyVersion = "researcher-identity-policy/9",
      linkId = StableIds
        .canonicalLinkId(
          first.task,
          first.canonicalId,
          first.memberId,
          "researcher-identity-policy/9"
        )
        .toOption
        .get
    )
    Files.writeString(
      file,
      (Contracts.write(other).toOption.get +: lines.tail).map(_ + "\n").mkString,
      UTF_8
    )
    val e = intercept[InputException](
      Pipeline.run(sc, h, r, graphConfig(), settings(), 1, Some("fallback/1"))
    )
    assert(e.getMessage.contains("several identity policy versions"), e.getMessage)
  }

  // ---- driver bound -------------------------------------------------------------------------------

  test("driver bound: countByKey and takeAll bring at most driverRowLimit rows, as recorded") {
    val l = new Ledger(5)
    assertEquals(
      l.countByKey("t", sc.parallelize((1 to 5).map(i => s"k$i"), 3), "five keys").size,
      5
    )
    intercept[IllegalStateException](
      l.countByKey("t", sc.parallelize((1 to 6).map(i => s"k$i"), 3), "six keys")
    )
    assertEquals(l.takeAll("t", sc.parallelize(1 to 5, 2), "five rows").size, 5)
    intercept[IllegalStateException](l.takeAll("t", sc.parallelize(1 to 6, 2), "six rows"))
    // every bounded take is preceded by a COUNT, and no recorded action exceeds the limit
    val kinds = l.driverActions.map(_.action)
    assertEquals(kinds.take(2), Vector(DriverActionKind.COUNT, DriverActionKind.TAKE))
    assert(l.driverActions.forall(_.maxRows <= 5))
  }
}
