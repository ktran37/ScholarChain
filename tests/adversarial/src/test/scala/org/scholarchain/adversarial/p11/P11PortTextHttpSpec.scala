package org.scholarchain.adversarial.p11

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.jdk.CollectionConverters.*

import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse,
  ModelTask
}
import org.scholarchain.rag.runtime.SemanticPorts
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.services.ports.SemanticFixtures
import org.scholarchain.services.RuntimeInputs
import org.scholarchain.storage.api.*

/** P11-REPAIR-19 (test-engineer), cross-module guards for rag-engineer's P11-REPAIR-16 and
  * P11-REPAIR-18 through the REAL HTTP stack: `ServiceComposition.build` -> `HttpHost` on 127.0.0.1
  * -> `Router` -> `QueryService` (its semantic `Guard`: `GuardedVectorIndex`, the semantic breaker)
  * -> rag's `CollaborationWorkflow`. rag's own `P11Repair16Spec` and `P11Repair18Spec` check the
  * rag outcome; these tests add every place the SERVICE writes: the query response, explain, the
  * evidence routes, the four service tables, every log line, `/metrics`, and every request sent to
  * the language model (system prompt, input and repair hint).
  *
  *   - R19-a1 / a2 (P11-REPAIR-16): a vector-index query error (all five `StorageError` kinds) and
  *     an embedder error (all three `EmbedError` kinds) carrying provider text (a marker, an
  *     account-number shape and an ARN shape).
  *   - R19-c1 (P11-REPAIR-18, review P11-R2-02): the planner's and the synthesis model's first
  *     output carry fabricated keys, each holding an identifier-shaped marker (the shape a plain
  *     violation-code regex accepts); the second attempt is the local model's valid output.
  *
  * Inputs: the services local fixtures (Phase 7 sample, `Svc.config`), the semantic fixtures
  * (`SemanticFixtures.load`, rule `services-semantic-load/1`) and the test tokens of `Svc`. The
  * markers are synthetic text, not credentials.
  */
