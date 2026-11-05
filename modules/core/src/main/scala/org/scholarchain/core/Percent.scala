package org.scholarchain.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.{CharacterCodingException, CodingErrorAction, StandardCharsets}

/** Percent-encoding of the ID value alphabet. The alphabet is `[A-Za-z0-9]` plus
  * `._~:/()<>;+@=*'&!$-`; every other UTF-8 byte is written as `%XX` (upper-case hex). An encoded
  * value is canonical only if it is exactly what `encode` produces, so one source ID has one ID.
  */
private[core] object Percent {

  private val Keep = "._~:/()<>;+@=*'&!$-"

  def encode(s: String): String = {
    val sb = new StringBuilder
    s.getBytes(StandardCharsets.UTF_8).foreach { b =>
      val c = (b & 0xff).toChar
      if (b >= 0 && (c.isLetterOrDigit || Keep.indexOf(c) >= 0)) sb.append(c)
      else sb.append(f"%%${b & 0xff}%02X")
    }
    sb.toString
  }

  /** True if `s` has no unpaired surrogate. `String.getBytes(UTF_8)` silently turns an unpaired
    * surrogate into `?`, so a text that fails this check must be rejected before it is encoded,
    * decoded, or hashed: otherwise it would share an ID with a real `?`.
    */
  def isWellFormed(s: String): Boolean = {
    var i = 0
    var well = true
    while (well && i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 2
        else well = false
      } else if (Character.isLowSurrogate(c)) well = false
      else i += 1
    }
    well
  }

  /** ASCII hexadecimal digit value, or -1. (`Character.digit` also accepts Unicode digits, such as
    * the fullwidth `４１`, which must not decode.)
    */
  private def hexValue(c: Char): Int =
    if (c >= '0' && c <= '9') c - '0'
    else if (c >= 'a' && c <= 'f') c - 'a' + 10
    else if (c >= 'A' && c <= 'F') c - 'A' + 10
    else -1

  /** Decodes `%XX` sequences once (ASCII hex digits of either case) and reads the bytes as strict
    * UTF-8. Returns `None` for a malformed sequence, a non-ASCII digit, an unpaired surrogate, or
    * invalid UTF-8.
    */
  def decode(s: String): Option[String] = {
    val out = new ByteArrayOutputStream
    var i = 0
    var well = isWellFormed(s)
    while (well && i < s.length) {
      val c = s.charAt(i)
      if (c == '%') {
        val hi = if (i + 2 < s.length) hexValue(s.charAt(i + 1)) else -1
        val lo = if (i + 2 < s.length) hexValue(s.charAt(i + 2)) else -1
        if (hi >= 0 && lo >= 0) {
          out.write(hi * 16 + lo)
          i += 3
        } else well = false
      } else {
        val end = if (Character.isHighSurrogate(c)) i + 2 else i + 1
        out.write(s.substring(i, end).getBytes(StandardCharsets.UTF_8))
        i = end
      }
    }
    if (!well) None
    else {
      val decoder = StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      try Some(decoder.decode(ByteBuffer.wrap(out.toByteArray)).toString)
      catch { case _: CharacterCodingException => None }
    }
  }

  /** True if `encoded` decodes and re-encodes to itself. */
  def isCanonical(encoded: String): Boolean = decode(encoded).exists(encode(_) == encoded)
}
