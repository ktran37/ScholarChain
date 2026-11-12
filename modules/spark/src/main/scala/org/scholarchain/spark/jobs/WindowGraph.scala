package org.scholarchain.spark.jobs

import scala.reflect.ClassTag

import org.apache.spark.rdd.RDD
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.*
import org.scholarchain.spark.*

/** The window graphs of jobs 4 to 9, all windows at once, keyed by `(window index, researcher)`.
  *
  *   - `nodes`: every researcher with `P_r >= 1` in the window (from job 3), so isolated
  *     researchers are nodes too;
  *   - `adjacency`: each job 2 edge in both directions, `((w, u), (v, jointPublicationCount))`,
  *     hash-partitioned by `(w, u)` with `RunContext.partitioner` and persisted;
  *   - `edges`: the job 2 edges.
  *
  * Every iterative job keys its state the same way, so joining state with `adjacency` is narrow
  * (co-partitioned); only the message step shuffles.
  */
final case class WindowGraph(
    nodes: RDD[(Int, String)],
    adjacency: RDD[((Int, String), (String, Long))],
    edges: RDD[CoauthorEdge],
    windowIndex: Map[TimeWindow, Int]
)

object WindowGraph {

  def build(
      ctx: RunContext,
      stats: RDD[CollaborationStatsRecord],
      edges: RDD[CoauthorEdge]
  ): WindowGraph = {
    val part = ctx.partitioner
    val idx = ctx.windows.zipWithIndex.toMap
    val nodes = stats
      .map(s => ((idx(s.window), s.researcherId), ()))
      .reduceByKey(part, (a, _) => a)
      .map(_._1)
      .persist(StorageLevel.MEMORY_AND_DISK)
    val adjacency = edges
      .flatMap { e =>
        val i = idx(e.window)
        Seq(
          ((i, e.researcherA), (e.researcherB, e.jointPublicationCount)),
          ((i, e.researcherB), (e.researcherA, e.jointPublicationCount))
        )
      }
      .partitionBy(part)
      .persist(StorageLevel.MEMORY_AND_DISK)
    WindowGraph(nodes, adjacency, edges, idx)
  }
}

/** Per-window outcome of one iterative algorithm. */
final case class IterationOutcome(iterationsRun: Int, converged: Boolean, changedInLastRound: Long)

/** The fixed-point loop shared by components, communities and k-core.
  *
  * Each round computes the next state with `step`, persists and CHECKPOINTS it (reliable checkpoint
  * in `checkpointDir`, so the lineage never grows across rounds), and counts per window the keys
  * whose value changed (one bounded `countByKey` per round). A window converges at the first round
  * with no change; that round is its `iterationsRun`. The loop stops when every window has
  * converged or after `maxIterations` rounds; a window still changing then has `converged = false`
  * and `iterationsRun = maxIterations`.
  */
object Iterate {

  def checkpointed[T](ledger: Ledger, job: String, rdd: RDD[T], purpose: String): RDD[T] = {
    rdd.persist(StorageLevel.MEMORY_AND_DISK)
    rdd.checkpoint()
    ledger.count(job, rdd, s"materialize checkpoint: $purpose")
    rdd
  }

  def fixedPoint[L: ClassTag](
      ctx: RunContext,
      ledger: Ledger,
      job: String,
      init: RDD[((Int, String), L)],
      maxIterations: Int,
      step: RDD[((Int, String), L)] => RDD[((Int, String), L)]
  ): (RDD[((Int, String), L)], Map[Int, IterationOutcome]) = {
    val part = ctx.partitioner
    var current = checkpointed(ledger, job, init.partitionBy(part), "initial state")
    val done = scala.collection.mutable.Map.empty[Int, Int]
    var lastChanges = Map.empty[Int, Long]
    var round = 0
    while (round < maxIterations && done.size < ctx.windows.size) {
      round += 1
      val previous = current
      val next = checkpointed(ledger, job, step(previous).partitionBy(part), s"round $round state")
      val changed =
        next.join(previous, part).filter { case (_, (a, b)) => a != b }.map(_._1._1.toString)
      val perWindow = ledger.countByKey(job, changed, s"round $round changed keys per window")
      lastChanges = perWindow.map((k, v) => k.toInt -> v)
      ctx.windows.indices.foreach(w =>
        if (!done.contains(w) && !lastChanges.contains(w)) done.update(w, round)
      )
      previous.unpersist(blocking = false)
      current = next
    }
    val outcome = ctx.windows.indices.map { w =>
      w -> done
        .get(w)
        .map(r => IterationOutcome(r, true, 0L))
        .getOrElse(IterationOutcome(maxIterations, false, lastChanges.getOrElse(w, 0L)))
    }.toMap
    (current, outcome)
  }

  /** The `AlgorithmParameters` of one window's run. */
  def parameters(
      name: String,
      max: Int,
      o: IterationOutcome,
      seed: Option[Long] = None,
      sample: Option[Int] = None
  ): AlgorithmParameters =
    AlgorithmParameters(name, seed, sample, Some(max), Some(o.iterationsRun), Some(o.converged))

  /** Smaller of two researcher IDs in `PairOrder` order. */
  def minId(a: String, b: String): String = if (a.compareTo(b) <= 0) a else b

  /** Seeded rank of a researcher for sampling: smaller rank is sampled first. */
  def sampleRank(seed: Long, window: String, researcherId: String): String =
    Hashing.hash32("sample/v1", seed.toString, window, researcherId)
}
