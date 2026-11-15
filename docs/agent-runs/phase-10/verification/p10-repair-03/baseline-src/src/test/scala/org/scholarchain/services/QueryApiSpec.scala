package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.time.{Duration, Instant}
import java.util.concurrent.{Callable, Executors, TimeUnit}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord}

/** `POST /v1/query`: the synchronous and asynchronous paths, boundary validation, unsupported
  * constraints and idempotency, over real HTTP on an ephemeral localhost port.
  */
class QueryApiSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private def answer(r: Resp): AnswerResponse =
    Contracts.read[AnswerResponse](r.body).fold(vs => fail(s"not an AnswerResponse: $vs"), identity)

  test(
    "successful synchronous query: 200, an evidence-backed AnswerResponse, request and trace IDs"
  ) {
    val s = running()
    try {
      val r = s.query(BryantMetrics)
      assertEquals(r.status, 200, r.body)
      val a = answer(r)
      assert(IdFormat.isQueryId(a.queryId))
      assertEquals(a.mode, "synchronous")
      assert(!a.answer.summary.startsWith("ABSTAINED"), a.answer.summary)
      assertEquals(a.answer.researchers.map(_.researcherId), Vector(Bryant))
      val verified = a.claims.filter(_.verificationStatus == VerificationStatus.VERIFIED)
      assert(verified.nonEmpty && verified.forall(_.evidenceIds.nonEmpty), a.claims.toString)
      assertEquals(a.links.evidence, s"/v1/queries/${a.queryId}/evidence")
      assertEquals(a.links.explain, s"/v1/explain/${a.queryId}")
      assert(r.header("x-request-id").exists(_.startsWith("req-")))
      assert(r.header("x-trace-id").exists(_.matches("^trace-[0-9a-f]{32}$")))
      assertEquals(r.header("cache-control"), Some("no-store"))
      // the job record of the query is SUCCEEDED and holds exactly the answer returned
      val job = s.get(s"/v1/jobs/job-${a.queryId.drop(4)}").json
      assertEquals(job("state").str, "SUCCEEDED")
      assertEquals(s.get(s"/v1/jobs/job-${a.queryId.drop(4)}/result").body, r.body)
    } finally s.close()
  }

  test("a client request ID and a W3C traceparent are carried into the response") {
    val s = running()
    try {
      val r = s.post(
        "/v1/query",
        ujson.Obj("question" -> BryantMetrics),
        headers = Vector(
          "X-Request-Id" -> "client-req-42",
          "traceparent" -> "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        )
      )
      assertEquals(r.status, 200)
      assertEquals(r.header("x-request-id"), Some("client-req-42"))
      assertEquals(r.header("x-trace-id"), Some("trace-4bf92f3577b34da6a3ce929d0e0e4736"))
    } finally s.close()
  }

  test("asynchronous query: 202 job reference, job states and timestamps, then the result") {
    val s = running()
    try {
      val r = s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous"))
      assertEquals(r.status, 202, r.body)
      val ack = r.json
      assertEquals(ack.obj.keySet.toSet, Set("queryId", "mode", "jobId", "status", "statusUrl"))
      assertEquals(ack("mode").str, "asynchronous")
      assertEquals(ack("status").str, "QUEUED")
      val jobId = ack("jobId").str
      assertEquals(ack("statusUrl").str, s"/v1/jobs/$jobId")
      assertEquals(r.header("location"), Some(s"/v1/jobs/$jobId"))
      val job = s.awaitJob(jobId)
      assertEquals(job("state").str, "SUCCEEDED", job.toString)
      assertEquals(job("queryId").str, ack("queryId").str)
      assertEquals(job("stage").str, "RESULT_STORE")
      assertEquals(job("resultUrl").str, s"/v1/jobs/$jobId/result")
      assertEquals(job("error"), ujson.Null)
      val created = Instant.parse(job("createdAt").str)
      val started = Instant.parse(job("startedAt").str)
      val finished = Instant.parse(job("finishedAt").str)
      assert(!started.isBefore(created) && !finished.isBefore(started))
      assertEquals(job("updatedAt").str, job("finishedAt").str)
      val result = s.get(s"/v1/jobs/$jobId/result")
      assertEquals(result.status, 200)
      val a = answer(result)
      assertEquals(a.queryId, ack("queryId").str)
      assert(a.claims.exists(_.evidenceIds.nonEmpty))
    } finally s.close()
  }

  test("asynchronous job not finished: the result is 409 JOB_NOT_FINISHED, the job RUNNING") {
    val slow = new java.util.concurrent.atomic.AtomicReference[FaultyGraph]()
    val s = running(wrapGraph = g => {
      val f = new FaultyGraph(g); f.delayMs = 400; slow.set(f); f
    })
    try {
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous")).json
      val jobId = ack("jobId").str
      Thread.sleep(100)
      val st = s.get(s"/v1/jobs/$jobId").json
      assert(Set("QUEUED", "RUNNING").contains(st("state").str), st.toString)
      assertErrorShape(s.get(s"/v1/jobs/$jobId/result"), 409, "JOB_NOT_FINISHED")
      slow.get.delayMs = 0
      assertEquals(s.awaitJob(jobId)("state").str, "SUCCEEDED")
    } finally s.close()
  }

  test("invalid JSON: 400 MALFORMED_JSON with a trace ID and no parser text") {
    val s = running()
    try {
      for (body <- Vector("{\"question\": ", "not json", "[1,2]", "\"text\"", "")) {
        val r = s.send("POST", "/v1/query", body = Some(body.getBytes(StandardCharsets.UTF_8)))
        assertErrorShape(r, 400, "MALFORMED_JSON")
      }
      val bad = s.send("POST", "/v1/query", body = Some(Array[Byte](0x7b, 0xff.toByte, 0x7d)))
      assertErrorShape(bad, 400, "MALFORMED_JSON")
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 0)
    } finally s.close()
  }

  test("invalid fields: unknown keys, nulls, wrong types, blank question are 400 INVALID_FIELD") {
    val s = running()
    try {
      val cases = Vector(
        ujson.Obj("question" -> BryantMetrics, "extra" -> 1),
        ujson.Obj("question" -> ujson.Null),
        ujson.Obj("question" -> "   "),
        ujson.Obj("question" -> 42),
        ujson.Obj("question" -> BryantMetrics, "constraints" -> ujson.Obj("topics" -> ujson.Null)),
        ujson.Obj(
          "question" -> BryantMetrics,
          "constraints" -> ujson.Obj("topics" -> ujson.Arr(ujson.Null))
        ),
        ujson.Obj(
          "question" -> BryantMetrics,
          "constraints" -> ujson.Obj("yearFrom" -> 2010, "yearTo" -> 2000)
        ),
        ujson
          .Obj("question" -> BryantMetrics, "analysis" -> ujson.Obj("rankingMetric" -> "LOUDEST")),
        ujson.Obj("question" -> BryantMetrics, "retrieval" -> ujson.Obj("graphLimit" -> 10)),
        ujson.Obj("question" -> BryantMetrics, "output" -> ujson.Obj("includeEvidence" -> "yes")),
        ujson.Obj("question" -> BryantMetrics, "mode" -> "eventually"),
        ujson.Obj("question" -> BryantMetrics, "sessionId" -> "has space"),
        ujson.Obj("question" -> ("x" * 2001))
      )
      cases.foreach(c => assertErrorShape(s.post("/v1/query", c), 400, "INVALID_FIELD"))
      val ct =
        s.send("POST", "/v1/query", body = Some("{}".getBytes), contentType = Some("text/plain"))
      assertErrorShape(ct, 415, "UNSUPPORTED_MEDIA_TYPE")
      val big = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics, "pad" -> ("y" * 70000)))
      assertErrorShape(big, 413, "PAYLOAD_TOO_LARGE")
    } finally s.close()
  }

  test("unsupported query constraint: valid JSON the deployment cannot answer is 422") {
    val s = running()
    try {
      val venue = s.post(
        "/v1/query",
        ujson.Obj(
          "question" -> BryantMetrics,
          "constraints" -> ujson.Obj("venues" -> ujson.Arr("ICSE"))
        )
      )
      assertErrorShape(venue, 422, "UNSUPPORTED_CONSTRAINT")
      val years = s.post(
        "/v1/query",
        ujson.Obj(
          "question" -> BryantMetrics,
          "constraints" -> ujson.Obj("yearFrom" -> 1900, "yearTo" -> 1950)
        )
      )
      assertErrorShape(years, 422, "UNSUPPORTED_CONSTRAINT")
      val depth = s.post(
        "/v1/query",
        ujson.Obj(
          "question" -> BryantMetrics,
          "retrieval" -> ujson.Obj("graphLimit" -> 100, "vectorLimit" -> 30, "maxPathDepth" -> 9)
        )
      )
      assertErrorShape(depth, 422, "UNSUPPORTED_RETRIEVAL_PLAN")
      val topK = s.post(
        "/v1/query",
        ujson.Obj(
          "question" -> BryantMetrics,
          "retrieval" -> ujson.Obj("graphLimit" -> 100, "vectorLimit" -> 20000, "maxPathDepth" -> 3)
        )
      )
      assertErrorShape(topK, 422, "UNSUPPORTED_RETRIEVAL_PLAN")
      // nothing was written for a refused request
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 0)
    } finally s.close()
  }

  test(
    "idempotent repeated request: same key and body replays the first answer, workflow runs once"
  ) {
    val model = new CountingModel
    val s = running(model = model)
    try {
      val key = Vector("Idempotency-Key" -> "client-key-001")
      val body = ujson.Obj("question" -> BryantMetrics)
      val first = s.post("/v1/query", body, headers = key)
      assertEquals(first.status, 200, first.body)
      assertEquals(first.header("idempotency-replayed"), None)
      val calls = model.calls.get
      assert(calls > 0)
      val second = s.post("/v1/query", body, headers = key :+ ("X-Request-Id" -> "another-request"))
      assertEquals(second.status, 200, second.body)
      assertEquals(second.header("idempotency-replayed"), Some("true"))
      assertEquals(second.body, first.body)
      assertEquals(model.calls.get, calls, "a replay never starts a second workflow")
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 1)
      assertEquals(s.rt.store.size("scholarchain-local-idempotency-key"), 1)
      // the same key from another caller is another scope: a new query
      val bob = s.post("/v1/query", body, token = Some(BobToken), headers = key)
      assertEquals(bob.status, 200)
      assertNotEquals(bob.json("queryId").str, first.json("queryId").str)
      // the same key with a different body is a conflict, and nothing new is written
      val other = s.post("/v1/query", ujson.Obj("question" -> BryantCoauthors), headers = key)
      assertErrorShape(other, 409, "IDEMPOTENCY_CONFLICT")
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 2)
      // a malformed key is refused
      assertErrorShape(
        s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "has space")),
        400,
        "INVALID_IDEMPOTENCY_KEY"
      )
    } finally s.close()
  }

  test(
    "idempotent asynchronous request: the replay returns the same job; concurrent duplicates make one job"
  ) {
    val model = new CountingModel
    val s = running(model = model)
    try {
      val key = Vector("Idempotency-Key" -> "async-key-1")
      val body = ujson.Obj("question" -> BryantMetrics, "mode" -> "asynchronous")
      val pool = Executors.newFixedThreadPool(4)
      val rs =
        try
          (1 to 4)
            .map(_ =>
              pool.submit(new Callable[Resp] {
                def call() = s.post("/v1/query", body, headers = key)
              })
            )
            .map(_.get(60, TimeUnit.SECONDS))
        finally pool.shutdown()
      assert(rs.forall(_.status == 202), rs.map(_.body).toString)
      val jobIds = rs.map(_.json("jobId").str).distinct
      assertEquals(jobIds.size, 1, rs.map(_.body).toString)
      assertEquals(s.awaitJob(jobIds.head)("state").str, "SUCCEEDED")
      val replay = s.post("/v1/query", body, headers = key)
      assertEquals(replay.status, 202)
      assertEquals(replay.json("jobId").str, jobIds.head)
      assertEquals(replay.json("status").str, "SUCCEEDED")
      assertEquals(replay.header("idempotency-replayed"), Some("true"))
      // only one job ran the workflow; jobs that lost the race for the key were cancelled unstarted
      val jobs = s.rt.store
        .items("scholarchain-local-query-job")
        .map(i => QueryJobRecord.fromItem(i).fold(e => fail(e.message), identity))
      assertEquals(jobs.count(_.state == JobState.SUCCEEDED), 1, jobs.toString)
      assert(
        jobs
          .filter(_.state != JobState.SUCCEEDED)
          .forall(j => j.state == JobState.CANCELLED && j.startedAt.isEmpty),
        jobs.toString
      )
      assertEquals(s.rt.store.size("scholarchain-local-idempotency-key"), 1)
    } finally s.close()
  }

  test(
    "an expired idempotency key is 409 IDEMPOTENCY_KEY_EXPIRED only until the TTL sweep purges it (at most every 60 s); then the key is free"
  ) {
    val clock = new ManualClock(Instant.parse("2026-11-15T12:00:00Z"))
    val s =
      running(adjust = _.copy(idempotencyTtlSeconds = 60, jobTtlSeconds = 3600), clock = clock)
    try {
      val key = Vector("Idempotency-Key" -> "short-lived")
      val body = ujson.Obj("question" -> BryantMetrics)
      assertEquals(s.post("/v1/query", body, headers = key).status, 200)
      clock.advance(Duration.ofSeconds(61))
      // expired, not purged yet (the last sweep ran when the fixtures loaded, under 60 s of store
      // time before the first query's writes): 409, and the item is never rewritten
      assertErrorShape(s.post("/v1/query", body, headers = key), 409, "IDEMPOTENCY_KEY_EXPIRED")
      assertEquals(s.rt.store.size("scholarchain-local-idempotency-key"), 1)
      // the first write or readiness check 60 s or more after the last sweep purges it, as
      // DynamoDB TTL deletes eventually (human decision on review round 2 finding 6)
      assertEquals(s.get("/readyz", token = None).status, 200)
      assertEquals(s.rt.store.size("scholarchain-local-idempotency-key"), 0)
      val again = s.post("/v1/query", body, headers = key)
      assertEquals(again.status, 200, again.body)
      assertEquals(again.header("idempotency-replayed"), None, "a fresh run, not a replay")
      assertEquals(s.rt.store.size("scholarchain-local-idempotency-key"), 1)
      assertEquals(
        s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "fresh-key")).status,
        200
      )
    } finally s.close()
  }

  test("path-based versioning: unknown routes are 404, wrong methods 405 with Allow") {
    val s = running()
    try {
      assertErrorShape(s.get("/v2/query"), 404, "ROUTE_NOT_FOUND")
      assertErrorShape(s.get("/query"), 404, "ROUTE_NOT_FOUND")
      val m = s.get("/v1/query")
      assertErrorShape(m, 405, "METHOD_NOT_ALLOWED")
      assertEquals(m.header("allow"), Some("POST"))
    } finally s.close()
  }
}
