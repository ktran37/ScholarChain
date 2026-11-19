package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.MiniJsonSchema
import org.scholarchain.rag.clients.OutputSchemas
import org.scholarchain.rag.llm.*

/** P14-WO-02: the live planner refused every real Claude plan (three `PLAN_QUERY` replies, HTTP
  * 200, `end_turn`, each MALFORMED, then `MODEL_INVALID_OUTPUT`).
  *
  * Conformance between what a model is told the format is and what the decoders accept:
  *   - every output valid under the schema AS SENT (`OutputSchemas.forRequest`, checked here by
  *     `MiniJsonSchema` against the schema file itself, so schema and decoder cannot drift) decodes
  *     and passes the format rules, unless it breaks a stated rule the schema cannot express, and
  *     the prompt states each such rule;
  *   - the deployed composition sends no schema (`ModelClientOptions.structuredOutputs` is false by
  *     default and services passes no options), so the system prompt is the only definition of the
  *     format the model sees: the prompt must name every key of the schema and say that every key
  *     is present and no other key is.
  */
class P14Wo02ConformanceSpec extends FunSuite {

  private val settings = RuntimeFixtures.settings()
  private val limits = settings.limits

  private def sent(id: String): ujson.Value =
    OutputSchemas.forRequest(id).getOrElse(fail(s"no schema resource for $id"))

  private lazy val planSchema = sent(RagVersions.PlanOutputSchema)
  private lazy val synthesisSchema = sent(RagVersions.SynthesisOutputSchema)
  private lazy val adjudicationSchema = sent(RagVersions.AdjudicationOutputSchema)

  private def plan(
      operations: String = "[]",
      names: String = "[]",
      yearFrom: String = "null",
      yearTo: String = "null",
      topics: String = "[]",
      institutions: String = "[]",
      venues: String = "[]",
      metric: String = "null",
      limit: String = "null"
  ): String =
    s"""{"operations":$operations,"researcherNames":$names,"yearFrom":$yearFrom,"yearTo":$yearTo,"topics":$topics,"institutions":$institutions,"venues":$venues,"rankingMetric":$metric,"limit":$limit}"""

  /** Plans a real model may write for the two smoke questions, and the edges of the schema. */
  private val validPlans: Vector[(String, String)] = Vector(
    "all null and empty (abstain)" -> plan(),
    "coauthors of Randal E. Bryant 1996-2009" -> plan(
      operations = """["DIRECT_COAUTHORS"]""",
      names = """["Randal E. Bryant"]""",
      yearFrom = "1996",
      yearTo = "2009"
    ),
    "coauthors, with a temporal comparison and a limit" -> plan(
      operations = """["DIRECT_COAUTHORS","TEMPORAL_COMPARISON"]""",
      names = """["Randal E. Bryant"]""",
      yearFrom = "1996",
      yearTo = "2009",
      limit = "10"
    ),
    "coauthors, pretty-printed, keys in another order" ->
      """{
        |  "limit": null,
        |  "rankingMetric": null,
        |  "venues": [],
        |  "institutions": [],
        |  "topics": [],
        |  "yearTo": 2009,
        |  "yearFrom": 1996,
        |  "researcherNames": ["Randal E. Bryant"],
        |  "operations": ["DIRECT_COAUTHORS"]
        |}""".stripMargin,
    "coauthors, a year written as 1996.0" -> plan(
      operations = """["DIRECT_COAUTHORS"]""",
      names = """["Randal E. Bryant"]""",
      yearFrom = "1996.0",
      yearTo = "2009"
    ),
    "most collaborative in distributed systems" -> plan(
      operations = """["RESEARCHER_RANKING","TOPIC_FILTER"]""",
      topics = """["distributed systems"]""",
      metric = "\"DISTINCT_COAUTHOR_COUNT\""
    ),
    "most collaborative, weighted degree, top 10" -> plan(
      operations = """["RESEARCHER_RANKING"]""",
      topics = """["distributed systems"]""",
      metric = "\"WEIGHTED_DEGREE\"",
      limit = "10"
    ),
    "most collaborative, top 50 (above maxRankingResults 20, within the schema's 100)" -> plan(
      operations = """["RESEARCHER_RANKING","TOPIC_FILTER"]""",
      topics = """["distributed systems"]""",
      metric = "\"DISTINCT_COAUTHOR_COUNT\"",
      limit = "50"
    ),
    "limit at the schema's maximum 100" -> plan(
      operations = """["RESEARCHER_RANKING"]""",
      metric = "\"PUBLICATION_COUNT\"",
      limit = "100"
    ),
    "limit at the schema's minimum 1" -> plan(
      operations = """["RESEARCHER_RANKING"]""",
      metric = "\"CORENESS\"",
      limit = "1"
    ),
    "a metric without a ranking operation" -> plan(
      operations = """["MAXIMUM_TEAM_SIZE"]""",
      names = """["Randal E. Bryant"]""",
      metric = "\"MAXIMUM_COAUTHORS_ON_ONE_PAPER\""
    ),
    "maxResearcherNames (4) names, a single-year window" -> plan(
      operations = """["COMMUNITY_COMPARISON"]""",
      names = """["Randal E. Bryant","Sanjit A. Seshia","J. Smith","O'Neil-Brown"]""",
      yearFrom = "2005",
      yearTo = "2005"
    ),
    "only yearFrom, every filter list at 5 terms" -> plan(
      operations = """["RESEARCHER_RANKING"]""",
      yearFrom = "2010",
      topics = """["a","b","c","d","e"]""",
      institutions = """["Carnegie Mellon University","b","c","d","e"]""",
      venues = """["DAC","ICCAD","CAV","c","d"]""",
      metric = "\"BRIDGE_SCORE\""
    ),
    "every operation" -> plan(
      operations = QueryOperation.values.map(o => "\"" + o.toString + "\"").mkString("[", ",", "]"),
      names = """["Randal E. Bryant"]""",
      metric = "\"WEIGHTED_DEGREE\""
    )
  )

