package org.scholarchain.spark

import org.apache.hadoop.fs.Path
import org.apache.spark.sql.SparkSession
import org.scholarchain.core.*
import org.scholarchain.core.config.{ConfigDocument, ConfigLoader, HoconDocumentParser}
import org.scholarchain.spark.jobs.*

/** The end-to-end run of jobs 1 to 11, shared by the local entry point (`LocalRun`) and the cluster
  * entry point (`SparkAnalyticsMain`).
  *
  * Flags (strict: unknown, repeated or value-less flags are usage errors): `--hadoop-run-dir D
  * --hadoop-format sequencefile|jsonl --resolution-run-dir D --config F --spark-config F
  * --output-root D [--attempt N]`; `LocalRun` also takes `[--master M]`. Paths may be local paths
  * or Hadoop file-system URIs (read and written with the Hadoop `FileSystem` API). Exit code 0 on
  * success, 2 on a usage, configuration or input error.
  *
  * Writes `<output-root>/<sparkRunId>/`: one Parquet table per directory (jobs 11 and 12), the
  * loader-ready `neptune/<layout>/` CSV and `jsonl/<table>/` JSON-lines tables (job 13),
  * `_lineage/<table>.txt`, `_table-digests.json`, `_spark-metrics.json`, `_load-manifest.json`,
  * `_run-manifest.json` (`provenance.runId` equals the directory name) and `_SUCCESS`, last. An
  * existing run directory is refused: nothing is overwritten or deleted.
  */
object AnalyticsRunner {

  val BaseFlags: Set[String] =
    Set(
      "--hadoop-run-dir",
      "--hadoop-format",
      "--resolution-run-dir",
      "--config",
      "--spark-config",
      "--output-root",
      "--attempt"
    )
  val Required: Set[String] = BaseFlags - "--attempt"

  def parseArgs(
      args: Seq[String],
      flags: Set[String] = BaseFlags
  ): Either[String, Map[String, String]] = {
    def loop(rest: List[String], acc: Map[String, String]): Either[String, Map[String, String]] =
      rest match {
        case Nil                                                 => Right(acc)
        case f :: _ if !flags.contains(f)                        => Left(s"unknown argument '$f'")
        case f :: _ if acc.contains(f)                           => Left(s"repeated flag $f")
        case f :: v :: tail if !v.startsWith("--") && v.nonEmpty => loop(tail, acc + (f -> v))
        case f :: _                                              => Left(s"flag $f needs a value")
      }
    loop(args.toList, Map.empty).flatMap { m =>
      val missing = Required -- m.keySet
      if (missing.nonEmpty) Left(s"missing ${missing.toVector.sorted.mkString(", ")}") else Right(m)
    }
  }

  /** The `config-v1` values the run reads beyond `graph`, for the configuration digest. */
  def configExtras(c: org.scholarchain.core.config.ScholarChainConfig): Map[String, String] =
    Map(
      "bridge" -> ScholarPickler.write(c.bridge),
      "entityResolution.policyVersion" -> c.entityResolution.policyVersion
    )

  val Usage: String =
    "usage: --hadoop-run-dir D --hadoop-format sequencefile|jsonl --resolution-run-dir D --config F --spark-config F --output-root D [--attempt N]"

