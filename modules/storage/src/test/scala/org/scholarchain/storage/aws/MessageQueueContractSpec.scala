package org.scholarchain.storage.aws

import java.nio.charset.StandardCharsets

import scala.collection.mutable

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemoryMessageQueue

/** A mutable test clock in milliseconds. */
final class TestClock { var now: Long = 0L; def apply(): Long = now }

/** The behavioural `MessageQueue` contract (P13B-B4), run against `InMemoryMessageQueue` and
  * against `SqsMessageQueue` over a stateful local SQS stub (JSON protocol, with the MD5 answers
  * the SDK checks), so both answer the same way.
  */
abstract class MessageQueueContract(name: String) extends FunSuite {

  /** A fresh queue port, the URL of its one queue, the clock it uses, and the cleanup. */
  def fresh(): (MessageQueue, String, TestClock, () => Unit)

  private def withQueue(body: (MessageQueue, String, TestClock) => Unit): Unit = {
    val (q, url, clock, done) = fresh()
    try body(q, url, clock)
    finally done()
  }

  test(s"$name: a sent message is received with its body, attributes and receive count") {
    withQueue { (q, url, _) =>
      val attrs = Map("kind" -> MessageAttribute.Text("embed"), "n" -> MessageAttribute.Number("3"))
      assert(q.send(url, OutgoingMessage("""{"batch":"b-1"}""", attrs)).isRight)
      val got = q.receive(url, 10, 0, 30).toOption.get
      assertEquals(got.map(_.body), Vector("""{"batch":"b-1"}"""))
      assertEquals(got.head.attributes, attrs)
      assertEquals(got.head.receiveCount, 1)
    }
  }

  test(
    s"$name: an in-flight message is hidden, returns after its visibility timeout, and is deleted by handle"
  ) {
    withQueue { (q, url, clock) =>
      q.send(url, OutgoingMessage("one"))
      val first = q.receive(url, 1, 0, 30).toOption.get.head
      assertEquals(q.receive(url, 10, 0, 30), Right(Vector.empty))
      clock.now += 30000
      val again = q.receive(url, 1, 0, 30).toOption.get.head
      assertEquals((again.body, again.receiveCount), ("one", 2))
      assertEquals(q.delete(url, again.receiptHandle), Right(()))
      clock.now += 60000
      assertEquals(q.receive(url, 10, 0, 30), Right(Vector.empty))
      assertNotEquals(first.receiptHandle, again.receiptHandle)
    }
  }

  test(
    s"$name: changeVisibility extends an in-flight message; a message not in flight is ConditionFailed"
  ) {
    withQueue { (q, url, clock) =>
      q.send(url, OutgoingMessage("one"))
      val m = q.receive(url, 1, 0, 10).toOption.get.head
      assertEquals(q.changeVisibility(url, m.receiptHandle, 100), Right(()))
      clock.now += 50000
      assertEquals(q.receive(url, 10, 0, 10), Right(Vector.empty), "still hidden")
      clock.now += 60000
      assert(
        q.changeVisibility(url, m.receiptHandle, 100)
          .left
          .exists(_.isInstanceOf[StorageError.ConditionFailed])
      )
    }
  }

  test(s"$name: input rules are applied before any request") {
    withQueue { (q, url, _) =>
      assert(q.send(url, OutgoingMessage("")).isLeft)
      assert(q.send(url, OutgoingMessage("b", groupId = Some("g"))).isLeft)
      assert(q.receive(url, 11, 0, 0).isLeft)
      assert(q.receive(url, 1, 21, 0).isLeft)
      assert(q.changeVisibility(url, "h", 43201).isLeft)
    }
  }

  test(s"$name: an unknown queue is NotFound") {
    withQueue { (q, url, _) =>
      val other = url.replace("stub-embedding", "no-such-queue")
      assert(q.send(other, OutgoingMessage("b")).left.exists(_.isInstanceOf[StorageError.NotFound]))
    }
  }
}

/** A stateful SQS stub (AWS JSON 1.0): SendMessage, ReceiveMessage, DeleteMessage and
  * ChangeMessageVisibility with SQS standard-queue semantics and MD5 answers.
  */
final class SqsStub(queueUrl: String, clock: TestClock) {
  final case class Msg(
      id: String,
      body: String,
      attrs: Vector[(String, String, String)],
      var receives: Int,
      var visibleAt: Long,
      var handle: String
  )
  val messages = mutable.ArrayBuffer.empty[Msg]
  private var seq = 0
  private def next(p: String) = { seq += 1; s"$p-$seq" }

