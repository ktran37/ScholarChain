package org.scholarchain.entityresolution

import org.scholarchain.core.MatchCandidate
import org.scholarchain.entityresolution.blocking.*
import org.scholarchain.entityresolution.eval.*

class CjkNameKeysSpec extends munit.FunSuite {

  private def keys(s: String) = CjkNameKeys.keys(s)
  private def kv(s: String) = keys(s).keys.map(k => k.blockType -> k.key).toMap

  test("versioned and bounded") {
    assertEquals(CjkNameKeys.Version, "name-keys-cjk/1")
    assertEquals(CjkNameKeys.MaxKeysPerName, 4)
    assertEquals(CjkNameKeys.MaxKeyChars, 64)
    assertEquals(CjkNameKeys.MaxNameCodePoints, 16)
  }

  test("a spaceless Han name gets whole, prefix2, suffix2 and first1+length keys") {
    val k = kv("王小明")
    assertEquals(k("NAME_CJK_WHOLE"), "王小明")
    assertEquals(k("NAME_CJK_PREFIX2"), "王小")
    assertEquals(k("NAME_CJK_SUFFIX2"), "小明")
    assertEquals(k("NAME_CJK_FIRST1_LEN"), "王:3")
  }

  test("a two character name has whole, prefix2 equals whole (emitted once) and first1+length") {
    val ks = keys("王伟").keys
    assertEquals(ks.map(_.blockType).toSet, Set("NAME_CJK_WHOLE", "NAME_CJK_FIRST1_LEN"))
    assertEquals(ks.map(_.key).toSet, Set("王伟", "王:2"))
  }

  test("a spaced form and the spaceless form meet in the whole-token key (the H2 recall bridge)") {
    assertEquals(kv("王 伟")("NAME_CJK_WHOLE"), kv("王伟")("NAME_CJK_WHOLE"))
    assertEquals(kv("김 민준")("NAME_CJK_WHOLE"), kv("김민준")("NAME_CJK_WHOLE"))
  }

  test("a given-name split difference still shares the prefix2 key") {
    // 欧阳修 (surname 欧阳) written 欧阳 修 and 欧阳修: same whole; 欧阳修 vs 欧阳修文 share prefix2
    assertEquals(kv("欧阳修")("NAME_CJK_PREFIX2"), kv("欧阳修文")("NAME_CJK_PREFIX2"))
  }

  test("NFKC equivalence: compatibility ideographs, half-width Katakana and full-width forms") {
    assertEquals(kv("\uf900\u4f1f")("NAME_CJK_WHOLE"), kv("\u8c48\u4f1f")("NAME_CJK_WHOLE"))
    assertEquals(
      kv("\uff94\uff8f\uff80\uff9e")("NAME_CJK_WHOLE"),
      kv("\u30e4\u30de\u30c0")("NAME_CJK_WHOLE")
    )
  }

  test("simplified and traditional forms are NOT bridged (documented limit, reported as such)") {
    assert(kv("王伟")("NAME_CJK_WHOLE") != kv("王偉")("NAME_CJK_WHOLE"))
    assert(CjkNameKeys.Limits.exists(_.contains("simplified")))
  }

  test("supplementary-plane Han (surrogate pairs) counts code points, not UTF-16 units") {
    val s = "𠮷野家" // U+20BB7 + 野家
    val k = kv(s)
    assertEquals(k("NAME_CJK_WHOLE"), s)
    assertEquals(k("NAME_CJK_PREFIX2"), "𠮷野")
    assertEquals(k("NAME_CJK_FIRST1_LEN"), "𠮷:3")
  }

  test("length cap: a name longer than the cap emits no keys and says why") {
    val long = "王" * (CjkNameKeys.MaxNameCodePoints + 1)
    val r = keys(long)
    assertEquals(r.keys, Vector.empty)
    assert(r.truncated)
    assertEquals(r.reason, Some("NAME_TOO_LONG"))
  }

  test("every emitted key is within the key and per-name caps") {
    for (s <- Seq("王小明", "山田太郎", "김민준", "欧阳修文", "ヤマダ", "王", "𠮷野家")) {
      val r = keys(s)
      assert(r.keys.size <= CjkNameKeys.MaxKeysPerName, s)
      r.keys.foreach { k =>
        assert(k.key.length <= CjkNameKeys.MaxKeyChars, s)
        assert(k.key.length + k.blockType.length < MatchCandidate.MaxBlockKeyLength)
        assert(MatchCandidate.isValidBlockType(k.blockType), k.blockType)
      }
    }
  }

  test("a single CJK character yields only the whole key") {
    assertEquals(keys("王").keys.map(_.blockType), Vector("NAME_CJK_WHOLE"))
  }

  test("coarse keys are marked so a consumer can apply its block-size cap") {
    val r = keys("王小明")
    assertEquals(r.keys.filter(_.coarse).map(_.blockType), Vector("NAME_CJK_FIRST1_LEN"))
    assertEquals(CjkNameKeys.CoarseBlockSizeCap, 200)
  }

