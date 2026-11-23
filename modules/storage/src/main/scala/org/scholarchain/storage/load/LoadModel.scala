package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets
import java.time.Instant

import org.scholarchain.core.ScholarPickler
import org.scholarchain.core.config.{S3VectorsIndexes, ScholarChainConfig, StorageConfig}
import org.scholarchain.storage.api.{
  DistanceMetric,
  EmbedLimits,
  EmbedRequestLimits,
  LoadParallelism,
  ObjectKey,
  ServiceLimits,
  StorageError
}
import org.scholarchain.storage.api.schema.{TableNames, VectorIndexes}

/** Version of the loader rules, recorded in every rejected record, ledger step and report.
  * `storage-loader/2` (repair 03): Neptune completion confirmed by load status, staged-set folders,
  * the run lease, the active-run order guard, and rejection classes. `storage-loader/3` (repair
  * 04): the graph-writer lease and high-water mark replace the active-run guard, the loader
  * activates a COMPLETED run, ledger calls are retried, embeddings are computed only in the write
  * phase, and the load manifest's snapshot must equal the run location's. `storage-loader/4`
  * (repair 05, defect D1, review round 13): a run ID is bound once, before any data write, to the
  * content hashes of its CSV and JSON-lines entries (the RunLedger `content` step); a later pass of
  * the same run ID with other text content is refused (`RUN_CONTENT_CHANGED`) with nothing written;
  * a DynamoDB or vector step COMPLETED with another hash is never written over. `storage-loader/5`
  * (Phase 8, P8-WO-01): vectors are embedded in manifest-driven batches tracked in the RunLedger
  * (`vector-batch#<id>` steps with attempts, retries and failure reasons; a resumed load skips
  * COMPLETED batches); a `DocumentRenderer` may render the embedded text, whose document is stored
  * at `textRef`; embeddings are reused by text hash, model and dimension (`curated/embeddings/`),
  * so unchanged text is never embedded twice; vector metadata adds `sourceDataset`,
  * `sourceVersion`, `templateId` and `templateVersion`. `storage-loader/6` (P11-REPAIR-06, review
  * finding P11-R1-07): a Neptune submit that fails with a transient error is never retried blindly;
  * it is recorded (`neptune-submit#<kind>#<nnn>` ledger step, Neptune step `SUBMIT_UNKNOWN`) and
  * reconciled through the load listing first; an accepted load found that way is recorded, reported
  * and polled; an unresolved one blocks a resubmit of its folder and keeps the run PARTIAL; the
  * load report lists every submit attempt (`neptuneSubmitAttempts`). `storage-loader/7`
  * (P11-REPAIR-17, review finding P11-R2-01): before every submit of a folder that has a
  * NOT_ACCEPTED attempt, the newest such attempt is reconciled again on a fresh load listing; a
  * load Neptune accepted late is recorded in that attempt step (RECONCILED, detail "accepted
  * late"), reported, adopted and polled instead of submitting the folder again, and a check that
  * cannot decide stops the submit; a `SUBMIT_UNKNOWN` Neptune step of a superseded set hash is
  * reconciled against its own folder before the current set is submitted, and while it stays
  * unresolved nothing is submitted. No schema change. `storage-loader/8` (P11-REPAIR-20,
  * continuation of P11-R2-01, test-engineer evidence R19-b1): every load listing the loader takes
  * (before any submit, and a final listing after the pass's last submit) is checked against the
  * open (UNKNOWN or NOT_ACCEPTED) attempts of EVERY folder of the run, not only the folder about to
  * be submitted; a late load found is recorded (RECONCILED, "accepted late"), reported and polled
  * until COMPLETED or FAILED; the run is not COMPLETED unless the final listing reached back past
  * every NOT_ACCEPTED attempt and showed no unrecorded load of its folder. Schema: the attempt
  * record gains the optional `checkedThrough` (absent in older records, read as `None`); no report
  * field is added. `storage-loader/9` (P11-REPAIR-22, review finding P11-R3-01): the
  * late-acceptance scan takes as the run's own the load IDs of EVERY attempt step of the run
  * (RECONCILED ones included), not only those of the open (UNKNOWN or NOT_ACCEPTED) steps, so a
  * load recorded only in a RECONCILED attempt step that no Neptune step holds any more is never
  * recorded again as a late load of an older NOT_ACCEPTED attempt of its folder (and so never
  * adopted instead of a submit); that attempt stays NOT_ACCEPTED and a final listing that reaches
  * back past it is stored as its `checkedThrough`. No schema change; no report field is added.
  * `storage-loader/10` (P13B-B4, review finding P11-R4-01): a load ID a submit returns DIRECTLY
  * while the folder has a NOT_ACCEPTED attempt (one the check before that submit left open) is
  * recorded in that attempt step (`SubmitAttemptRecord.acceptedAfter`) and is the run's own for
  * every later scan, so after the Neptune step moves on to another load (the direct load FAILED and
  * the folder was resubmitted with RESUME) the late-acceptance scan never records it as a late load
  * of that attempt (wrong attribution, attempt closed early). Schema: the attempt record gains the
  * optional `acceptedAfter` (absent in older records, read as `None`); no report field is added.
  * `storage-loader/11` (P15-WO-04 with its repair P15-WO-04a, review P15-WO-04 finding 1):
  * embedding is batched: the texts of one embedding batch are sent in requests of at most
  * `LoadSettings.embedRequestLimits` texts and bytes (`Embedder.embedAllCounted`, bounds keyed by
  * the embedding model, one text per request for a model whose limits are not known), never
  * spanning two batches, so `maxVectorsPerLoad` stays exact; every text keeps its own outcome. The
  * report counter `vectorBatches.embedCalls` now counts provider requests (one per batched request,
  * plus each single-text call of the HTTP 400 fallback, and one per text for an embedder without a
  * batch request) instead of one `embed` call per text. A pass stopped by an interrupt of the
  * loader thread (the batch dispatcher's `--max-seconds` stop) writes nothing more, is refused with
  * the new `RefusalCode.INTERRUPTED` and ends PARTIAL, and every exit of a pass that can still
  * write releases the run lease and the graph-writer lease only while this loader holds them
  * (`RunLedger.releaseHeld`), each release sent once more when a second interrupt aborts it
  * (`RunLoader.releasing`). Schema: no record or report field is added; `RefusalCode` gains
  * `INTERRUPTED`, which appears only in the report's `refusal` text and the run step's detail.
  * `storage-loader/12` (P15-WO-15, experiment-engineer P15-WO-07 blocker 1): an opt-in total vector
  * cap of a run (`LoadSettings.vectorCap`, unset by default), distinct from the per-pass budget
  * `maxVectorsPerLoad`: the vector entry loads the deterministic subset of the first n vector
  * candidates in manifest order (`VectorCap`, rule `vector-cap-v1`, chosen before the batch plan,
  * so it depends on neither batch size, timing nor pass), records every other summary line as
  * withheld (a `WITHHELD_BY_CAP` list under `reports/load-rejections/`, `S3Layout.loadCapWithheld`,
  * and the counters `EntryReport.vectorCap`, among them `vectorsWithheldByCap`), and COMPLETEs when
  * the subset is loaded, so the run can be activated. The cap is bound to the run once, before any
  * vector batch (the RunLedger `vector-cap` step, `RunLedger.pin`); a later pass with another cap,
  * or without one, embeds and writes nothing for the vector entry (FAILED, the run PARTIAL), and a
  * first capped pass of a run whose vectors an uncapped pass already started does the same. Without
  * a cap the vector entry loads as under `storage-loader/11`; the only additions are one RunLedger
  * read of the `vector-cap` step before the vector entry, and the report field
  * `EntryReport.vectorCap` (`null` then). Retrieval and the Neptune, DynamoDB and S3 loads are
  * unchanged. P15-WO-41 (no new rule version): the default and the upper bound of
  * `LoadSettings.maxFileBytes` are 1 GiB (256 MiB before); a run with a file between the two is
  * loaded instead of refused FILE_TOO_LARGE, and nothing a loaded run writes changes.
  * `storage-loader/13` (P15-WO-48, Experiment B attempt 8 loader passes B4 to B4-r3: the cause of
  * the FAILED Neptune loads was lost): the Neptune status call asks for Neptune's error detail
  * (`GET /loader/{loadId}?details=true&errors=true&page=1&errorsPerPage=10`,
  * load-api-reference-status-requests.html), and a FAILED status carries it bounded
  * (`GraphLoadStatus.failure`, `GraphLoadErrorDetail`: the overall status and counters, at most 10
  * failed feeds and 10 error logs with `errorCode`, `errorMessage`, `fileName` and `recordNum`, at
  * most 300 characters per text). Every FAILED load the loader sees (a set's load of record, a late
  * load polled by the final sweep, or a Neptune step already FAILED) is first recorded in its own
  * RunLedger step `neptune-failure#<kind>#<loadId>` (status FAILED, `NeptuneFailureRecord` JSON
  * `neptune-load-failure-v1`), created once with `IfAbsent` and never written again, so the RESUME
  * resubmit that reuses the `neptune#<kind>` step, and every later pass, leave it as it is; only
  * then does the Neptune step move to FAILED (its detail now names the failure step) and the folder
  * get resubmitted. A failure that cannot be recorded is not resubmitted: the Neptune step keeps
  * the load SUBMITTED and the next pass reads Neptune again. One `neptune_load_failed` JSON line
  * per newly recorded (or unrecordable) failure goes to the loader's log (`LoadEvents`, standard
  * error by default, as the `batch_run` summary), and the entry report's detail carries the bounded
  * summary. The opt-in `LoadSettings.resubmitFailedLoads = false` (default `true`, no CLI flag)
  * polls and records without resubmitting a FAILED load. Schema: additive only, the failure steps
  * are new sort keys and `GraphLoadStatus.failure` defaults to `None`; older ledgers read
  * unchanged. A COMPLETED load writes what it wrote under `storage-loader/12`, apart from the rule
  * version recorded in each item and report. `storage-loader/14` (P15-WO-50, the B4 diagnosis
  * recorded by `storage-loader/13`: Experiment B's nodes load was `LOAD_CANCELLED_DUE_TO_ERRORS`
  * with `OUT_OF_MEMORY_ERROR` on `nodes/<set>/Researcher/part-00000.csv`, 86,395 rows, on a
  * `db.t4g.medium` instance, and its relationships load failed on the dependency): the default
  * bulk-load `parallelism` (`LoadSettings.parallelism`) is LOW instead of MEDIUM, to run fewer
  * loader threads (load-api-reference-load.html: LOW is the vCPUs divided by 8, MEDIUM divided by
  * 2; how a fraction is rounded is not documented, so on a 2-vCPU instance both may be one thread,
  * see `NeptuneLoad.request`). Every new request, NEW or RESUME, carries it, including the RESUME
  * resubmit of a set first submitted at MEDIUM. Nothing else changes: the set hash and the set
  * folder depend only on the staged files, so a set submitted at MEDIUM is the same set at LOW; the
  * request stored in a Neptune step or a submit attempt is only a record of what was sent (no scan,
  * reconciliation or equality check reads its `parallelism`), so a load adopted from an attempt
  * step keeps the request Neptune ran; and the `neptune-failure#` steps are create-only as before.
  * Schema: none changed. A COMPLETED load is not submitted again and writes what it wrote under
  * `storage-loader/13`, apart from the rule version recorded in each item and report. P15-WO-54 (no
  * new rule version, as P15-WO-41): the `neptune_load_failed` line is now built inside the guard
  * that already ignored a throwing sink (`RunLoader` `emit`), so a non-fatal exception while it is
  * built drops that line and the pass goes on. Before, it ended the pass as a crash after the
  * failure step (and, on the main path, the FAILED Neptune step) was written, the leases kept until
  * they expired, and the next pass went on from the same ledger. No input is known to throw there.
  * No item, record, report field or request that a pass writes changes, and a COMPLETED load builds
  * no such line.
  */
