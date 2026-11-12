package org.scholarchain.adversarial.spark

import org.scholarchain.core.*
import org.scholarchain.spark.*
import org.scholarchain.spark.jobs.*

/** P6-WO-07 cases 6 to 8: missing years, window boundaries and large-team expansion. Windows are
  * inclusive at both ends (README "Windows"); a pair counts in every window containing its year.
  */
class SparkWindowTeamAdversarialSpec extends SparkAdvSuite {

  private val CT = CanonicalTablesJob.Job
  private val CG = CoauthorGraphJob.Job
  private val CS = CollaborationStatsJob.Job

  // ---- case 6 ---------------------------------------------------------------------------------

  test("P6-07 case 6: works without a year are counted and excluded from every windowed output") {
    // y1 (no year): A, B   y2 (2001): A, B   y3 (no year): C   y4 (no year): D, E
    val f = InputFixture()
      .work("y1", None, "A", "B")
      .work("y2", 2001, "A", "B")
      .work("y3", None, "C")
      .work("y4", None, "D", "E")
    val (h, rr) = writeFixture(f, "case6")
    val r = jobs13(h, rr)
    val (a, b) = (f.node("A"), f.node("B"))
    // Every author is still a node (AUTHORED rows exist); only windowed outputs exclude them.
    assertEquals(statusesOf(r).keySet, Set("A", "B", "C", "D", "E").map(f.node))
    // edges: W1 {A-B: weight 1, 2001..2001, [y2]}; W2 none; no D-E edge anywhere
    assertEquals(edgeTable(r, W1), Map(pairKey(a, b) -> (1L, 2001, 2001, Vector(f.workId("y2")))))
    assertEquals(edgeTable(r, W2), Map.empty[(String, String), (Long, Int, Int, Vector[String])])
    assertEquals(r.graph.support.collect().length, 1)
    //   W1  researcher | P | C | T | A   | M | W
    //       A, B       | 1 | 1 | 1 | 1.0 | 1 | 1     (y1 not counted)
    //   C, D, E: no statistics row in any window; W2: no rows
    assertStats(
      statTable(r, W1),
      Map(a -> Stat(1, 1, 1, 1.0, 1, 1), b -> Stat(1, 1, 1, 1.0, 1, 1)),
      "W1"
    )
    assertEquals(statTable(r, W2), Map.empty[String, Stat])
    // counted:
    //   works without year (selected): y1, y3, y4 = 3
    //   remapped pairs without year: y1 (1) + y4 (1) = 2; works with such pairs excluded: 2
    //   AUTHORED rows without year: 2 + 1 + 2 = 5
    assertEquals(r.ledger.counterValue(CT, "worksWithoutYear"), 3L)
    assertEquals(r.ledger.counterValue(CG, "remappedPairs"), 3L)
    assertEquals(r.ledger.counterValue(CG, "remappedPairsWithoutYear"), 2L)
    assertEquals(r.ledger.counterValue(CG, "worksWithoutYearExcluded"), 2L)
    assertEquals(r.ledger.counterValue(CS, "authoredWithoutYear"), 5L)
    assertEquals(dropped(r, CG, "POLICY/WORK_WITHOUT_YEAR_EXCLUDED_FROM_WINDOWS"), 2L)
    assertEquals(
      dropsOf(r)
        .filter(_.reasonCode == "WORK_WITHOUT_YEAR_EXCLUDED_FROM_WINDOWS")
        .map(_.recordKey)
        .toSet,
      Set(f.workId("y1"), f.workId("y4"))
    )
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- case 7 ---------------------------------------------------------------------------------

  private val Gap = TimeWindow(2012, 2015)

  private def boundaryFixture() = InputFixture()
    .work("b1", 2000, "A", "B") // first year of W1
    .work("b2", 2004, "A", "B") // last year of W1
    .work("b3", 2005, "A", "B") // first year of W2 (adjacent)
    .work("b4", 2009, "A", "C") // last year of W2
    .work("b5", 2010, "A", "B") // between W2 and Gap: in no window
    .work("b6", 1999, "B", "C") // before every window
    .work("b7", 2016, "A", "C") // after every window

  test(
    "P6-07 case 7: window boundaries are inclusive; adjacent windows; a year outside every window"
  ) {
    val f = boundaryFixture()
    val (h, rr) = writeFixture(f, "case7")
    val r = jobs13(h, rr, Vector(W1, W2, Gap))
    val (a, b, c) = (f.node("A"), f.node("B"), f.node("C"))
    val id = (n: String) => f.workId(n)
    // edges
    //   W1 : A-B (2, 2000, 2004, [b1, b2])
    //   W2 : A-B (1, 2005, 2005, [b3]), A-C (1, 2009, 2009, [b4])
    //   Gap: none (b5 2010, b6 1999, b7 2016 are in no window)
    assertEquals(
      edgeTable(r, W1),
      Map(pairKey(a, b) -> (2L, 2000, 2004, Vector(id("b1"), id("b2")).sorted))
    )
    assertEquals(
      edgeTable(r, W2),
      Map(
        pairKey(a, b) -> (1L, 2005, 2005, Vector(id("b3"))),
        pairKey(a, c) -> (1L, 2009, 2009, Vector(id("b4")))
      )
    )
    assertEquals(edgeTable(r, Gap), Map.empty[(String, String), (Long, Int, Int, Vector[String])])
    assertEquals(r.graph.support.collect().length, 4)
    assert(
      !r.graph.support.collect().exists(s => Set(id("b5"), id("b6"), id("b7")).contains(s.workId))
    )
    //   W1  A | P 2 | C 1 | T 2 | A 1.0 | M 1 | W 2      B | same
    //   W2  A | P 2 | C 2 | T 2 | A 1.0 | M 1 | W 2      B | 1 1 1 1.0 1 1     C | 1 1 1 1.0 1 1
    //   Gap no rows
    assertStats(
      statTable(r, W1),
      Map(a -> Stat(2, 1, 2, 1.0, 1, 2), b -> Stat(2, 1, 2, 1.0, 1, 2)),
      "W1"
    )
    assertStats(
      statTable(r, W2),
      Map(
        a -> Stat(2, 2, 2, 1.0, 1, 2),
        b -> Stat(1, 1, 1, 1.0, 1, 1),
        c -> Stat(1, 1, 1, 1.0, 1, 1)
      ),
      "W2"
    )
    assertEquals(statTable(r, Gap), Map.empty[String, Stat])
    assertEquals(r.ledger.counterValue(CG, s"edges/${W1.label}"), 1L)
    assertEquals(r.ledger.counterValue(CG, s"edges/${W2.label}"), 2L)
    assertEquals(r.ledger.counterValue(CG, s"edges/${Gap.label}"), 0L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  test("P6-07 case 7b: overlapping windows share their common year (the pair counts in both)") {
    val f = boundaryFixture()
    val (h, rr) = writeFixture(f, "case7b")
    val o1 = TimeWindow(2000, 2004)
    val o2 = TimeWindow(2004, 2008)
    val r = jobs13(h, rr, Vector(o1, o2))
    val (a, b) = (f.node("A"), f.node("B"))
    // o1: A-B b1, b2 -> 2 (2000..2004); o2: A-B b2 (2004), b3 (2005) -> 2 (2004..2005); b4 (2009) out
    assertEquals(edgeTable(r, o1)(pairKey(a, b)).take(3), (2L, 2000, 2004))
    assertEquals(
      edgeTable(r, o2),
      Map(pairKey(a, b) -> (2L, 2004, 2005, Vector(f.workId("b2"), f.workId("b3")).sorted))
    )
    assertEquals(statTable(r, o2)(a).p, 2L)
  }

  // ---- case 8 ---------------------------------------------------------------------------------

  test(
    "P6-07 case 8: a team above maxTeamSize drops its pairs but counts in P/T/A/M; a team AT the bound expands"
  ) {
    // maxTeamSize = 5
    // t1 (2001): A B C D E F  (6 > 5: 15 pairs dropped)
    // t2 (2002): A B G H I    (5 = bound: C(5,2) = 10 pairs kept)
    // t3 (2003): A B
    val f = InputFixture()
      .work("t1", 2001, "A", "B", "C", "D", "E", "F")
      .work("t2", 2002, "A", "B", "G", "H", "I")
      .work("t3", 2003, "A", "B")
    val (h, rr) = writeFixture(f, "case8")
    val r = jobs13(h, rr, s = settings(maxTeamSize = 5))
    val n = (l: String) => f.node(l)
    val e = edgeTable(r, W1)
    // 10 edges, all among {A, B, G, H, I}; A-B weight 2 (t2, t3), every other weight 1
    val group = Vector("A", "B", "G", "H", "I").map(n)
    val expectedKeys = (for { i <- group.indices; j <- group.indices if i < j } yield pairKey(
      group(i),
      group(j)
    )).toSet
    assertEquals(e.keySet, expectedKeys)
    assertEquals(e(pairKey(n("A"), n("B")))._1, 2L)
    assert(e.removed(pairKey(n("A"), n("B"))).values.forall(_._1 == 1L))
    //   W1  researcher | P | C | T  | A      | M | W | max-team works
    //       A, B       | 3 | 4 | 10 | 10/3   | 5 | 5 | [t1]
    //       C, D, E, F | 1 | 0 | 5  | 5.0    | 5 | 0 | [t1]
    //       G, H, I    | 1 | 4 | 4  | 4.0    | 4 | 4 | [t2]
    val expected = Map(
      n("A") -> Stat(3, 4, 10, 10.0 / 3, 5, 5),
      n("B") -> Stat(3, 4, 10, 10.0 / 3, 5, 5)
    ) ++ Vector("C", "D", "E", "F").map(l => n(l) -> Stat(1, 0, 5, 5.0, 5, 0)) ++
      Vector("G", "H", "I").map(l => n(l) -> Stat(1, 4, 4, 4.0, 4, 4))
    assertStats(statTable(r, W1), expected, "W1")
    val s = statsIn(r, W1)
    assertEquals(s(n("A")).maximumTeamWorkIds, Vector(f.workId("t1")))
    assertEquals(s(n("C")).maximumTeamWorkIds, Vector(f.workId("t1")))
    assertEquals(s(n("G")).maximumTeamWorkIds, Vector(f.workId("t2")))
    assertEquals(dropped(r, CG, "POLICY/TEAM_ABOVE_MAX_TEAM_SIZE"), 15L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }
}
