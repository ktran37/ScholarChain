package org.scholarchain.core.config

import org.scholarchain.core.{Contracts, ScholarPickler, TimeWindow, Violation, ViolationCode}

import scala.util.control.NonFatal
import scala.util.matching.Regex

import ViolationCode.*

/** One parsed configuration document and the name used in diagnostics (for example the file name).
  * Documents come from a `ConfigDocumentParser`; this module does not read files.
  */
final case class ConfigLayer(name: String, tree: ujson.Value)

/** Resolves configuration documents and environment variables into the typed configuration. A pure
  * function of its arguments: no file, environment, or clock access.
  *
  * Precedence, highest first (also `ConfigSchema.precedence`):
  *   1. environment variable `SCHOLARCHAIN_<FIELD_PATH>`, per field, if non-empty;
  *   2. a later document over an earlier one (objects merge key by key, a list or scalar is
  *      replaced whole, and `null` unsets the earlier value);
  *   3. an earlier document;
  *   4. nothing: there are no built-in defaults, so an unset required field is `MISSING_FIELD`.
  *
  * `${NAME}` in a document string is replaced by the environment variable `NAME`, unless an overlay
  * replaces that field. Only `SCHOLARCHAIN_*` variables and the names in
  * `ConfigSchema.placeholderAllowlist` (the README example names) can be read; any other `NAME`,
  * set or not, and any unset or empty one, is `UNRESOLVED_PLACEHOLDER`, reported by name only, so a
  * document cannot copy an arbitrary process variable into a value. Overlay values are used
  * verbatim. Violations never contain a configuration or environment value.
  *
  * To build a configuration from the environment alone, use `ConfigLoader.fromEnvironment`.
  *
  * `FieldKind.Long` (an integer within +/- 2^53, P11-R1-05): an environment value or a document
  * string is parsed as an exact 64-bit integer and compared with +/- 2^53 before any conversion to
  * a double, so an in-range value is stored exactly and `2^53 + 1` is `INVALID_VALUE` (never
  * rounded to 2^53). A document number is a `ujson.Num`, that is, a double: `HoconDocumentParser`
  * checks the raw token and turns a token beyond +/- 2^53, or a fractional token that a double
  * would round to a whole number, into the `+Infinity` sentinel, which this resolver refuses.
  * LIMIT: a `ConfigLayer` tree that a caller builds with another JSON reader (for example
  * `ujson.read`) has already rounded the token, so `9007199254740993` in such a tree arrives as
  * `9007199254740992.0` and is accepted as 2^53; only whole doubles within +/- 2^53 are accepted
  * from a tree, and those are exact. Load documents through `HoconDocumentParser` (as
  * `ConfigLoader.load` does), or pass such a value as a string, to have the written value checked.
  *
  * The same rules resolve the separate Spark analytics document (`resolveSparkAnalytics`,
  * `spark-analytics-config-v1`): each document kind is a `ConfigContract` (its field list, schema
  * version, codec, and value rules), and nothing else differs.
  */
object ConfigResolver {

  private val Placeholder: Regex = """\$\{([A-Za-z_][A-Za-z0-9_]*)\}""".r
  private val WindowText: Regex = """^(\d{4})-(\d{4})$""".r
  private val MaxSafeLong: Double = 9007199254740992.0 // 2^53

  /** 2^53 as a `Long`. A `FieldKind.Long` text value is compared with this BEFORE it is converted
    * to a double, so `9007199254740993` is refused instead of rounding to 2^53 and passing.
    */
  private val MaxSafeLongExact: Long = 1L << 53

  /** The text as an exact integer within +/- 2^53, or `None`. */
  private def safeLong(text: String): Option[Long] =
    text.trim.toLongOption.filter(l => l >= -MaxSafeLongExact && l <= MaxSafeLongExact)

