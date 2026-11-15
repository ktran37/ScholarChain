package org.scholarchain.rag.context

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.{Fixtures, TestLoad}
import org.scholarchain.rag.Fixtures.*
import org.scholarchain.rag.embedding.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.VectorIndexes

/** P8-WO-02 items 2 and 5: the compact semantic-context format, its bounds, its admission checks,
  * and the rule that it never presents a collaboration metric as an answerable value.
  */
class SemanticContextSpec extends FunSuite {

  private val w1019 = TimeWindow(2010, 2019)
  private val w1029 = TimeWindow(2010, 2029)
  private val embedder = LocalHashEmbedder.of(1024).toOption.get
  private val spec = EmbeddingModels.localHash(1024).toOption.get

  private val alice = researcher("Alice Moreau", w1019, topics = Seq("Graph neural networks"))
  private val chen =
    researcher("Chen Wei", w1029, topics = Seq("Graph neural networks", "Molecules"))
  private val bao = researcher("Bao Tran", w1029, topics = Seq("Query optimization"))
  private val gnn =
    community("gnn", "Alice Moreau", w1029, Seq("Chen Wei"), Seq("Graph neural networks"))
  private val ab = path("a-b", "Alice Moreau", "Bao Tran", w1029)
  private val mp =
    paper("mp", "Message passing on graph neural networks", Some(2021), Some("NeurIPS"))
  private val tp =
    topic("gnn", Seq("Graph neural networks"), institutions = Seq("Example University"))
  private val all = Vector(alice, chen, bao, gnn, ab, mp, tp)

  private def loaded(): TestLoad = {
    val l = new TestLoad(embedder, TemplateRenderer)
    l.load(all)
    l
  }

  private def retriever(l: TestLoad) =
    new SemanticRetriever(l.index, l.objects, embedder, spec, id => Right(id))

  private def context(
      l: TestLoad,
      q: String = "graph neural networks",
      limits: SemanticContextLimits = SemanticContextLimits.Default,
      filter: Option[MetadataFilter] = None
  ): SemanticContext =
    retriever(l)
      .retrieveInRun(q, Fixtures.Run, VectorIndexes.ids, 10, filter, limits)
      .fold(e => fail(e), identity)

  /** True when `value` occurs in `text` with no letter, digit or `.` directly around it. */
  private def wholeToken(text: String, value: String): Boolean = {
    def free(i: Int) =
      i < 0 || i >= text.length || !(text.charAt(i).isLetterOrDigit || text.charAt(i) == '.')
    Iterator
      .iterate(text.indexOf(value))(i => if (i < 0) i else text.indexOf(value, i + 1))
      .takeWhile(_ >= 0)
      .exists(i => free(i - 1) && free(i + value.length))
  }

  test("the context is valid rag-semantic-context-v2 JSON and round-trips through Contracts") {
    val c = context(loaded())
    assertEquals(c.schemaVersion, "rag-semantic-context-v2")
    assertEquals(c.runId, Fixtures.Run)
    assertEquals(c.authority, "SEMANTIC_ONLY")
    assertEquals(c.embeddingModel, EmbeddingModels.LocalHashId)
    assertEquals(c.hits.size, all.size)
    assertEquals(c.hits.map(_.rank), (1 to all.size).toVector)
    assertEquals(c.hits.map(_.retrievalDistance), c.hits.map(_.retrievalDistance).sorted)
    val json = SemanticContext.write(c).fold(vs => fail(vs.mkString("; ")), identity)
    assertEquals(SemanticContext.read(json), Right(c))
    assert(json.getBytes("UTF-8").length <= SemanticContextLimits.Default.maxBytes)
  }

