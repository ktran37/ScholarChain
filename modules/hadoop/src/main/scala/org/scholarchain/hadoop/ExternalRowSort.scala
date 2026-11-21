package org.scholarchain.hadoop

import java.io.{
  BufferedInputStream,
  BufferedOutputStream,
  DataInputStream,
  DataOutputStream,
  EOFException,
  IOException
}
import java.nio.file.{Files, Path}
import java.util.zip.{Deflater, DeflaterOutputStream, Inflater, InflaterInputStream}

import scala.collection.mutable.ArrayBuffer

/** Bounded-memory sort of `(key, value)` string rows (P15-WO-01a), for the JSON-lines export.
  *
  * ORDER. Rows come out in the order of `ExternalRowSort.RowOrdering`: by key, then by value, each
  * compared with `String.compareTo` (UTF-16 code unit order). That is exactly the ordering
  * `Vector.sortBy((k, v) => (k, v))` used before (Scala's `Ordering.String` is `compareTo`, and
  * `Ordering.Tuple2` compares the key, then the value). It is a total order on rows in which two
  * rows compare equal only when both strings are equal, so the sorted sequence of a multiset of
  * rows is unique: however the rows are split into chunks and merged, the output is the same
  * sequence as one in-memory sort of all rows.
  *
  * MEMORY. Rows are buffered until their estimated heap size reaches `budgetBytes`; the buffer is
  * then sorted and written ("spilled") to a run file under `dir`, and released. `finish()` spills
  * the rest and merges runs `maxFanIn` at a time until at most `maxFanIn` remain. Reading the
  * result holds one row and one read buffer per run. Peak heap is therefore about `budgetBytes`
  * (plus the sort's temporary array) while adding, and `maxFanIn` x (read buffer + inflater) plus
  * one row while reading, independent of the number of rows.
  *
  * RUN FILES. Each string is stored as its UTF-16 code units (exact for every Java string, also an
  * unpaired surrogate), deflate-compressed at the fastest level (zlib format, with its Adler-32
  * trailer), with an end marker so a truncated file is an error, not a short stream. After the end
  * marker the reader reads on to the end of the file (P15-WO-01b): the zlib trailer is therefore
  * always checked, and any byte after the end marker (inside the compressed stream or after it) is
  * an error. Run files are private to this instance and deleted by `close()` (or `release()`),
  * which attempts every delete and names what it could not remove; nothing else in `dir` is
  * touched.
  */
private[hadoop] final class ExternalRowSort(
    dir: Path,
    budgetBytes: Long,
    maxFanIn: Int = ExternalRowSort.DefaultMaxFanIn
) extends AutoCloseable {
  import ExternalRowSort.*

  require(budgetBytes > 0, "budgetBytes must be positive")
  require(maxFanIn >= 2, "maxFanIn must be at least 2")

  private val buffer = ArrayBuffer.empty[(String, String)]
  private var buffered = 0L
  private var runs = Vector.empty[Path]
  private var created = Vector.empty[Path] // every run file ever created, for close()
  private var finished = false
  private var closed = false
  private var spills = 0

  /** Number of run files written so far (spills and intermediate merges); for tests. */
  def runFilesWritten: Int = spills

  def add(key: String, value: String): Unit = {
    if (finished) throw new IllegalStateException("add after finish")
    buffer += ((key, value))
    buffered += estimate(key, value)
    if (buffered >= budgetBytes) spill()
  }

  /** Spills what is buffered and merges down to at most `maxFanIn` runs. After this the rows can be
    * read any number of times with `rows()`.
    */
  def finish(): Unit =
    if (!finished) {
      spill()
      while (runs.size > maxFanIn) {
        val (group, rest) = runs.splitAt(maxFanIn)
        val merged = newRunFile()
        writeRun(merged, mergedIterator(group))
        group.foreach(Files.deleteIfExists(_))
        runs = rest :+ merged
      }
      finished = true
    }

  /** A fresh pass over all rows in `RowOrdering` order. The caller closes it. */
  def rows(): RowIterator = {
    if (!finished) throw new IllegalStateException("rows before finish")
    if (closed) throw new IllegalStateException("rows after close")
    mergedIterator(runs)
  }

  /** Deletes this instance's run files; throws an `IOException` naming every file it could not
    * delete, after attempting all of them (P15-WO-01b).
    */
  def close(): Unit = {
    val left = release()
    if (left.nonEmpty)
      throw new IOException(s"could not remove sort run files: ${left.mkString(", ")}")
  }

  /** Ends this instance (no more `add` or `rows`) and attempts to delete EVERY run file it created,
    * also after a failed delete; returns the files that could not be deleted (empty when all are
    * gone). A later call retries only those.
    */
  def release(): Vector[Path] = {
    closed = true
    finished = true
    buffer.clear()
    runs = Vector.empty
    created = created.filterNot { f =>
      try { Files.deleteIfExists(f); true }
      catch { case scala.util.control.NonFatal(_) => false }
    }
    created
  }

  private def spill(): Unit =
    if (buffer.nonEmpty) {
      val sorted = buffer.toArray
      buffer.clear()
      buffered = 0L
      java.util.Arrays.sort(sorted, RowOrdering)
      val f = newRunFile()
      writeRun(f, sorted.iterator)
      runs = runs :+ f
    }

  private def newRunFile(): Path = {
    val f = Files.createTempFile(dir, "phase4-jsonl-sort-", ".run")
    created = created :+ f
    spills += 1
    f
  }

  private def mergedIterator(files: Vector[Path]): RowIterator = {
    val readers = Vector.newBuilder[RunReader]
    try files.foreach(f => readers += new RunReader(f))
    catch {
      case e: Throwable =>
        readers.result().foreach(r => scala.util.Try(r.close()))
        throw e
    }
    new MergeIterator(readers.result())
  }
}

