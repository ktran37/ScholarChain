package org.scholarchain.storage.api.schema

import java.nio.charset.StandardCharsets
import java.time.Instant

import org.scholarchain.core.{Hashing, IdFormat}
import org.scholarchain.storage.api.{AttributeValue, Item, ItemKey, PutCondition, ServiceLimits}
import org.scholarchain.storage.api.StorageError
import org.scholarchain.storage.api.schema.RuntimeFields.*

/** The state of one asynchronous query job (`Tables.QueryJob`, attribute `status`).
  *
  * {{{
  *   QUEUED  -> RUNNING | FAILED | TIMED_OUT | CANCELLED
  *   RUNNING -> RUNNING (a new stage) | SUCCEEDED | FAILED | TIMED_OUT | CANCELLED
  *   SUCCEEDED, FAILED, TIMED_OUT, CANCELLED: terminal, never left
  * }}}
  */
enum JobState {
  case QUEUED, RUNNING, SUCCEEDED, FAILED, TIMED_OUT, CANCELLED

  def terminal: Boolean = JobState.Terminal.contains(this)
}

object JobState {

  val Terminal: Set[JobState] = Set(SUCCEEDED, FAILED, TIMED_OUT, CANCELLED)

  /** The legal moves. `RUNNING -> RUNNING` records a stage change and must change the stage. */
  val Allowed: Map[JobState, Set[JobState]] = Map(
    QUEUED -> Set(RUNNING, FAILED, TIMED_OUT, CANCELLED),
    RUNNING -> Set(RUNNING, SUCCEEDED, FAILED, TIMED_OUT, CANCELLED),
    SUCCEEDED -> Set.empty,
    FAILED -> Set.empty,
    TIMED_OUT -> Set.empty,
    CANCELLED -> Set.empty
  )

  def canMove(from: JobState, to: JobState): Boolean = Allowed(from).contains(to)

  /** The state named exactly `name`; any other text (other case, blank, null) is `None`. */
  def fromName(name: String): Option[JobState] = values.find(_.toString == name)
}

/** A typed job error: a code token (`[A-Z][A-Z0-9_]{0,63}`, for example `DOWNSTREAM_TIMEOUT`) and a
  * short single-line message of at most `QueryJobRecord.MaxErrorMessageBytes` bytes. No stack
  * trace, no exception text, no secret (`RuntimeFields.traceLike`, `RuntimeFields.secretLike`).
  */
final case class JobError(code: String, message: String)

/** The result link of a SUCCEEDED job.
  *
  * The audit of the query is the `QuerySession` item (`job.sessionId`, `job.queryId`); the evidence
  * bundle, when the answer has one, is the `EvidenceBundle` item `bundleId`.
  *
  * @param answerHash
  *   `sha256:` of the answer JSON (`Contracts.write` output), equal to the audit's `answerHash`
  * @param bundleId
  *   the `EvidenceBundle` key (`eb-...`); absent when the answer abstained with no evidence
  * @param answerRecord
  *   the answer JSON itself, inline, at most `QueryJobRecord.MaxAnswerRecordBytes` bytes; when
  *   present its `Hashing.textHash` must equal `answerHash`. Absent when the answer is kept
  *   elsewhere by the service.
  */
final case class JobResult(
    answerHash: String,
    bundleId: Option[String],
    answerRecord: Option[String]
)

/** One `QueryJob` item.
  *
  * @param requestDigest
  *   `sha256:` of the canonical request (the same digest as the job's `IdempotencyKey` item)
  * @param principal
  *   the authenticated caller's non-secret name; only that caller may read the job
  * @param routeId
  *   the route that created the job (for example `query.v1`)
  * @param version
  *   the IfVersion counter: 1 at creation, +1 on every transition
  * @param stage
  *   the current workflow stage token (for example `CLAIM_VERIFICATION`); storage checks its shape
  *   only, the stage names belong to the workflow
  * @param expiresAt
  *   TTL, epoch seconds; fixed at creation and never changed
  */
