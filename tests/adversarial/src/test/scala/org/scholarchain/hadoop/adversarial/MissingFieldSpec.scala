package org.scholarchain.hadoop.adversarial

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 3: missing, empty, null and wrong-typed fields and malformed identifiers, through the
  * real DBLP map logic and the OpenAlex / Crossref normalisers. Invariant for every input: the
  * record is counted once (INPUT_RECORDS), and it is either an accepted work that reads back
  * through `Contracts.read` or an explicit reject; nothing is dropped silently and nothing throws.
  */
class MissingFieldSpec extends AdvSuite {
  import Kit.*
  import ScholarChainCounters.*

  private val oaWorks = new OpenAlexWorksLogic
  private val oaAuthors = new OpenAlexAuthorsLogic
  private val crossref = new CrossrefWorksLogic

  private def oa(line: String): Outcome =
    oaWorks.map(ctx(SourceType.OPENALEX), line, 0L)
  private def cr(line: String): Outcome =
    crossref.map(ctx(SourceType.CROSSREF), line, 0L)

  /** Invariants shared by every input. */
  private def invariants(o: Outcome, label: String): Unit = {
    assertEquals(o.counts.get(INPUT_RECORDS), 1L, label)
    val accepted = works(o)
    assert(accepted.size <= 1, label)
    assert(accepted.nonEmpty || o.rejects.nonEmpty, s"silently dropped: $label")
    assertEquals(o.counts.get(REJECTED), o.rejects.size.toLong, label)
    accepted.foreach { e =>
      val w = Contracts.read[WorkRecord](e.value).fold(v => fail(s"$label: ${v}"), identity)
      assertEquals(w.workId, e.key, label)
    }
    o.rejects.foreach { r =>
      assert(r.reasonCode.nonEmpty, label)
      assertEquals(ujson.read(r.toJson)("reasonCode").str, r.reasonCode)
    }
  }

  private def code(o: Outcome): Vector[String] = o.rejects.map(_.reasonCode)

  // ---- DBLP -------------------------------------------------------------------------------------

  test("DBLP: no key, empty key, whitespace key -> MISSING_KEY") {
    List(
      """<article><title>T</title></article>""",
      """<article key=""><title>T</title></article>""",
      """<article key="   "><title>T</title></article>"""
    ).foreach { f =>
      val o = mapDblp(f)
      invariants(o, f)
      assertEquals(code(o), Vector(ReasonCode.MissingKey), f)
      assertEquals(o.counts.get(MISSING_KEY), 1L)
    }
  }

  test("DBLP: no title, empty title, no <title> element -> MISSING_TITLE") {
    List(
      """<article key="a/b/1"><author>Ann Lee</author></article>""",
      """<article key="a/b/1"><title></title></article>""",
      """<article key="a/b/1"><title/></article>"""
    ).foreach { f =>
      val o = mapDblp(f)
      invariants(o, f)
      assertEquals(code(o), Vector(ReasonCode.MissingTitle), f)
    }
  }

  test("DBLP: no author and no year are accepted (zero authors, year absent)") {
    val o = mapDblp("""<article key="a/b/1"><title>T</title></article>""")
    invariants(o, "no author")
    val w = Contracts.read[WorkRecord](works(o).head.value).toOption.get
    assertEquals(w.authors, Vector.empty)
    assertEquals(w.year, None)
    // no <journal>/<booktitle>: no venue is invented from the key (it would dangle, no Venue row)
    assertEquals(w.venueId, None)
  }

  test(
    "DBLP: an empty, self-closing or blank <author> rejects the WHOLE work BLANK_AUTHOR_NAME (documented policy)"
  ) {
    List("<author></author>", "<author/>", "<author>   </author>", "<author orcid=\"x\"/>")
      .foreach { a =>
        val f = s"""<article key="a/b/1"><author>Ann Lee</author>$a<title>T</title></article>"""
        val o = mapDblp(f)
        invariants(o, f)
        assertEquals(code(o), Vector(ReasonCode.BlankAuthorName), f)
        assertEquals(works(o), Vector.empty)
      }
  }

