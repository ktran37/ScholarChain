package org.scholarchain.services.app

import java.time.Instant

import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** Maps a failed port call to the typed error of the REST surface (fixed messages only). */
object Downstream {

  /** The `LimitExceeded.limit` of a write the in-memory store refused because it is full (equal to
    * `MemoryKeyValueStore.CapacityLimit`, checked by PortsSpec).
    */
  val CapacityLimit: String = "MemoryStoreCapacity"

  /** The Retry-After hint of a code, the same wherever the code is answered (directly, or later
    * from a stored job error; P10-repair-02 item b). `None` for a code that is not retryable.
    */
  def retryAfter(code: ErrorCode): Option[Int] = code match {
    case _ if !code.retryable                                   => None
    case ErrorCode.CAPACITY_EXCEEDED                            => Some(30)
    case ErrorCode.DOWNSTREAM_UNAVAILABLE | ErrorCode.NOT_READY => Some(5)
    case ErrorCode.SERVER_BUSY | ErrorCode.REQUEST_IN_PROGRESS  => Some(1)
    case _                                                      => Some(2)
  }

  private def of(code: ErrorCode, message: String): ApiError =
    ApiError(code, message, retryAfter(code))

  def error(e: StorageError, what: String): ApiError = e match {
    case StorageError.LimitExceeded(l, _) if l == CapacityLimit =>
      of(ErrorCode.CAPACITY_EXCEEDED, s"$what is full; retry later")
    case StorageError.Transient(_, d) if d.contains("circuit open") =>
      of(ErrorCode.DOWNSTREAM_UNAVAILABLE, s"$what is temporarily unavailable")
    case StorageError.Transient(_, d) if d.contains("local capacity") =>
      of(ErrorCode.SERVER_BUSY, s"the service was too busy to reach $what")
    case StorageError.Transient(_, d) if d.contains("timeout") =>
      of(ErrorCode.DOWNSTREAM_TIMEOUT, s"$what did not answer in time")
    case _: StorageError.Transient =>
      of(ErrorCode.DOWNSTREAM_FAILURE, s"$what failed")
    case _ => of(ErrorCode.INTERNAL_ERROR, s"$what returned an unexpected result")
  }
}

/** One state change to make, decided from the current record. */
final case class Move(
    to: JobState,
    stage: Option[String] = None,
    error: Option[JobError] = None,
    result: Option[JobResult] = None
)

/** `QueryJob` and `IdempotencyKey` access through the `KeyValueStore` port, following the
  * storage-api contract (P10-WO-02): strongly consistent reads, expired items treated as absent,
  * jobs created with `IfAbsent` and moved with `IfVersion`; a refused `IfVersion` is re-read and
  * decided again from the stored state (never the same write retried); idempotency items are
  * `IfAbsent` only and never rewritten.
  */
