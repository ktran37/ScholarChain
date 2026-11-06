package org.scholarchain.hadoop

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files

import ScanResult.*

class XmlRecordScannerSpec extends munit.FunSuite {

  private val names = DblpRecordParser.RecordNames

  /** All records whose start is in [from, to) of `bytes`, scanning from `from`. */
  private def scanSplit(bytes: Array[Byte], from: Int, to: Long): Vector[ScanResult] = {
    val in = new ByteArrayInputStream(bytes, from, bytes.length - from)
    val sc = new XmlRecordScanner(in, from.toLong, names, 1 << 20)
    Iterator.continually(sc.next(to)).takeWhile(_ != EndOfSplit).toVector
  }

  private def asText(r: ScanResult): String = r match {
    case Found(s, b) => s"$s:" + new String(b, StandardCharsets.UTF_8)
    case other       => other.toString
  }

  // Edge cases in one file: start tag + end tag of consecutive records on one physical line,
  // attributes (including '>' inside a quoted value), <articles> and <bookshelf> which are not
  // records, text between records, a self-closing record, a name with a prefix (<booktitle>).
  private val fixture: String =
    """<?xml version="1.0" encoding="UTF-8"?>
      |<dblp>
      |<article key="a/b/1" mdate="2020-01-01"><title>One</title></article><article key="a/b/2"><title>Two</title></article>
      |some stray text <articles><article-like/></articles>
      |<inproceedings key="c/d/3" note="a>b"><booktitle>BT</booktitle><title>Three</title></inproceedings>
      |<bookshelf>x</bookshelf>
      |<www key="homepages/x/y"/>
      |<book key="e/f/4"><title>Four &amp; more</title></book  >
      |<data key="g/h/5"><title>five</title></data>
      |</dblp>
      |""".stripMargin

  private val bytes = fixture.getBytes(StandardCharsets.UTF_8)

  test("whole-file scan: records found exactly once, in order, with exact bytes") {
    val all = TestSupport.scanAll(bytes, names)
    val keys = all.collect { case Found(_, b) => new String(b, "UTF-8") }
    assertEquals(keys.size, 6)
    assert(keys(0).startsWith("<article key=\"a/b/1\"") && keys(0).endsWith("</article>"))
    assert(keys(1).startsWith("<article key=\"a/b/2\""))
    assert(keys(2).startsWith("<inproceedings") && keys(2).contains("note=\"a>b\""))
    assertEquals(keys(3), "<www key=\"homepages/x/y\"/>")
    assert(keys(4).endsWith("</book  >"))
    assert(keys(5).startsWith("<data"))
  }

  test("<articles>, <article-like>, <bookshelf> and <booktitle> are not record starts") {
    val all =
      TestSupport.scanAll(bytes, names).collect { case Found(_, b) => new String(b, "UTF-8") }
    assert(!all.exists(_.startsWith("<articles")))
    assert(!all.exists(_.startsWith("<bookshelf")))
    // the only <article ...> records are the two on the shared line, plus the empty <article-like/> is NOT one
    assertEquals(all.count(_.startsWith("<article ")), 2)
  }

  test("record offsets point at the '<' of the start tag") {
    TestSupport.scanAll(bytes, names).collect { case Found(s, b) =>
      assertEquals(bytes(s.toInt).toChar, '<')
      assertEquals(bytes.slice(s.toInt, s.toInt + b.length).toSeq, b.toSeq)
    }
  }

  test(
    "two splits at EVERY byte offset: the union equals the whole-file scan, no record twice or lost"
  ) {
    val whole = TestSupport.scanAll(bytes, names).map(asText)
    (0 to bytes.length).foreach { cut =>
      val first = scanSplit(bytes, 0, cut.toLong)
      val second = scanSplit(bytes, cut, bytes.length.toLong)
      assertEquals((first ++ second).map(asText), whole, s"cut at $cut")
    }
  }

  test("three splits at every pair of offsets on a stride") {
    val whole = TestSupport.scanAll(bytes, names).map(asText)
    val cuts = (0 to bytes.length by 7).toVector
    for (a <- cuts; b <- cuts if b >= a) {
      val parts = scanSplit(bytes, 0, a.toLong) ++ scanSplit(bytes, a, b.toLong) ++
        scanSplit(bytes, b, bytes.length.toLong)
      assertEquals(parts.map(asText), whole, s"cuts $a,$b")
    }
  }

  test("many tiny splits (every k bytes) reproduce the whole scan") {
    val whole = TestSupport.scanAll(bytes, names).map(asText)
    (1 to 40).foreach { k =>
      val cuts = (0 until bytes.length by k).toVector :+ bytes.length
      val parts = cuts.zip(cuts.tail).flatMap((a, b) => scanSplit(bytes, a, b.toLong))
      assertEquals(parts.map(asText), whole, s"split size $k")
    }
  }

  test("a record larger than the limit is TooLarge, the next record is still found") {
    val big = "<article key=\"a/b/9\"><title>" + ("x" * 5000) + "</title></article>"
    val data = (big + "<article key=\"a/b/10\"><title>y</title></article>").getBytes("UTF-8")
    val sc = new XmlRecordScanner(new ByteArrayInputStream(data), 0L, names, 1000)
    sc.next(Long.MaxValue) match {
      case TooLarge(start, len, name) =>
        assertEquals(start, 0L); assertEquals(name, "article"); assertEquals(len, big.length.toLong)
      case other => fail(other.toString)
    }
    sc.next(Long.MaxValue) match {
      case Found(_, b) => assert(new String(b, "UTF-8").contains("a/b/10"))
      case other       => fail(other.toString)
    }
  }

