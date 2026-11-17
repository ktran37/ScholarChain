package org.scholarchain.rag.runtime

import java.text.Normalizer

import org.scholarchain.core.IdFormat
import org.scholarchain.rag.safety.{SafeText, UntrustedText}

/** The canonical rendering rule (`rag-claim-render/4`), part of `ClaimVerifier`
  * (`rag-claim-verifier/6`; Phase 9 repair 03, P9-F18 and P9-F19; repair 05, P9-F22, P9-F24,
  * P9-F09, P9-F26, P9-F17, P9-F23, P9-F25; repair 07, review round 1 findings 1, 5 and 6, P9-F29,
  * P9-F17 for every statement; Phase 11 repair 13, flagged merges).
  *
  * Changes from `/3` (Phase 11 repair 13; human decision "Flag it" on P11-R1-12, then "Carry it
  * through"): a researcher is also marked "identity unresolved" (key, "may refer to", ranking
  * entry) when a cited fact states that its stored identity is a flagged merge
  * (`MergeUncertainty.flagged`: a `LINKED` identity whose merge spans a pair the entity resolver
  * rejected); the state is read from the cited fact's merge uncertainty, never from the assertion
  * (`unresolvedIn`, `RankEntry.resolved`). A RESOLVED identity fact that is a flagged merge has no
  * rendering (the resolver never produces one), so the certainty of a flagged merge is never
  * stated. Every other form is unchanged; with no flagged merge in the cited facts every text
  * equals `/3`'s.
  *
  * Changes from `/2` (repair 07):
  *   - every stored or user string goes through the shared safe-text rule (`SafeText`,
  *     `rag-safe-text/1`): display names (`safeName` is `SafeText.name`, hardened against
  *     display-identical bypasses, P9-F29), publication titles (finding 1: an unsafe title is not
  *     written, the statement names the work ID only), the user's query name of a "may refer to"
  *     statement (finding 5: an unsafe one is replaced by "A name of the question") and ranking
  *     filter terms (`SafeText.filter`);
  *   - every researcher a statement writes whose identity, in a cited fact, is not LINKED or
  *     UNLINKED is marked: in the key as `NAME (ID, identity unresolved)` or `ID (identity
  *     unresolved)` (also for a name written as its ID), in a "may refer to" statement as `(ID,
  *     identity unresolved)` (P9-F17 applied to every claim, repair 06 observation R06-9). The
  *     state comes from the cited identity, ranking, coauthor-edge or path facts
  *     (`identityStatus`);
  *   - the neighbouring-communities statement states its completeness from the cited fact (finding
  *     6): an incomplete list is `In W, the coauthors of NAME are in these communities (incomplete:
  *     REASONS): ...` with REASONS from the fact (`more communities than listed`, `only the K
  *     strongest coauthors were read`, `M coauthors have no stored community`);
  *   - identifiers are written only in their own format: researcher IDs, work IDs, component and
  *     community IDs that do not pass `IdFormat` have no rendering (a stored record holds them as
  *     plain strings).
  *
  * A graph claim's text has exactly one admissible form: the canonical rendering of its VERIFIED
  * assertions, in the order the claim lists them (`canonical`). Any other text is UNSUPPORTED. The
  * meaning of the sentence is therefore a function of the assertions the verifier checked and of
  * the cited facts' state, not of the words a model writes; a model chooses and orders assertions
  * but cannot write free text, and nothing it writes is replaced.
  *
  * `render` is the form of a statement list; `canonical` is `render` plus the admissibility rules
  * below (a form can exist and still not be admissible, for example a lone `(continued)` ranking
  * statement). The verifier and the local model use `canonical`.
  *
  * Comparison: both texts are normalized (Unicode NFC, every run of white space to one space,
  * leading and trailing white space removed) and must then be equal, case- and
  * punctuation-sensitive.
  *
  * Parsing: the assertion list is read left to right as a sequence of statements. A statement is a
  * run of IDENTITY assertions followed by one HEAD; the longest tail of that run whose researcher
  * IDs appear, in order, among the researchers the head writes supplies their names; every other
  * IDENTITY of the run is its own identity statement. Statements are joined by one space. A list
  * that does not parse has no rendering, and the claim is UNSUPPORTED with the reason.
  *
  * Names (`/2`, human decision 2026-11-14, P9-F09 and P9-F26): a display name is written only when
  * it is safe (`safeName`): at most `MaxNameChars`, only letters, combining marks, spaces, `.`, `-`
  * and apostrophes, no digit, no rendering phrase (`RenderPhrases`) as a word, and no sentence end
  * followed by more text. Any other name is written as its researcher ID. Every written name is
  * paired with its ID in its statement, as `NAME (ID)`: a ranking entry writes it inline (a ranking
  * lists up to 15 names, each once); every other statement that writes a name ends with the key `
  * [researcher IDs: NAME1 (ID1), NAME2 (ID2)]` before its final period, so the sentence itself is
  * unchanged; identity statements already carry the ID. So no stored name can read as a statement,
  * and homonyms never render alike.
  *
  * Forms (W window, V value, NAME a name as above, KEY the researcher-ID key):
  *   - IDENTITY alone, with exactly one cited identity fact of that researcher: `NAME is researcher
  *     ID (resolution STATUS).` when the fact's decision is RESOLVED (STATUS from the fact), else
  *     `The name 'QUERY' may refer to NAME (ID).` (QUERY, the fact's query name; the candidates of
  *     an abstention).
  *   - METRIC run (same researcher and window): `In W, NAME has ITEMS KEY.`; an item is `V PHRASE`
  *     (`MetricPhrase`), except WEIGHTED_DEGREE in a list of two or more: `weighted degree V`;
  *     items are joined `a, b and c`.
  *   - METRIC MAXIMUM_COAUTHORS_ON_ONE_PAPER then PUBLICATION `maximumTeamWork` (one or more): `In
  *     W, the largest author team of NAME has V coauthors, on WORK1, WORK2 KEY.`
  *   - Ranking: CANDIDATE_COUNT, then entries RANK, METRIC (same researcher) and an optional
  *     IDENTITY (its name), at consecutive positions, all of one metric and window, with exactly
  *     one cited ranking fact of that metric and window: `Ranked by PHRASE in W over SCOPE FILTERS:
  *     ENTRIES.`, SCOPE `all N candidate researchers` when the cited ranking is complete and `N
  *     candidate researchers (the ranking is incomplete)` when it is not, FILTERS ` (f1, f2)` from
  *     the cited ranking or nothing. ENTRIES are `K. NAME (ID) (V)` joined by `; `; consecutive
  *     entries whose STORED values are equal form `positions A to B (tied at V, listed by
  *     researcher ID): NAME1 (ID1), NAME2 (ID2)` (an unsafe name is its ID alone). When the cited
  *     ranking holds more entries of that stored value than the statement lists (a partial tie,
  *     P9-F23), the item says so: `positions A to B (tied at V, listed by researcher ID): NAME1,
  *     NAME2 (part of the tie at positions C to D)`, or for one listed entry
  *     `K. NAME (ID) (V, part of the tie at positions C to D)`. An entry whose stored identity is
  *     not resolved (`RankEntry.identityResolved` false, P9-F17; a flagged merge from `/4`) writes
  *     `NAME (ID, identity unresolved)`. No KEY. Without CANDIDATE_COUNT the form is `Ranked by
  *     PHRASE in W (continued): ENTRIES.`; it is admissible only directly after the statement it
  *     continues, in the same claim, of the same cited ranking, at the next position (P9-F22). The
  *     parser joins consecutive entries into one statement, so in practice every ranking statement
  *     states its scope.
  *   - COAUTHOR: `In W, NAME1 coauthored V publications with NAME2 (FIRST-LAST) KEY.` (the
  *     parenthesis only with a year range).
  *   - PATH_LENGTH then either nothing or exactly K PATH_HOPs that chain from its first to its
  *     second researcher: `In W, NAME1 and NAME2 are connected by a coauthorship path of K hops: A
  *     to B (V joint publications, FIRST-LAST); B to C (...) KEY.` Names: the two ends, then the
  *     inner researchers in ID order. A PATH_HOP is never stated outside its path.
  *   - NO_PATH: `In W, no coauthorship path connects NAME1 and NAME2 within D hops KEY.`
  *   - COMPONENT then optional COMPONENT_SIZE: `In W, NAME is in connected component C, which has N
  *     researchers KEY.`; COMMUNITY then optional COMMUNITY_SIZE: `..., is in community C, which
  *     has N members KEY.` A size is never stated alone.
  *   - NEIGHBOR_COMMUNITY run listing every neighbouring community of the one cited fact in its
  *     order: `In W, the coauthors of NAME are in these communities: C1 (N1 coauthors), C2 (N2
  *     coauthors) KEY.`
  *   - BRIDGE `degree`, `crossCommunityDegree`, `otherCommunitiesTouched`, then optional
  *     `participationCoefficient` and `sampledBetweenness`, with exactly one cited bridge fact: `In
  *     W, NAME has direct degree D (collaboration breadth) and cross-community degree X touching O
  *     other communities; bridge importance: PC, SB KEY.` PC is `participation coefficient V`, or
  *     `no participation coefficient` only when the cited fact stores none (likewise SB, `sampled
  *     betweenness`); a value the fact stores and the claim omits has no rendering.
  *   - CORENESS: `In W, NAME has coreness V KEY.`
  *   - PUBLICATION `title`, then optional `year` and `authorCount` of the same work: `Publication
  *     WORK is titled "TITLE", year Y, N authors.`
  *
  * Numbers (`/2`, P9-F25): a numeric value is admissible only in canonical decimal form
  * (`CanonicalNumber`: no sign `+`, no leading zero, no exponent, no trailing zero after the point,
  * at most 4 decimals; `number` writes a stored value in it). The verifier also requires it to be
  * the canonical form of the stored value.
  *
  * Value-state phrases (`all`, `the ranking is incomplete`, the filters, the tie grouping and its
  * extent, `identity unresolved`, `no participation coefficient`, `no sampled betweenness`, the
  * complete neighbour list) are read from the cited fact, never from the assertion kind (P9-F19).
  *
  * Descriptive claims (`/2`, P9-F24): a claim whose only assertions are DESCRIPTION states no words
  * of its own. Its one admissible text is the context label of the semantic hits it cites
  * (`contextLabel`): it lists the cited evidence IDs as retrieved, descriptive context, not checked
  * against graph facts. No free text, no retrieved excerpt and no name is stated, so a descriptive
  * claim cannot state a coauthorship, identity, affiliation, membership, path, rank or metric in
  * any wording. A claim that mixes graph assertions with a DESCRIPTION has no rendering.
  */
