package org.scholarchain.hadoop

import java.io.{BufferedReader, InputStreamReader}
import java.nio.charset.StandardCharsets

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.Text
import org.apache.hadoop.io.compress.CompressionCodecFactory
import org.apache.hadoop.mapreduce.{Job, Mapper, Reducer}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, SequenceFileInputFormat}
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs
import org.scholarchain.core.*

/** One oversize block as found by the `block-size` pre-pass (P04-LATE-02).
  *
  * @param boundaries
  *   the member IDs at distinct ranks `bound, 2 * bound, ...` in the reducer's member order (the
  *   Text byte order of `<memberId>\u0001<valueHash>`); chunk `c` holds the distinct ranks
  *   `[c * bound, (c + 1) * bound)`, exactly the `BLOCK_CHUNK` rows the reducer-side bound writes
  */
final case class OversizeBlock(
    blockType: String,
    blockKey: String,
    size: Long,
    bound: Int,
    boundaries: Vector[String]
) {
  val chunks: Int = boundaries.size + 1
  private val bounds: Array[Array[Byte]] = boundaries.map(OversizeIndex.sortBytes).toArray

  /** Chunk of a member: the number of boundaries at or before it in the reducer's order. */
  def chunkOf(memberId: String): Int = {
    val x = OversizeIndex.sortBytes(memberId)
    var lo = 0
    var hi = bounds.length // invariant: bounds(< lo) <= x, bounds(>= hi) > x
    while (lo < hi) {
      val mid = (lo + hi) >>> 1
      if (OversizeIndex.compareBytes(bounds(mid), x) <= 0) lo = mid + 1 else hi = mid
    }
    lo
  }

  def chunkTag(chunk: Int): String = s"$chunk/$chunks/$size"
}

/** The oversize keys the blocking mapper re-keys. `overCeiling`: the side output had more than
  * `BlockSizeLogic.MaxIndexEntries` entries, so it was NOT loaded (no key is re-keyed; every block
  * keeps the reducer-side bound, `boundStage: "reducer"`).
  */
final class OversizeIndex private (
    val blocks: Map[(String, String), OversizeBlock],
    val overCeiling: Boolean
) {
  def get(blockType: String, blockKey: String): Option[OversizeBlock] =
    if (blocks.isEmpty) None else blocks.get((blockType, blockKey))
  def entries: Long = blocks.valuesIterator.map(b => 1L + b.boundaries.size).sum
}

object OversizeIndex {
  val Empty: OversizeIndex = new OversizeIndex(Map.empty, false)
  val OverCeiling: OversizeIndex = new OversizeIndex(Map.empty, true)

  /** The bytes the shuffle sorts a member by within a block (`<memberId>\u0001...`). */
  def sortBytes(memberId: String): Array[Byte] =
    (memberId + "\u0001").getBytes(StandardCharsets.UTF_8)

  /** Unsigned lexicographic byte order (the order of Hadoop's `Text` sort comparator). */
  def compareBytes(a: Array[Byte], b: Array[Byte]): Int = {
    val n = math.min(a.length, b.length)
    var i = 0
    while (i < n) {
      val d = (a(i) & 0xff) - (b(i) & 0xff)
      if (d != 0) return d
      i += 1
    }
    a.length - b.length
  }

  /** Parses `oversize-keys` lines. Stops at the first entry above `ceiling` (one entry per key plus
    * one per boundary) and returns `OverCeiling`; a malformed line is an error (the side output is
    * written by the pre-pass only, so it means a broken run).
    */
  def fromLines(lines: Iterator[String], ceiling: Int): Either[String, OversizeIndex] = {
    val acc = Map.newBuilder[(String, String), OversizeBlock]
    var total = 0L
    var over = false
    var bad: Option[String] = None
    while (!over && bad.isEmpty && lines.hasNext) {
      val line = lines.next()
      if (line.nonEmpty) {
        val parsed = for {
          v <- J.parsed(line)
          t <- J.str(v, "blockType").toRight("no blockType")
          k <- J.str(v, "blockKey").toRight("no blockKey")
          size <- J.at(v, "size").collect { case ujson.Num(d) => d.toLong }.toRight("no size")
          bound <- J.int(v, "bound").toRight("no bound")
        } yield (
          v,
          OversizeBlock(
            t,
            k,
            size,
            bound,
            J.arr(v, "boundaries").collect { case ujson.Str(s) => s }
          )
        )
        parsed match {
          case Left(why)     => bad = Some(s"oversize-keys: $why in $line")
          case Right((v, b)) =>
            if (J.at(v, "overCeiling").contains(ujson.Bool(true))) over = true
            else {
              total += 1L + b.boundaries.size
              if (total > ceiling) over = true else acc += ((b.blockType, b.blockKey) -> b)
            }
        }
      }
    }
    bad match {
      case Some(why) => Left(why)
      case None      => Right(if (over) OverCeiling else new OversizeIndex(acc.result(), false))
    }
  }
}

