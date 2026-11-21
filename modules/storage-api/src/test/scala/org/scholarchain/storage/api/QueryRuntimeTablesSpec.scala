package org.scholarchain.storage.api

import java.nio.charset.StandardCharsets
import java.time.Instant

import munit.FunSuite

import org.scholarchain.core.Hashing
import org.scholarchain.core.config.DynamoDbConfig
import org.scholarchain.storage.api.schema.*

/** Contract tests for the query runtime tables `QueryJob` and `IdempotencyKey` (P10-WO-02). */
class QueryRuntimeTablesSpec extends FunSuite {

  private val t0 = Instant.parse("2026-11-15T10:00:00Z")
  private def at(s: Long) = t0.plusSeconds(s)
  private val jobId = "job-01JCX9ABCDEF"
  private val queryId = "qry-0001731664800000abcdef0123456789"
  private val session = "session-1"
  private val principal = "api-client"
  private val route = "query.v1"
  private val digest = Hashing.textHash("""{"question":"who collaborates with X"}""")
  private val otherDigest = Hashing.textHash("""{"question":"something else"}""")
  private val bundle = "eb-0123456789abcdef0123456789abcdef"
  private val answer = """{"queryId":"qry-0001731664800000abcdef0123456789","claims":[]}"""
  private val hour = 3600L

  private def queued: JobWrite =
    QueryJobRecord
      .create(jobId, queryId, session, principal, route, digest, t0, hour)
      .fold(e => fail(e.message), identity)

  private def ok[A](x: Either[StorageError, A]): A = x.fold(e => fail(e.message), identity)

  private def refused[A](x: Either[StorageError, A], fragment: String): Unit = x match {
    case Left(e)  => assert(e.message.contains(fragment), e.message)
    case Right(a) => fail(s"expected a refusal containing '$fragment', got $a")
  }

  /** A minimal in-memory store honouring the three put conditions, for the race tests only. */
  private final class ConditionalMap(schema: TableSchema) {
    var items: Map[ItemKey, Item] = Map.empty
    def put(item: Item, c: PutCondition): Either[StorageError, ItemPutOutcome] =
      ItemKey.of(schema, item).flatMap { k =>
        (c, items.get(k)) match {
          case (PutCondition.IfAbsent, None) =>
            items += k -> item; Right(ItemPutOutcome.Created)
          case (PutCondition.IfVersion(a, expected), Some(old)) if old.long(a).contains(expected) =>
            items += k -> item; Right(ItemPutOutcome.Replaced)
          case _ => Left(StorageError.ConditionFailed(k.toString, c.toString))
        }
      }
  }

  // ---- schema shape ---------------------------------------------------------------------------

  test("QueryJob and IdempotencyKey: keys, TTL, disposable, write rules") {
    val j = Tables.QueryJob
    assertEquals(
      (j.id, j.partitionKey, j.sortKey),
      ("QueryJob", KeyAttribute("jobId", KeyType.S), None)
    )
    assertEquals((j.ttlAttribute, j.disposable), (Some(Tables.ExpiresAt), true))
    assert(j.writeRule.contains("IfAbsent") && j.writeRule.contains("IfVersion(version)"))
    val k = Tables.IdempotencyKey
    assertEquals(
      (k.id, k.partitionKey, k.sortKey),
      ("IdempotencyKey", KeyAttribute("scopedKey", KeyType.S), None)
    )
    assertEquals((k.ttlAttribute, k.disposable), (Some(Tables.ExpiresAt), true))
    assert(k.writeRule.startsWith("IfAbsent only"))
    assert(!k.writeRule.contains("IfVersion"))
    Tables.queryRuntime.foreach(t => assertEquals(TableSchema.violations(t), Vector.empty, t.id))
    Tables.queryRuntime.foreach(t =>
      assert(t.accessPatterns.exists(_.contains("expiresAt <= now")))
    )
  }

