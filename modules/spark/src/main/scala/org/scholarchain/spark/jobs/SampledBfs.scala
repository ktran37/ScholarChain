package org.scholarchain.spark.jobs

import scala.collection.immutable.TreeSet

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.core.config.BridgeConfig
import org.scholarchain.spark.*

final case class PathsOutput(
    evidence: RDD[PathEvidence],
    distances: RDD[DistanceEstimateRecord],
    dropped: RDD[DropRecord]
)

/** Job 5 (bounded BFS for benchmark pairs, sampled-source distance estimates) and the optional
  * sampled betweenness of job 7. No all-pairs computation, and the graph never reaches the driver:
  * every BFS is a sequence of frontier joins with `adjacency`.
  */
object SampledBfs {

  val Job = "paths"
  val BetweennessJob = "bridges"

  // ---- multi-source BFS with shortest-path counts ------------------------------------------

  /** BFS from many sources at once, all windows together. State: `((window, source, node),
    * (distance, sigma))` where sigma is the number of shortest paths from the source (as a Double,
    * it can be large). Per level: `frontier.join(adjacency)` (the frontier is re-keyed by
    * `(window, node)`, shuffle), `reduceByKey` of sigma by `(window, source, node)`,
    * `subtractByKey` of the visited set (shuffle); the new level and the visited set are
    * checkpointed every level.
    */
  def multiSource(
      ctx: RunContext,
      ledger: Ledger,
      job: String,
      g: WindowGraph,
      sources: RDD[(Int, String)],
      maxDepth: Int
  ): (RDD[((Int, String, String), (Int, Double))], Map[Int, IterationOutcome], Int) = {
    val part = ctx.partitioner
    var visited = Iterate.checkpointed(
      ledger,
      job,
      sources.map { case (w, s) => ((w, s, s), (0, 1.0)) }.partitionBy(part),
      "BFS level 0"
    )
    var frontier: RDD[((Int, String), (String, Double))] = sources.map { case (w, s) =>
      ((w, s), (s, 1.0))
    }
    val done = scala.collection.mutable.Map.empty[Int, Int]
    var depth = 0
    var lastLevel = 0
    while (depth < maxDepth && done.size < ctx.windows.size) {
      depth += 1
      val candidates = frontier
        .join(g.adjacency, part)
        .map { case ((w, _), ((s, sigma), (x, _))) => ((w, s, x), sigma) }
        .reduceByKey(part, _ + _)
      val level = Iterate.checkpointed(
        ledger,
        job,
        candidates.subtractByKey(visited, part),
        s"BFS level $depth"
      )
      val perWindow = ledger.countByKey(
        job,
        level.map(_._1._1.toString),
        s"BFS level $depth new nodes per window"
      )
      ctx.windows.indices.foreach(w =>
        if (!done.contains(w) && !perWindow.contains(w.toString)) done.update(w, depth)
      )
      if (perWindow.nonEmpty) lastLevel = depth
      val d = depth
      visited = Iterate.checkpointed(
        ledger,
        job,
        visited.union(level.mapValues(sigma => (d, sigma))).partitionBy(part),
        s"BFS visited after level $depth"
      )
      frontier = level.map { case ((w, s, x), sigma) => ((w, x), (s, sigma)) }
    }
    val outcomes = ctx.windows.indices.map { w =>
      w -> done
        .get(w)
        .map(r => IterationOutcome(r, true, 0L))
        .getOrElse(IterationOutcome(maxDepth, false, 0L))
    }.toMap
    (visited, outcomes, lastLevel)
  }

  /** The `k` members of each group with the smallest seeded rank (bounded memory per group). */
  def sample[G: scala.reflect.ClassTag](
      ctx: RunContext,
      members: RDD[(G, String)],
      windowOf: G => Int,
      k: Int,
      seed: Long
  ): RDD[(G, String)] = {
    val windows = ctx.windows
    members
      .map { (gk, r) => (gk, (Iterate.sampleRank(seed, windows(windowOf(gk)).label, r), r)) }
      .aggregateByKey(TreeSet.empty[(String, String)], ctx.partitioner)(
        (s, x) => (s + x).take(k),
        (a, b) => (a ++ b).take(k)
      )
      .flatMap((gk, s) => s.toVector.map(x => (gk, x._2)))
  }

  // ---- job 5a: benchmark paths ---------------------------------------------------------------

