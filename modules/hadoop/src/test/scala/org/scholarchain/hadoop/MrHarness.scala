package org.scholarchain.hadoop

import java.io.{ByteArrayInputStream, InputStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path => JPath}
import java.util.zip.GZIPInputStream

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{DataInputBuffer, DataOutputBuffer, RawComparator, SequenceFile, Text}
import org.apache.hadoop.mapreduce.{
  Counter,
  Counters,
  InputSplit,
  Job,
  JobID,
  Mapper,
  OutputCommitter,
  RecordReader,
  RecordWriter,
  Reducer,
  StatusReporter,
  TaskAttemptContext,
  TaskAttemptID,
  TaskType
}
import org.apache.hadoop.mapreduce.lib.map.WrappedMapper
import org.apache.hadoop.mapreduce.lib.output.FileOutputCommitter
import org.apache.hadoop.mapreduce.lib.reduce.WrappedReducer
import org.apache.hadoop.mapreduce.task.{
  JobContextImpl,
  MapContextImpl,
  ReduceContextImpl,
  TaskAttemptContextImpl
}
import org.apache.hadoop.mapred.RawKeyValueIterator
import org.apache.hadoop.util.{Progress, ReflectionUtils}

/** Runs a configured `Job` in-process WITHOUT the job runner library: the real input format, record
  * reader, mapper class, partitioner and reducer class are executed through Hadoop's own
  * `MapContextImpl` / `ReduceContextImpl`, with the real `MultipleOutputs`, `FileOutputCommitter`
  * and SequenceFile/gzip writers on the local file system. The only simulated part is the shuffle:
  * map output pairs are kept in memory, partitioned with the job's partitioner, sorted by key and
  * grouped here. This is NOT the local job runner; `LocalJobRunnerSpec` runs the same jobs through
  * the required `hadoop-mapreduce-client-common` dependency.
  */
object MrHarness {

  final case class Result(
      counters: Map[String, Long],
      outputDir: JPath,
      mapTasks: Int,
      reduceTasks: Int,
      shuffledPairs: Int,
      partitionSizes: Vector[Int]
  )

  private final class MemReporter(val counters: Counters) extends StatusReporter {
    override def getCounter(name: Enum[?]): Counter = counters.findCounter(name)
    override def getCounter(group: String, name: String): Counter =
      counters.findCounter(group, name)
    override def progress(): Unit = ()
    override def getProgress: Float = 0.0f
    override def setStatus(status: String): Unit = ()
  }

  private final class Collect extends RecordWriter[Text, Text] {
    val buf = ArrayBuffer.empty[(Text, Text)]
    override def write(k: Text, v: Text): Unit = buf += ((new Text(k), new Text(v)))
    override def close(ctx: TaskAttemptContext): Unit = ()
  }

  /** Serves sorted pairs as serialized Writable bytes, the way a merged shuffle does. */
  private final class PairIterator(pairs: Vector[(Text, Text)]) extends RawKeyValueIterator {
    private var i = -1
    private val keyBuf = new DataInputBuffer
    private val valBuf = new DataInputBuffer
    private def load(t: Text, into: DataInputBuffer): Unit = {
      val o = new DataOutputBuffer
      t.write(o)
      into.reset(java.util.Arrays.copyOf(o.getData, o.getLength), o.getLength)
    }
    override def getKey: DataInputBuffer = keyBuf
    override def getValue: DataInputBuffer = valBuf
    override def next(): Boolean = {
      i += 1
      if (i < pairs.size) { load(pairs(i)._1, keyBuf); load(pairs(i)._2, valBuf); true }
      else false
    }
    override def close(): Unit = ()
    override def getProgress: Progress = new Progress
  }

