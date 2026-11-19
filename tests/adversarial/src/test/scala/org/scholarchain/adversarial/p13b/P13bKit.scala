package org.scholarchain.adversarial.p13b

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.{
  AllPermission,
  CodeSource,
  MessageDigest,
  Permission,
  PermissionCollection,
  Permissions,
  Policy,
  ProtectionDomain
}
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.core.config.*
import org.scholarchain.entityresolution.review.{
  AdjudicationFirewall,
  FirewallArtifact,
  FirewallEntry,
  Split
}
import org.scholarchain.entityresolution.run.Phase4Intake
import org.scholarchain.rag.embedding.{EmbeddingModels, LocalHashEmbedder}
import org.scholarchain.rag.llm.{LocalLanguageModel, ModelRequest, ModelTask}
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.{DeployedStubs, TestKit}
import org.scholarchain.services.ports.{FixtureLoader, MemoryKeyValueStore}
import org.scholarchain.storage.api.schema.TableNames
import org.scholarchain.storage.aws.{
  LiveClients,
  S3Stub,
  SqsStub,
  StubRequest,
  StubResponse,
  StubServer,
  TestClock
}

/** P13B-B8 (test-engineer): the shared kit of the Phase 13b cross-module tests.
  *
  * Everything here is offline: every stub is a JDK `HttpServer` on 127.0.0.1 with an ephemeral port
  * (the storage test kit's `StubServer`), every key and ID is a synthetic `TEST-MARKER` value, and
  * every entity-resolution pair, work and firewall entry is SYNTHETIC (written for this file;
  * `Example`/`Fixture` names, `10.9999/p13b.N` DOIs). No split manifest, label file or bundled
  * firewall artifact is read by this kit (`AdjudicationFirewall.synthetic` checks its own input
  * against the bundled artifact internally; that is the entity-resolution module's design and
  * nothing of it is read or printed here).
  */
object P13bKit {

  // ---- the repository ------------------------------------------------------------------------

  /** The repository root: the nearest ancestor of the working directory with `build.sbt` and
    * `modules/` (forked tests run in `tests/adversarial`).
    */
  lazy val repoRoot: Path = {
    var p = Paths.get("").toAbsolutePath.normalize
    while (
      p != null &&
      !(Files.isRegularFile(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("modules")))
    ) p = p.getParent
    require(p != null, "the repository root (build.sbt and modules/) was not found")
    p
  }

  /** Every `.scala` and `.java` file under `dir` (sorted, relative to the repository root). */
  def sources(dir: Path): Vector[Path] =
    if (!Files.isDirectory(dir)) Vector.empty
    else {
      val s = Files.walk(dir)
      try
        s.iterator()
          .asScala
          .filter(Files.isRegularFile(_))
          .filter(f => f.toString.endsWith(".scala") || f.toString.endsWith(".java"))
          .filterNot(f => dir.relativize(f).iterator().asScala.exists(_.toString == "target"))
          .toVector
          .sortBy(_.toString)
      finally s.close()
    }

  def read(p: Path): String = new String(Files.readAllBytes(p), StandardCharsets.UTF_8)

  def rel(p: Path): String = repoRoot.relativize(p).toString.replace('\\', '/')

