package org.scholarchain.services

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.ServiceSettings
import org.scholarchain.services.ports.SemanticFixtures
import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.storage.api.*

/** Phase 11 repair 03 (P11-R1-08, P11-R1-09, P11-R1-10), through the real HTTP routes:
  *   - a model failure is a typed failure with a stable code and a retry hint when retryable, never
  *     a 200 abstention cached under the Idempotency-Key;
  *   - a model that hangs past the request deadline releases its worker by the deadline;
  *   - `/readyz` stays 200 (`DEGRADED`) when only the optional semantic breaker is open, and is 503
  *     when a required dependency (graph, key-value store) is refusing;
  *   - an out-of-range operations value is a startup violation, never silently clamped.
  */
class P11Repair03Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  /** Provider-like diagnostic text that must never reach a response or the job record. */
  private val ProviderText =
    "AccessDeniedException arn:aws:iam::123456789012:role/bedrock-runtime request 7f3c"

  /** A model with the configured ID that always fails with `err`, counting its calls. */
  final class FailingModel(err: () => ModelError) extends LanguageModel {
    val modelId: String = LocalLanguageModel.ModelId
    val calls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      calls.incrementAndGet(); Left(err())
    }
  }

  /** The local model, but the first `transientFirst` calls fail with a transient error. */
  final class FlakyModel(transientFirst: Int) extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val calls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      if (calls.incrementAndGet() <= transientFirst) Left(ModelError.Transient(ProviderText))
      else local.complete(r)
  }

  /** While `hang` is set, a call blocks and IGNORES interrupts until `release` (a model adapter
    * stuck in non-interruptible I/O); otherwise the local model answers.
    */
  final class HangingModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    @volatile var hang: Boolean = true
    val release = new CountDownLatch(1)
    val entered = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      if (!hang) local.complete(r)
      else {
        entered.incrementAndGet()
        var done = false
        while (!done)
          try { release.await(120, TimeUnit.SECONDS); done = true }
          catch { case _: InterruptedException => () }
        Left(ModelError.Transient("released"))
      }
  }

  /** An S3 Vectors index whose queries are throttled (the optional semantic dependency). */
  final class ThrottledIndex(inner: VectorIndex) extends VectorIndex {
    val calls = new AtomicInteger(0)
    def describe(i: String) = inner.describe(i)
    def putBatch(i: String, v: Vector[VectorRecord]) = inner.putBatch(i, v)
    def get(i: String, k: Vector[String]) = inner.get(i, k)
    def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) = {
      calls.incrementAndGet()
      Left(StorageError.Transient("s3vectors", "ThrottlingException: rate exceeded"))
    }
  }

  private def noProviderText(r: Resp): Unit = {
    assert(!r.body.contains("123456789012"), r.body)
    assert(!r.body.contains("AccessDenied"), r.body)
    assert(!r.body.contains("arn:aws"), r.body)
  }

  // ---- P11-R1-08 (a): typed model failures through POST /v1/query -----------------------------

  test("P11-R1-08: MODEL_UNAVAILABLE is 502 MODEL_FAILURE, not retryable, no Retry-After") {
    val m = new FailingModel(() => ModelError.Unavailable(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 502, "MODEL_FAILURE")
      assertEquals(r.json("retryable").bool, false, r.body)
      assertEquals(r.header("retry-after"), None, r.body)
      assert(r.json("message").str.contains("MODEL_UNAVAILABLE"), r.body)
      noProviderText(r)
      assertEquals(m.calls.get, 1, "an unavailable model is not retried")
    } finally s.close()
  }

  test("P11-R1-08: MODEL_REFUSED is 502 MODEL_FAILURE, not retryable, no Retry-After") {
    val m = new FailingModel(() => ModelError.Refused(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 502, "MODEL_FAILURE")
      assertEquals(r.json("retryable").bool, false, r.body)
      assertEquals(r.header("retry-after"), None, r.body)
      assert(r.json("message").str.contains("MODEL_REFUSED"), r.body)
      noProviderText(r)
    } finally s.close()
  }

  test(
    "P11-R1-08: MODEL_TRANSIENT is 503 MODEL_TRANSIENT_FAILURE, retryable with Retry-After 5"
  ) {
    val m = new FailingModel(() => ModelError.Transient(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 503, "MODEL_TRANSIENT_FAILURE")
      assertEquals(r.json("retryable").bool, true, r.body)
      assertEquals(r.header("retry-after"), Some("5"), r.body)
      assert(r.json("message").str.contains("MODEL_TRANSIENT"), r.body)
      noProviderText(r)
      assertEquals(m.calls.get, 3, "rag retries a transient model error within its attempt bound")
      // the service answers again as soon as the model does: nothing else is broken
      assertEquals(s.get("/readyz", token = None).status, 200)
    } finally s.close()
  }

  test(
    "P11-R1-08: an asynchronous query whose model fails is a FAILED job with the typed code"
  ) {
    val m = new FailingModel(() => ModelError.Transient(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val job = s.awaitJob(ack.json("jobId").str)
      assertEquals(job("state").str, "FAILED", job.toString)
      assertEquals(job("error")("code").str, "MODEL_TRANSIENT_FAILURE", job.toString)
      assert(!ujson.write(job).contains("123456789012"), job.toString)
      val res = s.get(s"/v1/jobs/${ack.json("jobId").str}/result")
      assertErrorShape(res, 503, "MODEL_TRANSIENT_FAILURE")
      assertEquals(res.json("retryable").bool, false, "the job's failure is final")
    } finally s.close()
  }

  // ---- P11-R1-08 (b): the Idempotency-Key never caches a model failure as a success -------------

  test(
    "P11-R1-08: a retryable model failure under an Idempotency-Key is not cached as a success; a same-key replay returns the failure, says 'new key' and never calls the model again"
  ) {
    val m = new FailingModel(() => ModelError.Transient(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val h = Vector("Idempotency-Key" -> "p11-r03-model-0001")
      val body = ujson.Obj("question" -> BryantMetrics)
      val first = s.post("/v1/query", body, headers = h)
      assertErrorShape(first, 503, "MODEL_TRANSIENT_FAILURE")
      assertEquals(first.json("retryable").bool, true, first.body)
      assertEquals(first.header("retry-after"), Some("5"), first.body)
      assert(
        first.json("message").str.endsWith("retry with a new Idempotency-Key"),
        first.body
      )
      val calls = m.calls.get
      val replay = s.post("/v1/query", body, headers = h)
      assertErrorShape(replay, 503, "MODEL_TRANSIENT_FAILURE")
      assertEquals(replay.json("retryable").bool, false, replay.body)
      assertEquals(replay.header("retry-after"), None, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assertEquals(m.calls.get, calls, "a replay runs no workflow")
      // a new key runs a new workflow
      val fresh = s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "p11-r03-0002"))
      assertErrorShape(fresh, 503, "MODEL_TRANSIENT_FAILURE")
      assert(m.calls.get > calls)
    } finally s.close()
  }

  test(
    "P11-R1-08: a transient model error that succeeds on retry is an answer; an evidence abstention is still 200"
  ) {
    val m = new FlakyModel(transientFirst = 1)
    val s = running(adjust = _.copy(breakerFailures = 1000), model = m)
    try {
      val r = s.query(BryantMetrics)
      assertEquals(r.status, 200, r.body)
      assert(!r.json("answer")("summary").str.startsWith("ABSTAINED"), r.body)
      val ab = s.query("Tell a joke")
      assertEquals(ab.status, 200, ab.body)
      assert(ab.json("answer")("summary").str.startsWith("ABSTAINED"), ab.body)
    } finally s.close()
  }

  test(
    "P11-R1-08 (c): repeated model failures open the model breaker: calls fail fast with 503 MODEL_TRANSIENT_FAILURE and never reach the model; /readyz stays 200 DEGRADED"
  ) {
    val m = new FailingModel(() => ModelError.Unavailable(ProviderText))
    val s = running(adjust = _.copy(breakerFailures = 2, breakerOpenMs = 60000), model = m)
    try {
      assertErrorShape(s.query(BryantMetrics), 502, "MODEL_FAILURE")
      assertErrorShape(s.query(BryantMetrics), 502, "MODEL_FAILURE")
      val calls = m.calls.get
      val open = s.query(BryantMetrics)
      assertErrorShape(open, 503, "MODEL_TRANSIENT_FAILURE")
      assertEquals(open.header("retry-after"), Some("5"), open.body)
      assertEquals(m.calls.get, calls, "an open model breaker never reaches the model")
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 200, ready.body)
      assertEquals(ready.json("status").str, "DEGRADED", ready.body)
      val model = ready.json("checks").arr.find(_("name").str == "breaker-model")
      assertEquals(model.map(_("ok").bool), Some(false), ready.body)
      assert(s.get("/metrics").body.contains("scholarchain_circuit_open{dependency=\"model\"} 1"))
      // the routes that need no model keep working
      assertEquals(s.get(s"/v1/graph/nodes/$Bryant").status, 200)
    } finally s.close()
  }

  // ---- P11-R1-08 (c): a hung model cannot hold a worker past the request deadline -------------

  test(
    "P11-R1-08 (c): a model that hangs and ignores interrupts: 504 within the deadline, the worker is released, the next query is served"
  ) {
    val m = new HangingModel
    val s = running(
      adjust = _.copy(
        syncDeadlineMs = 1500,
        asyncDeadlineMs = 1500,
        workers = 1,
        queueCapacity = 0,
        breakerFailures = 1000
      ),
      model = m
    )
    try {
      val t0 = System.nanoTime()
      val r = s.query(BryantMetrics)
      val ms = (System.nanoTime() - t0) / 1000000L
      assert(Set("WORKFLOW_TIMEOUT", "MODEL_TIMEOUT").contains(r.json("error").str), r.body)
      assertErrorShape(r, 504, r.json("error").str)
      assert(ms < 2500, s"answered after $ms ms")
      assertEquals(m.entered.get, 1, "the hung call is not retried")
      assert(
        waitFor(1500)(s.rt.runner.runningCount == 0 && s.rt.runner.inFlight == 0),
        s"the worker is still held: running=${s.rt.runner.runningCount}"
      )
      // the model recovers: the single worker serves the next query (before the fix: 429)
      m.hang = false
      val next = s.query(BryantMetrics)
      assertEquals(next.status, 200, next.body)
    } finally { m.release.countDown(); s.close() }
  }

  test(
    "P11-R1-08 (c): a model slower than modelTimeoutMs is 504 MODEL_TIMEOUT after about modelTimeoutMs, not retried, retryable"
  ) {
    val m = new HangingModel
    val s = running(
      adjust = _.copy(modelTimeoutMs = 400, workers = 1, queueCapacity = 0, breakerFailures = 1000),
      model = m
    )
    try {
      val t0 = System.nanoTime()
      val r = s.query(BryantMetrics)
      val ms = (System.nanoTime() - t0) / 1000000L
      assertErrorShape(r, 504, "MODEL_TIMEOUT")
      assertEquals(r.json("retryable").bool, true, r.body)
      assertEquals(r.header("retry-after"), Some("2"), r.body)
      assert(ms >= 400 && ms < 2500, s"answered after $ms ms")
      assertEquals(m.entered.get, 1, "a timed-out model call is not retried")
      assert(waitFor(1500)(s.rt.runner.inFlight == 0), "the worker is released")
      m.hang = false
      assertEquals(s.query(BryantMetrics).status, 200)
    } finally { m.release.countDown(); s.close() }
  }

  /** A model whose answer is not usable: another model ID, or output that never validates. */
  final class BadModel(id: String, output: String) extends LanguageModel {
    val modelId: String = id
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      Right(ModelResponse(LocalLanguageModel.ModelId, output, None))
  }

  test(
    "P11-R1-08: every non-retryable rag model failure code is 502 MODEL_FAILURE naming the code; the model breaker counts only real model failures"
  ) {
    val cases = Vector[(String, LanguageModel)](
      "MODEL_NOT_CONFIGURED" -> new BadModel("some-other-model", "{}"),
      "MODEL_INVALID_OUTPUT" -> new BadModel(
        LocalLanguageModel.ModelId,
        "not json " + ProviderText
      ),
      "MODEL_ID_MISMATCH" -> new LanguageModel {
        val modelId: String = LocalLanguageModel.ModelId
        def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
          Right(ModelResponse("another-model", "{}", None))
      }
    )
    cases.foreach { (code, model) =>
      val s = running(adjust = _.copy(breakerFailures = 1), model = model)
      try {
        val r = s.query(BryantMetrics)
        assertErrorShape(r, 502, "MODEL_FAILURE")
        assert(r.json("message").str.contains(s"($code)"), s"$code: ${r.body}")
        assertEquals(r.header("retry-after"), None, r.body)
        noProviderText(r)
        // the model answered (a bad answer is not an outage): the breaker stays closed
        val ready = s.get("/readyz", token = None)
        assertEquals(ready.json("status").str, "READY", s"$code: ${ready.body}")
      } finally s.close()
    }
  }

  test("P11-R1-08 (c) unit: GuardedModel refuses after the deadline and when the breaker is open") {
    import org.scholarchain.services.resilience.*
    val local = new LocalLanguageModel
    val b = new CircuitBreaker("model", 1, 60000)
    val pool = new TimedPool(2, "test-model")
    val req = org.scholarchain.rag.runtime.QueryPlanner.request(
      BryantMetrics,
      org.scholarchain.rag.runtime.RagSettings.from(config).toOption.get
    )
    val late = new DownstreamMonitor
    val past = new GuardedModel(local, b, 1000, pool, System.nanoTime() - 1, late)
    assert(past.complete(req).isLeft)
    assertEquals((late.timeouts.get, late.calls.get), (1, 0), "no call after the deadline")
    val failing = new FailingModel(() => ModelError.Unavailable(ProviderText))
    val m = new DownstreamMonitor
    val g = new GuardedModel(failing, b, 1000, pool, System.nanoTime() + 60000000000L, m)
    assert(g.complete(req).isLeft)
    assertEquals(b.state, BreakerState.OPEN)
    assert(g.complete(req).isLeft)
    assertEquals((m.refusedOpen.get, failing.calls.get), (1, 1), "an open breaker never calls")
    val nullId = new LanguageModel {
      def modelId: String = throw new IllegalStateException("boom")
      def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
        Left(ModelError.Unavailable("x"))
    }
    assertEquals(
      new GuardedModel(nullId, b, 1000, pool, System.nanoTime() + 1000000000L, m).modelId,
      null
    )
  }

  test("P11-R1-09 unit: the readiness verdict of required and optional checks") {
    import org.scholarchain.services.app.{Check, Readiness}
    assertEquals(Readiness.of(Vector(Check("a", true), Check("b", true, false))), Readiness.READY)
    assertEquals(
      Readiness.of(Vector(Check("a", true), Check("b", false, false))),
      Readiness.DEGRADED
    )
    assertEquals(
      Readiness.of(Vector(Check("a", false), Check("b", false, false))),
      Readiness.NOT_READY
    )
    assertEquals(Readiness.of(Vector(Check("a", false), Check("b", true, false))).status, 503)
    assertEquals(Readiness.DEGRADED.status, 200)
  }

  test("P11-R1-08 (c): modelTimeoutMs and modelThreads have startup ranges") {
    val base = settings
    assert(base.problems.isEmpty, base.problems.toString)
    assert(base.copy(modelTimeoutMs = 99).problems.exists(_.startsWith("modelTimeoutMs 100..")))
    assert(base.copy(modelThreads = base.workers - 1).problems.exists(_.startsWith("modelThreads")))
  }

  // ---- P11-R1-09: readiness with the optional semantic breaker open ---------------------------

  private def semanticThrottled(adjust: ServiceSettings => ServiceSettings) = {
    val log = new CapturingLog
    val idx = new java.util.concurrent.atomic.AtomicReference[ThrottledIndex]()
    val in = RuntimeInputs(
      config,
      adjust(settings),
      tokens,
      log = log,
      loadSemantic = (c, d) =>
        SemanticFixtures.load(c, d).map { sl =>
          val t = new ThrottledIndex(sl.ports.index); idx.set(t)
          sl.copy(ports = sl.ports.copy(index = t))
        }
    )
    (start(in, log), idx)
  }

  test(
    "P11-R1-09: only the semantic breaker open: /readyz is 200 DEGRADED, graph answers still work"
  ) {
    val (s, idx) = semanticThrottled(_.copy(breakerFailures = 3, breakerOpenMs = 60000))
    try {
      val r = s.query(BryantMetrics)
      assertEquals(r.status, 200, r.body)
      assert(idx.get.calls.get > 0, "the semantic index was queried")
      val ready = s.get("/readyz", token = None)
      val sem = ready.json("checks").arr.find(_("name").str == "breaker-semantic").get
      assertEquals(sem("ok").bool, false, s"the semantic breaker is open: ${ready.body}")
      assertEquals(ready.status, 200, ready.body)
      assertEquals(ready.json("status").str, "DEGRADED", ready.body)
      // every other check passes, and no trace IDs (it is not an error body)
      assert(
        ready.json("checks").arr.filter(_("name").str != "breaker-semantic").forall(_("ok").bool),
        ready.body
      )
      assert(!ready.json.obj.contains("traceId"), ready.body)
      assert(
        s.get("/metrics").body.contains("scholarchain_circuit_open{dependency=\"semantic\"} 1")
      )
      // graph answers keep working while the semantic breaker is open
      val again = s.query(BryantMetrics)
      assertEquals(again.status, 200, again.body)
      assert(!again.json("answer")("summary").str.startsWith("ABSTAINED"), again.body)
    } finally s.close()
  }

  test(
    "P11-R1-09: the graph breaker open (required) is 503 NOT_READY even with the semantic one open too"
  ) {
    val g = new java.util.concurrent.atomic.AtomicReference[FaultyGraph]()
    val log = new CapturingLog
    val in = RuntimeInputs(
      config,
      settings.copy(breakerFailures = 3, breakerOpenMs = 60000),
      tokens,
      log = log,
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; g.set(f); f }
    )
    val s = start(in, log)
    try {
      s.query(BryantMetrics)
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 503, ready.body)
      assertEquals(ready.json("status").str, "NOT_READY", ready.body)
      assert(
        ready.json("checks").arr.exists(c => c("name").str == "breaker-graph" && !c("ok").bool),
        ready.body
      )
      assert(ready.json.obj.contains("traceId"), ready.body)
    } finally s.close()
  }

  test("P11-R1-09: the key-value (job store) breaker open (required) is 503 NOT_READY") {
    val st = new java.util.concurrent.atomic.AtomicReference[FaultyStore]()
    val s = running(
      adjust = _.copy(breakerFailures = 2, breakerOpenMs = 60000),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f }
    )
    try {
      st.get.failing = true
      s.query(BryantMetrics); s.query(BryantMetrics)
      val ready = s.get("/readyz", token = None)
      assertEquals(ready.status, 503, ready.body)
      assert(
        ready
          .json("checks")
          .arr
          .exists(c => c("name").str == "breaker-key-value" && !c("ok").bool),
        ready.body
      )
    } finally s.close()
  }

  // ---- P11-R1-10: out-of-range operations values are refused, never clamped -------------------

  private val cases: Vector[(String, String, Int, Int, Int)] = Vector(
    // (key, range text, synchronousDeadlineMs, maxConcurrentLlmCalls, maxWorkflowRetries)
    ("operations.synchronousDeadlineMs", "100..120000", 1, 4, 2),
    ("operations.synchronousDeadlineMs", "100..120000", 99, 4, 2),
    ("operations.synchronousDeadlineMs", "100..120000", 120001, 4, 2),
    ("operations.maxConcurrentLlmCalls", "1..64", 15000, 65, 2),
    ("operations.maxConcurrentLlmCalls", "1..64", 15000, 100000, 2),
    ("operations.maxWorkflowRetries", "0..2", 15000, 4, 3),
    ("operations.maxWorkflowRetries", "0..2", 15000, 4, 1000)
  )

  test(
    "P11-R1-10: each out-of-range operations value is a startup violation naming the key and range, never the value"
  ) {
    cases.foreach { case (key, range, sync, calls, retries) =>
      val c = config.copy(operations =
        config.operations.copy(
          synchronousDeadlineMs = sync,
          maxConcurrentLlmCalls = calls,
          maxWorkflowRetries = retries
        )
      )
      val s = ServiceSettings.from(c)
      val named = s.problems.filter(_.contains(key))
      assert(named.nonEmpty, s"$key=$sync/$calls/$retries accepted: ${s.problems}")
      assert(named.forall(_.contains(range)), named.toString)
      val value = Map(
        "operations.synchronousDeadlineMs" -> sync,
        "operations.maxConcurrentLlmCalls" -> calls,
        "operations.maxWorkflowRetries" -> retries
      )(key).toString
      assert(named.forall(p => !p.split("[^0-9]+").contains(value)), s"value echoed: $named")
      // the effective value is the configured one (no silent clamping)
      assertEquals(
        (s.syncDeadlineMs, s.workers, s.readAttempts),
        (sync.toLong, calls, 1 + retries),
        key
      )
      // the composition refuses to start, with the key in its fixed reason
      val built =
        ServiceComposition.build(RuntimeInputs(c, s, tokens, log = new CapturingLog))
      assert(built.isLeft, s"$key: a runtime was built")
      assert(built.left.toOption.get.contains(key), built.toString)
    }
  }

  test("P11-R1-10: the boundary values are accepted unchanged") {
    // 100000, not 120000: a 120 s deadline is refused by the httpMaxResponseSeconds rule
    Vector((100, 1, 0), (100000, 64, 2), (15000, 4, 2)).foreach { case (sync, calls, retries) =>
      val c = config.copy(operations =
        config.operations.copy(
          synchronousDeadlineMs = sync,
          maxConcurrentLlmCalls = calls,
          maxWorkflowRetries = retries
        )
      )
      val s = ServiceSettings.from(c)
      assert(s.problems.isEmpty, s.problems.toString)
      assertEquals((s.syncDeadlineMs, s.workers, s.readAttempts), (sync.toLong, calls, 1 + retries))
    }
  }
}
