package org.scholarchain.adversarial.spark

import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.*
import org.scholarchain.spark.jobs.*

/** P6-WO-07 cases 10 and 11: a disconnected graph (components, singletons, path statuses) and
  * non-converging iterative algorithms (plain label propagation; caps below the needed rounds).
  */
class SparkGraphAdversarialSpec extends SparkAdvSuite {

  // ---- case 10 --------------------------------------------------------------------------------

  // W1 only (W2 has no works):
  //   {A, B, C}     g1 (2001) A-B, g2 (2002) B-C           path component, 2 edges
  //   {D, E}        g3 (2001) D-E                          1 edge
  //   {H, I, J, K}  g6 (2001) H-I, g7 (2002) I-J, g8 (2003) J-K   path, 3 edges
  //   {F}, {G}      g4 (2003) F alone, g5 (2003) G alone   isolated researchers
  private def disconnected() = InputFixture()
    .work("g1", 2001, "A", "B")
    .work("g2", 2002, "B", "C")
    .work("g3", 2001, "D", "E")
    .work("g4", 2003, "F")
    .work("g5", 2003, "G")
    .work("g6", 2001, "H", "I")
    .work("g7", 2002, "I", "J")
    .work("g8", 2003, "J", "K")

  private def pairs(f: InputFixture): Vector[ResearcherPair] = Vector(
    ResearcherPair(f.node("A"), f.node("C")), // q0: FOUND 2
    ResearcherPair(f.node("A"), f.node("D")), // q1: NO_PATH (other component)
    ResearcherPair(f.node("A"), f.node("F")), // q2: NO_PATH (isolated node)
    ResearcherPair(f.node("F"), f.node("G")), // q3: NO_PATH (both isolated)
    ResearcherPair(f.node("A"), f.node("Z")), // q4: ENDPOINT_NOT_IN_GRAPH (Z never appears)
    ResearcherPair(f.node("H"), f.node("K")) // q5: FOUND 3
  )

  private def pathStatus(
      a: GraphAnalyticsResult,
      f: InputFixture,
      w: TimeWindow
  ): Map[(String, String), PathEvidence] =
    a.paths.evidence
      .collect()
      .filter(_.window == w)
      .map(p => (p.sourceResearcherId, p.targetResearcherId) -> p)
      .toMap

