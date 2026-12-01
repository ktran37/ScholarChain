package org.scholarchain.hadoop

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{Text, WritableComparable, WritableComparator}
import org.apache.hadoop.mapreduce.{Job, Mapper, Partitioner, Reducer}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, SequenceFileInputFormat}
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs
import org.scholarchain.core.*

/** Partitions on the BLOCK (stream, type, key) part of the composite shuffle key only, so all
  * members of one block reach one reducer whatever their member suffix. `String.hashCode` is
  * specified by the JLS, so the partition is the same on every JVM.
  */
final class BlockPartitioner extends Partitioner[Text, Text] {
  override def getPartition(key: Text, value: Text, numPartitions: Int): Int =
    (BlockingLogic.groupOf(key.toString).hashCode & Int.MaxValue) % numPartitions
}

/** Groups reducer input by the block part of the key; the (default) sort comparator orders by the
  * whole key, i.e. by member ID and value hash inside a block: this is the secondary sort that lets
  * the reducer stream a block in a deterministic order with bounded memory.
  */
final class BlockGroupingComparator extends WritableComparator(classOf[Text], true) {
  override def compare(a: WritableComparable[?], b: WritableComparable[?]): Int =
    BlockingLogic.groupOf(a.toString).compareTo(BlockingLogic.groupOf(b.toString))
}

/** Job 4: blocking and candidate generation (`BlockingLogic` has the full contract: block types,
  * features, bound, overflow, secondary sort).
  *
  * Input (`RunConfig.inputPaths("works")`): `SequenceFile<workId, WorkRecord JSON>` stream
  * directories (comma-separated). Map: one row per (block type, block key, member) under the
  * shuffle key `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>`. Partitioner
  * `BlockPartitioner`, grouping comparator `BlockGroupingComparator`, default Text sort comparator.
  * Reduce: `BlockingLogic.reduce` with `RunConfig.maxBlockSize`; a reducer never holds more than
  * `maxBlockSize` members; with `RunConfig.maxCandidatesPerMember` K > 0 a block of more than
  * `2K + 1` members keeps only its hash-ring pairs (`BlockingLogic.CandidateCapVersion`). Output:
  * `<root>/<snapshot>/<runId>/blocking/{match-candidates,block-overflow,rejects,stats}/part-*`.
  *
  * P04-LATE-02: when `configure` gets the finished `block-size` directory (the pipeline always
  * passes it), every map task loads its oversize-key list (`BlockSizeJob.loadIndex`, at most
  * `BlockSizeLogic.MaxIndexEntries` entries; above that the list is not used and
  * `PREPASS_INDEX_OVER_CEILING` is counted) and sends the members of an oversize key under
  * `blockchunk\u0001<type>\u0001<key>\u0001<chunk>/<chunks>/<size>` (one reduce group per chunk of
  * at most the bound, `BlockingLogic.reduceChunk`) instead of the plain block key.
  */
object BlockingJob {
  val Name = "blocking"
  val Streams_ : Seq[String] =
    Seq(Streams.MatchCandidates, Streams.BlockOverflow, Streams.Rejects, Streams.Stats)

