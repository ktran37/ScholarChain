package org.scholarchain.hadoop

import java.nio.file.Files

class DblpRecordParserSpec extends munit.FunSuite {

  private lazy val parser = new DblpRecordParser(TestSupport.entities)
  private def ok(x: String): DblpRecord = parser.parse(x).fold(f => fail(f.toString), identity)

  test("pinned DTD: sha256 equals the manifest pin, table has the HTML Latin-1 entities") {
    val bytes = Files.readAllBytes(TestSupport.dtdPath)
    assertEquals(DblpEntityTable.sha256Hex(bytes), DblpEntityTable.PinnedSha256)
    // the pin must also be the one recorded in the manifest
    val manifest =
      new String(Files.readAllBytes(TestSupport.dataset("dataset-manifest.yaml")), "UTF-8")
    assert(manifest.contains(DblpEntityTable.PinnedSha256), "manifest does not carry the DTD pin")
    val t = TestSupport.entities
    assertEquals(t("uuml"), "&#252;")
    assertEquals(t("szlig"), "&#223;")
    assertEquals(t("reg"), "&#174;")
    assertEquals(t.size, 65) // the simple <!ENTITY name "&#N;"> declarations of the pinned DTD
    assert(!t.contains("amp")) // predefined entities are not in the table
  }

  test("a DTD whose bytes differ from the pin is refused") {
    val bytes = Files.readAllBytes(TestSupport.dtdPath)
    bytes(10) = (bytes(10) + 1).toByte
    assert(DblpEntityTable.fromBytes(bytes).isLeft)
    assert(DblpEntityTable.load("/does/not/exist.dtd").isLeft)
    assert(DblpEntityTable.load(TestSupport.dtdPath.getParent.toString).isLeft) // a directory
  }

  test("record fields: key, mdate, ordered authors, orcid, venue, ee, crossref, year") {
    val r = ok(
      """<inproceedings mdate="2020-01-02" key="conf/dac/Foo20">
        |<author orcid="0000-0003-1115-899X">Tommaso Fornaciari</author>
        |<author>Manish Singh 0001</author>
        |<title>On Things.</title><pages>1-2</pages><year>2020</year>
        |<booktitle>DAC</booktitle>
        |<ee>https://doi.org/10.1109/DAC.2020.1</ee><ee>https://example.org/x</ee>
        |<crossref>conf/dac/2020</crossref><url>db/conf/dac/dac2020.html#Foo20</url>
        |</inproceedings>""".stripMargin
    )
    assertEquals(r.recordType, "inproceedings")
    assertEquals(r.key, "conf/dac/Foo20")
    assertEquals(r.mdate, Some("2020-01-02"))
    assertEquals(
      r.authors,
      Vector(
        DblpPerson("Tommaso Fornaciari", Some("0000-0003-1115-899X")),
        DblpPerson("Manish Singh 0001", None)
      )
    )
    assertEquals(r.venue, Some("DAC"))
    assertEquals(r.ee.size, 2)
    assertEquals(r.crossref, Some("conf/dac/2020"))
    assertEquals(r.year, Some("2020"))
  }

  test("journal wins over booktitle; editors are not authors") {
    val r = ok(
      """<proceedings key="conf/x/2020"><editor>Ed One</editor><editor>Ed Two</editor><title>P</title><journal>J</journal><booktitle>B</booktitle></proceedings>"""
    )
    assertEquals(r.authors, Vector.empty)
    assertEquals(r.editors.map(_.name), Vector("Ed One", "Ed Two"))
    assertEquals(r.venue, Some("J"))
  }

  test("named and numeric entities, predefined entities, mixed-content titles") {
    val r = ok(
      """<article key="journals/x/Y1"><author>Jan J&uuml;rjens</author><author>Rosa M. Rodr&iacute;guez 0001</author><title>The <i>R</i>-matrix of H<sub>2</sub>O &amp; x<sup>2</sup> &#8230; <tt>code</tt> &quot;q&quot;.</title></article>"""
    )
    assertEquals(r.authors.map(_.name), Vector("Jan Jürjens", "Rosa M. Rodríguez 0001"))
    assertEquals(r.title, "The R-matrix of H2O & x2 … code \"q\".")
  }

  test(
    "hostile input: DOCTYPE with SYSTEM id, entity bomb, ENTITY declaration are refused unparsed"
  ) {
    val remote =
      """<!DOCTYPE article SYSTEM "http://127.0.0.1:1/evil.dtd"><article key="a/b/c"><title>t</title></article>"""
    assertEquals(parser.parse(remote).left.map(_.reasonCode), Left(ReasonCode.DtdNotAllowed))
    val bomb =
      """<!DOCTYPE lolz [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">]><article key="a/b/c"><title>&b;</title></article>"""
    assertEquals(parser.parse(bomb).left.map(_.reasonCode), Left(ReasonCode.DtdNotAllowed))
    val lower =
      """<!doctype x [<!entity e SYSTEM "file:///etc/hostname">]><article key="k/k/k"><title>&e;</title></article>"""
    assertEquals(parser.parse(lower).left.map(_.reasonCode), Left(ReasonCode.DtdNotAllowed))
  }

  test("unknown named entity is a reject with UNKNOWN_ENTITY or XML_MALFORMED, never a crash") {
    val r = parser.parse("""<article key="a/b/c"><title>x &nosuchentity; y</title></article>""")
    assert(r.isLeft)
    assert(
      Set(ReasonCode.UnknownEntity, ReasonCode.XmlMalformed).contains(
        r.left.toOption.get.reasonCode
      )
    )
  }

  test("malformed and truncated XML are rejected; deep nesting is bounded") {
    assert(parser.parse("<article key=\"a/b/c\"><title>x</article>").isLeft)
    assert(parser.parse("").isLeft)
    val deep = ("<a>" * 500) + ("</a>" * 500)
    assert(new SecureXml(Map.empty, maxDepth = 128).parse(deep).isLeft)
    val wide = "<r>" + ("<c/>" * 1000) + "</r>"
    assert(new SecureXml(Map.empty, maxNodes = 100).parse(wide).isLeft)
  }

  test("every record of the committed sample parses; types and counts hand-checked") {
    val bytes = Files.readAllBytes(TestSupport.dblpSample)
    val recs = TestSupport.scanAll(bytes, DblpRecordParser.RecordNames)
    assertEquals(recs.size, 76)
    val parsed = recs.map {
      case ScanResult.Found(_, b) => ok(new String(b, "ISO-8859-1"))
      case other                  => fail(s"unexpected $other")
    }
    val byType = parsed.groupBy(_.recordType).view.mapValues(_.size).toMap
    assertEquals(
      byType,
      Map(
        "inproceedings" -> 44,
        "incollection" -> 6,
        "book" -> 6,
        "proceedings" -> 8,
        "article" -> 3,
        "phdthesis" -> 3,
        "mastersthesis" -> 3,
        "data" -> 3
      )
    )
    assertEquals(parsed.count(_.key.startsWith("dblpnote/")), 3)
    // independent count with a regex over the file (executed outside the parser): 187 <author>
    // elements, 46 with an orcid attribute, 25 <editor> elements, 8 of them with an orcid
    assertEquals(parsed.map(_.authors.size).sum, 187)
    assertEquals(parsed.flatMap(_.authors).count(_.orcid.isDefined), 46)
    assertEquals(parsed.map(_.editors.size).sum, 25)
    assertEquals(parsed.flatMap(_.editors).count(_.orcid.isDefined), 8)
  }
}
