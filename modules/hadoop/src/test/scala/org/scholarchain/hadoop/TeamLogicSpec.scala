package org.scholarchain.hadoop

import org.scholarchain.core.*

/** Teams, author-paper rows and coauthor pairs with HAND-CHECKED counts: a team of n authors has
  * n*(n-1)/2 pairs: 1 -> 0, 2 -> 1, 3 -> 3, 4 -> 6, 5 -> 10, 10 -> 45, 100 -> 4,950; 101 members
  * exceed the default `maxTeamSize` 100 (would-be 5,050 pairs) and are reported, not expanded into
  * `pair-candidates` (their pairs go to `large-team-pairs`, see `LargeTeamPairsSpec`).
  */
class TeamLogicSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def params(max: Int = 100) =
    TeamParams(TestSupport.TestRunId, "snap-test", "/in/works", max)

  /** A validated work with `n` authors; returns (workId, JSON). */
  private def work(
      n: Int,
      doi: String = "10.1000/team",
      source: SourceType = SourceType.DBLP,
      names: Int => String = i => s"Given$i Family$i"
  ): (String, String) = {
    val in = WorkIn(
      s"rec-$doi",
      "dblp",
      "A title for a team",
      Some(2020),
      None,
      Some(doi),
      None,
      Vector.tabulate(n)(i => MentionIn(names(i)))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(source), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work: ${o.rejects}"))
    (e.key, e.value)
  }

  private def resolve(vals: Seq[String], id: String, max: Int = 100) =
    TeamLogic.resolve(id, vals.iterator, params(max))

  private def rows(o: Outcome, s: String) = o.emissions.filter(_.stream == s)

  /** Unwraps a setup Either; a Left becomes a readable test failure. */
  private def ok[A](e: Either[Any, A]): A = e.fold(v => fail(v.toString), identity)

  /** Unwraps an Option; a None becomes a readable test failure naming what was expected. */
  private def some[A](o: Option[A], what: String): A = o.getOrElse(fail(s"expected $what"))

  private def check(n: Int, expectedPairs: Long): Unit =
    test(s"team of $n: $expectedPairs pairs, 1 team row, $n author-paper rows") {
      val (id, json) = work(n)
      val (o, stats) = resolve(Seq(json), id)
      assertEquals(rows(o, Streams.PairCandidates).size.toLong, expectedPairs)
      assertEquals(o.counts.get(EMITTED_PAIRS), expectedPairs)
      assertEquals(rows(o, Streams.AuthorPapers).size, n)
      assertEquals(rows(o, Streams.Teams).size, 1)
      assertEquals(o.counts.get(OVERSIZED_TEAM), 0L)
      assertEquals(o.rejects, Vector.empty)
      assertEquals(stats.maxTeamSize, n)
      assertEquals(stats.maxPairExpansion, expectedPairs)
      val positions = ok(Contracts.read[WorkRecord](json)).authors.map { m =>
        ok(ProvisionalIdentity.researcherId(m.mentionId)) ->
          ok(AuthorPosition.fromOrdinal(m.ordinal))
      }.toMap
      // every pair is canonical (A before B), distinct, and covers each unordered couple once
      val pairs = rows(o, Streams.PairCandidates).map { e =>
        val c =
          Contracts.read[CoauthorPairCandidate](e.value).fold(vs => fail(vs.toString), identity)
        assertEquals(c.teamSize, n)
        assertEquals(c.workId, id)
        assertEquals(c.year, Some(2020))
        assertEquals(c.authorPositionA, positions(c.researcherA))
        assertEquals(c.authorPositionB, positions(c.researcherB))
        assert(c.researcherA.compareTo(c.researcherB) < 0)
        assertEquals(e.key, s"${c.researcherA}|${c.researcherB}|$id")
        (c.researcherA, c.researcherB)
      }
      assertEquals(pairs.distinct.size, pairs.size)
      val team = ok(Contracts.read[PublicationTeam](rows(o, Streams.Teams).head.value))
      val ids = team.researcherIds
      assertEquals(ids.size, n)
      val expected = for { i <- ids.indices; j <- ids.indices if i < j } yield (ids(i), ids(j))
      assertEquals(pairs.toSet, expected.toSet)
    }

  check(1, 0L)
  check(2, 1L)
  check(3, 3L)
  check(4, 6L)
  check(5, 10L)
  check(10, 45L)
  check(100, 4950L)

  test("pair positions follow author order when canonical researcher order is reversed") {
    val (id, json) = work(10)
    val w = ok(Contracts.read[WorkRecord](json))
    val positionById = w.authors.map { m =>
      ok(ProvisionalIdentity.researcherId(m.mentionId)) ->
        ok(AuthorPosition.fromOrdinal(m.ordinal))
    }.toMap
    val (o, _) = resolve(Seq(json), id)
    val pairs = rows(o, Streams.PairCandidates).map(e =>
      Contracts.read[CoauthorPairCandidate](e.value).fold(vs => fail(vs.toString), identity)
    )
    assert(pairs.exists(c => positionById(c.researcherA) > positionById(c.researcherB)))
    pairs.foreach { c =>
      assertEquals(c.authorPositionA, positionById(c.researcherA))
      assertEquals(c.authorPositionB, positionById(c.researcherB))
    }
  }

  test("team of 0 (a proceedings with editors only): nothing written, counted EMPTY_TEAM") {
    val (id, json) = work(0)
    val (o, stats) = resolve(Seq(json), id)
    // the work itself is still selected (it can be blocked by title); no team or pair rows
    assertEquals(o.emissions.map(_.stream), Vector(Streams.SelectedWorks))
    assertEquals(o.counts.get(EMPTY_TEAM), 1L)
    assertEquals(stats.maxTeamSize, 0)
  }

  test(
    "team of 101 is over the default bound: team and authorships kept, no pair-candidates rows, explicit overflow"
  ) {
    val (id, json) = work(101)
    val (o, stats) = resolve(Seq(json), id)
    assertEquals(rows(o, Streams.PairCandidates), Vector.empty)
    assertEquals(rows(o, Streams.Teams).size, 1)
    assertEquals(rows(o, Streams.AuthorPapers).size, 101)
    assertEquals(o.counts.get(OVERSIZED_TEAM), 1L)
    assertEquals(o.counts.get(EMITTED_PAIRS), 0L)
    val ov = ujson.read(rows(o, Streams.TeamOverflow).head.value)
    assertEquals(ov("kind").str, "TEAM")
    assertEquals(ov("reasonCode").str, "OVERSIZED_TEAM")
    assertEquals(ov("workId").str, id)
    assertEquals(ov("teamSize").num, 101.0)
    assertEquals(ov("wouldEmitPairs").num, 5050.0) // 101 * 100 / 2
    assertEquals(ov("maxTeamSize").num, 100.0)
    assertEquals(ov("pairsEmitted").num, 0.0)
    assertEquals(stats.maxPairExpansion, 5050L)
    assertEquals(stats.maxEmittedPairs, 0L)
  }

  test("the bound is configurable: 4 authors with maxTeamSize 3 overflow, with 4 they expand") {
    val (id, json) = work(4)
    assertEquals(resolve(Seq(json), id, 3)._1.counts.get(OVERSIZED_TEAM), 1L)
    assertEquals(resolve(Seq(json), id, 4)._1.counts.get(EMITTED_PAIRS), 6L)
  }

  test("provisional identity: a valid core researcher ID per mention, no identity claim") {
    val (id, json) = work(3)
    val (o, _) = resolve(Seq(json), id)
    val w = ok(Contracts.read[WorkRecord](json))
    val aps = rows(o, Streams.AuthorPapers).map(e =>
      Contracts.read[AuthorshipRecord](e.value).fold(vs => fail(vs.toString), identity)
    )
    assertEquals(aps.map(_.mentionId), w.authors.map(_.mentionId))
    aps.foreach { a =>
      assert(IdFormat.isResearcherId(a.researcherId))
      assert(a.researcherId.startsWith("scid-v1:"))
      assertEquals(a.resolutionConfidence, 0.0)
      assertEquals(a.teamSize, 3)
      assertEquals(a.provenance.sourceDataset, SourceType.DERIVED)
      assertEquals(a.researcherId, ok(StableIds.identityId(a.mentionId)))
    }
    assertEquals(
      rows(o, Streams.AuthorPapers).map(_.key),
      w.authors.map(a => s"${a.mentionId}|$id")
    )
    assertEquals(
      aps.map(_.authorOrdinal).toSet,
      Set(0, 1, 2)
    ) // exposes ordinal under the core name
  }

  test("two mentions with the SAME name get two provisional ids (no merge by name)") {
    val (id, json) = work(2, names = _ => "Wei Zhang")
    val (o, _) = resolve(Seq(json), id)
    val team = ok(Contracts.read[PublicationTeam](rows(o, Streams.Teams).head.value))
    assertEquals(team.researcherIds.distinct.size, 2)
    assertEquals(rows(o, Streams.PairCandidates).size, 1)
  }

  test(
    "provenance of derived records: dataset DERIVED, snapshot, input path, rule, run, counters"
  ) {
    val (id, json) = work(2)
    val (o, _) = resolve(Seq(json), id)
    val c = ok(
      Contracts.read[CoauthorPairCandidate](rows(o, Streams.PairCandidates).head.value)
    )
    val p = c.provenance
    assertEquals(p.sourceDataset, SourceType.DERIVED)
    assertEquals(p.sourceVersion, "snap-test")
    assertEquals(p.inputPath, "/in/works")
    assertEquals(p.ruleVersion, TeamLogic.RuleVersion)
    assertEquals(p.runId, TestSupport.TestRunId)
    assertEquals(p.counters("team_size"), 2L)
  }

  test("same work ID from two sources: the larger author list wins, independent of order") {
    val (id, small) = work(1, source = SourceType.ORCID)
    val (_, big) = work(4, source = SourceType.CROSSREF)
    val (_, big2) = work(4, source = SourceType.DBLP)
    val a = resolve(Seq(small, big, big2), id)._1
    val b = resolve(Seq(big2, small, big), id)._1
    val c = resolve(Seq(big, big2, small), id)._1
    assertEquals(a.emissions, b.emissions)
    assertEquals(a.emissions, c.emissions)
    assertEquals(a.counts.get(CROSS_SOURCE_WORK), 1L)
    // the selected work is the winner, once
    val selected = rows(a, Streams.SelectedWorks)
    assertEquals(selected.size, 1)
    assertEquals(
      ok(Contracts.read[WorkRecord](selected.head.value)).source,
      SourceType.CROSSREF
    )
    assertEquals(rows(a, Streams.AuthorPapers).size, 4)
    val conflict = ujson.read(rows(a, Streams.Conflicts).head.value)
    assertEquals(conflict("winnerSource").str, "crossref") // 'crossref' < 'dblp' on equal authors
    assertEquals(conflict("losers").arr.size, 2)
    assertEquals(conflict("rule").str.take(21), "team-source-selection")
  }

  test("F5: 80 distinct records for one work ID: the winner is the global minimum in any order") {
    val recs = (0 until 80).map(v => work(2, names = i => s"Given${v}x$i Family$v")).toVector
    val id = recs.head._1
    assert(recs.forall(_._1 == id))
    val values = recs.map(_._2)
    def run(vs: Seq[String]) = {
      val (o, _) = resolve(vs, id)
      (o.emissions.map(e => (e.stream, e.key, e.value)).sorted, o.counts.render)
    }
    val forward = run(values)
    assertEquals(run(values.reverse), forward)
    (1 to 5).foreach(s => assertEquals(run(new scala.util.Random(s).shuffle(values)), forward))
    // the selected representation is the minimum by the documented rank
    val ranked =
      values
        .map(v => (some(GroupResolver.contentHash(v), s"a content hash for $v"), v))
        .sortBy(_._1)
    val selected = some(forward._1.find(_._1 == Streams.SelectedWorks), "a selected-works row")._3
    assertEquals(selected, ranked.head._2)
    // 80 distinct, 64 tracked: the overflow is counted in the conflict line, identical in all orders
    val conflict = some(forward._1.find(_._1 == Streams.Conflicts), "a conflicts row")._3
    assertEquals(ujson.read(conflict)("untrackedContents").num, 16.0)
  }

  test("identical repeated records are duplicates, not a cross-source case") {
    val (id, json) = work(3)
    val (o, _) = resolve(Seq(json, json, json), id)
    assertEquals(o.counts.get(DUPLICATE), 2L)
    assertEquals(o.counts.get(CROSS_SOURCE_WORK), 0L)
    assertEquals(rows(o, Streams.Teams).size, 1)
  }

  test("an unreadable value is a schema failure with a reject, not a crash") {
    val (id, json) = work(2)
    val (o, _) = resolve(Seq("{\"not\":\"a work\"}", json), id)
    assertEquals(o.counts.get(SCHEMA_FAILURE), 1L)
    assertEquals(o.rejects.size, 1)
    assertEquals(rows(o, Streams.Teams).size, 1)
  }
}
