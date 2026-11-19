package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets

import munit.FunSuite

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
  private val LocalRunId = "run-f46c294e23b34189041871351084b410"
  private val LocalAuditSha = "4baf708419f9150341a5b126ce608ff390c7159cc252efce9c33da440c94e65e"

  test("local model and a client-less local wrapper: v1, byte for byte as before the repair") {
    val local = RuntimeFixtures.sample().ask(Question).audit
    assertEquals(local.schemaVersion, RagVersions.QueryAuditSchema)
    assertEquals(local.client, None)
    val json = QueryAudit.write(local)
    assert(!json.contains("\"client\""))
    assertEquals(local.queryRunId, LocalRunId)
    assertEquals(sha(json), LocalAuditSha)
    val wrapped = RuntimeFixtures.sample().ask(Question, new Dropping(new LocalLanguageModel)).audit
    assertEquals(wrapped.client, None)
    assertEquals(wrapped.queryRunId, LocalRunId)
    assertEquals(sha(QueryAudit.write(wrapped)), LocalAuditSha)
  }
}
