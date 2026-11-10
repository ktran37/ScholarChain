package org.scholarchain.entityresolution.review

import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import javax.xml.stream.{XMLInputFactory, XMLStreamConstants}

import scala.collection.mutable
import scala.util.Try

import org.scholarchain.core.{Doi, Hashing, StableIds}
import org.scholarchain.entityresolution.model.SafeJson

enum SourceKind {
  case DBLP, OPENALEX, CROSSREF, ORCID_SYNTHETIC

  /** Representative-source preference for cross-work pairing (lower is preferred). */
  def rank: Int = this match {
    case DBLP            => 0
    case OPENALEX        => 1
    case CROSSREF        => 2
    case ORCID_SYNTHETIC => 3
  }
}

/** One author entry of a source work record. `position` is ONE-BASED (the pair-position convention
  * of core; the zero-based mention ordinal is `position - 1`, see `AuthorPosition`).
  */
final case class AuthorEntry(
    position: Int,
    rawName: String,
    name: NameKey,
    rawOrcid: Option[String],
    orcid: Option[String],
    sourceAuthorId: Option[String],
    affiliations: Vector[String]
)

/** A work as one source states it. Nothing is merged across sources here. */
final case class SourceWork(
    source: SourceKind,
    path: String,
    recordId: String,
    line: Int,
    doiRaw: Option[String],
    doi: Option[String],
    title: String,
    year: Option[Int],
    venue: Option[String],
    authors: Vector[AuthorEntry],
    synthetic: Boolean
) {

  /** The grouping key of the work: canonical DOI, else the source record itself. */
  def workKey: String = doi.fold(s"rec:${source.toString.toLowerCase}:$recordId")("doi:" + _)
  def ref: String = s"$source:$recordId"
}

final case class LoadResult(works: Vector[SourceWork], counters: Map[String, Long])

final case class InputFile(path: String, sha256: String, bytes: Long, records: Long)

object SourceRecords {

  /** sha256 of datasets/schemas/dblp/dblp-2023-06-28.dtd (the manifest pin, same as Phase 4). */
  val DblpDtdSha256 = "03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d"

  def sha256(bytes: Array[Byte]): String =
    Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  private def canonicalDoi(raw: Option[String]): Option[String] =
    raw.flatMap(r => Doi.canonical(r).toOption)

  private def canonicalOrcid(raw: Option[String]): Option[String] =
    raw.flatMap(r => StableIds.canonicalOrcid(r).toOption)

  // ---- JSON helpers --------------------------------------------------------------------------

  private def str(v: ujson.Value): Option[String] = v match {
    case ujson.Str(s) if s.trim.nonEmpty => Some(s)
    case _                               => None
  }
  private def arr(v: ujson.Value): Vector[ujson.Value] = v match {
    case ujson.Arr(a) => a.toVector
    case _            => Vector.empty
  }
  private def field(v: ujson.Value, k: String): ujson.Value = v match {
    case ujson.Obj(m) => m.getOrElse(k, ujson.Null)
    case _            => ujson.Null
  }
  private def int(v: ujson.Value): Option[Int] = v match {
    case ujson.Num(d) if d == d.toInt => Some(d.toInt)
    case _                            => None
  }

  private def jsonLines(path: Path): Vector[(Int, String)] =
    Files
      .readAllLines(path, StandardCharsets.UTF_8)
      .toArray(new Array[String](0))
      .toVector
      .zipWithIndex
      .collect { case (l, i) if l.trim.nonEmpty => (i + 1, l) }

  // ---- DBLP ----------------------------------------------------------------------------------

  private val DblpRecord =
    "(?s)<(article|inproceedings|incollection|proceedings|book|phdthesis|mastersthesis|data)(\\s[^>]*)?>(.*?)</\\1>".r
  private val EntityDecl = "<!ENTITY\\s+([A-Za-z][A-Za-z0-9._-]*)\\s+\"&#(x?[0-9A-Fa-f]+);\"\\s*>".r
  private val EntityRef = "&([A-Za-z][A-Za-z0-9]*);".r
  private val XmlBuiltin = Set("amp", "lt", "gt", "quot", "apos")

  /** Named entities from the pinned DTD (character references only, nothing can expand). */
  def dblpEntityTable(dtd: Array[Byte]): Either[String, Map[String, String]] = {
    val actual = sha256(dtd)
    if (actual != DblpDtdSha256) Left(s"DTD sha256 $actual does not equal the pin $DblpDtdSha256")
    else {
      val text = new String(dtd, StandardCharsets.ISO_8859_1)
      Right(EntityDecl.findAllMatchIn(text).map(m => m.group(1) -> s"&#${m.group(2)};").toMap)
    }
  }

