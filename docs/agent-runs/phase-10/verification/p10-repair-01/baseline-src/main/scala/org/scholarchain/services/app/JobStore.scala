package org.scholarchain.services.app

import java.time.Instant

import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** Maps a failed port call to the typed error of the REST surface (fixed messages only). */
object Downstream {
  def error(e: StorageError, what: String): ApiError = e match {
    case StorageError.Transient(_, d) if d.contains("circuit open") =>
      ApiError(ErrorCode.DOWNSTREAM_UNAVAILABLE, s"$what is temporarily unavailable", Some(5))
    case StorageError.Transient(_, d) if d.contains("timeout") =>
      ApiError(ErrorCode.DOWNSTREAM_TIMEOUT, s"$what did not answer in time", Some(2))
    case _: StorageError.Transient =>
      ApiError(ErrorCode.DOWNSTREAM_FAILURE, s"$what failed", Some(2))
    case _ => ApiError(ErrorCode.INTERNAL_ERROR, s"$what returned an unexpected result")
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

  def create(
      jobId: String,
      queryId: String,
      sessionId: String,
      principal: String,
      routeId: String,
      digest: String,
      at: Instant
  ): Either[ApiError, QueryJobRecord] =
    QueryJobRecord
      .create(jobId, queryId, sessionId, principal, routeId, digest, at, jobTtlSeconds)
      .left
      .map(_ => ApiError(ErrorCode.INTERNAL_ERROR, "the job record is invalid"))
      .flatMap { w =>
        kv.put(jobTable, w.item, w.condition) match {
          case Right(_)                              => Right(w.record)
          case Left(_: StorageError.ConditionFailed) =>
            Left(ApiError(ErrorCode.INTERNAL_ERROR, "the job ID is already taken"))
          case Left(e) => Left(Downstream.error(e, "the job store"))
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
