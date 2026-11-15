package org.scholarchain.rag.runtime

import org.scholarchain.core.*

/** An institution in a researcher's identity context. */
final case class AffiliationRef(
    institutionId: String,
    name: String,
    lastKnown: Option[Boolean],
    firstYear: Option[Long],
    lastYear: Option[Long]
)

object AffiliationRef {
  given rw: ScholarPickler.ReadWriter[AffiliationRef] = ScholarPickler.macroRW
}

/** A coauthor in a researcher's identity context (joint publications over every window). */
final case class CoauthorRef(researcherId: String, displayName: String, jointPublicationCount: Long)

object CoauthorRef {
  given rw: ScholarPickler.ReadWriter[CoauthorRef] = ScholarPickler.macroRW
}

/** One hop of a coauthorship path with its support. `toIdentityStatus` is the stored
  * `researcher-resolution` status of `toId` under the active run, or `NO_RUN_SCOPED_RECORD`
  * (`rag-evidence-fact-v3`, Phase 9 repair 07, P9-F17 on every claim).
  */
final case class HopRef(
    edgeId: String,
    fromId: String,
    toId: String,
    toName: String,
    jointPublicationCount: Long,
    firstYear: Long,
    lastYear: Long,
    supportingWorkIds: Vector[String],
    toIdentityStatus: String
)

object HopRef {
  given rw: ScholarPickler.ReadWriter[HopRef] = ScholarPickler.macroRW
}

final case class NeighborCommunity(communityId: String, coauthorCount: Long)

object NeighborCommunity {
  given rw: ScholarPickler.ReadWriter[NeighborCommunity] = ScholarPickler.macroRW
}

/** One ranking position. `identityStatus` is the stored `researcher-resolution` status of the
  * researcher under the active run (`LINKED`, `UNLINKED`, `UNRESOLVED`, `CONFLICT`), or
  * `NO_RUN_SCOPED_RECORD`; any status other than `LINKED` or `UNLINKED` is an unresolved identity
  * and the ranking rendering marks the entry "(identity unresolved)" (`rag-evidence-fact-v2`, Phase
  * 9 repair 05, P9-F17).
  */
final case class RankEntry(
    rank: Int,
    researcherId: String,
    displayName: String,
    value: Double,
    identityStatus: String
) {
  def identityResolved: Boolean = RankEntry.ResolvedStatuses(identityStatus)
}

object RankEntry {
  given rw: ScholarPickler.ReadWriter[RankEntry] = ScholarPickler.macroRW

  /** The statuses of a usable identity (the resolver's RESOLVED rule, `rag-identity-resolution/1`).
    */
  val ResolvedStatuses: Set[String] = Set("LINKED", "UNLINKED")
}

/** One deterministic fact of an evidence bundle (`rag-evidence-fact-v3`; `/1` and `/2` are frozen;
  * Phase 9 repair 05 added `RankEntry.identityStatus`; repair 07 added the identity status of a
  * coauthor and of a path hop's researcher, and the completeness flags of the neighbouring
  * communities). The JSON of a fact is the `text` of its `EvidenceItem` (so the item's
  * `provenance.textHash` and `evidenceId` hash it), and the claim verifier reads the fact back from
  * the bundle, so verification needs only the stored bundle. Every string that came from a dataset
  * (names, titles) is cleaned untrusted text.
  *
  * Store facts carry the loader table, the run key, the stored record's `contentHash` and its run;
  * graph facts carry the graph element's `runId` (the graph serves the latest loaded run).
  */
sealed trait EvidenceFact {
  def kind: String = getClass.getSimpleName
}

/** A researcher a name resolved to (`decision` RESOLVED) or a candidate of an ambiguous name
  * (`decision` CANDIDATE), with the context used to tell candidates apart.
  */
final case class IdentityFact(
    queryName: String,
    researcherId: String,
    displayName: String,
    normalizedName: String,
    decision: String,
    matchKind: String,
    matchScore: Double,
    resolutionStatus: String,
    resolutionPolicyVersion: String,
    nodeIdentityConfidence: Double,
    sourceIdentifiers: Vector[String],
    mentionCount: Int,
    canonicalLinkIds: Vector[String],
    decisionIds: Vector[String],
    affiliations: Vector[AffiliationRef],
    topCoauthors: Vector[CoauthorRef],
    graphRunId: String
) extends EvidenceFact

