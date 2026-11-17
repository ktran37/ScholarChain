package org.scholarchain.rag.runtime

import org.scholarchain.core.*

/** The check of one assertion. `outcome` is VERIFIED, CONTRADICTED, UNVERIFIED, SEMANTIC_ONLY or
  * DESCRIPTIVE.
  */
final case class AssertionCheck(index: Int, kind: AssertionKind, outcome: String, reason: String)

object AssertionCheck {
  given rw: ScholarPickler.ReadWriter[AssertionCheck] = ScholarPickler.macroRW
}

/** One claim after verification. Only `kept` claims are stated in the answer. */
final case class VerifiedClaim(
    claimId: String,
    draft: ClaimDraft,
    status: VerificationStatus,
    reasons: Vector[String],
    existingEvidenceIds: Vector[String],
    missingEvidenceIds: Vector[String],
    checks: Vector[AssertionCheck],
    uncoveredNumbers: Vector[String]
) {
  def kept: Boolean =
    status == VerificationStatus.VERIFIED || status == VerificationStatus.PARTIALLY_SUPPORTED
}

/** Stage 9, ClaimVerificationAgent (`rag-claim-verifier/6`): deterministic, no model call. Each
  * claim is checked against the evidence bundle only (facts read back from the bundle's items).
  *
  * Per assertion (against the facts of the items the claim cites):
  *   - IDENTITY (researcherId, optional value = display name): an identity, coauthor, ranking or
  *     path fact naming that researcher with that name;
  *   - METRIC (researcherId, metric = a `CollaborationMetric`, window, value): the stored metric
  *     record of that researcher and window, or the ranking entry;
  *   - RANK (researcherId, metric, window, value = rank) and CANDIDATE_COUNT (metric, window,
  *     value): the ranking fact;
  *   - COAUTHOR (researcherId, otherResearcherId, window, value = joint publications, optional
  *     yearRange `first-last`): a coauthor-edge fact or a path hop between the two;
  *   - PATH_LENGTH (researcherId, otherResearcherId, window, value = hops): a FOUND path fact;
  *   - PATH_HOP (researcherId, otherResearcherId, window, optional value and yearRange): a hop of a
  *     path fact;
  *   - NO_PATH (researcherId, otherResearcherId, window, value = depth bound): a path fact with
  *     status NO_PATH, BEYOND_DEPTH_BOUND or ENDPOINT_NOT_IN_GRAPH and that depth bound; a FOUND or
  *     BEYOND_SEARCH_BOUND fact contradicts it;
  *   - COMPONENT, COMPONENT_SIZE, COMMUNITY, COMMUNITY_SIZE, CORENESS (researcherId, window,
  *     value): the component, community, coreness, bridge or metric fact;
  *   - NEIGHBOR_COMMUNITY (researcherId, window, metric = community ID, value = coauthor count);
  *   - BRIDGE (researcherId, window, metric = `participationCoefficient`, `sampledBetweenness`,
  *     `degree`, `crossCommunityDegree` or `otherCommunitiesTouched`, value);
  *   - PUBLICATION (workId, metric = `title`, `year` or `authorCount`, value), or (researcherId,
  *     window, metric = `maximumTeamWork`, workId): a publication fact or the metric record's
  *     largest-team works;
  *   - DESCRIPTION: descriptive text; never verified.
  * A number is VERIFIED only when it is written as the canonical form of the stored value
  * (`ClaimRender.number`; from `/4`, P9-F25): a value equal at the precision it is written in but
  * in another form (`4.6` for 4.6153..., `1.0`, `01`, `+1`, `10e-1`) is UNVERIFIED, and a value
  * that differs is CONTRADICTED. A cited fact of the same key with another value is CONTRADICTED;
  * no cited fact of the key is UNVERIFIED; citing only semantic context for a graph assertion is
  * SEMANTIC_ONLY (vector similarity is never evidence of an edge or a metric).
  *
  * Numbers in the text: every number and every year range written in the claim must be carried by a
  * verified assertion (its value, window, year range, or a verified name, title, ID or filter span
  * that contains it, see `ClaimText`); a number that is not is UNCOVERED. From
  * `rag-claim-verifier/2` the digits are read from the text with its licensed spans masked
  * (`ClaimText.digits`), so a digit next to `-` or `:` (`1-99`, `4:`) or inside an identifier no
  * assertion carries is a number of the claim; `numbers` keeps the `/1` reading for callers. From
  * `/4` the check applies to a text that is not the canonical rendering (a canonical text writes
  * only numbers of its verified assertions and of the cited facts' state, such as the extent of a
  * stored tie), and the claim's cited evidence IDs are literal spans.
  *
  * Text (`rag-claim-verifier/3`, Phase 9 repair 03, P9-F18 and P9-F19): the text of a graph claim
  * must equal, after the documented normalization, the canonical rendering of its VERIFIED
  * assertions in the order listed (`ClaimRender`, `rag-claim-render/1`), with every value-state
  * phrase read from the cited fact; any other text is UNSUPPORTED. This replaces the closed
  * vocabulary of `rag-claim-text/1` (`/2` keeps only its number masking and the descriptive rule),
  * which licensed words but not which name a value, rank, relation or ID stands next to. A claim
  * with no assertion is UNSUPPORTED; a claim that mixes graph assertions with a DESCRIPTION is
  * UNSUPPORTED (from `/3`). A ranking tie statement (`positions A to B (tied at V)`) is also
  * checked against the ranking fact, and a false one is CONFLICTING.
  *
  * From `/4` (Phase 9 repair 05):
  *   - the text must equal `ClaimRender.canonical` (`rag-claim-render/2`): the form plus its
  *     admissibility rules (a `(continued)` ranking statement only directly after the statement it
  *     continues, P9-F22; canonical numbers, P9-F25), with every name safe and keyed to its ID
  *     (P9-F09, P9-F26);
  *   - a descriptive claim (only DESCRIPTION assertions) cites only semantic hits of the bundle and
  *     its text is exactly `ClaimRender.contextLabel` of its citations (P9-F24). The `/3` rule
  *     (free text checked against a banned-word list, `ClaimText.descriptiveProblems`) is retired:
  *     a word list cannot bound what free text states;
  *   - a claim that lists any UNVERIFIED (or SEMANTIC_ONLY) graph assertion is UNSUPPORTED, even
  *     when its text is the rendering of its verified subset (O8, P9-F27). An unverified assertion
  *     is a statement of the claim that no cited fact holds; keeping the claim would label fully
  *     checked text "partially supported" while it carries unchecked content (and, under `/3`,
  *     linked researcher records by it). The model can state the verified subset as its own claim.
  *
  * From `/5` (Phase 9 repair 07): the text must equal `ClaimRender.canonical` of
  * `rag-claim-render/3` (safe text for every stored or user string, identifiers in their own
  * format, the unresolved mark on every researcher a statement writes, the completeness of a
  * neighbour list); a claim that writes a researcher whose identity some fact of the bundle states
  * as unresolved, and cites no fact that states that researcher's identity status, is UNSUPPORTED,
  * so the unresolved mark cannot be dropped by leaving its fact out (P9-F17 on every claim); a
  * model-written value appears in a reason only when it is number-like (`ClaimRender.shown`).
  *
  * Status: a claim citing no evidence ID of the bundle is UNSUPPORTED; any CONTRADICTED assertion
  * or false tie statement is CONFLICTING; any UNVERIFIED or SEMANTIC_ONLY graph assertion is
  * UNSUPPORTED; text that is not the canonical rendering of its verified assertions (or no
  * assertion at all, or a mixed claim, or a descriptive claim that is not the context label) is
  * UNSUPPORTED, with any number it writes that no verified assertion carries listed as well; every
  * graph assertion VERIFIED with no missing citation is VERIFIED; every graph assertion VERIFIED
  * with a missing citation, or a descriptive context label, is PARTIALLY_SUPPORTED.
  */
