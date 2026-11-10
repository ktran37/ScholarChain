package org.scholarchain.hadoop

/** L2 (P5-WO-24): the JDK StAX parser can fail on hostile input in ways other than an
  * `XMLStreamException` (limits, character-reference and name handling, deep nesting). Whatever the
  * parser throws, `SecureXml.parse` must return a counted reject (`Left(XmlFailure)`) and never let
  * an exception escape and fail the task. Each case is run against the production parser; the first
  * test asserts which exception type the raw JDK parser throws, as the evidence for the decision
  * recorded in `SecureXml` (no wider catch is needed).
  */
class SecureXmlHostileSpec extends munit.FunSuite {

  private def cases: Vector[(String, String)] = {
    val big = "x" * (6 * 1024 * 1024)
    Vector(
      "char ref above U+10FFFF" -> "<a>&#x110000;</a>",
      "char ref decimal above range" -> "<a>&#1114112;</a>",
      "char ref overflow digits" -> s"<a>&#${"9" * 40};</a>",
      "char ref hex overflow digits" -> s"<a>&#x${"F" * 40};</a>",
      "char ref NUL" -> "<a>&#0;</a>",
      "char ref lone surrogate" -> "<a>&#xD800;</a>",
      "char ref noncharacter FFFE" -> "<a>&#xFFFE;</a>",
      "char ref control" -> "<a>&#1;</a>",
      "empty char ref" -> "<a>&#;</a>",
      "empty hex char ref" -> "<a>&#x;</a>",
      "char ref in attribute out of range" -> "<a b='&#x110000;'/>",
      "unknown entity" -> "<a>&unknown;</a>",
      "unterminated entity" -> "<a>&amp</a>",
      "lone ampersand" -> "<a>&</a>",
      "lone surrogate in text" -> "<a>\uD800</a>",
      "raw control char" -> "<a>\u0001</a>",
      "raw FFFE" -> "<a>￾</a>",
      "huge attribute value" -> s"<a b='$big'/>",
      "huge text" -> s"<a>$big</a>",
      "huge attribute name" -> s"<a ${"n" * 5000}='1'/>",
      "huge element name" -> s"<${"e" * 5000}/>",
      "very many attributes" -> ("<a " + (0 until 20000).map(i => s"a$i='1'").mkString(" ") + "/>"),
      "duplicate attribute" -> "<a b='1' b='2'/>",
      "very many namespace declarations" ->
        ("<a " + (0 until 5000).map(i => s"xmlns:p$i='u$i'").mkString(" ") + "/>"),
      "undeclared prefix" -> "<x:a/>",
      "duplicate namespace prefix" -> "<a xmlns:p='1' xmlns:p='2'/>",
      "reserved xmlns prefix" -> "<a xmlns:xmlns='u'/>",
      "xml prefix rebound" -> "<a xmlns:xml='http://example.org/'/>",
      "empty namespace prefix binding" -> "<a xmlns:p=''/>",
      "deep nesting 100000" -> ("<a>" * 100000 + "</a>" * 100000),
      "deep nesting 1000" -> ("<a>" * 1000 + "</a>" * 1000),
      "very many elements" -> ("<r>" + "<e/>" * 400000 + "</r>"),
      "unterminated cdata" -> "<a><![CDATA[x",
      "cdata end in text" -> "<a>]]></a>",
      "unterminated comment" -> "<a><!-- x",
      "double hyphen comment" -> "<a><!-- a -- b --></a>",
      "unterminated PI" -> "<a><?pi x",
      "xml decl bad encoding" -> "<?xml version='1.0' encoding='bogus'?><a/>",
      "xml decl version 1.1 with NEL" -> "<?xml version='1.1'?><a>\u0085</a>",
      "xml decl bad version" -> "<?xml version='9.9'?><a/>",
      "xml decl not first" -> "<a/><?xml version='1.0'?>",
      "two roots" -> "<a/><b/>",
      "text before root" -> "x<a/>",
      "empty input" -> "",
      "only whitespace" -> "   ",
      "only lt" -> "<",
      "truncated start tag" -> "<a b=",
      "attribute without quotes" -> "<a b=1/>",
      "mismatched end tag" -> "<a></b>",
      "end tag without start" -> "</a>",
      "bom in the middle" -> "<a>﻿</a>",
      "name start char invalid" -> "<1a/>",
      "attribute with lt" -> "<a b='<'/>"
    )
  }

  private def rawThrown(xml: String): Option[Throwable] = {
    val f = javax.xml.stream.XMLInputFactory.newDefaultFactory()
    f.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, java.lang.Boolean.FALSE)
    try {
      val r = f.createXMLStreamReader(new java.io.StringReader(xml))
      try { while (r.hasNext) { r.next(); () } }
      finally r.close()
      None
    } catch { case t: Throwable => Some(t) }
  }

  test("raw JDK StAX throws only XMLStreamException on every hostile input (JDK 17 evidence)") {
    val others = cases.flatMap { (n, x) =>
      rawThrown(x)
        .filterNot(_.isInstanceOf[javax.xml.stream.XMLStreamException])
        .map(t => s"$n -> ${t.getClass.getName}")
    }
    assertEquals(others, Vector.empty[String])
    // and most of the battery really is rejected by the parser, so the loop above is not vacuous
    assert(cases.count((_, x) => rawThrown(x).isDefined) >= 30)
  }

  test("SecureXml.parse never throws on hostile input: a result or a counted reject") {
    val p = new SecureXml(Map("uuml" -> "&#252;"), maxNodes = 200000, maxDepth = 128)
    cases.foreach { (name, xml) =>
      val r =
        try p.parse(xml)
        catch {
          case t: Throwable => fail(s"$name escaped: ${t.getClass.getName}: ${t.getMessage}")
        }
      r match {
        case Left(f) =>
          assert(f.reasonCode.nonEmpty && f.detail.length <= 4096, s"$name -> $f")
        case Right(_) => ()
      }
    }
  }
}
