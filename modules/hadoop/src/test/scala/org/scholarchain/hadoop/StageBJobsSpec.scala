package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.io.{DataOutputBuffer, SequenceFile, Text}
import org.apache.hadoop.io.compress.GzipCodec
import org.apache.hadoop.mapreduce.lib.input.SequenceFileInputFormat
import org.apache.hadoop.mapreduce.lib.output.{FileOutputFormat, SequenceFileOutputFormat}
import org.apache.hadoop.mapreduce.lib.partition.HashPartitioner

/** Wiring of the three Stage B jobs: reducers, partitioners, comparators, compression, inputs. */
class StageBJobsSpec extends munit.FunSuite {
  import PipelineChecks.*

  private val c = rc(
    TestSupport.tempDir("stage-b-cfg"),
    21,
    4,
    Map("works" -> "/a/works,/b/works", "institutions" -> "/a/inst", "enrichment" -> "/a/enr")
  )

  private def common(job: org.apache.hadoop.mapreduce.Job, name: String): Unit = {
    assertEquals(job.getNumReduceTasks, 4)
    assert(job.getConfiguration.getBoolean("mapreduce.map.output.compress", false))
    assertEquals(
      job.getConfiguration.get("mapreduce.map.output.compress.codec"),
      classOf[GzipCodec].getName
    )
    assert(FileOutputFormat.getCompressOutput(job))
    assertEquals(
      SequenceFileOutputFormat.getOutputCompressionType(job),
      SequenceFile.CompressionType.BLOCK
    )
    assertEquals(FileOutputFormat.getOutputPath(job).toString, "file:" + c.jobDir(name))
    assertEquals(JobSupport.readRunConfig(job.getConfiguration).maxBlockSize, c.maxBlockSize)
  }

  test("identifier-join: three inputs, HashPartitioner, explicit reducers and compression") {
    val job = IdentifierJoinJob.configure(new Configuration(), c)
    common(job, IdentifierJoinJob.Name)
    assertEquals(job.getPartitionerClass, classOf[HashPartitioner[?, ?]])
    assertEquals(job.getReducerClass, classOf[IdentifierJoinJob.LinkReducer])
  }

  test("team-pair: SequenceFile input, HashPartitioner on the work ID, explicit reducers") {
    val job = TeamPairJob.configure(new Configuration(), c)
    common(job, TeamPairJob.Name)
    assertEquals(job.getInputFormatClass, classOf[SequenceFileInputFormat[?, ?]])
    assertEquals(job.getPartitionerClass, classOf[HashPartitioner[?, ?]])
  }

  test("blocking: block partitioner and grouping comparator (secondary sort) are configured") {
    val job = BlockingJob.configure(new Configuration(), c)
    common(job, BlockingJob.Name)
    assertEquals(job.getPartitionerClass, classOf[BlockPartitioner])
    assertEquals(job.getGroupingComparator.getClass, classOf[BlockGroupingComparator])
  }

  private def key(blockType: String, k: String, member: String, h: String = "00") =
    new Text(s"block\u0001$blockType\u0001$k\u0001$member\u0001$h")

  test("partitioner depends only on the block; all members of a block go to one reducer") {
    val p = new BlockPartitioner
    val parts = (1 to 50).map(i => p.getPartition(key("NAME_INITIALS", "zhang|w", s"m$i"), null, 7))
    assertEquals(parts.distinct.size, 1)
    val spread = (1 to 200)
      .map(i => p.getPartition(key("NAME_INITIALS", s"surname$i|a", "m"), null, 7))
      .distinct
      .size
    assert(spread > 3, s"blocks spread over $spread reducers")
    // String.hashCode is specified, so the partition number is a constant of the key
    assertEquals(
      p.getPartition(key("NAME_INITIALS", "zhang|w", "x"), null, 7),
      (("block\u0001NAME_INITIALS\u0001zhang|w".hashCode & Int.MaxValue) % 7)
    )
  }

  private def raw(t: Text): Array[Byte] = {
    val o = new DataOutputBuffer
    t.write(o)
    java.util.Arrays.copyOf(o.getData, o.getLength)
  }

  test("grouping comparator ignores the member suffix; sort comparator orders by member ID") {
    val g = new BlockGroupingComparator
    val a = raw(key("NAME_INITIALS", "zhang|w", "m1"))
    val b = raw(key("NAME_INITIALS", "zhang|w", "m2"))
    val other = raw(key("NAME_INITIALS", "zhang|x", "m1"))
    assertEquals(g.compare(a, 0, a.length, b, 0, b.length), 0)
    assert(g.compare(a, 0, a.length, other, 0, other.length) != 0)
    val sort = new Text.Comparator
    assert(sort.compare(a, 0, a.length, b, 0, b.length) < 0) // member m1 before m2 inside the block
    val byHash1 = raw(key("NAME_INITIALS", "zhang|w", "m1", "aa"))
    val byHash2 = raw(key("NAME_INITIALS", "zhang|w", "m1", "bb"))
    assert(sort.compare(byHash1, 0, byHash1.length, byHash2, 0, byHash2.length) < 0)
  }
}
