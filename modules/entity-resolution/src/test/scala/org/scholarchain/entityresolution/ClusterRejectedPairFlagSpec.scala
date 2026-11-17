package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.ResolvableView
import org.scholarchain.entityresolution.run.*

/** P11-REPAIR-07 (finding P11-R1-12; human decision "Flag it", `er-resolve/10`): a cluster formed
  * transitively through ACCEPTED decisions that contains a REJECTED decision between two of its
  * members is NOT split; every LINKED link of that cluster carries the uncertainty
  * `CLUSTER_CONTAINS_REJECTED_PAIR` with the IDs of those REJECTED decisions, and the run counts
  * the flagged links and clusters. All values are synthetic test fixtures (no review-queue data, no
  * labels).
  */
class ClusterRejectedPairFlagSpec extends munit.FunSuite {
  import Fixtures.*

  private val R = ResolutionTask.RESEARCHER_IDENTITY
  private val W = ResolutionTask.WORK
  private val Flag = LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR
  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"

  // a mention whose facts are far from `near`: a low-score partner of it
  private def far(rec: String, name: String, orcid: Option[String] = None) = mention(
    recordId = s"journals/x/$rec",
    name = name,
    orcid = orcid,
    workKey = s"doi:10.1000/$rec",
    doi = Some(s"10.1000/$rec"),
    year = Some(1990),
    title = Some("Quantum chromodynamics on a lattice"),
    venue = Some("Phys Rev D"),
    affiliations = Vector("Dept of Physics, Univ A"),
    coauthors = Vector("Pia Pone", "Paul Ptwo", "Pete Pthree")
  )

  // two `near` mentions (different works, one shared coauthor, so RI-D5 does not fire) score at or
  // above the accept threshold on the PROBABILISTIC path
  private def near(rec: String, name: String, orcid: Option[String] = None) = mention(
    recordId = s"journals/x/$rec",
    name = name,
    orcid = orcid,
    workKey = s"doi:10.1000/$rec",
    doi = Some(s"10.1000/$rec"),
    year = Some(2022),
    title = Some("Graph neural networks for logistics"),
    venue = Some("ICML"),
    affiliations = Vector("Institute of Logistics, B"),
    coauthors = Vector("Bob Other"),
    cited = Some(Vector("W-1", "W-2"))
  )

  private def pair(n: Int, task: ResolutionTask, a: ResolvableView, b: ResolvableView) =
    InputPair(n, s"pair-$n", task, a, b)

  private def run(pairs: InputPair*): ResolveOutput =
    Resolver
      .run(
        ResolveInput(
          "",
          "synthetic.jsonl",
          "sha256:p11-repair-07",
          "2026-11-16T00:00:00Z",
          None,
          intake = Some(IntakeResult(pairs.toVector, Vector.empty))
        )
      )
      .fold(e => fail(e), identity)

  private def decision(o: ResolveOutput, x: ResolvableView, y: ResolvableView) = {
    val (l, r) = if (x.id < y.id) (x.id, y.id) else (y.id, x.id)
    o.decisions.find(d => d.leftId == l && d.rightId == r).getOrElse(fail(s"no decision $l $r"))
  }

  private def link(o: ResolveOutput, v: ResolvableView) =
    o.links.find(_.memberId == v.id).getOrElse(fail(s"no link for ${v.id}"))

  private def counters(o: ResolveOutput, t: ResolutionTask) =
    ujson.read(o.manifestJson)("counters")(t.toString)

  private def flagCounters(o: ResolveOutput, t: ResolutionTask) = {
    val c = counters(o, t)
    (
      c("clustersWithRejectedPair").num.toLong,
      c("linksFlaggedRejectedPair").num.toLong,
      c("rejectedDecisionsInCluster").num.toLong
    )
  }

