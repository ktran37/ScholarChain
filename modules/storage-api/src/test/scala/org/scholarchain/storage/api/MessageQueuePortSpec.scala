package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.storage.api.memory.InMemoryMessageQueue

/** P13B-B4: the `MessageQueue` input rules and the in-memory queue's standard-queue semantics. */
class MessageQueuePortSpec extends FunSuite {

  private val url = "http://127.0.0.1:9324/000000000000/scholarchain-course-embedding"
  private val fifo = "http://127.0.0.1:9324/000000000000/jobs.fifo"

  private final class Clock { var now = 0L; def apply(): Long = now }

  test("send rules: body, size, attributes, FIFO-only fields") {
    def check(m: OutgoingMessage, u: String = url) = MessageQueue.checkSend(u, m)
    assertEquals(check(OutgoingMessage("{\"job\":1}")), None)
    assert(check(OutgoingMessage("")).isDefined)
    assert(check(OutgoingMessage("bad \u0000 char")).isDefined)
    assert(check(OutgoingMessage("lone \ud800 surrogate")).isDefined)
    assert(check(OutgoingMessage("x" * (MessageQueue.MaxBodyBytes + 1))).isDefined)
    assertEquals(check(OutgoingMessage("x" * MessageQueue.MaxBodyBytes)), None)
    val tooMany = (1 to 11).map(i => s"a$i" -> MessageAttribute.Text("v")).toMap
    assert(check(OutgoingMessage("b", tooMany)).isDefined)
    assert(check(OutgoingMessage("b", Map("AWS.trace" -> MessageAttribute.Text("v")))).isDefined)
    assert(check(OutgoingMessage("b", Map("a..b" -> MessageAttribute.Text("v")))).isDefined)
    assert(check(OutgoingMessage("b", Map("n" -> MessageAttribute.Number("1x")))).isDefined)
    assertEquals(check(OutgoingMessage("b", Map("n" -> MessageAttribute.Number("-1.5e3")))), None)
    assert(check(OutgoingMessage("b", groupId = Some("g"))).isDefined, "standard queue")
    assert(check(OutgoingMessage("b"), fifo).isDefined, "FIFO needs a group")
    assertEquals(check(OutgoingMessage("b", groupId = Some("g")), fifo), None)
  }

  test("receive rules: 1..10 messages, 0..20 s wait, 0..43200 s visibility") {
    assertEquals(MessageQueue.checkReceive(url, 10, 20, 43200), None)
    assert(MessageQueue.checkReceive(url, 0, 0, 0).isDefined)
    assert(MessageQueue.checkReceive(url, 11, 0, 0).isDefined)
    assert(MessageQueue.checkReceive(url, 1, 21, 0).isDefined)
    assert(MessageQueue.checkReceive(url, 1, 0, 43201).isDefined)
  }

  test("in-memory: send, receive hides, timeout returns it with a new handle, delete removes") {
    val clock = new Clock
    val q = new InMemoryMessageQueue(Set(url), () => clock())
    val id = q.send(url, OutgoingMessage("one", Map("kind" -> MessageAttribute.Text("embed"))))
    assert(id.isRight)
    val first = q.receive(url, 10, 0, 30).toOption.get
    assertEquals(first.map(_.body), Vector("one"))
    assertEquals(first.head.attributes, Map("kind" -> MessageAttribute.Text("embed")))
    assertEquals(first.head.receiveCount, 1)
    assertEquals(q.receive(url, 10, 0, 30), Right(Vector.empty), "invisible while in flight")
    clock.now = 30000L
    val second = q.receive(url, 10, 0, 30).toOption.get
    assertEquals(second.map(_.receiveCount), Vector(2))
    assertNotEquals(second.head.receiptHandle, first.head.receiptHandle)
    assertEquals(
      q.changeVisibility(url, first.head.receiptHandle, 60).left.map(_.getClass.getSimpleName),
      Left("ConditionFailed"),
      "a stale handle cannot extend the newer receipt"
    )
    assertEquals(q.changeVisibility(url, second.head.receiptHandle, 60), Right(()))
    assertEquals(q.delete(url, second.head.receiptHandle), Right(()))
    assertEquals(q.delete(url, second.head.receiptHandle), Right(()), "a repeated delete is fine")
    assertEquals(q.bodies(url), Vector.empty)
    assertEquals(q.delete(url, "never-issued").isLeft, true)
  }

  test("in-memory: an undeclared queue is NotFound; injected failures come back once") {
    val q = new InMemoryMessageQueue(Set(url))
    assertEquals(q.send("http://127.0.0.1/000000000000/other", OutgoingMessage("b")).isLeft, true)
    q.failNext("send", 1, StorageError.Transient("send", "ThrottlingException"))
    assertEquals(q.send(url, OutgoingMessage("b")).left.map(_.retryable), Left(true))
    assert(q.send(url, OutgoingMessage("b")).isRight)
  }
}
