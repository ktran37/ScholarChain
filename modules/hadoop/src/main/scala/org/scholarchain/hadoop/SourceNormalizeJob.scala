package org.scholarchain.hadoop

import java.io.{ByteArrayOutputStream, IOException, InputStream}

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.io.compress.CompressionCodecFactory
import org.apache.hadoop.mapreduce.{
  InputSplit,
  Job,
  JobContext,
  Mapper,
  RecordReader,
  Reducer,
  TaskAttemptContext
}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit, MultipleInputs}
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs
import org.scholarchain.core.SourceType

/** Reads one whole (small) XML file as a single `XmlChunk`. Not splittable. Used for ORCID record
  * files: the record is the file. A file larger than `scholarchain.xml.maxRecordBytes` is returned
  * with status `TooLarge` and is rejected, never buffered.
  */
final class WholeFileInputFormat extends FileInputFormat[LongWritable, XmlChunk] {
  override protected def isSplitable(context: JobContext, file: Path): Boolean = false
  override def createRecordReader(
      split: InputSplit,
      context: TaskAttemptContext
  ): RecordReader[LongWritable, XmlChunk] = new WholeFileReader
}

object WholeFileReader {

  /** Decodes a whole file with its declared charset. An unknown or non-ASCII-compatible charset, or
    * bytes invalid in the charset, give status `BadEncoding` (a reject with BAD_ENCODING), never a
    * silent fallback to UTF-8 (the same rule as `XmlRecordInputFormat`).
    */
  def decodeFile(bytes: Array[Byte]): (Int, String) =
    XmlCharset.detect(bytes.take(512)) match {
      case Left(why) => (XmlChunk.BadEncoding, why)
      case Right(cs) =>
        XmlCharset.decode(bytes, cs) match {
          case Right(t)  => (XmlChunk.Ok, t)
          case Left(why) => (XmlChunk.BadEncoding, why)
        }
    }
}

final class WholeFileReader extends RecordReader[LongWritable, XmlChunk] {
  private var done = false
  private val key = new LongWritable(0L)
  private val value = new XmlChunk()
  private var conf: Configuration = _
  private var path: Path = _

  override def initialize(split: InputSplit, context: TaskAttemptContext): Unit = {
    conf = context.getConfiguration
    path = split.asInstanceOf[FileSplit].getPath
  }

  override def nextKeyValue(): Boolean =
    if (done) false
    else {
      done = true
      val limit =
        XmlRecordInputFormat.maxRecordBytes(conf).toLong * 64L // whole files may be larger
      val codec = new CompressionCodecFactory(conf).getCodec(path)
      val fs = path.getFileSystem(conf)
      val raw = fs.open(path)
      val in: InputStream = if (codec == null) raw else codec.createInputStream(raw)
      try {
        val out = new ByteArrayOutputStream()
        val buf = new Array[Byte](1 << 16)
        var total = 0L
        var n = in.read(buf)
        while (n >= 0 && total <= limit) {
          out.write(buf, 0, n); total += n
          n = in.read(buf)
        }
        value.offset = 0L; value.length = total; value.name = "file"
        if (total > limit) {
          value.status = XmlChunk.TooLarge; value.text.set(s"file longer than $limit bytes")
        } else {
          val (status, text) = WholeFileReader.decodeFile(out.toByteArray)
          value.status = status; value.text.set(text)
        }
        true
      } catch { case e: IOException => throw e }
      finally in.close()
    }

  override def getCurrentKey: LongWritable = key
  override def getCurrentValue: XmlChunk = value
  override def getProgress: Float = if (done) 1.0f else 0.0f
  override def close(): Unit = ()
}

/** Job 2: source normalisation of OpenAlex works, OpenAlex authors (enrichment), Crossref works and
  * ORCID synthetic XML.
  *
  * Inputs (`MultipleInputs`): three JSON-lines mappers (`BoundedLineInputFormat`, key = byte offset
  * of the line) and one whole-file XML mapper. Each mapper normalises its source (the `*Logic`
  * classes), writes rejects and evidence map-side, and shuffles entity records under
  * `<stream>\u0001<source>\u0002<id>`: grouping is per (source, id), so the same DOI in OpenAlex
  * and Crossref is never reported as a conflict (they are different sources). The reducer is the
  * shared `GroupResolver` (duplicates, conflicts, winners, mentions).
  *
  * Output: `<root>/<snapshot>/<runId>/source-normalize/{works,mentions,venues,topics,institutions,
  * enrichment,work-topic-links,conflicts,rejects,invalid-orcid-evidence,identifier-evidence}/part-*`.
  */