object ClaimVerifier {

  private val YearRangeRe =
    "(?<![\\p{L}\\p{N}_:/.#@-])([0-9]{4})-([0-9]{4})(?![\\p{L}\\p{N}_:/#-])".r
  private val NumberRe =
    "(?<![\\p{L}\\p{N}_:/.#@-])[0-9]+(?:\\.[0-9]+)?(?![\\p{L}\\p{N}_:/#-]|\\.[0-9])".r

  /** The numbers written in a text: both years of each `YYYY-YYYY`, then every other number. */
  def numbers(text: String): Vector[String] = {
    val ranges = YearRangeRe.findAllMatchIn(text).toVector
    val rest = ranges.foldLeft(text)((t, m) => t.replace(m.matched, " "))
    ranges.flatMap(m => Vector(m.group(1), m.group(2))) ++ NumberRe.findAllIn(rest).toVector
  }

  /** `claimed` equals `stored` at the precision `claimed` is written in. */
  def sameNumber(claimed: String, stored: Double): Boolean =
    scala.util.Try(BigDecimal(claimed.trim)).toOption.exists { c =>
      if (stored.isNaN || stored.isInfinite) false
      else if (c.scale <= 0) BigDecimal(stored) == c
      else
        (BigDecimal(stored) - c).abs <= BigDecimal(5) * BigDecimal(10).pow(
          -(c.scale + 1)
        ) + BigDecimal("1e-12")
    }

