package org.scholarchain.spark

import org.scholarchain.core.*

/** Hand-checkable graphs for jobs 1 to 3. Each test states its expected-value table in the code:
  * per researcher `(P_r, C_r, T_r, A_r, M_r, W_r, maximumTeamWorkIds)` and per edge
  * `(jointPublicationCount, firstCollaborationYear, lastCollaborationYear, representativeWorkIds)`.
  * `T_r`, `A_r` and `M_r` count coauthors (`teamSize - 1`), the one convention everywhere.
  */
class GraphFixturesSpec extends SparkSuite {

  private val W1 = TimeWindow(2000, 2005)
  private val W2 = TimeWindow(2006, 2010)

  private def noInvariantFailures(r: PipelineResult): Unit =
    assertEquals(failures(r), Vector.empty[InvariantFailure], "invariant failures")

  test("triangle plus pendant: C_r, W_r, T_r, A_r, M_r and pair weights") {
    // w1 2001: A B C   w2 2003: A B   w3 2002: C D
    val f = InputFixture()
      .work("w1", 2001, "A", "B", "C")
      .work("w2", 2003, "A", "B")
      .work("w3", 2002, "C", "D")
    val r = runFixture(f)
    // researcher -> (P, C, T, A, M, W, max-team works)
    val expected = Map(
      "A" -> (2L, 2L, 3L, 1.5, 2L, 3L, Vector("w1")),
      "B" -> (2L, 2L, 3L, 1.5, 2L, 3L, Vector("w1")),
      "C" -> (2L, 3L, 3L, 1.5, 2L, 3L, Vector("w1")),
      "D" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("w3"))
    )
    assertEquals(statsTable(r, f, W1), expected)
    // pair -> (weight, first, last, representative works)
    val edges = Map(
      "A-B" -> (2L, 2001, 2003, Vector("w1", "w2")),
      "A-C" -> (1L, 2001, 2001, Vector("w1")),
      "B-C" -> (1L, 2001, 2001, Vector("w1")),
      "C-D" -> (1L, 2002, 2002, Vector("w3"))
    )
    assertEquals(edgeTable(r, f, W1), edges)
    assertEquals(edgeTable(r, f, W2), Map.empty[String, (Long, Int, Int, Vector[String])])
    assertEquals(statsTable(r, f, W2), Map.empty)
    // Symmetry: the adjacency built in both directions gives every researcher degree C_r.
    val labels = f.labelsByNode
    val w1 = W1
    val adjacency = r.graph.edges
      .filter(_.window == w1)
      .flatMap(e => Seq(e.researcherA -> e.researcherB, e.researcherB -> e.researcherA))
      .collect()
      .groupMapReduce(x => labels(x._1))(_ => 1L)(_ + _)
    assertEquals(adjacency, expected.map((k, v) => k -> v._2))
    noInvariantFailures(r)
    // Every edge has a stable ID and the support set behind its pointer.
    val e = r.graph.edges.collect().find(x => x.jointPublicationCount == 2L).get
    assertEquals(
      Right(e.edgeId),
      StableIds.coauthorEdgeId(e.researcherA, e.researcherB, W1, "coauthor-v1")
    )
    assertEquals(e.provenance.sourceRecordId, Keys.supportPointer(e.edgeId))
    assertEquals(
      r.graph.support.filter(_.edgeId == e.edgeId).map(_.workId).collect().sorted.toVector,
      Vector(f.workId("w1"), f.workId("w2"))
    )
  }

  test("star with a single-author work: P_r counts single-author works, M_r ties list every work") {
    // s0 2001: S alone   s1..s4 2001..2004: S with L1..L4
    val f = InputFixture().work("s0", 2001, "S")
    (1 to 4).foreach(i => f.work(s"s$i", 2000 + i, "S", s"L$i"))
    val r = runFixture(f)
    val expected = Map(
      "S" -> (5L, 4L, 4L, 0.8, 1L, 4L, Vector("s1", "s2", "s3", "s4")),
      "L1" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("s1")),
      "L2" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("s2")),
      "L3" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("s3")),
      "L4" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("s4"))
    )
    assertEquals(statsTable(r, f, W1), expected)
    assertEquals(edgeTable(r, f, W1).keySet, Set("L1-S", "L2-S", "L3-S", "L4-S"))
    assert(edgeTable(r, f, W1).values.forall(_._1 == 1L))
    noInvariantFailures(r)
  }

  test("large team (12 authors): 66 pairs; above maxTeamSize no pair but P/T/A/M still count") {
    val people = (1 to 12).map(i => s"P$i")
    val f = InputFixture().work("big", 2003, people*)
    val r = runFixture(f)
    // every author: P=1, C=11, T=11, A=11, M=11, W=11
    val expected = people.map(p => p -> (1L, 11L, 11L, 11.0, 11L, 11L, Vector("big"))).toMap
    assertEquals(statsTable(r, f, W1), expected)
    assertEquals(r.graph.edges.count(), 66L)
    assert(r.graph.edges.collect().forall(_.jointPublicationCount == 1L))
    noInvariantFailures(r)

    val capped = runFixture(f, s = settings(maxTeamSize = 10))
    // above the guard: P=1, C=0, T=11, A=11, M=11, W=0; the 66 pairs are counted as dropped
    val cappedExpected = people.map(p => p -> (1L, 0L, 11L, 11.0, 11L, 0L, Vector("big"))).toMap
    assertEquals(statsTable(capped, f, W1), cappedExpected)
    assertEquals(capped.graph.edges.count(), 0L)
    assertEquals(droppedByReason(capped).get("POLICY/TEAM_ABOVE_MAX_TEAM_SIZE"), Some(66L))
    noInvariantFailures(capped)
  }

  test("repeated pair across years spanning two windows (inclusive window ends)") {
    // r1 2005, r2 2006, r3 2010, r4 2011: A B     r5 2000: A C
    val f = InputFixture()
      .work("r1", 2005, "A", "B")
      .work("r2", 2006, "A", "B")
      .work("r3", 2010, "A", "B")
      .work("r4", 2011, "A", "B")
      .work("r5", 2000, "A", "C")
    val all = TimeWindow(2000, 2011)
    val r = runFixture(f, windows = Vector(W1, W2, all))
    assertEquals(
      edgeTable(r, f, W1),
      Map("A-B" -> (1L, 2005, 2005, Vector("r1")), "A-C" -> (1L, 2000, 2000, Vector("r5")))
    )
    assertEquals(edgeTable(r, f, W2), Map("A-B" -> (2L, 2006, 2010, Vector("r2", "r3"))))
    // overlapping windows each count the pair: 2000-2011 sees all four A-B works
    assertEquals(
      edgeTable(r, f, all),
      Map(
        "A-B" -> (4L, 2005, 2011, Vector("r1", "r2", "r3", "r4")),
        "A-C" -> (1L, 2000, 2000, Vector("r5"))
      )
    )
    assertEquals(
      statsTable(r, f, W1),
      Map(
        "A" -> (2L, 2L, 2L, 1.0, 1L, 2L, Vector("r1", "r5")),
        "B" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("r1")),
        "C" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("r5"))
      )
    )
    assertEquals(
      statsTable(r, f, W2),
      Map(
        "A" -> (2L, 1L, 2L, 1.0, 1L, 2L, Vector("r2", "r3")),
        "B" -> (2L, 1L, 2L, 1.0, 1L, 2L, Vector("r2", "r3"))
      )
    )
    // the edge IDs differ per window (the window is hashed in)
    assertEquals(r.graph.edges.map(_.edgeId).distinct().count(), r.graph.edges.count())
    noInvariantFailures(r)
  }

  test("representativeWorkIds are bounded and sorted; the support set keeps every work") {
    val f = InputFixture()
    (1 to 5).foreach(i => f.work(s"b$i", 2000 + i, "A", "B"))
    val r = runFixture(f, s = settings(maxRepresentativeWorkIds = 2))
    assertEquals(edgeTable(r, f, W1), Map("A-B" -> (5L, 2001, 2005, Vector("b1", "b2"))))
    val e = r.graph.edges.collect().head
    assertEquals(r.graph.support.filter(_.edgeId == e.edgeId).count(), 5L)
    assertEquals(e.provenance.counters("representativeWorkIdsListed"), 2L)
    assertEquals(e.provenance.counters("supportSetSize"), 5L)
    noInvariantFailures(r)
  }

  /** Stats and edges with the F1 singletons labelled `label@work#ordinal`. */
  private def f1Labels(f: InputFixture, singletons: (String, Int, String)*): Map[String, String] =
    singletons.map((w, i, l) => f.singleton(w, i) -> l).toMap
  private def relabel[V](m: Map[String, V], labels: Map[String, String]): Map[String, V] =
    m.map { (k, v) =>
      val replaced = labels.foldLeft(k)((s, l) => s.replace(l._1, l._2))
      // a pair key is "x-y" of two labels; labels contain no '-' once the singleton IDs are replaced
      (if (replaced != k) replaced.split("-").sorted.mkString("-") else k) -> v
    }

  test(
    "F1 self-pair (R8, R11): the mapping is rejected, both positions stay singletons; their mutual pair is dropped and counted"
  ) {
    // sp 2001: A A (both positions would resolve to A)   ok 2002: A B
    val f = InputFixture().work("sp", 2001, "A", "A").work("ok", 2002, "A", "B")
    val r = runFixture(f)
    val d = droppedByReason(r)
    val labels = f1Labels(f, ("sp", 0, "A@sp#0"), ("sp", 1, "A@sp#1"))
    // the mapping is an integrity violation; the positions are not removed
    assertEquals(d.get("INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), Some(2L))
    // human decision (R11, "Drop and count it"): the mutual pair of the F1 group would be one
    // researcher, so it is a resolution self-pair, dropped and counted
    assertEquals(d.get("POLICY/RESOLUTION_SELF_PAIR"), Some(1L))
    assertEquals(r.ledger.counterValue(jobs.CoauthorGraphJob.Job, "resolutionSelfPairsDropped"), 1L)
    assertEquals(d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    // edges W1: only A-B (no edge between the two A positions of sp)
    assertEquals(relabel(edgeTable(r, f, W1), labels), Map("A-B" -> (1L, 2002, 2002, Vector("ok"))))
    // researcher | P | C | T | A   | M | W
    // A, B       | 1 | 1 | 1 | 1.0 | 1 | 1   (ok)
    // A@sp#0/#1  | 1 | 0 | 1 | 1.0 | 1 | 0   (sp: team 2, so T = M = 1; the only pair was dropped)
    assertEquals(
      relabel(statsTable(r, f, W1), labels),
      Map(
        "A" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("ok")),
        "B" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("ok")),
        "A@sp#0" -> (1L, 0L, 1L, 1.0, 1L, 0L, Vector("sp")),
        "A@sp#1" -> (1L, 0L, 1L, 1.0, 1L, 0L, Vector("sp"))
      )
    )
    val status = statusOf(r)
    assertEquals(status.get(f.singleton("sp", 0)), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(status.get(f.singleton("sp", 1)), Some(ResearcherResolutionStatus.UNLINKED))
    assert(r.graph.edges.collect().forall(e => e.researcherA != e.researcherB))
    noInvariantFailures(r)
  }

  test(
    "F1 (R8, R11): two positions of one record mapped to one researcher keep their singletons, AUTHORED rows and pairs with others"
  ) {
    // f1 2001: A A D   f2 2002: A D
    val f = InputFixture().work("f1", 2001, "A", "A", "D").work("f2", 2002, "A", "D")
    val r = runFixture(f)
    val d = droppedByReason(r)
    val labels = f1Labels(f, ("f1", 0, "A@f1#0"), ("f1", 1, "A@f1#1"))
    assertEquals(d.get("INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), Some(2L))
    // f1 pairs: (1,2) is the F1 group's mutual pair (dropped, counted); (1,3) and (2,3) stay
    assertEquals(d.get("POLICY/RESOLUTION_SELF_PAIR"), Some(1L))
    assertEquals(d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), None)
    // researcher | P | C | T | A   | M | W
    // A          | 1 | 1 | 1 | 1.0 | 1 | 1   (f2 only)
    // D          | 2 | 3 | 3 | 1.5 | 2 | 3   (f1: A@f1#0, A@f1#1; f2: A; T = 2 + 1). The resolver
    //            |   |   |   |     |   |     reads one A, so C = 3 OVERSTATES D's breadth (disclosed)
    // A@f1#0/#1  | 1 | 1 | 2 | 2.0 | 2 | 1   (f1: team 3, coauthor D only)
    assertEquals(
      relabel(statsTable(r, f, W1), labels),
      Map(
        "A" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("f2")),
        "D" -> (2L, 3L, 3L, 1.5, 2L, 3L, Vector("f1")),
        "A@f1#0" -> (1L, 1L, 2L, 2.0, 2L, 1L, Vector("f1")),
        "A@f1#1" -> (1L, 1L, 2L, 2.0, 2L, 1L, Vector("f1"))
      )
    )
    assertEquals(
      relabel(edgeTable(r, f, W1), labels),
      Map(
        "A-D" -> (1L, 2002, 2002, Vector("f2")),
        "A@f1#0-D" -> (1L, 2001, 2001, Vector("f1")),
        "A@f1#1-D" -> (1L, 2001, 2001, Vector("f1"))
      )
    )
    // not silently consolidated: A's node lists only its f2 position
    val a = r.tables.resolutions.collect().find(_.researcherId == f.node("A")).get
    assertEquals(a.mentionIds, Vector(StableIds.mentionId(f.workId("f2"), 0).toOption.get))
    val f1Work = f.workId("f1")
    assertEquals(r.tables.authored.filter(_.workId == f1Work).count(), 3L)
    // the INTEGRITY row names the rejected mapping
    val rows = r.tables.dropped
      .filter(_.reasonCode == "SAME_RECORD_POSITIONS_ONE_RESEARCHER")
      .collect()
      .toVector
    assertEquals(rows.size, 2)
    assert(rows.forall(_.detail.contains(s"mapping to ${f.node("A")} rejected")), rows)
    noInvariantFailures(r)
  }

  test("unresolved endpoint stays its own node, labelled UNRESOLVED, never merged") {
    // u1 2001: A u:X   u2 2002: A u:X   (the same label on two records = two singleton nodes)
    val f = InputFixture().work("u1", 2001, "A", "u:X").work("u2", 2002, "A", "u:X")
    val r = runFixture(f)
    val x1 = f.singleton("u1", 1)
    val x2 = f.singleton("u2", 1)
    assertNotEquals(x1, x2)
    val status = statusOf(r)
    assertEquals(status.get(x1), Some(ResearcherResolutionStatus.UNRESOLVED))
    assertEquals(status.get(x2), Some(ResearcherResolutionStatus.UNRESOLVED))
    assertEquals(status.get(f.node("A")), Some(ResearcherResolutionStatus.LINKED))
    // the UNRESOLVED link's external canonicalId is not a node
    assert(!status.keySet.exists(_.startsWith("s2author:")), status.keySet)
    assertEquals(
      statsTable(r, f, W1),
      Map(
        "A" -> (2L, 2L, 2L, 1.0, 1L, 2L, Vector("u1", "u2")),
        "u:X@u1" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("u1")),
        "u:X@u2" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("u2"))
      )
    )
    val u = r.collaboration.uncertainty
      .collect()
      .find(x => x.researcherId == f.node("A") && x.window == W1)
      .get
    // (C, W, unlinked, unresolved, conflict, coauthor share, weight share)
    assertEquals(
      (
        u.distinctCoauthorCount,
        u.weightedDegree,
        u.unlinkedCoauthorCount,
        u.unresolvedCoauthorCount,
        u.conflictCoauthorCount,
        u.uncertainCoauthorShare,
        u.uncertainWeightShare
      ),
      (2L, 2L, 0L, 2L, 0L, Some(1.0), Some(1.0))
    )
    val res = r.tables.resolutions.collect().find(_.researcherId == x1).get
    assert(res.decisionIds.nonEmpty && res.canonicalLinkIds.size == 1, res)
    noInvariantFailures(r)
  }

  test(
    "conflict, singleton and unlinked endpoints: labelled, separate, and in the uncertainty table"
  ) {
    // c1 2001: A c:Y B   c2 2002: A s:Z n:W
    val f = InputFixture().work("c1", 2001, "A", "c:Y", "B").work("c2", 2002, "A", "s:Z", "n:W")
    val r = runFixture(f)
    val status = statusOf(r)
    assertEquals(status.get(f.singleton("c1", 1)), Some(ResearcherResolutionStatus.CONFLICT))
    assertEquals(status.get(f.singleton("c2", 1)), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(status.get(f.singleton("c2", 2)), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(statsTable(r, f, W1)("A"), (2L, 4L, 4L, 2.0, 2L, 4L, Vector("c1", "c2")))
    val u = r.collaboration.uncertainty
      .collect()
      .find(x => x.researcherId == f.node("A") && x.window == W1)
      .get
    assertEquals(
      (
        u.unlinkedCoauthorCount,
        u.unresolvedCoauthorCount,
        u.conflictCoauthorCount,
        u.unlinkedEdgeWeight,
        u.conflictEdgeWeight,
        u.uncertainCoauthorShare
      ),
      (2L, 0L, 1L, 2L, 1L, Some(0.75))
    )
    val b = r.collaboration.uncertainty.collect().find(x => x.researcherId == f.node("B")).get
    assertEquals((b.conflictCoauthorCount, b.uncertainCoauthorShare), (1L, Some(0.5)))
    assertEquals(r.ledger.counterValue(jobs.CanonicalTablesJob.Job, "nodes/LINKED"), 2L)
    assertEquals(r.ledger.counterValue(jobs.CanonicalTablesJob.Job, "nodes/CONFLICT"), 1L)
    assertEquals(r.ledger.counterValue(jobs.CanonicalTablesJob.Job, "nodes/UNLINKED"), 2L)
    noInvariantFailures(r)
  }

  test("a work without a year is counted and left out of every window") {
    // ny (no year): A B   y 2001: A C
    val f = InputFixture().work("ny", None, "A", "B").work("y", Some(2001), "A", "C")
    val r = runFixture(f)
    assertEquals(r.ledger.counterValue(jobs.CanonicalTablesJob.Job, "worksWithoutYear"), 1L)
    assertEquals(r.ledger.counterValue(jobs.CoauthorGraphJob.Job, "worksWithoutYearExcluded"), 1L)
    assertEquals(r.ledger.counterValue(jobs.CollaborationStatsJob.Job, "authoredWithoutYear"), 2L)
    assertEquals(droppedByReason(r).get("POLICY/WORK_WITHOUT_YEAR_EXCLUDED_FROM_WINDOWS"), Some(1L))
    assertEquals(edgeTable(r, f, W1), Map("A-C" -> (1L, 2001, 2001, Vector("y"))))
    assertEquals(edgeTable(r, f, W2), Map.empty[String, (Long, Int, Int, Vector[String])])
    assertEquals(
      statsTable(r, f, W1),
      Map(
        "A" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("y")),
        "C" -> (1L, 1L, 1L, 1.0, 1L, 1L, Vector("y"))
      )
    )
    // B is still a node (it has an AUTHORED row), only without windowed metrics
    assert(statusOf(r).contains(f.node("B")))
    noInvariantFailures(r)
  }

  test("work ID in several sources and a resolver-merged work: each work counts once") {
    // x 2001: A B (selected Crossref; a DBLP copy of the same work ID exists only in all-source works)
    // m (DBLP, no DOI) and m2 (Crossref) 2002: A B, merged by an ACCEPTED WORK link
    val f = InputFixture()
      .work("x", 2001, "A", "B")
      .otherSourceCopy("x", "A", "B")
      .dblpWork("m", 2002, "A", "B")
      .work("m2", 2002, "A", "B")
      .sameWork("m2", "m")
    val r = runFixture(f)
    // A-B: x and the merged work, 2 not 3 (and not 4)
    assertEquals(edgeTable(r, f, W1), Map("A-B" -> (2L, 2001, 2002, Vector("m", "x"))))
    assertEquals(
      statsTable(r, f, W1),
      Map(
        "A" -> (2L, 1L, 2L, 1.0, 1L, 2L, Vector("m", "x")),
        "B" -> (2L, 1L, 2L, 1.0, 1L, 2L, Vector("m", "x"))
      )
    )
    val job1 = jobs.CanonicalTablesJob.Job
    assertEquals(r.ledger.counterValue(job1, "allSourceWorkRecordsRead"), 4L)
    assertEquals(r.ledger.counterValue(job1, "workIdsInSeveralSourceRecords"), 1L)
    assertEquals(r.ledger.counterValue(job1, "worksMergedAway"), 1L)
    // 1 work row + 2 positions (job 1) + 1 pair (job 2)
    assertEquals(droppedByReason(r).get("POLICY/MERGED_WORK_NON_REPRESENTATIVE_RECORD"), Some(4L))
    val wr = r.tables.workResolution
      .collect()
      .map(w => f.workNameOf(w.workId) -> (w.included, f.workNameOf(w.canonicalWorkId)))
      .toMap
    assertEquals(wr, Map("x" -> (true, "x"), "m" -> (true, "m2"), "m2" -> (false, "m2")))
    noInvariantFailures(r)
  }

  test("dangling and inconsistent references go to rejected-integrity with counters") {
    // v1 2001: A B with a venue that does not exist; v2 2001: A C with an existing venue
    // rj 2002: A r:Q (Q's LINKED link has no ACCEPTED decision); dl 2003: A B with a second link on B
    // Repair R3: a link the run cannot use does not drop the position. Q on rj and B on dl keep their
    // provisional singleton nodes (UNLINKED), their AUTHORED rows and their pairs with A.
    val f = InputFixture()
      .venue("dblp-venue:conf/known", "Known")
      .workWithVenue("v1", 2001, "dblp-venue:conf/none", "A", "B")
      .workWithVenue("v2", 2001, "dblp-venue:conf/known", "A", "C")
      .work("rj", 2002, "A", "r:Q")
      .work("dl", 2003, "A", "B")
      .duplicateIdentityLink("dl", 1, "E")
      .danglingAuthorPaper()
    val r = runFixture(f)
    val d = droppedByReason(r)
    assertEquals(d.get("INTEGRITY/DANGLING_VENUE_REFERENCE"), Some(1L))
    assertEquals(d.get("INTEGRITY/AUTHORSHIP_NOT_IN_SELECTED_WORKS"), Some(1L))
    assertEquals(d.get("INTEGRITY/LINKED_WITHOUT_ACCEPTED_DECISION"), Some(1L))
    assertEquals(d.get("INTEGRITY/MULTIPLE_IDENTITY_LINKS"), Some(1L))
    assertEquals(
      d.get("INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"),
      None
    ) // A-Q on rj and A-B on dl are edges
    val status = statusOf(r)
    assertEquals(status.get(f.singleton("rj", 1)), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(status.get(f.singleton("dl", 1)), Some(ResearcherResolutionStatus.UNLINKED))
    assertEquals(r.ledger.counterValue(jobs.CanonicalTablesJob.Job, "publishedIn"), 1L)
    // A: v1, v2, rj, dl; C_r = B, C, Q (singleton on rj), B (singleton on dl); W_r = 4
    assertEquals(
      statsTable(r, f, W1)("A"),
      (4L, 4L, 4L, 1.0, 1L, 4L, Vector("dl", "rj", "v1", "v2"))
    )
    // every AUTHORED row points to an existing researcher and work
    val researchers = r.tables.researchers.map(_.researcherId).collect().toSet
    val works = r.tables.works.map(_.workId).collect().toSet
    assert(r.tables.authored.collect().forall(a => researchers(a.researcherId) && works(a.workId)))
    noInvariantFailures(r)
  }

  test(
    "ResearcherMetrics assembly from the statistics and a component membership (job 4 stand-in)"
  ) {
    val f = InputFixture()
      .work("w1", 2001, "A", "B", "C")
      .work("w2", 2003, "A", "B")
      .work("w3", 2002, "C", "D")
    val r = runFixture(f)
    val members = Vector("A", "B", "C").map(f.node)
    val anchor = members.min
    val componentId = StableIds.componentId(W1, "coauthor-v1", anchor).toOption.get
    val prov = InputFixture.derived(SchemaVersions.ComponentMembership, "fixture")
    // D deliberately has no membership: its metrics must be rejected, not given a placeholder
    val memberships = sc.parallelize(
      members.map(m => ComponentMembership(m, W1, "coauthor-v1", componentId, 4L, prov))
    )
    val (metrics, dropped) =
      jobs.CollaborationStatsJob.toMetrics(r.ctx, r.collaboration.stats, memberships)
    val got = metrics
      .collect()
      .map(m =>
        f.labelsByNode(m.researcherId) -> (
          m.publicationCount,
          m.distinctCoauthorCount,
          m.totalCoauthorOccurrences,
          m.averageCoauthorsPerPaper,
          m.maximumCoauthorsOnOnePaper,
          m.weightedDegree,
          m.componentSize,
          m.windowStartYear,
          m.windowEndYear
        )
      )
      .toMap
    assertEquals(
      got,
      Map(
        "A" -> (2L, 2L, 3L, 1.5, 2L, 3.0, 4L, 2000, 2005),
        "B" -> (2L, 2L, 3L, 1.5, 2L, 3.0, 4L, 2000, 2005),
        "C" -> (2L, 3L, 3L, 1.5, 2L, 3.0, 4L, 2000, 2005)
      )
    )
    assert(
      metrics
        .collect()
        .forall(m =>
          m.componentId == componentId && m.metricVersion == SparkVersions.MetricVersion && m.bridgeScore.isEmpty
        )
    )
    assertEquals(dropped.map(_.reasonCode).collect().toVector, Vector("METRICS_WITHOUT_COMPONENT"))
  }

  test("a record that fails its contract is a SCHEMA_INVALID row, not a silent drop") {
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, e) = f.write(tempDir("schema"))
    val part = java.nio.file.Paths.get(h.exportDir("pair-candidates")).resolve("part-00000")
    java.nio.file.Files
      .writeString(part, """{"researcherA":"x"}""" + "\n", java.nio.file.StandardOpenOption.APPEND)
    val r = Pipeline.run(sc, h, e, graphConfig(), settings(), 1)
    assertEquals(droppedByReason(r).get("INTEGRITY/SCHEMA_INVALID"), Some(1L))
    assertEquals(edgeTable(r, f, W1).keySet, Set("A-B"))
  }

  test("same inputs give the same outputs under different partition counts") {
    val f = InputFixture()
      .work("w1", 2001, "A", "B", "C")
      .work("w2", 2003, "A", "B")
      .work("w3", 2007, "C", "u:D")
    val (h, e) = f.write(tempDir("determinism"))
    def snapshot(p: Int) = {
      val r = Pipeline.run(sc, h, e, graphConfig(), settings(graphPartitions = p), 1)
      val edges = r.graph.edges
        .map(x =>
          (
            x.edgeId,
            x.jointPublicationCount,
            x.firstCollaborationYear,
            x.lastCollaborationYear,
            x.representativeWorkIds.mkString(",")
          )
        )
        .collect()
        .sorted
        .toVector
      val stats = r.collaboration.stats
        .map(s => ScholarPickler.write(s.copy(provenance = s.provenance.copy(runId = "masked"))))
        .collect()
        .sorted
        .toVector
      val nodes = r.tables.resolutions
        .map(x => (x.researcherId, x.status.toString, x.mentionIds.mkString(",")))
        .collect()
        .sortBy(_._1)
        .toVector
      (edges, stats, nodes)
    }
    val one = snapshot(1)
    assertEquals(snapshot(7), one)
    assertEquals(snapshot(1), one)
  }
}
