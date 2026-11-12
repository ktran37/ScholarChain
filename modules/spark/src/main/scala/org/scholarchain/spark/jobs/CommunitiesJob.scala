package org.scholarchain.spark.jobs

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.core.config.BridgeConfig
import org.scholarchain.spark.*

/** The label update rule of one label-propagation round. */
enum LabelRule {

  /** Shipped: adopt the best neighbour label only when it is SMALLER than the current label. Labels
    * only decrease, so the run always reaches a fixed point.
    */
  case Monotone

  /** Plain synchronous label propagation: always adopt the best neighbour label. It oscillates on
    * bipartite structures (every isolated coauthor pair swaps labels each round); kept to show it.
    */
  case Plain
}

final case class CommunitiesOutput(
    memberships: RDD[CommunityMembership],
    records: RDD[CommunityRecord],
    crossEdges: RDD[CrossCommunityEdge],
    communityOf: RDD[((Int, String), String)],
    parameters: Map[Int, AlgorithmParameters],
    outcomes: Map[Int, IterationOutcome]
)

/** Job 6: communities by weighted synchronous label propagation.
  *
  * Round: every node sums the `jointPublicationCount` of its edges per neighbour label
  * (`adjacency.join(labels)`, narrow; `reduceByKey` by `((window, node), label)`, shuffle), picks
  * the label with the largest sum, ties broken by the smallest label (deterministic), and with the
  * shipped `Monotone` rule moves to it only when it is smaller than its current label. An isolated
  * node keeps its own label. `iterations.labelPropagation` caps the run; non-convergence is
  * recorded in every `CommunityRecord.algorithm` and published, never hidden. A community is the
  * set of nodes with one label in one window; its anchor is its smallest member and
  * `communityId = StableIds.communityId(window, policyVersion, algorithm name, anchor)`, so IDs of
  * two windows are never equal (see job 9 for the overlap matching).
  *
  * Limitation of the monotone rule: a label can spread only to nodes with larger IDs, so a
  * community whose members all have large IDs cannot absorb a node with a smaller ID even when the
  * majority of its neighbours hold that label. Communities therefore depend on the ID order and are
  * a structural summary, not a validated grouping.
  */
object CommunitiesJob {

  val Job = "communities"

  def run(
      ctx: RunContext,
      g: WindowGraph,
      ledger: Ledger,
      rule: LabelRule = LabelRule.Monotone
  ): CommunitiesOutput = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val max = ctx.settings.iterations.labelPropagation
    val name =
      if (rule == LabelRule.Monotone) SparkVersions.Communities
      else SparkVersions.PlainLabelPropagation
    val monotone = rule == LabelRule.Monotone
    val (labels, outcomes) = Iterate.fixedPoint[String](
      ctx,
      ledger,
      Job,
      g.nodes.map(n => (n, n._2)),
      max,
      cur => {
        val best = g.adjacency
          .join(cur, part)
          .map { case ((w, _), ((v, weight), label)) => (((w, v), label), weight) }
          .reduceByKey(part, _ + _)
          .map { case ((k, label), sum) => (k, (label, sum)) }
          .reduceByKey(
            part,
            (a, b) => if (a._2 > b._2 || (a._2 == b._2 && a._1.compareTo(b._1) < 0)) a else b
          )
        cur.leftOuterJoin(best, part).mapValues {
          case (c, None)                                                    => c
          case (c, Some((label, _))) if !monotone || label.compareTo(c) < 0 => label
          case (c, _)                                                       => c
        }
      }
    )
    val params = outcomes.map((w, o) => w -> Iterate.parameters(name, max, o))
    val provenance = (schema: SchemaVersion, key: String) =>
      ctx.derivedProvenance(
        schema,
        key,
        "researcher-nodes,coauthor-edges",
        SparkVersions.GraphAnalyticsRule
      )

