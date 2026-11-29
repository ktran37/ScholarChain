package org.scholarchain.hadoop

/** The one counter group of every ScholarChain job (Hadoop group name = this enum's class name).
  * Pure code reports increments as `Counts` (enum -> Long) so it can be tested without Hadoop; the
  * job classes copy them into Hadoop counters.
  */
enum ScholarChainCounters extends java.lang.Enum[ScholarChainCounters] {
  // Required by the Phase 4 work order.
  case INPUT_RECORDS, ACCEPTED, REJECTED, DUPLICATE, CONFLICT, OVERSIZED_BLOCK, OVERSIZED_TEAM
  case EMITTED_PAIRS, MISSING_KEY, SCHEMA_FAILURE
  // Source- and rule-specific.
  case DBLPNOTE_STUB, UNSUPPORTED_RECORD_TYPE, EDITORS_NOT_AUTHORS, XML_MALFORMED
  case BAD_ENCODING
  case RECORD_TOO_LARGE, TRUNCATED_RECORD, DOI_PERCENT_REJECTED, DOI_INVALID, ORCID_INVALID
  case ROR_NORMALIZED, ROR_INVALID, YEAR_INVALID, VENUE_ID_INVALID, MENTIONS_EMITTED
  case WORKS_EMITTED, TOPICS_EMITTED, INSTITUTIONS_EMITTED, VENUES_EMITTED, EVIDENCE_EMITTED
  case VENUE_UNUSABLE
  // Stage B: enrichment and topic links (source-normalize).
  case AUTHOR_ENRICHMENT_EMITTED, WORK_TOPIC_LINKS_EMITTED, SCORE_INVALID, INSTITUTION_NO_ID
  case TOPIC_NO_ID, NO_AUTHOR_NAME
  // Stage B: team-pair job.
  case TEAMS_EMITTED, AUTHOR_PAPERS_EMITTED, EMPTY_TEAM, CROSS_SOURCE_WORK, SELECTED_WORKS_EMITTED
  // P04-LATE-01: pairs of teams above maxTeamSize (team-pair stream large-team-pairs).
  case LARGE_TEAM_PAIRS_EMITTED, LARGE_TEAM_PAIRS_SKIPPED
  // Stage B: blocking job.
  case BLOCKS_SEEN, BLOCK_SINGLETON, BLOCK_MEMBERS, MATCH_CANDIDATES_EMITTED, PAIR_DEDUP_SKIPPED
  case BLOCK_OVERFLOW_MEMBERS, BLOCKING_KEYS_EMITTED, OVERSIZED_TEAM_CONTEXT_SKIPPED
  case MENTIONS_WITHOUT_NAME_KEY, MENTIONS_WITHOUT_ANY_KEY
  // H2 CJK name keys (blocking job).
  case NAME_KEYS_CJK_EMITTED, NAME_CJK_NAME_TOO_LONG, NAME_CJK_INVALID_TEXT
  case NAME_CJK_COARSE_BLOCKS_DROPPED
  // P15-WO-38 per-block candidate cap (blocking job; only counted when the cap is on).
  case CAP_BLOCKS_CAPPED, CAP_MEMBERS_CAPPED, CAP_CANDIDATES_DROPPED, CAP_CANDIDATES_KEPT
  // Stage B: identifier-join job.
  case IDENTIFIER_LINKS_EMITTED, IDENTIFIER_KEYS_SINGLETON, IDENTIFIER_KEYS_SEEN
}

/** An immutable bag of counter increments. */
final case class Counts(values: Map[ScholarChainCounters, Long] = Map.empty) {
  def +(c: ScholarChainCounters): Counts = add(c, 1L)
  def add(c: ScholarChainCounters, n: Long): Counts =
    if (n == 0L) this else Counts(values.updated(c, values.getOrElse(c, 0L) + n))
  def ++(other: Counts): Counts =
    other.values.foldLeft(this)((acc, kv) => acc.add(kv._1, kv._2))
  def get(c: ScholarChainCounters): Long = values.getOrElse(c, 0L)

  /** Stable text form, ordered by counter name. */
  def render: String =
    values.toVector.sortBy(_._1.toString).map((k, v) => s"$k=$v").mkString(",")
}

object Counts {
  val empty: Counts = Counts()
}
