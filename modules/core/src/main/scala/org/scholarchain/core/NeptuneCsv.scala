package org.scholarchain.core

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

import scala.collection.mutable

import ViolationCode.*

/** A Neptune openCypher bulk-load property type. `wire` is the type name in a `name:Type` header
  * column. Only these five are used by the layouts (no DateTime, Float, Byte, Short, and no
  * arrays).
  */
enum NeptuneCsvType(val wire: String) {
  case STRING extends NeptuneCsvType("String")
  case INT extends NeptuneCsvType("Int")
  case LONG extends NeptuneCsvType("Long")
  case DOUBLE extends NeptuneCsvType("Double")
  case BOOL extends NeptuneCsvType("Bool")
}

/** Whether a layout describes a node file or a relationship file. */
enum NeptuneCsvKind {
  case NODE, RELATIONSHIP
}

/** One property column: header `name:Type`. A `required` column is never empty; an optional column
  * is empty exactly when the record's `Option` is `None`.
  */
final case class NeptuneCsvProperty(name: String, tpe: NeptuneCsvType, required: Boolean) {
  def header: String = s"$name:${tpe.wire}"
}

/** The column layout of one Neptune openCypher CSV file kind: one node label or one relationship
  * type.
  *
  * Header order: the system columns (`:ID`, `:LABEL` for a node; `:ID`, `:START_ID`, `:END_ID`,
  * `:TYPE` for a relationship), then `properties` in order.
  *
  * @param name
  *   the node label (`GraphNodeType` case name) or relationship type (`GraphEdgeType` case name);
  *   it is the `:LABEL` or `:TYPE` value of every row and the `LoadEntry.name` of a NEPTUNE CSV
  *   entry
  * @param recordSchemaVersion
  *   the current schema version of the core record each row is rendered from
  */
final case class NeptuneCsvLayout(
    kind: NeptuneCsvKind,
    name: String,
    recordSchemaVersion: String,
    properties: Vector[NeptuneCsvProperty]
) {

  def systemColumns: Vector[String] = kind match {
    case NeptuneCsvKind.NODE         => NeptuneCsv.NodeSystemColumns
    case NeptuneCsvKind.RELATIONSHIP => NeptuneCsv.RelationshipSystemColumns
  }

  /** Every header column, in file order. */
  def header: Vector[String] = systemColumns ++ properties.map(_.header)

  /** The column names used in violation paths, in file order: the system columns as written, then
    * the property names without their type.
    */
  def columnNames: Vector[String] = systemColumns ++ properties.map(_.name)

  /** The header record as written on the first line of every file (no line terminator). */
  def headerLine: String = header.mkString(",")
}

/** Neptune openCypher bulk-load CSV layout (`neptune-opencypher-csv-v1`) of the implemented graph
  * model: node labels Researcher, Work, Venue, Institution, Topic and relationship types AUTHORED,
  * PUBLISHED_IN, COAUTHORED_WITH, HAS_TOPIC (from `WorkTopicLink`) and AFFILIATED_WITH (from
  * `AffiliationEdge`; P7-WO-01b). Spark writes these files; storage loads them; both read the
  * layout from here. Format rules from
  * https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html
  * and the "CSV Format Specification" of
  * https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-gremlin.html
  * (captured in Phase 7 P7-WO-00 and its addendum).
  *
  * File format:
  *   - UTF-8 without a byte order mark. A text with an unpaired surrogate is refused (it cannot be
  *     encoded as UTF-8 without loss); bytes that are not well-formed UTF-8 are refused by the byte
  *     overload of `validateFile` (strict decoder, never a replacement character).
  *   - RFC 4180 quoting: a field is enclosed in double quotes exactly when it contains a comma, a
  *     double quote, CR, or LF, or starts or ends with edge whitespace (`needsQuotes`); a double
  *     quote inside it is doubled. The Neptune loader ignores spaces around unquoted values
  *     ("Surrounding spaces between delimiters are ignored"), so a value with leading or trailing
  *     edge whitespace is quoted, and `validateFile` refuses such a value unquoted. Edge whitespace
  *     is every character up to U+0020 (what `String.trim` removes, control characters included)
  *     and every `Character.isWhitespace` or `Character.isSpaceChar` character. Every other field,
  *     including every number and every ID, is written bare. Field separator `,`.
  *   - Records end with `LineTerminator` (LF; the Neptune CSV specification accepts `\n` and
  *     `\r\n`). The parser here accepts LF and CRLF between records, and a CR or LF inside a quoted
  *     field is data.
  *   - The first record of every file (every part file of a partitioned table) is the header,
  *     exactly `layout.headerLine`, unquoted. Header names contain only ASCII letters, digits, `_`
  *     and the system-column characters `:`, so none has a space, comma, CR or LF.
  *   - An absent optional value is an empty field. Required values are never empty or blank: the
  *     core validators already refuse blank strings, so an empty field always means "absent".
  *   - Numbers: `Int` and `Long` in decimal; `Double` as `java.lang.Double.toString` (for example
  *     `0.97`, `1.0E-4`), never NaN or infinite; `Bool` as `true` or `false`.
  *
  * Identifiers (decided):
  *   - Node `:ID` is the record's own stable ID, exactly as Spark writes it in Parquet
  *     (`CanonicalResearcher.researcherId`, `WorkRecord.workId`, `Venue.venueId`,
  *     `Institution.institutionId`, `Topic.topicId`).
  *   - Relationship `:ID`: COAUTHORED_WITH is the coauthor edge ID (`CoauthorEdge.edgeId`,
  *     `coedge-v1`); PUBLISHED_IN is `GraphEdge.edgeId` (`StableIds.publishedInEdgeId`, `ge-v1`);
  *     AUTHORED is `StableIds.authoredEdgeId(researcherId, workId, mentionId, graphPolicyVersion)`
  *     (`ge-v1`, one per mention, so two mentions of one researcher on one work stay two rows);
  *     HAS_TOPIC is `StableIds.hasTopicEdgeId(workId, topicId, source, graphPolicyVersion)`
  *     (`ge-v1`, one per `WorkTopicLink` key); AFFILIATED_WITH is `AffiliationEdge.edgeId`
  *     (`StableIds.affiliatedWithEdgeId`, `ge-v1`, one per asserting record and institution).
  *   - No ID spaces (`:ID(space)`) are used. The ID grammar of `IdFormat` already makes the node
  *     IDs of the five labels disjoint (researcher `orcid`, `openalex:A`, `s2author`, `scid-v1`;
  *     work namespaces exclude every other kind's namespace; venue `venue-v1`, `openalex:S`,
  *     `*-venue`; institution `institution-v1`, `ror`, `openalex:I`, `*-institution`; topic
  *     `topic-v1`, `openalex:T` and hierarchy levels, `*-topic`), so the Neptune rule that node IDs
  *     be unique across all node files of current and previous loads holds without them; and
  *     without an ID space the loaded node ID is the `:ID` value itself, so a runtime openCypher
  *     lookup by a Spark or DynamoDB ID needs no translation. Relationship IDs are disjoint by
  *     their hash tags and type names.
  *   - COAUTHORED_WITH is undirected in the model; the file stores it once, `:START_ID` =
  *     `researcherA` and `:END_ID` = `researcherB` in canonical pair order (`PairOrder`). Queries
  *     match it without a direction.
  *
  * File check (`validateFile`), the one place loaders call: the header; then every record's field
  * count, system-column formats, `:LABEL`/`:TYPE`, required, non-blank and typed values, the value
  * ranges and formats the core record validators enforce (`valueViolations`), and quoting of edge
  * whitespace; then the per-layout cross-field rules of `crossFieldViolations` (relationship `:ID`
  * recomputed from the row, pair order, window label, years, support pointer, mention binding,
  * `policyVersion` equal to the run's graph policy); then `:ID` unique within the file. Uniqueness
  * across the part files of one table and across loads is the loader's check.
  *
  * Collections of a record (external IDs, name variants, affiliation IDs, author lists) have no
  * column; they stay in the Parquet and JSON-lines tables. A record property that would be lost is
  * refused, not dropped (see `publishedInRow`).
  */
