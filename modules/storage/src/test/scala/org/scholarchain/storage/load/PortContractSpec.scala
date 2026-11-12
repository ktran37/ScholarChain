package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** The port contracts, shown on the fakes: conditional writes, limits, retry. */
class PortContractSpec extends FunSuite {

  private val ledger = physical(Tables.RunLedger)
  private def ledgerItem(step: String, version: Long, hash: String = "h") =
    Item(
      Map(
        "runId" -> AttributeValue.S(RunId),
        "step" -> AttributeValue.S(step),
        Tables.Version -> AttributeValue.num(version),
        Tables.ContentHash -> AttributeValue.S(hash)
      )
    )

  // ---- retry -----------------------------------------------------------------------------------

  test("retry: bounded attempts, exponential delays capped, only transient errors retried") {
    val p = RetryPolicy.of(5, 100, 300).toOption.get
    assertEquals((1 to 5).map(p.delayBefore).toVector, Vector(0L, 100L, 200L, 300L, 300L))
    assertEquals(p.maxTotalDelayMillis, 900L)
    val s = new RecordingSleeper
    var n = 0
    val a = Retry.run(p, s) {
      n += 1; Left(StorageError.Transient("op", "throttled")): Either[StorageError, Int]
    }
    assertEquals(a.attempts, 5)
    assertEquals(n, 5)
    assertEquals(s.slept, Vector(100L, 200L, 300L, 300L))
    var m = 0
    val b = Retry.run(p, s) { m += 1; Left(StorageError.Invalid("bad")): Either[StorageError, Int] }
    assertEquals((b.attempts, m), (1, 1))
    var k = 0
    val c = Retry.run(p, s) {
      k += 1; if (k < 3) Left(StorageError.Transient("op", "x")) else Right(k)
    }
    assertEquals(c.result, Right(3))
    assertEquals(c.retries, 2)
    assert(RetryPolicy.of(0, 1, 1).isLeft)
    assert(RetryPolicy.of(11, 1, 1).isLeft)
    assert(RetryPolicy.of(3, 10, 5).isLeft)
    assertEquals(RetryPolicy.Default.maxTotalDelayMillis, 1500L)
  }

  // ---- DynamoDB conditional writes --------------------------------------------------------------

  test("DynamoDB IfAbsent: the first put creates, a second is refused and changes nothing") {
    val f = fakes()
    assertEquals(
      f.tables.put(ledger, ledgerItem("s", 1), PutCondition.IfAbsent),
      Right(ItemPutOutcome.Created)
    )
    val again = f.tables.put(ledger, ledgerItem("s", 1, "other"), PutCondition.IfAbsent)
    assert(again.left.exists(_.isInstanceOf[StorageError.ConditionFailed]), again)
    assertEquals(f.tables.items(ledger).map(_.string(Tables.ContentHash)), Vector(Some("h")))
    assertEquals(f.tables.mutations, 1)
  }

  test(
    "DynamoDB IfAbsentOrEqual: an identical item is Unchanged, a different one refused, never overwritten"
  ) {
    val f = fakes()
    val t = physical(Tables.EvidenceBundle)
    def bundle(h: String) = Item(
      Map("bundleId" -> AttributeValue.S("eb-0123"), Tables.ContentHash -> AttributeValue.S(h))
    )
    assertEquals(
      f.tables.put(t, bundle("sha256:a"), PutCondition.IfAbsentOrEqual(Tables.ContentHash)),
      Right(ItemPutOutcome.Created)
    )
    assertEquals(
      f.tables.put(t, bundle("sha256:a"), PutCondition.IfAbsentOrEqual(Tables.ContentHash)),
      Right(ItemPutOutcome.Unchanged)
    )
    assert(
      f.tables.put(t, bundle("sha256:b"), PutCondition.IfAbsentOrEqual(Tables.ContentHash)).isLeft
    )
    assertEquals(f.tables.items(t).flatMap(_.string(Tables.ContentHash)), Vector("sha256:a"))
    assertEquals(f.tables.mutations, 1)
  }