object SourceNormalizeJob {
  val Name = "source-normalize"
  val Stage = "source-normalize"

  val OpenAlexWorksRule = "hadoop-openalex-works/1"
  val OpenAlexAuthorsRule = "hadoop-openalex-authors/1"
  val CrossrefRule = "hadoop-crossref-works/1"
  val OrcidRule = "hadoop-orcid-xml/1"

  val Streams_ : Seq[String] = Seq(
    Streams.Works,
    Streams.Mentions,
    Streams.Venues,
    Streams.Topics,
    Streams.Institutions,
    Streams.Conflicts,
    Streams.Rejects,
    Streams.InvalidOrcid,
    Streams.IdentifierEvidence,
    Streams.Enrichment,
    Streams.WorkTopicLinks
  )

  type LineCtx = Mapper[LongWritable, XmlChunk, Text, Text]#Context
  type XmlCtx = Mapper[LongWritable, XmlChunk, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  /** Common line-mapper behaviour; subclasses name the source and the logic. */
  abstract class LineMapper(source: SourceType, rule: String)
      extends Mapper[LongWritable, XmlChunk, Text, Text] {
    protected var rc: RunConfig = _
    private var mos: MultipleOutputs[Text, Text] = _
    protected def run(ctx: Ctx, line: String, offset: Long): Outcome

    override def setup(context: LineCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def map(key: LongWritable, chunk: XmlChunk, context: LineCtx): Unit = {
      val ctx = Ctx(
        rc.runId,
        source,
        rc.sourceVersion(source.id),
        JobSupport.inputPath(context.getInputSplit),
        rule,
        Stage
      )
      if (chunk.status == XmlChunk.TooLarge)
        // a line above the limit is counted and rejected, never skipped silently (F12)
        JobSupport.write(
          Outcome.empty
            .count(ScholarChainCounters.INPUT_RECORDS)
            .count(ScholarChainCounters.RECORD_TOO_LARGE)
            .reject(ctx.reject("", key.get, ReasonCode.RecordTooLarge, chunk.text.toString)),
          context,
          mos,
          shuffle = true,
          Some(source.id)
        )
      else if (chunk.status == XmlChunk.BadEncoding)
        // invalid UTF-8 is counted BAD_ENCODING and rejected BAD_ENCODING; it is never decoded
        // with U+FFFD
        JobSupport.write(
          Outcome.empty
            .count(ScholarChainCounters.INPUT_RECORDS)
            .count(ScholarChainCounters.BAD_ENCODING)
            .reject(ctx.reject("", key.get, ReasonCode.BadEncoding, chunk.text.toString)),
          context,
          mos,
          shuffle = true,
          Some(source.id)
        )
      else {
        val line = chunk.text.toString
        // Only a line of ASCII space/tab/LF/CR is blank. String.trim would also treat a
        // control-only line (NUL, VT, FF, ...) as blank and drop it with no reject.
        if (DoiResult.isAsciiBlank(line)) () // a blank line is not a record
        else
          JobSupport.write(run(ctx, line, key.get), context, mos, shuffle = true, Some(source.id))
      }
    }

    override def cleanup(context: LineCtx): Unit = mos.close()
  }

  final class OpenAlexWorksMapper extends LineMapper(SourceType.OPENALEX, OpenAlexWorksRule) {
    private val logic = new OpenAlexWorksLogic
    protected def run(ctx: Ctx, line: String, offset: Long): Outcome = logic.map(ctx, line, offset)
  }

  final class OpenAlexAuthorsMapper extends LineMapper(SourceType.OPENALEX, OpenAlexAuthorsRule) {
    private val logic = new OpenAlexAuthorsLogic
    protected def run(ctx: Ctx, line: String, offset: Long): Outcome = logic.map(ctx, line, offset)
  }

  final class CrossrefWorksMapper extends LineMapper(SourceType.CROSSREF, CrossrefRule) {
    private val logic = new CrossrefWorksLogic
    protected def run(ctx: Ctx, line: String, offset: Long): Outcome = logic.map(ctx, line, offset)
  }

  final class OrcidMapper extends Mapper[LongWritable, XmlChunk, Text, Text] {
    private var rc: RunConfig = _
    private val logic = new OrcidXmlLogic
    private var mos: MultipleOutputs[Text, Text] = _

    override def setup(context: XmlCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def map(key: LongWritable, chunk: XmlChunk, context: XmlCtx): Unit = {
      val ctx = Ctx(
        rc.runId,
        SourceType.ORCID,
        rc.sourceVersion("orcid"),
        JobSupport.inputPath(context.getInputSplit),
        OrcidRule,
        Stage
      )
      val outcome = chunk.status match {
        case XmlChunk.Ok => logic.map(ctx, chunk.text.toString, chunk.length)
        case s           =>
          val code =
            if (s == XmlChunk.TooLarge) ReasonCode.RecordTooLarge else ReasonCode.BadEncoding
          Outcome.empty
            .count(ScholarChainCounters.INPUT_RECORDS)
            .count(
              if (s == XmlChunk.TooLarge) ScholarChainCounters.RECORD_TOO_LARGE
              else ScholarChainCounters.BAD_ENCODING
            )
            .reject(ctx.reject("", 0L, code, chunk.text.toString))
      }
      JobSupport.write(outcome, context, mos, shuffle = true, Some("orcid"))
    }

    override def cleanup(context: XmlCtx): Unit = mos.close()
  }

  final class NormalizeReducer extends Reducer[Text, Text, Text, Text] {
    private var resolver: GroupResolver = _
    private var mos: MultipleOutputs[Text, Text] = _

    override def setup(context: RedCtx): Unit = {
      val rc = JobSupport.readRunConfig(context.getConfiguration)
      resolver = new GroupResolver(rc.runId, Stage, "multi")
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val outcome = resolver.resolve(key.toString, values.iterator().asScala.map(_.toString))
      JobSupport.write(outcome, context, mos, shuffle = false)
    }

    override def cleanup(context: RedCtx): Unit = mos.close()
  }

  /** `RunConfig.inputPaths` keys read by this job. */
  val InputKeys: Seq[String] =
    Seq("openalex-works", "openalex-authors", "crossref-works", "orcid-xml")

  def inputs(rc: RunConfig): Seq[String] = InputKeys.flatMap(rc.inputPaths.get)

  def configure(conf: Configuration, rc: RunConfig): Job = {
    JobSupport.putRunConfig(conf, rc)
    val job = Job.getInstance(conf, s"$Name-${rc.runId}")
    job.setJarByClass(SourceNormalizeJob.getClass)
    // bounded JSON-lines input: a longer line is rejected (RECORD_TOO_LARGE), not skipped
    if (job.getConfiguration.get(BoundedLineInputFormat.MaxLineBytesKey) == null)
      job.getConfiguration.setInt(
        BoundedLineInputFormat.MaxLineBytesKey,
        BoundedLineInputFormat.defaultMaxLineBytes(rc)
      )
    val lines = classOf[BoundedLineInputFormat]
    rc.inputPaths
      .get("openalex-works")
      .foreach(p =>
        MultipleInputs.addInputPath(job, new Path(p), lines, classOf[OpenAlexWorksMapper])
      )
    rc.inputPaths
      .get("openalex-authors")
      .foreach(p =>
        MultipleInputs.addInputPath(job, new Path(p), lines, classOf[OpenAlexAuthorsMapper])
      )
    rc.inputPaths
      .get("crossref-works")
      .foreach(p =>
        MultipleInputs.addInputPath(job, new Path(p), lines, classOf[CrossrefWorksMapper])
      )
    rc.inputPaths
      .get("orcid-xml")
      .foreach(p =>
        MultipleInputs
          .addInputPath(job, new Path(p), classOf[WholeFileInputFormat], classOf[OrcidMapper])
      )
    job.setReducerClass(classOf[NormalizeReducer])
    JobSupport.configureOutputs(job, rc, Name, Streams_)
    job
  }

  def run(conf: Configuration, rc: RunConfig): Either[String, JobResult] =
    for {
      _ <- Either.cond(rc.problems.isEmpty, (), rc.problems.mkString("; "))
      _ <- Either.cond(
        inputs(rc).nonEmpty,
        (),
        s"no input path set; keys: ${InputKeys.mkString(", ")}"
      )
      _ <- JobSupport.requireFresh(conf, rc.jobDir(Name))
      job = configure(conf, rc)
      started = System.nanoTime()
      ok = job.waitForCompletion(true)
      result = JobResult(Name, ok, JobSupport.counterMap(job), rc.jobDir(Name))
      _ = if (ok)
        JobSupport.writeJobManifest(
          job.getConfiguration,
          rc,
          Name,
          Stage,
          inputs(rc),
          result,
          (System.nanoTime() - started) / 1000000L
        )
    } yield result
}