  private def xmlFactory(): XMLInputFactory = {
    val f = XMLInputFactory.newFactory()
    f.setProperty(XMLInputFactory.SUPPORT_DTD, false)
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    f.setProperty(XMLInputFactory.IS_COALESCING, true)
    f
  }

  private def parseDblpRecord(
      xml: String,
      relPath: String,
      line: Int,
      counters: mutable.Map[String, Long]
  ): Option[SourceWork] = {
    val r = xmlFactory().createXMLStreamReader(new StringReader(xml))
    var key = ""
    var depth = 0
    var current: Option[String] = None
    var orcidAttr: Option[String] = None
    val buf = new StringBuilder
    val authors = mutable.ArrayBuffer.empty[(String, Option[String])]
    var title = ""
    var year: Option[Int] = None
    var doiRaw: Option[String] = None
    var venue: Option[String] = None
    while (r.hasNext) {
      r.next() match {
        case XMLStreamConstants.START_ELEMENT =>
          depth += 1
          if (depth == 1) key = Option(r.getAttributeValue(null, "key")).getOrElse("")
          else if (depth == 2) {
            current = Some(r.getLocalName)
            buf.clear()
            orcidAttr = Option(r.getAttributeValue(null, "orcid"))
          }
        case XMLStreamConstants.CHARACTERS | XMLStreamConstants.CDATA =>
          if (depth >= 2 && current.isDefined) buf.append(r.getText)
        case XMLStreamConstants.END_ELEMENT =>
          if (depth == 2) {
            val text = buf.toString.trim
            current.foreach {
              case "author"                => authors += ((text, orcidAttr))
              case "title"                 => title = text
              case "year"                  => year = text.toIntOption
              case "journal" | "booktitle" => if (venue.isEmpty && text.nonEmpty) venue = Some(text)
              case "ee" if text.contains("doi.org/") =>
                if (doiRaw.isEmpty) doiRaw = Some(text)
                else if (doiRaw.get != text)
                  counters.update(
                    "DBLP_EXTRA_EE_DOI_IGNORED",
                    counters.getOrElse("DBLP_EXTRA_EE_DOI_IGNORED", 0L) + 1
                  )
              case _ => ()
            }
            current = None
          }
          depth -= 1
        case _ => ()
      }
    }
    r.close()
    if (key.isEmpty || title.isEmpty) {
      counters.update(
        "DBLP_RECORD_SKIPPED_NO_KEY_OR_TITLE",
        counters.getOrElse("DBLP_RECORD_SKIPPED_NO_KEY_OR_TITLE", 0L) + 1
      )
      None
    } else {
      val entries = authors.toVector.zipWithIndex.map { case ((n, o), i) =>
        AuthorEntry(
          i + 1,
          n,
          NameKey.parse(n, dblp = true),
          o,
          canonicalOrcid(o),
          None,
          Vector.empty
        )
      }
      Some(
        SourceWork(
          SourceKind.DBLP,
          relPath,
          key,
          line,
          doiRaw,
          canonicalDoi(doiRaw),
          title,
          year,
          venue,
          entries,
          synthetic = false
        )
      )
    }
  }

  def loadDblp(xmlPath: Path, dtdPath: Path, relPath: String): Either[String, LoadResult] =
    for {
      dtd <- Try(Files.readAllBytes(dtdPath)).toEither.left.map(e =>
        s"cannot read DTD: ${e.getMessage}"
      )
      table <- dblpEntityTable(dtd)
      bytes <- Try(Files.readAllBytes(xmlPath)).toEither.left.map(e =>
        s"cannot read DBLP XML: ${e.getMessage}"
      )
    } yield {
      val text = new String(bytes, StandardCharsets.ISO_8859_1)
      val counters = mutable.Map.empty[String, Long]
      val works = Vector.newBuilder[SourceWork]
      var lastOffset = 0
      var line = 1
      DblpRecord.findAllMatchIn(text).foreach { m =>
        var i = lastOffset
        while (i < m.start) { if (text.charAt(i) == '\n') line += 1; i += 1 }
        lastOffset = m.start
        counters.update("DBLP_RECORDS_SEEN", counters.getOrElse("DBLP_RECORDS_SEEN", 0L) + 1)
        val resolved = EntityRef.replaceAllIn(
          m.matched,
          e =>
            if (XmlBuiltin.contains(e.group(1))) java.util.regex.Matcher.quoteReplacement(e.matched)
            else java.util.regex.Matcher.quoteReplacement(table.getOrElse(e.group(1), e.matched))
        )
        Try(parseDblpRecord(resolved, relPath, line, counters)).toOption.flatten match {
          case Some(w) => works += w
          case None    =>
            counters.update(
              "DBLP_RECORD_UNPARSEABLE",
              counters.getOrElse("DBLP_RECORD_UNPARSEABLE", 0L) + 1
            )
        }
      }
      LoadResult(works.result(), counters.toMap)
    }