class P11PortTextHttpSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val Tables = Vector(
    "scholarchain-local-query-job",
    "scholarchain-local-idempotency-key",
    "scholarchain-local-query-session",
    "scholarchain-local-evidence-bundle"
  )

  /** The local model, recording every request; `edit` may replace an output. */
  final class RecordingModel(edit: (ModelRequest, String) => String = (_, o) => o)
      extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val requests = new ConcurrentLinkedQueue[ModelRequest]()
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      requests.add(r); local.complete(r).map(o => o.copy(outputJson = edit(r, o.outputJson)))
    }
    def all: Vector[ModelRequest] = requests.asScala.toVector
  }

  final class FailingIndex(inner: VectorIndex, err: StorageError) extends VectorIndex {
    val queries = new AtomicInteger(0)
    def describe(i: String) = inner.describe(i)
    def putBatch(i: String, v: Vector[VectorRecord]) = inner.putBatch(i, v)
    def get(i: String, k: Vector[String]) = inner.get(i, k)
    def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) = {
      queries.incrementAndGet(); Left(err)
    }
  }

  /** Fails only the query-time `embed` calls: the fixture load embeds through the inner embedder
    * before this wrapper is installed.
    */
  final class FailingEmbedder(inner: Embedder, err: EmbedError) extends Embedder {
    val embeds = new AtomicInteger(0)
    def modelId: String = inner.modelId
    def dimension: Int = inner.dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = {
      embeds.incrementAndGet(); Left(err)
    }
  }

  /** Every place the running service wrote, as (where, text). */
  private def sinks(
      s: Svc.Running,
      r: Svc.Resp,
      model: RecordingModel
  ): Vector[(String, String)] = {
    val queryId = scala.util.Try(r.json("queryId").str).toOption
    val explain = queryId.toVector.map(id => s"explain" -> s.get(s"/v1/explain/$id").body)
    val evidence = queryId.toVector.map(id => s.get(s"/v1/queries/$id/evidence").body)
    val evidenceIds =
      evidence.flatMap(b => "ev-[a-z-]+-[0-9a-f]{32}".r.findAllIn(b).toVector).distinct
    val items = evidenceIds.take(20).map(id => s"evidence $id" -> s.get(s"/v1/evidence/$id").body)
    val requests = model.all.flatMap(q =>
      Vector(
        s"model request ${q.task} #${q.attempt} system prompt" -> q.systemPrompt,
        s"model request ${q.task} #${q.attempt} input" -> q.inputJson,
        s"model request ${q.task} #${q.attempt} repair hint" -> q.repairHint.getOrElse("")
      )
    )
    Vector("query response" -> r.body, "query headers" -> r.headers.toString) ++
      explain ++ evidence.map("evidence list" -> _) ++ items ++
      Tables.flatMap(t => s.rt.store.items(t).map(i => s"store $t" -> i.toString)) ++
      s.log.all.map("log" -> _) ++
      Vector("metrics" -> s.get("/metrics").body) ++ requests
  }

  private def found(where: Vector[(String, String)], forbidden: Vector[String]) =
    where.flatMap { (w, text) =>
      forbidden.filter(f => text.toLowerCase.contains(f.toLowerCase)).map(f => s"$w holds '$f'")
    }

  private def start(model: RecordingModel, ports: SemanticPorts => SemanticPorts): Svc.Running = {
    val log = new Svc.CapturingLog
    Svc.start(
      RuntimeInputs(
        Svc.config,
        Svc.settings,
        Svc.tokens,
        log = log,
        model = model,
        loadSemantic =
          (c, d) => SemanticFixtures.load(c, d).map(sl => sl.copy(ports = ports(sl.ports)))
      ),
      log
    )
  }

  // ---- P11-REPAIR-16: vector-index and embedder errors ----------------------------------------

  private val PortMarker = "P11R19PORTv3N"
  private val PortText =
    s"AccessDenied $PortMarker arn:aws:sts::123456789012:assumed-role/p11-reader/i-0abc request 7c2d"
  private val PortForbidden = Vector(PortMarker, "123456789012", "arn:aws")

  /** Runs one query with the semantic ports replaced; returns the leaks and the port call count. */
  private def semanticCase(
      name: String,
      replace: SemanticPorts => (SemanticPorts, () => Int)
  ): Vector[String] = {
    val model = new RecordingModel
    val calls = new AtomicReference[() => Int](() => 0)
    val s = start(
      model,
      p => {
        val (q, c) = replace(p); calls.set(c); q
      }
    )
    try {
      val r = s.query(Svc.BryantMetrics)
      val where = sinks(s, r, model)
      val noContext = r.body.contains("No semantic context")
      println(
        s"P11 PROVENANCE R19-a $name: query=${r.status} portCalls=${calls.get()()} " +
          s"modelRequests=${model.all.size} sinks=${where.size} statesNoSemanticContext=$noContext " +
          s"logLines=${s.log.all.size}"
      )
      Vector(
        Option.when(r.status != 200)(s"$name: query status ${r.status}: ${r.body.take(300)}"),
        Option.when(calls.get()() <= 0)(s"$name: the failing port was never called"),
        Option.when(model.all.isEmpty)(s"$name: the model was never called")
      ).flatten ++ found(where, PortForbidden).map(l => s"$name: $l")
    } finally s.close()
  }

  test(
    "P11-R19-a1 (rag-engineer P11-REPAIR-16 guard, through HTTP): a vector-index query error of every kind with provider text is in no response, explain, evidence route, store item, log line, metric or model request"
  ) {
    val errors: Vector[StorageError] = Vector(
      StorageError.Transient("s3vectors:QueryVectors", PortText),
      StorageError.Invalid(PortText),
      StorageError.NotFound(PortText),
      StorageError.LimitExceeded(PortText, PortText),
      StorageError.ConditionFailed(PortText, PortText)
    )
    val bad = errors.flatMap { e =>
      semanticCase(
        s"index ${e.getClass.getSimpleName}",
        p => {
          val i = new FailingIndex(p.index, e)
          (p.copy(index = i), () => i.queries.get)
        }
      )
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test(
    "P11-R19-a2 (rag-engineer P11-REPAIR-16 guard, through HTTP): an embedder error of every kind with provider text is in no response, explain, evidence route, store item, log line, metric or model request"
  ) {
    val errors: Vector[EmbedError] = Vector(
      EmbedError.Transient(PortText),
      EmbedError.InvalidInput(PortText),
      EmbedError.Unavailable(PortText)
    )
    val bad = errors.flatMap { e =>
      semanticCase(
        s"embedder ${e.getClass.getSimpleName}",
        p => {
          val m = new FailingEmbedder(p.embedder, e)
          (p.copy(embedder = m), () => m.embeds.get)
        }
      )
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  // ---- P11-REPAIR-18: fabricated identifier-shaped violation paths ----------------------------

  /** Identifier-shaped: letters and digits only, so a violation-code shape check alone admits it.
    */
  private val KeyMarker = "skLiveP11R19KEY7"

  /** Keys a hostile model adds to its first output: a bare identifier, one behind a real field
    * name, one with an index, and one that imitates a whole violation code.
    */
  private val FabricatedKeys = Vector(
    KeyMarker,
    s"text.$KeyMarker",
    s"$KeyMarker[3]",
    s"claims: $KeyMarker"
  )

  private def inject(json: String, at: String): String = {
    val fields = FabricatedKeys.map(k => s""""$k":1""").mkString(",")
    val i = json.indexOf(at)
    if (i < 0) json
    else json.substring(0, i + at.length) + fields + "," + json.substring(i + at.length)
  }

  test(
    "P11-R19-c1 (rag-engineer P11-REPAIR-18 guard, review P11-R2-02, through HTTP): fabricated identifier-shaped keys in the planner's and the synthesis model's output never reach a repair hint, the audit, a response, a store item, a log line or a metric"
  ) {
    val model = new RecordingModel((r, out) =>
      if (r.attempt != 1) out
      else if (r.task == ModelTask.SYNTHESIZE_ANSWER && out.contains("\"claims\":[{"))
        inject(inject(out, "\"claims\":[{"), "{")
      else inject(out, "{")
    )
    val s = start(model, identity)
    try {
      val r = s.query(Svc.BryantMetrics)
      val reqs = model.all
      val firstOutputs = reqs.filter(_.attempt == 1).map(_.task).distinct
      val hinted = reqs.filter(_.repairHint.isDefined)
      val where = sinks(s, r, model)
      println(
        s"P11 PROVENANCE R19-c1: query=${r.status} modelRequests=${reqs.size} " +
          s"tasks=${reqs.map(q => s"${q.task}#${q.attempt}").mkString(",")} " +
          s"repairHints=${hinted.map(q => s"${q.task}: ${q.repairHint.get}").mkString(" | ")}"
      )
      assertEquals(r.status, 200, r.body.take(300))
      // not vacuous: both tasks were repaired once, so the fabricated keys were decoded
      for (t <- Vector(ModelTask.PLAN_QUERY, ModelTask.SYNTHESIZE_ANSWER)) {
        assert(firstOutputs.contains(t), s"$t was never called")
        assert(
          hinted.exists(q => q.task == t && q.attempt == 2),
          s"$t was not repaired: ${reqs.map(q => (q.task, q.attempt, q.repairHint))}"
        )
      }
      val bad = found(where, Vector(KeyMarker, "skLive"))
      assert(bad.isEmpty, bad.mkString("\n"))
    } finally s.close()
  }
}
