package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ScholarPickler, TestSupport, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** P10-WO-01: `secrets.apiTokenSecretId`, the Secrets Manager reference (a name or an ARN, never
  * the token) of the REST API bearer token. It is optional with the typed default `None`, like the
  * other two references, and gets exactly their validation. Every reference value in this spec is a
  * fictional placeholder name; no token value appears anywhere.
  */
class ApiTokenReferenceSpec extends FunSuite with TestSupport {

  private val Path = "secrets.apiTokenSecretId"

  private def resolve(
      tree: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(Vector(ConfigLayer("test", tree)), env)

  private def withRef(value: ujson.Value): ujson.Value = withValue(Path, Some(value))

  private def accepted(ref: String): Unit =
    assertEquals(
      resolve(withRef(ujson.Str(ref))).map(_.secrets.apiTokenSecretId),
      Right(Some(ref)),
      ref
    )

  private def rejected(value: ujson.Value): Vector[Violation] = {
    val vs = resolve(withRef(value)).left.getOrElse(fail(s"expected violations for $value"))
    assert(
      vs.exists(v => v.code == INVALID_VALUE && v.path.contains(Path)),
      s"expected INVALID_VALUE at '$Path', got: ${vs.mkString("; ")}"
    )
    vs
  }

  // ---- schema --------------------------------------------------------------------------------

  test("the schema lists secrets.apiTokenSecretId as an optional text field with an env name") {
    val spec = ConfigSchema.spec(Vector("secrets", "apiTokenSecretId")).getOrElse(fail("no spec"))
    assertEquals(spec.kind, FieldKind.Text)
    assert(!spec.required)
    assert(spec.envOverridable)
    assertEquals(spec.requiredWithSection, None)
    assertEquals(spec.envName, "SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID")
  }

  test("the field is the third SecretsConfig field and defaults to None") {
    assertEquals(
      SecretsConfig().productElementNames.toVector,
      // P13B-B3 appended two references after it.
      Vector(
        "modelEndpointSecretId",
        "openSearchSecretId",
        "apiTokenSecretId",
        "anthropicApiKeySecretId",
        "voyageApiKeySecretId"
      )
    )
    assertEquals(SecretsConfig().apiTokenSecretId, None)
    // Existing two-argument callers keep compiling and get None.
    assertEquals(SecretsConfig(Some("a"), None).apiTokenSecretId, None)
  }

  // ---- accepted ------------------------------------------------------------------------------

  test("valid Secrets Manager names are accepted") {
    Seq(
      "scholarchain/dev/api-token",
      "scholarchain/prod/rest-api/bearer",
      "a",
      "Name_with+=.@-chars",
      "n" * 512
    ).foreach(accepted)
  }

  test("valid Secrets Manager ARNs are accepted, in other partitions too") {
    Seq(
      "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/api-token-AbCdEf",
      "arn:aws-us-gov:secretsmanager:us-gov-west-1:123456789012:secret:api-token-AbCdEf",
      "arn:aws-cn:secretsmanager:cn-north-1:123456789012:secret:api-token-AbCdEf"
    ).foreach(accepted)
  }

  // ---- rejected ------------------------------------------------------------------------------

  test("an empty reference is rejected (set means non-empty)") {
    rejected(ujson.Str(""))
  }

  test("malformed references are rejected") {
    Seq(
      "has space",
      " scholarchain/dev/api-token",
      "scholarchain/dev/api-token ",
      "n" * 513,
      "line\nbreak",
      "tab\tinside",
      "é-token",
      "arn:aws:s3:::not-a-secrets-manager-arn",
      "arn:aws:secretsmanager:us-east-1:12345:secret:api-token",
      "arn:aws:secretsmanager:us-east-1:123456789012:secret:",
      "arn:aws:ssm:us-east-1:123456789012:parameter/api-token",
      "arn:aws:secretsmanager:US-EAST-1:123456789012:secret:api-token"
    ).foreach(s => rejected(ujson.Str(s)))
  }

  test("a reference that is not a string is rejected") {
    rejected(ujson.Num(42))
    rejected(ujson.Bool(true))
    rejected(ujson.Arr(ujson.Str("scholarchain/dev/api-token")))
  }

  test("value-looking inputs are rejected: header forms, key-value pairs, JSON, PEM, URLs") {
    Seq(
      "Bearer fake-placeholder-0000",
      "Authorization: Bearer fake-placeholder-0000",
      "bearer:fake-placeholder-0000",
      "user:fake-placeholder",
      """{"token":"fake-placeholder-0000"}""",
      "-----BEGIN PRIVATE KEY-----",
      "token=fake&scope=all",
      "fake%3Dplaceholder",
      "https://example.invalid/token",
      "fake,placeholder",
      "fake;placeholder",
      "\"quoted-placeholder\""
    ).foreach(s => rejected(ujson.Str(s)))
  }

  test("documented limit: text in the name character set is accepted, even if it is a value") {
    // A name and a pasted token can share this character set; the shape check cannot tell them
    // apart (see the SecretsConfig scaladoc). Pinned so that tightening it is a deliberate change.
    accepted("FAKEPLACEHOLDER0000" * 3)
  }

  test("a rejected reference is never echoed in a violation") {
    val sentinel = "SENTINEL-APITOKEN-QQ"
    val vs = rejected(ujson.Str(s"Bearer $sentinel"))
    vs.foreach(v => assert(!v.toString.contains(sentinel), v.toString))
    val fromEnv =
      resolve(sampleTree, Map("SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID" -> s"$sentinel x")).left
        .getOrElse(fail("expected violations"))
    assertEquals(fromEnv.map(v => (v.code, v.path)), Vector((INVALID_VALUE, Path)))
    fromEnv.foreach(v => assert(!v.toString.contains(sentinel), v.toString))
  }

  test("a token-like key next to the reference is an unknown key, not a value slot") {
    Seq("apiToken", "apiTokenValue", "bearerToken").foreach { key =>
      val vs = resolve(withValue(s"secrets.$key", Some(ujson.Str("fake-placeholder-0000")))).left
        .getOrElse(fail(s"expected violations for $key"))
      assert(
        vs.exists(v => v.code == UNKNOWN_CONFIG_KEY && v.path == s"test:secrets.$key"),
        vs.mkString("; ")
      )
    }
  }

  // ---- optional with a typed default ---------------------------------------------------------

  test("an existing config-v1 document without the key still loads, with None") {
    val c = okAll(resolve(sampleTree))
    assertEquals(c, sample)
    assertEquals(c.secrets.apiTokenSecretId, None)
    assertEquals(ScholarPickler.read[ScholarChainConfig](sampleJson).secrets.apiTokenSecretId, None)
    val noSection = okAll(resolve(withValue("secrets", None)))
    assertEquals(noSection.secrets, SecretsConfig())
  }

  test("no MISSING_FIELD is reported for the reference when nothing sets it") {
    val vs = ConfigResolver.resolve(Vector.empty, Map.empty).left.getOrElse(fail("expected"))
    assert(!vs.exists(_.path == Path), vs.mkString("; "))
  }

  test("null unsets the reference, and a later document can unset an earlier one") {
    assertEquals(resolve(withRef(ujson.Null)).map(_.secrets.apiTokenSecretId), Right(None))
    val later = ujson.read("""{"secrets": {"apiTokenSecretId": null}}""")
    val c = okAll(
      ConfigResolver.resolve(
        Vector(ConfigLayer("base", fullSampleTree), ConfigLayer("dev", later)),
        Map.empty
      )
    )
    assertEquals(c.secrets.apiTokenSecretId, None)
    assertEquals(c.secrets.modelEndpointSecretId, fullSample.secrets.modelEndpointSecretId)
  }

  test("the environment variable sets the reference; an empty variable counts as unset") {
    val ref = "scholarchain/staging/api-token"
    val env = Map("SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID" -> ref)
    assertEquals(resolve(sampleTree, env).map(_.secrets.apiTokenSecretId), Right(Some(ref)))
    assertEquals(
      resolve(fullSampleTree, env).map(_.secrets.apiTokenSecretId),
      Right(Some(ref)),
      "the environment wins over the document"
    )
    val empty = Map("SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID" -> "")
    assertEquals(resolve(sampleTree, empty).map(_.secrets.apiTokenSecretId), Right(None))
  }

  // ---- serialization -------------------------------------------------------------------------

  test("round trip: SecretsConfig and the whole configuration, through the codec and resolver") {
    def roundTrip[T: ScholarPickler.ReadWriter](t: T): Unit =
      assertEquals(ScholarPickler.read[T](ScholarPickler.write(t)), t)
    val all = SecretsConfig(
      Some("scholarchain/dev/model-endpoint"),
      Some("scholarchain/dev/opensearch"),
      Some(sampleApiTokenSecretId)
    )
    roundTrip(all)
    roundTrip(SecretsConfig())
    roundTrip(SecretsConfig(apiTokenSecretId = Some(sampleApiTokenSecretId)))
    roundTrip(fullSample)
    roundTrip(sample)
    assertEquals(resolve(ujson.read(ScholarPickler.write(fullSample))), Right(fullSample))
    assertEquals(resolve(ujson.read(ScholarPickler.write(sample))), Right(sample))
  }

  test("wire form: the key is always written, null when unset and the reference when set") {
    assertEquals(
      ujson.read(ScholarPickler.write(SecretsConfig())),
      ujson.read(
        """{"modelEndpointSecretId":null,"openSearchSecretId":null,"apiTokenSecretId":null,""" +
          """"anthropicApiKeySecretId":null,"voyageApiKeySecretId":null}"""
      )
    )
    assertEquals(
      ujson.read(ScholarPickler.write(fullSample))("secrets")("apiTokenSecretId"),
      ujson.Str(sampleApiTokenSecretId)
    )
    assertEquals(fullSample.secrets.apiTokenSecretId, Some(sampleApiTokenSecretId))
  }

  test("the HOCON loader reads the reference from a later document") {
    val dev = "secrets { apiTokenSecretId = \"scholarchain/dev/api-token\" }"
    val c = okAll(
      ConfigLoader.load(
        Vector(
          ConfigDocument("application.conf", sampleJson),
          ConfigDocument("application-dev.conf", dev)
        ),
        HoconDocumentParser,
        Map.empty
      )
    )
    assertEquals(c.secrets.apiTokenSecretId, Some("scholarchain/dev/api-token"))
    assertEquals(c.secrets.openSearchSecretId, sample.secrets.openSearchSecretId)
  }

  // ---- redaction -----------------------------------------------------------------------------

  test("toString never prints the reference") {
    val s = SecretsConfig(None, None, Some(sampleApiTokenSecretId))
    assert(!s.toString.contains(sampleApiTokenSecretId), s.toString)
    assert(s.toString.contains("apiTokenSecretId=<set>"), s.toString)
    assert(SecretsConfig().toString.contains("apiTokenSecretId=<unset>"))
    assert(!fullSample.toString.contains(sampleApiTokenSecretId), fullSample.toString)
    // equality is unchanged by the redaction
    assertNotEquals(
      SecretsConfig(apiTokenSecretId = Some("a")),
      SecretsConfig(apiTokenSecretId = Some("b"))
    )
  }
}
