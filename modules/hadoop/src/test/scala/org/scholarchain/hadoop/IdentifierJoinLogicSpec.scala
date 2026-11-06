package org.scholarchain.hadoop

import org.scholarchain.core.*

class IdentifierJoinLogicSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def work(
      i: Int,
      doi: Option[String],
      arxiv: Option[String] = None,
      source: SourceType = SourceType.DBLP,
      authors: Vector[MentionIn] = Vector(MentionIn("Wei Zhang"))
  ): WorkRecord = {
    val in =
      WorkIn(s"rec-$i", "dblp", s"Title $i of the work", Some(2020), None, doi, arxiv, authors)
    val o = WorkAssembler.assemble(TestSupport.ctx(source), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work ${o.rejects}"))
    Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
  }

  /** Map output -> shuffle -> reduce, as the job does it. */
  private def join(os: Seq[Outcome], cap: Int = 1000): Outcome =
    os.flatMap(_.emissions)
      .groupBy(e => Streams.shuffleKey(e.stream, e.key))
      .toVector
      .sortBy(_._1)
      .map((k, es) =>
        IdentifierJoinLogic.reduce(k, es.map(_.value).sorted.iterator, TestSupport.TestRunId, cap)
      )
      .foldLeft(Outcome.empty)(_ ++ _)

  private def links(o: Outcome): Vector[ujson.Value] =
    o.emissions.filter(_.stream == Streams.IdentifierLinks).map(e => ujson.read(e.value))

  private def conflicts(o: Outcome): Vector[ujson.Value] =
    o.emissions.filter(_.stream == Streams.Conflicts).map(e => ujson.read(e.value))

  test("map side: a work emits its DOI, arXiv and source keys plus a bookkeeping row") {
    val w = work(1, Some("10.1000/abc"), Some("2101.00001"))
    val o = IdentifierJoinLogic.fromWork(w)
    val idKeys = o.emissions.filter(_.stream == "id").map(_.key).toSet
    assertEquals(idKeys, Set("doi:10.1000/abc", "arxiv:2101.00001"))
    assertEquals(o.emissions.count(_.stream == "work"), 1)
    assert(o.emissions.forall(e => ujson.read(e.value)("t").str == "work"))
  }

  test("the same DOI from two sources is one link of two members, no conflict") {
    val a = work(1, Some("10.1000/same"), source = SourceType.DBLP)
    val b = work(2, Some("10.1000/same"), source = SourceType.CROSSREF)
    val o = join(Seq(IdentifierJoinLogic.fromWork(a), IdentifierJoinLogic.fromWork(b)))
    val l = links(o).filter(_("scheme").str == "doi")
    assertEquals(l.size, 1)
    assertEquals(l.head("key").str, "doi:10.1000/same")
    assertEquals(l.head("memberCount").num, 2.0)
    assertEquals(l.head("members").arr.map(_("source").str).toVector, Vector("crossref", "dblp"))
    assertEquals(l.head("conflict").bool, false)
    assertEquals(l.head("ruleVersion").str, IdentifierJoinLogic.RuleVersion)
    assertEquals(l.head("runId").str, TestSupport.TestRunId)
    assertEquals(o.counts.get(CONFLICT), 0L)
    assertEquals(o.counts.get(IDENTIFIER_LINKS_EMITTED), 1L)
  }

  test("a key with one member is counted, not written") {
    val o = join(Seq(IdentifierJoinLogic.fromWork(work(1, Some("10.1000/alone")))))
    assertEquals(links(o), Vector.empty)
    assertEquals(o.counts.get(IDENTIFIER_KEYS_SINGLETON), 1L)
  }

  test("same key, different works: CONFLICT SAME_KEY_DIFFERENT_ENTITIES, link flagged") {
    val a = work(1, Some("10.1000/one"), Some("2101.00009"))
    val b = work(2, Some("10.1000/two"), Some("2101.00009"))
    val o = join(Seq(IdentifierJoinLogic.fromWork(a), IdentifierJoinLogic.fromWork(b)))
    val cs = conflicts(o)
    assertEquals(cs.size, 1)
    assertEquals(cs.head("kind").str, "SAME_KEY_DIFFERENT_ENTITIES")
    assertEquals(cs.head("id").str, "arxiv:2101.00009")
    assertEquals(cs.head("entityType").str, "work")
    assertEquals(cs.head("entityIds").arr.size, 2)
    assertEquals(o.counts.get(CONFLICT), 1L)
    val l = links(o).find(_("key").str == "arxiv:2101.00009").get
    assertEquals(l("conflict").bool, true)
  }

  test("same work, different ids: CONFLICT SAME_WORK_DIFFERENT_IDS across sources") {
    val a = work(1, Some("10.1000/w"), Some("2101.00001"), SourceType.DBLP)
    val b = work(2, Some("10.1000/w"), Some("2101.00002"), SourceType.CROSSREF)
    assertEquals(a.workId, b.workId)
    val o = join(Seq(IdentifierJoinLogic.fromWork(a), IdentifierJoinLogic.fromWork(b)))
    val c = conflicts(o).filter(_("kind").str == "SAME_WORK_DIFFERENT_IDS")
    assertEquals(c.size, 1)
    assertEquals(
      c.head("schemes")("arxiv").arr.map(_.str).toVector,
      Vector("arxiv:2101.00001", "arxiv:2101.00002")
    )
    assertEquals(c.head("id").str, a.workId)
  }

  test("ORCID on many mentions links them without a conflict; two ORCIDs on one mention conflict") {
    val orcid = "0000-0002-1825-0097"
    val ws = Vector(
      work(
        1,
        Some("10.1000/p1"),
        authors = Vector(MentionIn("Josiah Carberry", orcidRaw = Some(orcid)))
      ),
      work(2, Some("10.1000/p2"), authors = Vector(MentionIn("J Carberry", orcidRaw = Some(orcid))))
    )
    val o = join(ws.map(IdentifierJoinLogic.fromWork))
    val l = links(o).filter(_("key").str == s"orcid:$orcid")
    assertEquals(l.size, 1)
    assertEquals(l.head("memberCount").num, 2.0)
    assertEquals(l.head("members").arr.map(_("type").str).toSet, Set("mention"))
    assertEquals(o.counts.get(CONFLICT), 0L)
    // the same mention (same work id and ordinal) read from two sources with different ORCIDs
    val x = work(
      3,
      Some("10.1000/m"),
      source = SourceType.DBLP,
      authors = Vector(MentionIn("A B", orcidRaw = Some("0000-0002-1825-0097")))
    )
    val y = work(
      4,
      Some("10.1000/m"),
      source = SourceType.CROSSREF,
      authors = Vector(MentionIn("A B", orcidRaw = Some("0000-0001-5109-3700")))
    )
    assertEquals(x.authors.head.mentionId, y.authors.head.mentionId)
    val o2 = join(Seq(x, y).map(IdentifierJoinLogic.fromWork))
    assertEquals(conflicts(o2).map(_("kind").str), Vector("SAME_MENTION_DIFFERENT_IDS"))
  }

  test("a mention and an author-enrichment record meet on the OpenAlex author key") {
    val w = work(
      1,
      Some("10.1000/oa"),
      source = SourceType.OPENALEX,
      authors = Vector(MentionIn("Walden Rhines", externalIds = Map("openalex" -> "A5110371381")))
    )
    val e = AuthorEnrichment(
      SourceType.OPENALEX,
      "A5110371381",
      "Walden C. Rhines",
      provenance = Provenance(
        SchemaVersions.AuthorEnrichment.current,
        SourceType.OPENALEX,
        "v",
        "A5110371381",
        "/in",
        "r/1",
        TestSupport.TestRunId
      )
    )
    val o = join(Seq(IdentifierJoinLogic.fromWork(w), IdentifierJoinLogic.fromEnrichment(e)))
    val l = links(o).filter(_("key").str == "openalex:A5110371381")
    assertEquals(l.size, 1)
    assertEquals(
      l.head("members").arr.map(_("type").str).toSet,
      Set("mention", "author-enrichment")
    )
    assertEquals(o.counts.get(CONFLICT), 0L)
  }

  test("institutions: ROR and OpenAlex keys; one ROR under two institution ids is a conflict") {
    def inst(id: String, ext: Map[String, String]) = Institution(
      id,
      "Some University",
      "some university",
      None,
      ext,
      Provenance(
        SchemaVersions.Institution.current,
        SourceType.OPENALEX,
        "v",
        id,
        "/in",
        "r/1",
        TestSupport.TestRunId
      )
    )
    val a = inst("ror:03szxk541", Map("ror" -> "03szxk541", "openalex" -> "I4387154424"))
    val b = inst("openalex:I4387154424", Map("openalex" -> "I4387154424"))
    assertEquals(
      IdentifierJoinLogic.institutionKeys(a),
      Vector("openalex:I4387154424", "ror:03szxk541")
    )
    val o =
      join(Seq(IdentifierJoinLogic.fromInstitution(a), IdentifierJoinLogic.fromInstitution(b)))
    val cs = conflicts(o)
    assertEquals(cs.size, 1)
    assertEquals(cs.head("id").str, "openalex:I4387154424")
    assertEquals(cs.head("entityType").str, "institution")
    assertEquals(o.counts.get(IDENTIFIER_KEYS_SINGLETON), 1L) // ror:03szxk541 has one member
  }

  test(
    "identical repeated rows are duplicates; members beyond the cap are truncated, smallest kept"
  ) {
    val w = work(1, Some("10.1000/dup"))
    val a = IdentifierJoinLogic.fromWork(w)
    val o = join(
      Seq(
        a,
        a,
        IdentifierJoinLogic.fromWork(work(2, Some("10.1000/dup"), source = SourceType.CROSSREF))
      )
    )
    assertEquals(o.counts.get(DUPLICATE), 1L)
    val many = (1 to 10).map(i =>
      IdentifierJoinLogic.fromEnrichment(
        AuthorEnrichment(
          SourceType.ORCID,
          s"id$i",
          s"Name $i",
          orcid = Some("0000-0002-1825-0097"),
          provenance = Provenance(
            SchemaVersions.AuthorEnrichment.current,
            SourceType.ORCID,
            "v",
            s"id$i",
            "/in",
            "r/1",
            TestSupport.TestRunId
          )
        )
      )
    )
    val capped = join(many, cap = 3)
    val l = links(capped).head
    assertEquals(l("memberCount").num, 3.0)
    assertEquals(l("valuesSeen").num, 10.0)
    assertEquals(l("truncated").bool, true)
    assertEquals(
      l("members").arr.map(_("id").str).toVector,
      Vector("orcid:id1", "orcid:id10", "orcid:id2").map(_.replace("orcid:", "orcid:"))
    )
  }

  test("F9: above maxLinkMembers the link, counts and truncation do not depend on arrival order") {
    // 12 different works (different DOIs) share one arXiv key: 12 distinct members of that key
    val ws = (1 to 12).map(i => work(i, Some(s"10.1000/shared$i"), Some("2101.00001")))
    val rows = ws
      .flatMap(w => IdentifierJoinLogic.fromWork(w).emissions)
      .filter(e => e.stream == "id" && e.key == "arxiv:2101.00001")
    assertEquals(rows.size, 12)
    val key = Streams.shuffleKey("id", "arxiv:2101.00001")
    val values = rows.map(_.value) ++ rows.take(3).map(_.value) // 3 repeated rows
    def run(vs: Seq[String]) = {
      val o = IdentifierJoinLogic.reduce(key, vs.iterator, TestSupport.TestRunId, 5)
      (o.emissions.map(e => (e.stream, e.key, e.value)), o.counts.render)
    }
    val forward = run(values)
    assertEquals(run(values.reverse), forward)
    (1 to 5).foreach(s => assertEquals(run(new scala.util.Random(s).shuffle(values)), forward))
    val link = ujson.read(forward._1.find(_._1 == Streams.IdentifierLinks).get._3)
    assertEquals(link("memberCount").num.toInt, 5)
    assertEquals(link("truncated").bool, true)
    assertEquals(link("valuesSeen").num.toInt, values.size)
  }

  test("link output is independent of the order of the map output") {
    val ws = (1 to 6).map(i => work(i, Some(s"10.1000/o${i % 3}"), source = SourceType.DBLP))
    val a = join(ws.map(IdentifierJoinLogic.fromWork))
    val b = join(ws.reverse.map(IdentifierJoinLogic.fromWork))
    assertEquals(
      a.emissions.sortBy(e => (e.stream, e.key, e.value)),
      b.emissions.sortBy(e => (e.stream, e.key, e.value))
    )
    assertEquals(a.counts.render, b.counts.render)
  }
}
