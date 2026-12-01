package org.scholarchain.hadoop

import java.nio.file.{Files, Path, Paths}

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** The pipeline driver over the committed samples, executed with the HARNESS executor (Hadoop task
  * contexts, real mapper/reducer/partitioner/comparator classes, SIMULATED in-memory shuffle). This
  * is NOT a MapReduce run; `LocalJobRunnerSpec` runs the same driver through the local job runner
  * using the required `hadoop-mapreduce-client-common` dependency.
  */
class PipelineSpec extends munit.FunSuite {
  import PipelineChecks.*

  private val inputs: Map[String, String] = Map(
    "dblp" -> TestSupport.dblpSample.toString,
    "openalex-works" -> TestSupport
      .dataset("samples/openalex/openalex-works-sample.jsonl")
      .toString,
    "openalex-authors" -> TestSupport
      .dataset("samples/openalex/openalex-authors-sample.jsonl")
      .toString,
    "crossref-works" -> TestSupport
      .dataset("samples/crossref/crossref-works-sample.jsonl")
      .toString,
    "orcid-xml" -> (TestSupport.dataset("samples/orcid").toString +
      "/orcid-synthetic-9999-0000-0000-00*.xml")
  )

  private def config(
      out: Path,
      attempt: Int,
      reducers: Int = 3,
      maxTeam: Int = 100,
      maxBlock: Int = 500
  ): RunConfig =
    rc(out, attempt, reducers, inputs).copy(maxTeamSize = maxTeam, maxBlockSize = maxBlock)

  private def runPipeline(
      c: RunConfig,
      split: Long = 20000L
  ): Either[String, PipelineResult] =
    PipelineDriver.run(smallSplits(new Configuration(), split), c, HarnessExecutor)

  private def dirOf(c: RunConfig): Path = Paths.get(PipelineDriver.runDir(c))

  private lazy val main: (RunConfig, PipelineResult) = {
    val c = config(TestSupport.tempDir("pipe-main"), 1)
    (c, runPipeline(c).fold(e => throw new AssertionError(e), identity))
  }

  private def seq(c: RunConfig, stream: String) = OutputReader.sequence(dirOf(c), stream)
  private def txt(c: RunConfig, stream: String) = OutputReader.lines(dirOf(c), stream)

  test("layout: every export stream has part files, then _run-manifest.json and _SUCCESS") {
    val (c, r) = main
    val d = dirOf(c)
    assert(!r.alreadyComplete)
    assert(Files.exists(d.resolve("_SUCCESS")))
    assert(Files.exists(d.resolve("_run-manifest.json")))
    List(
      "works",
      "mentions",
      "teams",
      "author-papers",
      "pair-candidates",
      "match-candidates",
      "topics",
      "institutions",
      "identifier-links",
      "enrichment",
      "rejects",
      "work-topic-links",
      "venues",
      "selected-works"
    ).foreach { s =>
      val files = OutputReader.files(d, s)
      assert(files.nonEmpty, s"no part files in $s")
      assert(files.forall(_.startsWith("part-")), s"$s: ${files.mkString(",")}")
    }
    // job directories stay as the audit trail, each with its own manifest
    List("dblp-extract", "source-normalize", "identifier-join", "blocking", "team-pair").foreach {
      j =>
        assert(Files.exists(d.resolve(j).resolve("_SUCCESS")), j)
        assert(Files.exists(d.resolve(j).resolve("_job-manifest.json")), j)
    }
    // entity streams are BLOCK-compressed gzip SequenceFiles, audit streams gzip text
    assertEquals(OutputReader.sequenceInfo(d, "teams"), (true, "GzipCodec"))
    assertEquals(OutputReader.sequenceInfo(d, "match-candidates"), (true, "GzipCodec"))
    assert(OutputReader.files(d, "rejects").forall(_.endsWith(".gz")))
  }

  test("exports hold every row of the upstream jobs (works 73+85, mentions 187+313, ...)") {
    val (c, _) = main
    assertEquals(seq(c, "works").size, 73 + 85)
    assertEquals(seq(c, "mentions").size, 187 + 313)
    assertEquals(seq(c, "enrichment").size, 30)
    assertEquals(seq(c, "work-topic-links").size, 120)
    assertEquals(seq(c, "topics").size, 101)
    assertEquals(seq(c, "institutions").size, 239)
    assertEquals(txt(c, "rejects").size, 3) // the three dblpnote stubs
    // the export parts are named after their job and stream
    assert(OutputReader.files(dirOf(c), "works").exists(_.startsWith("part-dblp-extract-works-")))
    assert(
      OutputReader.files(dirOf(c), "works").exists(_.startsWith("part-source-normalize-works-"))
    )
  }

