package org.scholarchain.storage.aws

import scala.util.control.NonFatal

import software.amazon.awssdk.awscore.exception.AwsServiceException
import software.amazon.awssdk.core.exception.{
  ApiCallAttemptTimeoutException,
  ApiCallTimeoutException,
  SdkClientException,
  SdkException
}

import org.scholarchain.storage.api.StorageError

/** Maps AWS SDK v2 failures onto `StorageError` (P13B-B4). The rules, shared by every adapter:
  *
  *   - a service answer with HTTP status 429, a throttling error code, or any 5xx: `Transient`
  *     (retryable; callers retry with `org.scholarchain.storage.load.Retry`, idempotent calls
  *     only);
  *   - a client-side failure (connection refused or reset, timeout, unreadable response):
  *     `Transient` (the request may or may not have reached the service);
  *   - HTTP 404, or an error code ending in `NotFound`, `NotFoundException` or `NoSuchKey`:
  *     `NotFound`;
  *   - every other 4xx (validation, access denied, bad request): `Invalid`, permanent. An adapter
  *     maps the conditional-write refusals (S3 412, DynamoDB `ConditionalCheckFailedException`)
  *     itself, before this fallback.
  *
  * The text of an error is `<error code> (HTTP <status>)` only. The service's free-text message is
  * left out: it can echo request data (an ARN, a key), and the Secrets Manager adapter must never
  * print anything a caller passed in.
  */
object AwsErrors {

  private val ThrottlingCodes = Set(
    "Throttling",
    "ThrottlingException",
    "ThrottledException",
    "TooManyRequestsException",
    "ProvisionedThroughputExceededException",
    "RequestLimitExceeded",
    "RequestThrottled",
    "RequestThrottledException",
    "SlowDown",
    "BandwidthLimitExceeded",
    "TransactionInProgressException",
    "PriorRequestNotComplete"
  )

  /** The error code of a service exception, or `Unknown`. */
  def code(e: AwsServiceException): String =
    Option(e.awsErrorDetails())
      .flatMap(d => Option(d.errorCode()))
      .filter(_.nonEmpty)
      .getOrElse("Unknown")

  /** True when the service answer is a throttle or a 5xx. */
  def transient(e: AwsServiceException): Boolean =
    e.statusCode() == 429 || e.statusCode() >= 500 || ThrottlingCodes(
      code(e)
    ) || e.isThrottlingException

  /** True when the service answer names a missing resource. */
  def notFound(e: AwsServiceException): Boolean = {
    val c = code(e)
    e.statusCode() == 404 || c.endsWith("NotFound") || c.endsWith("NotFoundException") ||
    c == "NoSuchKey" || c == "NoSuchBucket"
  }

  /** The `<code> (HTTP <status>)` text of a service exception. */
  def describe(e: AwsServiceException): String = s"${code(e)} (HTTP ${e.statusCode()})"

  /** The default mapping of one failed call `operation` on `what`. */
  def map(operation: String, what: String, t: Throwable): StorageError = t match {
    case e: AwsServiceException if transient(e) => StorageError.Transient(operation, describe(e))
    case e: AwsServiceException if notFound(e)  => StorageError.NotFound(what)
    case e: AwsServiceException => StorageError.Invalid(s"$operation: ${describe(e)}")
    case _: ApiCallTimeoutException | _: ApiCallAttemptTimeoutException =>
      StorageError.Transient(operation, "timeout")
    case e: SdkClientException => StorageError.Transient(operation, clientText(e))
    case e: SdkException       => StorageError.Transient(operation, e.getClass.getSimpleName)
    case e                     => StorageError.Invalid(s"$operation: ${e.getClass.getSimpleName}")
  }

  /** A client-side failure: its class and the class of its root cause, never a message. */
  private def clientText(e: Throwable): String = {
    var root = e
    while (root.getCause != null && (root.getCause ne root)) root = root.getCause
    if (root eq e) e.getClass.getSimpleName
    else s"${e.getClass.getSimpleName}: ${root.getClass.getSimpleName}"
  }

  /** Runs one SDK call; a non-fatal throwable becomes a `StorageError` through `special` first,
    * then `map`. A fatal throwable is never caught.
    */
  def call[A](operation: String, what: String)(
      special: PartialFunction[Throwable, Either[StorageError, A]]
  )(body: => Either[StorageError, A]): Either[StorageError, A] =
    try body
    catch {
      case NonFatal(t) if special.isDefinedAt(t) => special(t)
      case NonFatal(t)                           => Left(map(operation, what, t))
    }

  /** `call` with no special case. */
  def plain[A](operation: String, what: String)(
      body: => Either[StorageError, A]
  ): Either[StorageError, A] =
    call(operation, what)(PartialFunction.empty)(body)
}
