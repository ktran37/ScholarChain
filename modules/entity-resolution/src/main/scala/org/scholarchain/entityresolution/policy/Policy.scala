package org.scholarchain.entityresolution.policy

import java.nio.charset.StandardCharsets

import scala.util.Try

import org.scholarchain.core.{DecisionThresholds, Hashing, ResolutionTask}
import org.scholarchain.entityresolution.features.FeatureDefs
import org.scholarchain.entityresolution.ids.IdRules

final case class Bounds(maxPairs: Int, maxItems: Int, maxPairsPerItem: Int, maxClusterSize: Int)

/** Bounds of the optional LLM adjudication. `enabled` is false in every shipped policy. */
final case class LlmPolicy(
    enabled: Boolean,
    maxCalls: Int,
    maxFieldChars: Int,
    maxPromptChars: Int,
    timeoutMillis: Int
)

/** A versioned scoring policy for ONE task.
  *
  * @param calibrationStatus
  *   `UNCALIBRATED` (initial defaults, set by hand before any label existed) or `CALIBRATED` (set
  *   from the calibration partition only; the labels file, the split manifest and the partition are
  *   named)
  * @param neutralScore
  *   the score of "no evidence": missing features pull a score toward it, never toward agreement
  * @param params
  *   numeric rule and feature parameters (see the policy file)
  */
final case class TaskPolicy(
    task: ResolutionTask,
    version: String,
    featureVersion: String,
    idRulesVersion: String,
    calibrationStatus: String,
    calibrationNote: String,
    thresholds: DecisionThresholds,
    neutralScore: Double,
    weights: Map[String, Double],
    params: Map[String, Double],
    sourceReliability: Map[String, Double],
    reliabilityShrink: Double,
    commonSurnames: Set[String],
    bounds: Bounds,
    llm: LlmPolicy,
    calibrationLabelsSha256: Option[String] = None,
    calibrationSplitManifestSha256: Option[String] = None,
    calibrationPartition: Option[String] = None
) {
  def param(name: String): Double =
    params.getOrElse(
      name,
      throw new NoSuchElementException(s"policy $version has no param '$name'")
    )
}

/** A policy plus the sha256 of its file bytes and the resource it came from. */
final case class LoadedPolicy(policy: TaskPolicy, hash: String, resource: String)

object PolicyLoader {

  def resourceName(task: ResolutionTask): String = task match {
    case ResolutionTask.RESEARCHER_IDENTITY => "policy/researcher-identity-policy-2.json"
    case ResolutionTask.WORK                => "policy/work-policy-2.json"
  }

  /** Parameters each shipped policy must define (checked by `load`, not by `parse`). */
  def requiredParams(task: ResolutionTask): Vector[String] = task match {
    case ResolutionTask.RESEARCHER_IDENTITY =>
      Vector(
        "yearWindow",
        "orderPenalty",
        "nameHardRejectBelow",
        "minSharedCoauthors",
        "minSharedCoauthorsCommonSurname"
      )
    case ResolutionTask.WORK =>
      Vector("yearWindow", "orderPenalty", "titleAcceptYearGap", "titleHardRejectBelow")
  }

  def rawBytes(task: ResolutionTask): Either[String, Array[Byte]] = {
    val name = resourceName(task)
    Try {
      val in = Option(getClass.getClassLoader.getResourceAsStream(name))
        .getOrElse(throw new java.io.FileNotFoundException(name))
      try in.readAllBytes()
      finally in.close()
    }.toEither.left.map(e => s"cannot read policy resource $name: ${e.getMessage}")
  }

  def load(task: ResolutionTask): Either[String, LoadedPolicy] =
    for {
      bytes <- rawBytes(task)
      text = new String(bytes, StandardCharsets.UTF_8)
      p <- parse(text).left.map(es =>
        s"policy ${resourceName(task)} is invalid: ${es.mkString("; ")}"
      )
      _ <- Either.cond(p.task == task, (), s"policy ${resourceName(task)} is for task ${p.task}")
      missing = requiredParams(task).filterNot(p.params.contains)
      _ <- Either.cond(
        missing.isEmpty,
        (),
        s"policy ${p.version} lacks params: ${missing.mkString(", ")}"
      )
    } yield LoadedPolicy(p, Hashing.textHash(text), resourceName(task))

  private val Statuses = Set("UNCALIBRATED", "CALIBRATED")

  /** Largest accepted weight: with at most ~20 weights the sum stays far below the double range. */
  val MaxWeight = 1000.0

  /** Largest accepted count parameter (shared coauthors). */
  val MaxCount = 1000.0

  /** Largest accepted year window or year gap, in years. */
  val MaxYears = 1000.0

  def parse(json: String): Either[Vector[String], TaskPolicy] =
    Try(ujson.read(json)).toEither match {
      case Left(e)             => Left(Vector(s"not JSON: ${e.getMessage}"))
      case Right(o: ujson.Obj) => fromObj(o)
      case Right(_)            => Left(Vector("policy must be a JSON object"))
    }

