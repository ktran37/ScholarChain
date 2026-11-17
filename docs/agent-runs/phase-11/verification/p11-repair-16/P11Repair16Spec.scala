package org.scholarchain.rag.runtime

import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import munit.FunSuite

import org.scholarchain.core.ScholarPickler
import org.scholarchain.rag.context.SemanticRetriever
import org.scholarchain.rag.llm.{
  LanguageModel,
  LocalLanguageModel,
  ModelError,
  ModelRequest,
  ModelResponse
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableSchema, Tables, VectorIndexes}

/** Phase 11 repair 16 (P11-REPAIR-16; the rule of P11-R1-01 and P11-R08-3d-2 applied to every
  * port): the text of a vector-index, embedder, physical-name, graph or key-value port error never
  * leaves rag. Each failing port carries a synthetic provider text (a marker, an account number and
  * an ARN; not a credential), permanent and transient; the marker must be absent from the answer,
  * the abstention reason, the gap notes, the audit (outcome and stored), the evidence bundle, the
  * retrieval reports, `auditStored` and every model request. Inputs: rag's vendored Phase 7 sample
  * and its semantic fixtures (`RuntimeFixtures`). Written against the pre-repair API so the same
  * file shows the failure before the fix.
  */
class P11Repair16Spec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Marker = "P11R16PORTx9Q"
  private val ProviderText =
    s"AccessDenied $Marker arn:aws:sts::123456789012:assumed-role/p11-reader/i-0abc request 51f2"
  private val Forbidden = Vector(Marker, "123456789012", "arn:aws")

  private def leaks(text: String): Boolean = Forbidden.exists(text.contains)

  /** Every storage error shape a live adapter could return, permanent and transient. */
  private val storageErrors: Vector[StorageError] = Vector(
    StorageError.Transient(ProviderText, ProviderText),
    StorageError.Invalid(ProviderText),
    StorageError.NotFound(ProviderText),
    StorageError.LimitExceeded(ProviderText, ProviderText),
    StorageError.ConditionFailed(ProviderText, ProviderText)
  )

  private val embedErrors: Vector[EmbedError] = Vector(
    EmbedError.Transient(ProviderText),
    EmbedError.InvalidInput(ProviderText),
    EmbedError.Unavailable(ProviderText)
  )

  private def name(e: AnyRef): String = e.getClass.getSimpleName

  /** The local model, recording every request it is sent. */
  final class RecordingModel extends LanguageModel {
    private val local = new LocalLanguageModel
    val modelId: String = local.modelId
    val requests = new ConcurrentLinkedQueue[ModelRequest]()
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      requests.add(r); local.complete(r)
    }
  }

  final class FailingIndex(inner: VectorIndex, err: StorageError) extends VectorIndex {
    def describe(i: String) = inner.describe(i)
    def putBatch(i: String, v: Vector[VectorRecord]) = inner.putBatch(i, v)
    def get(i: String, k: Vector[String]) = inner.get(i, k)
    def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) = Left(err)
  }

  final class FailingEmbedder(inner: Embedder, err: EmbedError) extends Embedder {
    def modelId: String = inner.modelId
    def dimension: Int = inner.dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = Left(err)
  }

  /** Fails every query whose text is in `failing` (every query when empty). */
  final class FailingGraph(inner: GraphQuery, err: StorageError, failing: Set[String])
      extends GraphQuery {
    def run(q: ParameterizedQuery) =
      if (failing.isEmpty || failing(q.text)) Left(err) else inner.run(q)
  }

  /** Fails the calls `fails(op, table)` selects; everything else is delegated. */
  final class FailingStore(
      inner: KeyValueStore,
      err: StorageError,
      fails: (String, String) => Boolean
  ) extends KeyValueStore {
    def put(t: String, i: Item, c: PutCondition) =
      if (fails("put", t)) Left(err) else inner.put(t, i, c)
    def get(t: String, k: ItemKey) = if (fails("get", t)) Left(err) else inner.get(t, k)
    def batchGet(t: String, k: Vector[ItemKey]) =
      if (fails("batchGet", t)) Left(err) else inner.batchGet(t, k)
    def batchPut(t: String, i: Vector[Item]) =
      if (fails("batchPut", t)) Left(err) else inner.batchPut(t, i)
    def query(
        t: String,
        p: (String, AttributeValue),
        s: Option[String],
        l: Int,
        a: Option[ItemKey]
    ) = if (fails("query", t)) Left(err) else inner.query(t, p, s, l, a)
  }

  private val MetricsQuestion =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val CoauthorQuestion = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"

  /** Runs `question` over the sample with the given ports replaced. */
  private def run(
      question: String,
      graph: GraphQuery => GraphQuery = identity,
      store: KeyValueStore => KeyValueStore = identity,
      semantic: SemanticPorts => SemanticPorts = identity
  ): (RuntimeFixtures.Sample, RagOutcome, RecordingModel) = {
    val s = RuntimeFixtures.sample()
    val model = new RecordingModel
    val clock = new RuntimeFixtures.Clock(Instant.parse("2026-11-16T12:00:00Z"))
    var t = 0L
    val o = new CollaborationWorkflow(
      RagPorts(graph(s.graph), store(s.store), model, s.semantic.map(semantic)),
      s.settings,
      () => clock.now(),
      () => { t += 1000000L; t }
    ).answer(RagRequest("session-1", question))
    (s, o, model)
  }

  /** Every place a run writes text in which the provider text was found. */
  private def found(s: RuntimeFixtures.Sample, o: RagOutcome, m: RecordingModel): Vector[String] =
    Vector(
      "answer" -> ScholarPickler.write(o.response),
      "abstentionReason" -> o.abstentionReason.getOrElse(""),
      "gaps" -> o.gaps.mkString("\n"),
      "audit" -> QueryAudit.write(o.audit),
      "stored audit" -> s.store
        .items(Tables.QuerySession)
        .flatMap(_.string(Tables.Record))
        .mkString("\n"),
      "evidence bundle" -> o.bundle.map(b => ScholarPickler.write(b)).getOrElse(""),
      "semantic context" -> o.semanticContext.map(c => ScholarPickler.write(c)).getOrElse(""),
      "semantic retrieval report" -> o.semanticRetrieval.toString,
      "graph retrieval report" -> o.graphRetrieval.toString,
      "auditStored" -> o.auditStored.toString,
      "model requests" -> m.requests.asScala
        .map(r => r.systemPrompt + "\n" + r.inputJson)
        .mkString("\n")
    ).collect { case (where, text) if leaks(text) => where }

  private def table(s: RuntimeFixtures.Sample, t: TableSchema): String =
    s.settings.tables.of(t).toOption.get

  // ---- semantic ports ---------------------------------------------------------------------------

  test("vector index query error (each kind): the provider text leaves rag nowhere") {
    for (e <- storageErrors) {
      val (s, o, m) =
        run(MetricsQuestion, semantic = p => p.copy(index = new FailingIndex(p.index, e)))
      assert(o.semanticRetrieval.failure.isDefined, s"${name(e)}: ${o.semanticRetrieval}")
      assert(m.requests.asScala.nonEmpty, s"${name(e)}: the model was never called")
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.gaps}")
    }
  }

  test("embedder error (each kind): the provider text leaves rag nowhere") {
    for (e <- embedErrors) {
      val (s, o, m) =
        run(MetricsQuestion, semantic = p => p.copy(embedder = new FailingEmbedder(p.embedder, e)))
      assert(o.semanticRetrieval.failure.isDefined, s"${name(e)}: ${o.semanticRetrieval}")
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.gaps}")
    }
  }

  test("SemanticRetriever: a vector index, embedder or physical-name error is never in its Left") {
    val (ports, _) = RuntimeFixtures.sharedSemantic
    def retriever(
        index: VectorIndex = ports.index,
        embedder: Embedder = ports.embedder,
        physical: String => Either[String, String] = id => Right(id)
    ) = new SemanticRetriever(index, ports.objects, embedder, ports.spec, physical)
    val ids = Vector(VectorIndexes.ResearcherProfile)
    val got: Vector[(String, Either[String, ?])] =
      storageErrors.map(e =>
        s"index ${name(e)}" -> retriever(index = new FailingIndex(ports.index, e))
          .retrieveInRun("Randal E. Bryant", RuntimeFixtures.Run, ids, 3)
      ) ++ embedErrors.map(e =>
        s"embedder ${name(e)}" -> retriever(embedder = new FailingEmbedder(ports.embedder, e))
          .retrieveInRun("Randal E. Bryant", RuntimeFixtures.Run, ids, 3)
      ) :+ ("physicalName" -> retriever(physical = _ => Left(ProviderText))
        .retrieveInRun("Randal E. Bryant", RuntimeFixtures.Run, ids, 3))
    got.foreach((what, r) => assert(r.isLeft, s"$what: $r"))
    assertEquals(got.collect { case (w, Left(t)) if leaks(t) => s"$w: $t" }, Vector.empty)
    // control: the same retriever over healthy ports answers
    assert(retriever().retrieveInRun("Randal E. Bryant", RuntimeFixtures.Run, ids, 3).isRight)
  }

  // ---- graph port -------------------------------------------------------------------------------

  test("graph error on every call (each kind): the abstention carries no provider text") {
    for (e <- storageErrors) {
      val (s, o, m) = run(MetricsQuestion, graph = g => new FailingGraph(g, e, Set.empty))
      assert(o.abstained, s"${name(e)}: ${o.response.answer.summary}")
      assert(o.audit.graphCalls.exists(_.outcome == "STORE_ERROR"), o.audit.graphCalls.toString)
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.abstentionReason}")
    }
  }

  test(
    "graph error in one stage (each kind): the gap note and the model input carry no provider text"
  ) {
    for (e <- storageErrors) {
      val (s, o, m) = run(
        CoauthorQuestion,
        graph = g => new FailingGraph(g, e, Set(GraphTemplates.CoauthorEdges.text))
      )
      assert(o.audit.graphCalls.exists(_.outcome == "STORE_ERROR"), o.audit.graphCalls.toString)
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.gaps}")
    }
  }

  test("graph port that throws: only the exception class is kept") {
    val g: GraphQuery => GraphQuery = _ =>
      new GraphQuery {
        def run(q: ParameterizedQuery) = throw new IllegalStateException(ProviderText)
      }
    val (s, o, m) = run(MetricsQuestion, graph = g)
    assert(o.abstained)
    assertEquals(found(s, o, m), Vector.empty, o.abstentionReason.toString)
  }

  // ---- key-value port ---------------------------------------------------------------------------

  test(
    "key-value error on the active run pointer (each kind): the abstention carries no provider text"
  ) {
    val registry = table(RuntimeFixtures.sample(), Tables.ArtifactRegistry)
    for (e <- storageErrors) {
      val (s, o, m) =
        run(
          MetricsQuestion,
          store = kv => new FailingStore(kv, e, (op, t) => op == "get" && t == registry)
        )
      assert(o.abstained && o.abstentionReason.exists(_.contains("no active run")), o.toString)
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.abstentionReason}")
    }
  }

  test(
    "key-value error on a loader table (each kind): gap notes, faults and model input carry no provider text"
  ) {
    val metrics = table(RuntimeFixtures.sample(), Tables.loaderTable("researcher-metrics").get)
    val support = table(RuntimeFixtures.sample(), Tables.loaderTable("edge-support").get)
    for (e <- storageErrors; q <- Vector(MetricsQuestion, CoauthorQuestion)) {
      val (s, o, m) = run(
        q,
        store =
          kv => new FailingStore(kv, e, (op, t) => op != "put" && (t == metrics || t == support))
      )
      assertEquals(
        found(s, o, m),
        Vector.empty,
        s"${name(e)} '$q': ${o.gaps} ${o.abstentionReason}"
      )
    }
  }

  test(
    "key-value error on the evidence bundle and audit writes (each kind): audit and auditStored carry no provider text"
  ) {
    val sample = RuntimeFixtures.sample()
    val bundles = table(sample, Tables.EvidenceBundle)
    val sessions = table(sample, Tables.QuerySession)
    for (e <- storageErrors) {
      val (s, o, m) =
        run(
          MetricsQuestion,
          store = kv => new FailingStore(kv, e, (op, t) => op == "put" && t == bundles)
        )
      assert(
        o.audit.storeFaults.exists(_.contains("evidence bundle")),
        o.audit.storeFaults.toString
      )
      assertEquals(found(s, o, m), Vector.empty, s"${name(e)}: ${o.audit.storeFaults}")
      val (s2, o2, m2) = run(
        MetricsQuestion,
        store =
          kv => new FailingStore(kv, e, (op, t) => op == "put" && (t == bundles || t == sessions))
      )
      assert(o2.auditStored.isLeft, o2.auditStored.toString)
      assertEquals(found(s2, o2, m2), Vector.empty, s"${name(e)}: ${o2.auditStored}")
    }
  }
}
