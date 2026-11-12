package org.scholarchain.storage.api

/** A vector metadata value: the S3 Vectors filterable types string, number, boolean and list (of
  * strings here).
  */
enum MetadataValue {
  case Str(value: String)
  case Num(value: Double)
  case Flag(value: Boolean)
  case StrList(values: Vector[String])
}

/** A metadata filter (S3 Vectors operators `$eq`, `$in`, `$gte`, `$lte`, `$exists`, `$and`, `$or`).
  * Only filterable keys of the index may be used.
  */
enum MetadataFilter {
  case Eq(key: String, value: MetadataValue)
  case In(key: String, values: Vector[MetadataValue])
  case Gte(key: String, value: Double)
  case Lte(key: String, value: Double)
  case Exists(key: String)
  case And(filters: Vector[MetadataFilter])
  case Or(filters: Vector[MetadataFilter])
}

object MetadataFilter {

  /** Every key the filter uses. */
  def keys(f: MetadataFilter): Set[String] = f match {
    case Eq(k, _)  => Set(k)
    case In(k, _)  => Set(k)
    case Gte(k, _) => Set(k)
    case Lte(k, _) => Set(k)
    case Exists(k) => Set(k)
    case And(fs)   => fs.flatMap(keys).toSet
    case Or(fs)    => fs.flatMap(keys).toSet
  }
}

/** Distance metric of an index; fixed at index creation. */
enum DistanceMetric {
  case COSINE, EUCLIDEAN
}

object DistanceMetric {

  /** The metric of a `config-v1` `s3Vectors.distanceMetric` value. Only the exact spelling `cosine`
    * maps (the one value core accepts, `S3VectorsConfig.SupportedDistanceMetrics`); every other
    * text, including another case, is `None`, so an unknown value fails closed and is never
    * replaced by a default. `euclidean` is left out until core accepts it.
    */
  def fromConfig(text: String): Option[DistanceMetric] = text match {
    case "cosine" => Some(COSINE)
    case _        => None
  }
}

/** One vector: a stable key, the embedding, and compact metadata (references only; long text lives
  * in ordinary S3 under `semantic-context/`).
  */
final case class VectorRecord(
    key: String,
    data: Vector[Float],
    metadata: Map[String, MetadataValue]
)

/** One query result. */
final case class VectorMatch(key: String, distance: Double, metadata: Map[String, MetadataValue])

/** What a live index reports about itself, compared with its definition before loading. */
final case class VectorIndexDescription(
    name: String,
    dimension: Int,
    metric: DistanceMetric,
    nonFilterableKeys: Set[String]
)

/** S3 Vectors: one vector bucket (from configuration) and its indexes. Buckets and indexes are
  * created by Terraform, never here; `describe` lets a loader confirm a live index matches its
  * definition. There is no delete.
  */
trait VectorIndex {

  def describe(index: String): Either[StorageError, Option[VectorIndexDescription]]

  /** At most `ServiceLimits.VectorsPerPut` vectors with distinct keys. An existing key is replaced
    * by the service, so callers first confirm absence with `get` (the loaders do).
    */
  def putBatch(index: String, vectors: Vector[VectorRecord]): Either[StorageError, Unit]

  /** At most `ServiceLimits.VectorsPerGet` keys; missing keys are left out of the result. Each
    * record carries its data and its metadata (an adapter sets GetVectors `returnData` and
    * `returnMetadata`), because the loaders compare the stored metadata.
    */
  def get(index: String, keys: Vector[String]): Either[StorageError, Vector[VectorRecord]]

  /** The `topK` nearest vectors (1 to `ServiceLimits.VectorQueryMaxTopK`) matching `filter`. */
  def query(
      index: String,
      embedding: Vector[Float],
      topK: Int,
      filter: Option[MetadataFilter]
  ): Either[StorageError, Vector[VectorMatch]]
}