  // ---- Crossref ------------------------------------------------------------------------------

  def loadCrossref(path: Path, relPath: String): Either[String, LoadResult] =
    Try(jsonLines(path)).toEither.left
      .map(e => s"cannot read Crossref: ${e.getMessage}")
      .map(lines => crossrefLines(lines, relPath))

  /** Round 16 C-5: the Crossref loader over bytes already read (and hashed) by the caller, so the
    * parsed records are exactly the bytes whose sha256 was checked.
    */
  def loadCrossrefBytes(bytes: Array[Byte], relPath: String): LoadResult =
    crossrefLines(linesOfBytes(bytes), relPath)

  private def linesOfBytes(bytes: Array[Byte]): Vector[(Int, String)] =
    new String(bytes, StandardCharsets.UTF_8).linesIterator.toVector.zipWithIndex.collect {
      case (l, i) if l.trim.nonEmpty => (i + 1, l)
    }

  private def crossrefLines(lines: Vector[(Int, String)], relPath: String): LoadResult = {
    val counters = mutable.Map.empty[String, Long]
    val works = lines.flatMap { case (lineNo, text) =>
      // round 16 F9: the depth guard runs before the parse; a refused line is skipped like an
      // unparseable one and never aborts the loader (round 17 N5: its reason is counted)
      parseLine("CROSSREF", text, counters).flatMap { o =>
        str(field(o, "DOI")).map { doiRaw =>
          val authors = arr(field(o, "author")).zipWithIndex.map { case (a, i) =>
            val givenName = str(field(a, "given")).getOrElse("")
            val family = str(field(a, "family")).getOrElse(str(field(a, "name")).getOrElse(""))
            val raw = (givenName + " " + family).trim
            val orcidRaw = str(field(a, "ORCID"))
            AuthorEntry(
              i + 1,
              raw,
              NameKey.parse(raw, dblp = false),
              orcidRaw,
              canonicalOrcid(orcidRaw),
              None,
              arr(field(a, "affiliation")).flatMap(x => str(field(x, "name")))
            )
          }
          val year = arr(field(field(o, "issued"), "date-parts")).headOption
            .flatMap(p => arr(p).headOption)
            .flatMap(int)
          SourceWork(
            SourceKind.CROSSREF,
            relPath,
            doiRaw,
            lineNo,
            Some(doiRaw),
            canonicalDoi(Some(doiRaw)),
            arr(field(o, "title")).headOption.flatMap(str).getOrElse(""),
            year,
            arr(field(o, "container-title")).headOption.flatMap(str),
            authors,
            synthetic = false
          )
        }
      } match {
        case Some(w) => Some(w)
        case None    =>
          counters.update(
            "CROSSREF_LINE_UNUSABLE",
            counters.getOrElse("CROSSREF_LINE_UNUSABLE", 0L) + 1
          )
          None
      }
    }
    LoadResult(works, counters.toMap)
  }

  // ---- OpenAlex works ------------------------------------------------------------------------

  private val OpenAlexPrefix = "https://openalex.org/"

  /** Round 17 N5: a line refused by the guard (`TOO_LARGE` or `NOT_JSON`) is counted with its
    * reason as `<KIND>_LINE_REFUSED.<reason>`; the caller also counts it as `<KIND>_LINE_UNUSABLE`.
    */
  private def parseLine(
      kind: String,
      text: String,
      counters: mutable.Map[String, Long]
  ): Option[ujson.Value] =
    SafeJson.check(text) match {
      case Some((reason, _)) =>
        val k = s"${kind}_LINE_REFUSED.$reason"
        counters.update(k, counters.getOrElse(k, 0L) + 1)
        None
      case None => Try(SafeJson.parse(text)).toOption
    }

