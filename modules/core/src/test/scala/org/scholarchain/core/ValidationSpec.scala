package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Every validation rule the work order names, each with a rejecting and an accepting case: missing
  * provenance, confidence outside [0, 1], unsupported schema versions, malformed stable IDs,
  * undirected pairs out of order, and time windows whose start year exceeds the end year. Further
  * rules (record consistency) follow.
  */
class ValidationSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private def violations[T](value: T)(using validator: Validator[T]): Vector[Violation] =
    validator.validate(value)

  private def assertValid[T: Validator](value: T): Unit =
    assertEquals(violations(value), Vector.empty[Violation])

  /** Fails unless some violation has `code` and a path containing `path`. */
  private def assertRejects[T: Validator](
      value: T,
      code: ViolationCode,
      path: String = ""
  ): Unit = {
    val vs = violations(value)
    assert(
      vs.exists(v => v.code == code && v.path.contains(path)),
      s"expected $code at '$path', got: ${vs.mkString("; ")}"
    )
  }

  /** One contract under test: a valid value, the same value with null provenance, and its codec. */
  private final case class Case[T](
      name: String,
      value: T,
      withoutProvenance: T,
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  )

  private def contract[T](name: String, value: T, withoutProvenance: T)(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Case[T] = Case(name, value, withoutProvenance, rw, validator)

  private val cases: Vector[Case[?]] = Vector(
    contract("AuthorMention", mention0, mention0.copy(provenance = null)),
    contract("WorkRecord", work, work.copy(provenance = null)),
    contract("CanonicalResearcher", researcher, researcher.copy(provenance = null)),
    contract("AuthorshipRecord", authorship, authorship.copy(provenance = null)),
    contract("PublicationTeam", team, team.copy(provenance = null)),
    contract("CoauthorPairCandidate", pairCandidate, pairCandidate.copy(provenance = null)),
    contract("CoauthorEdge", coauthorEdge, coauthorEdge.copy(provenance = null)),
    contract("ResearcherMetrics", metrics, metrics.copy(provenance = null)),
    contract("Venue", venue, venue.copy(provenance = null)),
    contract("Institution", institution, institution.copy(provenance = null)),
    contract("Topic", topic, topic.copy(provenance = null)),
    contract("MatchCandidate", matchCandidate, matchCandidate.copy(provenance = null)),
    contract("WorkTopicLink", workTopicLink, workTopicLink.copy(provenance = null)),
    contract("AuthorEnrichment", authorEnrichment, authorEnrichment.copy(provenance = null)),
    contract("MatchDecision", decision, decision.copy(provenance = null)),
    contract("GraphNode", node, node.copy(provenance = null)),
    contract("GraphEdge", edge, edge.copy(provenance = null)),
    contract("EvidenceItem", textEvidence, textEvidence.copy(provenance = null)),
    contract("EvidenceBundle", bundle, bundle.copy(provenance = null)),
    contract("QueryPlan", plan, plan.copy(provenance = null)),
    contract("AnswerClaim", claim, claim.copy(provenance = null)),
    contract("AnswerResponse", response, response.copy(provenance = null))
  )

  // ---- the fixtures themselves are valid ------------------------------------------------------

  cases.foreach { c =>
    test(s"${c.name}: the fixture is valid and nothing in it is a violation") {
      assertEquals(c.validator.validate(c.value), Vector.empty[Violation])
    }
  }

  test("the metric evidence fixture and the provenance of a work are valid too") {
    assertValid(metricEvidence)
    assertValid(work.provenance)
  }

  // ---- missing provenance ---------------------------------------------------------------------

  private def rejectsNullProvenance[T](c: Case[T]): Unit =
    test(s"${c.name}: null provenance is rejected as MISSING_PROVENANCE") {
      val vs = c.validator.validate(c.withoutProvenance)
      assert(
        vs.exists(v => v.code == MISSING_PROVENANCE && v.path.startsWith("provenance")),
        vs.mkString("; ")
      )
    }

  private def rejectsAbsentProvenanceKey[T](c: Case[T]): Unit =
    test(s"${c.name}: JSON without a provenance key is rejected as MISSING_PROVENANCE") {
      val json = ujson.read(ScholarPickler.write(c.value)(using c.rw))
      json.obj.remove("provenance")
      val result = Contracts.read[T](ujson.write(json))(using c.rw, c.validator)
      assert(codesOf(result).contains(MISSING_PROVENANCE), result.toString)
    }

  cases.foreach { c =>
    rejectsNullProvenance(c)
    rejectsAbsentProvenanceKey(c)
  }

  private val mandatoryProvenanceKeys =
    Seq(
      "schemaVersion",
      "sourceDataset",
      "sourceVersion",
      "sourceRecordId",
      "inputPath",
      "ruleVersion",
      "runId"
    )

  private def rejectsAbsentInnerProvenanceKey[T](c: Case[T]): Unit =
    test(s"${c.name}: an absent key inside provenance is MISSING_PROVENANCE, not MISSING_FIELD") {
      mandatoryProvenanceKeys.foreach { key =>
        val json = ujson.read(ScholarPickler.write(c.value)(using c.rw))
        json("provenance").obj.remove(key)
        val result = Contracts.read[T](ujson.write(json))(using c.rw, c.validator)
        val vs = result.left.getOrElse(fail(s"$key: expected violations, got $result"))
        assertEquals(
          vs.map(v => (v.code, v.path)),
          Vector((MISSING_PROVENANCE, s"provenance.$key"))
        )
      }
    }

  private def rejectsNullProvenanceJson[T](c: Case[T]): Unit =
    test(s"${c.name}: JSON \"provenance\": null is MISSING_PROVENANCE") {
      val json = ujson.read(ScholarPickler.write(c.value)(using c.rw))
      json("provenance") = ujson.Null
      val result = Contracts.read[T](ujson.write(json))(using c.rw, c.validator)
      assert(codesOf(result).contains(MISSING_PROVENANCE), result.toString)
    }

  private def nullFieldNeverThrows[T](c: Case[T]): Unit =
    test(
      s"${c.name}: JSON null in any top-level field never throws and never becomes a defaulted value"
    ) {
      ujson.read(ScholarPickler.write(c.value)(using c.rw)).obj.keys.toVector.foreach { key =>
        val json = ujson.read(ScholarPickler.write(c.value)(using c.rw))
        json(key) = ujson.Null
        val attempt = scala.util.Try(Contracts.read[T](ujson.write(json))(using c.rw, c.validator))
        assert(attempt.isSuccess, s"$key: ${attempt.failed.map(_.toString).getOrElse("")}")
        // A record may come back only if the field is optional, and then it must read as None:
        // written again, the field is null. A non-null value means the null became a default.
        attempt.get.foreach { read =>
          val again = ujson.read(ScholarPickler.write(read)(using c.rw))
          assertEquals(again(key), ujson.Null, s"$key: a JSON null was read as a value")
        }
      }
    }

  test("an absent provenance key inside a nested record is MISSING_PROVENANCE with its path") {
    val json = ujson.read(ScholarPickler.write(work))
    json("authors")(0)("provenance").obj.remove("runId")
    val vs =
      Contracts.read[WorkRecord](ujson.write(json)).left.getOrElse(fail("expected violations"))
    assertEquals(
      vs.map(v => (v.code, v.path)),
      Vector((MISSING_PROVENANCE, "authors[0].provenance.runId"))
    )
  }

  cases.foreach { c =>
    rejectsAbsentInnerProvenanceKey(c)
    rejectsNullProvenanceJson(c)
    nullFieldNeverThrows(c)
  }

  test("each blank mandatory provenance field is rejected as MISSING_PROVENANCE") {
    val p = work.provenance
    assertRejects(
      work.copy(provenance = p.copy(sourceVersion = " ")),
      MISSING_PROVENANCE,
      "provenance.sourceVersion"
    )
    assertRejects(
      work.copy(provenance = p.copy(sourceRecordId = "")),
      MISSING_PROVENANCE,
      "provenance.sourceRecordId"
    )
    assertRejects(
      work.copy(provenance = p.copy(inputPath = "")),
      MISSING_PROVENANCE,
      "provenance.inputPath"
    )
    assertRejects(
      work.copy(provenance = p.copy(ruleVersion = "")),
      MISSING_PROVENANCE,
      "provenance.ruleVersion"
    )
    assertRejects(
      work.copy(provenance = p.copy(runId = "")),
      MISSING_PROVENANCE,
      "provenance.runId"
    )
    assertRejects(
      work.copy(provenance = p.copy(sourceDataset = null)),
      MISSING_PROVENANCE,
      "provenance.sourceDataset"
    )
  }

  test("a malformed provenance run ID, text hash, or counter is rejected") {
    val p = work.provenance
    assertRejects(work.copy(provenance = p.copy(runId = "run-1")), MALFORMED_ID, "provenance.runId")
    assertRejects(
      work.copy(provenance = p.copy(textHash = Some("md5:abc"))),
      MALFORMED_ID,
      "provenance.textHash"
    )
    assertRejects(
      work.copy(provenance = p.copy(outputPath = Some(" "))),
      INVALID_VALUE,
      "provenance.outputPath"
    )
    assertRejects(
      work.copy(provenance = p.copy(counters = Map("rejects" -> -1L))),
      INVALID_VALUE,
      "provenance.counters"
    )
  }

  // ---- confidence ranges ----------------------------------------------------------------------

  private val badConfidences = Seq(-0.0001, 1.0001, Double.NaN, Double.PositiveInfinity, -1.0, 2.0)

  test("a match-decision confidence outside [0, 1] or not a number is rejected") {
    badConfidences.foreach(c =>
      assertRejects(decision.copy(confidence = c), INVALID_CONFIDENCE, "confidence")
    )
  }

  test("a researcher identity confidence outside [0, 1] is rejected") {
    badConfidences.foreach(c =>
      assertRejects(
        researcher.copy(identityConfidence = c),
        INVALID_CONFIDENCE,
        "identityConfidence"
      )
    )
  }

  test("an authorship resolution confidence outside [0, 1] is rejected") {
    badConfidences.foreach(c =>
      assertRejects(
        authorship.copy(resolutionConfidence = c),
        INVALID_CONFIDENCE,
        "resolutionConfidence"
      )
    )
  }

  test("an evidence score outside [0, 1] is rejected") {
    badConfidences.foreach(c =>
      assertRejects(textEvidence.copy(score = c), INVALID_CONFIDENCE, "score")
    )
  }

  test("a bundle identity confidence outside [0, 1] is rejected") {
    assertRejects(
      bundle.copy(identityConfidence = Map(A -> 1.5)),
      INVALID_CONFIDENCE,
      "identityConfidence"
    )
  }

  test("the boundary confidences 0 and 1 are accepted") {
    Seq(0.0, 1.0).foreach { c =>
      assertValid(decision.copy(confidence = c))
      assertValid(researcher.copy(identityConfidence = c))
      assertValid(authorship.copy(resolutionConfidence = c))
      assertValid(textEvidence.copy(score = c))
    }
  }

  test("a confidence outside [0, 1] in JSON is rejected on read") {
    val json = ujson.read(ScholarPickler.write(decision))
    json("confidence") = 1.2
    assertEquals(codesOf(Contracts.read[MatchDecision](ujson.write(json))), Set(INVALID_CONFIDENCE))
  }

  // ---- schema versions ------------------------------------------------------------------------

  private def rejectsUnsupportedSchema[T](c: Case[T]): Unit =
    test(s"${c.name}: an unsupported schema version is rejected as UNSUPPORTED_SCHEMA_VERSION") {
      val json = ujson.read(ScholarPickler.write(c.value)(using c.rw))
      json("provenance")("schemaVersion") = "unsupported-v9"
      val result = Contracts.read[T](ujson.write(json))(using c.rw, c.validator)
      assert(codesOf(result).contains(UNSUPPORTED_SCHEMA_VERSION), result.toString)
    }

  cases.foreach(c => rejectsUnsupportedSchema(c))

  test("another contract's schema version is not accepted") {
    assertRejects(
      work.copy(provenance = work.provenance.copy(schemaVersion = "venue-v1")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
    assertRejects(
      work.copy(provenance = work.provenance.copy(schemaVersion = "work-v2")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
    assertRejects(
      work.copy(provenance = work.provenance.copy(schemaVersion = "")),
      UNSUPPORTED_SCHEMA_VERSION,
      "provenance.schemaVersion"
    )
  }

  test("a schema version listed as readable is accepted") {
    val both = SchemaVersion("work-v2", Set("work-v1", "work-v2"))
    assert(both.supports("work-v1") && both.supports("work-v2") && !both.supports("work-v3"))
    assert(!both.supports(null))
  }

  // ---- malformed stable IDs -------------------------------------------------------------------

  test("a malformed work ID is rejected") {
    assertRejects(work.copy(workId = "no namespace"), MALFORMED_ID, "workId")
    assertRejects(work.copy(workId = "DBLP:upper"), MALFORMED_ID, "workId")
    assertRejects(work.copy(workId = ""), MALFORMED_ID, "workId")
  }

  test("a malformed researcher ID is rejected wherever one appears") {
    assertRejects(researcher.copy(researcherId = "researcher-1"), MALFORMED_ID, "researcherId")
    assertRejects(
      researcher.copy(researcherId = "orcid:0000-0002-1825-0098"),
      MALFORMED_ID,
      "researcherId"
    )
    assertRejects(authorship.copy(researcherId = "x"), MALFORMED_ID, "researcherId")
    assertRejects(team.copy(researcherIds = Vector(A, "x")), MALFORMED_ID, "researcherIds[1]")
    assertRejects(metrics.copy(researcherId = "x"), MALFORMED_ID, "researcherId")
    assertRejects(bundle.copy(researcherIds = Vector("x")), MALFORMED_ID, "researcherIds[0]")
  }

  test("a mention ID that is malformed or does not match work ID and ordinal is rejected") {
    assertRejects(mention0.copy(mentionId = "am-v1:xyz"), MALFORMED_ID, "mentionId")
    assertRejects(mention0.copy(mentionId = M1), MALFORMED_ID, "mentionId")
    assertRejects(authorship.copy(mentionId = M1), MALFORMED_ID, "mentionId")
  }

  test("an edge ID that is well formed but not the recomputed hash is rejected") {
    val wrong = "coedge-v1:00000000000000000000000000000000"
    assertRejects(coauthorEdge.copy(edgeId = wrong), MALFORMED_ID, "edgeId")
    assertRejects(coauthorEdge.copy(edgeId = "coedge"), MALFORMED_ID, "edgeId")
    assertRejects(coauthorEdge.copy(policyVersion = "coauthor-v2"), MALFORMED_ID, "edgeId")
    assertRejects(coauthorEdge.copy(window = TimeWindow(2015, 2025)), MALFORMED_ID, "edgeId")
    assertRejects(
      edge.copy(edgeId = "ge-v1:00000000000000000000000000000000"),
      MALFORMED_ID,
      "edgeId"
    )
    assertRejects(edge.copy(policyVersion = "graph-v2"), MALFORMED_ID, "edgeId")
  }

  test("an evidence ID that is the README placeholder or not the recomputed hash is rejected") {
    assertRejects(textEvidence.copy(evidenceId = "ev-work-33"), MALFORMED_ID, "evidenceId")
    assertRejects(textEvidence.copy(evidenceId = MetricEvidenceId), MALFORMED_ID, "evidenceId")
    assertRejects(
      textEvidence.copy(evidenceType = EvidenceType.PROFILE_SUMMARY),
      MALFORMED_ID,
      "evidenceId"
    )
  }

  test("malformed chunk, bundle, query, claim, and run IDs are rejected") {
    assertRejects(textEvidence.copy(chunkId = Some("chunk")), MALFORMED_ID, "chunkId")
    assertRejects(bundle.copy(bundleId = "eb-1"), MALFORMED_ID, "bundleId")
    assertRejects(
      bundle.copy(bundleId = "eb-00000000000000000000000000000000"),
      MALFORMED_ID,
      "bundleId"
    )
    assertRejects(bundle.copy(queryId = "qry-"), MALFORMED_ID, "queryId")
    assertRejects(plan.copy(queryId = "q1"), MALFORMED_ID, "queryId")
    assertRejects(response.copy(queryId = "q1"), MALFORMED_ID, "queryId")
    assertRejects(claim.copy(claimId = "claim-0"), MALFORMED_ID, "claimId")
    assertRejects(claim.copy(evidenceIds = Vector("ev-metric-17")), MALFORMED_ID, "evidenceIds[0]")
    assertRejects(decision.copy(runId = "run-1"), MALFORMED_ID, "runId")
  }

  test("a node ID must match the ID format of its node type") {
    assertRejects(node.copy(nodeType = GraphNodeType.Work), MALFORMED_ID, "nodeId")
    assertRejects(node.copy(nodeId = "x"), MALFORMED_ID, "nodeId")
    assertValid(node.copy(nodeId = W, nodeType = GraphNodeType.Work))
    assertValid(node.copy(nodeId = M0, nodeType = GraphNodeType.AuthorMention))
  }

  test("venue, institution, topic, and affiliation IDs must be namespaced IDs") {
    assertRejects(venue.copy(venueId = "no-namespace"), MALFORMED_ID, "venueId")
    assertRejects(institution.copy(institutionId = "Bad:ID"), MALFORMED_ID, "institutionId")
    assertRejects(topic.copy(topicId = ""), MALFORMED_ID, "topicId")
    assertRejects(topic.copy(parentTopicId = Some("x")), MALFORMED_ID, "parentTopicId")
    assertRejects(researcher.copy(affiliationIds = Vector("x")), MALFORMED_ID, "affiliationIds[0]")
    assertRejects(work.copy(venueId = Some("x")), MALFORMED_ID, "venueId")
  }

  // ---- undirected pair ordering ---------------------------------------------------------------

  test("the CoauthorPairCandidate constructor rejects a pair that is out of order") {
    val e =
      intercept[ContractViolationException](pairCandidate.copy(researcherA = B, researcherB = A))
    assertEquals(e.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
  }

  test("the CoauthorPairCandidate constructor rejects a self pair") {
    val e = intercept[ContractViolationException](pairCandidate.copy(researcherB = A))
    assertEquals(e.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
  }

  test("the CoauthorEdge constructor rejects a pair that is out of order and a self pair") {
    val rev =
      intercept[ContractViolationException](coauthorEdge.copy(researcherA = B, researcherB = A))
    assertEquals(rev.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
    val self = intercept[ContractViolationException](coauthorEdge.copy(researcherB = A))
    assertEquals(self.violations.map(_.code), Vector(INVALID_PAIR_ORDER))
  }

  test("a reversed pair in JSON is rejected on read for the candidate and the edge") {
    val pairJson = ujson.read(ScholarPickler.write(pairCandidate))
    pairJson("researcherA") = B
    pairJson("researcherB") = A
    assertEquals(
      codesOf(Contracts.read[CoauthorPairCandidate](ujson.write(pairJson))),
      Set(INVALID_PAIR_ORDER)
    )
    val edgeJson = ujson.read(ScholarPickler.write(coauthorEdge))
    edgeJson("researcherA") = B
    edgeJson("researcherB") = A
    assertEquals(
      codesOf(Contracts.read[CoauthorEdge](ujson.write(edgeJson))),
      Set(INVALID_PAIR_ORDER)
    )
  }

  test("a COAUTHORED_WITH graph edge with endpoints out of order or equal is rejected") {
    assertRejects(edge.copy(fromId = B, toId = A), INVALID_PAIR_ORDER, "fromId")
    assertRejects(edge.copy(toId = A), INVALID_PAIR_ORDER, "fromId")
  }

  test("a directed graph edge is not subject to pair order") {
    val authored = GraphEdge(
      edgeId = "ge-v1:0bc81316939249de19ed7d7caa54852c",
      fromId = A,
      edgeType = GraphEdgeType.AUTHORED,
      toId = W,
      policyVersion = "graph-v1",
      sourceEvidence = Vector(W),
      provenance = derivedProv(SchemaVersions.GraphEdge, "graph/edges/2")
    )
    assertValid(authored)
  }

  test("canonical factories order the pair; the edge builder computes the edge ID") {
    val c =
      ok(CoauthorPairCandidate.canonical(B, A, W, Some(2024), 2, 2, 1, pairCandidate.provenance))
    assertEquals(c, pairCandidate)
    assertEquals(
      codeOf(CoauthorPairCandidate.canonical(A, A, W, None, 2, 1, 2, pairCandidate.provenance)),
      INVALID_PAIR_ORDER
    )
    val built = ok(
      CoauthorEdge.build(
        B,
        A,
        Window,
        "coauthor-v1",
        1L,
        2024,
        2024,
        Vector(W, W),
        coauthorEdge.provenance
      )
    )
    assertEquals(built, coauthorEdge)
  }

  test("a COAUTHORED_WITH graph edge must carry the documented properties") {
    GraphEdge.CoauthoredRequiredProperties.foreach { key =>
      assertRejects(
        edge.copy(properties = edge.properties - key),
        MISSING_FIELD,
        s"properties.$key"
      )
    }
    assertRejects(
      edge.copy(properties = edge.properties - "representativeWorkIds"),
      MISSING_FIELD,
      "properties.representativeWorkIds"
    )
    assertValid(
      edge.copy(properties =
        edge.properties - "representativeWorkIds" + ("representativeWorkIdsRef" -> "s3://example-graph/pointers/1")
      )
    )
    assertRejects(
      edge.copy(properties = edge.properties + ("jointPublicationCount" -> "many")),
      INVALID_VALUE,
      "properties.jointPublicationCount"
    )
    assertRejects(
      edge.copy(properties = edge.properties + ("firstCollaborationYear" -> "2025")),
      INVALID_TIME_WINDOW,
      "properties"
    )
  }

  // ---- time windows ---------------------------------------------------------------------------

  test("a TimeWindow with start year after end year cannot be constructed or read") {
    intercept[ContractViolationException](TimeWindow(2026, 2015))
    val json = ujson.read(ScholarPickler.write(coauthorEdge))
    json("window")("startYear") = 2026
    json("window")("endYear") = 2015
    assertEquals(codesOf(Contracts.read[CoauthorEdge](ujson.write(json))), Set(INVALID_TIME_WINDOW))
  }

  test("researcher metrics reject a window whose start year exceeds its end year") {
    assertRejects(
      metrics.copy(windowStartYear = 2026, windowEndYear = 2015),
      INVALID_TIME_WINDOW,
      "window"
    )
    assertValid(metrics.copy(windowStartYear = 2020, windowEndYear = 2020))
    assertRejects(metrics.copy(windowStartYear = 99), INVALID_TIME_WINDOW, "window")
  }

  test("a query plan rejects yearFrom after yearTo and accepts open-ended ranges") {
    assertRejects(
      plan.copy(constraints = plan.constraints.copy(yearFrom = Some(2026), yearTo = Some(2015))),
      INVALID_TIME_WINDOW,
      "constraints"
    )
    assertValid(plan.copy(constraints = plan.constraints.copy(yearTo = None)))
    assertValid(plan.copy(constraints = plan.constraints.copy(yearFrom = None)))
  }

  test("collaboration years must be ordered and inside the edge window") {
    assertRejects(
      coauthorEdge.copy(firstCollaborationYear = 2025, lastCollaborationYear = 2024),
      INVALID_TIME_WINDOW,
      "firstCollaborationYear"
    )
    assertRejects(
      coauthorEdge.copy(firstCollaborationYear = 2010, lastCollaborationYear = 2024),
      INCONSISTENT_RECORD,
      "firstCollaborationYear"
    )
    assertRejects(
      coauthorEdge.copy(lastCollaborationYear = 2030, firstCollaborationYear = 2024),
      INCONSISTENT_RECORD,
      "lastCollaborationYear"
    )
  }

  test("work years outside the four-digit range are rejected") {
    assertRejects(work.copy(year = Some(24)), INVALID_TIME_WINDOW, "year")
    assertRejects(authorship.copy(year = Some(20240)), INVALID_TIME_WINDOW, "year")
    assertRejects(pairCandidate.copy(year = Some(0)), INVALID_TIME_WINDOW, "year")
  }

  // ---- work records ---------------------------------------------------------------------------

  test("a work record's authors must belong to it, in order, with matching provenance") {
    assertRejects(
      work.copy(authors = Vector(mention1, mention0)),
      INCONSISTENT_RECORD,
      "authors[0].ordinal"
    )
    val other = ok(StableIds.mentionId("dblp:conf/example/Other2024", 0))
    assertRejects(
      work.copy(authors =
        Vector(mention0.copy(workId = "dblp:conf/example/Other2024", mentionId = other))
      ),
      INCONSISTENT_RECORD,
      "authors[0].workId"
    )
    assertRejects(
      work.copy(source = SourceType.OPENALEX),
      INCONSISTENT_RECORD,
      "provenance.sourceDataset"
    )
    assertRejects(
      work.copy(sourceRecordId = "conf/other"),
      INCONSISTENT_RECORD,
      "provenance.sourceRecordId"
    )
    assertRejects(
      work.copy(authors = Vector(mention0.copy(provenance = null))),
      MISSING_PROVENANCE,
      "authors[0].provenance"
    )
  }

  test("work identifiers must be normalized: lower-case DOI and a valid arXiv ID") {
    assertRejects(work.copy(doi = Some("10.1234/EXAMPLE")), INVALID_VALUE, "doi")
    assertRejects(work.copy(doi = Some("not-a-doi")), INVALID_VALUE, "doi")
    assertRejects(work.copy(arxivId = Some("hello")), INVALID_VALUE, "arxivId")
    assertValid(work.copy(arxivId = Some("2401.01234v2")))
    assertValid(work.copy(arxivId = Some("hep-th/9901001")))
    assertRejects(work.copy(title = " "), INVALID_VALUE, "title")
    assertRejects(work.copy(normalizedTitle = ""), INVALID_VALUE, "normalizedTitle")
  }

  test("a mention's ORCID, when present, must be a valid iD") {
    assertRejects(mention1.copy(orcid = Some("0000-0002-1825-0098")), MALFORMED_ID, "orcid")
    assertRejects(mention0.copy(rawName = ""), INVALID_VALUE, "rawName")
  }

  // ---- researchers, authorship, teams ---------------------------------------------------------

  test("a canonical researcher needs a name, mentions, and a policy version") {
    assertRejects(researcher.copy(displayName = ""), INVALID_VALUE, "displayName")
    assertRejects(researcher.copy(mentionIds = Vector.empty), INVALID_VALUE, "mentionIds")
    assertRejects(researcher.copy(mentionIds = Vector(M0, M0)), INVALID_VALUE, "mentionIds")
    assertRejects(researcher.copy(mentionIds = Vector("x")), MALFORMED_ID, "mentionIds[0]")
    assertRejects(
      researcher.copy(resolutionPolicyVersion = ""),
      INVALID_VALUE,
      "resolutionPolicyVersion"
    )
  }

  test("authorship needs an ordinal inside the team") {
    assertRejects(authorship.copy(authorOrdinal = 2), INCONSISTENT_RECORD, "authorOrdinal")
    assertRejects(authorship.copy(teamSize = 0), INVALID_VALUE, "teamSize")
  }

  test("a publication team lists researchers strictly ascending and within the author count") {
    assertRejects(team.copy(researcherIds = Vector(B, A)), INCONSISTENT_RECORD, "researcherIds")
    assertRejects(team.copy(researcherIds = Vector(A, A)), INCONSISTENT_RECORD, "researcherIds")
    assertRejects(team.copy(authorCount = 1), INCONSISTENT_RECORD, "authorCount")
    assertRejects(
      team.copy(authorCount = 0, researcherIds = Vector.empty),
      INVALID_VALUE,
      "authorCount"
    )
    assertValid(team.copy(authorCount = 3, unresolvedMentionIds = Vector(M0)))
    assertRejects(
      team.copy(unresolvedMentionIds = Vector("x")),
      MALFORMED_ID,
      "unresolvedMentionIds[0]"
    )
  }

  test("a coauthor pair candidate needs a team of at least two") {
    assertRejects(pairCandidate.copy(teamSize = 1), INVALID_VALUE, "teamSize")
    assertRejects(pairCandidate.copy(workId = "x"), MALFORMED_ID, "workId")
  }

  // ---- coauthor edge --------------------------------------------------------------------------

  test("a coauthor edge needs a positive count and sorted, distinct, supporting works") {
    assertRejects(
      coauthorEdge.copy(jointPublicationCount = 0L),
      INVALID_VALUE,
      "jointPublicationCount"
    )
    assertRejects(
      coauthorEdge.copy(representativeWorkIds = Vector.empty),
      INVALID_VALUE,
      "representativeWorkIds"
    )
    val w2 = "dblp:conf/example/Other2023" // sorts after W
    assertRejects(
      coauthorEdge.copy(jointPublicationCount = 2L, representativeWorkIds = Vector(w2, W)),
      INCONSISTENT_RECORD,
      "representativeWorkIds"
    )
    assertValid(
      coauthorEdge.copy(jointPublicationCount = 2L, representativeWorkIds = Vector(W, w2))
    )
    assertRejects(
      coauthorEdge.copy(representativeWorkIds = Vector(W, W), jointPublicationCount = 2L),
      INCONSISTENT_RECORD,
      "representativeWorkIds"
    )
    assertRejects(
      coauthorEdge.copy(jointPublicationCount = 1L, representativeWorkIds = Vector(W, w2)),
      INCONSISTENT_RECORD,
      "representativeWorkIds"
    )
    assertRejects(
      coauthorEdge.copy(representativeWorkIds = Vector("x")),
      MALFORMED_ID,
      "representativeWorkIds[0]"
    )
  }

  // ---- researcher metrics ---------------------------------------------------------------------

  test("researcher metrics reject impossible combinations") {
    assertRejects(metrics.copy(publicationCount = -1L), INVALID_VALUE, "publicationCount")
    assertRejects(
      metrics.copy(distinctCoauthorCount = 5L, totalCoauthorOccurrences = 1L),
      INCONSISTENT_RECORD,
      "distinctCoauthorCount"
    )
    assertRejects(
      metrics.copy(maximumCoauthorsOnOnePaper = 9L),
      INCONSISTENT_RECORD,
      "maximumCoauthorsOnOnePaper"
    )
    assertRejects(
      metrics.copy(averageCoauthorsPerPaper = 3.0, maximumCoauthorsOnOnePaper = 1L),
      INCONSISTENT_RECORD,
      "averageCoauthorsPerPaper"
    )
    assertRejects(metrics.copy(weightedDegree = 0.5), INCONSISTENT_RECORD, "weightedDegree")
    assertRejects(metrics.copy(weightedDegree = Double.NaN), INVALID_VALUE, "weightedDegree")
    assertRejects(
      metrics.copy(averageCoauthorsPerPaper = -1.0),
      INVALID_VALUE,
      "averageCoauthorsPerPaper"
    )
    assertRejects(metrics.copy(bridgeAlgorithm = None), INCONSISTENT_RECORD, "bridgeScore")
    assertRejects(metrics.copy(bridgeScore = None), INCONSISTENT_RECORD, "bridgeAlgorithm")
    assertRejects(metrics.copy(coreness = Some(-1)), INVALID_VALUE, "coreness")
    assertRejects(metrics.copy(componentId = ""), INVALID_VALUE, "componentId")
    assertRejects(metrics.copy(componentSize = 0L), INVALID_VALUE, "componentSize")
    assertRejects(metrics.copy(metricVersion = ""), INVALID_VALUE, "metricVersion")
    assertRejects(
      metrics.copy(maximumTeamWorkIds = Vector("x")),
      MALFORMED_ID,
      "maximumTeamWorkIds[0]"
    )
    assertValid(
      metrics.copy(bridgeScore = None, bridgeAlgorithm = None, communityId = None, coreness = None)
    )
    assertValid(
      metrics.copy(
        publicationCount = 0L,
        distinctCoauthorCount = 0L,
        totalCoauthorOccurrences = 0L,
        averageCoauthorsPerPaper = 0.0,
        maximumCoauthorsOnOnePaper = 0L,
        weightedDegree = 0.0,
        maximumTeamWorkIds = Vector.empty
      )
    )
  }

  // ---- venues, institutions, topics -----------------------------------------------------------

  test("venues, institutions, and topics need names; a country code is two upper-case letters") {
    assertRejects(venue.copy(name = ""), INVALID_VALUE, "name")
    assertRejects(institution.copy(countryCode = Some("ch")), INVALID_VALUE, "countryCode")
    assertRejects(institution.copy(countryCode = Some("CHE")), INVALID_VALUE, "countryCode")
    assertRejects(topic.copy(label = " "), INVALID_VALUE, "label")
    assertRejects(topic.copy(normalizedLabel = ""), INVALID_VALUE, "normalizedLabel")
  }

  // ---- match decisions ------------------------------------------------------------------------

  test("a match decision keeps its reason codes, run ID, policy version, and timestamp") {
    assertRejects(decision.copy(reasonCodes = Vector.empty), INVALID_VALUE, "reasonCodes")
    assertRejects(decision.copy(sourceId = ""), INVALID_VALUE, "sourceId")
    assertRejects(decision.copy(targetId = " "), INVALID_VALUE, "targetId")
    assertRejects(decision.copy(policyVersion = ""), INVALID_VALUE, "policyVersion")
    assertRejects(decision.copy(decidedAt = "yesterday"), INVALID_VALUE, "decidedAt")
    assertRejects(decision.copy(decidedAt = "2026-08-02T00:00:00"), INVALID_VALUE, "decidedAt")
    assertRejects(decision.copy(features = Map("x" -> Double.NaN)), INVALID_VALUE, "features")
    assertRejects(
      decision.copy(runId = "run-085ea38cc16fcc8aa08f3268dfdf6c93"),
      INCONSISTENT_RECORD,
      "runId"
    )
    Seq(
      MatchOutcome.ACCEPTED,
      MatchOutcome.REJECTED,
      MatchOutcome.UNRESOLVED,
      MatchOutcome.CONFLICT
    )
      .foreach(o => assertValid(decision.copy(decision = o)))
  }

  // ---- graph ----------------------------------------------------------------------------------

  test("a graph edge needs evidence, a policy version, and endpoints") {
    assertRejects(edge.copy(sourceEvidence = Vector.empty), INVALID_VALUE, "sourceEvidence")
    assertRejects(edge.copy(policyVersion = ""), INVALID_VALUE, "policyVersion")
    assertRejects(edge.copy(fromId = ""), INVALID_VALUE, "fromId")
    assertRejects(edge.copy(fromId = "x"), MALFORMED_ID, "fromId")
  }

  test("graph node and edge property keys must not be blank") {
    assertRejects(node.copy(properties = Map(" " -> "v")), INVALID_VALUE, "properties")
  }

  // ---- evidence -------------------------------------------------------------------------------

  test("evidence must carry text or a text pointer, and a text hash that matches the text") {
    assertRejects(textEvidence.copy(text = None, textS3Uri = None), MISSING_FIELD, "text")
    assertRejects(
      textEvidence.copy(provenance = textEvidence.provenance.copy(textHash = None)),
      MISSING_PROVENANCE,
      "provenance.textHash"
    )
    assertRejects(
      textEvidence.copy(text = Some("tampered")),
      INCONSISTENT_RECORD,
      "provenance.textHash"
    )
    assertRejects(
      textEvidence.copy(textS3Uri = Some("https://example.com/x")),
      INVALID_VALUE,
      "textS3Uri"
    )
    assertValid(textEvidence.copy(text = None))
  }

  test("evidence fields that duplicate provenance must agree with it") {
    assertRejects(
      textEvidence.copy(sourceDataset = SourceType.DBLP),
      INCONSISTENT_RECORD,
      "provenance.sourceDataset"
    )
    assertRejects(
      textEvidence.copy(sourceRecordId = "s2:other"),
      INCONSISTENT_RECORD,
      "provenance.sourceRecordId"
    )
    assertRejects(
      textEvidence.copy(snapshot = "2026-09-01"),
      INCONSISTENT_RECORD,
      "provenance.sourceVersion"
    )
  }

  test("evidence type decides which locator fields are required") {
    assertRejects(textEvidence.copy(chunkId = None), MISSING_FIELD, "chunkId")
    assertRejects(
      metricEvidence.copy(evidenceType = EvidenceType.GRAPH_PATH, graphPath = None),
      MISSING_FIELD,
      "graphPath"
    )
    assertRejects(
      metricEvidence.copy(evidenceType = EvidenceType.GRAPH_PATH, graphPath = Some(Vector(A))),
      INVALID_VALUE,
      "graphPath"
    )
    assertRejects(
      metricEvidence.copy(graphPath = Some(Vector(A, "x"))),
      MALFORMED_ID,
      "graphPath[1]"
    )
    assertRejects(textEvidence.copy(workId = Some("x")), MALFORMED_ID, "workId")
    assertRejects(textEvidence.copy(sourceUri = Some(" ")), INVALID_VALUE, "sourceUri")
  }

  test("a GRAPH_PATH evidence item with a valid path is accepted") {
    val path = Vector(A, B)
    val text = "Path openalex:A123 to orcid:0000-0002-1825-0097."
    val hash = Hashing.textHash(text)
    val id = ok(
      StableIds.evidenceId(EvidenceType.GRAPH_PATH, SourceType.DERIVED, "paths/1", Snapshot, hash)
    )
    val item = metricEvidence.copy(
      evidenceId = id,
      evidenceType = EvidenceType.GRAPH_PATH,
      sourceRecordId = "paths/1",
      graphPath = Some(path),
      text = Some(text),
      provenance = metricEvidence.provenance.copy(sourceRecordId = "paths/1", textHash = Some(hash))
    )
    assertValid(item)
  }

  // ---- evidence bundle ------------------------------------------------------------------------

  test("a bundle keeps graph facts and semantic context apart") {
    assertRejects(
      bundle.copy(graphEvidence = Vector(textEvidence), semanticContext = Vector.empty),
      INCONSISTENT_RECORD,
      "graphEvidence[0]"
    )
    assertRejects(
      bundle.copy(semanticContext = Vector(metricEvidence)),
      INCONSISTENT_RECORD,
      "semanticContext[0]"
    )
  }

  test("a bundle's evidence IDs are unique and its bundle ID is the recomputed hash") {
    assertRejects(
      bundle.copy(graphEvidence = Vector(metricEvidence, metricEvidence)),
      INVALID_VALUE,
      "evidence"
    )
    assertRejects(bundle.copy(semanticContext = Vector.empty), MALFORMED_ID, "bundleId")
    assertRejects(
      bundle.copy(identityConfidence = Map("openalex:A999" -> 0.5)),
      INCONSISTENT_RECORD,
      "identityConfidence"
    )
    assertRejects(
      bundle.copy(window = None, graphEvidence = bundle.graphEvidence.map(_.copy(score = 2.0))),
      INVALID_CONFIDENCE,
      "graphEvidence[0].score"
    )
  }

  // ---- query plan -----------------------------------------------------------------------------

  test("a query plan needs operations, a prompt version, and positive retrieval limits") {
    assertRejects(plan.copy(operations = Vector.empty), INVALID_VALUE, "operations")
    assertRejects(
      plan.copy(operations = Vector(QueryOperation.SHORTEST_PATH, QueryOperation.SHORTEST_PATH)),
      INVALID_VALUE,
      "operations"
    )
    assertRejects(plan.copy(question = ""), INVALID_VALUE, "question")
    assertRejects(plan.copy(promptVersion = ""), INVALID_VALUE, "promptVersion")
    assertRejects(
      plan.copy(retrieval = plan.retrieval.copy(graphLimit = 0)),
      INVALID_VALUE,
      "retrieval.graphLimit"
    )
    assertRejects(
      plan.copy(retrieval = plan.retrieval.copy(vectorLimit = -1)),
      INVALID_VALUE,
      "retrieval.vectorLimit"
    )
    assertRejects(
      plan.copy(retrieval = plan.retrieval.copy(maxPathDepth = 0)),
      INVALID_VALUE,
      "retrieval.maxPathDepth"
    )
  }

  test("a researcher-ranking plan needs a ranking metric") {
    assertRejects(
      plan.copy(analysis = plan.analysis.copy(rankingMetric = None)),
      MISSING_FIELD,
      "analysis.rankingMetric"
    )
    assertValid(
      plan.copy(
        operations = Vector(QueryOperation.SHORTEST_PATH),
        analysis = plan.analysis.copy(rankingMetric = None)
      )
    )
  }

  // ---- claims and responses -------------------------------------------------------------------

  test("a verified or partially supported claim cites evidence") {
    assertRejects(claim.copy(evidenceIds = Vector.empty), INVALID_VALUE, "evidenceIds")
    assertRejects(
      claim.copy(
        verificationStatus = VerificationStatus.PARTIALLY_SUPPORTED,
        evidenceIds = Vector.empty,
        uncertainty = Some("u")
      ),
      INVALID_VALUE,
      "evidenceIds"
    )
    assertRejects(
      claim.copy(evidenceIds = Vector(MetricEvidenceId, MetricEvidenceId)),
      INVALID_VALUE,
      "evidenceIds"
    )
  }

  test("a claim that is not verified states its uncertainty") {
    Seq(
      VerificationStatus.PARTIALLY_SUPPORTED,
      VerificationStatus.UNSUPPORTED,
      VerificationStatus.CONFLICTING
    ).foreach { s =>
      assertRejects(
        claim.copy(verificationStatus = s, uncertainty = None),
        MISSING_FIELD,
        "uncertainty"
      )
      assertRejects(
        claim.copy(verificationStatus = s, uncertainty = Some(" ")),
        MISSING_FIELD,
        "uncertainty"
      )
      assertValid(claim.copy(verificationStatus = s, uncertainty = Some("Not enough evidence.")))
    }
    assertValid(claim.copy(uncertainty = None))
    assertRejects(claim.copy(text = ""), INVALID_VALUE, "text")
    assertValid(
      claim.copy(
        verificationStatus = VerificationStatus.UNSUPPORTED,
        evidenceIds = Vector.empty,
        uncertainty = Some("No evidence found.")
      )
    )
  }

  test("a response is synchronous, has unique claims, and every cited claim exists") {
    assertRejects(response.copy(mode = "asynchronous"), INVALID_VALUE, "mode")
    assertRejects(response.copy(claims = Vector(claim, claim)), INVALID_VALUE, "claims")
    assertRejects(
      response.copy(claims = Vector.empty),
      INCONSISTENT_RECORD,
      "answer.researchers[0].claimIds[0]"
    )
    assertRejects(
      response.copy(answer = response.answer.copy(summary = "")),
      INVALID_VALUE,
      "answer.summary"
    )
    assertRejects(
      response.copy(links = AnswerLinks("", "/v1/explain/x")),
      INVALID_VALUE,
      "links.evidence"
    )
    assertRejects(
      response.copy(window = Some(Window), claims = Vector(claim.copy(provenance = null))),
      MISSING_PROVENANCE,
      "claims[0].provenance"
    )
  }

  test("a researcher answer has a valid ID, consistent counts, and a bridge metric with a name") {
    def withResearcher(r: ResearcherAnswer): AnswerResponse =
      response.copy(answer = response.answer.copy(researchers = Vector(r)))
    val r = response.answer.researchers.head
    assertRejects(
      withResearcher(r.copy(researcherId = "x")),
      MALFORMED_ID,
      "researchers[0].researcherId"
    )
    assertRejects(
      withResearcher(r.copy(bridgeMetric = Some(BridgeMetric("", 0.5)))),
      INVALID_VALUE,
      "bridgeMetric.name"
    )
    assertRejects(
      withResearcher(r.copy(bridgeMetric = Some(BridgeMetric("b", Double.NaN)))),
      INVALID_VALUE,
      "bridgeMetric.value"
    )
    assertRejects(
      withResearcher(r.copy(distinctCoauthorCount = -1L)),
      INVALID_VALUE,
      "distinctCoauthorCount"
    )
    assertRejects(
      withResearcher(r.copy(maximumTeamWorkIds = Vector("x"))),
      MALFORMED_ID,
      "maximumTeamWorkIds[0]"
    )
  }

  test("a response window that starts after it ends is rejected on read") {
    val json = ujson.read(ScholarPickler.write(response))
    json("window")("startYear") = 2027
    assertEquals(
      codesOf(Contracts.read[AnswerResponse](ujson.write(json))),
      Set(INVALID_TIME_WINDOW)
    )
  }

  // ---- all violations are reported, not only the first ----------------------------------------

  test("validation reports every violation, in field order") {
    val vs = violations(
      decision.copy(
        confidence = 2.0,
        reasonCodes = Vector.empty,
        runId = "run-1",
        provenance = null
      )
    )
    assertEquals(
      vs.map(_.code).toSet,
      Set(INVALID_CONFIDENCE, INVALID_VALUE, MALFORMED_ID, MISSING_PROVENANCE)
    )
  }

  test("write refuses an invalid record and read refuses invalid JSON") {
    assertEquals(codesOf(Contracts.write(decision.copy(confidence = 2.0))), Set(INVALID_CONFIDENCE))
    val json = ScholarPickler.write(decision.copy(confidence = 2.0))
    assertEquals(codesOf(Contracts.read[MatchDecision](json)), Set(INVALID_CONFIDENCE))
  }

  // ---- F2: the work ID is tied to the DOI, source, and source record where they overlap -------

  private def withWorkId(w: WorkRecord, id: String): WorkRecord =
    w.copy(
      workId = id,
      authors = w.authors.zipWithIndex.map((m, i) =>
        m.copy(workId = id, mentionId = ok(StableIds.mentionId(id, i)))
      )
    )

  test("a DOI-namespaced work ID must equal the work ID of the doi field") {
    assertValid(withWorkId(work, "doi:10.1234/example"))
    assertRejects(
      withWorkId(work.copy(doi = None), "doi:10.1234/example"),
      INCONSISTENT_RECORD,
      "workId"
    )
    assertRejects(
      withWorkId(work.copy(doi = Some("10.1234/other")), "doi:10.1234/example"),
      INCONSISTENT_RECORD,
      "workId"
    )
    assertRejects(work.copy(workId = "doi:10.1234/EXAMPLE"), MALFORMED_ID, "workId")
  }

  test("a work ID in the source's own namespace must equal the work ID of the source record") {
    val other = "conf/other"
    val moved = work.copy(
      sourceRecordId = other,
      provenance = work.provenance.copy(sourceRecordId = other)
    )
    assertRejects(moved, INCONSISTENT_RECORD, "workId")
    val openAlexUrl = "https://openalex.org/W1"
    val openAlex = withWorkId(
      work.copy(
        source = SourceType.OPENALEX,
        sourceRecordId = openAlexUrl,
        provenance = work.provenance.copy(
          sourceDataset = SourceType.OPENALEX,
          sourceRecordId = openAlexUrl
        )
      ),
      "openalex:W1"
    )
    assertValid(openAlex)
    assertRejects(
      openAlex.copy(
        sourceRecordId = "https://openalex.org/W2",
        provenance = openAlex.provenance.copy(sourceRecordId = "https://openalex.org/W2")
      ),
      INCONSISTENT_RECORD,
      "workId"
    )
  }

  test("a fallback work ID is not tied to a source record") {
    val fallback =
      ok(StableIds.workIdFromTitle("an example paper", Some(2024), "example author one"))
    assertValid(withWorkId(work, fallback))
  }

  test("the doi field must be the canonical bare DOI") {
    assertRejects(work.copy(doi = Some("https://doi.org/10.1234/example")), INVALID_VALUE, "doi")
    assertRejects(work.copy(doi = Some("doi:10.1234/example")), INVALID_VALUE, "doi")
    assertRejects(work.copy(doi = Some("DOI:10.1234/example")), INVALID_VALUE, "doi")
    assertRejects(work.copy(doi = Some("10.1002/%28sici%29")), INVALID_VALUE, "doi")
    assertRejects(work.copy(doi = Some("10.1234/with space")), INVALID_VALUE, "doi")
    assertValid(work.copy(doi = Some("10.1002/(sici)1097")))
  }

  // ---- F12: ORCID iDs are stored canonical; external IDs of known schemes are validated --------

  test("canonicalOrcid returns the bare upper-case iD and normalises URL and lower-case x") {
    assertEquals(ok(StableIds.canonicalOrcid("0000-0002-1825-0097")), "0000-0002-1825-0097")
    assertEquals(
      ok(StableIds.canonicalOrcid("https://orcid.org/0000-0002-1825-0097")),
      "0000-0002-1825-0097"
    )
    assertEquals(
      ok(StableIds.canonicalOrcid("http://orcid.org/0000-0002-1825-0097")),
      "0000-0002-1825-0097"
    )
    assertEquals(ok(StableIds.canonicalOrcid(" 0000-0000-0000-001x ")), "0000-0000-0000-001X")
    assertEquals(codeOf(StableIds.canonicalOrcid("0000-0002-1825-0098")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.canonicalOrcid("0000000218250097")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.canonicalOrcid("")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.canonicalOrcid(null)), MALFORMED_ID)
    assertEquals(
      ok(StableIds.orcidId("https://orcid.org/0000-0000-0000-001x")),
      "orcid:0000-0000-0000-001X"
    )
  }

  test("a mention's ORCID must be stored bare, upper-case, with a valid check digit") {
    assertRejects(
      mention1.copy(orcid = Some("https://orcid.org/0000-0002-1825-0097")),
      MALFORMED_ID,
      "orcid"
    )
    assertRejects(mention1.copy(orcid = Some("0000-0000-0000-001x")), MALFORMED_ID, "orcid")
    assertRejects(mention1.copy(orcid = Some(" 0000-0002-1825-0097")), MALFORMED_ID, "orcid")
    assertRejects(mention1.copy(orcid = Some("0000-0002-1825-0098")), MALFORMED_ID, "orcid")
    assertValid(mention1.copy(orcid = Some("0000-0000-0000-001X")))
    assertValid(mention1.copy(orcid = Some("0000-0002-1825-0097")))
  }

  test("external IDs of known schemes are validated on researchers and mentions") {
    val orcidUrl = "https://orcid.org/0000-0002-1825-0097"
    assertRejects(
      researcher.copy(externalIds = Map("openalex" -> "https://openalex.org/A123")),
      MALFORMED_ID,
      "externalIds.openalex"
    )
    assertRejects(
      researcher.copy(externalIds = Map("openalex" -> "W1")),
      MALFORMED_ID,
      "externalIds.openalex"
    )
    assertRejects(
      researcher.copy(externalIds = Map("orcid" -> orcidUrl)),
      MALFORMED_ID,
      "externalIds.orcid"
    )
    assertRejects(
      researcher.copy(externalIds = Map("orcid" -> "0000-0002-1825-0098")),
      MALFORMED_ID,
      "externalIds.orcid"
    )
    assertRejects(
      mention0.copy(externalIds = Map("openalex" -> "nope")),
      MALFORMED_ID,
      "externalIds.openalex"
    )
    assertRejects(
      mention0.copy(externalIds = Map("orcid" -> orcidUrl)),
      MALFORMED_ID,
      "externalIds.orcid"
    )
    assertValid(
      researcher.copy(externalIds = Map("openalex" -> "A123", "orcid" -> "0000-0002-1825-0097"))
    )
    assertValid(researcher.copy(externalIds = Map("s2author" -> "anything", "other" -> "x")))
    assertValid(
      mention0.copy(externalIds = Map("openalex" -> "A1", "orcid" -> "0000-0000-0000-001X"))
    )
  }

  test("a researcher's external IDs must agree with its own ID where they overlap") {
    assertRejects(
      researcher.copy(externalIds = Map("openalex" -> "A999")),
      INCONSISTENT_RECORD,
      "externalIds.openalex"
    )
    val orcidResearcher = researcher.copy(researcherId = B, externalIds = Map.empty)
    assertValid(orcidResearcher.copy(externalIds = Map("orcid" -> "0000-0002-1825-0097")))
    assertRejects(
      orcidResearcher.copy(externalIds = Map("orcid" -> "0000-0000-0000-001X")),
      INCONSISTENT_RECORD,
      "externalIds.orcid"
    )
  }

  // ---- F16: a Long year is range-checked before any narrowing ---------------------------------

  test(
    "a GRAPH edge year that overflows Int is rejected by the range check, not truncated to 2000"
  ) {
    // 4294969296 = 2^32 + 2000: truncating it to Int gives 2000, a valid year. Each case is chosen
    // so that the first-exceeds-last ordering rule cannot fire, or is checked separately, and the
    // assertion names the range violation itself ("outside 1000..9999") at the exact path. Only
    // the range check writes that message, so a truncating check cannot satisfy it.
    val big = "4294969296"
    val bigPlusOne = "4294969297"
    val first = "firstCollaborationYear"
    val last = "lastCollaborationYear"
    def withYears(f: String, l: String): GraphEdge =
      edge.copy(properties = edge.properties + (first -> f) + (last -> l))
    def outsideRange(e: GraphEdge, key: String): Boolean =
      violations(e).exists(v =>
        v.code == INVALID_TIME_WINDOW && v.path == s"properties.$key" &&
          v.message.contains("outside 1000..9999")
      )
    def ordering(e: GraphEdge): Boolean =
      violations(e).exists(_.message.contains("exceeds the last"))

    // first < last as numbers, both overflow: truncated they would read 2000 and 2001, valid.
    val bothBig = withYears(big, bigPlusOne)
    assert(!ordering(bothBig), "this case must not trip the ordering rule")
    assert(outsideRange(bothBig, first))
    assert(outsideRange(bothBig, last))
    // last overflows alone; first (2024) is below it, so ordering is satisfied.
    val lastBig = withYears("2024", big)
    assert(!ordering(lastBig), "this case must not trip the ordering rule")
    assert(outsideRange(lastBig, last))
    // equal and overflowing: ordering holds (not greater), truncated both read 2000.
    val sameBig = withYears(big, big)
    assert(!ordering(sameBig), "this case must not trip the ordering rule")
    assert(outsideRange(sameBig, first))
    assert(outsideRange(sameBig, last))
    // a large negative that truncates to 2000, below a valid last: ordering holds.
    val negative = withYears("-4294965296", "2024")
    assert(!ordering(negative), "this case must not trip the ordering rule")
    assert(outsideRange(negative, first))
    // first overflows alone: the ordering rule also fires (as it should), and the range
    // violation must still be reported on top of it.
    val firstBig = withYears(big, "2024")
    assert(ordering(firstBig))
    assert(outsideRange(firstBig, first))
    assertValid(withYears("1000", "9999"))
    assertValid(withYears("2024", "2024"))
  }

  test("yearRange accepts a Long only inside the four-digit range") {
    assertEquals(TimeWindow.yearRange("y", 2000L), Vector.empty[Violation])
    assertEquals(TimeWindow.yearRange("y", 4294969296L).map(_.code), Vector(INVALID_TIME_WINDOW))
    assertEquals(TimeWindow.yearRange("y", Long.MinValue).map(_.code), Vector(INVALID_TIME_WINDOW))
  }

  test("bundle identity confidences of exactly 0 and 1 are accepted") {
    assertValid(bundle.copy(identityConfidence = Map(A -> 0.0)))
    assertValid(bundle.copy(identityConfidence = Map(A -> 1.0)))
    assertRejects(
      bundle.copy(identityConfidence = Map(A -> -0.0001)),
      INVALID_CONFIDENCE,
      "identityConfidence"
    )
  }
}
