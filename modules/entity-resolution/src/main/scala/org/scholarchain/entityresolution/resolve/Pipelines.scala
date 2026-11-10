package org.scholarchain.entityresolution.resolve

import org.scholarchain.core.*
import org.scholarchain.entityresolution.features.*
import org.scholarchain.entityresolution.ids.*
import org.scholarchain.entityresolution.model.*
import org.scholarchain.entityresolution.norm.{NameParser, NameScript, Normalizer}
import org.scholarchain.entityresolution.policy.{LoadedPolicy, TaskPolicy}
import org.scholarchain.entityresolution.run.RunContext

/** A deterministic bibliographic rule that fired. `id` is stable and appears in `rulesFired`. */
final case class RuleHit(id: String, outcome: MatchOutcome, reason: String)

/** Why a RESEARCHER_IDENTITY pair is held by the script safety guard (`er-resolve/7`, human
  * decision H3 option b). A script difference is transliteration or translation uncertainty, not
  * evidence about identity, so a guarded pair is never accepted or rejected on names, a score or a
  * rule that rests on the shared work or position. Only a validated exact researcher identifier
  * agreement (or an authoritative identifier conflict) decides it.
  *
  *   - `DIFFERENT_SCRIPT_SETS`: the sets of letter scripts of the two cleaned names differ (Latin
  *     vs Han, Han vs Kana, Han+Latin vs Han, ...). `Common` and `Inherited` are not scripts.
  *   - `MIXED_ALPHABETIC_SCRIPT`: both names are alphabetic (Latin, Greek or Cyrillic) and the same
  *     set holds more than one script (a homoglyph risk); kept from `er-resolve/3`.
  *   - `UNKNOWN_SCRIPT`: at least one name has no letter of a classifiable script (digits, symbols,
  *     emoji, only Common or Inherited letters).
  */
enum ScriptGuard { case DIFFERENT_SCRIPT_SETS, MIXED_ALPHABETIC_SCRIPT, UNKNOWN_SCRIPT }

/** One pair's result.
  *
  * @param probabilistic
  *   the score of the feature vector (always computed, for audit, whatever path decided)
  * @param shadowOutcome
  *   the outcome the OTHER evidence would give: for an exact-identifier decision the rules and
  *   score with the identifiers masked; for a deterministic decision the score outcome; none for a
  *   probabilistic decision
  * @param disagreement
  *   true when the decision and the shadow outcome are opposite (ACCEPTED vs REJECTED, or an
  *   identifier CONFLICT where the other evidence says ACCEPTED). Disagreements go to human review;
  *   the decision is never changed by the shadow.
  * @param crossScriptGuarded
  *   true when the pair is guarded (`ScriptGuard`) and the outcome a score or a rule would have
  *   given (ACCEPTED or REJECTED) is withheld: the decision is UNRESOLVED by RI-GUARD-CROSS-SCRIPT
  *   on the DETERMINISTIC path and `shadowOutcome` holds the withheld outcome. The resolver does
  *   not send such a pair to the LLM stage, and a model verdict never counts as independent
  *   evidence (human decision H3, option b).
  * @param crossScriptInBand
  *   true when the pair is guarded, no identifier or rule decided it, and its score is strictly
  *   inside the unresolved band (PROBABILISTIC UNRESOLVED). The resolver does not send it to the
  *   LLM stage either.
  */
final case class PairResult(
    decision: ResolutionDecision,
    idComparison: IdComparison,
    probabilistic: ScoreResult,
    shadowOutcome: Option[MatchOutcome],
    disagreement: Boolean,
    rule: Option[RuleHit],
    crossScriptGuarded: Boolean = false,
    crossScriptInBand: Boolean = false
)

trait PairPipeline[V <: ResolvableView] {
  def task: ResolutionTask
  def policy: LoadedPolicy
  def builder: DecisionBuilder

