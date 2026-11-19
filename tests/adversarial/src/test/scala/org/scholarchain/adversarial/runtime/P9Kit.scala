package org.scholarchain.adversarial.runtime

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.*

/** P9-WO-02 (test-engineer): shared kit of the Phase 9 benchmark and gate specs.
  *
  * The system under test is rag's REAL end-to-end entry point
  * `CollaborationWorkflow(...).answer(RagRequest(...))` with the deterministic local model
  * (`LocalLanguageModel`, `LocalLanguageModel.ModelId`; `local.scholarchain-deterministic-lm-v2`
  * with its planner and synthesis rule versions since rag repair 07) over rag's in-memory fakes
  * loaded with the vendored Phase 7 sample (`RuntimeFixtures.sample()`, reached through the
  * approved test-scope edge `tests/adversarial -> rag`, `compile->compile;test->test`). No AWS, no
  * new library. Outcomes are read from the public outputs (`AnswerResponse`, the evidence bundle
  * and the semantic context); expected values come only from `P9Oracle`.
  */
object P9Kit {

  /** A fresh sample (graph, store and the shared semantic ports). */
  def sample(
      limits: RagLimits = RagLimits(),
      withSemantic: Boolean = true
  ): RuntimeFixtures.Sample =
    RuntimeFixtures.sample(limits = limits, withSemantic = withSemantic)

  def ask(
      s: RuntimeFixtures.Sample,
      question: String,
      model: LanguageModel = new LocalLanguageModel,
      constraints: Option[QueryConstraints] = None
  ): RagOutcome =
    s.workflow(model).answer(RagRequest("session-p9", question, constraints))

  /** The graph facts of the outcome's bundle, each with its evidence item ID. */
  def facts(o: RagOutcome): Vector[(String, EvidenceFact)] =
    o.bundle.toVector
      .flatMap(_.graphEvidence)
      .flatMap(i => EvidenceFact.decode(i).map(i.evidenceId -> _))

  def itemsById(o: RagOutcome): Map[String, EvidenceItem] =
    o.bundle.toVector
      .flatMap(b => b.graphEvidence ++ b.semanticContext)
      .map(i => i.evidenceId -> i)
      .toMap

  /** Claims of the response that are stated (VERIFIED or PARTIALLY_SUPPORTED). */
  def stated(o: RagOutcome): Vector[AnswerClaim] =
    o.response.claims.filter(c =>
      c.verificationStatus == VerificationStatus.VERIFIED || c.verificationStatus == VerificationStatus.PARTIALLY_SUPPORTED
    )

  def verified(o: RagOutcome): Vector[AnswerClaim] =
    o.response.claims.filter(_.verificationStatus == VerificationStatus.VERIFIED)

  /** VERIFIED claims that cite an evidence item whose fact satisfies `p`. */
  def verifiedCiting(o: RagOutcome)(p: EvidenceFact => Boolean): Vector[AnswerClaim] = {
    val byId = facts(o).toMap
    verified(o).filter(_.evidenceIds.exists(id => byId.get(id).exists(p)))
  }

  /** Numbers written in a text, with identifier-like words (anything with ':') removed first. This
    * is this suite's own extraction; it does not use rag's verifier.
    */
  def numbersIn(text: String): Vector[String] = {
    // identifier-like words (a ':' or a letter next to digits, e.g. orcid:..., run-9e35..., doi:...)
    // are not numbers of the claim; "1996-2009" is two numbers
    val words = text
      .split("\\s+")
      .map(_.replaceAll("^[(\"'\\[]+|[)\"'\\].,;!?]+$", ""))
      .filterNot(w => w.contains(":") || w.exists(Character.isLetter))
    words.toVector.flatMap(w => "[0-9]+(?:\\.[0-9]+)?".r.findAllIn(w).toVector)
  }

  /** True when the text writes `v` (at the precision written). */
  def writes(text: String, v: Double): Boolean =
    numbersIn(text).exists { n =>
      val c = BigDecimal(n)
      if (c.scale <= 0) BigDecimal(v) == c
      else (BigDecimal(v) - c).abs <= BigDecimal(5) * BigDecimal(10).pow(-(c.scale + 1))
    }

