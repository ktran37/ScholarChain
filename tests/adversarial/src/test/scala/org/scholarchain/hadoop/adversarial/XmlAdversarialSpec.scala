package org.scholarchain.hadoop.adversarial

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import org.scholarchain.hadoop.*

/** Category 1: adversarial XML against the real scanner, input format, parser, map logic and the
  * DBLP extract job (harness executor; the local job runner is not available).
  */
class XmlAdversarialSpec extends AdvSuite {
  import Kit.*

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(180, "s")

  private val Names = DblpRecordParser.RecordNames

  private def scan(s: String, max: Int = 1 << 20): Vector[ScanResult] =
    TestSupport.scanAll(utf8(s), Names, max)

  private def foundTexts(s: String): Vector[String] =
    scan(s).collect { case ScanResult.Found(_, b) => new String(b, StandardCharsets.UTF_8) }

  // ---- lookalike tags -----------------------------------------------------------------------

  test("<article vs <articles and other lookalike element names: only the real record is found") {
    val xml = dblpFile(
      """<articles key="x/y/1"><title>no</title></articles>""",
      """<articleX key="x/y/2"><title>no</title></articleX>""",
      """<article-extra key="x/y/3"><title>no</title></article-extra>""",
      """<books key="x/y/4"/>""",
      """<booktitle>no</booktitle>""",
      """<wwwx key="x/y/5"/>""",
      """<article key="a/b/1"><title>yes</title></article>""",
      """<Article key="x/y/6"><title>case differs</title></Article>"""
    )
    val got = foundTexts(xml)
    assertEquals(got.size, 1, got.toString)
    assert(got.head.contains("a/b/1"))
  }

  test("a record name at the very end of input, with no boundary byte, is not a record") {
    assertEquals(scan("<dblp><article").size, 0)
    assertEquals(scan("<dblp><article ").size, 1) // starts, never ends: Truncated
    assert(scan("<dblp><article ").head.isInstanceOf[ScanResult.Truncated])
  }

  test(
    "start tag forms: attributes with '>' inside quotes, single quotes, newlines, self-closing"
  ) {
    val xml = dblpFile(
      """<article key="a/b/1" note="x>y"><title>1</title></article>""",
      "<article\nkey='a/b/2'\n><title>2</title></article>",
      """<article key="a/b/3"/>""",
      "<article\tkey=\"a/b/4\"\r\n><title>4</title></article  \n>"
    )
    val got = foundTexts(xml)
    assertEquals(got.size, 4, got.toString)
  }

  // ---- truncation -----------------------------------------------------------------------------

  test("every prefix of a record yields Truncated or nothing, never a partial Found") {
    val rec = article("a/b/1", "Tür", Seq("Ann Lee", "Bo Kim"))
    val bytes = utf8(rec)
    (0 until bytes.length).foreach { n =>
      val res = TestSupport.scanAll(bytes.take(n), Names)
      res.foreach {
        case _: ScanResult.Found => fail(s"prefix of $n bytes produced a complete record")
        case _                   => ()
      }
    }
    assertEquals(TestSupport.scanAll(bytes, Names).size, 1)
  }

  test(
    "file truncated inside a record: TRUNCATED_RECORD is counted and rejected, earlier records survive"
  ) {
    val good = article("a/b/1", "Good", Seq("Ann Lee"))
    val cut =
      utf8(dblpFile(good).stripSuffix("</dblp>\n")) ++ utf8("<article key=\"a/b/2\"><title>Cut off")
    val run = runDblp(cut, split = 40L)
    assertEquals(run.counter("INPUT_RECORDS"), 2L)
    assertEquals(run.counter("ACCEPTED"), 1L)
    assertEquals(run.counter("TRUNCATED_RECORD"), 1L)
    assertEquals(run.counter("REJECTED"), 1L)
    val rejects = run.lines(Streams.Rejects).map(ujson.read(_))
    assertEquals(rejects.map(_("reasonCode").str), Vector("TRUNCATED_RECORD"))
    assertEquals(run.seq(Streams.Works).size, 1)
  }

