package org.scholarchain.hadoop

import java.nio.file.Files

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** Executes the real input formats, mapper/reducer classes, partitioner and output wiring of both
  * jobs through Hadoop's task contexts (`MrHarness`). The shuffle is simulated in memory. See the
  * Stage A report: this is not the local job runner.
  */
class MapReduceHarnessSpec extends munit.FunSuite {
  import PipelineChecks.*
  import ScholarChainCounters.*

  private def dblpJob(out: java.nio.file.Path, attempt: Int, reducers: Int, split: Long) = {
    val config = rc(out, attempt, reducers, Map("dblp" -> TestSupport.dblpSample.toString))
    DblpExtractJob.configure(
      smallSplits(new Configuration(), split),
      config,
      TestSupport.dblpSample.toString
    ) -> config
  }

  private lazy val dblpRun = {
    val out = TestSupport.tempDir("dblp-mr")
    val (job, config) = dblpJob(out, 1, 3, 6000L)
    val res = MrHarness.run(job)
    (res, config)
  }

  test("DBLP job: several mappers over real splits, counters, nothing dropped") {
    val (res, _) = dblpRun
    assert(res.mapTasks > 3, s"mapTasks=${res.mapTasks}")
    assertEquals(res.reduceTasks, 3)
    val c = res.counters
    assertEquals(c("INPUT_RECORDS"), 76L)
    assertEquals(c("ACCEPTED"), 73L)
    assertEquals(c("REJECTED"), 3L)
    assertEquals(c("DBLPNOTE_STUB"), 3L)
    assertEquals(c("MENTIONS_EMITTED"), 187L)
    assertEquals(c("WORKS_EMITTED"), 73L)
    assertEquals(c("EDITORS_NOT_AUTHORS"), 25L)
    assertEquals(c.getOrElse("SCHEMA_FAILURE", 0L), 0L)
    assertEquals(c("ACCEPTED") + c("REJECTED"), c("INPUT_RECORDS"))
    // 56 venue values over 5 DBLP venue keys; series/sfsc has 3 different booktitles (independent
    // regex count): 56 - 7 distinct contents = 49 duplicates, 1 conflicting key
    assertEquals(c("DUPLICATE"), 49L)
    assertEquals(c("CONFLICT"), 1L)
    assertEquals(c("VENUES_EMITTED"), 5L)
  }

  test("DBLP job: the conflict is written with its rule, winner and losers") {
    val (res, _) = dblpRun
    val lines = OutputReader.lines(res.outputDir, Streams.Conflicts).map(ujson.read(_))
    assertEquals(lines.size, 1)
    val j = lines.head
    assertEquals(j("id").str, "dblp-venue:series/sfsc")
    assertEquals(j("stream").str, Streams.Venues)
    assertEquals(j("rule").str, "min(sourceRecordId, contentHash)")
    assertEquals(j("losers").arr.size, 2)
    assertEquals(j("valuesSeen").num, 3.0)
  }

