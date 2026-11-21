package org.scholarchain.core

import java.util.regex.Pattern

/** Formats of every stable ID. The predicates here are the single definition of "malformed ID";
  * `StableIds` builds only values that pass them, and record validators use them. All formats are
  * ASCII only.
  *
  * {{{
  * namespaced   <ns>:<value>      ns = [a-z][a-z0-9-]{0,31}; value = 1..512 chars of
  *                                [A-Za-z0-9._~:/()<>;+@=*'&!$-] or %XX (XX upper-case hex)
  * work         namespaced; doi values are canonical DOIs; openalex values are W<digits>;
  *              scw-v1 values are 32 hex; not a namespace of another kind (see below)
  * researcher   orcid:NNNN-NNNN-NNNN-NNNX (check digit valid) | openalex:A<digits>
  *              | s2author:<digits> | scid-v1:<32 hex>
  * venue        venue-v1:<32 hex> | openalex:S<digits> | <name>-venue:<value>
  * institution  institution-v1:<32 hex> | ror:<9-char ROR ID, valid checksum>
  *              | openalex:I<digits> | <name>-institution:<value>
  * topic        topic-v1:<32 hex> | openalex:T<digits>
  *              | openalex:subfields/<digits> | openalex:fields/<digits>
  *              | openalex:domains/<digits> | <name>-topic:<value>
  * mention      am-v1:<32 hex>          coauthor edge  coedge-v1:<32 hex>
  * match candidate  mc-v1:<32 hex>     resolution decision  rd-v1:<32 hex>
  * canonical link   cl-v1:<32 hex>
  * component    comp-v1:<32 hex>        community      comm-v1:<32 hex>
  * path evidence  path-v1:<32 hex>      semantic summary  sum-v1:<32 hex>
  * graph edge   ge-v1:<32 hex>          chunk/profile  chunk-v1:<32 hex>
  * evidence     ev-<type slug>-<32 hex> bundle         eb-<32 hex>
  * run          run-<32 hex>            query          qry-<8..64 alphanumeric>
  * claim        claim-<positive integer without leading zero>
  * evidence lookup key  el-<32 hex>     (the `lookupKey` of the `EvidenceLookup` table)
  * }}}
  *
  * There is no single "entity ID" predicate: a venue, institution and topic each have their own
  * (`isVenueId`, `isInstitutionId`, `isTopicId`), so a caller cannot accept a foreign kind by using
  * a union.
  *
  * OPEN QUESTION (OpenAlex identifiers with no grammar here, decided out of scope for now):
  * concepts (`C<digits>`, and the bare numbers in `x_concepts`), keywords (`keywords/<slug>`), and
  * publishers (`P<digits>`). They are rejected as work, venue, institution, topic, and researcher
  * IDs alike. Modelling any of them is a future decision and a grammar change.
  *
  * ROR canonical-form policy (https://ror.readme.io/docs/identifier): a core institution ID is
  * exactly `ror:<9 lower-case characters>` with a valid checksum. URL forms (`https://ror.org/...`,
  * `ror.org/...`), bare 9-character forms and upper-case input are NOT accepted here. Ingestion
  * producers (hadoop, entity-resolution, dataset parsers) must normalise them BEFORE building the
  * ID, and keep the raw identifier in provenance. Observed dataset schemas under `datasets/` are
  * not rewritten. Core deliberately offers no normalisation function. Public validation is
  * `isInstitutionId` / `isNodeId`, which enforce both the shape regex and the checksum.
  */
object IdFormat {

  private val MaxIdLength = 560

