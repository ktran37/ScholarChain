package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.collection.mutable

enum Split {
  case CALIBRATION, HELD_OUT
}

final case class Assignment(
    pairId: String,
    task: Task,
    split: Split,
    componentKey: String,
    groupKeys: Vector[String],
    label: LabelValue
)

/** Deterministic entity/work-grouped calibration versus held-out split
  * `entity-work-grouped-split/6`.
  *
  * Grouping keys (from the queue entry, see README): `work:<canonical DOI or source record>` for
  * every side, `orcid:<iD>`, `oaauthor:<id>` and `name:<folded name + DBLP suffix>` for researcher
  * mentions. Pairs that share any key (across both tasks) form one component; a component is
  * assigned as a whole, so one entity, one work or one duplicate pair can never sit in both splits.
  * Assignment: `bucket = (first 8 bytes of SHA-256(seed 0x00 componentKey) as an unsigned number)
  * mod 100`; `bucket < calibrationPercent` means CALIBRATION, otherwise HELD_OUT. The component key
  * is the smallest group key of the component. The split is not stratified: class balance is
  * reported after the fact, and empty strata are reported, not repaired.
  *
  * UNSURE (version 2, human decision 2026-11-06): an UNSURE pair is human-reviewed. It takes part
  * in the grouping and is assigned with its component, so its entity or work can never sit in both
  * splits; it is excluded from calibration and from every metric. All reports give reviewed,
  * decisive (MATCH + NON_MATCH) and UNSURE counts apart.
  *
  * Version 3 (round 11): the manifest may carry `batchManifestSha256`, the sha256 of the frozen
  * labeling-batch manifest file the labels were meant for. The field is absent when no batch
  * manifest was supplied. Assignments are unchanged.
  *
  * Version 4 (P5-WO-26): the manifest adds the descriptive field `countsByAdjudicationStatus`
  * (reviewed labels per `adjudicationStatus`, so a human can see how many DISPUTED rows there are;
  * DISPUTED rows currently count as decisive). Assignments are unchanged: the same labels give the
  * same assignments under /3 and /4. `verify` recomputes every descriptive field.
  *
  * Version 5 (P5-WO-29, review round 11 F1): components are computed over the WHOLE queue (every
  * entry, every group key, both tasks), not over the labelled pairs only. An unlabelled pair that
  * shares a key with two labelled pairs now joins them into one component, so they get the same
  * split and component key. ASSIGNMENTS CHANGE for such queues: a /4 manifest that has an
  * unlabelled bridge does not recompute under /5 and `verify` refuses it. The leakage check now
  * also runs on the queue-level components. No /4 split is frozen in the repository.
  *
  * Version 6 (P5-WO-42, metadata and provenance ONLY): the manifest adds the field
  * `labelValidatorVersion`, the validator version (`LabelFile.ValidatorVersion`,
  * `review-label-validator/1`) the labels were accepted with. Seed, percentage, bucket function,
  * component key and every assignment are UNCHANGED: the same labels and queue give the same
  * assignments under /5 and /6. Compatibility: a /5 manifest stays readable and verifies; it
  * records no validator version, and `labelValidatorVersion` reports "validator version not
  * recorded". A /6 manifest must carry the field, and a value other than
  * `LabelFile.ValidatorVersion` is reported.
  *
  * Version 7 (P13B-A1, Phase 13b decision 3; implementation [[StratifiedSplit]]): a NEW design with
  * its own seed `scholarchain-er-split-seed/v2`; /6 stays readable and verifiable through this
  * object (`Version`, `Seed`, `verify` are unchanged and remain the /6 rules). /7 is stratified by
  * task x label x source (source `rule-2` when the pairId is in the rule-2 label file, else
  * `200-batch`; a MATCH of either source joins its task's MATCH stratum), with a 40 % HELD_OUT
  * target per stratum (`(80n + 100) / 200`, round half up). Components are whole-queue components
  * as in /5-/6; every component stays whole except the one with the most labelled pairs (ties:
  * smallest key), which is DIVIDED pair by pair. The division is a stated heuristic, not an exact
  * optimum: per restart (8 restarts) a seeded greedy start, then 200,000 steps of seeded simulated
  * annealing whose moves keep every per-stratum HELD_OUT count fixed, minimising lexicographically
  * (per-stratum deviation, number of group keys carried by both a CALIBRATION and a HELD_OUT pair,
  * number of HELD_OUT pairs carrying such a key); best restart by that cost, then lowest restart
  * number. Same inputs and seed give byte-identical output. Every shared key is listed in the
  * manifest with its kind and per-split pair counts, and verification requires the listed set to
  * equal the recomputed set. The leak-free subset (HELD_OUT pairs none of whose keys is on a
  * CALIBRATION pair) is recorded per stratum, per task and per pair. A /7 manifest carries
  * `status`: `DRY_RUN` (refused by every held-out metric command) or `FROZEN` (made only by
  * `freeze-split-v7` from a verified dry run and the canonical human approval record
  * `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`, which must hold the fixed line
  * `APPROVED dry-run manifestSha256: <the dry run's manifestSha256>` and no other line starting
  * with that prefix (`StratifiedSplit.approvalProblem`; the hash elsewhere in the text is not an
  * approval); the frozen manifest records the record's sha256 and the dry-run manifest's sha256,
  * and its verification re-checks all of them, the approval line included: see
  * `StratifiedSplit.verify`).
  */
