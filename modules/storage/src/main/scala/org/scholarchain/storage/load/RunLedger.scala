package org.scholarchain.storage.load

import java.time.Instant

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables

/** One RunLedger item: the state of one load step of one run. The run step also carries the load
  * lease (`leaseOwner`, `leaseExpiresAt` in epoch seconds) while a loader holds it.
  */
final case class LedgerEntry(
    runId: String,
    step: String,
    status: String,
    version: Long,
    contentHash: String,
    detail: String,
    loadId: Option[String],
    leaseOwner: Option[String] = None,
    leaseExpiresAt: Option[Long] = None
)

/** The RunLedger table (`Tables.RunLedger`: partition `runId`, sort `step`).
  *
  * Write rules: a step is created with `IfAbsent` (version 1); a change is `IfVersion(version)` and
  * writes `version + 1`, so two writers cannot both move a step; `COMPLETED` is terminal for entry
  * steps and the run step (`record` refuses a different hash for a completed step, but only when it
  * is called; see the content binding below); recording the same state again writes nothing.
  * `updatedAt` comes from the settings' clock and is not part of the comparison. Every read is
  * strongly consistent (`KeyValueStore` contract).
  *
  * One loader at a time (review round 8 finding 4): the run step holds a lease. `acquire` creates
  * the run step with `IfAbsent`, or takes over one whose lease is free, expired, or already its own
  * with `IfVersion`; a lease held by another loader and not expired, or a lost condition race, is a
  * refusal (`LOAD_IN_PROGRESS_ELSEWHERE`) and the loader stops before any write. The holder renews
  * the lease with `IfVersion` before each write phase, and `release` records the outcome and frees
  * the lease with `IfVersion`; a failed renew or release (another loader took over after expiry) is
  * `LEASE_LOST` and the holder stops writing. Entry and Neptune steps are written only by the lease
  * holder. On every exit of a pass that can still write (completed, partial, lease renewal failed,
  * stopped by an interrupt) the loader frees its lease with `releaseHeld` (P15-WO-04), which never
  * frees another holder's lease; a process that dies without that chance leaves the lease to
  * expire.
  *
  * Every read and put (`get`, `record`, `acquire`, `renew`, `release`) is retried on transient
  * errors with `retry` (review round 11 N5), through `ConditionalPut`, so a throttled release does
  * not leave the run STARTED until the lease expires.
  *
  * Content binding (repair 05, defect D1, review round 13): the `content` step (`ContentStep`,
  * status `PINNED`) holds the hash of the run's text content (`RunContent`), written once with
  * `IfAbsent` by the lease holder right after `acquire` and before any data write, and never
  * changed (`pin`). A later pass of the same run ID with other text content is refused before the
  * lease, with nothing written (`RUN_CONTENT_CHANGED`). The binding, not the entry rule, is what
  * protects the stores: `record` refuses a new hash for a COMPLETED step only when the step is
  * recorded, which is AFTER the entry's items were written, and a FAILED step takes any hash
  * (review round 13 finding 1 corrected the earlier claim that the COMPLETED-hash rule alone
  * protected DynamoDB entries). The loader also skips a step COMPLETED with another hash without
  * writing (defence in depth). A ledger whose run step exists without a content step (a crash
  * between `acquire` and `pin`, before any data write) is bound by the next pass.
  *
  * Embedding batches (P8-WO-01): one step `vector-batch#<batch id>` per batch of the vector entry
  * (`BatchEntry`, `getBatch`, `putBatch`), created with `IfAbsent`, moved with `IfVersion` through
  * STARTED, FAILED and COMPLETED (terminal), carrying attempts, cumulative retries, member counts
  * and the failure reasons of the last attempt. Only the run lease holder writes them.
  *
  * Neptune submit attempts (P11-REPAIR-06): a submit with an unknown outcome is recorded in its own
  * `neptune-submit#<kind>#<nnn>` step, and the Neptune step moves to `SUBMIT_UNKNOWN` until the
  * attempt is reconciled (`SubmitReconcile`), so no load Neptune may have accepted goes unrecorded.
  *
  * Neptune failures (P15-WO-48, `storage-loader/13`): every FAILED load the loader sees is recorded
  * in its own `neptune-failure#<kind>#<loadId>` step (`create`, `IfAbsent`, never written again)
  * before the Neptune step moves on and before any resubmission, so the error detail survives the
  * RESUME resubmit that reuses the `neptune#<kind>` step. Older ledgers simply have no such steps.
  *
  * Residual (review round 8 finding 2C): after a human repair of the graph, a Neptune step still
  * says LOADED and is not resubmitted; the repair runbook resets the run's ledger steps by hand.
  */
