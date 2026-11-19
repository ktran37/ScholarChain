package org.scholarchain.adversarial.p13b

import java.util.concurrent.atomic.AtomicBoolean

import org.scholarchain.adversarial.p13b.P13bKit.*
import org.scholarchain.rag.worker.EmbeddingJob
import org.scholarchain.services.TestKit.CapturingLog
import org.scholarchain.services.batch.*
import org.scholarchain.services.deployed.Access
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes
import org.scholarchain.storage.aws.LiveClients

/** P13B-B8 item 4: the batch dispatcher `BatchMain` (P13B-B6, B6-REPAIR-01/02, B6-ER-01) with each
  * family on stubbed live ports: `BatchMain.livePorts` with `Access.Stub` builds the real storage
  * `LiveClients` (S3, SQS, S3 Vectors, DynamoDB, Neptune, Secrets Manager SDK clients) and the rag
  * `ModelClients` (Voyage, Anthropic) against 127.0.0.1 stubs, under the loopback guard. Exit codes
  * as B6 documents: 0 OK, 2 USAGE, 3 CONFIG, 4 DEPENDENCY, 5 INCOMPLETE, 6 REFUSED, 7 TIMEOUT, 8
  * INTERNAL. The entity-resolution family's full run (exit 0) is in `P13bErFirewallSpec`.
  */
