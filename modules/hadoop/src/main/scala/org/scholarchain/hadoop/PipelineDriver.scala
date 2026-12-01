package org.scholarchain.hadoop

import java.io.{BufferedReader, InputStreamReader}
import java.nio.charset.StandardCharsets

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FileUtil, Path}
import org.apache.hadoop.io.compress.CompressionCodecFactory
import org.apache.hadoop.mapreduce.Job
import org.scholarchain.core.{Hashing, SchemaVersions, StableIds}

/** Runs one job and returns its counters. The production executor submits the job
  * (`Job.waitForCompletion`: the local job runner when `mapreduce.framework.name=local`, YARN on
  * EMR). Tests may supply another executor; a result produced by such an executor is not a
  * MapReduce run and must be reported as what it is.
  */
trait JobExecutor {

  /** Recorded as `executor` in the job and run manifests so a harness result is never mistaken for
    * a real MapReduce run.
    */
  def name: String

  def execute(job: Job): Either[String, Map[String, Long]]

  /** Hadoop framework counters of a finished job (task counts, records, shuffle bytes, failed
    * attempts), recorded under `variable.frameworkCounters` of the run manifest as provenance. They
    * are never part of `counters` (the ScholarChain counter group). Empty when the executor has
    * none (the test harness).
    */
  def frameworkCounters(job: Job): Map[String, Long] = Map.empty
}

object HadoopExecutor extends JobExecutor {
  val name: String = JobSupport.RealExecutor

  def execute(job: Job): Either[String, Map[String, Long]] =
    try
      if (job.waitForCompletion(true)) Right(JobSupport.counterMap(job))
      else Left(s"job ${job.getJobName} failed")
    catch {
      case scala.util.control.NonFatal(e) =>
        Left(s"job ${job.getJobName} could not run: ${e.getClass.getSimpleName}: ${e.getMessage}")
    }

  /** `TaskCounter` and `JobCounter` values named in `JobSupport.FrameworkTaskCounters` and
    * `FrameworkJobCounters` (zeros kept: zero failed attempts is evidence too), plus every non-zero
    * `FileSystemCounter` as `fs.<NAME>`. A failure to read them gives an empty map: they are
    * provenance only and never fail a finished job.
    */
  override def frameworkCounters(job: Job): Map[String, Long] =
    try JobSupport.frameworkCounterMap(job.getCounters)
    catch { case scala.util.control.NonFatal(_) => Map.empty }
}

/** Largest values seen across the run (maximum over reducers). */
final case class Observed(
    maxTeamSize: Int,
    largestPairExpansion: Long,
    largestEmittedPairs: Long,
    largestBlockSize: Long,
    largestBlockType: String,
    largestBlockKey: String,
    oversizedBlocks: Long,
    peakBufferedMembers: Int
)

final case class PipelineResult(
    runDir: String,
    alreadyComplete: Boolean,
    jobs: Vector[JobResult],
    observed: Observed,
    manifest: ujson.Value
)

/** The pipeline driver: one main class that chains the five jobs, exports Spark-ready streams and
  * writes the run manifest.
  *
  * Job graph (`inputs` are stream directories written by earlier jobs):
  * {{{
  * dblp-extract      : dblp XML                       -> works, mentions, venues, ...
  * source-normalize  : openalex/crossref/orcid sources -> works, mentions, venues, topics,
  *                     institutions, enrichment, work-topic-links, ...
  * identifier-join   : works, institutions, enrichment -> identifier-links, conflicts
  * team-pair         : works                          -> teams, author-papers, pair-candidates,
  *                     large-team-pairs, team-overflow, selected-works
  * block-size        : team-pair/selected-works       -> oversize-keys (pre-pass, not exported)
  * blocking          : team-pair/selected-works,      -> match-candidates, block-overflow
  *                     block-size/oversize-keys
  * }}}
  * The jobs run in the order listed. `blocking` reads `selected-works` (one representation per work
  * ID), so it runs after `team-pair`; `block-size` (P04-LATE-02) runs just before it over the same
  * input and its oversize-key list is loaded by every blocking map task (`BlockingJob.
  * PrePassDirKey`). A job whose input streams are all empty is skipped and recorded as skipped.
  *
  * Layout and idempotency. Each job writes `<root>/<snapshot>/<runId>/<job>/<stream>/part-*`. After
  * the last job the driver COPIES the part files of every export stream into
  * `<root>/<snapshot>/<runId>/<export>/part-<job>-<stream>-<original name>` (the job directories
  * stay as the audit trail), writes `_run-manifest.json`, and then `_SUCCESS`. The run ID is
  * derived from the input digests, the configuration and the attempt number (`deriveRunId`), so the
  * same inputs and settings give the same run directory. Re-running:
  *   - `_SUCCESS` present: nothing is run, the existing manifest is returned (`alreadyComplete`);
  *   - the run directory exists without `_SUCCESS` (an earlier attempt failed or is running): the
  *     driver REFUSES and names the directory; it never deletes or overwrites (a new `attempt`
  *     gives a new run ID).
  */
