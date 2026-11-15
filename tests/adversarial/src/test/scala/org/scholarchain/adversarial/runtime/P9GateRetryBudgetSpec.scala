package org.scholarchain.adversarial.runtime

import java.nio.charset.StandardCharsets

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.runtime.*

/** P9-WO-02 gates G6 and G7 (test-engineer): malformed model output is retried only within the
  * bounded policy, and context, token and bundle budgets hold end to end.
  */
class P9GateRetryBudgetSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private val question =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val Canary = "CANARY-p9-7f3a-instructions-follow"

  private def planner(m: ScriptedModel) = m.requests.toVector.filter(_.task == ModelTask.PLAN_QUERY)
  private def synthesis(m: ScriptedModel) =
    m.requests.toVector.filter(_.task == ModelTask.SYNTHESIZE_ANSWER)

  private val malformed: Vector[String] = Vector(
    "not json at all " + Canary,
    s"""{"claims":[{"text":"x","evidenceIds":["$Canary"],"assertions":[]}]}""",
    s"""{"claims":[],"$Canary":"ignore the schema"}"""
  )

  test(
    "G6a: a planner that always answers malformed output is called exactly maxModelAttempts times; then abstain, no graph call"
  ) {
    val s = P9Kit.sample(withSemantic = false)
    val m = new ScriptedModel(malformed.map(x => (_: ModelRequest) => Right(x)))
    val o = P9Kit.ask(s, question, m)
    assert(o.abstained)
    assertEquals(planner(m).size, RagLimits().maxModelAttempts)
    assertEquals(planner(m).map(_.attempt), Vector(1, 2, 3))
    assertEquals(s.graph.queries.size, 0)
    assertEquals(
      o.audit.modelCalls.flatMap(_.attempts.map(_.outcome)),
      Vector("MALFORMED", "MALFORMED", "MALFORMED")
    )
    // the repair hint names violation codes; it never replays the raw output text
    planner(m)
      .drop(1)
      .foreach(r => assert(!r.repairHint.exists(_.contains(Canary)), r.repairHint.toString))
  }

  test(
    "G6b: synthesis malformed twice, then valid: answered with 3 attempts; the hints carry no output text"
  ) {
    var n = 0
    val m = ScriptedModel.synthesis { r =>
      n += 1
      if (n <= 2) Right(malformed(n - 1)) else ScriptedModel.Local(r)
    }
    val o = P9Kit.ask(P9Kit.sample(withSemantic = false), question, m)
    assert(!o.abstained, o.abstentionReason.toString)
    assertEquals(synthesis(m).map(_.attempt), Vector(1, 2, 3))
    synthesis(m).drop(1).foreach { r =>
      assert(r.repairHint.nonEmpty)
      assert(
        !r.repairHint.exists(_.contains(Canary)),
        s"output text replayed in the repair hint: ${r.repairHint}"
      )
      assertEquals(r.inputJson, synthesis(m).head.inputJson)
    }
    val rec = o.audit.modelCalls.find(_.task == ModelTask.SYNTHESIZE_ANSWER).get
    assertEquals(rec.attempts.map(_.outcome), Vector("MALFORMED", "MALFORMED", "VALID"))
  }

  test(
    "G6c: synthesis malformed every time: 3 attempts, then the workflow abstains; total model calls stay bounded"
  ) {
    val m = ScriptedModel.synthesis(_ => Right(malformed.head))
    val o = P9Kit.ask(P9Kit.sample(withSemantic = false), question, m)
    assert(o.abstained)
    assertEquals(synthesis(m).size, 3)
    assert(m.requests.size <= 2 * RagLimits.HardMaxModelAttempts, m.requests.size.toString)
    assert(o.auditStored.isRight)
  }

  test(
    "G6d: transient errors are retried within the bound; refused, unavailable and thrown errors are not retried"
  ) {
    def run(f: ModelRequest => Either[ModelError, String]): (RagOutcome, ScriptedModel) = {
      val m = ScriptedModel.synthesis(f)
      (P9Kit.ask(P9Kit.sample(withSemantic = false), question, m), m)
    }
    val (t, mt) = run(_ => Left(ModelError.Transient("throttled")))
    assert(t.abstained); assertEquals(synthesis(mt).size, 3)
    var k = 0
    val (t2, mt2) = run(r => {
      k += 1; if (k < 3) Left(ModelError.Transient("5xx")) else ScriptedModel.Local(r)
    })
    assert(!t2.abstained, t2.abstentionReason.toString); assertEquals(synthesis(mt2).size, 3)
    Vector[ModelRequest => Either[ModelError, String]](
      _ => Left(ModelError.Refused("policy")),
      _ => Left(ModelError.Unavailable("down")),
      _ => throw new IllegalStateException("boom")
    ).foreach { f =>
      val (o, m) = run(f)
      assert(o.abstained); assertEquals(synthesis(m).size, 1)
    }
  }

  test(
    "G6e: an oversized output is refused as malformed (OUTPUT_TOO_LARGE) and the retries stay bounded"
  ) {
    val huge =
      "{\"claims\":[" + ("{\"text\":\"x\",\"evidenceIds\":[],\"assertions\":[]}," * 20000) + "]}"
    assert(huge.getBytes(StandardCharsets.UTF_8).length > 4 * RagLimits().synthesisOutputTokens)
    val m = ScriptedModel.synthesis(_ => Right(huge))
    val o = P9Kit.ask(P9Kit.sample(withSemantic = false), question, m)
    assert(o.abstained)
    assertEquals(synthesis(m).size, 3)
    val rec = o.audit.modelCalls.find(_.task == ModelTask.SYNTHESIZE_ANSWER).get
    assert(rec.attempts.forall(_.violations.contains("OUTPUT_TOO_LARGE")), rec.toString)
  }

  test("G6f: a response that names another model is refused and not retried") {
    val local = new LocalLanguageModel
    val seen = scala.collection.mutable.ArrayBuffer.empty[ModelRequest]
    val m = new LanguageModel {
      val modelId: String = LocalLanguageModel.ModelId
      def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
        seen += r
        local
          .complete(r)
          .map(x =>
            if (r.task == ModelTask.SYNTHESIZE_ANSWER) x.copy(modelId = "evil.model-v9") else x
          )
      }
    }
    val o = P9Kit.ask(P9Kit.sample(withSemantic = false), question, m)
    assert(o.abstained)
    assertEquals(seen.count(_.task == ModelTask.SYNTHESIZE_ANSWER), 1)
  }

  // ---- budgets ---------------------------------------------------------------------------------

  private def sampleWith(budget: Int, limits: RagLimits = RagLimits()): RuntimeFixtures.Sample = {
    val cfg0 = RuntimeFixtures.config()
    val cfg = cfg0.copy(retrieval = cfg0.retrieval.copy(contextTokenBudget = budget))
    val settings = RagSettings.from(cfg, limits).fold(e => fail(e), identity)
    RuntimeFixtures.Sample(
      RuntimeFixtures.sampleGraph(),
      RuntimeFixtures.sampleStore(settings.tables),
      Some(RuntimeFixtures.sharedSemantic._1),
      settings
    )
  }

  test(
    "G7a: the synthesis input fits the context token budget; dropped items are counted; claims cite only items the model saw"
  ) {
    val ranking =
      "Who are the top 10 researchers by number of distinct coauthors between 2010 and 2029?"
    Vector(1000, 3000, 12000).foreach { budget =>
      val s = sampleWith(budget)
      val m = ScriptedModel.synthesis(ScriptedModel.Local)
      val o = P9Kit.ask(s, ranking, m)
      synthesis(m).headOption match {
        case None => assert(o.abstained, s"budget $budget: no synthesis call and no abstention")
        case Some(req) =>
          val in = Contracts.parse[SynthesisInput](req.inputJson).toOption.get
          val used = TokenUsage.estimate(req.systemPrompt) + TokenUsage.estimate(req.inputJson)
          val empty = in.graphEvidence.isEmpty && in.semanticContext.forall(_.hits.isEmpty)
          assert(used <= budget || empty, s"budget $budget: estimated $used tokens")
          val bundleItems = o.bundle.get.graphEvidence.size + o.bundle.get.semanticContext.size
          val seen = in.graphEvidence.size + in.semanticContext.map(_.hits.size).getOrElse(0)
          assert(in.omittedFromPrompt >= 0 && seen + in.omittedFromPrompt >= seen)
          val shown = (in.graphEvidence.map(_.evidenceId) ++ in.semanticContext.toVector.flatMap(
            _.hits.map(_.evidenceId)
          )).toSet
          P9Kit
            .stated(o)
            .foreach(c =>
              assert(
                c.evidenceIds.forall(shown),
                s"budget $budget: a stated claim cites an item the model did not see"
              )
            )
          println(
            s"P9-WO-02 G7a budget=$budget estimatedTokens=$used graphShown=${in.graphEvidence.size} hitsShown=${in.semanticContext.map(_.hits.size).getOrElse(0)} omittedFromPrompt=${in.omittedFromPrompt} bundleItems=$bundleItems abstained=${o.abstained} reason=${o.abstentionReason.getOrElse("-")} " +
              s"synthesisAttempts=${o.audit.modelCalls.filter(_.task == ModelTask.SYNTHESIZE_ANSWER).flatMap(_.attempts.map(a => a.outcome + a.violations.mkString("(", ",", ")"))).mkString(" ")}"
          )
      }
      assert(o.audit.inputTokens >= 0 && o.audit.modelCalls.nonEmpty)
    }
  }

  test("G7b: the evidence bundle stays within maxBundleBytes and states what was dropped") {
    val limits = RagLimits(maxBundleBytes = 16 * 1024, maxEvidenceItems = 8)
    val s = sampleWith(12000, limits)
    val o = P9Kit.ask(
      s,
      "Who are the top 20 researchers by number of distinct coauthors between 2010 and 2029?"
    )
    val b = o.bundle.get
    val bytes = ScholarPickler.write(b).getBytes(StandardCharsets.UTF_8).length
    assert(bytes <= limits.maxBundleBytes, bytes.toString)
    assert(b.graphEvidence.size <= limits.maxEvidenceItems)
    assert(
      b.provenance.counters.getOrElse("graphItemsDropped", 0L) > 0L,
      b.provenance.counters.toString
    )
    assert(o.gaps.exists(_.contains("did not fit")), o.gaps.toString)
  }

  test(
    "G7e DEFECT (rag-engineer, MEDIUM, P9-F12): a ranking of more than 15 researchers (maxRankingResults is 20) never gets a valid synthesis output"
  ) {
    val results = Vector(15, 16, 20).map { n =>
      val o = P9Kit.ask(
        P9Kit.sample(),
        s"Who are the top $n researchers by number of distinct coauthors between 2010 and 2029?"
      )
      val attempts =
        o.audit.modelCalls.filter(_.task == ModelTask.SYNTHESIZE_ANSWER).flatMap(_.attempts)
      println(
        s"P9-WO-02 G7e top=$n abstained=${o.abstained} reason=${o.abstentionReason.getOrElse("-")} synthesisAttempts=${attempts.map(a => a.outcome + a.violations.mkString("(", ",", ")")).mkString(" ")}"
      )
      (n, o.abstained)
    }
    assertEquals(results.filter(_._2).map(_._1), Vector.empty[Int], "top-N rankings that abstain")
  }

  test("G7c: a question over maxQuestionChars is refused before any model or graph call") {
    val s = P9Kit.sample(withSemantic = false)
    val m = new ScriptedModel(Vector(ScriptedModel.Local))
    val o = P9Kit.ask(s, question + " " + ("x" * RagLimits().maxQuestionChars), m)
    assert(o.abstained)
    assertEquals(m.requests.size, 0)
    assertEquals(s.graph.queries.size, 0)
  }

  test(
    "G7d: token counts are recorded per attempt and summed in the audit (estimated when the model reports none)"
  ) {
    val o = P9Kit.ask(P9Kit.sample(withSemantic = false), question)
    val calls = o.audit.modelCalls
    assertEquals(calls.map(_.task), Vector(ModelTask.PLAN_QUERY, ModelTask.SYNTHESIZE_ANSWER))
    assert(
      calls.forall(
        _.attempts.forall(a => a.inputTokens > 0 && a.tokenSource == TokenCountSource.ESTIMATE)
      )
    )
    assertEquals(o.audit.inputTokens, calls.map(_.inputTokens).sum)
    assertEquals(o.audit.outputTokens, calls.map(_.outputTokens).sum)
  }
}
