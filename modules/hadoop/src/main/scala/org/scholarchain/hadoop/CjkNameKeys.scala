package org.scholarchain.hadoop

import java.text.{Normalizer => JNormalizer}
import java.lang.Character.UnicodeScript

/** One CJK blocking key of a name. `coarse` marks a key that spans many names (first code point
  * plus length): the blocking reducer drops its block when it has more than
  * `CjkNameKeys.CoarseBlockSizeCap` members and counts the drop.
  */
final case class CjkKey(blockType: String, key: String, coarse: Boolean)

/** Result of the CJK key policy for one name. `reason` is `NAME_TOO_LONG` or `INVALID_TEXT` when no
  * key was produced for a bound or validity reason (a name without CJK letters has no reason).
  */
final case class CjkKeyResult(keys: Vector[CjkKey], reason: Option[String])

/** H2: key policy for spaceless (and spaced) CJK names, `name-keys-cjk/1`. The semantics are copied
  * from the entity-resolution reference (`CjkNameKeys` in `modules/entity-resolution`); this module
  * does not depend on it. A pure function: no I/O, no state, no clock.
  *
  * Input: the RAW author name (not the NFKD-folded `normalizedName`, which decomposes Hangul and
  * strips kana voicing marks). NFKC, then only CJK letters are kept (Han, Hiragana, Katakana,
  * Hangul, U+30FC); interpuncts U+30FB, U+00B7, U+FF65, whitespace, controls and Latin text are
  * dropped. With n = number of kept code points, at most 4 keys, each at most 64 UTF-16 units:
  * {{{
  * NAME_CJK_WHOLE        whole string                        1 <= n <= 16
  * NAME_CJK_PREFIX2      first 2 code points                 n >= 3
  * NAME_CJK_SUFFIX2      last 2 code points                  n >= 3
  * NAME_CJK_FIRST1_LEN   <first code point>:<n>   (coarse)   n >= 2
  * }}}
  * n > 16 gives no key (`NAME_TOO_LONG`). A raw name longer than 512 UTF-16 units is refused before
  * normalization (`NAME_TOO_LONG`, bounds the work per name); an unpaired surrogate is
  * `INVALID_TEXT`.
  */
object CjkNameKeys {
  val Version = "name-keys-cjk/1"
  val MaxKeysPerName = 4
  val MaxKeyChars = 64
  val MaxNameCodePoints = 16
  val MaxRawChars = 512
  val CoarseBlockSizeCap = 200

  val Whole = "NAME_CJK_WHOLE"
  val Prefix2 = "NAME_CJK_PREFIX2"
  val Suffix2 = "NAME_CJK_SUFFIX2"
  val First1Len = "NAME_CJK_FIRST1_LEN"
  val BlockTypes: Vector[String] = Vector(Whole, Prefix2, Suffix2, First1Len)

  val NameTooLong = "NAME_TOO_LONG"
  val InvalidText = "INVALID_TEXT"

  def isCjkCp(cp: Int): Boolean =
    cp == 0x30fc || cp == 0xff70 || {
      UnicodeScript.of(cp) match {
        case UnicodeScript.HAN | UnicodeScript.HIRAGANA | UnicodeScript.KATAKANA |
            UnicodeScript.HANGUL =>
          true
        case _ => false
      }
    }

  private def isInterpunct(cp: Int): Boolean = cp == 0x30fb || cp == 0xb7 || cp == 0xff65

  private def hasUnpairedSurrogate(s: String): Boolean = {
    var i = 0
    while (i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 1
        else return true
      } else if (Character.isLowSurrogate(c)) return true
      i += 1
    }
    false
  }

  /** True if the text has at least one CJK code point (routes a name to this policy). */
  def hasCjk(raw: String): Boolean =
    raw != null && raw.codePoints().anyMatch(cp => isCjkCp(cp))

  private def str(cps: Array[Int], from: Int, until: Int): String =
    new String(cps, from, until - from)

  def keys(raw: String): CjkKeyResult =
    if (raw == null || raw.isEmpty) CjkKeyResult(Vector.empty, None)
    else if (raw.length > MaxRawChars) CjkKeyResult(Vector.empty, Some(NameTooLong))
    else if (hasUnpairedSurrogate(raw)) CjkKeyResult(Vector.empty, Some(InvalidText))
    else {
      val cps = JNormalizer
        .normalize(raw, JNormalizer.Form.NFKC)
        .codePoints()
        .toArray
        .filter(cp => !isInterpunct(cp) && isCjkCp(cp))
      val n = cps.length
      if (n == 0) CjkKeyResult(Vector.empty, None)
      else if (n > MaxNameCodePoints) CjkKeyResult(Vector.empty, Some(NameTooLong))
      else {
        val ks = Vector.newBuilder[CjkKey]
        ks += CjkKey(Whole, str(cps, 0, n), coarse = false)
        if (n >= 3) {
          ks += CjkKey(Prefix2, str(cps, 0, 2), coarse = false)
          ks += CjkKey(Suffix2, str(cps, n - 2, n), coarse = false)
        }
        if (n >= 2) ks += CjkKey(First1Len, str(cps, 0, 1) + ":" + n, coarse = true)
        CjkKeyResult(
          ks.result().filter(_.key.length <= MaxKeyChars).take(MaxKeysPerName),
          None
        )
      }
    }
}
