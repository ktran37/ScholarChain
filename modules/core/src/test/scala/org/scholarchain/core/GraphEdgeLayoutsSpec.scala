package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** P7-WO-01b: the HAS_TOPIC and AFFILIATED_WITH Neptune CSV layouts, the `AffiliationEdge` record
  * (`affiliation-edge-v1`), and code review P7-WO-01 round 2 findings 1 (value ranges in
  * `validateFile`) and 2 (control characters at the edge of a value are quoted).
  *
  * The `ge-v1` literals were computed by an independent Python implementation of `Hashing.hash32`
  * and `StableIds.graphEdgeId` (the same code reproduces the AUTHORED literal of `NeptuneCsvSpec`).
  */
class GraphEdgeLayoutsSpec extends FunSuite with TestSupport {
  import Fixtures.*
  import AnalyticsFixtures.Policy
  import NeptuneCsv.*

  private val HasTopicId = "ge-v1:92d54f7200b862e02e468cb893e3a4a1"
  private val HasTopicDblpId = "ge-v1:c4089a872f3d520d772f9629574b23fc"
  private val AffEnrichmentId = "ge-v1:9f9af33e4114bff540e1d95d41e29a7a"
  private val AffLastKnownId = "ge-v1:14b2c8f511e2fb7afd1b570c59309546"
  private val AffResearcherId = "ge-v1:9417f93b0771c028127671c5125ea73e"

  private val Inst = "openalex:I456"
  private val Ror = "ror:02mhbdp94"
  private val LinkWork = "openalex:W123"
  private val LinkTopic = "openalex:T789"
  private val EnrichmentKey = "author-enrichment/openalex/A123"

  private val link: WorkTopicLink = workTopicLink

  /** From `authorEnrichment.affiliations(0)`: openalex:I456 with years 2018 and 2019. */
  private val fromHistory: AffiliationEdge = AffiliationEdge(
    edgeId = AffEnrichmentId,
    researcherId = A,
    institutionId = Inst,
    basis = AffiliationBasis.AUTHOR_ENRICHMENT,
    source = Some(SourceType.OPENALEX),
    sourceAuthorId = Some("A123"),
    inAffiliationHistory = true,
    lastKnown = false,
    years = Vector(2018, 2019),
    policyVersion = Policy,
    provenance = derivedProv(SchemaVersions.AffiliationEdge, "affiliations/1"),
    // A = openalex:A123 is the author's own ID: a canonical-ID join.
    researcherJoin = Some(ResearcherJoin.CANONICAL_ID.wire)
  )

  /** From `authorEnrichment.institutionIds` (last known): ror:02mhbdp94, no years. */
  private val fromLastKnown: AffiliationEdge = fromHistory.copy(
    edgeId = AffLastKnownId,
    institutionId = Ror,
    inAffiliationHistory = false,
    lastKnown = true,
    years = Vector.empty
  )

  /** From `researcher.affiliationIds`: openalex:I456, no source, no years. */
  private val fromResearcher: AffiliationEdge = fromHistory.copy(
    edgeId = AffResearcherId,
    basis = AffiliationBasis.RESEARCHER_RECORD,
    source = None,
    sourceAuthorId = None,
    inAffiliationHistory = false,
    years = Vector.empty,
    researcherJoin = None
  )

  private val D0 = "rd-v1:00000000000000000000000000000000"
  private val LinkId = AnalyticsFixtures.LinkId
  private val DecisionId = AnalyticsFixtures.DecisionId

