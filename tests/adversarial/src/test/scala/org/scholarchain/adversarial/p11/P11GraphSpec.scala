package org.scholarchain.adversarial.p11

import org.scholarchain.adversarial.spark.SparkAdvSuite
import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.*

/** P11-WO-02 (test-engineer), categories 6, 7 and 8, through the real Spark jobs 1 to 9
  * (`Pipeline.run` then `GraphAnalytics.run`: coauthor graph, collaboration statistics, components,
  * bounded BFS paths, communities, bridges with exact-sample betweenness, k-core) on a local
  * SparkContext, with `InputFixture` inputs whose expected values are derived by hand below.
  *
  * Known graph G (one window W1 = 2000-2004; every edge from its own 2-author work):
  * {{{
  *   A - B, B - C, A - C          triangle
  *   C - D                        the only link between the triangle and the K4
  *   D - E, D - F, D - G,
  *   E - F, E - G, F - G          K4 on D, E, F, G
  *   G - H                        pendant
  *   I                            a single-author work only (isolated)
  *   J - K                        a second component
  * }}}
  * Distinct degree: A 2, B 2, C 3, D 4, E 3, F 3, G 4, H 1, J 1, K 1, I 0. Components: {A..H} (8),
  * {J, K} (2), {I} (1). Shortest paths (depth bound 6): A->H 4 (A-C-D-G-H), B->E 3, E->H 2, A->J
  * NO_PATH, A->I NO_PATH. Betweenness (total, unordered pairs, unnormalised; every node a source
  * because sampleSize 64 >= n): D 12 (= {A,B,C} x {E,F,G,H}), C 10 (= {A,B} x {D,E,F,G,H}), G 6 (=
  * {A..F} x {H}), others 0. Coreness: A, B, C 2; D, E, F, G 3; H, J, K 1; I 0 (when it has a
  * record).
  */
class P11GraphSpec extends SparkAdvSuite {

  private def known() = InputFixture()
    .work("ab", 2001, "A", "B")
    .work("bc", 2001, "B", "C")
    .work("ac", 2002, "A", "C")
    .work("cd", 2002, "C", "D")
    .work("de", 2003, "D", "E")
    .work("df", 2003, "D", "F")
    .work("dg", 2003, "D", "G")
    .work("ef", 2003, "E", "F")
    .work("eg", 2004, "E", "G")
    .work("fg", 2004, "F", "G")
    .work("gh", 2004, "G", "H")
    .work("i", 2002, "I")
    .work("jk", 2001, "J", "K")

  test(
    "P11-08a: distinct degree, components, shortest paths, betweenness and k-core on the known graph G"
  ) {
    val f = known()
    val n = (l: String) => f.node(l)
    val pairs = Vector(
      ResearcherPair(n("A"), n("H")),
      ResearcherPair(n("B"), n("E")),
      ResearcherPair(n("E"), n("H")),
      ResearcherPair(n("A"), n("J")),
      ResearcherPair(n("A"), n("I"))
    )
    val (h, rr) = writeFixture(f, "p11-known")
    val (r, a) = jobs19(
      h,
      rr,
      s = settings(pairs = pairs, depthBound = 6, componentsCap = 30, kCoreCap = 30),
      bridge = bridgeConfig(sampleSize = 64, maxIterations = 10)
    )

    // distinct degree (collaboration statistics, C)
    val stats = statTable(r, W1)
    val degree = Map(
      "A" -> 2L,
      "B" -> 2L,
      "C" -> 3L,
      "D" -> 4L,
      "E" -> 3L,
      "F" -> 3L,
      "G" -> 4L,
      "H" -> 1L,
      "J" -> 1L,
      "K" -> 1L,
      "I" -> 0L
    )
    degree.foreach((l, d) =>
      assertEquals(stats.get(n(l)).map(_.c), Some(d), s"distinct coauthors of $l")
    )
    // edges: 3 (triangle) + 1 (C-D) + 6 (K4) + 1 (G-H) + 1 (J-K) = 12 in W1, none in W2
    assertEquals(edgesIn(r, W1).size, 12)
    assertEquals(edgesIn(r, W2).size, 0)

    // components
    val members = a.components.memberships.collect().filter(_.window == W1)
    val partition = members.groupBy(_.componentId).values.map(_.map(_.researcherId).toSet).toSet
    val expectedParts =
      Set(Set("A", "B", "C", "D", "E", "F", "G", "H"), Set("J", "K")).map(_.map(n))
    assert(expectedParts.subsetOf(partition), partition.toString)
    assert(partition.forall(p => expectedParts.contains(p) || p == Set(n("I"))), partition.toString)

    // shortest paths
    val ev = a.paths.evidence
      .collect()
      .filter(_.window == W1)
      .map(p => (p.sourceResearcherId, p.targetResearcherId) -> p)
      .toMap
    def path(x: String, y: String) = ev
      .get((n(x), n(y)))
      .orElse(ev.get((n(y), n(x))))
      .getOrElse(fail(s"no evidence for $x-$y: ${ev.keys}"))
    assertEquals(path("A", "H").distance, Some(4))
    assertEquals(path("B", "E").distance, Some(3))
    assertEquals(path("E", "H").distance, Some(2))
    assertEquals(path("A", "J").status, PathStatus.NO_PATH)
    assert(
      Set(PathStatus.NO_PATH, PathStatus.ENDPOINT_NOT_IN_GRAPH).contains(path("A", "I").status),
      path("A", "I").toString
    )
    // a FOUND path's hops are a real walk over existing edges, of its stated length
    val edgeSet = edgesIn(r, W1).keySet
    Vector(("A", "H"), ("B", "E"), ("E", "H")).foreach { (x, y) =>
      val p = path(x, y)
      assertEquals(p.hops.size, p.distance.get, p.toString)
      p.hops.foreach(hp =>
        assert(edgeSet.contains(pairKey(hp.fromResearcherId, hp.toResearcherId)), hp.toString)
      )
    }

    // betweenness (exact: every node a source)
    val br = a.bridges.records.collect().filter(_.window == W1).map(b => b.researcherId -> b).toMap
    val bet = br.view.mapValues(_.sampledBetweenness).toMap
    assert(bet.values.forall(_.isDefined), bet.toString)
    val exact = Map(
      "D" -> 12.0,
      "C" -> 10.0,
      "G" -> 6.0,
      "A" -> 0.0,
      "B" -> 0.0,
      "E" -> 0.0,
      "F" -> 0.0,
      "H" -> 0.0,
      "J" -> 0.0,
      "K" -> 0.0
    )
    exact.foreach((l, v) =>
      assert(math.abs(bet(n(l)).get - v) < 1e-9, s"betweenness of $l: ${bet(n(l))}, expected $v")
    )
    assert(
      br.values.forall(_.betweennessAlgorithm.exists(_.converged.contains(true))),
      "an exact-sample run is not converged"
    )
    // bridge degrees equal the distinct degrees
    exact.keys.foreach(l => assertEquals(br(n(l)).degree, degree(l), s"bridge degree of $l"))

    // k-core
    val core =
      a.kcore.records.collect().filter(_.window == W1).map(c => c.researcherId -> c.coreness).toMap
    val expectedCore = Map(
      "A" -> 2,
      "B" -> 2,
      "C" -> 2,
      "D" -> 3,
      "E" -> 3,
      "F" -> 3,
      "G" -> 3,
      "H" -> 1,
      "J" -> 1,
      "K" -> 1
    )
    expectedCore.foreach((l, k) => assertEquals(core.get(n(l)), Some(k), s"coreness of $l"))
    core.get(n("I")).foreach(k => assertEquals(k, 0, "coreness of the isolated I"))
  }

