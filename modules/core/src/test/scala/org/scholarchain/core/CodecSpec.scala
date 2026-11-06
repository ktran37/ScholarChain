package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Serialization behavior shared by every contract, agreement with the README wire shapes, and
  * schema-version bookkeeping.
  */
class CodecSpec extends FunSuite with TestSupport {
  import Fixtures.*

  // ---- enums ----------------------------------------------------------------------------------

  private def enumRoundTrip[E](name: String, values: Seq[E], wire: E => String)(using
      rw: ScholarPickler.ReadWriter[E]
  ): Unit =
    test(s"enum $name: every value round-trips through its documented wire string") {
      assert(values.nonEmpty)
      values.foreach { v =>
        val json = ScholarPickler.write(v)
        assertEquals(json, "\"" + wire(v) + "\"")
        assertEquals(ScholarPickler.read[E](json), v)
      }
      assertEquals(values.map(wire).distinct.size, values.size)
    }

  enumRoundTrip("SourceType", SourceType.values.toSeq, _.id)
  enumRoundTrip("MatchOutcome", MatchOutcome.values.toSeq, _.toString)
  enumRoundTrip("EvidenceType", EvidenceType.values.toSeq, _.toString)
  enumRoundTrip("CollaborationMetric", CollaborationMetric.values.toSeq, _.toString)
  enumRoundTrip("QueryOperation", QueryOperation.values.toSeq, _.toString)
  enumRoundTrip("VerificationStatus", VerificationStatus.values.toSeq, _.toString)
  enumRoundTrip("GraphNodeType", GraphNodeType.values.toSeq, _.toString)
  enumRoundTrip("GraphEdgeType", GraphEdgeType.values.toSeq, _.toString)

  test("the match outcomes are exactly the four required by the entity linkage policy") {
    assertEquals(
      MatchOutcome.values.map(_.toString).toSet,
      Set("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT")
    )
  }

  test("the verification statuses are exactly the four the claim verifier returns") {
    assertEquals(
      VerificationStatus.values.map(_.toString).toSet,
      Set("VERIFIED", "PARTIALLY_SUPPORTED", "UNSUPPORTED", "CONFLICTING")
    )
  }

  test("the graph edge classes are the README set and only COAUTHORED_WITH is undirected") {
    assertEquals(
      GraphEdgeType.values.map(_.toString).toSet,
      Set(
        "AUTHORED",
        "RESOLVES_TO",
        "COAUTHORED_WITH",
        "PUBLISHED_IN",
        "AFFILIATED_WITH",
        "HAS_TOPIC",
        "DERIVED_FROM",
        "SUPPORTED_BY"
      )
    )
    assertEquals(
      GraphEdgeType.values.filter(_.undirected).toSeq,
      Seq(GraphEdgeType.COAUTHORED_WITH)
    )
  }

  test("the graph node classes are the README set") {
    assertEquals(
      GraphNodeType.values.map(_.toString).toSet,
      Set(
        "Researcher",
        "AuthorMention",
        "Work",
        "Venue",
        "Institution",
        "Topic",
        "TextChunk",
        "DatasetSnapshot"
      )
    )
  }

  test("evidence types split into deterministic graph facts and semantic context") {
    assertEquals(
      EvidenceType.values.filterNot(_.isGraphFact).toSet,
      Set(EvidenceType.TEXT_CHUNK, EvidenceType.PROFILE_SUMMARY)
    )
    assertEquals(EvidenceType.TEXT_CHUNK.slug, "text-chunk")
    assertEquals(EvidenceType.METRIC_RECORD.slug, "metric-record")
  }

  test("an unknown or differently cased enum string is rejected as UNKNOWN_ENUM_VALUE") {
    val json = ujson.read(ScholarPickler.write(decision))
    json("decision") = "MAYBE"
    assertEquals(codesOf(Contracts.read[MatchDecision](ujson.write(json))), Set(UNKNOWN_ENUM_VALUE))
    json("decision") = "accepted"
    assertEquals(codesOf(Contracts.read[MatchDecision](ujson.write(json))), Set(UNKNOWN_ENUM_VALUE))
    json("decision") = ujson.Arr()
    assertEquals(codesOf(Contracts.read[MatchDecision](ujson.write(json))), Set(MALFORMED_JSON))
  }

