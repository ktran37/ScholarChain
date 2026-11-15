package org.scholarchain.services.http

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.{CodingErrorAction, StandardCharsets}

import scala.util.Try

/** Strict path and query handling. A path is split on `/` BEFORE decoding, so an ID holding an
  * encoded `/` (`dblp%3Aconf%2Fdac%2F1995`) stays one segment.
  */
object Paths {

  private def utf8(bytes: Array[Byte]): Option[String] =
    Try(
      StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString
    ).toOption

  private def unreserved(c: Char): Boolean =
    (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || "-._~".indexOf(
      c
    ) >= 0

  /** RFC 3986 percent-encoding of one segment (unreserved characters kept). */
  def encode(segment: String): String =
    segment
      .getBytes(StandardCharsets.UTF_8)
      .map(b =>
        if (unreserved((b & 0xff).toChar)) (b & 0xff).toChar.toString else f"%%${b & 0xff}%02X"
      )
      .mkString

  /** Strict percent-decoding (UTF-8); `plusIsSpace` for query strings. `None` when a `%` is not
    * followed by two hex digits, when a raw non-ASCII character appears, or when the bytes are not
    * UTF-8.
    */
  def decode(s: String, plusIsSpace: Boolean = false): Option[String] = {
    val out = new ByteArrayOutputStream()
    var i = 0
    var ok = true
    while (ok && i < s.length) {
      val c = s.charAt(i)
      if (c == '%') {
        val hi = if (i + 1 < s.length) Character.digit(s.charAt(i + 1), 16) else -1
        val lo = if (i + 2 < s.length) Character.digit(s.charAt(i + 2), 16) else -1
        if (hi >= 0 && lo >= 0) { out.write(hi * 16 + lo); i += 3 }
        else ok = false
      } else if (c == '+' && plusIsSpace) { out.write(' '); i += 1 }
      else if (c < 0x80) { out.write(c.toInt); i += 1 }
      else ok = false
    }
    if (ok) utf8(out.toByteArray) else None
  }

  /** `None` when the raw path is malformed. */
  def segments(rawPath: String): Option[Vector[String]] = {
    val parts = rawPath.split("/", -1).toVector.drop(1)
    // a trailing slash is not a different route: "/healthz/" is "/healthz"
    val trimmed = if (parts.lastOption.contains("") && parts.size > 1) parts.dropRight(1) else parts
    val decoded = trimmed.map(decode(_))
    Option.when(decoded.forall(_.isDefined) && rawPath.startsWith("/"))(decoded.flatten)
  }

  /** Query parameters, each name to its values in order; `None` when malformed. */
  def query(raw: Option[String]): Option[Map[String, Vector[String]]] =
    raw.filter(_.nonEmpty) match {
      case None    => Some(Map.empty)
      case Some(q) =>
        val pairs = q.split("&", -1).toVector.filter(_.nonEmpty).map { p =>
          val (k, v) = p.indexOf('=') match {
            case -1 => (p, "")
            case n  => (p.substring(0, n), p.substring(n + 1))
          }
          for {
            dk <- decode(k, plusIsSpace = true); dv <- decode(v, plusIsSpace = true)
          } yield dk -> dv
        }
        Option.when(pairs.forall(_.isDefined))(
          pairs.flatten.groupBy(_._1).map((k, vs) => k -> vs.map(_._2))
        )
    }
}