  /** Resolves one pair. The two views may be given in either order; the result is the same. */
  def resolve(
      a: V,
      b: V,
      inputRecordId: Option[String] = None
  ): Either[Vector[Violation], PairResult]
}

object DecisionBuilder {

  /** Provenance `ruleVersion` of every decision and link (CLAUDE.md rule 3): the policy, the
    * feature and identifier-rule versions AND the code that produced the bytes: the resolver
    * (`Resolver.CodeVersion`), the normalizer and the CJK name keys. Two code versions that give
    * different outcomes therefore never carry the same `ruleVersion` (the core contract only
    * requires a non-blank value, so the longer string is valid). The decision ID is still a
    * function of task, endpoints and policy version only.
    */
  def ruleVersionOf(p: TaskPolicy): String =
    Vector(
      p.version,
      FeatureDefs.Version,
      IdRules.Version,
      org.scholarchain.entityresolution.run.Resolver.CodeVersion,
      Normalizer.Version,
      org.scholarchain.entityresolution.blocking.CjkNameKeys.Version
    ).mkString("+")
}

/** Builds and validates `ResolutionDecision` records for one task and policy. */
final class DecisionBuilder(
    val task: ResolutionTask,
    val policy: LoadedPolicy,
    val ctx: RunContext
) {

  def ruleVersion: String = DecisionBuilder.ruleVersionOf(policy.policy)

  def provenance(recordId: String, evidence: Vector[DecisionEvidence]): Provenance =
    Provenance(
      schemaVersion = SchemaVersions.ResolutionDecision.current,
      sourceDataset = SourceType.DERIVED,
      sourceVersion = ctx.sourceVersion,
      sourceRecordId = recordId,
      inputPath = ctx.inputPath,
      ruleVersion = ruleVersion,
      runId = ctx.runId,
      outputPath = None,
      counters = Map(
        "featuresPresent" -> evidence.count(_.status == FeatureStatus.PRESENT).toLong,
        "featuresMissing" -> evidence.count(_.status == FeatureStatus.MISSING).toLong
      ),
      textHash = None
    )

  def commonRules(extra: Vector[String]): Vector[String] =
    extra ++ Vector(s"policy.sha256=${policy.hash.stripPrefix("sha256:")}", FeatureDefs.Version)

  def build(
      leftId: String,
      rightId: String,
      path: ResolutionPath,
      outcome: MatchOutcome,
      score: Option[Double],
      evidence: Vector[DecisionEvidence],
      rulesFired: Vector[String],
      reasonCodes: Vector[String],
      recordId: String,
      modelVersion: Option[String] = None,
      promptVersion: Option[String] = None
  ): Either[Vector[Violation], ResolutionDecision] =
    for {
      pair <- PairOrder.canonical(leftId, rightId).left.map(Vector(_))
      id <- StableIds
        .resolutionDecisionId(task, pair._1, pair._2, policy.policy.version)
        .left
        .map(Vector(_))
      d = ResolutionDecision(
        decisionId = id,
        task = task,
        candidateId = None,
        leftId = pair._1,
        rightId = pair._2,
        path = path,
        outcome = outcome,
        score = score,
        thresholds = score.map(_ => policy.policy.thresholds),
        evidence = evidence,
        rulesFired = commonRules(rulesFired),
        reasonCodes = reasonCodes,
        policyVersion = policy.policy.version,
        featureVersion = FeatureDefs.Version,
        modelVersion = modelVersion,
        promptVersion = promptVersion,
        decidedAt = ctx.decidedAt,
        runId = ctx.runId,
        provenance = provenance(recordId, evidence)
      )
      vs = summon[Validator[ResolutionDecision]].validate(d)
      ok <- Either.cond(vs.isEmpty, d, vs)
    } yield ok
}

