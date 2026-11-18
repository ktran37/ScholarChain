package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets

import org.scholarchain.entityresolution.model.SafeJson
import scala.collection.mutable

import org.scholarchain.core.{
  Contracts,
  Hashing,
  MatchOutcome,
  ResolutionDecision,
  ResolutionPath,
  ResolutionTask
}
import org.scholarchain.entityresolution.eval.*
import org.scholarchain.entityresolution.run.Resolver

/** Gold-set evaluation (P5-WO-07). This file is in the REVIEW package on purpose: it is the only
  * code that may read human labels, and `IndependenceSpec` keeps every matching source (including
  * `Resolver`) from referring to it.
  *
  * Join key: a decision joins a queue pair and its label through `provenance.sourceRecordId ==
  * pairId` (the resolver stamps the queue pair ID there; see `Resolver.runPairs`). A decision whose
  * record ID is not a queue pair ID is counted as `decisionsNotInQueue` and never scored.
  *
  * Rules of the evaluation:
  *   - results are reported per task, per partition (CALIBRATION and HELD_OUT are never pooled) and
  *     per decision path; a chain-converted conflict is attributed to its ORIGINATING path;
  *   - every ratio carries its numerator and denominator; an empty denominator is `null`, never 0;
  *   - abstentions (UNRESOLVED) and conflicts are counted in the confusion, in coverage and in the
  *     recall denominator, never silently dropped;
  *   - candidate-generation coverage (did the pair reach the classifier?) is separate from
  *     classification recall (did the classifier accept it?);
  *   - `er-evaluation/7` (P13B-A3a, human decision D-C (b)): the `evaluate` command is RETIRED
  *     (`EvaluateCli` refuses every split manifest, [[retiredCommandRefusal]]). This object is a
  *     LIBRARY: [[prepare]] takes only a `StratifiedSplit.VerifiedSplit` (a FROZEN
  *     entity-work-grouped-split/7 manifest that passed the full verification), so no `/5` or `/6`
  *     manifest can reach it. The report carries the HELD_OUT partition only; the CALIBRATION
  *     sections, the threshold-sensitivity table (`calibrationThresholdSensitivity`, a `withheld`
  *     marker) and every prediction line of a CALIBRATION pair are withheld
  *     (`calibrationWithheld`): no calibration or threshold feature is in scope. The `/7` held-out
  *     command is `evaluate-held-out` (`SplitV7Cli`, `HeldOutReport`). (`CalibrationLabels`,
  *     [[sensitivityScored]] and [[sensitivity]] stay as library functions; no command uses them.)
  *   - the report is a pure function of its inputs: nothing in it is read from a clock or a random
  *     source. ([[prepare]] validates `reviewedAt` against the time it is given, so whether a label
  *     file is accepted can depend on that time.)
  *   - the policy calibration of the run is reported per task and compared with the labels and
  *     split evaluated here (`PolicyBinding`; limits documented there). A run whose binding is not
  *     valid (`status = INVALID`: policy calibrated on another split or labels, wrong recorded
  *     partition, policy hash not the bundled one, a supplied batch manifest that cannot be bound
  *     to the split and the queue) is NEVER returned under the ordinary names: [[evaluate]] returns
  *     only `*.INVALID.*` artifacts, every one of which carries `status = INVALID` with the reasons
  *     (`Output.valid = false`). `passesGate` is the only gate predicate and treats INVALID, a
  *     missing status and `heldOutValid = false` as failing.
  *   - the split's binding to the frozen labeling batch is reported (`BatchBinding`); labelled
  *     pairs outside the batch are counted and listed (`outsideBatchPairIds`: bare pair IDs,
  *     capped, of EITHER partition, with no score or outcome), not refused. A `/7` manifest records
  *     no `batchManifestSha256`, so a supplied batch manifest always makes the binding INVALID.
  *   - a DISPUTED label with a decisive value (MATCH / NON_MATCH) is EXCLUDED from every decisive
  *     metric (precision, recall, F1, confusion, coverage, threshold sensitivity, and the gold of
  *     candidate recall). It is counted in `labelCounts.disputedExcluded`. It is scored only when
  *     its label row carries a final status (for example ADJUDICATED, given by a human).
  */
object EvaluationTool {
  val Version = "er-evaluation/7"
  val ReportFile = "evaluation-report.json"
  val PredictionsFile = "predictions.jsonl"
  val InvalidReportFile = "evaluation-report.INVALID.json"
  val InvalidPredictionsFile = "predictions.INVALID.jsonl"
  val ListCap = 100
  val StatusValid = "VALID"
  val StatusInvalid = "INVALID"

  /** The one gate predicate over a parsed report (evaluation or candidate recall): true only when
    * `status` is `VALID`, `heldOutValid` is PRESENT and the JSON boolean true (absent, any other
    * type or value fails) and `invalidReasons`, when present, is empty. A report without a `status`
    * or without `heldOutValid` (an older tool, a hand-made file, a candidate-recall report made
    * without `--run-dir`) does NOT pass; INVALID never passes.
    */
  def passesGate(report: ujson.Value): Boolean =
    scala.util
      .Try {
        val o = report.obj
        o.get("status").exists(_.strOpt.contains(StatusValid)) &&
        o.get("heldOutValid").exists(_.boolOpt.contains(true)) &&
        o.get("invalidReasons").forall(_.arr.isEmpty)
      }
      .getOrElse(false)

  /** Report keys whose WHOLE subtree is marked INVALID: every JSON object under `results` (the
    * partition and task sections, `candidateGeneration`, the by-path containers, error lists, ...)
    * and under `calibrationThresholdSensitivity` (the task nodes, the rows and their results).
    */
  val InvalidSubtrees: Vector[String] = Vector("results", "calibrationThresholdSensitivity")

  /** Marks the report INVALID, in place (`status` and `invalidReasons` on the object). Every node
    * with a `confusion`, an error list with `items`, a by-path container, and EVERY object under
    * [[InvalidSubtrees]] is marked, so no object that carries a number of an invalid HELD_OUT
    * evaluation is left without the marker. Used for the diagnostic output only.
    */
  def markInvalid(v: ujson.Value, reasons: Seq[String]): Unit = {
    def mark(o: ujson.Obj): Unit = {
      o("status") = StatusInvalid
      o("invalidReasons") = ujson.Arr.from(reasons.map(ujson.Str(_)))
    }
    def walk(x: ujson.Value): Unit = x match {
      case o: ujson.Obj =>
        if (Seq("confusion", "items", "byPath").exists(o.value.contains)) mark(o)
        o.value.values.toVector.foreach(walk)
      case a: ujson.Arr => a.value.foreach(walk)
      case _            => ()
    }
    walk(v)
    v match {
      case o: ujson.Obj =>
        InvalidSubtrees.foreach(k => o.value.get(k).foreach(markAllObjects(_, reasons)))
      case _ => ()
    }
  }