  test("runtime tables are defined, accepted by TableNames, and kept out of the config-v1 set") {
    assertEquals(Tables.queryRuntime.map(_.id), Vector("QueryJob", "IdempotencyKey"))
    assertEquals(Tables.defined, Tables.all ++ Tables.queryRuntime :+ Tables.EvidenceLookup)
    assertEquals(Tables.defined.map(_.id).distinct.size, Tables.defined.size)
    Tables.queryRuntime.foreach { t =>
      assert(!Tables.all.contains(t), t.id)
      assert(!DynamoDbConfig.LogicalTableIds.contains(t.id), t.id)
    }
    val names = Tables.defined.map(t => t.id -> s"t-${t.id}").toMap
    val tn = ok(TableNames.of(names))
    assertEquals(tn.of(Tables.QueryJob), Right("t-QueryJob"))
    assertEquals(tn.of(Tables.IdempotencyKey), Right("t-IdempotencyKey"))
    assert(TableNames.of(names.updated("QueryJob", "t-IdempotencyKey")).isLeft)
    assert(ok(TableNames.of(Map("RunLedger" -> "t-run"))).of(Tables.QueryJob).isLeft)
  }

  test("attributes: declared once, keys and TTL included, nothing secret-looking") {
    Vector(
      Tables.QueryJob -> QueryJobRecord.Attributes,
      Tables.IdempotencyKey -> IdempotencyRecord.Attributes
    ).foreach { (t, attrs) =>
      assertEquals(attrs.distinct.size, attrs.size, t.id)
      assert(attrs.contains(t.partitionKey.name), t.id)
      assert(t.ttlAttribute.forall(attrs.contains), t.id)
      assert(attrs.contains(Tables.SchemaVersionAttr), t.id)
      attrs.foreach(a => assert(!RuntimeFields.secretLikeName(a), s"${t.id}.$a"))
    }
    assert(QueryJobRecord.Attributes.contains(Tables.Version))
    assert(!IdempotencyRecord.Attributes.contains(Tables.Version))
    // The name check itself is live.
    Vector("apiToken", "clientSecret", "password", "authorizationHeader", "bearer", "api_key")
      .foreach(n => assert(RuntimeFields.secretLikeName(n), n))
  }

  test("bounds: key values fit the DynamoDB key limit; the largest job item fits 400 KB") {
    assert(RuntimeFields.JobIdMaxBytes <= ServiceLimits.DynamoPartitionKeyBytes)
    assert(IdempotencyRecord.ScopedKeyMaxBytes <= ServiceLimits.DynamoPartitionKeyBytes)
    val longest = ok(
      IdempotencyRecord.scopedKey(
        "q" + "a" * (RuntimeFields.RouteIdMaxBytes - 1),
        "p" * RuntimeFields.PrincipalMaxBytes,
        "k" * IdempotencyRecord.ClientKeyMaxBytes
      )
    )
    assertEquals(TableNames.bytes(longest), IdempotencyRecord.ScopedKeyMaxBytes)
    assert(IdempotencyRecord.scopedKey(route, principal, "k" * 256).isLeft)
    assert(RuntimeFields.isJobId("job-" + "A" * 64) && !RuntimeFields.isJobId("job-" + "A" * 65))
    assertEquals(TableNames.bytes("job-" + "A" * 64), RuntimeFields.JobIdMaxBytes)

    // The largest SUCCEEDED item: the maximal inline answer and the longest identity fields.
    val big = "{\"a\":\"" + "x" * (QueryJobRecord.MaxAnswerRecordBytes - 8) + "\"}"
    assertEquals(big.getBytes(StandardCharsets.UTF_8).length, QueryJobRecord.MaxAnswerRecordBytes)
    val r0 = queued.record.copy(
      jobId = "job-" + "A" * 64,
      sessionId = "s" * 128,
      principal = "p" * 128,
      routeId = "q" + "a" * 63
    )
    val running = ok(QueryJobRecord.transition(r0, JobState.RUNNING, at(1), Some("R" * 64)))
    val done = ok(
      QueryJobRecord.transition(
        running.record,
        JobState.SUCCEEDED,
        at(2),
        result = Some(JobResult(Hashing.textHash(big), Some(bundle), Some(big)))
      )
    )
    assert(done.item.sizeBytes <= ServiceLimits.DynamoItemBytes, done.item.sizeBytes)
    val tooBig = big + " "
    refused(
      QueryJobRecord.transition(
        running.record,
        JobState.SUCCEEDED,
        at(2),
        result = Some(JobResult(Hashing.textHash(tooBig), None, Some(tooBig)))
      ),
      "resultRecord is longer than"
    )
  }