  test(
    "P6-07 case 10: disconnected graph: components, singletons, and NO_PATH / ENDPOINT_NOT_IN_GRAPH"
  ) {
    val f = disconnected()
    val (h, rr) = writeFixture(f, "case10")
    val (r, a) = jobs19(h, rr, s = settings(pairs = pairs(f), depthBound = 4))
    val n = (l: String) => f.node(l)

    // components W1 (expected-value table)
    //   component      | size | edges
    //   {A, B, C}      | 3    | 2
    //   {D, E}         | 2    | 1
    //   {H, I, J, K}   | 4    | 3
    //   {F}, {G}       | 1    | 0
    //   researchers 11, components 5, singletons 2, largest 4, fraction 4/11
    val members = a.components.memberships.collect().filter(_.window == W1)
    val partition = members.groupBy(_.componentId).values.map(_.map(_.researcherId).toSet).toSet
    assertEquals(
      partition,
      Set(Set("A", "B", "C"), Set("D", "E"), Set("H", "I", "J", "K"), Set("F"), Set("G")).map(
        _.map(n)
      )
    )
    assert(
      members.forall(m => m.componentSize == partition.find(_.contains(m.researcherId)).get.size)
    )
    val records = a.components.records.collect().filter(_.window == W1)
    assertEquals(
      records.map(c => (c.componentSize, c.edgeCount)).sorted.toVector,
      Vector((1L, 0L), (1L, 0L), (2L, 1L), (3L, 2L), (4L, 3L))
    )
    val s1 = a.components.summaries(0)
    assertEquals(s1.window, W1)
    assertEquals(
      (s1.researchers, s1.components, s1.singletons, s1.largestComponentSize),
      (11L, 5L, 2L, 4L)
    )
    assert(math.abs(s1.largestComponentFraction.get - 4.0 / 11) < 1e-12, s1)
    // W2 has no researcher: no components and an undefined fraction (no division by zero)
    val s2 = a.components.summaries(1)
    assertEquals((s2.researchers, s2.components, s2.singletons), (0L, 0L, 0L))
    assertEquals(s2.largestComponentFraction, None)

    // paths W1 (depth bound 4)
    //   query  | status                 | distance | hops
    //   A -> C | FOUND                  | 2        | A-B (g1, 2001), B-C (g2, 2002)
    //   A -> D | NO_PATH                | -        |
    //   A -> F | NO_PATH                | -        |
    //   F -> G | NO_PATH                | -        |
    //   A -> Z | ENDPOINT_NOT_IN_GRAPH  | -        |
    //   H -> K | FOUND                  | 3        | H-I (g6), I-J (g7), J-K (g8)
    // W2: every query ENDPOINT_NOT_IN_GRAPH
    val p1 = pathStatus(a, f, W1)
    def st(x: String, y: String) = p1((n(x), n(y))).status
    assertEquals(st("A", "C"), PathStatus.FOUND)
    assertEquals(st("A", "D"), PathStatus.NO_PATH)
    assertEquals(st("A", "F"), PathStatus.NO_PATH)
    assertEquals(st("F", "G"), PathStatus.NO_PATH)
    assertEquals(st("A", "Z"), PathStatus.ENDPOINT_NOT_IN_GRAPH)
    assertEquals(st("H", "K"), PathStatus.FOUND)
    assert(pathStatus(a, f, W2).values.forall(_.status == PathStatus.ENDPOINT_NOT_IN_GRAPH))
    assertEquals(pathStatus(a, f, W2).size, 6)
    // hop evidence, checked against the edges job 2 built (not against an ID formula)
    val edges = edgesIn(r, W1)
    def chain(x: String, y: String, expected: Vector[(String, String, String, Int)]): Unit = {
      val p = p1((n(x), n(y)))
      assertEquals(p.distance, Some(expected.size))
      assertEquals(
        p.hops.map(hp => (hp.fromResearcherId, hp.toResearcherId)),
        expected.map(e => (n(e._1), n(e._2)))
      )
      p.hops.zip(expected).foreach { (hp, e) =>
        val edge = edges(pairKey(n(e._1), n(e._2)))
        assertEquals(hp.edgeId, edge.edgeId)
        assertEquals(hp.jointPublicationCount, 1L)
        assertEquals(hp.supportingWorkIds, Vector(f.workId(e._3)))
        assertEquals((hp.firstCollaborationYear, hp.lastCollaborationYear), (e._4, e._4))
      }
    }
    chain("A", "C", Vector(("A", "B", "g1", 2001), ("B", "C", "g2", 2002)))
    chain("H", "K", Vector(("H", "I", "g6", 2001), ("I", "J", "g7", 2002), ("J", "K", "g8", 2003)))
    assert(
      p1.values
        .filter(_.status != PathStatus.FOUND)
        .forall(p => p.distance.isEmpty && p.hops.isEmpty)
    )
  }

  test(
    "P6-07 case 10b: NO_PATH is claimed only when proved; a bound reached with a frontier is BEYOND_DEPTH_BOUND"
  ) {
    val f = disconnected()
    val (h, rr) = writeFixture(f, "case10b")
    val (_, a) = jobs19(h, rr, s = settings(pairs = pairs(f), depthBound = 2))
    val n = (l: String) => f.node(l)
    // depth bound 2:
    //   A -> C FOUND 2;  H -> K BEYOND (needs 3);  A -> D, A -> F BEYOND (frontier {C} still
    //   non-empty at level 2, so the absence is not proved);  F -> G NO_PATH (frontier empty at 1)
    val p = pathStatus(a, f, W1)
    def st(x: String, y: String) = p((n(x), n(y))).status
    assertEquals(st("A", "C"), PathStatus.FOUND)
    assertEquals(st("H", "K"), PathStatus.BEYOND_DEPTH_BOUND)
    assertEquals(st("A", "D"), PathStatus.BEYOND_DEPTH_BOUND)
    assertEquals(st("A", "F"), PathStatus.BEYOND_DEPTH_BOUND)
    assertEquals(st("F", "G"), PathStatus.NO_PATH)
  }

  // ---- case 11 --------------------------------------------------------------------------------