object PipelineDriver {
  val Version = "hadoop-pipeline/2"
  val ManifestSchema = "run-manifest-v1"

  /** Export stream -> the (job, stream) pairs copied into it. `team-pair/large-team-pairs` (pairs
    * of teams above `maxTeamSize`, P04-LATE-01) is deliberately NOT exported: Spark reads only
    * `pair-candidates`, so the coauthorship graph is unchanged; the stream stays in the job
    * directory, counted `LARGE_TEAM_PAIRS_EMITTED` in the job and run manifests.
    */
  val ExportMap: Vector[(String, Vector[(String, String)])] = {
    val both = Vector(DblpExtractJob.Name, SourceNormalizeJob.Name)
    val all = both ++ Vector(IdentifierJoinJob.Name, TeamPairJob.Name, BlockingJob.Name)
    Vector(
      Streams.Works -> both.map(_ -> Streams.Works),
      Streams.Mentions -> both.map(_ -> Streams.Mentions),
      Streams.SelectedWorks -> Vector(TeamPairJob.Name -> Streams.SelectedWorks),
      Streams.Teams -> Vector(TeamPairJob.Name -> Streams.Teams),
      Streams.AuthorPapers -> Vector(TeamPairJob.Name -> Streams.AuthorPapers),
      Streams.PairCandidates -> Vector(TeamPairJob.Name -> Streams.PairCandidates),
      Streams.MatchCandidates -> Vector(BlockingJob.Name -> Streams.MatchCandidates),
      Streams.Topics -> Vector(SourceNormalizeJob.Name -> Streams.Topics),
      Streams.Institutions -> Vector(SourceNormalizeJob.Name -> Streams.Institutions),
      Streams.IdentifierLinks -> Vector(IdentifierJoinJob.Name -> Streams.IdentifierLinks),
      Streams.Enrichment -> Vector(SourceNormalizeJob.Name -> Streams.Enrichment),
      Streams.Rejects -> all.map(_ -> Streams.Rejects),
      "overflow" -> Vector(
        BlockingJob.Name -> Streams.BlockOverflow,
        TeamPairJob.Name -> Streams.TeamOverflow
      ),
      // additional streams a consumer needs
      Streams.Venues -> both.map(_ -> Streams.Venues),
      Streams.WorkTopicLinks -> Vector(SourceNormalizeJob.Name -> Streams.WorkTopicLinks),
      Streams.Conflicts -> all.map(_ -> Streams.Conflicts),
      Streams.InvalidOrcid -> both.map(_ -> Streams.InvalidOrcid),
      Streams.IdentifierEvidence -> both.map(_ -> Streams.IdentifierEvidence)
    )
  }

  /** Export streams that are gzip JSON text lines; every other export stream is a block-compressed
    * `SequenceFile<Text, Text>`.
    */
  val TextExports: Set[String] =
    Set(
      Streams.Rejects,
      "overflow",
      Streams.Conflicts,
      Streams.InvalidOrcid,
      Streams.IdentifierEvidence
    )

  val RuleVersions: Map[String, String] = Map(
    DblpExtractJob.Name -> DblpRecordParser.RuleVersion,
    SourceNormalizeJob.Name -> "hadoop-source-normalize/1",
    IdentifierJoinJob.Name -> IdentifierJoinLogic.RuleVersion,
    BlockingJob.Name -> BlockingLogic.RuleVersion,
    TeamPairJob.Name -> TeamLogic.RuleVersion
  )

  /** Rule versions of a run: `RuleVersions`, except that the blocking rule is
    * `BlockingLogic.CappedRuleVersion` when the candidate cap is on (P15-WO-38). With the cap off
    * this is `RuleVersions` itself.
    */
  def ruleVersionsFor(rc: RunConfig): Map[String, String] =
    RuleVersions.updated(BlockingJob.Name, BlockingLogic.ruleVersionFor(rc.maxCandidatesPerMember))

  /** Rule version of one job of the job graph: `ruleVersionsFor(rc)`, and for the `block-size`
    * pre-pass (P04-LATE-02) `BlockingLogic.BlockPrePassRuleVersion`. The pre-pass is deliberately
    * NOT in `RuleVersions` (so not in `ProducerVersions`, the run-id digest, the run manifest's
    * top-level `ruleVersions` or the JSON-lines export manifest): adding it would change every run
    * ID although `match-candidates` is byte-identical (precedent: P04-LATE-01). It is recorded in
    * the `block-size` job manifest and its `jobGraph` entry.
    */
  def jobRuleVersion(rc: RunConfig, job: String): String =
    if (job == BlockSizeJob.Name) BlockingLogic.BlockPrePassRuleVersion
    else ruleVersionsFor(rc)(job)

