package org.scholarchain.hadoop

import java.util.Locale

import org.scholarchain.core.{Doi, IdFormat, StableIds, WorkRecord, AuthorMention}

/** ROR normalisation (core has none; see `IdFormat` scaladoc). Accepts the URL forms
  * (`https://ror.org/x`, `http://ror.org/x`, `ror.org/x`), the bare 9-character form, a `ror:`
  * prefix, any case, and surrounding whitespace. Result: `ror:<9 lower-case chars>`, accepted only
  * if `IdFormat.isInstitutionId` (shape and checksum) accepts it. The caller keeps the raw value as
  * identifier evidence.
  */
object Ror {
  private val Prefix = "(?i)^(?:https?://)?(?:ror\\.org/|ror:)".r

  def normalize(raw: String): Either[String, String] =
    if (raw == null) Left("ROR is null")
    else {
      val bare = Prefix.replaceFirstIn(raw.trim, "").toLowerCase(Locale.ROOT)
      val id = "ror:" + bare
      if (IdFormat.isInstitutionId(id)) Right(id)
      else Left(s"'${RejectRecord.bound(raw)}' is not a ROR identifier with a valid checksum")
    }

  /** True if `raw` is already in the core form, so no `ROR_RAW` evidence is needed. */
  def isCanonical(raw: String): Boolean = raw != null && IdFormat.isInstitutionId(raw)
}

/** ORCID classification for an iD found in a source. */
enum OrcidStatus {

  /** Shape and ISO 7064 check digit valid; carries the canonical bare iD. */
  case Valid(canonical: String)

  /** Shape looks like an iD (16 digits) but the check digit or form is wrong. Evidence only. */
  case Invalid(raw: String)

  case Absent
}

object Orcid {
  def classify(raw: Option[String]): OrcidStatus =
    raw.map(_.trim).filter(_.nonEmpty) match {
      case None    => OrcidStatus.Absent
      case Some(r) =>
        StableIds.canonicalOrcid(r) match {
          case Right(c) => OrcidStatus.Valid(c)
          case Left(_)  => OrcidStatus.Invalid(r)
        }
    }
}

/** arXiv identifier extraction (same grammar as the core work validator). */
object Arxiv {
  private val Modern = "^[0-9]{4}\\.[0-9]{4,5}(?:v[0-9]+)?$".r
  private val Old = "^[a-z]+(?:-[a-z]+)*(?:\\.[A-Z]{2})?/[0-9]{7}(?:v[0-9]+)?$".r
  private val Url = "(?i)^https?://(?:www\\.)?arxiv\\.org/abs/(.+)$".r

  /** The arXiv id in an `arxiv.org/abs/...` URL, if it is well formed. */
  def fromUrl(url: String): Option[String] =
    Option(url).map(_.trim).collect { case Url(id) => id }.filter(valid)

  def valid(id: String): Boolean = Modern.matches(id) || Old.matches(id)
}

/** DOI handling that separates the core canonical form from the `%` limit. */
object DoiResult {
  sealed trait R
  final case class Ok(canonical: String) extends R

  /** Core rejects a decoded `%`; keep the raw value as evidence. */
  final case class PercentRejected(raw: String) extends R
  final case class Invalid(raw: String, why: String) extends R

  def of(raw: String): R = Doi.canonical(raw) match {
    case Right(c) => Ok(c)
    case Left(v)  =>
      // A raw DOI with a literal '%' that core refuses: the ScholarChain '%' limit (Doi scaladoc).
      if (raw != null && raw.contains('%')) PercentRejected(raw)
      else Invalid(raw, v.message)
  }

  private def isAsciiWs(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

  /** True if every char is ASCII space, tab, LF or CR (the only chars core `Doi.canonical` strips).
    * Unlike `String.trim`, a NUL or other control char makes the value non-blank, so it reaches
    * core and is rejected there instead of being dropped silently.
    */
  def isAsciiBlank(s: String): Boolean = s.forall(isAsciiWs)

  /** Strips only leading and trailing ASCII space, tab, LF and CR (what core does anyway). */
  def stripAsciiWs(s: String): String = {
    val start = s.indexWhere(!isAsciiWs(_))
    if (start < 0) ""
    else s.substring(start, s.lastIndexWhere(!isAsciiWs(_)) + 1)
  }

  /** A DOI inside a DBLP/OpenAlex-style URL list: the first `https://doi.org/` link. */
  def isDoiUrl(s: String): Boolean =
    s != null && s.trim.toLowerCase(Locale.ROOT).matches("^(?:https?://(?:dx\\.)?doi\\.org/).+")
}

/** Exact-identifier keys and conflict detection (pure; used by the identifier join in Stage B).
  *
  * A key is `scheme:value`, never fuzzy. Schemes: `doi`, `arxiv`, `orcid`, `openalex`, `s2`, `ror`.
  */
object IdentifierKeys {
  val Schemes: Vector[String] = Vector("doi", "arxiv", "orcid", "openalex", "s2", "ror")

  /** Identifier keys of a work: its DOI, arXiv id and the namespaced source id. */
  def forWork(w: WorkRecord): Vector[String] =
    (w.doi.map("doi:" + _).toVector ++ w.arxivId.map("arxiv:" + _).toVector ++
      sourceKey(w)).distinct.sorted

  private def sourceKey(w: WorkRecord): Option[String] =
    w.source.id match {
      case "openalex" => Some("openalex:" + w.sourceRecordId.stripPrefix("https://openalex.org/"))
      case "semantic-scholar" => Some("s2:" + w.sourceRecordId)
      case _                  => None
    }

  /** Identifier keys of a mention: its ORCID and any `externalIds` (openalex, s2). */
  def forMention(m: AuthorMention): Vector[String] =
    (m.orcid.map("orcid:" + _).toVector ++ m.externalIds.toVector.collect {
      case ("openalex", v) => "openalex:" + v
      case ("s2", v)       => "s2:" + v
      case ("orcid", v)    => "orcid:" + v
    }).distinct.sorted

  /** Schemes on which two identifier sets disagree: both have the scheme, with no common value. */
  def conflictingSchemes(a: Seq[String], b: Seq[String]): Vector[String] = {
    def bySchemes(ks: Seq[String]): Map[String, Set[String]] =
      ks.groupBy(_.takeWhile(_ != ':')).view.mapValues(_.toSet).toMap
    val (ma, mb) = (bySchemes(a), bySchemes(b))
    (ma.keySet intersect mb.keySet).toVector.sorted.filter(s => (ma(s) intersect mb(s)).isEmpty)
  }
}
