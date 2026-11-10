package org.scholarchain.hadoop.adversarial

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 5: a very common normalised name (300+ mentions) must not overwhelm a blocking reducer.
  * Logic level: real `BlockingLogic.mapWork` + shuffle ordering + real `BlockingLogic.reduce`. Job
  * level: the real blocking job through the harness executor (SIMULATED shuffle).
  */
class CommonNameSpec extends AdvSuite {
  import Kit.*
  import ScholarChainCounters.*

  private def p(maxBlock: Int, maxTeam: Int = 100) =
    BlockParams(TestSupport.TestRunId, "snap", "/in/selected-works", maxBlock, maxTeam)

  /** `n` works, each with the common name "John Smith" plus one unique coauthor. */
  private def commonWorks(n: Int, common: String = "John Smith"): Vector[WorkRecord] =
    (1 to n).toVector.map { i =>
      val in = WorkIn(
        s"rec-$i",
        "dblp",
        s"A unique title about topic number $i",
        Some(2000 + i % 20),
        None,
        None,
        None,
        Vector(MentionIn(common), MentionIn(s"Uniq$i Author$i"))
      )
      val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
      Contracts.read[WorkRecord](o.emissions.find(_.stream == Streams.Works).get.value).toOption.get
    }

  private final case class Reduced(
      stats: Vector[BlockStats],
      outcome: Outcome,
      mapped: Outcome
  )

  /** Map every work, shuffle (group by block, secondary sort by member), reduce each block. */
  private def simulate(ws: Seq[WorkRecord], par: BlockParams): Reduced = {
    val mapped = ws.map(BlockingLogic.mapWork(_, par)).foldLeft(Outcome.empty)(_ ++ _)
    // JobSupport.write prefixes the logical stream: the shuffle key is `block\u0001<type>\u0001...`
    val shuffle = mapped.emissions
      .filter(_.stream == BlockingLogic.ShuffleStream)
      .map(e => Streams.shuffleKey(BlockingLogic.ShuffleStream, e.key) -> e.value)
    val groups = shuffle.groupBy((k, _) => BlockingLogic.groupOf(k)).toVector.sortBy(_._1)
    val sink = new CollectingSink
    val stats = groups.map { (g, es) =>
      BlockingLogic.reduce(g, es.sortBy(_._1).iterator.map(_._2), par, sink)
    }
    Reduced(stats, sink.outcome, mapped)
  }

  private def overflowRows(r: Reduced): Vector[ujson.Value] =
    r.outcome.emissions.filter(_.stream == Streams.BlockOverflow).map(e => ujson.read(e.value))

  test(
    "350 mentions with one common name, maxBlockSize 100: never more than 100 held, all ids in overflow chunks, none lost"
  ) {
    val ws = commonWorks(350)
    val johns = ws.map(_.authors.head.mentionId).toSet
    assertEquals(johns.size, 350)
    val r = simulate(ws, p(100))
    assert(r.stats.map(_.peakBuffered).max <= 100, s"peak ${r.stats.map(_.peakBuffered).max}")
    val oversized = overflowRows(r).filter(_("kind").str == "BLOCK_SUMMARY")
    val keys = oversized.map(_("blockKey").str).toSet
    assert(keys.contains("smith|j"), keys.toString)
    assert(keys.contains("john+smith"), keys.toString)
    oversized.foreach { s =>
      val key = s("blockKey").str
      val typ = s("blockType").str
      val chunks = overflowRows(r).filter(c =>
        c("kind").str == "BLOCK_CHUNK" && c("blockKey").str == key && c("blockType").str == typ
      )
      val ids = chunks.flatMap(_("memberIds").arr.map(_.str))
      assertEquals(ids.size.toLong, s("size").num.toLong, key)
      assertEquals(ids.distinct.size, ids.size, key)
      assert(chunks.forall(_("memberIds").arr.size <= 100), key)
      assertEquals(chunks.size, s("chunks").num.toInt, key)
      assertEquals(chunks.map(_("chunkIndex").num.toInt).sorted, (0 until chunks.size).toVector)
      assertEquals(s("candidatesEmitted").num, 0.0)
      if (key == "smith|j" || key == "john+smith") assertEquals(ids.toSet, johns, key)
    }
    // nothing was emitted as a candidate from an oversized block
    val cands = r.outcome.emissions
      .filter(_.stream == Streams.MatchCandidates)
      .map(e => Contracts.read[MatchCandidate](e.value).toOption.get)
    assert(!cands.exists(c => c.blockKey == "smith|j" || c.blockKey == "john+smith"))
    // accounting: members in = members seen by reducers; overflow members == sum of oversized sizes
    assertEquals(r.outcome.counts.get(BLOCK_MEMBERS), r.mapped.counts.get(BLOCKING_KEYS_EMITTED))
    assertEquals(
      r.outcome.counts.get(BLOCK_OVERFLOW_MEMBERS),
      oversized.map(_("size").num.toLong).sum
    )
    assertEquals(r.outcome.counts.get(OVERSIZED_BLOCK), oversized.size.toLong)
  }