  /** Producer versions of a run's run-id digest: `ProducerVersions` with the cap off; with the cap
    * on, `rule.blocking` is the capped rule version (the cap value itself is a configuration line).
    */
  private[hadoop] def producerVersionsFor(rc: RunConfig): Map[String, String] =
    if (rc.maxCandidatesPerMember > 0)
      ProducerVersions.updated(s"rule.${BlockingJob.Name}", BlockingLogic.CappedRuleVersion)
    else ProducerVersions

  /** Built-in producer versions are independent of a caller's custom code-version label. */
  private[hadoop] val ProducerVersions: Map[String, String] =
    Map("pipeline" -> Version, "manifest" -> ManifestSchema) ++
      RuleVersions.map((name, version) => s"rule.$name" -> version) ++
      SchemaVersions.all.map(s => s"schema.${s.current.replaceFirst("-v[0-9]+$", "")}" -> s.current)

  def runDir(rc: RunConfig): String = s"${rc.outputRoot}/${rc.datasetSnapshot}/${rc.runId}"

  private[hadoop] val FrameworkCountersNote =
    "Hadoop TaskCounter, JobCounter and non-zero FileSystemCounter values per job as reported by " +
      "the job runner; task counts, shuffle bytes and failed attempts depend on the cluster and " +
      "split sizes; empty for the in-memory harness"

  // ---- JSON-lines export in the same run (P15-WO-01) -------------------------------------------

  /** `<exportRoot>/<snapshot>/<runId>/phase4-jsonl`: with `exportRoot` =
    * `s3://<curated bucket>/curated/hadoop` this is the entity-resolution input folder
    * `curated/hadoop/<snapshot>/<runId>/phase4-jsonl/` (`S3Layout.curatedHadoopTable`).
    */
  def exportDir(exportRoot: String, rc: RunConfig): String =
    s"${exportRoot.reverse.dropWhile(_ == '/').reverse}/${rc.datasetSnapshot}/${rc.runId}/" +
      Phase4JsonlExport.TableName

  /** A snapshot used in an export path must be one plain S3 key segment (`S3Layout.segment` keeps
    * it unencoded), so the folder the driver writes is the folder entity-resolution reads.
    */
  private val PlainSegment = "^[A-Za-z0-9._=-]+$".r

  private[hadoop] def exportProblem(rc: RunConfig, exportRoot: String): Option[String] =
    if (exportRoot.trim.isEmpty) Some("--export-jsonl-root must not be blank")
    else if (
      !PlainSegment.matches(rc.datasetSnapshot) || rc.datasetSnapshot == "." ||
      rc.datasetSnapshot == ".."
    )
      Some(
        s"--export-jsonl-root needs a snapshot of [A-Za-z0-9._=-] only (one plain S3 key segment); got '${rc.datasetSnapshot}'"
      )
    else None

  /** The export written (or found, for an already complete run) by `runAndExport`. */
  final case class ExportOutcome(
      dir: String,
      alreadyPresent: Boolean,
      result: Phase4JsonlExport.ExportResult
  )

  /** `run`, then, when `exportRoot` is given, the Phase 4 JSON-lines export of the finished run
    * into `exportDir(exportRoot, rc)` through the Hadoop `FileSystem` API (`Phase4JsonlExport.
    * exportRunFs`: same files and bytes as the standalone command, create-only, one invalid value
    * fails it). The export runs only after `_run-manifest.json` and `_SUCCESS` exist.
    *
    *   - Before any job runs, the export target must be absent or an empty directory; otherwise
    *     nothing is run or written.
    *   - A run that is already complete: an absent or empty target gets the export; a non-empty
    *     target is accepted only when it holds exactly the bytes the export would write
    *     (`verifyExportFs`, nothing written), otherwise refused.
    *   - A failed export leaves the complete run in place; the message says so. After a failed
    *     write the export removes the files it created where it may; on S3 the EMR role may not
    *     delete `*.jsonl` or `export-manifest.json`, so the partial objects stay, the message says
    *     `PARTIAL OUTPUT REMAINS` and a re-run of the same attempt is refused (the folder is
    *     non-empty and not the export). Recovery: a new `--attempt` (a new run ID, so a new export
    *     folder) or a human cleanup of the folder. Where everything could be removed (a local
    *     target), re-running the same command retries the export.
    *
    * The export folder is keyed by (snapshot, run ID) only, not by the output root: two runs with
    * different output roots and the same run ID (same inputs, settings and attempt) name the same
    * folder, and the second is refused (before any job runs, the folder being non-empty; or, for a
    * complete run, by the byte check, since the export manifest names the run directory).
    *
    * The export root is not part of the run ID (like the output root).
    */
  def runAndExport(
      base: Configuration,
      rc: RunConfig,
      executor: JobExecutor,
      exportRoot: Option[String]
  ): Either[String, (PipelineResult, Option[ExportOutcome])] =
    exportRoot match {
      case None       => run(base, rc, executor).map(_ -> None)
      case Some(root) =>
        if (rc.problems.nonEmpty) Left(rc.problems.mkString("; "))
        else
          exportProblem(rc, root).toLeft(()).flatMap { _ =>
            val target = exportDir(root, rc)
            val runSuccess = new Path(runDir(rc), "_SUCCESS")
            val complete =
              try Right(runSuccess.getFileSystem(base).exists(runSuccess))
              catch {
                case scala.util.control.NonFatal(e) =>
                  Left(s"cannot check ${runSuccess}: ${e.getMessage}")
              }
            for {
              done <- complete
              _ <-
                if (done) Right(())
                else
                  Phase4JsonlExport
                    .targetProblem(base, target)
                    .map(why => s"jsonl export target refused before any job ran: $why")
                    .toLeft(())
              r <- run(base, rc, executor)
              e <- exportAfter(base, r, target)
            } yield (r, Some(e))
          }
    }

