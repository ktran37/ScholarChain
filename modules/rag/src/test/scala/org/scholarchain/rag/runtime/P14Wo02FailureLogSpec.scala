package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.rag.MiniJsonSchema
import org.scholarchain.rag.llm.*

/** P14-WO-02 item 4: a failed structured call is diagnosable from the service log. The record
  * `ModelFailureLog.line` (schema `rag-model-failure-log-v1`) names the violation codes of every
  * attempt, in the safe `ViolationCodes` vocabulary only, and never holds model text.
  */
class P14Wo02FailureLogSpec extends FunSuite {

  private val question = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))

  private lazy val schema: ujson.Value = ujson.read(
    new String(
      Files.readAllBytes(
        repoRoot.resolve(s"prompts/schemas/${RagVersions.ModelFailureLogSchema}.schema.json")
      ),
      StandardCharsets.UTF_8
    )
  )

  private val valid =
    """{"operations":["DIRECT_COAUTHORS"],"researcherNames":["Randal E. Bryant"],"yearFrom":1996,"yearTo":2009,"topics":[],"institutions":[],"venues":[],"rankingMetric":null,"limit":null}"""

  /** Three replies a real model may write from the v1 prompt: an echoed input key holding query
    * text, prose around the object, and the object without `limit`.
    */
  private val replies: Vector[String] = Vector(
    "{\"schemaVersion\":\"rag-plan-output-v1\",\"cypherQuery\":\"MATCH (n) DETACH DELETE n\"," +
      valid.drop(1),
    "Here is the plan for Randal E. Bryant:\n" + valid,
    valid.replace(",\"limit\":null", "")
  )

  private def planner(rs: Vector[String]): ScriptedModel =
    new ScriptedModel(
      rs.map(r =>
        (req: ModelRequest) =>
          if (req.task == ModelTask.PLAN_QUERY) Right(r) else ScriptedModel.Local(req)
      )
    )

  private def ask(model: LanguageModel): RagOutcome =
    RuntimeFixtures.sample(withSemantic = false).ask(question, model)

  test("P14-WO-02: a failed planner call logs the codes of every attempt and no model text") {
    val o = ask(planner(replies))
    assertEquals(o.modelFailure, Some(ModelFailure.MODEL_INVALID_OUTPUT))
    val line = ModelFailureLog.line(o).getOrElse(fail("no failure log line"))
    val json = ujson.read(line)
    assertEquals(MiniJsonSchema.errors(schema, json), Vector.empty, line)
    assertEquals(json("event").str, "model_failure")
    assertEquals(json("queryId").str, o.queryId)
    assertEquals(json("modelFailure").str, "MODEL_INVALID_OUTPUT")
    val call = json("calls").arr.head
    assertEquals(json("calls").arr.size, 1)
    assertEquals(call("stage").str, "planner")
    assertEquals(call("task").str, "PLAN_QUERY")
    assertEquals(call("promptId").str, Prompts.Planner.id)
    assertEquals(call("outputSchema").str, RagVersions.PlanOutputSchema)
    assertEquals(
      call("attempts").arr.map(a => (a("attempt").num.toInt, a("outcome").str)).toVector,
      Vector((1, "MALFORMED"), (2, "MALFORMED"), (3, "MALFORMED"))
    )
    assertEquals(
      call("attempts").arr.map(_("violations").arr.map(_.str).toVector).toVector,
      // an unknown key's name is model text: every segment of its path is "?"
      Vector(
        Vector("?.?: MALFORMED_JSON"),
        Vector("$: MALFORMED_JSON"),
        Vector("limit: MISSING_FIELD")
      )
    )
    // the record is the attempt records' codes; nothing of the replies or the question
    Vector("MATCH", "DETACH", "cypher", "Here is", "Bryant", question).foreach(t =>
      assert(!line.contains(t), t)
    )
  }

  test(
    "P14-WO-02: a failed synthesis call is logged; a query with no model failure has no record"
  ) {
    val ok = ask(new LocalLanguageModel)
    assertEquals(ok.modelFailure, None)
    assertEquals(ModelFailureLog.line(ok), None)
    val o = ask(ScriptedModel.synthesis(_ => Right("""{"claims":[{"text":"x"}]}""")))
    assertEquals(o.modelFailure, Some(ModelFailure.MODEL_INVALID_OUTPUT))
    val json = ujson.read(ModelFailureLog.line(o).get)
    assertEquals(MiniJsonSchema.errors(schema, json), Vector.empty)
    val calls = json("calls").arr
    assertEquals(calls.map(_("stage").str).toVector, Vector("synthesis"))
    assertEquals(
      calls.head("attempts").arr.map(_("violations").arr.map(_.str).toSet).toSet,
      Set(Set("claims[0].evidenceIds: MISSING_FIELD", "claims[0].assertions: MISSING_FIELD"))
    )
  }

  test("P14-WO-02: transient failures log the ModelFailure code of each attempt") {
    val o = ask(new ScriptedModel(Vector(_ => Left(ModelError.Transient("throttled")))))
    assertEquals(o.modelFailure, Some(ModelFailure.MODEL_TRANSIENT))
    val json = ujson.read(ModelFailureLog.line(o).get)
    assertEquals(MiniJsonSchema.errors(schema, json), Vector.empty)
    val attempts = json("calls").arr.head("attempts").arr
    assertEquals(attempts.map(_("outcome").str).toSet, Set("ERROR_TRANSIENT"))
    assertEquals(
      attempts.map(_("violations").arr.map(_.str).toVector).toSet,
      Set(Vector("MODEL_TRANSIENT"))
    )
  }

  test("P14-WO-02: a record whose strings are not the fixed shapes is rewritten, never copied") {
    val o = ask(planner(replies))
    val hostile = ModelCallRecord(
      "Planner stage: MATCH (n)",
      ModelTask.PLAN_QUERY,
      "m",
      "prompt text here",
      "sha256:x",
      "in",
      "rag-plan-output-v1",
      Vector(
        AttemptRecord(
          1,
          "MALFORMED because MATCH (n)",
          1,
          1,
          TokenCountSource.ESTIMATE,
          Vector("cypher: MATCH (n) DETACH DELETE n", "bogusField: MALFORMED_JSON", "NOT_A_RULE")
        )
      ),
      false
    )
    val x = o.copy(
      queryId = "qry-1 MATCH (n)",
      audit = o.audit.copy(modelCalls = Vector(hostile))
    )
    val line = ModelFailureLog.line(x).get
    val json = ujson.read(line)
    assertEquals(MiniJsonSchema.errors(schema, json), Vector.empty, line)
    assertEquals(json("queryId").str, "?")
    val call = json("calls").arr.head
    assertEquals((call("stage").str, call("promptId").str), ("?", "?"))
    assertEquals(call("attempts").arr.head("outcome").str, "OTHER")
    // stage "?" has no field names: every path segment is "?", an unknown rule is unrecognized
    assertEquals(
      call("attempts").arr.head("violations").arr.map(_.str).toVector,
      Vector("UNRECOGNIZED_VIOLATION", "?: MALFORMED_JSON")
    )
    Vector("MATCH", "DETACH", "cypher", "bogusField", "prompt text").foreach(t =>
      assert(!line.contains(t), t)
    )
  }
}
