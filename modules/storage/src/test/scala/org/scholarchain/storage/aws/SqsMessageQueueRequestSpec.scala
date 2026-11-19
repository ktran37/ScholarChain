package org.scholarchain.storage.aws

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.storage.api.*

/** P13B-B4: the requests `SqsMessageQueue` sends (AWS JSON 1.0, `X-Amz-Target: AmazonSQS.*`, SigV4
  * `sqs`), the parsing of recorded-shape answers, and the error mapping.
  */
class SqsMessageQueueRequestSpec extends FunSuite {

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, MessageQueue, String) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c.queue, c.queueUrls("embeddingQueueUrl")))
    finally server.close()
  }

  private def md5(s: String) = StubKit.md5Hex(s.getBytes(StandardCharsets.UTF_8))

  test("SendMessage: target, queue URL, body and typed attributes; the message ID is returned") {
    val attrs = Vector(("kind", "String", "embed"))
    withStub(_ =>
      StubResponse.json(
        200,
        s"""{"MessageId":"m-1","MD5OfMessageBody":"${md5(
            "job"
          )}","MD5OfMessageAttributes":"${StubKit.sqsAttributesMd5(attrs)}"}"""
      )
    ) { (server, q, url) =>
      assertEquals(
        q.send(url, OutgoingMessage("job", Map("kind" -> MessageAttribute.Text("embed")))),
        Right("m-1")
      )
      val r = server.requests.head
      assertEquals(r.target, Some("AmazonSQS.SendMessage"))
      assertEquals(r.signedService, Some("sqs"))
      val b = r.json
      assertEquals((b("QueueUrl").str, b("MessageBody").str), (url, "job"))
      assertEquals(b("MessageAttributes")("kind")("DataType").str, "String")
      assert(!b.obj.contains("MessageGroupId") && !b.obj.contains("MessageDeduplicationId"))
    }
  }

  test("SendMessage: an answer whose body MD5 does not match is refused (the SDK check stays on)") {
    withStub(_ =>
      StubResponse.json(200, s"""{"MessageId":"m-1","MD5OfMessageBody":"${md5("other")}"}""")
    ) { (_, q, url) =>
      assert(q.send(url, OutgoingMessage("job")).isLeft)
    }
  }

  test("ReceiveMessage: count, wait, visibility, all attributes and the receive count requested") {
    withStub(_ =>
      StubResponse.json(
        200,
        s"""{"Messages":[{"MessageId":"m-1","ReceiptHandle":"rh-1","MD5OfBody":"${md5(
            "job"
          )}","Body":"job","Attributes":{"ApproximateReceiveCount":"3"}}]}"""
      )
    ) { (server, q, url) =>
      assertEquals(
        q.receive(url, 5, 20, 120),
        Right(Vector(ReceivedMessage("m-1", "rh-1", "job", Map.empty, 3)))
      )
      val b = server.requests.head.json
      assertEquals(server.requests.head.target, Some("AmazonSQS.ReceiveMessage"))
      assertEquals(
        (b("MaxNumberOfMessages").num, b("WaitTimeSeconds").num, b("VisibilityTimeout").num),
        (5.0, 20.0, 120.0)
      )
      assertEquals(b("MessageAttributeNames").arr.map(_.str).toVector, Vector("All"))
      assertEquals(
        b("MessageSystemAttributeNames").arr.map(_.str).toVector,
        Vector("ApproximateReceiveCount")
      )
    }
  }

  test("DeleteMessage and ChangeMessageVisibility: target, queue URL and receipt handle") {
    withStub(_ => StubResponse.json(200, "{}")) { (server, q, url) =>
      assertEquals(q.delete(url, "rh-1"), Right(()))
      assertEquals(q.changeVisibility(url, "rh-1", 60), Right(()))
      val Vector(d, v) = server.requests
      assertEquals(
        (d.target, d.json("ReceiptHandle").str),
        (Some("AmazonSQS.DeleteMessage"), "rh-1")
      )
      assertEquals(
        (v.target, v.json("VisibilityTimeout").num),
        (Some("AmazonSQS.ChangeMessageVisibility"), 60.0)
      )
    }
  }

  test(
    "error mapping: missing queue NotFound, bad handle Invalid, OverLimit LimitExceeded, throttling and 5xx Transient"
  ) {
    def q(code: String, query: String, status: Int = 400) =
      StubResponse.awsJsonError(status, code, extra = Map("x-amzn-query-error" -> s"$query;Sender"))
    Vector(
      q("QueueDoesNotExist", "AWS.SimpleQueueService.NonExistentQueue") -> "NotFound",
      q("ReceiptHandleIsInvalid", "ReceiptHandleIsInvalid") -> "Invalid",
      q("OverLimit", "OverLimit") -> "LimitExceeded",
      q("InvalidParameterValue", "InvalidParameterValue") -> "Invalid",
      q("RequestThrottled", "RequestThrottled") -> "Transient",
      StubResponse.awsJsonError(429, "ThrottlingException") -> "Transient",
      StubResponse.awsJsonError(500, "InternalError") -> "Transient",
      StubResponse.awsJsonError(503, "ServiceUnavailable") -> "Transient"
    ).foreach { (resp, expected) =>
      withStub(_ => resp) { (_, mq, url) =>
        val e = mq.delete(url, "rh-1").swap.toOption.get
        assertEquals(
          e.getClass.getSimpleName,
          expected,
          new String(resp.body, StandardCharsets.UTF_8)
        )
        assertEquals(e.retryable, expected == "Transient")
      }
    }
  }
}
