package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** P6-WO-01b: the resolver member-key helper and the Spark output-table contracts (work resolution,
  * edge support, drops, collaboration statistics, component summary, distance estimate, temporal
  * change, community match, window summary), plus the manifest additions.
  */
class AnalyticsTablesSpec extends FunSuite with TestSupport {
  import Fixtures.*
  import AnalyticsFixtures.*

  private def has(vs: Vector[Violation], code: ViolationCode, path: String): Unit =
    assert(
      vs.exists(x => x.code == code && x.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )

  private def valid[T](x: T)(using Validator[T]): Unit =
    assertEquals(summon[Validator[T]].validate(x), Vector.empty[Violation])

  private def bad[T: ScholarPickler.ReadWriter](x: T, code: ViolationCode, path: String)(using
      Validator[T]
  ): Unit = {
    has(summon[Validator[T]].validate(x), code, path)
    assert(Contracts.write(x).isLeft, s"Contracts.write accepted an invalid record: $x")
  }

  private def roundTrips[T](name: String, value: T, schema: SchemaVersion)(using
      rw: ScholarPickler.ReadWriter[T],
      v: Validator[T]
  ): Unit =
    test(s"$name is valid and round-trips through Contracts byte for byte") {
      valid(value)
      val json = okAll(Contracts.write(value))
      assertEquals(Contracts.read[T](json), Right(value))
      assertEquals(okAll(Contracts.write(okAll(Contracts.read[T](json)))), json)
      assert(json.contains("\"schemaVersion\":\"" + schema.current + "\""), json)
    }

  private def prov(schema: SchemaVersion, key: String) = derivedProv(schema, key)

  // ---- resolver member key -----------------------------------------------------------------------

  // Real links of the reference resolver run run-0109b636da94fba846cb97d3dc893c64
  // (links/task=RESEARCHER_IDENTITY/canonical-links.jsonl): sourceQualifiedIds -> memberId.
  private val DblpMember = "am-v1:001deb2b40532574ac229ccf7b137467" // dblp:conf/dac/JiangWFYL25#5
  private val OpenAlexMember = "am-v1:07330f3878ff643305918779a791e962" // openalex:W2049389210#5

  test("resolver member key: golden against real links of the reference resolver run") {
    assertEquals(
      ok(StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/dac/JiangWFYL25", 5)),
      DblpMember
    )
    assertEquals(
      ok(StableIds.resolverMemberMentionId(SourceType.OPENALEX, "W2049389210", 5)),
      OpenAlexMember
    )
  }

  test("resolver member key: position is one-based and equals the mention ID of ordinal - 1") {
    val wid = ok(StableIds.workId("dblp", "conf/dac/JiangWFYL25"))
    assertEquals(ok(StableIds.mentionId(wid, 4)), DblpMember)
    assertNotEquals(
      ok(StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/dac/JiangWFYL25", 4)),
      DblpMember
    )
    assertEquals(
      ok(
        StableIds.resolverMemberMentionId(
          SourceType.DBLP,
          "conf/dac/JiangWFYL25",
          ok(AuthorPosition.fromOrdinal(4))
        )
      ),
      DblpMember
    )
    assertEquals(
      codeOf(StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x", 0)),
      MALFORMED_ID
    )
  }

  test("resolver member key: the record ID is normalized as the resolver does, unlike a raw key") {
    // An openalex.org URL prefix and surrounding whitespace normalize to the same member ID ...
    Seq("https://openalex.org/W2049389210", "http://openalex.org/W2049389210", " W2049389210 ")
      .foreach { raw =>
        assertEquals(
          ok(StableIds.resolverMemberMentionId(SourceType.OPENALEX, raw, 5)),
          OpenAlexMember,
          raw
        )
        // ... while the raw "<source>:<record id>" key is not a work ID, so no member matches it.
        assert(StableIds.mentionId(s"openalex:$raw", 4).isLeft, raw)
      }
    // A record ID with a character outside the ID alphabet is percent-encoded.
    val spaced = ok(StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x/A B", 1))
    assertEquals(spaced, ok(StableIds.mentionId("dblp:conf/x/A%20B", 0)))
    assert(StableIds.mentionId("dblp:conf/x/A B", 0).isLeft)
  }

  test("resolver member key: invalid inputs are violations, never exceptions") {
    assertEquals(
      codeOf(StableIds.resolverMemberMentionId(SourceType.ORCID, "0000-0002-1825-0097", 1)),
      MALFORMED_ID
    )
    assertEquals(codeOf(StableIds.resolverMemberMentionId(null, "conf/x", 1)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.resolverMemberMentionId(SourceType.DBLP, " ", 1)), MALFORMED_ID)
    assertEquals(
      codeOf(StableIds.resolverMemberMentionId(SourceType.OPENALEX, "A123", 1)),
      MALFORMED_ID
    )
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private val drop = DropRecord(
    stage = "coauthor-graph",
    category = DropCategory.POLICY,
    reasonCode = "RESOLUTION_SELF_PAIR",
    recordKind = "pair-candidate",
    recordKey = W,
    sourceRef = "target/phase6/p4-out/run/pair-candidates",
    detail = "both endpoints resolve to openalex:A123",
    provenance = prov(SchemaVersions.DropRecord, "drops/1")
  )

  private val workRes = WorkResolutionRecord(
    workId = W,
    source = SourceType.DBLP,
    sourceRecordId = "conf/example/Example2024",
    year = Some(2024),
    teamSize = 2,
    canonicalWorkId = W,
    workLinkId = Some(LinkId),
    workLinkStatus = Some(LinkStatus.LINKED),
    included = true,
    representativeWorkId = W,
    provenance = prov(SchemaVersions.WorkResolutionRecord, "works/1")
  )

  private val support = EdgeSupportRecord(
    edgeId = EdgeBC,
    researcherA = B,
    researcherB = C,
    window = Window,
    policyVersion = Policy,
    workId = W2,
    year = 2020,
    provenance = prov(SchemaVersions.EdgeSupportRecord, "support/1")
  )

  private val stats = CollaborationStatsRecord(
    researcherId = B,
    window = Window,
    policyVersion = Policy,
    status = ResearcherResolutionStatus.LINKED,
    publicationCount = 2L,
    distinctCoauthorCount = 2L,
    totalCoauthorOccurrences = 3L,
    averageCoauthorsPerPaper = 1.5,
    maximumCoauthorsOnOnePaper = 2L,
    maximumTeamWorkIds = Vector(W),
    maximumTeamWorkCount = 1L,
    weightedDegree = 3L,
    metricVersion = "collaboration-metrics/1",
    provenance = prov(SchemaVersions.CollaborationStatsRecord, "stats/1")
  )

  private val componentSummary = ComponentSummaryRecord(
    window = Window,
    policyVersion = Policy,
    researchers = 5L,
    components = 3L,
    singletons = 2L,
    largestComponentSize = 3L,
    largestComponentFraction = Some(3.0 / 5.0),
    algorithm = minLabel,
    provenance = prov(SchemaVersions.ComponentSummaryRecord, "components/summary")
  )

  private val distanceAlgorithm = AlgorithmParameters(
    name = "sampled-bfs-distance/1",
    seed = Some(7L),
    sampleSize = Some(32),
    maxIterations = Some(8),
    iterationsRun = Some(3),
    converged = Some(true)
  )

  // Path A - B - C: from every source, distances {1, 2}, {1, 1}, {1, 2}: 6 pairs, mean 8/6.
  private val distance = DistanceEstimateRecord(
    window = Window,
    policyVersion = Policy,
    componentId = ComponentA,
    componentSize = 3L,
    sampledSources = 3L,
    exact = true,
    reachedPairs = 6L,
    averagePathLength = 8.0 / 6.0,
    effectiveDiameter = 2,
    maxObservedDistance = 2,
    algorithm = distanceAlgorithm,
    provenance = prov(SchemaVersions.DistanceEstimateRecord, "distances/1")
  )

  private val W2005 = TimeWindow(2000, 2005)
  private val W2010 = TimeWindow(2006, 2010)
  private val CommFrom = ok(StableIds.communityId(W2005, Policy, "monotone-label-propagation/1", A))
  private val CommTo = ok(StableIds.communityId(W2010, Policy, "monotone-label-propagation/1", A))

  private val featuresFrom = WindowFeatureValues(
    publicationCount = 1L,
    distinctCoauthorCount = 1L,
    weightedDegree = 1L,
    averageCoauthorsPerPaper = 1.0,
    maximumCoauthorsOnOnePaper = 1L,
    componentSize = Some(2L),
    inLargestComponent = Some(true),
    communityId = Some(CommFrom),
    participationCoefficient = Some(0.0),
    crossCommunityDegree = Some(0L),
    coreness = Some(1)
  )

  private val featuresTo = featuresFrom.copy(
    publicationCount = 3L,
    distinctCoauthorCount = 2L,
    weightedDegree = 4L,
    averageCoauthorsPerPaper = 1.5,
    maximumCoauthorsOnOnePaper = 2L,
    componentSize = Some(3L),
    communityId = Some(CommTo),
    participationCoefficient = Some(0.5),
    crossCommunityDegree = Some(1L),
    coreness = Some(1)
  )

  private val change = TemporalChangeRecord(
    researcherId = B,
    fromWindow = W2005,
    toWindow = W2010,
    policyVersion = Policy,
    from = Some(featuresFrom),
    to = Some(featuresTo),
    deltaDistinctCoauthorCount = Some(1L),
    deltaWeightedDegree = Some(3L),
    deltaAverageCoauthorsPerPaper = Some(0.5),
    deltaMaximumCoauthorsOnOnePaper = Some(1L),
    deltaComponentSize = Some(1L),
    deltaParticipationCoefficient = Some(0.5),
    deltaCoreness = Some(0),
    communityContinued = Some(true),
    changeVersion = "temporal-change/1",
    provenance = prov(SchemaVersions.TemporalChangeRecord, "temporal/1")
  )

  private val communityMatch = CommunityMatchRecord(
    fromWindow = W2005,
    toWindow = W2010,
    policyVersion = Policy,
    fromCommunityId = CommFrom,
    toCommunityId = CommTo,
    shared = 2L,
    fromSize = 2L,
    toSize = 3L,
    jaccard = 2.0 / 3.0,
    provenance = prov(SchemaVersions.CommunityMatchRecord, "temporal/matches/1")
  )

  private val windowSummary = WindowSummaryRecord(
    window = Window,
    policyVersion = Policy,
    researchers = 3L,
    edges = 2L,
    components = 1L,
    singletons = 0L,
    largestComponentFraction = Some(1.0),
    communities = 2L,
    communityConverged = true,
    communityIterations = 3,
    meanDistinctCoauthorCount = Some(4.0 / 3.0),
    meanAverageCoauthorsPerPaper = Some(1.0),
    meanMaximumCoauthorsOnOnePaper = Some(1.0),
    meanParticipationCoefficient = Some(0.5 / 3.0),
    researchersWithCrossCommunityCoauthor = 2L,
    maxCoreness = Some(1),
    provenance = prov(SchemaVersions.WindowSummaryRecord, "temporal/summary")
  )

  roundTrips("DropRecord", drop, SchemaVersions.DropRecord)
  roundTrips(
    "DropRecord (INTEGRITY, unparseable line keyed by its hash)",
    drop.copy(
      stage = "inputs",
      category = DropCategory.INTEGRITY,
      reasonCode = "SCHEMA_INVALID",
      recordKind = "selected-works",
      recordKey = HashA,
      detail = ""
    ),
    SchemaVersions.DropRecord
  )
  roundTrips("WorkResolutionRecord", workRes, SchemaVersions.WorkResolutionRecord)
  roundTrips(
    "WorkResolutionRecord (no link, own canonical work)",
    workRes.copy(workLinkId = None, workLinkStatus = None, year = None),
    SchemaVersions.WorkResolutionRecord
  )
  roundTrips(
    "WorkResolutionRecord (merged, not the representative)",
    workRes.copy(workId = W2, canonicalWorkId = W, included = false, representativeWorkId = W),
    SchemaVersions.WorkResolutionRecord
  )
  roundTrips("EdgeSupportRecord", support, SchemaVersions.EdgeSupportRecord)
  roundTrips("CollaborationStatsRecord", stats, SchemaVersions.CollaborationStatsRecord)
  roundTrips(
    "CollaborationStatsRecord (single-author work: zero coauthors)",
    stats.copy(
      publicationCount = 1L,
      distinctCoauthorCount = 0L,
      totalCoauthorOccurrences = 0L,
      averageCoauthorsPerPaper = 0.0,
      maximumCoauthorsOnOnePaper = 0L,
      weightedDegree = 0L
    ),
    SchemaVersions.CollaborationStatsRecord
  )
  roundTrips("ComponentSummaryRecord", componentSummary, SchemaVersions.ComponentSummaryRecord)
  roundTrips(
    "ComponentSummaryRecord (empty window)",
    componentSummary.copy(
      researchers = 0L,
      components = 0L,
      singletons = 0L,
      largestComponentSize = 0L,
      largestComponentFraction = None
    ),
    SchemaVersions.ComponentSummaryRecord
  )
  roundTrips("DistanceEstimateRecord", distance, SchemaVersions.DistanceEstimateRecord)
  roundTrips("TemporalChangeRecord", change, SchemaVersions.TemporalChangeRecord)
  roundTrips(
    "TemporalChangeRecord (researcher only in the later window)",
    TemporalChangeRecord(
      researcherId = B,
      fromWindow = W2005,
      toWindow = W2010,
      policyVersion = Policy,
      to = Some(featuresTo),
      changeVersion = "temporal-change/1",
      provenance = prov(SchemaVersions.TemporalChangeRecord, "temporal/2")
    ),
    SchemaVersions.TemporalChangeRecord
  )
  roundTrips("CommunityMatchRecord", communityMatch, SchemaVersions.CommunityMatchRecord)
  roundTrips("WindowSummaryRecord", windowSummary, SchemaVersions.WindowSummaryRecord)
  roundTrips(
    "WindowSummaryRecord (empty window)",
    WindowSummaryRecord(
      window = Window,
      policyVersion = Policy,
      researchers = 0L,
      edges = 0L,
      components = 0L,
      singletons = 0L,
      communities = 0L,
      communityConverged = true,
      communityIterations = 0,
      researchersWithCrossCommunityCoauthor = 0L,
      provenance = prov(SchemaVersions.WindowSummaryRecord, "temporal/summary/2")
    ),
    SchemaVersions.WindowSummaryRecord
  )

  // ---- schema versions and wire values -----------------------------------------------------------

  test("the table schema versions are outside SchemaVersions.all and inside allKnown") {
    val tables = Vector(
      SchemaVersions.WorkResolutionRecord,
      SchemaVersions.EdgeSupportRecord,
      SchemaVersions.DropRecord,
      SchemaVersions.CollaborationStatsRecord,
      SchemaVersions.ComponentSummaryRecord,
      SchemaVersions.DistanceEstimateRecord,
      SchemaVersions.TemporalChangeRecord,
      SchemaVersions.CommunityMatchRecord,
      SchemaVersions.WindowSummaryRecord
    )
    assertEquals(
      tables.map(_.current),
      Vector(
        "work-resolution-v1",
        "edge-support-v1",
        "drop-record-v1",
        "collaboration-stats-v1",
        "component-summary-v1",
        "distance-estimate-v1",
        "temporal-change-v1",
        "community-match-v1",
        "window-summary-v1"
      )
    )
    tables.foreach { t =>
      assert(!SchemaVersions.all.contains(t), t.current)
      assert(SchemaVersions.analytics.contains(t), t.current)
      assert(ManifestCheck.knownSchema(t.current), t.current)
    }
    assertEquals(SchemaVersions.all.size, 23)
  }

  test("enum DropCategory: wire values are frozen and an unknown one is rejected") {
    assertEquals(
      DropCategory.values.toSeq.map(c => ujson.read(ScholarPickler.write(c)).str),
      Seq("INTEGRITY", "POLICY")
    )
    val json = okAll(Contracts.write(drop)).replace("\"POLICY\"", "\"OTHER\"")
    assert(codesOf(Contracts.read[DropRecord](json)).contains(UNKNOWN_ENUM_VALUE))
  }

  test("the edge support pointer is edge-support/<edgeId>") {
    assertEquals(EdgeSupportRecord.pointer(EdgeBC), s"edge-support/$EdgeBC")
  }

  // ---- negative tests ----------------------------------------------------------------------------

  test("DropRecord: stage, reason code, keys and bounded detail") {
    bad(drop.copy(stage = "coauthor graph"), INVALID_VALUE, "stage")
    bad(drop.copy(reasonCode = "self pair"), INVALID_VALUE, "reasonCode")
    bad(drop.copy(reasonCode = "POLICY/RESOLUTION_SELF_PAIR"), INVALID_VALUE, "reasonCode")
    bad(drop.copy(recordKey = " "), INVALID_VALUE, "recordKey")
    bad(drop.copy(recordKind = ""), INVALID_VALUE, "recordKind")
    bad(drop.copy(sourceRef = ""), INVALID_VALUE, "sourceRef")
    bad(drop.copy(detail = "x" * (DropRecord.MaxDetail + 1)), INVALID_VALUE, "detail")
    valid(drop.copy(detail = "x" * DropRecord.MaxDetail))
    assert(codesOf(Contracts.write(drop.copy(category = null))).contains(MISSING_FIELD))
  }

  test(
    "WorkResolutionRecord: link fields together, canonical only through LINKED, one representative"
  ) {
    bad(workRes.copy(workLinkStatus = None), INCONSISTENT_RECORD, "workLinkStatus")
    bad(
      workRes.copy(workLinkStatus = Some(LinkStatus.CONFLICTED), canonicalWorkId = W2),
      INCONSISTENT_RECORD,
      "canonicalWorkId"
    )
    bad(
      workRes.copy(workLinkId = None, workLinkStatus = None, canonicalWorkId = W2),
      INCONSISTENT_RECORD,
      "canonicalWorkId"
    )
    bad(workRes.copy(included = false), INCONSISTENT_RECORD, "included")
    bad(workRes.copy(representativeWorkId = W2), INCONSISTENT_RECORD, "included")
    bad(workRes.copy(workLinkId = Some(DecisionId)), MALFORMED_ID, "workLinkId")
    bad(workRes.copy(teamSize = -1), INVALID_VALUE, "teamSize")
    bad(workRes.copy(year = Some(99)), INVALID_TIME_WINDOW, "year")
    bad(workRes.copy(canonicalWorkId = A), MALFORMED_ID, "canonicalWorkId")
    bad(workRes.copy(sourceRecordId = ""), INVALID_VALUE, "sourceRecordId")
  }

  test("EdgeSupportRecord: recomputed edge ID, canonical pair, year inside the window") {
    bad(support.copy(edgeId = EdgeAB), MALFORMED_ID, "edgeId")
    bad(support.copy(researcherA = C, researcherB = B), INVALID_PAIR_ORDER, "researcherA")
    bad(support.copy(year = 2014), INCONSISTENT_RECORD, "year")
    bad(support.copy(policyVersion = "coauthor-v2"), MALFORMED_ID, "edgeId")
    bad(support.copy(workId = ComponentA), MALFORMED_ID, "workId")
  }

  test("CollaborationStatsRecord: P_r >= 1 and the README relations") {
    bad(stats.copy(publicationCount = 0L), INVALID_VALUE, "publicationCount")
    bad(stats.copy(averageCoauthorsPerPaper = 1.4), INCONSISTENT_RECORD, "averageCoauthorsPerPaper")
    bad(
      stats.copy(distinctCoauthorCount = 4L, weightedDegree = 4L),
      INCONSISTENT_RECORD,
      "distinctCoauthorCount"
    )
    bad(
      stats.copy(maximumCoauthorsOnOnePaper = 4L),
      INCONSISTENT_RECORD,
      "maximumCoauthorsOnOnePaper"
    )
    bad(stats.copy(weightedDegree = 1L), INCONSISTENT_RECORD, "weightedDegree")
    bad(stats.copy(maximumTeamWorkIds = Vector.empty), INVALID_VALUE, "maximumTeamWorkIds")
    bad(stats.copy(maximumTeamWorkIds = Vector(W, W2)), INCONSISTENT_RECORD, "maximumTeamWorkIds")
    bad(stats.copy(maximumTeamWorkIds = Vector(W2, W)), INCONSISTENT_RECORD, "maximumTeamWorkIds")
    bad(stats.copy(maximumTeamWorkCount = 3L), INCONSISTENT_RECORD, "maximumTeamWorkCount")
    bad(
      stats.copy(averageCoauthorsPerPaper = Double.NaN),
      INVALID_VALUE,
      "averageCoauthorsPerPaper"
    )
    bad(stats.copy(metricVersion = ""), INVALID_VALUE, "metricVersion")
  }

  test("ComponentSummaryRecord: count relations and the largest-component fraction") {
    bad(componentSummary.copy(singletons = 4L), INCONSISTENT_RECORD, "singletons")
    bad(componentSummary.copy(components = 6L, singletons = 2L), INCONSISTENT_RECORD, "components")
    bad(
      componentSummary.copy(largestComponentSize = 1L, largestComponentFraction = Some(0.2)),
      INCONSISTENT_RECORD,
      "largestComponentSize"
    )
    bad(componentSummary.copy(singletons = 0L), INCONSISTENT_RECORD, "singletons")
    bad(
      componentSummary.copy(largestComponentFraction = Some(0.5)),
      INCONSISTENT_RECORD,
      "largestComponentFraction"
    )
    bad(
      componentSummary.copy(largestComponentFraction = None),
      MISSING_FIELD,
      "largestComponentFraction"
    )
    bad(
      componentSummary.copy(researchers = 0L, largestComponentFraction = None),
      INCONSISTENT_RECORD,
      "researchers"
    )
    bad(
      componentSummary.copy(algorithm = minLabel.copy(converged = None)),
      MISSING_FIELD,
      "algorithm.converged"
    )
  }

  test("DistanceEstimateRecord: sources, pairs, distance bounds, recorded seed and sample size") {
    bad(distance.copy(componentSize = 1L), INVALID_VALUE, "componentSize")
    bad(distance.copy(sampledSources = 4L), INCONSISTENT_RECORD, "sampledSources")
    bad(distance.copy(exact = false), INCONSISTENT_RECORD, "exact")
    bad(distance.copy(reachedPairs = 7L), INCONSISTENT_RECORD, "reachedPairs")
    bad(distance.copy(reachedPairs = 0L), INVALID_VALUE, "reachedPairs")
    bad(distance.copy(averagePathLength = 0.5), INVALID_VALUE, "averagePathLength")
    bad(distance.copy(averagePathLength = 2.5), INCONSISTENT_RECORD, "averagePathLength")
    bad(distance.copy(effectiveDiameter = 3), INCONSISTENT_RECORD, "effectiveDiameter")
    bad(
      distance.copy(maxObservedDistance = 3, effectiveDiameter = 3),
      INCONSISTENT_RECORD,
      "maxObservedDistance"
    )
    bad(distance.copy(algorithm = distanceAlgorithm.copy(seed = None)), MISSING_FIELD, "algorithm")
    bad(
      distance.copy(
        sampledSources = 2L,
        exact = false,
        algorithm = distanceAlgorithm.copy(sampleSize = Some(1))
      ),
      INCONSISTENT_RECORD,
      "sampledSources"
    )
    bad(
      distance.copy(algorithm =
        distanceAlgorithm.copy(maxIterations = Some(1), iterationsRun = Some(1))
      ),
      INCONSISTENT_RECORD,
      "maxObservedDistance"
    )
    bad(distance.copy(componentId = CommunityA), MALFORMED_ID, "componentId")
  }

  test("TemporalChangeRecord: deltas equal to - from and are present exactly when computable") {
    bad(change.copy(deltaWeightedDegree = Some(2L)), INCONSISTENT_RECORD, "deltaWeightedDegree")
    bad(change.copy(deltaDistinctCoauthorCount = None), MISSING_FIELD, "deltaDistinctCoauthorCount")
    bad(
      change.copy(deltaAverageCoauthorsPerPaper = Some(0.4)),
      INCONSISTENT_RECORD,
      "deltaAverageCoauthorsPerPaper"
    )
    bad(
      change.copy(to = Some(featuresTo.copy(coreness = None))),
      INCONSISTENT_RECORD,
      "deltaCoreness"
    )
    bad(
      change.copy(to = Some(featuresTo.copy(communityId = None))),
      INCONSISTENT_RECORD,
      "communityContinued"
    )
    bad(change.copy(communityContinued = None), INCONSISTENT_RECORD, "communityContinued")
    bad(change.copy(from = None), INCONSISTENT_RECORD, "deltaDistinctCoauthorCount")
    bad(
      change.copy(from = None, to = None, deltaDistinctCoauthorCount = None),
      INCONSISTENT_RECORD,
      "from"
    )
    bad(change.copy(toWindow = W2005), INCONSISTENT_RECORD, "toWindow")
    bad(
      change.copy(from = Some(featuresFrom.copy(participationCoefficient = Some(1.5)))),
      INVALID_VALUE,
      "from.participationCoefficient"
    )
    bad(
      change.copy(from = Some(featuresFrom.copy(communityId = Some(ComponentA)))),
      MALFORMED_ID,
      "from.communityId"
    )
    bad(change.copy(changeVersion = ""), INVALID_VALUE, "changeVersion")
  }

  test("CommunityMatchRecord: shared bounded by sizes and the Jaccard index recomputed") {
    bad(communityMatch.copy(jaccard = 0.5), INCONSISTENT_RECORD, "jaccard")
    bad(communityMatch.copy(shared = 3L), INCONSISTENT_RECORD, "shared")
    bad(communityMatch.copy(shared = 0L, jaccard = 0.0), INVALID_VALUE, "shared")
    bad(communityMatch.copy(toWindow = W2005), INCONSISTENT_RECORD, "toWindow")
    bad(communityMatch.copy(fromCommunityId = ComponentA), MALFORMED_ID, "fromCommunityId")
    bad(communityMatch.copy(jaccard = Double.NaN), INVALID_VALUE, "jaccard")
  }

  test("WindowSummaryRecord: count relations, fraction and means") {
    bad(windowSummary.copy(edges = 4L), INCONSISTENT_RECORD, "edges")
    bad(windowSummary.copy(components = 4L), INCONSISTENT_RECORD, "components")
    bad(windowSummary.copy(singletons = 2L), INCONSISTENT_RECORD, "singletons")
    bad(windowSummary.copy(communities = 4L), INCONSISTENT_RECORD, "communities")
    bad(
      windowSummary.copy(researchersWithCrossCommunityCoauthor = 4L),
      INCONSISTENT_RECORD,
      "researchersWithCrossCommunityCoauthor"
    )
    bad(
      windowSummary.copy(largestComponentFraction = None),
      MISSING_FIELD,
      "largestComponentFraction"
    )
    bad(
      windowSummary.copy(largestComponentFraction = Some(1.5)),
      INVALID_VALUE,
      "largestComponentFraction"
    )
    bad(
      windowSummary.copy(meanParticipationCoefficient = Some(1.2)),
      INVALID_VALUE,
      "meanParticipationCoefficient"
    )
    bad(
      windowSummary.copy(meanDistinctCoauthorCount = Some(-1.0)),
      INVALID_VALUE,
      "meanDistinctCoauthorCount"
    )
    bad(windowSummary.copy(communityIterations = -1), INVALID_VALUE, "communityIterations")
    bad(windowSummary.copy(maxCoreness = Some(-1)), INVALID_VALUE, "maxCoreness")
  }

  // ---- manifest additions ------------------------------------------------------------------------

  test("SparkRunManifest: every invariant checked is listed and failures match the checks") {
    val checks = Vector(
      InvariantCheck("canonical-authorship", "TWO_POSITIONS_ONE_RESEARCHER", 1L),
      InvariantCheck("coauthor-graph", "SUPPORT_SIZE_EQUALS_WEIGHT", 0L)
    )
    val m = runManifest.copy(invariantsChecked = checks)
    valid(m)
    assertEquals(Contracts.read[SparkRunManifest](okAll(Contracts.write(m))), Right(m))
    bad(m.copy(invariantsChecked = checks :+ checks(1)), INVALID_VALUE, "invariantsChecked")
    bad(
      m.copy(invariantsChecked = checks.updated(0, checks(0).copy(violations = 2L))),
      INCONSISTENT_RECORD,
      "invariantFailures"
    )
    bad(m.copy(invariantFailures = Vector.empty), INCONSISTENT_RECORD, "invariantFailures")
    bad(
      m.copy(invariantsChecked = checks.updated(1, checks(1).copy(violations = -1L))),
      INVALID_VALUE,
      "invariantsChecked[1].violations"
    )
    // A manifest written before the field existed (no key) still reads, with no checks listed.
    val json = ujson.read(okAll(Contracts.write(runManifest)): String)
    json.obj.remove("invariantsChecked")
    assertEquals(Contracts.read[SparkRunManifest](ujson.write(json)), Right(runManifest))
  }

  test("LoadEntry: partition columns are distinct, non-blank, and optional on the wire") {
    val e = loadManifest.entries.head.copy(partitionColumns = Vector("window"))
    val m = loadManifest.copy(entries = loadManifest.entries.updated(0, e))
    valid(m)
    assertEquals(Contracts.read[LoadManifest](okAll(Contracts.write(m))), Right(m))
    bad(
      m.copy(entries = m.entries.updated(0, e.copy(partitionColumns = Vector("window", "window")))),
      INVALID_VALUE,
      "entries[0].partitionColumns"
    )
    bad(
      m.copy(entries = m.entries.updated(0, e.copy(partitionColumns = Vector(" ")))),
      INVALID_VALUE,
      "entries[0].partitionColumns[0]"
    )
    val json = ujson.read(okAll(Contracts.write(loadManifest)): String)
    json("entries").arr.foreach(_.obj.remove("partitionColumns"))
    assertEquals(Contracts.read[LoadManifest](ujson.write(json)), Right(loadManifest))
  }

  test("the load manifest accepts every new table schema version") {
    val m = loadManifest.copy(entries =
      loadManifest.entries :+ loadManifest.entries.last.copy(
        name = "edge-support",
        paths = Vector("out/edge-support/window=2015-2026"),
        schemaVersion = SchemaVersions.EdgeSupportRecord.current
      ) :+ loadManifest.entries.last.copy(
        name = "rejected-integrity",
        paths = Vector("out/rejected-integrity/window=2015-2026"),
        schemaVersion = SchemaVersions.DropRecord.current
      )
    )
    valid(m)
  }
}
