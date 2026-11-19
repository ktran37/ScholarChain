package org.scholarchain.storage.api.memory

import scala.collection.mutable

import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

/** In-memory `SecretReader` for tests of every module (it lives in `storage-api` main sources so
  * that `rag`, `services` and the `tests` tree can use it without a test-scope dependency). Never
  * wire it into a deployed composition: its values come from the test that builds it.
  *
  * `values` maps a secret ID (name or ARN) to its string value. `denied` IDs answer `AccessDenied`;
  * `failNext(error, n)` makes the next `n` reads fail with `error`. `reads` counts calls by ID;
  * `toString` never prints a value.
  */
final class InMemorySecretReader(values: Map[String, String], denied: Set[String] = Set.empty)
    extends SecretReader {

  private var failures = Vector.empty[SecretError]
  private val counts = mutable.HashMap.empty[String, Int]

  def failNext(error: SecretError, n: Int): Unit = failures = Vector.fill(n)(error) ++ failures

  def reads(secretId: String): Int = counts.getOrElse(secretId, 0)

  def read(secretId: String): Either[SecretError, Redacted] = {
    counts.update(secretId, reads(secretId) + 1)
    failures.headOption match {
      case Some(e) =>
        failures = failures.tail; Left(e)
      case None =>
        if (secretId == null || secretId.isEmpty)
          Left(SecretError.Failed("InvalidParameter", false))
        else if (denied.contains(secretId)) Left(SecretError.AccessDenied("AccessDeniedException"))
        else
          values.get(secretId) match {
            case None    => Left(SecretError.NotFound)
            case Some(v) =>
              Redacted.of(v).toRight(SecretError.Failed("EmptySecretString", false))
          }
    }
  }

  override def toString: String = s"InMemorySecretReader(${values.size} secrets, values hidden)"
}