val LoaderRuleVersion: String = "storage-loader/14"

/** Why a run or one of its entries is refused. A refusal stops before any write of that scope. */
enum RefusalCode {
  case MANIFEST_MISSING, MANIFEST_MALFORMED, MANIFEST_INVALID
  case RUN_MANIFEST_MISSING, RUN_MANIFEST_MALFORMED, RUN_MANIFEST_INVALID
  case RUN_MISMATCH, RUN_HAS_INVARIANT_FAILURES, PATH_OUTSIDE_RUN_ROOT
  case NO_DATA_FILES, UNEXPECTED_DATA_FILE, FILE_TOO_LARGE, CONTENT_HASH_MISMATCH
  case RECORD_COUNT_MISMATCH, FILE_NOT_UTF8, CSV_INVALID, DUPLICATE_ID_ACROSS_FILES
  case DANGLING_ENDPOINT, COAUTHOR_EVIDENCE_MISMATCH, ID_SET_MISMATCH
  case MENTION_MAPPING_UNSUPPORTED, WORK_POSITION_CHECK_MISSING
  case ENRICHMENT_NOT_CURATED, ENTRY_SCHEMA_MISMATCH, ENTRY_NOT_SUPPORTED
  case INDEX_MISMATCH, STAGING_MISMATCH, CONFIGURATION, STORAGE_FAILURE
  case LOAD_IN_PROGRESS_ELSEWHERE, LEASE_LOST, RUN_NOT_NEWER_THAN_GRAPH

