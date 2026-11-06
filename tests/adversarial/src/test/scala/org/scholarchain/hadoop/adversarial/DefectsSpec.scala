package org.scholarchain.hadoop.adversarial

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 8: probes beyond the listed cases. Tests named EXPECTED-FAIL assert the correct
  * behaviour of a defect found while testing (see the report); the others document behaviour that
  * is accepted but worth pinning.
  */
class DefectsSpec extends AdvSuite {
  import Kit.*
  import ScholarChainCounters.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(240, "s")

  private def cp(i: Int): String = new String(Character.toChars(i))

  private def oaFile(bytes: Array[Byte]): PipeRun =
    pipeline(
      Map("openalex-works" -> write(tmp("adv-oa"), "w.jsonl", bytes).toString),
      reducers = 2,
      split = 400L
    )

  // ---- JSON-lines byte-level hazards -----------------------------------------------------------

  private val Good1 =
    """{"id":"W1","title":"Fine one","authorships":[{"author":{"display_name":"Ann Lee"}}]}"""
  private val Good2 =
    """{"id":"W2","title":"Fine two","authorships":[{"author":{"display_name":"Bo Kim"}}]}"""

  test(
    "invalid UTF-8 bytes in a JSON-lines record are a BAD_ENCODING reject (counted under BAD_ENCODING), never replaced by U+FFFD"
  ) {
    val bad =
      utf8("""{"id":"W3","title":"Bad """) ++ Array(0xff.toByte, 0xc3.toByte, 0x28.toByte) ++
        utf8("""title","authorships":[{"author":{"display_name":"Cy R"}}]}""")
    val p = oaFile(utf8(Good1 + "\n") ++ bad ++ utf8("\n" + Good2 + "\n"))
    val titles = p.seq(Streams.Works).map(r => ujson.read(r._2)("title").str)
    assert(titles.contains("Fine one") && titles.contains("Fine two"))
    assert(
      !titles.exists(_.contains('�')),
      s"accepted a title with a replacement character: $titles"
    )
    assertEquals(p.seq(Streams.Works).map(_._1).sorted, Vector("openalex:W1", "openalex:W2"))
    val rej = p.lines(Streams.Rejects).map(ujson.read(_))
    assertEquals(rej.size, 1)
    assertEquals(rej.head("reasonCode").str, "BAD_ENCODING")
    assertEquals(rej.head("stage").str, "source-normalize")
    val c = p.jobCounters("source-normalize")
    assertEquals(c.getOrElse("BAD_ENCODING", 0L), 1L, c.toString)
    assertEquals(c.getOrElse("XML_MALFORMED", 0L), 0L, c.toString)
    assertEquals(c.getOrElse("REJECTED", 0L), 1L, c.toString)
  }

  test(
    "JSON lines: CRLF endings, a missing final newline and blank lines (blank lines are skipped, observed)"
  ) {
    val p = oaFile(utf8(Good1 + "\r\n" + Good2 + "\r\n\r\n\n" + Good1.replace("W1", "W3")))
    assertEquals(
      p.seq(Streams.Works).map(_._1).sorted,
      Vector("openalex:W1", "openalex:W2", "openalex:W3")
    )
    assertEquals(p.lines(Streams.Rejects), Vector.empty[String])
    assertEquals(p.jobCounters("source-normalize")("INPUT_RECORDS"), 3L)
  }

  test(
    "JSON lines: a UTF-8 BOM at the start of the file is stripped and the first record is parsed (no reject)"
  ) {
    val bom = Array(0xef.toByte, 0xbb.toByte, 0xbf.toByte)
    val p = oaFile(bom ++ utf8(Good1 + "\n" + Good2 + "\n"))
    val keys = p.seq(Streams.Works).map(_._1)
    assert(keys.contains("openalex:W1"), s"first record lost after BOM: $keys")
    assert(keys.contains("openalex:W2"), s"second record missing: $keys")
    assertEquals(p.lines(Streams.Rejects), Vector.empty[String])
    assertEquals(p.jobCounters("source-normalize")("INPUT_RECORDS"), 2L)
  }

  test("JSON lines: a 9 MiB line is rejected RECORD_TOO_LARGE and its neighbours survive") {
    val big = s"""{"id":"W9","title":"${"x" * (9 << 20)}"}"""
    val p = oaFile(utf8(Good1 + "\n" + big + "\n" + Good2 + "\n"))
    assertEquals(p.seq(Streams.Works).map(_._1).sorted, Vector("openalex:W1", "openalex:W2"))
    assertEquals(
      p.lines(Streams.Rejects).map(ujson.read(_)("reasonCode").str),
      Vector("RECORD_TOO_LARGE")
    )
  }

  // ---- hostile whole-file ORCID XML -----------------------------------------------------------------