  private sealed trait Result
  private case object Verified extends Result
  private final case class Contradicted(why: String) extends Result
  private final case class Unverified(why: String) extends Result

  private def num(a: ClaimAssertion, stored: Double): Result =
    a.value match {
      case None                                       => Unverified("no value")
      case Some(v) if v == ClaimRender.number(stored) => Verified
      case Some(v) if sameNumber(v, stored)           =>
        Unverified(
          s"the value is not written in the canonical form of the stored value (${ClaimRender.number(stored)})"
        )
      case Some(v) => Contradicted(s"stated ${ClaimRender.shown(v)}, stored $stored")
    }

  private def str(a: ClaimAssertion, stored: String): Result =
    a.value match {
      case None    => Unverified("no value")
      case Some(v) =>
        if (v.trim == stored) Verified
        else Contradicted("stated value differs from the stored value")
    }

  private def years(a: ClaimAssertion, first: Long, last: Long): Option[Result] =
    a.yearRange.map(y =>
      if (y.trim == s"$first-$last") Verified
      else Contradicted(s"stated years ${ClaimRender.shown(y)}, stored $first-$last")
    )

  private def both(xs: Result*): Result =
    xs.collectFirst { case c: Contradicted => c }
      .orElse(xs.collectFirst { case u: Unverified => u })
      .getOrElse(Verified)

  private def pair(a: ClaimAssertion, x: String, y: String): Boolean =
    (a.researcherId.contains(x) && a.otherResearcherId.contains(y)) ||
      (a.researcherId.contains(y) && a.otherResearcherId.contains(x))

  private def metricOf(m: MetricFact, name: String): Option[Double] = name match {
    case "PUBLICATION_COUNT"              => Some(m.publicationCount.toDouble)
    case "DISTINCT_COAUTHOR_COUNT"        => Some(m.distinctCoauthorCount.toDouble)
    case "TOTAL_COAUTHOR_OCCURRENCES"     => Some(m.totalCoauthorOccurrences.toDouble)
    case "AVERAGE_COAUTHORS_PER_PAPER"    => Some(m.averageCoauthorsPerPaper)
    case "MAXIMUM_COAUTHORS_ON_ONE_PAPER" => Some(m.maximumCoauthorsOnOnePaper.toDouble)
    case "WEIGHTED_DEGREE"                => Some(m.weightedDegree)
    case "BRIDGE_SCORE"                   => m.bridgeScore
    case "CORENESS"                       => m.coreness.map(_.toDouble)
    case _                                => None
  }

