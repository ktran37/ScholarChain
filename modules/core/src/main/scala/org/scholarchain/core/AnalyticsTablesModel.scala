package org.scholarchain.core

import ViolationCode.*

/** Phase 6 Spark output tables that are exported to Parquet and listed in the load manifest
  * (P6-WO-01b). Field lists follow the rows `modules/spark` computes (jobs 1 to 9); every record
  * here adds a `provenance` and, where the row is window-scoped, the graph `policyVersion`.
  *
  * Names end in `Record` (or differ) on purpose: `modules/spark` defines Spark-internal rows named
  * `WorkResolution`, `EdgeSupport`, `DroppedRecord`, `CollaborationStats`, `ComponentSummary`,
  * `DistanceEstimate`, `TemporalChange`, `CommunityMatch`, `WindowSummary` and `WindowFeatures` and
  * imports `org.scholarchain.core.*`; equal names here would make those references ambiguous.
  *
  * Constructors do not throw (except `TimeWindow`); validators report every problem.
  */
private[core] object TableCheck {
  def v(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  val Epsilon: Double = 1e-9

  def work(path: String, id: String): Vector[Violation] =
    Check.id(path, id, IdFormat.isWorkId, "work ID")

  def finiteAtLeast(path: String, d: Double, min: Double): Vector[Violation] =
    if (d.isNaN || d.isInfinite || d < min)
      v(INVALID_VALUE, path, s"must be finite and at least $min")
    else Vector.empty

  /** `value` must equal `numerator / denominator` and be `None` exactly when the denominator is 0.
    */
  def ratio(path: String, value: Option[Double], numerator: Long, denominator: Long) =
    (value, denominator) match {
      case (None, 0L)    => Vector.empty
      case (None, _)     => v(MISSING_FIELD, path, "is required when its denominator is positive")
      case (Some(_), 0L) => v(INCONSISTENT_RECORD, path, "must be absent when its denominator is 0")
      case (Some(x), d)  =>
        AnalyticsCheck.share(path, x) ++
          (if (!x.isNaN && math.abs(x - numerator.toDouble / d.toDouble) > Epsilon)
             v(INCONSISTENT_RECORD, path, s"must equal $numerator / $d")
           else Vector.empty)
    }

  def windowsDiffer(from: TimeWindow, to: TimeWindow): Vector[Violation] =
    AnalyticsCheck.window("fromWindow", from) ++ AnalyticsCheck.window("toWindow", to) ++
      (if (from != null && from == to)
         v(INCONSISTENT_RECORD, "toWindow", "must differ from fromWindow")
       else Vector.empty)
}

/** Category of a record a job did not carry into its output. Wire value: the case name.
  *
  *   - `INTEGRITY`: the input broke a contract or a cross-reference (the rejected-integrity
  *     output);
  *   - `POLICY`: a documented drop (resolution self-pair, team above `maxTeamSize`, the
  *     non-representative record of a merged work, a work without a year left out of the windows).
  */
enum DropCategory {
  case INTEGRITY, POLICY
}

object DropCategory {
  given rw: ScholarPickler.ReadWriter[DropCategory] =
    ScholarPickler.enumRW("DropCategory", values.toSeq)(_.toString)
}

/** One record a Spark job dropped or rejected, with the reason (`drop-record-v1`). Spark row:
  * `DroppedRecord`. Nothing is dropped without one of these rows or a counter.
  *
  * @param stage
  *   the job that dropped it (Spark `job`), for example `coauthor-graph`
  * @param reasonCode
  *   upper snake case, for example `RESOLUTION_SELF_PAIR` or `SAME_RECORD_POSITIONS_ONE_RESEARCHER`
  * @param recordKind
  *   what the key names, for example `work`, `pair-candidate`, `mention`, or an input stream
  * @param recordKey
  *   the key of the dropped record (a stable ID, or the `sha256:` hash of an unparseable line)
  * @param sourceRef
  *   the input path or URI the record came from (Spark `inputPath`)
  * @param detail
  *   bounded explanation, at most `DropRecord.MaxDetail` characters (rejected, not truncated, when
  *   longer; the producer cuts it first)
  */
final case class DropRecord(
    stage: String,
    category: DropCategory,
    reasonCode: String,
    recordKind: String,
    recordKey: String,
    sourceRef: String,
    detail: String,
    provenance: Provenance
)

object DropRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[DropRecord] = ScholarPickler.macroRW

  /** Longest accepted `detail` (the Spark row's `DroppedRecord.MaxDetail`). */
  val MaxDetail: Int = 300

  private val ReasonRe = "^[A-Z][A-Z0-9_]{0,63}$".r

  given validator: Validator[DropRecord] = d =>
    ManifestCheck.name("stage", d.stage) ++
      (if (d.category == null) v(MISSING_FIELD, "category", "is required") else Vector.empty) ++
      (if (d.reasonCode != null && ReasonRe.matches(d.reasonCode)) Vector.empty
       else v(INVALID_VALUE, "reasonCode", "must be upper snake case [A-Z][A-Z0-9_]{0,63}")) ++
      Check.nonBlank("recordKind", d.recordKind) ++ Check.nonBlank("recordKey", d.recordKey) ++
      Check.nonBlank("sourceRef", d.sourceRef) ++
      (if (d.detail == null) v(MISSING_FIELD, "detail", "is required")
       else if (d.detail.length > MaxDetail)
         v(INVALID_VALUE, "detail", s"must not exceed $MaxDetail characters")
       else Vector.empty) ++
      Check.provenance(d.provenance, SchemaVersions.DropRecord)
}