  test(
    "P11-07a: an empty window and a graph of only single-author works: every job completes, nothing is invented"
  ) {
    val f = InputFixture().work("s1", 2001, "A").work("s2", 2002, "B").work("s3", 2006, "C")
    val (h, rr) = writeFixture(f, "p11-empty")
    val (r, a) =
      jobs19(h, rr, s = settings(pairs = Vector(ResearcherPair(f.node("A"), f.node("B")))))
    assertEquals(edgesIn(r, W1).size + edgesIn(r, W2).size, 0)
    val ev = a.paths.evidence.collect().toVector
    assert(ev.forall(_.status != PathStatus.FOUND), ev.toString)
    assert(
      a.kcore.records.collect().forall(_.coreness == 0),
      a.kcore.records.collect().toVector.toString
    )
    assert(a.bridges.records.collect().forall(_.sampledBetweenness.forall(_ == 0.0)))
    val comps = a.components.memberships.collect().toVector
    assert(comps.forall(_.componentSize == 1L), comps.toString)
  }

  test(
    "P11-06a: unresolved and conflicted endpoints never join two researchers: the same u:/c: label on two works stays two nodes"
  ) {
    val f = InputFixture()
      .work("x1", 2001, "A", "u:Y")
      .work("x2", 2002, "B", "u:Y")
      .work("x3", 2003, "A", "c:Z")
      .work("x4", 2004, "B", "c:Z")
      .work("x5", 2003, "J", "K")
    val (h, rr) = writeFixture(f, "p11-unresolved")
    val (r, a) = jobs19(h, rr)
    val edges = edgesIn(r, W1).values.toVector
    val endpoints = edges.flatMap(e => Vector(e.researcherA, e.researcherB)).toSet
    // A and B never end up in one component through Y or Z
    val members = a.components.memberships.collect().filter(_.window == W1)
    val compOf = members.map(m => m.researcherId -> m.componentId).toMap
    assertNotEquals(
      compOf.get(f.node("A")),
      compOf.get(f.node("B")),
      s"A and B joined through an unresolved endpoint: $members"
    )
    // four distinct non-person endpoints (one per position), none of them a person's canonical ID
    val persons = Set("A", "B", "J", "K").map(f.node)
    val others = endpoints -- persons
    assertEquals(others.size, 4, others.toString)
    assert(
      others.forall(id => !id.startsWith("s2author:")),
      s"an UNRESOLVED link's external canonical ID was used: $others"
    )
    // and the statistics of A and B count 2 distinct coauthors each, never 1 shared one
    val st = statTable(r, W1)
    assertEquals(st.get(f.node("A")).map(_.c), Some(2L))
    assertEquals(st.get(f.node("B")).map(_.c), Some(2L))
  }
}
