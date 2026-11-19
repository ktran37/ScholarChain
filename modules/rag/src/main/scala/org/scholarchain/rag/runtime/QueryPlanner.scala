package org.scholarchain.rag.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.safety.UntrustedText

/** The planner model's input (`rag-planner-input-v1`). `question` is cleaned untrusted text. */
final case class PlannerInput(
    schemaVersion: String,
    question: String,
    allowedOperations: Vector[String],
    allowedMetrics: Vector[String],
    configuredWindows: Vector[String],
    maxResearcherNames: Int
)

object PlannerInput {
  given rw: ScholarPickler.ReadWriter[PlannerInput] = ScholarPickler.macroRW
}

/** The planner model's output (`rag-plan-output-v1`). There is no field for query text, a URL or
  * reasoning, and an unknown field makes the output invalid, so the planner cannot pass database
  * code or hidden reasoning to the runtime.
  */
final case class PlanDraft(
    operations: Vector[String],
    researcherNames: Vector[String],
    yearFrom: Option[Int],
    yearTo: Option[Int],
    topics: Vector[String],
    institutions: Vector[String],
    venues: Vector[String],
    rankingMetric: Option[String],
    limit: Option[Int]
)

object PlanDraft {
  given rw: ScholarPickler.ReadWriter[PlanDraft] = ScholarPickler.macroRW

  val MaxNameChars: Int = 200
  val MaxTermChars: Int = 100
  val MaxTerms: Int = 5

  /** Every rule of the format; empty when the draft may be used. A draft valid under the schema
    * file `rag-plan-output-v1` breaks a rule here only for a rule the schema cannot express and the
    * planner prompt states: a blank name or term, more names than the input's `maxResearcherNames`,
    * `yearFrom` after `yearTo`, or `RESEARCHER_RANKING` with no metric (`P14Wo02ConformanceSpec`
    * checks every case against the schema file).
    */
  def violations(d: PlanDraft, limits: RagLimits): Vector[String] = {
    def nulls[A](name: String, xs: Vector[A]) =
      if (xs == null) Vector(s"$name: MISSING")
      else xs.zipWithIndex.collect { case (null, i) => s"$name[$i]: NULL" }
    val structural =
      nulls("operations", d.operations) ++ nulls("researcherNames", d.researcherNames) ++
        nulls("topics", d.topics) ++ nulls("institutions", d.institutions) ++ nulls(
          "venues",
          d.venues
        )
    if (structural.nonEmpty) structural
    else {
      val ops = d.operations.map(o => o -> QueryOperation.values.find(_.toString == o))
      val metric = d.rankingMetric.map(m => m -> CollaborationMetric.values.find(_.toString == m))
      def terms(name: String, xs: Vector[String]) =
        (if (xs.size > MaxTerms) Vector(s"$name: TOO_MANY") else Vector.empty) ++
          xs.zipWithIndex.collect {
            case (x, i) if x.trim.isEmpty || x.length > MaxTermChars => s"$name[$i]: INVALID_TERM"
          }
      // codes only: the rejected operation or metric name is model text (P11-R1-02)
      ops.zipWithIndex.collect { case ((_, None), i) => s"operations[$i]: UNKNOWN_OPERATION" } ++
        (if (ops.map(_._1).distinct.size != ops.size) Vector("operations: DUPLICATE")
         else Vector.empty) ++
        (if (d.researcherNames.size > limits.maxResearcherNames) Vector("researcherNames: TOO_MANY")
         else Vector.empty) ++
        d.researcherNames.zipWithIndex.collect {
          case (n, i) if n.trim.isEmpty || n.length > MaxNameChars =>
            s"researcherNames[$i]: INVALID_NAME"
        } ++
        TimeWindow.checkOptional("years", d.yearFrom, d.yearTo).map(v => s"${v.path}: ${v.code}") ++
        terms("topics", d.topics) ++ terms("institutions", d.institutions) ++ terms(
          "venues",
          d.venues
        ) ++
        metric.collect { case (_, None) => "rankingMetric: UNKNOWN_METRIC" } ++
        (if (d.operations.contains("RESEARCHER_RANKING") && d.rankingMetric.isEmpty)
           Vector("rankingMetric: REQUIRED_FOR_RESEARCHER_RANKING")
         else Vector.empty) ++
        // the schema's range (1..RagLimits.HardMaxRankingResults); `QueryPlanner.build` lowers a
        // limit above the configured maxRankingResults to it (P14-WO-02: a limit the schema admits
        // is never a malformed output)
        d.limit.toVector.collect {
          case n if n < 1 || n > RagLimits.HardMaxRankingResults => "limit: OUT_OF_RANGE"
        }
    }
  }

