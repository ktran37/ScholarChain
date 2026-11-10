package org.scholarchain.core

import java.util.Locale
import java.util.regex.Pattern

import ViolationCode.*

/** Whether an exact identifier names a work or a researcher. The two namespaces never mix: a work
  * identifier is never evidence that two author mentions are the same person (Phase 5, H5).
  */
enum IdentifierNamespace {
  case WORK, RESEARCHER
}

/** The exact-identifier kinds the entity-resolution policy may compare. Wire value: the case name.
  *
  * @param scheme
  *   the prefix of `ExactIdentifier.qualified` (`doi:10.1234/x`); not the wire value
  *
  * REPOSITORY_URL is in the WORK namespace but is a WEAK work identifier: one repository can
  * implement several papers and one paper can name several repositories. Core only validates its
  * syntax; whether it counts as evidence is a policy decision of entity-resolution.
  */
enum IdentifierKind(val namespace: IdentifierNamespace, val scheme: String) {
  case DOI extends IdentifierKind(IdentifierNamespace.WORK, "doi")
  case ARXIV extends IdentifierKind(IdentifierNamespace.WORK, "arxiv")
  case ORCID extends IdentifierKind(IdentifierNamespace.RESEARCHER, "orcid")
  case OPENALEX_WORK extends IdentifierKind(IdentifierNamespace.WORK, "openalex-work")
  case OPENALEX_AUTHOR extends IdentifierKind(IdentifierNamespace.RESEARCHER, "openalex-author")
  case SEMANTIC_SCHOLAR_PAPER extends IdentifierKind(IdentifierNamespace.WORK, "s2paper")
  case SEMANTIC_SCHOLAR_AUTHOR extends IdentifierKind(IdentifierNamespace.RESEARCHER, "s2author")
  case REPOSITORY_URL extends IdentifierKind(IdentifierNamespace.WORK, "repo")
}

object IdentifierKind {
  given rw: ScholarPickler.ReadWriter[IdentifierKind] =
    ScholarPickler.enumRW("IdentifierKind", values.toSeq)(_.toString)
}

object IdentifierNamespace {
  given rw: ScholarPickler.ReadWriter[IdentifierNamespace] =
    ScholarPickler.enumRW("IdentifierNamespace", values.toSeq)(_.toString)
}

/** One syntactically valid exact identifier. `raw` is the value exactly as the source wrote it and
  * is never altered; `canonical` is the comparison key and `version` the split-off version, if any.
  * Two identifiers of the same `kind` are equivalent exactly when their `canonical` strings are
  * equal (version excluded); see `ExactIdentifiers` for the rules per kind.
  *
  * A valid identifier proves only syntax. It does not prove the identifier exists, and an exact
  * WORK identifier never establishes that two authors are the same person.
  *
  * @param version
  *   arXiv version number (`v2` is `Some(2)`); `None` for every other kind and for unversioned
  *   arXiv identifiers
  */
final case class ExactIdentifier(
    kind: IdentifierKind,
    raw: String,
    canonical: String,
    version: Option[Int] = None
) {

  /** `<scheme>:<canonical>`, for example `doi:10.1234/abc` or `orcid:0000-0002-1825-0097`. The
    * scheme is the kind's, so the work and researcher namespaces cannot collide.
    */
  def qualified: String = s"${kind.scheme}:$canonical"
}

object ExactIdentifier {
  given rw: ScholarPickler.ReadWriter[ExactIdentifier] = ScholarPickler.macroRW

  /** Re-parses `raw` and requires the stored `canonical` and `version` to match. */
  given validator: Validator[ExactIdentifier] = x =>
    if (x.kind == null || x.raw == null || x.canonical == null)
      Vector(Violation(MISSING_FIELD, "$", "kind, raw and canonical are required"))
    else
      ExactIdentifiers.parse(x.kind, x.raw) match {
        case Left(v)                                => Vector(v.copy(path = "raw"))
        case Right(p) if p.canonical != x.canonical =>
          Vector(
            Violation(INCONSISTENT_RECORD, "canonical", "does not equal the canonical form of raw")
          )
        case Right(p) if p.version != x.version =>
          Vector(Violation(INCONSISTENT_RECORD, "version", "does not equal the version of raw"))
        case Right(_) => Vector.empty
      }
}