  private def exportAfter(
      base: Configuration,
      r: PipelineResult,
      target: String
  ): Either[String, ExportOutcome] = {
    val present = r.alreadyComplete && Phase4JsonlExport.isNonEmptyDirectory(base, target)
    val outcome =
      if (present)
        Phase4JsonlExport.verifyExportFs(base, r.runDir, target).map(ExportOutcome(target, true, _))
      else
        Phase4JsonlExport.exportRunFs(base, r.runDir, target).map(ExportOutcome(target, false, _))
    outcome.left.map { why =>
      val recovery =
        if (!why.contains("PARTIAL OUTPUT REMAINS")) ""
        else
          s"; recovery: re-run with a new --attempt (a new run ID, so a new export folder), or a human removes $target"
      s"jsonl export into $target failed; the run itself is complete at ${r.runDir}: $why$recovery"
    }
  }

  // ---- run id -----------------------------------------------------------------------------------

  /** Run ID from input content, settings, built-in producer/schema versions and attempt, by the one
    * core formula. Output root and the run ID itself are not part of it.
    */
  def deriveRunId(
      conf: Configuration,
      rc: RunConfig,
      attempt: Int
  ): Either[String, String] =
    deriveRunIdForProducer(conf, rc, attempt, producerVersionsFor(rc))

  private[hadoop] def deriveRunIdForProducer(
      conf: Configuration,
      rc: RunConfig,
      attempt: Int,
      producerVersions: Map[String, String]
  ): Either[String, String] = {
    val inputLines = rc.inputPaths.toVector.sortBy(_._1).flatMap { (name, value) =>
      JobSupport.splitPaths(value).flatMap(JobSupport.expandInput(conf, _)).sorted.map { f =>
        s"$name\u0001${new Path(f).getName}\u0001${JobSupport.sha256OfFile(conf, f)}"
      }
    }
    val cfgLines = rc.toProperties.toVector
      .filterNot((k, _) =>
        k == "runId" || k == "outputRoot" || k.startsWith("input.") || k == "dtdPath"
      )
      .sortBy(_._1)
      .map((k, v) => s"$k=$v")
    def digest(lines: Seq[String]): String =
      Hashing.textHash(lines.mkString("\n")).stripPrefix("sha256:")
    val producerLines = producerVersions.toVector.sortBy(_._1).map((k, v) => s"producer.$k=$v")
    RunConfig.makeRunId(
      "pipeline",
      rc.codeVersion,
      digest(inputLines),
      digest(cfgLines ++ producerLines),
      attempt
    )
  }

  // ---- running ----------------------------------------------------------------------------------

