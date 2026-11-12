package org.scholarchain.spark.jobs

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

final case class ComponentsOutput(
    memberships: RDD[ComponentMembership],
    records: RDD[ComponentRecord],
    labels: RDD[((Int, String), String)],
    summaries: Vector[ComponentSummaryRecord],
    outcomes: Map[Int, IterationOutcome],
    dropped: RDD[DropRecord]
)

/** Job 4: connected components by min-label propagation (hash-min).
  *
  * Every node starts with its own ID as label; each round every node takes the smallest label among
  * itself and its neighbours (`adjacency.join(labels)`, narrow; then `reduceByKey` by `(window,
  * researcher)`, the round's one shuffle). The fixed point labels every node with the smallest
  * researcher ID of its component, which is the component anchor:
  * `componentId = StableIds.componentId(window, policyVersion, anchor)`. It needs at most
  * `diameter + 1` rounds; `iterations.components` caps it. A window that has not converged
  * publishes NO component rows (the contract requires convergence); it is an invariant failure.
  */
object ComponentsJob {

  val Job = "components"

  def run(ctx: RunContext, g: WindowGraph, ledger: Ledger): ComponentsOutput = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val max = ctx.settings.iterations.components
    val init = g.nodes.map(n => (n, n._2))
    val (labels, outcomes) = Iterate.fixedPoint[String](
      ctx,
      ledger,
      Job,
      init,
      max,
      cur =>
        cur
          .union(g.adjacency.join(cur, part).map { case ((w, _), ((v, _), label)) =>
            ((w, v), label)
          })
          .reduceByKey(part, Iterate.minId)
    )
    val params = outcomes.map((w, o) => w -> Iterate.parameters(SparkVersions.Components, max, o))
    val convergedWindows = outcomes.filter(_._2.converged).keySet
    val ok = labels
      .filter { case ((w, _), _) => convergedWindows.contains(w) }
      .persist(StorageLevel.MEMORY_AND_DISK)