  /** The loader thread was interrupted (the batch dispatcher's `--max-seconds` stop, P15-WO-04):
    * nothing more is written and the run lease is released PARTIAL; the next pass resumes.
    */
  case INTERRUPTED

  /** An earlier pass of the same run ID bound it to other CSV or JSON-lines content (repair 05,
    * defect D1, review round 13). Spark text output is deterministic per run ID, so nothing of the
    * changed run is written; it needs a new Spark run ID.
    */
  case RUN_CONTENT_CHANGED
}

/** A refusal: the code, where (manifest field, entry or file) and a readable detail. */
final case class LoadRefusal(code: RefusalCode, at: String, detail: String) {
  override def toString: String = s"$code at $at: $detail"
}

object LoadRefusal {
  def storage(at: String, e: StorageError): LoadRefusal =
    LoadRefusal(RefusalCode.STORAGE_FAILURE, at, e.message)
}

/** Why one item or vector was not written. The rest of its entry is still loaded.
  *
  * `inputInvalid` is true only when the input record itself is plainly invalid (it breaks a core
  * rule, a key or size limit, or repeats a key with other content); such a record can never load
  * and does not keep its entry open. Every other reason (a conflict with what is stored, a read or
  * write that failed after retries, an embedding service failure or unusable embedding) keeps the
  * entry FAILED, the run PARTIAL, and the entry is retried by the next load (review round 8 finding
  * 5).
  */
enum RejectReason(val inputInvalid: Boolean) {
  case RECORD_INVALID extends RejectReason(true)
  case KEY_INVALID extends RejectReason(true)
  case ITEM_TOO_LARGE extends RejectReason(true)
  case DUPLICATE_KEY_CONFLICT extends RejectReason(true)
  case VECTOR_METADATA_INVALID extends RejectReason(true)
  case DUPLICATE_VECTOR_KEY extends RejectReason(true)
  case NO_INDEX_FOR_SUMMARY extends RejectReason(true)

  /** The embedder refused the text itself as invalid input. */
  case EMBEDDING_INPUT_INVALID extends RejectReason(true)

  /** The renderer cannot render this summary (`RenderError.InvalidInput`). */
  case RENDER_INPUT_INVALID extends RejectReason(true)

  case EXISTING_ITEM_CONFLICT extends RejectReason(false)
  case EXISTING_VECTOR_CONFLICT extends RejectReason(false)
  case UNPROCESSED_AFTER_RETRIES extends RejectReason(false)

  /** A read (BatchGetItem, GetVectors) failed with a permanent error. */
  case READ_FAILED extends RejectReason(false)
  case WRITE_FAILED extends RejectReason(false)
  case TEXT_STORE_FAILED extends RejectReason(false)

  /** The embedding service failed (transient after retries, or unavailable). */
  case EMBEDDING_FAILED extends RejectReason(false)

  /** The embedder returned an unusable vector (wrong size, non-finite, zero for cosine). */
  case EMBEDDING_INVALID extends RejectReason(false)

  /** The renderer failed (`RenderError.Failed`); the summary itself is not judged. */
  case RENDER_FAILED extends RejectReason(false)

  /** The renderer returned a document that breaks `EmbeddingDocument.problems` (a renderer fault).
    */
  case DOCUMENT_INVALID extends RejectReason(false)

  /** The stored embedding of this text and model could not be read or written after retries. */
  case EMBEDDING_CACHE_FAILED extends RejectReason(false)

  /** The stored embedding of this text and model is unusable (wrong format, size or hash); it is
    * never replaced, so a human inspects it.
    */
  case EMBEDDING_CACHE_INVALID extends RejectReason(false)
}

/** One rejected item or vector, with its provenance. Written as one JSON line to
  * `reports/load-rejections/<run>/<target>/<name>.<format>.<content tag>.jsonl`
  * (`S3Layout.loadRejections`; the tag makes the key content-addressed).
  *
  * @param inputPath
  *   the object the record was read from (`s3://...`)
  * @param recordNumber
  *   one-based line number in that object
  * @param sourceDataset
  *   `LoadManifest.provenance.sourceDataset` of the run
  * @param sourceVersion
  *   `LoadManifest.provenance.sourceVersion` of the run (the dataset snapshot)
  * @param outputPath
  *   the table, index or object the record was meant for
  */
