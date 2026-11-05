package org.scholarchain.core

/** One piece of evidence (README "GET /v1/evidence/{evidenceId}"). The wire shape is the README
  * example plus `sourceUri`, `chunkId`, and `graphPath` from the README data model.
  *
  * `evidenceId` must equal `StableIds.evidenceId(evidenceType, sourceDataset, sourceRecordId,
  * snapshot, provenance.textHash)`. `sourceDataset`, `sourceRecordId`, and `snapshot` must equal
  * `provenance.sourceDataset`, `provenance.sourceRecordId`, and `provenance.sourceVersion`.
  * `provenance.textHash` is required and, when `text` is present, must be its `Hashing.textHash`.
  * At least one of `text` and `textS3Uri` is present.
  *
  * @param workId
  *   the work the evidence is about, when it is about one work
  * @param graphPath
  *   node IDs along a path, for `GRAPH_PATH` evidence (at least two)
  * @param score
  *   a finite, normalized relevance within [0, 1], higher meaning more relevant. Core does not
  *   convert scores: a raw cosine similarity (which can be negative), a BM25 score (unbounded), or
  *   a vector-store distance (lower meaning closer) must be mapped to [0, 1] before an
  *   `EvidenceItem` is built, or `Contracts.write` refuses the item with `INVALID_CONFIDENCE`. The
  *   mapping (monotone, higher is more relevant) is the owner's choice, belongs to the fusion
  *   policy named by `retrieval.fusionPolicyVersion`, and must be recorded there, so that scores
  *   from one policy version are comparable. Decided: this stays ONE normalized score in [0, 1];
  *   there is no separate raw-value field. The raw-to-normalized mapping is the fusion policy's
  *   job, and `rag-engineer` and `storage-engineer` apply it before an item reaches core. Whether
  *   S3 Vectors returns a distance rather than a similarity is not verified here and still must be
  *   checked against the AWS documentation by `storage-engineer`.
  */
final case class EvidenceItem(
    evidenceId: String,
    evidenceType: EvidenceType,
    workId: Option[String] = None,
    sourceDataset: SourceType,
    sourceRecordId: String,
    snapshot: String,
    sourceUri: Option[String] = None,
    chunkId: Option[String] = None,
    graphPath: Option[Vector[String]] = None,
    score: Double,
    text: Option[String] = None,
    textS3Uri: Option[String] = None,
    provenance: Provenance
)

object EvidenceItem {
  given rw: ScholarPickler.ReadWriter[EvidenceItem] = ScholarPickler.macroRW
}

/** A bounded set of evidence for one query. Deterministic graph facts and descriptive semantic
  * context are kept in separate lists: every item of `graphEvidence` has a graph-fact type and
  * every item of `semanticContext` does not. `bundleId` must equal
  * `StableIds.bundleId(queryId, all evidence IDs)`; evidence IDs are unique across both lists.
  *
  * @param researcherIds
  *   canonical researcher IDs in scope
  * @param identityConfidence
  *   identity-resolution confidence by researcher ID, each within [0, 1]
  */
final case class EvidenceBundle(
    bundleId: String,
    queryId: String,
    researcherIds: Vector[String],
    window: Option[TimeWindow] = None,
    graphEvidence: Vector[EvidenceItem] = Vector.empty,
    semanticContext: Vector[EvidenceItem] = Vector.empty,
    identityConfidence: Map[String, Double] = Map.empty,
    provenance: Provenance
)

object EvidenceBundle {
  given rw: ScholarPickler.ReadWriter[EvidenceBundle] = ScholarPickler.macroRW
}

/** The `constraints` object of the README query request. */
final case class QueryConstraints(
    yearFrom: Option[Int] = None,
    yearTo: Option[Int] = None,
    topics: Vector[String] = Vector.empty,
    institutions: Vector[String] = Vector.empty,
    venues: Vector[String] = Vector.empty
)

object QueryConstraints {
  given rw: ScholarPickler.ReadWriter[QueryConstraints] = ScholarPickler.macroRW
}

/** The `analysis` object of the README query request. */
final case class QueryAnalysis(
    rankingMetric: Option[CollaborationMetric] = None,
    includeTeamSize: Boolean = false,
    includeBridgeMetrics: Boolean = false,
    includeCommunities: Boolean = false,
    includePaths: Boolean = false
)

object QueryAnalysis {
  given rw: ScholarPickler.ReadWriter[QueryAnalysis] = ScholarPickler.macroRW
}