  def run(job: Job): Result = {
    val conf = job.getConfiguration
    val jobId = new JobID("harness", 1)
    val counters = new Counters
    val reporter = new MemReporter(counters)
    val out = new Path(conf.get("mapreduce.output.fileoutputformat.outputdir"))
    val jobCtx = new JobContextImpl(conf, jobId)
    val committer = new FileOutputCommitter(
      out,
      new TaskAttemptContextImpl(conf, new TaskAttemptID("harness", 1, TaskType.MAP, 0, 0))
    )
    committer.setupJob(jobCtx)

    // ---- map phase: one task per real split ----
    val format = ReflectionUtils.newInstance(job.getInputFormatClass, conf)
    val splits = format.getSplits(jobCtx).asScala.toVector
    val shuffled = ArrayBuffer.empty[(Text, Text)]
    splits.zipWithIndex.foreach { (split, i) =>
      val attempt = new TaskAttemptID("harness", 1, TaskType.MAP, i, 0)
      val tac = new TaskAttemptContextImpl(conf, attempt, reporter)
      val taskCommitter = new FileOutputCommitter(out, tac)
      taskCommitter.setupTask(tac)
      val reader = format
        .createRecordReader(split, tac)
        .asInstanceOf[RecordReader[Any, Any]]
      reader.initialize(split, tac)
      val collect = new Collect
      val mapCtx = new MapContextImpl[Any, Any, Text, Text](
        conf,
        attempt,
        reader,
        collect,
        taskCommitter,
        reporter,
        split
      )
      val wrapped = new WrappedMapper[Any, Any, Text, Text]().getMapContext(mapCtx)
      val mapper = ReflectionUtils
        .newInstance(job.getMapperClass, conf)
        .asInstanceOf[Mapper[Any, Any, Text, Text]]
      try mapper.run(wrapped)
      finally reader.close()
      shuffled ++= collect.buf
      if (taskCommitter.needsTaskCommit(tac)) taskCommitter.commitTask(tac)
    }

    // ---- shuffle (simulated): partition, sort, group ----
    val reducers = job.getNumReduceTasks
    val partitioner = ReflectionUtils
      .newInstance(job.getPartitionerClass, conf)
      .asInstanceOf[org.apache.hadoop.mapreduce.Partitioner[Text, Text]]
    val parts = Vector.fill(reducers)(ArrayBuffer.empty[(Text, Text)])
    shuffled.foreach((k, v) => parts(partitioner.getPartition(k, v, reducers)) += ((k, v)))

    // ---- reduce phase ----
    parts.zipWithIndex.foreach { (part, r) =>
      val attempt = new TaskAttemptID("harness", 1, TaskType.REDUCE, r, 0)
      val tac = new TaskAttemptContextImpl(conf, attempt, reporter)
      val taskCommitter = new FileOutputCommitter(out, tac)
      taskCommitter.setupTask(tac)
      val collect = new Collect
      // sorted with the job's SORT comparator (default: Text order) and grouped with the job's
      // GROUPING comparator (secondary sort); equal keys keep arrival order, as a real merge may
      val sortCmp = job.getSortComparator.asInstanceOf[RawComparator[Any]]
      val groupCmp = job.getGroupingComparator.asInstanceOf[RawComparator[Text]]
      def raw(t: Text): Array[Byte] = {
        val o = new DataOutputBuffer
        t.write(o)
        java.util.Arrays.copyOf(o.getData, o.getLength)
      }
      val sorted = part
        .map((k, v) => (raw(k), k, v))
        .sortWith((a, b) => sortCmp.compare(a._1, 0, a._1.length, b._1, 0, b._1.length) < 0)
        .map(x => (x._2, x._3))
        .toVector
      val redCtx = new ReduceContextImpl[Text, Text, Text, Text](
        conf,
        attempt,
        new PairIterator(sorted),
        counters.findCounter("harness", "in-keys"),
        counters.findCounter("harness", "in-values"),
        collect,
        taskCommitter,
        reporter,
        groupCmp,
        classOf[Text],
        classOf[Text]
      )
      val wrapped = new WrappedReducer[Text, Text, Text, Text]().getReducerContext(redCtx)
      val reducer = ReflectionUtils
        .newInstance(job.getReducerClass, conf)
        .asInstanceOf[Reducer[Text, Text, Text, Text]]
      reducer.run(wrapped) // setup, one reduce() per key group read through Hadoop, cleanup
      if (taskCommitter.needsTaskCommit(tac)) taskCommitter.commitTask(tac)
    }
    committer.commitJob(jobCtx)

    val flat = counters
      .getGroup(classOf[ScholarChainCounters].getName)
      .iterator()
      .asScala
      .map(c => c.getName -> c.getValue)
      .filter(_._2 != 0L)
      .toMap ++ JobSupport.prePassCounters(counters)
    Result(
      flat,
      java.nio.file.Paths.get(out.toUri),
      splits.size,
      reducers,
      shuffled.size,
      parts.map(_.size)
    )
  }
}

/** Reads job output streams back from a committed job directory. */
object OutputReader {

  private def partFiles(dir: JPath): Vector[JPath] =
    if (!Files.isDirectory(dir)) Vector.empty
    else
      Files
        .list(dir)
        .iterator()
        .asScala
        .toVector
        .filter(p => p.getFileName.toString.startsWith("part-"))
        .sortBy(_.getFileName.toString)

  /** (key, value) rows of an entity stream (`SequenceFile<Text,Text>`), sorted for comparison. */
  def sequence(
      jobDir: JPath,
      stream: String,
      conf: Configuration = new Configuration()
  ): Vector[(String, String)] =
    partFiles(jobDir.resolve(stream)).flatMap { f =>
      val r = new SequenceFile.Reader(conf, SequenceFile.Reader.file(new Path(f.toUri)))
      try {
        val k = new Text; val v = new Text
        val rows = Vector.newBuilder[(String, String)]
        while (r.next(k, v)) rows += ((k.toString, v.toString))
        rows.result()
      } finally r.close()
    }

  /** Compression facts of the first part file of a SequenceFile stream. */
  def sequenceInfo(
      jobDir: JPath,
      stream: String,
      conf: Configuration = new Configuration()
  ): (Boolean, String) = {
    val f = partFiles(jobDir.resolve(stream)).head
    val r = new SequenceFile.Reader(conf, SequenceFile.Reader.file(new Path(f.toUri)))
    try
      (
        r.isBlockCompressed,
        Option(r.getCompressionCodec).map(_.getClass.getSimpleName).getOrElse("none")
      )
    finally r.close()
  }

  /** Lines of a gzip text stream. */
  def lines(jobDir: JPath, stream: String): Vector[String] =
    partFiles(jobDir.resolve(stream)).flatMap { f =>
      val bytes = Files.readAllBytes(f)
      val in: InputStream =
        if (f.getFileName.toString.endsWith(".gz"))
          new GZIPInputStream(new ByteArrayInputStream(bytes))
        else new ByteArrayInputStream(bytes)
      try new String(in.readAllBytes(), StandardCharsets.UTF_8).linesIterator.toVector
      finally in.close()
    }

  def files(jobDir: JPath, stream: String): Vector[String] =
    partFiles(jobDir.resolve(stream)).map(_.getFileName.toString)
}

/** A `JobExecutor` that runs a job through `MrHarness` (SIMULATED shuffle, not MapReduce). Only for
  * tests that need the pipeline driver without the local job runner; anything produced with it must
  * be described as a harness run.
  */
object HarnessExecutor extends JobExecutor {
  val name: String = JobSupport.HarnessExecutor

  def execute(job: org.apache.hadoop.mapreduce.Job): Either[String, Map[String, Long]] =
    try Right(MrHarness.run(job).counters)
    catch { case scala.util.control.NonFatal(e) => Left(s"harness failed: $e") }
}