  def resolve(
      layers: Vector[ConfigLayer],
      env: Map[String, String]
  ): Either[Vector[Violation], ScholarChainConfig] =
    resolveWith(ConfigContract.Main, layers, env)

  /** Resolves Spark analytics configuration documents (`spark-analytics-config-v1`) with the same
    * precedence, overlay, placeholder, and unknown-key rules as `resolve`.
    */
  def resolveSparkAnalytics(
      layers: Vector[ConfigLayer],
      env: Map[String, String]
  ): Either[Vector[Violation], SparkAnalyticsConfig] =
    resolveWith(ConfigContract.SparkAnalytics, layers, env)

  private[config] def resolveWith[T](
      contract: ConfigContract[T],
      layers: Vector[ConfigLayer],
      env: Map[String, String]
  ): Either[Vector[Violation], T] = {
    val layerViolations = layers.flatMap(checkLayer(contract, _))
    if (layerViolations.nonEmpty) Left(layerViolations)
    else {
      val merged = layers.foldLeft[ujson.Value](ujson.Obj())((acc, l) => merge(acc, l.tree))
      val overlays: Vector[(FieldSpec, String)] =
        contract.fields.filter(_.envOverridable).flatMap { f =>
          env.get(f.envName).filter(_.nonEmpty).map(f -> _)
        }
      val overlaid = overlays.map(_._1.path).toSet

      val (substituted, placeholderViolations, blocked) =
        substitute(merged, env, overlaid, Vector.empty)

      val overlayResults = overlays.map((f, raw) => f -> parseEnv(f, raw))
      val overlayViolations = overlayResults.collect { case (_, Left(vs)) => vs }.flatten
      val withOverlay = overlayResults.foldLeft(substituted) {
        case (tree, (f, Right(value))) => set(tree, f.path, value)
        case (tree, _)                 => tree
      }

      val failedOverlays = overlayResults.collect { case (f, Left(_)) => f.path }.toSet
      val fieldResults: Vector[Either[Vector[Violation], (FieldSpec, Option[ujson.Value])]] =
        contract.fields
          .filterNot(f => blocked.contains(f.path) || failedOverlays.contains(f.path))
          .map { f =>
            get(withOverlay, f.path) match {
              case None if f.required => Left(missing(f))
              case None               =>
                f.requiredWithSection.filter(s => get(withOverlay, s).isDefined) match {
                  case Some(section) => Left(missingInSection(f, section))
                  case None          => Right((f, None))
                }
              case Some(v) => coerce(f, v).map(c => (f, Some(c)))
            }
          }
      val fieldViolations = fieldResults.collect { case Left(vs) => vs }.flatten
      val violations = placeholderViolations ++ overlayViolations ++ fieldViolations
      if (violations.nonEmpty) Left(violations)
      else {
        val coerced = fieldResults.collect { case Right((f, Some(v))) => f -> v }
        val tree = coerced.foldLeft(withOverlay)((t, fv) => set(t, fv._1.path, fv._2))
        decode(contract, withoutNulls(tree)).flatMap { config =>
          val semantic = contract.validate(config)
          if (semantic.isEmpty) Right(config) else Left(semantic)
        }
      }
    }
  }

  // ---- structure of one document ----------------------------------------------------------------

  private def checkLayer[T](contract: ConfigContract[T], layer: ConfigLayer): Vector[Violation] =
    layer.tree match {
      case root: ujson.Obj =>
        val version = root.obj.get("schemaVersion") match {
          case Some(ujson.Str(v)) if contract.version.supports(v) => Vector.empty
          case Some(ujson.Null) | None                            => Vector.empty
          case Some(_)                                            =>
            Vector(
              Violation(
                UNSUPPORTED_SCHEMA_VERSION,
                s"${layer.name}:schemaVersion",
                s"is not a supported configuration schema version; supported: ${contract.version.readable.mkString(", ")}"
              )
            )
        }
        version ++ unknownKeys(contract, layer.name, root, Vector.empty)
      case _ =>
        Vector(Violation(INVALID_VALUE, layer.name, "a configuration document must be an object"))
    }

