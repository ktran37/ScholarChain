package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** Vector loading: routing, references-only metadata, duplicate keys, conflicts, batches. */
class VectorLoadSpec extends FunSuite {

  private val key =
    ObjectKey.of("test-graph", "jsonl/semantic-summaries/part-00000.jsonl").toOption.get
  private def lines(take: Int = Int.MaxValue): Vector[JsonLine] = {
    val ls = jsonl("semantic-summaries").split("\n").toVector.take(take)
    val b = bytes(ls.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    ls.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }
  private val physicalNames =
    Specs.map(s => s.id -> VectorIndexes.physicalName(s.id, IndexNames).toOption.get).toMap
  private def build(
      ls: Vector[JsonLine],
      embedder: Embedder = HashEmbedder,
      s: LoadSettings = settings(),
      sleeper: Sleeper = new RecordingSleeper
  ) =
    VectorLoad.build(ls, Specs, physicalNames, s, RunId, embedder, sleeper)

  /** An embedder answering from `f`, counting its calls. */
  private final class Scripted(f: Int => Either[EmbedError, Vector[Float]]) extends Embedder {
    var calls = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(t: String): Either[EmbedError, Vector[Float]] = { calls += 1; f(calls) }
  }
  private val ok = Vector.tabulate(Dimension)(i => (i + 1).toFloat)

  test("routing by summary kind and subject; key is <run>/<summaryId>") {
    val b = build(lines())
    assertEquals(b.rejected, Vector.empty)
    assertEquals(b.candidates.size, 368)
    b.candidates.foreach { c =>
      assertEquals(c.record.key, s"$RunId/${c.summary.summaryId}")
      assertEquals(c.spec.summaryKind, c.summary.kind)
    }
    assert(
      b.candidates
        .filter(_.spec.id == VectorIndexes.PaperAbstract)
        .forall(c => IdFormat.isWorkId(c.summary.subjectIds.head))
    )
  }

  test("metadata: short filter values and references only; the text is never in metadata") {
    val c = build(lines()).candidates
    val profile = c.find(_.spec.id == VectorIndexes.ResearcherProfile).get
    assertEquals(
      profile.record.metadata("researcherId"),
      MetadataValue.Str(profile.summary.subjectIds.head)
    )
    assertEquals(
      profile.record.metadata("windowStart"),
      MetadataValue.Num(profile.summary.window.get.startYear.toDouble)
    )
    assert(profile.record.metadata.contains("communityId"))
    val paper = c.find(_.spec.id == VectorIndexes.PaperAbstract).get
    assert(paper.record.metadata.contains("year"))
    assert(paper.record.metadata.contains("source"))
    val path = c.find(_.spec.id == VectorIndexes.CollaborationPath).get
    assert(
      path.record.metadata("researcherIds").asInstanceOf[MetadataValue.StrList].values.size == 2
    )
    c.foreach { x =>
      assert(!x.record.metadata.values.toVector.contains(MetadataValue.Str(x.summary.renderedText)))
      assertEquals(VectorIndexes.checkMetadata(x.spec, x.record.metadata), Right(()))
      assertEquals(x.textKey.bucket, "test-rag")
      assert(x.textKey.key.startsWith(s"semantic-context/${x.spec.id}/$RunId/"))
    }
  }

  test("long text in a metadata value is refused and recorded as a rejected vector") {
    val ls = lines(1)
    val s = Contracts.read[SemanticSummary](ls.head.text).toOption.get
    // A researcher ID longer than the key bound (a malformed producer would put text there).
    val spec = Specs.find(_.id == VectorIndexes.ResearcherProfile).get
    val meta = VectorLoad
      .metadata(
        spec,
        s,
        RunId,
        key,
        EmbeddingDocument.ofSummary(s),
        EmbeddingModel,
        s.provenance.schemaVersion
      )
      .updated("researcherId", MetadataValue.Str(s.renderedText * 2))
    assert(
      VectorIndexes
        .checkMetadata(spec, meta)
        .left
        .exists(_.isInstanceOf[StorageError.LimitExceeded])
    )
    // Through the loader: a 300-character run-scoped textRef would be long text.
    val longRun = settings().copy(storage = Storage.copy(ragBucket = "r" * 200))
    val b = build(ls, s = longRun)
    assertEquals(b.candidates, Vector.empty)
    assertEquals(b.rejected.map(_.reason), Vector(RejectReason.VECTOR_METADATA_INVALID))
  }

  test("duplicate vector keys: identical summaries fold, different ones reject the later") {
    val ls = lines(3)
    val same = build(ls :+ ls.head.copy(number = 4))
    assertEquals((same.candidates.size, same.identical, same.rejected.size), (3, 1L, 0))
    val s = Contracts.read[SemanticSummary](ls.head.text).toOption.get
    val other = s.copy(provenance = s.provenance.copy(inputPath = "other tables"))
    val otherLine = ls.head.copy(number = 4, text = Contracts.write(other).toOption.get)
    val diff = build(ls :+ otherLine)
    assertEquals(diff.candidates.size, 3)
    assertEquals(
      diff.rejected.map(r => (r.line.number, r.reason)),
      Vector((4L, RejectReason.DUPLICATE_VECTOR_KEY))
    )
  }

  test("an embedding of the wrong size, with a NaN, or all zeros is rejected (not invalid input)") {
    val ls = lines(2)
    Vector(Vector.fill(3)(1f), Vector.fill(Dimension)(Float.NaN), Vector.fill(Dimension)(0f))
      .foreach { v =>
        val reasons = build(ls, new Scripted(_ => Right(v))).rejected.map(_.reason).distinct
        assertEquals(reasons, Vector(RejectReason.EMBEDDING_INVALID))
        assert(!reasons.head.inputInvalid)
      }
  }

  // ---- review round 8 finding 5: a retryable error type for the embedder -----------------------

  test("a transient embedder error is retried with backoff and then succeeds") {
    val e = new Scripted(n =>
      if (n <= 2) Left(EmbedError.Transient("ThrottlingException")) else Right(ok)
    )
    val s = new RecordingSleeper
    val b = build(lines(1), e, sleeper = s)
    assertEquals(b.rejected, Vector.empty)
    assertEquals(b.candidates.size, 1)
    assertEquals((e.calls, b.embedRetries, s.slept), (3, 2, Vector(100L, 200L)))
  }

  test("embedder failures are EMBEDDING_FAILED (entry stays open); invalid input is input") {
    val always = new Scripted(_ => Left(EmbedError.Transient("ThrottlingException")))
    val b1 = build(lines(1), always)
    assertEquals(b1.rejected.map(_.reason), Vector(RejectReason.EMBEDDING_FAILED))
    assertEquals(always.calls, RetryPolicy.Default.maxAttempts)
    val down = new Scripted(_ => Left(EmbedError.Unavailable("model not available")))
    val b2 = build(lines(1), down)
    assertEquals(b2.rejected.map(_.reason), Vector(RejectReason.EMBEDDING_FAILED))
    assertEquals(down.calls, 1, "a permanent failure is not retried")
    val bad = new Scripted(_ => Left(EmbedError.InvalidInput("text too long for the model")))
    assertEquals(
      build(lines(1), bad).rejected.map(_.reason),
      Vector(RejectReason.EMBEDDING_INPUT_INVALID)
    )
    assert(!RejectReason.EMBEDDING_FAILED.inputInvalid)
    assert(RejectReason.EMBEDDING_INPUT_INVALID.inputInvalid)
  }

  test(
    "through the loader: an embedding service failure keeps the vectors FAILED and the run PARTIAL"
  ) {
    val f = seeded()
    val down = new Scripted(_ => Left(EmbedError.Unavailable("model not available")))
    val r = loader(f).load(location, fullInputs.copy(embedder = Some(down)))
    val v = entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    assertEquals((v.status, v.rejected), (EntryStatus.FAILED, 368L))
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    // The next load with a working embedder resumes the vectors and completes.
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
    assertEquals(
      entry(r2, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES).written,
      368L
    )
  }

  test("an embedder of another model than models.embeddingModel refuses the run") {
    val f = seeded()
    val r =
      loader(f).load(location, fullInputs.copy(embedder = Some(new HashEmbedderOf("other-model"))))
    assertEquals(r.status, RunStatus.REFUSED)
    assert(r.refusal.exists(_.startsWith("CONFIGURATION at embeddingModel")), r.refusal)
    assertEquals(f.mutations, 0)
  }

  // ---- review round 8 finding 11 ------------------------------------------------------------------

  test("a summary without a valid textHash is rejected as invalid input, never stored with \"\"") {
    // Core requires provenance.textHash for rendered text (SemanticSummary validator), so such a
    // line is RECORD_INVALID at Contracts.read; the loader's own check (no "" default) is a second
    // fence behind it.
    val ls = lines(2)
    val raw =
      ls.head.text.replaceFirst("\"textHash\":\"sha256:[0-9a-f]{64}\"", "\"textHash\":null")
    assertNotEquals(raw, ls.head.text)
    val b = build(ls.updated(0, ls.head.copy(text = raw)))
    assertEquals(
      b.rejected.map(r => (r.line.number, r.reason)),
      Vector((1L, RejectReason.RECORD_INVALID))
    )
    assertEquals(b.candidates.size, 1)
    assert(
      build(lines()).candidates.forall(c =>
        c.record.metadata("textHash") == MetadataValue.Str(c.summary.provenance.textHash.get)
      )
    )
  }

  test("re-embedding with another model is not 'unchanged': it is a conflict and not replaced") {
    val f = fakes()
    val c = build(lines(3)).candidates
    VectorLoad.write(f.objects, f.vectors, c, RunId, settings(), new RecordingSleeper)
    val other = settings().copy(embeddingModel = "test-embedding-model-v2")
    val c2 = build(lines(3), new HashEmbedderOf("test-embedding-model-v2"), other).candidates
    val w = VectorLoad.write(f.objects, f.vectors, c2, RunId, other, new RecordingSleeper)
    assertEquals(w.unchanged, 0L)
    assertEquals(w.rejected.map(_.reason).distinct, Vector(RejectReason.EXISTING_VECTOR_CONFLICT))
    assert(!RejectReason.EXISTING_VECTOR_CONFLICT.inputInvalid)
    assert(
      c.forall(x =>
        f.vectors
          .vectors(x.physicalIndex)
          .find(_.key == x.record.key)
          .map(_.metadata("embeddingModel"))
          .contains(MetadataValue.Str(EmbeddingModel))
      )
    )
  }

  test("a permanent GetVectors error is READ_FAILED with its message") {
    val f = fakes()
    f.vectors.permanentNext("get", 10)
    val w = VectorLoad.write(
      f.objects,
      f.vectors,
      build(lines(3)).candidates,
      RunId,
      settings(),
      new RecordingSleeper
    )
    assertEquals(w.rejected.map(_.reason).distinct, Vector(RejectReason.READ_FAILED))
    assert(w.rejected.forall(_.detail.contains("AccessDeniedException")), w.rejected)
    assertEquals(w.written, 0L)
  }

  test("an invalid summary line is a rejected record") {
    val ls = lines(2)
    val bad = ls.updated(
      0,
      ls.head.copy(text =
        ls.head.text.replace("\"renderedText\":\"", "\"renderedText\":\"changed ")
      )
    )
    assertEquals(build(bad).rejected.map(_.reason), Vector(RejectReason.RECORD_INVALID))
  }

  test(
    "writes: GetVectors (100) first, then the documents and PutVectors (500); a second write writes nothing"
  ) {
    val f = fakes()
    val c = build(lines()).candidates
    val w = VectorLoad.write(f.objects, f.vectors, c, RunId, settings(), new RecordingSleeper)
    assertEquals((w.written, w.textWritten, w.rejected.size), (368L, 368L, 0))
    assert(f.vectors.getSizes.forall(_ <= 100))
    assert(f.vectors.putSizes.forall(_ <= 500))
    val before = f.mutations
    val again = VectorLoad.write(f.objects, f.vectors, c, RunId, settings(), new RecordingSleeper)
    assertEquals((again.written, again.unchanged, again.textUnchanged), (0L, 368L, 368L))
    assertEquals(f.mutations, before)
  }

  test("a stored vector with other metadata is a conflict and is not replaced") {
    val f = fakes()
    val c = build(lines(1)).candidates.head
    val stale = c.record.copy(metadata =
      c.record.metadata.updated("textHash", MetadataValue.Str("sha256:old"))
    )
    f.vectors.seed(c.physicalIndex, stale)
    val w =
      VectorLoad.write(f.objects, f.vectors, Vector(c), RunId, settings(), new RecordingSleeper)
    assertEquals(w.rejected.map(_.reason), Vector(RejectReason.EXISTING_VECTOR_CONFLICT))
    assertEquals(
      f.vectors.vectors(c.physicalIndex).map(_.metadata("textHash")),
      Vector(MetadataValue.Str("sha256:old"))
    )
  }

  test("transient PutVectors failures are retried with backoff") {
    val f = fakes()
    f.vectors.transientNext("put", 2)
    val s = new RecordingSleeper
    val w = VectorLoad.write(f.objects, f.vectors, build(lines(5)).candidates, RunId, settings(), s)
    assertEquals(w.written, 5L)
    assertEquals(s.slept, Vector(100L, 200L))
  }

  test("batches respect 500 vectors and the 20 MiB payload") {
    val c = build(lines(1)).candidates.head
    val many = (1 to 1201).toVector.map(i => c.copy(record = c.record.copy(key = s"k$i")))
    assertEquals(VectorLoad.batches(many).map(_.size), Vector(500, 500, 201))
    val wide = c.copy(record = c.record.copy(data = Vector.fill(4096)(0.1f)))
    val big = (1 to 2000).toVector.map(i => wide.copy(record = wide.record.copy(key = s"k$i")))
    val bs = VectorLoad.batches(big)
    assert(bs.forall(_.size <= 500))
    assertEquals(bs.map(_.size).sum, 2000)
  }

  test("a live index that differs from its definition refuses the vectors (no write)") {
    val f = fakes()
    seed(f)
    f.vectors.describeOverride = Map(
      IndexNames.paths -> Some(
        VectorIndexDescription(
          IndexNames.paths,
          16,
          DistanceMetric.COSINE,
          Set("summaryId", "textRef", "textHash", "schemaVersion")
        )
      )
    )
    val r = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assert(r.refusal.exists(_.startsWith("INDEX_MISMATCH")), r.refusal)
    assertEquals(f.mutations, 0)
    val g = fakes()
    seed(g)
    g.vectors.describeOverride = Map(IndexNames.topicInstitutions -> None)
    assert(
      loader(g)
        .load(location, LoadInputs(embedder = Some(HashEmbedder)))
        .refusal
        .exists(_.contains("does not exist"))
    )
  }
}
