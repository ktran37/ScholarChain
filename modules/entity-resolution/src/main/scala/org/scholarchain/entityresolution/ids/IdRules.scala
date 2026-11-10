package org.scholarchain.entityresolution.ids

import java.util.Locale

import org.scholarchain.core.*

/** An identifier the source gave that failed syntax validation. Kept, never compared. */
final case class InvalidId(kind: IdentifierKind, raw: String, violation: Violation)

/** The exact identifiers of one record, split into valid (raw preserved in `ExactIdentifier.raw`)
  * and invalid. Validation is `ExactIdentifiers.parse`; nothing here rewrites a raw value.
  */
final case class IdentifierSet(valid: Vector[ExactIdentifier], invalid: Vector[InvalidId]) {

  /** Canonical strings of `kind` (version-free). */
  def canonicals(kind: IdentifierKind): Set[String] =
    valid.iterator.filter(_.kind == kind).map(_.canonical).toSet

  /** Authoritative kinds for which the record itself carries two different canonical values. */
  def selfConflictKinds: Vector[IdentifierKind] =
    IdentifierKind.values.toVector
      .filter(k =>
        IdRules.isAuthoritative(k) &&
          (if (k == IdentifierKind.DOI) IdRules.doiSelfInconsistent(canonicals(k))
           else canonicals(k).size > 1)
      )

  def isEmpty: Boolean = valid.isEmpty && invalid.isEmpty

  def ++(other: IdentifierSet): IdentifierSet =
    IdentifierSet((valid ++ other.valid).distinct, invalid ++ other.invalid)
}

object IdentifierSet {
  val empty: IdentifierSet = IdentifierSet(Vector.empty, Vector.empty)

  /** Parses every `(kind, raw)`; order of the input is kept, exact duplicates are removed. */
  def parse(raws: Seq[(IdentifierKind, String)]): IdentifierSet = {
    val parsed = raws.map { case (k, r) => (k, r, ExactIdentifiers.parse(k, r)) }
    IdentifierSet(
      parsed.collect { case (_, _, Right(x)) => x }.distinct.toVector,
      parsed.collect { case (k, r, Left(v)) => InvalidId(k, r, v) }.toVector
    )
  }
}

enum IdStrength { case AUTHORITATIVE, WEAK }

enum IdVerdict {

  /** At least one authoritative agreement and no conflict. */
  case AGREE

  /** Two different canonical values of one authoritative kind (or a self-inconsistent record). */
  case CONFLICT

  /** No authoritative evidence either way. */
  case NONE
}

final case class IdAgreement(kind: IdentifierKind, canonical: String)

/** @param selfInconsistent
  *   true when one record alone carries two different values of the kind
  */
final case class IdConflict(
    kind: IdentifierKind,
    left: Set[String],
    right: Set[String],
    selfInconsistent: Boolean
)

final case class IdComparison(
    verdict: IdVerdict,
    agreements: Vector[IdAgreement],
    conflicts: Vector[IdConflict],
    weakAgreements: Vector[IdAgreement]
)

/** Exact-identifier rules, version `id-rules/2` (the `Version` constant below is the authority).
  *
  * {{{
  * Namespaces   a task compares only identifiers of its own namespace (core IdentifierKind.namespace).
  *              RESEARCHER_IDENTITY: ORCID, OPENALEX_AUTHOR, SEMANTIC_SCHOLAR_AUTHOR.
  *              WORK: DOI, ARXIV, OPENALEX_WORK, SEMANTIC_SCHOLAR_PAPER, REPOSITORY_URL.
  *              A WORK identifier is never evidence for the researcher task (H5), and a researcher
  *              identifier is never evidence for the work task.
  * Strength     AUTHORITATIVE: ORCID, OPENALEX_AUTHOR, SEMANTIC_SCHOLAR_AUTHOR, DOI, ARXIV, OPENALEX_WORK,
  *              SEMANTIC_SCHOLAR_PAPER. WEAK: REPOSITORY_URL.
  * Agreement    two records agree on an authoritative kind when their canonical sets intersect.
  *              ARXIV: versions of one e-print agree (the canonical has no version).
  * Conflict     two records that both carry the kind and whose canonical sets are disjoint CONFLICT;
  *              a record that carries two different values of one authoritative kind is
  *              self-inconsistent and conflicts with everything on that kind. A conflict in any kind
  *              beats agreement in another kind. A conflict is never REJECTED, UNRESOLVED or merged.
  * DOI          (id-rules/2) a record may carry one arXiv-preprint DOI (`10.48550/arxiv.`) plus one
  *              publisher DOI: that is not self-inconsistent. Two non-preprint DOIs, or two different
  *              preprint DOIs, on one record are. Between records: a shared DOI agrees; a preprint DOI
  *              vs a publisher DOI gives no verdict on DOI (they fall to the bibliographic rules);
  *              two different publisher DOIs, or two different preprint DOIs, in the union of both
  *              records CONFLICT. CONFLICT on different publisher DOIs is an automated, conservative
  *              outcome, NOT a claim that the records are different works (for example proceedings
  *              and journal versions). The clusterer applies the same helper (`doiClash`).
  * Weak         REPOSITORY_URL agreement (comparison key: `weakRepoKey`) is recorded in
  *              `weakAgreements` and never gives AGREE or CONFLICT.
  * Invalid      identifiers that fail core syntax validation are never compared.
  * Missing      identifiers on one side only give no verdict (NONE).
  * }}}
  */
