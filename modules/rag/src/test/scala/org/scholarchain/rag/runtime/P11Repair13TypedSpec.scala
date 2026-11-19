package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures

/** P11-REPAIR-13, the typed API of the fix: `MergeUncertainty` (`rag-evidence-fact-v4`), the status
  * factor (`rag-identity-resolution/3`), the rendering (`rag-claim-render/4`) and the citation rule
  * (`rag-claim-verifier/6`). The behaviour through the workflow is `P11Repair13Spec`.
  */
class P11Repair13TypedSpec extends FunSuite {

  import AssertionKind.*
  import VerificationStatus.*

  private val bryant = "orcid:0000-0001-5024-6613"
  private def rd(n: Int) = f"rd-v1:$n%032x"
  private val rejected = Vector(rd(10), rd(11))

  private def line(rid: String): String =
    RuntimeFixtures
      .lines("researcher-resolution")
      .find(l => ujson.read(l)("researcherId").str == rid)
      .get

  private def asV2(l: String, ids: Option[Vector[String]]): String = {
    val j = ujson.read(l)
    j("provenance")("schemaVersion") = "researcher-resolution-v2"
    j("rejectedPairDecisionIds") =
      ids.fold[ujson.Value](ujson.Null)(v => ujson.Arr.from(v.map(ujson.Str(_))))
    ujson.write(j)
  }

  private def record(l: String): ResearcherResolution =
    Contracts.read[ResearcherResolution](l).fold(vs => fail(vs.mkString("; ")), identity)

  private val flag = MergeUncertainty(
    true,
    Vector(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR),
    rejected,
    2
  )

  // ---- MergeUncertainty --------------------------------------------------------------------------

  test("MergeUncertainty reads the v1 and v2 researcher-resolution records") {
    // v1 LINKED: not assessed (today's behaviour)
    assertEquals(MergeUncertainty.of(record(line(bryant))), MergeUncertainty.NotAssessed)
    // v2 LINKED assessed and certain
    val certain = MergeUncertainty.of(record(asV2(line(bryant), Some(Vector.empty))))
    assertEquals(certain, MergeUncertainty(true, Vector.empty, Vector.empty, 0))
    assert(!certain.flagged)
    // v2 flagged merge: the reason and the rejected decisions, ascending
    val flagged =
      MergeUncertainty.of(record(asV2(line(bryant), Some(Vector(rd(11), rd(10))).map(_.sorted))))
    assertEquals(flagged, flag)
    assert(flagged.flagged)
    // a node that is not LINKED is never a merge
    val unresolved = RuntimeFixtures
      .lines("researcher-resolution")
      .find(l => ujson.read(l)("status").str == "UNRESOLVED")
      .get
    assertEquals(MergeUncertainty.of(record(unresolved)), MergeUncertainty.NotAssessed)
    assertEquals(MergeUncertainty.of(None), MergeUncertainty.NotAssessed)
    // the list is bounded and the count states the rest
    val many = (1 to 12).map(rd).toVector
    val cut = MergeUncertainty.of(record(asV2(line(bryant), Some(many))))
    assertEquals(cut.rejectedPairDecisionIds, many.take(MergeUncertainty.MaxDecisionIds))
    assertEquals(cut.rejectedPairDecisionCount, 12)
    assert(MergeUncertainty.describe(cut).endsWith(" and 2 more"), MergeUncertainty.describe(cut))
    assertEquals(
      MergeUncertainty.describe(flag),
      s"CLUSTER_CONTAINS_REJECTED_PAIR: rejected decisions ${rd(10)}, ${rd(11)}"
    )
    assertEquals(MergeUncertainty.describe(MergeUncertainty.NotAssessed), "")
  }

  test("the merge uncertainty is in every fact's JSON, and a v3 fact text still reads") {
    val e = RankEntry(1, bryant, "Randal E. Bryant", 8.0, "LINKED", flag)
    val json = ScholarPickler.write(e)
    assert(json.contains("\"identityMergeUncertainty\""), json)
    assert(json.contains("CLUSTER_CONTAINS_REJECTED_PAIR") && rejected.forall(json.contains), json)
    assertEquals(ScholarPickler.read[RankEntry](json), e)
    // a fact written before v4 has no merge field: it reads as not assessed
    val v3 =
      """{"rank":1,"researcherId":"x","displayName":"x","value":1,"identityStatus":"LINKED"}"""
    assertEquals(
      ScholarPickler.read[RankEntry](v3).identityMergeUncertainty,
      MergeUncertainty.NotAssessed
    )
    assert(!RankEntry.resolved("LINKED", flag))
    assert(RankEntry.resolved("LINKED", MergeUncertainty.NotAssessed))
    assert(RankEntry.resolved("UNLINKED", MergeUncertainty(true, Vector.empty, Vector.empty, 0)))
    assert(!RankEntry.resolved("UNRESOLVED", MergeUncertainty.NotAssessed))
  }