    // ---- communities: (window, label) -> anchor, size, ID (shuffle: (window, label)) ---------
    val groups = labels
      .map { case ((w, r), label) => ((w, label), (r, 1L)) }
      .reduceByKey(part, (a, b) => (Iterate.minId(a._1, b._1), a._2 + b._2))
      .mapValues { case (anchor, size) =>
        (anchor, size)
      }
      .map { case ((w, label), (anchor, size)) =>
        (
          (w, label),
          (StableIds.communityId(windows(w), policy, name, anchor).toOption.get, anchor, size)
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val communityOf = labels
      .map { case ((w, r), label) => ((w, label), r) }
      .join(groups, part)
      .map { case ((w, _), (r, (id, _, size))) => ((w, r), (id, size)) }
      .partitionBy(part)
      .persist(StorageLevel.MEMORY_AND_DISK)
    val memberships = communityOf.map { case ((w, r), (id, size)) =>
      CommunityMembership(
        r,
        windows(w),
        policy,
        id,
        size,
        provenance(SchemaVersions.CommunityMembership, s"$r@${windows(w).label}")
      )
    }

    // ---- edges with both endpoint communities (shuffle: (window, A), then (window, B)) -------
    val idx = g.windowIndex
    val edgeCommunities = g.edges
      .map(e => ((idx(e.window), e.researcherA), e))
      .join(communityOf, part)
      .map { case ((w, _), (e, (ca, _))) => ((w, e.researcherB), (e, ca)) }
      .join(communityOf, part)
      .map { case (_, ((e, ca), (cb, _))) => (e, ca, cb) }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val crossEdges = edgeCommunities.flatMap { (e, ca, cb) =>
      if (ca == cb) None
      else
        Some(
          CrossCommunityEdge(
            e.edgeId,
            e.researcherA,
            e.researcherB,
            e.window,
            policy,
            ca,
            cb,
            e.jointPublicationCount,
            provenance(SchemaVersions.CrossCommunityEdge, e.edgeId)
          )
        )
    }
    val edgeTallies = edgeCommunities
      .flatMap { (_, ca, cb) =>
        if (ca == cb) Seq((ca, (1L, 0L))) else Seq((ca, (0L, 1L)), (cb, (0L, 1L)))
      }
      .reduceByKey(part, (a, b) => (a._1 + b._1, a._2 + b._2))
    val records = groups
      .map { case ((w, _), (id, anchor, size)) => (id, (w, anchor, size)) }
      .leftOuterJoin(edgeTallies, part)
      .map { case (id, ((w, anchor, size), t)) =>
        val (internal, cross) = t.getOrElse((0L, 0L))
        CommunityRecord(
          id,
          windows(w),
          policy,
          params(w),
          anchor,
          size,
          internal,
          cross,
          provenance(SchemaVersions.CommunityRecord, id)
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)

    windows.indices.foreach { w =>
      val l = windows(w).label
      ledger.counter(Job, s"iterations/$l", outcomes(w).iterationsRun.toLong)
      ledger.counter(Job, s"converged/$l", if (outcomes(w).converged) 1L else 0L)
      ledger.counter(Job, s"changedInLastRound/$l", outcomes(w).changedInLastRound)
    }
    val sizeBuckets = (n: Long) => Buckets.of(n)
    ledger
      .countByKey(
        Job,
        records.map(c => s"communitySize/${c.window.label}/${sizeBuckets(c.communitySize)}"),
        "community size distribution per window"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger
      .countByKey(Job, records.map(c => s"communities/${c.window.label}"), "communities per window")
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.counter(
      Job,
      "crossCommunityEdges",
      ledger.count(Job, crossEdges, "cross-community edges")
    )
    ledger.invariant(
      Job,
      "community record and cross-community edge valid",
      records
        .flatMap(c =>
          if (CommunityRecord.validator.validate(c).isEmpty) None else Some(c.communityId)
        )
        .union(
          crossEdges.flatMap(e =>
            if (CrossCommunityEdge.validator.validate(e).isEmpty) None else Some(e.edgeId)
          )
        )
    )
    CommunitiesOutput(
      memberships,
      records,
      crossEdges,
      communityOf.mapValues(_._1),
      params,
      outcomes
    )
  }
}

final case class BridgesOutput(
    records: RDD[BridgeRecord],
    betweenness: Map[Int, AlgorithmParameters]
)

/** Job 7: bridge measures per researcher and window (`bridge-measures/1`).
  *
  * Exact, given the job 6 communities (one `reduceByKey` of `((window, node, neighbour community),
  * 1)` and one `groupByKey` by `(window, node)`, bounded by the distinct neighbour communities):
  *   - `degree`: distinct coauthors (`C_r`);
  *   - `crossCommunityDegree`: coauthors in another community than the researcher's own;
  *   - `otherCommunitiesTouched`: distinct other communities among the coauthors;
  *   - `participationCoefficient = 1 - sum_s (k_s / k)^2`, UNWEIGHTED: `k_s` is the number of
  *     coauthors in community `s` (including the researcher's own), `k = degree`. `None` when
  *     `degree = 0`. Joint-publication weights are deliberately not used, so a single prolific
  *     collaborator does not dominate.
  *
  * Optional (only when `config-v1` `bridge.algorithm` is `approxBetweenness`):
  * `sampledBetweenness`, Brandes dependencies from `bridge.sampleSize` sources per window, chosen
  * by the seeded rank `hash(bridge.randomSeed, window, researcher)`, BFS depth capped by
  * `bridge.maxIterations`, scaled by `n / k / 2` (undirected). It is an unbiased estimate of total
  * betweenness only when the BFS is not truncated; its sampling error is of order `1 / sqrt(k)`
  * relative and is NOT reported per researcher. It equals exact (total, unnormalised) betweenness
  * only when every node of the window is a source (`k = n`) and no BFS was truncated
  * (`betweennessAlgorithm.converged = true`); otherwise it is an estimate.
  *
  * Limitations: all measures depend on the community assignment (job 6), which depends on the ID
  * order and on resolution; a researcher split into several unmerged nodes has its bridge role
  * split too.
  */
object BridgesJob {

  val Job = "bridges"

  def run(
      ctx: RunContext,
      g: WindowGraph,
      communities: CommunitiesOutput,
      bridge: BridgeConfig,
      ledger: Ledger
  ): BridgesOutput = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val comm = communities.communityOf
    val params = communities.parameters
    val neighbourCommunities = g.adjacency
      .map { case ((w, u), (v, _)) => ((w, v), u) }
      .join(comm, part)
      .map { case ((w, _), (u, c)) => ((w, u, c), 1L) }
      .reduceByKey(part, _ + _)
      .map { case ((w, u, c), n) => ((w, u), (c, n)) }
      .groupByKey(part)
    val (betweenness, betweennessParams) =
      if (bridge.algorithm == "approxBetweenness") {
        val (b, p) = SampledBfs.betweenness(ctx, g, bridge, ledger)
        (Some(b), p)
      } else {
        ledger.counter(Job, s"betweennessNotComputed/${bridge.algorithm}", 1L)
        (None, Map.empty[Int, AlgorithmParameters])
      }
    val base = comm.leftOuterJoin(neighbourCommunities, part)
    val withB = betweenness match {
      case Some(b) =>
        base.leftOuterJoin(b, part).mapValues { case ((own, ns), x) =>
          (own, ns, Some(x.getOrElse(0.0)))
        }
      case None => base.mapValues { case (own, ns) => (own, ns, Option.empty[Double]) }
    }
    val records = withB
      .map { case ((w, r), (own, ns, b)) =>
        val counts = ns.map(_.toVector).getOrElse(Vector.empty)
        val k = counts.map(_._2).sum
        val other = counts.filter(_._1 != own)
        val pc =
          // 1 - sum(k_s^2) / k^2 with exact integer sums and one division: independent of the order of
          // the neighbour communities (repair R2)
          if (k == 0) None
          else Some(1.0 - counts.map((_, n) => n * n).sum.toDouble / (k * k).toDouble)
        BridgeRecord(
          r,
          windows(w),
          policy,
          own,
          params(w),
          k,
          other.map(_._2).sum,
          other.size.toLong,
          pc,
          b,
          b.map(_ => betweennessParams(w)),
          SparkVersions.BridgeMeasures,
          ctx.derivedProvenance(
            SchemaVersions.BridgeRecord,
            s"$r@${windows(w).label}",
            "coauthor-edges,communities",
            SparkVersions.GraphAnalyticsRule
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    ledger
      .countByKey(
        Job,
        records
          .filter(_.crossCommunityDegree > 0)
          .map(b => s"bridgingResearchers/${b.window.label}"),
        "researchers with a cross-community coauthor per window"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    ledger.invariant(
      Job,
      "bridge record valid (cross <= degree, PC <= 1 - 1/n, PC absent iff degree 0)",
      records.flatMap(b =>
        if (BridgeRecord.validator.validate(b).isEmpty) None
        else Some(s"${b.researcherId}@${b.window.label}")
      )
    )
    BridgesOutput(records, betweennessParams)
  }
}