  private def bridgeOf(b: BridgeFact, name: String): Option[Double] = name match {
    case "participationCoefficient" => b.participationCoefficient
    case "sampledBetweenness"       => b.sampledBetweenness
    case "degree"                   => Some(b.degree.toDouble)
    case "crossCommunityDegree"     => Some(b.crossCommunityDegree.toDouble)
    case "otherCommunitiesTouched"  => Some(b.otherCommunitiesTouched.toDouble)
    case _                          => None
  }

  /** The results of every cited fact that holds the assertion's key. */
  private def check(a: ClaimAssertion, facts: Vector[EvidenceFact]): Vector[Result] = {
    val rid = a.researcherId.getOrElse("")
    val w = a.window.getOrElse("")
    def need(fields: Boolean, what: String)(r: => Vector[Result]): Vector[Result] =
      if (fields) r else Vector(Unverified(s"$what is required"))
    import AssertionKind.*
    a.kind match {
      case IDENTITY =>
        need(a.researcherId.isDefined, "researcherId") {
          facts.flatMap {
            case f: IdentityFact if f.researcherId == rid =>
              Vector(a.value.fold[Result](Verified)(_ => str(a, f.displayName)))
            case f: CoauthorEdgeFact if f.coauthorId == rid =>
              Vector(a.value.fold[Result](Verified)(_ => str(a, f.coauthorName)))
            case f: RankingFact =>
              f.entries
                .filter(_.researcherId == rid)
                .map(e => a.value.fold[Result](Verified)(_ => str(a, e.displayName)))
            case f: PathFact =>
              f.hops
                .filter(h => h.toId == rid && h.toName != h.toId)
                .map(h => a.value.fold[Result](Verified)(_ => str(a, h.toName)))
            case _ => Vector.empty
          }
        }
      case METRIC =>
        need(
          a.researcherId.isDefined && a.metric.isDefined && a.window.isDefined,
          "researcherId, metric and window"
        ) {
          facts.flatMap {
            case f: MetricFact if f.researcherId == rid && f.window == w =>
              metricOf(f, a.metric.get).map(num(a, _)).toVector
            case f: RankingFact if a.metric.contains(f.metric) && f.window == w =>
              f.entries.filter(_.researcherId == rid).map(e => num(a, e.value))
            case _ => Vector.empty
          }
        }
      case RANK =>
        need(
          a.researcherId.isDefined && a.metric.isDefined && a.window.isDefined,
          "researcherId, metric and window"
        ) {
          facts.flatMap {
            case f: RankingFact if a.metric.contains(f.metric) && f.window == w =>
              f.entries.find(_.researcherId == rid) match {
                case Some(e) => Vector(num(a, e.rank.toDouble))
                case None    => Vector(Contradicted("the researcher is not in the ranking"))
              }
            case _ => Vector.empty
          }
        }
      case CANDIDATE_COUNT =>
        need(a.metric.isDefined && a.window.isDefined, "metric and window") {
          facts.collect {
            case f: RankingFact if a.metric.contains(f.metric) && f.window == w =>
              num(a, f.candidateCount.toDouble)
          }
        }
      case COAUTHOR =>
        need(
          a.researcherId.isDefined && a.otherResearcherId.isDefined && a.window.isDefined,
          "both researchers and window"
        ) {
          facts.flatMap {
            case f: CoauthorEdgeFact if pair(a, f.researcherId, f.coauthorId) && f.window == w =>
              Vector(
                both(
                  (a.value.map(_ => num(a, f.jointPublicationCount.toDouble)).toVector ++ years(
                    a,
                    f.firstYear,
                    f.lastYear
                  ).toVector)*
                )
              )
            case f: PathFact if f.window == w =>
              f.hops
                .filter(h => pair(a, h.fromId, h.toId))
                .map(h =>
                  both(
                    (a.value
                      .map(_ => num(a, h.jointPublicationCount.toDouble))
                      .toVector ++ years(a, h.firstYear, h.lastYear).toVector)*
                  )
                )
            case _ => Vector.empty
          }
        }
      case PATH_LENGTH =>
        need(
          a.researcherId.isDefined && a.otherResearcherId.isDefined && a.window.isDefined,
          "both researchers and window"
        ) {
          facts.collect {
            case f: PathFact if pair(a, f.sourceId, f.targetId) && f.window == w =>
              if (f.status != "FOUND") Contradicted(s"the path status is ${f.status}")
              else f.distance.fold[Result](Unverified("no distance"))(d => num(a, d.toDouble))
          }
        }
      case PATH_HOP =>
        need(
          a.researcherId.isDefined && a.otherResearcherId.isDefined && a.window.isDefined,
          "both researchers and window"
        ) {
          facts.flatMap {
            case f: PathFact if f.window == w && f.hops.nonEmpty =>
              val hs = f.hops.filter(h => pair(a, h.fromId, h.toId))
              hs.map(h =>
                both(
                  (a.value.map(_ => num(a, h.jointPublicationCount.toDouble)).toVector ++ years(
                    a,
                    h.firstYear,
                    h.lastYear
                  ).toVector)*
                )
              )
            case _ => Vector.empty
          }
        }
      case NO_PATH =>
        need(
          a.researcherId.isDefined && a.otherResearcherId.isDefined && a.window.isDefined,
          "both researchers and window"
        ) {
          facts.collect {
            case f: PathFact if pair(a, f.sourceId, f.targetId) && f.window == w =>
              if (Set("NO_PATH", "BEYOND_DEPTH_BOUND", "ENDPOINT_NOT_IN_GRAPH").contains(f.status))
                a.value.fold[Result](Verified)(_ => num(a, f.depthBound.toDouble))
              else Contradicted(s"the path status is ${f.status}")
          }
        }
      case COMPONENT =>
        need(a.researcherId.isDefined && a.window.isDefined, "researcherId and window") {
          facts.collect {
            case f: ComponentFact if f.researcherId == rid && f.window == w => str(a, f.componentId)
            case f: MetricFact if f.researcherId == rid && f.window == w    => str(a, f.componentId)
          }
        }
      case COMPONENT_SIZE =>
        need(a.researcherId.isDefined && a.window.isDefined, "researcherId and window") {
          facts.collect {
            case f: ComponentFact if f.researcherId == rid && f.window == w =>
              num(a, f.componentSize.toDouble)
            case f: MetricFact if f.researcherId == rid && f.window == w =>
              num(a, f.componentSize.toDouble)
          }
        }
      case COMMUNITY =>
        need(a.researcherId.isDefined && a.window.isDefined, "researcherId and window") {
          facts.flatMap {
            case f: CommunityFact if f.researcherId == rid && f.window == w =>
              Vector(str(a, f.communityId))
            case f: BridgeFact if f.researcherId == rid && f.window == w =>
              Vector(str(a, f.communityId))
            case f: MetricFact if f.researcherId == rid && f.window == w =>
              f.communityId.map(str(a, _)).toVector
            case f: NeighborCommunitiesFact if f.researcherId == rid && f.window == w =>
              f.ownCommunityId.map(str(a, _)).toVector
            case _ => Vector.empty
          }
        }
      case COMMUNITY_SIZE =>
        need(a.researcherId.isDefined && a.window.isDefined, "researcherId and window") {
          facts.collect {
            case f: CommunityFact if f.researcherId == rid && f.window == w =>
              num(a, f.communitySize.toDouble)
          }
        }
      case NEIGHBOR_COMMUNITY =>
        need(
          a.researcherId.isDefined && a.window.isDefined && a.metric.isDefined,
          "researcherId, window and metric"
        ) {
          facts.collect {
            case f: NeighborCommunitiesFact if f.researcherId == rid && f.window == w =>
              f.neighbors.find(n => a.metric.contains(n.communityId)) match {
                case Some(n) => num(a, n.coauthorCount.toDouble)
                case None => Contradicted("the community is not among the coauthors' communities")
              }
          }
        }
      case BRIDGE =>
        need(
          a.researcherId.isDefined && a.window.isDefined && a.metric.isDefined,
          "researcherId, window and metric"
        ) {
          facts.flatMap {
            case f: BridgeFact if f.researcherId == rid && f.window == w =>
              bridgeOf(f, a.metric.get).map(num(a, _)).toVector
            case _ => Vector.empty
          }
        }
      case CORENESS =>
        need(a.researcherId.isDefined && a.window.isDefined, "researcherId and window") {
          facts.flatMap {
            case f: CorenessFact if f.researcherId == rid && f.window == w =>
              Vector(num(a, f.coreness.toDouble))
            case f: MetricFact if f.researcherId == rid && f.window == w =>
              f.coreness.map(c => num(a, c.toDouble)).toVector
            case _ => Vector.empty
          }
        }
      case PUBLICATION =>
        if (a.metric.contains("maximumTeamWork"))
          need(
            a.researcherId.isDefined && a.window.isDefined && a.workId.isDefined,
            "researcherId, window and workId"
          ) {
            facts.collect {
              case f: MetricFact if f.researcherId == rid && f.window == w =>
                if (f.maximumTeamWorkIds.contains(a.workId.get)) Verified
                else Contradicted("not a largest-team work")
            }
          }
        else
          need(a.workId.isDefined && a.metric.isDefined, "workId and metric") {
            facts.flatMap {
              case f: PublicationFact if a.workId.contains(f.workId) =>
                a.metric.get match {
                  case "title"       => Vector(str(a, f.title))
                  case "year"        => f.year.map(y => num(a, y.toDouble)).toVector
                  case "authorCount" => f.authorCount.map(n => num(a, n.toDouble)).toVector
                  case _             => Vector.empty
                }
              case _ => Vector.empty
            }
          }
      case DESCRIPTION => Vector.empty
    }
  }

