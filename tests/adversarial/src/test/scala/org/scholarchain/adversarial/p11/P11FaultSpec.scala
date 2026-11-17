package org.scholarchain.adversarial.p11

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.{RagSettings, RuntimeFixtures}
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{JobState, QueryJobRecord, Tables, VectorIndexes}
import org.scholarchain.storage.fake.InMemoryKeyValueStore
import org.scholarchain.storage.load.{TestKit as Sto, *}

/** P11-WO-02 (test-engineer), categories 15 to 18: Neptune timeout, DynamoDB conditional-write
  * conflict, S3 Vectors throttling or transient failure, and replayed workflows. There is no live
  * Neptune, DynamoDB or S3 Vectors adapter in this build, so each fault is injected through the
  * storageApi ports (`GraphBulkLoader`, `GraphQuery`, `KeyValueStore`, `VectorIndex`) by wrappers
  * in this file around the storage module's in-memory fakes, and the PRODUCTION callers are
  * observed: the storage `RunLoader` (with `ConditionalPut`, `Retry`, `VectorLoad`, `NeptuneLoad`),
  * rag's `CollaborationWorkflow` (`BoundedGraph`, `SemanticRetriever`) and the services
  * `QueryService` / `JobStore`. Input data: the vendored Phase 7 real sample run of the storage
  * tests (`modules/storage/src/test/resources/fixtures/p7-wo-02b/`, run-9e35908d...) and rag's
  * copy.
  */