  test("DBLP job outputs: works, mentions, venues, rejects, evidence, layout and compression") {
    val (res, config) = dblpRun
    val dir = res.outputDir
    assertEquals(dir.toString, java.nio.file.Paths.get(config.jobDir(DblpExtractJob.Name)).toString)
    assert(Files.exists(dir.resolve("_SUCCESS")))
    val works = OutputReader.sequence(dir, Streams.Works)
    assertEquals(works.size, 73)
    val parsed = checkWorks(works)
    assertEquals(parsed.map(_.workId).distinct.size, 73)
    assertEquals(parsed.map(_.authors.size).sum, 187)
    val mentions = OutputReader.sequence(dir, Streams.Mentions)
    assertEquals(mentions.size, 187)
    assertEquals(checkMentions(mentions).map(_.mentionId).distinct.size, 187)
    val venues = OutputReader.sequence(dir, Streams.Venues)
    assertEquals(venues.map(_._1).distinct.size, 5)
    assertEquals(venues.size, 5) // reducer wrote each venue once
    val rejects = rejectsOf(OutputReader.lines(dir, Streams.Rejects))
    assertEquals(rejects.size, 3)
    assertEquals(rejects.map(_("reasonCode").str).distinct, Seq("DBLPNOTE_STUB"))
    assert(
      rejects.forall(r =>
        r("rejectSchemaVersion").str == "reject-v1" && r("runId").str == config.runId && r(
          "offset"
        ).num > 0
      )
    )
    assert(rejects.forall(_("inputPath").str.endsWith("dblp-2026-11-01-sample.xml")))
    assertEquals(OutputReader.lines(dir, Streams.IdentifierEvidence).size, 2)
    assertEquals(OutputReader.lines(dir, Streams.InvalidOrcid).size, 0)
    // compression: SequenceFile BLOCK + Gzip for entity streams, gzip text for audit streams
    assertEquals(OutputReader.sequenceInfo(dir, Streams.Works), (true, "GzipCodec"))
    assert(OutputReader.files(dir, Streams.Rejects).forall(_.endsWith(".gz")))
    // partitioning: part files are named per task type, one per reducer that received keys
    assert(OutputReader.files(dir, Streams.Works).forall(_.startsWith("part-r-")))
    assert(OutputReader.files(dir, Streams.Rejects).forall(_.startsWith("part-m-")))
    assert(res.partitionSizes.forall(_ > 0), res.partitionSizes.toString)
  }

  test(
    "DBLP job provenance: every work and mention carries dataset, version, input path, rule, run, offsets"
  ) {
    val (res, config) = dblpRun
    val works = checkWorks(OutputReader.sequence(res.outputDir, Streams.Works))
    works.foreach { w =>
      val p = w.provenance
      assertEquals(p.sourceDataset, SourceType.DBLP)
      assertEquals(p.sourceVersion, "2026-11-01")
      assertEquals(p.ruleVersion, DblpRecordParser.RuleVersion)
      assertEquals(p.runId, config.runId)
      assert(p.inputPath.endsWith("dblp-2026-11-01-sample.xml"), p.inputPath)
      assert(p.counters("input_offset") >= 0 && p.counters("input_bytes") > 0)
      w.authors.foreach(m => assertEquals(m.provenance.runId, config.runId))
    }
    // each work's offset points at its own record in the input file
    val data = Files.readAllBytes(TestSupport.dblpSample)
    works.foreach { w =>
      val off = w.provenance.counters("input_offset").toInt
      val head = new String(data, off, 200.min(data.length - off), "ISO-8859-1")
      assert(head.contains(s"key=\"${w.sourceRecordId}\""), s"${w.sourceRecordId} at $off")
    }
  }

  test(
    "DBLP job: logical output is the same for different split sizes, reducer counts and run ids"
  ) {
    def logicalOutput(attempt: Int, reducers: Int, split: Long) = {
      val (job, _) = dblpJob(TestSupport.tempDir("dblp-det"), attempt, reducers, split)
      val dir = MrHarness.run(job).outputDir
      Seq(Streams.Works, Streams.Mentions, Streams.Venues).map(s =>
        s -> logical(OutputReader.sequence(dir, s))
      ) ++
        Seq(Streams.Rejects, Streams.IdentifierEvidence).map(s =>
          s -> logicalLines(OutputReader.lines(dir, s)).map("" -> _)
        )
    }
    val a = logicalOutput(1, 3, 6000L)
    val b = logicalOutput(2, 3, 6000L)
    val c = logicalOutput(3, 5, 1500L)
    val d = logicalOutput(4, 1, 1L << 30)
    assertEquals(a, b)
    assertEquals(a, c)
    assertEquals(a, d)
  }

