package org.scholarchain.storage.api.schema

import java.nio.charset.StandardCharsets

import org.scholarchain.core.{SchemaVersion, SchemaVersions}
import org.scholarchain.storage.api.StorageError

/** DynamoDB key attribute type. */
enum KeyType {
  case S, N
}

final case class KeyAttribute(name: String, tpe: KeyType)

/** One logical DynamoDB table. The physical name comes from configuration (`TableNames`).
  *
  * @param id
  *   logical name (`RunLedger`, or the `LoadEntry.name` of a Spark loader table)
  * @param ttlAttribute
  *   the TTL attribute (epoch seconds, `N`), only on `disposable` tables
  * @param disposable
  *   true when every item can be rebuilt or may be lost without losing evidence
  * @param accessPatterns
  *   the reads the keys are designed for
  * @param writeRule
  *   the conditional-write rule every writer follows
  * @param recordContract
  *   for a loader table, the core `SchemaVersions` contract of the records its items hold (P11-
  *   REPAIR-11: the object itself, never a version literal, so a core bump is seen here)
  */
final case class TableSchema(
    id: String,
    partitionKey: KeyAttribute,
    sortKey: Option[KeyAttribute],
    ttlAttribute: Option[String],
    disposable: Boolean,
    accessPatterns: Vector[String],
    writeRule: String,
    recordContract: Option[SchemaVersion] = None
) {

  /** The version a writer of this table's records emits now (`recordContract.current`). Items keep
    * the version of the record they store (an item loaded from a `researcher-resolution-v1` entry
    * says `researcher-resolution-v1`), so this is not the version of every stored item.
    */
  def recordSchemaVersion: Option[String] = recordContract.map(_.current)

  /** Every record version this table's items may hold, ascending (`recordContract.readable`). */
  def readableRecordVersions: Vector[String] =
    recordContract.fold(Vector.empty[String])(_.readable.toVector.sorted)

  /** True when `version` is a version the table's core contract can read (exact match). */
  def readsRecordVersion(version: String): Boolean = recordContract.exists(_.supports(version))
}

object TableSchema {

  /** Problems with a table definition: TTL on data that is not disposable, blank or repeated key
    * names, no access pattern.
    */
  def violations(t: TableSchema): Vector[String] = {
    val names = Vector(t.partitionKey.name) ++ t.sortKey.map(_.name) ++ t.ttlAttribute
    (if (t.ttlAttribute.isDefined && !t.disposable)
       Vector(s"${t.id}: TTL is allowed only on disposable data")
     else Vector.empty) ++
      (if (names.exists(n => n == null || n.trim.isEmpty)) Vector(s"${t.id}: blank attribute name")
       else Vector.empty) ++
      (if (names.distinct.size != names.size) Vector(s"${t.id}: key and TTL names must differ")
       else Vector.empty) ++
      (if (t.accessPatterns.isEmpty) Vector(s"${t.id}: no access pattern") else Vector.empty)
  }
}

/** DynamoDB table definitions (README Phase 7 "DynamoDB"). Tables are created by Terraform from
  * these definitions (infra-engineer); storage only reads and writes them.
  *
  * Common attributes: `contentHash` (`sha256:` of the stored record text), `record` (the exact core
  * JSON line, `Contracts.write` output), `schemaVersion`, `runId`, `version` (state-machine items
  * only), `expiresAt` (TTL, disposable tables only).
  *
  * ResearcherMetricCache is NOT defined: the Spark loader table `researcher-metrics` (partition
  * `researcherId`, sort `runKey` = `<run>#<window>`) already answers the bounded runtime lookup
  * "metrics of researcher R in window W of the active run" with one GetItem, so a second copy would
  * be a cache with nothing to cache.
  */
object Tables {

  val ContentHash: String = "contentHash"
  val Record: String = "record"
  val SchemaVersionAttr: String = "schemaVersion"
  val RunIdAttr: String = "runId"
  val Version: String = "version"
  val ExpiresAt: String = "expiresAt"
  val Status: String = "status"

  /** Sort key of every Spark loader table: `<run>`, `<run>#<window label>` or `<run>#<work ID>`. */
  val RunKey: String = "runKey"

