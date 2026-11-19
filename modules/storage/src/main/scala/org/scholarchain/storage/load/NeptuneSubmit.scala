package org.scholarchain.storage.load

import org.scholarchain.core.ScholarPickler
import org.scholarchain.storage.api.*

/** What one Neptune bulk-load submit attempt did (P11-REPAIR-06, review finding P11-R1-07).
  *
  *   - ACCEPTED: Neptune answered with a load ID.
  *   - REFUSED: a permanent error; Neptune did not accept the job.
  *   - UNKNOWN: a transient error (a timeout, a lost response); Neptune may have accepted the job,
  *     and the reconciliation has not decided yet. While an attempt is UNKNOWN its folder is never
  *     submitted again and the run is not COMPLETED.
  *   - RECONCILED: was UNKNOWN; the load listing showed the job(s) Neptune accepted (`loadIds`).
  *   - NOT_ACCEPTED: was UNKNOWN; the load listing taken after the submit held no job for it. This
  *     holds only for that listing: Neptune may register the job later (late acceptance,
  *     P11-REPAIR-17). From `storage-loader/8` (P11-REPAIR-20) the attempt is checked again on
  *     EVERY load listing the loader takes in a later pass or later in the same pass (before the
  *     submit of any folder, and the final listing of each pass), and becomes RECONCILED (detail
  *     "accepted late") when a job of its folder shows up.
  */
enum SubmitOutcome {
  case ACCEPTED, REFUSED, UNKNOWN, RECONCILED, NOT_ACCEPTED
}

/** One submit attempt, as reported in `LoadReport.neptuneSubmitAttempts` and (for the UNKNOWN,
  * RECONCILED and NOT_ACCEPTED outcomes) stored in the RunLedger step `ledgerStep`.
  *
  * @param kind
  *   the staged kind segment (`nodes` or `relationships`)
  * @param source
  *   the staged folder submitted (the bulk-load `source`)
  * @param mode
  *   the request mode (`NEW` or `RESUME`)
  * @param attempt
  *   1 for the first submit of one request in one pass, 2 for its first retry, ...
  * @param loadIds
  *   the load IDs Neptune accepted for this attempt (empty when none is known); the first is the
  *   one the loader polls
  * @param error
  *   the error the submit returned, empty when it returned a load ID
  * @param ledgerStep
  *   the RunLedger step holding this attempt (`neptune-submit#<kind>#<nnn>`); `None` for ACCEPTED
  *   and REFUSED attempts, which the Neptune step itself accounts for
  * @param detail
  *   how the outcome was decided
  */
final case class NeptuneSubmitAttempt(
    kind: String,
    source: String,
    mode: String,
    attempt: Int,
    outcome: SubmitOutcome,
    loadIds: Vector[String],
    error: String,
    ledgerStep: Option[String],
    detail: String
)

object NeptuneSubmitAttempt {
  given outcomeRw: ScholarPickler.ReadWriter[SubmitOutcome] =
    ScholarPickler.enumRW("SubmitOutcome", SubmitOutcome.values.toSeq)(_.toString)
  given rw: ScholarPickler.ReadWriter[NeptuneSubmitAttempt] = ScholarPickler.macroRW
}

/** The `detail` of a `neptune-submit#...` RunLedger step: the attempt, the request as sent
  * (`NeptuneLoad.requestJson`) and the load listing taken just before the submit (`None` when the
  * listing was unavailable), so a later pass can still reconcile the attempt.
  *
  * @param checkedThrough
  *   (`storage-loader/8`, P11-REPAIR-20) the newest load listing of a final late-acceptance sweep
  *   that reached back past this NOT_ACCEPTED attempt and showed no unrecorded load of its folder.
  *   Every ID in it is older than any later registration of this attempt, so a later check starts
  *   its window there as well as at `listedBefore`. `None` until such a sweep; absent in records
  *   written before `storage-loader/8` (read as `None`).
  * @param acceptedAfter
  *   (`storage-loader/10`, P13B-B4, review finding P11-R4-01) the load IDs Neptune returned
  *   DIRECTLY for a later submit of the same folder while this attempt was NOT_ACCEPTED. They are
  *   the run's own loads, so a late-acceptance scan never attributes one of them to this attempt,
  *   even after the Neptune step moved on to another load (a FAILED load resubmitted with RESUME).
  *   `None` until such a submit; absent in records written before `storage-loader/10` (read as
  *   `None`).
  */
final case class SubmitAttemptRecord(
    attempt: NeptuneSubmitAttempt,
    request: String,
    listedBefore: Option[Vector[String]],
    checkedThrough: Option[Vector[String]] = None,
    acceptedAfter: Option[Vector[String]] = None
) {

  /** Every load ID this record holds as the run's own: the attempt's and `acceptedAfter`. */
  def ownLoadIds: Vector[String] = attempt.loadIds ++ acceptedAfter.toVector.flatten
}

