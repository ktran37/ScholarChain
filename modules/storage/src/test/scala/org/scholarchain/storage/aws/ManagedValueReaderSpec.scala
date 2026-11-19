package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemorySecretReader

/** The behavioural `SecretReader` contract (P13B-B4), run against `InMemorySecretReader` and
  * against the Secrets Manager adapter over a stateful local stub, plus the hygiene rule (work
  * order change 5): a successful read and every failure print without the value. The values here
  * are synthetic test markers, not credentials.
  */
abstract class ReaderContract(name: String) extends FunSuite {

  val marker = "TEST-MARKER-b81e44-not-a-real-value"
  val id = "scholarchain/course/api-token"

  /** A reader holding `id -> marker` and denying `denied`; and the cleanup. */
  def fresh(): (SecretReader, () => Unit)

  private def withReader(body: SecretReader => Unit): Unit = {
    val (r, done) = fresh()
    try body(r)
    finally done()
  }

  private def printings(x: Any) = Vector(x.toString, s"$x", Vector(x).toString, Some(x).toString)

  test(s"$name: a stored value is read inside Redacted; only reveal gives the text") {
    withReader { r =>
      val got = r.read(id)
      assertEquals(got.map(_.reveal), Right(marker))
      printings(got).foreach(p => assert(!p.contains(marker), "the value was printed"))
    }
  }

  test(
    s"$name: a missing ID is NotFound; a denied ID is AccessDenied; both print without the value or ID"
  ) {
    withReader { r =>
      val missing = r.read("scholarchain/course/missing")
      val denied = r.read("denied")
      assertEquals(missing, Left(SecretError.NotFound))
      assert(
        denied.left.exists(_.isInstanceOf[SecretError.AccessDenied]),
        denied.left.map(_.message).toString
      )
      (printings(missing) ++ printings(denied)).foreach { p =>
        assert(!p.contains(marker), "the value was printed")
        assert(!p.contains("scholarchain/course"), "the ID was printed")
      }
    }
  }

  test(s"$name: an empty ID is refused") {
    withReader(r => assert(r.read("").isLeft))
  }
}

/** A stateful Secrets Manager stub (AWS JSON 1.1, `secretsmanager.GetSecretValue`). */
final class SmStub(values: Map[String, String], denied: Set[String]) {
  def handle(r: StubRequest): StubResponse = {
    val ct = "application/x-amz-json-1.1"
    if (!r.target.contains("secretsmanager.GetSecretValue"))
      StubResponse.awsJsonError(400, "InvalidAction", ct)
    else {
      val id = r.json("SecretId").str
      if (denied(id)) StubResponse.awsJsonError(400, "AccessDeniedException", ct)
      else
        values.get(id) match {
          case None    => StubResponse.awsJsonError(400, "ResourceNotFoundException", ct)
          case Some(v) =>
            StubResponse.json(
              200,
              s"""{"ARN":"arn:aws:secretsmanager:eu-west-1:000000000000:secret:$id-AbCdEf","Name":"$id","SecretString":${ujson
                  .write(
                    ujson.Str(v)
                  )},"VersionId":"v-1","VersionStages":["AWSCURRENT"],"CreatedDate":1.7E9}""",
              ct
            )
        }
    }
  }
}

class InMemoryReaderContractSpec extends ReaderContract("in-memory") {
  def fresh(): (SecretReader, () => Unit) =
    (new InMemorySecretReader(Map(id -> marker), Set("denied")), () => ())
}

class SmReaderContractSpec extends ReaderContract("Secrets Manager over the stub") {
  def fresh(): (SecretReader, () => Unit) = {
    val stub = new SmStub(Map(id -> marker), Set("denied"))
    val server = new StubServer(stub.handle)
    val clients =
      LiveClients.stubbed(StubKit.config(server.url), StubKit.Identity).toOption.get
    (clients.secrets, () => { clients.close(); server.close() })
  }
}

/** P13B-B4: the request the Secrets Manager adapter sends and its error mapping. */
class SmReaderRequestSpec extends FunSuite {

  private val marker = "TEST-MARKER-0c5d21-not-a-real-value"
  private val ct = "application/x-amz-json-1.1"

  private def withStub(
      handler: StubRequest => StubResponse
  )(test: (StubServer, SecretReader) => Unit): Unit = {
    val server = new StubServer(handler)
    try StubKit.withClients(server)(c => test(server, c.secrets))
    finally server.close()
  }

  test(
    "GetSecretValue: target, SecretId only (AWSCURRENT, no stage or version), SigV4 secretsmanager"
  ) {
    withStub(_ => StubResponse.json(200, s"""{"Name":"n","SecretString":"$marker"}""", ct)) {
      (server, r) =>
        assertEquals(
          r.read("arn:aws:secretsmanager:eu-west-1:000000000000:secret:n-AbCdEf").map(_.reveal),
          Right(marker)
        )
        val q = server.requests.head
        assertEquals(q.target, Some("secretsmanager.GetSecretValue"))
        assertEquals(q.signedService, Some("secretsmanager"))
        assertEquals(q.json.obj.keySet.toSet, Set("SecretId"))
    }
  }

  test("a binary-only value is Failed(BinarySecret), never decoded") {
    withStub(_ => StubResponse.json(200, """{"Name":"n","SecretBinary":"AAEC"}""", ct)) { (_, r) =>
      assertEquals(r.read("n"), Left(SecretError.Failed("BinarySecret", false)))
    }
  }

  test(
    "error mapping: NotFound, AccessDenied, DecryptionFailure, Throttled, 5xx retryable, 400 permanent"
  ) {
    Vector(
      StubResponse.awsJsonError(400, "ResourceNotFoundException", ct) -> SecretError.NotFound,
      StubResponse.awsJsonError(400, "AccessDeniedException", ct) -> SecretError.AccessDenied(
        "AccessDeniedException"
      ),
      StubResponse.awsJsonError(400, "DecryptionFailure", ct) -> SecretError.AccessDenied(
        "DecryptionFailure"
      ),
      StubResponse.awsJsonError(400, "ThrottlingException", ct) -> SecretError.Throttled(
        "ThrottlingException"
      ),
      StubResponse.awsJsonError(429, "TooManyRequestsException", ct) -> SecretError.Throttled(
        "TooManyRequestsException"
      ),
      StubResponse.awsJsonError(500, "InternalServiceError", ct) -> SecretError.Failed(
        "InternalServiceError",
        true
      ),
      StubResponse.awsJsonError(400, "InvalidParameterException", ct) -> SecretError.Failed(
        "InvalidParameterException",
        false
      ),
      StubResponse.awsJsonError(400, "InvalidRequestException", ct) -> SecretError.Failed(
        "InvalidRequestException",
        false
      )
    ).foreach { (resp, expected) =>
      withStub(_ => resp) { (_, r) =>
        val got = r.read("n")
        assertEquals(got, Left(expected), new String(resp.body))
        assertEquals(got.left.map(_.retryable), Left(expected.retryable))
      }
    }
  }

  test("a successful read and a failed read both print without the value") {
    var fail = false
    withStub(_ =>
      if (fail) StubResponse.awsJsonError(500, "InternalServiceError", ct)
      else StubResponse.json(200, s"""{"Name":"n","SecretString":"$marker"}""", ct)
    ) { (_, r) =>
      val ok = r.read("n")
      fail = true
      val bad = r.read("n")
      Vector(ok.toString, bad.toString, s"$ok $bad", ok.map(_.toString).toString).foreach(p =>
        assert(!p.contains(marker), "the value was printed")
      )
      assertEquals(ok.map(_.toString), Right(Redacted.Shown))
    }
  }
}
