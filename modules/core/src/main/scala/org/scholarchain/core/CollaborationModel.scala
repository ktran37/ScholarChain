package org.scholarchain.core

/** One unordered coauthor pair on one work, before aggregation (output of the pair-expansion job).
  *
  * Pair ordering is enforced by the constructor: `researcherA` must sort strictly before
  * `researcherB` (see `PairOrder`), otherwise `ContractViolationException` with
  * `INVALID_PAIR_ORDER`. Use `CoauthorPairCandidate.canonical` to order two IDs first.
  *
  * WARNING: `new CoauthorPairCandidate(...)`, `apply`, and `copy` THROW on a reversed or equal
  * pair. This is the highest-volume record (all-pairs expansion per work), so a producer in a
  * mapper or Spark task must not call the constructor with unchecked IDs: a throw fails and retries
  * the task and leaves no reject counter. Build candidates with `canonical` (a `Left` for a self
  * pair, which the job counts) or read them with `Contracts.read` (a `Left` for any bad input).
  *
  * @param teamSize
  *   number of authors on the work (at least 2)
  * @param authorPositionA
  *   ONE-BASED position of researcherA in the original author list, in [1, teamSize]. It equals
  *   `AuthorMention.ordinal + 1` (zero-based); convert with `AuthorPosition.fromOrdinal`, never
  *   join on the raw ordinal.
  * @param authorPositionB
  *   ONE-BASED position of researcherB, same convention as `authorPositionA` (see `AuthorPosition`)
  */
final case class CoauthorPairCandidate(
    researcherA: String,
    researcherB: String,
    workId: String,
    year: Option[Int] = None,
    teamSize: Int,
    authorPositionA: Int,
    authorPositionB: Int,
    provenance: Provenance
) {
  PairOrder.check("researcherA", researcherA, researcherB) match {
    case vs if vs.nonEmpty => throw new ContractViolationException(vs)
    case _                 => ()
  }
}

object CoauthorPairCandidate {
  given rw: ScholarPickler.ReadWriter[CoauthorPairCandidate] = ScholarPickler.macroRW

  private[core] def positionViolations(a: Int, b: Int, teamSize: Int): Vector[Violation] = {
    def inRange(path: String, position: Int): Vector[Violation] =
      if (position < 1 || position > teamSize)
        Vector(Violation(ViolationCode.INVALID_VALUE, path, "must be within [1, teamSize]"))
      else Vector.empty
    inRange("authorPositionA", a) ++ inRange("authorPositionB", b) ++
      (if (a == b)
         Vector(
           Violation(
             ViolationCode.INVALID_VALUE,
             "authorPositionB",
             "must differ from authorPositionA"
           )
         )
       else Vector.empty)
  }

  /** Orders the IDs and their respective one-based positions together. A self pair or invalid
    * position returns a violation.
    */
  def canonical(
      x: String,
      y: String,
      workId: String,
      year: Option[Int],
      teamSize: Int,
      xPosition: Int,
      yPosition: Int,
      provenance: Provenance
  ): Either[Violation, CoauthorPairCandidate] =
    PairOrder.canonical(x, y).flatMap { (a, b) =>
      val (pa, pb) = if (a == x) (xPosition, yPosition) else (yPosition, xPosition)
      positionViolations(pa, pb, teamSize).headOption match {
        case Some(violation) => Left(violation)
        case None => Right(CoauthorPairCandidate(a, b, workId, year, teamSize, pa, pb, provenance))
      }
    }
}

/** The consolidated coauthorship of one researcher pair within one graph window (README
  * "CoauthorEdge"). There is one edge per canonical pair, window, and policy version.
  *
  * Pair ordering is enforced by the constructor, as for `CoauthorPairCandidate`. `edgeId` must
  * equal `StableIds.coauthorEdgeId(researcherA, researcherB, window, policyVersion)`.
  * `representativeWorkIds` are sorted and distinct, and no more than `jointPublicationCount`.
  *
  * WARNING: the constructor, `apply`, and `copy` THROW `ContractViolationException` on a reversed
  * or equal pair, and the `TimeWindow` argument throws on a window whose start year exceeds its end
  * year. Producers must use `CoauthorEdge.build` (which orders the pair, computes the edge ID, and
  * returns a `Left`) or `Contracts.read`, not the raw constructor, with data they have not already
  * checked.
  */
