package org.scholarchain.hadoop.adversarial

import scala.util.Random

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 4: duplicate and colliding identifiers. Runs the real DBLP job through the harness
  * executor (SIMULATED shuffle) and the real pipeline driver over generated multi-source inputs.
  * Observed behaviour is documented in the test names; README: a mention ID is derived from
  * (workId, ordinal), so the same DOI in several sources collides on mention IDs.
  */
class DuplicateIdSpec extends AdvSuite {
  import Kit.*
  import ScholarChainCounters.*

  private def workKeys(r: JobRun): Vector[String] =
    r.seq(Streams.Works).map(x => ujson.read(x._2)("sourceRecordId").str)

  // ---- same DBLP key twice ----------------------------------------------------------------------

  test(
    "same DBLP key twice, identical content: one work, one set of mentions, DUPLICATE counted, no conflict"
  ) {
    val rec = article("a/b/1", "Same", Seq("Ann Lee", "Bo Kim"), doi = Some("10.5555/same"))
    val run = runDblp(
      utf8(dblpFile(rec, article("a/b/2", "Other", Seq("Cy Roe")), rec)),
      split = 150L,
      reducers = 3
    )
    assertEquals(run.counter("INPUT_RECORDS"), 3L)
    assertEquals(run.counter("ACCEPTED"), 3L) // accepted at map time; the reducer removes the copy
    assertEquals(workKeys(run).sorted, Vector("a/b/1", "a/b/2"))
    assertEquals(run.seq(Streams.Mentions).size, 3)
    assertEquals(run.counter("WORKS_EMITTED"), 2L)
    assertEquals(run.counter("MENTIONS_EMITTED"), 3L)
    // the repeated copy of `rec` is one dropped work plus its two dropped mentions
    assertEquals(run.counter("DUPLICATE"), 3L)
    assertEquals(run.counter("CONFLICT"), 0L)
    assertEquals(run.lines(Streams.Conflicts), Vector.empty)
  }

  test(
    "same DBLP key twice, conflicting content: CONFLICT counted, ONE winner, deterministic in either file order"
  ) {
    val a = article("a/b/1", "Title Version A", Seq("Ann Lee", "Bo Kim"))
    val b = article("a/b/1", "Title Version B", Seq("Cy Roe"))
    val filler = article("a/b/9", "filler", Seq("Dee Fox"))
    val r1 = runDblp(utf8(dblpFile(a, filler, b)), split = 120L, reducers = 3)
    val r2 = runDblp(utf8(dblpFile(b, filler, a)), split = 90L, reducers = 2)
    List(r1, r2).foreach { r =>
      assertEquals(r.counter("CONFLICT"), 1L)
      assertEquals(r.seq(Streams.Works).count(_._1 == "dblp:a/b/1"), 1)
      val c = r.lines(Streams.Conflicts).map(ujson.read(_))
      assertEquals(c.size, 1)
      assertEquals(c.head("id").str, "dblp:a/b/1")
      assertEquals(c.head("losers").arr.size, 1)
    }
    // compare the content (provenance holds the byte offset, which legitimately differs with file order)
    def pick(r: JobRun) =
      r.seq(Streams.Works).filter(_._1 == "dblp:a/b/1").map(x => GroupResolver.contentHash(x._2))
    assertEquals(pick(r1), pick(r2), "winner depends on file order")
    // mentions come only from the winning record (no mention of the loser leaks)
    def mentionsOf(r: JobRun) = r.seq(Streams.Mentions).filter(_._1 != "").map(_._1).toSet
    assertEquals(mentionsOf(r1), mentionsOf(r2))
    val w = Contracts
      .read[WorkRecord](r1.seq(Streams.Works).find(_._1 == "dblp:a/b/1").get._2)
      .toOption
      .get
    assertEquals(
      r1.seq(Streams.Mentions).count(_._2.contains("\"workId\":\"dblp:a/b/1\"")),
      w.authors.size
    )
    // the declared rule: winner is the smallest content hash (same sourceRecordId)
    val hashes = List(a, b).map(x => GroupResolver.contentHash(works(mapDblp(x)).head.value).get)
    val c = ujson.read(r1.lines(Streams.Conflicts).head)
    assertEquals(c("winnerContentHash").str, hashes.min)
    assertEquals(c("rule").str, "min(sourceRecordId, contentHash)")
  }

