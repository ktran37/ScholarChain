package org.scholarchain.storage.api

import java.nio.charset.StandardCharsets

import org.scholarchain.core.IdFormat

/** One object location. `key` is a relative S3 key: non-empty, at most `ServiceLimits.S3KeyBytes`
  * UTF-8 bytes, no leading `/`, no empty, `.` or `..` segment. Build it with `ObjectKey.of`.
  */
final case class ObjectKey private (bucket: String, key: String) {

  /** The `s3://bucket/key` form used in load requests and provenance. */
  def uri: String = s"s3://$bucket/$key"

  /** The last segment of the key (the file name). */
  def name: String = key.substring(key.lastIndexOf('/') + 1)
}

object ObjectKey {

  /** A valid key, or `StorageError.Invalid`. A trailing `/` (a folder prefix) is allowed. */
  def of(bucket: String, key: String): Either[StorageError, ObjectKey] =
    if (bucket == null || bucket.trim.isEmpty || bucket.contains('/'))
      Left(StorageError.Invalid("bucket must be a non-blank name without '/'"))
    else if (key == null || key.isEmpty) Left(StorageError.Invalid("key must not be empty"))
    else if (key.getBytes(StandardCharsets.UTF_8).length > ServiceLimits.S3KeyBytes)
      Left(StorageError.Invalid(s"key is longer than ${ServiceLimits.S3KeyBytes} bytes"))
    else if (key.startsWith("/")) Left(StorageError.Invalid("key must not start with '/'"))
    else {
      val segments = key.stripSuffix("/").split("/", -1).toVector
      if (segments.exists(s => s.isEmpty || s == "." || s == ".."))
        Left(StorageError.Invalid(s"key '$key' has an empty, '.' or '..' segment"))
      else Right(new ObjectKey(bucket, key))
    }
}

/** Metadata stored with an object. `sha256` is the content hash (`sha256:` and 64 lowercase hex) of
  * the stored bytes; the store refuses a put whose hash does not match the bytes.
  *
  * @param sourceRef
  *   where the bytes came from (the source object URI or the producing run's file path)
  * @param runId
  *   the run that produced the bytes, when known
  * @param schemaVersion
  *   the core contract or file layout version of the bytes, when they follow one
  */
final case class ObjectMeta(
    sha256: String,
    length: Long,
    sourceRef: Option[String] = None,
    runId: Option[String] = None,
    schemaVersion: Option[String] = None
)

object ObjectMeta {

  /** The violations of a metadata value against the bytes it describes. */
  def check(meta: ObjectMeta, bytes: Array[Byte]): Either[StorageError, Unit] =
    if (meta == null || bytes == null) Left(StorageError.Invalid("metadata and bytes are required"))
    else if (!IdFormat.isTextHash(meta.sha256))
      Left(StorageError.Invalid("sha256 must be sha256: and 64 lowercase hex"))
    else if (meta.length != bytes.length.toLong)
      Left(StorageError.Invalid(s"length ${meta.length} differs from ${bytes.length} bytes"))
    else if (meta.runId.exists(r => !IdFormat.isRunId(r)))
      Left(StorageError.Invalid("runId must be a run ID"))
    else Right(())
}

/** An object read back: its key, bytes and metadata. */
final case class StoredObject(key: ObjectKey, bytes: Array[Byte], meta: ObjectMeta)

/** Result of a create-only put. */
enum PutOutcome {

  /** The object did not exist and was written. */
  case Created

  /** The object existed with the same `sha256`; nothing was written. */
  case Unchanged
}

/** One page of a listing: keys in ascending order and the continuation token of the next page. */
final case class ListPage(keys: Vector[ObjectKey], next: Option[String])

/** Ordinary S3: raw, curated, graph, semantic-context, reports and logs objects (layout in
  * `org.scholarchain.storage.api.schema.S3Layout`).
  *
  * There is no delete and no unconditional overwrite: `putIfAbsent` creates an object or confirms
  * an identical one, and refuses different bytes under an existing key (`ConditionFailed`). An S3
  * adapter implements it with a conditional `PutObject` (`If-None-Match: *`) and, on a 412,
  * compares the stored `sha256`. Deletes and cleanup are human actions.
  */
trait ObjectStore {

  /** Creates the object, or returns `Unchanged` when it exists with the same `sha256`. */
  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome]

  /** The object, or `NotFound`. */
  def get(key: ObjectKey): Either[StorageError, StoredObject]

  /** The object's metadata, or `None` when it does not exist. */
  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]]

  /** One page of keys that start with `prefix`, ascending, at most `maxKeys` (1 to 1,000). */
  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage]
}