/** Pure logic of the `block-size` pre-pass reducer. */
object BlockSizeLogic {
  val SchemaVersion = "block-oversize-v1"

  /** Explicit ceiling of the oversize list that the blocking mapper holds in memory: entries = one
    * per oversize key plus one per chunk boundary (`ceil(size / bound) - 1` per key). With the
    * default bound 500 this covers, for example, 10,000 oversize keys holding 45 million member
    * entries. Above it the list is not used (see `OversizeIndex.OverCeiling`): the run stays
    * correct, every block keeps the reducer-side bound, the blocking map tasks count
    * `PREPASS_INDEX_OVER_CEILING` and every summary says `boundStage: "reducer"`.
    */
  val MaxIndexEntries: Int = 100000

  /** What one pre-pass reduce group saw (copied into the `ScholarChainBlockPrePass` counters). */
  final case class Facts(
      members: Long,
      oversize: Long,
      boundaries: Long,
      overCeiling: Long
  )

  /** Counts the DISTINCT members of one plain block group (members arrive sorted by member id then
    * value hash; a repeated id is not counted again, exactly as in `BlockingLogic.reduce`,
    * including its unparsable-value and empty-id behaviour) and holds O(1) state plus at most
    * `ceiling` boundary IDs. Writes one `oversize-keys` line only when the distinct size is above
    * the key's bound (`BlockingLogic.boundFor`).
    */
  def reduce(
      groupKey: String,
      values: Iterator[String],
      p: BlockParams,
      emit: String => Unit,
      ceiling: Int = MaxIndexEntries
  ): Facts = {
    val parts = groupKey.split('\u0001')
    val (blockType, blockKey) =
      if (parts.length >= 3) (parts(1), parts(2)) else ("UNKNOWN", groupKey)
    val bound = BlockingLogic.boundFor(blockType, p.maxBlockSize)
    val boundaries = ArrayBuffer.empty[String]
    var size = 0L
    var over = false
    var lastId = ""
    while (values.hasNext) {
      Member.parse(values.next()) match {
        case Right(m) if m.id != lastId =>
          lastId = m.id
          if (size > 0 && size % bound == 0) {
            if (boundaries.size < ceiling) boundaries += m.id else over = true
          }
          size += 1
        case _ => ()
      }
    }
    if (size <= bound) Facts(size, 0L, 0L, 0L)
    else {
      val chunks = boundaries.size + 1
      val o = ujson.Obj(
        "oversizeSchemaVersion" -> SchemaVersion,
        "blockType" -> blockType,
        "blockKey" -> blockKey,
        "size" -> ujson.Num(size.toDouble),
        "bound" -> bound,
        "chunks" -> (if (over) ujson.Num(math.ceil(size.toDouble / bound)) else ujson.Num(chunks))
      )
      if (over) o("overCeiling") = true
      else o("boundaries") = ujson.Arr.from(boundaries.map(ujson.Str(_)))
      o("ruleVersion") = BlockingLogic.BlockPrePassRuleVersion
      o("runId") = p.runId
      o("inputPath") = p.inputPath
      emit(ujson.write(o))
      Facts(size, 1L, boundaries.size.toLong, if (over) 1L else 0L)
    }
  }
}

/** Job 4a, `block-size` (P04-LATE-02): the pre-pass that makes the block size bound take effect
  * BEFORE the blocking shuffle.
  *
  * Input: the blocking input (`team-pair/selected-works`). Map: `BlockingLogic.mapWork` with
  * `OversizeIndex.Empty` (the same block keys, member JSON and shuffle key
  * `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` as the blocking job; nothing
  * else is written). Partitioner, grouping and sort: those of `BlockingJob`. Reduce:
  * `BlockSizeLogic.reduce`, exact distinct-member count per block key with O(1) memory (plus at
  * most `MaxIndexEntries` boundary IDs). Output: `<run>/block-size/oversize-keys/part-*` (gzip JSON
  * lines, schema `block-oversize-v1`), one line per key whose distinct size is above its bound,
  * with `size`, `bound`, `chunks`, the chunk `boundaries`, `ruleVersion`, `runId` and `inputPath`.
  * Counters (group `ScholarChainBlockPrePass`, reported in the job and run manifests):
  * `PREPASS_INPUT_RECORDS`, `PREPASS_SCHEMA_FAILURE`, `PREPASS_KEYS`, `PREPASS_MEMBERS`,
  * `PREPASS_OVERSIZE_KEYS`, `PREPASS_BOUNDARIES`, `PREPASS_KEYS_OVER_CEILING`. Not exported:
  * `PipelineDriver.ExportMap` is unchanged.
  */