  test("P14-WO-02: the fixtures are valid under rag-plan-output-v1 as sent") {
    validPlans.foreach { (name, json) =>
      assertEquals(MiniJsonSchema.errors(planSchema, ujson.read(json)), Vector.empty, name)
    }
  }

  test("P14-WO-02: every plan valid under rag-plan-output-v1 decodes and passes the format rules") {
    val refused = validPlans.flatMap { (name, json) =>
      PlanDraft.decode(json, limits).left.toOption.map(vs => s"$name -> ${vs.mkString("; ")}")
    }
    assertEquals(refused, Vector.empty)
  }

  test("P14-WO-02: a limit above maxRankingResults is accepted and the plan is clamped to it") {
    val d = PlanDraft
      .decode(
        plan(
          operations = """["RESEARCHER_RANKING","TOPIC_FILTER"]""",
          topics = """["distributed systems"]""",
          metric = "\"DISTINCT_COAUTHOR_COUNT\"",
          limit = "50"
        ),
        limits
      )
      .fold(vs => fail(vs.toString), identity)
    val pq = QueryPlanner
      .build(
        "qry-test0001",
        RagRequest("s-1", "Who are the most collaborative researchers in distributed systems?"),
        d,
        settings,
        Provenance(
          "query-plan-v1",
          SourceType.DERIVED,
          "snapshot-2026-11-05",
          "qry-test0001",
          "q",
          "r",
          RuntimeFixtures.Run
        )
      )
      .fold(e => fail(e), identity)
    assertEquals(pq.limit, limits.maxRankingResults)
  }

  /** Schema-valid plans that break a rule the schema cannot express (a cross-field rule, the
    * configured name cap, a blank string), with the only codes each may get.
    */
  private val ruleBreaking: Vector[(String, String, Set[String])] = Vector(
    (
      "yearFrom after yearTo",
      plan(operations = """["DIRECT_COAUTHORS"]""", yearFrom = "2009", yearTo = "1996"),
      Set("years: INVALID_TIME_WINDOW")
    ),
    (
      "RESEARCHER_RANKING with no metric",
      plan(operations = """["RESEARCHER_RANKING"]"""),
      Set("rankingMetric: REQUIRED_FOR_RESEARCHER_RANKING")
    ),
    (
      "a blank name",
      plan(operations = """["DIRECT_COAUTHORS"]""", names = """[" "]"""),
      Set("researcherNames[0]: INVALID_NAME")
    ),
    (
      "an empty topic",
      plan(operations = """["TOPIC_FILTER"]""", topics = """[""]"""),
      Set("topics[0]: INVALID_TERM")
    ),
    (
      "more names than the input's maxResearcherNames (4), within the schema's 8",
      plan(operations = """["COMMUNITY_COMPARISON"]""", names = """["a","b","c","d","e"]"""),
      Set("researcherNames: TOO_MANY")
    )
  )

