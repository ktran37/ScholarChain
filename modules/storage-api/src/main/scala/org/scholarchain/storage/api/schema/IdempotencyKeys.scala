package org.scholarchain.storage.api.schema

import java.time.Instant
import java.util.regex.Pattern

import org.scholarchain.core.IdFormat
import org.scholarchain.storage.api.{AttributeValue, Item, ItemKey, PutCondition, ServiceLimits}
import org.scholarchain.storage.api.StorageError
import org.scholarchain.storage.api.schema.RuntimeFields.*

/** How the original request was served. */
enum IdempotencyMode {
  case SYNC, ASYNC
}

/** One `IdempotencyKey` item: the first request seen for one client key, scoped by route and
  * caller.
  *
  * @param clientKey
  *   the client's `Idempotency-Key` header value, 1 to 255 of `[A-Za-z0-9._~:+/=-]` (no `#`, no
  *   whitespace)
  * @param requestDigest
  *   `sha256:` of the canonical request; the service defines the canonical form, which never
  *   includes the `Authorization` header or the key itself
  * @param jobId
  *   required for ASYNC; optional for SYNC (set when the service also records a sync query as a
  *   job)
  * @param expiresAt
  *   TTL, epoch seconds; `expiresAt - createdAt` within `MinTtlSeconds..MaxTtlSeconds`
  */
final case class IdempotencyRecord(
    routeId: String,
    principal: String,
    clientKey: String,
    requestDigest: String,
    mode: IdempotencyMode,
    queryId: String,
    sessionId: String,
    jobId: Option[String],
    createdAt: Instant,
    expiresAt: Long
) {

  def liveAt(now: Instant): Boolean = now.getEpochSecond < expiresAt
}

/** What a request carrying an `Idempotency-Key` must do, decided from the strongly consistent read
  * of its scoped key (`IdempotencyRecord.decide`).
  */
enum IdempotencyDecision {

  /** No live item: create one with `PutCondition.IfAbsent`. When that put is refused
    * (`ConditionFailed`), another request created it first: re-read and decide again.
    */
  case Absent

  /** A live item with the same request digest: a repeat of the same request. Serve the original
    * outcome (the stored `queryId` and `jobId`); never start a second workflow.
    */
  case Replay(stored: IdempotencyRecord)

  /** A live item with another request digest: the key was reused for a different request. Nothing
    * is written; the service reports an idempotency conflict (README error model: 409).
    */
  case Conflict(stored: IdempotencyRecord)

  /** The item has expired (read filter: treated as absent) but DynamoDB has not deleted it yet, so
    * `IfAbsent` would be refused and the key cannot be reused yet. Nothing is written; the client
    * must send a new key. (Replacing an expired item would overwrite stored data, which this
    * contract does not allow.)
    */
  case ExpiredNotPurged(stored: IdempotencyRecord)
}

/** The `IdempotencyKey` contract (P10-WO-02): scoped key, validation, item encoding and the replay
  * or conflict decision.
  */
object IdempotencyRecord {

  val SchemaVersion: String = "idempotency-key-v1"

  /** Longest client key, in bytes. */
  val ClientKeyMaxBytes: Int = 255

  /** Longest scoped key: route, principal and client key with two `#` separators. */
  val ScopedKeyMaxBytes: Int =
    RuntimeFields.RouteIdMaxBytes + RuntimeFields.PrincipalMaxBytes + ClientKeyMaxBytes + 2

  /** TTL window, `expiresAt - createdAt`: 60 seconds to 7 days. */
  val MinTtlSeconds: Long = 60L
  val MaxTtlSeconds: Long = 7L * 24 * 3600

  // Attribute names.
  val ScopedKey: String = "scopedKey"
  val RouteId: String = "routeId"
  val Principal: String = "principal"
  val ClientKey: String = "clientKey"
  val RequestDigest: String = "requestDigest"
  val Mode: String = "mode"
  val QueryId: String = "queryId"
  val SessionId: String = "sessionId"
  val JobId: String = "jobId"
  val CreatedAt: String = "createdAt"

  /** Every attribute an `IdempotencyKey` item may carry. */
  val Attributes: Vector[String] = Vector(
    ScopedKey,
    RouteId,
    Principal,
    ClientKey,
    RequestDigest,
    Mode,
    QueryId,
    SessionId,
    JobId,
    CreatedAt,
    Tables.ExpiresAt,
    Tables.SchemaVersionAttr
  )

