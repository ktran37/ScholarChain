package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** P04-LATE-02: the `block-size` pre-pass applies the block size bound BEFORE the blocking shuffle.
  * Goldens in `src/test/resources/p04-late-02/` were captured on the unchanged code at `7931eeb` by
  * `BlockPrePassGolden.main` (see its scaladoc).
  */
class BlockPrePassSpec extends munit.FunSuite {
  import ScholarChainCounters.*
  import BlockPrePassGolden.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private def params(max: Int) =
    BlockParams(TestSupport.TestRunId, "snap-test", "/in/works", max, 100)

  private def member(id: String, name: String = "John Smith"): Member =
    Member("M", id, "dblp", s"w-$id", name, None, "", "", Some(2020), None, None, 1, Vector("k"))

  /** Values of one plain group in shuffle order (sorted by the full shuffle key). */
  private def group(ms: Seq[Member]): Vector[String] =
    ms.map { m =>
      val j = m.toJson
      (s"${m.id}\u0001${Hashing.textHash(j)}", j)
    }.sortBy(x => new String(x._1.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1))
      .map(_._2)
      .toVector

  private def prePass(
      blockType: String,
      ms: Seq[Member],
      max: Int
  ): (Vector[String], BlockSizeLogic.Facts) = {
    val out = Vector.newBuilder[String]
    val f = BlockSizeLogic.reduce(
      s"block\u0001$blockType\u0001smith|j",
      group(ms).iterator,
      params(max),
      out += _
    )
    (out.result(), f)
  }

  test("pre-pass counts: hand-checked distinct sizes, duplicates at the bound are not oversize") {
    val (a, b, c, d) = (member("a"), member("b"), member("c"), member("d"))
    // 3 distinct (a twice, b with a conflicting second version) at bound 3: NOT oversize
    val (none, f1) = prePass("NAME_INITIALS", Seq(a, a, b, b.copy(name = "J Smith"), c), 3)
    assertEquals(none, Vector.empty)
    assertEquals(f1.members, 3L)
    assertEquals(f1.oversize, 0L)
    // 4 distinct at bound 3: oversize, size 4, 2 chunks, boundary = the 4th id in order
    val (one, f2) = prePass("NAME_INITIALS", Seq(d, c, b, a, a), 3)
    assertEquals(one.size, 1)
    val j = ujson.read(one.head)
    assertEquals(j("size").num.toLong, 4L)
    assertEquals(j("bound").num.toInt, 3)
    assertEquals(j("chunks").num.toInt, 2)
    assertEquals(j("boundaries").arr.map(_.str).toVector, Vector("d"))
    assertEquals(j("ruleVersion").str, BlockingLogic.BlockPrePassRuleVersion)
    assertEquals(f2, BlockSizeLogic.Facts(4L, 1L, 1L, 0L))
    // 7 distinct at bound 3: ranks 3 and 6 are boundaries, 3 chunks
    val seven = "abcdefg".map(ch => member(ch.toString))
    val (s7, _) = prePass("NAME_INITIALS", seven.reverse ++ seven.take(2), 3)
    assertEquals(ujson.read(s7.head)("boundaries").arr.map(_.str).toVector, Vector("d", "g"))
    assertEquals(ujson.read(s7.head)("chunks").num.toInt, 3)
    // the coarse CJK key uses min(maxBlockSize, 200)
    val many = (0 until 201).map(i => member(f"m$i%04d"))
    assertEquals(prePass(CjkNameKeys.First1Len, many.take(200), 500)._1, Vector.empty)
    val (coarse, _) = prePass(CjkNameKeys.First1Len, many, 500)
    assertEquals(ujson.read(coarse.head)("bound").num.toInt, CjkNameKeys.CoarseBlockSizeCap)
    assertEquals(ujson.read(coarse.head)("size").num.toLong, 201L)
  }

  // ---- synthetic job runs -------------------------------------------------------------------

  /** Runs `block-size` then `blocking` (with the pre-pass directory) through the harness. */
  private def twoJobs(
      config: RunConfig,
      ceiling: Option[Int] = None
  ): (MrHarness.Result, MrHarness.Result) = {
    val pre = MrHarness.run(BlockSizeJob.configure(new Configuration(), config))
    val conf = new Configuration()
    ceiling.foreach(conf.setInt(BlockingJob.PrePassCeilingKey, _))
    val blk = MrHarness.run(
      BlockingJob.configure(conf, config, Some(config.jobDir(BlockSizeJob.Name)))
    )
    (pre, blk)
  }

  private def oversizeLines(config: RunConfig): Vector[ujson.Value] =
    OutputReader
      .lines(Paths.get(config.jobDir(BlockSizeJob.Name)), Streams.OversizeKeys)
      .map(ujson.read(_))