  private def s(name: String) = KeyAttribute(name, KeyType.S)

  val RunLedger: TableSchema = TableSchema(
    "RunLedger",
    s("runId"),
    Some(s("step")),
    None,
    disposable = false,
    Vector(
      "GetItem(runId, step): the state of one load step of one run",
      "Query(runId): every step of one run, to resume or report a load"
    ),
    "a step is created with attribute_not_exists; a state change is IfVersion(version) and " +
      "writes version + 1; COMPLETED is terminal; the run step carries the load lease " +
      "(leaseOwner, leaseExpiresAt epoch seconds), taken and renewed with IfVersion; the content " +
      "step binds the run ID to its CSV and JSON-lines entry hashes: PINNED once with " +
      "attribute_not_exists before any data write, never changed; each vector embedding batch " +
      "(step vector-batch#<batch id>) is created with attribute_not_exists, moved with " +
      "IfVersion(version) through STARTED, FAILED and COMPLETED (terminal), and carries its " +
      "attempts, retries, member counts and failure reasons"
  )

  val EntityLinkCache: TableSchema = TableSchema(
    "EntityLinkCache",
    s("sourceRef"),
    Some(s("policyVersion")),
    Some(ExpiresAt),
    disposable = true,
    Vector(
      "GetItem(sourceRef, policyVersion): the researcher a source author or mention reference " +
        "resolves to under one resolution policy"
    ),
    "IfAbsentOrEqual(contentHash): rebuilt from the resolver output; a different value for the " +
      "same key and policy is refused, never overwritten"
  )

  val QuerySession: TableSchema = TableSchema(
    "QuerySession",
    s("sessionId"),
    Some(s("queryId")),
    Some(ExpiresAt),
    disposable = true,
    Vector(
      "Query(sessionId): the queries of one session in order",
      "GetItem(sessionId, queryId): one query of a session"
    ),
    "IfAbsent: one item per query, never rewritten"
  )

  val EvidenceBundle: TableSchema = TableSchema(
    "EvidenceBundle",
    s("bundleId"),
    None,
    None,
    disposable = false,
    Vector("GetItem(bundleId): the evidence bundle an answer links to"),
    "IfAbsentOrEqual(contentHash): a bundle ID hashes its evidence IDs, so one ID has one content"
  )

  val ArtifactRegistry: TableSchema = TableSchema(
    "ArtifactRegistry",
    s("artifactType"),
    Some(s("artifactId")),
    None,
    disposable = false,
    Vector(
      "Query(artifactType): every artifact of one type (spark-run-load, ...)",
      "GetItem(artifactType, artifactId): one artifact",
      "GetItem(active, spark-run): the active run pointer read by runtime services",
      "GetItem(graph-writer, neptune): the graph-writer lease and high-water mark, read and " +
        "written by the storage loader only"
    ),
    "artifact records IfAbsentOrEqual(contentHash); the active pointer and the graph-writer item " +
      "IfAbsent when first written, then IfVersion(version)"
  )

  /** `artifactType` of a completed Spark run load record (`artifactId` = the run ID). */
  val SparkRunLoadType: String = "spark-run-load"

  /** The active run pointer: `artifactType` `active`, `artifactId` `spark-run`, attributes `runId`,
    * `sourceVersion` (the run's dataset snapshot) and `version` (IfVersion state machine).
    *
    * Writer (Phase 7 human decision "Loader on completion"): the storage loader, and only after a
    * run's report and its `spark-run-load` record are stored and its RunLedger run step is
    * COMPLETED. The first pointer is written with IfAbsent, every later one with IfVersion; a lost
    * race re-reads the pointer and checks the order again; the pointer never moves to a run that is
    * not newer (`RunOrder`). There is no human review before a run is served, and the graph cannot
    * be returned to an older run.
    *
    * Runtime read contract (review round 11 N1):
    *   - Neptune serves the latest LOADED run. It is one shared graph, and every load replaces the
    *     single-cardinality properties (including `runId`) of the elements it writes, so the graph
    *     changes while a load runs, before the pointer moves. Graph reads therefore do not filter
    *     on the pointer's `runId`: they read the graph as it is. An element that a newer run no
    *     longer has stays with its old `runId` until a human graph repair.
    *   - DynamoDB loader tables (sort key `runKey` starts with the run ID) and vectors (metadata
    *     `runId`, key `<runId>/<summaryId>`) are run-scoped and stay filtered by the pointer's
    *     `runId`.
    *   - During a load the graph may already hold the new run's values while the tables and vectors
    *     still answer for the active run; that window is an accepted consequence of the decision.
    */
  val ActiveType: String = "active"
  val ActiveSparkRun: String = "spark-run"
  val SourceVersionAttr: String = "sourceVersion"