  test(
    "ORCID XML: DOCTYPE/entity bomb is rejected unexpanded; missing iD is MISSING_KEY; garbage is XML_MALFORMED"
  ) {
    val logic = new OrcidXmlLogic
    val c = ctx(SourceType.ORCID)
    val bomb =
      """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">]><record><orcid-identifier><path>&b;</path></orcid-identifier></record>"""
    val o = logic.map(c, bomb, bomb.length.toLong)
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.DtdNotAllowed))
    assertEquals(o.emissions, Vector.empty)
    assertEquals(
      logic.map(c, "<record/>", 9L).rejects.map(_.reasonCode),
      Vector(ReasonCode.MissingId)
    )
    assertEquals(
      logic.map(c, "not xml at all", 14L).rejects.map(_.reasonCode),
      Vector(ReasonCode.XmlMalformed)
    )
    assertEquals(logic.map(c, "", 0L).rejects.map(_.reasonCode), Vector(ReasonCode.XmlMalformed))
    val xxe =
      """<record><orcid-identifier><path>0000-0002-1825-0097</path></orcid-identifier><x xmlns:xi="http://www.w3.org/2001/XInclude"><xi:include href="file:///etc/passwd" parse="text"/></x></record>"""
    val ok = logic.map(c, xxe, xxe.length.toLong)
    assert(!ok.emissions.exists(_.value.contains("root:")))
  }

  test(
    "ORCID XML: a work-summary with no title / no put-code is rejected or accepted consistently, never thrown"
  ) {
    val logic = new OrcidXmlLogic
    val c = ctx(SourceType.ORCID)
    val x =
      """<record><orcid-identifier><path>0000-0002-1825-0097</path></orcid-identifier>
        |<person><name><given-names>Josiah</given-names><family-name>Carberry</family-name></name></person>
        |<work-summary><title><title>T</title></title></work-summary>
        |<work-summary/>
        |<work-summary put-code="1"><title><title>  </title></title></work-summary>
        |</record>""".stripMargin
    val o = logic.map(c, x, x.length.toLong)
    assertEquals(o.counts.get(INPUT_RECORDS), 1L)
    assert(o.emissions.count(_.stream == Streams.Works) + o.rejects.size >= 3)
  }

  // ---- UTF-16 truncation of long keys ------------------------------------------------------------------

  test(
    "long blocking keys are cut on a code point boundary, never in the middle of a surrogate pair"
  ) {
    val name = "ab " + cp(0x20bb7) * 300 + " smith"
    val a = AuthorMention(
      "am-v1:00000000000000000000000000000000",
      "dblp:x",
      0,
      name,
      TextNorm.normalizeName(name),
      None,
      Map.empty,
      None,
      TestSupport.ctx(SourceType.DBLP).prov(SchemaVersions.AuthorMention, "x")
    )
    val w = WorkRecord(
      "dblp:x",
      SourceType.DBLP,
      "x",
      "A title with several words",
      "a title with several words",
      Some(2020),
      None,
      None,
      None,
      Vector(a),
      None,
      TestSupport.ctx(SourceType.DBLP).prov(SchemaVersions.Work, "x")
    )
    val keys = BlockingLogic
      .mapWork(w, BlockParams(TestSupport.TestRunId, "s", "/i", 500, 100))
      .emissions
      .filter(_.stream == BlockingLogic.ShuffleStream)
      .map(_.key)
    val bad = keys.filterNot(wellFormed)
    assertEquals(bad.map(_.take(40)), Vector.empty[String], "block keys with an unpaired surrogate")
  }

  // ---- reject / evidence bounds ------------------------------------------------------------------------

  test("RejectRecord.bound does not cut a surrogate pair in a reject detail") {
    val s = "x" * 299 + cp(0x1f600) + "tail" // the emoji straddles the 300-char cut
    val b = RejectRecord.bound(s)
    assert(wellFormed(b), "the bounded detail ends in an unpaired high surrogate")
    assert(b.endsWith("..."), b.takeRight(10))
    assert(b.length <= RejectRecord.MaxDetail + 4, b.length.toString)
  }

  // ---- identifier-join with hostile ids -----------------------------------------------------------------

  test(
    "identifier join: DOIs differing only in case/URL form/percent-encoding share one key; a different DOI does not"
  ) {
    val dir = tmp("adv-idjoin")
    val cr = write(
      dir,
      "cr.jsonl",
      utf8(
        Seq(
          """{"DOI":"10.5555/ABC","title":["T one"],"author":[{"given":"A","family":"Lee"}]}""",
          """{"DOI":"https://doi.org/10.5555/abc","title":["T one again"],"author":[{"given":"A","family":"Lee"}]}""",
          """{"DOI":"10.5555/abc%2Fx","title":["T two"],"author":[{"given":"B","family":"Kim"}]}""",
          """{"DOI":"10.5555/abc/x","title":["T two again"],"author":[{"given":"B","family":"Kim"}]}"""
        ).mkString("\n") + "\n"
      )
    )
    val p = pipeline(Map("crossref-works" -> cr.toString), reducers = 2, split = 100L)
    assertEquals(
      p.seq(Streams.Works).map(_._1).distinct.sorted,
      Vector("doi:10.5555/abc", "doi:10.5555/abc/x")
    )
    val c = p.jobCounters("source-normalize")
    assertEquals(c.getOrElse("DUPLICATE", 0L) + c.getOrElse("CONFLICT", 0L), 2L, c.toString)
  }
}