  test(
    "DBLP: year forms: ' 2020 ' accepted, out-of-range counted YEAR_INVALID and dropped to None"
  ) {
    def year(y: String): (Option[Int], Outcome) = {
      val o = mapDblp(s"""<article key="a/b/1"><title>T</title><year>$y</year></article>""")
      invariants(o, y)
      (Contracts.read[WorkRecord](works(o).head.value).toOption.get.year, o)
    }
    assertEquals(year(" 2020 ")._1, Some(2020))
    assertEquals(year("999")._1, None)
    assertEquals(year("999")._2.counts.get(YEAR_INVALID), 1L)
    assertEquals(year("10000")._1, None)
    assertEquals(year("10000")._2.counts.get(YEAR_INVALID), 1L)
    assertEquals(year("-5")._1, None)
    assertEquals(year("")._1, None)
    assertEquals(year("99999999999999")._1, None)
  }

  test(
    "DBLP: an unparseable year ('abc', '20x0', '2020a') is counted YEAR_INVALID and the work is emitted without a year"
  ) {
    List("abc", "20x0", "2020a").foreach { y =>
      val o = mapDblp(s"""<article key="a/b/1"><title>T</title><year>$y</year></article>""")
      assertEquals(o.counts.get(YEAR_INVALID), 1L, s"year '$y' disappeared without a counter")
      assertEquals(o.rejects, Vector.empty, y)
      assertEquals(works(o).size, 1, y)
      assertEquals(Contracts.read[WorkRecord](works(o).head.value).toOption.get.year, None, y)
    }
  }

  test(
    "DBLP: a 5000-character key is rejected BAD_ID, a 150-character key is accepted, nothing throws"
  ) {
    val big = mapDblp(s"""<article key="a/b/${"k" * 5000}"><title>T</title></article>""")
    invariants(big, "big key")
    assertEquals(code(big), Vector(ReasonCode.BadId))
    val ok = mapDblp(s"""<article key="a/b/${"k" * 150}"><title>T</title></article>""")
    invariants(ok, "150 key")
    assertEquals(works(ok).size, 1)
  }

  test("DBLP: author orcid attribute: invalid check digit never trusted; valid one canonicalised") {
    val f = (o: String) =>
      s"""<article key="a/b/1"><author orcid="$o">Ann Lee</author><title>T</title></article>"""
    def mention(o: String): (AuthorMention, Outcome) = {
      val out = mapDblp(f(o))
      invariants(out, o)
      (Contracts.read[WorkRecord](works(out).head.value).toOption.get.authors.head, out)
    }
    assertEquals(mention("0000-0002-1825-0097")._1.orcid, Some("0000-0002-1825-0097"))
    assertEquals(
      mention("https://orcid.org/0000-0002-1694-233x")._1.orcid,
      Some("0000-0002-1694-233X")
    )
    val (bad, out) = mention("0000-0002-1825-0098") // wrong check digit
    assertEquals(bad.orcid, None)
    assertEquals(out.counts.get(ORCID_INVALID), 1L)
    assertEquals(out.emissions.count(_.stream == Streams.InvalidOrcid), 1)
    assertEquals(mention("")._1.orcid, None)
    assertEquals(mention("")._2.counts.get(ORCID_INVALID), 0L)
  }

  test(
    "DBLP: DOI forms in <ee>: literal % and malformed DOIs fall back to the dblp id and leave evidence"
  ) {
    def work(ee: String): (WorkRecord, Outcome) = {
      val o = mapDblp(s"""<article key="a/b/1"><title>T</title><ee>$ee</ee></article>""")
      invariants(o, ee)
      (Contracts.read[WorkRecord](works(o).head.value).toOption.get, o)
    }
    val (ok, _) = work("https://doi.org/10.1234/ABC")
    assertEquals((ok.doi, ok.workId), (Some("10.1234/abc"), "doi:10.1234/abc"))
    val (pct, pctOut) = work("https://doi.org/10.1234/abc%")
    assertEquals((pct.doi, pct.workId), (None, "dblp:a/b/1"))
    assertEquals(pctOut.counts.get(DOI_PERCENT_REJECTED), 1L)
    assertEquals(pctOut.emissions.count(_.stream == Streams.IdentifierEvidence), 1)
    val (pct2, _) = work("https://doi.org/10.1234/a%25b")
    assertEquals(pct2.doi, None)
    val (enc, _) = work("https://doi.org/10.1234/a%2Fb")
    assertEquals(enc.doi, Some("10.1234/a/b"))
    val (short, shortOut) = work("https://doi.org/10.12/short")
    assertEquals(short.doi, None)
    assertEquals(shortOut.counts.get(DOI_INVALID), 1L)
    val (blank, _) = work("https://doi.org/")
    assertEquals(blank.doi, None)
  }

