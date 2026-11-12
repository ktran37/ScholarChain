package org.scholarchain.storage.load

import java.time.Instant

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables

/** The graph-writer item as stored (`Tables.GraphWriterType`). The lease fields are all set while a
  * loader holds the lease and all absent when it is free.
  */
final case class GraphWriterState(
    version: Long,
    highWaterRunId: String,
    highWaterSourceVersion: String,
    leaseOwner: Option[String],
    leaseRunId: Option[String],
    leaseExpiresAt: Option[Long]
)

/** One writer of the one shared Neptune graph at a time, and never an older run after a newer one
  * (review round 11 N1 and N2; Phase 7 human decision "Loader on completion").
  *
  * The item `(graph-writer, neptune)` in the ArtifactRegistry holds:
  *   - the high-water mark: the newest run that has started writing the graph. `mayWrite` allows a
  *     run only when there is no mark, when the run IS the mark (a resume), or when its snapshot is
  *     strictly later (`RunOrder`); anything else is `RUN_NOT_NEWER_THAN_GRAPH`, and so is an item
  *     that cannot be read as a mark (fail closed);
  *   - the graph-writer lease: `acquire` moves the mark to the run AND takes the lease in ONE
  *     conditional put (IfAbsent for the first item, IfVersion after), before any graph write. A
  *     lease held by another loader and not expired, or a lost race, is
  *     `LOAD_IN_PROGRESS_ELSEWHERE`; the loader then writes nothing to the graph. `renew` (before
  *     each Neptune submit and status poll) and `release` (after the Neptune phase; the mark stays)
  *     are IfVersion puts; a refused one is `LEASE_LOST`.
  *
  * Every call is retried on transient errors (`ConditionalPut`). The mark only moves forward: no
  * code path writes an older run into it.
  */
