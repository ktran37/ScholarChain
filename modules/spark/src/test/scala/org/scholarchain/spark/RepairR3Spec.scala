package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.core.config.{BridgeConfig, ResearcherPair}
import org.scholarchain.spark.jobs.*

/** Repair R3 (code review round 1, findings 1, 2, 3, 4, 5, 9 and 11). Each test fails on the code
  * before the repair and passes after it.
  */
class RepairR3Spec extends SparkSuite {

  // the production-path tests run the whole pipeline two or three times
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val W1 = TimeWindow(2000, 2005)

  private def pair(f: InputFixture, a: String, b: String) = ResearcherPair(f.node(a), f.node(b))

  // ---- finding 1 --------------------------------------------------------------------------------

  test("finding 1: bridge sampleSize or randomSeed changes the run ID and configHash") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r3-1"))
    def extras(b: BridgeConfig) =
      Map("bridge" -> ScholarPickler.write(b), "entityResolution.policyVersion" -> "er-v1")
    def ids(b: BridgeConfig) = {
      val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1, None, extras(b))
      (p.ctx.sparkRunId, p.configDigest)
    }
    val base = ids(bridgeConfig(sampleSize = 64))
    assertEquals(ids(bridgeConfig(sampleSize = 64)), base)
    val bySize = ids(bridgeConfig(sampleSize = 8))
    val bySeed = ids(BridgeConfig("approxBetweenness", 64, 10, 43L))
    assert(bySize._1 != base._1 && bySize._2 != base._2, (base, bySize))
    assert(bySeed._1 != base._1 && bySeed._2 != base._2, (base, bySeed))
  }

  // ---- shared end-to-end helpers ------------------------------------------------------------------

  private def config(name: String) =
    Paths.get(getClass.getResource(s"/config/$name").toURI).toString

  /** Resolver-style `counters` and `policies` (thresholds chosen to differ from config-v1\'s). */
  private def writeResolverManifest(r: ResolutionRunInput, accept: Double, reject: Double): Unit = {
    val p = Paths.get(r.runDir, "manifest.json")
    val m = ujson.read(Files.readString(p))
    val counters = ujson.Obj()
    val policies = ujson.Obj()
    ResolutionTask.values.foreach { task =>
      def n(o: MatchOutcome) =
        Files
          .readAllLines(Paths.get(r.decisionFiles(task).find(_.contains(s"outcome=$o/")).get))
          .size
          .toDouble
      counters(task.toString) = ujson.Obj(
        "input" -> MatchOutcome.values.map(n).sum,
        "unresolved" -> n(MatchOutcome.UNRESOLVED),
        "conflict" -> n(MatchOutcome.CONFLICT)
      )
      policies(task.toString) = ujson.Obj(
        "version" -> s"${task.toString.toLowerCase}-fixture-policy/7",
        "status" -> "UNCALIBRATED",
        "thresholds" -> ujson.Obj("accept" -> accept, "reject" -> reject)
      )
    }
    m("counters") = counters
    m("policies") = policies
    Files.writeString(p, ujson.write(m), UTF_8)
  }

  private def execute(h: HadoopRunInput, r: ResolutionRunInput, out: Path): String =
    AnalyticsRunner
      .execute(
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
      .fold(why => fail(why), identity)

  private def manifestText(dir: String) =
    Files.readString(Paths.get(dir, RunOutputs.RunManifestName))
  private def manifestOf(dir: String) =
    Contracts.read[SparkRunManifest](manifestText(dir)).fold(vs => fail(vs.toString), identity)

  // ---- finding 1 through the production path (R8, review round 2 finding 3) ---------------------

  /** The sample `config-v1` with its bridge block's `from` text replaced by `to`, and the sample
    * Spark configuration with `checkpointDir` set to `checkpoint`, written to a fresh directory.
    */
  private def configs(from: String, to: String, checkpoint: Path): (String, String) = {
    val dir = tempDir("r8-config")
    val main = Files.readString(Paths.get(config("local-sample-application.conf")), UTF_8)
    assert(main.contains(from), s"'$from' not in the sample config-v1")
    val sparkConf =
      Files.readString(Paths.get(config("local-sample-spark-analytics.conf")), UTF_8)
    val cp = """checkpointDir = "target/spark-checkpoints""""
    assert(sparkConf.contains(cp), "sample checkpointDir not found")
    val m = dir.resolve("application.conf")
    val sp = dir.resolve("spark-analytics.conf")
    Files.writeString(m, main.replace(from, to), UTF_8)
    Files.writeString(sp, sparkConf.replace(cp, s"""checkpointDir = "$checkpoint""""), UTF_8)
    (m.toString, sp.toString)
  }

  private def executeWith(
      h: HadoopRunInput,
      r: ResolutionRunInput,
      conf: (String, String)
  ): SparkRunManifest = {
    val dir = AnalyticsRunner
      .execute(
        spark,
        Map(
          "--hadoop-run-dir" -> h.runDir,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> r.runDir,
          "--config" -> conf._1,
          "--spark-config" -> conf._2,
          "--output-root" -> tempDir("r8-out").toString
        )
      )
      .fold(why => fail(why), identity)
    manifestOf(dir)
  }

  test(
    "finding 1 end to end (AnalyticsRunner.configExtras): only bridge randomSeed or sampleSize changes, same checkpointDir"
  ) {
    val f = InputFixture().work("w1", 2001, "A", "B").work("w2", 2002, "B", "C")
    val (h, r) = f.write(tempDir("r8-3"))
    val cp = tempDir("r8-3-checkpoints")
    val base = executeWith(h, r, configs("randomSeed = 42", "randomSeed = 42", cp))
    val seed = executeWith(h, r, configs("randomSeed = 42", "randomSeed = 43", cp))
    val size = executeWith(h, r, configs("sampleSize = 64", "sampleSize = 8", cp))
    assertEquals(seed.seeds.get("bridge.randomSeed"), Some(43L))
    // the same checkpointDir in all three runs
    Vector(base, seed, size).foreach(m =>
      assertEquals(
        m.inputs.find(_.name == RunOutputs.CheckpointInputName).map(_.path),
        Some(cp.toString)
      )
    )
    assert(seed.runId != base.runId && seed.configHash != base.configHash, (base.runId, seed.runId))
    assert(size.runId != base.runId && size.configHash != base.configHash, (base.runId, size.runId))
  }

  test(
    "checkpointDir is a scratch path: runs differing only in it share the run ID and configHash"
  ) {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r8-cp"))
    val (cpA, cpB) = (tempDir("r8-cp-a"), tempDir("r8-cp-b"))
    val a = executeWith(h, r, configs("randomSeed = 42", "randomSeed = 42", cpA))
    val b = executeWith(h, r, configs("randomSeed = 42", "randomSeed = 42", cpB))
    assertEquals((a.runId, a.configHash), (b.runId, b.configHash))
    // still recorded: the checkpoint entry names each run's own directory
    def cp(m: SparkRunManifest) = m.inputs.find(_.name == RunOutputs.CheckpointInputName).get
    assertEquals((cp(a).path, cp(b).path), (cpA.toString, cpB.toString))
    assert(cp(a).contentHash != cp(b).contentHash)
  }

  /** x1 (2001) and x2 (2002): A B, raised as a WORK CONFLICT pair (an ACM/IEEE twin); y (2003): A
    * C.
    */
  private def twins() = InputFixture()
    .work("x1", 2001, "A", "B")
    .work("x2", 2002, "A", "B")
    .work("y", 2003, "A", "C")
    .conflictWorks("x1", "x2")

  // ---- findings 2 and 3 -------------------------------------------------------------------------

  test(
    "finding 2: thresholds and policies come from the resolver manifest; no sample-specific text"
  ) {
    val f = twins()
    val (h, r) = f.write(tempDir("r3-2"))
    writeResolverManifest(r, 0.77, 0.22)
    val dir = execute(h, r, tempDir("r3-2-out"))
    val m = manifestOf(dir)
    val t = m.disclosures.thresholdSensitivity
    // (expected fragment) -> present
    Vector(
      "RESEARCHER_IDENTITY: policy researcher_identity-fixture-policy/7, status UNCALIBRATED, accept threshold 0.77, reject threshold 0.22",
      "WORK: policy work-fixture-policy/7, status UNCALIBRATED, accept threshold 0.77, reject threshold 0.22",
      s"source: ${r.runDir}/manifest.json policies",
      "RESEARCHER_IDENTITY: 0 of 0 PROBABILISTIC decisions accepted"
    ).foreach(x => assert(t.contains(x), s"missing '$x' in: $t"))
    // the config-v1 thresholds (0.93, 0.35) are not what the inputs were decided with
    assert(!t.contains("0.93") && !t.contains("0.35"), t)
    // no fact of the real sample in a fixture run's manifest
    val text = manifestText(dir)
    Vector(
      "doi:10.1109/dac.2005.193824",
      "doi:10.1145/1065579.1065662",
      "only distance-2 benchmark path",
      "Phase 5 work misses",
      "0.80",
      "103/103"
    ).foreach(x => assert(!text.contains(x), s"sample-specific '$x' in the manifest"))
    // the limitation states this run's own numbers: 1 WORK CONFLICT decision, both records selected,
    // the A-B edge of 2000-2005 rests on both records
    val first = m.knownLimitations.head
    assert(
      first.contains(
        "raised 1 WORK decision(s) as CONFLICT; they join 1 distinct pair(s) of two different works of this run"
      ),
      first
    )
    assert(first.contains("1 coauthor edge(s) rest on both records"), first)
  }

  test("finding 2: a resolver manifest without policies says the values are not available") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, r) = f.write(tempDir("r3-2b"))
    val dir = execute(h, r, tempDir("r3-2b-out"))
    val t = manifestOf(dir).disclosures.thresholdSensitivity
    assert(t.contains("RESEARCHER_IDENTITY: policy not available in the resolver run manifest"), t)
    assert(t.contains("WORK: policy not available in the resolver run manifest"), t)
  }

  test(
    "finding 2: benchmark paths through both records of a CONFLICT pair are counted from the data"
  ) {
    val f = twins()
    val (r, a) = runAll(
      f,
      s = settings(pairs = Vector(pair(f, "B", "C"))),
      bridge = bridgeConfig(sampleSize = 4)
    )
    val s = SemanticSummariesJob.run(r.ctx, r.tables, r.collaboration.stats, a, r.ledger)
    val e = EndToEnd(
      r,
      a,
      s,
      Vector(("config-v1", "fixture.conf", "fixture")),
      bridgeConfig(sampleSize = 4)
    )
    // B -> A -> C in 2000-2005: hop B-A rests on x1 and x2 (both records), hop A-C on y
    assertEquals(
      (
        e.facts.workConflictDecisions,
        e.facts.workConflictPairsSelected,
        e.facts.edgesOnConflictPairs,
        e.facts.pathsOnConflictPairs.size
      ),
      (1L, 1L, 1L, 1)
    )
    val path =
      a.paths.evidence.collect().find(p => p.window == W1 && p.status == PathStatus.FOUND).get
    assertEquals(e.facts.pathsOnConflictPairs, Vector(path.pathId))
  }

  test(
    "finding 2: a CONFLICT endpoint that is a non-selected copy is mapped to its work; same-work pairs are not counted"
  ) {
    // real-data shape: the resolver pairs the DBLP copy of x1 (not selected) with x2; a second
    // decision pairs two records of one work ID (x1 and its copy) and is not a pair of two works
    val f = InputFixture()
      .work("x1", 2001, "A", "B")
      .otherSourceCopy("x1", "A", "B")
      .work("x2", 2002, "A", "B")
      .work("y", 2003, "A", "C")
      .conflictWorks("x1@dblp", "x2")
      .conflictWorks("x1", "x1@dblp")
    val (r, a) = runAll(f, bridge = bridgeConfig(sampleSize = 4))
    val s = SemanticSummariesJob.run(r.ctx, r.tables, r.collaboration.stats, a, r.ledger)
    val e = EndToEnd(
      r,
      a,
      s,
      Vector(("config-v1", "fixture.conf", "fixture")),
      bridgeConfig(sampleSize = 4)
    )
    assertEquals(
      (
        e.facts.workConflictDecisions,
        e.facts.workConflictPairsSelected,
        e.facts.edgesOnConflictPairs
      ),
      (2L, 1L, 1L)
    )
  }

  test(
    "finding 3 (R8 review round 2 finding 1): every MetricSupport entry names both the identity and the work partition"
  ) {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (_, r) = f.write(tempDir("r3-3"))
    val support =
      RunOutputs.metricSupport(spark, r).map(m => m.metric -> m.supportingPartition).toMap
    // every metric of the run, counting AND structural: an accepted WORK link picks the
    // representative record, so C_r and the graph structure depend on work-link precision too
    val required = Vector(
      "publicationCount",
      "distinctCoauthorCount",
      "totalCoauthorOccurrences",
      "averageCoauthorsPerPaper",
      "maximumCoauthorsOnOnePaper",
      "weightedDegree",
      "jointPublicationCount",
      "componentId",
      "componentSize",
      "communityId",
      "communitySize",
      "crossCommunityDegree",
      "participationCoefficient",
      "sampledBetweenness",
      "coreness",
      "pathDistance",
      "distanceEstimate",
      "temporalChange"
    )
    required.foreach { m =>
      val p = support.get(m)
      assert(p.isDefined, s"$m: no MetricSupport entry")
      assert(
        p.get.contains("CALIBRATION / RESEARCHER_IDENTITY") && p.get.contains("CALIBRATION / WORK"),
        s"$m: ${p.get}"
      )
    }
    // nothing listed that names only one partition
    assertEquals(support.keySet -- required.toSet, Set.empty[String])
    val ms = RunOutputs.metricSupport(spark, r)
    assert(ms.forall(_.statement.contains("not an input of this run")))
    assert(ms.forall(_.statement.contains("also depends on work-link precision")))
  }

  // ---- finding 4 --------------------------------------------------------------------------------

  test(
    "finding 4: UNRESOLVED and CONFLICT decisions and non-LINKED links pass through byte for byte"
  ) {
    // u: an UNRESOLVED link and decision; c: a CONFLICTED link and CONFLICT decision; s: a SINGLETON
    val f = twins().work("z", 2004, "A", "u:X", "c:Y", "s:Z")
    val (h, r) = f.write(tempDir("r3-4"))
    writeResolverManifest(r, 0.8, 0.3)
    val dir = execute(h, r, tempDir("r3-4-out"))
    def lines(file: String) =
      Files.readAllLines(Paths.get(file)).asScala.toVector.filter(_.trim.nonEmpty)
    def written(table: String, task: ResolutionTask) = {
      val d = Paths.get(dir, table, s"task=$task")
      Files
        .list(d)
        .iterator()
        .asScala
        .toVector
        .filter(_.getFileName.toString.startsWith("part-"))
        .sorted
        .flatMap(p => lines(p.toString))
    }
    for (task <- ResolutionTask.values) {
      def src(o: MatchOutcome) = lines(r.decisionFiles(task).find(_.contains(s"outcome=$o/")).get)
      assertEquals(
        written("resolution-unresolved-decisions", task),
        src(MatchOutcome.UNRESOLVED),
        s"$task unresolved"
      )
      assertEquals(
        written("resolution-conflict-decisions", task),
        src(MatchOutcome.CONFLICT),
        s"$task conflict"
      )
      val nonLinked = lines(r.linksFile(task)).filter(l =>
        Contracts.read[CanonicalLink](l).exists(_.linkStatus != LinkStatus.LINKED)
      )
      assertEquals(written("resolution-non-linked-links", task), nonLinked, s"$task links")
    }
    // the fixture has 1 UNRESOLVED and 1 CONFLICT identity decision, 1 CONFLICT work decision, 3 non-LINKED links
    val m = manifestOf(dir)
    val outputs = m.outputs.map(o => o.name -> (o.recordCount, o.format)).toMap
    assertEquals(outputs("resolution-unresolved-decisions"), (1L, OutputFormat.JSON_LINES))
    assertEquals(outputs("resolution-conflict-decisions"), (2L, OutputFormat.JSON_LINES))
    assertEquals(outputs("resolution-non-linked-links"), (3L, OutputFormat.JSON_LINES))
    val load = Contracts
      .read[LoadManifest](Files.readString(Paths.get(dir, RunOutputs.LoadManifestName)))
      .toOption
      .get
    assert(
      Vector(
        "resolution-unresolved-decisions",
        "resolution-conflict-decisions",
        "resolution-non-linked-links"
      ).forall(n =>
        load.entries.exists(e =>
          e.target == LoadTarget.S3 && e.name == n && e.format == OutputFormat.JSON_LINES
        )
      )
    )
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
    // finding 11: _spark-metrics.json reports the data files actually written per table
    val metrics = ujson.read(Files.readString(Paths.get(dir, "_spark-metrics.json")))
    assertEquals(
      metrics("outputFiles")("resolution-conflict-decisions").num.toInt,
      2
    ) // one per task
    val edgesFiles = Files
      .walk(Paths.get(dir, "coauthor-edges"))
      .iterator()
      .asScala
      .count(p => p.getFileName.toString.startsWith("part-"))
    assertEquals(metrics("outputFiles")("coauthor-edges").num.toInt, edgesFiles)
  }

  // ---- finding 5 --------------------------------------------------------------------------------

  test(
    "finding 5: a position whose link cannot be used keeps its singleton node, AUTHORED row and pairs"
  ) {
    // rj 2002: A r:Q (Q's LINKED link has no ACCEPTED decision)
    val f = InputFixture().work("rj", 2002, "A", "r:Q").work("w2", 2003, "A", "B")
    val r = runFixture(f)
    val q = f.singleton("rj", 1)
    assertEquals(statusOf(r).get(q), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(r.tables.authored.filter(_.researcherId == q).count(), 1L)
    assert(
      r.graph.edges.collect().exists(e => Set(e.researcherA, e.researcherB) == Set(q, f.node("A")))
    )
    assertEquals(droppedByReason(r).get("INTEGRITY/LINKED_WITHOUT_ACCEPTED_DECISION"), Some(1L))
    assertEquals(droppedByReason(r).get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- finding 9 --------------------------------------------------------------------------------

  test("finding 9: dated work outside every configured window is counted, not silent") {
    // windows 2000-2005 and 2006-2010; o: 2011 (outside both), w: 2001
    val f = InputFixture().work("o", 2011, "A", "B").work("w", 2001, "A", "C")
    val r = runFixture(f)
    val l = r.ledger
    // counter -> expected
    assertEquals(
      Map(
        "worksOutsideEveryWindow" -> l
          .counterValue(CanonicalTablesJob.Job, "worksOutsideEveryWindow"),
        "pairsOutsideEveryWindow" -> l
          .counterValue(CoauthorGraphJob.Job, "pairsOutsideEveryWindow"),
        "authoredOutsideEveryWindow" -> l
          .counterValue(CollaborationStatsJob.Job, "authoredOutsideEveryWindow")
      ),
      Map(
        "worksOutsideEveryWindow" -> 1L,
        "pairsOutsideEveryWindow" -> 1L,
        "authoredOutsideEveryWindow" -> 2L
      )
    )
  }
}
