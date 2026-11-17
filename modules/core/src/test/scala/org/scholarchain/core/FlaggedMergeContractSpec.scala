package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** P11-REPAIR-10 (human decision 2026-11-16, "Carry it through"): the analytics resolution
  * contracts carry "this LINKED researcher rests on a cluster that contains a REJECTED pair"
  * (`CanonicalLink.uncertainty` reason `CLUSTER_CONTAINS_REJECTED_PAIR`, `canonical-link-v2`), so a
  * flagged merge counts as uncertain in `researcher-resolution-v2` and `researcher-uncertainty-v2`.
  * Both bumps are additive and read-compatible: v1 records stay readable and read as "not
  * assessed".
  *
  * Fixtures are fictional and synthetic (`Fixtures`, `AnalyticsFixtures`); decision and link IDs
  * are computed with `StableIds`.
  */
class FlaggedMergeContractSpec extends FunSuite with TestSupport {
  import Fixtures.*
  import AnalyticsFixtures.*

  private val Task = ResolutionTask.RESEARCHER_IDENTITY
  private val ErPolicy = "er-v1"
  private val M2 = "am-v1:" + "0" * 31 + "2"

  private val Accepted = ok(StableIds.resolutionDecisionId(Task, M0, M1, ErPolicy))
  private val Rejected = ok(StableIds.resolutionDecisionId(Task, M0, M2, ErPolicy))
  private val Rejected2 = ok(StableIds.resolutionDecisionId(Task, M1, M2, ErPolicy))
  private val RejectedIds = Vector(Rejected, Rejected2).sorted

  // ---- helpers ------------------------------------------------------------------------------------