  private val Hex32 = "[0-9a-f]{32}"
  private val NamespaceRe = Pattern.compile("^[a-z][a-z0-9-]{0,31}$")
  private val ValueRe = Pattern.compile("^(?:[A-Za-z0-9._~:/()<>;+@=*'&!$-]|%[0-9A-F]{2}){1,512}$")
  private val OrcidRe = Pattern.compile("^[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]$")
  private val OpenAlexAuthorRe = Pattern.compile("^A[0-9]{1,15}$")
  private val OpenAlexWorkRe = Pattern.compile("^W[0-9]{1,15}$")
  private val S2AuthorRe = Pattern.compile("^[0-9]{1,15}$")
  private val Hex32Re = Pattern.compile(s"^$Hex32$$")
  private val TextHashRe = Pattern.compile("^sha256:[0-9a-f]{64}$")
  private val EvidenceRe = Pattern.compile(s"^ev-[a-z]+(?:-[a-z]+)*-$Hex32$$")
  private val QueryRe = Pattern.compile("^qry-[0-9A-Za-z]{8,64}$")
  private val ClaimRe = Pattern.compile("^claim-[1-9][0-9]{0,8}$")
  private val OpenAlexVenueRe = Pattern.compile("^S[0-9]{1,15}$")
  private val OpenAlexInstitutionRe = Pattern.compile("^I[0-9]{1,15}$")
  private val OpenAlexTopicRe =
    Pattern.compile("^(?:T[0-9]{1,15}|(?:subfields|fields|domains)/[0-9]{1,15})$")
  // The documentation's regex has a literal `|` inside the brackets (a documentation typo); it is
  // deliberately not accepted here.
  private val RorRe = Pattern.compile("^0[a-hj-km-np-tv-z0-9]{6}[0-9]{2}$")
  private val CrockfordLower = "0123456789abcdefghjkmnpqrstvwxyz"

  /** A namespace `<name>-venue`, `<name>-institution` or `<name>-topic` names the kind it ends in
    * (for example `dblp-venue`). Such a namespace is never a work namespace.
    */
  private def qualified(ns: String, suffix: String): Boolean =
    ns.length > suffix.length && ns.endsWith(suffix)

  private def kindQualified(ns: String): Boolean =
    qualified(ns, "-venue") || qualified(ns, "-institution") || qualified(ns, "-topic")

  /** Namespaces whose values have a fixed shape or identify something other than a work. */
  private val ReservedWorkNamespaces: Set[String] = Set(
    "orcid",
    "ror",
    "s2author",
    "scid-v1",
    "am-v1",
    "coedge-v1",
    "mc-v1",
    "ge-v1",
    "chunk-v1",
    "venue-v1",
    "institution-v1",
    "topic-v1",
    "rd-v1",
    "cl-v1",
    "snapshot",
    "comp-v1",
    "comm-v1",
    "path-v1",
    "sum-v1"
  )

  /** Synthetic entity namespaces: value is 32 hex. */
  private val HashedNamespaces: Set[String] =
    Set("scid-v1", "scw-v1", "am-v1", "coedge-v1", "mc-v1", "ge-v1", "chunk-v1") ++ Set(
      "venue-v1",
      "institution-v1",
      "topic-v1",
      "rd-v1",
      "cl-v1"
    ) ++ Set("comp-v1", "comm-v1", "path-v1", "sum-v1")

  private def matches(p: Pattern, s: String): Boolean = p.matcher(s).matches()

  /** Splits `ns:value` at the first colon; both parts must be valid. */
  private def split(id: String): Option[(String, String)] =
    if (id == null || id.length > MaxIdLength) None
    else {
      val i = id.indexOf(':')
      if (i <= 0) None
      else {
        val ns = id.substring(0, i)
        val value = id.substring(i + 1)
        if (
          matches(NamespaceRe, ns) && matches(ValueRe, value) &&
          (!value.contains('%') || Percent.isCanonical(value))
        ) Some((ns, value))
        else None
      }
    }

  private def hashed(prefix: String, id: String): Boolean =
    split(id).exists((ns, v) => ns == prefix && matches(Hex32Re, v))

  /** `<ns>:<value>` in the shared ID grammar, with the fixed shape of hashed namespaces enforced.
    */
  def isNamespacedId(id: String): Boolean =
    split(id).exists((ns, v) => !HashedNamespaces.contains(ns) || matches(Hex32Re, v))

  def isWorkId(id: String): Boolean =
    split(id).exists { (ns, v) =>
      if (ns == "scw-v1") matches(Hex32Re, v)
      else if (ns == "openalex") matches(OpenAlexWorkRe, v)
      else if (ns == "doi") Percent.decode(v).exists(Doi.isCanonical)
      else
        !ReservedWorkNamespaces.contains(ns) && !HashedNamespaces.contains(ns) &&
        !kindQualified(ns)
    }

