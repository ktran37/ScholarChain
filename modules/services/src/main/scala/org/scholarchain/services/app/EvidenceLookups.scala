package org.scholarchain.services.app

import java.time.Instant

import scala.util.control.NonFatal

import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{EvidenceLookupRecord, Tables}

/** The shared `(caller, evidence ID) -> bundle ID` lookup (P15-WO-05a item 4; binding design
  * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`): the
  * `EvidenceLookup` table (storage-api `Tables.EvidenceLookup`, item contract
  * `EvidenceLookupRecord`; key `StableIds.evidenceLookupKey`, computed in core). With it
  * `GET /v1/evidence/{evidenceId}` answers from any API task, not only from the task that built the
  * answer; the in-process `EvidenceIndex` stays in front of it as a cache.
  *
  * `target` is the store and the physical table name; `None` when `dynamoDb.evidenceLookup` (or the
  * local default name) is not configured: then nothing is written and every lookup misses, so the
  * route answers from the in-process index only (the behaviour before P15-WO-05a).
  *
  * The caller principal is passed exactly as the authenticated `Principal.name`, on both sides;
  * core hashes it as given.
  */
final class EvidenceLookups(
    target: Option[(KeyValueStore, String)],
    now: () => Instant,
    log: LogSink
) {

  def enabled: Boolean = target.isDefined

  /** Writes one lookup per distinct evidence ID of an answered query (`bundleId`), for the job's
    * caller, expiring at `expiresAt` (the job's own `expiresAt`, so the lookup lives as long as its
    * job), with the one write condition `EvidenceLookupRecord.writeCondition`
    * (`IfAbsentEqualOrLonger(bundleId, expiresAt)`; P15-WO-14, design amendment 1 of
    * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`), counted per
    * outcome:
    *   - `Created` (`created`): stored, no lookup existed;
    *   - `Unchanged` (`unchanged`): the same caller's evidence ID already maps to this bundle
    *     (nothing written; the stored `expiresAt` stays);
    *   - `Replaced` (`replaced`): it mapped to another bundle of the same caller whose `expiresAt`
    *     is strictly earlier (an older job, or an expired item the store has not deleted yet): the
    *     lookup now points at this bundle and lives as this job;
    *   - `ConditionFailed` (`kept`): it maps to another bundle that expires no earlier; that lookup
    *     stands. One atomic conditional put per ID, so racing writers converge on the bundle of the
    *     longest-lived job.
    *
    * A store failure (anything else from `put`) stops the writes for this answer, so a store outage
    * costs one guarded call per answer, not one per evidence ID (the rest are `skipped`). The
    * answer is already recorded when this runs; a missing lookup only means the item is served by
    * the task that built the answer (its `EvidenceIndex`). Never throws. Writes one
    * `evidence_lookup_write` line (rule `RuleVersion`, counters) when the table is configured.
    */
  def record(
      principal: String,
      jobId: String,
      bundleId: String,
      evidenceIds: Vector[String],
      expiresAt: Long
  ): EvidenceLookups.WriteCounts =
    target match {
      case None              => EvidenceLookups.WriteCounts.empty
      case Some((kv, table)) =>
        val ids = evidenceIds.distinct
        var created, unchanged, replaced, kept, invalid, failed, skipped = 0
        var stopped = false
        ids.foreach { id =>
          if (stopped) skipped += 1
          else
            EvidenceLookupRecord
              .of(principal, id, bundleId, expiresAt)
              .flatMap(EvidenceLookupRecord.toItem) match {
              case Left(_)     => invalid += 1 // refused before any store call
              case Right(item) =>
                (try kv.put(table, item, EvidenceLookupRecord.writeCondition)
                catch {
                  case NonFatal(_) => Left(StorageError.Transient("PutItem", "unexpected failure"))
                }) match {
                  case Right(ItemPutOutcome.Created)         => created += 1
                  case Right(ItemPutOutcome.Unchanged)       => unchanged += 1
                  case Right(ItemPutOutcome.Replaced)        => replaced += 1
                  case Left(_: StorageError.ConditionFailed) => kept += 1
                  case Left(_)                               => failed += 1; stopped = true
                }
            }
        }
        val counts =
          EvidenceLookups.WriteCounts(
            ids.size,
            created,
            unchanged,
            replaced,
            kept,
            invalid,
            failed,
            skipped
          )
        try
          log.line(
            ujson.write(
              ujson.Obj(
                "event" -> EvidenceLookups.Event,
                "rule" -> EvidenceLookups.RuleVersion,
                "schemaVersion" -> EvidenceLookupRecord.SchemaVersion,
                "table" -> Tables.EvidenceLookup.id,
                "jobId" -> jobId,
                "bundleId" -> bundleId,
                "expiresAt" -> expiresAt.toDouble,
                "evidenceIds" -> counts.ids,
                "created" -> counts.created,
                "unchanged" -> counts.unchanged,
                "replaced" -> counts.replaced,
                "kept" -> counts.kept,
                "invalid" -> counts.invalid,
                "failed" -> counts.failed,
                "skipped" -> counts.skipped
              )
            )
          )
        catch { case NonFatal(_) => () }
        counts
    }

  /** The bundle ID of the caller's `evidenceId` from the shared table: `Right(None)` when the table
    * is not configured, there is no live item (absent, or `expiresAt <= now`), or no key can be
    * computed for this caller (then none was ever written either). A store failure is the typed
    * downstream error; a stored item that breaks the contract is 500 `INTERNAL_ERROR` (fixed text).
    */
  def find(principal: String, evidenceId: String): Either[ApiError, Option[String]] =
    target match {
      case None              => Right(None)
      case Some((kv, table)) =>
        EvidenceLookupRecord.key(principal, evidenceId) match {
          case Left(_)  => Right(None)
          case Right(k) =>
            kv.get(table, k) match {
              case Left(e)       => Left(Downstream.error(e, "the evidence lookup store"))
              case Right(stored) =>
                EvidenceLookupRecord.read(stored, principal, evidenceId, now()) match {
                  case Left(_) =>
                    Left(
                      ApiError(ErrorCode.INTERNAL_ERROR, "a stored evidence lookup is malformed")
                    )
                  case Right(r) => Right(r.map(_.bundleId))
                }
            }
        }
    }
}

object EvidenceLookups {

  /** The services rule that writes and reads the shared lookup. `/2` (P15-WO-14): the amendment 1
    * write condition and the `replaced` counter; `/1` kept the first bundle (`kept`).
    */
  val RuleVersion: String = "services-evidence-lookup/2"

  /** The `event` of the line `record` writes. */
  val Event: String = "evidence_lookup_write"

  /** No shared lookup: nothing is written, every lookup misses. */
  val disabled: EvidenceLookups = new EvidenceLookups(None, () => Instant.EPOCH, LogSink.stderr)

  /** What one `record` call did, per distinct evidence ID. */
  final case class WriteCounts(
      ids: Int,
      created: Int,
      unchanged: Int,
      replaced: Int,
      kept: Int,
      invalid: Int,
      failed: Int,
      skipped: Int
  )

  object WriteCounts {
    val empty: WriteCounts = WriteCounts(0, 0, 0, 0, 0, 0, 0, 0)
  }
}