  /** Marks `x` and every JSON object below it INVALID, in place. */
  def markAllObjects(x: ujson.Value, reasons: Seq[String]): Unit = x match {
    case o: ujson.Obj =>
      o("status") = StatusInvalid
      o("invalidReasons") = ujson.Arr.from(reasons.map(ujson.Str(_)))
      o.value.values.toVector.foreach(markAllObjects(_, reasons))
    case a: ujson.Arr => a.value.foreach(markAllObjects(_, reasons))
    case _            => ()
  }

  /** A PROBABILISTIC decision the resolver recorded as an in-band cross-script decision (a
    * `GUARD_<class>` reason code, `er-resolve/8`). A threshold-sensitivity table never
    * re-thresholds it: a higher accept threshold would count a pair the safety guard holds as
    * ACCEPTED, like the guarded rows on the deterministic path (never re-thresholded). A run made
    * before `er-resolve/8` has no such code, and its in-band rows cannot be told apart.
    */
  def isGuardedInBand(d: ResolutionDecision): Boolean =
    d.reasonCodes.exists(_.startsWith("GUARD_"))

  /** THE input rule of any threshold-sensitivity table (P13B-A3a restates it, review round 2
    * finding 5: no command produces such a table today, and [[sensitivity]] is the only remaining
    * table function, so its input is built here and nowhere else). From `(pairId, decision)` rows
    * it keeps a pair only when its ORIGINATING path ([[originPath]]) is PROBABILISTIC, its outcome
    * is not CONFLICT, it has a score, it is NOT a guarded in-band cross-script decision
    * ([[isGuardedInBand]]) and it is a CALIBRATION pair (`labels`; there is no way to build
    * [[CalibrationLabels]] from HELD_OUT rows). Returns the scored pairs and the number of
    * CALIBRATION pairs left out because the guard holds them.
    */
  def sensitivityScored(
      rows: Vector[(String, ResolutionDecision)],
      labels: CalibrationLabels
  ): (Vector[(String, Double)], Int) = {
    val eligible = rows.filter { (id, d) =>
      labels.gold.contains(id) && originPath(d)._1 == ResolutionPath.PROBABILISTIC &&
      d.outcome != MatchOutcome.CONFLICT && d.score.isDefined
    }
    val (guarded, kept) = eligible.partition((_, d) => isGuardedInBand(d))
    (kept.map((id, d) => id -> d.score.get), guarded.size)
  }

  /** Accept and reject threshold grid for the CALIBRATION sensitivity table. */
  val SensitivityGrid: Vector[(Double, Double)] =
    (for (a <- Vector(0.6, 0.7, 0.8, 0.9); r <- Vector(0.2, 0.3, 0.4)) yield (a, r))

  def taskOf(t: Task): ResolutionTask = t match {
    case Task.RESEARCHER_IDENTITY => ResolutionTask.RESEARCHER_IDENTITY
    case Task.WORK_RESOLUTION     => ResolutionTask.WORK
  }

  /** Everything read from a ResolveCli run directory. */
  final case class LoadedRun(
      runId: String,
      manifestSha256: String,
      manifest: ujson.Value,
      decisions: Vector[ResolutionDecision],
      overflowPairIds: Set[String],
      invalidPairIds: Set[String]
  )

  private def lines(text: String) = text.linesIterator.filter(_.trim.nonEmpty).toVector

  /** Parses a run `manifest.json` and checks the fields both `evaluate` and `candidate-recall`
    * read: a JSON object whose `runId` and `input.sha256` are strings, and whose `labelsRead` is
    * absent or the JSON boolean `false` (P5-WO-22; a run that read labels is refused by both
    * tools). Never throws.
    */
  def runManifestShape(text: String): Either[String, ujson.Value] =
    scala.util
      .Try {
        val m = SafeJson.parse(text)
        m.obj("runId").str
        m.obj("input").obj("sha256").str
        m
      }
      .toEither
      .left
      .map(e => s"run manifest.json is not a readable run manifest: ${e.getClass.getSimpleName}")
      .flatMap(m =>
        Either.cond(
          m.obj.get("labelsRead").forall(_.boolOpt.contains(false)),
          m,
          "run manifest says labels were read (or labelsRead is not a boolean false); refusing"
        )
      )
      // round 15 human decision 4: the manifest schema is checked. A `resolution-manifest-v1` run
      // (written before er-resolve/9 and before the v2 fields) is REFUSED, not read: its decisions
      // carry the old identity rule. The migration is to re-run `resolve`.
      .flatMap { m =>
        val schema = m.obj.get("manifestSchemaVersion").flatMap(_.strOpt).getOrElse("")
        Either.cond(
          schema == Resolver.ManifestSchema,
          m,
          s"run manifest schema '$schema' is not '${Resolver.ManifestSchema}': it was written by an " +
            "older resolver; re-run resolve (resolution-manifest-v1 runs are refused, not migrated)"
        )
      }

  /** Pure loader over file contents (`files`: path relative to the run directory to text). */
  def loadRun(files: Map[String, String]): Either[String, LoadedRun] =
    for {
      mText <- files.get("manifest.json").toRight("run directory has no manifest.json")
      m <- runManifestShape(mText)
      ds <- {
        val paths = files.keys.toVector
          .filter(p => p.startsWith("decisions/") && p.endsWith("/decisions.jsonl"))
          .sorted
        paths.foldLeft[Either[String, Vector[ResolutionDecision]]](Right(Vector.empty)) {
          (acc, p) =>
            acc.flatMap { a =>
              lines(files(p)).zipWithIndex
                .foldLeft[Either[String, Vector[ResolutionDecision]]](Right(a)) {
                  case (acc2, (l, i)) =>
                    acc2.flatMap(a2 =>
                      SafeJson
                        .check(l)
                        .toLeft(())
                        .left
                        .map(r => s"$p line ${i + 1}: ${r._2}")
                        .flatMap(_ =>
                          Contracts
                            .read[ResolutionDecision](l)
                            .left
                            .map(vs => s"$p line ${i + 1}: ${vs.take(2).mkString("; ")}")
                            .map(a2 :+ _)
                        )
                    )
                }
            }
        }
      }
    } yield {
      def ids(p: String): Set[String] =
        lines(files.getOrElse(p, ""))
          .flatMap(l => scala.util.Try(SafeJson.parse(l)("pairId").str).toOption)
          .toSet
      LoadedRun(
        m("runId").str,
        Hashing.textHash(mText),
        m,
        ds,
        ids("overflow/overflow-input.jsonl"),
        ids("invalid/invalid-input.jsonl")
      )
    }

