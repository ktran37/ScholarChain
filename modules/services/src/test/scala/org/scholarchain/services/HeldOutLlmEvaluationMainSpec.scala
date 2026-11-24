package org.scholarchain.services

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.core.config.*
import org.scholarchain.entityresolution.review.{EvaluationProvider, HeldOutLlmEvaluation}
import org.scholarchain.rag.clients.{CallOutcome, ClientAccess, ModelCallLog, ModelCallSink}
import org.scholarchain.rag.clients.{ModelClients, PriceTable}
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.Prompts
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.er.{
  AdjudicationProvenance,
  ErCallTimeout,
  HeldOutLlmEvaluationMain,
  LanguageModelAdjudicator
}
import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}

/** P16-WO-01d: the services entry of the evaluation-only held-out LLM run
  * (`HeldOutLlmEvaluationMain`), over the MINIMAL environment of round 2 (the variable names are
  * written out literally here, so a rename fails this spec).
  *
  * Doubles only: the language model is a local function or a rag client built with
  * `ClientAccess.Stub` that is never called; the key is the synthetic `DeployedStubs.AnthropicKey`
  * from an in-memory reader; the evaluation and the precheck are recording functions, except in the
  * tests that call the real `HeldOutLlmEvaluation.run` or `precheck` with no flags (both refuse on
  * the missing flags before reading any file). No split manifest, label file or HELD_OUT pair is
  * read; no model, network or AWS call; no credential.
  */
class HeldOutLlmEvaluationMainSpec extends FunSuite {

  private val Cmd = HeldOutLlmEvaluation.Command
  private val Haiku = "claude-haiku-5-5"
  private val Clock = Instant.parse("2026-11-23T12:00:00Z")

  private lazy val frozen: HeldOutLlmEvaluation.FrozenConfig =
    HeldOutLlmEvaluation.FrozenConfig.bundled.fold(e => fail(e), identity)

  /** The minimal environment (round 2), with the synthetic key ID. */
  private val env: Map[String, String] = Map(
    "SCHOLARCHAIN_MODELS_LLM_PROVIDER" -> "anthropic",
    "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID" -> Haiku,
    "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL" -> Haiku,
    "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL" -> Haiku,
    "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS" -> "120000",
    "SCHOLARCHAIN_MODELS_MAX_RETRIES" -> "2",
    "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS" -> "16000",
    "SCHOLARCHAIN_APPLICATION_REGION" -> "us-east-1",
    "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID" -> DeployedStubs.AnthropicSecretId
  )

  private val flags = Vector(
    "--queue",
    "fx/queue.jsonl",
    "--labels",
    "fx/labels.csv",
    "--rule2-labels",
    "fx/rule2.csv",
    "--split-manifest",
    "fx/split.json",
    "--approval-record",
    "fx/split-record.md",
    "--evaluation-approval-record",
    "fx/eval-record.md",
    "--out-dir",
    "/abs/out"
  )

  /** A log that keeps its lines. */
  final class Lines extends LogSink {
    @volatile var lines: Vector[String] = Vector.empty
    def line(json: String): Unit = synchronized { lines :+= json }
    def last: ujson.Value = ujson.read(lines.last)
  }

