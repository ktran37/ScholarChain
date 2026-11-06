package org.scholarchain.core

import java.util.Locale

import ViolationCode.*

/** The one DOI canonicalizer. Every DOI that enters a work ID or a `WorkRecord.doi` goes through
  * it, so one DOI has one ID however a source writes it.
  *
  * {{{
  * canonical(raw) = lower_case_ROOT(percent_decode_once(strip_prefix(trim_ascii(raw))))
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
  *
  * Control and invisible characters: after decoding, any code point of Unicode category Cc
  * (including NUL, U+0001..U+001F, U+007F..U+009F) or Cf (U+00AD, U+200B..U+200D, U+2060, U+FEFF,
  * and the other format characters) is rejected with `MALFORMED_ID` (path `doi`). They are
  * invisible and would give unstable IDs. `IdFormat.isWorkId` uses `isCanonical`, so a `doi:` work
  * ID that carries one (for example `doi:10.1234/ab%00cd`) is rejected there as well.
  *
  * Edge trimming: only ASCII whitespace (U+0020, `\t`, `\n`, `\r`) is stripped at the start and end
  * of the raw value, before the prefix is stripped. `String.trim` is not used, because it strips
  * every char up to U+0020 and so silently dropped edge NUL, U+0001..U+001F and the like. Any other
  * leading or trailing control or format character is not stripped and is therefore rejected as
  * Cc/Cf. Edge `\t`, `\n`, `\r` count as ASCII whitespace and are stripped; the same characters
  * inside the value are Cc and rejected.
  *
  * Unicode separators: any code point of general category Zs, Zl or Zp (U+0020 and U+00A0, U+1680,
  * U+2000..U+200A, U+2028, U+2029, U+202F, U+205F, U+3000) anywhere in the value is rejected with
  * `MALFORMED_ID` (path `doi`), including at the edges after the ASCII trim and after
  * percent-decoding (`%C2%A0` is rejected). They are detected with `Character.getType` on code
  * points (not with regex `\s`, which is ASCII-only in Java), so visually identical DOIs cannot
  * yield different work IDs. `isCanonical` rejects them too, so `canonical` and `isCanonical` agree
  * and `canonical(canonical(x)) == canonical(x)`.
  *
  * COMPATIBILITY NOTE: this tightens what core accepts. A DOI that earlier versions accepted
  * because it contained NUL or another Cc/Cf character, or a Unicode separator such as NBSP, U+2028
  * or U+2029 inside the suffix, is now rejected; an edge control character that earlier versions
  * trimmed away (for example a trailing NUL) is now rejected instead of stripped. Work IDs earlier
  * derived from such DOIs are no longer produced. It concerns DOI values only; reader leniency for
  * numeric strings (human decision 3, `later-phase-notices.md`) is unchanged.
  */
object Doi {

  private val UrlPrefix = "(?i)^(?:https?://(?:dx\\.)?doi\\.org/|doi:)".r
  private val Shape = "^10\\.[0-9]{4,9}/[^\\s%]+$".r

  private def bad(message: String): Either[Violation, String] =
    Left(Violation(MALFORMED_ID, "doi", message))

  /** True if `s` has a code point of general category Cc (control: NUL, U+0001..U+001F, U+007F..
    * U+009F) or Cf (format: U+00AD, U+200B..U+200D, U+2060, U+FEFF and the rest of Cf). Checked on
    * the decoded text, so `%00`, `%0A`, `%7F` and `%C2%AD` are caught too.
    */
  private def hasInvisible(s: String): Boolean =
    s.codePoints().anyMatch { cp =>
      val t = Character.getType(cp)
      t == Character.CONTROL || t == Character.FORMAT
    }

  /** True if `s` has a code point of general category Zs, Zl or Zp (space, line, paragraph
    * separators). Uses `Character.getType` on code points; regex `\s` would miss non-ASCII ones.
    */
  private def hasSeparator(s: String): Boolean =
    s.codePoints().anyMatch { cp =>
      val t = Character.getType(cp)
      t == Character.SPACE_SEPARATOR || t == Character.LINE_SEPARATOR ||
      t == Character.PARAGRAPH_SEPARATOR
    }

  private def asciiWs(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

  /** Strips leading and trailing ASCII whitespace only (U+0020, tab, LF, CR). */
  private def trimAscii(s: String): String = {
    var start = 0
    var end = s.length
    while (start < end && asciiWs(s.charAt(start))) start += 1
    while (end > start && asciiWs(s.charAt(end - 1))) end -= 1
    s.substring(start, end)
  }

  private def shaped(s: String): Boolean =
    Shape.matches(s) && !hasInvisible(s) && !hasSeparator(s)

  def canonical(raw: String): Either[Violation, String] =
    if (raw == null) bad("is required")
    else {
      val stripped = UrlPrefix.replaceFirstIn(trimAscii(raw), "")
      Percent.decode(stripped) match {
        case None          => bad("contains a malformed percent-encoding")
        case Some(decoded) =>
          val lower = decoded.toLowerCase(Locale.ROOT)
          if (hasInvisible(decoded))
            bad("contains a control or invisible format character (Unicode Cc or Cf)")
          else if (hasSeparator(decoded))
            bad("contains a Unicode space, line or paragraph separator (Zs, Zl or Zp)")
          else if (shaped(lower)) Right(lower)
          else bad("is not a DOI: expected 10.<4-9 digits>/<suffix without whitespace or %>")
      }
    }

  /** True if `doi` is in canonical (decoded, lower-case, bare) form. */
  def isCanonical(doi: String): Boolean =
    doi != null && doi == doi.toLowerCase(Locale.ROOT) && shaped(doi)
}