/** How one selected work record relates to its canonical work (`work-resolution-v1`). Spark row:
  * `WorkResolution`.
  *
  * Invariants: `workLinkId` and `workLinkStatus` both present or both absent; without a `LINKED`
  * link `canonicalWorkId == workId` (only an accepted WORK link merges works); `included` exactly
  * when `representativeWorkId == workId` (one representative record per canonical work: the most
  * authors, then the smallest work ID).
  *
  * @param teamSize
  *   authors on the record, not negative
  */
final case class WorkResolutionRecord(
    workId: String,
    source: SourceType,
    sourceRecordId: String,
    year: Option[Int] = None,
    teamSize: Int,
    canonicalWorkId: String,
    workLinkId: Option[String] = None,
    workLinkStatus: Option[LinkStatus] = None,
    included: Boolean,
    representativeWorkId: String,
    provenance: Provenance
)

object WorkResolutionRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[WorkResolutionRecord] = ScholarPickler.macroRW

  given validator: Validator[WorkResolutionRecord] = w =>
    work("workId", w.workId) ++
      (if (w.source == null) v(MISSING_FIELD, "source", "is required") else Vector.empty) ++
      Check.nonBlank("sourceRecordId", w.sourceRecordId) ++ Check.year("year", w.year) ++
      Check.atLeast("teamSize", w.teamSize.toLong, 0L) ++
      work("canonicalWorkId", w.canonicalWorkId) ++
      work("representativeWorkId", w.representativeWorkId) ++
      Check.idOpt("workLinkId", w.workLinkId, IdFormat.isCanonicalLinkId, "canonical link ID") ++
      (if (w.workLinkId.isDefined != w.workLinkStatus.isDefined)
         v(INCONSISTENT_RECORD, "workLinkStatus", "must be present exactly when workLinkId is")
       else Vector.empty) ++
      (if (!w.workLinkStatus.contains(LinkStatus.LINKED) && w.canonicalWorkId != w.workId)
         v(
           INCONSISTENT_RECORD,
           "canonicalWorkId",
           "must equal workId unless the record has a LINKED work link"
         )
       else Vector.empty) ++
      (if (w.included != (w.representativeWorkId == w.workId))
         v(
           INCONSISTENT_RECORD,
           "included",
           "must be true exactly when representativeWorkId == workId"
         )
       else Vector.empty) ++
      Check.provenance(w.provenance, SchemaVersions.WorkResolutionRecord)
}

/** One supporting work of one coauthor edge (`edge-support-v1`): the full support set behind
  * `CoauthorEdge.representativeWorkIds` (a bounded prefix). Spark row: `EdgeSupport`. The stable
  * pointer to the set is `EdgeSupportRecord.pointer(edgeId)`. There is one row per (edge, work);
  * the rows of one edge number `jointPublicationCount`.
  *
  * `edgeId` must equal `StableIds.coauthorEdgeId(researcherA, researcherB, window, policyVersion)`,
  * the pair is in canonical order, and `year` lies in the window.
  */
final case class EdgeSupportRecord(
    edgeId: String,
    researcherA: String,
    researcherB: String,
    window: TimeWindow,
    policyVersion: String,
    workId: String,
    year: Int,
    provenance: Provenance
)

object EdgeSupportRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[EdgeSupportRecord] = ScholarPickler.macroRW

  /** The stable pointer to the full support set of one edge: `edge-support/<edgeId>` (the value of
    * the `COAUTHORED_WITH` property `representativeWorkIdsRef`, both on a `GraphEdge` and in the
    * Neptune CSV layout `NeptuneCsv.CoauthoredWithEdges`; Spark `Keys.supportPointer`).
    */
  def pointer(edgeId: String): String = s"edge-support/$edgeId"

  given validator: Validator[EdgeSupportRecord] = e =>
    AnalyticsCheck.researcher("researcherA", e.researcherA) ++
      AnalyticsCheck.researcher("researcherB", e.researcherB) ++
      (if (e.researcherA != null && e.researcherB != null)
         PairOrder.check("researcherA", e.researcherA, e.researcherB)
       else Vector.empty) ++
      AnalyticsCheck.window("window", e.window) ++
      Check.nonBlank("policyVersion", e.policyVersion) ++
      AnalyticsCheck.coauthorEdge(
        "edgeId",
        e.edgeId,
        e.researcherA,
        e.researcherB,
        e.window,
        e.policyVersion
      ) ++
      work("workId", e.workId) ++ TimeWindow.yearRange("year", e.year) ++
      (if (e.window != null && !e.window.contains(e.year))
         v(INCONSISTENT_RECORD, "year", "is outside the window")
       else Vector.empty) ++
      Check.provenance(e.provenance, SchemaVersions.EdgeSupportRecord)
}

/** Breadth and team-size statistics of one researcher in one window (`collaboration-stats-v1`),
  * before components exist. Spark row: `CollaborationStats`. `ResearcherMetrics` does not cover it:
  * it has no resolution status, no count of the works at `M_r` behind the bounded
  * `maximumTeamWorkIds`, an integral `W_r`, or a `TimeWindow`, and it needs `componentId`.
  *
  * Definitions as `ResearcherMetrics` (coauthor convention,
  * `ResearcherMetrics.TeamSizeConvention`). Rows exist only where `P_r >= 1`. Invariants:
  * `C_r <= T_r`; `M_r <= T_r`; `A_r = T_r / P_r`; `W_r >= C_r`; `maximumTeamWorkIds` at least one,
  * strictly ascending, at most `maximumTeamWorkCount`; `maximumTeamWorkCount` within [1, P_r].
  *
  * @param status
  *   the researcher's `ResearcherResolution.status` (status only, unchanged in
  *   `collaboration-stats-v1`): a flagged merge is `LINKED` here; whether it is flagged is in
  *   `ResearcherResolution` (v2) and `ResearcherUncertainty.researcherFlaggedMerge` (v2)
  * @param maximumTeamWorkCount
  *   number of the researcher's works with `M_r` coauthors (the list may be a bounded prefix)
  * @param weightedDegree
  *   `W_r`, the sum of `jointPublicationCount` over the researcher's edges in the window
  */
final case class CollaborationStatsRecord(
    researcherId: String,
    window: TimeWindow,
    policyVersion: String,
    status: ResearcherResolutionStatus,
    publicationCount: Long,
    distinctCoauthorCount: Long,
    totalCoauthorOccurrences: Long,
    averageCoauthorsPerPaper: Double,
    maximumCoauthorsOnOnePaper: Long,
    maximumTeamWorkIds: Vector[String],
    maximumTeamWorkCount: Long,
    weightedDegree: Long,
    metricVersion: String,
    provenance: Provenance
)

object CollaborationStatsRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[CollaborationStatsRecord] = ScholarPickler.macroRW

  given validator: Validator[CollaborationStatsRecord] = s => {
    val p = s.publicationCount
    val average =
      finiteAtLeast("averageCoauthorsPerPaper", s.averageCoauthorsPerPaper, 0.0) ++
        (if (
           p >= 1 && !s.averageCoauthorsPerPaper.isNaN &&
           math.abs(s.averageCoauthorsPerPaper - s.totalCoauthorOccurrences.toDouble / p) > Epsilon
         )
           v(
             INCONSISTENT_RECORD,
             "averageCoauthorsPerPaper",
             "must equal totalCoauthorOccurrences / publicationCount"
           )
         else Vector.empty) ++
        (if (s.averageCoauthorsPerPaper > s.maximumCoauthorsOnOnePaper + Epsilon)
           v(INCONSISTENT_RECORD, "averageCoauthorsPerPaper", "exceeds maximumCoauthorsOnOnePaper")
         else Vector.empty)
    val relations =
      (if (s.distinctCoauthorCount > s.totalCoauthorOccurrences)
         v(INCONSISTENT_RECORD, "distinctCoauthorCount", "exceeds totalCoauthorOccurrences")
       else Vector.empty) ++
        (if (s.maximumCoauthorsOnOnePaper > s.totalCoauthorOccurrences)
           v(INCONSISTENT_RECORD, "maximumCoauthorsOnOnePaper", "exceeds totalCoauthorOccurrences")
         else Vector.empty) ++
        (if (s.weightedDegree < s.distinctCoauthorCount)
           v(INCONSISTENT_RECORD, "weightedDegree", "is below distinctCoauthorCount")
         else Vector.empty)
    val maxWorks =
      (if (s.maximumTeamWorkIds.isEmpty)
         v(INVALID_VALUE, "maximumTeamWorkIds", "must list at least one work")
       else Vector.empty) ++
        Check.ids("maximumTeamWorkIds", s.maximumTeamWorkIds, IdFormat.isWorkId, "work ID") ++
        Check.strictlyAscending("maximumTeamWorkIds", s.maximumTeamWorkIds) ++
        Check.atLeast("maximumTeamWorkCount", s.maximumTeamWorkCount, 1L) ++
        (if (s.maximumTeamWorkIds.size.toLong > s.maximumTeamWorkCount)
           v(
             INCONSISTENT_RECORD,
             "maximumTeamWorkIds",
             "lists more works than maximumTeamWorkCount"
           )
         else Vector.empty) ++
        (if (s.maximumTeamWorkCount > p && p >= 1)
           v(INCONSISTENT_RECORD, "maximumTeamWorkCount", "exceeds publicationCount")
         else Vector.empty)
    AnalyticsCheck.researcher("researcherId", s.researcherId) ++
      AnalyticsCheck.window("window", s.window) ++ Check.nonBlank(
        "policyVersion",
        s.policyVersion
      ) ++
      (if (s.status == null) v(MISSING_FIELD, "status", "is required") else Vector.empty) ++
      Check.atLeast("publicationCount", p, 1L) ++
      Check.nonNegative("distinctCoauthorCount", s.distinctCoauthorCount) ++
      Check.nonNegative("totalCoauthorOccurrences", s.totalCoauthorOccurrences) ++
      Check.nonNegative("maximumCoauthorsOnOnePaper", s.maximumCoauthorsOnOnePaper) ++
      Check.nonNegative("weightedDegree", s.weightedDegree) ++ average ++ relations ++ maxWorks ++
      Check.nonBlank("metricVersion", s.metricVersion) ++
      Check.provenance(s.provenance, SchemaVersions.CollaborationStatsRecord)
  }
}

/** Connected-component summary of one window (`component-summary-v1`). Spark row:
  * `ComponentSummary`.
  *
  * Invariants: `singletons <= components <= researchers`; `largestComponentSize <= researchers`;
  * `largestComponentSize * components >= researchers`; non-singleton components have at least two
  * members (`singletons + 2 * (components - singletons) <= researchers`); with no researcher every
  * count is 0 and the fraction is `None`, otherwise `components >= 1` and
  * `largestComponentFraction = largestComponentSize / researchers`. `algorithm` records its
  * convergence.
  */
final case class ComponentSummaryRecord(
    window: TimeWindow,
    policyVersion: String,
    researchers: Long,
    components: Long,
    singletons: Long,
    largestComponentSize: Long,
    largestComponentFraction: Option[Double] = None,
    algorithm: AlgorithmParameters,
    provenance: Provenance
)

object ComponentSummaryRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[ComponentSummaryRecord] = ScholarPickler.macroRW

  given validator: Validator[ComponentSummaryRecord] = c => {
    val n = c.researchers
    val counts =
      Check.nonNegative("researchers", n) ++ Check.nonNegative("components", c.components) ++
        Check.nonNegative("singletons", c.singletons) ++
        Check.nonNegative("largestComponentSize", c.largestComponentSize)
    val relations =
      if (n == 0L)
        (if (c.components != 0L || c.singletons != 0L || c.largestComponentSize != 0L)
           v(INCONSISTENT_RECORD, "researchers", "is 0, so every other count must be 0")
         else Vector.empty)
      else
        (if (c.components < 1L) v(INCONSISTENT_RECORD, "components", "must be at least 1")
         else Vector.empty) ++
          (if (c.components > n) v(INCONSISTENT_RECORD, "components", "exceeds researchers")
           else Vector.empty) ++
          (if (c.singletons > c.components)
             v(INCONSISTENT_RECORD, "singletons", "exceeds components")
           else Vector.empty) ++
          (if (c.largestComponentSize < 1L || c.largestComponentSize > n)
             v(INCONSISTENT_RECORD, "largestComponentSize", "must be within [1, researchers]")
           else Vector.empty) ++
          (if (c.largestComponentSize * c.components < n)
             v(
               INCONSISTENT_RECORD,
               "largestComponentSize",
               "times components is below researchers"
             )
           else Vector.empty) ++
          (if (c.singletons + 2 * (c.components - c.singletons) > n)
             v(
               INCONSISTENT_RECORD,
               "singletons",
               "non-singleton components need at least two researchers each"
             )
           else Vector.empty)
    val recorded =
      if (c.algorithm != null && c.algorithm.converged.isEmpty)
        v(MISSING_FIELD, "algorithm.converged", "components must record convergence")
      else Vector.empty
    AnalyticsCheck.window("window", c.window) ++ Check.nonBlank("policyVersion", c.policyVersion) ++
      counts ++ relations ++
      ratio("largestComponentFraction", c.largestComponentFraction, c.largestComponentSize, n) ++
      AnalyticsCheck.algorithm("algorithm", c.algorithm) ++ recorded ++
      Check.provenance(c.provenance, SchemaVersions.ComponentSummaryRecord)
  }
}