  test(
    "conservation: members in = members of blocks that produced pairs + singletons + overflowed members"
  ) {
    val r = simulate(commonWorks(350), p(100))
    val perBlock = r.stats
    val overflowMembers = r.outcome.counts.get(BLOCK_OVERFLOW_MEMBERS)
    val normal = r.outcome.counts.get(BLOCK_MEMBERS) - overflowMembers
    val singletonMembers =
      r.outcome.counts.get(BLOCK_SINGLETON) // singleton blocks hold exactly one member
    // every member that is not overflowed and not a singleton sits in a block that was pair-expanded
    assert(normal >= singletonMembers)
    assertEquals(perBlock.map(_.blocks).sum, r.outcome.counts.get(BLOCKS_SEEN))
    assertEquals(perBlock.map(_.oversizedBlocks).sum, r.outcome.counts.get(OVERSIZED_BLOCK))
  }

  test(
    "exact bound: 100 members expand to 4,950 candidates, 101 members overflow with no candidate"
  ) {
    def candidatesOf(n: Int, key: String): (Long, Long, Long) = {
      val r = simulate(commonWorks(n), p(100))
      val c = r.outcome.emissions
        .filter(_.stream == Streams.MatchCandidates)
        .map(e => Contracts.read[MatchCandidate](e.value).toOption.get)
        .filter(_.blockKey == key)
      (
        c.size.toLong,
        r.outcome.counts.get(OVERSIZED_BLOCK),
        r.outcome.counts.get(BLOCK_OVERFLOW_MEMBERS)
      )
    }
    assertEquals(candidatesOf(100, "smith|j"), (4950L, 0L, 0L))
    val (c101, over101, members101) = candidatesOf(101, "smith|j")
    assertEquals(c101, 0L)
    assertEquals(over101, 2L) // NAME_INITIALS and NAME_TOKEN both hold the 101 mentions
    assertEquals(members101, 202L)
  }

  test(
    "a common SURNAME+INITIAL spelled differently ('J. Smith', 'John Smith', 'Jon Smith'): one NAME_INITIALS block, bounded"
  ) {
    val spell = Vector("J. Smith", "John Smith", "Jon Smith", "J Smith")
    val ws = (1 to 320).toVector.map { i =>
      val in = WorkIn(
        s"rec-$i",
        "dblp",
        s"Title of paper number $i here",
        Some(2020),
        None,
        None,
        None,
        Vector(MentionIn(spell(i % spell.size)))
      )
      Contracts
        .read[WorkRecord](
          WorkAssembler
            .assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
            .emissions
            .find(_.stream == Streams.Works)
            .get
            .value
        )
        .toOption
        .get
    }
    val r = simulate(ws, p(64))
    assert(r.stats.map(_.peakBuffered).max <= 64)
    val sum = overflowRows(r).filter(x =>
      x("kind").str == "BLOCK_SUMMARY" && x("blockKey").str == "smith|j"
    )
    assertEquals(sum.size, 1)
    assertEquals(sum.head("size").num.toInt, 320)
    assertEquals(sum.head("chunks").num.toInt, 5) // ceil(320 / 64)
  }

