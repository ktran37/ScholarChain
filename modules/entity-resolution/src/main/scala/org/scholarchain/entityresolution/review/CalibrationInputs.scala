package org.scholarchain.entityresolution.review

/** The calibration firewall (P13B-A1 D2, Phase 13b decision 5, professor condition 3).
  *
  * The frozen `/7` split manifest is the only input that names HELD_OUT pairs. No calibration,
  * threshold-selection, prompt-optimisation or recheck command exists in this module yet (every
  * policy is UNCALIBRATED). Any such command MUST obtain its pairs through this object, which
  * returns CALIBRATION pairs only and refuses otherwise:
  *   - the split is a [[StratifiedSplit.VerifiedSplit]]: a FROZEN `entity-work-grouped-split/7`
  *     manifest that passed the FULL `StratifiedSplit.verify` (regeneration from the queue, the
  *     label file the split was made from and the rule-2 label file, and the approval record
  *     checks; P13B-A1 repair, review finding 3). A manifest that merely hashes to itself (for
  *     example HELD_OUT rows flipped to CALIBRATION and re-hashed) cannot become one, and neither
  *     can a DRY_RUN or an older split;
  *   - every requested pair and every row of the supplied label file must be a CALIBRATION pair of
  *     that split; a HELD_OUT pair, or a pair the split does not know, refuses the whole input
  *     (nothing is filtered silently, so a label file that includes HELD_OUT pairs is refused,
  *     whether it is the original file or a corrected one);
  *   - UNSURE and DISPUTED labels are returned as excluded counts, never as calibration labels.
  *
  * The [[CalibrationSet]] constructor is private: there is no other way to build one.
  */
object CalibrationInputs {
  val Version = "calibration-inputs/2"

  final class CalibrationSet private[CalibrationInputs] (
      val splitManifestSha256: String,
      val labels: Vector[Label],
      val unsureExcluded: Int,
      val disputedExcluded: Int
  )

  /** The refusal text of a split that did not verify (the problems of `verifiedFrozen`). */
  def splitRefusal(problems: Seq[String]): String =
    "calibration refused: the split manifest did not pass full verification: " +
      problems.take(5).mkString("; ")

  private def refuseHeldOut(ids: Seq[String], split: Map[String, Split]): Either[String, Unit] = {
    val held = ids.filter(id => split.get(id).contains(Split.HELD_OUT)).distinct.sorted
    val unknown = ids.filterNot(split.contains).distinct.sorted
    if (held.nonEmpty)
      Left(
        s"calibration refused: ${held.size} HELD_OUT pair(s) in the input (first: ${held.take(5).mkString(", ")}); HELD_OUT pairs are never used for calibration, threshold selection or prompt optimisation"
      )
    else if (unknown.nonEmpty)
      Left(
        s"calibration refused: ${unknown.size} pair(s) not in the split manifest (first: ${unknown.take(5).mkString(", ")}); the split of every calibration pair must be known"
      )
    else Right(())
  }

  /** Pair IDs for calibration or prompt work: all must be CALIBRATION pairs. */
  def requirePairs(
      split: StratifiedSplit.VerifiedSplit,
      pairIds: Seq[String]
  ): Either[String, Vector[String]] =
    refuseHeldOut(pairIds, split.split).map(_ => pairIds.distinct.sorted.toVector)

  /** A label file for calibration: every row must be a CALIBRATION pair. */
  def require(
      split: StratifiedSplit.VerifiedSplit,
      labels: Vector[Label]
  ): Either[String, CalibrationSet] =
    refuseHeldOut(labels.map(_.pairId), split.split).map { _ =>
      val disputed = EvaluationTool.disputedDecisiveIds(labels)
      new CalibrationSet(
        split.manifestSha256,
        labels
          .filter(l => l.value != LabelValue.UNSURE && !disputed.contains(l.pairId))
          .sortBy(_.pairId),
        labels.count(_.value == LabelValue.UNSURE),
        disputed.size
      )
    }
}
