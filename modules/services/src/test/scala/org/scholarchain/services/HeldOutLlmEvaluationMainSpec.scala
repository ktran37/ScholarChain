package org.scholarchain.services

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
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
  * (`HeldOutLlmEvaluationMain`).
  *
  * Doubles only: the language model is a local function or a rag client built with
  * `ClientAccess.Stub` that is never called; the key is the synthetic `DeployedStubs.AnthropicKey`
  * from an in-memory reader; the evaluation is a recording function, except in one test that calls
  * the real `HeldOutLlmEvaluation.run` with no flags (it refuses on the missing flags before
  * reading any file). No split manifest, label file or HELD_OUT pair is read; no model, network or
  * AWS call; no credential.
  */
class HeldOutLlmEvaluationMainSpec extends FunSuite {

  private val Cmd = HeldOutLlmEvaluation.Command
  private val Haiku = "claude-haiku-5-5"
  private val Clock = Instant.parse("2026-11-23T12:00:00Z")

  private lazy val frozen: HeldOutLlmEvaluation.FrozenConfig =
    HeldOutLlmEvaluation.FrozenConfig.bundled.fold(e => fail(e), identity)

  /** The model settings of the deployed course entity-resolution task (Terraform
    * `infra/terraform/modules/runtime/main.tf` `task_model_limits`: 16000 tokens, 120000 ms;
    * `maxRetries` not set, so the default 2), with Anthropic Haiku 5.5 and the local embedder.
    */
  private val deployed: ScholarChainConfig = {
    val c = TestKit.config
    c.copy(
      models = c.models.copy(
        llmProvider = ModelsConfig.Anthropic,
        embeddingProvider = ModelsConfig.Local,
        synthesisModel = Haiku,
        verificationModel = Haiku,
        maxOutputTokens = 16000,
        requestTimeoutMs = 120000,
        maxRetries = ModelsConfig.DefaultMaxRetries,
        anthropic = AnthropicModelConfig(Haiku, AnthropicModelConfig.DefaultBaseUrl)
      ),
      secrets = SecretsConfig(anthropicApiKeySecretId = Some(DeployedStubs.AnthropicSecretId))
    )
  }

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  /** `cfg` as a `SCHOLARCHAIN_*` environment (the form `ConfigLoader.fromEnvironment` reads). */
  private def envOf(cfg: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(cfg))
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

  private lazy val env: Map[String, String] = envOf(deployed)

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

  /** A precheck double that passes (the real one reads the frozen split; never in these tests). */
  private val passes: HeldOutLlmEvaluationMain.Precheck = _ => Right(())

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

  private def refusedBeforeAnything(r: (Int, Lines, ClientsDouble, EvalDouble), code: Int) = {
    val (c, log, cl, ev) = r
    assertEquals(c, code)
    assertEquals(cl.built.get, 0, "no client built, no key read")
    assertEquals(ev.calls.get, 0, "the evaluation never ran")
    log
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

  test("the derived call timeout at the deployed course config is 435000 ms (the frozen value)") {
    val loaded = ConfigLoader.fromEnvironment(env).fold(v => fail(v.toString), identity)
    assertEquals(loaded.models.requestTimeoutMs, 120000)
    assertEquals(loaded.models.maxRetries, 2)
    val b = ErCallTimeout.derive(loaded.models).fold(fail(_), identity)
    assertEquals(b.callTimeoutMs, 435000)
    assertEquals(b.callTimeoutMs, frozen.timeoutMillis)
    assertEquals(HeldOutLlmEvaluationMain.configProblems(loaded, frozen), Vector.empty)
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
      val log = refusedBeforeAnything(runWith(a, e = Map.empty), 2)
      assertEquals(log.lines.size, 1, "the summary only")
      val s = assertSummary(log, "USAGE", 2)
      assert(s("detail").str.contains(Cmd), s.toString)
    }
  }

  test("a missing Anthropic key ID is refused before any client is built or any key is read") {
    val cfg = deployed.copy(secrets = SecretsConfig())
    val log = refusedBeforeAnything(runWith(Vector(Cmd) ++ flags, e = envOf(cfg)), 3)
    val s = assertSummary(log, "CONFIG", 3)
    assert(s("detail").str.contains("anthropicApiKeySecretId"), s.toString)
    val p = HeldOutLlmEvaluationMain.configProblems(cfg, frozen)
    assert(p.exists(_.contains("secrets.anthropicApiKeySecretId is required")), p.toString)
  }

  test("a non-Anthropic provider (bedrock, local) is refused before any call") {
    val bedrock = deployed.copy(models =
      deployed.models.copy(
        llmProvider = ModelsConfig.Bedrock,
        bedrock = BedrockModelConfig(modelId = Some(Haiku))
      )
    )
    val local = deployed.copy(models = deployed.models.copy(llmProvider = ModelsConfig.Local))
    for (cfg <- Vector(bedrock, local)) {
      val (c, log, cl, ev) = runWith(Vector(Cmd) ++ flags, e = envOf(cfg))
      assertEquals(c, 3, log.lines.toString)
      assertEquals(cl.built.get, 0)
      assertEquals(ev.calls.get, 0)
      assertSummary(log, "CONFIG", 3)
    }
    val p = HeldOutLlmEvaluationMain.configProblems(bedrock, frozen)
    assert(p.exists(_.contains("models.llmProvider must be anthropic")), p.toString)
  }

