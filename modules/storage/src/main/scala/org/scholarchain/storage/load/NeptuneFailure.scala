package org.scholarchain.storage.load

import org.scholarchain.core.ScholarPickler
import org.scholarchain.storage.api.*

/** The durable record of one FAILED Neptune bulk load (P15-WO-48, `storage-loader/13`): the
  * `detail` of the RunLedger step `neptune-failure#<kind>#<loadId>`
  * (`RunLedger.neptuneFailureStep`, status `FAILED`, `loadId` the failed load, `contentHash` the
  * staged set hash). The step is created once with `IfAbsent` (`RunLedger.create`) BEFORE the
  * Neptune step moves on and before any resubmission, and is never written again, so neither the
  * RESUME resubmit of the same pass nor a later pass can overwrite or drop it.
  *
  * @param schema
  *   `NeptuneFailureRecord.Schema`
  * @param kind
  *   the staged kind segment (`nodes` or `relationships`)
  * @param setHash
  *   the staged set hash of the load (for a late load, its attempt step's hash)
  * @param source
  *   the staged S3 folder the load read (the input path)
  * @param status
  *   Neptune's overall status text (for example `LOAD_FAILED`); for a record taken from a FAILED
  *   Neptune step written before `storage-loader/13`, the step's stored text
  * @param errors
  *   the port's short status list (`GraphLoadStatus.errors`), each text bounded
  * @param detail
  *   Neptune's bounded error detail (`GraphLoadErrorDetail`); `None` when the adapter gave none
  * @param observedBy
  *   where the loader saw the failure: `poll` (the set's load of record), `late-sweep` (a late load
  *   that is not a set's load of record) or `neptune-step` (a Neptune step already FAILED, about to
  *   be resubmitted)
  * @param recordedAt
  *   the settings clock when the record was built (ISO-8601)
  * @param ruleVersion
  *   `LoaderRuleVersion` of the pass that wrote it
  */
final case class NeptuneFailureRecord(
    schema: String,
    runId: String,
    kind: String,
    loadId: String,
    setHash: String,
    source: Option[String],
    status: String,
    errors: Vector[String],
    detail: Option[GraphLoadErrorDetail],
    observedBy: String,
    recordedAt: String,
    ruleVersion: String
)

object NeptuneFailureRecord {

  val Schema: String = "neptune-load-failure-v1"

  /** The structured log event, one per FAILED load the loader records (`NeptuneFailure.event`). */
  val Event: String = "neptune_load_failed"

  /** Status texts of the short `errors` list kept. */
  val MaxErrors: Int = 10

  /** Characters of the one-line summary carried in report and Neptune-step texts. */
  val MaxSummaryChars: Int = 1000

  given logRw: ScholarPickler.ReadWriter[GraphLoadErrorLog] = ScholarPickler.macroRW
  given feedRw: ScholarPickler.ReadWriter[GraphLoadFeed] = ScholarPickler.macroRW
  given detailRw: ScholarPickler.ReadWriter[GraphLoadErrorDetail] = ScholarPickler.macroRW
  given rw: ScholarPickler.ReadWriter[NeptuneFailureRecord] = ScholarPickler.macroRW
}

/** Building, summarising and logging Neptune failure records (P15-WO-48). */
object NeptuneFailure {

  import NeptuneFailureRecord.given

  /** `nextAction` of the event: the loader resubmits the folder once with RESUME next. */
  val ResubmitAction: String = "RESUBMIT_RESUME"

  /** `nextAction` of the event: nothing is resubmitted for this failure in this pass. */
  val NoAction: String = "NONE"

  /** The record of `s`, every text and list bounded. */
  def record(
      runId: String,
      kind: String,
      setHash: String,
      s: GraphLoadStatus,
      fallbackSource: Option[String],
      observedBy: String,
      recordedAt: String
  ): NeptuneFailureRecord = {
    val errors = Option(s.errors)
      .getOrElse(Vector.empty)
      .filter(_ != null)
      .take(NeptuneFailureRecord.MaxErrors)
      .map(e => GraphLoadErrorDetail.clip(e)._1)
    val detail = s.failure.map(GraphLoadErrorDetail.bounded)
    NeptuneFailureRecord(
      NeptuneFailureRecord.Schema,
      runId,
      kind,
      s.loadId,
      setHash,
      s.source.orElse(fallbackSource).map(u => GraphLoadErrorDetail.clip(u)._1),
      GraphLoadErrorDetail
        .clip(detail.map(_.status).orElse(errors.headOption).getOrElse("FAILED"))
        ._1,
      errors,
      detail,
      observedBy,
      recordedAt,
      LoaderRuleVersion
    )
  }

