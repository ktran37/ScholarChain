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
  *   - Reads are strongly consistent (one lock). Expired TTL items are returned like any other
  *     item: filtering `expiresAt` is the reader's job, as with DynamoDB.
  *   - `batchGet` refuses more than `ServiceLimits.DynamoBatchGetKeys` keys; `batchPut` more than
  *     `ServiceLimits.DynamoBatchWriteItems` items; an item larger than
  *     `ServiceLimits.DynamoItemBytes` is `LimitExceeded`.
  *   - `query` returns one partition in sort-key order, after `startAfter`, at most `limit` (1 to
  *     1,000) items, with `next` set when more remain.
  */
final class MemoryKeyValueStore(names: TableNames) extends KeyValueStore {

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
      t = tables.getOrElseUpdate(table, mutable.TreeMap.empty)
      out <- (condition, t.get(k)) match {
        case (PutCondition.IfVersion(_, _), None) =>
          Left(StorageError.ConditionFailed(table, "no item to move"))
        case (_, None) =>
          t(k) = item; Right(ItemPutOutcome.Created)
        case (PutCondition.IfAbsentOrEqual(h), Some(old))
            if old.string(h).isDefined && old.string(h) == item.string(h) =>
          Right(ItemPutOutcome.Unchanged)
        case (PutCondition.IfVersion(a, e), Some(old)) if old.long(a).contains(e) =>
          if (!item.long(a).contains(e + 1))
            Left(StorageError.Invalid(s"the new $a must be ${e + 1}"))
          else { t(k) = item; Right(ItemPutOutcome.Replaced) }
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
            val t = tables.getOrElseUpdate(table, mutable.TreeMap.empty)
            items.foreach(i => keyOfItem(table, i).foreach(k => t(k) = i))
            Right(BatchPutResult(Vector.empty))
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