  test("each hit carries its key, index, subjects, window, textRef, model, template and evidence") {
    val l = loaded()
    val c = context(l)
    c.hits.foreach { h =>
      val s = l.summaries(h.vectorKey)
      assertEquals(h.vectorKey, s"${Fixtures.Run}/${s.summaryId}")
      assertEquals(h.summaryId, s.summaryId)
      assertEquals(h.subjectIds, s.subjectIds)
      assertEquals(h.window, s.window.map(_.label))
      assertEquals(h.kind, s.kind)
      assertEquals(h.embeddingModel, EmbeddingModels.LocalHashId)
      val doc = SemanticDocuments.fetch(l.objects, h.textRef).fold(e => fail(e), identity)
      assertEquals(doc.document.textHash, h.textHash)
      assertEquals(
        (doc.document.templateId, doc.document.templateVersion),
        (h.templateId, h.templateVersion)
      )
      assert(doc.document.text.startsWith(h.excerpt.stripSuffix("...")))
      assertEquals(
        Right(h.evidenceId),
        StableIds.evidenceId(
          EvidenceType.PROFILE_SUMMARY,
          SourceType.DERIVED,
          s.summaryId,
          Fixtures.Snapshot,
          h.textHash
        )
      )
      assertEquals(h.sourceEvidenceIds, s.sourceEvidenceIds)
    }
    assertEquals(c.hits.map(_.indexId).toSet, VectorIndexes.ids.toSet)
  }

  test("metric rule: no count, path, component or bridge value appears; each is a fetch pointer") {
    val l = loaded()
    val c = context(l)
    val json = SemanticContext.write(c).toOption.get
    val metricValues = all
      .flatMap(_.facts)
      .filter(f => f.valueType == FactValueType.INTEGER || f.valueType == FactValueType.DECIMAL)
      .map(_.value)
      .distinct
      .filter(_.length >= 4) // distinctive values; "6" also matches a rank
    assert(metricValues.size >= 10)
    metricValues.foreach(v => assert(!wholeToken(json, v), s"metric value $v is in the context"))
    // The excerpt is the embedding text, never the Spark text with metrics (key=value pairs here).
    c.hits.foreach(h => assert(!h.excerpt.contains("="), h.excerpt))
    c.hits.foreach { h =>
      val s = l.summaries(h.vectorKey)
      val metrics = s.facts
        .filter(f => f.valueType == FactValueType.INTEGER || f.valueType == FactValueType.DECIMAL)
        .map(_.key)
      assert(metrics.forall(h.withheldFacts.contains), h.vectorKey)
      assert(h.withheldFacts.forall(k => h.fetchFrom.exists(_.answers.contains(k))), h.vectorKey)
    }
    val r = c.hits.find(_.summaryId == alice.summaryId).get
    val metricsPointer = r.fetchFrom.find(_.table == "researcher-metrics").get
    assertEquals(metricsPointer.store, "dynamodb")
    assertEquals(
      metricsPointer.keys,
      Map("researcherId" -> researcherId("Alice Moreau"), "runKey" -> s"${Fixtures.Run}#2010-2019")
    )
    assert(
      Vector("publicationCount", "componentSize", "coreness").forall(
        metricsPointer.answers.contains
      )
    )
    assert(
      r.fetchFrom.exists(p => p.table == "bridges" && p.answers.contains("sampledBetweenness"))
    )
    assert(r.fetchFrom.exists(p => p.store == "neptune" && p.answers.contains("shortestPath")))
    val p = c.hits.find(_.summaryId == ab.summaryId).get
    assertEquals(p.withheldFacts.filter(_.startsWith("hop1.")).size, 4)
    val pe = p.fetchFrom.find(_.table == "path-evidence").get
    assertEquals(pe.keys, Map("pathId" -> pathId("a-b"), "runKey" -> Fixtures.Run))
    assert(Vector("distance", "status", "hops", "hop1.toName").forall(pe.answers.contains))
    val g = c.hits.find(_.summaryId == gnn.summaryId).get
    assert(g.fetchFrom.exists(x => x.table == "communities" && x.answers.contains("communitySize")))
  }

