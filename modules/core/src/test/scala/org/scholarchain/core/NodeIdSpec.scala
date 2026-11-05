package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Node ID namespaces are disjoint: each node type accepts only IDs of its own kind, because a
  * graph node ID is global (Neptune) and a venue upsert must never merge into a researcher node.
  *
  * Accepted grammar by kind (IdFormat):
  *   - Researcher: orcid:<valid iD>, openalex:A<digits>, s2author:<digits>, scid-v1:<32 hex>
  *   - AuthorMention: am-v1:<32 hex>
  *   - Work: doi:<canonical DOI>, openalex:W<digits>, scw-v1:<32 hex>, or <ns>:<value> with a
  *     namespace that no other kind uses
  *   - Venue: venue-v1:<32 hex>, openalex:S<digits>, <ns>-venue:<value>
  *   - Institution: institution-v1:<32 hex>, ror:<9-char ROR ID with valid checksum>,
  *     openalex:I<digits>, <ns>-institution:<value>
  *   - Topic: topic-v1:<32 hex>, openalex:T<digits>, <ns>-topic:<value>
  *   - TextChunk: chunk-v1:<32 hex>
  *   - DatasetSnapshot: snapshot:<value>
  *   - coauthor edge and graph edge IDs (coedge-v1, ge-v1) are edge IDs, never node IDs
  */
class NodeIdSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private val hex = "00000000000000000000000000000001"

  private val samples: Map[GraphNodeType, Vector[String]] = Map(
    GraphNodeType.Researcher -> Vector(
      A,
      B,
      "s2author:1741101",
      "scid-v1:ddb5114d2dff694034fa90ae01a6d9e2"
    ),
    GraphNodeType.AuthorMention -> Vector(M0, M1),
    GraphNodeType.Work -> Vector(
      W,
      "doi:10.1234/example",
      "openalex:W1",
      "scw-v1:a9683c1a31b12397580947017e967aa4",
      "s2:abc"
    ),
    GraphNodeType.Venue -> Vector(
      s"venue-v1:$hex",
      "openalex:S42",
      "dblp-venue:conf/example"
    ),
    GraphNodeType.Institution -> Vector(
      s"institution-v1:$hex",
      "ror:02mhbdp94",
      "openalex:I456",
      "x-institution:abc"
    ),
    GraphNodeType.Topic -> Vector(
      s"topic-v1:$hex",
      "openalex:T789",
      "x-topic:abc",
      // Real OpenAlex IDs: topic T10904 and its parents (datasets/samples/openalex, works line 1).
      "openalex:T10904",
      "openalex:subfields/1708",
      "openalex:fields/17",
      "openalex:domains/3"
    ),
    GraphNodeType.TextChunk -> Vector(ChunkId),
    GraphNodeType.DatasetSnapshot -> Vector("snapshot:dblp@2026-08-01")
  )

  private val edgeIds = Vector(CoauthorEdgeId, CoauthoredGraphEdgeId)

  for ((nodeType, accepted) <- samples) {
    test(s"$nodeType accepts exactly its own kind of ID and no other kind's") {
      val others = samples.collect { case (t, ids) if t != nodeType => ids }.flatten.toVector
      accepted.foreach(id =>
        assert(IdFormat.isNodeId(nodeType, id), s"$nodeType should accept $id")
      )
      (others ++ edgeIds).foreach { id =>
        assert(!IdFormat.isNodeId(nodeType, id), s"$nodeType must reject $id")
      }
    }
  }

  test("every sample ID is a node ID of exactly one type, and edge IDs are of none") {
    val all = samples.values.flatten.toVector
    all.foreach { id =>
      val types = GraphNodeType.values.filter(IdFormat.isNodeId(_, id))
      assertEquals(types.length, 1, s"$id matches $types")
    }
    edgeIds.foreach(id => assert(!IdFormat.isAnyNodeId(id), id))
  }

  test("a venue, institution, or topic node cannot carry a researcher, mention, edge, or DOI ID") {
    val foreign = Vector(A, B, M0, CoauthorEdgeId, CoauthoredGraphEdgeId, "doi:10.1234/example", W)
    foreign.foreach { id =>
      Seq(GraphNodeType.Venue, GraphNodeType.Institution, GraphNodeType.Topic).foreach { t =>
        assert(!IdFormat.isNodeId(t, id), s"$t must reject $id")
      }
    }
  }

  test("shape rules inside the shared namespaces") {
    assert(!IdFormat.isNodeId(GraphNodeType.Venue, "openalex:Sabc"))
    assert(!IdFormat.isNodeId(GraphNodeType.Venue, "openalex:S"))
    assert(!IdFormat.isNodeId(GraphNodeType.Venue, "venue-v1:xyz"))
    assert(!IdFormat.isNodeId(GraphNodeType.Venue, "-venue:x"))
    assert(!IdFormat.isNodeId(GraphNodeType.Institution, "ror:abc"))
    assert(!IdFormat.isNodeId(GraphNodeType.Institution, "ror:0EXMPL000"))
    assert(!IdFormat.isNodeId(GraphNodeType.Institution, "ror:0exmpl0000"))
    assert(!IdFormat.isNodeId(GraphNodeType.Institution, "openalex:I"))
    assert(!IdFormat.isNodeId(GraphNodeType.Topic, "openalex:T1x"))
    assert(IdFormat.isNodeId(GraphNodeType.Institution, "ror:05gq02987"))
  }

  test("a namespace that names a venue, institution, or topic is not a work namespace") {
    assert(!IdFormat.isWorkId("dblp-venue:conf/example"))
    assert(!IdFormat.isWorkId("x-institution:abc"))
    assert(!IdFormat.isWorkId("x-topic:abc"))
    assert(!IdFormat.isWorkId("ror:02mhbdp94"))
    assertEquals(codeOf(StableIds.workId("ror", "02mhbdp94")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("dblp-venue", "conf/x")), MALFORMED_ID)
  }

  test("venue, institution, topic, and affiliation fields reject IDs of another kind") {
    assertEquals(
      violationCodes(venue.copy(venueId = "openalex:A123")),
      Set(MALFORMED_ID)
    )
    assertEquals(violationCodes(venue.copy(venueId = M0)), Set(MALFORMED_ID))
    assertEquals(violationCodes(institution.copy(institutionId = "openalex:S1")), Set(MALFORMED_ID))
    assertEquals(violationCodes(institution.copy(institutionId = B)), Set(MALFORMED_ID))
    assertEquals(violationCodes(topic.copy(topicId = "doi:10.1234/x")), Set(MALFORMED_ID))
    assertEquals(violationCodes(topic.copy(parentTopicId = Some(A))), Set(MALFORMED_ID))
    assertEquals(violationCodes(work.copy(venueId = Some("openalex:I456"))), Set(MALFORMED_ID))
    assertEquals(
      violationCodes(researcher.copy(affiliationIds = Vector("openalex:S1"))),
      Set(MALFORMED_ID)
    )
    assertEquals(
      violationCodes(node.copy(nodeType = GraphNodeType.Venue, nodeId = A)),
      Set(MALFORMED_ID)
    )
    assertEquals(violationCodes(venue), Set.empty[ViolationCode])
    assertEquals(violationCodes(institution), Set.empty[ViolationCode])
    assertEquals(
      violationCodes(topic.copy(parentTopicId = Some("openalex:T1"))),
      Set.empty[ViolationCode]
    )
  }

  test("match decision ends must be known node IDs") {
    assertEquals(violationCodes(decision.copy(sourceId = "garbage")), Set(MALFORMED_ID))
    assertEquals(violationCodes(decision.copy(targetId = "has space:x")), Set(MALFORMED_ID))
    assertEquals(violationCodes(decision.copy(targetId = CoauthorEdgeId)), Set(MALFORMED_ID))
    assertEquals(violationCodes(decision.copy(sourceId = "")), Set(INVALID_VALUE))
    assertEquals(violationCodes(decision.copy(targetId = " ")), Set(INVALID_VALUE))
    assertEquals(
      violationCodes(decision.copy(sourceId = W, targetId = "openalex:W1")),
      Set.empty[ViolationCode]
    )
    assertEquals(
      violationCodes(decision.copy(sourceId = M0, targetId = A)),
      Set.empty[ViolationCode]
    )
  }

  // ---- decision D2: the OpenAlex topic hierarchy levels (subfield, field, domain) --------------

  private val hierarchy =
    Vector("openalex:subfields/1708", "openalex:fields/17", "openalex:domains/3")

  test("hierarchy levels are topic IDs, and only topic IDs") {
    hierarchy.foreach { id =>
      assert(IdFormat.isTopicId(id), id)
      assert(IdFormat.isNodeId(GraphNodeType.Topic, id), id)
      assert(!IdFormat.isVenueId(id), id)
      assert(!IdFormat.isInstitutionId(id), id)
      assert(!IdFormat.isResearcherId(id), id)
      assert(!IdFormat.isWorkId(id), id)
      assert(!IdFormat.isMentionId(id), id)
      assertEquals(GraphNodeType.values.count(IdFormat.isNodeId(_, id)), 1, id)
    }
  }

  test("the slash in a hierarchy ID is accepted by the canonical percent-encoding rule") {
    hierarchy.foreach(id => assert(Percent.isCanonical(id.stripPrefix("openalex:")), id))
    assert(!IdFormat.isTopicId("openalex:subfields%2F1708"))
  }

  test("a Topic node and Topic.parentTopicId can hold a hierarchy level") {
    hierarchy.foreach { id =>
      assertEquals(violationCodes(topic.copy(topicId = id)), Set.empty[ViolationCode])
      assertEquals(violationCodes(topic.copy(parentTopicId = Some(id))), Set.empty[ViolationCode])
      assertEquals(
        violationCodes(node.copy(nodeId = id, nodeType = GraphNodeType.Topic)),
        Set.empty[ViolationCode]
      )
    }
    // The real parent chain of T10904: topic, subfield, field, domain.
    assertEquals(
      violationCodes(
        topic.copy(topicId = "openalex:T10904", parentTopicId = Some("openalex:subfields/1708"))
      ),
      Set.empty[ViolationCode]
    )
  }

  test("a hierarchy level is rejected where another kind is required") {
    def malformedAt[T](value: T, path: String, id: String)(using v: Validator[T]): Unit =
      assert(
        v.validate(value).exists(x => x.code == MALFORMED_ID && x.path == path),
        s"$id should be MALFORMED_ID at $path"
      )
    hierarchy.foreach { id =>
      malformedAt(venue.copy(venueId = id), "venueId", id)
      malformedAt(institution.copy(institutionId = id), "institutionId", id)
      malformedAt(researcher.copy(researcherId = id), "researcherId", id)
      malformedAt(work.copy(workId = id), "workId", id)
      malformedAt(work.copy(venueId = Some(id)), "venueId", id)
      malformedAt(researcher.copy(affiliationIds = Vector(id)), "affiliationIds[0]", id)
      malformedAt(node.copy(nodeId = id, nodeType = GraphNodeType.Researcher), "nodeId", id)
    }
  }

  test(
    "OpenAlex concepts, keywords, publishers, and malformed levels are out of scope and rejected"
  ) {
    // Open question (recorded in IdFormat): concepts (C<digits>, bare numbers in x_concepts),
    // keywords, and publishers (P<digits>) have no grammar here.
    Seq(
      "openalex:C41008148",
      "openalex:41008148",
      "openalex:concepts/C41008148",
      "openalex:keywords/embedded-system-design",
      "openalex:P4310319798",
      "openalex:publishers/P4310319798",
      "openalex:subfields/",
      "openalex:subfields/abc",
      "openalex:subfields/17x",
      "openalex:subfield/1708",
      "openalex:Subfields/1708",
      "openalex:fields/17/",
      "openalex:fields//17",
      "openalex:domains/-3",
      "openalex:domains/1234567890123456",
      "openalex:topics/1"
    ).foreach { id =>
      assert(!IdFormat.isTopicId(id), id)
      assert(!IdFormat.isAnyNodeId(id), id)
    }
  }

  test("openAlexTopicId strips the URL prefix and accepts topics and hierarchy levels") {
    Seq(
      "T10904" -> "openalex:T10904",
      "https://openalex.org/T10904" -> "openalex:T10904",
      "http://openalex.org/T10904" -> "openalex:T10904",
      "https://openalex.org/subfields/1708" -> "openalex:subfields/1708",
      "https://openalex.org/fields/17" -> "openalex:fields/17",
      "https://openalex.org/domains/3" -> "openalex:domains/3",
      "  HTTPS://OPENALEX.ORG/domains/3 " -> "openalex:domains/3",
      "subfields/1708" -> "openalex:subfields/1708"
    ).foreach((raw, expected) => assertEquals(ok(StableIds.openAlexTopicId(raw)), expected, raw))
  }

  test("openAlexTopicId rejects concepts, keywords, publishers, other kinds, and malformed input") {
    Seq(
      "https://openalex.org/C41008148",
      "C41008148",
      "41008148",
      "https://openalex.org/keywords/embedded-system-design",
      "https://openalex.org/P4310319798",
      "https://openalex.org/A5110371381",
      "https://openalex.org/W2040559498",
      "https://openalex.org/subfields/",
      "https://openalex.org/subfields/1708/",
      "https://openalex.org/subfields/x",
      "",
      "   "
    ).foreach(raw => assertEquals(codeOf(StableIds.openAlexTopicId(raw)), MALFORMED_ID, raw))
    assertEquals(codeOf(StableIds.openAlexTopicId(null)), MALFORMED_ID)
  }

  private def violationCodes[T](value: T)(using v: Validator[T]): Set[ViolationCode] =
    v.validate(value).map(_.code).toSet
}