  /** The record of a Neptune step already FAILED before this pass (no fresh status): its stored
    * text is kept as the status, bounded.
    */
  def fromStep(
      runId: String,
      kind: String,
      e: LedgerEntry,
      source: Option[String],
      recordedAt: String
  ): NeptuneFailureRecord =
    NeptuneFailureRecord(
      NeptuneFailureRecord.Schema,
      runId,
      kind,
      e.loadId.getOrElse(""),
      e.contentHash,
      source.map(u => GraphLoadErrorDetail.clip(u)._1),
      GraphLoadErrorDetail.clip(e.detail)._1,
      Vector.empty,
      None,
      "neptune-step",
      recordedAt,
      LoaderRuleVersion
    )

  def json(r: NeptuneFailureRecord): String = ScholarPickler.write(r)

  /** One line, at most `MaxSummaryChars`: the status, the first failed feeds and error logs. */
  def summary(r: NeptuneFailureRecord): String = {
    val parts = r.detail match {
      case None    => if (r.errors.isEmpty) Vector(r.status) else r.errors
      case Some(d) =>
        val counts =
          s"${d.status} (records ${d.totalRecords}, parsing errors ${d.parsingErrors}, " +
            s"datatype mismatches ${d.datatypeMismatchErrors}, insert errors ${d.insertErrors})"
        val feeds = d.failedFeeds.map(f => s"feed ${f.status} ${f.fullUri}")
        val logs = d.errorLogs.map(l =>
          s"${l.errorCode} in ${l.fileName} record ${l.recordNum}: ${l.errorMessage}"
        )
        val more = if (d.truncated) Vector("more errors not kept") else Vector.empty
        (counts +: feeds) ++ logs ++ more
    }
    val text = parts.mkString("; ")
    if (text.length <= NeptuneFailureRecord.MaxSummaryChars) text
    else text.take(NeptuneFailureRecord.MaxSummaryChars - 3) + "..."
  }

  /** The `neptune_load_failed` log line (one JSON object): run, kind, load, status, the ledger
    * step, whether it was recorded (and the ledger error when not), what the loader does next, the
    * bounded detail, the summary and the provenance fields (input path = the staged source, output
    * = the ledger step, rule version, counters).
    */
  def event(
      r: NeptuneFailureRecord,
      ledgerStep: String,
      recorded: Either[String, Unit],
      nextAction: String
  ): String = {
    val record = ujson.read(json(r))
    val o = ujson.Obj(
      "event" -> NeptuneFailureRecord.Event,
      "schema" -> NeptuneFailureRecord.Schema,
      "ruleVersion" -> r.ruleVersion,
      "runId" -> r.runId,
      "kind" -> r.kind,
      "loadId" -> r.loadId,
      "setHash" -> r.setHash,
      "status" -> r.status,
      "inputPath" -> r.source.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
      "ledgerStep" -> ledgerStep,
      "recorded" -> recorded.isRight,
      "nextAction" -> nextAction,
      "observedBy" -> r.observedBy,
      "errorLogs" -> r.detail.fold(0)(_.errorLogs.size),
      "failedFeeds" -> r.detail.fold(0)(_.failedFeedsTotal),
      "truncated" -> r.detail.exists(_.truncated),
      "summary" -> summary(r),
      "detail" -> record("detail"),
      "errors" -> record("errors")
    )
    recorded.left.foreach(why => o("ledgerError") = GraphLoadErrorDetail.clip(why)._1)
    ujson.write(o)
  }
}

/** Where the loader writes its structured log lines (P15-WO-48). The default writes each line to
  * standard error, as the batch dispatcher's `batch_run` summary is written (`LogSink.stderr` in
  * services), so it reaches the loader task's CloudWatch stream with no wiring. A composition root
  * may pass its own sink (for example the dispatcher's gated log); tests pass a recording one.
  */
trait LoadEvents {
  def line(json: String): Unit
}

object LoadEvents {
  val stderr: LoadEvents = (json: String) => System.err.println(json)
  val none: LoadEvents = (_: String) => ()
}
