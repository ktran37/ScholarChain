package org.scholarchain.entityresolution.norm

import java.lang.Character.UnicodeScript

import org.scholarchain.core.{Violation, ViolationCode}

/** Script class of a name. `LATIN` stands for Latin, Greek and Cyrillic (alphabetic, Western
  * order).
  */
enum NameScript {
  case LATIN, CJK_SPACELESS, CJK_SPACED, MIXED, OTHER
}

/** A parsed author name. All token fields are folded; `*Exact` keep diacritics.
  *
  * @param givenNames
  *   loose given-name tokens (an initial is a one-character token)
  * @param surname
  *   loose surname, possibly several words (particles, hyphenated parts)
  * @param compactCjk
  *   all CJK characters of a spaceless or spaced CJK name, concatenated (NFKC, interpuncts
  *   removed); no surname/given split is invented for a spaceless name (H2)
  */
final case class ParsedName(
    raw: String,
    display: String,
    script: NameScript,
    givenNames: Vector[String],
    givenExact: Vector[String],
    surname: String,
    surnameExact: String,
    generational: Option[String],
    dblpSuffix: Option[String],
    compactCjk: Option[String]
) {
  def givenIsInitialOnly: Boolean =
    givenNames.nonEmpty && givenNames.forall(t => t.codePointCount(0, t.length) == 1)
  def looseFull: String =
    compactCjk.getOrElse((givenNames :+ surname).filter(_.nonEmpty).mkString(" "))
  def exactFull: String =
    compactCjk.getOrElse((givenExact :+ surnameExact).filter(_.nonEmpty).mkString(" "))
  def tokenSet: Set[String] =
    compactCjk.fold((givenNames :+ surname).flatMap(_.split(' ')).toSet)(Set(_))
  def hasSurnameAndGiven: Boolean =
    script != NameScript.CJK_SPACELESS && surname.nonEmpty && givenNames.nonEmpty
}

object NameParser {

  private val Particles = Set(
    "van",
    "von",
    "der",
    "den",
    "de",
    "del",
    "della",
    "di",
    "da",
    "dos",
    "das",
    "du",
    "la",
    "le",
    "bin",
    "ibn",
    "al",
    "el",
    "ter",
    "ten",
    "st",
    "y",
    "zu",
    "af",
    "av"
  )
  private val Generational = Set("jr", "sr", "ii", "iii", "iv")
  private val DblpSuffix = "^(.*\\S)\\s+([0-9]{4})$".r
  private val DottedInitials = "^(?:\\p{L}\\.)+\\p{L}?\\.?$".r
  private val CapsRun = "^[A-Z]{2,3}$".r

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

  private def initialsOf(token: String): Vector[String] =
    token.filter(Character.isLetter(_)).map(_.toString).toVector

  /** Given-name tokens of one whitespace-separated word. */
  private def givenWord(w: String, expandCapsRun: Boolean): Vector[(String, String)] = {
    val pieces: Vector[String] =
      if (DottedInitials.matches(w)) initialsOf(w)
      else if (expandCapsRun && CapsRun.matches(w)) initialsOf(w)
      else Normalizer.exactTokens(w)
    pieces.map(p => (Normalizer.exactKey(p), Normalizer.looseKey(p)))
  }

  private def lettersOnly(cleaned: String): Vector[Int] =
    cleaned.codePoints().toArray.toVector.filter(Character.isLetter(_))