final case class RejectedRecord(
    runId: String,
    target: String,
    entryName: String,
    format: String,
    schemaVersion: String,
    inputPath: String,
    recordNumber: Long,
    recordKey: Option[String],
    reason: String,
    detail: String,
    outputPath: String,
    sourceDataset: String,
    sourceVersion: String,
    ruleVersion: String
)

object RejectedRecord {
  given rw: ScholarPickler.ReadWriter[RejectedRecord] = ScholarPickler.macroRW
}

/** What happened to one load entry. */
enum EntryStatus {

  /** Written in this attempt (only plainly invalid input records may have been rejected), or for a
    * Neptune table: its load reached Neptune COMPLETED in this attempt.
    */
  case LOADED

  /** The ledger already holds this entry complete with the same content hash; nothing written. */
  case ALREADY_LOADED

  /** A Neptune table whose load was submitted (or is still queued or running); not complete. */
  case SUBMITTED

  /** Refused for its own reason (`detail`); other entries of the run still load. */
  case WITHHELD

  /** Refused, and the whole run with it. */
  case REFUSED

  /** Not loaded in this phase (for example vectors without an embedder, or embedding batches left
    * for the next pass by `LoadSettings.maxVectorsPerLoad`); not an error.
    */
  case DEFERRED

  /** Not a loader-ready entry (PARQUET, or an S3 copy entry); ignored by this loader. */
  case NOT_SELECTED

  /** Some record was not written for a reason other than invalid input (a conflict, a failed read
    * or write, an embedding failure), or its Neptune load FAILED; the ledger keeps the entry open
    * and the next load retries it.
    */
  case FAILED
}

/** The embedding batches of the vector entry in one load pass (P8-WO-01).
  *
  * @param batchSize
  *   `LoadSettings.vectorBatchSize` of the pass (summaries per batch)
  * @param planned
  *   batches in the deterministic plan of the entry
  * @param completed
  *   batches processed and COMPLETED in this pass
  * @param skipped
  *   batches already COMPLETED by an earlier pass (nothing read, embedded or written for them)
  * @param failed
  *   batches processed in this pass and left FAILED (retried by the next load)
  * @param left
  *   batches not attempted in this pass (the `maxVectorsPerLoad` budget, or the lease was lost)
  * @param embedded
  *   texts embedded in this pass (one embedder result per distinct text hash)
  * @param embedCalls
  *   embedder PROVIDER REQUESTS made in this pass, retries included (`storage-loader/11`,
  *   P15-WO-04a): the sum of `EmbedAllResult.requests` over every `Embedder.embedAllCounted` call,
  *   that is one per batched request, plus one per single-text call of the HTTP 400 one-by-one
  *   fallback of `Embedder.batching`, and one per text under the default (per-text) implementation;
  *   an answer outside the port contract (a throwable, `null`, a wrong result count or a negative
  *   count) counts as one request per text sent. Retries an adapter makes inside one call are not
  *   counted. Under `storage-loader/10` and earlier one `embed` call per text
  * @param reused
  *   texts whose stored embedding was reused (no embedder call)
  * @param cacheWritten
  *   embeddings newly stored for reuse
  */
final case class VectorBatchCounters(
    batchSize: Int,
    planned: Int,
    completed: Int,
    skipped: Int,
    failed: Int,
    left: Int,
    embedded: Long,
    embedCalls: Long,
    reused: Long,
    cacheWritten: Long
)

object VectorBatchCounters {
  given rw: ScholarPickler.ReadWriter[VectorBatchCounters] = ScholarPickler.macroRW
}

/** The total vector cap of the vector entry (`LoadSettings.vectorCap`, P15-WO-15,
  * `storage-loader/12`); set only when the pass has a cap. The selection is `VectorCap.select`.
  *
  * @param cap
  *   the run's cap n
  * @param rule
  *   the selection rule version (`VectorCap.RuleVersion`)
  * @param candidates
  *   vector candidates of the entry: distinct summary lines (by exact line text) that are not
  *   rejected as plainly invalid input
  * @param selected
  *   candidates in the subset, min(cap, candidates); only these are embedded and written (the
  *   per-pass budget `maxVectorsPerLoad` and the batch counters apply to them)
  * @param vectorsWithheldByCap
  *   candidates withheld by the cap (`candidates - selected`): never embedded, never written, never
  *   reported as loaded
  * @param linesWithheldByCap
  *   summary lines withheld by the cap, each listed in `withheldObject`: the withheld candidates
  *   plus every identical repeat of one (a repeat follows the line it repeats)
  * @param withheldObject
  *   the `WITHHELD_BY_CAP` list (`S3Layout.loadCapWithheld`, one `RejectedRecord` JSON line per
  *   withheld line, content-addressed: the same subset always gives the same key); `None` when
  *   nothing is withheld, or when the pass stopped before it could be written
  */
final case class VectorCapCounters(
    cap: Int,
    rule: String,
    candidates: Long,
    selected: Long,
    vectorsWithheldByCap: Long,
    linesWithheldByCap: Long,
    withheldObject: Option[String]
)

object VectorCapCounters {
  given rw: ScholarPickler.ReadWriter[VectorCapCounters] = ScholarPickler.macroRW
}

/** Counters and outcome of one entry. `markerFiles` counts the `_SUCCESS` and `.crc` objects seen
  * and left out; `written` new items, objects or vectors; `unchanged` identical ones already
  * present; `vectorBatches` the embedding batches of the vector entry; `vectorCap` its total cap,
  * when the pass has one (`storage-loader/12`).
  */
final case class EntryReport(
    target: String,
    name: String,
    format: String,
    schemaVersion: String,
    status: EntryStatus,
    inputPaths: Vector[String] = Vector.empty,
    dataFiles: Int = 0,
    markerFiles: Int = 0,
    records: Long = 0,
    written: Long = 0,
    unchanged: Long = 0,
    rejected: Long = 0,
    duplicatesIdentical: Long = 0,
    batches: Int = 0,
    retries: Int = 0,
    outputPath: String = "",
    detail: String = "",
    vectorBatches: Option[VectorBatchCounters] = None,
    vectorCap: Option[VectorCapCounters] = None
)

