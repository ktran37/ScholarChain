package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.cluster.*
import org.scholarchain.entityresolution.ids.IdentifierSet
import org.scholarchain.entityresolution.review.{LabelFile}

/** Review round 1 repairs F2, F3, F11, F14 (Clusterer level). Fixtures are synthetic. */
class ClustererRepairSpec extends munit.FunSuite {

  private def doi(s: String) = IdentifierSet.parse(Seq(IdentifierKind.DOI -> s))
  private val Pre = "10.48550/arXiv.2101.00001"
  private val Pre2 = "10.48550/arXiv.2202.00002"
  private val Pub1 = "10.1000/pub.one"
  private val Pub2 = "10.1000/pub.two"

  private def item(
      id: String,
      ids: IdentifierSet = IdentifierSet.empty,
      rec: Option[String] = None
  ) =
    ClusterItem(id, ids, rec)
  private def edge(a: String, b: String, score: Double = 0.9, priority: Int = 1) =
    AcceptedEdge(a, b, "rd-" + a + b, priority, score)

  test("F2: a preprint DOI and a published DOI of one work merge (no chain conflict)") {
    val r = Clusterer.build(
      Vector(item("a", doi(Pre)), item("b", doi(Pub1))),
      Vector(edge("a", "b")),
      10
    )
    assertEquals(r.conflicts, Vector.empty[ChainConflict])
    assertEquals(r.clusterOf("a"), r.clusterOf("b"))
  }

  test("F2: a preprint + published cluster still refuses a second, different published DOI") {
    val r = Clusterer.build(
      Vector(item("a", doi(Pre)), item("b", doi(Pub1)), item("c", doi(Pub2))),
      Vector(edge("a", "b", 0.95), edge("b", "c", 0.9)),
      10
    )
    assertEquals(r.conflicts.size, 1)
    assertEquals(r.conflicts.head.kinds, Vector(IdentifierKind.DOI))
    assertNotEquals(r.clusterOf("b"), r.clusterOf("c"))
  }

  test("F2: two publisher DOIs conflict; two different preprint DOIs conflict at the cluster") {
    val r1 = Clusterer.build(
      Vector(item("a", doi(Pub1)), item("b", doi(Pub2))),
      Vector(edge("a", "b")),
      10
    )
    assertEquals(r1.conflicts.size, 1)
    val r2 = Clusterer.build(
      Vector(item("a", doi(Pre)), item("b", doi(Pre2))),
      Vector(edge("a", "b")),
      10
    )
    assertEquals(r2.conflicts.size, 1)
  }

  test("F2: a merged preprint+published cluster passes the core CanonicalLink validator") {
    val ids = Seq(IdentifierKind.DOI -> Pre, IdentifierKind.DOI -> Pub1)
    val exact = IdentifierSet.parse(ids).valid
    val l = CanonicalLink(
      "cl-" + "0" * 32,
      ResolutionTask.WORK,
      "dblp:x",
      "dblp:x",
      Vector("dblp:x"),
      exact,
      Vector.empty,
      LinkStatus.SINGLETON,
      "p/1",
      Provenance(
        SchemaVersions.CanonicalLink.current,
        SourceType.DERIVED,
        "v",
        "r",
        "i",
        "r",
        "run-" + "0" * 32,
        None,
        Map.empty,
        None
      )
    )
    val vs = summon[Validator[CanonicalLink]].validate(l)
    assert(!vs.exists(_.message.contains("different DOI values")), vs.toString)
  }

  test("F3: items of one source record never share a cluster, even through a chain") {
    val r = Clusterer.build(
      Vector(item("a", rec = Some("R")), item("x"), item("c", rec = Some("R"))),
      Vector(edge("a", "x", 0.95), edge("x", "c", 0.9)),
      10
    )
    assertNotEquals(r.clusterOf("a"), r.clusterOf("c"))
    assertEquals(r.cannotLinkRefused.size, 1)
    assertEquals(r.cannotLinkRefused.head.reasons, Vector("SAME_SOURCE_RECORD_DIFFERENT_POSITIONS"))
    assertEquals(r.counters("clusterMergesRefusedCannotLink"), 1L)
  }

  test("F3: a hard cannot-link pair blocks a transitive merge and names its reason") {
    val r = Clusterer.build(
      Vector(item("a"), item("x"), item("c")),
      Vector(edge("x", "c", 0.99), edge("a", "x", 0.9)),
      10,
      cannotLinks = Vector(CannotLink("a", "c", "RI-D2"))
    )
    assertNotEquals(r.clusterOf("a"), r.clusterOf("c"))
    assertEquals(r.cannotLinkRefused.map(_.reasons), Vector(Vector("RI-D2")))
  }

