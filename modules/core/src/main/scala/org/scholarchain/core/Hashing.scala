package org.scholarchain.core

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** The one hash construction behind every hashed stable ID.
  *
  * {{{
  * enc(s)            = uint32_big_endian(byteLength(utf8(s))) ++ utf8(s)
  * hash32(tag, p1..pn) = lowercase_hex(first 16 bytes of SHA-256(enc(tag) ++ enc(p1) ++ ... ++ enc(pn))) // 32 hex chars
  * textHash(t)         = "sha256:" ++ lowercase_hex(SHA-256(utf8(t)))                                      // 64 hex chars
  * }}}
  *
  * Every part is length-prefixed, so ("ab", "c") and ("a", "bc") hash differently. The `tag` names
  * the formula and its version (for example `coauthor-edge/v1`), so two formulas never share a hash
  * even over the same parts. Output depends only on the arguments: no clock, no randomness.
  */
object Hashing {

  private val HexDigits: Array[Char] = "0123456789abcdef".toCharArray

  def hex(bytes: Array[Byte]): String = {
    val out = new Array[Char](bytes.length * 2)
    var i = 0
    while (i < bytes.length) {
      val b = bytes(i) & 0xff
      out(2 * i) = HexDigits(b >>> 4)
      out(2 * i + 1) = HexDigits(b & 0x0f)
      i += 1
    }
    new String(out)
  }

  def hash32(tag: String, parts: String*): String = {
    val md = MessageDigest.getInstance("SHA-256")
    def put(s: String): Unit = {
      val bytes = s.getBytes(StandardCharsets.UTF_8)
      md.update(ByteBuffer.allocate(4).putInt(bytes.length).array())
      md.update(bytes)
    }
    put(tag)
    parts.foreach(put)
    hex(md.digest().take(16))
  }

  /** `sha256:` followed by the 64-character lowercase hex SHA-256 of the UTF-8 bytes of `text`. */
  def textHash(text: String): String = {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
    "sha256:" + hex(digest)
  }
}
