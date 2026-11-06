package org.scholarchain.hadoop.adversarial

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.{TaskAttemptID, TaskType}
import org.apache.hadoop.mapreduce.lib.input.FileInputFormat
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl
import org.scholarchain.hadoop.*

/** Base class of the adversarial suites.
  *
  * `expectedFail` registers a test that asserts the CORRECT behaviour of a documented defect. In
  * the normal (gate) run it is registered with munit's `.fail` flag, so the suite is green while
  * the defect exists and turns red as soon as the defect is fixed (the marker must then be removed
  * by the test owner). With `-Dadversarial.strict=true` the test is registered as an ordinary test,
  * so the defect shows up as a real failure with its real assertion message.
  */
abstract class AdvSuite extends munit.FunSuite {

  private val strict: Boolean = sys.props.get("adversarial.strict").contains("true")

  def expectedFail(name: String)(body: => Any)(using munit.Location): Unit =
    if (strict) test(s"EXPECTED-FAIL: $name")(body)
    else test(munit.TestOptions(s"EXPECTED-FAIL: $name").fail)(body)
}

/** Shared fixtures and runners. Everything here goes through the real hadoop module classes. The
  * jobs run through `MrHarness` (real input format, mapper, partitioner, reducer, committer and
  * writers; SIMULATED shuffle). The local job runner is not on the classpath.
  */
object Kit {
  import PipelineChecks.*

  def utf8(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)
  def latin1(s: String): Array[Byte] = s.getBytes(StandardCharsets.ISO_8859_1)

  def write(dir: Path, name: String, bytes: Array[Byte]): Path = {
    val p = dir.resolve(name)
    Files.write(p, bytes)
    p
  }

  def tmp(prefix: String): Path = Files.createTempDirectory(prefix)

  lazy val parser: DblpRecordParser = new DblpRecordParser(TestSupport.entities)
  lazy val dblpLogic: DblpMapLogic = new DblpMapLogic(parser)

  def ctx(src: org.scholarchain.core.SourceType = org.scholarchain.core.SourceType.DBLP): Ctx =
    TestSupport.ctx(src)

  def dblpCtx: Ctx = ctx()

  /** One DBLP record fragment through the real map logic. */
  def mapDblp(fragment: String): Outcome =
    dblpLogic.map(dblpCtx, fragment, 0L, fragment.length.toLong)

  def works(o: Outcome): Vector[Emission] = o.emissions.filter(_.stream == Streams.Works)

  def dblpFile(records: String*): String =
    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<dblp>\n" + records.mkString("\n") + "\n</dblp>\n"

  // ---- XML record reading through the real input format -----------------------------------------

  final case class Rec(offset: Long, status: Int, text: String)

  private def formatConf(maxSplit: Long): Configuration = {
    val c = new Configuration(false)
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", maxSplit)
    c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
    c.set("fs.defaultFS", "file:///")
    c.set("fs.file.impl", "org.apache.hadoop.fs.LocalFileSystem")
    c
  }

  /** (number of splits, records in split order) read with the real `XmlRecordInputFormat`. */
  def readSplits(
      file: Path,
      maxSplit: Long,
      maxRecordBytes: Option[Int] = None
  ): (Int, Vector[Rec]) = {
    val job = org.apache.hadoop.mapreduce.Job.getInstance(formatConf(maxSplit))
    maxRecordBytes.foreach(n => job.getConfiguration.setInt("scholarchain.xml.maxRecordBytes", n))
    FileInputFormat.setInputPaths(job, new HPath(file.toUri))
    val c = job.getConfiguration
    val fmt = new XmlRecordInputFormat
    val splits = fmt.getSplits(job).asScala.toVector
    val out = Vector.newBuilder[Rec]
    splits.foreach { s =>
      val tac = new TaskAttemptContextImpl(c, new TaskAttemptID("t", 1, TaskType.MAP, 0, 0))
      val reader = fmt.createRecordReader(s, tac)
      reader.initialize(s, tac)
      try
        while (reader.nextKeyValue()) {
          val v = reader.getCurrentValue
          out += Rec(v.offset, v.status, v.text.toString)
        }
      finally reader.close()
    }
    (splits.size, out.result())
  }

  // ---- whole-job runs through the harness -------------------------------------------------------

