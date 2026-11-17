package org.scholarchain.adversarial.p11

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*

import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.storage.api.schema.QueryJobRecord

/** P11-REPAIR-08 (test-engineer), task 3a: review finding P11-R1-08 (service-engineer
  * P11-REPAIR-03) re-tested adversarially through the REAL HTTP stack: `ServiceComposition.build`
  * -> `HttpHost` on 127.0.0.1 -> `Router` -> `QueryService` -> `GuardedModel` -> rag's
  * `CollaborationWorkflow`, with the language-model port replaced by hostile fakes defined here.
  * The services module's own `P11Repair03Spec` checks the status codes and the response body of
  * each failure; this suite adds what it does not:
  *   - the provider text (a marker with an account-ID and role-ARN shape) is searched in EVERY
  *     place the service writes: response bodies and headers, `GET /v1/jobs/{id}`, its `/result`,
  *     `/metrics`, every item of the four service tables (job, idempotency key, audit, evidence
  *     bundle) and every log line; for Unavailable, Refused, Transient, a thrown exception, an
  *     invalid output that carries the marker, and a model ID that carries it;
  *   - hung, interrupt-ignoring models under CONCURRENT load: every request is a typed answer
  *     within its deadline, the model pool stays at `modelThreads`, the workers are released, and
  *     the service recovers;
  *   - Idempotency-Key replay of a 502 and of a 504 model failure.
  * Inputs: the services local fixtures (Phase 7 sample, `Svc.config`), the test tokens of `Svc`.
  * The marker is synthetic text, not a credential.
  */
