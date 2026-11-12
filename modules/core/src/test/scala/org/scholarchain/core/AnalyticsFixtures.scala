package org.scholarchain.core

/** Synthetic, valid samples of the Phase 6 analytics contracts. The fixture graph is three
  * researchers in window 2015-2026, policy `coauthor-v1`:
  *
  * {{{
  *   A (openalex:A123) --1-- B (orcid:0000-0002-1825-0097) --2-- C (s2author:1741101)
  *   communities: {A, B} anchored at A, {C} anchored at C; one component {A, B, C}
  * }}}
  *
  * ID literals were computed by an independent Python implementation of the formulas on `StableIds`
  * (the same script reproduces the existing `Fixtures.CoauthorEdgeId`).
  */
object AnalyticsFixtures {
  import Fixtures.*

  val C = "s2author:1741101"
  val W2 = "dblp:conf/example/Example2020"
  val Policy = "coauthor-v1"

  val EdgeAB = CoauthorEdgeId // coedge-v1:0f6040a2acf3a29174aa85c7479aca13
  val EdgeBC = "coedge-v1:a8169aee8d5774627d296cbdcda48eba"
  val EdgeAC = "coedge-v1:29e46ae739d92fb4aef16367fc90da6b"
  val ScidM0 = "scid-v1:ddb5114d2dff694034fa90ae01a6d9e2"
  val ComponentA = "comp-v1:e3b71a51f5701db775cd6ef412f6b3ca"
  val CommunityA = "comm-v1:9f05098f8c27e1eb610f5abfbcbe80bd"
  val CommunityC = "comm-v1:86204e7c5446833e51bcd275dc5a3aa9"
  val PathAC = "path-v1:59b8069d51c2b40bcd3481bd0d904201"
  val PathCA = "path-v1:217a7a318a4523c88acbf6cadf6439ac"
  val SummaryB = "sum-v1:b04e914c8ad4b0c7dd18c6df2f225703"
  val SummaryTopic = "sum-v1:257bb27509d401b44519512689fab0c1"
  val LinkId = "cl-v1:d3523304760370b2de9f7e003200684c"
  val DecisionId = "rd-v1:406d3ac5b79f342bbc329327c489039e"
  val HadoopRun = "run-b0a79192d40ed5333bdd078e11be8650"
  val ResolverRun = "run-0109b636da94fba846cb97d3dc893c64"
  val HashA = "sha256:ca978112ca1bbdcafac231b39a23dc4da786eff8147c4e72b9807785afee48bb"
  val HashB = "sha256:3e23e8160039594a33894f6564e1b1348bbd7a0088d42c4acb73eeaed59c009d"
  val ConfigHash = "sha256:b79606fb3afea5bd1609ed40b622142f1c98125abcfe89a76a661b0e8e343910"

  val SummaryText =
    "Researcher orcid:0000-0002-1825-0097 has 2 distinct coauthors and 3 joint publications in 2015-2026."
  val SummaryTextHash = "sha256:c71136575ff89b3c29f6fb6c7fa9500f5b3f1a70181869aa5354e3e30dc88aa6"

  val labelPropagation: AlgorithmParameters = AlgorithmParameters(
    name = "label-propagation/1",
    maxIterations = Some(10),
    iterationsRun = Some(3),
    converged = Some(true)
  )

  val minLabel: AlgorithmParameters = AlgorithmParameters(
    name = "min-label-propagation/1",
    maxIterations = Some(20),
    iterationsRun = Some(2),
    converged = Some(true)
  )

  val peeling: AlgorithmParameters = AlgorithmParameters(
    name = "k-core-peeling/1",
    maxIterations = Some(50),
    iterationsRun = Some(2),
    converged = Some(true)
  )

  val sampledBrandes: AlgorithmParameters =
    AlgorithmParameters(name = "sampled-brandes/1", seed = Some(42L), sampleSize = Some(64))

  val linked: ResearcherResolution = ResearcherResolution(
    researcherId = A,
    status = ResearcherResolutionStatus.LINKED,
    mentionIds = Vector(M0),
    canonicalLinkIds = Vector(LinkId),
    resolutionPolicyVersion = "researcher-identity-policy/2",
    provenance = derivedProv(SchemaVersions.ResearcherResolution, "researchers/1")
  )

  val unresolved: ResearcherResolution = ResearcherResolution(
    researcherId = ScidM0,
    status = ResearcherResolutionStatus.UNRESOLVED,
    mentionIds = Vector(M0),
    decisionIds = Vector(DecisionId),
    resolutionPolicyVersion = "researcher-identity-policy/2",
    provenance = derivedProv(SchemaVersions.ResearcherResolution, "researchers/2")
  )