private[resolve] final class Engine[V <: ResolvableView](
    val task: ResolutionTask,
    val policy: LoadedPolicy,
    val builder: DecisionBuilder,
    featuresOf: (V, V) => Vector[DecisionEvidence],
    rulesOf: (V, V, Vector[DecisionEvidence]) => Option[RuleHit],
    guardOf: (V, V) => Option[ScriptGuard] = (_: V, _: V) => None,
    structuralRules: Set[String] = Set.empty
) extends PairPipeline[V] {

  private val pol: TaskPolicy = policy.policy

  private def probOutcome(score: Double): MatchOutcome =
    if (score >= pol.thresholds.accept) MatchOutcome.ACCEPTED
    else if (score <= pol.thresholds.reject) MatchOutcome.REJECTED
    else MatchOutcome.UNRESOLVED

  private def masked(ev: Vector[DecisionEvidence]): Vector[DecisionEvidence] =
    ev.map { e =>
      if (e.feature == "external.ids")
        DecisionEvidence.missing(
          "external.ids",
          Some("masked for the identifier-free audit outcome"),
          e.sourceIds
        )
      else e
    }

  def resolve(
      a: V,
      b: V,
      inputRecordId: Option[String] = None
  ): Either[Vector[Violation], PairResult] =
    if (a.id == b.id)
      Left(
        Vector(
          Violation(
            ViolationCode.INVALID_PAIR_ORDER,
            "$",
            s"self pair '${a.id}' is not a valid pair"
          )
        )
      )
    else {
      val (l, r) = if (a.id.compareTo(b.id) < 0) (a, b) else (b, a)
      val idc = IdRules.compare(task, l.ids, r.ids)
      val ev = featuresOf(l, r)
      val prob = Scoring.score(ev, pol)
      val rule = rulesOf(l, r, ev)
      val recordId = inputRecordId.getOrElse(s"${l.ref}|${r.ref}")
      val idRules = idc.agreements.map(x => s"${IdRules.Version}:AGREE:${x.kind}") ++
        idc.conflicts.map(x => s"${IdRules.Version}:CONFLICT:${x.kind}")
      val guard = guardOf(l, r)
      // two distinct author positions of one source record (positions exist on mentions only)
      val sameRecordDistinct = (l, r) match {
        case (m1: MentionView, m2: MentionView) =>
          m1.sameSourceRecord(m2) && m1.position != m2.position
        case _ => false
      }
      // a structural rule (same source record, DBLP homonym suffix) does not rest on the names and
      // is not held by the script guard; every other rule and the score are
      def held(ruleId: Option[String]): Boolean =
        guard.isDefined && !ruleId.exists(structuralRules.contains)
      // the identifier-free audit outcome applies the same guard as the decision: a held pair has
      // no identifier-free ACCEPT or REJECT, so it cannot disagree with an identifier decision
      def idFree: MatchOutcome =
        rule match {
          case Some(h) => if (held(Some(h.id))) MatchOutcome.UNRESOLVED else h.outcome
          case None    =>
            val o = probOutcome(Scoring.score(masked(ev), pol).score)
            if (held(None)) MatchOutcome.UNRESOLVED else o
        }

      def mk(
          path: ResolutionPath,
          outcome: MatchOutcome,
          score: Option[Double],
          rules: Vector[String],
          reasons: Vector[String],
          shadow: Option[MatchOutcome],
          disagree: Boolean,
          crossScriptGuarded: Boolean = false,
          crossScriptInBand: Boolean = false
      ) =
        builder
          .build(l.id, r.id, path, outcome, score, ev, rules, reasons, recordId)
          .map(d =>
            PairResult(d, idc, prob, shadow, disagree, rule, crossScriptGuarded, crossScriptInBand)
          )

      idc.verdict match {
        case IdVerdict.CONFLICT =>
          val sh = idFree
          mk(
            ResolutionPath.EXACT_IDENTIFIER,
            MatchOutcome.CONFLICT,
            None,
            idRules,
            Vector("EXACT_ID_CONFLICT"),
            Some(sh),
            sh == MatchOutcome.ACCEPTED
          )
        // round 15 human decision 1 (FORBID): two distinct author positions of one source record are
        // different people even when they share an identifier. An identifier agreement between them is
        // an identifier inconsistency: a CONFLICT for review, never ACCEPTED, never merged. The
        // structural rejection (RI-D1) is the shadow, and the disagreement is flagged.
        case IdVerdict.AGREE if sameRecordDistinct =>
          val sh = idFree
          mk(
            ResolutionPath.EXACT_IDENTIFIER,
            MatchOutcome.CONFLICT,
            None,
            idRules,
            Vector("SAME_RECORD_DISTINCT_POSITIONS_IDENTIFIER_AGREE"),
            Some(sh),
            true
          )
        case IdVerdict.AGREE =>
          val sh = idFree
          mk(
            ResolutionPath.EXACT_IDENTIFIER,
            MatchOutcome.ACCEPTED,
            None,
            idRules,
            Vector("EXACT_ID_AGREE"),
            Some(sh),
            sh == MatchOutcome.REJECTED
          )
        case IdVerdict.NONE =>
          // guarded decisions are recorded on the DETERMINISTIC path: the core contract requires a
          // PROBABILISTIC UNRESOLVED score strictly inside the band, and the score of a guarded
          // decision may be anywhere; the withheld outcome is the shadow outcome
          def guardedDecision(g: ScriptGuard, withheld: MatchOutcome, by: String) =
            mk(
              ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC,
              MatchOutcome.UNRESOLVED,
              Some(prob.score),
              Vector("RI-GUARD-CROSS-SCRIPT", s"guard.class=$g", s"guard.withheld=$withheld($by)"),
              Vector(
                "RULE_RI-GUARD-CROSS-SCRIPT",
                "CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE",
                s"GUARD_$g"
              ),
              Some(withheld),
              false,
              crossScriptGuarded = true
            )
          (rule, guard) match {
            case (Some(h), Some(g)) if held(Some(h.id)) =>
              guardedDecision(g, h.outcome, h.id)
            case (Some(h), _) =>
              val po = probOutcome(prob.score)
              val opposite =
                (h.outcome == MatchOutcome.ACCEPTED && po == MatchOutcome.REJECTED) ||
                  (h.outcome == MatchOutcome.REJECTED && po == MatchOutcome.ACCEPTED)
              mk(
                ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC,
                h.outcome,
                Some(prob.score),
                Vector(h.id),
                Vector(s"RULE_${h.id}", h.reason),
                Some(po),
                opposite
              )
            case (None, Some(g)) =>
              val o0 = probOutcome(prob.score)
              if (o0 != MatchOutcome.UNRESOLVED) guardedDecision(g, o0, "score")
              else
                // inside the band: UNRESOLVED on the PROBABILISTIC path, as before
                // GUARD_<class> marks the decision as an in-band guarded one, so that evaluation can
                // leave it out of the threshold sensitivity (`er-resolve/8`, see `er-resolve/9`)
                mk(
                  ResolutionPath.PROBABILISTIC,
                  MatchOutcome.UNRESOLVED,
                  Some(prob.score),
                  Vector("scoring=coverage-weighted-mean/1"),
                  Vector("SCORE_IN_UNRESOLVED_BAND", s"GUARD_$g"),
                  None,
                  false,
                  crossScriptInBand = true
                )
            case (None, None) =>
              val o = probOutcome(prob.score)
              val reason = o match {
                case MatchOutcome.ACCEPTED => "SCORE_AT_OR_ABOVE_ACCEPT"
                case MatchOutcome.REJECTED => "SCORE_AT_OR_BELOW_REJECT"
                case _                     => "SCORE_IN_UNRESOLVED_BAND"
              }
              mk(
                ResolutionPath.PROBABILISTIC,
                o,
                Some(prob.score),
                Vector("scoring=coverage-weighted-mean/1"),
                Vector(reason),
                None,
                false
              )
          }
      }
    }
}

