package org.scholarchain.entityresolution.review

import scala.collection.mutable

import org.scholarchain.core.Hashing

enum Task {
  case RESEARCHER_IDENTITY, WORK_RESOLUTION
}

/** One side of a candidate pair. `ref` is the source-qualified, stable reference. */
final case class Side(
    ref: String,
    json: ujson.Obj,
    groupKeys: Vector[String],
    synthetic: Boolean
)

/** An agent suggestion. It is NOT a label, never enters the label file, and is marked unreviewed.
  */
final case class Suggestion(value: String, basis: String)

final case class ReviewPair(
    pairId: String,
    task: Task,
    a: Side,
    b: Side,
    categories: Vector[String],
    rules: Vector[String],
    evidence: Vector[String],
    features: ujson.Obj,
    suggestion: Option[Suggestion]
) {
  def synthetic: Boolean = a.synthetic || b.synthetic
  def groupKeys: Vector[String] = (a.groupKeys ++ b.groupKeys).distinct
}

object ReviewPair {
  val IdTag = "review-pair/v1"
  def idOf(task: Task, refA: String, refB: String): String =
    "pair-" + Hashing.hash32(IdTag, task.toString, refA, refB)
}

/** Generates review candidates from source records. It decides nothing: every candidate is a
  * question for the human. Rule version `review-queue-rules/2`.
  *
  * Pair generation rules (each documented in the module README):
  *   - `R1_SAME_WORK_SAME_POSITION`: two source records with the same canonical DOI, authors at the
  *     same one-based position.
  *   - `R1B_SAME_WORK_NAME_AT_OTHER_POSITION`: same DOI, a name that matches at a different
  *     position.
  *   - `R2_CROSS_WORK_SURNAME_BLOCK`: representative-source mentions of different works that share
  *     a folded surname and whose names are not plainly different.
  *   - `R3_CROSS_WORK_SAME_ORCID`, `R4_CROSS_WORK_SAME_OPENALEX_AUTHOR_ID`: authoritative-looking
  *     IDs.
  *   - `R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN` (rule version 2): the classic identity hard
  *     negative. Same folded surname, different work keys, incompatible given names on both sides
  *     (`NameRelation.DIFFERENT`), NO shared ORCID and NO shared OpenAlex author id, plus
  *     corroborating context (same folded venue, or a year delta of at most
  *     `HardNegativeMaxYearDelta`) so the pair is tempting rather than trivially distinct.
  *   - `W1_DOI_EXACT`, `W2_TITLE_YEAR_SIMILAR`: work pairs.
  *   - `W3_TITLE_BAND_BELOW_THRESHOLD` (rule version 2): different work keys whose title Jaccard
  *     sits in the band `[HardNegativeTitleMin, SimilarTitleMin)` - similar enough to tempt a
  *     title-similarity matcher, below the positive-candidate threshold.
  *   - `W4_SAME_VENUE_YEAR_PARTIAL_TITLE` (rule version 2): different work keys, same folded venue,
  *     same year, some title overlap but below `SimilarTitleMin` (the venue-and-year blocking
  *     false-positive risk).
  *   - `W5_SHARED_AUTHORS_DIFFERENT_TITLE` (rule version 2): different work keys sharing at least
  *     `SharedAuthorMin` folded author names with a title Jaccard below `SimilarTitleMin` ("same
  *     team, different paper").
  *
  * Rules 2 (R5, W3, W4, W5) only ADD candidates: every rule-1 pair is still produced, with the same
  * pair ID, features, categories and evidence (`ReviewPairsNegativesSpec` pins this against the
  * committed queue). No rule labels anything; every new pair is `UNREVIEWED` with an empty label,
  * and categories stay machine-only.
  */
object PairBuilder {
  val RuleVersion = "review-queue-rules/2"

  /** The category vocabulary the work order requires coverage figures for. */
  val RequiredCategories: Vector[String] = Vector(
    "POSITIVE_CANDIDATE",
    "HARD_NEGATIVE",
    "AMBIGUITY",
    "COMMON_NAME",
    "CJK",
    "CONFLICTING_IDS",
    "CROSS_SOURCE_DUPLICATE"
  )

  val SimilarTitleMin = 0.5
  val NearDuplicateTitleMin = 0.8
  val NearDuplicateMaxYearDelta = 1

