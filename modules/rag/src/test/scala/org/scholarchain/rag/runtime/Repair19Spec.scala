package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*

/** Phase 9 repair 19 (rag-engineer): code review round 5 finding R5-1 (human decision 2026-11-15,
  * "Fix R5-1", option (b) of the review) and INFO R5-3.
  *
  * Written before the fix against the public API, so each defect test failed before the repair
  * (logged in `modules/rag/target/p9-repair-19/rag-repair19spec-before.log`) and passes after it.
  * The over-refusal controls must be answered as the window-wide ranking before and after.
  */
class Repair19Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def facts(o: RagOutcome): Vector[(String, EvidenceFact)] =
    o.bundle.toVector
      .flatMap(_.graphEvidence)
      .flatMap(i => EvidenceFact.decode(i).map(i.evidenceId -> _))

  private def kept(o: RagOutcome): Vector[AnswerClaim] =
    o.response.claims.filter(c =>
      c.verificationStatus == VerificationStatus.VERIFIED ||
        c.verificationStatus == VerificationStatus.PARTIALLY_SUPPORTED
    )

  /** A ranking over the whole window (no filter) that a kept claim cites. */
  private def globalRanking(o: RagOutcome): Boolean =
    !o.abstained && facts(o).exists {
      case (id, r: RankingFact) => r.filters.isEmpty && kept(o).exists(_.evidenceIds.contains(id))
      case _                    => false
    }

  /** Any ranking over the whole window in the bundle, cited or not. */
  private def windowWide(o: RagOutcome): Boolean =
    facts(o).exists {
      case (_, r: RankingFact) => r.filters.isEmpty
      case _                   => false
    }

  private val RankingOps =
    Set(
      QueryOperation.RESEARCHER_RANKING,
      QueryOperation.MAXIMUM_TEAM_SIZE,
      QueryOperation.BRIDGE_RANKING
    )

  /** The plan is a ranking that names no researcher: the case reaches the person-reference rule. */
  private def rankingNamingNobody(o: RagOutcome): Boolean =
    o.plan.exists(p => p.researcherNames.isEmpty && p.operations.exists(RankingOps))

  private final class RecordingLocal extends org.scholarchain.rag.llm.LanguageModel {
    private val local = new org.scholarchain.rag.llm.LocalLanguageModel
    val tasks = scala.collection.mutable.ArrayBuffer.empty[String]
    def modelId: String = local.modelId
    def complete(r: org.scholarchain.rag.llm.ModelRequest) = {
      tasks += r.task.toString; local.complete(r)
    }
  }

  private def show(q: String, o: RagOutcome): String =
    s"'$q': abstained=${o.abstained} globalRanking=${globalRanking(o)} plan=${o.plan
        .map(p => p.operations.mkString("+") + " names=" + p.researcherNames.mkString("|"))
        .getOrElse("-")} unreadNote=${o.gaps.contains(QuestionCoverage.UnreadNote)} reason=${o.abstentionReason
        .getOrElse("-")
        .take(300)}"

  /** The phrase every person-reference abstention states (since rag-question-coverage/6). */
  private val PersonPhrase = "refers to one particular person"

  /** The who/which wording of the person reason (`/7`, `/8` R4-4). */
  private val WhoWhichScope =
    "the who/which question is about that person, not about all researchers"

  /** The refusal invariant: a ranking plan naming nobody, abstained before synthesis with the
    * person reason in its who/which wording, the pronoun named, no window-wide ranking, no claims,
    * no unread-words note.
    */
  private def refusalProblems(q: String, word: String): Option[String] = {
    val model = new RecordingLocal
    val o = sample().ask(q, model)
    println(s"P9 REPAIR-19 refusal ${show(q, o)} tasks=${model.tasks.mkString("+")}")
    val reason = o.abstentionReason.getOrElse("")
    Option.when(
      !rankingNamingNobody(o) || !o.abstained || globalRanking(o) || windowWide(o) ||
        !reason.contains(PersonPhrase) || !reason.contains(WhoWhichScope) ||
        !reason.contains(s"'$word'") || model.tasks.contains("SYNTHESIZE_ANSWER") ||
        o.response.claims.nonEmpty || o.gaps.contains(QuestionCoverage.UnreadNote)
    )(show(q, o))
  }

  /** The answer invariant of a control: a ranking plan naming nobody, answered as the window-wide
    * ranking, no person reason.
    */
  private def controlProblems(q: String): Option[String] = {
    val o = sample().ask(q)
    println(s"P9 REPAIR-19 control ${show(q, o)}")
    Option.when(
      !rankingNamingNobody(o) || !globalRanking(o) ||
        o.abstentionReason.exists(_.contains(PersonPhrase))
    )(show(q, o))
  }

  // ---- R5-1: a plural possessive deeper in the interrogative's own phrase ------------------------

  /** The review's two scenarios (work order) and variants of this repair. Under `/8` each was
    * answered as the window-wide ranking ("who" became the antecedent); `/7` refused each.
    */
  private val deeperOwnPhrase: Vector[(String, String)] = Vector(
    // copular phrase, a pronoun directly after a partitive "of" (review scenario A)
    "Who are the most prolific of their coauthors between 2010 and 2029?" -> "their",
    // partitive phrase up to the next verb (review scenario B)
    "Who among the coauthors of their group has the most papers between 2010 and 2029?" -> "their",
    // variants: copular, "the top 5 of their", window first
    "Who are the top 5 of their coauthors by publication count between 1996 and 2009?" -> "their",
    // copular, an object pronoun directly after "of" ("of them")
    "Who are the most prolific of them between 1996 and 2009?" -> "them",
    // partitive, a number and "of" in the phrase, the verb later
    "Who among the top 10 of their coauthors has the most distinct coauthors between 2010 and 2029?" -> "their",
    // partitive, a relation noun of "their team", ended by "published"
    "Who among the collaborators of their team published the most papers between 1996 and 2009?" -> "their"
  )

  test(
    "R5-1 (human decision 'Fix R5-1', option (b)): a plural possessive deeper in the interrogative's own phrase (copular: directly after 'of'; partitive: before the next verb) is not bound by 'who', so the ranking that names nobody abstains with the person reason; no synthesis call, never the window-wide ranking"
  ) {
    val bad = deeperOwnPhrase.flatMap((q, w) => refusalProblems(q, w))
    assertEquals(bad, Vector.empty[String])
  }

  /** Every refusal of R18-4 and `Repair17Spec` (R4-2 boundary) and the R4-1 object pronouns must
    * still abstain with the person reason (the change only adds abstentions).
    */
  test(
    "R5-1 refusal controls: R18-4 ('Who are their ...', 'Who among their ...') and the R4-1 object pronouns still abstain with the person reason"
  ) {
    val qs = Vector(
      "Who are their coauthors with the most papers between 1996 and 2009?" -> "their",
      "Who among their coauthors wrote the most papers between 1996 and 2009?" -> "their",
      "Who has the most joint publications with them between 2010 and 2029?" -> "them",
      "Who wrote the most papers with them between 2010 and 2029?" -> "them"
    )
    val bad = qs.flatMap((q, w) => refusalProblems(q, w))
    assertEquals(bad, Vector.empty[String])
  }

  /** Rankings whose pronoun refers to the researchers asked for: R18-3 and its variant, a pronoun
    * after the partitive phrase's verb, a pronoun after the clause boundary that ends a copular
    * phrase.
    */
  private val referBack: Vector[String] = Vector(
    "Who are the top 10 by their publication count between 2010 and 2029?",
    "Who are the top 5 ranked by their publication count between 1996 and 2009?",
    "Who among the top 10 has the most papers with their coauthors between 2010 and 2029?",
    "Who published the most papers between 2010 and 2029 with their coauthors?"
  )

  test(
    "R5-1 over-refusal controls: 'Who are the top 10 by their publication count ...' (R18-3) and its variant, and a pronoun after the partitive phrase's verb, are still answered as the window-wide ranking"
  ) {
    val bad = referBack.flatMap(controlProblems)
    assertEquals(bad, Vector.empty[String])
  }

  // ---- the rule itself, on a plan that names nobody ---------------------------------------------

  test(
    "rag-question-coverage/9: the partitive own phrase runs to the next verb or clause boundary, and in a copular phrase a pronoun directly after 'of' is in the own phrase; every /8 outcome that abstained still does"
  ) {
    val plan = sample().ask("Who has the most distinct coauthors between 2010 and 2029?").plan.get
    assertEquals(plan.researcherNames, Vector.empty[String])
    def refs(q: String) = QuestionCoverage.personReferences(q, plan)
    val cases: Vector[(String, Vector[String])] = Vector(
      // R5-1: deeper in the own phrase (answered under /8)
      "Who are the most prolific of their coauthors?" -> Vector("their"),
      "Who are the most prolific of them?" -> Vector("them"),
      "Who is the one of their coauthors with the most papers?" -> Vector("their"),
      "Who are the coauthors of their coauthors?" -> Vector("their"),
      "Who among the coauthors of their group has the most papers?" -> Vector("their"),
      "Who among the top 10 of their coauthors has the most papers?" -> Vector("their"),
      "Who among the collaborators of their team published the most papers?" -> Vector("their"),
      "Who of the most prolific of them has the most papers?" -> Vector("them"),
      "Whom among the coauthors of their group should I ask?" -> Vector("their"),
      // the copular phrase ends at a clause boundary; the partitive phrase also at a verb
      "Who are the coauthors with the most papers, and what are their topics?" -> Vector.empty,
      "Who among the top 10 has the most papers with their coauthors?" -> Vector.empty,
      "Who among the coauthors wrote the most papers with their coauthors?" -> Vector.empty,
      "Who among the researchers published the most papers with their coauthors?" -> Vector.empty,
      // /8 own phrase (unchanged) and the R4-2 answered forms (unchanged)
      "Who are their coauthors with the most publications?" -> Vector("their"),
      "Who are all their coauthors with the most publications?" -> Vector("their"),
      "Who among their coauthors has the most publications?" -> Vector("their"),
      "Who among all of their coauthors has the most publications?" -> Vector("their"),
      "Who of them has the most publications?" -> Vector("them"),
      "Who is their most prolific coauthor?" -> Vector("their"),
      "Who are they?" -> Vector("they"),
      "Who are the top 10 by their publication count?" -> Vector.empty,
      "Who are the top 5 ranked by their publication count?" -> Vector.empty,
      "Who are the researchers ranked by their publication count?" -> Vector.empty,
      "Who has the most coauthors and what are their topics?" -> Vector.empty,
      "Who has the most coauthors, and who are they?" -> Vector.empty,
      "Who published the most papers with their coauthors?" -> Vector.empty,
      // R4-1 unchanged
      "Who are the coauthors of them with the most publications?" -> Vector("them"),
      "Who has the most joint publications with them?" -> Vector("them")
    )
    val bad = cases.flatMap { (q, want) =>
      val got = refs(q)
      Option.when(got != want)(s"'$q': want=$want got=$got")
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R5-3 (INFO): "wrote", "write", "written" are question vocabulary ----------------------------

  test(
    "R5-3 (INFO): 'wrote', 'write' and 'written' are question vocabulary, so 'List the authors that wrote the most papers ...' is answered as the window-wide ranking (N2 no longer abstains on 'wrote') and 'Who wrote the most papers ...' states no unread-words note"
  ) {
    val plan = sample().ask("Who has the most distinct coauthors between 2010 and 2029?").plan.get
    for (w <- Vector("wrote", "write", "written"))
      assert(QuestionCoverage.Known(w), s"'$w' is not in Known")
    assertEquals(
      QuestionCoverage.unread("List the authors that wrote the most papers.", plan),
      Vector.empty[String]
    )
    val q = "List the authors that wrote the most papers between 2010 and 2029."
    val o = sample().ask(q)
    println(s"P9 REPAIR-19 R5-3 ${show(q, o)}")
    assert(rankingNamingNobody(o), show(q, o))
    assert(globalRanking(o), show(q, o))
    val w = "Who wrote the most papers with their coauthors between 1996 and 2009?"
    val ow = sample().ask(w)
    println(s"P9 REPAIR-19 R5-3 ${show(w, ow)}")
    assert(globalRanking(ow), show(w, ow))
    assert(!ow.gaps.contains(QuestionCoverage.UnreadNote), show(w, ow))
  }

  test(
    "R5-3 person-slot controls: 'wrote with X', 'worked with X', 'does X write' are still slots after 'wrote', 'write', 'written' joined the vocabulary"
  ) {
    val plan = sample().ask("Who has the most distinct coauthors between 2010 and 2029?").plan.get
    def refs(q: String) = QuestionCoverage.personReferences(q, plan)
    val cases: Vector[(String, Vector[String])] = Vector(
      "Which researchers wrote with bridge the most papers?" -> Vector("bridge"),
      "Which researchers worked with field the most?" -> Vector("field"),
      "How many papers does field write?" -> Vector("field"),
      "How many papers did field write with bridge?" -> Vector("field", "bridge"),
      "Which papers were written with him?" -> Vector("him")
    )
    val bad = cases.flatMap { (q, want) =>
      val got = refs(q)
      Option.when(got != want)(s"'$q': want=$want got=$got")
    }
    assertEquals(bad, Vector.empty[String])
    val q = "List the researchers that wrote with field the most papers between 2010 and 2029."
    val o = sample().ask(q)
    println(s"P9 REPAIR-19 R5-3 slot ${show(q, o)}")
    // the slot, not N2 on an unread "wrote", is what refuses it now
    assert(o.abstained && !windowWide(o), show(q, o))
    assert(
      o.abstentionReason.exists(r => r.contains(PersonPhrase) && r.contains("'field'")),
      show(q, o)
    )
  }

  // ---- versions ---------------------------------------------------------------------------------

  test(
    "repair 19 versions (current since P11 repair 13: rag-question-coverage/9, rag-workflow/11); safe text and gap notes unchanged"
  ) {
    // P11 repair 13 (deliberate update): workflow /10 -> /11, prompt v6 -> v7 (P11Repair13Spec)
    assertEquals(RagVersions.Coverage, "rag-question-coverage/9")
    assertEquals(RagVersions.Workflow, "rag-workflow/11")
    assertEquals(RagVersions.SafeText, "rag-safe-text/2")
    assertEquals(RagVersions.GapNotes, "rag-gap-notes/1")
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8") // P14-WO-04 (v7 frozen)
  }
}
