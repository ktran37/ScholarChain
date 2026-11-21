package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-15: the selection rule of the total vector cap (`VectorCap`, `vector-cap-v1`), the cap's
  * binding to a run (RunLedger `vector-cap` step), the settings check and the report codec. Over
  * the in-memory fakes and the real Phase 7 sample, stand-in renderer and embedder (not rag's).
  */
class VectorCapSpec extends FunSuite {

  private val key =
    ObjectKey.of("test-graph", "jsonl/semantic-summaries/part-00000.jsonl").toOption.get

  private def linesOf(texts: Vector[String]): Vector[JsonLine] = {
    val b = bytes(texts.mkString("\n"))
    val file = DataFile("part-00000.jsonl", key, b, RunFiles.sha256(b))
    texts.zipWithIndex.map((t, i) => JsonLine(file, i + 1L, t))
  }

  private lazy val sampleTexts: Vector[String] =
    jsonl("semantic-summaries").split("\n").toVector.filter(_.nonEmpty)

  private val physicalNames =
    Specs.map(s => s.id -> VectorIndexes.physicalName(s.id, IndexNames).toOption.get).toMap

  private def prepared(texts: Vector[String], renderer: Option[DocumentRenderer] = None) =
    VectorLoad.prepare(linesOf(texts), Specs, physicalNames, settings(), RunId, renderer)

  private def numbers(xs: Vector[(JsonLine, LineOutcome)]): Vector[Long] = xs.map(_._1.number)

  private def summaryId(t: String): String =
    Contracts.read[SemanticSummary](t).toOption.get.summaryId

  /** A renderer that fails (renderer fault, not invalid input) for the summaries `faulty` names and
    * refuses as invalid input those `invalid` names; else the stand-in renderer.
    */
  private final class Picky(faulty: Set[String], invalid: Set[String]) extends DocumentRenderer {
    private val ok = new StandInRenderer(1)
    def render(s: SemanticSummary): Either[RenderError, EmbeddingDocument] =
      if (faulty.contains(s.summaryId)) Left(RenderError.Failed("template service down"))
      else if (invalid.contains(s.summaryId)) Left(RenderError.InvalidInput("no facts to state"))
      else ok.render(s)
  }

  private def vec(r: LoadReport) =
    entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)

  private def vectorKeys(f: Fakes): Set[String] =
    physicalNames.values.toVector.sorted.flatMap(f.vectors.vectors).map(_.key).toSet

  private def capStep(f: Fakes): Option[Item] = ledgerItem(f, RunLedger.VectorCapStep)

  // ---- the selection rule --------------------------------------------------------------------

  test("select: the first n candidates in manifest order; a repeat follows the line it repeats") {
    val t = sampleTexts.take(6)
    // lines: 1..6 distinct, 7 = repeat of 2 (kept with it), 8 = repeat of 6 (withheld with it),
    // 9 = not a summary (invalid input, kept as a rejection), 10 = repeat of 5 (withheld)
    val texts = t ++ Vector(t(1), t(5), "{not json", t(4))
    val p = prepared(texts)
    assert(p(6)._2.isInstanceOf[LineOutcome.Folded], p(6)._2)
    assert(p(8)._2 match { case LineOutcome.Rejected(r) => r.reason.inputInvalid; case _ => false })
    val s = VectorCap.select(p, 3)
    assertEquals(numbers(s.kept), Vector(1L, 2L, 3L, 7L, 9L))
    assertEquals(
      s.withheld.map(w => (w.line.number, w.repeat)),
      Vector(4L -> false, 5L -> false, 6L -> false, 8L -> true, 10L -> true)
    )
    assertEquals((s.candidates, s.selected, s.vectorsWithheld, s.linesWithheld), (6L, 3L, 3L, 5L))
    // a repeat carries the vector key of the line it repeats
    assertEquals(
      s.withheld.map(_.key),
      Vector(4, 5, 6, 6, 5).map(i => Some(VectorLoad.vectorKey(RunId, summaryId(t(i - 1)))))
    )
    // cap 1, equal to and above the candidates
    assertEquals(numbers(VectorCap.select(p, 1).kept), Vector(1L, 9L))
    Vector(6, 7, 1000000).foreach { n =>
      val all = VectorCap.select(p, n)
      assertEquals(all.kept, p, s"cap $n keeps every line")
      assertEquals((all.selected, all.vectorsWithheld, all.withheld), (6L, 0L, Vector.empty))
    }
    intercept[IllegalArgumentException](VectorCap.select(p, 0))
  }

  test(
    "select: a renderer fault is a candidate either way, so the subset does not move when it clears"
  ) {
    val t = sampleTexts.take(5)
    val faulty = new Picky(Set(summaryId(t(1))), Set.empty)
    val invalid = new Picky(Set.empty, Set(summaryId(t(0))))
    val fine = new Picky(Set.empty, Set.empty)
    val withFault = VectorCap.select(prepared(t, Some(faulty)), 3)
    val cleared = VectorCap.select(prepared(t, Some(fine)), 3)
    assertEquals(numbers(withFault.kept), Vector(1L, 2L, 3L))
    assertEquals(numbers(cleared.kept), numbers(withFault.kept))
    assertEquals(withFault.withheld.map(_.line.number), cleared.withheld.map(_.line.number))
    // a summary refused as invalid input is never a candidate: the cap moves past it
    val s = VectorCap.select(prepared(t, Some(invalid)), 3)
    assertEquals(numbers(s.kept), Vector(1L, 2L, 3L, 4L))
    assertEquals((s.candidates, s.selected), (4L, 3L))
  }

  test("select: the subset does not depend on the batch size (selection before the plan)") {
    val p = prepared(sampleTexts)
    val s = VectorCap.select(p, 120)
    val keysBy = Vector(1, 7, 50, 100, 500).map { n =>
      VectorBatches
        .plan(s.kept, n, EmbeddingModel, Dimension)
        .flatMap(_.lines.collect { case (_, LineOutcome.Ready(u)) => u.vectorKey })
    }
    assert(keysBy.forall(_ == keysBy.head))
    assertEquals(keysBy.head.size, 120)
  }

  test("binding hash and description name the rule version and the cap") {
    assertNotEquals(VectorCap.bindingHash(100), VectorCap.bindingHash(101))
    assertEquals(VectorCap.bindingHash(100), VectorCap.bindingHash(100))
    assert(VectorCap.bindingHash(100).startsWith("sha256:"))
    assertEquals(
      VectorCap.describe(100),
      "vector cap 100 (vector-cap-v1: the first 100 vector candidates in manifest order)"
    )
  }

  // ---- settings and codec ----------------------------------------------------------------------

  test("settings: vectorCap is unset by default, else 1..MaxVectorsPerLoadLimit") {
    def at(s: LoadSettings) = LoadSettings.check(s).left.map(r => (r.code, r.at))
    assertEquals(settings().vectorCap, None)
    Vector(Some(1), Some(10000), Some(LoadSettings.MaxVectorsPerLoadLimit), None).foreach(c =>
      assertEquals(at(settings().copy(vectorCap = c)).map(_ => ()), Right(()), c)
    )
    Vector(Some(0), Some(-1), Some(LoadSettings.MaxVectorsPerLoadLimit + 1), null).foreach(c =>
      assertEquals(
        at(settings().copy(vectorCap = c)),
        Left((RefusalCode.CONFIGURATION, "vectorCap")),
        c
      )
    )
    // the cap is independent of the per-pass budget: a cap below vectorBatchSize is valid
    assertEquals(at(settings().copy(vectorCap = Some(3))).map(_ => ()), Right(()))
  }

  test(
    "codec: the cap counters round-trip; a report written before storage-loader/12 still reads"
  ) {
    val f = seeded()
    val r = loader(f, settings().copy(vectorCap = Some(10))).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal)
    val json = ScholarPickler.write(r)
    assertEquals(Contracts.parse[LoadReport](json)(using LoadReport.rw), Right(r))
    assert(json.contains("\"vectorsWithheldByCap\":358"), json.take(0))
    val old = ScholarPickler
      .write(r.copy(entries = r.entries.map(_.copy(vectorCap = None))))
      .replace(",\"vectorCap\":null", "")
    assert(!old.contains("vectorCap"))
    assertEquals(
      Contracts.parse[LoadReport](old)(using LoadReport.rw).map(_.entries.flatMap(_.vectorCap)),
      Right(Vector.empty)
    )
  }

  // ---- the binding -----------------------------------------------------------------------------

  test(
    "binding: the first capped pass pins the cap; another cap or no cap writes nothing for vectors"
  ) {
    val f = seeded()
    val s = settings().copy(vectorCap = Some(120), maxVectorsPerLoad = 50)
    val r1 = loader(f, s).load(location, fullInputs)
    assertEquals(vec(r1).status, EntryStatus.DEFERRED)
    assertEquals(capStep(f).flatMap(_.string(Tables.Status)), Some(RunLedger.Pinned))
    assertEquals(capStep(f).flatMap(_.string(Tables.ContentHash)), Some(VectorCap.bindingHash(120)))
    val before = (vectorKeys(f), f.mutations)
    val e = new CountingEmbedder
    val other =
      loader(f, s.copy(vectorCap = Some(200))).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals((other.status, vec(other).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assert(vec(other).detail.contains("bound to vector cap 120"), vec(other).detail)
    assert(vec(other).detail.contains("this pass has vector cap 200"), vec(other).detail)
    assertEquals(vec(other).vectorCap, None)
    val none =
      loader(f, s.copy(vectorCap = None)).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals((none.status, vec(none).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assert(vec(none).detail.contains("this pass has no vector cap"), vec(none).detail)
    assertEquals(e.calls, 0, "nothing embedded")
    assertEquals(vectorKeys(f), before._1, "no vector written")
    assertEquals(other.activation, None)
    // the bound cap resumes and completes
    val r2 = loader(f, s).load(location, fullInputs)
    val r3 = loader(f, s).load(location, fullInputs)
    assertEquals(
      (r3.status, vec(r3).status),
      (RunStatus.COMPLETED, EntryStatus.LOADED),
      Vector(r2, r3).map(_.refusal)
    )
    assertEquals(vectorKeys(f).size, 120)
    // a COMPLETED run writes nothing whatever the cap
    val after = loader(f, s.copy(vectorCap = Some(7))).load(location, fullInputs)
    assertEquals(after.status, RunStatus.ALREADY_LOADED)
    assertEquals(vectorKeys(f).size, 120)
  }

  test("binding: a capped pass after an uncapped pass recorded the vector entry is refused") {
    val f = seeded()
    val r1 = loader(f, settings().copy(maxVectorsPerLoad = 100)).load(location, fullInputs)
    assertEquals(vec(r1).status, EntryStatus.DEFERRED)
    val before = vectorKeys(f)
    assertEquals(before.size, 100)
    val r2 = loader(f, settings().copy(vectorCap = Some(50))).load(location, fullInputs)
    assertEquals((r2.status, vec(r2).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assert(vec(r2).detail.contains("without a vector cap"), vec(r2).detail)
    assertEquals(capStep(f), None, "no binding written")
    assertEquals(vectorKeys(f), before)
    // the uncapped load still completes as before
    val rest = Iterator
      .continually(loader(f, settings().copy(maxVectorsPerLoad = 100)).load(location, fullInputs))
      .take(3)
      .toVector
    assertEquals(rest.last.status, RunStatus.COMPLETED)
    assertEquals(vectorKeys(f).size, 368)
  }

  test("binding: a capped pass after an uncapped pass that stopped inside a batch is refused") {
    val f = seeded()
    // the uncapped pass is stopped in its first batch: the batch step is STARTED, the vector step
    // is not recorded
    val stop = new Embedder {
      val modelId: String = EmbeddingModel
      val dimension: Int = Dimension
      var calls = 0
      def embed(t: String): Either[EmbedError, Vector[Float]] = {
        calls += 1
        if (calls == 3) throw new InterruptedException("--max-seconds")
        HashEmbedder.embed(t)
      }
    }
    try { loader(f).load(location, fullInputs.copy(embedder = Some(stop))); fail("no stop") }
    catch { case _: InterruptedException => Thread.interrupted() }
    val step = RunLedger.entryStep("S3_VECTORS", "semantic-summaries", "JSON_LINES")
    assertEquals(ledgerItem(f, step), None)
    assert(
      f.tables
        .items(physical(Tables.RunLedger))
        .exists(_.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)))
    )
    val r = loader(f, settings().copy(vectorCap = Some(50))).load(location, fullInputs)
    assertEquals(vec(r).status, EntryStatus.FAILED)
    assert(vec(r).detail.contains("without a vector cap"), vec(r).detail)
    assertEquals(capStep(f), None)
  }

  test(
    "a renderer fault in the subset keeps the run PARTIAL; when it clears the same subset completes"
  ) {
    val f = seeded()
    val first = summaryId(sampleTexts(2))
    val s = settings().copy(vectorCap = Some(5))
    val r1 = loader(f, s).load(
      location,
      fullInputs.copy(renderer = Some(new Picky(Set(first), Set.empty)))
    )
    assertEquals((r1.status, vec(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assertEquals(vec(r1).vectorCap.map(c => (c.selected, c.vectorsWithheldByCap)), Some((5L, 363L)))
    assertEquals(vectorKeys(f).size, 4)
    val r2 =
      loader(f, s).load(location, fullInputs.copy(renderer = Some(new Picky(Set.empty, Set.empty))))
    assertEquals((r2.status, vec(r2).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r2.refusal)
    assertEquals(
      vectorKeys(f),
      sampleTexts.take(5).map(t => VectorLoad.vectorKey(RunId, summaryId(t))).toSet
    )
    assertEquals(r2.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
  }

  test("a storage error reading the binding fails the vector entry before any embedding") {
    val f = seeded()
    val e = new CountingEmbedder
    var armed = true
    // every get of the vector-cap step fails with a permanent error
    val flaky = new KeyValueStore {
      def put(table: String, item: Item, condition: PutCondition) =
        f.tables.put(table, item, condition)
      def get(table: String, key: ItemKey) =
        if (armed && key.sort.exists(_._2 == AttributeValue.S(RunLedger.VectorCapStep)))
          Left(StorageError.Invalid("AccessDenied"))
        else f.tables.get(table, key)
      def batchGet(table: String, keys: Vector[ItemKey]) = f.tables.batchGet(table, keys)
      def batchPut(table: String, items: Vector[Item]) = f.tables.batchPut(table, items)
      def query(
          table: String,
          partition: (String, AttributeValue),
          sortPrefix: Option[String],
          limit: Int,
          startAfter: Option[ItemKey]
      ) = f.tables.query(table, partition, sortPrefix, limit, startAfter)
    }
    val r = new RunLoader(f.ports.copy(tables = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals((r.status, vec(r).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assert(vec(r).detail.contains("vector-cap"), vec(r).detail)
    assertEquals(e.calls, 0)
    assertEquals(vectorKeys(f), Set.empty[String])
    armed = false
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
  }
}