  test("P14-WO-02: a schema-valid plan the decoder refuses breaks only a rule the prompt states") {
    ruleBreaking.foreach { (name, json, codes) =>
      assert(MiniJsonSchema.valid(planSchema, json), name)
      val vs = PlanDraft.decode(json, limits).left.toOption.getOrElse(fail(s"$name accepted"))
      assert(vs.nonEmpty && vs.toSet.subsetOf(codes), s"$name -> $vs")
    }
    val p = Prompts.PlannerText
    Vector(
      "not before yearFrom",
      "not null when operations has RESEARCHER_RANKING",
      "non-empty",
      "at most maxResearcherNames"
    ).foreach(rule => assert(p.contains(rule), rule))
  }

  test("P14-WO-02: outputs outside rag-plan-output-v1 are refused by the schema and the decoder") {
    val valid = validPlans(1)._2
    Vector(
      "an echoed schemaVersion" -> valid.replace(
        "{\"operations\"",
        "{\"schemaVersion\":\"rag-plan-output-v1\",\"operations\""
      ),
      "query text in an unknown key" -> (valid.dropRight(
        1
      ) + ""","cypher":"MATCH (n) RETURN n"}"""),
      "a missing key" -> valid.replace(",\"limit\":null", ""),
      "an unknown operation" -> valid.replace("DIRECT_COAUTHORS", "RUN_CYPHER"),
      "an unknown metric" -> plan(
        operations = """["RESEARCHER_RANKING"]""",
        metric = "\"H_INDEX\""
      ),
      "a duplicate operation" -> plan(operations = """["DIRECT_COAUTHORS","DIRECT_COAUTHORS"]"""),
      "limit 0" -> plan(
        operations = """["RESEARCHER_RANKING"]""",
        metric = "\"CORENESS\"",
        limit = "0"
      ),
      "limit 101" -> plan(
        operations = """["RESEARCHER_RANKING"]""",
        metric = "\"CORENESS\"",
        limit = "101"
      ),
      "a null list" -> valid.replace("\"topics\":[]", "\"topics\":null")
    ).foreach { (name, json) =>
      assert(!MiniJsonSchema.valid(planSchema, json), s"schema accepted $name")
      assert(PlanDraft.decode(json, limits).isLeft, s"decoder accepted $name")
    }
  }

  test("P14-WO-02: the schema's allowlists are the runtime's (operations, metrics)") {
    val props = planSchema("properties")
    assertEquals(
      props("operations")("items")("enum").arr.map(_.str).toVector,
      QueryOperation.values.toVector.map(_.toString)
    )
    assertEquals(
      props("rankingMetric")("enum").arr.toVector,
      CollaborationMetric.values.toVector.map(m => ujson.Str(m.toString)) :+ ujson.Null
    )
    // the schema's limit range is the hard cap of maxRankingResults (RagLimits.problems: 1..100)
    assertEquals(props("limit")("minimum").num.toInt, 1)
    assertEquals(props("limit")("maximum").num.toInt, 100)
    assert(RagLimits.problems(RagLimits(maxRankingResults = 100)).isEmpty)
    assert(RagLimits.problems(RagLimits(maxRankingResults = 101)).nonEmpty)
    assertEquals(
      props("researcherNames")("maxItems").num.toInt,
      8 // the hard cap of maxResearcherNames (RagLimits.problems)
    )
  }

  test(
    "P14-WO-02: the planner prompt states the whole format: every key, null or [], no other key"
  ) {
    val p = Prompts.PlannerText
    val keys = planSchema("properties").obj.keys.toVector
    keys.foreach(k =>
      assert(p.contains(s"- $k:") || p.contains(s", $k:") || p.contains(s"$k, "), k)
    )
    Vector(
      "exactly these nine keys",
      "every key always present",
      "no other key",
      "schemaVersion",
      "null",
      "[]",
      "limit",
      "1 to 100"
    ).foreach(s => assert(p.contains(s), s))
  }

  // ---- synthesis (rag-synthesis-output-v1) ------------------------------------------------------

  private lazy val localSynthesis: String = {
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .ask("Who are the coauthors of Randal E. Bryant between 1996 and 2009?")
    assert(!o.abstained, o.abstentionReason.toString)
    org.scholarchain.core.ScholarPickler.write(SynthesisOutput(o.claims.map(_.draft)))
  }

  private val ev = "ev-metric-0123456789abcdef0123456789abcdef"

  private val validSynthesis: Vector[(String, String)] = Vector(
    "no claim" -> """{"claims":[]}""",
    "an assertion with only its kind" ->
      s"""{"claims":[{"text":"x","evidenceIds":["$ev"],"assertions":[{"kind":"METRIC"}]}]}""",
    "every assertion key null" ->
      s"""{"claims":[{"text":"x","evidenceIds":["$ev"],"assertions":[{"kind":"COAUTHOR","researcherId":null,"otherResearcherId":null,"metric":null,"window":null,"value":null,"yearRange":null,"workId":null}]}]}""",
    "every assertion key set" ->
      s"""{"claims":[{"text":"x","evidenceIds":["$ev"],"assertions":[{"kind":"COAUTHOR","researcherId":"r-1","otherResearcherId":"r-2","metric":"PUBLICATION_COUNT","window":"1996-2009","value":"3","yearRange":"1997-2001","workId":"w-1"}]}]}"""
  )