object EntryReport {
  given rw: ScholarPickler.ReadWriter[EntryStatus] =
    ScholarPickler.enumRW("EntryStatus", EntryStatus.values.toSeq)(_.toString)
  import VectorBatchCounters.given
  import VectorCapCounters.given
  given entryRw: ScholarPickler.ReadWriter[EntryReport] = ScholarPickler.macroRW
}

/** Outcome of a whole run load. */
enum RunStatus {

  /** Every selected entry loaded or already loaded, every Neptune load COMPLETED, and the report
    * and its ArtifactRegistry record stored. Terminal: a later load writes nothing.
    */
  case COMPLETED

  /** Some entries were withheld, deferred, failed or still loading in Neptune; a later load resumes
    * the rest.
    */
  case PARTIAL

  /** Nothing written: the run or one of its required entries was refused. */
  case REFUSED

  /** The ledger already holds the run COMPLETED with the same manifest, and its report and
    * ArtifactRegistry record were found; no load write was made (the active pointer may be moved,
    * see `activation`).
    */
  case ALREADY_LOADED

  /** The ledger holds the run COMPLETED with the same manifest, but its report or ArtifactRegistry
    * record is missing or names another manifest (`refusal` says which). Nothing was written, the
    * run is NOT registered and is never activated; the run step is terminal, so a human repairs the
    * registration (review round 11 N6).
    */
  case UNREGISTERED
}

/** What the active-run pointer write did after a run reached COMPLETED. */
enum ActivationStatus {

  /** The pointer now names this run (created with IfAbsent, or moved with IfVersion). */
  case ACTIVATED

  /** The pointer already named this run; nothing written. */
  case ALREADY_ACTIVE

  /** The pointer was left as it is: it names a run that is not older, it cannot be ordered, the
    * race was lost too often, or the registry failed (`detail`). A later load of the run tries
    * again.
    */
  case NOT_ACTIVATED
}

/** Outcome of the activation step, with the run the pointer named when the step ended. */
final case class ActivationReport(
    status: ActivationStatus,
    activeRunId: Option[String],
    detail: String
)

object ActivationReport {
  given statusRw: ScholarPickler.ReadWriter[ActivationStatus] =
    ScholarPickler.enumRW("ActivationStatus", ActivationStatus.values.toSeq)(_.toString)
  given rw: ScholarPickler.ReadWriter[ActivationReport] = ScholarPickler.macroRW
}

/** The load report, with the provenance of the load (source dataset and version, input, rule
  * version, outputs, counters per entry).
  *
  * @param activation
  *   set only on the returned report of a COMPLETED or ALREADY_LOADED run; the stored report is
  *   written before activation and always has `None`
  * @param neptuneLoadIds
  *   every load ID Neptune accepted for this pass, including one found by reconciling a submit with
  *   an unknown outcome (P11-REPAIR-06)
  * @param neptuneSubmitAttempts
  *   every Neptune submit attempt of this pass, and every earlier unknown-outcome attempt this pass
  *   reconciled, in order (P11-REPAIR-06)
  */
final case class LoadReport(
    runId: String,
    status: RunStatus,
    sourceDataset: String,
    sourceVersion: String,
    inputPath: String,
    loadManifestSha256: String,
    runManifestSha256: String,
    ruleVersion: String,
    attempt: Long,
    entries: Vector[EntryReport],
    neptuneLoadIds: Vector[String],
    rejectionObjects: Vector[String],
    refusal: Option[String],
    activation: Option[ActivationReport] = None,
    neptuneSubmitAttempts: Vector[NeptuneSubmitAttempt] = Vector.empty
) {

  /** Summaries withheld by the run's vector cap (`EntryReport.vectorCap`, `storage-loader/12`): the
    * sum of `vectorsWithheldByCap` over the entries; 0 without a cap. For a batch summary counter.
    */
  def vectorsWithheldByCap: Long = entries.flatMap(_.vectorCap).map(_.vectorsWithheldByCap).sum

  /** The run's vector cap, when this pass had one (`EntryReport.vectorCap`). */
  def vectorCap: Option[Int] = entries.flatMap(_.vectorCap).headOption.map(_.cap)
}

object LoadReport {
  import EntryReport.given
  import ActivationReport.given
  import NeptuneSubmitAttempt.given
  given statusRw: ScholarPickler.ReadWriter[RunStatus] =
    ScholarPickler.enumRW("RunStatus", RunStatus.values.toSeq)(_.toString)
  given rw: ScholarPickler.ReadWriter[LoadReport] = ScholarPickler.macroRW
}

/** Where a Spark run lives: the folder `graph/spark/<snapshot>/<run>/` (`S3Layout.sparkRun`). */
final case class RunLocation(root: ObjectKey, runId: String, snapshot: String)

