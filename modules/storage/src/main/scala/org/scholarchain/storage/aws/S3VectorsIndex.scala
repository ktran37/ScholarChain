package org.scholarchain.storage.aws

import scala.jdk.CollectionConverters.*

import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.s3vectors.S3VectorsClient
import software.amazon.awssdk.services.s3vectors.model.{
  GetIndexRequest,
  GetVectorsRequest,
  NotFoundException,
  PutInputVector,
  PutVectorsRequest,
  QueryVectorsRequest,
  VectorData
}

import org.scholarchain.storage.api.*

/** `VectorIndex` over Amazon S3 Vectors (`software.amazon.awssdk:s3vectors`, synchronous client)
  * for one vector bucket from configuration (`s3Vectors.vectorBucket`), P13B-B4.
  *
  * SDK operations: `GetIndex` (`describe`), `PutVectors` (at most `ServiceLimits.VectorsPerPut`
  * distinct keys; batches are formed by the loader's `VectorBatches`), `GetVectors` (at most
  * `ServiceLimits.VectorsPerGet`, `returnData` and `returnMetadata` set) and `QueryVectors`
  * (`returnMetadata` and `returnDistance` set; follows `nextToken` until `topK` matches or no
  * token, at most `MaxQueryPages` pages). No index or bucket is created and nothing is deleted.
  *
  * `dimension` (the configured `s3Vectors.dimension`, 256 in the course deployment, cosine): when
  * set, a vector or query embedding of another length, with a non-finite value, or (cosine) all
  * zero is refused before any request. Metadata maps to S3 Vectors document values (string, number,
  * boolean, list of strings) and back; a stored value of another shape is `Invalid`. Filters use
  * the S3 Vectors operators `$eq`, `$in`, `$gte`, `$lte`, `$exists`, `$and`, `$or`. Errors follow
  * `AwsErrors` (`NotFoundException` is `NotFound`, `describe` turns it into `None`).
  */
