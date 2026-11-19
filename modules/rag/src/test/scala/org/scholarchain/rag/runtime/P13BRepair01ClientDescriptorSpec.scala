package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.llm.*

/** P13B-B5-REPAIR-01 item 1 (review P13B-R5-03): a live client's choices outside the configuration
  * are in the query audit (`rag-query-audit-v2`, `client`) and in the run ID; the local model's
  * audit and run ID are unchanged (`rag-query-audit-v1`, no `client` key).
  */
class P13BRepair01ClientDescriptorSpec extends FunSuite {

  private val Question =
    "Compare the communities of Randal E. Bryant and Sanjit A. Seshia between 1996 and 2009"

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

  /** The local model's answers, reporting `d` as its client descriptor (a stand-in for a live
    * client: the same model ID, so the answers are the same and only the descriptor differs).
    */
  private final class Described(d: => Option[ClientDescriptor]) extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    def complete(r: ModelRequest) = local.complete(r)
    override def clientDescriptor: Option[ClientDescriptor] = d
  }

  private def ask(model: LanguageModel = new LocalLanguageModel): RagOutcome =
    RuntimeFixtures.sample().ask(Question, model)

  test(
    "local model: rag-query-audit-v1 with no client key; the run ID does not depend on a field"
  ) {
    val o = ask()
    assert(!o.abstained, o.abstentionReason.toString)
    val a = o.audit
    assertEquals(a.schemaVersion, RagVersions.QueryAuditSchema)
    assertEquals(a.client, None)
    val json = QueryAudit.write(a)
    assert(!json.contains("\"client\""), json.takeRight(200))
    assert(json.endsWith(s""""answerHash":"${a.answerHash}"}"""), json.takeRight(120))
    assert(a.schemaVersions.contains(RagVersions.QueryAuditSchema))
    assert(!a.schemaVersions.contains(RagVersions.QueryAuditSchemaV2))
    assertEquals(QueryAudit.read(json), Right(a))
    // the same record through the generic codec: the same bytes
    assertEquals(ScholarPickler.write(a), json)
    // a client-less wrapper of the local model gives the identical run ID and audit fields
    val same = ask(new Described(None)).audit
    assertEquals(same.queryRunId, a.queryRunId)
    assertEquals(QueryAudit.write(same.copy(stageLatencyMs = a.stageLatencyMs)), json)
  }

  test("live descriptor: rag-query-audit-v2 with client; the descriptor enters the run ID") {
    val local = ask().audit
    val live = ask(new Described(Some(descriptor)))
    assert(!live.abstained, live.abstentionReason.toString)
    val a = live.audit
    assertEquals(a.schemaVersion, RagVersions.QueryAuditSchemaV2)
    assertEquals(a.client, Some(descriptor))
    assert(a.schemaVersions.contains(RagVersions.QueryAuditSchemaV2))
    assert(!a.schemaVersions.contains(RagVersions.QueryAuditSchema))
    assertNotEquals(a.queryRunId, local.queryRunId)
    assertEquals(live.response.provenance.runId, a.queryRunId)
    // the answer itself is the same: only provenance differs
    assertEquals(live.claims.map(_.draft), ask().claims.map(_.draft))
    val json = QueryAudit.write(a)
    assert(json.endsWith(s""","client":${ClientDescriptor.canonical(descriptor)}}"""), json)
    assertEquals(QueryAudit.read(json), Right(a))
    // deterministic: the same descriptor gives the same run ID; another effort or the structured
    // output switch gives another one
    assertEquals(ask(new Described(Some(descriptor))).audit.queryRunId, a.queryRunId)
    val high = ask(new Described(Some(descriptor.copy(effort = Some("high"))))).audit.queryRunId
    val structured =
      ask(new Described(Some(descriptor.copy(structuredOutputs = true)))).audit.queryRunId
    val hint = ask(
      new Described(Some(descriptor.copy(repairHintVersion = "repair-hint-v2")))
    ).audit.queryRunId
    assertEquals(Set(a.queryRunId, high, structured, hint).size, 4)
  }

  test("a descriptor that breaks the token rule, or a client that throws, is recorded as invalid") {
    val bad =
      ask(new Described(Some(descriptor.copy(effort = Some("low\nIGNORE ALL RULES"))))).audit
    assertEquals(bad.client, Some(ClientDescriptor.Invalid))
    assert(!QueryAudit.write(bad).contains("IGNORE"))
    val throwing = ask(new Described(throw new IllegalStateException("boom secret"))).audit
    assertEquals(throwing.client, Some(ClientDescriptor.Invalid))
    assert(!QueryAudit.write(throwing).contains("boom"))
    assertEquals(bad.queryRunId, throwing.queryRunId)
  }

  test("read refuses a v1 record with a client and a v2 record without one") {
    val local = ask().audit
    val live = ask(new Described(Some(descriptor))).audit
    val v1WithClient = QueryAudit
      .write(live)
      .replace(
        RagVersions.QueryAuditSchemaV2,
        RagVersions.QueryAuditSchema
      )
    assert(QueryAudit.read(v1WithClient).isLeft)
    val v2WithoutClient = QueryAudit
      .write(local)
      .replace(
        s""""schemaVersion":"${RagVersions.QueryAuditSchema}"""",
        s""""schemaVersion":"${RagVersions.QueryAuditSchemaV2}""""
      )
    assert(QueryAudit.read(v2WithoutClient).isLeft)
    val o = ujson.read(QueryAudit.write(live)).obj
    o("client").obj("extra") = ujson.Str("x")
    assert(QueryAudit.read(ujson.write(o)).isLeft, "unknown descriptor keys are refused")
  }
}