final case class QueryJobRecord(
    jobId: String,
    queryId: String,
    sessionId: String,
    principal: String,
    routeId: String,
    requestDigest: String,
    state: JobState,
    version: Long,
    stage: Option[String],
    createdAt: Instant,
    updatedAt: Instant,
    startedAt: Option[Instant],
    finishedAt: Option[Instant],
    expiresAt: Long,
    error: Option[JobError],
    result: Option[JobResult]
) {

  /** Live at `now`: `now` is before `expiresAt`. An expired item is treated as absent by every read
    * (DynamoDB deletes expired items only days later).
    */
  def liveAt(now: Instant): Boolean = now.getEpochSecond < expiresAt
}

/** A write to perform: the item and its put condition. */
final case class JobWrite(record: QueryJobRecord, item: Item, condition: PutCondition)

/** The `QueryJob` contract (P10-WO-02): validation, item encoding, creation and transitions. */
object QueryJobRecord {

  val SchemaVersion: String = "query-job-v1"

  val MaxErrorMessageBytes: Int = 512

  /** The inline answer: at most 300 KB, so the whole item stays below the 400 KB item limit. */
  val MaxAnswerRecordBytes: Int = 300 * 1024

  /** TTL window, `expiresAt - createdAt`: 60 seconds to 30 days. */
  val MinTtlSeconds: Long = 60L
  val MaxTtlSeconds: Long = 30L * 24 * 3600

  // Attribute names.
  val JobId: String = "jobId"
  val QueryId: String = "queryId"
  val SessionId: String = "sessionId"
  val Principal: String = "principal"
  val RouteId: String = "routeId"
  val RequestDigest: String = "requestDigest"
  val Stage: String = "stage"
  val CreatedAt: String = "createdAt"
  val UpdatedAt: String = "updatedAt"
  val StartedAt: String = "startedAt"
  val FinishedAt: String = "finishedAt"
  val ErrorCode: String = "errorCode"
  val ErrorMessage: String = "errorMessage"
  val ResultAnswerHash: String = "resultAnswerHash"
  val ResultBundleId: String = "resultBundleId"
  val ResultRecord: String = "resultRecord"

  /** Every attribute a `QueryJob` item may carry. */
  val Attributes: Vector[String] = Vector(
    JobId,
    QueryId,
    SessionId,
    Principal,
    RouteId,
    RequestDigest,
    Tables.Status,
    Tables.Version,
    Stage,
    CreatedAt,
    UpdatedAt,
    StartedAt,
    FinishedAt,
    Tables.ExpiresAt,
    ErrorCode,
    ErrorMessage,
    ResultAnswerHash,
    ResultBundleId,
    ResultRecord,
    Tables.SchemaVersionAttr
  )

  private val T = "QueryJob"

  private def bytes(s: String): Int = s.getBytes(StandardCharsets.UTF_8).length

  def key(jobId: String): ItemKey = ItemKey(JobId -> AttributeValue.S(jobId), None)

  def errorViolations(e: JobError): Vector[String] =
    (if (!isToken(e.code)) Vector("errorCode must be 1 to 64 of [A-Z0-9_], starting with a letter")
     else Vector.empty) ++
      (if (e.message == null || e.message.trim.isEmpty) Vector("errorMessage is blank")
       else if (bytes(e.message) > MaxErrorMessageBytes)
         Vector(s"errorMessage is longer than $MaxErrorMessageBytes bytes")
       else if (traceLike(e.message)) Vector("errorMessage looks like a stack trace")
       else if (secretLike(e.message)) Vector("errorMessage looks like it holds a secret")
       else Vector.empty)