  /** A model double: records requests, answers nothing useful; never reaches a network. */
  final class Model(val modelId: String = Haiku) extends LanguageModel {
    val calls = new AtomicInteger(0)
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      calls.incrementAndGet(); Left(ModelError.Unavailable("double"))
    }
  }

  /** A clients double that records how often it was built and closed, and keeps the sink. */
  final class ClientsDouble(model: LanguageModel = new Model) {
    val built = new AtomicInteger(0)
    val closed = new AtomicInteger(0)
    @volatile var sink: ModelCallSink = null
    @volatile var seen: ScholarChainConfig = null
    val factory: HeldOutLlmEvaluationMain.Clients = (cfg, s) => {
      built.incrementAndGet(); sink = s; seen = cfg
      Right(HeldOutLlmEvaluationMain.Built(model, () => { closed.incrementAndGet(); () }))
    }
  }

  /** An evaluation double that records its arguments and provider. */
  final class EvalDouble(code: Int = 0, during: EvaluationProvider => Unit = _ => ()) {
    val calls = new AtomicInteger(0)
    @volatile var args: Vector[String] = Vector.empty
    @volatile var provider: EvaluationProvider = null
    val evaluate: HeldOutLlmEvaluationMain.Evaluate = (a, p) => {
      calls.incrementAndGet(); args = a; provider = p; during(p); code
    }
  }

  /** A precheck double that passes and counts (the real one reads the frozen split). */
  final class PreDouble {
    val calls = new AtomicInteger(0)
    val precheck: HeldOutLlmEvaluationMain.Precheck = _ => { calls.incrementAndGet(); Right(()) }
  }
  private val passes: HeldOutLlmEvaluationMain.Precheck = _ => Right(())

  /** A stubbed rag client factory over an in-memory reader that counts and records its reads. The
    * stub needs a local base URL; the client is built but never called.
    */
  final class CountingStub {
    val reads = new AtomicInteger(0)
    val built = new AtomicInteger(0)
    @volatile var asked: Vector[String] = Vector.empty
    private val reader: SecretReader = (id: String) => {
      reads.incrementAndGet(); asked :+= id
      if (id == DeployedStubs.AnthropicSecretId) Right(Redacted.of(DeployedStubs.AnthropicKey).get)
      else Left(SecretError.NotFound)
    }
    @volatile var seen: ScholarChainConfig = null
    val factory: HeldOutLlmEvaluationMain.Clients = (cfg, sink) => {
      built.incrementAndGet(); seen = cfg
      val local = cfg.copy(models =
        cfg.models.copy(anthropic = cfg.models.anthropic.copy(baseUrl = "http://127.0.0.1:9"))
      )
      ModelClients
        .build(local, reader, ClientAccess.Stub(), sink)
        .map(m => HeldOutLlmEvaluationMain.Built(m.languageModel, () => m.close()))
    }
  }

  private def runWith(
      args: Vector[String],
      e: Map[String, String] = env,
      clients: ClientsDouble = new ClientsDouble,
      eval: EvalDouble = new EvalDouble,
      pre: HeldOutLlmEvaluationMain.Precheck = passes
  ): (Int, Lines, ClientsDouble, EvalDouble) = {
    val log = new Lines
    val code =
      HeldOutLlmEvaluationMain.run(
        args,
        e,
        log,
        clients.factory,
        eval.evaluate,
        () => Clock,
        precheck = pre
      )
    (code, log, clients, eval)
  }

  private def assertSummary(log: Lines, outcome: String, code: Int): ujson.Value = {
    val s = log.last
    assertEquals(s("event").str, HeldOutLlmEvaluationMain.SummaryEvent)
    assertEquals(s("schemaVersion").str, HeldOutLlmEvaluationMain.SummarySchema)
    assertEquals(s("codeVersion").str, HeldOutLlmEvaluationMain.CodeVersion)
    assertEquals(s("outcome").str, outcome)
    assertEquals(s("exitCode").num.toInt, code)
    s
  }

  /** `e` is refused with exit 3 before the precheck, any client and any key read. */
  private def refusedConfig(e: Map[String, String]): ujson.Value = {
    val stub = new CountingStub
    val pre = new PreDouble
    val ev = new EvalDouble
    val log = new Lines
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      e,
      log,
      stub.factory,
      ev.evaluate,
      () => Clock,
      precheck = pre.precheck
    )
    assertEquals(code, 3, log.lines.toString)
    assertEquals(pre.calls.get, 0, "the precheck is not reached")
    assertEquals(stub.built.get, 0, "no client built")
    assertEquals(stub.reads.get, 0, "no key read")
    assertEquals(ev.calls.get, 0, "the evaluation never ran")
    assertSummary(log, "CONFIG", 3)
  }

  // ---- the frozen values ------------------------------------------------------------------------

  test("the rag adjudication prompt version equals the frozen config's prompt version") {
    assertEquals(
      AdjudicationProvenance.promptVersion(Prompts.Adjudication),
      HeldOutLlmEvaluation.FrozenConfig.bundled.toOption.get.promptVersion
    )
    assertEquals(frozen.modelId, Haiku)
    assertEquals(frozen.sha256, HeldOutLlmEvaluation.PinnedConfigSha256)
  }

  test("the minimal environment composes the model settings; they derive the frozen 435000 ms") {
    val stub = new CountingStub
    val log = new Lines
    assertEquals(
      HeldOutLlmEvaluationMain
        .run(
          Vector(Cmd) ++ flags,
          env,
          log,
          stub.factory,
          new EvalDouble().evaluate,
          () => Clock,
          passes
        ),
      0,
      log.lines.toString
    )
    val c = stub.seen
    assertEquals(c.models.llmProvider, ModelsConfig.Anthropic)
    assertEquals(c.models.embeddingProvider, ModelsConfig.Local)
    assertEquals(
      (c.models.anthropic.modelId, c.models.synthesisModel, c.models.verificationModel),
      (Haiku, Haiku, Haiku)
    )
    assertEquals(c.models.anthropic.baseUrl, AnthropicModelConfig.DefaultBaseUrl)
    assertEquals((c.models.requestTimeoutMs, c.models.maxRetries), (120000, 2))
    assertEquals(c.models.maxOutputTokens, 16000)
    assertEquals(c.application.region, "us-east-1")
    assertEquals(
      c.secrets,
      SecretsConfig(anthropicApiKeySecretId = Some(DeployedStubs.AnthropicSecretId))
    )
    assert(c.awsEndpoints.overrides.isEmpty, "no endpoint override")
    val b = ErCallTimeout.derive(c.models).fold(fail(_), identity)
    assertEquals(b.callTimeoutMs, 435000)
    assertEquals(b.callTimeoutMs, frozen.timeoutMillis)
    assertEquals(HeldOutLlmEvaluationMain.configProblems(c, frozen), Vector.empty)
  }

  // ---- refusals before any call -----------------------------------------------------------------

  test("a wrong or missing first argument is a usage error before anything is read or built") {
    for (
      a <- Vector(
        Vector.empty,
        Vector("evaluate-held-out") ++ flags,
        Vector("EVALUATE-HELD-OUT-LLM") ++ flags,
        flags,
        Vector("--evaluate-held-out-llm")
      )
    ) {
      val (c, log, cl, ev) = runWith(a, e = Map.empty)
      assertEquals(c, 2)
      assertEquals(cl.built.get, 0)
      assertEquals(ev.calls.get, 0)
      assertEquals(log.lines.size, 1, "the summary only")
      val s = assertSummary(log, "USAGE", 2)
      assert(s("detail").str.contains(Cmd), s.toString)
    }
  }

  test("a missing or empty Anthropic key ID is exit 3 with no key read") {
    for (
      e <- Vector(
        env - "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID",
        env.updated("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID", " ")
      )
    ) {
      val s = refusedConfig(e)
      assert(
        s("detail").str.contains("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID is required"),
        s.toString
      )
    }
  }

  test("a non-Anthropic provider (bedrock, local) is exit 3 with no key read") {
    for (p <- Vector("bedrock", "local")) {
      val s = refusedConfig(env.updated("SCHOLARCHAIN_MODELS_LLM_PROVIDER", p))
      assert(
        s("detail").str.contains("SCHOLARCHAIN_MODELS_LLM_PROVIDER must be anthropic"),
        s.toString
      )
    }
  }

  test("each required variable, missing or wrong, is exit 3 with no key read") {
    val wrong = Vector(
      "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID" -> "claude-sonnet-5",
      "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL" -> "claude-sonnet-5",
      "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL" -> "claude-sonnet-5",
      "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS" -> "30000",
      "SCHOLARCHAIN_MODELS_MAX_RETRIES" -> "3",
      "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS" -> "1024",
      "SCHOLARCHAIN_APPLICATION_REGION" -> "eu-west-1"
    )
    for ((k, v) <- wrong) {
      val s = refusedConfig(env.updated(k, v))
      assert(s("detail").str.contains(s"$k must be"), s.toString)
      val m = refusedConfig(env - k)
      assert(m("detail").str.contains(s"$k is required"), m.toString)
    }
    val s = refusedConfig(env.updated("SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER", "voyage"))
    assert(
      s("detail").str.contains("SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER must be local"),
      s.toString
    )
  }

  test("a storage, queue, endpoint or other secret value that would be ignored is exit 3") {
    val extra = Vector(
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "graph.example.invalid",
      "SCHOLARCHAIN_STORAGE_RAW_BUCKET" -> "example-raw",
      "SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL" -> "https://sqs.example.invalid/q",
      "SCHOLARCHAIN_AWS_ENDPOINTS_S3" -> "https://s3.example.invalid",
      // the default value, taken at run time (no live host literal in test sources, R5-11)
      "SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL" -> AnthropicModelConfig.DefaultBaseUrl,
      "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID" -> DeployedStubs.VoyageSecretId,
      "SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER" -> "example-ledger"
    )
    for ((k, v) <- extra) {
      val s = refusedConfig(env.updated(k, v))
      val d = s("detail").str
      assert(d.contains("set but not read by this entry") && d.contains(k), d)
      assert(!d.contains(v), "only names are printed, never values")
    }
    // the whole Phase 15-style environment (every config-v1 field set) is refused as well
    val full = env ++ ConfigSchema.fields.map(f => f.envName -> "x").toMap ++ env
    refusedConfig(full)
  }

  test("the key ID may be a secret name or an ARN in the Region; anything else is exit 3") {
    val ok = Vector(
      "scholarchain-course/anthropic",
      "arn:aws:secretsmanager:us-east-1:000000000000:secret:scholarchain-course/anthropic-AbCdEf"
    )
    for (id <- ok) {
      val pre = new PreDouble
      val (c, log, _, _) =
        runWith(
          Vector(Cmd) ++ flags,
          e = env.updated("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID", id),
          pre = pre.precheck
        )
      assertEquals(c, 0, log.lines.toString)
      assertEquals(pre.calls.get, 1)
    }
    for (
      id <- Vector(
        "arn:aws:secretsmanager:eu-west-1:000000000000:secret:scholarchain-course/anthropic-AbCdEf",
        "arn:aws:s3:::bucket",
        "has space"
      )
    ) refusedConfig(env.updated("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID", id))
  }

  test("a client failure is exit 4 and the evaluation never runs") {
    val log = new Lines
    val ev = new EvalDouble
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      env,
      log,
      (_, _) => Left("model clients not built: the anthropic API key was not read: NotFound"),
      ev.evaluate,
      () => Clock,
      precheck = passes
    )
    assertEquals(code, 4)
    assertEquals(ev.calls.get, 0)
    assertSummary(log, "DEPENDENCY", 4)
  }

  test("the deployed clients make no AWS call in tests: exit 4, no evaluation") {
    val log = new Lines
    val ev = new EvalDouble
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      env,
      log,
      HeldOutLlmEvaluationMain.deployedClients,
      ev.evaluate,
      () => Clock,
      precheck = passes
    )
    assertEquals(code, 4)
    assertEquals(ev.calls.get, 0)
    assertSummary(log, "DEPENDENCY", 4)
  }

  // ---- the composition ---------------------------------------------------------------------------

  test("the entry hands the frozen model, prompt and timeout to the evaluation, then closes") {
    val model = new Model
    val clients = new ClientsDouble(model)
    val ev = new EvalDouble(code = 0)
    val (code, log, _, _) = runWith(Vector(Cmd) ++ flags, clients = clients, eval = ev)
    assertEquals(code, 0)
    assertEquals(clients.built.get, 1)
    assertEquals(clients.closed.get, 1, "the clients are closed after the evaluation")
    assertEquals(ev.calls.get, 1)
    assertEquals(ev.args, flags, "the command word is dropped; the flags pass unchanged")
    val p = ev.provider
    assertEquals(p.modelId, Haiku)
    assertEquals(p.modelId, frozen.modelId)
    assertEquals(p.promptVersion, frozen.promptVersion)
    assertEquals(p.callTimeoutMillis, 435000)
    assertEquals(p.callTimeoutMillis, frozen.timeoutMillis)
    p.adjudicator match {
      case a: LanguageModelAdjudicator =>
        assertEquals(a.callTimeout, Some(435000))
        assertEquals(a.promptSpec, Prompts.Adjudication)
        assertEquals(
          a.describe,
          "MODEL:claude-haiku-5-5;callTimeoutMs=435000;services-er-call-timeout/1"
        )
      case other => fail(s"not the services adapter: $other")
    }
    assertEquals(model.calls.get, 0, "the double evaluation made no call")
    val s = assertSummary(log, "OK", 0)
    val pv = s("provenance").obj
    assertEquals(pv("configSha256").str, HeldOutLlmEvaluation.PinnedConfigSha256)
    assertEquals(pv("modelId").str, Haiku)
    assertEquals(pv("promptVersion").str, frozen.promptVersion)
    assertEquals(pv("adjudicationCallTimeoutMs").str, "435000")
    assertEquals(pv("region").str, "us-east-1")
    assertEquals(pv("--queue").str, "fx/queue.jsonl")
    assertEquals(pv("--out-dir").str, "<absolute>", "no absolute path is printed")
    assertEquals(s("counters")("modelCallsStarted").num, 0.0)
    assertEquals(clients.seen.models.anthropic.modelId, Haiku)
  }

  test("the evaluation's exit code is the process's; a throw is exit 8; clients always close") {
    for (c <- Vector(1, 2)) {
      val (code, log, cl, _) = runWith(Vector(Cmd) ++ flags, eval = new EvalDouble(code = c))
      assertEquals(code, c)
      assertEquals(cl.closed.get, 1)
      assertSummary(log, "EVALUATION_EXIT", c)
    }
    val (code, log, cl, _) = runWith(
      Vector(Cmd) ++ flags,
      eval = new EvalDouble(during = _ => throw new IllegalStateException("synthetic"))
    )
    assertEquals(code, 8)
    assertEquals(cl.closed.get, 1)
    val s = assertSummary(log, "INTERNAL", 8)
    assert(!s("detail").str.contains("synthetic"), "no exception message is printed")
  }

  test("model_call lines pass through the gate before the summary; later lines are dropped") {
    val clients = new ClientsDouble
    val record = ModelCallLog(
      ModelCallLog.SchemaVersion,
      ModelCallLog.Event,
      "anthropic",
      Haiku,
      "ER_ADJUDICATION",
      Some("rag-er-adjudication-prompt-v1"),
      None,
      1,
      1,
      1,
      10,
      5,
      0,
      0,
      None,
      3L,
      CallOutcome.OK,
      Some(200),
      Some("end_turn"),
      None,
      PriceTable.Version
    )
    val ev =
      new EvalDouble(during = _ => { clients.sink.record(record); clients.sink.record(record) })
    val (code, log, _, _) = runWith(Vector(Cmd) ++ flags, clients = clients, eval = ev)
    assertEquals(code, 0)
    assertEquals(log.lines.size, 3, log.lines.toString)
    assert(log.lines.take(2).forall(_.contains("\"model_call\"")))
    val s = assertSummary(log, "OK", 0)
    assertEquals(s("counters")("modelCallLogLines").num, 2.0)
    clients.sink.record(record) // after the run: the gate is closed
    assertEquals(log.lines.size, 3, "nothing passes after the summary")
  }

  test(
    "over a stubbed rag client: the key is read once, only from the Anthropic ID, never logged"
  ) {
    val stub = new CountingStub
    val log = new Lines
    val ev = new EvalDouble
    val code =
      HeldOutLlmEvaluationMain.run(
        Vector(Cmd) ++ flags,
        env,
        log,
        stub.factory,
        ev.evaluate,
        () => Clock,
        precheck = passes
      )
    assertEquals(code, 0, log.lines.toString)
    assertEquals(stub.reads.get, 1)
    assertEquals(stub.asked, Vector(DeployedStubs.AnthropicSecretId))
    assertEquals(ev.provider.modelId, Haiku)
    assertEquals(ev.provider.callTimeoutMillis, 435000)
    assert(log.lines.forall(!_.contains(DeployedStubs.AnthropicKey)), "the key is never logged")
    val pv = assertSummary(log, "OK", 0)("provenance").obj
    assert(pv("llmClient").str.contains("anthropic"), pv.toString)
    assert(!pv.values.exists(_.str.contains(DeployedStubs.AnthropicKey)))
  }

  // ---- review A, F2: the precheck before any client or key ------------------------------------

  test("F2: a refused precheck is exit 1 with its message; no client is built, no key is read") {
    val stub = new CountingStub
    val ev = new EvalDouble
    var seen: Vector[String] = null
    val refused: HeldOutLlmEvaluationMain.Precheck = a => {
      seen = a
      Left(s"$Cmd precheck refused: the single held-out LLM evaluation has already run (claim x)")
    }
    val log = new Lines
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      env,
      log,
      stub.factory,
      ev.evaluate,
      () => Clock,
      precheck = refused
    )
    assertEquals(code, 1)
    assertEquals(seen, flags, "the precheck gets the flags without the command word")
    assertEquals(stub.built.get, 0, "no client built")
    assertEquals(stub.reads.get, 0, "no key read")
    assertEquals(ev.calls.get, 0, "the evaluation never ran")
    val s = assertSummary(log, "PRECHECK_REFUSED", 1)
    assert(s("detail").str.contains("already run"), s.toString)
    // a passing precheck: then, and only then, the one key read and the evaluation
    val stub2 = new CountingStub
    val ev2 = new EvalDouble
    val code2 = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      env,
      new Lines,
      stub2.factory,
      ev2.evaluate,
      () => Clock,
      precheck = passes
    )
    assertEquals(code2, 0)
    assertEquals((stub2.built.get, stub2.reads.get, ev2.calls.get), (1, 1, 1))
  }

  test("F2: the precheck runs after the entry's own refusals and before the clients") {
    val order = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    val clients: HeldOutLlmEvaluationMain.Clients = (_, _) => {
      order.add("clients"); Right(HeldOutLlmEvaluationMain.Built(new Model, () => ()))
    }
    val pre: HeldOutLlmEvaluationMain.Precheck = _ => { order.add("precheck"); Right(()) }
    val eval: HeldOutLlmEvaluationMain.Evaluate = (_, _) => { order.add("evaluate"); 0 }
    def go(a: Vector[String], e: Map[String, String], p: HeldOutLlmEvaluationMain.Precheck) = {
      val log = new Lines
      (HeldOutLlmEvaluationMain.run(a, e, log, clients, eval, () => Clock, precheck = p), log)
    }
    assertEquals(go(Vector(Cmd) ++ flags, env, pre)._1, 0)
    assertEquals(order.toArray.toVector, Vector[AnyRef]("precheck", "clients", "evaluate"))
    order.clear()
    val noKey = env - "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID"
    assertEquals(go(Vector(Cmd) ++ flags, noKey, pre)._1, 3)
    assert(order.isEmpty, "a configuration refusal comes first; the precheck is not reached")
    assertEquals(go(Vector("evaluate-held-out") ++ flags, env, pre)._1, 2)
    assert(order.isEmpty)
    val (code, log) = go(Vector(Cmd) ++ flags, env, _ => throw new IllegalStateException("x"))
    assertEquals(code, 1)
    assert(order.isEmpty, "a precheck that throws refuses; no client")
    assertSummary(log, "PRECHECK_REFUSED", 1)
  }

  test("F2, through the real precheck: no flags is refused (exit 1) before any client or key") {
    val stub = new CountingStub
    val ev = new EvalDouble
    val log = new Lines
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd),
      env,
      log,
      stub.factory,
      ev.evaluate,
      () => Clock,
      precheck = HeldOutLlmEvaluation.precheck
    )
    assertEquals(code, 1, log.lines.toString)
    assertEquals(stub.built.get, 0)
    assertEquals(stub.reads.get, 0)
    assertEquals(ev.calls.get, 0)
    val s = assertSummary(log, "PRECHECK_REFUSED", 1)
    assert(s("detail").str.contains("precheck refused"), s.toString)
  }

  test("F1 and round 2: the usage text names the setting and the minimal environment") {
    val u = HeldOutLlmEvaluationMain.usage
    assertEquals(HeldOutLlmEvaluationMain.SbtSetting, "set ThisBuild / bgCopyClasspath := false")
    assert(u.contains("\"set ThisBuild / bgCopyClasspath := false\""), u)
    assert(u.contains("services/runMain"), u)
    for ((k, v) <- env - "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID")
      assert(u.contains(s"$k=$v"), s"$k in $u")
    assert(u.contains("SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID=<secret name or ARN>"), u)
    assertEquals(HeldOutLlmEvaluationMain.CodeVersion, "services-er-held-out-llm-main/4")
  }

  test("through the real evaluation entry (precheck passed by a double): no flags is exit 2") {
    val model = new Model
    val clients = new ClientsDouble(model)
    val log = new Lines
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd),
      env,
      log,
      clients.factory,
      HeldOutLlmEvaluation.run,
      () => Clock,
      precheck = passes
    )
    assertEquals(code, 2, "missing flags: a usage error of HeldOutLlmEvaluation.run")
    assertEquals(model.calls.get, 0)
    assertEquals(clients.closed.get, 1)
    assertSummary(log, "EVALUATION_EXIT", 2)
  }
}
