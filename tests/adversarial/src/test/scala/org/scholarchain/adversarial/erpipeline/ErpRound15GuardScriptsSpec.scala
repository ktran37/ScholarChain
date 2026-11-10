package org.scholarchain.adversarial.erpipeline

import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-12 Part B (1): script coverage of the option-b guard (`er-resolve/7`), black-box through
  * `Resolver.run` on synthetic queue lines. A guarded pair must never be ACCEPTED or REJECTED by a
  * name, in BOTH argument orders; names written in the same script set are not guarded.
  */
class ErpRound15GuardScriptsSpec extends AdvSuite {
  import ErpKit.*
  import Erp15Kit.*

  private val latin = "Victor N. Kravets"

  /** Runs one low-score pair; returns its decision and whether the guard applied (a held decision
    * on the deterministic path, or a cross-script pair inside the unresolved band).
    */
  private def probe(x: String, y: String, idx: Int): (ujson.Value, Boolean) = {
    val (a, b) = low(x, y, idx)
    val out = resolve(rline(a, b))
    val c = counters(out)
    val applied = c("crossScriptGuarded").num.toInt + c("crossScriptInBand").num.toInt
    assert(applied <= 1, s"one pair counted $applied times")
    (decisionFor(out, rid(a, b)), applied == 1)
  }

  private def held(x: String, y: String, idx: Int): ujson.Value = probe(x, y, idx)._1

  private def assertHeldBothOrders(x: String, y: String, idx: Int, why: String): Unit =
    for ((p, q, k) <- Seq((x, y, idx), (y, x, idx + 5000))) {
      val (d, applied) = probe(p, q, k)
      assertEquals(outcome(d), "UNRESOLVED", s"$why [$p | $q]: ${d("reasonCodes")}")
      assert(applied, s"$why [$p | $q] not guarded: ${d("rulesFired")}")
    }

  private def assertScoredBothOrders(x: String, y: String, idx: Int, why: String): Unit =
    for ((p, q, k) <- Seq((x, y, idx), (y, x, idx + 5000))) {
      val (d, applied) = probe(p, q, k)
      assert(!applied && !guardFired(d), s"$why [$p | $q] falsely guarded: ${d("rulesFired")}")
    }

  // ---- scripts beyond the module's list --------------------------------------------------------

  private val extraScripts: Seq[(String, String)] = Seq(
    "Georgian" -> "გიორგი ბერიძე",
    "Armenian" -> "Արամ Խաչատրյան",
    "Ethiopic" -> "አበበ በቀለ",
    "Khmer" -> "ស\u17BBខ ចាន\u17CB",
    "Tibetan" -> "བས\u0F9Fན་འཛ\u0F72ན ར\u0F92\u0FB1་མཚ\u0F7C",
    "Bengali" -> "রবীন\u09CDদ\u09CDরনাথ ঠাক\u09C1র"
  )

  for (((label, name), i) <- extraScripts.zipWithIndex) {
    test(s"$label vs Latin is guarded in both orders and never decided by the name") {
      assertHeldBothOrders(name, latin, 100 + i, label)
    }
    test(s"$label vs $label is NOT guarded (same script set, both orders)") {
      // different surnames/given names of the same script: scored, not held by the guard
      val toks = name.split(' ')
      val other = (toks.reverse :+ toks.head).mkString(" ") // same script set, different words
      assertScoredBothOrders(name, other, 120 + i, label)
    }
  }

  test("every pair of distinct extra scripts is guarded (both orders)") {
    val xs = extraScripts
    var k = 0
    for ((l1, n1) <- xs; (l2, n2) <- xs if l1 < l2) {
      k += 1
      assertHeldBothOrders(n1, n2, 200 + k, s"$l1 vs $l2")
    }
    assertEquals(k, 15)
  }

  test("extra script vs the module's own scripts (Han, Kana, Hangul, Cyrillic) is guarded") {
    val others = Seq("山田 太郎", "やまだ たろう", "김 민수", "Виктор Кравец", "Νικόλαος Παπαδόπουλος")
    var k = 0
    for ((l, n) <- extraScripts; o <- others) {
      k += 1
      assertHeldBothOrders(n, o, 300 + k, s"$l vs $o")
    }
  }

  // ---- mixed triples -----------------------------------------------------------------------------

  private val triple = "Wei Wang 王伟 ウェイ"

  test("Han+Kana+Latin triple vs each proper subset is guarded, both orders") {
    val subsets = Seq(
      "Latin" -> "Wei Wang",
      "Han" -> "王伟",
      "Kana" -> "ウェイ",
      "Han+Kana" -> "王伟 ウェイ",
      "Han+Latin" -> "Wei Wang 王伟",
      "Kana+Latin" -> "Wei Wang ウェイ"
    )
    subsets.zipWithIndex.foreach { case ((l, n), i) =>
      assertHeldBothOrders(triple, n, 400 + i, s"triple vs $l")
    }
  }

