package org.scholarchain.storage.api

import java.nio.charset.StandardCharsets

/** A message attribute value: the SQS `String` and `Number` data types (no binary). A `Number` is
  * decimal text, as SQS carries it.
  */
enum MessageAttribute {
  case Text(value: String)
  case Number(value: String)
}

/** One message to send.
  *
  * @param deduplicationId
  *   FIFO queues only (`MessageDeduplicationId`); refused for a standard queue
  * @param groupId
  *   FIFO queues only (`MessageGroupId`, required there); refused for a standard queue. The
  *   embedding queue is a standard queue (`infra/terraform/modules/embedding-worker/main.tf`), so
  *   its producers leave both unset.
  */
final case class OutgoingMessage(
    body: String,
    attributes: Map[String, MessageAttribute] = Map.empty,
    deduplicationId: Option[String] = None,
    groupId: Option[String] = None
)

/** One received message. `receiptHandle` identifies this receipt (not the message): delete and
  * visibility changes use it. `receiveCount` is SQS `ApproximateReceiveCount` (1 on the first
  * receipt).
  */
final case class ReceivedMessage(
    messageId: String,
    receiptHandle: String,
    body: String,
    attributes: Map[String, MessageAttribute],
    receiveCount: Int
)

/** A message queue (SQS), addressed by queue URL from configuration (`queues.embeddingQueueUrl`,
  * `queues.embeddingDlqUrl`). Implemented in `storage` over SQS; an in-memory implementation for
  * tests is `org.scholarchain.storage.api.memory.InMemoryMessageQueue`.
  *
  * Delivery is at least once (a standard queue): a consumer must be idempotent, and deletes a
  * message by its receipt handle only after it finished the work. Deleting a received message is
  * the queue's acknowledgement, not data destruction; there is no purge and no queue deletion.
  *
  * `send` is not idempotent on a standard queue: a `Transient` error after the request was sent
  * leaves the outcome unknown, and a retry may deliver the message twice (consumers tolerate it).
  * `receive`, `delete` and `changeVisibility` are safe to retry.
  */
trait MessageQueue {

  /** Sends one message; returns the SQS message ID. */
  def send(queueUrl: String, message: OutgoingMessage): Either[StorageError, String]

  /** Up to `maxMessages` (1 to 10) messages, waiting up to `waitSeconds` (0 to 20) for the first
    * one (long polling), each hidden from other consumers for `visibilityTimeoutSeconds` (0 to
    * 43,200). An empty result is not an error.
    */
  def receive(
      queueUrl: String,
      maxMessages: Int,
      waitSeconds: Int,
      visibilityTimeoutSeconds: Int
  ): Either[StorageError, Vector[ReceivedMessage]]

  /** Deletes the message of `receiptHandle` (the consumer's acknowledgement). */
  def delete(queueUrl: String, receiptHandle: String): Either[StorageError, Unit]

  /** Sets the remaining visibility timeout of an in-flight message (0 to 43,200 seconds). A message
    * that is not in flight any more is `ConditionFailed`.
    */
  def changeVisibility(
      queueUrl: String,
      receiptHandle: String,
      timeoutSeconds: Int
  ): Either[StorageError, Unit]
}

/** The SQS limits and input rules the queue ports share (SQS developer guide, "Amazon SQS message
  * quotas" and the SendMessage / ReceiveMessage API references; not captured through the aws-docs
  * MCP server, which the storage agent is not granted: verify before relying on a limit near its
  * bound). The body limit is the long-standing 256 KiB; a later raise by the service does not make
  * these checks wrong, only stricter.
  */
object MessageQueue {

  val MaxMessagesPerReceive: Int = 10
  val MaxWaitSeconds: Int = 20
  val MaxVisibilitySeconds: Int = 43200
  val MaxBodyBytes: Int = 256 * 1024
  val MaxAttributes: Int = 10
  val MaxAttributeNameLength: Int = 256
  val MaxIdLength: Int = 128

  private val AttributeName = "^[A-Za-z0-9_.-]{1,256}$".r
  private val Decimal = "^-?[0-9]+(\\.[0-9]+)?([eE][-+]?[0-9]+)?$".r
  private val FifoId = "^[A-Za-z0-9!\"#$%&'()*+,./:;<=>?@\\[\\\\\\]^_`{|}~-]{1,128}$".r

  /** True when `url` names a FIFO queue (its name ends in `.fifo`). */
  def isFifo(queueUrl: String): Boolean = queueUrl != null && queueUrl.endsWith(".fifo")

