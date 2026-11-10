package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.cluster.*
import org.scholarchain.entityresolution.eval.*
import org.scholarchain.entityresolution.ids.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.resolve.*

/** Human decisions of 2026-11-06, part A: DOI handling (item 2) and RI-D2 script handling (item 3).
  */
class Round7DoiSpec extends munit.FunSuite {
  private val W = ResolutionTask.WORK
  private val P = "10.48550/arXiv.2101.00001" // preprint
  private val P2 = "10.48550/arXiv.2202.00002"
  private val Q = "10.1000/pub.one" // publisher
  private val Q2 = "10.1000/pub.two"
  private def doi(xs: String*) = IdentifierSet.parse(xs.map(IdentifierKind.DOI -> _))

  test("R4-6: one preprint DOI plus one publisher DOI is not self-inconsistent") {
    assertEquals(doi(P, Q).selfConflictKinds, Vector.empty[IdentifierKind])
  }

  test("two publisher DOIs, or two preprint DOIs, on one record are self-inconsistent") {
    assertEquals(doi(Q, Q2).selfConflictKinds, Vector(IdentifierKind.DOI))
    assertEquals(doi(P, P2).selfConflictKinds, Vector(IdentifierKind.DOI))
    assertEquals(doi(P, Q, Q2).selfConflictKinds, Vector(IdentifierKind.DOI))
  }

  test("pair level: preprint-only A, publisher-only B, both C") {
    val a = doi(P); val b = doi(Q); val c = doi(P, Q)
    def v(x: IdentifierSet, y: IdentifierSet) = IdRules.compare(W, x, y).verdict
    assertEquals(v(a, b), IdVerdict.NONE) // preprint vs publisher: no conflict
    assertEquals(v(c, a), IdVerdict.AGREE) // shared preprint DOI, no conflict on the other
    assertEquals(v(c, b), IdVerdict.AGREE) // shared publisher DOI, no conflict on the other
    assertEquals(v(a, c), IdVerdict.AGREE)
    assertEquals(v(b, c), IdVerdict.AGREE)
  }

  test(
    "pair level: two different publisher DOIs still CONFLICT; so do two different preprint DOIs"
  ) {
    assertEquals(IdRules.compare(W, doi(Q), doi(Q2)).verdict, IdVerdict.CONFLICT)
    assertEquals(IdRules.compare(W, doi(P), doi(P2)).verdict, IdVerdict.CONFLICT)
    assertEquals(IdRules.compare(W, doi(P, Q), doi(Q2)).verdict, IdVerdict.CONFLICT)
    assertEquals(IdRules.compare(W, doi(P, Q), doi(P, Q2)).verdict, IdVerdict.CONFLICT)
    assertEquals(IdRules.compare(W, doi(P, Q), doi(P2)).verdict, IdVerdict.CONFLICT)
    // a self-inconsistent record conflicts with everything on DOI
    assertEquals(IdRules.compare(W, doi(Q, Q2), doi(Q)).verdict, IdVerdict.CONFLICT)
  }

  test("the shared helper is the single definition used by pairs and clusters") {
    assertEquals(IdRules.doiSelfInconsistent(Set(P.toLowerCase, Q.toLowerCase)), false)
    assertEquals(IdRules.doiClash(Set(P.toLowerCase), Set(Q.toLowerCase)), false)
    assertEquals(IdRules.doiClash(Set(Q.toLowerCase), Set(Q2.toLowerCase)), true)
  }

  private def item(id: String, ids: IdentifierSet) = ClusterItem(id, ids)
  private def edge(a: String, b: String, score: Double) =
    AcceptedEdge(a, b, "rd-" + a + b, 1, score)

  test("chain level: preprint-only A, publisher B, both C merge in every edge order, no conflict") {
    val items = Vector(item("a", doi(P)), item("b", doi(Q)), item("c", doi(P, Q)))
    val edges = Vector(edge("a", "c", 0.9), edge("b", "c", 0.8), edge("a", "b", 0.7))
    for (es <- edges.permutations) {
      val r = Clusterer.build(items, es.toVector, 10)
      assertEquals(r.conflicts, Vector.empty[ChainConflict], es.toString)
      assertEquals(r.members.size, 1, es.toString)
    }
    // reversed item order too
    val r = Clusterer.build(items.reverse, edges.reverse, 10)
    assertEquals(r.members.size, 1)
  }

  test("chain level: a pair accepted pairwise is not later refused for the same DOI reason") {
    val a = doi(P); val c = doi(P, Q)
    assertEquals(IdRules.compare(W, a, c).verdict, IdVerdict.AGREE)
    val r = Clusterer.build(Vector(item("a", a), item("c", c)), Vector(edge("a", "c", 0.9)), 10)
    assertEquals(r.conflicts, Vector.empty[ChainConflict])
    assertEquals(r.clusterOf("a"), r.clusterOf("c"))
  }

  test("chain level: two publisher DOIs are still refused, in every edge order") {
    val items = Vector(item("a", doi(P, Q)), item("b", doi(Q2)), item("c", doi(P)))
    val edges = Vector(edge("a", "b", 0.9), edge("c", "b", 0.8), edge("a", "c", 0.7))
    for (es <- edges.permutations) {
      val r = Clusterer.build(items, es.toVector, 10)
      // a (P,Q) and b (Q2) can never share a cluster, whichever edge comes first
      assertNotEquals(r.clusterOf("a"), r.clusterOf("b"), es.toString)
      assert(r.conflicts.nonEmpty, es.toString)
    }
    val self = Clusterer.build(
      Vector(item("a", doi(Q, Q2)), item("b", doi(Q))),
      Vector(edge("a", "b", 0.9)),
      10
    )
    assertEquals(self.conflicts.map(_.reason), Vector("SELF_INCONSISTENT_IDENTIFIERS"))
  }

