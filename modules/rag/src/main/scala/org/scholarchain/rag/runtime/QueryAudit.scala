package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.time.Instant

import org.scholarchain.core.*
import org.scholarchain.rag.llm.{ClientDescriptor, ModelCallRecord}
import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** One name's resolution as the audit records it. */
final case class IdentityAudit(
    queryNameHash: String,
    decision: NameDecision,
    resolvedId: Option[String],
    candidateIds: Vector[String]
)

object IdentityAudit {
  given rw: ScholarPickler.ReadWriter[IdentityAudit] = ScholarPickler.macroRW
}

/** One claim's verification as the audit records it (the claim text is stored only as a hash). */
final case class ClaimAudit(
    claimId: String,
    status: VerificationStatus,
    textHash: String,
    evidenceIds: Vector[String],
    reasons: Vector[String]
)

object ClaimAudit {
  given rw: ScholarPickler.ReadWriter[ClaimAudit] = ScholarPickler.macroRW
}

/** The audit record of one query (`rag-query-audit-v1`), the observable derivation of the answer:
  * the plan, the resolved researcher IDs, the evidence IDs, the metric versions, the graph run, the
  * prompt and model versions with token counts, the stage latencies, the verification result and
  * the answer hash. It holds no hidden model reasoning (the formats have no field for any) and no
  * claim text (only each claim's hash); the question appears as the cleaned question inside the
  * persisted plan and as `questionHash` of the raw question, and an identity abstention's
  * `abstentionReason` holds the cleaned query names (the schema title says so since repair 01, D2;
  * the format is unchanged). A failed evidence-bundle write is recorded in `storeFaults` (`evidence
  * bundle write failed: ...`, with a fixed text of `PortFaults` or `AuditWriter`, never the store's
  * message: Phase 11 repair 16) and the audit is still written (O4).
  *
  * @param graphElementRunIds
  *   the `runId`s of the graph elements read: those of the facts and, from `rag-workflow/2`, every
  *   run a template returned (`BoundedGraph.elementRunIds`; the graph serves the latest loaded run)
  *
  * @param graphRunId
  *   the active Spark run (every DynamoDB and vector read was filtered by it)
  * @param queryRunId
  *   the run ID of this query (`StableIds.runId("rag-query", ...)`), in the answer's provenance
  * @param answerHash
  *   `sha256:` of the answer JSON (`Contracts.write` output)
  * @param client
  *   the live client's `ClientDescriptor` (review P13B-R5-03): `Some` exactly when the record is
  *   `rag-query-audit-v2`. With `None` (the local model) the record is `rag-query-audit-v1` and its
  *   JSON has no `client` key, byte-identical to the record before this field existed.
  */
final case class QueryAudit(
    schemaVersion: String,
    queryId: String,
    sessionId: String,
    queryRunId: String,
    questionHash: String,
    createdAt: String,
    workflowVersion: String,
    plan: Option[QueryPlan],
    plannerFailure: Option[String],
    identities: Vector[IdentityAudit],
    resolvedResearcherIds: Vector[String],
    bundleId: Option[String],
    graphEvidenceIds: Vector[String],
    semanticEvidenceIds: Vector[String],
    metricVersions: Vector[String],
    graphRunId: Option[String],
    activeSourceVersion: Option[String],
    graphElementRunIds: Vector[String],
    prompts: Vector[PromptUse],
    schemaVersions: Vector[String],
    ruleVersions: Vector[String],
    modelCalls: Vector[ModelCallRecord],
    inputTokens: Int,
    outputTokens: Int,
    graphCalls: Vector[GraphCallRecord],
    storeFaults: Vector[String],
    stageLatencyMs: Map[String, Long],
    totalLatencyMs: Long,
    claims: Vector[ClaimAudit],
    verificationCounts: Map[String, Long],
    abstained: Boolean,
    abstentionReason: Option[String],
    answerHash: String,
    client: Option[ClientDescriptor] = None
)

object QueryAudit {

  /** The codec of every field, `client` included (written as `"client":null` when `None`). */
  private val derived: ScholarPickler.ReadWriter[QueryAudit] = ScholarPickler.macroRW

  /** The tail the derived codec writes for `client = None`; `client` is the last field. */
  private val NoClientTail = ",\"client\":null}"