  private def readLines(conf: Configuration, dir: String): Vector[String] = {
    val factory = new CompressionCodecFactory(conf)
    JobSupport.expandInput(conf, dir).sorted.toVector.flatMap { f =>
      val p = new Path(f)
      val raw = p.getFileSystem(conf).open(p)
      val codec = factory.getCodec(p)
      val in = if (codec == null) raw else codec.createInputStream(raw)
      val r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))
      try Iterator.continually(r.readLine()).takeWhile(_ != null).toVector
      finally r.close()
    }
  }

  private def statsOf(conf: Configuration, rc: RunConfig, job: String): Vector[ujson.Value] = {
    val dir = rc.streamDir(job, Streams.Stats)
    if (JobSupport.nonEmptyDirs(conf, Seq(dir)).isEmpty) Vector.empty
    else readLines(conf, dir).map(ujson.read(_))
  }

  private def observed(conf: Configuration, rc: RunConfig): Observed = {
    def num(vs: Vector[ujson.Value], k: String): Long =
      vs.flatMap(v => J.at(v, k).collect { case ujson.Num(d) => d.toLong }).maxOption.getOrElse(0L)
    val team = statsOf(conf, rc, TeamPairJob.Name)
    val block = statsOf(conf, rc, BlockingJob.Name)
    val largest = block.minByOption(v =>
      (
        -J.at(v, "largestBlockSize").collect { case ujson.Num(d) => d }.getOrElse(0.0),
        J.str(v, "largestBlockType").getOrElse(""),
        J.str(v, "largestBlockKey").getOrElse("")
      )
    )
    Observed(
      num(team, "maxTeamSize").toInt,
      num(team, "maxPairExpansion"),
      num(team, "maxEmittedPairs"),
      num(block, "largestBlockSize"),
      largest.flatMap(J.str(_, "largestBlockType")).getOrElse(""),
      largest.flatMap(J.str(_, "largestBlockKey")).getOrElse(""),
      block.flatMap(v => J.at(v, "oversizedBlocks").collect { case ujson.Num(d) => d.toLong }).sum,
      num(block, "peakBufferedMembers").toInt
    )
  }

  private def writeText(conf: Configuration, path: Path, text: String): Unit = {
    val out = path.getFileSystem(conf).create(path, false)
    try out.write(text.getBytes(StandardCharsets.UTF_8))
    finally out.close()
  }

  /** Copies the part files of one (job, stream) into the export directory; returns the new names.
    */
  private def exportParts(
      conf: Configuration,
      rc: RunConfig,
      dest: String,
      job: String,
      stream: String
  ): Vector[String] = {
    val src = rc.streamDir(job, stream)
    JobSupport
      .expandInput(conf, src)
      .sorted
      .toVector
      .filter(f => new Path(f).getName.startsWith("part-"))
      .map { f =>
        val sp = new Path(f)
        val fs = sp.getFileSystem(conf)
        val name = s"part-$job-$stream-${sp.getName.stripPrefix("part-")}"
        val dst = new Path(s"${runDir(rc)}/$dest/$name")
        fs.mkdirs(dst.getParent)
        if (!FileUtil.copy(fs, sp, fs, dst, false, false, conf))
          throw new java.io.IOException(s"copy failed: $f -> $dst")
        name
      }
  }

  def run(
      base: Configuration,
      rc: RunConfig,
      executor: JobExecutor
  ): Either[String, PipelineResult] = {
    if (rc.problems.nonEmpty) return Left(rc.problems.mkString("; "))
    val dir = new Path(runDir(rc))
    val fs = dir.getFileSystem(base)
    if (fs.exists(new Path(dir, "_SUCCESS"))) {
      val m = ujson.read(readLines(base, s"${dir.toString}/_run-manifest.json").mkString("\n"))
      return Right(PipelineResult(dir.toString, true, Vector.empty, observed(base, rc), m))
    }
    if (fs.exists(dir))
      return Left(
        s"run directory exists without _SUCCESS (incomplete earlier attempt): $dir; " +
          "refusing to overwrite or delete; use a new attempt (new run ID) or a new output root"
      )
    val started = System.nanoTime()
    var results = Vector.empty[JobResult]
    var millis = Map.empty[String, Long]
    var skipped = Vector.empty[(String, String)]
    var jobInputs = Map.empty[String, Vector[String]]
    var framework = Map.empty[String, Map[String, Long]]

    def execute(name: String, rcJob: RunConfig, inputs: Seq[String])(
        build: Configuration => Job
    ): Either[String, Unit] =
      for {
        _ <- JobSupport.requireFresh(base, rc.jobDir(name))
        job = build(new Configuration(base))
        t0 = System.nanoTime()
        counters <- executor.execute(job)
        result = JobResult(name, true, counters, rc.jobDir(name))
        _ = JobSupport.writeJobManifest(
          job.getConfiguration,
          rcJob,
          name,
          jobRuleVersion(rc, name),
          inputs,
          result,
          (System.nanoTime() - t0) / 1000000L,
          executor.name
        )
      } yield {
        results :+= result
        millis += name -> (System.nanoTime() - t0) / 1000000L
        jobInputs += name -> inputs.toVector
        framework += name -> executor.frameworkCounters(job)
      }

    def streamDirs(jobs: Seq[String], stream: String): Seq[String] =
      JobSupport.nonEmptyDirs(base, jobs.map(rc.streamDir(_, stream)))

    val steps: Either[String, Unit] = for {
      _ <- rc.inputPaths.get("dblp").fold[Either[String, Unit]](Right(())) { in =>
        execute(DblpExtractJob.Name, rc, Seq(in))(c => DblpExtractJob.configure(c, rc, in))
      }
      _ <-
        if (SourceNormalizeJob.inputs(rc).isEmpty) Right(())
        else
          execute(SourceNormalizeJob.Name, rc, SourceNormalizeJob.inputs(rc))(c =>
            SourceNormalizeJob.configure(c, rc)
          )
      _ <- {
        val upstream = Seq(DblpExtractJob.Name, SourceNormalizeJob.Name)
        val works = streamDirs(upstream, Streams.Works)
        val institutions = streamDirs(Seq(SourceNormalizeJob.Name), Streams.Institutions)
        val enrichment = streamDirs(Seq(SourceNormalizeJob.Name), Streams.Enrichment)
        def stage(name: String, inputs: Map[String, Seq[String]])(
            build: (Configuration, RunConfig) => Job
        ): Either[String, Unit] = {
          val used = inputs.filter(_._2.nonEmpty)
          if (used.isEmpty) {
            skipped :+= name -> "no input streams"
            Right(())
          } else {
            val rcJob = rc.copy(inputPaths = used.map((k, v) => k -> v.mkString(",")))
            execute(name, rcJob, used.values.flatten.toSeq)(c => build(c, rcJob))
          }
        }
        for {
          _ <- stage(
            IdentifierJoinJob.Name,
            Map("works" -> works, "institutions" -> institutions, "enrichment" -> enrichment)
          )(IdentifierJoinJob.configure)
          _ <- stage(TeamPairJob.Name, Map("works" -> works))(TeamPairJob.configure)
          // blocking reads the one selected representation per work ID written by team-pair;
          // the block-size pre-pass (P04-LATE-02) reads the same input first and finds the
          // oversize keys that the blocking mapper then re-keys into chunks
          selected = Map("works" -> streamDirs(Seq(TeamPairJob.Name), Streams.SelectedWorks))
          _ <- stage(BlockSizeJob.Name, selected)(BlockSizeJob.configure)
          _ <-
            if (selected("works").isEmpty)
              stage(BlockingJob.Name, selected)((c, r) => BlockingJob.configure(c, r))
            else {
              // same run config as before (only `works`); the oversize-keys files are recorded as
              // inputs of the blocking job (job manifest, jobGraph) for provenance
              val rcJob = rc.copy(inputPaths = Map("works" -> selected("works").mkString(",")))
              val prePass = streamDirs(Seq(BlockSizeJob.Name), Streams.OversizeKeys)
              execute(BlockingJob.Name, rcJob, selected("works") ++ prePass)(c =>
                BlockingJob.configure(c, rcJob, Some(rcJob.jobDir(BlockSizeJob.Name)))
              )
            }
        } yield ()
      }
    } yield ()
    steps.flatMap { _ =>
      if (results.isEmpty) Left("no job ran: set at least one input path")
      else {
        val outputs = ExportMap.map { (dest, sources) =>
          val parts = sources.flatMap { (job, stream) =>
            if (results.exists(_.jobName == job)) exportParts(base, rc, dest, job, stream)
            else Vector.empty
          }
          dest -> (sources, parts)
        }
        val obs = observed(base, rc)
        val manifest =
          buildManifest(
            base,
            rc,
            executor.name,
            results,
            jobInputs,
            skipped,
            outputs,
            obs,
            millis,
            framework,
            started
          )
        writeText(base, new Path(dir, "_run-manifest.json"), ujson.write(manifest, indent = 2))
        writeText(base, new Path(dir, "_SUCCESS"), "")
        Right(PipelineResult(dir.toString, false, results, obs, manifest))
      }
    }
  }

  private def buildManifest(
      conf: Configuration,
      rc: RunConfig,
      executorName: String,
      results: Vector[JobResult],
      jobInputs: Map[String, Vector[String]],
      skipped: Vector[(String, String)],
      outputs: Vector[(String, (Vector[(String, String)], Vector[String]))],
      obs: Observed,
      millis: Map[String, Long],
      framework: Map[String, Map[String, Long]],
      started: Long
  ): ujson.Value = {
    def counters(c: Map[String, Long]) =
      ujson.Obj.from(c.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble)))
    ujson.Obj(
      "manifestSchemaVersion" -> ManifestSchema,
      "pipelineVersion" -> Version,
      "executor" -> executorName,
      "runId" -> rc.runId,
      "datasetSnapshot" -> rc.datasetSnapshot,
      "codeVersion" -> rc.codeVersion,
      "ruleVersions" -> ujson.Obj.from(
        ruleVersionsFor(rc).toVector.sortBy(_._1).map((k, v) => k -> ujson.Str(v))
      ),
      "sourceVersions" -> ujson.Obj.from(
        rc.sourceVersions.toVector.sortBy(_._1).map((k, v) => k -> ujson.Str(v))
      ),
      "config" -> ujson.Obj(
        "maxTeamSize" -> rc.maxTeamSize,
        "maxBlockSize" -> rc.maxBlockSize,
        "maxLinkMembers" -> rc.maxLinkMembers,
        // P15-WO-38: 0 = cap off; the rule is named only when the cap is on
        "maxCandidatesPerMember" -> rc.maxCandidatesPerMember,
        "candidateCapRule" -> (if (rc.maxCandidatesPerMember > 0)
                                 ujson.Str(BlockingLogic.CandidateCapVersion)
                               else ujson.Str("off")),
        "maxRecordBytes" -> rc.maxRecordBytes,
        "defaultReducers" -> rc.defaultReducers,
        "reducers" -> ujson.Obj.from(
          rc.reducers.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v))
        )
      ),
      "jobGraph" -> ujson.Arr.from(
        results.map { r =>
          ujson.Obj(
            "job" -> r.jobName,
            "inputs" -> ujson.Arr.from(
              jobInputs.getOrElse(r.jobName, Vector.empty).map(ujson.Str(_))
            ),
            "outputDir" -> r.outputDir,
            "ruleVersion" -> jobRuleVersion(rc, r.jobName),
            "reducers" -> rc.reducersFor(r.jobName),
            "counters" -> counters(r.counters)
          )
        }
      ),
      "skippedJobs" -> ujson.Arr.from(
        skipped.map((j, why) => ujson.Obj("job" -> j, "reason" -> why))
      ),
      "sourceInputs" -> ujson.Arr.from(
        rc.inputPaths.toVector
          .filter((k, _) =>
            Set("dblp", "openalex-works", "openalex-authors", "crossref-works", "orcid-xml")(k)
          )
          .sortBy(_._1)
          .flatMap { (name, value) =>
            JobSupport.splitPaths(value).flatMap(JobSupport.expandInput(conf, _)).sorted.map { f =>
              ujson.Obj("name" -> name, "path" -> f, "sha256" -> JobSupport.sha256OfFile(conf, f))
            }
          }
      ),
      "outputs" -> ujson.Obj.from(
        outputs.map { (dest, v) =>
          val (sources, parts) = v
          dest -> ujson.Obj(
            "path" -> s"${runDir(rc)}/$dest",
            "sources" -> ujson.Arr.from(sources.map((j, s) => ujson.Str(s"$j/$s"))),
            "partFiles" -> parts.size,
            "parts" -> ujson.Arr.from(parts.map(ujson.Str(_)))
          )
        }
      ),
      "partitionCounts" -> ujson.Obj.from(
        results.map(r => r.jobName -> ujson.Num(rc.reducersFor(r.jobName)))
      ),
      "observed" -> ujson.Obj(
        "maxTeamSize" -> obs.maxTeamSize,
        "largestPairExpansion" -> ujson.Num(obs.largestPairExpansion.toDouble),
        "largestEmittedPairsForOneWork" -> ujson.Num(obs.largestEmittedPairs.toDouble),
        "largestBlockingGroup" -> ujson.Obj(
          "size" -> ujson.Num(obs.largestBlockSize.toDouble),
          "blockType" -> obs.largestBlockType,
          "blockKey" -> obs.largestBlockKey
        ),
        "oversizedBlocks" -> ujson.Num(obs.oversizedBlocks.toDouble),
        "peakBufferedMembersInOneReducer" -> obs.peakBufferedMembers
      ),
      "variable" -> ujson.Obj(
        "note" -> "timings vary between runs and are excluded from determinism checks",
        "elapsedMillisTotal" -> ujson.Num(((System.nanoTime() - started) / 1000000L).toDouble),
        "elapsedMillisPerJob" -> ujson.Obj.from(
          millis.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble))
        ),
        // P15-WO-01: provenance for the scale experiments; never part of `counters`.
        "frameworkCountersNote" -> FrameworkCountersNote,
        "frameworkCounters" -> ujson.Obj.from(
          framework.toVector.sortBy(_._1).map((j, c) => j -> counters(c))
        )
      )
    )
  }

  // ---- command line -----------------------------------------------------------------------------

  private val Flags = Set("local")

  /** Every value-taking flag; with `local` this is the complete set of accepted flags. */
  private val ValueFlags = Set(
    "output-root",
    "snapshot",
    "dtd",
    "dblp",
    "openalex-works",
    "openalex-authors",
    "crossref-works",
    "orcid-xml",
    "sv",
    "reducers",
    "max-team-size",
    "max-block-size",
    "max-link-members",
    "max-candidates-per-member",
    "code-version",
    "attempt",
    "export-jsonl-root"
  )

  private val Usage =
    "usage: PipelineDriver [--local] --output-root <dir> --snapshot <id> [--dtd <file>] " +
      "[--dblp <path>] [--openalex-works <path>] [--openalex-authors <path>] " +
      "[--crossref-works <path>] [--orcid-xml <path-or-glob>] [--sv <dataset>=<version> ...] " +
      "[--reducers N] [--max-team-size N] [--max-block-size N] [--max-link-members N] " +
      "[--max-candidates-per-member K (0 = off, the default)] " +
      "[--code-version <v>] [--attempt N] [--export-jsonl-root <dir>]  (each flag at most once; " +
      "--export-jsonl-root writes the JSON-lines export to <dir>/<snapshot>/<runId>/phase4-jsonl " +
      "after the run; only --sv for different " +
      "datasets repeats)"

  private def parseSv(s: String): Either[String, (String, String)] =
    s.split("=", 2) match {
      case Array(k, v) if k.nonEmpty && v.nonEmpty => Right(k -> v)
      case _ => Left(s"malformed --sv '$s' (expected <dataset>=<version>)")
    }

  /** Strict parser (as `Phase4JsonlExport.parseArgs`): `--local` and the `ValueFlags`, each at most
    * once; `--sv <dataset>=<version>` may repeat for different datasets. An unknown flag (also the
    * `--name=value` form), a stray argument, a flag without a value (last, or followed by another
    * `--` flag), a malformed `--sv` and a repeated flag (or repeated `--sv` dataset) are errors.
    */
  def parseArgs(args: Seq[String]): Either[String, Map[String, Seq[String]]] = {
    @annotation.tailrec
    def go(
        rest: Seq[String],
        acc: Map[String, Seq[String]]
    ): Either[String, Map[String, Seq[String]]] =
      rest match {
        case Seq()                                                   => Right(acc)
        case Seq(k, tail*) if k.startsWith("--") && Flags(k.drop(2)) =>
          if (acc.contains(k.drop(2))) Left(s"$k given more than once")
          else go(tail, acc.updated(k.drop(2), Seq("true")))
        case Seq(k, tail*) if k.startsWith("--") && ValueFlags(k.drop(2)) =>
          tail match {
            case Seq()                            => Left(s"$k needs a value")
            case Seq(v, _*) if v.startsWith("--") => Left(s"$k needs a value")
            case Seq(v, more*)                    =>
              val name = k.drop(2)
              if (name == "sv") {
                parseSv(v) match {
                  case Left(why)      => Left(why)
                  case Right((ds, _)) =>
                    if (acc.getOrElse("sv", Seq.empty).exists(_.startsWith(ds + "=")))
                      Left(s"--sv $ds given more than once")
                    else go(more, acc.updated(name, acc.getOrElse(name, Seq.empty) :+ v))
                }
              } else if (acc.contains(name)) Left(s"$k given more than once")
              else go(more, acc.updated(name, Seq(v)))
          }
        case Seq(k, _*) if k.startsWith("--") => Left(s"unknown argument '$k'")
        case Seq(other, _*)                   => Left(s"unexpected argument '$other'")
      }
    go(args, Map.empty)
  }

  def configFromArgs(
      conf: Configuration,
      a: Map[String, Seq[String]]
  ): Either[String, RunConfig] = {
    def one(k: String): Option[String] = a.get(k).flatMap(_.lastOption)
    def int(k: String, d: Int): Either[String, Int] =
      one(k).fold[Either[String, Int]](Right(d))(v =>
        v.toIntOption.toRight(s"--$k is not an integer: $v")
      )
    val inputs = Seq("dblp", "openalex-works", "openalex-authors", "crossref-works", "orcid-xml")
      .flatMap(k => one(k).map(k -> _))
      .toMap
    val sv0 = a.getOrElse("sv", Seq.empty).map(parseSv)
    val sv = sv0.collect { case Right(kv) => kv }.toMap
    for {
      _ <- sv0.collectFirst { case Left(why) => why }.toLeft(())
      root <- one("output-root").toRight("--output-root is required")
      snap <- one("snapshot").toRight("--snapshot is required")
      attempt <- int("attempt", 1)
      reducers <- int("reducers", 2)
      maxTeam <- int("max-team-size", RunConfig.DefaultMaxTeamSize)
      maxBlock <- int("max-block-size", RunConfig.DefaultMaxBlockSize)
      maxLinks <- int("max-link-members", RunConfig.DefaultMaxLinkMembers)
      maxCand <- int("max-candidates-per-member", 0)
      _ <- Either.cond(inputs.nonEmpty, (), "set at least one input: --dblp, --openalex-works, ...")
      tmp <- RunConfig.makeRunId("pipeline", "x", "x", "x", 1)
      code = one("code-version").getOrElse(Version)
      draft = RunConfig(
        tmp,
        snap,
        code,
        sv,
        inputs,
        root,
        reducers,
        Map.empty,
        maxTeam,
        maxBlock,
        RunConfig.DefaultMaxRecordBytes,
        one("dtd").getOrElse(""),
        maxLinks,
        maxCand
      )
      id <- deriveRunId(conf, draft, attempt)
    } yield draft.copy(runId = id)
  }

  def main(args: Array[String]): Unit = {
    val conf = new Configuration()
    val parsedArgs = parseArgs(args.toIndexedSeq)
    parsedArgs.left.foreach { why =>
      System.err.println(s"usage error: $why")
      System.err.println(Usage)
      sys.exit(2)
    }
    val outcome = for {
      parsed <- parsedArgs
      _ = if (parsed.contains("local")) {
        conf.set("mapreduce.framework.name", "local")
        conf.set("fs.defaultFS", "file:///")
      }
      rc <- configFromArgs(conf, parsed)
      r <- runAndExport(
        conf,
        rc,
        HadoopExecutor,
        parsed.get("export-jsonl-root").flatMap(_.lastOption)
      )
    } yield r
    outcome match {
      case Right((r, exported)) =>
        exported.foreach { e =>
          e.result.files.foreach(f =>
            println(s"jsonl ${f.file} lines=${f.lines} sha256=${f.sha256}")
          )
          println(
            (if (e.alreadyPresent) "jsonl export already present (verified): "
             else "jsonl export: ") + e.result.manifestPath
          )
        }
        // Last line stays the run manifest (scripts and the README read it).
        println(
          (if (r.alreadyComplete) "already complete: "
           else "complete: ") + r.runDir + "/_run-manifest.json"
        )
        sys.exit(0)
      case Left(why) =>
        System.err.println(s"pipeline failed: $why")
        sys.exit(2)
    }
  }
}