final class JobStore(
    kv: KeyValueStore,
    jobTable: String,
    keyTable: String,
    clock: ServiceClock,
    jobTtlSeconds: Long,
    keyTtlSeconds: Long
) {

  /** Most re-read-and-decide rounds of one move (each round re-reads; none repeats a write). */
  val MaxRounds: Int = 8

  def read(jobId: String): Either[ApiError, Option[QueryJobRecord]] =
    kv.get(jobTable, QueryJobRecord.key(jobId)) match {
      case Left(e)  => Left(Downstream.error(e, "the job store"))
      case Right(i) =>
        QueryJobRecord
          .liveFromItem(i, clock.now())
          .left
          .map(_ => ApiError(ErrorCode.INTERNAL_ERROR, "a stored job is malformed"))
    }

  /** Creates the QUEUED job. A `Left` says whether the item may nevertheless exist (`ambiguous`:
    * the write failed in a way that does not tell, for example a timeout). A job ID that is already
    * taken is not ambiguous: the stored job belongs to another request and must never be touched by
    * this one (finding 7).
    */
  def create(
      jobId: String,
      queryId: String,
      sessionId: String,
      principal: String,
      routeId: String,
      digest: String,
      at: Instant
  ): Either[JobStore.CreateError, QueryJobRecord] =
    QueryJobRecord
      .create(jobId, queryId, sessionId, principal, routeId, digest, at, jobTtlSeconds)
      .left
      .map(_ =>
        JobStore.CreateError(
          ApiError(ErrorCode.INTERNAL_ERROR, "the job record is invalid"),
          ambiguous = false
        )
      )
      .flatMap { w =>
        kv.put(jobTable, w.item, w.condition) match {
          case Right(_)                              => Right(w.record)
          case Left(_: StorageError.ConditionFailed) =>
            Left(
              JobStore.CreateError(
                ApiError(ErrorCode.INTERNAL_ERROR, "the job ID is already taken"),
                ambiguous = false
              )
            )
          case Left(e) =>
            Left(
              JobStore.CreateError(Downstream.error(e, "the job store"), ambiguous = e.retryable)
            )
        }
      }

  /** Applies `decide` to the stored job until a write lands or `decide` says nothing is to be done
    * (`None`). Returns the final stored record. A `ConditionFailed` means another writer moved the
    * job first: the job is read again and `decide` runs on the new state.
    */
  def move(
      jobId: String
  )(decide: QueryJobRecord => Option[Move]): Either[ApiError, QueryJobRecord] = {
    def round(n: Int): Either[ApiError, QueryJobRecord] =
      read(jobId).flatMap {
        case None          => Left(ApiError(ErrorCode.JOB_NOT_FOUND, "no such job"))
        case Some(current) =>
          decide(current) match {
            case None    => Right(current)
            case Some(m) =>
              val at = {
                val t = clock.now(); if (t.isBefore(current.updatedAt)) current.updatedAt else t
              }
              QueryJobRecord.transition(current, m.to, at, m.stage, m.error, m.result) match {
                case Left(_) =>
                  Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job transition is not allowed"))
                case Right(w) =>
                  kv.put(jobTable, w.item, w.condition) match {
                    case Right(_)                                               => Right(w.record)
                    case Left(_: StorageError.ConditionFailed) if n < MaxRounds => round(n + 1)
                    case Left(_: StorageError.ConditionFailed)                  =>
                      Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job is contended"))
                    case Left(e) => Left(Downstream.error(e, "the job store"))
                  }
              }
          }
      }
    round(1)
  }

  def keyItem(
      routeId: String,
      principal: String,
      clientKey: String
  ): Either[ApiError, Option[Item]] =
    IdempotencyRecord.key(routeId, principal, clientKey) match {
      case Left(_) =>
        Left(ApiError(ErrorCode.INVALID_IDEMPOTENCY_KEY, "the Idempotency-Key is not valid"))
      case Right(k) =>
        kv.get(keyTable, k).left.map(e => Downstream.error(e, "the idempotency store"))
    }

  def newKey(
      routeId: String,
      principal: String,
      clientKey: String,
      digest: String,
      mode: IdempotencyMode,
      job: QueryJobRecord
  ): IdempotencyRecord =
    IdempotencyRecord(
      routeId,
      principal,
      clientKey,
      digest,
      mode,
      job.queryId,
      job.sessionId,
      Some(job.jobId),
      job.createdAt,
      math.min(job.createdAt.getEpochSecond + keyTtlSeconds, job.expiresAt)
    )

  /** `Right(true)`: created; `Right(false)`: another request created the key first. */
  def createKey(r: IdempotencyRecord): Either[ApiError, Boolean] =
    IdempotencyRecord.toItem(r) match {
      case Left(_) => Left(ApiError(ErrorCode.INTERNAL_ERROR, "the idempotency record is invalid"))
      case Right(item) =>
        kv.put(keyTable, item, IdempotencyRecord.createCondition) match {
          case Right(_)                              => Right(true)
          case Left(_: StorageError.ConditionFailed) => Right(false)
          case Left(e) => Left(Downstream.error(e, "the idempotency store"))
        }
    }
}

object JobStore {

  /** A refused job creation; `ambiguous` when the job item may have been written anyway. */
  final case class CreateError(error: ApiError, ambiguous: Boolean)
}