  // ---- mismatched / malformed -----------------------------------------------------------------

  test("mismatched inner tag: the record is rejected XML_MALFORMED, neighbours survive") {
    val run = runDblp(
      utf8(
        dblpFile(
          article("a/b/1", "One", Seq("Ann Lee")),
          """<article key="a/b/2"><title>Two</titel></article>""",
          article("a/b/3", "Three", Seq("Bo Kim"))
        )
      )
    )
    assertEquals(run.counter("INPUT_RECORDS"), 3L)
    assertEquals(run.counter("ACCEPTED"), 2L)
    assertEquals(run.counter("XML_MALFORMED"), 1L)
    val rej = run.lines(Streams.Rejects).map(ujson.read(_))
    assertEquals(rej.size, 1)
    assertEquals(rej.head("reasonCode").str, "XML_MALFORMED")
    assertEquals(rej.head("recordKey").str, "a/b/2") // the key is recovered for the reject line
  }

  test("unclosed child element and extra end tag are rejected, never accepted") {
    List(
      """<article key="a/b/1"><title>x</article>""",
      """<article key="a/b/1"><title>x</title></title></article>""",
      """<article key="a/b/1"><title>x</title><author>y</article>""",
      """<article key="a/b/1" key="a/b/2"><title>x</title></article>""", // duplicate attribute
      """<article key=a/b/1><title>x</title></article>""", // unquoted attribute
      """<article key="a/b/1"><title>x & y</title></article>""", // bare ampersand
      """<article key="a/b/1"><title>x &nosuchentity; y</title></article>""",
      """<article key="a/b/1"><title>x &#0; y</title></article>""",
      """<article key="a/b/1"><title>x &#x110000; y</title></article>""",
      """<article key="a/b/1"><title>x <</title></article>"""
    ).foreach { frag =>
      val o = mapDblp(frag)
      assertEquals(works(o), Vector.empty, s"accepted: $frag")
      assertEquals(o.rejects.size, 1, frag)
      assertEquals(o.counts.get(ScholarChainCounters.INPUT_RECORDS), 1L)
    }
  }