  // ---- QueryJob state machine -----------------------------------------------------------------

  test("JobState: the exact transition table; terminal states have no way out") {
    import JobState.*
    val expected = Map(
      QUEUED -> Set(RUNNING, FAILED, TIMED_OUT, CANCELLED),
      RUNNING -> Set(RUNNING, SUCCEEDED, FAILED, TIMED_OUT, CANCELLED)
    )
    for (from <- values; to <- values)
      assertEquals(
        canMove(from, to),
        expected.getOrElse(from, Set.empty).contains(to),
        s"$from->$to"
      )
    assertEquals(Terminal, Set(SUCCEEDED, FAILED, TIMED_OUT, CANCELLED))
    assertEquals(values.filter(_.terminal).toSet, Terminal)
    assert(!values.exists(canMove(_, QUEUED)), "QUEUED is never re-entered")
    assertEquals(fromName("RUNNING"), Some(RUNNING))
    Vector("running", " RUNNING", "", null, "DONE").foreach(n => assertEquals(fromName(n), None))
  }

  test("create: QUEUED at version 1 with IfAbsent; the item round-trips") {
    val w = queued
    assertEquals(w.condition, PutCondition.IfAbsent)
    assertEquals((w.record.state, w.record.version), (JobState.QUEUED, 1L))
    assertEquals(w.record.expiresAt, t0.getEpochSecond + hour)
    assertEquals(w.item.string(Tables.Status), Some("QUEUED"))
    assertEquals(w.item.long(Tables.Version), Some(1L))
    assertEquals(w.item.long(Tables.ExpiresAt), Some(t0.getEpochSecond + hour))
    assertEquals(w.item.string("createdAt"), Some("2026-11-15T10:00:00Z"))
    assertEquals(w.item.string(Tables.SchemaVersionAttr), Some(QueryJobRecord.SchemaVersion))
    assertEquals(ItemKey.of(Tables.QueryJob, w.item), Right(QueryJobRecord.key(jobId)))
    assertEquals(QueryJobRecord.fromItem(w.item), Right(w.record))
    Vector(0L, 59L, QueryJobRecord.MaxTtlSeconds + 1).foreach(ttl =>
      refused(
        QueryJobRecord.create(jobId, queryId, session, principal, route, digest, t0, ttl),
        "expiresAt - createdAt"
      )
    )
    refused(
      QueryJobRecord.create("job-x", queryId, session, principal, route, digest, t0, hour),
      "jobId"
    )
    refused(
      QueryJobRecord.create(jobId, "q-1", session, principal, route, digest, t0, hour),
      "queryId"
    )
    refused(
      QueryJobRecord.create(jobId, queryId, session, principal, route, "md5:00", t0, hour),
      "requestDigest"
    )
    refused(
      QueryJobRecord.create(jobId, queryId, session, "a b", route, digest, t0, hour),
      "principal"
    )
  }

