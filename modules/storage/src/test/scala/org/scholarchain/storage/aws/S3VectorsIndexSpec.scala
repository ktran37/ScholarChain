package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.storage.api.*

import StubKit.vector

/** P13B-B4: the S3 Vectors `VectorIndex` adapter against a local stub (REST-JSON): paths and bodies
  * of GetIndex, PutVectors, GetVectors and QueryVectors, the 256-dimension cosine contract, the
  * parsing of recorded-shape answers, and the error mapping.
  */
class S3VectorsIndexSpec extends FunSuite {

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, VectorIndex) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c.vectors))
    finally server.close()
  }

  private def ok(js: String) = StubResponse.restJson(200, js)

  private val record = VectorRecord(
    "run-x/sum-1",
    vector(1),
    Map(
      "kind" -> MetadataValue.Str("researcher"),
      "score" -> MetadataValue.Num(0.5),
      "active" -> MetadataValue.Flag(true),
      "tags" -> MetadataValue.StrList(Vector("a", "b"))
    )
  )

  test(
    "GetIndex: POST /GetIndex with bucket and index; parses dimension, metric and non-filterable keys"
  ) {
    withStub(_ =>
      ok(
        """{"index":{"vectorBucketName":"t-vectors","indexName":"t-r","indexArn":"arn:aws:s3vectors:eu-west-1:000000000000:bucket/t-vectors/index/t-r","creationTime":1.7E9,"dataType":"float32","dimension":256,"distanceMetric":"cosine","metadataConfiguration":{"nonFilterableMetadataKeys":["textRef"]}}}"""
      )
    ) { (server, s) =>
      assertEquals(
        s.describe("t-r"),
        Right(Some(VectorIndexDescription("t-r", 256, DistanceMetric.COSINE, Set("textRef"))))
      )
      val r = server.requests.head
      assertEquals((r.method, r.path), ("POST", "/GetIndex"))
      assertEquals(r.signedService, Some("s3vectors"))
      assertEquals((r.json("vectorBucketName").str, r.json("indexName").str), ("t-vectors", "t-r"))
    }
  }

  test("GetIndex 404 NotFoundException is None (the index does not exist)") {
    withStub(_ => StubResponse.restJsonError(404, "NotFoundException")) { (_, s) =>
      assertEquals(s.describe("t-r"), Right(None))
    }
  }

  test("PutVectors: POST /PutVectors with float32 data and document metadata") {
    withStub(_ => ok("{}")) { (server, s) =>
      assertEquals(s.putBatch("t-r", Vector(record)), Right(()))
      val r = server.requests.head
      assertEquals((r.method, r.path), ("POST", "/PutVectors"))
      val v = r.json("vectors").arr.head
      assertEquals(v("key").str, "run-x/sum-1")
      assertEquals(v("data")("float32").arr.size, 256)
      assertEquals(v("metadata")("kind").str, "researcher")
      assertEquals(v("metadata")("score").num, 0.5)
      assertEquals(v("metadata")("active").bool, true)
      assertEquals(v("metadata")("tags").arr.map(_.str).toVector, Vector("a", "b"))
    }
  }

  test(
    "the 256-dimension cosine contract: wrong length, non-finite or all-zero vectors are refused before a request"
  ) {
    withStub(_ => ok("{}")) { (server, s) =>
      assert(s.putBatch("t-r", Vector(record.copy(data = vector(1).take(255)))).isLeft)
      assert(s.putBatch("t-r", Vector(record.copy(data = vector(1).updated(3, Float.NaN)))).isLeft)
      assert(s.putBatch("t-r", Vector(record.copy(data = Vector.fill(256)(0f)))).isLeft)
      assert(s.query("t-r", vector(1).take(4), 3, None).isLeft)
      assert(
        s.putBatch("t-r", Vector.fill(501)(record).zipWithIndex.map((r, i) => r.copy(key = s"k$i")))
          .isLeft
      )
      assert(s.putBatch("t-r", Vector(record, record)).isLeft, "duplicate keys")
      assert(s.get("t-r", Vector.tabulate(101)(i => s"k$i")).isLeft)
      assertEquals(server.requests.size, 0)
    }
  }

  test("GetVectors: returnData and returnMetadata set; parses data and metadata") {
    val meta = """{"kind":"researcher","score":0.5,"active":true,"tags":["a","b"]}"""
    val data = vector(1).mkString(",")
    withStub(_ =>
      ok(s"""{"vectors":[{"key":"run-x/sum-1","data":{"float32":[$data]},"metadata":$meta}]}""")
    ) { (server, s) =>
      assertEquals(s.get("t-r", Vector("run-x/sum-1", "missing")), Right(Vector(record)))
      val b = server.requests.head.json
      assertEquals(server.requests.head.path, "/GetVectors")
      assertEquals((b("returnData").bool, b("returnMetadata").bool), (true, true))
      assertEquals(b("keys").arr.map(_.str).toVector, Vector("run-x/sum-1", "missing"))
    }
  }

  test(
    "QueryVectors: topK, query vector, filter operators, returnMetadata and returnDistance; parses matches"
  ) {
    withStub(_ =>
      ok(
        """{"vectors":[{"key":"k1","distance":0.125,"metadata":{"kind":"researcher"}},{"key":"k2","distance":0.25,"metadata":{}}],"distanceMetric":"cosine"}"""
      )
    ) { (server, s) =>
      val filter = MetadataFilter.And(
        Vector(
          MetadataFilter.Eq("kind", MetadataValue.Str("researcher")),
          MetadataFilter.Gte("score", 0.2),
          MetadataFilter.In("tags", Vector(MetadataValue.Str("a")))
        )
      )
      val got = s.query("t-r", vector(2), 2, Some(filter)).toOption.get
      assertEquals(got.map(m => (m.key, m.distance)), Vector("k1" -> 0.125, "k2" -> 0.25))
      assertEquals(got.head.metadata, Map("kind" -> MetadataValue.Str("researcher")))
      val b = server.requests.head.json
      assertEquals(server.requests.head.path, "/QueryVectors")
      assertEquals(
        (b("topK").num, b("returnMetadata").bool, b("returnDistance").bool),
        (2.0, true, true)
      )
      assertEquals(b("queryVector")("float32").arr.size, 256)
      assertEquals(
        b("filter"),
        ujson.read(
          """{"$and":[{"kind":{"$eq":"researcher"}},{"score":{"$gte":0.2}},{"tags":{"$in":["a"]}}]}"""
        )
      )
    }
  }

  test("error mapping: 404 NotFound, 400 Validation Invalid, 429 and 5xx Transient") {
    Vector(
      StubResponse.restJsonError(404, "NotFoundException") -> "NotFound",
      StubResponse.restJsonError(400, "ValidationException") -> "Invalid",
      StubResponse.restJsonError(403, "AccessDeniedException") -> "Invalid",
      StubResponse.restJsonError(429, "TooManyRequestsException") -> "Transient",
      StubResponse.restJsonError(500, "InternalServerException") -> "Transient",
      StubResponse.restJsonError(503, "ServiceUnavailableException") -> "Transient"
    ).foreach { (resp, expected) =>
      withStub(_ => resp) { (_, s) =>
        val e = s.get("t-r", Vector("k")).swap.toOption.get
        assertEquals(e.getClass.getSimpleName, expected, s"HTTP ${resp.status}")
        assertEquals(e.retryable, expected == "Transient")
      }
    }
  }
}