object Pipelines {

  def researcher(policy: LoadedPolicy, ctx: RunContext): PairPipeline[MentionView] = {
    require(policy.policy.task == ResolutionTask.RESEARCHER_IDENTITY, "not a researcher policy")
    val fp = FeatureParams.from(policy.policy)
    new Engine[MentionView](
      ResolutionTask.RESEARCHER_IDENTITY,
      policy,
      new DecisionBuilder(ResolutionTask.RESEARCHER_IDENTITY, policy, ctx),
      (a, b) => ResearcherFeatures.compute(a, b, fp),
      (a, b, ev) => ResearcherRules.apply(a, b, ev, policy.policy),
      (a, b) => ResearcherRules.scriptGuard(a, b),
      ResearcherRules.StructuralRules
    )
  }

  def work(policy: LoadedPolicy, ctx: RunContext): PairPipeline[WorkView] = {
    require(policy.policy.task == ResolutionTask.WORK, "not a work policy")
    val fp = FeatureParams.from(policy.policy)
    new Engine[WorkView](
      ResolutionTask.WORK,
      policy,
      new DecisionBuilder(ResolutionTask.WORK, policy, ctx),
      (a, b) => WorkFeatures.compute(a, b, fp),
      (a, b, _) => WorkRules.apply(a, b, policy.policy)
    )
  }
}

