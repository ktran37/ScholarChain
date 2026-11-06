package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.mapreduce.{TaskAttemptID, TaskType}
import org.apache.hadoop.mapreduce.lib.input.FileSplit
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl

/** F11 (whole-file charset) and F12 (bounded JSON-lines reader). */
class BoundedInputSpec extends munit.FunSuite {

  // ---- F11 ----------------------------------------------------------------------------------------

  test("F11: whole-file decoding rejects an unknown charset instead of falling back to UTF-8") {
    val unknown = "<?xml version=\"1.0\" encoding=\"NOPE-9\"?><a>x</a>".getBytes("UTF-8")
    val (status, why) = WholeFileReader.decodeFile(unknown)
    assertEquals(status, XmlChunk.BadEncoding)
    assert(why.contains("NOPE-9"), why)
    val utf16 = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><a/>".getBytes("UTF-8")
    assertEquals(WholeFileReader.decodeFile(utf16)._1, XmlChunk.BadEncoding)
  }

  test("F11: whole-file decoding: valid UTF-8 and declared ISO-8859-1 are Ok; bad bytes are not") {
    assertEquals(
      WholeFileReader.decodeFile("<a>é</a>".getBytes("UTF-8")),
      (XmlChunk.Ok, "<a>é</a>")
    )
    val latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>é</a>"
      .getBytes(StandardCharsets.ISO_8859_1)
    assertEquals(WholeFileReader.decodeFile(latin)._1, XmlChunk.Ok)
    val bad = Array[Byte]('<'.toByte, 'a'.toByte, '>'.toByte, 0xc3.toByte, '<'.toByte)
    assertEquals(WholeFileReader.decodeFile(bad)._1, XmlChunk.BadEncoding)
  }

  // ---- F12 ----------------------------------------------------------------------------------------

  private def conf(max: Int): Configuration = {
    val c = new Configuration()
    c.setInt(BoundedLineInputFormat.MaxLineBytesKey, max)
    c
  }

  /** All (offset, status, text) of the lines that START in [from, to) via the real reader. */
  private def read(
      file: java.nio.file.Path,
      from: Long,
      to: Long,
      max: Int
  ): Vector[(Long, Int, String)] = {
    val c = conf(max)
    val tac = new TaskAttemptContextImpl(c, new TaskAttemptID("t", 1, TaskType.MAP, 0, 0))
    val split = new FileSplit(new Path(file.toUri), from, to - from, Array.empty[String])
    val r = new BoundedLineReader
    r.initialize(split, tac)
    try
      Iterator
        .continually(r.nextKeyValue())
        .takeWhile(identity)
        .map { _ =>
          val v = r.getCurrentValue
          (r.getCurrentKey.get, v.status, if (v.status == XmlChunk.Ok) v.text.toString else "")
        }
        .toVector
    finally r.close()
  }

  private val big = "x" * 5000

  private def fixture: (java.nio.file.Path, Vector[Int]) = {
    val lines = Vector("{\"a\":1}", "{\"a\":2}", big, "{\"a\":3}", "", "{\"a\":4}", big + "y")
    val dir = TestSupport.tempDir("bounded-lines")
    val f = dir.resolve("in.jsonl")
    Files.write(f, (lines.mkString("\r\n") + "\n").getBytes(StandardCharsets.UTF_8))
    (f, lines.map(_.length))
  }

  test("F12: a line above the limit is delivered as TooLarge, the following lines still arrive") {
    val (f, _) = fixture
    val all = read(f, 0L, Files.size(f), 200)
    assertEquals(all.map(_._2), Vector(0, 0, 1, 0, 0, 0, 1))
    assertEquals(
      all.filter(_._2 == 0).map(_._3),
      Vector("{\"a\":1}", "{\"a\":2}", "{\"a\":3}", "", "{\"a\":4}")
    )
  }

  test("F12: a line of exactly the limit is accepted, one byte more is TooLarge") {
    val dir = TestSupport.tempDir("bounded-edge")
    val f = dir.resolve("in.jsonl")
    Files.write(f, ("a" * 50 + "\n" + "b" * 51 + "\n").getBytes(StandardCharsets.UTF_8))
    assertEquals(read(f, 0L, Files.size(f), 50).map(_._2), Vector(0, 1))
  }

  test("F12: splits at every offset give each line exactly once (union equals the whole file)") {
    val (f, _) = fixture
    val size = Files.size(f)
    val whole = read(f, 0L, size, 200)
    (1L to size by 97L).foreach { cut =>
      val parts = read(f, 0L, cut, 200) ++ read(f, cut, size, 200)
      assertEquals(parts, whole, s"cut at $cut")
    }
  }

  test("F12: committed JSON-lines samples are read line for line, also split") {
    List(
      "samples/openalex/openalex-works-sample.jsonl",
      "samples/openalex/openalex-authors-sample.jsonl",
      "samples/crossref/crossref-works-sample.jsonl"
    ).foreach { rel =>
      val f = TestSupport.dataset(rel)
      val expected = Files.readAllLines(f, StandardCharsets.UTF_8).toArray.toVector
      val size = Files.size(f)
      val whole = read(f, 0L, size, 8 << 20)
      assertEquals(whole.map(_._3), expected.map(_.toString), rel)
      assert(whole.forall(_._2 == XmlChunk.Ok), rel)
      val cut = size / 3
      val parts = read(f, 0L, cut, 8 << 20) ++ read(f, cut, size, 8 << 20)
      assertEquals(parts, whole, rel)
    }
  }

  test("F12: the job sets a bounded default limit; an explicit setting is kept") {
    val rc =
      PipelineChecks.rc(TestSupport.tempDir("bounded-job"), 31, 2, Map("openalex-works" -> "/a/x"))
    val job = SourceNormalizeJob.configure(new Configuration(), rc)
    assertEquals(
      job.getConfiguration.getInt(BoundedLineInputFormat.MaxLineBytesKey, -1),
      BoundedLineInputFormat.defaultMaxLineBytes(rc)
    )
    assertEquals(BoundedLineInputFormat.defaultMaxLineBytes(rc), 8 * (1 << 20))
    val job2 = SourceNormalizeJob.configure(conf(1234), rc)
    assertEquals(job2.getConfiguration.getInt(BoundedLineInputFormat.MaxLineBytesKey, -1), 1234)
  }

  test("F12: an oversized JSON line through source-normalize is counted and rejected") {
    val dir = TestSupport.tempDir("bounded-e2e")
    val in = dir.resolve("works.jsonl")
    val huge = "{\"id\":\"https://openalex.org/W1\",\"pad\":\"" + ("p" * 5000) + "\"}"
    Files.write(in, (huge + "\n").getBytes(StandardCharsets.UTF_8))
    val rc = PipelineChecks.rc(
      TestSupport.tempDir("bounded-e2e-out"),
      32,
      2,
      Map("openalex-works" -> in.toString)
    )
    val res = MrHarness.run(SourceNormalizeJob.configure(conf(1000), rc))
    assertEquals(res.counters.getOrElse("RECORD_TOO_LARGE", 0L), 1L)
    assertEquals(res.counters.getOrElse("INPUT_RECORDS", 0L), 1L)
    val rejects = OutputReader.lines(res.outputDir, Streams.Rejects)
    assertEquals(rejects.size, 1)
    assert(rejects.head.contains("RECORD_TOO_LARGE"), rejects.head)
  }
}
