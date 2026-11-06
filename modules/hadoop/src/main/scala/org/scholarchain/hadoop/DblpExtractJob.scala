package org.scholarchain.hadoop

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.{Job, Mapper, Reducer}
import org.apache.hadoop.mapreduce.lib.input.FileInputFormat
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs
import org.scholarchain.core.SourceType

/** Job 1: DBLP extraction.
  *
  * Input: DBLP XML (`XmlRecordInputFormat`: each mapper gets whole records, key = byte offset).
  * Map: parse one record (`DblpMapLogic`), validate through `Contracts.write`; emit
  * `(<stream>\u0001<id>, JSON)` for `works` (id = workId) and `venues` (id = venueId); rejects,
  * identifier evidence and invalid-ORCID evidence are written map-side (not shuffled). Reduce: all
  * values of one key (`GroupResolver`): duplicates and conflicts, then the winner to `works` plus
  * one `mentions` line per author (key = mentionId) or to `venues`. Partitioning: `HashPartitioner`
  * on the shuffle key. Reducers: `RunConfig.reducersFor(Name)`.
  *
  * Output: `<root>/<snapshot>/<runId>/dblp-extract/{works,mentions,venues,conflicts,rejects,
  * invalid-orcid-evidence,identifier-evidence}/part-*`. The teams input of the pair job is the
  * `works` stream itself (ordered authors inside each work), see the README.
  */
object DblpExtractJob {
  val Name = "dblp-extract"

  val Streams_ : Seq[String] = Seq(
    Streams.Works,
    Streams.Mentions,
    Streams.Venues,
    Streams.Conflicts,
    Streams.Rejects,
    Streams.InvalidOrcid,
    Streams.IdentifierEvidence
  )

  type MapCtx = Mapper[LongWritable, XmlChunk, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  final class DblpMapper extends Mapper[LongWritable, XmlChunk, Text, Text] {
    private var rc: RunConfig = _
    private var logic: DblpMapLogic = _
    private var mos: MultipleOutputs[Text, Text] = _

    override def setup(context: MapCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      val table = DblpEntityTable.load(rc.dtdPath) match {
        case Right(t)  => t
        case Left(why) => throw new IllegalStateException(s"pinned DTD not usable: $why")
      }
      logic = new DblpMapLogic(new DblpRecordParser(table))
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def map(key: LongWritable, chunk: XmlChunk, context: MapCtx): Unit = {
      val path = JobSupport.inputPath(context.getInputSplit)
      val ctx = Ctx(
        rc.runId,
        SourceType.DBLP,
        rc.sourceVersion("dblp"),
        path,
        DblpRecordParser.RuleVersion,
        DblpRecordParser.Stage
      )
      val outcome = DblpExtractJob.chunkOutcome(ctx, logic, chunk)
      JobSupport.write(outcome, context, mos, shuffle = true)
    }

    override def cleanup(context: MapCtx): Unit = mos.close()
  }

  /** The outcome for one scanned chunk, including the reader's failure statuses. */
  def chunkOutcome(ctx: Ctx, logic: DblpMapLogic, chunk: XmlChunk): Outcome = {
    def failure(code: String, counter: ScholarChainCounters, detail: String): Outcome =
      Outcome.empty
        .count(ScholarChainCounters.INPUT_RECORDS)
        .count(counter)
        .reject(ctx.reject(s"${chunk.name}@${chunk.offset}", chunk.offset, code, detail))
    chunk.status match {
      case XmlChunk.Ok       => logic.map(ctx, chunk.text.toString, chunk.offset, chunk.length)
      case XmlChunk.TooLarge =>
        failure(
          ReasonCode.RecordTooLarge,
          ScholarChainCounters.RECORD_TOO_LARGE,
          chunk.text.toString
        )
      case XmlChunk.Truncated =>
        failure(
          ReasonCode.TruncatedRecord,
          ScholarChainCounters.TRUNCATED_RECORD,
          chunk.text.toString
        )
      case XmlChunk.Malformed =>
        failure(
          ReasonCode.XmlMalformed,
          ScholarChainCounters.XML_MALFORMED,
          chunk.text.toString
        )
      case _ =>
        failure(
          ReasonCode.BadEncoding,
          ScholarChainCounters.XML_MALFORMED,
          s"bytes are not valid in the declared charset: ${chunk.text}"
        )
    }
  }

  final class DblpReducer extends Reducer[Text, Text, Text, Text] {
    private var resolver: GroupResolver = _
    private var mos: MultipleOutputs[Text, Text] = _

    override def setup(context: RedCtx): Unit = {
      val rc = JobSupport.readRunConfig(context.getConfiguration)
      resolver = new GroupResolver(rc.runId, DblpRecordParser.Stage, "dblp")
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val outcome = resolver.resolve(key.toString, values.iterator().asScala.map(_.toString))
      JobSupport.write(outcome, context, mos, shuffle = false)
    }

    override def cleanup(context: RedCtx): Unit = mos.close()
  }

  /** Builds the configured (not submitted) job. */
  def configure(conf: Configuration, rc: RunConfig, input: String): Job = {
    JobSupport.putRunConfig(conf, rc)
    val job = Job.getInstance(conf, s"${Name}-${rc.runId}")
    job.setJarByClass(DblpExtractJob.getClass)
    job.setInputFormatClass(classOf[XmlRecordInputFormat])
    FileInputFormat.addInputPath(job, new Path(input))
    job.setMapperClass(classOf[DblpMapper])
    job.setReducerClass(classOf[DblpReducer])
    JobSupport.configureOutputs(job, rc, Name, Streams_)
    job
  }

  /** Runs the job in-process (local job runner when `mapreduce.framework.name=local`). */
  def run(conf: Configuration, rc: RunConfig, input: String): Either[String, JobResult] =
    for {
      _ <- Either.cond(rc.problems.isEmpty, (), rc.problems.mkString("; "))
      _ <- JobSupport.requireFresh(conf, rc.jobDir(Name))
      job = configure(conf, rc, input)
      started = System.nanoTime()
      ok = job.waitForCompletion(true)
      result = JobResult(Name, ok, JobSupport.counterMap(job), rc.jobDir(Name))
      _ = if (ok)
        JobSupport.writeJobManifest(
          job.getConfiguration,
          rc,
          Name,
          DblpRecordParser.RuleVersion,
          Seq(input),
          result,
          (System.nanoTime() - started) / 1000000L
        )
    } yield result
}
