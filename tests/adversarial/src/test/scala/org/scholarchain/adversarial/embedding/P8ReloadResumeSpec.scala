package org.scholarchain.adversarial.embedding

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.embedding.TemplateRenderer
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.fake.*
import org.scholarchain.storage.load.*

import P8Kit.*

/** P8-WO-03 gate property 6: idempotent reload and resume through rag's REAL renderer and embedder
  * in storage's loader: a second load is ALREADY_LOADED with no write, no render and no embed; a
  * second run over the same texts makes zero embedder calls (reuse by text hash, model and
  * dimension); an injected embedder failure resumes to COMPLETED; transient failures are retried in
  * the pass; a per-pass budget defers and later completes.
  */
class P8ReloadResumeSpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private def textOf(s: SemanticSummary): String = TemplateRenderer.render(s).toOption.get.text
  private lazy val distinctTexts: Int = summaries.map(textOf).distinct.size

  /** `reused` counts one lookup per distinct text per batch (VectorBatches.process), so a text
    * repeated in two batches is reused twice: the sum over batches of their distinct texts.
    */
  private lazy val perBatchDistinct: Long =
    summaries.grouped(settings.vectorBatchSize).map(_.map(textOf).distinct.size.toLong).sum

  private def batchRows(f: TestKit.Fakes): Vector[Item] =
    f.tables
      .items(TestKit.physical(Tables.RunLedger))
      .filter(_.string("step").exists(_.startsWith(RunLedger.VectorBatchPrefix)))

  test(
    "G6a: a second load of a COMPLETED run is ALREADY_LOADED: no write, no render, no embedder call"
  ) {
    val f = seeded()
    val e1 = counting()
    val r1 = load(f, e1)
    assertEquals(r1.status, RunStatus.COMPLETED, r1.toString)
    assertEquals(e1.calls, distinctTexts)
    assertEquals(vecEntry(r1).vectorBatches.get.embedded, distinctTexts.toLong)
    val before = (f.mutations, vectorState(f), contextObjects(f), cacheKeys(f))
    val e2 = counting()
    val rr = new CountingRenderer()
    val r2 = load(f, e2, rr)
    assertEquals(r2.status, RunStatus.ALREADY_LOADED)
    assertEquals((e2.calls, rr.calls), (0, 0))
    assert((f.mutations, vectorState(f), contextObjects(f), cacheKeys(f)) == before)
    println(
      provenance(
        "P8ReloadResumeSpec.G6a",
        s"embedCalls=${e1.calls} distinctTexts=$distinctTexts reloadWrites=0"
      )
    )
  }

  test(
    "G6b: a second run over the same texts makes zero embedder calls (vector phase, other run ID)"
  ) {
    val (f, _) = loadedSample()
    val otherRun = "run-00000000000000000000000000000003"
    val b = TestKit.bytes(lines().mkString("", "\n", "\n"))
    val file = DataFile(
      "part-00000.jsonl",
      ObjectKey.of(TestKit.Storage.graphBucket, "p8-wo-03/part-00000.jsonl").toOption.get,
      b,
      RunFiles.sha256(b)
    )
    val jl = lines().zipWithIndex.map((l, i) => JsonLine(file, i + 1L, l))
    val s = settings
    val ledger = new RunLedger(
      f.tables,
      TestKit.physical(Tables.RunLedger),
      () => TestKit.Now,
      s.retry,
      new TestKit.RecordingSleeper
    )
    val e = counting()
    val ing = VectorBatches.ingest(
      f.objects,
      f.vectors,
      ledger,
      otherRun,
      VectorLoad.prepare(jl, specs, physicalNames, s, otherRun, Some(TemplateRenderer)),
      e,
      s,
      new TestKit.RecordingSleeper,
      () => true
    )
    assertEquals(
      (e.calls, ing.counters.reused, ing.written, ing.complete),
      (0, perBatchDistinct, 368L, true)
    )
    // the second run's vectors equal the first run's, key for key
    val byKey = vectorState(f)
    summaries.foreach { x =>
      val a = byKey(s"${TestKit.RunId}/${x.summaryId}")._2
      val c = byKey(s"$otherRun/${x.summaryId}")._2
      assert(a == c, x.summaryId)
    }
  }

  test(
    "G6c: the full loader on fresh tables and indexes over the same object store reuses every stored embedding (zero embedder calls)"
  ) {
    val (f, _) = loadedSample()
    val g = TestKit.Fakes(
      f.objects,
      new InMemoryKeyValueStore(TestKit.schemas),
      new RecordingGraphBulkLoader(f.objects),
      new InMemoryVectorIndex(specs.map(s => physicalNames(s.id) -> s).toMap)
    )
    val e = counting()
    val r = load(g, e)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val c = vecEntry(r).vectorBatches.get
    assertEquals(
      (e.calls, c.reused, c.embedded, vecEntry(r).written),
      (0, perBatchDistinct, 0L, 368L)
    )
    assert(vectorState(g) == vectorState(f))
  }

  test(
    "G6d: an injected embedder failure leaves the batch FAILED; the resume embeds only the failed text and COMPLETES; a third load is ALREADY_LOADED"
  ) {
    val f = seeded()
    val victim = textOf(summaries(160))
    val positions = summaries.indices.filter(i => textOf(summaries(i)) == victim)
    val failingBatches = positions.map(_ / settings.vectorBatchSize).distinct.size
    val down =
      counting(t => Option.when(t == victim)(EmbedError.Unavailable("injected: model unavailable")))
    val r1 = load(f, down)
    val c1 = vecEntry(r1).vectorBatches.get
    assertEquals((r1.status, vecEntry(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED))
    assertEquals((c1.planned, c1.failed, c1.completed), (8, failingBatches, 8 - failingBatches))
    assertEquals(rejections(f, r1).map(_.reason).distinct, Vector("EMBEDDING_FAILED"))
    assertEquals(vectors(f).size, 368 - positions.size)
    val up = counting()
    val r2 = load(f, up)
    val c2 = vecEntry(r2).vectorBatches.get
    assertEquals(
      (r2.status, vecEntry(r2).status),
      (RunStatus.COMPLETED, EntryStatus.LOADED),
      r2.toString
    )
    assertEquals((c2.skipped, c2.completed, c2.failed), (8 - failingBatches, failingBatches, 0))
    // only the failed text is embedded; the other texts of the failed batch come from reuse
    assertEquals(up.calls, 1)
    assertEquals(up.texts.toVector, Vector(victim))
    assertEquals(vectors(f).size, 368)
    val rows = batchRows(f)
    assertEquals(rows.size, 8)
    assert(rows.forall(_.string(Tables.Status).contains(RunLedger.Completed)))
    val attempts =
      rows.flatMap(_.long(RunLedger.Attempts)).groupBy(identity).view.mapValues(_.size).toMap
    assertEquals(attempts, Map(1L -> (8 - failingBatches), 2L -> failingBatches))
    val before = f.mutations
    val e3 = counting()
    val r3 = load(f, e3)
    assertEquals((r3.status, f.mutations, e3.calls), (RunStatus.ALREADY_LOADED, before, 0))
    println(
      provenance(
        "P8ReloadResumeSpec.G6d",
        s"pass1 failed=${c1.failed} pass2 embedCalls=${up.calls} batches=${rows.size}"
      )
    )
  }

  test(
    "G6e: transient embedder errors are retried in the pass (bounded), counted, and the pass COMPLETES"
  ) {
    val f = seeded()
    val flaky = summaries.take(5).map(textOf).toSet
    val seen = scala.collection.mutable.Map.empty[String, Int].withDefaultValue(0)
    val e = new Counting(
      local,
      Model,
      (t, _) =>
        if (flaky.contains(t) && seen(t) < 2) {
          seen(t) += 1; Some(EmbedError.Transient("injected: throttled"))
        } else None
    )
    val sleeper = new TestKit.RecordingSleeper
    val r = load(f, e, sleeper = sleeper)
    assertEquals(r.status, RunStatus.COMPLETED, r.toString)
    val v = vecEntry(r)
    assert(v.retries >= 2 * flaky.size, v.toString)
    assertEquals(e.calls, distinctTexts + 2 * flaky.size)
    assert(sleeper.slept.nonEmpty)
    assertEquals(vectors(f).size, 368)
  }

  test(
    "G6f: a per-pass budget of 100 vectors defers the entry; four passes complete it with each text embedded once"
  ) {
    val f = seeded()
    val s = settings.copy(maxVectorsPerLoad = 100)
    val e = counting()
    val statuses = (1 to 4).map(_ => load(f, e, s = s)).map(r => (r.status, vecEntry(r).status))
    assertEquals(
      statuses.toVector,
      Vector.fill(3)((RunStatus.PARTIAL, EntryStatus.DEFERRED)) :+ ((
        RunStatus.COMPLETED,
        EntryStatus.LOADED
      ))
    )
    assertEquals(e.calls, distinctTexts)
    assertEquals(vectors(f).size, 368)
    val g = seeded()
    load(g, local)
    assert(vectorState(f) == vectorState(g))
    assert(contextObjects(f) == contextObjects(g))
  }
}