  // ---- configuration as a task environment ---------------------------------------------------

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  /** The `SCHOLARCHAIN_*` environment of `c` (every set, env-overridable field). */
  def envOf(c: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(c))
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(tree, f.path).filter(_ != ujson.Null).map { v =>
          f.envName -> ((f.kind, v) match {
            case (FieldKind.Windows, ujson.Arr(ws)) =>
              ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
            case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
              ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
            case (_, ujson.Str(s)) => s
            case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
            case (_, other)        => ujson.write(other)
          })
        }
      )
      .toMap
  }

  // ---- the JVM-wide loopback guard -----------------------------------------------------------

  /** A JVM-wide network guard for the duration of a suite (P13B-B8 item 6, the runtime half): a
    * `SecurityManager` (still installable at run time on the JDK 17 of this build, with a
    * deprecation warning) whose only check is on `SocketPermission` `connect` and `resolve`: any
    * host that is not loopback (`localhost`, `*.localhost`, 127.0.0.0/8, `::1`) is refused with a
    * `SecurityException` BEFORE the name is resolved or the socket connects, and recorded (one
    * exception: RESOLVING the machine's own host name, which `InetAddress.getLocalHost` does).
    * Every other permission is granted (an allow-all `Policy` is set while it is installed, so
    * `AccessController` checks inside the JDK do not change behaviour).
    *
    * Limits: it covers the forked JVM of the `adversarial` project only while a suite that installs
    * it runs (module test JVMs are covered by the static scan of `P13bSourceBoundarySpec`); it
    * needs the JDK to allow `System.setSecurityManager` (JDK 17 does; JDK 18+ needs
    * `-Djava.security.manager=allow`, and a later JDK removes it); code that opens a socket through
    * native code outside `java.net`/`sun.nio.ch` is not seen.
    */
  object LoopbackGuard {
    private val refusedQ = new ConcurrentLinkedQueue[String]()
    @volatile private var previousPolicy: Policy = null
    @volatile private var installed = false

    def refused: Vector[String] = refusedQ.asScala.toVector
    def clear(): Unit = refusedQ.clear()
    def isInstalled: Boolean = installed && System.getSecurityManager.isInstanceOf[Guard]

    def isLoopback(host: String): Boolean = {
      val h = Option(host).getOrElse("").trim.toLowerCase.stripPrefix("[").stripSuffix("]")
      h == "localhost" || h.endsWith(".localhost") || h == "::1" || h == "0:0:0:0:0:0:0:1" ||
      h.matches("^127\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}$")
    }

    /** The host of a `SocketPermission` name (`host`, `host:port`, `[v6]:port`). */
    def hostOf(name: String): String =
      if (name.startsWith("[")) name.substring(1, math.max(1, name.indexOf(']')))
      else {
        val first = name.indexOf(':')
        if (first >= 0 && first == name.lastIndexOf(':')) name.substring(0, first) else name
      }

    /** The machine's own host name (taken before the guard is installed): resolving it (and only
      * resolving, never connecting to it) is allowed, because the JDK looks it up for
      * `InetAddress.getLocalHost` (for example for unique IDs); it is not a remote endpoint.
      */
    @volatile private var localNames: Set[String] = Set.empty

    final class Guard extends SecurityManager {
      private def inspect(p: Permission): Unit = p match {
        case s: java.net.SocketPermission =>
          val actions = s.getActions
          val host = hostOf(s.getName)
          val ownName = actions == "resolve" && localNames.contains(host.toLowerCase)
          if (
            (actions.contains("connect") || actions.contains("resolve")) &&
            !isLoopback(host) && !ownName
          ) {
            refusedQ.add(s.getName)
            throw new SecurityException(
              "P13B loopback guard: a non-loopback connection was refused"
            )
          }
        case _ => ()
      }
      override def checkPermission(p: Permission): Unit = inspect(p)
      override def checkPermission(p: Permission, context: Object): Unit = inspect(p)
    }

    private object AllowAll extends Policy {
      override def getPermissions(cs: CodeSource): PermissionCollection = {
        val p = new Permissions; p.add(new AllPermission); p
      }
      override def getPermissions(d: ProtectionDomain): PermissionCollection = {
        val p = new Permissions; p.add(new AllPermission); p
      }
      override def implies(d: ProtectionDomain, p: Permission): Boolean = true
    }

    def install(): Unit = synchronized {
      if (!installed) {
        localNames = scala.util
          .Try(java.net.InetAddress.getLocalHost.getHostName)
          .toOption
          .filter(n => n != null && n.nonEmpty)
          .map(_.toLowerCase)
          .toSet
        previousPolicy = Policy.getPolicy
        Policy.setPolicy(AllowAll)
        System.setSecurityManager(new Guard)
        installed = true
      }
    }

    def uninstall(): Unit = synchronized {
      if (installed) {
        System.setSecurityManager(null)
        Policy.setPolicy(previousPolicy)
        installed = false
      }
    }
  }

  // ---- the stubs -----------------------------------------------------------------------------

  val ApiTokenRef: String = DeployedStubs.ApiTokenSecretId
  val AnthropicRef: String = DeployedStubs.AnthropicSecretId
  val VoyageRef: String = DeployedStubs.VoyageSecretId
  val ModelEndpointRef: String = DeployedStubs.ModelEndpointSecretId
  val ApiToken: String = DeployedStubs.ApiToken
  val AnthropicKey: String = DeployedStubs.AnthropicKey
  val VoyageKey: String = DeployedStubs.VoyageKey
  val HaikuId: String = DeployedStubs.HaikuId

  /** Every synthetic value that must never appear in a log line or a response. */
  val StubValues: Vector[String] = Vector(ApiToken, AnthropicKey, VoyageKey)

  /** An Anthropic Messages error answer of `status` (with `retry-after` when given). */
  def anthropicError(
      status: Int,
      errorType: String,
      retryAfter: Option[String] = None
  ): StubResponse =
    StubResponse.restJson(
      status,
      s"""{"type":"error","error":{"type":"$errorType","message":"stub $errorType echo $AnthropicKey"}}""",
      retryAfter.map("retry-after" -> _).toMap
    )

  /** An Anthropic Messages 200 answer with `stop_reason: refusal`. */
  val anthropicRefusal: StubResponse =
    StubResponse.restJson(
      200,
      s"""{"id":"msg_p13b","type":"message","role":"assistant","model":"$HaikuId","content":[],"stop_reason":"refusal","stop_details":{"type":"refusal","category":"cyber"},"usage":{"input_tokens":100,"output_tokens":0}}"""
    )

  private def anthropicText(text: String): StubResponse =
    StubResponse.restJson(
      200,
      s"""{"id":"msg_p13b","type":"message","role":"assistant","model":"$HaikuId","content":[{"type":"text","text":${ujson
          .write(
            ujson.Str(text)
          )}}],"stop_reason":"end_turn","usage":{"input_tokens":120,"output_tokens":40,"cache_creation_input_tokens":0,"cache_read_input_tokens":0}}""",
      Map("request-id" -> "req_p13b_stub")
    )

  /** The adjudication answer of the stub: abstain, copying the candidate's IDs. */
  def adjudicationAnswer(candidateJson: String): String = {
    val in = ujson.read(candidateJson)
    ujson.write(
      ujson.Obj(
        "schema" -> "adjudication-response/1",
        "verdict" -> "abstain",
        "leftId" -> in("leftId").str,
        "rightId" -> in("rightId").str,
        "evidence" -> ujson.Arr(),
        "rationale" -> "synthetic stub: no decision"
      )
    )
  }

  /** One offline world: ONE storage stub on 127.0.0.1 (S3 stateful, DynamoDB bridged to the
    * services fixture store, Neptune openCypher over the fixture graph, S3 Vectors, SQS stateful,
    * Secrets Manager), one Anthropic stub and one Voyage stub; and the deployed-shape configuration
    * aimed at them (`DeployedStubs.config`).
    *
    * @param anthropicScript
    *   the answer of Anthropic request number n (0-based), if scripted; otherwise the local rules
    *   answer (planner, synthesis, or the adjudication abstain)
    * @param voyageDimension
    *   the dimension of the vectors the Voyage stub returns (the configuration says 256)
    * @param deniedRefs
    *   Secrets Manager IDs answered with `AccessDeniedException`
    * @param vectorQueryThrottled
    *   `/QueryVectors` answers 429 `ThrottlingException`
    */
  final class World(
      anthropicScript: Int => Option[StubResponse] = _ => None,
      voyageDimension: Int = 256,
      deniedRefs: Set[String] = Set.empty,
      vectorQueryThrottled: Boolean = false,
      maxRetries: Int = 0,
      requestTimeoutMs: Int = 5000
  ) extends AutoCloseable {
    private val base = TestKit.config
    val tables: TableNames = TableNames
      .of(
        base.dynamoDb.get.physicalByLogicalId ++ Map(
          "QueryJob" -> "scholarchain-local-query-job",
          "IdempotencyKey" -> "scholarchain-local-idempotency-key"
        )
      )
      .toOption
      .get
    val memory = new MemoryKeyValueStore(tables)
    private val load = FixtureLoader.load(memory, tables).fold(e => sys.error(e), identity)
    private val schemas =
      LiveClients.tableSchemas(DeployedStubs.config("http://127.0.0.1:1", "x", "x"))

    val s3 = new S3Stub
    val reads = new DeployedStubs.SecretCounts
    val vectorsPut = new java.util.concurrent.ConcurrentHashMap[String, ujson.Value]()
    @volatile private var sqs: SqsStub = null
    private val sqsClock = new TestClock

    private val values = Map(
      ApiTokenRef -> ApiToken,
      AnthropicRef -> AnthropicKey,
      VoyageRef -> VoyageKey,
      ModelEndpointRef -> "TEST-MARKER-model-endpoint-not-a-real-value"
    )

    private def bridge(r: StubRequest): DeployedStubs.Req =
      DeployedStubs.Req(r.method, r.rawPath, r.headers, r.text)
    private def back(r: DeployedStubs.Resp): StubResponse =
      StubResponse(
        r.status,
        Map("Content-Type" -> r.contentType),
        r.body.getBytes(StandardCharsets.UTF_8)
      )

    private def vectors(r: StubRequest): StubResponse = {
      val b = r.json
      r.rawPath match {
        case "/QueryVectors" if vectorQueryThrottled =>
          StubResponse.restJsonError(429, "ThrottlingException")
        case "/QueryVectors" =>
          StubResponse.restJson(200, """{"vectors":[],"distanceMetric":"cosine"}""")
        case "/PutVectors" =>
          b("vectors").arr.foreach(v => vectorsPut.put(b("indexName").str + "/" + v("key").str, v))
          StubResponse.restJson(200, "{}")
        case "/GetVectors" =>
          val idx = b("indexName").str
          val found = b("keys").arr.toVector.flatMap(k => Option(vectorsPut.get(idx + "/" + k.str)))
          StubResponse.restJson(200, ujson.write(ujson.Obj("vectors" -> ujson.Arr.from(found))))
        case _ => StubResponse.restJsonError(400, "ValidationException")
      }
    }

    private def managed(r: StubRequest): StubResponse = {
      val id = r.json("SecretId").str
      reads.hit(id)
      if (deniedRefs.contains(id))
        StubResponse.awsJsonError(400, "AccessDeniedException", "application/x-amz-json-1.1")
      else
        values.get(id) match {
          case Some(v) =>
            StubResponse.json(
              200,
              ujson.write(
                ujson.Obj(
                  "ARN" -> s"arn:aws:secretsmanager:eu-west-1:000000000000:secret:$id",
                  "Name" -> id,
                  "SecretString" -> v,
                  "VersionId" -> "v1",
                  "VersionStages" -> ujson.Arr("AWSCURRENT")
                )
              ),
              "application/x-amz-json-1.1"
            )
          case None =>
            StubResponse.awsJsonError(
              400,
              "ResourceNotFoundException",
              "application/x-amz-json-1.1"
            )
        }
    }

    val storage: StubServer = new StubServer(r =>
      r.target match {
        case Some(t) if t.startsWith("DynamoDB_20120810.") =>
          back(DeployedStubs.dynamo(memory, schemas)(bridge(r)))
        case Some("secretsmanager.GetSecretValue") => managed(r)
        case Some(t) if t.startsWith("AmazonSQS.") =>
          val q = sqs
          if (q == null) StubResponse.awsJsonError(400, "QueueDoesNotExist")
          else q.synchronized(q.handle(r))
        case _ if r.rawPath == "/opencypher" => back(DeployedStubs.neptune(load.graph)(bridge(r)))
        case _
            if Set("/QueryVectors", "/GetVectors", "/PutVectors", "/GetIndex")
              .contains(r.rawPath) =>
          vectors(r)
        case _ => s3.synchronized(s3.handle(r))
      }
    )
    val queueUrl: String = s"${storage.url}/000000000000/p13b-embedding"
    val dlqUrl: String = s"${storage.url}/000000000000/p13b-embedding-dlq"
    sqs = new SqsStub(queueUrl, sqsClock)

    private val local = new LocalLanguageModel
    val anthropicCalls = new AtomicInteger(0)

    private def localAnswer(r: StubRequest): StubResponse = {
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
      if (system.startsWith(Prompts.Adjudication.text.take(200)))
        anthropicText(adjudicationAnswer(user))
      else {
        val task =
          if (system.startsWith(Prompts.Planner.text.take(200))) ModelTask.PLAN_QUERY
          else ModelTask.SYNTHESIZE_ANSWER
        local.complete(ModelRequest(task, "", "", "", "", "", user, 1000, 1, None)) match {
          case Right(resp) => anthropicText(resp.outputJson)
          case Left(_)     => anthropicError(400, "invalid_request_error")
        }
      }
    }

    val anthropic: StubServer = new StubServer(r =>
      if (r.rawPath != "/v1/messages") StubResponse.restJson(404, """{"type":"error"}""")
      else {
        val n = anthropicCalls.getAndIncrement()
        anthropicScript(n).getOrElse(localAnswer(r))
      }
    )

    private val hashEmbedder = LocalHashEmbedder.of(voyageDimension).toOption.get
    val voyage: StubServer = new StubServer(r =>
      if (r.rawPath != "/v1/embeddings") StubResponse.restJson(404, """{"detail":"no"}""")
      else {
        val inputs = r.json("input").arr.toVector.map(_.str)
        val data = inputs.zipWithIndex.map((t, i) =>
          ujson.Obj(
            "object" -> "embedding",
            "embedding" -> ujson.Arr.from(
              hashEmbedder.embed(t).toOption.get.map(f => ujson.Num(f.toDouble))
            ),
            "index" -> i
          )
        )
        StubResponse.restJson(
          200,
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

    val config: ScholarChainConfig = {
      val c = DeployedStubs.config(storage.url, anthropic.url, voyage.url)
      c.copy(
        models = c.models.copy(maxRetries = maxRetries, requestTimeoutMs = requestTimeoutMs),
        queues = QueuesConfig(Some(queueUrl), Some(dlqUrl)),
        neptune = c.neptune.copy(loaderRoleArn = Some("arn:aws:iam::000000000000:role/p13b-loader"))
      )
    }

    /** The batch task's environment of this world (no API token reference: P13B-B7). */
    def batchEnv: Map[String, String] =
      envOf(config.copy(secrets = config.secrets.copy(apiTokenSecretId = None)))

    def anthropicRequests: Vector[StubRequest] =
      anthropic.requests.filter(_.rawPath == "/v1/messages")
    def voyageRequests: Vector[StubRequest] = voyage.requests.filter(_.rawPath == "/v1/embeddings")

    /** Messages still on the SQS stub's queue (not deleted). */
    def sqsPending: Int = { val q = sqs; q.synchronized(q.messages.size) }

    /** The S3 stub's keys under `prefix` (any bucket). */
    def s3Keys(prefix: String): Vector[String] =
      s3.synchronized(s3.objects.keys.collect { case (_, k) if k.startsWith(prefix) => k }.toVector)

    /** The text of the S3 stub's object `key` (any bucket), or "" when it does not exist. */
    def s3Text(key: String): String =
      s3.synchronized(
        s3.objects
          .collectFirst {
            case ((_, k), o) if k == key => new String(o.bytes, StandardCharsets.UTF_8)
          }
          .getOrElse("")
      )

    /** Every host:port any stub of this world was asked for, as the `Host` headers name it. */
    def hostsSeen: Set[String] =
      (storage.requests ++ anthropic.requests ++ voyage.requests).flatMap(_.header("host")).toSet

    def close(): Unit = { storage.close(); anthropic.close(); voyage.close() }
  }

  // ---- the synthetic Phase 4 export (entity resolution) --------------------------------------

  /** A synthetic Phase 4 JSON-lines export: six works, three researcher-mention candidates. Every
    * name, record ID and DOI is invented for this test (`conf/p13b/A1` and so on,
    * `10.9999/p13b.N`).
    */
  object ErFixture {
    val Snapshot = "2026-11-01"
    val HadoopRun: String = "run-" + Hashing.hash32("p13b-b8/hadoop-run", "1")

    private def ok[A](e: Either[?, A]): A = e.fold(x => sys.error(s"fixture: $x"), identity)

    private def prov(schema: SchemaVersion, dataset: SourceType, record: String): Provenance =
      Provenance(
        schemaVersion = schema.current,
        sourceDataset = dataset,
        sourceVersion = Snapshot,
        sourceRecordId = record,
        inputPath = "s3://example-raw/dblp/snapshot_date=2026-11-01/p13b-fixture.xml.gz",
        ruleVersion = "p13b-fixture-v1",
        runId = HadoopRun,
        outputPath = None,
        counters = Map("recordsIn" -> 1L),
        textHash = None
      )

    private def work(rec: String, doi: String, year: Int, names: Vector[String]): WorkRecord = {
      val wid = ok(StableIds.workId("dblp", rec))
      WorkRecord(
        workId = wid,
        source = SourceType.DBLP,
        sourceRecordId = rec,
        title = s"Synthetic P13B Fixture Study $rec",
        normalizedTitle = s"synthetic p13b fixture study ${rec.toLowerCase}",
        year = Some(year),
        doi = Some(doi),
        authors = names.zipWithIndex.map((n, i) =>
          AuthorMention(
            mentionId = ok(StableIds.mentionId(wid, i)),
            workId = wid,
            ordinal = i,
            rawName = n,
            normalizedName = n.toLowerCase,
            provenance = prov(SchemaVersions.AuthorMention, SourceType.DBLP, rec)
          )
        ),
        provenance = prov(SchemaVersions.Work, SourceType.DBLP, rec)
      )
    }

    val works: Vector[WorkRecord] = Vector(
      work(
        "conf/p13b/A1",
        "10.9999/p13b.1",
        2020,
        Vector("Alma Example", "Zed Fixture", "Yan Two")
      ),
      work("conf/p13b/B1", "10.9999/p13b.2", 2015, Vector("Xia Three", "A. Example", "Wu Four")),
      work("conf/p13b/C1", "10.9999/p13b.3", 2018, Vector("Boris Sample", "Vic Five", "Uma Six")),
      work(
        "conf/p13b/D1",
        "10.9999/p13b.4",
        2019,
        Vector("Boris Sample", "Tom Seven", "Sal Eight")
      ),
      work("conf/p13b/E1", "10.9999/p13b.5", 2010, Vector("Rex Nine", "Cora Fixture", "Quin Ten")),
      work("conf/p13b/F1", "10.9999/p13b.6", 2021, Vector("Pia Eleven", "Ola Twelve", "C. Fixture"))
    )

    private def mentionOf(rec: String, ordinal: Int): String =
      works.find(_.sourceRecordId == rec).get.authors(ordinal).mentionId

    private def candidate(a: String, b: String): MatchCandidate = {
      val (l, r) = ok(PairOrder.canonical(a, b))
      MatchCandidate(
        candidateId = ok(
          StableIds.matchCandidateId(MatchCandidateKind.RESEARCHER_MENTION, l, r, "NAME_INITIALS")
        ),
        kind = MatchCandidateKind.RESEARCHER_MENTION,
        leftId = l,
        rightId = r,
        blockKey = "p13b|key",
        blockType = "NAME_INITIALS",
        blockSize = 2,
        features = Map("jaroWinkler" -> 0.8),
        featureVersion = "features-v1",
        provenance = prov(SchemaVersions.MatchCandidate, SourceType.DERIVED, "blocking/p13b")
      )
    }

    val candidates: Vector[MatchCandidate] = Vector(
      candidate(mentionOf("conf/p13b/A1", 0), mentionOf("conf/p13b/B1", 1)),
      candidate(mentionOf("conf/p13b/C1", 0), mentionOf("conf/p13b/D1", 0)),
      candidate(mentionOf("conf/p13b/E1", 1), mentionOf("conf/p13b/F1", 2))
    )

    private def lines[A](xs: Vector[A])(using ScholarPickler.ReadWriter[A], Validator[A]): String =
      xs.map(x => ok(Contracts.write(x)) + "\n").mkString

    val worksText: String = lines(works)
    val candidatesText: String = lines(candidates)

    private def hex(b: Array[Byte]) = Hashing.hex(MessageDigest.getInstance("SHA-256").digest(b))
    def utf8(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

    val files: Vector[(String, String)] = Vector(
      "selected-works.jsonl" -> worksText,
      "match-candidates.jsonl" -> candidatesText,
      "pair-candidates.jsonl" -> ""
    )

    val exportManifest: String =
      ujson.write(
        ujson.Obj(
          "exportManifestSchemaVersion" -> "jsonl-export-v1",
          "exportVersion" -> "hadoop-jsonl-export/2",
          "inputRunId" -> HadoopRun,
          "inputRunDirectory" -> "/p13b-fixture/run",
          "inputRunManifestSha256" -> ("0" * 64),
          "datasetSnapshot" -> Snapshot,
          "files" -> ujson.Arr.from(
            files.map((f, t) =>
              ujson.Obj("file" -> f, "lines" -> t.count(_ == '\n'), "sha256" -> hex(utf8(t)))
            )
          )
        ),
        indent = 2
      ) + "\n"

    /** The resolver's own view of the synthetic pairs: (task, left ID, right ID, endpoint key). */
    lazy val pairs: Vector[(ResolutionTask, String, String, String)] = {
      val r = Phase4Intake.build(worksText.linesIterator.toSeq, candidatesText.linesIterator.toSeq)
      require(r.invalid.isEmpty, "the synthetic export is valid")
      require(r.pairs.size == 3, s"three synthetic pairs, got ${r.pairs.size}")
      r.pairs.map(p =>
        (p.task, p.left.id, p.right.id, FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id))
      )
    }

    def fakePairId(n: Int): String = "pair-" + Hashing.hash32("p13b-b8/fixture-pair", n.toString)
    def fakeKey(n: Int): String = "ek-v1:" + Hashing.hash32("p13b-b8/fixture-key", n.toString)

    /** A synthetic firewall that holds none of the synthetic pairs (one unrelated HELD_OUT entry).
      */
    lazy val openFirewall: AdjudicationFirewall =
      ok(
        AdjudicationFirewall.synthetic(
          Seq(FirewallEntry(fakePairId(1), fakeKey(1), Split.HELD_OUT))
        )
      )

    /** A synthetic firewall with the synthetic pairs of `keys` HELD_OUT (by endpoint key, under
      * synthetic pair IDs unrelated to the export's candidate IDs: rule 2 must catch them).
      */
    def heldOut(keys: Vector[String]): AdjudicationFirewall =
      ok(
        AdjudicationFirewall.synthetic(
          keys.zipWithIndex.map((k, i) => FirewallEntry(fakePairId(100 + i), k, Split.HELD_OUT)) :+
            FirewallEntry(fakePairId(2), fakeKey(2), Split.CALIBRATION)
        )
      )
  }
}