  /** Runs everything and returns the run directory, or the reason for a usage or input error. */
  def execute(spark: SparkSession, a: Map[String, String]): Either[String, String] = {
    val sc = spark.sparkContext
    val env = sys.env.filter(_._1.startsWith("SCHOLARCHAIN_"))
    def doc(flag: String): Either[Vector[String], (String, ConfigDocument)] =
      Inputs.readText(sc, a(flag)) match {
        case None       => Left(Vector(s"${a(flag)}: cannot read"))
        case Some(text) => Right((a(flag), ConfigDocument(new Path(a(flag)).getName, text)))
      }
    val loaded = for {
      format <- PartFormat.parse(a("--hadoop-format")).left.map(Vector(_))
      main <- doc("--config")
      sparkDoc <- doc("--spark-config")
      mainConfig <- ConfigLoader
        .load(Vector(main._2), HoconDocumentParser, env)
        .left
        .map(_.map(_.toString))
      sparkConfig <- ConfigLoader
        .loadSparkAnalytics(Vector(sparkDoc._2), HoconDocumentParser, env)
        .left
        .map(_.map(_.toString))
      attempt <- a
        .get("--attempt")
        .map(_.toIntOption.toRight(Vector("--attempt must be an integer")))
        .getOrElse(Right(1))
    } yield (format, main, sparkDoc, mainConfig, sparkConfig, attempt)
    loaded match {
      case Left(why) => Left(s"configuration error: ${why.mkString("; ")}")
      case Right((format, main, sparkDoc, mainConfig, sparkConfig, attempt)) =>
        val settings = sparkConfig.sparkAnalytics
        spark.conf.set("spark.sql.shuffle.partitions", settings.partitions.shuffle.toString)
        val listener = new StageMetricsListener
        sc.addSparkListener(listener)
        try {
          val hadoop = HadoopRunInput(a("--hadoop-run-dir"), format)
          val resolution = ResolutionRunInput(a("--resolution-run-dir"))
          val result = Pipeline.run(
            sc,
            hadoop,
            resolution,
            mainConfig.graph,
            settings,
            attempt,
            Some(mainConfig.entityResolution.policyVersion),
            AnalyticsRunner.configExtras(mainConfig)
          )
          val runDir = s"${a("--output-root").stripSuffix("/")}/${result.ctx.sparkRunId}"
          val runPath = new Path(runDir)
          if (runPath.getFileSystem(sc.hadoopConfiguration).exists(runPath))
            Left(s"refusing to write: $runDir exists (nothing is overwritten)")
          else {
            val analytics = GraphAnalytics.run(sc, result, mainConfig.bridge)
            sc.setJobGroup(SemanticSummariesJob.Job, SemanticSummariesJob.Job, false)
            val summaries = SemanticSummariesJob.run(
              result.ctx,
              result.tables,
              result.collaboration.stats,
              analytics,
              result.ledger
            )
            val e = EndToEnd(
              result,
              analytics,
              summaries,
              Vector(
                ("config-v1", main._1, main._2.text),
                ("spark-analytics-config-v1", sparkDoc._1, sparkDoc._2.text)
              ),
              mainConfig.bridge
            )
            write(spark, e, hadoop, resolution, runDir, listener)
            Right(runDir)
          }
        } finally sc.removeSparkListener(listener)
    }
  }

  /** Job 11 and the run files. */
  def write(
      spark: SparkSession,
      e: EndToEnd,
      hadoop: HadoopRunInput,
      resolution: ResolutionRunInput,
      runDir: String,
      listener: StageMetricsListener
  ): Unit = {
    val sc = spark.sparkContext
    val ctx = e.pipeline.ctx
    val ledger = e.pipeline.ledger
    // Job 12 (Phase 7): HAS_TOPIC links and AFFILIATED_WITH edges, before the preflight, so its
    // counters are in the manifests that the preflight checks.
    sc.setJobGroup(LoaderEdgesJob.Job, LoaderEdgesJob.Job, false)
    val loaderEdges = LoaderEdgesJob.run(e.pipeline, hadoop)
    sc.setJobGroup(ParquetExport.Job, ParquetExport.Job, false)
    val passThrough = PassThroughTables.specs(spark, resolution, ledger)
    val parquetSpecs = RunOutputs.tables(e) ++ RunOutputs.loaderEdgeTables(loaderEdges)
    val specs = parquetSpecs ++ passThrough.map(_._1)
    // Job 13 (Phase 7): the loader-ready CSV and JSON-lines tables, written after the Parquet.
    val loader = LoaderExport.tables(e, loaderEdges, parquetSpecs)
    // Preflight (repair R2): validate the run manifest (inputs, disclosures, counters, invariants,
    // driver actions) and the load manifest (targets, names, schema versions) BEFORE any file is
    // written, so an invalid manifest can never leave a run directory without _SUCCESS. The
    // outputs and their hashes do not exist yet; the final manifests are validated again below.
    RunOutputs
      .preflight(spark, e, hadoop, resolution, runDir, specs ++ loader.map(_.spec))
      .foreach(why => throw new IllegalStateException(why))
    val parquet = specs.filter(_.format == OutputFormat.PARQUET)
    val tablesWritten =
      parquet.map(s =>
        ParquetExport.write(spark, s, runDir, ctx.settings.partitions.output, ledger)
      ) ++
        passThrough.map((s, sources) => PassThrough.write(spark, s, sources, runDir, ledger))
    tablesWritten.foreach(w =>
      ledger.counter(ParquetExport.Job, s"rows/${w.spec.name}", w.recordCount)
    )
    ledger.output(ParquetExport.Job, tablesWritten.map(_.recordCount).sum)
    sc.setJobGroup(LoaderExport.Job, LoaderExport.Job, false)
    val written =
      tablesWritten ++ LoaderExport.writeAll(spark, e, loader, tablesWritten, runDir, ledger)
    (specs ++ loader.map(_.spec)).foreach(s =>
      RunOutputs.writeText(spark, s"$runDir/_lineage/${s.name}.txt", s.json.toDebugString)
    )
    RunOutputs.writeText(
      spark,
      s"$runDir/_table-digests.json",
      ujson.write(
        ujson.Obj(
          "note" -> "Order-independent record digests (RecordDigest, msum-v1) of each table as read back (Parquet rows as canonical JSON; JSON-lines tables line by line; Neptune CSV tables as one header-to-value object per data record); equal across runs and JVMs for the same records. contentHash in the manifests is ContentHash.ofFiles over the file bytes, which can differ between JVMs for Parquet (footer encoding order).",
          "tables" -> ujson.Obj.from(
            written.map(w =>
              w.spec.name -> ujson.Obj(
                "recordCount" -> w.recordCount.toDouble,
                "recordDigest" -> w.recordDigest,
                "contentHash" -> w.contentHash
              )
            )
          )
        ),
        indent = 2
      ) + "\n"
    )
    val load = RunOutputs.loadManifest(ctx, runDir, written)
    val loadJson = Contracts
      .write(load)
      .fold(
        vs => throw new IllegalStateException(s"invalid load manifest: ${Drops.describe(vs)}"),
        identity
      )
    RunOutputs.writeText(spark, s"$runDir/${RunOutputs.LoadManifestName}", loadJson + "\n")
    val complete = listener.awaitQuiet(sc)
    RunOutputs.writeText(
      spark,
      s"$runDir/_spark-metrics.json",
      listener.json(complete, written.map(w => w.spec.name -> w.files.size).toMap) + "\n"
    )
    val manifest = RunOutputs.runManifest(spark, e, hadoop, resolution, runDir, written)
    val manifestJson = Contracts
      .write(manifest)
      .fold(
        vs => throw new IllegalStateException(s"invalid run manifest: ${Drops.describe(vs)}"),
        identity
      )
    RunOutputs.writeText(spark, s"$runDir/${RunOutputs.RunManifestName}", manifestJson + "\n")
    RunOutputs.writeText(spark, s"$runDir/_SUCCESS", "")
  }
}

