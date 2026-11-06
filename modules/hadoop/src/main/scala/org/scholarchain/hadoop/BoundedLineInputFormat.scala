package org.scholarchain.hadoop

import java.io.InputStream

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.io.compress.CompressionCodecFactory
import org.apache.hadoop.mapreduce.{InputSplit, JobContext, RecordReader, TaskAttemptContext}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}
import org.apache.hadoop.util.LineReader

/** JSON-lines input with a bounded line length.
  *
  * Hadoop's `LineRecordReader` with `mapreduce.input.linerecordreader.line.maxlength` SKIPS a
  * longer line without telling anyone (a silent drop). This reader keeps the same split rules (a
  * split that does not start at 0 skips its first, partial line; a split reads every line that
  * starts at or before its end) and the same property name, but hands an over-long line to the
  * mapper as an `XmlChunk` with status `TooLarge` (key = byte offset of the line, `length` = the
  * bytes the line occupies, `text` = a description) so the mapper writes a `RECORD_TOO_LARGE`
  * reject. At most `maxLineBytes + 1` bytes of a line are ever buffered. A compressed file is read
  * whole by one mapper (no splits).
  */
final class BoundedLineInputFormat extends FileInputFormat[LongWritable, XmlChunk] {
  override protected def isSplitable(context: JobContext, file: Path): Boolean =
    new CompressionCodecFactory(context.getConfiguration).getCodec(file) == null

  override def createRecordReader(
      split: InputSplit,
      context: TaskAttemptContext
  ): RecordReader[LongWritable, XmlChunk] = new BoundedLineReader
}

object BoundedLineInputFormat {

  /** The Hadoop property name, so one setting governs the job. */
  val MaxLineBytesKey = "mapreduce.input.linerecordreader.line.maxlength"

  /** Lines may be larger than XML records (OpenAlex abstracts); 8 times the record limit. */
  def defaultMaxLineBytes(rc: RunConfig): Int =
    math.min(Int.MaxValue / 2L, rc.maxRecordBytes.toLong * 8L).toInt

  def maxLineBytes(conf: Configuration): Int =
    conf.getInt(MaxLineBytesKey, RunConfig.DefaultMaxRecordBytes * 8)
}

object BoundedLineReader {

  /** True if the first `len` bytes start with the UTF-8 byte order mark EF BB BF. */
  def startsWithBom(bytes: Array[Byte], len: Int): Boolean =
    len >= 3 && bytes(0) == 0xef.toByte && bytes(1) == 0xbb.toByte && bytes(2) == 0xbf.toByte

  /** True if the first `len` bytes are well-formed UTF-8 (no replacement, no overlong forms). */
  def validUtf8(bytes: Array[Byte], len: Int): Boolean =
    try {
      java.nio.charset.StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        .decode(java.nio.ByteBuffer.wrap(bytes, 0, len))
      true
    } catch { case _: java.nio.charset.CharacterCodingException => false }
}

final class BoundedLineReader extends RecordReader[LongWritable, XmlChunk] {
  private var in: LineReader = _
  private var stream: InputStream = _
  private var compressed = false
  private var start = 0L
  private var pos = 0L
  private var end = 0L
  private var maxLine = 0
  private val key = new LongWritable()
  private val value = new XmlChunk()
  private val buf = new Text()

  // `LineReader.readLine` may stop in the middle of a line once `maxBytesToConsume` is reached, so a
  // line that crosses the split end would be cut. Whole lines are always read (the split end is
  // checked between lines), and an over-long line is not buffered beyond the limit anyway.
  private val WholeLine = Int.MaxValue

  override def initialize(genericSplit: InputSplit, context: TaskAttemptContext): Unit = {
    val split = genericSplit.asInstanceOf[FileSplit]
    val conf = context.getConfiguration
    maxLine = BoundedLineInputFormat.maxLineBytes(conf)
    val path = split.getPath
    val fs = path.getFileSystem(conf)
    val codec = new CompressionCodecFactory(conf).getCodec(path)
    val raw = fs.open(path)
    compressed = codec != null
    start = split.getStart
    end = start + split.getLength
    if (compressed) {
      stream = codec.createInputStream(raw)
      start = 0L
      end = Long.MaxValue
    } else {
      raw.seek(start)
      stream = raw
    }
    in = new LineReader(stream, conf)
    // a split that does not start at 0 skips its first (partial) line: the previous split reads it
    if (start != 0L) start += in.readLine(new Text(), 0, WholeLine)
    pos = start
  }

  override def nextKeyValue(): Boolean =
    if (pos > end) false
    else {
      // read one byte beyond the limit so that "longer than the limit" is exact
      val consumed = in.readLine(buf, maxLine + 1, WholeLine)
      if (consumed == 0) false
      else {
        key.set(pos)
        value.offset = pos
        value.length = consumed.toLong
        value.name = "line"
        if (buf.getLength > maxLine) {
          value.status = XmlChunk.TooLarge
          value.text.set(s"line longer than $maxLine bytes ($consumed bytes with its terminator)")
        } else if (!BoundedLineReader.validUtf8(buf.getBytes, buf.getLength)) {
          // strict decoding: Hadoop's Text.toString would replace bad bytes with U+FFFD silently
          value.status = XmlChunk.BadEncoding
          value.text.set(s"line is not valid UTF-8 ($consumed bytes with its terminator)")
        } else {
          value.status = XmlChunk.Ok
          // A UTF-8 byte order mark at the very start of the file is not part of the first line's
          // JSON; it is stripped (the byte offsets and `length` still count it).
          val skip =
            if (pos == 0L && BoundedLineReader.startsWithBom(buf.getBytes, buf.getLength)) 3
            else 0
          value.text.set(buf.getBytes, skip, buf.getLength - skip)
        }
        pos += consumed
        true
      }
    }

  override def getCurrentKey: LongWritable = key
  override def getCurrentValue: XmlChunk = value
  override def getProgress: Float =
    if (compressed || end <= start) 0.0f
    else math.min(1.0f, (pos - start).toFloat / (end - start).toFloat)
  override def close(): Unit = if (stream != null) stream.close()
}
