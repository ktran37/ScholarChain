package org.scholarchain.services

import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import munit.FunSuite

import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.runtime.{RagLimits, RagSettings}
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.services.auth.{Principal, Scope}
import org.scholarchain.services.ports.FixtureGraph
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables}

/** P10-repair-01: every job reaches a terminal state (finding 2), replay semantics of failed jobs
  * and the ambiguous key write (finding 4), cleanup never touches another request's job (finding
  * 7), the admission latch (finding 8), and graceful shutdown (finding 12).
  */
class JobLifecycleSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val JobTable = "scholarchain-local-query-job"
  private val KeyTable = "scholarchain-local-idempotency-key"

  private def jobs(s: Running): Vector[QueryJobRecord] =
    s.rt.store
      .items(JobTable)
      .map(i => QueryJobRecord.fromItem(i).fold(e => fail(e.message), identity))

  private def status(i: Item): Option[String] = i.string(Tables.Status)

  private def faulty(
      adjust: ServiceSettings => ServiceSettings = identity,
      wrapGraph: GraphQuery => GraphQuery = identity
  ): (Running, FaultyStore) = {
    val st = new AtomicReference[FaultyStore]()
    val s = running(
      adjust =
        adjust.andThen(_.copy(breakerFailures = 1000, reconcileBaseMs = 50, reconcileMaxMs = 200)),
      wrapStore = x => { val f = new FaultyStore(x); st.set(f); f },
      wrapGraph = wrapGraph
    )
    (s, st.get)
  }

  test(
    "finding 2: a refused terminal write is reconciled; the sync caller gets a typed 5xx; a same-key retry replays the answer"
  ) {
    val (s, st) = faulty()
    try {
      val checks = new AtomicInteger(0)
      st.failPut =
        (t, i) => t == JobTable && status(i).contains("SUCCEEDED") && checks.getAndIncrement() < 2
      val key = Vector("Idempotency-Key" -> "reconcile-1")
      val r = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), headers = key)
      assertErrorShape(r, 502, "DOWNSTREAM_FAILURE")
      assertEquals(
        r.json("retryable").bool,
        true,
        "the reconciled job is replayed by a same-key retry"
      )
      // the outcome is not recorded yet: the message says the SAME key returns it (not "new key")
      assert(r.json("message").str.endsWith(QueryService.OutcomePendingSuffix), r.body)
      assert(waitFor(10000)(jobs(s).exists(_.state == JobState.SUCCEEDED)), jobs(s).toString)
      assertEquals(st.refusedPuts.get, 2)
      val replay = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), headers = key)
      assertEquals(replay.status, 200, replay.body)
      assertEquals(replay.header("idempotency-replayed"), Some("true"))
      // the reconciled answer's evidence is indexed like any other
      val a = org.scholarchain.core.Contracts
        .read[org.scholarchain.core.AnswerResponse](replay.body)
        .toOption
        .get
      val id = a.claims.flatMap(_.evidenceIds).head
      assertEquals(s.get(s"/v1/evidence/${http.Paths.encode(id)}").status, 200)
      assertEquals(s.rt.services.queries.activeJobs, 0)
    } finally s.close()
  }

  test(
    "finding 2: the watchdog decides from the stored record; sync and async jobs whose result write keeps failing end TIMED_OUT"
  ) {
    val (s, st) = faulty(_.copy(syncDeadlineMs = 3000, asyncDeadlineMs = 3000))
    try {
      st.failPut = (t, i) => t == JobTable && status(i).contains("SUCCEEDED")
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202, ack.body)
      val sync = s.query(BryantMetrics)
      assertErrorShape(sync, 502, "DOWNSTREAM_FAILURE")
      // both workflows are done (their slots are done), their jobs still RUNNING
      assert(jobs(s).forall(!_.state.terminal), jobs(s).toString)
      assert(
        waitFor(10000)(jobs(s).size == 2 && jobs(s).forall(_.state == JobState.TIMED_OUT)),
        jobs(s).toString
      )
      assert(jobs(s).forall(_.error.map(_.code).contains("WORKFLOW_TIMEOUT")))
      assert(waitFor(5000)(s.rt.services.queries.reconcilingJobs == 0))
    } finally s.close()
  }

  test("finding 2: a refused job start fails the job with the store's typed error (never QUEUED)") {
    val (s, st) = faulty()
    try {
      st.failPut = (t, i) => t == JobTable && status(i).contains("RUNNING")
      val ack = s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous"))
      assertEquals(ack.status, 202)
      assert(waitFor(10000)(jobs(s).forall(_.state == JobState.FAILED)), jobs(s).toString)
      assertEquals(jobs(s).head.error.map(_.code), Some("DOWNSTREAM_FAILURE"))
      assertEquals(jobs(s).head.startedAt, None, "the workflow was not run")
    } finally s.close()
  }

  test(
    "finding 4: a same-key replay of a failed query is not retryable, has no Retry-After and asks for a new key"
  ) {
    val g = new AtomicReference[FaultyGraph]()
    val s = running(
      adjust = _.copy(breakerFailures = 1000),
      wrapGraph = x => { val f = new FaultyGraph(x); f.failing = true; g.set(f); f }
    )
    try {
      val body = ujson.Obj("question" -> BryantMetrics)
      val key = Vector("Idempotency-Key" -> "failed-once")
      val first = s.post("/v1/query", body, headers = key)
      assertErrorShape(first, 502, "DOWNSTREAM_FAILURE")
      assertEquals(first.json("retryable").bool, true)
      assertEquals(first.header("retry-after"), Some("2"))
      // human decision (finding 4): the first failure already says a retry needs a new key
      assert(first.json("message").str.endsWith(QueryService.KeyUsedUpSuffix), first.body)
      g.get.failing = false
      val again = s.post("/v1/query", body, headers = key)
      assertErrorShape(again, 502, "DOWNSTREAM_FAILURE")
      assertEquals(again.json("retryable").bool, false, again.body)
      assertEquals(again.header("retry-after"), None)
      assertEquals(again.header("idempotency-replayed"), Some("true"))
      assertEquals(again.json("message").str, QueryService.ReplayedFailureMessage)
      assertEquals(jobs(s).size, 1, "a replay never runs the workflow again")
      // a new key runs the query again
      val fresh = s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "failed-once-2"))
      assertEquals(fresh.status, 200, fresh.body)
    } finally s.close()
  }

  test("finding 4: an ambiguous key write is read again before anything is cancelled") {
    val (s, st) = faulty()
    try {
      val once = new AtomicBoolean(false)
      st.ambiguousPut = (t, _) => t == KeyTable && once.compareAndSet(false, true)
      val key = Vector("Idempotency-Key" -> "ambiguous-1")
      val body = ujson.Obj("question" -> BryantMetrics)
      val r = s.post("/v1/query", body, headers = key)
      assertEquals(r.status, 200, r.body)
      assert(once.get, "the key write was ambiguous")
      assertEquals(jobs(s).map(_.state), Vector(JobState.SUCCEEDED))
      val replay = s.post("/v1/query", body, headers = key)
      assertEquals(replay.status, 200, replay.body)
      assertEquals(replay.body, r.body)
    } finally s.close()
  }

  test("finding 4: a replayed cancelled job is not retryable and asks for a new key") {
    val job = QueryJobRecord
      .create(
        "job-1794758291951abcd",
        "qry-1794758291951abcd",
        "s1",
        "alice",
        "query.v1",
        org.scholarchain.core.Hashing.textHash("x"),
        java.time.Instant.parse("2026-11-15T12:00:00Z"),
        3600
      )
      .toOption
      .get
      .record
    val cancelled = QueryJobRecord
      .transition(job, JobState.CANCELLED, job.createdAt)
      .toOption
      .get
      .record
    val e = QueryService.replayedFailure(cancelled)
    assertEquals(
      (e.code, e.retryable, e.retryAfterSeconds),
      (http.ErrorCode.JOB_CANCELLED, false, None)
    )
    assertEquals(e.message, QueryService.ReplayedCancelMessage)
  }

  test("finding 7: a job ID already taken by another request's job is never cancelled") {
    val base = new AtomicReference[KeyValueStore]()
    val st = new AtomicReference[FaultyStore]()
    val s = running(wrapStore = x => {
      base.set(x); val f = new FaultyStore(x); st.set(f); f
    })
    try {
      val once = new AtomicBoolean(false)
      st.get.beforePut = (t, i) =>
        if (
          t == JobTable && i.long(Tables.Version).contains(1L) && once.compareAndSet(false, true)
        ) {
          // another replica created the same job ID first
          val rec = QueryJobRecord.fromItem(i).toOption.get.copy(principal = "replica-b")
          base.get.put(t, QueryJobRecord.toItem(rec).toOption.get, PutCondition.IfAbsent)
          ()
        }
      val r = s.query(BryantMetrics)
      assertErrorShape(r, 500, "INTERNAL_ERROR")
      val stored = jobs(s)
      assertEquals(stored.map(j => (j.principal, j.state)), Vector(("replica-b", JobState.QUEUED)))
    } finally s.close()
  }

  test("finding 8: a failure between admission and the decision never leaves a worker blocked") {
    val names = org.scholarchain.storage.api.schema.TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get
    val throwing = new KeyValueStore {
      def put(t: String, i: Item, c: PutCondition) = throw new IllegalStateException("store bug")
      def get(t: String, k: ItemKey) = Right(None)
      def batchGet(t: String, k: Vector[ItemKey]) =
        Right(BatchGetResult(Vector.empty, Vector.empty))
      def batchPut(t: String, i: Vector[Item]) = Right(BatchPutResult(Vector.empty))
      def query(
          t: String,
          p: (String, AttributeValue),
          s: Option[String],
          l: Int,
          a: Option[ItemKey]
      ) =
        Right(QueryPage(Vector.empty, None))
    }
    assert(names.of(Tables.QueryJob).isRight)
    val rag = RagSettings.from(config, RagLimits()).fold(e => fail(e), identity)
    val st = settings
    val runtime = new QueryRuntime(
      new FixtureGraph(Vector.empty, Vector.empty),
      throwing,
      new LocalLanguageModel,
      () => None,
      rag,
      st,
      ServiceClock.system
    )
    val runner = new WorkflowRunner(1, 1)
    try {
      val qs = new QueryService(
        runtime,
        new JobStore(throwing, JobTable, KeyTable, ServiceClock.system, 3600, 600),
        runner,
        new EvidenceIndex(10)
      )
      val cmd = QueryCommand
        .parse(ujson.read(s"""{"question":"$BryantMetrics","mode":"asynchronous"}"""))
        .toOption
        .get
      intercept[IllegalStateException](
        qs.submit(cmd, Principal("alice", Scope.All), "query.v1", None)
      )
      assert(waitFor(5000)(runner.inFlight == 0), s"inFlight ${runner.inFlight}")
      assert(runner.trySubmit(() => ()).isDefined, "the permit came back")
    } finally runner.shutdown()
  }

  test(
    "finding 12: graceful shutdown answers the in-flight request and moves queued and running jobs to FAILED"
  ) {
    val gate = new CountDownLatch(1)
    val blocking = (x: GraphQuery) =>
      new GraphQuery {
        def run(q: ParameterizedQuery) = { gate.await(30, TimeUnit.SECONDS); x.run(q) }
      }
    val s = running(
      adjust = _.copy(
        workers = 1,
        queueCapacity = 2,
        syncDeadlineMs = 20000,
        asyncDeadlineMs = 20000,
        shutdownDrainMs = 300
      ),
      wrapGraph = blocking
    )
    val ex = Executors.newSingleThreadExecutor()
    try {
      assertEquals(s.query(BryantMetrics, "mode" -> ujson.Str("asynchronous")).status, 202)
      assertEquals(s.query(BryantCoauthors, "mode" -> ujson.Str("asynchronous")).status, 202)
      val sync = ex.submit(new Callable[Resp] { def call() = s.query(BryantMetrics) })
      assert(waitFor(10000)(jobs(s).size == 3), jobs(s).toString)
      val t0 = System.nanoTime()
      s.rt.stop()
      val stopMs = (System.nanoTime() - t0) / 1000000L
      assert(stopMs < 5000, s"stop took $stopMs ms")
      val r = sync.get(10, TimeUnit.SECONDS)
      assertErrorShape(r, 503, "NOT_READY")
      val js = jobs(s)
      assert(js.forall(_.state == JobState.FAILED), js.toString)
      assert(js.forall(_.error.map(_.code).contains("NOT_READY")), js.toString)
    } finally { gate.countDown(); ex.shutdownNow(); s.close() }
  }
}
