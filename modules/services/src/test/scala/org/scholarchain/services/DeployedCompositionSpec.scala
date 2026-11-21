package org.scholarchain.services

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.*
import org.scholarchain.rag.clients.ModelCallSink
import org.scholarchain.services.DeployedStubs.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.{QueryService, ServiceSettings}
import org.scholarchain.services.auth.{Credential, TokenSource}
import org.scholarchain.services.deployed.*
import org.scholarchain.storage.api.{ItemPutOutcome, StorageError}
import org.scholarchain.storage.api.schema.{EvidenceLookupRecord, Tables}
import org.scholarchain.storage.aws.LiveClients

/** P13B-B6 items 2, 5 and 7, and review findings P13B-R2-05 (a) (b), R5-12, R6-03 and R6-05: the
  * deployed composition over the live adapters, against local stubs only (127.0.0.1; no AWS,
  * Anthropic or Voyage call).
  */
class DeployedCompositionSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  /** A deployed configuration with the deployment shape (no overrides, default base URLs). */
  private def deployedShape: ScholarChainConfig = {
    val c = DeployedStubs.config("http://127.0.0.1:1", "x", "x")
    c.copy(
      awsEndpoints = AwsEndpointsConfig(),
      models = c.models.copy(
        anthropic = AnthropicModelConfig(),
        voyage = VoyageModelConfig()
      )
    )
  }

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  private def render(kind: FieldKind, v: ujson.Value): String = (kind, v) match {
    case (FieldKind.Windows, ujson.Arr(ws)) =>
      ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
    case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
      ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
    case (_, ujson.Str(s)) => s
    case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
    case (_, other)        => ujson.write(other)
  }

  /** The `SCHOLARCHAIN_*` environment of a configuration (every set field). */
  private def envOf(c: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(c))
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(tree, f.path).filter(_ != ujson.Null).map(v => f.envName -> render(f.kind, v))
      )
      .toMap + ("SCHOLARCHAIN_SERVICES_MODE" -> "deployed") + ("SCHOLARCHAIN_SERVICES_PORT" -> "0")
  }

  test(
    "refusals (R2-05 b, R5-12): every awsEndpoints override, a non-default base URL, a localhost queue"
  ) {
    assertEquals(DeployedRules.problems(deployedShape), Vector.empty)
    val url = "http://127.0.0.1:4566"
    val fields = AwsEndpointsConfig().byFieldName.map(_._1)
    fields.foreach { f =>
      val e = f match {
        case "s3"             => AwsEndpointsConfig(s3 = Some(url))
        case "dynamoDb"       => AwsEndpointsConfig(dynamoDb = Some(url))
        case "s3Vectors"      => AwsEndpointsConfig(s3Vectors = Some(url))
        case "neptuneData"    => AwsEndpointsConfig(neptuneData = Some(url))
        case "sqs"            => AwsEndpointsConfig(sqs = Some(url))
        case "secretsManager" => AwsEndpointsConfig(secretsManager = Some(url))
        case _ => AwsEndpointsConfig(bedrockRuntime = Some("https://bedrock.example.invalid"))
      }
      val p = DeployedRules.problems(deployedShape.copy(awsEndpoints = e))
      assert(p.exists(_.startsWith(s"awsEndpoints.$f must not be set")), p.toString)
      assert(!p.mkString.contains("4566") && !p.mkString.contains("example.invalid"), p.toString)
    }
    for (
      u <- Vector("http://api.anthropic.com", "https://proxy.example.invalid", "http://127.0.0.1:9")
    ) {
      val c = deployedShape
      val a = DeployedRules.problems(
        c.copy(models = c.models.copy(anthropic = AnthropicModelConfig(baseUrl = u)))
      )
      assert(a.exists(_.startsWith("models.anthropic.baseUrl")), a.toString)
      val v = DeployedRules.problems(
        c.copy(models = c.models.copy(voyage = VoyageModelConfig(baseUrl = u)))
      )
      assert(v.exists(_.startsWith("models.voyage.baseUrl")), v.toString)
      val text = (a ++ v).mkString
      assert(!text.contains("example.invalid") && !text.contains("127.0.0.1"), text)
    }
    for (q <- Vector("http://localhost:4566/000000000000/q", "https://127.0.0.1/000000000000/q")) {
      val p = DeployedRules.problems(deployedShape.copy(queues = QueuesConfig(Some(q), None)))
      assertEquals(
        p,
        Vector("queues.embeddingQueueUrl must not be an http:// or localhost URL in deployed mode")
      )
    }
    val sqs = "https://sqs.eu-west-1.amazonaws.com/000000000000/q"
    assertEquals(
      DeployedRules.problems(deployedShape.copy(queues = QueuesConfig(Some(sqs), None))),
      Vector.empty
    )
  }

  test("service needs: a live LLM and Voyage, the API token reference and both runtime tables") {
    val p = DeployedRules.serviceProblems(TestKit.config)
    assertEquals(p.size, 4, p.toString)
    assertEquals(DeployedRules.serviceProblems(deployedShape), Vector.empty)
    val bedrock =
      deployedShape.copy(models = deployedShape.models.copy(llmProvider = ModelsConfig.Bedrock))
    assertEquals(DeployedRules.serviceProblems(bedrock), Vector.empty)
  }

  test(
    "Startup deployed: refusals name the key, never the value; a valid env stops at the test-framework guard"
  ) {
    val env = envOf(deployedShape)
    val log = new CapturingLog
    val valid = Startup.compose(env, log)
    assert(valid.left.exists(_.contains("test framework")), valid.left.toString)
    val cases = Vector(
      env + ("SCHOLARCHAIN_AWS_ENDPOINTS_S3" -> "http://127.0.0.1:4566") -> "awsEndpoints.s3 must not be set",
      env + ("SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL" -> "https://proxy.example.invalid") -> "models.anthropic.baseUrl",
      env ++ Map(
        "SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL" -> "http://localhost:4566/000000000000/q",
        "SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL" -> "http://localhost:4566/000000000000/d"
      ) -> "queues.embeddingQueueUrl must not be",
      env.removed("SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID") -> "secrets.apiTokenSecretId",
      env + ("SCHOLARCHAIN_MODELS_LLM_PROVIDER" -> "local") -> "deployed mode needs models.llmProvider",
      env.removed("SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB") -> "dynamoDb.queryJob",
      env.removed("SCHOLARCHAIN_NEPTUNE_ENDPOINT") -> "configuration invalid: neptune.endpoint"
    )
    cases.foreach { (e, expected) =>
      Startup.compose(e, log) match {
        case Right((rt, _, _, _)) => rt.stop(); fail(s"composed: $expected")
        case Left(why)            =>
          assert(why.contains(expected), s"$expected: $why")
          assert(!why.contains("4566") && !why.contains("example.invalid"), why)
          assert(!why.contains(ApiTokenSecretId) && !why.contains(AnthropicSecretId), why)
      }
    }
    // the provider switches default to anthropic and voyage in deployed mode only
    val defaulted = DeployedRules.withServiceProviderDefaults(
      env
        .removed("SCHOLARCHAIN_MODELS_LLM_PROVIDER")
        .removed("SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER")
    )
    assertEquals(defaulted.get("SCHOLARCHAIN_MODELS_LLM_PROVIDER"), Some("anthropic"))
    assertEquals(defaulted.get("SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER"), Some("voyage"))
    val stillLocal = DeployedRules.withServiceProviderDefaults(
      Map("SCHOLARCHAIN_MODELS_LLM_PROVIDER" -> "bedrock")
    )
    assertEquals(stillLocal.get("SCHOLARCHAIN_MODELS_LLM_PROVIDER"), Some("bedrock"))
    assert(
      Startup
        .compose(env.removed("SCHOLARCHAIN_MODELS_LLM_PROVIDER"), log)
        .left
        .exists(_.contains("test framework")),
      "an unset provider in deployed mode is anthropic (the composition gets as far as the clients)"
    )
    assert(
      log.all.forall(l => !l.contains(ApiToken) && !l.contains(AnthropicKey)),
      log.all.mkString("\n")
    )
  }

  test(
    "end to end through the live adapters: /v1/query answers with evidence, audited v2 (R6-03)"
  ) {
    val w = new World()
    val log = new CapturingLog
    try {
      val rt = DeployedComposition.compose(w.config, Access.Stub, log).fold(e => fail(e), identity)
      assert(rt.isLive)
      val s = new Running(rt, log)
      try {
        val ready = s.get("/readyz", token = None)
        assertEquals(ready.status, 200, ready.body)
        val names = ready.json("checks").arr.map(_("name").str).toSet
        assert(
          Set("token-source", "workers", "storage-clients", "model-clients").subsetOf(names),
          names.toString
        )
        assert(!names.contains("store-capacity") && !names.contains("runtime-data"), names.toString)

        assertEquals(
          s.query(BryantMetrics).status,
          401,
          "the fixture token is not the deployed token"
        )
        val r = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken))
        assertEquals(r.status, 200, r.body)
        assert(r.json("claims").arr.nonEmpty, r.body)
        assert(r.json("claims").arr.exists(_("evidenceIds").arr.nonEmpty), r.body)
        assert(r.json("answer")("summary").str.contains("Randal E. Bryant has"), r.body)
        assert(r.json("links").obj.contains("evidence"), r.body)
        val ev = s.get(r.json("links")("evidence").str, token = Some(ApiToken))
        assertEquals(ev.status, 200, ev.body)

        // the audit went through DynamoDB (the stub) and names the live client (R6-03)
        val sessions = w.tables.of(Tables.QuerySession).toOption.get
        val audits = w.memory.items(sessions).flatMap(_.string(Tables.Record))
        assert(audits.nonEmpty)
        val audit = ujson.read(audits.head)
        assertEquals(audit("schemaVersion").str, "rag-query-audit-v2", audits.head.take(400))
        assertEquals(audit("client")("provider").str, "anthropic")
        // the job went through DynamoDB as well
        assert(w.memory.size("scholarchain-local-query-job") >= 1)
        // P15-WO-05a item 4: the shared evidence lookups went through DynamoDB (PutItem with the
        // IfAbsentEqualOrLonger condition, P15-WO-14), one per evidence ID of the answer's bundle
        val bundle = ujson.read(ev.body)
        val ids = Vector("graphEvidence", "semanticContext")
          .flatMap(k => bundle.obj.get(k).toVector.flatMap(_.arr))
          .map(_("evidenceId").str)
          .distinct
        assert(ids.nonEmpty, ev.body.take(400))
        assertEquals(w.memory.size(DeployedStubs.EvidenceLookupTable), ids.size)
        val lookupLine = log.all
          .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
          .find(_.obj.get("event").exists(_.str == "evidence_lookup_write"))
          .getOrElse(fail(log.all.mkString("\n")))
        assertEquals(lookupLine("created").num.toInt, ids.size, lookupLine.toString)
        assertEquals(lookupLine("failed").num.toInt, 0, lookupLine.toString)

        // the providers were called through the composition, with the keys from their own IDs
        assert(w.anthropic.server.requests.nonEmpty)
        assert(w.anthropic.server.requests.forall(_.header("x-api-key").contains(AnthropicKey)))
        assert(w.voyage.server.requests.nonEmpty)
        assertEquals(
          w.secretReads.of(ModelEndpointSecretId),
          0L,
          "modelEndpointSecretId is never read"
        )
        assertEquals(w.secretReads.of(AnthropicSecretId), 1L)
        assertEquals(w.secretReads.of(VoyageSecretId), 1L)
        assert(w.secretReads.of(ApiTokenSecretId) >= 1L)
        assert(w.storage.server.requests.exists(_.path == "/opencypher"), "the graph is Neptune")
        assert(
          w.storage.server.requests.exists(_.path == "/QueryVectors"),
          "semantic context is S3 Vectors"
        )

        // dashboard events (item 5): one model_call per provider HTTP request, vector_call per call
        val events = log.all.flatMap(l => scala.util.Try(ujson.read(l)).toOption)
        val calls = events.filter(_.obj.get("event").exists(_.str == "model_call"))
        assertEquals(calls.size, w.anthropic.server.requests.size + w.voyage.server.requests.size)
        assertEquals(calls.map(_("provider").str).toSet, Set("anthropic", "voyage"))
        calls.foreach(c => assertEquals(c("schemaVersion").str, "model-call-log-v2"))
        val vectors = events.filter(_.obj.get("event").exists(_.str == "vector_call"))
        assert(vectors.nonEmpty)
        assert(
          vectors.forall(v => v("operation").str == "query" && v("index").str.endsWith("-v1")),
          vectors.toString
        )
        assert(
          log.all.forall(l =>
            Vector(ApiToken, AnthropicKey, VoyageKey, BryantMetrics).forall(x => !l.contains(x))
          )
        )
      } finally s.close()
      val after = w.storage.server.requests.size
      assert(after > 0)
    } finally w.close()
  }

  test(
    "P15-WO-05a item 4: two deployed tasks on one DynamoDB: GET /v1/evidence/{id} of task 1's answer is served by task 2"
  ) {
    val w = new World()
    val log1 = new CapturingLog
    val log2 = new CapturingLog
    try {
      val rt1 =
        DeployedComposition.compose(w.config, Access.Stub, log1).fold(e => fail(e), identity)
      val s1 = new Running(rt1, log1)
      try {
        val rt2 =
          DeployedComposition.compose(w.config, Access.Stub, log2).fold(e => fail(e), identity)
        val s2 = new Running(rt2, log2)
        try {
          val r =
            s1.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken))
          assertEquals(r.status, 200, r.body)
          val id = r.json("claims").arr.flatMap(_("evidenceIds").arr).head.str
          val path = s"/v1/evidence/${org.scholarchain.services.http.Paths.encode(id)}"
          val e1 = s1.get(path, token = Some(ApiToken))
          assertEquals(e1.status, 200, e1.body)
          val e2 = s2.get(path, token = Some(ApiToken))
          assertEquals(e2.status, 200, e2.body)
          assertEquals(e2.body, e1.body)
          assertEquals(e2.json("evidenceId").str, id)
        } finally s2.close()
      } finally s1.close()
    } finally w.close()
  }

  test(
    "P15-WO-14: the DynamoDB stub evaluates IfAbsentEqualOrLonger as the adapter sends it: Created, Unchanged, kept, Replaced"
  ) {
    val w = new World()
    try {
      val clients = LiveClients.stubbed(w.config).fold(e => fail(e.toString), identity)
      try {
        val kv = clients.keyValues
        val t = DeployedStubs.EvidenceLookupTable
        val ev = "ev-text-chunk-" + "7" * 32
        val (b1, b2) = ("eb-" + "a" * 32, "eb-" + "b" * 32)
        val exp = java.time.Instant.now().getEpochSecond + 3600
        def put(bundle: String, expiresAt: Long) =
          EvidenceLookupRecord
            .of("alice", ev, bundle, expiresAt)
            .flatMap(EvidenceLookupRecord.toItem)
            .flatMap(kv.put(t, _, EvidenceLookupRecord.writeCondition))
        def storedBundle =
          w.memory.items(t).flatMap(i => EvidenceLookupRecord.fromItem(i).toOption).map(_.bundleId)
        assertEquals(put(b1, exp), Right(ItemPutOutcome.Created))
        assertEquals(put(b1, exp + 10), Right(ItemPutOutcome.Unchanged))
        assert(put(b2, exp).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
        assert(put(b2, exp - 10).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
        assertEquals(storedBundle, Vector(b1))
        assertEquals(put(b2, exp + 10), Right(ItemPutOutcome.Replaced))
        assertEquals(storedBundle, Vector(b2))
        assert(put(b1, exp).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
        assertEquals(storedBundle, Vector(b2))
      } finally clients.close()
    } finally w.close()
  }

  test(
    "R6-05: a synchronous query not answered by the sync deadline is handed off (202), then finishes"
  ) {
    val w = new World(anthropicDelayMs = 1200)
    val log = new CapturingLog
    try {
      val rt = DeployedComposition
        .compose(
          w.config,
          Access.Stub,
          log,
          adjust = _.copy(syncDeadlineMs = 300, asyncDeadlineMs = 30000)
        )
        .fold(e => fail(e), identity)
      assert(rt.settings.syncHandOff)
      val s = new Running(rt, log)
      try {
        val t0 = System.nanoTime()
        val r = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken))
        val ms = (System.nanoTime() - t0) / 1000000L
        assertEquals(r.status, 202, r.body)
        assert(ms < 1200, s"the connection was released by the sync deadline ($ms ms)")
        val job = s.awaitJob(r.json("jobId").str, token = Some(ApiToken))
        assertEquals(job("state").str, "SUCCEEDED", job.toString)
      } finally s.close()
    } finally w.close()
  }

  test(
    "local mode keeps the Phase 10 rule: no hand-off, a synchronous job times out at its deadline"
  ) {
    assert(!TestKit.settings.syncHandOff)
    assert(DeployedComposition.settings(deployedShape).syncHandOff)
    val d = DeployedComposition.settings(
      deployedShape.copy(models = deployedShape.models.copy(requestTimeoutMs = 120000))
    )
    assertEquals(d.modelTimeoutMs, 125000L)
  }

  /** The deployment's defaults: `operations_synchronous_deadline_ms` 15000 (Terraform) and the
    * approved R5-01 request timeout of 120 s.
    */
  private def withBudget(syncMs: Int, requestMs: Int): ScholarChainConfig =
    deployedShape.copy(
      operations = deployedShape.operations.copy(synchronousDeadlineMs = syncMs),
      models = deployedShape.models.copy(requestTimeoutMs = requestMs)
    )

  test(
    "R7-01: the deployed job deadline is min(600 s, max(4 x sync, 3 x requestTimeoutMs)); local mode unchanged"
  ) {
    val d = DeployedComposition.settings(withBudget(15000, 120000))
    assertEquals(d.asyncDeadlineMs, 360000L)
    assertEquals(d.modelTimeoutMs, 125000L)
    assertEquals(d.problems, Vector.empty, "the jobTtlSeconds rule still holds")
    // one model call of requestTimeoutMs fits in a job: at its start it may take 125 s; after
    // 239.8 s of the job one more full 120 s call still fits; after two full calls (240 s) the
    // third is cut 200 ms short (QueryService.ModelDeadlineMarginMs)
    val perCall = (leftMs: Long) =>
      math.min(d.modelTimeoutMs, leftMs - math.min(QueryService.ModelDeadlineMarginMs, leftMs / 10))
    assertEquals(perCall(d.asyncDeadlineMs), 125000L)
    val margin = QueryService.ModelDeadlineMarginMs
    assertEquals(perCall(d.asyncDeadlineMs - 2 * 120000L + margin), 120000L)
    assertEquals(perCall(d.asyncDeadlineMs - 2 * 120000L), 120000L - margin)
    // the old rule (4 x sync = 60 s) never let one 120 s call finish
    assert(4L * 15000 - margin < 120000L)
    // the other terms of the rule
    assertEquals(DeployedComposition.settings(withBudget(15000, 5000)).asyncDeadlineMs, 60000L)
    assertEquals(DeployedComposition.settings(withBudget(29999, 30000)).asyncDeadlineMs, 119996L)
    assertEquals(DeployedComposition.settings(withBudget(15000, 250000)).asyncDeadlineMs, 600000L)
    // the jobTtlSeconds rule applies to the derived deadline
    val short = DeployedComposition.settings(withBudget(15000, 120000)).copy(jobTtlSeconds = 400)
    assert(short.problems.exists(_.startsWith("jobTtlSeconds must exceed asyncDeadlineMs")))
    // local mode: four times the synchronous deadline, whatever the request timeout
    assertEquals(ServiceSettings.from(withBudget(15000, 120000)).asyncDeadlineMs, 60000L)
    assert(!ServiceSettings.from(withBudget(15000, 120000)).syncHandOff)
  }

  test(
    "R7-01: under the default deployed settings a model call longer than 4 x sync finishes inside the job"
  ) {
    // scaled down: sync 300 ms, request timeout 3 s, so the job deadline is 9 s (the old rule
    // gave 1.2 s); every Anthropic call takes 1.3 s, longer than the whole old job deadline
    val w = new World(anthropicDelayMs = 1300)
    val log = new CapturingLog
    try {
      val c = w.config.copy(
        operations = w.config.operations.copy(synchronousDeadlineMs = 300),
        models = w.config.models.copy(requestTimeoutMs = 3000)
      )
      val rt = DeployedComposition.compose(c, Access.Stub, log).fold(e => fail(e), identity)
      assertEquals(rt.settings.asyncDeadlineMs, 9000L)
      val s = new Running(rt, log)
      try {
        val r = s.post("/v1/query", ujson.Obj("question" -> BryantMetrics), token = Some(ApiToken))
        assertEquals(r.status, 202, r.body)
        val job = s.awaitJob(r.json("jobId").str, token = Some(ApiToken))
        assertEquals(job("state").str, "SUCCEEDED", job.toString)
        assert(w.anthropic.server.requests.nonEmpty)
      } finally s.close()
    } finally w.close()
  }

  test(
    "R7-02: replay of a SYNC key after the hand-off: 409 REQUEST_IN_PROGRESS while running, then 200 with the answer"
  ) {
    val w = new World(anthropicDelayMs = 1500)
    val log = new CapturingLog
    try {
      val rt = DeployedComposition
        .compose(
          w.config,
          Access.Stub,
          log,
          adjust = _.copy(syncDeadlineMs = 300, asyncDeadlineMs = 30000)
        )
        .fold(e => fail(e), identity)
      val s = new Running(rt, log)
      try {
        val key = Vector("Idempotency-Key" -> "r7-02-handoff-1")
        val body = ujson.Obj("question" -> BryantMetrics)
        val first = s.post("/v1/query", body, token = Some(ApiToken), headers = key)
        assertEquals(first.status, 202, first.body)
        val jobId = first.json("jobId").str
        val calls = w.anthropic.server.requests.size
        // the job is still running (each model call takes 1.5 s): the replay does not wait
        val running = s.post("/v1/query", body, token = Some(ApiToken), headers = key)
        assertErrorShape(running, 409, "REQUEST_IN_PROGRESS")
        val state = s.get(s"/v1/jobs/$jobId", token = Some(ApiToken)).json("state").str
        assert(Set("QUEUED", "RUNNING").contains(state), state)
        val job = s.awaitJob(jobId, token = Some(ApiToken))
        assertEquals(job("state").str, "SUCCEEDED", job.toString)
        val result = s.get(s"/v1/jobs/$jobId/result", token = Some(ApiToken))
        assertEquals(result.status, 200, result.body)
        val replay = s.post("/v1/query", body, token = Some(ApiToken), headers = key)
        assertEquals(replay.status, 200, replay.body)
        assertEquals(replay.header("idempotency-replayed"), Some("true"))
        assertEquals(replay.body, result.body, "the replay is the job's answer")
        assert(replay.json("claims").arr.exists(_("evidenceIds").arr.nonEmpty), replay.body)
        assertEquals(
          s.post("/v1/query", body, token = Some(ApiToken), headers = key).body,
          replay.body
        )
        assert(calls > 0)
        val after = w.anthropic.server.requests.size
        Thread.sleep(200)
        assertEquals(w.anthropic.server.requests.size, after, "no replay started a workflow")
        assertEquals(w.memory.size("scholarchain-local-query-job"), 1)
      } finally s.close()
    } finally w.close()
  }

  test("R7-08: the deployed refusal treats [::1], all of 127.0.0.0/8, 0.0.0.0 and [::] as local") {
    val refused = Vector(
      "https://127.0.0.2/000000000000/q",
      "https://127.255.255.254:8443/000000000000/q",
      "https://[::1]/000000000000/q",
      "https://[0:0:0:0:0:0:0:1]:443/000000000000/q",
      "https://0.0.0.0/000000000000/q",
      "https://[::]/000000000000/q",
      "https://LOCALHOST/000000000000/q",
      "https://sqs.localhost/000000000000/q",
      "HTTP://sqs.eu-west-1.amazonaws.com/000000000000/q",
      // no server host the URI parser accepts: refused (fail closed)
      "https:///000000000000/q",
      "https://1270.0.0.1/000000000000/q"
    )
    refused.foreach { q =>
      assert(DeployedRules.loopbackHost(q) || q.startsWith("HTTP"), q)
      assertEquals(
        DeployedRules.problems(deployedShape.copy(queues = QueuesConfig(Some(q), None))),
        Vector("queues.embeddingQueueUrl must not be an http:// or localhost URL in deployed mode"),
        q
      )
    }
    Vector(
      "https://sqs.eu-west-1.amazonaws.com/000000000000/q",
      "https://127.example.com/000000000000/q",
      "https://10.0.0.1/000000000000/q",
      "https://sqs.us-east-1.amazonaws.com:443/000000000000/q"
    ).foreach { q =>
      assert(!DeployedRules.loopbackHost(q), q)
      assertEquals(
        DeployedRules.problems(deployedShape.copy(queues = QueuesConfig(Some(q), None))),
        Vector.empty,
        q
      )
    }
  }

  test("R7-08: a composition that fails after the Authenticator is built stops the refresher") {
    final class Refreshing extends TokenSource {
      val kind = "test-refreshing"
      val loads = new java.util.concurrent.atomic.AtomicInteger(0)
      override def refreshing: Boolean = true
      override def refreshCheckMillis: Long = 10L
      override def cached: Either[String, Vector[Credential]] = Left("synthetic: no credential")
      def load(): Either[String, Vector[Credential]] = {
        loads.incrementAndGet(); Left("synthetic: no credential")
      }
    }
    // control: a composition that succeeds keeps refreshing until it stops
    val ok = new Refreshing
    val rt = ServiceComposition
      .build(RuntimeInputs(TestKit.config, TestKit.settings, ok, log = new CapturingLog))
      .fold(e => fail(e), identity)
    try {
      val n0 = ok.loads.get
      Thread.sleep(200)
      assert(ok.loads.get > n0, "the refresher runs while the runtime runs")
    } finally rt.stop()
    // a failure right after the Authenticator: the build is refused and the refresher stopped
    val src = new Refreshing
    val built = ServiceComposition.build(
      RuntimeInputs(
        TestKit.config,
        TestKit.settings,
        src,
        log = new CapturingLog,
        afterAuthenticator = () => throw new IllegalStateException("synthetic")
      )
    )
    assertEquals(built.left.toOption, Some("composition failed (IllegalStateException)"))
    Thread.sleep(50)
    val n1 = src.loads.get
    Thread.sleep(300)
    assertEquals(src.loads.get, n1, "no refresh after the failed composition")
  }

  test(
    "R7-08: the token source is checked before the bind address in both modes (pre-B6 precedence)"
  ) {
    val log = new CapturingLog
    val badPort = "SCHOLARCHAIN_SERVICES_PORT" -> "not-a-port"
    val local = Map("SCHOLARCHAIN_SERVICES_MODE" -> "local", badPort)
    assertEquals(
      Startup.compose(local, log).left.toOption,
      Some("local mode needs SCHOLARCHAIN_API_TOKEN_FILE (a copy of api-token.example)")
    )
    // with a token file named (not read yet), the bind error is next
    assertEquals(
      Startup
        .compose(local + ("SCHOLARCHAIN_API_TOKEN_FILE" -> "/nonexistent/api-token"), log)
        .left
        .toOption,
      Some("SCHOLARCHAIN_SERVICES_PORT must be 0..65535")
    )
    val deployed = envOf(deployedShape) + badPort
    assertEquals(
      Startup
        .compose(deployed.removed("SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID"), log)
        .left
        .toOption,
      Some(Startup.DeployedTokenRefusal)
    )
    assertEquals(
      Startup.compose(deployed, log).left.toOption,
      Some("SCHOLARCHAIN_SERVICES_PORT must be 0..65535")
    )
  }

  test("the client holders close together, once") {
    val w = new World()
    try {
      val c = ProcessClients
        .build(w.config, Access.Stub, ModelCallSink.none, withModels = true)
        .fold(e => fail(e), identity)
      assert(!c.isClosed && !c.storage.isClosed)
      c.close(); c.close()
      assert(c.isClosed && c.storage.isClosed)
      assert(!c.toString.contains(AnthropicKey))
    } finally w.close()
  }
}