  // ---- options, defaults, unknown keys, garbage -----------------------------------------------

  test("None is written as null and reads back as None") {
    val json = ujson.read(ScholarPickler.write(work.copy(year = None, doi = None)))
    assert(json("year").isNull)
    assert(json("doi").isNull)
    assert(json("arxivId").isNull)
    val back = ok2(Contracts.read[WorkRecord](ujson.write(json)))
    assertEquals(back.year, None)
    assertEquals(back.doi, None)
  }

  test("an optional key that is absent reads as its default") {
    val json = ujson.read(ScholarPickler.write(work))
    json.obj.remove("year")
    json.obj.remove("abstractTextRef")
    val back = ok2(Contracts.read[WorkRecord](ujson.write(json)))
    assertEquals(back.year, None)
    assertEquals(back.abstractTextRef, None)
  }

  test("a required key that is absent is MISSING_FIELD") {
    val json = ujson.read(ScholarPickler.write(work))
    json.obj.remove("title")
    assertEquals(codesOf(Contracts.read[WorkRecord](ujson.write(json))), Set(MISSING_FIELD))
  }

  test("an unknown key is rejected rather than dropped") {
    val json = ujson.read(ScholarPickler.write(work))
    json("provenence") = ujson.Obj()
    assertEquals(codesOf(Contracts.read[WorkRecord](ujson.write(json))), Set(MALFORMED_JSON))
  }

  test("text that is not JSON of the expected shape is rejected, never thrown") {
    Seq("", "not json", "{", "null", "[]", "42", "\"x\"", "{\"workId\":1}").foreach { text =>
      val result = Contracts.read[WorkRecord](text)
      assert(result.isLeft, text)
    }
    val json = ujson.read(ScholarPickler.write(work))
    json("year") = true
    assertEquals(codesOf(Contracts.read[WorkRecord](ujson.write(json))), Set(MALFORMED_JSON))
  }

  private def ok2[A](result: Either[Vector[Violation], A]): A = okAll(result)

  // ---- determinism ----------------------------------------------------------------------------

  test("map keys are written in ascending order whatever the insertion order") {
    val keys = Vector("k9", "k1", "k5", "k3", "k8", "k2", "k7", "k4", "k6", "k0")
    val forward = node.copy(properties = keys.map(k => k -> "v").toMap)
    val backward = node.copy(properties = keys.reverse.map(k => k -> "v").toMap)
    val json = ScholarPickler.write(forward)
    assertEquals(ScholarPickler.write(backward), json)
    val written = ujson.read(json)("properties").obj.keys.toVector
    assertEquals(written, keys.sorted)
  }

  test("equal records produce byte-identical JSON") {
    assertEquals(ScholarPickler.write(work), ScholarPickler.write(work.copy()))
  }

  test("a default is written, so a field never disappears from the wire") {
    val json = ujson.read(ScholarPickler.write(Fixtures.venue))
    assert(json.obj.contains("externalIds"))
    assertEquals(json("externalIds").obj.size, 0)
  }

  // ---- README wire shapes ---------------------------------------------------------------------

  private val readmeRequest =
    """{
      |  "question": "Which researchers have the most distinct coauthors in distributed systems since 2015, which of them participated in the largest author teams, and which are the strongest bridges between collaboration communities?",
      |  "constraints": {"yearFrom": 2015, "yearTo": 2026, "topics": ["distributed systems"], "institutions": [], "venues": []},
      |  "analysis": {"rankingMetric": "DISTINCT_COAUTHOR_COUNT", "includeTeamSize": true, "includeBridgeMetrics": true, "includeCommunities": true, "includePaths": true},
      |  "retrieval": {"graphLimit": 100, "vectorLimit": 30, "maxPathDepth": 6},
      |  "output": {"includeEvidence": true, "includeScores": true, "includeUncertainty": true}
      |}""".stripMargin

  test("the README query request objects read as the QueryPlan parts, field for field") {
    val req = ujson.read(readmeRequest)
    assertEquals(ScholarPickler.read[QueryConstraints](req("constraints")), plan.constraints)
    assertEquals(ScholarPickler.read[QueryAnalysis](req("analysis")), plan.analysis)
    assertEquals(ScholarPickler.read[QueryRetrieval](req("retrieval")), plan.retrieval)
    assertEquals(ScholarPickler.read[QueryOutput](req("output")), plan.output)
  }

