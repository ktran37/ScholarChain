package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Phase 6 analytics contracts (P6-WO-01): stable IDs, round trips, and validation failures of the
  * component, community, path, bridge, coreness, resolution-status, uncertainty, semantic-summary,
  * run-manifest and load-manifest records. Hash literals come from an independent Python
  * implementation of the `StableIds` formulas (see `AnalyticsFixtures`).
  */
class AnalyticsContractsSpec extends FunSuite with TestSupport {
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

  // ---- stable IDs ------------------------------------------------------------------------------

  test("component ID hashes window, policy and anchor (golden)") {
    assertEquals(ok(StableIds.componentId(Window, Policy, A)), ComponentA)
    assertNotEquals(ok(StableIds.componentId(TimeWindow(2015, 2025), Policy, A)), ComponentA)
    assertNotEquals(ok(StableIds.componentId(Window, "coauthor-v2", A)), ComponentA)
    assertNotEquals(ok(StableIds.componentId(Window, Policy, B)), ComponentA)
  }

  test("community ID hashes window, policy, algorithm and anchor (golden)") {
    assertEquals(ok(StableIds.communityId(Window, Policy, "label-propagation/1", A)), CommunityA)
    assertEquals(ok(StableIds.communityId(Window, Policy, "label-propagation/1", C)), CommunityC)
    assertNotEquals(
      ok(StableIds.communityId(Window, Policy, "label-propagation/2", A)),
      CommunityA
    )
    assertNotEquals(
      ok(StableIds.communityId(TimeWindow(2016, 2026), Policy, "label-propagation/1", A)),
      CommunityA,
      "community IDs of two windows never coincide"
    )
  }

  test("path evidence ID is an ordered query hash including the depth bound (golden)") {
    assertEquals(ok(StableIds.pathEvidenceId(A, C, Window, Policy, 4)), PathAC)
    assertEquals(ok(StableIds.pathEvidenceId(C, A, Window, Policy, 4)), PathCA)
    assertNotEquals(PathAC, PathCA)
    assertNotEquals(ok(StableIds.pathEvidenceId(A, C, Window, Policy, 5)), PathAC)
  }

  test("semantic summary ID hashes sorted distinct subjects, not the text (golden)") {
    assertEquals(
      ok(
        StableIds.semanticSummaryId(
          SummaryKind.RESEARCHER_PROFILE,
          "researcher-profile",
          1,
          Policy,
          Some(Window),
          Vector(B)
        )
      ),
      SummaryB
    )
    val topic = ok(
      StableIds.semanticSummaryId(
        SummaryKind.PAPER_OR_TOPIC,
        "paper",
        2,
        Policy,
        None,
        Vector(W, W2, W)
      )
    )
    assertEquals(topic, SummaryTopic)
    assertNotEquals(
      ok(
        StableIds.semanticSummaryId(
          SummaryKind.RESEARCHER_PROFILE,
          "researcher-profile",
          2,
          Policy,
          Some(Window),
          Vector(B)
        )
      ),
      SummaryB,
      "a template version change is a new ID"
    )
  }

  test("the fixture's coauthor edge and provisional identity IDs match the Python goldens") {
    assertEquals(ok(StableIds.coauthorEdgeId(C, B, Window, Policy)), EdgeBC)
    assertEquals(ok(StableIds.coauthorEdgeId(A, C, Window, Policy)), EdgeAC)
    assertEquals(ok(StableIds.identityId(M0)), ScidM0)
  }

  test("analytics ID builders return violations instead of throwing") {
    assertEquals(codeOf(StableIds.componentId(Window, Policy, M0)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.componentId(Window, " ", A)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.componentId(null, Policy, A)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.communityId(Window, Policy, "", A)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.pathEvidenceId(A, A, Window, Policy, 4)), INVALID_PAIR_ORDER)
    assertEquals(codeOf(StableIds.pathEvidenceId(A, C, Window, Policy, 0)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.pathEvidenceId(A, W, Window, Policy, 4)), MALFORMED_ID)
    assertEquals(
      codeOf(
        StableIds.semanticSummaryId(SummaryKind.COMMUNITY, "c", 1, Policy, None, Vector.empty)
      ),
      MALFORMED_ID
    )
    assertEquals(
      codeOf(
        StableIds.semanticSummaryId(SummaryKind.COMMUNITY, "c", 0, Policy, None, Vector("x"))
      ),
      MALFORMED_ID
    )
  }

  test("the analytics namespaces are reserved: their IDs are not work or researcher IDs") {
    Seq(ComponentA, CommunityA, PathAC, SummaryB).foreach { id =>
      assert(!IdFormat.isWorkId(id), id)
      assert(!IdFormat.isResearcherId(id), id)
      assert(!IdFormat.isAnyNodeId(id), id)
      assert(IdFormat.isNamespacedId(id), id)
    }
    Seq("comp-v1:abc", "comm-v1:x", "path-v1:1", "sum-v1:short").foreach { id =>
      assert(!IdFormat.isWorkId(id), id)
      assert(!IdFormat.isNamespacedId(id), id)
    }
    assert(IdFormat.isComponentId(ComponentA) && !IdFormat.isComponentId(CommunityA))
    assert(IdFormat.isCommunityId(CommunityA) && !IdFormat.isCommunityId(ComponentA))
    assert(IdFormat.isPathEvidenceId(PathAC) && !IdFormat.isPathEvidenceId(SummaryB))
    assert(IdFormat.isSemanticSummaryId(SummaryB) && !IdFormat.isSemanticSummaryId(PathAC))
  }

  // ---- schema versions ---------------------------------------------------------------------------

