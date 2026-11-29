package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path => JPath}
import java.security.MessageDigest

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{SequenceFile, Text}
import org.scholarchain.core.*

/** P04-LATE-01: a team above `maxTeamSize` also gets all `n * (n - 1) / 2` canonical coauthor
  * pairs, streamed into the `large-team-pairs` stream of `team-pair`; `pair-candidates` (what Spark
  * reads) is unchanged. Hand-checked counts: 4 -> 6, 5 -> 10, 2,000 -> 1,999,000, 3,000 ->
  * 4,498,500.
  */
class LargeTeamPairsSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private def params(max: Int, ceiling: Int = TeamLogic.LargeTeamMemberCeiling) =
    TeamParams(
      TestSupport.TestRunId,
      "snap-test",
      "/in/works",
      max,
      largeTeamMemberCeiling = ceiling
    )

  /** A validated work with `n` authors; returns (workId, JSON). */
  private def work(
      n: Int,
      doi: String,
      year: Int = 2020,
      title: String = "A large team",
      rec: Option[String] = None
  ): (String, String) = {
    val in = WorkIn(
      rec.getOrElse(s"rec-$doi"),
      "dblp",
      title,
      Some(year),
      None,
      Some(doi),
      None,
      Vector.tabulate(n)(i => MentionIn(s"Given$i Family$i"))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work: ${o.rejects}"))
    (e.key, e.value)
  }

  private def rows(o: Outcome, s: String) = o.emissions.filter(_.stream == s)

  private def ok[A](e: Either[Any, A]): A = e.fold(v => fail(v.toString), identity)

  /** The sorted provisional researcher IDs of the one `teams` row. */
  private def teamIds(o: Outcome): Vector[String] =
    ok(Contracts.read[PublicationTeam](rows(o, Streams.Teams).head.value)).researcherIds

  private def pairOf(e: Emission): CoauthorPairCandidate =
    ok(Contracts.read[CoauthorPairCandidate](e.value))

  // ---- logic level: maxTeamSize + 1 and + 2 -------------------------------------------------------

  private val handChecked: Map[Int, Vector[(Int, Int)]] = Map(
    4 -> Vector((0, 1), (0, 2), (0, 3), (1, 2), (1, 3), (2, 3)),
    5 -> Vector(
      (0, 1),
      (0, 2),
      (0, 3),
      (0, 4),
      (1, 2),
      (1, 3),
      (1, 4),
      (2, 3),
      (2, 4),
      (3, 4)
    )
  )

  Vector(4 -> 6L, 5 -> 10L).foreach { (n, expected) =>
    test(
      s"P04-LATE-01: team of $n with maxTeamSize 3: no pair-candidates, exactly $expected canonical large-team-pairs, overflow kept"
    ) {
      val (id, json) = work(n, s"10.1000/large-$n")
      val (o, stats) = TeamLogic.resolve(id, Iterator(json), params(3))
      assertEquals(rows(o, Streams.PairCandidates), Vector.empty, "pair-candidates must not change")
      val large = rows(o, Streams.LargeTeamPairs)
      assertEquals(large.size.toLong, expected)
      assertEquals(PairExpansion.pairCount(n.toLong), expected)
      val ids = teamIds(o)
      assertEquals(ids.size, n)
      val got = large.map(pairOf).map(c => (c.researcherA, c.researcherB))
      // hand-checked list, in the exact emitted order (canonical, sorted by (first, second))
      assertEquals(got, handChecked(n).map((i, j) => (ids(i), ids(j))))
      assert(got.forall((a, b) => a != b), "self pair")
      assertEquals(got.distinct.size, got.size, "duplicate pair")
      assert(got.forall((a, b) => PairOrder.isCanonical(a, b)), "not canonical")
      large.map(pairOf).zip(large).foreach { (c, e) =>
        assertEquals(e.key, s"${c.researcherA}|${c.researcherB}|$id")
        assertEquals((c.workId, c.teamSize, c.year), (id, n, Some(2020)))
        assertEquals(c.provenance.sourceDataset, SourceType.DERIVED)
        assertEquals(c.provenance.sourceVersion, "snap-test")
        assertEquals(c.provenance.inputPath, "/in/works")
        assertEquals(c.provenance.ruleVersion, TeamLogic.RuleVersion)
        assertEquals(c.provenance.runId, TestSupport.TestRunId)
        assertEquals(c.provenance.counters("team_size"), n.toLong)
      }
      // counters: the team is still counted oversized; the new counter counts the rows written
      assertEquals(o.counts.get(OVERSIZED_TEAM), 1L)
      assertEquals(o.counts.get(LARGE_TEAM_PAIRS_EMITTED), expected)
      assertEquals(o.counts.get(LARGE_TEAM_PAIRS_SKIPPED), 0L)
      assertEquals(o.counts.get(EMITTED_PAIRS), 0L)
      assertEquals(o.rejects, Vector.empty)
      // the team-overflow record is still written and points at the new stream
      val ov = rows(o, Streams.TeamOverflow)
      assertEquals(ov.size, 1)
      val j = ujson.read(ov.head.value)
      assertEquals(j("kind").str, "TEAM")
      assertEquals(j("reasonCode").str, ReasonCode.OversizedTeam)
      assertEquals(j("workId").str, id)
      assertEquals(j("teamSize").num.toInt, n)
      assertEquals(j("wouldEmitPairs").num.toLong, expected)
      assertEquals(j("maxTeamSize").num.toInt, 3)
      assertEquals(j("pairsEmitted").num.toInt, 0) // pair-candidates rows
      assertEquals(j("largeTeamPairsStream").str, "large-team-pairs")
      assertEquals(j("largeTeamPairsEmitted").num.toLong, expected)
      assertEquals(j("largeTeamPairsSkipped").bool, false)
      assertEquals(j("largeTeamMemberCeiling").num.toInt, TeamLogic.LargeTeamMemberCeiling)
      assertEquals(j("largeTeamRuleVersion").str, "hadoop-large-team-pairs/1")
      assertEquals(j("largeTeamRuleVersion").str, TeamLogic.LargeTeamRuleVersion)
      assertEquals(TeamLogic.RuleVersion, "hadoop-team-pair/2") // deliberately unchanged
      // the same record as pair-candidates: with maxTeamSize n the normal path writes these rows
      val (normal, _) = TeamLogic.resolve(id, Iterator(json), params(n))
      assertEquals(
        large.map(e => (e.key, e.value)),
        rows(normal, Streams.PairCandidates).map(e => (e.key, e.value))
      )
      // the rest of the output (selected work, team, author-papers) is the same as before
      Vector(Streams.SelectedWorks, Streams.Teams, Streams.AuthorPapers).foreach { s =>
        assertEquals(rows(o, s), rows(normal, s), s)
      }
      assertEquals(stats.maxPairExpansion, expected)
      assertEquals(stats.maxEmittedPairs, 0L) // stats keep the pair-candidates meaning
    }
  }

  test(
    "P04-LATE-01: PairExpansion.foreachPair removes duplicates, emits no self pair, canonical order"
  ) {
    val got = Vector.newBuilder[(String, String)]
    val n: Long =
      PairExpansion.foreachPair(Vector("C", "A", "B", "A", "D", "C"))((a, b) => got += ((a, b)))
    assertEquals(n, 6L)
    assertEquals(
      got.result(),
      Vector(("A", "B"), ("A", "C"), ("A", "D"), ("B", "C"), ("B", "D"), ("C", "D"))
    )
    // same pairs, same order as the in-memory expansion of a normal team
    val ids = Vector("openalex:A9", "openalex:A10", "orcid:0000", "s2author:7")
    val streamed = Vector.newBuilder[(String, String)]
    PairExpansion.foreachPair(ids.reverse)((a, b) => streamed += ((a, b)))
    assertEquals(streamed.result(), PairExpansion.expand(ids, 10).pairs)
    assertEquals(PairExpansion.foreachPair(Vector("only"))((_, _) => fail("no pair")), 0L)
    assertEquals(PairExpansion.foreachPair(Vector.empty)((_, _) => fail("no pair")), 0L)
  }

  // ---- normal teams: unchanged ------------------------------------------------------------------

  /** A sink that fails on any use: the normal path must never touch the large-team sink. */
  private object NoSink extends Sink {
    def emit(stream: String, key: String, value: String): Unit = fail(s"emit to $stream")
    def count(c: ScholarChainCounters, n: Long): Unit = fail(s"count $c")
    def reject(r: RejectRecord): Unit = fail(s"reject $r")
    override def progress(): Unit = fail("progress")
  }

  test(
    "P04-LATE-01: a normal team writes no large-team-pairs row and its output is byte-identical to before"
  ) {
    val md = MessageDigest.getInstance("SHA-256")
    Vector(1, 2, 3, 5, 10, 100).foreach { n =>
      val (id, json) = work(n, s"10.1000/golden-$n", 2021, "A golden team", Some(s"rec-g$n"))
      val (o, s) = TeamLogic.resolve(id, Iterator(json), params(100))
      val (streamed, s2) = TeamLogic.resolve(id, Iterator(json), params(100), NoSink)
      assertEquals(streamed, o)
      assertEquals(s2, s)
      assertEquals(rows(o, Streams.LargeTeamPairs), Vector.empty)
      assertEquals(o.counts.get(LARGE_TEAM_PAIRS_EMITTED), 0L)
      assertEquals(o.counts.get(OVERSIZED_TEAM), 0L)
      assertEquals(rows(o, Streams.TeamOverflow), Vector.empty)
      o.emissions.foreach(x =>
        md.update(s"${x.stream}\t${x.key}\t${x.value}\n".getBytes(StandardCharsets.UTF_8))
      )
      md.update(s"${o.counts.render}|${o.rejects}|$s\n".getBytes(StandardCharsets.UTF_8))
    }
    // digest of the same output produced by the code BEFORE P04-LATE-01 (captured on 2026-11-28)
    assertEquals(
      md.digest().map("%02x".format(_)).mkString,
      "3836d06efed8b77c4f3614b88871947e449fcece2c153b5bf443a3190d1db8eb"
    )
  }

  // ---- streaming: no pair vector ---------------------------------------------------------------

  /** Keeps only a count and the last pair: O(1) memory, checks strict canonical order on the fly.
    */
  private final class CountingSink extends Sink {
    var rows = 0L
    var first: Option[(String, String)] = None
    var last: (String, String) = ("", "")
    var others = 0L
    def emit(stream: String, key: String, value: String): Unit =
      if (stream != Streams.LargeTeamPairs) others += 1
      else {
        val parts = key.split('|')
        val p = (parts(0), parts(1))
        assert(parts(0).compareTo(parts(1)) < 0, s"not canonical: $key")
        if (rows > 0) assert(Ordering[(String, String)].lt(last, p), s"out of order: $last $p")
        if (first.isEmpty) first = Some(p)
        last = p
        rows += 1
      }
    def count(c: ScholarChainCounters, n: Long): Unit = others += 1
    def reject(r: RejectRecord): Unit = others += 1
    var progressCalls = 0L
    override def progress(): Unit = progressCalls += 1
  }

  test(
    "P04-LATE-01: PairExpansion.foreachPair streams 3,000 members (4,498,500 pairs) without a pair vector"
  ) {
    val ids = (0 until 3000).map(i => f"scid-v1:$i%032x")
    var count = 0L
    var last = ("", "")
    val returned: Long = PairExpansion.foreachPair(ids.reverse) { (a, b) =>
      if (count > 0 && !Ordering[(String, String)].lt(last, (a, b))) fail(s"order $last ($a,$b)")
      if (a.compareTo(b) >= 0) fail(s"not canonical ($a,$b)")
      last = (a, b)
      count += 1
    }
    assertEquals(returned, 4498500L)
    assertEquals(count, 4498500L)
    assertEquals(last, (ids(2998), ids(2999)))
    // the in-memory expansion still refuses (no partial or full vector above the bound)
    assertEquals(PairExpansion.expand(ids, 1000).pairs, Vector.empty)
  }

  test(
    "P04-LATE-01: a 2,000-member team streams 1,999,000 rows to the sink; the outcome holds none"
  ) {
    val n = 2000
    val (id, json) = work(n, "10.1000/stream-2000")
    val sink = new CountingSink
    val (o, stats) = TeamLogic.resolve(id, Iterator(json), params(100), sink)
    assertEquals(sink.rows, 1999000L)
    assertEquals(sink.others, 0L)
    // default ProgressEvery 100,000: floor(1,999,000 / 100,000) = 19 progress calls
    assertEquals(TeamLogic.ProgressEvery, 100000L)
    assertEquals(sink.progressCalls, 19L)
    assertEquals(rows(o, Streams.LargeTeamPairs).size, 0, "pairs were materialised in the outcome")
    assertEquals(rows(o, Streams.PairCandidates).size, 0)
    // selected-works + teams + n author-papers + team-overflow: bounded by the member list
    assertEquals(o.emissions.size, n + 3)
    assertEquals(o.counts.get(LARGE_TEAM_PAIRS_EMITTED), 1999000L)
    assertEquals(o.counts.get(OVERSIZED_TEAM), 1L)
    val ids = teamIds(o)
    assertEquals(sink.first, Some((ids(0), ids(1))))
    assertEquals(sink.last, (ids(n - 2), ids(n - 1)))
    val ov = ujson.read(rows(o, Streams.TeamOverflow).head.value)
    assertEquals(ov("largeTeamPairsEmitted").num.toLong, 1999000L)
    assertEquals(stats.maxPairExpansion, 1999000L)
  }

  // ---- progress reporting (round 2, finding 3) -------------------------------------------------

  /** Records the row count at each progress call; collects nothing else. */
  private final class ProgressSink extends Sink {
    var rows = 0L
    val at = Vector.newBuilder[Long]
    def emit(stream: String, key: String, value: String): Unit = rows += 1
    def count(c: ScholarChainCounters, n: Long): Unit = ()
    def reject(r: RejectRecord): Unit = fail(s"reject $r")
    override def progress(): Unit = at += rows
  }

  test("P04-LATE-01 round 2: Sink.progress is called every progressEvery large-team rows") {
    val (id, json) = work(5, "10.1000/progress-5") // 10 pairs, maxTeamSize 3
    // progressEvery -> the row counts at which progress() was called
    val expected = Map(
      1L -> Vector(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L),
      3L -> Vector(3L, 6L, 9L),
      5L -> Vector(5L, 10L),
      10L -> Vector(10L),
      11L -> Vector.empty[Long],
      0L -> Vector.empty[Long] // 0 disables progress reporting
    )
    expected.foreach { (every, calls) =>
      val sink = new ProgressSink
      val p = params(3).copy(progressEvery = every)
      val (o, _) = TeamLogic.resolve(id, Iterator(json), p, sink)
      assertEquals(sink.rows, 10L, s"every=$every")
      assertEquals(sink.at.result(), calls, s"every=$every")
      assertEquals(o.counts.get(LARGE_TEAM_PAIRS_EMITTED), 10L)
    }
    // a normal team never reports progress (NoSink fails on progress())
    TeamLogic.resolve(id, Iterator(json), params(5).copy(progressEvery = 1L), NoSink)
    // the default is the documented 100,000 and the HadoopSink forwards to context.progress()
    assertEquals(TeamParams("r", "s", "i", 100).progressEvery, TeamLogic.ProgressEvery)
  }

  // ---- the explicit hard ceiling ----------------------------------------------------------------

  test(
    "P04-LATE-01: above the large-team ceiling the team gets only the overflow record, counted"
  ) {
    assertEquals(TeamLogic.LargeTeamMemberCeiling, 10000)
    assertEquals(
      TeamParams("r", "s", "i", 100).largeTeamMemberCeiling,
      TeamLogic.LargeTeamMemberCeiling
    )
    val (id6, json6) = work(6, "10.1000/ceiling-6")
    val (o, _) = TeamLogic.resolve(id6, Iterator(json6), params(3, ceiling = 5))
    assertEquals(rows(o, Streams.LargeTeamPairs), Vector.empty)
    assertEquals(rows(o, Streams.PairCandidates), Vector.empty)
    assertEquals(o.counts.get(LARGE_TEAM_PAIRS_SKIPPED), 1L)
    assertEquals(o.counts.get(LARGE_TEAM_PAIRS_EMITTED), 0L)
    assertEquals(o.counts.get(OVERSIZED_TEAM), 1L)
    val j = ujson.read(rows(o, Streams.TeamOverflow).head.value)
    assertEquals(j("largeTeamPairsSkipped").bool, true)
    assertEquals(j("largeTeamPairsEmitted").num.toLong, 0L)
    assertEquals(j("largeTeamMemberCeiling").num.toInt, 5)
    assertEquals(j("wouldEmitPairs").num.toLong, 15L)
    // a team AT the ceiling is still streamed
    val (id5, json5) = work(5, "10.1000/ceiling-5")
    val (o5, _) = TeamLogic.resolve(id5, Iterator(json5), params(3, ceiling = 5))
    assertEquals(rows(o5, Streams.LargeTeamPairs).size, 10)
    assertEquals(o5.counts.get(LARGE_TEAM_PAIRS_SKIPPED), 0L)
  }

  // ---- job level: TeamPairJob through the harness and the local job runner -----------------------

  private val jobTeams =
    Vector(3 -> "10.1000/job-3", 4 -> "10.1000/job-4", 5 -> "10.1000/job-5", 2 -> "10.1000/job-2")

  private def writeInput(dir: JPath): Vector[(String, String)] = {
    val works = jobTeams.map((n, doi) => work(n, doi))
    Files.createDirectories(dir)
    val conf = new Configuration()
    val w = SequenceFile.createWriter(
      conf,
      SequenceFile.Writer.file(new Path(dir.resolve("part-r-00000").toUri)),
      SequenceFile.Writer.keyClass(classOf[Text]),
      SequenceFile.Writer.valueClass(classOf[Text])
    )
    try works.foreach((k, v) => w.append(new Text(k), new Text(v)))
    finally w.close()
    works
  }

  private def jobConfig(out: JPath, input: JPath): RunConfig =
    PipelineChecks.rc(out, 7, 2, Map("works" -> input.toString)).copy(maxTeamSize = 3)

  private def localConf(): Configuration = {
    val c = new Configuration()
    c.set("mapreduce.framework.name", "local")
    c.set("fs.defaultFS", "file:///")
    c.set("mapreduce.jobtracker.address", "local")
    c
  }

  private def checkJobDir(
      dir: JPath,
      counters: Map[String, Long],
      rc: RunConfig,
      works: Vector[(String, String)]
  ): Vector[(String, String)] = {
    val p = TeamParams(rc.runId, rc.datasetSnapshot, rc.inputPaths("works"), rc.maxTeamSize)
    val expected = works.map((id, json) => TeamLogic.resolve(id, Iterator(json), p)._1)
    val expLarge = expected.flatMap(rows(_, Streams.LargeTeamPairs)).map(e => (e.key, e.value))
    val expPairs = expected.flatMap(rows(_, Streams.PairCandidates)).map(e => (e.key, e.value))
    assertEquals(expLarge.size, 16) // 6 + 10
    assertEquals(expPairs.size, 4) // 3 + 1
    assert(Files.isDirectory(dir.resolve("large-team-pairs")), "large-team-pairs directory missing")
    val parts = OutputReader.files(dir, Streams.LargeTeamPairs)
    assert(parts.nonEmpty && parts.forall(_.startsWith("part-r-")), parts.toString)
    val large = OutputReader.sequence(dir, Streams.LargeTeamPairs)
    assertEquals(large.sorted, expLarge.sorted)
    assertEquals(OutputReader.sequence(dir, Streams.PairCandidates).sorted, expPairs.sorted)
    assertEquals(OutputReader.sequenceInfo(dir, Streams.LargeTeamPairs), (true, "GzipCodec"))
    // the rows of one work keep the canonical order inside a part file
    large.groupBy(_._1.split('|')(2)).foreach { (_, rs) =>
      assertEquals(rs.map(_._1), rs.map(_._1).sorted)
    }
    assertEquals(counters.getOrElse("LARGE_TEAM_PAIRS_EMITTED", -1L), 16L)
    assertEquals(counters.getOrElse("OVERSIZED_TEAM", -1L), 2L)
    assertEquals(counters.getOrElse("EMITTED_PAIRS", -1L), 4L)
    assertEquals(counters.getOrElse("LARGE_TEAM_PAIRS_SKIPPED", 0L), 0L)
    val ov = OutputReader.lines(dir, Streams.TeamOverflow).map(ujson.read(_))
    assertEquals(
      ov.map(j =>
        (
          j("teamSize").num.toInt,
          j("largeTeamPairsEmitted").num.toLong,
          j("largeTeamPairsStream").str
        )
      ).sorted,
      Vector((4, 6L, "large-team-pairs"), (5, 10L, "large-team-pairs"))
    )
    large
  }

  test(
    "P04-LATE-01: TeamPairJob writes team-pair/large-team-pairs (harness and local job runner, deterministic)"
  ) {
    val input = TestSupport.tempDir("ltp-in").resolve("works")
    val works = writeInput(input)
    // in-process harness (real reducer and MultipleOutputs, simulated shuffle)
    val rcH = jobConfig(TestSupport.tempDir("ltp-h"), input)
    assert(TeamPairJob.Streams_.contains(Streams.LargeTeamPairs))
    val h = MrHarness.run(TeamPairJob.configure(new Configuration(), rcH))
    assertEquals(
      h.outputDir.toString,
      java.nio.file.Paths.get(rcH.jobDir(TeamPairJob.Name)).toString
    )
    val hRows = checkJobDir(h.outputDir, h.counters, rcH, works)
    // Hadoop local job runner, twice, same run ID: identical rows in identical order
    val runs = Vector("ltp-l1", "ltp-l2").map { prefix =>
      val rc = jobConfig(TestSupport.tempDir(prefix), input)
      val counters = HadoopExecutor
        .execute(TeamPairJob.configure(localConf(), rc))
        .fold(e => fail(e), identity)
      val dir = java.nio.file.Paths.get(rc.jobDir(TeamPairJob.Name))
      checkJobDir(dir, counters, rc, works)
    }
    assertEquals(runs(0), runs(1))
    assertEquals(runs(0).sorted, hRows.sorted)
  }
}