  private val readmeResearcher =
    """{
      |  "researcherId": "openalex:A123",
      |  "displayName": "Example Researcher",
      |  "publicationCount": 87,
      |  "distinctCoauthorCount": 142,
      |  "weightedDegree": 211,
      |  "averageCoauthorsPerPaper": 4.6,
      |  "maximumCoauthorsOnOnePaper": 28,
      |  "maximumTeamWorkIds": ["dblp:conf/example/Example2024"],
      |  "componentId": "cc-1",
      |  "communityId": "community-17",
      |  "bridgeMetric": {"name": "approxBetweenness", "value": 0.812},
      |  "claimIds": ["claim-1", "claim-2"]
      |}""".stripMargin

  test("the README answer researcher object reads as a ResearcherAnswer") {
    val r = ScholarPickler.read[ResearcherAnswer](readmeResearcher)
    assertEquals(r.researcherId, "openalex:A123")
    assertEquals(r.distinctCoauthorCount, 142L)
    assertEquals(r.weightedDegree, 211.0)
    assertEquals(r.bridgeMetric, Some(BridgeMetric("approxBetweenness", 0.812)))
    assertEquals(r.claimIds, Vector("claim-1", "claim-2"))
    assertEquals(ujson.read(ScholarPickler.write(r)), ujson.read(readmeResearcher))
  }

  private val readmeClaim =
    """{
      |  "claimId": "claim-1",
      |  "text": "The researcher has 142 distinct coauthors in the selected 2015 to 2026 window.",
      |  "evidenceIds": ["ev-metric-17"],
      |  "verificationStatus": "VERIFIED",
      |  "uncertainty": "The value depends on the submitted researcher-identity resolution policy and dataset snapshots."
      |}""".stripMargin

  test("the README claim lacks provenance and a stable evidence ID; the contract names both") {
    val result = Contracts.read[AnswerClaim](readmeClaim)
    assertEquals(codesOf(result), Set(MISSING_PROVENANCE))
    val withProvenance = ujson.read(readmeClaim)
    withProvenance("provenance") = ujson.read(ScholarPickler.write(claim.provenance))
    assertEquals(
      codesOf(Contracts.read[AnswerClaim](ujson.write(withProvenance))),
      Set(MALFORMED_ID)
    )
    withProvenance("evidenceIds") = ujson.Arr(MetricEvidenceId)
    assertEquals(
      Contracts.read[AnswerClaim](ujson.write(withProvenance)).map(_.claimId),
      Right("claim-1")
    )
  }

  private val readmeEvidence =
    """{
      |  "evidenceId": "ev-work-33",
      |  "evidenceType": "TEXT_CHUNK",
      |  "workId": "doi:10.1234/example",
      |  "sourceDataset": "s2orc",
      |  "sourceRecordId": "s2:abc",
      |  "snapshot": "2026-08-01",
      |  "text": "A bounded supporting excerpt or generated path summary.",
      |  "textS3Uri": "s3://scholarchain-rag/chunks/...",
      |  "score": 0.842,
      |  "provenance": {"runId": "run-...", "textHash": "sha256:...", "schemaVersion": "evidence-v1"}
      |}""".stripMargin

  test("the evidence JSON carries every key of the README evidence example, with the same values") {
    val readme = ujson.read(readmeEvidence)
    val ours = ujson.read(ScholarPickler.write(textEvidence))
    readme.obj.keys.filterNot(_ == "provenance").foreach { k =>
      assert(ours.obj.contains(k), s"missing key $k")
    }
    Seq("evidenceType", "workId", "sourceDataset", "sourceRecordId", "snapshot", "text", "score")
      .foreach(k => assertEquals(ours(k), readme(k), k))
    readme("provenance").obj.keys.foreach { k =>
      assert(ours("provenance").obj.contains(k), s"missing provenance key $k")
    }
    assertEquals(ours("provenance")("schemaVersion"), readme("provenance")("schemaVersion"))
  }

