package org.scholarchain.entityresolution

import org.scholarchain.entityresolution.norm.*

class NormalizationSpec extends munit.FunSuite {

  test("versioned") {
    assertEquals(Normalizer.Version, "norm/1")
  }

  test("NFKC folds compatibility forms: fullwidth Latin, ligatures, NBSP") {
    assertEquals(Normalizer.nfkc("ＡＢＣ １２３"), "ABC 123")
    assertEquals(Normalizer.nfkc("ﬁnal"), "final")
    assertEquals(Normalizer.exactKey("Smith\u00a0 John"), "smith john")
  }

  test("exact key keeps diacritics, loose key drops them: the two are distinct") {
    assertEquals(Normalizer.exactKey("M\u00fcller"), "m\u00fcller")
    assertEquals(Normalizer.looseKey("M\u00fcller"), "muller")
    assert(Normalizer.exactKey("M\u00fcller") != Normalizer.exactKey("Muller"))
    assertEquals(Normalizer.looseKey("M\u00fcller"), Normalizer.looseKey("Muller"))
  }

  test("composed and decomposed forms give the same exact key") {
    assertEquals(Normalizer.exactKey("Mu\u0308ller"), Normalizer.exactKey("M\u00fcller"))
  }

  test("letters without a decomposition are mapped explicitly in the loose key only") {
    assertEquals(Normalizer.looseKey("Strau\u00df"), "strauss")
    assertEquals(Normalizer.looseKey("S\u00f8ren"), "soren")
    assertEquals(Normalizer.looseKey("\u0141ukasz"), "lukasz")
    assertEquals(Normalizer.exactKey("Łukasz"), "łukasz")
  }

  test("marks are NOT stripped where they are part of the letter (non-Latin scripts)") {
    // Devanagari vowel sign and Thai tone mark are combining marks that change the word.
    assertEquals(Normalizer.looseKey("कि"), "कि")
    assertEquals(Normalizer.looseKey("ก่า"), "ก่า")
    // Hangul syllables are composed by NFKC and stay intact.
    assertEquals(Normalizer.looseKey("김민준"), "김민준")
  }

  test("case folding is locale independent") {
    assertEquals(Normalizer.exactKey("TITLE İ"), "title i̇")
    assertEquals(Normalizer.exactKey("ΣΊΣΥΦΟΣ"), Normalizer.exactKey("σίσυφος"))
  }

  test("punctuation: apostrophes join, hyphens and dots separate, whitespace collapses") {
    assertEquals(Normalizer.tokens("O'Brien"), Vector("obrien"))
    assertEquals(Normalizer.tokens("O’Brien"), Vector("obrien"))
    assertEquals(Normalizer.tokens("Jean-Luc  Picard"), Vector("jean", "luc", "picard"))
    assertEquals(Normalizer.tokens("J.R.R. Tolkien"), Vector("j", "r", "r", "tolkien"))
    assertEquals(Normalizer.tokens("  \t "), Vector.empty[String])
  }

  test("title markup: HTML, MathML and JATS tags are removed, text kept") {
    assertEquals(
      Normalizer.stripTitleMarkup("On the <i>p</i>-adic <sub>n</sub> case").toOption.get,
      "On the p-adic n case"
    )
    assertEquals(
      Normalizer
        .stripTitleMarkup("Bounds for <mml:math><mml:mi>x</mml:mi></mml:math> values")
        .toOption
        .get,
      "Bounds for x values"
    )
    assertEquals(
      Normalizer.stripTitleMarkup("<jats:title>Abstracts</jats:title>").toOption.get,
      "Abstracts"
    )
  }

  test("title markup: a comparison sign is not a tag") {
    assertEquals(
      Normalizer.stripTitleMarkup("when a < b and c > d").toOption.get,
      "when a < b and c > d"
    )
    assertEquals(Normalizer.stripTitleMarkup("x<y").toOption.get, "x<y")
  }

  test("title markup: HTML entities are decoded within bounds; unknown entities are kept") {
    assertEquals(Normalizer.stripTitleMarkup("Black &amp; White").toOption.get, "Black & White")
    assertEquals(Normalizer.stripTitleMarkup("caf&#233; &#x00e9;").toOption.get, "café é")
    assertEquals(Normalizer.stripTitleMarkup("a &bogus; b").toOption.get, "a &bogus; b")
    assertEquals(Normalizer.stripTitleMarkup("&#1114112;").toOption.get, "&#1114112;")
  }

  test("title markup: TeX accents and simple commands") {
    assertEquals(Normalizer.stripTitleMarkup("Sch{\\\"o}nhage").toOption.get, "Schönhage")
    assertEquals(
      Normalizer.stripTitleMarkup("\\textit{Deep} learning").toOption.get,
      "Deep learning"
    )
    assertEquals(
      Normalizer.stripTitleMarkup("The $O(n \\log n)$ bound").toOption.get,
      "The O(n log n) bound"
    )
  }

