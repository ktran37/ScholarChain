package org.scholarchain.storage.aws

import java.security.MessageDigest
import java.util.Base64

import scala.jdk.CollectionConverters.*

import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.*

import org.scholarchain.core.{Hashing, IdFormat}
import org.scholarchain.storage.api.*

/** `ObjectStore` over Amazon S3 (`software.amazon.awssdk:s3`, synchronous client), P13B-B4.
  *
  * SDK operations: `PutObject` (create-only: `If-None-Match: *`, with the content SHA-256 sent as
  * `x-amz-checksum-sha256` so S3 itself refuses bytes that do not match), `GetObject`, `HeadObject`
  * (`x-amz-checksum-mode: ENABLED`) and `ListObjectsV2`. No delete, no overwrite.
  *
  * Metadata: the port's `ObjectMeta` is stored as user metadata `x-amz-meta-sha256`,
  * `x-amz-meta-source-ref`, `x-amz-meta-run-id` and `x-amz-meta-schema-version` (printable ASCII
  * only; anything else is refused before the call). An object written by another tool (Spark,
  * Hadoop) has no such metadata: `get` then reports the SHA-256 of the bytes it read, and `head`
  * reports a full-object `x-amz-checksum-sha256` when S3 has one, or an empty `sha256` ("unknown";
  * never a made-up value; only `length` is meaningful then).
  *
  * Create-only put (the port contract): a 412 Precondition Failed means the key exists; the stored
  * `sha256` metadata is read back with `HeadObject`, and an equal value is `Unchanged`, anything
  * else `ConditionFailed`. A 409 `ConditionalRequestConflict` (a concurrent write of the key) is
  * `Transient`. Errors follow `AwsErrors`.
  */
final class S3ObjectStore(s3: S3Client) extends ObjectStore {

  private val MetaSha = "sha256"
  private val MetaSource = "source-ref"
  private val MetaRun = "run-id"
  private val MetaSchema = "schema-version"

  private def printable(s: String): Boolean = s.forall(c => c >= 0x20 && c < 0x7f)

  private def sha256(bytes: Array[Byte]): String =
    "sha256:" + Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  /** `sha256:<hex>` to the base64 of the raw digest (the `x-amz-checksum-sha256` form). */
  private def base64Of(textHash: String): String = {
    val hex = textHash.stripPrefix("sha256:")
    Base64.getEncoder.encodeToString(hex.grouped(2).map(Integer.parseInt(_, 16).toByte).toArray)
  }

  /** The base64 `x-amz-checksum-sha256` of a full object to `sha256:<hex>`; `None` for a composite
    * (multipart, `<base64>-<parts>`) or malformed value.
    */
  private def textHashOf(checksum: String): Option[String] =
    Option(checksum).filterNot(_.contains('-')).flatMap { c =>
      scala.util
        .Try(Base64.getDecoder.decode(c))
        .toOption
        .filter(_.length == 32)
        .map(d => "sha256:" + Hashing.hex(d))
    }

  private def metaOf(
      user: java.util.Map[String, String],
      length: Long,
      fallbackSha: => String
  ): ObjectMeta = {
    val m = Option(user).map(_.asScala.toMap.map((k, v) => k.toLowerCase -> v)).getOrElse(Map.empty)
    ObjectMeta(
      m.get(MetaSha).filter(IdFormat.isTextHash).getOrElse(fallbackSha),
      length,
      m.get(MetaSource),
      m.get(MetaRun).filter(IdFormat.isRunId),
      m.get(MetaSchema)
    )
  }

  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome] =
    ObjectMeta.check(meta, bytes).flatMap { _ =>
      val values = Vector(meta.sourceRef, meta.runId, meta.schemaVersion).flatten
      if (sha256(bytes) != meta.sha256)
        Left(StorageError.Invalid(s"sha256 does not match the bytes of ${key.uri}"))
      else if (key.key.endsWith("/")) Left(StorageError.Invalid("cannot put a folder key"))
      else if (!values.forall(printable))
        Left(StorageError.Invalid("object metadata must be printable ASCII"))
      else {
        val user = (Vector(MetaSha -> meta.sha256) ++ meta.sourceRef.map(MetaSource -> _) ++
          meta.runId.map(MetaRun -> _) ++ meta.schemaVersion.map(MetaSchema -> _)).toMap
        val request = PutObjectRequest
          .builder()
          .bucket(key.bucket)
          .key(key.key)
          .ifNoneMatch("*")
          .contentLength(bytes.length.toLong)
          .checksumSHA256(base64Of(meta.sha256))
          .metadata(user.asJava)
          .build()
        AwsErrors.call[PutOutcome]("s3.PutObject", key.uri) {
          case e: S3Exception if e.statusCode() == 412 =>
            head(key).flatMap {
              case Some(stored) if stored.sha256 == meta.sha256 => Right(PutOutcome.Unchanged)
              case Some(stored)                                 =>
                Left(StorageError.ConditionFailed(key.uri, s"exists with ${stored.sha256}"))
              case None =>
                Left(StorageError.Transient("s3.PutObject", "412 for a key that is not there"))
            }
          case e: S3Exception if e.statusCode() == 409 =>
            Left(StorageError.Transient("s3.PutObject", AwsErrors.describe(e)))
        } {
          s3.putObject(request, RequestBody.fromBytes(bytes))
          Right(PutOutcome.Created)
        }
      }
    }

  def get(key: ObjectKey): Either[StorageError, StoredObject] =
    AwsErrors.plain("s3.GetObject", key.uri) {
      val r =
        s3.getObjectAsBytes(GetObjectRequest.builder().bucket(key.bucket).key(key.key).build())
      val bytes = r.asByteArray()
      Right(
        StoredObject(
          key,
          bytes,
          metaOf(r.response().metadata(), bytes.length.toLong, sha256(bytes))
        )
      )
    }

  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] =
    AwsErrors.call[Option[ObjectMeta]]("s3.HeadObject", key.uri) {
      case e: S3Exception if AwsErrors.notFound(e) => Right(None)
    } {
      val r = s3.headObject(
        HeadObjectRequest
          .builder()
          .bucket(key.bucket)
          .key(key.key)
          .checksumMode(ChecksumMode.ENABLED)
          .build()
      )
      Right(
        Some(
          metaOf(
            r.metadata(),
            Option(r.contentLength()).map(_.longValue).getOrElse(0L),
            textHashOf(r.checksumSHA256()).getOrElse("")
          )
        )
      )
    }

  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage] =
    if (maxKeys < 1 || maxKeys > 1000) Left(StorageError.Invalid("maxKeys must be within 1..1000"))
    else
      AwsErrors.plain("s3.ListObjectsV2", s"s3://$bucket/$prefix") {
        val b = ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).maxKeys(maxKeys)
        continuation.foreach(b.continuationToken)
        val r = s3.listObjectsV2(b.build())
        val keys = Option(r.contents()).map(_.asScala.toVector).getOrElse(Vector.empty).map(_.key())
        keys
          .foldLeft[Either[StorageError, Vector[ObjectKey]]](Right(Vector.empty)) { (acc, k) =>
            acc.flatMap(ks => ObjectKey.of(bucket, k).map(ks :+ _))
          }
          .map { ks =>
            val next =
              if (Option(r.isTruncated()).exists(_.booleanValue))
                Option(r.nextContinuationToken()).filter(_.nonEmpty)
              else None
            ListPage(ks.sortBy(_.key), next)
          }
      }
}
