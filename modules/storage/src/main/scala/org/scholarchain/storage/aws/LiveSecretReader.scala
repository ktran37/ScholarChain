package org.scholarchain.storage.aws

import scala.util.control.NonFatal

import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

/** A Secrets Manager `SecretReader` that owns its one SDK client and closes it (P16-WO-01e). Built
  * only by `LiveClients.secretReader(region)` (deployed) or `LiveClients.stubbedSecretReader`
  * (offline tests); it holds no S3, DynamoDB, S3 Vectors, Neptune or SQS client.
  *
  * `read` delegates to `SecretsManagerReader` (same error mapping, value only inside `Redacted`).
  * After `close` a read is refused with `Failed("ReaderClosed")` and sends no request. `close` is
  * idempotent: it closes the SDK client, the HTTP client and (deployed only) the credentials
  * provider once; a failure to close one does not stop the others.
  *
  * No AWS SDK type appears in this class's public API.
  *
  * @param clientServices
  *   the SDK service name of every SDK client built (exactly `Vector("secretsmanager")`)
  */
final class LiveSecretReader private[aws] (
    underlying: SecretReader,
    val clientServices: Vector[String],
    closers: Vector[AutoCloseable]
) extends SecretReader
    with AutoCloseable {

  @volatile private var closed = false

  def read(secretId: String): Either[SecretError, Redacted] =
    if (closed) Left(SecretError.Failed("ReaderClosed", retryable = false))
    else underlying.read(secretId)

  def close(): Unit = synchronized {
    if (!closed) {
      closed = true
      closers.foreach(c =>
        try c.close()
        catch { case NonFatal(_) => () }
      )
    }
  }

  def isClosed: Boolean = closed

  override def toString: String = s"LiveSecretReader(${clientServices.mkString(", ")})"
}