  /** The path that produced a decision: a chain-converted conflict reports the path of the decision
    * it replaced (`chain-conflict.from=PATH/OUTCOME` in `rulesFired`).
    */
  def originPath(d: ResolutionDecision): (ResolutionPath, Boolean) =
    d.rulesFired
      .find(_.startsWith("chain-conflict.from="))
      .flatMap { r =>
        val from = r.stripPrefix("chain-conflict.from=").takeWhile(_ != '/')
        scala.util.Try(ResolutionPath.valueOf(from)).toOption
      }
      .map(_ -> true)
      .getOrElse(d.path -> false)

  /** Pair IDs of the DISPUTED labels that carry a decisive value. These rows are outside every
    * decisive metric (see the class header rules); UNSURE rows are already outside it.
    */
  def disputedDecisiveIds(labels: Vector[Label]): Set[String] =
    labels
      .filter(l => l.adjudicationStatus == LabelFile.Disputed && l.value != LabelValue.UNSURE)
      .map(_.pairId)
      .toSet

  /** Labels of the CALIBRATION partition only. There is no way to build this from HELD_OUT rows;
    * every threshold or rule tuning function takes this type.
    */
  final class CalibrationLabels private (val gold: Map[String, Boolean]) {
    def size: Int = gold.size
  }
  object CalibrationLabels {
    def from(assignments: Vector[Assignment]): CalibrationLabels =
      new CalibrationLabels(
        assignments
          .filter(a => a.split == Split.CALIBRATION && a.label != LabelValue.UNSURE)
          .map(a => a.pairId -> (a.label == LabelValue.MATCH))
          .toMap
      )

    /** The partition guard: tuning is allowed on CALIBRATION only. P13B-A3a (review round 3 finding
      * 3): the messages name no command-line flag value, because no command takes a tuning
      * partition any more (`--sensitivity-partition` went with the retired `evaluate`).
      */
    def requirePartition(requested: String): Either[String, Unit] =
      requested match {
        case "CALIBRATION" => Right(())
        case "HELD_OUT"    =>
          Left(
            "refused: HELD_OUT labels are never used for threshold or rule tuning; tuning may read only the CALIBRATION pairs of a fully verified FROZEN entity-work-grouped-split/7 manifest (calibration-inputs)"
          )
        case other =>
          Left(
            s"unknown partition '$other': the partitions are CALIBRATION and HELD_OUT, and only CALIBRATION pairs may be used for tuning"
          )
      }
  }

  /** Threshold sensitivity of the PROBABILISTIC decisions of one task, from CALIBRATION labels.
    * `scored` must come from [[sensitivityScored]] (the guarded in-band rule).
    */
  def sensitivity(
      scored: Vector[(String, Double)],
      labels: CalibrationLabels,
      grid: Vector[(Double, Double)] = SensitivityGrid
  ): Vector[SensitivityRow] = Metrics.thresholdSensitivity(scored, labels.gold, grid)

  // ---- JSON helpers ----

  private def round6(x: Double): Double =
    BigDecimal(x).setScale(6, BigDecimal.RoundingMode.HALF_EVEN).toDouble
  private def num(n: Int): ujson.Value = ujson.Num(n.toDouble)

  private def ratio(numerator: Int, denominator: Int): ujson.Obj =
    ujson.Obj(
      "value" -> (if (denominator == 0) ujson.Null
                  else ujson.Num(round6(numerator.toDouble / denominator))),
      "numerator" -> num(numerator),
      "denominator" -> num(denominator)
    )

  private def optNum(o: Option[Double]): ujson.Value =
    o.fold[ujson.Value](ujson.Null)(x => ujson.Num(round6(x)))

  private def confusionJson(c: Confusion): ujson.Obj =
    ujson.Obj(
      "tp" -> num(c.tp),
      "fp" -> num(c.fp),
      "tn" -> num(c.tn),
      "fn" -> num(c.fn),
      "unresolvedMatch" -> num(c.unresolvedMatch),
      "unresolvedNonMatch" -> num(c.unresolvedNonMatch),
      "conflictMatch" -> num(c.conflictMatch),
      "conflictNonMatch" -> num(c.conflictNonMatch)
    )

  /** One stratum: counts, every ratio with numerator and denominator, `empty` when n is 0.
    * `noDecisionMatch` adds labelled MATCH pairs that never reached the classifier to the
    * end-to-end recall denominator.
    */
  def stratumJson(
      s: StratumMetrics,
      noDecisionMatch: Int = 0,
      noDecisionAll: Int = 0
  ): ujson.Obj = {
    val c = s.confusion
    val decided = c.tp + c.fp + c.tn + c.fn
    ujson.Obj(
      "n" -> num(c.total),
      "empty" -> ujson.Bool(c.total == 0),
      "confusion" -> confusionJson(c),
      "precision" -> ratio(c.tp, c.tp + c.fp),
      "recall" -> ratio(c.tp, c.goldPositives),
      "recallAmongDecided" -> ratio(c.tp, c.tp + c.fn),
      "recallEndToEnd" -> ratio(c.tp, c.goldPositives + noDecisionMatch),
      "f1" -> optNum(s.f1),
      // f1 = 2PR/(P+R) with P = precision and R = `recall`; R's denominator is the labelled MATCH
      // pairs WITH a decision (UNRESOLVED and CONFLICT count, a pair with no decision does not)
      "f1Denominators" -> ujson.Obj(
        "precision" -> num(c.tp + c.fp),
        "recall" -> num(c.goldPositives)
      ),
      "coverage" -> ratio(decided, c.total + noDecisionAll),
      "unresolvedRate" -> ratio(c.unresolvedMatch + c.unresolvedNonMatch, c.total + noDecisionAll),
      "conflictRate" -> ratio(c.conflictMatch + c.conflictNonMatch, c.total + noDecisionAll)
    )
  }