  /** Rule-version-2 hard-negative thresholds (P5-WO-B1-NEGATIVES).
    *
    * `HardNegativeTitleMin` is the floor of the work title band: measured on the committed samples,
    * the 3916 representative work pairs have title Jaccard 0 for 3765 of them and below 0.2 for all
    * but 11; pairs below 0.2 share only one or two generic tokens, so they are trivially distinct
    * and would flood the queue (1142 pairs in `(0, 0.2)`), while `[0.2, 0.5)` keeps the 11 pairs
    * whose overlap is substantive.
    *
    * `HardNegativeMaxYearDelta` is the identity corroboration window: a same-surname pair whose
    * works appeared within five years (or in the same venue) is a plausible confusion for a human
    * and for a matcher; a wider window adds nothing on these samples (every corroborated pair is
    * already corroborated by venue or by a delta of at most two).
    *
    * `SharedAuthorMin` is 2 because a single shared coauthor is common and weak evidence of "the
    * same team"; two or more shared folded names is the shape that makes a work-resolution false
    * positive tempting.
    */
  val HardNegativeTitleMin = 0.2
  val HardNegativeMaxYearDelta = 5
  val SharedAuthorMin = 2

  private final case class Raw(
      task: Task,
      a: Side,
      b: Side,
      cats: Set[String],
      rules: Set[String],
      evidence: Vector[String],
      features: ujson.Obj,
      suggestion: Option[Suggestion]
  )

  // ---- JSON helpers --------------------------------------------------------------------------