    val sizes = ok.map { case ((w, _), anchor) => ((w, anchor), 1L) }.reduceByKey(part, _ + _)
    val idx = g.windowIndex
    val edgeCounts = g.edges
      .map(e => ((idx(e.window), e.researcherA), 1L))
      .join(ok, part)
      .map { case ((w, _), (n, anchor)) => ((w, anchor), n) }
      .reduceByKey(part, _ + _)
    val provenance = (schema: SchemaVersion, key: String) =>
      ctx.derivedProvenance(
        schema,
        key,
        "researcher-nodes,coauthor-edges",
        SparkVersions.GraphAnalyticsRule
      )
    val built = sizes
      .leftOuterJoin(edgeCounts, part)
      .map { case ((w, anchor), (size, edgesIn)) =>
        val window = windows(w)
        val id = StableIds.componentId(window, policy, anchor).toOption.get
        (
          (w, anchor),
          (
            id,
            size,
            ComponentRecord(
              id,
              window,
              policy,
              anchor,
              size,
              edgesIn.getOrElse(0L),
              params(w),
              provenance(SchemaVersions.ComponentRecord, id)
            )
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    val records = built.map(_._2._3)
    val memberships = ok
      .map { case ((w, r), anchor) => ((w, anchor), r) }
      .join(built.mapValues(x => (x._1, x._2)), part)
      .map { case ((w, _), (r, (id, size))) =>
        ComponentMembership(
          r,
          windows(w),
          policy,
          id,
          size,
          provenance(SchemaVersions.ComponentMembership, s"$r@${windows(w).label}")
        )
      }
    val invalid = records.flatMap(c =>
      ComponentRecord.validator.validate(c) match {
        case vs if vs.nonEmpty =>
          Some(
            ctx.drops.integrity(
              Job,
              "COMPONENT_INVALID",
              "component",
              c.componentId,
              Drops.describe(vs),
              "researcher-nodes,coauthor-edges"
            )
          )
        case _ => None
      }
    )

    // ---- per-window summary (one small row per window) --------------------------------------
    // From ALL labels, so a window that did not converge still reports what its labels say; the
    // record's `algorithm.converged` tells the reader.
    val allSizes =
      labels.map { case ((w, _), anchor) => ((w, anchor), 1L) }.reduceByKey(part, _ + _)
    val perWindow = allSizes
      .map { case ((w, _), size) => (w, (1L, if (size == 1L) 1L else 0L, size, size)) }
      .reduceByKey(part, (a, b) => (a._1 + b._1, a._2 + b._2, math.max(a._3, b._3), a._4 + b._4))
    val rows = ledger.takeAll(Job, perWindow, "component summary per window").toMap
    val nodesPerWindow =
      ledger.countByKey(Job, g.nodes.map(_._1.toString), "researchers per window")
    val summaries = windows.indices.toVector.map { w =>
      val n = nodesPerWindow.getOrElse(w.toString, 0L)
      val (c, singles, largest, _) = rows.getOrElse(w, (0L, 0L, 0L, 0L))
      ComponentSummaryRecord(
        windows(w),
        policy,
        n,
        c,
        singles,
        largest,
        if (n > 0) Some(largest.toDouble / n) else None,
        params(w),
        provenance(SchemaVersions.ComponentSummaryRecord, s"components@${windows(w).label}")
      )
    }
    summaries.foreach { s =>
      val l = s.window.label
      ledger.counter(Job, s"components/$l", s.components)
      ledger.counter(Job, s"singletons/$l", s.singletons)
      ledger.counter(Job, s"largestComponent/$l", s.largestComponentSize)
      ledger.counter(Job, s"iterations/$l", s.algorithm.iterationsRun.getOrElse(0).toLong)
    }
    ledger.invariantValue(
      Job,
      "components converged within iterations.components",
      outcomes.count(!_._2.converged).toLong,
      outcomes.filter(!_._2.converged).keys.toVector.sorted.map(windows(_).label)
    )
    ledger.invariant(
      Job,
      "component record valid (edgeCount within [n-1, n(n-1)/2])",
      invalid.map(_.recordKey)
    )
    ledger.invariant(
      Job,
      "member count equals componentSize",
      memberships
        .map(m => (m.componentId, 1L))
        .reduceByKey(part, _ + _)
        .join(records.map(c => (c.componentId, c.componentSize)), part)
        .filter { case (_, (a, b)) => a != b }
        .map(_._1)
    )
    ComponentsOutput(memberships, records, ok, summaries, outcomes, invalid)
  }
}

final case class KCoreOutput(records: RDD[CorenessRecord], outcomes: Map[Int, IterationOutcome])

/** Job 8: coreness by the distributed h-index iteration (Montresor, De Pellegrini and Miorandi,
  * "Distributed k-core decomposition", 2013).
  *
  * Every node starts with its degree (distinct coauthors; weights ignored). Each round it replaces
  * its estimate by `min(estimate, h)` where `h` is the h-index of its neighbours' estimates (the
  * largest `h` such that at least `h` neighbours have an estimate of at least `h`). Estimates only
  * decrease, and the fixed point is exactly the coreness that sequential peeling gives (remove
  * every node of degree `< k`, repeatedly, for `k = 1, 2, ...`). One `groupByKey` of neighbour
  * estimates by `(window, researcher)` per round (bounded by the degree); every round is
  * checkpointed; `iterations.kCore` caps it, and a window that has not converged publishes no
  * coreness.
  */
object KCoreJob {

  val Job = "k-core"

  def hIndex(values: Iterable[Int]): Int = {
    val sorted = values.toVector.sorted(Ordering[Int].reverse)
    sorted.zipWithIndex.takeWhile((v, i) => v >= i + 1).size
  }

  def run(ctx: RunContext, g: WindowGraph, ledger: Ledger): KCoreOutput = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val max = ctx.settings.iterations.kCore
    val degree = g.adjacency.mapValues(_ => 1).reduceByKey(part, _ + _)
    val init = g.nodes.map(n => (n, ())).leftOuterJoin(degree, part).mapValues(_._2.getOrElse(0))
    val (est, outcomes) = Iterate.fixedPoint[Int](
      ctx,
      ledger,
      Job,
      init,
      max,
      cur => {
        val msgs = g.adjacency
          .join(cur, part)
          .map { case ((w, _), ((v, _), e)) => ((w, v), e) }
          .groupByKey(part)
        cur.leftOuterJoin(msgs, part).mapValues {
          case (e, None)     => e
          case (e, Some(ns)) => math.min(e, hIndex(ns))
        }
      }
    )
    val converged = outcomes.filter(_._2.converged).keySet
    val params = outcomes.map((w, o) => w -> Iterate.parameters(SparkVersions.KCore, max, o))
    val records = est
      .filter { case ((w, _), _) => converged.contains(w) }
      .join(init, part)
      .map { case ((w, r), (k, d)) =>
        CorenessRecord(
          r,
          windows(w),
          policy,
          k,
          d.toLong,
          params(w),
          ctx.derivedProvenance(
            SchemaVersions.CorenessRecord,
            s"$r@${windows(w).label}",
            "coauthor-edges",
            SparkVersions.GraphAnalyticsRule
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    ctx.windows.indices.foreach { w =>
      ledger.counter(Job, s"iterations/${windows(w).label}", outcomes(w).iterationsRun.toLong)
    }
    ledger
      .countByKey(
        Job,
        records.map(c => s"coreness/${c.window.label}/${Buckets.of(c.coreness.toLong)}"),
        "coreness distribution per window (fixed buckets)"
      )
      .foreach((k, n) => ledger.counter(Job, k, n))
    // The largest coreness per window (one row per window).
    ledger
      .takeAll(
        Job,
        records.map(c => (c.window.label, c.coreness)).reduceByKey(part, math.max),
        "largest coreness per window"
      )
      .foreach((label, k) => ledger.counter(Job, s"maxCoreness/$label", k.toLong))
    ledger.invariantValue(
      Job,
      "k-core converged within iterations.kCore",
      outcomes.count(!_._2.converged).toLong,
      outcomes.filter(!_._2.converged).keys.toVector.sorted.map(windows(_).label)
    )
    ledger.invariant(
      Job,
      "coreness within [0, degree]",
      records.filter(c => c.coreness < 0 || c.coreness > c.degree).map(c => c.researcherId)
    )
    KCoreOutput(records, outcomes)
  }
}
