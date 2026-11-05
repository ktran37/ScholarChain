package org.scholarchain.core

/** One author as written on one work, before entity resolution (README "AuthorMention"). The
  * mention ID is `StableIds.mentionId(workId, ordinal)`.
  *
  * @param ordinal
  *   zero-based position in the source author list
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
  *   zero-based position in the author list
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