/** Sampled-source distance estimate of one component of one window (`distance-estimate-v1`). Spark
  * row: `DistanceEstimate`. Only components of at least two researchers with at least one reached
  * pair have a row.
  *
  * The sample size and seed are `algorithm.sampleSize` and `algorithm.seed` (both required); the
  * BFS depth cap is `algorithm.maxIterations` when present.
  *
  * Invariants: `sampledSources` within [1, min(componentSize, algorithm.sampleSize)];
  * `exact == (sampledSources == componentSize)`; `reachedPairs` within [1, sampledSources *
  * (componentSize - 1)]; `1 <= averagePathLength <= maxObservedDistance`; `1 <= effectiveDiameter
  * <= maxObservedDistance`; `maxObservedDistance <= componentSize - 1` and at most the depth cap.
  *
  * @param averagePathLength
  *   mean shortest-path length over the reached (source, member) pairs
  * @param effectiveDiameter
  *   smallest `d` such that at least 90% of the reached pairs are within `d` hops (no
  *   interpolation)
  * @param maxObservedDistance
  *   largest distance seen from a sampled source: a lower bound of the diameter
  * @param exact
  *   true when every member was a source (then the values are exact unless the BFS was truncated by
  *   the depth cap)
  */
final case class DistanceEstimateRecord(
    window: TimeWindow,
    policyVersion: String,
    componentId: String,
    componentSize: Long,
    sampledSources: Long,
    exact: Boolean,
    reachedPairs: Long,
    averagePathLength: Double,
    effectiveDiameter: Int,
    maxObservedDistance: Int,
    algorithm: AlgorithmParameters,
    provenance: Provenance
)

object DistanceEstimateRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[DistanceEstimateRecord] = ScholarPickler.macroRW

  given validator: Validator[DistanceEstimateRecord] = d => {
    val n = d.componentSize
    val a = d.algorithm
    val sampling =
      if (a == null) Vector.empty
      else
        (if (a.seed.isEmpty || a.sampleSize.isEmpty)
           v(MISSING_FIELD, "algorithm", "a sampled estimate must record seed and sampleSize")
         else Vector.empty) ++
          a.sampleSize.toVector.flatMap(k =>
            if (d.sampledSources > k)
              v(INCONSISTENT_RECORD, "sampledSources", "exceeds algorithm.sampleSize")
            else Vector.empty
          ) ++
          a.maxIterations.toVector.flatMap(cap =>
            if (d.maxObservedDistance > cap)
              v(INCONSISTENT_RECORD, "maxObservedDistance", "exceeds the BFS depth cap")
            else Vector.empty
          )
    val sources =
      Check.atLeast("sampledSources", d.sampledSources, 1L) ++
        (if (d.sampledSources > n)
           v(INCONSISTENT_RECORD, "sampledSources", "exceeds componentSize")
         else Vector.empty) ++
        (if (d.exact != (d.sampledSources == n))
           v(INCONSISTENT_RECORD, "exact", "must be true exactly when every member was a source")
         else Vector.empty)
    val pairs =
      Check.atLeast("reachedPairs", d.reachedPairs, 1L) ++
        (if (n >= 2 && d.sampledSources >= 1 && d.reachedPairs > d.sampledSources * (n - 1))
           v(INCONSISTENT_RECORD, "reachedPairs", "exceeds sampledSources * (componentSize - 1)")
         else Vector.empty)
    val distances =
      finiteAtLeast("averagePathLength", d.averagePathLength, 1.0) ++
        (if (d.averagePathLength > d.maxObservedDistance + Epsilon)
           v(INCONSISTENT_RECORD, "averagePathLength", "exceeds maxObservedDistance")
         else Vector.empty) ++
        Check.atLeast("effectiveDiameter", d.effectiveDiameter.toLong, 1L) ++
        (if (d.effectiveDiameter > d.maxObservedDistance)
           v(INCONSISTENT_RECORD, "effectiveDiameter", "exceeds maxObservedDistance")
         else Vector.empty) ++
        Check.atLeast("maxObservedDistance", d.maxObservedDistance.toLong, 1L) ++
        (if (n >= 2 && d.maxObservedDistance.toLong > n - 1)
           v(INCONSISTENT_RECORD, "maxObservedDistance", "exceeds componentSize - 1")
         else Vector.empty)
    AnalyticsCheck.window("window", d.window) ++ Check.nonBlank("policyVersion", d.policyVersion) ++
      Check.id("componentId", d.componentId, IdFormat.isComponentId, "component ID") ++
      Check.atLeast("componentSize", n, 2L) ++ sources ++ pairs ++ distances ++
      AnalyticsCheck.algorithm("algorithm", a) ++ sampling ++
      Check.provenance(d.provenance, SchemaVersions.DistanceEstimateRecord)
  }
}