  def resultViolations(r: JobResult): Vector[String] =
    (if (!IdFormat.isTextHash(r.answerHash)) Vector("resultAnswerHash must be sha256:<64 hex>")
     else Vector.empty) ++
      (if (r.bundleId.exists(b => !IdFormat.isBundleId(b))) Vector("resultBundleId is not eb-...")
       else Vector.empty) ++
      (r.answerRecord match {
        case None                                       => Vector.empty
        case Some(a) if a == null || a.isEmpty          => Vector("resultRecord is empty")
        case Some(a) if bytes(a) > MaxAnswerRecordBytes =>
          Vector(s"resultRecord is longer than $MaxAnswerRecordBytes bytes")
        case Some(a) if Hashing.textHash(a) != r.answerHash =>
          Vector("resultRecord does not hash to resultAnswerHash")
        case Some(_) => Vector.empty
      })

  /** Every rule a stored job must satisfy; empty when the record is valid. */
  def violations(r: QueryJobRecord): Vector[String] = {
    val v = Vector.newBuilder[String]
    def check(ok: Boolean, msg: => String): Unit = if (!ok) v += msg
    check(isJobId(r.jobId), "jobId must be job-<8 to 64 of [0-9A-Za-z]>")
    check(IdFormat.isQueryId(r.queryId), "queryId is not a query ID")
    check(isSessionId(r.sessionId), "sessionId must be 1 to 128 of [A-Za-z0-9._:-]")
    check(isPrincipal(r.principal), "principal must be 1 to 128 of [A-Za-z0-9._:@-]")
    check(isRouteId(r.routeId), "routeId must be 1 to 64 of [a-z0-9.-], starting with a letter")
    check(IdFormat.isTextHash(r.requestDigest), "requestDigest must be sha256:<64 hex>")
    check(r.state != null, "state is required")
    check(r.version >= 1L, "version must be at least 1")
    check(r.stage.forall(isToken), "stage must be 1 to 64 of [A-Z0-9_], starting with a letter")
    check(r.createdAt != null && r.updatedAt != null, "createdAt and updatedAt are required")
    if (r.state != null && r.createdAt != null && r.updatedAt != null) {
      val s = r.state
      check(!r.updatedAt.isBefore(r.createdAt), "updatedAt is before createdAt")
      check(
        r.startedAt.forall(t => !t.isBefore(r.createdAt) && !t.isAfter(r.updatedAt)),
        "startedAt must lie within createdAt..updatedAt"
      )
      check(
        r.finishedAt.forall(t => r.startedAt.forall(st => !t.isBefore(st)) && t == r.updatedAt),
        "finishedAt must equal updatedAt and not precede startedAt"
      )
      // QUEUED is never re-entered, so a QUEUED job is still at its creation version.
      check(
        s != JobState.QUEUED || (r.version == 1L && r.startedAt.isEmpty),
        "a QUEUED job is at version 1 and has no startedAt"
      )
      check(
        !(s == JobState.RUNNING || s == JobState.SUCCEEDED) || r.startedAt.isDefined,
        s"a $s job has startedAt"
      )
      check(s.terminal == r.finishedAt.isDefined, "finishedAt is set exactly on a terminal state")
      val ttl = r.expiresAt - r.createdAt.getEpochSecond
      check(
        ttl >= MinTtlSeconds && ttl <= MaxTtlSeconds,
        s"expiresAt - createdAt must be $MinTtlSeconds to $MaxTtlSeconds seconds"
      )
      s match {
        case JobState.FAILED | JobState.TIMED_OUT =>
          check(r.error.isDefined, s"a $s job carries an error")
        case JobState.CANCELLED => ()
        case _                  => check(r.error.isEmpty, s"a $s job carries no error")
      }
      check((s == JobState.SUCCEEDED) == r.result.isDefined, "a result is set exactly on SUCCEEDED")
    }
    r.error.foreach(e => v ++= errorViolations(e))
    r.result.foreach(x => v ++= resultViolations(x))
    v.result()
  }