  val componentMembership: ComponentMembership = ComponentMembership(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    componentId = ComponentA,
    componentSize = 3L,
    provenance = derivedProv(SchemaVersions.ComponentMembership, "components/members/1")
  )

  val component: ComponentRecord = ComponentRecord(
    componentId = ComponentA,
    window = Window,
    policyVersion = Policy,
    anchorResearcherId = A,
    componentSize = 3L,
    edgeCount = 2L,
    algorithm = minLabel,
    provenance = derivedProv(SchemaVersions.ComponentRecord, "components/1")
  )

  val communityMembership: CommunityMembership = CommunityMembership(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    communityId = CommunityA,
    communitySize = 2L,
    provenance = derivedProv(SchemaVersions.CommunityMembership, "communities/members/1")
  )

  val community: CommunityRecord = CommunityRecord(
    communityId = CommunityA,
    window = Window,
    policyVersion = Policy,
    algorithm = labelPropagation,
    anchorResearcherId = A,
    communitySize = 2L,
    internalEdgeCount = 1L,
    crossCommunityEdgeCount = 1L,
    provenance = derivedProv(SchemaVersions.CommunityRecord, "communities/1")
  )

  val crossEdge: CrossCommunityEdge = CrossCommunityEdge(
    edgeId = EdgeBC,
    researcherA = B,
    researcherB = C,
    window = Window,
    policyVersion = Policy,
    communityA = CommunityA,
    communityB = CommunityC,
    jointPublicationCount = 2L,
    provenance = derivedProv(SchemaVersions.CrossCommunityEdge, "communities/cross/1")
  )

  val hopAB: PathHop = PathHop(EdgeAB, A, B, 1L, Vector(W), 2024, 2024)
  val hopBC: PathHop = PathHop(EdgeBC, B, C, 2L, Vector(W2, W), 2020, 2024)

  val path: PathEvidence = PathEvidence(
    pathId = PathAC,
    sourceResearcherId = A,
    targetResearcherId = C,
    window = Window,
    policyVersion = Policy,
    depthBound = 4,
    status = PathStatus.FOUND,
    distance = Some(2),
    hops = Vector(hopAB, hopBC),
    provenance = derivedProv(SchemaVersions.PathEvidence, "paths/1")
  )

  val bridge: BridgeRecord = BridgeRecord(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    communityId = CommunityA,
    communityAlgorithm = labelPropagation,
    degree = 2L,
    crossCommunityDegree = 1L,
    otherCommunitiesTouched = 1L,
    participationCoefficient = Some(0.5),
    sampledBetweenness = Some(1.0),
    betweennessAlgorithm = Some(sampledBrandes),
    measureVersion = "bridge-measures/1",
    provenance = derivedProv(SchemaVersions.BridgeRecord, "bridges/1")
  )

  val coreness: CorenessRecord = CorenessRecord(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    coreness = 1,
    degree = 2L,
    algorithm = peeling,
    provenance = derivedProv(SchemaVersions.CorenessRecord, "kcore/1")
  )

  val uncertainty: ResearcherUncertainty = ResearcherUncertainty(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    researcherStatus = ResearcherResolutionStatus.LINKED,
    distinctCoauthorCount = 2L,
    weightedDegree = 3L,
    unlinkedCoauthorCount = 0L,
    unresolvedCoauthorCount = 1L,
    conflictCoauthorCount = 0L,
    unlinkedEdgeWeight = 0L,
    unresolvedEdgeWeight = 2L,
    conflictEdgeWeight = 0L,
    uncertainCoauthorShare = Some(0.5),
    uncertainWeightShare = Some(2.0 / 3.0),
    metricVersion = "metrics-v1",
    provenance = derivedProv(SchemaVersions.ResearcherUncertainty, "uncertainty/1")
  )

  val summary: SemanticSummary = SemanticSummary(
    summaryId = SummaryB,
    kind = SummaryKind.RESEARCHER_PROFILE,
    templateId = "researcher-profile",
    templateVersion = 1,
    policyVersion = Policy,
    window = Some(Window),
    subjectIds = Vector(B),
    facts = Vector(
      SummaryFact(
        "distinctCoauthorCount",
        FactValueType.INTEGER,
        "2",
        "ResearcherMetrics.distinctCoauthorCount"
      ),
      SummaryFact("researcherId", FactValueType.IDENTIFIER, B, "ResearcherMetrics.researcherId"),
      SummaryFact("weightedDegree", FactValueType.INTEGER, "3", "ResearcherMetrics.weightedDegree"),
      SummaryFact("window", FactValueType.WINDOW, "2015-2026", "ResearcherMetrics.window")
    ),
    sourceEvidenceIds = Vector(EdgeAB, EdgeBC),
    renderedText = SummaryText,
    provenance =
      derivedProv(SchemaVersions.SemanticSummary, "summaries/1", textHash = Some(SummaryTextHash))
  )

