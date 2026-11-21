package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.core.{Contracts, Hashing}
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.llm.*

/** P13B-B5-REPAIR-02 item 1 (review P13B-R6-03, rag part): a language model whose `modelId` is not
  * `LocalLanguageModel.ModelId` and that reports no `clientDescriptor` (for example a wrapper that
  * does not forward it) is audited as `rag-query-audit-v2` with the fixed
  * `ClientDescriptor.Invalid`, and that descriptor enters the run ID. It is never silently audited
  * as `rag-query-audit-v1` with a local-style run ID. The local model's audit and run ID stay byte
  * for byte as before (pinned below from the code before this repair).
  *
  * The spec uses only API that existed before the repair, so it compiles and runs on the old code
  * (the fail-before of the work order).
  */
class P13BRepair02DescriptorFallbackSpec extends FunSuite {

  private val Question =
    "Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009"

  private val LiveId = "claude-haiku-5-5"

  private val descriptor = ClientDescriptor(
    ClientDescriptor.Version,
    "anthropic",
    Some("2026-10-21"),
    Some("low"),
    false,
    "model-turns/1",
    "repair-hint-v1",
    Some("base-url-join/1"),
    None,
    None
  )

  /** A stand-in for a live client: the local model's answers under the live model ID, reporting `d`
    * as its descriptor.
    */
  private final class Live(d: Option[ClientDescriptor], id: String = LiveId) extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = id
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
      local.complete(r).map(_.copy(modelId = id))
    override def clientDescriptor: Option[ClientDescriptor] = d
  }

  /** A wrapper (for example a limiter) that forwards the model ID and the calls but not the
    * descriptor: the trait default `None` applies.
    */
  private final class Dropping(inner: LanguageModel) extends LanguageModel {
    def modelId: String = inner.modelId
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = inner.complete(r)
  }

  /** The sample with the configuration expecting the live model ID, so a live query answers. */
  private def liveSample(): RuntimeFixtures.Sample = {
    val c = RuntimeFixtures.config(256)
    val cfg = c.copy(models = c.models.copy(synthesisModel = LiveId, verificationModel = LiveId))
    val s = RagSettings.from(cfg, RagLimits()).fold(e => sys.error(e), identity)
    RuntimeFixtures.Sample(
      RuntimeFixtures.sampleGraph(),
      RuntimeFixtures.sampleStore(s.tables),
      Some(RuntimeFixtures.sharedSemantic._1),
      s
    )
  }

  private def sha(s: String): String = Fixtures.sha256Hex(s.getBytes(StandardCharsets.UTF_8))

  test("R6-03: a live model wrapper that drops the descriptor is audited as v2 with Invalid") {
    val dropped = liveSample().ask(Question, new Dropping(new Live(Some(descriptor))))
    assert(!dropped.abstained, dropped.abstentionReason.toString)
    val a = dropped.audit
    assertEquals(a.schemaVersion, RagVersions.QueryAuditSchemaV2)
    assertEquals(a.client, Some(ClientDescriptor.Invalid))
    assert(a.schemaVersions.contains(RagVersions.QueryAuditSchemaV2))
    assert(!a.schemaVersions.contains(RagVersions.QueryAuditSchema))
    val json = QueryAudit.write(a)
    assert(
      json.endsWith(s""","client":${ClientDescriptor.canonical(ClientDescriptor.Invalid)}}"""),
      json.takeRight(200)
    )
    assertEquals(QueryAudit.read(json), Right(a))
    // the run ID is the one of a live client that reports the invalid descriptor itself, not the
    // run ID of a client-less (local-style) query on the same configuration
    val explicitInvalid = liveSample().ask(Question, new Live(Some(ClientDescriptor.Invalid))).audit
    assertEquals(a.queryRunId, explicitInvalid.queryRunId)
    assertEquals(dropped.response.provenance.runId, a.queryRunId)
    val described = liveSample().ask(Question, new Live(Some(descriptor))).audit
    assertEquals(described.client, Some(descriptor))
    assertNotEquals(a.queryRunId, described.queryRunId)
    // the answer itself is unchanged: only provenance differs
    assertEquals(
      dropped.claims.map(_.draft),
      liveSample().ask(Question, new Live(Some(descriptor))).claims.map(_.draft)
    )
  }

  test("R6-03: a live model with no descriptor at all is audited as v2 with Invalid") {
    val bare = liveSample().ask(Question, new Live(None))
    assert(!bare.abstained, bare.abstentionReason.toString)
    assertEquals(bare.audit.schemaVersion, RagVersions.QueryAuditSchemaV2)
    assertEquals(bare.audit.client, Some(ClientDescriptor.Invalid))
  }

  test("R6-03: an unconfigured, null or throwing model ID with no descriptor is not local") {
    val other = RuntimeFixtures.sample().ask(Question, new Live(None, "some-other-model"))
    assert(other.abstained, "the model ID is not the configured one")
    assertEquals(other.audit.client, Some(ClientDescriptor.Invalid))
    assertEquals(other.audit.schemaVersion, RagVersions.QueryAuditSchemaV2)
    val nullId = RuntimeFixtures.sample().ask(Question, new Live(None, null))
    assertEquals(nullId.audit.client, Some(ClientDescriptor.Invalid))
    val throwing = new LanguageModel {
      def modelId: String = throw new IllegalStateException("boom")
      def complete(r: ModelRequest): Either[ModelError, ModelResponse] =
        Left(ModelError.Unavailable("x"))
    }
    val t = RuntimeFixtures.sample().ask(Question, throwing)
    assertEquals(t.audit.client, Some(ClientDescriptor.Invalid))
    assert(!QueryAudit.write(t.audit).contains("boom"))
  }

  // the local audit bytes and run ID, captured from the code before this repair
  // P15-WO-12: core's optional `dynamoDb.evidenceLookup` (P15-WO-11) serialises as `null`, which
  // changes `configDigest` and so the run ID; the audit bytes change only by that run ID. The
  // values before P15-WO-11 are frozen below and the test shows that, with the old run ID put
  // back, the audit bytes are exactly the old ones.
  private val LocalRunId = "run-5e9fd7ba9f921c7b4aaf8bd8b96797d4"
  private val LocalAuditSha = "dec07da046e49b73ee3a1ddd4046d03b079ffd06d0ce507ba4611a4170275e36"
  private val PreWo11RunId = "run-f46c294e23b34189041871351084b410"
  private val PreWo11AuditSha = "4baf708419f9150341a5b126ce608ff390c7159cc252efce9c33da440c94e65e"
  private val PreWo11AuditShaCurrentPrompts =
    "756bfee93bfa45ad9678cb86027a478da83a710e717a6f0a22e226d01052a812"

  // P14-WO-02: the planner prompt is v2, so the audit's prompt ID and sha256 differ, and the
  // planner attempts' estimated input tokens (`TokenUsage.estimate` of the system prompt); with
  // v1's ID, sha256 and estimate put back, the bytes are those captured above (nothing else changed).
  // P14-WO-04: the same for the synthesis prompt v8 (v7's ID, sha256 and estimate put back, read
  // from the frozen v7 file).
  private val LocalAuditShaCurrentPrompts =
    "1d9ca885442aa5c68783305bbd2048050cbde358c38e83708bbaa63cb064e8e4"
  private val PlannerV1 =
    (
      "rag-planner-prompt-v1",
      "sha256:635185f3c0c6adb02a9cdab5034221324eebaa7d8a8641e06aecee5b3976d439"
    )
  private lazy val SynthesisV7Text: String = {
    val root = Iterator
      .iterate(java.nio.file.Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => java.nio.file.Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))
    val text = new String(
      java.nio.file.Files.readAllBytes(root.resolve("prompts/synthesis/answer-synthesis-v7.md")),
      StandardCharsets.UTF_8
    )
    val after = text.substring(text.indexOf("## Prompt text"))
    val start = after.indexOf("```text\n") + "```text\n".length
    after.substring(start, after.indexOf("\n```", start))
  }
  private def asCapturedPrompts(json: String): String = {
    val v1Text = Prompts.PlannerText.substring(0, Prompts.PlannerText.indexOf("\n9. "))
    val v7 = PromptSpec("rag-synthesis-prompt-v7", "", SynthesisV7Text)
    assertEquals(
      v7.sha256,
      "sha256:a6efa26ac6d9050633f9de2aca6fb0e3676983aa07d66e6505843ef6f23c846a"
    )
    val deltas = Map(
      "planner" -> (TokenUsage.estimate(v1Text) - TokenUsage.estimate(Prompts.PlannerText)),
      "synthesis" -> (TokenUsage.estimate(v7.text) - TokenUsage.estimate(Prompts.Synthesis.text))
    )
    val a = ujson.read(
      json
        .replace(Prompts.Planner.id, PlannerV1._1)
        .replace(Prompts.Planner.sha256, PlannerV1._2)
        .replace(Prompts.Synthesis.id, v7.id)
        .replace(Prompts.Synthesis.sha256, v7.sha256)
    )
    var total = 0
    a("modelCalls").arr.foreach { c =>
      val delta = deltas.getOrElse(c("stage").str, 0)
      c("attempts").arr.foreach { t =>
        t("inputTokens") = t("inputTokens").num + delta; total += delta
      }
    }
    a("inputTokens") = a("inputTokens").num + total
    ujson.write(a)
  }

  test("local model and a client-less local wrapper: v1, byte for byte as before the repair") {
    val outcome = RuntimeFixtures.sample().ask(Question)
    val local = outcome.audit
    assertEquals(local.schemaVersion, RagVersions.QueryAuditSchema)
    assertEquals(local.client, None)
    val json = QueryAudit.write(local)
    assert(!json.contains("\"client\""))
    assertEquals(local.queryRunId, LocalRunId)
    // P15-WO-12: the run ID and the answer hash (of the response JSON, which carries the run ID)
    // are the only values derived from the run ID; with both put back to their pre-P15-WO-11
    // values, the audit bytes are the frozen old ones
    val responseJson = Contracts.write(outcome.response).fold(vs => fail(vs.toString), identity)
    assertEquals(Hashing.textHash(responseJson), local.answerHash)
    val preWo11AnswerHash = Hashing.textHash(responseJson.replace(LocalRunId, PreWo11RunId))
    def preWo11(s: String): String =
      s.replace(LocalRunId, PreWo11RunId).replace(local.answerHash, preWo11AnswerHash)
    assertEquals(sha(preWo11(json)), PreWo11AuditShaCurrentPrompts)
    assertEquals(sha(preWo11(asCapturedPrompts(json))), PreWo11AuditSha)
    assertEquals(
      (sha(asCapturedPrompts(json)), sha(json)),
      (LocalAuditSha, LocalAuditShaCurrentPrompts)
    )
    val wrapped = RuntimeFixtures.sample().ask(Question, new Dropping(new LocalLanguageModel)).audit
    assertEquals(wrapped.client, None)
    assertEquals(wrapped.queryRunId, LocalRunId)
    assertEquals(sha(QueryAudit.write(wrapped)), LocalAuditShaCurrentPrompts)
    assertEquals(sha(asCapturedPrompts(QueryAudit.write(wrapped))), LocalAuditSha)
  }
}
