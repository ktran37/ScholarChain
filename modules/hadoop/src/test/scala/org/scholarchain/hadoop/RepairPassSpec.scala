package org.scholarchain.hadoop

import java.io.{ByteArrayInputStream, IOException}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path => JPath}

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.{TaskAttemptID, TaskType}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl
import org.scholarchain.core.*

import ScanResult.*

/** Repair pass P4-WO-06: one test group per defect found by the adversarial suite. Each test fails
  * on the code before the repair.
  */
class RepairPassSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private val names = DblpRecordParser.RecordNames

  private def utf8(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)
  private def cp(c: Int): String = new String(Character.toChars(c))

  private def wellFormed(s: String): Boolean = {
    var i = 0
    var ok = true
    while (ok && i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 1 else ok = false
      } else if (Character.isLowSurrogate(c)) ok = false
      i += 1
    }
    ok
  }

  /** Records whose start is in [from, to) when the reader scans from `from - lookback`. */
  private def scanSplit(
      bytes: Array[Byte],
      from: Int,
      to: Long,
      lookback: Int
  ): Vector[ScanResult] = {
    val scanFrom = math.max(0, from - lookback)
    val in = new ByteArrayInputStream(bytes, scanFrom, bytes.length - scanFrom)
    val sc = new XmlRecordScanner(in, scanFrom.toLong, names, 1 << 20, from.toLong)
    Iterator.continually(sc.next(to)).takeWhile(_ != EndOfSplit).toVector
  }

  private def show(r: ScanResult): String = r match {
    case Found(s, b)                => s"F$s:" + new String(b, StandardCharsets.UTF_8)
    case Malformed(s, l, n, why, _) => s"M$s:$l:$n:$why"
    case TooLarge(s, l, n)          => s"L$s:$l:$n"
    case Truncated(s, l, n)         => s"T$s:$l:$n"
    case EndOfSplit                 => "end"
  }

  private def whole(bytes: Array[Byte]): Vector[ScanResult] = TestSupport.scanAll(bytes, names)

  private def foundKeys(rs: Seq[ScanResult]): Vector[String] =
    rs.collect { case Found(_, b) =>
      """key="([^"]*)"""".r.findFirstMatchIn(new String(b, StandardCharsets.UTF_8)).get.group(1)
    }.toVector

  // ---- 1. comments, CDATA, processing instructions -------------------------------------------------

  private val markupFile: String =
    """<?xml version="1.0" encoding="UTF-8"?>
      |<dblp>
      |<!-- <article key="ghost/x/1"><title>g</title></article> -->
      |<article key="a/b/1"><title>One</title></article>
      |<![CDATA[ <article key="ghost/x/2"> ]]>
      |<?pi <article key="ghost/x/3"> ?>
      |<!-- a - b -> <article key="ghost/x/4"> -->
      |<article key="a/b/2"><!-- </article> --><title>Two</title><![CDATA[</article><article key="evil/x/1">]]><?x </article> ?></article>
      |<!----><inproceedings key="c/d/3"><title>Three</title></inproceedings>
      |</dblp>
      |""".stripMargin

  test("1: <article inside a comment, CDATA or PI is not a record; </article there is not an end") {
    val rs = whole(utf8(markupFile))
    assertEquals(foundKeys(rs), Vector("a/b/1", "a/b/2", "c/d/3"))
    assert(rs.forall(_.isInstanceOf[Found]), rs.map(show).toString)
    val two = rs.collect { case Found(_, b) => new String(b, "UTF-8") }(1)
    assert(two.contains("evil/x/1") && two.endsWith("</article>"), two)
  }

  test("1: split at EVERY offset (lookback covers the file): union equals the whole scan") {
    val bytes = utf8(markupFile)
    val expected = whole(bytes).map(show)
    (0 to bytes.length).foreach { cut =>
      val parts = scanSplit(bytes, 0, cut.toLong, 1 << 20) ++
        scanSplit(bytes, cut, bytes.length.toLong, 1 << 20)
      assertEquals(parts.map(show), expected, s"cut at $cut")
    }
  }

  test("1: splits starting inside a comment, a CDATA section and a PI do not make phantoms") {
    val bytes = utf8(markupFile)
    val text = markupFile
    // one cut inside each construct, on the ghost tag itself
    val cuts =
      List("ghost/x/1", "ghost/x/2", "ghost/x/3", "ghost/x/4", "evil/x/1").map(text.indexOf)
    cuts.foreach { cut =>
      assert(cut > 0)
      val parts = scanSplit(bytes, 0, cut.toLong, 4096) ++
        scanSplit(bytes, cut, bytes.length.toLong, 4096)
      assertEquals(foundKeys(parts), Vector("a/b/1", "a/b/2", "c/d/3"), s"cut at $cut")
    }
  }

  test("1: a construct longer than the lookback before the split start is the documented limit") {
    val body = "x" * 200
    val text = s"""<dblp><!-- $body <article key="ghost/1"><title>g</title></article> -->""" +
      """<article key="a/b/1"><title>One</title></article></dblp>"""
    val bytes = utf8(text)
    val cut = text.indexOf("""<article key="ghost""")
    // lookback 10 does not reach the comment start: the ghost record is seen (limit, documented);
    // lookback 1000 does: it is not.
    assertEquals(
      foundKeys(scanSplit(bytes, cut, bytes.length.toLong, 10)),
      Vector("ghost/1", "a/b/1")
    )
    assertEquals(foundKeys(scanSplit(bytes, cut, bytes.length.toLong, 1000)), Vector("a/b/1"))
  }

  test("1: a comment or CDATA that never ends swallows the rest; nothing is invented") {
    assertEquals(whole(utf8("<dblp><!-- <article key=\"g/1\"></article>")), Vector.empty)
    val open = whole(utf8("<article key=\"a/b/1\"><title><![CDATA[x </article>"))
    assert(open.head.isInstanceOf[Truncated], open.map(show).toString)
  }

  test("1: the committed sample still gives 76 records with the markup-aware scanner") {
    val data = Files.readAllBytes(TestSupport.dblpSample)
    val rs = whole(data)
    assertEquals(rs.size, 76)
    assert(rs.forall(_.isInstanceOf[Found]))
  }

  // ---- 2. wrong end tag / nested start ---------------------------------------------------------------

  test("2: </inproceedings> closing an <article> rejects that record, the next one is found") {
    val data = utf8(
      """<dblp><article key="a/b/1"><title>One</title></inproceedings>""" +
        """<article key="a/b/2"><title>Two</title></article></dblp>"""
    )
    val rs = whole(data)
    assertEquals(rs.size, 2)
    rs.head match {
      case Malformed(s, _, name, why, head) =>
        assertEquals(s, 6L); assertEquals(name, "article")
        assert(why.contains("</inproceedings>"), why)
        assert(new String(head, "UTF-8").startsWith("<article key=\"a/b/1\""))
      case other => fail(show(other))
    }
    assertEquals(foundKeys(rs), Vector("a/b/2"))
  }

  test("2: a record start before the end of the open record: resume AT the nested start") {
    val data = utf8(
      """<dblp><article key="a/b/1"><title>One</title><article key="a/b/2"><title>Two</title></article>""" +
        """<book key="c/d/3"><title>T</title></book></dblp>"""
    )
    val rs = whole(data)
    assert(rs.head.isInstanceOf[Malformed], rs.map(show).toString)
    assertEquals(foundKeys(rs), Vector("a/b/2", "c/d/3"))
  }

  test("2: split at every offset around malformed records, with and without lookback") {
    val bytes = utf8(
      """<dblp><article key="a/b/1"><title>One</title></inproceedings>""" +
        """<article key="a/b/2"><title>Two</title><article key="a/b/3"><title>3</title></article>""" +
        """<book key="c/d/4"><title>T</title></book></dblp>"""
    )
    val expected = whole(bytes).map(show)
    (0 to bytes.length).foreach { cut =>
      val noLb = scanSplit(bytes, 0, cut.toLong, 0) ++
        scanSplit(bytes, cut, bytes.length.toLong, 0)
      assertEquals(noLb.map(show), expected, s"no lookback, cut at $cut")
      val lb = scanSplit(bytes, 0, cut.toLong, 1 << 20) ++
        scanSplit(bytes, cut, bytes.length.toLong, 1 << 20)
      assertEquals(lb.map(show), expected, s"lookback, cut at $cut")
    }
  }

  test("2: a mismatched end tag becomes XML_MALFORMED with the record key, a2 is accepted") {
    val ctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion)
    val logic = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
    val file = TestSupport.tempDir("repair-mm").resolve("in.xml")
    Files.write(
      file,
      utf8(
        """<dblp><article key="a/b/1"><title>One</title></inproceedings>""" +
          """<article key="a/b/2"><author>Ann Lee</author><title>Two</title></article></dblp>"""
      )
    )
    val chunks = readChunks(file, 1L << 20)
    assertEquals(chunks.map(_.status), Vector(XmlChunk.Malformed, XmlChunk.Ok))
    val outs = chunks.map(c => DblpExtractJob.chunkOutcome(ctx, logic, c))
    assertEquals(outs.map(_.counts.get(XML_MALFORMED)), Vector(1L, 0L))
    assertEquals(outs.head.rejects.map(_.reasonCode), Vector(ReasonCode.XmlMalformed))
    assert(outs.head.rejects.head.detail.contains("a/b/1"), outs.head.rejects.head.detail)
    assertEquals(outs(1).emissions.count(_.stream == Streams.Works), 1)
  }

  // ---- reader helpers ----------------------------------------------------------------------------------

  private final case class Chunk(offset: Long, status: Int, text: String, length: Long)

  private def readerConf(maxSplit: Long): Configuration = {
    val c = new Configuration(false)
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", maxSplit)
    c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
    c.set("fs.defaultFS", "file:///")
    c.set("fs.file.impl", "org.apache.hadoop.fs.LocalFileSystem")
    c
  }

  private def readChunks(file: JPath, maxSplit: Long): Vector[XmlChunk] = {
    val job = org.apache.hadoop.mapreduce.Job.getInstance(readerConf(maxSplit))
    FileInputFormat.setInputPaths(job, new HPath(file.toUri))
    val fmt = new XmlRecordInputFormat
    val out = Vector.newBuilder[XmlChunk]
    fmt.getSplits(job).asScala.foreach { s =>
      val tac = new TaskAttemptContextImpl(
        job.getConfiguration,
        new TaskAttemptID("t", 1, TaskType.MAP, 0, 0)
      )
      val reader = fmt.createRecordReader(s, tac)
      reader.initialize(s, tac)
      try
        while (reader.nextKeyValue()) {
          val v = reader.getCurrentValue
          val c = new XmlChunk
          c.status = v.status; c.offset = v.offset; c.length = v.length; c.name = v.name
          c.text.set(v.text)
          out += c
        }
      finally reader.close()
    }
    out.result()
  }

  test("1: the real reader over split sizes 1..80 returns each record once, no phantom") {
    val file = TestSupport.tempDir("repair-markup").resolve("in.xml")
    Files.write(file, utf8(markupFile))
    val wholeRead = readChunks(file, 1L << 30)
    assertEquals(wholeRead.size, 3)
    assert(wholeRead.forall(_.status == XmlChunk.Ok))
    (1L to 80L).foreach { k =>
      val got = readChunks(file, k)
      assertEquals(
        got.map(c => (c.offset, c.text.toString)),
        wholeRead.map(c => (c.offset, c.text.toString)),
        s"split $k"
      )
    }
  }

  // ---- 3. UTF-16 / UTF-32 -------------------------------------------------------------------------------

  test("3: UTF-16/32 byte order marks and NUL-padded starts are BAD_ENCODING, not UTF-8") {
    val text = "<dblp><article key=\"a/b/1\"><title>t</title></article></dblp>"
    val cases: Map[String, Array[Byte]] = Map(
      "UTF-16LE BOM" -> (Array(0xff.toByte, 0xfe.toByte) ++ text.getBytes(
        StandardCharsets.UTF_16LE
      )),
      "UTF-16BE BOM" -> (Array(0xfe.toByte, 0xff.toByte) ++ text.getBytes(
        StandardCharsets.UTF_16BE
      )),
      "UTF-32LE BOM" -> (Array[Byte](0xff.toByte, 0xfe.toByte, 0, 0) ++ text.getBytes("UTF-32LE")),
      "UTF-32BE BOM" -> (Array[Byte](0, 0, 0xfe.toByte, 0xff.toByte) ++ text.getBytes("UTF-32BE")),
      "UTF-16LE no BOM" -> ("<?xml version=\"1.0\"?>" + text).getBytes(StandardCharsets.UTF_16LE),
      "UTF-16BE no BOM" -> ("<?xml version=\"1.0\"?>" + text).getBytes(StandardCharsets.UTF_16BE)
    )
    cases.foreach { (label, bytes) =>
      val r = XmlCharset.detect(bytes.take(512))
      assert(r.isLeft, s"$label: $r")
      assert(r.left.toOption.get.contains("BAD_ENCODING"), s"$label: $r")
    }
    // UTF-8 with and without a BOM is fine
    assertEquals(XmlCharset.detect(utf8(text)), Right(StandardCharsets.UTF_8))
    assertEquals(
      XmlCharset.detect(Array(0xef.toByte, 0xbb.toByte, 0xbf.toByte) ++ utf8(text)),
      Right(StandardCharsets.UTF_8)
    )
  }

  test(
    "3: the DBLP reader fails a UTF-16 BOM file loudly; the ORCID whole-file reader rejects it"
  ) {
    val text = "<dblp><article key=\"a/b/1\"><title>t</title></article></dblp>"
    val bytes = Array(0xff.toByte, 0xfe.toByte) ++ text.getBytes(StandardCharsets.UTF_16LE)
    val file = TestSupport.tempDir("repair-u16").resolve("in.xml")
    Files.write(file, bytes)
    val ex = intercept[IOException](readChunks(file, 1L << 20))
    assert(ex.getMessage.contains("BAD_ENCODING"), ex.getMessage)
    assertEquals(WholeFileReader.decodeFile(bytes)._1, XmlChunk.BadEncoding)
  }

  // ---- 4. format characters are deleted ----------------------------------------------------------------

  test("4: soft hyphen, ZWSP/ZWNJ/ZWJ, word joiner, BOM and other Cf are deleted, not separators") {
    val invisible = Seq(0x00ad, 0x200b, 0x200c, 0x200d, 0x2060, 0xfeff, 0x200e, 0x202a).map(cp)
    invisible.foreach { ch =>
      val label = f"U+${ch.codePointAt(0)}%04X"
      assertEquals(TextNorm.normalizeName(s"Ann M${ch}üller"), "ann muller", label)
      assertEquals(
        TextNorm.fold(s"Deep Lear${ch}ning for Graphs"),
        "deep learning for graphs",
        label
      )
    }
    assertEquals(TextNorm.fold("Ann M­üller"), "ann muller")
    // a format char next to a space does not create or remove a separator
    assertEquals(TextNorm.fold("a ​ b"), "a b")
    assertEquals(TextNorm.fold("a​"), "a")
    assertEquals(TextNorm.fold("​"), "")
    // other non-letters (tab, NUL control, punctuation, emoji) are still separators
    assertEquals(TextNorm.fold("a\tb\u0000c-d"), "a b c d")
    assertEquals(
      BlockingKeys.surnameInitial(TextNorm.normalizeName("Ann M­üller")),
      Some("muller|a")
    )
  }

  // ---- 5. surrogate-safe cuts ---------------------------------------------------------------------------

  test("5: initials and the first initial are code points, never half a pair") {
    val a = TextNorm.normalizeName(cp(0x20bb7) + "野 Smith")
    val key = BlockingKeys.surnameInitial(a).get
    assert(wellFormed(key), key)
    assertEquals(key, "smith|" + cp(0x20bb7))
    assertEquals(NameParts.of(a).initials, cp(0x20bb7))
    val f = NameFeatures.pair(
      TextNorm.normalizeName(cp(0x20bb7) + " Smith"),
      TextNorm.normalizeName(cp(0x20bb8) + " Smith")
    )
    assertEquals(f("first_initial_equal"), 0.0)
    val same = NameFeatures.pair(
      TextNorm.normalizeName(cp(0x20bb7) + " Smith"),
      TextNorm.normalizeName(cp(0x20bb7) + " Smith")
    )
    assertEquals(same("first_initial_equal"), 1.0)
    // a one-code-point supplementary given name is an initial of a longer one
    val pc = NameFeatures.pair(
      TextNorm.normalizeName(cp(0x20bb7) + " Smith"),
      TextNorm.normalizeName(cp(0x20bb7) + "野 Smith")
    )
    assertEquals(pc("given_prefix_compatible"), 1.0)
  }

  test("5: TextNorm.cut never leaves a lone surrogate") {
    val s = "x" * 299 + cp(0x1f600) + "tail"
    val c = TextNorm.cut(s, 300)
    assert(wellFormed(c) && c.length <= 300, c.length.toString)
    assertEquals(TextNorm.cut(s, 301), "x" * 299 + cp(0x1f600))
    assertEquals(TextNorm.cut("abc", 10), "abc")
    assertEquals(TextNorm.cut("abc", 0), "")
    assertEquals(TextNorm.firstCodePoint(cp(0x20bb7) + "z"), cp(0x20bb7))
    assertEquals(TextNorm.firstCodePoint(""), "")
  }

  test("5: the 300-char reject detail is cut on a code point boundary") {
    val b = RejectRecord.bound("x" * 299 + cp(0x1f600) + "tail")
    assert(wellFormed(b), "ends in a lone surrogate")
    assert(b.endsWith("..."))
  }

  test("5: a long blocking key is cut on a code point boundary and stays unique and bounded") {
    val long = "ab " + cp(0x20bb7) * 300 + " smith"
    val a = AuthorMention(
      "am-v1:00000000000000000000000000000000",
      "dblp:x",
      0,
      long,
      TextNorm.normalizeName(long),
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
    val o = BlockingLogic.mapWork(w, BlockParams(TestSupport.TestRunId, "s", "/i", 500, 100))
    val keyed = o.emissions.filter(_.stream == BlockingLogic.ShuffleStream)
    assert(keyed.nonEmpty)
    keyed.foreach { e =>
      val parts = e.key.split("\u0001")
      assert(wellFormed(parts(1)), s"block key with a lone surrogate: ${parts(1).take(20)}")
      assert(parts(1).length <= MatchCandidate.MaxBlockKeyLength)
    }
  }

  // ---- 7. venue references --------------------------------------------------------------------------------

  private lazy val dblpLogic = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
  private val dctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion)
  private def d(xml: String): Outcome = dblpLogic.map(dctx, xml, 100L, xml.length.toLong)
  private def workOf(o: Outcome): WorkRecord =
    o.emissions
      .find(_.stream == Streams.Works)
      .map(e => Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity))
      .getOrElse(fail(s"no work: ${o.rejects.map(_.toJson)}"))

  test("7: a record without journal/booktitle gets no venueId (no dangling reference)") {
    val o = d(
      """<incollection key="series/faia/X1"><author>A B</author><title>T</title><year>2020</year></incollection>"""
    )
    assertEquals(workOf(o).venueId, None)
    assertEquals(o.emissions.count(_.stream == Streams.Venues), 0)
    val v = d(
      """<article key="journals/jx/X1"><author>A B</author><title>T</title><year>2020</year><journal>J. X</journal></article>"""
    )
    assertEquals(workOf(v).venueId, Some("dblp-venue:journals/jx"))
    assertEquals(
      v.emissions.filter(_.stream == Streams.Venues).map(_.key),
      Vector("dblp-venue:journals/jx")
    )
  }

  test("7: every venueId of the committed sample resolves to a Venue row") {
    val data = Files.readAllBytes(TestSupport.dblpSample)
    val outs = TestSupport.scanAll(data, names).collect { case Found(s, b) =>
      dblpLogic.map(dctx, new String(b, "ISO-8859-1"), s, b.length.toLong)
    }
    val venues = outs.flatMap(_.emissions).filter(_.stream == Streams.Venues).map(_.key).toSet
    val works = outs.flatMap(_.emissions).filter(_.stream == Streams.Works).map { e =>
      Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
    }
    assertEquals(works.size, 73)
    assertEquals(works.flatMap(_.venueId).filterNot(venues.contains), Vector.empty)
    assert(works.count(_.venueId.isEmpty) >= 10, "the 10 works without journal/booktitle")
  }

  // ---- 8. unparseable year --------------------------------------------------------------------------------

  test("8: a DBLP year that is not an integer is counted YEAR_INVALID and the work has no year") {
    List("abc", "20x0", "2020a", "20 20").foreach { y =>
      val o =
        d(s"""<article key="a/b/1"><author>A B</author><title>T</title><year>$y</year></article>""")
      assertEquals(o.counts.get(YEAR_INVALID), 1L, y)
      assertEquals(workOf(o).year, None, y)
      assertEquals(o.counts.get(ACCEPTED), 1L, y)
    }
    val ok =
      d("""<article key="a/b/1"><author>A B</author><title>T</title><year>2020</year></article>""")
    assertEquals(ok.counts.get(YEAR_INVALID), 0L)
    assertEquals(workOf(ok).year, Some(2020))
    val none = d("""<article key="a/b/1"><author>A B</author><title>T</title></article>""")
    assertEquals(none.counts.get(YEAR_INVALID), 0L) // no year at all is not invalid
    val range =
      d("""<article key="a/b/1"><author>A B</author><title>T</title><year>99999</year></article>""")
    assertEquals(range.counts.get(YEAR_INVALID), 1L) // existing out-of-range behaviour, unchanged
  }

  // ---- 9. strict UTF-8 on JSON lines ----------------------------------------------------------------------

  private def readLines(file: JPath, max: Int): Vector[(Long, Int, String)] = {
    val c = new Configuration()
    c.setInt(BoundedLineInputFormat.MaxLineBytesKey, max)
    val tac = new TaskAttemptContextImpl(c, new TaskAttemptID("t", 1, TaskType.MAP, 0, 0))
    val split = new FileSplit(new HPath(file.toUri), 0L, Files.size(file), Array.empty[String])
    val r = new BoundedLineReader
    r.initialize(split, tac)
    try
      Iterator
        .continually(r.nextKeyValue())
        .takeWhile(identity)
        .map { _ =>
          val v = r.getCurrentValue
          (r.getCurrentKey.get, v.status, v.text.toString)
        }
        .toVector
    finally r.close()
  }

  private val badLine: Array[Byte] =
    utf8("""{"id":"https://openalex.org/W3","title":"Bad """) ++
      Array(0xff.toByte, 0xc3.toByte, 0x28.toByte) ++ utf8("""title"}""")

  test("9: a JSON line with invalid UTF-8 is a BadEncoding chunk, the lines around it are Ok") {
    val file = TestSupport.tempDir("repair-bad8").resolve("in.jsonl")
    Files.write(file, utf8("{\"a\":1}\n") ++ badLine ++ utf8("\n{\"a\":2}\n"))
    val got = readLines(file, 1 << 20)
    assertEquals(got.map(_._2), Vector(XmlChunk.Ok, XmlChunk.BadEncoding, XmlChunk.Ok))
    assert(!got(1)._3.contains('�'))
    assert(BoundedLineReader.validUtf8(utf8("é€😀"), utf8("é€😀").length))
    assert(!BoundedLineReader.validUtf8(Array(0xc0.toByte, 0x80.toByte), 2)) // overlong
  }

  test("9: source-normalize counts and rejects the bad line (BAD_ENCODING), good lines are kept") {
    val dir = TestSupport.tempDir("repair-bad8-e2e")
    val in = dir.resolve("works.jsonl")
    val good1 =
      """{"id":"https://openalex.org/W1","title":"Fine one","authorships":[{"author":{"display_name":"Ann Lee"}}]}"""
    val good2 =
      """{"id":"https://openalex.org/W2","title":"Fine two","authorships":[{"author":{"display_name":"Bo Kim"}}]}"""
    Files.write(in, utf8(good1 + "\n") ++ badLine ++ utf8("\n" + good2 + "\n"))
    val rc = PipelineChecks.rc(
      TestSupport.tempDir("repair-bad8-out"),
      41,
      2,
      Map("openalex-works" -> in.toString)
    )
    val res = MrHarness.run(SourceNormalizeJob.configure(new Configuration(), rc))
    assertEquals(res.counters.getOrElse("INPUT_RECORDS", 0L), 3L)
    assertEquals(res.counters.getOrElse("BAD_ENCODING", 0L), 1L)
    assertEquals(res.counters.getOrElse("XML_MALFORMED", 0L), 0L)
    assertEquals(res.counters.getOrElse("REJECTED", 0L), 1L)
    val rejects = OutputReader.lines(res.outputDir, Streams.Rejects)
    assertEquals(rejects.size, 1)
    assert(rejects.head.contains("BAD_ENCODING"), rejects.head)
    val titles =
      OutputReader.sequence(res.outputDir, Streams.Works).map(r => ujson.read(r._2)("title").str)
    assertEquals(titles.sorted, Vector("Fine one", "Fine two"))
  }

  test("P4-WO-23: a control-only JSON line is a counted JSON_MALFORMED reject; blank is skipped") {
    val dir = TestSupport.tempDir("ctl-line-e2e")
    val in = dir.resolve("works.jsonl")
    val good1 =
      """{"id":"https://openalex.org/W1","title":"Fine one","authorships":[{"author":{"display_name":"Ann Lee"}}]}"""
    val good2 =
      """{"id":"https://openalex.org/W2","title":"Fine two","authorships":[{"author":{"display_name":"Bo Kim"}}]}"""
    // good, NUL-only, VT-only, FF-only, blank (space + tab), good
    val text = Seq(good1, "\u0000", "\u000b", "\f", " \t ", good2).mkString("", "\n", "\n")
    Files.write(in, utf8(text))
    val rc = PipelineChecks.rc(
      TestSupport.tempDir("ctl-line-out"),
      43,
      2,
      Map("openalex-works" -> in.toString)
    )
    val res = MrHarness.run(SourceNormalizeJob.configure(new Configuration(), rc))
    // every non-blank line is one input record; the blank line is skipped and uncounted
    assertEquals(res.counters.getOrElse("INPUT_RECORDS", 0L), 5L)
    assertEquals(res.counters.getOrElse("REJECTED", 0L), 3L)
    val rejects = OutputReader.lines(res.outputDir, Streams.Rejects).map(ujson.read(_))
    assertEquals(rejects.size, 3)
    assertEquals(rejects.map(_("reasonCode").str).distinct, Vector("JSON_MALFORMED"))
    val titles =
      OutputReader.sequence(res.outputDir, Streams.Works).map(r => ujson.read(r._2)("title").str)
    assertEquals(titles.sorted, Vector("Fine one", "Fine two"))
  }

  // ---- 11. repeated source key with different DOIs --------------------------------------------------------

  private def dblpWork(key: String, doi: Option[String]): WorkRecord = {
    val in = WorkIn(
      key,
      "dblp",
      "A title of the work",
      Some(2020),
      None,
      doi,
      None,
      Vector(MentionIn("Wei Zhang"))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work ${o.rejects}"))
    Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
  }

  private def join(ws: Seq[WorkRecord]): Outcome =
    ws.map(IdentifierJoinLogic.fromWork)
      .flatMap(_.emissions)
      .groupBy(e => Streams.shuffleKey(e.stream, e.key))
      .toVector
      .sortBy(_._1)
      .map((k, es) =>
        IdentifierJoinLogic.reduce(k, es.map(_.value).sorted.iterator, TestSupport.TestRunId, 1000)
      )
      .foldLeft(Outcome.empty)(_ ++ _)

  test("11: one source key with two DOIs is a SAME_SOURCE_KEY_DIFFERENT_IDS conflict line") {
    val a = dblpWork("a/b/1", Some("10.5555/one"))
    val b = dblpWork("a/b/1", Some("10.5555/two"))
    assertNotEquals(a.workId, b.workId)
    val o = join(Seq(a, b))
    val lines = o.emissions.filter(_.stream == Streams.Conflicts).map(e => ujson.read(e.value))
    val sk = lines.filter(_("kind").str == "SAME_SOURCE_KEY_DIFFERENT_IDS")
    assertEquals(sk.size, 1)
    assertEquals(sk.head("id").str, "dblp:a/b/1")
    assertEquals(sk.head("conflictSchemaVersion").str, "conflict-v1")
    assertEquals(sk.head("workIds").arr.map(_.str).toVector, Vector(a.workId, b.workId).sorted)
    assertEquals(o.counts.get(CONFLICT), 1L)
    // order independent, and the chosen work ids are untouched
    assertEquals(join(Seq(b, a)).emissions.map(_.value), o.emissions.map(_.value))
  }

  test("11: the same key and DOI twice, or two different keys, are not a conflict") {
    val a = dblpWork("a/b/1", Some("10.5555/one"))
    assertEquals(join(Seq(a, a)).counts.get(CONFLICT), 0L)
    val b = dblpWork("a/b/2", Some("10.5555/two"))
    assertEquals(join(Seq(a, b)).counts.get(CONFLICT), 0L)
    val none = dblpWork("a/b/3", None)
    val none2 = dblpWork("a/b/3", None)
    assertEquals(join(Seq(none, none2)).counts.get(CONFLICT), 0L)
  }

  // ---- P4-WO-09 ------------------------------------------------------------------------------------------

  test("P4-WO-09 F3: a punctuation-only venue name is VENUE_UNUSABLE, accepted once, no reject") {
    val dir = TestSupport.tempDir("wo09-venue")
    val in = dir.resolve("dblp.xml")
    Files.write(
      in,
      utf8(
        "<dblp>" +
          """<article key="journals/x/A1"><author>Ann Lee</author><title>Star venue</title>""" +
          "<year>2020</year><journal>★</journal></article>" +
          """<article key="journals/y/B1"><author>Bo Kim</author><title>Plain venue</title>""" +
          "<year>2021</year><journal>Real Journal</journal></article>" +
          "</dblp>"
      )
    )
    val config = PipelineChecks.rc(dir.resolve("out"), 77, 2, Map("dblp" -> in.toString))
    val res = MrHarness.run(DblpExtractJob.configure(new Configuration(), config, in.toString))
    val c = res.counters
    assertEquals(c("INPUT_RECORDS"), 2L)
    assertEquals(c("ACCEPTED"), 2L)
    assertEquals(c.getOrElse("REJECTED", 0L), 0L)
    assertEquals(c.getOrElse("SCHEMA_FAILURE", 0L), 0L)
    assertEquals(c("VENUE_UNUSABLE"), 1L)
    assertEquals(c("ACCEPTED") + c.getOrElse("REJECTED", 0L), c("INPUT_RECORDS"))
    assertEquals(OutputReader.lines(res.outputDir, Streams.Rejects), Vector.empty[String])
    val works = OutputReader.sequence(res.outputDir, Streams.Works).map(r => ujson.read(r._2))
    assertEquals(works.size, 2)
    val star = works.find(_("title").str == "Star venue").get
    assert(star.obj.get("venueId").forall(_ == ujson.Null), star.toString)
    val plain = works.find(_("title").str == "Plain venue").get
    assertEquals(plain("venueId").str, "dblp-venue:journals/y")
    assertEquals(OutputReader.sequence(res.outputDir, Streams.Venues).size, 1)
    assertEquals(c("VENUES_EMITTED"), 1L)
  }

  test("P4-WO-09 F3: the same record through DblpMapLogic: one work, no reject, counter 1") {
    val ctx = TestSupport.ctx(SourceType.DBLP, DblpRecordParser.RuleVersion)
    val logic = new DblpMapLogic(new DblpRecordParser(TestSupport.entities))
    val frag =
      """<article key="journals/x/A1"><author>Ann Lee</author><title>Star venue</title>""" +
        "<year>2020</year><journal>★</journal></article>"
    val o = logic.map(ctx, frag, 0L, frag.length.toLong)
    assertEquals(o.rejects, Vector.empty)
    assertEquals(o.counts.get(VENUE_UNUSABLE), 1L)
    assertEquals(o.counts.get(SCHEMA_FAILURE), 0L)
    assertEquals(o.emissions.count(_.stream == Streams.Works), 1)
    assertEquals(o.emissions.count(_.stream == Streams.Venues), 0)
  }

  test("P4-WO-09 F7: a UTF-8 BOM at the start of a JSON-lines file is stripped, offsets kept") {
    val file = TestSupport.tempDir("wo09-bom").resolve("in.jsonl")
    val bom = Array(0xef.toByte, 0xbb.toByte, 0xbf.toByte)
    Files.write(file, bom ++ utf8("{\"a\":1}\n{\"a\":2}\n"))
    val got = readLines(file, 1 << 20)
    assertEquals(got.map(_._2), Vector(XmlChunk.Ok, XmlChunk.Ok))
    assertEquals(got.map(_._3), Vector("{\"a\":1}", "{\"a\":2}"))
    assertEquals(got.map(_._1), Vector(0L, 11L)) // 3 BOM + 7 + newline = 11
    // a BOM-only mid-file sequence is NOT stripped (only the file start is)
    val file2 = TestSupport.tempDir("wo09-bom2").resolve("in.jsonl")
    Files.write(file2, utf8("{\"a\":1}\n") ++ bom ++ utf8("{\"a\":2}\n"))
    assertEquals(readLines(file2, 1 << 20).map(_._3).last.head, '﻿')
  }

  test("P4-WO-09 F7: source-normalize accepts the first line of a BOM-prefixed file") {
    val dir = TestSupport.tempDir("wo09-bom-e2e")
    val in = dir.resolve("works.jsonl")
    val bom = Array(0xef.toByte, 0xbb.toByte, 0xbf.toByte)
    val good =
      """{"id":"https://openalex.org/W1","title":"Fine one","authorships":[{"author":{"display_name":"Ann Lee"}}]}"""
    Files.write(in, bom ++ utf8(good + "\n"))
    val rc = PipelineChecks.rc(dir.resolve("out"), 78, 2, Map("openalex-works" -> in.toString))
    val res = MrHarness.run(SourceNormalizeJob.configure(new Configuration(), rc))
    assertEquals(res.counters.getOrElse("INPUT_RECORDS", 0L), 1L)
    assertEquals(res.counters.getOrElse("REJECTED", 0L), 0L)
    assertEquals(res.counters.getOrElse("JSON_MALFORMED", 0L), 0L)
    assertEquals(res.counters.getOrElse("ACCEPTED", 0L), 1L)
  }

  test("P4-WO-09 F5: core Doi.canonical on control, format and separator characters") {
    val base = "10.1000/abc"
    def show(s: String) = Doi.canonical(s).fold(v => "Left", identity)
    // interior Cc / Cf are rejected (WO-07), raw and percent-encoded
    assertEquals(show(base + "\u0000" + "def"), "Left")
    assertEquals(show(base + "​" + "def"), "Left")
    assertEquals(show(base + "%00def"), "Left")
    // core (WO-19) strips only leading/trailing ASCII space, tab, LF and CR; any other edge
    // control or format character is NOT stripped and is rejected as Cc/Cf
    assertEquals(show(base + "\u0000"), "Left")
    assertEquals(show("\u001f" + base), "Left")
    assertEquals(show(base + " \t\r\n"), base)
    assertEquals(show(" \t\r\n" + base), base)
    // any Unicode separator (Zs/Zl/Zp: NBSP U+00A0, U+2028, U+2029) is rejected
    assertEquals(show(base + " def"), "Left")
    assertEquals(show(base + " def"), "Left")
    assertEquals(show(base + " def"), "Left")
    assertEquals(show(base + "　"), "Left")
  }
}