  test("bounds: maxHits, excerpt length and total bytes; omitted hits are counted") {
    val l = loaded()
    val two = context(l, limits = SemanticContextLimits.Default.copy(maxHits = 2))
    assertEquals((two.hits.size, two.omittedHits), (2, all.size - 2))
    val short = context(l, limits = SemanticContextLimits.Default.copy(maxExcerptChars = 40))
    short.hits.foreach(h => assert(h.excerpt.length <= 40, h.excerpt))
    assert(short.hits.exists(h => h.excerptTruncated && h.excerpt.endsWith("...")))
    val small = context(l, limits = SemanticContextLimits.Default.copy(maxBytes = 2048))
    assert(small.hits.size < all.size)
    assertEquals(small.hits.size + small.omittedHits, all.size)
    assert(SemanticContext.write(small).toOption.get.getBytes("UTF-8").length <= 2048)
    assert(
      SemanticContextBuilder
        .build("m", Fixtures.Run, Vector.empty, SemanticContextLimits(0, 280, 4096, 1))
        .isLeft
    )
    assert(SemanticContextBuilder.build(" ", Fixtures.Run, Vector.empty).isLeft)
  }

  test("excerpt: whole text when short; else a prefix at a space with ..., never in a pair") {
    assertEquals(SemanticContextBuilder.excerpt("short text", 40), ("short text", false))
    val (e, t) =
      SemanticContextBuilder.excerpt("alpha beta gamma delta epsilon zeta eta theta iota", 40)
    assert(t && e.endsWith("...") && e.length <= 40 && !e.contains("  "), e)
    val (s, _) = SemanticContextBuilder.excerpt("😀" * 40, 41)
    assert(!Character.isHighSurrogate(s.stripSuffix("...").last))
  }

  /** One candidate for `s` as loaded, with optional changes. */
  private def candidate(
      l: TestLoad,
      s: SemanticSummary,
      md: Map[String, MetadataValue] => Map[String, MetadataValue] = identity,
      doc: Either[DocumentFault, SemanticContextDocument] => Either[
        DocumentFault,
        SemanticContextDocument
      ] = identity
  ): Candidate = {
    val key = s"${Fixtures.Run}/${s.summaryId}"
    val indexId = l.route(s).get.id
    val rec = l.index.get(indexId, Vector(key)).toOption.get.head
    val ref = rec.metadata("textRef").asInstanceOf[MetadataValue.Str].value
    Candidate(
      indexId,
      VectorMatch(key, 0.25, md(rec.metadata)),
      doc(SemanticDocuments.get(l.objects, ref))
    )
  }

  private def reasons(c: SemanticContext) = c.rejected.map(_.reason)

  private def build(cs: Candidate*) =
    SemanticContextBuilder
      .build(EmbeddingModels.LocalHashId, Fixtures.Run, cs.toVector)
      .toOption
      .get

  test("admission: the same vector key never silently refers to other text") {
    val l = loaded()
    val otherHash = MetadataValue.Str(Hashing.textHash("some other text"))
    val c = build(candidate(l, alice, _.updated("textHash", otherHash)))
    assertEquals((c.hits.size, reasons(c)), (0, Vector("TEXT_HASH_MISMATCH")))
    // A document of another summary stored at this vector's textRef.
    val chenDoc = SemanticDocuments.get(
      l.objects,
      candidate(l, chen).matched
        .metadata("textRef")
        .asInstanceOf[MetadataValue.Str]
        .value
    )
    val swapped = build(candidate(l, alice, doc = _ => chenDoc))
    assertEquals(reasons(swapped), Vector("KEY_MISMATCH"))
  }

