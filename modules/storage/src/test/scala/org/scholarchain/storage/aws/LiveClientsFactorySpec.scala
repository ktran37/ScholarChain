package org.scholarchain.storage.aws

import munit.FunSuite

import org.scholarchain.core.config.AwsEndpointsConfig
import org.scholarchain.storage.api.StorageError

import StubKit.*

/** P13B-B4: the factory's endpoint and access rules, and the guard that no test can build a client
  * that reaches AWS. Nothing here sends a request anywhere but 127.0.0.1.
  */
class LiveClientsFactorySpec extends FunSuite {

  private val local = "http://127.0.0.1:1"
  private def all(u: Option[String]) = AwsEndpointsConfig(u, u, u, u, u, u, None)

  private def refused(r: Either[StorageError, LiveClients]): String = r match {
    case Left(e)  => e.message
    case Right(c) => c.close(); fail("built clients that should have been refused")
  }

  test("guard: a stubbed client without endpoint overrides is refused (no test can reach AWS)") {
    val m = refused(LiveClients.stubbed(config(local, Some(AwsEndpointsConfig())), Identity))
    LiveClients.StorageEndpointFields.foreach(f =>
      assert(m.contains(s"awsEndpoints.$f must be set"), m)
    )
  }

  test("guard: each missing storage override alone is refused") {
    LiveClients.StorageEndpointFields.foreach { missing =>
      val e = all(Some(local))
      val partial = missing match {
        case "s3"             => e.copy(s3 = None)
        case "dynamoDb"       => e.copy(dynamoDb = None)
        case "s3Vectors"      => e.copy(s3Vectors = None)
        case "neptuneData"    => e.copy(neptuneData = None)
        case "sqs"            => e.copy(sqs = None)
        case "secretsManager" => e.copy(secretsManager = None)
      }
      val m = refused(LiveClients.stubbed(config(local, Some(partial)), Identity))
      assert(m.contains(s"awsEndpoints.$missing must be set"), m)
    }
  }

  test("guard: the deployed factory is refused while a test framework is on the classpath") {
    assert(LiveClients.testFrameworkPresent)
    val m = refused(LiveClients.deployed(config(local)))
    assert(m.contains("refused while a test framework is on the classpath"), m)
    // Even with no override at all (regional endpoints, default credentials chain).
    assert(
      refused(LiveClients.deployed(config(local, Some(AwsEndpointsConfig()))))
        .contains("test framework")
    )
  }

  test("an override that is not https://, http://127.0.0.1 or http://localhost is refused") {
    Vector(
      "http://example.com",
      "http://10.0.0.1:8080",
      "ftp://127.0.0.1",
      "https://user@host.example",
      "https://host.example/",
      "http://127.0.0.1:1?x=1"
    ).foreach { bad =>
      val m = refused(LiveClients.stubbed(config(local, Some(all(Some(bad)))), Identity))
      assert(m.contains("is not an https:// URL"), s"$bad: $m")
      assert(
        refused(LiveClients.build(config(local, Some(all(Some(bad)))), AwsAccess.Deployed))
          .contains("is not an https:// URL")
      )
    }
  }

  test("a stubbed client refuses a remote https:// override: stub mode is local only") {
    val m = refused(
      LiveClients.stubbed(
        config(local, Some(all(Some("https://s3.eu-west-1.amazonaws.com")))),
        Identity
      )
    )
    assert(m.contains("must be http://127.0.0.1 or http://localhost"), m)
  }

  test("http://localhost and http://127.0.0.1 overrides build; close is idempotent") {
    Vector("http://localhost:1", "http://127.0.0.1:1", "http://127.0.0.1").foreach { u =>
      val c = LiveClients
        .stubbed(config(u, Some(all(Some(u)))), Identity)
        .fold(e => fail(e.message), identity)
      assert(!c.isClosed)
      c.close(); c.close()
      assert(c.isClosed)
    }
  }

  test(
    "P13B-R4-03: no AWS SDK type in the public API of the factory, the access modes or the stub " +
      "identity"
  ) {
    val names = Vector(
      "org.scholarchain.storage.aws.LiveClients",
      "org.scholarchain.storage.aws.LiveClients$",
      "org.scholarchain.storage.aws.AwsAccess",
      "org.scholarchain.storage.aws.AwsAccess$",
      "org.scholarchain.storage.aws.AwsAccess$Stub",
      "org.scholarchain.storage.aws.AwsAccess$Stub$",
      "org.scholarchain.storage.aws.StubIdentity",
      "org.scholarchain.storage.aws.StubIdentity$"
    )
    val loader = getClass.getClassLoader
    val classes = names.flatMap(n =>
      try Some(Class.forName(n, false, loader))
      catch { case _: ClassNotFoundException => None }
    )
    // Before P13B-R4-03 StubIdentity did not exist and the six others were checked.
    assertEquals(classes.size, names.size, classes.map(_.getName).toString)
    val sdk = "software.amazon.awssdk"
    val leaks = classes.flatMap { c =>
      val methods = c.getMethods.toVector
        .filter(m => java.lang.reflect.Modifier.isPublic(m.getModifiers))
        .flatMap(m =>
          (m.getGenericReturnType +: m.getGenericParameterTypes.toVector)
            .map(t => s"${c.getName}.${m.getName}: ${t.getTypeName}")
        )
      val ctors = c.getConstructors.toVector.flatMap(k =>
        k.getGenericParameterTypes.toVector.map(t => s"${c.getName}.<init>: ${t.getTypeName}")
      )
      val fields = c.getFields.toVector.map(fl =>
        s"${c.getName}.${fl.getName}: ${fl.getGenericType.getTypeName}"
      )
      (methods ++ ctors ++ fields).filter(_.contains(sdk))
    }
    assertEquals(leaks, Vector.empty[String])
  }