  // ---- DOI / ORCID / ROR identifier forms --------------------------------------------------------

  test("Doi.canonical / DoiResult: table of valid, invalid and percent forms") {
    val ok = Vector(
      "10.1234/ABC" -> "10.1234/abc",
      "  https://doi.org/10.1234/ABC  " -> "10.1234/abc",
      "HTTP://DX.DOI.ORG/10.1234/Abc" -> "10.1234/abc",
      "DOI:10.1234/abc" -> "10.1234/abc",
      "10.1234/abc%2Fdef" -> "10.1234/abc/def",
      "10.123456789/x" -> "10.123456789/x"
    )
    ok.foreach((raw, want) => assertEquals(DoiResult.of(raw), DoiResult.Ok(want), raw))
    List("10.1234/abc%", "10.1234/abc%25", "10.1234/%zz", "10.1234/100%").foreach { raw =>
      assertEquals(DoiResult.of(raw), DoiResult.PercentRejected(raw), raw)
    }
    List(
      "",
      "   ",
      "doi:",
      "10.1/x",
      "10.1234567890/x",
      "10.1234/",
      "10.1234/a b",
      "doi:doi:10.1234/x",
      "11.1234/x",
      "https://doi.org/doi:10.1234/x",
      "10.1234/x\ny"
    ).foreach { raw =>
      assert(DoiResult.of(raw).isInstanceOf[DoiResult.Invalid], raw)
    }
    assert(DoiResult.of(null).isInstanceOf[DoiResult.Invalid])
    ok.foreach((_, c) => assertEquals(Doi.canonical(c), Right(c))) // idempotent
  }

  test("ORCID classification: check digit, case, URL and look-alike forms") {
    val valid = Vector(
      "0000-0002-1825-0097" -> "0000-0002-1825-0097",
      " 0000-0002-1825-0097 " -> "0000-0002-1825-0097",
      "https://orcid.org/0000-0002-1825-0097" -> "0000-0002-1825-0097",
      "http://orcid.org/0000-0002-1825-0097" -> "0000-0002-1825-0097",
      "0000-0002-1694-233x" -> "0000-0002-1694-233X"
    )
    valid.foreach((raw, c) => assertEquals(Orcid.classify(Some(raw)), OrcidStatus.Valid(c), raw))
    List(
      "0000-0002-1825-0098",
      "0000-0002-1825-0090",
      "0000000218250097",
      "0000-0002-1825-009",
      "0000-0002-1825-00977",
      "ORCID 0000-0002-1825-0097",
      "https://orcid.org/0000-0002-1825-0097/",
      "0000-0002-1825-0097\u200B",
      "\u0660\u0660\u0660\u0660-\u0660\u0660\u0660\u0662-\u0661\u0668\u0662\u0665-\u0660\u0660\u0669\u0667",
      "0000-0002-1825-009X",
      "https://orcid.org.evil.com/0000-0002-1825-0097"
    ).foreach { raw =>
      assertEquals(Orcid.classify(Some(raw)), OrcidStatus.Invalid(raw.trim), raw)
    }
    List(None, Some(""), Some("   ")).foreach(r =>
      assertEquals(Orcid.classify(r), OrcidStatus.Absent)
    )
  }

  test(
    "ROR normalisation: URL, bare, upper-case, ror: prefix accepted; bad checksum and malformed refused"
  ) {
    val good = "000063q30" // taken from the committed OpenAlex author sample
    val want = Right("ror:" + good)
    List(
      s"https://ror.org/$good",
      s"http://ror.org/$good",
      s"ror.org/$good",
      good,
      s"ror:$good",
      good.toUpperCase,
      s"HTTPS://ROR.ORG/${good.toUpperCase}",
      s"  $good  ",
      s"ROR:$good"
    ).foreach(raw => assertEquals(Ror.normalize(raw), want, raw))
    List(
      good.dropRight(1) + "1",
      good.dropRight(1) + "9",
      good.dropRight(1),
      good + "0",
      s"https://ror.org/$good/",
      "https://ror.org/",
      "",
      "   ",
      s"https://evil.example/ror.org/$good",
      s"ror:ror:$good",
      s"https://ror.org/$good?x=1",
      s"${good}\u200B",
      good.replace('q', 'Q').replace('0', '\uFF10')
    ).foreach(raw => assert(Ror.normalize(raw).isLeft, s"accepted '$raw'"))
    assert(Ror.normalize(null).isLeft)
    assert(Ror.isCanonical("ror:" + good))
    assert(!Ror.isCanonical("ror:" + good.toUpperCase))
    assert(!Ror.isCanonical(null))
  }

