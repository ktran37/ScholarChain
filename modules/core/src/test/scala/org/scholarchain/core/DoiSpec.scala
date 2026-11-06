package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** The one DOI canonicalizer: strip a doi.org URL prefix, percent-decode once, lower-case with
  * `Locale.ROOT`, and require the shape `10.<4-9 digits>/<non-blank suffix without whitespace>`.
  *
  * Every invisible, control, separator or non-ASCII character is built from its code point with
  * `ch(0x....)`, so this source file is pure ASCII and no editor or formatter can alter it.
  */
class DoiSpec extends FunSuite with TestSupport {

  /** The one-character string for a BMP code point. */
  private def ch(cp: Int): String = String.valueOf(cp.toChar)

  private val Nul = ch(0x0000)
  private val Nbsp = ch(0x00a0)
  private val Eacute = ch(0x00e9)
  private val LineSep = ch(0x2028)
  private val Ideographic = ch(0x3000)
  private val ZeroWidth = ch(0x200b)

  test("canonical form is the bare, decoded, lower-case DOI") {
    assertEquals(ok(Doi.canonical("10.1234/EXAMPLE")), "10.1234/example")
    assertEquals(ok(Doi.canonical("10.1002/%28SICI%29")), "10.1002/(sici)")
    assertEquals(ok(Doi.canonical("https://doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("http://doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("https://dx.doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical("http://dx.doi.org/10.1234/Ex")), "10.1234/ex")
    assertEquals(ok(Doi.canonical(" \tHTTPS://DX.DOI.ORG/10.1234/Ex\n")), "10.1234/ex")
  }

  test("decoding happens once, and a DOI that still contains % afterwards is rejected") {
    assertEquals(ok(Doi.canonical("10.1234/a%2Cb")), "10.1234/a,b")
    assertEquals(codeOf(Doi.canonical("10.1234/a%25b")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234/%2541")), MALFORMED_ID)
  }

  test("registrant length boundaries: 4 and 9 digits accepted, 3 and 10 rejected") {
    assertEquals(ok(Doi.canonical("10.1234/x")), "10.1234/x")
    assertEquals(ok(Doi.canonical("10.123456789/x")), "10.123456789/x")
    assertEquals(codeOf(Doi.canonical("10.123/x")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234567890/x")), MALFORMED_ID)
  }

  test("other malformed DOIs are rejected") {
    Seq(
      "",
      " ",
      "x",
      "10.1234",
      "10.1234/",
      "11.1234/x",
      "10.1234/a b",
      "10.1234/a%20b",
      "10.1234/%zz",
      "10.1234/%f",
      "10.1234/%ff",
      "10.1234/a%25b",
      "https://example.org/10.1234/x",
      // The `doi:` prefix is stripped once, and only that prefix.
      "doi:",
      "DOI:",
      "doi:doi:10.1234/x",
      "doi:https://doi.org/10.1234/x",
      "doi: 10.1234/x",
      "doi:11.1234/x",
      "doi:10.1234/",
      "doi:10.1234/a%25b"
    ).foreach(d => assertEquals(codeOf(Doi.canonical(d)), MALFORMED_ID, d))
    assertEquals(codeOf(Doi.canonical(null)), MALFORMED_ID)
  }

  // Real OpenAlex form: datasets/samples/openalex/openalex-works-sample.jsonl line 1,
  // locations[0].id (and primary_location.id) is the string below.
  private val RealDoi = "10.1145/337292.337434"

  test("a leading doi: prefix, in any case and after trimming, is stripped (decision D1)") {
    Seq(
      "doi:10.1145/337292.337434",
      "DOI:10.1145/337292.337434",
      "Doi:10.1145/337292.337434",
      "  doi:10.1145/337292.337434\n",
      "doi:10.1145/337292.337434".toUpperCase
    ).foreach(raw => assertEquals(ok(Doi.canonical(raw)), RealDoi, raw))
    assertEquals(ok(Doi.canonical("doi:10.1002/%28SICI%291097")), "10.1002/(sici)1097")
  }

  test("every accepted spelling of one DOI canonicalizes to the same bare DOI") {
    val spellings = Seq(
      RealDoi,
      s"doi:$RealDoi",
      s"DOI:$RealDoi",
      s"https://doi.org/$RealDoi",
      s"http://dx.doi.org/$RealDoi",
      RealDoi.toUpperCase
    )
    assertEquals(spellings.map(s => ok(Doi.canonical(s))).distinct, Seq(RealDoi))
  }

  test("isCanonical accepts only the canonical form") {
    assert(Doi.isCanonical("10.1234/example"))
    assert(Doi.isCanonical("10.1002/(sici)1097"))
    assert(!Doi.isCanonical("10.1234/EXAMPLE"))
    assert(!Doi.isCanonical("https://doi.org/10.1234/example"))
    assert(!Doi.isCanonical("10.1002/%28sici%29"))
    assert(!Doi.isCanonical("doi:10.1234/example"))
    assert(!Doi.isCanonical("DOI:10.1234/example"))
    assert(!Doi.isCanonical(""))
    assert(!Doi.isCanonical(null))
  }

  test("control (Cc) and invisible format (Cf) characters are rejected, raw or percent-encoded") {
    val raw = Seq(
      ch(0x0000) -> "NUL",
      ch(0x0001) -> "U+0001",
      ch(0x001f) -> "U+001F",
      ch(0x007f) -> "U+007F",
      ch(0x0085) -> "U+0085",
      "\t" -> "tab",
      "\n" -> "newline",
      ch(0x200b) -> "zero-width space",
      ch(0x200c) -> "ZWNJ",
      ch(0x200d) -> "ZWJ",
      ch(0x2060) -> "word joiner",
      ch(0xfeff) -> "BOM",
      ch(0x00ad) -> "soft hyphen"
    )
    raw.foreach { case (c, name) =>
      assertEquals(codeOf(Doi.canonical(s"10.1234/ab${c}cd")), MALFORMED_ID, name)
      // Edge placement: only ASCII space, tab, LF and CR are stripped at the ends. These
      // controls are not ASCII whitespace, so at the edge they are rejected, not trimmed.
      if (c != "\t" && c != "\n") {
        assertEquals(codeOf(Doi.canonical(s"10.1234/${c}ab")), MALFORMED_ID, name + " leading")
        assertEquals(codeOf(Doi.canonical(s"doi:10.1234/ab${c}")), MALFORMED_ID, name + " trailing")
        assertEquals(codeOf(Doi.canonical(s"${c}10.1234/ab")), MALFORMED_ID, name + " lead edge")
      }
      assert(!Doi.isCanonical(s"10.1234/ab${c}cd"), name + " isCanonical")
      assertEquals(
        codeOf(StableIds.workId("doi", s"10.1234/ab${c}cd")),
        MALFORMED_ID,
        name + " workId"
      )
    }
    Seq("%00", "%01", "%1F", "%7F", "%0A", "%09", "%C2%85", "%C2%AD", "%E2%80%8B", "%EF%BB%BF")
      .foreach(e => assertEquals(codeOf(Doi.canonical(s"10.1234/ab${e}cd")), MALFORMED_ID, e))
    assert(!IdFormat.isWorkId("doi:10.1234/ab%00cd"))
    assert(!IdFormat.isWorkId("doi:10.1234/ab%C2%ADcd"))
  }

  test("ordinary DOIs, including Unicode letters, are still accepted") {
    assertEquals(ok(Doi.canonical("10.1234/abc-def_1(2)")), "10.1234/abc-def_1(2)")
    assertEquals(ok(Doi.canonical(s"10.1234/caf$Eacute")), s"10.1234/caf$Eacute")
    assertEquals(ok(Doi.canonical("10.1234/CAF%C3%89")), s"10.1234/caf$Eacute")
    assert(Doi.isCanonical(s"10.1234/caf$Eacute"))
    assert(StableIds.workId("doi", s"10.1234/caf$Eacute").isRight)
  }

  test("canonicalization is idempotent") {
    val once = ok(Doi.canonical("HTTPS://doi.org/10.1002/%28SICI%29X"))
    assertEquals(Doi.canonical(once), Right(once))
  }

  private val Seps = Seq(
    ch(0x00a0) -> "NBSP",
    ch(0x1680) -> "U+1680",
    ch(0x2000) -> "U+2000",
    ch(0x200a) -> "U+200A",
    ch(0x2028) -> "U+2028",
    ch(0x2029) -> "U+2029",
    ch(0x202f) -> "U+202F",
    ch(0x205f) -> "U+205F",
    ch(0x3000) -> "U+3000"
  )

  test("edge NUL, U+0001 and U+007F are rejected, not trimmed") {
    Seq(ch(0x0000), ch(0x0001), ch(0x001f), ch(0x007f)).foreach { c =>
      assertEquals(codeOf(Doi.canonical("10.1234/ab" + c)), MALFORMED_ID, "trailing")
      assertEquals(codeOf(Doi.canonical(c + "10.1234/ab")), MALFORMED_ID, "leading")
      assertEquals(codeOf(Doi.canonical(" " + c + "10.1234/ab ")), MALFORMED_ID, "after ws")
    }
  }

  test("edge ASCII space, tab, LF and CR are stripped") {
    assertEquals(ok(Doi.canonical(" \t\r\n10.1234/ab \t\r\n")), "10.1234/ab")
    assertEquals(ok(Doi.canonical("\n doi:10.1234/AB\t")), "10.1234/ab")
    assertEquals(codeOf(Doi.canonical("10.1234/a\tb")), MALFORMED_ID)
    assertEquals(codeOf(Doi.canonical("10.1234/a\nb")), MALFORMED_ID)
  }

  test("Unicode separators (Zs, Zl, Zp) are rejected at the edges and inside") {
    Seps.foreach { case (c, name) =>
      def code(s: String) = codeOf(Doi.canonical(s))
      assertEquals(code(s"10.1234/ab$c"), MALFORMED_ID, name + " trailing")
      assertEquals(code(s"${c}10.1234/ab"), MALFORMED_ID, name + " leading")
      assertEquals(code(s" $c 10.1234/ab"), MALFORMED_ID, name + " after ascii trim")
      assertEquals(code(s"10.1234/a${c}b"), MALFORMED_ID, name + " inside")
      assertEquals(code(s"doi:10.1234/a${c}b"), MALFORMED_ID, name + " inside doi:")
      assertEquals(code(s"10.1234/ab$c".toUpperCase), MALFORMED_ID, name + " upper")
      assert(!Doi.isCanonical(s"10.1234/a${c}b"), name + " isCanonical")
      assert(!Doi.isCanonical(s"10.1234/ab$c"), name + " isCanonical trailing")
      assertEquals(codeOf(StableIds.workId("doi", s"10.1234/a${c}b")), MALFORMED_ID, name)
      assert(!IdFormat.isWorkId(s"doi:10.1234/a${c}b"), name + " isWorkId")
    }
    val v = Doi.canonical(s"10.1234/a${Nbsp}b").left.toOption.get
    assertEquals(v.path, "doi")
    assert(v.message.contains("separator"), v.message)
  }

  test("percent-encoded separators are rejected after decoding") {
    Seq("%C2%A0", "%c2%a0", "%E2%80%A8", "%E2%80%A9", "%E3%80%80", "%E2%80%87").foreach { e =>
      assertEquals(codeOf(Doi.canonical(s"10.1234/ab${e}cd")), MALFORMED_ID, e)
      assertEquals(codeOf(Doi.canonical(s"10.1234/ab$e")), MALFORMED_ID, e + " trailing")
    }
    assert(!IdFormat.isWorkId("doi:10.1234/ab%C2%A0cd"))
  }

  test("canonical is idempotent and isCanonical agrees with it") {
    val inputs = Seq(
      "10.1234/EX",
      " https://doi.org/10.1234/Ex\n",
      "doi:10.1002/%28SICI%29",
      "10.1234/CAF%C3%89",
      s"10.1234/a${Nbsp}b",
      s"10.1234/a$LineSep",
      s"${Nbsp}10.1234/a",
      s"10.1234/a$Nul",
      s"${Nul}10.1234/a",
      "\t10.1234/a b",
      "10.1234/a%C2%A0b",
      s"10.1234/a$Ideographic",
      s"10.1234/${ZeroWidth}x",
      "",
      " "
    )
    inputs.foreach { in =>
      Doi.canonical(in) match {
        case Right(c) =>
          assertEquals(Doi.canonical(c), Right(c), in)
          assert(Doi.isCanonical(c), in)
          assert(IdFormat.isWorkId(ok(StableIds.workId("doi", in))), in)
        case Left(_) =>
          assert(StableIds.workId("doi", in).isLeft, in)
      }
    }
    // isCanonical(x) implies canonical(x) == Right(x)
    Seq("10.1234/ab", s"10.1234/a${Nbsp}b", s"10.1234/a$Nul", "10.1234/A", "10.1234/a%41")
      .foreach { x => if (Doi.isCanonical(x)) assertEquals(Doi.canonical(x), Right(x), x) }
    // visually identical DOIs no longer produce different work IDs
    assert(StableIds.workId("doi", s"10.1234/a${Nbsp}b").isLeft)
    assert(StableIds.workId("doi", "10.1234/a b").isLeft)
    assert(StableIds.workId("doi", s"${Nul}10.1234/ab").isLeft)
    assertEquals(ok(StableIds.workId("doi", " 10.1234/AB\n")), "doi:10.1234/ab")
  }
}
