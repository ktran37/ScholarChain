package org.scholarchain.rag.runtime

import java.text.Normalizer
import java.util.Locale

/** Folds a user-supplied person name to the form of the graph's `Researcher.normalizedName`
  * (`rag-name-fold/1`). It mirrors hadoop `TextNorm.normalizeName` (read 2026-11-14 at HEAD
  * `fd8271c`, `modules/hadoop/src/main/scala/org/scholarchain/hadoop/TextNorm.scala`): a DBLP
  * homonym suffix (` 0001`) removed, `Family, Given` turned into `Given Family`, then NFKD,
  * combining marks removed, lower case (`Locale.ROOT`), a fixed letter map (`ø ł đ ß æ œ þ ð ı`),
  * format characters (`Cf`) deleted, every other non-letter non-digit a separator, runs collapsed.
  * rag cannot depend on `hadoop` (module boundaries), so this is a copy; a change there is a change
  * here, and the module test pins the sample names of the Phase 7 graph.
  */
object NameFold {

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
      val lower =
        Marks
          .replaceAllIn(Normalizer.normalize(s, Normalizer.Form.NFKD), "")
          .toLowerCase(Locale.ROOT)
      val sb = new StringBuilder(lower.length)
      var lastSpace = true
      lower.codePoints().forEach { cp =>
        val replacement = if (cp < 0x10000) Special.get(cp.toChar) else None
        replacement match {
          case Some(r) => sb.append(r); lastSpace = false
          case None    =>
            if (Character.getType(cp) == Character.FORMAT) ()
            else if (Character.isLetterOrDigit(cp)) {
              sb.appendAll(Character.toChars(cp)); lastSpace = false
            } else if (!lastSpace) { sb.append(' '); lastSpace = true }
        }
      }
      sb.toString.trim
    }

  /** The folded person name (homonym suffix and `Family, Given` handled first). */
  def normalizeName(raw: String): String = {
    val bare = if (raw == null) "" else HomonymSuffix.replaceFirstIn(raw.trim, "")
    val ordered = bare.split(",", -1) match {
      case Array(family, givenNames) if family.trim.nonEmpty && givenNames.trim.nonEmpty =>
        givenNames.trim + " " + family.trim
      case _ => bare
    }
    fold(ordered)
  }

  /** The tokens of a folded name. */
  def tokens(folded: String): Vector[String] = folded.split(" ").toVector.filter(_.nonEmpty)

  /** True when every given-name token of `query` is one letter (an initial) or there is none. */
  def initialsOnly(query: Vector[String]): Boolean =
    query.dropRight(1).forall(t => t.codePointCount(0, t.length) == 1)

  /** Most given-name tokens a query may have for a compatible match (`rag-identity-resolution/2`).
    */
  val MaxQueryGivenNames: Int = 4

  /** Whether a candidate's folded name may name the same person as the folded query: equal surnames
    * (last token), and each given-name position equal or an initial of the other (the longer list
    * may have extra middle names).
    *
    * Bound (`rag-identity-resolution/2`, Phase 9 repair 07, review round 1 finding 5): `q.zip(c)`
    * compares only the shorter list, so a query with many extra tokens matched any candidate. The
    * query's given names are now at most `MaxQueryGivenNames`, at most one more than the
    * candidate's, and hold no digit; the candidate may still have more middle names than the query.
    * This rule is part of the identity policy, not of the name fold (`rag-name-fold/1` unchanged).
    */
  def compatible(query: Vector[String], candidate: Vector[String]): Boolean =
    query.nonEmpty && candidate.nonEmpty && query.last == candidate.last && {
      val q = query.dropRight(1)
      val c = candidate.dropRight(1)
      q.size <= MaxQueryGivenNames && q.size <= c.size + 1 && !query.exists(_.exists(_.isDigit)) &&
      q.zip(c).forall { (a, b) =>
        a == b || (a.length == 1 && b.startsWith(a)) || (b.length == 1 && a.startsWith(b))
      }
    }
}