final class RunLedger(
    store: KeyValueStore,
    table: String,
    clock: () => Instant,
    retry: RetryPolicy,
    sleeper: Sleeper
) {

  private def key(runId: String, step: String) =
    ItemKey("runId" -> AttributeValue.S(runId), Some("step" -> AttributeValue.S(step)))

  private def put(e: LedgerEntry, condition: PutCondition): Either[StorageError, Unit] =
    ConditionalPut.put(store, table, key(e.runId, e.step), item(e), condition, retry, sleeper)

  private def entryOf(i: Item): Either[StorageError, LedgerEntry] =
    (for {
      r <- i.string("runId")
      s <- i.string("step")
      st <- i.string(Tables.Status)
      v <- i.long(Tables.Version)
      h <- i.string(Tables.ContentHash)
    } yield LedgerEntry(
      r,
      s,
      st,
      v,
      h,
      i.string("detail").getOrElse(""),
      i.string("loadId"),
      i.string(RunLedger.LeaseOwner),
      i.long(RunLedger.LeaseExpiresAt)
    ))
      .toRight(
        StorageError.Invalid("RunLedger item lacks runId, step, status, version or contentHash")
      )

  def get(runId: String, step: String): Either[StorageError, Option[LedgerEntry]] =
    ConditionalPut.get(store, table, key(runId, step), retry, sleeper).flatMap {
      case None    => Right(None)
      case Some(i) => entryOf(i).map(Some(_))
    }

  private def item(e: LedgerEntry): Item =
    Item(
      Map(
        "runId" -> AttributeValue.S(e.runId),
        "step" -> AttributeValue.S(e.step),
        Tables.Status -> AttributeValue.S(e.status),
        Tables.Version -> AttributeValue.num(e.version),
        Tables.ContentHash -> AttributeValue.S(e.contentHash),
        "detail" -> AttributeValue.S(if (e.detail.isEmpty) "-" else e.detail),
        "updatedAt" -> AttributeValue.S(clock().toString),
        "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
      ) ++ e.loadId.map(l => "loadId" -> AttributeValue.S(l)) ++
        e.leaseOwner.map(o => RunLedger.LeaseOwner -> AttributeValue.S(o)) ++
        e.leaseExpiresAt.map(x => RunLedger.LeaseExpiresAt -> AttributeValue.num(x))
    )

  /** Records the state of an entry or Neptune step; returns the entry now stored and whether
    * anything was written.
    */
  def record(
      runId: String,
      step: String,
      status: String,
      contentHash: String,
      detail: String,
      loadId: Option[String] = None
  ): Either[StorageError, (LedgerEntry, Boolean)] = {
    val d = if (detail.isEmpty) "-" else detail
    get(runId, step).flatMap {
      case None =>
        val e = LedgerEntry(runId, step, status, 1L, contentHash, d, loadId)
        put(e, PutCondition.IfAbsent).map(_ => (e, true))
      case Some(old) if old.status == RunLedger.Completed =>
        if (old.contentHash == contentHash) Right((old, false))
        else
          Left(
            StorageError.ConditionFailed(
              s"$runId/$step",
              s"completed with ${old.contentHash}; refusing ${contentHash}"
            )
          )
      case Some(old)
          if old.status == status && old.contentHash == contentHash && old.detail == d &&
            old.loadId == loadId =>
        Right((old, false))
      case Some(old) =>
        val e = LedgerEntry(runId, step, status, old.version + 1, contentHash, d, loadId)
        put(e, PutCondition.IfVersion(Tables.Version, old.version)).map(_ => (e, true))
    }
  }

  /** Creates a step that is never written again (P15-WO-48, the `neptune-failure#...` steps): when
    * no step is stored, it is written with `IfAbsent` (version 1) and returned as `Some`; when one
    * is stored already (written earlier, or a lost creation race), nothing is written and `None` is
    * returned, whatever it holds. No other method writes such a step.
    */
  def create(
      runId: String,
      step: String,
      status: String,
      contentHash: String,
      detail: String,
      loadId: Option[String]
  ): Either[StorageError, Option[LedgerEntry]] =
    get(runId, step).flatMap {
      case Some(_) => Right(None)
      case None    =>
        val e = LedgerEntry(
          runId,
          step,
          status,
          1L,
          contentHash,
          if (detail.isEmpty) "-" else detail,
          loadId
        )
        put(e, PutCondition.IfAbsent) match {
          case Right(_)                                 => Right(Some(e))
          case Left(StorageError.ConditionFailed(_, _)) => Right(None)
          case Left(err)                                => Left(err)
        }
    }

  /** Pins a content hash to a step of a run (repair 05; the `content` step): the step is created
    * with `IfAbsent` and status `PINNED` and is never changed afterwards. Returns `None` when the
    * step now holds `contentHash` (written now or earlier) and `Some(stored)`, the stored step,
    * when it holds another hash; nothing is written in that case. A lost creation race is re-read
    * and judged the same way.
    */
  def pin(
      runId: String,
      step: String,
      contentHash: String,
      detail: String
  ): Either[StorageError, Option[LedgerEntry]] = {
    def judge(e: Option[LedgerEntry]): Either[StorageError, Option[LedgerEntry]] = e match {
      case Some(old) if old.contentHash == contentHash => Right(None)
      case Some(old)                                   => Right(Some(old))
      case None                                        =>
        Left(StorageError.Invalid(s"RunLedger $runId/$step: pin refused but no step is stored"))
    }
    get(runId, step).flatMap {
      case None =>
        val e = LedgerEntry(
          runId,
          step,
          RunLedger.Pinned,
          1L,
          contentHash,
          if (detail.isEmpty) "-" else detail,
          None
        )
        put(e, PutCondition.IfAbsent) match {
          case Right(_)                                 => Right(None)
          case Left(StorageError.ConditionFailed(_, _)) => get(runId, step).flatMap(judge)
          case Left(err)                                => Left(err)
        }
      case some => judge(some)
    }
  }

  // ---- vector embedding batches (P8-WO-01) ----------------------------------------------------

  private def batchOf(i: Item): Either[StorageError, BatchEntry] =
    (for {
      r <- i.string("runId")
      s <- i.string("step")
      st <- i.string(Tables.Status)
      v <- i.long(Tables.Version)
      h <- i.string(Tables.ContentHash)
      a <- i.long(RunLedger.Attempts)
      t <- i.long(RunLedger.Retries)
    } yield BatchEntry(
      r,
      s.stripPrefix(RunLedger.VectorBatchPrefix),
      st,
      v,
      h,
      a,
      t,
      i.long(RunLedger.Members).getOrElse(0L),
      i.long(RunLedger.Written).getOrElse(0L),
      i.long(RunLedger.Unchanged).getOrElse(0L),
      i.long(RunLedger.Rejected).getOrElse(0L),
      i.long(RunLedger.Embedded).getOrElse(0L),
      i.long(RunLedger.Reused).getOrElse(0L),
      i.string(RunLedger.FailureReasons).filterNot(_ == "-").getOrElse(""),
      i.string("detail").filterNot(_ == "-").getOrElse("")
    ))
      .toRight(
        StorageError.Invalid(
          "RunLedger batch item lacks runId, step, status, version, contentHash, attempts or retries"
        )
      )

  private def batchItem(b: BatchEntry): Item = {
    def n(x: Long) = AttributeValue.num(x)
    def s(x: String) = AttributeValue.S(if (x.isEmpty) "-" else x)
    Item(
      Map(
        "runId" -> AttributeValue.S(b.runId),
        "step" -> AttributeValue.S(RunLedger.vectorBatchStep(b.batchId)),
        Tables.Status -> AttributeValue.S(b.status),
        Tables.Version -> n(b.version),
        Tables.ContentHash -> AttributeValue.S(b.contentHash),
        RunLedger.Attempts -> n(b.attempts),
        RunLedger.Retries -> n(b.retries),
        RunLedger.Members -> n(b.members),
        RunLedger.Written -> n(b.written),
        RunLedger.Unchanged -> n(b.unchanged),
        RunLedger.Rejected -> n(b.rejected),
        RunLedger.Embedded -> n(b.embedded),
        RunLedger.Reused -> n(b.reused),
        RunLedger.FailureReasons -> s(b.failureReasons),
        "detail" -> s(b.detail),
        "updatedAt" -> AttributeValue.S(clock().toString),
        "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
      )
    )
  }

  /** The stored state of one embedding batch of a run, when any. */
  def getBatch(runId: String, batchId: String): Either[StorageError, Option[BatchEntry]] =
    ConditionalPut
      .get(store, table, key(runId, RunLedger.vectorBatchStep(batchId)), retry, sleeper)
      .flatMap {
        case None    => Right(None)
        case Some(i) => batchOf(i).map(Some(_))
      }

  /** Whether any embedding batch step of the run is stored (P15-WO-15): one strongly consistent
    * Query of the run's partition for sort keys starting with `vector-batch#`, at most one item,
    * retried on transient errors. A batch step is written STARTED before its batch embeds anything,
    * so `false` means no pass has started a vector batch of the run.
    */
  def hasBatchSteps(runId: String): Either[StorageError, Boolean] =
    Retry
      .run(retry, sleeper)(
        store.query(
          table,
          "runId" -> AttributeValue.S(runId),
          Some(RunLedger.VectorBatchPrefix),
          1,
          None
        )
      )
      .result
      .map(_.items.nonEmpty)

  /** Moves one embedding batch from `prior` (what `getBatch` returned) to `next`: created with
    * `IfAbsent` (version 1) when there is no prior state, else `IfVersion(prior.version)` writing
    * `prior.version + 1`. A COMPLETED batch is terminal and is never written again; a batch whose
    * content hash differs from the stored one is refused. Only the run lease holder calls this.
    * Returns the entry now stored.
    */
  def putBatch(prior: Option[BatchEntry], next: BatchEntry): Either[StorageError, BatchEntry] =
    prior match {
      case Some(p) if p.status == RunLedger.Completed =>
        Left(StorageError.ConditionFailed(s"${p.runId}/${p.batchId}", "the batch is COMPLETED"))
      case Some(p) if p.contentHash != next.contentHash =>
        Left(
          StorageError.ConditionFailed(
            s"${p.runId}/${p.batchId}",
            s"stored with ${p.contentHash}; refusing ${next.contentHash}"
          )
        )
      case Some(p) =>
        val e = next.copy(version = p.version + 1)
        ConditionalPut
          .put(
            store,
            table,
            key(e.runId, RunLedger.vectorBatchStep(e.batchId)),
            batchItem(e),
            PutCondition.IfVersion(Tables.Version, p.version),
            retry,
            sleeper
          )
          .map(_ => e)
      case None =>
        val e = next.copy(version = 1L)
        ConditionalPut
          .put(
            store,
            table,
            key(e.runId, RunLedger.vectorBatchStep(e.batchId)),
            batchItem(e),
            PutCondition.IfAbsent,
            retry,
            sleeper
          )
          .map(_ => e)
    }

  private def expiry(seconds: Long): Long = clock().getEpochSecond + seconds

  private def elsewhere(runId: String, d: String) =
    LoadRefusal(RefusalCode.LOAD_IN_PROGRESS_ELSEWHERE, s"RunLedger $runId", d)

  /** Takes the run lease for `owner` (see the class comment). `contentHash` is the load manifest
    * sha256 of this attempt. The caller has already handled a COMPLETED run step.
    */
  def acquire(
      runId: String,
      contentHash: String,
      owner: String,
      seconds: Long
  ): Either[LoadRefusal, LedgerEntry] =
    get(runId, RunLedger.RunStep).left.map(LoadRefusal.storage("RunLedger", _)).flatMap {
      case None =>
        val e = LedgerEntry(
          runId,
          RunLedger.RunStep,
          RunLedger.Started,
          1L,
          contentHash,
          "-",
          None,
          Some(owner),
          Some(expiry(seconds))
        )
        put(e, PutCondition.IfAbsent) match {
          case Right(_)                                 => Right(e)
          case Left(StorageError.ConditionFailed(_, _)) =>
            Left(elsewhere(runId, "another loader created the run step first"))
          case Left(err) => Left(LoadRefusal.storage("RunLedger", err))
        }
      case Some(old) if old.status == RunLedger.Completed =>
        Left(LoadRefusal(RefusalCode.RUN_MISMATCH, "RunLedger", "the run step is COMPLETED"))
      case Some(old)
          if old.leaseOwner.exists(_ != owner) &&
            old.leaseExpiresAt.exists(_ > clock().getEpochSecond) =>
        Left(
          elsewhere(
            runId,
            s"the lease is held by ${old.leaseOwner.get} until epoch second ${old.leaseExpiresAt.get}"
          )
        )
      case Some(old) =>
        val e = old.copy(
          status = RunLedger.Started,
          version = old.version + 1,
          contentHash = contentHash,
          detail = "-",
          leaseOwner = Some(owner),
          leaseExpiresAt = Some(expiry(seconds))
        )
        put(e, PutCondition.IfVersion(Tables.Version, old.version)) match {
          case Right(_)                                 => Right(e)
          case Left(StorageError.ConditionFailed(_, _)) =>
            Left(elsewhere(runId, "another loader changed the run step while taking the lease"))
          case Left(err) => Left(LoadRefusal.storage("RunLedger", err))
        }
    }

  private def replace(old: LedgerEntry, next: LedgerEntry): Either[LoadRefusal, LedgerEntry] =
    put(next, PutCondition.IfVersion(Tables.Version, old.version)) match {
      case Right(_)                                 => Right(next)
      case Left(StorageError.ConditionFailed(_, d)) =>
        Left(
          LoadRefusal(
            RefusalCode.LEASE_LOST,
            s"RunLedger ${old.runId}",
            s"the run step changed under the lease ($d); another loader took over"
          )
        )
      case Left(err) => Left(LoadRefusal.storage("RunLedger", err))
    }

  /** Extends the lease held in `held` (the entry this loader last wrote). */
  def renew(held: LedgerEntry, seconds: Long): Either[LoadRefusal, LedgerEntry] =
    replace(held, held.copy(version = held.version + 1, leaseExpiresAt = Some(expiry(seconds))))

  /** Records the run outcome (`COMPLETED` or `PARTIAL`) and frees the lease. */
  def release(held: LedgerEntry, status: String, detail: String): Either[LoadRefusal, LedgerEntry] =
    replace(held, released(held, status, detail))

  /** The entry `release(held, status, detail)` writes. */
  private def released(held: LedgerEntry, status: String, detail: String): LedgerEntry =
    held.copy(
      status = status,
      version = held.version + 1,
      detail = if (detail.isEmpty) "-" else detail,
      leaseOwner = None,
      leaseExpiresAt = None
    )

  /** Frees the lease of `held` only while its holder still holds it (P15-WO-04): `release` with
    * `IfVersion(held.version)`; when that condition fails (the run step changed since `held`), the
    * run step is read again and released with `IfVersion` of the stored version only if it is not
    * COMPLETED and names the same lease owner (`held.leaseOwner`, the holder token: the loader ID,
    * unique per loader process); this covers a renewal this holder made that was stored but not
    * acknowledged. A stored step that is exactly the entry this release writes (this holder's own
    * release of `held`, stored but not acknowledged, for example when the call is sent again after
    * an interrupt aborted it; P15-WO-04a) is returned as written, with nothing written. A step
    * another loader holds (it took over after expiry), any other freed lease, or a COMPLETED step
    * is left as it is and nothing is written. Returns the entry written, or `None` when the lease
    * was not this holder's any more.
    */
  def releaseHeld(
      held: LedgerEntry,
      status: String,
      detail: String
  ): Either[LoadRefusal, Option[LedgerEntry]] =
    if (held.leaseOwner.isEmpty) Right(None)
    else
      release(held, status, detail) match {
        case Right(e)                                    => Right(Some(e))
        case Left(r) if r.code != RefusalCode.LEASE_LOST => Left(r)
        case Left(_)                                     =>
          get(held.runId, RunLedger.RunStep).left
            .map(LoadRefusal.storage("RunLedger", _))
            .flatMap {
              case Some(now) if now == released(held, status, detail) => Right(Some(now))
              case Some(now)
                  if now.step == RunLedger.RunStep && now.status != RunLedger.Completed &&
                    now.leaseOwner == held.leaseOwner =>
                release(now, status, detail).map(Some(_))
              case _ => Right(None)
            }
      }
}

