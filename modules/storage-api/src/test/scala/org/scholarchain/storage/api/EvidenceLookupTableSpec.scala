package org.scholarchain.storage.api

import java.time.Instant

import munit.FunSuite

import org.scholarchain.core.StableIds
import org.scholarchain.core.config.DynamoDbConfig
import org.scholarchain.storage.api.schema.*

/** Contract tests for the shared `EvidenceLookup` table (P15-WO-04a item 6). Every name is checked
  * against the binding design `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-
  * lookup.md` (logical table `EvidenceLookup`, config key `evidenceLookup`, partition key
  * `lookupKey`, attributes `bundleId`, `expiresAt`, `schemaVersion`, write rule (amendment 1,
  * P15-WO-13) IfAbsentEqualOrLonger(bundleId, expiresAt), disposable, access GetItem(lookupKey))
  * and against core (`DynamoDbConfig.EvidenceLookupTable`, `StableIds.evidenceLookupKey`).
  */
class EvidenceLookupTableSpec extends FunSuite {

  private val t = Tables.EvidenceLookup
  private val principal = "course-client"
  private val ev = "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
  private val bundle = "eb-0123456789abcdef0123456789abcdef"
  private val otherBundle = "eb-fedcba9876543210fedcba9876543210"
  private val t0 = Instant.parse("2026-11-20T10:00:00Z")
  private val expires = t0.getEpochSecond + 3600L

  private def ok[A](x: Either[StorageError, A]): A = x.fold(e => fail(e.message), identity)

  private def refused[A](x: Either[StorageError, A], fragment: String): Unit = x match {
    case Left(e)  => assert(e.message.contains(fragment), e.message)
    case Right(a) => fail(s"expected a refusal containing '$fragment', got $a")
  }

  test("schema: the design's names, key, TTL, disposable, write rule and access pattern") {
    assertEquals(
      (t.id, t.partitionKey, t.sortKey),
      ("EvidenceLookup", KeyAttribute("lookupKey", KeyType.S), None)
    )
    assertEquals((t.ttlAttribute, t.disposable), (Some("expiresAt"), true))
    assert(t.writeRule.startsWith("IfAbsentEqualOrLonger(bundleId, expiresAt)"), t.writeRule)
    assert(t.writeRule.contains("strictly earlier expiresAt is replaced"), t.writeRule)
    assertEquals(t.accessPatterns.size, 1)
    assert(t.accessPatterns.head.startsWith("GetItem(lookupKey"), t.accessPatterns)
    assert(t.accessPatterns.head.contains("expiresAt <= now"))
    assertEquals(TableSchema.violations(t), Vector.empty)
    assertEquals(t.recordContract, None)
    assertEquals(
      EvidenceLookupRecord.Attributes,
      Vector("lookupKey", "bundleId", "expiresAt", "schemaVersion")
    )
    assertEquals(
      EvidenceLookupRecord.writeCondition,
      PutCondition.IfAbsentEqualOrLonger("bundleId", "expiresAt")
    )
    EvidenceLookupRecord.Attributes.foreach(a => assert(!RuntimeFields.secretLikeName(a), a))
    // core's config contract names the same logical table under the design's config key
    assertEquals(DynamoDbConfig.EvidenceLookupTable, ("evidenceLookup", t.id))
  }

  test(
    "registry: defined and accepted by TableNames, but not required (sixteen-table configs still build)"
  ) {
    assert(Tables.defined.contains(t))
    assertEquals(Tables.defined.map(_.id).distinct.size, Tables.defined.size)
    assert(!Tables.all.contains(t) && !Tables.queryRuntime.contains(t))
    assert(!DynamoDbConfig.LogicalTableIds.contains(t.id))
    // a configuration without dynamoDb.evidenceLookup: the sixteen names alone still build
    val sixteen = Tables.all.map(x => x.id -> s"t-${x.id}").toMap
    val names = ok(TableNames.of(sixteen))
    assert(names.of(t).isLeft, "no physical name: the lookup is simply not configured")
    // with it (the core view `evidenceLookupByLogicalId` has exactly this shape)
    val all = ok(TableNames.of(sixteen ++ Map("EvidenceLookup" -> "t-evidence-lookup")))
    assertEquals(all.of(t), Right("t-evidence-lookup"))
    assert(
      TableNames.of(sixteen ++ Map("EvidenceLookup" -> "t-RunLedger")).isLeft,
      "distinct names"
    )
  }

