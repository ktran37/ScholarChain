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
  *     P11-REPAIR-17), so the attempt is checked again before every later submit of its folder and
  *     becomes RECONCILED (detail "accepted late") when the job shows up.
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
  */
final case class SubmitAttemptRecord(
    attempt: NeptuneSubmitAttempt,
    request: String,
    listedBefore: Option[Vector[String]]
)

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
  * decided on. The loader therefore runs `check` again, on a fresh listing and against the newest
  * NOT_ACCEPTED attempt of the folder, before every later submit of that folder, and stores that
  * listing as the `listedBefore` of the submit it allows (see `RunLoader.neptuneSet`).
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
}
