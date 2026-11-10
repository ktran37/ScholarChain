package org.scholarchain.entityresolution.cluster

import scala.collection.mutable

import org.scholarchain.core.{IdentifierKind, ResolutionPath}
import org.scholarchain.entityresolution.ids.{IdRules, IdentifierSet}

/** An element to cluster (a mention for RESEARCHER_IDENTITY, a work record for WORK) with the exact
  * identifiers of the task's namespace.
  *
  * @param recordKey
  *   the source record the item was taken from, when it has one. Two items with the same record key
  *   are different positions of one author list and can never share a cluster (hard cannot-link,
  *   F3).
  */
final case class ClusterItem(id: String, ids: IdentifierSet, recordKey: Option[String] = None)

/** A hard cannot-link between two items (for example a REJECTED decision of a deterministic hard
  * rule): no merge may put both in one cluster, directly or through a chain.
  */
final case class CannotLink(left: String, right: String, reason: String)

/** A merge refused because it would put a cannot-link pair (or two positions of one source record)
  * into one cluster. The pairwise decision stays ACCEPTED; the clusters stay separate and the edge
  * becomes a review item.
  */
final case class CannotLinkRefusal(edge: AcceptedEdge, reasons: Vector[String])

/** Merge priority of an accepted edge by decision path (F11). Identifier evidence first, other rule
  * and score based edges next, LLM-accepted edges last: a model verdict can never pre-empt an
  * identifier, a deterministic rule or a calibrated score on a contested chain.
  */
object EdgePriority {
  val Exact = 0
  val Standard = 1
  val Llm = 2
  def of(path: ResolutionPath): Int = path match {
    case ResolutionPath.EXACT_IDENTIFIER => Exact
    case ResolutionPath.LLM_ADJUDICATED  => Llm
    case _                               => Standard
  }
}

/** A pairwise ACCEPTED decision as a merge request.
  *
  * @param priority
  *   see `EdgePriority`: 0 exact-identifier accepts, 1 rules and scores, 2 LLM accepts; identifier
  *   evidence is merged first, so a high score can never pre-empt an identifier
  */
final case class AcceptedEdge(
    left: String,
    right: String,
    decisionId: String,
    priority: Int,
    score: Double
)

/** A merge that was refused because the two clusters (or one item) carry incompatible authoritative
  * identifiers. The pair becomes a CONFLICT output and the clusters stay separate.
  */
final case class ChainConflict(edge: AcceptedEdge, kinds: Vector[IdentifierKind], reason: String)

final case class ClusterResult(
    clusterOf: Map[String, String],
    members: Map[String, Vector[String]],
    conflicts: Vector[ChainConflict],
    sizeRefused: Vector[AcceptedEdge],
    cannotLinkRefused: Vector[CannotLinkRefusal],
    negativeEdgesInCluster: Vector[(String, String)],
    counters: Map[String, Long]
)

/** Transitive clustering with conflict safety.
  *
  * Accepted edges are processed in a fixed order (priority, then score descending, then the pair of
  * ids ascending), so the result does not depend on input order. Before two clusters merge their
  * authoritative identifier sets are compared per kind: if both clusters have values of a kind and
  * the sets are disjoint, the merge is REFUSED and recorded as a `ChainConflict`; an item that
  * carries two different values of one authoritative kind is never merged at all. DOI exception (as
  * in `IdRules` and the core link validator): one `10.48550/arxiv.` preprint DOI and one other DOI
  * may sit in one cluster; a second publisher DOI, or a second preprint DOI, is a conflict. Hard
  * cannot-links (same source record, or a supplied `CannotLink`) refuse a merge that would join
  * them, directly or transitively (F3). The cluster id is the smallest member id. The maximum
  * cluster size is enforced; a merge that would exceed it is refused and listed in `sizeRefused`.
  * Every edge is counted exactly once: `clusterMergesPerformed + clusterMergesRefusedConflict +
  * clusterMergesRefusedSize + clusterMergesRefusedCannotLink + clusterEdgesRedundant +
  * clusterEdgesUnknownItem = edges`.
  */
object Clusterer {

  private final class Node(
      var parent: String,
      var size: Int,
      var kinds: Map[IdentifierKind, Set[String]],
      var selfKinds: Set[IdentifierKind],
      var members: Set[String],
      var records: Set[String],
      var forbidden: Set[String]
  )

