package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.Instant
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import munit.FunSuite

import org.scholarchain.rag.context.SemanticDocuments
import org.scholarchain.rag.llm.*
import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.*

/** Phase 11 repair 18 (code review round 2 NITs, human decision "Fix MINOR + cheap NITs"):
  *   - P11-R2-02: `StructuredCall.run` checks every violation code against the call's
  *     `ViolationCodes.Vocabulary`, so a decoder that forgets `ViolationCodes.path`, or writes
  *     model text into a rule, cannot put that text into an attempt record or a repair hint; the
  *     two real decoders' codes pass unchanged;
  *   - P11-R2-03: the audit names `rag-port-failure/1` when a bounded graph call failed
  *     (`<template>: <GraphCallFailure>: <detail>`) or a semantic hit was rejected with a fixed
  *     object-store text (`SemanticDocuments.StorageFaultTexts`), and not on a healthy run;
  *   - P11-R2-05: a graph call cancelled after its task was taken by a worker but before its body
  *     started never runs its body, so a released slot never belongs to a running body.
  *
  * Inputs: rag's vendored Phase 7 sample and semantic fixtures (`RuntimeFixtures`); port errors and
  * model output carry a synthetic marker (not a credential).
  */
class P11Repair18Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Marker = "skLiveKEY123"

  private val settings = RuntimeFixtures.settings()
  private val base =
    QueryPlanner.request("Who has the most distinct coauthors between 2010 and 2029?", settings)

  // ---- P11-R2-02 -------------------------------------------------------------------------------

  test("P11-R2-02: safe replaces a fabricated identifier-shaped path segment and an unknown rule") {
    val synth = SynthesisOutput.ViolationVocabulary
    assertEquals(
      ViolationCodes.safe(s"claims[0].$Marker: MALFORMED_JSON", synth),
      "claims[0].?: MALFORMED_JSON"
    )
    assertEquals(
      ViolationCodes.safe(s"$Marker[2].text: INVALID", synth),
      "?[2].text: INVALID"
    )
    // the reviewer's example: a made-up rule as well
    assertEquals(
      ViolationCodes.safe(s"claims[0].$Marker: UNKNOWN_KEY", synth),
      ViolationCodes.Unrecognized
    )
    assertEquals(
      ViolationCodes.safe("claims[0].text: SKLIVEKEY123", synth),
      ViolationCodes.Unrecognized
    )
    assertEquals(ViolationCodes.safe("SKLIVEKEY123", synth), ViolationCodes.Unrecognized)
    // the vocabulary is per call: a planner field is not a synthesis field
    assertEquals(ViolationCodes.safe("researcherNames: TOO_MANY", synth), "?: TOO_MANY")
    assertEquals(
      ViolationCodes.safe("researcherNames: TOO_MANY", PlanDraft.ViolationVocabulary),
      "researcherNames: TOO_MANY"
    )
    // codes of the policy itself and the root stay
    Vector("OUTPUT_TOO_LARGE", "DECODE_FAILED", "$: MALFORMED_JSON").foreach(c =>
      assertEquals(ViolationCodes.safe(c, synth), c)
    )
    assertEquals(ViolationCodes.safe(null, synth), ViolationCodes.Unrecognized)
    assertEquals(ViolationCodes.safe("$: MALFORMED_JSON", null), ViolationCodes.Unrecognized)
  }

  test(
    "P11-R2-02: a decoder that forgets ViolationCodes.path cannot put model text into the attempt record or the repair hint"
  ) {
    // a careless decoder: the model's output becomes a path segment and a rule
    val careless: String => Either[Vector[String], PlanDraft] =
      out => Left(Vector(s"claims[0].$out: MALFORMED_JSON", s"operations: ${out.toUpperCase}"))
    val model = new ScriptedModel(Vector(_ => Right(Marker)))
    val got = StructuredCall.run(
      "planner",
      model,
      LocalLanguageModel.ModelId,
      base,
      2,
      careless,
      PlanDraft.ViolationVocabulary
    )
    val failure = got.left.toOption.getOrElse(fail(got.toString))
    assertEquals(failure.code, ModelFailure.MODEL_INVALID_OUTPUT)
    val violations = failure.record.attempts.flatMap(_.violations)
    assertEquals(
      failure.record.attempts.map(_.violations),
      Vector.fill(2)(Vector("?[0].?: MALFORMED_JSON", ViolationCodes.Unrecognized))
    )
    val hints = model.requests.flatMap(_.repairHint).toVector
    assertEquals(hints, Vector(s"?[0].?: MALFORMED_JSON; ${ViolationCodes.Unrecognized}"))
    (violations ++ hints :+ failure.reason).foreach { t =>
      assert(!t.toLowerCase.contains(Marker.toLowerCase), t)
    }
  }

  private val validPlan =
    """{"operations":["RESEARCHER_RANKING"],"researcherNames":[],"yearFrom":2010,"yearTo":2029,"topics":[],"institutions":[],"venues":[],"rankingMetric":"DISTINCT_COAUTHOR_COUNT","limit":null}"""

  private def plan(edit: String => String) = edit(validPlan)

  /** Malformed planner outputs covering every rule of `PlanDraft.violations` and of parsing. */
  private val plannerCases: Vector[String] = Vector(
    "not json",
    "null",
    s"""{"operations":[],"$Marker":1}""",
    plan(_.replace("\"operations\":[\"RESEARCHER_RANKING\"]", "\"operations\":null")),
    plan(_.replace("\"topics\":[]", "\"topics\":[null]")),
    plan(_.replace("\"RESEARCHER_RANKING\"]", s"\"RESEARCHER_RANKING\",\"$Marker\"]")),
    plan(_.replace("\"RESEARCHER_RANKING\"]", "\"RESEARCHER_RANKING\",\"RESEARCHER_RANKING\"]")),
    plan(_.replace("\"researcherNames\":[]", "\"researcherNames\":[\" \"]")),
    plan(
      _.replace(
        "\"researcherNames\":[]",
        "\"researcherNames\":[" + Vector.fill(50)("\"a\"").mkString(",") + "]"
      )
    ),
    plan(_.replace("\"topics\":[]", "\"topics\":[\"\",\"a\",\"b\",\"c\",\"d\",\"e\"]")),
    plan(_.replace("\"yearFrom\":2010", "\"yearFrom\":2040")),
    plan(_.replace("\"yearFrom\":2010", "\"yearFrom\":99")),
    plan(_.replace("\"yearFrom\":2010,\"yearTo\":2029", "\"yearFrom\":99,\"yearTo\":null")),
    plan(_.replace("\"DISTINCT_COAUTHOR_COUNT\"", s"\"$Marker\"")),
    plan(_.replace("\"DISTINCT_COAUTHOR_COUNT\"", "null")),
    plan(_.replace("\"limit\":null", "\"limit\":0"))
  )

  /** Malformed synthesis outputs covering every rule of `SynthesisOutput.violations` and parsing.
    */
  private val synthesisCases: Vector[String] = Vector(
    "not json",
    """{"claims":null}""",
    """{"claims":[null]}""",
    s"""{"claims":[],"$Marker":1}""",
    s"""{"claims":[{"text":"x","evidenceIds":[],"assertions":[],"$Marker":1}]}""",
    """{"claims":[{"text":" ","evidenceIds":[],"assertions":[]}]}""",
    s"""{"claims":[{"text":"x","evidenceIds":["$Marker"],"assertions":[]}]}""",
    """{"claims":[{"text":"x","evidenceIds":[],"assertions":[null]}]}""",
    """{"claims":[{"text":"x","evidenceIds":[],"assertions":[{"kind":"NOPE"}]}]}""",
    "{\"claims\":[" + Vector
      .fill(61)("""{"text":"x","evidenceIds":[],"assertions":[]}""")
      .mkString(",") + "]}",
    "{\"claims\":[{\"text\":\"x\",\"evidenceIds\":[" + Vector
      .fill(60)("\"a\"")
      .mkString(",") + "],\"assertions\":[]}]}",
    "{\"claims\":[{\"text\":\"x\",\"evidenceIds\":[],\"assertions\":[" + Vector
      .fill(60)("""{"kind":"IDENTITY"}""")
      .mkString(",") + "]}]}"
  )

  private def ruleOf(code: String): String = code.substring(code.lastIndexOf(": ") + 1).trim

  private def checkDecoder(
      name: String,
      cases: Vector[String],
      decode: String => Either[Vector[String], ?],
      vocabulary: ViolationCodes.Vocabulary,
      rules: Set[String]
  ): Unit = {
    val seen = cases.flatMap { json =>
      decode(json) match {
        case Right(v) => fail(s"$name: '$json' decoded: $v")
        case Left(vs) =>
          vs.take(8).foreach { c =>
            assertEquals(ViolationCodes.safe(c, vocabulary), c, s"$name: '$json'")
            assert(!c.contains(Marker), s"$name: $c")
          }
          vs.map(ruleOf)
      }
    }.toSet
    // every decoder rule of the vocabulary is produced by some case (no stale vocabulary entry)
    assertEquals(rules -- seen, Set.empty[String], s"$name: rules never produced")
  }

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))

  /** Every `: RULE"` literal in a decoder source file. */
  private def literalRules(rel: String): Set[String] = {
    val text = new String(Files.readAllBytes(repoRoot.resolve(rel)), StandardCharsets.UTF_8)
    ": ([A-Z][A-Z0-9_]+)\"".r.findAllMatchIn(text).map(_.group(1)).toSet
  }

  test(
    "P11-R2-02: the planner's and the synthesis decoder's real codes pass the vocabulary unchanged"
  ) {
    val plannerRules = PlanDraft.ViolationVocabulary.rules -- ViolationCodes.Vocabulary.BaseRules
    val synthesisRules =
      SynthesisOutput.ViolationVocabulary.rules -- ViolationCodes.Vocabulary.BaseRules
    checkDecoder(
      "planner",
      plannerCases,
      PlanDraft.decode(_, settings.limits),
      PlanDraft.ViolationVocabulary,
      plannerRules
    )
    checkDecoder(
      "synthesis",
      synthesisCases,
      SynthesisOutput.decode(_, settings.limits.maxClaims),
      SynthesisOutput.ViolationVocabulary,
      synthesisRules
    )
    // every rule literal the decoder sources write is in their vocabulary
    val src = "modules/rag/src/main/scala/org/scholarchain/rag/runtime"
    assertEquals(
      literalRules(s"$src/QueryPlanner.scala") -- PlanDraft.ViolationVocabulary.rules,
      Set.empty[String]
    )
    assertEquals(
      literalRules(s"$src/AnswerSynthesis.scala") -- SynthesisOutput.ViolationVocabulary.rules,
      Set.empty[String]
    )
  }

  // ---- P11-R2-03 -------------------------------------------------------------------------------

  private val MetricsQuestion =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val CoauthorQuestion = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"

  final class FailingObjects(inner: ObjectStore, err: StorageError) extends ObjectStore {
    def putIfAbsent(k: ObjectKey, b: Array[Byte], m: ObjectMeta) = inner.putIfAbsent(k, b, m)
    def get(k: ObjectKey): Either[StorageError, StoredObject] = Left(err)
    def head(k: ObjectKey) = inner.head(k)
    def list(b: String, p: String, n: Int, c: Option[String]) = inner.list(b, p, n, c)
  }

  private def run(
      question: String,
      graph: GraphQuery => GraphQuery = identity,
      semantic: SemanticPorts => SemanticPorts = identity
  ): RagOutcome = {
    val s = RuntimeFixtures.sample()
    val clock = new RuntimeFixtures.Clock(Instant.parse("2026-11-16T12:00:00Z"))
    var t = 0L
    new CollaborationWorkflow(
      RagPorts(graph(s.graph), s.store, new LocalLanguageModel, s.semantic.map(semantic)),
      s.settings,
      () => clock.now(),
      () => { t += 1000000L; t }
    ).answer(RagRequest("session-1", question))
  }

  test(
    "P11-R2-03: a failed bounded graph call is stated with its code and the audit names the rule"
  ) {
    val throwing: GraphQuery => GraphQuery = g =>
      new GraphQuery {
        def run(q: ParameterizedQuery) =
          if (q.text == GraphTemplates.CoauthorEdges.text) throw new IllegalStateException(Marker)
          else g.run(q)
      }
    val o = run(CoauthorQuestion, graph = throwing)
    val stated = s"${GraphTemplates.CoauthorEdges.name}: ${GraphCallFailure.GRAPH_FAILED}: "
    assert(o.gaps.exists(_.contains(stated)), o.gaps.toString)
    assert(
      o.audit.graphCalls.exists(_.outcome == "TIMEOUT_OR_FAILURE"),
      o.audit.graphCalls.toString
    )
    assert(!o.gaps.exists(_.contains(Marker)), o.gaps.toString)
    assert(o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
  }

  test(
    "P11-R2-03: a semantic hit rejected with a fixed object-store text makes the audit name the rule"
  ) {
    for (
      e <- Vector(
        StorageError.Transient("s3:GetObject", Marker),
        StorageError.NotFound(Marker),
        StorageError.Invalid(Marker)
      )
    ) {
      val o =
        run(MetricsQuestion, semantic = p => p.copy(objects = new FailingObjects(p.objects, e)))
      val rejected = o.semanticContext.toVector.flatMap(_.rejected)
      assert(
        rejected.exists(r =>
          r.reason == "DOCUMENT_UNAVAILABLE" && SemanticDocuments.StorageFaultTexts.contains(
            r.detail
          )
        ),
        rejected.toString
      )
      // the semantic stage itself answered: only the rejected hits state the fixed text
      assertEquals(o.semanticRetrieval.failureKind, None)
      assert(o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
    }
  }

  test("P11-R2-03: healthy runs of both questions do not name rag-port-failure/1") {
    for (q <- Vector(MetricsQuestion, CoauthorQuestion)) {
      val o = run(q)
      assert(o.audit.graphCalls.forall(_.outcome == "OK"), o.audit.graphCalls.toString)
      assert(
        !o.semanticContext.toVector
          .flatMap(_.rejected)
          .exists(r => SemanticDocuments.StorageFaultTexts.contains(r.detail))
      )
      assert(!o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
    }
  }

  // ---- P11-R2-05 -------------------------------------------------------------------------------

  test(
    "P11-R2-05: a call cancelled after a worker took its task but before its body started never runs its body"
  ) {
    val entered = new CountDownLatch(1)
    val proceed = new CountDownLatch(1)
    val hooks = new AtomicInteger(0)
    // the seam runs on the worker after FutureTask.run passed its state check, before the body;
    // the first call waits there (ignoring the interrupt of its cancellation) until told to go on
    val hold: () => Unit = () =>
      if (hooks.incrementAndGet() == 1) {
        entered.countDown()
        var interrupted = false
        var done = false
        while (!done)
          try { proceed.await(); done = true }
          catch { case _: InterruptedException => interrupted = true }
        if (interrupted) Thread.currentThread().interrupt()
      }
    val runner = new GraphCallRunner(1, "p11-r2-05", hold)
    val bodyRan = new AtomicBoolean(false)
    val inFlightInBody = new AtomicInteger(-1)
    @volatile var result: Either[(GraphCallFailure, String), Int] = Right(0)
    val caller = new Thread(() => {
      result = runner.call(60000) {
        bodyRan.set(true)
        inFlightInBody.set(runner.inFlight)
        1
      }
    })
    caller.start()
    assert(entered.await(10, TimeUnit.SECONDS), "the worker never took the task")
    caller.interrupt() // the caller cancels the call while the worker is in the window
    caller.join(10000)
    assert(!caller.isAlive)
    assertEquals(result.left.toOption.map(_._1), Some(GraphCallFailure.GRAPH_INTERRUPTED))
    // the call never started its body, so its slot is free
    assertEquals(runner.inFlight, 0)
    proceed.countDown()
    // one worker thread: when the next call answers, the first task has ended
    assertEquals(runner.call(10000)(7), Right(7))
    assert(
      !bodyRan.get,
      s"the cancelled call ran its body with its slot released (inFlight seen ${inFlightInBody.get})"
    )
    assertEquals(runner.inFlight, 0)
    assertEquals(hooks.get, 2)
  }

  test("P11-R2-05: slots balance under concurrent timeouts and interrupts (bounded stress, 3 s)") {
    val runner = new GraphCallRunner(4, "p11-r2-05-stress")
    val minInFlight = new AtomicInteger(0)
    val deadline = System.nanoTime() + 3000000000L
    val workers = Vector.tabulate(8) { i =>
      new Thread(() => {
        var n = i
        while (System.nanoTime() < deadline) {
          runner.call(if (n % 2 == 0) 1 else 50) {
            try Thread.sleep((n % 3).toLong)
            catch { case _: InterruptedException => () }
            n
          }
          minInFlight.accumulateAndGet(runner.inFlight, math.min)
          n += 1
        }
      })
    }
    workers.foreach(_.start())
    workers.foreach(_.join(20000))
    assert(workers.forall(!_.isAlive))
    val end = System.nanoTime() + 10000000000L
    while (runner.inFlight != 0 && System.nanoTime() < end) Thread.sleep(5)
    // every slot came back exactly once: none lost, none released twice
    assertEquals(runner.inFlight, 0)
    assert(minInFlight.get >= 0, s"a slot was released twice (inFlight ${minInFlight.get})")
    assert(runner.threads <= 4, s"${runner.threads} threads")
  }
}