object IdRules {
  val Version = "id-rules/2"

  /** Registrant space of arXiv-minted DOIs (lower case, as in the canonical DOI). */
  val PreprintDoiPrefix = "10.48550/arxiv."

  /** DOI helper shared by pair rules, self-consistency and clustering (one definition, item 2 of
    * the 2026-11-06 human decisions). A set of canonical DOIs is self-inconsistent when it holds
    * more than one preprint DOI or more than one non-preprint DOI; one preprint DOI plus one
    * publisher DOI is legitimate (preprint and published version of one work).
    */
  def doiSelfInconsistent(dois: Set[String]): Boolean = {
    val (pre, pub) = dois.partition(_.startsWith(PreprintDoiPrefix))
    pre.size > 1 || pub.size > 1
  }

  /** Two DOI sets clash when their union is self-inconsistent. */
  def doiClash(x: Set[String], y: Set[String]): Boolean = doiSelfInconsistent(x ++ y)

  def isAuthoritative(kind: IdentifierKind): Boolean = kind != IdentifierKind.REPOSITORY_URL

  def strength(kind: IdentifierKind): IdStrength =
    if (isAuthoritative(kind)) IdStrength.AUTHORITATIVE else IdStrength.WEAK

  def kindsFor(task: ResolutionTask): Vector[IdentifierKind] =
    IdentifierKind.values.toVector.filter(_.namespace == task.namespace)

  /** Comparison-only key for repository URLs: lower-case host without `www.`, path without a
    * trailing slash and without a `.git` suffix, query and fragment dropped. The stored canonical
    * and raw values are never changed; path case is significant.
    */
  def weakRepoKey(canonicalUrl: String): String = {
    val noFrag = canonicalUrl.takeWhile(c => c != '#' && c != '?')
    val i = noFrag.indexOf("://")
    if (i < 0) noFrag
    else {
      val scheme = noFrag.substring(0, i).toLowerCase(Locale.ROOT)
      val rest = noFrag.substring(i + 3)
      val slash = rest.indexOf('/')
      val (host, path) =
        if (slash < 0) (rest, "") else (rest.substring(0, slash), rest.substring(slash))
      val h = host.toLowerCase(Locale.ROOT).stripPrefix("www.")
      val p = path.replaceAll("/+$", "").stripSuffix(".git")
      s"$scheme://$h$p"
    }
  }

  private def weakKeys(s: IdentifierSet): Set[String] =
    s.valid.iterator
      .filter(_.kind == IdentifierKind.REPOSITORY_URL)
      .map(x => weakRepoKey(x.canonical))
      .toSet

  def compare(task: ResolutionTask, left: IdentifierSet, right: IdentifierSet): IdComparison = {
    val agreements = Vector.newBuilder[IdAgreement]
    val conflicts = Vector.newBuilder[IdConflict]
    for (kind <- kindsFor(task) if isAuthoritative(kind)) {
      val l = left.canonicals(kind)
      val r = right.canonicals(kind)
      if (l.nonEmpty && r.nonEmpty) {
        val common = l.intersect(r)
        if (kind == IdentifierKind.DOI) {
          // one shared definition (doiSelfInconsistent / doiClash), also used by the clusterer
          val selfInconsistent = IdRules.doiSelfInconsistent(l) || IdRules.doiSelfInconsistent(r)
          if (selfInconsistent) conflicts += IdConflict(kind, l, r, selfInconsistent = true)
          else if (IdRules.doiClash(l, r))
            conflicts += IdConflict(kind, l, r, selfInconsistent = false)
          else common.toVector.sorted.foreach(c => agreements += IdAgreement(kind, c))
          // no common DOI and no clash: a preprint DOI vs a publisher DOI, no verdict on DOI
        } else {
          val selfInconsistent = l.size > 1 || r.size > 1
          if (selfInconsistent) conflicts += IdConflict(kind, l, r, selfInconsistent = true)
          else if (common.nonEmpty)
            common.toVector.sorted.foreach(c => agreements += IdAgreement(kind, c))
          else conflicts += IdConflict(kind, l, r, selfInconsistent = false)
        }
      }
    }
    val weak =
      if (task.namespace == IdentifierNamespace.WORK)
        (weakKeys(left) intersect weakKeys(right)).toVector.sorted
          .map(k => IdAgreement(IdentifierKind.REPOSITORY_URL, k))
      else Vector.empty
    val cs = conflicts.result()
    val as = agreements.result()
    val verdict =
      if (cs.nonEmpty) IdVerdict.CONFLICT
      else if (as.nonEmpty) IdVerdict.AGREE
      else IdVerdict.NONE
    IdComparison(verdict, as, cs, weak)
  }
}