  private def s(x: String): ujson.Value = ujson.Str(x)
  private def opt(x: Option[String]): ujson.Value = x.fold[ujson.Value](ujson.Null)(ujson.Str(_))
  private def arrS(xs: Iterable[String]): ujson.Value =
    ujson.Arr(xs.toSeq.map(x => ujson.Str(x): ujson.Value)*)
  private def obj(kvs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(kvs)

  private def locator(w: SourceWork): String = if (w.line > 0) s"line ${w.line}" else "record"

  /** Absolute year difference when both years are known. */
  private[review] def yearDelta(a: SourceWork, b: SourceWork): Option[Int] =
    for (p <- a.year; q <- b.year) yield math.abs(p - q)

  /** True when both works name a venue and the venues fold to the same non-empty token vector. */
  private[review] def sameVenue(a: SourceWork, b: SourceWork): Boolean =
    (for {
      p <- a.venue
      q <- b.venue
      tp = TextNorm.tokens(p)
      if tp.nonEmpty
    } yield tp == TextNorm.tokens(q)).contains(true)

  /** Folded author names (entity keys) that both works list, sorted. */
  private[review] def sharedAuthorKeys(a: SourceWork, b: SourceWork): Vector[String] = {
    val x = a.authors.map(_.name.entityKey).filter(_.nonEmpty).toSet
    val y = b.authors.map(_.name.entityKey).filter(_.nonEmpty).toSet
    x.intersect(y).toVector.sorted
  }

  private def rel(a: Option[String], b: Option[String]): String = (a, b) match {
    case (Some(x), Some(y)) => if (x == y) "EQUAL" else "DIFFERENT"
    case (None, None)       => "NONE"
    case _                  => "ONE_SIDED"
  }

  // ---- Mentions ------------------------------------------------------------------------------

  private final case class M(w: SourceWork, a: AuthorEntry) {
    def ref: String = s"${w.ref}#${a.position}"
  }

  private def mentionSide(m: M): Side = {
    val w = m.w
    val a = m.a
    val keys = Vector(
      Some("work:" + w.workKey),
      a.orcid.map("orcid:" + _),
      a.sourceAuthorId.map("oaauthor:" + _),
      Option.when(a.name.full.nonEmpty)("name:" + a.name.entityKey)
    ).flatten
    Side(
      m.ref,
      obj(
        "source" -> s(w.source.toString),
        "sourcePath" -> s(w.path),
        "sourceRecordId" -> s(w.recordId),
        "locator" -> s(locator(w)),
        "position" -> ujson.Num(a.position),
        "ordinal" -> ujson.Num(a.position - 1),
        "rawName" -> s(a.rawName),
        "foldedName" -> s(a.name.entityKey),
        "rawOrcid" -> opt(a.rawOrcid),
        "orcid" -> opt(a.orcid),
        "sourceAuthorId" -> opt(a.sourceAuthorId),
        "affiliations" -> arrS(a.affiliations),
        "work" -> obj(
          "workKey" -> s(w.workKey),
          "doi" -> opt(w.doi),
          "title" -> s(w.title),
          "year" -> w.year.fold[ujson.Value](ujson.Null)(y => ujson.Num(y)),
          "venue" -> opt(w.venue),
          "authorCount" -> ujson.Num(w.authors.size)
        ),
        "coauthors" -> arrS(w.authors.map(x => s"${x.position}. ${x.rawName}"))
      ),
      keys,
      w.synthetic
    )
  }

  private def mentionRaw(
      rule: String,
      x: M,
      y: M,
      suggest: Boolean
  ): Raw = {
    val (m1, m2) = if (x.ref <= y.ref) (x, y) else (y, x)
    val nameRel = NameKey.relation(m1.a.name, m2.a.name)
    val orcidRel = rel(m1.a.orcid, m2.a.orcid)
    val idRel = rel(m1.a.sourceAuthorId, m2.a.sourceAuthorId)
    val sameWork = m1.w.workKey == m2.w.workKey
    val sameSource = m1.w.source == m2.w.source
    val countsDiffer = sameWork && m1.w.authors.size != m2.w.authors.size
    val idEqual = orcidRel == "EQUAL" || (idRel == "EQUAL" && sameSource)
    val idDiffer = orcidRel == "DIFFERENT"
    val namesCompat = nameRel match {
      case NameRelation.EXACT | NameRelation.ORDER_VARIANT | NameRelation.INITIALS_COMPATIBLE =>
        true
      case _ => false
    }
    val surnames = Set(m1.a.name.surname, m2.a.name.surname)
    val suffixClash = m1.a.name.full == m2.a.name.full && m1.a.name.full.nonEmpty &&
      m1.a.name.dblpSuffix != m2.a.name.dblpSuffix

    val cats = mutable.Set.empty[String]
    if (sameWork && !sameSource) cats += "CROSS_SOURCE_DUPLICATE"
    if (idDiffer) {
      cats += "CONFLICTING_IDS"
      if (namesCompat || nameRel == NameRelation.SAME_SURNAME_INITIAL) cats += "HARD_NEGATIVE"
    }
    if (idEqual) {
      if (namesCompat) { cats += "POSITIVE_CANDIDATE"; cats += "EXACT_ID_AGREEMENT" }
      else { cats += "CONFLICTING_IDS"; cats += "AMBIGUITY" }
    }
    if (idRel == "EQUAL" && sameSource) cats += "SOURCE_ASSERTED_AUTHOR_ID_MATCH"
    if (sameWork) {
      if (namesCompat && !idDiffer) cats += "POSITIVE_CANDIDATE"
      if (!namesCompat) { cats += "AMBIGUITY"; cats += "NAME_DISAGREES_AT_POSITION" }
      if (countsDiffer) { cats += "AMBIGUITY"; cats += "AUTHOR_COUNT_MISMATCH" }
    } else {
      cats += "SAME_SURNAME_DIFFERENT_WORK"
      nameRel match {
        case NameRelation.EXACT | NameRelation.ORDER_VARIANT | NameRelation.INITIALS_COMPATIBLE =>
          if (!idEqual && !idDiffer) cats += "AMBIGUITY"
        case NameRelation.SAME_SURNAME_INITIAL => cats += "HARD_NEGATIVE"
        case NameRelation.DIFFERENT            => ()
      }
    }
    if (nameRel == NameRelation.ORDER_VARIANT) cats += "NAME_ORDER_VARIANT"
    if (nameRel == NameRelation.INITIALS_COMPATIBLE) cats += "INITIALS_ONLY_COMPATIBLE"
    if (suffixClash) { cats += "HARD_NEGATIVE"; cats += "DBLP_HOMONYM_SUFFIX" }
    if (surnames.exists(NameKey.CommonSurnames.contains)) cats += "COMMON_NAME"
    if (m1.a.name.hasCjk || m2.a.name.hasCjk) cats += "CJK"

    val evidence = Vector.newBuilder[String]
    evidence += s"Names: '${m1.a.rawName}' vs '${m2.a.rawName}'. Name words after case and accent folding: [${TextNorm.tokens(m1.a.rawName).mkString(" ")}] vs [${TextNorm.tokens(m2.a.rawName).mkString(" ")}]"
    evidence += (if (sameWork)
                   s"Work keys are equal (${m1.w.workKey}): position ${m1.a.position} in ${m1.w.ref} and ${m2.a.position} in ${m2.w.ref}; author counts ${m1.w.authors.size} vs ${m2.w.authors.size}."
                 else {
                   val ty = TextNorm.tokens(m1.w.title) == TextNorm.tokens(m2.w.title)
                   val yr = (m1.w.year, m2.w.year) match {
                     case (Some(p), Some(q)) => if (p == q) "equal" else "not equal"
                     case _                  => "not comparable (a year is missing)"
                   }
                   s"Work keys are not equal: ${m1.w.workKey} vs ${m2.w.workKey} (DOI key inequality; a key is the canonical DOI, else the source record). Titles '${m1.w.title}' vs '${m2.w.title}' (${
                       if (ty) "equal" else "not equal"
                     } after case, accent and punctuation folding); years ${m1.w.year.fold("unknown")(_.toString)} vs ${m2.w.year.fold("unknown")(_.toString)} (${yr})."
                 })
    evidence += s"ORCID: ${m1.a.orcid.getOrElse("absent")} vs ${m2.a.orcid.getOrElse("absent")}"
    if (m1.a.sourceAuthorId.isDefined || m2.a.sourceAuthorId.isDefined)
      evidence += s"OpenAlex author id: ${m1.a.sourceAuthorId.getOrElse("absent")} vs ${m2.a.sourceAuthorId.getOrElse("absent")}"
    if (suffixClash)
      evidence += s"DBLP homonym suffix differs: '${m1.a.name.dblpSuffix.getOrElse("none")}' vs '${m2.a.name.dblpSuffix.getOrElse("none")}' (a DBLP curation claim, unreviewed here)"
    if (m1.a.affiliations.nonEmpty || m2.a.affiliations.nonEmpty)
      evidence += s"Affiliations: ${m1.a.affiliations.mkString("; ")} | ${m2.a.affiliations.mkString("; ")}"