  test(
    "the same DBLP key with two different DOIs becomes TWO work ids (observed: no conflict is reported by dblp-extract)"
  ) {
    val a = article("a/b/1", "T", Seq("Ann Lee"), doi = Some("10.5555/one"))
    val b = article("a/b/1", "T", Seq("Ann Lee"), doi = Some("10.5555/two"))
    val run = runDblp(utf8(dblpFile(a, b)))
    assertEquals(
      run.seq(Streams.Works).map(_._1).sorted,
      Vector("doi:10.5555/one", "doi:10.5555/two")
    )
    assertEquals(run.counter("CONFLICT"), 0L)
  }

  test(
    "one DBLP key that yields two different work ids is a SAME_SOURCE_KEY_DIFFERENT_IDS conflict-v1 line from identifier-join"
  ) {
    val a = article("a/b/1", "T", Seq("Ann Lee"), doi = Some("10.5555/one"))
    val b = article("a/b/1", "T", Seq("Ann Lee"), doi = Some("10.5555/two"))
    val dir = tmp("adv-dupkey")
    val f = write(dir, "dblp.xml", utf8(dblpFile(a, b)))
    val p = pipeline(Map("dblp" -> f.toString))
    val sk = p
      .lines(Streams.Conflicts)
      .map(ujson.read(_))
      .filter(_("kind").str == "SAME_SOURCE_KEY_DIFFERENT_IDS")
    assertEquals(sk.size, 1)
    assertEquals(sk.head("id").str, "dblp:a/b/1")
    assertEquals(sk.head("conflictSchemaVersion").str, "conflict-v1")
    assertEquals(
      sk.head("workIds").arr.map(_.str).toVector.sorted,
      Vector("doi:10.5555/one", "doi:10.5555/two")
    )
    assertEquals(p.jobCounters("identifier-join").getOrElse("CONFLICT", 0L), 1L)
  }

  test(
    "the same DBLP key and content twice through the whole pipeline: no SAME_SOURCE_KEY_DIFFERENT_IDS line"
  ) {
    val a = article("a/b/1", "T", Seq("Ann Lee"), doi = Some("10.5555/one"))
    val dir = tmp("adv-dupkey-same")
    val f = write(dir, "dblp.xml", utf8(dblpFile(a, a)))
    val p = pipeline(Map("dblp" -> f.toString))
    assertEquals(
      p.lines(Streams.Conflicts)
        .map(ujson.read(_))
        .filter(_("kind").str == "SAME_SOURCE_KEY_DIFFERENT_IDS"),
      Vector.empty
    )
    assertEquals(p.jobCounters("identifier-join").getOrElse("CONFLICT", 0L), 0L)
  }

  test(
    "a duplicated record repeated 200 times collapses to one work; counters account for every copy"
  ) {
    val rec = article("a/b/1", "Many copies", Seq("Ann Lee", "Bo Kim"))
    val run = runDblp(utf8(dblpFile(Seq.fill(200)(rec)*)), split = 700L, reducers = 4)
    assertEquals(run.counter("INPUT_RECORDS"), 200L)
    assertEquals(run.seq(Streams.Works).size, 1)
    assertEquals(run.seq(Streams.Mentions).size, 2)
    assertEquals(run.counter("DUPLICATE"), 199L + 199L) // 199 work copies + 199 venue copies
    assertEquals(run.counter("CONFLICT"), 0L)
  }

  // ---- order independence of the winner above the tracking bound ---------------------------------

