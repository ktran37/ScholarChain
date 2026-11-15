package org.scholarchain.storage.api

import java.nio.charset.StandardCharsets

import org.scholarchain.storage.api.schema.{KeyAttribute, TableSchema}

/** A DynamoDB attribute value, without any AWS type. `N` holds a decimal number as text, as
  * DynamoDB does.
  */
enum AttributeValue {
  case S(value: String)
  case N(value: String)
  case Bool(value: Boolean)
  case L(values: Vector[AttributeValue])
  case M(values: Map[String, AttributeValue])
}

object AttributeValue {

  /** A number attribute from a `Long`. */
  def num(n: Long): AttributeValue = N(n.toString)

  /** Size in bytes as DynamoDB counts it, rounded up where the service's rule is approximate: a
    * string is its UTF-8 length, a number at most 21 bytes, a boolean 1 byte, a list or map 3 bytes
    * plus its elements (and, for a map, its key names).
    */
  def size(v: AttributeValue): Long = v match {
    case S(s)    => utf8(s).toLong
    case N(_)    => 21L
    case Bool(_) => 1L
    case L(vs)   => 3L + vs.map(x => 1L + size(x)).sum
    case M(m)    => 3L + m.toVector.map((k, x) => 1L + utf8(k) + size(x)).sum
  }

  private[api] def utf8(s: String): Int = s.getBytes(StandardCharsets.UTF_8).length
}

/** One item: attribute name to value. */
final case class Item(attributes: Map[String, AttributeValue]) {

  /** The string value of an `S` attribute. */
  def string(name: String): Option[String] = attributes.get(name).collect {
    case AttributeValue.S(s) => s
  }

  /** The value of an `N` attribute as a `Long`, when it is one. */
  def long(name: String): Option[Long] = attributes.get(name).collect {
    case AttributeValue.N(n) if n.toLongOption.isDefined => n.toLong
  }

  /** Item size: attribute name UTF-8 bytes plus value sizes (`AttributeValue.size`). */
  def sizeBytes: Long =
    attributes.toVector.map((k, v) => AttributeValue.utf8(k).toLong + AttributeValue.size(v)).sum
}

/** The primary key of one item: the partition key and, for a composite key, the sort key. */
final case class ItemKey(
    partition: (String, AttributeValue),
    sort: Option[(String, AttributeValue)]
)

object ItemKey {

  /** The key of `item` under `table`, or `Invalid` when a key attribute is missing. */
  def of(table: TableSchema, item: Item): Either[StorageError, ItemKey] = {
    def attr(k: KeyAttribute) =
      item.attributes.get(k.name).toRight(StorageError.Invalid(s"item has no key ${k.name}"))
    for {
      p <- attr(table.partitionKey)
      s <- table.sortKey match {
        case None    => Right(None)
        case Some(k) => attr(k).map(v => Some(k.name -> v))
      }
    } yield ItemKey(table.partitionKey.name -> p, s)
  }
}

/** Condition of a single-item put. */
enum PutCondition {

  /** Create only: `attribute_not_exists(<partition key>)`. An existing item is refused. */
  case IfAbsent

  /** Create, or confirm an identical item: the put runs with `attribute_not_exists`; when it is
    * refused, the stored item's `hashAttribute` is compared (DynamoDB
    * `ReturnValuesOnConditionCheckFailure = ALL_OLD`). Equal: `Unchanged`, nothing written; else
    * `ConditionFailed`. Nothing is ever overwritten.
    */
  case IfAbsentOrEqual(hashAttribute: String)

  /** Optimistic state transition: `<attribute> = :expected`. The item is replaced with the new one,
    * whose `<attribute>` must be `expected + 1`. Used only for records whose contract is a state
    * machine (RunLedger steps and the RunLedger run lease, ArtifactRegistry pointers, QueryJob
    * items).
    */
  case IfVersion(attribute: String, expected: Long)
}

/** Result of a single-item put. */
enum ItemPutOutcome {
  case Created, Unchanged, Replaced
}

/** Result of one BatchWriteItem call: the items the service did not process (to be retried). */
final case class BatchPutResult(unprocessed: Vector[Item])

/** Result of one BatchGetItem call: items found, and keys the service did not process. */
final case class BatchGetResult(items: Vector[Item], unprocessed: Vector[ItemKey])

/** One page of a query on one partition key, items in sort-key order. */
final case class QueryPage(items: Vector[Item], next: Option[ItemKey])

/** DynamoDB tables: RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry,
  * the Spark loader tables, and the query runtime tables QueryJob and IdempotencyKey (schemas in
  * `org.scholarchain.storage.api.schema.Tables`). `table` is the physical table name, taken from
  * configuration.
  *
  * There is no delete. `batchPut` is unconditional (BatchWriteItem has no condition expression), so
  * callers use it only for items they first confirmed absent with `batchGet` (the loaders do).
  *
  * Read consistency (contract): every read is strongly consistent. An adapter sets `ConsistentRead
  * = true` on GetItem, on every table of a BatchGetItem, and on Query. The RunLedger lease, the
  * IfVersion state machines, and the loaders' "read first, write only absent items" rule are
  * correct only under strongly consistent reads; an eventually consistent read could return a
  * stale version or miss an item another loader just wrote. Reads of TTL tables must also filter
  * expired items (`expiresAt` in the past), because DynamoDB deletes them only days later.
  */
trait KeyValueStore {

  def put(table: String, item: Item, condition: PutCondition): Either[StorageError, ItemPutOutcome]

  /** Strongly consistent GetItem. */
  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]]

  /** Strongly consistent BatchGetItem of at most `ServiceLimits.DynamoBatchGetKeys` distinct keys.
    * When the response would exceed `ServiceLimits.DynamoBatchGetBytes` (16 MB), or the service is
    * throttled, the keys not answered come back in `unprocessed` (not as an error); the caller
    * retries them.
    */
  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult]

  /** At most `ServiceLimits.DynamoBatchWriteItems` items with distinct keys and at most
    * `ServiceLimits.DynamoBatchWriteBytes` (16 MB) in total.
    */
  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult]

  /** Strongly consistent Query: items of one partition, optionally only sort keys starting with
    * `sortPrefix`; `limit` 1 to 1,000.
    */
  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage]
}
