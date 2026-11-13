package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.core.config.StorageConfig
import org.scholarchain.storage.api.schema.*

/** P8-WO-01: the embedding ports in storageApi (`Embedder`, `EmbedError`, `DocumentRenderer`,
  * `EmbeddingDocument`), the stored `semantic-context-v1` document, the embedding-reuse key layout
  * and the Phase 8 metadata keys.
  */
class EmbeddingPortsSpec extends FunSuite {

  private val storage = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag")
  private val run = "run-9e35908d2405e70f02d7e11b7fb56137"

  /** A valid researcher-profile summary built from core rules. */
  private val summary: SemanticSummary = {
    val subject = "scid-v1:" + "a" * 32
    val window = TimeWindow(2010, 2029)
    val text = "Researcher Ada Example in window 2010-2029: 3 publications."
    val id = StableIds
      .semanticSummaryId(
        SummaryKind.RESEARCHER_PROFILE,
        "researcher-profile",
        1,
        "coauthor-v1",
        Some(window),
        Vector(subject)
      )
      .toOption
      .get
    SemanticSummary(
      id,
      SummaryKind.RESEARCHER_PROFILE,
      "researcher-profile",
      1,
      "coauthor-v1",
      Some(window),
      Vector(subject),
      Vector(
        SummaryFact("displayName", FactValueType.TEXT, "Ada Example", "CanonicalResearcher.name"),
        SummaryFact("publicationCount", FactValueType.INTEGER, "3", "Stats.publicationCount"),
        SummaryFact("researcherId", FactValueType.IDENTIFIER, subject, "Stats.researcherId")
      ),
      Vector(subject),
      text,
      Provenance(
        "semantic-summary-v1",
        SourceType.DERIVED,
        "snapshot-2026-11-05",
        id,
        "computed tables",
        "test/1",
        run,
        textHash = Some(Hashing.textHash(text))
      )
    )
  }

  test("the test summary is a valid core record") {
    assertEquals(summon[Validator[SemanticSummary]].validate(summary), Vector.empty)
  }

  test("EmbeddingDocument.of hashes the text; ofSummary is the summary's own rendering") {
    val d = EmbeddingDocument.of(summary.summaryId, "profile", 2, "Some text.")
    assertEquals(d.textHash, Hashing.textHash("Some text."))
    val own = EmbeddingDocument.ofSummary(summary)
    assertEquals(
      (own.templateId, own.templateVersion, own.text, own.textHash),
      (
        summary.templateId,
        summary.templateVersion,
        summary.renderedText,
        summary.provenance.textHash.get
      )
    )
    assertEquals(EmbeddingDocument.problems(own, summary), Vector.empty)
  }

  test("EmbeddingDocument.problems names every broken rule") {
    val ok = EmbeddingDocument.of(summary.summaryId, "profile", 1, "Text.")
    def problems(d: EmbeddingDocument) = EmbeddingDocument.problems(d, summary)
    assertEquals(problems(ok), Vector.empty)
    assert(problems(ok.copy(summaryId = "sum-v1:" + "0" * 32)).exists(_.contains("summaryId")))
    assert(problems(ok.copy(templateId = "Bad Template")).exists(_.contains("templateId")))
    assert(problems(ok.copy(templateVersion = 0)).exists(_.contains("templateVersion")))
    assert(
      problems(EmbeddingDocument.of(summary.summaryId, "p", 1, "  ")).exists(_.contains("blank"))
    )
    val long = "x" * (EmbeddingDocument.MaxTextLength + 1)
    assert(
      problems(EmbeddingDocument.of(summary.summaryId, "p", 1, long)).exists(_.contains("longer"))
    )
    assert(problems(ok.copy(text = "Other text.")).exists(_.contains("textHash")))
    val unpaired = EmbeddingDocument.of(summary.summaryId, "p", 1, "a\uD800b")
    assert(problems(unpaired).exists(_.contains("surrogate")))
    assertEquals(EmbeddingDocument.problems(null, summary), Vector("no document"))
  }

  test("the ports can be implemented with core types only (rag implements them)") {
    val renderer: DocumentRenderer = s =>
      if (s.kind == SummaryKind.RESEARCHER_PROFILE)
        Right(EmbeddingDocument.of(s.summaryId, "profile", 1, s"Profile ${s.subjectIds.head}."))
      else Left(RenderError.InvalidInput(s"no template for ${s.kind}"))
    val embedder: Embedder = new Embedder {
      val modelId = "amazon.titan-embed-text-v2:0"
      val dimension = 4
      def embed(text: String) =
        if (text.isEmpty) Left(EmbedError.InvalidInput("empty")) else Right(Vector(1f, 0f, 0f, 0f))
    }
    val d = renderer.render(summary).toOption.get
    assertEquals(embedder.embed(d.text).map(_.size), Right(4))
    assert(renderer.render(summary.copy(kind = SummaryKind.COMMUNITY)).isLeft)
    assert(EmbedError.Transient("throttled").retryable)
    assert(!EmbedError.Unavailable("down").retryable)
    assert(!EmbedError.InvalidInput("bad").retryable)
  }