class P11FaultSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  // ---- port wrappers ---------------------------------------------------------------------------

  /** Neptune bulk loader whose status call times out while `timeout` is set. */
  final class TimeoutBulkLoader(inner: GraphBulkLoader) extends GraphBulkLoader {
    @volatile var timeout = false
    var submits: Vector[GraphLoadRequest] = Vector.empty
    var statusCalls = 0
    def submit(r: GraphLoadRequest): Either[StorageError, String] = {
      submits :+= r; inner.submit(r)
    }
    def status(id: String): Either[StorageError, GraphLoadStatus] = {
      statusCalls += 1
      if (timeout)
        Left(StorageError.Transient("neptune-loader-status", "timeout: no answer within 30000 ms"))
      else inner.status(id)
    }
  }

  /** S3 Vectors index that throttles the chosen operations. */
  final class ThrottlingVectors(inner: VectorIndex) extends VectorIndex {
    @volatile var put = false
    @volatile var get = false
    @volatile var query = false
    val calls = new AtomicInteger(0)
    private def throttled = Left(
      StorageError.Transient("s3vectors", "ThrottlingException: rate exceeded")
    )
    def describe(i: String) = inner.describe(i)
    def putBatch(i: String, v: Vector[VectorRecord]) = {
      calls.incrementAndGet(); if (put) throttled else inner.putBatch(i, v)
    }
    def get(i: String, k: Vector[String]) = {
      calls.incrementAndGet(); if (get) throttled else inner.get(i, k)
    }
    def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) = {
      calls.incrementAndGet(); if (query) throttled else inner.query(i, e, k, f)
    }
  }

  private def vectorCounts(f: Sto.Fakes): Map[String, Int] =
    Sto.Specs.map { s =>
      val n = VectorIndexes.physicalName(s.id, Sto.IndexNames).toOption.get
      n -> f.vectors.vectors(n).size
    }.toMap

  private def tableCounts(f: Sto.Fakes): Map[String, Int] =
    Tables.all.map(t => t.id -> f.tables.items(Sto.physical(t)).size).toMap

  private lazy val clean: (Map[String, Int], Map[String, Int]) = {
    val f = Sto.seeded()
    val r = Sto.loader(f).load(Sto.location, Sto.fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal.toString)
    (vectorCounts(f), tableCounts(f))
  }

  // ---- 15: Neptune timeout -----------------------------------------------------------------

  test(
    "P11-15a: Neptune loader status timing out on every poll: the run stays PARTIAL and unactivated, polls are bounded, nothing is resubmitted; healed, it completes"
  ) {
    val f = Sto.seeded()
    val g = new TimeoutBulkLoader(f.graph)
    g.timeout = true
    val ports = LoadPorts(f.objects, f.tables, g, f.vectors)
    val sleeper = new Sto.RecordingSleeper
    val r1 = new RunLoader(ports, Sto.settings(), sleeper).load(Sto.location, Sto.fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.refusal.toString)
    val neptune = r1.entries.filter(_.target == LoadTarget.NEPTUNE.toString)
    assert(neptune.nonEmpty)
    assert(
      neptune.forall(_.status != EntryStatus.LOADED),
      neptune.map(e => e.name -> e.status).toString
    )
    assertEquals(Sto.activeItem(f), None, "a run whose Neptune loads never answered was activated")
    assertEquals(Sto.loadRecords(f), Vector.empty)
    // bounded: every wait comes from the retry policy; the total is finite and small
    assert(sleeper.slept.size <= 200, s"${sleeper.slept.size} waits")
    assert(
      sleeper.slept.forall(_ <= RetryPolicy.Default.maxTotalDelayMillis),
      sleeper.slept.toString
    )
    val submitted = g.submits.map(_.source)
    assertEquals(
      submitted.distinct.size,
      submitted.size,
      s"a folder was submitted twice: $submitted"
    )
    // healed: the next pass completes and activates; the folders are not submitted again as NEW
    g.timeout = false
    val r2 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertEquals(
      r2.status,
      RunStatus.COMPLETED,
      r2.refusal.toString + r2.entries.map(e => e.name -> e.status)
    )
    assertEquals(Sto.activeItem(f).flatMap(_.string(Tables.RunIdAttr)), Some(Sto.RunId))
    val newSubmits = g.submits.drop(submitted.size).filter(_.mode == LoadMode.NEW).map(_.source)
    assert(newSubmits.forall(s => !submitted.contains(s)), s"resubmitted as NEW: $newSubmits")
    assertEquals(tableCounts(f), clean._2)
  }

  /** A Neptune bulk loader whose first accepted submit loses its response (`Transient` after the
    * job was accepted, as on a timeout). `listing` forwards `listLoads` to the fake (the storageApi
    * port added in P11-REPAIR-06); without it the port's default (a permanent "cannot list") is
    * used. `applied` holds every load ID Neptune accepted, lost or not.
    */
  final class LossyBulkLoader(inner: GraphBulkLoader, listing: Boolean) extends GraphBulkLoader {
    var lose = 1
    var applied = Vector.empty[String]
    def submit(r: GraphLoadRequest): Either[StorageError, String] = {
      val out = inner.submit(r)
      out.foreach(id => applied :+= id)
      if (lose > 0 && out.isRight) {
        lose -= 1; Left(StorageError.Transient("neptune-loader", "timeout: response lost"))
      } else out
    }
    def status(id: String) = inner.status(id)
    override def listLoads(limit: Int): Either[StorageError, Vector[String]] =
      if (listing) inner.listLoads(limit) else super.listLoads(limit)
  }

  private def ledgerStatus(f: Sto.Fakes, step: String): Option[String] =
    Sto.ledgerItem(f, step).flatMap(_.string(Tables.Status))

  test(
    "P11-15c (storage-engineer P11-REPAIR-06 guard): a Neptune submit whose response is lost after acceptance is reconciled through listLoads: one submit per folder, every accepted load ID reported"
  ) {
    val f = Sto.seeded()
    val lossy = new LossyBulkLoader(f.graph, listing = true)
    val r = new RunLoader(
      LoadPorts(f.objects, f.tables, lossy, f.vectors),
      Sto.settings(),
      new Sto.RecordingSleeper
    )
      .load(Sto.location, Sto.fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    val bySource = f.graph.requests.groupBy(_.source).view.mapValues(_.size).toMap
    val orphans = lossy.applied.filterNot(r.neptuneLoadIds.contains)
    println(
      s"P11 PROVENANCE 15c: submits=${f.graph.requests.size} folders=${bySource.size} " +
        s"maxSubmitsPerFolder=${bySource.values.max} loadIdsReported=${r.neptuneLoadIds.size} unreportedAcceptedLoads=${orphans.size}"
    )
    assertEquals(f.graph.requests.size, 2, f.graph.requests.map(_.source).toString)
    assertEquals(bySource.size, 2)
    assertEquals(bySource.values.max, 1, s"a folder was submitted twice: $bySource")
    assertEquals(orphans, Vector.empty, "an accepted Neptune load is not in the load report")
    assertEquals(lossy.applied.size, 2)
    // the lost attempt is accounted: one RECONCILED attempt step holding the accepted ID
    val unknown = r.neptuneSubmitAttempts.filter(_.ledgerStep.isDefined)
    assertEquals(unknown.map(_.outcome), Vector(SubmitOutcome.RECONCILED), unknown.toString)
    unknown.foreach(a => assertEquals(ledgerStatus(f, a.ledgerStep.get), Some("RECONCILED")))
    assert(unknown.head.loadIds.forall(r.neptuneLoadIds.contains), unknown.toString)
    // the run's own outcome is still exact: tables equal a clean load
    assertEquals(tableCounts(f).removed(Tables.RunLedger.id), clean._2.removed(Tables.RunLedger.id))
  }

  test(
    "P11-15c' (storage-engineer P11-REPAIR-06 guard): the same lost response through a loader that cannot list loads: PARTIAL, one submit, the attempt left SUBMIT_UNKNOWN, never resubmitted or activated"
  ) {
    val f = Sto.seeded()
    val lossy = new LossyBulkLoader(f.graph, listing = false)
    val ports = LoadPorts(f.objects, f.tables, lossy, f.vectors)
    val r = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 1, f.graph.requests.map(_.source).toString)
    assertEquals(lossy.applied.size, 1)
    val kind = if (f.graph.requests.head.source.contains("/nodes/")) "nodes" else "relationships"
    assertEquals(ledgerStatus(f, s"neptune#$kind"), Some("SUBMIT_UNKNOWN"))
    val step = s"neptune-submit#$kind#001"
    assertEquals(ledgerStatus(f, step), Some("UNKNOWN"))
    val attempts = r.neptuneSubmitAttempts.filter(_.ledgerStep.contains(step))
    assertEquals(
      attempts.map(_.outcome),
      Vector(SubmitOutcome.UNKNOWN),
      r.neptuneSubmitAttempts.toString
    )
    assertEquals(Sto.activeItem(f), None, "a run with an unresolved Neptune submit was activated")
    // a second pass with the same non-listing loader still never submits the folder again
    val r2 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertNotEquals(r2.status, RunStatus.COMPLETED)
    assertEquals(f.graph.requests.size, 1, "the unknown-outcome folder was resubmitted")
    assertEquals(Sto.activeItem(f), None)
  }

  private def ragSample(queryTimeoutMs: Int): RuntimeFixtures.Sample = {
    val base = RuntimeFixtures.config()
    val cfg = base.copy(neptune = base.neptune.copy(queryTimeoutMs = queryTimeoutMs))
    val settings = RagSettings.from(cfg).fold(e => sys.error(e), identity)
    RuntimeFixtures.Sample(
      RuntimeFixtures.sampleGraph(),
      RuntimeFixtures.sampleStore(settings.tables),
      Some(RuntimeFixtures.sharedSemantic._1),
      settings
    )
  }

  test(
    "P11-15b: rag over a graph slower than neptune.queryTimeoutMs abstains in bounded time and states nothing"
  ) {
    val s = ragSample(200)
    s.graph.delayMs = 2000
    val t0 = System.nanoTime()
    val o = s.ask(Svc.BryantMetrics)
    val ms = (System.nanoTime() - t0) / 1000000L
    assert(o.abstained, o.response.answer.summary)
    assert(
      o.response.claims.forall(c => c.verificationStatus != VerificationStatus.VERIFIED),
      o.response.claims.toString
    )
    assert(
      o.audit.graphCalls.exists(_.outcome == "TIMEOUT_OR_FAILURE"),
      o.audit.graphCalls.toString
    )
    val timedOut = o.audit.graphCalls.count(_.outcome == "TIMEOUT_OR_FAILURE")
    assert(
      ms < 200L * (o.audit.graphCalls.size + 2) + 3000,
      s"$ms ms for ${o.audit.graphCalls.size} calls"
    )
    // control: the same sample without the delay answers
    s.graph.delayMs = 0
    val ok = s.ask(Svc.BryantMetrics)
    assert(!ok.abstained, ok.abstentionReason.toString)
    println(
      s"P11 PROVENANCE 15b: graph calls=${o.audit.graphCalls.size} timedOut=$timedOut elapsedMs=$ms"
    )
  }

  // ---- 16: DynamoDB conditional-write conflict ---------------------------------------------

  test(
    "P11-16a: a conditional put whose first attempt is lost while ANOTHER writer's item lands is a conflict, never success"
  ) {
    val store = new InMemoryKeyValueStore(Sto.schemas)
    val table = Sto.physical(Tables.ArtifactRegistry)
    def item(owner: String) = Item(
      Map(
        "artifactType" -> AttributeValue.S("p11-type"),
        "artifactId" -> AttributeValue.S("p11-id"),
        Tables.Version -> AttributeValue.num(1),
        "owner" -> AttributeValue.S(owner)
      )
    )
    val ours = item("ours")
    val theirs = item("theirs")
    val key = ItemKey.of(Tables.ArtifactRegistry, ours).toOption.get
    var first = true
    val racing = new Sto.FlakyTables(store)
    racing.failBefore = (op, _, _) =>
      if (op == "put" && first) { first = false; store.seed(table, theirs); true }
      else false
    val out = ConditionalPut.put(
      racing,
      table,
      key,
      ours,
      PutCondition.IfAbsent,
      RetryPolicy.Default,
      new Sto.RecordingSleeper
    )
    assert(out.left.exists(_.isInstanceOf[StorageError.ConditionFailed]), out.toString)
    assertEquals(store.items(table), Vector(theirs), "the other writer's item was replaced")
    // control: when OUR write is the one that landed, the retried refusal counts as done
    val store2 = new InMemoryKeyValueStore(Sto.schemas)
    val lost = new Sto.FlakyTables(store2)
    var once = true
    lost.loseResponse = (op, _, _) => op == "put" && { val o = once; once = false; o }
    assertEquals(
      ConditionalPut.put(
        lost,
        table,
        key,
        ours,
        PutCondition.IfAbsent,
        RetryPolicy.Default,
        new Sto.RecordingSleeper
      ),
      Right(())
    )
    // a first-attempt refusal is a real conflict even when the stored item is equal
    val store3 = new InMemoryKeyValueStore(Sto.schemas)
    store3.seed(table, ours)
    assert(
      ConditionalPut
        .put(
          store3,
          table,
          key,
          ours,
          PutCondition.IfAbsent,
          RetryPolicy.Default,
          new Sto.RecordingSleeper
        )
        .isLeft
    )
  }

  test(
    "P11-16b: every job transition to SUCCEEDED refused by a conditional-write conflict: the query is never answered 200 and no job reads SUCCEEDED"
  ) {
    val st = new AtomicReference[Svc.FaultyStore]()
    val s = Svc.running(
      adjust = _.copy(breakerFailures = 1000, syncDeadlineMs = 3000, asyncDeadlineMs = 3000),
      wrapStore = x => { val f = new Svc.FaultyStore(x); st.set(f); f }
    )
    try {
      st.get.refusal = StorageError.ConditionFailed("QueryJob", "version moved")
      st.get.failPut = (t, i) =>
        t == "scholarchain-local-query-job" && i.string(Tables.Status).contains("SUCCEEDED")
      val r = s.query(Svc.BryantMetrics)
      assertNotEquals(r.status, 200, r.body.take(300))
      Svc.assertErrorShape(r, r.status, r.json("error").str)
      assert(st.get.refusedPuts.get > 0, "the conflict was never hit")
      val jobs = s.rt.store
        .items("scholarchain-local-query-job")
        .flatMap(i =>
          QueryJobRecord.liveFromItem(Some(i), java.time.Instant.now()).toOption.flatten
        )
      assertEquals(jobs.size, 1)
      assert(jobs.forall(_.state != JobState.SUCCEEDED), jobs.toString)
      val res = s.get(s"/v1/jobs/${jobs.head.jobId}/result")
      assertNotEquals(res.status, 200, res.body.take(200))
      // the job reaches a terminal state by its deadline (watchdog), never left RUNNING
      assert(
        Svc.waitFor(10000)(
          s.rt.store
            .items("scholarchain-local-query-job")
            .flatMap(i =>
              QueryJobRecord.liveFromItem(Some(i), java.time.Instant.now()).toOption.flatten
            )
            .forall(_.state.terminal)
        ),
        "the job was left non-terminal"
      )
    } finally s.close()
  }

  // ---- 17: S3 Vectors throttling -----------------------------------------------------------

  test(
    "P11-17a: PutVectors throttled on every call: retries are bounded, no vector is written, the run is PARTIAL and unactivated; healed, the resume equals a clean load"
  ) {
    val f = Sto.seeded()
    val v = new ThrottlingVectors(f.vectors)
    v.put = true
    val ports = LoadPorts(f.objects, f.tables, f.graph, v)
    val sleeper = new Sto.RecordingSleeper
    val r1 = new RunLoader(ports, Sto.settings(), sleeper).load(Sto.location, Sto.fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.refusal.toString)
    val vec = r1.entries.filter(e =>
      e.target == LoadTarget.S3_VECTORS.toString && e.status != EntryStatus.NOT_SELECTED
    )
    assert(
      vec.nonEmpty && vec.forall(_.status == EntryStatus.FAILED),
      vec.map(e => e.name -> e.status).toString
    )
    assertEquals(vectorCounts(f).values.sum, 0, "a vector was written while throttled")
    assertEquals(Sto.activeItem(f), None)
    val maxAttempts = RetryPolicy.Default.maxAttempts
    assert(v.calls.get <= 2000, s"${v.calls.get} vector calls")
    assert(sleeper.slept.nonEmpty, "a throttled call was not retried with backoff")
    assert(sleeper.slept.forall(_ <= 5000L), sleeper.slept.toString)
    assert(
      sleeper.slept.size <= v.calls.get * (maxAttempts - 1),
      s"${sleeper.slept.size} waits for ${v.calls.get} calls"
    )
    // healed: one more pass completes and matches a clean load exactly (no duplicate, no loss)
    v.put = false
    val r2 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(vectorCounts(f), clean._1)
    assertEquals(tableCounts(f).removed(Tables.RunLedger.id), clean._2.removed(Tables.RunLedger.id))
    // replay: a third load writes nothing
    val before = f.mutations
    val r3 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertEquals(f.mutations, before, "a reload of a COMPLETED run wrote")
    assertEquals(r3.status, RunStatus.ALREADY_LOADED)
  }

  test(
    "P11-17b: GetVectors (the absence check) throttled: nothing is written to the index, the entry is FAILED, never LOADED"
  ) {
    val f = Sto.seeded()
    val v = new ThrottlingVectors(f.vectors)
    v.get = true
    val ports = LoadPorts(f.objects, f.tables, f.graph, v)
    val r = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    val vec = r.entries.filter(e =>
      e.target == LoadTarget.S3_VECTORS.toString && e.status != EntryStatus.NOT_SELECTED
    )
    assert(
      vec.forall(_.status == EntryStatus.FAILED),
      vec.map(e => e.name -> e.status -> e.detail).toString
    )
    assertEquals(vectorCounts(f).values.sum, 0)
    assertNotEquals(r.status, RunStatus.COMPLETED)
  }

  test(
    "P11-11b: a vector already stored under the same key by a stale embedding model is a conflict: never replaced, the run is not COMPLETED"
  ) {
    val f0 = Sto.seeded()
    assertEquals(Sto.loader(f0).load(Sto.location, Sto.fullInputs).status, RunStatus.COMPLETED)
    val (name, rec) = vectorCounts(f0).keys.toVector.sorted
      .flatMap(n => f0.vectors.vectors(n).headOption.map(n -> _))
      .head
    val stale = rec.copy(metadata =
      rec.metadata.updated("embeddingModel", MetadataValue.Str("stale-embedding-model-v0"))
    )
    val f = Sto.seeded()
    f.vectors.seed(name, stale)
    val r = Sto.loader(f).load(Sto.location, Sto.fullInputs)
    assertNotEquals(
      r.status,
      RunStatus.COMPLETED,
      "a run with a conflicting stale vector completed"
    )
    val now = f.vectors.vectors(name).find(_.key == stale.key)
    assertEquals(now, Some(stale), "the stale vector was replaced")
    val vec = r.entries.filter(e =>
      e.target == LoadTarget.S3_VECTORS.toString && e.status != EntryStatus.NOT_SELECTED
    )
    assert(
      vec.exists(_.status == EntryStatus.FAILED),
      vec.map(e => e.name -> e.status -> e.detail).toString
    )
    assertEquals(Sto.activeItem(f), None)
    // every other vector of the run is stored exactly once (keys distinct per index)
    vectorCounts(f).keys.foreach { n =>
      val ks = f.vectors.vectors(n).map(_.key)
      assertEquals(ks.distinct.size, ks.size, n)
    }
  }

  test(
    "P11-17c: rag with a throttled S3 Vectors query: semantic retrieval reports the failure, no claim cites semantic evidence, the graph answer is unchanged"
  ) {
    val base = RuntimeFixtures.sample()
    val baseline = base.ask(Svc.BryantMetrics)
    assert(!baseline.abstained)
    val (ports, _) = RuntimeFixtures.sharedSemantic
    val v = new ThrottlingVectors(ports.index)
    v.query = true
    val s = base.copy(semantic = Some(ports.copy(index = v)))
    val o = s.ask(Svc.BryantMetrics)
    val semanticIds = o.bundle.toVector.flatMap(_.semanticContext.map(_.evidenceId)).toSet
    // the throttled index was really queried (otherwise this test proves nothing), and the
    // retrieval reports the failure
    assert(o.semanticRetrieval.indexes.nonEmpty, o.semanticRetrieval.toString)
    assert(v.calls.get > 0, s"the throttled index was never queried: ${o.semanticRetrieval}")
    assert(o.semanticRetrieval.failure.isDefined, o.semanticRetrieval.toString)
    assert(semanticIds.isEmpty, s"semantic evidence retrieved while throttled: $semanticIds")
    // control: the same question with a healthy index retrieves semantic evidence
    assert(
      baseline.bundle.toVector.flatMap(_.semanticContext).nonEmpty,
      "the control retrieved no semantic evidence, so the throttle changes nothing observable"
    )
    assert(
      o.response.claims.forall(_.evidenceIds.forall(id => !semanticIds.contains(id))),
      "a claim cites semantic evidence retrieved while throttled"
    )
    def verifiedGraph(x: org.scholarchain.rag.runtime.RagOutcome) =
      x.response.claims
        .filter(_.verificationStatus == VerificationStatus.VERIFIED)
        .map(_.text)
        .toSet
    assertEquals(verifiedGraph(o), verifiedGraph(baseline))
    assert(
      v.calls.get <= 3 * math.max(1, o.semanticRetrieval.indexes.size),
      s"${v.calls.get} throttled calls"
    )
  }

  test(
    "P11-17d: the REST service over a throttled S3 Vectors index: every query is a 200 graph-only answer, semantic calls stop once the breaker opens, and /readyz stays 200 DEGRADED (human decision 'Stay ready', P11-R1-09)"
  ) {
    val throttle = new AtomicReference[ThrottlingVectors]()
    val log = new Svc.CapturingLog
    val in = org.scholarchain.services.RuntimeInputs(
      Svc.config,
      Svc.settings.copy(breakerFailures = 3),
      Svc.tokens,
      log = log,
      loadSemantic = (c, d) =>
        org.scholarchain.services.ports.SemanticFixtures.load(c, d).map { sl =>
          val t = new ThrottlingVectors(sl.ports.index); t.query = true; throttle.set(t)
          sl.copy(ports = sl.ports.copy(index = t))
        }
    )
    val s = Svc.start(in, log)
    try {
      val rs = (1 to 4).map(_ => s.query(Svc.BryantMetrics))
      rs.foreach { r =>
        // the semantic dependency is optional: a throttled index never fails the query
        assertEquals(r.status, 200, r.body.take(300))
        assert(!r.json("answer")("summary").str.startsWith("ABSTAINED"), r.body.take(300))
        assert(!r.body.contains("ThrottlingException"), "provider text in the answer")
      }
      val calls = throttle.get.calls.get
      assert(calls > 0, "the throttled index was never queried")
      // the breaker (3 failures) opens: at most breakerFailures guarded calls reach the index,
      // each with at most readAttempts attempts; later queries never reach it
      assert(calls <= 3 * s.rt.settings.readAttempts, s"$calls throttled calls")
      val afterOpen = calls
      assertEquals(s.query(Svc.BryantMetrics).status, 200)
      assertEquals(
        throttle.get.calls.get,
        afterOpen,
        "a query reached the index past the open breaker"
      )
      val ready = s.get("/readyz", token = None)
      val checks = ready.json("checks").arr.map(c => c("name").str -> c).toMap
      println(
        s"P11 PROVENANCE 17d: statuses=${rs.map(_.status)} throttledCalls=$calls readyz=${ready.status} " +
          s"status=${ready.json("status").str} breaker-semantic=${checks.get("breaker-semantic").map(_("ok").bool)}"
      )
      assertEquals(ready.status, 200, ready.body)
      assertEquals(ready.json("status").str, "DEGRADED", ready.body)
      assertEquals(checks.get("breaker-semantic").map(_("ok").bool), Some(false), ready.body)
      assertEquals(checks.get("breaker-semantic").map(_("required").bool), Some(false), ready.body)
      // every required check still passes: the optional breaker alone never takes the task out
      val requiredFailing = checks.values.filter(c => c("required").bool && !c("ok").bool)
      assert(requiredFailing.isEmpty, ready.body)
      assert(!ready.body.contains("ThrottlingException"), ready.body)
    } finally s.close()
  }

  // ---- 18: replayed workflow and idempotency -----------------------------------------------

  test(
    "P11-18a: a replayed request (same Idempotency-Key and body) returns the stored answer byte for byte with no new workflow"
  ) {
    val model = new Svc.CountingModel
    val g = new AtomicReference[Svc.FaultyGraph]()
    val s =
      Svc.running(model = model, wrapGraph = x => { val f = new Svc.FaultyGraph(x); g.set(f); f })
    try {
      val h = Vector("Idempotency-Key" -> "p11-replay-0001")
      val body = ujson.Obj("question" -> Svc.BryantMetrics)
      val first = s.post("/v1/query", body, headers = h)
      assertEquals(first.status, 200, first.body.take(300))
      val (mc, gc) = (model.calls.get, g.get.calls.get)
      val replays = (1 to 5).map(_ => s.post("/v1/query", body, headers = h))
      replays.foreach { r =>
        assertEquals(r.status, 200)
        assertEquals(r.body, first.body)
        assertEquals(r.header("idempotency-replayed"), Some("true"))
      }
      assertEquals((model.calls.get, g.get.calls.get), (mc, gc), "a replay ran the workflow")
      // the same key with another body is a conflict, and changes nothing
      val other = s.post("/v1/query", ujson.Obj("question" -> Svc.BryantCoauthors), headers = h)
      Svc.assertErrorShape(other, 409, "IDEMPOTENCY_CONFLICT")
      // the same key with another mode is another request too
      val async = s.post(
        "/v1/query",
        ujson.Obj("question" -> Svc.BryantMetrics, "mode" -> "asynchronous"),
        headers = h
      )
      Svc.assertErrorShape(async, 409, "IDEMPOTENCY_CONFLICT")
      assertEquals(s.rt.store.size("scholarchain-local-query-job"), 1)
    } finally s.close()
  }

  test(
    "P11-18b: a replay of a request that failed downstream replays the failure as not retryable with that key; a new key runs again"
  ) {
    val g = new AtomicReference[Svc.FaultyGraph]()
    val s = Svc.running(
      adjust = _.copy(breakerFailures = 1000),
      wrapGraph = x => { val f = new Svc.FaultyGraph(x); f.failing = true; g.set(f); f }
    )
    try {
      val h = Vector("Idempotency-Key" -> "p11-replay-fail-1")
      val body = ujson.Obj("question" -> Svc.BryantMetrics)
      val first = s.post("/v1/query", body, headers = h)
      assertEquals(first.status, 502, first.body)
      g.get.failing = false
      val again = s.post("/v1/query", body, headers = h)
      assertEquals(again.status, 502, again.body)
      assertEquals(
        again.json("retryable").bool,
        false,
        "a replayed failure says retry with the same key"
      )
      assertEquals(again.header("idempotency-replayed"), Some("true"))
      val fresh =
        s.post("/v1/query", body, headers = Vector("Idempotency-Key" -> "p11-replay-fail-2"))
      assertEquals(fresh.status, 200, fresh.body.take(300))
    } finally s.close()
  }

  test(
    "P11-18c: the storage loader replayed after a crash between batches resumes without duplicates (identical final state to one clean load)"
  ) {
    val f = Sto.seeded()
    // the first pass fails three DynamoDB batch writes permanently (a crash mid-entry)
    val ports = f.ports
    f.tables.permanentNext("batchPut", 3)
    val r1 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertNotEquals(r1.status, RunStatus.COMPLETED, "the injected failures were not hit")
    val r2 = new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
      .load(Sto.location, Sto.fullInputs)
    assertEquals(
      r2.status,
      RunStatus.COMPLETED,
      r2.entries
        .filter(_.status != EntryStatus.ALREADY_LOADED)
        .map(e => e.name -> e.status -> e.detail)
        .toString
    )
    assertEquals(vectorCounts(f), clean._1)
    assertEquals(tableCounts(f).removed(Tables.RunLedger.id), clean._2.removed(Tables.RunLedger.id))
  }
}