  def isResearcherId(id: String): Boolean =
    split(id).exists { (ns, v) =>
      ns match {
        case "orcid"    => matches(OrcidRe, v) && orcidCheckDigitOk(v)
        case "openalex" => matches(OpenAlexAuthorRe, v)
        case "s2author" => matches(S2AuthorRe, v)
        case "scid-v1"  => matches(Hex32Re, v)
        case _          => false
      }
    }

  /** A bare OpenAlex author key (`A` and digits), as stored in `externalIds`. */
  def isBareOpenAlexAuthor(key: String): Boolean = key != null && matches(OpenAlexAuthorRe, key)

  def isMentionId(id: String): Boolean = hashed("am-v1", id)
  def isCoauthorEdgeId(id: String): Boolean = hashed("coedge-v1", id)
  def isMatchCandidateId(id: String): Boolean = hashed("mc-v1", id)
  def isResolutionDecisionId(id: String): Boolean = hashed("rd-v1", id)
  def isCanonicalLinkId(id: String): Boolean = hashed("cl-v1", id)
  def isGraphEdgeId(id: String): Boolean = hashed("ge-v1", id)
  def isChunkId(id: String): Boolean = hashed("chunk-v1", id)

  /** Phase 6 analytics IDs (see `StableIds.componentId`, `communityId`, `pathEvidenceId`,
    * `semanticSummaryId`). Their namespaces are reserved, so none of them is a work ID.
    */
  def isComponentId(id: String): Boolean = hashed("comp-v1", id)
  def isCommunityId(id: String): Boolean = hashed("comm-v1", id)
  def isPathEvidenceId(id: String): Boolean = hashed("path-v1", id)
  def isSemanticSummaryId(id: String): Boolean = hashed("sum-v1", id)

  /** Venue IDs: `venue-v1:<32 hex>`, `openalex:S<digits>`, or `<name>-venue:<value>`. */
  def isVenueId(id: String): Boolean =
    split(id).exists { (ns, v) =>
      ns match {
        case "venue-v1" => matches(Hex32Re, v)
        case "openalex" => matches(OpenAlexVenueRe, v)
        case _          => qualified(ns, "-venue")
      }
    }

  /** Institution IDs: `institution-v1:<32 hex>`, `ror:<9 chars of a valid ROR ID>`,
    * `openalex:I<digits>`, or `<name>-institution:<value>`. A ROR value is lower case, starts with
    * `0`, has 6 Crockford base32 characters, then 2 checksum digits (see `rorChecksumOk`).
    */
  def isInstitutionId(id: String): Boolean =
    split(id).exists { (ns, v) =>
      ns match {
        case "institution-v1" => matches(Hex32Re, v)
        case "ror"            => matches(RorRe, v) && rorChecksumOk(v)
        case "openalex"       => matches(OpenAlexInstitutionRe, v)
        case _                => qualified(ns, "-institution")
      }
    }

  /** Topic IDs: `topic-v1:<32 hex>`, `openalex:T<digits>`, an OpenAlex topic hierarchy level
    * (`openalex:subfields/<digits>`, `openalex:fields/<digits>`, `openalex:domains/<digits>`), or
    * `<name>-topic:<value>`.
    */
  def isTopicId(id: String): Boolean =
    split(id).exists { (ns, v) =>
      ns match {
        case "topic-v1" => matches(Hex32Re, v)
        case "openalex" => matches(OpenAlexTopicRe, v)
        case _          => qualified(ns, "-topic")
      }
    }

  def isSnapshotId(id: String): Boolean = split(id).exists((ns, _) => ns == "snapshot")

  def isEvidenceId(id: String): Boolean =
    id != null && id.length <= MaxIdLength && matches(EvidenceRe, id)

  /** The type slug inside an evidence ID (`text-chunk` in `ev-text-chunk-<hash>`). */
  def evidenceSlug(id: String): Option[String] =
    if (isEvidenceId(id)) Some(id.substring(3, id.length - 33)) else None