  test("another model, a Voyage embedder or another timeout is refused before any call") {
    val other = deployed.copy(models =
      deployed.models.copy(
        synthesisModel = "claude-sonnet-5",
        verificationModel = "claude-sonnet-5",
        anthropic = AnthropicModelConfig("claude-sonnet-5", AnthropicModelConfig.DefaultBaseUrl)
      )
    )
    val voyage = deployed.copy(
      models = deployed.models.copy(embeddingProvider = ModelsConfig.Voyage),
      secrets = deployed.secrets.copy(voyageApiKeySecretId = Some(DeployedStubs.VoyageSecretId))
    )
    val shortTimeout = deployed.copy(models = deployed.models.copy(requestTimeoutMs = 30000))
    for (
      (cfg, why) <- Vector(
        other -> "models.anthropic.modelId must be the frozen model claude-haiku-5-5",
        voyage -> "models.embeddingProvider must be local",
        shortTimeout -> "is not the frozen 435000 ms"
      )
    ) {
      val log = refusedBeforeAnything(runWith(Vector(Cmd) ++ flags, e = envOf(cfg)), 3)
      assertSummary(log, "CONFIG", 3)
      val p = HeldOutLlmEvaluationMain.configProblems(cfg, frozen)
      assert(p.exists(_.contains(why)), p.toString)
    }
  }

  test("an environment that does not load is refused (exit 3) before any client is built") {
    val log = refusedBeforeAnything(runWith(Vector(Cmd) ++ flags, e = Map.empty), 3)
    assertSummary(log, "CONFIG", 3)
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

  test("the deployed client factory is refused under the test framework (no AWS call in tests)") {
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
    val s = assertSummary(log, "DEPENDENCY", 4)
    assert(s("detail").str.contains("test framework"), s.toString)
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
    val ev = new EvalDouble(during = _ => {
      clients.sink.record(record); clients.sink.record(record)
    })
    val (code, log, _, _) = runWith(Vector(Cmd) ++ flags, clients = clients, eval = ev)
    assertEquals(code, 0)
    assertEquals(log.lines.size, 3, log.lines.toString)
    assert(log.lines.take(2).forall(_.contains("\"model_call\"")))
    val s = assertSummary(log, "OK", 0)
    assertEquals(s("counters")("modelCallLogLines").num, 2.0)
    clients.sink.record(record) // after the run: the gate is closed
    assertEquals(log.lines.size, 3, "nothing passes after the summary")
  }

  test("over a stubbed rag client: only the Anthropic key ID is read and the key is never logged") {
    val reads = new AtomicInteger(0)
    var asked = Vector.empty[String]
    val secrets: SecretReader = (id: String) => {
      reads.incrementAndGet(); asked :+= id
      if (id == DeployedStubs.AnthropicSecretId) Right(Redacted.of(DeployedStubs.AnthropicKey).get)
      else Left(SecretError.NotFound)
    }
    // stub access needs a local base URL; the client is built but never called
    val stubbed: HeldOutLlmEvaluationMain.Clients = (cfg, sink) => {
      val local = cfg.copy(models =
        cfg.models.copy(anthropic = cfg.models.anthropic.copy(baseUrl = "http://127.0.0.1:9"))
      )
      ModelClients
        .build(local, secrets, ClientAccess.Stub(), sink)
        .map(m => HeldOutLlmEvaluationMain.Built(m.languageModel, () => m.close()))
    }
    val log = new Lines
    val ev = new EvalDouble
    val code =
      HeldOutLlmEvaluationMain.run(
        Vector(Cmd) ++ flags,
        env,
        log,
        stubbed,
        ev.evaluate,
        () => Clock,
        precheck = passes
      )
    assertEquals(code, 0, log.lines.toString)
    assertEquals(reads.get, 1)
    assertEquals(asked, Vector(DeployedStubs.AnthropicSecretId))
    assertEquals(ev.provider.modelId, Haiku)
    assertEquals(ev.provider.callTimeoutMillis, 435000)
    assert(log.lines.forall(!_.contains(DeployedStubs.AnthropicKey)), "the key is never logged")
    val pv = assertSummary(log, "OK", 0)("provenance").obj
    assert(pv("llmClient").str.contains("anthropic"), pv.toString)
    assert(!pv.values.exists(_.str.contains(DeployedStubs.AnthropicKey)))
  }

  // ---- review A, F2: the precheck before any client or key ------------------------------------

  /** A stubbed rag client factory over an in-memory reader that counts its reads. */
  final class CountingStub {
    val reads = new AtomicInteger(0)
    val built = new AtomicInteger(0)
    private val reader: SecretReader = (id: String) => {
      reads.incrementAndGet()
      if (id == DeployedStubs.AnthropicSecretId) Right(Redacted.of(DeployedStubs.AnthropicKey).get)
      else Left(SecretError.NotFound)
    }
    val factory: HeldOutLlmEvaluationMain.Clients = (cfg, sink) => {
      built.incrementAndGet()
      val local = cfg.copy(models =
        cfg.models.copy(anthropic = cfg.models.anthropic.copy(baseUrl = "http://127.0.0.1:9"))
      )
      ModelClients
        .build(local, reader, ClientAccess.Stub(), sink)
        .map(m => HeldOutLlmEvaluationMain.Built(m.languageModel, () => m.close()))
    }
  }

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
    val noKey = envOf(deployed.copy(secrets = SecretsConfig()))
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

  test("F1: the usage text names the bgCopyClasspath setting; the code version is /2") {
    assertEquals(HeldOutLlmEvaluationMain.SbtSetting, "set ThisBuild / bgCopyClasspath := false")
    assert(
      HeldOutLlmEvaluationMain.usage.contains("\"set ThisBuild / bgCopyClasspath := false\""),
      HeldOutLlmEvaluationMain.usage
    )
    assert(HeldOutLlmEvaluationMain.usage.contains("services/runMain"))
    assertEquals(HeldOutLlmEvaluationMain.CodeVersion, "services-er-held-out-llm-main/2")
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