  test("the answer JSON has every key of the README synchronous response") {
    val ours = ujson.read(ScholarPickler.write(response))
    Seq("queryId", "mode", "answer", "claims", "links").foreach(k =>
      assert(ours.obj.contains(k), k)
    )
    assertEquals(ours("mode").str, "synchronous")
    Seq("summary", "researchers").foreach(k => assert(ours("answer").obj.contains(k), k))
    Seq("evidence", "explain").foreach(k => assert(ours("links").obj.contains(k), k))
    Seq("claimId", "text", "evidenceIds", "verificationStatus", "uncertainty").foreach(k =>
      assert(ours("claims")(0).obj.contains(k), k)
    )
  }

  private val dataModelFields: Map[String, (ujson.Value, Seq[String])] = Map(
    "WorkRecord" -> (
      ujson.read(ScholarPickler.write(work)),
      Seq(
        "workId",
        "source",
        "sourceRecordId",
        "title",
        "normalizedTitle",
        "year",
        "venueId",
        "doi",
        "arxivId",
        "authors",
        "abstractTextRef",
        "provenance"
      )
    ),
    "MatchDecision" -> (
      ujson.read(ScholarPickler.write(decision)),
      Seq(
        "sourceId",
        "targetId",
        "features",
        "decision",
        "confidence",
        "reasonCodes",
        "policyVersion",
        "runId"
      )
    ),
    "GraphEdge" -> (
      ujson.read(ScholarPickler.write(edge)),
      Seq("edgeId", "fromId", "edgeType", "toId", "properties", "provenance")
    ),
    "EvidenceItem" -> (
      ujson.read(ScholarPickler.write(textEvidence)),
      Seq(
        "evidenceId",
        "workId",
        "sourceUri",
        "chunkId",
        "graphPath",
        "score",
        "text",
        "provenance"
      )
    ),
    "CoauthorEdge" -> (
      ujson.read(ScholarPickler.write(coauthorEdge)),
      Seq(
        "researcherA",
        "researcherB",
        "jointPublicationCount",
        "firstCollaborationYear",
        "lastCollaborationYear",
        "representativeWorkIds",
        "provenance"
      )
    ),
    "ResearcherMetrics" -> (
      ujson.read(ScholarPickler.write(metrics)),
      Seq(
        "researcherId",
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maximumCoauthorsOnOnePaper",
        "weightedDegree",
        "componentId",
        "communityId",
        "bridgeScore",
        "coreness",
        "windowStartYear",
        "windowEndYear"
      )
    ),
    "AnswerClaim" -> (
      ujson.read(ScholarPickler.write(claim)),
      Seq("claimId", "text", "evidenceIds", "verificationStatus", "uncertainty")
    )
  )

  dataModelFields.foreach { case (name, (json, fields)) =>
    test(s"$name carries every field of the README core data model") {
      fields.foreach(f => assert(json.obj.contains(f), s"$name lacks $f"))
    }
  }

  // ---- schema versions ------------------------------------------------------------------------

  test("schema versions are unique, shaped name-vN, and readable includes the current one") {
    val currents = SchemaVersions.all.map(_.current)
    assertEquals(currents.distinct.size, currents.size)
    SchemaVersions.all.foreach { sv =>
      assert(sv.current.matches("[a-z][a-z0-9-]*-v[0-9]+"), sv.current)
      assert(sv.readable.contains(sv.current), sv.current)
      assert(sv.supports(sv.current))
    }
  }

  test("the evidence schema version is the README's evidence-v1") {
    assertEquals(SchemaVersions.EvidenceItem.current, "evidence-v1")
  }