  test("job configuration: explicit reducers, partitioner, compression, input format, outputs") {
    import org.apache.hadoop.io.SequenceFile
    import org.apache.hadoop.io.compress.GzipCodec
    import org.apache.hadoop.mapreduce.lib.output.{FileOutputFormat, SequenceFileOutputFormat}
    import org.apache.hadoop.mapreduce.lib.partition.HashPartitioner
    val (job, config) = dblpJob(TestSupport.tempDir("cfg"), 9, 4, 1L << 30)
    assertEquals(job.getNumReduceTasks, 4)
    assertEquals(job.getPartitionerClass, classOf[HashPartitioner[?, ?]])
    assertEquals(job.getInputFormatClass, classOf[XmlRecordInputFormat])
    assert(job.getConfiguration.getBoolean("mapreduce.map.output.compress", false))
    assertEquals(
      job.getConfiguration.get("mapreduce.map.output.compress.codec"),
      classOf[GzipCodec].getName
    )
    assert(FileOutputFormat.getCompressOutput(job))
    assertEquals(FileOutputFormat.getOutputCompressorClass(job, null), classOf[GzipCodec])
    assertEquals(
      SequenceFileOutputFormat.getOutputCompressionType(job),
      SequenceFile.CompressionType.BLOCK
    )
    assertEquals(
      FileOutputFormat.getOutputPath(job).toString,
      "file:" + config.jobDir(DblpExtractJob.Name)
    )
    assertEquals(JobSupport.readRunConfig(job.getConfiguration).runId, config.runId)
  }

  test("DBLP job refuses to write into an existing output directory") {
    val out = TestSupport.tempDir("dblp-fresh")
    val config = rc(out, 7, 2)
    Files.createDirectories(java.nio.file.Paths.get(config.jobDir(DblpExtractJob.Name)))
    val r = DblpExtractJob.run(new Configuration(), config, TestSupport.dblpSample.toString)
    assert(r.left.exists(_.contains("output directory exists")), r.toString)
  }

  test("job manifest records inputs with sha256, counters and rule version") {
    val dir = TestSupport.tempDir("manifest")
    val config = rc(dir)
    val result = JobResult("dblp-extract", true, Map("ACCEPTED" -> 3L), dir.toString)
    JobSupport.writeJobManifest(
      new Configuration(),
      config,
      "dblp-extract",
      "r/1",
      Seq(TestSupport.dblpSample.toString),
      result,
      5L
    )
    val j = ujson.read(Files.readString(dir.resolve("_job-manifest.json")))
    assertEquals(j("job").str, "dblp-extract")
    assertEquals(j("runId").str, config.runId)
    assertEquals(
      j("inputs")(0)("sha256").str,
      "7c74327ae5b507746a8ce5cb5a5cb0795540ce21228063bc68aa50f1cc4a27e8"
    ) // provenance sidecar pin
    assertEquals(j("counters")("ACCEPTED").num, 3.0)
  }

  // ---- source normalisation job -------------------------------------------------------------