/** Loader settings. Every name and endpoint comes from configuration; build them with
  * `LoadSettings.fromConfig` (`config-v1`): buckets from `storage`, the loader role ARN from
  * `neptune.loaderRoleArn`, the DynamoDB table names from `dynamoDb`, the vector bucket, indexes,
  * dimension and metric from `s3Vectors`, the embedding model from `models.embeddingModel`, the
  * region from `application.region`.
  *
  * @param loaderId
  *   who holds the RunLedger lease while loading (unique per loader process, from the composition
  *   root)
  * @param clock
  *   the current time, for lease expiry and ledger `updatedAt` (tests pass a fixed clock)
  * @param parallelism
  *   the Neptune bulk-load `parallelism` of every request (`NeptuneLoad.request`). Default LOW
  *   since P15-WO-50 (`storage-loader/14`; MEDIUM before): Experiment B's nodes load ran out of
  *   memory (`OUT_OF_MEMORY_ERROR`) on `db.t4g.medium` at MEDIUM. Not set from configuration
  * @param maxFileBytes
  *   largest file read into memory, checked against its `head` length before it is read: every run
  *   data file (`RunFiles`) and every file of the Hadoop enrichment export (`CuratedEnrichment`); a
  *   larger one is refused FILE_TOO_LARGE. 1 to `MaxFileBytesLimit` (1 GiB); default
  *   `DefaultMaxFileBytes`, 1 GiB since P15-WO-41 (256 MiB before). Spark writes each loader table
  *   as ONE part file, and Experiment B's semantic-summary JSON-lines file is estimated at about
  *   259 to 286 MB, above the old 268,435,456 bytes
  * @param leaseSeconds
  *   how long the run lease and the graph-writer lease last without renewal; the loader renews the
  *   run lease before each write phase, and both leases before each Neptune submit and each status
  *   poll
  * @param statusPolls
  *   how many times one load pass asks Neptune for a load's status after submitting or finding it
  *   pending (a pending load leaves the run PARTIAL; the next pass asks again)
  * @param statusPollMillis
  *   wait before each status poll after the first; `check` refuses a value for which one wait plus
  *   the retry waits of the calls between two renewals plus a 30 s margin is not below
  *   `leaseSeconds`
  * @param vectorBatchSize
  *   summaries per embedding batch (1 to `ServiceLimits.VectorsPerPut`); the run lease is renewed
  *   before each batch, so `check` refuses a size whose worst-case batch time
  *   (`vectorBatchGapMillis`) is not below `leaseSeconds`. Default 50: with the default retry
  *   policy and the 900 s lease its bound is 268 calls x 1.7 s + 30 s = 485.6 s for requests of 50
  *   texts (`voyage-4-lite`) and 267 calls x 1.7 s + 30 s = 483.9 s for one text per request (a
  *   model with unknown limits); a size of about 100 or more needs a longer lease
  * @param maxVectorsPerLoad
  *   the most summaries one load pass processes (at least `vectorBatchSize`, at most
  *   `MaxVectorsPerLoadLimit`); batches beyond it are left for the next pass (DEFERRED, the run
  *   PARTIAL); a per-pass budget, not a total: for a total see `vectorCap`
  * @param embedBatchSize
  *   the most texts per embedder request (`Embedder.embedAllCounted`, P15-WO-04), 1 to
  *   `EmbedLimits.MaxInputsPerRequest` (1,000, the most any known model takes). The request bounds
  *   actually used are `LoadSettings.embedRequestLimits`: at most this many texts and at most what
  *   the configured embedding model takes (`EmbedLimits.forModel`, keyed by model ID since
  *   P15-WO-04a: `voyage-4-lite` 1,000 texts and 1,000,000 UTF-8 bytes, the stand-in for its
  *   1M-token limit; any other model one text per request). Requests never span embedding batches,
  *   so the effective size is also at most `vectorBatchSize`. Default 50: for `voyage-4-lite` one
  *   request per default batch of 50 summaries (10,000 summaries are 200 requests instead of
  *   10,000); 1 is the one-text-per-request behaviour of `storage-loader/10` and earlier
  * @param vectorCap
  *   the opt-in TOTAL vector cap of the run (P15-WO-15, `storage-loader/12`), 1 to
  *   `MaxVectorsPerLoadLimit`; `None` (the default) is no cap and the `storage-loader/11` vector
  *   load. Unlike `maxVectorsPerLoad`, a per-pass budget whose excess is DEFERRED to the next pass,
  *   the cap chooses once which summaries the run ever loads: the first n vector candidates in
  *   manifest order (`VectorCap`); every other summary is withheld (listed and counted, never
  *   embedded or written), and the vector entry COMPLETEs when the subset is loaded. The cap is
  *   bound to the run by its first capped pass (RunLedger step `vector-cap`); every later pass must
  *   give the same cap
  * @param resubmitFailedLoads
  *   (P15-WO-48, `storage-loader/13`) whether a Neptune load found FAILED is resubmitted once with
  *   RESUME in the same pass. `true` (the default) is the behaviour of every earlier rule. `false`
  *   is a diagnosis-only pass for the FAILED loads: each is polled and recorded (failure step, the
  *   Neptune step FAILED, the `neptune_load_failed` line) and nothing is resubmitted for it, so the
  *   set is FAILED and the run PARTIAL; a set with no stored load, or with a new staged set, is
  *   still submitted NEW. No CLI flag sets it (wiring is a services change)
  *
  * Memory bound (review round 8 finding 6 and its round 11 omission; a condition before Part B and
  * any full-scale load): each file is at most `maxFileBytes`, but a load holds at once every
  * selected data file of the run with its parsed rows, lines and items, the whole enrichment export
  * while it is hashed and copied, and, in the vector phase, every prepared summary with its stored
  * document bytes, plus the embeddings of one batch at a time (`vectorBatchSize` x `dimension` x 4
  * bytes, P8-WO-01). Whole-run memory is therefore several times the sum of the selected files plus
  * the export, and unbounded beyond the per-file cap; full scale needs streaming or set-based
  * checks. The per-file cap therefore keeps every single array within JVM limits and refuses absurd
  * files before they are read; it does not bound the whole run, which the loader task's heap must
  * (P15-WO-41 estimate for Experiment B: about 4 to 6 GB of a 12 GiB heap).
  */
final case class LoadSettings(
    storage: StorageConfig,
    region: String,
    neptuneLoaderRoleArn: String,
    tables: TableNames,
    vectorBucket: String,
    vectorIndexNames: S3VectorsIndexes,
    vectorDimension: Int,
    vectorMetric: DistanceMetric,
    embeddingModel: String,
    loaderId: String,
    clock: () => Instant,
    parallelism: LoadParallelism = LoadParallelism.LOW,
    retry: RetryPolicy = RetryPolicy.Default,
    listPageSize: Int = 1000,
    maxListPages: Int = 10000,
    maxFileBytes: Long = LoadSettings.DefaultMaxFileBytes,
    leaseSeconds: Long = 900,
    statusPolls: Int = 1,
    statusPollMillis: Long = 10000,
    vectorBatchSize: Int = 50,
    maxVectorsPerLoad: Int = 10000,
    embedBatchSize: Int = 50,
    vectorCap: Option[Int] = None,
    resubmitFailedLoads: Boolean = true
)

