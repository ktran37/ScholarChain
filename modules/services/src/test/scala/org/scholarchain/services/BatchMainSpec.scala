package org.scholarchain.services

import java.util.concurrent.atomic.AtomicBoolean

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.*
import org.scholarchain.rag.embedding.{BatchEmbedder, LocalHashEmbedder}
import org.scholarchain.rag.worker.EmbeddingJob
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.batch.*
import org.scholarchain.services.deployed.Access
import org.scholarchain.services.ports.{MemoryObjectStore, MemoryVectorIndex, MemoryKeyValueStore}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemoryMessageQueue
import org.scholarchain.storage.api.schema.{TableNames, VectorIndexes}

/** P13B-B6 item 3: the batch dispatcher `BatchMain` and its three families over in-memory ports:
  * argument validation, exit codes, the one summary line, and no API-token requirement.
  */
class BatchMainSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(60, "s")

  private val Queue = "http://127.0.0.1:9324/000000000000/t-embedding"
  private val Dlq = "http://127.0.0.1:9324/000000000000/t-embedding-dlq"
  private val Run = "run-0123456789abcdef0123456789abcdef"

  private val local = LocalHashEmbedder.of(256).toOption.get
  private val embedder: Embedder & BatchEmbedder = new Embedder with BatchEmbedder {
    val modelId: String = local.modelId
    val dimension: Int = 256
    def embed(t: String) = local.embed(t)
    def embedBatch(ts: Vector[String]) = BatchEmbedder.sequential(local).embedBatch(ts)
  }

  /** The local configuration as a batch task's environment: no API token reference at all. */
  private val config: ScholarChainConfig = {
    val c = TestKit.config
    c.copy(
      s3Vectors = c.s3Vectors.copy(dimension = Some(256), distanceMetric = Some("cosine")),
      models = c.models.copy(embeddingModel = local.modelId),
      neptune = c.neptune.copy(loaderRoleArn = Some("arn:aws:iam::000000000000:role/t-loader")),
      queues = QueuesConfig(Some(Queue), Some(Dlq)),
      secrets = SecretsConfig()
    )
  }

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  private def envOf(c: ScholarChainConfig): Map[String, String] = {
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

  private lazy val env = envOf(config)

  private def specs = VectorIndexes.definitions(256, DistanceMetric.COSINE).toOption.get

  final class World {
    val queue = new InMemoryMessageQueue(Set(Queue, Dlq))
    val vectors = new MemoryVectorIndex(specs)
    val tables: TableNames = TableNames.of(config.dynamoDb.get.physicalByLogicalId).toOption.get
    val built = new AtomicBoolean(false)
    val closed = new AtomicBoolean(false)
    def ports(
        q: MessageQueue = queue
    ): (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts] =
      (_, _) => {
        built.set(true)
        Right(
          BatchPorts(
            new MemoryObjectStore,
            new MemoryKeyValueStore(tables),
            vectors,
            new GraphBulkLoader {
              def submit(r: GraphLoadRequest) = Left(StorageError.Invalid("not in this test"))
              def status(id: String) = Left(StorageError.NotFound(id))
            },
            q,
            Some(embedder),
            () => closed.set(true)
          )
        )
      }
  }

  /** The entity-resolution job of this spec: its firewall never loads (synthetic refusal), so it is
    * refused before any port is built. The job's runs are in `ErBatchJobSpec`.
    */
  private val erNoFirewall =
    new EntityResolutionJob(() => Left("synthetic: no firewall artifact in this spec"))

  private def run(
      args: Seq[String],
      w: World = new World,
      e: Map[String, String] = env,
      q: Option[MessageQueue] = None,
      stopWaitMs: Long = BatchMain.StopWaitMs,
      access: Access = Access.Stub
  ) = {
    val log = new CapturingLog
    val exit = BatchMain.run(
      args.toVector,
      e,
      log,
      access,
      w.ports(q.getOrElse(w.queue)),
      stopWaitMs = stopWaitMs,
      familySet = Vector(LoaderFamily, EmbeddingFamily, erNoFirewall)
    )
    val summary = log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.obj.get("event").exists(_.str == "batch_run"))
    assertEquals(summary.size, 1, log.all.mkString("\n"))
    assertEquals(log.all.last, ujson.write(summary.head), "the summary is the last line")
    (exit, summary.head, log)
  }

  private def job(summary: String) = {
    val spec = specs.find(_.id == VectorIndexes.ResearcherProfile).get
    EmbeddingJob.of(
      s"job-$summary",
      spec.id,
      Run,
      summary,
      local.modelId,
      s"Researcher profile: Example Person $summary. Topics: graph mining.",
      Map(
        "documentType" -> MetadataValue.Str(spec.documentType),
        "runId" -> MetadataValue.Str(Run),
        "summaryId" -> MetadataValue.Str(summary),
        "textRef" -> MetadataValue.Str(
          s"s3://t-rag/semantic-context/${spec.id}/$Run/$summary.json"
        ),
        "schemaVersion" -> MetadataValue.Str("semantic-context-v1"),
        "sourceDataset" -> MetadataValue.Str("dblp"),
        "sourceVersion" -> MetadataValue.Str("dblp-2026-11"),
        "templateId" -> MetadataValue.Str("researcher-profile"),
        "templateVersion" -> MetadataValue.Num(1)
      )
    )
  }

  test(
    "usage (exit 2): no family, an option or JVM flag in the family position, an unknown family"
  ) {
    for (
      args <- Vector(
        Seq(),
        Seq("-Xmx8g"),
        Seq("-cp", "x"),
        Seq("--max-seconds", "1"),
        Seq("LOADER"),
        Seq("shell")
      )
    ) {
      val w = new World
      val (exit, s, _) = run(args, w)
      assertEquals(exit, BatchExit.USAGE, args.toString)
      assertEquals(s("exitCode").num.toInt, 2)
      assert(!w.built.get, "nothing is built on a usage error")
    }
    assertEquals(BatchMain.families.map(_.name), Vector("loader", "embedding", "entity-resolution"))
  }

  test(
    "usage (exit 2): unknown, repeated, missing and out-of-range arguments; at most 63 arguments"
  ) {
    val cases = Vector(
      Seq("loader", "--snapshot", "2026-11-01"),
      Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run, "--max-vectors", "0"),
      Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run, "--run-id", Run),
      Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run, "--bogus", "1"),
      Seq("loader", "--snapshot", "../x", "--run-id", Run),
      Seq("embedding", "--max-receives", "1"),
      Seq("embedding", "--max-receives", "x", "--max-messages", "1"),
      Seq("embedding", "--max-receives", "1", "--max-messages", "1", "--wait-seconds", "21"),
      Seq("entity-resolution", "--snapshot", "s"),
      Seq("embedding") ++ Seq.fill(64)("--max-receives")
    )
    cases.foreach { a =>
      val (exit, s, log) = run(a)
      assertEquals(exit, BatchExit.USAGE, a.toString)
      assert(!log.all.mkString.contains("../x"), "a value is never echoed")
      assertEquals(s("outcome").str, "USAGE")
    }
  }

  test(
    "configuration (exit 3): an empty environment; and no family needs secrets.apiTokenSecretId"
  ) {
    val (exit, s, _) =
      run(Seq("embedding", "--max-receives", "1", "--max-messages", "1"), e = Map.empty)
    assertEquals(exit, BatchExit.CONFIG)
    assert(s("detail").str.startsWith("configuration invalid"), s.toString)
    assert(!env.keySet.exists(_.contains("API_TOKEN")))
    val noQueue = env
      .removed("SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL")
      .removed("SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL")
    assertEquals(
      run(Seq("embedding", "--max-receives", "1", "--max-messages", "1"), e = noQueue)._1,
      BatchExit.CONFIG
    )
  }

  test("deployed access applies the deployed refusals before anything is built (exit 3)") {
    val log = new CapturingLog
    val w = new World
    // the in-test queue URLs are localhost: refused in deployed mode
    val exit = BatchMain.run(
      Vector("embedding", "--max-receives", "1", "--max-messages", "1"),
      env,
      log,
      Access.Deployed,
      w.ports()
    )
    assertEquals(exit, BatchExit.CONFIG)
    assert(log.all.last.contains("queues.embeddingQueueUrl must not be"), log.all.last)
    assert(!w.built.get)
  }

  test(
    "embedding (exit 0): the SQS worker over in-memory ports, counters and provenance in the summary"
  ) {
    val w = new World
    Vector("s1", "s2", "s3").foreach(id =>
      w.queue.send(Queue, EmbeddingJob.message(job(id))).fold(e => fail(e.message), _ => ())
    )
    val (exit, s, _) =
      run(Seq("embedding", "--max-receives", "5", "--max-messages", "10", "--wait-seconds", "0"), w)
    assertEquals(exit, BatchExit.OK, s.toString)
    assertEquals(s("counters")("written").num, 3.0)
    assertEquals(s("counters")("received").num, 3.0)
    assertEquals(w.vectors.count(VectorIndexes.ResearcherProfile), 3)
    val p = s("provenance")
    Vector("sourceDataset", "sourceVersion", "inputPath", "ruleVersion", "outputPath").foreach(k =>
      assert(p.obj.contains(k), k)
    )
    assertEquals(p("ruleVersion").str, "rag-embedding-worker/2")
    assertEquals(s("codeVersion").str, BatchMain.CodeVersion)
    assert(w.closed.get, "the ports are closed after the run")
  }

  test("embedding (exit 5): an invalid message stays on the queue and the run is incomplete") {
    val w = new World
    w.queue.send(Queue, OutgoingMessage("not a job", Map.empty)).fold(e => fail(e.message), _ => ())
    val (exit, s, _) =
      run(Seq("embedding", "--max-receives", "2", "--max-messages", "5", "--wait-seconds", "0"), w)
    assertEquals(exit, BatchExit.INCOMPLETE, s.toString)
    assertEquals(s("counters")("invalid").num, 1.0)
  }

  test("timeout (exit 7): --max-seconds bounds the run") {
    val w = new World
    val slow = new MessageQueue {
      def send(u: String, m: OutgoingMessage) = w.queue.send(u, m)
      def receive(u: String, n: Int, wait: Int, vis: Int) = {
        Thread.sleep(5000); w.queue.receive(u, n, wait, vis)
      }
      def delete(u: String, h: String) = w.queue.delete(u, h)
      def changeVisibility(u: String, h: String, s: Int) = w.queue.changeVisibility(u, h, s)
    }
    val (exit, s, _) =
      run(
        Seq("embedding", "--max-receives", "1", "--max-messages", "1", "--max-seconds", "1"),
        w,
        q = Some(slow)
      )
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    assertEquals(exit.code, 7)
    // review P13B-R7-04: the static provenance is kept on a timeout
    staticKeys(s, "family", "inputPath", "outputPath", "ruleVersion")
  }

  test(
    "loader (exit 6): a run whose manifest is missing is refused with nothing written; provenance kept"
  ) {
    val w = new World
    val (exit, s, _) =
      run(Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run, "--max-vectors", "50"), w)
    assertEquals(exit, BatchExit.REFUSED, s.toString)
    assertEquals(s("provenance")("ruleVersion").str, "storage-loader/10")
    assert(s("provenance")("inputPath").str.contains(Run), s.toString)
    assertEquals(s("provenance")("status").str, "REFUSED")
  }

  test("dependency (exit 4): ports that cannot be built") {
    val log = new CapturingLog
    val exit = BatchMain.run(
      Vector("embedding", "--max-receives", "1", "--max-messages", "1"),
      env,
      log,
      Access.Stub,
      (_, _) => Left("storage clients not built: synthetic")
    )
    assertEquals(exit, BatchExit.DEPENDENCY)
    assertEquals(exit.code, 4)
  }

  test(
    "entity-resolution (exit 6): a firewall that does not load is refused before any port is built"
  ) {
    val w = new World
    val (exit, s, _) =
      run(Seq("entity-resolution", "--snapshot", "2026-11-01", "--run-id", Run), w)
    assertEquals(exit, BatchExit.REFUSED)
    assert(s("detail").str.contains("held-out firewall did not load"), s.toString)
    assert(s("detail").str.contains("synthetic: no firewall artifact"), s.toString)
    assert(!w.built.get, "no client is built and no pair is read")
  }

  test("exit codes are distinct per class") {
    assertEquals(BatchExit.values.map(_.code).toVector, Vector(0, 2, 3, 4, 5, 6, 7, 8))
  }

  // ---- P13B-B6-REPAIR-01: R7-03 (deployed providers) and R7-04 (provenance on every outcome) ----

  private val SqsQueue = "https://sqs.eu-west-1.amazonaws.com/000000000000/t-embedding"
  private val SqsDlq = "https://sqs.eu-west-1.amazonaws.com/000000000000/t-embedding-dlq"

  /** A deployed-shape batch configuration: no endpoint override, default base URLs, SQS URLs,
    * Anthropic and Voyage, no API token reference.
    */
  private val deployedConfig: ScholarChainConfig = {
    val c = DeployedStubs.config("http://127.0.0.1:1", "x", "x")
    c.copy(
      awsEndpoints = AwsEndpointsConfig(),
      models = c.models.copy(
        anthropic = c.models.anthropic.copy(baseUrl = AnthropicModelConfig.DefaultBaseUrl),
        voyage = c.models.voyage.copy(baseUrl = VoyageModelConfig.DefaultBaseUrl)
      ),
      neptune = c.neptune.copy(loaderRoleArn = Some("arn:aws:iam::000000000000:role/t-loader")),
      queues = QueuesConfig(Some(SqsQueue), Some(SqsDlq)),
      secrets = c.secrets.copy(apiTokenSecretId = None, modelEndpointSecretId = None)
    )
  }

  private def withProviders(llm: String, embedding: String): ScholarChainConfig =
    deployedConfig.copy(models =
      deployedConfig.models.copy(llmProvider = llm, embeddingProvider = embedding)
    )

  /** An embedder that names the configured Voyage model (local hash vectors; offline). */
  private val voyageNamed: Embedder & BatchEmbedder = new Embedder with BatchEmbedder {
    val modelId: String = deployedConfig.models.embeddingModel
    val dimension: Int = 256
    def embed(t: String) = local.embed(t)
    def embedBatch(ts: Vector[String]) = BatchEmbedder.sequential(local).embedBatch(ts)
  }

  test("R7-03: deployed loader and embedding need embeddingProvider voyage; ER needs a live LLM") {
    assertEquals(
      org.scholarchain.services.deployed.DeployedRules.problems(deployedConfig),
      Vector.empty
    )
    val loader = Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run)
    val embedding = Seq("embedding", "--max-receives", "1", "--max-messages", "1")
    val er = Seq("entity-resolution", "--snapshot", "2026-11-01", "--run-id", "er-run-1")
    val noVoyage = envOf(withProviders(ModelsConfig.Anthropic, ModelsConfig.Local))
    val noLlm = envOf(withProviders(ModelsConfig.Local, ModelsConfig.Voyage))
    for (
      (args, e, expected) <- Vector(
        (loader, noVoyage, "models.embeddingProvider voyage"),
        (embedding, noVoyage, "models.embeddingProvider voyage"),
        (er, noLlm, "models.llmProvider anthropic or bedrock")
      )
    ) {
      val w = new World
      val (exit, s, _) = run(args, w, e, access = Access.Deployed)
      assertEquals(exit, BatchExit.CONFIG, s.toString)
      assertEquals(exit.code, 3)
      assert(s("detail").str.contains(expected), s.toString)
      assert(!w.built.get, "refused before any client is built")
      assertEquals(s("provenance")("family").str, args.head)
    }
    // the other provider is not needed by the family: no refusal for it
    val w0 = new World
    val (_, s0, _) = run(loader, w0, noLlm, access = Access.Deployed)
    assert(w0.built.get, s0.toString)
    assert(!s0("detail").strOpt.exists(_.contains("Provider")), s0.toString)
    assertEquals(run(er, new World, noVoyage, access = Access.Deployed)._1, BatchExit.REFUSED)
    // the same families with the live providers pass the provider checks
    val q = new InMemoryMessageQueue(Set(SqsQueue, SqsDlq))
    val w = new World
    val log = new CapturingLog
    val exit = BatchMain.run(
      (embedding ++ Seq("--wait-seconds", "0")).toVector,
      envOf(deployedConfig),
      log,
      Access.Deployed,
      (_, _) => {
        w.built.set(true)
        Right(
          BatchPorts(
            new MemoryObjectStore,
            new MemoryKeyValueStore(w.tables),
            w.vectors,
            new GraphBulkLoader {
              def submit(r: GraphLoadRequest) = Left(StorageError.Invalid("not in this test"))
              def status(id: String) = Left(StorageError.NotFound(id))
            },
            q,
            Some(voyageNamed)
          )
        )
      }
    )
    assertEquals(exit, BatchExit.OK, log.all.last)
    assert(w.built.get)
    assertEquals(
      run(er, new World, envOf(deployedConfig), access = Access.Deployed)._1,
      BatchExit.REFUSED
    )
    // local access (offline tests) does not apply the deployed provider rules
    assertEquals(config.models.embeddingProvider, ModelsConfig.Local)
    assertEquals(run(embedding ++ Seq("--wait-seconds", "0"), new World, env)._1, BatchExit.OK)
  }

  private def staticKeys(s: ujson.Value, keys: String*): Unit =
    keys.foreach(k => assert(s("provenance").obj.contains(k), s"$k missing: $s"))

  /** A queue that answers its first receive from `w.queue` and then blocks: interruptibly, or
    * ignoring interrupts until `release` is set.
    */
  private def blockingAfterFirst(
      w: World,
      interruptible: Boolean,
      release: AtomicBoolean = new AtomicBoolean(false)
  ): MessageQueue = new MessageQueue {
    private val first = new AtomicBoolean(true)
    def send(u: String, m: OutgoingMessage) = w.queue.send(u, m)
    def receive(u: String, n: Int, wait: Int, vis: Int) =
      if (first.getAndSet(false)) w.queue.receive(u, n, wait, vis)
      else if (interruptible) { Thread.sleep(30000); w.queue.receive(u, n, wait, vis) }
      else {
        while (!release.get)
          try Thread.sleep(20)
          catch { case _: InterruptedException => () }
        Right(Vector.empty)
      }
    def delete(u: String, h: String) = w.queue.delete(u, h)
    def changeVisibility(u: String, h: String, s: Int) = w.queue.changeVisibility(u, h, s)
  }

  test(
    "R7-04: a timed-out run (exit 7) keeps its static provenance and a counter snapshot; the summary is last"
  ) {
    val w = new World
    w.queue.send(Queue, EmbeddingJob.message(job("t1"))).fold(e => fail(e.message), _ => ())
    val (exit, s, log) =
      run(
        Seq(
          "embedding",
          "--max-receives",
          "5",
          "--max-messages",
          "10",
          "--wait-seconds",
          "0",
          "--max-seconds",
          "1"
        ),
        w,
        q = Some(blockingAfterFirst(w, interruptible = true))
      )
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    assertEquals(s("exitCode").num.toInt, 7)
    val p = s("provenance")
    assertEquals(p("family").str, "embedding")
    assertEquals(p("inputPath").str, "sqs:t-embedding")
    assertEquals(p("deadLetterQueue").str, "sqs:t-embedding-dlq")
    assertEquals(p("ruleVersion").str, "rag-embedding-worker/2")
    assertEquals(p("sourceVersion").str, local.modelId)
    assert(p("outputPath").str.startsWith("s3vectors:"), p.toString)
    val c = s("counters")
    assertEquals(c("maxSeconds").num, 1.0)
    assertEquals(c("familyThreadStopped").num, 1.0, "the interrupted thread stopped in the wait")
    // what the run did before the timeout: one message received, embedded, written, deleted
    assertEquals(c("written").num, 1.0, c.toString)
    assertEquals(c("received").num, 1.0, c.toString)
    assertEquals(c("portMessagesReceived").num, 1.0, c.toString)
    assertEquals(c("portVectorsPut").num, 1.0, c.toString)
    assertEquals(c("portMessagesDeleted").num, 1.0, c.toString)
    assertEquals(w.vectors.count(VectorIndexes.ResearcherProfile), 1)
    assert(w.closed.get, "the ports are closed")
    assertEquals(log.all.last, ujson.write(s))
  }

  test(
    "R7-04: a run thread that ignores the interrupt is waited for at most the bound; the summary is still last"
  ) {
    val w = new World
    w.queue.send(Queue, EmbeddingJob.message(job("t2"))).fold(e => fail(e.message), _ => ())
    val release = new AtomicBoolean(false)
    try {
      val t0 = System.nanoTime()
      val (exit, s, log) = run(
        Seq(
          "embedding",
          "--max-receives",
          "5",
          "--max-messages",
          "5",
          "--wait-seconds",
          "0",
          "--max-seconds",
          "1"
        ),
        w,
        q = Some(blockingAfterFirst(w, interruptible = false, release)),
        stopWaitMs = 300
      )
      val ms = (System.nanoTime() - t0) / 1000000L
      assertEquals(exit, BatchExit.TIMEOUT, s.toString)
      assert(ms < 5000, s"bounded: $ms ms")
      assertEquals(s("counters")("familyThreadStopped").num, 0.0)
      assert(s("detail").str.contains("had not stopped after 300 ms"), s.toString)
      staticKeys(s, "family", "inputPath", "outputPath", "ruleVersion")
      release.set(true)
      Thread.sleep(200)
      assertEquals(log.all.last, ujson.write(s), "nothing is logged after the summary")
    } finally release.set(true)
  }

  test("R7-04: a run that throws (exit 8) keeps its static provenance and a counter snapshot") {
    val w = new World
    val throwing = new MessageQueue {
      def send(u: String, m: OutgoingMessage) = w.queue.send(u, m)
      def receive(u: String, n: Int, wait: Int, vis: Int) = throw new LinkageError("synthetic")
      def delete(u: String, h: String) = w.queue.delete(u, h)
      def changeVisibility(u: String, h: String, s: Int) = w.queue.changeVisibility(u, h, s)
    }
    val (exit, s, _) =
      run(Seq("embedding", "--max-receives", "1", "--max-messages", "1"), w, q = Some(throwing))
    assertEquals(exit, BatchExit.INTERNAL, s.toString)
    assertEquals(exit.code, 8)
    assertEquals(s("detail").str, "the run failed (LinkageError)")
    staticKeys(s, "family", "sourceVersion", "inputPath", "outputPath", "ruleVersion")
    assertEquals(s("counters")("familyThreadStopped").num, 1.0)
    BatchProgress.PortCounters.foreach(k => assert(s("counters").obj.contains(k), k))
    assert(!ujson.write(s).contains("synthetic"), "no exception message is printed")
  }

  test("R7-04: static provenance on CONFIG, REFUSED and DEPENDENCY outcomes too") {
    val loader = Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run)
    // the configuration does not load: the arguments are known, the paths are not
    val (e1, s1, _) = run(loader, e = Map.empty)
    assertEquals(e1, BatchExit.CONFIG)
    assertEquals(s1("provenance")("snapshot").str, "2026-11-01")
    assertEquals(s1("provenance")("runId").str, Run)
    assertEquals(s1("provenance")("inputPath").str, BatchMain.Unresolved)
    assertEquals(s1("provenance")("ruleVersion").str, "storage-loader/10")
    // the ER firewall refusal
    val (e2, s2, _) =
      run(Seq("entity-resolution", "--snapshot", "2026-11-01", "--run-id", "er-run-1"))
    assertEquals(e2, BatchExit.REFUSED)
    assertEquals(s2("provenance")("ruleVersion").str, "services-er-adjudicator/4")
    assertEquals(s2("provenance")("runId").str, "er-run-1")
    staticKeys(s2, "family", "snapshot", "inputPath", "outputPath")
    // ports that cannot be built
    val log = new CapturingLog
    assertEquals(
      BatchMain.run(loader.toVector, env, log, Access.Stub, (_, _) => Left("synthetic")),
      BatchExit.DEPENDENCY
    )
    val s3 = ujson.read(log.all.last)
    assert(s3("provenance")("inputPath").str.contains(Run), s3.toString)
    assertEquals(
      s3("provenance")("outputPath").str,
      s"neptune, dynamodb and s3vectors for run $Run"
    )
    // a usage error before the arguments parse names the family only
    val (_, s4, _) = run(Seq("loader", "--snapshot", "x"))
    assertEquals(s4("provenance").obj.keySet.toSet, Set("family"))
    // a finished run: the reported values replace the static ones, the port counters are added
    val (e5, s5, _) = run(loader)
    assertEquals(e5, BatchExit.REFUSED)
    assertEquals(s5("provenance")("status").str, "REFUSED")
    assertEquals(s5("counters")("portNeptuneLoadsSubmitted").num, 0.0)
  }

  test("R7-04: the counting ports pass every call through and count successes only") {
    val progress = new BatchProgress
    val w = new World
    val listed = new GraphBulkLoader {
      def submit(r: GraphLoadRequest) = Left(StorageError.Transient("submit", "synthetic"))
      def status(id: String) = Left(StorageError.NotFound(id))
      override def listLoads(limit: Int) = Right(Vector("load-2", "load-1").take(limit))
    }
    val p = BatchProgress.counting(
      w.ports()(config, LoaderFamily).toOption.get.copy(bulkLoader = listed),
      progress
    )
    assertEquals(p.bulkLoader.listLoads(5), Right(Vector("load-2", "load-1")))
    assert(p.bulkLoader.submit(null).isLeft)
    w.queue.send(Queue, OutgoingMessage("m", Map.empty)).fold(e => fail(e.message), _ => ())
    val got = p.queue.receive(Queue, 10, 0, 30).toOption.get
    assertEquals(got.size, 1)
    assert(p.queue.delete(Queue, got.head.receiptHandle).isRight)
    assert(p.queue.delete(Queue, "not-a-handle").isLeft)
    val counters = progress.portCounters.toMap
    assertEquals(counters("portNeptuneSubmitsUnknown"), 1.0)
    assertEquals(counters("portNeptuneLoadsSubmitted"), 0.0)
    assertEquals(counters("portMessagesReceived"), 1.0)
    assertEquals(counters("portMessagesDeleted"), 1.0)
    assertEquals(progress.portCounters.map(_._1), BatchProgress.PortCounters)
    // the family's live counters: a throwing reporter gives none, never a failure
    progress.report(() => throw new IllegalStateException("x"))
    assertEquals(progress.familyCounters, Vector.empty)
  }

  test("R7-04: the gated log drops every line after close, so the summary written after is last") {
    val log = new CapturingLog
    val gate = new GatedLog(log)
    gate.line("a")
    gate.close()
    gate.line("b")
    log.line("summary")
    assertEquals(log.all, Vector("a", "summary"))
    assertEquals(gate.droppedLines, 1L)
  }
}