  test(
    "key: core's StableIds.evidenceLookupKey, the independent golden value, one item per caller"
  ) {
    val k = ok(EvidenceLookupRecord.lookupKey(principal, ev))
    // golden from the P15-WO-11 report (independent Python implementation)
    assertEquals(k, "el-7cf5cac5e7ff209f62d2ab975e42e8ff")
    assertEquals(StableIds.evidenceLookupKey(principal, ev), Right(k))
    assertEquals(
      ok(EvidenceLookupRecord.key(principal, ev)),
      ItemKey("lookupKey" -> AttributeValue.S(k), None)
    )
    assertNotEquals(ok(EvidenceLookupRecord.lookupKey("other-client", ev)), k)
    assert(TableNames.bytes(k) <= ServiceLimits.DynamoPartitionKeyBytes)
    // malformed inputs are refused without echoing them
    refused(EvidenceLookupRecord.lookupKey(" padded ", ev), "principal")
    refused(EvidenceLookupRecord.lookupKey(principal, "not-an-evidence-id"), "evidenceId")
    EvidenceLookupRecord
      .lookupKey(principal, "not-an-evidence-id")
      .left
      .foreach(e => assert(!e.message.contains("not-an-evidence-id"), e.message))
  }

  test(
    "item: round trip, exactly the declared attributes, refusals of malformed records and items"
  ) {
    val r = ok(EvidenceLookupRecord.of(principal, ev, bundle, expires))
    val item = ok(EvidenceLookupRecord.toItem(r))
    assertEquals(item.attributes.keySet, EvidenceLookupRecord.Attributes.toSet)
    assertEquals(item.string("schemaVersion"), Some("evidence-lookup-v1"))
    assertEquals(item.long("expiresAt"), Some(expires))
    assertEquals(ok(ItemKey.of(t, item)), ok(EvidenceLookupRecord.key(principal, ev)))
    assertEquals(ok(EvidenceLookupRecord.fromItem(item)), r)
    assert(item.sizeBytes < 200L, item.sizeBytes.toString)

    refused(EvidenceLookupRecord.of(principal, ev, "not-a-bundle", expires), "bundleId")
    refused(EvidenceLookupRecord.of(principal, ev, bundle, 0L), "expiresAt")
    refused(EvidenceLookupRecord.toItem(r.copy(lookupKey = "el-short")), "lookupKey")
    refused(
      EvidenceLookupRecord.fromItem(Item(item.attributes + ("principal" -> AttributeValue.S("x")))),
      "undeclared attributes: principal"
    )
    refused(
      EvidenceLookupRecord.fromItem(
        Item(item.attributes + ("schemaVersion" -> AttributeValue.S("evidence-lookup-v2")))
      ),
      "schema evidence-lookup-v2"
    )
    refused(EvidenceLookupRecord.fromItem(Item(item.attributes - "bundleId")), "lacks bundleId")
    refused(
      EvidenceLookupRecord.fromItem(Item(item.attributes + ("expiresAt" -> AttributeValue.S("1")))),
      "lacks expiresAt"
    )
  }

  test("read: the live record; absent or expired is None; another key's item is refused") {
    val r = ok(EvidenceLookupRecord.of(principal, ev, bundle, expires))
    val item = ok(EvidenceLookupRecord.toItem(r))
    assertEquals(EvidenceLookupRecord.read(Some(item), principal, ev, t0), Right(Some(r)))
    assertEquals(EvidenceLookupRecord.read(None, principal, ev, t0), Right(None))
    val atExpiry = Instant.ofEpochSecond(expires)
    assertEquals(EvidenceLookupRecord.read(Some(item), principal, ev, atExpiry), Right(None))
    refused(
      EvidenceLookupRecord.read(Some(item), "other-client", ev, t0),
      "not the item of this key"
    )
    refused(EvidenceLookupRecord.read(Some(item), principal, "bad", t0), "evidenceId")
  }