final class GraphWriter(
    store: KeyValueStore,
    registry: String,
    clock: () => Instant,
    retry: RetryPolicy,
    sleeper: Sleeper
) {

  private val At = s"ArtifactRegistry ${Tables.GraphWriterType}"

  private val key = ItemKey(
    "artifactType" -> AttributeValue.S(Tables.GraphWriterType),
    Some("artifactId" -> AttributeValue.S(Tables.GraphWriterNeptune))
  )

  private def item(s: GraphWriterState): Item =
    Item(
      Map(
        "artifactType" -> AttributeValue.S(Tables.GraphWriterType),
        "artifactId" -> AttributeValue.S(Tables.GraphWriterNeptune),
        Tables.Version -> AttributeValue.num(s.version),
        Tables.HighWaterRunIdAttr -> AttributeValue.S(s.highWaterRunId),
        Tables.HighWaterSourceVersionAttr -> AttributeValue.S(s.highWaterSourceVersion),
        "updatedAt" -> AttributeValue.S(clock().toString),
        "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
      ) ++ s.leaseOwner.map(o => Tables.LeaseOwnerAttr -> AttributeValue.S(o)) ++
        s.leaseRunId.map(r => Tables.LeaseRunIdAttr -> AttributeValue.S(r)) ++
        s.leaseExpiresAt.map(x => Tables.LeaseExpiresAtAttr -> AttributeValue.num(x))
    )

  private def stateOf(i: Item): Either[LoadRefusal, GraphWriterState] =
    (for {
      v <- i.long(Tables.Version)
      r <- i.string(Tables.HighWaterRunIdAttr)
      sv <- i.string(Tables.HighWaterSourceVersionAttr)
    } yield GraphWriterState(
      v,
      r,
      sv,
      i.string(Tables.LeaseOwnerAttr),
      i.string(Tables.LeaseRunIdAttr),
      i.long(Tables.LeaseExpiresAtAttr)
    )).toRight(
      LoadRefusal(
        RefusalCode.RUN_NOT_NEWER_THAN_GRAPH,
        At,
        "the graph-writer item lacks version, highWaterRunId or highWaterSourceVersion, so no run " +
          "can be ordered against the graph"
      )
    )

  /** The stored item (strongly consistent, retried), or `None` before the first graph write. */
  def read(): Either[LoadRefusal, Option[GraphWriterState]] =
    ConditionalPut
      .get(store, registry, key, retry, sleeper)
      .left
      .map(LoadRefusal.storage(At, _))
      .flatMap {
        case None    => Right(None)
        case Some(i) => stateOf(i).map(Some(_))
      }

  /** `Right(())` when `runId` may write the graph under the high-water mark in `state`. */
  def mayWrite(
      state: Option[GraphWriterState],
      runId: String,
      sourceVersion: String
  ): Either[LoadRefusal, Unit] =
    state match {
      case None    => Right(())
      case Some(s) =>
        RunOrder
          .mayLoad(runId, sourceVersion, s.highWaterRunId, s.highWaterSourceVersion)
          .left
          .map(d =>
            LoadRefusal(
              RefusalCode.RUN_NOT_NEWER_THAN_GRAPH,
              At,
              s"$d (the newest run that started writing the graph)"
            )
          )
    }

  private def now: Long = clock().getEpochSecond

  private def busy(d: String) = LoadRefusal(RefusalCode.LOAD_IN_PROGRESS_ELSEWHERE, At, d)

  /** Moves the high-water mark to `runId` and takes the lease for `owner`, in one conditional put.
    */
  def acquire(
      runId: String,
      sourceVersion: String,
      owner: String,
      seconds: Long
  ): Either[LoadRefusal, GraphWriterState] =
    read().flatMap { state =>
      mayWrite(state, runId, sourceVersion).flatMap { _ =>
        val lease = (Some(owner), Some(runId), Some(now + seconds))
        state match {
          case None =>
            val s = GraphWriterState(1L, runId, sourceVersion, lease._1, lease._2, lease._3)
            ConditionalPut.put(
              store,
              registry,
              key,
              item(s),
              PutCondition.IfAbsent,
              retry,
              sleeper
            ) match {
              case Right(_)                                 => Right(s)
              case Left(StorageError.ConditionFailed(_, _)) =>
                Left(busy("another loader wrote the graph-writer item first"))
              case Left(e) => Left(LoadRefusal.storage(At, e))
            }
          case Some(old)
              if old.leaseOwner.exists(_ != owner) && old.leaseExpiresAt.exists(_ > now) =>
            Left(
              busy(
                s"the graph-writer lease is held by ${old.leaseOwner.get} for run " +
                  s"${old.leaseRunId.getOrElse("?")} until epoch second ${old.leaseExpiresAt.get}"
              )
            )
          case Some(old) =>
            val s = GraphWriterState(
              old.version + 1,
              runId,
              sourceVersion,
              lease._1,
              lease._2,
              lease._3
            )
            ConditionalPut.put(
              store,
              registry,
              key,
              item(s),
              PutCondition.IfVersion(Tables.Version, old.version),
              retry,
              sleeper
            ) match {
              case Right(_)                                 => Right(s)
              case Left(StorageError.ConditionFailed(_, _)) =>
                Left(busy("another loader changed the graph-writer item while taking the lease"))
              case Left(e) => Left(LoadRefusal.storage(At, e))
            }
        }
      }
    }

  private def replace(old: GraphWriterState, next: GraphWriterState) =
    ConditionalPut.put(
      store,
      registry,
      key,
      item(next),
      PutCondition.IfVersion(Tables.Version, old.version),
      retry,
      sleeper
    ) match {
      case Right(_)                                 => Right(next)
      case Left(StorageError.ConditionFailed(_, d)) =>
        Left(
          LoadRefusal(
            RefusalCode.LEASE_LOST,
            At,
            s"the graph-writer item changed under the lease ($d); another loader took over"
          )
        )
      case Left(e) => Left(LoadRefusal.storage(At, e))
    }

  /** Extends the lease held in `held` (the state this loader last wrote). */
  def renew(held: GraphWriterState, seconds: Long): Either[LoadRefusal, GraphWriterState] =
    replace(held, held.copy(version = held.version + 1, leaseExpiresAt = Some(now + seconds)))

  /** Frees the lease; the high-water mark stays. */
  def release(held: GraphWriterState): Either[LoadRefusal, GraphWriterState] =
    replace(
      held,
      held.copy(
        version = held.version + 1,
        leaseOwner = None,
        leaseRunId = None,
        leaseExpiresAt = None
      )
    )
}
