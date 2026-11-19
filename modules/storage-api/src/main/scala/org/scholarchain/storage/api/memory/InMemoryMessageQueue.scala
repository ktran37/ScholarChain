package org.scholarchain.storage.api.memory

import scala.collection.mutable

import org.scholarchain.storage.api.*

/** In-memory `MessageQueue` with SQS standard-queue semantics as the port defines them, for tests
  * of every module (in `storage-api` main sources, like `InMemorySecretReader`, so other modules'
  * tests can use it without a test-scope dependency). Never wire it into a deployed composition.
  *
  * Semantics: messages are delivered in send order; a received message is invisible until its
  * visibility timeout passes (time from `clock`, milliseconds) and then becomes receivable again
  * with a new receipt handle and a higher `receiveCount`; `delete` with any handle the queue issued
  * removes the message (a second delete is accepted, as SQS accepts it); `changeVisibility` needs
  * the newest handle of a message still in flight, otherwise `ConditionFailed`. `waitSeconds` does
  * not block (nothing else can send meanwhile in a single-threaded test). Queues must be declared
  * (`queueUrls`); any other URL is `NotFound`. `failNext(op, n, error)` makes the next `n` calls of
  * `op` (`send`, `receive`, `delete`, `changeVisibility`) fail.
  */
final class InMemoryMessageQueue(queueUrls: Set[String], clock: () => Long = () => 0L)
    extends MessageQueue {

  private final case class Entry(
      id: String,
      message: OutgoingMessage,
      var receives: Int,
      var visibleAt: Long,
      var handle: Option[String]
  )

  private val queues =
    mutable.HashMap.from(queueUrls.toVector.map(_ -> mutable.ArrayBuffer.empty[Entry]))
  private val issued = mutable.HashMap.empty[String, (String, String)] // handle -> (queue, id)
  private val failures = mutable.HashMap.empty[String, (Int, StorageError)]
  private var sequence = 0L
  var calls: Map[String, Int] = Map.empty

  def failNext(op: String, n: Int, error: StorageError): Unit = failures.update(op, (n, error))

  /** Bodies of the messages still in `queueUrl` (in flight or not), in send order. */
  def bodies(queueUrl: String): Vector[String] =
    queues.get(queueUrl).map(_.map(_.message.body).toVector).getOrElse(Vector.empty)

  private def call(op: String): Option[StorageError] = {
    calls = calls.updated(op, calls.getOrElse(op, 0) + 1)
    failures.get(op) match {
      case Some((n, e)) if n > 0 => failures.update(op, (n - 1, e)); Some(e)
      case _                     => None
    }
  }

  private def queue(url: String): Either[StorageError, mutable.ArrayBuffer[Entry]] =
    queues.get(url).toRight(StorageError.NotFound(s"queue $url"))

  private def next(prefix: String): String = { sequence += 1; f"$prefix-$sequence%08d" }

  def send(queueUrl: String, message: OutgoingMessage): Either[StorageError, String] =
    call("send").orElse(MessageQueue.checkSend(queueUrl, message)).toLeft(()).flatMap { _ =>
      queue(queueUrl).map { q =>
        val id = next("msg")
        q += Entry(id, message, 0, clock(), None)
        id
      }
    }

  def receive(
      queueUrl: String,
      maxMessages: Int,
      waitSeconds: Int,
      visibilityTimeoutSeconds: Int
  ): Either[StorageError, Vector[ReceivedMessage]] =
    call("receive")
      .orElse(
        MessageQueue.checkReceive(queueUrl, maxMessages, waitSeconds, visibilityTimeoutSeconds)
      )
      .toLeft(())
      .flatMap { _ =>
        queue(queueUrl).map { q =>
          val now = clock()
          q.filter(_.visibleAt <= now).take(maxMessages).toVector.map { e =>
            val h = next("rh")
            e.receives += 1
            e.visibleAt = now + visibilityTimeoutSeconds * 1000L
            e.handle = Some(h)
            issued.update(h, (queueUrl, e.id))
            ReceivedMessage(e.id, h, e.message.body, e.message.attributes, e.receives)
          }
        }
      }

  def delete(queueUrl: String, receiptHandle: String): Either[StorageError, Unit] =
    call("delete").orElse(MessageQueue.checkHandle(queueUrl, receiptHandle)).toLeft(()).flatMap {
      _ =>
        queue(queueUrl).flatMap { q =>
          issued.get(receiptHandle) match {
            case Some((`queueUrl`, id)) =>
              q.indexWhere(_.id == id) match {
                case -1 => Right(())
                case i  => q.remove(i); Right(())
              }
            case _ => Left(StorageError.Invalid("ReceiptHandleIsInvalid"))
          }
        }
    }

  def changeVisibility(
      queueUrl: String,
      receiptHandle: String,
      timeoutSeconds: Int
  ): Either[StorageError, Unit] =
    call("changeVisibility")
      .orElse(MessageQueue.checkHandle(queueUrl, receiptHandle))
      .orElse(
        Option.when(timeoutSeconds < 0 || timeoutSeconds > MessageQueue.MaxVisibilitySeconds)(
          StorageError.Invalid(
            s"visibility timeout must be within 0..${MessageQueue.MaxVisibilitySeconds}"
          )
        )
      )
      .toLeft(())
      .flatMap { _ =>
        queue(queueUrl).flatMap { q =>
          issued.get(receiptHandle) match {
            case Some((`queueUrl`, id)) =>
              val now = clock()
              q.find(_.id == id) match {
                case Some(e) if e.handle.contains(receiptHandle) && e.visibleAt > now =>
                  e.visibleAt = now + timeoutSeconds * 1000L; Right(())
                case _ =>
                  Left(StorageError.ConditionFailed(s"message $id", "MessageNotInflight"))
              }
            case _ => Left(StorageError.Invalid("ReceiptHandleIsInvalid"))
          }
        }
      }
}