  /** Runs the scan on another thread so a hang fails the test instead of blocking the suite. */
  private def scanWithTimeout(data: Array[Byte], maxRecord: Int): Vector[ScanResult] = {
    import scala.concurrent.{Await, Future}
    import scala.concurrent.ExecutionContext.Implicits.global
    import scala.concurrent.duration.*
    val f = Future {
      val sc = new XmlRecordScanner(new ByteArrayInputStream(data), 0L, names, maxRecord)
      Iterator.continually(sc.next(Long.MaxValue)).takeWhile(_ != EndOfSplit).toVector
    }
    Await.result(f, 20.seconds)
  }

  test("F3: end tag padded with 70,000 spaces does not hang; the record is rejected") {
    val data = ("<article key=\"a/b/1\"><title>x</title></article" + (" " * 70000) + ">")
      .getBytes("UTF-8")
    val res = scanWithTimeout(data, 1 << 20)
    assertEquals(res.size, 1)
    assert(res.head.isInstanceOf[Truncated], res.toString)
    val res2 = scanWithTimeout(data, 1000)
    assert(res2.head.isInstanceOf[Truncated] || res2.head.isInstanceOf[TooLarge], res2.toString)
  }

  test("F3: a start tag followed by more than 64 KiB of attributes does not hang") {
    val attrs = (1 to 8000).map(i => s"a$i=\"v\"").mkString(" ")
    val data =
      ("<article key=\"a/b/1\" " + attrs + " " + (" " * 70000) + "><title>x</title></article>")
        .getBytes("UTF-8")
    assert(data.length > 70000 + (1 << 16) / 2)
    val small = scanWithTimeout(data, 1000)
    assert(small.head.isInstanceOf[TooLarge], small.toString)
    val big = scanWithTimeout(data, 1 << 20)
    assert(big.head.isInstanceOf[Found], big.toString)
  }

  test("F3: look-ahead beyond the bound is refused, not waited on") {
    val ps = new PeekStream(new ByteArrayInputStream(new Array[Byte](100000)), 0L)
    assertEquals(ps.peek(PeekStream.MaxLook - 1), 0)
    intercept[IllegalArgumentException](ps.peek(PeekStream.MaxLook))
  }

  test("F3: whitespace inside the look-ahead bound still ends the record") {
    val data = ("<article key=\"a/b/1\"><title>x</title></article" + (" " * 3000) + ">")
      .getBytes("UTF-8")
    assert(scanWithTimeout(data, 1 << 20).head.isInstanceOf[Found])
  }

  test("input that ends inside a record is Truncated, not dropped") {
    val data = "<article key=\"a/b/1\"><title>x".getBytes("UTF-8")
    val sc = new XmlRecordScanner(new ByteArrayInputStream(data), 0L, names, 1000)
    assert(sc.next(Long.MaxValue).isInstanceOf[Truncated])
    assertEquals(sc.next(Long.MaxValue), EndOfSplit)
  }

  test("committed DBLP sample: 76 records, and splits at every record boundary +-3 and a stride") {
    val data = Files.readAllBytes(TestSupport.dblpSample)
    val whole = TestSupport.scanAll(data, names)
    assertEquals(whole.size, 76)
    val wholeText = whole.map(asText)
    val starts = whole.collect { case Found(s, _) => s.toInt }
    val cuts = (starts.flatMap(s => (s - 3 to s + 3)) ++ (0 to data.length by 211) ++
      Seq(data.length - 1, data.length)).filter(c => c >= 0 && c <= data.length).distinct.sorted
    cuts.foreach { cut =>
      val parts = scanSplit(data, 0, cut.toLong) ++ scanSplit(data, cut, data.length.toLong)
      assertEquals(parts.map(asText), wholeText, s"cut at $cut")
    }
  }

  test("ISO-8859-1 bytes are cut at ASCII tag boundaries and decoded with the declared charset") {
    val text =
      "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<dblp>\n<article key=\"a/b/1\"><title>Jürgen é</title></article>\n</dblp>\n"
    val data = text.getBytes(StandardCharsets.ISO_8859_1)
    val cs = XmlCharset.detect(data).fold(e => fail(e), identity)
    assertEquals(cs, StandardCharsets.ISO_8859_1)
    val rec = TestSupport.scanAll(data, names).collectFirst { case Found(_, b) => b }.get
    assertEquals(
      XmlCharset.decode(rec, cs),
      Right("<article key=\"a/b/1\"><title>Jürgen é</title></article>")
    )
  }

  test("charset detection: default UTF-8, unknown and non-ASCII-compatible charsets are refused") {
    assertEquals(XmlCharset.detect("<dblp/>".getBytes("UTF-8")), Right(StandardCharsets.UTF_8))
    assert(
      XmlCharset.detect("<?xml version=\"1.0\" encoding=\"NOPE-9\"?><a/>".getBytes("UTF-8")).isLeft
    )
    assert(
      XmlCharset.detect("<?xml version=\"1.0\" encoding=\"UTF-16\"?><a/>".getBytes("UTF-8")).isLeft
    )
  }

  test("strict decoding reports invalid UTF-8 instead of a replacement character") {
    val bad = Array[Byte]('<'.toByte, 0xc3.toByte, '>'.toByte)
    assert(XmlCharset.decode(bad, StandardCharsets.UTF_8).isLeft)
    assertEquals(XmlCharset.decode(bad, StandardCharsets.ISO_8859_1).isRight, true)
  }
}
