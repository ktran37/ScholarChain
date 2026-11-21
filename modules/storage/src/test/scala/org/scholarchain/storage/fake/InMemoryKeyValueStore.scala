package org.scholarchain.storage.fake

import scala.collection.mutable

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema}

/** In-memory `KeyValueStore` enforcing the DynamoDB rules the port relies on: the table's key
  * schema, non-empty key strings, key lengths (2,048 / 1,024 bytes), the 400 KB item size, at most
  * 25 distinct items and 16 MB per BatchWriteItem, at most 100 distinct keys per BatchGetItem with
  * a response of at most 16 MB (the rest comes back as `UnprocessedKeys`, not as an error), and the
  * four put conditions (`IfAbsentEqualOrLonger`, P15-WO-13: absent `Created`, equal hash
  * `Unchanged`, another hash with a strictly earlier number expiry `Replaced`, else refused; a new
  * item without the hash or a number expiry `Invalid`). BatchWriteItem overwrites, as the service
  * does; `mutations` counts every item created or replaced. Every read is strongly consistent,
  * which is what the port contract requires of an adapter (`ConsistentRead = true`); eventually
  * consistent reads are not modelled.
  *
  * Fault injection: `transientNext(op, n)` fails the next `n` calls of `op` (`put`, `get`,
  * `batchGet`, `batchPut`, `query`) with a transient error; `permanentNext(op, n)` with a permanent
  * one; `unprocessedNext(n)` makes the next `n` BatchWriteItem calls process only the first item;
  * `unprocessedGetNext(n)` makes the next `n` BatchGetItem calls answer only the first key;
  * `failTable(name)` fails every write to it permanently; `beforePut` runs before every `put` (to
  * model another writer racing this one).
  *
  * Numbers (P13B-R4-06): like DynamoDB, every `N` value is stored normalised
  * (`AttributeValue.canonicalNumber`), in keys too, on `put`, `batchPut` and `seed`.
  */
final class InMemoryKeyValueStore(schemas: Map[String, TableSchema]) extends KeyValueStore {

  private val tables = mutable.HashMap.empty[String, mutable.TreeMap[String, Item]]
  private val transient = mutable.HashMap.empty[String, Int]
  private val permanent = mutable.HashMap.empty[String, Int]
  private var unprocessed = 0
  private var unprocessedGet = 0
  private val failing = mutable.HashSet.empty[String]
  var mutations: Int = 0
  var calls: Map[String, Int] = Map.empty
  var batchPutSizes: Vector[Int] = Vector.empty
  var batchGetSizes: Vector[Int] = Vector.empty
  var beforePut: (String, Item) => Unit = (_, _) => ()

  def transientNext(op: String, n: Int): Unit = transient.update(op, n)
  def permanentNext(op: String, n: Int): Unit = permanent.update(op, n)
  def unprocessedNext(n: Int): Unit = unprocessed = n
  def unprocessedGetNext(n: Int): Unit = unprocessedGet = n
  def failTable(name: String): Unit = failing += name
  def healTable(name: String): Unit = failing -= name

  def items(table: String): Vector[Item] =
    tables.get(table).map(_.values.toVector).getOrElse(Vector.empty)

  /** Writes an item directly (fixtures, or another writer), bypassing conditions and counters. */
  def seed(table: String, item: Item): Unit =
    store(table).update(id(ItemKey.of(schemas(table), item).toOption.get), item.canonical)

  private def call(op: String): Option[StorageError] = {
    calls = calls.updated(op, calls.getOrElse(op, 0) + 1)
    (transient.get(op), permanent.get(op)) match {
      case (Some(n), _) if n > 0 =>
        transient.update(op, n - 1);
        Some(StorageError.Transient(op, "ProvisionedThroughputExceededException"))
      case (_, Some(n)) if n > 0 =>
        permanent.update(op, n - 1); Some(StorageError.Invalid(s"$op: AccessDeniedException"))
      case _ => None
    }
  }

  private def schema(table: String): Either[StorageError, TableSchema] =
    schemas.get(table).toRight(StorageError.NotFound(s"table $table"))

  private def text(v: AttributeValue): String = v match {
    case AttributeValue.S(s) => s"S:$s"
    case AttributeValue.N(n) => s"N:${AttributeValue.canonicalNumber(n)}"
    case other               => other.toString
  }

