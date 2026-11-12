package org.scholarchain.spark

import org.scholarchain.core.*
import org.scholarchain.core.config.ResearcherPair
import org.scholarchain.spark.jobs.*

/** Hand-checkable graphs for jobs 4 to 9. Person IDs sort in label order (`A < B < ... < X`;
  * `InputFixture.personId`), so every tie-break below can be followed by hand. Each test states its
  * expected-value table in the code. Label propagation is the shipped monotone rule unless a test
  * says otherwise; its rounds are traced in the comments.
  */
class AnalyticsFixturesSpec extends SparkSuite {

  private val W1 = TimeWindow(2000, 2005)
  private val W2 = TimeWindow(2006, 2010)

  private def pair(f: InputFixture, a: String, b: String) = ResearcherPair(f.node(a), f.node(b))

  /** label -> (componentSize, community anchor label, coreness, degree, PC, crossDegree,
    * otherTouched)
    */
  private def nodeTable(f: InputFixture, a: GraphAnalyticsResult, w: TimeWindow) = {
    val labels = f.labelsByNode
    val comp = a.components.memberships
      .filter(_.window == w)
      .map(m => m.researcherId -> m.componentSize)
      .collect()
      .toMap
    val anchor = a.communities.records
      .filter(_.window == w)
      .map(c => c.communityId -> c.anchorResearcherId)
      .collect()
      .toMap
    val comm = a.communities.memberships
      .filter(_.window == w)
      .map(m => m.researcherId -> m.communityId)
      .collect()
      .toMap
    val core = a.kcore.records
      .filter(_.window == w)
      .map(c => c.researcherId -> (c.coreness, c.degree))
      .collect()
      .toMap
    val br = a.bridges.records
      .filter(_.window == w)
      .map(b =>
        b.researcherId -> (
          b.participationCoefficient.map(x => math.round(x * 10000) / 10000.0),
          b.crossCommunityDegree,
          b.otherCommunitiesTouched
        )
      )
      .collect()
      .toMap
    comp.keySet.map { r =>
      labels(r) -> (
        comp(r),
        labels(anchor(comm(r))),
        core(r)._1,
        core(r)._2,
        br(r)._1,
        br(r)._2,
        br(r)._3
      )
    }.toMap
  }

  private def betweenness(
      f: InputFixture,
      a: GraphAnalyticsResult,
      w: TimeWindow
  ): Map[String, Double] = {
    val labels = f.labelsByNode
    a.bridges.records
      .filter(_.window == w)
      .collect()
      .map(b => labels(b.researcherId) -> math.round(b.sampledBetweenness.get * 1000) / 1000.0)
      .toMap
  }

  private def path(
      f: InputFixture,
      a: GraphAnalyticsResult,
      src: String,
      w: TimeWindow
  ): PathEvidence =
    a.paths.evidence.collect().find(p => p.sourceResearcherId == f.node(src) && p.window == w).get

  private def hopLabels(f: InputFixture, p: PathEvidence): Vector[String] =
    p.hops.map(h => s"${f.labelsByNode(h.fromResearcherId)}>${f.labelsByNode(h.toResearcherId)}")

  private def noFailures(r: PipelineResult): Unit =
    assertEquals(r.ledger.invariantFailures, Vector.empty[InvariantFailure])

