package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.storage.api.{SecretError, StorageError}

import StubKit.*

/** P16-WO-01e: the reader-only factory (`LiveClients.secretReader(region)`), which builds one
  * Secrets Manager client and nothing else, for the held-out entity-resolution run that has no
  * deployed stack. Doubles only: the deployed factory is only ever refused here (a test framework
  * is on the class path), and the stubbed twin talks to a 127.0.0.1 stub. No test reaches AWS.
  */
class SecretReaderFactorySpec extends FunSuite {

  private val ct = "application/x-amz-json-1.1"
  private val marker = "synthetic-value-not-a-secret-7f3a"

  private def refused(r: Either[StorageError, LiveSecretReader]): String = r match {
    case Left(e)  => e.message
    case Right(c) => c.close(); fail("built a reader that should have been refused")
  }

  private val badRegions: Vector[String] = Vector(
    null,
    "",
    " ",
    "\t",
    " us-east-1",
    "us-east-1 ",
    "US-EAST-1",
    "us_east_1",
    "useast1",
    "us-east-1a",
    "us-east-",
    "us-east-1/x",
    "http://127.0.0.1:1",
    "us-east-1\nus-west-2"
  )

  test("deployed: a blank or malformed Region is refused, before anything is built") {
    badRegions.foreach { r =>
      val m = refused(LiveClients.secretReader(r))
      assert(m.contains("region must be an AWS region name"), s"${String.valueOf(r)}: $m")
      assert(!m.contains("test framework"), "the Region is checked first")
    }
  }

  test("deployed: a valid Region is refused while a test framework is on the class path") {
    assert(LiveClients.testFrameworkPresent)
    Vector("us-east-1", Region, "ap-southeast-2", "us-gov-west-1").foreach { r =>
      val m = refused(LiveClients.secretReader(r))
      assert(m.contains("refused while a test framework is on the class path"), s"$r: $m")
    }
  }

  test("stubbed: a blank or malformed Region is refused, with a valid local endpoint") {
    val server = new StubServer(_ => StubResponse.empty(500))
    try {
      badRegions.foreach { r =>
        val m = refused(LiveClients.stubbedSecretReader(r, server.url, Identity))
        assert(m.contains("region must be an AWS region name"), s"${String.valueOf(r)}: $m")
      }
      assertEquals(server.requests, Vector.empty[StubRequest])
    } finally server.close()
  }

  test("stubbed: a missing, blank or non-local endpoint is refused (stub mode is local only)") {
    Vector(
      null,
      "",
      "https://secrets.example.com",
      "http://example.com",
      "http://10.0.0.1:8080",
      "ftp://127.0.0.1",
      "http://127.0.0.1.example.com",
      "http://localhost.example.com:1"
    ).foreach { u =>
      val m = refused(LiveClients.stubbedSecretReader(Region, u, Identity))
      assert(m.contains("must be http://127.0.0.1 or http://localhost"), s"$u: $m")
    }
  }

  test("built: no request is sent when built or when closed, and close is idempotent") {
    val server = new StubServer(_ => StubResponse.empty(500))
    try {
      val r = LiveClients
        .stubbedSecretReader(Region, server.url, Identity)
        .fold(e => fail(e.message), identity)
      assertEquals(server.requests, Vector.empty[StubRequest], "no call when built")
      assert(!r.isClosed)
      r.close()
      r.close()
      assert(r.isClosed)
      assertEquals(server.requests, Vector.empty[StubRequest], "no call when closed")
    } finally server.close()
  }

  test("built: exactly one SDK client, of Secrets Manager, and no other client type") {
    Vector("http://127.0.0.1:1", "http://localhost:1", "http://127.0.0.1").foreach { u =>
      val r = LiveClients
        .stubbedSecretReader(Region, u, Identity)
        .fold(e => fail(e.message), identity)
      try {
        assertEquals(r.clientServices, Vector("secretsmanager"))
        assertEquals(r.toString, "LiveSecretReader(secretsmanager)")
      } finally r.close()
    }
  }

  test("a read is one GetSecretValue, SigV4 secretsmanager in the Region, retries off") {
    val server = new StubServer(_ => StubResponse.awsJsonError(500, "InternalServiceError", ct))
    try {
      val r = LiveClients
        .stubbedSecretReader(Region, server.url, Identity)
        .fold(e => fail(e.message), identity)
      try assert(r.read("held-out-key").left.exists(_.retryable))
      finally r.close()
      val reqs = server.requests
      // The SDK's own retries are off: one request, even on a 500.
      assertEquals(reqs.size, 1, reqs.map(q => q.method + " " + q.rawPath).mkString(", "))
      assertEquals(reqs.flatMap(_.target), Vector("secretsmanager.GetSecretValue"))
      assertEquals(reqs.flatMap(_.signedService), Vector("secretsmanager"))
      assertEquals(reqs.flatMap(_.signedRegion), Vector(Region))
      assert(
        reqs.forall(
          _.header("authorization").exists(_.contains("Credential=AKIDSTUBFAKE00000000/"))
        )
      )
      assert(
        reqs.forall(_.header("user-agent").exists(_.contains("UrlConnection"))),
        reqs.flatMap(_.header("user-agent")).toString
      )
    } finally server.close()
  }

  test("a read returns the value inside Redacted only; the reader prints without it") {
    val server =
      new StubServer(_ => StubResponse.json(200, s"""{"Name":"n","SecretString":"$marker"}""", ct))
    try {
      val r = LiveClients
        .stubbedSecretReader(Region, server.url, Identity)
        .fold(e => fail(e.message), identity)
      try {
        val v = r.read("held-out-key")
        assertEquals(v.map(_.reveal), Right(marker))
        assert(!v.toString.contains(marker), v.toString)
        assert(!r.toString.contains(marker))
      } finally r.close()
    } finally server.close()
  }

  test("a read after close is refused without a request (never throws)") {
    val server = new StubServer(_ => StubResponse.empty(500))
    try {
      val r = LiveClients
        .stubbedSecretReader(Region, server.url, Identity)
        .fold(e => fail(e.message), identity)
      r.close()
      assertEquals(r.read("held-out-key"), Left(SecretError.Failed("ReaderClosed", false)))
      assertEquals(server.requests, Vector.empty[StubRequest])
    } finally server.close()
  }

  test("no AWS SDK type in the public API of the reader-only factory's result") {
    val c =
      Class.forName("org.scholarchain.storage.aws.LiveSecretReader", false, getClass.getClassLoader)
    val sdk = "software.amazon.awssdk"
    val methods = c.getMethods.toVector.flatMap(m =>
      (m.getGenericReturnType +: m.getGenericParameterTypes.toVector)
        .map(t => s"${m.getName}: ${t.getTypeName}")
    )
    val ctors = c.getConstructors.toVector.flatMap(k =>
      k.getGenericParameterTypes.toVector.map(t => s"<init>: ${t.getTypeName}")
    )
    assertEquals((methods ++ ctors).filter(_.contains(sdk)), Vector.empty[String])
    // The deployed factory takes the Region only: no configuration, endpoint or credential.
    val deployed = LiveClients.getClass.getMethods.toVector.filter(_.getName == "secretReader")
    assertEquals(deployed.map(_.getParameterTypes.toVector), Vector(Vector(classOf[String])))
  }
}