/** Deterministic bibliographic rules of the RESEARCHER_IDENTITY task, evaluated in this order; the
  * first that fires decides:
  * {{{
  * RI-D1  same source record, different positions                    REJECTED  (distinct positions of one
  *                                                                    author list are different people)
  * RI-D4  both DBLP, both with a homonym suffix, suffixes differ      REJECTED  (a DBLP curation claim)
  * RI-D3  same work (equal canonical DOI), same one-based position, equal known author count,
  *        equal surname, given names compatible (agreement >= 0.75)   ACCEPTED  (name corroborates the
  *                                                                    shared work and position)
  * RI-D5  different works, equal exact full name with a given name that is not only initials,
  *        and >= minSharedCoauthors shared coauthor keys (>= minSharedCoauthorsCommonSurname when the
  *        surname is in commonSurnames)                               ACCEPTED
  * RI-D2  both names alphabetic and in the SAME single script (Latin with Latin, Greek with Greek,
  *        Cyrillic with Cyrillic), surnames clearly different (Jaro-Winkler < nameHardRejectBelow, no
  *        containment, no order-variant match)                        REJECTED
  *        (a guarded pair is never rejected by RI-D2; with no other rule and no independent
  *        evidence it stays UNRESOLVED, see Engine and `scriptGuard`)
  * }}}
  * Shared work or position alone never fires an accepting rule (H5).
  *
  * Script guard (`scriptGuard`, `er-resolve/7`): when the pair is guarded, `Engine` withholds the
  * outcome of every rule except the structural ones (`StructuralRules`: RI-D1, RI-D4), so RI-D3
  * (same DOI, same position, compatible names) and RI-D5 never ACCEPT a guarded pair: a shared work
  * and an equal author position are not researcher identity. The rule is recorded as withheld.
  */
