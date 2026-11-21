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

  /** DynamoDB's own number limits: at most 38 significant digits, magnitude 1E-130 to 9.99E+125. */
  private val MaxDigits = 38
  private val MinExponent = -130
  private val MaxExponent = 125

  /** The text DynamoDB stores and returns for the number `text` (P13B-R4-06): leading and trailing
    * zeroes trimmed, plain notation, zero as `"0"` (`"1.50"` is `"1.5"`, `"007"` is `"7"`,
    * `"-0040.10"` is `"-40.1"`, `"0.000"` is `"0"`). Text that is not a decimal number, or a number
    * outside DynamoDB's precision or range, is returned unchanged: the service refuses it
    * (`ValidationException`), so there is no stored form to match.
    */
  def canonicalNumber(text: String): String =
    if (text == null || text.isEmpty || text.length > 200) text
    else
      try {
        val bd = new java.math.BigDecimal(text)
        if (bd.signum == 0) "0"
        else {
          val s = bd.stripTrailingZeros
          val exponent = s.precision - s.scale - 1
          if (s.precision > MaxDigits || exponent < MinExponent || exponent > MaxExponent) text
          else s.toPlainString
        }
      } catch { case _: NumberFormatException | _: ArithmeticException => text }

  /** `v` with every `N` value, at any depth of `L` and `M`, in `canonicalNumber` form. */
  def canonical(v: AttributeValue): AttributeValue = v match {
    case N(n)  => N(canonicalNumber(n))
    case L(vs) => L(vs.map(canonical))
    case M(m)  => M(m.map((k, x) => k -> canonical(x)))
    case other => other
  }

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

  /** The item as DynamoDB stores it: every number in `AttributeValue.canonicalNumber` form. Two
    * items are the same stored item when their canonical forms are equal (P13B-R4-06).
    */
  def canonical: Item = Item(attributes.map((k, v) => k -> AttributeValue.canonical(v)))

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

  /** Create, confirm an identical item, or replace a shorter-lived one (P15-WO-13; design amendment
    * 1 of `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`). Outcomes, in
    * this order:
    *   - no stored item: `Created`;
    *   - the stored `hashAttribute` equals the new one (canonical compare, as `IfAbsentOrEqual`):
    *     `Unchanged`, nothing written (the stored `expiryAttribute` is kept, even when older);
    *   - the stored `expiryAttribute` is a number strictly less than the new item's: `Replaced`,
    *     the stored item is overwritten (this includes an item already past its TTL that DynamoDB
    *     has not deleted yet);
    *   - otherwise (the stored expiry is equal, later, missing or not a number): `ConditionFailed`,
    *     nothing written.
    *
    * ONE atomic conditional PutItem, `attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h =
    * :h))`, so writers racing on one key converge on the item with the latest expiry. The new item
    * must carry `hashAttribute` and a number `expiryAttribute`; otherwise the put is `Invalid`
    * before any call.
    */
  case IfAbsentEqualOrLonger(hashAttribute: String, expiryAttribute: String)

  /** Optimistic state transition: `<attribute> = :expected`. The item is replaced with the new one,
    * whose `<attribute>` must be `expected + 1`. Used only for records whose contract is a state
    * machine (RunLedger steps and the RunLedger run lease, ArtifactRegistry pointers, QueryJob
    * items).
    */
  case IfVersion(attribute: String, expected: Long)
}

object PutCondition {

  /** The number value of `item`'s `attribute` (an `N` that parses as a decimal), as
    * `IfAbsentEqualOrLonger` compares it; `None` for a missing or non-number attribute.
    */
  def numberOf(item: Item, attribute: String): Option[BigDecimal] =
    item.attributes.get(attribute).collect { case AttributeValue.N(n) => n }.flatMap { n =>
      try Some(BigDecimal(n))
      catch { case _: NumberFormatException => None }
    }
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
  * the Spark loader tables, the query runtime tables QueryJob and IdempotencyKey, and the shared
  * EvidenceLookup table (schemas in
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
