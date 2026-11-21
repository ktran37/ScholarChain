package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-15 (experiment-engineer P15-WO-07 blocker 1): an opt-in TOTAL vector cap of a run
  * (`LoadSettings.vectorCap`), distinct from the per-pass budget `maxVectorsPerLoad`. Through the
  * loader over the in-memory fakes and the real Phase 7 sample (368 semantic summaries), stand-in
  * embedder (not rag's): the run loads the first n vector candidates in manifest order, lists and
  * counts the rest as withheld, COMPLETEs and is activated; the subset is the same for every batch
  * size, every run and every resume; the cap is bound to the run; no cap is the old behaviour.
  */
class VectorCapLoadSpec extends FunSuite {

  /** Every test leaves the test thread uninterrupted. */
  override def afterEach(context: AfterEach): Unit = { Thread.interrupted(); () }

  private def vec(r: LoadReport) =
    entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)

  private val physicalNames: Vector[String] =
    Specs.map(s => VectorIndexes.physicalName(s.id, IndexNames).toOption.get).sorted

  private def vectorKeys(f: Fakes): Set[String] =
    physicalNames.flatMap(f.vectors.vectors).map(_.key).toSet

  /** The sample's summary lines in manifest order (one part file). */
  private lazy val sampleLines: Vector[String] =
    jsonl("semantic-summaries").split("\n").toVector.filter(_.nonEmpty)

  /** The vector key of each sample line, in manifest order. */
  private lazy val sampleKeys: Vector[String] = sampleLines.map(t =>
    VectorLoad.vectorKey(RunId, Contracts.read[SemanticSummary](t).toOption.get.summaryId)
  )

  /** Distinct embedded texts (text hashes) among the first `n` sample lines. */
  private def distinctTexts(n: Int): Int =
    sampleLines
      .take(n)
      .map(t => Contracts.read[SemanticSummary](t).toOption.get.provenance.textHash.get)
      .distinct
      .size

  /** The keys the rule selects for cap `n`: the first n distinct lines in manifest order (every
    * sample line is valid input, checked below).
    */
  private def firstKeys(n: Int): Set[String] = {
    val firstOfText = sampleLines.zip(sampleKeys).distinctBy(_._1).map(_._2)
    firstOfText.take(n).toSet
  }

  private def capped(n: Int) = settings().copy(vectorCap = Some(n))

  private val Reports = "test-curated" // reportsBucket is not configured: the curated bucket

  private def withheldKeys(f: Fakes): Vector[String] =
    f.objects.keys(Reports, "reports/load-rejections/").filter(_.contains(".withheld-by-cap."))

  private def withheldRecords(f: Fakes): Vector[RejectedRecord] =
    withheldKeys(f).flatMap { k =>
      text(f.objects.bytesOf(Reports, k).get)
        .split("\n")
        .toVector
        .filter(_.nonEmpty)
        .map(l => Contracts.parse[RejectedRecord](l)(using RejectedRecord.rw).toOption.get)
    }

  private def interruptedBy(body: => LoadReport): Option[InterruptedException] =
    try { body; None }
    catch { case e: InterruptedException => Some(e) }

  /** The stand-in embedder, with `onCall(n)` run before call `n` (1-based). */
  private final class Hooked(onCall: Int => Unit) extends Embedder {
    var calls = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(t: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      onCall(calls)
      HashEmbedder.embed(t)
    }
  }

  test("the sample: 368 valid, distinct summary lines (the expected subsets rely on it)") {
    assertEquals(sampleLines.size, 368)
    assertEquals(sampleLines.distinct.size, 368)
    assertEquals(sampleKeys.distinct.size, 368)
  }

  // ---- COMPLETE with a cap (fail-before: under storage-loader/11 the run stays PARTIAL) --------

  test(
    "a cap below the total COMPLETEs: 100 of 368 loaded, 268 withheld, the run activated (the per-pass budget equal to the cap)"
  ) {
    val f = seeded()
    val e = new CountingEmbedder
    val s = capped(100).copy(maxVectorsPerLoad = 100)
    val r = loader(f, s).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals((r.status, vec(r).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r.refusal)
    assertEquals(
      r.activation.map(a => (a.status, a.activeRunId)),
      Some((ActivationStatus.ACTIVATED, Some(RunId)))
    )
    assertEquals(activeItem(f).flatMap(_.string(Tables.RunIdAttr)), Some(RunId))
    assertEquals(vectorKeys(f), firstKeys(100), "exactly the first 100 in manifest order")
    val c = vec(r).vectorCap.get
    assertEquals(
      (c.cap, c.rule, c.candidates, c.selected, c.vectorsWithheldByCap, c.linesWithheldByCap),
      (100, "vector-cap-v1", 368L, 100L, 268L, 268L)
    )
    assertEquals(r.vectorsWithheldByCap, 268L)
    assertEquals(r.vectorCap, Some(100))
    // counters agree: written + unchanged = selected; nothing withheld is reported as loaded
    assertEquals(vec(r).written + vec(r).unchanged, 100L)
    assertEquals(vec(r).rejected, 0L)
    val b = vec(r).vectorBatches.get
    assertEquals((b.planned, b.completed, b.left, b.failed), (2, 2, 0, 0))
    assertEquals(e.calls, distinctTexts(100), "only the subset is embedded")
    // every withheld line is listed once, in manifest order, with its provenance
    val w = withheldRecords(f)
    assertEquals(withheldKeys(f).size, 1)
    assertEquals(c.withheldObject, Some(s"s3://$Reports/${withheldKeys(f).head}"))
    assertEquals(w.size, 268)
    assertEquals(w.map(_.recordKey.get), sampleKeys.drop(100))
    assertEquals(w.map(_.recordNumber), (101L to 368L).toVector)
    assert(
      w.forall(x => x.reason == "WITHHELD_BY_CAP" && x.ruleVersion == LoaderRuleVersion),
      w.head
    )
    assert(w.forall(x => x.sourceVersion == Snapshot && x.runId == RunId), w.head)
    assert(w.forall(_.detail.contains("vector cap 100")), w.head.detail)
    assertEquals(w.map(_.recordKey.get).toSet.intersect(vectorKeys(f)), Set.empty[String])
    // the stored report carries the cap counters (provenance of the subset)
    assert(vec(r).detail.contains("vector cap 100"), vec(r).detail)
    val stored = f.objects
      .keys(Reports, "reports/load-reports/")
      .map(k => text(f.objects.bytesOf(Reports, k).get))
      .map(j => Contracts.parse[LoadReport](j)(using LoadReport.rw).toOption.get)
    assertEquals(stored.size, 1)
    assertEquals(stored.head.vectorsWithheldByCap, 268L)
    assertEquals(stored.head.entries.flatMap(_.vectorCap), Vector(c))
  }

  test("a cap equal to the total: COMPLETED, nothing withheld, the vectors of an uncapped load") {
    val f = seeded()
    val r = loader(f, capped(368)).load(location, fullInputs)
    assertEquals((r.status, vec(r).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r.refusal)
    val c = vec(r).vectorCap.get
    assertEquals(
      (c.candidates, c.selected, c.vectorsWithheldByCap, c.linesWithheldByCap),
      (368L, 368L, 0L, 0L)
    )
    assertEquals(c.withheldObject, None)
    assertEquals(withheldKeys(f), Vector.empty)
    val plain = seeded()
    loader(plain).load(location, fullInputs)
    assertEquals(vectorKeys(f), vectorKeys(plain))
    assertEquals(vectorKeys(f), sampleKeys.toSet)
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
  }

  test("a cap above the total: COMPLETED, nothing withheld, every summary loaded") {
    val f = seeded()
    val r = loader(f, capped(10000)).load(location, fullInputs)
    assertEquals((r.status, vec(r).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r.refusal)
    val c = vec(r).vectorCap.get
    assertEquals((c.cap, c.candidates, c.selected, c.vectorsWithheldByCap), (10000, 368L, 368L, 0L))
    assertEquals(r.vectorsWithheldByCap, 0L)
    assertEquals(vectorKeys(f), sampleKeys.toSet)
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
  }

  // ---- determinism ---------------------------------------------------------------------------

  test(
    "determinism: the same subset and the same withheld list for two runs and other batch sizes"
  ) {
    def run(s: LoadSettings) = {
      val f = seeded()
      val r = loader(f, s).load(location, fullInputs)
      assertEquals(r.status, RunStatus.COMPLETED, r.refusal)
      (
        vectorKeys(f),
        withheldKeys(f).map(k => k -> f.objects.bytesOf(Reports, k).get.toVector),
        vec(r).vectorCap.get
      )
    }
    val a = run(capped(120))
    val again = run(capped(120))
    val b = run(capped(120).copy(vectorBatchSize = 30))
    val c = run(capped(120).copy(vectorBatchSize = 7, embedBatchSize = 3))
    assertEquals(a._1, firstKeys(120))
    Vector(again, b, c).foreach { x =>
      assertEquals(x._1, a._1)
      assertEquals(x._2, a._2, "the same withheld object key and bytes")
      assertEquals(x._3, a._3)
    }
  }

  test("a per-pass budget below the cap: DEFERRED passes, then COMPLETED with the same subset") {
    val f = seeded()
    val e = new CountingEmbedder
    val s = capped(120).copy(maxVectorsPerLoad = 50)
    val inputs = fullInputs.copy(embedder = Some(e))
    val r1 = loader(f, s).load(location, inputs)
    assertEquals((r1.status, vec(r1).status), (RunStatus.PARTIAL, EntryStatus.DEFERRED))
    assertEquals(r1.activation, None)
    assertEquals(vec(r1).vectorCap.map(_.vectorsWithheldByCap), Some(248L))
    val r2 = loader(f, s).load(location, inputs)
    val r3 = loader(f, s).load(location, inputs)
    assertEquals(
      Vector(r1, r2, r3).map(r =>
        vec(r).vectorBatches.map(c => (c.planned, c.skipped, c.completed, c.left))
      ),
      Vector(Some((3, 0, 1, 2)), Some((3, 1, 1, 1)), Some((3, 2, 1, 0)))
    )
    assertEquals((r3.status, vec(r3).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r3.refusal)
    assertEquals(r3.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(vectorKeys(f), firstKeys(120))
    assertEquals(e.calls, distinctTexts(120), "each selected text embedded once over three passes")
    assertEquals(withheldKeys(f).size, 1, "every pass writes the same withheld list")
  }

  test("resume after an interrupt (--max-seconds) loads the same subset and completes") {
    val f = seeded()
    val e1 = new Hooked(n => if (n == 60) throw new InterruptedException("--max-seconds"))
    val thrown =
      interruptedBy(loader(f, capped(120)).load(location, fullInputs.copy(embedder = Some(e1))))
    assertEquals(thrown.map(_.getMessage), Some("--max-seconds"))
    Thread.interrupted()
    val partial = vectorKeys(f)
    assert(
      partial.subsetOf(firstKeys(120)),
      "nothing outside the subset is written before the stop"
    )
    assertEquals(partial.size, 50, "the first batch completed before the stop")
    val e2 = new CountingEmbedder
    val r = loader(f, capped(120)).load(location, fullInputs.copy(embedder = Some(e2)))
    assertEquals((r.status, vec(r).status), (RunStatus.COMPLETED, EntryStatus.LOADED), r.refusal)
    assertEquals(vectorKeys(f), firstKeys(120))
    assertEquals(
      vec(r).vectorCap.map(c => (c.selected, c.vectorsWithheldByCap)),
      Some((120L, 248L))
    )
    assertEquals(vec(r).vectorBatches.map(c => (c.skipped, c.completed)), Some((1, 2)))
    assertEquals(e2.calls, distinctTexts(120) - 59, "only the texts not embedded before the stop")
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
  }

  // ---- no cap: the storage-loader/11 behaviour -----------------------------------------------

  test("no cap: every summary loaded, no vector-cap step, no withheld list, vectorCap null") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals((r.status, vec(r).status), (RunStatus.COMPLETED, EntryStatus.LOADED))
    assertEquals(vec(r).vectorCap, None)
    assertEquals(r.vectorsWithheldByCap, 0L)
    assertEquals(r.vectorCap, None)
    assertEquals(ledgerItem(f, RunLedger.VectorCapStep), None)
    assertEquals(withheldKeys(f), Vector.empty)
    assertEquals(vectorKeys(f), sampleKeys.toSet)
    assert(!vec(r).detail.contains("vector cap"), vec(r).detail)
    assert(ScholarPickler.write(r).contains("\"vectorCap\":null"))
  }
}