  test(
    "write rule over a conditional store (amendment 1): absent Created, same bundle Unchanged, a longer-lived bundle Replaced, otherwise refused"
  ) {
    // a minimal store honouring IfAbsentEqualOrLonger, as both KeyValueStore adapters do (storage's
    // KeyValueStoreContract runs the same rule against the in-memory fake and the DynamoDB stub)
    var items = Map.empty[ItemKey, Item]
    def put(item: Item): Either[StorageError, ItemPutOutcome] =
      ItemKey.of(t, item).flatMap { k =>
        (EvidenceLookupRecord.writeCondition, items.get(k)) match {
          case (PutCondition.IfAbsentEqualOrLonger(_, _), None) =>
            items += k -> item; Right(ItemPutOutcome.Created)
          case (PutCondition.IfAbsentEqualOrLonger(h, _), Some(old))
              if old.string(h) == item.string(h) =>
            Right(ItemPutOutcome.Unchanged)
          case (PutCondition.IfAbsentEqualOrLonger(_, x), Some(old))
              if PutCondition
                .numberOf(old, x)
                .exists(o => PutCondition.numberOf(item, x).exists(o < _)) =>
            items += k -> item; Right(ItemPutOutcome.Replaced)
          case _ => Left(StorageError.ConditionFailed(t.id, "exists with another bundleId"))
        }
      }
    def item(b: String, x: Long) =
      ok(EvidenceLookupRecord.toItem(ok(EvidenceLookupRecord.of(principal, ev, b, x))))
    assertEquals(put(item(bundle, expires)), Right(ItemPutOutcome.Created))
    assertEquals(put(item(bundle, expires + 60)), Right(ItemPutOutcome.Unchanged))
    assert(put(item(otherBundle, expires)).isLeft, "equal expiry: refused")
    assert(put(item(otherBundle, expires - 1)).isLeft, "earlier expiry: refused")
    assertEquals(items.values.toVector, Vector(item(bundle, expires)), "nothing overwritten")
    // the reviewer's Monday/Tuesday case: the first item has expired (a miss for the reader) but
    // is still stored; the later job's bundle, expiring later, replaces it and is read back
    val later = t0.plusSeconds(7200L)
    assertEquals(
      EvidenceLookupRecord.read(items.values.headOption, principal, ev, later),
      Right(None)
    )
    val tuesday = item(otherBundle, later.getEpochSecond + 3600L)
    assertEquals(put(tuesday), Right(ItemPutOutcome.Replaced))
    assertEquals(
      EvidenceLookupRecord
        .read(items.values.headOption, principal, ev, later)
        .map(_.map(_.bundleId)),
      Right(Some(otherBundle))
    )
  }

  test("numberOf: an N attribute that parses as a decimal; anything else is None") {
    val i = Item(
      Map(
        "a" -> AttributeValue.N("1800000000"),
        "b" -> AttributeValue.N("1.50"),
        "c" -> AttributeValue.S("1"),
        "d" -> AttributeValue.N("soon")
      )
    )
    assertEquals(PutCondition.numberOf(i, "a"), Some(BigDecimal(1800000000L)))
    assertEquals(PutCondition.numberOf(i, "b"), Some(BigDecimal("1.5")))
    assertEquals(PutCondition.numberOf(i, "c"), None)
    assertEquals(PutCondition.numberOf(i, "d"), None)
    assertEquals(PutCondition.numberOf(i, "missing"), None)
  }

  test("job link: the job caller's key, the job's result bundle, and a TTL at least the job's") {
    val job = ok(
      QueryJobRecord.create(
        "job-01JCX9ABCDEF",
        "qry-0001731664800000abcdef0123456789",
        "session-1",
        principal,
        "query.v1",
        org.scholarchain.core.Hashing.textHash("{}"),
        t0,
        3600L
      )
    ).record
    val done = job.copy(result =
      Some(JobResult(org.scholarchain.core.Hashing.textHash("a"), Some(bundle), None))
    )
    val r = ok(EvidenceLookupRecord.of(principal, ev, bundle, done.expiresAt))
    assertEquals(EvidenceLookupRecord.jobLinkViolations(r, ev, done), Vector.empty)
    assertEquals(
      EvidenceLookupRecord.jobLinkViolations(r.copy(expiresAt = done.expiresAt - 1), ev, done),
      Vector("the lookup expires before its job")
    )
    assertEquals(
      EvidenceLookupRecord.jobLinkViolations(r.copy(bundleId = otherBundle), ev, done),
      Vector("bundleId is not the job's result bundle")
    )
    assertEquals(
      EvidenceLookupRecord.jobLinkViolations(r, ev, done.copy(principal = "other-client")),
      Vector("lookupKey is not the job caller's key of this evidence ID")
    )
    assert(
      EvidenceLookupRecord
        .jobLinkViolations(r, ev, job)
        .contains("bundleId is not the job's result bundle")
    )
  }
}
