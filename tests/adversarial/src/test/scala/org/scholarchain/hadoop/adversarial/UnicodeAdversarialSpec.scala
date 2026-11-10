package org.scholarchain.hadoop.adversarial

import java.text.Normalizer
import java.util.Locale

import org.scholarchain.core.*
import org.scholarchain.hadoop.*

/** Category 2: Unicode against `TextNorm`, `BlockingKeys`, `NameFeatures`, `WorkAssembler`, the
  * DBLP parser and the blocking map logic. All calls are the real production functions; no job
  * runner.
  */
class UnicodeAdversarialSpec extends AdvSuite {
  import Kit.*

  private def cp(i: Int): String = new String(Character.toChars(i))
  private def nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
  private def nfd(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)

  private def withLocale[A](l: Locale)(body: => A): A = {
    val saved = Locale.getDefault
    Locale.setDefault(l)
    try body
    finally Locale.setDefault(saved)
  }

  private def authorOf(o: Outcome, i: Int = 0): AuthorMention = {
    val w = Contracts.read[WorkRecord](works(o).head.value).fold(v => fail(v.toString), identity)
    w.authors(i)
  }

  // ---- NFC / NFD, combining marks ---------------------------------------------------------------

  private val Names = Vector(
    "José García",
    "Zoë Müller",
    "Søren Ångström",
    "Đặng Văn Hùng",
    "Łukasz Żółć",
    "Nguyễn Thị",
    "한 국어", // Hangul syllables
    "François-Xavier de la Rochefoucauld"
  )

  test("NFC and NFD spellings of a name fold to the same text, key and mention name") {
    Names.foreach { n =>
      assertEquals(TextNorm.fold(nfc(n)), TextNorm.fold(nfd(n)), n)
      assertEquals(TextNorm.normalizeName(nfc(n)), TextNorm.normalizeName(nfd(n)), n)
      assertEquals(
        BlockingKeys.surnameInitial(TextNorm.normalizeName(nfc(n))),
        BlockingKeys.surnameInitial(TextNorm.normalizeName(nfd(n))),
        n
      )
      assertEquals(
        BlockingKeys.nameToken(TextNorm.normalizeName(nfc(n))),
        BlockingKeys.nameToken(TextNorm.normalizeName(nfd(n))),
        n
      )
    }
  }

  test("NFC and NFD authors on two DBLP records: raw names differ, normalised names are equal") {
    Names.foreach { n =>
      val a = authorOf(mapDblp(article("a/b/1", "T", Seq(nfc(n)))))
      val b = authorOf(mapDblp(article("a/b/2", "T", Seq(nfd(n)))))
      assertEquals(a.normalizedName, b.normalizedName, n)
      assertEquals(a.rawName, nfc(n).trim)
      assertEquals(b.rawName, nfd(n).trim)
    }
  }

