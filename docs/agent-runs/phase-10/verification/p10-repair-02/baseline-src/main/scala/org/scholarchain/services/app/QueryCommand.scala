package org.scholarchain.services.app

import scala.util.Try

import org.scholarchain.core.*
import org.scholarchain.services.http.{ApiError, ErrorCode}

enum ResponseMode(val wire: String) {
  case SYNC extends ResponseMode("synchronous")
  case ASYNC extends ResponseMode("asynchronous")
}

/** A validated `POST /v1/query` body (README request plus the optional `sessionId` and `mode`).
  * Every value is typed; no text from it ever becomes query text.
  */
final case class QueryCommand(
    question: String,
    sessionId: Option[String],
    mode: ResponseMode,
    constraints: Option[QueryConstraints],
    analysis: Option[QueryAnalysis],
    retrieval: Option[QueryRetrieval],
    output: Option[QueryOutput]
) {

  /** The canonical request form behind `requestDigest` (`services-request-digest/1`): the route ID
    * and the normalized body with every key in a fixed order and absent sections as `null`. It
    * never includes a header: not `Authorization`, not `Idempotency-Key`, not request or trace IDs.
    */
  def canonical(routeId: String): String = {
    def strs(v: Vector[String]) = ujson.Arr.from(v.map(ujson.Str(_)))
    def opt[A](o: Option[A])(f: A => ujson.Value): ujson.Value = o.fold(ujson.Null)(f)
    val body = ujson.Obj(
      "question" -> question,
      "sessionId" -> opt(sessionId)(ujson.Str(_)),
      "mode" -> mode.wire,
      "constraints" -> opt(constraints)(c =>
        ujson.Obj(
          "yearFrom" -> opt(c.yearFrom)(ujson.Num(_)),
          "yearTo" -> opt(c.yearTo)(ujson.Num(_)),
          "topics" -> strs(c.topics),
          "institutions" -> strs(c.institutions),
          "venues" -> strs(c.venues)
        )
      ),
      "analysis" -> opt(analysis)(a =>
        ujson.Obj(
          "rankingMetric" -> opt(a.rankingMetric)(m => ujson.Str(m.toString)),
          "includeTeamSize" -> a.includeTeamSize,
          "includeBridgeMetrics" -> a.includeBridgeMetrics,
          "includeCommunities" -> a.includeCommunities,
          "includePaths" -> a.includePaths
        )
      ),
      "retrieval" -> opt(retrieval)(r =>
        ujson.Obj(
          "graphLimit" -> r.graphLimit,
          "vectorLimit" -> r.vectorLimit,
          "maxPathDepth" -> r.maxPathDepth
        )
      ),
      "output" -> opt(output)(o =>
        ujson.Obj(
          "includeEvidence" -> o.includeEvidence,
          "includeScores" -> o.includeScores,
          "includeUncertainty" -> o.includeUncertainty
        )
      )
    )
    s"services-request-digest/1\n$routeId\n${ujson.write(body)}"
  }

  def digest(routeId: String): String = Hashing.textHash(canonical(routeId))
}

/** Boundary validation of the `POST /v1/query` body (400 errors only; capability checks that give
  * 422 are `QueryCapabilities`). Strict: unknown keys are refused at every level, every JSON null
  * is refused except where the README allows it (`yearFrom`, `yearTo`, `rankingMetric`,
  * `sessionId`, and a whole absent section), and nested values are checked here, not by
  * `Contracts.parse` (which lets null strings and collections through; core's `ScholarPickler`
  * note).
  */
object QueryCommand {

  val MaxQuestionChars: Int = 2000
  val MaxTerms: Int = 10
  val MaxTermChars: Int = 200
  val MinYear: Int = 1900
  val MaxYear: Int = 2100
  private val SessionRe = "^[A-Za-z0-9._:-]{1,128}$".r

  private val TopKeys =
    Set("question", "sessionId", "mode", "constraints", "analysis", "retrieval", "output")

  private def bad(path: String, why: String): ApiError =
    ApiError(ErrorCode.INVALID_FIELD, s"$path: $why")

  private def objectAt(
      v: ujson.Value,
      path: String,
      keys: Set[String]
  ): Either[ApiError, ujson.Obj] =
    v match {
      case o: ujson.Obj =>
        o.value.keys.find(k => !keys.contains(k)) match {
          case Some(k) => Left(bad(path, s"unknown field '${clip(k)}'"))
          case None    => Right(o)
        }
      case _ => Left(bad(path, "must be an object"))
    }

  private def clip(s: String): String =
    s.take(64).filter(c => c >= ' ' && c != '\'' && c != '"' && c != '\\')

  private def field(o: ujson.Obj, k: String): Option[ujson.Value] = o.value.get(k)

  private def string(o: ujson.Obj, path: String, k: String): Either[ApiError, Option[String]] =
    field(o, k) match {
      case None | Some(ujson.Null) => Right(None)
      case Some(ujson.Str(s))      => Right(Some(s))
      case Some(_)                 => Left(bad(s"$path.$k", "must be a string"))
    }

