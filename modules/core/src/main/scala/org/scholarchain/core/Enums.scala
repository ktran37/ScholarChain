package org.scholarchain.core

/** Dataset of origin for a record, or `DERIVED` for values the ScholarChain pipeline computes. The
  * wire value is `id` (lowercase, as in the README evidence example `"sourceDataset": "s2orc"`).
  * The ids must equal the dataset keys of `datasets/dataset-manifest.yaml`; a mismatch is a
  * contract change. Selection follows the README dataset table.
  */
enum SourceType(val id: String) {
  case DBLP extends SourceType("dblp")
  case OPENALEX extends SourceType("openalex")
  case OPENCITATIONS extends SourceType("opencitations")
  case CROSSREF extends SourceType("crossref")
  case ARXIV extends SourceType("arxiv")
  case ORCID extends SourceType("orcid")
  case SEMANTIC_SCHOLAR extends SourceType("semantic-scholar")
  case S2ORC extends SourceType("s2orc")
  case PAPERS_WITH_CODE extends SourceType("papers-with-code")

  /** Values computed by ScholarChain jobs (metrics, graph, summaries), not read from a dataset. */
  case DERIVED extends SourceType("derived")
}

/** Entity-linkage decision (README "Entity linkage policy"). Wire value: the case name. */
enum MatchOutcome {
  case ACCEPTED, REJECTED, UNRESOLVED, CONFLICT
}

/** What a `MatchCandidate` pairs: two author mentions (ids `am-v1:...`) or two works. Wire value:
  * the case name.
  */
enum MatchCandidateKind {
  case RESEARCHER_MENTION, WORK

  /** True if `id` has the format of this kind's entity ID (mention ID or work ID). */
  def isValidId(id: String): Boolean = this match {
    case RESEARCHER_MENTION => IdFormat.isMentionId(id)
    case WORK               => IdFormat.isWorkId(id)
  }
}

/** Kind of an evidence item. Wire value: the case name. Graph facts are deterministic outputs of
  * the graph and metric stores; semantic context is descriptive text that never proves a count,
  * path, or metric (README "EvidenceBuilderAgent").
  */
enum EvidenceType {
  case METRIC_RECORD, COAUTHOR_EDGE, GRAPH_PATH, PUBLICATION, COMMUNITY_RECORD, IDENTITY_RESOLUTION
  case TEXT_CHUNK, PROFILE_SUMMARY

  /** True for deterministic graph, metric, and identity facts; false for semantic context. */
  def isGraphFact: Boolean = this match {
    case TEXT_CHUNK | PROFILE_SUMMARY => false
    case _                            => true
  }

  /** The type name in an evidence ID: lowercase, with `-` for `_` (`TEXT_CHUNK` is `text-chunk`).
    */
  def slug: String = toString.toLowerCase(java.util.Locale.ROOT).replace('_', '-')
}

/** Collaboration measures a question can rank by (README "What must be measured"). Wire value: the
  * case name.
  */
enum CollaborationMetric {

  /** `P_r` */
  case PUBLICATION_COUNT

  /** `C_r`, collaboration breadth */
  case DISTINCT_COAUTHOR_COUNT

  /** `T_r` */
  case TOTAL_COAUTHOR_OCCURRENCES

  /** `A_r` */
  case AVERAGE_COAUTHORS_PER_PAPER

  /** `M_r` */
  case MAXIMUM_COAUTHORS_ON_ONE_PAPER

  /** `W_r`, collaboration intensity */
  case WEIGHTED_DEGREE

  /** The selected bridge measure; the algorithm is named in the metric record. */
  case BRIDGE_SCORE
  case CORENESS
}

/** Allowlisted plan operations (README "QueryPlannerAgent"). Wire value: the case name. */
enum QueryOperation {
  case RESEARCHER_RANKING, MAXIMUM_TEAM_SIZE, DIRECT_COAUTHORS, SHORTEST_PATH, COMPONENT_LOOKUP
  case COMMUNITY_COMPARISON, BRIDGE_RANKING, TEMPORAL_COMPARISON, TOPIC_FILTER
  case INSTITUTION_FILTER, SEMANTIC_EXPLANATION
}

/** Claim verification outcome (README "ClaimVerificationAgent"). Wire value: the case name. */
enum VerificationStatus {
  case VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED, CONFLICTING
}

/** Graph node classes (README "Research graph model"). Wire value: the case name, which is the
  * README class name.
  */
enum GraphNodeType {
  case Researcher, AuthorMention, Work, Venue, Institution, Topic, TextChunk, DatasetSnapshot
}

/** Graph edge classes (README "Research graph model"). Wire value: the case name. */
enum GraphEdgeType {
  case AUTHORED, RESOLVES_TO, COAUTHORED_WITH, PUBLISHED_IN, AFFILIATED_WITH, HAS_TOPIC
  case DERIVED_FROM, SUPPORTED_BY

  /** `COAUTHORED_WITH` is an undirected logical relationship: its endpoints are stored in the
    * canonical pair order (see `PairOrder`). Every other class is directed.
    */
  def undirected: Boolean = this == COAUTHORED_WITH
}

// ---- Wire codecs. Companions live in this file because a companion must share the enum's file. ----

object SourceType {
  given rw: ScholarPickler.ReadWriter[SourceType] =
    ScholarPickler.enumRW("SourceType", values.toSeq)(_.id)
}

object MatchOutcome {
  given rw: ScholarPickler.ReadWriter[MatchOutcome] =
    ScholarPickler.enumRW("MatchOutcome", values.toSeq)(_.toString)
}

object MatchCandidateKind {
  given rw: ScholarPickler.ReadWriter[MatchCandidateKind] =
    ScholarPickler.enumRW("MatchCandidateKind", values.toSeq)(_.toString)
}

object EvidenceType {
  given rw: ScholarPickler.ReadWriter[EvidenceType] =
    ScholarPickler.enumRW("EvidenceType", values.toSeq)(_.toString)
}

object CollaborationMetric {
  given rw: ScholarPickler.ReadWriter[CollaborationMetric] =
    ScholarPickler.enumRW("CollaborationMetric", values.toSeq)(_.toString)
}

object QueryOperation {
  given rw: ScholarPickler.ReadWriter[QueryOperation] =
    ScholarPickler.enumRW("QueryOperation", values.toSeq)(_.toString)
}

object VerificationStatus {
  given rw: ScholarPickler.ReadWriter[VerificationStatus] =
    ScholarPickler.enumRW("VerificationStatus", values.toSeq)(_.toString)
}

object GraphNodeType {
  given rw: ScholarPickler.ReadWriter[GraphNodeType] =
    ScholarPickler.enumRW("GraphNodeType", values.toSeq)(_.toString)
}

object GraphEdgeType {
  given rw: ScholarPickler.ReadWriter[GraphEdgeType] =
    ScholarPickler.enumRW("GraphEdgeType", values.toSeq)(_.toString)
}
