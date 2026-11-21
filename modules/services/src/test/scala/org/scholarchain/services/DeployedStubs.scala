package org.scholarchain.services

import java.net.{InetAddress, InetSocketAddress}
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

import scala.jdk.CollectionConverters.*

import com.sun.net.httpserver.{HttpExchange, HttpServer}

import org.scholarchain.core.config.*
import org.scholarchain.rag.embedding.{EmbeddingModels, LocalHashEmbedder}
import org.scholarchain.rag.llm.{LocalLanguageModel, ModelRequest, ModelTask}
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema}
import org.scholarchain.storage.aws.LiveClients

/** Offline stand-ins for every service a deployed composition calls (P13B-B6 tests): ONE local HTTP
  * server on 127.0.0.1 (ephemeral port) for the six storage services, dispatching like the AWS
  * protocols do (`X-Amz-Target` for DynamoDB and Secrets Manager, `/opencypher` for Neptune,
  * `/QueryVectors` and `/GetVectors` for S3 Vectors, anything else S3), and one each for Anthropic
  * and Voyage. The storage side bridges to the in-memory ports of the services fixtures: DynamoDB
  * to a `MemoryKeyValueStore` loaded by `FixtureLoader`, Neptune to the fixture graph. The
  * Anthropic stub answers with the local rule-based model (it reads the system prompt to tell the
  * planner from synthesis), naming `claude-haiku-5-5`; the Voyage stub embeds with the local hash
  * embedder. No request leaves the loopback interface; every value is synthetic.
  */
object DeployedStubs {

  final case class Req(
      method: String,
      path: String,
      headers: Map[String, Vector[String]],
      body: String
  ) {
    def header(n: String): Option[String] = headers.get(n.toLowerCase).flatMap(_.headOption)
    def json: ujson.Value = ujson.read(if (body.isEmpty) "{}" else body)
  }

  final case class Resp(status: Int, contentType: String, body: String)

