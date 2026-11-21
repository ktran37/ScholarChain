package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P8-WO-01: manifest-driven embedding batches in the RunLedger, embedding reuse by text hash,
  * model and dimension, the authoritative document at `textRef`, and the README Phase 8 gate items
  * "the same vector key cannot silently refer to different text" and "the embedding model version
  * is stored". All over the in-memory fakes; stand-in renderer and embedder (not rag's).
  */
class VectorBatchSpec extends FunSuite {

  private val key =
    ObjectKey.of("test-graph", "jsonl/semantic-summaries/part-00000.jsonl").toOption.get

  private def linesOf(texts: Vector[String]): Vector[JsonLine] = {
    val b = bytes(texts.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    texts.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }
  private lazy val sampleTexts: Vector[String] = jsonl("semantic-summaries").split("\n").toVector
  private def sampleLines: Vector[JsonLine] = linesOf(sampleTexts)
  private lazy val sampleSummaries: Vector[SemanticSummary] =
    sampleTexts.map(t => Contracts.read[SemanticSummary](t).toOption.get)
  private lazy val distinctTexts: Int = sampleSummaries.map(_.provenance.textHash.get).distinct.size

  private val physicalNames =
    Specs.map(s => s.id -> VectorIndexes.physicalName(s.id, IndexNames).toOption.get).toMap

  private def ledgerOf(f: Fakes) =
    new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => Now,
      RetryPolicy.Default,
      new RecordingSleeper
    )

  private def prepared(
      lines: Vector[JsonLine],
      runId: String,
      s: LoadSettings,
      renderer: Option[DocumentRenderer]
  ) = VectorLoad.prepare(lines, Specs, physicalNames, s, runId, renderer)

