package org.scholarchain.storage.aws

import java.net.{InetAddress, InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import com.sun.net.httpserver.{HttpExchange, HttpServer}

import org.scholarchain.core.TimeWindow
import org.scholarchain.core.config.*

/** One request the stub received: method, raw path, decoded query, lower-case headers and body. */
final case class StubRequest(
    method: String,
    rawPath: String,
    query: Map[String, String],
    headers: Map[String, Vector[String]],
    body: Array[Byte]
) {
  def header(name: String): Option[String] = headers.get(name.toLowerCase).flatMap(_.headOption)
  def target: Option[String] = header("x-amz-target")
  def text: String = new String(body, StandardCharsets.UTF_8)

  /** The body with SigV4 streaming (`aws-chunked`) framing removed: over plain HTTP the S3 client
    * signs the payload in chunks (`<hex size>;chunk-signature=<sig>\r\n<data>\r\n`, ending with a
    * zero-size chunk). Any other body is returned as is.
    */
  def payload: Array[Byte] =
    if (!header("x-amz-content-sha256").exists(_.startsWith("STREAMING-"))) body
    else {
      val out = new java.io.ByteArrayOutputStream()
      var i = 0
      var done = false
      while (!done && i < body.length) {
        val eol = body.indexWhere(_ == '\r'.toByte, i)
        val head = new String(body.slice(i, eol), StandardCharsets.US_ASCII)
        val size = Integer.parseInt(head.takeWhile(_ != ';'), 16)
        val start = eol + 2
        out.write(body, start, size)
        i = start + size + 2
        done = size == 0
      }
      out.toByteArray
    }
  def json: ujson.Value = ujson.read(if (body.isEmpty) "{}" else text)

  /** The path with each segment percent-decoded. */
  def path: String =
    rawPath
      .split("/", -1)
      .map(s => URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8))
      .mkString("/")

  /** The SigV4 `Authorization` header's credential scope service
    * (`.../<region>/<service>/aws4_request`).
    */
  def signedService: Option[String] =
    header("authorization")
      .filter(_.startsWith("AWS4-HMAC-SHA256 Credential="))
      .map(_.stripPrefix("AWS4-HMAC-SHA256 Credential=").takeWhile(_ != ','))
      .flatMap(c => c.split("/").toVector.lift(3))

  def signedRegion: Option[String] =
    header("authorization")
      .map(_.stripPrefix("AWS4-HMAC-SHA256 Credential=").takeWhile(_ != ','))
      .flatMap(c => c.split("/").toVector.lift(2))
}

final case class StubResponse(status: Int, headers: Map[String, String], body: Array[Byte])

object StubResponse {
  def json(
      status: Int,
      js: String,
      contentType: String = "application/x-amz-json-1.0",
      extra: Map[String, String] = Map.empty
  ): StubResponse =
    StubResponse(
      status,
      Map("Content-Type" -> contentType) ++ extra,
      js.getBytes(StandardCharsets.UTF_8)
    )

  def restJson(status: Int, js: String, extra: Map[String, String] = Map.empty): StubResponse =
    json(status, js, "application/json", extra)

  def xml(status: Int, s: String, extra: Map[String, String] = Map.empty): StubResponse =
    StubResponse(
      status,
      Map("Content-Type" -> "application/xml") ++ extra,
      s.getBytes(StandardCharsets.UTF_8)
    )

  def empty(status: Int, extra: Map[String, String] = Map.empty): StubResponse =
    StubResponse(status, extra, Array.emptyByteArray)

  /** An AWS JSON 1.0 / 1.1 protocol error. */
  def awsJsonError(
      status: Int,
      code: String,
      contentType: String = "application/x-amz-json-1.0",
      extra: Map[String, String] = Map.empty
  ): StubResponse =
    json(
      status,
      s"""{"__type":"com.amazonaws.stub#$code","message":"stub $code"}""",
      contentType,
      extra
    )

  /** A REST-JSON protocol error (S3 Vectors, Neptune data). */
  def restJsonError(status: Int, code: String): StubResponse =
    restJson(
      status,
      s"""{"__type":"$code","code":"$code","message":"stub $code"}""",
      Map("x-amzn-ErrorType" -> code)
    )

  /** An S3 REST-XML error. */
  def s3Error(status: Int, code: String): StubResponse =
    xml(
      status,
      s"""<?xml version="1.0" encoding="UTF-8"?><Error><Code>$code</Code><Message>stub $code</Message><RequestId>stub</RequestId></Error>"""
    )
}

/** A local HTTP stub on 127.0.0.1 with an ephemeral port (JDK `HttpServer`): it records every
  * request and answers with `handler`. No test reaches anything else.
  */
final class StubServer(handler: StubRequest => StubResponse) extends AutoCloseable {

  private val server =
    HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
  private val seen = new ConcurrentLinkedQueue[StubRequest]()

