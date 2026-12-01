package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FileSystem, Path}
import org.apache.hadoop.io.{NullWritable, SequenceFile, Text}
import org.apache.hadoop.io.compress.{CompressionCodec, GzipCodec}
import org.apache.hadoop.mapreduce.{Job, TaskInputOutputContext}
import org.apache.hadoop.mapreduce.lib.output.{
  FileOutputFormat,
  LazyOutputFormat,
  MultipleOutputs,
  SequenceFileOutputFormat,
  TextOutputFormat
}
import org.apache.hadoop.mapreduce.lib.partition.HashPartitioner
import org.scholarchain.core.Hashing

/** What a finished job reports. */
final case class JobResult(
    jobName: String,
    success: Boolean,
    counters: Map[String, Long],
    outputDir: String
)

/** Shared Hadoop wiring for the jobs: run configuration transport, outputs, compression, counters.
  *
  * Output formats: entity streams (`works`, `mentions`, `venues`, `topics`, `institutions`) are
  * `SequenceFile<Text, Text>` (key = id, value = JSON line), BLOCK compressed with Gzip; the audit
  * streams (`conflicts`, `rejects`, `invalid-orcid-evidence`, `identifier-evidence`) are gzip JSON
  * text lines (`TextOutputFormat`, `NullWritable` key). Intermediate (map output) data is Gzip
  * compressed. Gzip is used because it needs no native library and exists on every Hadoop
  * installation; Snappy can replace it by changing `Codec` when the native library is guaranteed.
  *
  * Partitioner: `HashPartitioner` on the Text shuffle key, explicit and deterministic (Text hash is
  * a byte hash), so a given id always reaches the same reducer for a fixed reducer count.
  */
object JobSupport {
  val Codec: Class[? <: CompressionCodec] = classOf[GzipCodec]

  /** `executor` value of a job submitted to Hadoop (local job runner or YARN). */
  val RealExecutor = "hadoop-job-runner"

  /** `executor` value of the in-memory test harness (simulated shuffle; not a MapReduce run). */
  val HarnessExecutor = "in-memory-harness"
  val RunPrefix = "scholarchain.run."
  val RunConfigKey = "scholarchain.run.json"

  def putRunConfig(conf: Configuration, rc: RunConfig): Unit =
    rc.toProperties.foreach((k, v) => conf.set(RunPrefix + k, v))

  def readRunConfig(conf: Configuration): RunConfig = {
    val props = conf
      .iterator()
      .asScala
      .collect {
        case e if e.getKey.startsWith(RunPrefix) => e.getKey.stripPrefix(RunPrefix) -> e.getValue
      }
      .toMap
    RunConfig.fromProperties(props) match {
      case Right(rc) => rc
      case Left(why) => throw new IllegalStateException(s"invalid run configuration: $why")
    }
  }

  /** Refuses to run into an existing job directory (idempotency policy, see `RunConfig`). */
  def requireFresh(conf: Configuration, dir: String): Either[String, Unit] = {
    val p = new Path(dir)
    val fs = p.getFileSystem(conf)
    if (fs.exists(p))
      Left(
        s"output directory exists: $dir (refusing to overwrite; use a new attempt/run ID or output root)"
      )
    else Right(())
  }

  def configureCompression(job: Job): Unit = {
    val conf = job.getConfiguration
    conf.setBoolean("mapreduce.map.output.compress", true)
    conf.setClass("mapreduce.map.output.compress.codec", Codec, classOf[CompressionCodec])
    FileOutputFormat.setCompressOutput(job, true)
    FileOutputFormat.setOutputCompressorClass(job, Codec)
    SequenceFileOutputFormat.setOutputCompressionType(job, SequenceFile.CompressionType.BLOCK)
  }