  test("DynamoDB IfVersion: a state change needs the expected version and writes version + 1") {
    val f = fakes()
    f.tables.put(ledger, ledgerItem("s", 1), PutCondition.IfAbsent)
    assertEquals(
      f.tables.put(ledger, ledgerItem("s", 2, "x"), PutCondition.IfVersion(Tables.Version, 1)),
      Right(ItemPutOutcome.Replaced)
    )
    assert(
      f.tables
        .put(ledger, ledgerItem("s", 2, "y"), PutCondition.IfVersion(Tables.Version, 1))
        .isLeft,
      "stale version"
    )
    assert(
      f.tables
        .put(ledger, ledgerItem("s", 5, "y"), PutCondition.IfVersion(Tables.Version, 2))
        .isLeft,
      "skipped version"
    )
    assert(
      f.tables.put(ledger, ledgerItem("t", 2), PutCondition.IfVersion(Tables.Version, 1)).isLeft,
      "absent item"
    )
    assertEquals(
      f.tables
        .items(ledger)
        .find(_.string("step").contains("s"))
        .flatMap(_.string(Tables.ContentHash)),
      Some("x")
    )
  }

  test(
    "RunLedger: create, change once per version, COMPLETED is terminal, the same state writes nothing"
  ) {
    val f = fakes()
    val l = new RunLedger(f.tables, ledger, () => Now, RetryPolicy.Default, new RecordingSleeper)
    assertEquals(l.record(RunId, "s", RunLedger.Started, "sha256:m", "").map(_._2), Right(true))
    assertEquals(l.record(RunId, "s", RunLedger.Started, "sha256:m", "").map(_._2), Right(false))
    assertEquals(
      l.record(RunId, "s", RunLedger.Completed, "sha256:m", "done")
        .map(x => (x._1.version, x._2)),
      Right((2L, true))
    )
    assertEquals(
      l.record(RunId, "s", RunLedger.Completed, "sha256:m", "other detail").map(_._2),
      Right(false)
    )
    assert(l.record(RunId, "s", RunLedger.Completed, "sha256:other", "").isLeft)
    assert(l.record(RunId, "s", RunLedger.Started, "sha256:other", "").isLeft)
    assertEquals(f.tables.mutations, 2)
  }

  // ---- RunLedger lease (review round 8 finding 4) ----------------------------------------------

  test("RunLedger lease: one holder; another loader is refused until the lease expires") {
    val f = fakes()
    var now = Now
    val l = new RunLedger(f.tables, ledger, () => now, RetryPolicy.Default, new RecordingSleeper)
    val a = l.acquire(RunId, "sha256:m", "loader-a", 600).fold(r => fail(r.toString), identity)
    assertEquals(
      (a.version, a.leaseOwner, a.leaseExpiresAt),
      (1L, Some("loader-a"), Some(Now.getEpochSecond + 600))
    )
    val held = l.acquire(RunId, "sha256:m", "loader-b", 600)
    assertEquals(held.left.map(_.code), Left(RefusalCode.LOAD_IN_PROGRESS_ELSEWHERE))
    // The holder renews; b still waits.
    val a2 = l.renew(a, 600).fold(r => fail(r.toString), identity)
    assertEquals(a2.version, 2L)
    now = Now.plusSeconds(599)
    assert(l.acquire(RunId, "sha256:m", "loader-b", 600).isLeft)
    // Expired: b takes over with IfVersion, and a's next renewal or release fails (LEASE_LOST).
    now = Now.plusSeconds(601)
    val b = l.acquire(RunId, "sha256:m", "loader-b", 600).fold(r => fail(r.toString), identity)
    assertEquals((b.version, b.leaseOwner), (3L, Some("loader-b")))
    assertEquals(l.renew(a2, 600).left.map(_.code), Left(RefusalCode.LEASE_LOST))
    assertEquals(
      l.release(a2, RunLedger.Partial, "").left.map(_.code),
      Left(RefusalCode.LEASE_LOST)
    )
    // b releases: the lease attributes are gone and anyone may take the next lease.
    val done = l.release(b, RunLedger.Partial, "open").fold(r => fail(r.toString), identity)
    assertEquals(
      (done.status, done.leaseOwner, done.leaseExpiresAt),
      (RunLedger.Partial, None, None)
    )
    val stored = f.tables.items(ledger).find(_.string("step").contains("run")).get
    assertEquals(stored.string(RunLedger.LeaseOwner), None)
    assert(l.acquire(RunId, "sha256:m", "loader-a", 600).isRight)
  }