object ResearcherRules {
  def apply(
      l: MentionView,
      r: MentionView,
      ev: Vector[DecisionEvidence],
      pol: TaskPolicy
  ): Option[RuleHit] = {
    val init = ev
      .find(_.feature == "name.initials")
      .filter(_.status == FeatureStatus.PRESENT)
      .flatMap(_.value)
    val ln = l.name
    val rn = r.name
    val sameWork = l.workKey == r.workKey
    if (l.sameSourceRecord(r) && l.position != r.position)
      Some(RuleHit("RI-D1", MatchOutcome.REJECTED, "DIFFERENT_POSITIONS_OF_ONE_RECORD"))
    else if (
      l.source == SourceType.DBLP && r.source == SourceType.DBLP && ln.dblpSuffix.isDefined &&
      rn.dblpSuffix.isDefined && ln.dblpSuffix != rn.dblpSuffix
    )
      Some(RuleHit("RI-D4", MatchOutcome.REJECTED, "DBLP_HOMONYM_SUFFIX_DIFFERS"))
    else if (
      sameWork && l.workKey.startsWith("doi:") && l.position == r.position &&
      l.authorCount.isDefined && l.authorCount == r.authorCount && ln.surname.nonEmpty &&
      ln.surname == rn.surname &&
      (init.exists(
        _ >= 0.75
      ) || (init.isEmpty && ln.exactFull.nonEmpty && ln.exactFull == rn.exactFull))
    )
      Some(RuleHit("RI-D3", MatchOutcome.ACCEPTED, "SAME_WORK_POSITION_NAME_COMPATIBLE"))
    else if (
      !sameWork && ln.exactFull.nonEmpty && ln.exactFull == rn.exactFull && ln.hasSurnameAndGiven &&
      !ln.givenIsInitialOnly && {
        val need =
          if (pol.commonSurnames.contains(ln.surname)) pol.param("minSharedCoauthorsCommonSurname")
          else pol.param("minSharedCoauthors")
        ResearcherFeatures.sharedCoauthors(l, r) >= need
      }
    )
      Some(RuleHit("RI-D5", MatchOutcome.ACCEPTED, "EXACT_NAME_AND_SHARED_COAUTHORS"))
    else if (hardSurnameMismatch(ln, rn, pol.param("nameHardRejectBelow")))
      Some(RuleHit("RI-D2", MatchOutcome.REJECTED, "SURNAME_MISMATCH"))
    else None
  }

  /** Rules that do not rest on the names and are therefore not held by the script guard: a
    * structural rejection (distinct positions of one author list; a DBLP curation claim that two
    * homonym suffixes are different people). Every other rule (RI-D3, RI-D5, RI-D2) and every score
    * outcome is held when the pair is guarded. Whether RI-D1 and RI-D4 should be allowed to reject
    * guarded pairs is OPEN for a human decision; this set is the current behaviour, not a ruling.
    */
  val StructuralRules: Set[String] = Set("RI-D1", "RI-D4")

  /** The scripts of the letters of a name, computed on the cleaned (NFKC) name, as `NameParser`
    * does: mathematical alphanumerics and fullwidth forms are Latin letters, not Common ones.
    * `Common`, `Inherited` and `Unknown` letters are included; see `effectiveScripts`.
    */
  def letterScripts(raw: String): Set[java.lang.Character.UnicodeScript] =
    Normalizer
      .clean(raw)
      .codePoints
      .toArray
      .iterator
      .filter(java.lang.Character.isLetter(_))
      .map(java.lang.Character.UnicodeScript.of(_))
      .toSet

  /** The classifiable scripts of a name: `letterScripts` without `Common`, `Inherited` and
    * `Unknown`, which are not scripts (the Katakana prolonged sound mark, for example, is a Common
    * letter). Empty when the name has no letter of a classifiable script.
    */
  def effectiveScripts(raw: String): Set[java.lang.Character.UnicodeScript] =
    letterScripts(raw) -- Set(
      java.lang.Character.UnicodeScript.COMMON,
      java.lang.Character.UnicodeScript.INHERITED,
      java.lang.Character.UnicodeScript.UNKNOWN
    )

  /** True when both names are alphabetic names written in exactly the same single script. */
  def sameScriptClass(
      a: org.scholarchain.entityresolution.norm.ParsedName,
      b: org.scholarchain.entityresolution.norm.ParsedName
  ): Boolean =
    a.script == NameScript.LATIN && b.script == NameScript.LATIN && {
      val x = effectiveScripts(a.raw)
      x.size == 1 && x == effectiveScripts(b.raw)
    }