  type MapCtx = Mapper[Text, Text, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  def params(rc: RunConfig): BlockParams =
    BlockParams(
      rc.runId,
      rc.datasetSnapshot,
      rc.inputPaths.getOrElse("works", ""),
      rc.maxBlockSize,
      rc.maxTeamSize,
      BlockingLogic.ruleVersionFor(rc.maxCandidatesPerMember),
      rc.maxCandidatesPerMember
    )

  /** Configuration key of the finished `block-size` job directory (set by `configure` when the
    * pipeline ran the pre-pass). Unset: no re-keying, the reducer-side bound only (the behaviour
    * before P04-LATE-02; `BLOCK_SUMMARY` then says `boundStage: "reducer"`).
    */
  val PrePassDirKey = "scholarchain.blocking.prePassDir"

  /** Ceiling of the loaded oversize list (default `BlockSizeLogic.MaxIndexEntries`; tests lower
    * it). Not a run-config field and not part of the run ID.
    */
  val PrePassCeilingKey = "scholarchain.blocking.prePassMaxEntries"

  /** Shuffle streams of the blocking mapper: plain blocks and the chunks of oversize blocks. */
  val ShuffledStreams: Set[String] =
    Set(BlockingLogic.ShuffleStream, BlockingLogic.ChunkShuffleStream)

  final class BlockMapper extends Mapper[Text, Text, Text, Text] {
    private var rc: RunConfig = _
    private var p: BlockParams = _
    private var mos: MultipleOutputs[Text, Text] = _
    private var oversize: OversizeIndex = OversizeIndex.Empty

    override def setup(context: MapCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      p = params(rc)
      mos = new MultipleOutputs[Text, Text](context)
      Option(context.getConfiguration.get(PrePassDirKey)).filter(_.nonEmpty).foreach { dir =>
        val ceiling = context.getConfiguration
          .getInt(PrePassCeilingKey, BlockSizeLogic.MaxIndexEntries)
        oversize = BlockSizeJob.loadIndex(context.getConfiguration, dir, ceiling)
        if (oversize.overCeiling)
          context.getCounter(BlockSizeJob.CounterGroup, "PREPASS_INDEX_OVER_CEILING").increment(1L)
      }
    }

    override def map(key: Text, value: Text, context: MapCtx): Unit = {
      val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
      val outcome = Contracts.read[WorkRecord](value.toString) match {
        case Right(w) =>
          base ++ BlockingLogic.mapWork(w, p, oversize).count(ScholarChainCounters.ACCEPTED)
        case Left(vs) =>
          val ctx = Ctx(
            rc.runId,
            SourceType.DERIVED,
            rc.datasetSnapshot,
            JobSupport.inputPath(context.getInputSplit),
            p.ruleVersion,
            Name
          )
          base
            .count(ScholarChainCounters.SCHEMA_FAILURE)
            .reject(
              ctx.reject(key.toString, -1L, ReasonCode.SchemaFailure, RejectRecord.detailOf(vs))
            )
      }
      JobSupport.write(
        outcome,
        context,
        mos,
        shuffle = true,
        None,
        ShuffledStreams
      )
    }

    override def cleanup(context: MapCtx): Unit = mos.close()
  }

  final class BlockReducer extends Reducer[Text, Text, Text, Text] {
    private var p: BlockParams = _
    private var mos: MultipleOutputs[Text, Text] = _
    private var stats = BlockStats()

    override def setup(context: RedCtx): Unit = {
      p = params(JobSupport.readRunConfig(context.getConfiguration))
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val group = BlockingLogic.groupOf(key.toString) // before iterating: the key object is reused
      val sink = new JobSupport.HadoopSink(context, mos)
      val in = values.iterator().asScala.map(_.toString)
      if (group.startsWith(BlockingLogic.ChunkShuffleStream + "\u0001")) {
        val (s, facts) = BlockingLogic.reduceChunk(group, in, p, sink)
        if (facts.overBound > 0L)
          context
            .getCounter(BlockSizeJob.CounterGroup, "PREPASS_CHUNK_OVER_BOUND")
            .increment(facts.overBound)
        stats = stats.merge(s)
      } else stats = stats.merge(BlockingLogic.reduce(group, in, p, sink))
    }

    override def cleanup(context: RedCtx): Unit = {
      JobSupport.writeStats(
        mos,
        ujson.write(
          ujson.Obj(
            "statsSchemaVersion" -> "stats-v1",
            "job" -> Name,
            "blocks" -> ujson.Num(stats.blocks.toDouble),
            "oversizedBlocks" -> ujson.Num(stats.oversizedBlocks.toDouble),
            "largestBlockSize" -> ujson.Num(stats.largestSize.toDouble),
            "largestBlockType" -> stats.largestType,
            "largestBlockKey" -> stats.largestKey,
            "peakBufferedMembers" -> stats.peakBuffered
          )
        )
      )
      mos.close()
    }
  }

  /** @param prePassDir
    *   the finished `block-size` job directory of the same input and settings (the pipeline passes
    *   it); `None` keeps the reducer-side bound only
    */
  def configure(conf: Configuration, rc: RunConfig, prePassDir: Option[String] = None): Job = {
    JobSupport.putRunConfig(conf, rc)
    prePassDir.foreach(conf.set(PrePassDirKey, _))
    val job = Job.getInstance(conf, s"$Name-${rc.runId}")
    job.setJarByClass(BlockingJob.getClass)
    job.setInputFormatClass(classOf[SequenceFileInputFormat[Text, Text]])
    rc.inputPaths.get("works").toSeq.flatMap(JobSupport.splitPaths).foreach { p =>
      FileInputFormat.addInputPath(job, new Path(p))
    }
    job.setMapperClass(classOf[BlockMapper])
    job.setReducerClass(classOf[BlockReducer])
    JobSupport.configureOutputs(job, rc, Name, Streams_)
    job.setPartitionerClass(classOf[BlockPartitioner])
    job.setGroupingComparatorClass(classOf[BlockGroupingComparator])
    job
  }
}