  test(
    "triangle plus pendant: component, coreness, community, PC, path and exact sampled measures"
  ) {
    // w1 2001: A B C   w2 2003: A B   w3 2002: C D        (weights AB=2, AC=BC=CD=1)
    val f = InputFixture()
      .work("w1", 2001, "A", "B", "C")
      .work("w2", 2003, "A", "B")
      .work("w3", 2002, "C", "D")
    val (r, a) = runAll(
      f,
      s = settings(pairs = Vector(pair(f, "A", "D"))),
      bridge = bridgeConfig(sampleSize = 4)
    )
    // monotone LPA: r1 A keeps A (best B > A), B->A, C->A (tie A,B,D: smallest), D->C; r2 D->A; r3 no change
    // label -> (component size, community anchor, coreness, degree, PC, cross degree, other communities)
    assertEquals(
      nodeTable(f, a, W1),
      Map(
        "A" -> (4L, "A", 2, 2L, Some(0.0), 0L, 0L),
        "B" -> (4L, "A", 2, 2L, Some(0.0), 0L, 0L),
        "C" -> (4L, "A", 2, 3L, Some(0.0), 0L, 0L),
        "D" -> (4L, "A", 1, 1L, Some(0.0), 0L, 0L)
      )
    )
    val cs = a.components.summaries.find(_.window == W1).get
    assertEquals(
      (
        cs.researchers,
        cs.components,
        cs.singletons,
        cs.largestComponentSize,
        cs.largestComponentFraction
      ),
      (4L, 1L, 0L, 4L, Some(1.0))
    )
    val rec = a.components.records.collect().head
    assertEquals((rec.componentSize, rec.edgeCount, rec.anchorResearcherId), (4L, 4L, f.node("A")))
    assertEquals(Right(rec.componentId), StableIds.componentId(W1, "coauthor-v1", f.node("A")))
    assertEquals(a.communities.outcomes(0), IterationOutcome(3, true, 0L))
    // path A -> D: A-C-D (B and C at level 1, D at level 2 with parent C)
    val p = path(f, a, "A", W1)
    assertEquals(
      (p.status, p.distance, hopLabels(f, p)),
      (PathStatus.FOUND, Some(2), Vector("A>C", "C>D"))
    )
    assertEquals(
      p.hops.map(h =>
        (h.jointPublicationCount, h.supportingWorkIds.map(f.workNameOf), h.firstCollaborationYear)
      ),
      Vector((1L, Vector("w1"), 2001), (1L, Vector("w3"), 2002))
    )
    assertEquals(path(f, a, "A", W2).status, PathStatus.ENDPOINT_NOT_IN_GRAPH)
    // all 4 researchers are sources: betweenness is exact; only C lies between (A,D) and (B,D)
    assertEquals(betweenness(f, a, W1), Map("A" -> 0.0, "B" -> 0.0, "C" -> 2.0, "D" -> 0.0))
    // distances from every member: d=1 for 8 ordered pairs, d=2 for 4 -> mean 16/12, 90% within 2
    val d = a.paths.distances.collect().head
    assertEquals(
      (
        d.exact,
        d.reachedPairs,
        math.round(d.averagePathLength * 1e6) / 1e6,
        d.effectiveDiameter,
        d.maxObservedDistance
      ),
      (true, 12L, 1.333333, 2, 2)
    )
    // ResearcherMetrics carry component, community, bridge score (PC) and coreness
    val m = a.metrics.collect().find(_.researcherId == f.node("C")).get
    assertEquals(
      (m.componentSize, m.coreness, m.bridgeScore, m.bridgeAlgorithm, m.communityId.isDefined),
      (4L, Some(2), Some(0.0), Some(SparkVersions.BridgeScore), true)
    )
    assertEquals(a.metrics.count(), 4L)
    noFailures(r)
  }

  test(
    "two cliques joined by one bridge researcher: communities, PC, cross-community degree, betweenness"
  ) {
    // c1 2001: A B C X (K4)   c2 2002: E F G X (K4); X is the only link
    val f = InputFixture().work("c1", 2001, "A", "B", "C", "X").work("c2", 2002, "E", "F", "G", "X")
    val (r, a) = runAll(
      f,
      s = settings(pairs = Vector(pair(f, "A", "G"))),
      bridge = bridgeConfig(sampleSize = 7)
    )
    // r1: A keeps A; B,C -> A; E keeps E; F,G -> E; X -> A (six-way tie, smallest)   r2: no change
    assertEquals(
      nodeTable(f, a, W1),
      Map(
        "A" -> (7L, "A", 3, 3L, Some(0.0), 0L, 0L),
        "B" -> (7L, "A", 3, 3L, Some(0.0), 0L, 0L),
        "C" -> (7L, "A", 3, 3L, Some(0.0), 0L, 0L),
        "X" -> (7L, "A", 3, 6L, Some(0.5), 3L, 1L), // 1 - (3/6)^2 - (3/6)^2
        "E" -> (7L, "E", 3, 3L, Some(0.4444), 1L, 1L), // 1 - (2/3)^2 - (1/3)^2
        "F" -> (7L, "E", 3, 3L, Some(0.4444), 1L, 1L),
        "G" -> (7L, "E", 3, 3L, Some(0.4444), 1L, 1L)
      )
    )
    // community -> (size, internal edges, cross edges)
    val labels = f.labelsByNode
    assertEquals(
      a.communities.records
        .collect()
        .map(c =>
          labels(c.anchorResearcherId) -> (
            c.communitySize,
            c.internalEdgeCount,
            c.crossCommunityEdgeCount
          )
        )
        .toMap,
      Map("A" -> (4L, 6L, 3L), "E" -> (3L, 3L, 3L))
    )
    assertEquals(
      a.communities.crossEdges
        .map(e => Set(labels(e.researcherA), labels(e.researcherB)))
        .collect()
        .toSet,
      Set(Set("X", "E"), Set("X", "F"), Set("X", "G"))
    )
    assertEquals(a.communities.outcomes(0), IterationOutcome(2, true, 0L))
    // X is on the one shortest path of each of the 9 pairs {A,B,C} x {E,F,G}
    assertEquals(
      betweenness(f, a, W1),
      Map("A" -> 0.0, "B" -> 0.0, "C" -> 0.0, "X" -> 9.0, "E" -> 0.0, "F" -> 0.0, "G" -> 0.0)
    )
    val p = path(f, a, "A", W1)
    assertEquals((p.distance, hopLabels(f, p)), (Some(2), Vector("A>X", "X>G")))
    val rec = a.components.records.collect().head
    assertEquals((rec.componentSize, rec.edgeCount), (7L, 12L))
    noFailures(r)
  }

