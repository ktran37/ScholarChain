package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.spark.jobs.*

/** Phase 11 repair work order P11-REPAIR-12: Spark adopts the flagged-merge contract of
  * P11-REPAIR-10 (sections C, D and E). A `LINKED` researcher whose canonical links carry
  * `CLUSTER_CONTAINS_REJECTED_PAIR` (`canonical-link-v2`) stays `LINKED` and stays merged, but it
  * is no longer presented as certain:
  *   - C (job 1): `ResearcherResolution.rejectedPairDecisionIds` is `Some(ids)` for a flagged
  *     merge, `Some(empty)` for an assessed certain `LINKED` node, `None` for a non-`LINKED` node
  *     (including every demoted position) and for a `LINKED` node on `canonical-link-v1` links;
  *   - D (job 3): the three `ResearcherUncertainty` v2 fields follow the presence rule; a flagged
  *     `LINKED` coauthor counts in `flaggedLinkedCoauthorCount` / `flaggedLinkedEdgeWeight`, and
  *     the shares use the v2 formula;
  *   - E: counters `positions/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR` (and the `nodes/` and
  *     not-assessed companions), disclosure 3, the `researcher-profile/1` text, and the known
  *     limitation that named `ResearcherResolution.status`.
  *
  * Fixture `flagged()`: w1 (2001: A, B), w2 (2002: A, s:Z), w3 (2003: B, C); A's two LINKED links
  * cite the REJECTED decision of Z's SINGLETON link as `CLUSTER_CONTAINS_REJECTED_PAIR`. Window
  * 2000-2005 holds all three works. Expected values by hand:
  *   - positions: A 2, B 2, C 1, Z 1 (6); LINKED 5, of them flagged 2 (A's), not LINKED 1 (Z);
  *   - edges: A-B 1, A-Z 1, B-C 1;
  *   - A: C 2 (B certain, Z UNLINKED), W 2, unlinked 1, flagged 0, own flag true, share 1/2;
  *   - B: C 2 (A flagged, C certain), W 2, flagged 1 weight 1, share 1/2 (v1 formula: 0);
  *   - C: C 1 (B certain), share 0; Z: C 1 (A flagged), share 1 (v1 formula: 0).
  */