  private def hexSha(text: String): String = Hashing.textHash(text)

  /** Everything the evaluation needs, already validated. */
  final case class Inputs(
      queue: Vector[QueueEntry],
      queueSha256: String,
      labels: Vector[Label],
      labelsSha256: String,
      splitManifest: ujson.Value,
      assignments: Vector[Assignment],
      run: LoadedRun,
      allAssignments: Vector[Assignment] = Vector.empty,
      batch: Option[BatchBinding.Batch] = None
  )

  /** `valid` is false (and `invalidReasons` non-empty) when the HELD_OUT binding is not valid; then
    * `files` holds only `*.INVALID.*` artifacts, each marked. No command writes them (the
    * `--allow-invalid-held-out` diagnostic went with the retired `evaluate`, P13B-A3a).
    */
  final case class Output(
      files: Map[String, String],
      warnings: Vector[String] = Vector.empty,
      valid: Boolean = true,
      invalidReasons: Vector[String] = Vector.empty
  )

  /** P13B-A3a. What this library withholds from every report (`calibrationWithheld` and the
    * `calibrationThresholdSensitivity` marker): no calibration or threshold feature is in scope,
    * and calibration reads CALIBRATION pairs only through `calibration-inputs`.
    */
  val WithheldNote: String =
    "This library reports the HELD_OUT partition of a fully verified FROZEN entity-work-grouped-split/7 manifest only. Every CALIBRATION metric section, the threshold-sensitivity table and every per-pair score, prediction line or error listing of a CALIBRATION pair are withheld: no calibration or threshold feature is in scope, and calibration reads CALIBRATION pairs only through calibration-inputs. entity-work-grouped-split/6 and every earlier split version are HISTORY (their results stay in the committed Phase 5 reports); no command evaluates them."

  /** The withheld-section marker used in place of a CALIBRATION section or the sensitivity table.
    */
  def withheldJson(splitVersion: String): ujson.Obj =
    ujson.Obj("withheld" -> true, "splitVersion" -> splitVersion, "note" -> WithheldNote)

  /** Why a threshold-sensitivity request is refused. No command takes one any more (the
    * `--sensitivity-partition` flag went with the retired `evaluate`, P13B-A3a); a HELD_OUT request
    * keeps the partition guard's own message, and no message names a flag value (review round 3
    * finding 3).
    */
  def sensitivityRefusal(requested: String): String =
    CalibrationLabels
      .requirePartition(requested)
      .fold(
        identity,
        _ =>
          "refused: no command produces a threshold-sensitivity table (the evaluate command is retired, P13B-A3a; no calibration or threshold feature is in scope). " + WithheldNote
      )

  /** P13B-A3a, human decision D-C (b): the refusal of the RETIRED commands `evaluate` and
    * `candidate-recall`. They refuse every split manifest, whatever its version or status (exit 1,
    * nothing written): a `/7` split is evaluated only by `evaluate-held-out`, and `/5`-`/6` splits
    * are history whose results stay in the committed Phase 5 reports. `splitManifestText` (when the
    * `--split-manifest` file could be read) only selects the explanation; nothing else is read.
    */
  def retiredCommandRefusal(command: String, splitManifestText: Option[String]): Vector[String] = {
    val parsed =
      splitManifestText.flatMap(t => scala.util.Try(SafeJson.parse(t)).toOption.flatMap(_.objOpt))
    val status = parsed.flatMap(_.get("status").flatMap(_.strOpt))
    val version = parsed.flatMap(_.get("splitVersion").flatMap(_.strOpt))
    val specific = (splitManifestText, parsed) match {
      case (None, _) =>
        s"no readable --split-manifest was given (only a regular file of at most ${EvaluateCli.RetiredManifestMaxBytes} bytes is read)."
      case (_, None)    => "the --split-manifest is not a readable JSON object."
      case (_, Some(o)) =>
        if (status.contains(StratifiedSplit.StatusDryRun)) StratifiedSplit.DryRunRefusal
        else if (o.contains("status") || version.contains(StratifiedSplit.Version))
          s"the split manifest is ${StratifiedSplit.Version} (status ${status.getOrElse("missing")}): a /7 split is evaluated only by evaluate-held-out."
        else
          s"the split manifest is ${version.getOrElse("of an unknown version")}, a pre-/7 history split: it is refused outright."
    }
    Vector(
      s"REFUSED: $command is retired (P13B-A3a, human decision D-C (b)); it computes no metric from any split manifest and writes nothing.",
      specific,
      s"A FROZEN ${StratifiedSplit.Version} split is evaluated only by evaluate-held-out (ReviewCli evaluate-held-out, see the module README).",
      "entity-work-grouped-split/5 and /6 are history: their results stay in the committed Phase 5 reports and are not recomputed."
    )
  }