object NeptuneCsv {

  /** The layout version carried by a NEPTUNE CSV `LoadEntry.schemaVersion`. */
  val LayoutVersion: SchemaVersion = SchemaVersions.NeptuneOpenCypherCsv

  val LineTerminator: String = "\n"

  val NodeSystemColumns: Vector[String] = Vector(":ID", ":LABEL")
  val RelationshipSystemColumns: Vector[String] = Vector(":ID", ":START_ID", ":END_ID", ":TYPE")

  private val PropertyNameRe = "^[A-Za-z][A-Za-z0-9_]{0,127}$".r

  /** True for a property name usable in a header: an ASCII letter, then letters, digits or `_`. */
  def isPropertyName(name: String): Boolean = name != null && PropertyNameRe.matches(name)

  private def req(name: String, tpe: NeptuneCsvType) = NeptuneCsvProperty(name, tpe, true)
  private def opt(name: String, tpe: NeptuneCsvType) = NeptuneCsvProperty(name, tpe, false)

  import NeptuneCsvType.*

  val ResearcherNodes: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.NODE,
    GraphNodeType.Researcher.toString,
    SchemaVersions.CanonicalResearcher.current,
    Vector(
      req("displayName", STRING),
      req("normalizedName", STRING),
      req("identityConfidence", DOUBLE),
      req("resolutionPolicyVersion", STRING),
      req("runId", STRING)
    )
  )

  val WorkNodes: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.NODE,
    GraphNodeType.Work.toString,
    SchemaVersions.Work.current,
    Vector(
      req("title", STRING),
      req("normalizedTitle", STRING),
      opt("year", INT),
      req("source", STRING),
      req("sourceRecordId", STRING),
      opt("venueId", STRING),
      opt("doi", STRING),
      opt("arxivId", STRING),
      opt("abstractTextRef", STRING),
      req("authorCount", INT),
      req("runId", STRING)
    )
  )

  val VenueNodes: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.NODE,
    GraphNodeType.Venue.toString,
    SchemaVersions.Venue.current,
    Vector(req("name", STRING), req("normalizedName", STRING), req("runId", STRING))
  )

  val InstitutionNodes: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.NODE,
    GraphNodeType.Institution.toString,
    SchemaVersions.Institution.current,
    Vector(
      req("name", STRING),
      req("normalizedName", STRING),
      opt("countryCode", STRING),
      req("runId", STRING)
    )
  )

  val TopicNodes: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.NODE,
    GraphNodeType.Topic.toString,
    SchemaVersions.Topic.current,
    Vector(
      req("label", STRING),
      req("normalizedLabel", STRING),
      opt("parentTopicId", STRING),
      req("runId", STRING)
    )
  )

  /** `policyVersion` is the run's graph policy (`LoadManifest.graphPolicyVersion`). */
  val AuthoredEdges: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.RELATIONSHIP,
    GraphEdgeType.AUTHORED.toString,
    SchemaVersions.AuthorshipRecord.current,
    Vector(
      req("mentionId", STRING),
      req("authorOrdinal", INT),
      req("teamSize", INT),
      opt("year", INT),
      req("resolutionConfidence", DOUBLE),
      req("policyVersion", STRING),
      req("runId", STRING)
    )
  )

  /** `sourceEvidence` is the sorted, distinct source-evidence keys joined with `,`. */
  val PublishedInEdges: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.RELATIONSHIP,
    GraphEdgeType.PUBLISHED_IN.toString,
    SchemaVersions.GraphEdge.current,
    Vector(req("policyVersion", STRING), req("sourceEvidence", STRING), req("runId", STRING))
  )

  /** `representativeWorkIds` is the bounded, sorted prefix of the supporting works joined with `,`
    * (work IDs contain no comma). `representativeWorkIdsRef` is `EdgeSupportRecord.pointer(edgeId)`
    * (`edge-support/<edgeId>`), the key of the full support set behind that prefix. The name is the
    * one the core graph contract already uses for this pointer: the `COAUTHORED_WITH` `GraphEdge`
    * property accepted by `Validator` (documented in `GraphModel`) and the property named in
    * `EdgeSupportRecord.pointer`, so a coauthor edge has one pointer name in every core contract.
    */
  val CoauthoredWithEdges: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.RELATIONSHIP,
    GraphEdgeType.COAUTHORED_WITH.toString,
    SchemaVersions.CoauthorEdge.current,
    Vector(
      req("jointPublicationCount", LONG),
      req("firstCollaborationYear", INT),
      req("lastCollaborationYear", INT),
      req("windowStartYear", INT),
      req("windowEndYear", INT),
      req("windowLabel", STRING),
      req("policyVersion", STRING),
      req("representativeWorkIds", STRING),
      req("representativeWorkIdsRef", STRING),
      req("runId", STRING)
    )
  )

  /** HAS_TOPIC (Work -> Topic), one row per `WorkTopicLink`. `score` and `rank` are the link's own
    * (absent when the source gives none); `source` is the link's source dataset
    * (`provenance.sourceDataset`, wire id such as `openalex`), part of the link key and of `:ID`,
    * and never `derived` (a topic link is asserted by a source dataset; links re-keyed by Spark
    * keep their original source, so a `derived` value would make unrelated links share one `:ID`;
    * review P7-WO-01b round 3 finding 2); `policyVersion` is the run's graph policy
    * (`LoadManifest.graphPolicyVersion`).
    */
  val HasTopicEdges: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.RELATIONSHIP,
    GraphEdgeType.HAS_TOPIC.toString,
    SchemaVersions.WorkTopicLink.current,
    Vector(
      opt("score", DOUBLE),
      opt("rank", INT),
      req("source", STRING),
      req("policyVersion", STRING),
      req("runId", STRING)
    )
  )

  /** AFFILIATED_WITH (Researcher -> Institution), one row per `AffiliationEdge`. `basis`, `source`,
    * `sourceAuthorId`, `inAffiliationHistory`, `lastKnown` are the record's fields (`source` as its
    * wire id). `sourceEvidence` is `AffiliationEdge.sourceEvidenceKey`, the one key hashed into
    * `:ID`.
    *
    * Join basis (review P7-WO-02 round 4 finding 2): `researcherJoin` is the record's
    * `ResearcherJoin` case name (required on an AUTHOR_ENRICHMENT row, empty on a RESEARCHER_RECORD
    * row; repair 02 step C); `joinMentionId` and `joinLinkId` are the record's IDs;
    * `joinDecisionIds` is its decision-ID list joined with `,` (decision IDs hold no comma; absent
    * when empty). The rules are `AffiliationEdge.joinViolations`.
    *
    * Years: `years` is the record's list of OBSERVED years joined with `,` (absent when empty). It
    * is not an interval: the source lists the years in which it saw the affiliation, and a gap
    * between two entries is not a claim for the years between. `firstYear` and `lastYear` are only
    * the first and last listed years (absent when the list is empty); a filter on them selects
    * edges whose observations start or end in a range, not edges "valid" across it. One researcher
    * and one institution may have several AFFILIATED_WITH edges by design, one per asserting record
    * (`sourceEvidence`), so a query that counts researchers or institutions must count DISTINCT
    * endpoints (for example `count(DISTINCT r)`), not relationships.
    */
  val AffiliatedWithEdges: NeptuneCsvLayout = NeptuneCsvLayout(
    NeptuneCsvKind.RELATIONSHIP,
    GraphEdgeType.AFFILIATED_WITH.toString,
    SchemaVersions.AffiliationEdge.current,
    Vector(
      req("basis", STRING),
      opt("source", STRING),
      opt("sourceAuthorId", STRING),
      opt("researcherJoin", STRING),
      opt("joinMentionId", STRING),
      opt("joinLinkId", STRING),
      opt("joinDecisionIds", STRING),
      req("inAffiliationHistory", BOOL),
      req("lastKnown", BOOL),
      opt("firstYear", INT),
      opt("lastYear", INT),
      opt("years", STRING),
      req("sourceEvidence", STRING),
      req("policyVersion", STRING),
      req("runId", STRING)
    )
  )

  /** Every layout of `neptune-opencypher-csv-v1`, nodes first. */
  val layouts: Vector[NeptuneCsvLayout] =
    Vector(
      ResearcherNodes,
      WorkNodes,
      VenueNodes,
      InstitutionNodes,
      TopicNodes,
      AuthoredEdges,
      PublishedInEdges,
      CoauthoredWithEdges,
      HasTopicEdges,
      AffiliatedWithEdges
    )

  /** The layout of a node label or relationship type (a NEPTUNE `LoadEntry.name`). */
  def layoutFor(name: String): Option[NeptuneCsvLayout] = layouts.find(_.name == name)

  // ---- rendering -------------------------------------------------------------------------------

  private def one(code: ViolationCode, path: String, message: String): Vector[Violation] =
    Vector(Violation(code, path, message))

  private def edgeSpace(c: Char): Boolean =
    c <= ' ' || Character.isWhitespace(c) || Character.isSpaceChar(c)

  /** True when `value` starts or ends with edge whitespace: any character up to U+0020 (space and
    * every C0 control character, what `String.trim` removes), and every other
    * `Character.isWhitespace` or `Character.isSpaceChar` character (no-break space and the other
    * Unicode spaces).
    */
  def hasEdgeWhitespace(value: String): Boolean =
    value != null && value.nonEmpty && (edgeSpace(value.head) || edgeSpace(value.last))

  /** True when a field must be quoted: it holds `,`, `"`, CR or LF, or starts or ends with
    * whitespace (the Neptune loader ignores spaces around an unquoted value).
    */
  def needsQuotes(value: String): Boolean =
    value.exists(c => c == ',' || c == '"' || c == '\r' || c == '\n') || hasEdgeWhitespace(value)

  /** One field with RFC 4180 quoting: quoted exactly when `needsQuotes`, inner quotes doubled. */
  def field(value: String): String =
    if (needsQuotes(value)) "\"" + value.replace("\"", "\"\"") + "\""
    else value

  /** The record and core-validator violations, as `Contracts.write` checks them. */
  private def checked[T](value: T)(using validator: Validator[T]): Vector[Violation] =
    NullScan.violations(value) match {
      case nulls if nulls.nonEmpty => nulls
      case _                       => validator.validate(value)
    }

  /** Joins the system and property cells into one record after checking them against the layout and
    * its cross-field rules, so every rendered row passes `validateFile` (for AUTHORED and
    * HAS_TOPIC, with the same graph policy).
    */
  private def render(
      layout: NeptuneCsvLayout,
      system: Vector[String],
      props: Vector[Option[String]],
      graphPolicyVersion: Option[String] = None
  ): Either[Vector[Violation], String] = {
    val cells = system.map(Some(_)) ++ props
    val violations = rowViolations(layout, cells, "row") match {
      case vs if vs.nonEmpty => vs
      case _                 =>
        crossFieldViolations(layout, cells.map(_.getOrElse("")), "row", graphPolicyVersion)
    }
    if (violations.nonEmpty) Left(violations)
    else Right(cells.map(_.fold("")(field)).mkString(","))
  }

  private def whenValid[T](value: T, extra: => Vector[Violation])(
      row: => Either[Vector[Violation], String]
  )(using Validator[T]): Either[Vector[Violation], String] =
    checked(value) match {
      case vs if vs.nonEmpty => Left(vs)
      case _                 =>
        extra match {
          case vs if vs.nonEmpty => Left(vs)
          case _                 => row
        }
    }

  private def int(i: Int): Option[String] = Some(i.toString)
  private def long(l: Long): Option[String] = Some(l.toString)
  private def double(d: Double): Option[String] = Some(java.lang.Double.toString(d))

  def researcherRow(r: CanonicalResearcher): Either[Vector[Violation], String] =
    whenValid(r, Vector.empty)(
      render(
        ResearcherNodes,
        Vector(r.researcherId, ResearcherNodes.name),
        Vector(
          Some(r.displayName),
          Some(r.normalizedName),
          double(r.identityConfidence),
          Some(r.resolutionPolicyVersion),
          Some(r.provenance.runId)
        )
      )
    )

  def workRow(w: WorkRecord): Either[Vector[Violation], String] =
    whenValid(w, Vector.empty)(
      render(
        WorkNodes,
        Vector(w.workId, WorkNodes.name),
        Vector(
          Some(w.title),
          Some(w.normalizedTitle),
          w.year.map(_.toString),
          Some(w.source.id),
          Some(w.sourceRecordId),
          w.venueId,
          w.doi,
          w.arxivId,
          w.abstractTextRef,
          int(w.authors.size),
          Some(w.provenance.runId)
        )
      )
    )

  def venueRow(v: Venue): Either[Vector[Violation], String] =
    whenValid(v, Vector.empty)(
      render(
        VenueNodes,
        Vector(v.venueId, VenueNodes.name),
        Vector(Some(v.name), Some(v.normalizedName), Some(v.provenance.runId))
      )
    )

  def institutionRow(i: Institution): Either[Vector[Violation], String] =
    whenValid(i, Vector.empty)(
      render(
        InstitutionNodes,
        Vector(i.institutionId, InstitutionNodes.name),
        Vector(Some(i.name), Some(i.normalizedName), i.countryCode, Some(i.provenance.runId))
      )
    )

  def topicRow(t: Topic): Either[Vector[Violation], String] =
    whenValid(t, Vector.empty)(
      render(
        TopicNodes,
        Vector(t.topicId, TopicNodes.name),
        Vector(Some(t.label), Some(t.normalizedLabel), t.parentTopicId, Some(t.provenance.runId))
      )
    )

  /** The AUTHORED `:ID` of one authorship under `graphPolicyVersion`. A violation keeps the path of
    * the argument it is about: `researcherId`, `workId` or `mentionId` (the record's field names),
    * or `graphPolicyVersion` for the policy.
    */
  private[core] def authoredEdgeIdOf(
      a: AuthorshipRecord,
      graphPolicyVersion: String
  ): Either[Violation, String] =
    StableIds
      .authoredEdgeId(a.researcherId, a.workId, a.mentionId, graphPolicyVersion)
      .left
      .map(v => if (v.path == "policyVersion") v.copy(path = "graphPolicyVersion") else v)

  /** The AUTHORED row of one authorship. `graphPolicyVersion` is the run's graph policy
    * (`LoadManifest.graphPolicyVersion`), the same one PUBLISHED_IN and COAUTHORED_WITH IDs use.
    */
  def authoredRow(
      a: AuthorshipRecord,
      graphPolicyVersion: String
  ): Either[Vector[Violation], String] =
    whenValid(a, Vector.empty) {
      authoredEdgeIdOf(a, graphPolicyVersion) match {
        case Left(v)   => Left(Vector(v))
        case Right(id) =>
          render(
            AuthoredEdges,
            Vector(id, a.researcherId, a.workId, AuthoredEdges.name),
            Vector(
              Some(a.mentionId),
              int(a.authorOrdinal),
              int(a.teamSize),
              a.year.map(_.toString),
              double(a.resolutionConfidence),
              Some(graphPolicyVersion),
              Some(a.provenance.runId)
            ),
            Some(graphPolicyVersion)
          )
      }
    }

  /** The PUBLISHED_IN row of one work-to-venue `GraphEdge`. Refused unless the edge is a
    * PUBLISHED_IN edge from a work ID to a venue ID with no properties (the layout has no column
    * for them, and a property is never dropped silently) and no source-evidence key holds a comma.
    */
  def publishedInRow(e: GraphEdge): Either[Vector[Violation], String] = {
    def extra: Vector[Violation] =
      (if (e.edgeType != GraphEdgeType.PUBLISHED_IN)
         one(INVALID_VALUE, "edgeType", "must be PUBLISHED_IN for the PUBLISHED_IN layout")
       else Vector.empty) ++
        Check.id("fromId", e.fromId, IdFormat.isWorkId, "work ID") ++
        Check.id("toId", e.toId, IdFormat.isVenueId, "venue ID") ++
        (if (e.properties.nonEmpty)
           one(INVALID_VALUE, "properties", "has no CSV column in the PUBLISHED_IN layout")
         else Vector.empty) ++
        e.sourceEvidence.zipWithIndex.toVector.flatMap { (k, i) =>
          if (k.contains(',')) one(INVALID_VALUE, s"sourceEvidence[$i]", "must not hold a comma")
          else Vector.empty
        }
    whenValid(e, extra)(
      render(
        PublishedInEdges,
        Vector(e.edgeId, e.fromId, e.toId, PublishedInEdges.name),
        Vector(
          Some(e.policyVersion),
          Some(e.sourceEvidence.distinct.sorted.mkString(",")),
          Some(e.provenance.runId)
        )
      )
    )
  }

  def coauthoredWithRow(e: CoauthorEdge): Either[Vector[Violation], String] =
    whenValid(e, Vector.empty)(
      render(
        CoauthoredWithEdges,
        Vector(e.edgeId, e.researcherA, e.researcherB, CoauthoredWithEdges.name),
        Vector(
          long(e.jointPublicationCount),
          int(e.firstCollaborationYear),
          int(e.lastCollaborationYear),
          int(e.window.startYear),
          int(e.window.endYear),
          Some(e.window.label),
          Some(e.policyVersion),
          Some(e.representativeWorkIds.mkString(",")),
          Some(EdgeSupportRecord.pointer(e.edgeId)),
          Some(e.provenance.runId)
        )
      )
    )

  /** The HAS_TOPIC `:ID` of one link under `graphPolicyVersion`. A violation keeps the path of the
    * field it is about (`workId`, `topicId`, `source`), or `graphPolicyVersion` for the policy.
    */
  private[core] def hasTopicEdgeIdOf(
      l: WorkTopicLink,
      graphPolicyVersion: String
  ): Either[Violation, String] =
    StableIds
      .hasTopicEdgeId(l.workId, l.topicId, l.provenance.sourceDataset, graphPolicyVersion)
      .left
      .map(v => if (v.path == "policyVersion") v.copy(path = "graphPolicyVersion") else v)

  private val HasTopicDerived =
    "must be the source dataset that asserts the topic link, not derived (a HAS_TOPIC row keeps " +
      "the link's original source)"

  /** The HAS_TOPIC row of one `WorkTopicLink`. `graphPolicyVersion` is the run's graph policy
    * (`LoadManifest.graphPolicyVersion`), as for `authoredRow`. `source` is the link's
    * `provenance.sourceDataset`; a `derived` link is refused (`INVALID_VALUE` at
    * `provenance.sourceDataset`).
    */
  def hasTopicRow(
      l: WorkTopicLink,
      graphPolicyVersion: String
  ): Either[Vector[Violation], String] =
    whenValid(
      l,
      if (l.provenance.sourceDataset == SourceType.DERIVED)
        one(INVALID_VALUE, "provenance.sourceDataset", HasTopicDerived)
      else Vector.empty
    ) {
      hasTopicEdgeIdOf(l, graphPolicyVersion) match {
        case Left(v)   => Left(Vector(v))
        case Right(id) =>
          render(
            HasTopicEdges,
            Vector(id, l.workId, l.topicId, HasTopicEdges.name),
            Vector(
              l.score.map(java.lang.Double.toString),
              l.rank.map(_.toString),
              Some(l.provenance.sourceDataset.id),
              Some(graphPolicyVersion),
              Some(l.provenance.runId)
            ),
            Some(graphPolicyVersion)
          )
      }
    }

  /** The AFFILIATED_WITH row of one `AffiliationEdge` (its own `policyVersion`; `validateFile`
    * checks it against the run's graph policy).
    */
  def affiliatedWithRow(e: AffiliationEdge): Either[Vector[Violation], String] =
    whenValid(e, Vector.empty)(
      render(
        AffiliatedWithEdges,
        Vector(e.edgeId, e.researcherId, e.institutionId, AffiliatedWithEdges.name),
        Vector(
          Some(e.basis.toString),
          e.source.map(_.id),
          e.sourceAuthorId,
          e.researcherJoin,
          e.joinMentionId,
          e.joinLinkId,
          if (e.joinDecisionIds.isEmpty) None else Some(e.joinDecisionIds.mkString(",")),
          Some(e.inAffiliationHistory.toString),
          Some(e.lastKnown.toString),
          e.firstYear.map(_.toString),
          e.lastYear.map(_.toString),
          if (e.years.isEmpty) None else Some(e.years.mkString(",")),
          e.sourceEvidence,
          Some(e.policyVersion),
          Some(e.provenance.runId)
        )
      )
    )

  // ---- checking files ----------------------------------------------------------------------------

  private val IntRe = "^-?[0-9]{1,10}$".r
  private val LongRe = "^-?[0-9]{1,19}$".r
  private val DoubleRe = "^-?[0-9]+(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?$".r

  private def typed(tpe: NeptuneCsvType, s: String): Boolean = tpe match {
    case STRING => true
    case INT    => IntRe.matches(s) && s.toIntOption.isDefined
    case LONG   => LongRe.matches(s) && s.toLongOption.isDefined
    case DOUBLE => DoubleRe.matches(s) && s.toDoubleOption.exists(d => !d.isNaN && !d.isInfinite)
    case BOOL   => s == "true" || s == "false"
  }

  private def idOk(layout: NeptuneCsvLayout, column: String, value: String): Boolean =
    (layout.name, column) match {
      case (n, ":ID") if layout.kind == NeptuneCsvKind.NODE =>
        GraphNodeType.values.find(_.toString == n).exists(IdFormat.isNodeId(_, value))
      case ("COAUTHORED_WITH", ":ID") => IdFormat.isCoauthorEdgeId(value)
      case (_, ":ID")                 => IdFormat.isGraphEdgeId(value)
      case ("AUTHORED" | "AFFILIATED_WITH", ":START_ID") | ("COAUTHORED_WITH", _) =>
        IdFormat.isResearcherId(value)
      case ("AUTHORED", ":END_ID") | ("PUBLISHED_IN" | "HAS_TOPIC", ":START_ID") =>
        IdFormat.isWorkId(value)
      case ("PUBLISHED_IN", ":END_ID")    => IdFormat.isVenueId(value)
      case ("HAS_TOPIC", ":END_ID")       => IdFormat.isTopicId(value)
      case ("AFFILIATED_WITH", ":END_ID") => IdFormat.isInstitutionId(value)
      case _                              => false
    }

  private def sourceOf(id: String): Option[SourceType] = SourceType.values.find(_.id == id)

  private def basisOf(name: String): Option[AffiliationBasis] =
    AffiliationBasis.values.find(_.toString == name)

  private def joinOf(name: String): Option[ResearcherJoin] = ResearcherJoin.fromWire(name)

  /** The value ranges and formats of one typed, non-blank property value that the core record
    * validators enforce on the field it is rendered from (code review P7-WO-01 round 2, finding 1),
    * so a file the record contract would refuse is refused here too:
    *
    *   - every `runId`: a run ID (`IdFormat.isRunId`), as `Check.provenance`;
    *   - Researcher `identityConfidence`, AUTHORED `resolutionConfidence`, HAS_TOPIC `score`:
    *     within [0, 1] (`Check.confidence`);
    *   - Work and AUTHORED `year`, AFFILIATED_WITH `firstYear` and `lastYear`: 1000..9999
    *     (`TimeWindow.yearRange`);
    *   - Work `authorCount` and HAS_TOPIC `rank`: not negative (`authors.size`, and the
    *     `WorkTopicLink` rule; `WorkRecord` allows a work with no authors, so 0 is valid);
    *   - Work `source`, HAS_TOPIC `source`, AFFILIATED_WITH `source`: a `SourceType` wire id, and
    *     for HAS_TOPIC not `derived` (review P7-WO-01b round 3 finding 2; AFFILIATED_WITH refuses
    *     `derived` through the basis rules); AFFILIATED_WITH `basis`: an `AffiliationBasis` case
    *     name, `researcherJoin`: a `ResearcherJoin` case name;
    *   - Work `venueId` a venue ID, `doi` canonical (`Doi.isCanonical`), `arxivId` an arXiv ID;
    *     Institution `countryCode` two upper-case letters; Topic `parentTopicId` a topic ID.
    *
    * The cross-field rules (`crossFieldViolations`) cover the other numeric fields of the
    * relationship layouts.
    */
  private def valueViolations(
      layout: NeptuneCsvLayout,
      column: String,
      value: String,
      path: String
  ): Vector[Violation] =
    (layout.name, column) match {
      case (_, "runId") => Check.id(path, value, IdFormat.isRunId, "run ID")
      case ("Researcher", "identityConfidence") | ("AUTHORED", "resolutionConfidence") |
          ("HAS_TOPIC", "score") =>
        Check.confidence(path, value.toDouble)
      case ("Work" | "AUTHORED", "year") | ("AFFILIATED_WITH", "firstYear" | "lastYear") =>
        TimeWindow.yearRange(path, value.toLong)
      case ("Work", "authorCount") | ("HAS_TOPIC", "rank") => Check.atLeast(path, value.toLong, 0L)
      case ("HAS_TOPIC", "source") if value == SourceType.DERIVED.id =>
        one(INVALID_VALUE, path, HasTopicDerived)
      case ("Work" | "HAS_TOPIC" | "AFFILIATED_WITH", "source") =>
        if (sourceOf(value).isDefined) Vector.empty
        else one(INVALID_VALUE, path, s"'$value' is not a source dataset id")
      case ("AFFILIATED_WITH", "basis") =>
        if (basisOf(value).isDefined) Vector.empty
        else one(INVALID_VALUE, path, s"must be one of ${AffiliationBasis.values.mkString(", ")}")
      case ("AFFILIATED_WITH", "researcherJoin") =>
        if (joinOf(value).isDefined) Vector.empty
        else one(INVALID_VALUE, path, s"must be one of ${ResearcherJoin.values.mkString(", ")}")
      case ("Work", "venueId") => Check.id(path, value, IdFormat.isVenueId, "venue ID")
      case ("Work", "doi")     =>
        if (Doi.isCanonical(value)) Vector.empty
        else one(INVALID_VALUE, path, "must be a canonical DOI: bare, decoded, lower-case")
      case ("Work", "arxivId") =>
        if (Validator.ArxivRe.matches(value)) Vector.empty
        else one(INVALID_VALUE, path, "is not an arXiv ID")
      case ("Institution", "countryCode") =>
        if (Validator.CountryRe.matches(value)) Vector.empty
        else one(INVALID_VALUE, path, "must be two upper-case letters (ISO 3166-1 alpha-2)")
      case ("Topic", "parentTopicId") => Check.id(path, value, IdFormat.isTopicId, "topic ID")
      case _                          => Vector.empty
    }

  /** The single-field violations of one record (`None` = empty field) against the layout: field
    * count, system columns, and required, non-blank, well-formed and typed property values within
    * the ranges of `valueViolations`.
    */
  private def rowViolations(
      layout: NeptuneCsvLayout,
      cells: Vector[Option[String]],
      at: String
  ): Vector[Violation] =
    if (cells.size != layout.header.size)
      one(
        INCONSISTENT_RECORD,
        at,
        s"has ${cells.size} fields; the ${layout.name} header has ${layout.header.size}"
      )
    else {
      val system = layout.systemColumns.zip(cells).flatMap { (column, cell) =>
        val path = s"$at.$column"
        cell.filter(_.trim.nonEmpty) match {
          case None => one(MALFORMED_ID, path, "must not be blank")
          case Some(v) if column == ":LABEL" || column == ":TYPE" =>
            if (v == layout.name) Vector.empty
            else one(INVALID_VALUE, path, s"must be ${layout.name}")
          case Some(v) =>
            if (idOk(layout, column, v)) Vector.empty
            else one(MALFORMED_ID, path, s"is not a valid ${layout.name} $column value")
        }
      }
      val props =
        layout.properties.zip(cells.drop(layout.systemColumns.size)).flatMap { (p, cell) =>
          val path = s"$at.${p.name}"
          cell.filter(_.nonEmpty) match {
            case None if p.required        => one(MISSING_FIELD, path, "is required")
            case None                      => Vector.empty
            case Some(v) if v.trim.isEmpty =>
              if (p.required) one(MISSING_FIELD, path, "is required; a blank value is no value")
              else one(INVALID_VALUE, path, "must be empty (absent) or not blank")
            case Some(v) if !Percent.isWellFormed(v) =>
              one(INVALID_VALUE, path, "must not contain an unpaired surrogate (not UTF-8)")
            case Some(v) if !typed(p.tpe, v) =>
              one(INVALID_VALUE, path, s"is not a ${p.tpe.wire} value")
            case Some(v) => valueViolations(layout, p.name, v, path)
          }
        }
      system ++ props
    }

  /** The cross-field rules of one record whose single fields are valid (`rowViolations` empty).
    * `cells` are the field values in header order. `graphPolicyVersion`, when given, is the run's
    * graph policy, which every relationship row's `policyVersion` must equal.
    *
    *   - COAUTHORED_WITH: `:START_ID` < `:END_ID` in `PairOrder` (so no self-loop); the window
    *     years form a valid `TimeWindow` and `windowLabel` is its label; first collaboration year
    *     <= last, both inside the window; `jointPublicationCount` >= 1; `representativeWorkIds`
    *     non-empty, valid work IDs, strictly ascending, at most `jointPublicationCount`; `:ID`
    *     equals `StableIds.coauthorEdgeId(:START_ID, :END_ID, window, policyVersion)`;
    *     `representativeWorkIdsRef` equals `EdgeSupportRecord.pointer(:ID)`.
    *   - AUTHORED: `mentionId` is the mention ID of (`:END_ID`, `authorOrdinal`); 0 <=
    *     `authorOrdinal` < `teamSize`; `:ID` equals `StableIds.authoredEdgeId(:START_ID, :END_ID,
    *     mentionId, policyVersion)`.
    *   - PUBLISHED_IN: `sourceEvidence` keys non-blank and strictly ascending (as rendered); `:ID`
    *     equals `StableIds.graphEdgeId(PUBLISHED_IN, :START_ID, :END_ID, policyVersion, keys)`.
    *   - HAS_TOPIC: `:ID` equals `StableIds.hasTopicEdgeId(:START_ID, :END_ID, source,
    *     policyVersion)`.
    *   - AFFILIATED_WITH: every `years` entry an Int in 1000..9999, strictly ascending; the basis
    *     rules of `AffiliationEdge.basisViolations` (source, sourceAuthorId, flags, years); the
    *     join-basis rules of `AffiliationEdge.joinViolations` with `:START_ID` as the researcher
    *     (`researcherJoin`, `joinMentionId`, `joinLinkId`, and `joinDecisionIds` split on `,`);
    *     `firstYear` and `lastYear` the first and last `years` entries, empty when it is empty;
    *     `sourceEvidence` equals `AffiliationEdge.sourceEvidenceKey(basis, :START_ID, source,
    *     sourceAuthorId)`; `:ID` equals `StableIds.affiliatedWithEdgeId(:START_ID, :END_ID,
    *     sourceEvidence, policyVersion)`.
    *   - Every relationship layout: `policyVersion` equals the run's graph policy when given.
    */
  private def crossFieldViolations(
      layout: NeptuneCsvLayout,
      cells: Vector[String],
      at: String,
      graphPolicyVersion: Option[String]
  ): Vector[Violation] = {
    val col: Map[String, String] = layout.columnNames.zip(cells).toMap
    def path(column: String) = s"$at.$column"
    def policy: Vector[Violation] = graphPolicyVersion match {
      case Some(p) if col("policyVersion") != p =>
        one(
          INCONSISTENT_RECORD,
          path("policyVersion"),
          s"must equal the run's graph policy version '$p'"
        )
      case _ => Vector.empty
    }
    if (layout == CoauthoredWithEdges) coauthoredWithRules(col, path) ++ policy
    else if (layout == AuthoredEdges) authoredRules(col, path) ++ policy
    else if (layout == PublishedInEdges) publishedInRules(col, path) ++ policy
    else if (layout == HasTopicEdges) hasTopicRules(col, path) ++ policy
    else if (layout == AffiliatedWithEdges) affiliatedWithRules(col, path) ++ policy
    else Vector.empty
  }

  private def hasTopicRules(col: Map[String, String], path: String => String): Vector[Violation] =
    sourceOf(col("source")) match {
      case None         => Vector.empty // refused by valueViolations before the cross-field rules
      case Some(source) =>
        if (
          StableIds.hasTopicEdgeId(
            col(":START_ID"),
            col(":END_ID"),
            source,
            col("policyVersion")
          ) ==
            Right(col(":ID"))
        ) Vector.empty
        else
          one(
            MALFORMED_ID,
            path(":ID"),
            "does not equal StableIds.hasTopicEdgeId of :START_ID, :END_ID, source, and policyVersion"
          )
    }

  private def affiliatedWithRules(
      col: Map[String, String],
      path: String => String
  ): Vector[Violation] = {
    def present(column: String): Option[String] = Some(col(column)).filter(_.nonEmpty)
    val source = present("source").flatMap(sourceOf)
    val author = present("sourceAuthorId")
    val yearCells = present("years").toVector.flatMap(_.split(",", -1).toVector)
    val yearFormat = yearCells.zipWithIndex.flatMap { (y, i) =>
      if (IntRe.matches(y) && y.toIntOption.isDefined) Vector.empty
      else one(INVALID_VALUE, path(s"years[$i]"), "is not an Int value")
    }
    yearFormat match {
      case vs if vs.nonEmpty => vs
      case _                 =>
        val years = yearCells.map(_.toInt)
        val basis = basisOf(col("basis")).orNull // valid by valueViolations
        val rules = AffiliationEdge.basisViolations(
          basis,
          source,
          author,
          col("inAffiliationHistory") == "true",
          col("lastKnown") == "true",
          years,
          path
        ) ++ AffiliationEdge.joinViolations(
          basis,
          col(":START_ID"),
          source,
          author,
          present("researcherJoin"), // a ResearcherJoin wire value by valueViolations
          present("joinMentionId"),
          present("joinLinkId"),
          present("joinDecisionIds").toVector.flatMap(_.split(",", -1).toVector),
          path
        )
        def end(column: String, expected: Option[Int]): Vector[Violation] =
          if (present(column) == expected.map(_.toString)) Vector.empty
          else
            one(
              INCONSISTENT_RECORD,
              path(column),
              expected.fold("must be empty when years is empty")(y =>
                s"must be $y, the ${if (column == "firstYear") "first" else "last"} entry of years"
              )
            )
        val ends = end("firstYear", years.headOption) ++ end("lastYear", years.lastOption)
        val key = AffiliationEdge.sourceEvidenceKey(basis, col(":START_ID"), source, author)
        val evidence = key match {
          case Some(k) if k == col("sourceEvidence") => Vector.empty
          case Some(k)                               =>
            one(
              INCONSISTENT_RECORD,
              path("sourceEvidence"),
              s"must be '$k' (AffiliationEdge.sourceEvidenceKey of basis, :START_ID, source, sourceAuthorId)"
            )
          case None => Vector.empty // the basis rules say why
        }
        val edgeId =
          if (key.isEmpty || evidence.nonEmpty) Vector.empty
          else if (
            StableIds.affiliatedWithEdgeId(
              col(":START_ID"),
              col(":END_ID"),
              col("sourceEvidence"),
              col("policyVersion")
            ) == Right(col(":ID"))
          ) Vector.empty
          else
            one(
              MALFORMED_ID,
              path(":ID"),
              "does not equal StableIds.affiliatedWithEdgeId of :START_ID, :END_ID, sourceEvidence, and policyVersion"
            )
        rules ++ ends ++ evidence ++ edgeId
    }
  }

  private def coauthoredWithRules(
      col: Map[String, String],
      path: String => String
  ): Vector[Violation] = {
    val id = col(":ID")
    val a = col(":START_ID")
    val b = col(":END_ID")
    val count = col("jointPublicationCount").toLong
    val first = col("firstCollaborationYear").toInt
    val last = col("lastCollaborationYear").toInt
    val start = col("windowStartYear").toInt
    val end = col("windowEndYear").toInt
    val pair = PairOrder.check(path(":START_ID"), a, b)
    val windowViolations =
      (if (start > end)
         one(INVALID_TIME_WINDOW, path("windowStartYear"), "exceeds windowEndYear")
       else Vector.empty) ++
        TimeWindow.yearRange(path("windowStartYear"), start) ++
        TimeWindow.yearRange(path("windowEndYear"), end)
    val window = if (windowViolations.isEmpty) Some(TimeWindow(start, end)) else None
    val label = window.toVector.flatMap { w =>
      if (col("windowLabel") == w.label) Vector.empty
      else
        one(
          INCONSISTENT_RECORD,
          path("windowLabel"),
          s"must be '${w.label}', the label of windowStartYear and windowEndYear"
        )
    }
    val years = AnalyticsCheck.collaborationYears(first, last, window.orNull, path(""))
    val works = AnalyticsCheck.supportingWorks(
      path("representativeWorkIds"),
      col("representativeWorkIds").split(",", -1).toVector,
      count
    )
    val edgeId = window match {
      case Some(w) if pair.isEmpty =>
        if (StableIds.coauthorEdgeId(a, b, w, col("policyVersion")) == Right(id)) Vector.empty
        else
          one(
            MALFORMED_ID,
            path(":ID"),
            "does not equal the coauthor edge ID of :START_ID, :END_ID, the window, and policyVersion"
          )
      case _ => Vector.empty
    }
    val pointer = EdgeSupportRecord.pointer(id)
    val ref =
      if (col("representativeWorkIdsRef") == pointer) Vector.empty
      else
        one(
          INCONSISTENT_RECORD,
          path("representativeWorkIdsRef"),
          s"must be '$pointer' (EdgeSupportRecord.pointer of :ID)"
        )
    pair ++ windowViolations ++ label ++ years ++
      Check.atLeast(path("jointPublicationCount"), count, 1L) ++ works ++ edgeId ++ ref
  }

  private def authoredRules(col: Map[String, String], path: String => String): Vector[Violation] = {
    val work = col(":END_ID")
    val mention = col("mentionId")
    val ordinal = col("authorOrdinal").toInt
    val teamSize = col("teamSize").toInt
    val mentionViolations = Check.mentionId(path("mentionId"), mention, work, ordinal)
    val positions =
      (if (ordinal < 0) one(INVALID_VALUE, path("authorOrdinal"), "must not be negative")
       else Vector.empty) ++
        Check.atLeast(path("teamSize"), teamSize.toLong, 1L) ++
        (if (teamSize >= 1 && ordinal >= teamSize)
           one(INCONSISTENT_RECORD, path("authorOrdinal"), "must be less than teamSize")
         else Vector.empty)
    val edgeId =
      if (mentionViolations.nonEmpty) Vector.empty
      else if (
        StableIds.authoredEdgeId(col(":START_ID"), work, mention, col("policyVersion")) ==
          Right(col(":ID"))
      ) Vector.empty
      else
        one(
          MALFORMED_ID,
          path(":ID"),
          "does not equal StableIds.authoredEdgeId of :START_ID, :END_ID, mentionId, and policyVersion"
        )
    mentionViolations ++ positions ++ edgeId
  }

  private def publishedInRules(
      col: Map[String, String],
      path: String => String
  ): Vector[Violation] = {
    val keys = col("sourceEvidence").split(",", -1).toVector
    val keyViolations =
      Check.nonBlankAll(path("sourceEvidence"), keys) ++
        Check.strictlyAscending(path("sourceEvidence"), keys)
    val edgeId =
      if (keyViolations.nonEmpty) Vector.empty
      else if (
        StableIds.graphEdgeId(
          GraphEdgeType.PUBLISHED_IN,
          col(":START_ID"),
          col(":END_ID"),
          col("policyVersion"),
          keys
        ) == Right(col(":ID"))
      ) Vector.empty
      else
        one(
          MALFORMED_ID,
          path(":ID"),
          "does not equal the PUBLISHED_IN graph edge ID of :START_ID, :END_ID, policyVersion, and sourceEvidence"
        )
    keyViolations ++ edgeId
  }

  /** The byte order mark, refused at the start of a file. */
  private val Bom: String = 0xfeff.toChar.toString

  /** One parsed field and whether it was enclosed in quotes. */
  private final case class Cell(value: String, quoted: Boolean)

  /** Checks parsed header fields against the layout, column by column. */
  def checkHeaderFields(
      layout: NeptuneCsvLayout,
      actual: Vector[String]
  ): Either[Vector[Violation], Unit] = {
    val expected = layout.header
    val columns =
      expected.map(Some(_)).zipAll(actual.map(Some(_)), None, None).zipWithIndex.collect {
        case ((e, a), i) if e != a =>
          val what = (e, a) match {
            case (None, Some(x))    => s"unexpected extra column '$x'"
            case (Some(x), None)    => s"missing column '$x'"
            case (Some(x), Some(y)) => s"must be '$x', found '$y'"
            case (None, None)       => "is missing"
          }
          Violation(INVALID_VALUE, s"header[$i]", what)
      }
    if (columns.isEmpty) Right(()) else Left(columns)
  }

  /** The header rule shared by `checkHeader` and `validateFile`: no field is quoted (the header is
    * exactly `layout.headerLine`), and the values equal the layout's header.
    */
  private def checkHeaderCells(
      layout: NeptuneCsvLayout,
      cells: Vector[Cell]
  ): Either[Vector[Violation], Unit] = {
    val quoted = cells.zipWithIndex.collect {
      case (c, i) if c.quoted =>
        Violation(INVALID_VALUE, s"header[$i]", "must not be quoted; the header is the layout's")
    }
    if (quoted.nonEmpty) Left(quoted) else checkHeaderFields(layout, cells.map(_.value))
  }

  /** Checks that `headerLine` (the first line of a file, without its line terminator; a trailing CR
    * is ignored) is exactly the layout's header, column by column. The line is parsed as CSV and
    * checked by the same rule as the header record in `validateFile`, so both refuse a quoted
    * header name.
    */
  def checkHeader(layout: NeptuneCsvLayout, headerLine: String): Either[Vector[Violation], Unit] =
    if (headerLine == null) Left(one(MISSING_FIELD, "header", "is required"))
    else if (headerLine.startsWith(Bom))
      Left(one(INVALID_VALUE, "header", "must not start with a byte order mark"))
    else
      parseCells(headerLine.stripSuffix("\r")) match {
        case Left(v)                           => Left(Vector(v.copy(path = "header")))
        case Right(records) if records.isEmpty =>
          checkHeaderCells(layout, Vector(Cell("", quoted = false)))
        case Right(Vector(cells)) => checkHeaderCells(layout, cells)
        case Right(_)             => Left(one(INVALID_VALUE, "header", "must be a single line"))
      }

  /** Checks a header against the layout named by a NEPTUNE `LoadEntry.name`. */
  def checkHeader(name: String, headerLine: String): Either[Vector[Violation], Unit] =
    layoutFor(name) match {
      case None         => Left(one(INVALID_VALUE, "name", s"'$name' has no Neptune CSV layout"))
      case Some(layout) => checkHeader(layout, headerLine)
    }

  /** Parses an RFC 4180 text into records of fields (no CSV library). LF or CRLF ends a record
    * outside quotes; a final terminator is optional; a CR or LF inside quotes is data. A quote
    * inside an unquoted field, text after a closing quote, an unclosed quote, or a lone CR outside
    * quotes is `INVALID_VALUE` at `record[n]` (zero-based; record 0 is the header); a leading byte
    * order mark is `INVALID_VALUE` at `text`. An empty field and an empty quoted field both parse
    * to `""`.
    */
  def parse(text: String): Either[Violation, Vector[Vector[String]]] =
    parseCells(text).map(_.map(_.map(_.value)))

  private def parseCells(text: String): Either[Violation, Vector[Vector[Cell]]] = {
    if (text == null) return Left(Violation(MISSING_FIELD, "text", "is required"))
    if (text.startsWith(Bom))
      return Left(Violation(INVALID_VALUE, "text", "must not start with a byte order mark"))
    val records = Vector.newBuilder[Vector[Cell]]
    var fields = Vector.newBuilder[Cell]
    val sb = new StringBuilder
    var record = 0
    var i = 0
    val n = text.length
    var fieldStarted = false
    var fieldQuoted = false
    var recordStarted = false
    def bad(msg: String) = Left(Violation(INVALID_VALUE, s"record[$record]", msg))
    def endField(): Unit = {
      fields += Cell(sb.toString, fieldQuoted); sb.clear(); fieldStarted = false
      fieldQuoted = false
    }
    def endRecord(): Unit = {
      endField(); records += fields.result(); fields = Vector.newBuilder[Cell]
      record += 1; recordStarted = false
    }
    while (i < n) {
      val c = text.charAt(i)
      if (c == '"' && !fieldStarted) {
        // quoted field
        recordStarted = true
        fieldQuoted = true
        i += 1
        var closed = false
        while (!closed) {
          if (i >= n) return bad("has an unclosed quoted field")
          val q = text.charAt(i)
          if (q == '"') {
            if (i + 1 < n && text.charAt(i + 1) == '"') { sb.append('"'); i += 2 }
            else { closed = true; i += 1 }
          } else { sb.append(q); i += 1 }
        }
        if (i < n) {
          val next = text.charAt(i)
          if (next != ',' && next != '\n' && next != '\r')
            return bad("has text after a closing quote")
        }
        fieldStarted = true
      } else if (c == '"') return bad("has a quote inside an unquoted field")
      else if (c == ',') { recordStarted = true; endField(); i += 1 }
      else if (c == '\n') { endRecord(); i += 1 }
      else if (c == '\r') {
        if (i + 1 < n && text.charAt(i + 1) == '\n') { endRecord(); i += 2 }
        else return bad("has a CR outside quotes that does not end the record")
      } else { sb.append(c); fieldStarted = true; recordStarted = true; i += 1 }
    }
    if (recordStarted || fieldStarted) endRecord()
    Right(records.result())
  }

  /** Decodes UTF-8 bytes strictly (`CodingErrorAction.REPORT`, java.nio only): a malformed or
    * truncated sequence, an overlong form, or an encoded surrogate is `INVALID_VALUE` at `bytes`
    * with its byte offset, never replaced by U+FFFD.
    */
  def decodeUtf8(bytes: Array[Byte]): Either[Violation, String] =
    if (bytes == null) Left(Violation(MISSING_FIELD, "bytes", "is required"))
    else {
      val decoder = StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      val in = ByteBuffer.wrap(bytes)
      // A UTF-8 sequence of n bytes decodes to at most n chars, so the buffer never overflows.
      val out = CharBuffer.allocate(bytes.length)
      val decoded = decoder.decode(in, out, true)
      val result = if (decoded.isError || decoded.isOverflow) decoded else decoder.flush(out)
      if (result.isError || result.isOverflow)
        Left(
          Violation(
            INVALID_VALUE,
            "bytes",
            s"is not well-formed UTF-8 at byte offset ${in.position()} ($result)"
          )
        )
      else { out.flip(); Right(out.toString) }
    }

  /** The violations of one parsed record: single fields, unquoted edge whitespace, then (when both
    * are clean) the cross-field rules.
    */
  private def recordViolations(
      layout: NeptuneCsvLayout,
      cells: Vector[Cell],
      at: String,
      graphPolicyVersion: String
  ): Vector[Violation] = {
    val single = rowViolations(layout, cells.map(c => Some(c.value)), at)
    val spaces =
      if (cells.size != layout.header.size) Vector.empty
      else
        layout.columnNames.zip(cells).collect {
          case (column, c) if !c.quoted && hasEdgeWhitespace(c.value) =>
            Violation(
              INVALID_VALUE,
              s"$at.$column",
              "has leading or trailing whitespace outside quotes; the Neptune loader ignores " +
                "surrounding spaces, so such a value must be quoted"
            )
        }
    single ++ spaces match {
      case vs if vs.nonEmpty => vs
      case _                 =>
        crossFieldViolations(layout, cells.map(_.value), at, Some(graphPolicyVersion))
    }
  }

  /** Checks one whole file against a layout: the header (`checkHeader`'s rule), then every record
    * (field count, non-blank and well-formed system columns, `:LABEL` or `:TYPE` equal to the
    * layout name, required properties present, no blank value, typed values parseable, edge
    * whitespace quoted, then the cross-field rules of the layout), then `:ID` unique within the
    * file. `graphPolicyVersion` is the run's graph policy (`LoadManifest.graphPolicyVersion`):
    * every relationship row's `policyVersion` must equal it, and the AUTHORED `:ID` is recomputed
    * with it. Returns the number of data records (to compare with `LoadEntry.recordCount` summed
    * over the files), or the violations of the first failing record.
    */
  def validateFile(
      layout: NeptuneCsvLayout,
      text: String,
      graphPolicyVersion: String
  ): Either[Vector[Violation], Long] =
    Check.nonBlank("graphPolicyVersion", graphPolicyVersion) match {
      case vs if vs.nonEmpty => Left(vs)
      case _                 =>
        parseCells(text).left.map(Vector(_)).flatMap { records =>
          records.headOption match {
            case None         => Left(one(MISSING_FIELD, "header", "the file has no header record"))
            case Some(header) =>
              checkHeaderCells(layout, header).flatMap { _ =>
                val rows = records.drop(1)
                val seen = mutable.HashMap.empty[String, Int]
                rows.iterator.zipWithIndex
                  .map { (r, i) =>
                    val n = i + 1
                    val at = s"record[$n]"
                    recordViolations(layout, r, at, graphPolicyVersion) match {
                      case vs if vs.nonEmpty => vs
                      case _                 =>
                        val id = r.head.value
                        seen.get(id) match {
                          case Some(m) =>
                            one(
                              INVALID_VALUE,
                              s"$at.:ID",
                              s"repeats the :ID of record[$m]; :ID must be unique within the file"
                            )
                          case None =>
                            seen.update(id, n)
                            Vector.empty
                        }
                    }
                  }
                  .find(_.nonEmpty) match {
                  case Some(vs) => Left(vs)
                  case None     => Right(rows.size.toLong)
                }
              }
          }
        }
    }

  /** `validateFile` on the raw bytes of a file: decoded strictly as UTF-8 first (`decodeUtf8`), so
    * a byte that is not well-formed UTF-8 is refused instead of being replaced.
    */
  def validateFile(
      layout: NeptuneCsvLayout,
      bytes: Array[Byte],
      graphPolicyVersion: String
  ): Either[Vector[Violation], Long] =
    decodeUtf8(bytes).left.map(Vector(_)).flatMap(validateFile(layout, _, graphPolicyVersion))
}
