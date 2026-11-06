package org.scholarchain.hadoop.adversarial

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 6: giant author teams. Logic level through `TeamLogic` / `PairExpansion` / `RunConfig`;
  * job level through the real team-pair and blocking jobs (harness executor, SIMULATED shuffle).
  */
class GiantTeamSpec extends AdvSuite {
  import Kit.*
  import ScholarChainCounters.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(240, "s")

  private def params(max: Int = 100) = TeamParams(TestSupport.TestRunId, "snap", "/in/works", max)

  private def work(n: Int, doi: String = "10.5555/team"): (String, String) = {
    val in = WorkIn(
      s"rec-$doi",
      "dblp",
      "A team paper",
      Some(2020),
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

  private def check(n: Int, max: Int): Unit = {
    val (id, json) = work(n)
    val (o, stats) = TeamLogic.resolve(id, Iterator(json), params(max))
    val team = Contracts.read[PublicationTeam](rows(o, Streams.Teams).head.value).toOption.get
    assertEquals(team.authorCount, n)
    assertEquals(team.researcherIds.size, n)
    assertEquals(rows(o, Streams.AuthorPapers).size, n)
    val expected = n.toLong * (n - 1) / 2
    val pairRows = rows(o, Streams.PairCandidates)
    if (n <= max) {
      assertEquals(pairRows.size.toLong, expected, s"n=$n")
      assertEquals(o.counts.get(EMITTED_PAIRS), expected)
      assertEquals(o.counts.get(OVERSIZED_TEAM), 0L)
      assertEquals(rows(o, Streams.TeamOverflow), Vector.empty)
      val ids = team.researcherIds.toSet
      val seen = scala.collection.mutable.Set.empty[(String, String)]
      pairRows.foreach { e =>
        val c =
          Contracts.read[CoauthorPairCandidate](e.value).fold(vs => fail(vs.toString), identity)
        assert(
          c.researcherA.compareTo(c.researcherB) < 0,
          s"not canonical: ${c.researcherA} ${c.researcherB}"
        )
        assertEquals(
          PairOrder.canonical(c.researcherA, c.researcherB),
          Right((c.researcherA, c.researcherB))
        )
        assert(ids.contains(c.researcherA) && ids.contains(c.researcherB))
        assertEquals((c.workId, c.teamSize, c.year), (id, n, Some(2020)))
        assertEquals(e.key, s"${c.researcherA}|${c.researcherB}|$id")
        assert(seen.add((c.researcherA, c.researcherB)), "duplicate pair")
        assert(c.provenance.runId == TestSupport.TestRunId && c.provenance.sourceRecordId == id)
      }
      assertEquals(seen.size.toLong, expected)
      assertEquals(stats.maxEmittedPairs, expected)
    } else {
      assertEquals(pairRows, Vector.empty, s"n=$n: partial pairs emitted")
      assertEquals(o.counts.get(EMITTED_PAIRS), 0L)
      assertEquals(o.counts.get(OVERSIZED_TEAM), 1L)
      val ov = rows(o, Streams.TeamOverflow)
      assertEquals(ov.size, 1)
      val j = ujson.read(ov.head.value)
      assertEquals(
        (j("teamSize").num.toInt, j("wouldEmitPairs").num.toLong, j("maxTeamSize").num.toInt),
        (n, expected, max)
      )
      assertEquals(
        (j("workId").str, j("pairsEmitted").num.toInt, j("teamEmitted").bool),
        (id, 0, true)
      )
      assertEquals(stats.maxPairExpansion, expected)
      assertEquals(stats.maxEmittedPairs, 0L)
    }
  }

  Vector(1, 2, 3, 4, 5, 10, 100, 101, 1000, 1001).foreach { n =>
    test(
      s"team of $n with the default maxTeamSize 100: n(n-1)/2 pairs or one explicit overflow row, never a partial set"
    ) {
      check(n, 100)
    }
  }

  Vector(299 -> 300, 300 -> 300, 301 -> 300).foreach { (n, max) =>
    test(s"team of $n with maxTeamSize $max") { check(n, max) }
  }

  test("team of 0 authors: EMPTY_TEAM, no team, author or pair rows") {
    val (id, json) = work(0)
    val (o, _) = TeamLogic.resolve(id, Iterator(json), params())
    assertEquals(o.counts.get(EMPTY_TEAM), 1L)
    assertEquals(o.emissions.map(_.stream), Vector(Streams.SelectedWorks))
  }

  test(
    "PairExpansion: 1,000 distinct ids at the ceiling give exactly 499,500 canonical sorted pairs; 1,001 overflow"
  ) {
    val ids = (0 until 1000).map(i => f"scid-v1:${i}%032x")
    val e = PairExpansion.expand(ids, 1000)
    assertEquals(e.pairs.size, 499500)
    assert(e.overflow.isEmpty)
    assert(e.pairs.forall((a, b) => a.compareTo(b) < 0))
    assertEquals(e.pairs.distinct.size, 499500)
    assertEquals(e.pairs, e.pairs.sorted)
    val over = PairExpansion.expand(ids :+ f"scid-v1:${1000}%032x", 1000)
    assertEquals(over.pairs, Vector.empty)
    assertEquals(over.overflow.map(o => (o.teamSize, o.wouldEmitPairs)), Some((1001, 500500L)))
  }

  test("PairExpansion: repeated ids are one member (no self pair), counts use Long arithmetic") {
    val e = PairExpansion.expand(Seq("b", "a", "b", "c", "a"), 100)
    assertEquals(e.distinctMembers, 3)
    assertEquals(e.duplicatesRemoved, 2)
    assertEquals(e.pairs, Vector(("a", "b"), ("a", "c"), ("b", "c")))
    assertEquals(
      PairExpansion.pairCount(Int.MaxValue.toLong),
      Int.MaxValue.toLong * (Int.MaxValue - 1L) / 2L
    )
    assertEquals(PairExpansion.pairCount(0), 0L)
    assertEquals(PairExpansion.pairCount(1), 0L)
    assertEquals(PairExpansion.pairCount(-5), 0L)
    assertEquals(PairExpansion.expand(Seq.empty, 100).pairs, Vector.empty)
  }

  private def cfg(max: Int, block: Int = 500): RunConfig =
    PipelineChecks.rc(tmp("adv-cfg"), 1, 2, Map.empty).copy(maxTeamSize = max, maxBlockSize = block)

  test(
    "RunConfig above the ceiling is refused: maxTeamSize 1001, Int.MaxValue, 1 and maxBlockSize 20001"
  ) {
    assertEquals(cfg(1000).problems, Vector.empty)
    assertEquals(cfg(2).problems, Vector.empty)
    List(1001, 5000, Int.MaxValue).foreach { m =>
      val ps = cfg(m).problems
      assert(ps.exists(_.contains("ceiling")), s"maxTeamSize $m: $ps")
    }
    List(1, 0, -1, Int.MinValue).foreach(m =>
      assert(cfg(m).problems.exists(_.contains("maxTeamSize")), m.toString)
    )
    assert(cfg(100, 20001).problems.exists(_.contains("ceiling")))
    assert(cfg(100, 20000).problems.isEmpty)
    assert(cfg(100, 1).problems.nonEmpty)
  }

  test(
    "nothing runs above the ceiling: PipelineDriver.run, RunConfig.fromProperties and DblpExtractJob.run all refuse"
  ) {
    val c = cfg(1001)
    val r = PipelineDriver.run(new org.apache.hadoop.conf.Configuration(), c, HarnessExecutor)
    assert(r.isLeft && r.left.exists(_.contains("ceiling")), r.toString)
    assert(
      !java.nio.file.Files.exists(java.nio.file.Paths.get(PipelineDriver.runDir(c))),
      "a run directory was created"
    )
    val props = c.toProperties
    assert(RunConfig.fromProperties(props).isLeft)
    assert(RunConfig.fromProperties(props.updated("maxTeamSize", "1000")).isRight)
    assert(RunConfig.fromProperties(props.updated("maxTeamSize", "abc")).isLeft)
    assert(
      DblpExtractJob
        .run(new org.apache.hadoop.conf.Configuration(), c, TestSupport.dblpSample.toString)
        .isLeft
    )
    assert(
      !java.nio.file.Files.exists(java.nio.file.Paths.get(c.jobDir(DblpExtractJob.Name))),
      "job dir created above ceiling"
    )
  }

  // ---- job level -----------------------------------------------------------------------------------

  private val Sizes = Vector(1, 2, 3, 4, 5, 10, 100, 101, 1000, 1001)

  private lazy val teams: PipeRun = {
    val recs = Sizes.zipWithIndex.map { (n, k) =>
      article(
        s"conf/team/T$k",
        s"Paper with a team of $n authors",
        (0 until n).map(i => s"Given${k}x$i Family${k}x$i")
      )
    }
    val f = write(tmp("adv-teams"), "dblp.xml", utf8(dblpFile(recs*)))
    pipeline(Map("dblp" -> f.toString), reducers = 4, split = 30000L)
  }

  private def idOf(k: Int) = s"dblp:conf/team/T$k"

  test(
    "pipeline: pair counts n(n-1)/2 for 1..100, team and author rows for every team, nothing for 101/1000/1001"
  ) {
    val pr = teams
    val pairs = pr
      .seq(Streams.PairCandidates)
      .map(r => Contracts.read[CoauthorPairCandidate](r._2).toOption.get)
    val byWork = pairs.groupBy(_.workId).view.mapValues(_.size.toLong).toMap
    Sizes.zipWithIndex.foreach { (n, k) =>
      if (n <= 100) assertEquals(byWork.getOrElse(idOf(k), 0L), n.toLong * (n - 1) / 2, s"n=$n")
      else assertEquals(byWork.get(idOf(k)), None, s"n=$n has partial pairs")
    }
    assert(pairs.forall(c => c.researcherA.compareTo(c.researcherB) < 0))
    assertEquals(pr.seq(Streams.Teams).size, Sizes.size)
    assertEquals(pr.seq(Streams.AuthorPapers).size, Sizes.sum)
    val tp = pr.jobCounters("team-pair")
    assertEquals(tp("EMITTED_PAIRS"), Sizes.filter(_ <= 100).map(n => n.toLong * (n - 1) / 2).sum)
    assertEquals(tp("OVERSIZED_TEAM"), 3L)
    assertEquals(tp.getOrElse("SCHEMA_FAILURE", 0L), 0L)
  }

  test(
    "pipeline: team-overflow rows are explicit and exact; observed maxima report the 1001 team"
  ) {
    val pr = teams
    val ov = pr.lines("overflow").map(ujson.read(_)).filter(_("kind").str == "TEAM")
    assertEquals(ov.size, 3)
    assertEquals(
      ov.map(o => (o("teamSize").num.toInt, o("wouldEmitPairs").num.toLong)).sorted,
      Vector((101, 5050L), (1000, 499500L), (1001, 500500L))
    )
    ov.foreach { o =>
      assertEquals(
        (o("pairsEmitted").num.toInt, o("teamEmitted").bool, o("maxTeamSize").num.toInt),
        (0, true, 100)
      )
    }
    assertEquals(pr.result.observed.maxTeamSize, 1001)
    assertEquals(pr.result.observed.largestPairExpansion, 500500L)
    assertEquals(pr.result.observed.largestEmittedPairs, 4950L)
  }

  test(
    "pipeline: oversized teams skip COAUTHOR_CONTEXT blocking and say so; the 100-team does not"
  ) {
    val pr = teams
    val skipped =
      pr.lines("overflow").map(ujson.read(_)).filter(_("kind").str == "BLOCK_TYPE_SKIPPED")
    assertEquals(skipped.map(_("workId").str).sorted, Vector(idOf(7), idOf(8), idOf(9)).sorted)
    assertEquals(pr.jobCounters("blocking")("OVERSIZED_TEAM_CONTEXT_SKIPPED"), 3L)
    val ctxBlocks = pr
      .seq(Streams.MatchCandidates)
      .map(r => Contracts.read[MatchCandidate](r._2).toOption.get)
      .filter(_.blockType == BlockingLogic.CoauthorContext)
    assert(
      ctxBlocks.forall(c =>
        !Set(idOf(7), idOf(8), idOf(9)).exists(w => c.provenance.sourceRecordId.contains(w))
      )
    )
  }

  test(
    "pipeline: an author team of exactly 100 is fully expanded (4,950 distinct canonical pairs) across 4 reducers"
  ) {
    val pr = teams
    val pairs = pr
      .seq(Streams.PairCandidates)
      .map(r => Contracts.read[CoauthorPairCandidate](r._2).toOption.get)
      .filter(_.workId == idOf(6))
    assertEquals(pairs.size, 4950)
    assertEquals(pairs.map(c => (c.researcherA, c.researcherB)).distinct.size, 4950)
    val team = Contracts
      .read[PublicationTeam](pr.seq(Streams.Teams).find(_._1 == idOf(6)).get._2)
      .toOption
      .get
    assertEquals(
      pairs.flatMap(c => Vector(c.researcherA, c.researcherB)).toSet,
      team.researcherIds.toSet
    )
  }
}
