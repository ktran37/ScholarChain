package org.scholarchain.services.ports

import scala.collection.mutable

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** A main-scope, thread-safe, in-memory `KeyValueStore` with the storageApi semantics (human
  * decision D4, P10-WO-03): the services run on it until live adapters exist. It knows every table
  * `Tables.defined` lists that `names` maps to a physical name, including the query runtime tables
  * `QueryJob` and `IdempotencyKey`.
  *
  *   - `put` with `IfAbsent`: created when the key is free, else `ConditionFailed`;
  *     `IfAbsentOrEqual(h)`: `Unchanged` when the stored `h` equals the new one, else
  *     `ConditionFailed`; `IfAbsentEqualOrLonger(h, x)` (P15-WO-14, the storage-api semantics and
  *     storage's fake): `Invalid` first when the new item has no `h` or no number `x` (nothing
  *     written, even for a free key), then created when the key is free, `Unchanged` when the
  *     stored `h` equals the new one (canonical compare; the stored `x` is kept), replaced
  *     (`Replaced`, charged its byte growth by the capacity rule) when the stored `x` is a number
  *     strictly less than the new one, including an item already past its TTL that no sweep has
  *     removed yet, else `ConditionFailed`; `IfVersion(a, e)`: replaced only when an item exists
  *     whose `a` is `e` and the new item's `a` is `e + 1`, else `ConditionFailed` (absent item) or
  *     `Invalid` (a new version that is not `e + 1`). Nothing is ever overwritten otherwise.
  *   - Reads are strongly consistent (one lock). TTL deletion is emulated as DynamoDB does it,
  *     eventually: a table with a TTL attribute (`TableSchema.ttlAttribute`) loses every item whose
  *     TTL value (epoch seconds) is `<= now` in a sweep. A sweep runs at most once per
  *     `sweepIntervalMs` of the store clock (60 s), triggered by a write or by `maintain` (called
  *     by every readiness check), and also at once before a write would be refused for capacity
  *     while some item has expired. So an expired item is purged by the first write or readiness
  *     check at least 60 s after the previous sweep: with steady traffic or probes, within about 60
  *     s. Until then it is still returned: filtering `expiresAt` stays the reader's job (an expired
  *        `IdempotencyKey` is 409 `IDEMPOTENCY_KEY_EXPIRED` until purged, then the key is free).
  *   - Local retention (`localRetentionSeconds`, physical table -> seconds; P10-repair-02 finding
  *     2): an item of such a table is also removed by the sweep once that long has passed since it
  *     was written, even when the table has no TTL attribute. The composition uses it for
  *     `EvidenceBundle` (no TTL in the storage-api contract) and `QuerySession` (30-day audit TTL),
  *     with the job TTL: both are written by the workflow after its job was created, so the job has
  *     expired by then. Every route that reaches them answers 404 once the job has expired (an
  *     expired job reads as absent): `/v1/queries/{queryId}/evidence` and `/v1/explain/{queryId}`
  *     read the job first (404 `QUERY_NOT_FOUND`), then the bundle or the audit record;
  *     `/v1/evidence/{evidenceId}` finds the bundle ID in the caller's in-process evidence index,
  *     reads the bundle, then reads the bundle's job, and answers 404 `EVIDENCE_NOT_FOUND` when the
  *     bundle is gone or its job is absent (P10-repair-04, orchestrator addition). Nothing
  *     reachable is removed: the composition refuses a retention shorter than the job TTL
  *     (P10-repair-03, R3-6). A durable store keeps the contract TTLs.
  *   - Sweeps cost what they remove: items with an expiry are kept in an expiry-ordered index, so a
  *     sweep visits only expired items, and a capacity refusal with nothing expired visits none (no
  *     rescan under the lock). One sweep removes at most `maxSweepRemovals` items (P10-repair-03,
  *     R3-8), so one write or one readiness check holds the lock for a bounded time; when more
  *     expired items remain, the next write or readiness check continues at once (it does not wait
  *     for the next interval) until the backlog is gone.
  *   - Capacity: at most `maxItems` items and `maxBytes` accounted bytes over all tables (item
  *     bytes plus `ItemOverheadBytes` per item, an estimate of the JVM overhead). A write that
  *     would exceed either (after a sweep) is refused with `LimitExceeded(CapacityLimit, _)`, which
  *     the services map to 503 `CAPACITY_EXCEEDED`; nothing is evicted that has no expiry. `fill`
  *     is the fuller of the two fractions (readiness and `/metrics`).
  *   - `batchGet` refuses more than `ServiceLimits.DynamoBatchGetKeys` keys; `batchPut` more than
  *     `ServiceLimits.DynamoBatchWriteItems` items; an item larger than
  *     `ServiceLimits.DynamoItemBytes` is `LimitExceeded`.
  *   - `query` returns one partition in sort-key order, after `startAfter`, at most `limit` (1 to
  *     1,000) items, with `next` set when more remain.
  */
