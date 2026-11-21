package org.scholarchain.storage.api.schema

import java.time.Instant

import org.scholarchain.core.{IdFormat, StableIds}
import org.scholarchain.storage.api.{AttributeValue, Item, ItemKey, PutCondition, ServiceLimits}
import org.scholarchain.storage.api.StorageError
import org.scholarchain.storage.api.schema.RuntimeFields.*

/** One `EvidenceLookup` item (P15-WO-04a item 6; table `Tables.EvidenceLookup`; binding design
  * `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`): the bundle that one
  * caller's evidence ID belongs to.
  *
  * @param lookupKey
  *   `StableIds.evidenceLookupKey(principal, evidenceId)` (`el-<32 hex>`); one-way, it holds no
  *   readable principal or evidence ID
  * @param bundleId
  *   the `EvidenceBundle` key (`eb-<32 hex>`)
  * @param expiresAt
  *   TTL, epoch seconds; the writer sets it to at least the expiry of the job the bundle belongs to
  *   (`jobLinkViolations`)
  */
final case class EvidenceLookupRecord(lookupKey: String, bundleId: String, expiresAt: Long) {

  /** Live at `now`: `now` is before `expiresAt`. An expired item is treated as absent. */
  def liveAt(now: Instant): Boolean = now.getEpochSecond < expiresAt
}

/** The `EvidenceLookup` contract: key, validation, item encoding, the one write condition and the
  * read rule.
  *
  * Writer (the API, `services`): `EvidenceLookupRecord.of(principal, evidenceId, bundleId,
  * expiresAt)`, then `KeyValueStore.put(<physical name>, toItem(r), writeCondition)`:
  *   - `Created`: the lookup is stored;
  *   - `Unchanged`: the same evidence ID of the same caller already maps to the same bundle (a
  *     retry or a replay); nothing is written and the stored `expiresAt` is kept;
  *   - `Replaced` (design amendment 1, P15-WO-13): it maps to another bundle whose `expiresAt` is
  *     strictly earlier than the new one (including an expired item that DynamoDB has not deleted
  *     yet); the new bundle replaces it, so a later job of the same caller is found;
  *   - `ConditionFailed`: it maps to another bundle that expires at the same time or later; nothing
  *     is overwritten (`kept`).
  *
  * One atomic conditional put (`PutCondition.IfAbsentEqualOrLonger`), so writers racing on one key
  * converge on the longest-lived bundle.
  *
  * Reader: `KeyValueStore.get(<physical name>, key(principal, evidenceId))` (strongly consistent),
  * then `read(stored, principal, evidenceId, now)`: the live record, or `None` when there is no
  * item or it has expired.
  */
object EvidenceLookupRecord {

  val SchemaVersion: String = "evidence-lookup-v1"

  // Attribute names.
  val LookupKey: String = "lookupKey"
  val BundleId: String = "bundleId"

  /** Every attribute an `EvidenceLookup` item may carry. */
  val Attributes: Vector[String] =
    Vector(LookupKey, BundleId, Tables.ExpiresAt, Tables.SchemaVersionAttr)

  /** The only condition a writer uses (`Tables.EvidenceLookup.writeRule`). */
  val writeCondition: PutCondition = PutCondition.IfAbsentEqualOrLonger(BundleId, Tables.ExpiresAt)

  private val T = "EvidenceLookup"

  /** The partition key value: core's `StableIds.evidenceLookupKey`, with its refusal (which never
    * echoes the rejected value) as `Invalid`.
    */
  def lookupKey(principal: String, evidenceId: String): Either[StorageError, String] =
    StableIds
      .evidenceLookupKey(principal, evidenceId)
      .left
      .map(v => StorageError.Invalid(s"$T: ${v.path}: ${v.message}"))

  /** The item key of (`principal`, `evidenceId`). */
  def key(principal: String, evidenceId: String): Either[StorageError, ItemKey] =
    lookupKey(principal, evidenceId).map(k => ItemKey(LookupKey -> AttributeValue.S(k), None))