  /** Validates the inputs and builds [[Inputs]] from a VERIFIED frozen `/7` split (the only split
    * this library accepts; `StratifiedSplit.verifiedFrozen` is the only way to one). `labelsText`
    * and `queueText` must be the files the split was made from (their sha256 are compared with the
    * manifest); a supplied batch manifest is parsed and bound in [[evaluate]] (a `/7` manifest
    * records no batch, so it makes the binding INVALID); the run must be made from this queue.
    */
  def prepare(
      queueText: String,
      labelsText: String,
      split: StratifiedSplit.VerifiedSplit,
      runFiles: Map[String, String],
      now: java.time.Instant,
      reviewerCheck: String => Option[String] = LabelFile.reviewerProblem,
      batchManifestText: Option[String] = None
  ): Either[String, Inputs] = {
    val qSha = SourceRecords.sha256(queueText.getBytes(StandardCharsets.UTF_8))
    val lSha = SourceRecords.sha256(labelsText.getBytes(StandardCharsets.UTF_8))
    val manifest = split.manifest
    for {
      queue <- QueueIO.read(queueText).left.map(_.take(3).mkString("; "))
      rep <- LabelFile.validateWith(labelsText, queue, now, reviewerCheck)
      _ <- Either.cond(
        rep.rejected.isEmpty,
        (),
        s"label file has ${rep.rejected.size} rejected rows; fix them first (validate-labels)"
      )
      _ <- splitBinding(manifest, lSha, qSha)
      batch <- batchManifestText match {
        case None    => Right(None)
        case Some(t) => BatchBinding.parse(t).map(Some(_))
      }
      run <- loadRun(runFiles)
      runInput = run.manifest("input")("sha256").str.stripPrefix("sha256:")
      _ <- Either.cond(
        runInput == hexSha(queueText).stripPrefix("sha256:"),
        (),
        s"run was made from a different queue (run input sha256 $runInput, queue $qSha)"
      )
      inputs <- scala.util
        .Try {
          // N4: the label of every assignment is read from the validated label file, never from
          // the manifest (verify above also fails on any mismatch).
          val fileLabel = rep.accepted.map(l => l.pairId -> l.value).toMap
          val assigns = manifest("assignments").arr.toVector.map { r =>
            val id = r("pairId").str
            val q = queue.find(_.pairId == id)
            Assignment(
              id,
              Task.valueOf(r("task").str),
              Split.valueOf(r("split").str),
              r("componentKey").str,
              q.map(_.groupKeys).getOrElse(Vector.empty),
              fileLabel(id)
            )
          }
          // `assignments` holds the DECISIVE pairs (MATCH, NON_MATCH) only, and not DISPUTED pairs
          // (see disputedDecisiveIds): UNSURE pairs are
          // assigned with their component but are excluded from every metric and from calibration
          val disputed = disputedDecisiveIds(rep.accepted)
          Inputs(
            queue,
            qSha,
            rep.accepted,
            lSha,
            manifest,
            assigns.filter(a => a.label != LabelValue.UNSURE && !disputed.contains(a.pairId)),
            run,
            assigns,
            batch
          )
        }
        .toEither
        .left
        .map(e => s"split manifest unreadable: ${e.getMessage}")
    } yield inputs
  }

  /** The label file and queue must be the ones the verified split was made from (its recorded
    * `labelsSha256` and `queueSha256`; a corrected label file is evaluated by `evaluate-held-out`
    * through its replayed provenance chain, not here).
    */
  private def splitBinding(
      manifest: ujson.Value,
      labelsSha256: String,
      queueSha256: String
  ): Either[String, Unit] = {
    def rec(k: String) = scala.util.Try(manifest(k).str).toOption
    if (!rec("labelsSha256").contains(labelsSha256))
      Left(
        s"split check failed: the label file (sha256 $labelsSha256) is not the one the verified split was made from"
      )
    else if (!rec("queueSha256").contains(queueSha256))
      Left(
        s"split check failed: the queue (sha256 $queueSha256) is not the one the verified split was made from"
      )
    else Right(())
  }

  /** Label file + verified split only (no run): the library input of `CandidateRecallTool.report`.
    */
  def prepareLabelsOnly(
      queueText: String,
      labelsText: String,
      split: StratifiedSplit.VerifiedSplit,
      now: java.time.Instant,
      reviewerCheck: String => Option[String] = LabelFile.reviewerProblem
  ): Either[String, LabelsInputs] = {
    val qSha = SourceRecords.sha256(queueText.getBytes(StandardCharsets.UTF_8))
    val lSha = SourceRecords.sha256(labelsText.getBytes(StandardCharsets.UTF_8))
    val manifest = split.manifest
    for {
      queue <- QueueIO.read(queueText).left.map(_.take(3).mkString("; "))
      rep <- LabelFile.validateWith(labelsText, queue, now, reviewerCheck)
      _ <- Either.cond(
        rep.rejected.isEmpty,
        (),
        s"label file has ${rep.rejected.size} rejected rows"
      )
      _ <- splitBinding(manifest, lSha, qSha)
      inputs <- scala.util
        .Try(
          LabelsInputs(
            queue,
            assignmentsOf(manifest, queue)
              .filterNot(a => disputedDecisiveIds(rep.accepted).contains(a.pairId)),
            lSha,
            split.manifestSha256,
            manifest("splitVersion").str
          )
        )
        .toEither
        .left
        .map(e => s"split manifest unreadable: ${e.getMessage}")
    } yield inputs
  }

  final case class LabelsInputs(
      queue: Vector[QueueEntry],
      assignments: Vector[Assignment],
      labelsSha256: String,
      splitManifestSha256: String,
      splitVersion: String = StratifiedSplit.Version
  )

  private def assignmentsOf(manifest: ujson.Value, queue: Vector[QueueEntry]): Vector[Assignment] =
    manifest("assignments").arr.toVector.filter(_("label").str != "UNSURE").map { r =>
      val id = r("pairId").str
      Assignment(
        id,
        Task.valueOf(r("task").str),
        Split.valueOf(r("split").str),
        r("componentKey").str,
        queue.find(_.pairId == id).map(_.groupKeys).getOrElse(Vector.empty),
        LabelValue.valueOf(r("label").str)
      )
    }

  private final case class Row(
      a: Assignment,
      d: ResolutionDecision,
      origin: ResolutionPath,
      chain: Boolean
  ) {
    def gold: Boolean = a.label == LabelValue.MATCH
    def pred: EvalPrediction =
      EvalPrediction(a.pairId, taskOf(a.task), origin, d.outcome)
  }