  /** Output, partitioner and reducer-count wiring common to every job. */
  def configureOutputs(job: Job, rc: RunConfig, jobName: String, streams: Seq[String]): Unit = {
    job.setMapOutputKeyClass(classOf[Text])
    job.setMapOutputValueClass(classOf[Text])
    job.setOutputKeyClass(classOf[Text])
    job.setOutputValueClass(classOf[Text])
    job.setPartitionerClass(classOf[HashPartitioner[Text, Text]])
    job.setNumReduceTasks(rc.reducersFor(jobName))
    LazyOutputFormat.setOutputFormatClass(job, classOf[SequenceFileOutputFormat[Text, Text]])
    FileOutputFormat.setOutputPath(job, new Path(rc.jobDir(jobName)))
    configureCompression(job)
    streams.foreach { s =>
      val name = Streams.namedOutput(s)
      if (Streams.TextStreams.contains(s))
        MultipleOutputs.addNamedOutput(
          job,
          name,
          classOf[TextOutputFormat[NullWritable, Text]],
          classOf[NullWritable],
          classOf[Text]
        )
      else
        MultipleOutputs.addNamedOutput(
          job,
          name,
          classOf[SequenceFileOutputFormat[Text, Text]],
          classOf[Text],
          classOf[Text]
        )
    }
  }

  /** Copies counts into Hadoop counters (group = the enum class name). */
  def addCounters(counts: Counts, ctx: TaskInputOutputContext[?, ?, ?, ?]): Unit =
    counts.values.foreach((c, n) => ctx.getCounter(c).increment(n))

  /** Writes an outcome: counters, then each emission. `shuffle`: entity streams go to the reducer
    * (composite key); otherwise (and for audit streams) they are written with `MultipleOutputs`.
    */
  def write(
      outcome: Outcome,
      ctx: TaskInputOutputContext[?, ?, Text, Text],
      mos: MultipleOutputs[Text, Text],
      shuffle: Boolean,
      sourceTag: Option[String] = None,
      shuffled: Set[String] = Streams.Shuffled
  ): Unit = {
    addCounters(outcome.counts, ctx)
    outcome.emissions.foreach { e =>
      if (shuffle && shuffled.contains(e.stream)) {
        val id = sourceTag.fold(e.key)(s => s"$s\u0002${e.key}")
        ctx.write(new Text(Streams.shuffleKey(e.stream, id)), new Text(e.value))
      } else writeStream(mos, e.stream, e.key, e.value)
    }
    outcome.rejects.foreach(r => writeStream(mos, Streams.Rejects, "", r.toJson))
  }

  /** A `Sink` over a task context and `MultipleOutputs`: counters and rows are written as they are
    * produced, nothing is buffered (blocking reducer).
    */
  final class HadoopSink(
      ctx: TaskInputOutputContext[?, ?, Text, Text],
      mos: MultipleOutputs[Text, Text]
  ) extends Sink {
    def emit(stream: String, key: String, value: String): Unit =
      writeStream(mos, stream, key, value)
    def count(c: ScholarChainCounters, n: Long): Unit = ctx.getCounter(c).increment(n)
    def reject(r: RejectRecord): Unit = {
      ctx.getCounter(ScholarChainCounters.REJECTED).increment(1L)
      writeStream(mos, Streams.Rejects, "", r.toJson)
    }
    override def progress(): Unit = ctx.progress()
  }

  /** One `stats` line (text stream) from a reducer's `cleanup`. */
  def writeStats(mos: MultipleOutputs[Text, Text], line: String): Unit =
    writeStream(mos, Streams.Stats, "", line)

  private[hadoop] def writeStream(
      mos: MultipleOutputs[Text, Text],
      stream: String,
      key: String,
      value: String
  ): Unit = {
    val name = Streams.namedOutput(stream)
    val base = s"$stream/part"
    if (Streams.TextStreams.contains(stream))
      mos.write(name, NullWritable.get(), new Text(value), base)
    else mos.write(name, new Text(key), new Text(value), base)
  }