  test("mixed Latin and CJK: only the CJK run is keyed; Latin text is not touched") {
    val r = keys("Wei Wang 王伟")
    assertEquals(r.keys.map(_.key).toSet, Set("王伟", "王:2"))
    assertEquals(keys("Alice Example").keys, Vector.empty)
  }

  test(
    "adversarial inputs: empty, punctuation only, null, controls, ZWJ, RTL, emoji, combining marks"
  ) {
    assertEquals(keys("").keys, Vector.empty)
    assertEquals(keys("，。！").keys, Vector.empty)
    assertEquals(CjkNameKeys.keys(null).keys, Vector.empty)
    assertEquals(kv("王‍伟")("NAME_CJK_WHOLE"), "王伟") // format characters are removed
    assertEquals(kv("王\u0000伟")("NAME_CJK_WHOLE"), "王伟")
    assertEquals(keys("שלום").keys, Vector.empty)
    assertEquals(keys("😀😀").keys, Vector.empty)
    assertEquals(keys("á").keys, Vector.empty)
    assertEquals(
      keys("\uD800王伟").keys,
      Vector.empty
    ) // unpaired surrogate: refused, not partially keyed
    assertEquals(keys("\uD800王伟").reason, Some("INVALID_TEXT"))
  }

  test("a middle dot / interpunct inside a transliterated Katakana name is dropped from the key") {
    assertEquals(kv("ジョン・スミス")("NAME_CJK_WHOLE"), "ジョンスミス")
  }

  test("deterministic: same input, same keys in the same order") {
    assertEquals(keys("王小明"), keys("王小明"))
    assertEquals(
      keys("王小明").keys.map(_.blockType),
      Vector(
        "NAME_CJK_WHOLE",
        "NAME_CJK_PREFIX2",
        "NAME_CJK_SUFFIX2",
        "NAME_CJK_FIRST1_LEN"
      )
    )
  }

  // ---- evaluation hook: candidate-generation recall is separate from classification recall ----

  test(
    "candidate recall: a gold match pair is recalled when its two names share any non-oversized key"
  ) {
    val names = Map("a" -> "王伟", "b" -> "王 伟", "c" -> "王小明", "d" -> "李四", "e" -> "Wei Wang")
    val gold = Vector(("a", "b"), ("a", "c"), ("d", "e"))
    val r = CandidateRecall.measure(gold, names.apply, CjkNameKeys.keysOf)
    // a-b share WHOLE; a-c share FIRST1 only if length equal (2 vs 3) -> no; d-e: e has no CJK keys
    assertEquals((r.goldPairs, r.recalled), (3, 1))
    assertEqualsDouble(r.recall.get, 1.0 / 3.0, 1e-9)
    assertEquals(r.missed.toSet, Set(("a", "c"), ("d", "e")))
  }

  test("candidate recall with no gold pairs is undefined, not 0 or 1") {
    assertEquals(
      CandidateRecall.measure(Vector.empty, (s: String) => s, CjkNameKeys.keysOf).recall,
      None
    )
  }

  test("oversized coarse blocks are not counted as candidate-generating") {
    // five DIFFERENT two-character names with one surname: their only shared key is the coarse
    // FIRST1_LEN key, so the cap decides whether the gold pair is recalled
    val names =
      (0 until 5).map(i => s"x$i" -> ("\u738b" + "\u5c0f\u660e\u534e\u5f3a\u674e".charAt(i))).toMap
    assertEquals(names.values.toSet.size, 5)
    val gold = Vector(("x0", "x4"))
    val unlimited = CandidateRecall.measure(gold, names.apply, CjkNameKeys.keysOf)
    assertEquals(unlimited.recalled, 1) // no cap: the coarse key links them
    val capped = CandidateRecall.measure(
      gold,
      names.apply,
      CjkNameKeys.keysOf,
      coarseCap = 1,
      population = names.values.toVector
    )
    // the coarse block holds 5 names, over the cap of 1: it no longer counts, nothing else is shared
    assertEquals((capped.recalled, capped.missed), (0, gold))
    val roomy = CandidateRecall.measure(
      gold,
      names.apply,
      CjkNameKeys.keysOf,
      coarseCap = 5,
      population = names.values.toVector
    )
    assertEquals(roomy.recalled, 1) // a block of exactly the cap still counts
  }

  test("classification recall is computed over RECALLED candidates only") {
    val gold = Vector(("a", "b"), ("c", "d"), ("e", "f"))
    val recalledPairs = Set(("a", "b"), ("c", "d"))
    val accepted = Set(("a", "b"))
    val r = ClassificationRecall.measure(gold, recalledPairs, accepted)
    assertEquals((r.goldPairs, r.candidateGenerated, r.accepted), (3, 2, 1))
    assertEqualsDouble(r.classificationRecall.get, 0.5, 1e-9)
    assertEqualsDouble(r.endToEndRecall.get, 1.0 / 3.0, 1e-9)
  }
}
