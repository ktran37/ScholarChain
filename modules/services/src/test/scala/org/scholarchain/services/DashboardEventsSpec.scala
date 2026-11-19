package org.scholarchain.services

import java.nio.file.Files

import munit.FunSuite

import org.scholarchain.rag.clients.{CallOutcome, ModelCallLog, PriceTable}
import org.scholarchain.services.observe.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{VectorIndexes}
import org.scholarchain.services.ports.MemoryVectorIndex

/** P13B-B6 item 5: the model-usage and vector-client events against the field names of the Phase 12
  * dashboard queries (`infra/terraform/modules/observability/main.tf`, read only).
  */
class DashboardEventsSpec extends FunSuite {

  private lazy val dashboard: String =
    Files.readString(TestKit.moduleFile("../../infra/terraform/modules/observability/main.tf"))

  private def queryWith(marker: String): String =
    dashboard.linesIterator
      .find(l => l.contains("query") && l.contains(marker))
      .getOrElse(fail(marker))

  private def fieldsOf(q: String): Set[String] =
    ("""(?:sum|avg|pct)\((\w+)""".r.findAllMatchIn(q).map(_.group(1)) ++
      """ by ([\w, ]+)""".r.findAllMatchIn(q).flatMap(_.group(1).split(",").map(_.trim)) ++
      """filter (\w+) """.r.findAllMatchIn(q).map(_.group(1))).toSet

  private val record = ModelCallLog(
    ModelCallLog.SchemaVersion,
    ModelCallLog.Event,
    "anthropic",
    "claude-haiku-5-5",
    "SYNTHESIZE_ANSWER",
    Some("rag-synthesis-prompt-v1"),
    Some("req_1"),
    1,
    1,
    1,
    100,
    20,
    0,
    0,
    None,
    42L,
    CallOutcome.OK,
    Some(200),
    Some("end_turn"),
    Some(0.00002),
    PriceTable.Version
  )

  test("model_call: the dashboard query's fields are in every model-usage line") {
    val q = queryWith("event = 'model_call'")
    val fields = fieldsOf(q)
    assert(
      Set("inputTokens", "outputTokens", "estimatedCostUsd", "provider", "modelId", "outcome")
        .subsetOf(fields),
      fields.toString
    )
    val lines = Vector.newBuilder[String]
    ModelUsageEvents.sink(l => lines += l).record(record)
    val line = ujson.read(lines.result().head)
    assertEquals(line("event").str, "model_call")
    (fields - "event").foreach(f => assert(line.obj.contains(f), s"missing $f"))
    assert(line.obj.contains("task") && line.obj.contains("latencyMs"))
    // no prompt, input or answer text field exists in the record
    assert(
      !line.obj.keySet.exists(k =>
        Set("prompt", "systemPrompt", "input", "text", "answer").contains(k)
      )
    )
  }

  test(
    "vector_call: one line per call with the dashboard fields; no vector, key or filter logged"
  ) {
    // P13B-B7-FOLLOW-02: `filter event = 'vector_call' | stats count(*) as calls, sum(resultCount)
    // as results, avg(latencyMs) as avgMs, pct(latencyMs, 95) as p95Ms by index, operation,
    // outcome` over the services, loader and worker log groups
    val q = queryWith("event = 'vector_call'")
    assert(q.contains("local.vector_lg"), "the widget reads every vector_call log group")
    val all = fieldsOf(q)
    assertEquals(
      all,
      Set("event", "resultCount", "latencyMs", "index", "operation", "outcome"),
      q
    )
    val fields = all - "event"
    val lines = Vector.newBuilder[String]
    val specs = VectorIndexes.definitions(8, DistanceMetric.COSINE).toOption.get
    val logical = (id: String) => if (VectorIndexes.ids.contains(id)) id else "unknown"
    val ix = new LoggedVectorIndex(new MemoryVectorIndex(specs), l => lines += l, logical)
    val key = "run-secretlike-key/summary-1"
    ix.query(VectorIndexes.ResearcherProfile, Vector.fill(8)(0.5f), 3, None)
    ix.get(VectorIndexes.ResearcherProfile, Vector(key))
    ix.query("not-an-index", Vector.fill(8)(0.5f), 3, None)
    val out = lines.result().map(ujson.read(_))
    assertEquals(out.map(_("operation").str), Vector("query", "get", "query"))
    out.foreach { e =>
      assertEquals(e("event").str, VectorCallEvent.Event)
      fields.foreach(f => assert(e.obj.contains(f), s"missing $f"))
      assert(e("resultCount").numOpt.isDefined && e("latencyMs").numOpt.isDefined, e.toString)
      // exactly these fields: `status` is gone (no widget or filter reads it since the vector
      // widget groups by `outcome`)
      assertEquals(
        e.obj.keySet.toSet,
        Set(
          "schemaVersion",
          "event",
          "index",
          "operation",
          "count",
          "resultCount",
          "latencyMs",
          "outcome"
        )
      )
    }
    assert(!dashboard.contains("event like /vector/"), "the old vector widget query is gone")
    assertEquals(out.map(_("outcome").str), Vector("OK", "OK", "NotFound"))
    assertEquals(out.last("index").str, "unknown")
    assert(lines.result().forall(l => !l.contains(key) && !l.contains("0.5")))
  }

  test("logical index names: a physical name is logged as its logical ID") {
    val cfg = TestKit.config
    val f = VectorCallEvent.logicalOf(cfg.s3Vectors.indexes)
    val physical =
      VectorIndexes.physicalName(VectorIndexes.PaperAbstract, cfg.s3Vectors.indexes).toOption.get
    assertEquals(f(physical), VectorIndexes.PaperAbstract)
    assertEquals(f("some-other-index"), "unknown")
  }
}