  final case class JobRun(result: MrHarness.Result, config: RunConfig) {
    def seq(stream: String): Vector[(String, String)] =
      OutputReader.sequence(result.outputDir, stream)
    def lines(stream: String): Vector[String] = OutputReader.lines(result.outputDir, stream)
    def counter(name: String): Long = result.counters.getOrElse(name, 0L)
  }

  /** DBLP extract job over `bytes`. */
  def runDblp(
      bytes: Array[Byte],
      split: Long = 1L << 30,
      reducers: Int = 2,
      maxRecordBytes: Int = RunConfig.DefaultMaxRecordBytes,
      attempt: Int = 1
  ): JobRun = {
    val dir = tmp("adv-dblp")
    runDblpFile(write(dir, "in.xml", bytes), split, reducers, maxRecordBytes, attempt)
  }

  /** DBLP extract job over an existing file (so repeated runs share one input path). */
  def runDblpFile(
      in: Path,
      split: Long,
      reducers: Int,
      maxRecordBytes: Int = RunConfig.DefaultMaxRecordBytes,
      attempt: Int = 1
  ): JobRun = {
    val dir = tmp("adv-dblp-out")
    val cfg =
      rc(dir.resolve("out"), attempt, reducers, Map("dblp" -> in.toString))
        .copy(maxRecordBytes = maxRecordBytes)
    val job = DblpExtractJob.configure(smallSplits(new Configuration(), split), cfg, in.toString)
    JobRun(MrHarness.run(job), cfg)
  }

  // ---- whole-pipeline runs through the harness executor -----------------------------------------

  final case class PipeRun(config: RunConfig, result: PipelineResult) {
    val dir: Path = java.nio.file.Paths.get(PipelineDriver.runDir(config))
    def seq(stream: String): Vector[(String, String)] = OutputReader.sequence(dir, stream)
    def lines(stream: String): Vector[String] = OutputReader.lines(dir, stream)
    def jobCounters(job: String): Map[String, Long] =
      result.jobs.find(_.jobName == job).map(_.counters).getOrElse(Map.empty)
  }

  val SampleInputs: Map[String, String] = Map(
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

  def runPipeline(
      inputs: Map[String, String],
      attempt: Int = 1,
      reducers: Int = 3,
      split: Long = 20000L,
      maxTeam: Int = RunConfig.DefaultMaxTeamSize,
      maxBlock: Int = RunConfig.DefaultMaxBlockSize,
      out: Option[Path] = None
  ): Either[String, PipeRun] = {
    val cfg = rc(out.getOrElse(tmp("adv-pipe")), attempt, reducers, inputs)
      .copy(maxTeamSize = maxTeam, maxBlockSize = maxBlock)
    PipelineDriver
      .run(smallSplits(new Configuration(), split), cfg, HarnessExecutor)
      .map(PipeRun(cfg, _))
  }

  def pipeline(
      inputs: Map[String, String],
      attempt: Int = 1,
      reducers: Int = 3,
      split: Long = 20000L,
      maxTeam: Int = RunConfig.DefaultMaxTeamSize,
      maxBlock: Int = RunConfig.DefaultMaxBlockSize
  ): PipeRun =
    runPipeline(inputs, attempt, reducers, split, maxTeam, maxBlock)
      .fold(e => throw new AssertionError(s"pipeline failed: $e"), identity)

  /** True if the string has no unpaired UTF-16 surrogate. */
  def wellFormed(s: String): Boolean = {
    var i = 0
    var ok = true
    while (ok && i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 1 else ok = false
      } else if (Character.isLowSurrogate(c)) ok = false
      i += 1
    }
    ok
  }

  /** A DBLP `<article>` with the given authors (raw names), title and optional DOI. */
  def article(
      key: String,
      title: String,
      authors: Seq[String],
      year: Option[Int] = Some(2020),
      doi: Option[String] = None,
      journal: String = "J. Test"
  ): String = {
    val a = authors.map(n => s"<author>$n</author>").mkString
    val y = year.map(v => s"<year>$v</year>").getOrElse("")
    val e = doi.map(d => s"<ee>https://doi.org/$d</ee>").getOrElse("")
    s"""<article mdate="2020-01-01" key="$key">$a<title>$title</title><journal>$journal</journal>$y$e</article>"""
  }
}
