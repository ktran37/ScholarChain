package org.scholarchain.entityresolution.review

import java.time.LocalDate
import java.util.Locale

import scala.util.Try

/** Label-correction audit trail (P13B-A1 D3, Phase 13b decision 6, professor condition 4).
  *
  * Log format `label-corrections.csv` (RFC 4180, header exactly
  * `pairId,oldLabel,newLabel,justification,evidence,date,reviewer,split`). The real log is written
  * by the human under `docs/agent-runs/<phase>/`; the labels file is never edited in place.
  * `apply-corrections` writes a NEW versioned labels file and a provenance manifest.
  *
  * Row rules (every row is checked; one bad row refuses the whole log, nothing is written):
  *   - `pairId` is in the label file, and appears once in the log;
  *   - `oldLabel` equals the pair's current label; `newLabel` is MATCH, NON_MATCH or UNSURE and
  *     differs from `oldLabel`;
  *   - `justification` is non-empty; `date` is an ISO-8601 calendar date `YYYY-MM-DD`, not after
  *     today; `reviewer` passes the label validator's reviewer rule (non-empty, a person);
  *   - `split` is CALIBRATION or HELD_OUT and equals the pair's split in the frozen manifest.
  *
  * HELD_OUT independence rule (TEXT RULE ONLY): a HELD_OUT row needs non-empty `evidence`, and its
  * `justification` and `evidence`, lower-cased (Locale.ROOT), must not contain any of the
  * substrings in [[PredictionWords]]. This cannot prove that a correction is independent of the
  * model's predictions; the human reviewer is the authority.
  *
  * Split binding: a correction never moves a pair between splits; the frozen assignments stay keyed
  * by pairId. The corrected file is bound to the frozen split through the provenance manifest
  * chain. `evaluate-held-out` (and `apply-corrections --previous-provenance`) do not trust the
  * recorded hashes alone: they REPLAY the chain (P13B-A1 repair, review finding 4): each correction
  * log named in the chain is read (path and sha256), validated again with [[validate]] against the
  * fully verified frozen split, and applied again, from the original label file of the frozen
  * manifest through every `previousProvenance`; the result must equal the supplied corrected file
  * byte for byte. Corrected HELD_OUT labels are never an input to calibration:
  * [[CalibrationInputs]] refuses any HELD_OUT pair, in an original or a corrected file.
  */
object LabelCorrections {

  /** `/2` (P13B-A1 repair): model and product names added to the HELD_OUT word list (finding 7);
    * chains are replayed (finding 4).
    */
  val ToolVersion = "label-corrections/2"
  val ProvenanceSchema = "label-corrections-provenance/1"
  val Header: Vector[String] =
    Vector(
      "pairId",
      "oldLabel",
      "newLabel",
      "justification",
      "evidence",
      "date",
      "reviewer",
      "split"
    )

  /** Generic tool, test and suggestion words of [[LabelFile.ModelFamilies]] that are not model or
    * product names. As substrings they would refuse ordinary evidence text (`bot` in `both`,
    * `script` in `manuscript`, `tool` in `toolkit`), so they are not reused here; the ones that do
    * name a model or an agent are already in the base list (`llm`, `assistant`, `agent`,
    * `suggest`).
    */
  private val NotModelNames: Set[String] = Set(
    "agent",
    "agents",
    "subagent",
    "assistant",
    "llm",
    "bot",
    "orchestrator",
    "automated",
    "automatic",
    "tool",
    "script",
    "suggestion",
    "suggestions",
    "suggested",
    "unreviewed",
    "synthetic",
    "fixture",
    "fixtures",
    "mock",
    "dummy"
  )

  /** Model and product names (P13B-A1 repair, review finding 7): the model families of
    * [[LabelFile.ModelFamilies]] (`claude`, `gpt`, `haiku`, `sonnet`, ...) minus the generic words
    * above, plus the embedding provider `voyage` and the Bedrock and Titan product names.
    */
  val ModelProductNames: Vector[String] =
    ((LabelFile.ModelFamilies -- NotModelNames) ++ Set(
      "voyage",
      "bedrock",
      "titan"
    )).toVector.sorted

