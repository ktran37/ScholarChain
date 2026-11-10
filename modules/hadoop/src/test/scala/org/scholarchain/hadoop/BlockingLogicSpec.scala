package org.scholarchain.hadoop

import org.scholarchain.core.*

/** Blocking keys, bounded-memory reduction, overflow and features. The "common name" case: 300
  * mentions of "Wei Zhang" land in one `NAME_INITIALS` block (`zhang|w`).
  */
class BlockingLogicSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def params(max: Int = 500, maxTeam: Int = 100) =
    BlockParams(TestSupport.TestRunId, "snap-test", "/in/works", max, maxTeam)

  private def mkWork(
      i: Int,
      names: Seq[String],
      title: Option[String] = None,
      venue: Option[String] = None,
      year: Int = 2020,
      aff: Option[String] = None
  ): WorkRecord = {
    val in = WorkIn(
      s"rec-$i",
      "dblp",
      title.getOrElse(s"A distinct title number $i about subject$i"),
      Some(year),
      venue,
      Some(s"10.1000/blk$i"),
      None,
      names.toVector.map(n => MentionIn(n, affiliationRaw = aff))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work: ${o.rejects}"))
    Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
  }

  /** What Hadoop does between map and reduce: sort by full key, group by block. */
  private def shuffle(ws: Seq[WorkRecord], p: BlockParams): Vector[(String, Vector[String])] = {
    // JobSupport.write prefixes the shuffle key with the stream name
    val ems = ws
      .map(BlockingLogic.mapWork(_, p))
      .flatMap(_.emissions)
      .filter(_.stream == BlockingLogic.ShuffleStream) // other streams are written directly
      .map(e => e.copy(key = Streams.shuffleKey(e.stream, e.key)))
      .sortBy(_.key)
    ems
      .groupBy(e => BlockingLogic.groupOf(e.key))
      .toVector
      .sortBy(_._1)
      .map((g, es) => g -> es.map(_.value).toVector)
  }

  private def reduceAll(
      ws: Seq[WorkRecord],
      p: BlockParams
  ): (Outcome, BlockStats, Vector[(String, BlockStats)]) = {
    val sink = new CollectingSink
    val per = shuffle(ws, p).map((g, vs) => g -> BlockingLogic.reduce(g, vs.iterator, p, sink))
    (sink.outcome, per.map(_._2).foldLeft(BlockStats())(_ merge _), per)
  }

  private def group(blockType: String, key: String) = s"block\u0001$blockType\u0001$key"

  private def candidates(o: Outcome): Vector[MatchCandidate] =
    o.emissions.filter(_.stream == Streams.MatchCandidates).map { e =>
      Contracts.read[MatchCandidate](e.value).fold(vs => fail(vs.toString), identity)
    }

  test("map side: block types and keys of one work") {
    val w =
      mkWork(1, Seq("Wei Zhang", "Li Wang"), venue = Some("openalex:S99"), aff = Some("MIT; Other"))
    val o = BlockingLogic.mapWork(w, params())
    val keys =
      o.emissions
        .map(e =>
          BlockingLogic
            .groupOf(Streams.shuffleKey(e.stream, e.key))
            .split('\u0001')
            .drop(1)
            .toVector
        )
        .toSet
    assertEquals(
      keys,
      Set(
        Vector("NAME_INITIALS", "zhang|w"),
        Vector("NAME_INITIALS", "wang|l"),
        Vector("NAME_TOKEN", "wei+zhang"),
        Vector("NAME_TOKEN", "li+wang"),
        Vector("AFFILIATION_SURNAME", "zhang|mit"),
        Vector("AFFILIATION_SURNAME", "wang|mit"),
        Vector("COAUTHOR_CONTEXT", "zhang|w#wang|l"),
        Vector("COAUTHOR_CONTEXT", "wang|l#zhang|w"),
        Vector("TITLE_YEAR", "a distinct title number 1 about|2020"),
        Vector("VENUE_YEAR", "openalex:S99|2020")
      )
    )
    assertEquals(o.counts.get(BLOCKING_KEYS_EMITTED), 10L)
  }

  test("map side: mentions without a name key are counted, the keys are unchanged (H2)") {
    // normal two-token names: no counter
    val normal = BlockingLogic.mapWork(mkWork(5, Seq("Ann Smith", "Bob Jones")), params())
    assertEquals(normal.counts.get(MENTIONS_WITHOUT_NAME_KEY), 0L)
    assertEquals(normal.counts.get(MENTIONS_WITHOUT_ANY_KEY), 0L)
    // single-token Latin names: no NAME_INITIALS or NAME_TOKEN key (CJK names: see CjkBlockingSpec)
    val bare = BlockingLogic.mapWork(mkWork(6, Seq("Socrates", "Plato")), params())
    assertEquals(bare.counts.get(MENTIONS_WITHOUT_NAME_KEY), 2L)
    // no affiliation and no coauthor key either: no key of any type, so nothing is emitted
    assertEquals(bare.counts.get(MENTIONS_WITHOUT_ANY_KEY), 2L)
    assertEquals(bare.emissions.count(_.stream == Streams.BlockOverflow), 0)
    assert(!bare.emissions.exists(e => e.key.startsWith("NAME_")), bare.emissions.toString)
    // mixed: only the two keyless mentions are counted; the keyed mention emits its 2 name keys
    val mixed = BlockingLogic.mapWork(mkWork(7, Seq("Socrates", "Plato", "Ann Smith")), params())
    assertEquals(mixed.counts.get(MENTIONS_WITHOUT_NAME_KEY), 2L)
    assertEquals(mixed.counts.get(MENTIONS_WITHOUT_ANY_KEY), 2L)
    assertEquals(
      mixed.emissions.count(e =>
        e.key.startsWith("NAME_INITIALS") || e.key.startsWith("NAME_TOKEN")
      ),
      2
    )
    // a name-keyless mention with an affiliation still gets a key: name counter only
    val withAff = BlockingLogic.mapWork(mkWork(8, Seq("Socrates"), aff = Some("MIT")), params())
    assertEquals(withAff.counts.get(MENTIONS_WITHOUT_NAME_KEY), 1L)
    assertEquals(withAff.counts.get(MENTIONS_WITHOUT_ANY_KEY), 0L)
  }

  test("map side: a team above maxTeamSize emits no coauthor-context blocks and says so") {
    val w = mkWork(2, Seq("A Alpha", "B Beta", "C Gamma", "D Delta"))
    val o = BlockingLogic.mapWork(w, params(maxTeam = 3))
    // F6: a counter distinct from team-pair's OVERSIZED_TEAM, plus an explicit overflow row
    assertEquals(o.counts.get(OVERSIZED_TEAM_CONTEXT_SKIPPED), 1L)
    assertEquals(o.counts.get(OVERSIZED_TEAM), 0L)
    val rows = o.emissions.filter(_.stream == Streams.BlockOverflow).map(e => ujson.read(e.value))
    assertEquals(rows.size, 1)
    assertEquals(rows.head("reasonCode").str, "OVERSIZED_TEAM_CONTEXT_SKIPPED")
    assertEquals(rows.head("workId").str, w.workId)
    assertEquals(rows.head("teamSize").num, 4.0)
    assertEquals(rows.head("blockType").str, "COAUTHOR_CONTEXT")
    assert(
      !BlockingLogic
        .mapWork(w, params(maxTeam = 4))
        .emissions
        .exists(_.stream == Streams.BlockOverflow)
    )
    assert(!o.emissions.exists(_.key.contains("COAUTHOR_CONTEXT")))
    assert(
      BlockingLogic
        .mapWork(w, params(maxTeam = 4))
        .emissions
        .exists(_.key.contains("COAUTHOR_CONTEXT"))
    )
  }

  test("a name without a usable surname or initial gives no name block (no empty key)") {
    val w = mkWork(3, Seq("Madonna"))
    val o = BlockingLogic.mapWork(w, params())
    assert(!o.emissions.exists(_.key.contains("NAME_INITIALS")))
    assert(!o.emissions.exists(_.key.contains("NAME_TOKEN")))
  }

  // ---- common name: 300 Wei Zhang ----------------------------------------------------------------

  private lazy val common: Vector[WorkRecord] =
    Vector.tabulate(300)(i => mkWork(i, Seq("Wei Zhang")))

  test("common name within the bound: 300 mentions give 44,850 candidates, none dropped") {
    val (o, stats, _) = reduceAll(common, params(max = 500))
    val all = o.emissions.filter(_.stream == Streams.MatchCandidates)
    // two rules find the same 44,850 pairs (NAME_INITIALS and NAME_TOKEN), each with its own ids
    assertEquals(all.size, 2 * (300 * 299 / 2))
    assertEquals(o.counts.get(MATCH_CANDIDATES_EMITTED), all.size.toLong)
    assertEquals(all.map(_.key).distinct.size, all.size) // candidate ids are unique
    assertEquals(o.counts.get(OVERSIZED_BLOCK), 0L)
    assertEquals(stats.largestSize, 300L)
    assertEquals(stats.peakBuffered, 300)
    val sample = (all.take(100) ++ all.takeRight(100)).map(e =>
      Contracts.read[MatchCandidate](e.value).toOption.get
    )
    assert(sample.forall(c => c.blockSize == 300 && c.blockKey != ""))
    assertEquals(sample.map(_.blockType).toSet, Set("NAME_INITIALS", "NAME_TOKEN"))
  }

  test(
    "common name over the bound: OVERSIZED_BLOCK, all 300 ids in the overflow stream, memory bounded"
  ) {
    val (o, stats, _) = reduceAll(common, params(max = 100))
    assertEquals(o.counts.get(OVERSIZED_BLOCK), 2L) // NAME_INITIALS and NAME_TOKEN
    assertEquals(candidates(o), Vector.empty)
    assert(stats.peakBuffered <= 100, s"peak ${stats.peakBuffered}")
    val rows = o.emissions.filter(_.stream == Streams.BlockOverflow).map(e => ujson.read(e.value))
    val ni = rows.filter(_("blockType").str == "NAME_INITIALS")
    val chunks = ni.filter(_("kind").str == "BLOCK_CHUNK")
    val summary = ni.filter(_("kind").str == "BLOCK_SUMMARY")
    assertEquals(chunks.size, 3)
    assertEquals(chunks.map(_("memberIds").arr.size), Vector(100, 100, 100))
    val ids = chunks.flatMap(_("memberIds").arr.map(_.str))
    assertEquals(ids.distinct.size, 300) // every member id is there once
    assertEquals(ids, ids.sorted) // secondary-sorted input gives sorted chunks
    assertEquals(summary.size, 1)
    val s = summary.head
    assertEquals(s("blockKey").str, "zhang|w")
    assertEquals(s("size").num, 300.0)
    assertEquals(s("maxBlockSize").num, 100.0)
    assertEquals(s("chunks").num, 3.0)
    assertEquals(s("reasonCode").str, "BLOCK_EXCEEDS_MAX_BLOCK_SIZE")
    assertEquals(s("memberKind").str, "RESEARCHER_MENTION")
    assertEquals(o.counts.get(BLOCK_OVERFLOW_MEMBERS), 600L)
    assertEquals(stats.oversizedBlocks, 2L)
  }

  test("the bound is exact: max members are fine, max+1 overflow") {
    val ws = common.take(11)
    val atBound = reduceAll(ws, params(max = 11))._1
    assertEquals(atBound.counts.get(OVERSIZED_BLOCK), 0L)
    assertEquals(candidates(atBound).count(_.blockType == "NAME_INITIALS"), 55)
    val over = reduceAll(ws, params(max = 10))._1
    assertEquals(over.counts.get(OVERSIZED_BLOCK), 2L)
    val chunks = over.emissions
      .filter(_.stream == Streams.BlockOverflow)
      .map(e => ujson.read(e.value))
      .filter(r => r("kind").str == "BLOCK_CHUNK" && r("blockType").str == "NAME_INITIALS")
    assertEquals(chunks.map(_("memberIds").arr.size), Vector(10, 1))
  }

  test("a lazily generated block is consumed as a stream: the buffer never exceeds the bound") {
    val p = params(max = 50)
    val template =
      BlockingLogic.mapWork(common.head, p).emissions.find(_.key.contains("NAME_INITIALS")).get
    val sample = Member.parse(template.value).toOption.get
    var produced = 0
    val values = Iterator.tabulate(100000) { i =>
      produced += 1
      sample.copy(id = f"am-v1:${i}%032x").toJson
    }
    val sink = new CollectingSink
    val st = BlockingLogic.reduce(group("NAME_INITIALS", "zhang|w"), values, p, sink)
    assertEquals(produced, 100000)
    assertEquals(st.largestSize, 100000L)
    assert(st.peakBuffered <= 50)
    assertEquals(sink.outcome.counts.get(OVERSIZED_BLOCK), 1L)
    assertEquals(sink.outcome.counts.get(BLOCK_OVERFLOW_MEMBERS), 100000L)
    assertEquals(sink.outcome.emissions.count(_.stream == Streams.BlockOverflow), 2000 + 1)
  }

  // ---- candidates --------------------------------------------------------------------------------

  test(
    "candidates are valid MatchCandidates: ordered pair, id, features finite in [0,1], version"
  ) {
    val ws = Vector(
      mkWork(1, Seq("Wei Zhang")),
      mkWork(2, Seq("Wei Zhang")),
      mkWork(3, Seq("W Zhang"))
    )
    val (o, _, _) = reduceAll(ws, params())
    val cs = candidates(o).filter(_.blockType == "NAME_INITIALS")
    assertEquals(cs.size, 3)
    cs.foreach { c =>
      assertEquals(c.kind, MatchCandidateKind.RESEARCHER_MENTION)
      assert(c.leftId.compareTo(c.rightId) < 0)
      assertEquals(c.featureVersion, BlockingLogic.FeatureVersion)
      assertEquals(c.blockSize, 3)
      assert(c.features.values.forall(v => !v.isNaN && v >= 0.0 && v <= 1.0))
      assertEquals(
        c.features.keySet,
        Set(
          "surname_equal",
          "first_initial_equal",
          "initials_compatible",
          "given_prefix_compatible",
          "token_jaccard",
          "edit_similarity",
          "same_work",
          "same_source",
          "orcid_match",
          "orcid_conflict",
          "affiliation_token_jaccard"
        )
      )
      assertEquals(c.provenance.sourceDataset, SourceType.DERIVED)
      assertEquals(c.provenance.ruleVersion, BlockingLogic.RuleVersion)
      assertEquals(c.provenance.counters("block_size"), 3L)
      assertEquals(
        c.candidateId,
        StableIds
          .matchCandidateId(c.kind, c.leftId, c.rightId, "NAME_INITIALS")
          .toOption
          .get
      )
    }
    val exact = cs.filter(c => c.features("edit_similarity") == 1.0)
    assertEquals(exact.size, 1) // only the two identical "wei zhang" names
  }

  test("features: ORCID match and conflict, same work, affiliation overlap") {
    def m(id: String, orcid: Option[String], aff: String, w: String) =
      Member("M", id, "dblp", w, "wei zhang", orcid, aff, "", None, None, None, 1, Vector("k"))
    val a = m("am-v1:" + "a" * 32, Some("0000-0002-1825-0097"), "mit cambridge", "w1")
    val same = BlockingLogic.features(
      a,
      m("am-v1:" + "b" * 32, Some("0000-0002-1825-0097"), "mit boston", "w1")
    )
    assertEquals(same("orcid_match"), 1.0)
    assertEquals(same("orcid_conflict"), 0.0)
    assertEquals(same("same_work"), 1.0)
    assertEquals(same("affiliation_token_jaccard"), 1.0 / 3.0) // {mit} / {mit,cambridge,boston}
    val other =
      BlockingLogic.features(a, m("am-v1:" + "c" * 32, Some("0000-0001-5109-3700"), "", "w2"))
    assertEquals(other("orcid_match"), 0.0)
    assertEquals(other("orcid_conflict"), 1.0)
    assertEquals(other("affiliation_token_jaccard"), 0.0)
    val none = BlockingLogic.features(a, m("am-v1:" + "d" * 32, None, "mit", "w2"))
    assertEquals(none("orcid_match"), 0.0)
    assertEquals(none("orcid_conflict"), 0.0)
  }

  test("work blocks: same title and year gives a WORK candidate with its own features") {
    val ws = Vector(
      mkWork(
        1,
        Seq("A One"),
        title = Some("Graph methods for scholarly data"),
        venue = Some("openalex:S1")
      ),
      mkWork(
        2,
        Seq("B Two", "C Three"),
        title = Some("Graph methods for scholarly data"),
        venue = Some("openalex:S1")
      )
    )
    val (o, _, _) = reduceAll(ws, params())
    val titleYear = candidates(o).filter(_.blockType == "TITLE_YEAR")
    assertEquals(titleYear.size, 1)
    val c = titleYear.head
    assertEquals(c.kind, MatchCandidateKind.WORK)
    assertEquals(c.features("title_token_jaccard"), 1.0)
    assertEquals(c.features("year_equal"), 1.0)
    assertEquals(c.features("venue_equal"), 1.0)
    assertEquals(c.features("doi_equal"), 0.0)
    assertEquals(c.features("author_count_ratio"), 0.5)
    assertEquals(candidates(o).count(_.blockType == "VENUE_YEAR"), 1)
  }

  test("a pair that shares two coauthor-context keys is emitted once (smallest common key)") {
    val ws = Vector(
      mkWork(1, Seq("Wei Zhang", "Li Wang", "Jo Smith")),
      mkWork(2, Seq("Wei Zhang", "Li Wang", "Jo Smith"))
    )
    val (o, _, _) = reduceAll(ws, params())
    val cc = candidates(o).filter(_.blockType == "COAUTHOR_CONTEXT")
    // zhang|w mentions share {zhang|w#smith|j, zhang|w#wang|l}; likewise for wang and smith
    assertEquals(cc.size, 3)
    assertEquals(cc.map(_.candidateId).distinct.size, 3)
    assert(cc.exists(_.blockKey == "zhang|w#smith|j")) // the smaller of the two shared keys
    assert(!cc.exists(_.blockKey == "zhang|w#wang|l"))
    assert(o.counts.get(PAIR_DEDUP_SKIPPED) >= 3L)
  }

  test("a duplicate member id (same mention from two sources) is counted, never a self pair") {
    val w = mkWork(1, Seq("Wei Zhang"))
    val ms = BlockingLogic.mapWork(w, params()).emissions.filter(_.key.contains("NAME_INITIALS"))
    val other = mkWork(2, Seq("Wei Zhang"))
    val os =
      BlockingLogic.mapWork(other, params()).emissions.filter(_.key.contains("NAME_INITIALS"))
    val vals = (ms ++ ms ++ os).sortBy(_.key).map(_.value)
    val sink = new CollectingSink
    BlockingLogic.reduce(group("NAME_INITIALS", "zhang|w"), vals.iterator, params(), sink)
    assertEquals(sink.outcome.counts.get(DUPLICATE), 1L)
    assertEquals(candidates(sink.outcome).size, 1)
    assertEquals(sink.outcome.counts.get(SCHEMA_FAILURE), 0L)
  }

  test("F10: the same member id with DIFFERENT content is a CONFLICT, not a duplicate") {
    val w = mkWork(1, Seq("Wei Zhang"))
    val a = BlockingLogic.mapWork(w, params()).emissions.find(_.key.contains("NAME_INITIALS")).get
    val changed = ujson.read(a.value)
    changed("a") = "elsewhere university"
    val b = ujson.write(changed)
    val other = mkWork(2, Seq("Wei Zhang"))
    val o = BlockingLogic
      .mapWork(other, params())
      .emissions
      .find(_.key.contains("NAME_INITIALS"))
      .get
      .value
    // adjacent (job order: same member id, ordered by value hash)
    val s1 = new CollectingSink
    BlockingLogic.reduce(group("NAME_INITIALS", "zhang|w"), Iterator(a.value, b, o), params(), s1)
    assertEquals(s1.outcome.counts.get(CONFLICT), 1L)
    assertEquals(s1.outcome.counts.get(DUPLICATE), 0L)
    assertEquals(candidates(s1.outcome).size, 1)
    // not adjacent (other order): same counts, same output
    val s2 = new CollectingSink
    BlockingLogic.reduce(group("NAME_INITIALS", "zhang|w"), Iterator(a.value, o, b), params(), s2)
    assertEquals(s2.outcome.counts.get(CONFLICT), 1L)
    assertEquals(s2.outcome.counts.get(DUPLICATE), 0L)
    assertEquals(
      s2.outcome.emissions.sortBy(e => (e.stream, e.key)),
      s1.outcome.emissions.sortBy(e => (e.stream, e.key))
    )
  }

  test("a block of one member is a singleton, not an error; an unreadable member is a reject") {
    val w = mkWork(1, Seq("Wei Zhang"))
    val one = BlockingLogic.mapWork(w, params()).emissions.filter(_.key.contains("NAME_INITIALS"))
    val sink = new CollectingSink
    BlockingLogic.reduce(
      group("NAME_INITIALS", "zhang|w"),
      one.map(_.value).iterator,
      params(),
      sink
    )
    assertEquals(sink.outcome.counts.get(BLOCK_SINGLETON), 1L)
    val sink2 = new CollectingSink
    BlockingLogic.reduce(group("NAME_INITIALS", "x"), Iterator("not json"), params(), sink2)
    assertEquals(sink2.outcome.rejects.map(_.reasonCode), Vector(ReasonCode.JsonMalformed))
  }

  test("a key longer than 512 characters is cut and made unique; candidates stay valid") {
    val long = "z" * 600
    val ws = Vector(mkWork(1, Seq(s"Wei $long")), mkWork(2, Seq(s"Wei $long")))
    val (o, _, _) = reduceAll(ws, params())
    val cs = candidates(o)
    assert(cs.nonEmpty)
    assert(cs.forall(_.blockKey.length <= MatchCandidate.MaxBlockKeyLength))
    assertEquals(o.counts.get(SCHEMA_FAILURE), 0L)
  }

  test("reduction output does not depend on the arrival order of the map output") {
    val ws = common.take(40) ++ Vector(mkWork(900, Seq("Li Wang")), mkWork(901, Seq("Li Wang")))
    val p = params(max = 25)
    val a = reduceAll(ws, p)._1
    val b = reduceAll(ws.reverse, p)._1
    def canon(o: Outcome) = (o.emissions.sortBy(e => (e.stream, e.key, e.value)), o.counts.render)
    assertEquals(canon(a), canon(b))
  }
}
