package org.scholarchain.storage.aws

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

import scala.collection.mutable

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.fake.InMemoryObjectStore
import org.scholarchain.storage.load.RunFiles

/** The behavioural `ObjectStore` contract (P13B-B4), run against the in-memory fake and against
  * `S3ObjectStore` over a stateful local S3 stub, so both answer the same way.
  */
abstract class ObjectStoreContract(name: String) extends FunSuite {

  /** A fresh, empty store and its cleanup. */
  def fresh(): (ObjectStore, () => Unit)

  private def withStore(body: ObjectStore => Unit): Unit = {
    val (s, done) = fresh()
    try body(s)
    finally done()
  }

  private def key(k: String) = ObjectKey.of("t-curated", k).toOption.get
  private def bytes(s: String) = s.getBytes(StandardCharsets.UTF_8)
  private def meta(b: Array[Byte], run: Option[String] = None) =
    ObjectMeta(
      RunFiles.sha256(b),
      b.length.toLong,
      Some("s3://t-graph/graph/spark/x"),
      run,
      Some("v1")
    )
  private val run = "run-0123456789abcdef0123456789abcdef"

  test(s"$name: create-only put, then Unchanged for the same bytes, ConditionFailed for others") {
    withStore { s =>
      val k = key("curated/embeddings/m/256/a.f32")
      val b = bytes("first")
      assertEquals(s.putIfAbsent(k, b, meta(b, Some(run))), Right(PutOutcome.Created))
      assertEquals(s.putIfAbsent(k, b, meta(b, Some(run))), Right(PutOutcome.Unchanged))
      val other = bytes("second")
      assert(
        s.putIfAbsent(k, other, meta(other))
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
      val got = s.get(k).toOption.get
      assertEquals(new String(got.bytes, StandardCharsets.UTF_8), "first", "never overwritten")
      assertEquals(got.meta.sha256, RunFiles.sha256(b))
      assertEquals(got.meta.runId, Some(run))
      assertEquals(got.meta.sourceRef, Some("s3://t-graph/graph/spark/x"))
    }
  }

  test(s"$name: get of a missing key is NotFound; head is None") {
    withStore { s =>
      assert(s.get(key("nope")).left.exists(_.isInstanceOf[StorageError.NotFound]))
      assertEquals(s.head(key("nope")), Right(None))
    }
  }

  test(s"$name: head reports length and sha256 of an object written through the port") {
    withStore { s =>
      val b = bytes("hello world")
      s.putIfAbsent(key("reports/x.json"), b, meta(b))
      val m = s.head(key("reports/x.json")).toOption.flatten.get
      assertEquals((m.length, m.sha256), (11L, RunFiles.sha256(b)))
    }
  }

  test(
    s"$name: a put whose sha256 does not match, or a folder key, is Invalid and writes nothing"
  ) {
    withStore { s =>
      val b = bytes("x")
      val wrong = meta(b).copy(sha256 = RunFiles.sha256(bytes("y")))
      assert(s.putIfAbsent(key("a/b"), b, wrong).left.exists(_.isInstanceOf[StorageError.Invalid]))
      assert(s.putIfAbsent(key("a/"), b, meta(b)).left.exists(_.isInstanceOf[StorageError.Invalid]))
      assertEquals(s.head(key("a/b")), Right(None))
    }
  }

  test(s"$name: list pages ascending under a prefix with a continuation") {
    withStore { s =>
      Vector("p/c", "p/a", "p/b", "q/z").foreach { k =>
        val b = bytes(k); s.putIfAbsent(key(k), b, meta(b))
      }
      val p1 = s.list("t-curated", "p/", 2, None).toOption.get
      assertEquals(p1.keys.map(_.key), Vector("p/a", "p/b"))
      assert(p1.next.isDefined)
      val p2 = s.list("t-curated", "p/", 2, p1.next).toOption.get
      assertEquals(p2.keys.map(_.key), Vector("p/c"))
      assertEquals(p2.next, None)
      assert(s.list("t-curated", "p/", 0, None).isLeft)
      assert(s.list("t-curated", "p/", 1001, None).isLeft)
    }
  }
}

/** A stateful S3 stub: path-style PutObject (with `If-None-Match` and the SHA-256 checksum check),
  * GetObject, HeadObject and ListObjectsV2, answering as S3 does.
  */
final class S3Stub {
  final case class Obj(bytes: Array[Byte], meta: Map[String, String], checksum: String)
  val objects = mutable.TreeMap.empty[(String, String), Obj]

