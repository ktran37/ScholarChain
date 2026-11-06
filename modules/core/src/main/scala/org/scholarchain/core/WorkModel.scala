package org.scholarchain.core

/** One author as written on one work, before entity resolution (README "AuthorMention"). The
  * mention ID is `StableIds.mentionId(workId, ordinal)`.
  *
  * @param ordinal
  *   ZERO-BASED position in the source author list. The one-based position used by
  *   `CoauthorPairCandidate.authorPositionA/B` is `AuthorPosition.fromOrdinal(ordinal)`.
  * @param orcid
  *   ORCID iD as the source gives it; if present it must be a valid iD
  */
final case class AuthorMention(
    mentionId: String,
    workId: String,
    ordinal: Int,
    rawName: String,
    normalizedName: String,
    orcid: Option[String] = None,
    externalIds: Map[String, String] = Map.empty,
    affiliationRaw: Option[String] = None,
    provenance: Provenance
)

object AuthorMention {
  given rw: ScholarPickler.ReadWriter[AuthorMention] = ScholarPickler.macroRW
}

/** A normalized publication record (README "WorkRecord"). `provenance.sourceDataset` and
  * `provenance.sourceRecordId` must equal `source` and `sourceRecordId`. `authors` are in source
  * order; each author's `ordinal` is its index.
  */
final case class WorkRecord(
    workId: String,
    source: SourceType,
    sourceRecordId: String,
    title: String,
    normalizedTitle: String,
    year: Option[Int] = None,
    venueId: Option[String] = None,
    doi: Option[String] = None,
    arxivId: Option[String] = None,
    authors: Vector[AuthorMention],
    abstractTextRef: Option[String] = None,
    provenance: Provenance
)

object WorkRecord {
  given rw: ScholarPickler.ReadWriter[WorkRecord] = ScholarPickler.macroRW
}

/** A resolved researcher identity. The ID is a validated external identifier or a
  * `StableIds.identityId`.
  *
  * @param externalIds
  *   validated identifiers by scheme (for example `orcid`, `openalex`)
  * @param mentionIds
  *   the author mentions resolved to this researcher
  * @param identityConfidence
  *   confidence in the identity cluster, within [0, 1]
  * @param resolutionPolicyVersion
  *   entity-resolution policy that produced the cluster
  */
final case class CanonicalResearcher(
    researcherId: String,
    displayName: String,
    normalizedName: String,
    externalIds: Map[String, String] = Map.empty,
    nameVariants: Vector[String] = Vector.empty,
    affiliationIds: Vector[String] = Vector.empty,
    mentionIds: Vector[String],
    identityConfidence: Double,
    resolutionPolicyVersion: String,
    provenance: Provenance
)

object CanonicalResearcher {
  given rw: ScholarPickler.ReadWriter[CanonicalResearcher] = ScholarPickler.macroRW
}

/** One author mention resolved to one researcher on one work (the `AUTHORED` fact). Keyed by
  * `mentionId`.
  *
  * @param authorOrdinal
  *   ZERO-BASED position in the author list. The one-based position used by
  *   `CoauthorPairCandidate.authorPositionA/B` is `AuthorPosition.fromOrdinal(authorOrdinal)`.
  * @param teamSize
  *   number of authors on the work
  * @param resolutionConfidence
  *   confidence of the mention-to-researcher decision, within [0, 1]
  */
final case class AuthorshipRecord(
    mentionId: String,
    workId: String,
    researcherId: String,
    authorOrdinal: Int,
    teamSize: Int,
    year: Option[Int] = None,
    resolutionConfidence: Double,
    provenance: Provenance
)

object AuthorshipRecord {
  given rw: ScholarPickler.ReadWriter[AuthorshipRecord] = ScholarPickler.macroRW
}

/** The resolved author team of one work. `researcherIds` are strictly ascending (sorted, no
  * duplicates), so pair expansion is deterministic.
  *
  * @param authorCount
  *   number of authors listed on the work, including unresolved mentions
  * @param unresolvedMentionIds
  *   mentions that did not resolve to a researcher
  */
final case class PublicationTeam(
    workId: String,
    year: Option[Int] = None,
    authorCount: Int,
    researcherIds: Vector[String],
    unresolvedMentionIds: Vector[String] = Vector.empty,
    provenance: Provenance
)

object PublicationTeam {
  given rw: ScholarPickler.ReadWriter[PublicationTeam] = ScholarPickler.macroRW
}

/** A publication venue. */
final case class Venue(
    venueId: String,
    name: String,
    normalizedName: String,
    externalIds: Map[String, String] = Map.empty,
    provenance: Provenance
)

object Venue {
  given rw: ScholarPickler.ReadWriter[Venue] = ScholarPickler.macroRW
}