object RunLedger {
  val Started: String = "STARTED"
  val Completed: String = "COMPLETED"
  val Partial: String = "PARTIAL"
  val Failed: String = "FAILED"

  /** A Neptune step whose load ID is stored but whose load has not been seen COMPLETED. */
  val Submitted: String = "SUBMITTED"

  /** A Neptune step whose load Neptune reported COMPLETED. Not terminal: a later pass with another
    * staged set (another hash) submits that set. Under the content binding (`ContentStep`) another
    * set can only be a table added to the set from the same manifest (for example AFFILIATED_WITH
    * once its enrichment is curated), never changed content of a table (repair 05, D1).
    */
  val Loaded: String = "LOADED"

  /** A Neptune step whose last submit has an unknown outcome (P11-REPAIR-06): the submit failed
    * with a transient error after it may have reached Neptune. `detail` names the
    * `neptune-submit#...` attempt step; `loadId` keeps the step's earlier load ID, if any. The
    * folder is not submitted again until the attempt is reconciled. When the staged set has changed
    * meanwhile (another `contentHash`), the attempt is reconciled against its own folder before the
    * new set is submitted (`storage-loader/7`, P11-REPAIR-17). From `storage-loader/8`
    * (P11-REPAIR-20) the attempt steps of every folder are also checked on every load listing of a
    * pass, including a final listing after its last submit.
    */
  val SubmitUnknown: String = "SUBMIT_UNKNOWN"

