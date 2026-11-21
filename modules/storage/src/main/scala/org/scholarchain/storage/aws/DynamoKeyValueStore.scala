package org.scholarchain.storage.aws

import scala.jdk.CollectionConverters.*

import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.{AttributeValue as DAV, *}

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.TableSchema

/** `KeyValueStore` over Amazon DynamoDB (`software.amazon.awssdk:dynamodb`, synchronous client),
  * P13B-B4.
  *
  * `schemas` maps each PHYSICAL table name (from configuration) to its storage-api schema; a call
  * on any other table is `NotFound` before a request is sent, so no table name is ever a literal.
  *
  * SDK operations and the port contract:
  *   - `put`: `PutItem`. `IfAbsent` sends `attribute_not_exists(#pk)`. `IfAbsentOrEqual(h)` sends
  *     the same condition with `ReturnValuesOnConditionCheckFailure = ALL_OLD` and, when refused,
  *     compares the returned item's `h` (equal: `Unchanged`, nothing written; else
  *     `ConditionFailed`); when the refusal carries no item it reads the item back with a strongly
  *     consistent `GetItem`. `IfAbsentEqualOrLonger(h, x)` (P15-WO-13) sends ONE PutItem with
  *     `attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))` (`:exp` and `:h` the new
  *     item's `x` and `h`), `ReturnValues = ALL_OLD` (an old item returned: `Replaced`, none:
  *     `Created`) and `ReturnValuesOnConditionCheckFailure = ALL_OLD` (refused: as
  *     `IfAbsentOrEqual`, equal `h` `Unchanged`, else `ConditionFailed`); a new item without `h` or
  *     a number `x` is `Invalid` before any request. `IfVersion(a, n)` sends `#v = :expected` (the
  *     new item's `a` must be `n + 1`, checked first) and replaces the item. Nothing else
  *     overwrites.
  *   - `get`: `GetItem` with `ConsistentRead = true`.
  *   - `batchGet`: `BatchGetItem` (at most 100 keys, distinct in canonical form, so `N` "1" and
  *     "1.0" are refused locally as duplicates) with `ConsistentRead = true`; `UnprocessedKeys`
  *     come back in `unprocessed`, not as an error.
  *   - `batchPut`: `BatchWriteItem` of put requests (at most 25 items with keys distinct in
  *     canonical form, 16 MB); `UnprocessedItems` come back in `unprocessed`.
  *   - `query`: `Query` on the partition key, optional `begins_with` on the sort key,
  *     `ConsistentRead = true`, ascending, `Limit` 1 to 1,000, `ExclusiveStartKey` from
  *     `startAfter`.
  *
  * `ConditionalCheckFailedException` is `ConditionFailed`; `ResourceNotFoundException` is
  * `NotFound`; `ItemCollectionSizeLimitExceededException` is `LimitExceeded`; throttling, 5xx and
  * client failures are `Transient`; other 4xx are `Invalid` (`AwsErrors`). Only S, N, BOOL, L and M
  * attribute values are read; any other type in a stored item is `Invalid`.
  *
  * Numbers (P13B-R4-06): every `N` value sent (item attributes at any depth, keys) is first put in
  * the form DynamoDB stores and returns (`AttributeValue.canonicalNumber`), so the request carries
  * exactly what the service will store; `IfAbsentOrEqual` compares the hash attribute in that form,
  * and `ConditionalPut` compares a re-read item with `Item.canonical`.
  */