  /** Numbers a verified assertion carries (value, window, year range, digits in a name or title).
    */
  private def carried(a: ClaimAssertion): Vector[String] = {
    val ws = (a.window.toVector ++ a.yearRange.toVector).flatMap(_.split("-").toVector)
    val v = a.value.toVector.flatMap(x => x +: numbers(x))
    ws ++ v
  }

  private val TieRe =
    "(?i)positions\\s+([0-9]+)\\s+to\\s+([0-9]+)\\s*\\(tied at\\s+([0-9]+(?:\\.[0-9]+)?)(?:, listed by researcher id)?\\)".r
  private val TiedRe = "(?i)\\btied\\b".r

  /** Tie statements of the text that no cited ranking fact holds: `positions A to B (tied at V)`
    * (optionally `, listed by researcher ID` before the closing parenthesis) needs a cited ranking
    * whose entries at positions A..B all exist and all equal V; the word `tied` in any other form
    * is refused.
    */
  private def ties(text: String, facts: Vector[EvidenceFact]): Vector[String] = {
    val rankings = facts.collect { case r: RankingFact => r }
    val stated = TieRe.findAllMatchIn(text).toVector
    val bad = stated.filterNot { m =>
      val (a, b) = (m.group(1).toInt, m.group(2).toInt)
      a < b && rankings.exists { r =>
        val group = r.entries.filter(e => e.rank >= a && e.rank <= b)
        group.size == b - a + 1 && group.forall(e => sameNumber(m.group(3), e.value))
      }
    }
    bad.map(m =>
      s"RANK: the tie statement for positions ${m.group(1)} to ${m.group(2)} differs from the ranking fact"
    ) ++
      (if (TiedRe.findAllIn(text).size > stated.size)
         Vector("RANK: a tie is stated outside the checked form")
       else Vector.empty)
  }