  test("control: the same Han+Kana+Latin triple on both sides is not guarded (both orders)") {
    assertScoredBothOrders(triple, triple, 420, "identical triple")
  }

  test("control: Han+Kana+Latin in a different word order is the same script set, not guarded") {
    assertScoredBothOrders(triple, "ウェイ 王伟 Wei Wang", 421, "reordered triple")
  }

  test("a triple with a fourth script (Hangul) differs from the triple: guarded") {
    assertHeldBothOrders(triple, triple + " 김", 422, "triple vs quadruple")
  }

  // ---- invisible and combining characters ---------------------------------------------------------

  private val invisibles: Seq[(String, String)] = Seq(
    "RLO U+202E" -> "\u202E",
    "LRM U+200E" -> "\u200E",
    "RLM U+200F" -> "\u200F",
    "LRI U+2066" -> "\u2066",
    "PDI U+2069" -> "\u2069",
    "ZWSP U+200B" -> "\u200B",
    "ZWNJ U+200C" -> "\u200C",
    "ZWJ U+200D" -> "\u200D",
    "soft hyphen U+00AD" -> "\u00AD",
    "combining acute U+0301" -> "\u0301",
    "variation selector U+FE0F" -> "\uFE0F"
  )

  for (((label, z), i) <- invisibles.zipWithIndex) {
    test(s"$label inside Latin vs Latin does not make a script difference (both orders)") {
      assertScoredBothOrders(s"Vic${z}tor Kravets", "Zed Jones", 500 + i, label)
    }
    test(s"$label inside Han vs Latin cannot hide the script difference (both orders)") {
      assertHeldBothOrders(s"山${z}田 太郎", latin, 520 + i, label)
    }
    test(s"$label wrapped around a Latin name does not disguise it as Han (both orders)") {
      assertHeldBothOrders(s"${z}山田 太郎${z}", s"${z}${latin}${z}", 540 + i, label)
    }
  }

  test("a name made only of invisible controls never gets an ACCEPTED or REJECTED decision") {
    val onlyControls = "\u200B\u202E\u200E\u0301"
    for (
      (x, y) <- Seq((onlyControls, latin), (latin, onlyControls), (onlyControls, onlyControls))
    ) {
      val (a, b) = low(x, y, 560)
      val out = resolve(rline(a, b))
      val ds = decisions(out)
      // either rejected as invalid input (no decision) or held; never decided by a name
      ds.foreach(d => assertEquals(outcome(d), "UNRESOLVED", d.toString))
      assert(conserved(out.counters(R)), out.counters(R).toString)
      assertEquals(out.counters(R).accepted + out.counters(R).rejected, 0L)
    }
  }

  // ---- compatibility forms are Latin, not a script difference -------------------------------------

  private val latinForms: Seq[(String, String)] = Seq(
    "fullwidth Latin" -> "\uFF21\uFF4C\uFF49\uFF43\uFF45 \uFF33\uFF4D\uFF49\uFF54\uFF48",
    "mathematical bold" -> "\uD835\uDC00\uD835\uDC25\uD835\uDC22\uD835\uDC1C\uD835\uDC1E \uD835\uDC12\uD835\uDC26\uD835\uDC22\uD835\uDC2D\uD835\uDC21",
    "mathematical script" -> "\uD835\uDC9C\uD835\uDCC1\uD835\uDCBE\uD835\uDCB8\u212F \uD835\uDCAE\uD835\uDCC2\uD835\uDCBE\uD835\uDCC9\uD835\uDCBD",
    "mathematical fraktur" -> "\uD835\uDD04\uD835\uDD29\uD835\uDD26\uD835\uDD20\uD835\uDD22 \uD835\uDD16\uD835\uDD2A\uD835\uDD26\uD835\uDD31\uD835\uDD25",
    "double-struck" -> "\uD835\uDD38\uD835\uDD5D\uD835\uDD5A\uD835\uDD54\uD835\uDD56 \uD835\uDD4A\uD835\uDD5E\uD835\uDD5A\uD835\uDD65\uD835\uDD59",
    "mathematical monospace" -> "\uD835\uDE70\uD835\uDE95\uD835\uDE92\uD835\uDE8C\uD835\uDE8E \uD835\uDE82\uD835\uDE96\uD835\uDE92\uD835\uDE9D\uD835\uDE91",
    "small caps lookalike via fullwidth + plain" -> "\uFF21lice \uFF33mith"
  )

  for (((label, fancy), i) <- latinForms.zipWithIndex) {
    test(s"$label vs plain Latin is NOT guarded (both orders)") {
      assertScoredBothOrders(fancy, "Zed Jones", 600 + i, label)
    }
    test(s"$label vs the same plain-Latin name is not guarded and scores like plain Latin") {
      // identical details but the name: the fancy form must not be held for being 'different'
      val (a, b) = hi(fancy, "Alice Smith", 610 + i)
      val d = decide(a, b)
      assert(!guardFired(d), s"$label falsely guarded: ${d("rulesFired")}")
    }
    test(s"$label vs Han is guarded: compatibility letters are Latin, not Common") {
      assertHeldBothOrders(fancy, "山田 太郎", 630 + i, label)
    }
  }