/** The stored Spark metrics of one researcher in one window (`researcher-metrics`). */
final case class MetricFact(
    researcherId: String,
    window: String,
    publicationCount: Long,
    distinctCoauthorCount: Long,
    totalCoauthorOccurrences: Long,
    averageCoauthorsPerPaper: Double,
    maximumCoauthorsOnOnePaper: Long,
    maximumTeamWorkIds: Vector[String],
    weightedDegree: Double,
    componentId: String,
    componentSize: Long,
    communityId: Option[String],
    bridgeScore: Option[Double],
    bridgeAlgorithm: Option[String],
    coreness: Option[Int],
    metricVersion: String,
    table: String,
    runKey: String,
    recordHash: String,
    runId: String
) extends EvidenceFact

final case class ComponentFact(
    researcherId: String,
    window: String,
    componentId: String,
    componentSize: Long,
    policyVersion: String,
    table: String,
    runKey: String,
    recordHash: String,
    runId: String
) extends EvidenceFact

final case class CommunityFact(
    researcherId: String,
    window: String,
    communityId: String,
    communitySize: Long,
    policyVersion: String,
    table: String,
    runKey: String,
    recordHash: String,
    runId: String
) extends EvidenceFact

/** Stored bridge measures (`bridges`, `bridge-measures/1`): `degree` is direct collaboration
  * breadth in the window graph; `participationCoefficient` and `sampledBetweenness` are structural
  * bridge importance. They are different measures.
  */
final case class BridgeFact(
    researcherId: String,
    window: String,
    communityId: String,
    communityAlgorithm: String,
    degree: Long,
    crossCommunityDegree: Long,
    otherCommunitiesTouched: Long,
    participationCoefficient: Option[Double],
    sampledBetweenness: Option[Double],
    betweennessAlgorithm: Option[String],
    measureVersion: String,
    table: String,
    runKey: String,
    recordHash: String,
    runId: String
) extends EvidenceFact

final case class CorenessFact(
    researcherId: String,
    window: String,
    coreness: Int,
    degree: Long,
    algorithm: String,
    table: String,
    runKey: String,
    recordHash: String,
    runId: String
) extends EvidenceFact

/** One COAUTHORED_WITH edge seen from `researcherId`, with its supporting works read from
  * `edge-support` under the active run (`supportComplete` false when more exist than were read).
  * `coauthorIdentityStatus` is the coauthor's stored `researcher-resolution` status under the
  * active run, or `NO_RUN_SCOPED_RECORD` (`rag-evidence-fact-v3`).
  */
final case class CoauthorEdgeFact(
    edgeId: String,
    researcherId: String,
    coauthorId: String,
    coauthorName: String,
    window: String,
    jointPublicationCount: Long,
    firstYear: Long,
    lastYear: Long,
    supportingWorkIds: Vector[String],
    supportComplete: Boolean,
    coauthorIdentityStatus: String,
    graphRunId: String
) extends EvidenceFact

/** A bounded path query and its result. `status` is `FOUND`, `NO_PATH` (none within `depthBound`),
  * `BEYOND_DEPTH_BOUND` or `ENDPOINT_NOT_IN_GRAPH` (stored Spark path evidence), or
  * `BEYOND_SEARCH_BOUND` (the runtime search hit its row bound: no conclusion). `origin` is
  * `path-evidence` (stored Spark record) or `graph-search` (bounded runtime search).
  */
final case class PathFact(
    sourceId: String,
    targetId: String,
    window: String,
    depthBound: Int,
    status: String,
    distance: Option[Int],
    hops: Vector[HopRef],
    origin: String,
    recordHash: Option[String],
    runId: String
) extends EvidenceFact

final case class PublicationFact(
    workId: String,
    title: String,
    year: Option[Long],
    authorCount: Option[Long],
    graphRunId: String
) extends EvidenceFact