object ClaimRender {

  val RuleVersion: String = "rag-claim-render/4"

  /** How each metric is written. */
  val MetricPhrase: Map[String, String] = Map(
    "PUBLICATION_COUNT" -> "publications",
    "DISTINCT_COAUTHOR_COUNT" -> "distinct coauthors",
    "TOTAL_COAUTHOR_OCCURRENCES" -> "total coauthor occurrences",
    "AVERAGE_COAUTHORS_PER_PAPER" -> "average coauthors per paper",
    "MAXIMUM_COAUTHORS_ON_ONE_PAPER" -> "coauthors on the largest team",
    "WEIGHTED_DEGREE" -> "weighted degree (joint publications summed over coauthors)",
    "BRIDGE_SCORE" -> "bridge score",
    "CORENESS" -> "coreness"
  )

  /** The bridge measures in their canonical order (the first three are required). */
  val BridgeOrder: Vector[String] = Vector(
    "degree",
    "crossCommunityDegree",
    "otherCommunitiesTouched",
    "participationCoefficient",
    "sampledBetweenness"
  )

  /** The longest display name that is written (a longer one is written as its researcher ID). */
  val MaxNameChars: Int = SafeText.MaxNameChars

  /** Words and phrases of the forms; a display name containing one as a word is written as its ID
    * (`SafeText.RenderPhrases`, one list for every safe-text kind).
    */
  val RenderPhrases: Vector[String] = SafeText.RenderPhrases