  private def bool(
      o: ujson.Obj,
      path: String,
      k: String,
      default: Option[Boolean]
  ): Either[ApiError, Boolean] =
    field(o, k) match {
      case None if default.isDefined => Right(default.get)
      case None                      => Left(bad(s"$path.$k", "is required"))
      case Some(ujson.Bool(b))       => Right(b)
      case Some(_)                   => Left(bad(s"$path.$k", "must be true or false"))
    }

  private def int(
      o: ujson.Obj,
      path: String,
      k: String,
      lo: Int,
      hi: Int,
      nullable: Boolean
  ): Either[ApiError, Option[Int]] =
    field(o, k) match {
      case None if nullable             => Right(None)
      case Some(ujson.Null) if nullable => Right(None)
      case None                         => Left(bad(s"$path.$k", "is required"))
      case Some(ujson.Num(d)) if d.isWhole && d >= lo && d <= hi => Right(Some(d.toInt))
      case Some(_) => Left(bad(s"$path.$k", s"must be a whole number within $lo..$hi"))
    }

  private def terms(o: ujson.Obj, path: String, k: String): Either[ApiError, Vector[String]] =
    field(o, k) match {
      case None                => Right(Vector.empty)
      case Some(ujson.Arr(vs)) =>
        if (vs.size > MaxTerms) Left(bad(s"$path.$k", s"must list at most $MaxTerms terms"))
        else
          vs.toVector.zipWithIndex.foldLeft[Either[ApiError, Vector[String]]](Right(Vector.empty)) {
            case (acc, (ujson.Str(s), _)) if s.trim.nonEmpty && s.length <= MaxTermChars =>
              acc.map(_ :+ s.trim)
            case (acc, (_, i)) =>
              acc.flatMap(_ =>
                Left(
                  bad(
                    s"$path.$k[$i]",
                    s"must be a non-blank string of at most $MaxTermChars characters"
                  )
                )
              )
          }
      case Some(_) => Left(bad(s"$path.$k", "must be an array of strings"))
    }

  private def section[A](top: ujson.Obj, k: String)(
      f: ujson.Value => Either[ApiError, A]
  ): Either[ApiError, Option[A]] =
    field(top, k) match {
      case None | Some(ujson.Null) => Right(None)
      case Some(v)                 => f(v).map(Some(_))
    }

  def parse(v: ujson.Value): Either[ApiError, QueryCommand] =
    for {
      top <- objectAt(v, "$", TopKeys)
      question <- field(top, "question") match {
        case Some(ujson.Str(q)) if q.trim.isEmpty => Left(bad("$.question", "must not be blank"))
        case Some(ujson.Str(q)) if q.length > MaxQuestionChars =>
          Left(bad("$.question", s"must be at most $MaxQuestionChars characters"))
        case Some(ujson.Str(q)) => Right(q)
        case None               => Left(bad("$.question", "is required"))
        case Some(_)            => Left(bad("$.question", "must be a string"))
      }
      sessionId <- string(top, "$", "sessionId").flatMap {
        case Some(s) if !SessionRe.matches(s) =>
          Left(bad("$.sessionId", "must be 1 to 128 of [A-Za-z0-9._:-]"))
        case other => Right(other)
      }
      mode <- string(top, "$", "mode").flatMap {
        case None                                    => Right(ResponseMode.SYNC)
        case Some(m) if m == ResponseMode.SYNC.wire  => Right(ResponseMode.SYNC)
        case Some(m) if m == ResponseMode.ASYNC.wire => Right(ResponseMode.ASYNC)
        case Some(_) => Left(bad("$.mode", "must be 'synchronous' or 'asynchronous'"))
      }
      constraints <- section(top, "constraints") { c =>
        for {
          o <- objectAt(
            c,
            "$.constraints",
            Set("yearFrom", "yearTo", "topics", "institutions", "venues")
          )
          from <- int(o, "$.constraints", "yearFrom", MinYear, MaxYear, nullable = true)
          to <- int(o, "$.constraints", "yearTo", MinYear, MaxYear, nullable = true)
          _ <- (from, to) match {
            case (Some(a), Some(b)) if a > b =>
              Left(bad("$.constraints", "yearFrom must not be after yearTo"))
            case _ => Right(())
          }
          topics <- terms(o, "$.constraints", "topics")
          institutions <- terms(o, "$.constraints", "institutions")
          venues <- terms(o, "$.constraints", "venues")
        } yield QueryConstraints(from, to, topics, institutions, venues)
      }
      analysis <- section(top, "analysis") { a =>
        val p = "$.analysis"
        for {
          o <- objectAt(
            a,
            p,
            Set(
              "rankingMetric",
              "includeTeamSize",
              "includeBridgeMetrics",
              "includeCommunities",
              "includePaths"
            )
          )
          metric <- string(o, p, "rankingMetric").flatMap {
            case None    => Right(None)
            case Some(m) =>
              CollaborationMetric.values
                .find(_.toString == m)
                .map(Some(_))
                .toRight(bad(s"$p.rankingMetric", "is not a known collaboration metric"))
          }
          team <- bool(o, p, "includeTeamSize", Some(false))
          bridges <- bool(o, p, "includeBridgeMetrics", Some(false))
          communities <- bool(o, p, "includeCommunities", Some(false))
          paths <- bool(o, p, "includePaths", Some(false))
        } yield QueryAnalysis(metric, team, bridges, communities, paths)
      }
      retrieval <- section(top, "retrieval") { r =>
        val p = "$.retrieval"
        for {
          o <- objectAt(r, p, Set("graphLimit", "vectorLimit", "maxPathDepth"))
          g <- int(o, p, "graphLimit", 1, Int.MaxValue, nullable = false)
          vl <- int(o, p, "vectorLimit", 1, Int.MaxValue, nullable = false)
          d <- int(o, p, "maxPathDepth", 1, Int.MaxValue, nullable = false)
        } yield QueryRetrieval(g.get, vl.get, d.get)
      }
      output <- section(top, "output") { x =>
        val p = "$.output"
        for {
          o <- objectAt(x, p, Set("includeEvidence", "includeScores", "includeUncertainty"))
          e <- bool(o, p, "includeEvidence", None)
          s <- bool(o, p, "includeScores", None)
          u <- bool(o, p, "includeUncertainty", None)
        } yield QueryOutput(e, s, u)
      }
    } yield QueryCommand(question, sessionId, mode, constraints, analysis, retrieval, output)

