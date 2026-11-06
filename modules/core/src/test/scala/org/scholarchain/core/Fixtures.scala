package org.scholarchain.core

/** Synthetic, valid sample of every top-level contract. Nothing here comes from a real dataset or a
  * real run: names are `Example ...`, buckets are `example-...`, and the numbers are consistent
  * with each other only. Stable IDs are literals computed by an independent Python implementation
  * of the formulas documented on `StableIds` (see `StableIdsSpec`).
  */
object Fixtures {

  val W = "dblp:conf/example/Example2024"
  val A = "openalex:A123"
  // ORCID's documented example iD (check digit verified by IdFormat.orcidCheckDigitOk).
  val B = "orcid:0000-0002-1825-0097"
  val M0 = "am-v1:e3907d1510507de34b4425081a97c17c"
  val M1 = "am-v1:67b6447164b6248c71bda1c4fcbff566"
  val RunId = "run-085ea38cc16fcc8aa08f3268dfdf6c92"
  val QueryId = "qry-0123456789ABCDEFGHJKMNPQRS"
  val Snapshot = "2026-08-01"

  // The README GET /v1/evidence example: s2orc text chunk of doi:10.1234/example.
  val ReadmeWork = "doi:10.1234/example"
  val ReadmeText = "A bounded supporting excerpt or generated path summary."
  val ReadmeTextHash = "sha256:be9e9d9349cbdde2ed5202269f73a3505df06a75cc8d7a9f0def04f85e2686df"
  val TextEvidenceId = "ev-text-chunk-ba8e78a008453912df8bee3fd1f0acf6"
  val ChunkId = "chunk-v1:daca61cdb3bf45c34110da47929b85a7"

  val MetricText =
    "Researcher openalex:A123 has 1 distinct coauthor and 1 publication in 2015-2026."
  val MetricTextHash = "sha256:43577ba88f507c8c198453c729a0b2f83d2ccf687d52c9a6bc7947f98c6cd903"
  val MetricEvidenceId = "ev-metric-record-57e8100d3b089436ad1ffa0fca04abbc"
  val BundleId = "eb-9387bac329fe407b6641acc64eb7ea83"

  val CoauthorEdgeId = "coedge-v1:0f6040a2acf3a29174aa85c7479aca13"
  val CoauthoredGraphEdgeId = "ge-v1:7f3237ba28eaa563bfd2df6e977602b5"

  val Window: TimeWindow = TimeWindow(2015, 2026)

  /** Provenance of a record read from DBLP. */
  def sourceProv(schema: SchemaVersion): Provenance = Provenance(
    schemaVersion = schema.current,
    sourceDataset = SourceType.DBLP,
    sourceVersion = Snapshot,
    sourceRecordId = "conf/example/Example2024",
    inputPath = "s3://example-raw/dblp/snapshot_date=2026-08-01/dblp.xml.gz",
    ruleVersion = "parse-v1",
    runId = RunId,
    outputPath = Some("s3://example-curated/works/run_id=" + RunId + "/"),
    counters = Map("recordsIn" -> 10L, "recordsOut" -> 9L, "rejects" -> 1L),
    textHash = None
  )

  /** Provenance of a value the pipeline derived. */
  def derivedProv(
      schema: SchemaVersion,
      recordId: String = "pipeline/derive-1",
      textHash: Option[String] = None
  ): Provenance = Provenance(
    schemaVersion = schema.current,
    sourceDataset = SourceType.DERIVED,
    sourceVersion = Snapshot,
    sourceRecordId = recordId,
    inputPath = "s3://example-curated/inputs/snapshot_date=2026-08-01/",
    ruleVersion = "derive-v1",
    runId = RunId,
    outputPath = Some("s3://example-graph/output/run_id=" + RunId + "/"),
    counters = Map("recordsIn" -> 2L, "recordsOut" -> 1L),
    textHash = textHash
  )

  val mention0: AuthorMention = AuthorMention(
    mentionId = M0,
    workId = W,
    ordinal = 0,
    rawName = "Example Author One",
    normalizedName = "example author one",
    affiliationRaw = Some("Example University"),
    provenance = sourceProv(SchemaVersions.AuthorMention)
  )