  // ---- OpenAlex works --------------------------------------------------------------------------

  private val OaRejects: Vector[(String, String)] = Vector(
    "" -> ReasonCode.JsonMalformed,
    "   " -> ReasonCode.JsonMalformed,
    "{" -> ReasonCode.JsonMalformed,
    """{"id":"W1","title":"T"""" -> ReasonCode.JsonMalformed, // truncated
    """{"id":"W1","title":"T","publication_year":NaN}""" -> ReasonCode.JsonMalformed,
    """{"id":"W1",}""" -> ReasonCode.JsonMalformed,
    "null" -> ReasonCode.MissingId,
    "[]" -> ReasonCode.MissingId,
    "123" -> ReasonCode.MissingId,
    "\"W1\"" -> ReasonCode.MissingId,
    "{}" -> ReasonCode.MissingId,
    """{"id":null,"title":"T"}""" -> ReasonCode.MissingId,
    """{"id":1,"title":"T"}""" -> ReasonCode.MissingId,
    """{"id":"W","title":"T"}""" -> ReasonCode.MissingId,
    """{"id":"W1234567890123456","title":"T"}""" -> ReasonCode.MissingId, // 16 digits
    """{"id":"https://evil.example/W1","title":"T"}""" -> ReasonCode.MissingId,
    """{"id":"W1"}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":null}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":""}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":"   "}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":123}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":["T"]}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":{"a":1}}""" -> ReasonCode.MissingTitle,
    """{"id":"W1","title":"T","authorships":[{}]}""" -> ReasonCode.BlankAuthorName,
    """{"id":"W1","title":"T","authorships":[{"author":null}]}""" -> ReasonCode.BlankAuthorName,
    """{"id":"W1","title":"T","authorships":[{"author":{"display_name":""}}]}""" -> ReasonCode.BlankAuthorName,
    """{"id":"W1","title":"T","authorships":[{"author":{"display_name":123}}]}""" -> ReasonCode.BlankAuthorName,
    """{"id":"W1","title":"T","authorships":[null]}""" -> ReasonCode.BlankAuthorName,
    """{"id":"W1","title":"T","authorships":[1,"x"]}""" -> ReasonCode.BlankAuthorName
  )

  OaRejects.zipWithIndex.foreach { case ((line, want), i) =>
    test(s"OpenAlex work #$i rejected $want: ${line.take(60)}") {
      val o = oa(line)
      invariants(o, line)
      assertEquals(code(o).head, want, line)
      assertEquals(works(o), Vector.empty)
    }
  }

  private val OaAccepts: Vector[String] = Vector(
    """{"id":"W1","title":"T"}""",
    """{"id":"https://openalex.org/W2","display_name":"Display title"}""",
    """{"id":"W3","title":"T","publication_year":"2020"}""",
    """{"id":"W4","title":"T","publication_year":2020.5}""",
    """{"id":"W5","title":"T","publication_year":99999}""",
    """{"id":"W6","title":"T","publication_year":-1}""",
    """{"id":"W7","title":"T","publication_year":1e30}""",
    """{"id":"W8","title":"T","authorships":"x"}""",
    """{"id":"W9","title":"T","authorships":{}}""",
    """{"id":"W10","title":"T","authorships":[]}""",
    """{"id":"W11","title":"T","doi":123}""",
    """{"id":"W12","title":"T","doi":""}""",
    """{"id":"W13","title":"T","doi":"10.1234/%zz"}""",
    """{"id":"W14","title":"T","doi":"https://doi.org/10.1234/ABC"}""",
    """{"id":"W15","title":"T","ids":{"doi":"10.1234/abc"}}""",
    """{"id":"W16","title":"T","primary_location":[]}""",
    """{"id":"W17","title":"T","primary_location":{"source":null}}""",
    """{"id":"W18","title":"T","primary_location":{"source":{"id":5,"display_name":[]}}}""",
    """{"id":"W19","title":"T","topics":[null,1,"x",{},{"id":"https://openalex.org/T1"}]}""",
    """{"id":"W20","title":"T","topics":"nope"}""",
    """{"id":"W21","title":"T","authorships":[{"author":{"display_name":"Ann Lee","orcid":"bad","id":"A0"}}]}""",
    """{"id":"W22","title":"T","authorships":[{"raw_author_name":"Ann Lee","institutions":[null,1,{}]}]}""",
    """{"id":"W23","title":"T","authorships":[{"raw_author_name":"Ann Lee","raw_affiliation_strings":[1,null,"X"]}]}""",
    s"""{"id":"W24","title":"${"T" * 100000}"}"""
  )