  private def allowedChar(cp: Int): Boolean =
    cp == 0x9 || cp == 0xa || cp == 0xd || (cp >= 0x20 && cp <= 0xd7ff) ||
      (cp >= 0xe000 && cp <= 0xfffd) || (cp >= 0x10000 && cp <= 0x10ffff)

  /** Well-formed UTF-16 (no lone surrogate) of characters SQS accepts. */
  private def textOk(s: String): Boolean =
    wellFormed(s) && s.codePoints().allMatch(cp => allowedChar(cp))

  private def wellFormed(s: String): Boolean = {
    var i = 0
    var ok = true
    while (ok && i < s.length) {
      val c = s.charAt(i)
      if (Character.isHighSurrogate(c)) {
        ok = i + 1 < s.length && Character.isLowSurrogate(s.charAt(i + 1)); i += 2
      } else { ok = !Character.isLowSurrogate(c); i += 1 }
    }
    ok
  }

  /** The violations of `message` for `queueUrl`, as SQS would refuse them; `None` when it may be
    * sent.
    */
  def checkSend(queueUrl: String, message: OutgoingMessage): Option[StorageError] = {
    def bad(s: String) = Some(StorageError.Invalid(s))
    if (queueUrl == null || queueUrl.isEmpty) bad("a queue URL is required")
    else if (message == null || message.body == null || message.body.isEmpty)
      bad("a message body must not be empty")
    else if (!textOk(message.body)) bad("the message body holds a character SQS does not accept")
    else if (message.body.getBytes(StandardCharsets.UTF_8).length > MaxBodyBytes)
      Some(StorageError.LimitExceeded("MaxBodyBytes", s"body above $MaxBodyBytes bytes"))
    else if (message.attributes == null || message.attributes.size > MaxAttributes)
      Some(StorageError.LimitExceeded("MaxAttributes", s"more than $MaxAttributes attributes"))
    else
      message.attributes.toVector.sortBy(_._1).collectFirst {
        case (n, _)
            if n == null || !AttributeName.matches(n) || n.contains("..") || n.startsWith(".") ||
              n.endsWith(".") || n.toLowerCase.startsWith("aws.") ||
              n.toLowerCase.startsWith("amazon.") =>
          StorageError.Invalid(s"attribute name '$n' is not allowed")
        case (n, MessageAttribute.Text(v)) if v == null || v.isEmpty || !textOk(v) =>
          StorageError.Invalid(s"attribute $n must be non-empty text SQS accepts")
        case (n, MessageAttribute.Number(v)) if v == null || !Decimal.matches(v) =>
          StorageError.Invalid(s"attribute $n must be a decimal number")
      } match {
        case Some(e)                  => Some(e)
        case None if isFifo(queueUrl) =>
          if (message.groupId.forall(g => !FifoId.matches(g)))
            bad("a FIFO queue needs a group ID of 1 to 128 allowed characters")
          else if (message.deduplicationId.exists(d => !FifoId.matches(d)))
            bad("a deduplication ID is 1 to 128 allowed characters")
          else None
        case None =>
          if (message.groupId.isDefined || message.deduplicationId.isDefined)
            bad("group and deduplication IDs are for FIFO queues only")
          else None
      }
  }

  /** The violations of a receive request; `None` when it may be sent. */
  def checkReceive(
      queueUrl: String,
      maxMessages: Int,
      waitSeconds: Int,
      visibilityTimeoutSeconds: Int
  ): Option[StorageError] =
    if (queueUrl == null || queueUrl.isEmpty) Some(StorageError.Invalid("a queue URL is required"))
    else if (maxMessages < 1 || maxMessages > MaxMessagesPerReceive)
      Some(StorageError.Invalid(s"maxMessages must be within 1..$MaxMessagesPerReceive"))
    else if (waitSeconds < 0 || waitSeconds > MaxWaitSeconds)
      Some(StorageError.Invalid(s"waitSeconds must be within 0..$MaxWaitSeconds"))
    else if (visibilityTimeoutSeconds < 0 || visibilityTimeoutSeconds > MaxVisibilitySeconds)
      Some(StorageError.Invalid(s"visibility timeout must be within 0..$MaxVisibilitySeconds"))
    else None

  /** The violations of a receipt-handle call; `None` when it may be sent. */
  def checkHandle(queueUrl: String, receiptHandle: String): Option[StorageError] =
    if (queueUrl == null || queueUrl.isEmpty) Some(StorageError.Invalid("a queue URL is required"))
    else if (receiptHandle == null || receiptHandle.isEmpty)
      Some(StorageError.Invalid("a receipt handle is required"))
    else None
}