  /** The script safety guard (human decision 6, scope all scripts; `er-resolve/7`, H3 option b).
    * Script difference alone never rejects, and a score alone never accepts a guarded pair.
    * {{{
    * a name has no classifiable script (digits, symbols, emoji, only Common letters)  UNKNOWN_SCRIPT
    * the sets of classifiable letter scripts differ (Han+Latin vs Han, Latin vs Kana)  DIFFERENT_SCRIPT_SETS
    * both names alphabetic and one set holds several scripts (Latin+Cyrillic)           MIXED_ALPHABETIC_SCRIPT
    * otherwise (Han vs Han, Latin vs Latin, Han+Latin vs Han+Latin)                     not guarded
    * }}}
    */
  def scriptGuard(l: MentionView, r: MentionView): Option[ScriptGuard] = {
    val x = effectiveScripts(l.name.raw)
    val y = effectiveScripts(r.name.raw)
    if (x.isEmpty || y.isEmpty) Some(ScriptGuard.UNKNOWN_SCRIPT)
    else if (x != y) Some(ScriptGuard.DIFFERENT_SCRIPT_SETS)
    else if (l.name.script == NameScript.LATIN && r.name.script == NameScript.LATIN && x.size > 1)
      Some(ScriptGuard.MIXED_ALPHABETIC_SCRIPT)
    else None
  }

  /** True when the pair is guarded (`scriptGuard` is defined). */
  def crossScript(l: MentionView, r: MentionView): Boolean = scriptGuard(l, r).isDefined

  private def hardSurnameMismatch(
      a: org.scholarchain.entityresolution.norm.ParsedName,
      b: org.scholarchain.entityresolution.norm.ParsedName,
      below: Double
  ): Boolean =
    sameScriptClass(a, b) && a.surname.nonEmpty &&
      b.surname.nonEmpty && a.surname != b.surname && {
        val sa = a.surname.split(' ').toSet
        val sb = b.surname.split(' ').toSet
        !(sa.subsetOf(sb) || sb.subsetOf(sa)) && !sa.exists(b.tokenSet.contains) &&
        !sb.exists(a.tokenSet.contains) && Similarity.jaroWinkler(a.surname, b.surname) < below
      }
}

/** Deterministic bibliographic rules of the WORK task (identifier agreement and conflict are
  * decided before these):
  * {{{
  * WK-D1  equal title keys, years within titleAcceptYearGap (both present), equal first-author surname,
  *        equal author count                                          ACCEPTED
  * WK-D2  title similarity below titleHardRejectBelow                 REJECTED
  * }}}
  */
object WorkRules {
  private def firstSurname(w: WorkView): Option[String] =
    w.authors.headOption
      .flatMap(a => NameParser.parse(a, dblp = w.source == SourceType.DBLP).toOption)
      .map(_.surname)
      .filter(_.nonEmpty)

  def apply(l: WorkView, r: WorkView, pol: TaskPolicy): Option[RuleHit] = {
    val tl = Normalizer.titleKey(l.title).toOption.filter(_.nonEmpty)
    val tr = Normalizer.titleKey(r.title).toOption.filter(_.nonEmpty)
    val yearsClose = (for (x <- l.year; y <- r.year)
      yield math.abs(x - y) <= pol.param("titleAcceptYearGap")).contains(true)
    val sim = for (x <- tl; y <- tr) yield Similarity.titleSimilarity(x, y)
    if (
      tl.isDefined && tl == tr && yearsClose && firstSurname(l).isDefined &&
      firstSurname(l) == firstSurname(r) && l.authors.nonEmpty && l.authors.size == r.authors.size
    )
      Some(RuleHit("WK-D1", MatchOutcome.ACCEPTED, "TITLE_YEAR_FIRST_AUTHOR_COUNT_EQUAL"))
    else if (sim.exists(_ < pol.param("titleHardRejectBelow")))
      Some(RuleHit("WK-D2", MatchOutcome.REJECTED, "TITLES_UNRELATED"))
    else None
  }
}
