package org.scholarchain.storage.aws

import scala.collection.mutable

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes
import org.scholarchain.storage.fake.InMemoryVectorIndex

import StubKit.vector

/** The behavioural `VectorIndex` contract (P13B-B4) on a 256-dimension cosine index, run against
  * `InMemoryVectorIndex` and against `S3VectorsIndex` over a stateful local S3 Vectors stub, so
  * both answer the same way: describe, put then get with metadata, missing keys left out, nearest
  * first by cosine distance within top-K, an `$eq` filter, an unknown index.
  */
abstract class VectorIndexContract(name: String) extends FunSuite {

  val index = "t-r"

  def fresh(): (VectorIndex, () => Unit)

  private def withIndex(body: VectorIndex => Unit): Unit = {
    val (v, done) = fresh()
    try body(v)
    finally done()
  }

  private def rec(k: String, seed: Int, kind: String) = VectorRecord(
    k,
    vector(seed),
    Map(
      "documentType" -> MetadataValue.Str(kind),
      "runId" -> MetadataValue.Str("run-0123456789abcdef0123456789abcdef"),
      "textRef" -> MetadataValue.Str(s"s3://t-rag/semantic-context/$k.json")
    )
  )

  test(s"$name: describe reports 256 dimensions, cosine and the non-filterable keys") {
    withIndex { v =>
      val d = v.describe(index).toOption.flatten.get
      assertEquals((d.dimension, d.metric), (256, DistanceMetric.COSINE))
      assertEquals(d.nonFilterableKeys, Set("summaryId", "textRef", "textHash", "schemaVersion"))
      assertEquals(v.describe("t-missing"), Right(None))
    }
  }

  test(s"$name: put then get returns data and metadata; a missing key is left out") {
    withIndex { v =>
      val a = rec("a", 1, "researcher-profile")
      assertEquals(v.putBatch(index, Vector(a)), Right(()))
      val got = v.get(index, Vector("a", "zz")).toOption.get
      assertEquals(got, Vector(a))
    }
  }

  test(s"$name: query returns nearest first by cosine distance, at most topK, with a filter") {
    withIndex { v =>
      v.putBatch(
        index,
        Vector(
          rec("a", 1, "researcher-profile"),
          rec("b", 5, "researcher-profile"),
          rec("c", 1, "other")
        )
      )
      val q = v.query(index, vector(1), 2, None).toOption.get
      assertEquals(q.size, 2)
      assert(q.head.distance <= q(1).distance, q.toString)
      assert(math.abs(q.head.distance) < 1e-5, "an identical vector is at distance 0")
      val f = v
        .query(
          index,
          vector(1),
          10,
          Some(MetadataFilter.Eq("documentType", MetadataValue.Str("other")))
        )
        .toOption
        .get
      assertEquals(f.map(_.key), Vector("c"))
    }
  }

  test(s"$name: an unknown index is NotFound") {
    withIndex(v =>
      assert(v.get("t-missing", Vector("a")).left.exists(_.isInstanceOf[StorageError.NotFound]))
    )
  }
}

/** A stateful S3 Vectors stub (REST-JSON) for one 256-dimension cosine index `t-r`. */
final class VectorsStub {
  private val spec = VectorIndexes.definitions(256, DistanceMetric.COSINE).toOption.get.head
  private val data = mutable.TreeMap.empty[String, ujson.Value]

  private def cos(a: Vector[Double], b: Vector[Double]): Double =
    1.0 - a.zip(b).map(_ * _).sum / (math.sqrt(a.map(x => x * x).sum) * math.sqrt(
      b.map(x => x * x).sum
    ))

  def handle(r: StubRequest): StubResponse = {
    val b = r.json
    if (b("indexName").str != "t-r") StubResponse.restJsonError(404, "NotFoundException")
    else
      r.path match {
        case "/GetIndex" =>
          val keys = spec.nonFilterableKeys.map(k => s""""${k.name}"""").mkString(",")
          StubResponse.restJson(
            200,
            s"""{"index":{"vectorBucketName":"t-vectors","indexName":"t-r","dimension":256,"distanceMetric":"cosine","dataType":"float32","metadataConfiguration":{"nonFilterableMetadataKeys":[$keys]}}}"""
          )
        case "/PutVectors" =>
          b("vectors").arr.foreach(v => data.update(v("key").str, v));
          StubResponse.restJson(200, "{}")
        case "/GetVectors" =>
          val found = b("keys").arr.flatMap(k => data.get(k.str))
          StubResponse.restJson(200, ujson.write(ujson.Obj("vectors" -> ujson.Arr.from(found))))
        case "/QueryVectors" =>
          val q = b("queryVector")("float32").arr.map(_.num).toVector
          val eq = b.obj.get("filter").map(f => f.obj.head match { case (k, v) => k -> v("$eq") })
          val hits = data.values.toVector
            .filter(v => eq.forall((k, x) => v("metadata").obj.get(k).contains(x)))
            .map(v =>
              (v("key").str, cos(v("data")("float32").arr.map(_.num).toVector, q), v("metadata"))
            )
            .sortBy(h => (h._2, h._1))
            .take(b("topK").num.toInt)
          val js = hits.map((k, d, m) => ujson.Obj("key" -> k, "distance" -> d, "metadata" -> m))
          StubResponse.restJson(
            200,
            ujson.write(ujson.Obj("vectors" -> ujson.Arr.from(js), "distanceMetric" -> "cosine"))
          )
        case _ => StubResponse.restJsonError(400, "ValidationException")
      }
  }
}

class InMemoryVectorIndexContractSpec extends VectorIndexContract("in-memory") {
  def fresh(): (VectorIndex, () => Unit) = {
    val spec = VectorIndexes.definitions(256, DistanceMetric.COSINE).toOption.get.head
    (new InMemoryVectorIndex(Map(index -> spec)), () => ())
  }
}

class S3VectorsIndexContractSpec extends VectorIndexContract("S3 Vectors over the stub") {
  def fresh(): (VectorIndex, () => Unit) = {
    val stub = new VectorsStub
    val server = new StubServer(stub.handle)
    val clients =
      LiveClients.stubbed(StubKit.config(server.url), StubKit.Identity).toOption.get
    (clients.vectors, () => { clients.close(); server.close() })
  }
}
