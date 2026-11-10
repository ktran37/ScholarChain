package org.scholarchain.entityresolution.blocking

import java.text.{Normalizer => JNormalizer}

import org.scholarchain.entityresolution.norm.NameParser

/** One blocking key of a name. `blockType` is a core `MatchCandidate.blockType`.
  *
  * @param coarse
  *   true for a key that spans many names (first character plus length); a consumer applies
  *   `CjkNameKeys.CoarseBlockSizeCap` to it and counts the blocks it drops
  */
final case class BlockKey(blockType: String, key: String, coarse: Boolean)

/** @param truncated
  *   true when the name was refused because of a bound, not because it has no CJK text
  * @param reason
  *   `NAME_TOO_LONG` or `INVALID_TEXT` when no keys were produced for a bound or validity reason
  */
final case class CjkKeys(keys: Vector[BlockKey], truncated: Boolean, reason: Option[String])

/** H2: the key policy for spaceless (and spaced) CJK names, version `name-keys-cjk/1`.
  *
  * The Western surname/initial key cannot split a spaceless name, so such a mention is one token
  * and has no useful key. This policy gives such a name a small, fixed, bounded set of keys. A pure
  * function: no I/O, no state, no clock.
  *
  * {{{
  * input     the name text; only CJK code points are used (Han, Hiragana, Katakana, Hangul and the
  *           prolonged-sound mark). Whitespace, punctuation, interpuncts (U+30FB, U+00B7, U+FF65), control
  *           and format characters, and any Latin text are ignored. NFKC is applied first, so
  *           compatibility ideographs, half-width Katakana and full-width forms are unified.
  * compact   the CJK code points in order, e.g. "王 伟" and "王伟" both give "王伟".
  * keys      (at most MaxKeysPerName = 4, in this order, each emitted once)
  *             NAME_CJK_WHOLE        compact                      (length 1..16 code points)
  *             NAME_CJK_PREFIX2      first 2 code points          (length >= 3)
  *             NAME_CJK_SUFFIX2      last 2 code points           (length >= 3)
  *             NAME_CJK_FIRST1_LEN   first code point + ":" + n   (length >= 2)  COARSE
  * bounds    MaxNameCodePoints = 16 (longer: no keys, reason NAME_TOO_LONG); MaxKeyChars = 64 UTF-16
  *           units per key; the COARSE key is meant to be dropped when its block exceeds
  *           CoarseBlockSizeCap = 200 members, and the consumer counts every dropped block.
  * }}}
  * Purpose of each key: WHOLE links the spaced and spaceless spellings of one name; PREFIX2 and
  * SUFFIX2 link names whose surname/given split differs (two-character surnames, extra given
  * characters); FIRST1_LEN is a coarse last-resort key.
  */
object CjkNameKeys {
  val Version = "name-keys-cjk/1"
  val MaxKeysPerName = 4
  val MaxKeyChars = 64
  val MaxNameCodePoints = 16
  val CoarseBlockSizeCap = 200

  /** Known limits, reported with every evaluation (nothing is hidden). */
  val Limits: Vector[String] = Vector(
    "simplified and traditional forms of one name (王伟 vs 王偉) are different keys",
    "romanised spellings (Wang Wei) are Latin keys and are not bridged to CJK keys",
    "Japanese kana spellings of a kanji name are not bridged",
    "a name above 16 code points gets no key",
    "recall on real data is unmeasured: the committed samples contain no CJK author names"
  )

  private def isInterpunct(cp: Int): Boolean = cp == 0x30fb || cp == 0xb7 || cp == 0xff65

  private def hasUnpairedSurrogate(s: String): Boolean = {
    var i = 0
    while (i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 1 else return true
      } else if (Character.isLowSurrogate(c)) return true
      i += 1
    }
    false
  }

  private def str(cps: Array[Int], from: Int, until: Int): String =
    new String(cps, from, until - from)

  def keys(raw: String): CjkKeys =
    if (raw == null || raw.isEmpty) CjkKeys(Vector.empty, truncated = false, None)
    else if (raw.length > 512 || hasUnpairedSurrogate(raw))
      CjkKeys(
        Vector.empty,
        truncated = raw.length > 512,
        Some(if (raw.length > 512) "NAME_TOO_LONG" else "INVALID_TEXT")
      )
    else {
      val cps = JNormalizer
        .normalize(raw, JNormalizer.Form.NFKC)
        .codePoints()
        .toArray
        .filter(cp => !isInterpunct(cp) && NameParser.isCjkCp(cp))
      val n = cps.length
      if (n == 0) CjkKeys(Vector.empty, truncated = false, None)
      else if (n > MaxNameCodePoints) CjkKeys(Vector.empty, truncated = true, Some("NAME_TOO_LONG"))
      else {
        val whole = str(cps, 0, n)
        val ks = Vector.newBuilder[BlockKey]
        ks += BlockKey("NAME_CJK_WHOLE", whole, coarse = false)
        if (n >= 3) {
          ks += BlockKey("NAME_CJK_PREFIX2", str(cps, 0, 2), coarse = false)
          ks += BlockKey("NAME_CJK_SUFFIX2", str(cps, n - 2, n), coarse = false)
        }
        if (n >= 2) ks += BlockKey("NAME_CJK_FIRST1_LEN", str(cps, 0, 1) + ":" + n, coarse = true)
        val out = ks.result().filter(_.key.length <= MaxKeyChars).take(MaxKeysPerName)
        CjkKeys(out, truncated = false, None)
      }
    }

  /** Same keys as a plain vector, for the evaluation hooks. */
  def keysOf(name: String): Vector[BlockKey] = keys(name).keys

  /** True if the text has at least one CJK code point (used to route a mention to this policy). */
  def hasCjk(raw: String): Boolean =
    raw != null && raw.codePoints().anyMatch(cp => NameParser.isCjkCp(cp))
}