  private lazy val synthetic: (RunConfig, MrHarness.Result, MrHarness.Result) = {
    val c = syntheticConfig(TestSupport.tempDir("prepass-syn"))
    val (pre, blk) = twoJobs(c)
    (c, pre, blk)
  }

  test("pre-pass side output: only the oversize keys, with exact distinct sizes") {
    val (c, pre, _) = synthetic
    val lines = oversizeLines(c)
    val got = lines.map(l => (l("blockType").str, l("blockKey").str, l("size").num.toLong)).sorted
    // 12 Smith/Lee works (+2 byte-identical repeats, +1 conflicting version: still 12 distinct)
    // give 6 Latin blocks of 12; the 205 王X mentions give one coarse block; Jones (5) is at the bound
    val coarseKey = lines.find(_("blockType").str == CjkNameKeys.First1Len).get("blockKey").str
    assertEquals(
      got,
      Vector(
        (BlockingLogic.CoauthorContext, "lee|a#smith|j", 12L),
        (BlockingLogic.CoauthorContext, "smith|j#lee|a", 12L),
        (CjkNameKeys.First1Len, coarseKey, 205L),
        (BlockingLogic.NameInitials, "lee|a", 12L),
        (BlockingLogic.NameInitials, "smith|j", 12L),
        (BlockingLogic.NameToken, "ann+lee", 12L),
        (BlockingLogic.NameToken, "john+smith", 12L)
      ).sorted
    )
    assert(lines.forall(l => l("size").num > l("bound").num))
    assertEquals(
      lines.map(l => l("chunks").num.toInt).sorted,
      Vector(3, 3, 3, 3, 3, 3, 41).sorted
    )
    assertEquals(pre.counters("PREPASS_OVERSIZE_KEYS"), 7L)
    assertEquals(pre.counters("PREPASS_BOUNDARIES"), 6L * 2 + 40)
    assertEquals(pre.counters("PREPASS_INPUT_RECORDS"), syntheticWorks.size.toLong)
    assert(!pre.counters.contains("PREPASS_KEYS_OVER_CEILING"))
  }

  test("re-keying: an oversize block is split into reduce groups of at most the bound") {
    val (c, _, _) = synthetic
    val conf = new Configuration()
    val index = BlockSizeJob.loadIndex(conf, c.jobDir(BlockSizeJob.Name))
    assertEquals(index.blocks.size, 7)
    val p = BlockingJob.params(c)
    val works = syntheticWorks.map((_, v) =>
      Contracts.read[WorkRecord](v).fold(vs => fail(vs.toString), identity)
    )
    val plain = works.flatMap(BlockingLogic.mapWork(_, p).emissions)
    val keyed = works.flatMap(BlockingLogic.mapWork(_, p, index).emissions)
    assertEquals(keyed.size, plain.size)
    // normal blocks: exactly the same emissions as without the pre-pass
    val normal = plain.zip(keyed).filter(_._2.stream != BlockingLogic.ChunkShuffleStream)
    assert(normal.forall((a, b) => a == b))
    assert(normal.nonEmpty)
    // oversize blocks: every member goes to the chunk stream, under more than one reduce group,
    // and no group holds more than the bound (5) distinct members (salt spread 0: exact chunks)
    val chunked = keyed.filter(_.stream == BlockingLogic.ChunkShuffleStream)
    val byGroup = chunked.groupBy(e => BlockingLogic.groupOf(Streams.shuffleKey(e.stream, e.key)))
    val distinctPerGroup =
      byGroup.view.mapValues(_.map(e => Member.parse(e.value).toOption.get.id).distinct.size).toMap
    assert(distinctPerGroup.values.forall(_ <= SyntheticMaxBlock), distinctPerGroup.toString)
    val perBlock = byGroup.keys.groupBy(g => g.split('\u0001').slice(1, 3).toVector)
    assertEquals(perBlock.size, 7)
    assert(perBlock.values.forall(_.size > 1), perBlock.toString)
    assertEquals(perBlock(Vector("NAME_INITIALS", "smith|j")).size, 3)
    // nothing of an oversize block is left on its plain key
    val plainOversize = keyed.filter(e =>
      e.stream == BlockingLogic.ShuffleStream &&
        index.get(e.key.split('\u0001')(0), e.key.split('\u0001')(1)).isDefined
    )
    assertEquals(plainOversize, Vector.empty)
  }