  test("admission: model, document, metadata and template checks") {
    val l = loaded()
    val other = SemanticContextBuilder
      .build("amazon.titan-embed-text-v2:0", Fixtures.Run, Vector(candidate(l, alice)))
      .toOption
      .get
    assertEquals(reasons(other), Vector("MODEL_MISMATCH"))
    assertEquals(
      reasons(build(candidate(l, alice, doc = _ => Left(DocumentFault.Unavailable("not found"))))),
      Vector("DOCUMENT_UNAVAILABLE")
    )
    assertEquals(
      reasons(build(candidate(l, alice, doc = _ => Left(DocumentFault.Invalid("vectorKey X"))))),
      Vector("DOCUMENT_INVALID")
    )
    assertEquals(
      reasons(build(candidate(l, alice, doc = _ => null))),
      Vector("DOCUMENT_UNAVAILABLE")
    )
    assertEquals(reasons(build(candidate(l, alice, _ - "textRef"))), Vector("METADATA_INVALID"))
    // A Phase 7 style document: Spark's own text (it states metrics) under Spark's template.
    val spark = EmbeddingDocument.ofSummary(alice)
    val sparkCandidate = candidate(
      l,
      alice,
      md =>
        md.updated("textHash", MetadataValue.Str(spark.textHash))
          .updated("templateId", MetadataValue.Str(spark.templateId)),
      doc = _.map(d => d.copy(document = spark))
    )
    val rejectedSpark = build(sparkCandidate)
    assertEquals(reasons(rejectedSpark), Vector("TEMPLATE_UNSUPPORTED"))
    assert(!SemanticContext.write(rejectedSpark).toOption.get.contains("7919"))
    // Our template ID over text the template does not produce.
    val forged = EmbeddingDocument.of(
      alice.summaryId,
      "embed-researcher-profile",
      1,
      "Researcher profile: Someone."
    )
    val forgedCandidate = candidate(
      l,
      alice,
      _.updated("textHash", MetadataValue.Str(forged.textHash)),
      doc = _.map(d => d.copy(document = forged))
    )
    assertEquals(reasons(build(forgedCandidate)), Vector("TEMPLATE_MISMATCH"))
    val nan =
      candidate(l, alice).copy(matched = candidate(l, alice).matched.copy(distance = Double.NaN))
    assertEquals(reasons(build(nan)), Vector("METADATA_INVALID"))
  }

  // ---- P8-REPAIR-02 (P8-WO-03 finding 1, adversarial G3h) --------------------------------------

  private def textRefOf(l: TestLoad, s: SemanticSummary): String =
    candidate(l, s).matched.metadata("textRef").asInstanceOf[MetadataValue.Str].value

  private def objectKeyOf(ref: String): ObjectKey = {
    val rest = ref.stripPrefix("s3://")
    ObjectKey.of(rest.takeWhile(_ != '/'), rest.dropWhile(_ != '/').drop(1)).toOption.get
  }

  /** Alice's verdict through the real `SemanticRetriever`: the rejection reasons of her vector. */
  private def aliceVerdict(l: TestLoad): Vector[(String, String)] = {
    val c = retriever(l)
      .retrieveInRun(
        "Alice Moreau",
        Fixtures.Run,
        Vector(VectorIndexes.ResearcherProfile),
        10,
        Some(MetadataFilter.Eq("researcherId", MetadataValue.Str(researcherId("Alice Moreau"))))
      )
      .fold(e => fail(e), identity)
    assertEquals(c.hits.map(_.summaryId).filter(_ == alice.summaryId), Vector.empty)
    c.rejected.map(r => (r.reason, r.detail))
  }

  /** Replaces the bytes of Alice's stored document (a corrupted store). */
  private def corrupt(l: TestLoad, content: String): Unit =
    l.objects.overwrite(objectKeyOf(textRefOf(l, alice)), content.getBytes("UTF-8"))

  /** Points Alice's vector metadata at another `textRef`. */
  private def redirect(l: TestLoad, ref: String): Unit = {
    val key = s"${Fixtures.Run}/${alice.summaryId}"
    val rec = l.index.get(VectorIndexes.ResearcherProfile, Vector(key)).toOption.get.head
    l.index
      .putBatch(
        VectorIndexes.ResearcherProfile,
        Vector(rec.copy(metadata = rec.metadata.updated("textRef", MetadataValue.Str(ref))))
      )
      .fold(e => fail(e.message), identity)
  }

  test(
    "admission: a document that is read but breaks a rule is DOCUMENT_INVALID, not UNAVAILABLE"
  ) {
    val l = loaded()
    val stored = new String(
      l.objects.get(objectKeyOf(textRefOf(l, alice))).toOption.get.bytes,
      "UTF-8"
    )
    val key = s"${Fixtures.Run}/${alice.summaryId}"
    val field = "\"vectorKey\":\"" + key + "\""
    assert(stored.contains(field), stored.take(200))
    // valid JSON of the right shape whose vectorKey is not a <run>/<summary> key
    corrupt(l, stored.replace(field, "\"vectorKey\":\"not-a-run/" + alice.summaryId + "\""))
    val got = aliceVerdict(l)
    assertEquals(got.map(_._1), Vector("DOCUMENT_INVALID"), got.toString)
    assert(got.head._2.contains("vectorKey"), got.toString)
  }

