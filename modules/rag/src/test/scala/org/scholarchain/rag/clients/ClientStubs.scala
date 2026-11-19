package org.scholarchain.rag.clients

import java.net.{InetAddress, InetSocketAddress}
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import com.sun.net.httpserver.{HttpExchange, HttpServer}

import org.scholarchain.core.TimeWindow
import org.scholarchain.core.config.*
import org.scholarchain.rag.embedding.EmbeddingModels
import org.scholarchain.storage.api.memory.InMemorySecretReader

/** One request the stub received: method, raw path, lower-case headers and body text. */
final case class SeenRequest(
    method: String,
    path: String,
    headers: Map[String, Vector[String]],
    body: String
) {
  def header(name: String): Option[String] = headers.get(name.toLowerCase).flatMap(_.headOption)
  def json: ujson.Value = ujson.read(body)
}

final case class StubAnswer(status: Int, body: String, headers: Map[String, String] = Map.empty)

object StubAnswer {
  def json(status: Int, js: String, headers: Map[String, String] = Map.empty): StubAnswer =
    StubAnswer(status, js, Map("Content-Type" -> "application/json") ++ headers)
}

/** A local HTTP stub on 127.0.0.1 with an ephemeral port (JDK `HttpServer`). It records every
  * request and answers with `handler`; no test reaches any other host.
  */
final class LocalStub(handler: SeenRequest => StubAnswer) extends AutoCloseable {

  private val server =
    HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
  private val seen = new ConcurrentLinkedQueue[SeenRequest]()

  server.createContext(
    "/",
    (ex: HttpExchange) =>
      try {
        val req = SeenRequest(
          ex.getRequestMethod,
          ex.getRequestURI.getRawPath,
          ex.getRequestHeaders.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector),
          new String(ex.getRequestBody.readAllBytes(), StandardCharsets.UTF_8)
        )
        seen.add(req)
        val a =
          try handler(req)
          catch {
            case t: Throwable =>
              StubAnswer.json(599, s"""{"stubError":"${t.getClass.getSimpleName}"}""")
          }
        a.headers.foreach((k, v) => ex.getResponseHeaders.set(k, v))
        val bytes = a.body.getBytes(StandardCharsets.UTF_8)
        ex.sendResponseHeaders(a.status, if (bytes.isEmpty) -1 else bytes.length.toLong)
        if (bytes.nonEmpty) ex.getResponseBody.write(bytes)
      } finally ex.close()
  )
  server.start()

  val port: Int = server.getAddress.getPort
  val url: String = s"http://127.0.0.1:$port"

  def requests: Vector[SeenRequest] = seen.asScala.toVector

  def close(): Unit = server.stop(0)
}

object LocalStub {

  /** A local URL on which nothing listens (a stub that was started and stopped). */
  def deadUrl(): String = {
    val s = new LocalStub(_ => StubAnswer(200, ""))
    val u = s.url
    s.close()
    u
  }
}

/** Fixtures of the client tests. Every key value is a synthetic marker, not a credential of any
  * account; no test sends it anywhere but a local stub.
  */
object ClientFixtures {

  val AnthropicKeyId = "test/anthropic-api-key"
  val VoyageKeyId = "test/voyage-api-key"
  val ModelEndpointId = "test/model-endpoint"

  val AnthropicKey = "TEST-MARKER-anthropic-key-not-a-real-value"
  val VoyageKey = "TEST-MARKER-voyage-key-not-a-real-value"
  val EndpointValue = "TEST-MARKER-model-endpoint-not-a-real-value"

  val HaikuId = "claude-haiku-5-5"
  val BedrockId = "anthropic.claude-haiku-5-5"

  def reader(): InMemorySecretReader =
    new InMemorySecretReader(
      Map(
        AnthropicKeyId -> AnthropicKey,
        VoyageKeyId -> VoyageKey,
        ModelEndpointId -> EndpointValue
      )
    )

