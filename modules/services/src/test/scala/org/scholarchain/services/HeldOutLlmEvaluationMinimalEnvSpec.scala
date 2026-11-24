package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import munit.FunSuite

import org.scholarchain.core.config.ConfigSchema
import org.scholarchain.entityresolution.review.HeldOutLlmEvaluation
import org.scholarchain.rag.clients.ClientAccess
import org.scholarchain.services.er.HeldOutLlmEvaluationMain
import org.scholarchain.services.er.HeldOutLlmEvaluationMain.{
  MinimalEnv,
  OnlyAnthropicKey,
  OpenReader
}
import org.scholarchain.storage.api.{Redacted, SecretError, SecretReader}
import org.scholarchain.storage.aws.LiveClients

/** P16-WO-01d round 2: the minimal environment and the model client over a key reader only (no
  * storage client). Doubles only: the key reader is in memory and holds the synthetic
  * `DeployedStubs.AnthropicKey`; the rag client is built with `ClientAccess.Stub` and never called,
  * or refused under `ClientAccess.Deployed` because the test framework is on the class path. No
  * model, network or AWS call; no credential; no split or label file is read.
  */
class HeldOutLlmEvaluationMinimalEnvSpec extends FunSuite {

  private val Cmd = HeldOutLlmEvaluation.Command
  private val Clock = Instant.parse("2026-11-24T12:00:00Z")

  private val env: Map[String, String] =
    MinimalEnv.Fixed.toMap + (MinimalEnv.AnthropicKeyId -> DeployedStubs.AnthropicSecretId)

  private val flags = Vector("--queue", "fx/q.jsonl", "--out-dir", "fx/out")

  /** Key readers that count opens, closes and reads, and record the Region and the IDs asked. */
  final class Readers {
    val opened = new AtomicInteger(0)
    val closed = new AtomicInteger(0)
    val reads = new AtomicInteger(0)
    @volatile var regions: Vector[String] = Vector.empty
    @volatile var asked: Vector[String] = Vector.empty
    private val reader: SecretReader = (id: String) => {
      reads.incrementAndGet(); asked :+= id
      if (id == DeployedStubs.AnthropicSecretId) Right(Redacted.of(DeployedStubs.AnthropicKey).get)
      else Left(SecretError.NotFound)
    }
    val open: HeldOutLlmEvaluationMain.Readers = region => {
      opened.incrementAndGet(); regions :+= region
      Right(OpenReader(reader, () => { closed.incrementAndGet(); () }))
    }
  }

  private def run(clients: HeldOutLlmEvaluationMain.Clients, e: Map[String, String] = env) = {
    val log = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    val evaluated = new AtomicInteger(0)
    val code = HeldOutLlmEvaluationMain.run(
      Vector(Cmd) ++ flags,
      e,
      (l: String) => { log.add(l); () },
      clients,
      (_, _) => { evaluated.incrementAndGet(); 0 },
      () => Clock,
      precheck = _ => Right(())
    )
    (code, log.toArray.toVector.map(_.toString), evaluated.get)
  }

  test("the variable names are the config-v1 env names, written out") {
    assertEquals(
      MinimalEnv.Names,
      Vector(
        "SCHOLARCHAIN_MODELS_LLM_PROVIDER",
        "SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID",
        "SCHOLARCHAIN_MODELS_SYNTHESIS_MODEL",
        "SCHOLARCHAIN_MODELS_VERIFICATION_MODEL",
        "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS",
        "SCHOLARCHAIN_MODELS_MAX_RETRIES",
        "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS",
        "SCHOLARCHAIN_APPLICATION_REGION",
        "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID",
        "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER"
      )
    )
    val schemaNames = ConfigSchema.fields.map(_.envName).toSet
    MinimalEnv.Names.foreach(n => assert(schemaNames.contains(n), n))
    assertEquals(
      MinimalEnv.Fixed.toMap.values.toSet,
      Set("anthropic", "claude-haiku-5-5", "120000", "2", "16000", "us-east-1")
    )
    assertEquals(MinimalEnv.problems(env), Vector.empty)
  }

  test("over a stubbed rag client: one reader in the Region, one key read of the Anthropic ID") {
    val rs = new Readers
    // stub access needs a local base URL; the rag client is built but never called
    val clients: HeldOutLlmEvaluationMain.Clients = (cfg, sink) =>
      HeldOutLlmEvaluationMain.modelClients(rs.open, ClientAccess.Stub())(
        cfg.copy(models =
          cfg.models.copy(anthropic = cfg.models.anthropic.copy(baseUrl = "http://127.0.0.1:9"))
        ),
        sink
      )
    val (code, log, evaluated) = run(clients)
    assertEquals(code, 0, log.toString)
    assertEquals(evaluated, 1)
    assertEquals((rs.opened.get, rs.reads.get, rs.closed.get), (1, 1, 1))
    assertEquals(rs.regions, Vector("us-east-1"))
    assertEquals(rs.asked, Vector(DeployedStubs.AnthropicSecretId))
    assert(log.forall(!_.contains(DeployedStubs.AnthropicKey)), "the key is never logged")
  }

  test("under ClientAccess.Deployed the model clients are refused here: exit 4, no key read") {
    val rs = new Readers
    val (code, log, evaluated) = run(HeldOutLlmEvaluationMain.modelClients(rs.open))
    assertEquals(code, 4, log.toString)
    assertEquals(evaluated, 0)
    assertEquals(rs.reads.get, 0, "rag refuses before the key read")
    assertEquals(rs.closed.get, rs.opened.get, "the reader is closed again")
    assert(log.last.contains("test framework"), log.last)
  }

