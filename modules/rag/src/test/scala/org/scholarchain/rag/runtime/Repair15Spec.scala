package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.storage.api.*

/** Phase 9 repair 15 (rag-engineer): the person-reference rule extended into who/which questions
  * (test-engineer repair 14 observation R14-4; human decision 2026-11-15, "Extend the rule").
  *
  * Written before the fix against the public API, so each defect test failed before the repair
  * (logged in `modules/rag/target/p9-repair-15/rag-repair15spec-before.log`) and passes after it.
  * What is true (which researchers carry a surname) is read from the vendored Phase 7 sample files
  * (`RuntimeFixtures.researcherNames`), never from rag's output. The over-refusal controls (the
  * human's list) must be answered as the window-wide ranking before and after, except where the
  * `/6` rule already refused one of them (a "their" after "who" in a question that is not a global
  * who/which question), which this repair fixes.
  */
class Repair15Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def idOf(name: String): String = "scid-v1:" + Fixtures.hex(s"repair15:$name")

  /** A researcher node with no stored resolution record (planted, not part of the sample). */
  private def plant(name: String)(s: RuntimeFixtures.Sample): RuntimeFixtures.Sample = {
    s.graph.addNode(
      idOf(name),
      "Researcher",
      "displayName" -> GraphValue.GString(name),
      "normalizedName" -> GraphValue.GString(NameFold.normalizeName(name)),
      "identityConfidence" -> GraphValue.GDouble(0.0),
      "resolutionPolicyVersion" -> GraphValue.GString("researcher-identity-policy/2"),
      "runId" -> GraphValue.GString(RuntimeFixtures.Run)
    )
    s
  }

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

  /** Sample researchers whose stored surname (last folded token) is `w` (the oracle). */
  private def bySurname(w: String): Vector[String] =
    RuntimeFixtures.researcherNames.toVector.collect {
      case (id, (_, norm)) if NameFold.tokens(norm).lastOption.contains(w.toLowerCase) => id
    }.sorted

  /** The researcher IDs an abstention reached (resolved or listed as a candidate). */
  private def reached(o: RagOutcome): Set[String] =
    o.resolutions.flatMap(r => r.resolved.toVector ++ r.candidates).map(_.researcherId).toSet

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
    s"'$q': abstained=${o.abstained} globalRanking=${globalRanking(o)} unreadNote=${o.gaps
        .contains(QuestionCoverage.UnreadNote)} plan=${o.plan
        .map(p => p.operations.mkString("+") + " names=" + p.researcherNames.mkString("|"))
        .getOrElse("-")} reason=${o.abstentionReason.getOrElse("-").take(260)}"

  /** The phrase every person-reference abstention states (since rag-question-coverage/6). */
  private val PersonPhrase = "refers to one particular person"

  // ---- R14-4: a reference to one person inside a who/which question abstains -------------------

  /** Who/which questions that the local planner plans as a ranking with no researcher name and that
    * point at one particular person: a third-person singular pronoun or possessive with no
    * antecedent, a "their" inside the interrogative's own phrase, or a person slot whose filler
    * resolved to nobody. The first three are the human's examples.
    */
  private val pointsAtOne: Vector[(String, String)] = Vector(
    "possessive 'her' after 'which of' (R14-4)" -> "Which of her coauthors has the most distinct coauthors between 2010 and 2029?",
    "possessive 'her' after 'who are' (R14-4)" -> "Who are her coauthors with the most distinct coauthors between 2010 and 2029?",
    "slot 'coauthors of May', May resolves to nobody" -> "Which coauthors of May have the most publications between 2010 and 2029?",
    "possessive 'his' after 'which of'" -> "Which of his coauthors has the most publications between 1996 and 2009?",
    "possessive 'her' after 'who has'" -> "Who has the most distinct coauthors among her coauthors between 2010 and 2029?",
    "'their' inside 'which of their'" -> "Which of their coauthors has the most distinct coauthors between 2010 and 2029?",
    "'their' inside 'who are their'" -> "Who are their coauthors with the most distinct coauthors between 2010 and 2029?",
    "'their' inside 'who among their'" -> "Who among their coauthors has the most distinct coauthors between 2010 and 2029?",
    "slot 'coauthors of field' (lower-case vocabulary)" -> "Which coauthors of field have the most publications between 2010 and 2029?",
    "slot 'coauthors of Gorp' (unread, matches nobody)" -> "Which coauthors of Gorp have the most publications between 2010 and 2029?",
    "slot 'coauthors of mean, kaiming' (checked as a unit, nobody)" -> "Which coauthors of mean, kaiming have the most publications between 2010 and 2029?",
    "slot 'coauthors of kaiming mean' (nobody)" -> "Which coauthors of kaiming mean have the most publications between 2010 and 2029?",
    "possessor 'May's' after 'among'" -> "Who has the most distinct coauthors among May's coauthors between 2010 and 2029?"
  )

  test(
    "R14-4 (human decision 'Extend the rule'): inside a who/which question, a ranking plan that resolves no researcher abstains when the question points at one particular person (unresolved pronoun or possessive, or a person slot whose filler resolved to nobody); no synthesis call, never the window-wide ranking"
  ) {
    Vector("may", "field", "gorp", "mean", "kaiming").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String], s"no sample researcher $w")
    )
    val bad = pointsAtOne.flatMap { (kind, q) =>
      val model = new RecordingLocal
      val o = sample().ask(q, model)
      println(s"P9 REPAIR-15 R14-4 $kind ${show(q, o)} tasks=${model.tasks.mkString("+")}")
      Option.when(
        !rankingNamingNobody(o) || !o.abstained || globalRanking(o) ||
          !o.abstentionReason.exists(_.contains(PersonPhrase)) ||
          model.tasks.contains("SYNTHESIZE_ANSWER") || o.response.claims.nonEmpty ||
          o.gaps.contains(QuestionCoverage.UnreadNote)
      )(s"$kind: ${show(q, o)}")
    }
    assertEquals(bad, Vector.empty[String])
  }

  test(
    "R14-4: the who/which person-reference abstention names the reference and does not state that the question is not a who/which question"
  ) {
    val q = "Which of her coauthors has the most distinct coauthors between 2010 and 2029?"
    val o = sample().ask(q)
    assert(o.abstained, show(q, o))
    val reason = o.abstentionReason.getOrElse("")
    assert(reason.contains(PersonPhrase), reason)
    assert(reason.contains("'her'"), reason)
    assert(!reason.contains("not a who/which question"), reason)
    assert(o.response.answer.summary.startsWith("ABSTAINED:"), o.response.answer.summary)
    // outside a who/which question the /6 reason is unchanged
    val n = sample().ask("How many distinct coauthors does he have between 2010 and 2029?")
    assert(
      n.abstentionReason.exists(
        _.contains("it is not a who/which question over all researchers, so it is not answered")
      ),
      n.abstentionReason.toString
    )
  }

  test(
    "R14-4: a slot filler that matches a researcher still abstains with that researcher as a candidate (identity rule first)"
  ) {
    val q = "Which coauthors of May have the most publications between 2010 and 2029?"
    val o = plant("Theresa May")(sample()).ask(q)
    assert(o.abstained && !globalRanking(o), show(q, o))
    assert(reached(o).contains(idOf("Theresa May")), show(q, o))
  }

  // ---- over-refusal controls: the human's list and the earlier decisions ------------------------

  /** Who/which questions that point at nobody: the interrogative or a population noun is the
    * antecedent of a following "their" or "they".
    */
  private val pointsAtNobody: Vector[String] = Vector(
    "Who has the most distinct coauthors between 2010 and 2029?",
    "Which researchers have the most publications and what are their topics?",
    "Who has the most coauthors and what are their topics?",
    "Which authors and their coauthors have the most publications between 1996 and 2009?",
    "Who has the most distinct coauthors between 2010 and 2029, and how many do they have?",
    "Who has the most distinct coauthors between 2010 and 2029, and who are they?",
    "Who are the researchers with the most distinct coauthors between 2010 and 2029?",
    "Which researcher has the most publications between 1996 and 2009, and what are her topics?",
    "Who published the most papers between 1996 and 2009 with their coauthors?"
  )

  test(
    "R14-4 over-refusal controls: a who/which ranking whose pronoun has the interrogative or a population noun as antecedent is answered as the window-wide ranking"
  ) {
    val bad = pointsAtNobody.flatMap { q =>
      val o = sample().ask(q)
      println(s"P9 REPAIR-15 control ${show(q, o)}")
      Option.when(!globalRanking(o) || o.abstentionReason.exists(_.contains(PersonPhrase)))(
        show(q, o)
      )
    }
    assertEquals(bad, Vector.empty[String])
  }

  test(
    "R14-4 controls: the human's earlier who/which decisions are unchanged (common-word notes, 'Smith and Taylor', unread words outside a person slot, alternatives abstain)"
  ) {
    Vector("smith", "taylor", "baker", "zebra", "wranglers").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String], w)
    )
    val st = sample().ask("Who has more distinct coauthors, Smith and Taylor?")
    assert(globalRanking(st), show("Smith and Taylor", st))
    Vector("Smith", "Taylor").foreach(w =>
      assert(st.gaps.contains(QuestionCoverage.commonWordNote(w)), st.gaps.toString)
    )
    val m = sample().ask("Who has the most distinct coauthors, Smith?")
    assert(globalRanking(m), m.abstentionReason.toString)
    assert(m.gaps.contains(QuestionCoverage.commonWordNote("Smith")), m.gaps.toString)
    val b = sample().ask("Who has the most distinct coauthors between 2010 and 2029, Baker?")
    assert(globalRanking(b), b.abstentionReason.toString)
    assert(b.gaps.contains(QuestionCoverage.commonWordNote("Baker")), b.gaps.toString)
    val z = sample().ask(
      "Who has the most distinct coauthors among zebra wranglers between 2010 and 2029?"
    )
    assert(globalRanking(z), z.abstentionReason.toString)
    assert(z.gaps.contains(QuestionCoverage.UnreadNote), z.gaps.toString)
    val alt = sample().ask("Who has more distinct coauthors, Smith or Taylor?")
    assert(alt.abstained && !globalRanking(alt), show("Smith or Taylor", alt))
    assert(!alt.abstentionReason.exists(_.contains(PersonPhrase)), show("Smith or Taylor", alt))
  }

  // ---- the rule itself, on a plan that names nobody ---------------------------------------------

  test(
    "rag-question-coverage/7: the interrogative 'who' is an antecedent of a following 'they'/'their' outside its own phrase; a singular pronoun needs a population noun"
  ) {
    val plan = sample().ask("Who has the most distinct coauthors between 2010 and 2029?").plan.get
    assertEquals(plan.researcherNames, Vector.empty[String])
    def refs(q: String) = QuestionCoverage.personReferences(q, plan)
    val cases: Vector[(String, Vector[String])] = Vector(
      "Who has the most coauthors and what are their topics?" -> Vector.empty,
      "Who has the most coauthors, and who are they?" -> Vector.empty,
      "Who published the most papers with their coauthors?" -> Vector.empty,
      "Which researchers have the most publications and what are their topics?" -> Vector.empty,
      "Which researcher has the most coauthors and what are her topics?" -> Vector.empty,
      "Which authors and their coauthors have the most publications?" -> Vector.empty,
      "Who are their coauthors with the most publications?" -> Vector("their"),
      "Who is their most prolific coauthor?" -> Vector("their"),
      "Who among their coauthors has the most publications?" -> Vector("their"),
      "Who of them has the most publications?" -> Vector("them"),
      "Which of their coauthors has the most publications?" -> Vector("their"),
      "Who are they?" -> Vector("they"),
      "Who are her coauthors with the most distinct coauthors?" -> Vector("her"),
      "Which of her coauthors has the most distinct coauthors?" -> Vector("her"),
      "Who has the most coauthors and what are his topics?" -> Vector("his"),
      "Which coauthors of May have the most publications?" -> Vector("May")
    )
    val bad = cases.flatMap { (q, want) =>
      val got = refs(q)
      Option.when(got != want)(s"'$q': want=$want got=$got")
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- versions ---------------------------------------------------------------------------------

  test(
    "repair 15 versions (current since P11 repair 13: rag-question-coverage/9, rag-workflow/11); safe text and gap notes unchanged"
  ) {
    // repair 17 (deliberate update): /7 -> /8 and /8 -> /9, R4-1, R4-2, R4-4 (Repair17Spec);
    // repair 19 (deliberate update): /8 -> /9 and /9 -> /10, R5-1, R5-3 (Repair19Spec);
    // P11 repair 13 (deliberate update): workflow /10 -> /11, prompt v6 -> v7 (P11Repair13Spec)
    assertEquals(RagVersions.Coverage, "rag-question-coverage/9")
    assertEquals(RagVersions.Workflow, "rag-workflow/11")
    assertEquals(RagVersions.SafeText, "rag-safe-text/2")
    assertEquals(RagVersions.GapNotes, "rag-gap-notes/1")
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8") // P14-WO-04 (v7 frozen)
  }
}