  private def b64Sha(b: Array[Byte]) =
    Base64.getEncoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(b))

  def handle(r: StubRequest): StubResponse = {
    val parts = r.path.stripPrefix("/").split("/", 2)
    val bucket = parts(0)
    val k = if (parts.length > 1) parts(1) else ""
    (r.method, k) match {
      case ("GET", "") if r.query.get("list-type").contains("2") =>
        val prefix = r.query.getOrElse("prefix", "")
        val max = r.query.get("max-keys").map(_.toInt).getOrElse(1000)
        val after = r.query.get("continuation-token")
        val all = objects.keysIterator
          .collect { case (`bucket`, kk) if kk.startsWith(prefix) => kk }
          .toVector
          .filter(kk => after.forall(kk > _))
        val page = all.take(max)
        val truncated = all.size > max
        val contents = page
          .map(kk =>
            s"<Contents><Key>$kk</Key><Size>${objects((bucket, kk)).bytes.length}</Size></Contents>"
          )
          .mkString
        StubResponse.xml(
          200,
          s"""<?xml version="1.0" encoding="UTF-8"?><ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Name>$bucket</Name><Prefix>$prefix</Prefix><KeyCount>${page.size}</KeyCount><MaxKeys>$max</MaxKeys><IsTruncated>$truncated</IsTruncated>$contents""" +
            (if (truncated) s"<NextContinuationToken>${page.last}</NextContinuationToken>"
             else "") + "</ListBucketResult>"
        )
      case ("PUT", _) =>
        val sent = r.header("x-amz-checksum-sha256")
        if (sent.exists(_ != b64Sha(r.payload))) StubResponse.s3Error(400, "BadDigest")
        else if (r.header("if-none-match").contains("*") && objects.contains((bucket, k)))
          StubResponse.s3Error(412, "PreconditionFailed")
        else {
          val meta = r.headers.collect {
            case (h, v) if h.startsWith("x-amz-meta-") => h.stripPrefix("x-amz-meta-") -> v.head
          }
          objects.update((bucket, k), Obj(r.payload, meta, b64Sha(r.payload)))
          StubResponse.empty(200, Map("ETag" -> "\"stub\""))
        }
      case ("GET", _) | ("HEAD", _) =>
        objects.get((bucket, k)) match {
          case None =>
            if (r.method == "HEAD") StubResponse.empty(404)
            else StubResponse.s3Error(404, "NoSuchKey")
          case Some(o) =>
            val h = o.meta.map((m, v) => s"x-amz-meta-$m" -> v) ++ Map(
              "Content-Type" -> "application/octet-stream",
              "ETag" -> "\"stub\"",
              "Content-Length" -> o.bytes.length.toString
            ) ++ (if (r.header("x-amz-checksum-mode").contains("ENABLED"))
                    Map("x-amz-checksum-sha256" -> o.checksum)
                  else Map.empty)
            if (r.method == "HEAD") StubResponse.empty(200, h)
            else StubResponse(200, h - "Content-Length", o.bytes)
        }
      case _ => StubResponse.s3Error(400, "NotImplemented")
    }
  }
}

class InMemoryObjectStoreContractSpec extends ObjectStoreContract("in-memory") {
  def fresh(): (ObjectStore, () => Unit) = (new InMemoryObjectStore, () => ())
}

class S3ObjectStoreContractSpec extends ObjectStoreContract("S3 over the stub") {
  def fresh(): (ObjectStore, () => Unit) = {
    val stub = new S3Stub
    val server = new StubServer(stub.handle)
    val clients =
      LiveClients.stubbed(StubKit.config(server.url), StubKit.Identity).toOption.get
    (clients.objects, () => { clients.close(); server.close() })
  }
}