  /** Path of the file a map task reads, also for splits wrapped by `MultipleInputs`. */
  def inputPath(split: org.apache.hadoop.mapreduce.InputSplit): String = split match {
    case f: org.apache.hadoop.mapreduce.lib.input.FileSplit => f.getPath.toString
    case other                                              =>
      try {
        val m = other.getClass.getMethod("getInputSplit")
        m.setAccessible(true)
        inputPath(m.invoke(other).asInstanceOf[org.apache.hadoop.mapreduce.InputSplit])
      } catch { case _: ReflectiveOperationException => other.toString }
  }

  /** The files an input path stands for: a glob is expanded, a directory is listed recursively. */
  def expandInput(conf: Configuration, input: String): Seq[String] = {
    val p = new Path(input)
    val fs = p.getFileSystem(conf)
    Option(fs.globStatus(p)).map(_.toSeq).getOrElse(Seq.empty).flatMap { st =>
      if (st.isDirectory) {
        val it = fs.listFiles(st.getPath, true)
        Iterator
          .continually(it)
          .takeWhile(_.hasNext)
          .map(_.next().getPath)
          .filterNot(p =>
            p.getName.startsWith("_") || p.getName.startsWith(".")
          ) // Hadoop hides these
          .map(_.toString)
          .toSeq
      } else Seq(st.getPath.toString)
    }
  }

  /** Comma-separated input paths of a run-config input value. */
  def splitPaths(value: String): Seq[String] = value.split(',').toSeq.map(_.trim).filter(_.nonEmpty)

  /** The stream directories that exist and hold at least one visible file (a stream no task wrote
    * has no directory). Used to feed a later job only with real inputs.
    */
  def nonEmptyDirs(conf: Configuration, dirs: Seq[String]): Seq[String] =
    dirs.filter(d => expandInput(conf, d).nonEmpty)

  def sha256OfFile(conf: Configuration, path: String): String = {
    val p = new Path(path)
    val fs = p.getFileSystem(conf)
    if (fs.getFileStatus(p).isDirectory) "directory-not-hashed"
    else {
      val in = fs.open(p)
      try {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = new Array[Byte](1 << 16)
        var n = in.read(buf)
        while (n >= 0) { md.update(buf, 0, n); n = in.read(buf) }
        Hashing.hex(md.digest())
      } finally in.close()
    }
  }

  /** The non-zero ScholarChain counters of a job, plus the non-zero counters of the
    * `BlockSizeJob.CounterGroup` group (P04-LATE-02; all named `PREPASS_*`, so no name clashes with
    * `ScholarChainCounters`, which lives in `core` and is not extended). A job that never touches
    * that group gets exactly the map it got before.
    */
  def counterMap(job: Job): Map[String, Long] =
    ScholarChainCounters.values.toVector
      .sortBy(_.toString)
      .map { c =>
        c.toString -> job.getCounters.findCounter(c).getValue
      }
      .filter(_._2 != 0L)
      .toMap ++ prePassCounters(job.getCounters)

  private[hadoop] def prePassCounters(c: org.apache.hadoop.mapreduce.Counters): Map[String, Long] =
    Option(c.getGroup(BlockSizeJob.CounterGroup))
      .map(_.iterator().asScala.toVector)
      .getOrElse(Vector.empty)
      .map(x => x.getName -> x.getValue)
      .filter(_._2 != 0L)
      .toMap

  /** Hadoop task counters recorded per job as provenance (P15-WO-01; run manifest
    * `variable.frameworkCounters`). `REDUCE_OUTPUT_RECORDS` counts only `context.write`; the
    * streams are written through `MultipleOutputs`, so the output record counts are the
    * ScholarChain `*_EMITTED` counters, not this one.
    */
  val FrameworkTaskCounters: Vector[org.apache.hadoop.mapreduce.TaskCounter] = {
    import org.apache.hadoop.mapreduce.TaskCounter.*
    Vector(
      MAP_INPUT_RECORDS,
      MAP_OUTPUT_RECORDS,
      MAP_OUTPUT_BYTES,
      MAP_OUTPUT_MATERIALIZED_BYTES,
      SPLIT_RAW_BYTES,
      COMBINE_INPUT_RECORDS,
      REDUCE_INPUT_GROUPS,
      REDUCE_INPUT_RECORDS,
      REDUCE_OUTPUT_RECORDS,
      REDUCE_SHUFFLE_BYTES,
      SHUFFLED_MAPS,
      FAILED_SHUFFLE,
      SPILLED_RECORDS,
      CPU_MILLISECONDS,
      GC_TIME_MILLIS,
      PHYSICAL_MEMORY_BYTES
    )
  }