  test(
    "disconnected graph with singletons: components, NO_PATH, ENDPOINT_NOT_IN_GRAPH, undefined PC"
  ) {
    // d1 2001: A B   d2 2002: C   d3 2003: D   d4 2004: E F   d5 2004: E G
    val f = InputFixture()
      .work("d1", 2001, "A", "B")
      .work("d2", 2002, "C")
      .work("d3", 2003, "D")
      .work("d4", 2004, "E", "F")
      .work("d5", 2004, "E", "G")
    val (r, a) = runAll(
      f,
      s = settings(pairs = Vector(pair(f, "A", "E"), pair(f, "C", "D"), pair(f, "A", "Z")))
    )
    val cs = a.components.summaries.find(_.window == W1).get
    // (researchers, components, singletons, largest, fraction)
    assertEquals(
      (
        cs.researchers,
        cs.components,
        cs.singletons,
        cs.largestComponentSize,
        cs.largestComponentFraction
      ),
      (7L, 4L, 2L, 3L, Some(3.0 / 7))
    )
    assertEquals(
      nodeTable(f, a, W1),
      Map(
        "A" -> (2L, "A", 1, 1L, Some(0.0), 0L, 0L),
        "B" -> (2L, "A", 1, 1L, Some(0.0), 0L, 0L),
        "C" -> (1L, "C", 0, 0L, None, 0L, 0L),
        "D" -> (1L, "D", 0, 0L, None, 0L, 0L),
        "E" -> (3L, "E", 1, 2L, Some(0.0), 0L, 0L),
        "F" -> (3L, "E", 1, 1L, Some(0.0), 0L, 0L),
        "G" -> (3L, "E", 1, 1L, Some(0.0), 0L, 0L)
      )
    )
    val w1 = W1
    val statuses = a.paths.evidence
      .filter(_.window == w1)
      .collect()
      .map(p => (labels(f, p.sourceResearcherId), p.status, p.distance))
      .toSet
    assertEquals(
      statuses,
      Set(
        ("A", PathStatus.NO_PATH, None),
        ("C", PathStatus.NO_PATH, None),
        ("A", PathStatus.ENDPOINT_NOT_IN_GRAPH, None)
      )
    )
    // distance estimates only for components of 2 or more: {A,B} and the path F-E-G
    val est = a.paths.distances
      .collect()
      .map(d =>
        d.componentSize -> (
          d.reachedPairs,
          math.round(d.averagePathLength * 1e6) / 1e6,
          d.effectiveDiameter
        )
      )
      .toMap
    assertEquals(est, Map(2L -> (2L, 1.0, 1), 3L -> (6L, 1.333333, 2)))
    val c = a.metrics.collect().find(_.researcherId == f.node("C")).get
    assertEquals(
      (c.componentSize, c.bridgeScore, c.bridgeAlgorithm, c.coreness),
      (1L, None, None, Some(0))
    )
    noFailures(r)
  }

  private def labels(f: InputFixture, id: String): String = f.labelsByNode(id)

