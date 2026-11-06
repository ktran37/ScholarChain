package org.scholarchain.hadoop

import java.text.Normalizer
import java.util.Locale

/** Deterministic, Unicode-aware text folding. No locale dependence: case folding uses
  * `Locale.ROOT`, and the result never depends on the JVM default locale or time zone.
  *
  * `fold(s)`: NFKD decomposition, removal of combining marks, lower-casing, a fixed map for letters
  * that NFKD does not decompose (`ø ł đ ß æ œ þ ð ı`), then every character that is not a Unicode
  * letter or digit becomes a space and runs of spaces collapse. Letters of other scripts (Greek,
  * Cyrillic, CJK, ...) are kept as they are (lower-cased where the script has case).
  *
  * Invisible format characters (Unicode category Cf: soft hyphen U+00AD, zero-width space,
  * non-joiner and joiner U+200B..U+200D, word joiner U+2060, BOM / zero-width no-break space
  * U+FEFF, the directional marks, ...) are DELETED, not turned into separators: they sit inside a
  * word without splitting it, so "Ann M<U+00AD>üller" folds to `ann muller` and a title
  * "lear<U+200B>ning" to `learning`. Other non-letters and non-digits (spaces, tabs, punctuation,
  * control characters Cc) stay separators.
  */
object TextNorm {

  /** `s` cut to at most `max` UTF-16 units, never between the two halves of a surrogate pair (so
    * the result may be one unit shorter). `max` below 0 is treated as 0.
    */
  def cut(s: String, max: Int): String =
    if (s == null) ""
    else if (max <= 0) ""
    else if (s.length <= max) s
    else if (
      Character.isHighSurrogate(s.charAt(max - 1)) && Character.isLowSurrogate(s.charAt(max))
    )
      s.substring(0, max - 1)
    else s.substring(0, max)

  /** The first code point of `s` as a string ("" for an empty string). */
  def firstCodePoint(s: String): String =
    if (s == null || s.isEmpty) "" else s.substring(0, s.offsetByCodePoints(0, 1))

  /** Number of code points. */
  def length(s: String): Int = s.codePointCount(0, s.length)

  private val Special: Map[Char, String] = Map(
    'ø' -> "o",
    'ł' -> "l",
    'đ' -> "d",
    'ß' -> "ss",
    'æ' -> "ae",
    'œ' -> "oe",
    'þ' -> "th",
    'ð' -> "d",
    'ı' -> "i"
  )

  private val Marks = "\\p{M}+".r
  private val HomonymSuffix = "\\s+[0-9]{4}$".r

  def fold(s: String): String =
    if (s == null) ""
    else {
      val decomposed = Normalizer.normalize(s, Normalizer.Form.NFKD)
      val noMarks = Marks.replaceAllIn(decomposed, "")
      val lower = noMarks.toLowerCase(Locale.ROOT)
      val sb = new StringBuilder(lower.length)
      var lastSpace = true
      // by code point: a supplementary-plane letter (CJK Extension B, Mathematical letters folded by
      // NFKD, ...) is one letter, not two surrogate chars that would each become a space
      lower.codePoints().forEach { cp =>
        val replacement = if (cp < 0x10000) Special.get(cp.toChar) else None
        replacement match {
          case Some(r) =>
            sb.append(r); lastSpace = false
          case None =>
            if (Character.getType(cp) == Character.FORMAT) () // deleted, joins the text around it
            else if (Character.isLetterOrDigit(cp)) {
              sb.appendAll(Character.toChars(cp)); lastSpace = false
            } else if (!lastSpace) { sb.append(' '); lastSpace = true }
        }
      }
      sb.toString.trim
    }

  /** A normalised title: folded text. */
  def normalizeTitle(raw: String): String = fold(raw)

  /** DBLP appends a 4-digit homonym suffix to a person's name (`Manish Singh 0001`). It is part of
    * the raw name and is removed here for the normalised name.
    */
  def stripHomonymSuffix(raw: String): String =
    if (raw == null) "" else HomonymSuffix.replaceFirstIn(raw.trim, "")

  /** Normalised person name: homonym suffix removed, `Family, Given` turned into `Given Family`,
    * then folded.
    */
  def normalizeName(raw: String): String = {
    val bare = stripHomonymSuffix(raw)
    val ordered = bare.split(",", -1) match {
      case Array(family, givenNames) if family.trim.nonEmpty && givenNames.trim.nonEmpty =>
        givenNames.trim + " " + family.trim
      case _ => bare
    }
    fold(ordered)
  }
}

/** A parsed normalised person name. */
final case class NameParts(tokens: Vector[String]) {
  def surname: String = tokens.lastOption.getOrElse("")
  def givenTokens: Vector[String] = if (tokens.size <= 1) Vector.empty else tokens.init
  // first CODE POINT, never half of a surrogate pair
  def initials: String = givenTokens.map(TextNorm.firstCodePoint).mkString
  def firstInitial: String = givenTokens.headOption.map(TextNorm.firstCodePoint).getOrElse("")
}

