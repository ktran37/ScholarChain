package org.scholarchain.hadoop

import org.scholarchain.core.*

/** Adversarial-but-owned edge cases of the map-side logic (module tests; `test-engineer` adds the
  * cross-module and independent adversarial suite later).
  */
class EdgeCasesSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private lazy val dblp = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
  private val dctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion)

  private def d(xml: String): Outcome = dblp.map(dctx, xml, 100L, xml.length.toLong)
  private def work(o: Outcome): WorkRecord =
    o.emissions
      .find(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity))
      .getOrElse(fail(s"no work emitted: ${o.rejects.map(_.toJson)}"))

  test(
    "DBLP: a DOI with a literal % is not an ID: dblp key fallback, raw DOI kept as evidence, counted"
  ) {
    val o = d(
      """<article key="journals/x/Y1"><author>A B</author><title>T.</title><year>2020</year><ee>https://doi.org/10.1234/a%2525b</ee></article>"""
    )
    val w = work(o)
    assertEquals(w.workId, "dblp:journals/x/Y1")
    assertEquals(w.doi, None)
    assertEquals(o.counts.get(DOI_PERCENT_REJECTED), 1L)
    val ev = o.emissions.filter(_.stream == Streams.IdentifierEvidence)
    assertEquals(ev.size, 1)
    assert(
      ev.head.value.contains("\"kind\":\"DOI_PERCENT_RAW\"") && ev.head.value.contains(
        "10.1234/a%2525b"
      )
    )
  }

  test("DBLP: an invalid ORCID check digit is evidence only, never on the mention") {
    val o = d(
      """<article key="journals/x/Y2"><author orcid="0000-0002-1825-0098">A B</author><author orcid="0000-0002-1825-0097">C D</author><title>T</title></article>"""
    )
    val w = work(o)
    assertEquals(w.authors.map(_.orcid), Vector(None, Some("0000-0002-1825-0097")))
    assertEquals(o.counts.get(ORCID_INVALID), 1L)
    val ev = o.emissions.filter(_.stream == Streams.InvalidOrcid)
    assertEquals(ev.size, 1)
    assertEquals(ev.head.key, w.authors.head.mentionId)
    assert(ev.head.value.contains("0000-0002-1825-0098"))
  }

  test("DBLP: rejects carry a reason and are counted; nothing is dropped silently") {
    val cases = Seq(
      """<article key="a/b/c"><author>A</author></article>""" -> ReasonCode.MissingTitle,
      """<article><title>T</title></article>""" -> ReasonCode.MissingKey,
      """<www key="homepages/x/y"><author>A B</author><title>Home Page</title></www>""" -> ReasonCode.UnsupportedRecordType,
      """<person key="homepages/x/z"><author>A B</author></person>""" -> ReasonCode.UnsupportedRecordType,
      """<article key="dblpnote/x"><title>(error)</title></article>""" -> ReasonCode.DblpNoteStub,
      """<article key="a/b/d"><author> </author><title>T</title></article>""" -> ReasonCode.BlankAuthorName,
      """<article key="a/b/e"><title>x &nosuch; y</title></article>""" -> ReasonCode.UnknownEntity,
      """<article key="a/b/f"><title>unclosed</article>""" -> ReasonCode.XmlMalformed,
      """<!DOCTYPE article SYSTEM "http://127.0.0.1:1/x.dtd"><article key="a/b/g"><title>T</title></article>""" -> ReasonCode.DtdNotAllowed
    )
    cases.foreach { (xml, code) =>
      val o = d(xml)
      assertEquals(o.rejects.map(_.reasonCode), Vector(code), xml)
      assertEquals(o.counts.get(REJECTED), 1L)
      assertEquals(o.counts.get(INPUT_RECORDS), 1L)
      assertEquals(o.counts.get(ACCEPTED), 0L)
      assert(!o.emissions.exists(_.stream == Streams.Works), xml)
      assertEquals(o.rejects.head.runId, TestSupport.TestRunId)
      assertEquals(o.rejects.head.offset, 100L)
    }
    // the key is sniffed for the reject when the record cannot be parsed
    assertEquals(
      d("""<article key="a/b/e"><title>x &nosuch; y</title></article>""").rejects.head.recordKey,
      "a/b/e"
    )
  }

  test(
    "DBLP: year out of range is dropped and counted; arXiv link becomes arxivId; editors are not authors"
  ) {
    val o = d(
      """<proceedings key="conf/x/2020"><editor>Ed One</editor><title>P</title><year>99999</year><ee>https://arxiv.org/abs/2101.00001</ee></proceedings>"""
    )
    val w = work(o)
    assertEquals(w.year, None)
    assertEquals(w.arxivId, Some("2101.00001"))
    assertEquals(w.authors, Vector.empty)
    assertEquals(o.counts.get(YEAR_INVALID), 1L)
    assertEquals(o.counts.get(EDITORS_NOT_AUTHORS), 1L)
  }

  test("DBLP: common names stay separate mentions with their own ids; huge author lists are fine") {
    val authors = (0 until 1500).map(i => s"<author>J. Smith</author>").mkString
    val o = d(s"""<article key="journals/x/Big"><title>Big team</title>$authors</article>""")
    val w = work(o)
    assertEquals(w.authors.size, 1500)
    assertEquals(w.authors.map(_.mentionId).distinct.size, 1500)
    assertEquals(w.authors.map(_.normalizedName).distinct, Vector("j smith"))
  }

  test("DBLP: Unicode names and titles survive; raw name keeps the homonym suffix") {
    val o = d(
      """<article key="journals/x/U"><author>Ren&eacute; M&uuml;ller 0002</author><author>李 小龍</author><title>Caf&eacute; <i>r&#233;sum&eacute;</i> 中</title></article>"""
    )
    val w = work(o)
    assertEquals(w.authors.map(_.rawName), Vector("René Müller 0002", "李 小龍"))
    assertEquals(w.authors.map(_.normalizedName), Vector("rene muller", "李 小龍"))
    assert(w.title.startsWith("Café résumé"))
  }

  // ---- other sources --------------------------------------------------------------------------

  private val oaCtx = TestSupport.ctx(SourceType.OPENALEX)

  private def oaWork(
      extra: String,
      authors: String =
        """[{"author":{"id":"https://openalex.org/A1","display_name":"Ann Lee","orcid":null},"raw_author_name":"Ann Lee","institutions":[%s],"raw_affiliation_strings":["Somewhere"]}]""",
      inst: String = ""
  ): String =
    s"""{"id":"https://openalex.org/W9","title":"A title","publication_year":2020,"doi":"https://doi.org/10.1234/abc"$extra,"authorships":${authors
        .replace("%s", inst)}}"""

  test("OpenAlex: malformed line, missing id and missing title are rejects with reasons") {
    val l = new OpenAlexWorksLogic
    assertEquals(
      l.map(oaCtx, "{not json", 0L).rejects.map(_.reasonCode),
      Vector(ReasonCode.JsonMalformed)
    )
    assertEquals(
      l.map(oaCtx, """{"title":"x"}""", 0L).rejects.map(_.reasonCode),
      Vector(ReasonCode.MissingId)
    )
    assertEquals(
      l.map(oaCtx, """{"id":"https://openalex.org/W1"}""", 0L).rejects.map(_.reasonCode),
      Vector(ReasonCode.MissingTitle)
    )
    assertEquals(
      l.map(oaCtx, """{"id":"https://openalex.org/X1","title":"t"}""", 0L).counts.get(MISSING_KEY),
      1L
    )
  }

  test(
    "OpenAlex: ROR forms (URL, bare, upper-case) normalise; invalid checksum is evidence and OpenAlex id is the fallback"
  ) {
    val l = new OpenAlexWorksLogic
    def inst(ror: String) =
      s"""{"id":"https://openalex.org/I5","display_name":"Inst","ror":${ror},"country_code":"GB"}"""
    def ids(o: Outcome) = o.emissions.filter(_.stream == Streams.Institutions).map(_.key)
    assertEquals(
      ids(l.map(oaCtx, oaWork("", inst = inst("\"https://ror.org/02MHBDP94\"")), 0L)),
      Vector("ror:02mhbdp94")
    )
    assertEquals(
      ids(l.map(oaCtx, oaWork("", inst = inst("\"02mhbdp94\"")), 0L)),
      Vector("ror:02mhbdp94")
    )
    val canonical = l.map(oaCtx, oaWork("", inst = inst("\"ror:02mhbdp94\"")), 0L)
    assertEquals(
      canonical.counts.get(ROR_NORMALIZED),
      0L
    ) // already core form: no raw evidence needed
    val bad = l.map(oaCtx, oaWork("", inst = inst("\"https://ror.org/02mhbdp95\"")), 0L)
    assertEquals(ids(bad), Vector("openalex:I5"))
    assertEquals(bad.counts.get(ROR_INVALID), 1L)
    assert(
      bad.emissions.exists(e =>
        e.stream == Streams.IdentifierEvidence && e.value.contains("ROR_INVALID")
      )
    )
    val none = l.map(oaCtx, oaWork("", inst = inst("null")), 0L)
    assertEquals(ids(none), Vector("openalex:I5"))
  }

  test("OpenAlex: an author with a bad ORCID keeps the mention without it; evidence recorded") {
    val l = new OpenAlexWorksLogic
    val authors =
      """[{"author":{"id":"https://openalex.org/A1","display_name":"Ann Lee","orcid":"https://orcid.org/0000-0002-1825-0098"},"raw_author_name":"Ann Lee"}]"""
    val o = l.map(oaCtx, oaWork("", authors), 0L)
    val w = o.emissions
      .find(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).toOption.get)
      .get
    assertEquals(w.authors.head.orcid, None)
    assertEquals(w.authors.head.externalIds, Map("openalex" -> "A1"))
    assertEquals(o.counts.get(ORCID_INVALID), 1L)
  }

  test("OpenAlex: DOI with % falls back to the openalex id; abstractTextRef is never invented") {
    val l = new OpenAlexWorksLogic
    val o = l.map(oaCtx, oaWork("").replace("10.1234/abc", "10.1234/a%2525b"), 0L)
    val w = work(o)
    assertEquals(w.workId, "openalex:W9")
    assertEquals(w.abstractTextRef, None)
    assertEquals(o.counts.get(DOI_PERCENT_REJECTED), 1L)
  }

  test(
    "Crossref: DOI with % falls back to a crossref work id; no author is a work with an empty team"
  ) {
    val l = new CrossrefWorksLogic
    val c = TestSupport.ctx(SourceType.CROSSREF)
    val o =
      l.map(c, """{"DOI":"10.1234/a%2525b","title":["T"],"issued":{"date-parts":[[2019,5]]}}""", 0L)
    val w = work(o)
    assertEquals(w.workId, "crossref:10.1234/a%252525b") // '%' is percent-encoded once: %25
    assertEquals(w.year, Some(2019))
    assertEquals(w.authors, Vector.empty)
    assertEquals(l.map(c, "[]", 0L).rejects.map(_.reasonCode), Vector(ReasonCode.MissingId))
  }

  test("Crossref and OpenAlex: an edge NUL or US in a DOI is DOI_INVALID, not silently trimmed") {
    val cr = new CrossrefWorksLogic
    val c = TestSupport.ctx(SourceType.CROSSREF)
    val oa = new OpenAlexWorksLogic
    // JSON escapes, so the parsed DOI string carries the control char
    List("10.1234/abc\\u0000", "\\u001f10.1234/abc", "10.1234/abc\\u001f").foreach { d =>
      val o = cr.map(c, s"""{"DOI":"$d","title":["T"]}""", 0L)
      assertEquals(work(o).doi, None, d)
      assertEquals(o.counts.get(DOI_INVALID), 1L, d)
      assertEquals(o.emissions.count(_.stream == Streams.IdentifierEvidence), 1, d)
      val p = oa.map(oaCtx, oaWork("").replace("https://doi.org/10.1234/abc", d), 0L)
      assertEquals(p.counts.get(DOI_INVALID), 1L, d)
      assertEquals(work(p).doi, None, d)
    }
    // interior NUL is still rejected
    val interior = cr.map(c, """{"DOI":"10.1234/ab\u0000cd","title":["T"]}""", 0L)
    assertEquals(interior.counts.get(DOI_INVALID), 1L)
    // an ASCII-padded DOI is accepted
    val padded = cr.map(c, """{"DOI":" 10.1234/abc\t\n","title":["T"]}""", 0L)
    assertEquals(work(padded).doi, Some("10.1234/abc"))
    assertEquals(padded.counts.get(DOI_INVALID), 0L)
    val oaPadded =
      oa.map(oaCtx, oaWork("").replace("https://doi.org/10.1234/abc", " 10.1234/abc "), 0L)
    assertEquals(work(oaPadded).doi, Some("10.1234/abc"))
    // a DOI of only ASCII whitespace is still a missing key
    val blank = cr.map(c, """{"DOI":" \t ","title":["T"]}""", 0L)
    assertEquals(blank.rejects.map(_.reasonCode), Vector(ReasonCode.MissingId))
  }

  test("ORCID XML: external DTD refused, no iD rejected, invalid owner iD kept as evidence") {
    val l = new OrcidXmlLogic
    val c = TestSupport.ctx(SourceType.ORCID)
    val evil = """<?xml version="1.0"?><!DOCTYPE r SYSTEM "http://127.0.0.1:1/x.dtd"><record/>"""
    assertEquals(l.map(c, evil, 1L).rejects.map(_.reasonCode), Vector(ReasonCode.DtdNotAllowed))
    assertEquals(l.map(c, "<record/>", 1L).rejects.map(_.reasonCode), Vector(ReasonCode.MissingId))
    val rec =
      """<record:record xmlns:record="r" xmlns:common="c" xmlns:work="w" xmlns:activities="a" xmlns:person="p" xmlns:pd="d">
        |<common:orcid-identifier><common:path>0000-0002-1825-0098</common:path></common:orcid-identifier>
        |<person:person><person:name><pd:given-names>Ann</pd:given-names><pd:family-name>Lee</pd:family-name></person:name></person:person>
        |<activities:activities-summary><activities:works><activities:group>
        |<work:work-summary put-code="5"><work:title><common:title>Some work</common:title></work:title></work:work-summary>
        |</activities:group></activities:works></activities:activities-summary></record:record>""".stripMargin
    val o = l.map(c, rec, 1L)
    assertEquals(work(o).authors.head.orcid, None)
    assertEquals(o.counts.get(ORCID_INVALID), 1L)
    assertEquals(o.emissions.count(_.stream == Streams.InvalidOrcid), 1)
  }
}
