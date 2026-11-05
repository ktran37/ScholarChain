package org.scholarchain.core

import ViolationCode.*

/** Canonical order for an undirected pair of IDs (coauthor pairs and `COAUTHORED_WITH` edges).
  *
  * Rule: a pair `(a, b)` is canonical if and only if `a.compareTo(b) < 0`. That is UTF-16 code-unit
  * lexicographic order, which equals byte order because the ID grammar is ASCII only. It is
  * case-sensitive and not numeric (`openalex:A10` sorts before `openalex:A9`). Equal IDs are a self
  * pair and are never valid. Every writer must emit the smaller ID first; `canonical` does the
  * ordering.
  */
object PairOrder {

  def isCanonical(first: String, second: String): Boolean = first.compareTo(second) < 0

  /** The pair in canonical order, or `INVALID_PAIR_ORDER` for a self pair. */
  def canonical(x: String, y: String): Either[Violation, (String, String)] =
    if (x == y) Left(Violation(INVALID_PAIR_ORDER, "$", s"self pair '$x' is not a valid pair"))
    else if (isCanonical(x, y)) Right((x, y))
    else Right((y, x))

  /** Violations for a pair that is a self pair or is not already in canonical order. */
  def check(path: String, first: String, second: String): Vector[Violation] =
    if (first == second)
      Vector(Violation(INVALID_PAIR_ORDER, path, s"self pair '$first' is not a valid pair"))
    else if (!isCanonical(first, second))
      Vector(
        Violation(
          INVALID_PAIR_ORDER,
          path,
          s"pair is not in canonical order: '$first' must sort before '$second'"
        )
      )
    else Vector.empty
}