  /** The item for `r`, or `Invalid` / `LimitExceeded` when the record breaks the contract. */
  def toItem(r: QueryJobRecord): Either[StorageError, Item] =
    firstViolation(T, violations(r)).flatMap { _ =>
      val item = Item(
        Map(
          JobId -> str(r.jobId),
          QueryId -> str(r.queryId),
          SessionId -> str(r.sessionId),
          Principal -> str(r.principal),
          RouteId -> str(r.routeId),
          RequestDigest -> str(r.requestDigest),
          Tables.Status -> str(r.state.toString),
          Tables.Version -> num(r.version),
          CreatedAt -> instant(r.createdAt),
          UpdatedAt -> instant(r.updatedAt),
          Tables.ExpiresAt -> num(r.expiresAt),
          Tables.SchemaVersionAttr -> str(SchemaVersion)
        ) ++
          r.stage.map(Stage -> str(_)) ++
          r.startedAt.map(StartedAt -> instant(_)) ++
          r.finishedAt.map(FinishedAt -> instant(_)) ++
          r.error.toVector.flatMap(e =>
            Vector(ErrorCode -> str(e.code), ErrorMessage -> str(e.message))
          ) ++
          r.result.toVector.flatMap(x =>
            Vector(ResultAnswerHash -> str(x.answerHash)) ++
              x.bundleId.map(ResultBundleId -> str(_)) ++
              x.answerRecord.map(ResultRecord -> str(_))
          )
      )
      if (item.sizeBytes > ServiceLimits.DynamoItemBytes)
        Left(StorageError.LimitExceeded("DynamoItemBytes", s"QueryJob ${r.jobId} item"))
      else Right(item)
    }

  /** Decodes a stored item; refuses undeclared attributes, another schema version, and any record
    * that breaks the contract.
    */
  def fromItem(item: Item): Either[StorageError, QueryJobRecord] =
    for {
      _ <- onlyDeclared(T, item, Attributes)
      sv <- need(T, Tables.SchemaVersionAttr, item.string(Tables.SchemaVersionAttr))
      _ <- Either.cond(sv == SchemaVersion, (), StorageError.Invalid(s"$T item schema $sv"))
      jobId <- need(T, JobId, item.string(JobId))
      queryId <- need(T, QueryId, item.string(QueryId))
      sessionId <- need(T, SessionId, item.string(SessionId))
      principal <- need(T, Principal, item.string(Principal))
      routeId <- need(T, RouteId, item.string(RouteId))
      digest <- need(T, RequestDigest, item.string(RequestDigest))
      stateName <- need(T, Tables.Status, item.string(Tables.Status))
      state <- need(T, Tables.Status, JobState.fromName(stateName))
      version <- need(T, Tables.Version, item.long(Tables.Version))
      expiresAt <- need(T, Tables.ExpiresAt, item.long(Tables.ExpiresAt))
      stage <- stringAt(T, item, Stage)
      createdAt <- instantAt(T, item, CreatedAt).flatMap(need(T, CreatedAt, _))
      updatedAt <- instantAt(T, item, UpdatedAt).flatMap(need(T, UpdatedAt, _))
      startedAt <- instantAt(T, item, StartedAt)
      finishedAt <- instantAt(T, item, FinishedAt)
      code <- stringAt(T, item, ErrorCode)
      message <- stringAt(T, item, ErrorMessage)
      error <- (code, message) match {
        case (None, None)       => Right(None)
        case (Some(c), Some(m)) => Right(Some(JobError(c, m)))
        case _ => Left(StorageError.Invalid(s"$T item: errorCode and errorMessage go together"))
      }
      answerHash <- stringAt(T, item, ResultAnswerHash)
      bundleId <- stringAt(T, item, ResultBundleId)
      answerRecord <- stringAt(T, item, ResultRecord)
      result <- answerHash match {
        case Some(h) => Right(Some(JobResult(h, bundleId, answerRecord)))
        case None if bundleId.isEmpty && answerRecord.isEmpty => Right(None)
        case None => Left(StorageError.Invalid(s"$T item: a result needs resultAnswerHash"))
      }
      r = QueryJobRecord(
        jobId,
        queryId,
        sessionId,
        principal,
        routeId,
        digest,
        state,
        version,
        stage,
        createdAt,
        updatedAt,
        startedAt,
        finishedAt,
        expiresAt,
        error,
        result
      )
      _ <- firstViolation(T, violations(r))
    } yield r

