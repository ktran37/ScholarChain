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
  *     `ConditionFailed`; `IfVersion(a, e)`: replaced only when an item exists whose `a` is `e` and
  *     the new item's `a` is `e + 1`, else `ConditionFailed` (absent item) or `Invalid` (a new
  *     version that is not `e + 1`). Nothing is ever overwritten otherwise.
  *   - Reads are strongly consistent (one lock). TTL deletion is emulated as DynamoDB does it,
  *     eventually: a table with a TTL attribute (`TableSchema.ttlAttribute`) loses every item whose
  *     TTL value (epoch seconds) is `<= now`, in a sweep that runs on a write at most once per
  *     `sweepIntervalMs` of the store clock and always before a write is refused for capacity. An
  *     expired item not yet swept is still returned: filtering `expiresAt` stays the reader's job.
  *   - Capacity: at most `maxItems` items and `maxBytes` summed item bytes over all tables. A write
  *     that would exceed either (after a sweep) is refused with `LimitExceeded(CapacityLimit, _)`,
  *     which the services map to 503 `CAPACITY_EXCEEDED`; nothing is evicted that has no TTL.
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
    sweepIntervalMs: Long = 60000L
) extends KeyValueStore {
  require(maxItems >= 1 && maxBytes >= 1 && sweepIntervalMs >= 0)

  private var itemCount = 0
  private var byteCount = 0L
  private var lastSweepMs = Long.MinValue
  private var purgedTotal = 0L

  private val schemas: Map[String, TableSchema] =
    Tables.defined.flatMap(t => names.of(t).toOption.map(_ -> t)).toMap

  private val tables = mutable.Map.empty[String, mutable.TreeMap[(String, String), Item]]

  private def keyText(v: AttributeValue): String = v match {
    case AttributeValue.S(x) => x
    case AttributeValue.N(x) => x
    case other               => other.toString
  }

  private def keyOf(k: ItemKey): (String, String) =
    (keyText(k.partition._2), k.sort.map(x => keyText(x._2)).getOrElse(""))

  private def bytesOf(i: Item): Long = i.sizeBytes.toLong

  private def store(
      t: mutable.TreeMap[(String, String), Item],
      k: (String, String),
      i: Item
  ): Unit = {
    t.put(k, i) match {
      case Some(old) => byteCount -= bytesOf(old)
      case None      => itemCount += 1
    }
    byteCount += bytesOf(i)
  }

  /** Removes every item whose TTL value is `<= now` (epoch seconds); returns how many. */
  def sweep(): Int = synchronized {
    val nowS = now().getEpochSecond
    lastSweepMs = now().toEpochMilli
    var removed = 0
    tables.foreach { (name, t) =>
      schemas.get(name).flatMap(_.ttlAttribute).foreach { attr =>
        val gone = t.collect { case (k, i) if i.long(attr).exists(_ <= nowS) => k }.toVector
        gone.foreach { k =>
          t.remove(k).foreach { old =>
            itemCount -= 1; byteCount -= bytesOf(old); removed += 1
          }
        }
      }
    }
    purgedTotal += removed
    removed
  }

  private def maybeSweep(): Unit = {
    val ms = now().toEpochMilli
    if (lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs) { sweep(); () }
  }

  /** `Right(())` when `added` more items and `addedBytes` more bytes fit (a sweep runs first when
    * they do not), else the typed capacity refusal.
    */
  private def room(table: String, added: Int, addedBytes: Long): Either[StorageError, Unit] = {
    def fits = itemCount.toLong + added <= maxItems && byteCount + addedBytes <= maxBytes
    if (fits) Right(())
    else {
      sweep()
      Either.cond(fits, (), StorageError.LimitExceeded(MemoryKeyValueStore.CapacityLimit, table))
    }
  }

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
        case (PutCondition.IfVersion(_, _), None) =>
          Left(StorageError.ConditionFailed(table, "no item to move"))
        case (_, None) =>
          room(table, 1, bytesOf(item)).map { _ =>
            store(t, k, item); ItemPutOutcome.Created
          }
        case (PutCondition.IfAbsentOrEqual(h), Some(old))
            if old.string(h).isDefined && old.string(h) == item.string(h) =>
          Right(ItemPutOutcome.Unchanged)
        case (PutCondition.IfVersion(a, e), Some(old)) if old.long(a).contains(e) =>
          if (!item.long(a).contains(e + 1))
            Left(StorageError.Invalid(s"the new $a must be ${e + 1}"))
          else
            room(table, 0, bytesOf(item) - bytesOf(old)).map { _ =>
              store(t, k, item); ItemPutOutcome.Replaced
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
              keyed.foreach((k, i) => store(t, k, i))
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
}
