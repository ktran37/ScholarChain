package org.scholarchain.rag.llm

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.runtime.*

/** The language-model port and the bounded structured-output policy. */
class LanguageModelSpec extends FunSuite {

  private val settings = RuntimeFixtures.settings()
  private val base =
    QueryPlanner.request("Who has the most distinct coauthors between 2010 and 2029?", settings)
  private val valid =
    """{"operations":["RESEARCHER_RANKING"],"researcherNames":[],"yearFrom":2010,"yearTo":2029,"topics":[],"institutions":[],"venues":[],"rankingMetric":"DISTINCT_COAUTHOR_COUNT","limit":null}"""

  private def run(
      model: LanguageModel,
      attempts: Int = 3,
      expected: String = LocalLanguageModel.ModelId
  ) =
    StructuredCall.run(
      "planner",
      model,
      expected,
      base,
      attempts,
      PlanDraft.decode(_, settings.limits),
      PlanDraft.ViolationVocabulary
    )

  test("the local model is deterministic and its plan validates") {
    val m = new LocalLanguageModel
    val a = m.complete(base).toOption.get
    val b = m.complete(base).toOption.get
    assertEquals(a, b)
    assertEquals(a.modelId, LocalLanguageModel.ModelId)
    assert(PlanDraft.decode(a.outputJson, settings.limits).isRight, a.outputJson)
    val (draft, rec) = run(m).toOption.get
    assertEquals(draft.operations, Vector("RESEARCHER_RANKING"))
    assertEquals(rec.attempts.map(_.outcome), Vector("VALID"))
    assertEquals(rec.attempts.head.tokenSource, TokenCountSource.ESTIMATE)
    assert(rec.inputTokens > 0 && rec.outputTokens > 0)
    assertEquals(rec.promptId, "rag-planner-prompt-v1")
  }

  test("malformed output is retried with violation codes only, then accepted") {
    val m = new ScriptedModel(
      Vector(
        _ => Right("not json"),
        _ => Right("""{"operations":["DROP_DATABASE"]}"""),
        _ => Right(valid)
      )
    )
    val (draft, rec) = run(m).toOption.get
    assertEquals(draft.rankingMetric, Some("DISTINCT_COAUTHOR_COUNT"))
    assertEquals(rec.attempts.map(_.outcome), Vector("MALFORMED", "MALFORMED", "VALID"))
    assertEquals(m.requests.map(_.attempt).toVector, Vector(1, 2, 3))
    assertEquals(m.requests.head.repairHint, None)
    assert(m.requests(1).repairHint.isDefined)
    // the hint names violations, never the rejected output text
    assert(!m.requests(1).repairHint.get.contains("not json"), m.requests(1).repairHint.toString)
  }

  test("the retry is bounded: three malformed outputs fail the call") {
    val m = new ScriptedModel(Vector(_ => Right("{}")))
    val f = run(m).left.toOption.get
    assertEquals(m.requests.size, 3)
    assert(f.reason.contains("after 3 attempts"))
    assertEquals(f.record.attempts.size, 3)
    assert(!f.record.succeeded)
    val one = new ScriptedModel(Vector(_ => Right("{}")))
    assert(run(one, attempts = 1).isLeft)
    assertEquals(one.requests.size, 1)
  }

  test("a field outside the format (query text, reasoning) makes the output invalid") {
    val withCypher = valid.dropRight(1) + ""","cypher":"MATCH (n) DETACH DELETE n"}"""
    val withReasoning = valid.dropRight(1) + ""","reasoning":"first I think..."}"""
    assert(PlanDraft.decode(withCypher, settings.limits).isLeft)
    assert(PlanDraft.decode(withReasoning, settings.limits).isLeft)
    assert(
      PlanDraft.decode(valid.replace("RESEARCHER_RANKING", "RUN_CYPHER"), settings.limits).isLeft
    )
    assert(
      PlanDraft
        .decode(valid.replace("\"DISTINCT_COAUTHOR_COUNT\"", "\"SECRET_SCORE\""), settings.limits)
        .isLeft
    )
    assert(
      PlanDraft
        .decode(
          valid.replace("\"researcherNames\":[]", "\"researcherNames\":[null]"),
          settings.limits
        )
        .isLeft
    )
  }

  test(
    "transient errors are retried; refused and unavailable are not; exceptions are unavailable"
  ) {
    val t =
      new ScriptedModel(Vector(_ => Left(ModelError.Transient("throttled")), _ => Right(valid)))
    assert(run(t).isRight)
    assertEquals(t.requests.size, 2)
    val r = new ScriptedModel(Vector(_ => Left(ModelError.Refused("policy")), _ => Right(valid)))
    assert(run(r).isLeft)
    assertEquals(r.requests.size, 1)
    val boom = new ScriptedModel(Vector(_ => throw new IllegalStateException("boom")))
    val f = run(boom).left.toOption.get
    // the fixed code, not the exception text (Phase 11 repair 01, P11-R1-01)
    assertEquals(f.code, ModelFailure.MODEL_UNAVAILABLE)
    assert(f.reason.startsWith("model failure MODEL_UNAVAILABLE"), f.reason)
    assert(!f.toString.contains("boom"), f.toString)
    assertEquals(boom.requests.size, 1)
  }

  test("a model that is not the configured one is refused without a call or after its answer") {
    val other = new ScriptedModel(Vector(_ => Right(valid)), modelId = "anthropic.other-model")
    assert(run(other).isLeft)
    assertEquals(other.requests.size, 0)
    val lying = new LanguageModel {
      val modelId = LocalLanguageModel.ModelId
      def complete(r: ModelRequest) = Right(ModelResponse("someone-else", valid, None))
    }
    assert(run(lying).left.exists(_.reason.contains("another model")))
  }

  test("output larger than the token budget is malformed; reported token counts are kept") {
    val huge = new ScriptedModel(Vector(_ => Right(valid + " " * 10000)))
    assert(run(huge).isLeft)
    val counted = new LanguageModel {
      val modelId = LocalLanguageModel.ModelId
      def complete(r: ModelRequest) =
        Right(ModelResponse(modelId, valid, Some(TokenUsage(111, 22, TokenCountSource.MODEL))))
    }
    val (_, rec) = run(counted).toOption.get
    assertEquals(
      (rec.inputTokens, rec.outputTokens, rec.attempts.head.tokenSource),
      (111, 22, TokenCountSource.MODEL)
    )
    assert(ScholarPickler.write(rec).nonEmpty)
  }
}
