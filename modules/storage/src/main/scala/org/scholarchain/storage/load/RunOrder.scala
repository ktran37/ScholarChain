package org.scholarchain.storage.load

import java.time.LocalDate

/** The order of two Spark runs, for the "Latest run wins" guard (Phase 7 human decision; review
  * round 8 finding 3).
  *
  * Definition of "older", from run metadata: a run is ordered by its dataset snapshot, the
  * `sourceVersion` of its load manifest's provenance (`snapshot-YYYY-MM-DD`, the snapshot date of
  * the inputs the run read). Justification: the run ID is a content hash and orders nothing, and
  * neither manifest carries a timestamp; the snapshot date is the only run-metadata field that says
  * which data is newer, and a later snapshot is newer data by construction.
  *
  * Used twice (review round 11 N1 and the human decision "Loader on completion"): a run may write
  * the graph only when there is no graph high-water mark, when it IS the mark (a resume), or when
  * its snapshot date is strictly later than the mark's (`GraphWriter`); and the active pointer
  * moves to a COMPLETED run under the same rule against the pointer's run (`ActiveRun`).
  *
  * Accepted limits (round 11 LOW notes):
  *   - two different runs of the same snapshot cannot be ordered from their metadata, so the second
  *     is refused permanently (fail closed); so is a snapshot that is not `snapshot-YYYY-MM-DD`. A
  *     human-authorized override naming the expected current run ID is a possible later addition;
  *     today such a re-run needs a new snapshot or a human change;
  *   - the code version (`ruleVersion`, `graphPolicyVersion`, the Spark build) is ignored: newer
  *     data built by older code wins over older data built by newer code;
  *   - the snapshot used is the load manifest's `provenance.sourceVersion`, which `ManifestReader`
  *     requires to equal the run location's snapshot.
  */
object RunOrder {

  private val Snapshot = "^snapshot-([0-9]{4}-[0-9]{2}-[0-9]{2})$".r

  /** The date of a `snapshot-YYYY-MM-DD` version, or `None`. */
  def snapshotDate(sourceVersion: String): Option[LocalDate] =
    sourceVersion match {
      case Snapshot(d) =>
        try Some(LocalDate.parse(d))
        catch { case _: java.time.format.DateTimeParseException => None }
      case _ => None
    }

  /** `Right(())` when `candidate` may follow `current` (the graph high-water run, or the run the
    * active pointer names): it is `current` itself, or its snapshot is strictly later.
    */
  def mayLoad(
      candidateRunId: String,
      candidateSnapshot: String,
      currentRunId: String,
      currentSnapshot: String
  ): Either[String, Unit] =
    if (candidateRunId == currentRunId) Right(())
    else
      (snapshotDate(candidateSnapshot), snapshotDate(currentSnapshot)) match {
        case (Some(c), Some(a)) if c.isAfter(a) => Right(())
        case (Some(c), Some(a)) if c.isEqual(a) =>
          Left(
            s"run $candidateRunId has the same snapshot $candidateSnapshot as run " +
              s"$currentRunId; runs of one snapshot cannot be ordered from their metadata"
          )
        case (Some(_), Some(_)) =>
          Left(
            s"run $candidateRunId (snapshot $candidateSnapshot) is older than run " +
              s"$currentRunId (snapshot $currentSnapshot)"
          )
        case _ =>
          Left(
            s"cannot order snapshot '$candidateSnapshot' against '$currentSnapshot' of run " +
              s"$currentRunId (expected snapshot-YYYY-MM-DD)"
          )
      }
}