/** An institution. `countryCode` is ISO 3166-1 alpha-2, upper case. */
final case class Institution(
    institutionId: String,
    name: String,
    normalizedName: String,
    countryCode: Option[String] = None,
    externalIds: Map[String, String] = Map.empty,
    provenance: Provenance
)

object Institution {
  given rw: ScholarPickler.ReadWriter[Institution] = ScholarPickler.macroRW
}

/** A research topic, optionally under a parent topic. The hierarchy is not ordered or checked: any
  * topic ID may be the parent of any other, a topic may be its own parent (`parentTopicId ==
  * topicId` passes), and there is no cycle check yet, so a consumer that walks parents must guard
  * against loops.
  */
final case class Topic(
    topicId: String,
    label: String,
    normalizedLabel: String,
    parentTopicId: Option[String] = None,
    externalIds: Map[String, String] = Map.empty,
    provenance: Provenance
)

object Topic {
  given rw: ScholarPickler.ReadWriter[Topic] = ScholarPickler.macroRW
}

/** One work-to-topic association asserted by one source (for example one entry of OpenAlex
  * `works.topics[]`). The key is `(workId, topicId, provenance.sourceDataset)`; there is no hashed
  * ID. A producer emits at most one link per key per run.
  *
  * @param workId
  *   a work ID (`IdFormat.isWorkId`)
  * @param topicId
  *   a topic ID (`IdFormat.isTopicId`): `openalex:T<digits>` or a hierarchy level
  * @param score
  *   the source's relevance score, finite and within [0, 1] when present. OpenAlex sample evidence:
  *   120 `works.topics[].score` values, minimum 0.0, maximum 0.9995, so the contract range is [0,
  *   1]
  * @param rank
  *   zero-based position in the source's topic list for this work, at least 0 when present
  */
final case class WorkTopicLink(
    workId: String,
    topicId: String,
    score: Option[Double] = None,
    rank: Option[Int] = None,
    provenance: Provenance
)

object WorkTopicLink {
  given rw: ScholarPickler.ReadWriter[WorkTopicLink] = ScholarPickler.macroRW
}

/** Institutional affiliation of an author with the years it was observed (OpenAlex
  * `authors.affiliations[]`: institution plus `years`).
  *
  * @param institutionId
  *   an institution ID (`IdFormat.isInstitutionId`)
  * @param years
  *   strictly ascending four-digit years; may be empty when the source lists none
  */
final case class AuthorAffiliation(institutionId: String, years: Vector[Int] = Vector.empty)

object AuthorAffiliation {
  given rw: ScholarPickler.ReadWriter[AuthorAffiliation] = ScholarPickler.macroRW
}

/** Author-level facts a source states about one of its own author records, before entity
  * resolution. It is NOT a `CanonicalResearcher` and carries no identity decision: it is evidence
  * for Phase 5. The key is `(source, sourceAuthorId)`; there is no hashed ID. `provenance`
  * `sourceDataset` must equal `source` and `sourceRecordId` must equal `sourceAuthorId`.
  *
  * @param sourceAuthorId
  *   the author's ID in the source. For `OPENALEX` it is the bare key `A<digits>`
  *   (`IdFormat.isBareOpenAlexAuthor`); for other sources any non-blank string
  * @param nameAlternatives
  *   other names the source lists (OpenAlex `display_name_alternatives`), each non-blank
  * @param orcid
  *   bare canonical ORCID iD (as `AuthorMention.orcid`), only when the source value is valid
  * @param institutionIds
  *   last known institutions (OpenAlex `last_known_institutions`), distinct
  * @param topicIds
  *   topics of the author (OpenAlex `topics[].id`), distinct, in source order
  * @param affiliations
  *   institution-with-years history (OpenAlex `affiliations[]`), one entry per institution
  * @param worksCount
  *   works attributed to the author by the source, not negative
  * @param citedByCount
  *   citations attributed to the author by the source, not negative
  *
  * Deliberately left out: topic counts (`topics[].count`), `counts_by_year`, `summary_stats`,
  * `x_concepts`, `block_key` (a source blocking hint, not a ScholarChain one), `raw_author_names`,
  * `observed_orcids`, and the source's `updated_date`.
  */
final case class AuthorEnrichment(
    source: SourceType,
    sourceAuthorId: String,
    displayName: String,
    nameAlternatives: Vector[String] = Vector.empty,
    orcid: Option[String] = None,
    institutionIds: Vector[String] = Vector.empty,
    topicIds: Vector[String] = Vector.empty,
    affiliations: Vector[AuthorAffiliation] = Vector.empty,
    worksCount: Option[Long] = None,
    citedByCount: Option[Long] = None,
    provenance: Provenance
)

object AuthorEnrichment {
  given rw: ScholarPickler.ReadWriter[AuthorEnrichment] = ScholarPickler.macroRW
}

