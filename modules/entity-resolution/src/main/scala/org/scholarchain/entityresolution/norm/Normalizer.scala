package org.scholarchain.entityresolution.norm

import java.lang.Character.UnicodeScript
import java.text.{Normalizer => JNormalizer}
import java.util.Locale
import java.util.regex.{Matcher, Pattern}

import org.scholarchain.core.{Doi, Violation, ViolationCode}

/** Text normalisation, version `norm/1`. Pure and deterministic (no locale, clock or state).
  *
  * Two comparison forms are kept DISTINCT on purpose:
  *   - `exactKey`: NFKC, case folded (ROOT locale), whitespace collapsed, control and format
  *     characters removed. Diacritics are KEPT, so `Müller` and `Muller` differ.
  *   - `looseKey`: `exactKey` plus a script-aware fold: combining marks are removed only from
  *     Latin, Greek and Cyrillic letters (so `ü` becomes `u`), and a fixed table maps the letters
  *     that have no decomposition (`ß`, `æ`, `œ`, `ø`, `đ`, `ð`, `þ`, `ł`, `ı`). Marks of every
  *     other script (Devanagari, Thai, ...) are part of the letter and are kept.
  *
  * Callers use the loose form to FIND a match and the exact form to say how strong the match is.
  */
object Normalizer {
  val Version = "norm/1"

  val MaxTitleLength = 4096
  val MaxNameLength = 512

  private val Marks = Set(
    Character.NON_SPACING_MARK.toInt,
    Character.COMBINING_SPACING_MARK.toInt,
    Character.ENCLOSING_MARK.toInt
  )

  private def isLineOrSpace(cp: Int): Boolean =
    cp == ' ' || cp == '\t' || cp == '\n' || cp == '\r' || cp == '\f' || cp == 0x0b ||
      Character.getType(cp) == Character.SPACE_SEPARATOR ||
      Character.getType(cp) == Character.LINE_SEPARATOR ||
      Character.getType(cp) == Character.PARAGRAPH_SEPARATOR

