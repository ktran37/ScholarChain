package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.storage.api.*

/** Phase 9 repair 13 (rag-engineer): code review round 3 findings R3-1 (narrowed by the human
  * decision of 2026-11-15, "Narrowed fix"), R3-5 and the D8 remainder.
  *
  * Written before the fix against the public API, so each defect test failed before the repair
  * (logged in `modules/rag/target/p9-repair-13/rag-repair13spec-before.log`) and passes after it.
  * What is true (which researchers carry a surname) is read from the vendored Phase 7 sample files
  * (`RuntimeFixtures.researcherNames`) or from the researchers planted here, never from rag's
  * output. Controls (questions that must still be answered) passed before and must pass after.
  */
class Repair13Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def sample() = RuntimeFixtures.sample(withSemantic = false)

  private def idOf(name: String): String = "scid-v1:" + Fixtures.hex(s"repair13:$name")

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

  private def show(q: String, o: RagOutcome): String =
    s"'$q': abstained=${o.abstained} globalRanking=${globalRanking(o)} unreadNote=${o.gaps
        .contains(QuestionCoverage.UnreadNote)} plan=${o.plan.map(_.operations.mkString("+")).getOrElse("-")} reason=${o.abstentionReason
        .getOrElse("-")
        .take(240)}"

  /** The phrase every person-reference abstention states (rag-question-coverage/6). */
  private val PersonPhrase = "refers to one particular person"

  // ---- R3-1: outside a global who/which question, a reference to one person abstains ----------

  /** Questions that are not global who/which questions, that the local planner plans as a ranking
    * with no researcher name, and that point at one particular person: a pronoun subject or object,
    * a possessive, or a named slot whose filler is a word of the question vocabulary.
    */
  private val pointsAtOne: Vector[(String, String)] = Vector(
    "pronoun subject 'he'" -> "How many distinct coauthors does he have between 2010 and 2029?",
    "pronoun subject 'she'" -> "How many papers did she publish between 1996 and 2009?",
    "pronoun object 'him'" -> "How many distinct coauthors have worked with him between 2010 and 2029?",
    "possessive 'her'" -> "List her coauthors with the most publications between 2010 and 2029.",
    "possessive 'his'" -> "Rank his coauthors by distinct coauthors between 2010 and 2029.",
    "possessive 'their' (one person)" -> "List their coauthors with the most publications between 2010 and 2029.",
    "pronoun subject 'they' (no antecedent)" -> "How many distinct coauthors do they have between 2010 and 2029?",
    "possessive 'X's' (capitalised vocabulary word)" -> "Rank May's coauthors by distinct coauthors between 2010 and 2029.",
    "possessive 'X's' (lower case)" -> "Show field's coauthors with the most publications between 2010 and 2029.",
    "subject slot 'does May have'" -> "How many distinct coauthors does May have between 2010 and 2029?",
    "subject slot 'does field have'" -> "How many distinct coauthors does field have between 2010 and 2029?",
    "slot 'coauthors of X'" -> "List the coauthors of field with the most publications between 2010 and 2029.",
    "slot 'worked with X'" -> "How many distinct coauthors worked with bridge between 2010 and 2029?"
  )

  test(
    "R3-1 (LOW, human decision 'Narrowed fix'): outside a global who/which question, a ranking plan that resolves no researcher abstains when the question points at one particular person (pronoun subject or object, possessive, or a named slot whose filler matches no researcher); it is never the window-wide ranking"
  ) {
    Vector("may", "field", "bridge").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String], s"no sample researcher $w")
    )
    val bad = pointsAtOne.flatMap { (kind, q) =>
      val o = sample().ask(q)
      println(s"P9 REPAIR-13 R3-1 $kind ${show(q, o)}")
      Option.when(
        !o.abstained || globalRanking(o) || !o.abstentionReason.exists(_.contains(PersonPhrase))
      )(s"$kind: ${show(q, o)}")
    }
    assertEquals(bad, Vector.empty[String])
  }

  test(
    "R3-1: the person-reference abstention states no ranking value, makes no synthesis call and names the reference it found"
  ) {
    val q = "How many distinct coauthors does he have between 2010 and 2029?"
    val tasks = scala.collection.mutable.ArrayBuffer.empty[String]
    val model = new org.scholarchain.rag.llm.LanguageModel {
      private val local = new org.scholarchain.rag.llm.LocalLanguageModel
      def modelId: String = local.modelId
      def complete(r: org.scholarchain.rag.llm.ModelRequest) = {
        tasks += r.task.toString; local.complete(r)
      }
    }
    val o = sample().ask(q, model)
    assert(o.abstained, show(q, o))
    assert(!tasks.contains("SYNTHESIZE_ANSWER"), tasks.toString)
    assertEquals(o.response.claims, Vector.empty[AnswerClaim])
    assert(o.response.answer.summary.startsWith("ABSTAINED:"), o.response.answer.summary)
    assert(o.response.answer.summary.contains("'he'"), o.response.answer.summary)
    assert(!o.gaps.contains(QuestionCoverage.UnreadNote), o.gaps.toString)
  }

  /** Imperative or general rankings that point at nobody; they must still be answered. */
  private val pointsAtNobody: Vector[String] = Vector(
    "List the top 10 researchers by distinct coauthors between 2010 and 2029",
    "Show the most prolific authors",
    "Rank researchers by their number of distinct coauthors between 2010 and 2029.",
    "Rank each researcher by their distinct coauthors between 2010 and 2029.",
    "Show the most prolific authors and their coauthors between 1996 and 2009.",
    "List the coauthors of the most prolific researchers between 1996 and 2009.",
    "How many distinct coauthors do researchers have between 2010 and 2029?",
    "What does betweenness measure? Rank researchers by distinct coauthors between 2010 and 2029."
  )

  test(
    "R3-1 controls: an imperative or general ranking that points at nobody is still answered as the window-wide ranking (also with a pronoun whose antecedent is the ranked researchers)"
  ) {
    val bad = pointsAtNobody.flatMap { q =>
      val o = sample().ask(q)
      println(s"P9 REPAIR-13 R3-1 control ${show(q, o)}")
      Option.when(!globalRanking(o))(show(q, o))
    }
    assertEquals(bad, Vector.empty[String])
    // the planner reads no ranking phrase in "by publications", so this one abstains for that, never
    // for a person reference (the work order's second example)
    val q = "Rank researchers by publications in 1996-2009"
    val o = sample().ask(q)
    println(s"P9 REPAIR-13 R3-1 control ${show(q, o)}")
    assert(!o.abstentionReason.exists(_.contains(PersonPhrase)), show(q, o))
  }

  test(
    "R3-1 controls: a global who/which question with a pronoun keeps the human's earlier decisions (answered), and a question about a named, resolved researcher is answered"
  ) {
    val w = sample().ask(
      "Who has the most distinct coauthors between 2010 and 2029, and how many do they have?"
    )
    assert(globalRanking(w), w.abstentionReason.toString)
    val b = sample().ask(
      "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009, and how many papers did he publish?"
    )
    assert(!b.abstained, b.abstentionReason.toString)
  }

  // ---- R3-1 related: a lower-case 'family, given' inside a who/which question ------------------

  test(
    "R3-1 related: inside a who/which question a lower-case 'he, kaiming' is checked as a name (its surname 'he' is looked up), so the question abstains with the He researchers and never states that the words match no researcher name"
  ) {
    val he = bySurname("he")
    assert(he.nonEmpty, "the sample has He researchers")
    val q = "Which coauthors of he, kaiming have the most publications between 2010 and 2029?"
    val planted = plant("Kaiming He")(sample()).ask(q)
    println(s"P9 REPAIR-13 he-kaiming planted ${show(q, planted)}")
    assert(planted.abstained && !globalRanking(planted), show(q, planted))
    assert(!planted.gaps.contains(QuestionCoverage.UnreadNote), planted.gaps.toString)
    assert(reached(planted).contains(idOf("Kaiming He")), show(q, planted))
    val o = sample().ask(q)
    println(s"P9 REPAIR-13 he-kaiming sample ${show(q, o)}")
    assert(o.abstained && !globalRanking(o), show(q, o))
    assert(!o.gaps.contains(QuestionCoverage.UnreadNote), o.gaps.toString)
    assert(he.exists(reached(o)), show(q, o))
  }

  test(
    "R3-1 related controls: a lower-case 'family, given' that matches no researcher keeps the unread-words note (now checked as a unit); a mixed-case 'coauthors, Smith' is unchanged"
  ) {
    Vector("mean", "kaiming", "smith").foreach(w =>
      assertEquals(bySurname(w), Vector.empty[String])
    )
    // repair 15 (rag-question-coverage/7, human decision "Extend the rule"): the unread words stand
    // outside a person slot here; "Which coauthors of mean, kaiming ..." (a slot whose filler
    // resolved to nobody) now abstains, Repair15Spec
    val q = "Who has the most publications between 2010 and 2029 among mean, kaiming?"
    val o = sample().ask(q)
    assert(globalRanking(o), show(q, o))
    assert(o.gaps.contains(QuestionCoverage.UnreadNote), o.gaps.toString)
    val m = sample().ask("Who has the most distinct coauthors, Smith?")
    assert(globalRanking(m), m.abstentionReason.toString)
    assert(m.gaps.contains(QuestionCoverage.commonWordNote("Smith")), m.gaps.toString)
  }

  // ---- R3-5: the omitted-notes sentence -------------------------------------------------------

  test("R3-5 (INFO): the omitted-notes sentence is singular for one note and plural otherwise") {
    assertEquals(AnswerAssembler.omittedGapsNote(1), "1 more note is not shown.")
    assertEquals(AnswerAssembler.omittedGapsNote(2), "2 more notes are not shown.")
    assertEquals(AnswerAssembler.omittedGapsNote(17), "17 more notes are not shown.")
  }

  // ---- D8 remainder: comments that name the synthesis input format ------------------------------

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root not found"))

  private def source(rel: String): String =
    new String(
      Files.readAllBytes(
        repoRoot.resolve("modules/rag/src/main/scala/org/scholarchain/rag").resolve(rel)
      ),
      StandardCharsets.UTF_8
    )

  test(
    "D8 remainder (INFO): the language-model port, the local model and the synthesis input name the current synthesis input format, not the frozen rag-synthesis-input-v2"
  ) {
    // P11 repair 13 (deliberate update): v3 -> v4 (facts rag-evidence-fact-v4)
    assertEquals(RagVersions.SynthesisInputSchema, "rag-synthesis-input-v4")
    assert(RagVersions.frozenSchemas.contains("rag-synthesis-input-v2"))
    assert(RagVersions.frozenSchemas.contains("rag-synthesis-input-v3"))
    val bad = Vector(
      "llm/LanguageModel.scala",
      "llm/LocalLanguageModel.scala",
      "runtime/AnswerSynthesis.scala"
    )
      .filter(f =>
        source(f).contains("rag-synthesis-input-v2") || !source(f).contains(
          RagVersions.SynthesisInputSchema
        )
      )
    assertEquals(bad, Vector.empty[String])
  }

  // ---- versions ---------------------------------------------------------------------------------

  test(
    "repair 13 versions (current since P11 repair 13: rag-question-coverage/9, rag-workflow/11); safe text and gap notes unchanged"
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
