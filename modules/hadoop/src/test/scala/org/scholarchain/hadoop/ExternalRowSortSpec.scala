package org.scholarchain.hadoop

import java.io.{ByteArrayOutputStream, DataOutputStream, IOException}
import java.nio.file.{Files, Path}
import java.util.zip.{Adler32, DeflaterOutputStream}

import scala.jdk.CollectionConverters.*

/** P15-WO-01a: the bounded external sort gives exactly the order of the earlier in-memory sort
  * (`Vector.sortBy((k, v) => (k, v))`) for any buffer size and fan-in, and leaves no file behind.
  */
class ExternalRowSortSpec extends munit.FunSuite {

  private def names(d: Path): Vector[String] =
    scala.util.Using.resource(Files.list(d))(
      _.iterator().asScala.map(_.getFileName.toString).toVector
    )

  private def sortAll(
      rows: Vector[(String, String)],
      budget: Long,
      fanIn: Int,
      dir: Path
  ): (Vector[(String, String)], Vector[(String, String)], Int) = {
    val s = new ExternalRowSort(dir, budget, fanIn)
    try {
      rows.foreach((k, v) => s.add(k, v))
      s.finish()
      def pass() = {
        val it = s.rows()
        try it.toVector
        finally it.close()
      }
      (pass(), pass(), s.runFilesWritten)
    } finally s.close()
  }

  /** Strings where UTF-16 code unit order differs from code point order (U+FFFF sorts after a
    * surrogate pair under `compareTo`), unpaired surrogates, NUL, empty strings and duplicates.
    */
  private val tricky = Vector(
    "",
    "\u0000",
    "a",
    "a\u0000",
    "ab",
    "￿",
    "😀",
    "\ud800",
    "\udc00x",
    "é",
    "é",
    "z" * 300
  )

  test("same order as the in-memory sortBy, for every buffer size and fan-in") {
    val rnd = new scala.util.Random(20261120L)
    val rows = Vector.fill(2000) {
      val k = tricky(rnd.nextInt(tricky.size)) + rnd.nextInt(40).toString
      val v = tricky(rnd.nextInt(tricky.size)) + rnd.nextInt(5).toString
      (k, v)
    } ++ Vector.fill(50)(("dup", "same")) // identical rows
    val expected = rows.sortBy((k, v) => (k, v))
    Vector(1L, 200L, 5000L, 1L << 30).foreach { budget =>
      Vector(2, 3, 64).foreach { fanIn =>
        val dir = TestSupport.tempDir("ext-sort")
        val (first, second, files) = sortAll(rows, budget, fanIn, dir)
        assertEquals(first, expected, s"budget $budget fan-in $fanIn")
        assertEquals(second, expected, "a second pass gives the same rows")
        if (budget == 1L) assert(files > rows.size, s"one spill per row plus merges: $files")
        if (budget == (1L << 30)) assertEquals(files, 1)
        assertEquals(names(dir), Vector.empty[String], "close() removes every run file")
      }
    }
  }

  test("strings round-trip exactly through the run files (unpaired surrogates too)") {
    val dir = TestSupport.tempDir("ext-sort-exact")
    val rows = tricky.map(t => (t, t + "|" + t))
    val (got, _, _) = sortAll(rows, 1L, 2, dir)
    assertEquals(got, rows.sortBy((k, v) => (k, v)))
    assert(got.exists(_._1 == "\ud800"), "a lone high surrogate must survive unchanged")
  }

  test("no rows: empty result, no run file") {
    val dir = TestSupport.tempDir("ext-sort-empty")
    val (got, _, files) = sortAll(Vector.empty, 100L, 2, dir)
    assertEquals(got, Vector.empty[(String, String)])
    assertEquals(files, 0)
  }

  test("a truncated run file is an error, not a short stream") {
    val dir = TestSupport.tempDir("ext-sort-trunc")
    val s = new ExternalRowSort(dir, 1L, 64)
    try {
      (0 until 10).foreach(i => s.add(s"k$i", "v" * 1000))
      s.finish()
      val f = names(dir).head
      val p = dir.resolve(f)
      val bytes = Files.readAllBytes(p)
      Files.write(p, bytes.take(bytes.length / 2))
      intercept[java.io.IOException] {
        val it = s.rows()
        try it.foreach(_ => ())
        finally it.close()
      }
    } finally s.close()
    assertEquals(names(dir), Vector.empty[String])
  }

  // ---- P15-WO-01b item 2 (re-review finding 2): every run file is read to its end ---------------

  /** The decompressed bytes of a run file holding `rows` (the `writeRun` format: per string its
    * length and UTF-16 code units, big-endian; then the end marker -1), followed by `extra`.
    */
  private def payload(
      rows: Seq[(String, String)],
      extra: Array[Byte] = Array.empty
  ): Array[Byte] = {
    val bo = new ByteArrayOutputStream
    val out = new DataOutputStream(bo)
    def ws(s: String): Unit = { out.writeInt(s.length); s.foreach(c => out.writeChar(c.toInt)) }
    rows.foreach { (k, v) =>
      ws(k); ws(v)
    }
    out.writeInt(-1)
    out.write(extra)
    out.flush()
    bo.toByteArray
  }

