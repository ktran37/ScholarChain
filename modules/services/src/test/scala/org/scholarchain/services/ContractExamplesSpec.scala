package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.time.Instant

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.QueryCommand
import org.scholarchain.services.http.Paths

/** The canonical request and response examples (`src/test/resources/contract/` JSON files, cited by
  * the API documentation) are exactly what the service accepts and returns. Every run sends the
  * request examples to a running service with a fixed clock and fixed request and trace IDs and
  * compares each response with its example byte for byte (pretty-printed, two spaces). Only the
  * explain example has its latency fields normalized to 0 (they depend on thread timing).
  */
class ContractExamplesSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val ids = Vector(
    "X-Request-Id" -> "req-example-0001",
    "traceparent" -> "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
  )

  private var checked = 0

  private def check(name: String, producedJson: String): Unit = {
    checked += 1
    example(name, pretty(producedJson)).foreach(expected =>
      assertEquals(pretty(producedJson), expected, name)
    )
  }

  private def body(name: String): Array[Byte] =
    resource(s"/contract/$name").getBytes(StandardCharsets.UTF_8)

  private def normalizeLatency(v: ujson.Value): ujson.Value = {
    val c = ujson.read(ujson.write(v))
    c("stageLatencyMs").obj.keys.foreach(k => c("stageLatencyMs")(k) = 0)
    c("graphCalls").arr.foreach(g => g("elapsedMs") = 0)
    c("counters")("totalLatencyMs") = 0
    c
  }

  test("request examples are valid requests; the canonical digest ignores every header") {
    for (n <- Vector("query-request.json", "query-request-async.json")) {
      val json = QueryCommand.json(body(n)).fold(e => fail(e.message), identity)
      val cmd = QueryCommand.parse(json).fold(e => fail(e.message), identity)
      // the digest is a function of the normalized body and route only
      assertEquals(
        cmd.digest("query.v1"),
        QueryCommand.parse(ujson.read(ujson.write(json))).toOption.get.digest("query.v1")
      )
      assert(!cmd.canonical("query.v1").toLowerCase.contains("authorization"))
      assert(!cmd.canonical("query.v1").toLowerCase.contains("idempotency"))
    }
  }

  test(
    "examples: sync answer, async acknowledgement, job, evidence, explain, graph, errors, probes"
  ) {
    val clock = new ManualClock(Instant.parse("2026-11-15T12:00:00Z"))
    val s = running(clock = clock)
    try {
      // POST /v1/query, synchronous
      val sync = s.send(
        "POST",
        "/v1/query",
        body = Some(body("query-request.json")),
        headers = ids :+ ("Idempotency-Key" -> "example-key-1")
      )
      assertEquals(sync.status, 200, sync.body)
      check("query-response-sync.json", sync.body)
      val answer = Contracts.read[AnswerResponse](sync.body).toOption.get

      // POST /v1/query, asynchronous, then the job
      val async =
        s.send("POST", "/v1/query", body = Some(body("query-request-async.json")), headers = ids)
      assertEquals(async.status, 202, async.body)
      check("query-response-async.json", async.body)
      val jobId = async.json("jobId").str
      assertEquals(s.awaitJob(jobId)("state").str, "SUCCEEDED")
      check("job-response.json", s.get(s"/v1/jobs/$jobId").body)

      // GET /v1/evidence/{evidenceId}
      val evidenceId = answer.claims.flatMap(_.evidenceIds).head
      val ev = s.get(s"/v1/evidence/${Paths.encode(evidenceId)}")
      assertEquals(ev.status, 200)
      check("evidence-response.json", ev.body)

      // GET /v1/explain/{queryId}
      val ex = s.get(s"/v1/explain/${answer.queryId}")
      assertEquals(ex.status, 200)
      check("explain-response.json", ujson.write(normalizeLatency(ex.json)))

      // graph
      check("node-response.json", s.get(s"/v1/graph/nodes/${Paths.encode(Bryant)}").body)
      val nb = s.get(s"/v1/graph/nodes/${Paths.encode(Bryant)}/neighbors?window=1996-2009&limit=2")
      assertEquals(nb.status, 200)
      check("neighbors-response.json", nb.body)

      // errors
      val malformed =
        s.send("POST", "/v1/query", body = Some("{\"question\": ".getBytes), headers = ids)
      check("error-response-malformed-json.json", malformed.body)
      val unauth = s.send(
        "POST",
        "/v1/query",
        token = None,
        body = Some(body("query-request.json")),
        headers = ids
      )
      check("error-response-unauthenticated.json", unauth.body)
      val unsupported = s.send(
        "POST",
        "/v1/query",
        body = Some(
          """{"question":"Which venues did Randal E. Bryant publish in?","constraints":{"venues":["DAC"]}}""".getBytes
        ),
        headers = ids
      )
      check("error-response-unsupported-constraint.json", unsupported.body)
      check(
        "error-response-not-found.json",
        s.get("/v1/evidence/ev-graph-path-00000000000000000000000000000000", headers = ids).body
      )

      // probes
      check("health-response.json", s.get("/healthz", token = None).body)
      check("readiness-response.json", s.get("/readyz", token = None).body)
    } finally s.close()
    assertEquals(checked, 13)
    ExampleMode.verdict(exampleMode, checked).left.foreach(why => fail(why))
  }

  test("write mode can never pass: a run with SERVICES_WRITE_EXAMPLES=1 fails by design") {
    assertEquals(ExampleMode.of(Map("SERVICES_WRITE_EXAMPLES" -> "1")), ExampleMode.Write)
    assertEquals(ExampleMode.of(Map("SERVICES_WRITE_EXAMPLES" -> "0")), ExampleMode.Compare)
    assertEquals(ExampleMode.of(Map.empty), ExampleMode.Compare)
    assert(ExampleMode.verdict(ExampleMode.Write, 13).isLeft)
    assertEquals(ExampleMode.verdict(ExampleMode.Compare, 13), Right(13))
  }
}
