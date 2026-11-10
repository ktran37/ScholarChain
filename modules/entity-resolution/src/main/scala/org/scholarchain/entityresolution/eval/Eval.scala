package org.scholarchain.entityresolution.eval

import org.scholarchain.core.{MatchOutcome, ResolutionPath, ResolutionTask}
import org.scholarchain.entityresolution.blocking.BlockKey

/** Evaluation hooks. Gold labels arrive as plain data (pair key to "is a match"); nothing here
  * reads a file or depends on the label/review package. Candidate-generation recall (did blocking
  * bring the pair together?) is measured separately from classification recall (did the classifier
  * accept it?).
  */
final case class CandidateRecallResult(
    goldPairs: Int,
    recalled: Int,
    missed: Vector[(String, String)]
) {
  def recall: Option[Double] = if (goldPairs == 0) None else Some(recalled.toDouble / goldPairs)
}

object CandidateRecall {

  /** A gold match pair is recalled when the two names share a key. A coarse key counts only when
    * its block (over `population`, when given) has at most `coarseCap` members.
    */
  def measure(
      gold: Vector[(String, String)],
      nameOf: String => String,
      keysOf: String => Vector[BlockKey],
      coarseCap: Int = Int.MaxValue,
      population: Vector[String] = Vector.empty
  ): CandidateRecallResult = {
    val sizes: Map[String, Int] =
      population
        .flatMap(n => keysOf(n).map(k => k.blockType + "|" + k.key).distinct)
        .groupBy(identity)
        .map((k, v) => k -> v.size)
    def usable(k: BlockKey): Boolean =
      !k.coarse || population.isEmpty || sizes.getOrElse(k.blockType + "|" + k.key, 0) <= coarseCap
    val missed = gold.filterNot { (a, b) =>
      val ka = keysOf(nameOf(a)).filter(usable).map(k => k.blockType + "|" + k.key).toSet
      val kb = keysOf(nameOf(b)).filter(usable).map(k => k.blockType + "|" + k.key).toSet
      ka.intersect(kb).nonEmpty
    }
    CandidateRecallResult(gold.size, gold.size - missed.size, missed)
  }
}

final case class ClassificationRecallResult(
    goldPairs: Int,
    candidateGenerated: Int,
    accepted: Int
) {
  def classificationRecall: Option[Double] =
    if (candidateGenerated == 0) None else Some(accepted.toDouble / candidateGenerated)
  def endToEndRecall: Option[Double] =
    if (goldPairs == 0) None else Some(accepted.toDouble / goldPairs)
}

object ClassificationRecall {
  def measure(
      gold: Vector[(String, String)],
      candidatePairs: Set[(String, String)],
      acceptedPairs: Set[(String, String)]
  ): ClassificationRecallResult = {
    val generated = gold.filter(candidatePairs.contains)
    ClassificationRecallResult(gold.size, generated.size, generated.count(acceptedPairs.contains))
  }
}

final case class EvalPrediction(
    pairId: String,
    task: ResolutionTask,
    path: ResolutionPath,
    outcome: MatchOutcome
)

final case class Confusion(
    tp: Int,
    fp: Int,
    tn: Int,
    fn: Int,
    unresolvedMatch: Int,
    unresolvedNonMatch: Int,
    conflictMatch: Int,
    conflictNonMatch: Int
) {
  def total: Int =
    tp + fp + tn + fn + unresolvedMatch + unresolvedNonMatch + conflictMatch + conflictNonMatch
  def goldPositives: Int = tp + fn + unresolvedMatch + conflictMatch
}

/** @note
  *   Denominators: precision = tp/(tp+fp); recall = tp / all gold positives (abstention and
  *   conflict count as misses); recallAmongDecided = tp/(tp+fn); coverage = decided / total, where
  *   decided means ACCEPTED or REJECTED. An empty denominator gives None, never 0.
  */