  test("a missing or wrong required value never opens a reader") {
    for (
      e <- Vector(
        env - MinimalEnv.AnthropicKeyId,
        env.updated(MinimalEnv.LlmProvider, "bedrock"),
        env.updated(MinimalEnv.RequestTimeoutMs, "30000"),
        env.updated("SCHOLARCHAIN_NEPTUNE_ENDPOINT", "graph.example.invalid")
      )
    ) {
      val rs = new Readers
      val (code, _, evaluated) = run(HeldOutLlmEvaluationMain.modelClients(rs.open), e)
      assertEquals(code, 3)
      assertEquals((rs.opened.get, rs.reads.get, evaluated), (0, 0, 0))
    }
  }

  test("the narrowed reader refuses every other ID without reading it") {
    val reads = new AtomicInteger(0)
    val under: SecretReader = (_: String) => {
      reads.incrementAndGet(); Right(Redacted.of(DeployedStubs.AnthropicKey).get)
    }
    val only = new OnlyAnthropicKey(DeployedStubs.AnthropicSecretId, under)
    for (id <- Vector(DeployedStubs.VoyageSecretId, DeployedStubs.ApiTokenSecretId, "", null))
      assertEquals(
        only.read(id),
        Left(SecretError.Failed(HeldOutLlmEvaluationMain.OtherIdRefused, false))
      )
    assertEquals(reads.get, 0)
    assert(only.read(DeployedStubs.AnthropicSecretId).isRight)
    assertEquals((reads.get, only.reads), (1, 1L))
  }

  test("round 3: the deployed reader is storage's reader-only factory, refused under MUnit") {
    // the storage factory refuses while the test framework is on the class path: no reader is
    // opened, so nothing is closed and no key is read
    val r = HeldOutLlmEvaluationMain.deployedReaders("us-east-1")
    assert(r.left.exists(_.contains("test framework")), r.toString)
    assert(HeldOutLlmEvaluationMain.deployedReaders("not a region").isLeft)
    val (code, log, evaluated) = run(HeldOutLlmEvaluationMain.deployedClients)
    assertEquals((code, evaluated), (4, 0))
    val s = ujson.read(log.last)
    assertEquals(s("outcome").str, "DEPENDENCY")
    assert(s("detail").str.contains("test framework"), s.toString)
    assert(!s("detail").str.contains("pending"), s.toString)
  }

  test("round 3: over storage's stubbed reader, ONE GetSecretValue, of the Anthropic ID only") {
    val server = new DeployedStubs.Server(r =>
      r.header("x-amz-target") match {
        case Some("secretsmanager.GetSecretValue")
            if r.json("SecretId").str == DeployedStubs.AnthropicSecretId =>
          DeployedStubs.Resp(
            200,
            "application/x-amz-json-1.1",
            ujson.write(
              ujson.Obj(
                "Name" -> DeployedStubs.AnthropicSecretId,
                "SecretString" -> DeployedStubs.AnthropicKey,
                "VersionId" -> "v1",
                "VersionStages" -> ujson.Arr("AWSCURRENT")
              )
            )
          )
        case _ =>
          DeployedStubs.Resp(
            400,
            "application/x-amz-json-1.1",
            """{"__type":"ResourceNotFoundException","message":"stub"}"""
          )
      }
    )
    try {
      val readers: HeldOutLlmEvaluationMain.Readers = region =>
        LiveClients
          .stubbedSecretReader(region, server.url)
          .left
          .map(_.message)
          .map(r => OpenReader(r, () => r.close()))
      // stub access needs a local base URL; the rag client is built but never called
      val clients: HeldOutLlmEvaluationMain.Clients = (cfg, sink) =>
        HeldOutLlmEvaluationMain.modelClients(readers, ClientAccess.Stub())(
          cfg.copy(models =
            cfg.models.copy(anthropic = cfg.models.anthropic.copy(baseUrl = "http://127.0.0.1:9"))
          ),
          sink
        )
      val (code, log, evaluated) = run(clients)
      assertEquals(code, 0, log.toString)
      assertEquals(evaluated, 1)
      val calls = server.requests.filter(_.header("x-amz-target").nonEmpty)
      assertEquals(calls.size, 1, calls.toString)
      assertEquals(calls.head.header("x-amz-target"), Some("secretsmanager.GetSecretValue"))
      assertEquals(calls.head.json("SecretId").str, DeployedStubs.AnthropicSecretId)
      assertEquals(server.requests.size, 1, "no other request reached the storage stub")
      assert(log.forall(!_.contains(DeployedStubs.AnthropicKey)), "the key is never logged")
    } finally server.close()
  }

  test("the entry builds no storage client: only storage's reader-only factory is referenced") {
    val src = Files.readString(
      TestKit.moduleFile(
        "src/main/scala/org/scholarchain/services/er/HeldOutLlmEvaluationMain.scala"
      ),
      StandardCharsets.UTF_8
    )
    val code = src.linesIterator
      .map(_.trim)
      .filterNot(l => l.startsWith("*") || l.startsWith("/*") || l.startsWith("//"))
      .mkString // trimmed lines joined, so a call the formatter splits (`X\n.y(`) reads as `X.y(`
    for (
      t <- Vector(
        "ProcessClients",
        "LiveClients.deployed",
        "LiveClients.build",
        "LiveClients.stubbed",
        "software.amazon",
        "ConfigLoader"
      )
    ) assert(!code.contains(t), s"$t is referenced outside comments")
    assertEquals("LiveClients\\.secretReader\\(".r.findAllMatchIn(code).size, 1)
    assertEquals("LiveClients\\.".r.findAllMatchIn(code).size, 1, "no other LiveClients member")
  }
}
