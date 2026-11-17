package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*

/** Phase 9 repair 20 (test-engineer): adversarial re-test of rag repair 19
  * (`rag-question-coverage/9`, `rag-workflow/10`; the workflow is `rag-workflow/11` since Phase 11
  * P11-REPAIR-13, coverage still `/9`) after code review round 5 finding R5-1 (LOW) and the human's
  * decision "Fix R5-1" (run-status.md, "Decision after code review round 5").
  *
  *   - R5-1: `/8` (R4-2) treated only a pronoun directly after the copula or partitive (plus one
  *     quantifier and "of") as the interrogative's own phrase, so "Who are the most prolific of
  *     their coauthors ..." and "Who among the coauthors of their group ..." let "who" become the
  *     antecedent of "their" and were answered as the window-wide ranking. `/9` (rag repair 19,
  *     option (b)) restores the partitive extent up to the next verb or clause boundary, and in a
  *     copular phrase treats a pronoun directly after an "of" as the own phrase. A ranking plan
  *     naming nobody must then abstain with the who/which person reason.
  *   - Controls: "Who are the top N by their publication count ..." (no "of" before the pronoun),
  *     "Who among the top N has the most papers with their coauthors ..." (the pronoun after the
  *     partitive phrase's verb) and a pronoun after a clause boundary are still answered.
  *
  * Every question differs from rag's `Repair19Spec` (noun, copula, partitive, verb, quantifier or
  * window). Failing-before evidence: rag's
  * `modules/rag/target/p9-repair-19/rag-repair19spec-before.log` and
  * `rag-repair19spec-before-2.log` (all 6 R5-1 refusal questions answered with `globalRanking=true`
  * on the `/8` source; "Failed 5 of 7"), copied to
  * `docs/agent-runs/phase-09/verification/p9-repair-19/`. This suite's own wordings were written
  * after rag's fix and were not run on the `/8` source; the `/8` outcome of each is stated by code
  * reading of `/8`'s rule as quoted in code review round 5 (R5-1 scenarios A and B) in its case
  * label. Nothing is planted: what is true comes only from the vendored Phase 7 sample. Outcomes
  * are read from the public outputs (response, gap notes, evidence bundle, model requests). The
  * invariants are the shared `P9Kit.PersonRefusal` ones (R5-2), self-checked by R20-5 here and
  * R18-5 in `P9Repair18Spec`.
  *
  * Wordings dropped while writing this spec, because they do not reach the rule (recorded, not
  * asserted; `tests/adversarial/target/p9-repair-20-work/targeted-1.log`): "Who were the most
  * active of their coauthors between 2010 and 2029?" and "Who are the top 10 by their number of
  * publications between 1996 and 2009?" (planner: no allowlisted operation matches the question);
  * "Who among the coauthors of their community wrote the most papers between 2010 and 2029?"
  * (`targeted-2.log`: the planner adds COMMUNITY_COMPARISON and the question abstains for a missing
  * community, not with the person reason; the shared invariant rejected it). Those are planner
  * coverage, not the person-reference rule. Moved to the R20-6 observation: "Who among the members
  * of their group wrote the most papers between 2010 and 2029?" is answered as the window-wide
  * ranking, because "members" is a population noun (`PersonWords.PopulationPlural`) and so an
  * antecedent of "their": the `/9` residual rag repair 19 documents (`QuestionCoverage.scala` `/9`
  * residuals, "Who among the researchers of their group ..."), not a new defect.
  */
