package org.scholarchain.entityresolution.review

import java.text.Normalizer
import java.util.Locale

/** Deterministic text folding used only to PROPOSE review candidates and to describe evidence to
  * the human reviewer. Nothing here decides identity. Rule version: `review-text-norm/1`.
  *
  * Folding: Unicode NFKD, combining marks removed, lower case (ROOT locale), every run of
  * non-letter and non-digit characters is a separator. Known limits: letters without a
  * decomposition (for example `o` with stroke, `ss` ligature) are kept as they are, and a spaceless
  * CJK name is ONE token (so it has no given/surname split; this is the H2 candidate-recall gap and
  * is reported, not hidden).
  */
object TextNorm {
  val Version = "review-text-norm/1"

  private val Marks = "\\p{M}+".r
  private val DblpSuffix = "^(.*\\S)\\s+([0-9]{4})$".r
  private val Cjk = "[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}]".r

  def fold(s: String): String =
    Marks.replaceAllIn(Normalizer.normalize(s, Normalizer.Form.NFKD), "").toLowerCase(Locale.ROOT)

  def tokens(s: String): Vector[String] =
    fold(s).split("[^\\p{L}\\p{N}]+").iterator.filter(_.nonEmpty).toVector

  def hasCjk(s: String): Boolean = Cjk.findFirstIn(s).isDefined

  /** Token-set Jaccard similarity in [0, 1]; both empty gives 0 (no evidence, not agreement). */
  def jaccard(a: String, b: String): Double = {
    val x = tokens(a).toSet
    val y = tokens(b).toSet
    if (x.isEmpty || y.isEmpty) 0.0
    else x.intersect(y).size.toDouble / x.union(y).size.toDouble
  }

  /** Splits a DBLP homonym suffix (`Name 0001`) off a name. The suffix is a DBLP curation claim. */
  def splitDblpSuffix(raw: String): (String, Option[String]) = raw.trim match {
    case DblpSuffix(base, suffix) => (base, Some(suffix))
    case other                    => (other, None)
  }
}

/** How two names relate after folding. Evidence for the reviewer, not a decision. */
enum NameRelation {
  case EXACT, ORDER_VARIANT, INITIALS_COMPATIBLE, SAME_SURNAME_INITIAL, DIFFERENT
}

/** A parsed name: the last folded token is the surname, the others are given tokens. */
final case class NameKey(
    raw: String,
    givenNames: Vector[String],
    surname: String,
    dblpSuffix: Option[String]
) {
  def allTokens: Vector[String] = givenNames :+ surname
  def full: String = if (surname.isEmpty) "" else allTokens.mkString(" ")
  def firstInitial: String = givenNames.headOption.flatMap(_.headOption).fold("")(_.toString)
  def hasCjk: Boolean = TextNorm.hasCjk(raw)

  /** Key of "the same named entity" used by grouping: folded full name plus the DBLP suffix. */
  def entityKey: String = full + dblpSuffix.fold("")(s => " " + s)
}

object NameKey {

  def parse(raw: String, dblp: Boolean): NameKey = {
    val (base, suffix) = if (dblp) TextNorm.splitDblpSuffix(raw) else (raw.trim, None)
    val t = TextNorm.tokens(base)
    if (t.isEmpty) NameKey(raw, Vector.empty, "", suffix)
    else NameKey(raw, t.init, t.last, suffix)
  }

  private def compatibleGiven(a: Vector[String], b: Vector[String]): Boolean =
    a.nonEmpty && b.nonEmpty && a.zip(b).forall { case (x, y) =>
      x == y || (x.length == 1 && y.startsWith(x)) || (y.length == 1 && x.startsWith(y))
    }

  def relation(a: NameKey, b: NameKey): NameRelation =
    if (a.full.isEmpty || b.full.isEmpty) NameRelation.DIFFERENT
    else if (a.full == b.full) NameRelation.EXACT
    else if (a.allTokens.sorted == b.allTokens.sorted) NameRelation.ORDER_VARIANT
    else if (a.surname == b.surname) {
      if (compatibleGiven(a.givenNames, b.givenNames)) NameRelation.INITIALS_COMPATIBLE
      else if (a.firstInitial.nonEmpty && a.firstInitial == b.firstInitial)
        NameRelation.SAME_SURNAME_INITIAL
      else NameRelation.DIFFERENT
    } else NameRelation.DIFFERENT

  /** Fixed, versioned list of very frequent surnames (folded). Used only for the COMMON_NAME tag.
    */
  val CommonSurnamesVersion = "common-surnames/1"
  val CommonSurnames: Set[String] = Set(
    "wang",
    "li",
    "zhang",
    "liu",
    "chen",
    "yang",
    "huang",
    "zhao",
    "wu",
    "zhou",
    "xu",
    "sun",
    "ma",
    "zhu",
    "hu",
    "guo",
    "he",
    "lin",
    "gao",
    "luo",
    "zheng",
    "liang",
    "xie",
    "tang",
    "han",
    "kim",
    "lee",
    "park",
    "choi",
    "jung",
    "kang",
    "cho",
    "yoon",
    "singh",
    "kumar",
    "sharma",
    "patel",
    "khan",
    "smith",
    "johnson",
    "brown",
    "garcia",
    "martinez",
    "nguyen",
    "tran",
    "le"
  )
}