  def evaluate(in: Inputs): Output = {
    val disputed: Set[String] = disputedDecisiveIds(in.labels)
    val assignments: Vector[Assignment] = in.assignments.filterNot(a => disputed.contains(a.pairId))
    val decisionByPair: Map[String, ResolutionDecision] =
      in.run.decisions.groupBy(_.provenance.sourceRecordId).collect { case (k, Seq(d)) => k -> d }
    val queueIds = in.queue.map(_.pairId).toSet
    val decisionsNotInQueue =
      in.run.decisions.count(d => !queueIds.contains(d.provenance.sourceRecordId))
    val ambiguousIds: Set[String] =
      in.run.decisions
        .groupBy(_.provenance.sourceRecordId)
        .collect { case (k, v) if v.size > 1 => k }
        .toSet
    val ambiguousJoin = ambiguousIds.size
    val rows: Vector[Row] = assignments.sortBy(a => (a.task.toString, a.pairId)).flatMap { a =>
      decisionByPair.get(a.pairId).filter(_.task == taskOf(a.task)).map { d =>
        val (o, chain) = originPath(d)
        Row(a, d, o, chain)
      }
    }
    val rowIds = rows.map(_.a.pairId).toSet
    val noDecision = assignments.filterNot(a => rowIds.contains(a.pairId))

    def noDecisionReason(a: Assignment): String =
      if (in.run.overflowPairIds.contains(a.pairId)) "OVERFLOW"
      else if (in.run.invalidPairIds.contains(a.pairId)) "INVALID"
      else "ABSENT"

    val recordedBatch0 = in.splitManifest.obj.get("batchManifestSha256").flatMap(_.strOpt)
    // P13B-A3a: the library reports the HELD_OUT partition only (calibrationWithheld)
    val partitions = Vector(Split.HELD_OUT)
    val tasks = ResolutionTask.values.toVector
    val splitVersion =
      scala.util.Try(in.splitManifest("splitVersion").str).getOrElse("(unknown)")

    def section(t: ResolutionTask, sp: Split): ujson.Obj = {
      val rs = rows.filter(r => taskOf(r.a.task) == t && r.a.split == sp)
      val nd = noDecision.filter(a => taskOf(a.task) == t && a.split == sp)
      val ndMatch = nd.count(_.label == LabelValue.MATCH)
      val gold = rs.map(r => r.a.pairId -> r.gold).toMap
      val res = Metrics.evaluate(rs.map(_.pred), gold, t)
      def guarded(r: Row) = r.d.rulesFired.contains("RI-GUARD-CROSS-SCRIPT")
      val resGuard = Metrics.evaluate(rs.filter(guarded).map(_.pred), gold, t)
      val resNoGuard = Metrics.evaluate(rs.filterNot(guarded).map(_.pred), gold, t)
      val labelledMatches = rs.count(_.gold) + ndMatch
      def pairList(ps: Vector[EvalPrediction]): Vector[ujson.Value] =
        ps.take(ListCap).map { p =>
          val r = rs.find(_.a.pairId == p.pairId).get
          ujson.Obj(
            "pairId" -> p.pairId,
            "decisionId" -> r.d.decisionId,
            "path" -> p.path.toString,
            "outcome" -> r.d.outcome.toString,
            "score" -> r.d.score.fold[ujson.Value](ujson.Null)(s => ujson.Num(round6(s))),
            "chainConverted" -> r.chain
          )
        }
      ujson.Obj(
        "labelledPairs" -> num(rs.size + nd.size),
        "pairsWithDecision" -> num(rs.size),
        "overall" -> stratumJson(res.overall, ndMatch, nd.size),
        "byPath" -> ujson.Obj.from(
          ResolutionPath.values.toVector.map(pa =>
            pa.toString -> (stratumJson(res.byPath(pa)): ujson.Value)
          )
        ),
        "crossScriptGuardHeld" -> {
          val j = stratumJson(resGuard.overall)
          j("note") =
            "decisions held UNRESOLVED by RI-GUARD-CROSS-SCRIPT (cross-script names, no independent evidence). They are recorded on the DETERMINISTIC_BIBLIOGRAPHIC path (core contract) and are counted in byPath for that path; byPathExcludingCrossScriptGuard shows the path view without them"
          j
        },
        "byPathExcludingCrossScriptGuard" -> ujson.Obj.from(
          ResolutionPath.values.toVector.map(pa =>
            pa.toString -> (stratumJson(resNoGuard.byPath(pa)): ujson.Value)
          )
        ),
        "candidateGeneration" -> ujson.Obj(
          "definition" -> "labelled MATCH pairs that reached the classifier (have a decision); NOT blocking recall",
          "labelledMatches" -> num(labelledMatches),
          "reachedClassifier" -> num(rs.count(_.gold)),
          "recall" -> ratio(rs.count(_.gold), labelledMatches),
          "noDecision" -> ujson.Obj(
            "total" -> num(nd.size),
            "overflow" -> num(nd.count(noDecisionReason(_) == "OVERFLOW")),
            "invalid" -> num(nd.count(noDecisionReason(_) == "INVALID")),
            "absent" -> num(nd.count(noDecisionReason(_) == "ABSENT"))
          ),
          "note" -> "queue pairs come from the review-queue generation rules, so this cannot measure real candidate-generation recall; run the candidate-recall command against Hadoop match-candidates output"
        ),
        "chainConvertedConflicts" -> num(rs.count(_.chain)),
        "falsePositives" -> ujson.Obj(
          "count" -> num(res.falsePositiveCount),
          "listed" -> num(math.min(ListCap, res.falsePositives.size)),
          "truncated" -> (res.falsePositives.size > ListCap),
          "items" -> ujson.Arr.from(pairList(res.falsePositives))
        ),
        "abstainOrConflictMisses" -> {
          val misses = rs
            .filter(r =>
              r.gold && (r.d.outcome == MatchOutcome.UNRESOLVED || r.d.outcome == MatchOutcome.CONFLICT)
            )
            .map(_.pred)
          ujson.Obj(
            "definition" -> "labelled MATCH, decided UNRESOLVED or CONFLICT (not false negatives: no REJECT was issued)",
            "count" -> num(misses.size),
            "listed" -> num(math.min(ListCap, misses.size)),
            "truncated" -> (misses.size > ListCap),
            "items" -> ujson.Arr.from(pairList(misses))
          )
        },
        "falseNegatives" -> ujson.Obj(
          "definition" -> "labelled MATCH, decided REJECTED (abstentions and conflicts are in the confusion, not here)",
          "count" -> num(res.falseNegativeCount),
          "listed" -> num(math.min(ListCap, res.falseNegatives.size)),
          "truncated" -> (res.falseNegatives.size > ListCap),
          "items" -> ujson.Arr.from(pairList(res.falseNegatives))
        )
      )
    }

    val binding = PolicyBinding.assess(
      in.run.manifest,
      in.labelsSha256,
      in.splitManifest("manifestSha256").str,
      tasks.map(_.toString)
    )
    // every reason the HELD_OUT numbers cannot be trusted: the policy binding per task and the
    // batch binding (a supplied batch manifest must be the one the split was frozen with, and bind
    // this queue)
    val recordedBatch = recordedBatch0
    val invalidReasons: Vector[String] =
      binding.perTask.toVector
        .sortBy(_._1)
        .flatMap((t, a) => a.invalidReason.map(r => s"$t: $r")) ++
        in.batch.toVector.flatMap(b => BatchBinding.problems(b, recordedBatch, in.queueSha256))
    val valid = invalidReasons.isEmpty
    val statusJson: ujson.Value = if (valid) StatusValid else StatusInvalid
    val reasonsJson = ujson.Arr.from(invalidReasons.map(ujson.Str(_)))
    val results = ujson.Obj.from(partitions.map { sp =>
      sp.toString -> (ujson.Obj.from(tasks.map { t =>
        val sec = section(t, sp)
        if (sp == Split.HELD_OUT) {
          val a = binding.perTask(t.toString)
          val batchReasons =
            in.batch.toVector.flatMap(b => BatchBinding.problems(b, recordedBatch0, in.queueSha256))
          val reasons = a.invalidReason.toVector ++ batchReasons
          sec("valid") = ujson.Bool(reasons.isEmpty)
          sec("invalidReason") =
            if (reasons.isEmpty) ujson.Null else ujson.Str(reasons.mkString("; "))
          // an ambiguous join (one pair id with several decisions) leaves the pair without a
          // decision (ABSENT); it warns, it does not invalidate
          if (ambiguousJoin > 0) {
            val mine = noDecision.count(n =>
              taskOf(n.task) == t && n.split == Split.HELD_OUT && ambiguousIds.contains(n.pairId)
            )
            sec("ambiguousJoinPairs") = num(mine)
            sec("warnings") = ujson.Arr(
              ujson.Str(
                s"AMBIGUOUS_JOIN: $ambiguousJoin pair id(s) of the run have more than one decision; a labelled pair among them has no decision here and is counted as ABSENT ($mine in this section)"
              )
            )
          }
        }
        t.toString -> (sec: ujson.Value)
      }): ujson.Value)
    })

    val policyOf: Map[String, String] =
      scala.util
        .Try(
          in.run.manifest("policies").obj.map((k, v) => k -> v("hash").str).toMap
        )
        .getOrElse(Map.empty)

    // P13B-A3a: no threshold-sensitivity table is produced (no threshold feature is in scope);
    // the key stays, marked as withheld
    val sens = withheldJson(splitVersion)

    def stamp(base: Seq[(String, ujson.Value)]): ujson.Obj =
      ujson.Obj.from(
        base.take(1) ++ Seq[(String, ujson.Value)]("status" -> statusJson) ++
          (if (valid) Seq.empty[(String, ujson.Value)]
           else Seq[(String, ujson.Value)]("invalidReasons" -> reasonsJson)) ++ base.drop(1)
      )
    // P13B-A3a: no prediction line (score) of a CALIBRATION pair
    val predictionLines = rows.filter(_.a.split == Split.HELD_OUT).map { r =>
      ujson.write(
        stamp(
          Seq[(String, ujson.Value)](
            "kind" -> "prediction",
            "pairId" -> r.a.pairId,
            "task" -> taskOf(r.a.task).toString,
            "partition" -> r.a.split.toString,
            "label" -> r.a.label.toString,
            "decisionId" -> r.d.decisionId,
            "outcome" -> r.d.outcome.toString,
            "reportedPath" -> r.d.path.toString,
            "originPath" -> r.origin.toString,
            "chainConverted" -> r.chain,
            "score" -> r.d.score.fold[ujson.Value](ujson.Null)(s => ujson.Num(round6(s)))
          )
        )
      )
    }
    val hashes = ujson.Obj(
      "queueSha256" -> in.queueSha256,
      "labelsSha256" -> in.labelsSha256,
      "splitManifestSha256" -> in.splitManifest("manifestSha256").str,
      "splitVersion" -> in.splitManifest("splitVersion").str,
      "runId" -> in.run.runId,
      "runManifestSha256" -> in.run.manifestSha256,
      "policyHashes" -> ujson.Obj.from(
        policyOf.toVector.sortBy(_._1).map((k, v) => k -> (ujson.Str(v): ujson.Value))
      )
    )
    val header = ujson.write(
      stamp(Seq[(String, ujson.Value)]("kind" -> "header", "tool" -> Version) ++ hashes.value.toSeq)
    )
    val predictions = (header +: predictionLines).mkString("", "\n", "\n")

    val unsure = in.labels.count(_.value == LabelValue.UNSURE)
    val all = if (in.allAssignments.isEmpty) in.assignments else in.allAssignments
    val labelCounts = ujson.Obj(
      "definition" -> "reviewed = decisive (MATCH + NON_MATCH) + UNSURE; UNSURE is human-reviewed but excluded from calibration and metrics",
      "totalReviewed" -> num(in.labels.size),
      "decisive" -> num(in.labels.count(_.value != LabelValue.UNSURE)),
      "unsure" -> num(unsure),
      "perAdjudicationStatus" -> ujson.Obj.from(
        LabelFile.AdjudicationStatuses.toVector.sorted.map(st =>
          st -> (num(in.labels.count(_.adjudicationStatus == st)): ujson.Value)
        )
      ),
      "perAdjudicationStatusDecisive" -> ujson.Obj.from(
        LabelFile.AdjudicationStatuses.toVector.sorted.map(st =>
          st -> (num(
            in.labels.count(l => l.adjudicationStatus == st && l.value != LabelValue.UNSURE)
          ): ujson.Value)
        )
      ),
      "disputedExcluded" -> num(disputed.size),
      "decisiveForMetrics" -> num(in.labels.count(_.value != LabelValue.UNSURE) - disputed.size),
      "adjudicationNote" -> "DISPUTED rows with a decisive label (MATCH / NON_MATCH) are EXCLUDED from every decisive metric (precision, recall, F1, confusion, coverage, threshold sensitivity, candidate-recall gold) and are counted in disputedExcluded. They are scored only when their label row carries a final status (for example ADJUDICATED, set by a human); no agent resolves a DISPUTED row. decisive counts the labels in the file, DISPUTED ones included; decisiveForMetrics is decisive minus disputedExcluded.",
      "perTaskPartition" -> ujson.Arr.from(for {
        t <- Task.values.toVector
        sp <- Split.values.toVector
      } yield {
        val x = all.filter(a => a.task == t && a.split == sp)
        ujson.Obj(
          "task" -> taskOf(t).toString,
          "partition" -> sp.toString,
          "reviewed" -> num(x.size),
          "decisive" -> num(
            x.count(a => a.label != LabelValue.UNSURE && !disputed.contains(a.pairId))
          ),
          "disputedExcluded" -> num(x.count(a => disputed.contains(a.pairId))),
          "unsure" -> num(x.count(_.label == LabelValue.UNSURE))
        ): ujson.Value
      }),
      "perStratumPartition" -> ujson.Arr.from(
        LabelReporting.perStratumSplit(all, in.queue, disputed)
      )
    )
    val reviewers = ujson.Arr.from(
      in.labels
        .groupBy(_.reviewer)
        .toVector
        .sortBy(_._1)
        .map((r, ls) => ujson.Obj("reviewer" -> r, "pairs" -> num(ls.size)): ujson.Value)
    )
    val report = ujson.Obj(
      "reportSchemaVersion" -> "evaluation-report-v1",
      "tool" -> Version,
      "status" -> statusJson,
      "invalidReasons" -> reasonsJson,
      "statusNote" -> "VALID: the HELD_OUT binding checks passed (recorded metadata only; see PolicyBinding limits). INVALID: the report is a diagnostic only and must never satisfy a gate; `passesGate` treats INVALID, a missing status and heldOutValid=false as failing. CALIBRATION sections are withheld (calibrationWithheld).",
      "calibrationWithheld" -> withheldJson(splitVersion),
      "metricScope" -> "PAIRWISE DECISION METRICS: every number scores one pairwise decision against one pair label. They are NOT cluster metrics (no B-cubed, cluster precision/recall or link-level evaluation of the final canonical entities), and transitive merges, cannot-link or size refusals and canonical IDs are not evaluated here.",
      "labelCounts" -> labelCounts,
      "labelCoverage" -> ujson.Arr.from(LabelReporting.coverage(all, in.queue, disputed)),
      "reviewers" -> reviewers,
      "reviewersNote" -> "distinct reviewer values with pair counts; reviewer authenticity is a manual human check",
      "joinKey" -> "decision.provenance.sourceRecordId == queue pairId == label pairId",
      "inputs" -> hashes,
      "predictionsSha256" -> hexSha(predictions),
      "counts" -> ujson.Obj(
        "labelsAccepted" -> num(in.labels.size),
        "unsureExcluded" -> num(unsure),
        "pairsInSplit" -> num(all.size),
        "decisivePairsInSplit" -> num(assignments.size),
        "pairsWithDecision" -> num(rows.size),
        "pairsWithoutDecision" -> num(noDecision.size),
        "decisionsInRun" -> num(in.run.decisions.size),
        "decisionsNotInQueue" -> num(decisionsNotInQueue),
        "ambiguousJoinKeys" -> num(ambiguousJoin)
      ),
      "denominators" -> ujson.Obj(
        "precision" -> "tp / (tp + fp)",
        "recall" -> "tp / (labelled MATCH pairs with a decision); UNRESOLVED and CONFLICT count as misses",
        "recallAmongDecided" -> "tp / (tp + fn)",
        "f1" -> "2PR / (P + R) with P = precision and R = recall (tp / labelled MATCH pairs WITH a decision); pairs with no decision (overflow, invalid, absent) are NOT in R's denominator, so f1 is not an end-to-end figure (recallEndToEnd includes them); null when P or R is null or both are 0. Each stratum lists both denominators in f1Denominators",
        "recallEndToEnd" -> "tp / (labelled MATCH pairs with a decision + labelled MATCH pairs with no decision)",
        "coverage" -> "(ACCEPTED + REJECTED) / all labelled pairs of the stratum; in `overall` that includes pairs with no decision (overflow, invalid, absent); in `byPath` only pairs with a decision on that path (a pair with no decision has no path)",
        "unresolvedRate, conflictRate" -> "UNRESOLVED (CONFLICT) / the same denominator as coverage",
        "emptyStratum" -> "a ratio with denominator 0 is null, never 0"
      ),
      "heldOutPolicy" -> "HELD_OUT results are reported with the policy as run; no threshold, rule or weight is tuned on them",
      "policyCalibration" -> binding.json,
      "heldOutValid" -> valid,
      "warnings" -> ujson.Arr.from(
        invalidReasons.map(r => ujson.Str(s"HELD_OUT results are INVALID: $r"))
      ),
      "batchBinding" -> batchBindingJson(in),
      "results" -> results,
      "calibrationThresholdSensitivity" -> sens
    )
    if (!valid) markInvalid(report, invalidReasons)
    val warnings = invalidReasons.map(r => s"HELD_OUT results are INVALID: $r")
    if (valid)
      Output(
        Map(ReportFile -> (ujson.write(report, indent = 2) + "\n"), PredictionsFile -> predictions),
        warnings
      )
    else
      Output(
        Map(
          InvalidReportFile -> (ujson.write(report, indent = 2) + "\n"),
          InvalidPredictionsFile -> predictions
        ),
        warnings,
        valid = false,
        invalidReasons = invalidReasons
      )
  }