  test("SchemaVersions.all is unchanged by Phase 6, so Hadoop producer versions and run IDs hold") {
    assertEquals(
      SchemaVersions.all.map(_.current),
      Vector(
        "work-v1",
        "author-mention-v1",
        "researcher-v1",
        "authorship-v1",
        "publication-team-v1",
        "coauthor-pair-candidate-v2",
        "coauthor-edge-v1",
        "researcher-metrics-v1",
        "venue-v1",
        "institution-v1",
        "topic-v1",
        "match-candidate-v1",
        "work-topic-link-v1",
        "author-enrichment-v1",
        "match-decision-v1",
        "graph-node-v1",
        "graph-edge-v1",
        "evidence-v1",
        "evidence-bundle-v1",
        "query-plan-v1",
        "answer-claim-v1",
        "answer-response-v1",
        "config-v1"
      )
    )
  }

  test("analytics schema versions are new, unique, shaped name-vN, and in allKnown") {
    val analytics = SchemaVersions.analytics ++ SchemaVersions.configDocuments
    assert(analytics.forall(s => !SchemaVersions.all.contains(s)))
    assert(analytics.forall(s => !SchemaVersions.resolution.contains(s)))
    val currents = SchemaVersions.allKnown.map(_.current)
    assertEquals(currents.distinct.size, currents.size)
    analytics.foreach { sv =>
      assert(sv.current.matches("[a-z][a-z0-9-]*-v[0-9]+"), sv.current)
      assert(sv.supports(sv.current))
      assert(SchemaVersions.allKnown.contains(sv))
    }
    assertEquals(SchemaVersions.analytics.size, 22)
  }

  // ---- enums -------------------------------------------------------------------------------------

  private def frozen[E](name: String, values: Seq[E], expected: Seq[String])(using
      ScholarPickler.ReadWriter[E]
  ): Unit =
    test(s"enum $name: wire values are frozen and round-trip") {
      assertEquals(values.map(e => ujson.read(ScholarPickler.write(e)).str), expected)
      values.foreach(e => assertEquals(ScholarPickler.read[E](ScholarPickler.write(e)), e))
      assert(Contracts.parse[E]("\"unknown\"").isLeft)
    }

  frozen(
    "ResearcherResolutionStatus",
    ResearcherResolutionStatus.values.toSeq,
    Seq("LINKED", "UNLINKED", "UNRESOLVED", "CONFLICT")
  )
  frozen(
    "PathStatus",
    PathStatus.values.toSeq,
    Seq("FOUND", "NO_PATH", "BEYOND_DEPTH_BOUND", "ENDPOINT_NOT_IN_GRAPH")
  )
  frozen(
    "SummaryKind",
    SummaryKind.values.toSeq,
    Seq("RESEARCHER_PROFILE", "COMMUNITY", "COLLABORATION_PATH", "PAPER_OR_TOPIC")
  )
  frozen(
    "FactValueType",
    FactValueType.values.toSeq,
    Seq("TEXT", "INTEGER", "DECIMAL", "YEAR", "WINDOW", "IDENTIFIER")
  )
  frozen("LoadTarget", LoadTarget.values.toSeq, Seq("NEPTUNE", "DYNAMODB", "S3_VECTORS", "S3"))
  frozen("OutputFormat", OutputFormat.values.toSeq, Seq("PARQUET", "JSON_LINES", "CSV"))
  frozen("DriverActionKind", DriverActionKind.values.toSeq, Seq("COUNT", "TAKE"))

  test("resolution status from the canonical link status") {
    import ResearcherResolutionStatus.*
    assertEquals(fromLinkStatus(Some(LinkStatus.LINKED)), LINKED)
    assertEquals(fromLinkStatus(Some(LinkStatus.SINGLETON)), UNLINKED)
    assertEquals(fromLinkStatus(Some(LinkStatus.UNRESOLVED)), UNRESOLVED)
    assertEquals(fromLinkStatus(Some(LinkStatus.CONFLICTED)), CONFLICT)
    assertEquals(fromLinkStatus(None), UNLINKED)
    assertEquals(
      ResearcherResolutionStatus.values.filter(_.isUncertain).toSet,
      Set(UNLINKED, UNRESOLVED, CONFLICT)
    )
  }

  // ---- round trips -------------------------------------------------------------------------------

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

  roundTrips("ResearcherResolution (LINKED)", linked, SchemaVersions.ResearcherResolution)
  roundTrips("ResearcherResolution (UNRESOLVED)", unresolved, SchemaVersions.ResearcherResolution)
  roundTrips(
    "ResearcherResolution (UNLINKED, no link)",
    unresolved.copy(status = ResearcherResolutionStatus.UNLINKED, decisionIds = Vector.empty),
    SchemaVersions.ResearcherResolution
  )
  roundTrips("ComponentMembership", componentMembership, SchemaVersions.ComponentMembership)
  roundTrips("ComponentRecord", component, SchemaVersions.ComponentRecord)
  roundTrips(
    "ComponentRecord (singleton)",
    component.copy(
      componentId = ok(StableIds.componentId(Window, Policy, C)),
      anchorResearcherId = C,
      componentSize = 1L,
      edgeCount = 0L
    ),
    SchemaVersions.ComponentRecord
  )
  roundTrips("CommunityMembership", communityMembership, SchemaVersions.CommunityMembership)
  roundTrips("CommunityRecord", community, SchemaVersions.CommunityRecord)
  roundTrips(
    "CommunityRecord (label propagation did not converge)",
    community.copy(algorithm =
      labelPropagation.copy(iterationsRun = Some(10), converged = Some(false))
    ),
    SchemaVersions.CommunityRecord
  )
  roundTrips("CrossCommunityEdge", crossEdge, SchemaVersions.CrossCommunityEdge)
  roundTrips("PathEvidence (FOUND, two hops)", path, SchemaVersions.PathEvidence)
  roundTrips(
    "PathEvidence (NO_PATH)",
    path.copy(status = PathStatus.NO_PATH, distance = None, hops = Vector.empty),
    SchemaVersions.PathEvidence
  )
  roundTrips("BridgeRecord", bridge, SchemaVersions.BridgeRecord)
  roundTrips(
    "BridgeRecord (isolated researcher, no betweenness)",
    bridge.copy(
      degree = 0L,
      crossCommunityDegree = 0L,
      otherCommunitiesTouched = 0L,
      participationCoefficient = None,
      sampledBetweenness = None,
      betweennessAlgorithm = None
    ),
    SchemaVersions.BridgeRecord
  )
  roundTrips("CorenessRecord", coreness, SchemaVersions.CorenessRecord)
  roundTrips("ResearcherUncertainty", uncertainty, SchemaVersions.ResearcherUncertainty)
  roundTrips(
    "ResearcherUncertainty (no coauthors: shares undefined)",
    uncertainty.copy(
      distinctCoauthorCount = 0L,
      weightedDegree = 0L,
      unresolvedCoauthorCount = 0L,
      unresolvedEdgeWeight = 0L,
      uncertainCoauthorShare = None,
      uncertainWeightShare = None
    ),
    SchemaVersions.ResearcherUncertainty
  )
  roundTrips("SemanticSummary", summary, SchemaVersions.SemanticSummary)
  roundTrips("SparkRunManifest", runManifest, SchemaVersions.SparkRunManifest)
  roundTrips("LoadManifest", loadManifest, SchemaVersions.LoadManifest)