  def paths(
      ctx: RunContext,
      g: WindowGraph,
      components: ComponentsOutput,
      ledger: Ledger
  ): PathsOutput = {
    val sc = g.nodes.sparkContext
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val bound = ctx.settings.paths.depthBound
    val pairs = ctx.settings.paths.benchmarkPairs
    // query qi = pair index * windows + window index
    val queries = for {
      (p, pi) <- pairs.zipWithIndex
      w <- windows.indices
    } yield (pi * windows.size + w, p.sourceId, p.targetId, w)
    val endpoints = queries.flatMap(q => Seq(q._2, q._3)).toSet
    val present = ledger
      .takeAll(
        Job,
        g.nodes.filter(n => endpoints.contains(n._2)),
        "benchmark endpoints present per window"
      )
      .toSet
    val target = queries.map(q => q._1 -> q._3).toMap
    val windowOf = queries.map(q => q._1 -> q._4).toMap
    val missing =
      queries.filter(q => !present((q._4, q._2)) || !present((q._4, q._3))).map(_._1).toSet
    val status = scala.collection.mutable.Map.empty[Int, (PathStatus, Option[Int])]
    missing.foreach(q => status.update(q, (PathStatus.ENDPOINT_NOT_IN_GRAPH, None)))
    var active = queries.map(_._1).toSet -- missing
    val start = queries.filter(q => active(q._1))
    var visited = Iterate.checkpointed(
      ledger,
      Job,
      sc.parallelize(start.map(q => ((q._1, q._2), (0, ""))), part.numPartitions).partitionBy(part),
      "path BFS level 0"
    )
    var frontier: RDD[((Int, String), Int)] =
      sc.parallelize(start.map(q => ((q._4, q._2), q._1)), part.numPartitions)
    var depth = 0
    while (depth < bound && active.nonEmpty) {
      depth += 1
      val activeNow = active
      val level = Iterate.checkpointed(
        ledger,
        Job,
        frontier
          .join(g.adjacency, part)
          .map { case ((_, v), (qi, (x, _))) => ((qi, x), v) }
          .reduceByKey(part, Iterate.minId)
          .subtractByKey(visited, part),
        s"path BFS level $depth"
      )
      val d = depth
      visited = Iterate.checkpointed(
        ledger,
        Job,
        visited.union(level.mapValues(p => (d, p))).partitionBy(part),
        s"path BFS visited after level $depth"
      )
      val found = ledger
        .takeAll(
          Job,
          level.filter { case ((qi, x), _) => target(qi) == x }.map(_._1._1),
          s"path BFS level $depth queries reaching their target"
        )
        .toSet
      val grew = ledger.countByKey(
        Job,
        level.map(_._1._1.toString),
        s"path BFS level $depth new nodes per query"
      )
      activeNow.foreach { q =>
        if (found(q)) status.update(q, (PathStatus.FOUND, Some(d)))
        else if (!grew.contains(q.toString)) status.update(q, (PathStatus.NO_PATH, None))
      }
      active = activeNow.filterNot(status.contains)
      val keep = active
      frontier = level.filter { case ((qi, _), _) => keep(qi) }.map { case ((qi, x), _) =>
        ((windowOf(qi), x), qi)
      }
    }
    active.foreach(q => status.update(q, (PathStatus.BEYOND_DEPTH_BOUND, None)))

    // ---- reconstruct FOUND paths by following parents (at most depthBound joins) -------------
    val foundQueries =
      status.collect { case (q, (PathStatus.FOUND, Some(d))) => (q, d) }.toVector.sorted
    var chain: RDD[((Int, String), Int)] =
      sc.parallelize(foundQueries.map((q, d) => ((q, target(q)), d)), part.numPartitions)
    var hops: RDD[(Int, (Int, String, String))] = sc.emptyRDD
    var steps = 0
    while (steps < bound) {
      steps += 1
      val joined = chain
        .join(visited, part)
        .map { case ((q, x), (_, (dist, parent))) => (q, x, dist, parent) }
        .persist(StorageLevel.MEMORY_AND_DISK)
      hops =
        hops.union(joined.filter(_._3 >= 1).map((q, x, dist, parent) => (q, (dist - 1, parent, x))))
      chain = joined.filter(_._3 > 1).map((q, _, dist, parent) => ((q, parent), dist - 1))
    }
    val idx = g.windowIndex
    val edgeByPair = g.edges.map(e => ((idx(e.window), e.researcherA, e.researcherB), e))
    val detailed = hops
      .map { case (q, (i, from, to)) =>
        val (a, b) = if (from.compareTo(to) < 0) (from, to) else (to, from)
        ((windowOf(q), a, b), (q, i, from, to))
      }
      .join(edgeByPair, part)
      .map { case (_, ((q, i, from, to), e)) =>
        (
          q,
          (
            i,
            PathHop(
              e.edgeId,
              from,
              to,
              e.jointPublicationCount,
              e.representativeWorkIds,
              e.firstCollaborationYear,
              e.lastCollaborationYear
            )
          )
        )
      }
      .groupByKey(part)
    val provenance = (key: String) =>
      ctx.derivedProvenance(
        SchemaVersions.PathEvidence,
        key,
        "coauthor-edges",
        SparkVersions.GraphAnalyticsRule
      )
    val queryInfo = queries.map(q => q._1 -> q).toMap
    val statusMap = status.toMap
    val evidenceOf = (q: Int, hopList: Vector[PathHop]) => {
      val (_, s, t, w) = queryInfo(q)
      val id = StableIds.pathEvidenceId(s, t, windows(w), policy, bound).toOption.get
      val (st, dist) = statusMap(q)
      PathEvidence(id, s, t, windows(w), policy, bound, st, dist, hopList, provenance(id))
    }
    val foundEvidence = detailed.map((q, hs) => evidenceOf(q, hs.toVector.sortBy(_._1).map(_._2)))
    val otherEvidence = sc
      .parallelize(statusMap.toVector.filter(_._2._1 != PathStatus.FOUND).map(_._1).sorted, 1)
      .map(q => evidenceOf(q, Vector.empty))
    val checked = foundEvidence
      .union(otherEvidence)
      .map(p => (p, PathEvidence.validator.validate(p)))
      .persist(StorageLevel.MEMORY_AND_DISK)
    val evidence = checked.flatMap((p, vs) => if (vs.isEmpty) Some(p) else None)
    val dropped = checked.flatMap((p, vs) =>
      if (vs.isEmpty) None
      else
        Some(
          ctx.drops.integrity(
            Job,
            "PATH_EVIDENCE_INVALID",
            "path-evidence",
            p.pathId,
            Drops.describe(vs),
            "coauthor-edges"
          )
        )
    )
    statusMap.values
      .groupBy(_._1)
      .foreach((st, xs) => ledger.counter(Job, s"pathQueries/$st", xs.size.toLong))
    ledger.invariant(
      Job,
      "path evidence valid (simple chained path, hops <= depthBound, edge IDs)",
      dropped.map(_.recordKey)
    )

    PathsOutput(evidence, distances(ctx, g, components, ledger), dropped)
  }