object LoadSettings {

  /** Core's role ARN rule (`ConfigValidator`, `neptune.loaderRoleArn`): partition `aws` or
    * `aws-<suffix>`, a 12-digit account, `role/`, an optional path of non-empty segments, a role
    * name of 1 to 64 characters; at most 2,048 characters in all.
    */
  private val RoleArn =
    "^arn:aws(?:-[a-z]+)*:iam::[0-9]{12}:role/(?:[A-Za-z0-9+=,.@_-]+/)*[A-Za-z0-9+=,.@_-]{1,64}$".r
  private val RoleArnMax = 2048
  private val Region = "^[a-z]{2}(-[a-z]+)+-[0-9]$".r
  private val LoaderIdMax = 128

  private def bad(at: String, d: String) = Left(LoadRefusal(RefusalCode.CONFIGURATION, at, d))

  /** Settings from `config-v1`. Each storage-load value that is not configured is a CONFIGURATION
    * refusal naming its key, never a fallback or a built-in value: the `dynamoDb` section,
    * `neptune.loaderRoleArn`, `s3Vectors.dimension`, `s3Vectors.distanceMetric` (which must also be
    * a metric storage knows, `DistanceMetric.fromConfig`). Messages never repeat a configured
    * value.
    */
  def fromConfig(
      cfg: ScholarChainConfig,
      loaderId: String,
      clock: () => Instant
  ): Either[LoadRefusal, LoadSettings] =
    if (cfg == null) bad("config", "is required")
    else
      for {
        dyn <- cfg.dynamoDb.toRight(
          LoadRefusal(RefusalCode.CONFIGURATION, "dynamoDb", "the dynamoDb section is not set")
        )
        role <- cfg.neptune.loaderRoleArn.toRight(
          LoadRefusal(RefusalCode.CONFIGURATION, "neptune.loaderRoleArn", "is not set")
        )
        dimension <- cfg.s3Vectors.dimension.toRight(
          LoadRefusal(RefusalCode.CONFIGURATION, "s3Vectors.dimension", "is not set")
        )
        metricText <- cfg.s3Vectors.distanceMetric.toRight(
          LoadRefusal(RefusalCode.CONFIGURATION, "s3Vectors.distanceMetric", "is not set")
        )
        metric <- DistanceMetric
          .fromConfig(metricText)
          .toRight(
            LoadRefusal(
              RefusalCode.CONFIGURATION,
              "s3Vectors.distanceMetric",
              "is not a distance metric storage knows (cosine)"
            )
          )
        names <- TableNames
          .of(dyn.physicalByLogicalId)
          .left
          .map(e => LoadRefusal(RefusalCode.CONFIGURATION, "dynamoDb", e.message))
        settings <- check(
          LoadSettings(
            storage = cfg.storage,
            region = cfg.application.region,
            neptuneLoaderRoleArn = role,
            tables = names,
            vectorBucket = cfg.s3Vectors.vectorBucket,
            vectorIndexNames = cfg.s3Vectors.indexes,
            vectorDimension = dimension,
            vectorMetric = metric,
            embeddingModel = cfg.models.embeddingModel,
            loaderId = loaderId,
            clock = clock
          )
        )
      } yield settings

  /** Configuration problems found before any read or write. */
  def check(s: LoadSettings): Either[LoadRefusal, LoadSettings] =
    if (s.storage == null) bad("storage", "is required")
    else if (
      Vector(
        s.storage.rawBucket,
        s.storage.curatedBucket,
        s.storage.graphBucket,
        s.storage.ragBucket
      )
        .exists(b => b == null || b.trim.isEmpty) ||
      Vector(s.storage.reportsBucket, s.storage.logsBucket).exists(
        _.exists(b => b == null || b.trim.isEmpty)
      )
    ) bad("storage", "every bucket name is required")
    else if (s.region == null || !Region.matches(s.region)) bad("region", "must be an AWS region")
    else if (
      s.neptuneLoaderRoleArn == null || s.neptuneLoaderRoleArn.length > RoleArnMax ||
      !RoleArn.matches(s.neptuneLoaderRoleArn)
    )
      bad("neptuneLoaderRoleArn", "must be an IAM role ARN")
    else if (s.tables == null) bad("tables", "is required")
    else if (s.vectorBucket == null || s.vectorBucket.trim.isEmpty)
      bad("vectorBucket", "is required")
    else if (s.vectorIndexNames == null) bad("vectorIndexNames", "is required")
    else if (
      s.vectorDimension < ServiceLimits.VectorMinDimension ||
      s.vectorDimension > ServiceLimits.VectorMaxDimension
    )
      bad("vectorDimension", "must be within 1..4096")
    else if (s.vectorMetric == null) bad("vectorMetric", "is required")
    else if (
      s.embeddingModel == null || s.embeddingModel.trim.isEmpty ||
      s.embeddingModel.getBytes(StandardCharsets.UTF_8).length > VectorIndexes.MaxModelIdBytes
    )
      bad("embeddingModel", s"must be a model ID of 1 to ${VectorIndexes.MaxModelIdBytes} bytes")
    else if (s.loaderId == null || s.loaderId.trim.isEmpty || s.loaderId.length > LoaderIdMax)
      bad("loaderId", s"must be 1 to $LoaderIdMax characters")
    else if (s.clock == null) bad("clock", "is required")
    else if (s.listPageSize < 1 || s.listPageSize > 1000) bad("listPageSize", "must be 1..1000")
    else if (s.maxListPages < 1) bad("maxListPages", "must be at least 1")
    else if (s.maxFileBytes < 1 || s.maxFileBytes > MaxFileBytesLimit)
      bad("maxFileBytes", s"must be 1..$MaxFileBytesLimit")
    else if (s.leaseSeconds < 60 || s.leaseSeconds > 86400)
      bad("leaseSeconds", "must be 60..86400")
    else if (s.statusPolls < 1 || s.statusPolls > 1000) bad("statusPolls", "must be 1..1000")
    else if (s.statusPollMillis < 0 || s.statusPollMillis > 600000)
      bad("statusPollMillis", "must be 0..600000")
    else if (s.retry == null) bad("retry", "is required")
    else if (s.vectorBatchSize < 1 || s.vectorBatchSize > ServiceLimits.VectorsPerPut)
      bad("vectorBatchSize", s"must be 1..${ServiceLimits.VectorsPerPut}")
    else if (
      s.maxVectorsPerLoad < s.vectorBatchSize || s.maxVectorsPerLoad > MaxVectorsPerLoadLimit
    )
      bad("maxVectorsPerLoad", s"must be vectorBatchSize..$MaxVectorsPerLoadLimit")
    else if (s.embedBatchSize < 1 || s.embedBatchSize > EmbedLimits.MaxInputsPerRequest)
      bad("embedBatchSize", s"must be 1..${EmbedLimits.MaxInputsPerRequest}")
    else if (s.vectorCap == null || s.vectorCap.exists(n => n < 1 || n > MaxVectorsPerLoadLimit))
      bad("vectorCap", s"must be unset or 1..$MaxVectorsPerLoadLimit")
    else if (vectorBatchGapMillis(s) >= s.leaseSeconds * 1000)
      bad(
        "vectorBatchSize",
        "the worst-case time of one embedding batch (every retried call at its longest wait, plus " +
          "a latency allowance per call, plus a 30 s margin) must be below leaseSeconds"
      )
    else if (renewalGapMillis(s) >= s.leaseSeconds * 1000)
      bad(
        "statusPollMillis",
        "one status-poll wait plus the retry waits between two lease renewals plus a 30 s margin " +
          "must be below leaseSeconds"
      )
    else Right(s)