  /** Independent expectation from the exported works: one winner per work ID (most authors, then
    * source ID), team of n authors, n*(n-1)/2 pairs when 2 <= n <= max.
    */
  private def winners(c: RunConfig): Vector[WorkRecord] =
    checkWorks(seq(c, "works")).toVector
      .groupBy(_.workId)
      .values
      .map(_.minBy(w => (-w.authors.size, w.source.id)))
      .toVector

  test("teams, author-papers and pairs equal the hand formula over the exported works") {
    val (c, r) = main
    val ws = winners(c)
    val withAuthors = ws.filter(_.authors.nonEmpty)
    assertEquals(seq(c, "teams").size, withAuthors.size)
    // one selected representation per work ID, and the blocking job read exactly those
    assertEquals(seq(c, "selected-works").map(_._1).sorted, ws.map(_.workId).sorted)
    assertEquals(
      r.jobs.find(_.jobName == "blocking").get.counters("INPUT_RECORDS"),
      ws.size.toLong
    )
    assertEquals(seq(c, "author-papers").size, withAuthors.map(_.authors.size).sum)
    val expectedPairs = withAuthors.map(w => w.authors.size.toLong * (w.authors.size - 1) / 2).sum
    assertEquals(seq(c, "pair-candidates").size.toLong, expectedPairs)
    val team = r.jobs.find(_.jobName == "team-pair").get.counters
    assertEquals(team("EMITTED_PAIRS"), expectedPairs)
    assertEquals(team.getOrElse("OVERSIZED_TEAM", 0L), 0L)
    assertEquals(r.observed.maxTeamSize, withAuthors.map(_.authors.size).max)
    assertEquals(
      r.observed.largestPairExpansion,
      withAuthors.map(w => w.authors.size.toLong * (w.authors.size - 1) / 2).max
    )
    // every row reads back through Contracts.read and keys are consistent
    seq(c, "teams").foreach { (k, v) =>
      val t = Contracts.read[PublicationTeam](v).fold(vs => fail(vs.toString), identity)
      assertEquals(k, t.workId)
    }
    seq(c, "author-papers").foreach { (k, v) =>
      val a = Contracts.read[AuthorshipRecord](v).fold(vs => fail(vs.toString), identity)
      assertEquals(k, s"${a.mentionId}|${a.workId}")
    }
    val positions = seq(c, "author-papers").map { (_, v) =>
      val a = Contracts.read[AuthorshipRecord](v).toOption.get
      val position =
        AuthorPosition.fromOrdinal(a.authorOrdinal).fold(v => fail(v.toString), identity)
      (a.workId, a.researcherId) -> position
    }.toMap
    seq(c, "pair-candidates").foreach { (_, v) =>
      val pair = Contracts.read[CoauthorPairCandidate](v).fold(vs => fail(vs.toString), identity)
      assertEquals(pair.authorPositionA, positions((pair.workId, pair.researcherA)))
      assertEquals(pair.authorPositionB, positions((pair.workId, pair.researcherB)))
    }
  }

  test("match candidates and identifier links read back; DOI links equal the multi-source DOIs") {
    val (c, r) = main
    val cands = seq(c, "match-candidates").map { (k, v) =>
      val m = Contracts.read[MatchCandidate](v).fold(vs => fail(vs.toString), identity)
      assertEquals(k, m.candidateId)
      m
    }
    assert(cands.nonEmpty)
    assertEquals(
      cands.size.toLong,
      r.jobs.find(_.jobName == "blocking").get.counters("MATCH_CANDIDATES_EMITTED")
    )
    assertEquals(cands.map(_.candidateId).distinct.size, cands.size)
    val links = seq(c, "identifier-links").map((_, v) => ujson.read(v))
    val doiLinks = links.filter(_("scheme").str == "doi")
    val sharedDois = checkWorks(seq(c, "works"))
      .filter(_.doi.isDefined)
      .groupBy(_.doi.get)
      .count((_, ws) => ws.map(_.source).distinct.size >= 2)
    assertEquals(doiLinks.size, sharedDois)
    assert(sharedDois > 0)
    assert(links.forall(_("linkSchemaVersion").str == "identifier-link-v1"))
  }