  /** Decodes a stored item read at `now`; an expired job is `None` (treated as absent). */
  def liveFromItem(item: Option[Item], now: Instant): Either[StorageError, Option[QueryJobRecord]] =
    item match {
      case None    => Right(None)
      case Some(i) => fromItem(i).map(r => Some(r).filter(_.liveAt(now)))
    }

  /** A new QUEUED job at version 1, written with `PutCondition.IfAbsent`. A refused put
    * (`ConditionFailed`) means the job ID is taken; nothing is overwritten.
    */
  def create(
      jobId: String,
      queryId: String,
      sessionId: String,
      principal: String,
      routeId: String,
      requestDigest: String,
      at: Instant,
      ttlSeconds: Long
  ): Either[StorageError, JobWrite] = {
    val r = QueryJobRecord(
      jobId,
      queryId,
      sessionId,
      principal,
      routeId,
      requestDigest,
      JobState.QUEUED,
      1L,
      None,
      at,
      at,
      None,
      None,
      if (at == null) 0L else at.getEpochSecond + ttlSeconds,
      None,
      None
    )
    toItem(r).map(JobWrite(r, _, PutCondition.IfAbsent))
  }

  /** The next record of `current`, written with `PutCondition.IfVersion("version",
    * current.version)` and version `current.version + 1`. Refused (`Invalid`, nothing to write)
    * when: `current` is terminal; the move is not in `JobState.Allowed`; `RUNNING -> RUNNING` keeps
    * the same stage; `current` has expired at `at`; `at` is before `current.updatedAt`; or the next
    * record breaks the contract (for example SUCCEEDED without a result, FAILED without an error).
    *
    * `stage`: `None` keeps the current stage. `startedAt` is set on the first move to RUNNING;
    * `finishedAt` on the move to a terminal state. Identity fields, `createdAt` and `expiresAt`
    * never change.
    *
    * A refused IfVersion put (`ConditionFailed`) means another writer moved the job first: re-read
    * it (strongly consistent) and decide again from the stored state; never retry the same write.
    */
  def transition(
      current: QueryJobRecord,
      to: JobState,
      at: Instant,
      stage: Option[String] = None,
      error: Option[JobError] = None,
      result: Option[JobResult] = None
  ): Either[StorageError, JobWrite] = {
    def refuse(msg: String) = Left(StorageError.Invalid(s"$T ${current.jobId}: $msg"))
    val nextStage = stage.orElse(current.stage)
    if (to == null || at == null) refuse("target state and time are required")
    else if (current.state.terminal) refuse(s"${current.state} is terminal")
    else if (!JobState.canMove(current.state, to)) refuse(s"${current.state} -> $to is not allowed")
    else if (
      current.state == JobState.RUNNING && to == JobState.RUNNING && nextStage == current.stage
    )
      refuse("RUNNING -> RUNNING must change the stage")
    else if (!current.liveAt(at)) refuse("the job has expired")
    else if (at.isBefore(current.updatedAt)) refuse("the transition time is before updatedAt")
    else {
      val next = current.copy(
        state = to,
        version = current.version + 1,
        stage = nextStage,
        updatedAt = at,
        startedAt = current.startedAt.orElse(Option.when(to == JobState.RUNNING)(at)),
        finishedAt = Option.when(to.terminal)(at),
        error = error,
        result = result
      )
      toItem(next).map(JobWrite(next, _, PutCondition.IfVersion(Tables.Version, current.version)))
    }
  }
}
