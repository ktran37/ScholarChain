package org.scholarchain.services

import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import munit.FunSuite

import org.scholarchain.core.StableIds
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.*
import org.scholarchain.services.http.ErrorCode
import org.scholarchain.services.ports.MemoryKeyValueStore
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** P15-WO-05a item 4: the services writer and reader of the shared `EvidenceLookup` table
  * (`EvidenceLookups`) over the storage-api contract (`EvidenceLookupRecord`): the one write
  * condition (P15-WO-14, design amendment 1: absent `Created`, the same bundle `Unchanged`, a
  * later-expiring bundle `Replaced`, else kept), the job-TTL expiry, the caller scope, the bounded
  * cost of a store outage, and typed errors on the read side.
  */
class EvidenceLookupsSpec extends FunSuite {

  private val names: TableNames =
    TableNames
      .of(config.dynamoDb.get.physicalByLogicalId ++ ServiceComposition.DefaultRuntimeTables)
      .toOption
      .get
  private val table = names.of(Tables.EvidenceLookup).toOption.get

  private val ev1 = "ev-text-chunk-" + "1" * 32
  private val ev2 = "ev-text-chunk-" + "2" * 32
  private val ev3 = "ev-text-chunk-" + "3" * 32
  private val b1 = "eb-" + "a" * 32
  private val b2 = "eb-" + "b" * 32
  private val t0 = Instant.parse("2026-11-20T12:00:00Z")
  private val expiry = t0.getEpochSecond + 3600

  /** A store whose puts and gets can be failed (Transient) or counted. */
  private final class Faulty(kv: KeyValueStore) extends KeyValueStore {
    val failPut = new AtomicBoolean(false)
    val failGet = new AtomicBoolean(false)
    val puts = new AtomicInteger(0)
    def put(t: String, i: Item, c: PutCondition) = {
      puts.incrementAndGet()
      if (failPut.get) Left(StorageError.Transient("PutItem", "synthetic outage"))
      else kv.put(t, i, c)
    }
    def get(t: String, k: ItemKey) =
      if (failGet.get) Left(StorageError.Transient("GetItem", "timeout")) else kv.get(t, k)
    def batchGet(t: String, ks: Vector[ItemKey]) = kv.batchGet(t, ks)
    def batchPut(t: String, is: Vector[Item]) = kv.batchPut(t, is)
    def query(
        t: String,
        p: (String, AttributeValue),
        s: Option[String],
        l: Int,
        a: Option[ItemKey]
    ) = kv.query(t, p, s, l, a)
  }

  private final class Fixture(at: Instant = t0, sweepIntervalMs: Long = 60000L) {
    @volatile var now: Instant = at
    val memory = new MemoryKeyValueStore(names, () => now, sweepIntervalMs = sweepIntervalMs)
    val store = new Faulty(memory)
    val log = new CapturingLog
    val lookups = new EvidenceLookups(Some(store -> table), () => now, log)
  }