  private def doc(
      d: EmbeddingDocument = EmbeddingDocument.of(summary.summaryId, "profile", 1, "T.")
  ) =
    SemanticContextDocument(
      SemanticContextDocument.SchemaVersion,
      s"$run/${summary.summaryId}",
      VectorIndexes.ResearcherProfile,
      run,
      d,
      summary
    )

  test("semantic-context-v1: a valid document round-trips through Contracts") {
    val json = SemanticContextDocument.write(doc()).fold(vs => fail(vs.mkString("; ")), identity)
    assertEquals(SemanticContextDocument.read(json), Right(doc()))
    assert(json.contains("\"facts\""), "the summary's facts are stored")
    assert(json.contains("\"provenance\""), "the summary's provenance is stored")
  }

  test("semantic-context-v1: every rule is enforced on write and read") {
    def codes(d: SemanticContextDocument) =
      SemanticContextDocument.write(d).left.toOption.get.map(v => (v.code, v.path))
    assert(
      codes(doc().copy(schemaVersion = "other"))
        .contains((ViolationCode.UNSUPPORTED_SCHEMA_VERSION, "schemaVersion"))
    )
    assert(codes(doc().copy(runId = "run-x")).exists(_._2 == "runId"))
    assert(codes(doc().copy(indexId = "other-index")).exists(_._2 == "indexId"))
    assert(codes(doc().copy(vectorKey = s"$run/other")).exists(_._2 == "vectorKey"))
    val wrongHash = EmbeddingDocument(summary.summaryId, "profile", 1, "T.", Hashing.textHash("U."))
    assert(codes(doc(wrongHash)).exists(_._2 == "document"))
    val badSummary = doc().copy(summary = summary.copy(renderedText = "changed text"))
    assert(codes(badSummary).exists(_._2.startsWith("summary.")))
    // an unknown key is rejected on read (core's strict reading)
    val json = SemanticContextDocument.write(doc()).toOption.get
    assert(SemanticContextDocument.read(json.dropRight(1) + ",\"model\":\"x\"}").isLeft)
  }

  test("embedding-reuse key: curated/embeddings/<model>/<dimension>/<hex>.f32, all checked") {
    val h = Hashing.textHash("Some text.")
    val k = S3Layout.embeddingCache(storage, "amazon.titan-embed-text-v2:0", 1024, h).toOption.get
    assertEquals(k.bucket, "t-curated")
    assertEquals(
      k.key,
      s"curated/embeddings/amazon.titan-embed-text-v2%3A0/1024/${h.stripPrefix("sha256:")}.f32"
    )
    val other = S3Layout.embeddingCache(storage, "amazon.titan-embed-text-v2:0", 256, h)
    assertNotEquals(other.toOption.get.key, k.key, "another dimension is another key")
    assert(S3Layout.embeddingCache(storage, "m", 1024, "sha256:xyz").isLeft)
    assert(S3Layout.embeddingCache(storage, "m", 0, h).isLeft)
    assert(S3Layout.embeddingCache(storage, "m", 4097, h).isLeft)
    assert(S3Layout.embeddingCache(storage, "", 8, h).isLeft)
    assert(S3Layout.embeddingCache(storage, "a/b", 8, h).isLeft)
  }

  test("Phase 8 metadata: source dataset and version, template ID and version on every index") {
    val specs = VectorIndexes.definitions(1024, DistanceMetric.COSINE).toOption.get
    specs.foreach { s =>
      Vector("sourceDataset", "sourceVersion", "templateId", "templateVersion", "embeddingModel")
        .foreach(k => assert(s.key(k).exists(_.filterable), s"${s.id}: $k"))
      assertEquals(
        s.nonFilterableKeys.map(_.name).toSet,
        Set("summaryId", "textRef", "textHash", "schemaVersion"),
        "the non-filterable keys (fixed at index creation) are unchanged"
      )
      assert(VectorIndexes.filterableBound(s) <= ServiceLimits.FilterableMetadataBytes, s.id)
      assertEquals(VectorIndexes.specViolations(s), Vector.empty, s.id)
    }
    val spec = specs.head
    val ok = Map(
      "documentType" -> MetadataValue.Str("researcher-profile"),
      "templateId" -> MetadataValue.Str("t" * VectorIndexes.MaxTemplateIdBytes),
      "templateVersion" -> MetadataValue.Num(1)
    )
    assertEquals(VectorIndexes.checkMetadata(spec, ok), Right(()))
    val long =
      ok.updated("templateId", MetadataValue.Str("t" * (VectorIndexes.MaxTemplateIdBytes + 1)))
    assert(VectorIndexes.checkMetadata(spec, long).isLeft)
    val wrongType = ok.updated("templateVersion", MetadataValue.Str("1"))
    assert(VectorIndexes.checkMetadata(spec, wrongType).isLeft)
  }
}
