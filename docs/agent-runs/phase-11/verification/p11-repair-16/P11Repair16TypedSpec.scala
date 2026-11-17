package org.scholarchain.rag.runtime

import java.time.Instant

import munit.FunSuite

import org.scholarchain.rag.context.{SemanticFailure, SemanticRetriever}
import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.safety.PortFaults
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{Tables, VectorIndexes}

/** Phase 11 repair 16, the typed side: every semantic-stage failure is a `SemanticFailure` (fixed
  * code and text, chosen by the error's kind), every other port failure a fixed `PortFaults` text,
  * and the audit names `rag-port-failure/1` exactly when one was stated. Inputs: rag's vendored
  * Phase 7 sample and its semantic fixtures (`RuntimeFixtures`); the port errors carry a synthetic
  * marker (not a credential).
  */
class P11Repair16TypedSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(240, "s")

  private val Marker = "P11R16TYPEDm4W"

  private val MetricsQuestion =
    "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
  private val CoauthorQuestion = "Who are the coauthors of Randal E. Bryant between 1996 and 2009?"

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

  private val indexCases: Vector[(StorageError, SemanticFailure)] = Vector(
    StorageError.Transient(Marker, Marker) -> SemanticFailure.INDEX_TRANSIENT,
    StorageError.NotFound(Marker) -> SemanticFailure.INDEX_NOT_FOUND,
    StorageError.Invalid(Marker) -> SemanticFailure.INDEX_REFUSED,
    StorageError.LimitExceeded(Marker, Marker) -> SemanticFailure.INDEX_REFUSED,
    StorageError.ConditionFailed(Marker, Marker) -> SemanticFailure.INDEX_REFUSED,
    (null: StorageError) -> SemanticFailure.INDEX_REFUSED
  )

  private val embedCases: Vector[(EmbedError, SemanticFailure)] = Vector(
    EmbedError.Transient(Marker) -> SemanticFailure.EMBEDDING_TRANSIENT,
    EmbedError.InvalidInput(Marker) -> SemanticFailure.EMBEDDING_INVALID_INPUT,
    EmbedError.Unavailable(Marker) -> SemanticFailure.EMBEDDING_UNAVAILABLE,
    (null: EmbedError) -> SemanticFailure.EMBEDDING_UNAVAILABLE
  )

  private def run(
      question: String,
      graph: GraphQuery => GraphQuery = identity,
      store: KeyValueStore => KeyValueStore = identity,
      semantic: Option[SemanticPorts => SemanticPorts] = Some(identity)
  ): RagOutcome = {
    val s = RuntimeFixtures.sample(withSemantic = semantic.isDefined)
    val clock = new RuntimeFixtures.Clock(Instant.parse("2026-11-16T12:00:00Z"))
    var t = 0L
    new CollaborationWorkflow(
      RagPorts(
        graph(s.graph),
        store(s.store),
        new LocalLanguageModel,
        for { p <- s.semantic; f <- semantic } yield f(p)
      ),
      s.settings,
      () => clock.now(),
      () => { t += 1000000L; t }
    ).answer(RagRequest("session-1", question))
  }

  test("the fixed texts: distinct, marker-free, and the rule version is rag-port-failure/1") {
    assertEquals(PortFaults.RuleVersion, "rag-port-failure/1")
    assertEquals(SemanticFailure.RuleVersion, PortFaults.RuleVersion)
    assertEquals(RagVersions.PortFailure, PortFaults.RuleVersion)
    assertEquals(PortFaults.Texts.distinct.size, PortFaults.Texts.size)
    assertEquals(SemanticFailure.Texts.distinct.size, SemanticFailure.Texts.size)
    assertEquals(
      SemanticFailure.values.map(_.code).distinct.size,
      SemanticFailure.values.size
    )
    // the existing "not configured" wording is unchanged
    assertEquals(SemanticFailure.NOT_CONFIGURED.text, "no semantic retrieval is configured")
    assertEquals(
      SemanticFailure.values.filter(_.retryable).toSet,
      Set(
        SemanticFailure.INDEX_TRANSIENT,
        SemanticFailure.EMBEDDING_TRANSIENT
      )
    )
  }

  test("SemanticFailure.ofIndex and ofEmbed choose by kind only") {
    indexCases.foreach((e, f) => assertEquals(SemanticFailure.ofIndex(e), f, String.valueOf(e)))
    embedCases.foreach((e, f) => assertEquals(SemanticFailure.ofEmbed(e), f, String.valueOf(e)))
  }

  test("SemanticRetriever.retrieveEachTyped: each failing port gives its fixed failure") {
    val (ports, _) = RuntimeFixtures.sharedSemantic
    val reqs = Vector(org.scholarchain.rag.context.IndexRequest(VectorIndexes.ResearcherProfile))
    def r(
        index: VectorIndex = ports.index,
        embedder: Embedder = ports.embedder,
        physical: String => Either[String, String] = id => Right(id)
    ) = new SemanticRetriever(index, ports.objects, embedder, ports.spec, physical)
      .retrieveEachTyped("Randal E. Bryant", RuntimeFixtures.Run, reqs, 3)
    indexCases.foreach((e, f) =>
      assertEquals(r(index = new FailingIndex(ports.index, e)).left.toOption, Some(f))
    )
    embedCases.foreach((e, f) =>
      assertEquals(r(embedder = new FailingEmbedder(ports.embedder, e)).left.toOption, Some(f))
    )
    assertEquals(
      r(physical = _ => Left(Marker)).left.toOption,
      Some(SemanticFailure.INDEX_NAME_INVALID)
    )
    assertEquals(
      new SemanticRetriever(ports.index, ports.objects, ports.embedder, ports.spec, Right(_))
        .retrieveEachTyped("x", "not-a-run", reqs, 3)
        .left
        .toOption,
      Some(SemanticFailure.RUN_ID_INVALID)
    )
    assertEquals(
      new SemanticRetriever(ports.index, ports.objects, ports.embedder, ports.spec, Right(_))
        .retrieveEachTyped("x", RuntimeFixtures.Run, reqs, 0)
        .left
        .toOption,
      Some(SemanticFailure.TOP_K_OUT_OF_RANGE)
    )
    // control: healthy ports answer
    assert(r().isRight, r().toString)
    // the String API states the same fixed text
    assertEquals(
      new SemanticRetriever(
        new FailingIndex(ports.index, StorageError.Invalid(Marker)),
        ports.objects,
        ports.embedder,
        ports.spec,
        Right(_)
      ).retrieveInRun("x", RuntimeFixtures.Run, Vector(VectorIndexes.ResearcherProfile), 3),
      Left(SemanticFailure.INDEX_REFUSED.text)
    )
  }

  test(
    "workflow: the semantic failure is typed, stated as its fixed gap note, and the audit names the rule"
  ) {
    for ((e, f) <- indexCases) {
      val o =
        run(MetricsQuestion, semantic = Some(p => p.copy(index = new FailingIndex(p.index, e))))
      assertEquals(o.semanticRetrieval.failureKind, Some(f), o.semanticRetrieval.toString)
      assertEquals(o.semanticRetrieval.failure, Some(f.text))
      val note = s"No semantic context: ${f.text}."
      assert(o.gaps.exists(_.startsWith(note)), s"$f: ${o.gaps}")
      assert(o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
      // the graph answer is still given
      assert(!o.abstained, o.abstentionReason.toString)
    }
    for ((e, f) <- embedCases) {
      val o = run(
        MetricsQuestion,
        semantic = Some(p => p.copy(embedder = new FailingEmbedder(p.embedder, e)))
      )
      assertEquals(o.semanticRetrieval.failureKind, Some(f), o.semanticRetrieval.toString)
      assert(o.gaps.exists(_.startsWith(s"No semantic context: ${f.text}.")), o.gaps.toString)
    }
  }

  test("workflow: healthy ports and no semantic ports do not name rag-port-failure/1") {
    val healthy = run(MetricsQuestion)
    assertEquals(healthy.semanticRetrieval.failureKind, None)
    assert(!healthy.audit.ruleVersions.contains(PortFaults.RuleVersion))
    val none = run(MetricsQuestion, semantic = None)
    assertEquals(none.semanticRetrieval.failureKind, Some(SemanticFailure.NOT_CONFIGURED))
    assert(
      none.gaps.exists(_.startsWith("No semantic context: no semantic retrieval is configured.")),
      none.gaps.toString
    )
    assert(!none.audit.ruleVersions.contains(PortFaults.RuleVersion))
  }

  test("workflow: a graph store error is stated as the fixed graph text") {
    val failing: GraphQuery => GraphQuery = g =>
      new GraphQuery {
        def run(q: ParameterizedQuery) =
          if (q.text == GraphTemplates.CoauthorEdges.text) Left(StorageError.Invalid(Marker))
          else g.run(q)
      }
    val o = run(CoauthorQuestion, graph = failing)
    val text = PortFaults.text(PortFaults.Port.GRAPH, PortFaults.Kind.REFUSED)
    assert(
      o.gaps.exists(_.contains(s"${GraphTemplates.CoauthorEdges.name}: $text")),
      o.gaps.toString
    )
    assert(o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
  }

  test("workflow: a key-value error on the active run pointer abstains with the fixed text") {
    val registry = RuntimeFixtures.sample().settings.tables.of(Tables.ArtifactRegistry).toOption.get
    val failing: KeyValueStore => KeyValueStore = kv =>
      new KeyValueStore {
        def put(t: String, i: Item, c: PutCondition) = kv.put(t, i, c)
        def get(t: String, k: ItemKey) =
          if (t == registry) Left(StorageError.Transient(Marker, Marker)) else kv.get(t, k)
        def batchGet(t: String, k: Vector[ItemKey]) = kv.batchGet(t, k)
        def batchPut(t: String, i: Vector[Item]) = kv.batchPut(t, i)
        def query(
            t: String,
            p: (String, AttributeValue),
            s: Option[String],
            l: Int,
            a: Option[ItemKey]
        ) =
          kv.query(t, p, s, l, a)
      }
    val o = run(MetricsQuestion, store = failing)
    val text = PortFaults.text(PortFaults.Port.KEY_VALUE, PortFaults.Kind.TRANSIENT)
    assertEquals(o.abstentionReason, Some(s"no active run: active run pointer: $text"))
    assert(o.audit.ruleVersions.contains(PortFaults.RuleVersion), o.audit.ruleVersions.toString)
  }
}