  test("run manifest: job graph, counters, input sha256, partition counts, observed maxima") {
    val (c, r) = main
    val m = ujson.read(Files.readString(dirOf(c).resolve("_run-manifest.json")))
    assertEquals(m("manifestSchemaVersion").str, "run-manifest-v1")
    assertEquals(m("runId").str, c.runId)
    // F4: a harness result must be recognisable as such in the run and every job manifest
    assertEquals(m("executor").str, "in-memory-harness")
    assertEquals(m("executor").str, HarnessExecutor.name)
    assert(HarnessExecutor.name != HadoopExecutor.name)
    assertEquals(HadoopExecutor.name, "hadoop-job-runner")
    m("jobGraph").arr.foreach { j =>
      val jm = ujson.read(
        Files.readString(
          dirOf(c).resolve(j("job").str).resolve("_job-manifest.json")
        )
      )
      assertEquals(jm("executor").str, "in-memory-harness", j("job").str)
    }
    assertEquals(
      m("jobGraph").arr.map(_("job").str).toVector,
      // P04-LATE-02: the block-size pre-pass runs just before blocking
      Vector(
        "dblp-extract",
        "source-normalize",
        "identifier-join",
        "team-pair",
        "block-size",
        "blocking"
      )
    )
    assertEquals(m("ruleVersions")("blocking").str, BlockingLogic.RuleVersion)
    val dblpInput = m("sourceInputs").arr.find(_("name").str == "dblp").get
    assertEquals(
      dblpInput("sha256").str,
      "7c74327ae5b507746a8ce5cb5a5cb0795540ce21228063bc68aa50f1cc4a27e8"
    )
    assertEquals(m("partitionCounts")("team-pair").num, 3.0)
    assertEquals(
      m("jobGraph").arr.find(_("job").str == "dblp-extract").get("counters")("ACCEPTED").num,
      73.0
    )
    assertEquals(m("outputs")("works")("sources").arr.size, 2)
    assertEquals(m("observed")("maxTeamSize").num, r.observed.maxTeamSize.toDouble)
    assert(m("variable")("elapsedMillisTotal").num >= 0)
    assertEquals(m("config")("maxBlockSize").num, 500.0)
    // timings are only under "variable"
    assert(!ujson.write(m("jobGraph")).contains("elapsed"))
    // sample-run record for the Stage B report (build output, not a committed file)
    val keep = TestSupport.repoRoot.resolve("modules/hadoop/target/sample-run")
    Files.createDirectories(keep)
    Files.writeString(keep.resolve("_run-manifest.json"), ujson.write(m, indent = 2))
    println(s"SAMPLE-RUN observed: ${ujson.write(m("observed"))}")
    val cs = txt(c, "conflicts").map(ujson.read(_))
    println(
      "SAMPLE-RUN conflicts by kind: " + cs
        .map(j => J.str(j, "kind").getOrElse("same-id-different-content:" + j("stream").str))
        .groupBy(identity)
        .view
        .mapValues(_.size)
        .toMap
        .toSeq
        .sortBy(_._1)
        .mkString(", ")
    )
    println(
      "SAMPLE-RUN identifier conflicts: " + cs
        .filter(j => J.str(j, "kind").isDefined && j("stream").str == "identifier-links")
        .map(j => s"${j("id").str} ${j("entityType").str} ${j("entityIds")}")
        .mkString(" | ")
    )
    println(
      s"SAMPLE-RUN counters: ${ujson.write(ujson.Obj.from(m("jobGraph").arr.map(j => j("job").str -> j("counters"))))}"
    )
  }

  test(
    "determinism: two runs (other run id, root, reducers, split size) have equal logical output"
  ) {
    def logicalAll(c: RunConfig) = {
      val root = c.outputRoot
      def norm(s: String) = s.replace(root, "<ROOT>").replace(c.runId, "<RUN>")
      val d = dirOf(c)
      val exports = PipelineDriver.ExportMap.map(_._1)
      exports.map { s =>
        if (PipelineDriver.TextExports(s))
          s -> (Vector.empty[(String, String)], OutputReader.lines(d, s).map(norm).sorted)
        else
          s -> (
            OutputReader.sequence(d, s).map((k, v) => (norm(k), norm(v))).sorted,
            Vector.empty[String]
          )
      }
    }
    val a = main._1
    val b = config(TestSupport.tempDir("pipe-b"), 2, reducers = 2)
    runPipeline(b, 7000L).fold(e => fail(e), identity)
    assertNotEquals(a.runId, b.runId)
    val la = logicalAll(a)
    val lb = logicalAll(b)
    la.zip(lb).foreach { (x, y) =>
      assertEquals(x._1, y._1)
      assertEquals(x._2._1.size, y._2._1.size, s"${x._1} sequence rows")
      assertEquals(x._2._2.size, y._2._2.size, s"${x._1} text rows")
    }
    assertEquals(la, lb)
    // the manifest apart from run id, paths and timings is equal as well
    def manifestCore(c: RunConfig) = {
      val m = ujson.read(Files.readString(dirOf(c).resolve("_run-manifest.json")))
      val jobs = m("jobGraph").arr.map(j => j("job").str -> ujson.write(j("counters")))
      (jobs.toVector, ujson.write(m("observed")))
    }
    assertEquals(manifestCore(a), manifestCore(b))
  }