  final class Server(handler: Req => Resp) extends AutoCloseable {
    private val server =
      HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    private val seen = new ConcurrentLinkedQueue[Req]()
    server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool { r =>
      val t = new Thread(r, "deployed-stub"); t.setDaemon(true); t
    })
    server.createContext(
      "/",
      (ex: HttpExchange) =>
        try {
          val req = Req(
            ex.getRequestMethod,
            ex.getRequestURI.getRawPath,
            ex.getRequestHeaders.asScala.toMap.map((k, v) => k.toLowerCase -> v.asScala.toVector),
            new String(ex.getRequestBody.readAllBytes(), StandardCharsets.UTF_8)
          )
          seen.add(req)
          val r =
            try handler(req)
            catch {
              case t: Throwable =>
                Resp(500, "application/json", s"""{"stubError":"${t.getClass.getSimpleName}"}""")
            }
          val bytes = r.body.getBytes(StandardCharsets.UTF_8)
          ex.getResponseHeaders.set("Content-Type", r.contentType)
          ex.sendResponseHeaders(r.status, if (bytes.isEmpty) -1 else bytes.length.toLong)
          if (bytes.nonEmpty) ex.getResponseBody.write(bytes)
        } finally ex.close()
    )
    server.start()
    val url: String = s"http://127.0.0.1:${server.getAddress.getPort}"
    def requests: Vector[Req] = seen.asScala.toVector
    def close(): Unit = server.stop(0)
  }

  // ---- synthetic values (never real keys or IDs) ------------------------------------------------

  val ApiTokenSecretId = "scholarchain/test/api-token"
  val AnthropicSecretId = "scholarchain/test/anthropic"
  val VoyageSecretId = "scholarchain/test/voyage"
  val ModelEndpointSecretId = "scholarchain/test/model-endpoint"
  val ApiToken = "test-deployed-api-token-0000000000000000000000000001"
  val AnthropicKey = "TEST-MARKER-anthropic-not-a-real-value"
  val VoyageKey = "TEST-MARKER-voyage-not-a-real-value"
  val HaikuId: String = AnthropicModelConfig.DefaultModelId

  // ---- DynamoDB JSON <-> port values --------------------------------------------------------------

  def av(v: ujson.Value): AttributeValue = {
    val o = v.obj
    if (o.contains("S")) AttributeValue.S(o("S").str)
    else if (o.contains("N")) AttributeValue.N(o("N").str)
    else if (o.contains("BOOL")) AttributeValue.Bool(o("BOOL").bool)
    else if (o.contains("L")) AttributeValue.L(o("L").arr.toVector.map(av))
    else if (o.contains("M")) AttributeValue.M(o("M").obj.toMap.map((k, x) => k -> av(x)))
    else sys.error("unsupported attribute type")
  }

  def avJson(v: AttributeValue): ujson.Value = v match {
    case AttributeValue.S(s)    => ujson.Obj("S" -> s)
    case AttributeValue.N(n)    => ujson.Obj("N" -> n)
    case AttributeValue.Bool(b) => ujson.Obj("BOOL" -> b)
    case AttributeValue.L(vs)   => ujson.Obj("L" -> ujson.Arr.from(vs.map(avJson)))
    case AttributeValue.M(m)    =>
      ujson.Obj("M" -> ujson.Obj.from(m.toVector.map((k, x) => k -> avJson(x))))
  }

  def itemOf(v: ujson.Value): Item = Item(v.obj.toMap.map((k, x) => k -> av(x)))
  def itemJson(i: Item): ujson.Value =
    ujson.Obj.from(i.attributes.toVector.map((k, x) => k -> avJson(x)))
  def keyJson(k: ItemKey): ujson.Value =
    ujson.Obj.from((Vector(k.partition) ++ k.sort).map((n, x) => n -> avJson(x)))

  private def awsError(
      code: String,
      ct: String = "application/x-amz-json-1.0",
      extra: String = ""
  ) =
    Resp(400, ct, s"""{"__type":"com.amazonaws.stub#$code","message":"stub $code"$extra}""")

  /** The DynamoDB JSON 1.0 protocol over `store` (the expressions `DynamoKeyValueStore` sends).
    * PutItem maps `#v = :expected` to `IfVersion`, the `IfAbsentEqualOrLonger` expression to that
    * condition (an equal item is a refusal carrying the stored item, a replacement returns the old
    * item as `Attributes` under `ReturnValues = ALL_OLD`; P15-WO-14), anything else to `IfAbsent`;
    * a refusal carries the stored item when `ReturnValuesOnConditionCheckFailure = ALL_OLD`.
    */
  def dynamo(store: KeyValueStore, schemas: Map[String, TableSchema])(r: Req): Resp = {
    val op = r.header("x-amz-target").getOrElse("").stripPrefix("DynamoDB_20120810.")
    val b = r.json
    def ok(js: ujson.Value) = Resp(200, "application/x-amz-json-1.0", ujson.write(js))
    def err(e: StorageError) = e match {
      case _: StorageError.NotFound        => awsError("ResourceNotFoundException")
      case _: StorageError.ConditionFailed => awsError("ConditionalCheckFailedException")
      case _ => Resp(500, "application/x-amz-json-1.0", """{"__type":"InternalServerError"}""")
    }
    def schema(t: String) = schemas(t)
    def key(t: String, v: ujson.Value) = ItemKey.of(schema(t), itemOf(v)).toOption.get
    op match {
      case "PutItem" =>
        val t = b("TableName").str
        val item = itemOf(b("Item"))
        val cond = b.obj.get("ConditionExpression").map(_.str)
        val names = b.obj
          .get("ExpressionAttributeNames")
          .map(_.obj.toMap.map((k, v) => k -> v.str))
          .getOrElse(Map.empty)
        val condition = cond match {
          case Some("#v = :expected") =>
            PutCondition.IfVersion(
              names("#v"),
              b("ExpressionAttributeValues")(":expected")("N").str.toLong
            )
          // P15-WO-14: `IfAbsentEqualOrLonger` as `DynamoKeyValueStore` sends it
          case Some("attribute_not_exists(#pk) OR (#exp < :exp AND NOT (#h = :h))") =>
            PutCondition.IfAbsentEqualOrLonger(names("#h"), names("#exp"))
          case _ => PutCondition.IfAbsent
        }
        def stored: Option[Item] =
          ItemKey.of(schema(t), item).toOption.flatMap(k => store.get(t, k).toOption.flatten)
        def refusedWith(old: Option[Item]) =
          awsError(
            "ConditionalCheckFailedException",
            extra = old
              .filter(_ =>
                b.obj.get("ReturnValuesOnConditionCheckFailure").exists(_.str == "ALL_OLD")
              )
              .fold("")(i => s""","Item":${ujson.write(itemJson(i))}""")
          )
        // the item before the put (ReturnValues ALL_OLD); the stub is not atomic across this read
        // and the put, which the tests that use it do not race
        val before = stored
        store.put(t, item, condition) match {
          // DynamoDB refuses an equal item under this expression (`NOT (#h = :h)` is false); the
          // refusal carries the stored item, which the adapter reads as Unchanged
          case Right(ItemPutOutcome.Unchanged)
              if condition.isInstanceOf[PutCondition.IfAbsentEqualOrLonger] =>
            refusedWith(before)
          // ReturnValues ALL_OLD: the overwritten item comes back as `Attributes`
          case Right(ItemPutOutcome.Replaced)
              if b.obj.get("ReturnValues").exists(_.str == "ALL_OLD") && before.isDefined =>
            ok(ujson.Obj("Attributes" -> itemJson(before.get)))
          case Right(_)                              => ok(ujson.Obj())
          case Left(_: StorageError.ConditionFailed) => refusedWith(stored)
          case Left(e)                               => err(e)
        }
      case "GetItem" =>
        val t = b("TableName").str
        store.get(t, key(t, b("Key"))) match {
          case Right(Some(i)) => ok(ujson.Obj("Item" -> itemJson(i)))
          case Right(None)    => ok(ujson.Obj())
          case Left(e)        => err(e)
        }
      case "BatchGetItem" =>
        val (t, spec) = b("RequestItems").obj.head
        store.batchGet(t, spec("Keys").arr.toVector.map(key(t, _))) match {
          case Right(res) =>
            ok(
              ujson.Obj(
                "Responses" -> ujson.Obj(t -> ujson.Arr.from(res.items.map(itemJson))),
                "UnprocessedKeys" -> ujson.Obj()
              )
            )
          case Left(e) => err(e)
        }
      case "BatchWriteItem" =>
        val (t, writes) = b("RequestItems").obj.head
        store.batchPut(t, writes.arr.toVector.map(w => itemOf(w("PutRequest")("Item")))) match {
          case Right(_) => ok(ujson.Obj("UnprocessedItems" -> ujson.Obj()))
          case Left(e)  => err(e)
        }
      case "Query" =>
        val t = b("TableName").str
        val names = b("ExpressionAttributeNames").obj.toMap.map((k, v) => k -> v.str)
        val values = b("ExpressionAttributeValues").obj.toMap
        val prefix = values.get(":prefix").map(_("S").str)
        val start = b.obj.get("ExclusiveStartKey").map(key(t, _))
        store.query(
          t,
          names("#pk") -> av(values(":pk")),
          prefix,
          b("Limit").num.toInt,
          start
        ) match {
          case Right(page) =>
            ok(
              ujson.Obj.from(
                Vector(
                  "Items" -> ujson.Arr.from(page.items.map(itemJson)),
                  "Count" -> ujson.Num(page.items.size.toDouble)
                ) ++ page.next.map(k => "LastEvaluatedKey" -> keyJson(k))
              )
            )
          case Left(e) => err(e)
        }
      case _ => awsError("UnknownOperationException")
    }
  }

  // ---- Neptune openCypher over the fixture graph ---------------------------------------------------

  def gv(v: ujson.Value): GraphValue = v match {
    case ujson.Str(s)                                    => GraphValue.GString(s)
    case ujson.Num(d) if d.isWhole && math.abs(d) < 1e15 => GraphValue.GLong(d.toLong)
    case ujson.Num(d)                                    => GraphValue.GDouble(d)
    case ujson.Bool(b)                                   => GraphValue.GBool(b)
    case ujson.Arr(xs)                                   => GraphValue.GList(xs.toVector.map(gv))
    case _                                               => GraphValue.GNull
  }

  def gvJson(v: GraphValue): ujson.Value = v match {
    case GraphValue.GString(s) => ujson.Str(s)
    case GraphValue.GLong(l)   => ujson.Num(l.toDouble)
    case GraphValue.GDouble(d) => ujson.Num(d)
    case GraphValue.GBool(b)   => ujson.Bool(b)
    case GraphValue.GNull      => ujson.Null
    case GraphValue.GList(xs)  => ujson.Arr.from(xs.map(gvJson))
  }

  def neptune(graph: GraphQuery)(r: Req): Resp = {
    val b = r.json
    val text = b.obj.get("query").orElse(b.obj.get("openCypherQuery")).map(_.str).getOrElse("")
    val params = b.obj
      .get("parameters")
      .map(p => ujson.read(p.str).obj.toMap.map((k, v) => k -> gv(v)))
      .getOrElse(Map.empty)
    ParameterizedQuery.of(text, params, ParameterizedQuery.MaxRows).flatMap(graph.run) match {
      case Right(rows) =>
        Resp(
          200,
          "application/json",
          ujson.write(
            ujson.Obj(
              "results" -> ujson.Arr.from(
                rows.map(row => ujson.Obj.from(row.toVector.map((k, v) => k -> gvJson(v))))
              )
            )
          )
        )
      case Left(_) =>
        Resp(400, "application/json", """{"code":"MalformedQueryException","message":"stub"}""")
    }
  }

  // ---- the storage stub, the model stubs -----------------------------------------------------------

  /** Counts of `GetSecretValue` by secret ID. */
  final class SecretCounts {
    private val m = new java.util.concurrent.ConcurrentHashMap[String, AtomicLong]()
    def hit(id: String): Unit = { m.computeIfAbsent(id, _ => new AtomicLong).incrementAndGet(); () }
    def of(id: String): Long = Option(m.get(id)).map(_.get).getOrElse(0L)
  }

  final class Storage(
      val store: MemoryKeyValueStore,
      graph: GraphQuery,
      schemas: Map[String, TableSchema],
      secrets: Map[String, String],
      val secretReads: SecretCounts
  ) {
    val server = new Server(r =>
      r.header("x-amz-target") match {
        case Some(t) if t.startsWith("DynamoDB_20120810.") => dynamo(store, schemas)(r)
        case Some("secretsmanager.GetSecretValue")         =>
          val id = r.json("SecretId").str
          secretReads.hit(id)
          secrets.get(id) match {
            case Some(v) =>
              Resp(
                200,
                "application/x-amz-json-1.1",
                ujson.write(
                  ujson.Obj(
                    "ARN" -> s"arn:aws:secretsmanager:eu-west-1:000000000000:secret:$id",
                    "Name" -> id,
                    "SecretString" -> v,
                    "VersionId" -> "v1",
                    "VersionStages" -> ujson.Arr("AWSCURRENT")
                  )
                )
              )
            case None => awsError("ResourceNotFoundException", "application/x-amz-json-1.1")
          }
        case _ if r.path == "/opencypher"                              => neptune(graph)(r)
        case _ if r.path == "/QueryVectors" || r.path == "/GetVectors" =>
          Resp(200, "application/json", """{"vectors":[]}""")
        case _ =>
          Resp(
            404,
            "application/xml",
            """<?xml version="1.0" encoding="UTF-8"?><Error><Code>NoSuchKey</Code><Message>stub</Message></Error>"""
          )
      }
    )
  }

  /** The Anthropic Messages stub: the local rules answer, as `claude-haiku-5-5`, after `delayMs`.
    */
  final class Anthropic(@volatile var delayMs: Long = 0L) {
    private val local = new LocalLanguageModel
    val server = new Server(r =>
      if (r.path != "/v1/messages") Resp(404, "application/json", """{"type":"error"}""")
      else {
        if (delayMs > 0) Thread.sleep(delayMs)
        val b = r.json
        val system = b("system") match {
          case ujson.Str(s) => s
          case a: ujson.Arr => a.value.map(x => x("text").str).mkString
          case _            => ""
        }
        val user = b("messages").arr.last("content") match {
          case ujson.Str(s) => s
          case a: ujson.Arr => a.value.head("text").str
          case _            => ""
        }
        val task =
          if (system.startsWith(Prompts.Planner.text.take(200))) ModelTask.PLAN_QUERY
          else ModelTask.SYNTHESIZE_ANSWER
        local.complete(ModelRequest(task, "", "", "", "", "", user, 1000, 1, None)) match {
          case Right(resp) =>
            Resp(
              200,
              "application/json",
              s"""{"id":"msg_test","type":"message","role":"assistant","model":"$HaikuId","content":[{"type":"text","text":${ujson
                  .write(
                    ujson.Str(resp.outputJson)
                  )}}],"stop_reason":"end_turn","usage":{"input_tokens":120,"output_tokens":40,"cache_creation_input_tokens":0,"cache_read_input_tokens":0}}"""
            )
          case Left(_) =>
            Resp(
              400,
              "application/json",
              """{"type":"error","error":{"type":"invalid_request_error"}}"""
            )
        }
      }
    )
  }

  /** The Voyage embeddings stub: local hash vectors of `dimension`. */
  final class Voyage(dimension: Int) {
    private val e = LocalHashEmbedder.of(dimension).toOption.get
    val server = new Server(r =>
      if (r.path != "/v1/embeddings") Resp(404, "application/json", """{"detail":"no"}""")
      else {
        val inputs = r.json("input").arr.toVector.map(_.str)
        val data = inputs.zipWithIndex.map((t, i) =>
          ujson.Obj(
            "object" -> "embedding",
            "embedding" -> ujson.Arr.from(e.embed(t).toOption.get.map(f => ujson.Num(f.toDouble))),
            "index" -> i
          )
        )
        Resp(
          200,
          "application/json",
          ujson.write(
            ujson.Obj(
              "object" -> "list",
              "data" -> ujson.Arr.from(data),
              "model" -> EmbeddingModels.VoyageLiteId,
              "usage" -> ujson.Obj("total_tokens" -> 12)
            )
          )
        )
      }
    )
  }

  /** The physical name of the shared `EvidenceLookup` table in the deployed stub configuration. */
  val EvidenceLookupTable: String = "scholarchain-local-evidence-lookup"

  /** The local services configuration turned into a deployed one aimed at the stubs. */
  def config(storageUrl: String, anthropicUrl: String, voyageUrl: String): ScholarChainConfig = {
    val c = TestKit.config
    val dyn = c.dynamoDb.get.copy(
      queryJob = Some("scholarchain-local-query-job"),
      idempotencyKey = Some("scholarchain-local-idempotency-key"),
      evidenceLookup = Some(EvidenceLookupTable)
    )
    c.copy(
      s3Vectors = c.s3Vectors.copy(dimension = Some(256), distanceMetric = Some("cosine")),
      models = c.models.copy(
        embeddingModel = EmbeddingModels.VoyageLiteId,
        synthesisModel = HaikuId,
        verificationModel = HaikuId,
        llmProvider = ModelsConfig.Anthropic,
        embeddingProvider = ModelsConfig.Voyage,
        requestTimeoutMs = 5000,
        maxRetries = 0,
        anthropic = AnthropicModelConfig(HaikuId, anthropicUrl),
        voyage = VoyageModelConfig(EmbeddingModels.VoyageLiteId, voyageUrl)
      ),
      secrets = SecretsConfig(
        modelEndpointSecretId = Some(ModelEndpointSecretId),
        apiTokenSecretId = Some(ApiTokenSecretId),
        anthropicApiKeySecretId = Some(AnthropicSecretId),
        voyageApiKeySecretId = Some(VoyageSecretId)
      ),
      dynamoDb = Some(dyn),
      awsEndpoints = AwsEndpointsConfig(
        Some(storageUrl),
        Some(storageUrl),
        Some(storageUrl),
        Some(storageUrl),
        Some(storageUrl),
        Some(storageUrl),
        None
      )
    )
  }

  /** The three stubs, the fixture data loaded into the bridged store, and the deployed config. */
  final class World(anthropicDelayMs: Long = 0L) extends AutoCloseable {
    private val base = TestKit.config
    val tables: TableNames = TableNames
      .of(
        base.dynamoDb.get.physicalByLogicalId ++ Map(
          "QueryJob" -> "scholarchain-local-query-job",
          "IdempotencyKey" -> "scholarchain-local-idempotency-key",
          "EvidenceLookup" -> EvidenceLookupTable
        )
      )
      .toOption
      .get
    val memory = new MemoryKeyValueStore(tables)
    private val load = FixtureLoader.load(memory, tables).fold(e => sys.error(e), identity)
    val secretReads = new SecretCounts
    val anthropic = new Anthropic(anthropicDelayMs)
    val voyage = new Voyage(256)
    // the schemas by physical name, by the storage factory's own rule
    val storage = new Storage(
      memory,
      load.graph,
      LiveClients.tableSchemas(DeployedStubs.config("http://127.0.0.1:1", "x", "x")),
      Map(
        ApiTokenSecretId -> ApiToken,
        AnthropicSecretId -> AnthropicKey,
        VoyageSecretId -> VoyageKey,
        ModelEndpointSecretId -> "TEST-MARKER-model-endpoint-not-a-real-value"
      ),
      secretReads
    )
    val config: ScholarChainConfig =
      DeployedStubs.config(storage.server.url, anthropic.server.url, voyage.server.url)

    def close(): Unit = {
      storage.server.close(); anthropic.server.close(); voyage.server.close()
    }
  }
}
