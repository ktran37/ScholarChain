package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.{Hashing, SourceType}

/** P04-LATE-02 golden: what the blocking job writes for the committed local fixtures (the
  * `PipelineSpec` inputs) through the pipeline driver and the harness executor.
  *
  * Capture procedure (run ONCE on the unchanged code at `7931eeb`, before the pre-pass existed):
  * `sbt "hadoop/Test/runMain org.scholarchain.hadoop.BlockPrePassGolden"`. It writes, per case,
  * under `modules/hadoop/src/test/resources/p04-late-02/<case>/`:
  *   - `match-candidates.txt`: every `blocking/match-candidates` row in part-file order (part file
  *     name, key, value; tab separated), the output root replaced by `<ROOT>`;
  *   - `block-overflow.txt`: every `blocking/block-overflow` line, root replaced, sorted;
  *   - `counters.json`: the ScholarChain counters of the `blocking` job.
  *
  * `BlockPrePassSpec` reruns the same cases on the current code and compares.
  */
object BlockPrePassGolden {

  final case class Case(name: String, maxBlock: Int, maxTeam: Int, reducers: Int)

  val Cases: Vector[Case] = Vector(
    Case("default", 500, 100, 3),
    Case("max-block-3", 3, 100, 3),
    Case("max-block-2-reducers-2", 2, 100, 2),
    Case("max-block-5-reducers-2", 5, 100, 2)
  )

  private def inputs: Map[String, String] = Map(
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

  def goldenDir: Path =
    TestSupport.repoRoot.resolve("modules/hadoop/src/test/resources/p04-late-02")

  final case class Produced(
      candidates: String,
      overflow: Vector[String],
      counters: Map[String, Long],
      result: PipelineResult,
      config: RunConfig
  )

  def produce(c: Case, out: Path, attempt: Int = 1): Produced = {
    val config = PipelineChecks
      .rc(out, attempt, c.reducers, inputs)
      .copy(maxTeamSize = c.maxTeam, maxBlockSize = c.maxBlock)
    val conf = PipelineChecks.smallSplits(new Configuration(), 20000L)
    val r = PipelineDriver.run(conf, config, HarnessExecutor).fold(e => sys.error(e), identity)
    blockingOutput(config, r.jobs.find(_.jobName == BlockingJob.Name).get.counters)
      .copy(result = r)
  }

  // ---- synthetic case: oversize, duplicate, conflict and coarse CJK blocks ---------------------

  val SyntheticCase = "synthetic-max-block-5"
  val SyntheticMaxBlock = 5

  private def workJson(i: Int, names: Seq[String], year: Int = 2020): (String, String) = {
    val in = WorkIn(
      s"syn-$i",
      "dblp",
      s"Synthetic distinct title number $i on topic$i",
      Some(year),
      None,
      Some(s"10.1000/syn$i"),
      None,
      names.toVector.map(n => MentionIn(n))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(sys.error(s"no work $i"))
    (e.key, e.value)
  }

  private def cp(i: Int): String = new String(Character.toChars(i))

  /** The synthetic works, in input order (duplicates and a conflicting version included):
    *   - 12 works by John Smith and Ann Lee (oversize blocks of 12 at bound 5, 3 chunks), the first
    *     two repeated byte for byte (DUPLICATE) and work 3 also present with another year
    *     (CONFLICT);
    *   - 5 works by Mary Jones, two repeated: a block of exactly 5 distinct members with duplicates
    *     (NOT oversize; candidates);
    *   - 205 works by `王X` (205 distinct one-character given names): the coarse `FIRST1_LEN` block
    *     is above min(5, 200) and dropped.
    */
  def syntheticWorks: Vector[(String, String)] = {
    val smith = (0 until 12).map(i => workJson(1000 + i, Seq("John Smith", "Ann Lee")))
    val jones = (0 until 5).map(i => workJson(2000 + i, Seq("Mary Jones")))
    val wang = (0 until 205).map(i => workJson(3000 + i, Seq("王" + cp(0x4e00 + i))))
    val conflict = workJson(1003, Seq("John Smith", "Ann Lee"), year = 2021)
    (smith ++ Vector(smith(0), smith(1), conflict) ++ jones ++ Vector(
      jones(0),
      jones(4)
    ) ++ wang).toVector
  }

  def writeWorks(dir: Path, rows: Vector[(String, String)]): String = {
    import org.apache.hadoop.io.{SequenceFile, Text}
    Files.createDirectories(dir)
    val conf = new Configuration()
    val w = SequenceFile.createWriter(
      conf,
      SequenceFile.Writer.file(new org.apache.hadoop.fs.Path(dir.resolve("part-r-00000").toUri)),
      SequenceFile.Writer.keyClass(classOf[Text]),
      SequenceFile.Writer.valueClass(classOf[Text])
    )
    try rows.foreach((k, v) => w.append(new Text(k), new Text(v)))
    finally w.close()
    dir.toString
  }

  def syntheticConfig(out: Path, reducers: Int = 3): RunConfig = {
    val works = writeWorks(out.resolve("in-works"), syntheticWorks)
    PipelineChecks
      .rc(out.resolve("out"), 1, reducers, Map("works" -> works))
      .copy(maxBlockSize = SyntheticMaxBlock)
  }

  /** Blocking output of a run, read the same way for the golden and for the comparison. */
  def blockingOutput(config: RunConfig, counters: Map[String, Long]): Produced = {
    val jobDir = Paths.get(config.jobDir(BlockingJob.Name))
    def norm(s: String) = s.replace(config.outputRoot, "<ROOT>")
    val cand = OutputReader
      .files(jobDir, Streams.MatchCandidates)
      .flatMap { f =>
        val one = Files.createTempDirectory("golden-one")
        Files.createDirectories(one.resolve(Streams.MatchCandidates))
        Files.copy(
          jobDir.resolve(Streams.MatchCandidates).resolve(f),
          one.resolve(Streams.MatchCandidates).resolve(f)
        )
        OutputReader.sequence(one, Streams.MatchCandidates).map((k, v) => s"$f\t$k\t${norm(v)}")
      }
      .mkString("", "\n", "\n")
    val overflow = OutputReader.lines(jobDir, Streams.BlockOverflow).map(norm).sorted
    Produced(cand, overflow, counters, null, config)
  }

  def countersJson(m: Map[String, Long]): String =
    ujson.write(
      ujson.Obj.from(m.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble))),
      indent = 2
    ) + "\n"

