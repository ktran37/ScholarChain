package org.scholarchain.storage.api

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import org.scholarchain.core.ScholarPickler

/** A value that must never be printed: an API key or bearer token read from Secrets Manager.
  *
  * It is a plain class, not a case class, so no `Product` printer (munit diffs, pprint) walks its
  * field. `toString` is `Redacted(<redacted>)`; `hashCode` is a constant, so no hash of the value
  * leaks into logs or collections; `equals` compares in constant time (`MessageDigest.isEqual`).
  * The only JSON writer in scope writes `"<redacted>"`, and there is no reader. The single way to
  * the text is the explicit accessor `reveal`, which a caller uses at the point of use (an HTTP
  * header) and never logs.
  */
final class Redacted private (private val value: String) {

  /** The secret text. Call only where it is sent (a request header); never log the result. */
  def reveal: String = value

  /** Its length in characters (safe to log). */
  def length: Int = value.length

  override def toString: String = Redacted.Shown

  override def hashCode: Int = 0x5ec2e7

  override def equals(other: Any): Boolean = other match {
    case r: Redacted =>
      MessageDigest.isEqual(
        value.getBytes(StandardCharsets.UTF_8),
        r.value.getBytes(StandardCharsets.UTF_8)
      )
    case _ => false
  }
}

object Redacted {

  /** What every printing of a `Redacted` shows. */
  val Shown: String = "Redacted(<redacted>)"

  /** What the JSON writer writes. */
  val Written: String = "<redacted>"

  /** Wraps `value`; `None` for a null or empty text (an empty secret is never valid). */
  def of(value: String): Option[Redacted] =
    if (value == null || value.isEmpty) None else Some(new Redacted(value))

  /** Writes `"<redacted>"`, never the value. There is deliberately no reader. */
  given writer: ScholarPickler.Writer[Redacted] =
    summon[ScholarPickler.Writer[String]].comap[Redacted](_ => Written)
}

/** Why a secret was not read. No case carries the secret value, the secret ID or the service's
  * free-text message (which may echo an ARN): only a fixed reason and the service error code.
  */
sealed trait SecretError {
  def message: String
  def retryable: Boolean = false
}

object SecretError {

  /** No such secret, or it has no current version. */
  case object NotFound extends SecretError {
    def message: String = "secret not found"
  }

  /** The caller may not read it (IAM or KMS refused). */
  final case class AccessDenied(code: String) extends SecretError {
    def message: String = s"secret access denied ($code)"
  }

  /** Throttled by the service; retry with backoff. */
  final case class Throttled(code: String) extends SecretError {
    def message: String = s"secret read throttled ($code)"
    override def retryable: Boolean = true
  }

  /** Anything else: an invalid ID or request, a binary-only secret, a 5xx or a network failure
    * (`retryable` true only for the transient ones).
    */
  final case class Failed(code: String, override val retryable: Boolean) extends SecretError {
    def message: String = s"secret not read ($code)"
  }
}

/** Reads one string secret by ID (a Secrets Manager name or ARN, taken from configuration, for
  * example `secrets.apiTokenSecretId`). Implemented in `storage` over Secrets Manager
  * `GetSecretValue` (`AWSCURRENT` version); an in-memory implementation for tests is
  * `org.scholarchain.storage.api.memory.InMemorySecretReader`.
  *
  * Contract: never throws; the value only ever travels inside `Redacted`; no error, log line or
  * exception message contains the value. A secret stored as binary only is `Failed`, not decoded.
  */
trait SecretReader {
  def read(secretId: String): Either[SecretError, Redacted]
}
