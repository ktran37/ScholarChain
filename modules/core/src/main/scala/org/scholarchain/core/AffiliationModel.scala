package org.scholarchain.core

import ViolationCode.*

/** Which core record asserts an `AffiliationEdge`. Wire value: the case name.
  *
  *   - `AUTHOR_ENRICHMENT`: one `AuthorEnrichment` (key `(source, sourceAuthorId)`) lists the
  *     institution in `affiliations` (with the years it gives, possibly none) or in
  *     `institutionIds` (OpenAlex `last_known_institutions`, no years), or both;
  *   - `RESEARCHER_RECORD`: one `CanonicalResearcher` lists the institution in `affiliationIds`.
  *     That list carries no years and no per-entry source, so the edge carries none either.
  */
enum AffiliationBasis {
  case AUTHOR_ENRICHMENT, RESEARCHER_RECORD
}

object AffiliationBasis {
  given rw: ScholarPickler.ReadWriter[AffiliationBasis] =
    ScholarPickler.enumRW("AffiliationBasis", values.toSeq)(_.toString)
}

/** How the researcher endpoint of an `AUTHOR_ENRICHMENT` edge was reached from the enrichment's
  * author key `(source, sourceAuthorId)` (the join basis; human decision of 2026-11-12, "Yes,
  * record it"; only graph-backed joins, "Graph-backed only"). Wire value: the case name.
  *
  *   - `CANONICAL_ID`: the author's own ID is the researcher ID
  *     (`AffiliationEdge.canonicalResearcherId(source, sourceAuthorId) == researcherId`). No
  *     resolver decision is involved, so the edge names no mention, link or decision.
  *   - `MENTION_MAPPING`: a mention-to-researcher mapping that Spark job 1 put in the graph (the
  *     mention has an AUTHORED edge to the researcher) carries the author ID. The edge names that
  *     mention (`joinMentionId`), the RESEARCHER_IDENTITY canonical link the mapping used
  *     (`joinLinkId`) and the ACCEPTED decisions of the run backing that link (`joinDecisionIds`).
  *
  * `AffiliationEdge.researcherJoin` holds the wire value as a string (`wire`), not this type, so
  * the Spark Parquet schema derivation needs no new enum instance (repair 02 step A stays additive
  * for modules/spark); the validator accepts only these wire values (`fromWire`). JSON and Parquet
  * are string-valued either way, so typing the field later keeps the wire format.
  */
enum ResearcherJoin {
  case CANONICAL_ID, MENTION_MAPPING

  /** The wire value: the case name. */
  def wire: String = toString
}

object ResearcherJoin {
  given rw: ScholarPickler.ReadWriter[ResearcherJoin] =
    ScholarPickler.enumRW("ResearcherJoin", values.toSeq)(_.wire)

  /** The join of a wire value, or `None` for any other string (including null). */
  def fromWire(s: String): Option[ResearcherJoin] = values.find(_.wire == s)
}