  val rates: Vector[ResolutionRate] = Vector(
    ResolutionRate(
      ResolutionTask.RESEARCHER_IDENTITY,
      "resolver-run",
      516L,
      123L,
      5L,
      123.0 / 516.0,
      5.0 / 516.0,
      "resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json"
    ),
    ResolutionRate(
      ResolutionTask.WORK,
      "resolver-run",
      135L,
      3L,
      25L,
      3.0 / 135.0,
      25.0 / 135.0,
      "resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json"
    )
  )

  val disclosures: RunDisclosures = RunDisclosures(
    thresholdSensitivity = "Results depend on uncalibrated entity-resolution thresholds.",
    resolutionRates = rates,
    inheritedUncertainty = "Graph metrics inherit the uncertainty of entity resolution.",
    metricSupport = Vector(
      MetricSupport(
        "distinctCoauthorCount",
        "calibration",
        "Precision of accepted identity links is measured only on the calibration partition."
      )
    )
  )

  val runManifest: SparkRunManifest = SparkRunManifest(
    runId = RunId,
    jobName = "spark-analytics",
    codeVersion = "spark-analytics/1",
    ruleVersions = Map("coauthor-graph" -> "coauthor-graph/1"),
    inputs = Vector(
      RunInput("hadoop-run", Some(HadoopRun), "target/phase6/p4-out/run", HashA, Some(86L)),
      RunInput("resolution-run", Some(ResolverRun), "target/phase6/resolve/run", HashB)
    ),
    configHash = ConfigHash,
    graphPolicyVersion = Policy,
    windows = Vector(Window),
    seeds = Map("distanceSampling" -> 7L, "betweennessSampling" -> 42L),
    driverRowLimit = 1000L,
    outputs = Vector(
      OutputTable(
        "edges/type=coauthored_with",
        "out/edges/type=coauthored_with/window=2015-2026",
        OutputFormat.PARQUET,
        SchemaVersions.CoauthorEdge.current,
        Vector("window"),
        Some(Window),
        2L,
        HashA
      )
    ),
    jobs = Vector(
      JobCounters(
        "coauthor-graph",
        370L,
        200L,
        Map("SELF_PAIR_AFTER_RESOLUTION" -> 3L, "NO_YEAR" -> 1L),
        Map("worksWithoutYear" -> 1L)
      )
    ),
    algorithms = Vector(AlgorithmRun("communities", Window, labelPropagation)),
    invariantFailures = Vector(
      InvariantFailure("canonical-authorship", "TWO_POSITIONS_ONE_RESEARCHER", 1L, Vector(W))
    ),
    driverActions = Vector(
      DriverAction("coauthor-graph", DriverActionKind.COUNT, 1L, "edge counter"),
      DriverAction("paths", DriverActionKind.TAKE, 20L, "sample of unreachable benchmark pairs")
    ),
    disclosures = disclosures,
    knownLimitations = Vector(
      "ACM and IEEE DOIs of one paper are raised as CONFLICT, so coauthorships undercount.",
      "Initials-only names abstain, so coauthorships undercount."
    ),
    provenance = derivedProv(SchemaVersions.SparkRunManifest, "manifest")
  )

  private def entry(target: LoadTarget, name: String, schema: SchemaVersion): LoadEntry =
    LoadEntry(
      target = target,
      name = name,
      format = OutputFormat.PARQUET,
      paths = Vector(s"out/$name/window=2015-2026"),
      window = Some(Window),
      recordCount = 3L,
      contentHash = HashA,
      schemaVersion = schema.current
    )

  val loadManifest: LoadManifest = LoadManifest(
    runId = RunId,
    sparkRunManifestPath = "out/run-manifest.json",
    graphPolicyVersion = Policy,
    entries = Vector(
      entry(LoadTarget.NEPTUNE, "COAUTHORED_WITH", SchemaVersions.CoauthorEdge),
      entry(LoadTarget.DYNAMODB, "researcher-metrics", SchemaVersions.ResearcherMetrics),
      entry(LoadTarget.S3_VECTORS, "researcher-profile-v1", SchemaVersions.SemanticSummary),
      entry(LoadTarget.S3, "path-evidence", SchemaVersions.PathEvidence)
    ),
    provenance = derivedProv(SchemaVersions.LoadManifest, "load-manifest")
  )
}
