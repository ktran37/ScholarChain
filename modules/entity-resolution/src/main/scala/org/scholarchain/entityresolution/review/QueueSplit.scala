package org.scholarchain.entityresolution.review

import scala.collection.mutable

/** Queue-only partition assignment for the entity/work-grouped split (rule
  * `entity-work-grouped-split/6`, the same bucket function as [[SplitDesign.assign]]).
  *
  * A partition is a function of the queue alone. The input is the queue; no label is read, so the
  * partition of a pair cannot change when labels change, and it can be fixed before any label
  * exists. Components are the whole-queue union-find components of [[Components.of]]; a pair's
  * partition is `bucket(seed, componentKey) < calibrationPercent`, so a component is never split.
  *
  * This object adds no new rule. It reproduces, pair for pair, what [[SplitDesign.assign]] gives
  * for every labelled pair of the same queue (see `QueueSplitSpec`).
  */
object QueueSplit {

  /** A pair's partition, its task and its whole-queue component key. */
  final case class Partition(pairId: String, task: Task, split: Split, componentKey: String)

  /** One partition per queue entry, sorted by pair ID. Takes no labels. */
  def assign(
      queue: Vector[QueueEntry],
      seed: String = SplitDesign.Seed,
      calibrationPercent: Int = SplitDesign.CalibrationPercent
  ): Vector[Partition] = {
    val comp = Components.of(queue.map(e => e.pairId -> e.groupKeys))
    queue.sortBy(_.pairId).map { e =>
      val key = comp(e.pairId)
      val split =
        if (SplitDesign.bucket(seed, key) < calibrationPercent) Split.CALIBRATION
        else Split.HELD_OUT
      Partition(e.pairId, e.task, split, key)
    }
  }

  /** Queue-only leakage check over a finished partition. It reads no labels. Empty means no leak:
    *   - every pair ID is assigned once;
    *   - no component key and no group key is in both partitions;
    *   - every partition carries the component key the queue gives, and follows the bucket rule;
    *   - no duplicate pair exists in swapped orientation (or under another pair ID).
    */
  def leakage(partitions: Seq[Partition], queue: Seq[QueueEntry]): Vector[String] = {
    val problems = Vector.newBuilder[String]
    val comp = Components.of(queue.map(e => e.pairId -> e.groupKeys))

    partitions.groupBy(_.pairId).toVector.sortBy(_._1).foreach { case (id, ps) =>
      if (ps.size > 1)
        problems += s"pair $id assigned more than once (" +
          ps.map(_.split.toString).distinct.sorted.mkString(", ") + ")"
    }

    val compSplits = mutable.Map.empty[String, mutable.Set[Split]]
    partitions.foreach(p =>
      compSplits.getOrElseUpdate(p.componentKey, mutable.Set.empty) += p.split
    )
    compSplits.toVector.sortBy(_._1).foreach { case (k, ss) =>
      if (ss.size > 1)
        problems += s"leak: component key '$k' appears in both CALIBRATION and HELD_OUT"
    }

    val byId = queue.map(e => e.pairId -> e).toMap
    val keySplits = mutable.Map.empty[String, mutable.Set[Split]]
    partitions.foreach { p =>
      byId
        .get(p.pairId)
        .foreach(_.groupKeys.foreach { k =>
          keySplits.getOrElseUpdate(k, mutable.Set.empty) += p.split
        })
    }
    keySplits.toVector.sortBy(_._1).foreach { case (k, ss) =>
      if (ss.size > 1) {
        val kind = k.takeWhile(_ != ':') match {
          case "work"                        => "work"
          case "orcid" | "oaauthor" | "name" => "entity"
          case other                         => other
        }
        problems += s"leak: $kind key '$k' appears in both CALIBRATION and HELD_OUT"
      }
    }

    partitions.foreach { p =>
      comp.get(p.pairId).foreach { k =>
        if (p.componentKey != k)
          problems += s"pair ${p.pairId} carries component key '${p.componentKey}' but the queue gives '$k'"
        val expected =
          if (SplitDesign.bucket(SplitDesign.Seed, k) < SplitDesign.CalibrationPercent)
            Split.CALIBRATION
          else Split.HELD_OUT
        if (p.split != expected)
          problems += s"pair ${p.pairId} split ${p.split} does not follow the bucket rule ($expected)"
      }
    }

    val sides = queue.groupBy { e =>
      val lo = if (e.refA <= e.refB) e.refA else e.refB
      val hi = if (e.refA <= e.refB) e.refB else e.refA
      (e.task, lo, hi)
    }
    sides.toVector.sortBy(x => (x._1._1.toString, x._1._2, x._1._3)).foreach { case (k, es) =>
      if (es.size > 1)
        problems += s"duplicate pair ${k._2} / ${k._3} in ${k._1} (swapped orientation or repeated pair ID)"
    }

    problems.result()
  }
}