/** The job 3 to 8 values of one researcher in one window (Spark row: `WindowFeatures`). A value
  * object of `TemporalChangeRecord`.
  */
final case class WindowFeatureValues(
    publicationCount: Long,
    distinctCoauthorCount: Long,
    weightedDegree: Long,
    averageCoauthorsPerPaper: Double,
    maximumCoauthorsOnOnePaper: Long,
    componentSize: Option[Long] = None,
    inLargestComponent: Option[Boolean] = None,
    communityId: Option[String] = None,
    participationCoefficient: Option[Double] = None,
    crossCommunityDegree: Option[Long] = None,
    coreness: Option[Int] = None
)

object WindowFeatureValues {
  given rw: ScholarPickler.ReadWriter[WindowFeatureValues] = ScholarPickler.macroRW

  private[core] def violations(path: String, f: WindowFeatureValues): Vector[Violation] =
    if (f == null) TableCheck.v(MISSING_FIELD, path, "must not be null")
    else
      Check.at(
        path,
        Check.nonNegative("publicationCount", f.publicationCount) ++
          Check.nonNegative("distinctCoauthorCount", f.distinctCoauthorCount) ++
          Check.nonNegative("weightedDegree", f.weightedDegree) ++
          TableCheck.finiteAtLeast("averageCoauthorsPerPaper", f.averageCoauthorsPerPaper, 0.0) ++
          Check.nonNegative("maximumCoauthorsOnOnePaper", f.maximumCoauthorsOnOnePaper) ++
          f.componentSize.toVector.flatMap(Check.atLeast("componentSize", _, 1L)) ++
          Check.idOpt("communityId", f.communityId, IdFormat.isCommunityId, "community ID") ++
          f.participationCoefficient.toVector.flatMap(
            AnalyticsCheck.share("participationCoefficient", _)
          ) ++
          f.crossCommunityDegree.toVector.flatMap(Check.nonNegative("crossCommunityDegree", _)) ++
          f.coreness.toVector.flatMap(c => Check.atLeast("coreness", c.toLong, 0L))
      )
}

/** One researcher between two consecutive configured windows (`temporal-change-v1`). Spark row:
  * `TemporalChange`.
  *
  * Invariants: the windows differ; at least one of `from` and `to` is present; every delta is `to -
  * from`, present exactly when both sides have the value (always both sides for the required
  * values; both optional values for component size, participation coefficient and coreness);
  * `communityContinued` is present exactly when both sides are present and both have a community
  * (true when `to`'s community has `from`'s community as its best-overlap predecessor, see
  * `CommunityMatchRecord`).
  *
  * @param changeVersion
  *   version of the change definitions (Spark `SparkVersions.Temporal`)
  */
final case class TemporalChangeRecord(
    researcherId: String,
    fromWindow: TimeWindow,
    toWindow: TimeWindow,
    policyVersion: String,
    from: Option[WindowFeatureValues] = None,
    to: Option[WindowFeatureValues] = None,
    deltaDistinctCoauthorCount: Option[Long] = None,
    deltaWeightedDegree: Option[Long] = None,
    deltaAverageCoauthorsPerPaper: Option[Double] = None,
    deltaMaximumCoauthorsOnOnePaper: Option[Long] = None,
    deltaComponentSize: Option[Long] = None,
    deltaParticipationCoefficient: Option[Double] = None,
    deltaCoreness: Option[Int] = None,
    communityContinued: Option[Boolean] = None,
    changeVersion: String,
    provenance: Provenance
)

object TemporalChangeRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[TemporalChangeRecord] = ScholarPickler.macroRW

  private def delta[A](
      path: String,
      value: Option[A],
      expected: Option[A],
      same: (A, A) => Boolean
  ): Vector[Violation] =
    (value, expected) match {
      case (None, None)    => Vector.empty
      case (Some(_), None) => v(INCONSISTENT_RECORD, path, "must be absent: a side lacks the value")
      case (None, Some(_)) => v(MISSING_FIELD, path, "is required when both sides have the value")
      case (Some(x), Some(y)) =>
        if (same(x, y)) Vector.empty else v(INCONSISTENT_RECORD, path, "must equal to - from")
    }

  given validator: Validator[TemporalChangeRecord] = t => {
    val f = t.from.filter(_ != null)
    val g = t.to.filter(_ != null)
    def both[A](get: WindowFeatureValues => A)(d: (A, A) => A): Option[A] =
      for (a <- f; b <- g) yield d(get(a), get(b))
    def both2[A](get: WindowFeatureValues => Option[A])(d: (A, A) => A): Option[A] =
      for (a <- f; b <- g; x <- get(a); y <- get(b)) yield d(x, y)
    val exactL = (a: Long, b: Long) => a == b
    val near = (a: Double, b: Double) => !a.isNaN && math.abs(a - b) <= Epsilon
    val deltas =
      delta(
        "deltaDistinctCoauthorCount",
        t.deltaDistinctCoauthorCount,
        both(_.distinctCoauthorCount)((a, b) => b - a),
        exactL
      ) ++
        delta(
          "deltaWeightedDegree",
          t.deltaWeightedDegree,
          both(_.weightedDegree)((a, b) => b - a),
          exactL
        ) ++
        delta(
          "deltaAverageCoauthorsPerPaper",
          t.deltaAverageCoauthorsPerPaper,
          both(_.averageCoauthorsPerPaper)((a, b) => b - a),
          near
        ) ++
        delta(
          "deltaMaximumCoauthorsOnOnePaper",
          t.deltaMaximumCoauthorsOnOnePaper,
          both(_.maximumCoauthorsOnOnePaper)((a, b) => b - a),
          exactL
        ) ++
        delta(
          "deltaComponentSize",
          t.deltaComponentSize,
          both2(_.componentSize)((a, b) => b - a),
          exactL
        ) ++
        delta(
          "deltaParticipationCoefficient",
          t.deltaParticipationCoefficient,
          both2(_.participationCoefficient)((a, b) => b - a),
          near
        ) ++
        delta(
          "deltaCoreness",
          t.deltaCoreness,
          both2(_.coreness)((a, b) => b - a),
          (a: Int, b: Int) => a == b
        )
    val communityExpected =
      (for (a <- f; b <- g; _ <- a.communityId; _ <- b.communityId) yield ()).isDefined
    AnalyticsCheck.researcher("researcherId", t.researcherId) ++
      windowsDiffer(t.fromWindow, t.toWindow) ++ Check.nonBlank("policyVersion", t.policyVersion) ++
      (if (t.from.isEmpty && t.to.isEmpty)
         v(INCONSISTENT_RECORD, "from", "from or to must be present")
       else Vector.empty) ++
      t.from.toVector.flatMap(WindowFeatureValues.violations("from", _)) ++
      t.to.toVector.flatMap(WindowFeatureValues.violations("to", _)) ++ deltas ++
      (if (t.communityContinued.isDefined != communityExpected)
         v(
           INCONSISTENT_RECORD,
           "communityContinued",
           "must be present exactly when both windows give the researcher a community"
         )
       else Vector.empty) ++
      Check.nonBlank("changeVersion", t.changeVersion) ++
      Check.provenance(t.provenance, SchemaVersions.TemporalChangeRecord)
  }
}

/** The best-overlap predecessor of one community of window `toWindow` in window `fromWindow`
  * (`community-match-v1`). Spark row: `CommunityMatch`. It is the only cross-window link between
  * community IDs, which are never equal across windows.
  *
  * `jaccard = shared / (fromSize + toSize - shared)` over the researcher IDs in both communities;
  * `shared` within [1, min(fromSize, toSize)] (a community sharing nobody has no row).
  */
final case class CommunityMatchRecord(
    fromWindow: TimeWindow,
    toWindow: TimeWindow,
    policyVersion: String,
    fromCommunityId: String,
    toCommunityId: String,
    shared: Long,
    fromSize: Long,
    toSize: Long,
    jaccard: Double,
    provenance: Provenance
)

object CommunityMatchRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[CommunityMatchRecord] = ScholarPickler.macroRW

  given validator: Validator[CommunityMatchRecord] = m => {
    val union = m.fromSize + m.toSize - m.shared
    windowsDiffer(m.fromWindow, m.toWindow) ++ Check.nonBlank("policyVersion", m.policyVersion) ++
      Check.id("fromCommunityId", m.fromCommunityId, IdFormat.isCommunityId, "community ID") ++
      Check.id("toCommunityId", m.toCommunityId, IdFormat.isCommunityId, "community ID") ++
      Check.atLeast("fromSize", m.fromSize, 1L) ++ Check.atLeast("toSize", m.toSize, 1L) ++
      Check.atLeast("shared", m.shared, 1L) ++
      (if (m.shared > math.min(m.fromSize, m.toSize))
         v(INCONSISTENT_RECORD, "shared", "exceeds the smaller community")
       else Vector.empty) ++
      ratio("jaccard", Some(m.jaccard), m.shared, if (union > 0) union else 0L) ++
      Check.provenance(m.provenance, SchemaVersions.CommunityMatchRecord)
  }
}