  /** The record of `principal`'s `evidenceId` in bundle `bundleId`, expiring at `expiresAt`. */
  def of(
      principal: String,
      evidenceId: String,
      bundleId: String,
      expiresAt: Long
  ): Either[StorageError, EvidenceLookupRecord] =
    for {
      k <- lookupKey(principal, evidenceId)
      r = EvidenceLookupRecord(k, bundleId, expiresAt)
      _ <- firstViolation(T, violations(r))
    } yield r

  def violations(r: EvidenceLookupRecord): Vector[String] =
    Vector(
      Option.when(!IdFormat.isEvidenceLookupKey(r.lookupKey))("lookupKey is not an el- key"),
      Option.when(!IdFormat.isBundleId(r.bundleId))("bundleId is not a bundle ID"),
      Option.when(r.expiresAt <= 0L)("expiresAt must be a positive epoch second")
    ).flatten

  /** The item for `r`, written with `writeCondition` only. */
  def toItem(r: EvidenceLookupRecord): Either[StorageError, Item] =
    for {
      _ <- firstViolation(T, violations(r))
      item = Item(
        Map(
          LookupKey -> str(r.lookupKey),
          BundleId -> str(r.bundleId),
          Tables.ExpiresAt -> num(r.expiresAt),
          Tables.SchemaVersionAttr -> str(SchemaVersion)
        )
      )
      _ <- Either.cond(
        item.sizeBytes <= ServiceLimits.DynamoItemBytes,
        (),
        StorageError.LimitExceeded("DynamoItemBytes", s"$T item")
      )
    } yield item

  /** Decodes a stored item; refuses undeclared attributes, another schema version and any record
    * that breaks the contract.
    */
  def fromItem(item: Item): Either[StorageError, EvidenceLookupRecord] =
    for {
      _ <- onlyDeclared(T, item, Attributes)
      sv <- need(T, Tables.SchemaVersionAttr, item.string(Tables.SchemaVersionAttr))
      _ <- Either.cond(sv == SchemaVersion, (), StorageError.Invalid(s"$T item schema $sv"))
      k <- need(T, LookupKey, item.string(LookupKey))
      b <- need(T, BundleId, item.string(BundleId))
      x <- need(T, Tables.ExpiresAt, item.long(Tables.ExpiresAt))
      r = EvidenceLookupRecord(k, b, x)
      _ <- firstViolation(T, violations(r))
    } yield r

  /** The live lookup of (`principal`, `evidenceId`) at `now`, from the strongly consistent GetItem
    * of `key(principal, evidenceId)`: `None` when there is no item or `expiresAt <= now`. `Invalid`
    * when the request is malformed, or the stored item is malformed or is not the item of this key
    * (a stored item is never trusted for another key).
    */
  def read(
      stored: Option[Item],
      principal: String,
      evidenceId: String,
      now: Instant
  ): Either[StorageError, Option[EvidenceLookupRecord]] =
    for {
      k <- lookupKey(principal, evidenceId)
      rec <- stored match {
        case None    => Right(None)
        case Some(i) => fromItem(i).map(Some(_))
      }
      _ <- Either.cond(
        rec.forall(_.lookupKey == k),
        (),
        StorageError.Invalid(s"$T: the stored item is not the item of this key")
      )
    } yield rec.filter(_.liveAt(now))

  /** Problems linking `r` (the lookup of `evidenceId`) to the job whose answer cites it: the key is
    * the job caller's key of that evidence ID, the bundle is the job's result bundle, and the
    * lookup lives at least as long as the job (design: TTL at least the job TTL). Empty when the
    * link is sound.
    */
  def jobLinkViolations(
      r: EvidenceLookupRecord,
      evidenceId: String,
      job: QueryJobRecord
  ): Vector[String] =
    Vector(
      Option.when(lookupKey(job.principal, evidenceId) != Right(r.lookupKey))(
        "lookupKey is not the job caller's key of this evidence ID"
      ),
      Option.when(!job.result.flatMap(_.bundleId).contains(r.bundleId))(
        "bundleId is not the job's result bundle"
      ),
      Option.when(r.expiresAt < job.expiresAt)("the lookup expires before its job")
    ).flatten
}