/** One AFFILIATED_WITH edge (`affiliation-edge-v1`): a resolved researcher is affiliated with an
  * institution, as asserted by exactly one core record (`basis`). Built by Spark from data core
  * already has; nothing in it is inferred beyond what that record states:
  *
  *   - `AUTHOR_ENRICHMENT`: from one `AuthorEnrichment` `e` joined to the researcher it describes
  *     (the join is the producer's identity rule; this record does not decide identity, it records
  *     which join was used: `researcherJoin`, see "Join basis" below). `source` = `e.source`,
  *     `sourceAuthorId` = `e.sourceAuthorId`. `inAffiliationHistory` is true when `e.affiliations`
  *     has an entry for the institution, and `years` is that entry's `years` unchanged (strictly
  *     ascending, possibly empty). `lastKnown` is true when `e.institutionIds` lists the
  *     institution. At least one of the two is true.
  *   - `RESEARCHER_RECORD`: from one `CanonicalResearcher` `r` and one ID in `r.affiliationIds`.
  *     `source` and `sourceAuthorId` absent, both flags false, `years` empty.
  *
  * No window: the sources give observed years only, not intervals, and a year list is not turned
  * into a range here (`AffiliationEdge.firstYear` and `lastYear` are only the ends of the list).
  *
  * Join basis (`researcherJoin` and the `join*` fields; review P7-WO-02 round 4 finding 2): how the
  * researcher endpoint of an `AUTHOR_ENRICHMENT` edge was reached (`ResearcherJoin`). Rules:
  *   - every `AUTHOR_ENRICHMENT` edge has a `researcherJoin` (repair 02 step C); absent or null is
  *     `MISSING_FIELD` at `researcherJoin`, any other string `INVALID_VALUE`. With no usable
  *     `researcherJoin` the `join*` fields that are present are still checked for their format;
  *   - `CANONICAL_ID`: `researcherId` equals `canonicalResearcherId(source, sourceAuthorId)`; no
  *     mention, link or decision;
  *   - `MENTION_MAPPING`: `joinMentionId` (a mention ID), `joinLinkId` (a canonical link ID) and
  *     `joinDecisionIds` (decision IDs, at least one, strictly ascending) are all present, and
  *     `researcherId` is NOT the author's canonical researcher ID (a canonical match takes
  *     precedence, so it is recorded as `CANONICAL_ID`);
  *   - `RESEARCHER_RECORD` edges have no join: `researcherJoin` and every `join*` field absent;
  *   - the `join*` fields are present only with `MENTION_MAPPING`.
  *
  * One basis per edge, chosen by the producer deterministically: `CANONICAL_ID` when it holds;
  * otherwise, among the graph mention mappings that join the author to the researcher, the one with
  * the smallest `joinMentionId`. Every edge of one enrichment author therefore carries the same
  * basis. The join basis is not part of `edgeId` (see `edgeId`).
  *
  * Identity: `edgeId` must equal `StableIds.affiliatedWithEdgeId(researcherId, institutionId,
  * sourceEvidenceKey, policyVersion)`, with `sourceEvidenceKey` the pointer to the asserting record
  * (`AffiliationEdge.sourceEvidenceKey`). One asserting record and one institution give one edge;
  * two enrichments of one researcher naming one institution give two edges. `policyVersion` is the
  * run's graph policy (`LoadManifest.graphPolicyVersion`). The join basis is deliberately left out
  * of the ID: it records how the endpoint was found, not which fact the edge states. An enrichment
  * author joins at most one researcher (the producer drops an ambiguous author), so the researcher,
  * institution and pointer already identify the edge, and a later run that reaches the same
  * researcher by another basis (a new canonical match, a smaller mention) keeps the same ID.
  *
  * @param sourceAuthorId
  *   the asserting enrichment's `sourceAuthorId`: for `OPENALEX` the bare key `A<digits>`, for
  *   other sources any non-blank string
  * @param years
  *   the years the source lists for this institution, unchanged: observed years, strictly
  *   ascending, not an interval (a gap between two entries is not a claim of affiliation in the
  *   years between); empty when it lists none
  * @param researcherJoin
  *   how the researcher endpoint was reached, as a `ResearcherJoin` wire value (`CANONICAL_ID` or
  *   `MENTION_MAPPING`; any other string is refused); required for `AUTHOR_ENRICHMENT`, absent for
  *   `RESEARCHER_RECORD` (see the rules above). Typed view: `join`
  * @param joinMentionId
  *   `MENTION_MAPPING` only: the graph mention (`AuthorshipRecord.mentionId`, the `mentionId` of
  *   the mention's AUTHORED row; Spark job 1 `MentionState.mentionId`) whose mapping joins the
  *   author to the researcher
  * @param joinLinkId
  *   `MENTION_MAPPING` only: the `CanonicalLink.linkId` (`cl-v1`, task RESEARCHER_IDENTITY) the
  *   mapping used (`MentionState.linkId`)
  * @param joinDecisionIds
  *   `MENTION_MAPPING` only: the ACCEPTED `ResolutionDecision` IDs of the run that back that link
  *   (`MentionState.decisionIds`), strictly ascending, at least one
  */