  test("RunLedger lease: losing the IfAbsent race is a refusal, not a silent continue") {
    val f = fakes()
    val l = new RunLedger(f.tables, ledger, () => Now, RetryPolicy.Default, new RecordingSleeper)
    var raced = false
    f.tables.beforePut = (t, i) =>
      if (!raced && t == ledger && i.string("step").contains(RunLedger.RunStep)) {
        raced = true
        f.tables.seed(
          ledger,
          i.copy(attributes = i.attributes.updated(RunLedger.LeaseOwner, AttributeValue.S("other")))
        )
      }
    assertEquals(
      l.acquire(RunId, "sha256:m", "me", 600).left.map(_.code),
      Left(RefusalCode.LOAD_IN_PROGRESS_ELSEWHERE)
    )
  }

  test("KeyValueStore contract: reads are strongly consistent (stated) and see the last write") {
    val f = fakes()
    f.tables.put(ledger, ledgerItem("s", 1), PutCondition.IfAbsent)
    val key = ItemKey("runId" -> AttributeValue.S(RunId), Some("step" -> AttributeValue.S("s")))
    assertEquals(f.tables.get(ledger, key).map(_.flatMap(_.long(Tables.Version))), Right(Some(1L)))
    f.tables.put(ledger, ledgerItem("s", 2), PutCondition.IfVersion(Tables.Version, 1))
    assertEquals(f.tables.get(ledger, key).map(_.flatMap(_.long(Tables.Version))), Right(Some(2L)))
    assertEquals(
      f.tables.batchGet(ledger, Vector(key)).map(_.items.flatMap(_.long(Tables.Version))),
      Right(Vector(2L))
    )
  }

  test(
    "DynamoDB limits: 25 items per batch write, 100 keys per batch get, 400 KB items, key lengths"
  ) {
    val f = fakes()
    val t = Tables.loaderTable("affiliation-edges").get
    val name = physical(t)
    def item(i: Int, pad: Int = 0) = Item(
      Map(
        "edgeId" -> AttributeValue.S(s"ge-v1:$i"),
        Tables.RunKey -> AttributeValue.S(RunId),
        Tables.Record -> AttributeValue.S("x" * pad)
      )
    )
    assert(
      f.tables
        .batchPut(name, (1 to 26).map(item(_)).toVector)
        .left
        .exists(_.isInstanceOf[StorageError.LimitExceeded])
    )
    assert(f.tables.batchPut(name, (1 to 25).map(item(_)).toVector).isRight)
    assert(f.tables.batchPut(name, Vector(item(1), item(1))).isLeft, "duplicate keys in one batch")
    assert(
      f.tables
        .batchPut(name, Vector(item(99, 400 * 1024)))
        .left
        .exists(_.isInstanceOf[StorageError.LimitExceeded])
    )
    val keys = (1 to 101).map(i => ItemKey.of(t, item(i)).toOption.get).toVector
    assert(f.tables.batchGet(name, keys).isLeft)
    assertEquals(f.tables.batchGet(name, keys.take(100)).map(_.items.size), Right(25))
    val longKey =
      Item(Map("edgeId" -> AttributeValue.S("k" * 2049), Tables.RunKey -> AttributeValue.S(RunId)))
    assert(f.tables.batchPut(name, Vector(longKey)).isLeft)
    val longSort =
      Item(Map("edgeId" -> AttributeValue.S("k"), Tables.RunKey -> AttributeValue.S("r" * 1025)))
    assert(f.tables.put(name, longSort, PutCondition.IfAbsent).isLeft)
    val emptyKey =
      Item(Map("edgeId" -> AttributeValue.S(""), Tables.RunKey -> AttributeValue.S(RunId)))
    assert(f.tables.put(name, emptyKey, PutCondition.IfAbsent).isLeft)
  }