  /** A zlib stream of `data` made of STORED deflate blocks of the given sizes (so the compressed
    * layout is exact), then the big-endian Adler-32 trailer.
    */
  private def storedZlib(data: Array[Byte], blocks: Seq[Int]): Array[Byte] = {
    require(blocks.sum == data.length)
    val bo = new ByteArrayOutputStream
    bo.write(0x78); bo.write(0x01) // CMF/FLG: deflate, 32 KiB window, check bits valid
    var off = 0
    blocks.zipWithIndex.foreach { (n, i) =>
      bo.write(if (i == blocks.size - 1) 1 else 0) // BFINAL, BTYPE = 00 (stored)
      bo.write(n & 0xff); bo.write((n >>> 8) & 0xff)
      bo.write(~n & 0xff); bo.write((~n >>> 8) & 0xff)
      bo.write(data, off, n)
      off += n
    }
    val a = new Adler32
    a.update(data)
    val c = a.getValue
    Seq(24, 16, 8, 0).foreach(s => bo.write(((c >>> s) & 0xff).toInt))
    bo.toByteArray
  }

  private def zlib(data: Array[Byte]): Array[Byte] = {
    val bo = new ByteArrayOutputStream
    val z = new DeflaterOutputStream(bo)
    z.write(data)
    z.close()
    bo.toByteArray
  }

  /** One sorter with one run file holding `rows`; the run file is then replaced by `bytes(rows)`
    * and read; the result (or the failure) is returned; the directory is checked to be empty after.
    */
  private def readReplaced(
      rows: Seq[(String, String)],
      bytes: Path => Array[Byte]
  ): Either[Throwable, Vector[(String, String)]] = {
    val dir = TestSupport.tempDir("ext-sort-tail")
    val s = new ExternalRowSort(dir, 1L << 30, 64)
    val got =
      try {
        rows.foreach((k, v) => s.add(k, v))
        s.finish()
        val p = dir.resolve(names(dir).head)
        val b = bytes(p)
        Files.write(p, b)
        scala.util.Try {
          val it = s.rows()
          try it.toVector
          finally it.close()
        }.toEither
      } finally s.close()
    assertEquals(names(dir), Vector.empty[String])
    got
  }

  /** One row whose run file is 65,524 bytes decompressed; as two stored blocks the zlib stream is
    * exactly 65,536 bytes before its trailer, so the Adler-32 trailer lies in the SECOND 64 KiB
    * input chunk of the reader, after the chunk that holds the end marker.
    */
  private val bigRow = Seq(("k", "v" * 32755))
  private val bigPayload = payload(bigRow)
  private def bigStored(flip: Boolean): Array[Byte] = {
    val b = storedZlib(bigPayload, Seq(40000, bigPayload.length - 40000))
    if (flip) b(b.length - 1) = (b(b.length - 1) ^ 1).toByte
    b
  }

  test("control: a hand-built run file (stored blocks, trailer in the second chunk) reads back") {
    assertEquals(bigPayload.length, 65524)
    assertEquals(bigStored(flip = false).length, 65536 + 4)
    assertEquals(readReplaced(bigRow, _ => bigStored(flip = false)), Right(bigRow.toVector))
    // and the writer's own file for the same row reads back too
    assertEquals(readReplaced(bigRow, p => Files.readAllBytes(p)), Right(bigRow.toVector))
  }

  test(
    "a flipped byte in the zlib trailer is an error, also when the trailer is in a later chunk"
  ) {
    val far = readReplaced(bigRow, _ => bigStored(flip = true))
    assert(far.left.exists(_.isInstanceOf[IOException]), far.toString)
    val near = readReplaced(
      Seq(("a", "1"), ("b", "2")),
      p => {
        val b = Files.readAllBytes(p)
        b(b.length - 1) = (b(b.length - 1) ^ 1).toByte
        b
      }
    )
    assert(near.left.exists(_.isInstanceOf[IOException]), near.toString)
  }

  test("a byte after the zlib stream, or after the end marker inside it, is an error") {
    val rows = Seq(("a", "1"), ("b", "2"))
    val appended = readReplaced(rows, p => Files.readAllBytes(p) :+ 0.toByte)
    assert(appended.left.exists(_.isInstanceOf[IOException]), appended.toString)
    assert(appended.left.exists(_.getMessage.contains("after the end")), appended.toString)
    val afterMarker = readReplaced(rows, _ => zlib(payload(rows, Array[Byte](0))))
    assert(afterMarker.left.exists(_.isInstanceOf[IOException]), afterMarker.toString)
    assert(afterMarker.left.exists(_.getMessage.contains("after the end")), afterMarker.toString)
    // control: the same hand-built stream without the extra byte reads back
    assertEquals(readReplaced(rows, _ => zlib(payload(rows))), Right(rows.toVector))
  }

  // ---- P15-WO-01b item 3 (re-review finding 3): close attempts every delete ---------------------

  test("close attempts every delete and names every file it could not remove") {
    val dir = TestSupport.tempDir("ext-sort-close")
    val s = new ExternalRowSort(dir, 1L, 64) // budget 1: every add spills one run file
    s.add("k0", "v")
    val first = dir.resolve(names(dir).head) // the first run file created
    (1 until 5).foreach(i => s.add(s"k$i", "v"))
    s.finish()
    assertEquals(names(dir).size, 5)
    // the first file's delete must fail: it becomes a non-empty directory
    Files.delete(first)
    Files.createDirectory(first)
    Files.writeString(first.resolve("blocker"), "x")
    val e = intercept[IOException](s.close())
    assert(e.getMessage.contains(first.toString), e.getMessage)
    assertEquals(names(dir), Vector(first.getFileName.toString), "every other run file is removed")
    Files.delete(first.resolve("blocker"))
    Files.delete(first)
  }
}