  // ---- job 5b: per-component distance estimate ----------------------------------------------

  def distances(
      ctx: RunContext,
      g: WindowGraph,
      components: ComponentsOutput,
      ledger: Ledger
  ): RDD[DistanceEstimateRecord] = {
    val part = ctx.partitioner
    val windows = ctx.windows
    val policy = ctx.graphPolicyVersion
    val k = ctx.settings.sampling.distanceSampleSize
    val seed = ctx.settings.sampling.distanceSeed
    val maxDepth = ctx.settings.iterations.bfs
    val sizes = components.labels.map { case ((w, _), a) => ((w, a), 1L) }.reduceByKey(part, _ + _)
    val members = components.labels
      .map { case ((w, r), a) => ((w, a), r) }
      .join(sizes.filter(_._2 >= 2), part)
      .map { case (key, (r, _)) => (key, r) }
    val sources =
      sample[(Int, String)](ctx, members, _._1, k, seed).persist(StorageLevel.MEMORY_AND_DISK)
    val (visited, outcomes, _) =
      multiSource(ctx, ledger, Job, g, sources.map { case ((w, _), s) => (w, s) }, maxDepth)
    val sourceAnchor = sources.map { case ((w, a), s) => ((w, s), a) }
    val histogram = visited
      .filter(_._2._1 >= 1)
      .map { case ((w, s, _), (d, _)) => ((w, s), d) }
      .join(sourceAnchor, part)
      .map { case ((w, _), (d, a)) => ((w, a, d), 1L) }
      .reduceByKey(part, _ + _)
      .map { case ((w, a, d), n) => ((w, a), (d, n)) }
      .groupByKey(part)
    val sampled = sources.map { case (key, _) => (key, 1L) }.reduceByKey(part, _ + _)
    val params = outcomes.map((w, o) =>
      w -> Iterate.parameters(SparkVersions.DistanceEstimate, maxDepth, o, Some(seed), Some(k))
    )
    val out = histogram
      .join(sampled, part)
      .join(sizes, part)
      .map { case ((w, a), ((h, nSources), size)) =>
        val bins = h.toVector.sortBy(_._1)
        val pairs = bins.map(_._2).sum
        val mean = bins.map((d, n) => d.toDouble * n).sum / pairs.toDouble
        val cumulative = bins.scanLeft((0, 0L))((acc, b) => (b._1, acc._2 + b._2)).tail
        val effective = cumulative.find(_._2 * 10 >= pairs * 9).map(_._1).getOrElse(bins.last._1)
        val componentId = StableIds.componentId(windows(w), policy, a).toOption.get
        DistanceEstimateRecord(
          windows(w),
          policy,
          componentId,
          size,
          nSources,
          nSources == size,
          pairs,
          mean,
          effective,
          bins.last._1,
          params(w),
          ctx.derivedProvenance(
            SchemaVersions.DistanceEstimateRecord,
            componentId,
            "coauthor-edges,components",
            SparkVersions.GraphAnalyticsRule
          )
        )
      }
      .persist(StorageLevel.MEMORY_AND_DISK)
    ctx.windows.indices.foreach(w =>
      ledger.counter(
        Job,
        s"distanceBfsLevels/${windows(w).label}",
        outcomes(w).iterationsRun.toLong
      )
    )
    ledger.counter(Job, "distanceEstimates", ledger.count(Job, out, "component distance estimates"))
    out
  }