  /** The field names of `rag-plan-output-v1`: the only path segments a violation code may name. */
  val FieldNames: Set[String] =
    PlanDraft(
      Vector.empty,
      Vector.empty,
      None,
      None,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      None,
      None
    ).productElementNames.toSet

  /** The names `violations` writes into a code beyond `FieldNames`: the time-window paths of
    * `TimeWindow.checkOptional("years", ...)` (`years`, `years.from`, `years.to`, and the
    * `startYear` and `endYear` of `TimeWindow.check`) and every rule code of `violations`. A code
    * outside it is rewritten by `StructuredCall.run` (Phase 11 repair 18, P11-R2-02).
    */
  val ViolationVocabulary: ViolationCodes.Vocabulary =
    ViolationCodes.Vocabulary.of(
      FieldNames ++ Set("years", "from", "to", "startYear", "endYear"),
      Set(
        "MISSING",
        "NULL",
        "TOO_MANY",
        "INVALID_TERM",
        "UNKNOWN_OPERATION",
        "DUPLICATE",
        "INVALID_NAME",
        "UNKNOWN_METRIC",
        "REQUIRED_FOR_RESEARCHER_RANKING",
        "OUT_OF_RANGE"
      )
    )

  /** Parses and checks one model output; violation codes name schema fields only (P11-R1-02). */
  def decode(json: String, limits: RagLimits): Either[Vector[String], PlanDraft] =
    Contracts.parse[PlanDraft](json) match {
      case Left(vs) =>
        Left(vs.take(4).map(v => s"${ViolationCodes.path(v.path, FieldNames)}: ${v.code}"))
      case Right(d) =>
        violations(d, limits) match {
          case vs if vs.nonEmpty => Left(vs)
          case _                 => Right(d)
        }
    }
}

/** A question as the runtime receives it, with the optional typed sections of the README
  * `POST /v1/query` request. Typed sections override what the planner extracts from text; they are
  * typed values, never query text.
  */
final case class RagRequest(
    sessionId: String,
    question: String,
    constraints: Option[QueryConstraints] = None,
    analysis: Option[QueryAnalysis] = None,
    retrieval: Option[QueryRetrieval] = None,
    output: Option[QueryOutput] = None
)

/** The planner's result: the validated core plan and the extra typed values the plan contract has
  * no field for (`limit`).
  */
final case class PlannedQuery(plan: QueryPlan, limit: Int)

/** The planner stage's result: the plan or why there is none, the model call record, and the typed
  * model failure when the planner model call failed (Phase 11 repair 01).
  */
final case class PlannerResult(
    plan: Either[String, PlannedQuery],
    record: Option[ModelCallRecord],
    modelFailure: Option[ModelFailure]
)

/** Stage 1, QueryPlannerAgent: question to a typed, validated `QueryPlan`. The model only fills
  * `rag-plan-output-v1`; operations are mapped to the `QueryOperation` allowlist and metrics to
  * `CollaborationMetric`, so nothing the user writes reaches a store as code.
  */
object QueryPlanner {

  def input(question: String, settings: RagSettings): PlannerInput =
    PlannerInput(
      RagVersions.PlannerInputSchema,
      UntrustedText.clean(question, settings.limits.maxQuestionChars),
      QueryOperation.values.toVector.map(_.toString),
      CollaborationMetric.values.toVector.map(_.toString),
      settings.windows.map(_.label),
      settings.limits.maxResearcherNames
    )

  def request(question: String, settings: RagSettings): ModelRequest =
    ModelRequest(
      ModelTask.PLAN_QUERY,
      Prompts.Planner.id,
      Prompts.Planner.sha256,
      Prompts.Planner.text,
      RagVersions.PlannerInputSchema,
      RagVersions.PlanOutputSchema,
      ScholarPickler.write(input(question, settings)),
      settings.limits.plannerOutputTokens,
      1,
      None
    )