  // ---- status factor -------------------------------------------------------------------------------

  private def idFact(
      status: String,
      merge: MergeUncertainty,
      decision: String = "CANDIDATE",
      score: Double = 1.0,
      id: String = Fixtures.researcherId("Alice Moreau")
  ) = IdentityFact(
    "Alice Moreau",
    id,
    "Alice Moreau",
    "alice moreau",
    decision,
    "EXACT",
    score,
    status,
    "researcher-identity-policy/2",
    0.0,
    Vector.empty,
    2,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Fixtures.Run,
    merge
  )

  test(
    "status factor: a flagged merge scores like UNRESOLVED and CONFLICT (0.5); LINKED, UNLINKED and the other statuses are unchanged"
  ) {
    val na = MergeUncertainty.NotAssessed
    val certain = MergeUncertainty(true, Vector.empty, Vector.empty, 0)
    assertEquals(ResearcherResolver.confidence(idFact("LINKED", na)), 1.0)
    assertEquals(ResearcherResolver.confidence(idFact("LINKED", certain)), 1.0)
    assertEquals(ResearcherResolver.confidence(idFact("UNLINKED", na)), 0.9)
    assertEquals(ResearcherResolver.confidence(idFact("UNRESOLVED", na)), 0.5)
    assertEquals(ResearcherResolver.confidence(idFact("CONFLICT", na)), 0.5)
    assertEquals(ResearcherResolver.confidence(idFact("NO_RUN_SCOPED_RECORD", na)), 0.5)
    assertEquals(ResearcherResolver.confidence(idFact("LINKED", flag)), 0.5)
    assertEquals(ResearcherResolver.confidence(idFact("LINKED", flag, score = 0.6)), 0.3)
    assertEquals(ResearcherResolver.UncertainFactor, 0.5)
    assertEquals(RagVersions.IdentityPolicy, "rag-identity-resolution/3")
  }

  // ---- rendering and verification --------------------------------------------------------------------

