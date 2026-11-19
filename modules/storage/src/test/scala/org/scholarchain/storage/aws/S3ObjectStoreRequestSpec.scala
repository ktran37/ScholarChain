package org.scholarchain.storage.aws

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.load.RunFiles

/** P13B-B4: the requests `S3ObjectStore` sends and its error mapping, against a local stub. */
class S3ObjectStoreRequestSpec extends FunSuite {

  private val key = ObjectKey.of("t-curated", "curated/embeddings/m%3A0/256/ab.f32").toOption.get
  private val body = "payload".getBytes(StandardCharsets.UTF_8)
  private val meta =
    ObjectMeta(RunFiles.sha256(body), body.length.toLong, Some("s3://t-rag/x"), None, Some("v1"))

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, ObjectStore) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c.objects))
    finally server.close()
  }

  test(
    "PutObject: path-style PUT, If-None-Match *, SHA-256 checksum, user metadata, SigV4 for s3"
  ) {
    withStub(_ => StubResponse.empty(200, Map("ETag" -> "\"e\""))) { (server, s) =>
      assertEquals(s.putIfAbsent(key, body, meta), Right(PutOutcome.Created))
      val r = server.requests.head
      assertEquals(r.method, "PUT")
      assertEquals(r.path, "/t-curated/curated/embeddings/m%3A0/256/ab.f32")
      assertEquals(r.header("if-none-match"), Some("*"))
      assertEquals(
        r.header("x-amz-checksum-sha256"),
        Some(
          java.util.Base64.getEncoder
            .encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(body))
        )
      )
      assertEquals(r.header("x-amz-meta-sha256"), Some(meta.sha256))
      assertEquals(r.header("x-amz-meta-source-ref"), Some("s3://t-rag/x"))
      assertEquals(r.header("x-amz-meta-schema-version"), Some("v1"))
      assertEquals(r.signedService, Some("s3"))
      // Over plain HTTP the SDK signs the payload in aws-chunked framing; the decoded bytes are sent.
      assertEquals(new String(r.payload, StandardCharsets.UTF_8), "payload")
      assertEquals(r.header("x-amz-decoded-content-length"), Some("7"))
    }
  }

  test(
    "PutObject 412: the stored sha256 is read back; equal is Unchanged, other is ConditionFailed"
  ) {
    var storedSha = meta.sha256
    withStub { r =>
      if (r.method == "PUT") StubResponse.s3Error(412, "PreconditionFailed")
      else StubResponse.empty(200, Map("x-amz-meta-sha256" -> storedSha, "Content-Length" -> "7"))
    } { (server, s) =>
      assertEquals(s.putIfAbsent(key, body, meta), Right(PutOutcome.Unchanged))
      assertEquals(server.requests.map(_.method), Vector("PUT", "HEAD"))
      storedSha = RunFiles.sha256("other".getBytes(StandardCharsets.UTF_8))
      assert(
        s.putIfAbsent(key, body, meta).left.exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
    }
  }

  test("PutObject 409 ConditionalRequestConflict is Transient") {
    withStub(_ => StubResponse.s3Error(409, "ConditionalRequestConflict")) { (_, s) =>
      assertEquals(s.putIfAbsent(key, body, meta).left.map(_.retryable), Left(true))
    }
  }

  test(
    "GetObject parses bytes and metadata; an object without port metadata gets the bytes' sha256"
  ) {
    withStub(_ => StubResponse(200, Map("Content-Type" -> "application/octet-stream"), body)) {
      (server, s) =>
        val o = s.get(key).toOption.get
        assertEquals(o.meta.sha256, RunFiles.sha256(body))
        assertEquals(o.meta.length, body.length.toLong)
        assertEquals(server.requests.head.method, "GET")
    }
  }

  test(
    "HeadObject asks for the checksum; a foreign object has an unknown (empty) sha256, never made up"
  ) {
    withStub(_ => StubResponse.empty(200, Map("Content-Length" -> "42"))) { (server, s) =>
      val m = s.head(key).toOption.flatten.get
      assertEquals((m.length, m.sha256), (42L, ""))
      assertEquals(server.requests.head.header("x-amz-checksum-mode"), Some("ENABLED"))
    }
  }

  test(
    "ListObjectsV2: list-type=2, prefix, max-keys, continuation-token; parses keys and the token"
  ) {
    val xml =
      """<?xml version="1.0" encoding="UTF-8"?><ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Name>t-curated</Name><Prefix>p/</Prefix><KeyCount>2</KeyCount><MaxKeys>2</MaxKeys><IsTruncated>true</IsTruncated><Contents><Key>p/b</Key></Contents><Contents><Key>p/a</Key></Contents><NextContinuationToken>tok-2</NextContinuationToken></ListBucketResult>"""
    withStub(_ => StubResponse.xml(200, xml)) { (server, s) =>
      val p = s.list("t-curated", "p/", 2, Some("tok-1")).toOption.get
      assertEquals(p.keys.map(_.key), Vector("p/a", "p/b"))
      assertEquals(p.next, Some("tok-2"))
      val q = server.requests.head.query
      assertEquals(
        (q.get("list-type"), q.get("prefix"), q.get("max-keys"), q.get("continuation-token")),
        (Some("2"), Some("p/"), Some("2"), Some("tok-1"))
      )
    }
  }

  test("error mapping: 404 NotFound, 400 Invalid (permanent), 429/503/500 Transient (retryable)") {
    val cases = Vector(
      StubResponse.s3Error(404, "NoSuchKey") -> "NotFound",
      StubResponse.s3Error(400, "InvalidRequest") -> "Invalid",
      StubResponse.s3Error(403, "AccessDenied") -> "Invalid",
      StubResponse.s3Error(429, "TooManyRequests") -> "Transient",
      StubResponse.s3Error(503, "SlowDown") -> "Transient",
      StubResponse.s3Error(500, "InternalError") -> "Transient"
    )
    cases.foreach { (resp, expected) =>
      withStub(_ => resp) { (_, s) =>
        val e = s.get(key).swap.toOption.get
        assertEquals(e.getClass.getSimpleName, expected, s"HTTP ${resp.status}")
        assertEquals(e.retryable, expected == "Transient")
      }
    }
  }

  test("the load Retry rules drive the adapter: two 503s then 200 is one result after 3 attempts") {
    var n = 0
    withStub { _ =>
      n += 1
      if (n <= 2) StubResponse.s3Error(503, "SlowDown")
      else StubResponse(200, Map("Content-Type" -> "application/octet-stream"), body)
    } { (server, s) =>
      val waits = Vector.newBuilder[Long]
      val a = org.scholarchain.storage.load.Retry.run(
        org.scholarchain.storage.load.RetryPolicy.Default,
        (ms: Long) => waits += ms
      )(s.get(key))
      assertEquals(a.result.map(_.bytes.toVector), Right(body.toVector))
      assertEquals(a.attempts, 3)
      assertEquals(waits.result(), Vector(100L, 200L))
      assertEquals(server.requests.size, 3, "the SDK added no retry of its own")
    }
  }

  test("a client-side failure (nothing listening) is Transient") {
    val server = new StubServer(_ => StubResponse.empty(200))
    val url = server.url
    server.close()
    val c = LiveClients.stubbed(StubKit.config(url), StubKit.Identity).toOption.get
    try assertEquals(c.objects.get(key).left.map(_.retryable), Left(true))
    finally c.close()
  }
}