  OaAccepts.zipWithIndex.foreach { case (line, i) =>
    test(s"OpenAlex work accept #$i: ${line.take(70)}") {
      val o = oa(line)
      invariants(o, line)
      assertEquals(works(o).size, 1, o.rejects.toString)
      val w = Contracts.read[WorkRecord](works(o).head.value).toOption.get
      if (i == 4) assertEquals((w.year, o.counts.get(YEAR_INVALID)), (None, 1L)) // 99999
      if (Set(2, 3, 5, 6).contains(i)) assertEquals(w.year, None)
      if (i == 12) assertEquals((w.doi, w.workId), (None, "openalex:W13"))
      if (i == 11) assertEquals(w.workId, "openalex:W12")
      if (i == 13) assertEquals((w.doi, w.workId), (Some("10.1234/abc"), "doi:10.1234/abc"))
      if (i == 20) assertEquals(w.authors.head.orcid, None)
    }
  }

  test(
    "OpenAlex: the DOI in ids.doi is used when the top-level doi is absent (and the work id follows the DOI)"
  ) {
    val w = Contracts
      .read[WorkRecord](
        works(oa("""{"id":"W15","title":"T","ids":{"doi":"10.1234/abc"}}""")).head.value
      )
      .toOption
      .get
    assertEquals(w.workId, "doi:10.1234/abc")
  }

  test(
    "OpenAlex: 200000 nested '[' on one line is a reject or a MISSING_ID, never a thrown error"
  ) {
    val deep = "[" * 200000 + "]" * 200000
    val o = oa(deep)
    invariants(o, "deep array")
    val deepObj = "{\"a\":" * 100000 + "1" + "}" * 100000
    invariants(oa(deepObj), "deep object")
  }

  // ---- OpenAlex authors --------------------------------------------------------------------------

  test(
    "OpenAlex authors: missing/invalid id, wrong types and bad ORCID/ROR are counted or rejected, never thrown"
  ) {
    def run(line: String): Outcome = oaAuthors.map(ctx(SourceType.OPENALEX), line, 0L)
    List(
      "",
      "{",
      "null",
      "[]",
      "{}",
      """{"id":"A"}""",
      """{"id":"W1"}""",
      """{"id":"A1","orcid":"x"}""",
      """{"id":"A1","display_name":5}""",
      """{"id":"A1","works_count":-1,"cited_by_count":"5"}""",
      """{"id":"A1","works_count":1.5}""",
      """{"id":"A1","works_count":1e30}""",
      """{"id":"A1","affiliations":"x","last_known_institutions":[null,1,{"ror":5}]}""",
      """{"id":"A1","affiliations":[{"institution":{"ror":"https://ror.org/000063q31"}}]}""",
      """{"id":"A1","topics":[null,{}],"summary_stats":"x"}"""
    ).foreach { line =>
      val o = run(line)
      assertEquals(o.counts.get(INPUT_RECORDS), 1L, line)
      o.rejects.foreach(r => assert(r.reasonCode.nonEmpty))
      o.emissions.foreach { e =>
        // every emitted core record must read back (validated before emission)
        e.stream match {
          case Streams.Enrichment => assert(Contracts.read[AuthorEnrichment](e.value).isRight, line)
          case Streams.Institutions => assert(Contracts.read[Institution](e.value).isRight, line)
          case Streams.Topics       => assert(Contracts.read[Topic](e.value).isRight, line)
          case _                    => ()
        }
      }
    }
    assertEquals(code(run("""{"id":"A"}""")), Vector(ReasonCode.MissingId))
    val bad = run("""{"id":"A1","display_name":"Ann Lee","orcid":"0000-0002-1825-0098"}""")
    assertEquals(bad.counts.get(ORCID_INVALID), 1L)
    assertEquals(bad.emissions.count(_.stream == Streams.InvalidOrcid), 1)
    bad.emissions.filter(_.stream == Streams.Enrichment).foreach { e =>
      assertEquals(Contracts.read[AuthorEnrichment](e.value).toOption.get.orcid, None)
    }
  }