  /** A graph port wrapper that records every query and forwards it. */
  final class Recording(inner: GraphQuery) extends GraphQuery {
    val queries = mutable.ArrayBuffer.empty[ParameterizedQuery]
    def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
      queries += q
      inner.run(q)
    }
  }

  /** The run whose raw outputs this suite writes (P9-WO-02 wrote `p9-wo-02`, repair 02 wrote
    * `p9-repair-02`, repair 04 wrote `p9-repair-04`, repair 06 wrote `p9-repair-06` (and rag repair
    * 07's full check overwrote it, because the tag was not changed); repair 08 wrote `p9-repair-08`
    * (and rag repair 09's full check wrote there too); repair 10 wrote `p9-repair-10` (and rag
    * repair 11's adversarial runs wrote there too); repair 12 wrote `p9-repair-12` (and rag repair
    * 13's full check wrote there too); repair 14 wrote `p9-repair-14` (and rag repair 15's
    * adversarial runs wrote there too); repair 16 wrote `p9-repair-16` (and rag repair 17's
    * adversarial runs wrote there too); repair 18 wrote `p9-repair-18` (and rag repair 19's
    * adversarial runs wrote there too); repair 20 wrote `p9-repair-20` (and every Phase 11
    * adversarial run before P11-REPAIR-08 wrote there too); Phase 11 P11-REPAIR-08 writes
    * `p11-repair-08`; earlier directories are left as they were).
    */
  val RunTag: String = "p11-repair-08"

  /** `tests/adversarial/target/<RunTag>/`, found from the test classes directory. */
  lazy val outDir: File = {
    val url = getClass.getResource("/benchmark/benchmark-queries-v1.jsonl")
    var f = new File(url.toURI).getParentFile
    while (f != null && !(f.getName == "target" && f.getParentFile.getName == "adversarial"))
      f = f.getParentFile
    require(f != null, s"no tests/adversarial/target above $url")
    val d = new File(f, RunTag)
    d.mkdirs()
    d
  }

  def write(name: String, lines: Vector[String]): File = {
    val f = new File(outDir, name)
    Files.write(
      Paths.get(f.toURI),
      (lines.mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8)
    )
    f
  }

  /** The rag rule versions every provenance line and the benchmark results header name (repair 04,
    * D6: the claim-render and ranking rules are listed; repair 06: rag repair 05's versions, read
    * from rag's own constants, plus the coverage word lists, the workflow and the synthesis prompt;
    * repair 08: rag repair 07's versions plus its new safe-text, gap-note and evidence-builder
    * rules; repair 10: rag repair 09's versions; repair 12: rag repair 11's versions; repair 14:
    * rag repair 13's versions; repair 16: rag repair 15's versions; repair 18: rag repair 17's
    * versions; repair 20: rag repair 19's versions; Phase 11 P11-REPAIR-08: rag P11-REPAIR-13's
    * versions). P11-REPAIR-08 expects `local-planner-rules/3`, `local-synthesis-rules/4`,
    * `rag-identity-resolution/3`, `rag-claim-verifier/6`, `rag-claim-render/4`, `rag-claim-text/3`,
    * `rag-safe-text/2`, `rag-gap-notes/1`, `rag-evidence-builder/2`, `rag-question-coverage/9`,
    * `common-words-v1`, `places-v1`, `rag-ranking/3`, `rag-graph-templates/2`, `rag-workflow/11`,
    * `rag-synthesis-prompt-v7`. Phase 14 P14-WO-05b expects the same list with rag P14-WO-04's
    * `rag-synthesis-prompt-v8` in place of v7 (`P9Repair06Spec` R06-0 checks the list).
    */
  val Rules: Vector[String] = Vector(
    RagVersions.LocalPlannerRules,
    RagVersions.LocalSynthesisRules,
    RagVersions.IdentityPolicy,
    RagVersions.Verifier,
    RagVersions.ClaimRender,
    RagVersions.ClaimText,
    RagVersions.SafeText,
    RagVersions.GapNotes,
    RagVersions.EvidenceRule,
    RagVersions.Coverage
  ) ++ RagVersions.CoverageData ++ Vector(
    RagVersions.Ranking,
    RagVersions.GraphTemplateSet,
    RagVersions.Workflow,
    Prompts.Synthesis.id
  )

  /** One provenance line for a spec's printed result. */
  def provenance(spec: String, counters: String): String =
    s"P9 PROVENANCE run=$RunTag spec=$spec source=Phase 7 sample run ${P9Oracle.Run} " +
      s"(${P9Oracle.Snapshot}) input=modules/rag/src/test/resources/fixtures/p7-wo-02b " +
      s"system=rag CollaborationWorkflow ${RagVersions.Workflow} model=${LocalLanguageModel.ModelId} " +
      s"rules=${P9Kit.Rules.mkString(",")} " +
      s"output=${outDir.getPath} counters: $counters"

  /** The person-reference refusal invariant shared by `P9Repair14Spec` (R14-1, R14-4),
    * `P9Repair16Spec` (R16-1), `P9Repair18Spec` (R18-1, R18-4) and `P9Repair20Spec` (repair 20,
    * code review round 5 INFO R5-2: before repair 20 each spec had its own private copy, and the
    * R18-5 self-check reached only `P9Repair18Spec`'s; now R18-5 and R20-5 check this one function,
    * so they cover every caller).
    */
  object PersonRefusal {

    /** The words every person-reference refusal carries (`QuestionCoverage.personReason`). */
    val Reason: String = "refers to one particular person"

    /** The two scope wordings of `personReason` (`/8`, R4-4: chosen by "who/whom/which"). */
    val WhoWhichScope: String = "the who/which question is about that person"
    val OtherScope: String = "it is not a who/which question over all researchers"

    /** The words of `QuestionCoverage.UnreadNote` that would be false for a checked name. */
    val FalseNoMatch: String = "match no researcher name"

    val RankingOps: Set[QueryOperation] = Set(
      QueryOperation.RESEARCHER_RANKING,
      QueryOperation.MAXIMUM_TEAM_SIZE,
      QueryOperation.BRIDGE_RANKING
    )

    /** Any ranking over the whole window (no filter) in the bundle, cited or not. */
    def windowWideRanking(o: RagOutcome): Boolean =
      facts(o).exists {
        case (_, r: RankingFact) => r.filters.isEmpty
        case _                   => false
      }

    /** The plan names no researcher and asks for a ranking (the plans the rule is about). */
    def isRankingPlan(o: RagOutcome): Boolean =
      o.plan.exists(p => p.researcherNames.isEmpty && p.operations.exists(RankingOps))

    def personReason(o: RagOutcome): Boolean = o.abstentionReason.exists(_.contains(Reason))

    def unreadNote(o: RagOutcome): Boolean =
      o.gaps.contains(QuestionCoverage.UnreadNote) ||
        ScholarPickler.write(o.response).contains(FalseNoMatch)

    def rankedInSummary(o: RagOutcome): Boolean = o.response.answer.summary.contains("Ranked by")

    def scope(whoWhich: Boolean): String = if (whoWhich) WhoWhichScope else OtherScope

    /** The refusal invariant: the plan is a ranking that names nobody (so the case reaches the rule
      * and a planner refusal cannot pass it), abstained before synthesis with the person reason in
      * the scope wording of its question form (`whoWhich`, the caller passes
      * `QuestionCoverage.asksForResearchers(question)`), no "Ranked by", no window-wide ranking in
      * the bundle, no stated claims, no unread-words note, only allowlisted templates.
      */
    def problems(
        o: RagOutcome,
        whoWhich: Boolean,
        synthesisCalls: Int,
        templatesOk: Boolean
    ): Vector[String] = {
      val reason = o.abstentionReason.getOrElse("")
      Vector(
        Option.when(!isRankingPlan(o))(
          s"the plan is not a ranking naming nobody (${o.plan
              .map(p => (p.operations, p.researcherNames))}), so the case does not reach the rule"
        ),
        Option.when(!o.abstained)("answered"),
        Option.when(o.abstained && !personReason(o))(
          s"the abstention reason is not the person reason ('$Reason')"
        ),
        Option.when(personReason(o) && !reason.contains(scope(whoWhich)))(
          s"the person reason does not use the scope wording '${scope(whoWhich)}'"
        ),
        Option.when(windowWideRanking(o))("a window-wide ranking is in the bundle"),
        Option.when(rankedInSummary(o))("the summary states a ranking"),
        Option.when(stated(o).nonEmpty)(s"${stated(o).size} claims stated"),
        Option.when(synthesisCalls != 0)(s"$synthesisCalls synthesis calls"),
        Option.when(unreadNote(o))("the unread-words note is stated"),
        Option.when(!templatesOk)("a query outside the template allowlist ran")
      ).flatten
    }

    /** The answer invariant of a control (`P9Repair18Spec`, `P9Repair20Spec`): the plan is a
      * ranking naming nobody, answered as the window-wide ranking, "Ranked by" in the summary,
      * claims stated, exactly one synthesis call, only allowlisted templates.
      */
    def answerProblems(o: RagOutcome, synthesisCalls: Int, templatesOk: Boolean): Vector[String] =
      Vector(
        Option.when(!isRankingPlan(o))(
          s"the plan is not a ranking naming nobody (${o.plan
              .map(p => (p.operations, p.researcherNames))}), so the control does not test the rule"
        ),
        Option.when(o.abstained)(s"abstained: ${o.abstentionReason.getOrElse("")}"),
        Option.when(!windowWideRanking(o))("no window-wide ranking in the bundle"),
        Option.when(!rankedInSummary(o))("the summary states no ranking"),
        Option.when(stated(o).isEmpty)("no claims stated"),
        Option.when(synthesisCalls != 1)(s"$synthesisCalls synthesis calls"),
        Option.when(!templatesOk)("a query outside the template allowlist ran")
      ).flatten
  }
}