  private def id(k: ItemKey): String =
    text(k.partition._2) + "\u0000" + k.sort.map(s => text(s._2)).getOrElse("")

  private def checkKey(s: TableSchema, k: ItemKey): Either[StorageError, Unit] = {
    def ok(name: String, v: AttributeValue, max: Int) = v match {
      case AttributeValue.S(x) if x.isEmpty =>
        Left(StorageError.Invalid(s"key $name must not be empty"))
      case AttributeValue.S(x) if TableNames.bytes(x) > max =>
        Left(StorageError.LimitExceeded("key length", s"$name is longer than $max bytes"))
      case AttributeValue.S(_) | AttributeValue.N(_) => Right(())
      case _ => Left(StorageError.Invalid(s"key $name must be S or N"))
    }
    if (k.partition._1 != s.partitionKey.name || k.sort.map(_._1) != s.sortKey.map(_.name))
      Left(StorageError.Invalid(s"key does not match the schema of ${s.id}"))
    else
      ok(k.partition._1, k.partition._2, ServiceLimits.DynamoPartitionKeyBytes).flatMap(_ =>
        k.sort.fold[Either[StorageError, Unit]](Right(()))(x =>
          ok(x._1, x._2, ServiceLimits.DynamoSortKeyBytes)
        )
      )
  }

  private def checkItem(table: String, item: Item): Either[StorageError, (TableSchema, ItemKey)] =
    for {
      s <- schema(table)
      _ <-
        if (failing.contains(table)) Left(StorageError.Invalid(s"table $table refuses writes"))
        else Right(())
      k <- ItemKey.of(s, item)
      _ <- checkKey(s, k)
      _ <-
        if (item.sizeBytes > ServiceLimits.DynamoItemBytes)
          Left(StorageError.LimitExceeded("DynamoItemBytes", s"item is ${item.sizeBytes} bytes"))
        else Right(())
    } yield (s, k)

  private def store(table: String) = tables.getOrElseUpdate(table, mutable.TreeMap.empty)

