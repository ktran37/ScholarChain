package org.scholarchain.hadoop

import java.io.{ByteArrayOutputStream, InputStream}
import java.nio.ByteBuffer
import java.nio.charset.{CharacterCodingException, Charset, CodingErrorAction, StandardCharsets}

/** A byte stream with look-ahead and an absolute position. */
final class PeekStream(in: InputStream, startOffset: Long) {
  private val buf = new Array[Byte](1 << 16)
  private var len = 0
  private var off = 0
  private var eof = false

  /** Absolute file offset of the next byte. */
  var pos: Long = startOffset

  private def fill(need: Int): Unit =
    while (len - off < need && !eof) {
      if (off > 0) {
        System.arraycopy(buf, off, buf, 0, len - off)
        len -= off
        off = 0
      }
      val n = in.read(buf, len, buf.length - len)
      if (n < 0) eof = true else len += n
    }

  /** The byte `k` ahead (0 = next), or -1 at end of input. `k` must be below `PeekStream.MaxLook`
    * (enforced: a larger look-ahead could wait forever on a full buffer).
    */
  def peek(k: Int): Int = {
    require(k >= 0 && k < PeekStream.MaxLook, s"look-ahead $k outside [0, ${PeekStream.MaxLook})")
    fill(k + 1)
    if (len - off > k) buf(off + k) & 0xff else -1
  }

  /** Consumes and returns the next byte, or -1. */
  def read(): Int = {
    val b = peek(0)
    if (b >= 0) { off += 1; pos += 1 }
    b
  }
}

object PeekStream {

  /** Hard look-ahead bound; far below the 64 KiB buffer. */
  val MaxLook: Int = 4096
}

/** Result of asking the scanner for the next record. */
sealed trait ScanResult
object ScanResult {

  /** A complete record: its start offset and raw bytes (start tag to end tag inclusive). */
  final case class Found(start: Long, bytes: Array[Byte]) extends ScanResult

  /** A record longer than the limit: only its start offset, name and byte length are kept. */
  final case class TooLarge(start: Long, length: Long, name: String) extends ScanResult

  /** The input ended inside a record. */
  final case class Truncated(start: Long, length: Long, name: String) extends ScanResult

  /** A record that cannot be well formed at byte level: its end tag names another record type, or a
    * new record starts before it ended. Only the start offset, consumed byte length, name, a reason
    * and the first (at most 400) bytes are kept. Scanning resumes right after the offending end
    * tag, or AT the nested record start, so the following record is not lost.
    */
  final case class Malformed(
      start: Long,
      length: Long,
      name: String,
      reason: String,
      head: Array[Byte]
  ) extends ScanResult

  /** No further record starts before the split limit. */
  case object EndOfSplit extends ScanResult
}

/** Finds complete XML publication records in a byte stream, exactly once, at byte level.
  *
  * Rules (the reader contract, tested at every split offset):
  *   - A record starts at a `<` followed by one of `names` and then whitespace, `>` or `/`
  *     (`<article` is not `<articles`, `<book` is not `<booktitle`). The start tag may carry
  *     attributes (a `>` inside a quoted attribute value does not end the tag). A start tag ending
  *     in `/>` is a complete empty record.
  *   - It ends at the first `</name` followed by optional whitespace and `>`. Records do not nest.
  *   - A record belongs to the split that contains the offset of its `<`. `next(limit)` returns a
  *     record only if that offset is below `limit` (the split end); a record may run past `limit`.
  *   - The previous record's end tag and the next record's start tag may share a line (`</a><b
  *     ...>`); text, comments-free whitespace and the root element between records are skipped.
  *   - Bytes are cut at ASCII tag boundaries and decoded afterwards with the file's declared
  *     charset (see `XmlCharset`), so a multi-byte character is never cut.
  *   - A record longer than `maxRecordBytes` is reported as `TooLarge` without buffering it.
  *   - Comments `<!-- -->`, CDATA sections `<![CDATA[ ]]>` and processing instructions `<? ?>` are
  *     markup, not records: a `<article` or `</article` inside one, between records or inside a
  *     record, is text. The state is one constant-size flag (which construct, and a run counter for
  *     its terminator `-->`, `]]>` or `?>`); nothing is buffered outside a record.
  *   - Inside a record, an end tag `</other>` of a DIFFERENT record name, or the start of a new
  *     record (`<name` + boundary), makes the record `Malformed`. Scanning resumes after that end
  *     tag, or at the nested record start, so the next valid record is returned.
  *
  * Split boundaries and markup. Ownership is by the offset of the record-start `<`. A split that
  * starts inside a comment, CDATA section or processing instruction cannot know that from its own
  * bytes, so the reader starts scanning `ownFrom - lookback` bytes earlier (`ownFrom` is the split
  * start; `XmlRecordInputFormat` passes a lookback of 8 KiB by default). Everything that starts
  * before `ownFrom` is read for its markup state and then discarded (a record that starts before
  * `ownFrom` belongs to the previous split). Limit: markup that began more than `lookback` bytes
  * before a split start is not seen, and a record-like tag inside such a very long comment, CDATA
  * section or PI after the boundary can still be taken as a record. DBLP data has no such markup. A
  * construct that ends beyond the split end is scanned to its end before the split stops.
  */