class P11ModelHttpSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val Marker = "P11MODELzR8"
  private val ProviderText =
    s"AccessDeniedException $Marker arn:aws:iam::123456789012:role/p11-model request 9e1c"

  private val Tables = Vector(
    "scholarchain-local-query-job",
    "scholarchain-local-idempotency-key",
    "scholarchain-local-query-session",
    "scholarchain-local-evidence-bundle"
  )

  private val Forbidden = Vector(Marker, "123456789012", "arn:aws", "AccessDenied")

  /** A model with the configured ID whose every call returns `out()` (or throws). */
  final class HostileModel(out: () => Either[ModelError, ModelResponse], id: String = null)
      extends LanguageModel {
    val modelId: String = Option(id).getOrElse(LocalLanguageModel.ModelId)
    val calls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      calls.incrementAndGet(); out()
    }
  }

  /** Blocks every call until `release` and ignores interrupts (non-interruptible I/O); counts the
    * calls running at once.
    */
  final class StuckModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    @volatile var hang: Boolean = true
    val release = new CountDownLatch(1)
    val entered = new AtomicInteger(0)
    val running = new AtomicInteger(0)
    val peak = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      if (!hang) local.complete(r)
      else {
        entered.incrementAndGet()
        val now = running.incrementAndGet()
        peak.accumulateAndGet(now, math.max)
        try {
          var done = false
          while (!done)
            try { release.await(120, TimeUnit.SECONDS); done = true }
            catch { case _: InterruptedException => () }
          Left(ModelError.Unavailable(ProviderText))
        } finally running.decrementAndGet()
      }
  }

  /** Every place the running service wrote that may hold the provider text. */
  private def leaks(s: Svc.Running, rs: Vector[Svc.Resp]): Vector[String] = {
    val responses = rs.flatMap(r =>
      Vector(s"response ${r.status}" -> r.body, s"headers ${r.status}" -> r.headers.toString)
    )
    val jobIds = s.rt.store
      .items("scholarchain-local-query-job")
      .flatMap(i => QueryJobRecord.liveFromItem(Some(i), java.time.Instant.now()).toOption.flatten)
      .map(_.jobId)
      .distinct
    val jobs = jobIds.flatMap { id =>
      Vector(
        s"GET /v1/jobs/$id" -> s.get(s"/v1/jobs/$id").body,
        s"GET /v1/jobs/$id/result" -> s.get(s"/v1/jobs/$id/result").body
      )
    }
    val stored = Tables.flatMap(t => s.rt.store.items(t).map(i => s"store $t" -> i.toString))
    val logs = s.log.all.map("log" -> _)
    val metrics = Vector("metrics" -> s.get("/metrics").body)
    (responses ++ jobs ++ stored ++ logs ++ metrics).flatMap { (where, text) =>
      Forbidden.filter(text.contains).map(f => s"$where holds '$f'")
    }
  }

  // ---- provider text never leaves the model port ----------------------------------------------

  test(
    "P11-R08-3a-1: model Unavailable, Refused, Transient, a throw, a marked invalid output and a marked model ID: typed 502/503 answers, and the provider text is in no response, job, result, store item, metric or log line"
  ) {
    val cases: Vector[(String, () => HostileModel, Int, String)] = Vector(
      (
        "Unavailable",
        () => new HostileModel(() => Left(ModelError.Unavailable(ProviderText))),
        502,
        "MODEL_FAILURE"
      ),
      (
        "Refused",
        () => new HostileModel(() => Left(ModelError.Refused(ProviderText))),
        502,
        "MODEL_FAILURE"
      ),
      (
        "Transient",
        () => new HostileModel(() => Left(ModelError.Transient(ProviderText))),
        503,
        "MODEL_TRANSIENT_FAILURE"
      ),
      (
        "throws",
        () => new HostileModel(() => throw new IllegalStateException(ProviderText)),
        502,
        "MODEL_FAILURE"
      ),
      (
        "invalid output carrying the marker",
        () =>
          new HostileModel(() =>
            Right(
              ModelResponse(
                LocalLanguageModel.ModelId,
                s"""{"operations":[{"op":"$Marker","bogus$Marker":1}]} $ProviderText""",
                None
              )
            )
          ),
        502,
        "MODEL_FAILURE"
      ),
      (
        "a response naming a marked model ID",
        () => new HostileModel(() => Right(ModelResponse(s"model-$Marker", "{}", None))),
        502,
        "MODEL_FAILURE"
      )
    )
    val bad = cases.flatMap { (name, mk, status, code) =>
      val m = mk()
      val s = Svc.running(adjust = _.copy(breakerFailures = 1000), model = m)
      try {
        val sync = s.query(Svc.BryantMetrics)
        val keyed = s.post(
          "/v1/query",
          ujson.Obj("question" -> Svc.BryantCoauthors),
          headers = Vector("Idempotency-Key" -> s"p11-r08-3a-${name.filter(_.isLetter).take(20)}")
        )
        val ack = s.query(Svc.BryantMetrics, "mode" -> ujson.Str("asynchronous"))
        val job =
          if (ack.status == 202) Some(s.awaitJob(ack.json("jobId").str, timeoutMs = 30000))
          else None
        val shape = Vector(sync, keyed).flatMap { r =>
          if (r.status != status) Some(s"$name: ${r.status} != $status: ${r.body.take(200)}")
          else if (r.json("error").str != code) Some(s"$name: ${r.json("error").str} != $code")
          else None
        } ++ Option.when(ack.status != 202)(s"$name async: ${ack.status}") ++
          job.flatMap(j =>
            Option.when(j("state").str != "FAILED" || j("error")("code").str != code)(
              s"$name async job: $j"
            )
          )
        Vector(sync, keyed).foreach(r => Svc.assertErrorShape(r, r.status, r.json("error").str))
        assert(m.calls.get >= 1, s"$name: the model was never called")
        shape ++ leaks(s, Vector(sync, keyed, ack)).map(l => s"$name: $l")
      } finally s.close()
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  // ---- hung models under concurrent load ------------------------------------------------------

  private def modelThreads: Int =
    Thread.getAllStackTraces.keySet.asScala.count(t =>
      t.isAlive && t.getName.startsWith("services-model-")
    )

  test(
    "P11-R08-3a-2: 8 concurrent queries on interrupt-ignoring hung models (2 workers, modelThreads 2): every one is typed (504/503/429) within its deadline, never 200 or 500, the model pool never exceeds 2 threads; released, the workers drain and the next query is 200"
  ) {
    val m = new StuckModel
    // services-model threads of earlier service instances in this JVM (idle, ending after 30 s)
    // are counted in the baseline; they never grow, so the peak minus the baseline bounds this
    // instance's pool
    val baseline = modelThreads
    val s = Svc.running(
      adjust = _.copy(
        syncDeadlineMs = 1500,
        asyncDeadlineMs = 1500,
        workers = 2,
        queueCapacity = 2,
        modelThreads = 2,
        breakerFailures = 1000
      ),
      model = m
    )
    val pool = Executors.newFixedThreadPool(8)
    val peakThreads = new AtomicInteger(0)
    @volatile var sampling = true
    val sampler = new Thread(() =>
      while (sampling) {
        peakThreads.accumulateAndGet(modelThreads, math.max); Thread.sleep(5)
      }
    )
    sampler.setDaemon(true)
    sampler.start()
    try {
      val futures = (1 to 8).map { i =>
        pool.submit(() => {
          val t0 = System.nanoTime()
          val r = s.query(Svc.BryantMetrics)
          (r, (System.nanoTime() - t0) / 1000000L)
        })
      }
      val out = futures.map(_.get(60, TimeUnit.SECONDS)).toVector
      val allowed = Set(
        504 -> "MODEL_TIMEOUT",
        504 -> "WORKFLOW_TIMEOUT",
        503 -> "SERVER_BUSY",
        503 -> "MODEL_TRANSIENT_FAILURE",
        429 -> "QUEUE_FULL"
      )
      val bad = out.flatMap { (r, ms) =>
        val code = scala.util.Try(r.json("error").str).getOrElse("")
        Vector(
          Option
            .when(!allowed.contains(r.status -> code))(s"${r.status} $code ${r.body.take(200)}"),
          Option.when(ms > 4500)(s"answered after $ms ms (deadline 1500 ms)")
        ).flatten
      }
      println(
        s"P11 PROVENANCE 3a-2: statuses=${out.map((r, ms) =>
            s"${r.status}:${scala.util.Try(r.json("error").str).getOrElse("")}:${ms}ms"
          )} " +
          s"modelEntered=${m.entered.get} modelPeak=${m.peak.get} modelPoolThreadsPeak=${peakThreads.get} baseline=$baseline"
      )
      assert(bad.isEmpty, bad.mkString("\n"))
      out.foreach((r, _) => Svc.assertErrorShape(r, r.status, r.json("error").str))
      assert(m.peak.get <= 2, s"${m.peak.get} hung model calls at once with modelThreads = 2")
      assert(
        peakThreads.get - baseline <= 2,
        s"${peakThreads.get} services-model threads, $baseline before this service started"
      )
      // the hung calls keep their pool threads (they ignore the interrupt), but never a worker
      assert(
        Svc.waitFor(3000)(s.rt.runner.runningCount == 0 && s.rt.runner.inFlight == 0),
        s"workers still held: running=${s.rt.runner.runningCount} inFlight=${s.rt.runner.inFlight}"
      )
      // while both pool threads are stuck, a new query fails fast, typed, not after the deadline
      val t0 = System.nanoTime()
      val busy = s.query(Svc.BryantMetrics)
      val busyMs = (System.nanoTime() - t0) / 1000000L
      assert(Set(503, 504).contains(busy.status), busy.body.take(300))
      Svc.assertErrorShape(busy, busy.status, busy.json("error").str)
      assert(busyMs < 4500, s"$busyMs ms")
      // released: the stuck threads end and the service answers again
      m.hang = false
      m.release.countDown()
      assert(Svc.waitFor(5000)(m.running.get == 0), "the released model calls did not end")
      val ok = s.query(Svc.BryantMetrics)
      assertEquals(ok.status, 200, ok.body.take(300))
      assert(leaks(s, out.map(_._1) :+ busy :+ ok).isEmpty, leaks(s, Vector.empty).mkString("\n"))
    } finally {
      sampling = false
      m.release.countDown()
      pool.shutdownNow()
      s.close()
    }
  }

  test(
    "P11-R08-3a-3: an asynchronous query on a hung model is a terminal job by its deadline (never left RUNNING) with a typed error; the worker is released"
  ) {
    val m = new StuckModel
    val s = Svc.running(
      adjust = _.copy(
        syncDeadlineMs = 1000,
        asyncDeadlineMs = 1500,
        workers = 1,
        queueCapacity = 0,
        breakerFailures = 1000
      ),
      model = m
    )
    try {
      val ack = s.query(Svc.BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val t0 = System.nanoTime()
      val job = s.awaitJob(ack.json("jobId").str, timeoutMs = 10000)
      val ms = (System.nanoTime() - t0) / 1000000L
      assert(Set("FAILED", "TIMED_OUT").contains(job("state").str), job.toString)
      assert(
        Set("MODEL_TIMEOUT", "WORKFLOW_TIMEOUT").contains(job("error")("code").str),
        job.toString
      )
      assert(ms < 5000, s"terminal after $ms ms")
      assert(
        Svc.waitFor(3000)(s.rt.runner.runningCount == 0 && s.rt.runner.inFlight == 0),
        "the worker is still held"
      )
      m.hang = false
      m.release.countDown()
      assertEquals(s.query(Svc.BryantMetrics).status, 200)
      assert(leaks(s, Vector(ack)).isEmpty, leaks(s, Vector(ack)).mkString("\n"))
    } finally { m.release.countDown(); s.close() }
  }

  // ---- Idempotency-Key replay of model failures -----------------------------------------------

  test(
    "P11-R08-3a-4: a 502 (model Unavailable) and a 504 (hung model) under an Idempotency-Key replay as the same typed failure, not retryable with that key, without calling the model again; a new key runs again"
  ) {
    // 502: not retryable in the first place
    val un = new HostileModel(() => Left(ModelError.Unavailable(ProviderText)))
    val s1 = Svc.running(adjust = _.copy(breakerFailures = 1000), model = un)
    try {
      val h = Vector("Idempotency-Key" -> "p11-r08-3a4-unavail")
      val body = ujson.Obj("question" -> Svc.BryantMetrics)
      val first = s1.post("/v1/query", body, headers = h)
      Svc.assertErrorShape(first, 502, "MODEL_FAILURE")
      val calls = un.calls.get
      val replays = (1 to 3).map(_ => s1.post("/v1/query", body, headers = h))
      replays.foreach { r =>
        Svc.assertErrorShape(r, 502, "MODEL_FAILURE")
        assertEquals(r.json("retryable").bool, false, r.body)
        assertEquals(r.header("idempotency-replayed"), Some("true"), r.body)
      }
      assertEquals(un.calls.get, calls, "a replay called the model")
      assertEquals(s1.rt.store.size("scholarchain-local-query-job"), 1)
      assert(leaks(s1, first +: replays.toVector).isEmpty, leaks(s1, Vector.empty).mkString("\n"))
    } finally s1.close()
    // 504: retryable on the first answer, then used up for that key
    val hung = new StuckModel
    val s2 = Svc.running(
      adjust = _.copy(modelTimeoutMs = 300, workers = 1, queueCapacity = 0, breakerFailures = 1000),
      model = hung
    )
    try {
      val h = Vector("Idempotency-Key" -> "p11-r08-3a4-hung")
      val body = ujson.Obj("question" -> Svc.BryantMetrics)
      val first = s2.post("/v1/query", body, headers = h)
      Svc.assertErrorShape(first, 504, "MODEL_TIMEOUT")
      assertEquals(first.json("retryable").bool, true, first.body)
      assert(first.json("message").str.endsWith("retry with a new Idempotency-Key"), first.body)
      val entered = hung.entered.get
      val replay = s2.post("/v1/query", body, headers = h)
      Svc.assertErrorShape(replay, 504, "MODEL_TIMEOUT")
      assertEquals(replay.json("retryable").bool, false, replay.body)
      assertEquals(replay.header("retry-after"), None, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"), replay.body)
      assertEquals(hung.entered.get, entered, "a replay called the model")
      hung.hang = false
      hung.release.countDown()
      val fresh =
        s2.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "p11-r08-3a4-new"))
      assertEquals(fresh.status, 200, fresh.body.take(300))
      assert(leaks(s2, Vector(first, replay, fresh)).isEmpty)
    } finally { hung.release.countDown(); s2.close() }
  }
}
