package org.scholarchain.adversarial.storage

import org.scholarchain.core.*
import org.scholarchain.spark.SparkSuite
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P7Kit.*

/** P7-WO-06 items 5 and 7, across two loaders (distinct loader IDs) sharing one set of fakes.
  *
  * Runs used (each a Spark output; snapshots order them, `RunOrder`):
  *   - N: the P7 fixture export, snapshot-2026-11-10 (`P7Export`);
  *   - O: the real Spark sample run-9e35908d..., snapshot-2026-11-05 (older than N);
  *   - M: O's files filed under snapshot-2026-11-20 (newer than N), a TEST-input relabel;
  *   - S: O's files filed under snapshot-2026-11-10 (same snapshot as N, another run).
  *
  * Interleavings are made deterministic by running the second loader from INSIDE a port call of the
  * first one (a hooked Neptune submit or a hooked DynamoDB put), so the second load sees the exact
  * state the first one holds at that point.
  */
class P7LoaderContentionSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private lazy val x: SparkExport = P7Export.get(this)
  private def N = x.run
  private def O = RealSample.run
  private lazy val M = RealSample.run.relabel("snapshot-2026-11-20")
  private lazy val S = RealSample.run.relabel("snapshot-2026-11-10")
  private val Lease = TestKit.settings().leaseSeconds

  /** Fakes holding N and `other` (with both enrichment sources). */
  private def fakesWith(other: RunFixture*): TestKit.Fakes = {
    val f = x.seeded()
    other.foreach(_.seed(f))
    RealSample.enrichment.seed(f)
    f
  }

  private def inputsOf(r: RunFixture): LoadInputs =
    if (r.runId == N.runId) x.inputs else RealSample.inputs

  /** A Neptune bulk loader that runs `hook` once, before the first submit it sees (or throws). */
  private final class HookedGraph(inner: GraphBulkLoader) extends GraphBulkLoader {
    var hook: Option[GraphLoadRequest => Unit] = None
    var crash: Boolean = false
    def submit(request: GraphLoadRequest): Either[StorageError, String] = {
      if (crash) {
        crash = false; throw new IllegalStateException("loader process died during submit")
      }
      val h = hook
      hook = None
      h.foreach(_(request))
      inner.submit(request)
    }
    def status(loadId: String): Either[StorageError, GraphLoadStatus] = inner.status(loadId)
  }

  private def loader(
      f: TestKit.Fakes,
      id: String,
      g: GraphBulkLoader,
      now: java.time.Instant = TestKit.Now
  ) =
    loaderOf(f, id = id, now = now, ports = Some(f.ports.copy(graph = g)))

  private def complete(f: TestKit.Fakes, r: RunFixture, id: String = "adv-loader-1"): LoadReport = {
    val rep = loaderOf(f, id = id).load(r.location, inputsOf(r))
    assertEquals(
      rep.status,
      RunStatus.COMPLETED,
      s"${r.runId}: ${rep.refusal} ${rep.entries.filter(e => e.status != EntryStatus.NOT_SELECTED && e.status != EntryStatus.LOADED).map(e => (e.name, e.status, e.detail))}"
    )
    rep
  }

  private def runItems(f: TestKit.Fakes, runId: String): Vector[Item] =
    Tables.loaderTables
      .flatMap(t => f.tables.items(TestKit.physical(t)))
      .filter(_.string(Tables.RunIdAttr).contains(runId))

  // ---- 5. conditional writes across two loaders ------------------------------------------------

  test(
    "5. run lease: a second loader on the SAME run while the first holds it writes nothing (LOAD_IN_PROGRESS_ELSEWHERE)"
  ) {
    val f = fakesWith()
    val g = new HookedGraph(f.graph)
    var seen: Option[(LoadReport, Boolean)] = None
    g.hook = Some { _ =>
      val before = stateOf(f)
      val r2 = loader(f, "adv-loader-2", g).load(N.location, x.inputs)
      seen = Some((r2, stateOf(f) == before))
    }
    val r1 = loader(f, "adv-loader-1", g).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.COMPLETED)
    val (r2, untouched) = seen.get
    assertEquals(
      (r2.status, refusalCode(r2)),
      (RunStatus.REFUSED, Some("LOAD_IN_PROGRESS_ELSEWHERE")),
      r2.refusal
    )
    assert(r2.refusal.exists(_.contains("adv-loader-1")), r2.refusal)
    assert(untouched, "the refused loader wrote something")
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "5. graph-writer lease: a NEWER run started during the first run's Neptune phase writes nothing to the graph"
  ) {
    val f = fakesWith(M)
    val g = new HookedGraph(f.graph)
    var seen: Option[(LoadReport, Int, Option[String])] = None
    g.hook = Some { _ =>
      val requests = f.graph.requests.size
      val r2 = loader(f, "adv-loader-2", g).load(M.location, RealSample.inputs)
      seen = Some((r2, f.graph.requests.size - requests, highWater(f)))
    }
    val r1 = loader(f, "adv-loader-1", g).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.COMPLETED)
    val (r2, newRequests, mark) = seen.get
    assertNotEquals(r2.status, RunStatus.COMPLETED)
    assert(r2.refusal.exists(_.contains("graph-writer lease is held by adv-loader-1")), r2.refusal)
    assertEquals(newRequests, 0)
    assertEquals(mark, Some(N.runId), "the high-water mark moved while N held the lease")
    assertEquals(staged(f, M.runId), Vector.empty)
    assertEquals(
      runItems(f, M.runId),
      Vector.empty,
      "run-scoped items written while the graph lease was busy"
    )
    assertEquals(ledgerStatus(f, M.runId, RunLedger.RunStep), Some(RunLedger.Partial))
    assertEquals(
      ledger(f, M.runId, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)),
      None
    )
    assertEquals(activeRun(f), Some(N.runId))
    // once N is done, the newer run loads, moves the mark and becomes active
    complete(f, M, "adv-loader-2")
    assertEquals((highWater(f), activeRun(f)), (Some(M.runId), Some(M.runId)))
  }

  test(
    "5. an OLDER run after a newer high-water mark is refused before any write (RUN_NOT_NEWER_THAN_GRAPH)"
  ) {
    val f = fakesWith(O)
    complete(f, N)
    val before = stateOf(f)
    val r = loaderOf(f, id = "adv-loader-2").load(O.location, RealSample.inputs)
    assertEquals(
      (r.status, refusalCode(r)),
      (RunStatus.REFUSED, Some("RUN_NOT_NEWER_THAN_GRAPH")),
      r.refusal
    )
    assert(r.refusal.exists(_.contains("is older than")), r.refusal)
    assertEquals(stateOf(f), before)
    assertEquals(runItems(f, O.runId), Vector.empty)
  }

  test("5. a different run of the SAME snapshot is refused (cannot be ordered), nothing written") {
    val f = fakesWith(S)
    complete(f, N)
    val before = stateOf(f)
    val r = loaderOf(f, id = "adv-loader-2").load(S.location, RealSample.inputs)
    assertEquals(
      (r.status, refusalCode(r)),
      (RunStatus.REFUSED, Some("RUN_NOT_NEWER_THAN_GRAPH")),
      r.refusal
    )
    assert(r.refusal.exists(_.contains("same snapshot")), r.refusal)
    assertEquals(stateOf(f), before)
  }

  test("5. the active pointer never moves back: reloading an older COMPLETED run writes nothing") {
    val f = fakesWith(O)
    complete(f, O)
    assertEquals(activeRun(f), Some(O.runId))
    complete(f, N)
    assertEquals((activeRun(f), highWater(f)), (Some(N.runId), Some(N.runId)))
    val before = stateOf(f)
    val again = loaderOf(f, id = "adv-loader-2").load(O.location, RealSample.inputs)
    assertEquals(again.status, RunStatus.ALREADY_LOADED)
    assertEquals(again.activation.map(_.status), Some(ActivationStatus.NOT_ACTIVATED))
    assertEquals(stateOf(f), before)
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "5. an older PARTIAL run resumed after a newer run started writing the graph is refused, even for its tables"
  ) {
    val f = fakesWith(O)
    val p1 = loaderOf(f).load(O.location, LoadInputs(None, Some(TestKit.enrichmentSource)))
    assertEquals(p1.status, RunStatus.PARTIAL) // vectors deferred
    assertEquals(highWater(f), Some(O.runId))
    complete(f, N)
    val before = stateOf(f)
    val p2 = loaderOf(f).load(O.location, RealSample.inputs)
    assertEquals(
      (p2.status, refusalCode(p2)),
      (RunStatus.REFUSED, Some("RUN_NOT_NEWER_THAN_GRAPH"))
    )
    assertEquals(stateOf(f), before)
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "5. activation race: a newer run activated while the older one writes its pointer; the pointer stays on the newer run"
  ) {
    val f = fakesWith(M)
    val registry = TestKit.physical(Tables.ArtifactRegistry)
    var fired = false
    var inner: Option[LoadReport] = None
    f.tables.beforePut = (table, item) =>
      if (
        !fired && table == registry && item.string("artifactType").contains(Tables.ActiveType) &&
        item.string(Tables.RunIdAttr).contains(N.runId)
      ) {
        fired = true
        inner = Some(loaderOf(f, id = "adv-loader-2").load(M.location, RealSample.inputs))
      }
    val r1 = loaderOf(f, id = "adv-loader-1").load(N.location, x.inputs)
    assert(fired)
    assertEquals(inner.map(_.status), Some(RunStatus.COMPLETED), inner.flatMap(_.refusal))
    assertEquals(inner.flatMap(_.activation).map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(r1.status, RunStatus.COMPLETED)
    assertEquals(r1.activation.map(_.status), Some(ActivationStatus.NOT_ACTIVATED), r1.activation)
    assertEquals(activeRun(f), Some(M.runId))
    assertEquals(TestKit.activeItem(f).flatMap(_.long(Tables.Version)), Some(1L))
  }

  test(
    "5. a conflicting DynamoDB item already stored under a loader key is never overwritten; the run stays PARTIAL"
  ) {
    val f = fakesWith()
    val support = TestKit.physical(Tables.loaderTable("edge-support").get)
    val line = N.jsonl("edge-support").head
    val rec = readJson[EdgeSupportRecord](line)
    // another writer's item under the same key: other bytes, so another content hash
    val foreign = line + " "
    val seededItem = Item(
      Map(
        "edgeId" -> AttributeValue.S(rec.edgeId),
        Tables.RunKey -> AttributeValue.S(s"${N.runId}#${rec.workId}"),
        Tables.Record -> AttributeValue.S(foreign),
        Tables.ContentHash -> AttributeValue.S(Hashing.textHash(foreign)),
        Tables.SchemaVersionAttr -> AttributeValue.S(N.jsonlEntry("edge-support").schemaVersion),
        Tables.RunIdAttr -> AttributeValue.S(N.runId)
      )
    )
    f.tables.seed(support, seededItem)
    val r1 = loaderOf(f).load(N.location, x.inputs)
    val e = entryOf(r1, LoadTarget.DYNAMODB, "edge-support", OutputFormat.JSON_LINES)
    assertEquals(e.status, EntryStatus.FAILED, e.toString)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(activeRun(f), None)
    // a second loader retries the entry and is refused the same way; the item is unchanged
    val r2 = loaderOf(f, id = "adv-loader-2").load(N.location, x.inputs)
    assertEquals(
      entryOf(r2, LoadTarget.DYNAMODB, "edge-support", OutputFormat.JSON_LINES).status,
      EntryStatus.FAILED
    )
    assertEquals(
      f.tables
        .items(support)
        .find(i =>
          i.string("edgeId").contains(rec.edgeId) && i.string(Tables.RunKey) == seededItem
            .string(Tables.RunKey)
        ),
      Some(seededItem)
    )
    assertEquals(activeRun(f), None)
  }

  test(
    "5. crash holding both leases: blocked until the lease expires, then another loader takes over and completes"
  ) {
    val f = fakesWith(M)
    val g = new HookedGraph(f.graph)
    g.crash = true
    intercept[IllegalStateException](loader(f, "adv-loader-1", g).load(N.location, x.inputs))
    assertEquals(
      ledger(f, N.runId, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)),
      Some("adv-loader-1")
    )
    assertEquals(
      TestKit.graphWriterItem(f).flatMap(_.string(Tables.LeaseOwnerAttr)),
      Some("adv-loader-1")
    )
    // before expiry: the same run is refused, the newer run gets nothing into the graph
    val before = stateOf(f)
    val sameRun = loaderOf(f, id = "adv-loader-2").load(N.location, x.inputs)
    assertEquals(refusalCode(sameRun), Some("LOAD_IN_PROGRESS_ELSEWHERE"))
    assertEquals(stateOf(f), before)
    val newer = loaderOf(f, id = "adv-loader-2").load(M.location, RealSample.inputs)
    assertNotEquals(newer.status, RunStatus.COMPLETED)
    assertEquals((f.graph.requests.size, highWater(f)), (0, Some(N.runId)))
    // after expiry: adv-loader-2 takes over N and completes it; then M
    val later = TestKit.Now.plusSeconds(Lease + 1)
    val taken = loaderOf(f, id = "adv-loader-2", now = later).load(N.location, x.inputs)
    assertEquals(taken.status, RunStatus.COMPLETED, taken.refusal)
    assertEquals(f.graph.loaded, stagedUris(f, N.runId))
    // the crashed loader comes back with its old clock: its lease is gone, it writes nothing
    val back = stateOf(f)
    val zombie = loaderOf(f, id = "adv-loader-1").load(N.location, x.inputs)
    assertEquals(zombie.status, RunStatus.ALREADY_LOADED)
    assertEquals(stateOf(f), back)
    val m = loaderOf(f, id = "adv-loader-2", now = later).load(M.location, RealSample.inputs)
    assertEquals(m.status, RunStatus.COMPLETED, m.refusal)
    assertEquals(activeRun(f), Some(M.runId))
  }

  // ---- 7. Neptune failure path -----------------------------------------------------------------

  /** Fails the next `times` starts of loads whose source is of `kind`; optionally, before a RESUME
    * submit, marks `commit` files of the previous failed job as loaded (a partly committed FAILED
    * load, as real Neptune may leave it).
    */
  private final class FailingKind(
      inner: org.scholarchain.storage.fake.RecordingGraphBulkLoader,
      kind: String,
      var times: Int,
      commit: Int = 0
  ) extends GraphBulkLoader {
    var committed: Set[String] = Set.empty
    def submit(request: GraphLoadRequest): Either[StorageError, String] = {
      if (request.source.contains(s"/$kind/")) {
        if (request.mode == LoadMode.RESUME && commit > 0 && committed.isEmpty) {
          val last = inner.requests.zipWithIndex.filter(_._1.source == request.source).last._2
          committed = inner.filesOf(f"load-${last + 1}%04d").toVector.sorted.take(commit).toSet
          inner.loaded ++= committed
        }
        if (times > 0) { times -= 1; inner.failNextLoads(1) }
      }
      inner.submit(request)
    }
    def status(loadId: String): Either[StorageError, GraphLoadStatus] = inner.status(loadId)
  }

  private def neptuneStatuses(r: LoadReport) =
    r.entries
      .filter(e => e.target == "NEPTUNE" && e.format == "CSV")
      .map(e => e.name -> e.status)
      .toMap

  private val NodeLayouts = Set("Researcher", "Work", "Venue", "Institution", "Topic")

  private def notActive(f: TestKit.Fakes, clue: String): Unit = {
    assertEquals(activeRun(f), None, clue)
    assertEquals(TestKit.loadRecords(f), Vector.empty, clue)
    assertEquals(ledgerStatus(f, N.runId, RunLedger.RunStep), Some(RunLedger.Partial), clue)
  }

  test(
    "7. a FAILED nodes load (twice in one pass) leaves the run PARTIAL; the next pass RESUMEs it; active only when LOADED"
  ) {
    val f = fakesWith()
    val g = new FailingKind(f.graph, "nodes", 2)
    val r1 = loader(f, "adv-loader-1", g).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assert(neptuneStatuses(r1).values.forall(_ == EntryStatus.FAILED), neptuneStatuses(r1))
    assertEquals(f.graph.requests.map(_.mode), Vector(LoadMode.NEW, LoadMode.RESUME))
    assert(
      f.graph.requests.forall(_.source.contains("/nodes/")),
      "relationships submitted after a failed nodes load"
    )
    assertEquals(ledgerStatus(f, N.runId, RunLedger.neptuneStep("nodes")), Some(RunLedger.Failed))
    assertEquals(f.graph.loaded, Set.empty[String])
    notActive(f, "pass 1")
    val r2 = loader(f, "adv-loader-2", g).load(N.location, x.inputs)
    assertEquals(r2.status, RunStatus.COMPLETED, neptuneStatuses(r2).toString)
    assertEquals(
      f.graph.requests.map(q => (q.source.contains("/nodes/"), q.mode)),
      Vector(
        (true, LoadMode.NEW),
        (true, LoadMode.RESUME),
        (true, LoadMode.RESUME),
        (false, LoadMode.NEW)
      )
    )
    assertEquals(
      f.graph.requests.filter(_.source.contains("/nodes/")).map(_.source).distinct.size,
      1
    )
    assert(f.graph.requests.forall(_.mode != LoadMode.AUTO))
    assertEquals(f.graph.loaded, stagedUris(f, N.runId))
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "7. a FAILED relationships load: nodes stay LOADED and are not resubmitted; never active until relationships LOADED"
  ) {
    val f = fakesWith()
    val g = new FailingKind(f.graph, "relationships", 2)
    val r1 = loader(f, "adv-loader-1", g).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    val st = neptuneStatuses(r1)
    assert(st.filter((k, _) => NodeLayouts(k)).values.forall(_ == EntryStatus.LOADED), st)
    assert(st.filterNot((k, _) => NodeLayouts(k)).values.forall(_ == EntryStatus.FAILED), st)
    assertEquals(
      ledgerStatus(f, N.runId, RunLedger.neptuneStep("relationships")),
      Some(RunLedger.Failed)
    )
    assert(f.graph.loaded.forall(_.contains("/nodes/")))
    notActive(f, "pass 1")
    val r2 = loader(f, "adv-loader-2", g).load(N.location, x.inputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
    assertEquals(
      f.graph.requests.map(q => (q.source.contains("/nodes/"), q.mode)),
      Vector(
        (true, LoadMode.NEW),
        (false, LoadMode.NEW),
        (false, LoadMode.RESUME),
        (false, LoadMode.RESUME)
      )
    )
    assertEquals(f.graph.loaded, stagedUris(f, N.runId))
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "7. a FAILED load that committed part of its files: RESUME loads only the rest; the graph ends complete"
  ) {
    val f = fakesWith()
    val g = new FailingKind(f.graph, "nodes", 2, commit = 3)
    val r1 = loader(f, "adv-loader-1", g).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(g.committed.size, 3)
    notActive(f, "pass 1")
    val r2 = loader(f, "adv-loader-2", g).load(N.location, x.inputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
    val nodeFiles = stagedUris(f, N.runId).filter(_.contains("/nodes/"))
    val resumed = f.graph.requests.zipWithIndex.collect {
      case (q, i) if q.mode == LoadMode.RESUME && q.source.contains("/nodes/") =>
        f.graph.filesOf(f"load-${i + 1}%04d")
    }
    assertEquals(resumed.last, nodeFiles -- g.committed)
    assertEquals(f.graph.loaded, stagedUris(f, N.runId))
    assertEquals(activeRun(f), Some(N.runId))
  }

  test(
    "7. a load still IN_PROGRESS that then FAILS: PARTIAL on every pass until both kinds are LOADED"
  ) {
    val f = fakesWith()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val r1 = loaderOf(f).load(N.location, x.inputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assert(neptuneStatuses(r1).values.forall(_ == EntryStatus.SUBMITTED), neptuneStatuses(r1))
    notActive(f, "pass 1 (in progress)")
    f.graph.fail("load-0001") // nodes fail; the queued relationships load fails with its dependency
    f.graph.initialState = GraphLoadState.COMPLETED
    var passes = Vector(r1.status)
    var last = r1
    while (last.status != RunStatus.COMPLETED && passes.size < 4) {
      last = loaderOf(f, id = s"adv-loader-${passes.size + 1}").load(N.location, x.inputs)
      passes :+= last.status
      if (last.status != RunStatus.COMPLETED) notActive(f, s"pass ${passes.size}")
    }
    assertEquals(passes.last, RunStatus.COMPLETED, passes.toString)
    assert(f.graph.requests.exists(q => q.mode == LoadMode.RESUME && q.source.contains("/nodes/")))
    assert(f.graph.requests.forall(_.mode != LoadMode.AUTO))
    assertEquals(f.graph.loaded, stagedUris(f, N.runId))
    assertEquals(activeRun(f), Some(N.runId))
  }

  // ---- 5. writes inside one entry (review round 13 finding 7) ---------------------------------
  //
  // `TableWriter` reads with BatchGetItem, then writes the absent items with BatchWriteItem, which
  // carries no condition. The fake's `beforePut` hook runs before `put` only, and no `put` happens
  // between an entry's BatchGetItem and its BatchWriteItem, so the interleaving is made here by a
  // test-side decorator of the key-value port that runs a hook once, right before the first
  // BatchWriteItem on one table. docs/storage.md (DynamoDB "Writes"): "Never overwritten" for
  // existing keys also rests on the run lease, because BatchWriteItem carries no condition.

  private final class HookedTables(inner: KeyValueStore, table: String) extends KeyValueStore {
    var hook: Option[Vector[Item] => Unit] = None
    def put(t: String, item: Item, c: PutCondition): Either[StorageError, ItemPutOutcome] =
      inner.put(t, item, c)
    def get(t: String, key: ItemKey): Either[StorageError, Option[Item]] = inner.get(t, key)
    def batchGet(t: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
      inner.batchGet(t, keys)
    def batchPut(t: String, items: Vector[Item]): Either[StorageError, BatchPutResult] = {
      if (t == table) {
        val h = hook
        hook = None
        h.foreach(_(items))
      }
      inner.batchPut(t, items)
    }
    def query(
        t: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ): Either[StorageError, QueryPage] = inner.query(t, partition, sortPrefix, limit, startAfter)
  }

  /** The vector port with a hook that runs once, right before the first PutVectors call (after the
    * entry's GetVectors existence check).
    */
  private final class HookedVectors(inner: VectorIndex) extends VectorIndex {
    var hook: Option[() => Unit] = None
    def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
      inner.describe(index)
    def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] = {
      val h = hook
      hook = None
      h.foreach(_())
      inner.putBatch(index, vectors)
    }
    def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
      inner.get(index, keys)
    def query(
        index: String,
        embedding: Vector[Float],
        topK: Int,
        filter: Option[MetadataFilter]
    ): Either[StorageError, Vector[VectorMatch]] = inner.query(index, embedding, topK, filter)
  }

  private val SupportTable = TestKit.physical(Tables.loaderTable("edge-support").get)

  private def keyOf(i: Item) = (i.string("edgeId"), i.string(Tables.RunKey))

  private def loaderTableItems(f: TestKit.Fakes): Vector[String] =
    Tables.loaderTables.flatMap(t => f.tables.items(TestKit.physical(t)).map(_.toString)).sorted

  private def allVectors(f: TestKit.Fakes): Vector[String] =
    TestKit.Specs
      .flatMap(s =>
        f.vectors.vectors(VectorIndexes.physicalName(s.id, TestKit.IndexNames).toOption.get)
      )
      .map(_.toString)
      .sorted

  /** Load-report objects of a run, in every bucket of the test layout. */
  private def reportObjects(f: TestKit.Fakes, runId: String): Vector[String] = {
    val s = TestKit.Storage
    Vector(s.rawBucket, s.curatedBucket, s.graphBucket, s.ragBucket).distinct.flatMap(b =>
      f.objects.keys(b, "").filter(_.contains(s"load-reports/$runId/")).map(k => s"s3://$b/$k")
    )
  }

  test(
    "5. a foreign write between an entry's BatchGetItem and its BatchWriteItem is overwritten (documented: the run lease, not a condition, protects it)"
  ) {
    val f = fakesWith()
    val t = new HookedTables(f.tables, SupportTable)
    var foreign: Option[Item] = None
    var mine: Option[Item] = None
    t.hook = Some { batch =>
      // another writer stores an item under a key the BatchGetItem just found absent
      val m = batch.head
      val text = m.string(Tables.Record).get + " "
      val other = m.copy(attributes =
        m.attributes
          .updated(Tables.Record, AttributeValue.S(text))
          .updated(Tables.ContentHash, AttributeValue.S(Hashing.textHash(text)))
      )
      f.tables.seed(SupportTable, other)
      foreign = Some(other)
      mine = Some(m)
    }
    val r = loaderOf(f, ports = Some(f.ports.copy(tables = t))).load(N.location, x.inputs)
    assert(foreign.isDefined, "the hook never ran")
    val stored = f.tables.items(SupportTable).filter(i => keyOf(i) == keyOf(mine.get))
    // BatchWriteItem replaced the other writer's item without a condition; nothing reports it
    assertEquals(stored, Vector(mine.get))
    val e = entryOf(r, LoadTarget.DYNAMODB, "edge-support", OutputFormat.JSON_LINES)
    assertEquals((e.status, e.rejected), (EntryStatus.LOADED, 0L), e.toString)
    assertEquals(e.written, N.jsonl("edge-support").size.toLong, e.toString)
    assertEquals(r.status, RunStatus.COMPLETED)
    // contrast (test "a conflicting DynamoDB item already stored ..." above): the same item stored
    // BEFORE the BatchGetItem is EXISTING_ITEM_CONFLICT, never overwritten, entry FAILED
  }

  /** The registry names exactly one report of the run, the taker's, and it exists; every other
    * report object of the run is unreferenced. Returns all report objects of the run.
    */
  private def registryNamesTaker(f: TestKit.Fakes): Vector[String] = {
    val records = TestKit.loadRecords(f)
    assertEquals(records.size, 1)
    val named = records.head.string("reportRef").get
    val reports = reportObjects(f, N.runId)
    assert(reports.contains(named), s"$named not in $reports")
    reports
  }

  /** `status` and `attempt` of each report object the registry does not name (for the printed
    * observation).
    */
  private def unreferenced(f: TestKit.Fakes, reports: Vector[String]): Vector[String] = {
    val named = TestKit.loadRecords(f).flatMap(_.string("reportRef")).toSet
    reports.filterNot(named).map { uri =>
      val noScheme = uri.stripPrefix("s3://")
      val (b, k) = noScheme.splitAt(noScheme.indexOf('/'))
      val js = ujson.read(text(f.objects.bytesOf(b, k.drop(1)).get))
      s"$uri status ${js("status").str} attempt ${js("attempt").num.toLong}"
    }
  }

  // The late loader learns of the takeover only when its release fails. Until then it sees the
  // taker's COMPLETED steps (ALREADY_LOADED, no renewal needed) and stores its own load report
  // (register runs without a lease renewal), whose registry put is Unchanged (same load manifest).
  // That extra, unreferenced report object is reported to storage-engineer (P7-WO-06b, LOW) and
  // printed here, not asserted either way, so a fix does not turn this suite red.

  test(
    "5. the run lease expiring mid-entry (between BatchGetItem and BatchWriteItem): the taker completes; the late loader writes identical items only and stops with LEASE_LOST"
  ) {
    val ref = fakesWith()
    complete(ref, N)
    val f = fakesWith()
    val t = new HookedTables(f.tables, SupportTable)
    val later = TestKit.Now.plusSeconds(Lease + 1)
    var taker: Option[LoadReport] = None
    t.hook = Some { _ =>
      // the late loader's lease (until Now + leaseSeconds) has expired for a loader at `later`
      taker = Some(loaderOf(f, id = "adv-loader-2", now = later).load(N.location, x.inputs))
    }
    val late = loaderOf(f, id = "adv-loader-1", ports = Some(f.ports.copy(tables = t)))
      .load(N.location, x.inputs)
    val tk = taker.getOrElse(fail("the hook never ran"))
    assertEquals(tk.status, RunStatus.COMPLETED, s"${tk.refusal}")
    assertEquals(tk.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(late.status, RunStatus.PARTIAL)
    assert(late.refusal.exists(_.startsWith("LEASE_LOST")), late.refusal)
    assertEquals(late.activation, None)
    // after the takeover the late loader found every later step COMPLETED by the taker: its
    // remaining entries are ALREADY_LOADED (read only); none was written twice with other content
    val support = entryOf(late, LoadTarget.DYNAMODB, "edge-support", OutputFormat.JSON_LINES)
    assertEquals(support.status, EntryStatus.LOADED, support.toString)
    assert(
      late.entries.forall(e =>
        Set(EntryStatus.LOADED, EntryStatus.ALREADY_LOADED, EntryStatus.NOT_SELECTED)(e.status)
      ),
      late.entries.map(e => (e.name, e.status)).toString
    )
    // the stores are exactly what one clean load leaves
    assertEquals(loaderTableItems(f), loaderTableItems(ref))
    assertEquals(allVectors(f), allVectors(ref))
    assertEquals(f.graph.loaded, ref.graph.loaded)
    assertEquals(ledgerStatus(f, N.runId, RunLedger.RunStep), Some(RunLedger.Completed))
    assertEquals(
      ledger(f, N.runId, RunLedger.RunStep).flatMap(_.string(RunLedger.LeaseOwner)),
      None
    )
    assertEquals(activeRun(f), Some(N.runId))
    val reports = registryNamesTaker(f)
    println(
      s"P7-WO-06b observation (DynamoDB mid-entry): ${reports.size} load-report objects; " +
        s"unreferenced: ${unreferenced(f, reports)}; taker attempt ${tk.attempt}, " +
        s"late loader report attempt ${late.attempt}"
    )
  }

  test(
    "5. the run lease expiring mid-entry in the LAST entry (vectors): registry, pointer and stores stay the taker's"
  ) {
    val ref = fakesWith()
    complete(ref, N)
    val f = fakesWith()
    val v = new HookedVectors(f.vectors)
    val later = TestKit.Now.plusSeconds(Lease + 1)
    var taker: Option[LoadReport] = None
    v.hook = Some { () =>
      taker = Some(loaderOf(f, id = "adv-loader-2", now = later).load(N.location, x.inputs))
    }
    val late = loaderOf(f, id = "adv-loader-1", ports = Some(f.ports.copy(vectors = v)))
      .load(N.location, x.inputs)
    val tk = taker.getOrElse(fail("the hook never ran"))
    assertEquals(tk.status, RunStatus.COMPLETED, s"${tk.refusal}")
    assertEquals(tk.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    // the late loader learns of the takeover only when it releases the run step
    assertEquals(late.status, RunStatus.PARTIAL)
    assert(late.refusal.exists(_.startsWith("LEASE_LOST")), late.refusal)
    assertEquals(late.activation, None)
    assertEquals(loaderTableItems(f), loaderTableItems(ref))
    assertEquals(allVectors(f), allVectors(ref))
    assertEquals(ledgerStatus(f, N.runId, RunLedger.RunStep), Some(RunLedger.Completed))
    assertEquals(activeRun(f), Some(N.runId))
    val reports = registryNamesTaker(f)
    println(
      s"P7-WO-06b observation (vector mid-entry): ${reports.size} load-report objects; " +
        s"unreferenced: ${unreferenced(f, reports)}; taker attempt ${tk.attempt}, " +
        s"late loader report attempt ${late.attempt}"
    )
  }
}
