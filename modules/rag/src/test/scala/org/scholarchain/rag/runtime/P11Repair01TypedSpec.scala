package org.scholarchain.rag.runtime

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import munit.FunSuite

import org.scholarchain.rag.embedding.{Chunker, ChunkingPolicy, TextLicense, TextPermission}
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.*

/** Phase 11 repair 01 (P11-REPAIR-01), the typed signals: `ModelFailure` from `StructuredCall` and
  * on `RagOutcome.modelFailure` (P11-R1-01), `ViolationCodes` (P11-R1-02), the bounded graph
  * executor (P11-R1-11), and the versions (`rag-model-failure/1` in the audit exactly when a model
  * attempt was not VALID, `rag-workflow/10` unchanged, `chunking-v2`).
  */
class P11Repair01TypedSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val settings = RuntimeFixtures.settings()
  private val base =
    QueryPlanner.request("Who has the most distinct coauthors between 2010 and 2029?", settings)
  private val Question = "Who has the most distinct coauthors between 2010 and 2029?"
  private val Secretish = "sk-P11TYPEDx9 arn:aws:iam::123456789012:role/x"

  private def call(model: LanguageModel, expected: String = LocalLanguageModel.ModelId) =
    StructuredCall.run(
      "planner",
      model,
      expected,
      base,
      3,
      PlanDraft.decode(_, settings.limits),
      PlanDraft.ViolationVocabulary
    )

  // ---- P11-R1-01: StructuredCall codes ---------------------------------------------------------

  test("P11-R1-01: every way a structured call fails has one fixed ModelFailure code") {
    val lying = new LanguageModel {
      val modelId: String = LocalLanguageModel.ModelId
      def complete(r: ModelRequest) =
        Right(ModelResponse(s"evil $Secretish", """{"operations":[]}""", None))
    }
    val nullError = new LanguageModel {
      val modelId: String = LocalLanguageModel.ModelId
      def complete(r: ModelRequest): Either[ModelError, ModelResponse] = Left(null)
    }
    val cases: Vector[(String, Either[StructuredCallFailure, ?], ModelFailure, Int)] = Vector(
      ("no model", call(null), ModelFailure.MODEL_MISSING, 0),
      (
        "port reports another model",
        call(new ScriptedModel(Vector(_ => Right("{}")), modelId = s"other $Secretish")),
        ModelFailure.MODEL_NOT_CONFIGURED,
        0
      ),
      ("response names another model", call(lying), ModelFailure.MODEL_ID_MISMATCH, 1),
      (
        "unavailable",
        call(new ScriptedModel(Vector(_ => Left(ModelError.Unavailable(Secretish))))),
        ModelFailure.MODEL_UNAVAILABLE,
        1
      ),
      (
        "refused",
        call(new ScriptedModel(Vector(_ => Left(ModelError.Refused(Secretish))))),
        ModelFailure.MODEL_REFUSED,
        1
      ),
      (
        "transient three times",
        call(new ScriptedModel(Vector(_ => Left(ModelError.Transient(Secretish))))),
        ModelFailure.MODEL_TRANSIENT,
        3
      ),
      (
        "throws",
        call(new ScriptedModel(Vector(_ => throw new IllegalStateException(Secretish)))),
        ModelFailure.MODEL_UNAVAILABLE,
        1
      ),
      ("Left(null)", call(nullError), ModelFailure.MODEL_UNAVAILABLE, 1),
      (
        "malformed three times",
        call(new ScriptedModel(Vector(_ => Right("{}")))),
        ModelFailure.MODEL_INVALID_OUTPUT,
        3
      ),
      (
        "malformed, malformed, then transient",
        call(
          new ScriptedModel(
            Vector(_ => Right("{}"), _ => Right("{}"), _ => Left(ModelError.Transient("x")))
          )
        ),
        ModelFailure.MODEL_TRANSIENT,
        3
      )
    )
    val bad = cases.flatMap { (name, out, code, attempts) =>
      out match {
        case Right(_) => Vector(s"$name: succeeded")
        case Left(f)  =>
          val text = f.toString + f.reason
          Vector(
            Option.when(f.code != code)(s"$name: ${f.code}, expected $code"),
            Option.when(f.record.attempts.size != attempts)(
              s"$name: ${f.record.attempts.size} attempts, expected $attempts"
            ),
            Option.when(f.reason != ModelFailure.reason(code, attempts))(
              s"$name: reason '${f.reason}'"
            ),
            Option.when(text.contains("P11TYPED") || text.contains("123456789012"))(
              s"$name: provider or model text in the failure: $text"
            ),
            Option.when(
              !Set(LocalLanguageModel.ModelId, StructuredCall.UnconfiguredModelId)
                .contains(f.record.modelId)
            )(s"$name: record modelId '${f.record.modelId}'")
          ).flatten
      }
    }
    assert(bad.isEmpty, bad.mkString("\n"))
    assertEquals(
      ModelFailure.values.filter(_.retryable).toVector,
      Vector(ModelFailure.MODEL_TRANSIENT)
    )
    assertEquals(
      ModelFailure.reason(ModelFailure.MODEL_UNAVAILABLE, 1),
      "model failure MODEL_UNAVAILABLE: the language model is unavailable"
    )
    assertEquals(ModelFailure.RuleVersion, "rag-model-failure/1")
  }

  test(
    "P11-R1-01: RagOutcome.modelFailure is set exactly when a model call failed, never for an evidence abstention"
  ) {
    def ask(q: String, m: LanguageModel = new LocalLanguageModel) =
      RuntimeFixtures.sample(withSemantic = false).ask(q, m)
    val plannerDown =
      ask(Question, new ScriptedModel(Vector(_ => Left(ModelError.Unavailable("x")))))
    assertEquals(plannerDown.modelFailure, Some(ModelFailure.MODEL_UNAVAILABLE))
    assert(
      plannerDown.abstentionReason.contains(
        "planner: " + ModelFailure.reason(ModelFailure.MODEL_UNAVAILABLE, 1)
      ),
      plannerDown.abstentionReason.toString
    )
    assertEquals(plannerDown.audit.plannerFailure, plannerDown.abstentionReason)
    val synthesisThrottled =
      ask(Question, ScriptedModel.synthesis(_ => Left(ModelError.Transient("x"))))
    assertEquals(synthesisThrottled.modelFailure, Some(ModelFailure.MODEL_TRANSIENT))
    assert(synthesisThrottled.modelFailure.exists(_.retryable))
    assert(
      synthesisThrottled.response.answer.summary.startsWith(
        "ABSTAINED: synthesis: model failure MODEL_TRANSIENT:"
      ),
      synthesisThrottled.response.answer.summary
    )
    val synthesisRefused =
      ask(Question, ScriptedModel.synthesis(_ => Left(ModelError.Refused("x"))))
    assertEquals(synthesisRefused.modelFailure, Some(ModelFailure.MODEL_REFUSED))
    // every other outcome: None
    val answered = ask(Question)
    assert(!answered.abstained, answered.abstentionReason.toString)
    assertEquals(answered.modelFailure, None)
    val noEvidence =
      ask("How many distinct coauthors does Randal E. Bryant have between 1960 and 1995?")
    assert(noEvidence.abstentionReason.exists(_.contains("insufficient evidence")))
    assertEquals(noEvidence.modelFailure, None)
    val unsupported = ask(
      Question,
      ScriptedModel.synthesis(_ =>
        Right("""{"claims":[{"text":"Someone won an award.","evidenceIds":[],"assertions":[]}]}""")
      )
    )
    assert(unsupported.abstained, unsupported.response.answer.summary)
    assertEquals(unsupported.modelFailure, None)
    // the workflow version is the current one (repair 01 did not change it; P11 repair 13 moved it
    // to /11); the code set is named exactly when it applies
    assertEquals(answered.audit.workflowVersion, RagVersions.Workflow)
    assertEquals(answered.audit.workflowVersion, "rag-workflow/11")
    assert(!answered.audit.ruleVersions.contains(ModelFailure.RuleVersion))
    assert(!noEvidence.audit.ruleVersions.contains(ModelFailure.RuleVersion))
    Vector(plannerDown, synthesisThrottled, synthesisRefused).foreach(o =>
      assert(o.audit.ruleVersions.contains(ModelFailure.RuleVersion), o.audit.ruleVersions.toString)
    )
    val retried = ask(
      Question, {
        var n = 0
        ScriptedModel.synthesis { r =>
          n += 1; if (n == 1) Right("{}") else ScriptedModel.Local(r)
        }
      }
    )
    assert(!retried.abstained, retried.abstentionReason.toString)
    assertEquals(retried.modelFailure, None)
    assert(retried.audit.ruleVersions.contains(ModelFailure.RuleVersion))
    val notConfigured =
      ask(Question, new ScriptedModel(Vector(ScriptedModel.Local), modelId = "other.model"))
    assertEquals(notConfigured.modelFailure, Some(ModelFailure.MODEL_NOT_CONFIGURED))
    assert(notConfigured.audit.ruleVersions.contains(ModelFailure.RuleVersion))
  }

  // ---- P11-R1-02: violation codes --------------------------------------------------------------

  test("P11-R1-02: ViolationCodes keeps schema paths and rule codes and replaces anything else") {
    val fields = Set("claims", "assertions", "kind")
    assertEquals(ViolationCodes.path("claims[0].bogusX", fields), "claims[0].?")
    assertEquals(
      ViolationCodes.path("claims[0].assertions[3].kind", fields),
      "claims[0].assertions[3].kind"
    )
    assertEquals(ViolationCodes.path("$", fields), "$")
    assertEquals(ViolationCodes.path("evil<x>[2]", fields), "?[2]")
    assertEquals(ViolationCodes.path("a.b.c", fields), "?.?.?")
    // repair 18 (P11-R2-02): `safe` checks against a vocabulary; these codes are all inside it
    val vocabulary = ViolationCodes.Vocabulary.of(
      Set("claims", "years", "from", "operations"),
      Set("UNKNOWN_OPERATION")
    )
    Vector(
      "OUTPUT_TOO_LARGE",
      "claims[0].?: MALFORMED_JSON",
      "$: MALFORMED_JSON",
      "years.from: INVALID_TIME_WINDOW",
      "operations[1]: UNKNOWN_OPERATION"
    ).foreach(c => assertEquals(ViolationCodes.safe(c, vocabulary), c))
    Vector(
      "operations: UNKNOWN_OPERATION DROP_TABLE",
      "answered by evil-model",
      "claims[0].x y: MALFORMED_JSON",
      "lowercase",
      "",
      null
    ).foreach(c =>
      assertEquals(
        ViolationCodes.safe(c, vocabulary),
        ViolationCodes.Unrecognized,
        String.valueOf(c)
      )
    )
    assertEquals(
      SynthesisOutput.FieldNames,
      Set(
        "claims",
        "text",
        "evidenceIds",
        "assertions",
        "kind",
        "researcherId",
        "otherResearcherId",
        "metric",
        "window",
        "value",
        "yearRange",
        "workId"
      )
    )
    assert(PlanDraft.FieldNames.contains("rankingMetric") && PlanDraft.FieldNames.size == 9)
    // the planner names the index of a rejected operation, never its text
    val d = PlanDraft.decode(
      """{"operations":["RESEARCHER_RANKING","DROP_DB"],"researcherNames":[],"yearFrom":null,"yearTo":null,"topics":[],"institutions":[],"venues":[],"rankingMetric":"NOPE","limit":null}""",
      settings.limits
    )
    assertEquals(
      d.left.toOption.get.toSet,
      Set("operations[1]: UNKNOWN_OPERATION", "rankingMetric: UNKNOWN_METRIC")
    )
  }

  // ---- P11-R1-11: bounded graph executor -------------------------------------------------------

  /** A graph port that blocks until released and ignores every interrupt. */
  private final class StuckGraph extends GraphQuery {
    val release = new CountDownLatch(1)
    val entered = new AtomicInteger(0)
    val interrupts = new AtomicInteger(0)
    def run(query: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
      entered.incrementAndGet()
      var done = false
      while (!done)
        try done = release.await(5, TimeUnit.SECONDS)
        catch { case _: InterruptedException => interrupts.incrementAndGet() }
      Right(Vector.empty)
    }
  }

  private val oneId =
    Map("researcherIds" -> BoundedGraph.strings(Vector("orcid:0000-0001-5024-6613")))

  private def waitUntil(what: String)(p: => Boolean): Unit = {
    val end = System.nanoTime() + 10000000000L
    while (!p && System.nanoTime() < end) Thread.sleep(5)
    assert(p, what)
  }

  test(
    "P11-R1-11: graph calls that ignore the interrupt hold their slots; past the bound a call fails fast as GRAPH_SATURATED and no thread is added"
  ) {
    val runner = new GraphCallRunner(2, "p11-r1-11-test")
    val stuck = new StuckGraph
    val bg = new BoundedGraph(stuck, 100, () => System.nanoTime(), runner)
    try {
      val first = bg.run(GraphTemplates.ResearcherById, oneId, 1)
      val second = bg.run(GraphTemplates.ResearcherById, oneId, 1)
      Vector(first, second).foreach(r =>
        assert(r.left.exists(_.contains("GRAPH_TIMEOUT: no answer within 100 ms")), r.toString)
      )
      waitUntil("both stalled calls were interrupted")(stuck.interrupts.get >= 2)
      assertEquals(runner.inFlight, 2)
      val t0 = System.nanoTime()
      val third = (1 to 20).map(_ => bg.run(GraphTemplates.ResearcherById, oneId, 1))
      val elapsedMs = (System.nanoTime() - t0) / 1000000L
      third.foreach(r => assert(r.left.exists(_.contains("GRAPH_SATURATED")), r.toString))
      assert(elapsedMs < 1000, s"saturated calls took $elapsedMs ms (they must not wait)")
      assertEquals(stuck.entered.get, 2, "a saturated call started the port")
      assert(runner.threads <= 2, s"${runner.threads} threads")
      assert(bg.records.forall(_.outcome == "TIMEOUT_OR_FAILURE"), bg.records.toString)
      assertEquals(bg.records.size, 22)
    } finally stuck.release.countDown()
    waitUntil("the released calls gave their slots back")(runner.inFlight == 0)
    val ok = new BoundedGraph(RuntimeFixtures.sampleGraph(), 2000, () => System.nanoTime(), runner)
      .run(GraphTemplates.ResearcherById, oneId, 1)
    assert(ok.isRight, ok.toString)
    assert(runner.threads <= 2, s"${runner.threads} threads")
  }

  test(
    "P11-R1-11: an interrupted caller cancels the call, gets GRAPH_INTERRUPTED and keeps its interrupt flag"
  ) {
    val runner = new GraphCallRunner(1, "p11-r1-11-interrupt")
    val bodyInterrupted = new AtomicBoolean(false)
    val bodyStarted = new CountDownLatch(1)
    @volatile var result: Either[(GraphCallFailure, String), Int] = Right(0)
    @volatile var flagAfter = false
    val caller = new Thread(() => {
      result = runner.call(60000) {
        bodyStarted.countDown()
        try { Thread.sleep(60000); 1 }
        catch { case e: InterruptedException => bodyInterrupted.set(true); throw e }
      }
      flagAfter = Thread.currentThread().isInterrupted
    })
    caller.start()
    assert(bodyStarted.await(10, TimeUnit.SECONDS))
    caller.interrupt()
    caller.join(10000)
    assert(!caller.isAlive)
    assertEquals(result.left.toOption.map(_._1), Some(GraphCallFailure.GRAPH_INTERRUPTED))
    assert(flagAfter, "the caller's interrupt flag was cleared")
    waitUntil("the call was cancelled (its body interrupted)")(bodyInterrupted.get)
    waitUntil("the slot was given back")(runner.inFlight == 0)
    // the one slot serves the next call
    assertEquals(runner.call(1000)(7), Right(7))
  }

  test("P11-R1-11: the shared runner is bounded; BoundedGraph.withTimeout keeps its message") {
    assertEquals(BoundedGraph.Shared.maxInFlight, BoundedGraph.MaxInFlight)
    assertEquals(BoundedGraph.withTimeout(1000)(5), Right(5))
    val boom = BoundedGraph.withTimeout(1000)(throw new IllegalStateException("x"))
    assertEquals(boom, Left("GRAPH_FAILED: the query failed: IllegalStateException"))
    intercept[IllegalArgumentException](new GraphCallRunner(0, "x"))
  }

  // ---- P11-R1-04: the chunking version ---------------------------------------------------------

  test("P11-R1-04: the normalization fix is chunking-v2, the default policy") {
    assertEquals(ChunkingPolicy.Current, ChunkingPolicy.V2)
    assertEquals(ChunkingPolicy.Current.version, "chunking-v2")
    val c = Chunker
      .chunk(
        "doi:10.1234/p11.v2",
        "2026-11-01",
        "abstract",
        "One two three.",
        TextLicense(TextPermission.EMBEDDING_PERMITTED, Some("cc-by"), "p11-repair-01")
      )
      .toOption
      .get
    assertEquals(c.map(x => (x.text, x.policyVersion)), Vector(("One two three.", "chunking-v2")))
  }
}
