package org.scholarchain.entityresolution

import org.scholarchain.core.*
import org.scholarchain.entityresolution.cluster.*
import org.scholarchain.entityresolution.ids.IdentifierSet
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.entityresolution.run.*

/** F13. The documented policy bounds (100,000 pairs, 200,000 items, 200 pairs per item, clusters of
  * at most 500) are exercised at their full size for the clusterer, and the resolver's overflow
  * rules are exercised at the per-item bound. Synthetic ids only.
  */
class ScaleBoundsSpec extends munit.FunSuite {
  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val b = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get.policy.bounds

  test("the shipped policy bounds are the documented ones, for both tasks") {
    for (t <- ResolutionTask.values) {
      val bb = PolicyLoader.load(t).toOption.get.policy.bounds
      assertEquals(
        (bb.maxPairs, bb.maxItems, bb.maxPairsPerItem, bb.maxClusterSize),
        (100000, 200000, 200, 500)
      )
    }
  }

  test(
    "clusterer at the bounds: maxItems items, maxPairs edges, every cluster within maxClusterSize"
  ) {
    val items = (0 until b.maxItems)
      .map(i => ClusterItem(f"i$i%07d", IdentifierSet.empty, Some(f"r${i / 4}%07d")))
      .toVector
    // maxPairs edges: chains of 150 items (149 edges) so that the 500 bound is not reached by size
    // alone, plus the record-key constraint (4 items per record) refusing some merges.
    val edges = (0 until b.maxPairs).map { k =>
      val chain = k / 149
      val pos = k % 149
      val base = chain * 150
      AcceptedEdge(f"i${base + pos}%07d", f"i${base + pos + 1}%07d", s"rd-$k", 1, 0.9)
    }.toVector
    val t0 = System.nanoTime()
    val r = Clusterer.build(items, edges, b.maxClusterSize)
    val secs = (System.nanoTime() - t0) / 1e9
    val c = r.counters
    assertEquals(
      c("clusterMergesPerformed") + c("clusterMergesRefusedConflict") + c(
        "clusterMergesRefusedSize"
      ) +
        c("clusterMergesRefusedCannotLink") + c("clusterEdgesRedundant") + c(
          "clusterEdgesUnknownItem"
        ),
      b.maxPairs.toLong
    )
    assert(r.members.values.forall(_.size <= b.maxClusterSize))
    assertEquals(r.clusterOf.size, b.maxItems)
    assert(c("clusterMergesRefusedCannotLink") > 0, "record keys must have refused some merges")
    println(f"scale: clusterer at bounds took $secs%.1f s, clusters=${c("clusters")}")
    assert(secs < 120, s"took $secs s")
  }

  test("clusterer: one chain of maxPairs+1 items is cut at maxClusterSize, nothing is dropped") {
    val n = b.maxPairs + 1
    val items = (0 until n).map(i => ClusterItem(f"c$i%07d", IdentifierSet.empty)).toVector
    val edges = (0 until n - 1)
      .map(i => AcceptedEdge(f"c$i%07d", f"c${i + 1}%07d", s"rd-$i", 1, 0.9))
      .toVector
    val r = Clusterer.build(items, edges, b.maxClusterSize)
    assert(r.members.values.forall(_.size <= b.maxClusterSize))
    assertEquals(r.members.values.map(_.size).sum, n)
    assert(r.sizeRefused.nonEmpty)
    assertEquals(
      r.counters("clusterMergesPerformed") + r.counters("clusterMergesRefusedSize") + r.counters(
        "clusterEdgesRedundant"
      ),
      (n - 1).toLong
    )
  }

  private def mention(rec: String, pos: Int, name: String) =
    s"""{"ref":"OPENALEX:$rec#$pos","source":"OPENALEX","sourcePath":"p","sourceRecordId":"$rec","locator":"l","position":$pos,"ordinal":${pos - 1},"rawName":"$name","rawOrcid":null,"orcid":null,"sourceAuthorId":null,"affiliations":[],"work":{"workKey":"rec:$rec","doi":null,"title":"T","year":2020,"venue":"V","authorCount":3},"coauthors":[]}"""

  test(
    "resolver: a hub paired with more than maxPairsPerItem others overflows PER_ITEM_LIMIT, counted"
  ) {
    val hub = mention("W1", 1, "Alice Smith")
    val n = b.maxPairsPerItem + 5
    val lines = (0 until n).map { i =>
      val other = mention(s"W${i + 2}", 1, "Alice Smith")
      s"""{"schemaVersion":"review-queue-v1","pairId":"pair-$i","task":"RESEARCHER_IDENTITY","sideA":$hub,"sideB":$other}"""
    }
    val out = Resolver
      .run(ResolveInput(lines.mkString("\n") + "\n", "q", "sha256:x", "2026-11-06T00:00:00Z", None))
      .fold(e => fail(e), identity)
    val c = out.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals(c.overflow, 5L)
    assert(out.overflow.forall(_.reason == "PER_ITEM_LIMIT"))
    assertEquals(
      c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid,
      c.input
    )
    assertEquals(c.input, n.toLong)
  }

  test("resolver: an explicit pair bound overflows PAIR_LIMIT exactly at the bound") {
    val lines = (0 until 60).map { i =>
      s"""{"schemaVersion":"review-queue-v1","pairId":"pair-$i","task":"RESEARCHER_IDENTITY","sideA":${mention(
          s"W${2 * i + 1}",
          1,
          "Alice Smith"
        )},"sideB":${mention(s"W${2 * i + 2}", 1, "Alice Smith")}}"""
    }
    val out = Resolver
      .run(
        ResolveInput(
          lines.mkString("\n") + "\n",
          "q",
          "sha256:x",
          "2026-11-06T00:00:00Z",
          None,
          overrideMaxPairs = Some(40)
        )
      )
      .fold(e => fail(e), identity)
    val c = out.counters(ResolutionTask.RESEARCHER_IDENTITY)
    assertEquals((c.input - c.overflow, c.overflow), (40L, 20L))
    assert(out.overflow.forall(_.reason == "PAIR_LIMIT"))
  }

  test("R4-2: the resolver handles 30,000 disjoint pairs (60,000 mentions) within 15 seconds") {
    // Measured on the development machine: 6.2 s with the id index, 25.2 s with the removed loop; the limit is a generous regression bound for the
    // O(views x decisions) loop that was removed. Not a claim about the 100,000-pair bound.
    val n = 30000
    val lines = (0 until n).map { i =>
      s"""{"schemaVersion":"review-queue-v1","pairId":"pair-$i","task":"RESEARCHER_IDENTITY","sideA":${mention(
          s"W${2 * i + 1}",
          1,
          "Alice Smith"
        )},"sideB":${mention(s"W${2 * i + 2}", 1, "Alice Smith")}}"""
    }
    val t0 = System.nanoTime()
    val out = Resolver
      .run(
        ResolveInput(lines.mkString("\n") + "\n", "q", "sha256:x", "2026-11-06T00:00:00Z", None)
      )
      .fold(e => fail(e), identity)
    val secs = (System.nanoTime() - t0) / 1e9
    println(f"R4-2 measured: $n pairs resolved in $secs%.2f s")
    assertEquals(out.counters(ResolutionTask.RESEARCHER_IDENTITY).input, n.toLong)
    assertEquals(out.links.size, 2 * n)
    assert(secs < 15.0, s"took $secs s")
  }
}