  /** The validated plan, or why there is none (with the model call record when a call was made). */
  def plan(
      queryId: String,
      req: RagRequest,
      model: LanguageModel,
      settings: RagSettings,
      provenance: Provenance
  ): (Either[String, PlannedQuery], Option[ModelCallRecord]) = {
    val r = run(queryId, req, model, settings, provenance)
    (r.plan, r.record)
  }

  /** `plan` with the typed model failure: `modelFailure` is set exactly when the planner model call
    * failed (the reason is then `planner: <ModelFailure.reason>`); a plan the model produced that
    * does not validate, or that has no allowlisted operation, is not a model failure.
    */
  def run(
      queryId: String,
      req: RagRequest,
      model: LanguageModel,
      settings: RagSettings,
      provenance: Provenance
  ): PlannerResult =
    StructuredCall.run(
      "planner",
      model,
      settings.synthesisModel,
      request(req.question, settings),
      settings.limits.maxModelAttempts,
      PlanDraft.decode(_, settings.limits),
      PlanDraft.ViolationVocabulary
    ) match {
      case Left(f) => PlannerResult(Left(s"planner: ${f.reason}"), Some(f.record), Some(f.code))
      case Right((draft, rec)) =>
        PlannerResult(build(queryId, req, draft, settings, provenance), Some(rec), None)
    }

  /** The core plan of a draft and the request's typed sections. */
  def build(
      queryId: String,
      req: RagRequest,
      d: PlanDraft,
      settings: RagSettings,
      provenance: Provenance
  ): Either[String, PlannedQuery] = {
    val fromDraft = d.operations.flatMap(o => QueryOperation.values.find(_.toString == o))
    val constraints = req.constraints.getOrElse(
      QueryConstraints(
        d.yearFrom,
        d.yearTo,
        d.topics.map(UntrustedText.clean(_, PlanDraft.MaxTermChars)),
        d.institutions.map(UntrustedText.clean(_, PlanDraft.MaxTermChars)),
        d.venues.map(UntrustedText.clean(_, PlanDraft.MaxTermChars))
      )
    )
    val implied =
      (if (constraints.topics.nonEmpty) Vector(QueryOperation.TOPIC_FILTER) else Vector.empty) ++
        (if (constraints.institutions.nonEmpty) Vector(QueryOperation.INSTITUTION_FILTER)
         else Vector.empty)
    val draftMetric = d.rankingMetric.flatMap(m => CollaborationMetric.values.find(_.toString == m))
    val analysis = req.analysis.getOrElse(
      QueryAnalysis(
        rankingMetric = draftMetric.orElse(
          Option.when(fromDraft.contains(QueryOperation.BRIDGE_RANKING))(
            CollaborationMetric.BRIDGE_SCORE
          )
        ),
        includeTeamSize = fromDraft.contains(QueryOperation.MAXIMUM_TEAM_SIZE),
        includeBridgeMetrics = fromDraft.contains(QueryOperation.BRIDGE_RANKING),
        includeCommunities = fromDraft.contains(QueryOperation.COMMUNITY_COMPARISON),
        includePaths = fromDraft.contains(QueryOperation.SHORTEST_PATH)
      )
    )
    val ops = (fromDraft ++ implied).distinct
    val retrieval = req.retrieval.getOrElse(
      QueryRetrieval(settings.graphLimit, settings.vectorLimit, settings.limits.maxPathDepth)
    )
    if (ops.isEmpty) Left("planner: no allowlisted operation matches the question")
    else {
      val plan = QueryPlan(
        queryId,
        UntrustedText.clean(req.question, settings.limits.maxQuestionChars),
        ops,
        d.researcherNames.map(_.trim).distinct,
        constraints,
        analysis,
        retrieval,
        req.output.getOrElse(QueryOutput(true, true, true)),
        Prompts.Planner.id,
        provenance.copy(schemaVersion = SchemaVersions.QueryPlan.current)
      )
      summon[Validator[QueryPlan]].validate(plan) match {
        case vs if vs.nonEmpty =>
          Left(
            s"planner: the plan is invalid: ${vs.take(3).map(v => s"${v.path} ${v.code}").mkString(", ")}"
          )
        case _ =>
          Right(PlannedQuery(plan, d.limit.getOrElse(10).min(settings.limits.maxRankingResults)))
      }
    }
  }
}