  test("P14-WO-02: every synthesis output valid under rag-synthesis-output-v1 decodes") {
    (validSynthesis :+ ("the local workflow's claims" -> localSynthesis)).foreach { (name, json) =>
      assertEquals(MiniJsonSchema.errors(synthesisSchema, ujson.read(json)), Vector.empty, name)
      assert(SynthesisOutput.decode(json, limits.maxClaims).isRight, name)
    }
    // the schema's evidence ID pattern and the decoder's IdFormat agree on these
    Vector(
      ev -> true,
      "ev-text-chunk-0123456789abcdef0123456789abcdef" -> true,
      "ev-Metric-0123456789abcdef0123456789abcdef" -> false,
      "ev-metric-0123" -> false,
      "metric-0123456789abcdef0123456789abcdef" -> false
    ).foreach { (id, ok) =>
      val json = s"""{"claims":[{"text":"x","evidenceIds":["$id"],"assertions":[]}]}"""
      assertEquals(MiniJsonSchema.valid(synthesisSchema, json), ok, id)
      assertEquals(SynthesisOutput.decode(json, limits.maxClaims).isRight, ok, id)
    }
    // stated rules the schema cannot express: a blank text, more than maxClaims claims
    val blank = s"""{"claims":[{"text":" ","evidenceIds":[],"assertions":[]}]}"""
    assert(MiniJsonSchema.valid(synthesisSchema, blank))
    assertEquals(
      SynthesisOutput.decode(blank, limits.maxClaims),
      Left(Vector("claims[0].text: INVALID"))
    )
  }

  test(
    "P14-WO-02 gap S1, closed by P14-WO-04: the synthesis prompt names every key of its format"
  ) {
    // v7 did not name researcherId, otherResearcherId, yearRange or workId (this word check found
    // them). The word check is weak: it passes when a key appears as any English word. The strict
    // check (an explicit key statement for each key at every level, with its type, nullability,
    // bounds and patterns) is `P14Wo04ConformanceSpec`, which v7 fails and v8 passes.
    val p = Prompts.SynthesisText
    val claimKeys = synthesisSchema("$defs")("claim")("properties").obj.keys.toVector
    val assertionKeys = synthesisSchema("$defs")("assertion")("properties").obj.keys.toVector
    val unnamed = (Vector("claims") ++ claimKeys ++ assertionKeys).filterNot(k =>
      ("\\b" + k + "\\b").r.findFirstIn(p).isDefined
    )
    assertEquals(unnamed, Vector.empty)
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8")
  }

  // ---- entity-resolution adjudication (er-adjudication-response-v1) -----------------------------

  test("P14-WO-02: the adjudication prompt names every key and verdict of its format") {
    val p = Prompts.AdjudicationText
    adjudicationSchema("properties").obj.keys.foreach(k => assert(p.contains(k), k))
    adjudicationSchema("properties")("verdict")("enum").arr.foreach(v =>
      assert(p.contains(v.str), v.str)
    )
    assert(p.contains(AdjudicationRequests.ResponseWireFormat))
    assert(p.contains("no other key"))
    val ok =
      """{"schema":"adjudication-response/1","verdict":"abstain","leftId":"a","rightId":"b","evidence":[],"rationale":""}"""
    assert(MiniJsonSchema.valid(adjudicationSchema, ok))
    assert(!MiniJsonSchema.valid(adjudicationSchema, ok.replace("abstain", "maybe")))
  }

  // ---- end to end: a real-model plan for the smoke question reaches the graph --------------------

  test("P14-WO-02: a schema-valid plan for the smoke question passes the planner stage") {
    val reply = validPlans(1)._2
    val model = new ScriptedModel(
      Vector(r => if (r.task == ModelTask.PLAN_QUERY) Right(reply) else ScriptedModel.Local(r))
    )
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .ask("Who are the coauthors of Randal E. Bryant between 1996 and 2009?", model)
    assertEquals(o.modelFailure, None)
    assertEquals(o.audit.modelCalls.head.attempts.map(_.outcome), Vector("VALID"))
    assertEquals(o.plan.map(_.operations), Some(Vector(QueryOperation.DIRECT_COAUTHORS)))
  }
}