  /** The graph-writer item: `artifactType` `graph-writer`, `artifactId` `neptune`, written only by
    * the storage loader (review round 11 N1 and N2). One item for the one shared graph:
    *   - `highWaterRunId`, `highWaterSourceVersion`: the newest run that has started writing the
    *     graph. A loader refuses any run not newer than it (`RunOrder`), and moves it to its own
    *     run in the same conditional write that takes the lease, before any graph write;
    *   - `leaseOwner`, `leaseRunId`, `leaseExpiresAt` (epoch seconds): the one graph-wide writer
    *     lease, held across the Neptune phase of a load and absent when free;
    *   - `version`: IfAbsent for the first item, IfVersion for every change.
    */
  val GraphWriterType: String = "graph-writer"
  val GraphWriterNeptune: String = "neptune"
  val HighWaterRunIdAttr: String = "highWaterRunId"
  val HighWaterSourceVersionAttr: String = "highWaterSourceVersion"
  val LeaseOwnerAttr: String = "leaseOwner"
  val LeaseRunIdAttr: String = "leaseRunId"
  val LeaseExpiresAtAttr: String = "leaseExpiresAt"

  /** The five application tables. */
  val control: Vector[TableSchema] =
    Vector(RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry)

  // ---- query runtime tables (P10-WO-02) --------------------------------------------------------

  /** Asynchronous query jobs (`POST /v1/query`, `GET /v1/jobs/{jobId}`). Item contract, states and
    * transitions: `QueryJobRecord`, `JobState`. `QuerySession` is write-once and cannot hold state
    * changes, so a job is its own item.
    *
    * Disposable: a job is operational state. Its evidence is in `EvidenceBundle` (kept) and its
    * audit in `QuerySession` (TTL); losing an expired job loses no evidence.
    */
  val QueryJob: TableSchema = TableSchema(
    "QueryJob",
    s(QueryJobRecord.JobId),
    None,
    Some(ExpiresAt),
    disposable = true,
    Vector(
      "GetItem(jobId): the state, stage, timestamps, error and result link of one job; the reader " +
        "treats an item with expiresAt <= now as absent"
    ),
    "a job is created QUEUED at version 1 with IfAbsent; every state change is IfVersion(version) " +
      "and writes version + 1 (JobState.Allowed; RUNNING -> RUNNING changes the stage); SUCCEEDED, " +
      "FAILED, TIMED_OUT and CANCELLED are terminal; identity, createdAt and expiresAt never " +
      "change; a refused IfVersion is re-read and decided again, never retried blind"
  )

  /** Idempotency records of `POST` routes (`Idempotency-Key`). Item contract and the replay or
    * conflict rule: `IdempotencyRecord`, `IdempotencyDecision`.
    *
    * Disposable: a key only guards retries within its TTL window; losing an expired key loses no
    * evidence.
    */
  val IdempotencyKey: TableSchema = TableSchema(
    "IdempotencyKey",
    s(IdempotencyRecord.ScopedKey),
    None,
    Some(ExpiresAt),
    disposable = true,
    Vector(
      "GetItem(scopedKey = <routeId>#<principal>#<clientKey>): the first request seen for one " +
        "client key of one caller on one route; the reader treats an item with expiresAt <= now " +
        "as absent"
    ),
    "IfAbsent only: one item per scoped key, never rewritten, never replaced, even after expiry; " +
      "a live item with the same requestDigest is a replay, with another digest a conflict"
  )