  test(
    "P13B-R4-03: a stub identity is synthetic only: a real-shaped or malformed key ID is refused"
  ) {
    assertEquals(StubIdentity.of("AKIDSTUBFAKE00000000"), Right(StubIdentity.Default))
    assert(StubIdentity.of("AKIDSTUBTEST00000001").isRight)
    Vector(
      "AKIA" + "X" * 16, // the shape of a long-term access key ID
      "ASIA" + "X" * 16, // the shape of a temporary one
      "AKIDSTUBfake00000000",
      "AKIDSTUBFAKE0000000",
      "AKIDSTUBFAKE000000000",
      "",
      null
    ).foreach { k =>
      val r = StubIdentity.of(k)
      assert(r.left.exists(_.isInstanceOf[StorageError.Invalid]), String.valueOf(k))
      assert(r.left.forall(e => k == null || k.isEmpty || !e.message.contains(k)), "no echo")
    }
    assertEquals(StubIdentity.Default.toString, "StubIdentity(AKIDSTUBFAKE00000000)")
  }

  test("P13B-R4-03: the stubbed clients sign with the given stub identity's key ID, and only it") {
    val other = StubIdentity.of("AKIDSTUBOTHER0000001").fold(e => fail(e.message), identity)
    val server = new StubServer(_ => StubResponse.empty(500))
    try {
      val c = LiveClients.stubbed(config(server.url), other).fold(e => fail(e.message), identity)
      try {
        c.keyValues.get(
          "t-run-ledger",
          org.scholarchain.storage.api.ItemKey(
            "runId" -> org.scholarchain.storage.api.AttributeValue.S("r"),
            Some("step" -> org.scholarchain.storage.api.AttributeValue.S("s"))
          )
        )
        c.secrets.read("s")
      } finally c.close()
      val auth = server.requests.flatMap(_.header("authorization"))
      assertEquals(auth.size, 2)
      assert(auth.forall(_.contains("Credential=AKIDSTUBOTHER0000001/")), auth.toString)
      // The default (no identity argument) is the fixed synthetic one.
      server.clear()
      val d = LiveClients.stubbed(config(server.url)).fold(e => fail(e.message), identity)
      try d.objects.head(org.scholarchain.storage.api.ObjectKey.of("t-raw", "a").toOption.get)
      finally d.close()
      assert(
        server.requests
          .flatMap(_.header("authorization"))
          .forall(
            _.contains("Credential=AKIDSTUBFAKE00000000/")
          ) && server.requests.nonEmpty
      )
    } finally server.close()
  }

  test(
    "table schemas come from the configured physical names, query runtime tables and the evidence lookup included"
  ) {
    val s = LiveClients.tableSchemas(config(local))
    assertEquals(s.size, 19)
    assertEquals(s("t-run-ledger").id, "RunLedger")
    assertEquals(s("t-query-job").id, "QueryJob")
    assertEquals(s("t-idempotency-key").id, "IdempotencyKey")
    assertEquals(s("t-evidence-lookup").id, "EvidenceLookup")
    assertEquals(s("t-work-topic-links").id, "work-topic-links")
    // P15-WO-04a item 6: without dynamoDb.evidenceLookup the other eighteen are unchanged
    val without =
      config(local).copy(dynamoDb = config(local).dynamoDb.map(_.copy(evidenceLookup = None)))
    val s2 = LiveClients.tableSchemas(without)
    assertEquals(s2.size, 18)
    assertEquals(s2, s - "t-evidence-lookup")
  }

  test("the configured queue URLs are handed out with the clients") {
    val withServer = new StubServer(_ => StubResponse.empty(500))
    try
      withClients(withServer) { c =>
        assertEquals(c.queueUrls("embeddingQueueUrl"), queueUrl(withServer.url))
        assertEquals(c.queueUrls("embeddingDlqUrl"), dlqUrl(withServer.url))
      }
    finally withServer.close()
  }

  test(
    "every client signs with the fake identity, in the configured region, through the stub only"
  ) {
    val server = new StubServer(_ => StubResponse.empty(500))
    try
      withClients(server) { c =>
        c.objects.head(org.scholarchain.storage.api.ObjectKey.of("t-raw", "a").toOption.get)
        c.keyValues.get(
          "t-run-ledger",
          org.scholarchain.storage.api.ItemKey(
            "runId" -> org.scholarchain.storage.api.AttributeValue.S("r"),
            Some("step" -> org.scholarchain.storage.api.AttributeValue.S("s"))
          )
        )
        c.vectors.describe("t-r")
        c.bulkLoader.listLoads(1)
        c.queue.delete(queueUrl(server.url), "rh")
        c.secrets.read("s")
        val reqs = server.requests
        assertEquals(
          reqs.flatMap(_.signedService).toSet,
          Set("s3", "dynamodb", "s3vectors", "neptune-db", "sqs", "secretsmanager")
        )
        assertEquals(reqs.flatMap(_.signedRegion).toSet, Set(Region))
        assert(
          reqs.forall(
            _.header("authorization").exists(_.contains("Credential=AKIDSTUBFAKE00000000/"))
          )
        )
        // The SDK's own retries are off: one request per call, even on a 500.
        assertEquals(reqs.size, 6, reqs.map(r => r.method + " " + r.rawPath).mkString(", "))
        // The one HTTP client is the URL-connection client (named in the SDK user agent).
        assert(
          reqs.forall(_.header("user-agent").exists(_.contains("UrlConnection"))),
          reqs.flatMap(_.header("user-agent")).distinct.toString
        )
      }
    finally server.close()
  }
}
