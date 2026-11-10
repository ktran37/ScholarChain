package org.scholarchain.entityresolution.features

import org.scholarchain.entityresolution.policy.TaskPolicy

/** Feature definitions, version `features/1`.
  *
  * Every feature is emitted for every pair as a core `DecisionEvidence`, `PRESENT` with a value in
  * [0, 1] or `MISSING` with a reason and NO value. A missing feature is never 0 and never
  * agreement; the score treats it as absent evidence (see `Scoring`).
  *
  * RESEARCHER_IDENTITY (A, B are two author mentions)
  * {{{
  * name.similarity          best of Jaro-Winkler(loose full name A, B) in the given order and, if only
  *                          the swapped order matches better, that value times orderPenalty (a name-order
  *                          variant is weaker evidence than the same order). CJK compact names are
  *                          compared as strings.                      MISSING: a name has no tokens
  * name.exact               1 if the exact (diacritic-keeping) full names are equal, else 0
  * name.initials            1 all given names agree in full; 0.75 compatible with at least one full
  *                          agreement; 0.5 compatible by initials only; 0 an initial or full name
  *                          differs.                                  MISSING: a side has no given name
  * author.order             same work: 1 if the one-based positions are equal, else 0.
  *                          MISSING: different works (positions are not comparable)
  * coauthor.overlap         Jaccard of coauthor keys (loose surname + first initial) of the two
  *                          mentions. MISSING: same work (the shared work IS the overlap, H5) or a side
  *                          has no coauthors
  * affiliation.compatibility  best token-set Jaccard over the affiliation strings of the two mentions.
  *                          MISSING: a side has none
  * external.ids             1 authoritative agreement, 0 authoritative conflict, 0.5 weak agreement
  *                          only. MISSING: no common kind (IdRules.compare verdict NONE)
  * title.similarity         title similarity of the two mentions' works. MISSING: same work, or a title
  *                          is missing
  * year.distance            max(0, 1 - |dy| / yearWindow). MISSING: same work, or a year is missing
  * venue.similarity         token-set Jaccard of the loose venue names. MISSING: same work or a venue is
  *                          missing
  * citation.neighbourhood   Jaccard of the cited-work id sets. MISSING: a side has no citation data (the
  *                          current inputs carry none)
  * source.reliability       min of the two sources' policy reliabilities. MISSING: unknown source. It is
  *                          not agreement evidence; the score uses it only through reliabilityShrink
  * }}}
  *
  * WORK (A, B are two work records)
  * {{{
  * title.similarity         mean of title-token Jaccard and character-trigram Dice on the title keys
  * year.distance            as above
  * venue.similarity         as above
  * author.overlap           Jaccard of author keys (loose surname + first initial)
  * author.count             1 if the author counts are equal, else 0
  * external.ids             as above (DOI/arXiv/... agreement is decided before scoring; this feature
  *                          carries a weak repository URL agreement, 0.5, or an agreement/conflict)
  * citation.neighbourhood   as above
  * source.reliability       as above
  * }}}
  */
object FeatureDefs {
  val Version = "features/1"

  val ResearcherFeatures: Vector[String] = Vector(
    "name.similarity",
    "name.exact",
    "name.initials",
    "author.order",
    "coauthor.overlap",
    "affiliation.compatibility",
    "external.ids",
    "title.similarity",
    "year.distance",
    "venue.similarity",
    "citation.neighbourhood",
    "source.reliability"
  )

  val WorkFeatures: Vector[String] = Vector(
    "title.similarity",
    "year.distance",
    "venue.similarity",
    "author.overlap",
    "author.count",
    "external.ids",
    "citation.neighbourhood",
    "source.reliability"
  )
}

/** Policy-controlled parameters of the feature functions. */
final case class FeatureParams(
    yearWindow: Int,
    orderPenalty: Double,
    sourceReliability: Map[String, Double]
)

object FeatureParams {
  def from(p: TaskPolicy): FeatureParams =
    FeatureParams(p.param("yearWindow").toInt, p.param("orderPenalty"), p.sourceReliability)
}