  // ---- Common-only and digit-only names (UNKNOWN_SCRIPT) -----------------------------------------

  private val unknowns: Seq[(String, String)] = Seq(
    "ASCII digits" -> "12345",
    "digits and punctuation" -> "1234-5678 .",
    "Arabic-Indic digits" -> "\u0663\u0664\u0665 \u0666\u0667\u0668",
    "fullwidth digits" -> "\uFF11\uFF12\uFF13\uFF14\uFF15",
    "symbols" -> "★☆ ♠♣",
    "emoji" -> "😀😀",
    "katakana prolonged sound mark only" -> "ーー",
    "punctuation only" -> "?!?! --"
  )

  for (((label, name), i) <- unknowns.zipWithIndex) {
    test(s"$label: guarded vs Latin, vs Han and vs itself, both orders; never decided") {
      assertHeldBothOrders(name, latin, 700 + i, s"$label vs Latin")
      assertHeldBothOrders(name, "山田 太郎", 720 + i, s"$label vs Han")
      val (d, applied) = probe(name, name, 740 + i)
      assertEquals(outcome(d), "UNRESOLVED", d("reasonCodes").toString)
      assert(applied, d("rulesFired").toString)
    }
  }

  test("control: digits inside a Latin name (R2 D2) are still Latin and not guarded") {
    assertScoredBothOrders("R2 D2 Smith", "Zed Jones", 760, "digits inside Latin")
  }

  test("guard reasons name the class: UNKNOWN_SCRIPT for digits, DIFFERENT_SCRIPT_SETS for Han") {
    val dd = held("12345", latin, 770)
    assert(dd.toString.contains("GUARD_UNKNOWN_SCRIPT"), dd("reasonCodes").toString)
    val dh = held("山田 太郎", latin, 771)
    assert(dh.toString.contains("GUARD_DIFFERENT_SCRIPT_SETS"), dh("reasonCodes").toString)
    val (ma, mb) =
      hi("\u0410lice Smith", "\u0410lice Smith", 772) // Cyrillic А + Latin on both sides
    val dm = decide(ma, mb)
    assert(dm.toString.contains("GUARD_MIXED_ALPHABETIC_SCRIPT"), dm("reasonCodes").toString)
  }

  // ---- very long names near MaxNameLength (512) ------------------------------------------------------

  test("names of 511, 512 and 513 characters: guarded or invalid, never decided by a name") {
    for (len <- Seq(511, 512, 513)) {
      val han = "山" * len
      for ((x, y) <- Seq((han, latin), (latin, han))) {
        val (a, b) = low(x, y, 800 + len)
        val out = resolve(rline(a, b))
        val ds = decisions(out)
        ds.foreach { d =>
          assertEquals(outcome(d), "UNRESOLVED", s"len=$len ${d("reasonCodes")}")
        }
        // up to the 512 bound a decision is expected, so the guard check is unconditional there;
        // above the bound the input is refused (checked below) and the guard check only applies if
        // a decision was made
        if (len <= 512) {
          assert(ds.nonEmpty, s"len=$len: a decision is expected at or under the 512 bound")
          val c = counters(out)
          assertEquals(c("crossScriptGuarded").num.toInt + c("crossScriptInBand").num.toInt, 1)
        } else if (ds.nonEmpty) {
          val c = counters(out)
          assertEquals(c("crossScriptGuarded").num.toInt + c("crossScriptInBand").num.toInt, 1)
        }
        assertEquals(out.counters(R).accepted + out.counters(R).rejected, 0L, s"len=$len")
        assert(conserved(out.counters(R)), out.counters(R).toString)
        // a name over the bound is an invalid input line with a reason, not a silent drop
        if (len > 512) assertEquals(out.invalid.size, 1, s"len=$len")
        else assertEquals(out.invalid.size, 0, s"len=$len")
      }
    }
  }

  test("the 512-character boundary is stable: a 512-character Latin name vs Latin is not guarded") {
    val (a, b) = low("a" * 512, "b" * 512, 810)
    val out = resolve(rline(a, b))
    decisions(out).foreach(d => assert(!guardFired(d), d("rulesFired").toString))
    val c = counters(out)
    assertEquals(c("crossScriptGuarded").num.toInt + c("crossScriptInBand").num.toInt, 0)
    assert(conserved(out.counters(R)))
  }

  test("a 512-character mixed Han+Latin name repeated on both sides is not guarded") {
    val n = ("山a" * 256)
    assertEquals(n.length, 512)
    assertScoredBothOrders(n, n, 820, "long identical mixed")
  }
}