    val suggestion =
      if (!suggest) None
      else if (idDiffer) Some(Suggestion("LIKELY_NON_MATCH", "ORCID iDs differ"))
      else if (idEqual && namesCompat)
        Some(Suggestion("LIKELY_MATCH", "same ORCID or source author id, compatible names"))
      else if (sameWork && nameRel == NameRelation.EXACT && !countsDiffer)
        Some(
          Suggestion(
            "LIKELY_MATCH",
            "same work, same position, same folded name (shared work is not proof)"
          )
        )
      else if (cats.contains("HARD_NEGATIVE"))
        Some(
          Suggestion(
            "LIKELY_NON_MATCH",
            "same surname and first initial, different given names or DBLP suffix"
          )
        )
      else Some(Suggestion("NO_SUGGESTION", "insufficient structured evidence"))

    Raw(
      Task.RESEARCHER_IDENTITY,
      mentionSide(m1),
      mentionSide(m2),
      cats.toSet,
      Set(rule),
      evidence.result(),
      obj(
        "nameRelation" -> s(nameRel.toString),
        "orcidRelation" -> s(orcidRel),
        "sourceAuthorIdRelation" -> s(idRel),
        "sameWork" -> ujson.Bool(sameWork),
        "sameSource" -> ujson.Bool(sameSource),
        "authorCountA" -> ujson.Num(m1.w.authors.size),
        "authorCountB" -> ujson.Num(m2.w.authors.size),
        "commonSurname" -> ujson.Bool(surnames.exists(NameKey.CommonSurnames.contains)),
        "cjk" -> ujson.Bool(m1.a.name.hasCjk || m2.a.name.hasCjk)
      ),
      suggestion
    )
  }

  /** Rule-version-2 identity hard negative: the base mention pair plus the hard-negative tags and
    * one extra evidence line naming the corroborating context. Nothing is decided here.
    */
  private def hardNegativeMentionRaw(x: M, y: M, suggest: Boolean): Raw = {
    val (m1, m2) = if (x.ref <= y.ref) (x, y) else (y, x)
    val base = mentionRaw("R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN", m1, m2, suggest)
    val yd = yearDelta(m1.w, m2.w)
    val line =
      s"Candidate hard negative: the folded surname is shared ('${m1.a.name.surname}') but the given names are incompatible ([${m1.a.name.givenNames
          .mkString(" ")}] vs [${m2.a.name.givenNames.mkString(" ")}]), and no ORCID and no OpenAlex author id is shared. Corroborating context: venues '${m1.w.venue
          .getOrElse("absent")}' | '${m2.w.venue.getOrElse("absent")}' (${
          if (sameVenue(m1.w, m2.w)) "equal after folding" else "not equal"
        }); year delta ${yd.fold("not comparable")(_.toString)}. A question for the reviewer, not a decision."
    base.copy(
      cats = base.cats ++ Set("HARD_NEGATIVE", "GIVEN_NAMES_INCOMPATIBLE"),
      evidence = base.evidence :+ line,
      suggestion = base.suggestion.map(_ =>
        Suggestion(
          "LIKELY_NON_MATCH",
          "same folded surname, incompatible given names, no shared ORCID or OpenAlex author id"
        )
      )
    )
  }

  // ---- Works ---------------------------------------------------------------------------------

  private def workSide(w: SourceWork): Side =
    Side(
      w.ref,
      obj(
        "source" -> s(w.source.toString),
        "sourcePath" -> s(w.path),
        "sourceRecordId" -> s(w.recordId),
        "locator" -> s(locator(w)),
        "doiRaw" -> opt(w.doiRaw),
        "doi" -> opt(w.doi),
        "title" -> s(w.title),
        "year" -> w.year.fold[ujson.Value](ujson.Null)(y => ujson.Num(y)),
        "venue" -> opt(w.venue),
        "authorCount" -> ujson.Num(w.authors.size),
        "authors" -> arrS(w.authors.map(_.rawName))
      ),
      Vector("work:" + w.workKey),
      w.synthetic
    )

  private def workRaw(rule: String, x: SourceWork, y: SourceWork, suggest: Boolean): Raw = {
    val (w1, w2) = if (x.ref <= y.ref) (x, y) else (y, x)
    val doiRel = (w1.doi, w2.doi) match {
      case (Some(p), Some(q)) => if (p == q) "EQUAL" else "DIFFERENT"
      case (None, None)       => "BOTH_MISSING"
      case _                  => "ONE_MISSING"
    }
    val j = TextNorm.jaccard(w1.title, w2.title)
    val yd = for (p <- w1.year; q <- w2.year) yield math.abs(p - q)
    val closeYear = yd.exists(_ <= PairBuilder.NearDuplicateMaxYearDelta)
    val cats = mutable.Set.empty[String]
    val countsDiffer =
      w1.authors.nonEmpty && w2.authors.nonEmpty && w1.authors.size != w2.authors.size
    if (doiRel == "EQUAL") {
      if (w1.source != w2.source) cats += "CROSS_SOURCE_DUPLICATE"
      if (j >= SimilarTitleMin && yd.forall(_ <= NearDuplicateMaxYearDelta))
        cats += "POSITIVE_CANDIDATE"
      else { cats += "AMBIGUITY"; cats += "CONFLICTING_IDS"; cats += "TITLE_DISAGREES_WITH_DOI" }
      if (countsDiffer) { cats += "AMBIGUITY"; cats += "AUTHOR_COUNT_MISMATCH" }
    } else {
      val near = j >= NearDuplicateTitleMin && closeYear
      if (near) {
        if (doiRel == "DIFFERENT") { cats += "CONFLICTING_IDS"; cats += "AMBIGUITY" }
        else { cats += "POSITIVE_CANDIDATE"; cats += "NEAR_DUPLICATE_NO_SHARED_DOI" }
        if (doiRel == "ONE_MISSING") cats += "MISSING_DOI_ONE_SIDE"
      } else if (j >= NearDuplicateTitleMin && yd.isEmpty) {
        cats += "AMBIGUITY"; cats += "YEAR_UNKNOWN"
      } else cats += "HARD_NEGATIVE"
    }
    if (TextNorm.hasCjk(w1.title) || TextNorm.hasCjk(w2.title)) cats += "CJK"

    val evidence = Vector(
      s"DOI: ${w1.doi.getOrElse("absent")} vs ${w2.doi.getOrElse("absent")}",
      f"Title token Jaccard $j%.3f: '${w1.title}' vs '${w2.title}'",
      s"Year: ${w1.year.fold("unknown")(_.toString)} vs ${w2.year.fold("unknown")(_.toString)}",
      s"Venue: ${w1.venue.getOrElse("absent")} | ${w2.venue.getOrElse("absent")}",
      s"Author counts: ${w1.authors.size} vs ${w2.authors.size}"
    )
    val suggestion =
      if (!suggest) None
      else if (doiRel == "EQUAL" && j >= NearDuplicateTitleMin)
        Some(Suggestion("LIKELY_MATCH", "same canonical DOI and similar title"))
      else if (cats.contains("HARD_NEGATIVE"))
        Some(Suggestion("LIKELY_NON_MATCH", "different DOIs or low title overlap"))
      else Some(Suggestion("NO_SUGGESTION", "insufficient structured evidence"))
    Raw(
      Task.WORK_RESOLUTION,
      workSide(w1),
      workSide(w2),
      cats.toSet,
      Set(rule),
      evidence,
      obj(
        "doiRelation" -> s(doiRel),
        "titleJaccard" -> ujson.Num(
          BigDecimal(j).setScale(3, BigDecimal.RoundingMode.HALF_UP).toDouble
        ),
        "yearDelta" -> yd.fold[ujson.Value](ujson.Null)(d => ujson.Num(d)),
        "sameSource" -> ujson.Bool(w1.source == w2.source),
        "authorCountA" -> ujson.Num(w1.authors.size),
        "authorCountB" -> ujson.Num(w2.authors.size)
      ),
      suggestion
    )
  }

  /** Rule-version-2 "same team, different paper" work candidate: the base work pair plus the tag
    * and one extra evidence line naming the shared folded author names.
    */
  private def sharedAuthorWorkRaw(
      x: SourceWork,
      y: SourceWork,
      shared: Vector[String],
      suggest: Boolean
  ): Raw = {
    val base = workRaw("W5_SHARED_AUTHORS_DIFFERENT_TITLE", x, y, suggest)
    base.copy(
      cats = base.cats + "SAME_AUTHORS_DIFFERENT_TITLE",
      evidence = base.evidence :+ s"Shared folded author names (${shared.size}): ${shared
          .mkString("; ")}. The author sets agree while the titles do not; a question for the reviewer, not a decision."
    )
  }

  // ---- Driver --------------------------------------------------------------------------------

  private def pairs[A](xs: Vector[A]): Iterator[(A, A)] =
    for (i <- xs.indices.iterator; j <- ((i + 1) until xs.size).iterator) yield (xs(i), xs(j))

  /** All candidate pairs, merged by pair ID, in deterministic order (task, pair ID). */
  def build(works: Vector[SourceWork], withSuggestions: Boolean): Vector[ReviewPair] = {
    val raws = Vector.newBuilder[Raw]
    val sorted = works.sortBy(w => (w.source.rank, w.path, w.recordId))
    val byDoi = sorted.filter(_.doi.isDefined).groupBy(_.workKey)
    // Representative record per work key (source preference, then record id).
    val reps = sorted
      .groupBy(_.workKey)
      .values
      .map(_.minBy(w => (w.source.rank, w.recordId)))
      .toVector
      .sortBy(w => (w.workKey, w.ref))

    // W1: same canonical DOI.
    byDoi.toVector.sortBy(_._1).foreach { case (_, ws) =>
      pairs(ws).foreach { case (x, y) => raws += workRaw("W1_DOI_EXACT", x, y, withSuggestions) }
    }
    // W2: different work keys with similar titles (representatives only, to avoid one work multiplying).
    // W2: different work keys with similar titles; W3, W4 and W5 (rule version 2): different work
    // keys that look like one work without reaching the W2 threshold - the work hard negatives.
    pairs(reps).foreach { case (x, y) =>
      val j = TextNorm.jaccard(x.title, y.title)
      if (j >= SimilarTitleMin) raws += workRaw("W2_TITLE_YEAR_SIMILAR", x, y, withSuggestions)
      else if (x.workKey != y.workKey) {
        if (j >= HardNegativeTitleMin)
          raws += workRaw("W3_TITLE_BAND_BELOW_THRESHOLD", x, y, withSuggestions)
        if (j > 0.0 && sameVenue(x, y) && yearDelta(x, y).contains(0))
          raws += workRaw("W4_SAME_VENUE_YEAR_PARTIAL_TITLE", x, y, withSuggestions)
        val shared = sharedAuthorKeys(x, y)
        if (shared.size >= SharedAuthorMin)
          raws += sharedAuthorWorkRaw(x, y, shared, withSuggestions)
      }
    }

    // R1: same DOI, same one-based position, and the name-at-other-position variant.
    byDoi.toVector.sortBy(_._1).foreach { case (_, ws) =>
      pairs(ws.filter(_.authors.nonEmpty)).foreach { case (x, y) =>
        for (p <- 1 to math.min(x.authors.size, y.authors.size))
          raws += mentionRaw(
            "R1_SAME_WORK_SAME_POSITION",
            M(x, x.authors(p - 1)),
            M(y, y.authors(p - 1)),
            withSuggestions
          )
        for {
          ax <- x.authors
          ay <- y.authors
          if ax.position != ay.position
          if NameKey.relation(ax.name, ay.name) match {
            case NameRelation.EXACT | NameRelation.ORDER_VARIANT => true
            case _                                               => false
          }
        } raws += mentionRaw(
          "R1B_SAME_WORK_NAME_AT_OTHER_POSITION",
          M(x, ax),
          M(y, ay),
          withSuggestions
        )
      }
    }

    // R2 and R3: cross-work mentions of the representative records.
    val repMentions = reps.flatMap(w => w.authors.map(a => M(w, a)))
    repMentions
      .filter(_.a.name.surname.nonEmpty)
      .groupBy(_.a.name.surname)
      .toVector
      .sortBy(_._1)
      .foreach { case (_, ms) =>
        pairs(ms.sortBy(_.ref)).foreach { case (x, y) =>
          if (x.w.workKey != y.w.workKey) {
            val r = NameKey.relation(x.a.name, y.a.name)
            val sameOrcid = x.a.orcid.isDefined && x.a.orcid == y.a.orcid
            val sameOpenAlexAuthor =
              x.a.sourceAuthorId.isDefined && x.a.sourceAuthorId == y.a.sourceAuthorId
            if (r != NameRelation.DIFFERENT || sameOrcid)
              raws += mentionRaw("R2_CROSS_WORK_SURNAME_BLOCK", x, y, withSuggestions)
            // R5 (rule version 2): the identity hard negative R2 excludes. Shared-identifier pairs
            // stay out: they are match candidates and R3 and R4 already propose them.
            else if (
              x.a.name.givenNames.nonEmpty && y.a.name.givenNames.nonEmpty &&
              !sameOrcid && !sameOpenAlexAuthor &&
              (sameVenue(x.w, y.w) ||
                yearDelta(x.w, y.w).exists(_ <= HardNegativeMaxYearDelta))
            ) raws += hardNegativeMentionRaw(x, y, withSuggestions)
          }
        }
      }
    repMentions.filter(_.a.orcid.isDefined).groupBy(_.a.orcid.get).toVector.sortBy(_._1).foreach {
      case (_, ms) =>
        pairs(ms.sortBy(_.ref)).foreach { case (x, y) =>
          if (x.w.workKey != y.w.workKey)
            raws += mentionRaw("R3_CROSS_WORK_SAME_ORCID", x, y, withSuggestions)
        }
    }
    // R4: OpenAlex author ids across all OpenAlex records (the id is the source's own assertion).
    val oaMentions =
      sorted.filter(_.source == SourceKind.OPENALEX).flatMap(w => w.authors.map(a => M(w, a)))
    oaMentions
      .filter(_.a.sourceAuthorId.isDefined)
      .groupBy(_.a.sourceAuthorId.get)
      .toVector
      .sortBy(_._1)
      .foreach { case (_, ms) =>
        pairs(ms.sortBy(_.ref)).foreach { case (x, y) =>
          if (x.w.workKey != y.w.workKey)
            raws += mentionRaw("R4_CROSS_WORK_SAME_OPENALEX_AUTHOR_ID", x, y, withSuggestions)
        }
      }

    // Merge by pair ID: union of categories, rules and evidence; features from the first.
    val merged = mutable.LinkedHashMap.empty[String, Raw]
    raws.result().foreach { r =>
      val id = ReviewPair.idOf(r.task, r.a.ref, r.b.ref)
      merged.get(id) match {
        case None       => merged.update(id, r)
        case Some(prev) =>
          merged.update(
            id,
            prev.copy(
              cats = prev.cats ++ r.cats,
              rules = prev.rules ++ r.rules,
              evidence = (prev.evidence ++ r.evidence).distinct
            )
          )
      }
    }
    merged.toVector
      .map { case (id, r) =>
        ReviewPair(
          id,
          r.task,
          r.a,
          r.b,
          r.cats.toVector.sorted,
          r.rules.toVector.sorted,
          r.evidence,
          r.features,
          r.suggestion
        )
      }
      .sortBy(p => (p.task.ordinal, p.pairId))
  }
}