object SplitDesign {
  val Version = "entity-work-grouped-split/6"
  val PreviousVersion = "entity-work-grouped-split/5"
  val NotRecorded = "validator version not recorded"
  val Seed = "scholarchain-er-split-seed/v1"
  val CalibrationPercent = 60

  /** The stratified design (P13B-A1); see [[StratifiedSplit]]. Not the default of `freeze-split`.
    */
  val Version7 = "entity-work-grouped-split/7"
  val Seed7 = "scholarchain-er-split-seed/v2"

  def bucket(seed: String, componentKey: String): Int = {
    val md = MessageDigest.getInstance("SHA-256")
    val d = md.digest((seed + "\u0000" + componentKey).getBytes(StandardCharsets.UTF_8))
    var n = 0L
    var i = 0
    while (i < 8) { n = (n << 8) | (d(i) & 0xffL); i += 1 }
    java.lang.Long.remainderUnsigned(n, 100L).toInt
  }

  def assign(
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      seed: String = Seed,
      calibrationPercent: Int = CalibrationPercent
  ): Vector[Assignment] = {
    val byId = queue.map(e => e.pairId -> e).toMap
    val usable = labels.filter(l => byId.contains(l.pairId))
    // components over the WHOLE queue (Version 5): an unlabelled pair that shares a key with two
    // labelled pairs joins them into one component, so they are assigned together
    val comp = Components.of(queue.map(e => e.pairId -> e.groupKeys))
    usable.sortBy(_.pairId).map { l =>
      val key = comp(l.pairId)
      val split = if (bucket(seed, key) < calibrationPercent) Split.CALIBRATION else Split.HELD_OUT
      Assignment(l.pairId, l.task, split, key, byId(l.pairId).groupKeys, l.value)
    }
  }