  test(
    "GroupResolver: 100 distinct contents of one id give the same winner and losers for random arrival orders"
  ) {
    val base = (1 to 100).map { i =>
      works(mapDblp(article("a/b/1", s"Title number $i", Seq(s"Ann Lee$i")))).head.value
    }.toVector
    val id = "dblp:a/b/1"
    def run(vs: Seq[String]) = new GroupResolver(TestSupport.TestRunId, "dblp-extract", "dblp")
      .resolve(s"works\u0001$id", vs.iterator)
    val ref = run(base)
    val refConflict = ref.emissions.filter(_.stream == Streams.Conflicts).map(_.value)
    val refWinner = ref.emissions.filter(_.stream == Streams.Works).map(_.value)
    (1 to 25).foreach { seed =>
      val shuffled = new Random(seed).shuffle(base)
      val o = run(shuffled)
      assertEquals(
        o.emissions.filter(_.stream == Streams.Works).map(_.value),
        refWinner,
        s"seed $seed"
      )
      val c = o.emissions.filter(_.stream == Streams.Conflicts).map(x => ujson.read(x.value))
      val r = refConflict.map(ujson.read(_))
      assertEquals(c.head("winnerContentHash"), r.head("winnerContentHash"), s"seed $seed")
      assertEquals(c.head("losers"), r.head("losers"), s"seed $seed")
    }
  }

  test(
    "TeamLogic: the selected representation of a work id is independent of arrival order (3 sources, 6 permutations)"
  ) {
    val doi = "10.5555/team"
    def src(s: SourceType, n: Int, pre: String): String = {
      val in = WorkIn(
        s"rec-$pre",
        s.id,
        "Shared title for team",
        Some(2021),
        None,
        Some(doi),
        None,
        Vector.tabulate(n)(i => MentionIn(s"$pre$i Name$i"))
      )
      WorkAssembler
        .assemble(TestSupport.ctx(s), in, 0L, -1L)
        .emissions
        .find(_.stream == Streams.Works)
        .get
        .value
    }
    val vs = Vector(
      src(SourceType.DBLP, 2, "d"),
      src(SourceType.OPENALEX, 3, "o"),
      src(SourceType.CROSSREF, 1, "c")
    )
    val id = "doi:" + doi
    val p = TeamParams(TestSupport.TestRunId, "snap", "/in", 100)
    val outs = vs.permutations.map(perm => TeamLogic.resolve(id, perm.iterator, p)._1).toVector
    outs.foreach { o =>
      assertEquals(
        o.emissions.filter(_.stream == Streams.SelectedWorks).map(_.value),
        outs.head.emissions.filter(_.stream == Streams.SelectedWorks).map(_.value)
      )
      assertEquals(o.counts.get(CROSS_SOURCE_WORK), 1L)
      assertEquals(
        o.emissions.count(_.stream == Streams.PairCandidates),
        3
      ) // the 3-author OpenAlex record wins
    }
    assertEquals(
      ujson
        .read(outs.head.emissions.find(_.stream == Streams.SelectedWorks).get.value)("source")
        .str,
      "openalex"
    )
  }

  // ---- same DOI across sources, mention id collisions, whole pipeline ---------------------------

  private lazy val crossSource: PipeRun = {
    val dir = tmp("adv-xsrc")
    val doi = "10.5555/shared"
    val dblp = write(
      dir,
      "dblp.xml",
      utf8(
        dblpFile(
          article("a/b/1", "Shared Title", Seq("Ann Lee", "Bo Kim"), doi = Some(doi)),
          article("a/b/2", "Only DBLP", Seq("Dee Fox", "Eve Poe"))
        )
      )
    )
    val oa = write(
      dir,
      "oa.jsonl",
      utf8(
        s"""{"id":"https://openalex.org/W100","title":"Shared Title","publication_year":2020,"doi":"https://doi.org/$doi","authorships":[{"author":{"display_name":"Ann M. Lee","id":"https://openalex.org/A1"}},{"author":{"display_name":"Bo Kim","id":"https://openalex.org/A2"}},{"author":{"display_name":"Cy Roe","id":"https://openalex.org/A3"}}]}""" + "\n"
      )
    )
    val cr = write(
      dir,
      "cr.jsonl",
      utf8(
        s"""{"DOI":"$doi","title":["Shared Title"],"author":[{"given":"A.","family":"Lee"}],"issued":{"date-parts":[[2020]]}}""" + "\n"
      )
    )
    pipeline(
      Map(
        "dblp" -> dblp.toString,
        "openalex-works" -> oa.toString,
        "crossref-works" -> cr.toString
      ),
      reducers = 2,
      split = 250L
    )
  }