  /** Parses a body: valid UTF-8 JSON whose top level is an object, else 400 `MALFORMED_JSON`. */
  def json(body: Array[Byte]): Either[ApiError, ujson.Value] = {
    val decoder = java.nio.charset.StandardCharsets.UTF_8
      .newDecoder()
      .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
      .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    val malformed = ApiError(ErrorCode.MALFORMED_JSON, "the request body is not valid JSON")
    Try(decoder.decode(java.nio.ByteBuffer.wrap(body)).toString).toOption
      .toRight(malformed)
      .flatMap(text => Try(ujson.read(text)).toOption.toRight(malformed))
      .flatMap {
        case o: ujson.Obj => Right(o)
        case _ => Left(ApiError(ErrorCode.MALFORMED_JSON, "the request body must be a JSON object"))
      }
  }
}

/** What this deployment can answer (422 when a valid request asks for more). Each rule cites the
  * runtime behaviour it mirrors, so a request is refused up front instead of abstaining later.
  */
object QueryCapabilities {

  /** S3 Vectors `topK` bound (`ServiceLimits.VectorQueryMaxTopK`). */
  val MaxVectorLimit: Int = org.scholarchain.storage.api.ServiceLimits.VectorQueryMaxTopK
  val MaxGraphLimit: Int = 10000

  def check(
      c: QueryCommand,
      windows: Vector[TimeWindow],
      hardMaxPathDepth: Int
  ): Either[ApiError, Unit] = {
    def unsupported(code: ErrorCode, why: String) = Left(ApiError(code, why))
    val cs = c.constraints
    if (cs.exists(_.venues.nonEmpty))
      // rag GraphStages: "a venue filter is not supported by the ranking templates"
      unsupported(
        ErrorCode.UNSUPPORTED_CONSTRAINT,
        "venue constraints are not supported by this deployment"
      )
    else if (
      cs.exists(x => x.yearFrom.isDefined || x.yearTo.isDefined) && {
        val lo = cs.flatMap(_.yearFrom).getOrElse(Int.MinValue)
        val hi = cs.flatMap(_.yearTo).getOrElse(Int.MaxValue)
        !windows.exists(w => w.startYear <= hi && w.endYear >= lo)
      }
    )
      unsupported(
        ErrorCode.UNSUPPORTED_CONSTRAINT,
        s"the year range overlaps no configured graph window (${windows.map(_.label).mkString(", ")})"
      )
    else
      c.retrieval match {
        case Some(r) if r.maxPathDepth > hardMaxPathDepth =>
          unsupported(
            ErrorCode.UNSUPPORTED_RETRIEVAL_PLAN,
            s"retrieval.maxPathDepth above $hardMaxPathDepth is not supported"
          )
        case Some(r) if r.vectorLimit > MaxVectorLimit =>
          unsupported(
            ErrorCode.UNSUPPORTED_RETRIEVAL_PLAN,
            s"retrieval.vectorLimit above $MaxVectorLimit is not supported"
          )
        case Some(r) if r.graphLimit > MaxGraphLimit =>
          unsupported(
            ErrorCode.UNSUPPORTED_RETRIEVAL_PLAN,
            s"retrieval.graphLimit above $MaxGraphLimit is not supported"
          )
        case _ => Right(())
      }
  }
}
