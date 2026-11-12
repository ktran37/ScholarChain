package org.scholarchain.storage.fake

import scala.collection.mutable

import org.scholarchain.storage.api.*
import org.scholarchain.storage.load.RunFiles

/** In-memory `ObjectStore` with S3's create-only semantics as the port defines them: no delete, no
  * overwrite, `sha256` checked against the bytes, listing in key order with continuation tokens.
  * `mutations` counts every object created through the port (seeding does not count).
  * `failNext(op, n, error)` makes the next `n` calls of `op` (`put`, `get`, `list`) fail.
  */
final class InMemoryObjectStore extends ObjectStore {

  private val objects = mutable.TreeMap.empty[(String, String), StoredObject]
  private val failures = mutable.HashMap.empty[String, (Int, StorageError)]
  var mutations: Int = 0
  var calls: Map[String, Int] = Map.empty

  private def call(op: String): Option[StorageError] = {
    calls = calls.updated(op, calls.getOrElse(op, 0) + 1)
    failures.get(op) match {
      case Some((n, e)) if n > 0 =>
        failures.update(op, (n - 1, e)); Some(e)
      case _ => None
    }
  }

  def failNext(op: String, n: Int, error: StorageError): Unit = failures.update(op, (n, error))

  /** Puts bytes directly (fixtures), bypassing the port and the counter. */
  def seed(bucket: String, key: String, bytes: Array[Byte]): Unit = {
    val k =
      ObjectKey.of(bucket, key).fold(e => throw new IllegalArgumentException(e.message), identity)
    objects.update(
      (bucket, key),
      StoredObject(k, bytes, ObjectMeta(RunFiles.sha256(bytes), bytes.length.toLong))
    )
  }

  def keys(bucket: String, prefix: String): Vector[String] =
    objects.keysIterator.collect {
      case (b, k) if b == bucket && k.startsWith(prefix) => k
    }.toVector

  def bytesOf(bucket: String, key: String): Option[Array[Byte]] =
    objects.get((bucket, key)).map(_.bytes)

  def putIfAbsent(
      key: ObjectKey,
      bytes: Array[Byte],
      meta: ObjectMeta
  ): Either[StorageError, PutOutcome] =
    call("put") match {
      case Some(e) => Left(e)
      case None    =>
        ObjectMeta.check(meta, bytes).flatMap { _ =>
          if (RunFiles.sha256(bytes) != meta.sha256)
            Left(StorageError.Invalid(s"sha256 does not match the bytes of ${key.uri}"))
          else if (key.key.endsWith("/")) Left(StorageError.Invalid("cannot put a folder key"))
          else
            objects.get((key.bucket, key.key)) match {
              case Some(o) if o.meta.sha256 == meta.sha256 => Right(PutOutcome.Unchanged)
              case Some(o)                                 =>
                Left(StorageError.ConditionFailed(key.uri, s"exists with ${o.meta.sha256}"))
              case None =>
                objects.update((key.bucket, key.key), StoredObject(key, bytes.clone(), meta))
                mutations += 1
                Right(PutOutcome.Created)
            }
        }
    }

  def get(key: ObjectKey): Either[StorageError, StoredObject] =
    call("get") match {
      case Some(e) => Left(e)
      case None    =>
        objects.get((key.bucket, key.key)) match {
          case Some(o) => Right(o.copy(bytes = o.bytes.clone()))
          case None    => Left(StorageError.NotFound(key.uri))
        }
    }

  def head(key: ObjectKey): Either[StorageError, Option[ObjectMeta]] =
    call("head") match {
      case Some(e) => Left(e)
      case None    => Right(objects.get((key.bucket, key.key)).map(_.meta))
    }

  def list(
      bucket: String,
      prefix: String,
      maxKeys: Int,
      continuation: Option[String]
  ): Either[StorageError, ListPage] =
    call("list") match {
      case Some(e)                               => Left(e)
      case None if maxKeys < 1 || maxKeys > 1000 =>
        Left(StorageError.Invalid("maxKeys must be within 1..1000"))
      case None =>
        val all = objects.valuesIterator
          .filter(o => o.key.bucket == bucket && o.key.key.startsWith(prefix))
          .filter(o => continuation.forall(t => o.key.key > t))
          .map(_.key)
          .toVector
        val page = all.take(maxKeys)
        Right(ListPage(page, if (all.size > maxKeys) page.lastOption.map(_.key) else None))
    }
}
