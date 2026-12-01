package org.scholarchain.hadoop

import java.nio.file.{Files, Paths}

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** Runs jobs through Hadoop's LOCAL JOB RUNNER (`mapreduce.framework.name=local`) and checks that
  * the result equals the in-process harness result.
  *
  * The local job runner in `hadoop-mapreduce-client-common` is a required dependency: these
  * integration tests fail if it is absent rather than skipping the real-execution gate.
  */
class LocalJobRunnerSpec extends munit.FunSuite {
  import PipelineChecks.*

  private def runnerAvailable: Boolean =
    try { Class.forName("org.apache.hadoop.mapred.LocalClientProtocolProvider"); true }
    catch { case _: ClassNotFoundException => false }

  private def localConf(split: Long): Configuration = {
    val c = smallSplits(new Configuration(), split)
    c.set("mapreduce.framework.name", "local")
    c.set("fs.defaultFS", "file:///")
    c.set("mapreduce.jobtracker.address", "local")
    c
  }

  private val skipNote = "hadoop-mapreduce-client-common (local job runner) is not on the classpath"

  test("DblpExtractJob.run through the local job runner equals the harness result") {
    assert(runnerAvailable, skipNote)
    val config =
      rc(TestSupport.tempDir("lr-dblp"), 11, 3, Map("dblp" -> TestSupport.dblpSample.toString))
    val res = DblpExtractJob.run(localConf(6000L), config, TestSupport.dblpSample.toString)
    val result = res.fold(e => fail(e), identity)
    assert(result.success)
    val dir = Paths.get(result.outputDir)
    assert(Files.exists(dir.resolve("_SUCCESS")))
    assert(Files.exists(dir.resolve("_job-manifest.json")))
    assertEquals(
      ujson.read(Files.readString(dir.resolve("_job-manifest.json")))("executor").str,
      "hadoop-job-runner"
    )
    val (hJob, _) = {
      val hc =
        rc(TestSupport.tempDir("lr-dblp-h"), 12, 3, Map("dblp" -> TestSupport.dblpSample.toString))
      DblpExtractJob.configure(
        smallSplits(new Configuration(), 6000L),
        hc,
        TestSupport.dblpSample.toString
      ) -> hc
    }
    val h = MrHarness.run(hJob)
    assertEquals(result.counters, h.counters)
    // Sample-known counters (dblp sample), so an empty-vs-empty comparison cannot pass vacuously.
    val expectedCounters = Map(
      "INPUT_RECORDS" -> 76L,
      "ACCEPTED" -> 73L,
      "REJECTED" -> 3L,
      "WORKS_EMITTED" -> 73L,
      "MENTIONS_EMITTED" -> 187L,
      "VENUES_EMITTED" -> 5L
    )
    expectedCounters.foreach { (k, v) =>
      assertEquals(result.counters.getOrElse(k, -1L), v, s"runner counter $k")
      assertEquals(h.counters.getOrElse(k, -1L), v, s"harness counter $k")
    }
    List(
      Streams.Works -> 73,
      Streams.Mentions -> 187,
      Streams.Venues -> 5
    ).foreach { (s, n) =>
      val runnerRows = OutputReader.sequence(dir, s)
      val harnessRows = OutputReader.sequence(h.outputDir, s)
      assert(runnerRows.nonEmpty, s"runner $s is empty")
      assert(harnessRows.nonEmpty, s"harness $s is empty")
      assertEquals(runnerRows.size, n, s"runner $s row count")
      assertEquals(harnessRows.size, n, s"harness $s row count")
      assertEquals(logical(runnerRows), logical(harnessRows), s)
    }
    val runnerRejects = OutputReader.lines(dir, Streams.Rejects)
    val harnessRejects = OutputReader.lines(h.outputDir, Streams.Rejects)
    // REJECTED is 3 in the sample, so both reject streams must hold rows.
    assert(runnerRejects.nonEmpty, "runner rejects is empty")
    assert(harnessRejects.nonEmpty, "harness rejects is empty")
    assertEquals(logicalLines(runnerRejects), logicalLines(harnessRejects))
  }