final case class CoauthorEdge(
    edgeId: String,
    researcherA: String,
    researcherB: String,
    window: TimeWindow,
    policyVersion: String,
    jointPublicationCount: Long,
    firstCollaborationYear: Int,
    lastCollaborationYear: Int,
    representativeWorkIds: Vector[String],
    provenance: Provenance
) {
  PairOrder.check("researcherA", researcherA, researcherB) match {
    case vs if vs.nonEmpty => throw new ContractViolationException(vs)
    case _                 => ()
  }
}

object CoauthorEdge {
  given rw: ScholarPickler.ReadWriter[CoauthorEdge] = ScholarPickler.macroRW

  /** Builds the edge with the pair in canonical order, the edge ID computed, and the representative
    * works sorted and de-duplicated.
    */
  def build(
      x: String,
      y: String,
      window: TimeWindow,
      policyVersion: String,
      jointPublicationCount: Long,
      firstCollaborationYear: Int,
      lastCollaborationYear: Int,
      representativeWorkIds: Vector[String],
      provenance: Provenance
  ): Either[Violation, CoauthorEdge] =
    for {
      id <- StableIds.coauthorEdgeId(x, y, window, policyVersion)
      pair <- PairOrder.canonical(x, y)
    } yield CoauthorEdge(
      id,
      pair._1,
      pair._2,
      window,
      policyVersion,
      jointPublicationCount,
      firstCollaborationYear,
      lastCollaborationYear,
      representativeWorkIds.distinct.sorted,
      provenance
    )
}

/** Spark-computed collaboration measures of one researcher in one window (README
  * "ResearcherMetrics"). Every component stays visible; none is folded into a composite score.
  *
  * Team-size convention (`ResearcherMetrics.TeamSizeConvention`, unchanged since
  * `researcher-metrics-v1`): `T_r`, `A_r` and `M_r` count COAUTHORS, that is `teamSize - 1` per
  * publication, not authors. A single-author work counts in `P_r` and contributes 0 to `T_r` and
  * `M_r`. The validator already depends on this: it requires `maximumCoauthorsOnOnePaper <=
  * totalCoauthorOccurrences` and `averageCoauthorsPerPaper <= maximumCoauthorsOnOnePaper`, which an
  * author count breaks (a single-author paper would give `M_r = 1` with `T_r = 0`). The record
  * carries no field naming the convention; changing it would be `researcher-metrics-v2`.
  *
  * Joins: the researcher's resolution status (and, from `researcher-resolution-v2`, whether a
  * `LINKED` researcher is a flagged merge: `ResearcherResolution.isUncertain`) is in
  * `ResearcherResolution` and the share of `C_r` and `W_r` resting on uncertain coauthors in
  * `ResearcherUncertainty` (same `researcherId` and window). `componentId` is recommended to be the
  * `comp-v1` ID of `ComponentRecord` and `communityId` the `comm-v1` ID of `CommunityRecord`; this
  * contract checks only that they are not blank.
  *
  * @param publicationCount
  *   `P_r`
  * @param distinctCoauthorCount
  *   `C_r`
  * @param totalCoauthorOccurrences
  *   `T_r`
  * @param averageCoauthorsPerPaper
  *   `A_r`
  * @param maximumCoauthorsOnOnePaper
  *   `M_r`
  * @param maximumTeamWorkIds
  *   the works responsible for `M_r`
  * @param weightedDegree
  *   `W_r`: sum over coauthors of the number of joint publications
  * @param bridgeScore
  *   value of the bridge measure named by `bridgeAlgorithm`; both or neither
  * @param metricVersion
  *   version of the metric definitions
  */
final case class ResearcherMetrics(
    researcherId: String,
    publicationCount: Long,
    distinctCoauthorCount: Long,
    totalCoauthorOccurrences: Long,
    averageCoauthorsPerPaper: Double,
    maximumCoauthorsOnOnePaper: Long,
    maximumTeamWorkIds: Vector[String] = Vector.empty,
    weightedDegree: Double,
    componentId: String,
    componentSize: Long,
    communityId: Option[String] = None,
    bridgeScore: Option[Double] = None,
    bridgeAlgorithm: Option[String] = None,
    coreness: Option[Int] = None,
    windowStartYear: Int,
    windowEndYear: Int,
    metricVersion: String,
    provenance: Provenance
)

object ResearcherMetrics {
  given rw: ScholarPickler.ReadWriter[ResearcherMetrics] = ScholarPickler.macroRW

  /** `T_r`, `A_r` and `M_r` count coauthors (`teamSize - 1` per publication), not authors. */
  val TeamSizeConvention: String = "coauthors"
}