  /** Case-insensitive substrings refused in a HELD_OUT row's justification or evidence: the
    * prediction words, then (finding 7) the model and product names and the words `embedding`,
    * `similarity` and `confidence`.
    */
  val PredictionWords: Vector[String] = (Vector(
    "predict",
    "model",
    "resolver",
    "score",
    "llm",
    "adjudicat",
    "classifier",
    "threshold",
    "assistant",
    "suggest",
    "agent"
  ) ++ ModelProductNames ++ Vector("embedding", "similarity", "confidence")).distinct

  val IndependenceRule: String =
    "A HELD_OUT correction needs non-empty evidence, and its justification and evidence (lower-cased) must not contain any of: " +
      PredictionWords.mkString(", ") +
      ". This is a text rule: it cannot prove that the correction is independent of the model's predictions; the human reviewer is the authority."

  final case class Correction(
      record: Int,
      pairId: String,
      oldLabel: LabelValue,
      newLabel: LabelValue,
      justification: String,
      evidence: String,
      date: LocalDate,
      reviewer: String,
      split: Split
  )

  /** The label rows of a `review-labels-v1` file, header checked, in file order. */
  def labelRows(text: String): Either[String, Vector[Vector[String]]] =
    Csv.parse(text).left.map(e => s"label file is not valid CSV: $e").flatMap { rows =>
      rows.headOption match {
        case Some(h) if h.map(_.trim) == LabelFile.Header =>
          val data = rows.tail.filterNot(_.forall(_.trim.isEmpty))
          data.zipWithIndex
            .collectFirst {
              case (r, i) if r.size != LabelFile.Header.size =>
                s"label file record ${i + 1}: expected ${LabelFile.Header.size} fields"
            }
            .toLeft(data.map(_.map(_.trim)))
        case _ => Left(s"label file header must be exactly ${LabelFile.Header.mkString(",")}")
      }
    }

  def heldOutWordProblem(justification: String, evidence: String): Option[String] = {
    val text = (justification + " " + evidence).toLowerCase(Locale.ROOT)
    val hits = PredictionWords.filter(text.contains)
    if (evidence.trim.isEmpty)
      Some("a HELD_OUT correction needs evidence independent of the model's predictions")
    else if (hits.nonEmpty)
      Some(
        s"a HELD_OUT correction may not refer to a prediction: found ${hits.mkString(", ")} (text rule; the human reviewer is the authority)"
      )
    else None
  }