  /** Margin kept between the longest gap between two lease renewals and the lease length. */
  val LeaseMarginMillis: Long = 30000

  /** Retried calls between two renewals in the Neptune poll loop: the renewals themselves (run and
    * graph lease), one status call, and the ledger read and write that record its outcome.
    */
  val RetriedCallsPerRenewal: Int = 5

  /** Upper bound of `maxFileBytes`: 1 GiB (1,073,741,824 bytes), P15-WO-41. Half the JVM array
    * limit (about 2^31 elements), so the file's `Array[Byte]`, a growable buffer that doubles while
    * the object is read, and the UTF-16 `char` array its text decodes to (at most one char per
    * byte) each stay below that limit. Above it a file is refused FILE_TOO_LARGE before it is read;
    * `check` refuses a larger setting.
    */
  val MaxFileBytesLimit: Long = 1L << 30

  /** Default `maxFileBytes` (P15-WO-41): the limit itself, 1 GiB; 256 MiB before. */
  val DefaultMaxFileBytes: Long = MaxFileBytesLimit

  /** Upper bound of `maxVectorsPerLoad`. */
  val MaxVectorsPerLoadLimit: Int = 1000000

  /** Latency allowed per call when bounding one embedding batch (`vectorBatchGapMillis`). */
  val CallLatencyAllowanceMillis: Long = 200

  /** Retried calls of one embedding batch of `n` summaries with embedder requests of at most
    * `embedBatchSize` texts (the effective size, `embedRequestLimits(s).maxInputs`), an upper
    * bound: per summary the embedding read, one single-text embedder request (the one-by-one
    * fallback of a request refused as invalid input, `Embedder.batching`), the embedding write, the
    * read-back after a refused write, and the semantic-context put (5); one batched embedder
    * request per `embedBatchSize` texts when that is more than one (P15-WO-04; with one text per
    * request the bound is the `storage-loader/10` one); GetVectors (100 keys) and PutVectors (500
    * vectors) over at most `min(n, 5)` indexes; the ledger read, the STARTED and final batch writes
    * and the lease renewal, each conditional put with its read-back (7).
    */
  def retriedCallsPerVectorBatch(n: Int, embedBatchSize: Int): Long = {
    val indexes = math.min(n, 5).toLong
    // Requests of one text are the single-text request already counted per summary (no fallback
    // exists for them), so only requests of several texts add calls (P15-WO-04a).
    val requests =
      if (embedBatchSize <= 1) 0L else (n.toLong + embedBatchSize - 1) / embedBatchSize
    5L * n + requests + (indexes + n / 100) + (indexes + n / 500) + 7L
  }

  /** The longest time one embedding batch can hold the run lease without renewal (round 12 finding
    * 1 applied to the vector phase): every retried call at its longest total wait plus
    * `CallLatencyAllowanceMillis`, plus `LeaseMarginMillis`.
    */
  def vectorBatchGapMillis(s: LoadSettings): Long =
    retriedCallsPerVectorBatch(s.vectorBatchSize, embedRequestLimits(s).maxInputs) *
      (s.retry.maxTotalDelayMillis + CallLatencyAllowanceMillis) + LeaseMarginMillis

  /** The bounds of one embedder request of a load with `s` (P15-WO-04a, review P15-WO-04 finding
    * 5): at most `embedBatchSize` texts and at most what the configured embedding model takes
    * (`EmbedLimits.forModel(s.embeddingModel)`, one text per request for a model whose limits are
    * not known), and that model's byte bound. The loader refuses an embedder whose `modelId` is not
    * `embeddingModel`, so this is the embedder's model.
    */
  def embedRequestLimits(s: LoadSettings): EmbedRequestLimits = {
    val model = EmbedLimits.forModel(s.embeddingModel)
    EmbedRequestLimits(math.max(1, math.min(s.embedBatchSize, model.maxInputs)), model.maxTextBytes)
  }

  /** The longest time between two lease renewals in the Neptune poll loop (round 11 N3). */
  def renewalGapMillis(s: LoadSettings): Long =
    s.statusPollMillis + RetriedCallsPerRenewal * s.retry.maxTotalDelayMillis + LeaseMarginMillis
}