  server.createContext(
    "/",
    (ex: HttpExchange) =>
      try {
        val req = StubRequest(
          ex.getRequestMethod,
          ex.getRequestURI.getRawPath,
          Option(ex.getRequestURI.getRawQuery)
            .map(
              _.split("&").toVector
                .filter(_.nonEmpty)
                .map { kv =>
                  val i = kv.indexOf('=')
                  def d(s: String) = URLDecoder.decode(s, StandardCharsets.UTF_8)
                  if (i < 0) d(kv) -> "" else d(kv.substring(0, i)) -> d(kv.substring(i + 1))
                }
                .toMap
            )
            .getOrElse(Map.empty),
          ex.getRequestHeaders.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector),
          ex.getRequestBody.readAllBytes()
        )
        seen.add(req)
        val r =
          try handler(req)
          catch {
            case t: Throwable =>
              StubResponse.restJson(599, s"""{"stubError":"${t.getClass.getSimpleName}"}""")
          }
        r.headers.foreach((k, v) => ex.getResponseHeaders.set(k, v))
        val noBody = ex.getRequestMethod == "HEAD" || r.body.isEmpty
        ex.sendResponseHeaders(r.status, if (noBody) -1 else r.body.length.toLong)
        if (!noBody) ex.getResponseBody.write(r.body)
      } finally ex.close()
  )
  server.start()

  val port: Int = server.getAddress.getPort
  val url: String = s"http://127.0.0.1:$port"

  def requests: Vector[StubRequest] = seen.asScala.toVector
  def clear(): Unit = seen.clear()

  def close(): Unit = server.stop(0)
}

object StubKit {

  /** The synthetic stub identity (P13B-R4-03: a storage-owned type, no SDK type): not a credential
    * of any account; the stub never checks a signature, it only reads the credential scope.
    */
  val Identity: StubIdentity = StubIdentity.Default

  val Region = "eu-west-1"

  val dynamo: DynamoDbConfig = DynamoDbConfig(
    "t-run-ledger",
    "t-entity-link-cache",
    "t-query-session",
    "t-evidence-bundle",
    "t-artifact-registry",
    "t-researcher-metrics",
    "t-researcher-resolution",
    "t-researcher-uncertainty",
    "t-component-membership",
    "t-community-membership",
    "t-bridges",
    "t-coreness",
    "t-path-evidence",
    "t-edge-support",
    "t-affiliation-edges",
    "t-work-topic-links",
    Some("t-query-job"),
    Some("t-idempotency-key"),
    Some("t-evidence-lookup")
  )

  def queueUrl(url: String): String = s"$url/000000000000/stub-embedding"
  def dlqUrl(url: String): String = s"$url/000000000000/stub-embedding-dlq"

  /** A configuration with every storage endpoint override set to `url`. */
  def config(url: String, endpoints: Option[AwsEndpointsConfig] = None): ScholarChainConfig =
    ScholarChainConfig(
      schemaVersion = "config-v1",
      application = ApplicationConfig("test", Region, "000000000000"),
      storage = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag", Some("t-reports"), None),
      neptune = NeptuneConfig(
        "neptune.example.invalid",
        8182,
        30000,
        Some("arn:aws:iam::000000000000:role/t-loader")
      ),
      s3Vectors = S3VectorsConfig(
        "t-vectors",
        S3VectorsIndexes("t-r", "t-c", "t-a", "t-p", "t-t"),
        Some(256),
        Some("cosine")
      ),
      entityResolution = EntityResolutionConfig("er-v1", 0.9, 0.2, 0.4, 0.8, 64),
      graph = GraphConfig("coauthor-v1", Vector(TimeWindow(2010, 2029))),
      bridge = BridgeConfig("sampled-brandes", 10, 10, 42L),
      retrieval = RetrievalConfig(10, 10, 1000, "fusion-v1"),
      models = ModelsConfig("t-embedding", "t-synthesis", "t-verification"),
      operations = OperationsConfig(1000, 3, 2),
      dynamoDb = Some(dynamo),
      queues = QueuesConfig(Some(queueUrl(url)), Some(dlqUrl(url))),
      awsEndpoints = endpoints.getOrElse(
        AwsEndpointsConfig(Some(url), Some(url), Some(url), Some(url), Some(url), Some(url), None)
      )
    )

  /** Live clients aimed at `server`, closed after `body`. */
  def withClients[A](server: StubServer)(body: LiveClients => A): A = {
    val clients = LiveClients
      .stubbed(config(server.url), Identity)
      .fold(e => throw new AssertionError(e.message), identity)
    try body(clients)
    finally clients.close()
  }

  def md5Hex(bytes: Array[Byte]): String =
    MessageDigest.getInstance("MD5").digest(bytes).map(b => f"${b & 0xff}%02x").mkString

  /** The SQS MD5 of message attributes (name, type, transport 1, value; sorted by name). */
  def sqsAttributesMd5(attrs: Vector[(String, String, String)]): String = {
    val out = new java.io.ByteArrayOutputStream()
    def put(s: String): Unit = {
      val b = s.getBytes(StandardCharsets.UTF_8)
      out.write(java.nio.ByteBuffer.allocate(4).putInt(b.length).array()); out.write(b)
    }
    attrs.sortBy(_._1).foreach { (name, tpe, value) =>
      put(name); put(tpe); out.write(1); put(value)
    }
    md5Hex(out.toByteArray)
  }

  /** A 256-value test vector, non-zero and finite. */
  def vector(seed: Int): Vector[Float] =
    Vector.tabulate(256)(i => ((i * 31 + seed) % 17 + 1).toFloat / 17f)
}