  val mention1: AuthorMention = AuthorMention(
    mentionId = M1,
    workId = W,
    ordinal = 1,
    rawName = "Example Author Two",
    normalizedName = "example author two",
    orcid = Some("0000-0002-1825-0097"),
    provenance = sourceProv(SchemaVersions.AuthorMention)
  )

  val work: WorkRecord = WorkRecord(
    workId = W,
    source = SourceType.DBLP,
    sourceRecordId = "conf/example/Example2024",
    title = "An Example Paper on Distributed Systems",
    normalizedTitle = "an example paper on distributed systems",
    year = Some(2024),
    venueId = Some("dblp-venue:conf/example"),
    doi = Some("10.1234/example"),
    authors = Vector(mention0, mention1),
    provenance = sourceProv(SchemaVersions.Work)
  )

  val researcher: CanonicalResearcher = CanonicalResearcher(
    researcherId = A,
    displayName = "Example Author One",
    normalizedName = "example author one",
    externalIds = Map("openalex" -> "A123"),
    nameVariants = Vector("E. Author One"),
    affiliationIds = Vector("openalex:I456"),
    mentionIds = Vector(M0),
    identityConfidence = 0.97,
    resolutionPolicyVersion = "er-v1",
    provenance = derivedProv(SchemaVersions.CanonicalResearcher, "er/clusters/1")
  )

  val authorship: AuthorshipRecord = AuthorshipRecord(
    mentionId = M0,
    workId = W,
    researcherId = A,
    authorOrdinal = 0,
    teamSize = 2,
    year = Some(2024),
    resolutionConfidence = 0.97,
    provenance = derivedProv(SchemaVersions.AuthorshipRecord, "er/authorship/1")
  )

  val team: PublicationTeam = PublicationTeam(
    workId = W,
    year = Some(2024),
    authorCount = 2,
    researcherIds = Vector(A, B),
    provenance = derivedProv(SchemaVersions.PublicationTeam, "teams/1")
  )

  val pairCandidate: CoauthorPairCandidate = CoauthorPairCandidate(
    researcherA = A,
    researcherB = B,
    workId = W,
    year = Some(2024),
    teamSize = 2,
    authorPositionA = 1,
    authorPositionB = 2,
    provenance = derivedProv(SchemaVersions.CoauthorPairCandidate, "pairs/1")
  )

  val coauthorEdge: CoauthorEdge = CoauthorEdge(
    edgeId = CoauthorEdgeId,
    researcherA = A,
    researcherB = B,
    window = Window,
    policyVersion = "coauthor-v1",
    jointPublicationCount = 1L,
    firstCollaborationYear = 2024,
    lastCollaborationYear = 2024,
    representativeWorkIds = Vector(W),
    provenance = derivedProv(SchemaVersions.CoauthorEdge, "edges/1")
  )

  val metrics: ResearcherMetrics = ResearcherMetrics(
    researcherId = A,
    publicationCount = 1L,
    distinctCoauthorCount = 1L,
    totalCoauthorOccurrences = 1L,
    averageCoauthorsPerPaper = 1.0,
    maximumCoauthorsOnOnePaper = 1L,
    maximumTeamWorkIds = Vector(W),
    weightedDegree = 1.0,
    componentId = "cc-1",
    componentSize = 2L,
    communityId = Some("community-1"),
    bridgeScore = Some(0.0),
    bridgeAlgorithm = Some("approxBetweenness"),
    coreness = Some(1),
    windowStartYear = 2015,
    windowEndYear = 2026,
    metricVersion = "metrics-v1",
    provenance = derivedProv(SchemaVersions.ResearcherMetrics, "metrics/1")
  )

  val venue: Venue = Venue(
    venueId = "dblp-venue:conf/example",
    name = "Example Conference",
    normalizedName = "example conference",
    provenance = sourceProv(SchemaVersions.Venue)
  )

  val institution: Institution = Institution(
    institutionId = "openalex:I456",
    name = "Example University",
    normalizedName = "example university",
    countryCode = Some("CH"),
    provenance = derivedProv(SchemaVersions.Institution, "institutions/1")
  )

  val topic: Topic = Topic(
    topicId = "openalex:T789",
    label = "Distributed Systems",
    normalizedLabel = "distributed systems",
    provenance = derivedProv(SchemaVersions.Topic, "topics/1")
  )

