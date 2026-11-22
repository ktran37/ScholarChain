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

  /** P15-WO-05 item 4 (b): the loader's rule version is storage's exported `LoaderRuleVersion`
    * (bumped by storage-engineer, P15-WO-04a), in the form `storage-loader/<n>`; no literal is
    * pinned here.
    */
  private def loaderRule(reported: String): Unit = {
    assertEquals(reported, org.scholarchain.storage.load.LoaderRuleVersion)
    assert("^storage-loader/[1-9][0-9]*$".r.matches(reported), reported)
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
    loaderRule(s("provenance")("ruleVersion").str)
    assert(s("provenance")("inputPath").str.contains(Run), s.toString)
    assertEquals(s("provenance")("status").str, "REFUSED")
  }

  private val LoaderBase = Seq("loader", "--snapshot", "2026-11-01", "--run-id", Run)

  test(
    "P15-WO-18 (a, b): --vector-cap passes through; batch_run carries vectorsWithheldByCap and vectorCap"
  ) {
    for (cap <- Vector(1, 1000, 8600, 100000)) {
      val w = new World
      val (exit, s, _) =
        run(LoaderBase ++ Seq("--max-vectors", "50", "--vector-cap", cap.toString), w)
      // the run's manifest is missing: the loader ran (ports built) and refused, as without a cap
      assertEquals(exit, BatchExit.REFUSED, s.toString)
      assert(w.built.get, "the loader ran")
      val counters = s("counters").obj
      assertEquals(counters.get("vectorCap").map(_.num), Some(cap.toDouble), s.toString)
      assertEquals(counters.get("vectorsWithheldByCap").map(_.num), Some(0.0), s.toString)
      loaderRule(s("provenance")("ruleVersion").str)
    }
    // the cap is a total, the --max-vectors budget a per-pass one: neither bounds the other
    // (50 is the least budget, LoadSettings.vectorBatchSize)
    val (exit, s, _) = run(LoaderBase ++ Seq("--vector-cap", "100000", "--max-vectors", "50"))
    assertEquals(exit, BatchExit.REFUSED, s.toString)
    assertEquals(s("counters")("vectorCap").num, 100000.0)
  }

  test("P15-WO-18 (a): --vector-cap outside 1..100000, not an integer, or repeated is refused") {
    val bad = Vector(
      Seq("--vector-cap", "0"),
      Seq("--vector-cap", "-1"),
      Seq("--vector-cap", "100001"),
      Seq("--vector-cap", "1e3"),
      Seq("--vector-cap", "x"),
      Seq("--vector-cap", ""),
      Seq("--vector-cap", "99999999999999999999"),
      Seq("--vector-cap"),
      Seq("--vector-cap", "5", "--vector-cap", "5")
    )
    bad.foreach { extra =>
      val w = new World
      val (exit, s, log) = run(LoaderBase ++ extra, w)
      assertEquals(exit, BatchExit.USAGE, extra.toString)
      assertEquals(s("outcome").str, "USAGE")
      assert(!w.built.get, s"nothing is built: $extra")
      assert(!s.obj.contains("counters") || !s("counters").obj.contains("vectorCap"), s.toString)
      assert(!log.all.mkString.contains("99999999999999999999"), "a value is never echoed")
    }
    assert(
      run(LoaderBase ++ Seq("--vector-cap", "0"))._2("detail").str.contains("1..100000"),
      "the refusal names the range"
    )
  }

  test(
    "P15-WO-18 (b): without --vector-cap the loader is unchanged; vectorCap is absent, never 0"
  ) {
    val w = new World
    val (exit, s, _) = run(LoaderBase ++ Seq("--max-vectors", "50"), w)
    assertEquals(exit, BatchExit.REFUSED, s.toString)
    val counters = s("counters").obj
    assert(!counters.contains("vectorCap"), s.toString)
    assertEquals(counters.get("vectorsWithheldByCap").map(_.num), Some(0.0), s.toString)
    loaderRule(s("provenance")("ruleVersion").str)
    assertEquals(s("provenance")("status").str, "REFUSED")
  }

  test("P15-WO-18 (a): the parsed --vector-cap is LoadSettings.vectorCap; no flag is None") {
    def settings(extra: String*) =
      BatchMain
        .parse(LoaderFamily.args, (LoaderBase.tail ++ extra).toVector)
        .flatMap(a => LoaderFamily.settingsOf(config, a, "batch-loader-test"))
        .fold(why => fail(why), identity)
    val capped = settings("--max-vectors", "2000", "--vector-cap", "1000")
    assertEquals(capped.vectorCap, Some(1000))
    assertEquals(capped.maxVectorsPerLoad, 2000)
    val plain = settings()
    assertEquals(plain.vectorCap, None)
    assertEquals(plain.maxVectorsPerLoad, 10000, "the --max-vectors default is unchanged")
    // no default for --vector-cap: the parsed arguments carry no key without the flag
    assert(
      !BatchMain
        .parse(LoaderFamily.args, LoaderBase.tail.toVector)
        .toOption
        .get
        .contains(
          "--vector-cap"
        )
    )
    assertEquals(
      LoaderFamily.args.find(_.name == "--vector-cap").map(a => (a.required, a.range, a.default)),
      Some((false, Some((1L, 100000L)), None))
    )
  }

  test("P15-WO-18 (b): countersOf reads the cap counters of the load report") {
    import org.scholarchain.storage.load as sl
    def entry(name: String, cap: Option[sl.VectorCapCounters]) =
      sl.EntryReport("s3vectors", name, "jsonl", "v1", sl.EntryStatus.LOADED, vectorCap = cap)
    def report(entries: Vector[sl.EntryReport]) =
      sl.LoadReport(
        Run,
        sl.RunStatus.COMPLETED,
        "dblp",
        "dblp-2026-11",
        "s3://in",
        "a",
        "b",
        sl.LoaderRuleVersion,
        1L,
        entries,
        Vector.empty,
        Vector.empty,
        None
      )
    val capCounters = sl.VectorCapCounters(10, "vector-cap-v1", 17L, 10L, 7L, 9L, Some("s3://w"))
    val capped = LoaderFamily
      .countersOf(
        report(Vector(entry("graph", None), entry("profiles", Some(capCounters)))),
        Some(10)
      )
      .toMap
    assertEquals(capped.get("vectorsWithheldByCap"), Some(7.0))
    assertEquals(capped.get("vectorCap"), Some(10.0))
    assertEquals(capped.get("entries"), Some(2.0))
    assertEquals(capped.get("entriesLOADED"), Some(2.0))
    val plain = LoaderFamily.countersOf(report(Vector(entry("graph", None))), None).toMap
    assertEquals(plain.get("vectorsWithheldByCap"), Some(0.0))
    assertEquals(plain.get("vectorCap"), None, "no cap is absent, never 0")
    assertEquals(
      plain.keySet,
      Set(
        "entries",
        "neptuneLoads",
        "rejectionObjects",
        "attempt",
        "vectorsWithheldByCap",
        "entriesLOADED"
      )
    )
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
    loaderRule(s1("provenance")("ruleVersion").str)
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

  // ---- P15-WO-05 ------------------------------------------------------------------------------

  /** A document embedder that counts its single and batch calls. */
  private final class CountingEmbedder extends Embedder with BatchEmbedder {
    val singles = new java.util.concurrent.atomic.AtomicInteger(0)
    val batches = new java.util.concurrent.atomic.AtomicInteger(0)
    val modelId: String = local.modelId
    val dimension: Int = 256
    def embed(t: String) = { singles.incrementAndGet(); local.embed(t) }
    def embedBatch(ts: Vector[String]) = {
      batches.incrementAndGet(); BatchEmbedder.sequential(local).embedBatch(ts)
    }
  }

  test(
    "P15-WO-05 item 2: the loader composition sends embedAll through the batch embedder (one embedBatch per call)"
  ) {
    val counting = new CountingEmbedder
    val w = new World
    val ports = w.ports()(config, LoaderFamily).toOption.get.copy(documentEmbedder = Some(counting))
    val in = LoaderFamily.loadInputs(ports)
    val e = in.embedder.getOrElse(fail("the loader has no embedder"))
    val texts = Vector("graph retrieval", "author identity", "coauthor network")
    val out = e.embedAll(texts)
    assertEquals(counting.batches.get, 1, "one batch request for the three texts")
    assertEquals(counting.singles.get, 0, "no one-text request")
    assertEquals(out, texts.map(t => local.embed(t)), "the same vectors, in input order")
    assertEquals(e.modelId, local.modelId)
    assertEquals(e.dimension, 256)
    assertEquals(in.renderer, Some(org.scholarchain.rag.embedding.TemplateRenderer))
    // no document embedder: none is invented
    assertEquals(LoaderFamily.loadInputs(ports.copy(documentEmbedder = None)).embedder, None)
  }

  /** A single-thread pool that records the lifecycle calls made on it. */
  private final class RecordingPool extends java.util.concurrent.AbstractExecutorService {
    private val inner = java.util.concurrent.Executors.newSingleThreadExecutor { r =>
      val t = new Thread(r, "recording-pool"); t.setDaemon(true); t
    }
    val calls = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    def execute(r: Runnable): Unit = inner.execute(r)
    def shutdown(): Unit = { calls.add("shutdown"); inner.shutdown() }
    def shutdownNow(): java.util.List[Runnable] = { calls.add("shutdownNow"); inner.shutdownNow() }
    def isShutdown: Boolean = inner.isShutdown
    def isTerminated: Boolean = inner.isTerminated
    def awaitTermination(t: Long, u: java.util.concurrent.TimeUnit): Boolean = {
      calls.add("awaitTermination"); inner.awaitTermination(t, u)
    }
  }

  /** A run that blocks until it is interrupted, then "releases" for `releaseMs`, counting every
    * interrupt it gets while releasing (the loader's lease release, P15-WO-04).
    */
  private final class ReleasingRun(releaseMs: Long) {
    val started = new java.util.concurrent.CountDownLatch(1)
    val released = new AtomicBoolean(false)
    val interruptsWhileReleasing = new java.util.concurrent.atomic.AtomicInteger(0)
    // System.nanoTime of the start of the release and of the first interrupt during it (0: none)
    val releaseStartNanos = new java.util.concurrent.atomic.AtomicLong(0L)
    val firstInterruptNanos = new java.util.concurrent.atomic.AtomicLong(0L)
    def body(): Unit = {
      started.countDown()
      try Thread.sleep(60000)
      catch { case _: InterruptedException => () }
      releaseStartNanos.set(System.nanoTime())
      val end = System.nanoTime() + releaseMs * 1000000L
      while (System.nanoTime() < end)
        try Thread.sleep(math.max(1L, (end - System.nanoTime()) / 1000000L))
        catch {
          case _: InterruptedException =>
            firstInterruptNanos.compareAndSet(0L, System.nanoTime())
            interruptsWhileReleasing.incrementAndGet()
        }
      released.set(true)
    }

    /** Milliseconds from the start of the release to its first interrupt. */
    def msToSecondInterrupt: Long =
      (firstInterruptNanos.get - releaseStartNanos.get) / 1000000L
  }

  test(
    "P15-WO-05a item 3: a release longer than stopWaitMs gets the whole window; shutdownNow interrupts it only after the window"
  ) {
    val pool = new RecordingPool
    val releasing = new ReleasingRun(releaseMs = 3000)
    val task: Runnable = () => releasing.body()
    val fut = pool.submit(task)
    assert(releasing.started.await(5, java.util.concurrent.TimeUnit.SECONDS), "the run started")
    fut.cancel(true) // the dispatcher's one interrupt
    val t0 = System.nanoTime()
    val stopped = BatchMain.stopFamily(pool, 300)
    val waitedMs = (System.nanoTime() - t0) / 1000000L
    assert(!stopped, "the release outlives the window")
    assert(waitedMs >= 300, s"the whole window was waited: $waitedMs ms")
    assert(!releasing.released.get, "still releasing")
    assertEquals(releasing.interruptsWhileReleasing.get, 0, "no interrupt inside the window")
    assertEquals(pool.calls.toArray.toVector, Vector[AnyRef]("shutdown", "awaitTermination"))
    // the caller's `finally` (BatchMain.execute): the second interrupt, after the window
    pool.shutdownNow()
    assert(waitFor(5000)(releasing.interruptsWhileReleasing.get == 1), "interrupted once more")
    assert(releasing.msToSecondInterrupt >= 250, s"${releasing.msToSecondInterrupt} ms")
    assertEquals(
      pool.calls.toArray.toVector,
      Vector[AnyRef]("shutdown", "awaitTermination", "shutdownNow")
    )
  }

  test(
    "P15-WO-05a item 3: a --max-seconds timeout whose release outlives stopWaitMs is TIMEOUT with familyThreadStopped 0; the second interrupt comes after the window"
  ) {
    val releasing = new ReleasingRun(releaseMs = 3000)
    val family = new BatchFamily {
      val name = "loader"
      val args = Vector(BatchArgs.MaxSeconds)
      def needsModels = false
      def configProblems(c: ScholarChainConfig) = Vector.empty
      def staticProvenance(c: Option[ScholarChainConfig], a: Map[String, String]) =
        Vector("ruleVersion" -> "test-release/1")
      def run(
          c: ScholarChainConfig,
          a: Map[String, String],
          p: BatchPorts,
          l: org.scholarchain.services.app.LogSink,
          pr: BatchProgress
      ): FamilyResult = {
        releasing.body()
        FamilyResult(BatchExit.INCOMPLETE, Vector.empty, Vector.empty, Some("released"))
      }
    }
    val w = new World
    val log = new CapturingLog
    val t0 = System.nanoTime()
    val exit = BatchMain.run(
      Vector("loader", "--max-seconds", "1"),
      env,
      log,
      Access.Stub,
      w.ports(),
      stopWaitMs = 300,
      familySet = Vector(family, EmbeddingFamily, erNoFirewall)
    )
    val ms = (System.nanoTime() - t0) / 1000000L
    val s = ujson.read(log.all.last)
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    assertEquals(s("counters")("familyThreadStopped").num, 0.0, s.toString)
    assert(s("detail").str.contains("had not stopped after 300 ms"), s.toString)
    assert(ms < 3000, s"bounded by --max-seconds plus stopWaitMs, not the release: $ms ms")
    assert(!releasing.released.get, "the summary did not wait for the release")
    assert(waitFor(5000)(releasing.interruptsWhileReleasing.get == 1), "interrupted once more")
    assert(releasing.msToSecondInterrupt >= 250, s"${releasing.msToSecondInterrupt} ms")
    assert(waitFor(5000)(releasing.released.get), "the release still finishes")
    assertEquals(log.all.last, ujson.write(s), "nothing is logged after the summary")
  }

  test(
    "P15-WO-05 item 4 (c): stopFamily sends no second interrupt; the interrupted run gets the whole window"
  ) {
    val pool = new RecordingPool
    val releasing = new ReleasingRun(releaseMs = 300)
    val task: Runnable = () => releasing.body()
    val fut = pool.submit(task)
    assert(releasing.started.await(5, java.util.concurrent.TimeUnit.SECONDS), "the run started")
    fut.cancel(true) // the dispatcher's one interrupt
    val stopped = BatchMain.stopFamily(pool, 5000)
    assert(stopped, "the run stopped inside the window")
    assert(releasing.released.get, "the release finished")
    assertEquals(releasing.interruptsWhileReleasing.get, 0, "no interrupt during the release")
    assertEquals(pool.calls.toArray.toVector, Vector[AnyRef]("shutdown", "awaitTermination"))
  }

  test(
    "P15-WO-05 item 4 (c): a --max-seconds timeout interrupts the run once; its release completes in StopWaitMs"
  ) {
    val releasing = new ReleasingRun(releaseMs = 400)
    val family = new BatchFamily {
      val name = "loader"
      val args = Vector(BatchArgs.MaxSeconds)
      def needsModels = false
      def configProblems(c: ScholarChainConfig) = Vector.empty
      def staticProvenance(c: Option[ScholarChainConfig], a: Map[String, String]) =
        Vector("ruleVersion" -> "test-release/1")
      def run(
          c: ScholarChainConfig,
          a: Map[String, String],
          p: BatchPorts,
          l: org.scholarchain.services.app.LogSink,
          pr: BatchProgress
      ): FamilyResult = {
        releasing.body()
        FamilyResult(BatchExit.INCOMPLETE, Vector.empty, Vector.empty, Some("released"))
      }
    }
    val w = new World
    val log = new CapturingLog
    val exit = BatchMain.run(
      Vector("loader", "--max-seconds", "1"),
      env,
      log,
      Access.Stub,
      w.ports(),
      stopWaitMs = 5000,
      familySet = Vector(family, EmbeddingFamily, erNoFirewall)
    )
    val s = ujson.read(log.all.last)
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    assertEquals(s("counters")("familyThreadStopped").num, 1.0, s.toString)
    assert(releasing.released.get, "the release finished before the summary")
    assertEquals(
      releasing.interruptsWhileReleasing.get,
      0,
      "no second interrupt during the release"
    )
  }

  // ---- P15-WO-49 (review P15-WO-48 finding 2, condition C2) ------------------------------------
  //
  // The loader's `neptune_load_failed` lines (storage `LoadEvents`, P15-WO-48) go through the run's
  // gated log, as `model_call` and `vector_call` lines do, so the one `batch_run` summary stays the
  // last line. Before P15-WO-49 `LoaderFamily.run` built the `RunLoader` without the log and the
  // line went to standard error directly, outside the gate: test 1 saw no event on the log and test
  // 2 counted no dropped line. Fakes only (in-memory stores and a fake bulk loader over the Phase 7
  // sample run, storage's fixture read in place); no AWS call.

  /** The Phase 7 sample run (P7-WO-02b), storage's loader fixture, read in place (read only; tests
    * run with the module directory as working directory, `TestKit.moduleFile`).
    */
  private val SampleRun = "run-9e35908d2405e70f02d7e11b7fb56137"
  private val SampleSnapshot = "snapshot-2026-11-05"
  private val SampleDir = s"../storage/src/test/resources/fixtures/p7-wo-02b/$SampleRun"

  private lazy val sampleFiles: Map[String, Array[Byte]] = {
    import scala.jdk.CollectionConverters.*
    val root = TestKit.moduleFile(SampleDir)
    val walk = java.nio.file.Files.walk(root)
    try
      walk
        .iterator()
        .asScala
        .filter(java.nio.file.Files.isRegularFile(_))
        .map(p =>
          root.relativize(p).toString.replace('\\', '/') -> java.nio.file.Files.readAllBytes(p)
        )
        .toMap
    finally walk.close()
  }

  /** An object store holding the sample run under the configured run folder, with Spark's hidden
    * `.crc` marker next to every part file and `_SUCCESS` (the fixture copy leaves them out).
    */
  private def sampleObjects(): MemoryObjectStore = {
    val store = new MemoryObjectStore
    val root = org.scholarchain.storage.api.schema.S3Layout
      .sparkRun(config.storage, SampleSnapshot, SampleRun)
      .fold(e => fail(e.message), identity)
    def put(key: String, b: Array[Byte]): Unit = {
      val k = ObjectKey.of(root.bucket, key).fold(e => fail(e.message), identity)
      store
        .putIfAbsent(
          k,
          b,
          ObjectMeta(org.scholarchain.storage.load.RunFiles.sha256(b), b.length.toLong)
        )
        .fold(e => fail(e.message), _ => ())
    }
    assert(sampleFiles.contains("_load-manifest.json"), s"the sample run is at $SampleDir")
    sampleFiles.foreach { (rel, b) =>
      put(root.key + rel, b)
      val slash = rel.lastIndexOf('/')
      if (slash > 0)
        put(
          root.key + rel.substring(0, slash + 1) + "." + rel.substring(slash + 1) + ".crc",
          Array[Byte](1, 2, 3, 4, 5, 6, 7, 8)
        )
    }
    store
  }

  /** A bulk loader whose first load (`load-0001`, the nodes set) is FAILED and every later one
    * COMPLETED, so the loader records one failure and resubmits it once with RESUME.
    */
  private final class FirstLoadFails extends GraphBulkLoader {
    private var requests = Vector.empty[GraphLoadRequest]
    private def id(i: Int) = f"load-${i + 1}%04d"
    def submitted: Vector[GraphLoadRequest] = synchronized(requests)
    def submit(r: GraphLoadRequest) = synchronized {
      requests :+= r; Right(id(requests.size - 1))
    }
    def status(loadId: String) = synchronized {
      requests.indices.find(id(_) == loadId) match {
        case None    => Left(StorageError.NotFound(loadId))
        case Some(0) =>
          Right(
            GraphLoadStatus(
              loadId,
              GraphLoadState.FAILED,
              0L,
              Vector("LOAD_FAILED"),
              Some(requests(0).source)
            )
          )
        case Some(i) =>
          Right(
            GraphLoadStatus(
              loadId,
              GraphLoadState.COMPLETED,
              1L,
              Vector.empty,
              Some(requests(i).source)
            )
          )
      }
    }
    override def listLoads(limit: Int) =
      synchronized(Right(requests.indices.reverse.map(id).toVector.take(limit)))
  }

  /** A key-value store that holds the put of a `neptune-failure#` RunLedger step (P15-WO-48's
    * create-only failure record, written inside the loader's `failed()`) until `release` is set,
    * ignoring interrupts: the loader thread outlives the dispatcher's bounded wait, as in the
    * finding's scenario (a DynamoDB put blocked past `StopWaitMs`).
    */
  private final class HoldFailureStep(inner: KeyValueStore) extends KeyValueStore {
    val reached = new java.util.concurrent.CountDownLatch(1)
    val release = new AtomicBoolean(false)
    val written = new AtomicBoolean(false)
    private def isFailureStep(i: Item) =
      i.string("step")
        .exists(_.startsWith(org.scholarchain.storage.load.RunLedger.NeptuneFailurePrefix))
    def put(t: String, i: Item, c: PutCondition) =
      if (!isFailureStep(i)) inner.put(t, i, c)
      else {
        reached.countDown()
        while (!release.get)
          try Thread.sleep(20)
          catch { case _: InterruptedException => () }
        val r = inner.put(t, i, c)
        if (r.isRight) written.set(true)
        r
      }
    def get(t: String, k: ItemKey) = inner.get(t, k)
    def batchGet(t: String, ks: Vector[ItemKey]) = inner.batchGet(t, ks)
    def batchPut(t: String, is: Vector[Item]) = inner.batchPut(t, is)
    def query(
        t: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = inner.query(t, partition, sortPrefix, limit, startAfter)
  }

  private val SampleLoader =
    Vector("loader", "--snapshot", SampleSnapshot, "--run-id", SampleRun)

  /** The test's ports over `kv` and `graph`; the run's `GatedLog` is kept in `gate`. */
  private def samplePorts(
      w: World,
      objects: ObjectStore,
      kv: KeyValueStore,
      graph: GraphBulkLoader,
      gate: java.util.concurrent.atomic.AtomicReference[GatedLog]
  ): (ScholarChainConfig, BatchFamily, org.scholarchain.services.app.LogSink) => Either[
    String,
    BatchPorts
  ] = (_, _, l) => {
    l match {
      case g: GatedLog => gate.set(g)
      case _           => ()
    }
    Right(BatchPorts(objects, kv, w.vectors, graph, w.queue, Some(embedder)))
  }

  private def eventOf(line: String): Option[String] =
    scala.util.Try(ujson.read(line)).toOption.flatMap(_.objOpt).flatMap(_.get("event")).map(_.str)

  test(
    "P15-WO-49: a neptune_load_failed line goes through the run's log, before the one batch_run line"
  ) {
    val w = new World
    val graph = new FirstLoadFails
    val gate = new java.util.concurrent.atomic.AtomicReference[GatedLog]()
    val log = new CapturingLog
    val exit = BatchMain.run(
      SampleLoader,
      env,
      log,
      Access.Stub,
      familySet = Vector(LoaderFamily, EmbeddingFamily, erNoFirewall),
      gatedPorts = samplePorts(w, sampleObjects(), new MemoryKeyValueStore(w.tables), graph, gate)
    )
    val lines = log.all
    val events = lines.map(eventOf)
    val failed = events.indices.filter(events(_).contains("neptune_load_failed"))
    val runs = events.indices.filter(events(_).contains("batch_run"))
    assertEquals(failed.size, 1, lines.mkString("\n"))
    assertEquals(runs, Vector(lines.size - 1), "one batch_run, the last line")
    assert(failed.head < runs.head, "the event comes before the summary")
    val e = ujson.read(lines(failed.head))
    assertEquals(e("runId").str, SampleRun)
    assertEquals((e("kind").str, e("loadId").str), ("nodes", "load-0001"))
    assertEquals(e("ledgerStep").str, "neptune-failure#nodes#load-0001")
    assertEquals(e("recorded").bool, true)
    assertEquals(e("nextAction").str, "RESUBMIT_RESUME")
    assertEquals(e("ruleVersion").str, org.scholarchain.storage.load.LoaderRuleVersion)
    assertEquals(
      graph.submitted.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW),
      "the failed nodes load is resubmitted once"
    )
    assertEquals(gate.get.droppedLines, 0L, "nothing is dropped on the normal path")
    val s = ujson.read(lines.last)
    assertEquals(s("provenance")("runId").str, SampleRun)
    assertEquals(s("counters")("portNeptuneLoadsSubmitted").num, 3.0, s.toString)
    println(
      s"P15-WO-49 PROVENANCE test=event-before-summary source=dblp-derived Phase 7 sample run " +
        s"$SampleRun input=$SampleDir rule=${org.scholarchain.storage.load.LoaderRuleVersion} " +
        s"code=${BatchMain.CodeVersion} output=in-memory fakes only counters=lines=${lines.size} " +
        s"events=${failed.size} submits=${graph.submitted.size} dropped=${gate.get.droppedLines} " +
        s"exit=${exit.code}"
    )
  }

  test(
    "P15-WO-49: a neptune_load_failed line after the gate is closed is dropped and counted; batch_run stays last"
  ) {
    val w = new World
    val graph = new FirstLoadFails
    val kv = new HoldFailureStep(new MemoryKeyValueStore(w.tables))
    val objects = sampleObjects()
    val gate = new java.util.concurrent.atomic.AtomicReference[GatedLog]()
    val log = new CapturingLog
    val exit = new java.util.concurrent.atomic.AtomicReference[BatchExit]()
    // the dispatcher runs on its own thread so the test can stop it while the loader thread is
    // held in the failure step's put: interrupting the dispatcher ends the run (exit 8) through the
    // same bounded wait, gate close and summary as a --max-seconds timeout, at a known point
    val dispatcher = new Thread(
      () =>
        exit.set(
          BatchMain.run(
            SampleLoader,
            env,
            log,
            Access.Stub,
            stopWaitMs = 200,
            familySet = Vector(LoaderFamily, EmbeddingFamily, erNoFirewall),
            gatedPorts = samplePorts(w, objects, kv, graph, gate)
          )
        ),
      "p15-wo-49-dispatcher"
    )
    try {
      dispatcher.start()
      assert(
        kv.reached.await(30, java.util.concurrent.TimeUnit.SECONDS),
        s"the loader reached the failure step's put (dispatcher alive ${dispatcher.isAlive}, " +
          s"submits ${graph.submitted.size}): ${log.all.mkString("\n")}"
      )
      dispatcher.interrupt()
      dispatcher.join(30000)
      assert(!dispatcher.isAlive, "the dispatcher returned")
      assertEquals(exit.get, BatchExit.INTERNAL)
      val atSummary = log.all
      val s = ujson.read(atSummary.last)
      assertEquals(s("event").str, "batch_run")
      assertEquals(s("counters")("familyThreadStopped").num, 0.0, "the loader thread outlived it")
      assertEquals(gate.get.droppedLines, 0L)
      // the loader thread goes on: the failure step is written and its event line is refused
      kv.release.set(true)
      assert(waitFor(20000)(gate.get.droppedLines >= 1L), "the late event reached the gate")
      assert(kv.written.get, "the failure step was written")
      assertEquals(gate.get.droppedLines, 1L)
      val after = log.all
      assertEquals(after, atSummary, "nothing is logged after the summary")
      assertEquals(after.map(eventOf).count(_.contains("batch_run")), 1)
      assertEquals(after.map(eventOf).count(_.contains("neptune_load_failed")), 0)
      assertEquals(eventOf(after.last), Some("batch_run"))
      println(
        s"P15-WO-49 PROVENANCE test=late-event-dropped source=dblp-derived Phase 7 sample run " +
          s"$SampleRun input=$SampleDir rule=${org.scholarchain.storage.load.LoaderRuleVersion} " +
          s"code=${BatchMain.CodeVersion} output=in-memory fakes only counters=lines=${after.size} " +
          s"dropped=${gate.get.droppedLines} exit=${exit.get.code}"
      )
    } finally {
      kv.release.set(true)
      dispatcher.interrupt()
    }
  }
}