final class S3VectorsIndex(
    client: S3VectorsClient,
    vectorBucket: String,
    dimension: Option[Int],
    metric: DistanceMetric = DistanceMetric.COSINE
) extends VectorIndex {

  val MaxQueryPages: Int = 10

  private def what(index: String) = s"vector index $vectorBucket/$index"

  private def checkVector(label: String, data: Vector[Float]): Option[StorageError] =
    if (data == null || data.isEmpty) Some(StorageError.Invalid(s"$label: empty vector"))
    else if (dimension.exists(_ != data.size))
      Some(StorageError.Invalid(s"$label: dimension ${data.size}, the index has ${dimension.get}"))
    else if (data.exists(f => f.isNaN || f.isInfinite))
      Some(StorageError.Invalid(s"$label: a value is not finite"))
    else if (metric == DistanceMetric.COSINE && data.forall(_ == 0f))
      Some(StorageError.Invalid(s"$label: an all-zero vector has no cosine distance"))
    else None

  // ---- metadata and filters ---------------------------------------------------------------------

  private def doc(v: MetadataValue): Document = v match {
    case MetadataValue.Str(s)      => Document.fromString(s)
    case MetadataValue.Num(d)      => Document.fromNumber(d)
    case MetadataValue.Flag(b)     => Document.fromBoolean(b)
    case MetadataValue.StrList(vs) => Document.fromList(vs.map(Document.fromString).asJava)
  }

  private def metadataDoc(m: Map[String, MetadataValue]): Document =
    Document.fromMap(m.map((k, v) => k -> doc(v)).asJava)

  private def value(key: String, d: Document): Either[StorageError, MetadataValue] =
    if (d.isString) Right(MetadataValue.Str(d.asString()))
    else if (d.isNumber) Right(MetadataValue.Num(d.asNumber().doubleValue()))
    else if (d.isBoolean) Right(MetadataValue.Flag(d.asBoolean()))
    else if (d.isList && d.asList().asScala.forall(_.isString))
      Right(MetadataValue.StrList(d.asList().asScala.toVector.map(_.asString())))
    else Left(StorageError.Invalid(s"metadata $key has a shape the port does not read"))

  private def metadataOf(d: Document): Either[StorageError, Map[String, MetadataValue]] =
    if (d == null || d.isNull) Right(Map.empty)
    else if (!d.isMap) Left(StorageError.Invalid("vector metadata is not an object"))
    else
      d.asMap()
        .asScala
        .toVector
        .sortBy(_._1)
        .foldLeft[Either[StorageError, Map[String, MetadataValue]]](
          Right(Map.empty)
        ) { case (acc, (k, x)) => acc.flatMap(m => value(k, x).map(v => m.updated(k, v))) }

  private def filterDoc(f: MetadataFilter): Document = {
    def op(k: String, o: String, v: Document) =
      Document.fromMap(Map(k -> Document.fromMap(Map(o -> v).asJava)).asJava)
    f match {
      case MetadataFilter.Eq(k, v)  => op(k, "$eq", doc(v))
      case MetadataFilter.In(k, vs) => op(k, "$in", Document.fromList(vs.map(doc).asJava))
      case MetadataFilter.Gte(k, d) => op(k, "$gte", Document.fromNumber(d))
      case MetadataFilter.Lte(k, d) => op(k, "$lte", Document.fromNumber(d))
      case MetadataFilter.Exists(k) => op(k, "$exists", Document.fromBoolean(true))
      case MetadataFilter.And(fs)   =>
        Document.fromMap(Map("$and" -> Document.fromList(fs.map(filterDoc).asJava)).asJava)
      case MetadataFilter.Or(fs) =>
        Document.fromMap(Map("$or" -> Document.fromList(fs.map(filterDoc).asJava)).asJava)
    }
  }

  private def floats(d: VectorData): Vector[Float] =
    Option(d)
      .filter(_.hasFloat32)
      .map(_.float32().asScala.toVector.map(_.floatValue))
      .getOrElse(Vector.empty)

  // ---- port -------------------------------------------------------------------------------------

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]] =
    AwsErrors.call[Option[VectorIndexDescription]]("s3vectors.GetIndex", what(index)) {
      case _: NotFoundException => Right(None)
    } {
      val i = client
        .getIndex(GetIndexRequest.builder().vectorBucketName(vectorBucket).indexName(index).build())
        .index()
      val m = Option(i.distanceMetricAsString()).map(_.toLowerCase) match {
        case Some("cosine")    => Right(DistanceMetric.COSINE)
        case Some("euclidean") => Right(DistanceMetric.EUCLIDEAN)
        case other => Left(StorageError.Invalid(s"${what(index)}: unknown metric $other"))
      }
      val keys = Option(i.metadataConfiguration())
        .filter(_.hasNonFilterableMetadataKeys)
        .map(_.nonFilterableMetadataKeys().asScala.toSet)
        .getOrElse(Set.empty[String])
      m.map(metric =>
        Some(VectorIndexDescription(i.indexName(), i.dimension().intValue, metric, keys))
      )
    }

  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit] =
    if (vectors.isEmpty || vectors.size > ServiceLimits.VectorsPerPut)
      Left(StorageError.LimitExceeded("VectorsPerPut", s"${vectors.size} vectors"))
    else if (vectors.map(_.key).distinct.size != vectors.size)
      Left(StorageError.Invalid("duplicate keys in one PutVectors call"))
    else
      vectors
        .collectFirst {
          case v if v.key == null || v.key.isEmpty || v.key.length > 1024 =>
            StorageError.Invalid("bad key")
          case v if checkVector(v.key, v.data).isDefined => checkVector(v.key, v.data).get
        }
        .toLeft(())
        .flatMap { _ =>
          AwsErrors.plain("s3vectors.PutVectors", what(index)) {
            val input = vectors.map(v =>
              PutInputVector
                .builder()
                .key(v.key)
                .data(VectorData.fromFloat32(v.data.map(java.lang.Float.valueOf).asJava))
                .metadata(metadataDoc(v.metadata))
                .build()
            )
            client.putVectors(
              PutVectorsRequest
                .builder()
                .vectorBucketName(vectorBucket)
                .indexName(index)
                .vectors(input.asJava)
                .build()
            )
            Right(())
          }
        }

  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]] =
    if (keys.isEmpty || keys.size > ServiceLimits.VectorsPerGet)
      Left(StorageError.LimitExceeded("VectorsPerGet", s"${keys.size} keys"))
    else
      AwsErrors.plain("s3vectors.GetVectors", what(index)) {
        val r = client.getVectors(
          GetVectorsRequest
            .builder()
            .vectorBucketName(vectorBucket)
            .indexName(index)
            .keys(keys.asJava)
            .returnData(true)
            .returnMetadata(true)
            .build()
        )
        val out = if (r.hasVectors) r.vectors().asScala.toVector else Vector.empty
        out.foldLeft[Either[StorageError, Vector[VectorRecord]]](Right(Vector.empty)) { (acc, v) =>
          acc.flatMap(xs =>
            metadataOf(v.metadata()).map(m => xs :+ VectorRecord(v.key(), floats(v.data()), m))
          )
        }
      }

  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]] =
    if (topK < 1 || topK > ServiceLimits.VectorQueryMaxTopK)
      Left(StorageError.Invalid("topK out of range"))
    else
      checkVector("query", embedding).toLeft(()).flatMap { _ =>
        AwsErrors.plain("s3vectors.QueryVectors", what(index)) {
          var token: Option[String] = None
          var pages = 0
          var out: Either[StorageError, Vector[VectorMatch]] = Right(Vector.empty)
          var more = true
          while (more && out.isRight) {
            val b = QueryVectorsRequest
              .builder()
              .vectorBucketName(vectorBucket)
              .indexName(index)
              .topK(topK)
              .queryVector(VectorData.fromFloat32(embedding.map(java.lang.Float.valueOf).asJava))
              .returnMetadata(true)
              .returnDistance(true)
            filter.foreach(f => b.filter(filterDoc(f)))
            token.foreach(b.nextToken)
            val r = client.queryVectors(b.build())
            pages += 1
            val got = if (r.hasVectors) r.vectors().asScala.toVector else Vector.empty
            out = got.foldLeft(out) { (acc, v) =>
              acc.flatMap(xs =>
                metadataOf(v.metadata()).map(m =>
                  xs :+ VectorMatch(
                    v.key(),
                    Option(v.distance()).map(_.doubleValue).getOrElse(Double.NaN),
                    m
                  )
                )
              )
            }
            token = Option(r.nextToken()).filter(_.nonEmpty)
            more = token.isDefined && pages < MaxQueryPages && out.exists(_.size < topK)
          }
          out.map(_.take(topK))
        }
      }
}