  /** Provenance of a record read from OpenAlex. */
  def openAlexProv(schema: SchemaVersion, recordId: String): Provenance = Provenance(
    schemaVersion = schema.current,
    sourceDataset = SourceType.OPENALEX,
    sourceVersion = Snapshot,
    sourceRecordId = recordId,
    inputPath = "s3://example-raw/openalex/snapshot_date=2026-08-01/",
    ruleVersion = "normalize-v1",
    runId = RunId,
    outputPath = Some("s3://example-curated/openalex/run_id=" + RunId + "/"),
    counters = Map("recordsIn" -> 10L, "recordsOut" -> 9L),
    textHash = None
  )

  val workTopicLink: WorkTopicLink = WorkTopicLink(
    workId = "openalex:W123",
    topicId = "openalex:T789",
    score = Some(0.9995),
    rank = Some(0),
    provenance = openAlexProv(SchemaVersions.WorkTopicLink, "W123")
  )

  val authorEnrichment: AuthorEnrichment = AuthorEnrichment(
    source = SourceType.OPENALEX,
    sourceAuthorId = "A123",
    displayName = "Example Author One",
    nameAlternatives = Vector("E. Author", "Example A. One"),
    orcid = Some("0000-0002-1825-0097"),
    institutionIds = Vector("ror:02mhbdp94"),
    topicIds = Vector("openalex:T789"),
    affiliations = Vector(AuthorAffiliation("openalex:I456", Vector(2018, 2019))),
    worksCount = Some(33L),
    citedByCount = Some(214L),
    provenance = openAlexProv(SchemaVersions.AuthorEnrichment, "A123")
  )

  val MatchCandidateId = "mc-v1:6915a6c333eaf1c8edb9a920dd4b9bcc"

  /** Mention pair (M1 sorts before M0) found by the NAME_INITIALS block. */
  val matchCandidate: MatchCandidate = MatchCandidate(
    candidateId = MatchCandidateId,
    kind = MatchCandidateKind.RESEARCHER_MENTION,
    leftId = M1,
    rightId = M0,
    blockKey = "e|author",
    blockType = "NAME_INITIALS",
    blockSize = 2,
    features = Map("jaroWinkler" -> 0.5, "sharedInitials" -> 1.0),
    featureVersion = "features-v1",
    provenance = derivedProv(SchemaVersions.MatchCandidate, "blocking/1")
  )

  val decision: MatchDecision = MatchDecision(
    sourceId = M1,
    targetId = B,
    features = Map("orcidExact" -> 1.0),
    rulesFired = Vector("exact-orcid"),
    decision = MatchOutcome.ACCEPTED,
    confidence = 0.99,
    reasonCodes = Vector("EXACT_ORCID_MATCH"),
    policyVersion = "er-v1",
    decidedAt = "2026-08-02T00:00:00Z",
    runId = RunId,
    provenance = derivedProv(SchemaVersions.MatchDecision, "er/decisions/1")
  )

  val node: GraphNode = GraphNode(
    nodeId = A,
    nodeType = GraphNodeType.Researcher,
    label = Some("Example Author One"),
    properties = Map("normalizedName" -> "example author one"),
    provenance = derivedProv(SchemaVersions.GraphNode, "nodes/1")
  )

  val edge: GraphEdge = GraphEdge(
    edgeId = CoauthoredGraphEdgeId,
    fromId = A,
    edgeType = GraphEdgeType.COAUTHORED_WITH,
    toId = B,
    policyVersion = "graph-v1",
    sourceEvidence = Vector(W),
    properties = Map(
      "jointPublicationCount" -> "1",
      "firstCollaborationYear" -> "2024",
      "lastCollaborationYear" -> "2024",
      "representativeWorkIds" -> W
    ),
    provenance = derivedProv(SchemaVersions.GraphEdge, "graph/edges/1")
  )

  /** The README evidence example: an s2orc text chunk of `doi:10.1234/example`. */
  val textEvidence: EvidenceItem = EvidenceItem(
    evidenceId = TextEvidenceId,
    evidenceType = EvidenceType.TEXT_CHUNK,
    workId = Some(ReadmeWork),
    sourceDataset = SourceType.S2ORC,
    sourceRecordId = "s2:abc",
    snapshot = Snapshot,
    chunkId = Some(ChunkId),
    score = 0.842,
    text = Some(ReadmeText),
    textS3Uri = Some("s3://example-rag/chunks/0"),
    provenance = Provenance(
      schemaVersion = SchemaVersions.EvidenceItem.current,
      sourceDataset = SourceType.S2ORC,
      sourceVersion = Snapshot,
      sourceRecordId = "s2:abc",
      inputPath = "s3://example-raw/s2orc/snapshot_date=2026-08-01/",
      ruleVersion = "chunk-v1",
      runId = RunId,
      textHash = Some(ReadmeTextHash)
    )
  )