  private def unknownKeys[T](
      contract: ConfigContract[T],
      layerName: String,
      node: ujson.Obj,
      prefix: Vector[String]
  ): Vector[Violation] =
    node.obj.toVector.flatMap { (key, child) =>
      val path = prefix :+ key
      if (contract.isLeaf(path)) Vector.empty
      else if (contract.isSection(path))
        child match {
          case o: ujson.Obj => unknownKeys(contract, layerName, o, path)
          case ujson.Null   => Vector.empty
          case _            =>
            Vector(
              Violation(INVALID_VALUE, s"$layerName:${path.mkString(".")}", "must be an object")
            )
        }
      else
        Vector(
          Violation(
            UNKNOWN_CONFIG_KEY,
            s"$layerName:${path.mkString(".")}",
            "is not a configuration key"
          )
        )
    }

  // ---- tree helpers -----------------------------------------------------------------------------

  /** Deep merge: objects merge key by key; anything else in `over` replaces `base`. */
  private def merge(base: ujson.Value, over: ujson.Value): ujson.Value = (base, over) match {
    case (b: ujson.Obj, o: ujson.Obj) =>
      val out = ujson.Obj()
      b.obj.foreach((k, v) => out.obj.put(k, ujson.copy(v)))
      o.obj.foreach((k, v) =>
        out.obj.put(k, b.obj.get(k).map(merge(_, v)).getOrElse(ujson.copy(v)))
      )
      out
    case (_, o) => ujson.copy(o)
  }