  test("R5-2: merge priority is applied before score (exact-ID edge with a low score goes first)") {
    // a-x scores 0.99 (priority 1), x-c scores 0.1 but is priority 0; a-c is a hard cannot-link.
    // Priority first: x-c merges, then a-x is refused. A score-only order would do the opposite.
    val ax = edge("a", "x", 0.99, priority = 1)
    val xc = edge("x", "c", 0.1, priority = 0)
    val r = Clusterer.build(
      Vector(item("a"), item("x"), item("c")),
      Vector(ax, xc),
      10,
      cannotLinks = Vector(CannotLink("a", "c", "RI-D2"))
    )
    assertEquals(r.clusterOf("x"), r.clusterOf("c"))
    assertNotEquals(r.clusterOf("a"), r.clusterOf("x"))
    assertEquals(r.cannotLinkRefused.map(_.edge.decisionId), Vector(ax.decisionId))
  }

  test("R5-2: an LLM edge with a HIGHER score loses the contested merge to a deterministic edge") {
    val llm = edge("a", "x", 0.99, priority = 2)
    val det = edge("x", "c", 0.1, priority = 1)
    val r = Clusterer.build(
      Vector(item("a"), item("x"), item("c")),
      Vector(llm, det),
      10,
      cannotLinks = Vector(CannotLink("a", "c", "RI-D2"))
    )
    assertEquals(r.clusterOf("x"), r.clusterOf("c"))
    assertNotEquals(r.clusterOf("a"), r.clusterOf("x"))
    assertEquals(r.cannotLinkRefused.map(_.edge.decisionId), Vector(llm.decisionId))
  }

  test("F3: every edge is still counted exactly once") {
    val edges =
      Vector(edge("a", "x", 0.95), edge("x", "c", 0.9), edge("a", "x", 0.5), edge("q", "z"))
    val r = Clusterer.build(
      Vector(item("a", rec = Some("R")), item("x"), item("c", rec = Some("R"))),
      edges,
      10,
      cannotLinks = Vector(CannotLink("a", "x", "RI-D4")).take(0)
    )
    val c = r.counters
    assertEquals(
      c("clusterMergesPerformed") + c("clusterMergesRefusedConflict") +
        c("clusterMergesRefusedSize") + c("clusterMergesRefusedCannotLink") +
        c("clusterEdgesRedundant") + c("clusterEdgesUnknownItem"),
      edges.size.toLong
    )
  }

  test("F3: the outcome does not depend on edge order") {
    val items = Vector(item("a", rec = Some("R")), item("x"), item("c", rec = Some("R")), item("d"))
    val edges = Vector(edge("a", "x", 0.9), edge("x", "c", 0.9), edge("c", "d", 0.8))
    val r1 = Clusterer.build(items, edges, 10)
    val r2 = Clusterer.build(items.reverse, edges.reverse, 10)
    assertEquals(r1.clusterOf, r2.clusterOf)
    assertEquals(r1.cannotLinkRefused, r2.cannotLinkRefused)
  }

  test("F11: LLM-adjudicated edges have the lowest merge priority") {
    assertEquals(EdgePriority.of(ResolutionPath.EXACT_IDENTIFIER), 0)
    assertEquals(EdgePriority.of(ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC), 1)
    assertEquals(EdgePriority.of(ResolutionPath.PROBABILISTIC), 1)
    assertEquals(EdgePriority.of(ResolutionPath.LLM_ADJUDICATED), 2)
  }

  test("F11: an LLM edge cannot pre-empt a lower-scored non-LLM edge on a contested chain") {
    val O1 = IdentifierSet.parse(Seq(IdentifierKind.ORCID -> "0000-0002-1825-0097"))
    val O2 = IdentifierSet.parse(Seq(IdentifierKind.ORCID -> "0000-0001-5109-3700"))
    val items = Vector(item("a", O1), item("x"), item("b", O2))
    val llm = edge("x", "b", 0.0, priority = 2)
    val det = edge("a", "x", 0.81, priority = 1)
    val r = Clusterer.build(items, Vector(llm, det), 10)
    // the deterministic edge is processed first, so x joins a and the LLM edge is the refused one
    assertEquals(r.clusterOf("x"), r.clusterOf("a"))
    assertEquals(r.conflicts.map(_.edge.decisionId), Vector(llm.decisionId))
  }
}

class ReviewerNameSpec extends munit.FunSuite {
  test("F14: legitimate names that contain a placeholder-like word are not rejected") {
    for (
      who <- Seq(
        "Na Hong",
        "Jane Na",
        "Rosa Model",
        "Kim Auto",
        "Eun-ji Na",
        "Wei System",
        "Na",
        "Auto",
        "System",
        "Model"
      )
    )
      assertEquals(LabelFile.reviewerProblem(who), None, who)
  }
  test("F14: tool, agent and placeholder identities are still rejected") {
    for (
      who <- Seq(
        "claude",
        "Claude Opus",
        "agent-1",
        "entity-resolution-engineer",
        "entity-resolution-review-tool",
        "human",
        "TBD",
        "orchestrator",
        "gpt-4",
        "Entity Resolution",
        "unknown",
        "",
        "  "
      )
    )
      assert(LabelFile.reviewerProblem(who).isDefined, who)
  }
}