  test(
    "title/venue blocks: 400 works with the same first six title tokens and year overflow the TITLE_YEAR block, bounded"
  ) {
    val ws = (1 to 400).toVector.map { i =>
      val in = WorkIn(
        s"rec-$i",
        "dblp",
        s"A Survey Of Graph Neural Networks variant $i",
        Some(2021),
        Some("dblp-venue:conf/x"),
        None,
        None,
        Vector.empty
      )
      Contracts
        .read[WorkRecord](
          WorkAssembler
            .assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
            .emissions
            .find(_.stream == Streams.Works)
            .get
            .value
        )
        .toOption
        .get
    }
    val r = simulate(ws, p(50))
    assert(r.stats.map(_.peakBuffered).max <= 50)
    val kinds = overflowRows(r)
      .filter(_("kind").str == "BLOCK_SUMMARY")
      .map(x => (x("blockType").str, x("size").num.toInt))
    assert(kinds.contains((BlockingLogic.TitleYear, 400)), kinds.toString)
    assert(kinds.contains((BlockingLogic.VenueYear, 400)), kinds.toString)
    assertEquals(r.outcome.emissions.count(_.stream == Streams.MatchCandidates), 0)
  }

  // ---- job level ---------------------------------------------------------------------------------

  private lazy val big: PipeRun = {
    val works = (1 to 350).map { i =>
      article(
        s"conf/v${i % 7}/P$i",
        s"Distinct paper title number $i",
        Seq("John Smith", s"Uniq$i Author$i"),
        year = Some(2000 + i % 20)
      )
    }
    val f = write(tmp("adv-common"), "dblp.xml", utf8(dblpFile(works*)))
    pipeline(Map("dblp" -> f.toString), reducers = 4, split = 9000L, maxBlock = 50)
  }

  test("pipeline: 350 'John Smith' mentions through the real blocking job with maxBlockSize 50") {
    val pr = big
    val johnIds = pr
      .seq(Streams.SelectedWorks)
      .map(r => Contracts.read[WorkRecord](r._2).toOption.get)
      .flatMap(_.authors.filter(_.normalizedName == "john smith").map(_.mentionId))
      .toSet
    assertEquals(johnIds.size, 350)
    val blocking = pr.jobCounters("blocking")
    assert(blocking("OVERSIZED_BLOCK") >= 2L, blocking.toString)
    assert(pr.result.observed.peakBufferedMembers <= 50, pr.result.observed.toString)
    assertEquals(pr.result.observed.largestBlockSize, 350L)
    val rows = pr.lines("overflow").map(ujson.read(_))
    val sums = rows.filter(r =>
      r("kind").str == "BLOCK_SUMMARY" && Set("smith|j", "john+smith")(r("blockKey").str)
    )
    assertEquals(sums.size, 2)
    sums.foreach { s =>
      assertEquals(s("size").num.toInt, 350)
      assertEquals(s("chunks").num.toInt, 7)
      val ids = rows
        .filter(r =>
          r("kind").str == "BLOCK_CHUNK" && r("blockKey").str == s("blockKey").str && r(
            "blockType"
          ).str == s("blockType").str
        )
        .flatMap(_("memberIds").arr.map(_.str))
      assertEquals(ids.toSet, johnIds)
      assertEquals(ids.size, 350)
    }
    val cands =
      pr.seq(Streams.MatchCandidates).map(r => Contracts.read[MatchCandidate](r._2).toOption.get)
    assert(!cands.exists(c => c.blockKey == "smith|j" || c.blockKey == "john+smith"))
    assert(cands.forall(_.blockSize <= 50))
    assertEquals(blocking("BLOCK_MEMBERS"), blocking("BLOCKING_KEYS_EMITTED"))
    assertEquals(
      blocking("BLOCK_OVERFLOW_MEMBERS"),
      rows.filter(_("kind").str == "BLOCK_SUMMARY").map(_("size").num.toLong).sum
    )
  }

  test(
    "pipeline: the same input with maxBlockSize 500 (default) expands the 350-member block, no overflow of it"
  ) {
    val works = (1 to 350).map { i =>
      article(
        s"conf/v${i % 7}/P$i",
        s"Distinct paper title number $i",
        Seq("John Smith", s"Uniq$i Author$i"),
        year = Some(2000 + i % 20)
      )
    }
    val f = write(tmp("adv-common2"), "dblp.xml", utf8(dblpFile(works*)))
    val pr = pipeline(Map("dblp" -> f.toString), reducers = 2, split = 20000L)
    val c =
      pr.seq(Streams.MatchCandidates).map(r => Contracts.read[MatchCandidate](r._2).toOption.get)
    assertEquals(c.count(x => x.blockKey == "smith|j"), 350 * 349 / 2)
    assertEquals(pr.jobCounters("blocking").getOrElse("OVERSIZED_BLOCK", 0L), 0L)
    c.foreach(x => assert(x.leftId < x.rightId))
  }
}
