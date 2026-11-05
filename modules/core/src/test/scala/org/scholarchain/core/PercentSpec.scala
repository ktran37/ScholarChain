package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Percent-decoding is strict: ASCII hex digits only, and no lone surrogate is silently turned into
  * `?`. (`Character.digit` accepts Unicode digits, so a naive decoder reads the fullwidth `%４１` as
  * `A`.)
  */
class PercentSpec extends FunSuite with TestSupport {

  test("decode reads ASCII hex digits of either case") {
    assertEquals(Percent.decode("%41"), Some("A"))
    assertEquals(Percent.decode("%4a"), Some("J"))
    assertEquals(Percent.decode("%4A"), Some("J"))
    assertEquals(Percent.decode("a%2Cb"), Some("a,b"))
    assertEquals(Percent.decode("%F0%9F%98%80"), Some("😀"))
    assertEquals(Percent.decode("plain"), Some("plain"))
  }

  test("decode rejects hex digits that are not ASCII") {
    // U+FF14 U+FF11 fullwidth 4 and 1; U+0664 U+0661 Arabic-Indic 4 and 1.
    assertEquals(Percent.decode("%４１"), None)
    assertEquals(Percent.decode("%٤١"), None)
    assertEquals(Percent.decode("%4１"), None)
    assertEquals(Percent.decode("%４" + "1"), None)
  }

  test("decode rejects short, non-hex, and truncated sequences") {
    Seq("%", "%4", "a%", "a%4", "%G1", "%4G", "%+1", "% 1", "%%41").foreach { s =>
      assertEquals(Percent.decode(s), None, s)
    }
  }

  test("decode rejects invalid UTF-8") {
    assertEquals(Percent.decode("%ff"), None)
    assertEquals(Percent.decode("%C3"), None)
    assertEquals(Percent.decode("%C3%A9"), Some("é"))
  }

  test("decode rejects a lone surrogate instead of turning it into ?") {
    assertEquals(Percent.decode("\uD800"), None)
    assertEquals(Percent.decode("a\uDC00b"), None)
    assertEquals(Percent.decode("\uD800a"), None)
    assertEquals(Percent.decode("\uDC00\uD800"), None)
    assertEquals(Percent.decode("x\uD83D"), None)
  }

  test("decode keeps a valid surrogate pair") {
    assertEquals(Percent.decode("😀"), Some("😀"))
    assertEquals(Percent.decode("a😀b"), Some("a😀b"))
  }

  test("isWellFormed is true exactly when there is no unpaired surrogate") {
    assert(Percent.isWellFormed(""))
    assert(Percent.isWellFormed("abc é 😀"))
    assert(!Percent.isWellFormed("\uD800"))
    assert(!Percent.isWellFormed("\uDC00"))
    assert(!Percent.isWellFormed("\uDC00\uD800"))
    assert(!Percent.isWellFormed("a\uD800"))
  }

  test("a DOI with a non-ASCII percent digit or a lone surrogate is rejected") {
    assertEquals(codeOf(Doi.canonical("10.1234/%４１")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234/a\uD800")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234/a\uDC00b")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("doi", "10.1234/%４１")), MALFORMED_ID)
  }

  test("a source ID with a lone surrogate is rejected, not encoded as %3F") {
    assertEquals(codeOf(StableIds.workId("dblp", "a\uD800b")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("dblp", "\uDC00")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.identityId("anchor\uD800")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workIdFromTitle("title\uD800", None, "author")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.snapshotId(SourceType.DBLP, "v\uD800")), MALFORMED_ID)
    // The silent collision the check prevents: '?' and a lone surrogate used to share an ID.
    assertEquals(ok(StableIds.workId("dblp", "a?b")), "dblp:a%3Fb")
  }

  test("a valid non-BMP source ID is encoded as its four UTF-8 bytes") {
    assertEquals(ok(StableIds.workId("dblp", "😀")), "dblp:%F0%9F%98%80")
    assert(IdFormat.isWorkId("dblp:%F0%9F%98%80"))
  }
}