  // ---- ResearcherResolution ----------------------------------------------------------------------

  test("ResearcherResolution: a non-LINKED node is the provisional singleton of one mention") {
    bad(unresolved.copy(researcherId = A), INCONSISTENT_RECORD, "researcherId")
    bad(unresolved.copy(mentionIds = Vector(M1, M0).sorted), INCONSISTENT_RECORD, "mentionIds")
    bad(
      unresolved.copy(status = ResearcherResolutionStatus.CONFLICT, decisionIds = Vector.empty),
      INCONSISTENT_RECORD,
      "decisionIds"
    )
    bad(linked.copy(canonicalLinkIds = Vector.empty), INCONSISTENT_RECORD, "canonicalLinkIds")
    bad(linked.copy(mentionIds = Vector.empty), INVALID_VALUE, "mentionIds")
    // M1 (am-v1:67b...) sorts before M0 (am-v1:e39...), so (M0, M1) is not ascending.
    bad(linked.copy(mentionIds = Vector(M0, M1)), INCONSISTENT_RECORD, "mentionIds")
    bad(linked.copy(mentionIds = Vector(W)), MALFORMED_ID, "mentionIds[0]")
    bad(linked.copy(researcherId = M0), MALFORMED_ID, "researcherId")
    bad(linked.copy(canonicalLinkIds = Vector(DecisionId)), MALFORMED_ID, "canonicalLinkIds[0]")
    bad(linked.copy(resolutionPolicyVersion = " "), INVALID_VALUE, "resolutionPolicyVersion")
    bad(
      linked.copy(provenance = linked.provenance.copy(schemaVersion = "researcher-v1")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("ResearcherResolution: an unknown status string is UNKNOWN_ENUM_VALUE on read") {
    val json = okAll(Contracts.write(linked)).replace("\"LINKED\"", "\"MERGED\"")
    assert(codesOf(Contracts.read[ResearcherResolution](json)).contains(UNKNOWN_ENUM_VALUE))
  }

  // ---- components and communities ----------------------------------------------------------------

  test("ComponentMembership and CommunityMembership reject bad IDs and sizes") {
    bad(componentMembership.copy(componentId = "cc-1"), MALFORMED_ID, "componentId")
    bad(componentMembership.copy(componentId = CommunityA), MALFORMED_ID, "componentId")
    bad(componentMembership.copy(componentSize = 0L), INVALID_VALUE, "componentSize")
    bad(componentMembership.copy(researcherId = M0), MALFORMED_ID, "researcherId")
    bad(componentMembership.copy(policyVersion = ""), INVALID_VALUE, "policyVersion")
    bad(communityMembership.copy(communityId = ComponentA), MALFORMED_ID, "communityId")
    bad(communityMembership.copy(communitySize = -1L), INVALID_VALUE, "communitySize")
  }

  test("ComponentRecord: recomputed ID, spanning-tree edge bounds, and convergence") {
    bad(component.copy(anchorResearcherId = B), MALFORMED_ID, "componentId")
    bad(component.copy(window = TimeWindow(2016, 2026)), MALFORMED_ID, "componentId")
    bad(component.copy(edgeCount = 1L), INCONSISTENT_RECORD, "edgeCount")
    bad(component.copy(edgeCount = 4L), INCONSISTENT_RECORD, "edgeCount")
    bad(component.copy(componentSize = 0L), INVALID_VALUE, "componentSize")
    bad(
      component.copy(algorithm = minLabel.copy(iterationsRun = Some(20), converged = Some(false))),
      INCONSISTENT_RECORD,
      "algorithm.converged"
    )
    bad(
      component.copy(algorithm = minLabel.copy(converged = None)),
      INCONSISTENT_RECORD,
      "algorithm"
    )
  }

  test("AlgorithmParameters: names, bounds, and convergence bookkeeping") {
    val v = AlgorithmParameters.validator
    has(v.validate(labelPropagation.copy(name = "label propagation")), INVALID_VALUE, "name")
    has(v.validate(labelPropagation.copy(maxIterations = Some(0))), INVALID_VALUE, "maxIterations")
    has(
      v.validate(labelPropagation.copy(iterationsRun = Some(11))),
      INCONSISTENT_RECORD,
      "iterationsRun"
    )
    has(
      v.validate(labelPropagation.copy(converged = Some(false))),
      INCONSISTENT_RECORD,
      "converged"
    )
    has(
      v.validate(AlgorithmParameters("x", converged = Some(true))),
      INCONSISTENT_RECORD,
      "converged"
    )
    has(
      v.validate(AlgorithmParameters("x", iterationsRun = Some(1))),
      INCONSISTENT_RECORD,
      "maxIterations"
    )
    has(v.validate(sampledBrandes.copy(sampleSize = Some(0))), INVALID_VALUE, "sampleSize")
    has(v.validate(sampledBrandes.copy(seed = Some(Long.MaxValue))), INVALID_VALUE, "seed")
    assertEquals(v.validate(AlgorithmParameters("approxBetweenness")), Vector.empty)
  }

  test("CommunityRecord: recomputed ID including the algorithm, edge bound, convergence recorded") {
    bad(
      community.copy(algorithm = labelPropagation.copy(name = "label-propagation/2")),
      MALFORMED_ID,
      "communityId"
    )
    bad(community.copy(anchorResearcherId = B), MALFORMED_ID, "communityId")
    bad(community.copy(internalEdgeCount = 2L), INCONSISTENT_RECORD, "internalEdgeCount")
    bad(community.copy(crossCommunityEdgeCount = -1L), INVALID_VALUE, "crossCommunityEdgeCount")
    bad(
      community.copy(algorithm = labelPropagation.copy(converged = None)),
      MISSING_FIELD,
      "algorithm.converged"
    )
  }

  test("CrossCommunityEdge: pair order, recomputed edge ID, two different communities") {
    bad(crossEdge.copy(researcherA = C, researcherB = B), INVALID_PAIR_ORDER, "researcherA")
    bad(crossEdge.copy(edgeId = EdgeAC), MALFORMED_ID, "edgeId")
    bad(crossEdge.copy(policyVersion = "coauthor-v2"), MALFORMED_ID, "edgeId")
    bad(crossEdge.copy(communityB = CommunityA), INCONSISTENT_RECORD, "communityB")
    bad(crossEdge.copy(communityA = ComponentA), MALFORMED_ID, "communityA")
    bad(crossEdge.copy(jointPublicationCount = 0L), INVALID_VALUE, "jointPublicationCount")
  }

  // ---- path evidence -----------------------------------------------------------------------------

  test("PathEvidence: hops chain from source to target and carry their edge evidence") {
    bad(path.copy(pathId = PathCA), MALFORMED_ID, "pathId")
    bad(path.copy(depthBound = 1), MALFORMED_ID, "pathId")
    bad(
      path.copy(
        pathId = ok(StableIds.pathEvidenceId(A, C, Window, Policy, 1)),
        depthBound = 1
      ),
      INCONSISTENT_RECORD,
      "hops"
    )
    bad(path.copy(hops = Vector(hopBC, hopAB)), INCONSISTENT_RECORD, "hops[0].fromResearcherId")
    bad(path.copy(hops = Vector(hopAB)), INCONSISTENT_RECORD, "hops[0].toResearcherId")
    bad(path.copy(distance = Some(3)), INCONSISTENT_RECORD, "distance")
    bad(path.copy(distance = None), INCONSISTENT_RECORD, "distance")
    bad(path.copy(hops = Vector.empty, distance = Some(0)), INCONSISTENT_RECORD, "hops")
    bad(
      path.copy(hops = Vector(hopAB, hopBC.copy(edgeId = EdgeAC))),
      MALFORMED_ID,
      "hops[1].edgeId"
    )
    bad(
      path.copy(hops = Vector(hopAB, hopBC.copy(supportingWorkIds = Vector(W, W2)))),
      INCONSISTENT_RECORD,
      "hops[1].supportingWorkIds"
    )
    bad(
      path.copy(hops = Vector(hopAB, hopBC.copy(jointPublicationCount = 1L))),
      INCONSISTENT_RECORD,
      "hops[1].supportingWorkIds"
    )
    bad(
      path.copy(hops = Vector(hopAB, hopBC.copy(firstCollaborationYear = 2010))),
      INCONSISTENT_RECORD,
      "hops[1].firstCollaborationYear"
    )
    bad(
      path.copy(hops = Vector(hopAB, hopBC.copy(firstCollaborationYear = 2025))),
      INVALID_TIME_WINDOW,
      "hops[1].firstCollaborationYear"
    )
    bad(
      path.copy(hops = Vector(hopAB, hopAB.copy(fromResearcherId = B, toResearcherId = B))),
      INVALID_PAIR_ORDER,
      "hops[1].toResearcherId"
    )
  }

  test("PathEvidence: a path that revisits a researcher is not a shortest path") {
    val hopBA = PathHop(EdgeAB, B, A, 1L, Vector(W), 2024, 2024)
    val hopAC = PathHop(EdgeAC, A, C, 1L, Vector(W), 2024, 2024)
    bad(
      path.copy(hops = Vector(hopAB, hopBA, hopAC), distance = Some(3)),
      INCONSISTENT_RECORD,
      "hops"
    )
  }

  test("PathEvidence: statuses other than FOUND carry no hops and no distance; no self query") {
    PathStatus.values.filter(_ != PathStatus.FOUND).foreach { s =>
      bad(path.copy(status = s), INCONSISTENT_RECORD, "hops")
      bad(path.copy(status = s, hops = Vector.empty), INCONSISTENT_RECORD, "distance")
    }
    bad(path.copy(targetResearcherId = A), INVALID_PAIR_ORDER, "targetResearcherId")
    bad(path.copy(depthBound = 0), INVALID_VALUE, "depthBound")
  }

  // ---- bridge and coreness -----------------------------------------------------------------------

  test("BridgeRecord: degree relations and the participation-coefficient bound") {
    bad(bridge.copy(crossCommunityDegree = 3L), INCONSISTENT_RECORD, "crossCommunityDegree")
    bad(bridge.copy(otherCommunitiesTouched = 2L), INCONSISTENT_RECORD, "otherCommunitiesTouched")
    bad(
      bridge.copy(crossCommunityDegree = 0L, participationCoefficient = Some(0.0)),
      INCONSISTENT_RECORD,
      "otherCommunitiesTouched"
    )
    bad(bridge.copy(participationCoefficient = Some(0.6)), INCONSISTENT_RECORD, "participation")
    bad(bridge.copy(participationCoefficient = Some(1.5)), INVALID_VALUE, "participation")
    bad(bridge.copy(participationCoefficient = Some(Double.NaN)), INVALID_VALUE, "participation")
    bad(bridge.copy(participationCoefficient = None), MISSING_FIELD, "participationCoefficient")
    bad(
      bridge.copy(
        degree = 0L,
        crossCommunityDegree = 0L,
        otherCommunitiesTouched = 0L,
        participationCoefficient = Some(0.0)
      ),
      INCONSISTENT_RECORD,
      "participationCoefficient"
    )
    // All coauthors in the researcher's own community: one community, so the coefficient is 0.
    valid(
      bridge.copy(
        crossCommunityDegree = 0L,
        otherCommunitiesTouched = 0L,
        participationCoefficient = Some(0.0)
      )
    )
    bad(
      bridge.copy(
        crossCommunityDegree = 0L,
        otherCommunitiesTouched = 0L,
        participationCoefficient = Some(0.1)
      ),
      INCONSISTENT_RECORD,
      "participationCoefficient"
    )
    bad(bridge.copy(communityId = ComponentA), MALFORMED_ID, "communityId")
    bad(bridge.copy(measureVersion = ""), INVALID_VALUE, "measureVersion")
  }

  test("BridgeRecord: a sampled betweenness needs its algorithm, seed and sample size") {
    bad(bridge.copy(betweennessAlgorithm = None), INCONSISTENT_RECORD, "sampledBetweenness")
    bad(bridge.copy(sampledBetweenness = None), INCONSISTENT_RECORD, "betweennessAlgorithm")
    bad(
      bridge.copy(betweennessAlgorithm = Some(sampledBrandes.copy(seed = None))),
      MISSING_FIELD,
      "betweennessAlgorithm"
    )
    bad(bridge.copy(sampledBetweenness = Some(-0.5)), INVALID_VALUE, "sampledBetweenness")
  }

  test("CorenessRecord: within [0, degree] and the peeling converged") {
    bad(coreness.copy(coreness = 3), INCONSISTENT_RECORD, "coreness")
    bad(coreness.copy(coreness = -1), INVALID_VALUE, "coreness")
    bad(
      coreness.copy(algorithm = peeling.copy(iterationsRun = Some(50), converged = Some(false))),
      INCONSISTENT_RECORD,
      "algorithm.converged"
    )
    valid(coreness.copy(coreness = 0, degree = 0L))
  }

  // ---- uncertainty -------------------------------------------------------------------------------

  test("ResearcherUncertainty: counts bounded by C_r and W_r, shares equal their ratios") {
    bad(
      uncertainty.copy(uncertainCoauthorShare = Some(0.4)),
      INCONSISTENT_RECORD,
      "uncertainCoauthorShare"
    )
    bad(uncertainty.copy(uncertainWeightShare = None), MISSING_FIELD, "uncertainWeightShare")
    bad(uncertainty.copy(uncertainWeightShare = Some(1.2)), INVALID_VALUE, "uncertainWeightShare")
    bad(
      uncertainty.copy(conflictCoauthorCount = 2L, conflictEdgeWeight = 2L),
      INCONSISTENT_RECORD,
      "distinctCoauthorCount"
    )
    bad(uncertainty.copy(unresolvedEdgeWeight = 0L), INCONSISTENT_RECORD, "unresolvedEdgeWeight")
    bad(uncertainty.copy(unlinkedEdgeWeight = 1L), INCONSISTENT_RECORD, "unlinkedEdgeWeight")
    bad(uncertainty.copy(weightedDegree = 1L), INCONSISTENT_RECORD, "weightedDegree")
    bad(uncertainty.copy(unlinkedCoauthorCount = -1L), INVALID_VALUE, "unlinkedCoauthorCount")
    bad(
      uncertainty.copy(
        distinctCoauthorCount = 0L,
        weightedDegree = 0L,
        unresolvedCoauthorCount = 0L,
        unresolvedEdgeWeight = 0L,
        uncertainWeightShare = None
      ),
      INCONSISTENT_RECORD,
      "uncertainCoauthorShare"
    )
    bad(uncertainty.copy(metricVersion = ""), INVALID_VALUE, "metricVersion")
  }

  test("ResearcherUncertainty: a null status is MISSING_FIELD on write") {
    assert(
      codesOf(Contracts.write(uncertainty.copy(researcherStatus = null))).contains(MISSING_FIELD)
    )
  }

  // ---- semantic summaries ------------------------------------------------------------------------

  test("SemanticSummary: subjects, window, template and ID rules") {
    bad(summary.copy(templateVersion = 2), MALFORMED_ID, "summaryId")
    bad(summary.copy(subjectIds = Vector(A, B)), INCONSISTENT_RECORD, "subjectIds")
    bad(summary.copy(subjectIds = Vector(CommunityA)), MALFORMED_ID, "subjectIds[0]")
    bad(summary.copy(window = None), MISSING_FIELD, "window")
    bad(summary.copy(templateId = "Researcher Profile"), INVALID_VALUE, "templateId")
    bad(summary.copy(templateVersion = 0), INVALID_VALUE, "templateVersion")
    bad(summary.copy(sourceEvidenceIds = Vector.empty), INVALID_VALUE, "sourceEvidenceIds")
    bad(
      summary.copy(sourceEvidenceIds = Vector(EdgeBC, EdgeAB)),
      INCONSISTENT_RECORD,
      "sourceEvidenceIds"
    )
    bad(summary.copy(sourceEvidenceIds = Vector("not an id")), MALFORMED_ID, "sourceEvidenceIds[0]")
  }

  test("SemanticSummary: every stated value parses as its type and appears in the text") {
    def withFact(i: Int, f: SummaryFact) = summary.copy(facts = summary.facts.updated(i, f))
    bad(withFact(0, summary.facts(0).copy(value = "2.0")), INVALID_VALUE, "facts[0].value")
    bad(withFact(0, summary.facts(0).copy(value = "7")), INCONSISTENT_RECORD, "facts[0].value")
    bad(withFact(3, summary.facts(3).copy(value = "2026-2015")), INVALID_VALUE, "facts[3].value")
    bad(withFact(1, summary.facts(1).copy(value = C)), INVALID_VALUE, "facts[1].value")
    bad(withFact(1, summary.facts(1).copy(key = "Researcher")), INVALID_VALUE, "facts[1].key")
    bad(withFact(1, summary.facts(1).copy(origin = " ")), INVALID_VALUE, "facts[1].origin")
    bad(summary.copy(facts = summary.facts.reverse), INCONSISTENT_RECORD, "facts")
    bad(summary.copy(facts = Vector.empty), INVALID_VALUE, "facts")
    val decimal = SummaryFact("share", FactValueType.DECIMAL, "Infinity", "x")
    assert(
      SemanticSummary.validator
        .validate(summary.copy(facts = Vector(decimal)))
        .exists(_.path == "facts[0].value")
    )
  }

  test("SemanticSummary: a stated value must be a whole token of the text, not a fragment") {
    assert(SemanticSummary.statedIn("in 2015-2026.", "2015-2026"))
    assert(SemanticSummary.statedIn("2 coauthors", "2"))
    assert(SemanticSummary.statedIn("ratio 0.5", "0.5"))
    assert(!SemanticSummary.statedIn("in 2020", "20"))
    assert(!SemanticSummary.statedIn("id 0097", "7"))
    assert(SemanticSummary.statedIn("id 0097 and 7", "7"))
    assert(!SemanticSummary.statedIn("Ada", "Ad"))
  }

  test("SemanticSummary: the text hash must match and the text is bounded") {
    bad(
      summary.copy(renderedText = SummaryText + " More."),
      INCONSISTENT_RECORD,
      "provenance.textHash"
    )
    bad(
      summary.copy(provenance = summary.provenance.copy(textHash = None)),
      MISSING_PROVENANCE,
      "provenance.textHash"
    )
    val long = "x" * (SemanticSummary.MaxRenderedTextLength + 1)
    bad(
      summary.copy(
        renderedText = long,
        provenance = summary.provenance.copy(textHash = Some(Hashing.textHash(long)))
      ),
      INVALID_VALUE,
      "renderedText"
    )
  }

  test("SemanticSummary: there is no LLM field; a model field on the wire is rejected") {
    val json = okAll(Contracts.write(summary))
    val withModel = json.replaceFirst("\\{", "{\"modelVersion\":\"some-model\",")
    assert(codesOf(Contracts.read[SemanticSummary](withModel)).contains(MALFORMED_JSON))
    val fields = ujson.read(json).obj.keySet
    assert(!fields.exists(_.toLowerCase.contains("model")), fields)
    assert(!fields.exists(_.toLowerCase.contains("prompt")), fields)
  }

  test("SemanticSummary: a paper-or-topic summary may have several subjects and no window") {
    val text = "Two papers: 2020 and 2024."
    val topic = SemanticSummary(
      summaryId = SummaryTopic,
      kind = SummaryKind.PAPER_OR_TOPIC,
      templateId = "paper",
      templateVersion = 2,
      policyVersion = Policy,
      window = None,
      subjectIds = Vector(W2, W),
      facts = Vector(
        SummaryFact("firstYear", FactValueType.YEAR, "2020", "WorkRecord.year"),
        SummaryFact("secondYear", FactValueType.YEAR, "2024", "WorkRecord.year")
      ),
      sourceEvidenceIds = Vector(W2, W),
      renderedText = text,
      provenance = derivedProv(SchemaVersions.SemanticSummary, "s/2", Some(Hashing.textHash(text)))
    )
    valid(topic)
    assertEquals(Contracts.read[SemanticSummary](okAll(Contracts.write(topic))), Right(topic))
  }

  // ---- manifests ---------------------------------------------------------------------------------

  test("ContentHash: one definition over relative names and file hashes (golden)") {
    val files = Vector(
      "window=2015-2026/part-00001.parquet" -> HashB,
      "window=2015-2026/part-00000.parquet" -> HashA
    )
    val golden = "sha256:2b51c01076357ce1c3cc08fa129bfb18bf052ae24dbc82f9a08943dd22b39743"
    assertEquals(ok(ContentHash.ofFiles(files)), golden)
    assertEquals(ok(ContentHash.ofFiles(files.reverse)), golden, "order does not matter")
    assertEquals(codeOf(ContentHash.ofFiles(Vector.empty)), INVALID_VALUE)
    assertEquals(codeOf(ContentHash.ofFiles(Vector("a" -> "sha256:abc"))), MALFORMED_ID)
    assertEquals(codeOf(ContentHash.ofFiles(Vector("/abs" -> HashA))), INVALID_VALUE)
    assertEquals(codeOf(ContentHash.ofFiles(Vector("a" -> HashA, "a" -> HashB))), INVALID_VALUE)
  }

  test("SparkRunManifest: inputs, hashes, windows, seeds and run ID") {
    val m = runManifest
    bad(m.copy(inputs = Vector.empty), INVALID_VALUE, "inputs")
    bad(m.copy(inputs = m.inputs :+ m.inputs.head), INVALID_VALUE, "inputs")
    bad(
      m.copy(inputs = Vector(m.inputs.head.copy(contentHash = "abc"))),
      MALFORMED_ID,
      "inputs[0].contentHash"
    )
    bad(
      m.copy(inputs = Vector(m.inputs.head.copy(runId = Some("run-1")))),
      MALFORMED_ID,
      "inputs[0].runId"
    )
    bad(m.copy(configHash = "da1a0d53cde247b6e0af440408c8d9ed"), MALFORMED_ID, "configHash")
    bad(m.copy(windows = Vector.empty), INVALID_VALUE, "windows")
    bad(m.copy(windows = Vector(Window, Window)), INVALID_VALUE, "windows")
    bad(m.copy(seeds = Map("x" -> Long.MinValue)), INVALID_VALUE, "seeds.x")
    bad(m.copy(runId = ResolverRun), INCONSISTENT_RECORD, "runId")
    bad(m.copy(graphPolicyVersion = ""), INVALID_VALUE, "graphPolicyVersion")
    bad(m.copy(jobName = "spark analytics"), INVALID_VALUE, "jobName")
  }

  test("SparkRunManifest: outputs, jobs, algorithms, failures and driver actions") {
    val m = runManifest
    val out = m.outputs.head
    bad(
      m.copy(outputs = Vector(out.copy(schemaVersion = "coauthor-edge-v9"))),
      UNSUPPORTED_SCHEMA_VERSION,
      "outputs[0].schemaVersion"
    )
    bad(
      m.copy(outputs = Vector(out.copy(window = Some(TimeWindow(2000, 2005))))),
      INCONSISTENT_RECORD,
      "outputs[0].window"
    )
    bad(m.copy(outputs = Vector(out, out)), INVALID_VALUE, "outputs")
    bad(
      m.copy(outputs = Vector(out.copy(recordCount = -1L))),
      INVALID_VALUE,
      "outputs[0].recordCount"
    )
    bad(m.copy(jobs = Vector.empty), INVALID_VALUE, "jobs")
    bad(
      m.copy(jobs = Vector(m.jobs.head.copy(droppedByReason = Map("X" -> 371L)))),
      INCONSISTENT_RECORD,
      "jobs[0].droppedByReason"
    )
    bad(
      m.copy(jobs = Vector(m.jobs.head.copy(outputRecords = -1L))),
      INVALID_VALUE,
      "jobs[0].outputRecords"
    )
    bad(
      m.copy(algorithms =
        Vector(AlgorithmRun("communities", TimeWindow(2000, 2005), labelPropagation))
      ),
      INCONSISTENT_RECORD,
      "algorithms[0].window"
    )
    bad(
      m.copy(invariantFailures = Vector(InvariantFailure("j", "i", 0L))),
      INVALID_VALUE,
      "invariantFailures[0].count"
    )
    bad(
      m.copy(invariantFailures =
        Vector(
          InvariantFailure("j", "i", 100L, Vector.fill(InvariantFailure.MaxSampleKeys + 1)("k"))
        )
      ),
      EVIDENCE_LIMIT_EXCEEDED,
      "invariantFailures[0].sampleKeys"
    )
    bad(
      m.copy(driverActions = Vector(DriverAction("j", DriverActionKind.COUNT, 2L, "p"))),
      INCONSISTENT_RECORD,
      "driverActions[0].maxRows"
    )
    bad(
      m.copy(driverActions = Vector(DriverAction("j", DriverActionKind.TAKE, 1001L, "p"))),
      INCONSISTENT_RECORD,
      "driverActions[0].maxRows"
    )
    bad(m.copy(driverRowLimit = 0L), INVALID_VALUE, "driverRowLimit")
    bad(m.copy(knownLimitations = Vector.empty), INVALID_VALUE, "knownLimitations")
  }

  test("SparkRunManifest: the four disclosures are required and checked") {
    val d = disclosures
    def withD(x: RunDisclosures) = runManifest.copy(disclosures = x)
    bad(
      withD(d.copy(thresholdSensitivity = " ")),
      INVALID_VALUE,
      "disclosures.thresholdSensitivity"
    )
    bad(withD(d.copy(inheritedUncertainty = "")), INVALID_VALUE, "disclosures.inheritedUncertainty")
    bad(
      withD(d.copy(resolutionRates = Vector(rates.head))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates"
    )
    bad(
      withD(d.copy(resolutionRates = rates :+ rates.head)),
      INVALID_VALUE,
      "disclosures.resolutionRates"
    )
    bad(
      withD(d.copy(resolutionRates = Vector(rates.head.copy(unresolvedRate = 0.5), rates(1)))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates[0].unresolvedRate"
    )
    bad(
      withD(d.copy(resolutionRates = Vector(rates.head.copy(denominator = 100L), rates(1)))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates[0].denominator"
    )
    // Denominator 0 with non-zero counts (and no noDecisions marker) is not a "no decisions" row.
    bad(
      withD(d.copy(resolutionRates = Vector(rates.head.copy(denominator = 0L), rates(1)))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates[0].denominator"
    )
    bad(
      withD(d.copy(resolutionRates = Vector(rates.head.copy(denominator = -1L), rates(1)))),
      INVALID_VALUE,
      "disclosures.resolutionRates[0].denominator"
    )
    bad(withD(d.copy(metricSupport = Vector.empty)), INVALID_VALUE, "disclosures.metricSupport")
    bad(
      withD(d.copy(metricSupport = Vector(d.metricSupport.head.copy(supportingPartition = "")))),
      INVALID_VALUE,
      "disclosures.metricSupport[0].supportingPartition"
    )
  }

  // ---- repair R1 (finding F3, case 9d): a task with no decisions is disclosed with denominator 0 --

  private val noWorkDecisions = ResolutionRate(
    ResolutionTask.WORK,
    "resolver-run",
    0L,
    0L,
    0L,
    0.0,
    0.0,
    "resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json counters.WORK",
    noDecisions = true
  )

  test("ResolutionRate: a task with no decisions round-trips as denominator 0 with noDecisions") {
    val m = runManifest.copy(disclosures =
      disclosures.copy(resolutionRates = Vector(rates.head, noWorkDecisions))
    )
    assertEquals(SparkRunManifest.validator.validate(m), Vector.empty[Violation])
    val json = okAll(Contracts.write(m))
    assert(json.contains("\"noDecisions\":true"), json)
    assertEquals(Contracts.read[SparkRunManifest](json), Right(m))
    assertEquals(okAll(Contracts.write(okAll(Contracts.read[SparkRunManifest](json)))), json)
    // Both tasks with no decisions (an empty resolver run) is also disclosable.
    val none = noWorkDecisions.copy(task = ResolutionTask.RESEARCHER_IDENTITY)
    val empty = runManifest.copy(disclosures =
      disclosures.copy(resolutionRates = Vector(none, noWorkDecisions))
    )
    assertEquals(SparkRunManifest.validator.validate(empty), Vector.empty[Violation])
  }

  test(
    "ResolutionRate: denominator 0 is accepted only with zero counts, 0.0 rates and the marker"
  ) {
    def withRate(r: ResolutionRate) =
      runManifest.copy(disclosures = disclosures.copy(resolutionRates = Vector(rates.head, r)))
    val at = "disclosures.resolutionRates[1]"
    bad(
      withRate(noWorkDecisions.copy(unresolvedCount = 1L)),
      INCONSISTENT_RECORD,
      s"$at.denominator"
    )
    bad(withRate(noWorkDecisions.copy(conflictCount = 2L)), INCONSISTENT_RECORD, s"$at.denominator")
    bad(
      withRate(noWorkDecisions.copy(unresolvedRate = 0.5)),
      INCONSISTENT_RECORD,
      s"$at.unresolvedRate"
    )
    bad(
      withRate(noWorkDecisions.copy(conflictRate = 1.0)),
      INCONSISTENT_RECORD,
      s"$at.conflictRate"
    )
    bad(
      withRate(noWorkDecisions.copy(noDecisions = false)),
      INCONSISTENT_RECORD,
      s"$at.noDecisions"
    )
    bad(withRate(rates(1).copy(noDecisions = true)), INCONSISTENT_RECORD, s"$at.noDecisions")
    bad(
      withRate(noWorkDecisions.copy(unresolvedCount = -1L)),
      INVALID_VALUE,
      s"$at.unresolvedCount"
    )
    bad(
      withRate(noWorkDecisions.copy(denominator = -1L, noDecisions = false)),
      INVALID_VALUE,
      s"$at.denominator"
    )
  }

  test("ResolutionRate: a task with no decisions must still be listed") {
    bad(
      runManifest.copy(disclosures = disclosures.copy(resolutionRates = Vector(rates.head))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates"
    )
    bad(
      runManifest.copy(disclosures = disclosures.copy(resolutionRates = Vector(noWorkDecisions))),
      INCONSISTENT_RECORD,
      "disclosures.resolutionRates"
    )
  }

  test(
    "ResolutionRate: a manifest written before the marker existed still reads (noDecisions false)"
  ) {
    val tree = ujson.read(okAll(Contracts.write(runManifest)): String)
    tree("disclosures")("resolutionRates").arr.foreach(_.obj.remove("noDecisions"))
    assertEquals(Contracts.read[SparkRunManifest](ujson.write(tree)), Right(runManifest))
    // Old-shape JSON with denominator 0 and no marker is still rejected.
    tree("disclosures")("resolutionRates")(1)("denominator") = ujson.Num(0)
    assert(Contracts.read[SparkRunManifest](ujson.write(tree)).isLeft)
  }

  test("SparkRunManifest: a manifest without its disclosures does not decode") {
    val written: String = okAll(Contracts.write(runManifest))
    val json = ujson.read(written)
    json.obj.remove("disclosures")
    assert(codesOf(Contracts.read[SparkRunManifest](ujson.write(json))).contains(MISSING_FIELD))
  }

  test("LoadManifest: every target present, unique entries, known schema versions") {
    val m = loadManifest
    bad(
      m.copy(entries = m.entries.filter(_.target != LoadTarget.S3_VECTORS)),
      INCONSISTENT_RECORD,
      "entries"
    )
    bad(m.copy(entries = m.entries :+ m.entries.head), INVALID_VALUE, "entries")
    bad(
      m.copy(entries = m.entries.updated(0, m.entries.head.copy(schemaVersion = "neptune-csv-v1"))),
      UNSUPPORTED_SCHEMA_VERSION,
      "entries[0].schemaVersion"
    )
    bad(
      m.copy(entries = m.entries.updated(0, m.entries.head.copy(paths = Vector.empty))),
      INVALID_VALUE,
      "entries[0].paths"
    )
    bad(
      m.copy(entries = m.entries.updated(0, m.entries.head.copy(contentHash = "x"))),
      MALFORMED_ID,
      "entries[0].contentHash"
    )
    bad(
      m.copy(entries = m.entries.updated(0, m.entries.head.copy(recordCount = -1L))),
      INVALID_VALUE,
      "entries[0].recordCount"
    )
    bad(
      m.copy(entries = m.entries.updated(0, m.entries.head.copy(name = ""))),
      INVALID_VALUE,
      "entries[0].name"
    )
    bad(m.copy(runId = ResolverRun), INCONSISTENT_RECORD, "runId")
    bad(m.copy(sparkRunManifestPath = " "), INVALID_VALUE, "sparkRunManifestPath")
    val json = okAll(Contracts.write(m)).replace("\"S3_VECTORS\"", "\"OPENSEARCH\"")
    assert(codesOf(Contracts.read[LoadManifest](json)).contains(UNKNOWN_ENUM_VALUE))
  }

  // ---- existing contracts ------------------------------------------------------------------------

  test(
    "ResearcherMetrics: T_r, A_r and M_r count coauthors, which the validator already enforces"
  ) {
    assertEquals(ResearcherMetrics.TeamSizeConvention, "coauthors")
    // One single-author paper: coauthor convention gives T = M = A = 0 and is valid.
    val single = metrics.copy(
      publicationCount = 1L,
      distinctCoauthorCount = 0L,
      totalCoauthorOccurrences = 0L,
      averageCoauthorsPerPaper = 0.0,
      maximumCoauthorsOnOnePaper = 0L,
      weightedDegree = 0.0,
      componentSize = 1L
    )
    valid(single)
    // Counting authors instead (M = 1, A = 1 with T = 0) is rejected.
    bad(
      single.copy(maximumCoauthorsOnOnePaper = 1L, averageCoauthorsPerPaper = 1.0),
      INCONSISTENT_RECORD,
      "maximumCoauthorsOnOnePaper"
    )
  }
}