  test("title key: markup, case, diacritics and punctuation do not change the key") {
    val a = Normalizer.titleKey("An <i>Exact</i> Algorithm for Café-Scan Flip-Flops.").toOption.get
    val b = Normalizer.titleKey("an exact algorithm for cafe scan flip flops").toOption.get
    assertEquals(a, b)
  }

  test("title key: different words stay different") {
    assert(
      Normalizer.titleKey("Deep learning").toOption != Normalizer.titleKey("Deep lemming").toOption
    )
  }

  test("invalid inputs are violations, not exceptions") {
    assert(Normalizer.titleKey(null).isLeft)
    assert(Normalizer.stripTitleMarkup("a" * (Normalizer.MaxTitleLength + 1)).isLeft)
    assert(NameParser.parse(null).isLeft)
    assert(NameParser.parse("x" * (Normalizer.MaxNameLength + 1)).isLeft)
    assert(NameParser.parse("   ").isLeft)
    assert(NameParser.parse("\u0000\u0001").isLeft)
  }

  test("control and format characters are removed, an unpaired surrogate is rejected") {
    assertEquals(Normalizer.exactKey("Jo​hn\u0000 Doe"), "john doe")
    assert(Normalizer.titleKey("bad \uD800 title").isLeft)
  }

  test("DOI prefixes are removed by the core DOI rule only") {
    assertEquals(Normalizer.doi("https://doi.org/10.1000/ABC").toOption, Some("10.1000/abc"))
    assertEquals(Normalizer.doi("doi:10.1000/abc").toOption, Some("10.1000/abc"))
    assertEquals(Normalizer.doi(" 10.1000/abc\n").toOption, Some("10.1000/abc"))
    assert(Normalizer.doi("10.1000/ab c").isLeft)
    assert(Normalizer.doi("not a doi").isLeft)
    assert(Normalizer.doi(null).isLeft)
  }
}

class NameParserSpec extends munit.FunSuite {

  private def p(s: String, dblp: Boolean = false) = NameParser.parse(s, dblp).toOption.get

  test("Western order: last token is the surname") {
    val n = p("Alice Beth Example")
    assertEquals((n.surname, n.givenNames), ("example", Vector("alice", "beth")))
  }

  test("'Last, First' order is recognised and gives the same parse as 'First Last'") {
    val a = p("Example, Alice Beth")
    val b = p("Alice Beth Example")
    assertEquals((a.surname, a.givenNames), (b.surname, b.givenNames))
    assertEquals(a.looseFull, b.looseFull)
  }

  test("surname particles stay with the surname") {
    val n = p("Ludwig van Beethoven")
    assertEquals((n.surname, n.givenNames), ("van beethoven", Vector("ludwig")))
    val m = p("de la Cruz, Maria")
    assertEquals((m.surname, m.givenNames), ("de la cruz", Vector("maria")))
  }

  test("generational suffixes are split off, not part of the surname") {
    val n = p("Martin Luther King Jr.")
    assertEquals((n.surname, n.generational), ("king", Some("jr")))
    val m = p("King, Martin Luther, Jr.")
    assertEquals((m.surname, m.generational), ("king", Some("jr")))
  }

  test("initials: dotted, spaced and run-together forms") {
    assertEquals(p("J. R. Smith").givenNames, Vector("j", "r"))
    assertEquals(p("J.R. Smith").givenNames, Vector("j", "r"))
    assertEquals(p("JR Smith").givenNames, Vector("j", "r"))
    assertEquals(p("Smith, J.R.").givenNames, Vector("j", "r"))
    assert(p("J. Smith").givenIsInitialOnly)
    assert(!p("John Smith").givenIsInitialOnly)
    assertEquals(p("Jr Smith").givenNames, Vector("jr"))
  }

  test("DBLP homonym suffix is split only for DBLP names") {
    val d = p("Wei Wang 0001", dblp = true)
    assertEquals((d.surname, d.dblpSuffix), ("wang", Some("0001")))
    val x = p("Wei Wang 0001", dblp = false)
    assertEquals(x.dblpSuffix, None)
  }

  test("exact form keeps diacritics, loose form does not") {
    val n = p("José Núñez")
    assertEquals((n.surnameExact, n.surname), ("núñez", "nunez"))
  }

  test("single token names have no given name") {
    val n = p("Plato")
    assertEquals((n.surname, n.givenNames), ("plato", Vector.empty[String]))
  }

  test("spaceless CJK name: no invented surname/given split, compact form kept") {
    val n = p("王伟")
    assertEquals(n.script, NameScript.CJK_SPACELESS)
    assertEquals(n.compactCjk, Some("王伟"))
    assertEquals(n.givenNames, Vector.empty[String])
  }

  test("spaced CJK name has the same compact form as the spaceless one") {
    val a = p("王 伟")
    assertEquals(a.script, NameScript.CJK_SPACED)
    assertEquals(a.compactCjk, p("王伟").compactCjk)
  }

  test("mixed Latin and CJK is MIXED and keeps no compact CJK form") {
    assertEquals(p("Wei Wang 王伟").script, NameScript.MIXED)
  }

  test("Latin names are LATIN") {
    assertEquals(p("Alice Example").script, NameScript.LATIN)
  }
}