  test("oversized teams (maxTeamSize 3): pairs withheld, explicit overflow lines, team rows kept") {
    val c = config(TestSupport.tempDir("pipe-team"), 3, maxTeam = 3)
    val r = runPipeline(c).fold(e => fail(e), identity)
    val ws = winners(c).filter(_.authors.nonEmpty)
    val over = ws.filter(_.authors.size > 3)
    assert(over.nonEmpty)
    assertEquals(seq(c, "teams").size, ws.size) // every team is still written
    val ov = txt(c, "overflow").map(ujson.read(_)).filter(_("kind").str == "TEAM")
    assertEquals(ov.size, over.size)
    assertEquals(
      ov.map(_("wouldEmitPairs").num.toLong).sum,
      over.map(w => w.authors.size.toLong * (w.authors.size - 1) / 2).sum
    )
    assertEquals(
      seq(c, "pair-candidates").size.toLong,
      ws.filter(_.authors.size <= 3).map(w => w.authors.size.toLong * (w.authors.size - 1) / 2).sum
    )
    assertEquals(
      r.jobs.find(_.jobName == "team-pair").get.counters("OVERSIZED_TEAM"),
      over.size.toLong
    )
  }

  test(
    "oversized blocks (maxBlockSize 3): counted, members in the overflow stream, no candidates"
  ) {
    val c = config(TestSupport.tempDir("pipe-block"), 4, maxBlock = 3)
    val r = runPipeline(c).fold(e => fail(e), identity)
    val b = r.jobs.find(_.jobName == "blocking").get.counters
    assert(b.getOrElse("OVERSIZED_BLOCK", 0L) > 0L, b.toString)
    val rows = txt(c, "overflow").map(ujson.read(_)).filter(_.obj.contains("blockType"))
    val summaries = rows.filter(_("kind").str == "BLOCK_SUMMARY")
    assertEquals(summaries.size.toLong, b("OVERSIZED_BLOCK"))
    assert(
      summaries.forall(s =>
        s("size").num > 3 && s("reasonCode").str == "BLOCK_EXCEEDS_MAX_BLOCK_SIZE"
      )
    )
    val chunkIds = rows.filter(_("kind").str == "BLOCK_CHUNK").map(_("memberIds").arr.size).sum
    assertEquals(chunkIds.toLong, b("BLOCK_OVERFLOW_MEMBERS"))
    assertEquals(summaries.map(_("size").num.toLong).sum, chunkIds.toLong) // nothing dropped
    // no candidate was produced from a block above the bound
    val overKeys = summaries.map(s => (s("blockType").str, s("blockKey").str)).toSet
    seq(c, "match-candidates").foreach { (_, v) =>
      val m = Contracts.read[MatchCandidate](v).toOption.get
      assert(!overKeys.contains((m.blockType, m.blockKey)))
      assert(m.blockSize <= 3)
    }
    assert(r.observed.largestBlockSize > 3)
    assert(r.observed.peakBufferedMembers <= 3, s"peak ${r.observed.peakBufferedMembers}")
  }

  test("idempotency: a finished run is returned as is; an incomplete run directory is refused") {
    val (c, _) = main
    val again = runPipeline(c).fold(e => fail(e), identity)
    assert(again.alreadyComplete)
    assertEquals(again.jobs, Vector.empty)
    assertEquals(again.manifest("runId").str, c.runId)
    val before = Files.readString(dirOf(c).resolve("_run-manifest.json"))
    runPipeline(c)
    assertEquals(Files.readString(dirOf(c).resolve("_run-manifest.json")), before)
    // an incomplete directory (no _SUCCESS) is never overwritten or deleted
    val c2 = config(TestSupport.tempDir("pipe-partial"), 5)
    Files.createDirectories(dirOf(c2).resolve("dblp-extract"))
    Files.writeString(dirOf(c2).resolve("dblp-extract").resolve("keep.txt"), "x")
    val refused = runPipeline(c2)
    assert(refused.left.exists(_.contains("without _SUCCESS")), refused.toString)
    assert(Files.exists(dirOf(c2).resolve("dblp-extract").resolve("keep.txt")))
  }

