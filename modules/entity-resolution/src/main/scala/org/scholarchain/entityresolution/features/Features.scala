package org.scholarchain.entityresolution.features

import org.scholarchain.core.{DecisionEvidence, FeatureStatus, ResolutionTask}
import org.scholarchain.entityresolution.ids.{IdComparison, IdRules, IdVerdict}
import org.scholarchain.entityresolution.model.{MentionView, ResolvableView, WorkView}
import org.scholarchain.entityresolution.norm.{NameParser, NameScript, Normalizer, ParsedName}

/** Shared helpers of the feature functions. */
private[entityresolution] object FeatureSupport {

  private val AffiliationStop = Set("of", "the", "and", "for", "in", "at", "de", "la", "du", "des")

  def sources(a: ResolvableView, b: ResolvableView): Vector[String] =
    Vector(a.sourceQualified, b.sourceQualified).distinct

  def present(name: String, v: Double, a: ResolvableView, b: ResolvableView): DecisionEvidence =
    DecisionEvidence.present(
      name,
      Similarity.round6(math.max(0.0, math.min(1.0, v))),
      sources(a, b)
    )

  def missing(
      name: String,
      reason: String,
      a: ResolvableView,
      b: ResolvableView
  ): DecisionEvidence =
    DecisionEvidence.missing(name, Some(reason), sources(a, b))

  /** Loose surname + first initial of a person name, or None for an unparseable or blank name. */
  def personKey(raw: String, dblp: Boolean): Option[String] =
    NameParser.parse(raw, dblp).toOption.filter(n => n.surname.nonEmpty).map { n =>
      n.compactCjk.getOrElse(
        n.surname + ":" + n.givenNames.headOption.flatMap(_.headOption).fold("")(_.toString)
      )
    }

  def personKeys(names: Vector[String], dblp: Boolean): Set[String] =
    names.flatMap(personKey(_, dblp)).toSet

  def affiliationTokens(s: String): Set[String] =
    Normalizer.tokens(s).filterNot(AffiliationStop.contains).toSet

  def yearDistance(a: Option[Int], b: Option[Int], window: Int): Option[Double] =
    for (x <- a; y <- b) yield math.max(0.0, 1.0 - math.abs(x - y).toDouble / math.max(1, window))

  def venueSimilarity(a: Option[String], b: Option[String]): Option[Double] =
    for (
      x <- a; y <- b; ta = Normalizer.tokens(x).toSet; tb = Normalizer.tokens(y).toSet
      if ta.nonEmpty && tb.nonEmpty
    )
      yield Similarity.jaccard(ta, tb)

  def titleSim(a: Option[String], b: Option[String]): Option[Double] =
    for {
      x <- a
      y <- b
      kx <- Normalizer.titleKey(x).toOption if kx.nonEmpty
      ky <- Normalizer.titleKey(y).toOption if ky.nonEmpty
    } yield Similarity.titleSimilarity(kx, ky)

  def citation(
      a: Option[Vector[String]],
      b: Option[Vector[String]]
  ): Option[Double] =
    for (x <- a if x.nonEmpty; y <- b if y.nonEmpty) yield Similarity.jaccard(x.toSet, y.toSet)

  def reliability(a: ResolvableView, b: ResolvableView, params: FeatureParams): Option[Double] =
    for (
      x <- params.sourceReliability.get(a.source.id); y <- params.sourceReliability.get(b.source.id)
    )
      yield math.min(x, y)

  def externalIds(
      task: ResolutionTask,
      a: ResolvableView,
      b: ResolvableView
  ): (DecisionEvidence, IdComparison) = {
    val c = IdRules.compare(task, a.ids, b.ids)
    val ev = c.verdict match {
      case IdVerdict.AGREE    => present("external.ids", 1.0, a, b)
      case IdVerdict.CONFLICT => present("external.ids", 0.0, a, b)
      case IdVerdict.NONE     =>
        if (c.weakAgreements.nonEmpty) present("external.ids", 0.5, a, b)
        else missing("external.ids", "no identifier kind present on both sides", a, b)
    }
    (ev, c)
  }
}

object ResearcherFeatures {
  import FeatureSupport.*

  /** The mention-level name comparison, also used by the deterministic rules. */
  def nameSimilarity(a: ParsedName, b: ParsedName, orderPenalty: Double): Option[Double] = {
    val x = a.looseFull
    val y = b.looseFull
    if (x.isEmpty || y.isEmpty) None
    else if (a.compactCjk.isDefined && b.compactCjk.isDefined)
      Some(if (x == y) 1.0 else Similarity.jaroWinkler(x, y))
    else {
      val inOrder = Similarity.jaroWinkler(x, y)
      val flipped = (a.surname +: a.givenNames).filter(_.nonEmpty).mkString(" ")
      val swapped =
        if (a.givenNames.nonEmpty && b.givenNames.nonEmpty)
          Similarity.jaroWinkler(flipped, y) * orderPenalty
        else 0.0
      Some(math.max(inOrder, swapped))
    }
  }