  /** The query runtime tables. They are NOT in `all`: `all` is exactly the sixteen logical tables
    * of core's `config-v1` `dynamoDb` section (`DynamoDbConfig.LogicalTableIds`), which does not
    * name these two yet. `TableNames` accepts them (`defined`).
    */
  val queryRuntime: Vector[TableSchema] = Vector(QueryJob, IdempotencyKey)

  // ---- shared evidence lookup (P15-WO-04a item 6) -----------------------------------------------

  /** The shared evidence ID to bundle lookup that the API writes and reads, so
    * `GET /v1/evidence/{evidenceId}` finds the bundle from any API task (human decision 2026-11-20
    * "Shared lookup table"; binding design
    * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`; table created by
    * Terraform, P15-WO-10; config key `dynamoDb.evidenceLookup`, core
    * `DynamoDbConfig.EvidenceLookupTable`). Item contract: `EvidenceLookupRecord`.
    *
    *   - Partition key `lookupKey` = core `StableIds.evidenceLookupKey(principal, evidenceId)`
    *     (`el-<32 hex>`), the one function the writer and the reader both call; no sort key.
    *   - Attributes `bundleId` (the `EvidenceBundle` key, `eb-...`), `expiresAt` (TTL, epoch
    *     seconds, at least the job's) and `schemaVersion`.
    *   - Disposable: operational, like the job tables; the bundle itself stays in `EvidenceBundle`.
    *
    * NOT in `all` (the sixteen `config-v1` tables, `DynamoDbConfig.LogicalTableIds`) and not in
    * `queryRuntime` (core's `queryRuntimeByLogicalId`); `TableNames` accepts it (`defined`) and
    * does not require it, so a configuration without `dynamoDb.evidenceLookup` still builds its
    * names.
    */
  val EvidenceLookup: TableSchema = TableSchema(
    "EvidenceLookup",
    s(EvidenceLookupRecord.LookupKey),
    None,
    Some(ExpiresAt),
    disposable = true,
    Vector(
      "GetItem(lookupKey = StableIds.evidenceLookupKey(principal, evidenceId)): the bundle one " +
        "caller's evidence ID belongs to; the reader treats an item with expiresAt <= now as absent"
    ),
    "IfAbsentEqualOrLonger(bundleId, expiresAt) (design amendment 1, P15-WO-13): one evidence ID " +
      "under one principal maps to one bundle at a time; absent is Created; an equal bundleId is " +
      "Unchanged (nothing written, expiresAt not moved); another bundleId with a strictly earlier " +
      "expiresAt is replaced (an expired item not yet deleted by TTL too); another bundleId " +
      "expiring at the same time or later is refused, never overwritten; one atomic conditional " +
      "put, so racing writers converge on the longest-lived bundle"
  )

  private def loader(
      entry: String,
      partition: String,
      runKey: String,
      contract: SchemaVersion,
      patterns: String*
  ): TableSchema =
    TableSchema(
      entry,
      s(partition),
      Some(s(RunKey)),
      None,
      disposable = false,
      patterns.toVector,
      s"loader: BatchGetItem then BatchWriteItem of absent keys only; an existing key with another " +
        s"contentHash is a rejected item, never overwritten. runKey = $runKey",
      Some(contract)
    )

  private val windowed = "<runId>#<windowStart>-<windowEnd>"

