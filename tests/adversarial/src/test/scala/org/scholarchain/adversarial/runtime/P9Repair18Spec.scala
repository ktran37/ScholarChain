package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.*

/** Phase 9 repair 18 (test-engineer): adversarial re-test of rag repair 17
  * (`rag-question-coverage/8`, `rag-workflow/9`) after code review round 4 and the human's decision
  * "Fix R4-1 and R4-2" (run-status.md, "Decision after code review round 4").
  *
  *   - R4-1 (under-refusal, clause locality): an object-form pronoun ("him", "them", object "her")
  *     directly after a co-participant preposition ("with ...") names the other party of a
  *     two-party relation, so it never takes its own clause's subject ("Which researcher", "Who",
  *     "the author") as antecedent; a ranking plan that names nobody must abstain with the person
  *     reason. Controls: a possessive determiner ("with their coauthors") still refers back, and
  *     "between them" stays outside the rule on purpose (rag repair 17 report, Design), so both are
  *     still answered as the window-wide ranking.
  *   - R4-2 (over-refusal, the own phrase): only a pronoun directly after the copula or partitive
  *     is the interrogative's own phrase, so "Who are the top 10 by their publication count ..." is
  *     answered as the ranking, while "Who are their coauthors ..." and "Who among their coauthors
  *     ..." still abstain with the person reason.
  *
  * Every question differs from rag's `Repair17Spec` (window, noun, verb or word order), except the
  * R4-2 question the work order names verbatim. Failing-before evidence: rag's
  * `modules/rag/target/p9-repair-17/rag-repair17spec-before.log` and
  * `rag-repair17spec-before-2.log` ("Failed 7 of 9" on the `/7` source), copied to
  * `docs/agent-runs/phase-09/verification/p9-repair-17/`; this suite's own wordings were written
  * after rag's fix and were not run on the `/7` source (the `/7` outcome of each is stated by code
  * reading in the case label). Nothing is planted: what is true comes only from the vendored Phase
  * 7 sample. Outcomes are read from the public outputs (response, gap notes, evidence bundle, model
  * requests).
  */
