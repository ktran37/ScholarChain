package org.scholarchain.core

/** A record kind's schema version: the version writers emit and the versions readers accept. A
  * record whose `provenance.schemaVersion` is not in `readable` is rejected with
  * `UNSUPPORTED_SCHEMA_VERSION`. Adding a field, removing a field, or changing a field's meaning is
  * a new version; the old one stays in `readable` only while readers can still interpret it.
  */
final case class SchemaVersion(current: String, readable: Set[String]) {
  def supports(version: String): Boolean = version != null && readable.contains(version)
}

/** Schema versions of every top-level contract. The version string travels in
  * `provenance.schemaVersion` (README wire example: `"schemaVersion": "evidence-v1"`).
  *
  * Decided: lockstep. Schema upgrades are lockstep. There is one codec per type, unknown keys are
  * rejected on read, and the version sits inside `provenance` (so it can be read only after the
  * record is decoded). A reader therefore cannot choose an older decoder from the version: a
  * `work-v2` writer cannot be read by a `work-v1` reader, and `work-v1` files already stored cannot
  * be read by a `work-v2` codec whose fields differ. `SchemaVersion.readable` can list more than
  * one version only while every listed version has the same fields.
  *
  * A future v2 is therefore a planned, coordinated migration: the writer, the reader, and every
  * stored file change together (rewrite or reprocess the stored files), and the new reader is
  * deployed only after that. There is no rolling upgrade across schema versions, and no per-version
  * decoder selection.
  */
object SchemaVersions {

  private def only(version: String): SchemaVersion = SchemaVersion(version, Set(version))

  val Work: SchemaVersion = only("work-v1")
  val AuthorMention: SchemaVersion = only("author-mention-v1")
  val CanonicalResearcher: SchemaVersion = only("researcher-v1")
  val AuthorshipRecord: SchemaVersion = only("authorship-v1")
  val PublicationTeam: SchemaVersion = only("publication-team-v1")
  val CoauthorPairCandidate: SchemaVersion = only("coauthor-pair-candidate-v2")
  val CoauthorEdge: SchemaVersion = only("coauthor-edge-v1")
  val ResearcherMetrics: SchemaVersion = only("researcher-metrics-v1")
  val Venue: SchemaVersion = only("venue-v1")
  val Institution: SchemaVersion = only("institution-v1")
  val Topic: SchemaVersion = only("topic-v1")
  val MatchCandidate: SchemaVersion = only("match-candidate-v1")
  val WorkTopicLink: SchemaVersion = only("work-topic-link-v1")
  val AuthorEnrichment: SchemaVersion = only("author-enrichment-v1")
  val MatchDecision: SchemaVersion = only("match-decision-v1")
  val GraphNode: SchemaVersion = only("graph-node-v1")
  val GraphEdge: SchemaVersion = only("graph-edge-v1")
  val EvidenceItem: SchemaVersion = only("evidence-v1")
  val EvidenceBundle: SchemaVersion = only("evidence-bundle-v1")
  val QueryPlan: SchemaVersion = only("query-plan-v1")
  val AnswerClaim: SchemaVersion = only("answer-claim-v1")
  val AnswerResponse: SchemaVersion = only("answer-response-v1")

  /** Phase 5 entity-resolution contracts. `MatchDecision` (`match-decision-v1`) is unchanged. */
  val ResolutionDecision: SchemaVersion = only("resolution-decision-v1")
  val CanonicalLink: SchemaVersion = only("canonical-link-v1")

  /** Version of the configuration file format (`schemaVersion` at the root of a config file). */
  val Config: SchemaVersion = only("config-v1")

  val all: Vector[SchemaVersion] = Vector(
    Work,
    AuthorMention,
    CanonicalResearcher,
    AuthorshipRecord,
    PublicationTeam,
    CoauthorPairCandidate,
    CoauthorEdge,
    ResearcherMetrics,
    Venue,
    Institution,
    Topic,
    MatchCandidate,
    WorkTopicLink,
    AuthorEnrichment,
    MatchDecision,
    GraphNode,
    GraphEdge,
    EvidenceItem,
    EvidenceBundle,
    QueryPlan,
    AnswerClaim,
    AnswerResponse,
    Config
  )

  /** Contracts added after the Phase 3 set in `all`. Kept apart so that `all` (which the Hadoop
    * pipeline folds into its producer versions and run IDs) is unchanged for Phase 4 outputs.
    */
  val resolution: Vector[SchemaVersion] = Vector(ResolutionDecision, CanonicalLink)

  /** Every known contract version: `all` plus `resolution`. */
  val allKnown: Vector[SchemaVersion] = all ++ resolution
}