/** The communities of a researcher's direct coauthors in one window (`community-membership` of each
  * coauthor), for "selected neighbouring communities". `neighborsComplete` is false when the
  * coauthors are in more communities than `neighbors` lists; `coauthorsComplete` is false when the
  * coauthor list was cut at its bound (`rag-evidence-fact-v3`, Phase 9 repair 07, review round 1
  * finding 6); with `coauthorsWithoutCommunity` they decide the statement's completeness.
  */
final case class NeighborCommunitiesFact(
    researcherId: String,
    window: String,
    ownCommunityId: Option[String],
    neighbors: Vector[NeighborCommunity],
    coauthorsConsidered: Int,
    coauthorsWithoutCommunity: Int,
    neighborsComplete: Boolean,
    coauthorsComplete: Boolean,
    runId: String
) extends EvidenceFact

/** A ranking by one stored metric over an enumerated candidate pool. `complete` is true only when
  * the pool is every researcher the filters admit (the enumeration was not truncated and every
  * candidate's stored record was read).
  */
final case class RankingFact(
    metric: String,
    window: String,
    filters: Vector[String],
    candidateCount: Int,
    complete: Boolean,
    entries: Vector[RankEntry],
    runId: String
) extends EvidenceFact

object EvidenceFact {
  given ScholarPickler.ReadWriter[IdentityFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[MetricFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[ComponentFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[CommunityFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[BridgeFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[CorenessFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[CoauthorEdgeFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[PathFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[PublicationFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[NeighborCommunitiesFact] = ScholarPickler.macroRW
  given ScholarPickler.ReadWriter[RankingFact] = ScholarPickler.macroRW
  given rw: ScholarPickler.ReadWriter[EvidenceFact] = ScholarPickler.macroRW

  /** The core evidence type of a fact. */
  def evidenceType(f: EvidenceFact): EvidenceType = f match {
    case _: IdentityFact            => EvidenceType.IDENTITY_RESOLUTION
    case _: MetricFact              => EvidenceType.METRIC_RECORD
    case _: ComponentFact           => EvidenceType.METRIC_RECORD
    case _: CommunityFact           => EvidenceType.COMMUNITY_RECORD
    case _: BridgeFact              => EvidenceType.METRIC_RECORD
    case _: CorenessFact            => EvidenceType.METRIC_RECORD
    case _: CoauthorEdgeFact        => EvidenceType.COAUTHOR_EDGE
    case _: PathFact                => EvidenceType.GRAPH_PATH
    case _: PublicationFact         => EvidenceType.PUBLICATION
    case _: NeighborCommunitiesFact => EvidenceType.COMMUNITY_RECORD
    case _: RankingFact             => EvidenceType.METRIC_RECORD
  }

  /** A stable source record ID of the fact (at most 512 characters, hashed when longer). */
  def sourceRecordId(f: EvidenceFact): String = {
    val raw = f match {
      case x: IdentityFact =>
        s"identity/${x.researcherId}/${Hashing.hash32("rag-query-name/v1", x.queryName)}"
      case x: MetricFact       => s"${x.table}/${x.researcherId}/${x.runKey}"
      case x: ComponentFact    => s"${x.table}/${x.researcherId}/${x.runKey}"
      case x: CommunityFact    => s"${x.table}/${x.researcherId}/${x.runKey}"
      case x: BridgeFact       => s"${x.table}/${x.researcherId}/${x.runKey}"
      case x: CorenessFact     => s"${x.table}/${x.researcherId}/${x.runKey}"
      case x: CoauthorEdgeFact => s"coauthor-edge/${x.edgeId}/${x.researcherId}"
      case x: PathFact         =>
        s"path/${x.origin}/${x.sourceId}/${x.targetId}/${x.window}/${x.depthBound}"
      case x: PublicationFact         => s"work/${x.workId}"
      case x: NeighborCommunitiesFact => s"neighbor-communities/${x.researcherId}/${x.window}"
      case x: RankingFact             =>
        s"ranking/${x.metric}/${x.window}/${Hashing.hash32("rag-ranking-filters/v1", x.filters*)}"
    }
    if (raw.length <= 500) raw else "h:" + Hashing.hash32("rag-source-record/v1", raw)
  }

  /** The run that produced the fact's source (a valid run ID, else the active run). */
  def sourceRun(f: EvidenceFact, active: String): String = {
    val r = f match {
      case x: IdentityFact            => x.graphRunId
      case x: MetricFact              => x.runId
      case x: ComponentFact           => x.runId
      case x: CommunityFact           => x.runId
      case x: BridgeFact              => x.runId
      case x: CorenessFact            => x.runId
      case x: CoauthorEdgeFact        => x.graphRunId
      case x: PathFact                => x.runId
      case x: PublicationFact         => x.graphRunId
      case x: NeighborCommunitiesFact => x.runId
      case x: RankingFact             => x.runId
    }
    if (IdFormat.isRunId(r)) r else active
  }

  /** Where the fact was read from, for `provenance.inputPath`. */
  def inputPath(f: EvidenceFact): String = f match {
    case x: MetricFact    => s"dynamodb:${x.table}"
    case x: ComponentFact => s"dynamodb:${x.table}"
    case x: CommunityFact => s"dynamodb:${x.table}"
    case x: BridgeFact    => s"dynamodb:${x.table}"
    case x: CorenessFact  => s"dynamodb:${x.table}"
    case _: IdentityFact  =>
      "neptune:Researcher,AFFILIATED_WITH,COAUTHORED_WITH;dynamodb:researcher-resolution"
    case _: CoauthorEdgeFact => "neptune:COAUTHORED_WITH;dynamodb:edge-support"
    case x: PathFact         =>
      if (x.origin == "path-evidence") "dynamodb:path-evidence"
      else "neptune:COAUTHORED_WITH;dynamodb:edge-support"
    case _: PublicationFact         => "neptune:Work"
    case _: NeighborCommunitiesFact => "neptune:COAUTHORED_WITH;dynamodb:community-membership"
    case _: RankingFact => "neptune:AUTHORED;dynamodb:researcher-metrics,bridges,coreness"
  }

  /** The node IDs of a `GRAPH_PATH` item: the hop sequence, or the two endpoints of a query that
    * found no path (the `status` in the fact says which).
    */
  def graphPath(f: EvidenceFact): Option[Vector[String]] = f match {
    case p: PathFact =>
      Some(
        if (p.hops.nonEmpty) p.sourceId +: p.hops.map(_.toId) else Vector(p.sourceId, p.targetId)
      )
    case _ => None
  }

  def workId(f: EvidenceFact): Option[String] = f match {
    case p: PublicationFact => Some(p.workId)
    case _                  => None
  }

  /** The evidence item of a fact (valid under `Contracts.write`, or the violations). */
  def item(
      f: EvidenceFact,
      snapshot: String,
      activeRunId: String
  ): Either[Vector[Violation], EvidenceItem] = {
    val text = ScholarPickler.write(f)
    val hash = Hashing.textHash(text)
    val t = evidenceType(f)
    val record = sourceRecordId(f)
    StableIds
      .evidenceId(t, SourceType.DERIVED, record, snapshot, hash)
      .left
      .map(Vector(_))
      .flatMap { id =>
        val item = EvidenceItem(
          evidenceId = id,
          evidenceType = t,
          workId = workId(f),
          sourceDataset = SourceType.DERIVED,
          sourceRecordId = record,
          snapshot = snapshot,
          sourceUri = None,
          chunkId = None,
          graphPath = graphPath(f),
          score = 1.0,
          text = Some(text),
          textS3Uri = None,
          provenance = Provenance(
            SchemaVersions.EvidenceItem.current,
            SourceType.DERIVED,
            snapshot,
            record,
            inputPath(f),
            s"${RagVersions.EvidenceRule}+${RagVersions.EvidenceFactSchema}",
            sourceRun(f, activeRunId),
            textHash = Some(hash)
          )
        )
        summon[Validator[EvidenceItem]].validate(item) match {
          case vs if vs.nonEmpty => Left(vs)
          case _                 => Right(item)
        }
      }
  }

  /** The fact a graph evidence item carries, read back from its text. */
  def decode(item: EvidenceItem): Option[EvidenceFact] =
    if (item == null || !item.evidenceType.isGraphFact) None
    else
      item.text.flatMap(t =>
        scala.util
          .Try(ScholarPickler.read[EvidenceFact](t))
          .toOption
          .filter(evidenceType(_) == item.evidenceType)
      )
}
