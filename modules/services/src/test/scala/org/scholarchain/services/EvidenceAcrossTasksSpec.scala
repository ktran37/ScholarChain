package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.{EvidenceLookups, ServiceSettings}
import org.scholarchain.services.http.Paths
import org.scholarchain.services.ports.MemoryKeyValueStore
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{EvidenceLookupRecord, TableNames, Tables}

/** P15-WO-05 item 1 and 5, P15-WO-05a items 3 and 4: two API instances (two ECS tasks behind the
  * ALB in Experiment D) that share one key-value store, as the deployed tasks share the DynamoDB
  * tables. Instance 1 answers; instance 2 is asked for the results.
  *
  * Instance 2 answers from the shared tables: the job and its result (`QueryJob`), the query's
  * evidence bundle (`QueryJob` result -> `EvidenceBundle`), the explain record (`QuerySession` ->
  * `EvidenceBundle`) and, since P15-WO-05a item 4, `GET /v1/evidence/{evidenceId}` through the
  * shared `EvidenceLookup` table (`(caller, evidence ID) -> bundle ID`, key
  * `StableIds.evidenceLookupKey`; design
  * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`). The former KNOWN
  * GAP test is now a passing test. Without a configured lookup table the route still answers only
  * on the task that built the answer: the explicit 404 `EVIDENCE_NOT_FOUND` test below pins that
  * fallback (P15-WO-05a item 3, review finding 3).
  */
class EvidenceAcrossTasksSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  /** Instance 1 with its in-memory store, and instance 2 reading and writing the same store. */
  private def pair(
      runtimeTables: Map[String, String] = ServiceComposition.DefaultRuntimeTables
  ): (Running, Running) = {
    val one = running(runtimeTables = runtimeTables)
    val two =
      try running(wrapStore = _ => one.rt.store, runtimeTables = runtimeTables)
      catch { case e: Throwable => one.close(); throw e }
    (one, two)
  }

  /** The `evidence_lookup_write` lines of `log`. */
  private def lookupLines(log: CapturingLog): Vector[ujson.Value] =
    log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.obj.get("event").exists(_.str == EvidenceLookups.Event))

  /** Every evidence ID of the answer's bundle (graph and semantic), read from instance `s`. */
  private def bundleOf(s: Running, a: AnswerResponse): EvidenceBundle = {
    val r = s.get(a.links.evidence)
    assertEquals(r.status, 200, r.body)
    Contracts.read[EvidenceBundle](r.body).fold(vs => fail(vs.toString), identity)
  }

  private def answerOn(s: Running): AnswerResponse = {
    val r = s.query(BryantCoauthors)
    assertEquals(r.status, 200, r.body)
    Contracts.read[AnswerResponse](r.body).fold(vs => fail(vs.toString), identity)
  }

  test(
    "P15-WO-05: an answer built on instance 1 is served by instance 2: job result, query evidence bundle and explain"
  ) {
    val (one, two) = pair()
    try {
      val a = answerOn(one)
      val jobId = "job-" + a.queryId.drop(4)
      // the job and its stored answer
      val job = two.get(s"/v1/jobs/$jobId")
      assertEquals(job.status, 200, job.body)
      assertEquals(job.json("state").str, "SUCCEEDED")
      val result = two.get(s"/v1/jobs/$jobId/result")
      assertEquals(result.status, 200, result.body)
      assertEquals(
        Contracts.read[AnswerResponse](result.body).map(_.queryId),
        Right(a.queryId)
      )
      // the query's evidence bundle, the same bytes from either instance
      val b1 = one.get(a.links.evidence)
      val b2 = two.get(a.links.evidence)
      assertEquals(b2.status, 200, b2.body)
      assertEquals(b2.body, b1.body)
      val bundle = Contracts.read[EvidenceBundle](b2.body).fold(vs => fail(vs.toString), identity)
      assertEquals(bundle.queryId, a.queryId)
      // explain reads QuerySession and EvidenceBundle, never the in-process index
      val e1 = one.get(s"/v1/explain/${a.queryId}")
      val e2 = two.get(s"/v1/explain/${a.queryId}")
      assertEquals(e2.status, 200, e2.body)
      assertEquals(e2.json("queryId").str, a.queryId)
      assertEquals(e2.json("evidenceIds"), e1.json("evidenceIds"))
      // the caller scope holds on instance 2 too
      assertErrorShape(
        two.get(s"/v1/explain/${a.queryId}", token = Some(BobToken)),
        404,
        "QUERY_NOT_FOUND"
      )
      assertErrorShape(two.get(a.links.evidence, token = Some(BobToken)), 404, "QUERY_NOT_FOUND")
    } finally { two.close(); one.close() }
  }

  test(
    "P15-WO-05: a truly unknown evidence ID is the documented 404 EVIDENCE_NOT_FOUND on both instances"
  ) {
    val (one, two) = pair()
    try {
      answerOn(one)
      val unknown = "ev-text-chunk-" + "0" * 32
      assert(IdFormat.isEvidenceId(unknown))
      assertErrorShape(one.get(s"/v1/evidence/$unknown"), 404, "EVIDENCE_NOT_FOUND")
      assertErrorShape(two.get(s"/v1/evidence/$unknown"), 404, "EVIDENCE_NOT_FOUND")
      // a malformed ID stays 400 INVALID_ID
      assertErrorShape(two.get("/v1/evidence/not-an-evidence-id"), 400, "INVALID_ID")
    } finally { two.close(); one.close() }
  }

  test(
    "P15-WO-05a item 4: GET /v1/evidence/{id} of an answer built on instance 1 is served by instance 2 through the shared EvidenceLookup"
  ) {
    val (one, two) = pair()
    try {
      val a = answerOn(one)
      val bundle = bundleOf(one, a)
      val ids = (bundle.graphEvidence ++ bundle.semanticContext).map(_.evidenceId).distinct
      assert(ids.nonEmpty, "the answer has evidence (vacuous test otherwise)")
      assert(a.claims.flatMap(_.evidenceIds).toSet.subsetOf(ids.toSet), a.toString)
      // every evidence ID of the answer: the same item bytes from either instance
      ids.foreach { raw =>
        val id = Paths.encode(raw)
        val r1 = one.get(s"/v1/evidence/$id")
        assertEquals(r1.status, 200, r1.body)
        val r2 = two.get(s"/v1/evidence/$id")
        assertEquals(r2.status, 200, s"$raw on instance 2: ${r2.body}")
        assertEquals(r2.body, r1.body)
        assertEquals(Contracts.read[EvidenceItem](r2.body).map(_.evidenceId), Right(raw))
      }
      // the shared table holds one item per evidence ID, keyed by core's key of (alice, ID)
      val table = one.rt.tables.of(Tables.EvidenceLookup).toOption.get
      assertEquals(one.rt.store.size(table), ids.size)
      val stored = one.rt.store.items(table).map(i => EvidenceLookupRecord.fromItem(i).toOption.get)
      assertEquals(
        stored.map(_.lookupKey).toSet,
        ids.map(i => StableIds.evidenceLookupKey("alice", i).toOption.get).toSet
      )
      assertEquals(stored.map(_.bundleId).toSet, Set(bundle.bundleId))
      val jobId = "job-" + a.queryId.drop(4)
      val job = one.rt.store
        .items(one.rt.tables.of(Tables.QueryJob).toOption.get)
        .flatMap(i => org.scholarchain.storage.api.schema.QueryJobRecord.fromItem(i).toOption)
        .find(_.jobId == jobId)
        .get
      stored.foreach(r => assertEquals(r.expiresAt, job.expiresAt, "the lookup lives as its job"))
      ids.foreach { i =>
        val k = StableIds.evidenceLookupKey("alice", i).toOption.get
        val r = stored.find(_.lookupKey == k).get
        assertEquals(EvidenceLookupRecord.jobLinkViolations(r, i, job), Vector.empty, i)
      }
      // the write's provenance line on instance 1: rule, table and counters; none on instance 2
      val lines = lookupLines(one.log)
      assertEquals(lines.size, 1, one.log.all.mkString("\n"))
      val l = lines.head
      assertEquals(l("rule").str, EvidenceLookups.RuleVersion)
      assertEquals(l("table").str, "EvidenceLookup")
      assertEquals(l("schemaVersion").str, EvidenceLookupRecord.SchemaVersion)
      assertEquals(l("jobId").str, jobId)
      assertEquals(l("bundleId").str, bundle.bundleId)
      assertEquals(l("evidenceIds").num.toInt, ids.size)
      assertEquals(l("created").num.toInt, ids.size)
      Vector("unchanged", "kept", "invalid", "failed", "skipped").foreach(k =>
        assertEquals(l(k).num.toInt, 0, k)
      )
      assertEquals(lookupLines(two.log), Vector.empty)
      // authorization as before: another caller sees 404 on either instance, nothing leaks
      val id = Paths.encode(ids.head)
      assertErrorShape(
        two.get(s"/v1/evidence/$id", token = Some(BobToken)),
        404,
        "EVIDENCE_NOT_FOUND"
      )
      assertErrorShape(
        one.get(s"/v1/evidence/$id", token = Some(BobToken)),
        404,
        "EVIDENCE_NOT_FOUND"
      )
    } finally { two.close(); one.close() }
  }

  test(
    "P15-WO-05a item 3: without a configured EvidenceLookup table instance 2 answers 404 EVIDENCE_NOT_FOUND (the in-process index only)"
  ) {
    val noLookup = ServiceComposition.DefaultRuntimeTables - Tables.EvidenceLookup.id
    val (one, two) = pair(noLookup)
    try {
      assert(one.rt.tables.of(Tables.EvidenceLookup).isLeft, "no lookup table in this composition")
      val a = answerOn(one)
      val id = Paths.encode(a.claims.flatMap(_.evidenceIds).head)
      assertEquals(one.get(s"/v1/evidence/$id").status, 200, "instance 1 has the index entry")
      // the explicit error, not just "not 200"
      assertErrorShape(two.get(s"/v1/evidence/$id"), 404, "EVIDENCE_NOT_FOUND")
      assertEquals(two.get(s"/v1/evidence/$id").json("message").str, "no such evidence")
      assertEquals(lookupLines(one.log), Vector.empty, "nothing is written without the table")
    } finally { two.close(); one.close() }
  }

  /** The shared store with the `EvidenceLookup` table held in `lag`: a store whose TTL sweep never
    * runs after its first one, so an expired lookup stays in the table and is returned by reads, as
    * DynamoDB deletes expired items lazily (up to days later). Models the lag explicitly: the
    * services memory store would otherwise purge the expired item before the next write.
    */
  private final class LaggingLookup(shared: KeyValueStore, lag: MemoryKeyValueStore)
      extends KeyValueStore {
    private def on(t: String): KeyValueStore = if (t == LookupTable) lag else shared
    def put(t: String, i: Item, c: PutCondition) = on(t).put(t, i, c)
    def get(t: String, k: ItemKey) = on(t).get(t, k)
    def batchGet(t: String, ks: Vector[ItemKey]) = on(t).batchGet(t, ks)
    def batchPut(t: String, is: Vector[Item]) = on(t).batchPut(t, is)
    def query(
        t: String,
        p: (String, AttributeValue),
        s: Option[String],
        l: Int,
        a: Option[ItemKey]
    ) = on(t).query(t, p, s, l, a)
  }

  private val LookupTable: String =
    ServiceComposition.DefaultRuntimeTables(Tables.EvidenceLookup.id)

  /** The job TTL of the expiry tests: the shortest the settings accept with the 60 s async deadline
    * (R3-6, as `HardeningSpec`): more than 120 s.
    */
  private val ShortTtl = 180L

  private def shortTtl(s: ServiceSettings): ServiceSettings =
    s.copy(jobTtlSeconds = ShortTtl.toInt, idempotencyTtlSeconds = 60)

  /** Instance 1 and instance 2 on one store and one test clock, with the short job TTL; `wrap`
    * applies to the shared store on both instances.
    */
  private def timedPair(
      clock: ShiftedClock,
      wrap: KeyValueStore => KeyValueStore = identity
  ): (Running, Running) = {
    val one = running(adjust = shortTtl, clock = clock, wrapStore = wrap)
    val two =
      try running(adjust = shortTtl, clock = clock, wrapStore = _ => wrap(one.rt.store))
      catch { case e: Throwable => one.close(); throw e }
    (one, two)
  }

  private def jobOf(a: AnswerResponse): String = "job-" + a.queryId.drop(4)

  private def lookupsIn(kv: MemoryKeyValueStore): Vector[EvidenceLookupRecord] =
    kv.items(LookupTable).map(i => EvidenceLookupRecord.fromItem(i).toOption.get)

  private def keyOf(ev: String): String = StableIds.evidenceLookupKey("alice", ev).toOption.get

  test(
    "P15-WO-14 (finding 1, 3(a)): Q2 re-cites Q1's evidence later; after Q1's job expires and before Q2's, instance 2 serves it from Q2's bundle"
  ) {
    val clock = new ShiftedClock
    val (one, two) = timedPair(clock)
    try {
      val a1 = answerOn(one)
      val b1 = bundleOf(one, a1)
      clock.advance(java.time.Duration.ofSeconds(100))
      val a2 = answerOn(one)
      val b2 = bundleOf(one, a2)
      assertNotEquals(b1.bundleId, b2.bundleId)
      val ids1 = (b1.graphEvidence ++ b1.semanticContext).map(_.evidenceId).distinct
      val ids2 = (b2.graphEvidence ++ b2.semanticContext).map(_.evidenceId).distinct
      val shared = ids1.toSet.intersect(ids2.toSet)
      assert(shared.nonEmpty, "the two answers share evidence IDs (vacuous test otherwise)")
      // after Q1's job TTL, before Q2's
      clock.advance(java.time.Duration.ofSeconds(100))
      assertErrorShape(two.get(s"/v1/jobs/${jobOf(a1)}"), 404, "JOB_NOT_FOUND")
      assertEquals(two.get(s"/v1/jobs/${jobOf(a2)}").status, 200, "Q2's job is live")
      shared.foreach { raw =>
        val r = two.get(s"/v1/evidence/${Paths.encode(raw)}")
        assertEquals(r.status, 200, s"$raw on instance 2: ${r.body}")
        assertEquals(
          Contracts.read[EvidenceItem](r.body).toOption,
          (b2.graphEvidence ++ b2.semanticContext).find(_.evidenceId == raw),
          raw
        )
      }
      // Q2's answer replaced the shared lookups (later expiresAt) and created the rest
      val second = lookupLines(one.log).find(_("bundleId").str == b2.bundleId).get
      assertEquals(second("replaced").num.toInt, shared.size, second.toString)
      assertEquals(second("created").num.toInt, ids2.size - shared.size, second.toString)
      Vector("unchanged", "kept", "invalid", "failed", "skipped").foreach(k =>
        assertEquals(second(k).num.toInt, 0, k)
      )
      val stored = lookupsIn(one.rt.store).filter(r => shared.map(keyOf).contains(r.lookupKey))
      assertEquals(stored.map(_.bundleId).toSet, Set(b2.bundleId))
    } finally { two.close(); one.close() }
  }

  test(
    "P15-WO-14 (finding 1, 3(a)): Q1's expired lookup is still in the table (TTL deletes lazily) when Q2 cites it: replaced, instance 2 serves Q2's bundle"
  ) {
    val clock = new ShiftedClock
    val names = TableNames
      .of(
        TestKit.config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables
      )
      .toOption
      .get
    val lag = new MemoryKeyValueStore(names, () => clock.now(), sweepIntervalMs = Long.MaxValue)
    val (one, two) = timedPair(clock, s => new LaggingLookup(s, lag))
    try {
      val a1 = answerOn(one)
      val b1 = bundleOf(one, a1)
      val ids1 = (b1.graphEvidence ++ b1.semanticContext).map(_.evidenceId).distinct
      assertEquals(lookupsIn(lag).map(_.bundleId).toSet, Set(b1.bundleId))
      // Q1's job expires; its lookups are past expiresAt but still held, as in DynamoDB
      clock.advance(java.time.Duration.ofSeconds(ShortTtl + 10))
      lag.maintain()
      val held = lookupsIn(lag)
      assertEquals(held.size, ids1.size, "the expired lookups are still in the table")
      assert(held.forall(_.expiresAt <= clock.now().getEpochSecond), held.toString)
      assertErrorShape(two.get(s"/v1/jobs/${jobOf(a1)}"), 404, "JOB_NOT_FOUND")
      val probe = Paths.encode(ids1.head)
      assertErrorShape(two.get(s"/v1/evidence/$probe"), 404, "EVIDENCE_NOT_FOUND")
      // Q2 cites the same evidence: the expired items are replaced, not kept
      val a2 = answerOn(one)
      val b2 = bundleOf(one, a2)
      val ids2 = (b2.graphEvidence ++ b2.semanticContext).map(_.evidenceId).distinct
      val shared = ids1.toSet.intersect(ids2.toSet)
      assert(shared.nonEmpty, "the two answers share evidence IDs (vacuous test otherwise)")
      shared.foreach { raw =>
        val r = two.get(s"/v1/evidence/${Paths.encode(raw)}")
        assertEquals(r.status, 200, s"$raw on instance 2: ${r.body}")
        assertEquals(
          Contracts.read[EvidenceItem](r.body).toOption,
          (b2.graphEvidence ++ b2.semanticContext).find(_.evidenceId == raw),
          raw
        )
      }
      // the expired items were replaced (later expiresAt), not kept
      val second = lookupLines(one.log).find(_("bundleId").str == b2.bundleId).get
      assertEquals(second("replaced").num.toInt, shared.size, second.toString)
      assertEquals(second("kept").num.toInt, 0, second.toString)
      assertEquals(
        lookupsIn(lag).filter(r => shared.map(keyOf).contains(r.lookupKey)).map(_.bundleId).toSet,
        Set(b2.bundleId)
      )
    } finally { two.close(); one.close() }
  }

  test(
    "P15-WO-14 (finding 3(b)): every lookup put fails: the answer is still 200 and recorded, the failure is counted, the next answer is 200 too"
  ) {
    var faulty: FaultyStore = null
    val s = running(wrapStore = st => {
      faulty = new FaultyStore(st)
      faulty.failPut = (t, _) => t == LookupTable
      faulty
    })
    try {
      val a = answerOn(s)
      // recorded: the job SUCCEEDED with this answer as its result, the bundle is readable
      val job = s.get(s"/v1/jobs/${jobOf(a)}")
      assertEquals(job.status, 200, job.body)
      assertEquals(job.json("state").str, "SUCCEEDED")
      val result = s.get(s"/v1/jobs/${jobOf(a)}/result")
      assertEquals(result.status, 200, result.body)
      assertEquals(Contracts.read[AnswerResponse](result.body).map(_.queryId), Right(a.queryId))
      val ids = {
        val b = bundleOf(s, a)
        (b.graphEvidence ++ b.semanticContext).map(_.evidenceId).distinct
      }
      assert(ids.size >= 2, "more than one lookup to write (the stop is visible)")
      // one refused put, the rest skipped, nothing in the table
      assertEquals(faulty.refusedPuts.get, 1)
      val l = lookupLines(s.log).head
      assertEquals(l("evidenceIds").num.toInt, ids.size)
      assertEquals((l("failed").num.toInt, l("skipped").num.toInt), (1, ids.size - 1))
      Vector("created", "unchanged", "replaced", "kept", "invalid").foreach(k =>
        assertEquals(l(k).num.toInt, 0, k)
      )
      assertEquals(s.rt.store.size(LookupTable), 0)
      // this task still serves the evidence from its in-process index
      val id = Paths.encode(a.claims.flatMap(_.evidenceIds).head)
      assertEquals(s.get(s"/v1/evidence/$id").status, 200)
      // and the next answer is not affected
      val again = s.query(BryantCoauthors)
      assertEquals(again.status, 200, again.body)
      assertEquals(faulty.refusedPuts.get, 2)
    } finally s.close()
  }
}