final class XmlRecordScanner(
    in: InputStream,
    startOffset: Long,
    names: Set[String],
    maxRecordBytes: Int,
    ownFrom: Long = Long.MinValue
) {
  import ScanResult.*

  private val s = new PeekStream(in, startOffset)
  private val own: Long = if (ownFrom == Long.MinValue) startOffset else ownFrom
  private val CdataTail = "[CDATA[".getBytes(StandardCharsets.US_ASCII)

  // markup kinds
  private val NoMarkup = 0
  private val Comment = 1
  private val Cdata = 2
  private val Pi = 3

  /** The markup construct that starts at the `<` under the cursor, if any. */
  private def markupAt(): Int =
    if (s.peek(1) == '?') Pi
    else if (s.peek(1) == '!') {
      if (s.peek(2) == '-' && s.peek(3) == '-') Comment
      else if (matchesAt(2, CdataTail)) Cdata
      else NoMarkup
    } else NoMarkup

  /** Consumes the opener and then everything through the terminator of `kind` using `rd`. Returns
    * false if the input ended first.
    */
  private def consumeMarkup(kind: Int, rd: () => Int): Boolean = {
    val openLen = kind match { case Comment => 4; case Cdata => 9; case _ => 2 }
    var i = 0
    while (i < openLen) { rd(); i += 1 }
    val (term, need) = kind match {
      case Comment => ('-'.toInt, 2)
      case Cdata   => (']'.toInt, 2)
      case _       => ('?'.toInt, 1)
    }
    var run = 0
    var ended = false
    var eof = false
    while (!ended && !eof) {
      val b = rd()
      if (b < 0) eof = true
      else if (b == term) run += 1
      else if (b == '>' && run >= need) ended = true
      else run = 0
    }
    ended
  }

  /** Absolute offset of the next unread byte (for progress). */
  def position: Long = s.pos

  private val nameBytes: Vector[(String, Array[Byte])] =
    names.toVector.sorted.map(n => n -> n.getBytes(StandardCharsets.US_ASCII))

  private def isSpace(b: Int): Boolean = b == 0x20 || b == 0x09 || b == 0x0a || b == 0x0d

  private def startNameAt(): Option[String] =
    nameBytes.collectFirst {
      case (n, nb) if matchesAt(1, nb) && boundary(1 + nb.length) => n
    }

  private def matchesAt(from: Int, nb: Array[Byte]): Boolean = {
    var i = 0
    while (i < nb.length && s.peek(from + i) == (nb(i) & 0xff)) i += 1
    i == nb.length
  }

  private def boundary(k: Int): Boolean = {
    val c = s.peek(k)
    isSpace(c) || c == '>' || c == '/'
  }

  /** The next record whose start offset is below `limit`. */
  def next(limit: Long): ScanResult = {
    var result: ScanResult = EndOfSplit
    var done = false
    while (!done) {
      val b = s.peek(0)
      if (b < 0 || s.pos >= limit) done = true
      else if (b == '<') {
        val kind = markupAt()
        if (kind != NoMarkup) consumeMarkup(kind, () => s.read())
        else
          startNameAt() match {
            case Some(name) =>
              val r = readRecord(name)
              // a record that starts before `own` belongs to the previous split: read for state only
              if (recordStart(r) >= own) { result = r; done = true }
            case None => s.read()
          }
      } else s.read()
    }
    result
  }

  private def recordStart(r: ScanResult): Long = r match {
    case Found(st, _)              => st
    case TooLarge(st, _, _)        => st
    case Truncated(st, _, _)       => st
    case Malformed(st, _, _, _, _) => st
    case EndOfSplit                => Long.MaxValue
  }

  private def readRecord(name: String): ScanResult = {
    val start = s.pos
    val out = new ByteArrayOutputStream()
    var total = 0L
    def take(): Int = {
      val b = s.read()
      if (b >= 0) { total += 1; if (total <= maxRecordBytes) out.write(b) }
      b
    }
    // start tag, honouring quoted attribute values
    var quote = -1
    var closed = false
    var selfClosing = false
    var prev = -1
    var eof = false
    while (!closed && !eof) {
      val b = take()
      if (b < 0) eof = true
      else {
        if (quote >= 0) { if (b == quote) quote = -1 }
        else if (b == '"' || b == '\'') quote = b
        else if (b == '>') { closed = true; selfClosing = prev == '/' }
        prev = b
      }
    }
    var ended = selfClosing
    val nb = name.getBytes(StandardCharsets.US_ASCII)
    var malformed: Option[String] = None
    while (!ended && !eof && malformed.isEmpty) {
      val b = s.peek(0)
      if (b < 0) eof = true
      else if (b == '<') {
        val kind = markupAt()
        if (kind != NoMarkup) { if (!consumeMarkup(kind, () => take())) eof = true }
        else if (s.peek(1) == '/') {
          if (matchesAt(2, nb) && endTagAt(2 + nb.length)) {
            var c = take()
            while (c != '>' && c >= 0) c = take()
            ended = true
          } else
            nameBytes.collectFirst {
              case (other, ob) if matchesAt(2, ob) && endTagAt(2 + ob.length) => other
            } match {
              case Some(other) =>
                var c = take()
                while (c != '>' && c >= 0) c = take()
                malformed = Some(s"end tag </$other> does not match the open <$name>")
              case None => take()
            }
        } else
          startNameAt() match {
            case Some(other) =>
              malformed = Some(s"record start <$other> before the end of the open <$name>")
            case None => take()
          }
      } else take()
    }
    malformed match {
      case Some(why) => Malformed(start, total, name, why, out.toByteArray.take(400))
      case None      =>
        if (!ended) Truncated(start, total, name)
        else if (total > maxRecordBytes) TooLarge(start, total, name)
        else Found(start, out.toByteArray)
    }
  }

  /** True if, from look-ahead index `k`, only whitespace precedes `>`. The look-ahead is bounded by
    * `PeekStream.MaxLook`: an end tag padded with more whitespace than that is not recognised as an
    * end tag, so the record keeps growing until the size limit (`TooLarge`) or end of input
    * (`Truncated`) rejects it. It never waits on a full buffer.
    */
  private def endTagAt(k: Int): Boolean = {
    var j = k
    while (j < PeekStream.MaxLook - 1 && isSpace(s.peek(j))) j += 1
    j < PeekStream.MaxLook && s.peek(j) == '>'
  }
}