final class DynamoKeyValueStore(ddb: DynamoDbClient, schemas: Map[String, TableSchema])
    extends KeyValueStore {

  private def schema(table: String): Either[StorageError, TableSchema] =
    schemas.get(table).toRight(StorageError.NotFound(s"table $table"))

  // ---- attribute values -------------------------------------------------------------------------

  private def toSdk(v: AttributeValue): DAV = v match {
    case AttributeValue.S(s)    => DAV.builder().s(s).build()
    case AttributeValue.N(n)    => DAV.builder().n(AttributeValue.canonicalNumber(n)).build()
    case AttributeValue.Bool(b) => DAV.builder().bool(b).build()
    case AttributeValue.L(vs)   => DAV.builder().l(vs.map(toSdk).asJava).build()
    case AttributeValue.M(m)    => DAV.builder().m(m.map((k, x) => k -> toSdk(x)).asJava).build()
  }

  private def fromSdk(name: String, v: DAV): Either[StorageError, AttributeValue] =
    if (v.s() != null) Right(AttributeValue.S(v.s()))
    else if (v.n() != null) Right(AttributeValue.N(v.n()))
    else if (v.bool() != null) Right(AttributeValue.Bool(v.bool().booleanValue))
    else if (v.hasL)
      v.l()
        .asScala
        .toVector
        .foldLeft[Either[StorageError, Vector[AttributeValue]]](Right(Vector.empty)) { (acc, x) =>
          acc.flatMap(xs => fromSdk(name, x).map(xs :+ _))
        }
        .map(AttributeValue.L(_))
    else if (v.hasM) fromSdkMap(v.m()).map(AttributeValue.M(_))
    else Left(StorageError.Invalid(s"attribute $name has a type the port does not read"))

  private def fromSdkMap(
      m: java.util.Map[String, DAV]
  ): Either[StorageError, Map[String, AttributeValue]] =
    m.asScala.toVector
      .sortBy(_._1)
      .foldLeft[Either[StorageError, Map[String, AttributeValue]]](
        Right(Map.empty)
      ) { case (acc, (k, x)) => acc.flatMap(out => fromSdk(k, x).map(v => out.updated(k, v))) }

  private def itemOf(m: java.util.Map[String, DAV]): Either[StorageError, Item] =
    fromSdkMap(m).map(Item(_))

  private def keyMap(k: ItemKey): java.util.Map[String, DAV] =
    (Vector(k.partition) ++ k.sort).map((n, v) => n -> toSdk(v)).toMap.asJava

  private def keyOf(s: TableSchema, m: java.util.Map[String, DAV]): Either[StorageError, ItemKey] =
    itemOf(m).flatMap(i => ItemKey.of(s, i))

  /** `k` as DynamoDB stores it (`AttributeValue.canonical`): two keys name one item exactly when
    * their canonical forms are equal, so `N` "1" and "1.0" are the same key (P13B-R6-06).
    */
  private def canonicalKey(k: ItemKey): ItemKey =
    ItemKey(
      k.partition._1 -> AttributeValue.canonical(k.partition._2),
      k.sort.map((n, v) => n -> AttributeValue.canonical(v))
    )

  private def hasDuplicateKeys(ks: Vector[ItemKey]): Boolean =
    ks.map(canonicalKey).distinct.size != ks.size

  private def checkKey(s: TableSchema, k: ItemKey): Either[StorageError, Unit] =
    if (k.partition._1 != s.partitionKey.name || k.sort.map(_._1) != s.sortKey.map(_.name))
      Left(StorageError.Invalid(s"key does not match the schema of ${s.id}"))
    else Right(())

  private def conditionFailed(
      table: String,
      what: String
  ): PartialFunction[Throwable, Either[StorageError, Nothing]] = {
    case _: ConditionalCheckFailedException => Left(StorageError.ConditionFailed(table, what))
  }

  private val commonFailures: PartialFunction[Throwable, Either[StorageError, Nothing]] = {
    case e: ItemCollectionSizeLimitExceededException =>
      Left(StorageError.LimitExceeded("ItemCollectionSize", AwsErrors.describe(e)))
  }

  // ---- port -------------------------------------------------------------------------------------

  def put(
      table: String,
      item: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] =
    for {
      s <- schema(table)
      k <- ItemKey.of(s, item)
      out <- condition match {
        case PutCondition.IfAbsent =>
          AwsErrors.call[ItemPutOutcome]("dynamodb.PutItem", s"table $table")(
            conditionFailed(table, "attribute_not_exists").orElse(commonFailures)
          ) {
            ddb.putItem(absentRequest(table, s, item, returnOld = false))
            Right(ItemPutOutcome.Created)
          }
        case PutCondition.IfAbsentOrEqual(h) =>
          AwsErrors.call[ItemPutOutcome]("dynamodb.PutItem", s"table $table")(
            refusedUnlessEqual(table, k, item, h, s"exists with another $h").orElse(commonFailures)
          ) {
            ddb.putItem(absentRequest(table, s, item, returnOld = true))
            Right(ItemPutOutcome.Created)
          }
        case PutCondition.IfAbsentEqualOrLonger(h, exp) =>
          (
            item.attributes.get(h),
            item.attributes.get(exp),
            PutCondition.numberOf(item, exp)
          ) match {
            case (None, _, _) => Left(StorageError.Invalid(s"the new item has no $h"))
            case (Some(hv), Some(ev), Some(_)) =>
              AwsErrors.call[ItemPutOutcome]("dynamodb.PutItem", s"table $table")(
                refusedUnlessEqual(table, k, item, h, s"exists with another $h and no earlier $exp")
                  .orElse(commonFailures)
              ) {
                val r = ddb.putItem(
                  PutItemRequest
                    .builder()
                    .tableName(table)
                    .item(item.attributes.map((n, v) => n -> toSdk(v)).asJava)
                    .conditionExpression(LongerCondition)
                    .expressionAttributeNames(
                      Map("#pk" -> s.partitionKey.name, "#exp" -> exp, "#h" -> h).asJava
                    )
                    .expressionAttributeValues(Map(":exp" -> toSdk(ev), ":h" -> toSdk(hv)).asJava)
                    .returnValues(ReturnValue.ALL_OLD)
                    .returnValuesOnConditionCheckFailure(
                      ReturnValuesOnConditionCheckFailure.ALL_OLD
                    )
                    .build()
                )
                // ALL_OLD: an old item came back only when one was overwritten
                Right(
                  if (r.hasAttributes && !r.attributes().isEmpty) ItemPutOutcome.Replaced
                  else ItemPutOutcome.Created
                )
              }
            case _ => Left(StorageError.Invalid(s"the new $exp must be a number"))
          }
        case PutCondition.IfVersion(attr, expected) =>
          if (!item.canonical.long(attr).contains(expected + 1))
            Left(StorageError.Invalid(s"the new $attr must be ${expected + 1}"))
          else
            AwsErrors.call[ItemPutOutcome]("dynamodb.PutItem", s"table $table")(
              conditionFailed(table, s"$attr is not $expected").orElse(commonFailures)
            ) {
              ddb.putItem(
                PutItemRequest
                  .builder()
                  .tableName(table)
                  .item(item.attributes.map((n, v) => n -> toSdk(v)).asJava)
                  .conditionExpression("#v = :expected")
                  .expressionAttributeNames(Map("#v" -> attr).asJava)
                  .expressionAttributeValues(
                    Map(":expected" -> DAV.builder().n(expected.toString).build()).asJava
                  )
                  .build()
              )
              Right(ItemPutOutcome.Replaced)
            }
      }
    } yield out

  /** `IfAbsentEqualOrLonger`: create, or replace an item with another hash and a strictly earlier
    * number expiry; a missing or non-number stored expiry compares false, so it is never replaced.
    */
  private val LongerCondition = "attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))"

  /** A refused put whose stored item (from `ReturnValuesOnConditionCheckFailure = ALL_OLD`, else a
    * strongly consistent re-read) carries the new item's `h` in canonical form is `Unchanged`;
    * another stored item is `ConditionFailed` (`what`); no stored item at all is `Transient`.
    */
  private def refusedUnlessEqual(
      table: String,
      k: ItemKey,
      item: Item,
      h: String,
      what: String
  ): PartialFunction[Throwable, Either[StorageError, ItemPutOutcome]] = {
    case e: ConditionalCheckFailedException =>
      val old = if (e.hasItem) itemOf(e.item()).map(Some(_)) else get(table, k)
      val mine = item.attributes.get(h).map(AttributeValue.canonical)
      old.flatMap {
        case Some(o)
            if o.attributes.get(h).isDefined &&
              o.attributes.get(h).map(AttributeValue.canonical) == mine =>
          Right(ItemPutOutcome.Unchanged)
        case Some(_) => Left(StorageError.ConditionFailed(table, what))
        case None    =>
          Left(StorageError.Transient("dynamodb.PutItem", "refused for an item that is not there"))
      }
  }

  private def absentRequest(
      table: String,
      s: TableSchema,
      item: Item,
      returnOld: Boolean
  ): PutItemRequest = {
    val b = PutItemRequest
      .builder()
      .tableName(table)
      .item(item.attributes.map((n, v) => n -> toSdk(v)).asJava)
      .conditionExpression("attribute_not_exists(#pk)")
      .expressionAttributeNames(Map("#pk" -> s.partitionKey.name).asJava)
    if (returnOld)
      b.returnValuesOnConditionCheckFailure(ReturnValuesOnConditionCheckFailure.ALL_OLD)
    b.build()
  }

  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] =
    schema(table).flatMap(s => checkKey(s, key)).flatMap { _ =>
      AwsErrors.plain("dynamodb.GetItem", s"table $table") {
        val r = ddb.getItem(
          GetItemRequest.builder().tableName(table).key(keyMap(key)).consistentRead(true).build()
        )
        if (r.hasItem && !r.item().isEmpty) itemOf(r.item()).map(Some(_)) else Right(None)
      }
    }

  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    schema(table).flatMap { s =>
      if (keys.isEmpty || keys.size > ServiceLimits.DynamoBatchGetKeys)
        Left(StorageError.LimitExceeded("DynamoBatchGetKeys", s"${keys.size} keys"))
      else if (hasDuplicateKeys(keys))
        Left(StorageError.Invalid("duplicate keys in one BatchGetItem"))
      else
        keys.map(checkKey(s, _)).collectFirst { case Left(e) => e }.toLeft(()).flatMap { _ =>
          AwsErrors.plain("dynamodb.BatchGetItem", s"table $table") {
            val kaa =
              KeysAndAttributes.builder().keys(keys.map(keyMap).asJava).consistentRead(true).build()
            val r = ddb.batchGetItem(
              BatchGetItemRequest.builder().requestItems(Map(table -> kaa).asJava).build()
            )
            val found = Option(r.responses())
              .flatMap(m => Option(m.get(table)))
              .map(_.asScala.toVector)
              .getOrElse(Vector.empty)
            val left = Option(r.unprocessedKeys())
              .flatMap(m => Option(m.get(table)))
              .map(_.keys().asScala.toVector)
              .getOrElse(Vector.empty)
            for {
              items <- found.foldLeft[Either[StorageError, Vector[Item]]](Right(Vector.empty))(
                (acc, m) => acc.flatMap(xs => itemOf(m).map(xs :+ _))
              )
              unprocessed <- left.foldLeft[Either[StorageError, Vector[ItemKey]]](
                Right(Vector.empty)
              )((acc, m) => acc.flatMap(xs => keyOf(s, m).map(xs :+ _)))
            } yield BatchGetResult(items, unprocessed)
          }
        }
    }

  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
    schema(table).flatMap { s =>
      if (items.isEmpty || items.size > ServiceLimits.DynamoBatchWriteItems)
        Left(StorageError.LimitExceeded("DynamoBatchWriteItems", s"${items.size} items"))
      else if (items.map(_.sizeBytes).sum > ServiceLimits.DynamoBatchWriteBytes)
        Left(StorageError.LimitExceeded("DynamoBatchWriteBytes", "request above 16 MB"))
      else
        items
          .map(ItemKey.of(s, _))
          .foldLeft[Either[StorageError, Vector[ItemKey]]](Right(Vector.empty))((acc, k) =>
            acc.flatMap(ks => k.map(ks :+ _))
          )
          .flatMap { ks =>
            if (hasDuplicateKeys(ks))
              Left(StorageError.Invalid("duplicate keys in one BatchWriteItem"))
            else
              AwsErrors.call[BatchPutResult]("dynamodb.BatchWriteItem", s"table $table")(
                commonFailures
              ) {
                val writes = items.map(i =>
                  WriteRequest
                    .builder()
                    .putRequest(
                      PutRequest
                        .builder()
                        .item(i.attributes.map((n, v) => n -> toSdk(v)).asJava)
                        .build()
                    )
                    .build()
                )
                val r = ddb.batchWriteItem(
                  BatchWriteItemRequest
                    .builder()
                    .requestItems(Map(table -> writes.asJava).asJava)
                    .build()
                )
                val left = Option(r.unprocessedItems())
                  .flatMap(m => Option(m.get(table)))
                  .map(_.asScala.toVector)
                  .getOrElse(Vector.empty)
                  .flatMap(w => Option(w.putRequest()).map(_.item()))
                left
                  .foldLeft[Either[StorageError, Vector[Item]]](Right(Vector.empty))((acc, m) =>
                    acc.flatMap(xs => itemOf(m).map(xs :+ _))
                  )
                  .map(BatchPutResult(_))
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
    schema(table).flatMap { s =>
      if (limit < 1 || limit > 1000) Left(StorageError.Invalid("limit must be within 1..1000"))
      else if (partition._1 != s.partitionKey.name)
        Left(StorageError.Invalid("not the partition key"))
      else if (sortPrefix.isDefined && s.sortKey.isEmpty)
        Left(StorageError.Invalid(s"${s.id} has no sort key"))
      else
        startAfter.map(checkKey(s, _)).getOrElse(Right(())).flatMap { _ =>
          AwsErrors.plain("dynamodb.Query", s"table $table") {
            val names = Map("#pk" -> partition._1) ++ sortPrefix
              .flatMap(_ => s.sortKey.map(k => "#sk" -> k.name))
            val values = Map(":pk" -> toSdk(partition._2)) ++ sortPrefix
              .map(p => ":prefix" -> DAV.builder().s(p).build())
            val condition = "#pk = :pk" + sortPrefix.fold("")(_ => " AND begins_with(#sk, :prefix)")
            val b = QueryRequest
              .builder()
              .tableName(table)
              .keyConditionExpression(condition)
              .expressionAttributeNames(names.asJava)
              .expressionAttributeValues(values.asJava)
              .consistentRead(true)
              .scanIndexForward(true)
              .limit(limit)
            startAfter.foreach(k => b.exclusiveStartKey(keyMap(k)))
            val r = ddb.query(b.build())
            val raw = Option(r.items()).map(_.asScala.toVector).getOrElse(Vector.empty)
            for {
              items <- raw.foldLeft[Either[StorageError, Vector[Item]]](Right(Vector.empty))(
                (acc, m) => acc.flatMap(xs => itemOf(m).map(xs :+ _))
              )
              next <-
                if (r.hasLastEvaluatedKey && !r.lastEvaluatedKey().isEmpty)
                  keyOf(s, r.lastEvaluatedKey()).map(Some(_))
                else Right(None)
            } yield QueryPage(items, next)
          }
        }
    }
}