private[hadoop] object ExternalRowSort {

  /** In-memory sort buffer per stream: 64 MiB of estimated heap. */
  val DefaultBudgetBytes: Long = 64L * 1024 * 1024
  val DefaultMaxFanIn: Int = 64
  private val IoBuffer = 64 * 1024
  private val EndMarker = -1

  /** The export's row order: key, then value, each by `String.compareTo`. */
  val RowOrdering: Ordering[(String, String)] =
    Ordering.Tuple2(Ordering.String, Ordering.String)

  /** Heap estimate of one buffered row: two strings (Latin-1 compaction is ignored, so this is an
    * upper bound for the character arrays), their headers, the tuple and the buffer slot.
    */
  def estimate(key: String, value: String): Long =
    2L * (key.length + value.length) + 112L

  /** An iterator that holds open files; `close()` releases them (idempotent). */
  trait RowIterator extends Iterator[(String, String)] with AutoCloseable

  private def writeRun(f: Path, rows: Iterator[(String, String)]): Unit = {
    val deflater = new Deflater(Deflater.BEST_SPEED)
    try {
      val out = new DataOutputStream(
        new BufferedOutputStream(
          new DeflaterOutputStream(Files.newOutputStream(f), deflater, IoBuffer),
          IoBuffer
        )
      )
      try {
        rows.foreach { (k, v) =>
          writeString(out, k)
          writeString(out, v)
        }
        out.writeInt(EndMarker)
      } finally out.close()
    } finally {
      deflater.end()
      rows match {
        case c: AutoCloseable => c.close()
        case _                => ()
      }
    }
  }

  private def writeString(out: DataOutputStream, s: String): Unit = {
    val n = s.length
    out.writeInt(n)
    val b = new Array[Byte](2 * n)
    var i = 0
    while (i < n) {
      val c = s.charAt(i)
      b(2 * i) = (c >>> 8).toByte
      b(2 * i + 1) = c.toByte
      i += 1
    }
    out.write(b)
  }

  private final class RunReader(f: Path) extends AutoCloseable {
    private val inflater = new Inflater()
    private val raw =
      try Files.newInputStream(f)
      catch {
        case e: Throwable =>
          inflater.end()
          throw e
      }
    private val in =
      try
        new DataInputStream(
          new BufferedInputStream(new InflaterInputStream(raw, inflater, IoBuffer), IoBuffer)
        )
      catch {
        case e: Throwable =>
          try raw.close()
          finally inflater.end()
          throw e
      }
    private var open = true
    private var ended = false

    private def readString(n: Int): String = {
      if (n < 0) throw new IOException(s"corrupt sort run file $f (length $n)")
      val b = new Array[Byte](2 * n)
      in.readFully(b)
      val c = new Array[Char](n)
      var i = 0
      while (i < n) {
        c(i) = (((b(2 * i) & 0xff) << 8) | (b(2 * i + 1) & 0xff)).toChar
        i += 1
      }
      new String(c)
    }

    /** After the end marker: reads to the end of the file, so the inflater consumes and checks the
      * zlib trailer (Adler-32; a mismatch is a `ZipException`, an `IOException`), and refuses any
      * further byte, decompressed or raw.
      */
    private def checkEnd(): Unit = {
      if (in.read() != -1)
        throw new IOException(s"corrupt sort run file $f: data after the end marker")
      if (!inflater.finished())
        throw new IOException(s"corrupt sort run file $f: compressed stream not finished")
      if (inflater.getRemaining != 0 || raw.read() != -1)
        throw new IOException(
          s"corrupt sort run file $f: bytes after the end of the compressed stream"
        )
    }

    /** The next row, or `None` at the end marker (and from then on). */
    def next(): Option[(String, String)] =
      if (ended) None
      else
        try {
          val kl = in.readInt()
          if (kl == EndMarker) {
            checkEnd()
            ended = true
            None
          } else {
            val k = readString(kl)
            Some((k, readString(in.readInt())))
          }
        } catch {
          case _: EOFException => throw new IOException(s"truncated sort run file $f")
        }

    def close(): Unit =
      if (open) {
        open = false
        try in.close()
        finally inflater.end()
      }
  }

  /** k-way merge; ties between runs go to the lower run index (equal rows are identical strings, so
    * the tie rule does not change the output).
    */
  private final class MergeIterator(readers: Vector[RunReader]) extends RowIterator {
    private final case class Head(row: (String, String), run: Int)
    private var closed = false
    private val heap = new java.util.PriorityQueue[Head](
      math.max(1, readers.size),
      (a: Head, b: Head) => {
        val c = RowOrdering.compare(a.row, b.row)
        if (c != 0) c else Integer.compare(a.run, b.run)
      }
    )
    try readers.indices.foreach(i => readers(i).next().foreach(r => heap.add(Head(r, i))))
    catch {
      case e: Throwable =>
        close()
        throw e
    }

    def hasNext: Boolean = !heap.isEmpty

    def next(): (String, String) = {
      val h = heap.poll()
      if (h == null) throw new NoSuchElementException("no more rows")
      readers(h.run).next().foreach(r => heap.add(Head(r, h.run)))
      h.row
    }

    def close(): Unit =
      if (!closed) {
        closed = true
        heap.clear()
        readers.foreach(r => scala.util.Try(r.close()))
      }
  }
}