  /** The status of the `content` step: written once and never changed (repair 05). */
  val Pinned: String = "PINNED"

  val LeaseOwner: String = "leaseOwner"
  val LeaseExpiresAt: String = "leaseExpiresAt"

  val RunStep: String = "run"
  def entryStep(target: String, name: String, format: String): String =
    s"entry#$target#$name#$format"
  def neptuneStep(kind: String): String = s"neptune#$kind"

  /** Sort-key prefix of the Neptune submit-attempt steps (P11-REPAIR-06): one step per submit
    * attempt with an unknown outcome, numbered from 1 per kind, created with `IfAbsent`; status is
    * a `SubmitOutcome` name (`UNKNOWN`, then `RECONCILED` or `NOT_ACCEPTED`), `loadId` the adopted
    * load, `detail` a `SubmitAttemptRecord` JSON.
    */
  val NeptuneSubmitPrefix: String = "neptune-submit#"
  val MaxSubmitAttemptSteps: Int = 999
  def neptuneSubmitStep(kind: String, n: Int): String = f"$NeptuneSubmitPrefix$kind#$n%03d"

  /** Sort-key prefix of the Neptune failure steps (P15-WO-48, `storage-loader/13`): one step per
    * FAILED load, keyed by its load ID, created once with `create` (`IfAbsent`) and never written
    * again; status `FAILED`, `loadId` the failed load, `contentHash` its staged set hash, `detail`
    * a `NeptuneFailureRecord` JSON. Keyed by load ID (not numbered) so that recording the same
    * failure again, in a later pass or by the late sweep, is a no-op without a scan or a numbering
    * race. A run's failures are listed with a Query on this prefix.
    */
  val NeptuneFailurePrefix: String = "neptune-failure#"
  def neptuneFailureStep(kind: String, loadId: String): String =
    s"$NeptuneFailurePrefix$kind#$loadId"

