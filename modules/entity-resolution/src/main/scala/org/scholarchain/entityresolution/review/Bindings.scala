package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets

import org.scholarchain.entityresolution.model.SafeJson
import scala.util.Try

import org.scholarchain.core.ResolutionTask
import org.scholarchain.entityresolution.policy.PolicyLoader

/** Binding of a run's policy calibration to the labels and split being evaluated (round 11, R9-3).
  *
  * A CALIBRATED policy names the label file and the split manifest it was calibrated on
  * (`calibration.labelsSha256`, `calibration.splitManifestSha256`; the run manifest copies both
  * into `policies.<TASK>.calibration`). A policy calibrated on a different split or different
  * labels may have been tuned on pairs that sit in the HELD_OUT partition being evaluated, so its
  * HELD_OUT numbers are INVALID: `evaluate` refuses to publish them (`er-evaluation/4`), and only
  * `--allow-invalid-held-out` writes a diagnostic whose every artifact is marked INVALID.
  *
  * What this check is, and is not (limits, documented on purpose):
  *   - It compares RECORDED metadata. The run manifest is not self-authenticating: it is read from
  *     a file that anyone with write access could edit, so a forged manifest that records the right
  *     hashes passes. The check catches mistakes (a run made with another policy, another label
  *     file or another split), not tampering.
  *   - Re-hash: the policy hash recorded in the run manifest is compared with the hash of the
  *     policy file bundled with THIS build (`PolicyLoader.load`). A mismatch (a run made by a build
  *     with another policy file) is INVALID. The run's own policy file is not available, so this
  *     verifies "same policy bytes as this build", not "the policy the run really used".
  *   - `calibration.splitManifestSha256` is compared with the split manifest's `manifestSha256`
  *     FIELD (the hash of the manifest body that `SplitDesign.verify` recomputes), not with the
  *     sha256 of the split manifest FILE bytes.
  *   - `calibration.partition` of a CALIBRATED policy must be `CALIBRATION` (compared since
  *     `er-evaluation/4`).
  *   - The numbers a CALIBRATED policy records under CALIBRATION are IN-SAMPLE: the policy was
  *     tuned on them. They are never an estimate of accuracy; only HELD_OUT numbers of a valid
  *     binding are, and none exists yet.
  *   - An UNCALIBRATED policy has no calibration to bind, so only the re-hash applies to it.
  */
object PolicyBinding {

  final case class TaskAssessment(
      status: String,
      json: ujson.Obj,
      bindingMatches: Boolean,
      invalidReason: Option[String]
  )

  final case class Assessment(
      perTask: Map[String, TaskAssessment],
      warnings: Vector[String]
  ) {
    def heldOutValid: Boolean = perTask.values.forall(_.bindingMatches)
    def json: ujson.Obj =
      ujson.Obj.from(perTask.toVector.sortBy(_._1).map((k, v) => k -> (v.json: ujson.Value)))
  }

  private def bare(h: String) = h.stripPrefix("sha256:")