  test(
    "same DOI in DBLP, OpenAlex and Crossref: three work rows, one work id, one selected representation"
  ) {
    val p = crossSource
    val id = "doi:10.5555/shared"
    val rows = p.seq(Streams.Works).filter(_._1 == id)
    assertEquals(rows.size, 3)
    assertEquals(
      rows.map(r => ujson.read(r._2)("source").str).sorted,
      Vector("crossref", "dblp", "openalex")
    )
    val sel = p.seq(Streams.SelectedWorks).filter(_._1 == id)
    assertEquals(sel.size, 1)
    assertEquals(ujson.read(sel.head._2)("source").str, "openalex") // most authors wins
    val conflicts = p.lines(Streams.Conflicts).map(ujson.read(_)).filter(_("id").str == id)
    assertEquals(conflicts.size, 1)
    assertEquals(conflicts.head("losers").arr.size, 2)
    assertEquals(p.jobCounters("team-pair")("CROSS_SOURCE_WORK"), 1L)
  }

  test(
    "mention ids collide across sources for equal ordinals with different names (documented behaviour), teams use only the winner"
  ) {
    val p = crossSource
    val id = "doi:10.5555/shared"
    val ms = p
      .seq(Streams.Mentions)
      .map(r => Contracts.read[AuthorMention](r._2).toOption.get)
      .filter(_.workId == id)
    assertEquals(ms.size, 2 + 3 + 1)
    val byId = ms.groupBy(_.mentionId)
    assertEquals(byId.size, 3) // ordinals 0,1,2 only
    val ord0 = byId(StableIds.mentionId(id, 0).toOption.get)
    assertEquals(
      ord0.map(_.provenance.sourceDataset).toSet,
      Set(SourceType.DBLP, SourceType.OPENALEX, SourceType.CROSSREF)
    )
    assertEquals(
      ord0.map(_.rawName).toSet,
      Set("Ann Lee", "Ann M. Lee", "A. Lee")
    ) // 3 spellings under ONE mention id
    val team =
      Contracts.read[PublicationTeam](p.seq(Streams.Teams).find(_._1 == id).get._2).toOption.get
    assertEquals(team.authorCount, 3)
    val expectedIds = (0 until 3)
      .map(i => StableIds.identityId(StableIds.mentionId(id, i).toOption.get).toOption.get)
      .sorted
    assertEquals(team.researcherIds.sorted, expectedIds.toVector)
    val pairs = p
      .seq(Streams.PairCandidates)
      .map(r => Contracts.read[CoauthorPairCandidate](r._2).toOption.get)
      .filter(_.workId == id)
    assertEquals(pairs.size, 3)
    assertEquals(p.seq(Streams.AuthorPapers).count(_._2.contains(s""""workId":"$id"""")), 3)
  }

  test(
    "blocking reads only the selected work: no match candidate for the shared work comes from the losing sources"
  ) {
    val p = crossSource
    val id = "doi:10.5555/shared"
    val sharedMentions = (0 until 3).map(i => StableIds.mentionId(id, i).toOption.get).toSet
    val cands =
      p.seq(Streams.MatchCandidates).map(r => Contracts.read[MatchCandidate](r._2).toOption.get)
    // the mention-pair candidates of the shared work are computed from ONE spelling per ordinal (the
    // winner's): there is exactly one candidate per (pair, block type), never one per source spelling
    val touching = cands.filter(c =>
      c.kind == MatchCandidateKind.RESEARCHER_MENTION &&
        sharedMentions.contains(c.leftId) && sharedMentions.contains(c.rightId)
    )
    assertEquals(
      touching.map(c => (c.leftId, c.rightId, c.blockType, c.blockKey)).distinct.size,
      touching.size
    )
    val selected =
      p.seq(Streams.SelectedWorks).map(r => Contracts.read[WorkRecord](r._2).toOption.get)
    assertEquals(
      selected.map(_.workId).distinct.size,
      selected.size,
      "one selected row per work id"
    )
  }

  test(
    "a mention id repeated inside one source for one work (the same work key listed twice with different authors) keeps one winner's mentions"
  ) {
    val a = article("a/b/1", "T", Seq("Ann Lee", "Bo Kim", "Cy Roe"))
    val b = article("a/b/1", "T", Seq("Zed Zhu"))
    val run = runDblp(utf8(dblpFile(a, b)))
    val ms = run.seq(Streams.Mentions)
    assertEquals(ms.map(_._1).distinct.size, ms.size, "duplicate mention ids in one source")
    assertEquals(run.counter("CONFLICT"), 1L)
  }

  // ---- degenerate inputs ----------------------------------------------------------------------

  test(
    "empty file, header-only file and all-rejected file: the pipeline completes with _SUCCESS and explicit counts"
  ) {
    List(
      "empty" -> Array.emptyByteArray,
      "header" -> utf8("""<?xml version="1.0" encoding="UTF-8"?>""" + "\n<dblp>\n</dblp>\n"),
      "all-rejected" -> utf8(
        dblpFile(
          """<article><title>no key</title></article>""",
          """<article key="a/b/1"><author>X</author></article>"""
        )
      )
    ).foreach { (label, bytes) =>
      val f = write(tmp("adv-degenerate"), "dblp.xml", bytes)
      val r = runPipeline(Map("dblp" -> f.toString), reducers = 3)
      assert(r.isRight, s"$label: ${r.left.getOrElse("")}")
      val p = r.toOption.get
      assert(java.nio.file.Files.exists(p.dir.resolve("_SUCCESS")), label)
      assertEquals(p.seq(Streams.Works), Vector.empty, label)
      if (label == "all-rejected") assertEquals(p.lines(Streams.Rejects).size, 2)
    }
  }

  test(
    "a missing DBLP input file is a Left with no _SUCCESS; a directory input is read as its files, an empty directory is a complete empty run"
  ) {
    val out = tmp("adv-missing")
    val missing =
      runPipeline(Map("dblp" -> out.resolve("nope.xml").toString), out = Some(out.resolve("o1")))
    assert(missing.isLeft, s"a missing input file produced a run: ${missing.map(_.dir)}")
    // a directory input is read as its files (Hadoop semantics): the run holds exactly that file's
    // work, and an EMPTY directory is a complete run with no works, not a partial one
    val dir = tmp("adv-dir-input")
    write(dir, "dblp.xml", utf8(dblpFile(article("a/b/1", "T", Seq("Ann Lee")))))
    val asDir = runPipeline(Map("dblp" -> dir.toString), out = Some(out.resolve("o2")))
    assert(asDir.isRight, s"$asDir")
    assertEquals(asDir.toOption.get.seq(Streams.Works).size, 1)
    val empty = tmp("adv-empty-dir")
    val asEmpty = runPipeline(Map("dblp" -> empty.toString), out = Some(out.resolve("o3")))
    assert(asEmpty.isRight, s"$asEmpty")
    assertEquals(asEmpty.toOption.get.seq(Streams.Works), Vector.empty)
    assert(
      !java.nio.file.Files.exists(out.resolve("o1").resolve("_SUCCESS")),
      "partial _SUCCESS for a missing input"
    )
  }
}