  test("transitions: IfVersion on the current version, version + 1, timestamps, round trip") {
    val q = queued.record
    val r1 = ok(QueryJobRecord.transition(q, JobState.RUNNING, at(5), Some("PLANNING")))
    assertEquals(r1.condition, PutCondition.IfVersion(Tables.Version, 1L))
    assertEquals(
      (r1.record.version, r1.record.state, r1.record.stage),
      (2L, JobState.RUNNING, Some("PLANNING"))
    )
    assertEquals((r1.record.startedAt, r1.record.finishedAt), (Some(at(5)), None))
    val r2 =
      ok(QueryJobRecord.transition(r1.record, JobState.RUNNING, at(9), Some("CLAIM_VERIFICATION")))
    assertEquals(r2.condition, PutCondition.IfVersion(Tables.Version, 2L))
    assertEquals(r2.record.startedAt, Some(at(5)), "startedAt is set once")
    val res = JobResult(Hashing.textHash(answer), Some(bundle), Some(answer))
    val r3 =
      ok(QueryJobRecord.transition(r2.record, JobState.SUCCEEDED, at(12), result = Some(res)))
    assertEquals(r3.condition, PutCondition.IfVersion(Tables.Version, 3L))
    assertEquals(
      (r3.record.version, r3.record.finishedAt, r3.record.updatedAt),
      (4L, Some(at(12)), at(12))
    )
    assertEquals(r3.record.stage, Some("CLAIM_VERIFICATION"), "None keeps the stage")
    assertEquals(
      (r3.record.jobId, r3.record.createdAt, r3.record.expiresAt),
      (q.jobId, q.createdAt, q.expiresAt)
    )
    Vector(r1, r2, r3).foreach(w => assertEquals(QueryJobRecord.fromItem(w.item), Right(w.record)))
    assertEquals(r3.item.string("resultAnswerHash"), Some(res.answerHash))
    assertEquals(r3.item.string("resultBundleId"), Some(bundle))

    // Every terminal state is reachable and then frozen.
    val err = JobError("DOWNSTREAM_TIMEOUT", "the graph store did not answer within 5000 ms")
    val failed = ok(QueryJobRecord.transition(r1.record, JobState.FAILED, at(6), error = Some(err)))
    val timedOut = ok(QueryJobRecord.transition(q, JobState.TIMED_OUT, at(6), error = Some(err)))
    val cancelled = ok(QueryJobRecord.transition(q, JobState.CANCELLED, at(6)))
    assertEquals(timedOut.record.startedAt, None, "never started")
    assertEquals(failed.item.string("errorCode"), Some("DOWNSTREAM_TIMEOUT"))
    Vector(r3, failed, timedOut, cancelled).foreach { w =>
      assertEquals(QueryJobRecord.fromItem(w.item), Right(w.record))
      JobState.values.foreach(to =>
        refused(QueryJobRecord.transition(w.record, to, at(20)), "is terminal")
      )
    }
  }

  test("illegal transitions and contract breaks are refused with nothing to write") {
    val q = queued.record
    val run = ok(QueryJobRecord.transition(q, JobState.RUNNING, at(5), Some("PLANNING"))).record
    val res = Some(JobResult(Hashing.textHash(answer), None, None))
    val err = Some(JobError("MODEL_UNAVAILABLE", "the synthesis model is unavailable"))
    refused(QueryJobRecord.transition(q, JobState.QUEUED, at(1)), "QUEUED -> QUEUED")
    refused(QueryJobRecord.transition(q, JobState.SUCCEEDED, at(1), result = res), "not allowed")
    refused(QueryJobRecord.transition(run, JobState.QUEUED, at(6)), "not allowed")
    refused(QueryJobRecord.transition(run, JobState.RUNNING, at(6)), "must change the stage")
    refused(QueryJobRecord.transition(run, JobState.RUNNING, at(6), Some("PLANNING")), "stage")
    refused(QueryJobRecord.transition(run, JobState.SUCCEEDED, at(6)), "result is set exactly")
    refused(QueryJobRecord.transition(run, JobState.FAILED, at(6)), "carries an error")
    refused(QueryJobRecord.transition(run, JobState.TIMED_OUT, at(6)), "carries an error")
    refused(
      QueryJobRecord.transition(run, JobState.SUCCEEDED, at(6), error = err, result = res),
      "carries no error"
    )
    refused(
      QueryJobRecord.transition(run, JobState.FAILED, at(6), error = err, result = res),
      "result"
    )
    refused(QueryJobRecord.transition(run, JobState.RUNNING, at(6), Some("lower")), "stage must be")
    refused(QueryJobRecord.transition(run, JobState.CANCELLED, at(4)), "before updatedAt")
    refused(QueryJobRecord.transition(run, JobState.CANCELLED, at(hour)), "expired")
    refused(QueryJobRecord.transition(q, JobState.CANCELLED, at(hour + 1)), "expired")
    // A stored QUEUED item with a version above 1 is not a valid job.
    val forged = queued.item.copy(attributes =
      queued.item.attributes + (Tables.Version -> AttributeValue.num(2))
    )
    refused(QueryJobRecord.fromItem(forged), "version 1")
  }