  /** Given-name agreement; None when it cannot be computed. */
  def initialsAgreement(a: ParsedName, b: ParsedName): Option[Double] =
    if (a.script == NameScript.CJK_SPACELESS || b.script == NameScript.CJK_SPACELESS) None
    else if (a.givenNames.isEmpty || b.givenNames.isEmpty) None
    else {
      val pairs = a.givenNames.zip(b.givenNames)
      // lengths and first characters are counted in code points, as in NameParser.givenIsInitialOnly
      def cps(t: String): Int = t.codePointCount(0, t.length)
      def first(t: String): Int = t.codePointAt(0)
      val kinds = pairs.map { (x, y) =>
        if (x == y && cps(x) > 1) 2
        else if (x.nonEmpty && y.nonEmpty && first(x) == first(y) && (cps(x) == 1 || cps(y) == 1))
          1
        else if (cps(x) > 1 && cps(y) > 1 && Similarity.jaroWinkler(x, y) >= 0.9) 2
        else 0
      }
      if (kinds.contains(0)) Some(0.0)
      else if (kinds.forall(_ == 2)) Some(1.0)
      else if (kinds.contains(2)) Some(0.75)
      else Some(0.5)
    }

  def sameWork(a: MentionView, b: MentionView): Boolean = a.workKey == b.workKey

  def coauthorKeys(m: MentionView): Set[String] =
    personKeys(m.coauthors, dblp = m.source == org.scholarchain.core.SourceType.DBLP)

  def sharedCoauthors(a: MentionView, b: MentionView): Int =
    coauthorKeys(a).intersect(coauthorKeys(b)).size

  def compute(a: MentionView, b: MentionView, params: FeatureParams): Vector[DecisionEvidence] = {
    val same = sameWork(a, b)
    val sharedReason = "same work: the shared work is not independent evidence"
    val name = nameSimilarity(a.name, b.name, params.orderPenalty)
    val ca = coauthorKeys(a)
    val cb = coauthorKeys(b)
    val aff =
      if (a.affiliations.isEmpty || b.affiliations.isEmpty) None
      else
        Some(
          (for (x <- a.affiliations; y <- b.affiliations)
            yield Similarity.jaccard(affiliationTokens(x), affiliationTokens(y))).max
        )
    val (ids, _) = externalIds(ResolutionTask.RESEARCHER_IDENTITY, a, b)
    Vector(
      name.fold(missing("name.similarity", "a name has no tokens", a, b))(
        present("name.similarity", _, a, b)
      ),
      if (a.name.exactFull.isEmpty || b.name.exactFull.isEmpty)
        missing("name.exact", "a name has no tokens", a, b)
      else present("name.exact", if (a.name.exactFull == b.name.exactFull) 1.0 else 0.0, a, b),
      initialsAgreement(a.name, b.name).fold(
        missing("name.initials", "a side has no given name (or a spaceless CJK name)", a, b)
      )(present("name.initials", _, a, b)),
      if (same) present("author.order", if (a.position == b.position) 1.0 else 0.0, a, b)
      else missing("author.order", "different works: positions are not comparable", a, b),
      if (same) missing("coauthor.overlap", sharedReason, a, b)
      else if (ca.isEmpty || cb.isEmpty)
        missing("coauthor.overlap", "a side has no coauthors", a, b)
      else present("coauthor.overlap", Similarity.jaccard(ca, cb), a, b),
      aff.fold(missing("affiliation.compatibility", "a side has no affiliation", a, b))(
        present("affiliation.compatibility", _, a, b)
      ),
      ids,
      if (same) missing("title.similarity", sharedReason, a, b)
      else
        titleSim(a.title, b.title).fold(missing("title.similarity", "a title is missing", a, b))(
          present("title.similarity", _, a, b)
        ),
      if (same) missing("year.distance", sharedReason, a, b)
      else
        yearDistance(a.year, b.year, params.yearWindow).fold(
          missing("year.distance", "a year is missing", a, b)
        )(present("year.distance", _, a, b)),
      if (same) missing("venue.similarity", sharedReason, a, b)
      else
        venueSimilarity(a.venue, b.venue)
          .fold(missing("venue.similarity", "a venue is missing", a, b))(
            present("venue.similarity", _, a, b)
          ),
      citation(a.citedWorkIds, b.citedWorkIds).fold(
        missing("citation.neighbourhood", "no citation data on both sides", a, b)
      )(present("citation.neighbourhood", _, a, b)),
      reliability(a, b, params).fold(missing("source.reliability", "unknown source", a, b))(
        present("source.reliability", _, a, b)
      )
    )
  }
}