  /** Independent leakage check over finished assignments. Empty result means no leak found. */
  def leakage(assignments: Seq[Assignment], queue: Seq[QueueEntry]): Vector[String] = {
    val problems = Vector.newBuilder[String]
    val byId = queue.map(e => e.pairId -> e).toMap
    val ids = assignments.groupBy(_.pairId)
    ids.foreach { case (id, as) =>
      if (as.size > 1) problems += s"pair $id assigned more than once"
    }
    val keySplits = mutable.Map.empty[String, mutable.Set[Split]]
    assignments.foreach { a =>
      a.groupKeys.foreach(k => keySplits.getOrElseUpdate(k, mutable.Set.empty) += a.split)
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
    // Queue-level components (Version 5): every labelled pair must carry the component key that the
    // whole queue gives it, and all labelled pairs of one queue component must share one split.
    val queueComp = Components.of(queue.map(e => e.pairId -> e.groupKeys))
    val compSplits = mutable.Map.empty[String, mutable.Set[Split]]
    assignments.foreach { a =>
      queueComp.get(a.pairId).foreach { k =>
        if (a.componentKey != k)
          problems += s"pair ${a.pairId} carries component key '${a.componentKey}' but the queue gives '$k'"
        compSplits.getOrElseUpdate(k, mutable.Set.empty) += a.split
      }
    }
    compSplits.toVector.sortBy(_._1).foreach { case (k, ss) =>
      if (ss.size > 1)
        problems += s"leak: queue component '$k' has pairs in both CALIBRATION and HELD_OUT"
    }
    // Duplicate pair under another ID or in swapped orientation.
    val sideKey = mutable.Map.empty[(Task, String, String), mutable.Set[Split]]
    assignments.foreach { a =>
      byId.get(a.pairId).foreach { e =>
        val k = (
          e.task,
          if (e.refA <= e.refB) e.refA else e.refB,
          if (e.refA <= e.refB) e.refB else e.refA
        )
        sideKey.getOrElseUpdate(k, mutable.Set.empty) += a.split
      }
    }
    sideKey.foreach { case (k, ss) =>
      if (ss.size > 1) problems += s"leak: duplicate pair ${k._2} / ${k._3} in both splits"
    }
    problems.result()
  }

  private def sha256(text: String): String =
    org.scholarchain.core.Hashing
      .hex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)))

  /** The frozen split manifest body. `manifestSha256` hashes the document without that field. */
  def manifest(
      assignments: Vector[Assignment],
      labels: Vector[Label],
      queueSha256: String,
      labelsSha256: String,
      seed: String = Seed,
      calibrationPercent: Int = CalibrationPercent,
      queue: Vector[QueueEntry] = Vector.empty,
      batchManifestSha256: Option[String] = None,
      splitVersion: String = Version,
      withAdjudicationCounts: Boolean = true,
      labelValidatorVersion: Option[String] = None
  ): ujson.Obj = {
    def str(x: String): ujson.Value = ujson.Str(x)
    val rows = assignments.map { a =>
      ujson.Obj(
        "pairId" -> str(a.pairId),
        "task" -> str(a.task.toString),
        "split" -> str(a.split.toString),
        "label" -> str(a.label.toString),
        "componentKey" -> str(a.componentKey)
      )
    }
    val counts = for {
      t <- Task.values.toVector
      sp <- Split.values.toVector
    } yield {
      val in = assignments.filter(a => a.task == t && a.split == sp)
      ujson.Obj(
        "task" -> str(t.toString),
        "split" -> str(sp.toString),
        "pairs" -> ujson.Num(in.size),
        "reviewed" -> ujson.Num(in.size),
        "decisive" -> ujson.Num(in.count(_.label != LabelValue.UNSURE)),
        "MATCH" -> ujson.Num(in.count(_.label == LabelValue.MATCH)),
        "NON_MATCH" -> ujson.Num(in.count(_.label == LabelValue.NON_MATCH)),
        "UNSURE" -> ujson.Num(in.count(_.label == LabelValue.UNSURE))
      )
    }
    val unsure = labels.filter(_.value == LabelValue.UNSURE).map(_.pairId).sorted
    val body0 = ujson.Obj(
      "splitSchemaVersion" -> str("split-manifest-v1"),
      "splitVersion" -> str(splitVersion),
      "seed" -> str(seed),
      "calibrationPercent" -> ujson.Num(calibrationPercent),
      "bucketFunction" -> str(
        "unsigned first 8 bytes of SHA-256(seed + NUL + componentKey) mod 100"
      ),
      "queueSha256" -> str(queueSha256),
      "labelsSha256" -> str(labelsSha256),
      "labelledPairsUsed" -> ujson.Num(assignments.count(_.label != LabelValue.UNSURE)),
      "reviewedPairs" -> ujson.Num(assignments.size),
      "decisivePairs" -> ujson.Num(assignments.count(_.label != LabelValue.UNSURE)),
      "unsureExcluded" -> ujson.Arr(unsure.map(x => str(x))*),
      "unsurePolicy" -> str(
        "UNSURE pairs are human-reviewed and assigned with the same grouping (no entity or work leak) but are excluded from calibration and metrics"
      ),
      "countsByTaskAndSplit" -> ujson.Arr(counts*),
      "countsByAdjudicationStatus" -> ujson.Obj.from(
        LabelFile.AdjudicationStatuses.toVector.sorted.map(st =>
          st -> (ujson.Num(labels.count(_.adjudicationStatus == st)): ujson.Value)
        )
      ),
      "countsByTaskStratumSplit" -> ujson.Arr(LabelReporting.perStratumSplit(assignments, queue)*),
      "labelCoverage" -> ujson.Arr(LabelReporting.coverage(assignments, queue)*),
      "assignments" -> ujson.Arr(rows*)
    )
    // /3 manifests (and any other earlier version) have no adjudication counts
    val body1 =
      if (withAdjudicationCounts) body0
      else ujson.Obj.from(body0.value.toSeq.filterNot(_._1 == "countsByAdjudicationStatus"))
    // the optional batch binding sits right after labelsSha256 and is absent without a batch
    // P5-WO-42: the validator field exists from /6 on (default: the current validator); a /5 writer
    // gets no field, so its bytes are unchanged. It sits right after labelsSha256.
    val validator = labelValidatorVersion.orElse(
      if (splitVersion == Version) Some(LabelFile.ValidatorVersion) else None
    )
    val body1v = validator.fold(body1) { v =>
      val (before, after) = body1.value.toSeq.span(_._1 != "labelledPairsUsed")
      ujson.Obj.from(before ++ Seq("labelValidatorVersion" -> (str(v): ujson.Value)) ++ after)
    }
    // the optional batch binding sits right after labelsSha256 (and after labelValidatorVersion when
    // that field is present)
    val body = batchManifestSha256.fold(body1v) { h =>
      val (before, after) = body1v.value.toSeq.span(_._1 != "labelledPairsUsed")
      ujson.Obj.from(before ++ Seq("batchManifestSha256" -> (str(h): ujson.Value)) ++ after)
    }
    val withHash =
      ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> str(sha256(ujson.write(body)))))
    withHash
  }

  /** Field checks shared by every command that reads a split manifest (check-split, evaluate,
    * candidate-recall, via `verify`): a string `splitVersion` and `seed`, an integral
    * `calibrationPercent`, an array of object assignments whose `pairId`, `task`, `split`, `label`
    * and `componentKey` are strings (`task` and `split` valid enum names), and no duplicated
    * `pairId`. Never throws. `splitVersion` is NOT compared with `Version` (older frozen splits
    * stay readable).
    */
  def structureProblems(manifest: ujson.Value): Vector[String] =
    scala.util
      .Try {
        val o = manifest.obj
        val out = Vector.newBuilder[String]
        if (!o.get("splitVersion").exists(_.strOpt.isDefined))
          out += "split manifest field 'splitVersion' must be a string"
        if (!o.get("seed").exists(_.strOpt.isDefined))
          out += "split manifest field 'seed' must be a string"
        if (
          !o.get("calibrationPercent")
            .exists(_.numOpt.exists(d => !d.isNaN && !d.isInfinite && d == math.rint(d)))
        )
          out += "split manifest field 'calibrationPercent' must be an integer"
        o.get("assignments").flatMap(_.arrOpt) match {
          case None       => out += "split manifest field 'assignments' must be an array"
          case Some(rows) =>
            def strOf(r: ujson.Value, k: String) = r.objOpt.flatMap(_.get(k)).flatMap(_.strOpt)
            rows.zipWithIndex.foreach { (r, i) =>
              val bad = Vector("pairId", "task", "split", "label", "componentKey")
                .filter(k => strOf(r, k).isEmpty)
              if (bad.nonEmpty)
                out += s"split manifest unreadable: assignments[$i]: ${bad.mkString(", ")} must be strings"
              else {
                if (scala.util.Try(Task.valueOf(strOf(r, "task").get)).isFailure)
                  out += s"split manifest unreadable: assignments[$i]: unknown task"
                if (scala.util.Try(Split.valueOf(strOf(r, "split").get)).isFailure)
                  out += s"split manifest unreadable: assignments[$i]: unknown split"
              }
            }
            val dups = rows.flatMap(r => strOf(r, "pairId")).groupBy(identity).collect {
              case (k, v) if v.size > 1 => k
            }
            if (dups.nonEmpty)
              out += "split manifest has duplicated assignments for pairId(s): " +
                dups.toVector.sorted.take(5).mkString(", ")
        }
        out.result()
      }
      .getOrElse(Vector("split manifest is not a JSON object"))

  /** The validator version a split manifest records: its `labelValidatorVersion`, or
    * [[NotRecorded]] when the manifest records none (every /5 manifest). Reporting only: it does
    * not decide whether the manifest verifies (see [[verify]]).
    */
  def validatorVersionOf(manifest: ujson.Value): String =
    manifest.objOpt
      .flatMap(_.get("labelValidatorVersion"))
      .flatMap(_.strOpt)
      .getOrElse(NotRecorded)

  /** Recomputes the manifest hash and, given the same labels and queue, the assignments. The
    * manifest's `seed` and `calibrationPercent` must equal `Seed` and `CalibrationPercent` (the
    * frozen 60/40 design); a self-consistent manifest recomputed for another value is refused.
    */
  def verify(
      manifest: ujson.Value,
      labels: Vector[Label],
      queue: Vector[QueueEntry],
      labelsSha256: String,
      queueSha256: String
  ): Vector[String] = {
    val shape = structureProblems(manifest)
    if (shape.nonEmpty) return shape
    val problems = Vector.newBuilder[String]
    val claimed = manifest("manifestSha256").str
    val body = ujson.Obj.from(manifest.obj.toSeq.filterNot(_._1 == "manifestSha256"))
    if (sha256(ujson.write(body)) != claimed)
      problems += "manifestSha256 does not match the manifest body"
    if (manifest("labelsSha256").str != labelsSha256)
      problems += "label file changed since the split was frozen"
    if (manifest("queueSha256").str != queueSha256)
      problems += "queue changed since the split was frozen"
    val seed = manifest("seed").str
    val pct = manifest("calibrationPercent").num.toInt
    // the human froze one design: the manifest may not choose another seed or percentage
    if (seed != Seed)
      problems += s"split manifest seed '$seed' is not the frozen design seed '$Seed'"
    if (pct != CalibrationPercent)
      problems += s"split manifest calibrationPercent $pct is not the frozen design value $CalibrationPercent"
    val again = assign(labels, queue, seed, pct)
    val frozen = manifest("assignments").arr
      .map(r => r("pairId").str -> (r("split").str, r("componentKey").str))
      .toMap
    val now = again.map(a => a.pairId -> (a.split.toString, a.componentKey)).toMap
    if (frozen != now) problems += "recomputed assignments differ from the frozen assignments"
    // N4: labels recorded in the manifest must equal the labels of the validated label file
    val frozenLabels = manifest("assignments").arr.map(r => r("pairId").str -> r("label").str).toMap
    val fileLabels = again.map(a => a.pairId -> a.label.toString).toMap
    if (frozenLabels != fileLabels)
      problems += "labels recorded in the manifest differ from the label file: " +
        (frozenLabels.keySet ++ fileLabels.keySet).toVector.sorted
          .filter(k => frozenLabels.get(k) != fileLabels.get(k))
          .take(5)
          .mkString(", ")
    // every DESCRIPTIVE field is recomputed from the verified inputs: the whole manifest body is
    // regenerated and compared, so a re-hashed manifest cannot carry false counts. Not compared
    // against the current design: `splitVersion` (older frozen splits stay readable; it is
    // regenerated as recorded) and `batchManifestSha256` (it names a file this function is not
    // given; it is regenerated as recorded and checked against a supplied batch by the callers).
    // The adjudication counts are required for the current version and optional for others.
    val rec = manifest.obj
    val version = manifest("splitVersion").str
    val hasAdj = rec.contains("countsByAdjudicationStatus")
    if (version == Version && !hasAdj)
      problems += "split manifest field 'countsByAdjudicationStatus' is required for " + Version
    val recordedBatch = rec.get("batchManifestSha256").flatMap(_.strOpt)
    // P5-WO-42: the validator field is required from /6 and absent before it; a recorded value is
    // regenerated as recorded and checked against this tool's validator version below
    val recordedValidator = rec.get("labelValidatorVersion").flatMap(_.strOpt)
    if (version == Version) {
      (rec.get("labelValidatorVersion"), recordedValidator) match {
        case (None, _) =>
          problems += s"split manifest field 'labelValidatorVersion' is required for $Version"
        // round 16 B-2: a present but non-string value is reported as such, not as "is required"
        case (Some(_), None) =>
          problems += "split manifest field 'labelValidatorVersion' must be a string"
        case (Some(_), Some(v)) if v != LabelFile.ValidatorVersion =>
          problems += s"split manifest labelValidatorVersion '$v' is not the validator version '${LabelFile.ValidatorVersion}' this tool implements"
        case (Some(_), Some(_)) => ()
      }
    } else if (rec.contains("labelValidatorVersion"))
      problems += s"split manifest field 'labelValidatorVersion' is not defined for splitVersion $version (only $Version records it)"
    val regenerated = SplitDesign.manifest(
      again,
      labels,
      queueSha256,
      labelsSha256,
      seed,
      pct,
      queue,
      recordedBatch,
      version,
      hasAdj,
      recordedValidator
    )
    def w(o: collection.Map[String, ujson.Value], k: String) = o.get(k).map(ujson.write(_))
    // round 19 F-3: a non-string labelValidatorVersion is already reported as a type problem above; it
    // is not compared again as a descriptive field, so exactly one problem is reported for it
    val nonStringValidator =
      if (rec.get("labelValidatorVersion").exists(_.strOpt.isEmpty)) Set("labelValidatorVersion")
      else Set.empty[String]
    val skip = Set("manifestSha256", "assignments") ++ nonStringValidator
    val keys = (rec.keySet.toSet ++ regenerated.value.keySet.toSet) -- skip
    val differing = keys.toVector.sorted.filter(k => w(rec, k) != w(regenerated.value, k))
    if (differing.nonEmpty)
      problems += "split manifest descriptive field(s) differ from the value recomputed from the labels and the queue: " +
        differing.mkString(", ")
    problems.result() ++ leakage(again, queue)
  }
}

