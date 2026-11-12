package org.scholarchain.adversarial.spark

import org.scholarchain.core.*
import org.scholarchain.spark.*
import org.scholarchain.spark.jobs.*

/** P6-WO-07 cases 1 to 5 and the resolver-key normalization case: the Phase 6 identity rules.
  *
  * Windows: W1 = 2000-2004, W2 = 2005-2009 (inclusive, adjacent). Person labels (`A`, `B`, ...) get
  * a LINKED identity link backed by an ACCEPTED decision on every position; `u:`/`c:` labels get an
  * UNRESOLVED/CONFLICTED link (see the Spark module's `InputFixture`).
  */
class SparkIdentityAdversarialSpec extends SparkAdvSuite {

  private val CT = CanonicalTablesJob.Job
  private val CG = CoauthorGraphJob.Job

  // ---- case 1 ---------------------------------------------------------------------------------
  //
  // Rule (prompt.md "Identity rules", F1; README Phase 6 job 2 "drop self-pairs created by
  // resolution (count them)"; human decision on review round 3 finding 2, "Drop and count it",
  // option (b)): a canonical MAPPING that would put two positions of one author list on one
  // researcher is rejected and counted as an integrity violation, never consolidated. Each such
  // position stays its own provisional singleton `identityId(mentionId)` (UNLINKED) with its
  // AUTHORED row and its pairs with OTHER positions; the pairs WITHIN one F1 group (the would-be
  // self-pairs) are dropped and counted as POLICY/RESOLUTION_SELF_PAIR, never an edge. The
  // record's team size still counts every position.

