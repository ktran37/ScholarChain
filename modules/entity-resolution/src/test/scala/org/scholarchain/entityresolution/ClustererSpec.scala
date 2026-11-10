package org.scholarchain.entityresolution

import org.scholarchain.core.IdentifierKind
import org.scholarchain.entityresolution.cluster.*
import org.scholarchain.entityresolution.ids.IdentifierSet

class ClustererSpec extends munit.FunSuite {

  private def orcid(s: String) = IdentifierSet.parse(Seq(IdentifierKind.ORCID -> s))
  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"

  private def item(id: String, ids: IdentifierSet = IdentifierSet.empty) = ClusterItem(id, ids)
  private def edge(a: String, b: String, score: Double = 0.9, exact: Boolean = false) =
    AcceptedEdge(a, b, "rd-" + a + b, if (exact) 0 else 1, score)

  test("accepted pairs form transitive clusters; unlinked items stay singletons") {
    val r = Clusterer.build(
      Vector(item("a"), item("b"), item("c"), item("d")),
      Vector(edge("a", "b"), edge("b", "c")),
      maxClusterSize = 10
    )
    assertEquals(r.members("a"), Vector("a", "b", "c"))
    assertEquals(r.clusterOf("c"), "a")
    assertEquals(r.clusterOf("d"), "d")
    assertEquals(r.conflicts, Vector.empty[ChainConflict])
  }

  test("a chain of individually accepted pairs cannot merge two different ORCIDs") {
    // a(O1) ~ x ~ b(O2): both pairs were accepted pairwise
    val r = Clusterer.build(
      Vector(item("a", orcid(O1)), item("x"), item("b", orcid(O2))),
      Vector(edge("a", "x", 0.95), edge("x", "b", 0.90)),
      10
    )
    assertNotEquals(r.clusterOf("a"), r.clusterOf("b"))
    assertEquals(r.conflicts.size, 1)
    val c = r.conflicts.head
    assertEquals(Set(c.edge.left, c.edge.right), Set("x", "b"))
    assertEquals(c.kinds, Vector(IdentifierKind.ORCID))
    // the first-processed edge (higher score) won; x stays with a
    assertEquals(r.clusterOf("x"), r.clusterOf("a"))
  }

  test("exact-ID edges are processed before probabilistic ones, so ids win over scores") {
    val r = Clusterer.build(
      Vector(item("a", orcid(O1)), item("x", orcid(O1)), item("b", orcid(O2))),
      Vector(edge("x", "b", 0.99), edge("a", "x", 0.6, exact = true)),
      10
    )
    assertEquals(r.clusterOf("a"), r.clusterOf("x"))
    assertNotEquals(r.clusterOf("x"), r.clusterOf("b"))
    assertEquals(r.conflicts.map(c => (c.edge.left, c.edge.right)), Vector(("x", "b")))
  }

  test("result does not depend on the order of the input edges") {
    val items = Vector(item("a", orcid(O1)), item("x"), item("y"), item("b", orcid(O2)))
    val edges =
      Vector(edge("a", "x", 0.9), edge("x", "y", 0.8), edge("y", "b", 0.8), edge("x", "b", 0.7))
    val r1 = Clusterer.build(items, edges, 10)
    val r2 = Clusterer.build(items.reverse, edges.reverse, 10)
    assertEquals(r1.clusterOf, r2.clusterOf)
    assertEquals(r1.conflicts, r2.conflicts)
  }

  test("equal scores are broken by the pair ids, not by input order") {
    val items = Vector(item("a", orcid(O1)), item("m"), item("z", orcid(O2)))
    val e1 = edge("a", "m", 0.9)
    val e2 = edge("m", "z", 0.9)
    val r1 = Clusterer.build(items, Vector(e1, e2), 10)
    val r2 = Clusterer.build(items, Vector(e2, e1), 10)
    assertEquals(r1.clusterOf, r2.clusterOf)
    assertEquals(r1.clusterOf("m"), r1.clusterOf("a")) // (a,m) sorts before (m,z)
  }