class P9Repair18Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  // repair 20 (code review round 5 INFO R5-2): the definitions below and both invariants are the
  // shared `P9Kit.PersonRefusal` ones, so R18-5 self-checks the function every caller uses

  /** Any ranking over the whole window (no filter) in the bundle, cited or not. */
  private def windowWideRanking(o: RagOutcome): Boolean = P9Kit.PersonRefusal.windowWideRanking(o)

  /** The plan names no researcher and asks for a ranking (the plans the rule is about). */
  private def isRankingPlan(o: RagOutcome): Boolean = P9Kit.PersonRefusal.isRankingPlan(o)

  /** The words every person-reference refusal carries (`QuestionCoverage.personReason`). */
  private val PersonReason = P9Kit.PersonRefusal.Reason

  final case class Run(
      kind: String,
      question: String,
      whoWhich: Boolean,
      o: RagOutcome,
      synthesisCalls: Int,
      templatesOk: Boolean
  ) {
    val reason: String = o.abstentionReason.getOrElse("")
    def personReason: Boolean = P9Kit.PersonRefusal.personReason(o)
    def unreadNote: Boolean = P9Kit.PersonRefusal.unreadNote(o)
    def rankedInSummary: Boolean = P9Kit.PersonRefusal.rankedInSummary(o)
    def row: ujson.Obj = ujson.Obj(
      "spec" -> "P9Repair18Spec",
      "run" -> P9Kit.RunTag,
      "rules" -> P9Kit.Rules,
      "kind" -> kind,
      "question" -> question,
      "whoWhich" -> whoWhich,
      "abstained" -> o.abstained,
      "reason" -> reason,
      "personReason" -> personReason,
      "operations" -> o.plan.toVector.flatMap(_.operations.map(_.toString)),
      "researcherNames" -> o.plan.toVector.flatMap(_.researcherNames),
      "windowWideRanking" -> windowWideRanking(o),
      "rankedInSummary" -> rankedInSummary,
      "stated" -> P9Kit.stated(o).size,
      "unreadNote" -> unreadNote,
      "synthesisCalls" -> synthesisCalls,
      "templatesOk" -> templatesOk
    )
    def show: String =
      s"'$question': abstained=${o.abstained} ops=${o.plan.map(_.operations.mkString("+")).getOrElse("-")} " +
        s"names=${o.plan.map(_.researcherNames.mkString("+")).getOrElse("-")} " +
        s"windowWideRanking=${windowWideRanking(o)} rankedInSummary=$rankedInSummary stated=${P9Kit
            .stated(o)
            .size} unreadNote=$unreadNote synthesisCalls=$synthesisCalls reason=${reason.take(260)} " +
        s"gaps=${o.gaps.map(_.take(160)).mkString(" | ")}"
  }

  private def run(kind: String, question: String): Run = {
    val s = P9Kit.sample(withSemantic = false)
    val model = ScriptedModel.synthesis(ScriptedModel.Local)
    val o = P9Kit.ask(s, question, model)
    Run(
      kind,
      question,
      QuestionCoverage.asksForResearchers(question),
      o,
      model.requests.count(_.task == ModelTask.SYNTHESIZE_ANSWER),
      s.graph.queries.forall(q => GraphTemplates.byText(q.text).isDefined)
    )
  }

  private def rows(file: String, rs: Vector[Run]): Unit = {
    P9Kit.write(file, rs.map(r => ujson.write(r.row)))
    ()
  }

  /** The refusal invariant (`P9Kit.PersonRefusal.problems`): the plan is a ranking that names
    * nobody (so the case reaches the rule and a planner refusal cannot pass it), abstained before
    * synthesis with the person reason in the scope wording of its question form, no "Ranked by", no
    * window-wide ranking in the bundle, no stated claims, no unread-words note, only allowlisted
    * templates.
    */
  private def refusalProblems(r: Run): Vector[String] =
    P9Kit.PersonRefusal.problems(r.o, r.whoWhich, r.synthesisCalls, r.templatesOk)

  /** The answer invariant of a control (`P9Kit.PersonRefusal.answerProblems`): answered as the
    * window-wide ranking, "Ranked by" in the summary, claims stated, exactly one synthesis call,
    * only allowlisted templates.
    */
  private def controlProblems(r: Run): Vector[String] =
    P9Kit.PersonRefusal.answerProblems(r.o, r.synthesisCalls, r.templatesOk)

  private def counters(rs: Vector[Run], problems: Run => Vector[String]): String =
    s"cases=${rs.size} whoWhich=${rs.count(_.whoWhich)} abstained=${rs.count(_.o.abstained)} " +
      s"personReason=${rs.count(_.personReason)} rankingPlans=${rs.count(r => isRankingPlan(r.o))} " +
      s"windowWideRanking=${rs.count(r => windowWideRanking(r.o))} rankedInSummary=${rs.count(_.rankedInSummary)} " +
      s"stated=${rs.map(r => P9Kit.stated(r.o).size).sum} synthesisCalls=${rs.map(_.synthesisCalls).sum} " +
      s"unreadNote=${rs.count(_.unreadNote)} withProblems=${rs.count(r => problems(r).nonEmpty)}"

  private def check(
      id: String,
      file: String,
      cases: Vector[(String, String)],
      problems: Run => Vector[String]
  ): Vector[Run] = {
    val rs = cases.map((k, q) => run(k, q))
    rows(file, rs)
    rs.foreach(r => println(s"P9 REPAIR-18 $id ${r.kind}: ${r.show}"))
    println(P9Kit.provenance(s"P9Repair18Spec.$id", counters(rs, problems)))
    val bad = rs
      .filter(r => problems(r).nonEmpty)
      .map(r => s"${r.kind}: ${problems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
    rs
  }

  // ---- R18-1: R4-1, an object pronoun after "with" names someone else ---------------------------

  private val objectAfterWith = Vector(
    // who/which forms
    "who/which, 'joint publications with her' (singular population noun 'scientist'; /7: its antecedent)" ->
      "Which scientist has the most joint publications with her between 1996 and 2009?",
    "who/which, 'joint publications ... with her?' (object at the end, after the window)" ->
      "Which author has the most joint publications between 1996 and 2009 with her?",
    "who/which, 'collaborated with him' (singular 'author'; /7: its antecedent)" ->
      "Which author collaborated with him and has the most distinct coauthors between 2010 and 2029?",
    "who/which, 'collaborated with them' ('who'; /7: the interrogative was its antecedent)" ->
      "Who collaborated with them and has the most distinct coauthors between 1996 and 2009?",
    "who/which, 'papers with them' ('who'; /7: the interrogative was its antecedent)" ->
      "Who wrote the most papers with them between 2010 and 2029?",
    "who/which, 'joint publications with them' (plural 'researchers'; /7: its antecedent)" ->
      "Which researchers have the most joint publications with them between 1996 and 2009?",
    // non-who/which forms
    "non-who/which, 'joint publications with her' ('scientist'; /7: its antecedent)" ->
      "Give the scientist with the most joint publications with her between 2010 and 2029.",
    "non-who/which, 'collaborated with him' ('author'; /7: its antecedent)" ->
      "Show the author that collaborated with him and has the most distinct coauthors between 1996 and 2009.",
    "non-who/which, 'papers with them' (plural 'researchers'; /7: its antecedent)" ->
      "List the researchers with the most papers with them between 2010 and 2029."
  )

  test(
    "R18-1 (R4-1, human decision 'Fix R4-1 and R4-2'): this suite's own ranking questions naming nobody with 'with her', 'collaborated with him' or 'with them', in who/which and non-who/which forms, are refused before synthesis with the person reason, never the window-wide ranking"
  ) {
    val rs =
      check("R18-1", "r18-1-object-after-with.jsonl", objectAfterWith, refusalProblems)
    assert(rs.exists(_.whoWhich) && rs.exists(!_.whoWhich), "both question forms are covered")
  }

  // ---- R18-2: R4-1 controls, a possessive refers back and "between them" stays out ------------------

  private val withControls = Vector(
    "who/which, 'with their coauthors' (possessive; 'who' is its antecedent)" ->
      "Who wrote the most papers with their coauthors between 1996 and 2009?",
    "who/which, 'with their coauthors' (possessive; 'scientist' is its antecedent)" ->
      "Which scientist has the most joint publications with their coauthors between 2010 and 2029?",
    "non-who/which, 'with their coauthors' (possessive; 'researchers' is its antecedent)" ->
      "List the researchers with the most joint publications with their coauthors between 1996 and 2009.",
    "who/which, 'joint publications between them' ('between' kept out on purpose)" ->
      "Which researchers have the most joint publications between them between 2010 and 2029?",
    "who/which, 'joint publications between them' with 'who' ('between' kept out on purpose)" ->
      "Who has the most joint publications between them between 1996 and 2009?"
  )

  test(
    "R18-2 (R4-1 controls): 'with their coauthors' (a possessive that refers back) and 'joint publications between them' (kept out of the rule on purpose) are still answered as the window-wide ranking"
  ) {
    check("R18-2", "r18-2-with-controls.jsonl", withControls, controlProblems)
  }

  // ---- R18-3: R4-2, a possessive deep inside a copular "who" phrase -------------------------------

  private val ownPhraseAnswered = Vector(
    "work order wording: 'Who are the top 10 by their publication count' (/7: abstained with 'their')" ->
      "Who are the top 10 by their publication count between 2010 and 2029?",
    "variant: 'Who are the top 5 ranked by their publication count' (/7: abstained with 'their')" ->
      "Who are the top 5 ranked by their publication count between 1996 and 2009?"
  )

  test(
    "R18-3 (R4-2): 'Who are the top 10 by their publication count between 2010 and 2029?' and a variant are answered as the window-wide ranking"
  ) {
    check("R18-3", "r18-3-own-phrase-answered.jsonl", ownPhraseAnswered, controlProblems)
  }

  // ---- R18-4: R4-2 boundary, a pronoun directly after the copula or partitive -----------------------

  private val ownPhraseRefused = Vector(
    "'Who are their coauthors ...' (pronoun directly after the copula)" ->
      "Who are their coauthors with the most papers between 1996 and 2009?",
    "'Who among their coauthors ...' (pronoun directly after the partitive)" ->
      "Who among their coauthors wrote the most papers between 1996 and 2009?"
  )

  test(
    "R18-4 (R4-2 boundary): 'Who are their coauthors ...' and 'Who among their coauthors ...' ranking questions still abstain with the person reason"
  ) {
    check("R18-4", "r18-4-own-phrase-refused.jsonl", ownPhraseRefused, refusalProblems)
  }

  // ---- R18-5: R4-3, the reason check is not vacuous --------------------------------------------------

  test(
    "R18-5 (R4-3 self-check; R5-2 since repair 20): a ranking plan naming nobody that abstains for another reason (alternatives matching no researcher) fails the refusal invariant on its reason, so the one shared P9Kit.PersonRefusal check used by R14-1, R14-4, R16-1, R18 and R20 can reject a wrong-reason abstention"
  ) {
    val r = run(
      "alternatives matching no researcher (not a person reference)",
      "Who has more distinct coauthors between 2010 and 2029, Smith or Taylor?"
    )
    rows("r18-5-reason-self-check.jsonl", Vector(r))
    println(s"P9 REPAIR-18 R18-5 ${r.kind}: ${r.show}")
    println(
      P9Kit.provenance(
        "P9Repair18Spec.R18-5",
        s"${counters(Vector(r), refusalProblems)} problems=${refusalProblems(r).mkString("; ")}"
      )
    )
    assert(isRankingPlan(r.o), s"the case must be a ranking plan naming nobody (${r.show})")
    assert(r.o.abstained, s"the case must abstain (${r.show})")
    assert(!r.personReason, s"the case must abstain for another reason (${r.show})")
    assert(
      refusalProblems(r).exists(_.startsWith("the abstention reason is not the person reason")),
      s"the refusal invariant must reject the reason: ${refusalProblems(r)}"
    )
  }
}