class RepairP11R12Spec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val W1 = TimeWindow(2000, 2005)
  private val Flag = LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR
  private val Job1 = CanonicalTablesJob.Job
  private val Job3 = CollaborationStatsJob.Job

  private def lines(p: Path): Vector[String] =
    Files.readAllLines(p).asScala.toVector.filter(_.trim.nonEmpty)

  private def flaggedFixture(): InputFixture =
    InputFixture()
      .work("w1", 2001, "A", "B")
      .work("w2", 2002, "A", "s:Z")
      .work("w3", 2003, "B", "C")

  /** The REJECTED identity decision IDs of the written resolver run. */
  private def rejectedIds(r: ResolutionRunInput): Vector[String] = {
    val task = ResolutionTask.RESEARCHER_IDENTITY
    lines(
      Paths.get(r.decisionFiles(task).find(_.contains(s"outcome=${MatchOutcome.REJECTED}/")).get)
    ).map(l => Contracts.read[ResolutionDecision](l).fold(vs => fail(vs.toString), _.decisionId))
  }

  /** Rewrites the identity links: `edit` returns the new record for a link (or the same one). */
  private def editLinks(r: ResolutionRunInput)(edit: CanonicalLink => CanonicalLink): Unit = {
    val p = Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY))
    val out = lines(p).map { line =>
      val l = Contracts.read[CanonicalLink](line).fold(vs => fail(vs.toString), identity)
      val e = edit(l)
      if (e == l) line else InputFixture.json(e)
    }
    Files.writeString(p, out.map(_ + "\n").mkString, UTF_8)
  }

  /** Every link line of both tasks rewritten to `canonical-link-v1` (valid: none is flagged). */
  private def toV1(r: ResolutionRunInput): Unit =
    ResolutionTask.values.foreach { t =>
      val p = Paths.get(r.linksFile(t))
      val out = lines(p).map { line =>
        val j = ujson.read(line)
        j("provenance")("schemaVersion") = "canonical-link-v1"
        ujson.write(j)
      }
      Files.writeString(p, out.map(_ + "\n").mkString, UTF_8)
    }

  /** Writes the flagged fixture: A's links cite Z's REJECTED decision. */
  private def writeFlagged(
      f: InputFixture,
      root: Path
  ): (HadoopRunInput, ResolutionRunInput, String) = {
    val (h, r) = f.write(root)
    val rejected = rejectedIds(r)
    assertEquals(rejected.size, 1)
    editLinks(r)(l =>
      if (l.canonicalId == f.node("A"))
        l.copy(uncertainty = Vector(LinkUncertainty(Flag, rejected)))
      else l
    )
    (h, r, rejected.head)
  }

  private def endToEnd(h: HadoopRunInput, r: ResolutionRunInput): EndToEnd = {
    val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
    val a = GraphAnalytics.run(sc, p, bridgeConfig(sampleSize = 4))
    val s = SemanticSummariesJob.run(p.ctx, p.tables, p.collaboration.stats, a, p.ledger)
    EndToEnd(
      p,
      a,
      s,
      Vector(("config-v1", "fixture.conf", "fixture")),
      bridgeConfig(sampleSize = 4)
    )
  }

  private def resolutionOf(e: EndToEnd, id: String): ResearcherResolution =
    e.pipeline.tables.resolutions.collect().find(_.researcherId == id).get

  /** label -> uncertainty row in window 2000-2005. */
  private def uncertaintyByLabel(e: EndToEnd, f: InputFixture): Map[String, ResearcherUncertainty] =
    e.pipeline.collaboration.uncertainty
      .collect()
      .filter(_.window == W1)
      .map(u => f.labelsByNode.getOrElse(u.researcherId, u.researcherId) -> u)
      .toMap

  private def profileText(e: EndToEnd, id: String): SemanticSummary =
    e.summaries.summaries
      .collect()
      .find(s => s.kind == SummaryKind.RESEARCHER_PROFILE && s.subjectIds == Vector(id))
      .get

  // ---- C: job 1 -----------------------------------------------------------------------------

  test("C: a flagged merge stays LINKED and merged, and carries its REJECTED pair decision IDs") {
    val f = flaggedFixture()
    val (h, r, rejected) = writeFlagged(f, tempDir("p11r12-c"))
    val e = endToEnd(h, r)
    assertEquals(droppedByReason(e.pipeline), Map.empty[String, Long])
    assertEquals(failures(e.pipeline), Vector.empty[InvariantFailure])
    val a = resolutionOf(e, f.node("A"))
    assertEquals(a.status, ResearcherResolutionStatus.LINKED)
    assertEquals(a.mentionIds.size, 2)
    assertEquals(a.rejectedPairDecisionIds, Some(Vector(rejected)))
    assert(a.isFlaggedMerge && a.isUncertain && a.mergeUncertaintyAssessed)
    assert(!a.decisionIds.contains(rejected), a.decisionIds)
    // B and C: assessed (canonical-link-v2) and certain
    for (x <- Vector("B", "C")) {
      val b = resolutionOf(e, f.node(x))
      assertEquals(b.rejectedPairDecisionIds, Some(Vector.empty[String]), x)
      assert(!b.isUncertain, x)
    }
    // Z: not LINKED, never a merge
    val z = resolutionOf(e, f.singleton("w2", 1))
    assertEquals(z.status, ResearcherResolutionStatus.UNLINKED)
    assertEquals(z.rejectedPairDecisionIds, None)
    assert(z.isUncertain)
    // every written record passes the v2 validator and names its IDs on the wire
    val json = InputFixture.json(a)
    assert(json.contains(s""""rejectedPairDecisionIds":["$rejected"]"""), json)
    assertEquals(a.provenance.schemaVersion, "researcher-resolution-v2")
  }

  test("C: a demoted position carries no flag (LINKED link without an ACCEPTED decision)") {
    // r:X: LINKED links backed by a REJECTED decision only -> demoted to UNLINKED singletons;
    // they are flagged with Z's REJECTED decision, which must not reach their records
    val f = InputFixture().work("w1", 2001, "r:X", "B").work("w2", 2002, "r:X", "s:Z")
    val (h, r) = f.write(tempDir("p11r12-demoted"))
    val z = rejectedIds(r).filterNot(id =>
      lines(Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY)))
        .exists(l => l.contains(id) && l.contains(f.node("r:X")))
    )
    assertEquals(z.size, 1)
    editLinks(r)(l =>
      if (l.canonicalId == f.node("r:X")) l.copy(uncertainty = Vector(LinkUncertainty(Flag, z)))
      else l
    )
    val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
    val rs = p.tables.resolutions.collect().toVector
    val demoted = Vector(f.singleton("w1", 0), f.singleton("w2", 0)).map(id =>
      rs.find(_.researcherId == id).get
    )
    assert(demoted.forall(_.status == ResearcherResolutionStatus.UNLINKED), demoted)
    assert(demoted.forall(_.rejectedPairDecisionIds.isEmpty), demoted)
    assert(!rs.exists(_.isFlaggedMerge), rs)
    assertEquals(p.ledger.counterValue(Job1, s"positions/LINKED/$Flag"), 0L)
    assertEquals(
      droppedByReason(p).get(s"${DropCategory.INTEGRITY}/LINKED_WITHOUT_ACCEPTED_DECISION"),
      Some(2L)
    )
  }

  // ---- D: job 3 -----------------------------------------------------------------------------

  test("D: flagged LINKED coauthors count as uncertain; the shares use the v2 formula") {
    val f = flaggedFixture()
    val (h, r, _) = writeFlagged(f, tempDir("p11r12-d"))
    val e = endToEnd(h, r)
    val u = uncertaintyByLabel(e, f)
    // label -> (C, W, unlinked, own flag, flagged count, flagged weight, coauthor share, weight share)
    def row(x: ResearcherUncertainty) = (
      x.distinctCoauthorCount,
      x.weightedDegree,
      x.unlinkedCoauthorCount,
      x.researcherFlaggedMerge,
      x.flaggedLinkedCoauthorCount,
      x.flaggedLinkedEdgeWeight,
      x.uncertainCoauthorShare,
      x.uncertainWeightShare
    )
    assertEquals(
      u.map((k, x) => k -> row(x)),
      Map(
        "A" -> (2L, 2L, 1L, Some(true), Some(0L), Some(0L), Some(0.5), Some(0.5)),
        "B" -> (2L, 2L, 0L, Some(false), Some(1L), Some(1L), Some(0.5), Some(0.5)),
        "C" -> (1L, 1L, 0L, Some(false), Some(0L), Some(0L), Some(0.0), Some(0.0)),
        "s:Z@w2" -> (1L, 1L, 0L, Some(false), Some(1L), Some(1L), Some(1.0), Some(1.0))
      )
    )
    assert(u("A").researcherIsUncertain && !u("B").researcherIsUncertain)
    assert(u.values.forall(x => ResearcherUncertainty.validator.validate(x).isEmpty))
    assert(u.values.forall(_.provenance.schemaVersion == "researcher-uncertainty-v2"))
    // the collaboration statistics keep LINKED (collaboration-stats-v1 unchanged)
    assert(
      e.pipeline.collaboration.stats
        .collect()
        .filter(_.researcherId == f.node("A"))
        .forall(_.status == ResearcherResolutionStatus.LINKED)
    )
    // rows with an uncertain coauthor now include the flagged ones: A, B, Z
    assertEquals(e.pipeline.ledger.counterValue(Job3, s"uncertainCoauthorRows/${W1.label}"), 3L)
    assertEquals(e.pipeline.ledger.counterValue(Job3, s"flaggedCoauthorRows/${W1.label}"), 2L)
    assertEquals(
      e.pipeline.ledger.counterValue(Job3, s"mergeUncertaintyNotAssessedRows/${W1.label}"),
      0L
    )
  }

  // ---- E: counters, disclosure 3, profile text, known limitation ----------------------------

  test("E: counters, disclosure 3, the researcher-profile/1 text and the known limitation") {
    val f = flaggedFixture()
    val (h, r, _) = writeFlagged(f, tempDir("p11r12-e"))
    val e = endToEnd(h, r)
    val l = e.pipeline.ledger
    assertEquals(
      Vector(
        "positions/LINKED",
        s"positions/LINKED/$Flag",
        "positions/LINKED/mergeUncertaintyNotAssessed",
        "positions/UNLINKED",
        "nodes/LINKED",
        s"nodes/LINKED/$Flag",
        "nodes/LINKED/mergeUncertaintyNotAssessed"
      ).map(k => k -> l.counterValue(Job1, k)),
      Vector(
        "positions/LINKED" -> 5L,
        s"positions/LINKED/$Flag" -> 2L,
        "positions/LINKED/mergeUncertaintyNotAssessed" -> 0L,
        "positions/UNLINKED" -> 1L,
        "nodes/LINKED" -> 3L,
        s"nodes/LINKED/$Flag" -> 1L,
        "nodes/LINKED/mergeUncertaintyNotAssessed" -> 0L
      )
    )
    val d3 = RunOutputs.inheritedUncertainty(e)
    assert(d3.contains("In this run 3 of 6 graph positions are uncertain"), d3)
    assert(d3.contains("1 are not LINKED (UNLINKED 1, UNRESOLVED 0, CONFLICT 0)"), d3)
    assert(d3.contains(s"2 are LINKED positions of flagged merges ($Flag"), d3)
    // the flagged merge is not a bare "(LINKED)"; an unflagged LINKED researcher still is
    val a = profileText(e, f.node("A"))
    assert(!a.renderedText.contains("(LINKED)"), a.renderedText)
    assert(a.renderedText.startsWith(s"Researcher Person A (LINKED, flagged merge $Flag) "), a)
    assert(a.facts.exists(x => x.key == "mergeUncertainty" && x.value == Flag.toString), a.facts)
    assertEquals((a.templateId, a.templateVersion), ("researcher-profile", 1))
    assert(SemanticSummary.validator.validate(a).isEmpty)
    val b = profileText(e, f.node("B"))
    assert(b.renderedText.startsWith("Researcher Person B (LINKED) in window 2000-2005: "), b)
    assert(!b.facts.exists(_.key == "mergeUncertainty"), b.facts)
    val limits = RunOutputs.knownLimitations(e)
    assert(!limits.exists(_.contains("use ResearcherResolution.status")), limits)
    assert(
      limits.exists(_.contains("use ResearcherResolution.isUncertain / rejectedPairDecisionIds")),
      limits
    )
  }

  // ---- v1 input: not assessed, v1-era numbers -----------------------------------------------

  test("v1 links: LINKED nodes are not assessed (None) and every number is the v1-era value") {
    val f = flaggedFixture()
    val (h, r) = f.write(tempDir("p11r12-v1"))
    toV1(r)
    val e = endToEnd(h, r)
    assertEquals(failures(e.pipeline), Vector.empty[InvariantFailure])
    val rs = e.pipeline.tables.resolutions.collect().toVector
    assert(rs.forall(_.rejectedPairDecisionIds.isEmpty), rs)
    assert(rs.filter(_.status == ResearcherResolutionStatus.LINKED).forall(!_.isUncertain))
    val u = uncertaintyByLabel(e, f)
    // every row has a LINKED endpoint that was not assessed, so the three fields are absent
    assert(u.values.forall(x => !x.mergeUncertaintyAssessed), u)
    assert(
      u.values.forall(x => x.researcherFlaggedMerge.isEmpty && x.flaggedLinkedEdgeWeight.isEmpty),
      u
    )
    // the v1 formula: only non-LINKED coauthors count (A: Z; nobody else)
    assertEquals(
      u.map((k, x) => k -> (x.uncertainCoauthorShare, x.uncertainWeightShare)),
      Map(
        "A" -> (Some(0.5), Some(0.5)),
        "B" -> (Some(0.0), Some(0.0)),
        "C" -> (Some(0.0), Some(0.0)),
        "s:Z@w2" -> (Some(0.0), Some(0.0))
      )
    )
    val l = e.pipeline.ledger
    assertEquals(l.counterValue(Job1, s"positions/LINKED/$Flag"), 0L)
    assertEquals(l.counterValue(Job1, "positions/LINKED/mergeUncertaintyNotAssessed"), 5L)
    assertEquals(l.counterValue(Job1, "nodes/LINKED/mergeUncertaintyNotAssessed"), 3L)
    assertEquals(l.counterValue(Job3, s"uncertainCoauthorRows/${W1.label}"), 1L)
    assertEquals(l.counterValue(Job3, s"mergeUncertaintyNotAssessedRows/${W1.label}"), 4L)
    val d3 = RunOutputs.inheritedUncertainty(e)
    assert(d3.contains("In this run 1 of 6 graph positions are uncertain"), d3)
    assert(d3.contains("5 LINKED position(s) rest on canonical-link-v1 links"), d3)
    assert(profileText(e, f.node("A")).renderedText.startsWith("Researcher Person A (LINKED) "))
  }

  test("v1 links (real-minimized): no LINKED node is assessed, statuses and counts unchanged") {
    val root = Paths.get(getClass.getResource("/fixtures/real-minimized").toURI)
    val p = Pipeline.run(
      sc,
      HadoopRunInput(
        root.resolve("hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650").toString,
        PartFormat.JsonLines
      ),
      ResolutionRunInput(root.resolve("resolve/run-0109b636da94fba846cb97d3dc893c64").toString),
      graphConfig(
        Vector(
          TimeWindow(1960, 1999),
          TimeWindow(2000, 2009),
          TimeWindow(2010, 2019),
          TimeWindow(2020, 2029)
        )
      ),
      settings(),
      1
    )
    val rs = p.tables.resolutions.collect().toVector
    assertEquals(rs.size, 19)
    assert(rs.forall(_.rejectedPairDecisionIds.isEmpty), rs)
    assertEquals(p.ledger.counterValue(Job1, "positions/LINKED/mergeUncertaintyNotAssessed"), 15L)
    assertEquals(p.ledger.counterValue(Job1, s"positions/LINKED/$Flag"), 0L)
    val us = p.collaboration.uncertainty.collect().toVector
    val linked = rs.filter(_.status == ResearcherResolutionStatus.LINKED).map(_.researcherId).toSet
    // presence rule: a row with a LINKED researcher is never assessed on v1 links
    assert(us.filter(x => linked(x.researcherId)).forall(!_.mergeUncertaintyAssessed), us)
    // shares are the v1 formula on every row
    assert(
      us.forall { x =>
        val n = x.unlinkedCoauthorCount + x.unresolvedCoauthorCount + x.conflictCoauthorCount
        x.uncertainCoauthorShare ==
          (if (x.distinctCoauthorCount > 0) Some(n.toDouble / x.distinctCoauthorCount) else None)
      },
      us
    )
    assert(us.forall(x => x.flaggedLinkedCoauthorCount.forall(_ == 0L)), us)
  }

  // ---- determinism --------------------------------------------------------------------------

  test("determinism: two runs on the flagged fixture give identical resolution and uncertainty") {
    val f = flaggedFixture()
    val (h, r, _) = writeFlagged(f, tempDir("p11r12-det"))
    def snapshot() = {
      val p = Pipeline.run(sc, h, r, graphConfig(), settings(), 1)
      // the Spark run ID is derived from the inputs and configuration, so the JSON is compared whole
      (
        p.tables.resolutions.collect().toVector.map(x => InputFixture.json(x)).sorted,
        p.collaboration.uncertainty.collect().toVector.map(x => InputFixture.json(x)).sorted
      )
    }
    val first = snapshot()
    assertEquals(snapshot(), first)
    assert(first._1.exists(_.contains("rejectedPairDecisionIds\":[\"")), first._1)
  }

  // ---- the node rule equals the core rule ---------------------------------------------------

  test("MentionState.mergeUncertaintyOf equals ResearcherResolution.rejectedPairDecisionIdsOf") {
    val f = flaggedFixture()
    val (_, r) = f.write(tempDir("p11r12-rule"))
    val base = lines(Paths.get(r.linksFile(ResolutionTask.RESEARCHER_IDENTITY)))
      .map(l => Contracts.read[CanonicalLink](l).toOption.get)
      .filter(_.linkStatus == LinkStatus.LINKED)
      .take(2)
    val d1 = rejectedIds(r).head
    val v1 = (l: CanonicalLink) =>
      l.copy(provenance = l.provenance.copy(schemaVersion = "canonical-link-v1"))
    val flagged =
      (l: CanonicalLink) => l.copy(uncertainty = Vector(LinkUncertainty(Flag, Vector(d1))))
    val cases = Vector(
      Vector.empty[CanonicalLink],
      base,
      base.map(v1),
      Vector(v1(base(0)), base(1)),
      Vector(flagged(base(0)), base(1)),
      Vector(flagged(base(0)), v1(base(1))),
      base.map(flagged)
    )
    cases.foreach { ls =>
      val ms = ls.map(l =>
        MentionState(
          l.memberId,
          "w",
          0,
          1,
          None,
          "p",
          None,
          None,
          None,
          Some(ResearcherResolutionStatus.LINKED),
          Some(l.linkId),
          Vector.empty,
          None,
          "n",
          "n"
        ).withLink(l)
      )
      assertEquals(
        MentionState.mergeUncertaintyOf(ms),
        ResearcherResolution.rejectedPairDecisionIdsOf(ls),
        ls
      )
    }
    // a demotion clears the flag
    val m = MentionState(
      "m",
      "w",
      0,
      1,
      None,
      "p",
      None,
      None,
      None,
      None,
      None,
      Vector.empty,
      None,
      "n",
      "n"
    ).withLink(flagged(base(0)))
    val d = MentionState.unlinked(m, m.linkId, "LINK_POLICY_MISMATCH")
    assert(!d.linkUncertaintyAssessed && d.linkRejectedPairDecisionIds.isEmpty, d)
  }
}
