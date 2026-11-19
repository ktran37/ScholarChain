package org.scholarchain.services

import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse,
  ModelTask
}
import org.scholarchain.rag.runtime.{ModelFailureLog, Prompts, RagVersions}
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.LogSink

/** P14-WO-03 item 2: a query whose model call fails writes one `rag-model-failure-log-v1` line
  * (`ModelFailureLog.line`) on the service's JSON log sink, the sink of the `model_call` and
  * `http_request` lines, on every path that runs the workflow: synchronous, asynchronous (202) and
  * a synchronous request handed off to the asynchronous path (`syncHandOff`, 202). The line names
  * the violation codes of each attempt and never the model's text, the question or a prompt.
  */
class P14Wo03Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  private val valid =
    """{"operations":["DIRECT_COAUTHORS"],"researcherNames":["Randal E. Bryant"],"yearFrom":1996,"yearTo":2009,"topics":[],"institutions":[],"venues":[],"rankingMetric":null,"limit":null}"""

  /** Three malformed plans, one per attempt: an echoed input key holding query text, prose around
    * the object, and the object without `limit` (the shapes of P14-WO-02).
    */
  private val replies: Vector[String] = Vector(
    "{\"schemaVersion\":\"rag-plan-output-v1\",\"cypherQuery\":\"MATCH (n) DETACH DELETE n\"," +
      valid.drop(1),
    "Here is the plan for Randal E. Bryant:\n" + valid,
    valid.replace(",\"limit\":null", "")
  )

  /** Answers every planner call with the next malformed plan (the last one repeats), after
    * `delayMs`; any other task is the local model.
    */
  final class MalformedPlanner(delayMs: Long = 0L) extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val plannerCalls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      if (r.task != ModelTask.PLAN_QUERY) local.complete(r)
      else {
        val n = plannerCalls.getAndIncrement()
        if (delayMs > 0) Thread.sleep(delayMs)
        Right(ModelResponse(modelId, replies(math.min(n, replies.size - 1)), None))
      }
  }

  private def failureLines(log: CapturingLog): Vector[ujson.Value] =
    log.all
      .map(l => ujson.read(l))
      .filter(j =>
        j.obj.get("schemaVersion").exists(_.strOpt.contains(ModelFailureLog.SchemaVersion))
      )

  /** Exactly one failure line, with the planner's codes, and no model, question or prompt text. */
  private def assertOneFailureLine(log: CapturingLog, queryId: Option[String]): Unit = {
    assert(waitFor(5000)(failureLines(log).nonEmpty), log.all.mkString("\n"))
    val lines = failureLines(log)
    assertEquals(lines.size, 1, log.all.mkString("\n"))
    val j = lines.head
    assertEquals(j("event").str, ModelFailureLog.Event)
    assertEquals(j("modelFailure").str, "MODEL_INVALID_OUTPUT")
    queryId.foreach(q => assertEquals(j("queryId").str, q))
    assert(j("queryId").str.startsWith("qry-"), j.toString)
    val calls = j("calls").arr
    assertEquals(calls.size, 1, j.toString)
    assertEquals(calls.head("stage").str, "planner")
    assertEquals(calls.head("task").str, "PLAN_QUERY")
    assertEquals(calls.head("promptId").str, Prompts.Planner.id)
    assertEquals(calls.head("outputSchema").str, RagVersions.PlanOutputSchema)
    val attempts = calls.head("attempts").arr.toVector
    assertEquals(
      attempts.map(a => (a("attempt").num.toInt, a("outcome").str)),
      Vector((1, "MALFORMED"), (2, "MALFORMED"), (3, "MALFORMED"))
    )
    assertEquals(
      attempts.map(_("violations").arr.map(_.str).toVector),
      Vector(
        Vector("?.?: MALFORMED_JSON"),
        Vector("$: MALFORMED_JSON"),
        Vector("limit: MISSING_FIELD")
      )
    )
    val line = ujson.write(j)
    Vector(
      "MATCH",
      "DETACH",
      "cypher",
      "Here is",
      "Bryant",
      "coauthors",
      BryantCoauthors,
      "ScholarChain query planner",
      Prompts.Planner.text.take(40)
    ).foreach(t => assert(!line.contains(t), s"'$t' in $line"))
  }

  test(
    "P14-WO-03: a synchronous query whose planner output never validates is 502 MODEL_FAILURE and logs one rag-model-failure-log-v1 line"
  ) {
    val m = new MalformedPlanner
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val r = s.query(BryantCoauthors)
      assertErrorShape(r, 502, "MODEL_FAILURE")
      assert(r.json("message").str.contains("(MODEL_INVALID_OUTPUT)"), r.body)
      assertEquals(m.plannerCalls.get, 3)
      assertOneFailureLine(s.log, None)
    } finally s.close()
  }

  test(
    "P14-WO-03: an asynchronous query (202) whose planner fails is a FAILED job and logs one failure line naming its query"
  ) {
    val m = new MalformedPlanner
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val ack = s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val job = s.awaitJob(ack.json("jobId").str)
      assertEquals(job("state").str, "FAILED", job.toString)
      assertEquals(job("error")("code").str, "MODEL_FAILURE", job.toString)
      assertOneFailureLine(s.log, Some(ack.json("queryId").str))
    } finally s.close()
  }

  test(
    "P14-WO-03: a synchronous query handed off to the asynchronous path (202) logs one failure line when its planner fails"
  ) {
    val m = new MalformedPlanner(delayMs = 250L)
    val s = running(
      adjust = _.copy(breakerFailures = 1000, syncHandOff = true, syncDeadlineMs = 300L),
      model = m
    )
    try {
      val ack = s.query(BryantCoauthors)
      assertEquals(ack.status, 202, ack.body)
      val job = s.awaitJob(ack.json("jobId").str)
      assertEquals(job("state").str, "FAILED", job.toString)
      assertEquals(job("error")("code").str, "MODEL_FAILURE", job.toString)
      assertOneFailureLine(s.log, Some(ack.json("queryId").str))
    } finally s.close()
  }

  test("P14-WO-03: an answered query and a downstream abstention write no failure line") {
    val s = running(adjust = _.copy(breakerFailures = 1000))
    try {
      assertEquals(s.query(BryantCoauthors).status, 200)
      assertEquals(s.query("Tell a joke").status, 200)
      assertEquals(failureLines(s.log), Vector.empty, s.log.all.mkString("\n"))
    } finally s.close()
  }

  test("P14-WO-03: a log sink that throws never changes the query's outcome") {
    val m = new MalformedPlanner
    val captured = new CapturingLog
    val refused = new AtomicInteger(0)
    val throwing: LogSink = (json: String) =>
      if (json.contains(ModelFailureLog.SchemaVersion)) {
        refused.incrementAndGet()
        throw new RuntimeException("sink down")
      } else captured.line(json)
    val s = start(
      RuntimeInputs(
        config,
        settings.copy(breakerFailures = 1000),
        tokens,
        log = throwing,
        model = m
      ),
      captured
    )
    try {
      val r = s.query(BryantCoauthors)
      assertErrorShape(r, 502, "MODEL_FAILURE")
      assertEquals(refused.get, 1, "the failure line was offered to the sink once")
      assertEquals(failureLines(captured), Vector.empty)
      // the service keeps answering
      assertEquals(s.get("/readyz", token = None).status, 200)
    } finally s.close()
  }
}