  private def has(vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(x => x.code == code && x.path == path),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def valid[T](x: T)(using Validator[T]): Unit =
    assertEquals(summon[Validator[T]].validate(x), Vector.empty[Violation])

  private def bad[T: ScholarPickler.ReadWriter](x: T, code: ViolationCode, path: String)(using
      Validator[T]
  ): Unit = {
    has(summon[Validator[T]].validate(x), code, path)
    assert(Contracts.write(x).isLeft, s"Contracts.write accepted an invalid record: $x")
  }

  private def mutate(json: String)(f: ujson.Value => Unit): String = {
    val js = ujson.read(json)
    f(js)
    ujson.write(js)
  }

  private def asVersion(p: Provenance, version: String): Provenance =
    p.copy(schemaVersion = version)

  // ---- fixtures -----------------------------------------------------------------------------------

  /** `AnalyticsFixtures.linked` assessed and certain (v2, empty list). */
  private val clean: ResearcherResolution =
    linked.copy(rejectedPairDecisionIds = Some(Vector.empty))

  /** `AnalyticsFixtures.linked` flagged: its cluster contains two rejected pairs. */
  private val flagged: ResearcherResolution =
    linked.copy(rejectedPairDecisionIds = Some(RejectedIds))

  /** B has two coauthors: one UNRESOLVED (weight 2) and one LINKED flagged merge (weight 1). */
  private val flaggedUncertainty: ResearcherUncertainty = uncertainty.copy(
    uncertainCoauthorShare = Some(1.0),
    uncertainWeightShare = Some(1.0),
    researcherFlaggedMerge = Some(false),
    flaggedLinkedCoauthorCount = Some(1L),
    flaggedLinkedEdgeWeight = Some(1L)
  )

  /** Assessed, no flagged coauthor: the shares keep the v1 formula. */
  private val cleanUncertainty: ResearcherUncertainty = uncertainty.copy(
    researcherFlaggedMerge = Some(false),
    flaggedLinkedCoauthorCount = Some(0L),
    flaggedLinkedEdgeWeight = Some(0L)
  )

  private def link(member: String, version: String = "canonical-link-v2"): CanonicalLink =
    CanonicalLink(
      linkId = ok(StableIds.canonicalLinkId(Task, A, member, ErPolicy)),
      task = Task,
      canonicalId = A,
      memberId = member,
      sourceQualifiedIds = Vector(s"dblp:conf/example/Example2024#${member.last}"),
      decisionIds = Vector(Accepted),
      linkStatus = LinkStatus.LINKED,
      policyVersion = ErPolicy,
      provenance = asVersion(derivedProv(SchemaVersions.CanonicalLink, "er/links/1"), version)
    )

  private def flaggedLink(member: String, ids: Vector[String]): CanonicalLink =
    link(member).copy(uncertainty =
      Vector(LinkUncertainty(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR, ids))
    )

  // ---- schema versions ----------------------------------------------------------------------------

  test("researcher-resolution-v2 and researcher-uncertainty-v2 are current; v1 stays readable") {
    assertEquals(SchemaVersions.ResearcherResolution.current, "researcher-resolution-v2")
    assertEquals(
      SchemaVersions.ResearcherResolution.readable,
      Set("researcher-resolution-v1", "researcher-resolution-v2")
    )
    assertEquals(SchemaVersions.ResearcherUncertainty.current, "researcher-uncertainty-v2")
    assertEquals(
      SchemaVersions.ResearcherUncertainty.readable,
      Set("researcher-uncertainty-v1", "researcher-uncertainty-v2")
    )
    // a load or run manifest that still lists v1 tables (stored fixtures) stays describable
    Seq(
      "researcher-resolution-v1",
      "researcher-resolution-v2",
      "researcher-uncertainty-v1",
      "researcher-uncertainty-v2"
    ).foreach(v => assert(ManifestCheck.knownSchema(v), v))
    assert(!ManifestCheck.knownSchema("researcher-resolution-v3"))
    assert(!ManifestCheck.knownSchema("researcher-uncertainty-v3"))
    // both stay outside `all`, so Hadoop producer versions and run IDs are unchanged
    assert(!SchemaVersions.all.contains(SchemaVersions.ResearcherResolution))
    assert(!SchemaVersions.all.contains(SchemaVersions.ResearcherUncertainty))
  }

  // ---- ResearcherResolution: wire -----------------------------------------------------------------

  test("ResearcherResolution: the field defaults to None, is written as null, and is last") {
    assertEquals(linked.rejectedPairDecisionIds, None)
    val json = okAll(Contracts.write(linked))
    assertEquals(ujson.read(json)("rejectedPairDecisionIds"), ujson.Null)
    assertEquals(
      ujson.read(json).obj.keys.toVector,
      Vector(
        "researcherId",
        "status",
        "mentionIds",
        "canonicalLinkIds",
        "decisionIds",
        "resolutionPolicyVersion",
        "provenance",
        "rejectedPairDecisionIds"
      )
    )
  }

  test("ResearcherResolution: assessed-clean and flagged records round-trip byte for byte") {
    Seq(clean, flagged).foreach { r =>
      valid(r)
      val json = okAll(Contracts.write(r))
      assertEquals(okAll(Contracts.read[ResearcherResolution](json)), r)
      assertEquals(okAll(Contracts.write(okAll(Contracts.read[ResearcherResolution](json)))), json)
      assert(json.contains("\"schemaVersion\":\"researcher-resolution-v2\""), json)
    }
    // frozen wire form of the field: [] (assessed, certain) and the sorted decision IDs (flagged)
    val cleanJson: String = okAll(Contracts.write(clean))
    val flaggedJson: String = okAll(Contracts.write(flagged))
    assertEquals(ujson.read(cleanJson)("rejectedPairDecisionIds"), ujson.Arr())
    assertEquals(
      ujson.read(flaggedJson)("rejectedPairDecisionIds"),
      ujson.Arr.from(RejectedIds.map(ujson.Str(_)))
    )
  }

  test("ResearcherResolution: a positional constructor call written for v1 still compiles") {
    val positional = ResearcherResolution(
      linked.researcherId,
      linked.status,
      linked.mentionIds,
      linked.canonicalLinkIds,
      linked.decisionIds,
      linked.resolutionPolicyVersion,
      linked.provenance
    )
    assertEquals(positional, linked)
  }

  test("ResearcherResolution: a stored researcher-resolution-v1 record reads as not assessed") {
    val v1 = mutate(okAll(Contracts.write(linked))) { js =>
      js.obj.remove("rejectedPairDecisionIds")
      js("provenance")("schemaVersion") = "researcher-resolution-v1"
    }
    val read = okAll(Contracts.read[ResearcherResolution](v1))
    assertEquals(read.rejectedPairDecisionIds, None)
    assertEquals(read.provenance.schemaVersion, "researcher-resolution-v1")
    assert(!read.mergeUncertaintyAssessed)
    assert(!read.isUncertain)
    // a v2 record that omits the key reads the same way (the codec default)
    val v2 = mutate(okAll(Contracts.write(linked)))(_.obj.remove("rejectedPairDecisionIds"))
    assertEquals(okAll(Contracts.read[ResearcherResolution](v2)), linked)
  }

  test("ResearcherResolution: wire negatives (null element, wrong type, unknown key)") {
    val json = okAll(Contracts.write(flagged))
    assert(
      codesOf(
        Contracts.read[ResearcherResolution](
          mutate(json)(_("rejectedPairDecisionIds") = ujson.Arr(ujson.Null))
        )
      ).contains(MISSING_FIELD)
    )
    assert(
      Contracts
        .read[ResearcherResolution](
          mutate(json)(_("rejectedPairDecisionIds") = ujson.Str(Rejected))
        )
        .isLeft
    )
    assertEquals(
      codesOf(Contracts.read[ResearcherResolution](mutate(json)(_("rejectedPairs") = ujson.Arr()))),
      Set(MALFORMED_JSON)
    )
  }

  // ---- ResearcherResolution: validation -----------------------------------------------------------

  test("ResearcherResolution: only a LINKED node carries the field") {
    Seq(Some(Vector.empty[String]), Some(RejectedIds)).foreach { field =>
      bad(
        unresolved.copy(rejectedPairDecisionIds = field),
        INCONSISTENT_RECORD,
        "rejectedPairDecisionIds"
      )
      bad(
        unresolved.copy(
          status = ResearcherResolutionStatus.UNLINKED,
          decisionIds = Vector.empty,
          rejectedPairDecisionIds = field
        ),
        INCONSISTENT_RECORD,
        "rejectedPairDecisionIds"
      )
    }
    valid(unresolved)
  }

  test("ResearcherResolution: decision IDs well formed, ascending, not supporting decisions") {
    bad(
      linked.copy(rejectedPairDecisionIds = Some(Vector("rd-v1:zz"))),
      MALFORMED_ID,
      "rejectedPairDecisionIds[0]"
    )
    bad(
      linked.copy(rejectedPairDecisionIds = Some(RejectedIds.reverse)),
      INCONSISTENT_RECORD,
      "rejectedPairDecisionIds"
    )
    bad(
      linked.copy(rejectedPairDecisionIds = Some(Vector(Rejected, Rejected))),
      INCONSISTENT_RECORD,
      "rejectedPairDecisionIds"
    )
    bad(
      flagged.copy(decisionIds = Vector(Accepted, Rejected).sorted),
      INCONSISTENT_RECORD,
      "rejectedPairDecisionIds"
    )
    valid(flagged.copy(decisionIds = Vector(Accepted)))
  }

  test("ResearcherResolution: a researcher-resolution-v1 record cannot carry the field") {
    Seq(clean, flagged).foreach { r =>
      bad(
        r.copy(provenance = asVersion(r.provenance, "researcher-resolution-v1")),
        INCONSISTENT_RECORD,
        "rejectedPairDecisionIds"
      )
    }
    valid(linked.copy(provenance = asVersion(linked.provenance, "researcher-resolution-v1")))
  }

  test("ResearcherResolution: isUncertain counts a flagged merge as uncertain") {
    assert(flagged.isUncertain)
    assert(flagged.isFlaggedMerge)
    assert(flagged.mergeUncertaintyAssessed)
    assertEquals(
      flagged.uncertaintyReasons,
      Vector(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR)
    )
    // assessed and certain
    assert(!clean.isUncertain)
    assert(!clean.isFlaggedMerge)
    assert(clean.mergeUncertaintyAssessed)
    assertEquals(clean.uncertaintyReasons, Vector.empty[LinkUncertaintyReason])
    // not assessed (v1 input): status-only behaviour, as before
    assert(!linked.isUncertain)
    assert(!linked.mergeUncertaintyAssessed)
    // non-LINKED nodes are uncertain by status, never flagged
    assert(unresolved.isUncertain)
    assert(!unresolved.isFlaggedMerge)
    // the status stays LINKED: a flagged merge is not split and keeps its status
    assertEquals(flagged.status, ResearcherResolutionStatus.LINKED)
    assert(!flagged.status.isUncertain)
  }

  // ---- ResearcherResolution: reference rule from the node's canonical links ------------------------

  test("CanonicalLink: uncertaintyAssessed and rejectedPairDecisionIds") {
    assert(link(M0).uncertaintyAssessed)
    assert(!link(M0, "canonical-link-v1").uncertaintyAssessed)
    assertEquals(link(M0).rejectedPairDecisionIds, Vector.empty[String])
    assertEquals(flaggedLink(M0, RejectedIds).rejectedPairDecisionIds, RejectedIds)
  }

  test("ResearcherResolution.rejectedPairDecisionIdsOf: the field of a LINKED node") {
    import ResearcherResolution.rejectedPairDecisionIdsOf
    // every link canonical-link-v2 and none flagged: assessed, certain
    assertEquals(rejectedPairDecisionIdsOf(Vector(link(M0), link(M1))), Some(Vector.empty))
    // the cluster's links carry the same entry: union, distinct, ascending
    assertEquals(
      rejectedPairDecisionIdsOf(
        Vector(flaggedLink(M1, RejectedIds), flaggedLink(M0, RejectedIds))
      ),
      Some(RejectedIds)
    )
    assertEquals(
      rejectedPairDecisionIdsOf(
        Vector(flaggedLink(M0, Vector(Rejected2)), flaggedLink(M1, Vector(Rejected)))
      ),
      Some(RejectedIds)
    )
    // any canonical-link-v1 link and no flag: not assessed
    assertEquals(rejectedPairDecisionIdsOf(Vector(link(M0, "canonical-link-v1"))), None)
    assertEquals(rejectedPairDecisionIdsOf(Vector(link(M0), link(M1, "canonical-link-v1"))), None)
    // a flag is never hidden by an unassessed sibling
    assertEquals(
      rejectedPairDecisionIdsOf(
        Vector(flaggedLink(M0, RejectedIds), link(M1, "canonical-link-v1"))
      ),
      Some(RejectedIds)
    )
    // no links: not assessed
    assertEquals(rejectedPairDecisionIdsOf(Vector.empty), None)
  }

  // ---- ResearcherUncertainty: wire ----------------------------------------------------------------

  test("ResearcherUncertainty: the three fields default to None, are null, and are last") {
    val json = okAll(Contracts.write(uncertainty))
    val js = ujson.read(json)
    Seq("researcherFlaggedMerge", "flaggedLinkedCoauthorCount", "flaggedLinkedEdgeWeight")
      .foreach(k => assertEquals(js(k), ujson.Null, k))
    assertEquals(
      js.obj.keys.toVector.takeRight(4),
      Vector(
        "provenance",
        "researcherFlaggedMerge",
        "flaggedLinkedCoauthorCount",
        "flaggedLinkedEdgeWeight"
      )
    )
  }

  test("ResearcherUncertainty: assessed records round-trip byte for byte; frozen wire form") {
    Seq(cleanUncertainty, flaggedUncertainty).foreach { u =>
      valid(u)
      val json = okAll(Contracts.write(u))
      assertEquals(okAll(Contracts.read[ResearcherUncertainty](json)), u)
      assertEquals(
        okAll(Contracts.write(okAll(Contracts.read[ResearcherUncertainty](json)))),
        json
      )
      assert(json.contains("\"schemaVersion\":\"researcher-uncertainty-v2\""), json)
    }
    val written: String = okAll(Contracts.write(flaggedUncertainty))
    val js = ujson.read(written)
    assertEquals(js("researcherFlaggedMerge"), ujson.False)
    assertEquals(js("flaggedLinkedCoauthorCount"), ujson.Num(1))
    assertEquals(js("flaggedLinkedEdgeWeight"), ujson.Num(1))
  }

  test("ResearcherUncertainty: a positional constructor call written for v1 still compiles") {
    val u = uncertainty
    val positional = ResearcherUncertainty(
      u.researcherId,
      u.window,
      u.policyVersion,
      u.researcherStatus,
      u.distinctCoauthorCount,
      u.weightedDegree,
      u.unlinkedCoauthorCount,
      u.unresolvedCoauthorCount,
      u.conflictCoauthorCount,
      u.unlinkedEdgeWeight,
      u.unresolvedEdgeWeight,
      u.conflictEdgeWeight,
      u.uncertainCoauthorShare,
      u.uncertainWeightShare,
      u.metricVersion,
      u.provenance
    )
    assertEquals(positional, uncertainty)
  }

  test("ResearcherUncertainty: a stored researcher-uncertainty-v1 record reads as not assessed") {
    val v1 = mutate(okAll(Contracts.write(uncertainty))) { js =>
      Seq("researcherFlaggedMerge", "flaggedLinkedCoauthorCount", "flaggedLinkedEdgeWeight")
        .foreach(js.obj.remove)
      js("provenance")("schemaVersion") = "researcher-uncertainty-v1"
    }
    val read = okAll(Contracts.read[ResearcherUncertainty](v1))
    assertEquals(read.flaggedLinkedCoauthorCount, None)
    assert(!read.mergeUncertaintyAssessed)
    assertEquals(read.uncertainCoauthorCount, 1L)
    assertEquals(read.uncertainEdgeWeight, 2L)
    assert(!read.researcherIsUncertain)
  }

  test("ResearcherUncertainty: a null count is read as not assessed, then refused if partial") {
    val json = okAll(Contracts.write(flaggedUncertainty))
    // one of the three set to null: the other two present, so the record is partial
    val partial = mutate(json)(_("flaggedLinkedEdgeWeight") = ujson.Null)
    assert(codesOf(Contracts.read[ResearcherUncertainty](partial)).contains(INCONSISTENT_RECORD))
  }

  // ---- ResearcherUncertainty: validation ----------------------------------------------------------

  test("ResearcherUncertainty: the three fields are present together or absent together") {
    bad(
      cleanUncertainty.copy(flaggedLinkedEdgeWeight = None),
      INCONSISTENT_RECORD,
      "flaggedLinkedEdgeWeight"
    )
    bad(
      cleanUncertainty.copy(researcherFlaggedMerge = None),
      INCONSISTENT_RECORD,
      "researcherFlaggedMerge"
    )
    bad(
      uncertainty.copy(flaggedLinkedCoauthorCount = Some(0L)),
      INCONSISTENT_RECORD,
      "researcherFlaggedMerge"
    )
  }

  test("ResearcherUncertainty: a researcher-uncertainty-v1 record cannot carry them") {
    bad(
      cleanUncertainty.copy(provenance =
        asVersion(cleanUncertainty.provenance, "researcher-uncertainty-v1")
      ),
      INCONSISTENT_RECORD,
      "flaggedLinkedCoauthorCount"
    )
    valid(
      uncertainty.copy(provenance = asVersion(uncertainty.provenance, "researcher-uncertainty-v1"))
    )
  }

  test("ResearcherUncertainty: only a LINKED researcher can be a flagged merge") {
    valid(cleanUncertainty.copy(researcherFlaggedMerge = Some(true)))
    bad(
      cleanUncertainty.copy(
        researcherStatus = ResearcherResolutionStatus.UNRESOLVED,
        researcherFlaggedMerge = Some(true)
      ),
      INCONSISTENT_RECORD,
      "researcherFlaggedMerge"
    )
    valid(cleanUncertainty.copy(researcherStatus = ResearcherResolutionStatus.UNRESOLVED))
  }

  test("ResearcherUncertainty: flagged count and weight rules") {
    bad(
      flaggedUncertainty.copy(flaggedLinkedCoauthorCount = Some(-1L)),
      INVALID_VALUE,
      "flaggedLinkedCoauthorCount"
    )
    bad(
      flaggedUncertainty.copy(flaggedLinkedEdgeWeight = Some(0L)),
      INCONSISTENT_RECORD,
      "flaggedLinkedEdgeWeight"
    )
    bad(
      cleanUncertainty.copy(flaggedLinkedEdgeWeight = Some(1L)),
      INCONSISTENT_RECORD,
      "flaggedLinkedEdgeWeight"
    )
    // the four uncertain coauthor kinds together are at most C_r, their weights at most W_r
    bad(
      flaggedUncertainty.copy(
        flaggedLinkedCoauthorCount = Some(2L),
        flaggedLinkedEdgeWeight = Some(2L)
      ),
      INCONSISTENT_RECORD,
      "distinctCoauthorCount"
    )
    bad(
      flaggedUncertainty.copy(flaggedLinkedEdgeWeight = Some(2L)),
      INCONSISTENT_RECORD,
      "weightedDegree"
    )
  }

  test("ResearcherUncertainty: the shares count flagged LINKED coauthors as uncertain") {
    // the v1 formula (flagged coauthors left out) is wrong once they are counted
    bad(
      flaggedUncertainty.copy(
        uncertainCoauthorShare = Some(0.5),
        uncertainWeightShare = Some(2.0 / 3.0)
      ),
      INCONSISTENT_RECORD,
      "uncertainCoauthorShare"
    )
    bad(
      flaggedUncertainty.copy(uncertainWeightShare = Some(2.0 / 3.0)),
      INCONSISTENT_RECORD,
      "uncertainWeightShare"
    )
    assertEquals(flaggedUncertainty.uncertainCoauthorCount, 2L)
    assertEquals(flaggedUncertainty.uncertainEdgeWeight, 3L)
    assertEquals(cleanUncertainty.uncertainCoauthorCount, 1L)
  }

  test("ResearcherUncertainty: researcherIsUncertain includes the researcher's own flag") {
    assert(!cleanUncertainty.researcherIsUncertain)
    assert(cleanUncertainty.copy(researcherFlaggedMerge = Some(true)).researcherIsUncertain)
    assert(
      uncertainty.copy(researcherStatus = ResearcherResolutionStatus.CONFLICT).researcherIsUncertain
    )
    assert(cleanUncertainty.mergeUncertaintyAssessed)
    assert(!uncertainty.mergeUncertaintyAssessed)
  }
}