object WorkFeatures {
  import FeatureSupport.*

  def authorKeys(w: WorkView): Set[String] =
    personKeys(w.authors, dblp = w.source == org.scholarchain.core.SourceType.DBLP)

  def compute(a: WorkView, b: WorkView, params: FeatureParams): Vector[DecisionEvidence] = {
    val ka = authorKeys(a)
    val kb = authorKeys(b)
    val (ids, _) = externalIds(ResolutionTask.WORK, a, b)
    Vector(
      titleSim(Some(a.title), Some(b.title))
        .fold(missing("title.similarity", "a title is missing", a, b))(
          present("title.similarity", _, a, b)
        ),
      yearDistance(a.year, b.year, params.yearWindow).fold(
        missing("year.distance", "a year is missing", a, b)
      )(present("year.distance", _, a, b)),
      venueSimilarity(a.venue, b.venue)
        .fold(missing("venue.similarity", "a venue is missing", a, b))(
          present("venue.similarity", _, a, b)
        ),
      if (ka.isEmpty || kb.isEmpty) missing("author.overlap", "a side has no authors", a, b)
      else present("author.overlap", Similarity.jaccard(ka, kb), a, b),
      if (a.authors.isEmpty || b.authors.isEmpty)
        missing("author.count", "a side has no authors", a, b)
      else present("author.count", if (a.authors.size == b.authors.size) 1.0 else 0.0, a, b),
      ids,
      citation(a.citedWorkIds, b.citedWorkIds).fold(
        missing("citation.neighbourhood", "no citation data on both sides", a, b)
      )(present("citation.neighbourhood", _, a, b)),
      reliability(a, b, params).fold(missing("source.reliability", "unknown source", a, b))(
        present("source.reliability", _, a, b)
      )
    )
  }
}

/** Policy-weighted score of a feature vector (see `README` for the formula). */
final case class ScoreResult(
    score: Double,
    weightedMean: Double,
    coverage: Double,
    presentWeight: Double,
    totalWeight: Double,
    missingFeatures: Vector[String]
)

object Scoring {
  import org.scholarchain.entityresolution.policy.TaskPolicy

  /** {{{
    * W        = sum of policy weights over all features with weight > 0
    * Wp       = sum of weights over the PRESENT features with weight > 0
    * mean     = sum(w * value over PRESENT) / Wp                (neutral when Wp = 0)
    * coverage = Wp / W
    * raw      = neutral + coverage * (mean - neutral)            missing evidence pulls toward neutral
    * shrink   = 1 - reliabilityShrink * (1 - source.reliability) (1 when the reliability is MISSING)
    * score    = round6(clamp(neutral + (raw - neutral) * shrink))
    * }}}
    * A MISSING feature never contributes 0 or 1: it only lowers the coverage.
    */
  def score(evidence: Vector[DecisionEvidence], policy: TaskPolicy): ScoreResult = {
    val weighted = policy.weights.filter(_._2 > 0)
    val total = weighted.values.sum
    val byName = evidence.map(e => e.feature -> e).toMap
    val presents = weighted.toVector.sortBy(_._1).flatMap { (n, w) =>
      byName.get(n).filter(_.status == FeatureStatus.PRESENT).flatMap(_.value).map(v => (n, w, v))
    }
    val wp = presents.map(_._2).sum
    val mean = if (wp == 0.0) policy.neutralScore else presents.map(p => p._2 * p._3).sum / wp
    val coverage = if (total == 0.0) 0.0 else wp / total
    val raw = policy.neutralScore + coverage * (mean - policy.neutralScore)
    val rel =
      byName.get("source.reliability").filter(_.status == FeatureStatus.PRESENT).flatMap(_.value)
    val shrink = rel.fold(1.0)(r => 1.0 - policy.reliabilityShrink * (1.0 - r))
    val s = policy.neutralScore + (raw - policy.neutralScore) * shrink
    ScoreResult(
      Similarity.round6(math.max(0.0, math.min(1.0, s))),
      Similarity.round6(mean),
      Similarity.round6(coverage),
      wp,
      total,
      evidence.filter(_.status == FeatureStatus.MISSING).map(_.feature).sorted
    )
  }
}