  private val T = "IdempotencyKey"

  private val ClientKeyRe = Pattern.compile("^[A-Za-z0-9._~:+/=-]{1,255}$")

  def isClientKey(s: String): Boolean = s != null && ClientKeyRe.matcher(s).matches()

  /** The partition key value `<routeId>#<principal>#<clientKey>`. None of the three parts may
    * contain `#`, so the value splits back into exactly one triple and two callers or two routes
    * never share a key.
    */
  def scopedKey(
      routeId: String,
      principal: String,
      clientKey: String
  ): Either[StorageError, String] =
    if (!isRouteId(routeId)) Left(StorageError.Invalid(s"$T: routeId is not a route ID"))
    else if (!isPrincipal(principal)) Left(StorageError.Invalid(s"$T: principal is not valid"))
    else if (!isClientKey(clientKey))
      Left(StorageError.Invalid(s"$T: the Idempotency-Key must be 1 to 255 of [A-Za-z0-9._~:+/=-]"))
    else Right(s"$routeId#$principal#$clientKey")

  def key(routeId: String, principal: String, clientKey: String): Either[StorageError, ItemKey] =
    scopedKey(routeId, principal, clientKey).map(k =>
      ItemKey(ScopedKey -> AttributeValue.S(k), None)
    )

  def violations(r: IdempotencyRecord): Vector[String] = {
    val v = Vector.newBuilder[String]
    def check(ok: Boolean, msg: => String): Unit = if (!ok) v += msg
    scopedKey(r.routeId, r.principal, r.clientKey).left.foreach(e => v += e.message)
    check(IdFormat.isTextHash(r.requestDigest), "requestDigest must be sha256:<64 hex>")
    check(r.mode != null, "mode is required")
    check(IdFormat.isQueryId(r.queryId), "queryId is not a query ID")
    check(isSessionId(r.sessionId), "sessionId must be 1 to 128 of [A-Za-z0-9._:-]")
    check(r.jobId.forall(isJobId), "jobId must be job-<8 to 64 of [0-9A-Za-z]>")
    check(r.mode != IdempotencyMode.ASYNC || r.jobId.isDefined, "an ASYNC record carries a jobId")
    check(r.createdAt != null, "createdAt is required")
    if (r.createdAt != null) {
      val ttl = r.expiresAt - r.createdAt.getEpochSecond
      check(
        ttl >= MinTtlSeconds && ttl <= MaxTtlSeconds,
        s"expiresAt - createdAt must be $MinTtlSeconds to $MaxTtlSeconds seconds"
      )
    }
    v.result()
  }

  /** The item for `r`, written with `PutCondition.IfAbsent` only (`createCondition`). */
  def toItem(r: IdempotencyRecord): Either[StorageError, Item] =
    for {
      _ <- firstViolation(T, violations(r))
      k <- scopedKey(r.routeId, r.principal, r.clientKey)
      item = Item(
        Map(
          ScopedKey -> str(k),
          RouteId -> str(r.routeId),
          Principal -> str(r.principal),
          ClientKey -> str(r.clientKey),
          RequestDigest -> str(r.requestDigest),
          Mode -> str(r.mode.toString),
          QueryId -> str(r.queryId),
          SessionId -> str(r.sessionId),
          CreatedAt -> instant(r.createdAt),
          Tables.ExpiresAt -> num(r.expiresAt),
          Tables.SchemaVersionAttr -> str(SchemaVersion)
        ) ++ r.jobId.map(JobId -> str(_))
      )
      _ <- Either.cond(
        item.sizeBytes <= ServiceLimits.DynamoItemBytes,
        (),
        StorageError.LimitExceeded("DynamoItemBytes", s"$T item")
      )
    } yield item

  /** The only condition a writer uses: create once, never overwrite. */
  val createCondition: PutCondition = PutCondition.IfAbsent

