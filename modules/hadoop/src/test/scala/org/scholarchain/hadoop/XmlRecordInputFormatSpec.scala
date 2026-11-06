package org.scholarchain.hadoop

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path => JPath}
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.{JobID, TaskAttemptID, TaskType}
import org.apache.hadoop.mapreduce.lib.input.FileInputFormat
import org.apache.hadoop.mapreduce.task.{JobContextImpl, TaskAttemptContextImpl}

/** The real Hadoop input format: real `FileInputFormat.getSplits` splits of a local file, read with
  * the real `XmlRecordReader`. Every record must be returned exactly once for any split size.
  */
class XmlRecordInputFormatSpec extends munit.FunSuite {

  final case class Rec(offset: Long, status: Int, text: String)

  private def conf(maxSplit: Long): Configuration = {
    val c = new Configuration(false)
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", maxSplit)
    c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
    c.set("fs.defaultFS", "file:///")
    c.set("fs.file.impl", "org.apache.hadoop.fs.LocalFileSystem")
    c
  }

  /** (number of splits, records in split order). */
  private def readAll(file: JPath, maxSplit: Long): (Int, Vector[Rec]) = {
    val job = org.apache.hadoop.mapreduce.Job.getInstance(conf(maxSplit))
    FileInputFormat.setInputPaths(job, new HPath(file.toUri))
    val c = job.getConfiguration
    val fmt = new XmlRecordInputFormat
    val splits = fmt.getSplits(job).asScala.toVector
    val out = Vector.newBuilder[Rec]
    splits.foreach { s =>
      val tac = new TaskAttemptContextImpl(c, new TaskAttemptID("t", 1, TaskType.MAP, 0, 0))
      val reader = fmt.createRecordReader(s, tac)
      reader.initialize(s, tac)
      try
        while (reader.nextKeyValue()) {
          val v = reader.getCurrentValue
          assertEquals(reader.getCurrentKey.get, v.offset)
          out += Rec(v.offset, v.status, v.text.toString)
        }
      finally reader.close()
    }
    (splits.size, out.result())
  }

  private val fixtureText: String =
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<dblp>\n" +
      "<article key=\"a/b/1\"><title>Jürgen</title></article><article key=\"a/b/2\"><title>Two</title></article>\n" +
      "<inproceedings key=\"c/d/3\" x=\"a>b\"><title>été</title></inproceedings>\n" +
      "<www key=\"h/x/y\"/>\n<book key=\"e/f/4\"><title>Four</title></book>\n</dblp>\n"

  private def writeTemp(name: String, bytes: Array[Byte]): JPath = {
    val dir = TestSupport.tempDir("xmlfmt")
    val p = dir.resolve(name)
    Files.write(p, bytes)
    p
  }

  test("a small ISO-8859-1 file: every split size from 1 byte up gives each record exactly once") {
    val file = writeTemp("f.xml", fixtureText.getBytes(StandardCharsets.ISO_8859_1))
    val (_, whole) = readAll(file, 1L << 30)
    assertEquals(whole.size, 5)
    assert(whole.forall(_.status == XmlChunk.Ok))
    assert(whole.head.text.contains("Jürgen"), "decoded with the declared charset")
    assert(whole(2).text.contains("été"))
    val size = Files.size(file)
    (1L to size).foreach { s =>
      val (splits, got) = readAll(file, s)
      assertEquals(got, whole, s"split size $s ($splits splits)")
    }
  }

  test("UTF-8 multi-byte characters are never cut by a split") {
    val text = fixtureText.replace("ISO-8859-1", "UTF-8").replace("ü", "ü中😀")
    val file = writeTemp("u.xml", text.getBytes(StandardCharsets.UTF_8))
    val (_, whole) = readAll(file, 1L << 30)
    assert(whole.head.text.contains("中😀"))
    (1L to Files.size(file)).foreach(s => assertEquals(readAll(file, s)._2, whole, s"split $s"))
  }

  test(
    "the committed DBLP sample: several real splits give all 76 records once, equal to one split"
  ) {
    val (n1, whole) = readAll(TestSupport.dblpSample, 1L << 30)
    assertEquals(n1, 1)
    assertEquals(whole.size, 76)
    List(97L, 1000L, 4096L, 10000L, 20000L).foreach { s =>
      val (n, got) = readAll(TestSupport.dblpSample, s)
      assert(n > 1, s"expected several splits for size $s")
      assertEquals(got.map(_.offset), whole.map(_.offset), s"split size $s")
      assertEquals(got, whole)
    }
  }

  test("a gzip file is not splittable and is read whole; offsets are uncompressed offsets") {
    val raw = fixtureText.getBytes(StandardCharsets.ISO_8859_1)
    val bos = new ByteArrayOutputStream()
    val gz = new GZIPOutputStream(bos)
    gz.write(raw); gz.close()
    val plain = readAll(writeTemp("p.xml", raw), 1L << 30)._2
    val file = writeTemp("f.xml.gz", bos.toByteArray)
    val (n, got) = readAll(file, 8L)
    assertEquals(n, 1)
    assertEquals(got, plain)
  }

  test("an oversize record is reported with its status, not skipped") {
    val big = "<article key=\"a/b/1\"><title>" + ("x" * 3000) + "</title></article>"
    val file = writeTemp(
      "big.xml",
      ("<dblp>" + big + "<article key=\"a/b/2\"><title>y</title></article></dblp>").getBytes(
        "UTF-8"
      )
    )
    val c = conf(1L << 30)
    c.setInt(XmlRecordInputFormat.MaxRecordBytesKey, 1000)
    c.set("mapreduce.input.fileinputformat.inputdir", new HPath(file.toUri).toString)
    val fmt = new XmlRecordInputFormat
    val split = fmt.getSplits(new JobContextImpl(c, new JobID("t", 1))).get(0)
    val tac = new TaskAttemptContextImpl(c, new TaskAttemptID("t", 1, TaskType.MAP, 0, 0))
    val r = fmt.createRecordReader(split, tac)
    r.initialize(split, tac)
    assert(r.nextKeyValue())
    assertEquals(r.getCurrentValue.status, XmlChunk.TooLarge)
    assertEquals(r.getCurrentValue.length, big.length.toLong)
    assert(r.nextKeyValue())
    assertEquals(r.getCurrentValue.status, XmlChunk.Ok)
    assert(!r.nextKeyValue())
    r.close()
  }

  test("invalid bytes for the declared charset are a BadEncoding chunk") {
    val head =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?><dblp><article key=\"a/b/1\"><title>".getBytes(
        "UTF-8"
      )
    val tail = "</title></article></dblp>".getBytes("UTF-8")
    val file = writeTemp("bad.xml", head ++ Array(0xc3.toByte, 0x28.toByte) ++ tail)
    val got = readAll(file, 1L << 30)._2
    assertEquals(got.map(_.status), Vector(XmlChunk.BadEncoding))
  }
}