  private def get(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path
      .foldLeft[Option[ujson.Value]](Some(tree)) {
        case (Some(o: ujson.Obj), key) => o.obj.get(key)
        case _                         => None
      }
      .filter(_ != ujson.Null)

  private def set(tree: ujson.Value, path: Vector[String], value: ujson.Value): ujson.Value = {
    val root = tree match {
      case o: ujson.Obj => o
      case _            => ujson.Obj()
    }
    var node: ujson.Obj = root
    path.init.foreach { key =>
      node = node.obj.get(key) match {
        case Some(o: ujson.Obj) => o
        case _                  =>
          val created = ujson.Obj()
          node.obj.put(key, created)
          created
      }
    }
    node.obj.put(path.last, value)
    root
  }

  // ---- placeholders -----------------------------------------------------------------------------

  /** Replaces `${NAME}` in string leaves. Returns the tree, the violations, and the leaf paths
    * whose placeholders failed (they are not checked again).
    */
  private def substitute(
      node: ujson.Value,
      env: Map[String, String],
      skip: Set[Vector[String]],
      path: Vector[String]
  ): (ujson.Value, Vector[Violation], Set[Vector[String]]) = node match {
    case o: ujson.Obj =>
      val out = ujson.Obj()
      var violations = Vector.empty[Violation]
      var blocked = Set.empty[Vector[String]]
      o.obj.foreach { (key, child) =>
        val (c, vs, b) = substitute(child, env, skip, path :+ key)
        out.obj.put(key, c)
        violations ++= vs
        blocked ++= b
      }
      (out, violations, blocked)
    case ujson.Str(s) if !skip.contains(path) && Placeholder.findFirstIn(s).isDefined =>
      val names = Placeholder.findAllMatchIn(s).map(_.group(1)).toVector.distinct
      val barred = names.filterNot(ConfigSchema.placeholderAllowed)
      val unset = names
        .filter(ConfigSchema.placeholderAllowed)
        .filterNot(n => env.get(n).exists(_.nonEmpty))
      if (barred.nonEmpty || unset.nonEmpty)
        (
          node,
          barred.map(n =>
            Violation(
              UNRESOLVED_PLACEHOLDER,
              path.mkString("."),
              s"environment variable $n cannot be read by a placeholder: only ${ConfigSchema.EnvPrefix}* variables and the names in ConfigSchema.placeholderAllowlist can"
            )
          ) ++ unset.map(n =>
            Violation(
              UNRESOLVED_PLACEHOLDER,
              path.mkString("."),
              s"environment variable $n is not set or is empty"
            )
          ),
          Set(path)
        )
      else
        (
          ujson.Str(Placeholder.replaceAllIn(s, m => Regex.quoteReplacement(env(m.group(1))))),
          Vector.empty,
          Set.empty
        )
    case other => (other, Vector.empty, Set.empty)
  }

  // ---- typing -----------------------------------------------------------------------------------

  private def missing(spec: FieldSpec): Vector[Violation] = {
    val how =
      if (spec.envOverridable)
        s"set it in a configuration document or in environment variable ${spec.envName}"
      else "set it in a configuration document"
    Vector(Violation(MISSING_FIELD, spec.dotted, s"is required; $how"))
  }

  /** A field of an optional section that is present but does not set this field. */
  private def missingInSection(spec: FieldSpec, section: Vector[String]): Vector[Violation] = {
    val how =
      if (spec.envOverridable)
        s"set it in a configuration document or in environment variable ${spec.envName}"
      else "set it in a configuration document"
    val name = section.mkString(".")
    Vector(
      Violation(
        MISSING_FIELD,
        spec.dotted,
        s"is required when section $name is present; $how, or remove the whole $name section"
      )
    )
  }

  private def invalid(spec: FieldSpec, rule: String): Vector[Violation] =
    Vector(Violation(INVALID_VALUE, spec.dotted, rule))

  private def integral(d: Double, min: Double, max: Double): Boolean =
    d.isWhole && d >= min && d <= max

  /** Checks a document value against the field kind, converting numeric strings. */
  private def coerce(spec: FieldSpec, value: ujson.Value): Either[Vector[Violation], ujson.Value] =
    (spec.kind, value) match {
      case (FieldKind.Text, s: ujson.Str)    => Right(s)
      case (FieldKind.Text, _)               => Left(invalid(spec, "must be a string"))
      case (FieldKind.Integer, n: ujson.Num) =>
        if (integral(n.value, Int.MinValue, Int.MaxValue)) Right(n)
        else Left(invalid(spec, "must be a 32-bit integer"))
      case (FieldKind.Integer, ujson.Str(s)) =>
        s.trim.toIntOption
          .map(i => ujson.Num(i.toDouble))
          .toRight(invalid(spec, "must be a 32-bit integer"))
      case (FieldKind.Long, n: ujson.Num) =>
        if (integral(n.value, -MaxSafeLong, MaxSafeLong)) Right(n)
        else Left(invalid(spec, "must be an integer within +/- 2^53"))
      case (FieldKind.Long, ujson.Str(s)) =>
        safeLong(s)
          .map(l => ujson.Num(l.toDouble))
          .toRight(invalid(spec, "must be an integer within +/- 2^53"))
      case (FieldKind.Decimal, n: ujson.Num) =>
        if (n.value.isNaN || n.value.isInfinite) Left(invalid(spec, "must be a finite number"))
        else Right(n)
      case (FieldKind.Decimal, ujson.Str(s)) =>
        s.trim.toDoubleOption
          .filter(d => !d.isNaN && !d.isInfinite)
          .map(ujson.Num(_))
          .toRight(invalid(spec, "must be a finite number"))
      case (FieldKind.Windows, ujson.Str(s)) => parseWindowsText(spec, s)
      case (FieldKind.Windows, a: ujson.Arr) => coerceWindows(spec, a)
      case (FieldKind.Windows, _)            =>
        Left(
          invalid(
            spec,
            "must be a list of {startYear, endYear} objects or text such as 2000-2005,2006-2010"
          )
        )
      case (FieldKind.ResearcherPairs, ujson.Str(s)) => parsePairsText(spec, s)
      case (FieldKind.ResearcherPairs, a: ujson.Arr) => coercePairs(spec, a)
      case (FieldKind.ResearcherPairs, _)            =>
        Left(invalid(spec, PairsRule))
      case _ => Left(invalid(spec, "has the wrong type"))
    }

  private def windowValue(start: Int, end: Int): ujson.Value =
    ujson.Obj("startYear" -> ujson.Num(start.toDouble), "endYear" -> ujson.Num(end.toDouble))

  private def parseWindowsText(
      spec: FieldSpec,
      text: String
  ): Either[Vector[Violation], ujson.Value] = {
    val parts = text.split(",", -1).toVector.map(_.trim)
    val parsed = parts.map {
      case WindowText(s, e) => Right((s.toInt, e.toInt))
      case _                => Left(invalid(spec, "must be text such as 2000-2005,2006-2010"))
    }
    parsed.collectFirst { case Left(vs) => vs } match {
      case Some(vs) => Left(vs)
      case None     =>
        val windows = parsed.collect { case Right(w) => w }
        val problems = windows.zipWithIndex.flatMap { (w, i) =>
          TimeWindow.check(s"${spec.dotted}[$i]", w._1, w._2)
        }
        if (problems.nonEmpty) Left(problems)
        else Right(ujson.Arr.from(windows.map(w => windowValue(w._1, w._2))))
    }
  }

  private def coerceWindows(
      spec: FieldSpec,
      list: ujson.Arr
  ): Either[Vector[Violation], ujson.Value] = {
    val items = list.arr.toVector.zipWithIndex.map { (item, i) =>
      val path = s"${spec.dotted}[$i]"
      item match {
        case o: ujson.Obj if o.obj.keySet == Set("startYear", "endYear") =>
          (o.obj("startYear"), o.obj("endYear")) match {
            case (s: ujson.Num, e: ujson.Num)
                if integral(s.value, Int.MinValue, Int.MaxValue) && integral(
                  e.value,
                  Int.MinValue,
                  Int.MaxValue
                ) =>
              val problems = TimeWindow.check(path, s.value.toInt, e.value.toInt)
              if (problems.isEmpty) Right(windowValue(s.value.toInt, e.value.toInt))
              else Left(problems)
            case _ =>
              Left(Vector(Violation(INVALID_VALUE, path, "startYear and endYear must be integers")))
          }
        case _ =>
          Left(
            Vector(
              Violation(INVALID_VALUE, path, "must be an object with exactly startYear and endYear")
            )
          )
      }
    }
    val problems = items.collect { case Left(vs) => vs }.flatten
    if (problems.nonEmpty) Left(problems)
    else Right(ujson.Arr.from(items.collect { case Right(w) => w }))
  }

  private val PairsRule =
    "must be a list of {sourceId, targetId} objects or text such as <sourceId>|<targetId>,<sourceId>|<targetId>"

  private def pairValue(source: String, target: String): ujson.Value =
    ujson.Obj("sourceId" -> ujson.Str(source), "targetId" -> ujson.Str(target))

  /** Text form `a|b,c|d`. Researcher IDs contain neither `|` nor `,` nor whitespace. */
  private def parsePairsText(
      spec: FieldSpec,
      text: String
  ): Either[Vector[Violation], ujson.Value] = {
    val parsed = text.split(",", -1).toVector.map(_.trim).map { part =>
      part.split("\\|", -1).toVector.map(_.trim) match {
        case Vector(a, b) if a.nonEmpty && b.nonEmpty => Right(pairValue(a, b))
        case _                                        => Left(invalid(spec, PairsRule))
      }
    }
    parsed.collectFirst { case Left(vs) => vs } match {
      case Some(vs) => Left(vs)
      case None     => Right(ujson.Arr.from(parsed.collect { case Right(p) => p }))
    }
  }

  private def coercePairs(
      spec: FieldSpec,
      list: ujson.Arr
  ): Either[Vector[Violation], ujson.Value] = {
    val items = list.arr.toVector.zipWithIndex.map { (item, i) =>
      item match {
        case o: ujson.Obj if o.obj.keySet == Set("sourceId", "targetId") =>
          (o.obj("sourceId"), o.obj("targetId")) match {
            case (ujson.Str(a), ujson.Str(b)) => Right(pairValue(a, b))
            case _                            =>
              Left(
                Vector(
                  Violation(
                    INVALID_VALUE,
                    s"${spec.dotted}[$i]",
                    "sourceId and targetId must be strings"
                  )
                )
              )
          }
        case _ =>
          Left(
            Vector(
              Violation(
                INVALID_VALUE,
                s"${spec.dotted}[$i]",
                "must be an object with exactly sourceId and targetId"
              )
            )
          )
      }
    }
    val problems = items.collect { case Left(vs) => vs }.flatten
    if (problems.nonEmpty) Left(problems)
    else Right(ujson.Arr.from(items.collect { case Right(p) => p }))
  }

  /** Parses an environment value by field kind. The error never contains the value. */
  private def parseEnv(spec: FieldSpec, raw: String): Either[Vector[Violation], ujson.Value] = {
    def wrong(what: String): Either[Vector[Violation], ujson.Value] =
      Left(
        Vector(
          Violation(
            INVALID_VALUE,
            spec.dotted,
            s"environment variable ${spec.envName} must be $what"
          )
        )
      )
    spec.kind match {
      case FieldKind.Text    => Right(ujson.Str(raw))
      case FieldKind.Integer =>
        raw.trim.toIntOption match {
          case Some(i) => Right(ujson.Num(i.toDouble))
          case None    => wrong("a 32-bit integer")
        }
      case FieldKind.Long =>
        safeLong(raw) match {
          case Some(l) => Right(ujson.Num(l.toDouble))
          case None    => wrong("an integer within +/- 2^53")
        }
      case FieldKind.Decimal =>
        raw.trim.toDoubleOption.filter(d => !d.isNaN && !d.isInfinite) match {
          case Some(d) => Right(ujson.Num(d))
          case None    => wrong("a finite number")
        }
      case FieldKind.Windows =>
        parseWindowsText(spec, raw).left.map(_.map { v =>
          if (v.code == INVALID_VALUE)
            v.copy(message =
              s"environment variable ${spec.envName} must be text such as 2000-2005,2006-2010"
            )
          else v
        })
      case FieldKind.ResearcherPairs =>
        parsePairsText(spec, raw).left.map(_.map { v =>
          if (v.code == INVALID_VALUE)
            v.copy(message =
              s"environment variable ${spec.envName} must be text such as <sourceId>|<targetId>,<sourceId>|<targetId>"
            )
          else v
        })
    }
  }

  // ---- decoding ---------------------------------------------------------------------------------

  /** The tree without object members whose value is `null` (list elements are kept). By this point
    * every required field has been checked (a `null` required value is already `MISSING_FIELD`), so
    * a remaining `null` is an unset optional value or an unset optional section. Removing it lets
    * the decoder apply the typed default: `None` for an `Option`, exactly as before, and the
    * documented default for a defaulted field or section (P13B-B3), instead of a null reference.
    */
  private def withoutNulls(node: ujson.Value): ujson.Value = node match {
    case o: ujson.Obj =>
      val out = ujson.Obj()
      o.obj.foreach { (k, v) => if (v != ujson.Null) out.obj.put(k, withoutNulls(v)) }
      out
    case other => other
  }

  private def decode[T](
      contract: ConfigContract[T],
      tree: ujson.Value
  ): Either[Vector[Violation], T] =
    try Right(ScholarPickler.read[T](ujson.write(tree))(using contract.rw))
    catch { case NonFatal(e) => Left(Contracts.translate(e)) }
}