  private def batchBindingJson(in: Inputs): ujson.Obj = {
    val recorded = in.splitManifest.obj.get("batchManifestSha256").flatMap(_.strOpt)
    def opt(o: Option[String]): ujson.Value = o.fold[ujson.Value](ujson.Null)(ujson.Str(_))
    val outside = in.batch.map(b => BatchBinding.outside(in.labels.map(_.pairId), b))
    ujson.Obj(
      "recordedBatchManifestSha256" -> opt(recorded),
      "batchManifestSupplied" -> in.batch.isDefined,
      "suppliedBatchManifestMatches" -> in.batch
        .map(b => ujson.Bool(recorded.contains(b.sha256)): ujson.Value)
        .getOrElse(ujson.Null),
      "suppliedBatchQueueMatchesQueue" -> in.batch
        .flatMap(_.queueSha256)
        .map(q => ujson.Bool(q == in.queueSha256): ujson.Value)
        .getOrElse(ujson.Null),
      "labelledPairsOutsideBatch" -> outside.fold[ujson.Value](ujson.Null)(o => num(o.size)),
      "outsideBatchPairIds" -> outside.fold[ujson.Value](ujson.Null)(o =>
        ujson.Arr.from(o.take(ListCap).map(ujson.Str(_)))
      ),
      "note" -> "report only: labelled pairs outside the frozen batch are not refused (the human chooses the label template); without --batch-manifest the count cannot be computed"
    )
  }
}
