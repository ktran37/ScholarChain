package org.scholarchain.adversarial.embedding

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.rag.context.SemanticRetriever
import org.scholarchain.rag.embedding.{
  EmbeddingModelSpec,
  EmbeddingModels,
  LocalHashEmbedder,
  TemplateRenderer
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.fake.*
import org.scholarchain.storage.load.*

/** P8-WO-03 (test-engineer): shared kit of the Phase 8 cross-module specs.
  *
  * The path under test is rag's REAL `TemplateRenderer` (the storageApi `DocumentRenderer` port,
  * `rag-embedding-templates/1`) and rag's REAL `LocalHashEmbedder` (the `Embedder` port, model
  * `local.scholarchain-feature-hash-v1`, 1,024 dimensions, cosine) plugged into storage's REAL
  * `RunLoader` (`VectorLoad`, `VectorBatches`, `EmbeddingCache`) through
  * `LoadInputs(embedder, enrichmentSource, renderer = Some(...))`, over storage's in-memory fakes
  * (`org.scholarchain.storage.fake.*`). Queries go through rag's REAL `SemanticRetriever`,
  * `SemanticDocuments.fetch` and `SemanticContextBuilder`.
  *
  * Input: the real Phase 7 sample run vendored by storage-engineer
  * (`modules/storage/src/test/resources/fixtures/p7-wo-02b/`, run-9e35908d2405e70f02d7e11b7fb56137,
  * snapshot-2026-11-05, 368 semantic summaries, part file sha256
  * 5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06, the same bytes as rag's
  * vendored copy), read through `TestKit.realFiles`. Test configuration names come from `TestKit`
  * (test-* names, no production name). Every changed input is a change of TEST inputs in memory; no
  * production file is touched.
  */
object P8Kit {

  val Dimension: Int = 1024
  val Model: String = EmbeddingModels.LocalHashId

  val local: LocalHashEmbedder = LocalHashEmbedder.of(Dimension).fold(sys.error, identity)
  val modelSpec: EmbeddingModelSpec = EmbeddingModels.localHash(Dimension).fold(sys.error, identity)

  val specs: Vector[VectorIndexSpec] =
    VectorIndexes
      .definitions(Dimension, DistanceMetric.COSINE)
      .fold(e => sys.error(e.message), identity)

  def physical(id: String): String =
    VectorIndexes.physicalName(id, TestKit.IndexNames).fold(e => sys.error(e.message), identity)

  val physicalNames: Map[String, String] = specs.map(s => s.id -> physical(s.id)).toMap

  val Summaries: String = "semantic-summaries"
  val VectorKey: (LoadTarget, String, OutputFormat) =
    (LoadTarget.S3_VECTORS, Summaries, OutputFormat.JSON_LINES)

  /** The test settings at the Titan V2 shape (1,024, cosine) with the local model configured. */
  def settings: LoadSettings =
    TestKit.settings().copy(vectorDimension = Dimension, embeddingModel = Model)

  def fakes(): TestKit.Fakes = {
    val objects = new InMemoryObjectStore
    TestKit.Fakes(
      objects,
      new InMemoryKeyValueStore(TestKit.schemas),
      new RecordingGraphBulkLoader(objects),
      new InMemoryVectorIndex(specs.map(s => physicalNames(s.id) -> s).toMap)
    )
  }

  /** Fresh 1,024-dimension fakes seeded with `files` (the run) and the Hadoop enrichment export. */
  def seeded(files: Map[String, Array[Byte]] = TestKit.realFiles): TestKit.Fakes = {
    val f = fakes()
    TestKit.seed(f, files, withEnrichmentSource = true)
    f
  }

  // ---- embedders and renderers ----------------------------------------------------------------

  /** An `Embedder` that counts its calls and may inject a failure per text and call number; the
    * vectors come from `inner` (rag's LocalHashEmbedder by default). `modelId` defaults to the
    * inner model.
    */
  final class Counting(
      inner: Embedder,
      val modelId: String,
      fault: (String, Int) => Option[EmbedError]
  ) extends Embedder {
    var calls: Int = 0
    val texts: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    def dimension: Int = inner.dimension
    def embed(text: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      texts += text
      fault(text, calls) match {
        case Some(e) => Left(e)
        case None    => inner.embed(text)
      }
    }
  }

  def counting(
      fault: String => Option[EmbedError] = _ => None,
      modelId: String = Model,
      inner: Embedder = local
  ): Counting = new Counting(inner, modelId, (t, _) => fault(t))

  /** A `DocumentRenderer` that counts its calls and delegates to `f` (rag's renderer by default).
    */
  final class CountingRenderer(
      f: SemanticSummary => Either[RenderError, EmbeddingDocument] = TemplateRenderer.render
  ) extends DocumentRenderer {
    var calls: Int = 0
    def render(s: SemanticSummary): Either[RenderError, EmbeddingDocument] = {
      calls += 1; f(s)
    }
  }

  /** rag's document with other text under the SAME template ID and version (a silent change). */
  def revisedText(s: SemanticSummary): Either[RenderError, EmbeddingDocument] =
    TemplateRenderer
      .render(s)
      .map(d =>
        EmbeddingDocument.of(d.summaryId, d.templateId, d.templateVersion, d.text + " Revised.")
      )

  /** rag's document with the same text under the next template version. */
  def bumpedVersion(s: SemanticSummary): Either[RenderError, EmbeddingDocument] =
    TemplateRenderer.render(s).map(d => d.copy(templateVersion = d.templateVersion + 1))

  // ---- loading --------------------------------------------------------------------------------

  def loader(
      f: TestKit.Fakes,
      s: LoadSettings = settings,
      sleeper: Sleeper = new TestKit.RecordingSleeper
  ): RunLoader = new RunLoader(f.ports, s, sleeper)

  def inputs(e: Embedder, r: DocumentRenderer = TemplateRenderer): LoadInputs =
    LoadInputs(Some(e), Some(TestKit.enrichmentSource), Some(r))

  def load(
      f: TestKit.Fakes,
      e: Embedder,
      r: DocumentRenderer = TemplateRenderer,
      s: LoadSettings = settings,
      sleeper: Sleeper = new TestKit.RecordingSleeper
  ): LoadReport = loader(f, s, sleeper).load(TestKit.location, inputs(e, r))

  def vecEntry(r: LoadReport): EntryReport =
    TestKit.entry(r, LoadTarget.S3_VECTORS, Summaries, OutputFormat.JSON_LINES)

  def refusalCode(r: LoadReport): Option[String] = r.refusal.map(_.takeWhile(_ != ' '))

  // ---- the real sample's summaries --------------------------------------------------------------

  def lines(files: Map[String, Array[Byte]] = TestKit.realFiles): Vector[String] =
    TestKit.jsonl(Summaries, files).split("\n").toVector.filter(_.nonEmpty)

  def read(line: String): SemanticSummary =
    Contracts.read[SemanticSummary](line).fold(vs => sys.error(vs.mkString("; ")), identity)

  def write(s: SemanticSummary): String =
    Contracts.write(s).fold(vs => sys.error(vs.mkString("; ")), identity)

  lazy val summaries: Vector[SemanticSummary] = lines().map(read)
  lazy val byId: Map[String, SemanticSummary] = summaries.map(s => s.summaryId -> s).toMap

  def fact(s: SemanticSummary, key: String): String =
    s.facts.find(_.key == key).map(_.value).getOrElse("")

  /** The run with its summary lines replaced by `change(lines)`, the manifest rehashed. */
  def withLines(change: Vector[String] => Vector[String]): Map[String, Array[Byte]] =
    TestKit.rewrite(
      Map(
        VectorKey -> Map(
          "part-00000.jsonl" -> TestKit.bytes(change(lines()).mkString("", "\n", "\n"))
        )
      )
    )

  /** A researcher summary with its display name replaced (fact and Spark text; text hash redone).
    */
  def renamed(s: SemanticSummary, name: String): SemanticSummary = {
    val old = fact(s, "displayName")
    val i = s.renderedText.indexOf(old)
    require(i >= 0, s"${s.summaryId} does not state $old")
    val text = s.renderedText.substring(0, i) + name + s.renderedText.substring(i + old.length)
    s.copy(
      facts = s.facts.map(x => if (x.key == "displayName") x.copy(value = name) else x),
      renderedText = text,
      provenance = s.provenance.copy(textHash = Some(Hashing.textHash(text)))
    )
  }

  /** A TEXT fact `key` replaced by `value`, also in the Spark text (first occurrence). */
  def withFact(s: SemanticSummary, key: String, value: String): SemanticSummary = {
    val old = fact(s, key)
    val i = s.renderedText.indexOf(old)
    require(i >= 0, s"${s.summaryId} does not state $old")
    val text = s.renderedText.substring(0, i) + value + s.renderedText.substring(i + old.length)
    s.copy(
      facts = s.facts.map(x => if (x.key == key) x.copy(value = value) else x),
      renderedText = text,
      provenance = s.provenance.copy(textHash = Some(Hashing.textHash(text)))
    )
  }

  // ---- what the fakes hold ----------------------------------------------------------------------

  /** Every stored vector with its logical index ID. */
  def vectors(f: TestKit.Fakes): Vector[(String, VectorRecord)] =
    specs.flatMap(s => f.vectors.vectors(physicalNames(s.id)).map(s.id -> _))

  def counts(f: TestKit.Fakes): Vector[Int] =
    specs.map(s => f.vectors.vectors(physicalNames(s.id)).size)

  def contextKeys(f: TestKit.Fakes): Vector[String] =
    f.objects.keys(TestKit.Storage.ragBucket, "semantic-context/")

  /** Every semantic-context object: key to bytes (as a `Vector` so it compares by value). */
  def contextObjects(f: TestKit.Fakes): Map[String, Vector[Byte]] =
    contextKeys(f).map(k => k -> f.objects.bytesOf(TestKit.Storage.ragBucket, k).get.toVector).toMap

  def cacheKeys(f: TestKit.Fakes): Vector[String] =
    f.objects.keys(TestKit.Storage.curatedBucket, "curated/embeddings/")

  /** Every stored vector, key to (metadata, data). */
  def vectorState(f: TestKit.Fakes): Map[String, (Map[String, MetadataValue], Vector[Float])] =
    vectors(f).map((_, v) => v.key -> (v.metadata, v.data)).toMap

  def str(md: Map[String, MetadataValue], k: String): String =
    md.get(k).collect { case MetadataValue.Str(x) => x }.getOrElse(sys.error(s"no Str $k"))

  def num(md: Map[String, MetadataValue], k: String): Double =
    md.get(k).collect { case MetadataValue.Num(x) => x }.getOrElse(sys.error(s"no Num $k"))

  /** The S3 object a `textRef` names, as text. */
  def objectAt(f: TestKit.Fakes, textRef: String): String = {
    val rest = textRef.stripPrefix("s3://")
    val slash = rest.indexOf('/')
    TestKit.text(f.objects.bytesOf(rest.substring(0, slash), rest.substring(slash + 1)).get)
  }

  /** Replaces the S3 object a `textRef` names (the fake's fixture seed: an out-of-band change). */
  def tamper(f: TestKit.Fakes, textRef: String, text: String): Unit = {
    val rest = textRef.stripPrefix("s3://")
    val slash = rest.indexOf('/')
    f.objects.seed(rest.substring(0, slash), rest.substring(slash + 1), TestKit.bytes(text))
  }

  /** The rejected-record lines the loader stored for the vector entry of these reports. */
  def rejections(f: TestKit.Fakes, rs: LoadReport*): Vector[RejectedRecord] =
    rs.flatMap(_.rejectionObjects)
      .distinct
      .filter(_.contains("/S3_VECTORS/"))
      .toVector
      .flatMap { uri =>
        val k = uri.stripPrefix(s"s3://${TestKit.Storage.curatedBucket}/")
        TestKit
          .text(f.objects.bytesOf(TestKit.Storage.curatedBucket, k).get)
          .split("\n")
          .toVector
          .filter(_.nonEmpty)
          .map(l => Contracts.parse[RejectedRecord](l)(using RejectedRecord.rw).toOption.get)
      }

  // ---- rag's query path --------------------------------------------------------------------------

  def retriever(f: TestKit.Fakes, e: Embedder = local): SemanticRetriever =
    new SemanticRetriever(
      f.vectors,
      f.objects,
      e,
      modelSpec,
      id => VectorIndexes.physicalName(id, TestKit.IndexNames).left.map(_.message)
    )

  /** The top `k` matches of `query` in one logical index of the storage fake. */
  def nearest(
      f: TestKit.Fakes,
      indexId: String,
      query: String,
      k: Int = 5,
      filter: Option[MetadataFilter] = None
  ): Vector[(VectorMatch, SemanticSummary)] = {
    val q = local.embed(query).fold(e => sys.error(e.detail), identity)
    f.vectors
      .query(physical(indexId), q, k, filter)
      .fold(e => sys.error(e.message), identity)
      .map(m => (m, byId(str(m.metadata, "summaryId"))))
  }

  def eqNum(k: String, v: Int): MetadataFilter = MetadataFilter.Eq(k, MetadataValue.Num(v.toDouble))
  def eqStr(k: String, v: String): MetadataFilter = MetadataFilter.Eq(k, MetadataValue.Str(v))

  /** A completed load of the real sample through rag's renderer and embedder (fresh fakes). */
  def loadedSample(): (TestKit.Fakes, LoadReport) = {
    val f = seeded()
    val r = load(f, local)
    require(r.status == RunStatus.COMPLETED, s"${r.status} ${r.refusal} ${r.entries}")
    (f, r)
  }

  /** Provenance line printed by every spec (source, version, input, rules, counters). */
  def provenance(spec: String, counters: String): String =
    s"P8-WO-03 PROVENANCE spec=$spec source=dblp-derived Phase 7 sample run ${TestKit.RunId} " +
      s"(${TestKit.Snapshot}) sha256=5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06 " +
      s"input=modules/storage/src/test/resources/fixtures/p7-wo-02b/" +
      s"${TestKit.RunId}/jsonl/semantic-summaries/part-00000.jsonl " +
      s"rules=$LoaderRuleVersion + ${org.scholarchain.rag.embedding.EmbeddingTemplates.RuleVersion}" +
      s" + $Model/$Dimension output=in-memory fakes only counters=$counters"
}