  /** Decodes a stored item; refuses undeclared attributes, another schema version, a scoped key
    * that does not match its parts, and any record that breaks the contract.
    */
  def fromItem(item: Item): Either[StorageError, IdempotencyRecord] =
    for {
      _ <- onlyDeclared(T, item, Attributes)
      sv <- need(T, Tables.SchemaVersionAttr, item.string(Tables.SchemaVersionAttr))
      _ <- Either.cond(sv == SchemaVersion, (), StorageError.Invalid(s"$T item schema $sv"))
      k <- need(T, ScopedKey, item.string(ScopedKey))
      routeId <- need(T, RouteId, item.string(RouteId))
      principal <- need(T, Principal, item.string(Principal))
      clientKey <- need(T, ClientKey, item.string(ClientKey))
      digest <- need(T, RequestDigest, item.string(RequestDigest))
      modeName <- need(T, Mode, item.string(Mode))
      mode <- need(T, Mode, IdempotencyMode.values.find(_.toString == modeName))
      queryId <- need(T, QueryId, item.string(QueryId))
      sessionId <- need(T, SessionId, item.string(SessionId))
      jobId <- stringAt(T, item, JobId)
      createdAt <- instantAt(T, item, CreatedAt).flatMap(need(T, CreatedAt, _))
      expiresAt <- need(T, Tables.ExpiresAt, item.long(Tables.ExpiresAt))
      r = IdempotencyRecord(
        routeId,
        principal,
        clientKey,
        digest,
        mode,
        queryId,
        sessionId,
        jobId,
        createdAt,
        expiresAt
      )
      _ <- firstViolation(T, violations(r))
      expected <- scopedKey(routeId, principal, clientKey)
      _ <- Either.cond(k == expected, (), StorageError.Invalid(s"$T item: scopedKey != its parts"))
    } yield r

  /** The decision for a request with scope (`routeId`, `principal`, `clientKey`) and
    * `requestDigest`, from the strongly consistent GetItem of its scoped key at `now`:
    *   - no item: `Absent`;
    *   - an item with `expiresAt <= now`: `ExpiredNotPurged` (whatever its digest);
    *   - a live item with the same digest: `Replay`;
    *   - a live item with another digest: `Conflict`.
    *
    * `Invalid` when the request scope or digest is malformed, or the stored item is malformed or
    * belongs to another scope (a stored item is never trusted for a different key).
    */
  def decide(
      stored: Option[Item],
      routeId: String,
      principal: String,
      clientKey: String,
      requestDigest: String,
      now: Instant
  ): Either[StorageError, IdempotencyDecision] =
    for {
      k <- scopedKey(routeId, principal, clientKey)
      _ <- Either.cond(
        IdFormat.isTextHash(requestDigest),
        (),
        StorageError.Invalid(s"$T: requestDigest must be sha256:<64 hex>")
      )
      rec <- stored match {
        case None    => Right(None)
        case Some(i) => fromItem(i).map(Some(_))
      }
      _ <- rec match {
        case Some(r) if (r.routeId, r.principal, r.clientKey) != (routeId, principal, clientKey) =>
          Left(StorageError.Invalid(s"$T: the stored item is not the item of $k"))
        case _ => Right(())
      }
    } yield rec match {
      case None                                        => IdempotencyDecision.Absent
      case Some(r) if !r.liveAt(now)                   => IdempotencyDecision.ExpiredNotPurged(r)
      case Some(r) if r.requestDigest == requestDigest => IdempotencyDecision.Replay(r)
      case Some(r)                                     => IdempotencyDecision.Conflict(r)
    }

  /** Problems linking `r` to the job it names: the job must be the same query and request by the
    * same caller, and must live at least as long as the key, so a replay always finds its job.
    * Empty when the link is sound (or `r` names no job).
    */
  def jobLinkViolations(r: IdempotencyRecord, job: QueryJobRecord): Vector[String] =
    if (r.jobId.isEmpty) Vector.empty
    else
      Vector(
        Option.when(!r.jobId.contains(job.jobId))("jobId differs"),
        Option.when(r.queryId != job.queryId)("queryId differs"),
        Option.when(r.sessionId != job.sessionId)("sessionId differs"),
        Option.when(r.principal != job.principal)("principal differs"),
        Option.when(r.routeId != job.routeId)("routeId differs"),
        Option.when(r.requestDigest != job.requestDigest)("requestDigest differs"),
        Option.when(r.expiresAt > job.expiresAt)("the key outlives its job")
      ).flatten
}