  test("job errors: typed code, short single line, no stack trace, no secret") {
    val run =
      ok(QueryJobRecord.transition(queued.record, JobState.RUNNING, at(5), Some("PLANNING"))).record
    def failWith(e: JobError) =
      QueryJobRecord.transition(run, JobState.FAILED, at(6), error = Some(e))
    assert(failWith(JobError("GRAPH_UNAVAILABLE", "the graph store is unavailable")).isRight)
    refused(failWith(JobError("graph_unavailable", "x")), "errorCode")
    refused(failWith(JobError("", "x")), "errorCode")
    refused(failWith(JobError("E", " ")), "blank")
    refused(failWith(JobError("E", "x" * 513)), "longer than 512")
    refused(failWith(JobError("E", "line one\nline two")), "stack trace")
    refused(failWith(JobError("E", "boom\tat x")), "stack trace")
    refused(
      failWith(JobError("E", "at org.scholarchain.rag.Workflow.run(Workflow.scala:12)")),
      "stack trace"
    )
    refused(
      failWith(JobError("E", "java.net.SocketTimeoutException: read timed out")),
      "stack trace"
    )
    refused(failWith(JobError("E", "sent Bearer placeholder-value")), "secret")
    refused(failWith(JobError("E", "password=placeholder")), "secret")
    refused(failWith(JobError("E", "token: placeholder")), "secret")
    refused(failWith(JobError("E", "authorization: placeholder")), "secret")
    refused(
      failWith(JobError("E", "arn:aws:secretsmanager:eu-west-1:000000000000:secret:x")),
      "secret"
    )
  }

  test("job result link: answer hash, bundle ID, inline answer consistent") {
    val run =
      ok(QueryJobRecord.transition(queued.record, JobState.RUNNING, at(5), Some("PLANNING"))).record
    def done(r: JobResult) =
      QueryJobRecord.transition(run, JobState.SUCCEEDED, at(6), result = Some(r))
    assert(done(JobResult(Hashing.textHash(answer), None, None)).isRight, "abstention: no bundle")
    refused(done(JobResult("sha256:abc", None, None)), "resultAnswerHash")
    refused(done(JobResult(Hashing.textHash(answer), Some("eb-XYZ"), None)), "resultBundleId")
    refused(done(JobResult(otherDigest, None, Some(answer))), "does not hash")
    refused(done(JobResult(Hashing.textHash(""), None, Some(""))), "resultRecord is empty")
  }

  test("decoding: undeclared attributes, wrong types, other schema versions are refused") {
    val item = queued.item
    def withAttr(k: String, v: AttributeValue) = item.copy(attributes = item.attributes + (k -> v))
    refused(QueryJobRecord.fromItem(withAttr("apiToken", AttributeValue.S("x"))), "undeclared")
    refused(QueryJobRecord.fromItem(withAttr(Tables.Status, AttributeValue.S("DONE"))), "status")
    refused(QueryJobRecord.fromItem(withAttr(Tables.Version, AttributeValue.S("1"))), "version")
    refused(
      QueryJobRecord.fromItem(withAttr("createdAt", AttributeValue.S("yesterday"))),
      "ISO-8601"
    )
    refused(
      QueryJobRecord.fromItem(withAttr(Tables.SchemaVersionAttr, AttributeValue.S("query-job-v0"))),
      "schema"
    )
    refused(QueryJobRecord.fromItem(withAttr("errorCode", AttributeValue.S("E"))), "go together")
    refused(
      QueryJobRecord.fromItem(item.copy(attributes = item.attributes - "principal")),
      "principal"
    )
  }

  test("TTL read filter: an expired job reads as absent") {
    val item = queued.item
    val exp = t0.getEpochSecond + hour
    assertEquals(
      QueryJobRecord.liveFromItem(Some(item), at(hour - 1)).map(_.isDefined),
      Right(true)
    )
    assertEquals(QueryJobRecord.liveFromItem(Some(item), Instant.ofEpochSecond(exp)), Right(None))
    assertEquals(QueryJobRecord.liveFromItem(None, t0), Right(None))
  }