  // ---- Crossref -------------------------------------------------------------------------------------

  test("Crossref: missing / null / numeric / blank DOI -> MISSING_ID") {
    List(
      """{}""",
      """{"DOI":null}""",
      """{"DOI":5}""",
      """{"DOI":""}""",
      """{"DOI":"   "}""",
      "[]",
      "null",
      ""
    ).foreach { l =>
      val o = cr(l)
      invariants(o, l)
      assert(Set(ReasonCode.MissingId, ReasonCode.JsonMalformed).contains(code(o).head), l)
    }
  }

  test("Crossref: DOI forms -> doi: work id when valid, crossref: work id plus evidence when not") {
    final case class Case(doi: String, want: Option[String], counter: Option[ScholarChainCounters])
    val cases = Vector(
      Case("10.1234/ABC", Some("10.1234/abc"), None),
      Case("https://doi.org/10.1234/abc", Some("10.1234/abc"), None),
      Case("doi:10.1234/abc", Some("10.1234/abc"), None),
      Case("10.1234/abc%2Fdef", Some("10.1234/abc/def"), None),
      Case("10.1234/abc%", None, Some(DOI_PERCENT_REJECTED)),
      Case("10.1234/abc%25def", None, Some(DOI_PERCENT_REJECTED)),
      Case("10.1234/%zz", None, Some(DOI_PERCENT_REJECTED)),
      Case("10.1234/a b", None, Some(DOI_INVALID)),
      Case("10.1/short", None, Some(DOI_INVALID)),
      Case("doi:", None, Some(DOI_INVALID)),
      Case("not a doi", None, Some(DOI_INVALID))
    )
    cases.foreach { c =>
      val o = cr(ujson.write(ujson.Obj("DOI" -> c.doi, "title" -> ujson.Arr("T"))))
      invariants(o, c.doi)
      val w = Contracts.read[WorkRecord](works(o).head.value).toOption.get
      assertEquals(w.doi, c.want, c.doi)
      c.want match {
        case Some(d) => assertEquals(w.workId, "doi:" + d, c.doi)
        case None    =>
          assert(w.workId.startsWith("crossref:"), s"${c.doi}: ${w.workId}")
          assertEquals(o.counts.get(c.counter.get), 1L, c.doi)
          assertEquals(o.emissions.count(_.stream == Streams.IdentifierEvidence), 1, c.doi)
      }
    }
  }

  test(
    "Crossref: a DOI with a NUL or other control character is not accepted as a canonical DOI"
  ) {
    List("10.1234/ab\u0000cd", "10.1234/ab\u0007cd", "10.1234/ab\u001fcd").foreach { d =>
      val o = cr(ujson.write(ujson.Obj("DOI" -> d, "title" -> ujson.Arr("T"))))
      invariants(o, d)
      works(o).foreach { e =>
        val w = Contracts.read[WorkRecord](e.value).toOption.get
        assert(
          !w.doi.exists(_.exists(_.isControl)),
          s"control character inside accepted DOI: ${w.doi.map(_.map(_.toInt))}"
        )
      }
    }
  }