  test("star: one community, PC 0, coreness 1, the centre carries every leaf-to-leaf path") {
    // s0 2001: S alone; s1..s4: S with L1..L4   (L1 < L2 < L3 < L4 < S)
    val f = InputFixture().work("s0", 2001, "S")
    (1 to 4).foreach(i => f.work(s"s$i", 2000 + i, "S", s"L$i"))
    val (r, a) = runAll(
      f,
      s = settings(pairs = Vector(pair(f, "L1", "L4")), distanceSampleSize = 5),
      bridge = bridgeConfig(sampleSize = 5)
    )
    // r1 S -> L1, leaves keep; r2 L2..L4 -> L1; r3 no change
    val t = nodeTable(f, a, W1)
    assertEquals(t("S"), (5L, "L1", 1, 4L, Some(0.0), 0L, 0L))
    assert((1 to 4).forall(i => t(s"L$i") == (5L, "L1", 1, 1L, Some(0.0), 0L, 0L)), t)
    assertEquals(a.communities.outcomes(0), IterationOutcome(3, true, 0L))
    assertEquals(betweenness(f, a, W1)("S"), 6.0) // C(4,2) leaf pairs
    val p = path(f, a, "L1", W1)
    assertEquals((p.distance, hopLabels(f, p)), (Some(2), Vector("L1>S", "S>L4")))
    // from S: 4 at d=1; from each leaf: S at 1, three leaves at 2 -> 32 / 20 = 1.6
    val d = a.paths.distances.collect().head
    assertEquals(
      (d.reachedPairs, d.averagePathLength, d.effectiveDiameter, d.exact),
      (20L, 1.6, 2, true)
    ) // all 5 members are sources
    noFailures(r)
  }

  test(
    "non-convergence is recorded, not hidden: plain LPA oscillates on a coauthor pair, the cap shows"
  ) {
    // k 2001: A B — plain synchronous LPA swaps the two labels every round
    val f = InputFixture().work("k", 2001, "A", "B")
    val r = runFixture(f, s = settings(labelPropagationCap = 5))
    val g = WindowGraph.build(r.ctx, r.collaboration.stats, r.graph.edges)
    sc.setCheckpointDir(r.ctx.settings.checkpointDir)
    val plain = CommunitiesJob.run(r.ctx, g, r.ledger, LabelRule.Plain)
    // after 5 rounds (odd) the labels are swapped: two communities of one member
    assertEquals(plain.outcomes(0), IterationOutcome(5, false, 2L))
    val recs = plain.records.collect()
    assertEquals(recs.map(_.communitySize).toVector.sorted, Vector(1L, 1L))
    assert(
      recs.forall(c =>
        c.algorithm.converged.contains(false) && c.algorithm.iterationsRun.contains(
          5
        ) && c.algorithm.name == SparkVersions.PlainLabelPropagation
      )
    )
    assertEquals(plain.crossEdges.count(), 1L)
    // the shipped monotone rule: B moves to A (smaller), A keeps A; converged at round 2
    val shipped = CommunitiesJob.run(r.ctx, g, r.ledger, LabelRule.Monotone)
    assertEquals(shipped.outcomes(0), IterationOutcome(2, true, 0L))
    assertEquals(shipped.records.count(), 1L)
  }

  test(
    "caps below the needed rounds: LPA records converged=false; components publish nothing and say so"
  ) {
    // a path A-B-C-D-E-F: label A needs 5 rounds to reach F
    val f = InputFixture()
    Seq("A", "B", "C", "D", "E", "F")
      .sliding(2)
      .zipWithIndex
      .foreach((xs, i) => f.work(s"p$i", 2001, xs*))
    val (r, a) = runAll(f, s = settings(componentsCap = 2, labelPropagationCap = 2))
    assertEquals(a.communities.outcomes(0).converged, false)
    assertEquals(a.communities.outcomes(0).iterationsRun, 2)
    assert(a.communities.records.collect().forall(_.algorithm.converged.contains(false)))
    assertEquals(a.components.records.count(), 0L)
    assertEquals(a.components.memberships.count(), 0L)
    assert(
      r.ledger.invariantFailures.exists(_.invariant.startsWith("components converged")),
      r.ledger.invariantFailures
    )
    assertEquals(droppedByReason(r).get("INTEGRITY/METRICS_WITHOUT_COMPONENT"), Some(6L))
    // with enough rounds: one component, one community
    val (_, ok) = runAll(f)
    assertEquals((ok.components.records.count(), ok.communities.records.count()), (1L, 1L))
    assertEquals(ok.communities.outcomes(0).converged, true)
  }

  test("iterative state is checkpointed in checkpointDir") {
    val f = InputFixture().work("w1", 2001, "A", "B", "C").work("w2", 2002, "C", "D")
    val (_, a) = runAll(f)
    assert(
      a.components.labels.toDebugString.contains("ReliableCheckpointRDD"),
      a.components.labels.toDebugString
    )
    assert(a.communities.communityOf.toDebugString.contains("ReliableCheckpointRDD"))
    assert(a.kcore.records.toDebugString.contains("ReliableCheckpointRDD"))
  }

