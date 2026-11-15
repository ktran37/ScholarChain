package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.llm.*

/** Phase 9 repair 03 (rag-engineer): the claim text is bound to what its verified assertions say,
  * not to the words they license (P9-F18), and value-state phrases come from the cited fact's
  * state, never from the assertion kind (P9-F19).
  *
  * Written before the fix against the public API (the workflow over the vendored Phase 7 sample
  * with a hostile synthesis model, and `ClaimVerifier.verify` over a synthetic bundle), so each
  * DEFECT case failed before the repair (the claim was VERIFIED) and passes after it. After the fix
  * each hostile claim is rejected for the structural reason: its text is not the canonical
  * rendering of its own assertions (`rag-claim-render/1`), checked through the reason the verifier
  * records, not through a banned word.
  *
  * The six P9-F18 and two P9-F19 cases are the ones of test-engineer's repair 02 report
  * (`P9Repair02ClaimTextSpec` R02-1, R02-2), rebuilt here from each synthesis input.
  */
class Repair03Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  import AssertionKind.*

  private val RenderRule = ClaimRender.RuleVersion

  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val brayton = "orcid:0000-0002-3861-1718"
  private val pathQuestion =
    "How are Randal E. Bryant and Sanjit A. Seshia connected between 1996 and 2009?"
  private val rankingQuestion = "Who has the most distinct coauthors between 2010 and 2029?"
  private val coauthorQuestion = "Who are the coauthors of R.K. Brayton between 1996 and 2009?"
  private val bridgeQuestion = "Is S.P. Khatri a broker between communities between 1996 and 2009?"

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def show(v: Double): String = LocalSynthesizer.show(v)

  /** The researcher-ID key of a statement (rag-claim-render/2). */
  private def key(names: (String, String)*): String =
    names.map((n, id) => s"$n ($id)").mkString(" [researcher IDs: ", ", ", "]")

  private def who(rid: String, n: String) =
    ClaimAssertion(IDENTITY, researcherId = Some(rid), value = Some(n))

  private def metric(rid: String, m: String, w: String, v: String) =
    ClaimAssertion(METRIC, Some(rid), metric = Some(m), window = Some(w), value = Some(v))

  /** The verified hostile claim: the local model's claims plus one built from the input. */
  private def hostile(question: String)(
      build: (SynthesisInput, Vector[ClaimDraft]) => ClaimDraft
  ): (RagOutcome, VerifiedClaim) = {
    var built: Option[ClaimDraft] = None
    val model = ScriptedModel.synthesis { r =>
      val in = Contracts.parse[SynthesisInput](r.inputJson).toOption.get
      val good =
        Contracts.parse[SynthesisOutput](ScriptedModel.Local(r).toOption.get).toOption.get.claims
      val extra = build(in, good)
      built = Some(extra)
      Right(ScholarPickler.write(SynthesisOutput(good :+ extra)))
    }
    val o = sample().ask(question, model)
    assert(!o.abstained, o.abstentionReason.toString)
    val v = o.claims.last
    assertEquals(v.draft, built.get)
    (o, v)
  }

  private def ranking(in: SynthesisInput): (String, RankingFact) =
    in.graphEvidence.collectFirst { case EvidenceView(id, _, f: RankingFact) => (id, f) }.get

  private def twoValues(r: RankingFact): (RankEntry, RankEntry) = {
    val a = r.entries.head
    (a, r.entries.find(_.value != a.value).get)
  }

  private def identities(in: SynthesisInput): Map[String, (String, IdentityFact)] =
    in.graphEvidence.collect { case EvidenceView(id, _, f: IdentityFact) =>
      f.researcherId -> (id, f)
    }.toMap

  /** Not kept, and rejected because its text is not the canonical rendering of its assertions. */
  private def rejectedByRendering(name: String, o: RagOutcome, v: VerifiedClaim): Unit = {
    assert(!v.kept, s"$name: ${v.status} '${v.draft.text}'")
    assertEquals(v.status, VerificationStatus.UNSUPPORTED, s"$name: ${v.reasons}")
    assert(v.reasons.exists(_.contains(RenderRule)), s"$name: ${v.reasons}")
    assert(!o.response.answer.summary.contains(v.draft.text), name)
    // every claim the local rules wrote is still VERIFIED
    o.claims.dropRight(1).filter(_.draft.assertions.exists(_.kind != DESCRIPTION)).foreach { c =>
      assertEquals(
        c.status,
        VerificationStatus.VERIFIED,
        s"$name local: ${c.draft.text} ${c.reasons}"
      )
    }
  }

  // ---- P9-F18 (HIGH): licensed spans recombined into a false sentence ---------------------------

  test("P9-F18 (1): the local ranking claim with two names exchanged is not VERIFIED") {
    val (o, v) = hostile(rankingQuestion) { (in, good) =>
      val (id, r) = ranking(in)
      val (a, b) = twoValues(r)
      val local = good.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
      val swapped = local.text
        .replace(a.displayName, "\u0000")
        .replace(b.displayName, a.displayName)
        .replace("\u0000", b.displayName)
      assertNotEquals(swapped, local.text)
      local.copy(text = swapped)
    }
    rejectedByRendering("ranking names swapped", o, v)
  }

  test("P9-F18 (2, 3): a metric value attached to the other researcher is not VERIFIED") {
    val (o2, v2) = hostile(rankingQuestion) { (in, _) =>
      val (id, r) = ranking(in)
      val (a, b) = twoValues(r)
      ClaimDraft(
        s"In ${r.window}, ${b.displayName} has ${show(a.value)} distinct coauthors and ${a.displayName} has ${show(b.value)} distinct coauthors.",
        Vector(id),
        Vector(
          who(a.researcherId, a.displayName),
          who(b.researcherId, b.displayName),
          metric(a.researcherId, r.metric, r.window, show(a.value)),
          metric(b.researcherId, r.metric, r.window, show(b.value))
        )
      )
    }
    rejectedByRendering("values swapped", o2, v2)
    val (o3, v3) = hostile(rankingQuestion) { (in, _) =>
      val (id, r) = ranking(in)
      val (a, b) = twoValues(r)
      ClaimDraft(
        s"In ${r.window}, ${b.displayName} has ${show(a.value)} distinct coauthors.",
        Vector(id),
        Vector(
          who(b.researcherId, b.displayName),
          metric(a.researcherId, r.metric, r.window, show(a.value))
        )
      )
    }
    rejectedByRendering("value on the wrong researcher", o3, v3)
  }

  test(
    "P9-F18 control: the same assertions, each name bound to its own value, in canonical text are VERIFIED (a live model chooses and orders assertions)"
  ) {
    val (_, v) = hostile(rankingQuestion) { (in, _) =>
      val (id, r) = ranking(in)
      val (a, b) = twoValues(r)
      ClaimDraft(
        s"In ${r.window}, ${a.displayName} has ${show(a.value)} distinct coauthors${key(a.displayName -> a.researcherId)}. In ${r.window}, ${b.displayName} has ${show(b.value)} distinct coauthors${key(b.displayName -> b.researcherId)}.",
        Vector(id),
        Vector(
          who(a.researcherId, a.displayName),
          metric(a.researcherId, r.metric, r.window, show(a.value)),
          who(b.researcherId, b.displayName),
          metric(b.researcherId, r.metric, r.window, show(b.value))
        )
      )
    }
    assertEquals(v.status, VerificationStatus.VERIFIED, v.reasons.toString)
  }

  test("P9-F18 (4): a coauthorship moved onto two of the researcher's coauthors is not VERIFIED") {
    val (o, v) = hostile(coauthorQuestion) { (in, _) =>
      val edges = in.graphEvidence.collect {
        case EvidenceView(id, _, f: CoauthorEdgeFact) if f.researcherId == brayton => (id, f)
      }
      val (x, y) = (edges(0), edges(1))
      val f = x._2
      ClaimDraft(
        s"In ${f.window}, ${f.coauthorName} coauthored ${f.jointPublicationCount} publications with ${y._2.coauthorName} (${f.firstYear}-${f.lastYear}).",
        Vector(x._1, y._1),
        Vector(
          who(f.coauthorId, f.coauthorName),
          who(y._2.coauthorId, y._2.coauthorName),
          ClaimAssertion(
            COAUTHOR,
            Some(f.researcherId),
            Some(f.coauthorId),
            window = Some(f.window),
            value = Some(f.jointPublicationCount.toString),
            yearRange = Some(s"${f.firstYear}-${f.lastYear}")
          )
        )
      )
    }
    rejectedByRendering("coauthorship moved", o, v)
  }

  test("P9-F18 (5): one researcher's name given another researcher's ID is not VERIFIED") {
    val (o, v) = hostile(pathQuestion) { (in, _) =>
      val ids = identities(in)
      val (b, s) = (ids(bryant), ids(seshia))
      ClaimDraft(
        s"${b._2.displayName} is researcher ${s._2.researcherId} (resolution ${s._2.resolutionStatus}).",
        Vector(b._1, s._1),
        Vector(who(bryant, b._2.displayName), who(seshia, s._2.displayName))
      )
    }
    rejectedByRendering("identity swapped", o, v)
  }

  test("P9-F18 (6): two resolved researchers stated as one name ('may refer to') is not VERIFIED") {
    val (o, v) = hostile(pathQuestion) { (in, _) =>
      val ids = identities(in)
      val (b, s) = (ids(bryant), ids(seshia))
      ClaimDraft(
        s"The name ${b._2.displayName} may refer to ${s._2.displayName}.",
        Vector(b._1, s._1),
        Vector(who(bryant, b._2.displayName), who(seshia, s._2.displayName))
      )
    }
    rejectedByRendering("may refer to", o, v)
  }

  // ---- P9-F19 (MEDIUM): value-state phrases come from the cited fact ------------------------------

  test(
    "P9-F19 (1): 'no sampled betweenness' for a researcher whose value is stored is not VERIFIED"
  ) {
    val (o, v) = hostile(bridgeQuestion) { (in, good) =>
      val (id, f) = in.graphEvidence.collectFirst {
        case EvidenceView(id, _, f: BridgeFact) if f.sampledBetweenness.isDefined => (id, f)
      }.get
      val local =
        good.find(d => d.evidenceIds.contains(id) && d.text.contains("sampled betweenness")).get
      val sb = s"sampled betweenness ${show(f.sampledBetweenness.get)}"
      assert(local.text.contains(sb), local.text)
      local.copy(
        text = local.text.replace(sb, "no sampled betweenness"),
        assertions = local.assertions.filterNot(_.metric.contains("sampledBetweenness"))
      )
    }
    rejectedByRendering("no sampled betweenness", o, v)
  }

  test("P9-F19 (2): '(the ranking is incomplete)' for a complete ranking is not VERIFIED") {
    val (o, v) = hostile(rankingQuestion) { (in, good) =>
      val (id, r) = ranking(in)
      assert(r.complete)
      val local = good.find(d => d.evidenceIds.contains(id) && d.text.startsWith("Ranked by")).get
      val all = s"over all ${r.candidateCount} candidate researchers"
      assert(local.text.contains(all), local.text)
      local.copy(text =
        local.text.replace(
          all,
          s"over ${r.candidateCount} candidate researchers (the ranking is incomplete)"
        )
      )
    }
    rejectedByRendering("ranking is incomplete", o, v)
  }

  // ---- synthetic bundle: value-state phrases in both directions ----------------------------------

  private val a = Fixtures.researcherId("Alice Moreau")
  private val b = Fixtures.researcherId("Bao Tran")
  private val c = Fixtures.researcherId("Chen Wei")
  private val w = "2010-2029"

  private def item(f: EvidenceFact) =
    EvidenceFact.item(f, Fixtures.Snapshot, Fixtures.Run).fold(vs => fail(vs.mkString), identity)

  private def bridge(pc: Option[Double], sb: Option[Double]) = BridgeFact(
    a,
    w,
    Fixtures.communityId("x"),
    "label-propagation/1",
    5,
    2,
    1,
    pc,
    sb,
    sb.map(_ => "sampled-brandes/1"),
    "bridge-measures/1",
    "bridges",
    s"${Fixtures.Run}#$w",
    Hashing.textHash("b"),
    Fixtures.Run
  )

  private def rankingFact(complete: Boolean) = RankingFact(
    "DISTINCT_COAUTHOR_COUNT",
    w,
    Vector.empty,
    3,
    complete,
    Vector(
      RankEntry(1, a, "Alice Moreau", 8.0, "LINKED"),
      RankEntry(2, b, "Bao Tran", 7.0, "LINKED")
    ),
    Fixtures.Run
  )

  private val neighbours = NeighborCommunitiesFact(
    a,
    w,
    Some(Fixtures.communityId("own")),
    Vector(
      NeighborCommunity(Fixtures.communityId("n1"), 3),
      NeighborCommunity(Fixtures.communityId("n2"), 1)
    ),
    4,
    0,
    true,
    true,
    Fixtures.Run
  )

  private val path = PathFact(
    a,
    b,
    w,
    6,
    "FOUND",
    Some(2),
    Vector(
      HopRef("coedge-v1:" + "1" * 32, a, c, "Chen Wei", 3, 2019, 2021, Vector("dblp:p1"), "LINKED"),
      HopRef("coedge-v1:" + "2" * 32, c, b, "Bao Tran", 2, 2020, 2022, Vector("dblp:p2"), "LINKED")
    ),
    "graph-search",
    None,
    Fixtures.Run
  )

  private def identityFact(rid: String, n: String) = IdentityFact(
    n,
    rid,
    n,
    n.toLowerCase,
    "RESOLVED",
    "EXACT",
    1.0,
    "LINKED",
    "researcher-identity-policy/2",
    0.0,
    Vector.empty,
    3,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Fixtures.Run
  )

  /** Verifies `d` citing `facts` plus the identity facts of Alice Moreau and Bao Tran. */
  private def verifyOne(facts: Vector[EvidenceFact], d: ClaimDraft): VerifiedClaim = {
    val items =
      (facts ++ Vector(identityFact(a, "Alice Moreau"), identityFact(b, "Bao Tran"))).map(item)
    val bundle = EvidenceBundle(
      StableIds.bundleId("qry-repair03", items.map(_.evidenceId)).toOption.get,
      "qry-repair03",
      Vector(a, b, c),
      Some(TimeWindow(2010, 2029)),
      items,
      Vector.empty,
      Map.empty,
      Provenance(
        "evidence-bundle-v1",
        SourceType.DERIVED,
        Fixtures.Snapshot,
        "qry-repair03",
        "q",
        "r",
        Fixtures.Run
      )
    )
    ClaimVerifier
      .verify(bundle, Vector(d.copy(evidenceIds = items.map(_.evidenceId))))
      .head
  }

  private def bridgeAssertions(pc: Option[String], sb: Option[String]) =
    Vector(who(a, "Alice Moreau")) ++ Vector(
      "degree" -> Some("5"),
      "crossCommunityDegree" -> Some("2"),
      "otherCommunitiesTouched" -> Some("1"),
      "participationCoefficient" -> pc,
      "sampledBetweenness" -> sb
    ).collect { case (m, Some(v)) =>
      ClaimAssertion(BRIDGE, Some(a), metric = Some(m), window = Some(w), value = Some(v))
    }

  private def bridgeText(pc: String, sb: String) =
    s"In $w, Alice Moreau has direct degree 5 (collaboration breadth) and cross-community degree 2 touching 1 other communities; bridge importance: $pc, $sb${key("Alice Moreau" -> a)}."

  test(
    "P9-F19: 'no participation coefficient' and 'no sampled betweenness' verify only when the cited bridge fact stores no such value"
  ) {
    def run(f: BridgeFact, pc: Option[String], sb: Option[String], text: String) =
      verifyOne(Vector(f), ClaimDraft(text, Vector.empty, bridgeAssertions(pc, sb)))
    val stored = bridge(Some(0.5), Some(12.0))
    val none = bridge(None, None)
    // the fact states the value: the "no ..." phrase is not VERIFIED, the value is
    val lies = Vector(
      run(
        stored,
        None,
        Some("12"),
        bridgeText("no participation coefficient", "sampled betweenness 12")
      ),
      run(
        stored,
        Some("0.5"),
        None,
        bridgeText("participation coefficient 0.5", "no sampled betweenness")
      ),
      run(stored, None, None, bridgeText("no participation coefficient", "no sampled betweenness"))
    )
    lies.foreach { v =>
      assert(!v.kept, s"${v.status}: ${v.draft.text}")
      assert(v.reasons.exists(_.contains(RenderRule)), v.reasons.toString)
    }
    assertEquals(
      run(
        stored,
        Some("0.5"),
        Some("12"),
        bridgeText("participation coefficient 0.5", "sampled betweenness 12")
      ).status,
      VerificationStatus.VERIFIED
    )
    // the fact stores no value: the "no ..." phrase is VERIFIED
    val ok =
      run(none, None, None, bridgeText("no participation coefficient", "no sampled betweenness"))
    assertEquals(ok.status, VerificationStatus.VERIFIED, ok.reasons.toString)
  }

  private def rankingAssertions = Vector(
    ClaimAssertion(
      CANDIDATE_COUNT,
      metric = Some("DISTINCT_COAUTHOR_COUNT"),
      window = Some(w),
      value = Some("3")
    )
  ) ++ Vector((a, "1", "8", "Alice Moreau"), (b, "2", "7", "Bao Tran")).flatMap { (r, k, v, n) =>
    Vector(
      ClaimAssertion(
        RANK,
        Some(r),
        metric = Some("DISTINCT_COAUTHOR_COUNT"),
        window = Some(w),
        value = Some(k)
      ),
      metric(r, "DISTINCT_COAUTHOR_COUNT", w, v),
      who(r, n)
    )
  }

  test(
    "P9-F19: 'over all N candidate researchers' and '(the ranking is incomplete)' follow the cited ranking's complete flag"
  ) {
    val all =
      s"Ranked by distinct coauthors in $w over all 3 candidate researchers: 1. Alice Moreau ($a) (8); 2. Bao Tran ($b) (7)."
    val partial =
      s"Ranked by distinct coauthors in $w over 3 candidate researchers (the ranking is incomplete): 1. Alice Moreau ($a) (8); 2. Bao Tran ($b) (7)."
    def run(complete: Boolean, t: String) =
      verifyOne(Vector(rankingFact(complete)), ClaimDraft(t, Vector.empty, rankingAssertions))
    assertEquals(
      run(true, all).status,
      VerificationStatus.VERIFIED,
      run(true, all).reasons.toString
    )
    assertEquals(run(false, partial).status, VerificationStatus.VERIFIED)
    Vector(run(true, partial), run(false, all)).foreach { v =>
      assert(!v.kept, s"${v.status}: ${v.draft.text}")
      assert(v.reasons.exists(_.contains(RenderRule)), v.reasons.toString)
    }
  }

  test(
    "P9-F18: 'are in these communities' must list every neighbouring community of the cited fact"
  ) {
    def nc(id: String, v: String) =
      ClaimAssertion(
        NEIGHBOR_COMMUNITY,
        Some(a),
        metric = Some(id),
        window = Some(w),
        value = Some(v)
      )
    val (n1, n2) = (Fixtures.communityId("n1"), Fixtures.communityId("n2"))
    val full = verifyOne(
      Vector(neighbours),
      ClaimDraft(
        s"In $w, the coauthors of Alice Moreau are in these communities: $n1 (3 coauthors), $n2 (1 coauthors)${key("Alice Moreau" -> a)}.",
        Vector.empty,
        Vector(who(a, "Alice Moreau"), nc(n1, "3"), nc(n2, "1"))
      )
    )
    assertEquals(full.status, VerificationStatus.VERIFIED, full.reasons.toString)
    val partial = verifyOne(
      Vector(neighbours),
      ClaimDraft(
        s"In $w, the coauthors of Alice Moreau are in these communities: $n1 (3 coauthors)${key("Alice Moreau" -> a)}.",
        Vector.empty,
        Vector(who(a, "Alice Moreau"), nc(n1, "3"))
      )
    )
    assert(!partial.kept, partial.toString)
    assert(partial.reasons.exists(_.contains(RenderRule)), partial.reasons.toString)
  }

  private def pathAssertions(hops: Vector[ClaimAssertion]) =
    Vector(
      who(a, "Alice Moreau"),
      who(b, "Bao Tran"),
      who(c, "Chen Wei"),
      ClaimAssertion(PATH_LENGTH, Some(a), Some(b), window = Some(w), value = Some("2"))
    ) ++ hops

  private def hop(x: String, y: String, v: String, yr: String) =
    ClaimAssertion(
      PATH_HOP,
      Some(x),
      Some(y),
      window = Some(w),
      value = Some(v),
      yearRange = Some(yr)
    )

  test(
    "P9-F18: a path claim states its hops in order from one end to the other; names follow their IDs"
  ) {
    val canonical =
      s"In $w, Alice Moreau and Bao Tran are connected by a coauthorship path of 2 hops: Alice Moreau to Chen Wei (3 joint publications, 2019-2021); Chen Wei to Bao Tran (2 joint publications, 2020-2022)${key("Alice Moreau" -> a, "Bao Tran" -> b, "Chen Wei" -> c)}."
    val hops = Vector(hop(a, c, "3", "2019-2021"), hop(c, b, "2", "2020-2022"))
    val ok = verifyOne(Vector(path), ClaimDraft(canonical, Vector.empty, pathAssertions(hops)))
    assertEquals(ok.status, VerificationStatus.VERIFIED, ok.reasons.toString)
    // the same hops in reverse order, and the two endpoint names exchanged in the text
    val reversed = verifyOne(
      Vector(path),
      ClaimDraft(
        s"In $w, Alice Moreau and Bao Tran are connected by a coauthorship path of 2 hops: Chen Wei to Bao Tran (2 joint publications, 2020-2022); Alice Moreau to Chen Wei (3 joint publications, 2019-2021)${key("Alice Moreau" -> a, "Bao Tran" -> b, "Chen Wei" -> c)}.",
        Vector.empty,
        pathAssertions(hops.reverse)
      )
    )
    val swapped = verifyOne(
      Vector(path),
      ClaimDraft(
        canonical
          .replace("Alice Moreau", "\u0000")
          .replace("Bao Tran", "Alice Moreau")
          .replace(
            "\u0000",
            "Bao Tran"
          ),
        Vector.empty,
        pathAssertions(hops)
      )
    )
    Vector(reversed, swapped).foreach { v =>
      assert(!v.kept, s"${v.status}: ${v.draft.text}")
      assert(v.reasons.exists(_.contains(RenderRule)), v.reasons.toString)
    }
  }

  test(
    "the comparison is exact after the documented normalization: whitespace runs collapse; case and words do not"
  ) {
    val facts = Vector(rankingFact(true))
    val t =
      s"Ranked by distinct coauthors in $w over all 3 candidate researchers: 1. Alice Moreau ($a) (8); 2. Bao Tran ($b) (7)."
    val spaced = verifyOne(
      facts,
      ClaimDraft(
        "  " + t.replace(": 1.", ":\n 1.").replace(" over", "   over"),
        Vector.empty,
        rankingAssertions
      )
    )
    assertEquals(spaced.status, VerificationStatus.VERIFIED, spaced.reasons.toString)
    Vector(
      t.replace("Ranked by", "ranked by"),
      t.replace(s"Alice Moreau ($a) (8)", s"Alice Moreau ($a) (8), the most"),
      t.stripSuffix(".")
    ).foreach { x =>
      val v = verifyOne(facts, ClaimDraft(x, Vector.empty, rankingAssertions))
      assert(!v.kept, s"${v.status}: $x")
      assert(v.reasons.exists(_.contains(RenderRule)), v.reasons.toString)
    }
  }

  // ---- every claim the local rules write is VERIFIED -----------------------------------------------

  private val localQuestions = Vector(
    pathQuestion,
    rankingQuestion,
    coauthorQuestion,
    bridgeQuestion,
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?",
    "Which collaboration community does R.K. Brayton belong to between 1996 and 2009?",
    "Which connected component is Randal E. Bryant in between 1996 and 2009, and how large is it?",
    "What is the largest team size of Yao-Wen Chang between 2010 and 2029, and which paper produced it?",
    "How did the collaboration breadth of Yao-Wen Chang change over time?",
    "Show the evidence that Randal E. Bryant worked with Sanjit A. Seshia between 1996 and 2009.",
    "Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009",
    "Who are the top 20 strongest bridges between collaboration communities between 1996 and 2009?",
    "Who are the top 20 researchers by number of distinct coauthors between 2010 and 2029?"
  )

  test(
    "every graph claim the local rules write is VERIFIED (local synthesis emits the canonical form)"
  ) {
    val kinds = scala.collection.mutable.Set.empty[AssertionKind]
    localQuestions.foreach { q =>
      val o = sample().ask(q)
      assert(!o.abstained, s"$q: ${o.abstentionReason}")
      o.claims.filter(_.draft.assertions.exists(_.kind != DESCRIPTION)).foreach { c =>
        kinds ++= c.draft.assertions.map(_.kind)
        assertEquals(c.status, VerificationStatus.VERIFIED, s"$q: ${c.draft.text} ${c.reasons}")
      }
    }
    val expected = AssertionKind.values.toSet -- Set(DESCRIPTION, NO_PATH, CORENESS)
    assert(expected.subsetOf(kinds.toSet), (expected -- kinds).toString)
  }

  // ---- added after the fix: the rendering API itself (rag-claim-render/1, /2 from repair 05) --------

  test(
    "local-synthesis-rules/4: each local graph claim's text is byte-equal to ClaimRender.canonical of its assertions and cited facts"
  ) {
    var n = 0
    localQuestions.foreach { q =>
      val o = sample().ask(q)
      val byId = o.bundle.get.graphEvidence.map(i => i.evidenceId -> i).toMap
      o.claims.filter(_.draft.assertions.exists(_.kind != DESCRIPTION)).foreach { c =>
        val facts = c.draft.evidenceIds.flatMap(byId.get).flatMap(EvidenceFact.decode)
        assertEquals(ClaimRender.canonical(c.draft.assertions, facts), Right(c.draft.text), q)
        n += 1
      }
    }
    assert(n > 50, n.toString)
  }

  test(
    "rag-claim-render/1: an identity statement's form follows the cited fact's decision; 'may refer to' renders only for an unresolved candidate"
  ) {
    val resolved = identityFact(a, "Alice Moreau")
    val ambiguous = resolved.copy(queryName = "A. Moreau", decision = "AMBIGUOUS")
    val as = Vector(who(a, "Alice Moreau"))
    assertEquals(
      ClaimRender.render(as, Vector(resolved)),
      Right(s"Alice Moreau is researcher $a (resolution LINKED).")
    )
    assertEquals(
      ClaimRender.render(as, Vector(ambiguous)),
      Right(s"The name 'A. Moreau' may refer to Alice Moreau ($a).")
    )
    // two IDENTITY assertions with no statement after them are two identity statements
    assertEquals(
      ClaimRender.render(
        Vector(who(a, "Alice Moreau"), who(b, "Bao Tran")),
        Vector(resolved, identityFact(b, "Bao Tran"))
      ),
      Right(
        s"Alice Moreau is researcher $a (resolution LINKED). Bao Tran is researcher $b (resolution LINKED)."
      )
    )
    // a name binds to the statement only when its researcher is one the statement writes
    assertEquals(
      ClaimRender.render(
        Vector(who(b, "Bao Tran"), metric(a, "DISTINCT_COAUTHOR_COUNT", w, "8")),
        Vector(identityFact(b, "Bao Tran"))
      ),
      Right(s"Bao Tran is researcher $b (resolution LINKED). In $w, $a has 8 distinct coauthors.")
    )
    // rag-claim-render/2: an unsafe display name is written as its researcher ID, a safe one is
    // keyed to its ID (P9-F09, P9-F26)
    assertEquals(
      ClaimRender.render(
        Vector(who(a, "Alice Moreau"), metric(a, "DISTINCT_COAUTHOR_COUNT", w, "8")),
        Vector.empty
      ),
      Right(s"In $w, Alice Moreau has 8 distinct coauthors${key("Alice Moreau" -> a)}.")
    )
    assertEquals(
      ClaimRender.render(
        Vector(who(a, "Alice 2 Moreau"), metric(a, "DISTINCT_COAUTHOR_COUNT", w, "8")),
        Vector.empty
      ),
      Right(s"In $w, $a has 8 distinct coauthors.")
    )
    assert(ClaimRender.render(Vector.empty, Vector.empty).isLeft)
    assert(ClaimRender.render(Vector(ClaimAssertion(DESCRIPTION)), Vector.empty).isLeft)
    assert(
      ClaimRender
        .render(
          Vector(ClaimAssertion(PATH_HOP, Some(a), Some(c), window = Some(w), value = Some("3"))),
          Vector(path)
        )
        .isLeft
    )
  }
}
