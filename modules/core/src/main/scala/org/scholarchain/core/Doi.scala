package org.scholarchain.core

import java.util.Locale

import ViolationCode.*

/** The one DOI canonicalizer. Every DOI that enters a work ID or a `WorkRecord.doi` goes through
  * it, so one DOI has one ID however a source writes it.
  *
  * {{{
  * canonical(raw) = lower_case_ROOT(percent_decode_once(strip_prefix(trim(raw))))
  *   strip_prefix: removes exactly one of  http:// or https://  followed by  doi.org/  or
  *                 dx.doi.org/,  or the scheme  doi:  (any case)
  *   shape:        10.<4 to 9 digits>/<one or more characters, none of them whitespace or %>
  * }}}
  *
  * The `doi:` scheme is accepted because OpenAlex writes alias DOIs that way (for example
  * `locations[].id` in its works records). It is stripped once: `doi:doi:10.1234/x` and
  * `doi:https://doi.org/10.1234/x` are rejected. The output is always the one bare canonical DOI,
  * and `IdFormat.isWorkId` still accepts only the canonical ID `doi:<bare doi>`.
  *
  * A DOI whose decoded form still contains `%` is rejected. LIMITATION, not a universal DOI rule:
  * this is a deliberate ScholarChain canonicalisation limit, chosen so that percent-encoding is
  * unambiguous (decode once, then require no `%`). The canonical form is then free of percent
  * signs, so decoding is never applied twice by mistake and `canonical(canonical(x)) ==
  * canonical(x)`. The DOI syntax itself allows `%` in a suffix, so some valid real-world DOIs are
  * rejected here. This object is not a general DOI validator: producers must handle such records
  * (keep the raw DOI in provenance and fall back to another identifier). How often this occurs in
  * DBLP or Crossref has not been measured. `isCanonical` checks a decoded form without decoding.
  * Lower-casing uses `Locale.ROOT`, so the result never depends on the default locale.
  */
object Doi {

  private val UrlPrefix = "(?i)^(?:https?://(?:dx\\.)?doi\\.org/|doi:)".r
  private val Shape = "^10\\.[0-9]{4,9}/[^\\s%]+$".r

  private def bad(message: String): Either[Violation, String] =
    Left(Violation(MALFORMED_ID, "doi", message))

  def canonical(raw: String): Either[Violation, String] =
    if (raw == null) bad("is required")
    else {
      val stripped = UrlPrefix.replaceFirstIn(raw.trim, "")
      Percent.decode(stripped) match {
        case None          => bad("contains a malformed percent-encoding")
        case Some(decoded) =>
          val lower = decoded.toLowerCase(Locale.ROOT)
          if (Shape.matches(lower)) Right(lower)
          else bad("is not a DOI: expected 10.<4-9 digits>/<suffix without whitespace or %>")
      }
    }

  /** True if `doi` is in canonical (decoded, lower-case, bare) form. */
  def isCanonical(doi: String): Boolean =
    doi != null && doi == doi.toLowerCase(Locale.ROOT) && Shape.matches(doi)
}