/** Syntax validation and equivalence keys for exact identifiers. The raw value is always preserved
  * by the caller (`ExactIdentifier.raw`); nothing here rewrites a stored value.
  *
  * Equivalence rules (two values of one kind are the same identifier iff their canonical strings
  * are equal):
  * {{{
  * DOI                     Doi.canonical (the one DOI rule: prefix, percent-decoding once, lower case)
  * ARXIV                   optional prefix  arXiv:  or  http(s)://arxiv.org/abs/  (/pdf/ with optional .pdf)
  *                         id = YYMM.NNNN[N] (MM 01..12) or archive[.XX]/NNNNNNN, optional vN (N >= 1,
  *                         no leading zero). canonical = id WITHOUT the version; version is separate, so
  *                         2101.00001v1 and 2101.00001v2 share a canonical (versions of one e-print) and
  *                         differ in `version`. The 10.48550/arXiv.* DOI is a DOI, not equated to this.
  * ORCID                   StableIds.canonicalOrcid (bare NNNN-NNNN-NNNN-NNNX, check digit, upper X)
  * OPENALEX_WORK           optional http(s)://openalex.org/ prefix, then W<1..15 digits>
  * OPENALEX_AUTHOR         the same with A. Upper-case letter required; leading zeros are kept (W0123 and
  *                         W123 are NOT equated). A W value given as an author (and vice versa) is rejected.
  * SEMANTIC_SCHOLAR_PAPER  40 hex characters (the paper sha), lower-cased. CorpusId, "DOI:..." and
  *                         "ARXIV:..." forms are not accepted: use the kind they name.
  * SEMANTIC_SCHOLAR_AUTHOR 1..15 digits, leading zeros kept
  * REPOSITORY_URL          http or https URL. NON-DESTRUCTIVE: only ASCII edge whitespace is trimmed and
  *                         the scheme and host are lower-cased (both case-insensitive by RFC 3986).
  *                         Path, query, fragment, port, percent-encoding, a trailing slash, a .git
  *                         suffix and a www. prefix are all kept, so https://github.com/a/b and
  *                         https://github.com/a/b.git and https://github.com/a/b/ are three different
  *                         canonicals. Equating them is a policy decision for entity-resolution, which
  *                         can compare the preserved raw values. User info (credentials) in the URL is
  *                         rejected, as are whitespace, control, format and separator characters.
  * }}}
  * Every parse returns `MALFORMED_ID` (path `identifier`) for invalid input; none throws.
  */
object ExactIdentifiers {