  test("record writes one item per distinct evidence ID; find returns its bundle") {
    val f = new Fixture
    val c = f.lookups.record("alice", "job-1", b1, Vector(ev1, ev2, ev1), expiry)
    assertEquals(c, EvidenceLookups.WriteCounts(2, 2, 0, 0, 0, 0, 0, 0))
    assertEquals(f.memory.size(table), 2)
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b1)))
    assertEquals(f.lookups.find("alice", ev2), Right(Some(b1)))
    assertEquals(f.lookups.find("alice", ev3), Right(None), "never written")
    // the item is the storage-api contract's item, keyed by core's key
    val stored = f.memory.items(table).map(i => EvidenceLookupRecord.fromItem(i).toOption.get)
    assertEquals(
      stored.map(_.lookupKey).toSet,
      Set(ev1, ev2).map(e => StableIds.evidenceLookupKey("alice", e).toOption.get)
    )
    assertEquals(stored.map(_.expiresAt).toSet, Set(expiry))
  }

  /** The counters of the last `evidence_lookup_write` line (-1: the field is missing). */
  private def lastCounts(f: Fixture): Map[String, Int] = {
    val l = ujson.read(f.log.all.last)
    assertEquals(l("event").str, EvidenceLookups.Event)
    Vector(
      "evidenceIds",
      "created",
      "unchanged",
      "replaced",
      "kept",
      "invalid",
      "failed",
      "skipped"
    )
      .map(k => k -> l.obj.get(k).map(_.num.toInt).getOrElse(-1))
      .toMap
  }

  private def counts(
      ids: Int,
      created: Int = 0,
      unchanged: Int = 0,
      replaced: Int = 0,
      kept: Int = 0
  ): Map[String, Int] =
    Map(
      "evidenceIds" -> ids,
      "created" -> created,
      "unchanged" -> unchanged,
      "replaced" -> replaced,
      "kept" -> kept,
      "invalid" -> 0,
      "failed" -> 0,
      "skipped" -> 0
    )

  private def storedExpiry(f: Fixture, ev: String): Option[Long] =
    f.memory
      .items(table)
      .map(i => EvidenceLookupRecord.fromItem(i).toOption.get)
      .find(_.lookupKey == StableIds.evidenceLookupKey("alice", ev).toOption.get)
      .map(_.expiresAt)

  test(
    "P15-WO-14 (amendment 1): the same bundle is Unchanged; a later-expiring bundle replaces the lookup (Replaced); an equal or earlier one is kept"
  ) {
    val f = new Fixture
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry)
    assertEquals(lastCounts(f), counts(1, created = 1))
    // the same bundle: nothing written, even with a later expiry (the stored expiresAt stays)
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry + 100)
    assertEquals(lastCounts(f), counts(1, unchanged = 1))
    assertEquals(storedExpiry(f, ev1), Some(expiry))
    // another bundle that expires no later: kept, the stored lookup stands
    f.lookups.record("alice", "job-0", b2, Vector(ev1), expiry)
    assertEquals(lastCounts(f), counts(1, kept = 1))
    f.lookups.record("alice", "job-0", b2, Vector(ev1), expiry - 1)
    assertEquals(lastCounts(f), counts(1, kept = 1))
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b1)))
    // a later job's bundle (later expiresAt): replaces the lookup, and creates the new ID's
    val r = f.lookups.record("alice", "job-2", b2, Vector(ev1, ev2), expiry + 100)
    assertEquals(lastCounts(f), counts(2, created = 1, replaced = 1))
    assertEquals(r, EvidenceLookups.WriteCounts(2, 1, 0, 1, 0, 0, 0, 0), "returned as logged")
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b2)))
    assertEquals(f.lookups.find("alice", ev2), Right(Some(b2)))
    assertEquals(storedExpiry(f, ev1), Some(expiry + 100), "the lookup lives as the later job")
    // the earlier job's bundle cannot take it back
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry)
    assertEquals(lastCounts(f), counts(1, kept = 1))
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b2)))
    assertEquals(f.memory.size(table), 2)
  }

  test(
    "P15-WO-14 (amendment 1): an expired lookup still held by the store (TTL deletes lazily) is replaced by a later job's bundle"
  ) {
    // no TTL sweep after the first: the expired item stays in the table, as in DynamoDB
    val f = new Fixture(sweepIntervalMs = Long.MaxValue)
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry)
    f.now = Instant.ofEpochSecond(expiry + 10)
    f.memory.maintain()
    assertEquals(storedExpiry(f, ev1), Some(expiry), "the expired item is still held")
    assertEquals(f.lookups.find("alice", ev1), Right(None), "and reads as absent")
    val later = f.now.getEpochSecond + 3600
    f.lookups.record("alice", "job-2", b2, Vector(ev1), later)
    assertEquals(lastCounts(f), counts(1, replaced = 1))
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b2)))
    assertEquals(storedExpiry(f, ev1), Some(later))
  }

  test("the caller scope: the principal is hashed exactly as given") {
    val f = new Fixture
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry)
    assertEquals(f.lookups.find("bob", ev1), Right(None))
    assertEquals(f.lookups.find("Alice", ev1), Right(None), "no case folding")
    // a principal core refuses gives no key: nothing written, nothing found, no store call
    val c = f.lookups.record(" alice", "job-1", b1, Vector(ev1), expiry)
    assertEquals(c, EvidenceLookups.WriteCounts(1, 0, 0, 0, 0, 1, 0, 0))
    assertEquals(f.lookups.find(" alice", ev1), Right(None))
  }

  test("an expired lookup is absent (expiresAt <= now)") {
    val f = new Fixture
    f.lookups.record("alice", "job-1", b1, Vector(ev1), expiry)
    f.now = Instant.ofEpochSecond(expiry - 1)
    assertEquals(f.lookups.find("alice", ev1), Right(Some(b1)))
    f.now = Instant.ofEpochSecond(expiry)
    assertEquals(f.lookups.find("alice", ev1), Right(None))
  }

  test("a store outage stops the writes after one failed put; the rest are skipped and logged") {
    val f = new Fixture
    f.store.failPut.set(true)
    val c = f.lookups.record("alice", "job-1", b1, Vector(ev1, ev2, ev3), expiry)
    assertEquals(c, EvidenceLookups.WriteCounts(3, 0, 0, 0, 0, 0, 1, 2))
    assertEquals(f.store.puts.get, 1, "one store call, not one per evidence ID")
    val line = ujson.read(f.log.all.last)
    assertEquals(line("event").str, EvidenceLookups.Event)
    assertEquals(line("rule").str, EvidenceLookups.RuleVersion)
    assertEquals((line("failed").num, line("skipped").num), (1.0, 2.0))
    assert(!f.log.all.last.contains("alice"), "no principal in the log line")
  }

  test("read errors are typed: a failing store is its downstream error, a malformed item is 500") {
    val f = new Fixture
    f.store.failGet.set(true)
    val e = f.lookups.find("alice", ev1).left.toOption.get
    assertEquals(e.code, ErrorCode.DOWNSTREAM_TIMEOUT)
    // a stored item under alice's key that breaks the contract (not a bundle ID)
    val k = StableIds.evidenceLookupKey("alice", ev1).toOption.get
    val good = EvidenceLookupRecord.toItem(EvidenceLookupRecord(k, b1, expiry)).toOption.get
    val bad = Item(good.attributes + (EvidenceLookupRecord.BundleId -> AttributeValue.S("nope")))
    val f2 = new Fixture
    assert(f2.memory.put(table, bad, PutCondition.IfAbsent).isRight)
    val e2 = f2.lookups.find("alice", ev1).left.toOption.get
    assertEquals(
      (e2.code, e2.message),
      (ErrorCode.INTERNAL_ERROR, "a stored evidence lookup is malformed")
    )
  }

  test("disabled: nothing written, every lookup misses") {
    val d = EvidenceLookups.disabled
    assert(!d.enabled)
    assertEquals(
      d.record("alice", "job-1", b1, Vector(ev1), expiry),
      EvidenceLookups.WriteCounts.empty
    )
    assertEquals(d.find("alice", ev1), Right(None))
  }
}
