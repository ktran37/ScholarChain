package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P8-REPAIR-03, P8-WO-03 observation G7f: an embedder or renderer that throws, against its port
  * contract (`Embedder.embed` and `DocumentRenderer.render` never throw), never escapes
  * `RunLoader.load` while the run lease is held. A non-fatal throw from the embedder is
  * EMBEDDING_FAILED and from the renderer RENDER_FAILED (the batch stays FAILED, the lease is
  * released PARTIAL and the next pass retries it). A fatal error (`scala.util.control.NonFatal`
  * does not match it) is never caught. Throws from the other ports are not caught by the loader:
  * the adversarial P7LoaderContentionSpec test 5 uses one to model a crashed process that keeps its
  * leases until they expire. All over the in-memory fakes; stand-in embedder and renderer (not
  * rag's).
  */
class PortFaultSpec extends FunSuite {

  private def vec(r: LoadReport) =
    entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)

  private lazy val sample: Vector[SemanticSummary] =
    jsonl("semantic-summaries")
      .split("\n")
      .toVector
      .map(t => Contracts.read[SemanticSummary](t).toOption.get)
  private lazy val victim: SemanticSummary = sample.head

  private def rejections(f: Fakes, r: LoadReport): Vector[RejectedRecord] =
    r.rejectionObjects
      .filter(_.contains("/S3_VECTORS/"))
      .flatMap { uri =>
        val k = uri.stripPrefix(s"s3://${Storage.curatedBucket}/")
        text(f.objects.bytesOf(Storage.curatedBucket, k).get)
          .split("\n")
          .toVector
          .filter(_.nonEmpty)
          .map(l => Contracts.parse[RejectedRecord](l)(using RejectedRecord.rw).toOption.get)
      }

  /** The run step after the pass: PARTIAL and no lease owner (the lease was released). */
  private def assertReleased(f: Fakes): Unit = {
    val run = ledgerItem(f, RunLedger.RunStep)
    assertEquals(run.flatMap(_.string(Tables.Status)), Some(RunLedger.Partial), run)
    assertEquals(run.flatMap(_.string(RunLedger.LeaseOwner)), None, run)
  }

  /** Another loader ID: refused LOAD_IN_PROGRESS_ELSEWHERE while the first lease is held. */
  private def otherLoader(f: Fakes): RunLoader =
    loader(f, settings().copy(loaderId = "test-loader-2"))

  private final class ThrowingEmbedder(fault: String => Option[Throwable]) extends Embedder {
    var calls = 0
    var faults = 0
    val modelId: String = EmbeddingModel
    val dimension: Int = Dimension
    def embed(t: String): Either[EmbedError, Vector[Float]] = {
      calls += 1
      fault(t) match {
        case Some(e) => faults += 1; throw e
        case None    => HashEmbedder.embed(t)
      }
    }
  }

  private final class ThrowingRenderer(fault: SemanticSummary => Option[Throwable])
      extends DocumentRenderer {
    private val stand = new StandInRenderer(1)
    def render(s: SemanticSummary): Either[RenderError, EmbeddingDocument] =
      fault(s) match {
        case Some(e) => throw e
        case None    => stand.render(s)
      }
  }

  test(
    "G7f: an embedder throwing IllegalStateException is EMBEDDING_FAILED, not retried in the pass; the lease is released and another loader completes"
  ) {
    val f = seeded()
    val e = new ThrowingEmbedder(t =>
      Option.when(t == victim.renderedText)(new IllegalStateException("injected"))
    )
    val r1 = loader(f).load(location, fullInputs.copy(embedder = Some(e)))
    assertEquals((r1.status, vec(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED), r1.refusal)
    val rs = rejections(f, r1)
    assertEquals(rs.map(_.reason).distinct, Vector("EMBEDDING_FAILED"))
    assert(rs.forall(_.detail.contains("java.lang.IllegalStateException: injected")), rs.head)
    assertEquals(e.faults, 1, "a thrown exception is not retried within the pass")
    val failed = vec(r1).vectorBatches.get.failed
    assertEquals(failed, 1, vec(r1).detail)
    assertReleased(f)
    // no 900 s wait: another loader takes the run at once and completes it
    val r2 = otherLoader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
    assertEquals(vec(r2).vectorBatches.map(c => (c.completed, c.failed)), Some((1, 0)))
  }

  test(
    "G7f: a renderer throwing a checked IOException is RENDER_FAILED; the lease is released and the next pass completes"
  ) {
    val f = seeded()
    val g = new ThrowingRenderer(s =>
      Option.when(s.summaryId == victim.summaryId)(new java.io.IOException("injected checked"))
    )
    val r1 = loader(f).load(location, fullInputs.copy(renderer = Some(g)))
    assertEquals((r1.status, vec(r1).status), (RunStatus.PARTIAL, EntryStatus.FAILED), r1.refusal)
    val rs = rejections(f, r1)
    assertEquals(rs.map(_.reason), Vector("RENDER_FAILED"))
    assert(rs.head.detail.contains("java.io.IOException: injected checked"), rs.head.detail)
    assertReleased(f)
    val r2 = otherLoader(f).load(location, fullInputs.copy(renderer = Some(new StandInRenderer(1))))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.refusal)
  }

  // munit's `intercept` matches NonFatal throwables only, so the fatal error is caught by hand.
  private def fatalOf(body: => LoadReport): Option[LinkageError] =
    try { body; None }
    catch { case e: LinkageError => Some(e) }

  test("G7f: a fatal error from the embedder or the renderer is never caught") {
    val f = seeded()
    val e = new ThrowingEmbedder(t =>
      Option.when(t == victim.renderedText)(new LinkageError("injected fatal"))
    )
    val fromEmbedder = fatalOf(loader(f).load(location, fullInputs.copy(embedder = Some(e))))
    assertEquals(fromEmbedder.map(_.getMessage), Some("injected fatal"))
    val g = seeded()
    val r = new ThrowingRenderer(s =>
      Option.when(s.summaryId == victim.summaryId)(new LinkageError("injected fatal"))
    )
    val fromRenderer = fatalOf(loader(g).load(location, fullInputs.copy(renderer = Some(r))))
    assertEquals(fromRenderer.map(_.getMessage), Some("injected fatal"))
  }
}
