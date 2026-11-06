package org.scholarchain.hadoop

import org.scholarchain.core.PairOrder

class PairExpansionSpec extends munit.FunSuite {

  private def team(n: Int): Vector[String] = (1 to n).map(i => f"orcid:$i%04d").toVector

  test("pairCount is n*(n-1)/2 and never overflows Int") {
    assertEquals(PairExpansion.pairCount(0), 0L)
    assertEquals(PairExpansion.pairCount(1), 0L)
    assertEquals(PairExpansion.pairCount(2), 1L)
    assertEquals(PairExpansion.pairCount(10), 45L)
    assertEquals(PairExpansion.pairCount(100000L), 4999950000L)
  }

  test("hand-checked: teams of 0, 1, 2, 3, 4, 5 and 10 members") {
    val expected = Map(0 -> 0, 1 -> 0, 2 -> 1, 3 -> 3, 4 -> 6, 5 -> 10, 10 -> 45)
    expected.foreach { (n, pairs) =>
      val e = PairExpansion.expand(team(n), 100)
      assertEquals(e.pairs.size, pairs, s"team of $n")
      assertEquals(e.overflow, None)
      assertEquals(e.distinctMembers, n)
    }
  }

  test("hand-checked pairs: team of 3 is A-B, A-C, B-C; team of 4 adds D") {
    assertEquals(
      PairExpansion.expand(Vector("C", "A", "B"), 10).pairs,
      Vector(("A", "B"), ("A", "C"), ("B", "C"))
    )
    assertEquals(
      PairExpansion.expand(Vector("D", "B", "A", "C"), 10).pairs,
      Vector(("A", "B"), ("A", "C"), ("A", "D"), ("B", "C"), ("B", "D"), ("C", "D"))
    )
  }

  test("every pair is canonical and distinct; output does not depend on input order") {
    val ids = team(12)
    val a = PairExpansion.expand(ids, 100).pairs
    val b = PairExpansion.expand(ids.reverse, 100).pairs
    assertEquals(a, b)
    assert(a.forall((x, y) => PairOrder.isCanonical(x, y)))
    assertEquals(a.distinct.size, a.size)
  }

  test("duplicate ids are one member: no self pair, counted") {
    val e = PairExpansion.expand(Vector("A", "B", "A", "A"), 10)
    assertEquals(e.pairs, Vector(("A", "B")))
    assertEquals(e.duplicatesRemoved, 2)
    assertEquals(e.distinctMembers, 2)
  }

  test("a team at the bound is expanded; one above is an explicit overflow, not dropped") {
    val at = PairExpansion.expand(team(100), 100)
    assertEquals(at.pairs.size, 4950)
    assertEquals(at.overflow, None)
    val above = PairExpansion.expand(team(101), 100)
    assertEquals(above.pairs, Vector.empty)
    assertEquals(above.overflow, Some(PairExpansion.Overflow(101, 5050L, 100)))
    val large = PairExpansion.expand(team(2000), 100)
    assertEquals(large.overflow.map(_.wouldEmitPairs), Some(1999000L))
    assertEquals(large.distinctMembers, 2000)
  }

  test("UTF-16 order, case sensitive, not numeric (core PairOrder rule)") {
    assertEquals(
      PairExpansion.expand(Vector("openalex:A9", "openalex:A10"), 10).pairs,
      Vector(("openalex:A10", "openalex:A9"))
    )
  }
}