/** Reviewed / decisive / UNSURE counts per stratum and the task and stratum coverage. A stratum is
  * `BatchDesign.stratumOf` of the queue entry (a deterministic function of the machine-queue tags,
  * not a label). Zero strata are reported as 0 counts and as null ratios with denominators.
  */
object LabelReporting {
  val StrataNames: Vector[String] = BatchDesign.Strata.toVector :+ BatchDesign.TrivialStratum

  private def num(n: Int): ujson.Value = ujson.Num(n)
  def ratio(n: Int, d: Int): ujson.Obj =
    ujson.Obj(
      "value" -> (if (d == 0) ujson.Null else ujson.Num(math.round(n.toDouble / d * 1e6) / 1e6)),
      "numerator" -> num(n),
      "denominator" -> num(d)
    )

  /** `decisiveExcluded` lists pair IDs (DISPUTED rows) that stay in `reviewed` but are not counted
    * as `decisive`. The default (empty) reproduces the split manifest counts exactly.
    */
  def perStratumSplit(
      assignments: Seq[Assignment],
      queue: Seq[QueueEntry],
      decisiveExcluded: Set[String] = Set.empty
  ): Vector[ujson.Value] = {
    val stratum = queue.map(e => e.pairId -> BatchDesign.stratumOf(e)).toMap
    (for {
      t <- Task.values.toVector
      st <- StrataNames
      sp <- Split.values.toVector
    } yield {
      val in =
        assignments.filter(a => a.task == t && a.split == sp && stratum.get(a.pairId).contains(st))
      ujson.Obj(
        "task" -> t.toString,
        "stratum" -> st,
        "split" -> sp.toString,
        "reviewed" -> num(in.size),
        "decisive" -> num(
          in.count(a => a.label != LabelValue.UNSURE && !decisiveExcluded.contains(a.pairId))
        ),
        "UNSURE" -> num(in.count(_.label == LabelValue.UNSURE))
      ): ujson.Value
    })
  }

  /** Per task and stratum: eligible population in the queue and how much of it was reviewed. */
  def coverage(
      assignments: Seq[Assignment],
      queue: Seq[QueueEntry],
      decisiveExcluded: Set[String] = Set.empty
  ): Vector[ujson.Value] = {
    val eligible = queue.filter(e => !e.synthetic && e.countsTowardTarget)
    val stratum = queue.map(e => e.pairId -> BatchDesign.stratumOf(e)).toMap
    for {
      t <- Task.values.toVector
      st <- StrataNames
    } yield {
      val pop = eligible.count(e => e.task == t && stratum(e.pairId) == st)
      val in = assignments.filter(a => a.task == t && stratum.get(a.pairId).contains(st))
      ujson.Obj(
        "task" -> t.toString,
        "stratum" -> st,
        "population" -> num(pop),
        "reviewed" -> ratio(in.size, pop),
        "decisive" -> ratio(
          in.count(a => a.label != LabelValue.UNSURE && !decisiveExcluded.contains(a.pairId)),
          pop
        ),
        "unsure" -> ratio(in.count(_.label == LabelValue.UNSURE), pop)
      ): ujson.Value
    }
  }
}