  test("evaluation: a CONFLICT outcome is never counted as a predicted NON_MATCH") {
    val preds = Vector(
      EvalPrediction("1", W, ResolutionPath.EXACT_IDENTIFIER, MatchOutcome.CONFLICT),
      EvalPrediction("2", W, ResolutionPath.EXACT_IDENTIFIER, MatchOutcome.CONFLICT),
      EvalPrediction("3", W, ResolutionPath.PROBABILISTIC, MatchOutcome.REJECTED)
    )
    val gold = Map("1" -> false, "2" -> true, "3" -> false)
    val c = Metrics.evaluate(preds, gold, W).overall.confusion
    assertEquals((c.tn, c.fn), (1, 0)) // only the REJECTED pair is a true negative
    assertEquals((c.conflictNonMatch, c.conflictMatch), (1, 1))
    assertEquals(Metrics.evaluate(preds, gold, W).falseNegativeCount, 0)
  }
}

class Round7ScriptSpec extends munit.FunSuite {
  import Fixtures.*

  private lazy val rpol = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
  private lazy val rp = Pipelines.researcher(rpol, ctx)
  private val O1 = "0000-0002-1825-0097"
  private def res(a: model.MentionView, b: model.MentionView) =
    rp.resolve(a, b).fold(v => fail(v.toString), identity)

  private val oa = SourceType.OPENALEX
  private val cyr = "В. В. Кравец" // V. V. Kravets (Cyrillic)
  private val grk = "Α. Κραβετς" // Greek

  test("RI-D2 still hard-rejects incompatible surnames within one script class") {
    val d = res(
      mention(name = "Alice Smith", workKey = "doi:10.1000/a", doi = Some("10.1000/a")),
      mention(
        source = oa,
        recordId = "W1",
        name = "Zed Jones",
        workKey = "doi:10.1000/b",
        doi = Some("10.1000/b")
      )
    ).decision
    assertEquals(d.outcome, MatchOutcome.REJECTED)
    assert(d.rulesFired.contains("RI-D2"))
    val c = res(
      mention(name = "Анна Иванова", workKey = "doi:10.1000/a", doi = Some("10.1000/a")),
      mention(
        source = oa,
        recordId = "W1",
        name = "Петр Сидоров",
        workKey = "doi:10.1000/b",
        doi = Some("10.1000/b")
      )
    ).decision
    assertEquals(c.outcome, MatchOutcome.REJECTED) // Cyrillic vs Cyrillic is the same script class
    assert(c.rulesFired.contains("RI-D2"))
  }

  test(
    "a cross-script pair (Latin vs Cyrillic, Latin vs Greek) is never rejected by script difference alone"
  ) {
    for (other <- Seq(cyr, grk)) {
      val d = res(
        mention(
          name = "Victor N. Kravets",
          orcid = None,
          workKey = "doi:10.1000/a",
          doi = Some("10.1000/a")
        ),
        mention(
          source = oa,
          recordId = "W1",
          name = other,
          workKey = "doi:10.1000/b",
          doi = Some("10.1000/b")
        )
      ).decision
      assertEquals(d.outcome, MatchOutcome.UNRESOLVED, other)
      assert(!d.rulesFired.contains("RI-D2"), other)
      assertEquals(d.path, ResolutionPath.PROBABILISTIC)
    }
  }

  test("a cross-script pair whose score would REJECT is held at UNRESOLVED with a named reason") {
    val l = mention(
      name = "Victor N. Kravets",
      workKey = "doi:10.1000/a",
      doi = Some("10.1000/a"),
      year = Some(1990),
      title = Some("Quantum chromodynamics on a lattice"),
      venue = Some("Phys Rev D"),
      affiliations = Vector("Dept of Physics, Univ A"),
      coauthors = Vector("p1", "p2", "p3")
    )
    val r = mention(
      source = oa,
      recordId = "W1",
      name = cyr,
      workKey = "doi:10.1000/b",
      doi = Some("10.1000/b"),
      year = Some(2022),
      title = Some("Graph neural networks for logistics"),
      venue = Some("ICML"),
      affiliations = Vector("Institute of Logistics, B"),
      coauthors = Vector("q1", "q2", "q3")
    )
    val d = res(l, r).decision
    assertEquals(d.outcome, MatchOutcome.UNRESOLVED)
    assert(
      d.reasonCodes.contains("CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE"),
      d.reasonCodes.toString
    )
    assertEquals(d.path, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    assert(d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT"))
    assert(d.score.exists(_ <= rpol.policy.thresholds.reject), d.score.toString)
    assertEquals(summon[Validator[ResolutionDecision]].validate(d), Vector.empty[Violation])
  }

  test("a cross-script pair with independent evidence still follows the existing rules (ORCID)") {
    val d = res(
      mention(
        name = "Victor N. Kravets",
        orcid = Some(O1),
        workKey = "doi:10.1000/a",
        doi = Some("10.1000/a")
      ),
      mention(
        source = oa,
        recordId = "W1",
        name = cyr,
        orcid = Some(O1),
        workKey = "doi:10.1000/b",
        doi = Some("10.1000/b")
      )
    ).decision
    assertEquals((d.outcome, d.path), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
  }
}