  /** Writes the derived JSON, without the `client` key when it is `None`, so a `rag-query-audit-v1`
    * record keeps its exact bytes. The text is replayed into the output through the JSON parser,
    * which hands numbers over as their original digits.
    */
  private val writer: ScholarPickler.Writer[QueryAudit] = new ScholarPickler.Writer[QueryAudit] {
    def write0[V](out: upickle.core.Visitor[?, V], v: QueryAudit): V = {
      val full = ScholarPickler.write[QueryAudit](v)(using derived)
      val text =
        if (v.client.isEmpty && full.endsWith(NoClientTail))
          full.dropRight(NoClientTail.length) + "}"
        else full
      ujson.Readable.fromString(text).transform(out)
    }
  }

  /** Reads a missing `client` as `None` (its default); writes as `writer`. */
  given rw: ScholarPickler.ReadWriter[QueryAudit] = ScholarPickler.ReadWriter.join(derived, writer)

  val MaxBytes: Int = 300 * 1024

  def write(a: QueryAudit): String = ScholarPickler.write(a)

  /** Reads a stored audit record (shape only; the record is rag's, not a core contract). A
    * `rag-query-audit-v1` record with a `client`, or a `rag-query-audit-v2` record without one, is
    * refused.
    */
  def read(json: String): Either[Vector[Violation], QueryAudit] =
    Contracts.parse[QueryAudit](json).flatMap { a =>
      val v2 = a.schemaVersion == RagVersions.QueryAuditSchemaV2
      if (a.client.isDefined == v2) Right(a)
      else
        Left(
          Vector(
            Violation(
              ViolationCode.INCONSISTENT_RECORD,
              "client",
              "client is present exactly in a rag-query-audit-v2 record"
            )
          )
        )
    }
}

/** Writes the audit stage's two items through the storageApi `KeyValueStore` port:
  *   - the evidence bundle in `EvidenceBundle` (key `bundleId`, `record` = `Contracts.write` of the
  *     bundle, `IfAbsentOrEqual(contentHash)`: one bundle ID has one content);
  *   - the audit record in `QuerySession` (key `sessionId` + `queryId`, `record` = the audit JSON,
  *     `IfAbsent`, `expiresAt` = query time plus `auditTtlSeconds`, because the table is disposable
  *     with TTL by its storage schema).
  * Both carry `contentHash`, `schemaVersion` and `runId` (the active run when there is one).
  */
final class AuditWriter(store: KeyValueStore, tables: TableNames) {

  // fixed texts only: the store's message and the contract's violation messages never leave rag
  // (rag-port-failure/1, Phase 11 repair 16)
  private def table(t: TableSchema): Either[String, String] =
    tables.of(t).left.map(_ => s"no table name is configured for ${t.id}")

  private def failed(e: StorageError): String = PortFaults.text(PortFaults.Port.KEY_VALUE, e)

  private def common(
      record: String,
      schema: String,
      runId: Option[String]
  ): Map[String, AttributeValue] =
    Map(
      Tables.Record -> AttributeValue.S(record),
      Tables.ContentHash -> AttributeValue.S(Hashing.textHash(record)),
      Tables.SchemaVersionAttr -> AttributeValue.S(schema)
    ) ++ runId.map(r => Tables.RunIdAttr -> AttributeValue.S(r))

  def writeBundle(b: EvidenceBundle, runId: Option[String]): Either[String, ItemPutOutcome] =
    for {
      name <- table(Tables.EvidenceBundle)
      json <- Contracts
        .write(b)
        .left
        .map(vs => s"bundle invalid: ${vs.take(2).map(v => s"${v.path} ${v.code}").mkString("; ")}")
      item = Item(
        common(json, SchemaVersions.EvidenceBundle.current, runId) + ("bundleId" -> AttributeValue
          .S(b.bundleId))
      )
      _ <- Either.cond(
        item.sizeBytes <= ServiceLimits.DynamoItemBytes,
        (),
        "the bundle item exceeds 400 KB"
      )
      out <- store
        .put(name, item, PutCondition.IfAbsentOrEqual(Tables.ContentHash))
        .left
        .map(failed)
    } yield out

  def writeAudit(a: QueryAudit, at: Instant, ttlSeconds: Long): Either[String, ItemPutOutcome] =
    for {
      name <- table(Tables.QuerySession)
      json = QueryAudit.write(a)
      _ <- Either.cond(
        json.getBytes(StandardCharsets.UTF_8).length <= QueryAudit.MaxBytes,
        (),
        "the audit record exceeds its bound"
      )
      item = Item(
        common(json, a.schemaVersion, a.graphRunId) ++ Map(
          "sessionId" -> AttributeValue.S(a.sessionId),
          "queryId" -> AttributeValue.S(a.queryId),
          Tables.ExpiresAt -> AttributeValue.num(at.getEpochSecond + ttlSeconds)
        )
      )
      out <- store.put(name, item, PutCondition.IfAbsent).left.map(failed)
    } yield out
}