  // ---- S3 ---------------------------------------------------------------------------------------

  test("ObjectStore: create-only puts, sha256 checked, paged listing") {
    val f = fakes()
    val k = ObjectKey.of("b", "a/x").toOption.get
    val b = bytes("hello")
    val meta = ObjectMeta(RunFiles.sha256(b), b.length.toLong)
    assertEquals(f.objects.putIfAbsent(k, b, meta), Right(PutOutcome.Created))
    assertEquals(f.objects.putIfAbsent(k, b, meta), Right(PutOutcome.Unchanged))
    val other = bytes("other")
    assert(
      f.objects
        .putIfAbsent(k, other, ObjectMeta(RunFiles.sha256(other), other.length.toLong))
        .isLeft
    )
    assert(
      f.objects.putIfAbsent(ObjectKey.of("b", "a/y").toOption.get, other, meta).isLeft,
      "wrong sha256"
    )
    assertEquals(f.objects.get(k).map(o => text(o.bytes)), Right("hello"))
    assert(
      f.objects
        .get(ObjectKey.of("b", "none").toOption.get)
        .left
        .exists(_.isInstanceOf[StorageError.NotFound])
    )
    (1 to 5).foreach(i => f.objects.seed("b", s"p/$i", bytes(i.toString)))
    val s = new RecordingSleeper
    assertEquals(
      RunFiles.listAll(f.objects, "b", "p/", 2, 10, RetryPolicy.Default, s).map(_.map(_.key)),
      Right((1 to 5).map(i => s"p/$i").toVector)
    )
    assert(
      RunFiles.listAll(f.objects, "b", "p/", 2, 2, RetryPolicy.Default, s).isLeft,
      "bounded number of pages"
    )
    f.objects.failNext("list", 2, StorageError.Transient("list", "503"))
    assertEquals(
      RunFiles.listAll(f.objects, "b", "p/", 2, 10, RetryPolicy.Default, s).map(_.size),
      Right(5)
    )
  }

  // ---- S3 Vectors -------------------------------------------------------------------------------

  test(
    "VectorIndex: 500 per put, 100 per get, dimension, metadata limits, filterable-only filters"
  ) {
    val f = fakes()
    val name = IndexNames.researchers
    def v(
        i: Int,
        meta: Map[String, MetadataValue] =
          Map("documentType" -> MetadataValue.Str("researcher-profile"))
    ) =
      VectorRecord(s"$RunId/k$i", Vector.fill(Dimension)(0.5f), meta)
    assert(f.vectors.putBatch(name, (1 to 501).map(v(_)).toVector).isLeft)
    assert(f.vectors.putBatch(name, (1 to 500).map(v(_)).toVector).isRight)
    assert(f.vectors.get(name, (1 to 101).map(i => s"$RunId/k$i").toVector).isLeft)
    assertEquals(
      f.vectors.get(name, (1 to 100).map(i => s"$RunId/k$i").toVector).map(_.size),
      Right(100)
    )
    assert(
      f.vectors.putBatch(name, Vector(VectorRecord("x", Vector(1f), Map.empty))).isLeft,
      "dimension"
    )
    assert(f.vectors.putBatch(name, Vector(v(1), v(1))).isLeft, "duplicate keys")
    assert(
      f.vectors.putBatch(name, Vector(v(9, Map("textRef" -> MetadataValue.Str("t" * 300))))).isLeft,
      "long text"
    )
    assert(
      f.vectors
        .query(name, Vector.fill(Dimension)(0.5f), 3, Some(MetadataFilter.Exists("textRef")))
        .isLeft,
      "non-filterable"
    )
    val hits = f.vectors.query(
      name,
      Vector.fill(Dimension)(0.5f),
      3,
      Some(MetadataFilter.Eq("documentType", MetadataValue.Str("researcher-profile")))
    )
    assertEquals(hits.map(_.size), Right(3))
  }