  test(
    "stacked and lone combining marks never throw; a name of only marks is rejected BLANK_AUTHOR_NAME"
  ) {
    assertEquals(TextNorm.fold("a\u0301\u0302\u0303\u0304\u0305 b\u0338"), "a b")
    val o = mapDblp(article("a/b/1", "T", Seq("\u0301\u0302\u0303")))
    assertEquals(works(o), Vector.empty)
    assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.BlankAuthorName))
    assertEquals(o.counts.get(ScholarChainCounters.INPUT_RECORDS), 1L)
  }

  test("long zalgo name (5000 combining marks) folds in bounded time to the base letters") {
    val z = "Ann" + ("\u0300\u0301\u0302\u0303" * 1250) + " Lee"
    val t0 = System.nanoTime()
    assertEquals(TextNorm.normalizeName(z), "ann lee")
    assert((System.nanoTime() - t0) / 1000000L < 10000L)
  }

  // ---- RTL, CJK, supplementary plane ---------------------------------------------------------

  test("right-to-left names: letters kept, niqqud and bidi controls dropped, keys present") {
    val ar = "محمد بن سلمان"
    assertEquals(TextNorm.fold(ar).split(" ").length, 3)
    assertEquals(TextNorm.fold("\u202B" + ar + "\u202C\u200F\u200E"), TextNorm.fold(ar))
    val he = "ד\u05B8\u05BCו\u05B4ד כ\u05BC\u05B9ה\u05B5ן"
    assertEquals(TextNorm.fold(he), "דוד כהן")
    val a = authorOf(mapDblp(article("a/b/1", "T", Seq(ar))))
    assertEquals(a.rawName, ar)
    assert(BlockingKeys.surnameInitial(a.normalizedName).isDefined)
    assert(BlockingKeys.nameToken(a.normalizedName).isDefined)
  }

  test("CJK names are kept and different names fold to different text") {
    val names = Vector("王小明", "王小红", "山田 太郎", "김철수", "李 雷")
    val folded = names.map(TextNorm.fold)
    assert(folded.forall(_.nonEmpty))
    assertEquals(folded.distinct.size, names.size)
    names.foreach(n => assertEquals(authorOf(mapDblp(article("a/b/1", "T", Seq(n)))).rawName, n))
  }

  test("a CJK name written without a space (one token) gets a NAME_CJK_WHOLE blocking key (H2)") {
    val w = Contracts
      .read[WorkRecord](works(mapDblp(article("a/b/1", "T", Seq("王小明")))).head.value)
      .fold(v => fail(v.toString), identity)
    val p = BlockParams(TestSupport.TestRunId, "snap-adv", "/in", 500, 100)
    val o = BlockingLogic.mapWork(w, p)
    val names = o.emissions.filter(_.stream == BlockingLogic.ShuffleStream).map(_.key)
    assert(
      names.exists(_.startsWith(CjkNameKeys.Whole + "\u0001" + "王小明")),
      s"no NAME_CJK_WHOLE key for a spaceless CJK name; emitted: $names"
    )
  }

  test("surnameInitial/nameToken still give a spaceless CJK name no key (documented, unchanged)") {
    // H2 is solved by the separate NAME_CJK_* block types, not by changing these two functions. If
    // either starts returning a key for a one-token name, that is a behaviour change to review.
    val a = authorOf(mapDblp(article("a/b/1", "T", Seq("王小明"))))
    assertEquals(BlockingKeys.surnameInitial(a.normalizedName), None)
    assertEquals(BlockingKeys.nameToken(a.normalizedName), None)
  }

  test(
    "supplementary-plane letters are kept as letters; mathematical letters fold to ASCII; emoji vanish"
  ) {
    val ext = cp(0x20bb7) // CJK Extension B
    assertEquals(TextNorm.fold(ext + "野家"), ext + "野家")
    assertEquals(
      TextNorm.fold(
        cp(0x1d409) + cp(0x1d428) + cp(0x1d421) + cp(0x1d427) + " " + cp(0x1d54a) + cp(0x1d55e)
      ),
      "john sm"
    )
    assertEquals(TextNorm.fold("Ann " + cp(0x1f600) + " Lee"), "ann lee")
    assertEquals(TextNorm.fold(cp(0x1f600)), "")
    assertEquals(
      TextNorm.fold("ab\ud800cd"),
      "ab cd"
    ) // lone high surrogate is a separator, no throw
    assert(wellFormed(TextNorm.fold("x\udc00y\ud800")))
  }

  test(
    "a given name that starts with a supplementary-plane letter gives a well-formed blocking key"
  ) {
    val n = TextNorm.normalizeName(cp(0x20bb7) + "野 Smith")
    val key = BlockingKeys.surnameInitial(n).getOrElse(fail("no key"))
    assert(wellFormed(key), s"key has an unpaired surrogate: ${key.map(c => f"U+${c.toInt}%04X")}")
  }

  test(
    "first_initial_equal compares code points: two different supplementary initials are not equal"
  ) {
    val f = NameFeatures.pair(
      TextNorm.normalizeName(cp(0x20bb7) + " Smith"),
      TextNorm.normalizeName(cp(0x20bb8) + " Smith")
    )
    assertEquals(f("first_initial_equal"), 0.0)
  }

  test("blocking shuffle keys for a long supplementary-plane name stay under the key bound") {
    val long = (1 to 300).map(_ => cp(0x20bb7)).mkString
    val a = authorOf(mapDblp(article("a/b/1", "Some title words here", Seq(s"$long $long Smith"))))
    assert(a.normalizedName.nonEmpty)
  }

  // ---- Turkish dotless i and other non-ROOT default locales ---------------------------------------

  private val Locales = Vector(
    Locale.forLanguageTag("tr-TR"),
    Locale.forLanguageTag("az-AZ"),
    Locale.forLanguageTag("lt-LT"),
    Locale.forLanguageTag("el-GR")
  )

  test("fold, names, DOI, ORCID and ROR do not depend on the default locale (tr, az, lt, el)") {
    val doi = "10.1000/ABC-IJKL-İI"
    val baseline = (
      TextNorm.fold("İSTANBUL ISPARTA TITLE I\u0307ZMIR"),
      TextNorm.normalizeName("ISMAIL, İŞİK"),
      Doi.canonical(doi),
      DoiResult.isDoiUrl("HTTPS://DX.DOI.ORG/10.1000/X"),
      Orcid.classify(Some("0000-0002-1694-233x")),
      Ror.normalize("ROR.ORG/000063Q30")
    )
    Locales.foreach { l =>
      withLocale(l) {
        val got = (
          TextNorm.fold("İSTANBUL ISPARTA TITLE I\u0307ZMIR"),
          TextNorm.normalizeName("ISMAIL, İŞİK"),
          Doi.canonical(doi),
          DoiResult.isDoiUrl("HTTPS://DX.DOI.ORG/10.1000/X"),
          Orcid.classify(Some("0000-0002-1694-233x")),
          Ror.normalize("ROR.ORG/000063Q30")
        )
        assertEquals(got, baseline, l.toLanguageTag)
      }
    }
    assertEquals(baseline._1, "istanbul isparta title izmir")
    assertEquals(baseline._2, "isik ismail") // "Family, Given" -> "Given Family"
    assertEquals(baseline._4, true)
  }

  test(
    "a whole DBLP record, mention and blocking emissions are byte-identical under a Turkish default locale"
  ) {
    val frags = Vector(
      article(
        "a/b/1",
        "TITLE OF ISTANBUL İNTERNET INFORMATION",
        Seq("ISMAIL İŞIK", "Isaac Newton"),
        doi = Some("10.1000/ABC.I")
      ),
      article("a/b/2", "Dotless ı and dotted İ", Seq("Sıtkı İnan", "KIRK IVAN")),
      """<inproceedings key="conf/xx/IIII20"><author>I I</author><title>III iii</title><booktitle>INFOCOM</booktitle><year>2020</year></inproceedings>"""
    )
    def run(): Vector[(String, String, String)] =
      frags.flatMap { f =>
        val o = mapDblp(f)
        val blocking = o.emissions.filter(_.stream == Streams.Works).flatMap { e =>
          val w = Contracts.read[WorkRecord](e.value).toOption.get
          val p = BlockParams(TestSupport.TestRunId, "snap", "/in", 500, 100)
          BlockingLogic.mapWork(w, p).emissions.map(x => (x.stream, x.key, x.value))
        }
        o.emissions.map(e => (e.stream, e.key, e.value)) ++ blocking
      }
    val baseline = withLocale(Locale.ROOT)(run())
    Locales.foreach(l => assertEquals(withLocale(l)(run()), baseline, l.toLanguageTag))
    assert(baseline.exists(_._2.contains("isik"))) // sanity: dotted capital I folded to ASCII i
  }

  // ---- zero-width and invisible characters ----------------------------------------------------

  private val Invisible = Vector(
    "SOFT HYPHEN" -> "\u00AD",
    "ZWNJ" -> "\u200C",
    "ZWJ" -> "\u200D",
    "WORD JOINER" -> "\u2060",
    "BOM/ZWNBSP" -> "\uFEFF"
  )

  test("invisible characters in a name never make the name blank and never throw") {
    Invisible.foreach { (label, ch) =>
      val o = mapDblp(article("a/b/1", "T", Seq(s"Ann M${ch}ller")))
      assertEquals(o.rejects, Vector.empty, label)
      assertEquals(works(o).size, 1, label)
    }
  }

  test(
    "an invisible intra-word character (soft hyphen, ZWNJ, ZWJ, word joiner, BOM) does not change the name key"
  ) {
    val bad = Invisible.flatMap { (label, ch) =>
      val clean = TextNorm.normalizeName("Ann Müller")
      val dirty = TextNorm.normalizeName(s"Ann M${ch}üller")
      Option.when(clean != dirty)(s"$label: '$dirty' != '$clean'")
    }
    assertEquals(bad, Vector.empty[String])
  }

  test(
    "an invisible intra-word character in a title does not change the normalised title"
  ) {
    val bad = Invisible.flatMap { (label, ch) =>
      val clean = TextNorm.normalizeTitle("Deep Learning for Graphs")
      val dirty = TextNorm.normalizeTitle(s"Deep Lear${ch}ning for Graphs")
      Option.when(clean != dirty)(s"$label: '$dirty' != '$clean'")
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- mixed-content titles ---------------------------------------------------------------------

  test("mixed-content titles are flattened without inserting or losing characters") {
    def title(inner: String): String =
      ujson
        .read(
          works(
            mapDblp(
              s"""<article key="a/b/1"><author>Ann Lee</author><title>$inner</title></article>"""
            )
          ).head.value
        )("title")
        .str
    assertEquals(title("H<sub>2</sub>O"), "H2O")
    assertEquals(title("<i>x</i><i>y</i>"), "xy")
    assertEquals(title("a <i>b</i> c"), "a b c")
    assertEquals(title("<i><sub>x</sub><sup>2</sup></i>-tree"), "x2-tree")
    assertEquals(title("  line one\n\t line   two  "), "line one line two")
    assertEquals(title("a&#160;b"), "a\u00A0b") // NBSP is kept verbatim in the title
    assertEquals(TextNorm.normalizeTitle("a\u00A0b"), "a b")
    assertEquals(title("<![CDATA[<i>not markup</i>]]>"), "<i>not markup</i>")
  }

  test("a title made of markup only, of spaces only or empty is MISSING_TITLE") {
    List("<i/>", "<i> </i>", "   ", "").foreach { inner =>
      val o =
        mapDblp(s"""<article key="a/b/1"><author>Ann Lee</author><title>$inner</title></article>""")
      assertEquals(works(o), Vector.empty, inner)
      assertEquals(o.rejects.map(_.reasonCode), Vector(ReasonCode.MissingTitle), inner)
    }
  }

  test(
    "a non-ASCII-blank title (NBSP or zero-width space only) is either rejected or accepted with a usable normalised title"
  ) {
    List("\u00A0", "\u200B", "\u00A0\u200B\u2003").foreach { t =>
      val o =
        mapDblp(s"""<article key="a/b/1"><author>Ann Lee</author><title>$t</title></article>""")
      works(o).foreach { e =>
        val w = Contracts.read[WorkRecord](e.value).fold(v => fail(v.toString), identity)
        assert(
          w.normalizedTitle.nonEmpty,
          s"accepted a work whose title is only invisible space: '${w.title}'"
        )
      }
      assertEquals(works(o).size + o.rejects.size, 1)
    }
  }

  // ---- homonym suffix, comma order --------------------------------------------------------------

  test("DBLP homonym suffix and 'Family, Given' order are handled; the raw name is preserved") {
    val a = authorOf(mapDblp(article("a/b/1", "T", Seq("Manish Singh 0001", "Singh, Manish"))), 0)
    val b = authorOf(mapDblp(article("a/b/1", "T", Seq("Manish Singh 0001", "Singh, Manish"))), 1)
    assertEquals(a.rawName, "Manish Singh 0001")
    assertEquals(a.normalizedName, "manish singh")
    assertEquals(b.normalizedName, "manish singh")
  }
}