  private def pipelineInputs: Map[String, String] = Map(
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

  test("PipelineDriver (all six jobs) through the local job runner, run twice: equal output") {
    assert(runnerAvailable, skipNote)
    def go(attempt: Int, reducers: Int, split: Long) = {
      val config = rc(TestSupport.tempDir(s"lr-pipe-$attempt"), attempt, reducers, pipelineInputs)
      val r = PipelineDriver
        .run(localConf(split), config, HadoopExecutor)
        .fold(e => fail(e), identity)
      (config, r)
    }
    def logicalAll(c: RunConfig) = {
      def norm(s: String) = s.replace(c.outputRoot, "<ROOT>").replace(c.runId, "<RUN>")
      val d = Paths.get(PipelineDriver.runDir(c))
      PipelineDriver.ExportMap.map(_._1).map { s =>
        if (PipelineDriver.TextExports(s))
          s -> (Vector.empty[(String, String)], OutputReader.lines(d, s).map(norm).sorted)
        else
          s -> (
            OutputReader.sequence(d, s).map((k, v) => (norm(k), norm(v))).sorted,
            Vector.empty[String]
          )
      }
    }
    val (a, ra) = go(41, 3, 20000L)
    val (b, rb) = go(42, 2, 7000L)
    assert(ra.jobs.forall(_.success))
    // P04-LATE-02: the block-size pre-pass ran through the local job runner, just before blocking
    assertEquals(
      ra.jobs.map(_.jobName).takeRight(2),
      Vector(BlockSizeJob.Name, BlockingJob.Name)
    )
    assert(ra.jobs.find(_.jobName == BlockSizeJob.Name).get.counters("PREPASS_KEYS") > 0L)
    assertEquals(ra.jobs.map(_.counters), rb.jobs.map(_.counters))
    assertEquals(logicalAll(a), logicalAll(b))
    assertEquals(ra.observed, rb.observed)
    val output = Paths.get(PipelineDriver.runDir(a))
    val positionRows = OutputReader
      .sequence(output, Streams.AuthorPapers)
      .map { (_, json) =>
        val author = Contracts.read[AuthorshipRecord](json).fold(vs => fail(vs.toString), identity)
        val position = AuthorPosition
          .fromOrdinal(author.authorOrdinal)
          .fold(v => fail(v.toString), identity)
        (author.workId, author.researcherId) -> position
      }
    val positions = positionRows.toMap
    // a duplicate (workId, researcherId) key would let toMap mask rows
    assertEquals(positions.size, positionRows.size)
    OutputReader.sequence(output, Streams.PairCandidates).foreach { (_, json) =>
      val pair = Contracts.read[CoauthorPairCandidate](json).fold(vs => fail(vs.toString), identity)
      assertEquals(pair.authorPositionA, positions((pair.workId, pair.researcherA)))
      assertEquals(pair.authorPositionB, positions((pair.workId, pair.researcherB)))
    }
  }

  test("SourceNormalizeJob.run through the local job runner equals the harness result") {
    assert(runnerAvailable, skipNote)
    val inputs = Map(
      "openalex-works" -> TestSupport
        .dataset("samples/openalex/openalex-works-sample.jsonl")
        .toString,
      "openalex-authors" -> TestSupport
        .dataset("samples/openalex/openalex-authors-sample.jsonl")
        .toString,
      "crossref-works" -> TestSupport
        .dataset("samples/crossref/crossref-works-sample.jsonl")
        .toString,
      "orcid-xml" -> (TestSupport
        .dataset("samples/orcid")
        .toString + "/orcid-synthetic-9999-0000-0000-00*.xml")
    )
    val config = rc(TestSupport.tempDir("lr-src"), 13, 3, inputs)
    val result = SourceNormalizeJob.run(localConf(60000L), config).fold(e => fail(e), identity)
    assert(result.success)
    val dir = Paths.get(result.outputDir)
    val hc = rc(TestSupport.tempDir("lr-src-h"), 14, 3, inputs)
    val h =
      MrHarness.run(SourceNormalizeJob.configure(smallSplits(new Configuration(), 60000L), hc))
    assertEquals(result.counters, h.counters)
    // Sample-known counters (source-normalize), so an empty-vs-empty comparison cannot pass vacuously.
    val expectedCounters = Map(
      "WORKS_EMITTED" -> 85L,
      "MENTIONS_EMITTED" -> 313L,
      "TOPICS_EMITTED" -> 101L,
      "INSTITUTIONS_EMITTED" -> 239L,
      "VENUES_EMITTED" -> 28L
    )
    expectedCounters.foreach { (k, v) =>
      assertEquals(result.counters.getOrElse(k, -1L), v, s"runner counter $k")
      assertEquals(h.counters.getOrElse(k, -1L), v, s"harness counter $k")
    }
    List(
      Streams.Works -> 85,
      Streams.Mentions -> 313,
      Streams.Topics -> 101,
      Streams.Institutions -> 239,
      Streams.Venues -> 28
    ).foreach { (s, n) =>
      val runnerRows = OutputReader.sequence(dir, s)
      val harnessRows = OutputReader.sequence(h.outputDir, s)
      assert(runnerRows.nonEmpty, s"runner $s is empty")
      assert(harnessRows.nonEmpty, s"harness $s is empty")
      assertEquals(runnerRows.size, n, s"runner $s row count")
      assertEquals(harnessRows.size, n, s"harness $s row count")
      assertEquals(logical(runnerRows), logical(harnessRows), s)
    }
  }
}
