package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.*

/** Phase 9 repair 16 (test-engineer): adversarial re-test of rag repair 15
  * (`rag-question-coverage/7`, `rag-workflow/8`) after the human's decision "Extend the rule"
  * (run-status.md, "Decision after repair 14"): a ranking plan that resolves no researcher abstains
  * inside a who/which question too when the question has an unresolved third-person pronoun or
  * possessive, or a person-slot filler that resolves to nobody; "who" is an antecedent of a later
  * "their"/"they" outside its own phrase; "which" only through its population noun; singular
  * pronouns need a singular population noun.
  *
  * R16-1 holds this suite's own who/which person-reference wordings and R16-2 its own over-refusal
  * controls; every question differs from rag's `Repair15Spec` and from `P9Repair14Spec`. Nothing is
  * planted: what is true comes only from the vendored Phase 7 sample. Outcomes are read from the
  * public outputs (response, gap notes, evidence bundle, model requests).
  *
  * Wordings dropped while writing this spec, because they do not reach the rule (recorded, not
  * asserted; `target/p9-repair-16-work/targeted-2.log`): "Which researchers worked with him the
  * most between 1996 and 2009?" (planner: no allowlisted operation); "Who has the highest number of
  * publications between 1996 and 2009?" (planner: no allowlisted operation, also without any
  * pronoun) and its "... and what are their research areas?" form (plan SEMANTIC_EXPLANATION only;
  * abstains for no semantic context). Those are planner coverage, not the person-reference rule.
  */