final case class StratumMetrics(confusion: Confusion) {
  private def ratio(n: Int, d: Int): Option[Double] = if (d == 0) None else Some(n.toDouble / d)
  def precision: Option[Double] = ratio(confusion.tp, confusion.tp + confusion.fp)
  def recall: Option[Double] = ratio(confusion.tp, confusion.goldPositives)
  def recallAmongDecided: Option[Double] = ratio(confusion.tp, confusion.tp + confusion.fn)
  def f1: Option[Double] = for (p <- precision; r <- recall if p + r > 0) yield 2 * p * r / (p + r)
  private def decided = confusion.tp + confusion.fp + confusion.tn + confusion.fn
  def coverage: Option[Double] = ratio(decided, confusion.total)
  def unresolvedRate: Option[Double] =
    ratio(confusion.unresolvedMatch + confusion.unresolvedNonMatch, confusion.total)
  def conflictRate: Option[Double] =
    ratio(confusion.conflictMatch + confusion.conflictNonMatch, confusion.total)
}

final case class EvalResult(
    overall: StratumMetrics,
    byPath: Map[ResolutionPath, StratumMetrics],
    falsePositives: Vector[EvalPrediction],
    falseNegatives: Vector[EvalPrediction],
    falsePositiveCount: Int,
    falseNegativeCount: Int,
    unlabelledPredictions: Int
)

final case class SensitivityRow(accept: Double, reject: Double, confusion: Confusion)

object Metrics {

  private def confusion(rows: Vector[(EvalPrediction, Boolean)]): Confusion = {
    def n(f: ((EvalPrediction, Boolean)) => Boolean) = rows.count(f)
    import MatchOutcome.*
    Confusion(
      n(r => r._1.outcome == ACCEPTED && r._2),
      n(r => r._1.outcome == ACCEPTED && !r._2),
      n(r => r._1.outcome == REJECTED && !r._2),
      n(r => r._1.outcome == REJECTED && r._2),
      n(r => r._1.outcome == UNRESOLVED && r._2),
      n(r => r._1.outcome == UNRESOLVED && !r._2),
      n(r => r._1.outcome == CONFLICT && r._2),
      n(r => r._1.outcome == CONFLICT && !r._2)
    )
  }

  def evaluate(
      predictions: Vector[EvalPrediction],
      gold: Map[String, Boolean],
      task: ResolutionTask
  ): EvalResult = {
    val mine = predictions.filter(_.task == task)
    val labelled = mine.flatMap(p => gold.get(p.pairId).map(p -> _))
    val fps = labelled.collect { case (p, false) if p.outcome == MatchOutcome.ACCEPTED => p }
    val fns = labelled.collect { case (p, true) if p.outcome == MatchOutcome.REJECTED => p }
    EvalResult(
      StratumMetrics(confusion(labelled)),
      ResolutionPath.values
        .map(pa => pa -> StratumMetrics(confusion(labelled.filter(_._1.path == pa))))
        .toMap,
      fps.sortBy(_.pairId),
      fns.sortBy(_.pairId),
      fps.size,
      fns.size,
      mine.size - labelled.size
    )
  }

  /** Re-thresholds scored PROBABILISTIC pairs on the supplied labels. Pass CALIBRATION labels only.
    */
  def thresholdSensitivity(
      scored: Vector[(String, Double)],
      gold: Map[String, Boolean],
      bands: Vector[(Double, Double)]
  ): Vector[SensitivityRow] =
    bands.filter((a, r) => r < a).map { (accept, reject) =>
      val rows = scored.flatMap { (id, s) =>
        gold.get(id).map { g =>
          val o =
            if (s >= accept) MatchOutcome.ACCEPTED
            else if (s <= reject) MatchOutcome.REJECTED
            else MatchOutcome.UNRESOLVED
          (
            EvalPrediction(id, ResolutionTask.RESEARCHER_IDENTITY, ResolutionPath.PROBABILISTIC, o),
            g
          )
        }
      }
      SensitivityRow(accept, reject, confusion(rows))
    }
}