object NameParts {
  def of(normalizedName: String): NameParts =
    NameParts(normalizedName.split(" ").toVector.filter(_.nonEmpty))
}

/** Blocking keys. Each returns `None` when the inputs cannot give a usable key. */
object BlockingKeys {
  val NameInitials = "NAME_INITIALS"
  val NameToken = "NAME_TOKEN"
  val TitleYear = "TITLE_YEAR"
  val VenueYear = "VENUE_YEAR"
  val DoiExact = "DOI_EXACT"

  /** `surname|first initial`, from a normalised name. Needs a surname and an initial. */
  def surnameInitial(normalizedName: String): Option[String] = {
    val p = NameParts.of(normalizedName)
    Option.when(p.surname.nonEmpty && p.firstInitial.nonEmpty)(s"${p.surname}|${p.firstInitial}")
  }

  /** Sorted, de-duplicated name tokens joined by `+`; catches token-order variants. Needs at least
    * two tokens.
    */
  def nameToken(normalizedName: String): Option[String] = {
    val toks = NameParts.of(normalizedName).tokens.distinct.sorted
    Option.when(toks.size >= 2)(toks.mkString("+"))
  }

  /** First `n` folded title tokens plus the year (default 6 tokens). Needs year and 3+ tokens. */
  def titleYear(normalizedTitle: String, year: Option[Int], n: Int = 6): Option[String] = {
    val toks = normalizedTitle.split(" ").toVector.filter(_.nonEmpty)
    year.filter(_ => toks.size >= 3).map(y => s"${toks.take(n).mkString(" ")}|$y")
  }

  /** Folded venue plus year. */
  def venueYear(normalizedVenue: String, year: Option[Int]): Option[String] =
    year.filter(_ => normalizedVenue.nonEmpty).map(y => s"$normalizedVenue|$y")
}

/** Deterministic pair features for two normalised names. `featureVersion = name-features-v1`.
  *
  * All values are finite numbers in [0, 1]:
  *   - `surname_equal`: 1 if the surnames (last tokens) are equal;
  *   - `first_initial_equal`: 1 if both have a given name and the first initials are equal;
  *   - `initials_compatible`: 1 if the shorter initials string is a prefix of the longer;
  *   - `given_prefix_compatible`: 1 if every aligned given token is equal or one is the other's
  *     initial;
  *   - `token_jaccard`: |tokens in common| / |all tokens|;
  *   - `edit_similarity`: 1 - Levenshtein(a, b) / max(len a, len b).
  */
object NameFeatures {
  val Version = "name-features-v1"

  def levenshtein(a: String, b: String): Int = {
    val prev = Array.tabulate(b.length + 1)(identity)
    val cur = new Array[Int](b.length + 1)
    var i = 1
    while (i <= a.length) {
      cur(0) = i
      var j = 1
      while (j <= b.length) {
        val cost = if (a.charAt(i - 1) == b.charAt(j - 1)) 0 else 1
        cur(j) = math.min(math.min(cur(j - 1) + 1, prev(j) + 1), prev(j - 1) + cost)
        j += 1
      }
      System.arraycopy(cur, 0, prev, 0, cur.length)
      i += 1
    }
    prev(b.length)
  }

  def pair(nameA: String, nameB: String): Map[String, Double] = {
    val (pa, pb) = (NameParts.of(nameA), NameParts.of(nameB))
    def b(x: Boolean): Double = if (x) 1.0 else 0.0
    val (ia, ib) = (pa.initials, pb.initials)
    val shorter = if (ia.length <= ib.length) ia else ib
    val longer = if (ia.length <= ib.length) ib else ia
    val aligned = pa.givenTokens.zip(pb.givenTokens)
    val ta = pa.tokens.toSet
    val tb = pb.tokens.toSet
    val union = (ta union tb).size
    val maxLen = math.max(nameA.length, nameB.length)
    Map(
      "surname_equal" -> b(pa.surname.nonEmpty && pa.surname == pb.surname),
      "first_initial_equal" -> b(pa.firstInitial.nonEmpty && pa.firstInitial == pb.firstInitial),
      "initials_compatible" -> b(shorter.nonEmpty && longer.startsWith(shorter)),
      "given_prefix_compatible" -> b(
        aligned.nonEmpty && aligned.forall((x, y) =>
          x == y || (TextNorm.length(x) == 1 && y.startsWith(x)) ||
            (TextNorm.length(y) == 1 && x.startsWith(y))
        )
      ),
      "token_jaccard" -> (if (union == 0) 0.0 else (ta intersect tb).size.toDouble / union),
      "edit_similarity" -> (if (maxLen == 0) 0.0
                            else 1.0 - levenshtein(nameA, nameB).toDouble / maxLen)
    )
  }
}