/** Declared charset of an XML file, read from its first bytes. */
object XmlCharset {
  private val Decl = "<\\?xml[^>]*?encoding\\s*=\\s*[\"']([A-Za-z0-9._-]+)[\"']".r

  /** UTF-8 when there is no declaration. Fails for a charset that is unknown or is not an ASCII
    * superset (UTF-16/32): byte-level tag scanning needs ASCII-compatible bytes.
    */
  def detect(head: Array[Byte]): Either[String, Charset] =
    wideEncoding(head) match {
      case Some(why) => Left(why)
      case None      => detectDeclared(head)
    }

  private def b(head: Array[Byte], i: Int): Int = if (i < head.length) head(i) & 0xff else -1

  /** UTF-16 / UTF-32 by byte order mark, or by the NUL-padded `<?` / `<` of a file without a mark
    * (the XML spec's autodetection table). The scanner is ASCII-compatible by design and cannot
    * read these, so they are refused with an explicit `BAD_ENCODING` reason instead of being
    * scanned as UTF-8 (which would find no record and yield zero records without an error).
    */
  private def wideEncoding(head: Array[Byte]): Option[String] = {
    val (b0, b1, b2, b3) = (b(head, 0), b(head, 1), b(head, 2), b(head, 3))
    val name =
      if (b0 == 0xff && b1 == 0xfe && b2 == 0 && b3 == 0) Some("UTF-32LE (byte order mark)")
      else if (b0 == 0 && b1 == 0 && b2 == 0xfe && b3 == 0xff) Some("UTF-32BE (byte order mark)")
      else if (b0 == 0xff && b1 == 0xfe) Some("UTF-16LE (byte order mark)")
      else if (b0 == 0xfe && b1 == 0xff) Some("UTF-16BE (byte order mark)")
      else if (b0 == '<' && b1 == 0 && b2 == 0 && b3 == 0) Some("UTF-32LE (no mark)")
      else if (b0 == 0 && b1 == 0 && b2 == 0 && b3 == '<') Some("UTF-32BE (no mark)")
      else if (b0 == '<' && b1 == 0 && b2 == '?' && b3 == 0) Some("UTF-16LE (no mark)")
      else if (b0 == 0 && b1 == '<' && b2 == 0 && b3 == '?') Some("UTF-16BE (no mark)")
      else None
    name.map(n => s"BAD_ENCODING: $n, not ASCII compatible; the byte-level scanner cannot read it")
  }

  private def detectDeclared(head: Array[Byte]): Either[String, Charset] = {
    val text = new String(head.take(512), StandardCharsets.ISO_8859_1)
    val declared = Decl.findFirstMatchIn(text).map(_.group(1))
    declared match {
      case None     => Right(StandardCharsets.UTF_8)
      case Some(nm) =>
        try {
          val cs = Charset.forName(nm)
          val probe = "<article key=\"a/b\">".getBytes(cs)
          if (probe.sameElements("<article key=\"a/b\">".getBytes(StandardCharsets.US_ASCII)))
            Right(cs)
          else Left(s"charset $nm is not ASCII compatible")
        } catch {
          case _: IllegalArgumentException => Left(s"unknown charset $nm")
        }
    }
  }

  /** Strict decoding: malformed input is an error, never a replacement character. */
  def decode(bytes: Array[Byte], cs: Charset): Either[String, String] =
    try
      Right(
        cs.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString
      )
    catch { case e: CharacterCodingException => Left(e.getClass.getSimpleName) }
}