  test(
    "P6-07 case 1: a would-be resolution self-pair: mapping rejected (F1) and counted; positions kept; the self-pair dropped and counted"
  ) {
    // s1 (2001): A, B, A  -> positions 0 and 2 would both map to A (F1: mapping rejected)
    // s2 (2002): A, C     -> A's only accepted mapping
    val f = InputFixture().work("s1", 2001, "A", "B", "A").work("s2", 2002, "A", "C")
    val (h, rr) = writeFixture(f, "case1")
    val r = jobs13(h, rr)
    val (a, b, c) = (f.node("A"), f.node("B"), f.node("C"))
    val s0 = f.singleton("s1", 0) // provisional singleton of s1 position 1
    val s2 = f.singleton("s1", 2) // provisional singleton of s1 position 3

    // nodes: A, B, C LINKED; S0, S2 UNLINKED (5 nodes; nothing merged into A, no mention lost)
    assertEquals(
      statusesOf(r),
      Map(
        a -> ResearcherResolutionStatus.LINKED,
        b -> ResearcherResolutionStatus.LINKED,
        c -> ResearcherResolutionStatus.LINKED,
        s0 -> ResearcherResolutionStatus.UNLINKED,
        s2 -> ResearcherResolutionStatus.UNLINKED
      )
    )
    // Expected-value table (W1), hand-derived:
    //   s1 pairs: S0-B kept, S0-S2 DROPPED (would-be self-pair), B-S2 kept; s2: A-C kept
    //   researcher | P | C | T | A   | M | W
    //   A          | 1 | 1 | 1 | 1.0 | 1 | 1   (s2 only; the s1 positions are not A)
    //   B          | 1 | 2 | 2 | 2.0 | 2 | 2   (coauthors S0, S2)
    //   C          | 1 | 1 | 1 | 1.0 | 1 | 1
    //   S0         | 1 | 1 | 2 | 2.0 | 2 | 1   (coauthor B only; team of 3 still gives T = 2)
    //   S2         | 1 | 1 | 2 | 2.0 | 2 | 1
    assertStats(
      statTable(r, W1),
      Map(
        a -> Stat(1, 1, 1, 1.0, 1, 1),
        b -> Stat(1, 2, 2, 2.0, 2, 2),
        c -> Stat(1, 1, 1, 1.0, 1, 1),
        s0 -> Stat(1, 1, 2, 2.0, 2, 1),
        s2 -> Stat(1, 1, 2, 2.0, 2, 1)
      ),
      "W1"
    )
    // edges W1 (weight, first, last, works): A-C, B-S0, B-S2 only; never S0-S2, never A-A
    val s1Id = f.workId("s1")
    assertEquals(
      edgeTable(r, W1),
      Map(
        pairKey(a, c) -> (1L, 2002, 2002, Vector(f.workId("s2"))),
        pairKey(b, s0) -> (1L, 2001, 2001, Vector(s1Id)),
        pairKey(b, s2) -> (1L, 2001, 2001, Vector(s1Id))
      )
    )
    assert(r.graph.edges.collect().forall(e => e.researcherA != e.researcherB))
    // counted:
    //   INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER = 2, keys = the two positions' mention IDs,
    //     each naming the rejected canonical ID A
    //   POLICY/RESOLUTION_SELF_PAIR = 1 (the pair S0-S2 on s1); resolutionSelfPairsDropped = 1
    //   no rejected pair: PAIR_ENDPOINT_NOT_AUTHORED = 0; retired counter f1RejectedMappingPairs absent
    assertEquals(dropped(r, CT, "INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), 2L)
    val f1 = dropsOf(r).filter(_.reasonCode == "SAME_RECORD_POSITIONS_ONE_RESEARCHER")
    assertEquals(f1.map(_.category).toSet, Set(DropCategory.INTEGRITY))
    assertEquals(f1.map(_.recordKey).toSet, Set(mention(f, "s1", 0), mention(f, "s1", 2)))
    assert(f1.forall(_.detail.contains(a)), f1.map(_.detail))
    assertEquals(dropped(r, CG, "POLICY/RESOLUTION_SELF_PAIR"), 1L)
    assertEquals(r.ledger.counterValue(CG, "resolutionSelfPairsDropped"), 1L)
    val selfPairs = dropsOf(r).filter(_.reasonCode == "RESOLUTION_SELF_PAIR")
    assertEquals(selfPairs.size, 1)
    val k = selfPairs.head.recordKey
    assert(k.contains(s0) && k.contains(s2) && k.contains(s1Id), k)
    assertEquals(dropped(r, CG, "INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), 0L)
    assert(
      r.ledger.jobCounters.forall(!_.counters.contains("f1RejectedMappingPairs")),
      r.ledger.jobCounters.map(_.counters.keySet)
    )
    // no mention lost: 5 AUTHORED rows (3 on s1, 2 on s2); no node holds two s1 positions
    val authored = r.tables.authored.collect().toVector
    assertEquals(authored.size, 5)
    assertEquals(authored.filter(_.workId == s1Id).map(_.researcherId).toSet, Set(s0, b, s2))
    val resolutions = r.tables.resolutions.collect().toVector
    assertEquals(resolutions.find(_.researcherId == a).get.mentionIds, Vector(mention(f, "s2", 0)))
    assert(
      resolutions.forall(x =>
        Vector(0, 1, 2).count(i => x.mentionIds.contains(mention(f, "s1", i))) <= 1
      ),
      resolutions.map(x => x.researcherId -> x.mentionIds)
    )
    // B's coauthors are both UNLINKED singletons: uncertainty 2 of 2
    val ub =
      r.collaboration.uncertainty.collect().find(u => u.researcherId == b && u.window == W1).get
    assertEquals((ub.unlinkedCoauthorCount, ub.uncertainCoauthorShare), (2L, Some(1.0)))
    assertEquals(checkedValue(r, CG, "no self-loop"), Some(0L))
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- case 2 ---------------------------------------------------------------------------------

  test(
    "P6-07 case 2: two positions of one record LINKED (each by its own ACCEPTED link) to one researcher: mapping rejected, positions kept, group self-pairs dropped"
  ) {
    // f (2003): A, A        -> A exists nowhere else
    // g (2003): B, C, B, C  -> two F1 groups on one record
    // h (2004): D, E        -> control
    val f = InputFixture()
      .work("f", 2003, "A", "A")
      .work("g", 2003, "B", "C", "B", "C")
      .work("h", 2004, "D", "E")
    val (h, rr) = writeFixture(f, "case2")

    // Precondition (input, not output): each F1 position has its OWN LINKED link to the same
    // canonical ID, and each link cites an ACCEPTED decision of the run.
    val accepted = decisions(rr, ResolutionTask.RESEARCHER_IDENTITY)
      .filter(_.outcome == MatchOutcome.ACCEPTED)
      .map(_.decisionId)
      .toSet
    val links = identityLinks(rr)
    val onF = links.filter(_.sourceQualifiedIds.exists(_.contains("fixture.f#")))
    assertEquals(onF.size, 2)
    assertEquals(onF.map(_.linkStatus).toSet, Set(LinkStatus.LINKED))
    assertEquals(onF.map(_.canonicalId).toSet, Set(f.node("A")))
    assertEquals(onF.map(_.memberId).distinct.size, 2)
    assert(onF.forall(_.decisionIds.exists(accepted)), onF)

    val r = jobs13(h, rr)
    // Hand-derived: all 6 F1 positions keep their provisional singleton (UNLINKED); A, B and C get
    // NO canonical node (their only mappings are rejected). Nodes = D, E + 6 singletons = 8.
    val fs = Vector(0, 1).map(i => f.singleton("f", i))
    val gs = Vector(0, 1, 2, 3).map(i => f.singleton("g", i)) // labels B, C, B, C
    val (d, e) = (f.node("D"), f.node("E"))
    val nodes = statusesOf(r)
    assertEquals(
      nodes,
      ((fs ++ gs).map(_ -> ResearcherResolutionStatus.UNLINKED) ++
        Vector(d, e).map(_ -> ResearcherResolutionStatus.LINKED)).toMap
    )
    assert(Vector("A", "B", "C").map(f.node).forall(id => !nodes.contains(id)))
    assertEquals(r.tables.authored.collect().length, 8)
    // pairs: f: F0-F1 DROPPED (A-A group);
    //        g: G0-G2 (B-B) and G1-G3 (C-C) DROPPED; G0-G1, G0-G3, G1-G2, G2-G3 kept (B-C);
    //        h: D-E kept  -> 5 edges, every weight 1
    val e1 = edgeTable(r, W1)
    assertEquals(
      e1.keySet,
      Set(
        pairKey(gs(0), gs(1)),
        pairKey(gs(0), gs(3)),
        pairKey(gs(1), gs(2)),
        pairKey(gs(2), gs(3)),
        pairKey(d, e)
      )
    )
    assert(e1.values.forall(_._1 == 1L), e1)
    //   W1  researcher | P | C | T | A   | M | W
    //       F0, F1     | 1 | 0 | 1 | 1.0 | 1 | 0   (team of 2; their only pair is the self-pair)
    //       G0..G3     | 1 | 2 | 3 | 3.0 | 3 | 2   (each keeps its 2 cross-label coauthors)
    //       D, E       | 1 | 1 | 1 | 1.0 | 1 | 1
    assertStats(
      statTable(r, W1),
      (fs.map(_ -> Stat(1, 0, 1, 1.0, 1, 0)) ++ gs.map(_ -> Stat(1, 2, 3, 3.0, 3, 2)) ++
        Vector(d, e).map(_ -> Stat(1, 1, 1, 1.0, 1, 1))).toMap,
      "W1"
    )
    // counted: 6 F1 INTEGRITY rows (one per position); RESOLUTION_SELF_PAIR = 1 (f) + 2 (g) = 3
    assertEquals(dropped(r, CT, "INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER"), 6L)
    assertEquals(
      dropsOf(r)
        .filter(_.reasonCode == "SAME_RECORD_POSITIONS_ONE_RESEARCHER")
        .map(_.recordKey)
        .toSet,
      (Vector(0, 1).map(mention(f, "f", _)) ++ Vector(0, 1, 2, 3).map(mention(f, "g", _))).toSet
    )
    assertEquals(dropped(r, CG, "POLICY/RESOLUTION_SELF_PAIR"), 3L)
    assertEquals(r.ledger.counterValue(CG, "resolutionSelfPairsDropped"), 3L)
    assertEquals(dropped(r, CG, "INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED"), 0L)
    assert(r.ledger.jobCounters.forall(!_.counters.contains("f1RejectedMappingPairs")))
    assertEquals(r.tables.works.collect().length, 3)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  test(
    "P6-07 case 2b: a NODE_ID_COLLISION mapping is rejected; its pair with the colliding singleton is a counted self-pair"
  ) {
    // n1 (2001): A, n:Q, D   (Q has no link: its node is the singleton S = identityId(n1#1))
    // n2 (2002): A, B
    // Hostile resolver output: A's LINKED links name S itself as the canonical ID, so using them
    // would merge A's positions into the unrelated singleton S.
    val f = InputFixture().work("n1", 2001, "A", "n:Q", "D").work("n2", 2002, "A", "B")
    val (h, rr) = writeFixture(f, "case2b")
    val sQ = f.singleton("n1", 1)
    rewriteIdentityLinks(rr)(l => if (l.canonicalId == f.node("A")) relink(l, sQ) else l)
    assertEquals(identityLinks(rr).count(_.canonicalId == sQ), 2)
    val r = jobs13(h, rr)
    val n0 = f.singleton("n1", 0)
    val m0 = f.singleton("n2", 0)
    val (b, d) = (f.node("B"), f.node("D"))
    // nodes: N0, M0 (A's rejected positions) and S UNLINKED; B, D LINKED. S holds only its own
    // mention. No node is A's canonical ID.
    assertEquals(
      statusesOf(r),
      Map(
        n0 -> ResearcherResolutionStatus.UNLINKED,
        m0 -> ResearcherResolutionStatus.UNLINKED,
        sQ -> ResearcherResolutionStatus.UNLINKED,
        b -> ResearcherResolutionStatus.LINKED,
        d -> ResearcherResolutionStatus.LINKED
      )
    )
    assertEquals(
      r.tables.resolutions.collect().find(_.researcherId == sQ).get.mentionIds,
      Vector(mention(f, "n1", 1))
    )
    // pairs: n1: N0-S DROPPED (both would be S), N0-D kept, S-D kept; n2: M0-B kept
    assertEquals(edgeTable(r, W1).keySet, Set(pairKey(n0, d), pairKey(sQ, d), pairKey(m0, b)))
    //   W1  researcher | P | C | T | A   | M | W
    //       N0, S      | 1 | 1 | 2 | 2.0 | 2 | 1
    //       D          | 1 | 2 | 2 | 2.0 | 2 | 2
    //       M0, B      | 1 | 1 | 1 | 1.0 | 1 | 1
    assertStats(
      statTable(r, W1),
      Map(
        n0 -> Stat(1, 1, 2, 2.0, 2, 1),
        sQ -> Stat(1, 1, 2, 2.0, 2, 1),
        d -> Stat(1, 2, 2, 2.0, 2, 2),
        m0 -> Stat(1, 1, 1, 1.0, 1, 1),
        b -> Stat(1, 1, 1, 1.0, 1, 1)
      ),
      "W1"
    )
    assertEquals(dropped(r, CT, "INTEGRITY/NODE_ID_COLLISION"), 2L)
    assertEquals(
      dropsOf(r).filter(_.reasonCode == "NODE_ID_COLLISION").map(_.recordKey).toSet,
      Set(mention(f, "n1", 0), mention(f, "n2", 0))
    )
    assertEquals(dropped(r, CG, "POLICY/RESOLUTION_SELF_PAIR"), 1L)
    assertEquals(r.tables.authored.collect().length, 5)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- case 3 ---------------------------------------------------------------------------------

  test(
    "P6-07 case 3: UNRESOLVED and CONFLICT endpoints stay separate labelled singletons; their external canonicalId never becomes a node"
  ) {
    // u1 (2001): A, u:X, c:Y   u2 (2002): A, u:X   u3, u4 (2003): A, B   u5 (2004): u:Z
    val f = InputFixture()
      .work("u1", 2001, "A", "u:X", "c:Y")
      .work("u2", 2002, "A", "u:X")
      .work("u3", 2003, "A", "B")
      .work("u4", 2003, "A", "B")
      .work("u5", 2004, "u:Z")
    val (h, rr) = writeFixture(f, "case3")
    // Hostile resolver output: every UNRESOLVED link names ONE shared external ID, and the
    // CONFLICTED link names A's own canonical ID. Using canonicalId for these links would merge
    // X@u1, X@u2 and Z into one node and fold Y into A (creating an A-A self-pair on u1).
    val shared = "s2author:4242"
    rewriteIdentityLinks(rr) { l =>
      l.linkStatus match {
        case LinkStatus.UNRESOLVED => relink(l, shared)
        case LinkStatus.CONFLICTED => relink(l, f.node("A"))
        case _                     => l
      }
    }
    assertEquals(
      identityLinks(rr).filter(_.linkStatus == LinkStatus.UNRESOLVED).map(_.canonicalId).toSet,
      Set(shared)
    )
    val r = jobs13(h, rr)
    val a = f.node("A")
    val b = f.node("B")
    val x1 = f.singleton("u1", 1)
    val y = f.singleton("u1", 2)
    val x2 = f.singleton("u2", 1)
    val z = f.singleton("u5", 0)

    // nodes and labels
    assertEquals(
      statusesOf(r),
      Map(
        a -> ResearcherResolutionStatus.LINKED,
        b -> ResearcherResolutionStatus.LINKED,
        x1 -> ResearcherResolutionStatus.UNRESOLVED,
        y -> ResearcherResolutionStatus.CONFLICT,
        x2 -> ResearcherResolutionStatus.UNRESOLVED,
        z -> ResearcherResolutionStatus.UNRESOLVED
      )
    )
    assert(!statusesOf(r).contains(shared))
    assert(r.tables.researchers.collect().forall(_.researcherId != shared))
    assertEquals(dropped(r, CG, "POLICY/RESOLUTION_SELF_PAIR"), 0L)
    assertEquals(
      r.ledger.jobCounters
        .find(_.job == CT)
        .get
        .droppedByReason
        .keySet
        .filter(_.startsWith("INTEGRITY")),
      Set.empty[String]
    )
    // edges W1: A-X1 1, A-Y 1, X1-Y 1, A-X2 1, A-B 2
    assertEquals(
      edgeTable(r, W1).view.mapValues(_._1).toMap,
      Map(
        pairKey(a, x1) -> 1L,
        pairKey(a, y) -> 1L,
        pairKey(x1, y) -> 1L,
        pairKey(a, x2) -> 1L,
        pairKey(a, b) -> 2L
      )
    )
    //   researcher | P | C | T | A    | M | W
    //   A          | 4 | 4 | 5 | 1.25 | 2 | 5
    //   B          | 2 | 1 | 2 | 1.0  | 1 | 2
    //   X1         | 1 | 2 | 2 | 2.0  | 2 | 2
    //   Y          | 1 | 2 | 2 | 2.0  | 2 | 2
    //   X2         | 1 | 1 | 1 | 1.0  | 1 | 1
    //   Z          | 1 | 0 | 0 | 0.0  | 0 | 0   (single-author)
    assertStats(
      statTable(r, W1),
      Map(
        a -> Stat(4, 4, 5, 1.25, 2, 5),
        b -> Stat(2, 1, 2, 1.0, 1, 2),
        x1 -> Stat(1, 2, 2, 2.0, 2, 2),
        y -> Stat(1, 2, 2, 2.0, 2, 2),
        x2 -> Stat(1, 1, 1, 1.0, 1, 1),
        z -> Stat(1, 0, 0, 0.0, 0, 0)
      ),
      "W1"
    )
    // Uncertainty (W1): (unlinked C, unresolved C, conflict C, unresolved W, conflict W,
    //                    uncertain share of C, uncertain share of W)
    //   A : 0, 2 (X1, X2), 1 (Y), 2, 1, 3/4 = 0.75, 3/5 = 0.6
    //   B : 0, 0, 0, 0, 0, 0.0, 0.0
    //   X1: 0, 0, 1 (Y), 0, 1, 1/2, 1/2      Y: 0, 1 (X1), 0, 1, 0, 1/2, 1/2
    //   X2: 0, 0, 0, 0, 0, 0.0, 0.0           Z: all 0, shares None (C = W = 0, no division)
    val u = r.collaboration.uncertainty
      .collect()
      .filter(_.window == W1)
      .map(x => x.researcherId -> x)
      .toMap
    def row(id: String) = {
      val x = u(id)
      (
        x.unlinkedCoauthorCount,
        x.unresolvedCoauthorCount,
        x.conflictCoauthorCount,
        x.unresolvedEdgeWeight,
        x.conflictEdgeWeight,
        x.uncertainCoauthorShare,
        x.uncertainWeightShare
      )
    }
    assertEquals(u.keySet, Set(a, b, x1, y, x2, z))
    assertEquals(row(a), (0L, 2L, 1L, 2L, 1L, Some(0.75), Some(0.6)))
    assertEquals(row(b), (0L, 0L, 0L, 0L, 0L, Some(0.0), Some(0.0)))
    assertEquals(row(x1), (0L, 0L, 1L, 0L, 1L, Some(0.5), Some(0.5)))
    assertEquals(row(y), (0L, 1L, 0L, 1L, 0L, Some(0.5), Some(0.5)))
    assertEquals(row(x2), (0L, 0L, 0L, 0L, 0L, Some(0.0), Some(0.0)))
    assertEquals(row(z), (0L, 0L, 0L, 0L, 0L, None, None))
    assertEquals(u(y).researcherStatus, ResearcherResolutionStatus.CONFLICT)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- case 4 ---------------------------------------------------------------------------------

  test(
    "P6-07 case 4: the same logical pair from two source records of one canonical work counts once"
  ) {
    // d1 (2001, Crossref): A, B, C   d2 (2001, DBLP): A, B   resolver: d1 ~ d2 (ACCEPTED WORK link)
    // d3 (2002, Crossref): A, B      (its pair candidate is ALSO duplicated in pair-candidates)
    // e1 (2006, Crossref): A, B      e2 (2006, DBLP): A, B   resolver: e1 ~ e2 (equal team sizes)
    val f = InputFixture()
      .work("d1", 2001, "A", "B", "C")
      .dblpWork("d2", 2001, "A", "B")
      .work("d3", 2002, "A", "B")
      .work("e1", 2006, "A", "B")
      .dblpWork("e2", 2006, "A", "B")
      .sameWork("d1", "d2")
      .sameWork("e1", "e2")
    val (h, rr) = writeFixture(f, "case4")
    val d3 = f.workId("d3")
    rewriteLines(partFile(h, "pair-candidates")) { lines =>
      val dup = lines.filter(l => readRecord[CoauthorPairCandidate](l).workId == d3)
      assertEquals(dup.size, 1)
      lines ++ dup
    }
    val r = jobs13(h, rr)
    val (a, b, c) = (f.node("A"), f.node("B"), f.node("C"))
    // edges W1: A-B weight 2 (d1/d2 once + d3 once; NOT 3, NOT 4), A-C 1, B-C 1
    val e1 = edgeTable(r, W1)
    assertEquals(
      e1.view.mapValues(_._1).toMap,
      Map(pairKey(a, b) -> 2L, pairKey(a, c) -> 1L, pairKey(b, c) -> 1L)
    )
    assertEquals(e1(pairKey(a, b))._2, 2001)
    assertEquals(e1(pairKey(a, b))._3, 2002)
    val abSupport =
      supportIn(r, W1).filter(s => pairKey(s.researcherA, s.researcherB) == pairKey(a, b))
    assertEquals(abSupport.size, 2)
    assertEquals(abSupport.map(_.workId).toSet.size, 2)
    assert(!abSupport.exists(_.workId == f.workId("d2")), abSupport)
    // edges W2: A-B weight 1, one support row from ONE of e1/e2
    val e2 = edgeTable(r, W2)
    assertEquals(e2.view.mapValues(_._1).toMap, Map(pairKey(a, b) -> 1L))
    val w2Support = supportIn(r, W2)
    assertEquals(w2Support.size, 1)
    assert(Set(f.workId("e1"), f.workId("e2")).contains(w2Support.head.workId))
    //   W1  researcher | P | C | T | A   | M | W
    //       A          | 2 | 2 | 3 | 1.5 | 2 | 3
    //       B          | 2 | 2 | 3 | 1.5 | 2 | 3
    //       C          | 1 | 2 | 2 | 2.0 | 2 | 2
    //   W2  A, B       | 1 | 1 | 1 | 1.0 | 1 | 1
    assertStats(
      statTable(r, W1),
      Map(
        a -> Stat(2, 2, 3, 1.5, 2, 3),
        b -> Stat(2, 2, 3, 1.5, 2, 3),
        c -> Stat(1, 2, 2, 2.0, 2, 2)
      ),
      "W1"
    )
    assertStats(
      statTable(r, W2),
      Map(a -> Stat(1, 1, 1, 1.0, 1, 1), b -> Stat(1, 1, 1, 1.0, 1, 1)),
      "W2"
    )
    assertEquals(dropped(r, CG, "POLICY/DUPLICATE_PAIR_CANDIDATE"), 1L)
    assertEquals(r.ledger.counterValue(CT, "worksMergedAway"), 2L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  // ---- case 5 ---------------------------------------------------------------------------------

  test("P6-07 case 5: a work ID present in several sources of the all-source stream is one work") {
    // m1 (2001, Crossref, SELECTED): A, B
    //   all-source copies with the SAME work ID: DBLP (A, B, C) and OpenAlex (A, D)
    // m2 (2002): B, E
    val f = InputFixture()
      .work("m1", 2001, "A", "B")
      .otherSourceCopy("m1", "A", "B", "C")
      .work("m2", 2002, "B", "E")
    val (h, rr) = writeFixture(f, "case5")
    val m1 = f.workId("m1")
    rewriteLines(partFile(h, "works")) { lines =>
      val selected = lines
        .map(readRecord[WorkRecord])
        .find(w => w.workId == m1 && w.source == SourceType.CROSSREF)
        .get
      val openalex = selected.copy(
        source = SourceType.OPENALEX,
        sourceRecordId = "W4400000077",
        authors = selected.authors.map(m =>
          if (m.ordinal == 1) m.copy(rawName = "Person D", normalizedName = "person d") else m
        ),
        provenance = selected.provenance
          .copy(sourceDataset = SourceType.OPENALEX, sourceRecordId = "W4400000077")
      )
      lines :+ InputFixture.json(openalex)
    }
    assertEquals(
      readLines(partFile(h, "works")).map(readRecord[WorkRecord]).count(_.workId == m1),
      3
    )

    val r = jobs13(h, rr)
    val (a, b, e) = (f.node("A"), f.node("B"), f.node("E"))
    val works = r.tables.works.collect().toVector
    // one work per work ID: m1 once (the selected Crossref record, 2 authors), m2 once
    assertEquals(works.map(_.workId).sorted, Vector(m1, f.workId("m2")).sorted)
    val w = works.find(_.workId == m1).get
    assertEquals((w.source, w.authors.size), (SourceType.CROSSREF, 2))
    // C and D (only on the non-selected copies) are never nodes
    assertEquals(statusesOf(r).keySet, Set(a, b, e))
    //   W1  researcher | P | C | T | A   | M | W     (T of A would be 2 or 3 if m1 were taken from a copy)
    //       A          | 1 | 1 | 1 | 1.0 | 1 | 1
    //       B          | 2 | 2 | 2 | 1.0 | 1 | 2
    //       E          | 1 | 1 | 1 | 1.0 | 1 | 1
    assertStats(
      statTable(r, W1),
      Map(
        a -> Stat(1, 1, 1, 1.0, 1, 1),
        b -> Stat(2, 2, 2, 1.0, 1, 2),
        e -> Stat(1, 1, 1, 1.0, 1, 1)
      ),
      "W1"
    )
    assertEquals(r.ledger.counterValue(CT, "workIdsInSeveralSourceRecords"), 1L)
    assertEquals(r.ledger.counterValue(CT, "allSourceWorkRecordsRead"), 4L)
    assertEquals(dropped(r, CT, "INTEGRITY/DUPLICATE_SELECTED_WORK_ID"), 0L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }

  test(
    "P6-07 case 5b: a selected work missing from the all-source stream is an invariant failure"
  ) {
    val f = InputFixture().work("m3", 2001, "A", "B").work("m4", 2002, "A", "C")
    val (h, rr) = writeFixture(f, "case5b")
    val m3 = f.workId("m3")
    rewriteLines(partFile(h, "works"))(_.filterNot(l => readRecord[WorkRecord](l).workId == m3))
    val r = jobs13(h, rr)
    val name = "selected work present in all-source works (workId, source, sourceRecordId)"
    val failure = failures(r).find(_.invariant == name)
    assert(failure.isDefined, s"expected an invariant failure '$name'; got ${failures(r)}")
    assertEquals(failure.get.count, 1L)
    assert(failure.get.sampleKeys.exists(_.contains(m3)), failure)
  }

  // ---- resolver member key normalization ------------------------------------------------------

  test("P6-07 extra: resolver member keys whose record ID needs normalization stay LINKED") {
    // OpenAlex records with an upper-case HTTP URL prefix, and with a tab/newline/space padding.
    val f = InputFixture()
      .openalexWork("o1", 2001, "HTTP://OPENALEX.ORG/W4400000101", "A", "B")
      .openalexWork("o2", 2002, "\thttps://openalex.org/W4400000102 \n", "A", "C")
      .work("o3", 2003, "A", "D")
    assertEquals(f.workId("o1"), "openalex:W4400000101")
    assertEquals(f.workId("o2"), "openalex:W4400000102")
    val (h, rr) = writeFixture(f, "normalize")
    val r = jobs13(h, rr)
    val a = f.node("A")
    // A is ONE LINKED node over the three records; nothing fell back to UNLINKED
    assertEquals(statusesOf(r).get(a), Some(ResearcherResolutionStatus.LINKED))
    assertEquals(statusesOf(r).values.toSet, Set(ResearcherResolutionStatus.LINKED))
    //   W1  A | P 3 | C 3 | T 3 | A 1.0 | M 1 | W 3
    assertEquals(statTable(r, W1)(a), Stat(3, 3, 3, 1.0, 1, 3))
    assertEquals(r.ledger.counterValue(CT, "positionsWithoutResolverKey"), 0L)
    assertEquals(dropped(r, CT, "INTEGRITY/LINK_SOURCE_REF_MISMATCH"), 0L)
    assertEquals(failures(r), Vector.empty[InvariantFailure])
  }
}