  /** A configuration with the given providers. Live providers name their model IDs consistently;
    * the default base URLs are the public ones (refused for a stubbed client).
    */
  def config(
      llm: String = ModelsConfig.Local,
      embedding: String = ModelsConfig.Local,
      anthropicUrl: String = AnthropicModelConfig.DefaultBaseUrl,
      voyageUrl: String = VoyageModelConfig.DefaultBaseUrl,
      bedrockEndpoint: Option[String] = None,
      indexDimension: Option[Int] = Some(256),
      embeddingDimension: Option[Int] = None,
      secrets: SecretsConfig = SecretsConfig(
        modelEndpointSecretId = Some(ModelEndpointId),
        anthropicApiKeySecretId = Some(AnthropicKeyId),
        voyageApiKeySecretId = Some(VoyageKeyId)
      ),
      maxRetries: Int = 2,
      maxOutputTokens: Int = 4000,
      bedrockModel: Option[String] = Some(BedrockId),
      queues: QueuesConfig = QueuesConfig()
  ): ScholarChainConfig = {
    val llmId = llm match {
      case ModelsConfig.Anthropic => HaikuId
      case ModelsConfig.Bedrock   => bedrockModel.getOrElse("unset")
      case _                      => "local.synthesis"
    }
    val embId =
      if (embedding == ModelsConfig.Voyage) EmbeddingModels.VoyageLiteId
      else EmbeddingModels.LocalHashId
    ScholarChainConfig(
      schemaVersion = "config-v1",
      application = ApplicationConfig("test", "us-east-1", "000000000000"),
      storage = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag"),
      neptune = NeptuneConfig("neptune.example.invalid", 8182, 30000),
      s3Vectors = S3VectorsConfig(
        "t-vectors",
        S3VectorsIndexes(
          "researcher-profile-v1",
          "collaboration-community-v1",
          "paper-abstract-v1",
          "collaboration-path-v1",
          "topic-institution-summary-v1"
        ),
        indexDimension,
        Some("cosine")
      ),
      entityResolution = EntityResolutionConfig("er-v1", 0.9, 0.2, 0.4, 0.8, 64),
      graph = GraphConfig("coauthor-v1", Vector(TimeWindow(2010, 2029))),
      bridge = BridgeConfig("sampled-brandes", 10, 10, 42L),
      retrieval = RetrievalConfig(10, 10, 1000, "fusion-v1"),
      models = ModelsConfig(
        embeddingModel = embId,
        synthesisModel = llmId,
        verificationModel = llmId,
        llmProvider = llm,
        embeddingProvider = embedding,
        embeddingDimension = embeddingDimension,
        maxOutputTokens = maxOutputTokens,
        requestTimeoutMs = 5000,
        maxRetries = maxRetries,
        anthropic = AnthropicModelConfig(HaikuId, anthropicUrl),
        voyage = VoyageModelConfig(EmbeddingModels.VoyageLiteId, voyageUrl),
        bedrock = BedrockModelConfig(bedrockModel, None)
      ),
      operations = OperationsConfig(1000, 3, 2),
      secrets = secrets,
      queues = queues,
      awsEndpoints = AwsEndpointsConfig(bedrockRuntime = bedrockEndpoint)
    )
  }

  extension [A](v: Vector[A]) {
    def single: A = {
      if (v.size != 1) throw new AssertionError(s"expected one element, got ${v.size}: $v")
      v.head
    }
  }

  /** A recorder of retry waits (no test sleeps). */
  final class Sleeps {
    @volatile var waits: Vector[Long] = Vector.empty
    val sleep: Long => Unit = ms => synchronized { waits = waits :+ ms }
  }

  /** A Messages API answer. */
  def message(
      text: String,
      stop: String = "end_turn",
      model: String = HaikuId,
      thinking: Boolean = true,
      usage: String =
        """{"input_tokens":120,"output_tokens":40,"cache_creation_input_tokens":0,"cache_read_input_tokens":10}""",
      extra: String = ""
  ): String = {
    val think =
      if (thinking) """{"type":"thinking","thinking":"internal steps","signature":"sig"},""" else ""
    s"""{"id":"msg_test","type":"message","role":"assistant","model":"$model","content":[$think{"type":"text","text":${ujson
        .write(ujson.Str(text))}}],"stop_reason":"$stop","usage":$usage$extra}"""
  }
}
