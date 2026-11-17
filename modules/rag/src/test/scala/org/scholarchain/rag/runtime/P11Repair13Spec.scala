package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.schema.Tables

/** P11-REPAIR-13 (human decision "Flag it" on P11-R1-12, then "Carry it through"): a researcher
  * whose identity is a flagged merge (`researcher-resolution-v2`, `rejectedPairDecisionIds`
  * non-empty, `ResearcherResolution.isFlaggedMerge`) is never presented as certain. Written against
  * the pre-fix API (string and outcome checks only), so the same file runs before and after the
  * fix.
  *
  * Fixtures: the vendored Phase 7 sample (every `researcher-resolution` line is v1, "not
  * assessed"); a test rewrites one researcher's line as v2, flagged (two synthetic `REJECTED`
  * decision IDs) or assessed and certain (`Some(empty)`).
  */
class P11Repair13Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Run = RuntimeFixtures.Run
  private val bryant = "orcid:0000-0001-5024-6613"
  private val seshia = "orcid:0000-0001-6190-8707"
  private val rejected = Vector("rd-v1:" + "0" * 31 + "a", "rd-v1:" + "0" * 31 + "b")
  private val Reason = "CLUSTER_CONTAINS_REJECTED_PAIR"

  private val QTeam =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val QCoauthors = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
  private val QRanking = "Who has the most distinct coauthors between 2010 and 2029?"

  private def line(rid: String): String =
    RuntimeFixtures
      .lines("researcher-resolution")
      .find(l => ujson.read(l)("researcherId").str == rid)
      .getOrElse(fail(s"no researcher-resolution line for $rid"))

  /** The line as `researcher-resolution-v2` with the given merge assessment. */
  private def asV2(l: String, ids: Option[Vector[String]]): String = {
    val j = ujson.read(l)
    j("provenance")("schemaVersion") = "researcher-resolution-v2"
    j("rejectedPairDecisionIds") =
      ids.fold[ujson.Value](ujson.Null)(v => ujson.Arr.from(v.map(ujson.Str(_))))
    ujson.write(j)
  }

  private def put(s: RuntimeFixtures.Sample, rid: String, l: String): RuntimeFixtures.Sample = {
    s.store.loader("researcher-resolution", rid, Run, l, Run)
    s
  }

  private def flagged(rids: String*): RuntimeFixtures.Sample =
    rids.foldLeft(RuntimeFixtures.sample())((s, r) => put(s, r, asV2(line(r), Some(rejected))))

  private def certainV2(rids: String*): RuntimeFixtures.Sample =
    rids.foldLeft(RuntimeFixtures.sample())((s, r) => put(s, r, asV2(line(r), Some(Vector.empty))))

  private def facts(o: RagOutcome): Vector[(String, EvidenceFact)] =
    o.bundle.toVector
      .flatMap(_.graphEvidence)
      .flatMap(i => EvidenceFact.decode(i).map(i.evidenceId -> _))

  private def texts(o: RagOutcome): Vector[String] =
    o.bundle.toVector.flatMap(_.graphEvidence).flatMap(_.text)

  private def kept(o: RagOutcome): Vector[VerifiedClaim] = o.claims.filter(_.kept)

  private def status(rid: String): String = ujson.read(line(rid))("status").str

  /** Evidence IDs masked, so outcomes whose fact texts differ only in IDs compare equal. */
  private def masked(s: String): String = s.replaceAll("ev-[a-z-]+-[0-9a-f]{32}", "ev-ID")

  /** What "today's results" means for an outcome: decisions, confidence, claims, answer text. */
  private def observable(o: RagOutcome) =
    (
      o.abstained,
      o.resolutions.map(r => (r.queryName, r.decision, r.resolved.map(_.researcherId))),
      o.resolutions.map(_.confidence),
      o.bundle.map(_.identityConfidence),
      o.claims.map(c => (c.draft.text, c.status, c.kept)),
      masked(o.response.answer.summary),
      o.gaps.map(masked)
    )

  // ---- the named researcher ---------------------------------------------------------------------

  test(
    "a flagged merge named in the question is not presented as certain: lower identity confidence, flag and rejected decision IDs in the evidence and the answer"
  ) {
    val base = RuntimeFixtures.sample().ask(QTeam)
    assertEquals(status(bryant), "LINKED")
    assertEquals(base.resolutions.head.decision, NameDecision.RESOLVED)
    assertEquals(base.bundle.get.identityConfidence.get(bryant), Some(1.0))

    val o = flagged(bryant).ask(QTeam)
    val r = o.resolutions.find(_.candidates.exists(_.researcherId == bryant)).get
    // not resolved as certain: the workflow abstains as it does for UNRESOLVED and CONFLICT
    assertNotEquals(r.decision, NameDecision.RESOLVED, r.toString)
    assert(o.abstained, o.response.answer.summary)
    // lower certainty than the same researcher assessed as certain
    val conf = o.bundle.flatMap(_.identityConfidence.get(bryant))
    assert(conf.exists(_ < 1.0), conf.toString)
    assertEquals(conf, Some(0.5))
    // the reason names the flag and the rejected decisions
    assert(r.reason.contains(Reason), r.reason)
    rejected.foreach(id => assert(r.reason.contains(id), r.reason))
    rejected.foreach(id =>
      assert(o.response.answer.summary.contains(id), o.response.answer.summary)
    )
    // the identity evidence carries the reason and the rejected decision IDs
    val identity = texts(o).filter(t => t.contains("\"IdentityFact\"") && t.contains(bryant))
    assert(identity.nonEmpty)
    identity.foreach { t =>
      assert(t.contains(Reason), t)
      rejected.foreach(id => assert(t.contains(id), t))
    }
    // the candidate claim marks the identity and cites that evidence
    val c = kept(o).find(_.draft.text.contains(bryant)).get
    assert(c.draft.text.contains("identity unresolved"), c.draft.text)
    assert(
      c.existingEvidenceIds.exists(id =>
        facts(o).exists {
          case (`id`, f: IdentityFact) => f.researcherId == bryant; case _ => false
        }
      ),
      c.toString
    )
  }

  // ---- researchers the answer lists -------------------------------------------------------------

  test(
    "a flagged coauthor is marked in the claim that writes it, and its coauthor-edge evidence carries the flag and the rejected decision IDs"
  ) {
    assertEquals(status(seshia), "LINKED")
    val base = RuntimeFixtures.sample().ask(QCoauthors)
    assert(!base.abstained, base.abstentionReason.toString)
    val seshiaBase = kept(base).filter(_.draft.text.contains(seshia))
    assert(seshiaBase.nonEmpty, kept(base).map(_.draft.text).mkString("\n"))
    seshiaBase.foreach(c => assert(!c.draft.text.contains("identity unresolved"), c.draft.text))

    val o = flagged(seshia).ask(QCoauthors)
    assert(!o.abstained, o.abstentionReason.toString)
    val edge = texts(o).filter(t => t.contains("\"CoauthorEdgeFact\"") && t.contains(seshia))
    assert(edge.nonEmpty)
    edge.foreach { t =>
      assert(t.contains(Reason), t)
      rejected.foreach(id => assert(t.contains(id), t))
    }
    val claims = kept(o).filter(_.draft.text.contains(seshia))
    assert(claims.nonEmpty, kept(o).map(_.draft.text).mkString("\n"))
    claims.foreach(c =>
      assert(c.draft.text.contains(s"$seshia, identity unresolved"), c.draft.text)
    )
  }

  test(
    "a flagged researcher in a ranking is marked and the ranking evidence carries the flag; the answer states the note"
  ) {
    val base = RuntimeFixtures.sample(withSemantic = false).ask(QRanking)
    val ranking = facts(base).collectFirst { case (_, r: RankingFact) => r }.get
    val top = ranking.entries.find(e => e.identityStatus == "LINKED").get.researcherId
    val o = put(
      RuntimeFixtures.sample(withSemantic = false),
      top,
      asV2(line(top), Some(rejected))
    ).ask(QRanking)
    assert(!o.abstained, o.abstentionReason.toString)
    val rf = texts(o).filter(_.contains("\"RankingFact\""))
    assert(rf.exists(t => t.contains(Reason) && rejected.forall(t.contains)), rf.toString)
    val c = kept(o).filter(_.draft.text.contains(top))
    assert(c.nonEmpty, kept(o).map(_.draft.text).mkString("\n"))
    c.foreach(x => assert(x.draft.text.contains(s"$top, identity unresolved"), x.draft.text))
    assert(
      o.response.answer.summary.contains("flagged merge"),
      o.response.answer.summary
    )
  }

  /** The path stage directly (the sample's only two-hop paths have an UNRESOLVED or unnamed end, so
    * the workflow would abstain before the path stage).
    */
  private def stagePath(s: RuntimeFixtures.Sample, a: String, b: String): PathFact = {
    val run = ActiveRun(Run, RuntimeFixtures.Snapshot)
    val stages = new GraphStages(
      new BoundedGraph(s.graph, 2000, () => System.nanoTime()),
      new RunScopedStore(s.store, s.settings.tables),
      s.settings,
      run
    )
    def id(x: String) = IdentityFact(
      x,
      x,
      x,
      x,
      "RESOLVED",
      "ID",
      1.0,
      "LINKED",
      "p",
      0.0,
      Vector.empty,
      0,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Run
    )
    stages
      .path(id(a), id(b), RuntimeFixtures.W2, 6)
      .fold(e => fail(e), identity)
      .facts
      .collectFirst { case p: PathFact => p }
      .get
  }

  test(
    "a flagged researcher inside a path (stored path evidence and bounded search) is unresolved in the path fact, whose hop carries the flag"
  ) {
    Vector(
      ("scid-v1:b97f9f0688f221648795ef94939213ee", "scid-v1:f0ba2cb1f5a1e6d04e571384d6ce9d43"),
      ("scid-v1:08509124b503d9d95ec0ac0436a989a4", "scid-v1:7f178bd0cc80ce71c49b0d129cfef58a")
    ).foreach { (a, b) =>
      val base = stagePath(RuntimeFixtures.sample(withSemantic = false), a, b)
      assert(base.hops.size >= 2, base.toString)
      val inner = base.hops.init.map(_.toId).find(id => status(id) == "LINKED").get
      assert(!ClaimRender.unresolvedIn(inner, Vector(base)), base.toString)
      val s =
        put(RuntimeFixtures.sample(withSemantic = false), inner, asV2(line(inner), Some(rejected)))
      val p = stagePath(s, a, b)
      assertEquals(p.origin, base.origin)
      val json = ScholarPickler.write(p)
      assert(json.contains(Reason) && rejected.forall(json.contains), json)
      // the rendering marks a researcher the cited path fact states as unresolved
      assert(ClaimRender.unresolvedIn(inner, Vector(p)), json)
      // the ends are unchanged
      assertEquals(
        ClaimRender.unresolvedIn(b, Vector(p)),
        ClaimRender.unresolvedIn(b, Vector(base))
      )
    }
  }

  // ---- unchanged behaviour ------------------------------------------------------------------------

  test(
    "an unflagged v2 LINKED researcher (assessed, certain) keeps the v1 results: decisions, confidence, claims and answer text"
  ) {
    Vector(QTeam -> Vector(bryant), QCoauthors -> Vector(bryant, seshia)).foreach { (q, rids) =>
      val v1 = RuntimeFixtures.sample().ask(q)
      val v2 = certainV2(rids*).ask(q)
      assertEquals(observable(v2), observable(v1), q)
      assert(!v1.abstained, q)
      kept(v1).foreach(c => assert(!c.draft.text.contains("identity unresolved"), c.draft.text))
    }
    val v1 = RuntimeFixtures.sample().ask(QTeam)
    assertEquals(v1.resolutions.head.decision, NameDecision.RESOLVED)
    assertEquals(v1.resolutions.head.confidence, Some(1.0))
  }

  // ---- the test fake labels items like the loader (storage-engineer, P11-REPAIR-11) --------------

  test("the fake loader labels each item with its line's own provenance.schemaVersion") {
    val s = RuntimeFixtures.sample(withSemantic = false)
    val t = Tables.loaderTable("researcher-resolution").get
    def labels = s.store
      .items(t)
      .map(i =>
        i.string(Tables.SchemaVersionAttr) ->
          Some(ujson.read(i.string(Tables.Record).get)("provenance")("schemaVersion").str)
      )
    assert(labels.nonEmpty)
    labels.foreach((attr, own) => assertEquals(attr, own))
    assert(labels.forall(_._1.contains("researcher-resolution-v1")))
    put(s, bryant, asV2(line(bryant), Some(Vector.empty)))
    labels.foreach((attr, own) => assertEquals(attr, own))
    assert(labels.exists(_._1.contains("researcher-resolution-v2")))
  }
}
