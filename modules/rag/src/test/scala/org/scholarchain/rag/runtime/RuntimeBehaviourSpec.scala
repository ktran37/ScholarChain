package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.TokenUsage

/** Settings validation, filters, context budget and the insufficient-evidence abstention. */
class RuntimeBehaviourSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private def facts(o: RagOutcome) =
    o.bundle.toVector.flatMap(_.graphEvidence).flatMap(EvidenceFact.decode)

  test("settings: the configured fusion policy, the dynamoDb section and the bounds are checked") {
    val c = RuntimeFixtures.config()
    assert(RagSettings.from(c).isRight)
    assert(RagSettings.from(c.copy(dynamoDb = None)).left.exists(_.contains("dynamoDb")))
    assert(
      RagSettings
        .from(c.copy(retrieval = c.retrieval.copy(fusionPolicyVersion = "fusion-v9")))
        .left
        .exists(_.contains("fusion"))
    )
    assert(
      RagSettings
        .from(c, RagLimits(maxModelAttempts = 4))
        .left
        .exists(_.contains("maxModelAttempts"))
    )
    assert(RagSettings.from(c, RagLimits(maxPathDepth = 7)).left.exists(_.contains("maxPathDepth")))
    assertEquals(
      RagSettings.from(c).toOption.get.windows.map(_.label),
      Vector("1960-1995", "1996-2009", "2010-2029")
    )
  }

  test("a model that is not the configured synthesis model is never called") {
    val s = RuntimeFixtures.sample(withSemantic = false)
    val other = s.copy(settings = s.settings.copy(synthesisModel = "some.other-model"))
    val o = other.ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(
      o.abstained && o.abstentionReason.exists(_.contains("not the configured")),
      o.abstentionReason.toString
    )
  }

  test(
    "topic filter: the ranking pool is the researchers with a publication on the topic in the window"
  ) {
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .ask(
        "Who has the most distinct coauthors in the topic \"vlsi and fpga design techniques\" between 2010 and 2029?"
      )
    assert(!o.abstained, o.abstentionReason.toString)
    val r = facts(o).collect { case r: RankingFact => r }.head
    assertEquals(r.filters, Vector("topic contains 'vlsi and fpga design techniques'"))
    assertEquals(r.candidateCount, 41)
    assertEquals(r.entries.map(_.value), r.entries.map(_.value).sorted.reverse)
    assert(o.plan.get.operations.contains(QueryOperation.TOPIC_FILTER))
  }

  test(
    "a venue filter is not supported by the ranking templates: no ranking, the answer abstains"
  ) {
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .workflow()
      .answer(
        RagRequest(
          "s",
          "Who has the most distinct coauthors between 2010 and 2029?",
          constraints = Some(QueryConstraints(Some(2010), Some(2029), venues = Vector("DAC")))
        )
      )
    assert(o.abstained)
    assert(o.gaps.exists(_.contains("venue filter")), o.gaps.toString)
  }

  test("insufficient evidence: no stored metric in the window abstains instead of guessing") {
    val o = RuntimeFixtures
      .sample(withSemantic = false)
      .ask("How many distinct coauthors does Randal E. Bryant have between 1960 and 1995?")
    assert(o.abstained, o.response.answer.summary)
    assert(o.abstentionReason.exists(_.contains("insufficient evidence")))
    assert(o.gaps.exists(_.contains("No stored collaboration metrics")))
    assertEquals(o.response.answer.researchers, Vector.empty)
  }

  test("context budget: semantic hits are dropped first, then graph facts; every drop is counted") {
    val s = RuntimeFixtures.sample()
    val o = s.ask("What does Randal E. Bryant work on between 1996 and 2009?")
    val plan = o.plan.get
    val bundle = o.bundle.get
    val full = AnswerSynthesis.input(
      plan,
      Vector(RuntimeFixtures.W2),
      bundle,
      o.semanticContext,
      o.gaps,
      s.settings
    )
    assertEquals(full.omittedFromPrompt, 0)
    val size =
      TokenUsage.estimate(org.scholarchain.core.ScholarPickler.write(full)) + TokenUsage.estimate(
        Prompts.Synthesis.text
      )
    val tight = s.settings.copy(contextTokenBudget = size - 50)
    val cut = AnswerSynthesis.input(
      plan,
      Vector(RuntimeFixtures.W2),
      bundle,
      o.semanticContext,
      o.gaps,
      tight
    )
    assert(cut.omittedFromPrompt >= 1)
    assertEquals(
      cut.graphEvidence,
      full.graphEvidence,
      "graph facts are kept while semantic hits can be dropped"
    )
    assert(cut.semanticContext.get.hits.size < full.semanticContext.get.hits.size)
    val tiny = AnswerSynthesis.input(
      plan,
      Vector(RuntimeFixtures.W2),
      bundle,
      o.semanticContext,
      o.gaps,
      s.settings.copy(contextTokenBudget = 1000)
    )
    assert(
      tiny.graphEvidence.size < full.graphEvidence.size && tiny.semanticContext.get.hits.isEmpty
    )
    assertEquals(
      tiny.omittedFromPrompt,
      full.semanticContext.get.hits.size + full.graphEvidence.size - tiny.graphEvidence.size
    )
  }

  test("the evidence bundle respects its item bound and states what was left out") {
    val s = RuntimeFixtures.sample(limits = RagLimits(maxEvidenceItems = 8), withSemantic = false)
    val o = s.ask("Who has the most distinct coauthors between 2010 and 2029?")
    assert(o.bundle.get.graphEvidence.size <= 8)
    assert(o.gaps.exists(_.contains("did not fit the evidence bound")), o.gaps.toString)
    assert(Contracts.write(o.bundle.get).isRight)
  }
}