/** Local entry point: a `local[4]` (or `--master`) session, then `AnalyticsRunner`. Spark is
  * `Provided`, so it runs on the Test classpath:
  *
  * {{{
  * sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir <dir> \
  *   --hadoop-format sequencefile --resolution-run-dir <dir> --config <config-v1 HOCON> \
  *   --spark-config <spark-analytics-config-v1 HOCON> --output-root <dir> [--master local[4]] [--attempt 1]"
  * }}}
  */
object LocalRun {

  def parseArgs(args: Seq[String]): Either[String, Map[String, String]] =
    AnalyticsRunner.parseArgs(args, AnalyticsRunner.BaseFlags + "--master")

  def main(args: Array[String]): Unit = {
    val code = run(args.toIndexedSeq)
    if (code != 0) sys.exit(code)
  }

  def run(args: Seq[String]): Int = parseArgs(args) match {
    case Left(why) =>
      System.err.println(s"usage error: $why")
      System.err.println(AnalyticsRunner.Usage + " [--master M]")
      2
    case Right(a) =>
      // spark.sql.shuffle.partitions is set from partitions.shuffle once the configuration is read.
      val spark = SparkSessions.local(a.getOrElse("--master", "local[4]"), "scholarchain-phase6", 4)
      try
        try outcome(AnalyticsRunner.execute(spark, a - "--master"))
        catch {
          case e: InputException =>
            System.err.println(s"input error: ${e.getMessage}")
            2
        }
      finally spark.stop()
  }

  def outcome(r: Either[String, String]): Int = r match {
    case Right(dir) =>
      println(s"complete: $dir")
      0
    case Left(why) =>
      System.err.println(why)
      2
  }
}

/** Cluster entry point for `spark-submit` (for example `scripts/run-bounded-spark.sh`). The master
  * and resources come from `spark-submit`; nothing is hard-coded. Same flags as `LocalRun` without
  * `--master`. The jar targets Spark 3.5 on Scala 2.13 (Scala 3 through `for3Use2_13`).
  */
object SparkAnalyticsMain {

  def main(args: Array[String]): Unit = {
    val code = AnalyticsRunner.parseArgs(args.toIndexedSeq) match {
      case Left(why) =>
        System.err.println(s"usage error: $why")
        System.err.println(AnalyticsRunner.Usage)
        2
      case Right(a) =>
        val spark = SparkSession.builder().appName("scholarchain-phase6").getOrCreate()
        try
          try LocalRun.outcome(AnalyticsRunner.execute(spark, a))
          catch {
            case e: InputException =>
              System.err.println(s"input error: ${e.getMessage}")
              2
          }
        finally spark.stop()
    }
    if (code != 0) sys.exit(code)
  }
}