  test("admission: bytes that are not a semantic-context-v1 document are DOCUMENT_INVALID") {
    val summaryLine = Contracts.write(alice).toOption.get
    Vector("not json", "{}", "[]", summaryLine, "").foreach { bad =>
      val l = loaded()
      corrupt(l, bad)
      assertEquals(aliceVerdict(l).map(_._1), Vector("DOCUMENT_INVALID"), bad.take(40))
    }
  }

  test("SemanticDocuments.get: Unavailable when not read, Invalid when read but not a document") {
    val l = loaded()
    val ref = textRefOf(l, alice)
    assert(SemanticDocuments.get(l.objects, ref).isRight)
    def fault(r: String) = SemanticDocuments.get(l.objects, r).left.toOption
    assert(fault("s3://t-rag/none.json").exists(_.isInstanceOf[DocumentFault.Unavailable]))
    assert(fault("https://example.org/x").exists(_.isInstanceOf[DocumentFault.Unavailable]))
    assert(fault("s3:///no-bucket").exists(_.isInstanceOf[DocumentFault.Unavailable]))
    assertEquals(fault("s3://t-rag/none.json").map(_.reason), Some("DOCUMENT_UNAVAILABLE"))
    corrupt(l, "not json")
    assert(fault(ref).exists(_.isInstanceOf[DocumentFault.Invalid]), fault(ref).toString)
    assertEquals(fault(ref).map(_.reason), Some("DOCUMENT_INVALID"))
    // fetch keeps the detail-only form
    assertEquals(SemanticDocuments.fetch(l.objects, ref).left.toOption, fault(ref).map(_.detail))
  }

  test("admission: a missing object or a non-S3 textRef is DOCUMENT_UNAVAILABLE") {
    val missing = loaded()
    redirect(missing, "s3://t-rag/semantic-context/none.json")
    val m = aliceVerdict(missing)
    assertEquals(m.map(_._1), Vector("DOCUMENT_UNAVAILABLE"), m.toString)
    val nonS3 = loaded()
    redirect(nonS3, "https://example.org/doc.json")
    val n = aliceVerdict(nonS3)
    assertEquals(n.map(_._1), Vector("DOCUMENT_UNAVAILABLE"), n.toString)
    assert(n.head._2.contains("s3://"), n.toString)
  }

  test("ordering is by distance, then index, then key; a repeated vector is kept once") {
    val l = loaded()
    val a = candidate(l, alice).copy(matched = candidate(l, alice).matched.copy(distance = 0.5))
    val b = candidate(l, chen).copy(matched = candidate(l, chen).matched.copy(distance = 0.1))
    val c = build(a, b, a)
    assertEquals(c.hits.map(_.summaryId), Vector(chen.summaryId, alice.summaryId))
    assertEquals(build(b, a).hits, c.hits)
  }

  test("the validator refuses a tampered context") {
    val c = context(loaded())
    def bad(x: SemanticContext) = assert(SemanticContext.write(x).isLeft)
    bad(c.copy(rule = "anything goes"))
    bad(c.copy(authority = "AUTHORITATIVE"))
    bad(c.copy(schemaVersion = "rag-semantic-context-v1"))
    bad(c.copy(hits = c.hits.map(h => h.copy(excerpt = "x" * 1001))))
    bad(c.copy(hits = c.hits.reverse))
    bad(c.copy(hits = c.hits.map(h => h.copy(fetchFrom = Vector.empty))))
    bad(
      c.copy(hits = c.hits.map(h => h.copy(withheldFacts = h.withheldFacts :+ "unansweredCount")))
    )
    bad(c.copy(hits = c.hits.map(h => h.copy(evidenceId = h.summaryId))))
    bad(c.copy(hits = c.hits.map(h => h.copy(embeddingModel = "other"))))
  }
}