  private def sourceInputs = Map(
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

  private def sourceJob(out: java.nio.file.Path, attempt: Int, reducers: Int, split: Long) = {
    val config = rc(out, attempt, reducers, sourceInputs)
    SourceNormalizeJob.configure(smallSplits(new Configuration(), split), config) -> config
  }

  private lazy val sourceRun = {
    val (job, config) = sourceJob(TestSupport.tempDir("src-mr"), 1, 3, 60000L)
    (MrHarness.run(job), config)
  }

  test("source job: four sources through MultipleInputs, counters add up") {
    val (res, _) = sourceRun
    val c = res.counters
    assert(res.mapTasks >= 4, s"mapTasks=${res.mapTasks}")
    assertEquals(c("INPUT_RECORDS"), 40L + 30L + 40L + 3L)
    assertEquals(c("WORKS_EMITTED"), 40L + 40L + 5L)
    assertEquals(c("AUTHOR_ENRICHMENT_EMITTED"), 30L)
    assertEquals(c("WORK_TOPIC_LINKS_EMITTED"), 120L)
    assertEquals(c("DOI_INVALID"), 4L)
    assertEquals(c.getOrElse("SCHEMA_FAILURE", 0L), 0L)
    assertEquals(c.getOrElse("REJECTED", 0L), 0L)
    assertEquals(c("ROR_NORMALIZED"), 147L + 301L)
    assertEquals(
      c.getOrElse("CONFLICT", 0L),
      0L
    ) // independent Python check: no id has two contents
  }

  test(
    "source job: emitted counters equal the number of output rows; distinct counts match Python"
  ) {
    val (res, _) = sourceRun
    val dir = res.outputDir
    val c = res.counters
    def rows(s: String) = OutputReader.sequence(dir, s).size.toLong
    assertEquals(c("WORKS_EMITTED"), rows(Streams.Works))
    assertEquals(c("MENTIONS_EMITTED"), rows(Streams.Mentions))
    assertEquals(c("TOPICS_EMITTED"), rows(Streams.Topics))
    assertEquals(c("INSTITUTIONS_EMITTED"), rows(Streams.Institutions))
    assertEquals(c("VENUES_EMITTED"), rows(Streams.Venues))
    // independent Python counts over the samples:
    assertEquals(
      rows(Streams.Topics),
      101L
    ) // distinct OpenAlex topic ids incl. subfield, field, domain
    assertEquals(
      rows(Streams.Institutions),
      237L + 2L
    ) // distinct ROR ids + 2 synthetic ORCID organisations
    assertEquals(
      rows(Streams.Venues),
      1L + 25L + 2L
    ) // 1 OpenAlex source + 25 Crossref containers + 2 ORCID journals
    // topic hierarchy: parents resolve inside the output (domain > field > subfield > topic)
    val topics = OutputReader
      .sequence(dir, Streams.Topics)
      .map((k, v) => Contracts.read[Topic](v).toOption.get)
    val ids = topics.map(_.topicId).toSet
    assert(topics.flatMap(_.parentTopicId).forall(ids.contains))
  }

  test("source job outputs: works per source, mentions, topics, institutions, evidence") {
    val (res, config) = sourceRun
    val dir = res.outputDir
    val works = OutputReader.sequence(dir, Streams.Works)
    assertEquals(
      works.size,
      85
    ) // 40 OpenAlex + 40 Crossref + 5 ORCID; same DOI from two sources is not merged
    val parsed = checkWorks(works)
    assertEquals(
      parsed.groupBy(_.source).view.mapValues(_.size).toMap,
      Map(SourceType.OPENALEX -> 40, SourceType.CROSSREF -> 40, SourceType.ORCID -> 5)
    )
    assertEquals(checkMentions(OutputReader.sequence(dir, Streams.Mentions)).size, 154 + 154 + 5)
    assert(OutputReader.sequence(dir, Streams.Topics).nonEmpty)
    assert(OutputReader.sequence(dir, Streams.Institutions).nonEmpty)
    parsed.foreach(w => assertEquals(w.provenance.runId, config.runId))
    assertEquals(OutputReader.lines(dir, Streams.Rejects).size, 0)
    assert(Files.exists(dir.resolve("_SUCCESS")))
  }

  test("source job: logical output is independent of split size, reducers and run id") {
    val a =
      Seq(
        Streams.Works,
        Streams.Mentions,
        Streams.Topics,
        Streams.Institutions,
        Streams.Venues,
        Streams.Enrichment,
        Streams.WorkTopicLinks
      )
    def seqOut(attempt: Int, reducers: Int, split: Long) = {
      val (job, _) = sourceJob(TestSupport.tempDir("src-det"), attempt, reducers, split)
      val r = MrHarness.run(job)
      (
        a.map(s => s -> logical(OutputReader.sequence(r.outputDir, s))),
        logicalLines(OutputReader.lines(r.outputDir, Streams.Conflicts)),
        logicalLines(OutputReader.lines(r.outputDir, Streams.IdentifierEvidence)),
        r.counters
      )
    }
    val x = seqOut(1, 3, 60000L)
    val y = seqOut(2, 2, 5000L)
    assertEquals(x._1, y._1)
    assertEquals(x._2, y._2)
    assertEquals(x._3, y._3)
    assertEquals(x._4, y._4)
  }
}
