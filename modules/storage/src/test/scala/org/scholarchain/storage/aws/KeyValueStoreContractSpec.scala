package org.scholarchain.storage.aws

import scala.collection.mutable

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.TableSchema
import org.scholarchain.storage.fake.InMemoryKeyValueStore

/** The behavioural `KeyValueStore` contract the loaders, `RunLedger` and the query runtime rely on
  * (P13B-B4): the three put conditions, strongly consistent reads, batch reads and writes, and
  * paged queries. Run against `InMemoryKeyValueStore` and against `DynamoKeyValueStore` over a
  * stateful local DynamoDB stub, so both answer the same way.
  */
abstract class KeyValueStoreContract(name: String) extends FunSuite {

  val ledger = "t-run-ledger"

  def fresh(): (KeyValueStore, () => Unit)

  private def withStore(body: KeyValueStore => Unit): Unit = {
    val (s, done) = fresh()
    try body(s)
    finally done()
  }

  private def step(run: String, s: String, version: Long, hash: String = "h1") = Item(
    Map(
      "runId" -> AttributeValue.S(run),
      "step" -> AttributeValue.S(s),
      "version" -> AttributeValue.num(version),
      "contentHash" -> AttributeValue.S(hash)
    )
  )
  private def key(run: String, s: String) =
    ItemKey("runId" -> AttributeValue.S(run), Some("step" -> AttributeValue.S(s)))