  def parse(raw: String, dblp: Boolean = false): Either[Violation, ParsedName] =
    Normalizer.check("name", raw, Normalizer.MaxNameLength).flatMap { _ =>
      val cleaned = Normalizer.clean(raw)
      if (cleaned.isEmpty) Left(Violation(ViolationCode.INVALID_VALUE, "name", "is blank"))
      else {
        val (base, suffix) =
          if (dblp)
            cleaned match {
              case DblpSuffix(b, s) => (b, Some(s))
              case other            => (other, None)
            }
          else (cleaned, None)
        val letters = lettersOnly(base)
        val cjk = letters.count(isCjkCp)
        val script =
          if (letters.isEmpty) NameScript.OTHER
          else if (cjk == 0) {
            if (letters.forall(westernLetter)) NameScript.LATIN else NameScript.OTHER
          } else if (cjk == letters.size) {
            if (base.exists(c => Character.isWhitespace(c) || c == ',')) NameScript.CJK_SPACED
            else NameScript.CJK_SPACELESS
          } else NameScript.MIXED
        script match {
          case NameScript.CJK_SPACELESS | NameScript.CJK_SPACED =>
            val cps = base.codePoints().toArray.filter(isCjkCp)
            val compact = new String(cps, 0, cps.length)
            val tokens = base.split("[\\s,]+").toVector.filter(_.nonEmpty)
            val (sn, gv) =
              if (script == NameScript.CJK_SPACELESS) (compact, Vector.empty[String])
              else (tokens.head, tokens.tail)
            Right(
              ParsedName(raw, base, script, gv, gv, sn, sn, None, suffix, Some(compact))
            )
          case _ => Right(western(raw, base, script, suffix))
        }
      }
    }

  private def westernLetter(cp: Int): Boolean =
    UnicodeScript.of(cp) match {
      case UnicodeScript.LATIN | UnicodeScript.GREEK | UnicodeScript.CYRILLIC |
          UnicodeScript.COMMON | UnicodeScript.INHERITED =>
        true
      case _ => false
    }

  private def western(
      raw: String,
      base: String,
      script: NameScript,
      suffix: Option[String]
  ): ParsedName = {
    // For MIXED names the CJK words are not part of the Latin parse.
    val words0 = base.split(" ").toVector.filter(_.nonEmpty)
    val words =
      if (script == NameScript.MIXED)
        words0
          .map(w => w.codePoints().toArray.filterNot(isCjkCp))
          .map(a => new String(a, 0, a.length))
      else words0
    val text = words.filter(_.nonEmpty).mkString(" ")
    val commaParts = text.split(",").toVector.map(_.trim).filter(_.nonEmpty)

    def surnameOf(part: String): (String, String) = {
      val ex = Normalizer.exactTokens(part)
      (ex.mkString(" "), ex.map(Normalizer.looseKey).mkString(" "))
    }
    def splitGen(ws: Vector[String]): (Vector[String], Option[String]) = {
      val last = ws.lastOption.map(w => Normalizer.looseKey(w).replace(".", ""))
      if (ws.size >= 2 && last.exists(Generational.contains)) (ws.init, last) else (ws, None)
    }

    if (commaParts.size >= 2) {
      val (sx, sl) = surnameOf(commaParts(0))
      val givenPart = commaParts(1).split(" ").toVector.filter(_.nonEmpty)
      val (gws, gen1) = splitGen(givenPart)
      val gen2 = commaParts
        .lift(2)
        .map(p => Normalizer.looseKey(p).replace(".", ""))
        .filter(Generational.contains)
      val toks = gws.flatMap(givenWord(_, expandCapsRun = true))
      ParsedName(
        raw,
        base,
        script,
        toks.map(_._2),
        toks.map(_._1),
        sl,
        sx,
        gen1.orElse(gen2),
        suffix,
        None
      )
    } else {
      val ws0 = text.split(" ").toVector.filter(_.nonEmpty)
      val (wsUsed, genOk) = if (ws0.size >= 3) splitGen(ws0) else (ws0, None)
      if (wsUsed.size == 1) {
        val (sx, sl) = surnameOf(wsUsed.head)
        ParsedName(raw, base, script, Vector.empty, Vector.empty, sl, sx, genOk, suffix, None)
      } else {
        // surname = last word plus preceding particles; the rest is the given part
        var cut = wsUsed.size - 1
        while (cut > 1 && Particles.contains(Normalizer.looseKey(wsUsed(cut - 1)).replace(".", "")))
          cut -= 1
        val surnameWords = wsUsed.drop(cut)
        val givenWords = wsUsed.take(cut)
        val (sx, sl) = surnameOf(surnameWords.mkString(" "))
        val toks = givenWords.flatMap(givenWord(_, expandCapsRun = true))
        ParsedName(raw, base, script, toks.map(_._2), toks.map(_._1), sl, sx, genOk, suffix, None)
      }
    }
  }
}