  private def fromObj(o: ujson.Obj): Either[Vector[String], TaskPolicy] = {
    val errs = Vector.newBuilder[String]
    def err(s: String): Unit = errs += s
    def get(path: String, v: ujson.Value, k: String): Option[ujson.Value] =
      v match {
        case ujson.Obj(m) =>
          m.get(k).orElse { err(s"$path$k is required"); None }
        case _ => err(s"$path is not an object"); None
      }
    def str(path: String, v: ujson.Value, k: String): String =
      get(path, v, k) match {
        case Some(ujson.Str(s)) if s.trim.nonEmpty => s
        case Some(_)                               => err(s"$path$k must be a non-blank string"); ""
        case None                                  => ""
      }
    def num(path: String, v: ujson.Value, k: String): Double =
      get(path, v, k) match {
        case Some(ujson.Num(d)) if !d.isNaN && !d.isInfinite => d
        case Some(_) => err(s"$path$k must be a finite number"); Double.NaN
        case None    => Double.NaN
      }
    def int(path: String, v: ujson.Value, k: String): Int = {
      val d = num(path, v, k)
      if (d.isNaN) 0
      else if (d != d.toInt.toDouble) { err(s"$path$k must be an integer"); 0 }
      else d.toInt
    }
    def bool(path: String, v: ujson.Value, k: String): Boolean =
      get(path, v, k) match {
        case Some(ujson.Bool(b)) => b
        case Some(_)             => err(s"$path$k must be a boolean"); false
        case None                => false
      }
    def numMap(path: String, v: ujson.Value, k: String): Map[String, Double] =
      get(path, v, k) match {
        case Some(ujson.Obj(m)) =>
          m.toMap.flatMap {
            case (n, ujson.Num(d)) if !d.isNaN && !d.isInfinite => Some(n -> d)
            case (n, _) => err(s"$path$k.$n must be a finite number"); None
          }
        case Some(_) => err(s"$path$k must be an object"); Map.empty
        case None    => Map.empty
      }
    def obj(path: String, v: ujson.Value, k: String): ujson.Value =
      get(path, v, k) match {
        case Some(x: ujson.Obj) => x
        case Some(_)            => err(s"$path$k must be an object"); ujson.Obj()
        case None               => ujson.Obj()
      }

    val version = str("", o, "policyVersion")
    val featureVersion = str("", o, "featureVersion")
    val idRulesVersion = str("", o, "idRulesVersion")
    val taskName = str("", o, "task")
    val task = ResolutionTask.values.find(_.toString == taskName)
    if (taskName.nonEmpty && task.isEmpty) err(s"task '$taskName' is unknown")
    if (featureVersion.nonEmpty && featureVersion != FeatureDefs.Version)
      err(s"featureVersion '$featureVersion' is not the implemented ${FeatureDefs.Version}")
    if (idRulesVersion.nonEmpty && idRulesVersion != IdRules.Version)
      err(s"idRulesVersion '$idRulesVersion' is not the implemented ${IdRules.Version}")

    val cal = obj("", o, "calibration")
    val status = str("calibration.", cal, "status")
    if (status.nonEmpty && !Statuses.contains(status))
      err(s"calibration.status '$status' is unknown")
    val note = cal match {
      case ujson.Obj(m) => m.get("note").collect { case ujson.Str(s) => s }.getOrElse("")
      case _            => ""
    }
    def calStr(k: String): Option[String] = cal match {
      case ujson.Obj(m) => m.get(k).collect { case ujson.Str(v) => v }
      case _            => None
    }
    if (status == "CALIBRATED") {
      def hashField(k: String): Unit = cal match {
        case ujson.Obj(m) =>
          m.get(k) match {
            case Some(ujson.Str(s)) if s.matches("sha256:[0-9a-f]{64}") => ()
            case _ => err(s"CALIBRATED needs calibration.$k as sha256:<64 hex>")
          }
        case _ => ()
      }
      hashField("labelsSha256")
      hashField("splitManifestSha256")
      cal match {
        case ujson.Obj(m) =>
          if (!m.get("partition").contains(ujson.Str("CALIBRATION")))
            err("CALIBRATED needs calibration.partition = CALIBRATION (never HELD_OUT)")
        case _ => ()
      }
    }

    val th = obj("", o, "thresholds")
    val accept = num("thresholds.", th, "accept")
    val reject = num("thresholds.", th, "reject")
    val neutral = num("", o, "neutralScore")
    for (
      (n, v) <- Seq(
        "thresholds.accept" -> accept,
        "thresholds.reject" -> reject,
        "neutralScore" -> neutral
      )
    )
      if (!v.isNaN && (v < 0.0 || v > 1.0)) err(s"$n must be within [0, 1]")
    if (!accept.isNaN && !reject.isNaN && !neutral.isNaN && !(reject < neutral && neutral < accept))
      err("thresholds must satisfy reject < neutralScore < accept")

    val weights = numMap("", o, "weights")
    val known = task match {
      case Some(ResolutionTask.WORK)                => FeatureDefs.WorkFeatures.toSet
      case Some(ResolutionTask.RESEARCHER_IDENTITY) => FeatureDefs.ResearcherFeatures.toSet
      case None => FeatureDefs.ResearcherFeatures.toSet ++ FeatureDefs.WorkFeatures
    }
    weights.foreach { (n, w) =>
      if (!known.contains(n)) err(s"weights.$n is not a feature of task ${taskName}")
      if (w < 0) err(s"weights.$n must not be negative")
    }
    // every weight is bounded so that the sum, the weighted mean and the score stay finite
    weights.foreach((n, w) => if (w > MaxWeight) err(s"weights.$n must not exceed $MaxWeight"))
    if (o.obj.contains("weights") && weights.isEmpty) err("weights must not be empty")
    if (weights.nonEmpty && weights.values.sum <= 0) err("weights must have a positive total")
    val params = numMap("", o, "params")
    // parameter ranges: a value outside them is refused here, never truncated or clamped later
    def paramRange(name: String, ok: Double => Boolean, expect: String): Unit =
      params.get(name).foreach(v => if (!ok(v)) err(s"params.$name must be $expect, found $v"))
    def isInt(v: Double) = v == math.rint(v)
    paramRange("orderPenalty", v => v > 0.0 && v <= 1.0, "within (0, 1]")
    paramRange("nameHardRejectBelow", v => v >= 0.0 && v <= 1.0, "within [0, 1]")
    paramRange("titleHardRejectBelow", v => v >= 0.0 && v <= 1.0, "within [0, 1]")
    paramRange(
      "minSharedCoauthors",
      v => isInt(v) && v >= 1 && v <= MaxCount,
      s"an integer within [1, $MaxCount]"
    )
    paramRange(
      "minSharedCoauthorsCommonSurname",
      v => isInt(v) && v >= 1 && v <= MaxCount,
      s"an integer within [1, $MaxCount]"
    )
    paramRange(
      "yearWindow",
      v => isInt(v) && v >= 1 && v <= MaxYears,
      s"an integer within [1, $MaxYears]"
    )
    paramRange(
      "titleAcceptYearGap",
      v => isInt(v) && v >= 0 && v <= MaxYears,
      s"an integer within [0, $MaxYears]"
    )
    val rel = numMap("", o, "sourceReliability")
    rel.foreach((n, v) => if (v < 0 || v > 1) err(s"sourceReliability.$n must be within [0, 1]"))
    val shrink = num("", o, "reliabilityShrink")
    if (!shrink.isNaN && (shrink < 0 || shrink > 1)) err("reliabilityShrink must be within [0, 1]")
    val common = o.obj.get("commonSurnames") match {
      case Some(ujson.Arr(a)) =>
        if (!a.forall(_.strOpt.isDefined)) err("commonSurnames must be an array of strings")
        a.collect { case ujson.Str(s) => s }.toSet
      case Some(_) => err("commonSurnames must be an array of strings"); Set.empty[String]
      case None    => Set.empty[String]
    }

    val b = obj("", o, "bounds")
    val bounds = Bounds(
      int("bounds.", b, "maxPairs"),
      int("bounds.", b, "maxItems"),
      int("bounds.", b, "maxPairsPerItem"),
      int("bounds.", b, "maxClusterSize")
    )
    if (bounds.maxPairs < 1 || bounds.maxItems < 1 || bounds.maxPairsPerItem < 1)
      err("bounds.maxPairs, maxItems and maxPairsPerItem must be at least 1")
    if (bounds.maxClusterSize < 2) err("bounds.maxClusterSize must be at least 2")

    val l = obj("", o, "llm")
    val llm = LlmPolicy(
      bool("llm.", l, "enabled"),
      int("llm.", l, "maxCalls"),
      int("llm.", l, "maxFieldChars"),
      int("llm.", l, "maxPromptChars"),
      int("llm.", l, "timeoutMillis")
    )
    if (llm.maxCalls < 1 || llm.maxCalls > 10000) err("llm.maxCalls must be within [1, 10000]")
    if (llm.timeoutMillis < 1 || llm.timeoutMillis > 120000)
      err("llm.timeoutMillis must be within [1, 120000]")
    if (llm.maxFieldChars < 1 || llm.maxPromptChars < 1)
      err("llm.maxFieldChars and maxPromptChars must be positive")

    val all = errs.result()
    if (all.nonEmpty) Left(all)
    else
      Right(
        TaskPolicy(
          task.get,
          version,
          featureVersion,
          idRulesVersion,
          status,
          note,
          DecisionThresholds(accept, reject),
          neutral,
          weights,
          params,
          rel,
          shrink,
          common,
          bounds,
          llm,
          calStr("labelsSha256"),
          calStr("splitManifestSha256"),
          calStr("partition")
        )
      )
  }
}
