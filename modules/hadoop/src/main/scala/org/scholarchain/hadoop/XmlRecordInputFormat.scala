package org.scholarchain.hadoop

import java.io.{DataInput, DataOutput, IOException, InputStream}
import java.nio.charset.Charset

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text, Writable}
import org.apache.hadoop.io.compress.CompressionCodecFactory
import org.apache.hadoop.mapreduce.{InputSplit, JobContext, RecordReader, TaskAttemptContext}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}

/** One scanned record handed to a mapper.
  *
  * @param status
  *   `XmlChunk.Ok`, or a failure the mapper must turn into a reject (nothing is skipped silently)
  * @param offset
  *   byte offset of the record start in the file (uncompressed offset for a compressed file)
  * @param length
  *   record byte length
  * @param text
  *   the decoded record for `Ok`; for a failure, a short description
  * @param name
  *   element name of the record
  */
final class XmlChunk extends Writable {
  var status: Int = XmlChunk.Ok
  var offset: Long = 0L
  var length: Long = 0L
  var name: String = ""
  val text: Text = new Text()

  override def write(out: DataOutput): Unit = {
    out.writeInt(status); out.writeLong(offset); out.writeLong(length)
    out.writeUTF(name); text.write(out)
  }

  override def readFields(in: DataInput): Unit = {
    status = in.readInt(); offset = in.readLong(); length = in.readLong()
    name = in.readUTF(); text.readFields(in)
  }
}

object XmlChunk {
  val Ok = 0
  val TooLarge = 1
  val Truncated = 2
  val BadEncoding = 3

  /** A record whose end tag names another record type, or that is cut off by a new record start. */
  val Malformed = 4
}

/** Splits XML files into whole publication records without cutting any record across mappers.
  *
  * Split behaviour: a file is split by bytes as usual (`FileInputFormat`); each split's reader
  * returns exactly the records whose start tag begins inside the split, reading past the split end
  * to finish the last one (see `XmlRecordScanner` for the byte-level rules). A compressed file (any
  * codec known to Hadoop, such as `.gz`) is not splittable and is read whole by one mapper. The
  * charset is the one declared in the file's `<?xml ... encoding="..."?>` header.
  *
  * Configuration: `scholarchain.xml.recordNames` (comma separated element names, default the DBLP
  * record names) and `scholarchain.xml.maxRecordBytes` (default 1 MiB).
  */
final class XmlRecordInputFormat extends FileInputFormat[LongWritable, XmlChunk] {

  override protected def isSplitable(context: JobContext, file: Path): Boolean =
    new CompressionCodecFactory(context.getConfiguration).getCodec(file) == null

  override def createRecordReader(
      split: InputSplit,
      context: TaskAttemptContext
  ): RecordReader[LongWritable, XmlChunk] = new XmlRecordReader
}

object XmlRecordInputFormat {
  val RecordNamesKey = "scholarchain.xml.recordNames"
  val MaxRecordBytesKey = "scholarchain.xml.maxRecordBytes"

  /** How many bytes before its split start a reader scans to learn whether the split starts inside
    * a comment, CDATA section or processing instruction (see `XmlRecordScanner`). Default 8 KiB:
    * the cost is that many extra bytes scanned per split (negligible at the usual 128 MiB split,
    * but it multiplies with the number of splits, so it is kept small).
    */
  val SplitLookbackKey = "scholarchain.xml.splitLookbackBytes"
  val DefaultSplitLookback: Int = 8 * 1024

  def splitLookback(conf: Configuration): Int =
    math.max(0, conf.getInt(SplitLookbackKey, DefaultSplitLookback))

  def recordNames(conf: Configuration): Set[String] =
    Option(conf.get(RecordNamesKey))
      .map(_.split(",").map(_.trim).filter(_.nonEmpty).toSet)
      .getOrElse(DblpRecordParser.RecordNames)

  def maxRecordBytes(conf: Configuration): Int =
    conf.getInt(MaxRecordBytesKey, RunConfig.DefaultMaxRecordBytes)
}

final class XmlRecordReader extends RecordReader[LongWritable, XmlChunk] {
  private var scanner: XmlRecordScanner = _
  private var stream: InputStream = _
  private var charset: Charset = _
  private var limit: Long = 0L
  private var start: Long = 0L
  private var end: Long = 0L
  private val key = new LongWritable()
  private val value = new XmlChunk()

  override def initialize(genericSplit: InputSplit, context: TaskAttemptContext): Unit = {
    val split = genericSplit.asInstanceOf[FileSplit]
    val conf = context.getConfiguration
    val path = split.getPath
    val fs = path.getFileSystem(conf)
    val codec = new CompressionCodecFactory(conf).getCodec(path)
    def open(): InputStream = {
      val raw = fs.open(path)
      if (codec == null) raw else codec.createInputStream(raw)
    }
    charset = {
      val head = open()
      try {
        val buf = new Array[Byte](512)
        var n = 0
        var r = 0
        while (n < buf.length && r >= 0) {
          r = head.read(buf, n, buf.length - n)
          if (r > 0) n += r
        }
        XmlCharset.detect(buf.take(n)) match {
          case Right(cs) => cs
          case Left(why) => throw new IOException(s"$path: $why")
        }
      } finally head.close()
    }
    var scanFrom = 0L
    if (codec == null) {
      start = split.getStart
      end = start + split.getLength
      scanFrom = math.max(0L, start - XmlRecordInputFormat.splitLookback(conf))
      val raw = fs.open(path)
      raw.seek(scanFrom)
      stream = raw
      limit = end
    } else {
      start = 0L
      end = Long.MaxValue
      stream = open()
      limit = Long.MaxValue
    }
    scanner = new XmlRecordScanner(
      stream,
      scanFrom,
      XmlRecordInputFormat.recordNames(conf),
      XmlRecordInputFormat.maxRecordBytes(conf),
      start
    )
  }

  override def nextKeyValue(): Boolean = {
    import ScanResult.*
    scanner.next(limit) match {
      case Found(s, bytes) =>
        key.set(s)
        value.offset = s
        value.length = bytes.length.toLong
        value.name = ""
        XmlCharset.decode(bytes, charset) match {
          case Right(text) => value.status = XmlChunk.Ok; value.text.set(text)
          case Left(why)   => value.status = XmlChunk.BadEncoding; value.text.set(why)
        }
        true
      case TooLarge(s, len, name) =>
        key.set(s); value.status = XmlChunk.TooLarge; value.offset = s; value.length = len
        value.name = name; value.text.set(s"record longer than the limit: $len bytes")
        true
      case Truncated(s, len, name) =>
        key.set(s); value.status = XmlChunk.Truncated; value.offset = s; value.length = len
        value.name = name; value.text.set("input ended inside the record")
        true
      case Malformed(s, len, name, why, head) =>
        key.set(s); value.status = XmlChunk.Malformed; value.offset = s; value.length = len
        value.name = name
        val keyAttr = "key\\s*=\\s*\"([^\"]{1,200})\"".r
          .findFirstMatchIn(new String(head, java.nio.charset.StandardCharsets.ISO_8859_1))
          .map(_.group(1))
        value.text.set(keyAttr.fold(why)(k => s"$why (record key $k)"))
        true
      case EndOfSplit => false
    }
  }

  override def getCurrentKey: LongWritable = key
  override def getCurrentValue: XmlChunk = value

  override def getProgress: Float =
    if (end == Long.MaxValue || end <= start) 0.0f
    else math.min(1.0f, (scanner.position - start).toFloat / (end - start).toFloat)

  override def close(): Unit = if (stream != null) stream.close()
}