  /** The Spark loader tables, one per DYNAMODB `LoadEntry.name` of `load-manifest-v1`. Each names
    * its core record contract; a load entry is accepted when its `schemaVersion` is one the
    * contract can read (`TableSchema.readsRecordVersion`), so `researcher-resolution` and
    * `researcher-uncertainty` take both v1 (stored runs) and v2 (Spark after P11-REPAIR-10).
    */
  val loaderTables: Vector[TableSchema] = Vector(
    loader(
      "researcher-metrics",
      "researcherId",
      windowed,
      SchemaVersions.ResearcherMetrics,
      "GetItem(researcherId, run#window): collaboration metrics of one researcher in one window",
      "Query(researcherId, begins_with run#): every window of one researcher"
    ),
    loader(
      "researcher-resolution",
      "researcherId",
      "<runId>",
      SchemaVersions.ResearcherResolution,
      "GetItem(researcherId, run): resolution status, mentions and links of one researcher"
    ),
    loader(
      "researcher-uncertainty",
      "researcherId",
      windowed,
      SchemaVersions.ResearcherUncertainty,
      "GetItem(researcherId, run#window): uncertain-coauthor shares of one researcher"
    ),
    loader(
      "component-membership",
      "researcherId",
      windowed,
      SchemaVersions.ComponentMembership,
      "GetItem(researcherId, run#window): the component of one researcher"
    ),
    loader(
      "community-membership",
      "researcherId",
      windowed,
      SchemaVersions.CommunityMembership,
      "GetItem(researcherId, run#window): the community of one researcher"
    ),
    loader(
      "bridges",
      "researcherId",
      windowed,
      SchemaVersions.BridgeRecord,
      "GetItem(researcherId, run#window): bridge measures of one researcher"
    ),
    loader(
      "coreness",
      "researcherId",
      windowed,
      SchemaVersions.CorenessRecord,
      "GetItem(researcherId, run#window): coreness of one researcher"
    ),
    loader(
      "path-evidence",
      "pathId",
      "<runId>",
      SchemaVersions.PathEvidence,
      "GetItem(pathId, run): one bounded collaboration path with its hops"
    ),
    loader(
      "edge-support",
      "edgeId",
      "<runId>#<workId>",
      SchemaVersions.EdgeSupportRecord,
      "Query(edgeId, begins_with run#): the supporting works of one COAUTHORED_WITH edge (the " +
        "representativeWorkIdsRef pointer edge-support/<edgeId>)"
    ),
    loader(
      "affiliation-edges",
      "edgeId",
      "<runId>",
      SchemaVersions.AffiliationEdge,
      "GetItem(edgeId, run): the AFFILIATED_WITH edge record with its join basis (edgeId = the " +
        "Neptune AFFILIATED_WITH :ID)"
    ),
    loader(
      "work-topic-links",
      "edgeId",
      "<runId>",
      SchemaVersions.WorkTopicLink,
      "GetItem(edgeId, run): the HAS_TOPIC link record (edgeId = the Neptune HAS_TOPIC :ID, " +
        "StableIds.hasTopicEdgeId)"
    )
  )

  def loaderTable(entryName: String): Option[TableSchema] = loaderTables.find(_.id == entryName)

  /** The sixteen `config-v1` tables: the control tables and the Spark loader tables. */
  val all: Vector[TableSchema] = control ++ loaderTables

  /** Every table storage defines: `all`, the query runtime tables and the shared evidence lookup.
    */
  val defined: Vector[TableSchema] = all ++ queryRuntime :+ EvidenceLookup
}

/** Logical table ID to physical table name, built from configuration by the composition root. A
  * physical name is 3 to 255 characters of `[A-Za-z0-9_.-]` (CreateTable naming rules); physical
  * names are distinct.
  */
final case class TableNames private (physical: Map[String, String]) {

  def of(t: TableSchema): Either[StorageError, String] =
    physical.get(t.id).toRight(StorageError.Invalid(s"no table name configured for ${t.id}"))
}

object TableNames {

  private val NameRe = "^[A-Za-z0-9_.-]{3,255}$".r

  def of(physical: Map[String, String]): Either[StorageError, TableNames] =
    if (physical == null) Left(StorageError.Invalid("table names are required"))
    else
      physical.toVector.sortBy(_._1).collectFirst {
        case (k, v) if v == null || !NameRe.matches(v) =>
          StorageError.Invalid(s"table name for $k must be 3 to 255 of [A-Za-z0-9_.-]")
        case (k, _) if !Tables.defined.exists(_.id == k) =>
          StorageError.Invalid(s"$k is not a logical table")
      } match {
        case Some(e)                                             => Left(e)
        case None if physical.values.toSet.size != physical.size =>
          Left(StorageError.Invalid("physical table names must be distinct"))
        case None => Right(new TableNames(physical))
      }

  /** UTF-8 byte length, for key-length checks. */
  def bytes(s: String): Int = s.getBytes(StandardCharsets.UTF_8).length
}