  test("races: a second IfAbsent create and a stale IfVersion move are both refused") {
    val store = new ConditionalMap(Tables.QueryJob)
    val w = queued
    assertEquals(store.put(w.item, w.condition), Right(ItemPutOutcome.Created))
    assert(store.put(w.item, w.condition).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
    val a = ok(QueryJobRecord.transition(w.record, JobState.RUNNING, at(1), Some("PLANNING")))
    val b = ok(QueryJobRecord.transition(w.record, JobState.CANCELLED, at(1)))
    assertEquals(store.put(a.item, a.condition), Right(ItemPutOutcome.Replaced))
    assert(store.put(b.item, b.condition).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
    val stored = ok(QueryJobRecord.fromItem(store.items.values.head))
    assertEquals(stored.state, JobState.RUNNING)
    // The loser re-reads and decides from the stored state.
    val b2 = ok(QueryJobRecord.transition(stored, JobState.CANCELLED, at(2)))
    assertEquals(store.put(b2.item, b2.condition), Right(ItemPutOutcome.Replaced))
  }

  // ---- IdempotencyKey -------------------------------------------------------------------------

  private val clientKey = "6f1d6c2e-8a51-4c8e-9b0e-1c2d3e4f5a6b"

  private def idem(
      digestOf: String = digest,
      mode: IdempotencyMode = IdempotencyMode.ASYNC,
      job: Option[String] = Some(jobId),
      ttl: Long = hour
  ) =
    IdempotencyRecord(
      route,
      principal,
      clientKey,
      digestOf,
      mode,
      queryId,
      session,
      job,
      t0,
      t0.getEpochSecond + ttl
    )

  test("scoped key: route, caller and client key; unambiguous and bounded") {
    assertEquals(
      IdempotencyRecord.scopedKey(route, principal, clientKey),
      Right(s"query.v1#api-client#$clientKey")
    )
    assertEquals(
      IdempotencyRecord.key(route, principal, clientKey).map(_.partition._1),
      Right("scopedKey")
    )
    val a = ok(IdempotencyRecord.scopedKey(route, principal, clientKey))
    val b = ok(IdempotencyRecord.scopedKey(route, "other-client", clientKey))
    val c = ok(IdempotencyRecord.scopedKey("jobs.v1", principal, clientKey))
    assertEquals(Set(a, b, c).size, 3, "scope separates callers and routes")
    Vector(
      ("query#v1", principal, clientKey),
      (route, "api#client", clientKey),
      (route, principal, "a#b"),
      (route, principal, "a b"),
      (route, principal, ""),
      (route, principal, null),
      ("Query.V1", principal, clientKey)
    ).foreach((r, p, k) => assert(IdempotencyRecord.scopedKey(r, p, k).isLeft, s"$r|$p|$k"))
    assert(IdempotencyRecord.isClientKey("YWJj+/=._~:-"))
  }

  test("idempotency record: IfAbsent create, TTL attribute present, round trip") {
    assertEquals(IdempotencyRecord.createCondition, PutCondition.IfAbsent)
    val r = idem()
    val item = ok(IdempotencyRecord.toItem(r))
    assertEquals(item.long(Tables.ExpiresAt), Some(t0.getEpochSecond + hour))
    assertEquals(item.string("scopedKey"), Some(s"$route#$principal#$clientKey"))
    assertEquals(item.string("mode"), Some("ASYNC"))
    assertEquals(item.string("jobId"), Some(jobId))
    assertEquals(
      ItemKey.of(Tables.IdempotencyKey, item),
      IdempotencyRecord.key(route, principal, clientKey)
    )
    assertEquals(IdempotencyRecord.fromItem(item), Right(r))
    val sync = idem(mode = IdempotencyMode.SYNC, job = None)
    assertEquals(IdempotencyRecord.toItem(sync).flatMap(IdempotencyRecord.fromItem), Right(sync))
    assertEquals(ok(IdempotencyRecord.toItem(sync)).attributes.get("jobId"), None)
    refused(IdempotencyRecord.toItem(idem(job = None)), "ASYNC record carries a jobId")
    refused(IdempotencyRecord.toItem(idem(job = Some("job-1"))), "jobId")
    refused(IdempotencyRecord.toItem(idem(digestOf = "sha256:XYZ")), "requestDigest")
    Vector(59L, IdempotencyRecord.MaxTtlSeconds + 1).foreach(t =>
      refused(IdempotencyRecord.toItem(idem(ttl = t)), "expiresAt - createdAt")
    )
    // The stored scoped key must match its parts.
    val moved = item.copy(attributes = item.attributes + ("scopedKey" -> AttributeValue.S("x#y#z")))
    refused(IdempotencyRecord.fromItem(moved), "scopedKey != its parts")
    refused(
      IdempotencyRecord.fromItem(
        item.copy(attributes = item.attributes + ("version" -> AttributeValue.num(1)))
      ),
      "undeclared"
    )
  }

  test("decide: absent, replay on the same digest, conflict on another, expired not purged") {
    val item = ok(IdempotencyRecord.toItem(idem()))
    def decide(stored: Option[Item], d: String, now: Instant) =
      IdempotencyRecord.decide(stored, route, principal, clientKey, d, now)
    assertEquals(decide(None, digest, t0), Right(IdempotencyDecision.Absent))
    assertEquals(decide(Some(item), digest, at(10)), Right(IdempotencyDecision.Replay(idem())))
    assertEquals(
      decide(Some(item), otherDigest, at(10)),
      Right(IdempotencyDecision.Conflict(idem()))
    )
    assertEquals(
      decide(Some(item), digest, at(hour - 1)),
      Right(IdempotencyDecision.Replay(idem()))
    )
    // expiresAt <= now: expired, whatever the digest; IfAbsent would be refused, so no create.
    assertEquals(
      decide(Some(item), digest, at(hour)),
      Right(IdempotencyDecision.ExpiredNotPurged(idem()))
    )
    assertEquals(
      decide(Some(item), otherDigest, at(hour + 5)),
      Right(IdempotencyDecision.ExpiredNotPurged(idem()))
    )
    // A stored item of another scope is never trusted; malformed requests are refused.
    refused(
      IdempotencyRecord.decide(Some(item), route, "other-client", clientKey, digest, t0),
      "not the item"
    )
    refused(decide(None, "sha256:abc", t0), "requestDigest")
    refused(IdempotencyRecord.decide(None, route, principal, "a#b", digest, t0), "Idempotency-Key")
  }

  test("races: the second IfAbsent create of one key is refused; the loser re-reads and replays") {
    val store = new ConditionalMap(Tables.IdempotencyKey)
    val first = ok(IdempotencyRecord.toItem(idem()))
    assertEquals(store.put(first, IdempotencyRecord.createCondition), Right(ItemPutOutcome.Created))
    val second =
      ok(IdempotencyRecord.toItem(idem().copy(queryId = "qry-0001731664800001ffffffffffffffff")))
    assert(
      store
        .put(second, IdempotencyRecord.createCondition)
        .left
        .exists(_.isInstanceOf[StorageError.ConditionFailed])
    )
    val stored = store.items.get(ok(IdempotencyRecord.key(route, principal, clientKey)))
    assertEquals(
      IdempotencyRecord.decide(stored, route, principal, clientKey, digest, at(1)),
      Right(IdempotencyDecision.Replay(idem()))
    )
  }

  test("job link: same query, request and caller; the key never outlives its job") {
    val job = queued.record
    assertEquals(IdempotencyRecord.jobLinkViolations(idem(), job), Vector.empty)
    assertEquals(
      IdempotencyRecord.jobLinkViolations(idem(job = None, mode = IdempotencyMode.SYNC), job),
      Vector.empty
    )
    assertEquals(
      IdempotencyRecord.jobLinkViolations(idem(ttl = hour + 1), job),
      Vector("the key outlives its job")
    )
    assertEquals(
      IdempotencyRecord.jobLinkViolations(idem(digestOf = otherDigest), job),
      Vector("requestDigest differs")
    )
    assertEquals(
      IdempotencyRecord.jobLinkViolations(idem(), job.copy(principal = "someone-else")),
      Vector("principal differs")
    )
    assertEquals(
      IdempotencyRecord.jobLinkViolations(idem(job = Some("job-ZZZZZZZZ")), job),
      Vector("jobId differs")
    )
  }
}