  test(
    "P6-07 case 11: plain label propagation hits the cap and records converged=false in every record"
  ) {
    // W1: p1 (2001) A-B (an isolated coauthor pair: plain synchronous LP swaps labels forever)
    // W2: p2 (2006) C, D, E (a triangle: plain LP converges)
    // Hand trace, plain rule, ties to the smallest label, cap 5:
    //   W1 round k: A takes B's label, B takes A's -> 2 changes every round -> converged=false,
    //               iterationsRun 5, changedInLastRound 2
    //   W2 round 1: C<-D, D<-C, E<-C (tie C/D -> C); round 2: C<-C (2 votes), D<-C (tie), E<-C;
    //               1 change; round 3: no change -> converged at 3
    val f = InputFixture().work("p1", 2001, "A", "B").work("p2", 2006, "C", "D", "E")
    val (h, rr) = writeFixture(f, "case11")
    val r = jobs13(h, rr, s = settings(labelPropagationCap = 5))
    sc.setCheckpointDir(r.ctx.settings.checkpointDir)
    val g = WindowGraph.build(r.ctx, r.collaboration.stats, r.graph.edges)
    val plain = CommunitiesJob.run(r.ctx, g, r.ledger, LabelRule.Plain)
    assertEquals(plain.outcomes(0), IterationOutcome(5, false, 2L))
    assertEquals(plain.outcomes(1), IterationOutcome(3, true, 0L))
    val recs = plain.records.collect().toVector
    val w1 = recs.filter(_.window == W1)
    val w2 = recs.filter(_.window == W2)
    assert(w1.nonEmpty && w2.nonEmpty, recs)
    assert(
      w1.forall(c =>
        c.algorithm.converged.contains(false) && c.algorithm.iterationsRun.contains(5) &&
          c.algorithm.maxIterations
            .contains(5) && c.algorithm.name == SparkVersions.PlainLabelPropagation
      ),
      w1.map(_.algorithm)
    )
    assert(
      w2.forall(c => c.algorithm.converged.contains(true) && c.algorithm.iterationsRun.contains(3)),
      w2
    )
    // the non-converged assignment is published, not hidden: both W1 researchers have a membership
    assertEquals(
      plain.memberships.collect().filter(_.window == W1).map(_.researcherId).toSet,
      Set(f.node("A"), f.node("B"))
    )
    assertEquals(w2.map(_.communitySize), Vector(3L))
    // the shipped monotone rule converges on the same pair (round 1: B<-A; round 2: no change)
    val mono = CommunitiesJob.run(r.ctx, g, r.ledger, LabelRule.Monotone)
    assertEquals(mono.outcomes(0), IterationOutcome(2, true, 0L))
  }

  test(
    "P6-07 case 11b: components and k-core with too low a cap publish no rows and record an invariant failure"
  ) {
    // W1: chain A-B-C-D-E (c1..c4); W2: pair F-G (c5).
    // components (min-label), cap 2: W1 needs 5 rounds (round 1 changes B..E, round 2 C..E, ...)
    //   -> W1 not converged after 2, changedInLastRound 3; W2 converges at round 2.
    // k-core (h-index), cap 1: W1 needs 3 rounds (round 1: B, D drop to 1; round 2: C drops to 1)
    //   -> not converged; W2 converges at round 1 (degrees 1, h-index 1, no change).
    val f = InputFixture()
      .work("c1", 2001, "A", "B")
      .work("c2", 2001, "B", "C")
      .work("c3", 2002, "C", "D")
      .work("c4", 2002, "D", "E")
      .work("c5", 2006, "F", "G")
    val (h, rr) = writeFixture(f, "case11b")
    val (r, a) = jobs19(h, rr, s = settings(componentsCap = 2, kCoreCap = 1))
    val n = (l: String) => f.node(l)
    // components
    assertEquals(a.components.outcomes(0), IterationOutcome(2, false, 3L))
    assertEquals(a.components.outcomes(1).converged, true)
    assertEquals(a.components.memberships.collect().count(_.window == W1), 0)
    assertEquals(a.components.records.collect().count(_.window == W1), 0)
    assertEquals(
      a.components.memberships.collect().filter(_.window == W2).map(_.researcherId).toSet,
      Set(n("F"), n("G"))
    )
    assertEquals(a.components.summaries(0).algorithm.converged, Some(false))
    val inv = failures(r)
    val comp = inv.find(_.invariant == "components converged within iterations.components")
    assert(comp.exists(x => x.count == 1L && x.sampleKeys == Vector(W1.label)), inv)
    // ResearcherMetrics of W1 are rejected (no placeholder component): 5 rows; W2 publishes 2
    assertEquals(a.metrics.collect().count(_.windowStartYear == W1.startYear), 0)
    assertEquals(a.metrics.collect().count(_.windowStartYear == W2.startYear), 2)
    assertEquals(
      r.ledger.droppedValue("researcher-metrics", "INTEGRITY/METRICS_WITHOUT_COMPONENT"),
      5L
    )
    // k-core
    assertEquals(a.kcore.outcomes(0).converged, false)
    assertEquals(a.kcore.outcomes(1), IterationOutcome(1, true, 0L))
    assertEquals(a.kcore.records.collect().count(_.window == W1), 0)
    assertEquals(
      a.kcore.records.collect().filter(_.window == W2).map(_.coreness).toVector,
      Vector(1, 1)
    )
    val kc = inv.find(_.invariant == "k-core converged within iterations.kCore")
    assert(kc.exists(x => x.count == 1L && x.sampleKeys == Vector(W1.label)), inv)
  }
}