/** Window-level values of one configured window (`window-summary-v1`). Spark row: `WindowSummary`.
  * Means are over researchers with `P_r >= 1` in the window, and `meanParticipationCoefficient`
  * over researchers with a coauthor; a mean is `None` when its population is empty.
  *
  * Invariants: `singletons <= components <= researchers`; `edges <= researchers * (researchers - 1)
  * / 2`; `communities <= researchers`; `researchersWithCrossCommunityCoauthor <= researchers`;
  * `largestComponentFraction` within [0, 1] and `None` exactly when `researchers` is 0; the means
  * not negative, `meanParticipationCoefficient` within [0, 1]; `communityIterations` at least 0.
  */
final case class WindowSummaryRecord(
    window: TimeWindow,
    policyVersion: String,
    researchers: Long,
    edges: Long,
    components: Long,
    singletons: Long,
    largestComponentFraction: Option[Double] = None,
    communities: Long,
    communityConverged: Boolean,
    communityIterations: Int,
    meanDistinctCoauthorCount: Option[Double] = None,
    meanAverageCoauthorsPerPaper: Option[Double] = None,
    meanMaximumCoauthorsOnOnePaper: Option[Double] = None,
    meanParticipationCoefficient: Option[Double] = None,
    researchersWithCrossCommunityCoauthor: Long,
    maxCoreness: Option[Int] = None,
    provenance: Provenance
)

object WindowSummaryRecord {
  import TableCheck.*

  given rw: ScholarPickler.ReadWriter[WindowSummaryRecord] = ScholarPickler.macroRW

  given validator: Validator[WindowSummaryRecord] = s => {
    val n = s.researchers
    val means =
      s.meanDistinctCoauthorCount.toVector.flatMap(
        finiteAtLeast("meanDistinctCoauthorCount", _, 0.0)
      ) ++
        s.meanAverageCoauthorsPerPaper.toVector.flatMap(
          finiteAtLeast("meanAverageCoauthorsPerPaper", _, 0.0)
        ) ++
        s.meanMaximumCoauthorsOnOnePaper.toVector.flatMap(
          finiteAtLeast("meanMaximumCoauthorsOnOnePaper", _, 0.0)
        ) ++
        s.meanParticipationCoefficient.toVector.flatMap(
          AnalyticsCheck.share("meanParticipationCoefficient", _)
        )
    val fraction = (s.largestComponentFraction, n) match {
      case (None, 0L) => Vector.empty
      case (None, _)  =>
        v(MISSING_FIELD, "largestComponentFraction", "is required when researchers > 0")
      case (Some(_), 0L) =>
        v(INCONSISTENT_RECORD, "largestComponentFraction", "must be absent when researchers is 0")
      case (Some(x), _) => AnalyticsCheck.share("largestComponentFraction", x)
    }
    AnalyticsCheck.window("window", s.window) ++ Check.nonBlank("policyVersion", s.policyVersion) ++
      Check.nonNegative("researchers", n) ++ Check.nonNegative("edges", s.edges) ++
      Check.nonNegative("components", s.components) ++ Check.nonNegative(
        "singletons",
        s.singletons
      ) ++
      Check.nonNegative("communities", s.communities) ++
      Check.nonNegative(
        "researchersWithCrossCommunityCoauthor",
        s.researchersWithCrossCommunityCoauthor
      ) ++
      (if (s.components > n) v(INCONSISTENT_RECORD, "components", "exceeds researchers")
       else Vector.empty) ++
      (if (s.singletons > s.components) v(INCONSISTENT_RECORD, "singletons", "exceeds components")
       else Vector.empty) ++
      (if (s.edges > AnalyticsCheck.maxEdges(n))
         v(INCONSISTENT_RECORD, "edges", "exceeds researchers * (researchers - 1) / 2")
       else Vector.empty) ++
      (if (s.communities > n) v(INCONSISTENT_RECORD, "communities", "exceeds researchers")
       else Vector.empty) ++
      (if (s.researchersWithCrossCommunityCoauthor > n)
         v(INCONSISTENT_RECORD, "researchersWithCrossCommunityCoauthor", "exceeds researchers")
       else Vector.empty) ++
      fraction ++ Check.atLeast("communityIterations", s.communityIterations.toLong, 0L) ++ means ++
      s.maxCoreness.toVector.flatMap(c => Check.atLeast("maxCoreness", c.toLong, 0L)) ++
      Check.provenance(s.provenance, SchemaVersions.WindowSummaryRecord)
  }
}