  test("summary: exactly one BLOCK_SUMMARY per oversize block, normal and coarse keys") {
    val (c, _, blk) = synthetic
    val rows = OutputReader
      .lines(Paths.get(c.jobDir(BlockingJob.Name)), Streams.BlockOverflow)
      .map(ujson.read(_))
    val sums = rows.filter(_("kind").str == "BLOCK_SUMMARY")
    assertEquals(sums.size, 7)
    assertEquals(sums.map(s => (s("blockType").str, s("blockKey").str)).distinct.size, 7)
    assert(sums.forall(_("boundStage").str == BlockingLogic.BoundStagePrePass))
    val smith = sums.find(_("blockKey").str == "smith|j").get
    assertEquals(smith("size").num.toLong, 12L)
    assertEquals(smith("chunks").num.toInt, 3)
    assertEquals(smith("maxBlockSize").num.toInt, 5)
    assertEquals(smith("reasonCode").str, "BLOCK_EXCEEDS_MAX_BLOCK_SIZE")
    val coarse = sums.find(_("blockType").str == CjkNameKeys.First1Len).get
    assertEquals(coarse("size").num.toLong, 205L)
    assertEquals(coarse("chunks").num.toInt, 0)
    assertEquals(coarse("maxBlockSize").num.toInt, 5)
    assertEquals(coarse("reasonCode").str, BlockingLogic.CoarseDroppedReason)
    // smith|j chunk rows: indices 0, 1, 2 with 5, 5, 2 ids
    val chunks = rows.filter(r => r("kind").str == "BLOCK_CHUNK" && r("blockKey").str == "smith|j")
    assertEquals(
      chunks.map(r => r("chunkIndex").num.toInt -> r("memberIds").arr.size).sorted,
      Vector(0 -> 5, 1 -> 5, 2 -> 2)
    )
    assertEquals(blk.counters("OVERSIZED_BLOCK"), 6L)
    assertEquals(blk.counters("NAME_CJK_COARSE_BLOCKS_DROPPED"), 1L)
    val stats = OutputReader
      .lines(Paths.get(c.jobDir(BlockingJob.Name)), Streams.Stats)
      .map(ujson.read(_))
    assert(stats.forall(_("peakBufferedMembers").num <= 5))
    assertEquals(stats.map(_("oversizedBlocks").num.toLong).sum, 6L)
    assertEquals(stats.map(_("largestBlockSize").num.toLong).max, 205L)
  }

  // ---- goldens (captured on 7931eeb) --------------------------------------------------------

  private def golden(name: String, file: String): String =
    Files.readString(goldenDir.resolve(name).resolve(file), StandardCharsets.UTF_8)

  private def goldenCounters(name: String): Map[String, Long] =
    ujson.read(golden(name, "counters.json")).obj.map((k, v) => k -> v.num.toLong).toMap

  /** Golden overflow lines vs current: chunk rows identical; summaries identical apart from the
    * added `boundStage`, which must be `pre-pass`.
    */
  private def checkOverflow(name: String, now: Vector[String]): Unit = {
    val before = golden(name, "block-overflow.txt").linesIterator.filter(_.nonEmpty).toVector
    val stripped = now.map { l =>
      val j = ujson.read(l)
      if (j("kind").str == "BLOCK_SUMMARY") {
        assertEquals(j("boundStage").str, BlockingLogic.BoundStagePrePass, l)
        j.obj.remove("boundStage")
      }
      ujson.write(j)
    }
    assertEquals(stripped.sorted, before.sorted, name)
  }

  private val pinned: Map[String, String] = Map(
    "default" -> "c0b186edf6cf984633953f0a2498be2ad9671d1f2fe3e7277efbba35b7361b75",
    "max-block-3" -> "66f37a65635767024adf0d230ab7a8dd9c388e8afd50569cf3c7e0e1074a35ce",
    "max-block-2-reducers-2" -> "af5de1f22e47fef6830d937d1a7ca8493c79486111f7d289565f41f67fbab0d1",
    "max-block-5-reducers-2" -> "0c148ab3d704c904613ef298eab5b9dfad2666a7122903196f736b741c30bed8",
    SyntheticCase -> "062643c9d855273afa3110b1cf87ed1dbd3b34d0d751d26e19aa4382a8de9f64"
  )

  test("goldens are the files captured on 7931eeb (sha256 pinned)") {
    pinned.foreach((name, sha256) =>
      assertEquals(sha(golden(name, "match-candidates.txt")), sha256, name)
    )
  }

