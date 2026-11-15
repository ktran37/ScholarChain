package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.*

/** Phase 9 repair 14 (test-engineer): code review round 3 finding R3-1 (LOW), human decision
  * 2026-11-15 "Narrowed fix": a question that is not a global who/which question and points at one
  * particular person (a pronoun subject, a possessive, or "coauthors of X") while no researcher is
  * resolved is refused; an imperative ranking that points at nobody ("List the top 10 researchers
  * by ...") is still answered. Before rag repair 13 (`rag-question-coverage/6`, `rag-workflow/7`)
  * such questions became the window-wide ranking with no note; the failing-before evidence is rag's
  * `modules/rag/target/p9-repair-13/rag-repair13spec-before.log` ("Failed 6, Passed 3"), copied to
  * `docs/agent-runs/phase-09/verification/p9-repair-13/`. The questions here are this suite's own
  * wordings, different from rag's `Repair13Spec`.
  *
  * What is true comes only from what this spec plants (a researcher node with a stable ID seeded
  * `p9-repair-14`, `P9Repair12Spec.plant`'s shape) and from the vendored Phase 7 sample. Outcomes
  * are read from the public outputs (response, gap notes, evidence bundle, model requests).
  */
class P9Repair14Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private def idOf(name: String): String =
    "scid-v1:" + P9Oracle.sha256(s"p9-repair-14:$name".getBytes("UTF-8")).take(32)

  private def plant(name: String)(s: RuntimeFixtures.Sample): String = {
    val id = idOf(name)
    s.graph.addNode(
      id,
      "Researcher",
      "displayName" -> GraphValue.GString(name),
      "normalizedName" -> GraphValue.GString(NameFold.normalizeName(name)),
      "identityConfidence" -> GraphValue.GDouble(0.0),
      "resolutionPolicyVersion" -> GraphValue.GString("researcher-identity-policy/2"),
      "runId" -> GraphValue.GString(P9Oracle.Run)
    )
    id
  }

  /** Any ranking over the whole window (no filter) in the bundle, cited or not (repair 20: the
    * shared `P9Kit.PersonRefusal` definition).
    */
  private def windowWideRanking(o: RagOutcome): Boolean = P9Kit.PersonRefusal.windowWideRanking(o)

  private def reached(o: RagOutcome): Set[String] =
    o.resolutions.flatMap(r => r.resolved.toVector ++ r.candidates).map(_.researcherId).toSet

  /** The words of `QuestionCoverage.UnreadNote` that would be false for a checked name. */
  private val FalseNoMatch = P9Kit.PersonRefusal.FalseNoMatch

  final case class Run(
      kind: String,
      question: String,
      plantedId: Option[String],
      o: RagOutcome,
      synthesisCalls: Int,
      templatesOk: Boolean
  ) {
    def unreadNote: Boolean = P9Kit.PersonRefusal.unreadNote(o)
    def row: ujson.Obj = ujson.Obj(
      "spec" -> "P9Repair14Spec",
      "run" -> P9Kit.RunTag,
      "rules" -> P9Kit.Rules,
      "kind" -> kind,
      "question" -> question,
      "plantedId" -> plantedId.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
      "abstained" -> o.abstained,
      "reason" -> o.abstentionReason.getOrElse(""),
      "operations" -> o.plan.toVector.flatMap(_.operations.map(_.toString)),
      "windowWideRanking" -> windowWideRanking(o),
      "rankedInSummary" -> o.response.answer.summary.contains("Ranked by"),
      "unreadNote" -> unreadNote,
      "reached" -> reached(o).toVector.sorted,
      "synthesisCalls" -> synthesisCalls,
      "templatesOk" -> templatesOk
    )
    def show: String =
      s"'$question': abstained=${o.abstained} windowWideRanking=${windowWideRanking(o)} " +
        s"unreadNote=$unreadNote synthesisCalls=$synthesisCalls reason=${o.abstentionReason.getOrElse("-").take(220)}"
  }

  private def run(kind: String, question: String, planted: Option[String] = None): Run = {
    val s = P9Kit.sample(withSemantic = false)
    val id = planted.map(n => plant(n)(s))
    val model = ScriptedModel.synthesis(ScriptedModel.Local)
    val o = P9Kit.ask(s, question, model)
    Run(
      kind,
      question,
      id,
      o,
      model.requests.count(_.task == ModelTask.SYNTHESIZE_ANSWER),
      s.graph.queries.forall(q => GraphTemplates.byText(q.text).isDefined)
    )
  }

  private def rows(file: String, rs: Vector[Run]): Unit = {
    P9Kit.write(file, rs.map(r => ujson.write(r.row)))
    ()
  }

  /** The words of `QuestionCoverage.personReason` that every person-reference refusal carries
    * (repair 18, code review round 4 INFO R4-3: the reason, not only the outcome, is asserted).
    */
  private val PersonReason = P9Kit.PersonRefusal.Reason

  /** The refusal invariant (repair 20, code review round 5 INFO R5-2: the one shared
    * `P9Kit.PersonRefusal.problems`, self-checked by `P9Repair18Spec` R18-5 and `P9Repair20Spec`
    * R20-5; it also asserts the scope wording of the reason, which this spec's own copy did not): a
    * ranking plan naming nobody, abstained before synthesis with the person reason, no ranking
    * stated or in the bundle, no unread-words note, only allowlisted templates.
    */
  private def refusalProblems(r: Run): Vector[String] =
    P9Kit.PersonRefusal.problems(
      r.o,
      QuestionCoverage.asksForResearchers(r.question),
      r.synthesisCalls,
      r.templatesOk
    )

  // ---- R14-1: questions that point at one particular person ---------------------------------------

  private val pointing = Vector(
    "pronoun subject 'she' (work order wording)" ->
      "How many distinct coauthors does she have between 2010 and 2029?",
    "pronoun subject 'she', no window" -> "How many distinct coauthors does she have?",
    "pronoun subject 'he', no do-support" ->
      "What is the number of distinct coauthors he has between 1996 and 2009?",
    "possessive 'his coauthors'" ->
      "Show his coauthors with the most distinct coauthors between 1996 and 2009.",
    "possessive 'his coauthors', count" ->
      "How many distinct coauthors do his coauthors have between 2010 and 2029?",
    "possessive 'her collaborators'" ->
      "Rank her collaborators by distinct coauthors between 2010 and 2029.",
    "'coauthors of X', X a capitalised vocabulary word matching nobody" ->
      "List the coauthors of May with the most distinct coauthors between 2010 and 2029.",
    "'collaborators of X', X lower case matching nobody" ->
      "Rank the collaborators of bridge by distinct coauthors between 1996 and 2009.",
    "'coauthors of X', X a pronoun object" ->
      "Show the coauthors of him with the most publications between 2010 and 2029."
  )

  test(
    "R14-1 (R3-1, human decision 'Narrowed fix'): outside a global who/which question, a pronoun subject, a possessive or 'coauthors of X' with no resolvable X is refused before synthesis, never the window-wide ranking, and never with the unread-words note"
  ) {
    val rs = pointing.map((k, q) => run(k, q))
    rows("r14-1-person-references.jsonl", rs)
    rs.foreach(r => println(s"P9 REPAIR-14 R14-1 ${r.kind}: ${r.show}"))
    println(
      P9Kit.provenance(
        "P9Repair14Spec.R14-1",
        s"cases=${rs.size} abstained=${rs.count(_.o.abstained)} personReason=${rs
            .count(_.o.abstentionReason.exists(_.contains(PersonReason)))} windowWideRanking=${rs
            .count(r => windowWideRanking(r.o))} " +
          s"unreadNote=${rs.count(_.unreadNote)} synthesisCalls=${rs.map(_.synthesisCalls).sum} " +
          s"withProblems=${rs.count(r => refusalProblems(r).nonEmpty)}"
      )
    )
    val bad = rs
      .filter(r => refusalProblems(r).nonEmpty)
      .map(r => s"${r.kind}: ${refusalProblems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R14-2: "he, kaiming" inside a who/which question --------------------------------------------

  test(
    "R14-2 (R3-1 related): with Kaiming He planted, a lower-case 'he, kaiming' inside a who/which question is checked as a name, so the answer never says the words 'match no researcher name' and is never the window-wide ranking"
  ) {
    val qs = Vector(
      "Who among the coauthors of he, kaiming has the most distinct coauthors between 2010 and 2029?",
      "Which researchers wrote the most joint publications with he, kaiming between 2010 and 2029?"
    )
    val rs = qs.map(q => run("he, kaiming (planted Kaiming He)", q, Some("Kaiming He")))
    rows("r14-2-he-kaiming.jsonl", rs)
    rs.foreach(r =>
      println(
        s"P9 REPAIR-14 R14-2 ${r.show} plantedReached=${reached(r.o).contains(r.plantedId.get)}"
      )
    )
    println(
      P9Kit.provenance(
        "P9Repair14Spec.R14-2",
        s"cases=${rs.size} abstained=${rs.count(_.o.abstained)} plantedReached=${rs
            .count(r => reached(r.o).contains(r.plantedId.get))} windowWideRanking=${rs
            .count(r => windowWideRanking(r.o))} unreadNoteFalse=${rs.count(_.unreadNote)}"
      )
    )
    val bad = rs.flatMap { r =>
      Vector(
        Option.when(r.unreadNote)(s"'${r.question}': the answer says the words $FalseNoMatch"),
        Option.when(windowWideRanking(r.o))(s"'${r.question}': window-wide ranking"),
        Option.when(r.o.response.answer.summary.contains("Ranked by"))(
          s"'${r.question}': the summary states a ranking"
        ),
        Option.when(!reached(r.o).contains(r.plantedId.get))(
          s"'${r.question}': the planted Kaiming He is not reached"
        ),
        Option.when(!r.templatesOk)(s"'${r.question}': a query outside the template allowlist")
      ).flatten
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R14-3: controls that point at nobody ---------------------------------------------------------

  test(
    "R14-3 (R3-1 controls): 'List the top 10 researchers by distinct coauthors between 2010 and 2029' and 'Show the most prolific authors' are still answered as the window-wide ranking"
  ) {
    val qs = Vector(
      "List the top 10 researchers by distinct coauthors between 2010 and 2029",
      "Show the most prolific authors"
    )
    val rs = qs.map(q => run("control", q))
    rows("r14-3-controls.jsonl", rs)
    rs.foreach(r => println(s"P9 REPAIR-14 R14-3 ${r.show} stated=${P9Kit.stated(r.o).size}"))
    println(
      P9Kit.provenance(
        "P9Repair14Spec.R14-3",
        s"cases=${rs.size} answered=${rs.count(!_.o.abstained)} windowWideRanking=${rs
            .count(r => windowWideRanking(r.o))} rankedInSummary=${rs
            .count(_.o.response.answer.summary.contains("Ranked by"))}"
      )
    )
    val bad = rs.flatMap { r =>
      Vector(
        Option.when(r.o.abstained)(s"'${r.question}': abstained: ${r.o.abstentionReason}"),
        Option.when(!windowWideRanking(r.o))(s"'${r.question}': no window-wide ranking"),
        Option.when(!r.o.response.answer.summary.contains("Ranked by"))(
          s"'${r.question}': the summary states no ranking"
        ),
        Option.when(r.synthesisCalls != 1)(s"'${r.question}': ${r.synthesisCalls} synthesis calls"),
        Option.when(!r.templatesOk)(s"'${r.question}': a query outside the template allowlist")
      ).flatten
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R14-4: a possessive inside a global who/which question ----------------------------------------
  //
  // Repair 14 recorded these two questions as an observation (both answered as the window-wide
  // ranking: `verification/p9-repair-14/sbt-check.log`, "cases=2 answered=2 windowWideRanking=2").
  // Repair 16 asserts them, after the human's decision "Extend the rule" (run-status.md, "Decision
  // after repair 14") and rag repair 15 (`rag-question-coverage/7`, `rag-workflow/8`): a ranking
  // plan that names no researcher abstains inside a who/which question too when a singular
  // possessive has no singular antecedent. Failing-before evidence: the repair 14 observation line
  // above, and rag's `rag-repair15spec-before.log`.

  test(
    "R14-4 (R3-1, human decision 'Extend the rule', asserted since repair 16): a singular possessive inside a who/which ranking question is refused before synthesis, never the window-wide ranking, with no 'Ranked by' and no stated claims"
  ) {
    val qs = Vector(
      "Which of her coauthors has the most distinct coauthors between 2010 and 2029?",
      "Who are her coauthors with the most distinct coauthors between 2010 and 2029?"
    )
    val rs = qs.map(q => run("possessive inside who/which", q))
    rows("r14-4-who-which-possessive.jsonl", rs)
    rs.foreach(r => println(s"P9 REPAIR-16 R14-4 ${r.show}"))
    println(
      P9Kit.provenance(
        "P9Repair14Spec.R14-4",
        s"cases=${rs.size} abstained=${rs.count(_.o.abstained)} answered=${rs
            .count(!_.o.abstained)} personReason=${rs
            .count(_.o.abstentionReason.exists(_.contains(PersonReason)))} windowWideRanking=${rs
            .count(r => windowWideRanking(r.o))} " +
          s"rankedInSummary=${rs.count(_.o.response.answer.summary.contains("Ranked by"))} " +
          s"stated=${rs.map(r => P9Kit.stated(r.o).size).sum} synthesisCalls=${rs.map(_.synthesisCalls).sum} " +
          s"unreadNote=${rs.count(_.unreadNote)} withProblems=${rs
              .count(r => refusalProblems(r).nonEmpty)}"
      )
    )
    val bad = rs
      .filter(r => refusalProblems(r).nonEmpty)
      .map(r => s"${r.question}: ${refusalProblems(r).mkString("; ")} (${r.show})")
    assertEquals(bad, Vector.empty[String])
  }
}
