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
  * one version only while every listed version has the same fields, with one exception:
  *
  * Additive, read-compatible bump (first used by `canonical-link-v2`; also
  * `researcher-resolution-v2` and `researcher-uncertainty-v2`). A new version that only adds fields
  * with a default (an empty collection or `None`) keeps the older version readable, because the one
  * codec reads an older record (which lacks the field) into the default. Conditions: the field's
  * scaladoc says what the default means in an older record (usually "not assessed"); the validator
  * refuses a non-default value in a record of the older version; writers always emit the current
  * version (and, with `serializeDefaults`, the new field). Readers of the older version's code
  * still cannot read new records (an unknown key is refused), so writer and reader code still
  * deploy together; only the stored older files need no rewrite.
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

  /** `canonical-link-v2` (Phase 11, P11-REPAIR-04) adds `CanonicalLink.uncertainty`. It is an
    * additive, read-compatible bump (see the rule above): `canonical-link-v1` stays readable, a v1
    * record reads with `uncertainty` empty (meaning not assessed), and a v1 record that carries an
    * uncertainty is refused.
    */
  val CanonicalLink: SchemaVersion =
    SchemaVersion("canonical-link-v2", Set("canonical-link-v1", "canonical-link-v2"))

  /** Phase 6 Spark analytics contracts (`AnalyticsModel`, `SemanticSummaryModel`,
    * `SparkManifestModel`). Kept out of `all`, like `resolution`, so the Hadoop producer versions
    * and run IDs that fold `all` are unchanged.
    */
  /** `researcher-resolution-v2` (Phase 11, P11-REPAIR-10) adds
    * `ResearcherResolution.rejectedPairDecisionIds`. Additive and read-compatible (see the rule
    * above): `researcher-resolution-v1` stays readable and reads with the field `None` (not
    * assessed); a v1 record that carries the field is refused.
    */
  val ResearcherResolution: SchemaVersion =
    SchemaVersion(
      "researcher-resolution-v2",
      Set("researcher-resolution-v1", "researcher-resolution-v2")
    )
  val ComponentMembership: SchemaVersion = only("component-membership-v1")
  val ComponentRecord: SchemaVersion = only("component-v1")
  val CommunityMembership: SchemaVersion = only("community-membership-v1")
  val CommunityRecord: SchemaVersion = only("community-v1")
  val CrossCommunityEdge: SchemaVersion = only("cross-community-edge-v1")
  val PathEvidence: SchemaVersion = only("path-evidence-v1")
  val BridgeRecord: SchemaVersion = only("bridge-v1")
  val CorenessRecord: SchemaVersion = only("coreness-v1")

  /** `researcher-uncertainty-v2` (Phase 11, P11-REPAIR-10) adds `researcherFlaggedMerge`,
    * `flaggedLinkedCoauthorCount` and `flaggedLinkedEdgeWeight`, and counts flagged LINKED
    * coauthors in the two shares when they are present. Additive and read-compatible:
    * `researcher-uncertainty-v1` stays readable and reads with the three fields `None` (not
    * assessed), for which the shares keep the v1 formula; a v1 record that carries them is refused.
    */
  val ResearcherUncertainty: SchemaVersion =
    SchemaVersion(
      "researcher-uncertainty-v2",
      Set("researcher-uncertainty-v1", "researcher-uncertainty-v2")
    )
  val SemanticSummary: SchemaVersion = only("semantic-summary-v1")
  val SparkRunManifest: SchemaVersion = only("spark-run-manifest-v1")
  val LoadManifest: SchemaVersion = only("load-manifest-v1")

  /** Phase 6 Spark output tables (`AnalyticsTablesModel`, P6-WO-01b), also outside `all`. */
  val WorkResolutionRecord: SchemaVersion = only("work-resolution-v1")
  val EdgeSupportRecord: SchemaVersion = only("edge-support-v1")
  val DropRecord: SchemaVersion = only("drop-record-v1")
  val CollaborationStatsRecord: SchemaVersion = only("collaboration-stats-v1")
  val ComponentSummaryRecord: SchemaVersion = only("component-summary-v1")
  val DistanceEstimateRecord: SchemaVersion = only("distance-estimate-v1")
  val TemporalChangeRecord: SchemaVersion = only("temporal-change-v1")
  val CommunityMatchRecord: SchemaVersion = only("community-match-v1")
  val WindowSummaryRecord: SchemaVersion = only("window-summary-v1")

  /** Phase 7 graph-edge record (`AffiliationModel`, P7-WO-01b): the AFFILIATED_WITH edge between a
    * researcher and an institution. Kept out of `all`, like `resolution` and `analytics`, so the
    * Hadoop producer versions and run IDs that fold `all` are unchanged; listed in `graphEdges`.
    */
  val AffiliationEdge: SchemaVersion = only("affiliation-edge-v1")

  /** Phase 7 loader file layout (`NeptuneCsv`): the Neptune openCypher CSV column layout of every
    * implemented node label and relationship type. It versions a FILE LAYOUT, not a JSON record: no
    * record's `provenance.schemaVersion` carries it, so it is outside `all` (Hadoop run IDs are
    * unchanged) and outside `allKnown`; it is listed in `fileLayouts`. A NEPTUNE CSV `LoadEntry`
    * and a CSV `OutputTable` carry it as their `schemaVersion`. A change to any layout's columns,
    * order, types, or ID rule is `neptune-opencypher-csv-v2`.
    */
  val NeptuneOpenCypherCsv: SchemaVersion = only("neptune-opencypher-csv-v1")

  /** Version of the configuration file format (`schemaVersion` at the root of a config file). */
  val Config: SchemaVersion = only("config-v1")

  /** Version of the Spark analytics configuration document (`schemaVersion` at its root). It is a
    * separate document from `config-v1`, so `config-v1` and the Hadoop run IDs are unchanged.
    */
  val SparkAnalyticsConfig: SchemaVersion = only("spark-analytics-config-v1")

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

  /** Phase 6 Spark analytics record contracts, kept apart from `all` for the same reason as
    * `resolution`. The configuration document version `SparkAnalyticsConfig` is listed in
    * `configDocuments`, not here.
    */
  val analytics: Vector[SchemaVersion] = Vector(
    ResearcherResolution,
    ComponentMembership,
    ComponentRecord,
    CommunityMembership,
    CommunityRecord,
    CrossCommunityEdge,
    PathEvidence,
    BridgeRecord,
    CorenessRecord,
    ResearcherUncertainty,
    SemanticSummary,
    SparkRunManifest,
    LoadManifest,
    WorkResolutionRecord,
    EdgeSupportRecord,
    DropRecord,
    CollaborationStatsRecord,
    ComponentSummaryRecord,
    DistanceEstimateRecord,
    TemporalChangeRecord,
    CommunityMatchRecord,
    WindowSummaryRecord
  )

  /** Phase 7 graph-edge record contracts, kept apart from `all` for the same reason as `resolution`
    * and `analytics`.
    */
  val graphEdges: Vector[SchemaVersion] = Vector(AffiliationEdge)

  /** Configuration document versions added after `config-v1` (which is in `all`). */
  val configDocuments: Vector[SchemaVersion] = Vector(SparkAnalyticsConfig)

  /** Loader file layouts (not records), accepted only as the `schemaVersion` of a load entry or an
    * output table (`ManifestCheck.knownSchema`), never in a provenance.
    */
  val fileLayouts: Vector[SchemaVersion] = Vector(NeptuneOpenCypherCsv)

  /** Every known record and configuration contract version: `all`, `resolution`, `analytics`,
    * `graphEdges`, and `configDocuments`. File layouts are in `fileLayouts`, not here.
    */
  val allKnown: Vector[SchemaVersion] =
    all ++ resolution ++ analytics ++ graphEdges ++ configDocuments
}