  /** Validates the log against the current labels and the frozen split. */
  def validate(
      logText: String,
      currentLabels: Map[String, String],
      split: Map[String, Split],
      today: LocalDate,
      reviewerCheck: String => Option[String]
  ): Either[Vector[String], Vector[Correction]] =
    Csv.parse(logText) match {
      case Left(e) => Left(Vector(s"corrections log is not valid CSV: $e"))
      case Right(rows) if rows.headOption.map(_.map(_.trim)) != Some(Header) =>
        Left(Vector(s"corrections log header must be exactly ${Header.mkString(",")}"))
      case Right(rows) =>
        val data = rows.tail.zipWithIndex.filterNot(_._1.forall(_.trim.isEmpty))
        if (data.isEmpty) Left(Vector("corrections log has no correction rows"))
        else {
          val counts =
            data.map(_._1.headOption.fold("")(_.trim)).groupBy(identity).map((k, v) => k -> v.size)
          val out = data.map { (row, i) =>
            val rec = i + 1
            if (row.size != Header.size)
              Left(s"record $rec: expected ${Header.size} fields, found ${row.size}")
            else {
              val Vector(pid, oldL, newL, just, evid, date, reviewer, sp) = row.map(_.trim)
              val oldV = Try(LabelValue.valueOf(oldL)).toOption
              val newV = Try(LabelValue.valueOf(newL)).toOption
              val d = Try(LocalDate.parse(date)).toOption
              val s = Try(Split.valueOf(sp)).toOption
              val problems = Vector(
                Option.when(pid.isEmpty)("pairId is missing"),
                Option.when(pid.nonEmpty && !currentLabels.contains(pid))(
                  "pairId is not in the label file"
                ),
                Option.when(counts.getOrElse(pid, 0) > 1)(
                  "pairId appears more than once in the log"
                ),
                Option.when(oldV.isEmpty)(
                  s"oldLabel must be one of ${LabelValue.values.mkString(", ")}"
                ),
                Option.when(oldV.isDefined && currentLabels.get(pid).exists(_ != oldL))(
                  s"oldLabel $oldL is not the current label ${currentLabels.getOrElse(pid, "")}"
                ),
                Option.when(newV.isEmpty)(
                  s"newLabel must be one of ${LabelValue.values.mkString(", ")}"
                ),
                Option.when(newV.isDefined && newV == oldV)("newLabel equals oldLabel"),
                Option.when(just.isEmpty)("justification is missing"),
                if (d.isEmpty) Some("date must be an ISO-8601 date YYYY-MM-DD")
                else Option.when(d.exists(_.isAfter(today)))("date is in the future"),
                reviewerCheck(reviewer),
                if (s.isEmpty) Some("split must be CALIBRATION or HELD_OUT")
                else if (!split.contains(pid)) Some("pairId is not in the split manifest")
                else
                  Option.when(!s.contains(split(pid)))(
                    s"split $sp is not the pair's split ${split(pid)} in the frozen manifest"
                  ),
                if (s.contains(Split.HELD_OUT)) heldOutWordProblem(just, evid) else None
              ).flatten
              if (problems.nonEmpty) Left(s"record $rec ($pid): ${problems.mkString("; ")}")
              else
                Right(Correction(rec, pid, oldV.get, newV.get, just, evid, d.get, reviewer, s.get))
            }
          }
          val bad = out.collect { case Left(e) => e }
          if (bad.nonEmpty) Left(bad) else Right(out.collect { case Right(c) => c })
        }
    }

  /** One step of a provenance chain, replayed (P13B-A1 repair, review finding 4): validates the log
    * against `baseText` (the labels the correction was applied to) and the VERIFIED frozen split,
    * and returns the corrected label file text. The caller compares it with the recorded output.
    */
  def replayStep(
      baseText: String,
      logText: String,
      split: Map[String, Split],
      today: LocalDate,
      reviewerCheck: String => Option[String],
      logSha256: String
  ): Either[String, String] =
    for {
      rows <- labelRows(baseText)
      cs <- validate(logText, rows.map(r => r(0) -> r(1)).toMap, split, today, reviewerCheck).left
        .map(_.mkString("\n"))
    } yield applyTo(rows, cs, logSha256)

  /** The corrected label file text: every row as in the input, a corrected row with the new label,
    * the correcting reviewer, `reviewedAt = <date>T00:00:00Z` and a note appended.
    */
  def applyTo(rows: Vector[Vector[String]], cs: Vector[Correction], logSha256: String): String = {
    val byId = cs.map(c => c.pairId -> c).toMap
    val out = rows.map { r =>
      byId.get(r(0)) match {
        case None    => r
        case Some(c) =>
          val note = (if (r(5).isEmpty) "" else r(5) + " ") +
            s"[corrected ${c.date}: ${c.oldLabel} -> ${c.newLabel}; label-corrections sha256 $logSha256 record ${c.record}]"
          Vector(r(0), c.newLabel.toString, c.reviewer, s"${c.date}T00:00:00Z", r(4), note)
      }
    }
    Csv.render(LabelFile.Header +: out)
  }
}