  test(
    "Doi.canonical strips only edge ASCII space/tab/LF/CR; an edge NUL or other control is a MALFORMED_ID rejection"
  ) {
    // only ASCII space, tab, LF and CR are stripped at the edges
    List("  10.1234/abc ", "\t10.1234/abc\r\n", " \n10.1234/ABC\t ").foreach { d =>
      assertEquals(Doi.canonical(d), Right("10.1234/abc"), d.map(_.toInt).toString)
    }
    // any other edge or interior control character is not stripped and is refused
    List(
      "10.1234/abc\u0000",
      "\u0000 10.1234/abc",
      "10.1234/abc\u001f",
      "\u0001\u0000 10.1234/abc \u0007",
      "10.1234/ab\u0000cd",
      "\u0000 10.1234/ab\u0000cd\u0000"
    ).foreach { d =>
      val r = Doi.canonical(d)
      assert(r.isLeft, d.map(_.toInt).toString)
      assertEquals(
        r.left.toOption.get.code,
        ViolationCode.MALFORMED_ID,
        d.map(_.toInt).toString
      )
      assertEquals(r.left.toOption.get.path, "doi", d.map(_.toInt).toString)
    }
    // through the Crossref normalizer: an edge NUL/US is an invalid-DOI rejection
    // (DOI_INVALID counter + one identifier-evidence record) and the work id is crossref:
    List("10.1234/abc\u0000", "\u001f10.1234/abc").foreach { d =>
      val o = cr(ujson.write(ujson.Obj("DOI" -> d, "title" -> ujson.Arr("T"))))
      invariants(o, "edge control " + d.map(_.toInt))
      val w = Contracts.read[WorkRecord](works(o).head.value).toOption.get
      assertEquals(w.doi, None)
      assert(w.workId.startsWith("crossref:"), w.workId)
      assertEquals(o.counts.get(DOI_INVALID), 1L)
      assertEquals(o.emissions.count(_.stream == Streams.IdentifierEvidence), 1)
    }
    // ASCII-space-padded DOI is accepted with the trimmed canonical value
    val ok = cr(ujson.write(ujson.Obj("DOI" -> "  10.1234/abc ", "title" -> ujson.Arr("T"))))
    invariants(ok, "padded")
    val w = Contracts.read[WorkRecord](works(ok).head.value).toOption.get
    assertEquals(w.doi, Some("10.1234/abc"))
    assertEquals(w.workId, "doi:10.1234/abc")
  }

  test("Crossref: titles, authors and dates of wrong type") {
    def line(extra: (String, ujson.Value)*): String =
      ujson.write(ujson.Obj.from(Seq("DOI" -> ujson.Str("10.1234/x")) ++ extra))
    val tArr = ujson.Arr("T")
    List(
      line(),
      line("title" -> ujson.Null),
      line("title" -> ujson.Arr()),
      line("title" -> ujson.Str("T")),
      line("title" -> ujson.Arr(ujson.Num(1)))
    ).foreach { l =>
      val o = cr(l)
      invariants(o, l)
      assertEquals(code(o), Vector(ReasonCode.MissingTitle), l) // only a string first element works
    }
    List(
      "author" -> ujson.Str("x"),
      "author" -> ujson.Arr(),
      "author" -> ujson.Arr(ujson.Obj("name" -> "Org Consortium")),
      "author" -> ujson.Arr(ujson.Obj("given" -> "A")),
      "author" -> ujson.Arr(ujson.Obj("family" -> "Smith")),
      "author" -> ujson.Arr(
        ujson.Obj(
          "given" -> "Ann",
          "family" -> "Lee",
          "ORCID" -> "http://orcid.org/0000-0002-1825-0097"
        )
      ),
      "author" -> ujson.Arr(
        ujson.Obj("given" -> "Ann", "family" -> "Lee", "ORCID" -> "bad", "affiliation" -> "x")
      ),
      "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr(ujson.Null))),
      "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr())),
      "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr(ujson.Str("2020")))),
      "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr(ujson.Num(1e20)))),
      "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr(ujson.Num(-1)))),
      "issued" -> ujson.Str("2020"),
      "container-title" -> ujson.Arr(ujson.Num(1)),
      "container-title" -> ujson.Str("J")
    ).foreach { extra =>
      val o = cr(line(Seq("title" -> tArr, extra)*))
      invariants(o, extra.toString)
    }
    // a Crossref author with neither name -> blank author -> the whole work is rejected
    val blank =
      cr(line("title" -> tArr, "author" -> ujson.Arr(ujson.Obj("given" -> "", "family" -> ""))))
    assertEquals(code(blank), Vector(ReasonCode.BlankAuthorName))
  }

  test("Crossref: issued year is read from the first usable date-parts field and range checked") {
    def year(parts: ujson.Value): Option[Int] = {
      val o = cr(
        ujson.write(
          ujson.Obj(
            "DOI" -> "10.1234/y",
            "title" -> ujson.Arr("T"),
            "issued" -> ujson.Obj("date-parts" -> parts)
          )
        )
      )
      Contracts.read[WorkRecord](works(o).head.value).toOption.get.year
    }
    assertEquals(
      year(ujson.Arr(ujson.Arr(ujson.Num(2020), ujson.Num(13), ujson.Num(40)))),
      Some(2020)
    )
    assertEquals(year(ujson.Arr(ujson.Arr(ujson.Num(999)))), None)
    assertEquals(year(ujson.Arr(ujson.Arr(ujson.Num(1e20)))), None)
    assertEquals(year(ujson.Arr(ujson.Arr(ujson.Num(-5)))), None)
  }
}