  test("temporal: per-window changes and community matching by member overlap") {
    // t1 2001: A B   t2 2002: C D   t3 2007: A B   t4 2007: B C
    val f = InputFixture()
      .work("t1", 2001, "A", "B")
      .work("t2", 2002, "C", "D")
      .work("t3", 2007, "A", "B")
      .work("t4", 2007, "B", "C")
    val (r, a) = runAll(f)
    val labels = f.labelsByNode
    // W2 community {A,B,C}: shares 2 with W1 {A,B} (Jaccard 2/3) and 1 with {C,D} (1/4) -> predecessor {A,B}
    val m = a.temporal.matches.collect().toVector
    assertEquals(
      m.map(x => (x.shared, x.fromSize, x.toSize, math.round(x.jaccard * 1e6) / 1e6)),
      Vector((2L, 2L, 3L, 0.666667))
    )
    // researcher -> (delta C, delta component size, community continued)
    val changes = a.temporal.changes
      .collect()
      .map(c =>
        labels(c.researcherId) -> (
          c.deltaDistinctCoauthorCount,
          c.deltaComponentSize,
          c.communityContinued
        )
      )
      .toMap
    assertEquals(
      changes,
      Map(
        "A" -> (Some(0L), Some(1L), Some(true)),
        "B" -> (Some(1L), Some(1L), Some(true)),
        "C" -> (Some(0L), Some(1L), Some(false)),
        "D" -> (None, None, None)
      )
    )
    // window -> (researchers, edges, components, largest fraction, communities)
    assertEquals(
      a.temporal.summaries
        .map(s =>
          s.window.label -> (
            s.researchers,
            s.edges,
            s.components,
            s.largestComponentFraction,
            s.communities
          )
        )
        .toMap,
      Map("2000-2005" -> (4L, 2L, 2L, Some(0.5), 2L), "2006-2010" -> (3L, 2L, 1L, Some(1.0), 1L))
    )
    // community IDs are never equal across windows
    val ids = a.communities.records
      .collect()
      .groupBy(_.window)
      .view
      .mapValues(_.map(_.communityId).toSet)
      .toMap
    assert(ids(W1).intersect(ids(W2)).isEmpty)
    noFailures(r)
  }

  test("the same inputs give the same jobs 4 to 9 results under different partition counts") {
    val f = InputFixture()
      .work("c1", 2001, "A", "B", "C", "X")
      .work("c2", 2002, "E", "F", "G", "X")
      .work("c3", 2007, "A", "E")
    val (h, e) = f.write(tempDir("determinism-analytics"))
    def snapshot(p: Int) = {
      val s = settings(graphPartitions = p, pairs = Vector(pair(f, "A", "G")))
      val r = Pipeline.run(sc, h, e, graphConfig(), s, 1)
      val a = GraphAnalytics.run(sc, r, bridgeConfig(sampleSize = 3))
      (
        a.components.memberships
          .map(m => s"${m.researcherId}|${m.window.label}|${m.componentId}|${m.componentSize}")
          .collect()
          .sorted
          .toVector,
        a.communities.memberships
          .map(m => s"${m.researcherId}|${m.window.label}|${m.communityId}")
          .collect()
          .sorted
          .toVector,
        a.kcore.records
          .map(c => s"${c.researcherId}|${c.window.label}|${c.coreness}")
          .collect()
          .sorted
          .toVector,
        a.bridges.records
          .map(b =>
            s"${b.researcherId}|${b.window.label}|${b.participationCoefficient}|${b.sampledBetweenness}"
          )
          .collect()
          .sorted
          .toVector,
        a.paths.evidence
          .map(x => s"${x.pathId}|${x.status}|${x.hops.map(_.edgeId).mkString(",")}")
          .collect()
          .sorted
          .toVector,
        a.paths.distances
          .map(d => ScholarPickler.write(d.copy(provenance = d.provenance.copy(runId = "masked"))))
          .collect()
          .sorted
          .toVector,
        a.temporal.changes
          .map(c => ScholarPickler.write(c.copy(provenance = c.provenance.copy(runId = "masked"))))
          .collect()
          .sorted
          .toVector
      )
    }
    val one = snapshot(1)
    assertEquals(snapshot(5), one)
  }
}