  /** A numeric value in canonical decimal form (see `number`). */
  val CanonicalNumber: scala.util.matching.Regex = "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]{0,3}[1-9])?".r

  /** The canonical form of a stored number: a whole number without a fraction, any other value
    * rounded half-even to 4 decimals with trailing zeros removed.
    */
  def number(d: Double): String =
    if (d.isNaN || d.isInfinite) d.toString
    else if (d.isWhole && math.abs(d) < 1e15) d.toLong.toString
    else
      BigDecimal(d)
        .setScale(4, BigDecimal.RoundingMode.HALF_EVEN)
        .bigDecimal
        .stripTrailingZeros
        .toPlainString

  private val Space = "(?U)\\s+".r

  /** The documented normalization: NFC, white-space runs to one space, trimmed. */
  def normalize(s: String): String =
    Space.replaceAllIn(Normalizer.normalize(Option(s).getOrElse(""), Normalizer.Form.NFC), " ").trim

  /** `text` is the canonical rendering `rendered` after normalization. */
  def same(text: String, rendered: String): Boolean = normalize(text) == normalize(rendered)

  /** The display name as written, or None when it is not safe (it is then written as the ID). */
  def safeName(name: String): Option[String] = SafeText.name(name)

  /** How a researcher is written: the safe display name, else the researcher ID. */
  def written(name: Option[String], researcherId: String): String =
    name.flatMap(safeName).getOrElse(researcherId)

  /** The identity states (stored status and merge uncertainty) the cited facts state for a
    * researcher.
    */
  def identityStates(id: String, facts: Vector[EvidenceFact]): Vector[(String, MergeUncertainty)] =
    facts.flatMap {
      case f: IdentityFact if f.researcherId == id =>
        Vector((f.resolutionStatus, f.mergeUncertainty))
      case f: RankingFact =>
        f.entries
          .filter(_.researcherId == id)
          .map(e => (e.identityStatus, e.identityMergeUncertainty))
      case f: CoauthorEdgeFact if f.coauthorId == id =>
        Vector((f.coauthorIdentityStatus, f.coauthorMergeUncertainty))
      case f: PathFact =>
        f.hops.filter(_.toId == id).map(h => (h.toIdentityStatus, h.toMergeUncertainty))
      case _ => Vector.empty
    }.distinct

  /** The identity statuses the cited facts state for a researcher. */
  def identityStatuses(id: String, facts: Vector[EvidenceFact]): Vector[String] =
    identityStates(id, facts).map(_._1).distinct

  /** A cited fact states that the researcher's identity is unresolved: its status is not LINKED or
    * UNLINKED (P9-F17), or it is a flagged merge (`/4`, Phase 11 repair 13).
    */
  def unresolvedIn(id: String, facts: Vector[EvidenceFact]): Boolean =
    identityStates(id, facts).exists((s, m) => !RankEntry.resolved(s, m))

  private val Unresolved = "identity unresolved"

  /** The researcher-ID key of a statement (empty when it names nobody safely and marks nobody): a
    * safe name with its ID, with the unresolved mark when a cited fact states one; a researcher
    * written as its ID with the mark alone.
    */
  private def key(pairs: Vector[(String, Option[String])], facts: Vector[EvidenceFact]): String = {
    val ks = pairs.distinctBy(_._1).flatMap { (id, n) =>
      val mark = unresolvedIn(id, facts)
      n.flatMap(safeName) match {
        case Some(x) => Some(if (mark) s"$x ($id, $Unresolved)" else s"$x ($id)")
        case None    => Option.when(mark)(s"$id ($Unresolved)")
      }
    }
    if (ks.isEmpty) "" else ks.mkString(" [researcher IDs: ", ", ", "]")
  }

