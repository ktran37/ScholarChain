package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.*

/** Phase 9 repair 12 (test-engineer): code review round 2 finding N1 (MEDIUM), a surname that is
  * also a question-vocabulary word ("he", "field", "bridge") inside a name the planner did not
  * read. Before rag repair 11 the review scenario became a window-wide ranking (rag's before log,
  * `modules/rag/target/p9-repair-11/rag-repair11spec-before.log`: "globalRanking=true").
  *
  * What is true comes only from what this spec plants: a researcher node with a stable ID derived
  * here (`P9Repair08Spec.plant`'s shape, seeded `p9-repair-12`), with no resolution or metric
  * record. The spec asserts the invariant of the gate item "ambiguous names do not silently
  * resolve": a name the user wrote either reaches the planted researcher (resolved, or listed as a
  * candidate of an abstention) or the question abstains; it never becomes the ranking over all
  * researchers of the window.
  */
class P9Repair12Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private def idOf(name: String): String =
    "scid-v1:" + P9Oracle.sha256(s"p9-repair-12:$name".getBytes("UTF-8")).take(32)

  /** A researcher node with no stored resolution or metric record (planted, not in the sample). */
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

  /** Any ranking over the whole window (no filter) in the bundle, cited or not. */
  private def windowWideRanking(o: RagOutcome): Boolean =
    P9Kit.facts(o).exists {
      case (_, r: RankingFact) => r.filters.isEmpty
      case _                   => false
    }

  /** The researcher IDs the outcome reached: resolved, or listed as a candidate. */
  private def reached(o: RagOutcome): Set[String] =
    o.resolutions.flatMap(r => r.resolved.toVector ++ r.candidates).map(_.researcherId).toSet

  final case class Run(
      name: String,
      question: String,
      id: String,
      o: RagOutcome,
      synthesisCalls: Int,
      templatesOk: Boolean
  ) {
    def problems: Vector[String] = Vector(
      Option.when(windowWideRanking(o))("a window-wide ranking is in the bundle"),
      // a ranking claim's text starts "Ranked by" (an abstention reason may say "over all
      // researchers", so that phrase is not a ranking test)
      Option.when(o.response.answer.summary.contains("Ranked by"))(
        "the summary states a ranking"
      ),
      Option.when(!reached(o).contains(id))(s"the planted researcher $id is not reached"),
      Option.when(!templatesOk)("a query outside the template allowlist ran")
    ).flatten
    def row: ujson.Obj = ujson.Obj(
      "spec" -> "P9Repair12Spec",
      "name" -> name,
      "question" -> question,
      "plantedId" -> id,
      "abstained" -> o.abstained,
      "reached" -> reached(o).toVector.sorted,
      "windowWideRanking" -> windowWideRanking(o),
      "synthesisCalls" -> synthesisCalls,
      "reason" -> o.abstentionReason.getOrElse(""),
      "problems" -> problems
    )
  }

  private def run(name: String, question: String): Run = {
    val s = P9Kit.sample(withSemantic = false)
    val id = plant(name)(s)
    val model = ScriptedModel.synthesis(ScriptedModel.Local)
    val o = P9Kit.ask(s, question, model)
    Run(
      name,
      question,
      id,
      o,
      model.requests.count(_.task == ModelTask.SYNTHESIZE_ANSWER),
      s.graph.queries.forall(q => GraphTemplates.byText(q.text).isDefined)
    )
  }

  private def rows(file: String, rs: Vector[Run]): Unit = {
    P9Kit.write(
      file,
      rs.map { r =>
        val j = r.row
        j("run") = P9Kit.RunTag
        j("rules") = P9Kit.Rules
        ujson.write(j)
      }
    )
    ()
  }

  test(
    "R12-1 (review round 2 N1): with Kaiming He planted, 'Which coauthors of kaiming he have the most publications between 2010 and 2029?' abstains with Kaiming He as a candidate, before synthesis, and is never the window-wide ranking"
  ) {
    val q = "Which coauthors of kaiming he have the most publications between 2010 and 2029?"
    val r = run("Kaiming He", q)
    rows("r12-1-kaiming-he.jsonl", Vector(r))
    println(
      P9Kit.provenance(
        "P9Repair12Spec.R12-1",
        s"abstained=${r.o.abstained} reached=${reached(r.o).size} plantedReached=${reached(r.o)
            .contains(r.id)} windowWideRanking=${windowWideRanking(r.o)} synthesisCalls=${r.synthesisCalls}"
      )
    )
    assertEquals(r.problems, Vector.empty[String], r.row.toString)
    assert(r.o.abstained, s"answered: ${r.o.response.answer.summary.take(300)}")
    // the planted researcher is a candidate of the abstention, not silently resolved
    assert(
      r.o.resolutions.exists(_.candidates.exists(_.researcherId == r.id)),
      r.o.resolutions.toString
    )
    assert(r.o.response.answer.summary.contains(r.id), r.o.response.answer.summary)
    assertEquals(r.synthesisCalls, 0)
    assertEquals(P9Kit.stated(r.o).filter(_.text.contains("Ranked by")), Vector.empty[AnswerClaim])
  }

  test(
    "R12-2 (N1, capitalised): a capitalised vocabulary surname ('Field', 'Bridge') alone or in a full name, in wordings other than rag's own tests, reaches the planted researcher and is never the window-wide ranking"
  ) {
    val cases = Vector(
      "Ada Field" -> "Which coauthors of Ada Field have the most publications between 2010 and 2029?",
      "Ada Field" -> "Among the coauthors of Field, who has the most publications between 2010 and 2029?",
      "Joan Bridge" -> "Which researchers have the most joint publications with Bridge between 2010 and 2029?",
      "Joan Bridge" -> "Who are the most connected coauthors of Joan Bridge between 2010 and 2029?"
    )
    val rs = cases.map((n, q) => run(n, q))
    rows("r12-2-field-bridge.jsonl", rs)
    rs.foreach(r =>
      println(
        s"P9 REPAIR-12 R12-2 '${r.question}': abstained=${r.o.abstained} plantedReached=${reached(r.o)
            .contains(r.id)} windowWideRanking=${windowWideRanking(r.o)} synthesisCalls=${r.synthesisCalls} reason=${r.o.abstentionReason
            .getOrElse("-")
            .take(160)}"
      )
    )
    println(
      P9Kit.provenance(
        "P9Repair12Spec.R12-2",
        s"cases=${rs.size} withProblems=${rs.count(_.problems.nonEmpty)} abstained=${rs.count(_.o.abstained)}"
      )
    )
    val bad =
      rs.filter(_.problems.nonEmpty).map(r => s"'${r.question}': ${r.problems.mkString("; ")}")
    assertEquals(bad, Vector.empty[String])
  }
}