  /** `tasks` are the task names expected in the run manifest (`ResolutionTask` names). */
  def assess(
      runManifest: ujson.Value,
      labelsSha256: String,
      splitManifestSha256: String,
      tasks: Seq[String]
  ): Assessment = {
    val policies = Try(runManifest("policies").obj).toOption
    val per = tasks.map { t =>
      val p = policies.flatMap(_.get(t))
      val status = p.flatMap(x => Try(x("status").str).toOption)
      val cal = p.flatMap(x => Try(x("calibration").obj).toOption)
      def rec(k: String): Option[String] =
        cal.flatMap(_.get(k)).flatMap(v => Try(v.str).toOption)
      val recLabels = rec("labelsSha256")
      val recSplit = rec("splitManifestSha256")
      val recPartition = rec("partition")
      val calReasons = status match {
        case None =>
          Vector("the run manifest records no policy status for this task")
        case Some("UNCALIBRATED") => Vector.empty
        case Some("CALIBRATED")   =>
          Vector(
            recLabels match {
              case None    => Some("calibration.labelsSha256 is not recorded in the run manifest")
              case Some(h) =>
                Option.when(bare(h) != bare(labelsSha256))(
                  s"policy labelsSha256 ${bare(h)} differs from the evaluated labels ${bare(labelsSha256)}"
                )
            },
            recSplit match {
              case None =>
                Some("calibration.splitManifestSha256 is not recorded in the run manifest")
              case Some(h) =>
                Option.when(bare(h) != bare(splitManifestSha256))(
                  s"policy splitManifestSha256 ${bare(h)} differs from the evaluated split ${bare(splitManifestSha256)}"
                )
            },
            recPartition match {
              case Some("CALIBRATION") => None
              case Some(other)         =>
                Some(s"calibration.partition is '$other', not CALIBRATION")
              case None => Some("calibration.partition is not recorded in the run manifest")
            }
          ).flatten
        case Some(other) => Vector(s"unknown policy status '$other'")
      }
      // re-hash: the recorded policy hash against the policy bundled with this build
      val recHash = p.flatMap(x => Try(x("hash").str).toOption)
      val bundledHash: Option[String] =
        ResolutionTask.values
          .find(_.toString == t)
          .flatMap(PolicyLoader.load(_).toOption)
          .map(_.hash)
      val hashReasons: Vector[String] = (recHash, bundledHash) match {
        case (None, _) if p.isDefined => Vector("the run manifest records no policy hash")
        case (Some(h), Some(b)) if bare(h) != bare(b) =>
          Vector(
            s"policy hash ${bare(h)} recorded in the run manifest is not the policy bundled with this build (${bare(b)})"
          )
        case (Some(_), None) => Vector("the bundled policy for this task cannot be loaded")
        case _               => Vector.empty
      }
      val reasons = calReasons ++ hashReasons
      val reason =
        Option.when(reasons.nonEmpty) {
          val parts =
            Option
              .when(calReasons.nonEmpty)(
                "policy calibrated on another split or labels: " + calReasons.mkString("; ")
              )
              .toVector ++ hashReasons
          parts.mkString("; ")
        }
      def opt(o: Option[String]): ujson.Value = o.fold[ujson.Value](ujson.Null)(ujson.Str(_))
      val j = ujson.Obj(
        "status" -> opt(status),
        "policyHash" -> opt(p.flatMap(x => Try(x("hash").str).toOption)),
        "recordedLabelsSha256" -> opt(recLabels),
        "recordedSplitManifestSha256" -> opt(recSplit),
        "recordedPartition" -> opt(recPartition),
        "bundledPolicyHash" -> opt(bundledHash),
        "policyHashMatchesBundled" -> ujson.Bool(
          recHash.zip(bundledHash).exists((a, b) => bare(a) == bare(b))
        ),
        "evaluatedLabelsSha256" -> ujson.Str(bare(labelsSha256)),
        "evaluatedSplitManifestSha256" -> ujson.Str(bare(splitManifestSha256)),
        "bindingMatchesInputs" -> ujson.Bool(reason.isEmpty),
        "invalidReason" -> opt(reason)
      )
      t -> TaskAssessment(status.getOrElse("UNKNOWN"), j, reason.isEmpty, reason)
    }.toMap
    val warnings = per.toVector.sortBy(_._1).collect {
      case (t, a) if a.invalidReason.isDefined =>
        s"$t: HELD_OUT results are INVALID: ${a.invalidReason.get}"
    }
    Assessment(per, warnings)
  }
}

/** Binding of a frozen split to the frozen labeling batch (round 11, R9-4). The split manifest
  * records `batchManifestSha256` (sha256 of the batch manifest file bytes) when `freeze-split` is
  * given `--batch-manifest`; a labelled pair that is not in the batch is reported, not refused (the
  * human chooses the label template).
  */
object BatchBinding {
  final case class Batch(sha256: String, queueSha256: Option[String], pairIds: Set[String])

  /** Reasons a supplied batch manifest cannot be bound to the evaluated queue and split (empty when
    * it can). `recorded` is the split manifest's `batchManifestSha256`: none recorded, or a
    * recorded sha256 other than the supplied file's (P13B-A3c: the same exact comparison as the
    * report's `suppliedBatchManifestMatches`), is a reason; so is any queue problem.
    */
  def problems(b: Batch, recorded: Option[String], queueSha256: String): Vector[String] =
    (recorded match {
      case None =>
        Vector(
          "the split manifest records no batchManifestSha256 (the split was frozen without --batch-manifest): the supplied batch manifest cannot be bound to the split"
        )
      case Some(r) if r != b.sha256 =>
        Vector(
          s"the supplied batch manifest (sha256 ${b.sha256}) is not the batch the split was frozen with (batchManifestSha256 $r)"
        )
      case Some(_) => Vector.empty
    }) ++ queueProblems(b, queueSha256)

  /** THE queue rule for a batch manifest (P5-WO-29 F5; one implementation, used by `evaluate` and
    * by `freeze-split`): a batch that records no queueSha256 binds to no queue and is refused, and
    * a batch that records another queue is refused.
    */
  def queueProblems(b: Batch, queueSha256: String): Vector[String] =
    b.queueSha256 match {
      case None =>
        Vector("the batch manifest records no queueSha256, so it cannot be bound to a queue")
      case Some(q) =>
        Option
          .when(q != queueSha256)(
            s"the batch manifest binds queue sha256 $q, not the queue $queueSha256"
          )
          .toVector
    }

  def parse(text: String): Either[String, Batch] =
    Try {
      val j = SafeJson.parse(text)
      Batch(
        SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8)),
        Try(j("queueSha256").str).toOption,
        j("pairs").arr.map(_("pairId").str).toSet
      )
    }.toEither.left.map(e => s"batch manifest unreadable: ${e.getMessage}")

  def outside(labelledPairIds: Iterable[String], b: Batch): Vector[String] =
    labelledPairIds.filterNot(b.pairIds.contains).toVector.sorted
}