  test("a job whose inputs are empty is skipped and recorded, not run") {
    val c = rc(
      TestSupport.tempDir("pipe-skip"),
      6,
      2,
      Map("openalex-authors" -> inputs("openalex-authors"))
    )
    val r = runPipeline(c).fold(e => fail(e), identity)
    // authors only: no works, so blocking, its block-size pre-pass (P04-LATE-02) and team-pair
    // have nothing to do
    val skipped = r.manifest("skippedJobs").arr.map(_("job").str).toSet
    assertEquals(skipped, Set("block-size", "blocking", "team-pair"))
    assert(r.jobs.exists(_.jobName == "identifier-join")) // enrichment + institutions are inputs
    assertEquals(seq(c, "enrichment").size, 30)
  }

  test("run id: derived from input content, settings and attempt; not from root or run id") {
    val conf = new Configuration()
    val base = config(Paths.get("/tmp/a"), 1)
    val id1 = PipelineDriver.deriveRunId(conf, base, 1).toOption.get
    assertEquals(
      id1,
      PipelineDriver.deriveRunId(conf, base.copy(outputRoot = "/elsewhere"), 1).toOption.get
    )
    assertNotEquals(id1, PipelineDriver.deriveRunId(conf, base, 2).toOption.get)
    assertNotEquals(
      id1,
      PipelineDriver.deriveRunId(conf, base.copy(maxBlockSize = 77), 1).toOption.get
    )
    assert(IdFormat.isRunId(id1))
  }

  test("command line: arguments become a RunConfig; unknown arguments are errors") {
    val args = Seq(
      "--output-root",
      "/o",
      "--snapshot",
      "snap-1",
      "--dblp",
      TestSupport.dblpSample.toString,
      "--reducers",
      "4",
      "--max-block-size",
      "50",
      "--sv",
      "dblp=2026-11-01",
      "--local"
    )
    val parsed = PipelineDriver.parseArgs(args).fold(e => fail(e), identity)
    val c = PipelineDriver.configFromArgs(new Configuration(), parsed).fold(e => fail(e), identity)
    assertEquals(c.defaultReducers, 4)
    assertEquals(c.maxBlockSize, 50)
    assertEquals(c.maxTeamSize, 100)
    assertEquals(c.sourceVersion("dblp"), "2026-11-01")
    assertEquals(c.datasetSnapshot, "snap-1")
    assertEquals(c.codeVersion, "hadoop-pipeline/2")
    assert(PipelineDriver.parseArgs(Seq("stray")).isLeft)
    assert(PipelineDriver.configFromArgs(new Configuration(), Map("snapshot" -> Seq("s"))).isLeft)
  }

  test("run id changes with built-in pair schema or rule despite a fixed custom code version") {
    val conf = new Configuration()
    val base = config(Paths.get("/tmp/schema-upgrade"), 1).copy(codeVersion = "custom-fixed/1")
    val current = PipelineDriver.deriveRunId(conf, base, 1).toOption.get
    val versions = PipelineDriver.ProducerVersions
    def withVersions(v: Map[String, String]) =
      PipelineDriver.deriveRunIdForProducer(conf, base, 1, v).toOption.get
    assertEquals(current, withVersions(versions))
    assertNotEquals(
      current,
      withVersions(versions.updated("schema.coauthor-pair-candidate", "coauthor-pair-candidate-v1"))
    )
    assertNotEquals(current, withVersions(versions.updated("rule.team-pair", "hadoop-team-pair/1")))
    assertNotEquals(current, withVersions(versions.updated("pipeline", "hadoop-pipeline/1")))
    assertEquals(current, withVersions(versions.toVector.reverse.toMap))
  }

  test(
    "F7: blocking rule version is hadoop-blocking/2, features unchanged, and it is in the run id"
  ) {
    assertEquals(BlockingLogic.RuleVersion, "hadoop-blocking/2")
    assertEquals(BlockingLogic.FeatureVersion, "blocking-features-v1")
    assertEquals(PipelineDriver.ProducerVersions("rule.blocking"), "hadoop-blocking/2")
    val conf = new Configuration()
    val base = config(Paths.get("/tmp/f7-bump"), 1)
    val current = PipelineDriver.deriveRunId(conf, base, 1).toOption.get
    val old = PipelineDriver
      .deriveRunIdForProducer(
        conf,
        base,
        1,
        PipelineDriver.ProducerVersions.updated("rule.blocking", "hadoop-blocking/1")
      )
      .toOption
      .get
    assertNotEquals(current, old)
  }
}
