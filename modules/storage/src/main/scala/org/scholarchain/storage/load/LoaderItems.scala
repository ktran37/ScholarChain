package org.scholarchain.storage.load

import org.scholarchain.core.*
import org.scholarchain.storage.api.{AttributeValue, Item, ServiceLimits}
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** One JSON line of a JSON_LINES data file with its position. */
final case class JsonLine(file: DataFile, number: Long, text: String)

/** One item ready to write, with the line it came from. */
final case class LoaderItem(line: JsonLine, partition: String, runKey: String, item: Item) {
  def keyText: String = s"$partition|$runKey"
  def contentHash: String = item.string(Tables.ContentHash).getOrElse("")
}

/** A line that could not become an item, with the reason. */
final case class LineRejection(
    line: JsonLine,
    key: Option[String],
    reason: RejectReason,
    detail: String
)

/** JSON-lines files to DynamoDB items for the Spark loader tables (`Tables.loaderTables`).
  *
  * Every line is read with core `Contracts.read` for the table's record type (so every core rule
  * applies) and its key is derived from the record:
  *
  * {{{
  * researcher-metrics          researcherId  <run>#<windowStartYear>-<windowEndYear>
  * researcher-resolution       researcherId  <run>
  * researcher-uncertainty      researcherId  <run>#<window label>
  * component-membership        researcherId  <run>#<window label>
  * community-membership        researcherId  <run>#<window label>
  * bridges                     researcherId  <run>#<window label>
  * coreness                    researcherId  <run>#<window label>
  * path-evidence               pathId        <run>
  * edge-support                edgeId        <run>#<workId>
  * affiliation-edges           edgeId        <run>          (edgeId = the AFFILIATED_WITH :ID)
  * work-topic-links            edgeId        <run>          (StableIds.hasTopicEdgeId(workId,
  *                                                           topicId, provenance.sourceDataset,
  *                                                           LoadManifest.graphPolicyVersion))
  * }}}
  *
  * The item stores the exact line as `record`, its `contentHash` (`Hashing.textHash(line)`), the
  * entry's `schemaVersion` and the `runId`. A line whose own `provenance.schemaVersion` is not the
  * entry's is rejected (`RECORD_INVALID`), so `schemaVersion` always names the stored record's
  * version: with `researcher-resolution-v1`/`-v2` both readable, a v1 entry stores only v1 records
  * and a v2 entry only v2 records. Items above 400 KB or with a key above the key-length limits are
  * rejected, not truncated. Two lines with one key: identical lines are written once
  * (`duplicatesIdentical`); different lines reject the later one (`DUPLICATE_KEY_CONFLICT`).
  */
object LoaderItems {