  def sha(s: String): String = Hashing.textHash(s).stripPrefix("sha256:")

  /** Capture-time synthetic run on `7931eeb`: the blocking job alone (no pre-pass existed). */
  private def syntheticCapture(): Produced = {
    val config = syntheticConfig(Files.createTempDirectory("golden-syn"))
    val job = BlockingJob.configure(new Configuration(), config)
    val r = MrHarness.run(job)
    blockingOutput(config, r.counters)
  }

  /** Refuses to overwrite committed goldens: they are evidence of the code at `7931eeb` and must
    * never be regenerated from the changed code.
    */
  def main(args: Array[String]): Unit =
    if (Files.exists(goldenDir.resolve(SyntheticCase).resolve("counters.json")))
      sys.error(s"goldens exist under $goldenDir; they are captured once, on 7931eeb")
    else capture()

  private def capture(): Unit =
    (Cases.map(c => c.name -> produce(c, Files.createTempDirectory(s"golden-${c.name}"))) :+
      (SyntheticCase -> syntheticCapture())).foreach { (name, p) =>
      val dir = goldenDir.resolve(name)
      Files.createDirectories(dir)
      Files.writeString(dir.resolve("match-candidates.txt"), p.candidates, StandardCharsets.UTF_8)
      Files.writeString(
        dir.resolve("block-overflow.txt"),
        p.overflow.mkString("", "\n", "\n"),
        StandardCharsets.UTF_8
      )
      Files.writeString(dir.resolve("counters.json"), countersJson(p.counters))
      println(
        s"GOLDEN $name: candidates sha256=${sha(p.candidates)} " +
          s"lines=${p.candidates.count(_ == '\n')} overflow=${p.overflow.size} " +
          s"counters=${countersJson(p.counters).replace("\n", "")}"
      )
    }
}
