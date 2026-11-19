package org.scholarchain.storage.aws

import scala.jdk.CollectionConverters.*

import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.{
  ChangeMessageVisibilityRequest,
  DeleteMessageRequest,
  MessageAttributeValue,
  MessageNotInflightException,
  MessageSystemAttributeName,
  OverLimitException,
  QueueDoesNotExistException,
  ReceiptHandleIsInvalidException,
  ReceiveMessageRequest,
  SendMessageRequest
}

import org.scholarchain.storage.api.*

/** `MessageQueue` over Amazon SQS (`software.amazon.awssdk:sqs`, synchronous client; the SDK speaks
  * the SQS JSON protocol), P13B-B4.
  *
  * SDK operations: `SendMessage`, `ReceiveMessage` (all message attributes and the
  * `ApproximateReceiveCount` system attribute requested), `DeleteMessage` and
  * `ChangeMessageVisibility`. No purge, no queue creation or deletion. The SDK's MD5 checks of the
  * sent and received bodies and attributes stay on. Input rules are `MessageQueue.checkSend`,
  * `checkReceive` and `checkHandle`, applied before any request.
  *
  * Errors: `QueueDoesNotExist` is `NotFound`; `ReceiptHandleIsInvalid` is `Invalid`;
  * `MessageNotInflight` is `ConditionFailed`; `OverLimit` is `LimitExceeded`; throttling, 5xx and
  * client failures are `Transient` (`AwsErrors`). A `Transient` send leaves the outcome unknown
  * (see the port).
  */
final class SqsMessageQueue(sqs: SqsClient) extends MessageQueue {

  private val special: PartialFunction[Throwable, Either[StorageError, Nothing]] = {
    case e: QueueDoesNotExistException =>
      Left(StorageError.NotFound(s"queue (${AwsErrors.code(e)})"))
    case e: ReceiptHandleIsInvalidException => Left(StorageError.Invalid(AwsErrors.describe(e)))
    case e: MessageNotInflightException     =>
      Left(StorageError.ConditionFailed("message", AwsErrors.describe(e)))
    case e: OverLimitException => Left(StorageError.LimitExceeded("sqs", AwsErrors.describe(e)))
  }

  private def toSdk(a: MessageAttribute): MessageAttributeValue = a match {
    case MessageAttribute.Text(v) =>
      MessageAttributeValue.builder().dataType("String").stringValue(v).build()
    case MessageAttribute.Number(v) =>
      MessageAttributeValue.builder().dataType("Number").stringValue(v).build()
  }

  private def fromSdk(
      name: String,
      a: MessageAttributeValue
  ): Either[StorageError, MessageAttribute] =
    Option(a.dataType()).getOrElse("") match {
      case t if t == "String" || t.startsWith("String.") =>
        Right(MessageAttribute.Text(a.stringValue()))
      case t if t == "Number" || t.startsWith("Number.") =>
        Right(MessageAttribute.Number(a.stringValue()))
      case _ =>
        Left(StorageError.Invalid(s"message attribute $name has a type the port does not read"))
    }

  def send(queueUrl: String, message: OutgoingMessage): Either[StorageError, String] =
    MessageQueue.checkSend(queueUrl, message).toLeft(()).flatMap { _ =>
      AwsErrors.call[String]("sqs.SendMessage", "queue")(special) {
        val b = SendMessageRequest.builder().queueUrl(queueUrl).messageBody(message.body)
        if (message.attributes.nonEmpty)
          b.messageAttributes(message.attributes.map((k, v) => k -> toSdk(v)).asJava)
        message.groupId.foreach(b.messageGroupId)
        message.deduplicationId.foreach(b.messageDeduplicationId)
        val r = sqs.sendMessage(b.build())
        Option(r.messageId())
          .filter(_.nonEmpty)
          .toRight(StorageError.Transient("sqs.SendMessage", "answer without a message ID"))
      }
    }

  def receive(
      queueUrl: String,
      maxMessages: Int,
      waitSeconds: Int,
      visibilityTimeoutSeconds: Int
  ): Either[StorageError, Vector[ReceivedMessage]] =
    MessageQueue
      .checkReceive(queueUrl, maxMessages, waitSeconds, visibilityTimeoutSeconds)
      .toLeft(())
      .flatMap { _ =>
        AwsErrors.call[Vector[ReceivedMessage]]("sqs.ReceiveMessage", "queue")(special) {
          val r = sqs.receiveMessage(
            ReceiveMessageRequest
              .builder()
              .queueUrl(queueUrl)
              .maxNumberOfMessages(maxMessages)
              .waitTimeSeconds(waitSeconds)
              .visibilityTimeout(visibilityTimeoutSeconds)
              .messageAttributeNames("All")
              .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT)
              .build()
          )
          val msgs = if (r.hasMessages) r.messages().asScala.toVector else Vector.empty
          msgs.foldLeft[Either[StorageError, Vector[ReceivedMessage]]](Right(Vector.empty)) {
            (acc, m) =>
              acc.flatMap { out =>
                val attrs =
                  if (m.hasMessageAttributes) m.messageAttributes().asScala.toVector.sortBy(_._1)
                  else Vector.empty
                attrs
                  .foldLeft[Either[StorageError, Map[String, MessageAttribute]]](Right(Map.empty)) {
                    case (a, (k, v)) =>
                      a.flatMap(mm => fromSdk(k, v).map(x => mm.updated(k, x)))
                  }
                  .map { as =>
                    val count = Option(m.attributes())
                      .flatMap(x =>
                        Option(x.get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT))
                      )
                      .flatMap(_.toIntOption)
                      .getOrElse(1)
                    out :+ ReceivedMessage(m.messageId(), m.receiptHandle(), m.body(), as, count)
                  }
              }
          }
        }
      }

  def delete(queueUrl: String, receiptHandle: String): Either[StorageError, Unit] =
    MessageQueue.checkHandle(queueUrl, receiptHandle).toLeft(()).flatMap { _ =>
      AwsErrors.call[Unit]("sqs.DeleteMessage", "queue")(special) {
        sqs.deleteMessage(
          DeleteMessageRequest.builder().queueUrl(queueUrl).receiptHandle(receiptHandle).build()
        )
        Right(())
      }
    }

  def changeVisibility(
      queueUrl: String,
      receiptHandle: String,
      timeoutSeconds: Int
  ): Either[StorageError, Unit] =
    MessageQueue
      .checkHandle(queueUrl, receiptHandle)
      .orElse(
        Option.when(timeoutSeconds < 0 || timeoutSeconds > MessageQueue.MaxVisibilitySeconds)(
          StorageError.Invalid(
            s"visibility timeout must be within 0..${MessageQueue.MaxVisibilitySeconds}"
          )
        )
      )
      .toLeft(())
      .flatMap { _ =>
        AwsErrors.call[Unit]("sqs.ChangeMessageVisibility", "queue")(special) {
          sqs.changeMessageVisibility(
            ChangeMessageVisibilityRequest
              .builder()
              .queueUrl(queueUrl)
              .receiptHandle(receiptHandle)
              .visibilityTimeout(timeoutSeconds)
              .build()
          )
          Right(())
        }
      }
}