  def verify(bundle: EvidenceBundle, drafts: Vector[ClaimDraft]): Vector[VerifiedClaim] = {
    val byId = (bundle.graphEvidence ++ bundle.semanticContext).map(i => i.evidenceId -> i).toMap
    val bundleFacts = bundle.graphEvidence.flatMap(EvidenceFact.decode)
    drafts.zipWithIndex.map { (d, i) =>
      val claimId = s"claim-${i + 1}"
      val cited = d.evidenceIds.distinct
      val existing = cited.filter(byId.contains)
      val missing = cited.filterNot(byId.contains)
      val items = existing.map(byId)
      val facts = items.flatMap(EvidenceFact.decode)
      val onlySemantic = items.nonEmpty && items.forall(!_.evidenceType.isGraphFact)
      val checks = d.assertions.zipWithIndex.map { (a, j) =>
        if (a.kind == AssertionKind.DESCRIPTION)
          AssertionCheck(j, a.kind, "DESCRIPTIVE", "descriptive text is not verified")
        else if (onlySemantic)
          AssertionCheck(
            j,
            a.kind,
            "SEMANTIC_ONLY",
            "only semantic context is cited; it never proves a graph fact"
          )
        else
          check(a, facts) match {
            case rs if rs.contains(Verified) && !rs.exists(_.isInstanceOf[Contradicted]) =>
              AssertionCheck(j, a.kind, "VERIFIED", "matches a cited fact")
            case rs if rs.exists(_.isInstanceOf[Contradicted]) =>
              val why = rs.collectFirst { case Contradicted(w) => w }.get
              AssertionCheck(j, a.kind, "CONTRADICTED", why)
            case rs =>
              AssertionCheck(
                j,
                a.kind,
                "UNVERIFIED",
                rs.collectFirst { case Unverified(w) => w }.getOrElse("no cited fact holds it")
              )
          }
      }
      val verified = checks.filter(_.outcome == "VERIFIED").map(c => d.assertions(c.index))
      val graphChecks = checks.filter(_.outcome != "DESCRIPTIVE")
      val descriptive = checks.exists(_.outcome == "DESCRIPTIVE")
      val descriptiveOnly = descriptive && graphChecks.isEmpty
      val textProblems =
        if (d.assertions.isEmpty)
          Vector("the claim lists no assertion, so its text is bound to nothing")
        else if (descriptiveOnly)
          // the one admissible text: the context label of its cited semantic hits (P9-F24)
          if (missing.nonEmpty || items.isEmpty || items.exists(_.evidenceType.isGraphFact))
            Vector(
              s"a descriptive claim cites only semantic hits of the bundle (${ClaimRender.RuleVersion})"
            )
          else if (ClaimRender.same(d.text, ClaimRender.contextLabel(cited))) Vector.empty
          else
            Vector(
              s"a descriptive claim states no words of its own; its text is the context label of its cited semantic hits (${ClaimRender.RuleVersion})"
            )
        else if (descriptive)
          Vector(
            s"a graph claim also lists a DESCRIPTION assertion; descriptive text is its own claim (${ClaimRender.RuleVersion})"
          )
        else
          ClaimRender.canonical(verified, facts) match {
            case Left(why) =>
              Vector(
                s"its verified assertions have no canonical rendering (${ClaimRender.RuleVersion}): $why"
              )
            case Right(r) if ClaimRender.same(d.text, r) =>
              // the unresolved mark comes from a cited fact; one the bundle holds is cited. From
              // rag-claim-verifier/6 (Phase 11 repair 13) the cited facts must state the identity
              // as unresolved, not only state a status: a flagged merge keeps the status LINKED, so
              // a cited fact that states LINKED without the flag would render it unmarked
              val written = verified.flatMap(a => a.researcherId.toVector ++ a.otherResearcherId)
              written.distinct
                .filter(id =>
                  ClaimRender.unresolvedIn(id, bundleFacts) &&
                    !ClaimRender.unresolvedIn(id, facts)
                )
                .map(id =>
                  s"it writes $id, whose identity the bundle states as unresolved, and cites no fact that states it as unresolved (${ClaimRender.RuleVersion})"
                )
            case Right(_) =>
              Vector(
                s"the text is not the canonical rendering of its verified assertions (${ClaimRender.RuleVersion})"
              )
          }
      val covered = verified.flatMap(carried)
      // the claim's own citations are literal spans too (the descriptive context label lists them)
      val citedMasked = existing
        .sortBy(-_.length)
        .foldLeft(Option(d.text).getOrElse(""))((t, id) => t.replace(id, " "))
      // a canonical text writes only numbers of its verified assertions and of the cited facts'
      // state (the extent of a stored tie, rag-claim-render/2), so the number check applies to a
      // text that is not canonical
      val uncovered =
        if (textProblems.isEmpty) Vector.empty[String]
        else
          ClaimText
            .digits(ClaimText.withoutLiterals(citedMasked, verified, facts))
            .filterNot(n =>
              covered
                .exists(c => c == n || scala.util.Try(c.toDouble).toOption.exists(sameNumber(n, _)))
            )
      val falseTies = ties(d.text, facts)
      val (status, reasons) =
        if (existing.isEmpty)
          (VerificationStatus.UNSUPPORTED, Vector("cites no evidence ID of the bundle"))
        else if (checks.exists(_.outcome == "CONTRADICTED") || falseTies.nonEmpty)
          (
            VerificationStatus.CONFLICTING,
            checks.filter(_.outcome == "CONTRADICTED").map(c => s"${c.kind}: ${c.reason}") ++
              falseTies
          )
        else if (graphChecks.exists(_.outcome != "VERIFIED"))
          (
            VerificationStatus.UNSUPPORTED,
            graphChecks
              .filter(_.outcome != "VERIFIED")
              .map(c =>
                s"${c.kind}: ${c.outcome} (${c.reason}); a claim keeps only VERIFIED assertions (${RagVersions.Verifier})"
              )
          )
        else if (textProblems.nonEmpty)
          (
            VerificationStatus.UNSUPPORTED,
            textProblems.map(p => s"claim text not bound to its assertions: $p") ++
              (if (uncovered.isEmpty) Vector.empty
               else
                 Vector(
                   s"numbers not backed by a verified assertion: ${uncovered.distinct.mkString(", ")}"
                 ))
          )
        else if (
          graphChecks.nonEmpty && graphChecks.forall(
            _.outcome == "VERIFIED"
          ) && missing.isEmpty && !descriptive
        )
          (VerificationStatus.VERIFIED, Vector.empty)
        else if (
          graphChecks.exists(
            _.outcome == "VERIFIED"
          ) || descriptiveOnly
        )
          (
            VerificationStatus.PARTIALLY_SUPPORTED,
            (if (missing.nonEmpty)
               Vector(s"${missing.size} cited evidence ID(s) are not in the bundle")
             else Vector.empty) ++
              (if (descriptive)
                 Vector(
                   "descriptive context label: the cited semantic summaries are not checked against graph facts"
                 )
               else Vector.empty) ++
              graphChecks.filter(_.outcome != "VERIFIED").map(c => s"${c.kind}: ${c.reason}")
          )
        else
          (VerificationStatus.UNSUPPORTED, graphChecks.map(c => s"${c.kind}: ${c.reason}").distinct)
      VerifiedClaim(claimId, d, status, reasons, existing, missing, checks, uncovered)
    }
  }
}
