package org.scholarchain.hadoop

import java.util.Locale

class TextNormSpec extends munit.FunSuite {

  test("fold: accents, case, punctuation, special letters") {
    assertEquals(TextNorm.fold("Jürjens, Jan"), "jurjens jan")
    assertEquals(TextNorm.fold("Søren Ørsted-Łukasiewicz"), "soren orsted lukasiewicz")
    assertEquals(TextNorm.fold("Straße ÆTHER"), "strasse aether")
    assertEquals(TextNorm.fold("  A   B\tC  "), "a b c")
    assertEquals(TextNorm.fold(null), "")
  }

  test("fold keeps letters of other scripts and compatibility forms fold (NFKD)") {
    assertEquals(TextNorm.fold("李 小龍"), "李 小龍")
    assertEquals(TextNorm.fold("Δημήτρης"), "δημητρης")
    assertEquals(TextNorm.fold("ﬁne"), "fine") // ligature fi
    assertEquals(TextNorm.fold("Ａｂｃ"), "abc") // full-width
  }

  test("F13: supplementary-plane letters are kept whole (code points), symbols still separate") {
    val ext = new String(Character.toChars(0x20000)) // CJK Extension B ideograph, a letter
    assertEquals(TextNorm.fold(s"A $ext B"), s"a $ext b")
    assertEquals(TextNorm.fold(s"$ext$ext"), s"$ext$ext")
    val math = new String(Character.toChars(0x1d400)) // MATHEMATICAL BOLD CAPITAL A; NFKD gives A
    assertEquals(TextNorm.fold(s"${math}bc"), "abc")
    val emoji = new String(Character.toChars(0x1f600)) // not a letter or digit
    assertEquals(TextNorm.fold(s"a${emoji}b"), "a b")
    val cap = new String(Character.toChars(0x10400)) // DESERET CAPITAL LETTER LONG I: has case
    assertEquals(TextNorm.fold(cap), new String(Character.toChars(0x10428)))
  }

  test("fold does not depend on the default locale (Turkish dotted I)") {
    val saved = Locale.getDefault
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"))
      assertEquals(TextNorm.fold("İSTANBUL I"), "istanbul i")
      Locale.setDefault(Locale.ROOT)
      assertEquals(TextNorm.fold("İSTANBUL I"), "istanbul i")
    } finally Locale.setDefault(saved)
  }

  test("homonym suffix is removed from the normalised name only") {
    assertEquals(TextNorm.stripHomonymSuffix("Manish Singh 0001"), "Manish Singh")
    assertEquals(TextNorm.normalizeName("Manish Singh 0001"), "manish singh")
    assertEquals(TextNorm.stripHomonymSuffix("Room 101"), "Room 101") // 3 digits: not a suffix
  }

  test("Family, Given order is turned around") {
    assertEquals(TextNorm.normalizeName("Rhines, Walden C."), "walden c rhines")
    assertEquals(TextNorm.normalizeName("Walden C. Rhines"), "walden c rhines")
  }

  test("name parts, initials and blocking keys") {
    val p = NameParts.of("walden clark rhines")
    assertEquals(p.surname, "rhines")
    assertEquals(p.initials, "wc")
    assertEquals(BlockingKeys.surnameInitial("walden c rhines"), Some("rhines|w"))
    assertEquals(BlockingKeys.surnameInitial("rhines"), None)
    assertEquals(BlockingKeys.nameToken("walden c rhines"), Some("c+rhines+walden"))
    assertEquals(BlockingKeys.nameToken("rhines"), None)
    assertEquals(
      BlockingKeys.titleYear("embedded systems design in the new millennium", Some(2000)),
      Some("embedded systems design in the new|2000")
    )
    assertEquals(BlockingKeys.titleYear("a b", Some(2000)), None)
    assertEquals(BlockingKeys.venueYear("dac", Some(2020)), Some("dac|2020"))
    assertEquals(BlockingKeys.venueYear("", Some(2020)), None)
  }

  test("pair features are finite, in [0,1], deterministic and hand-checked") {
    val f = NameFeatures.pair("w c rhines", "walden clark rhines")
    assertEquals(f("surname_equal"), 1.0)
    assertEquals(f("first_initial_equal"), 1.0)
    assertEquals(f("initials_compatible"), 1.0)
    assertEquals(f("given_prefix_compatible"), 1.0)
    assertEqualsDouble(
      f("token_jaccard"),
      1.0 / 5.0,
      1e-12
    ) // {rhines} of {w,c,rhines,walden,clark}
    assert(f.values.forall(v => !v.isNaN && !v.isInfinite && v >= 0.0 && v <= 1.0))
    assertEquals(NameFeatures.pair("w c rhines", "walden clark rhines"), f)
    val g = NameFeatures.pair("jan smith", "maria jones")
    assertEquals(g("surname_equal"), 0.0)
    assertEquals(g("given_prefix_compatible"), 0.0)
  }

  test("levenshtein") {
    assertEquals(NameFeatures.levenshtein("kitten", "sitting"), 3)
    assertEquals(NameFeatures.levenshtein("", "abc"), 3)
    assertEquals(NameFeatures.levenshtein("same", "same"), 0)
  }
}