  test(s"$name: IfAbsent creates once; a second create is ConditionFailed and changes nothing") {
    withStore { s =>
      assertEquals(
        s.put(ledger, step("r", "a", 1), PutCondition.IfAbsent),
        Right(ItemPutOutcome.Created)
      )
      assert(
        s.put(ledger, step("r", "a", 1, "h2"), PutCondition.IfAbsent)
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      assertEquals(s.get(ledger, key("r", "a")), Right(Some(step("r", "a", 1))))
    }
  }

  test(
    s"$name: IfAbsentOrEqual confirms an equal hash (Unchanged) and refuses another (nothing overwritten)"
  ) {
    withStore { s =>
      assertEquals(
        s.put(ledger, step("r", "a", 1), PutCondition.IfAbsentOrEqual("contentHash")),
        Right(ItemPutOutcome.Created)
      )
      assertEquals(
        s.put(ledger, step("r", "a", 1), PutCondition.IfAbsentOrEqual("contentHash")),
        Right(ItemPutOutcome.Unchanged)
      )
      assert(
        s.put(ledger, step("r", "a", 1, "h2"), PutCondition.IfAbsentOrEqual("contentHash"))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      assertEquals(
        s.get(ledger, key("r", "a")).map(_.flatMap(_.string("contentHash"))),
        Right(Some("h1"))
      )
    }
  }

  test(
    s"$name: EvidenceLookup (P15-WO-04a item 6, P15-WO-13): the write condition creates, confirms the same bundle, refuses another with the same expiry; GetItem reads it back"
  ) {
    import org.scholarchain.storage.api.schema.EvidenceLookupRecord as L
    withStore { s =>
      val table = "t-evidence-lookup"
      val ev = "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
      val b1 = "eb-0123456789abcdef0123456789abcdef"
      val b2 = "eb-fedcba9876543210fedcba9876543210"
      def rec(b: String, x: Long) =
        L.of("course-client", ev, b, x).fold(e => fail(e.message), identity)
      def item(r: L) = L.toItem(r).fold(e => fail(e.message), identity)
      val first = rec(b1, 1800000000L)
      assertEquals(s.put(table, item(first), L.writeCondition), Right(ItemPutOutcome.Created))
      // the same bundle again, even with a later expiry: Unchanged, nothing written
      assertEquals(
        s.put(table, item(rec(b1, 1900000000L)), L.writeCondition),
        Right(ItemPutOutcome.Unchanged)
      )
      // another bundle for the same caller and evidence ID: refused, never overwritten
      assert(
        s.put(table, item(rec(b2, 1800000000L)), L.writeCondition)
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      val k = L.key("course-client", ev).fold(e => fail(e.message), identity)
      val stored = s.get(table, k).fold(e => fail(e.message), identity)
      assertEquals(stored, Some(item(first)))
      val now = java.time.Instant.ofEpochSecond(1700000000L)
      assertEquals(L.read(stored, "course-client", ev, now), Right(Some(first)))
      // another caller's key is another item: absent
      val other = L.key("other-client", ev).fold(e => fail(e.message), identity)
      assertEquals(s.get(table, other), Right(None))
    }
  }

  // ---- P15-WO-13: IfAbsentEqualOrLonger (design amendment 1) ---------------------------------

  private val Longer = PutCondition.IfAbsentEqualOrLonger("contentHash", "expiresAt")

  private def expiring(s: String, hash: String, exp: String) =
    Item(step("r", s, 1, hash).attributes.updated("expiresAt", AttributeValue.N(exp)))

  private def conditionFailed[A](x: Either[StorageError, A]): Boolean =
    x.left.exists(_.isInstanceOf[StorageError.ConditionFailed])

  test(
    s"$name: IfAbsentEqualOrLonger: absent Created; equal hash Unchanged (expiry kept); older stored expiry Replaced; equal or later refused"
  ) {
    withStore { s =>
      val k = key("r", "e")
      def stored = s.get(ledger, k).fold(e => fail(e.message), identity)
      assertEquals(s.put(ledger, expiring("e", "h1", "100"), Longer), Right(ItemPutOutcome.Created))
      // equal hash, even with a later expiry: Unchanged, nothing written, the stored expiry kept
      assertEquals(
        s.put(ledger, expiring("e", "h1", "500"), Longer),
        Right(ItemPutOutcome.Unchanged)
      )
      assertEquals(stored, Some(expiring("e", "h1", "100")))
      // another hash with an equal or an earlier expiry: refused, nothing written
      assert(conditionFailed(s.put(ledger, expiring("e", "h2", "100"), Longer)), "equal expiry")
      assert(conditionFailed(s.put(ledger, expiring("e", "h2", "99.5"), Longer)), "earlier")
      assert(conditionFailed(s.put(ledger, expiring("e", "h2", "100.0"), Longer)), "equal (N form)")
      assertEquals(stored, Some(expiring("e", "h1", "100")))
      // another hash with a strictly later expiry: Replaced, the new item is stored
      assertEquals(
        s.put(ledger, expiring("e", "h2", "100.5"), Longer),
        Right(ItemPutOutcome.Replaced)
      )
      assertEquals(stored, Some(expiring("e", "h2", "100.5")))
      // the replaced item is now the one compared: an equal hash is Unchanged, the old one refused
      assertEquals(
        s.put(ledger, expiring("e", "h2", "100.5"), Longer),
        Right(ItemPutOutcome.Unchanged)
      )
      assert(conditionFailed(s.put(ledger, expiring("e", "h1", "100"), Longer)))
      assertEquals(stored, Some(expiring("e", "h2", "100.5")))
    }
  }

  test(
    s"$name: IfAbsentEqualOrLonger: a stored item without a number expiry is never replaced; a new item without hash or number expiry is Invalid"
  ) {
    withStore { s =>
      // stored item with no expiry at all, and one whose expiry is a string
      assertEquals(
        s.put(ledger, step("r", "n", 1), PutCondition.IfAbsent),
        Right(ItemPutOutcome.Created)
      )
      assert(conditionFailed(s.put(ledger, expiring("n", "h2", "9999999999"), Longer)))
      val text = Item(step("r", "t", 1).attributes.updated("expiresAt", AttributeValue.S("1")))
      assertEquals(s.put(ledger, text, PutCondition.IfAbsent), Right(ItemPutOutcome.Created))
      assert(conditionFailed(s.put(ledger, expiring("t", "h2", "9999999999"), Longer)))
      assertEquals(s.get(ledger, key("r", "n")), Right(Some(step("r", "n", 1))))
      assertEquals(s.get(ledger, key("r", "t")), Right(Some(text)))
      // a new item without a number expiry, or without the hash: Invalid, nothing written
      def invalid(i: Item) =
        assert(s.put(ledger, i, Longer).left.exists(_.isInstanceOf[StorageError.Invalid]), i)
      invalid(step("r", "x", 1))
      invalid(Item(step("r", "x", 1).attributes.updated("expiresAt", AttributeValue.S("100"))))
      invalid(Item(step("r", "x", 1).attributes.updated("expiresAt", AttributeValue.N("soon"))))
      invalid(Item(expiring("x", "h1", "100").attributes - "contentHash"))
      assertEquals(s.get(ledger, key("r", "x")), Right(None))
    }
  }

  test(
    s"$name: IfAbsentEqualOrLonger: racing writers converge on the longest-lived item in either order"
  ) {
    Vector(true, false).foreach { shortFirst =>
      withStore { s =>
        val short = expiring("race", "h-short", "1000")
        val long = expiring("race", "h-long", "2000")
        val (a, b) = if (shortFirst) (short, long) else (long, short)
        assertEquals(s.put(ledger, a, Longer), Right(ItemPutOutcome.Created))
        val second = s.put(ledger, b, Longer)
        if (shortFirst) assertEquals(second, Right(ItemPutOutcome.Replaced))
        else assert(conditionFailed(second), second)
        assertEquals(s.get(ledger, key("r", "race")), Right(Some(long)), s"shortFirst=$shortFirst")
      }
    }
  }

  test(
    s"$name: EvidenceLookup (P15-WO-13, review finding 1): Monday's expired-but-present lookup is replaced by Tuesday's bundle"
  ) {
    import org.scholarchain.storage.api.schema.EvidenceLookupRecord as L
    withStore { s =>
      val table = "t-evidence-lookup"
      val ev = "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
      val monday = "eb-0123456789abcdef0123456789abcdef"
      val tuesday = "eb-fedcba9876543210fedcba9876543210"
      val day = 86400L
      val mon = java.time.Instant.parse("2026-11-16T09:00:00Z")
      val tue = mon.plusSeconds(day + 3600L) // Monday's job TTL has passed by one hour
      def item(b: String, x: Long) =
        L.toItem(L.of("course-client", ev, b, x).fold(e => fail(e.message), identity))
          .fold(e => fail(e.message), identity)
      val k = L.key("course-client", ev).fold(e => fail(e.message), identity)
      def readAt(t: java.time.Instant) =
        L.read(s.get(table, k).fold(e => fail(e.message), identity), "course-client", ev, t)
          .map(_.map(_.bundleId))
      val monItem = item(monday, mon.getEpochSecond + day)
      val tueItem = item(tuesday, tue.getEpochSecond + day)
      assertEquals(s.put(table, monItem, L.writeCondition), Right(ItemPutOutcome.Created))
      assertEquals(readAt(mon), Right(Some(monday)))
      // Tuesday: Monday's item is expired (a miss for the reader) but DynamoDB has not deleted it
      assertEquals(readAt(tue), Right(None))
      assertEquals(s.put(table, tueItem, L.writeCondition), Right(ItemPutOutcome.Replaced))
      assertEquals(readAt(tue), Right(Some(tuesday)))
      // a late Monday retry is refused and changes nothing; a Tuesday retry is Unchanged
      assert(conditionFailed(s.put(table, monItem, L.writeCondition)))
      assertEquals(s.put(table, tueItem, L.writeCondition), Right(ItemPutOutcome.Unchanged))
      assertEquals(s.get(table, k), Right(Some(tueItem)))
    }
  }

  test(s"$name: IfVersion replaces only at the expected version, with version + 1") {
    withStore { s =>
      s.put(ledger, step("r", "a", 1), PutCondition.IfAbsent)
      assertEquals(
        s.put(ledger, step("r", "a", 2, "h2"), PutCondition.IfVersion("version", 1)),
        Right(ItemPutOutcome.Replaced)
      )
      assert(
        s.put(ledger, step("r", "a", 2, "h3"), PutCondition.IfVersion("version", 1))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      assert(
        s.put(ledger, step("r", "a", 9), PutCondition.IfVersion("version", 2))
          .left
          .exists(_.isInstanceOf[StorageError.Invalid])
      )
      assert(
        s.put(ledger, step("r", "b", 2), PutCondition.IfVersion("version", 1))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed]),
        "no item"
      )
      assertEquals(s.get(ledger, key("r", "a")).map(_.flatMap(_.long("version"))), Right(Some(2L)))
    }
  }

  test(s"$name: batchPut then batchGet returns the items found; a missing key is simply absent") {
    withStore { s =>
      assertEquals(
        s.batchPut(ledger, Vector(step("r", "a", 1), step("r", "b", 1))),
        Right(BatchPutResult(Vector.empty))
      )
      val got =
        s.batchGet(ledger, Vector(key("r", "a"), key("r", "b"), key("r", "zz"))).toOption.get
      assertEquals(got.items.flatMap(_.string("step")).sorted, Vector("a", "b"))
      assertEquals(got.unprocessed, Vector.empty)
      assert(s.batchGet(ledger, Vector(key("r", "a"), key("r", "a"))).isLeft, "duplicate keys")
    }
  }

  test(s"$name: query pages one partition in sort-key order, with a sort prefix and a start key") {
    withStore { s =>
      Vector("vector-batch#3", "content", "vector-batch#1", "vector-batch#2").foreach(x =>
        s.put(ledger, step("r", x, 1), PutCondition.IfAbsent)
      )
      s.put(ledger, step("other", "vector-batch#9", 1), PutCondition.IfAbsent)
      val p1 = s
        .query(ledger, "runId" -> AttributeValue.S("r"), Some("vector-batch#"), 2, None)
        .toOption
        .get
      assertEquals(p1.items.flatMap(_.string("step")), Vector("vector-batch#1", "vector-batch#2"))
      assert(p1.next.isDefined)
      val p2 = s
        .query(ledger, "runId" -> AttributeValue.S("r"), Some("vector-batch#"), 2, p1.next)
        .toOption
        .get
      assertEquals(p2.items.flatMap(_.string("step")), Vector("vector-batch#3"))
      assertEquals(p2.next, None)
    }
  }

  test(s"$name: an unknown table is NotFound") {
    withStore(s =>
      assert(s.get("t-unknown", key("r", "a")).left.exists(_.isInstanceOf[StorageError.NotFound]))
    )
  }

  // ---- P13B-R4-06: DynamoDB number normalisation ----------------------------------------------

  /** An item whose numbers are written in non-canonical forms. */
  private def numbered(s: String) = Item(
    step("r", s, 1).attributes ++ Map(
      "score" -> AttributeValue.N("1.50"),
      "count" -> AttributeValue.N("007"),
      "zero" -> AttributeValue.N("0.000"),
      "nested" -> AttributeValue.M(
        Map(
          "x" -> AttributeValue.N("20.0"),
          "l" -> AttributeValue.L(Vector(AttributeValue.N("3.000"), AttributeValue.N("-0040.10")))
        )
      )
    )
  )

  test(s"$name: numbers are stored in the form DynamoDB returns (P13B-R4-06)") {
    withStore { s =>
      assertEquals(
        s.put(ledger, numbered("n"), PutCondition.IfAbsent),
        Right(ItemPutOutcome.Created)
      )
      val got = s.get(ledger, key("r", "n")).toOption.flatten.get
      assertEquals(got.attributes("score"), AttributeValue.N("1.5"))
      assertEquals(got.attributes("count"), AttributeValue.N("7"))
      assertEquals(got.attributes("zero"), AttributeValue.N("0"))
      assertEquals(
        got.attributes("nested"),
        AttributeValue.M(
          Map(
            "x" -> AttributeValue.N("20"),
            "l" -> AttributeValue.L(Vector(AttributeValue.N("3"), AttributeValue.N("-40.1")))
          )
        )
      )
    }
  }

  test(
    s"$name: a retried put whose response was lost is the same item, not ConditionFailed, " +
      "when the item carries non-canonical numbers (P13B-R4-06)"
  ) {
    withStore { s =>
      val lossy = new LoseFirstPutResponse(s)
      val r = org.scholarchain.storage.load.ConditionalPut.put(
        lossy,
        ledger,
        key("r", "n"),
        numbered("n"),
        PutCondition.IfAbsent,
        org.scholarchain.storage.load.RetryPolicy.Default,
        _ => ()
      )
      assertEquals(lossy.puts, 2, "the first put was applied, its response lost, the retry refused")
      assertEquals(r, Right(()))
      // A real conflict is still refused: another item at the same key.
      val other = Item(numbered("n").attributes.updated("score", AttributeValue.N("1.51")))
      val lossy2 = new LoseFirstPutResponse(s)
      lossy2.lose = 0
      assert(
        org.scholarchain.storage.load.ConditionalPut
          .put(
            lossy2,
            ledger,
            key("r", "n"),
            other,
            PutCondition.IfAbsent,
            org.scholarchain.storage.load.RetryPolicy.Default,
            _ => ()
          )
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
    }
  }

  test(s"$name: IfAbsentOrEqual compares a number hash attribute in canonical form (P13B-R4-06)") {
    withStore { s =>
      val i = Item(step("r", "q", 1).attributes.updated("rank", AttributeValue.N("1.0")))
      assertEquals(
        s.put(ledger, i, PutCondition.IfAbsentOrEqual("rank")),
        Right(ItemPutOutcome.Created)
      )
      assertEquals(
        s.put(ledger, i, PutCondition.IfAbsentOrEqual("rank")),
        Right(ItemPutOutcome.Unchanged)
      )
      val j = Item(i.attributes.updated("rank", AttributeValue.N("1.01")))
      assert(
        s.put(ledger, j, PutCondition.IfAbsentOrEqual("rank"))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
    }
  }
}

/** Applies the first `lose` puts, then reports them `Transient`, as when the response is lost. */
final class LoseFirstPutResponse(inner: KeyValueStore) extends KeyValueStore {
  var lose: Int = 1
  var puts: Int = 0
  def put(
      table: String,
      item: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] = {
    puts += 1
    val r = inner.put(table, item, condition)
    if (r.isRight && lose > 0) { lose -= 1; Left(StorageError.Transient("put", "response lost")) }
    else r
  }
  def get(table: String, key: ItemKey): Either[StorageError, Option[Item]] = inner.get(table, key)
  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    inner.batchGet(table, keys)
  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] =
    inner.batchPut(table, items)
  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage] = inner.query(table, partition, sortPrefix, limit, startAfter)
}

/** A stateful DynamoDB stub for exactly the expressions `DynamoKeyValueStore` sends
  * (`attribute_not_exists(#pk)`, `#v = :expected`, `attribute_not_exists(#pk) OR (#exp < :exp AND
  * NOT (#h = :h))` with `ReturnValues = ALL_OLD`, `#pk = :pk [AND begins_with(#sk, :prefix)]`),
  * with strongly consistent semantics. Anything else is answered `ValidationException`.
  *
  * Numbers (P13B-R4-06): like DynamoDB, the stub stores every `N` value normalised, with leading
  * and trailing zeroes trimmed (`"1.50"` is kept and returned as `"1.5"`, `"007"` as `"7"`), on
  * PutItem and BatchWriteItem, at any depth of `L` and `M`. Its own model (`java.math.BigDecimal`),
  * independent of the adapter's.
  */
final class DynamoStub(schemas: Map[String, TableSchema]) {
  private val tables = mutable.HashMap.empty[String, mutable.TreeMap[String, ujson.Obj]]

  private def normalised(v: ujson.Value): ujson.Value = v match {
    case o: ujson.Obj if o.obj.contains("N") =>
      val bd = new java.math.BigDecimal(o("N").str)
      ujson.Obj("N" -> (if (bd.signum == 0) "0" else bd.stripTrailingZeros.toPlainString))
    case o: ujson.Obj if o.obj.contains("L") =>
      ujson.Obj("L" -> ujson.Arr.from(o("L").arr.map(normalised)))
    case o: ujson.Obj if o.obj.contains("M") => ujson.Obj("M" -> normalisedItem(o("M").obj))
    case other                               => other
  }

  private def normalisedItem(m: collection.Map[String, ujson.Value]): ujson.Obj =
    ujson.Obj.from(m.toVector.map((k, v) => k -> normalised(v)))

  private def keyId(s: TableSchema, item: ujson.Value): String =
    ujson.write(item(s.partitionKey.name)) + "\u0000" + s.sortKey
      .map(k => ujson.write(item(k.name)))
      .getOrElse("")

  private def sortText(s: TableSchema, item: ujson.Value): String =
    s.sortKey
      .flatMap(k => item.obj.get(k.name))
      .map(v => v.obj.get("S").map(_.str).getOrElse(v("N").str))
      .getOrElse("")

  private def err(code: String, extra: String = "") =
    StubResponse.json(
      400,
      s"""{"__type":"com.amazonaws.dynamodb.v20120810#$code","message":"stub"$extra}"""
    )

  def handle(r: StubRequest): StubResponse = {
    val b = r.json
    val table = b.obj.get("TableName").map(_.str)
    def schema(t: String) = schemas.get(t)
    r.target.getOrElse("").stripPrefix("DynamoDB_20120810.") match {
      case "PutItem" =>
        schema(table.get) match {
          case None    => err("ResourceNotFoundException")
          case Some(s) =>
            val item = normalisedItem(b("Item").obj)
            val t = tables.getOrElseUpdate(table.get, mutable.TreeMap.empty)
            val id = keyId(s, item)
            val old = t.get(id)
            val names = b.obj
              .get("ExpressionAttributeNames")
              .map(_.obj.toMap.map((k, v) => k -> v.str))
              .getOrElse(Map.empty)
            val ok = b.obj.get("ConditionExpression").map(_.str) match {
              case Some("attribute_not_exists(#pk)") =>
                old.forall(o => !o.obj.contains(names("#pk")))
              case Some("#v = :expected") =>
                old.exists(o =>
                  o.obj.get(names("#v")).contains(b("ExpressionAttributeValues")(":expected"))
                )
              case Some("attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))") =>
                // DynamoDB: a comparison with a missing attribute, or of an N with another type,
                // is false; numbers compare numerically, other values by type and value.
                val values = b("ExpressionAttributeValues").obj
                def num(v: ujson.Value) = v.obj.get("N").map(n => new java.math.BigDecimal(n.str))
                old.forall(o => !o.obj.contains(names("#pk"))) || old.exists { o =>
                  val older = (o.obj.get(names("#exp")).flatMap(num), num(values(":exp"))) match {
                    case (Some(stored), Some(mine)) => stored.compareTo(mine) < 0
                    case _                          => false
                  }
                  val equal = o.obj.get(names("#h")).contains(normalised(values(":h")))
                  older && !equal
                }
              case None    => true
              case Some(_) => return err("ValidationException")
            }
            val allOld = b.obj.get("ReturnValues").map(_.str).contains("ALL_OLD")
            if (ok) {
              t.update(id, item)
              if (allOld && old.isDefined)
                StubResponse.json(200, s"""{"Attributes":${ujson.write(old.get)}}""")
              else StubResponse.json(200, "{}")
            } else if (
              b.obj
                .get("ReturnValuesOnConditionCheckFailure")
                .map(_.str)
                .contains("ALL_OLD") && old.isDefined
            )
              err("ConditionalCheckFailedException", s""","Item":${ujson.write(old.get)}""")
            else err("ConditionalCheckFailedException")
        }
      case "GetItem" =>
        if (!b.obj.get("ConsistentRead").exists(_.bool)) err("ValidationException")
        else
          schema(table.get) match {
            case None    => err("ResourceNotFoundException")
            case Some(s) =>
              tables.get(table.get).flatMap(_.get(keyId(s, normalisedItem(b("Key").obj)))) match {
                case Some(i) => StubResponse.json(200, s"""{"Item":${ujson.write(i)}}""")
                case None    => StubResponse.json(200, "{}")
              }
          }
      case "BatchWriteItem" =>
        val all = b("RequestItems").obj
        all.foreach { (t, ws) =>
          val s = schemas(t)
          ws.arr.foreach { w =>
            val item = normalisedItem(w("PutRequest")("Item").obj)
            tables.getOrElseUpdate(t, mutable.TreeMap.empty).update(keyId(s, item), item)
          }
        }
        StubResponse.json(200, """{"UnprocessedItems":{}}""")
      case "BatchGetItem" =>
        val all = b("RequestItems").obj
        val out = all.map { (t, ka) =>
          val s = schemas(t)
          val found = ka("Keys").arr.flatMap(k =>
            tables.get(t).flatMap(_.get(keyId(s, normalisedItem(k.obj))))
          )
          s""""$t":[${found.map(ujson.write(_)).mkString(",")}]"""
        }
        StubResponse.json(200, s"""{"Responses":{${out.mkString(",")}},"UnprocessedKeys":{}}""")
      case "Query" =>
        schema(table.get) match {
          case None    => err("ResourceNotFoundException")
          case Some(s) =>
            val names = b("ExpressionAttributeNames").obj.toMap.map((k, v) => k -> v.str)
            val values = b("ExpressionAttributeValues").obj
            val prefix = values.get(":prefix").map(_("S").str)
            val limit = b("Limit").num.toInt
            val start = b.obj.get("ExclusiveStartKey").map(k => sortText(s, k))
            val rows = tables
              .get(table.get)
              .map(_.values.toVector)
              .getOrElse(Vector.empty)
              .filter(i => i.obj.get(names("#pk")).contains(values(":pk")))
              .filter(i => prefix.forall(p => sortText(s, i).startsWith(p)))
              .sortBy(i => sortText(s, i))
              .filter(i => start.forall(st => sortText(s, i) > st))
            val page = rows.take(limit)
            val last =
              if (rows.size > limit) {
                val l = page.last
                val keys = (Vector(s.partitionKey.name) ++ s.sortKey.map(_.name)).map(n =>
                  s""""$n":${ujson.write(l(n))}"""
                )
                s""","LastEvaluatedKey":{${keys.mkString(",")}}"""
              } else ""
            StubResponse.json(
              200,
              s"""{"Items":[${page.map(ujson.write(_)).mkString(",")}],"Count":${page.size}$last}"""
            )
        }
      case _ => err("UnknownOperationException")
    }
  }
}

class InMemoryKeyValueStoreContractSpec extends KeyValueStoreContract("in-memory") {
  def fresh(): (KeyValueStore, () => Unit) = {
    val schemas = LiveClients.tableSchemas(StubKit.config("http://127.0.0.1:1"))
    (new InMemoryKeyValueStore(schemas), () => ())
  }
}

class DynamoKeyValueStoreContractSpec extends KeyValueStoreContract("DynamoDB over the stub") {
  def fresh(): (KeyValueStore, () => Unit) = {
    val schemas = LiveClients.tableSchemas(StubKit.config("http://127.0.0.1:1"))
    val stub = new DynamoStub(schemas)
    val server = new StubServer(stub.handle)
    val clients =
      LiveClients.stubbed(StubKit.config(server.url), StubKit.Identity).toOption.get
    (clients.keyValues, () => { clients.close(); server.close() })
  }
}