  test("a mention with two different ORCIDs is never merged") {
    val two = IdentifierSet.parse(Seq(IdentifierKind.ORCID -> O1, IdentifierKind.ORCID -> O2))
    val r =
      Clusterer.build(Vector(item("a", two), item("b", orcid(O1))), Vector(edge("a", "b")), 10)
    assertNotEquals(r.clusterOf("a"), r.clusterOf("b"))
    assertEquals(r.conflicts.size, 1)
  }

  test("cluster ids sets accumulate: a later member cannot contradict an earlier id") {
    val r = Clusterer.build(
      Vector(item("a", orcid(O1)), item("b"), item("c", orcid(O2)), item("d")),
      Vector(edge("a", "b", 0.95), edge("b", "d", 0.94), edge("d", "c", 0.93)),
      10
    )
    assertEquals(r.members(r.clusterOf("a")), Vector("a", "b", "d"))
    assertEquals(r.members(r.clusterOf("c")), Vector("c"))
  }

  test("work identifiers with different DOIs also block a chain") {
    val d1 = IdentifierSet.parse(Seq(IdentifierKind.DOI -> "10.1000/a"))
    val d2 = IdentifierSet.parse(Seq(IdentifierKind.DOI -> "10.1000/b"))
    val r = Clusterer.build(
      Vector(item("a", d1), item("x"), item("b", d2)),
      Vector(edge("a", "x"), edge("x", "b")),
      10
    )
    assertNotEquals(r.clusterOf("a"), r.clusterOf("b"))
    assertEquals(r.conflicts.head.kinds, Vector(IdentifierKind.DOI))
  }

  test("maximum cluster size is enforced with an explicit refusal list") {
    val ids = (1 to 6).map(i => item(f"n$i%02d")).toVector
    val edges = (1 until 6).map(i => edge(f"n$i%02d", f"n${i + 1}%02d", 0.9 - i * 0.01)).toVector
    val r = Clusterer.build(ids, edges, maxClusterSize = 3)
    assert(r.members.values.forall(_.size <= 3))
    assert(r.sizeRefused.nonEmpty)
    assertEquals(r.counters("clusterMergesRefusedSize"), r.sizeRefused.size.toLong)
    assertEquals(r.counters("clusterMergesPerformed") + r.sizeRefused.size, edges.size.toLong)
  }

  test("counters account for every edge") {
    val r = Clusterer.build(
      Vector(item("a", orcid(O1)), item("b", orcid(O2)), item("c")),
      Vector(edge("a", "c"), edge("c", "b"), edge("a", "c", 0.5)),
      10
    )
    val c = r.counters
    assertEquals(
      c("clusterMergesPerformed") + c("clusterMergesRefusedConflict") + c(
        "clusterMergesRefusedSize"
      ) + c("clusterEdgesRedundant"),
      3L
    )
  }

  test("an edge naming an unknown item is rejected, not silently dropped") {
    val r = Clusterer.build(Vector(item("a")), Vector(edge("a", "ghost")), 10)
    assertEquals(r.counters("clusterEdgesUnknownItem"), 1L)
    assertEquals(r.clusterOf("a"), "a")
  }

  test("must-not-link: a rejected pair inside one cluster is reported") {
    val r = Clusterer.build(
      Vector(item("a"), item("b"), item("c")),
      Vector(edge("a", "b"), edge("b", "c")),
      10,
      rejectedPairs = Vector(("a", "c"))
    )
    assertEquals(r.negativeEdgesInCluster, Vector(("a", "c")))
  }

  test("large input stays linear: 20000 items in chains of 10") {
    val items = (0 until 20000).map(i => item(f"i$i%06d")).toVector
    val edges =
      (0 until 20000).filter(_ % 10 != 9).map(i => edge(f"i$i%06d", f"i${i + 1}%06d")).toVector
    val t0 = System.nanoTime()
    val r = Clusterer.build(items, edges, 100)
    assertEquals(r.members.size, 2000)
    assert((System.nanoTime() - t0) / 1e9 < 20.0)
  }
}