  /** The one admissible text of a descriptive claim: the label of the semantic hits it cites. */
  def contextLabel(evidenceIds: Vector[String]): String =
    s"Semantic context (retrieved summaries, descriptive only, not checked against graph facts): ${evidenceIds.distinct
        .mkString(", ")}."

  private type R = Either[String, String]

  /** A ranking statement's metric, window, positions, and whether it states its scope. */
  private final case class Span(
      metric: String,
      window: String,
      first: Int,
      last: Int,
      headed: Boolean
  )

  /** One rendered statement. */
  private final case class Stmt(text: String, span: Option[Span])

  /** A head: where it ends, the researchers it writes (in order), names it carries itself (ranking
    * entries), its body (no final period; `nm` writes a researcher) and its ranking span.
    */
  private final case class Head(
      end: Int,
      names: Vector[String],
      own: Map[String, String],
      body: (String => String) => R,
      span: Option[Span] = None
  )

  /** The form of `assertions` (the claim's VERIFIED graph assertions, in order) given the facts the
    * claim cites, or why it has none. Admissibility is checked by `canonical`.
    */
  def render(assertions: Vector[ClaimAssertion], facts: Vector[EvidenceFact]): R =
    parse(assertions, facts).map(_.map(_.text).mkString(" "))

  /** The canonical rendering: the form, admissible (continuation placement, canonical numbers). */
  def canonical(assertions: Vector[ClaimAssertion], facts: Vector[EvidenceFact]): R =
    for {
      ss <- parse(assertions, facts)
      _ <- identifiers(assertions)
      _ <- numbers(assertions)
      _ <- continuations(ss)
    } yield ss.map(_.text).mkString(" ")

  private val NumericKinds: Set[AssertionKind] = {
    import AssertionKind.*
    Set(
      METRIC,
      RANK,
      CANDIDATE_COUNT,
      COAUTHOR,
      PATH_LENGTH,
      PATH_HOP,
      NO_PATH,
      COMPONENT_SIZE,
      COMMUNITY_SIZE,
      NEIGHBOR_COMMUNITY,
      BRIDGE,
      CORENESS
    )
  }

  private def numeric(a: ClaimAssertion): Boolean =
    NumericKinds(a.kind) ||
      (a.kind == AssertionKind.PUBLICATION && a.metric.exists(Set("year", "authorCount")))

  private def numbers(as: Vector[ClaimAssertion]): Either[String, Unit] =
    as.filter(numeric).flatMap(_.value).find(v => !CanonicalNumber.matches(v)) match {
      case Some(v) =>
        Left(
          s"the value ${shown(v)} is not in canonical decimal form (no sign, leading zero, exponent or trailing zero; at most 4 decimals)"
        )
      case None => Right(())
    }

  /** Identifiers are written only in their own format (`/3`): stored records hold them as strings.
    */
  private def identifiers(as: Vector[ClaimAssertion]): Either[String, Unit] = {
    import AssertionKind.*
    val bad = as.flatMap { a =>
      (a.researcherId.toVector ++ a.otherResearcherId.toVector)
        .filterNot(IdFormat.isResearcherId)
        .map(_ => "a researcher ID") ++
        a.workId.toVector.filterNot(IdFormat.isWorkId).map(_ => "a work ID") ++
        (a.kind match {
          case COMPONENT => a.value.filterNot(IdFormat.isComponentId).map(_ => "a component ID")
          case COMMUNITY => a.value.filterNot(IdFormat.isCommunityId).map(_ => "a community ID")
          case NEIGHBOR_COMMUNITY =>
            a.metric.filterNot(IdFormat.isCommunityId).map(_ => "a community ID")
          case _ => None
        })
    }
    bad.headOption match {
      case Some(what) =>
        Left(s"$what is not in its identifier format, so it is not written (${RuleVersion})")
      case None => Right(())
    }
  }

  private val NumberLike = "^[0-9eE.+-]{1,24}$".r

  /** A model-written value as a reason quotes it: only when it is number-like (a reason reaches the
    * answer's uncertainty text and the audit, so it never carries free model text).
    */
  def shown(v: String): String =
    if (v != null && NumberLike.matches(v)) s"'$v'" else "a value that is not a number"

  private def continuations(ss: Vector[Stmt]): Either[String, Unit] =
    ss.indices.find { i =>
      ss(i).span.exists(s =>
        !s.headed && !(i > 0 && ss(i - 1).span.exists(p =>
          p.metric == s.metric && p.window == s.window && p.last + 1 == s.first
        ))
      )
    } match {
      case Some(_) =>
        Left(
          "a '(continued)' ranking statement is admissible only directly after the statement it continues, in the same claim, of the same cited ranking; a ranking statement states its scope (CANDIDATE_COUNT first): candidate count, filters and completeness of the cited ranking"
        )
      case None => Right(())
    }

  private def parse(
      as: Vector[ClaimAssertion],
      facts: Vector[EvidenceFact]
  ): Either[String, Vector[Stmt]] =
    if (as.isEmpty) Left("no verified assertion to render")
    else if (as.exists(_.kind == AssertionKind.DESCRIPTION))
      Left(
        "a DESCRIPTION assertion is not rendered in a graph claim; a descriptive claim's text is the context label of its cited semantic hits"
      )
    else statements(as, facts, 0, Vector.empty)

  @annotation.tailrec
  private def statements(
      as: Vector[ClaimAssertion],
      facts: Vector[EvidenceFact],
      i: Int,
      acc: Vector[Stmt]
  ): Either[String, Vector[Stmt]] =
    if (i >= as.size) Right(acc)
    else {
      val j = as.indexWhere(_.kind != AssertionKind.IDENTITY, i) match {
        case -1 => as.size
        case x  => x
      }
      val run = as.slice(i, j)
      if (j == as.size) all(run.map(identityStatement(_, facts))).map(acc ++ _.map(Stmt(_, None)))
      else
        head(as, j, facts) match {
          case Left(why) => Left(s"assertion ${j + 1} (${as(j).kind}): $why")
          case Right(h)  =>
            val k = nameTail(run, h.names)
            val own = run.takeRight(k)
            val names =
              h.own ++ own.map(x => x.researcherId.get -> x.value.getOrElse(x.researcherId.get))
            def nm(id: String) = written(names.get(id), id)
            val rendered = for {
              ids <- all(run.dropRight(k).map(identityStatement(_, facts)))
              b <- h.body(nm)
            } yield ids.map(Stmt(_, None)) :+ Stmt(
              b + key(h.names.map(id => id -> names.get(id)), facts) + ".",
              h.span
            )
            rendered match {
              case Left(why) => Left(why)
              case Right(ss) => statements(as, facts, h.end, acc ++ ss)
            }
        }
    }

  private def all[A](rs: Vector[Either[String, A]]): Either[String, Vector[A]] =
    rs.collectFirst { case Left(w) => w }.toLeft(rs.collect { case Right(x) => x })

  /** The longest tail of `run` whose researcher IDs are, in order, a subsequence of `names`. */
  private def nameTail(run: Vector[ClaimAssertion], names: Vector[String]): Int =
    (math.min(run.size, names.size) to 0 by -1).find { k =>
      val ids = run.takeRight(k).map(_.researcherId)
      ids.forall(_.isDefined) && {
        var p = 0
        ids.flatten.forall { id =>
          val at = names.indexOf(id, p)
          if (at < 0) false else { p = at + 1; true }
        }
      }
    }.get

  private def identityStatement(a: ClaimAssertion, facts: Vector[EvidenceFact]): R =
    (a.researcherId, a.value) match {
      case (Some(r), Some(n)) =>
        one(
          facts.collect { case f: IdentityFact if f.researcherId == r => f },
          s"identity fact of $r (an IDENTITY that names nobody in the statement after it is an identity statement)"
        ).flatMap(f =>
          // the form follows the cited fact's decision, never the assertion (P9-F19)
          if (f.decision == "RESOLVED")
            // a RESOLVED identity is never a flagged merge (rag-identity-resolution/3); a fact
            // that states both has no form, so the certainty of a flagged merge is never stated
            if (f.mergeUncertainty != null && f.mergeUncertainty.flagged)
              Left(
                s"the identity fact of $r is RESOLVED and a flagged merge; a flagged merge is never stated as resolved"
              )
            else
              Right(s"${written(Some(n), r)} is researcher $r (resolution ${f.resolutionStatus}).")
          else {
            // the user's query name only when safe (review round 1 finding 5); the mark from the
            // cited fact's stored status and merge uncertainty (P9-F17; /4)
            val q = SafeText.queryName(f.queryName).fold(QueryUnsafe)(x => s"The name '$x'")
            val mark =
              if (RankEntry.resolved(f.resolutionStatus, f.mergeUncertainty)) ""
              else s", $Unresolved"
            val nm = written(Some(n), r)
            Right(
              if (nm == r) s"$q may refer to $r${if (mark.isEmpty) "" else s" ($Unresolved)"}."
              else s"$q may refer to $nm ($r$mark)."
            )
          }
        )
      case _ =>
        Left(
          "an IDENTITY that names nobody in the statement after it needs a researcher and a name"
        )
    }

  /** Stands for an unsafe query name in a "may refer to" statement. */
  val QueryUnsafe: String = "A name of the question"

  private def need[A](o: Option[A], what: String): Either[String, A] =
    o.toRight(s"$what is required")

  private def join(items: Vector[String]): String =
    if (items.size <= 1) items.mkString else items.init.mkString(", ") + " and " + items.last

  private def like(x: ClaimAssertion, k: AssertionKind, r: Option[String], w: Option[String]) =
    x.kind == k && x.researcherId == r && x.window == w

  /** The run of assertions from `from` that satisfy `p`. */
  private def runOf(as: Vector[ClaimAssertion], from: Int)(p: ClaimAssertion => Boolean): Int =
    as.indexWhere(x => !p(x), from) match { case -1 => as.size; case e => e }

  private def simple(end: Int, names: Vector[String])(body: (String => String) => String): Head =
    Head(end, names, Map.empty, nm => Right(body(nm)))

  private def head(
      as: Vector[ClaimAssertion],
      j: Int,
      facts: Vector[EvidenceFact]
  ): Either[String, Head] = {
    import AssertionKind.*
    val a = as(j)
    a.kind match {
      case METRIC
          if a.metric.contains("MAXIMUM_COAUTHORS_ON_ONE_PAPER") && j + 1 < as.size &&
            as(j + 1).kind == PUBLICATION && as(j + 1).metric.contains("maximumTeamWork") =>
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          v <- need(a.value, "value")
          end = runOf(as, j + 1)(x =>
            like(x, PUBLICATION, a.researcherId, a.window) && x.metric.contains("maximumTeamWork")
          )
          works <- all(as.slice(j + 1, end).map(x => need(x.workId, "workId")))
        } yield simple(end, Vector(r))(nm =>
          s"In $w, the largest author team of ${nm(r)} has $v coauthors, on ${works.mkString(", ")}"
        )
      case METRIC =>
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          end = runOf(as, j)(x => like(x, METRIC, a.researcherId, a.window))
          run = as.slice(j, end)
          parts <- all(run.map { x =>
            for {
              m <- need(x.metric, "metric")
              p <- MetricPhrase.get(m).toRight(s"no phrase for metric $m")
              v <- need(x.value, "value")
            } yield if (m == "WEIGHTED_DEGREE" && run.size > 1) s"weighted degree $v" else s"$v $p"
          })
        } yield simple(end, Vector(r))(nm => s"In $w, ${nm(r)} has ${join(parts)}")
      case RANK | CANDIDATE_COUNT => ranking(as, j, facts)
      case COAUTHOR               =>
        for {
          r <- need(a.researcherId, "researcherId")
          o <- need(a.otherResearcherId, "otherResearcherId")
          w <- need(a.window, "window")
          v <- need(a.value, "value")
        } yield simple(j + 1, Vector(r, o))(nm =>
          s"In $w, ${nm(r)} coauthored $v publications with ${nm(o)}${a.yearRange
              .fold("")(y => s" ($y)")}"
        )
      case PATH_LENGTH =>
        for {
          s <- need(a.researcherId, "researcherId")
          t <- need(a.otherResearcherId, "otherResearcherId")
          w <- need(a.window, "window")
          v <- need(a.value, "value")
          end = runOf(as, j + 1)(x => x.kind == PATH_HOP && x.window == a.window)
          hops = as.slice(j + 1, end)
          parts <- all(hops.map { h =>
            for {
              x <- need(h.researcherId, "researcherId of a PATH_HOP")
              y <- need(h.otherResearcherId, "otherResearcherId of a PATH_HOP")
              c <- need(h.value, "value of a PATH_HOP")
              yr <- need(h.yearRange, "yearRange of a PATH_HOP")
            } yield (x, y, c, yr)
          })
          _ <- {
            val chained = parts.isEmpty || (
              v.toIntOption.contains(parts.size) && parts.head._1 == s && parts.last._2 == t &&
                parts.sliding(2).forall {
                  case Vector(p, q) => p._2 == q._1
                  case _            => true
                }
            )
            if (chained) Right(())
            else
              Left(
                s"the PATH_HOPs do not form the stated path of $v hops from $s to $t in order"
              )
          }
        } yield {
          val inner = parts.flatMap(p => Vector(p._1, p._2)).distinct.filterNot(Set(s, t)).sorted
          simple(end, Vector(s, t) ++ inner)(nm =>
            s"In $w, ${nm(s)} and ${nm(t)} are connected by a coauthorship path of $v hops" +
              (if (parts.isEmpty) ""
               else
                 ": " + parts
                   .map((x, y, c, yr) => s"${nm(x)} to ${nm(y)} ($c joint publications, $yr)")
                   .mkString("; "))
          )
        }
      case PATH_HOP => Left("a PATH_HOP is stated only inside its path, after its PATH_LENGTH")
      case NO_PATH  =>
        for {
          s <- need(a.researcherId, "researcherId")
          t <- need(a.otherResearcherId, "otherResearcherId")
          w <- need(a.window, "window")
          v <- need(a.value, "value")
        } yield simple(j + 1, Vector(s, t))(nm =>
          s"In $w, no coauthorship path connects ${nm(s)} and ${nm(t)} within $v hops"
        )
      case COMPONENT | COMMUNITY =>
        val (size, what, unit) =
          if (a.kind == COMPONENT) (COMPONENT_SIZE, "connected component", "researchers")
          else (COMMUNITY_SIZE, "community", "members")
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          c <- need(a.value, "value")
          sized = j + 1 < as.size && like(as(j + 1), size, a.researcherId, a.window)
          n <- if (sized) need(as(j + 1).value, "value of the size").map(Some(_)) else Right(None)
        } yield simple(if (sized) j + 2 else j + 1, Vector(r))(nm =>
          s"In $w, ${nm(r)} is in $what $c${n.fold("")(x => s", which has $x $unit")}"
        )
      case COMPONENT_SIZE | COMMUNITY_SIZE =>
        Left("a size is stated only after its COMPONENT or COMMUNITY")
      case NEIGHBOR_COMMUNITY =>
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          end = runOf(as, j)(x => like(x, NEIGHBOR_COMMUNITY, a.researcherId, a.window))
          listed <- all(as.slice(j, end).map(x => need(x.metric, "metric (community ID)")))
            .flatMap(ids => all(as.slice(j, end).map(x => need(x.value, "value"))).map(ids.zip(_)))
          fact <- one(
            facts.collect {
              case f: NeighborCommunitiesFact if f.researcherId == r && f.window == w => f
            },
            "neighbour-communities fact"
          )
          _ <-
            if (listed.map(_._1) == fact.neighbors.map(_.communityId)) Right(())
            else
              Left(
                "'are in these communities' lists every neighbouring community of the cited fact, in its order"
              )
        } yield simple(end, Vector(r))(nm =>
          s"In $w, the coauthors of ${nm(r)} are in these communities${neighbourScope(fact)}: ${listed.map((c, v) => s"$c ($v coauthors)").mkString(", ")}"
        )
      case BRIDGE =>
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          end0 = runOf(as, j)(x => like(x, BRIDGE, a.researcherId, a.window))
          run = as.slice(j, math.min(end0, j + BridgeOrder.size))
          ms = run.map(_.metric.getOrElse(""))
          take <- {
            // the three required measures, then participationCoefficient, then sampledBetweenness
            val k0 = 3
            val k1 = if (ms.lift(k0).contains(BridgeOrder(3))) k0 + 1 else k0
            val k2 = if (ms.lift(k1).contains(BridgeOrder(4))) k1 + 1 else k1
            if (ms.take(3) == BridgeOrder.take(3)) Right(k2)
            else
              Left(
                "a bridge statement lists degree, crossCommunityDegree and otherCommunitiesTouched, then optionally participationCoefficient and sampledBetweenness, in that order"
              )
          }
          values <- all(run.take(take).map(x => need(x.value, "value")))
          fact <- one(
            facts.collect {
              case f: BridgeFact if f.researcherId == r && f.window == w => f
            },
            "bridge fact"
          )
          byMetric = ms.take(take).zip(values).toMap
          pc <- state(
            byMetric.get("participationCoefficient"),
            fact.participationCoefficient,
            "participation coefficient"
          )
          sb <- state(
            byMetric.get("sampledBetweenness"),
            fact.sampledBetweenness,
            "sampled betweenness"
          )
        } yield simple(j + take, Vector(r))(nm =>
          s"In $w, ${nm(r)} has direct degree ${values(0)} (collaboration breadth) and cross-community degree ${values(1)} touching ${values(2)} other communities; bridge importance: $pc, $sb"
        )
      case CORENESS =>
        for {
          r <- need(a.researcherId, "researcherId")
          w <- need(a.window, "window")
          v <- need(a.value, "value")
        } yield simple(j + 1, Vector(r))(nm => s"In $w, ${nm(r)} has coreness $v")
      case PUBLICATION if a.metric.contains("title") =>
        for {
          work <- need(a.workId, "workId")
          title <- need(a.value, "value (title)")
          end = runOf(as, j + 1)(x =>
            x.kind == PUBLICATION && x.workId == a.workId &&
              (x.metric.contains("year") || x.metric.contains("authorCount"))
          )
          rest = as.slice(j + 1, end)
          ok = rest.map(_.metric.get) match {
            case Vector() | Vector("year") | Vector("authorCount") |
                Vector("year", "authorCount") =>
              true
            case _ => false
          }
          _ <- if (ok) Right(()) else Left("a publication lists title, then year, then authorCount")
          vs <- all(rest.map(x => need(x.value, "value")))
        } yield {
          val m = rest.map(_.metric.get).zip(vs).toMap
          val extra = m.get("year").fold("")(y => s", year $y") +
            m.get("authorCount").fold("")(c => s", $c authors")
          // a stored title only when safe (review round 1 finding 1); else the work ID only
          simple(end, Vector.empty)(_ =>
            SafeText.title(title) match {
              case Some(t) => s"Publication $work is titled \"$t\"" + extra
              case None    => s"Publication $work$extra ($TitleUnsafe)"
            }
          )
        }
      case PUBLICATION =>
        Left(
          "a publication statement starts with its title; a largest-team work follows its MAXIMUM_COAUTHORS_ON_ONE_PAPER METRIC"
        )
      case IDENTITY | DESCRIPTION => Left("not a statement head")
    }
  }

  /** The completeness of a neighbouring-communities list, from the fact (finding 6, P9-F19). */
  def neighbourScope(f: NeighborCommunitiesFact): String = {
    val reasons = Vector(
      Option.when(!f.neighborsComplete)("more communities than listed"),
      Option.when(!f.coauthorsComplete)(
        s"only the ${f.coauthorsConsidered} strongest coauthors were read"
      ),
      Option.when(f.coauthorsWithoutCommunity > 0)(
        s"${f.coauthorsWithoutCommunity} coauthors have no stored community"
      )
    ).flatten
    if (reasons.isEmpty) "" else reasons.mkString(" (incomplete: ", "; ", ")")
  }

  /** The list is every community of every coauthor of the window. */
  def neighboursComplete(f: NeighborCommunitiesFact): Boolean = neighbourScope(f).isEmpty

  /** Stands for an unsafe stored title. */
  val TitleUnsafe: String = "stored title not shown: not safe text"

  private def one[A](xs: Vector[A], what: String): Either[String, A] =
    xs.distinct match {
      case Vector(x) => Right(x)
      case Vector()  => Left(s"no cited $what")
      case _         => Left(s"more than one cited $what")
    }

  /** A bridge measure as stated: its value, or "no ..." only when the fact stores none. */
  private def state(asserted: Option[String], stored: Option[Double], what: String): R =
    (asserted, stored) match {
      case (Some(v), _)    => Right(s"$what $v")
      case (None, None)    => Right(s"no $what")
      case (None, Some(_)) =>
        Left(
          s"the cited bridge fact stores a $what; it is stated with its value, never as 'no $what'"
        )
    }

  private def ranking(
      as: Vector[ClaimAssertion],
      j: Int,
      facts: Vector[EvidenceFact]
  ): Either[String, Head] = {
    import AssertionKind.*
    val a = as(j)
    val cc = Option.when(a.kind == CANDIDATE_COUNT)(a)
    val start = if (cc.isDefined) j + 1 else j
    def key(x: ClaimAssertion) = x.metric == a.metric && x.window == a.window
    // entries: RANK, METRIC of the same researcher, optional IDENTITY of the same researcher
    @annotation.tailrec
    def entries(
        p: Int,
        acc: Vector[(ClaimAssertion, ClaimAssertion, Option[ClaimAssertion])]
    ): Either[String, (Int, Vector[(ClaimAssertion, ClaimAssertion, Option[ClaimAssertion])])] =
      if (p < as.size && as(p).kind == RANK && key(as(p))) {
        val rk = as(p)
        if (
          p + 1 >= as.size || !(as(p + 1).kind == METRIC && key(as(p + 1)) &&
            as(p + 1).researcherId == rk.researcherId)
        )
          Left("each RANK is followed by the METRIC of the same researcher, metric and window")
        else {
          val id =
            Option.when(
              p + 2 < as.size && as(p + 2).kind == IDENTITY && as(
                p + 2
              ).researcherId == rk.researcherId
            )(as(p + 2))
          entries(p + 2 + id.size, acc :+ (rk, as(p + 1), id))
        }
      } else Right((p, acc))
    for {
      m <- need(a.metric, "metric")
      w <- need(a.window, "window")
      found <- entries(start, Vector.empty)
      (end, es) = found
      _ <- if (es.nonEmpty) Right(()) else Left("a ranking statement lists at least one RANK entry")
      ids <- all(es.map((r, _, _) => need(r.researcherId, "researcherId of a RANK")))
      ranks <- all(
        es.map((r, _, _) => r.value.flatMap(_.trim.toIntOption).toRight("an integer RANK value"))
      )
      _ <-
        if (ranks.sliding(2).forall { case Vector(x, y) => y == x + 1; case _ => true }) Right(())
        else Left("the listed ranking positions are not consecutive")
      fact <- one(
        facts.collect { case f: RankingFact if f.metric == m && f.window == w => f },
        s"ranking fact of $m in $w"
      )
      stored <- all(
        ids.map(id =>
          fact.entries
            .find(_.researcherId == id)
            .toRight("a listed researcher is not in the cited ranking")
        )
      )
      values <- all(es.map((_, v, _) => need(v.value, "value of the METRIC")))
      count <- cc.fold[Either[String, Option[String]]](Right(None))(c =>
        need(c.value, "value of the CANDIDATE_COUNT").map(Some(_))
      )
    } yield {
      val own = es.flatMap((_, _, id) => id.flatMap(x => x.researcherId.zip(x.value))).toMap
      // rows: position, researcher, value as asserted, the stored entry
      val rows = es.indices.map(i => (ranks(i), ids(i), values(i), stored(i))).toVector
      val groups = rows.foldLeft(Vector.empty[Vector[(Int, String, String, RankEntry)]]) {
        (gs, e) =>
          gs.lastOption match {
            case Some(g) if g.head._4.value == e._4.value => gs.init :+ (g :+ e)
            case _                                        => gs :+ Vector(e)
          }
      }
      val phrase = MetricPhrase.getOrElse(m, m)
      def body(nm: String => String): R = {
        // the state of each entry's identity comes from the cited ranking (P9-F17)
        // a ranking lists up to 15 names, so each carries its ID inline, `NAME (ID)`; the state of
        // its identity comes from the cited ranking (P9-F17)
        def who(id: String, e: RankEntry) = {
          val n = nm(id)
          val mark = if (e.identityResolved) "" else "identity unresolved"
          if (n == id) n + (if (mark.isEmpty) "" else s" ($mark)")
          else s"$n ($id${if (mark.isEmpty) "" else ", " + mark})"
        }
        val listed = groups
          .map { g =>
            // the stored tie of this value in the cited ranking (P9-F23)
            val tie = fact.entries.filter(_.value == g.head._4.value).map(_.rank)
            val partial = tie.size > g.size
            val extent = s"part of the tie at positions ${tie.min} to ${tie.max}"
            g match {
              case Vector((k, id, v, e)) =>
                if (partial) s"$k. ${who(id, e)} ($v, $extent)" else s"$k. ${who(id, e)} ($v)"
              case _ =>
                s"positions ${g.head._1} to ${g.last._1} (tied at ${g.head._3}, listed by researcher ID): " +
                  g.map((_, id, _, e) => who(id, e)).mkString(", ") +
                  (if (partial) s" ($extent)" else "")
            }
          }
          .mkString("; ")
        Right(count match {
          case Some(n) =>
            val scope =
              if (fact.complete) s"all $n candidate researchers"
              else s"$n candidate researchers (the ranking is incomplete)"
            val filters =
              if (fact.filters.isEmpty) ""
              else s" (${fact.filters.map(SafeText.filter).mkString(", ")})"
            s"Ranked by $phrase in $w over $scope$filters: $listed"
          case None => s"Ranked by $phrase in $w (continued): $listed"
        })
      }
      // no statement key: every entry carries its ID inline
      Head(end, Vector.empty, own, body, Some(Span(m, w, ranks.head, ranks.last, cc.isDefined)))
    }
  }
}