  test(
    "a mismatched END tag (</inproceedings> closing an <article>) is one XML_MALFORMED reject and the next valid record is returned"
  ) {
    val run = runDblp(
      utf8(
        dblpFile(
          """<article key="a/b/1"><title>One</title></inproceedings>""",
          article("a/b/2", "Two", Seq("Ann Lee"))
        )
      )
    )
    val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str)
    assertEquals(keys, Vector("a/b/2"))
    val rej = run.lines(Streams.Rejects).map(ujson.read(_))
    assertEquals(rej.map(_("reasonCode").str), Vector("XML_MALFORMED"))
    assertEquals(run.counter("XML_MALFORMED"), 1L)
    assertEquals(run.counter("REJECTED"), 1L)
    assertEquals(run.counter("ACCEPTED"), 1L)
  }

  test(
    "a record start nested inside an unfinished record: the outer record is XML_MALFORMED and the inner record is returned"
  ) {
    val run = runDblp(
      utf8(
        dblpFile(
          """<article key="a/b/1"><title>Outer, never closed</title>""" +
            article("a/b/2", "Inner", Seq("Ann Lee")),
          article("a/b/3", "After", Seq("Bo Kim"))
        )
      )
    )
    val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str)
    assertEquals(keys.sorted, Vector("a/b/2", "a/b/3"))
    assertEquals(
      run.lines(Streams.Rejects).map(ujson.read(_)("reasonCode").str),
      Vector("XML_MALFORMED")
    )
    assertEquals(run.counter("XML_MALFORMED"), 1L)
  }

  // ---- DTD / entity / XInclude injection ------------------------------------------------------

  private val Hostile = Vector(
    "external entity" ->
      """<article key="a/b/1"><!DOCTYPE x [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><title>&xxe;</title></article>""",
    "parameter entity" ->
      """<article key="a/b/1"><!DOCTYPE x [<!ENTITY % p SYSTEM "http://127.0.0.1:9/p.dtd"> %p;]><title>t</title></article>""",
    "billion laughs" ->
      ("""<article key="a/b/1"><!DOCTYPE lolz [<!ENTITY lol "lol">""" +
        (1 to 9)
          .map(i =>
            s"""<!ENTITY lol$i "${"&lol" + (if (i == 1) ""
                                            else
                                              (i - 1).toString) + ";"}${"&lol" + (if (i == 1) ""
                                                                                  else
                                                                                    (i - 1).toString) + ";"}">"""
          )
          .mkString +
        """]><title>&lol9;</title></article>"""),
    "mixed-case DOCTYPE" ->
      """<article key="a/b/1"><!DoCtYpE x [<!EnTiTy a "b">]><title>&a;</title></article>""",
    "entity declaration only" ->
      """<article key="a/b/1"><!ENTITY a "b"><title>t</title></article>""",
    "DOCTYPE with public id" ->
      """<article key="a/b/1"><!DOCTYPE x PUBLIC "-//X//EN" "http://127.0.0.1:9/x.dtd"><title>t</title></article>"""
  )

  Hostile.foreach { (name, frag) =>
    test(s"hostile fragment is rejected DTD_NOT_ALLOWED_IN_RECORD without parsing: $name") {
      val o = mapDblp(frag)
      assertEquals(works(o), Vector.empty)
      assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.DtdNotAllowed))
    }
  }

  test(
    "a DOCTYPE with entities in the FILE header never reaches a record: &xxe; and &lol9; are rejected, nothing is expanded"
  ) {
    val header =
      """<?xml version="1.0" encoding="UTF-8"?>
        |<!DOCTYPE dblp [
        |<!ENTITY xxe SYSTEM "file:///etc/passwd">
        |<!ENTITY lol "lollollollollollollollollollol">
        |<!ENTITY lol1 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">
        |<!ENTITY lol2 "&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;">
        |]>
        |<dblp>
        |""".stripMargin
    val body = Seq(
      """<article key="a/b/1"><author>A &xxe;</author><title>t1</title></article>""",
      """<article key="a/b/2"><author>Ann Lee</author><title>&lol2;</title></article>""",
      article("a/b/3", "fine", Seq("Bo Kim"))
    ).mkString("\n")
    val t0 = System.nanoTime()
    val run = runDblp(utf8(header + body + "\n</dblp>\n"))
    val ms = (System.nanoTime() - t0) / 1000000L
    assert(ms < 60000L, s"took $ms ms")
    assertEquals(run.counter("INPUT_RECORDS"), 3L)
    assertEquals(run.counter("ACCEPTED"), 1L)
    val all = (run.seq(Streams.Works).map(_._2) ++ run.lines(Streams.Rejects)).mkString("\n")
    assert(!all.contains("root:"), "file content leaked")
    assert(!all.contains("lollollol"), "an entity was expanded")
    assertEquals(run.seq(Streams.Works).size, 1)
  }

  test("XInclude is not processed: file content never enters the record") {
    val frag =
      """<article key="a/b/1"><author>Ann Lee</author><xi:include xmlns:xi="http://www.w3.org/2001/XInclude" href="file:///etc/passwd" parse="text"/><title>kept</title></article>"""
    val o = mapDblp(frag)
    val w = works(o)
    assertEquals(w.size, 1)
    val j = ujson.read(w.head.value)
    assertEquals(j("title").str, "kept")
    assert(!w.head.value.contains("root:"))
    // XInclude with fallback text inside the title is plain unknown markup: text is flattened
    val o2 = mapDblp(
      """<article key="a/b/2"><title><xi:include xmlns:xi="http://www.w3.org/2001/XInclude" href="http://127.0.0.1:9/x"><xi:fallback>fb</xi:fallback></xi:include></title></article>"""
    )
    assertEquals(works(o2).size, 1)
    assertEquals(ujson.read(works(o2).head.value)("title").str, "fb")
  }

  test("SecureXml with no entity table: DOCTYPE, ENTITY and an unknown entity are all refused") {
    val x = new SecureXml()
    assert(x.parse("<!DOCTYPE a [<!ENTITY e \"v\">]><a>&e;</a>").isLeft)
    assert(x.parse("<a>&e;</a>").isLeft)
    assertEquals(x.parse("<a>&amp;&lt;&#65;</a>").map(_.text), Right("&<A"))
  }

  test("character references and the DBLP entity table: predefined entities are not re-expanded") {
    val o = mapDblp(
      """<article key="a/b/1"><author>J&uuml;rgen &amp;uuml; M&#xFC;ller</author><title>&amp;lt; &lt; &#38;lt;</title></article>"""
    )
    val j = ujson.read(works(o).head.value)
    assertEquals(j("authors")(0)("rawName").str, "Jürgen &uuml; Müller")
    assertEquals(j("title").str, "&lt; < &lt;")
  }

  // ---- size and shape limits -----------------------------------------------------------------

  test("a record of exactly maxRecordBytes is Found, one byte more is TooLarge") {
    val rec = article("a/b/1", "x" * 100, Seq("Ann Lee"))
    val n = utf8(rec).length
    val fit = TestSupport.scanAll(utf8(rec), Names, n)
    assert(fit.head.isInstanceOf[ScanResult.Found], fit.toString)
    val over = TestSupport.scanAll(utf8(rec), Names, n - 1)
    assert(over.head.isInstanceOf[ScanResult.TooLarge], over.toString)
    assertEquals(over.head.asInstanceOf[ScanResult.TooLarge].length, n.toLong)
  }

  test(
    "a 3 MiB record is rejected RECORD_TOO_LARGE without buffering it; the next record survives"
  ) {
    val big = article("a/b/1", "y" * (3 << 20), Seq("Ann Lee"))
    val run = runDblp(utf8(dblpFile(big, article("a/b/2", "ok", Seq("Bo Kim")))), split = 1L << 20)
    assertEquals(run.counter("RECORD_TOO_LARGE"), 1L)
    assertEquals(run.counter("ACCEPTED"), 1L)
    val rej = run.lines(Streams.Rejects).map(ujson.read(_))
    assertEquals(rej.map(_("reasonCode").str), Vector("RECORD_TOO_LARGE"))
    assertEquals(run.seq(Streams.Works).size, 1)
  }

  test("huge whitespace between records and 200 KiB of attributes in a start tag do not hang") {
    val spaces = " " * 1000000
    val attrs = (1 to 8000).map(i => s"""a$i="v$i"""").mkString(" ")
    val xml = dblpFile(
      spaces + article("a/b/1", "one", Seq("Ann Lee")),
      s"""<article $attrs key="a/b/2"><title>two</title></article>""",
      article("a/b/3", "three", Seq("Bo Kim"))
    )
    val t0 = System.nanoTime()
    val got = TestSupport.scanAll(utf8(xml), Names)
    assertEquals(got.size, 3)
    assert((System.nanoTime() - t0) / 1000000L < 20000L)
  }

  test(
    "element depth above 128 and more than 200000 elements are rejected, not accepted or crashed"
  ) {
    val deep = "<i>" * 500 + "x" + "</i>" * 500
    val o = mapDblp(s"""<article key="a/b/1"><title>$deep</title></article>""")
    assertEquals(works(o), Vector.empty)
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.XmlMalformed))
    val wide = "<i/>" * 250000 // 1,000,000 bytes: below maxRecordBytes, above maxNodes
    val o2 = mapDblp(s"""<article key="a/b/2"><title>$wide</title></article>""")
    assertEquals(works(o2), Vector.empty)
    assertEquals(o2.rejects.map(_.reasonCode), Vector(ReasonCode.XmlMalformed))
  }

  // ---- NUL, invalid bytes, encodings ----------------------------------------------------------

  private def withTitleBytes(prefix: String, mid: Array[Byte], suffix: String): Array[Byte] =
    utf8(prefix) ++ mid ++ utf8(suffix)

  private def mixed(mid: Array[Byte], header: String = "UTF-8"): Array[Byte] = {
    val head = utf8(s"""<?xml version="1.0" encoding="$header"?>\n<dblp>\n""")
    val ok1 = utf8(article("a/b/1", "before", Seq("Ann Lee")) + "\n")
    val bad = withTitleBytes(
      """<article key="a/b/2"><author>Bo Kim</author><title>x""",
      mid,
      "y</title></article>\n"
    )
    val ok2 = utf8(article("a/b/3", "after", Seq("Cy Roe")) + "\n</dblp>\n")
    head ++ ok1 ++ bad ++ ok2
  }

  Vector(
    "NUL byte" -> Array(0x00.toByte),
    "control byte 0x01" -> Array(0x01.toByte),
    "invalid UTF-8 0xC3 0x28" -> Array(0xc3.toByte, 0x28.toByte),
    "lone 0xFF" -> Array(0xff.toByte),
    "overlong 0xC0 0xAF" -> Array(0xc0.toByte, 0xaf.toByte),
    "lone continuation 0x80" -> Array(0x80.toByte),
    "CESU surrogate ED A0 80" -> Array(0xed.toByte, 0xa0.toByte, 0x80.toByte),
    "truncated 3-byte sequence E2 82" -> Array(0xe2.toByte, 0x82.toByte)
  ).foreach { (name, mid) =>
    test(s"UTF-8 file with $name inside one record: that record is rejected, neighbours survive") {
      val run = runDblp(mixed(mid), split = 90L)
      assertEquals(run.counter("INPUT_RECORDS"), 3L)
      assertEquals(run.counter("ACCEPTED"), 2L)
      assertEquals(run.counter("REJECTED"), 1L)
      assertEquals(run.counter("ACCEPTED") + run.counter("REJECTED"), run.counter("INPUT_RECORDS"))
      val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str).sorted
      assertEquals(keys, Vector("a/b/1", "a/b/3"))
      assertEquals(run.lines(Streams.Rejects).size, 1)
    }
  }

  test("ISO-8859-1 file: every byte 0x80..0xFF decodes (accepted); NUL and 0x01 are rejected") {
    val high = (0xa0 to 0xff).map(_.toByte).toArray
    val ok = runDblp(mixed(high, "ISO-8859-1"), split = 77L)
    assertEquals(ok.counter("ACCEPTED"), 3L)
    val nul = runDblp(mixed(Array(0.toByte), "ISO-8859-1"))
    assertEquals(nul.counter("ACCEPTED"), 2L)
    assertEquals(nul.counter("REJECTED"), 1L)
  }

  test("an undeclared-bytes record in a declared ISO-8859-1 file keeps its text, with no U+FFFD") {
    val run = runDblp(mixed(Array(0xfc.toByte), "ISO-8859-1")) // 0xFC = u-umlaut
    val titles = run.seq(Streams.Works).map(r => ujson.read(r._2)("title").str)
    assert(titles.contains("xüy"), titles.toString)
    assert(!titles.exists(_.contains('\uFFFD')))
  }

  test(
    "an unknown or UTF-16 declared charset fails the task loudly (IOException), it does not guess"
  ) {
    List("FOO-9", "UTF-16").foreach { cs =>
      val dir = tmp("adv-cs")
      val f = write(
        dir,
        "in.xml",
        utf8(s"""<?xml version="1.0" encoding="$cs"?>\n<dblp>\n${article(
            "a/b/1",
            "t",
            Seq("Ann Lee")
          )}\n</dblp>\n""")
      )
      val ex = intercept[java.io.IOException](readSplits(f, 1L << 20))
      assert(ex.getMessage.contains("charset") || ex.getMessage.contains(cs), ex.getMessage)
    }
  }

  test(
    "a gzip-compressed DBLP file (the real distribution form) yields the same records as the plain file"
  ) {
    val plainBytes = fixture(5L, 40, "UTF-8")
    val dir = tmp("adv-gz")
    val plain = write(dir, "f.xml", plainBytes)
    val bos = new java.io.ByteArrayOutputStream()
    val gz = new java.util.zip.GZIPOutputStream(bos)
    gz.write(plainBytes)
    gz.close()
    val zipped = write(dir, "f.xml.gz", bos.toByteArray)
    val (_, expected) = readSplits(plain, 1L << 30)
    List(1L << 30, 64L, 7L).foreach { s =>
      val (splits, got) = readSplits(zipped, s)
      assertEquals(splits, 1, "a gzip file is not splittable")
      assertEquals(got, expected, s"split hint $s")
    }
  }

  test(
    "a UTF-16 file with a BOM and no encoding declaration fails the DBLP reader with an IOException containing BAD_ENCODING"
  ) {
    val text = dblpFile(article("a/b/1", "t", Seq("Ann Lee")))
      .replace("""<?xml version="1.0" encoding="UTF-8"?>""", "")
    val bytes = Array(0xff.toByte, 0xfe.toByte) ++ text.getBytes(StandardCharsets.UTF_16LE)
    val f = write(tmp("adv-u16"), "in.xml", bytes)
    val ex = intercept[java.io.IOException](readSplits(f, 1L << 20))
    assert(ex.getMessage.contains("BAD_ENCODING"), ex.getMessage)
  }

  test("a UTF-8 BOM in front of the XML declaration is tolerated") {
    val bom = Array(0xef.toByte, 0xbb.toByte, 0xbf.toByte)
    val run = runDblp(bom ++ utf8(dblpFile(article("a/b/1", "bom", Seq("Ann Lee")))))
    assertEquals(run.counter("ACCEPTED"), 1L)
  }

  // ---- record boundaries across splits (generated fixtures) -----------------------------------

  /** A reproducible fixture of `n` records with hostile shapes in fixed rotation. */
  private def fixture(seed: Long, n: Int, encoding: String): Array[Byte] = {
    val rnd = new scala.util.Random(seed)
    val pieces = Vector(
      (i: Int) => article(s"a/b/$i", "Jürgen's été 中文 𠀋", Seq("Åsa Lee")),
      (i: Int) =>
        s"""<inproceedings key="c/d/$i" note="x>y" other='a>b'><title>q$i</title></inproceedings><book key="e/f/$i"><title>adjacent $i</title></book>""",
      (i: Int) => s"""<www key="h/p/$i"><title>home</title></www>""",
      (i: Int) => s"""<article key="a/b/$i"/>""",
      (i: Int) => s"<article key=\"a/b/$i\"  \n>\n<title>spaced end $i</title></article \n>",
      (i: Int) => s"<articles key=\"no/$i\"><title>lookalike</title></articles>",
      (i: Int) => article(s"a/b/$i", "z" * rnd.nextInt(60), Seq("Ann Lee", "Bo Kim"))
    )
    val body =
      (1 to n).map(i => pieces(rnd.nextInt(pieces.size))(i)).mkString(if (n % 2 == 0) "\n" else "")
    val text =
      s"""<?xml version="1.0" encoding="$encoding"?>""" + "\n<dblp>\n" + body + "\n</dblp>\n"
    if (encoding == "UTF-8") utf8(text)
    else
      text.getBytes(
        StandardCharsets.ISO_8859_1
      ) // lossy for CJK: replaced by '?', still valid bytes
  }

  Vector(
    ("small UTF-8", 1L, 7, "UTF-8"),
    ("small ISO-8859-1", 2L, 7, "ISO-8859-1"),
    ("medium UTF-8", 3L, 12, "UTF-8")
  ).foreach { (label, seed, n, enc) =>
    test(
      s"split at EVERY size 1..filesize: $label fixture gives each record exactly once, in order"
    ) {
      val file = write(tmp("adv-split"), "f.xml", fixture(seed, n, enc))
      val (_, whole) = readSplits(file, 1L << 30)
      assert(whole.nonEmpty)
      assertEquals(whole.map(_.offset), whole.map(_.offset).sorted)
      assertEquals(whole.map(_.offset).distinct, whole.map(_.offset))
      val size = Files.size(file)
      var checked = 0
      (1L to size).foreach { s =>
        val (_, got) = readSplits(file, s)
        assertEquals(got, whole, s"split size $s")
        checked += 1
      }
      assertEquals(checked.toLong, size)
    }
  }

  test(
    "a 150 KB generated fixture: boundary-adjacent and strided split sizes agree with the unsplit read"
  ) {
    val file = write(tmp("adv-split-big"), "f.xml", fixture(11L, 1500, "UTF-8"))
    val (_, whole) = readSplits(file, 1L << 30)
    val size = Files.size(file)
    val boundaries = whole.flatMap(r => Vector(r.offset - 1, r.offset, r.offset + 1)).filter(_ > 0)
    val sizes =
      // trimmed in P4-WO-08: the 8 KiB split lookback makes every tiny split rescan up to 8 KiB, so
      // the former dense 1..300 sweep (up to 150k splits per size) took ~2.5 min. Sizes 1..40 stay
      // dense, 41..300 step 7; boundary-adjacent sizes and the 997 stride are unchanged.
      (boundaries ++ (1L to 40L) ++ (41L to 300L by 7L) ++ (300L to size by 997L) ++
        Vector(size - 1, size, size + 1))
        .filter(_ > 0)
        .distinct
    sizes.foreach { s =>
      val (_, got) = readSplits(file, s)
      assertEquals(got.map(_.offset), whole.map(_.offset), s"split size $s")
    }
  }

  test(
    "job level: logical output of a generated file is identical for 1..12 splits-per-file and 1..5 reducers"
  ) {
    val bytes = fixture(21L, 300, "UTF-8")
    val file = write(tmp("adv-logical"), "in.xml", bytes)
    val base = runDblpFile(file, split = 1L << 30, reducers = 1)
    val expected = PipelineChecks.logical(base.seq(Streams.Works))
    val expectedMentions = PipelineChecks.logical(base.seq(Streams.Mentions))
    List((7000L, 2), (3000L, 3), (1234L, 5), (997L, 4)).foreach { (split, red) =>
      val r = runDblpFile(file, split, red, attempt = 2)
      assert(r.result.mapTasks > 1 || split > bytes.length)
      assertEquals(PipelineChecks.logical(r.seq(Streams.Works)), expected, s"split=$split red=$red")
      assertEquals(PipelineChecks.logical(r.seq(Streams.Mentions)), expectedMentions)
      assertEquals(r.counter("INPUT_RECORDS"), base.counter("INPUT_RECORDS"))
      assertEquals(r.counter("ACCEPTED"), base.counter("ACCEPTED"))
    }
  }

  // ---- text that looks like markup inside comments, CDATA and processing instructions --------

  test("a record tag inside an XML comment does not become a record (no phantom work)") {
    val xml = dblpFile(
      article("a/b/1", "real", Seq("Ann Lee")),
      """<!-- <article key="ghost/x/1"><author>Ghost Writer</author><title>phantom</title></article> -->"""
    )
    val run = runDblp(utf8(xml))
    val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str)
    assertEquals(keys, Vector("a/b/1"), "a commented-out record was accepted as a work")
    assertEquals(run.counter("REJECTED"), 0L)
  }

  test("record tags inside CDATA do not create records or break the enclosing record") {
    val xml = dblpFile(
      """<article key="a/b/1"><author>Ann Lee</author><title><![CDATA[x </article><article key="evil/x/1"><author>Eve Evil</author><title>E</title></article> y]]></title></article>"""
    )
    val run = runDblp(utf8(xml))
    val keys = run.seq(Streams.Works).map(r => ujson.read(r._2)("sourceRecordId").str)
    assert(!keys.contains("evil/x/1"), s"CDATA content became a record: $keys")
    assertEquals(keys, Vector("a/b/1"))
  }

  // ---- markup that straddles a split boundary (lookback scholarchain.xml.splitLookbackBytes) ---

  private val Ghost = """<article key="ghost/x/1"><title>phantom</title></article>"""

  /** A file with a real record, one markup construct holding `Ghost` after `pre` filler bytes and
    * followed by `post` filler bytes, and a second real record.
    */
  private def markupFile(open: String, close: String, pre: Int, post: Int): Array[Byte] =
    utf8(
      dblpFile(
        article("a/b/1", "first", Seq("Ann Lee")),
        open + ("f" * pre) + Ghost + ("g" * post) + close,
        article("a/b/2", "second", Seq("Bo Kim"))
      )
    )

  private val Constructs = Vector(
    "comment" -> ("<!--", "-->"),
    "CDATA" -> ("<![CDATA[", "]]>"),
    "processing instruction" -> ("<?pi ", "?>")
  )

  Constructs.foreach { case (label, (open, close)) =>
    test(
      s"a $label of ~3 KB holding a record tag, split at sizes that start INSIDE it (within the 8 KiB lookback): no phantom"
    ) {
      val bytes = markupFile(open, close, 1500, 1500)
      val file = write(tmp("adv-straddle"), "f.xml", bytes)
      val (_, whole) = readSplits(file, 1L << 30)
      assertEquals(whole.map(_.text.contains("ghost/")), Vector(false, false))
      Vector(300L, 500L, 777L, 1000L, 1500L, 1700L, 2048L, 3000L).foreach { s =>
        val (n, got) = readSplits(file, s)
        assert(n > 1, s"split size $s gave one split")
        assertEquals(got, whole, s"split size $s")
      }
    }
  }

  test(
    "DOCUMENTED LIMIT: a comment that began more than 8 KiB before a split start still yields a phantom record from a tag inside it after the boundary"
  ) {
    // comment from ~100 B to ~17 KB; split start at 10000 is > 8192 B after the comment start, so
    // the lookback begins inside the comment and does not see its opener. Pinned observation.
    val bytes = markupFile("<!--", "-->", 12000, 5000)
    val commentAt = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("<!--")
    assert(10000 - commentAt > 8192, s"fixture: comment starts at $commentAt")
    val file = write(tmp("adv-straddle-far"), "f.xml", bytes)
    val (_, whole) = readSplits(file, 1L << 30)
    assertEquals(whole.map(_.text.contains("ghost/")), Vector(false, false))
    val (n, got) = readSplits(file, 10000L)
    assert(n >= 2, s"splits: $n")
    assertEquals(got.count(_.text.contains("ghost/x/1")), 1, "the documented limit no longer holds")
    assertEquals(got.size, 3)
  }

  test(
    "the same far-away comment with the lookback set above its distance gives no phantom (the lookback key works)"
  ) {
    val bytes = markupFile("<!--", "-->", 12000, 5000)
    val file = write(tmp("adv-straddle-lb"), "f.xml", bytes)
    val c = new org.apache.hadoop.conf.Configuration(false)
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", 10000L)
    c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
    c.set("fs.defaultFS", "file:///")
    c.set("fs.file.impl", "org.apache.hadoop.fs.LocalFileSystem")
    c.setInt(XmlRecordInputFormat.SplitLookbackKey, 64 * 1024)
    val j = org.apache.hadoop.mapreduce.Job.getInstance(c)
    org.apache.hadoop.mapreduce.lib.input.FileInputFormat
      .setInputPaths(j, new org.apache.hadoop.fs.Path(file.toUri))
    val fmt = new XmlRecordInputFormat
    val texts = scala.collection.mutable.ArrayBuffer.empty[String]
    fmt.getSplits(j).forEach { sp =>
      val tac = new org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl(
        j.getConfiguration,
        new org.apache.hadoop.mapreduce.TaskAttemptID(
          "t",
          1,
          org.apache.hadoop.mapreduce.TaskType.MAP,
          0,
          0
        )
      )
      val r = fmt.createRecordReader(sp, tac)
      r.initialize(sp, tac)
      try while (r.nextKeyValue()) texts += r.getCurrentValue.text.toString
      finally r.close()
    }
    assertEquals(texts.size, 2)
    assert(!texts.exists(_.contains("ghost/")), texts.toString)
  }
}