  test(
    "GraphBulkLoader fake refuses what Neptune would refuse; GraphQuery runs only parameterized reads"
  ) {
    val f = fakes()
    val folder = ObjectKey.of("test-graph", "graph/neptune-load/x/nodes/").toOption.get
    val req = NeptuneLoad.request(settings(), folder, LoadMode.NEW, Vector.empty)
    assert(f.graph.submit(req.copy(format = "csv")).isLeft)
    assert(f.graph.submit(req.copy(source = "/local/path")).isLeft)
    assert(f.graph.submit(req.copy(dependencies = Vector("load-9999"))).isLeft)
    assert(f.graph.submit(req.copy(mode = LoadMode.RESUME)).isLeft, "RESUME needs an earlier load")
    assertEquals(f.graph.submit(req), Right("load-0001"))
    assertEquals(f.graph.status("load-0001").map(_.state), Right(GraphLoadState.COMPLETED))
    assert(f.graph.status("load-0042").left.exists(_.isInstanceOf[StorageError.NotFound]))
    val g = new org.scholarchain.storage.fake.InMemoryGraphQuery(_ =>
      Vector.fill(5)(Map("b" -> GraphValue.GString("x")))
    )
    val q = ParameterizedQuery
      .of("MATCH (a {`~id`: $id})--(b) RETURN b", Map("id" -> GraphValue.GString("orcid:1")), 2)
      .toOption
      .get
    assertEquals(g.run(q).map(_.size), Right(2))
  }

  test("GraphBulkLoader fake: job states, dependencies, and NEW / RESUME / AUTO source semantics") {
    val f = fakes()
    val folder = ObjectKey.of("test-graph", "graph/neptune-load/x/nodes/t/").toOption.get
    f.objects.seed("test-graph", "graph/neptune-load/x/nodes/t/A/part-0.csv", bytes("a"))
    val req = NeptuneLoad.request(settings(), folder, LoadMode.NEW, Vector.empty)
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val id1 = f.graph.submit(req).toOption.get
    assertEquals(f.graph.status(id1).map(_.state), Right(GraphLoadState.IN_PROGRESS))
    assertEquals(f.graph.loaded, Set.empty[String])
    // A dependent job waits QUEUED, then fails when its dependency fails.
    val other = ObjectKey.of("test-graph", "graph/neptune-load/x/relationships/t/").toOption.get
    f.objects.seed("test-graph", "graph/neptune-load/x/relationships/t/R/part-0.csv", bytes("r"))
    val id2 =
      f.graph.submit(NeptuneLoad.request(settings(), other, LoadMode.NEW, Vector(id1))).toOption.get
    assertEquals(f.graph.status(id2).map(_.state), Right(GraphLoadState.QUEUED))
    f.graph.fail(id1)
    assertEquals(f.graph.status(id2).map(_.state), Right(GraphLoadState.FAILED))
    assertEquals(
      f.graph.status(id2).map(_.errors),
      Right(Vector("LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED"))
    )
    // RESUME of the failed source processes its failed files; a file added later is not picked up.
    f.objects.seed("test-graph", "graph/neptune-load/x/nodes/t/B/part-0.csv", bytes("b"))
    f.graph.initialState = GraphLoadState.COMPLETED
    val id3 = f.graph.submit(req.copy(mode = LoadMode.RESUME)).toOption.get
    assertEquals(f.graph.status(id3).map(_.state), Right(GraphLoadState.COMPLETED))
    assertEquals(f.graph.loaded, Set("s3://test-graph/graph/neptune-load/x/nodes/t/A/part-0.csv"))
    // AUTO on a source loaded before resumes it: nothing failed, so nothing (B is never loaded).
    val id4 = f.graph.submit(req.copy(mode = LoadMode.AUTO)).toOption.get
    assertEquals(f.graph.filesOf(id4), Set.empty[String])
    // NEW loads every file of the folder.
    val id5 = f.graph.submit(req).toOption.get
    assertEquals(f.graph.filesOf(id5).size, 2)
    f.graph.failNextLoads(1)
    val id6 = f.graph.submit(req).toOption.get
    assertEquals(f.graph.status(id6).map(_.state), Right(GraphLoadState.FAILED))
  }
}