  def loadOpenAlexWorks(path: Path, relPath: String): Either[String, LoadResult] =
    Try(jsonLines(path)).toEither.left.map(e => s"cannot read OpenAlex: ${e.getMessage}").map {
      lines =>
        val counters = mutable.Map.empty[String, Long]
        val works = lines.flatMap { case (lineNo, text) =>
          // round 16 F9: the depth guard runs before the parse (see loadCrossref)
          parseLine("OPENALEX", text, counters).flatMap { o =>
            str(field(o, "id")).map { id =>
              val doiRaw = str(field(o, "doi"))
              val authors = arr(field(o, "authorships")).zipWithIndex.map { case (a, i) =>
                val au = field(a, "author")
                val raw = str(field(au, "display_name"))
                  .orElse(str(field(a, "raw_author_name")))
                  .getOrElse("")
                val orcidRaw = str(field(au, "orcid"))
                val aid = str(field(au, "id")).map(_.stripPrefix(OpenAlexPrefix))
                val affs = arr(field(a, "raw_affiliation_strings")).flatMap(str) ++
                  arr(field(a, "institutions")).flatMap(x => str(field(x, "display_name")))
                AuthorEntry(
                  i + 1,
                  raw,
                  NameKey.parse(raw, dblp = false),
                  orcidRaw,
                  canonicalOrcid(orcidRaw),
                  aid,
                  affs.distinct
                )
              }
              SourceWork(
                SourceKind.OPENALEX,
                relPath,
                id.stripPrefix(OpenAlexPrefix),
                lineNo,
                doiRaw,
                canonicalDoi(doiRaw),
                str(field(o, "display_name")).orElse(str(field(o, "title"))).getOrElse(""),
                int(field(o, "publication_year")),
                str(field(field(field(o, "primary_location"), "source"), "display_name")),
                authors,
                synthetic = false
              )
            }
          } match {
            case Some(w) => Some(w)
            case None    =>
              counters.update(
                "OPENALEX_LINE_UNUSABLE",
                counters.getOrElse("OPENALEX_LINE_UNUSABLE", 0L) + 1
              )
              None
          }
        }
        LoadResult(works, counters.toMap)
    }

  /** Number of OpenAlex author enrichment records (inventory only; not used for pairing). */
  def countJsonLines(path: Path): Long = jsonLines(path).size.toLong

  // ---- Synthetic ORCID XML (inventory and exclusion only) -------------------------------------

  private def local(name: String): String = name.substring(name.indexOf(':') + 1)

  /** Loads a SYNTHETIC ORCID record as works with one author (the record owner). Every returned
    * work has `synthetic = true`; the pair builder keeps such pairs out of the main queue.
    */
  def loadOrcidSynthetic(path: Path, relPath: String): Either[String, LoadResult] =
    Try(Files.readAllBytes(path)).toEither.left
      .map(e => s"cannot read ORCID XML: ${e.getMessage}")
      .flatMap { bytes =>
        Try {
          val f = xmlFactory()
          f.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false)
          val r =
            f.createXMLStreamReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)))
          val stack = mutable.Stack.empty[String]
          val text = new StringBuilder
          var orcid = ""
          var givenName = ""
          var family = ""
          var inWork = false
          var title = ""
          var year: Option[Int] = None
          var extType = ""
          var extValue = ""
          var doiRaw: Option[String] = None
          var putCode = ""
          val works = Vector.newBuilder[SourceWork]
          while (r.hasNext) {
            r.next() match {
              case XMLStreamConstants.START_ELEMENT =>
                val n = local(r.getName.toString)
                stack.push(n)
                text.clear()
                if (n == "record" && orcid.isEmpty)
                  orcid = Option(r.getAttributeValue(null, "path")).getOrElse("").stripPrefix("/")
                if (n == "work-summary") {
                  inWork = true; title = ""; year = None; doiRaw = None
                  putCode = Option(r.getAttributeValue(null, "put-code")).getOrElse("")
                }
              case XMLStreamConstants.CHARACTERS | XMLStreamConstants.CDATA =>
                text.append(r.getText)
              case XMLStreamConstants.END_ELEMENT =>
                val n = stack.pop()
                val t = text.toString.trim
                n match {
                  case "given-names"                                           => givenName = t
                  case "family-name"                                           => family = t
                  case "title" if inWork && stack.headOption.contains("title") => title = t
                  case "year" if inWork && stack.headOption.contains("publication-date") =>
                    year = t.toIntOption
                  case "external-id-type" if inWork  => extType = t
                  case "external-id-value" if inWork =>
                    extValue = t
                    if (extType == "doi" && doiRaw.isEmpty) doiRaw = Some(extValue)
                  case "work-summary" =>
                    inWork = false
                    val raw = (givenName + " " + family).trim
                    val author = AuthorEntry(
                      1,
                      raw,
                      NameKey.parse(raw, dblp = false),
                      Some(orcid),
                      canonicalOrcid(Some(orcid)),
                      None,
                      Vector.empty
                    )
                    works += SourceWork(
                      SourceKind.ORCID_SYNTHETIC,
                      relPath,
                      s"$orcid#$putCode",
                      0,
                      doiRaw,
                      canonicalDoi(doiRaw),
                      title,
                      year,
                      None,
                      Vector(author),
                      synthetic = true
                    )
                  case _ => ()
                }
                text.clear()
              case _ => ()
            }
          }
          r.close()
          LoadResult(works.result(), Map.empty)
        }.toEither.left.map(e => s"cannot parse synthetic ORCID XML $relPath: ${e.getMessage}")
      }
}