  /** The lines of a UTF-8 data file (strict decoding; LF terminated; the final LF optional). */
  def lines(file: DataFile, at: String): Either[LoadRefusal, Vector[JsonLine]] =
    NeptuneCsv.decodeUtf8(file.bytes) match {
      case Left(v)     => Left(LoadRefusal(RefusalCode.FILE_NOT_UTF8, at, s"${file.key.uri}: $v"))
      case Right(text) =>
        val raw = text.split("\n", -1).toVector
        val body = if (raw.lastOption.contains("")) raw.dropRight(1) else raw
        Right(body.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t.stripSuffix("\r"))))
    }

  private def read[T](text: String)(using ScholarPickler.ReadWriter[T], Validator[T]) =
    Contracts.read[T](text).left.map(_.take(5).mkString("; "))

  /** Partition and run key of one line, or why the line is refused. */
  def keyOf(
      entryName: String,
      text: String,
      runId: String,
      graphPolicyVersion: String
  ): Either[String, (String, String)] =
    keyed(entryName, text, runId, graphPolicyVersion).map(k => (k.partition, k.runKey))

  /** The key of one line and the record's own `provenance.schemaVersion`. */
  private final case class Keyed(partition: String, runKey: String, recordVersion: String)

  private def keyed(
      entryName: String,
      text: String,
      runId: String,
      graphPolicyVersion: String
  ): Either[String, Keyed] = {
    def w(window: TimeWindow) = s"$runId#${window.label}"
    def k(p: Provenance, partition: String, runKey: String) =
      Keyed(partition, runKey, p.schemaVersion)
    entryName match {
      case "researcher-metrics" =>
        read[ResearcherMetrics](text).map(m =>
          k(m.provenance, m.researcherId, s"$runId#${m.windowStartYear}-${m.windowEndYear}")
        )
      case "researcher-resolution" =>
        read[ResearcherResolution](text).map(r => k(r.provenance, r.researcherId, runId))
      case "researcher-uncertainty" =>
        read[ResearcherUncertainty](text).map(r => k(r.provenance, r.researcherId, w(r.window)))
      case "component-membership" =>
        read[ComponentMembership](text).map(r => k(r.provenance, r.researcherId, w(r.window)))
      case "community-membership" =>
        read[CommunityMembership](text).map(r => k(r.provenance, r.researcherId, w(r.window)))
      case "bridges" =>
        read[BridgeRecord](text).map(r => k(r.provenance, r.researcherId, w(r.window)))
      case "coreness" =>
        read[CorenessRecord](text).map(r => k(r.provenance, r.researcherId, w(r.window)))
      case "path-evidence" => read[PathEvidence](text).map(p => k(p.provenance, p.pathId, runId))
      case "edge-support"  =>
        read[EdgeSupportRecord](text).map(e => k(e.provenance, e.edgeId, s"$runId#${e.workId}"))
      case "affiliation-edges" =>
        read[AffiliationEdge](text).map(e => k(e.provenance, e.edgeId, runId))
      case "work-topic-links" =>
        read[WorkTopicLink](text).flatMap(l =>
          StableIds
            .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, graphPolicyVersion)
            .left
            .map(_.toString)
            .map(id => k(l.provenance, id, runId))
        )
      case other => Left(s"no loader table for '$other'")
    }
  }

  /** Items of one entry, the rejected lines, and how many identical duplicates were folded. */
  final case class Built(
      items: Vector[LoaderItem],
      rejected: Vector[LineRejection],
      identical: Long
  )

  def build(
      table: TableSchema,
      entry: LoadEntry,
      lines: Vector[JsonLine],
      runId: String,
      graphPolicyVersion: String
  ): Built = {
    val seen = scala.collection.mutable.LinkedHashMap.empty[String, LoaderItem]
    val rejected = Vector.newBuilder[LineRejection]
    var identical = 0L
    lines.foreach { line =>
      keyed(entry.name, line.text, runId, graphPolicyVersion) match {
        case Left(why) => rejected += LineRejection(line, None, RejectReason.RECORD_INVALID, why)
        case Right(Keyed(pk, rk, version)) if version != entry.schemaVersion =>
          // A contract with more than one readable version (P11-REPAIR-11) would otherwise let a
          // line of one version be stored under an entry (and an item attribute) of another.
          rejected += LineRejection(
            line,
            Some(s"$pk|$rk"),
            RejectReason.RECORD_INVALID,
            s"the record is $version, the entry says ${entry.schemaVersion}: every line of an " +
              "entry carries the entry's schemaVersion"
          )
        case Right(Keyed(pk, rk, _)) =>
          val item = Item(
            Map(
              table.partitionKey.name -> AttributeValue.S(pk),
              Tables.RunKey -> AttributeValue.S(rk),
              Tables.Record -> AttributeValue.S(line.text),
              Tables.ContentHash -> AttributeValue.S(Hashing.textHash(line.text)),
              Tables.SchemaVersionAttr -> AttributeValue.S(entry.schemaVersion),
              Tables.RunIdAttr -> AttributeValue.S(runId)
            )
          )
          val li = LoaderItem(line, pk, rk, item)
          if (TableNames.bytes(pk) > ServiceLimits.DynamoPartitionKeyBytes)
            rejected += LineRejection(
              line,
              Some(li.keyText),
              RejectReason.KEY_INVALID,
              "partition key too long"
            )
          else if (TableNames.bytes(rk) > ServiceLimits.DynamoSortKeyBytes)
            rejected += LineRejection(
              line,
              Some(li.keyText),
              RejectReason.KEY_INVALID,
              "sort key too long"
            )
          else if (item.sizeBytes > ServiceLimits.DynamoItemBytes)
            rejected += LineRejection(
              line,
              Some(li.keyText),
              RejectReason.ITEM_TOO_LARGE,
              s"item is ${item.sizeBytes} bytes, more than ${ServiceLimits.DynamoItemBytes}"
            )
          else
            seen.get(li.keyText) match {
              case Some(prev) if prev.contentHash == li.contentHash => identical += 1
              case Some(prev)                                       =>
                rejected += LineRejection(
                  line,
                  Some(li.keyText),
                  RejectReason.DUPLICATE_KEY_CONFLICT,
                  s"same key as line ${prev.line.number} of ${prev.line.file.relativeName} " +
                    "with other content"
                )
              case None => seen.update(li.keyText, li)
            }
      }
    }
    Built(seen.values.toVector, rejected.result(), identical)
  }
}