  /** Hadoop job counters recorded per job (task counts, failed and killed attempts, task time). */
  val FrameworkJobCounters: Vector[org.apache.hadoop.mapreduce.JobCounter] = {
    import org.apache.hadoop.mapreduce.JobCounter.*
    Vector(
      TOTAL_LAUNCHED_MAPS,
      TOTAL_LAUNCHED_REDUCES,
      NUM_FAILED_MAPS,
      NUM_FAILED_REDUCES,
      NUM_KILLED_MAPS,
      NUM_KILLED_REDUCES,
      DATA_LOCAL_MAPS,
      RACK_LOCAL_MAPS,
      OTHER_LOCAL_MAPS,
      MILLIS_MAPS,
      MILLIS_REDUCES,
      VCORES_MILLIS_MAPS,
      VCORES_MILLIS_REDUCES,
      MB_MILLIS_MAPS,
      MB_MILLIS_REDUCES
    )
  }

  /** The named task and job counters (zeros kept) and every non-zero file-system counter as
    * `fs.<NAME>` (for example `fs.S3_BYTES_READ`, `fs.FILE_BYTES_WRITTEN`).
    */
  def frameworkCounterMap(c: org.apache.hadoop.mapreduce.Counters): Map[String, Long] = {
    val named =
      FrameworkTaskCounters.map(e => e.name -> c.findCounter(e).getValue) ++
        FrameworkJobCounters.map(e => e.name -> c.findCounter(e).getValue)
    val fsGroup = Option(c.getGroup(classOf[org.apache.hadoop.mapreduce.FileSystemCounter].getName))
      .map(_.iterator().asScala.toVector)
      .getOrElse(Vector.empty)
      .map(x => s"fs.${x.getName}" -> x.getValue)
      .filter(_._2 != 0L)
    (named ++ fsGroup).toMap
  }

  /** Writes `<jobDir>/_job-manifest.json`: provenance of the job (inputs with sha256, counters). */
  def writeJobManifest(
      conf: Configuration,
      rc: RunConfig,
      jobName: String,
      ruleVersion: String,
      inputs: Seq[String],
      result: JobResult,
      elapsedMillis: Long,
      executor: String = RealExecutor
  ): Unit = {
    val obj = ujson.Obj(
      "manifestSchemaVersion" -> "job-manifest-v1",
      "job" -> jobName,
      "executor" -> executor,
      "runId" -> rc.runId,
      "datasetSnapshot" -> rc.datasetSnapshot,
      "codeVersion" -> rc.codeVersion,
      "ruleVersion" -> ruleVersion,
      "success" -> result.success,
      "reducers" -> rc.reducersFor(jobName),
      "outputDir" -> result.outputDir,
      "inputs" -> ujson.Arr.from(inputs.flatMap(expandInput(conf, _)).sorted.map { f =>
        ujson.Obj("path" -> f, "sha256" -> sha256OfFile(conf, f))
      }),
      "counters" -> ujson.Obj.from(
        result.counters.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble))
      ),
      "variable" -> ujson.Obj("elapsedMillis" -> ujson.Num(elapsedMillis.toDouble))
    )
    val p = new Path(result.outputDir, "_job-manifest.json")
    val out = p.getFileSystem(conf).create(p, false)
    try out.write(ujson.write(obj, indent = 2).getBytes(StandardCharsets.UTF_8))
    finally out.close()
  }
}