  // A~B ACCEPTED (shared ORCID), B~C ACCEPTED by score, A~C REJECTED by score (U2 shape), plus a
  // separate certain cluster E~F, a REJECTED outsider D (A~D) that is UNRESOLVED through D~G, and a
  // SINGLETON H (B~H REJECTED)
  private val a = far("a", "山田 太郎", Some(O1))
  private val b = near("b", "鈴木 次郎", Some(O1))
  private val c = near("c", "鈴木 次郎")
  private val d = near("d", "佐藤 花子")
  private val g = far("g", "Victor N. Kravets")
  private val h = far("h", "高橋 一郎")
  private val e = near("e", "Carol Third", Some(O2))
  private val f = far("f", "Carol Third", Some(O2))

  private lazy val triangle = run(
    pair(1, R, a, b),
    pair(2, R, b, c),
    pair(3, R, a, c),
    pair(4, R, a, d),
    pair(5, R, d, g),
    pair(6, R, b, h),
    pair(7, R, e, f)
  )

  test("fixture: the decisions have the intended outcomes and paths (clustering unchanged)") {
    val o = triangle
    def op(x: ResolvableView, y: ResolvableView) = {
      val dd = decision(o, x, y); (dd.outcome, dd.path)
    }
    assertEquals(op(a, b), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
    assertEquals(op(b, c), (MatchOutcome.ACCEPTED, ResolutionPath.PROBABILISTIC))
    assertEquals(op(a, c), (MatchOutcome.REJECTED, ResolutionPath.PROBABILISTIC))
    assertEquals(op(a, d), (MatchOutcome.REJECTED, ResolutionPath.PROBABILISTIC))
    assertEquals(op(d, g)._1, MatchOutcome.UNRESOLVED)
    assertEquals(op(b, h), (MatchOutcome.REJECTED, ResolutionPath.PROBABILISTIC))
    assertEquals(op(e, f), (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER))
    // the clusterer is unchanged: A, B and C are one entity
    val abc = Vector(a, b, c).map(link(o, _))
    assertEquals(abc.map(_.canonicalId).distinct.size, 1)
    assertEquals(abc.map(_.linkStatus).toSet, Set(LinkStatus.LINKED))
    assertEquals(abc.map(_.provenance.counters("clusterSize")).toSet, Set(3L))
    // the rejected pair is still a review item, as before
    val ac = decision(o, a, c).decisionId
    val item = o.reviewItems.find(_.decisionId == ac).getOrElse(fail("no review item for A~C"))
    assert(ujson.read(item.json)("reasons").arr.map(_.str).contains("CLUSTER_NEGATIVE_EDGE"))
  }

  test("A~B, B~C accepted and A~C rejected: all three LINKED links carry the rejected decision") {
    val o = triangle
    val ac = decision(o, a, c).decisionId
    val expected = Vector(LinkUncertainty(Flag, Vector(ac)))
    for (v <- Vector(a, b, c)) {
      val l = link(o, v)
      assertEquals(l.linkStatus, LinkStatus.LINKED)
      assertEquals(l.uncertainty, expected, s"link of ${v.id}")
      assert(!l.decisionIds.contains(ac), s"${v.id}: a rejected pair does not support the link")
      assertEquals(summon[Validator[CanonicalLink]].validate(l), Vector.empty[Violation])
      assertEquals(l.provenance.schemaVersion, "canonical-link-v2")
      assert(l.provenance.ruleVersion.contains("er-resolve/10"), l.provenance.ruleVersion)
    }
    // the supporting decisions are kept: A keeps A~B and the outside rejection A~D; B keeps B~H
    assertEquals(
      link(o, a).decisionIds,
      Vector(decision(o, a, b), decision(o, a, d)).map(_.decisionId).sorted
    )
    assertEquals(
      link(o, b).decisionIds,
      Vector(decision(o, a, b), decision(o, b, c), decision(o, b, h)).map(_.decisionId).sorted
    )
    assertEquals(link(o, c).decisionIds, Vector(decision(o, b, c).decisionId))
    // no decision outcome changed: A~C is still exactly one REJECTED decision
    assertEquals(decision(o, a, c).outcome, MatchOutcome.REJECTED)
  }

  test("the serialized flagged link carries the uncertainty entry and reads back") {
    val o = triangle
    val ac = decision(o, a, c).decisionId
    val text = o.files("links/task=RESEARCHER_IDENTITY/canonical-links.jsonl")
    val line = text.linesIterator.find(_.contains(s"\"memberId\":\"${a.id}\"")).get
    assert(
      line.contains(
        s"""\"uncertainty\":[{\"reason\":\"CLUSTER_CONTAINS_REJECTED_PAIR\",\"decisionIds\":[\"$ac\"]}]"""
      ),
      line
    )
    assertEquals(Contracts.read[CanonicalLink](line), Right(link(o, a)))
  }

  test("a cluster with no rejected pair, and every non-LINKED link, have empty uncertainty") {
    val o = triangle
    // E~F: a LINKED cluster without a rejected pair
    for (v <- Vector(e, f)) {
      assertEquals(link(o, v).linkStatus, LinkStatus.LINKED)
      assertEquals(link(o, v).uncertainty, Vector.empty[LinkUncertainty], v.id)
    }
    assertEquals(link(o, d).linkStatus, LinkStatus.UNRESOLVED)
    assertEquals(link(o, h).linkStatus, LinkStatus.SINGLETON)
    o.links.filter(_.linkStatus != LinkStatus.LINKED).foreach { l =>
      assertEquals(l.uncertainty, Vector.empty[LinkUncertainty], l.memberId)
    }
    // the outside rejections (A~D, B~H) are not cluster-internal and are not flagged anywhere
    val outside = Set(decision(o, a, d), decision(o, b, h)).map(_.decisionId)
    assert(o.links.flatMap(_.uncertainty).flatMap(_.decisionIds).forall(!outside.contains(_)))
  }

  test("counters: one flagged cluster, three flagged links, one rejected decision inside it") {
    val o = triangle
    assertEquals(flagCounters(o, R), (1L, 3L, 1L))
    assertEquals(flagCounters(o, W), (0L, 0L, 0L))
    // the manifest counters are rendered from TaskCounters (added after the before-fix run: these
    // fields did not exist then)
    val tc = o.counters(R)
    assertEquals(
      (tc.clustersWithRejectedPair, tc.linksFlaggedRejectedPair, tc.rejectedDecisionsInCluster),
      (1L, 3L, 1L)
    )
    assertEquals(
      o.links.count(_.uncertainty.nonEmpty).toLong,
      counters(o, R)("linksFlaggedRejectedPair").num.toLong
    )
    val m = ujson.read(o.manifestJson)
    assertEquals(m("tool").str, "er-resolve/10")
    val lu = m("linkUncertainty")
    assertEquals(lu("reason").str, "CLUSTER_CONTAINS_REJECTED_PAIR")
    assert(lu("definition").str.contains("not split"), lu.toString)
    // a run with no LLM stage names no LLM_ADJUDICATED path in any file (adversarial
    // ErpRound15GuardLlmSpec checks this; the definition text must not break it)
    assert(!o.files.values.exists(_.contains("LLM_ADJUDICATED")))
    // the disposition invariant still holds
    assertEquals(m("invariants")("RESEARCHER_IDENTITY")("holds").bool, true)
  }

  test("deterministic: a repeat and a reversed input order give byte-identical files") {
    val again = run(
      pair(7, R, e, f),
      pair(6, R, h, b),
      pair(5, R, g, d),
      pair(4, R, d, a),
      pair(3, R, c, a),
      pair(2, R, c, b),
      pair(1, R, b, a)
    )
    assertEquals(again.runId, triangle.runId)
    assertEquals(again.files.keySet, triangle.files.keySet)
    triangle.files.foreach((p, text) => assertEquals(again.files(p), text, p))
    assert(triangle.links.exists(_.uncertainty.nonEmpty), "the compared runs carry a flag")
  }

  test("two rejected pairs in one cluster: one entry, decision IDs distinct and ascending") {
    // A~B ORCID, B~C score, B~C2 score, A~C and A~C2 REJECTED by score: cluster {A,B,C,C2}
    val c2 = near("c2", "鈴木 次郎")
    val o = run(
      pair(1, R, a, b),
      pair(2, R, b, c),
      pair(3, R, a, c),
      pair(4, R, b, c2),
      pair(5, R, a, c2)
    )
    val ids = Vector(decision(o, a, c), decision(o, a, c2)).map(_.decisionId).sorted
    // C~C2 was not a candidate pair: no decision, so it cannot flag
    for (v <- Vector(a, b, c, c2))
      assertEquals(link(o, v).uncertainty, Vector(LinkUncertainty(Flag, ids)), v.id)
    assertEquals(flagCounters(o, R), (1L, 4L, 2L))
  }

  test("WORK: a WK-D2 rejection (not a cannot-link) inside a cluster is flagged too") {
    // A~B share a DOI, B~C are equal by WK-D1, A~C have unrelated titles (WK-D2)
    val wa = work(
      recordId = "conf/x/A",
      doi = Some("10.1000/wa"),
      title = "Quantum chromodynamics on a lattice"
    )
    val wb = work(
      source = SourceType.CROSSREF,
      recordId = "10.1000/wa",
      doi = Some("10.1000/wa"),
      title = "Graph neural networks for logistics"
    )
    val wc = work(recordId = "conf/x/C", title = "Graph neural networks for logistics")
    val o = run(pair(1, W, wa, wb), pair(2, W, wb, wc), pair(3, W, wa, wc))
    val ac = decision(o, wa, wc)
    assertEquals(
      (ac.outcome, ac.path),
      (MatchOutcome.REJECTED, ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC)
    )
    assert(ac.rulesFired.contains("WK-D2"), ac.rulesFired.toString)
    assertEquals(decision(o, wa, wb).outcome, MatchOutcome.ACCEPTED)
    assertEquals(decision(o, wb, wc).outcome, MatchOutcome.ACCEPTED)
    for (v <- Vector(wa, wb, wc)) {
      assertEquals(link(o, v).linkStatus, LinkStatus.LINKED)
      assertEquals(link(o, v).uncertainty, Vector(LinkUncertainty(Flag, Vector(ac.decisionId))))
    }
    assertEquals(flagCounters(o, W), (1L, 3L, 1L))
    assertEquals(flagCounters(o, R), (0L, 0L, 0L))
  }

  test("a hard-rule rejection (RI-D2) is a cannot-link: no shared cluster, nothing flagged") {
    val a2 = far("a2", "Alice Smith", Some(O1))
    val b2 = near("b2", "Zed Jones", Some(O1))
    val c2 = near("c2", "Zed Jones")
    val o = run(pair(1, R, a2, b2), pair(2, R, b2, c2), pair(3, R, a2, c2))
    val ac = decision(o, a2, c2)
    assertEquals(ac.outcome, MatchOutcome.REJECTED)
    assert(ac.rulesFired.contains("RI-D2"), ac.rulesFired.toString)
    assertEquals(o.counters(R).clusterMergesRefusedCannotLink, 1L)
    assertNotEquals(link(o, a2).canonicalId, link(o, c2).canonicalId)
    assert(o.links.forall(_.uncertainty.isEmpty), o.links.map(_.uncertainty).toString)
    assertEquals(flagCounters(o, R), (0L, 0L, 0L))
  }

  test("the resolver code version is er-resolve/10 (link bytes changed: uncertainty)") {
    assertEquals(Resolver.CodeVersion, "er-resolve/10")
  }
}
