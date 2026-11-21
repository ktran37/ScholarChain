package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.storage.api.*

/** P13B-B4: the DynamoDB `KeyValueStore` adapter against a local stub (AWS JSON 1.0 protocol): the
  * target and body of each operation, the parsing of recorded-shape answers, and the error mapping.
  */
class DynamoKeyValueStoreSpec extends FunSuite {

  private val table = "t-run-ledger"
  private val key =
    ItemKey("runId" -> AttributeValue.S("run-a"), Some("step" -> AttributeValue.S("content")))
  private val item = Item(
    Map(
      "runId" -> AttributeValue.S("run-a"),
      "step" -> AttributeValue.S("content"),
      "version" -> AttributeValue.N("2"),
      "contentHash" -> AttributeValue.S("h1"),
      "flags" -> AttributeValue.L(Vector(AttributeValue.Bool(true))),
      "detail" -> AttributeValue.M(Map("k" -> AttributeValue.S("v")))
    )
  )
  private val itemJson =
    """{"runId":{"S":"run-a"},"step":{"S":"content"},"version":{"N":"2"},"contentHash":{"S":"h1"},"flags":{"L":[{"BOOL":true}]},"detail":{"M":{"k":{"S":"v"}}}}"""

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, KeyValueStore) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c.keyValues))
    finally server.close()
  }

  private def ok(js: String) = StubResponse.json(200, js)
  private def err(status: Int, code: String) = StubResponse.awsJsonError(status, code)

  test(
    "PutItem IfAbsent: target, table, item, attribute_not_exists on the partition key, SigV4 dynamodb"
  ) {
    withStub(_ => ok("{}")) { (server, s) =>
      assertEquals(s.put(table, item, PutCondition.IfAbsent), Right(ItemPutOutcome.Created))
      val r = server.requests.head
      assertEquals(r.target, Some("DynamoDB_20120810.PutItem"))
      assertEquals(r.signedService, Some("dynamodb"))
      val b = r.json
      assertEquals(b("TableName").str, table)
      assertEquals(b("ConditionExpression").str, "attribute_not_exists(#pk)")
      assertEquals(b("ExpressionAttributeNames")("#pk").str, "runId")
      assertEquals(b("Item"), ujson.read(itemJson))
    }
  }

  test("PutItem IfAbsent refused: ConditionalCheckFailed is ConditionFailed, nothing retried") {
    withStub(_ => err(400, "ConditionalCheckFailedException")) { (server, s) =>
      assert(
        s.put(table, item, PutCondition.IfAbsent)
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      assertEquals(server.requests.size, 1)
    }
  }

  test(
    "PutItem IfAbsentOrEqual: ALL_OLD on refusal; an equal hash is Unchanged, another is ConditionFailed"
  ) {
    var stored = itemJson
    withStub { _ =>
      StubResponse.json(
        400,
        s"""{"__type":"com.amazonaws.dynamodb.v20120810#ConditionalCheckFailedException","message":"refused","Item":$stored}"""
      )
    } { (server, s) =>
      assertEquals(
        s.put(table, item, PutCondition.IfAbsentOrEqual("contentHash")),
        Right(ItemPutOutcome.Unchanged)
      )
      assertEquals(server.requests.head.json("ReturnValuesOnConditionCheckFailure").str, "ALL_OLD")
      stored = itemJson.replace("\"h1\"", "\"h2\"")
      assert(
        s.put(table, item, PutCondition.IfAbsentOrEqual("contentHash"))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
    }
  }

  // ---- P15-WO-13: IfAbsentEqualOrLonger ------------------------------------------------------

  private val longer = PutCondition.IfAbsentEqualOrLonger("contentHash", "expiresAt")
  private val expiringItem =
    Item(item.attributes.updated("expiresAt", AttributeValue.N("1800000000.0")))
  private def storedJson(hash: String, exp: String) =
    itemJson
      .replace("\"h1\"", s"\"$hash\"")
      .stripSuffix("}") + s""","expiresAt":{"N":"$exp"}}"""

  test(
    "PutItem IfAbsentEqualOrLonger: one conditional PutItem, the exact expression, names and values, ALL_OLD both ways"
  ) {
    withStub(_ => ok("{}")) { (server, s) =>
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Created))
      assertEquals(server.requests.size, 1, "one call")
      val r = server.requests.head
      assertEquals(r.target, Some("DynamoDB_20120810.PutItem"))
      val b = r.json
      assertEquals(b("TableName").str, table)
      assertEquals(
        b("ConditionExpression").str,
        "attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))"
      )
      assertEquals(
        b("ExpressionAttributeNames"),
        ujson.read("""{"#pk":"runId","#exp":"expiresAt","#h":"contentHash"}""")
      )
      // :exp in the form DynamoDB stores ("1800000000.0" is "1800000000"); :h the new item's hash
      assertEquals(
        b("ExpressionAttributeValues"),
        ujson.read("""{":exp":{"N":"1800000000"},":h":{"S":"h1"}}""")
      )
      assertEquals(b("ReturnValues").str, "ALL_OLD")
      assertEquals(b("ReturnValuesOnConditionCheckFailure").str, "ALL_OLD")
      assertEquals(b("Item")("expiresAt")("N").str, "1800000000")
    }
  }

  test(
    "PutItem IfAbsentEqualOrLonger: no Attributes is Created, ALL_OLD Attributes is Replaced"
  ) {
    var answer = "{}"
    withStub(_ => ok(answer)) { (_, s) =>
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Created))
      answer = """{"Attributes":{}}"""
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Created))
      answer = s"""{"Attributes":${storedJson("h0", "1700000000")}}"""
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Replaced))
    }
  }

  test(
    "PutItem IfAbsentEqualOrLonger refused: an equal hash is Unchanged, another ConditionFailed; no Item: strongly consistent GetItem"
  ) {
    var refusal = s""","Item":${storedJson("h1", "1700000000")}"""
    var getAnswer = "{}"
    withStub { r =>
      if (r.target.contains("DynamoDB_20120810.GetItem")) ok(getAnswer)
      else
        StubResponse.json(
          400,
          s"""{"__type":"com.amazonaws.dynamodb.v20120810#ConditionalCheckFailedException","message":"refused"$refusal}"""
        )
    } { (server, s) =>
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Unchanged))
      refusal = s""","Item":${storedJson("h2", "1900000000")}"""
      assert(
        s.put(table, expiringItem, longer)
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      assertEquals(server.requests.size, 2, "no read-back when the refusal carries the item")
      server.clear()
      refusal = ""
      getAnswer = s"""{"Item":${storedJson("h1", "1700000000")}}"""
      assertEquals(s.put(table, expiringItem, longer), Right(ItemPutOutcome.Unchanged))
      assertEquals(
        server.requests.map(_.target),
        Vector(Some("DynamoDB_20120810.PutItem"), Some("DynamoDB_20120810.GetItem"))
      )
      assertEquals(server.requests(1).json("ConsistentRead").bool, true)
      getAnswer = "{}"
      assert(
        s.put(table, expiringItem, longer).left.exists(_.isInstanceOf[StorageError.Transient]),
        "refused for an item that is not there"
      )
    }
  }

  test(
    "PutItem IfAbsentEqualOrLonger: a new item without a number expiry or without the hash is Invalid, no request sent"
  ) {
    withStub(_ => ok("{}")) { (server, s) =>
      Vector(
        item,
        Item(item.attributes.updated("expiresAt", AttributeValue.S("1800000000"))),
        Item(item.attributes.updated("expiresAt", AttributeValue.N("tomorrow"))),
        Item(expiringItem.attributes - "contentHash")
      ).foreach { i =>
        assert(s.put(table, i, longer).left.exists(_.isInstanceOf[StorageError.Invalid]), i)
      }
      assertEquals(server.requests.size, 0, "refused before any request")
    }
  }

  test(
    "PutItem IfVersion: #v = :expected with the expected number; the new version must be expected + 1"
  ) {
    withStub(_ => ok("{}")) { (server, s) =>
      assertEquals(
        s.put(table, item, PutCondition.IfVersion("version", 1)),
        Right(ItemPutOutcome.Replaced)
      )
      val b = server.requests.head.json
      assertEquals(b("ConditionExpression").str, "#v = :expected")
      assertEquals(b("ExpressionAttributeNames")("#v").str, "version")
      assertEquals(b("ExpressionAttributeValues")(":expected")("N").str, "1")
      server.clear()
      assert(s.put(table, item, PutCondition.IfVersion("version", 5)).isLeft)
      assertEquals(server.requests.size, 0, "refused before any request")
    }
  }

  test(
    "GetItem: ConsistentRead true and the key; parses S, N, BOOL, L and M; an empty answer is None"
  ) {
    var answer = s"""{"Item":$itemJson}"""
    withStub(_ => ok(answer)) { (server, s) =>
      assertEquals(s.get(table, key), Right(Some(item)))
      val b = server.requests.head.json
      assertEquals(server.requests.head.target, Some("DynamoDB_20120810.GetItem"))
      assertEquals(b("ConsistentRead").bool, true)
      assertEquals(b("Key"), ujson.read("""{"runId":{"S":"run-a"},"step":{"S":"content"}}"""))
      answer = "{}"
      assertEquals(s.get(table, key), Right(None))
    }
  }

  test("a stored attribute of a type the port does not read (SS) is Invalid") {
    withStub(_ => ok("""{"Item":{"runId":{"S":"a"},"step":{"S":"b"},"tags":{"SS":["x"]}}}""")) {
      (_, s) =>
        assert(s.get(table, key).left.exists(_.isInstanceOf[StorageError.Invalid]))
    }
  }

  test("BatchGetItem: ConsistentRead true per table; UnprocessedKeys come back, not as an error") {
    val k2 =
      ItemKey("runId" -> AttributeValue.S("run-b"), Some("step" -> AttributeValue.S("content")))
    withStub(_ =>
      ok(
        s"""{"Responses":{"$table":[$itemJson]},"UnprocessedKeys":{"$table":{"Keys":[{"runId":{"S":"run-b"},"step":{"S":"content"}}],"ConsistentRead":true}}}"""
      )
    ) { (server, s) =>
      assertEquals(
        s.batchGet(table, Vector(key, k2)),
        Right(BatchGetResult(Vector(item), Vector(k2)))
      )
      val b = server.requests.head.json
      assertEquals(b("RequestItems")(table)("ConsistentRead").bool, true)
      assertEquals(b("RequestItems")(table)("Keys").arr.size, 2)
      server.clear()
      assert(s.batchGet(table, Vector(key, key)).isLeft)
      assert(s.batchGet(table, Vector.fill(101)(key)).isLeft)
      assertEquals(server.requests.size, 0)
    }
  }

  test("BatchWriteItem: put requests only; UnprocessedItems come back") {
    withStub(_ => ok(s"""{"UnprocessedItems":{"$table":[{"PutRequest":{"Item":$itemJson}}]}}""")) {
      (server, s) =>
        assertEquals(s.batchPut(table, Vector(item)), Right(BatchPutResult(Vector(item))))
        val w = server.requests.head.json("RequestItems")(table).arr
        assertEquals(w.size, 1)
        assert(w.head.obj.contains("PutRequest") && !w.head.obj.contains("DeleteRequest"))
        server.clear()
        assert(s.batchPut(table, Vector.fill(26)(item)).isLeft)
        assertEquals(server.requests.size, 0)
    }
  }

  test(
    "Query: key condition with begins_with, ConsistentRead, ascending, Limit, ExclusiveStartKey; LastEvaluatedKey parsed"
  ) {
    withStub(_ =>
      ok(
        s"""{"Items":[$itemJson],"Count":1,"LastEvaluatedKey":{"runId":{"S":"run-a"},"step":{"S":"content"}}}"""
      )
    ) { (server, s) =>
      val p = s
        .query(table, "runId" -> AttributeValue.S("run-a"), Some("vector-batch#"), 10, Some(key))
        .toOption
        .get
      assertEquals(p, QueryPage(Vector(item), Some(key)))
      val b = server.requests.head.json
      assertEquals(b("KeyConditionExpression").str, "#pk = :pk AND begins_with(#sk, :prefix)")
      assertEquals(
        (b("ConsistentRead").bool, b("ScanIndexForward").bool, b("Limit").num),
        (true, true, 10.0)
      )
      assertEquals(b("ExpressionAttributeValues")(":prefix")("S").str, "vector-batch#")
      assertEquals(
        b("ExclusiveStartKey"),
        ujson.read("""{"runId":{"S":"run-a"},"step":{"S":"content"}}""")
      )
    }
  }

  test(
    "P13B-R4-06: every N value is sent in the form DynamoDB returns (PutItem, BatchWriteItem, keys)"
  ) {
    val odd = Item(
      item.attributes ++ Map(
        "version" -> AttributeValue.N("0002"),
        "score" -> AttributeValue.N("1.50"),
        "detail" -> AttributeValue.M(
          Map(
            "k" -> AttributeValue.L(Vector(AttributeValue.N("-0040.10"), AttributeValue.N("0.0")))
          )
        )
      )
    )
    withStub(_ => ok("""{"UnprocessedItems":{}}""")) { (server, s) =>
      s.put(table, odd, PutCondition.IfAbsent)
      s.batchPut(table, Vector(odd))
      val sent = server.requests.map(_.json)
      val put = sent(0)("Item")
      assertEquals(put("version")("N").str, "2")
      assertEquals(put("score")("N").str, "1.5")
      assertEquals(put("detail")("M")("k")("L").arr.map(_("N").str).toVector, Vector("-40.1", "0"))
      assertEquals(sent(1)("RequestItems")(table)(0)("PutRequest")("Item")("score")("N").str, "1.5")
    }
  }

  // P13B-R6-06: the adapter checks key names only, so numeric key values on the RunLedger table
  // exercise the duplicate check with N keys ("1" and "1.0" are one stored key).
  private def numKey(n: String) =
    ItemKey("runId" -> AttributeValue.N(n), Some("step" -> AttributeValue.N("0" + n)))
  private def numItem(n: String) =
    Item(Map("runId" -> AttributeValue.N(n), "step" -> AttributeValue.N(n)))
  private val emptyBatch = """{"Responses":{},"UnprocessedKeys":{},"UnprocessedItems":{}}"""

  test(
    "P13B-R6-06: BatchGetItem keys equal in canonical form (N 1 and 1.0) are duplicates, refused before any request"
  ) {
    withStub(_ => ok(emptyBatch)) { (server, s) =>
      val get = s.batchGet(table, Vector(numKey("1"), numKey("1.0")))
      assertEquals(server.requests.size, 0, "refused before any request")
      assertEquals(get, Left(StorageError.Invalid("duplicate keys in one BatchGetItem")))
      assert(s.batchGet(table, Vector(numKey("1"), numKey("1.5"))).isRight, "distinct keys sent")
      assertEquals(server.requests.size, 1)
    }
  }

  test(
    "P13B-R6-06: BatchWriteItem keys equal in canonical form (N 1 and 1.00) are duplicates, refused before any request"
  ) {
    withStub(_ => ok(emptyBatch)) { (server, s) =>
      val put = s.batchPut(table, Vector(numItem("1"), numItem("1.00")))
      assertEquals(server.requests.size, 0, "refused before any request")
      assertEquals(put, Left(StorageError.Invalid("duplicate keys in one BatchWriteItem")))
      assert(s.batchPut(table, Vector(numItem("1"), numItem("1.5"))).isRight, "distinct keys sent")
      assertEquals(server.requests.size, 1)
    }
  }

  test("an unconfigured table is NotFound with no request sent") {
    withStub(_ => ok("{}")) { (server, s) =>
      assert(s.get("t-unknown", key).left.exists(_.isInstanceOf[StorageError.NotFound]))
      assertEquals(server.requests.size, 0)
    }
  }

  test(
    "error mapping: ResourceNotFound NotFound; Validation Invalid; throttling, 429 and 5xx Transient"
  ) {
    Vector(
      err(400, "ResourceNotFoundException") -> "NotFound",
      err(400, "ValidationException") -> "Invalid",
      err(400, "AccessDeniedException") -> "Invalid",
      err(400, "ProvisionedThroughputExceededException") -> "Transient",
      err(400, "ThrottlingException") -> "Transient",
      err(429, "TooManyRequestsException") -> "Transient",
      err(500, "InternalServerError") -> "Transient",
      err(503, "ServiceUnavailable") -> "Transient",
      err(400, "ItemCollectionSizeLimitExceededException") -> "LimitExceeded"
    ).foreach { (resp, expected) =>
      withStub(_ => resp) { (_, s) =>
        val e =
          if (expected == "LimitExceeded")
            s.put(table, item, PutCondition.IfAbsent).swap.toOption.get
          else s.get(table, key).swap.toOption.get
        assertEquals(e.getClass.getSimpleName, expected, resp.toString)
        assertEquals(e.retryable, expected == "Transient")
      }
    }
  }
}