  test("every fixture carries the current schema version of its own contract") {
    assertEquals(work.provenance.schemaVersion, SchemaVersions.Work.current)
    assertEquals(mention0.provenance.schemaVersion, SchemaVersions.AuthorMention.current)
    assertEquals(researcher.provenance.schemaVersion, SchemaVersions.CanonicalResearcher.current)
    assertEquals(authorship.provenance.schemaVersion, SchemaVersions.AuthorshipRecord.current)
    assertEquals(team.provenance.schemaVersion, SchemaVersions.PublicationTeam.current)
    assertEquals(
      pairCandidate.provenance.schemaVersion,
      SchemaVersions.CoauthorPairCandidate.current
    )
    assertEquals(coauthorEdge.provenance.schemaVersion, SchemaVersions.CoauthorEdge.current)
    assertEquals(matchCandidate.provenance.schemaVersion, SchemaVersions.MatchCandidate.current)
    assertEquals(workTopicLink.provenance.schemaVersion, SchemaVersions.WorkTopicLink.current)
    assertEquals(
      authorEnrichment.provenance.schemaVersion,
      SchemaVersions.AuthorEnrichment.current
    )
    assertEquals(metrics.provenance.schemaVersion, SchemaVersions.ResearcherMetrics.current)
    assertEquals(venue.provenance.schemaVersion, SchemaVersions.Venue.current)
    assertEquals(institution.provenance.schemaVersion, SchemaVersions.Institution.current)
    assertEquals(topic.provenance.schemaVersion, SchemaVersions.Topic.current)
    assertEquals(decision.provenance.schemaVersion, SchemaVersions.MatchDecision.current)
    assertEquals(node.provenance.schemaVersion, SchemaVersions.GraphNode.current)
    assertEquals(edge.provenance.schemaVersion, SchemaVersions.GraphEdge.current)
    assertEquals(textEvidence.provenance.schemaVersion, SchemaVersions.EvidenceItem.current)
    assertEquals(bundle.provenance.schemaVersion, SchemaVersions.EvidenceBundle.current)
    assertEquals(plan.provenance.schemaVersion, SchemaVersions.QueryPlan.current)
    assertEquals(claim.provenance.schemaVersion, SchemaVersions.AnswerClaim.current)
    assertEquals(response.provenance.schemaVersion, SchemaVersions.AnswerResponse.current)
  }

  // ---- sparse records round-trip --------------------------------------------------------------

  private def roundTrips[T](name: String, value: T)(using
      rw: ScholarPickler.ReadWriter[T],
      v: Validator[T]
  ): Unit =
    test(s"$name round-trips through Contracts") {
      val json = okAll(Contracts.write(value))
      assertEquals(Contracts.read[T](json), Right(value))
    }

  roundTrips(
    "a sparse work (every optional field absent)",
    work.copy(year = None, venueId = None, doi = None, authors = Vector.empty)
  )
  roundTrips(
    "a researcher without optional lists",
    researcher.copy(
      nameVariants = Vector.empty,
      affiliationIds = Vector.empty,
      externalIds = Map.empty
    )
  )
  roundTrips(
    "metrics without optional measures",
    metrics.copy(communityId = None, bridgeScore = None, bridgeAlgorithm = None, coreness = None)
  )
  roundTrips(
    "a plan with no constraints",
    plan.copy(
      constraints = QueryConstraints(),
      analysis = QueryAnalysis(),
      operations = Vector(QueryOperation.SHORTEST_PATH)
    )
  )
  roundTrips(
    "an unsupported claim",
    claim.copy(
      verificationStatus = VerificationStatus.UNSUPPORTED,
      evidenceIds = Vector.empty,
      uncertainty = Some("No evidence.")
    )
  )
  roundTrips(
    "a decision with model and prompt versions",
    decision.copy(
      decision = MatchOutcome.UNRESOLVED,
      modelVersion = Some("model-1"),
      promptVersion = Some("prompt-1")
    )
  )

  // ---- F8a: the full wire value set of every enum, as literal strings -------------------------

  private def pinWire[E](name: String, values: Seq[E], literals: Seq[String])(using
      rw: ScholarPickler.ReadWriter[E]
  ): Unit =
    test(s"enum $name: the wire values are frozen as these literal strings, in this order") {
      assertEquals(values.map(v => ScholarPickler.write(v)), literals.map(l => "\"" + l + "\""))
      literals.zip(values).foreach { (literal, value) =>
        assertEquals(ScholarPickler.read[E]("\"" + literal + "\""), value)
      }
    }