  Cases.foreach { c =>
    test(s"golden ${c.name}: match-candidates byte-identical, blocking counters equal") {
      val p = produce(c, TestSupport.tempDir(s"prepass-${c.name}"))
      assertEquals(p.candidates, golden(c.name, "match-candidates.txt"))
      assertEquals(p.counters, goldenCounters(c.name))
      checkOverflow(c.name, p.overflow)
      val graph = p.result.manifest("jobGraph").arr
      assertEquals(
        graph.map(_("job").str).toVector.takeRight(2),
        Vector(BlockSizeJob.Name, BlockingJob.Name)
      )
      assertEquals(
        graph.find(_("job").str == BlockSizeJob.Name).get("ruleVersion").str,
        BlockingLogic.BlockPrePassRuleVersion
      )
      assertEquals(
        p.result.manifest("ruleVersions").obj.keySet.toSet,
        PipelineDriver.RuleVersions.keySet
      )
      // provenance: the oversize-keys side output is a recorded input of blocking when it exists
      val blkInputs = graph.find(_("job").str == BlockingJob.Name).get("inputs").arr.map(_.str)
      val anyOversize = p.counters.getOrElse("OVERSIZED_BLOCK", 0L) +
        p.counters.getOrElse("NAME_CJK_COARSE_BLOCKS_DROPPED", 0L) > 0L
      assertEquals(blkInputs.exists(_.endsWith("block-size/oversize-keys")), anyOversize)
    }
  }

  /** The synthetic input directory is a temp dir outside the output root; only that path is
    * normalized (every other byte is compared).
    */
  private val InWorks = "\"inputPath\":\"[^\"]*/in-works\"".r
  private def inNorm(s: String): String = InWorks.replaceAllIn(s, "\"inputPath\":\"<IN>\"")

  test(s"golden $SyntheticCase: two-job sequence equals the reducer-only golden") {
    val (c, _, blk) = synthetic
    val p = blockingOutput(c, blk.counters)
    assertEquals(inNorm(p.candidates), inNorm(golden(SyntheticCase, "match-candidates.txt")))
    assertEquals(p.counters, goldenCounters(SyntheticCase))
    checkOverflow(SyntheticCase, p.overflow)
  }

  test("job path: the two-job sequence is deterministic over two runs (other reducers)") {
    val (a, preA, blkA) = synthetic
    val b = syntheticConfig(TestSupport.tempDir("prepass-syn-b"), reducers = 2)
    val (preB, blkB) = twoJobs(b)
    assertEquals(preA.counters, preB.counters)
    assertEquals(blkA.counters, blkB.counters)
    def norm(c: RunConfig, l: String) = inNorm(l.replace(c.outputRoot, "<ROOT>"))
    assertEquals(
      oversizeLines(a).map(l => norm(a, ujson.write(l))).sorted,
      oversizeLines(b).map(l => norm(b, ujson.write(l))).sorted
    )
    val pa = blockingOutput(a, blkA.counters)
    val pb = blockingOutput(b, blkB.counters)
    assertEquals(pa.overflow, pb.overflow)
    def rows(s: String) =
      inNorm(s).linesIterator.map(_.split('\t').drop(1).mkString("\t")).toVector.sorted
    assertEquals(rows(pa.candidates), rows(pb.candidates))
  }

  test("ceiling: an oversize list above the ceiling is not loaded; the reducer bound still holds") {
    val c = syntheticConfig(TestSupport.tempDir("prepass-ceil"))
    val (_, blk) = twoJobs(c, ceiling = Some(10)) // 7 keys + 52 boundaries > 10
    assertEquals(blk.counters.get("PREPASS_INDEX_OVER_CEILING").map(_ > 0L), Some(true))
    val p = blockingOutput(c, blk.counters)
    assertEquals(inNorm(p.candidates), inNorm(golden(SyntheticCase, "match-candidates.txt")))
    assertEquals(
      p.counters - "PREPASS_INDEX_OVER_CEILING",
      goldenCounters(SyntheticCase)
    )
    val sums = p.overflow.map(ujson.read(_)).filter(_("kind").str == "BLOCK_SUMMARY")
    assertEquals(sums.size, 7)
    assert(sums.forall(_("boundStage").str == BlockingLogic.BoundStageReducer))
    // the parser: exactly at the ceiling is loaded, one above is not
    val lines = oversizeLines(c).map(ujson.write(_))
    val total = oversizeLines(c).map(l => 1 + l("boundaries").arr.size).sum
    assertEquals(OversizeIndex.fromLines(lines.iterator, total).toOption.get.blocks.size, 7)
    assert(OversizeIndex.fromLines(lines.iterator, total - 1).toOption.get.overCeiling)
  }

  test("blocking job refuses an unfinished pre-pass directory (no _SUCCESS)") {
    val c = syntheticConfig(TestSupport.tempDir("prepass-missing"))
    val e = intercept[IllegalStateException](
      BlockSizeJob.loadIndex(new Configuration(), c.jobDir(BlockSizeJob.Name))
    )
    assert(e.getMessage.contains("_SUCCESS"), e.getMessage)
  }
}