  private def ingest(
      f: Fakes,
      runId: String,
      embedder: Embedder,
      s: LoadSettings = settings(),
      renderer: Option[DocumentRenderer] = None,
      lines: Vector[JsonLine] = sampleLines,
      hold: () => Boolean = () => true
  ): VectorBatches.IngestResult =
    VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledgerOf(f),
      runId,
      prepared(lines, runId, s, renderer),
      embedder,
      s,
      new RecordingSleeper,
      hold
    )

  private def planOf(
      runId: String,
      s: LoadSettings = settings(),
      renderer: Option[DocumentRenderer] = None,
      model: String = EmbeddingModel
  ) = VectorBatches.plan(
    prepared(sampleLines, runId, s, renderer),
    s.vectorBatchSize,
    model,
    Dimension
  )

  private def batchesOf(f: Fakes, runId: String, plan: Vector[VectorBatches.Batch]) =
    plan.map(b => ledgerOf(f).getBatch(runId, b.id).toOption.flatten)

  private def readyTexts(b: VectorBatches.Batch): Vector[String] =
    b.lines.collect { case (_, LineOutcome.Ready(u)) => u.document.text }

  /** Positions of the batches holding any of `texts` (a text may repeat across batches). */
  private def holding(p: Vector[VectorBatches.Batch], texts: Set[String]): Vector[Int] =
    p.indices.toVector.filter(i => readyTexts(p(i)).exists(texts.contains))

  private def allVectors(f: Fakes): Vector[VectorRecord] =
    physicalNames.values.toVector.sorted.flatMap(f.vectors.vectors)

  /** An embedder that fails with `error` for the texts `failing` selects, else answers like
    * `HashEmbedder`; counts every call.
    */
  private final class FailFor(failing: String => Boolean, error: EmbedError) extends Embedder {
    var calls = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(t: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      if (failing(t)) Left(error) else HashEmbedder.embed(t)
    }
  }

  private val OtherRun = "run-00000000000000000000000000000002"
  private val ThirdRun = "run-00000000000000000000000000000003"

  // ---- the plan --------------------------------------------------------------------------------

  test("plan: stable batch IDs, slices of vectorBatchSize lines in manifest order") {
    val p = planOf(RunId)
    assertEquals(p.map(_.members), Vector.fill(7)(50) :+ 18, "368 lines in batches of 50")
    assertEquals(planOf(RunId).map(_.id), p.map(_.id), "the same input gives the same IDs")
    assert(p.forall(_.id.matches("^vb-[0-9]{5}-[0-9a-f]{16}$")), p.map(_.id))
    assertEquals(p.map(_.position), (0 until 8).toVector)
    assertEquals(p.flatMap(_.lines.map(_._1.number)), (1L to 368L).toVector, "line order kept")
    assert(p.forall(b => b.id.endsWith(b.contentHash.stripPrefix("sha256:").take(16))))
    val other = planOf(RunId, settings().copy(vectorBatchSize = 100))
    assertEquals(other.map(_.members), Vector(100, 100, 100, 68))
    // another renderer version or another model is other content: every batch ID changes
    val rendered = planOf(RunId, renderer = Some(new StandInRenderer(1)))
    val rendered2 = planOf(RunId, renderer = Some(new StandInRenderer(2)))
    assert(rendered.map(_.id).intersect(p.map(_.id)).isEmpty)
    assert(rendered2.map(_.id).intersect(rendered.map(_.id)).isEmpty)
    assert(planOf(RunId, model = "other-model").map(_.id).intersect(p.map(_.id)).isEmpty)
  }

  test("settings: batch size and total per load are bounded and validated") {
    def at(s: LoadSettings) = LoadSettings.check(s).left.map(r => (r.code, r.at))
    val ok = settings()
    assertEquals((ok.vectorBatchSize, ok.maxVectorsPerLoad), (50, 10000), "the defaults")
    assertEquals(at(ok).map(_ => ()), Right(()))
    Vector(0, ServiceLimits.VectorsPerPut + 1).foreach(n =>
      assertEquals(
        at(ok.copy(vectorBatchSize = n)),
        Left((RefusalCode.CONFIGURATION, "vectorBatchSize"))
      )
    )
    Vector(49, LoadSettings.MaxVectorsPerLoadLimit + 1).foreach(n =>
      assertEquals(
        at(ok.copy(maxVectorsPerLoad = n)),
        Left((RefusalCode.CONFIGURATION, "maxVectorsPerLoad"))
      )
    )
    // the default bound: 268 retried calls x (1,500 ms waits + 200 ms latency) + 30 s margin
    // (P15-WO-04 adds one batched embedder request per embedBatchSize texts: 267 + 1) for the
    // deployed model; one text per request (a model with unknown limits, as this test model;
    // P15-WO-04a) keeps the storage-loader/10 bound of 267 calls
    assertEquals(LoadSettings.retriedCallsPerVectorBatch(50, 50), 268L)
    assertEquals(LoadSettings.retriedCallsPerVectorBatch(50, 1), 267L)
    assertEquals(LoadSettings.retriedCallsPerVectorBatch(50, 7), 275L)
    assertEquals(
      LoadSettings.vectorBatchGapMillis(ok.copy(embeddingModel = "voyage-4-lite")),
      485600L
    )
    assertEquals(LoadSettings.vectorBatchGapMillis(ok), 483900L)
    // 500 summaries per batch do not fit a 900 s lease, but fit a 4,500 s one
    val wide = ok.copy(vectorBatchSize = 500)
    assertEquals(at(wide), Left((RefusalCode.CONFIGURATION, "vectorBatchSize")))
    assertEquals(at(wide.copy(leaseSeconds = 4500)).map(_ => ()), Right(()))
  }

  // ---- RunLedger batch state ---------------------------------------------------------------------

  test("RunLedger: each batch records status, attempts, retries and failure reasons") {
    val f = fakes()
    val p = planOf(RunId)
    // batch 1 (lines 51..100): its texts throttle on every attempt
    val failing = readyTexts(p(1)).toSet
    val bad = holding(p, failing)
    assert(bad.contains(1), bad)
    val throttled = new FailFor(failing.contains, EmbedError.Transient("ThrottlingException"))
    val r1 = ingest(f, RunId, throttled)
    assertEquals(
      (r1.counters.completed, r1.counters.failed, r1.counters.left),
      (8 - bad.size, bad.size, 0)
    )
    val after1 = batchesOf(f, RunId, p)
    assert(after1.forall(_.isDefined))
    val retriesPerText = RetryPolicy.Default.maxAttempts - 1L
    bad.foreach { i =>
      val b = after1(i).get
      val texts = readyTexts(p(i))
      val distinctFailing = texts.filter(failing.contains).distinct.size.toLong
      assertEquals(
        (b.status, b.attempts, b.retries, b.version, b.members),
        (RunLedger.Failed, 1L, distinctFailing * retriesPerText, 2L, p(i).members.toLong),
        s"batch $i"
      )
      assertEquals(b.failureReasons, s"EMBEDDING_FAILED=${texts.count(failing.contains)}")
    }
    val good = p.indices.toVector.filterNot(bad.contains)
    good.foreach { i =>
      val b = after1(i).get
      assertEquals(
        (b.status, b.attempts, b.retries, b.version, b.failureReasons),
        (RunLedger.Completed, 1L, 0L, 2L, ""),
        s"batch $i"
      )
    }
    // the next pass: the FAILED batches are retried (attempt 2) and complete; the others are not
    // touched (same version)
    val r2 = ingest(f, RunId, HashEmbedder)
    assertEquals(
      (r2.counters.completed, r2.counters.skipped, r2.counters.failed),
      (bad.size, 8 - bad.size, 0)
    )
    val after2 = batchesOf(f, RunId, p)
    bad.foreach { i =>
      assertEquals(
        after2(i).map(b => (b.status, b.attempts, b.retries, b.version, b.failureReasons)),
        Some((RunLedger.Completed, 2L, after1(i).get.retries, 4L, "")),
        s"batch $i"
      )
    }
    assertEquals(good.map(after2), good.map(after1))
  }

  test("RunLedger: batch writes are conditional; a COMPLETED batch is terminal") {
    val f = fakes()
    ingest(f, RunId, HashEmbedder)
    val l = ledgerOf(f)
    val b0 = planOf(RunId).head
    val done = l.getBatch(RunId, b0.id).toOption.flatten.get
    assertEquals(done.status, RunLedger.Completed)
    assert(l.putBatch(Some(done), done.copy(status = RunLedger.Failed)).isLeft, "terminal")
    // a stale prior state (another writer moved the batch) is refused by IfVersion
    val f2 = fakes()
    val l2 = ledgerOf(f2)
    val started =
      BatchEntry(RunId, b0.id, RunLedger.Started, 0L, b0.contentHash, 1L, 0L, b0.members.toLong)
    val v1 = l2.putBatch(None, started).toOption.get
    assert(l2.putBatch(None, started).left.exists(_.isInstanceOf[StorageError.ConditionFailed]))
    val v2 = l2.putBatch(Some(v1), v1.copy(status = RunLedger.Failed)).toOption.get
    assertEquals(v2.version, 2L)
    assert(
      l2.putBatch(Some(v1), v1.copy(status = RunLedger.Failed))
        .left
        .exists(_.isInstanceOf[StorageError.ConditionFailed]),
      "stale version"
    )
    assert(l2.putBatch(Some(v2), v2.copy(contentHash = Hashing.textHash("other"))).isLeft)
  }

  test("resume skips COMPLETED batches: only the FAILED batch is embedded and written again") {
    val f = fakes()
    val p = planOf(RunId)
    val failing = readyTexts(p(5)).toSet
    val bad = holding(p, failing)
    val down = new FailFor(failing.contains, EmbedError.Unavailable("model not available"))
    val r1 = ingest(f, RunId, down)
    assertEquals(r1.counters.failed, bad.size)
    val stored1 = allVectors(f).size
    val counting = new CountingEmbedder
    val r2 = ingest(f, RunId, counting)
    // only the texts that failed are embedded: the COMPLETED batches are skipped, and the other
    // texts of the FAILED batches were embedded and stored for reuse by the first pass
    val retried = failing.size
    assertEquals(counting.calls, retried, "a COMPLETED batch or a stored text was embedded again")
    assertEquals((r2.counters.skipped, r2.counters.completed), (8 - bad.size, bad.size))
    assertEquals(r2.written, (368 - stored1).toLong)
    assertEquals(allVectors(f).size, 368)
    // a third pass: everything COMPLETED, nothing embedded, read or written
    val before = f.mutations
    val r3 = ingest(f, RunId, counting)
    assertEquals((r3.counters.skipped, counting.calls, f.mutations), (8, retried, before))
  }

  test("an unfinished batch (STARTED by a pass that crashed) is retried with the next attempt") {
    val f = fakes()
    val b0 = planOf(RunId).head
    ledgerOf(f).putBatch(
      None,
      BatchEntry(RunId, b0.id, RunLedger.Started, 0L, b0.contentHash, 1L, 3L, b0.members.toLong)
    )
    val r = ingest(f, RunId, HashEmbedder)
    assertEquals((r.counters.completed, r.counters.skipped), (8, 0))
    val b = ledgerOf(f).getBatch(RunId, b0.id).toOption.flatten.get
    assertEquals((b.status, b.attempts, b.retries), (RunLedger.Completed, 2L, 3L))
  }

  test("round 11 N4 in batches: nothing is embedded or written when the lease is lost first") {
    val f = fakes()
    val e = new CountingEmbedder
    val r = ingest(f, RunId, e, hold = () => false)
    assertEquals((e.calls, f.mutations, r.leaseLost, r.counters.left), (0, 0, true, 8))
    assert(!r.complete)
  }

  test(
    "through the loader: a lease lost between batches stops the vectors; nothing more is written"
  ) {
    val f = seeded()
    val ledgerTable = physical(Tables.RunLedger)
    var taken = false
    // Another loader takes the run step over right after the first batch is recorded COMPLETED.
    f.tables.beforePut = (table, item) =>
      if (
        !taken && table == ledgerTable &&
        item.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)) &&
        item.string(Tables.Status).contains(RunLedger.Completed)
      ) {
        taken = true
        f.tables.seed(
          ledgerTable,
          Item(
            Map(
              "runId" -> AttributeValue.S(RunId),
              "step" -> AttributeValue.S(RunLedger.RunStep),
              Tables.Status -> AttributeValue.S(RunLedger.Started),
              Tables.Version -> AttributeValue.num(999),
              Tables.ContentHash -> AttributeValue.S("sha256:" + "0" * 64),
              RunLedger.LeaseOwner -> AttributeValue.S("other-loader"),
              RunLedger.LeaseExpiresAt -> AttributeValue.num(Now.getEpochSecond + 900)
            )
          )
        )
      }
    val e = new CountingEmbedder
    val r = loader(f).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("LEASE_LOST")), r.refusal)
    val first = planOf(RunId).head
    assertEquals(allVectors(f).size, first.members, "only the first batch was written")
    assertEquals(
      e.calls,
      readyTexts(first).distinct.size,
      "nothing embedded after the lease was lost"
    )
    assert(!r.rejectionObjects.exists(_.contains("/S3_VECTORS/")), r.rejectionObjects)
    val batchRows = f.tables
      .items(ledgerTable)
      .filter(_.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)))
    assertEquals(batchRows.size, 1)
    val step = RunLedger.entryStep("S3_VECTORS", "semantic-summaries", "JSON_LINES")
    assertEquals(ledgerItem(f, step), None, "the entry step is not recorded without the lease")
  }

  test("through the loader: the per-load total leaves batches for later passes (DEFERRED)") {
    val f = seeded()
    val s = settings().copy(maxVectorsPerLoad = 100)
    val e = new CountingEmbedder
    val inputs = fullInputs.copy(embedder = Some(e))
    def vec(r: LoadReport) =
      entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    val r1 = loader(f, s).load(location, inputs)
    assertEquals((r1.status, vec(r1).status), (RunStatus.PARTIAL, EntryStatus.DEFERRED))
    val c1 = vec(r1).vectorBatches.get
    assertEquals((c1.planned, c1.completed, c1.left), (8, 2, 6))
    assert(
      vec(r1).detail.contains("left for the next pass (maxVectorsPerLoad 100)"),
      vec(r1).detail
    )
    val step = RunLedger.entryStep("S3_VECTORS", "semantic-summaries", "JSON_LINES")
    assertEquals(ledgerItem(f, step).flatMap(_.string(Tables.Status)), Some(RunLedger.Partial))
    val r2 = loader(f, s).load(location, inputs)
    val r3 = loader(f, s).load(location, inputs)
    val r4 = loader(f, s).load(location, inputs)
    assertEquals(
      Vector(r2, r3, r4).map(r => vec(r).vectorBatches.map(c => (c.skipped, c.completed, c.left))),
      Vector(Some((2, 2, 4)), Some((4, 2, 2)), Some((6, 2, 0)))
    )
    assertEquals((r4.status, vec(r4).status), (RunStatus.COMPLETED, EntryStatus.LOADED))
    assertEquals(e.calls, distinctTexts, "every distinct text embedded exactly once over 4 passes")
    assertEquals(allVectors(f).size, 368)
  }

  // ---- embedding reuse (item 5) ------------------------------------------------------------------

  test(
    "unchanged text is not re-embedded: a later run reuses the embedding (text hash, model, dimension)"
  ) {
    val f = fakes()
    val a = new CountingEmbedder
    val ra = ingest(f, RunId, a)
    // within one run a text repeated in a later batch is already stored: reused, not embedded
    val perBatch = planOf(RunId).map(b => readyTexts(b).distinct.size).sum
    assertEquals(
      (a.calls, ra.counters.embedded, ra.counters.reused),
      (distinctTexts, distinctTexts.toLong, (perBatch - distinctTexts).toLong)
    )
    assertEquals(ra.counters.cacheWritten, distinctTexts.toLong)
    val b = new CountingEmbedder
    val rb = ingest(f, OtherRun, b)
    assertEquals(b.calls, 0, "the second run called the embedder")
    // one reuse per distinct text per batch (a text repeated within one batch is looked up once)
    assertEquals(
      (rb.counters.reused, rb.counters.cacheWritten, rb.written),
      (perBatch.toLong, 0L, 368L)
    )
    // the other run's vectors carry the same data as the first run's, under their own keys
    val byKey = allVectors(f).map(v => v.key -> v).toMap
    sampleSummaries.foreach { s =>
      assertEquals(
        byKey(s"$OtherRun/${s.summaryId}").data,
        byKey(s"$RunId/${s.summaryId}").data
      )
    }
    // another model is not reused
    val other = settings().copy(embeddingModel = "test-embedding-model-v2")
    val counted = new WideHashEmbedder("test-embedding-model-v2", Dimension)
    val rc = ingest(f, ThirdRun, counted, other)
    // every distinct text embedded again for the other model; only the within-run repeats reused
    assertEquals(
      (counted.calls, rc.counters.reused),
      (distinctTexts, (perBatch - distinctTexts).toLong)
    )
  }

  test("the stored embedding: one create-only object per text and model, with its provenance") {
    val f = fakes()
    ingest(f, RunId, HashEmbedder)
    val prefix = s"curated/embeddings/$EmbeddingModel/$Dimension/"
    val keys = f.objects.keys(Storage.curatedBucket, prefix)
    assertEquals(keys.size, distinctTexts)
    val s0 = sampleSummaries.head
    val k = S3Layout
      .embeddingCache(Storage, EmbeddingModel, Dimension, s0.provenance.textHash.get)
      .toOption
      .get
    val o = f.objects.get(k).toOption.get
    assertEquals(o.meta.schemaVersion, Some(EmbeddingCache.Format))
    assertEquals(o.meta.runId, Some(RunId))
    assert(o.meta.sourceRef.exists(_.startsWith("s3://test-rag/semantic-context/")), o.meta)
    assertEquals(o.bytes.length, 4 * Dimension)
    assertEquals(
      EmbeddingCache.decode(o, Dimension),
      Right(HashEmbedder.embed(s0.renderedText).toOption.get)
    )
  }

  test("a corrupted stored embedding is refused (EMBEDDING_CACHE_INVALID), never replaced") {
    val f = fakes()
    val s0 = sampleSummaries.head
    val k = S3Layout
      .embeddingCache(Storage, EmbeddingModel, Dimension, s0.provenance.textHash.get)
      .toOption
      .get
    f.objects.seed(k.bucket, k.key, Array[Byte](1, 2, 3))
    val r = ingest(f, RunId, HashEmbedder)
    val reasons = r.rejected.map(_._2.reason).distinct
    assertEquals(reasons, Vector(RejectReason.EMBEDDING_CACHE_INVALID))
    assertEquals(r.counters.failed, holding(planOf(RunId), Set(s0.renderedText)).size)
    assertEquals(f.objects.bytesOf(k.bucket, k.key).map(_.toVector), Some(Vector[Byte](1, 2, 3)))
    assert(!RejectReason.EMBEDDING_CACHE_INVALID.inputInvalid)
  }

  // ---- gate: the same vector key never silently refers to different text ------------------------

  test("gate: a stored vector with the same key and other text is refused, never replaced") {
    val f = fakes()
    val c = VectorLoad
      .build(
        sampleLines.take(1),
        Specs,
        physicalNames,
        settings(),
        RunId,
        HashEmbedder,
        new RecordingSleeper
      )
      .candidates
      .head
    val stale = c.record.copy(metadata =
      c.record.metadata.updated("textHash", MetadataValue.Str(Hashing.textHash("other text")))
    )
    f.vectors.seed(c.physicalIndex, stale)
    val w =
      VectorLoad.write(f.objects, f.vectors, Vector(c), RunId, settings(), new RecordingSleeper)
    assertEquals(w.rejected.map(_.reason), Vector(RejectReason.EXISTING_VECTOR_CONFLICT))
    assert(w.rejected.head.detail.contains("different text: textHash"), w.rejected.head.detail)
    assertEquals(f.vectors.vectors(c.physicalIndex), Vector(stale), "not replaced")
    assertEquals(f.objects.mutations, 0, "no document written for a refused key")
    // another model under the same key: named as such
    val model = c.record.metadata.updated("embeddingModel", MetadataValue.Str("other-model"))
    val g = fakes()
    g.vectors.seed(c.physicalIndex, c.record.copy(metadata = model))
    val w2 =
      VectorLoad.write(g.objects, g.vectors, Vector(c), RunId, settings(), new RecordingSleeper)
    assert(
      w2.rejected.head.detail.contains("different model: embeddingModel"),
      w2.rejected.head.detail
    )
  }

  test("gate: re-rendering a run with another template version is refused key by key") {
    val f = fakes()
    val r1 = ingest(f, RunId, HashEmbedder, renderer = Some(new StandInRenderer(1)))
    assert(r1.complete)
    val vectorsBefore = allVectors(f)
    val docsBefore = f.objects
      .keys(Storage.ragBucket, "semantic-context/")
      .map(k => k -> f.objects.bytesOf(Storage.ragBucket, k).get.toVector)
    val r2 = ingest(f, RunId, HashEmbedder, renderer = Some(new StandInRenderer(2)))
    assertEquals(r2.counters.skipped, 0, "new content gives new batch IDs")
    assertEquals(r2.counters.failed, 8)
    assertEquals(r2.written, 0L)
    val conflicts = r2.rejected.map(_._2)
    assertEquals(conflicts.map(_.reason).distinct, Vector(RejectReason.EXISTING_VECTOR_CONFLICT))
    assert(conflicts.forall(_.detail.contains("different text: textHash")))
    assertEquals(conflicts.size, 368)
    assertEquals(allVectors(f), vectorsBefore)
    // a new template version with the SAME wording is refused too (templateVersion differs)
    val sameWording = new Renderer(s => stand.render(s).map(d => d.copy(templateVersion = 3)))
    val r3 = ingest(f, RunId, HashEmbedder, renderer = Some(sameWording))
    assertEquals(r3.written, 0L)
    assert(r3.rejected.forall(x => x._2.detail.contains("templateVersion")), r3.rejected.head)
    assertEquals(allVectors(f), vectorsBefore)
    assertEquals(
      f.objects
        .keys(Storage.ragBucket, "semantic-context/")
        .map(k => k -> f.objects.bytesOf(Storage.ragBucket, k).get.toVector),
      docsBefore
    )
  }

  // P8-REPAIR-03 (P8-WO-03 observation G1b): GetVectors and the metadata comparison run before the
  // embedder and before any reuse object is written, so a key that will be refused costs no call.
  test(
    "G1b: conflicts are found before embedding: a changed renderer over stored keys makes no embedder call and stores no reuse object for a refused key"
  ) {
    val f = fakes()
    val v1 = new StandInRenderer(1)
    val p = planOf(RunId, renderer = Some(v1))
    // pass 1: batch 5's texts are unavailable, so its keys stay absent (the run is PARTIAL)
    val failing = readyTexts(p(5)).toSet
    val down = new FailFor(failing.contains, EmbedError.Unavailable("model not available"))
    val r1 = ingest(f, RunId, down, renderer = Some(v1))
    assert(r1.counters.failed > 0, r1.counters)
    val storedBefore = allVectors(f)
    val storedKeys = storedBefore.map(_.key).toSet
    val cachePrefix = s"curated/embeddings/$EmbeddingModel/$Dimension/"
    val cache1 = f.objects.keys(Storage.curatedBucket, cachePrefix).toSet
    // pass 2 with another template version: every stored key conflicts, the absent ones load
    val v2 = new StandInRenderer(2)
    val units = prepared(sampleLines, RunId, settings(), Some(v2)).collect {
      case (_, LineOutcome.Ready(u)) => u
    }
    val absent = units.filterNot(u => storedKeys.contains(u.vectorKey))
    assert(absent.nonEmpty && absent.size < units.size, (absent.size, units.size))
    val e2 = new CountingEmbedder
    val r2 = ingest(f, RunId, e2, renderer = Some(v2))
    val conflicts =
      r2.rejected.map(_._2).filter(_.reason == RejectReason.EXISTING_VECTOR_CONFLICT)
    assertEquals(conflicts.flatMap(_.key).toSet, storedKeys, "refusal semantics unchanged")
    assert(conflicts.forall(_.detail.contains("different text: textHash")), conflicts.head.detail)
    assertEquals(r2.written, absent.size.toLong)
    // only the texts of the absent keys were embedded and stored for reuse
    val absentTexts = absent.map(_.document.textHash).distinct
    assertEquals(e2.calls, absentTexts.size, "embedder calls made for keys that are refused")
    assertEquals(r2.counters.cacheWritten, absentTexts.size.toLong)
    val expected = absentTexts
      .map(h => S3Layout.embeddingCache(Storage, EmbeddingModel, Dimension, h).toOption.get.key)
      .toSet
    assertEquals(f.objects.keys(Storage.curatedBucket, cachePrefix).toSet -- cache1, expected)
    // the stored vectors are untouched
    assertEquals(allVectors(f).filter(v => storedKeys.contains(v.key)), storedBefore)
  }

  test("G1b: a GetVectors failure is found before embedding: READ_FAILED, no embedder call") {
    val f = fakes()
    f.vectors.permanentNext("get", 100)
    val e = new CountingEmbedder
    val r = ingest(f, RunId, e, lines = sampleLines.take(10))
    assertEquals(r.rejected.map(_._2.reason).distinct, Vector(RejectReason.READ_FAILED))
    assertEquals(r.rejected.size, 10)
    assertEquals((e.calls, r.counters.cacheWritten), (0, 0L))
  }

  // ---- the document at textRef and the model version (items 3, 4) -------------------------------

  test("textRef resolves to the stored document (semantic-context-v1) with the embedded text") {
    val f = seeded()
    val renderer = new StandInRenderer(1)
    val r = loader(f).load(location, fullInputs.copy(renderer = Some(renderer)))
    assertEquals(r.status, RunStatus.COMPLETED)
    val byId = sampleSummaries.map(s => s.summaryId -> s).toMap
    val vs = allVectors(f)
    assertEquals(vs.size, 368)
    vs.foreach { v =>
      val MetadataValue.Str(ref) = v.metadata("textRef"): @unchecked
      val k =
        ObjectKey.of(Storage.ragBucket, ref.stripPrefix(s"s3://${Storage.ragBucket}/")).toOption.get
      val o = f.objects.get(k).fold(e => fail(e.message), identity)
      val d =
        SemanticContextDocument.read(text(o.bytes)).fold(vs => fail(vs.mkString("; ")), identity)
      assertEquals(d.vectorKey, v.key)
      assertEquals(
        d.summary,
        byId(d.summary.summaryId),
        "the summary with its facts and provenance"
      )
      assertEquals(Right(d.document), renderer.render(d.summary))
      assertEquals(v.metadata("textHash"), MetadataValue.Str(Hashing.textHash(d.document.text)))
      assertEquals(
        v.metadata("schemaVersion"),
        MetadataValue.Str(SemanticContextDocument.SchemaVersion)
      )
      assertEquals(o.meta.schemaVersion, Some(SemanticContextDocument.SchemaVersion))
      assertEquals(v.metadata("templateId"), MetadataValue.Str("stand-in-template"))
      assertEquals(v.metadata("templateVersion"), MetadataValue.Num(1))
      // the embedding is the embedding of the rendered text, not of the Spark text
      assertEquals(v.data, HashEmbedder.embed(d.document.text).toOption.get)
      assert(!v.metadata.values.toVector.contains(MetadataValue.Str(d.document.text)))
    }
  }

  test("without a renderer textRef names the summary line (semantic-summary-v1), as in Phase 7") {
    val f = seeded()
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
    allVectors(f).foreach { v =>
      assertEquals(v.metadata("schemaVersion"), MetadataValue.Str("semantic-summary-v1"))
      val MetadataValue.Str(ref) = v.metadata("textRef"): @unchecked
      val stored = text(f.objects.bytesOf(Storage.ragBucket, ref.stripPrefix("s3://test-rag/")).get)
      val s = Contracts.read[SemanticSummary](stored).toOption.get
      assertEquals(v.metadata("textHash"), MetadataValue.Str(s.provenance.textHash.get))
      assertEquals(v.metadata("templateId"), MetadataValue.Str(s.templateId))
    }
  }

  test("the embedding model version is stored on every vector, with source and template") {
    val f = seeded()
    loader(f).load(location, fullInputs.copy(renderer = Some(new StandInRenderer(1))))
    val vs = allVectors(f)
    assertEquals(vs.size, 368)
    vs.foreach { v =>
      assertEquals(v.metadata("embeddingModel"), MetadataValue.Str(EmbeddingModel))
      assertEquals(v.metadata("sourceDataset"), MetadataValue.Str("derived"))
      assertEquals(v.metadata("sourceVersion"), MetadataValue.Str(Snapshot))
      assertEquals(v.metadata("runId"), MetadataValue.Str(RunId))
      assert(v.data.size == Dimension)
    }
    // a query can keep to one model and one template version
    val researchers = physicalNames(VectorIndexes.ResearcherProfile)
    val q = f.vectors.query(
      researchers,
      vs.head.data,
      10,
      Some(
        MetadataFilter.And(
          Vector(
            MetadataFilter.Eq("embeddingModel", MetadataValue.Str(EmbeddingModel)),
            MetadataFilter.Eq("templateVersion", MetadataValue.Num(1))
          )
        )
      )
    )
    assert(q.exists(_.nonEmpty), q)
  }

  // ---- renderer errors -------------------------------------------------------------------------

  private final class Renderer(f: SemanticSummary => Either[RenderError, EmbeddingDocument])
      extends DocumentRenderer {
    def render(s: SemanticSummary) = f(s)
  }
  private val stand = new StandInRenderer(1)

  test(
    "renderer: InvalidInput rejects the summary as input; Failed and bad documents keep the batch FAILED"
  ) {
    def vec(r: LoadReport) =
      entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    val noCommunity = new Renderer(s =>
      if (s.kind == SummaryKind.COMMUNITY) Left(RenderError.InvalidInput("no community template"))
      else stand.render(s)
    )
    val f = seeded()
    val r = loader(f).load(location, fullInputs.copy(renderer = Some(noCommunity)))
    assertEquals(
      (vec(r).status, vec(r).rejected, r.status),
      (EntryStatus.LOADED, 66L, RunStatus.COMPLETED)
    )
    val failing = new Renderer(s =>
      if (s.kind == SummaryKind.COLLABORATION_PATH) Left(RenderError.Failed("template crashed"))
      else stand.render(s)
    )
    val g = seeded()
    val r2 = loader(g).load(location, fullInputs.copy(renderer = Some(failing)))
    assertEquals((vec(r2).status, r2.status), (EntryStatus.FAILED, RunStatus.PARTIAL))
    val badHash =
      new Renderer(s => stand.render(s).map(d => d.copy(textHash = Hashing.textHash("x"))))
    val h = seeded()
    val r3 = loader(h).load(location, fullInputs.copy(renderer = Some(badHash)))
    assertEquals((vec(r3).status, vec(r3).rejected), (EntryStatus.FAILED, 368L))
    val throwing = new Renderer(_ => throw new IllegalStateException("boom"))
    val i = seeded()
    val r4 = loader(i).load(location, fullInputs.copy(renderer = Some(throwing)))
    assertEquals(vec(r4).status, EntryStatus.FAILED)
    assertEquals(allVectors(i).size, 0)
    assert(RejectReason.RENDER_INPUT_INVALID.inputInvalid)
    assert(!RejectReason.RENDER_FAILED.inputInvalid && !RejectReason.DOCUMENT_INVALID.inputInvalid)
  }
}