  pinWire(
    "SourceType",
    SourceType.values.toSeq,
    Seq(
      "dblp",
      "openalex",
      "opencitations",
      "crossref",
      "arxiv",
      "orcid",
      "semantic-scholar",
      "s2orc",
      "papers-with-code",
      "derived"
    )
  )
  pinWire(
    "EvidenceType",
    EvidenceType.values.toSeq,
    Seq(
      "METRIC_RECORD",
      "COAUTHOR_EDGE",
      "GRAPH_PATH",
      "PUBLICATION",
      "COMMUNITY_RECORD",
      "IDENTITY_RESOLUTION",
      "TEXT_CHUNK",
      "PROFILE_SUMMARY"
    )
  )
  pinWire(
    "QueryOperation",
    QueryOperation.values.toSeq,
    Seq(
      "RESEARCHER_RANKING",
      "MAXIMUM_TEAM_SIZE",
      "DIRECT_COAUTHORS",
      "SHORTEST_PATH",
      "COMPONENT_LOOKUP",
      "COMMUNITY_COMPARISON",
      "BRIDGE_RANKING",
      "TEMPORAL_COMPARISON",
      "TOPIC_FILTER",
      "INSTITUTION_FILTER",
      "SEMANTIC_EXPLANATION"
    )
  )
  pinWire(
    "CollaborationMetric",
    CollaborationMetric.values.toSeq,
    Seq(
      "PUBLICATION_COUNT",
      "DISTINCT_COAUTHOR_COUNT",
      "TOTAL_COAUTHOR_OCCURRENCES",
      "AVERAGE_COAUTHORS_PER_PAPER",
      "MAXIMUM_COAUTHORS_ON_ONE_PAPER",
      "WEIGHTED_DEGREE",
      "BRIDGE_SCORE",
      "CORENESS"
    )
  )
  pinWire(
    "MatchOutcome",
    MatchOutcome.values.toSeq,
    Seq("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT")
  )
  pinWire(
    "VerificationStatus",
    VerificationStatus.values.toSeq,
    Seq("VERIFIED", "PARTIALLY_SUPPORTED", "UNSUPPORTED", "CONFLICTING")
  )
  pinWire(
    "GraphNodeType",
    GraphNodeType.values.toSeq,
    Seq(
      "Researcher",
      "AuthorMention",
      "Work",
      "Venue",
      "Institution",
      "Topic",
      "TextChunk",
      "DatasetSnapshot"
    )
  )
  pinWire(
    "GraphEdgeType",
    GraphEdgeType.values.toSeq,
    Seq(
      "AUTHORED",
      "RESOLVES_TO",
      "COAUTHORED_WITH",
      "PUBLISHED_IN",
      "AFFILIATED_WITH",
      "HAS_TOPIC",
      "DERIVED_FROM",
      "SUPPORTED_BY"
    )
  )

  // ---- F11: numeric strings, pinned ------------------------------------------------------------

  test(
    "PINNED lenient behaviour: the reader accepts a numeric string for a number and rewrites it"
  ) {
    // uPickle accepts a JSON string that parses as a number. This is the chosen (current) behaviour
    // and is pinned here so that a uPickle upgrade cannot change it unnoticed. The human decided
    // (2026-11-05) to keep this lenient behaviour; it is not an open question.
    // This leniency is a deliberate, pinned part of the wire contract. Tightening it later would
    // reject inputs that are accepted today, so it is a COMPATIBILITY CHANGE that needs a
    // schema-version/policy decision.
    val workJson = ujson.read(ScholarPickler.write(work))
    workJson("year") = "2024"
    val readWork = okAll(Contracts.read[WorkRecord](ujson.write(workJson)))
    assertEquals(readWork.year, Some(2024))
    val writtenWork: String = okAll(Contracts.write(readWork))
    assertEquals(ujson.read(writtenWork)("year"), ujson.Num(2024))

    val decisionJson = ujson.read(ScholarPickler.write(decision))
    decisionJson("confidence") = "0.5"
    val readDecision = okAll(Contracts.read[MatchDecision](ujson.write(decisionJson)))
    assertEquals(readDecision.confidence, 0.5)
    val writtenDecision: String = okAll(Contracts.write(readDecision))
    assertEquals(ujson.read(writtenDecision)("confidence"), ujson.Num(0.5))
  }

  test("a numeric string that is out of range or not numeric is still rejected") {
    val decisionJson = ujson.read(ScholarPickler.write(decision))
    decisionJson("confidence") = "1.5"
    assertEquals(
      codesOf(Contracts.read[MatchDecision](ujson.write(decisionJson))),
      Set(INVALID_CONFIDENCE)
    )
    decisionJson("confidence") = "high"
    assertEquals(
      codesOf(Contracts.read[MatchDecision](ujson.write(decisionJson))),
      Set(MALFORMED_JSON)
    )
    val workJson = ujson.read(ScholarPickler.write(work))
    workJson("year") = "20x4"
    assertEquals(codesOf(Contracts.read[WorkRecord](ujson.write(workJson))), Set(MALFORMED_JSON))
  }
}
