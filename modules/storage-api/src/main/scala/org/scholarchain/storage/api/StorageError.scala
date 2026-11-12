package org.scholarchain.storage.api

/** The failure of one port call. Ports return `Either[StorageError, A]` and never throw on bad
  * input or a refused call.
  *
  * `retryable` is true only for transient failures (throttling, a 5xx answer, a timeout). Callers
  * retry those with bounded exponential backoff (`org.scholarchain.storage.load.Retry`); every
  * other error is permanent and is reported, never retried.
  */
sealed trait StorageError {
  def message: String
  def retryable: Boolean = false
}

object StorageError {

  /** The object, item, vector, index or load job does not exist. */
  final case class NotFound(what: String) extends StorageError {
    def message: String = s"not found: $what"
  }

  /** A conditional write was refused: the target exists with other content, or the expected version
    * did not match. Nothing was written.
    */
  final case class ConditionFailed(what: String, detail: String) extends StorageError {
    def message: String = s"condition failed for $what: $detail"
  }

  /** A transient failure (throttling, service error, timeout); safe to retry. */
  final case class Transient(operation: String, detail: String) extends StorageError {
    def message: String = s"transient failure in $operation: $detail"
    override def retryable: Boolean = true
  }

  /** A documented service limit would be exceeded (batch size, item size, metadata size). */
  final case class LimitExceeded(limit: String, detail: String) extends StorageError {
    def message: String = s"limit $limit exceeded: $detail"
  }

  /** The request itself is invalid (malformed key, wrong dimension, write clause in a query). */
  final case class Invalid(detail: String) extends StorageError {
    def message: String = s"invalid request: $detail"
  }
}
