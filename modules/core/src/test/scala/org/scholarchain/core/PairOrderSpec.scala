package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** The undirected pair canonicalization rule: researcherA is strictly less than researcherB under
  * `String.compareTo` (UTF-16 code-unit order, which is byte order for the ASCII ID grammar).
  */
class PairOrderSpec extends FunSuite with TestSupport {

  test("a pair is canonical when the first ID sorts strictly before the second") {
    assert(PairOrder.isCanonical("openalex:A1", "openalex:A2"))
    assert(PairOrder.isCanonical("openalex:A123", "orcid:0000-0002-1825-0097"))
  }

  test("the reversed pair and the self pair are not canonical") {
    assert(!PairOrder.isCanonical("openalex:A2", "openalex:A1"))
    assert(!PairOrder.isCanonical("openalex:A1", "openalex:A1"))
  }

  test("canonical returns the same ordered pair for either argument order") {
    val fwd = ok(PairOrder.canonical("openalex:A1", "openalex:A2"))
    val rev = ok(PairOrder.canonical("openalex:A2", "openalex:A1"))
    assertEquals(fwd, ("openalex:A1", "openalex:A2"))
    assertEquals(rev, fwd)
  }

  test("canonical rejects a self pair") {
    assertEquals(codeOf(PairOrder.canonical("openalex:A1", "openalex:A1")), INVALID_PAIR_ORDER)
  }

  test("the order is lexicographic, not numeric: A10 sorts before A9") {
    assert(PairOrder.isCanonical("openalex:A10", "openalex:A9"))
    assert(!PairOrder.isCanonical("openalex:A9", "openalex:A10"))
    assertEquals(
      ok(PairOrder.canonical("openalex:A9", "openalex:A10")),
      ("openalex:A10", "openalex:A9")
    )
  }

  test("the order is case-sensitive code-unit order: upper case sorts before lower case") {
    assert(PairOrder.isCanonical("openalex:A1", "openalex:a1"))
  }

  test("check reports INVALID_PAIR_ORDER with the path for a reversed pair and for a self pair") {
    val reversed = PairOrder.check("$", "openalex:A2", "openalex:A1")
    assertEquals(reversed.map(_.code), Vector(INVALID_PAIR_ORDER))
    assertEquals(reversed.head.path, "$")
    assertEquals(
      PairOrder.check("$", "openalex:A1", "openalex:A1").map(_.code),
      Vector(INVALID_PAIR_ORDER)
    )
    assertEquals(PairOrder.check("$", "openalex:A1", "openalex:A2"), Vector.empty)
  }
}