final class MemoryKeyValueStore(
    names: TableNames,
    now: () => java.time.Instant = () => java.time.Instant.now(),
    val maxItems: Int = Int.MaxValue,
    val maxBytes: Long = Long.MaxValue,
    sweepIntervalMs: Long = 60000L,
    localRetentionSeconds: Map[String, Long] = Map.empty,
    val maxSweepRemovals: Int = MemoryKeyValueStore.DefaultMaxSweepRemovals
) extends KeyValueStore {
  require(maxItems >= 1 && maxBytes >= 1 && sweepIntervalMs >= 0 && maxSweepRemovals >= 1)
  require(localRetentionSeconds.values.forall(_ >= 1))

  private var itemCount = 0
  private var byteCount = 0L
  private var lastSweepMs = Long.MinValue
  // the last sweep stopped at `maxSweepRemovals` with expired items left: the next one is due now
  private var backlog = false
  private var purgedTotal = 0L
  private var sweepsTotal = 0L
  private var visitedTotal = 0L

  private val schemas: Map[String, TableSchema] =
    Tables.defined.flatMap(t => names.of(t).toOption.map(_ -> t)).toMap

  private val tables = mutable.Map.empty[String, mutable.TreeMap[(String, String), Item]]

  /** (expiry epoch second, table, partition, sort) of every item that has an expiry. */
  private val byExpiry = mutable.TreeSet.empty[(Long, String, String, String)]
  private val expiryOf = mutable.HashMap.empty[(String, (String, String)), Long]

  private def keyText(v: AttributeValue): String = v match {
    case AttributeValue.S(x) => x
    case AttributeValue.N(x) => x
    case other               => other.toString
  }

  private def keyOf(k: ItemKey): (String, String) =
    (keyText(k.partition._2), k.sort.map(x => keyText(x._2)).getOrElse(""))

  private def bytesOf(i: Item): Long = i.sizeBytes.toLong + MemoryKeyValueStore.ItemOverheadBytes

  /** The expiry of `i` written now: its TTL value, or the local retention, whichever is first. */
  private def expiryFor(table: String, i: Item, nowS: Long): Option[Long] = {
    val ttl = schemas.get(table).flatMap(_.ttlAttribute).flatMap(i.long)
    val local = localRetentionSeconds.get(table).map(nowS + _)
    (ttl.toVector ++ local.toVector).minOption
  }

  private def unindex(table: String, k: (String, String)): Unit =
    expiryOf.remove((table, k)).foreach(e => byExpiry.remove((e, table, k._1, k._2)))

  private def store(
      table: String,
      t: mutable.TreeMap[(String, String), Item],
      k: (String, String),
      i: Item
  ): Unit = {
    t.put(k, i) match {
      case Some(old) => byteCount -= bytesOf(old)
      case None      => itemCount += 1
    }
    byteCount += bytesOf(i)
    unindex(table, k)
    expiryFor(table, i, now().getEpochSecond).foreach { e =>
      expiryOf((table, k)) = e; byExpiry += ((e, table, k._1, k._2))
    }
  }

  private def earliestExpiry: Option[Long] = byExpiry.headOption.map(_._1)

  /** Removes items whose expiry (TTL value or local retention) is `<= now`, in expiry order, at
    * most `maxSweepRemovals` index entries per call; visits only those. Returns how many items it
    * removed. When expired items are left, `backlog` makes the next write or `maintain` sweep again
    * without waiting for the interval.
    */
  def sweep(): Int = synchronized {
    val nowS = now().getEpochSecond
    lastSweepMs = now().toEpochMilli
    sweepsTotal += 1
    var removed = 0
    var visited = 0
    while (visited < maxSweepRemovals && byExpiry.headOption.exists(_._1 <= nowS)) {
      visited += 1
      val h @ (_, table, pk, sk) = byExpiry.head
      byExpiry.remove(h)
      expiryOf.remove((table, (pk, sk)))
      visitedTotal += 1
      tables.get(table).flatMap(_.remove((pk, sk))).foreach { old =>
        itemCount -= 1; byteCount -= bytesOf(old); removed += 1
      }
    }
    purgedTotal += removed
    backlog = byExpiry.headOption.exists(_._1 <= nowS)
    removed
  }

  /** The last sweep stopped at its cap with expired items left (tests and operations). */
  def sweepBacklog: Boolean = synchronized(backlog)

  private def maybeSweep(): Unit = {
    val ms = now().toEpochMilli
    if (backlog || lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs) {
      sweep(); ()
    }
  }

  /** The periodic sweep, when one is due (at most once per `sweepIntervalMs`); cheap otherwise.
    * Readiness calls it, so a store that receives no writes still recovers as items expire.
    */
  def maintain(): Unit = synchronized(maybeSweep())

  /** `Right(())` when `added` more items and `addedBytes` more bytes fit, else the typed capacity
    * refusal. A sweep runs first only when some item has already expired; a refusal with nothing
    * expired does no sweep (P10-repair-02 finding 2).
    */
  private def room(table: String, added: Int, addedBytes: Long): Either[StorageError, Unit] = {
    def fits = itemCount.toLong + added <= maxItems && byteCount + addedBytes <= maxBytes
    if (fits) Right(())
    else {
      if (earliestExpiry.exists(_ <= now().getEpochSecond)) { sweep(); () }
      Either.cond(fits, (), StorageError.LimitExceeded(MemoryKeyValueStore.CapacityLimit, table))
    }
  }

  /** The fuller of items over `maxItems` and accounted bytes over `maxBytes` (0.0 to 1.0). */
  def fill: Double = synchronized {
    math.max(itemCount.toDouble / maxItems, byteCount.toDouble / maxBytes)
  }

  /** `fill` in whole percent (rounded down). */
  def fillPercent: Int = math.min(100, math.floor(fill * 100).toInt)

  /** Accounted bytes held over all tables. */
  def totalBytes: Long = synchronized(byteCount)

  /** Sweeps run so far, and items they visited (tests: a refusal must not rescan). */
  def sweeps: Long = synchronized(sweepsTotal)
  def sweepVisited: Long = synchronized(visitedTotal)

  /** Items removed by TTL sweeps so far (operations and tests). */
  def purged: Long = synchronized(purgedTotal)

  /** Items held over all tables. */
  def totalItems: Int = synchronized(itemCount)

  private def schema(table: String): Either[StorageError, TableSchema] =
    schemas.get(table).toRight(StorageError.NotFound(s"table $table"))

  private def keyOfItem(table: String, item: Item): Either[StorageError, (String, String)] =
    schema(table).flatMap(t => ItemKey.of(t, item)).map(keyOf)

  private def checkKey(t: TableSchema, k: ItemKey): Either[StorageError, Unit] =
    Either.cond(
      k.partition._1 == t.partitionKey.name && k.sort.map(_._1) == t.sortKey.map(_.name),
      (),
      StorageError.Invalid(s"the key does not match the key schema of ${t.id}")
    )

  def put(
      table: String,
      item: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] = synchronized {
    for {
      _ <- Either.cond(
        item.sizeBytes <= ServiceLimits.DynamoItemBytes,
        (),
        StorageError.LimitExceeded("DynamoItemBytes", table)
      )
      k <- keyOfItem(table, item)
      _ = maybeSweep()
      t = tables.getOrElseUpdate(table, mutable.TreeMap.empty)
      out <- (condition, t.get(k)) match {
        case (PutCondition.IfAbsentEqualOrLonger(h, _), _) if !item.attributes.contains(h) =>
          Left(StorageError.Invalid(s"the new item has no $h"))
        case (PutCondition.IfAbsentEqualOrLonger(_, x), _)
            if PutCondition.numberOf(item, x).isEmpty =>
          Left(StorageError.Invalid(s"the new $x must be a number"))
        case (PutCondition.IfAbsentEqualOrLonger(h, _), Some(old))
            if old.attributes.get(h).map(AttributeValue.canonical) ==
              item.attributes.get(h).map(AttributeValue.canonical) =>
          Right(ItemPutOutcome.Unchanged)
        case (PutCondition.IfAbsentEqualOrLonger(_, x), Some(old))
            if PutCondition
              .numberOf(old, x)
              .exists(o => PutCondition.numberOf(item, x).exists(o < _)) =>
          room(table, 0, bytesOf(item) - bytesOf(old)).flatMap { _ =>
            if (t.contains(k)) { store(table, t, k, item); Right(ItemPutOutcome.Replaced) }
            else // the capacity sweep removed the expired stored item: a create, charged in full
              room(table, 1, bytesOf(item)).map { _ =>
                store(table, t, k, item); ItemPutOutcome.Created
              }
          }
        case (PutCondition.IfVersion(_, _), None) =>
          Left(StorageError.ConditionFailed(table, "no item to move"))
        case (_, None) =>
          room(table, 1, bytesOf(item)).map { _ =>
            store(table, t, k, item); ItemPutOutcome.Created
          }
        case (PutCondition.IfAbsentOrEqual(h), Some(old))
            if old.string(h).isDefined && old.string(h) == item.string(h) =>
          Right(ItemPutOutcome.Unchanged)
        case (PutCondition.IfVersion(a, e), Some(old)) if old.long(a).contains(e) =>
          if (!item.long(a).contains(e + 1))
            Left(StorageError.Invalid(s"the new $a must be ${e + 1}"))
          else
            room(table, 0, bytesOf(item) - bytesOf(old)).map { _ =>
              store(table, t, k, item); ItemPutOutcome.Replaced
            }
        case _ => Left(StorageError.ConditionFailed(table, "the condition is not met"))
      }
    } yield out
  }

  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] = synchronized {
    schema(table)
      .flatMap(t => checkKey(t, key))
      .map(_ => tables.get(table).flatMap(_.get(keyOf(key))))
  }

  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    synchronized {
      if (keys.size > ServiceLimits.DynamoBatchGetKeys)
        Left(StorageError.LimitExceeded("DynamoBatchGetKeys", table))
      else if (keys.map(keyOf).distinct.size != keys.size)
        Left(StorageError.Invalid("BatchGetItem keys must be distinct"))
      else
        schema(table).flatMap { t =>
          keys
            .map(checkKey(t, _))
            .collectFirst { case Left(e) => e }
            .toLeft(
              BatchGetResult(
                keys.flatMap(k => tables.get(table).flatMap(_.get(keyOf(k)))),
                Vector.empty
              )
            )
        }
    }

  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
    synchronized {
      if (items.size > ServiceLimits.DynamoBatchWriteItems)
        Left(StorageError.LimitExceeded("DynamoBatchWriteItems", table))
      else
        items.map(i => keyOfItem(table, i)).collectFirst { case Left(e) => e } match {
          case Some(e) => Left(e)
          case None    =>
            maybeSweep()
            val t = tables.getOrElseUpdate(table, mutable.TreeMap.empty)
            val keyed = items.flatMap(i => keyOfItem(table, i).toOption.map(_ -> i))
            val added = keyed.map(_._1).distinct.count(k => !t.contains(k))
            val delta = keyed.map((k, i) => bytesOf(i) - t.get(k).map(bytesOf).getOrElse(0L)).sum
            room(table, added, delta).map { _ =>
              keyed.foreach((k, i) => store(table, t, k, i))
              BatchPutResult(Vector.empty)
            }
        }
    }

  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage] = synchronized {
    if (limit < 1 || limit > 1000) Left(StorageError.Invalid("limit must be within 1..1000"))
    else
      schema(table).flatMap { t =>
        if (partition._1 != t.partitionKey.name)
          Left(StorageError.Invalid(s"${partition._1} is not the partition key of ${t.id}"))
        else {
          val p = keyText(partition._2)
          val after = startAfter.map(keyOf)
          val matching = tables.get(table).toVector.flatMap(_.toVector).collect {
            case ((pk, sk), i)
                if pk == p && sortPrefix.forall(sk.startsWith) &&
                  after.forall(a => Ordering[(String, String)].gt((pk, sk), a)) =>
              ((pk, sk), i)
          }
          val page = matching.take(limit)
          val next =
            if (matching.size > limit)
              t.sortKey.map(sk =>
                ItemKey(
                  partition,
                  Some(sk.name -> AttributeValue.S(page.last._1._2))
                )
              )
            else None
          Right(QueryPage(page.map(_._2), next))
        }
      }
  }

  /** Every item of a table in key order (operations and tests; not part of the port). */
  def items(table: String): Vector[Item] = synchronized(
    tables.get(table).toVector.flatMap(_.values)
  )

  /** Number of items in a table (operations counters and tests). */
  def size(table: String): Int = synchronized(tables.get(table).map(_.size).getOrElse(0))
}

object MemoryKeyValueStore {

  /** The `LimitExceeded.limit` of a write refused because the in-memory store is full. */
  val CapacityLimit: String = "MemoryStoreCapacity"

  /** Most items one sweep removes (R3-8): one sweep under the lock stays in the low milliseconds
    * (each removal is two tree operations); a larger backlog is removed over the following writes
    * and readiness checks.
    */
  val DefaultMaxSweepRemovals: Int = 10000

  /** Accounted bytes per item on top of its own bytes (an estimate of the JVM object overhead of a
    * small item: the map, its entries and the attribute objects).
    */
  val ItemOverheadBytes: Long = 256L
}
