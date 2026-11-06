package org.scholarchain.hadoop

import org.scholarchain.core.{Violation}

/** Reason codes of the reject format. A code is part of the output contract (documented in
  * modules/hadoop/README.md); renaming one is a breaking change.
  */
object ReasonCode {
  val MissingKey = "MISSING_KEY"
  val MissingTitle = "MISSING_TITLE"
  val BlankAuthorName = "BLANK_AUTHOR_NAME"
  val XmlMalformed = "XML_MALFORMED"
  val DtdNotAllowed = "DTD_NOT_ALLOWED_IN_RECORD"
  val UnknownEntity = "UNKNOWN_ENTITY"
  val DblpNoteStub = "DBLPNOTE_STUB"
  val UnsupportedRecordType = "UNSUPPORTED_RECORD_TYPE"
  val RecordTooLarge = "RECORD_TOO_LARGE"
  val TruncatedRecord = "TRUNCATED_RECORD"
  val BadEncoding = "BAD_ENCODING"
  val SchemaFailure = "SCHEMA_FAILURE"
  val JsonMalformed = "JSON_MALFORMED"
  val MissingId = "MISSING_ID"
  val BadId = "BAD_ID"
  val OversizedTeam = "OVERSIZED_TEAM"
  val Other = "OTHER"
}

/** A rejected input record, written as one JSON line (field order fixed).
  *
  * @param stage
  *   the job stage that rejected it (for example `dblp-extract`, `source-normalize`)
  * @param source
  *   dataset id (`dblp`, `openalex`, ...)
  * @param recordKey
  *   source key if known, otherwise empty
  * @param inputPath
  *   file the record came from
  * @param offset
  *   byte offset (XML) or line/byte offset (text) of the record in the file, or -1 if unknown
  */
final case class RejectRecord(
    stage: String,
    source: String,
    recordKey: String,
    inputPath: String,
    offset: Long,
    reasonCode: String,
    detail: String,
    runId: String
) {

  /** The reject line, JSON with a fixed field order. `detail` is cut to `RejectRecord.MaxDetail`.
    */
  def toJson: String = {
    val obj = ujson.Obj(
      "rejectSchemaVersion" -> RejectRecord.SchemaVersion,
      "stage" -> stage,
      "source" -> source,
      "recordKey" -> recordKey,
      "inputPath" -> inputPath,
      "offset" -> ujson.Num(offset.toDouble), // a JSON number (ujson renders a Long as a string)
      "reasonCode" -> reasonCode,
      "detail" -> RejectRecord.bound(detail),
      "runId" -> runId
    )
    ujson.write(obj)
  }
}

object RejectRecord {
  val SchemaVersion = "reject-v1"
  val MaxDetail = 300

  def bound(s: String): String =
    if (s == null) "" else if (s.length <= MaxDetail) s else TextNorm.cut(s, MaxDetail) + "..."

  /** Renders core violations as a bounded, deterministic detail string. */
  def detailOf(violations: Vector[Violation]): String =
    bound(violations.map(_.toString).mkString("; "))
}

/** One output line of pure job logic: the logical stream, key and value (JSON or text). */
final case class Emission(stream: String, key: String, value: String)

/** The result of processing one input record or group: emissions, counter increments, rejects. */
final case class Outcome(
    emissions: Vector[Emission] = Vector.empty,
    counts: Counts = Counts.empty,
    rejects: Vector[RejectRecord] = Vector.empty
) {
  def ++(o: Outcome): Outcome =
    Outcome(emissions ++ o.emissions, counts ++ o.counts, rejects ++ o.rejects)
  def emit(stream: String, key: String, value: String): Outcome =
    copy(emissions = emissions :+ Emission(stream, key, value))
  def count(c: ScholarChainCounters, n: Long = 1L): Outcome = copy(counts = counts.add(c, n))
  def reject(r: RejectRecord): Outcome =
    copy(rejects = rejects :+ r, counts = counts + ScholarChainCounters.REJECTED)
}

object Outcome {
  val empty: Outcome = Outcome()
}

/** Identifier evidence kept next to the data, never trusted as an identifier. One JSON line. */
final case class EvidenceLine(
    kind: String,
    source: String,
    recordKey: String,
    raw: String,
    normalized: String,
    detail: String,
    inputPath: String,
    runId: String
) {
  def toJson: String =
    ujson.write(
      ujson.Obj(
        "evidenceSchemaVersion" -> EvidenceLine.SchemaVersion,
        "kind" -> kind,
        "source" -> source,
        "recordKey" -> recordKey,
        "raw" -> RejectRecord.bound(raw),
        "normalized" -> normalized,
        "detail" -> RejectRecord.bound(detail),
        "inputPath" -> inputPath,
        "runId" -> runId
      )
    )
}

object EvidenceLine {
  val SchemaVersion = "identifier-evidence-v1"
  val InvalidOrcid = "INVALID_ORCID"
  val DoiPercent = "DOI_PERCENT_RAW"
  val RorRaw = "ROR_RAW"
  val RorInvalid = "ROR_INVALID"
  val ExtraDoi = "EXTRA_DOI"
  val DoiInvalid = "DOI_INVALID"
}