/** One blocking-stage candidate pair for entity resolution (README Phase 4, "Emit MatchCandidate
  * records rather than final guesses"). It says two mentions or two works share a block; it is not
  * a decision. Phase 5 turns candidates into `MatchDecision`s.
  *
  * `leftId` and `rightId` are mention IDs (`RESEARCHER_MENTION`) or work IDs (`WORK`). Ordering is
  * enforced by the constructor exactly as for `CoauthorPairCandidate`: `leftId` must sort strictly
  * before `rightId` (see `PairOrder`), otherwise `ContractViolationException` with
  * `INVALID_PAIR_ORDER`. `candidateId` must equal
  * `StableIds.matchCandidateId(kind, leftId, rightId, blockType)`.
  *
  * WARNING: `new MatchCandidate(...)`, `apply`, and `copy` THROW `ContractViolationException` on a
  * reversed or equal pair. Producers in a mapper or Spark task must not call the constructor with
  * unchecked IDs: a throw fails and retries the task and leaves no reject counter. Build candidates
  * with `MatchCandidate.canonical` (it orders the pair, computes `candidateId`, and returns a
  * `Left` for a self pair or a malformed ID, which the job counts) or read them with
  * `Contracts.read`.
  *
  * @param blockKey
  *   the shared key (non-blank, at most 512 characters)
  * @param blockType
  *   the blocking rule that produced the key, for example `NAME_INITIALS`, `TITLE_YEAR`,
  *   `DOI_EXACT`; upper-case letters, digits and `_`, starting with a letter, at most 64 characters
  * @param blockSize
  *   number of members of the block (at least 2)
  * @param features
  *   named finite numbers computed for this pair (no NaN or infinity)
  * @param featureVersion
  *   version of the feature definitions
  */
final case class MatchCandidate(
    candidateId: String,
    kind: MatchCandidateKind,
    leftId: String,
    rightId: String,
    blockKey: String,
    blockType: String,
    blockSize: Int,
    features: Map[String, Double] = Map.empty,
    featureVersion: String,
    provenance: Provenance
) {
  // A null id is not an ordering violation; `Contracts.read` and `write` report it as MISSING_FIELD.
  if (leftId != null && rightId != null)
    PairOrder.check("leftId", leftId, rightId) match {
      case vs if vs.nonEmpty => throw new ContractViolationException(vs)
      case _                 => ()
    }
}

object MatchCandidate {
  given rw: ScholarPickler.ReadWriter[MatchCandidate] = ScholarPickler.macroRW

  private val BlockTypeRe = "^[A-Z][A-Z0-9_]{0,63}$".r

  /** Longest accepted `blockKey`. */
  val MaxBlockKeyLength = 512

  /** True for a block type: `[A-Z][A-Z0-9_]{0,63}`. */
  def isValidBlockType(s: String): Boolean = s != null && BlockTypeRe.matches(s)

  /** The candidate with the two IDs in canonical order and `candidateId` computed. A self pair is
    * `INVALID_PAIR_ORDER`; a malformed ID or block type is `MALFORMED_ID`. Field rules (block size,
    * features, key) are checked by `Contracts.write` / `Contracts.read`, not here.
    */
  def canonical(
      kind: MatchCandidateKind,
      x: String,
      y: String,
      blockKey: String,
      blockType: String,
      blockSize: Int,
      features: Map[String, Double],
      featureVersion: String,
      provenance: Provenance
  ): Either[Violation, MatchCandidate] =
    for {
      id <- StableIds.matchCandidateId(kind, x, y, blockType)
      pair <- PairOrder.canonical(x, y)
    } yield MatchCandidate(
      id,
      kind,
      pair._1,
      pair._2,
      blockKey,
      blockType,
      blockSize,
      features,
      featureVersion,
      provenance
    )
}

/** One entity-linkage decision (README "Entity linkage policy"). `runId` must equal
  * `provenance.runId`. `decidedAt` is an ISO-8601 UTC instant; it is the only timestamp in the
  * contracts, so a producer that needs byte-identical reruns passes the run's fixed start time.
  *
  * @param features
  *   features used, by name
  * @param rulesFired
  *   names of the match rules that fired
  * @param modelVersion
  *   model version when a model or LLM adjudicated
  * @param promptVersion
  *   prompt version when an LLM adjudicated
  * @param reasonCodes
  *   at least one reason code, also for REJECTED and UNRESOLVED
  */
final case class MatchDecision(
    sourceId: String,
    targetId: String,
    features: Map[String, Double] = Map.empty,
    rulesFired: Vector[String] = Vector.empty,
    decision: MatchOutcome,
    confidence: Double,
    reasonCodes: Vector[String],
    policyVersion: String,
    modelVersion: Option[String] = None,
    promptVersion: Option[String] = None,
    decidedAt: String,
    runId: String,
    provenance: Provenance
)

object MatchDecision {
  given rw: ScholarPickler.ReadWriter[MatchDecision] = ScholarPickler.macroRW
}