/** The `retrieval` object of the README query request. The limits carry no default: values come
  * from configuration, and each must be positive.
  */
final case class QueryRetrieval(graphLimit: Int, vectorLimit: Int, maxPathDepth: Int)

object QueryRetrieval {
  given rw: ScholarPickler.ReadWriter[QueryRetrieval] = ScholarPickler.macroRW
}

/** The `output` object of the README query request. */
final case class QueryOutput(
    includeEvidence: Boolean,
    includeScores: Boolean,
    includeUncertainty: Boolean
)

object QueryOutput {
  given rw: ScholarPickler.ReadWriter[QueryOutput] = ScholarPickler.macroRW
}

/** The normalized, typed plan the planner derives from a question (README "QueryPlan"). Only
  * operations in `QueryOperation` can appear, so no arbitrary query text reaches a store.
  *
  * @param researcherNames
  *   names to resolve to canonical researcher IDs
  * @param promptVersion
  *   version of the planner prompt that produced the plan
  */
final case class QueryPlan(
    queryId: String,
    question: String,
    operations: Vector[QueryOperation],
    researcherNames: Vector[String] = Vector.empty,
    constraints: QueryConstraints,
    analysis: QueryAnalysis,
    retrieval: QueryRetrieval,
    output: QueryOutput,
    promptVersion: String,
    provenance: Provenance
)

object QueryPlan {
  given rw: ScholarPickler.ReadWriter[QueryPlan] = ScholarPickler.macroRW
}

/** One claim of an answer (README `claims[]`). `claimId` is `claim-<n>`, unique within a response.
  * A claim that is not `VERIFIED` must state its `uncertainty`; a `VERIFIED` or
  * `PARTIALLY_SUPPORTED` claim cites at least one evidence ID.
  */
final case class AnswerClaim(
    claimId: String,
    text: String,
    evidenceIds: Vector[String],
    verificationStatus: VerificationStatus,
    uncertainty: Option[String] = None,
    provenance: Provenance
)

object AnswerClaim {
  given rw: ScholarPickler.ReadWriter[AnswerClaim] = ScholarPickler.macroRW
}

/** The `bridgeMetric` object of a researcher answer: the bridge algorithm's name and its value. */
final case class BridgeMetric(name: String, value: Double)

object BridgeMetric {
  given rw: ScholarPickler.ReadWriter[BridgeMetric] = ScholarPickler.macroRW
}

/** One entry of `answer.researchers[]` (README "POST /v1/query"). */
final case class ResearcherAnswer(
    researcherId: String,
    displayName: String,
    publicationCount: Long,
    distinctCoauthorCount: Long,
    weightedDegree: Double,
    averageCoauthorsPerPaper: Double,
    maximumCoauthorsOnOnePaper: Long,
    maximumTeamWorkIds: Vector[String],
    componentId: String,
    communityId: Option[String] = None,
    bridgeMetric: Option[BridgeMetric] = None,
    claimIds: Vector[String]
)

object ResearcherAnswer {
  given rw: ScholarPickler.ReadWriter[ResearcherAnswer] = ScholarPickler.macroRW
}

/** The `answer` object of a synchronous response. */
final case class AnswerBody(summary: String, researchers: Vector[ResearcherAnswer])

object AnswerBody {
  given rw: ScholarPickler.ReadWriter[AnswerBody] = ScholarPickler.macroRW
}

/** The `links` object of a synchronous response. */
final case class AnswerLinks(evidence: String, explain: String)

object AnswerLinks {
  given rw: ScholarPickler.ReadWriter[AnswerLinks] = ScholarPickler.macroRW
}

/** A completed synchronous answer (README "POST /v1/query", synchronous response) plus the `window`
  * the answer applies to and `provenance`. `mode` is `"synchronous"`: the asynchronous
  * acknowledgement has no answer and is a REST model owned by the services module. Every `claimIds`
  * entry of a researcher names a claim of the response, and claim IDs are unique.
  */
final case class AnswerResponse(
    queryId: String,
    mode: String,
    answer: AnswerBody,
    claims: Vector[AnswerClaim],
    links: AnswerLinks,
    window: Option[TimeWindow] = None,
    provenance: Provenance
)

object AnswerResponse {
  given rw: ScholarPickler.ReadWriter[AnswerResponse] = ScholarPickler.macroRW

  /** The only response mode this contract describes. */
  val SynchronousMode: String = "synchronous"
}
