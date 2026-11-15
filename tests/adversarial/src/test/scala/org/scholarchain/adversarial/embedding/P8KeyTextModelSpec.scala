package org.scholarchain.adversarial.embedding

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.embedding.{
  EmbeddingModels,
  EmbeddingTemplates,
  LocalHashEmbedder,
  TemplateRenderer
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P8Kit.*

/** P8-WO-03 gate properties 1 and 2, end to end (rag renderer and embedder in storage's loader).
  *
  *   1. The same vector key cannot silently refer to different text: a later load with changed text
  *      or a changed template version under the same key is refused, never replaced, and the stored
  *      text is unchanged.
  *   2. The embedding model version is stored on every vector, and a load whose embedder's model or
  *      dimension differs from the configuration is refused.
  */
class P8KeyTextModelSpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private def textOf(s: SemanticSummary): String = TemplateRenderer.render(s).toOption.get.text

  /** Pass 1 of a run where the embedding service is down for the text of the first summary: every
    * other vector is stored, the vector entry FAILED, the run PARTIAL.
    */
  private def partialPass(): (TestKit.Fakes, String, Int) = {
    val f = seeded()
    val victim = textOf(summaries.head)
    val down = counting(t => Option.when(t == victim)(EmbedError.Unavailable("injected: down")))
    val r1 = load(f, down)
    assertEquals((r1.status, vecEntry(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    val sameText = summaries.count(s => textOf(s) == victim)
    assertEquals(vectors(f).size, 368 - sameText)
    (f, victim, sameText)
  }

  /** Every stored vector names a document whose text hash is the vector's, and whose text embeds to
    * exactly the stored vector (the key refers to that text and no other).
    */
  private def everyKeyBindsItsText(f: TestKit.Fakes): Unit =
    vectors(f).foreach { (id, v) =>
      val doc = SemanticContextDocument
        .read(objectAt(f, str(v.metadata, "textRef")))
        .fold(vs => fail(s"${v.key}: ${vs.mkString}"), identity)
      assertEquals(doc.vectorKey, v.key)
      assertEquals(doc.indexId, id)
      assertEquals(doc.document.textHash, str(v.metadata, "textHash"), v.key)
      assertEquals(Hashing.textHash(doc.document.text), doc.document.textHash, v.key)
      assert(local.embed(doc.document.text).toOption.get == v.data, v.key)
    }

  // ---- gate 1 ------------------------------------------------------------------------------------

  test(
    "G1a: a COMPLETED run reloaded with other text or a bumped template version is ALREADY_LOADED; nothing replaced"
  ) {
    val (f, _) = loadedSample()
    val v0 = vectorState(f)
    val d0 = contextObjects(f)
    val m0 = f.mutations
    assertEquals((v0.size, d0.size), (368, 368))
    Vector("revised text" -> revisedText, "bumped version" -> bumpedVersion).foreach { (label, g) =>
      val rr = new CountingRenderer(g)
      val e = counting()
      val again = load(f, e, rr)
      assertEquals(again.status, RunStatus.ALREADY_LOADED, label)
      assertEquals((f.mutations, e.calls, rr.calls), (m0, 0, 0), label)
      assert(vectorState(f) == v0, label)
      assert(contextObjects(f) == d0, label)
    }
    everyKeyBindsItsText(f)
    println(
      provenance(
        "P8KeyTextModelSpec.G1a",
        s"vectors=${v0.size} documents=${d0.size} writes-on-reload=0"
      )
    )
  }

  test(
    "G1b: after a PARTIAL pass, other text under the same keys and template version is refused (EXISTING_VECTOR_CONFLICT), never replaced"
  ) {
    val (f, victim, sameText) = partialPass()
    val stored = vectorState(f)
    val docs = contextObjects(f)
    val e2 = counting()
    val r2 = load(f, e2, new CountingRenderer(revisedText))
    assertEquals((r2.status, vecEntry(r2).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    val conflicts = rejections(f, r2).filter(_.reason == "EXISTING_VECTOR_CONFLICT")
    assertEquals(conflicts.map(_.recordKey.get).toSet, stored.keySet)
    assert(conflicts.forall(_.detail.contains("different text: textHash")), conflicts.head.detail)
    // the stored vectors and their documents are byte for byte what pass 1 wrote
    val now = vectorState(f)
    stored.foreach((k, x) => assert(now(k) == x, k))
    val docsNow = contextObjects(f)
    docs.foreach((k, b) => assert(docsNow(k) == b, k))
    // the keys absent after pass 1 got the revised text (they never held other text)
    val fresh = now.keySet -- stored.keySet
    assertEquals(fresh.size, sameText)
    fresh.foreach { k =>
      val d = SemanticContextDocument.read(objectAt(f, str(now(k)._1, "textRef"))).toOption.get
      assert(d.document.text.endsWith(" Revised."), d.document.text)
    }
    everyKeyBindsItsText(f)
    // P8-REPAIR-03 contract: the conflict check runs before the embedder, so pass 2 embeds only
    // the revised texts of the keys absent after pass 1; a refused key costs no embedder call and
    // leaves no reuse object
    val freshTexts =
      fresh.map(k => revisedText(byId(str(now(k)._1, "summaryId"))).toOption.get.text)
    assertEquals(e2.texts.toSet, freshTexts)
    assertEquals(e2.calls, freshTexts.size)
    val refusedRevised = stored.keySet.map(k =>
      revisedText(byId(str(stored(k)._1, "summaryId"))).toOption.get.textHash
    ) -- freshTexts.map(Hashing.textHash)
    refusedRevised.foreach { h =>
      val k = S3Layout.embeddingCache(TestKit.Storage, Model, Dimension, h).toOption.get
      assertEquals(f.objects.bytesOf(k.bucket, k.key).map(_.length), None, h)
    }
    // pass 3 with the original renderer: those keys now hold the revised text, so they are
    // refused in turn; nothing is replaced in either direction
    val r3 = load(f, counting())
    assertEquals(r3.status, RunStatus.PARTIAL)
    val c3 = rejections(f, r3).filter(_.reason == "EXISTING_VECTOR_CONFLICT")
    assertEquals(c3.map(_.recordKey.get).toSet, fresh)
    assert(vectorState(f) == now)
    everyKeyBindsItsText(f)
    println(
      s"P8-WO-03 OBSERVATION G1b: pass 2 (renderer changed) made ${e2.calls} embedder calls and " +
        s"was refused for ${conflicts.size} keys; the GetVectors conflict check runs before the " +
        s"embedder, so refused keys cost no call (victim text '$victim')"
    )
    println(
      provenance(
        "P8KeyTextModelSpec.G1b",
        s"stored=${stored.size} conflicts=${conflicts.size} fresh=${fresh.size}"
      )
    )
  }

  test(
    "G1c: after a PARTIAL pass, the same text under a bumped template version is refused; the detail names templateVersion"
  ) {
    val (f, _, _) = partialPass()
    val stored = vectorState(f)
    val docs = contextObjects(f)
    val r2 = load(f, counting(), new CountingRenderer(bumpedVersion))
    assertEquals(r2.status, RunStatus.PARTIAL)
    val conflicts = rejections(f, r2).filter(_.reason == "EXISTING_VECTOR_CONFLICT")
    assertEquals(conflicts.map(_.recordKey.get).toSet, stored.keySet)
    assert(conflicts.forall(c => c.detail.contains("templateVersion")), conflicts.head.detail)
    assert(conflicts.forall(c => !c.detail.contains("textHash")), conflicts.head.detail)
    val now = vectorState(f)
    stored.foreach((k, x) => assert(now(k) == x, k))
    val docsNow = contextObjects(f)
    docs.foreach((k, b) => assert(docsNow(k) == b, k))
    stored.foreach((k, x) => assertEquals(num(x._1, "templateVersion"), 1.0, k))
  }

  test(
    "G1d: changed summary text under the same run ID after COMPLETED is refused (RUN_MISMATCH); nothing written"
  ) {
    val (f, _) = loadedSample()
    val v0 = vectorState(f)
    val d0 = contextObjects(f)
    val target = summaries.find(_.kind == SummaryKind.RESEARCHER_PROFILE).get
    val changed = withLines(
      _.map(l =>
        if (read(l).summaryId == target.summaryId) write(renamed(target, "Mallory Changed")) else l
      )
    )
    TestKit.seed(f, changed)
    val e = counting()
    val r = load(f, e)
    assertEquals(r.status, RunStatus.REFUSED, r.toString)
    // a COMPLETED run loaded from another load manifest (the RunLedger binds the manifest hash)
    assertEquals(refusalCode(r), Some("RUN_MISMATCH"), r.refusal)
    assert(r.refusal.get.contains("another load manifest"), r.refusal)
    assertEquals(e.calls, 0)
    assert(vectorState(f) == v0)
    assert(contextObjects(f) == d0)
    // the same change while the run is still PARTIAL: RUN_CONTENT_CHANGED, nothing written
    val (g, _, _) = partialPass()
    val gv = vectorState(g)
    val gd = contextObjects(g)
    TestKit.seed(g, changed)
    val e2 = counting()
    val r2 = load(g, e2)
    assertEquals(r2.status, RunStatus.REFUSED, r2.toString)
    assertEquals(refusalCode(r2), Some("RUN_CONTENT_CHANGED"), r2.refusal)
    assertEquals(e2.calls, 0)
    assert(vectorState(g) == gv)
    assert(contextObjects(g) == gd)
  }

  test(
    "G1e: two lines with one key and other text in one pass: the first is stored, the second rejected (DUPLICATE_VECTOR_KEY)"
  ) {
    val target = summaries.find(_.kind == SummaryKind.RESEARCHER_PROFILE).get
    val other = renamed(target, "Mallory Duplicate")
    val files = withLines(ls => ls :+ write(other))
    val f = seeded(files)
    val r = load(f, local)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val rej = rejections(f, r)
    assertEquals(rej.map(_.reason), Vector("DUPLICATE_VECTOR_KEY"))
    assertEquals(rej.head.recordNumber, 369L)
    val key = VectorLoad.vectorKey(TestKit.RunId, target.summaryId)
    val v = vectorState(f)(key)
    val doc = SemanticContextDocument.read(objectAt(f, str(v._1, "textRef"))).toOption.get
    assertEquals(doc.document.text, textOf(target))
    assert(!doc.document.text.contains("Mallory"))
    everyKeyBindsItsText(f)
  }

  // ---- gate 2 ------------------------------------------------------------------------------------

  test(
    "G2a: every vector stores the embedding model version, rag's template and the format; its embedding is the reuse object of (text, model, dimension)"
  ) {
    val (f, _) = loadedSample()
    val vs = vectors(f)
    assertEquals(vs.size, 368)
    vs.foreach { (_, v) =>
      assertEquals(str(v.metadata, "embeddingModel"), Model, v.key)
      assertEquals(str(v.metadata, "schemaVersion"), SemanticContextDocument.SchemaVersion)
      val t = (str(v.metadata, "templateId"), num(v.metadata, "templateVersion").toInt)
      assert(EmbeddingTemplates.all.exists(x => (x.id, x.version) == t), t.toString)
      val k = S3Layout
        .embeddingCache(TestKit.Storage, Model, Dimension, str(v.metadata, "textHash"))
        .toOption
        .get
      assert(k.key.contains(s"/$Model/$Dimension/"), k.key)
      val o = f.objects.get(k).fold(e => fail(e.message), identity)
      assertEquals(o.meta.schemaVersion, Some(EmbeddingCache.Format))
      assert(EmbeddingCache.decode(o, Dimension).toOption.get == v.data, v.key)
    }
    val distinct = vs.map((_, v) => str(v.metadata, "textHash")).distinct.size
    assertEquals(cacheKeys(f).size, distinct)
    println(
      provenance(
        "P8KeyTextModelSpec.G2a",
        s"vectors=368 distinctTexts=$distinct cacheObjects=${cacheKeys(f).size}"
      )
    )
  }

  private def refusedNothingWritten(
      f: TestKit.Fakes,
      r: LoadReport,
      at: String,
      e: Counting
  ): Unit = {
    assertEquals(r.status, RunStatus.REFUSED, r.toString)
    assertEquals(refusalCode(r), Some(RefusalCode.CONFIGURATION.toString), r.refusal)
    assert(r.refusal.get.contains(at), r.refusal)
    assertEquals(e.calls, 0)
    assertEquals((vectors(f).size, contextKeys(f).size, cacheKeys(f).size), (0, 0, 0))
  }

  test(
    "G2b: an embedder whose model differs from models.embeddingModel is refused; nothing embedded or written"
  ) {
    // another local version, an embedder that claims the Titan ID, and a Titan configuration
    // served by the local embedder
    val cases = Vector(
      (settings, counting(modelId = "local.scholarchain-feature-hash-v2")),
      (settings, counting(modelId = EmbeddingModels.TitanTextV2Id)),
      (settings.copy(embeddingModel = EmbeddingModels.TitanTextV2Id), counting())
    )
    cases.foreach { (s, e) =>
      val f = seeded()
      val r = load(f, e, s = s)
      refusedNothingWritten(f, r, "embeddingModel", e)
      println(s"P8-WO-03 G2b refusal: ${r.refusal.get} (mutations ${f.mutations})")
    }
  }

  test(
    "G2c: an embedder whose dimension differs from s3Vectors.dimension is refused; an index of another dimension is INDEX_MISMATCH"
  ) {
    val f = seeded()
    val e512 = new Counting(LocalHashEmbedder.of(512).toOption.get, Model, (_, _) => None)
    val r = load(f, e512)
    refusedNothingWritten(f, r, "vectorDimension", e512)
    // configuration and embedder agree on 512, the live indexes are 1024
    val g = seeded()
    val r2 = load(g, e512, s = settings.copy(vectorDimension = 512))
    assertEquals(r2.status, RunStatus.REFUSED, r2.toString)
    assertEquals(refusalCode(r2), Some("INDEX_MISMATCH"), r2.refusal)
    assertEquals((e512.calls, vectors(g).size, contextKeys(g).size), (0, 0, 0))
    // rag's own binding refuses the same mismatches
    assert(EmbeddingModels.check(modelSpec, e512).isLeft)
    assert(EmbeddingModels.check(modelSpec, counting(modelId = "local.other")).isLeft)
    assert(EmbeddingModels.check(modelSpec, local).isRight)
  }

  test(
    "G2d: after a PARTIAL pass, another model under the same keys is refused (different model: embeddingModel); its embeddings are never reused across models"
  ) {
    val (f, _, _) = partialPass()
    val stored = vectorState(f)
    val other = "local.scholarchain-feature-hash-v1-shadow"
    val e2 = counting(modelId = other)
    val r2 = load(f, e2, s = settings.copy(embeddingModel = other))
    assertEquals(r2.status, RunStatus.PARTIAL)
    val conflicts = rejections(f, r2).filter(_.reason == "EXISTING_VECTOR_CONFLICT")
    assertEquals(conflicts.map(_.recordKey.get).toSet, stored.keySet)
    assert(
      conflicts.forall(_.detail.contains("different model: embeddingModel")),
      conflicts.head.detail
    )
    val now = vectorState(f)
    stored.foreach((k, x) => assert(now(k) == x, k))
    stored.foreach((k, x) => assertEquals(str(x._1, "embeddingModel"), Model, k))
    // P8-REPAIR-03 contract: refused keys are checked before the embedder, so only the texts of the
    // keys absent after pass 1 are embedded, and only those get a reuse object under the other model
    val absentTexts =
      (now.keySet -- stored.keySet).map(k => textOf(byId(str(now(k)._1, "summaryId"))))
    assertEquals(e2.texts.toSet, absentTexts)
    assertEquals(e2.calls, absentTexts.size)
    val otherCache = cacheKeys(f).filter(_.contains(s"/$other/"))
    assertEquals(
      otherCache.toSet,
      absentTexts.map(t =>
        S3Layout
          .embeddingCache(TestKit.Storage, other, Dimension, Hashing.textHash(t))
          .toOption
          .get
          .key
      )
    )

    // no reuse across models: a second run over the same texts under a third model, after every
    // reuse object of the first model is made unreadable, embeds every distinct text itself and
    // never reads the first model's reuse path (a read would be EMBEDDING_CACHE_INVALID)
    val firstModel = cacheKeys(f).filter(_.contains(s"/$Model/"))
    assertEquals(firstModel.size, summaries.map(textOf).distinct.size - absentTexts.size)
    firstModel.foreach(k => f.objects.seed(TestKit.Storage.curatedBucket, k, Array[Byte](1, 2, 3)))
    val third = "local.scholarchain-feature-hash-v1-third"
    val s3 = settings.copy(embeddingModel = third)
    val otherRun = "run-00000000000000000000000000000004"
    val b = TestKit.bytes(lines().mkString("", "\n", "\n"))
    val file = DataFile(
      "part-00000.jsonl",
      ObjectKey.of(TestKit.Storage.graphBucket, "p8-repair-04/part-00000.jsonl").toOption.get,
      b,
      RunFiles.sha256(b)
    )
    val jl = lines().zipWithIndex.map((l, i) => JsonLine(file, i + 1L, l))
    val ledger = new RunLedger(
      f.tables,
      TestKit.physical(Tables.RunLedger),
      () => TestKit.Now,
      s3.retry,
      new TestKit.RecordingSleeper
    )
    val e3 = counting(modelId = third)
    val ing = VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledger,
      otherRun,
      VectorLoad.prepare(jl, specs, physicalNames, s3, otherRun, Some(TemplateRenderer)),
      e3,
      s3,
      new TestKit.RecordingSleeper,
      () => true
    )
    val distinct = summaries.map(textOf).distinct.size
    // the only reuse is within the third model: a text repeated in a later batch
    val perBatch = summaries.grouped(settings.vectorBatchSize).map(_.map(textOf).distinct.size).sum
    assertEquals(
      (ing.complete, ing.written, ing.counters.reused),
      (true, 368L, (perBatch - distinct).toLong)
    )
    assertEquals(ing.rejected.map(_._2.reason), Vector.empty)
    assertEquals((e3.calls, e3.texts.toSet.size), (distinct, distinct))
    assertEquals(cacheKeys(f).count(_.contains(s"/$third/")), distinct)
  }

  test(
    "G2e: rag's retriever returns only vectors of the query model, even when another model's vectors are identical and tie"
  ) {
    val (f, _) = loadedSample()
    val other = "local.scholarchain-feature-hash-v1-shadow"
    val s2 = settings.copy(embeddingModel = other)
    val otherRun = "run-00000000000000000000000000000002"
    val b = TestKit.bytes(lines().mkString("", "\n", "\n"))
    val file = DataFile(
      "part-00000.jsonl",
      ObjectKey.of(TestKit.Storage.graphBucket, "p8-wo-03/part-00000.jsonl").toOption.get,
      b,
      RunFiles.sha256(b)
    )
    val jl = lines().zipWithIndex.map((l, i) => JsonLine(file, i + 1L, l))
    val ledger = new RunLedger(
      f.tables,
      TestKit.physical(Tables.RunLedger),
      () => TestKit.Now,
      s2.retry,
      new TestKit.RecordingSleeper
    )
    val e2 = counting(modelId = other)
    val ing = VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledger,
      otherRun,
      VectorLoad.prepare(jl, specs, physicalNames, s2, otherRun, Some(TemplateRenderer)),
      e2,
      s2,
      new TestKit.RecordingSleeper,
      () => true
    )
    assertEquals((ing.written, ing.complete), (368L, true))
    assertEquals(vectors(f).size, 736)
    val p = summaries.find(_.kind == SummaryKind.RESEARCHER_PROFILE).get
    val ctx = retriever(f)
      .retrieveInRun(textOf(p), TestKit.RunId, VectorIndexes.ids, 10)
      .fold(e => fail(e), identity)
    assert(ctx.hits.nonEmpty)
    assert(ctx.hits.forall(_.embeddingModel == Model), ctx.hits.map(_.embeddingModel).toString)
    assert(
      ctx.hits.forall(_.vectorKey.startsWith(TestKit.RunId + "/")),
      ctx.hits.map(_.vectorKey).toString
    )
    // the shadow vector of the same summary is at distance 0 too, but never returned
    val raw = nearest(f, VectorIndexes.ResearcherProfile, textOf(p), 2)
    assertEquals(raw.map(_._1.distance.abs < 1e-6), Vector(true, true))
    // a query embedder that is not the configured model is refused before any query
    assert(
      retriever(f, counting(modelId = other))
        .retrieveInRun("x", TestKit.RunId, VectorIndexes.ids, 5)
        .isLeft
    )
    assert(
      retriever(f, LocalHashEmbedder.of(512).toOption.get)
        .retrieveInRun("x", TestKit.RunId, VectorIndexes.ids, 5)
        .isLeft
    )
  }
}