class P13bBatchDispatchSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  override def beforeAll(): Unit = LoopbackGuard.install()
  override def afterAll(): Unit = LoopbackGuard.uninstall()

  override def afterEach(context: AfterEach): Unit =
    try assertEquals(LoopbackGuard.refused, Vector.empty, "a non-loopback connection was attempted")
    finally LoopbackGuard.clear()

  private val SparkRun = "run-" + "0123456789abcdef" * 2

  private def summaryOf(log: CapturingLog): ujson.Value = {
    val s = log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.objOpt.exists(_.get("event").exists(_.strOpt.contains("batch_run"))))
    assertEquals(s.size, 1, log.all.mkString("\n"))
    assertEquals(log.all.last, ujson.write(s.head), "the summary is the last line")
    s.head
  }

  private def events(log: CapturingLog, name: String): Vector[ujson.Value] =
    log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.objOpt.exists(_.get("event").exists(_.strOpt.contains(name))))

  test("item 4: exit codes are the ones B6 documents") {
    assertEquals(
      BatchExit.values.toVector.map(e => e.toString -> e.code),
      Vector(
        "OK" -> 0,
        "USAGE" -> 2,
        "CONFIG" -> 3,
        "DEPENDENCY" -> 4,
        "INCOMPLETE" -> 5,
        "REFUSED" -> 6,
        "TIMEOUT" -> 7,
        "INTERNAL" -> 8
      )
    )
    assertEquals(BatchMain.families.map(_.name), Vector("loader", "embedding", "entity-resolution"))
  }

  test(
    "item 4: no family, a '-' first argument, an unknown family: exit 2, nothing built (production families)"
  ) {
    val w = new World()
    try {
      val cases = Vector(
        Seq(),
        Seq("-cp", "/tmp/x.jar"),
        Seq("-Xmx8g", "loader"),
        Seq("--max-seconds", "1"),
        Seq("-"),
        Seq("shell"),
        Seq("Loader"),
        Seq("entity-resolution "),
        Seq("loader;embedding"),
        Seq("entity-resolution", "--snapshot", "s"),
        Seq("embedding", "--max-receives", "1", "--max-messages", "1", "--wait-seconds", "21")
      )
      cases.foreach { a =>
        val built = new AtomicBoolean(false)
        val log = new CapturingLog
        val exit = BatchMain.run(
          a.toVector,
          w.batchEnv,
          log,
          Access.Stub,
          ports = (_, _) => { built.set(true); Left("not in this test") }
        )
        val s = summaryOf(log)
        assertEquals(exit, BatchExit.USAGE, a.toString)
        assertEquals(s("exitCode").num.toInt, 2, a.toString)
        assert(!built.get, s"built for $a")
        assert(!log.all.mkString.contains("/tmp/x.jar"), "a value is never echoed")
      }
      // the stubs saw nothing: no client was built, no key read
      assertEquals(w.storage.requests.size + w.anthropic.requests.size + w.voyage.requests.size, 0)
    } finally w.close()
  }

  test("item 4: embedding cannot start without the queue configuration (exit 3, nothing built)") {
    val w = new World()
    try {
      val args =
        Vector("embedding", "--max-receives", "1", "--max-messages", "1", "--wait-seconds", "0")
      for (
        env <- Vector(
          w.batchEnv
            .removed("SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL")
            .removed("SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL"),
          w.batchEnv.removed("SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL"),
          w.batchEnv.removed("SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL")
        )
      ) {
        val log = new CapturingLog
        val exit = BatchMain.run(args, env, log, Access.Stub)
        val s = summaryOf(log)
        assertEquals(exit, BatchExit.CONFIG, s.toString)
        assert(s("detail").str.contains("queues.embedding"), s.toString)
      }
      assertEquals(
        w.storage.requests.size + w.voyage.requests.size,
        0,
        "nothing built, nothing read"
      )
    } finally w.close()
  }

  test("item 4: loader over the stubbed live ports, no Spark run in S3: exit 6 with provenance") {
    val w = new World()
    try {
      val log = new CapturingLog
      val exit = BatchMain.run(
        Vector("loader", "--snapshot", "2026-11-01", "--run-id", SparkRun, "--max-seconds", "120"),
        w.batchEnv,
        log,
        Access.Stub
      )
      val s = summaryOf(log)
      println(s"[P13B-B8] item 4: loader without a Spark run -> ${exit} ${s("detail")}")
      assertEquals(exit, BatchExit.REFUSED, s.toString)
      val p = s("provenance")
      assertEquals(p("family").str, "loader")
      assert(
        p("inputPath").str.startsWith("s3://") && p("inputPath").str.contains(SparkRun),
        p.toString
      )
      assertEquals(p("runId").str, SparkRun)
      assert(p.obj.contains("ruleVersion"), p.toString)
      // the live S3 client asked the stub (loopback only); the keys came from their own references
      assert(w.storage.requests.exists(_.method == "GET"), "the S3 client was not used")
      assert(w.hostsSeen.forall(_.startsWith("127.0.0.1:")), w.hostsSeen.toString)
      assertEquals(w.reads.of(ApiTokenRef), 0L, "no batch family reads the API token")
      StubValues.foreach(v => assert(!log.all.exists(_.contains(v))))
    } finally w.close()
  }

  test(
    "item 4: embedding over the stubbed live ports (SQS, Voyage, S3 Vectors): exit 0, all written"
  ) {
    val w = new World()
    try {
      val model = w.config.models.embeddingModel
      val spec = VectorIndexes
        .definitions(256, DistanceMetric.COSINE)
        .toOption
        .get
        .find(_.id == VectorIndexes.ResearcherProfile)
        .get
      def job(id: String) = EmbeddingJob.of(
        s"job-$id",
        spec.id,
        SparkRun,
        id,
        model,
        s"Researcher profile: Synthetic Person $id. Topics: graph mining.",
        Map(
          "documentType" -> MetadataValue.Str(spec.documentType),
          "runId" -> MetadataValue.Str(SparkRun),
          "summaryId" -> MetadataValue.Str(id),
          "textRef" -> MetadataValue.Str(
            s"s3://t-rag/semantic-context/${spec.id}/$SparkRun/$id.json"
          ),
          "schemaVersion" -> MetadataValue.Str("semantic-context-v1"),
          "sourceDataset" -> MetadataValue.Str("dblp"),
          "sourceVersion" -> MetadataValue.Str("dblp-2026-11"),
          "templateId" -> MetadataValue.Str("researcher-profile"),
          "templateVersion" -> MetadataValue.Num(1)
        )
      )
      // the producer side: three messages through the live SQS client
      val producer = LiveClients.stubbed(w.config).fold(e => fail(e.message), identity)
      try
        Vector("p13b-s1", "p13b-s2", "p13b-s3").foreach(id =>
          producer.queue
            .send(w.queueUrl, EmbeddingJob.message(job(id)))
            .fold(e => fail(e.message), _ => ())
        )
      finally producer.close()
      assertEquals(w.sqsPending, 3)

      val log = new CapturingLog
      val exit = BatchMain.run(
        Vector(
          "embedding",
          "--max-receives",
          "5",
          "--max-messages",
          "10",
          "--wait-seconds",
          "0",
          "--max-seconds",
          "120"
        ),
        w.batchEnv,
        log,
        Access.Stub
      )
      val s = summaryOf(log)
      assertEquals(exit, BatchExit.OK, s.toString)
      assertEquals(s("counters")("written").num, 3.0, s.toString)
      assertEquals(s("counters")("received").num, 3.0, s.toString)
      assertEquals(s("counters")("portMessagesDeleted").num, 3.0, s.toString)
      assertEquals(w.sqsPending, 0, "every handled message was deleted")
      assertEquals(w.vectorsPut.size, 3)
      // model_call lines for Voyage, vector_call lines for get and putBatch; no describe (R5-13)
      val calls = events(log, "model_call")
      assert(calls.nonEmpty && calls.forall(_("provider").str == "voyage"), calls.toString)
      assertEquals(calls.size, w.voyageRequests.size)
      val ops = events(log, "vector_call").map(_("operation").str).toSet
      assert(ops.contains("putBatch") && !ops.contains("describe"), ops.toString)
      assert(w.voyageRequests.forall(_.header("authorization").contains(s"Bearer $VoyageKey")))
      assertEquals(w.anthropicRequests.size, 0)
      assertEquals(w.reads.of(ApiTokenRef), 0L)
      assert(w.hostsSeen.forall(_.startsWith("127.0.0.1:")), w.hostsSeen.toString)
      StubValues.foreach(v => assert(!log.all.exists(_.contains(v))))
      println(
        s"[P13B-B8] item 4: embedding over stubbed SQS/Voyage/S3 Vectors -> exit 0, ${w.vectorsPut.size} vectors put, ${calls.size} Voyage requests"
      )
    } finally w.close()
  }

  test(
    "item 4 (Amendment 1): ER at the deployed model budget refuses --max-seconds 494 (exit 2), 495 passes the check"
  ) {
    val w = new World(requestTimeoutMs = 120000, maxRetries = 2)
    try {
      val firewallAsked = new AtomicBoolean(false)
      val noFirewall = new EntityResolutionJob(() => {
        firewallAsked.set(true); Left("synthetic: no firewall in this test")
      })
      def run(maxSeconds: String) = {
        val log = new CapturingLog
        val exit = BatchMain.run(
          Vector(
            "entity-resolution",
            "--snapshot",
            "2026-11-01",
            "--run-id",
            "run-" + "a" * 32,
            "--max-seconds",
            maxSeconds
          ),
          w.batchEnv,
          log,
          Access.Stub,
          familySet = Vector(LoaderFamily, EmbeddingFamily, noFirewall)
        )
        (exit, summaryOf(log))
      }
      val (e494, s494) = run("494")
      assertEquals(e494, BatchExit.USAGE, s494.toString)
      assert(s494("detail").str.contains("at least 495"), s494.toString)
      assert(!firewallAsked.get, "the argument check comes before the firewall")
      val (e495, s495) = run("495")
      assertEquals(e495, BatchExit.REFUSED, s495.toString)
      assert(firewallAsked.get)
      assertEquals(s495("provenance")("adjudicationCallTimeoutMs").str, "435000", s495.toString)
      assertEquals(
        w.storage.requests.size + w.anthropic.requests.size,
        0,
        "nothing built or called"
      )
    } finally w.close()
  }
}