object SubmitAttemptRecord {
  import NeptuneSubmitAttempt.given
  given rw: ScholarPickler.ReadWriter[SubmitAttemptRecord] = ScholarPickler.macroRW
}

/** Reconciliation of a submit with an unknown outcome through the bulk-loader port.
  *
  * Rule (relies on `GraphBulkLoader.listLoads` listing MOST RECENT FIRST): take one listing of at
  * most `ServiceLimits.NeptuneLoadListMax` IDs after the failed submit. The loads newer than the
  * submit are the IDs before the first one that is `known` (an ID this run already recorded for the
  * folder) or that was in `before` (the listing taken just before the submit). Each newer load is
  * attributed by its `status(...).source`; those whose source is the folder are the accepted jobs
  * (`Found`, most recent first). When none is, the outcome is `NotAccepted` only if the listing
  * provably reaches back past the submit: it is shorter than the limit (it is the whole history),
  * or it holds a known or `before` ID. Anything else, a failed listing, a newer load whose status
  * fails or carries no source, is `Unresolved`, and the caller must not submit the folder again.
  *
  * Bounds: one listing and at most `NeptuneLoadListMax` status calls, each retried with `retry`.
  * Under the graph-writer lease no other ScholarChain loader submits meanwhile, so the newer loads
  * are normally just the lost one.
  *
  * Late acceptance (P11-REPAIR-17, review finding P11-R2-01): Neptune may register a load only
  * after the client gave up on the submit, so `NotAccepted` holds only for the listing it was
  * decided on. From `storage-loader/8` (P11-REPAIR-20) every listing the loader takes after such an
  * attempt is checked with `scan` against every open attempt of the run, of every folder; see
  * `RunLoader.neptuneSet` for the guarantee.
  */
object SubmitReconcile {

  enum Result {
    case Found(loadIds: Vector[String])
    case NotAccepted(detail: String)
    case Unresolved(why: String)
  }

  /** The listing taken before a submit; `None` when the port cannot list or the call failed. */
  def listing(
      graph: GraphBulkLoader,
      retry: RetryPolicy,
      sleeper: Sleeper
  ): Option[Vector[String]] =
    Retry.run(retry, sleeper)(graph.listLoads(ServiceLimits.NeptuneLoadListMax)).result.toOption

  def reconcile(
      graph: GraphBulkLoader,
      retry: RetryPolicy,
      sleeper: Sleeper,
      source: String,
      known: Set[String],
      before: Option[Vector[String]]
  ): Result = check(graph, retry, sleeper, source, known, before)._1

  /** `reconcile`, also returning the listing it decided on (`None` when the listing failed). The
    * late-acceptance check (P11-REPAIR-17) stores that listing as the `listedBefore` of the submit
    * that follows it, so the next check's window starts where this one ended.
    */
  def check(
      graph: GraphBulkLoader,
      retry: RetryPolicy,
      sleeper: Sleeper,
      source: String,
      known: Set[String],
      before: Option[Vector[String]]
  ): (Result, Option[Vector[String]]) = {
    val limit = ServiceLimits.NeptuneLoadListMax
    Retry.run(retry, sleeper)(graph.listLoads(limit)).result match {
      case Left(e)      => (Result.Unresolved(s"load jobs not listed: ${e.message}"), None)
      case Right(after) =>
        (decide(graph, retry, sleeper, source, known, before, after), Some(after))
    }
  }

  private def decide(
      graph: GraphBulkLoader,
      retry: RetryPolicy,
      sleeper: Sleeper,
      source: String,
      known: Set[String],
      before: Option[Vector[String]],
      after: Vector[String]
  ): Result = {
    val limit = ServiceLimits.NeptuneLoadListMax
    val prior = before.getOrElse(Vector.empty).toSet
    val newer = after.take(limit).takeWhile(id => !known(id) && !prior(id))
    val attributed = newer.foldLeft[Either[String, Vector[String]]](Right(Vector.empty)) {
      (acc, id) =>
        acc.flatMap(found =>
          Retry.run(retry, sleeper)(graph.status(id)).result match {
            case Left(e)                               => Left(s"status of load $id: ${e.message}")
            case Right(s) if s.source.isEmpty          => Left(s"load $id reports no source")
            case Right(s) if s.source.contains(source) => Right(found :+ id)
            case Right(_)                              => Right(found)
          }
        )
    }
    attributed match {
      case Left(why)                      => Result.Unresolved(why)
      case Right(found) if found.nonEmpty => Result.Found(found)
      case Right(_)                       =>
        val anchor = after.find(id => known(id) || prior(id))
        if (after.size < limit)
          Result.NotAccepted(
            s"the listing of ${after.size} load jobs (all of them) holds none from $source " +
              s"newer than the submit"
          )
        else
          anchor match {
            case Some(a) =>
              Result.NotAccepted(
                s"no load from $source in the ${newer.size} load jobs listed before $a, " +
                  s"which is older than the submit"
              )
            case None =>
              Result.Unresolved(
                s"the listing of $limit load jobs does not reach back to the submit"
              )
          }
    }
  }

