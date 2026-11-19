package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.core.*

/** Phase 9 repair 17 (rag-engineer): code review round 4 findings R4-1 and R4-2 (human decision
  * 2026-11-15, "Fix R4-1 and R4-2") and INFO R4-4.
  *
  * Written before the fix against the public API, so each defect test failed before the repair
  * (logged in `modules/rag/target/p9-repair-17/rag-repair17spec-before.log`) and passes after it.
  * The over-refusal controls must be answered as the window-wide ranking before and after.
  */
class Repair17Spec extends FunSuite {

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
        .getOrElse("-")} reason=${o.abstentionReason.getOrElse("-").take(300)}"

  /** The phrase every person-reference abstention states (since rag-question-coverage/6). */
  private val PersonPhrase = "refers to one particular person"

  /** The who/which wording of the person reason (`/7`) and the wording of every other question. */
  private val WhoWhichScope =
    "the who/which question is about that person, not about all researchers"
  private val OtherScope = "it is not a who/which question over all researchers"

  // ---- R4-1: an object pronoun after "with" never takes its own clause's subject ----------------

  /** Ranking questions whose object pronoun after a co-participant preposition can only be another
    * person: the first three are the work order's examples.
    */
  private val objectPronouns: Vector[(String, String)] = Vector(
    "'which researcher ... with her' (R4-1, work order)" ->
      "Which researcher has the most joint publications with her between 2010 and 2029?",
    "'who ... with them' (R4-1, work order)" ->
      "Who has the most joint publications with them between 2010 and 2029?",
    "'show the researcher ... with her' (R4-1, work order, not who/which)" ->
      "Show the researcher with the most joint publications with her between 2010 and 2029.",
    "'which researchers ... with them' (plural population in the same clause)" ->
      "Which researchers have the most joint publications with them between 2010 and 2029?",
    "'which researcher ... with him?' (object at the end)" ->
      "Which researcher has the most joint publications with him?",
    "'which researcher, between ..., ... with her' (a comma inside the clause)" ->
      "Which researcher, between 2010 and 2029, has the most joint publications with her?"
  )

  test(
    "R4-1 (human decision 'Fix R4-1 and R4-2'): an object pronoun after 'with' never takes its own clause's ranked population or interrogative as antecedent, so the ranking that names nobody abstains with the person reason; no synthesis call, never the window-wide ranking"
  ) {
    val bad = objectPronouns.flatMap { (kind, q) =>
      val model = new RecordingLocal
      val o = sample().ask(q, model)
      println(s"P9 REPAIR-17 R4-1 $kind ${show(q, o)} tasks=${model.tasks.mkString("+")}")
      Option.when(
        !rankingNamingNobody(o) || !o.abstained || globalRanking(o) ||
          !o.abstentionReason.exists(_.contains(PersonPhrase)) ||
          model.tasks.contains("SYNTHESIZE_ANSWER") || o.response.claims.nonEmpty ||
          o.gaps.contains(QuestionCoverage.UnreadNote)
      )(s"$kind: ${show(q, o)}")
    }
    assertEquals(bad, Vector.empty[String])
  }

  /** Rankings whose pronoun refers back: a possessive determiner after "with", an object pronoun
    * whose antecedent lies in an earlier clause.
    */
  private val referBack: Vector[String] = Vector(
    "Who published the most papers between 2010 and 2029 with their coauthors?",
    "Who published the most papers between 1996 and 2009 with their coauthors?",
    "Which researcher has the most joint publications with her coauthors between 2010 and 2029?",
    "Which researcher has the most distinct coauthors between 2010 and 2029, and who published the most papers with her?"
  )

  test(
    "R4-1 over-refusal controls: a possessive determiner after 'with', and an object pronoun whose antecedent lies in an earlier clause, are still answered as the window-wide ranking"
  ) {
    val bad = referBack.flatMap { q =>
      val o = sample().ask(q)
      println(s"P9 REPAIR-17 R4-1 control ${show(q, o)}")
      Option.when(!globalRanking(o) || o.abstentionReason.exists(_.contains(PersonPhrase)))(
        show(q, o)
      )
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R4-2: the own phrase is the pronoun directly after the copula or partitive ---------------

  test(
    "R4-2 (human decision 'Fix R4-1 and R4-2'): a pronoun deep inside a copular 'who' phrase has the interrogative as antecedent, so 'Who are the top 10 by their publication count ...' is answered as the ranking"
  ) {
    val q = "Who are the top 10 by their publication count between 2010 and 2029?"
    val o = sample().ask(q)
    println(s"P9 REPAIR-17 R4-2 ${show(q, o)}")
    assert(rankingNamingNobody(o), show(q, o))
    assert(globalRanking(o), show(q, o))
    assert(!o.abstentionReason.exists(_.contains(PersonPhrase)), show(q, o))
  }

  test(
    "R4-2 refusal controls: a pronoun directly after the copula or partitive (optionally after a determiner) is still the interrogative's own phrase, so the question abstains with the person reason"
  ) {
    val qs = Vector(
      "Who are their coauthors with the most distinct coauthors between 2010 and 2029?",
      "Who among their coauthors has the most distinct coauthors between 2010 and 2029?",
      "Who are all their coauthors with the most distinct coauthors between 2010 and 2029?",
      "Who among all of their coauthors has the most distinct coauthors between 2010 and 2029?",
      "Who are the coauthors of them with the most distinct coauthors between 2010 and 2029?"
    )
    val bad = qs.flatMap { q =>
      val model = new RecordingLocal
      val o = sample().ask(q, model)
      println(s"P9 REPAIR-17 R4-2 refusal ${show(q, o)}")
      Option.when(
        !rankingNamingNobody(o) || !o.abstained || globalRanking(o) ||
          !o.abstentionReason.exists(_.contains(PersonPhrase)) ||
          model.tasks.contains("SYNTHESIZE_ANSWER")
      )(show(q, o))
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- the rule itself, on a plan that names nobody ---------------------------------------------

  test(
    "rag-question-coverage/8: clause locality of an object pronoun after a co-participant preposition, and the own phrase limited to the pronoun directly after the copula or partitive"
  ) {
    val plan = sample().ask("Who has the most distinct coauthors between 2010 and 2029?").plan.get
    assertEquals(plan.researcherNames, Vector.empty[String])
    def refs(q: String) = QuestionCoverage.personReferences(q, plan)
    val cases: Vector[(String, Vector[String])] = Vector(
      // R4-1: object forms after a co-participant preposition, own clause
      "Which researcher has the most joint publications with her between 2010 and 2029?" -> Vector(
        "her"
      ),
      "Who has the most joint publications with them between 2010 and 2029?" -> Vector("them"),
      "Show the researcher with the most joint publications with her." -> Vector("her"),
      "Which researchers have the most joint publications with them?" -> Vector("them"),
      "Which researcher has the most joint publications with him?" -> Vector("him"),
      "Which researcher is most connected to her?" -> Vector("her"),
      "Which researcher has the shortest path from him?" -> Vector("him"),
      "Which researcher worked alongside her and has the most coauthors?" -> Vector("her"),
      "Which researcher has the most papers without them?" -> Vector("them"),
      "Which researcher has the most joint papers with her in 2010?" -> Vector("her"),
      // the anchor of a relation noun ("coauthors of them") is the other party too, so narrowing
      // the own phrase (R4-2) does not let "who" become its antecedent
      "Who are the coauthors of them with the most publications?" -> Vector("them"),
      "Which researchers are the most frequent coauthors of them?" -> Vector("them"),
      // possessive determiners after "with" still refer back
      "Who published the most papers with their coauthors?" -> Vector.empty,
      "Which researcher has the most joint publications with her coauthors?" -> Vector.empty,
      "Which researcher published the most with her most frequent coauthors?" -> Vector.empty,
      // an antecedent in an earlier clause
      "Which researcher has the most coauthors, and who published the most papers with her?" -> Vector.empty,
      "Who has the most coauthors; who published with them?" -> Vector.empty,
      // prepositions outside the set: unchanged (a group or a place can include the subject)
      "Which researchers have the most joint papers between them?" -> Vector.empty,
      "Which researchers have the most papers among them?" -> Vector.empty,
      // reflexives refer to their own clause's subject
      "Which researcher has the most papers with herself as the only author?" -> Vector.empty,
      // R4-2: own phrase only directly after the copula or partitive
      "Who are the top 10 by their publication count?" -> Vector.empty,
      "Who are the researchers ranked by their publication count?" -> Vector.empty,
      "Who are their coauthors with the most publications?" -> Vector("their"),
      "Who are all their coauthors with the most publications?" -> Vector("their"),
      "Who among their coauthors has the most publications?" -> Vector("their"),
      "Who among all of their coauthors has the most publications?" -> Vector("their"),
      "Who of them has the most publications?" -> Vector("them"),
      "Who is their most prolific coauthor?" -> Vector("their"),
      "Who are they?" -> Vector("they")
    )
    val bad = cases.flatMap { (q, want) =>
      val got = refs(q)
      Option.when(got != want)(s"'$q': want=$want got=$got")
    }
    assertEquals(bad, Vector.empty[String])
  }

  // ---- R4-4: the who/which wording is based on the question, the stale comment ------------------

  test(
    "R4-4 (INFO): a 'Who is ...' ranking abstention (the planner adds a semantic step, so the plan is not global) states the who/which wording, never that it is not a who/which question"
  ) {
    val q = "Who is her most prolific coauthor between 2010 and 2029?"
    val o = sample().ask(q)
    println(s"P9 REPAIR-17 R4-4 ${show(q, o)}")
    assert(o.abstained, show(q, o))
    val reason = o.abstentionReason.getOrElse("")
    assert(reason.contains(PersonPhrase), reason)
    assert(reason.contains(WhoWhichScope), reason)
    assert(!reason.contains("not a who/which question"), reason)
  }

  test(
    "R4-4: the person reason of a question that is not a who/which question is byte-identical to /7"
  ) {
    val q = "How many distinct coauthors does he have between 2010 and 2029?"
    val o = sample().ask(q)
    val want =
      "the question refers to one particular person ('he') whom the plan does not name, so no researcher was resolved; it is not a who/which question over all researchers, so it is not answered with a ranking of every researcher. Name the researcher, or give the researcher ID"
    assert(o.abstentionReason.exists(_.contains(want)), o.abstentionReason.toString)
    assertEquals(QuestionCoverage.personReason(Vector("he")), want)
    val s = sample().ask(
      "Show the researcher with the most joint publications with her between 2010 and 2029."
    )
    assert(s.abstentionReason.exists(_.contains(OtherScope)), s.abstentionReason.toString)
    assert(!s.abstentionReason.exists(_.contains(WhoWhichScope)), s.abstentionReason.toString)
  }

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root not found"))

  test(
    "R4-4 (INFO): the QuestionCoverage object comment names the current rule version, not a stale one"
  ) {
    val src = new String(
      Files.readAllBytes(
        repoRoot.resolve(
          "modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala"
        )
      ),
      StandardCharsets.UTF_8
    )
    assert(
      src.contains(s"/** The question-coverage check (`${QuestionCoverage.RuleVersion}`)"),
      src.linesIterator.slice(6, 8).mkString("\n")
    )
  }

  // ---- versions ---------------------------------------------------------------------------------

  test(
    "repair 17 versions (current since P11 repair 13: rag-question-coverage/9, rag-workflow/11); safe text and gap notes unchanged"
  ) {
    // repair 19 (deliberate update): /8 -> /9 and /9 -> /10, R5-1, R5-3 (Repair19Spec);
    // P11 repair 13 (deliberate update): workflow /10 -> /11, prompt v6 -> v7 (P11Repair13Spec)
    assertEquals(RagVersions.Coverage, "rag-question-coverage/9")
    assertEquals(RagVersions.Workflow, "rag-workflow/11")
    assertEquals(RagVersions.SafeText, "rag-safe-text/2")
    assertEquals(RagVersions.GapNotes, "rag-gap-notes/1")
    assertEquals(Prompts.Synthesis.id, "rag-synthesis-prompt-v8") // P14-WO-04 (v7 frozen)
  }
}
