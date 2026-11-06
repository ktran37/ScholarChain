package org.scholarchain.hadoop

import org.scholarchain.core.SourceType

/** A person element (`author` or `editor`) with the optional `orcid` attribute. The homonym suffix
  * (`Manish Singh 0001`) is kept in `name`.
  */
final case class DblpPerson(name: String, orcid: Option[String])

/** One parsed DBLP record. */
final case class DblpRecord(
    recordType: String,
    key: String,
    mdate: Option[String],
    title: String,
    authors: Vector[DblpPerson],
    editors: Vector[DblpPerson],
    year: Option[String],
    venue: Option[String],
    ee: Vector[String],
    url: Vector[String],
    crossref: Option[String]
)

/** Parses ONE DBLP record fragment (`<inproceedings ...>...</inproceedings>`), as cut out by the
  * XML record reader. No DOCTYPE is present in a fragment; named entities come from the pinned DTD
  * table (`DblpEntityTable`) and are substituted before parsing (see `SecureXml`).
  *
  * Record types and routing (documented in modules/hadoop/README.md):
  *   - works: article, inproceedings, proceedings, book, incollection, phdthesis, mastersthesis,
  *     data;
  *   - author pages `www` and `person` are NOT works: rejected with `UNSUPPORTED_RECORD_TYPE`
  *     (counted) and not consumed in Phase 4 (their person-level ORCID data and aliases are a
  *     later-phase input; the sample holds none);
  *   - `dblpnote/` keys are placeholder stubs: rejected with `DBLPNOTE_STUB`.
  *
  * Editors (`editor` elements of proceedings and books) are NOT authors: they are parsed into
  * `DblpRecord.editors`, never become `AuthorMention`s, and are counted as `EDITORS_NOT_AUTHORS`.
  * The venue is `journal` if present, else `booktitle`.
  */
final class DblpRecordParser(entities: Map[String, String]) {
  private val xml = new SecureXml(entities)

  def parse(fragment: String): Either[XmlFailure, DblpRecord] =
    xml.parse(fragment).flatMap { root =>
      val person =
        (n: XNode) => DblpPerson(n.textTrimmed, n.attr("orcid").map(_.trim).filter(_.nonEmpty))
      Right(
        DblpRecord(
          recordType = root.name,
          key = root.attr("key").map(_.trim).getOrElse(""),
          mdate = root.attr("mdate"),
          title = root.child("title").map(_.text.trim.replaceAll("\\s+", " ")).getOrElse(""),
          authors = root.childrenNamed("author").map(person),
          editors = root.childrenNamed("editor").map(person),
          year = root.childText("year"),
          venue = root.childText("journal").orElse(root.childText("booktitle")),
          ee = root.childrenNamed("ee").map(_.textTrimmed).filter(_.nonEmpty),
          url = root.childrenNamed("url").map(_.textTrimmed).filter(_.nonEmpty),
          crossref = root.childText("crossref")
        )
      )
    }
}

object DblpRecordParser {
  val WorkTypes: Set[String] = Set(
    "article",
    "inproceedings",
    "proceedings",
    "book",
    "incollection",
    "phdthesis",
    "mastersthesis",
    "data"
  )
  val PageTypes: Set[String] = Set("www", "person")
  val RecordNames: Set[String] = WorkTypes ++ PageTypes

  val RuleVersion = "hadoop-dblp-extract/1"
  val Stage = "dblp-extract"

  /** Venue key of a DBLP record key: its first two path segments (`conf/dac/Foo20` -> `conf/dac`,
    * `journals/tcad/X` -> `journals/tcad`); `None` if the key has fewer than three segments.
    */
  def venueKey(key: String): Option[String] = {
    val segs = key.split("/")
    Option.when(segs.length >= 3)(segs(0) + "/" + segs(1))
  }

  /** The DOI URL (first `ee` that is a doi.org link) and the other DOI links. */
  def doiLinks(ee: Vector[String]): (Option[String], Vector[String]) = {
    val dois = ee.filter(DoiResult.isDoiUrl)
    (dois.headOption, dois.drop(1))
  }

  def sourceType: SourceType = SourceType.DBLP
}