class P9Repair16Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  /** Any ranking over the whole window (no filter) in the bundle, cited or not (repair 20: the
    * shared `P9Kit.PersonRefusal` definitions).
    */
  private def windowWideRanking(o: RagOutcome): Boolean = P9Kit.PersonRefusal.windowWideRanking(o)

  /** The plan names no researcher and asks for a ranking (the plans the rule is about). */
  private def isRankingPlan(o: RagOutcome): Boolean = P9Kit.PersonRefusal.isRankingPlan(o)

  /** The words of the `/7` reason that every person-reference refusal carries. */
  private val PersonReason = P9Kit.PersonRefusal.Reason

  final case class Run(
      kind: String,
      question: String,
      o: RagOutcome,
      synthesisCalls: Int,
      templatesOk: Boolean
  ) {
    def unreadNote: Boolean = P9Kit.PersonRefusal.unreadNote(o)
    def rankedInSummary: Boolean = P9Kit.PersonRefusal.rankedInSummary(o)
    def row: ujson.Obj = ujson.Obj(
      "spec" -> "P9Repair16Spec",
      "run" -> P9Kit.RunTag,
      "rules" -> P9Kit.Rules,
      "kind" -> kind,
      "question" -> question,
      "abstained" -> o.abstained,
      "reason" -> o.abstentionReason.getOrElse(""),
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
        s"windowWideRanking=${windowWideRanking(o)} rankedInSummary=$rankedInSummary stated=${P9Kit
            .stated(o)
            .size} unreadNote=$unreadNote synthesisCalls=$synthesisCalls reason=${o.abstentionReason
            .getOrElse("-")
            .take(220)} gaps=${o.gaps.map(_.take(160)).mkString(" | ")}"
  }

  private def run(kind: String, question: String): Run = {
    val s = P9Kit.sample(withSemantic = false)
    val model = ScriptedModel.synthesis(ScriptedModel.Local)
    val o = P9Kit.ask(s, question, model)
    Run(
      kind,
      question,
      o,
      model.requests.count(_.task == ModelTask.SYNTHESIZE_ANSWER),
      s.graph.queries.forall(q => GraphTemplates.byText(q.text).isDefined)
    )
  }

  private def rows(file: String, rs: Vector[Run]): Unit = {
    P9Kit.write(file, rs.map(r => ujson.write(r.row)))
    ()
  }

  // ---- R16-1: who/which questions that point at one particular person ------------------------------

  private val pointing = Vector(
    "'which of them': 'which' has no population noun, so 'them' has no antecedent" ->
      "Which of them has the most publications between 2010 and 2029?",
    "singular 'his' after a plural population noun ('which researchers among his')" ->
      "Which researchers among his coauthors have the most publications between 1996 and 2009?",
    "copula phrase 'who is her ...' (singular possessive, window)" ->
      "Who is her most prolific coauthor between 2010 and 2029?",
    "slot 'worked with him' after a plural population noun" ->
      "Which researchers who worked with him have the most publications between 1996 and 2009?",
    "slot 'collaborated with her' before 'and', after a plural population noun" ->
      "Which researchers collaborated with her and have the most distinct coauthors between 2010 and 2029?",
    "slot 'collaborators of X' after 'who among', X a non-word matching nobody" ->
      "Who among the collaborators of Quillfeather has the most distinct coauthors between 1996 and 2009?"
  )

  /** The refusal invariant of the work order (repair 20, code review round 5 INFO R5-2: the one
    * shared `P9Kit.PersonRefusal.problems`, self-checked by `P9Repair18Spec` R18-5 and
    * `P9Repair20Spec` R20-5; it also asserts the scope wording of the reason, which this spec's own
    * copy did not): the plan is a ranking that names nobody (so the case reaches the rule),
    * abstained before synthesis with the person reason (repair 18, code review round 4 INFO R4-3),
    * no "Ranked by", no window-wide ranking in the bundle, no stated claims, no unread-words note,
    * only allowlisted templates.
    */
  private def refusalProblems(r: Run): Vector[String] =
    P9Kit.PersonRefusal.problems(
      r.o,
      QuestionCoverage.asksForResearchers(r.question),
      r.synthesisCalls,
      r.templatesOk
    )

  test(
    "R16-1 (human decision 'Extend the rule'): this suite's own who/which ranking questions with an unresolved pronoun, possessive or person-slot filler are refused before synthesis, never the window-wide ranking, with no 'Ranked by' and no stated claims"
  ) {
    val rs = pointing.map((k, q) => run(k, q))
    rows("r16-1-who-which-person-references.jsonl", rs)
    rs.foreach(r => println(s"P9 REPAIR-16 R16-1 ${r.kind}: ${r.show}"))
    println(
      P9Kit.provenance(
        "P9Repair16Spec.R16-1",
        s"cases=${rs.size} abstained=${rs.count(_.o.abstained)} rankingPlans=${rs
            .count(r => isRankingPlan(r.o))} personReason=${rs.count(_.o.abstentionReason.exists(_.contains(PersonReason)))} " +
          s"windowWideRanking=${rs.count(r => windowWideRanking(r.o))} rankedInSummary=${rs.count(_.rankedInSummary)} " +
          s"stated=${rs.map(r => P9Kit.stated(r.o).size).sum} synthesisCalls=${rs.map(_.synthesisCalls).sum} " +
          s"unreadNote=${rs.count(_.unreadNote)} withProblems=${rs
              .count(r => refusalProblems(r).nonEmpty)}"
      )
    )
    val bad = rs
      .filter(r => refusalProblems(r).nonEmpty)
      .map(r => s"${r.kind}: ${refusalProblems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R16-2: over-refusal controls ----------------------------------------------------------------

  private val controls = Vector(
    "'Which researchers ... their' (population noun antecedent)" ->
      "Which researchers have the most distinct coauthors between 1996 and 2009, and what are their names?",
    "'Which authors ... who are their' (population noun antecedent across a copula phrase)" ->
      "Which authors published the most papers between 2010 and 2029 and who are their coauthors?",
    "'Who ... and what are their' (interrogative antecedent, no comma)" ->
      "Who wrote the most publications between 1996 and 2009 and what are their coauthor counts?",
    "'Who ... and what are their' with a semantic operation in the plan" ->
      "Who has the most publications between 1996 and 2009 and what are their research areas?",
    "'Who are the ... and ... they' (pronoun after the copula phrase ends)" ->
      "Who are the most prolific authors between 2010 and 2029 and how many papers did they write?",
    "'Which scientist ... his' (singular population noun antecedent)" ->
      "Which scientist has the most distinct coauthors between 1996 and 2009, and what is his publication count?"
  )

  private def controlProblems(r: Run): Vector[String] = Vector(
    Option.when(r.o.abstained)(s"abstained: ${r.o.abstentionReason.getOrElse("")}"),
    Option.when(!windowWideRanking(r.o))("no window-wide ranking in the bundle"),
    Option.when(!r.rankedInSummary)("the summary states no ranking"),
    Option.when(P9Kit.stated(r.o).isEmpty)("no claims stated"),
    Option.when(r.synthesisCalls != 1)(s"${r.synthesisCalls} synthesis calls"),
    Option.when(!r.templatesOk)("a query outside the template allowlist ran")
  ).flatten

  test(
    "R16-2 (over-refusal controls): this suite's own who/which ranking questions whose pronoun has an antecedent ('Which researchers ... their', 'Who ... and what are their', 'Which scientist ... his') are still answered as the window-wide ranking"
  ) {
    val rs = controls.map((k, q) => run(k, q))
    rows("r16-2-over-refusal-controls.jsonl", rs)
    rs.foreach(r => println(s"P9 REPAIR-16 R16-2 ${r.kind}: ${r.show}"))
    println(
      P9Kit.provenance(
        "P9Repair16Spec.R16-2",
        s"cases=${rs.size} answered=${rs.count(!_.o.abstained)} windowWideRanking=${rs
            .count(r => windowWideRanking(r.o))} rankedInSummary=${rs.count(_.rankedInSummary)} " +
          s"stated=${rs.map(r => P9Kit.stated(r.o).size).sum} synthesisCalls=${rs.map(_.synthesisCalls).sum} " +
          s"withProblems=${rs.count(r => controlProblems(r).nonEmpty)}"
      )
    )
    val bad = rs
      .filter(r => controlProblems(r).nonEmpty)
      .map(r => s"${r.kind}: ${controlProblems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
  }
}