  // ---- job 7 (optional): sampled betweenness -------------------------------------------------

  def betweenness(
      ctx: RunContext,
      g: WindowGraph,
      bridge: BridgeConfig,
      ledger: Ledger
  ): (RDD[((Int, String), Double)], Map[Int, AlgorithmParameters]) = {
    val part = ctx.partitioner
    val job = BetweennessJob
    val windows = ctx.windows
    val k = bridge.sampleSize
    val maxDepth = bridge.maxIterations
    val sources = sample[Int](ctx, g.nodes, identity, k, bridge.randomSeed).persist(
      StorageLevel.MEMORY_AND_DISK
    )
    val (visited, outcomes, lastLevel) = multiSource(ctx, ledger, job, g, sources, maxDepth)
    // dependencies, from the deepest level back to level 1 (one level per round)
    var delta: RDD[((Int, String, String), Double)] = g.nodes.sparkContext.emptyRDD
    var d = lastLevel
    while (d >= 2) {
      val level = d
      val atLevel = visited.filter(_._2._1 == level).leftOuterJoin(delta, part).map {
        case ((w, s, x), ((_, sx), dx)) =>
          ((w, x), (s, sx, dx.getOrElse(0.0)))
      }
      val pushed = atLevel
        .join(g.adjacency, part)
        .map { case ((w, x), ((s, sx, dx), (v, _))) => ((w, s, v), (sx, dx)) }
        .join(visited, part)
        .flatMap { case (key, ((sx, dx), (dv, sv))) =>
          if (dv == level - 1) Some((key, ExactSum.of(sv / sx * (1.0 + dx)))) else None
        }
        // exact, order-independent sums (repair R2)
        .reduceByKey(part, ExactSum.add)
        .mapValues(ExactSum.toDouble)
      delta = Iterate.checkpointed(
        ledger,
        job,
        delta
          .union(pushed)
          .mapValues(ExactSum.of)
          .reduceByKey(part, ExactSum.add)
          .mapValues(ExactSum.toDouble),
        s"betweenness dependencies at level ${level - 1}"
      )
      d -= 1
    }
    val n = ledger.countByKey(job, g.nodes.map(_._1.toString), "betweenness: nodes per window")
    val used = ledger.countByKey(job, sources.map(_._1.toString), "betweenness: sources per window")
    val scale = windows.indices.map { w =>
      val nw = n.getOrElse(w.toString, 0L).toDouble
      val kw = used.getOrElse(w.toString, 0L).toDouble
      w -> (if (kw == 0) 0.0 else nw / kw / 2.0)
    }.toMap
    val estimate = delta
      .filter { case ((_, s, v), _) => s != v }
      .map { case ((w, _, v), x) => ((w, v), ExactSum.of(x)) }
      .reduceByKey(part, ExactSum.add)
      .map { case ((w, v), x) => ((w, v), ExactSum.toDouble(x) * scale(w)) }
    val params = outcomes.map((w, o) =>
      w -> Iterate.parameters(
        SparkVersions.Betweenness,
        maxDepth,
        o,
        Some(bridge.randomSeed),
        Some(k)
      )
    )
    windows.indices.foreach(w =>
      ledger.counter(job, s"betweennessSources/${windows(w).label}", used.getOrElse(w.toString, 0L))
    )
    (estimate, params)
  }
}
