package org.scholarchain.entityresolution.run

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import org.scholarchain.core.Hashing

/** UTF-8 encoding and the `Hashing.textHash` rule for texts of any length a String holds
  * (P15-WO-43).
  *
  * Why: on JDK 17, `String.getBytes(UTF_8)` of a String that holds any char above U+00FF allocates
  * `new byte[length * 3]` (`String.encodeUTF8_UTF16`). That Int product wraps negative past
  * 715,827,882 chars (`NegativeArraySizeException`; experiment B2's `match-candidates.jsonl`), and
  * it exceeds the VM array limit a few chars below that (`OutOfMemoryError`). This object encodes
  * at most [[ChunkChars]] chars per `getBytes` call, so each call allocates at most `3 *
  * ChunkChars` bytes.
  *
  * Results are identical to the whole-text calls. UTF-8 is a concatenation of per-code-point
  * encodings, and `getBytes` replaces an unpaired surrogate with `?`. A chunk never ends just after
  * a high surrogate unless the text ends there, so no surrogate pair is split and no paired
  * surrogate becomes unpaired. `textHash(s)` equals `Hashing.textHash(s)` and `utf8Bytes(s)` equals
  * `s.getBytes(UTF_8)` for every String on which those succeed.
  */
object LargeText {
  val Version = "er-large-text/1"

  /** Chars encoded per `getBytes` call. */
  val ChunkChars: Int = 1 << 20

  /** The longest byte array the VM allocates (`Int.MaxValue` less a few header words). */
  val MaxArrayBytes: Long = Int.MaxValue.toLong - 8L

  /** A text whose UTF-8 bytes do not fit one byte array; thrown instead of a wrapped size. */
  final class TooLarge(message: String) extends RuntimeException(message)

  /** The end (exclusive) of the chunk that starts at `start`. */
  private[entityresolution] def chunkEnd(s: String, start: Int, chunk: Int): Int = {
    var e = if (s.length - start <= chunk) s.length else start + chunk
    while (e < s.length && Character.isHighSurrogate(s.charAt(e - 1))) e += 1
    e
  }

  /** Calls `f` with the UTF-8 bytes of consecutive chunks of `s`, in order. */
  def foreachUtf8Chunk(s: String, chunk: Int = ChunkChars)(f: Array[Byte] => Unit): Unit = {
    require(chunk >= 1, "chunk must be at least 1")
    var i = 0
    while (i < s.length) {
      val e = chunkEnd(s, i, chunk)
      f(s.substring(i, e).getBytes(StandardCharsets.UTF_8))
      i = e
    }
  }

  /** `Hashing.textHash(s)`, computed chunk by chunk. */
  def textHash(s: String, chunk: Int = ChunkChars): String = {
    val md = MessageDigest.getInstance("SHA-256")
    foreachUtf8Chunk(s, chunk)(b => md.update(b))
    "sha256:" + Hashing.hex(md.digest())
  }

  /** The length of `s.getBytes(UTF_8)`, as a Long. */
  def utf8Length(s: String, chunk: Int = ChunkChars): Long = {
    var n = 0L
    foreachUtf8Chunk(s, chunk)(b => n += b.length)
    n
  }

  /** `s.getBytes(UTF_8)`, encoded chunk by chunk into one array of the exact length. Throws
    * [[TooLarge]] when the bytes would exceed `maxBytes` (default: the VM array limit).
    */
  def utf8Bytes(s: String, chunk: Int = ChunkChars, maxBytes: Long = MaxArrayBytes): Array[Byte] = {
    def tooLarge(n: Long) = new TooLarge(
      s"refused: one text needs $n UTF-8 bytes, more than the $maxBytes bytes one array holds ($Version)"
    )
    if (s.length <= chunk) {
      val b = s.getBytes(StandardCharsets.UTF_8)
      if (b.length.toLong > maxBytes) throw tooLarge(b.length.toLong)
      b
    } else {
      val n = utf8Length(s, chunk)
      if (n > maxBytes) throw tooLarge(n)
      val out = new Array[Byte](n.toInt)
      var at = 0
      foreachUtf8Chunk(s, chunk) { b =>
        System.arraycopy(b, 0, out, at, b.length)
        at += b.length
      }
      if (at != out.length) throw new IllegalStateException(s"encoded $at of $n bytes ($Version)")
      out
    }
  }
}