  private val MaxUrlLength = 2048
  private val OpenAlexPrefix = Pattern.compile("^(?i:https?://openalex\\.org/)")
  private val OpenAlexWorkRe = Pattern.compile("^W[0-9]{1,15}$")
  private val OpenAlexAuthorRe = Pattern.compile("^A[0-9]{1,15}$")
  private val S2PaperRe = Pattern.compile("^[0-9a-fA-F]{40}$")
  private val S2AuthorRe = Pattern.compile("^[0-9]{1,15}$")
  private val ArxivPrefix = Pattern.compile("^(?i:arxiv:|https?://arxiv\\.org/(?:abs|pdf)/)")
  private val ArxivNew =
    Pattern.compile("^([0-9]{2}(0[1-9]|1[0-2])\\.[0-9]{4,5})(?:v([1-9][0-9]{0,3}))?$")
  private val ArxivOld =
    Pattern.compile("^([a-z]+(?:-[a-z]+)*(?:\\.[A-Z]{2})?/[0-9]{7})(?:v([1-9][0-9]{0,3}))?$")
  private val UrlRe = Pattern.compile("^(?i:(https?))://([^/?#\\s@]+)((?:[/?#][^\\s]*)?)$")
  private val HostRe =
    Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::[0-9]{1,5})?$")

  private def bad[A](message: String): Either[Violation, A] =
    Left(Violation(MALFORMED_ID, "identifier", message))

  private def asciiWs(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

  private def trimAscii(s: String): String = {
    var start = 0
    var end = s.length
    while (start < end && asciiWs(s.charAt(start))) start += 1
    while (end > start && asciiWs(s.charAt(end - 1))) end -= 1
    s.substring(start, end)
  }

  private def hasInvisibleOrSeparator(s: String): Boolean =
    s.codePoints().anyMatch { cp =>
      Character.getType(cp) match {
        case Character.CONTROL | Character.FORMAT | Character.SPACE_SEPARATOR |
            Character.LINE_SEPARATOR | Character.PARAGRAPH_SEPARATOR | Character.SURROGATE |
            Character.UNASSIGNED =>
          true
        case _ => false
      }
    }

  private def ok(kind: IdentifierKind, raw: String, canonical: String, v: Option[Int] = None) =
    Right(ExactIdentifier(kind, raw, canonical, v))

  /** The identifier of `kind` in `raw`, with `raw` preserved, or a `MALFORMED_ID` violation. */
  def parse(kind: IdentifierKind, raw: String): Either[Violation, ExactIdentifier] =
    if (kind == null) Left(Violation(MISSING_FIELD, "kind", "is required"))
    else if (raw == null) bad("is required")
    else
      kind match {
        case IdentifierKind.DOI =>
          Doi.canonical(raw).left.map(_.copy(path = "identifier")).flatMap(ok(kind, raw, _))
        case IdentifierKind.ORCID =>
          if (hasInvisibleOrSeparator(trimAscii(raw)))
            bad("is not a valid ORCID iD")
          else
            StableIds
              .canonicalOrcid(raw)
              .left
              .map(_.copy(path = "identifier"))
              .flatMap(ok(kind, raw, _))
        case IdentifierKind.OPENALEX_WORK =>
          openAlex(kind, raw, OpenAlexWorkRe, "an OpenAlex work ID (W and digits)")
        case IdentifierKind.OPENALEX_AUTHOR =>
          openAlex(kind, raw, OpenAlexAuthorRe, "an OpenAlex author ID (A and digits)")
        case IdentifierKind.SEMANTIC_SCHOLAR_PAPER =>
          val s = trimAscii(raw)
          if (S2PaperRe.matcher(s).matches()) ok(kind, raw, s.toLowerCase(Locale.ROOT))
          else bad("is not a Semantic Scholar paper ID (40 hex characters)")
        case IdentifierKind.SEMANTIC_SCHOLAR_AUTHOR =>
          val s = trimAscii(raw)
          if (S2AuthorRe.matcher(s).matches()) ok(kind, raw, s)
          else bad("is not a Semantic Scholar author ID (1 to 15 digits)")
        case IdentifierKind.ARXIV          => arxiv(raw)
        case IdentifierKind.REPOSITORY_URL => repositoryUrl(raw)
      }

  private def openAlex(
      kind: IdentifierKind,
      raw: String,
      re: Pattern,
      what: String
  ): Either[Violation, ExactIdentifier] = {
    val bare = OpenAlexPrefix.matcher(trimAscii(raw)).replaceFirst("")
    if (re.matcher(bare).matches()) ok(kind, raw, bare) else bad(s"is not $what")
  }

  private def arxiv(raw: String): Either[Violation, ExactIdentifier] = {
    val kind = IdentifierKind.ARXIV
    val stripped = ArxivPrefix.matcher(trimAscii(raw)).replaceFirst("").stripSuffix(".pdf")
    val nw = ArxivNew.matcher(stripped)
    val old = ArxivOld.matcher(stripped)
    if (nw.matches())
      ok(kind, raw, nw.group(1), Option(nw.group(3)).map(_.toInt))
    else if (old.matches())
      ok(kind, raw, old.group(1), Option(old.group(2)).map(_.toInt))
    else bad("is not an arXiv identifier (YYMM.NNNN[N] or archive/NNNNNNN, optional vN)")
  }

  private def repositoryUrl(raw: String): Either[Violation, ExactIdentifier] = {
    val kind = IdentifierKind.REPOSITORY_URL
    val s = trimAscii(raw)
    if (s.length > MaxUrlLength) bad(s"must not exceed $MaxUrlLength characters")
    else if (hasInvisibleOrSeparator(s))
      bad("contains whitespace, a control, format or separator character")
    else {
      val m = UrlRe.matcher(s)
      if (!m.matches())
        bad("is not an http or https URL with a host and without user info")
      else if (!HostRe.matcher(m.group(2)).matches()) bad("has an invalid host")
      else
        ok(
          kind,
          raw,
          m.group(1).toLowerCase(Locale.ROOT) + "://" + m.group(2).toLowerCase(Locale.ROOT) +
            m.group(3)
        )
    }
  }
}