  def build(
      items: Vector[ClusterItem],
      edges: Vector[AcceptedEdge],
      maxClusterSize: Int,
      rejectedPairs: Vector[(String, String)] = Vector.empty,
      cannotLinks: Vector[CannotLink] = Vector.empty
  ): ClusterResult = {
    val nodes = mutable.HashMap.empty[String, Node]
    val partners = mutable.HashMap.empty[String, Vector[(String, String)]]
    cannotLinks.foreach { c =>
      partners(c.left) = partners.getOrElse(c.left, Vector.empty) :+ (c.right -> c.reason)
      partners(c.right) = partners.getOrElse(c.right, Vector.empty) :+ (c.left -> c.reason)
    }
    items.foreach { it =>
      if (!nodes.contains(it.id)) {
        val kinds = IdentifierKind.values.toVector
          .filter(IdRules.isAuthoritative)
          .map(k => k -> it.ids.canonicals(k))
          .filter(_._2.nonEmpty)
          .toMap
        nodes(it.id) = new Node(
          it.id,
          1,
          kinds,
          it.ids.selfConflictKinds.toSet,
          Set(it.id),
          it.recordKey.toSet,
          partners.getOrElse(it.id, Vector.empty).map(_._1).toSet
        )
      }
    }
    def find(x: String): String = {
      var r = x
      while (nodes(r).parent != r) r = nodes(r).parent
      var c = x
      while (nodes(c).parent != r) {
        val n = nodes(c).parent
        nodes(c).parent = r
        c = n
      }
      r
    }

    var performed = 0L
    var refusedConflict = 0L
    var refusedSize = 0L
    var refusedCannotLink = 0L
    var redundant = 0L
    var unknown = 0L
    val conflicts = Vector.newBuilder[ChainConflict]
    val sizeRefused = Vector.newBuilder[AcceptedEdge]
    val cannotRefused = Vector.newBuilder[CannotLinkRefusal]

    val ordered = edges.sortBy(e => (e.priority, -e.score, key(e)))(
      Ordering.Tuple3(
        Ordering.Int,
        Ordering.Double.TotalOrdering,
        Ordering.Tuple2(Ordering.String, Ordering.String)
      )
    )

    ordered.foreach { e =>
      if (!nodes.contains(e.left) || !nodes.contains(e.right)) unknown += 1
      else {
        val ra = find(e.left)
        val rb = find(e.right)
        if (ra == rb) redundant += 1
        else {
          val a = nodes(ra)
          val b = nodes(rb)
          val self = (a.selfKinds ++ b.selfKinds).toVector.sortBy(_.toString)
          val clashing =
            (a.kinds.keySet ++ b.kinds.keySet).toVector.sortBy(_.toString).filter { k =>
              val x = a.kinds.getOrElse(k, Set.empty)
              val y = b.kinds.getOrElse(k, Set.empty)
              x.nonEmpty && y.nonEmpty && kindClash(k, x, y)
            }
          val cannot = cannotLinkReasons(a, b, partners)
          if (self.nonEmpty) {
            refusedConflict += 1
            conflicts += ChainConflict(e, self, "SELF_INCONSISTENT_IDENTIFIERS")
          } else if (clashing.nonEmpty) {
            refusedConflict += 1
            conflicts += ChainConflict(e, clashing, "CHAIN_AUTHORITATIVE_CONFLICT")
          } else if (cannot.nonEmpty) {
            refusedCannotLink += 1
            cannotRefused += CannotLinkRefusal(e, cannot)
          } else if (a.size + b.size > maxClusterSize) {
            refusedSize += 1
            sizeRefused += e
          } else {
            val (root, child) = if (ra.compareTo(rb) < 0) (ra, rb) else (rb, ra)
            val rn = nodes(root)
            val cn = nodes(child)
            cn.parent = root
            rn.size += cn.size
            rn.members = union(rn.members, cn.members)
            rn.records = union(rn.records, cn.records)
            rn.forbidden = union(rn.forbidden, cn.forbidden)
            rn.kinds = (rn.kinds.keySet ++ cn.kinds.keySet).map { k =>
              k -> (rn.kinds.getOrElse(k, Set.empty) ++ cn.kinds.getOrElse(k, Set.empty))
            }.toMap
            performed += 1
          }
        }
      }
    }

    val ids = nodes.keys.toVector.sorted
    val clusterOf = ids.map(i => i -> find(i)).toMap
    val members = ids.groupBy(clusterOf).map((k, v) => k -> v.sorted)
    val negatives = rejectedPairs
      .filter((x, y) =>
        clusterOf.contains(x) && clusterOf.contains(y) && clusterOf(x) == clusterOf(y)
      )
      .sorted
    ClusterResult(
      clusterOf,
      members,
      conflicts.result(),
      sizeRefused.result(),
      cannotRefused.result(),
      negatives,
      Map(
        "clusterMergesPerformed" -> performed,
        "clusterMergesRefusedConflict" -> refusedConflict,
        "clusterMergesRefusedSize" -> refusedSize,
        "clusterMergesRefusedCannotLink" -> refusedCannotLink,
        "clusterEdgesRedundant" -> redundant,
        "clusterEdgesUnknownItem" -> unknown,
        "clusters" -> members.size.toLong,
        "clusterSingletons" -> members.values.count(_.size == 1).toLong
      )
    )
  }

  /** Set union that always adds the smaller set to the larger one (linear in the smaller). */
  private def union(x: Set[String], y: Set[String]): Set[String] =
    if (x.size >= y.size) x ++ y else y ++ x

  /** Authoritative clash of one kind between two clusters' identifier sets. Every kind clashes when
    * the sets are disjoint; DOI follows the preprint exception: the union may hold at most one
    * preprint DOI and at most one other DOI.
    */
  private def kindClash(kind: IdentifierKind, x: Set[String], y: Set[String]): Boolean =
    if (kind == IdentifierKind.DOI) {
      IdRules.doiClash(x, y) // the same helper as the pair rules (id-rules/2)
    } else x.intersect(y).isEmpty

  private def cannotLinkReasons(
      a: Node,
      b: Node,
      partners: mutable.HashMap[String, Vector[(String, String)]]
  ): Vector[String] = {
    val sameRecord = a.records.intersect(b.records).nonEmpty
    val (small, big) = if (a.members.size <= b.members.size) (a, b) else (b, a)
    val hard =
      if (a.forbidden.isEmpty && b.forbidden.isEmpty) Vector.empty[String]
      else
        small.members.toVector.sorted
          .flatMap { m =>
            partners.getOrElse(m, Vector.empty).collect {
              case (p, reason) if big.members.contains(p) => reason
            }
          }
          .distinct
          .sorted
    (if (sameRecord) Vector("SAME_SOURCE_RECORD_DIFFERENT_POSITIONS") else Vector.empty) ++ hard
  }

  private def key(e: AcceptedEdge): (String, String) =
    if (e.left.compareTo(e.right) <= 0) (e.left, e.right) else (e.right, e.left)
}