  test(
    "rendering: a flagged candidate is marked, an assessed certain one is not, and a RESOLVED flagged identity has no form"
  ) {
    val a = Fixtures.researcherId("Alice Moreau")
    val as = Vector(ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Moreau")))
    assertEquals(
      ClaimRender.render(as, Vector(idFact("LINKED", flag))),
      Right(s"The name 'Alice Moreau' may refer to Alice Moreau ($a, identity unresolved).")
    )
    assertEquals(
      ClaimRender.render(
        as,
        Vector(idFact("LINKED", MergeUncertainty(true, Vector.empty, Vector.empty, 0)))
      ),
      Right(s"The name 'Alice Moreau' may refer to Alice Moreau ($a).")
    )
    assertEquals(
      ClaimRender.render(as, Vector(idFact("LINKED", MergeUncertainty.NotAssessed, "RESOLVED"))),
      Right(s"Alice Moreau is researcher $a (resolution LINKED).")
    )
    val r = ClaimRender.render(as, Vector(idFact("LINKED", flag, "RESOLVED")))
    assert(r.isLeft, r.toString)
    assert(r.left.exists(_.contains("flagged merge")), r.toString)
    assertEquals(ClaimRender.RuleVersion, "rag-claim-render/4")
  }

  private val a = Fixtures.researcherId("Alice Moreau")
  private val w = "2010-2029"
  private val metric = MetricFact(
    a,
    w,
    12,
    8,
    20,
    4.6153,
    9,
    Vector("dblp:conf/fixture/big"),
    11.0,
    Fixtures.componentId("x"),
    30,
    Some(Fixtures.communityId("x")),
    Some(0.25),
    Some("participation-coefficient/1"),
    Some(3),
    "collaboration-metrics/1",
    "researcher-metrics",
    s"${Fixtures.Run}#$w",
    Hashing.textHash("r"),
    Fixtures.Run
  )

  private def item(f: EvidenceFact) =
    EvidenceFact.item(f, Fixtures.Snapshot, Fixtures.Run).fold(vs => fail(vs.mkString), identity)

  private def bundle(items: Vector[EvidenceItem]) = EvidenceBundle(
    StableIds.bundleId("qry-test0013", items.map(_.evidenceId)).toOption.get,
    "qry-test0013",
    Vector(a),
    Some(TimeWindow(2010, 2029)),
    items,
    Vector.empty,
    Map.empty,
    Provenance(
      "evidence-bundle-v1",
      SourceType.DERIVED,
      Fixtures.Snapshot,
      "qry-test0013",
      "q",
      "r",
      Fixtures.Run
    )
  )

  private def ranking(merge: MergeUncertainty) = RankingFact(
    "DISTINCT_COAUTHOR_COUNT",
    w,
    Vector.empty,
    1,
    true,
    Vector(RankEntry(1, a, "Alice Moreau", 8.0, "LINKED", merge)),
    Fixtures.Run
  )

  private def rankedDraft(text: String, ids: Vector[String]) = ClaimDraft(
    text,
    ids,
    Vector(
      ClaimAssertion(
        CANDIDATE_COUNT,
        metric = Some("DISTINCT_COAUTHOR_COUNT"),
        window = Some(w),
        value = Some("1")
      ),
      ClaimAssertion(
        RANK,
        Some(a),
        metric = Some("DISTINCT_COAUTHOR_COUNT"),
        window = Some(w),
        value = Some("1")
      ),
      ClaimAssertion(
        METRIC,
        Some(a),
        metric = Some("DISTINCT_COAUTHOR_COUNT"),
        window = Some(w),
        value = Some("8")
      ),
      ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Moreau"))
    )
  )

  test("verification: a flagged ranking entry is VERIFIED only with its mark") {
    val ri = item(ranking(flag))
    val b = bundle(Vector(ri))
    val base =
      s"Ranked by distinct coauthors in $w over all 1 candidate researchers: 1. Alice Moreau ($a"
    val marked = ClaimVerifier
      .verify(b, Vector(rankedDraft(s"$base, identity unresolved) (8).", Vector(ri.evidenceId))))
      .head
    assertEquals(marked.status, VERIFIED, marked.reasons.toString)
    val unmarked =
      ClaimVerifier.verify(b, Vector(rankedDraft(s"$base) (8).", Vector(ri.evidenceId)))).head
    assertEquals(unmarked.status, UNSUPPORTED, unmarked.reasons.toString)
    // the same entry assessed and certain: unmarked, as before
    val ci = item(ranking(MergeUncertainty(true, Vector.empty, Vector.empty, 0)))
    val certain = ClaimVerifier
      .verify(bundle(Vector(ci)), Vector(rankedDraft(s"$base) (8).", Vector(ci.evidenceId))))
      .head
    assertEquals(certain.status, VERIFIED, certain.reasons.toString)
    assertEquals(RagVersions.Verifier, "rag-claim-verifier/6")
  }

  test(
    "citation rule: a claim that writes a researcher the bundle states as a flagged merge cites a fact that states it as unresolved, not only one that states LINKED"
  ) {
    val mi = item(metric)
    val ii = item(idFact("LINKED", MergeUncertainty.NotAssessed, "RESOLVED"))
    val ri = item(ranking(flag))
    val b = bundle(Vector(mi, ii, ri))
    val as = Vector(
      ClaimAssertion(IDENTITY, researcherId = Some(a), value = Some("Alice Moreau")),
      ClaimAssertion(
        METRIC,
        researcherId = Some(a),
        metric = Some("DISTINCT_COAUTHOR_COUNT"),
        window = Some(w),
        value = Some("8")
      )
    )
    // cites the metric and an identity fact that states LINKED without the flag
    val plain =
      ClaimVerifier
        .verify(
          b,
          Vector(
            ClaimDraft(
              s"In $w, Alice Moreau has 8 distinct coauthors [researcher IDs: Alice Moreau ($a)].",
              Vector(mi.evidenceId, ii.evidenceId),
              as
            )
          )
        )
        .head
    assert(!plain.kept, plain.toString)
    assert(
      plain.reasons.exists(_.contains("cites no fact that states it as unresolved")),
      plain.reasons.toString
    )
    // citing the fact that states the flag makes the mark admissible
    val cited =
      ClaimVerifier
        .verify(
          b,
          Vector(
            ClaimDraft(
              s"In $w, Alice Moreau has 8 distinct coauthors [researcher IDs: Alice Moreau ($a, identity unresolved)].",
              Vector(mi.evidenceId, ri.evidenceId),
              as
            )
          )
        )
        .head
    assert(cited.kept, cited.toString)
  }

  // ---- versions --------------------------------------------------------------------------------------

  test("P11 repair 13 versions") {
    assertEquals(RagVersions.Workflow, "rag-workflow/11")
    assertEquals(RagVersions.EvidenceFactSchema, "rag-evidence-fact-v4")
    assertEquals(RagVersions.SynthesisInputSchema, "rag-synthesis-input-v4")
    assertEquals(RagVersions.Ranking, "rag-ranking/3")
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8") // P14-WO-04 (v7 frozen)
    assert(RagVersions.frozenSchemas.contains("rag-evidence-fact-v3"))
    assert(RagVersions.frozenSchemas.contains("rag-synthesis-input-v3"))
    // unchanged
    assertEquals(RagVersions.EvidenceRule, "rag-evidence-builder/2")
    assertEquals(RagVersions.GraphTemplateSet, "rag-graph-templates/2")
    assertEquals(RagVersions.Coverage, "rag-question-coverage/9")
  }
}