final case class AffiliationEdge(
    edgeId: String,
    researcherId: String,
    institutionId: String,
    basis: AffiliationBasis,
    source: Option[SourceType] = None,
    sourceAuthorId: Option[String] = None,
    inAffiliationHistory: Boolean,
    lastKnown: Boolean,
    years: Vector[Int] = Vector.empty,
    policyVersion: String,
    provenance: Provenance,
    researcherJoin: Option[String] = None,
    joinMentionId: Option[String] = None,
    joinLinkId: Option[String] = None,
    joinDecisionIds: Vector[String] = Vector.empty
) {

  /** The typed join basis: `None` when absent or not a `ResearcherJoin` wire value. */
  def join: Option[ResearcherJoin] = researcherJoin.flatMap(ResearcherJoin.fromWire)

  /** The pointer to the asserting record, or `None` when the basis fields are inconsistent. */
  def sourceEvidence: Option[String] =
    AffiliationEdge.sourceEvidenceKey(basis, researcherId, source, sourceAuthorId)

  /** The first listed year, when the source lists any. */
  def firstYear: Option[Int] = years.headOption

  /** The last listed year, when the source lists any. */
  def lastYear: Option[Int] = years.lastOption
}

object AffiliationEdge {

  private def v(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  given rw: ScholarPickler.ReadWriter[AffiliationEdge] = ScholarPickler.macroRW

  /** The stable pointer to the record asserting an affiliation, the single source-evidence key of
    * its edge ID and the `sourceEvidence` column of the Neptune CSV layout
    * (`NeptuneCsv.AffiliatedWithEdges`):
    *
    * {{{
    * AUTHOR_ENRICHMENT  author-enrichment/<source id>/<percent-encoded sourceAuthorId>
    * RESEARCHER_RECORD  researcher/<researcherId>
    * }}}
    *
    * The author key is percent-encoded (`Percent.encode`), so the pointer holds no comma. `None`
    * when the basis is missing or the fields it needs are missing or present against the rule.
    */
  def sourceEvidenceKey(
      basis: AffiliationBasis,
      researcherId: String,
      source: Option[SourceType],
      sourceAuthorId: Option[String]
  ): Option[String] =
    (basis, source, sourceAuthorId) match {
      case (AffiliationBasis.AUTHOR_ENRICHMENT, Some(s), Some(a))
          if s != null && a != null && a.trim.nonEmpty && Percent.isWellFormed(a) =>
        Some(s"author-enrichment/${s.id}/${Percent.encode(a)}")
      case (AffiliationBasis.RESEARCHER_RECORD, None, None) if researcherId != null =>
        Some(s"researcher/$researcherId")
      case _ => None
    }

  /** The researcher ID that an enrichment author's own ID is, when its source's author IDs are
    * researcher IDs: for `OPENALEX`, `openalex:<sourceAuthorId>` when that is a valid researcher ID
    * (Spark job 12 calls this function for its canonical-ID rule); `None` for every other source
    * and for a malformed author ID. A `CANONICAL_ID` join needs `researcherId` to equal it.
    */
  def canonicalResearcherId(source: SourceType, sourceAuthorId: String): Option[String] =
    source match {
      case SourceType.OPENALEX if sourceAuthorId != null =>
        Some(s"openalex:$sourceAuthorId").filter(IdFormat.isResearcherId)
      case _ => None
    }

  /** The join-basis rules (see the `AffiliationEdge` scaladoc), shared by the record validator and
    * the Neptune CSV file check. `at` maps a field name (`researcherJoin`, `joinMentionId`,
    * `joinLinkId`, `joinDecisionIds`) to a violation path; an element of `joinDecisionIds` is
    * reported at `at("joinDecisionIds") + "[i]"`.
    *
    * A null `joinDecisionIds` list (only a direct validator call can pass one: `Contracts` refuses
    * it earlier, and the CSV check passes a split cell) is one `MISSING_FIELD` at
    * `at("joinDecisionIds")`; the other rules then run as for an empty list, without repeating a
    * violation at that path (review round 7 NIT 3).
    */
  private[core] def joinViolations(
      basis: AffiliationBasis,
      researcherId: String,
      source: Option[SourceType],
      sourceAuthorId: Option[String],
      researcherJoin: Option[String],
      joinMentionId: Option[String],
      joinLinkId: Option[String],
      joinDecisionIds: Vector[String],
      at: String => String
  ): Vector[Violation] =
    if (joinDecisionIds == null)
      v(MISSING_FIELD, at("joinDecisionIds"), "must not be null (no decision is an empty list)") ++
        joinRules(
          basis,
          researcherId,
          source,
          sourceAuthorId,
          researcherJoin,
          joinMentionId,
          joinLinkId,
          Vector.empty,
          at
        ).filterNot(_.path == at("joinDecisionIds"))
    else
      joinRules(
        basis,
        researcherId,
        source,
        sourceAuthorId,
        researcherJoin,
        joinMentionId,
        joinLinkId,
        joinDecisionIds,
        at
      )

  /** `joinViolations` for a non-null `joinDecisionIds` list. */
  private def joinRules(
      basis: AffiliationBasis,
      researcherId: String,
      source: Option[SourceType],
      sourceAuthorId: Option[String],
      researcherJoin: Option[String],
      joinMentionId: Option[String],
      joinLinkId: Option[String],
      joinDecisionIds: Vector[String],
      at: String => String
  ): Vector[Violation] = {
    val canonical = for {
      s <- source
      a <- sourceAuthorId
      id <- canonicalResearcherId(s, a)
    } yield id
    def absent(field: String, present: Boolean, why: String): Vector[Violation] =
      if (present) v(INCONSISTENT_RECORD, at(field), why) else Vector.empty
    def noMapping(why: String): Vector[Violation] =
      absent("joinMentionId", joinMentionId.isDefined, why) ++
        absent("joinLinkId", joinLinkId.isDefined, why) ++
        absent("joinDecisionIds", joinDecisionIds.nonEmpty, why)
    def mentionFormat(m: String): Vector[Violation] =
      Check.id(at("joinMentionId"), m, IdFormat.isMentionId, "mention ID")
    def linkFormat(l: String): Vector[Violation] =
      Check.id(at("joinLinkId"), l, IdFormat.isCanonicalLinkId, "canonical link ID")
    def decisionsFormat: Vector[Violation] =
      Check.ids(
        at("joinDecisionIds"),
        joinDecisionIds,
        IdFormat.isResolutionDecisionId,
        "resolution decision ID"
      ) ++
        // A null element is reported as malformed above and cannot be compared; the order check
        // still compares the non-null elements (review round 7 NIT 2).
        Check.strictlyAscending(at("joinDecisionIds"), joinDecisionIds.filter(_ != null))
    // With no usable researcherJoin (absent, null, unknown), whether a join field belongs cannot
    // be decided, but a present one is still checked for its format (review round 5 NIT 6).
    def presentFormats: Vector[Violation] =
      joinMentionId.toVector.flatMap(mentionFormat) ++
        joinLinkId.toVector.flatMap(linkFormat) ++ decisionsFormat
    basis match {
      case null                               => Vector.empty // reported by the caller
      case AffiliationBasis.RESEARCHER_RECORD =>
        absent(
          "researcherJoin",
          researcherJoin.isDefined,
          "must be absent for RESEARCHER_RECORD: the researcher is the asserting record itself"
        ) ++ noMapping("must be absent for RESEARCHER_RECORD (no join)")
      case AffiliationBasis.AUTHOR_ENRICHMENT =>
        researcherJoin.map(ResearcherJoin.fromWire) match {
          case None =>
            v(
              MISSING_FIELD,
              at("researcherJoin"),
              "is required for AUTHOR_ENRICHMENT: the join basis " +
                s"(${ResearcherJoin.values.map(_.wire).mkString(" or ")})"
            ) ++ presentFormats
          case Some(None) if researcherJoin.contains(null) =>
            v(MISSING_FIELD, at("researcherJoin"), "must not be null") ++ presentFormats
          case Some(None) =>
            v(
              INVALID_VALUE,
              at("researcherJoin"),
              s"must be one of ${ResearcherJoin.values.map(_.wire).mkString(", ")}"
            ) ++ presentFormats
          case Some(Some(ResearcherJoin.CANONICAL_ID)) =>
            val idRule = canonical match {
              case Some(c) if c == researcherId => Vector.empty
              case Some(c)                      =>
                v(
                  INCONSISTENT_RECORD,
                  at("researcherJoin"),
                  s"CANONICAL_ID needs researcherId to be the author's own researcher ID '$c'"
                )
              case None =>
                v(
                  INCONSISTENT_RECORD,
                  at("researcherJoin"),
                  "CANONICAL_ID needs a source whose author IDs are researcher IDs (openalex) " +
                    "and a valid author ID"
                )
            }
            idRule ++ noMapping("must be absent for a CANONICAL_ID join")
          case Some(Some(ResearcherJoin.MENTION_MAPPING)) =>
            val precedence =
              if (canonical.contains(researcherId))
                v(
                  INCONSISTENT_RECORD,
                  at("researcherJoin"),
                  "must be CANONICAL_ID: the author's own ID is the researcher ID, and a " +
                    "canonical match takes precedence over a mention mapping"
                )
              else Vector.empty
            val mention = joinMentionId match {
              case None => v(MISSING_FIELD, at("joinMentionId"), "is required for MENTION_MAPPING")
              case Some(m) => mentionFormat(m)
            }
            val link = joinLinkId match {
              case None    => v(MISSING_FIELD, at("joinLinkId"), "is required for MENTION_MAPPING")
              case Some(l) => linkFormat(l)
            }
            val decisions =
              if (joinDecisionIds.isEmpty)
                v(
                  MISSING_FIELD,
                  at("joinDecisionIds"),
                  "must list the ACCEPTED decisions the link rests on (at least one) for " +
                    "MENTION_MAPPING"
                )
              else decisionsFormat
            precedence ++ mention ++ link ++ decisions
        }
    }
  }

  /** The rules tying `basis` to the other assertion fields, shared by the record validator and the
    * Neptune CSV file check. `at` maps a field name (`source`, `sourceAuthorId`,
    * `inAffiliationHistory`, `lastKnown`, `years`, `years[i]`) to a violation path.
    */
  private[core] def basisViolations(
      basis: AffiliationBasis,
      source: Option[SourceType],
      sourceAuthorId: Option[String],
      inAffiliationHistory: Boolean,
      lastKnown: Boolean,
      years: Vector[Int],
      at: String => String
  ): Vector[Violation] = {
    val yearRules =
      years.zipWithIndex.flatMap((y, i) => TimeWindow.yearRange(at(s"years[$i]"), y)) ++
        (if (years.sliding(2).forall(p => p.size < 2 || p(0) < p(1))) Vector.empty
         else v(INCONSISTENT_RECORD, at("years"), "must be strictly ascending"))
    val basisRules = basis match {
      case null => Vector.empty // reported as a missing field by the caller
      case AffiliationBasis.AUTHOR_ENRICHMENT =>
        val sourceRule = source match {
          case None =>
            v(MISSING_FIELD, at("source"), "is required for AUTHOR_ENRICHMENT")
          case Some(SourceType.DERIVED) =>
            v(INVALID_VALUE, at("source"), "must be the dataset of the enrichment, not DERIVED")
          case Some(_) => Vector.empty
        }
        val authorRule = sourceAuthorId match {
          case None =>
            v(MISSING_FIELD, at("sourceAuthorId"), "is required for AUTHOR_ENRICHMENT")
          case Some(a) if a == null || a.trim.isEmpty =>
            v(INVALID_VALUE, at("sourceAuthorId"), "must not be blank")
          case Some(a) if !Percent.isWellFormed(a) =>
            v(INVALID_VALUE, at("sourceAuthorId"), "must not contain an unpaired surrogate")
          case Some(a)
              if source.contains(SourceType.OPENALEX) && !IdFormat.isBareOpenAlexAuthor(a) =>
            v(
              MALFORMED_ID,
              at("sourceAuthorId"),
              "must be a bare OpenAlex author ID (A and digits) for OPENALEX"
            )
          case Some(_) => Vector.empty
        }
        val flags =
          if (inAffiliationHistory || lastKnown) Vector.empty
          else
            v(
              INCONSISTENT_RECORD,
              at("inAffiliationHistory"),
              "or lastKnown must be true: the enrichment must list the institution"
            )
        val yearsNeedHistory =
          if (years.nonEmpty && !inAffiliationHistory)
            v(
              INCONSISTENT_RECORD,
              at("years"),
              "years come only from an affiliations entry, so inAffiliationHistory must be true"
            )
          else Vector.empty
        sourceRule ++ authorRule ++ flags ++ yearsNeedHistory
      case AffiliationBasis.RESEARCHER_RECORD =>
        val what = "must be absent for RESEARCHER_RECORD (affiliationIds carry no "
        (if (source.isDefined) v(INCONSISTENT_RECORD, at("source"), what + "source)")
         else Vector.empty) ++
          (if (sourceAuthorId.isDefined)
             v(INCONSISTENT_RECORD, at("sourceAuthorId"), what + "source record)")
           else Vector.empty) ++
          (if (inAffiliationHistory)
             v(
               INCONSISTENT_RECORD,
               at("inAffiliationHistory"),
               "must be false for RESEARCHER_RECORD"
             )
           else Vector.empty) ++
          (if (lastKnown)
             v(INCONSISTENT_RECORD, at("lastKnown"), "must be false for RESEARCHER_RECORD")
           else Vector.empty) ++
          (if (years.nonEmpty) v(INCONSISTENT_RECORD, at("years"), what + "years)")
           else Vector.empty)
    }
    basisRules ++ yearRules
  }

  given validator: Validator[AffiliationEdge] = e => {
    val evidence = e.sourceEvidence
    val edgeId =
      if (!IdFormat.isGraphEdgeId(e.edgeId))
        v(MALFORMED_ID, "edgeId", "is not a valid graph edge ID")
      else
        evidence match {
          case None      => Vector.empty // the basis violations say why
          case Some(key) =>
            StableIds.affiliatedWithEdgeId(
              e.researcherId,
              e.institutionId,
              key,
              e.policyVersion
            ) match {
              case Right(id) if id == e.edgeId => Vector.empty
              case Right(_)                    =>
                v(
                  MALFORMED_ID,
                  "edgeId",
                  "does not equal StableIds.affiliatedWithEdgeId of the researcher, the " +
                    "institution, the source-evidence pointer, and policyVersion"
                )
              case Left(x) =>
                v(MALFORMED_ID, "edgeId", s"cannot be recomputed: ${x.path} ${x.message}")
            }
        }
    Check.id("researcherId", e.researcherId, IdFormat.isResearcherId, "researcher ID") ++
      Check.id("institutionId", e.institutionId, IdFormat.isInstitutionId, "institution ID") ++
      (if (e.basis == null) v(MISSING_FIELD, "basis", "is required") else Vector.empty) ++
      basisViolations(
        e.basis,
        e.source,
        e.sourceAuthorId,
        e.inAffiliationHistory,
        e.lastKnown,
        e.years,
        identity
      ) ++
      joinViolations(
        e.basis,
        e.researcherId,
        e.source,
        e.sourceAuthorId,
        e.researcherJoin,
        e.joinMentionId,
        e.joinLinkId,
        e.joinDecisionIds,
        identity
      ) ++
      Check.nonBlank("policyVersion", e.policyVersion) ++ edgeId ++
      Check.provenance(e.provenance, SchemaVersions.AffiliationEdge)
  }
}
