package org.scholarchain.core

import ViolationCode.*

/** Phase 6 graph-analytics contracts: researcher resolution status, components, communities,
  * cross-community edges, path evidence, bridge measures, coreness, and per-researcher uncertainty.
  *
  * Shared rules (beyond those in `Validator`):
  *   - every record is scoped to one graph window and one graph `policyVersion` (the
  *     `GraphConfig.policyVersion` used in coauthor edge IDs);
  *   - constructors do NOT throw on bad IDs or pair order (only `TimeWindow` throws, on an invalid
  *     window); the validators report every problem, so a Spark task that builds records from
  *     unchecked data gets a `Left` from `Contracts.write` and can count it;
  *   - IDs that hash other fields are recomputed and compared (`MALFORMED_ID` on a mismatch).
  *
  * None of these records changes `CoauthorEdge`, `ResearcherMetrics`, `PairOrder`, or an existing
  * schema version.
  */
private[core] object AnalyticsCheck {

  def v(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  /** The largest seed magnitude that survives a JSON number (2^53), as for `BridgeConfig`. */
  val MaxSafeSeed: Long = 9007199254740992L

  private val AlgorithmNameRe = "^[A-Za-z][A-Za-z0-9._-]{0,63}(?:/[0-9]{1,9})?$".r

  def window(path: String, w: TimeWindow): Vector[Violation] =
    if (w == null) v(MISSING_FIELD, path, "is required") else Vector.empty

  /** A share in [0, 1] (not a confidence, so the code is `INVALID_VALUE`). */
  def share(path: String, d: Double): Vector[Violation] =
    if (d.isNaN || d.isInfinite || d < 0.0 || d > 1.0)
      v(INVALID_VALUE, path, s"must be a share within [0, 1], got $d")
    else Vector.empty

  def seed(path: String, s: Long): Vector[Violation] =
    if (s >= -MaxSafeSeed && s <= MaxSafeSeed) Vector.empty
    else v(INVALID_VALUE, path, "must be within the JSON-safe integer range +/- 2^53")

  def algorithmName(path: String, s: String): Vector[Violation] =
    if (s != null && AlgorithmNameRe.matches(s)) Vector.empty
    else
      v(
        INVALID_VALUE,
        path,
        "must be an algorithm name such as label-propagation/1: a letter, then up to 63 letters, digits, '.', '_' or '-', optionally /<version>"
      )

  def researcher(path: String, id: String): Vector[Violation] =
    Check.id(path, id, IdFormat.isResearcherId, "researcher ID")

  /** Works supporting an edge or hop: at least one, valid, strictly ascending, at most `count`. */
  def supportingWorks(path: String, works: Vector[String], count: Long): Vector[Violation] =
    (if (works.isEmpty) v(INVALID_VALUE, path, "must list at least one work") else Vector.empty) ++
      Check.ids(path, works, IdFormat.isWorkId, "work ID") ++
      Check.strictlyAscending(path, works) ++
      (if (works.size.toLong > count)
         v(INCONSISTENT_RECORD, path, "lists more works than jointPublicationCount")
       else Vector.empty)

  /** First and last collaboration years: ordered, four-digit, and inside the window. */
  def collaborationYears(
      first: Int,
      last: Int,
      w: TimeWindow,
      prefix: String = ""
  ): Vector[Violation] =
    (if (first > last)
       v(INVALID_TIME_WINDOW, s"${prefix}firstCollaborationYear", "exceeds lastCollaborationYear")
     else Vector.empty) ++
      TimeWindow.yearRange(s"${prefix}firstCollaborationYear", first) ++
      TimeWindow.yearRange(s"${prefix}lastCollaborationYear", last) ++
      (if (w != null && first < w.startYear)
         v(INCONSISTENT_RECORD, s"${prefix}firstCollaborationYear", "is before the window start")
       else Vector.empty) ++
      (if (w != null && last > w.endYear)
         v(INCONSISTENT_RECORD, s"${prefix}lastCollaborationYear", "is after the window end")
       else Vector.empty)

  /** The coauthor edge ID of two researchers in a window must equal `edgeId`. */
  def coauthorEdge(
      path: String,
      edgeId: String,
      a: String,
      b: String,
      w: TimeWindow,
      policyVersion: String
  ): Vector[Violation] =
    if (!IdFormat.isCoauthorEdgeId(edgeId)) v(MALFORMED_ID, path, "is not a valid coauthor edge ID")
    else if (
      w != null && IdFormat.isResearcherId(a) && IdFormat.isResearcherId(b) && a != b &&
      policyVersion != null && policyVersion.trim.nonEmpty &&
      StableIds.coauthorEdgeId(a, b, w, policyVersion) != Right(edgeId)
    )
      v(
        MALFORMED_ID,
        path,
        "does not equal the coauthor edge ID of the pair, window, and policyVersion"
      )
    else Vector.empty

  /** Maximum number of undirected edges among `n` vertices. */
  def maxEdges(n: Long): Long = if (n < 2) 0L else n * (n - 1) / 2

  def algorithm(path: String, a: AlgorithmParameters): Vector[Violation] =
    if (a == null) v(MISSING_FIELD, path, "is required")
    else Check.at(path, AlgorithmParameters.validator.validate(a))

  /** The algorithm must have recorded convergence within its iteration cap. */
  def converged(path: String, a: AlgorithmParameters): Vector[Violation] =
    if (a == null || a.converged.contains(true)) Vector.empty
    else
      v(
        INCONSISTENT_RECORD,
        s"$path.converged",
        "must be true: an unconverged run must not publish these records (record it as an invariant failure in the run manifest)"
      )
}

/** Resolution status of one researcher node in the Phase 6 graph. Wire value: the case name.
  *
  *   - `LINKED`: the node is a canonical researcher built from `CanonicalLink`s with `LinkStatus`
  *     `LINKED` (accepted identity decisions only);
  *   - `UNLINKED`: a mention with no accepted link and no unresolved or conflict decision (its link
  *     is `SINGLETON`, or it has no link);
  *   - `UNRESOLVED`: a mention whose identity decisions are unresolved (`LinkStatus.UNRESOLVED`);
  *   - `CONFLICT`: a mention kept out of a merge by an identifier conflict
  *     (`LinkStatus.CONFLICTED`).
  *
  * A node that is not `LINKED` is the singleton of its one mention and is never merged.
  *
  * A merge whose cluster contains a `REJECTED` pair (`LinkUncertaintyReason`
  * `CLUSTER_CONTAINS_REJECTED_PAIR`) keeps the status `LINKED`: it is not split and has no status
  * of its own. The flag travels in `ResearcherResolution.rejectedPairDecisionIds` and
  * `ResearcherUncertainty` (v2), not in this enum, whose wire values are unchanged.
  */
enum ResearcherResolutionStatus {
  case LINKED, UNLINKED, UNRESOLVED, CONFLICT

  /** True for the three statuses whose node is an unmerged singleton mention. STATUS ONLY: a
    * `LINKED` node can still be uncertain (a flagged merge); use `ResearcherResolution.isUncertain`
    * or `ResearcherUncertainty.researcherIsUncertain` for the record-level answer.
    */
  def isUncertain: Boolean = this != LINKED
}

object ResearcherResolutionStatus {
  given rw: ScholarPickler.ReadWriter[ResearcherResolutionStatus] =
    ScholarPickler.enumRW("ResearcherResolutionStatus", values.toSeq)(_.toString)

  /** The status of a mention from the status of its one `RESEARCHER_IDENTITY` canonical link under
    * the run's policy version (`None`: the mention has no link). A mention with two or more links
    * under one policy version is an integrity violation for the producer to count, not an input to
    * this function. (The reference resolver run `run-0109b636da94fba846cb97d3dc893c64` has exactly
    * one link per member.)
    */
  def fromLinkStatus(status: Option[LinkStatus]): ResearcherResolutionStatus = status match {
    case Some(LinkStatus.LINKED)     => LINKED
    case Some(LinkStatus.UNRESOLVED) => UNRESOLVED
    case Some(LinkStatus.CONFLICTED) => CONFLICT
    case _                           => UNLINKED
  }
}

/** Outcome of one bounded shortest-path query. Wire value: the case name.
  *
  *   - `FOUND`: a shortest path of at most `depthBound` hops was found;
  *   - `NO_PATH`: the BFS frontier emptied before the bound, so the endpoints are in different
  *     components (proved, not estimated);
  *   - `BEYOND_DEPTH_BOUND`: the bound was reached with a non-empty frontier; a longer path may
  *     exist;
  *   - `ENDPOINT_NOT_IN_GRAPH`: the source or target has no node in this window's graph.
  */
enum PathStatus {
  case FOUND, NO_PATH, BEYOND_DEPTH_BOUND, ENDPOINT_NOT_IN_GRAPH
}

object PathStatus {
  given rw: ScholarPickler.ReadWriter[PathStatus] =
    ScholarPickler.enumRW("PathStatus", values.toSeq)(_.toString)
}

/** Name and parameters of one algorithm run, recorded next to its output (README Phase 6 "Record
  * algorithm parameters and approximation strategy").
  *
  * @param name
  *   algorithm name and version, for example `min-label-propagation/1`, `label-propagation/1`,
  *   `k-core-peeling/1`, `sampled-brandes/1`
  * @param seed
  *   random seed, within +/- 2^53, when the algorithm samples
  * @param sampleSize
  *   number of sampled sources, at least 1, when the algorithm samples
  * @param maxIterations
  *   the configured iteration cap, at least 1, for an iterative algorithm
  * @param iterationsRun
  *   iterations actually run, within [0, maxIterations]
  * @param converged
  *   whether the run reached a fixed point; `false` requires `iterationsRun == maxIterations` (the
  *   run stopped at the cap), and `converged` requires both iteration fields
  */
final case class AlgorithmParameters(
    name: String,
    seed: Option[Long] = None,
    sampleSize: Option[Int] = None,
    maxIterations: Option[Int] = None,
    iterationsRun: Option[Int] = None,
    converged: Option[Boolean] = None
)

object AlgorithmParameters {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[AlgorithmParameters] = ScholarPickler.macroRW

  given validator: Validator[AlgorithmParameters] = a =>
    algorithmName("name", a.name) ++
      a.seed.toVector.flatMap(seed("seed", _)) ++
      a.sampleSize.toVector.flatMap(n => Check.atLeast("sampleSize", n.toLong, 1L)) ++
      a.maxIterations.toVector.flatMap(n => Check.atLeast("maxIterations", n.toLong, 1L)) ++
      a.iterationsRun.toVector.flatMap(n => Check.atLeast("iterationsRun", n.toLong, 0L)) ++
      ((a.iterationsRun, a.maxIterations) match {
        case (Some(run), Some(max)) if run > max =>
          v(INCONSISTENT_RECORD, "iterationsRun", "exceeds maxIterations")
        case (Some(_), None) =>
          v(INCONSISTENT_RECORD, "maxIterations", "is required when iterationsRun is recorded")
        case _ => Vector.empty
      }) ++
      (a.converged match {
        case Some(_) if a.iterationsRun.isEmpty || a.maxIterations.isEmpty =>
          v(INCONSISTENT_RECORD, "converged", "needs iterationsRun and maxIterations")
        case Some(false) if a.iterationsRun != a.maxIterations =>
          v(
            INCONSISTENT_RECORD,
            "converged",
            "false needs iterationsRun == maxIterations (a run that stops early has converged)"
          )
        case _ => Vector.empty
      })
}

/** Resolution status of one researcher node (`researcher-resolution-v2`; `researcher-resolution-v1`
  * stays readable), keyed by `researcherId`. It is a separate record so that `CanonicalResearcher`
  * (`researcher-v1`) keeps its schema version; join on `researcherId`. A graph-node property
  * carrying the status uses the key `ResearcherResolution.NodePropertyKey`.
  *
  * Invariants:
  *   - `mentionIds` strictly ascending, at least one;
  *   - a non-`LINKED` node has exactly one mention, and `researcherId` equals
  *     `StableIds.identityId(that mention ID)`: the provisional singleton ID of the Hadoop
  *     pre-resolution identity. An unlinked mention therefore never takes an external ID (for
  *     example the `canonicalId` of an `UNRESOLVED` link), so it can never collide with, and be
  *     silently merged into, a `LINKED` node;
  *   - `LINKED` needs at least one canonical link ID; `UNRESOLVED` and `CONFLICT` need at least one
  *     decision ID (the decisions that left the mention undecided);
  *   - `canonicalLinkIds` and `decisionIds` strictly ascending;
  *   - `rejectedPairDecisionIds` (v2): see the parameter.
  *
  * Uncertainty of the node: `isUncertain` is true for a non-`LINKED` status AND for a flagged merge
  * (a `LINKED` node whose cluster contains a `REJECTED` pair). Consumers that must not present a
  * flagged merge as certain use `isUncertain`, not `status.isUncertain`.
  *
  * @param rejectedPairDecisionIds
  *   (v2; the LAST parameter, so positional constructor calls written for v1 still compile) whether
  *   this node's merge spans a `REJECTED` pair (`LinkUncertaintyReason`
  *   `CLUSTER_CONTAINS_REJECTED_PAIR`), as three states:
  *   - `None`: not assessed. Required for every non-`LINKED` node (not a merge); for a `LINKED`
  *     node it means the node's canonical links were `canonical-link-v1` (written before clusters
  *     were checked). A `researcher-resolution-v1` record always reads as `None`, and a v1 record
  *     that carries `Some` is refused;
  *   - `Some(empty)`: a `LINKED` node, assessed and certain;
  *   - `Some(ids)`: a `LINKED` node that is a flagged merge; `ids` are the `ResolutionDecision` IDs
  *     of the `REJECTED` decisions between two members of its cluster, valid, strictly ascending,
  *     and none of them in `decisionIds` (a rejected pair does not support the merge).
  *
  * The producer's rule for a `LINKED` node is `ResearcherResolution.rejectedPairDecisionIdsOf` over
  * the node's canonical links (those named in `canonicalLinkIds`).
  */
final case class ResearcherResolution(
    researcherId: String,
    status: ResearcherResolutionStatus,
    mentionIds: Vector[String],
    canonicalLinkIds: Vector[String] = Vector.empty,
    decisionIds: Vector[String] = Vector.empty,
    resolutionPolicyVersion: String,
    provenance: Provenance,
    rejectedPairDecisionIds: Option[Vector[String]] = None
) {

  /** True when the merge uncertainty was assessed (`rejectedPairDecisionIds` is present). */
  def mergeUncertaintyAssessed: Boolean =
    rejectedPairDecisionIds != null && rejectedPairDecisionIds.isDefined

  /** Why this node's merge is uncertain: `CLUSTER_CONTAINS_REJECTED_PAIR` for a flagged `LINKED`
    * node, otherwise empty. Not serialized (derived from `rejectedPairDecisionIds`).
    */
  def uncertaintyReasons: Vector[LinkUncertaintyReason] =
    if (
      status == ResearcherResolutionStatus.LINKED && rejectedPairDecisionIds != null &&
      rejectedPairDecisionIds.exists(ids => ids != null && ids.nonEmpty)
    )
      Vector(LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR)
    else Vector.empty

  /** True for a `LINKED` node whose merge spans a `REJECTED` pair. */
  def isFlaggedMerge: Boolean = uncertaintyReasons.nonEmpty

  /** True when the node must not be presented as certain: a non-`LINKED` status or a flagged merge.
    * A `LINKED` node that was not assessed (`None`) is not uncertain by this test (the v1
    * behaviour); `mergeUncertaintyAssessed` tells the two apart.
    */
  def isUncertain: Boolean = (status != null && status.isUncertain) || isFlaggedMerge
}

object ResearcherResolution {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[ResearcherResolution] = ScholarPickler.macroRW

  /** Graph-node property key for the status (value: the status's wire name). */
  val NodePropertyKey: String = "resolutionStatus"

  /** Readable versions written before `rejectedPairDecisionIds` existed. */
  private val BeforeMergeUncertainty = Set("researcher-resolution-v1")

  /** The `rejectedPairDecisionIds` of a `LINKED` node from its `RESEARCHER_IDENTITY` canonical
    * links (the links named in `canonicalLinkIds`; every link of one flagged cluster carries the
    * same entry, so the union equals each link's list):
    *   - some link flagged: `Some(the union of their CLUSTER_CONTAINS_REJECTED_PAIR decision IDs,
    *     distinct and ascending)`; a flag is never hidden by an unassessed sibling link;
    *   - no link flagged and every link assessed (`CanonicalLink.uncertaintyAssessed`, that is
    *     `canonical-link-v2`): `Some(empty)`;
    *   - otherwise (no links, or a `canonical-link-v1` link and no flag): `None`.
    *
    * A non-`LINKED` node always carries `None`; do not call this for it.
    */
  def rejectedPairDecisionIdsOf(links: Iterable[CanonicalLink]): Option[Vector[String]] = {
    val ls = links.iterator.filter(_ != null).toVector
    val flagged = ls.flatMap(_.rejectedPairDecisionIds).distinct.sorted
    if (flagged.nonEmpty) Some(flagged)
    else if (ls.nonEmpty && ls.forall(_.uncertaintyAssessed)) Some(Vector.empty)
    else None
  }

  private def mergeUncertaintyRules(r: ResearcherResolution): Vector[Violation] =
    r.rejectedPairDecisionIds match {
      case null => v(MISSING_FIELD, "rejectedPairDecisionIds", "must be None, not a null reference")
      case None => Vector.empty
      case Some(ids) =>
        val path = "rejectedPairDecisionIds"
        val linked =
          if (r.status == null || r.status == ResearcherResolutionStatus.LINKED) Vector.empty
          else
            v(
              INCONSISTENT_RECORD,
              path,
              s"must be absent (null) on a ${r.status} node: only a LINKED node is a merge"
            )
        val wellFormed =
          if (ids == null) v(MISSING_FIELD, path, "must not be null inside Some")
          else
            Check.ids(path, ids, IdFormat.isResolutionDecisionId, "decision ID") ++
              (if (ids.contains(null)) Vector.empty else Check.strictlyAscending(path, ids)) ++
              (if (r.decisionIds != null && ids.exists(r.decisionIds.contains))
                 v(
                   INCONSISTENT_RECORD,
                   path,
                   "must not list a decision that is also in decisionIds (a rejected pair does not support the merge)"
                 )
               else Vector.empty)
        val version =
          if (r.provenance != null && BeforeMergeUncertainty.contains(r.provenance.schemaVersion))
            v(
              INCONSISTENT_RECORD,
              path,
              s"is a researcher-resolution-v2 field; a ${r.provenance.schemaVersion} record must not carry it"
            )
          else Vector.empty
        linked ++ wellFormed ++ version
    }

  given validator: Validator[ResearcherResolution] = r => {
    val statusOk = r.status != null
    val mentions =
      (if (r.mentionIds.isEmpty) v(INVALID_VALUE, "mentionIds", "must list at least one mention")
       else Vector.empty) ++
        Check.ids("mentionIds", r.mentionIds, IdFormat.isMentionId, "mention ID") ++
        Check.strictlyAscending("mentionIds", r.mentionIds)
    val singleton =
      if (!statusOk || r.status == ResearcherResolutionStatus.LINKED) Vector.empty
      else if (r.mentionIds.size != 1)
        v(
          INCONSISTENT_RECORD,
          "mentionIds",
          s"a ${r.status} node is the singleton of exactly one mention"
        )
      else if (
        IdFormat.isMentionId(r.mentionIds.head) &&
        StableIds.identityId(r.mentionIds.head) != Right(r.researcherId)
      )
        v(
          INCONSISTENT_RECORD,
          "researcherId",
          s"a ${r.status} node must keep the provisional ID StableIds.identityId(mentionId)"
        )
      else Vector.empty
    val support =
      if (!statusOk) v(MISSING_FIELD, "status", "is required")
      else
        r.status match {
          case ResearcherResolutionStatus.LINKED if r.canonicalLinkIds.isEmpty =>
            v(INCONSISTENT_RECORD, "canonicalLinkIds", "LINKED needs at least one canonical link")
          case ResearcherResolutionStatus.UNRESOLVED | ResearcherResolutionStatus.CONFLICT
              if r.decisionIds.isEmpty =>
            v(INCONSISTENT_RECORD, "decisionIds", s"${r.status} needs at least one decision")
          case _ => Vector.empty
        }
    researcher("researcherId", r.researcherId) ++ mentions ++ singleton ++ support ++
      Check.ids("canonicalLinkIds", r.canonicalLinkIds, IdFormat.isCanonicalLinkId, "link ID") ++
      Check.strictlyAscending("canonicalLinkIds", r.canonicalLinkIds) ++
      Check.ids("decisionIds", r.decisionIds, IdFormat.isResolutionDecisionId, "decision ID") ++
      Check.strictlyAscending("decisionIds", r.decisionIds) ++
      Check.nonBlank("resolutionPolicyVersion", r.resolutionPolicyVersion) ++
      mergeUncertaintyRules(r) ++
      Check.provenance(r.provenance, SchemaVersions.ResearcherResolution)
  }
}

/** Component membership of one researcher in one window (`component-membership-v1`). The
  * per-researcher lookup table for `componentId(r)` and `componentSize(r)`.
  */
final case class ComponentMembership(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    componentId: String,
    componentSize: Long,
    provenance: Provenance
)

object ComponentMembership {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[ComponentMembership] = ScholarPickler.macroRW

  given validator: Validator[ComponentMembership] = m =>
    researcher("researcherId", m.researcherId) ++ window("window", m.window) ++
      Check.nonBlank("policyVersion", m.policyVersion) ++
      Check.id("componentId", m.componentId, IdFormat.isComponentId, "component ID") ++
      Check.atLeast("componentSize", m.componentSize, 1L) ++
      Check.provenance(m.provenance, SchemaVersions.ComponentMembership)
}

/** One connected component of one window graph (`component-v1`).
  *
  * `componentId` must equal `StableIds.componentId(window, policyVersion, anchorResearcherId)`, and
  * the anchor must be the smallest member researcher ID. `edgeCount` (distinct coauthor edges
  * inside the component) lies within `[componentSize - 1, componentSize * (componentSize - 1) / 2]`
  * (a connected graph has at least a spanning tree). `algorithm` must record convergence: a
  * labelling that did not converge is not a component assignment.
  */
final case class ComponentRecord(
    componentId: String,
    window: TimeWindow,
    policyVersion: String,
    anchorResearcherId: String,
    componentSize: Long,
    edgeCount: Long,
    algorithm: AlgorithmParameters,
    provenance: Provenance
)

object ComponentRecord {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[ComponentRecord] = ScholarPickler.macroRW

  given validator: Validator[ComponentRecord] = c => {
    val idCheck =
      if (!IdFormat.isComponentId(c.componentId))
        v(MALFORMED_ID, "componentId", "is not a valid component ID")
      else if (
        c.window != null && StableIds
          .componentId(c.window, c.policyVersion, c.anchorResearcherId)
          .exists(_ != c.componentId)
      )
        v(
          MALFORMED_ID,
          "componentId",
          "does not equal the hash of window, policyVersion, and anchorResearcherId"
        )
      else Vector.empty
    val edges =
      if (c.componentSize < 1) Vector.empty
      else if (c.edgeCount < c.componentSize - 1)
        v(INCONSISTENT_RECORD, "edgeCount", "is below componentSize - 1 (not connected)")
      else if (c.edgeCount > maxEdges(c.componentSize))
        v(INCONSISTENT_RECORD, "edgeCount", "exceeds componentSize * (componentSize - 1) / 2")
      else Vector.empty
    window("window", c.window) ++ Check.nonBlank("policyVersion", c.policyVersion) ++
      researcher("anchorResearcherId", c.anchorResearcherId) ++ idCheck ++
      Check.atLeast("componentSize", c.componentSize, 1L) ++
      Check.nonNegative("edgeCount", c.edgeCount) ++ edges ++
      algorithm("algorithm", c.algorithm) ++ converged("algorithm", c.algorithm) ++
      Check.provenance(c.provenance, SchemaVersions.ComponentRecord)
  }
}

/** Community membership of one researcher in one window (`community-membership-v1`). Community IDs
  * of two windows are never equal (the window is hashed in), so they are not comparable unless a
  * producer matches them explicitly, for example by member overlap.
  */
final case class CommunityMembership(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    communityId: String,
    communitySize: Long,
    provenance: Provenance
)

object CommunityMembership {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[CommunityMembership] = ScholarPickler.macroRW

  given validator: Validator[CommunityMembership] = m =>
    researcher("researcherId", m.researcherId) ++ window("window", m.window) ++
      Check.nonBlank("policyVersion", m.policyVersion) ++
      Check.id("communityId", m.communityId, IdFormat.isCommunityId, "community ID") ++
      Check.atLeast("communitySize", m.communitySize, 1L) ++
      Check.provenance(m.provenance, SchemaVersions.CommunityMembership)
}

/** One community of one window graph (`community-v1`).
  *
  * `communityId` must equal `StableIds.communityId(window, policyVersion, algorithm.name,
  * anchorResearcherId)`, the anchor being the smallest member researcher ID. `algorithm` records
  * the iteration cap, the iterations run, and whether label propagation converged (a non-converged
  * assignment is allowed and is visible here; it is not hidden).
  *
  * @param internalEdgeCount
  *   distinct coauthor edges with both endpoints in the community, at most `size * (size - 1) / 2`
  * @param crossCommunityEdgeCount
  *   distinct coauthor edges with exactly one endpoint in the community
  */
final case class CommunityRecord(
    communityId: String,
    window: TimeWindow,
    policyVersion: String,
    algorithm: AlgorithmParameters,
    anchorResearcherId: String,
    communitySize: Long,
    internalEdgeCount: Long,
    crossCommunityEdgeCount: Long,
    provenance: Provenance
)

object CommunityRecord {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[CommunityRecord] = ScholarPickler.macroRW

  given validator: Validator[CommunityRecord] = c => {
    val idCheck =
      if (!IdFormat.isCommunityId(c.communityId))
        v(MALFORMED_ID, "communityId", "is not a valid community ID")
      else if (
        c.window != null && c.algorithm != null && StableIds
          .communityId(c.window, c.policyVersion, c.algorithm.name, c.anchorResearcherId)
          .exists(_ != c.communityId)
      )
        v(
          MALFORMED_ID,
          "communityId",
          "does not equal the hash of window, policyVersion, algorithm.name, and anchorResearcherId"
        )
      else Vector.empty
    val iterative =
      if (c.algorithm != null && c.algorithm.converged.isEmpty)
        v(MISSING_FIELD, "algorithm.converged", "label propagation must record convergence")
      else Vector.empty
    window("window", c.window) ++ Check.nonBlank("policyVersion", c.policyVersion) ++
      algorithm("algorithm", c.algorithm) ++ iterative ++
      researcher("anchorResearcherId", c.anchorResearcherId) ++ idCheck ++
      Check.atLeast("communitySize", c.communitySize, 1L) ++
      Check.nonNegative("internalEdgeCount", c.internalEdgeCount) ++
      (if (c.internalEdgeCount > maxEdges(c.communitySize))
         v(
           INCONSISTENT_RECORD,
           "internalEdgeCount",
           "exceeds communitySize * (communitySize - 1) / 2"
         )
       else Vector.empty) ++
      Check.nonNegative("crossCommunityEdgeCount", c.crossCommunityEdgeCount) ++
      Check.provenance(c.provenance, SchemaVersions.CommunityRecord)
  }
}

/** One coauthor edge whose endpoints are in two different communities (`cross-community-edge-v1`).
  * `edgeId` is the edge's coauthor edge ID (`StableIds.coauthorEdgeId`, recomputed and compared);
  * `researcherA` sorts strictly before `researcherB` (`PairOrder`; reported by the validator, the
  * constructor does not throw); `communityA` is the community of `researcherA` and differs from
  * `communityB`.
  */
final case class CrossCommunityEdge(
    edgeId: String,
    researcherA: String,
    researcherB: String,
    window: TimeWindow,
    policyVersion: String,
    communityA: String,
    communityB: String,
    jointPublicationCount: Long,
    provenance: Provenance
)

object CrossCommunityEdge {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[CrossCommunityEdge] = ScholarPickler.macroRW

  given validator: Validator[CrossCommunityEdge] = e =>
    researcher("researcherA", e.researcherA) ++ researcher("researcherB", e.researcherB) ++
      (if (e.researcherA != null && e.researcherB != null)
         PairOrder.check("researcherA", e.researcherA, e.researcherB)
       else Vector.empty) ++
      window("window", e.window) ++ Check.nonBlank("policyVersion", e.policyVersion) ++
      coauthorEdge("edgeId", e.edgeId, e.researcherA, e.researcherB, e.window, e.policyVersion) ++
      Check.id("communityA", e.communityA, IdFormat.isCommunityId, "community ID") ++
      Check.id("communityB", e.communityB, IdFormat.isCommunityId, "community ID") ++
      (if (e.communityA != null && e.communityA == e.communityB)
         v(INCONSISTENT_RECORD, "communityB", "must differ from communityA")
       else Vector.empty) ++
      Check.atLeast("jointPublicationCount", e.jointPublicationCount, 1L) ++
      Check.provenance(e.provenance, SchemaVersions.CrossCommunityEdge)
}

/** One hop of a path, in traversal order (`fromResearcherId` towards the path target).
  *
  * @param edgeId
  *   the coauthor edge ID of the two endpoints in the path's window and policy version
  * @param jointPublicationCount
  *   the edge weight, at least 1
  * @param supportingWorkIds
  *   the edge's representative works: at least one, strictly ascending, at most
  *   `jointPublicationCount` (the full set is behind the edge ID)
  */
final case class PathHop(
    edgeId: String,
    fromResearcherId: String,
    toResearcherId: String,
    jointPublicationCount: Long,
    supportingWorkIds: Vector[String],
    firstCollaborationYear: Int,
    lastCollaborationYear: Int
)

object PathHop {
  given rw: ScholarPickler.ReadWriter[PathHop] = ScholarPickler.macroRW
}

/** Materialized evidence of one bounded shortest-path query (`path-evidence-v1`).
  *
  * `pathId` must equal `StableIds.pathEvidenceId(source, target, window, policyVersion,
  * depthBound)`. For `FOUND`: `hops` is a simple path (no repeated researcher) from source to
  * target of at most `depthBound` hops, each hop's `edgeId` recomputed from its endpoints, years
  * inside the window, and `distance == Some(hops.size)` (the README `d(u, v)`). For every other
  * status `hops` is empty and `distance` is `None`. Among equal-length shortest paths the producer
  * picks one by a documented deterministic tie-break.
  */
final case class PathEvidence(
    pathId: String,
    sourceResearcherId: String,
    targetResearcherId: String,
    window: TimeWindow,
    policyVersion: String,
    depthBound: Int,
    status: PathStatus,
    distance: Option[Int] = None,
    hops: Vector[PathHop] = Vector.empty,
    provenance: Provenance
)

object PathEvidence {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[PathEvidence] = ScholarPickler.macroRW

  private def hopViolations(p: PathEvidence, h: PathHop, i: Int): Vector[Violation] = {
    val at = s"hops[$i]."
    if (h == null) v(MISSING_FIELD, s"hops[$i]", "is required")
    else
      researcher(s"${at}fromResearcherId", h.fromResearcherId) ++
        researcher(s"${at}toResearcherId", h.toResearcherId) ++
        (if (h.fromResearcherId != null && h.fromResearcherId == h.toResearcherId)
           v(INVALID_PAIR_ORDER, s"${at}toResearcherId", "a hop must join two researchers")
         else Vector.empty) ++
        coauthorEdge(
          s"${at}edgeId",
          h.edgeId,
          h.fromResearcherId,
          h.toResearcherId,
          p.window,
          p.policyVersion
        ) ++
        Check.atLeast(s"${at}jointPublicationCount", h.jointPublicationCount, 1L) ++
        supportingWorks(s"${at}supportingWorkIds", h.supportingWorkIds, h.jointPublicationCount) ++
        collaborationYears(h.firstCollaborationYear, h.lastCollaborationYear, p.window, at)
  }

  given validator: Validator[PathEvidence] = p => {
    val idCheck =
      if (!IdFormat.isPathEvidenceId(p.pathId))
        v(MALFORMED_ID, "pathId", "is not a valid path evidence ID")
      else if (
        p.window != null && StableIds
          .pathEvidenceId(
            p.sourceResearcherId,
            p.targetResearcherId,
            p.window,
            p.policyVersion,
            p.depthBound
          )
          .exists(_ != p.pathId)
      )
        v(
          MALFORMED_ID,
          "pathId",
          "does not equal the hash of source, target, window, policyVersion, and depthBound"
        )
      else Vector.empty
    val self =
      if (p.sourceResearcherId != null && p.sourceResearcherId == p.targetResearcherId)
        v(INVALID_PAIR_ORDER, "targetResearcherId", "a path query needs two different researchers")
      else Vector.empty
    val hops = p.hops.zipWithIndex.flatMap((h, i) => hopViolations(p, h, i))
    val shape =
      if (p.status == null) v(MISSING_FIELD, "status", "is required")
      else if (p.status == PathStatus.FOUND) {
        val clean = p.hops.forall(_ != null)
        val chain =
          if (p.hops.isEmpty) v(INCONSISTENT_RECORD, "hops", "FOUND needs at least one hop")
          else if (!clean) Vector.empty
          else {
            val starts =
              if (p.hops.head.fromResearcherId != p.sourceResearcherId)
                v(INCONSISTENT_RECORD, "hops[0].fromResearcherId", "must equal sourceResearcherId")
              else Vector.empty
            val ends =
              if (p.hops.last.toResearcherId != p.targetResearcherId)
                v(
                  INCONSISTENT_RECORD,
                  s"hops[${p.hops.size - 1}].toResearcherId",
                  "must equal targetResearcherId"
                )
              else Vector.empty
            val links = p.hops.sliding(2).zipWithIndex.toVector.flatMap {
              case (Seq(a, b), i) if a.toResearcherId != b.fromResearcherId =>
                v(
                  INCONSISTENT_RECORD,
                  s"hops[${i + 1}].fromResearcherId",
                  "must equal the previous hop's toResearcherId"
                )
              case _ => Vector.empty
            }
            val visited = p.hops.head.fromResearcherId +: p.hops.map(_.toResearcherId)
            val simple =
              if (visited.distinct.size != visited.size)
                v(INCONSISTENT_RECORD, "hops", "must not visit a researcher twice (not shortest)")
              else Vector.empty
            starts ++ ends ++ links ++ simple
          }
        val bound =
          if (p.depthBound >= 1 && p.hops.size > p.depthBound)
            v(INCONSISTENT_RECORD, "hops", "has more hops than depthBound")
          else Vector.empty
        val distance =
          if (p.distance != Some(p.hops.size))
            v(INCONSISTENT_RECORD, "distance", "must equal the number of hops when FOUND")
          else Vector.empty
        chain ++ bound ++ distance
      } else
        (if (p.hops.nonEmpty)
           v(INCONSISTENT_RECORD, "hops", s"must be empty when status is ${p.status}")
         else Vector.empty) ++
          (if (p.distance.isDefined)
             v(INCONSISTENT_RECORD, "distance", s"must be absent when status is ${p.status}")
           else Vector.empty)
    researcher("sourceResearcherId", p.sourceResearcherId) ++
      researcher("targetResearcherId", p.targetResearcherId) ++ self ++
      window("window", p.window) ++ Check.nonBlank("policyVersion", p.policyVersion) ++
      Check.atLeast("depthBound", p.depthBound.toLong, 1L) ++ idCheck ++ hops ++ shape ++
      Check.provenance(p.provenance, SchemaVersions.PathEvidence)
  }
}

/** Bridge measures of one researcher in one window (`bridge-v1`). The measure definitions are named
  * by `measureVersion` and written next to the output by the producer; this contract fixes only the
  * relations every definition must satisfy.
  *
  * @param communityId
  *   the researcher's own community (a `comm-v1` ID) under `communityAlgorithm`
  * @param degree
  *   number of distinct coauthors in the window (`C_r`)
  * @param crossCommunityDegree
  *   coauthors in a community other than `communityId`, within [0, degree] (exact)
  * @param otherCommunitiesTouched
  *   distinct communities other than `communityId` among the coauthors (exact), within [0,
  *   crossCommunityDegree], and 0 exactly when `crossCommunityDegree` is 0
  * @param participationCoefficient
  *   `1 - sum_s (k_s / k)^2` over the communities `s` of the coauthors (exact given the
  *   communities). `None` exactly when `degree` is 0 (undefined, not 0). It is within [0, 1 - 1/n]
  *   with `n` the number of distinct communities among the coauthors
  * @param sampledBetweenness
  *   optional betweenness computed from sampled sources, not negative; present exactly when
  *   `betweennessAlgorithm` is, which must record `seed` and `sampleSize`. It equals exact (total,
  *   unnormalised) betweenness only when every node of the window is a source (`sampleSize` covers
  *   all `n` nodes) and no BFS was truncated (`betweennessAlgorithm.converged = true`); otherwise
  *   it is an estimate with sampling error, of order `1 / sqrt(sampleSize)` relative, which is not
  *   reported per researcher. This contract does not check which case applies; the producer states
  *   it next to the output
  */
final case class BridgeRecord(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    communityId: String,
    communityAlgorithm: AlgorithmParameters,
    degree: Long,
    crossCommunityDegree: Long,
    otherCommunitiesTouched: Long,
    participationCoefficient: Option[Double] = None,
    sampledBetweenness: Option[Double] = None,
    betweennessAlgorithm: Option[AlgorithmParameters] = None,
    measureVersion: String,
    provenance: Provenance
)

object BridgeRecord {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[BridgeRecord] = ScholarPickler.macroRW

  private val Epsilon = 1e-9

  given validator: Validator[BridgeRecord] = b => {
    val counts =
      Check.nonNegative("degree", b.degree) ++
        Check.nonNegative("crossCommunityDegree", b.crossCommunityDegree) ++
        Check.nonNegative("otherCommunitiesTouched", b.otherCommunitiesTouched) ++
        (if (b.crossCommunityDegree > b.degree)
           v(INCONSISTENT_RECORD, "crossCommunityDegree", "exceeds degree")
         else Vector.empty) ++
        (if (b.otherCommunitiesTouched > b.crossCommunityDegree)
           v(INCONSISTENT_RECORD, "otherCommunitiesTouched", "exceeds crossCommunityDegree")
         else Vector.empty) ++
        (if ((b.crossCommunityDegree == 0L) != (b.otherCommunitiesTouched == 0L))
           v(
             INCONSISTENT_RECORD,
             "otherCommunitiesTouched",
             "must be 0 exactly when crossCommunityDegree is 0"
           )
         else Vector.empty)
    val participation = (b.participationCoefficient, b.degree) match {
      case (None, 0L) => Vector.empty
      case (None, _)  =>
        v(MISSING_FIELD, "participationCoefficient", "is required when degree is positive")
      case (Some(_), 0L) =>
        v(INCONSISTENT_RECORD, "participationCoefficient", "must be absent when degree is 0")
      case (Some(pc), _) =>
        val n = b.otherCommunitiesTouched + (if (b.degree > b.crossCommunityDegree) 1L else 0L)
        share("participationCoefficient", pc) ++
          (if (!pc.isNaN && n >= 1 && pc > 1.0 - 1.0 / n.toDouble + Epsilon)
             v(
               INCONSISTENT_RECORD,
               "participationCoefficient",
               s"exceeds 1 - 1/n for the $n distinct communities among the coauthors"
             )
           else Vector.empty)
    }
    val betweenness = (b.sampledBetweenness, b.betweennessAlgorithm) match {
      case (Some(x), Some(a)) =>
        Check.nonNegative("sampledBetweenness", x) ++ algorithm("betweennessAlgorithm", a) ++
          (if (a != null && (a.seed.isEmpty || a.sampleSize.isEmpty))
             v(
               MISSING_FIELD,
               "betweennessAlgorithm",
               "a sampled estimate must record seed and sampleSize"
             )
           else Vector.empty)
      case (Some(_), None) =>
        v(INCONSISTENT_RECORD, "sampledBetweenness", "needs betweennessAlgorithm")
      case (None, Some(_)) =>
        v(
          INCONSISTENT_RECORD,
          "betweennessAlgorithm",
          "needs sampledBetweenness, or must be absent"
        )
      case (None, None) => Vector.empty
    }
    researcher("researcherId", b.researcherId) ++ window("window", b.window) ++
      Check.nonBlank("policyVersion", b.policyVersion) ++
      Check.id("communityId", b.communityId, IdFormat.isCommunityId, "community ID") ++
      algorithm("communityAlgorithm", b.communityAlgorithm) ++ counts ++ participation ++
      betweenness ++ Check.nonBlank("measureVersion", b.measureVersion) ++
      Check.provenance(b.provenance, SchemaVersions.BridgeRecord)
  }
}

/** Coreness of one researcher in one window (`coreness-v1`): the largest `k` such that the
  * researcher belongs to the `k`-core of the window's coauthor graph (distinct coauthors, edge
  * weights ignored). Within [0, degree]. `algorithm` (for example `k-core-peeling/1`) must record
  * convergence: peeling stopped by the iteration cap does not give coreness.
  */
final case class CorenessRecord(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    coreness: Int,
    degree: Long,
    algorithm: AlgorithmParameters,
    provenance: Provenance
)

object CorenessRecord {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[CorenessRecord] = ScholarPickler.macroRW

  given validator: Validator[CorenessRecord] = c =>
    researcher("researcherId", c.researcherId) ++ window("window", c.window) ++
      Check.nonBlank("policyVersion", c.policyVersion) ++
      Check.atLeast("coreness", c.coreness.toLong, 0L) ++ Check.nonNegative("degree", c.degree) ++
      (if (c.coreness.toLong > c.degree)
         v(INCONSISTENT_RECORD, "coreness", "exceeds degree")
       else Vector.empty) ++
      algorithm("algorithm", c.algorithm) ++ converged("algorithm", c.algorithm) ++
      Check.provenance(c.provenance, SchemaVersions.CorenessRecord)
}

/** How much of one researcher's breadth and intensity in one window rests on uncertain coauthors
  * (`researcher-uncertainty-v2`; `researcher-uncertainty-v1` stays readable): coauthors whose node
  * is not `LINKED`, and (v2) `LINKED` coauthors that are flagged merges
  * (`ResearcherResolution.isFlaggedMerge`). In a consolidated window graph there is one coauthor
  * edge per coauthor, so the number of such edges equals the number of such coauthors; the record
  * stores the coauthor counts once and the joint-publication weight on those edges.
  *
  * Uncertain coauthor kinds are disjoint: unlinked, unresolved and conflict coauthors are non-
  * `LINKED`; flagged coauthors are `LINKED`. `uncertainCoauthorCount` and `uncertainEdgeWeight` sum
  * all present kinds.
  *
  * Invariants: the uncertain coauthor counts sum to at most `distinctCoauthorCount` (`C_r`); their
  * weights sum to at most `weightedDegree` (`W_r`, the sum of `jointPublicationCount` over the
  * coauthors); each weight is at least its count (every edge weighs at least 1) and is 0 when its
  * count is 0. `uncertainCoauthorShare` is `uncertainCoauthorCount / C_r` and
  * `uncertainWeightShare` is `uncertainEdgeWeight / W_r`; each is `None` exactly when its
  * denominator is 0 (undefined, not 0). When the three v2 fields are absent (not assessed, and
  * always in a v1 record) the flagged count is taken as 0, which is the v1 formula. Shares are
  * plain `Double`s within [0, 1]: core has no ratio type (`Percent` is the ID percent-encoder, not
  * a ratio).
  *
  * The three v2 fields (`researcherFlaggedMerge`, `flaggedLinkedCoauthorCount`,
  * `flaggedLinkedEdgeWeight`) are the LAST parameters (positional calls written for v1 still
  * compile) and are present together or absent together:
  *   - present (assessed) exactly when the `ResearcherResolution` of the researcher, if it is
  *     `LINKED`, and of every `LINKED` coauthor in the window is assessed
  *     (`mergeUncertaintyAssessed`); non-`LINKED` nodes are never flagged, so they do not affect
  *     this;
  *   - absent (`None`, written as null) otherwise; a `researcher-uncertainty-v1` record always
  *     reads them as absent, and a v1 record that carries any of them is refused.
  *
  * @param researcherStatus
  *   the status of the researcher itself; when it is not `LINKED`, every metric of the researcher
  *   rests on an unmerged singleton mention. A flagged merge keeps `LINKED` here
  * @param researcherFlaggedMerge
  *   (v2) `Some(true)` exactly when the researcher's own `ResearcherResolution.isFlaggedMerge`
  *   (only possible with `researcherStatus` `LINKED`); `Some(false)` otherwise when assessed
  * @param flaggedLinkedCoauthorCount
  *   (v2) number of the researcher's coauthors in the window whose `ResearcherResolution` is a
  *   flagged merge
  * @param flaggedLinkedEdgeWeight
  *   (v2) the sum of `jointPublicationCount` over the edges to those coauthors
  */
final case class ResearcherUncertainty(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    researcherStatus: ResearcherResolutionStatus,
    distinctCoauthorCount: Long,
    weightedDegree: Long,
    unlinkedCoauthorCount: Long,
    unresolvedCoauthorCount: Long,
    conflictCoauthorCount: Long,
    unlinkedEdgeWeight: Long,
    unresolvedEdgeWeight: Long,
    conflictEdgeWeight: Long,
    uncertainCoauthorShare: Option[Double] = None,
    uncertainWeightShare: Option[Double] = None,
    metricVersion: String,
    provenance: Provenance,
    researcherFlaggedMerge: Option[Boolean] = None,
    flaggedLinkedCoauthorCount: Option[Long] = None,
    flaggedLinkedEdgeWeight: Option[Long] = None
) {

  /** True when the three v2 fields are present (flagged merges were assessed). */
  def mergeUncertaintyAssessed: Boolean =
    flaggedLinkedCoauthorCount != null && flaggedLinkedCoauthorCount.isDefined

  private def flagged(o: Option[Long]): Long = if (o == null) 0L else o.getOrElse(0L)

  /** Unlinked + unresolved + conflict + flagged coauthors (absent flagged count: 0). */
  def uncertainCoauthorCount: Long =
    unlinkedCoauthorCount + unresolvedCoauthorCount + conflictCoauthorCount +
      flagged(flaggedLinkedCoauthorCount)

  /** The joint-publication weight on the edges to the `uncertainCoauthorCount` coauthors. */
  def uncertainEdgeWeight: Long =
    unlinkedEdgeWeight + unresolvedEdgeWeight + conflictEdgeWeight +
      flagged(flaggedLinkedEdgeWeight)

  /** True when the researcher itself must not be presented as certain: a non-`LINKED` status or its
    * own flagged merge.
    */
  def researcherIsUncertain: Boolean =
    (researcherStatus != null && researcherStatus.isUncertain) ||
      (researcherFlaggedMerge != null && researcherFlaggedMerge.contains(true))
}

object ResearcherUncertainty {
  import AnalyticsCheck.*

  given rw: ScholarPickler.ReadWriter[ResearcherUncertainty] = ScholarPickler.macroRW

  private val Epsilon = 1e-9

  /** Readable versions written before the three flagged-merge fields existed. */
  private val BeforeMergeUncertainty = Set("researcher-uncertainty-v1")

  private def mergeUncertaintyRules(u: ResearcherUncertainty): Vector[Violation] = {
    val fields = Vector(
      "researcherFlaggedMerge" -> u.researcherFlaggedMerge,
      "flaggedLinkedCoauthorCount" -> u.flaggedLinkedCoauthorCount,
      "flaggedLinkedEdgeWeight" -> u.flaggedLinkedEdgeWeight
    )
    val nulls = fields.collect { case (name, null) =>
      Violation(MISSING_FIELD, name, "must be None, not a null reference")
    }
    if (nulls.nonEmpty) nulls
    else {
      val present = fields.filter(_._2.isDefined).map(_._1)
      if (present.isEmpty) Vector.empty
      else if (present.size != fields.size)
        fields.filterNot(f => present.contains(f._1)).flatMap { (name, _) =>
          v(
            INCONSISTENT_RECORD,
            name,
            s"must be present when ${present.mkString(", ")} is: the three flagged-merge fields are present together or absent together"
          )
        }
      else {
        val count = u.flaggedLinkedCoauthorCount.get
        val weight = u.flaggedLinkedEdgeWeight.get
        val counts =
          Check.nonNegative("flaggedLinkedCoauthorCount", count) ++
            Check.nonNegative("flaggedLinkedEdgeWeight", weight) ++
            (if (weight < count)
               v(
                 INCONSISTENT_RECORD,
                 "flaggedLinkedEdgeWeight",
                 "is below flaggedLinkedCoauthorCount"
               )
             else Vector.empty) ++
            (if (count == 0L && weight != 0L)
               v(
                 INCONSISTENT_RECORD,
                 "flaggedLinkedEdgeWeight",
                 "must be 0 when flaggedLinkedCoauthorCount is 0"
               )
             else Vector.empty)
        val own =
          if (
            u.researcherFlaggedMerge.contains(true) && u.researcherStatus != null &&
            u.researcherStatus != ResearcherResolutionStatus.LINKED
          )
            v(
              INCONSISTENT_RECORD,
              "researcherFlaggedMerge",
              s"must be false for a ${u.researcherStatus} researcher: only a LINKED node is a merge"
            )
          else Vector.empty
        val version =
          if (u.provenance != null && BeforeMergeUncertainty.contains(u.provenance.schemaVersion))
            v(
              INCONSISTENT_RECORD,
              "flaggedLinkedCoauthorCount",
              s"is a researcher-uncertainty-v2 field; a ${u.provenance.schemaVersion} record must not carry it"
            )
          else Vector.empty
        counts ++ own ++ version
      }
    }
  }

  private def shareOf(
      path: String,
      value: Option[Double],
      numerator: Long,
      denominator: Long
  ): Vector[Violation] =
    (value, denominator) match {
      case (None, 0L)    => Vector.empty
      case (None, _)     => v(MISSING_FIELD, path, "is required when its denominator is positive")
      case (Some(_), 0L) => v(INCONSISTENT_RECORD, path, "must be absent when its denominator is 0")
      case (Some(s), d)  =>
        share(path, s) ++
          (if (!s.isNaN && d > 0 && math.abs(s - numerator.toDouble / d.toDouble) > Epsilon)
             v(INCONSISTENT_RECORD, path, s"must equal $numerator / $d")
           else Vector.empty)
    }

  given validator: Validator[ResearcherUncertainty] = u => {
    val counts = Vector(
      "unlinked" -> (u.unlinkedCoauthorCount, u.unlinkedEdgeWeight),
      "unresolved" -> (u.unresolvedCoauthorCount, u.unresolvedEdgeWeight),
      "conflict" -> (u.conflictCoauthorCount, u.conflictEdgeWeight)
    )
    val each = counts.flatMap { case (name, (count, weight)) =>
      Check.nonNegative(s"${name}CoauthorCount", count) ++
        Check.nonNegative(s"${name}EdgeWeight", weight) ++
        (if (weight < count)
           v(INCONSISTENT_RECORD, s"${name}EdgeWeight", s"is below ${name}CoauthorCount")
         else Vector.empty) ++
        (if (count == 0L && weight != 0L)
           v(INCONSISTENT_RECORD, s"${name}EdgeWeight", s"must be 0 when ${name}CoauthorCount is 0")
         else Vector.empty)
    }
    val merge = mergeUncertaintyRules(u)
    // flagged LINKED coauthors count as uncertain when assessed (absent: 0, the v1 formula)
    val uncertainCount = u.uncertainCoauthorCount
    val uncertainWeight = u.uncertainEdgeWeight
    val totals =
      Check.nonNegative("distinctCoauthorCount", u.distinctCoauthorCount) ++
        Check.nonNegative("weightedDegree", u.weightedDegree) ++
        (if (u.weightedDegree < u.distinctCoauthorCount)
           v(INCONSISTENT_RECORD, "weightedDegree", "is below distinctCoauthorCount")
         else Vector.empty) ++
        (if (uncertainCount > u.distinctCoauthorCount)
           v(
             INCONSISTENT_RECORD,
             "distinctCoauthorCount",
             "is below the unlinked, unresolved, conflict and flagged coauthors together"
           )
         else Vector.empty) ++
        (if (uncertainWeight > u.weightedDegree)
           v(
             INCONSISTENT_RECORD,
             "weightedDegree",
             "is below the unlinked, unresolved, conflict and flagged edge weights together"
           )
         else Vector.empty)
    researcher("researcherId", u.researcherId) ++ window("window", u.window) ++
      Check.nonBlank("policyVersion", u.policyVersion) ++
      (if (u.researcherStatus == null) v(MISSING_FIELD, "researcherStatus", "is required")
       else Vector.empty) ++ totals ++ each ++ merge ++
      shareOf(
        "uncertainCoauthorShare",
        u.uncertainCoauthorShare,
        uncertainCount,
        u.distinctCoauthorCount
      ) ++
      shareOf("uncertainWeightShare", u.uncertainWeightShare, uncertainWeight, u.weightedDegree) ++
      Check.nonBlank("metricVersion", u.metricVersion) ++
      Check.provenance(u.provenance, SchemaVersions.ResearcherUncertainty)
  }
}