  /** The same enrichment joined to researcher B (an ORCID researcher, so not the author's own ID)
    * through the graph mention M0, its identity link and the decision behind it.
    */
  private val fromMention: AffiliationEdge = fromHistory.copy(
    edgeId = StableIds.affiliatedWithEdgeId(B, Inst, EnrichmentKey, Policy).toOption.get,
    researcherId = B,
    researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire),
    joinMentionId = Some(M0),
    joinLinkId = Some(LinkId),
    joinDecisionIds = Vector(DecisionId)
  )

  /** The column index of an AFFILIATED_WITH column by name. */
  private def ix(column: String): Int = {
    val i = AffiliatedWithEdges.columnNames.indexOf(column)
    assert(i >= 0, column)
    i
  }

  /** The cells with the named AFFILIATED_WITH columns replaced. */
  private def set(cells: Vector[String], kv: (String, String)*): Vector[String] =
    kv.foldLeft(cells)((cs, p) => cs.updated(ix(p._1), p._2))

  private def has(vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(x => x.code == code && x.path == path),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def left[A](result: Either[Vector[Violation], A], code: ViolationCode, path: String) =
    result match {
      case Left(vs) => has(vs, code, path)
      case Right(a) => fail(s"expected $code at '$path', got: $a")
    }

  private def valid[T](x: T)(using Validator[T]): Unit =
    assertEquals(summon[Validator[T]].validate(x), Vector.empty[Violation])

  private def bad[T: ScholarPickler.ReadWriter](x: T, code: ViolationCode, path: String)(using
      Validator[T]
  ): Unit = {
    has(summon[Validator[T]].validate(x), code, path)
    assert(Contracts.write(x).isLeft, s"Contracts.write accepted an invalid record: $x")
  }

  /** Refused with `code` at `path` by the validator, by `Contracts.write`, and by `Contracts.read`
    * of the record's unvalidated JSON (repair 02 step C: the record contract on all three paths).
    */
  private def refused(e: AffiliationEdge, code: ViolationCode, path: String): Unit = {
    has(AffiliationEdge.validator.validate(e), code, path)
    left(Contracts.write(e), code, path)
    left(Contracts.read[AffiliationEdge](ScholarPickler.write(e)), code, path)
  }

  private def file(layout: NeptuneCsvLayout, rows: String*): String =
    (layout.headerLine +: rows).map(_ + LineTerminator).mkString

  private def cellsOf(row: String): Vector[String] = okAll(parse(row).left.map(Vector(_))).head
  private def joined(cells: Vector[String]): String = cells.map(field).mkString(",")

  // ---- AffiliationEdge record ----------------------------------------------------------------

  test(
    "AffiliationEdge: the three bases are valid and round-trip through Contracts byte for byte"
  ) {
    Vector(fromHistory, fromLastKnown, fromResearcher, fromMention).foreach { e =>
      valid(e)
      val json = okAll(Contracts.write(e))
      assertEquals(Contracts.read[AffiliationEdge](json), Right(e))
      assertEquals(okAll(Contracts.write(okAll(Contracts.read[AffiliationEdge](json)))), json)
      assert(json.contains("\"schemaVersion\":\"affiliation-edge-v1\""), json)
    }
    val json = okAll(Contracts.write(fromHistory))
    assert(json.contains("\"basis\":\"AUTHOR_ENRICHMENT\""), json)
    assert(json.contains("\"source\":\"openalex\""), json)
    assert(json.contains("\"years\":[2018,2019]"), json)
  }

  test("AffiliationEdge: the record carries what the source records state, nothing more") {
    // Built from the core fixtures exactly as the scaladoc says.
    val aff = authorEnrichment.affiliations.head
    assertEquals(fromHistory.institutionId, aff.institutionId)
    assertEquals(fromHistory.years, aff.years)
    assertEquals(fromHistory.sourceAuthorId, Some(authorEnrichment.sourceAuthorId))
    assertEquals(fromHistory.source, Some(authorEnrichment.source))
    assert(!authorEnrichment.institutionIds.contains(fromHistory.institutionId))
    assertEquals(authorEnrichment.institutionIds, Vector(fromLastKnown.institutionId))
    assert(!authorEnrichment.affiliations.exists(_.institutionId == fromLastKnown.institutionId))
    assertEquals(researcher.affiliationIds, Vector(fromResearcher.institutionId))
    assertEquals(fromHistory.firstYear, Some(2018))
    assertEquals(fromHistory.lastYear, Some(2019))
    assertEquals(fromLastKnown.firstYear, None)
    assertEquals(fromLastKnown.lastYear, None)
  }

  test("AffiliationEdge: source-evidence pointer and edge ID are stable and documented") {
    assertEquals(fromHistory.sourceEvidence, Some(EnrichmentKey))
    assertEquals(fromResearcher.sourceEvidence, Some(s"researcher/$A"))
    assertEquals(
      ok(StableIds.affiliatedWithEdgeId(A, Inst, EnrichmentKey, Policy)),
      AffEnrichmentId
    )
    assertEquals(
      ok(
        StableIds.graphEdgeId(GraphEdgeType.AFFILIATED_WITH, A, Inst, Policy, Seq(EnrichmentKey))
      ),
      AffEnrichmentId
    )
    assertEquals(ok(StableIds.affiliatedWithEdgeId(A, Ror, EnrichmentKey, Policy)), AffLastKnownId)
    assertEquals(
      ok(StableIds.affiliatedWithEdgeId(A, Inst, s"researcher/$A", Policy)),
      AffResearcherId
    )
    // The author key is percent-encoded: no comma reaches the pointer.
    val commaKey = AffiliationEdge.sourceEvidenceKey(
      AffiliationBasis.AUTHOR_ENRICHMENT,
      A,
      Some(SourceType.ORCID),
      Some("a,b")
    )
    assertEquals(commaKey, Some("author-enrichment/orcid/a%2Cb"))
    // Inconsistent basis fields give no pointer.
    assertEquals(
      AffiliationEdge.sourceEvidenceKey(AffiliationBasis.AUTHOR_ENRICHMENT, A, None, Some("A1")),
      None
    )
    assertEquals(
      AffiliationEdge
        .sourceEvidenceKey(AffiliationBasis.RESEARCHER_RECORD, A, Some(SourceType.OPENALEX), None),
      None
    )
    assertEquals(
      codeOf(StableIds.affiliatedWithEdgeId(W, Inst, EnrichmentKey, Policy)),
      MALFORMED_ID
    )
    assertEquals(
      codeOf(StableIds.affiliatedWithEdgeId(A, LinkTopic, EnrichmentKey, Policy)),
      MALFORMED_ID
    )
    assertEquals(codeOf(StableIds.affiliatedWithEdgeId(A, Inst, " ", Policy)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.affiliatedWithEdgeId(A, Inst, EnrichmentKey, " ")), MALFORMED_ID)
  }

  test("AffiliationEdge: identity, endpoint, and provenance negatives") {
    bad(fromHistory.copy(edgeId = AffLastKnownId), MALFORMED_ID, "edgeId")
    bad(fromHistory.copy(edgeId = "ge-v1:x"), MALFORMED_ID, "edgeId")
    bad(fromHistory.copy(edgeId = CoauthorEdgeId), MALFORMED_ID, "edgeId")
    bad(fromHistory.copy(policyVersion = "coauthor-v2"), MALFORMED_ID, "edgeId")
    bad(fromHistory.copy(policyVersion = " "), INVALID_VALUE, "policyVersion")
    bad(fromHistory.copy(researcherId = W), MALFORMED_ID, "researcherId")
    bad(fromHistory.copy(institutionId = LinkTopic), MALFORMED_ID, "institutionId")
    bad(fromHistory.copy(basis = null), MISSING_FIELD, "basis")
    bad(
      fromHistory.copy(provenance = derivedProv(SchemaVersions.GraphEdge)),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
    bad(fromHistory.copy(provenance = null), MISSING_PROVENANCE, "provenance")
    // A pointer longer than an ID part allows cannot be hashed: refused, never passed unchecked.
    val long = fromHistory.copy(source = Some(SourceType.ORCID), sourceAuthorId = Some("x" * 600))
    bad(long, MALFORMED_ID, "edgeId")
  }

  test("AffiliationEdge: AUTHOR_ENRICHMENT basis rules") {
    bad(fromHistory.copy(source = None), MISSING_FIELD, "source")
    bad(fromHistory.copy(source = Some(SourceType.DERIVED)), INVALID_VALUE, "source")
    bad(fromHistory.copy(sourceAuthorId = None), MISSING_FIELD, "sourceAuthorId")
    bad(fromHistory.copy(sourceAuthorId = Some(" ")), INVALID_VALUE, "sourceAuthorId")
    bad(fromHistory.copy(sourceAuthorId = Some("W123")), MALFORMED_ID, "sourceAuthorId")
    bad(
      fromHistory.copy(sourceAuthorId = Some("A1" + 0xd800.toChar)),
      INVALID_VALUE,
      "sourceAuthorId"
    )
    bad(
      fromHistory.copy(inAffiliationHistory = false, years = Vector.empty),
      INCONSISTENT_RECORD,
      "inAffiliationHistory"
    )
    bad(fromLastKnown.copy(years = Vector(2020)), INCONSISTENT_RECORD, "years")
    bad(fromHistory.copy(years = Vector(2019, 2018)), INCONSISTENT_RECORD, "years")
    bad(fromHistory.copy(years = Vector(2018, 2018)), INCONSISTENT_RECORD, "years")
    bad(fromHistory.copy(years = Vector(999, 2018)), INVALID_TIME_WINDOW, "years[0]")
    // Another source with its own author key is valid when its edge ID matches (joined through a
    // mention mapping: an ORCID author ID is not a researcher ID).
    val orcidKey = "author-enrichment/orcid/0000-0002-1825-0097"
    val other = fromLastKnown.copy(
      edgeId = ok(StableIds.affiliatedWithEdgeId(A, Ror, orcidKey, Policy)),
      source = Some(SourceType.ORCID),
      sourceAuthorId = Some("0000-0002-1825-0097"),
      researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire),
      joinMentionId = Some(M0),
      joinLinkId = Some(LinkId),
      joinDecisionIds = Vector(DecisionId)
    )
    valid(other)
    assertEquals(other.sourceEvidence, Some(orcidKey))
    // An enrichment that lists the institution in both places is one edge.
    valid(fromHistory.copy(lastKnown = true))
  }

  test("AffiliationEdge: RESEARCHER_RECORD basis carries no source, flags, or years") {
    bad(fromResearcher.copy(source = Some(SourceType.OPENALEX)), INCONSISTENT_RECORD, "source")
    bad(fromResearcher.copy(sourceAuthorId = Some("A123")), INCONSISTENT_RECORD, "sourceAuthorId")
    bad(
      fromResearcher.copy(inAffiliationHistory = true),
      INCONSISTENT_RECORD,
      "inAffiliationHistory"
    )
    bad(fromResearcher.copy(lastKnown = true), INCONSISTENT_RECORD, "lastKnown")
    bad(fromResearcher.copy(years = Vector(2020)), INCONSISTENT_RECORD, "years")
  }

  // ---- join basis (review P7-WO-02 round 4 finding 2) ----------------------------------------

  test("AffiliationEdge join basis: both joins round-trip and carry their fields on the wire") {
    val canonicalJson = okAll(Contracts.write(fromHistory))
    assert(
      canonicalJson.endsWith(
        "\"researcherJoin\":\"CANONICAL_ID\",\"joinMentionId\":null,\"joinLinkId\":null," +
          "\"joinDecisionIds\":[]}"
      ),
      canonicalJson
    )
    val mentionJson = okAll(Contracts.write(fromMention))
    assert(
      mentionJson.endsWith(
        s"\"researcherJoin\":\"MENTION_MAPPING\",\"joinMentionId\":\"$M0\"," +
          s"\"joinLinkId\":\"$LinkId\",\"joinDecisionIds\":[\"$DecisionId\"]}"
      ),
      mentionJson
    )
    val two = fromMention.copy(joinDecisionIds = Vector(D0, DecisionId))
    valid(two)
    val twoJson = okAll(Contracts.write(two))
    assertEquals(Contracts.read[AffiliationEdge](twoJson), Right(two))
    assertEquals(okAll(Contracts.write(okAll(Contracts.read[AffiliationEdge](twoJson)))), twoJson)
    // The join basis is not part of the edge ID: one fact has one ID whatever its join, and the
    // existing ID literal (independently computed in P7-WO-01b) is unchanged.
    assertEquals(
      fromMention.edgeId,
      ok(StableIds.affiliatedWithEdgeId(B, Inst, EnrichmentKey, Policy))
    )
    assertEquals(fromHistory.edgeId, AffEnrichmentId)
  }

  test("AffiliationEdge join basis: researcherJoin is required for AUTHOR_ENRICHMENT (step C)") {
    // No join basis: refused at researcherJoin by the validator, Contracts.write and Contracts.read,
    // for both joins' edges with their mapping fields removed.
    val unjoinedMention = fromMention.copy(
      researcherJoin = None,
      joinMentionId = None,
      joinLinkId = None,
      joinDecisionIds = Vector.empty
    )
    Vector(fromHistory, fromLastKnown, unjoinedMention).map(_.copy(researcherJoin = None)).foreach {
      e =>
        refused(e, MISSING_FIELD, "researcherJoin")
        assert(ScholarPickler.write(e).contains("\"researcherJoin\":null"))
    }
    // The violation is the only one: the rest of the record is valid.
    assertEquals(
      AffiliationEdge.validator.validate(fromHistory.copy(researcherJoin = None)).map(_.path),
      Vector("researcherJoin")
    )
    // A record written before the join basis existed (no join keys) reads as no join, so an
    // AUTHOR_ENRICHMENT edge in that form is refused (the transition rule is gone).
    val canonicalJson = okAll(Contracts.write(fromHistory))
    val legacy = canonicalJson.replace(
      ",\"researcherJoin\":\"CANONICAL_ID\",\"joinMentionId\":null,\"joinLinkId\":null," +
        "\"joinDecisionIds\":[]",
      ""
    )
    assert(!legacy.contains("researcherJoin"), legacy)
    left(Contracts.read[AffiliationEdge](legacy), MISSING_FIELD, "researcherJoin")
    assertEquals(
      Contracts.parse[AffiliationEdge](legacy),
      Right(fromHistory.copy(researcherJoin = None))
    )
    // An ORCID enrichment author ID is never a researcher ID, so the edge is valid only with
    // MENTION_MAPPING: no join and CANONICAL_ID are both refused.
    val orcidKey = "author-enrichment/orcid/0000-0002-1825-0097"
    val orcid = fromMention.copy(
      source = Some(SourceType.ORCID),
      sourceAuthorId = Some("0000-0002-1825-0097"),
      edgeId = ok(StableIds.affiliatedWithEdgeId(B, Inst, orcidKey, Policy))
    )
    valid(orcid)
    assertEquals(Contracts.read[AffiliationEdge](okAll(Contracts.write(orcid))), Right(orcid))
    refused(orcid.copy(researcherJoin = None), MISSING_FIELD, "researcherJoin")
    refused(
      unjoinedMention
        .copy(edgeId = orcid.edgeId, source = orcid.source, sourceAuthorId = orcid.sourceAuthorId),
      MISSING_FIELD,
      "researcherJoin"
    )
    refused(
      orcid.copy(
        researcherJoin = Some(ResearcherJoin.CANONICAL_ID.wire),
        joinMentionId = None,
        joinLinkId = None,
        joinDecisionIds = Vector.empty
      ),
      INCONSISTENT_RECORD,
      "researcherJoin"
    )
    // A null join is refused too (Contracts report the JSON null first).
    has(
      AffiliationEdge.validator.validate(fromHistory.copy(researcherJoin = Some(null))),
      MISSING_FIELD,
      "researcherJoin"
    )
  }

  test("AffiliationEdge join basis: RESEARCHER_RECORD with no join stays valid (step C)") {
    valid(fromResearcher)
    assertEquals(fromResearcher.researcherJoin, None)
    val json = okAll(Contracts.write(fromResearcher))
    assert(json.contains("\"researcherJoin\":null"), json)
    assertEquals(Contracts.read[AffiliationEdge](json), Right(fromResearcher))
    // Also in the form written before the join basis existed.
    val legacy = json.replace(
      ",\"researcherJoin\":null,\"joinMentionId\":null,\"joinLinkId\":null,\"joinDecisionIds\":[]",
      ""
    )
    assert(!legacy.contains("researcherJoin"), legacy)
    assertEquals(Contracts.read[AffiliationEdge](legacy), Right(fromResearcher))
    // The renderer and the file check accept its row with every join column empty.
    val row = okAll(affiliatedWithRow(fromResearcher))
    Vector("researcherJoin", "joinMentionId", "joinLinkId", "joinDecisionIds").foreach(c =>
      assertEquals(cellsOf(row)(ix(c)), "", c)
    )
    val l = AffiliatedWithEdges
    assertEquals(validateFile(l, file(l, row), Policy), Right(1L))
  }

  test(
    "AffiliationEdge join basis: with no usable researcherJoin the join fields are still checked"
  ) {
    // Review round 5 NIT 6: absent, null and unknown researcherJoin still report the format of the
    // join fields that are present (whether they belong cannot be decided without the basis).
    val joins = Vector(None, Some(null), Some("LINK"))
    val firstCode = Vector(MISSING_FIELD, MISSING_FIELD, INVALID_VALUE)
    joins.zip(firstCode).foreach { (j, code) =>
      val base = fromMention.copy(researcherJoin = j)
      val vs = AffiliationEdge.validator.validate(base)
      has(vs, code, "researcherJoin")
      // Well-formed mapping fields add nothing.
      assertEquals(vs.map(_.path), Vector("researcherJoin"), s"$j")
      has(
        AffiliationEdge.validator.validate(base.copy(joinMentionId = Some(W))),
        MALFORMED_ID,
        "joinMentionId"
      )
      has(
        AffiliationEdge.validator.validate(base.copy(joinLinkId = Some(DecisionId))),
        MALFORMED_ID,
        "joinLinkId"
      )
      has(
        AffiliationEdge.validator.validate(base.copy(joinDecisionIds = Vector(LinkId))),
        MALFORMED_ID,
        "joinDecisionIds[0]"
      )
      has(
        AffiliationEdge.validator.validate(base.copy(joinDecisionIds = Vector(DecisionId, D0))),
        INCONSISTENT_RECORD,
        "joinDecisionIds"
      )
      // A null decision ID is reported as malformed, not thrown on by the order check.
      has(
        AffiliationEdge.validator.validate(base.copy(joinDecisionIds = Vector(DecisionId, null))),
        MALFORMED_ID,
        "joinDecisionIds[1]"
      )
    }
    // The same null-safety holds for a MENTION_MAPPING edge.
    has(
      AffiliationEdge.validator.validate(fromMention.copy(joinDecisionIds = Vector(null, D0))),
      MALFORMED_ID,
      "joinDecisionIds[0]"
    )
  }

  test("AffiliationEdge join basis: a null decision ID does not skip the order of the others") {
    // Review round 7 NIT 2: the null is malformed, and the non-null elements are still compared.
    val joins = Vector(Some(ResearcherJoin.MENTION_MAPPING.wire), None, Some(null), Some("LINK"))
    joins.foreach { j =>
      val base = fromMention.copy(researcherJoin = j)
      val descending = AffiliationEdge.validator.validate(
        base.copy(joinDecisionIds = Vector(DecisionId, null, D0))
      )
      has(descending, MALFORMED_ID, "joinDecisionIds[1]")
      has(descending, INCONSISTENT_RECORD, "joinDecisionIds")
      has(
        AffiliationEdge.validator.validate(base.copy(joinDecisionIds = Vector(D0, null, D0))),
        INCONSISTENT_RECORD,
        "joinDecisionIds"
      )
      // Ascending non-null elements: only the null is reported at the list.
      val ascendingIds = Vector(D0, null, DecisionId)
      val ascending = AffiliationEdge.validator.validate(base.copy(joinDecisionIds = ascendingIds))
      has(ascending, MALFORMED_ID, "joinDecisionIds[1]")
      assert(
        !ascending.exists(x => x.code == INCONSISTENT_RECORD && x.path == "joinDecisionIds"),
        s"$j: ${ascending.mkString("; ")}"
      )
    }
  }

  test("AffiliationEdge join basis: a null joinDecisionIds list is MISSING_FIELD, not a throw") {
    // Review round 7 NIT 3: a direct validator call with the list itself null.
    val cases = Vector(
      fromMention, // MENTION_MAPPING: the list is required; reported once, not twice
      fromHistory, // CANONICAL_ID: the list must be empty
      fromResearcher, // RESEARCHER_RECORD: the list must be empty
      fromMention.copy(researcherJoin = None) // no join basis
    )
    cases.foreach { e =>
      val vs = AffiliationEdge.validator.validate(e.copy(joinDecisionIds = null))
      val atList = vs.filter(_.path == "joinDecisionIds")
      assertEquals(atList.map(_.code), Vector(MISSING_FIELD), vs.mkString("; "))
      assert(atList.head.message.contains("must not be null"), atList.head.message)
      // The other rules still run: the same violations as for an empty list at every other path.
      val asEmpty = AffiliationEdge.validator.validate(e.copy(joinDecisionIds = Vector.empty))
      assertEquals(
        vs.filterNot(_.path == "joinDecisionIds"),
        asEmpty.filterNot(_.path == "joinDecisionIds")
      )
    }
    // A well-formed MENTION_MAPPING edge with a null list is refused only at the list.
    assertEquals(
      AffiliationEdge.validator.validate(fromMention.copy(joinDecisionIds = null)).map(_.path),
      Vector("joinDecisionIds")
    )
  }

  test("AffiliationEdge join basis: CANONICAL_ID rules") {
    // The researcher must be the author's own ID, which exists only for an OpenAlex author.
    val notOwn = fromHistory.copy(
      researcherId = B,
      edgeId = ok(StableIds.affiliatedWithEdgeId(B, Inst, EnrichmentKey, Policy))
    )
    bad(notOwn, INCONSISTENT_RECORD, "researcherJoin")
    val orcidKey = "author-enrichment/orcid/0000-0002-1825-0097"
    val orcid = fromHistory.copy(
      researcherId = B,
      source = Some(SourceType.ORCID),
      sourceAuthorId = Some("0000-0002-1825-0097"),
      edgeId = ok(StableIds.affiliatedWithEdgeId(B, Inst, orcidKey, Policy))
    )
    bad(orcid, INCONSISTENT_RECORD, "researcherJoin")
    // Dropping the join does not make it valid: AUTHOR_ENRICHMENT needs a basis.
    refused(orcid.copy(researcherJoin = None), MISSING_FIELD, "researcherJoin")
    // No mention, link or decision.
    bad(fromHistory.copy(joinMentionId = Some(M0)), INCONSISTENT_RECORD, "joinMentionId")
    bad(fromHistory.copy(joinLinkId = Some(LinkId)), INCONSISTENT_RECORD, "joinLinkId")
    bad(
      fromHistory.copy(joinDecisionIds = Vector(DecisionId)),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
  }

  test("AffiliationEdge join basis: MENTION_MAPPING rules") {
    valid(fromMention)
    bad(fromMention.copy(joinMentionId = None), MISSING_FIELD, "joinMentionId")
    bad(fromMention.copy(joinMentionId = Some(W)), MALFORMED_ID, "joinMentionId")
    bad(fromMention.copy(joinMentionId = Some(" ")), MALFORMED_ID, "joinMentionId")
    bad(fromMention.copy(joinLinkId = None), MISSING_FIELD, "joinLinkId")
    bad(fromMention.copy(joinLinkId = Some(DecisionId)), MALFORMED_ID, "joinLinkId")
    bad(fromMention.copy(joinDecisionIds = Vector.empty), MISSING_FIELD, "joinDecisionIds")
    bad(fromMention.copy(joinDecisionIds = Vector(LinkId)), MALFORMED_ID, "joinDecisionIds[0]")
    bad(
      fromMention.copy(joinDecisionIds = Vector(DecisionId, D0)),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    bad(
      fromMention.copy(joinDecisionIds = Vector(DecisionId, DecisionId)),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    // A canonical match takes precedence: a mention mapping to the author's own ID is refused.
    val ownId = fromMention.copy(researcherId = A, edgeId = AffEnrichmentId)
    bad(ownId, INCONSISTENT_RECORD, "researcherJoin")
    // Without a join the record is refused at researcherJoin, whatever mapping fields it has
    // (step C: no transition acceptance). With RESEARCHER_RECORD no mapping field may be present.
    val noJoin = fromHistory.copy(researcherJoin = None)
    refused(noJoin.copy(joinMentionId = Some(M0)), MISSING_FIELD, "researcherJoin")
    refused(noJoin.copy(joinLinkId = Some(LinkId)), MISSING_FIELD, "researcherJoin")
    refused(noJoin.copy(joinDecisionIds = Vector(DecisionId)), MISSING_FIELD, "researcherJoin")
    refused(
      fromMention.copy(researcherJoin = None),
      MISSING_FIELD,
      "researcherJoin"
    )
    bad(
      fromResearcher.copy(researcherJoin = Some(ResearcherJoin.CANONICAL_ID.wire)),
      INCONSISTENT_RECORD,
      "researcherJoin"
    )
    bad(
      fromResearcher.copy(researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire)),
      INCONSISTENT_RECORD,
      "researcherJoin"
    )
    bad(fromResearcher.copy(joinMentionId = Some(M0)), INCONSISTENT_RECORD, "joinMentionId")
    bad(fromResearcher.copy(joinLinkId = Some(LinkId)), INCONSISTENT_RECORD, "joinLinkId")
    bad(
      fromResearcher.copy(joinDecisionIds = Vector(DecisionId)),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    // A null join is refused by the validator and by Contracts.write.
    bad(fromHistory.copy(researcherJoin = Some(null)), MISSING_FIELD, "researcherJoin")
  }

  test("AffiliationEdge.canonicalResearcherId: an OpenAlex author ID only") {
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.OPENALEX, "A123"), Some(A))
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.OPENALEX, "W123"), None)
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.OPENALEX, null), None)
    assertEquals(
      AffiliationEdge.canonicalResearcherId(SourceType.ORCID, "0000-0002-1825-0097"),
      None
    )
    assertEquals(AffiliationEdge.canonicalResearcherId(SourceType.DBLP, "A123"), None)
  }

  test("enum ResearcherJoin: wire values are frozen and an unknown one is rejected") {
    assertEquals(
      ResearcherJoin.values.toSeq.map(j => ujson.read(ScholarPickler.write(j)).str),
      Seq("CANONICAL_ID", "MENTION_MAPPING")
    )
    assertEquals(ResearcherJoin.values.toSeq.map(_.wire), Seq("CANONICAL_ID", "MENTION_MAPPING"))
    assertEquals(ResearcherJoin.fromWire("MENTION_MAPPING"), Some(ResearcherJoin.MENTION_MAPPING))
    assertEquals(ResearcherJoin.fromWire("mention_mapping"), None)
    assertEquals(ResearcherJoin.fromWire(null), None)
    assertEquals(fromMention.join, Some(ResearcherJoin.MENTION_MAPPING))
    assertEquals(fromResearcher.join, None)
    // The record field holds the wire value; any other string is refused by the validator, so
    // Contracts.read and Contracts.write refuse it too.
    bad(fromMention.copy(researcherJoin = Some("LINK")), INVALID_VALUE, "researcherJoin")
    bad(fromHistory.copy(researcherJoin = Some("canonical_id")), INVALID_VALUE, "researcherJoin")
    bad(fromHistory.copy(researcherJoin = Some("")), INVALID_VALUE, "researcherJoin")
    val json = okAll(Contracts.write(fromMention)).replace("\"MENTION_MAPPING\"", "\"LINK\"")
    assert(codesOf(Contracts.read[AffiliationEdge](json)).contains(INVALID_VALUE))
  }

  test("enum AffiliationBasis: wire values are frozen and an unknown one is rejected") {
    assertEquals(
      AffiliationBasis.values.toSeq.map(b => ujson.read(ScholarPickler.write(b)).str),
      Seq("AUTHOR_ENRICHMENT", "RESEARCHER_RECORD")
    )
    val json = okAll(Contracts.write(fromHistory)).replace("\"AUTHOR_ENRICHMENT\"", "\"OTHER\"")
    assert(codesOf(Contracts.read[AffiliationEdge](json)).contains(UNKNOWN_ENUM_VALUE))
    val noBasis =
      okAll(Contracts.write(fromHistory)).replace("\"basis\":\"AUTHOR_ENRICHMENT\",", "")
    assert(codesOf(Contracts.read[AffiliationEdge](noBasis)).contains(MISSING_FIELD))
  }

  test("affiliation-edge-v1 is a graph-edge record version: outside all, inside allKnown") {
    val v = SchemaVersions.AffiliationEdge
    assertEquals(v.current, "affiliation-edge-v1")
    assertEquals(SchemaVersions.graphEdges, Vector(v))
    assert(!SchemaVersions.all.contains(v))
    assert(!SchemaVersions.analytics.contains(v) && !SchemaVersions.resolution.contains(v))
    assert(SchemaVersions.allKnown.contains(v))
    assert(ManifestCheck.knownSchema(v.current))
    assertEquals(SchemaVersions.all.size, 23)
    assertEquals(SchemaVersions.analytics.size, 22)
    val currents = SchemaVersions.allKnown.map(_.current)
    assertEquals(currents.distinct.size, currents.size)
    valid(derivedProv(v))
  }

  // ---- HAS_TOPIC layout ------------------------------------------------------------------------

  test("HAS_TOPIC: header, row from WorkTopicLink, and :ID from StableIds.hasTopicEdgeId") {
    assertEquals(
      HasTopicEdges.headerLine,
      ":ID,:START_ID,:END_ID,:TYPE,score:Double,rank:Int,source:String,policyVersion:String," +
        "runId:String"
    )
    assertEquals(HasTopicEdges.recordSchemaVersion, "work-topic-link-v1")
    assertEquals(
      ok(StableIds.hasTopicEdgeId(LinkWork, LinkTopic, SourceType.OPENALEX, Policy)),
      HasTopicId
    )
    assertEquals(
      ok(
        StableIds.graphEdgeId(
          GraphEdgeType.HAS_TOPIC,
          LinkWork,
          LinkTopic,
          Policy,
          Seq(LinkWork, "openalex")
        )
      ),
      HasTopicId
    )
    assertEquals(
      hasTopicRow(link, Policy),
      Right(s"$HasTopicId,$LinkWork,$LinkTopic,HAS_TOPIC,0.9995,0,openalex,$Policy,$RunId")
    )
    // The same pair from another source is another relationship.
    val dblp = link.copy(provenance = link.provenance.copy(sourceDataset = SourceType.DBLP))
    assertEquals(okAll(hasTopicRow(dblp, Policy)).takeWhile(_ != ','), HasTopicDblpId)
    assertNotEquals(HasTopicDblpId, HasTopicId)
    // Absent score and rank are empty fields.
    val bare = okAll(hasTopicRow(link.copy(score = None, rank = None), Policy))
    assertEquals(cellsOf(bare).slice(4, 6), Vector("", ""))
    assertEquals(validateFile(HasTopicEdges, file(HasTopicEdges, bare), Policy), Right(1L))
    assertEquals(
      validateFile(
        HasTopicEdges,
        file(HasTopicEdges, okAll(hasTopicRow(link, Policy)), okAll(hasTopicRow(dblp, Policy))),
        Policy
      ),
      Right(2L)
    )
  }

  test("HAS_TOPIC: renderer refuses an invalid link and a blank policy at their own paths") {
    left(hasTopicRow(link.copy(score = Some(1.5)), Policy), INVALID_CONFIDENCE, "score")
    left(hasTopicRow(link.copy(rank = Some(-1)), Policy), INVALID_VALUE, "rank")
    left(hasTopicRow(link.copy(topicId = Inst), Policy), MALFORMED_ID, "topicId")
    left(hasTopicRow(link, " "), MALFORMED_ID, "graphPolicyVersion")
    assertEquals(hasTopicEdgeIdOf(link, Policy), Right(HasTopicId))
    assertEquals(hasTopicEdgeIdOf(link.copy(workId = A), Policy).left.map(_.path), Left("workId"))
    assertEquals(codeOf(StableIds.hasTopicEdgeId(LinkWork, LinkTopic, null, Policy)), MALFORMED_ID)
  }

  test("HAS_TOPIC rows: :ID recomputed, run policy, endpoint kinds, source, ranges, duplicates") {
    val l = HasTopicEdges
    val row = okAll(hasTopicRow(link, Policy))
    val cells = cellsOf(row)
    def check(cs: Vector[String], policy: String = Policy) =
      validateFile(l, file(l, joined(cs)), policy)
    def no(cs: Vector[String], code: ViolationCode, column: String, policy: String = Policy) =
      left(check(cs, policy), code, s"record[1].$column")
    assertEquals(check(cells), Right(1L))
    // Wrong :ID: another valid ge-v1 ID, the other source's ID, a coauthor edge ID.
    no(cells.updated(0, AffEnrichmentId), MALFORMED_ID, ":ID")
    no(cells.updated(0, HasTopicDblpId), MALFORMED_ID, ":ID")
    no(cells.updated(0, CoauthorEdgeId), MALFORMED_ID, ":ID")
    no(cells.updated(6, "dblp"), MALFORMED_ID, ":ID")
    // Wrong policy: in the row (ID no longer matches) or against the run.
    no(cells.updated(7, "coauthor-v2"), MALFORMED_ID, ":ID")
    no(cells.updated(7, "coauthor-v2"), INCONSISTENT_RECORD, "policyVersion")
    no(cells, INCONSISTENT_RECORD, "policyVersion", "coauthor-v2")
    val v2 = cells
      .updated(
        0,
        ok(StableIds.hasTopicEdgeId(LinkWork, LinkTopic, SourceType.OPENALEX, "coauthor-v2"))
      )
      .updated(7, "coauthor-v2")
    assertEquals(check(v2, "coauthor-v2"), Right(1L))
    no(v2, INCONSISTENT_RECORD, "policyVersion")
    // Endpoint of the wrong ID kind: a work starts the edge, a topic ends it.
    no(cells.updated(1, LinkTopic), MALFORMED_ID, ":START_ID")
    no(cells.updated(1, A), MALFORMED_ID, ":START_ID")
    no(cells.updated(2, LinkWork), MALFORMED_ID, ":END_ID")
    no(cells.updated(2, Inst), MALFORMED_ID, ":END_ID")
    no(cells.updated(3, "PUBLISHED_IN"), INVALID_VALUE, ":TYPE")
    // Source must be a source dataset id; ranges as WorkTopicLink.
    no(cells.updated(6, "nope"), INVALID_VALUE, "source")
    no(cells.updated(6, ""), MISSING_FIELD, "source")
    no(cells.updated(4, "1.5"), INVALID_CONFIDENCE, "score")
    no(cells.updated(4, "-0.1"), INVALID_CONFIDENCE, "score")
    no(cells.updated(4, "NaN"), INVALID_VALUE, "score")
    no(cells.updated(5, "-1"), INVALID_VALUE, "rank")
    no(cells.updated(8, "run-x"), MALFORMED_ID, "runId")
    // Duplicates.
    left(validateFile(l, file(l, row, row), Policy), INVALID_VALUE, "record[2].:ID")
  }

  // ---- AFFILIATED_WITH layout ------------------------------------------------------------------

  test("AFFILIATED_WITH: header, rows of the bases and joins, and the file check accepts them") {
    assertEquals(
      AffiliatedWithEdges.headerLine,
      ":ID,:START_ID,:END_ID,:TYPE,basis:String,source:String,sourceAuthorId:String," +
        "researcherJoin:String,joinMentionId:String,joinLinkId:String,joinDecisionIds:String," +
        "inAffiliationHistory:Bool,lastKnown:Bool,firstYear:Int,lastYear:Int,years:String," +
        "sourceEvidence:String,policyVersion:String,runId:String"
    )
    assertEquals(AffiliatedWithEdges.recordSchemaVersion, "affiliation-edge-v1")
    val history = okAll(affiliatedWithRow(fromHistory))
    assertEquals(
      history,
      s"$AffEnrichmentId,$A,$Inst,AFFILIATED_WITH,AUTHOR_ENRICHMENT,openalex,A123,CANONICAL_ID,,,," +
        s"true,false,2018,2019,\"2018,2019\",$EnrichmentKey,$Policy,$RunId"
    )
    val lastKnown = okAll(affiliatedWithRow(fromLastKnown))
    assertEquals(
      lastKnown,
      s"$AffLastKnownId,$A,$Ror,AFFILIATED_WITH,AUTHOR_ENRICHMENT,openalex,A123,CANONICAL_ID,,,," +
        s"false,true,,,,$EnrichmentKey,$Policy,$RunId"
    )
    val fromRecord = okAll(affiliatedWithRow(fromResearcher))
    assertEquals(
      fromRecord,
      s"$AffResearcherId,$A,$Inst,AFFILIATED_WITH,RESEARCHER_RECORD,,,,,,,false,false,,,," +
        s"researcher/$A,$Policy,$RunId"
    )
    val mention = okAll(affiliatedWithRow(fromMention))
    assertEquals(
      mention,
      s"${fromMention.edgeId},$B,$Inst,AFFILIATED_WITH,AUTHOR_ENRICHMENT,openalex,A123," +
        s"MENTION_MAPPING,$M0,$LinkId,$DecisionId,true,false,2018,2019,\"2018,2019\"," +
        s"$EnrichmentKey,$Policy,$RunId"
    )
    // Two decisions: joined with a comma, so the field is quoted.
    val twoDecisions = fromMention.copy(joinDecisionIds = Vector(D0, DecisionId))
    val twoRow = okAll(affiliatedWithRow(twoDecisions))
    assert(twoRow.contains(s",\"$D0,$DecisionId\","), twoRow)
    assertEquals(cellsOf(twoRow)(ix("joinDecisionIds")), s"$D0,$DecisionId")
    assertEquals(cellsOf(history)(ix("years")), "2018,2019")
    val l = AffiliatedWithEdges
    assertEquals(
      validateFile(l, file(l, history, lastKnown, fromRecord, mention), Policy),
      Right(4L)
    )
    assertEquals(validateFile(l, file(l, twoRow), Policy), Right(1L))
    // A non-OpenAlex author key with a comma: quoted field, percent-encoded pointer.
    val key = "author-enrichment/orcid/a%2Cb"
    val odd = fromLastKnown.copy(
      edgeId = ok(StableIds.affiliatedWithEdgeId(A, Ror, key, Policy)),
      source = Some(SourceType.ORCID),
      sourceAuthorId = Some("a,b"),
      researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire),
      joinMentionId = Some(M0),
      joinLinkId = Some(LinkId),
      joinDecisionIds = Vector(DecisionId)
    )
    val oddRow = okAll(affiliatedWithRow(odd))
    assert(oddRow.contains(",\"a,b\","), oddRow)
    assertEquals(validateFile(l, file(l, oddRow), Policy), Right(1L))
  }

  test("AFFILIATED_WITH: renderer refuses an invalid record") {
    left(affiliatedWithRow(fromHistory.copy(edgeId = AffLastKnownId)), MALFORMED_ID, "edgeId")
    left(affiliatedWithRow(fromHistory.copy(source = None)), MISSING_FIELD, "source")
    left(affiliatedWithRow(fromResearcher.copy(lastKnown = true)), INCONSISTENT_RECORD, "lastKnown")
    left(
      affiliatedWithRow(fromMention.copy(joinLinkId = None)),
      MISSING_FIELD,
      "joinLinkId"
    )
    left(
      affiliatedWithRow(fromMention.copy(researcherJoin = Some(ResearcherJoin.CANONICAL_ID.wire))),
      INCONSISTENT_RECORD,
      "researcherJoin"
    )
  }

  test("AFFILIATED_WITH: an AUTHOR_ENRICHMENT edge with no join basis is refused (step C)") {
    val l = AffiliatedWithEdges
    // The renderer refuses the record at its own path, for both joins' edges.
    left(
      affiliatedWithRow(fromHistory.copy(researcherJoin = None)),
      MISSING_FIELD,
      "researcherJoin"
    )
    left(
      affiliatedWithRow(
        fromMention.copy(
          researcherJoin = None,
          joinMentionId = None,
          joinLinkId = None,
          joinDecisionIds = Vector.empty
        )
      ),
      MISSING_FIELD,
      "researcherJoin"
    )
    left(
      affiliatedWithRow(fromMention.copy(researcherJoin = None)),
      MISSING_FIELD,
      "researcherJoin"
    )
    // The file check refuses a row whose researcherJoin is empty, at record[n].researcherJoin, and
    // reports nothing else for an otherwise valid row.
    val history = cellsOf(okAll(affiliatedWithRow(fromHistory)))
    val emptied = joined(set(history, "researcherJoin" -> ""))
    validateFile(l, file(l, emptied), Policy) match {
      case Left(vs) =>
        assertEquals(
          vs.map(v => (v.code, v.path)),
          Vector((MISSING_FIELD, "record[1].researcherJoin"))
        )
      case Right(n) => fail(s"accepted $n rows with no join basis")
    }
    val good = okAll(affiliatedWithRow(fromLastKnown))
    left(validateFile(l, file(l, good, emptied), Policy), MISSING_FIELD, "record[2].researcherJoin")
    val mention = cellsOf(okAll(affiliatedWithRow(fromMention)))
    left(
      validateFile(
        l,
        file(
          l,
          joined(
            set(
              mention,
              "researcherJoin" -> "",
              "joinMentionId" -> "",
              "joinLinkId" -> "",
              "joinDecisionIds" -> ""
            )
          )
        ),
        Policy
      ),
      MISSING_FIELD,
      "record[1].researcherJoin"
    )
    // A RESEARCHER_RECORD row with every join column empty stays valid.
    assertEquals(
      validateFile(l, file(l, good, okAll(affiliatedWithRow(fromResearcher))), Policy),
      Right(2L)
    )
  }

  test("HAS_TOPIC: a derived link is refused by the renderer and the file check (round 3, 2)") {
    val derived = link.copy(provenance = link.provenance.copy(sourceDataset = SourceType.DERIVED))
    // The link record itself is a valid WorkTopicLink; only the HAS_TOPIC row refuses it.
    valid(derived)
    left(hasTopicRow(derived, Policy), INVALID_VALUE, "provenance.sourceDataset")
    // The edge ID formula is unchanged and still defined for derived (no ID rule changed).
    val derivedId = ok(StableIds.hasTopicEdgeId(LinkWork, LinkTopic, SourceType.DERIVED, Policy))
    val l = HasTopicEdges
    val cells = cellsOf(okAll(hasTopicRow(link, Policy)))
    val row = joined(cells.updated(0, derivedId).updated(6, "derived"))
    left(validateFile(l, file(l, row), Policy), INVALID_VALUE, "record[1].source")
    // Every other source dataset is accepted.
    SourceType.values.filter(_ != SourceType.DERIVED).foreach { s =>
      val other = link.copy(provenance = link.provenance.copy(sourceDataset = s))
      val r = okAll(hasTopicRow(other, Policy))
      assertEquals(validateFile(l, file(l, r), Policy), Right(1L), s.id)
    }
  }

  test("AFFILIATED_WITH rows: :ID, policy, endpoint kinds, pointer, duplicates") {
    val l = AffiliatedWithEdges
    val row = okAll(affiliatedWithRow(fromHistory))
    val cells = cellsOf(row)
    def check(cs: Vector[String], policy: String = Policy) =
      validateFile(l, file(l, joined(cs)), policy)
    def no(cs: Vector[String], code: ViolationCode, column: String, policy: String = Policy) =
      left(check(cs, policy), code, s"record[1].$column")
    assertEquals(check(cells), Right(1L))
    // Wrong :ID.
    no(cells.updated(0, AffLastKnownId), MALFORMED_ID, ":ID")
    no(cells.updated(0, HasTopicId), MALFORMED_ID, ":ID")
    no(cells.updated(0, CoauthorEdgeId), MALFORMED_ID, ":ID")
    no(cells.updated(2, Ror), MALFORMED_ID, ":ID")
    // Wrong policy.
    no(set(cells, "policyVersion" -> "coauthor-v2"), MALFORMED_ID, ":ID")
    no(set(cells, "policyVersion" -> "coauthor-v2"), INCONSISTENT_RECORD, "policyVersion")
    no(cells, INCONSISTENT_RECORD, "policyVersion", "coauthor-v2")
    // Endpoint of the wrong ID kind: a researcher starts the edge, an institution ends it.
    no(cells.updated(1, W), MALFORMED_ID, ":START_ID")
    no(cells.updated(1, Inst), MALFORMED_ID, ":START_ID")
    no(cells.updated(2, LinkTopic), MALFORMED_ID, ":END_ID")
    no(cells.updated(2, A), MALFORMED_ID, ":END_ID")
    no(cells.updated(3, "HAS_TOPIC"), INVALID_VALUE, ":TYPE")
    // The source-evidence pointer must be the one of the row's basis fields.
    no(set(cells, "sourceEvidence" -> s"researcher/$A"), INCONSISTENT_RECORD, "sourceEvidence")
    no(
      set(cells, "sourceEvidence" -> "author-enrichment/openalex/A124"),
      INCONSISTENT_RECORD,
      "sourceEvidence"
    )
    no(set(cells, "sourceAuthorId" -> "A124"), INCONSISTENT_RECORD, "sourceEvidence")
    no(set(cells, "sourceEvidence" -> ""), MISSING_FIELD, "sourceEvidence")
    // Duplicates.
    left(validateFile(l, file(l, row, row), Policy), INVALID_VALUE, "record[2].:ID")
  }

  test("AFFILIATED_WITH rows: basis, source, flags, and year rules") {
    val l = AffiliatedWithEdges
    val cells = cellsOf(okAll(affiliatedWithRow(fromHistory)))
    val recordCells = cellsOf(okAll(affiliatedWithRow(fromResearcher)))
    def no(cs: Vector[String], code: ViolationCode, column: String) =
      left(validateFile(l, file(l, joined(cs)), Policy), code, s"record[1].$column")
    no(set(cells, "basis" -> "OTHER"), INVALID_VALUE, "basis")
    no(set(cells, "basis" -> ""), MISSING_FIELD, "basis")
    no(set(cells, "source" -> "nope"), INVALID_VALUE, "source")
    no(set(cells, "source" -> ""), MISSING_FIELD, "source")
    no(set(cells, "source" -> "derived"), INVALID_VALUE, "source")
    no(set(cells, "sourceAuthorId" -> ""), MISSING_FIELD, "sourceAuthorId")
    no(set(cells, "sourceAuthorId" -> "W123"), MALFORMED_ID, "sourceAuthorId")
    no(set(cells, "inAffiliationHistory" -> "yes"), INVALID_VALUE, "inAffiliationHistory")
    no(set(cells, "inAffiliationHistory" -> ""), MISSING_FIELD, "inAffiliationHistory")
    no(set(cells, "inAffiliationHistory" -> "false"), INCONSISTENT_RECORD, "years")
    no(
      set(
        cells,
        "inAffiliationHistory" -> "false",
        "firstYear" -> "",
        "lastYear" -> "",
        "years" -> ""
      ),
      INCONSISTENT_RECORD,
      "inAffiliationHistory"
    )
    no(set(recordCells, "source" -> "openalex"), INCONSISTENT_RECORD, "source")
    no(set(recordCells, "lastKnown" -> "true"), INCONSISTENT_RECORD, "lastKnown")
    // Years: ascending, in range, Int entries; first and last are its ends.
    no(
      set(cells, "years" -> "2019,2018", "firstYear" -> "2019", "lastYear" -> "2018"),
      INCONSISTENT_RECORD,
      "years"
    )
    no(set(cells, "years" -> "999,2019", "firstYear" -> "999"), INVALID_TIME_WINDOW, "firstYear")
    no(set(cells, "years" -> "999,2019"), INVALID_TIME_WINDOW, "years[0]")
    no(set(cells, "years" -> "999,2019"), INCONSISTENT_RECORD, "firstYear")
    no(set(cells, "years" -> "2018,x"), INVALID_VALUE, "years[1]")
    no(set(cells, "years" -> "2018,"), INVALID_VALUE, "years[1]")
    no(set(cells, "firstYear" -> "2017"), INCONSISTENT_RECORD, "firstYear")
    no(set(cells, "lastYear" -> "2020"), INCONSISTENT_RECORD, "lastYear")
    no(set(cells, "lastYear" -> ""), INCONSISTENT_RECORD, "lastYear")
    no(set(cells, "firstYear" -> "12"), INVALID_TIME_WINDOW, "firstYear")
    no(set(cells, "lastYear" -> "99999"), INVALID_TIME_WINDOW, "lastYear")
    no(set(recordCells, "firstYear" -> "2018"), INCONSISTENT_RECORD, "firstYear")
  }

  test("AFFILIATED_WITH rows: join-basis rules (review P7-WO-02 round 4 finding 2)") {
    val l = AffiliatedWithEdges
    val canonical = cellsOf(okAll(affiliatedWithRow(fromHistory)))
    val mention = cellsOf(okAll(affiliatedWithRow(fromMention)))
    val recordCells = cellsOf(okAll(affiliatedWithRow(fromResearcher)))
    def check(cs: Vector[String]) = validateFile(l, file(l, joined(cs)), Policy)
    def no(cs: Vector[String], code: ViolationCode, column: String) =
      left(check(cs), code, s"record[1].$column")
    assertEquals(check(canonical), Right(1L))
    assertEquals(check(mention), Right(1L))
    assertEquals(check(set(mention, "joinDecisionIds" -> s"$D0,$DecisionId")), Right(1L))
    // researcherJoin must be a ResearcherJoin case name.
    no(set(canonical, "researcherJoin" -> "OTHER"), INVALID_VALUE, "researcherJoin")
    no(set(canonical, "researcherJoin" -> "canonical_id"), INVALID_VALUE, "researcherJoin")
    // CANONICAL_ID: :START_ID is the author's own ID; no mention, link or decision.
    no(set(mention, "researcherJoin" -> "CANONICAL_ID"), INCONSISTENT_RECORD, "researcherJoin")
    no(set(mention, "researcherJoin" -> "CANONICAL_ID"), INCONSISTENT_RECORD, "joinMentionId")
    no(set(mention, "researcherJoin" -> "CANONICAL_ID"), INCONSISTENT_RECORD, "joinLinkId")
    no(set(mention, "researcherJoin" -> "CANONICAL_ID"), INCONSISTENT_RECORD, "joinDecisionIds")
    no(set(canonical, "joinMentionId" -> M0), INCONSISTENT_RECORD, "joinMentionId")
    no(set(canonical, "joinLinkId" -> LinkId), INCONSISTENT_RECORD, "joinLinkId")
    no(set(canonical, "joinDecisionIds" -> DecisionId), INCONSISTENT_RECORD, "joinDecisionIds")
    // MENTION_MAPPING: names its mention, link and decisions, all well-formed; not canonical.
    no(set(mention, "joinMentionId" -> ""), MISSING_FIELD, "joinMentionId")
    no(set(mention, "joinMentionId" -> W), MALFORMED_ID, "joinMentionId")
    no(set(mention, "joinLinkId" -> ""), MISSING_FIELD, "joinLinkId")
    no(set(mention, "joinLinkId" -> DecisionId), MALFORMED_ID, "joinLinkId")
    no(set(mention, "joinDecisionIds" -> ""), MISSING_FIELD, "joinDecisionIds")
    no(set(mention, "joinDecisionIds" -> LinkId), MALFORMED_ID, "joinDecisionIds[0]")
    no(set(mention, "joinDecisionIds" -> s"$DecisionId,"), MALFORMED_ID, "joinDecisionIds[1]")
    no(
      set(mention, "joinDecisionIds" -> s"$DecisionId,$D0"),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    no(
      set(mention, "joinDecisionIds" -> s"$DecisionId,$DecisionId"),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    val mappedToOwnId = set(
      canonical,
      "researcherJoin" -> "MENTION_MAPPING",
      "joinMentionId" -> M0,
      "joinLinkId" -> LinkId,
      "joinDecisionIds" -> DecisionId
    )
    no(mappedToOwnId, INCONSISTENT_RECORD, "researcherJoin")
    // No join (step C): an empty researcherJoin is refused on an AUTHOR_ENRICHMENT row (see the
    // dedicated test below); the present join fields are still format-checked (round 5 NIT 6).
    no(set(canonical, "researcherJoin" -> ""), MISSING_FIELD, "researcherJoin")
    no(set(mention, "researcherJoin" -> "", "joinLinkId" -> W), MISSING_FIELD, "researcherJoin")
    no(set(mention, "researcherJoin" -> "", "joinLinkId" -> W), MALFORMED_ID, "joinLinkId")
    no(
      set(mention, "researcherJoin" -> "", "joinDecisionIds" -> s"$DecisionId,$D0"),
      INCONSISTENT_RECORD,
      "joinDecisionIds"
    )
    no(set(mention, "researcherJoin" -> "", "joinMentionId" -> W), MALFORMED_ID, "joinMentionId")
    no(
      set(mention, "researcherJoin" -> "", "joinDecisionIds" -> s"$DecisionId,"),
      MALFORMED_ID,
      "joinDecisionIds[1]"
    )
    // RESEARCHER_RECORD: no join at all. An unknown value is refused as a value first
    // (INVALID_VALUE, single-field rule), before the cross-field "must be absent" rule.
    no(set(recordCells, "researcherJoin" -> "OTHER"), INVALID_VALUE, "researcherJoin")
    no(set(recordCells, "researcherJoin" -> "CANONICAL_ID"), INCONSISTENT_RECORD, "researcherJoin")
    no(set(recordCells, "joinMentionId" -> M0), INCONSISTENT_RECORD, "joinMentionId")
    no(set(recordCells, "joinDecisionIds" -> DecisionId), INCONSISTENT_RECORD, "joinDecisionIds")
  }

  // ---- finding 1: value ranges of the record validators ----------------------------------------

  test("validateFile enforces the record validators' ranges and formats (round 2 finding 1)") {
    def no(l: NeptuneCsvLayout, row: String, i: Int, value: String, code: ViolationCode) =
      left(
        validateFile(l, file(l, joined(cellsOf(row).updated(i, value))), Policy),
        code,
        s"record[1].${l.columnNames(i)}"
      )
    def yes(l: NeptuneCsvLayout, row: String, i: Int, value: String) =
      assertEquals(
        validateFile(l, file(l, joined(cellsOf(row).updated(i, value))), Policy),
        Right(1L),
        s"${l.name}.${l.columnNames(i)} = $value"
      )
    val r = okAll(researcherRow(researcher))
    no(ResearcherNodes, r, 4, "7.5", INVALID_CONFIDENCE)
    no(ResearcherNodes, r, 4, "-0.5", INVALID_CONFIDENCE)
    yes(ResearcherNodes, r, 4, "1.0")
    yes(ResearcherNodes, r, 4, "0.0")
    no(ResearcherNodes, r, 6, "run-x", MALFORMED_ID)
    val w = okAll(workRow(work))
    assertEquals(WorkNodes.columnNames(4), "year")
    no(WorkNodes, w, 4, "12", INVALID_TIME_WINDOW)
    no(WorkNodes, w, 4, "10000", INVALID_TIME_WINDOW)
    yes(WorkNodes, w, 4, "1000")
    yes(WorkNodes, w, 4, "9999")
    no(WorkNodes, w, 5, "nope", INVALID_VALUE) // source
    no(WorkNodes, w, 7, "not-a-venue", MALFORMED_ID) // venueId
    no(WorkNodes, w, 7, A, MALFORMED_ID)
    no(WorkNodes, w, 8, "10.1234/EXAMPLE", INVALID_VALUE) // doi
    no(WorkNodes, w, 9, "not-arxiv", INVALID_VALUE) // arxivId
    yes(WorkNodes, w, 9, "2401.01234")
    no(WorkNodes, w, 11, "-1", INVALID_VALUE) // authorCount
    yes(WorkNodes, w, 11, "0") // WorkRecord allows a work with no authors
    val i = okAll(institutionRow(institution))
    no(InstitutionNodes, i, 4, "ch", INVALID_VALUE)
    no(InstitutionNodes, i, 4, "CHE", INVALID_VALUE)
    val t = okAll(topicRow(topic.copy(parentTopicId = Some("openalex:subfields/1702"))))
    yes(TopicNodes, t, 4, "openalex:subfields/1702")
    no(TopicNodes, t, 4, "openalex:C1", MALFORMED_ID)
    no(TopicNodes, t, 4, Inst, MALFORMED_ID)
    val a = okAll(authoredRow(authorship, Policy))
    no(AuthoredEdges, a, 7, "12", INVALID_TIME_WINDOW) // year
    no(AuthoredEdges, a, 8, "1.5", INVALID_CONFIDENCE) // resolutionConfidence
    no(AuthoredEdges, a, 10, "run-x", MALFORMED_ID)
    no(VenueNodes, okAll(venueRow(venue)), 4, "run-x", MALFORMED_ID)
  }

  // ---- finding 2: control characters at the edge of a value ------------------------------------

  test("any char up to U+0020 at either end forces quoting and is refused unquoted (finding 2)") {
    (0 to 0x20).map(_.toChar).foreach { c =>
      assert(hasEdgeWhitespace(s"${c}x"), f"U+${c.toInt}%04X at the start")
      assert(hasEdgeWhitespace(s"x$c"), f"U+${c.toInt}%04X at the end")
      assert(needsQuotes(s"${c}x") && needsQuotes(s"x$c"), f"U+${c.toInt}%04X")
    }
    assertEquals(field(0x01.toChar.toString + "x"), "\"" + 0x01.toChar + "x\"")
    assertEquals(field("x" + 0x1b.toChar), "\"x" + 0x1b.toChar + "\"")
    // Inside the value, and U+007F (not trimmed by String.trim), stay bare.
    assertEquals(field("a" + 0x01.toChar + "b"), "a" + 0x01.toChar + "b")
    assertEquals(field("x" + 0x7f.toChar), "x" + 0x7f.toChar)
    Vector(0x01, 0x08, 0x0e, 0x1b).map(_.toChar).foreach { c =>
      val name = s"${c}Control Venue"
      val row = okAll(venueRow(venue.copy(name = name)))
      assertEquals(cellsOf(row)(2), name)
      assert(row.contains(",\"" + name + "\","), row)
      assertEquals(validateFile(VenueNodes, file(VenueNodes, row), Policy), Right(1L))
      val unquoted = row.replace("\"" + name + "\"", name)
      left(
        validateFile(VenueNodes, file(VenueNodes, unquoted), Policy),
        INVALID_VALUE,
        "record[1].name"
      )
    }
  }
}