  private def hasUnpairedSurrogate(s: String): Boolean = {
    var i = 0
    var bad = false
    while (i < s.length && !bad) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1))) i += 1 else bad = true
      } else if (Character.isLowSurrogate(c)) bad = true
      i += 1
    }
    bad
  }

  private[norm] def violation(path: String, message: String): Violation =
    Violation(ViolationCode.INVALID_VALUE, path, message)

  /** Null, over-long or ill-formed (unpaired surrogate) text is refused. */
  def check(path: String, raw: String, max: Int): Either[Violation, String] =
    if (raw == null) Left(Violation(ViolationCode.MISSING_FIELD, path, "is required"))
    else if (raw.length > max) Left(violation(path, s"must not exceed $max characters"))
    else if (hasUnpairedSurrogate(raw)) Left(violation(path, "contains an unpaired surrogate"))
    else Right(raw)

  def nfkc(s: String): String = JNormalizer.normalize(s, JNormalizer.Form.NFKC)

  /** NFKC; every whitespace-like code point becomes one space; control and format characters are
    * removed; unpaired surrogates are dropped; runs of spaces collapse; edges are trimmed.
    */
  def clean(s: String): String = {
    val out = new java.lang.StringBuilder
    var lastSpace = true
    nfkc(s).codePoints().forEach { cp =>
      if (isLineOrSpace(cp)) {
        if (!lastSpace) { out.append(' '); lastSpace = true }
      } else {
        val t = Character.getType(cp)
        if (t == Character.CONTROL || t == Character.FORMAT || t == Character.SURROGATE) ()
        else { out.appendCodePoint(cp); lastSpace = false }
      }
    }
    val r = out.toString
    if (r.endsWith(" ")) r.dropRight(1) else r
  }

  def exactKey(s: String): String = if (s == null) "" else clean(s).toLowerCase(Locale.ROOT)

  private val Special: Map[Int, String] = Map(
    0x00df -> "ss",
    0x00e6 -> "ae",
    0x0153 -> "oe",
    0x00f8 -> "o",
    0x0111 -> "d",
    0x00f0 -> "d",
    0x00fe -> "th",
    0x0142 -> "l",
    0x0131 -> "i",
    0x1e9e -> "ss"
  )

  private def westernScript(cp: Int): Boolean =
    UnicodeScript.of(cp) match {
      case UnicodeScript.LATIN | UnicodeScript.GREEK | UnicodeScript.CYRILLIC => true
      case _                                                                  => false
    }

  /** Removes combining marks that sit on Latin, Greek or Cyrillic base letters only. */
  private def stripWesternMarks(s: String): String = {
    val nfd = JNormalizer.normalize(s, JNormalizer.Form.NFD)
    val out = new java.lang.StringBuilder
    var westernBase = false
    nfd.codePoints().forEach { cp =>
      val isMark = Marks.contains(Character.getType(cp))
      if (isMark && westernBase) ()
      else {
        out.appendCodePoint(cp)
        if (!isMark) westernBase = westernScript(cp)
      }
    }
    JNormalizer.normalize(out.toString, JNormalizer.Form.NFC)
  }

  def looseKey(s: String): String =
    if (s == null) ""
    else {
      val e = exactKey(s)
      val sb = new java.lang.StringBuilder
      e.codePoints().forEach { cp =>
        Special.get(cp) match {
          case Some(r) => sb.append(r)
          case None    => sb.appendCodePoint(cp)
        }
      }
      stripWesternMarks(sb.toString)
    }

  private val Apostrophes = "['’ʼ`´]".r
  private val Separators = Pattern.compile("[^\\p{L}\\p{N}\\p{M}]+")

  private def splitTokens(folded: String): Vector[String] =
    Separators
      .split(Apostrophes.replaceAllIn(folded, ""))
      .iterator
      .filter(_.nonEmpty)
      .toVector

  /** Loose tokens: apostrophes join (`o'brien` is `obrien`), every other punctuation separates. */
  def tokens(s: String): Vector[String] = splitTokens(looseKey(s))

  /** The same split on the exact (diacritic-keeping) form. */
  def exactTokens(s: String): Vector[String] = splitTokens(exactKey(s))

  // ---- title markup ------------------------------------------------------------------------------

  private val TagNames =
    "(?:i|b|u|em|strong|sub|sup|span|p|br|a|math|mi|mn|mo|mrow|msub|msup|msubsup|mfrac|msqrt|mtext|" +
      "mover|munder|mtable|mtr|mtd|mspace|semantics|annotation|title|abstract|sec|italic|bold|sc|" +
      "monospace|inline-formula|tex-math|styled-content|ext-link|small|tt|code|div|font|var|cite)"

  /** N8: attributes must be `name=value` pairs, so prose such as `a<b and c>d` is not a tag. */
  private val Attrs =
    "(?:\\s+[A-Za-z_:][-A-Za-z0-9_:.]*\\s*=\\s*(?:\"[^\"<>]*\"|'[^'<>]*'|[^\\s\"'<>=]+)){0,20}\\s*"
  private val Tag =
    Pattern.compile(
      "</?(?:[A-Za-z][A-Za-z0-9]*:)?" + TagNames + Attrs + "/?>",
      Pattern.CASE_INSENSITIVE
    )
  private val BlockTag =
    Pattern.compile("(?i)</?(?:p|br|div|sec|title|abstract)" + Attrs + "/?>")
  private val Entity =
    Pattern.compile("&(?:#([0-9]{1,7})|#[xX]([0-9A-Fa-f]{1,6})|(amp|lt|gt|quot|apos|nbsp));")
  private val TexAccent = Pattern.compile("\\{?\\\\([\"'`^~=.])\\s*\\{?([A-Za-z])\\}?\\}?")
  private val TexLetterAccent = Pattern.compile("\\{?\\\\([cvuHr])\\s*\\{([A-Za-z])\\}\\}?")
  private val TexText =
    Pattern.compile(
      "\\\\(?:textit|textbf|emph|textrm|texttt|textsc|textsf|mathrm|mathit|mathbf|mathcal|text)\\{([^{}]*)\\}"
    )
  private val TexMath = Pattern.compile("\\$(?=\\S)([^$\\n]{1,200}?)(?<=\\S)\\$")
  private val TexCommand = Pattern.compile("\\\\([A-Za-z]{2,})")

  private val AccentMarks = Map(
    '"' -> '̈',
    '\'' -> '́',
    '`' -> '̀',
    '^' -> '̂',
    '~' -> '̃',
    '=' -> '̄',
    '.' -> '̇',
    'c' -> '̧',
    'v' -> '̌',
    'u' -> '̆',
    'H' -> '̋',
    'r' -> '̊'
  )

  private def replaceAll(p: Pattern, in: String)(f: Matcher => String): String = {
    val m = p.matcher(in)
    val sb = new java.lang.StringBuffer
    while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(f(m)))
    m.appendTail(sb)
    sb.toString
  }

  private def decodeEntities(s: String): String =
    replaceAll(Entity, s) { m =>
      def cp(n: Int): String =
        if (n > 0 && n <= 0x10ffff && !(n >= 0xd800 && n <= 0xdfff))
          new String(Character.toChars(n))
        else m.group(0)
      if (m.group(1) != null) cp(m.group(1).toInt)
      else if (m.group(2) != null) cp(Integer.parseInt(m.group(2), 16))
      else
        m.group(3) match {
          case "amp"  => "&"
          case "lt"   => "<"
          case "gt"   => ">"
          case "quot" => "\""
          case "apos" => "'"
          case _      => " "
        }
    }

  private def texAccents(s: String): String = {
    val a = replaceAll(TexAccent, s)(m => m.group(2) + AccentMarks(m.group(1).charAt(0)))
    val b = replaceAll(TexLetterAccent, a)(m => m.group(2) + AccentMarks(m.group(1).charAt(0)))
    JNormalizer.normalize(b, JNormalizer.Form.NFC)
  }

  /** Removes HTML, MathML and JATS tags (a fixed list of tag names; `a < b` is not a tag), decodes
    * HTML character references (bounded, valid code points only; unknown entities are kept), turns
    * TeX accents and simple text commands into the text they stand for, and collapses whitespace.
    */
  def stripTitleMarkup(raw: String): Either[Violation, String] =
    check("title", raw, MaxTitleLength).map { t =>
      val blocks = BlockTag.matcher(t).replaceAll(" ")
      val noTags = Tag.matcher(blocks).replaceAll("")
      var tex = texAccents(noTags)
      var n = 0
      while (n < 3 && TexText.matcher(tex).find()) {
        tex = replaceAll(TexText, tex)(_.group(1))
        n += 1
      }
      tex = replaceAll(TexMath, tex)(_.group(1))
      tex = replaceAll(TexCommand, tex)(_.group(1))
      clean(decodeEntities(tex))
    }

  /** Comparison key of a title: markup removed, loose form, tokens joined by one space. */
  def titleKey(raw: String): Either[Violation, String] =
    stripTitleMarkup(raw).map(t => tokens(t).mkString(" "))

  /** The one DOI canonicaliser (core `Doi.canonical`), re-exported so callers do not add a second.
    */
  def doi(raw: String): Either[Violation, String] = Doi.canonical(raw)
}