  def isBundleId(id: String): Boolean = prefixedHex("eb-", id)
  def isRunId(id: String): Boolean = prefixedHex("run-", id)

  /** `el-` plus 32 lowercase hex: the `lookupKey` of the shared `EvidenceLookup` table
    * (`StableIds.evidenceLookupKey`, P15-WO-11).
    */
  def isEvidenceLookupKey(id: String): Boolean = prefixedHex("el-", id)
  def isQueryId(id: String): Boolean = id != null && matches(QueryRe, id)
  def isClaimId(id: String): Boolean = id != null && matches(ClaimRe, id)

  /** `sha256:` plus 64 lowercase hex characters. */
  def isTextHash(s: String): Boolean = s != null && matches(TextHashRe, s)

  /** The ID format required for a graph node of the given type. */
  def isNodeId(nodeType: GraphNodeType, id: String): Boolean = nodeType match {
    case GraphNodeType.Researcher      => isResearcherId(id)
    case GraphNodeType.AuthorMention   => isMentionId(id)
    case GraphNodeType.Work            => isWorkId(id)
    case GraphNodeType.TextChunk       => isChunkId(id)
    case GraphNodeType.DatasetSnapshot => isSnapshotId(id)
    case GraphNodeType.Venue           => isVenueId(id)
    case GraphNodeType.Institution     => isInstitutionId(id)
    case GraphNodeType.Topic           => isTopicId(id)
  }

  /** True if the ID is well formed for at least one node type (for example a path element). */
  def isAnyNodeId(id: String): Boolean = GraphNodeType.values.exists(isNodeId(_, id))

  /** ISO 7064 mod 11-2 check digit of an ORCID in `NNNN-NNNN-NNNN-NNNX` form. */
  def orcidCheckDigitOk(orcid: String): Boolean = {
    val digits = orcid.replace("-", "")
    if (digits.length != 16) false
    else {
      val total = digits.take(15).foldLeft(0)((acc, c) => (acc + (c - '0')) * 2)
      val result = (12 - total % 11) % 11
      val expected = if (result == 10) 'X' else ('0' + result).toChar
      digits.last == expected
    }
  }

  /** The two checksum digits of a ROR unique string, from its 6 body characters (lower-case
    * Crockford base32, alphabet `0123456789abcdefghjkmnpqrstvwxyz`): N is the numeric value of the
    * body and the checksum is `98 - ((N * 100) mod 97)`, zero-padded to 2 digits (always 02..98).
    * None if the body is not 6 characters of that alphabet.
    *
    * Sources: structure, alphabet and example (`02mhbdp94`) are from
    * https://ror.readme.io/docs/identifier. That page states the checksum follows ISO/IEC 7064 but
    * does not spell out the formula; the formula comes from ROR's own generator, `generaterorid.py`
    * in https://github.com/ror-community/ror-api (rorapi/management/commands/generaterorid.py, at
    * commit bd040a0d2558a478c06a89118a29eeb9b6142710), not from the prose docs.
    *
    * Worked example: `2mhbdp` is N = 88649142; 88649142 * 100 mod 97 = 4; 98 - 4 = 94.
    */
  private[core] def rorChecksum(body: String): Option[String] =
    if (body == null || body.length != 6) None
    else {
      val digits = body.map(c => CrockfordLower.indexOf(c.toInt))
      if (digits.contains(-1)) None
      else {
        val n = digits.foldLeft(0L)((acc, d) => acc * 32 + d)
        Some("%02d".formatLocal(java.util.Locale.ROOT, 98 - ((n * 100) % 97).toInt))
      }
    }

  /** True if `value` (the 9 characters after `ror:`) ends in the correct checksum. The caller has
    * already matched the shape; this is also safe on any input.
    */
  private[core] def rorChecksumOk(value: String): Boolean =
    if (value == null || value.length != 9) false
    else rorChecksum(value.substring(1, 7)).contains(value.substring(7))

  private def prefixedHex(prefix: String, id: String): Boolean =
    id != null && id.length == prefix.length + 32 && id.startsWith(prefix) &&
      matches(Hex32Re, id.substring(prefix.length))
}
