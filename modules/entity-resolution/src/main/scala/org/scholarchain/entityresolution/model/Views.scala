package org.scholarchain.entityresolution.model

import org.scholarchain.core.*
import org.scholarchain.entityresolution.ids.IdentifierSet
import org.scholarchain.entityresolution.norm.{NameParser, ParsedName}

/** Convention helpers for author positions (H3): a POSITION is one-based (pair candidates), an
  * ORDINAL is zero-based (mentions). Every conversion goes through core `AuthorPosition`.
  */
object MentionIds {
  def ordinalOfPosition(position: Int): Either[Violation, Int] = AuthorPosition.toOrdinal(position)
  def positionOfOrdinal(ordinal: Int): Either[Violation, Int] = AuthorPosition.fromOrdinal(ordinal)

  /** Work-id namespace of a source record. Source records of different sources never share one, so
    * a mention of the same DOI and position in two sources gets two different mention ids (H5).
    */
  def namespaceOf(source: SourceType): String = source.id

  def sourceWorkId(source: SourceType, recordId: String): Either[Violation, String] =
    StableIds.workId(namespaceOf(source), recordId)

  /** Source-qualified mention id: the mention id of the SOURCE RECORD's work id and the ordinal. */
  def mentionId(source: SourceType, recordId: String, position: Int): Either[Violation, String] =
    for {
      ordinal <- ordinalOfPosition(position)
      wid <- sourceWorkId(source, recordId)
      id <- StableIds.mentionId(wid, ordinal)
    } yield id
}

/** What a decision endpoint is. */
sealed trait ResolvableView {
  def id: String
  def ref: String
  def source: SourceType
  def sourceRecordId: String
  def sourcePath: String
  def locator: String
  def ids: IdentifierSet

  /** `<source id>:<record id>` as required by core `sourceIds`. */
  def sourceQualified: String = s"${source.id}:$sourceRecordId"
}

/** One author mention as ONE source states it (nothing is merged across sources here).
  *
  * @param position
  *   ONE-BASED position; `ordinal = position - 1` (H3)
  * @param workKey
  *   canonical-DOI based work key (`doi:...`) or the source record (`rec:...`); equal keys mean the
  *   same work, which is EVIDENCE for the mention, never proof (H5)
  * @param ids
  *   RESEARCHER identifiers of this mention (ORCID, OpenAlex author id)
  * @param workIds
  *   WORK identifiers of the mention's work (evidence about the work only)
  * @param coauthors
  *   names of the other authors of the same work, own position excluded
  */
final case class MentionView(
    mentionId: String,
    ref: String,
    source: SourceType,
    sourceRecordId: String,
    sourcePath: String,
    locator: String,
    position: Int,
    ordinal: Int,
    authorCount: Option[Int],
    rawName: String,
    name: ParsedName,
    ids: IdentifierSet,
    workKey: String,
    workIds: IdentifierSet,
    affiliations: Vector[String],
    coauthors: Vector[String],
    title: Option[String],
    year: Option[Int],
    venue: Option[String],
    citedWorkIds: Option[Vector[String]]
) extends ResolvableView {
  def id: String = mentionId
  override def sourceQualified: String = s"${source.id}:$sourceRecordId#$position"
  def sameSourceRecord(o: MentionView): Boolean =
    source == o.source && sourceRecordId == o.sourceRecordId
}

object MentionView {

  def build(
      source: SourceType,
      recordId: String,
      position: Int,
      rawName: String,
      workKey: String,
      authorCount: Option[Int],
      orcidRaw: Option[String],
      authorIdRaw: Option[String],
      affiliations: Vector[String],
      coauthors: Vector[String],
      workDoiRaw: Option[String],
      title: Option[String],
      year: Option[Int],
      venue: Option[String],
      citedWorkIds: Option[Vector[String]],
      sourcePath: String,
      locator: String
  ): Either[Violation, MentionView] =
    for {
      ordinal <- MentionIds.ordinalOfPosition(position)
      mid <- MentionIds.mentionId(source, recordId, position)
      name <- NameParser.parse(rawName, dblp = source == SourceType.DBLP)
    } yield {
      val researcher = orcidRaw.toVector.map(IdentifierKind.ORCID -> _) ++
        authorIdRaw.toVector.flatMap(a =>
          source match {
            case SourceType.OPENALEX         => Vector(IdentifierKind.OPENALEX_AUTHOR -> a)
            case SourceType.SEMANTIC_SCHOLAR => Vector(IdentifierKind.SEMANTIC_SCHOLAR_AUTHOR -> a)
            case _                           => Vector.empty
          }
        )
      MentionView(
        mid,
        s"${source.toString}:$recordId#$position",
        source,
        recordId,
        sourcePath,
        locator,
        position,
        ordinal,
        authorCount,
        rawName,
        name,
        IdentifierSet.parse(researcher),
        workKey,
        IdentifierSet.parse(workDoiRaw.toVector.map(IdentifierKind.DOI -> _)),
        affiliations,
        coauthors,
        title,
        year,
        venue,
        citedWorkIds
      )
    }
}

/** Work identifiers a source record carries by construction: an OpenAlex record's own ID is its
  * OpenAlex work ID (`W` and digits) and a Semantic Scholar record's own ID is its paper ID. Other
  * sources carry neither. A value that fails syntax validation is kept as an invalid identifier,
  * never compared.
  */
object SourceWorkIds {
  private val OpenAlexW = "^[Ww][0-9]+$".r
  private val S2Paper = "^[0-9a-fA-F]{40}$".r
  def of(source: SourceType, recordId: String): Vector[(IdentifierKind, String)] =
    source match {
      case SourceType.OPENALEX if OpenAlexW.matches(recordId) =>
        Vector(IdentifierKind.OPENALEX_WORK -> recordId)
      case SourceType.SEMANTIC_SCHOLAR if S2Paper.matches(recordId) =>
        Vector(IdentifierKind.SEMANTIC_SCHOLAR_PAPER -> recordId)
      case _ => Vector.empty
    }
}

/** One work record as ONE source states it. The id is the SOURCE-RECORD work id (`dblp:...`,
  * `crossref:...`, `openalex:W...`), so two sources' records of one work are two endpoints.
  */
final case class WorkView(
    workId: String,
    ref: String,
    source: SourceType,
    sourceRecordId: String,
    sourcePath: String,
    locator: String,
    title: String,
    year: Option[Int],
    venue: Option[String],
    authors: Vector[String],
    ids: IdentifierSet,
    citedWorkIds: Option[Vector[String]]
) extends ResolvableView {
  def id: String = workId
}

object WorkView {

  def build(
      source: SourceType,
      recordId: String,
      doiRaw: Option[String],
      title: String,
      year: Option[Int],
      venue: Option[String],
      authors: Vector[String],
      arxivRaw: Option[String],
      repoUrls: Vector[String],
      citedWorkIds: Option[Vector[String]],
      sourcePath: String,
      locator: String,
      extraIds: Vector[(IdentifierKind, String)] = Vector.empty
  ): Either[Violation, WorkView] =
    MentionIds.sourceWorkId(source, recordId).map { wid =>
      val raws = doiRaw.toVector.map(IdentifierKind.DOI -> _) ++
        arxivRaw.toVector.map(IdentifierKind.ARXIV -> _) ++
        repoUrls.map(IdentifierKind.REPOSITORY_URL -> _) ++ extraIds
      WorkView(
        wid,
        s"${source.toString}:$recordId",
        source,
        recordId,
        sourcePath,
        locator,
        title,
        year,
        venue,
        authors,
        IdentifierSet.parse(raws),
        citedWorkIds
      )
    }
}