object BlockSizeJob {
  val Name = "block-size"
  val CounterGroup = "ScholarChainBlockPrePass"

  type MapCtx = Mapper[Text, Text, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  final class SizeMapper extends Mapper[Text, Text, Text, Text] {
    private var p: BlockParams = _

    override def setup(context: MapCtx): Unit =
      p = BlockingJob.params(JobSupport.readRunConfig(context.getConfiguration))

    override def map(key: Text, value: Text, context: MapCtx): Unit = {
      context.getCounter(CounterGroup, "PREPASS_INPUT_RECORDS").increment(1L)
      Contracts.read[WorkRecord](value.toString) match {
        case Right(w) =>
          BlockingLogic.mapWork(w, p).emissions.foreach { e =>
            if (e.stream == BlockingLogic.ShuffleStream)
              context.write(new Text(Streams.shuffleKey(e.stream, e.key)), new Text(e.value))
          }
        case Left(_) =>
          // the blocking job counts and rejects the same record; the pre-pass only counts it
          context.getCounter(CounterGroup, "PREPASS_SCHEMA_FAILURE").increment(1L)
      }
    }
  }

  final class SizeReducer extends Reducer[Text, Text, Text, Text] {
    private var p: BlockParams = _
    private var mos: MultipleOutputs[Text, Text] = _

    override def setup(context: RedCtx): Unit = {
      p = BlockingJob.params(JobSupport.readRunConfig(context.getConfiguration))
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val group = BlockingLogic.groupOf(key.toString)
      val f = BlockSizeLogic.reduce(
        group,
        values.iterator().asScala.map(_.toString),
        p,
        line => JobSupport.writeStream(mos, Streams.OversizeKeys, "", line)
      )
      def c(name: String, n: Long): Unit =
        if (n != 0L) context.getCounter(CounterGroup, name).increment(n)
      c("PREPASS_KEYS", 1L)
      c("PREPASS_MEMBERS", f.members)
      c("PREPASS_OVERSIZE_KEYS", f.oversize)
      c("PREPASS_BOUNDARIES", f.boundaries)
      c("PREPASS_KEYS_OVER_CEILING", f.overCeiling)
    }

    override def cleanup(context: RedCtx): Unit = mos.close()
  }

  def configure(conf: Configuration, rc: RunConfig): Job = {
    JobSupport.putRunConfig(conf, rc)
    val job = Job.getInstance(conf, s"$Name-${rc.runId}")
    job.setJarByClass(BlockSizeJob.getClass)
    job.setInputFormatClass(classOf[SequenceFileInputFormat[Text, Text]])
    rc.inputPaths.get("works").toSeq.flatMap(JobSupport.splitPaths).foreach { p =>
      FileInputFormat.addInputPath(job, new Path(p))
    }
    job.setMapperClass(classOf[SizeMapper])
    job.setReducerClass(classOf[SizeReducer])
    JobSupport.configureOutputs(job, rc, Name, Seq(Streams.OversizeKeys))
    job.setPartitionerClass(classOf[BlockPartitioner])
    job.setGroupingComparatorClass(classOf[BlockGroupingComparator])
    job
  }

  /** Loads the pre-pass side output of a FINISHED `block-size` job directory (`_SUCCESS` must
    * exist; a missing or unfinished directory is an error, never an empty list). Reads the
    * `oversize-keys` part files in name order and stops above `ceiling` entries.
    */
  def loadIndex(
      conf: Configuration,
      jobDir: String,
      ceiling: Int = BlockSizeLogic.MaxIndexEntries
  ): OversizeIndex = {
    val done = new Path(jobDir, "_SUCCESS")
    if (!done.getFileSystem(conf).exists(done))
      throw new IllegalStateException(
        s"block-size pre-pass output is not complete (no _SUCCESS): $jobDir"
      )
    val dir = s"$jobDir/${Streams.OversizeKeys}"
    val files =
      if (JobSupport.nonEmptyDirs(conf, Seq(dir)).isEmpty) Vector.empty
      else
        JobSupport
          .expandInput(conf, dir)
          .sorted
          .toVector
          .filter(f => new Path(f).getName.startsWith("part-"))
    val factory = new CompressionCodecFactory(conf)
    val readers = ArrayBuffer.empty[BufferedReader]
    try {
      val lines = files.iterator.flatMap { f =>
        val p = new Path(f)
        val raw = p.getFileSystem(conf).open(p)
        val codec = factory.getCodec(p)
        val in = if (codec == null) raw else codec.createInputStream(raw)
        val r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))
        readers += r
        Iterator.continually(r.readLine()).takeWhile(_ != null)
      }
      OversizeIndex
        .fromLines(lines, ceiling)
        .fold(e => throw new IllegalStateException(e), identity)
    } finally readers.foreach(_.close())
  }
}