  /** The content-binding step (`Pinned`): contentHash = `RunContent.hash`, detail = the
    * `RunContent.lines` it was computed from, so a refusal can name the entries that differ.
    */
  val ContentStep: String = "content"

  /** The vector-cap binding step (P15-WO-15, `storage-loader/12`; status `Pinned`): written once by
    * the first capped pass of a run, before any vector batch, with `pin`; contentHash =
    * `VectorCap.bindingHash(n)`, detail = `VectorCap.describe(n)`. Absent for a run never loaded
    * with a cap.
    */
  val VectorCapStep: String = "vector-cap"

  /** Sort-key prefix of the embedding batch steps (P8-WO-01). */
  val VectorBatchPrefix: String = "vector-batch#"
  def vectorBatchStep(batchId: String): String = VectorBatchPrefix + batchId

  val Attempts: String = "attempts"
  val Retries: String = "retries"
  val Members: String = "members"
  val Written: String = "written"
  val Unchanged: String = "unchanged"
  val Rejected: String = "rejected"
  val Embedded: String = "embedded"
  val Reused: String = "reused"
  val FailureReasons: String = "failureReasons"
}

/** The RunLedger state of one embedding batch (step `vector-batch#<batchId>`, P8-WO-01).
  *
  * @param status
  *   `STARTED` (written before the batch is processed, so a crash leaves it unfinished), `FAILED`
  *   (some summary was not stored for a reason other than invalid input) or `COMPLETED` (terminal)
  * @param contentHash
  *   the batch content hash (`VectorBatches.Batch.contentHash`); the batch ID carries its first 16
  *   hex characters
  * @param attempts
  *   load passes that started this batch (1 on the first)
  * @param retries
  *   retried calls (transient errors) over all attempts
  * @param members
  *   summary lines in the batch
  * @param written
  *   vectors written by the last attempt; `unchanged`, `rejected`, `embedded` (embedder results),
  *   `reused` (stored embeddings used) likewise
  * @param failureReasons
  *   the not-input rejection reasons of the last attempt with their counts, `REASON=n` joined by
  *   `,`; empty when none
  */
final case class BatchEntry(
    runId: String,
    batchId: String,
    status: String,
    version: Long,
    contentHash: String,
    attempts: Long,
    retries: Long,
    members: Long,
    written: Long = 0,
    unchanged: Long = 0,
    rejected: Long = 0,
    embedded: Long = 0,
    reused: Long = 0,
    failureReasons: String = "",
    detail: String = ""
)