class P9Repair20Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private val K = P9Kit.PersonRefusal

  final case class Run(
      kind: String,
      question: String,
      whoWhich: Boolean,
      o: RagOutcome,
      synthesisCalls: Int,
      templatesOk: Boolean
  ) {
    val reason: String = o.abstentionReason.getOrElse("")

    /** The quoted words of the person reason ("('their')"), for the report. */
    def named: Vector[String] =
      "\\('([^']+)'\\)".r.findAllMatchIn(reason).map(_.group(1)).toVector

    def row: ujson.Obj = ujson.Obj(
      "spec" -> "P9Repair20Spec",
      "run" -> P9Kit.RunTag,
      "rules" -> P9Kit.Rules,
      "kind" -> kind,
      "question" -> question,
      "whoWhich" -> whoWhich,
      "abstained" -> o.abstained,
      "reason" -> reason,
      "personReason" -> K.personReason(o),
      "named" -> named,
      "operations" -> o.plan.toVector.flatMap(_.operations.map(_.toString)),
      "researcherNames" -> o.plan.toVector.flatMap(_.researcherNames),
      "windowWideRanking" -> K.windowWideRanking(o),
      "rankedInSummary" -> K.rankedInSummary(o),
      "stated" -> P9Kit.stated(o).size,
      "unreadNote" -> K.unreadNote(o),
      "synthesisCalls" -> synthesisCalls,
      "templatesOk" -> templatesOk
    )
    def show: String =
      s"'$question': abstained=${o.abstained} ops=${o.plan.map(_.operations.mkString("+")).getOrElse("-")} " +
        s"names=${o.plan.map(_.researcherNames.mkString("+")).getOrElse("-")} " +
        s"windowWideRanking=${K.windowWideRanking(o)} rankedInSummary=${K.rankedInSummary(o)} " +
        s"stated=${P9Kit.stated(o).size} unreadNote=${K.unreadNote(o)} synthesisCalls=$synthesisCalls " +
        s"named=${named.mkString("+")} reason=${reason.take(260)} gaps=${o.gaps.map(_.take(160)).mkString(" | ")}"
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

  private def refusalProblems(r: Run): Vector[String] =
    K.problems(r.o, r.whoWhich, r.synthesisCalls, r.templatesOk) ++
      Option.when(!r.whoWhich)("not a who/which question (the R5-1 cases are)").toVector

  private def controlProblems(r: Run): Vector[String] =
    K.answerProblems(r.o, r.synthesisCalls, r.templatesOk)

  private def counters(rs: Vector[Run], problems: Run => Vector[String]): String = {
    def n(p: RagOutcome => Boolean): Int = rs.count(r => p(r.o))
    val stated = rs.map(r => P9Kit.stated(r.o).size).sum
    val calls = rs.map(_.synthesisCalls).sum
    val withProblems = rs.count(r => problems(r).nonEmpty)
    s"cases=${rs.size} whoWhich=${rs.count(_.whoWhich)} abstained=${n(_.abstained)} " +
      s"personReason=${n(K.personReason)} rankingPlans=${n(K.isRankingPlan)} " +
      s"windowWideRanking=${n(K.windowWideRanking)} rankedInSummary=${n(K.rankedInSummary)} " +
      s"stated=$stated synthesisCalls=$calls unreadNote=${n(K.unreadNote)} withProblems=$withProblems"
  }

  private def check(
      id: String,
      file: String,
      cases: Vector[(String, String)],
      problems: Run => Vector[String]
  ): Vector[Run] = {
    val rs = cases.map((k, q) => run(k, q))
    P9Kit.write(file, rs.map(r => ujson.write(r.row)))
    rs.foreach(r => println(s"P9 REPAIR-20 $id ${r.kind}: ${r.show}"))
    println(P9Kit.provenance(s"P9Repair20Spec.$id", counters(rs, problems)))
    val bad = rs
      .filter(r => problems(r).nonEmpty)
      .map(r => s"${r.kind}: ${problems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
    rs
  }

  /** The refusal must name the pronoun the case is about (code review round 5 R5-2 noted that R18-1
    * did not assert which word the reason names).
    */
  private def namesPronoun(rs: Vector[Run], pronoun: String): Unit = {
    val wrong = rs.filterNot(_.named.contains(pronoun)).map(r => s"${r.kind}: named=${r.named}")
    assertEquals(wrong, Vector.empty[String], s"every reason must name '$pronoun'")
  }

  // ---- R20-1: copular "Who are the most X of their Y ..." ------------------------------------------

  private val copularOfTheir = Vector(
    "'Who are the most prolific of their collaborators' (noun 'collaborators'; /8: answered, gap 'the most prolific of' not short)" ->
      "Who are the most prolific of their collaborators between 1996 and 2009?",
    "'Who is the most prolific of their coauthors' (singular copula 'is'; /8: answered)" ->
      "Who is the most prolific of their coauthors between 1996 and 2009?",
    "'Who were the most prolific of their collaborators' (past copula 'were'; /8: answered)" ->
      "Who were the most prolific of their collaborators between 2010 and 2029?",
    "'Who are the most influential of their collaborators by publication count' (adjective 'influential', a 'by' phrase after; /8: answered)" ->
      "Who are the most influential of their collaborators by publication count between 2010 and 2029?",
    "'Who are the 3 most prolific of their coauthors' (a number inside the phrase; /8: answered)" ->
      "Who are the 3 most prolific of their coauthors between 2010 and 2029?"
  )

  test(
    "R20-1 (R5-1, human decision 'Fix R5-1'): this suite's own copular 'Who are/is/were the most X of their Y ...' ranking questions naming nobody are refused before synthesis with the who/which person reason naming 'their', never the window-wide ranking"
  ) {
    val rs = check("R20-1", "r20-1-copular-of-their.jsonl", copularOfTheir, refusalProblems)
    namesPronoun(rs, "their")
  }

  // ---- R20-2: partitive "Who among the X of their Y ..." -------------------------------------------

  private val partitiveOfTheir = Vector(
    "'Who among the collaborators of their group has' (noun 'collaborators'; /8: answered, gap 'the collaborators of' not the own phrase)" ->
      "Who among the collaborators of their group has the most publications between 1996 and 2009?",
    "'Who among the coauthors of their team has the most distinct coauthors' (noun 'team'; /8: answered)" ->
      "Who among the coauthors of their team has the most distinct coauthors between 2010 and 2029?",
    "'Who amongst the coauthors of their group published' (partitive 'amongst', verb 'published'; /8: answered)" ->
      "Who amongst the coauthors of their group published the most papers between 1996 and 2009?",
    "'Who among the collaborators of their group wrote' (verb 'wrote', a person verb since R5-3; /8: answered)" ->
      "Who among the collaborators of their group wrote the most papers between 2010 and 2029?"
  )

  test(
    "R20-2 (R5-1, human decision 'Fix R5-1'): this suite's own partitive 'Who among/amongst the X of their Y <verb> ...' ranking questions naming nobody are refused before synthesis with the who/which person reason naming 'their', never the window-wide ranking"
  ) {
    val rs =
      check("R20-2", "r20-2-partitive-of-their.jsonl", partitiveOfTheir, refusalProblems)
    namesPronoun(rs, "their")
  }

  // ---- R20-3: "Who of their collaborators ..." -----------------------------------------------------

  private val whoOfTheir = Vector(
    "'Who of their collaborators has' (work order wording; /8: also abstained, the pronoun directly after the partitive)" ->
      "Who of their collaborators has the most publications between 2010 and 2029?",
    "'Who of their coauthors published' (verb 'published'; /8: also abstained)" ->
      "Who of their coauthors published the most papers between 1996 and 2009?",
    "'Who of all their collaborators has' (one quantifier before the pronoun; /8: also abstained)" ->
      "Who of all their collaborators has the most distinct coauthors between 1996 and 2009?"
  )

  test(
    "R20-3 (R5-1 boundary): 'Who of their collaborators ...' ranking questions naming nobody are refused before synthesis with the who/which person reason naming 'their' (a pronoun directly after the partitive, kept by /9)"
  ) {
    val rs = check("R20-3", "r20-3-who-of-their.jsonl", whoOfTheir, refusalProblems)
    namesPronoun(rs, "their")
  }

  // ---- R20-4: over-refusal controls ----------------------------------------------------------------

  private val controls = Vector(
    "'Who are the top 3 by their publication count' (no 'of' before the pronoun)" ->
      "Who are the top 3 by their publication count between 1996 and 2009?",
    "'Who are the top 10 by their distinct coauthors' (no 'of' before the pronoun, another metric)" ->
      "Who are the top 10 by their distinct coauthors between 2010 and 2029?",
    "'Who among the top 5 has the most joint publications with their coauthors' (pronoun after the partitive phrase's verb)" ->
      "Who among the top 5 has the most joint publications with their coauthors between 2010 and 2029?",
    "'Who among the top 10 published the most papers with their collaborators' (verb 'published' ends the partitive phrase)" ->
      "Who among the top 10 published the most papers with their collaborators between 1996 and 2009?",
    "'Who are the most prolific authors ..., and how many of their ...' (copular 'of their' after a comma and 'and')" ->
      "Who are the most prolific authors between 2010 and 2029, and how many of their papers are joint publications?",
    "'Who among the top 10 has ...; what are their ...' (pronoun after a ';' clause boundary)" ->
      "Who among the top 10 has the most distinct coauthors between 1996 and 2009; what are their publication counts?"
  )

  test(
    "R20-4 (R5-1 over-refusal controls): 'Who are the top N by their publication count ...', 'Who among the top N has the most ... with their coauthors ...' and a pronoun after a clause boundary are still answered as the window-wide ranking"
  ) {
    check("R20-4", "r20-4-controls.jsonl", controls, controlProblems)
  }

  // ---- R20-5: the shared invariant is not vacuous ----------------------------------------------------

  test(
    "R20-5 (R5-2 self-check): the shared P9Kit.PersonRefusal refusal invariant rejects a person reason in the wrong scope wording and rejects an answered control, so every caller (R14, R16, R18, R20) uses a check that can fail"
  ) {
    val refused = run("R20-3 case", whoOfTheir.head._2)
    val answered = run("R20-4 case", controls.head._2)
    val asOther =
      K.problems(refused.o, !refused.whoWhich, refused.synthesisCalls, refused.templatesOk)
    val asIs = K.problems(refused.o, refused.whoWhich, refused.synthesisCalls, refused.templatesOk)
    val control =
      K.problems(answered.o, answered.whoWhich, answered.synthesisCalls, answered.templatesOk)
    P9Kit.write(
      "r20-5-invariant-self-check.jsonl",
      Vector(refused, answered).map(r => ujson.write(r.row))
    )
    println(s"P9 REPAIR-20 R20-5 refused: ${refused.show}")
    println(s"P9 REPAIR-20 R20-5 answered: ${answered.show}")
    println(
      P9Kit.provenance(
        "P9Repair20Spec.R20-5",
        s"asIs=${asIs.size} asOtherScope=${asOther.mkString("; ")} control=${control.mkString("; ")}"
      )
    )
    assert(refused.whoWhich, s"the case is a who/which question (${refused.show})")
    assertEquals(asIs, Vector.empty[String])
    assert(
      asOther.exists(_.startsWith("the person reason does not use the scope wording")),
      s"the invariant must reject the wrong scope wording: $asOther"
    )
    assert(
      control.contains("answered"),
      s"the invariant must reject an answered question: $control"
    )
  }

  // ---- R20-6: observation, a population noun inside the partitive own phrase ------------------------
  //
  // Not asserted: rag repair 19 documents this as a `/9` residual (answered direction, "as in /6:
  // it names nobody"); whether to accept it is the human's call. Only reachability is asserted, so
  // the printed outcome is the rule's and not the planner's.

  private val populationInOwnPhrase = Vector(
    "'Who among the members of their group wrote' (population noun 'members')" ->
      "Who among the members of their group wrote the most papers between 2010 and 2029?",
    "'Who among the scientists of their team has' (population noun 'scientists')" ->
      "Who among the scientists of their team has the most publications between 1996 and 2009?"
  )

  test(
    "R20-6 (OBSERVATION, /9 residual): 'Who among the members/scientists of their group/team ...' (a population noun inside the partitive own phrase) reaches the rule as a ranking plan naming nobody; its outcome is printed, not asserted"
  ) {
    val rs = populationInOwnPhrase.map((k, q) => run(k, q))
    P9Kit.write("r20-6-population-noun-observation.jsonl", rs.map(r => ujson.write(r.row)))
    rs.foreach(r => println(s"P9 REPAIR-20 R20-6 OBSERVATION ${r.kind}: ${r.show}"))
    println(
      P9Kit.provenance(
        "P9Repair20Spec.R20-6",
        s"${counters(rs, refusalProblems)} answered=${rs.count(!_.o.abstained)}"
      )
    )
    val unreached = rs.filterNot(r => K.isRankingPlan(r.o) && r.templatesOk).map(_.show)
    assertEquals(unreached, Vector.empty[String])
  }
}