  def put(
      table: String,
      written: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] = {
    // DynamoDB stores numbers normalised (P13B-R4-06), so the fake does too.
    val item = written.canonical
    call("put")
      .toLeft(())
      .flatMap(_ => { beforePut(table, written); checkItem(table, item) })
      .flatMap { (_, k) =>
        val t = store(table)
        val existing = t.get(id(k))
        condition match {
          case PutCondition.IfAbsent =>
            if (existing.isDefined)
              Left(StorageError.ConditionFailed(id(k), "attribute_not_exists"))
            else { t.update(id(k), item); mutations += 1; Right(ItemPutOutcome.Created) }
          case PutCondition.IfAbsentOrEqual(h) =>
            existing match {
              case Some(old)
                  if old.attributes.get(h).isDefined && old.attributes
                    .get(h) == item.attributes.get(h) =>
                Right(ItemPutOutcome.Unchanged)
              case Some(_) => Left(StorageError.ConditionFailed(id(k), s"exists with another $h"))
              case None    => t.update(id(k), item); mutations += 1; Right(ItemPutOutcome.Created)
            }
          case PutCondition.IfAbsentEqualOrLonger(h, exp) =>
            val mine = PutCondition.numberOf(item, exp)
            if (!item.attributes.contains(h))
              Left(StorageError.Invalid(s"the new item has no $h"))
            else if (mine.isEmpty) Left(StorageError.Invalid(s"the new $exp must be a number"))
            else
              existing match {
                case None =>
                  t.update(id(k), item); mutations += 1; Right(ItemPutOutcome.Created)
                case Some(old) if old.attributes.get(h) == item.attributes.get(h) =>
                  Right(ItemPutOutcome.Unchanged)
                case Some(old) if PutCondition.numberOf(old, exp).exists(o => mine.exists(o < _)) =>
                  t.update(id(k), item); mutations += 1; Right(ItemPutOutcome.Replaced)
                case Some(_) =>
                  Left(
                    StorageError.ConditionFailed(id(k), s"exists with another $h, no earlier $exp")
                  )
              }
          case PutCondition.IfVersion(attr, expected) =>
            existing.flatMap(_.long(attr)) match {
              case Some(v) if v == expected =>
                if (!item.long(attr).contains(expected + 1))
                  Left(StorageError.Invalid(s"the new $attr must be ${expected + 1}"))
                else { t.update(id(k), item); mutations += 1; Right(ItemPutOutcome.Replaced) }
              case Some(v) =>
                Left(StorageError.ConditionFailed(id(k), s"$attr is $v, expected $expected"))
              case None => Left(StorageError.ConditionFailed(id(k), s"no item with $attr"))
            }
        }
      }
  }

  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] =
    call("get")
      .toLeft(())
      .flatMap(_ => schema(table))
      .flatMap(s => checkKey(s, key))
      .map(_ => tables.get(table).flatMap(_.get(id(key))))

  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    call("batchGet").toLeft(()).flatMap(_ => schema(table)).flatMap { s =>
      batchGetSizes :+= keys.size
      if (keys.isEmpty || keys.size > ServiceLimits.DynamoBatchGetKeys)
        Left(StorageError.LimitExceeded("DynamoBatchGetKeys", s"${keys.size} keys"))
      else if (keys.map(id).distinct.size != keys.size)
        Left(StorageError.Invalid("duplicate keys in one BatchGetItem"))
      else
        keys.map(checkKey(s, _)).collectFirst { case Left(e) => e } match {
          case Some(e) => Left(e)
          case None    =>
            // Answer keys in order until the response would pass 16 MB (or only the first key when
            // injected); the rest are UnprocessedKeys.
            val limitKeys =
              if (unprocessedGet > 0) { unprocessedGet -= 1; 1 }
              else keys.size
            var bytes = 0L
            var answered = 0
            var found = Vector.empty[Item]
            var stop = false
            keys.foreach { k =>
              if (!stop && answered < limitKeys) {
                val hit = tables.get(table).flatMap(_.get(id(k)))
                val size = hit.map(_.sizeBytes).getOrElse(0L)
                if (answered > 0 && bytes + size > ServiceLimits.DynamoBatchGetBytes) stop = true
                else {
                  bytes += size; answered += 1; found ++= hit
                }
              }
            }
            Right(BatchGetResult(found, keys.drop(answered)))
        }
    }

  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
    call("batchPut").toLeft(()).flatMap { _ =>
      batchPutSizes :+= items.size
      if (items.isEmpty || items.size > ServiceLimits.DynamoBatchWriteItems)
        Left(StorageError.LimitExceeded("DynamoBatchWriteItems", s"${items.size} items"))
      else if (items.map(_.sizeBytes).sum > ServiceLimits.DynamoBatchWriteBytes)
        Left(StorageError.LimitExceeded("DynamoBatchWriteBytes", "request above 16 MB"))
      else {
        val checked = items.map(checkItem(table, _))
        checked.collectFirst { case Left(e) => e } match {
          case Some(e) => Left(e)
          case None    =>
            val keys = checked.collect { case Right((_, k)) => id(k) }
            if (keys.distinct.size != keys.size)
              Left(StorageError.Invalid("duplicate keys in one BatchWriteItem"))
            else {
              val (now, later) =
                if (unprocessed > 0 && items.size > 1) {
                  unprocessed -= 1; (items.take(1), items.drop(1))
                } else (items, Vector.empty)
              now.foreach { i =>
                store(table).update(id(ItemKey.of(schemas(table), i).toOption.get), i.canonical);
                mutations += 1
              }
              Right(BatchPutResult(later))
            }
        }
      }
    }

  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage] =
    call("query").toLeft(()).flatMap(_ => schema(table)).flatMap { s =>
      if (limit < 1 || limit > 1000) Left(StorageError.Invalid("limit must be within 1..1000"))
      else if (partition._1 != s.partitionKey.name)
        Left(StorageError.Invalid("not the partition key"))
      else {
        val all = tables
          .get(table)
          .map(_.values.toVector)
          .getOrElse(Vector.empty)
          .filter(_.attributes.get(partition._1).contains(AttributeValue.canonical(partition._2)))
          .filter(i =>
            sortPrefix.forall(p => s.sortKey.flatMap(k => i.string(k.name)).exists(_.startsWith(p)))
          )
          .sortBy(i => s.sortKey.flatMap(k => i.string(k.name)).getOrElse(""))
        val after = startAfter.map(id)
        val rest =
          after.fold(all)(a => all.dropWhile(i => ItemKey.of(s, i).toOption.map(id).forall(_ <= a)))
        val page = rest.take(limit)
        Right(
          QueryPage(
            page,
            if (rest.size > limit) page.lastOption.flatMap(i => ItemKey.of(s, i).toOption) else None
          )
        )
      }
    }
}