  /** One unknown-outcome attempt a late-acceptance scan watches (P11-REPAIR-20).
    *
    * @param step
    *   the RunLedger attempt step (`neptune-submit#<kind>#<nnn>`)
    * @param source
    *   the folder the attempt submitted
    * @param anchors
    *   load IDs known to be older than any registration of the attempt: its `listedBefore` and its
    *   `checkedThrough` listings
    */
  final case class Watched(step: String, source: String, anchors: Set[String])

  /** What one listing showed for each watched attempt (by step) and the status read for each load
    * attributed to a watched folder.
    */
  final case class Scan(results: Map[String, Result], statuses: Map[String, GraphLoadStatus])

  /** The late-acceptance scan (`storage-loader/8`, P11-REPAIR-20): one listing, checked against
    * every watched attempt at once.
    *
    * Rule (relies on most-recent-first listing): the window of an attempt is the part of `listing`
    * before its first anchor. A load in a window that is not `known` (an ID the run has recorded,
    * of any folder; from `storage-loader/9`, P11-REPAIR-22, the caller `RunLoader.LateWatch.scan`
    * includes the load IDs of every attempt step, RECONCILED ones too) is attributed by its
    * `status(...).source`, each such load once per scan. A load of the attempt's folder in its
    * window is a late acceptance. The loads found for one folder are shared out newest first: each
    * goes to the newest attempt of that folder whose window holds it and that has none yet in this
    * scan, otherwise to the newest attempt whose window holds it, so no load is dropped. An attempt
    * with no load found is `NotAccepted` when the listing provably reaches back past it (shorter
    * than the limit, or holding one of its anchors) and `Unresolved` otherwise. When the status of
    * a load in the window of any attempt of a folder fails, or carries no source, every attempt of
    * that folder is `Unresolved` and nothing is attributed to it.
    *
    * Unlike `reconcile`, a known ID does not end a window: a load of the folder that registers
    * after the folder's own later load was accepted is listed before that load and is still found.
    *
    * Bounds: no listing of its own; at most `NeptuneLoadListMax` status calls, each retried with
    * `retry`.
    */
  def scan(
      graph: GraphBulkLoader,
      retry: RetryPolicy,
      sleeper: Sleeper,
      listing: Vector[String],
      watched: Vector[Watched],
      known: Set[String]
  ): Scan = {
    val limit = ServiceLimits.NeptuneLoadListMax
    val ls = listing.take(limit)
    val windows: Map[String, Set[String]] =
      watched.map(w => w.step -> ls.takeWhile(id => !w.anchors(id)).toSet).toMap
    val inAny = windows.values.foldLeft(Set.empty[String])(_ ++ _)
    val candidates = ls.filter(id => inAny(id) && !known(id))
    val read: Map[String, Either[String, GraphLoadStatus]] = candidates.map { id =>
      id -> (Retry.run(retry, sleeper)(graph.status(id)).result match {
        case Left(e)                      => Left(s"status of load $id: ${e.message}")
        case Right(s) if s.source.isEmpty => Left(s"load $id reports no source")
        case Right(s)                     => Right(s)
      })
    }.toMap
    // Newest attempt first within a folder (attempt steps are numbered upwards, zero-padded).
    val bySource = watched.groupBy(_.source).view.mapValues(_.sortBy(_.step).reverse).toMap
    val results = bySource.toVector.flatMap { (source, ws) =>
      val mine = ls.filter(id => candidates.contains(id) && ws.exists(w => windows(w.step)(id)))
      val failed = mine.flatMap(id => read(id).left.toOption).headOption
      failed match {
        case Some(why) => ws.map(w => w.step -> Result.Unresolved(why))
        case None      =>
          val found = mine.filter(id => read(id).toOption.exists(_.source.contains(source)))
          var assigned = ws.map(_.step -> Vector.empty[String]).toMap
          found.foreach { id =>
            val holding = ws.filter(w => windows(w.step)(id))
            val target = holding.find(w => assigned(w.step).isEmpty).getOrElse(holding.head)
            assigned = assigned.updated(target.step, assigned(target.step) :+ id)
          }
          ws.map { w =>
            val ids = assigned(w.step)
            w.step -> (
              if (ids.nonEmpty) Result.Found(ids)
              else if (ls.size < limit)
                Result.NotAccepted(
                  s"the listing of ${ls.size} load jobs (all of them) holds no unrecorded load " +
                    s"from $source"
                )
              else
                ls.find(w.anchors) match {
                  case Some(a) =>
                    Result.NotAccepted(
                      s"no unrecorded load from $source in the load jobs listed before $a, " +
                        "which is older than the submit"
                    )
                  case None =>
                    Result.Unresolved(
                      s"the listing of $limit load jobs does not reach back to the listing " +
                        "taken before the submit"
                    )
                }
            )
          }
      }
    }.toMap
    Scan(results, read.collect { case (id, Right(s)) => id -> s })
  }
}