  private def missing = StubResponse.awsJsonError(
    400,
    "QueueDoesNotExist",
    extra = Map("x-amzn-query-error" -> "AWS.SimpleQueueService.NonExistentQueue;Sender")
  )

  def handle(r: StubRequest): StubResponse = {
    val b = r.json
    if (b.obj.get("QueueUrl").map(_.str).exists(_ != queueUrl)) missing
    else
      r.target.getOrElse("") match {
        case "AmazonSQS.SendMessage" =>
          val attrs = b.obj
            .get("MessageAttributes")
            .map(_.obj.toVector.map((k, v) => (k, v("DataType").str, v("StringValue").str)))
            .getOrElse(Vector.empty)
          val body = b("MessageBody").str
          val m = Msg(next("msg"), body, attrs, 0, clock(), "")
          messages += m
          val md5Attrs =
            if (attrs.isEmpty) ""
            else s""","MD5OfMessageAttributes":"${StubKit.sqsAttributesMd5(attrs)}""""
          StubResponse.json(
            200,
            s"""{"MessageId":"${m.id}","MD5OfMessageBody":"${StubKit.md5Hex(
                body.getBytes(StandardCharsets.UTF_8)
              )}"$md5Attrs}"""
          )
        case "AmazonSQS.ReceiveMessage" =>
          val max = b.obj.get("MaxNumberOfMessages").map(_.num.toInt).getOrElse(1)
          val vis = b.obj.get("VisibilityTimeout").map(_.num.toLong).getOrElse(30L)
          val now = clock()
          val got = messages.filter(_.visibleAt <= now).take(max).toVector
          got.foreach { m =>
            m.receives += 1; m.visibleAt = now + vis * 1000; m.handle = next("rh")
          }
          val js = got.map { m =>
            val attrs = m.attrs
              .map((k, t, v) =>
                s""""$k":{"DataType":"$t","StringValue":${ujson.write(ujson.Str(v))}}"""
              )
              .mkString(",")
            val md5Attrs =
              if (m.attrs.isEmpty) ""
              else
                s""","MD5OfMessageAttributes":"${StubKit.sqsAttributesMd5(
                    m.attrs
                  )}","MessageAttributes":{$attrs}"""
            s"""{"MessageId":"${m.id}","ReceiptHandle":"${m.handle}","MD5OfBody":"${StubKit.md5Hex(
                m.body.getBytes(StandardCharsets.UTF_8)
              )}","Body":${ujson.write(
                ujson.Str(m.body)
              )},"Attributes":{"ApproximateReceiveCount":"${m.receives}"}$md5Attrs}"""
          }
          StubResponse.json(200, s"""{"Messages":[${js.mkString(",")}]}""")
        case "AmazonSQS.DeleteMessage" =>
          val h = b("ReceiptHandle").str
          val i = messages.indexWhere(_.handle == h)
          if (i >= 0) messages.remove(i)
          StubResponse.json(200, "{}")
        case "AmazonSQS.ChangeMessageVisibility" =>
          val h = b("ReceiptHandle").str
          messages.find(_.handle == h) match {
            case Some(m) if m.visibleAt > clock() =>
              m.visibleAt = clock() + b("VisibilityTimeout").num.toLong * 1000;
              StubResponse.json(200, "{}")
            case _ =>
              StubResponse.awsJsonError(
                400,
                "MessageNotInflight",
                extra =
                  Map("x-amzn-query-error" -> "AWS.SimpleQueueService.MessageNotInflight;Sender")
              )
          }
        case other => StubResponse.awsJsonError(400, "InvalidAction")
      }
  }
}

class InMemoryMessageQueueContractSpec extends MessageQueueContract("in-memory") {
  def fresh(): (MessageQueue, String, TestClock, () => Unit) = {
    val clock = new TestClock
    val url = "http://127.0.0.1:1/000000000000/stub-embedding"
    (new InMemoryMessageQueue(Set(url), () => clock()), url, clock, () => ())
  }
}

class SqsMessageQueueContractSpec extends MessageQueueContract("SQS over the stub") {
  def fresh(): (MessageQueue, String, TestClock, () => Unit) = {
    val clock = new TestClock
    var url = ""
    lazy val stub = new SqsStub(url, clock)
    val server = new StubServer(r => stub.handle(r))
    url = StubKit.queueUrl(server.url)
    val clients =
      LiveClients.stubbed(StubKit.config(server.url), StubKit.Identity).toOption.get
    (clients.queue, url, clock, () => { clients.close(); server.close() })
  }
}