  val metricEvidence: EvidenceItem = EvidenceItem(
    evidenceId = MetricEvidenceId,
    evidenceType = EvidenceType.METRIC_RECORD,
    sourceDataset = SourceType.DERIVED,
    sourceRecordId = "metrics/type=researcher/window=2015-2026/openalex:A123",
    snapshot = Snapshot,
    score = 1.0,
    text = Some(MetricText),
    provenance = derivedProv(
      SchemaVersions.EvidenceItem,
      "metrics/type=researcher/window=2015-2026/openalex:A123",
      Some(MetricTextHash)
    )
  )

  val bundle: EvidenceBundle = EvidenceBundle(
    bundleId = BundleId,
    queryId = QueryId,
    researcherIds = Vector(A),
    window = Some(Window),
    graphEvidence = Vector(metricEvidence),
    semanticContext = Vector(textEvidence),
    identityConfidence = Map(A -> 0.97),
    provenance = derivedProv(SchemaVersions.EvidenceBundle, "bundles/1")
  )

  val plan: QueryPlan = QueryPlan(
    queryId = QueryId,
    question =
      "Which researchers have the most distinct coauthors in distributed systems since 2015?",
    operations = Vector(
      QueryOperation.RESEARCHER_RANKING,
      QueryOperation.MAXIMUM_TEAM_SIZE,
      QueryOperation.BRIDGE_RANKING,
      QueryOperation.TOPIC_FILTER
    ),
    constraints = QueryConstraints(
      yearFrom = Some(2015),
      yearTo = Some(2026),
      topics = Vector("distributed systems")
    ),
    analysis = QueryAnalysis(
      rankingMetric = Some(CollaborationMetric.DISTINCT_COAUTHOR_COUNT),
      includeTeamSize = true,
      includeBridgeMetrics = true,
      includeCommunities = true,
      includePaths = true
    ),
    retrieval = QueryRetrieval(graphLimit = 100, vectorLimit = 30, maxPathDepth = 6),
    output = QueryOutput(includeEvidence = true, includeScores = true, includeUncertainty = true),
    promptVersion = "planner-prompt-v1",
    provenance = derivedProv(SchemaVersions.QueryPlan, QueryId)
  )

  val claim: AnswerClaim = AnswerClaim(
    claimId = "claim-1",
    text = "The researcher has 1 distinct coauthor in the selected 2015 to 2026 window.",
    evidenceIds = Vector(MetricEvidenceId),
    verificationStatus = VerificationStatus.VERIFIED,
    uncertainty = Some("The value depends on the identity-resolution policy and dataset snapshot."),
    provenance = derivedProv(SchemaVersions.AnswerClaim, QueryId)
  )

  val response: AnswerResponse = AnswerResponse(
    queryId = QueryId,
    mode = AnswerResponse.SynchronousMode,
    answer = AnswerBody(
      summary = "Synthetic example summary.",
      researchers = Vector(
        ResearcherAnswer(
          researcherId = A,
          displayName = "Example Author One",
          publicationCount = 1L,
          distinctCoauthorCount = 1L,
          weightedDegree = 1.0,
          averageCoauthorsPerPaper = 1.0,
          maximumCoauthorsOnOnePaper = 1L,
          maximumTeamWorkIds = Vector(W),
          componentId = "cc-1",
          communityId = Some("community-1"),
          bridgeMetric = Some(BridgeMetric("approxBetweenness", 0.0)),
          claimIds = Vector("claim-1")
        )
      )
    ),
    claims = Vector(claim),
    links = AnswerLinks(
      evidence = s"/v1/queries/$QueryId/evidence",
      explain = s"/v1/explain/$QueryId"
    ),
    window = Some(Window),
    provenance = derivedProv(SchemaVersions.AnswerResponse, QueryId)
  )
}
