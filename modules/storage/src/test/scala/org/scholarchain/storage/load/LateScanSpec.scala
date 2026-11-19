package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.Contracts
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-20 (`storage-loader/8`): the rules of `SubmitReconcile.scan`, the late-acceptance
  * scan of one listing against every open attempt of a run, and the rule that a late load already
  * FAILED is not adopted. Synthetic load IDs and folders for the rule tests; the real Phase 7
  * sample (`TestKit.realFiles`) through the in-memory fakes for the loader test.
  */
class LateScanSpec extends FunSuite {

  private val Nodes = "s3://b/graph/neptune-load/run-x/nodes/aaaa/"
  private val Rels = "s3://b/graph/neptune-load/run-x/relationships/bbbb/"
  private val Other = "s3://b/graph/neptune-load/run-y/nodes/cccc/"

  /** Lists `ids`; answers status from `sources` (`None`: no source; absent: not found). */
  private final class Listed(ids: Vector[String], sources: Map[String, Option[String]])
      extends GraphBulkLoader {
    var statusOf = Vector.empty[String]
    def submit(r: GraphLoadRequest): Either[StorageError, String] =
      Left(StorageError.Invalid("not used"))
    def status(id: String): Either[StorageError, GraphLoadStatus] = {
      statusOf :+= id
      sources.get(id) match {
        case Some(src) =>
          Right(GraphLoadStatus(id, GraphLoadState.COMPLETED, 0L, Vector.empty, src))
        case None => Left(StorageError.NotFound(id))
      }
    }
    override def listLoads(limit: Int) = Right(ids.take(limit))
  }

  private def scan(
      g: GraphBulkLoader,
      listing: Vector[String],
      watched: Vector[SubmitReconcile.Watched],
      known: Set[String] = Set.empty
  ) = SubmitReconcile.scan(g, RetryPolicy.Default, new RecordingSleeper, listing, watched, known)

  private def w(step: String, source: String, anchors: String*) =
    SubmitReconcile.Watched(step, source, anchors.toSet)

  test("a known load of the folder does not end the window: a late load listed after it is found") {
    // n-late registered after the folder's own resubmit k1 was accepted, but listed after it.
    val listing = Vector("k1", "n-late", "b0")
    val g = Listed(listing, Map("k1" -> Some(Nodes), "n-late" -> Some(Nodes)))
    val s = scan(g, listing, Vector(w("neptune-submit#nodes#001", Nodes, "b0")), Set("k1"))
    assertEquals(
      s.results("neptune-submit#nodes#001"),
      SubmitReconcile.Result.Found(Vector("n-late"))
    )
    assertEquals(g.statusOf, Vector("n-late"), "known loads are skipped, not status-checked")
    // `reconcile` (the immediate rule right after a submit) stops at a known ID instead.
    val r = SubmitReconcile.reconcile(
      g,
      RetryPolicy.Default,
      new RecordingSleeper,
      Nodes,
      Set("k1"),
      Some(Vector("b0"))
    )
    assert(r.isInstanceOf[SubmitReconcile.Result.NotAccepted], r.toString)
  }

  test("one listing decides every folder; each load's status is read once") {
    val listing = Vector("r-late", "n-late", "x1", "b0")
    val g = Listed(
      listing,
      Map("r-late" -> Some(Rels), "n-late" -> Some(Nodes), "x1" -> Some(Other))
    )
    val s = scan(
      g,
      listing,
      Vector(
        w("neptune-submit#nodes#001", Nodes, "b0"),
        w("neptune-submit#relationships#001", Rels, "b0")
      )
    )
    assertEquals(
      s.results("neptune-submit#nodes#001"),
      SubmitReconcile.Result.Found(Vector("n-late"))
    )
    assertEquals(
      s.results("neptune-submit#relationships#001"),
      SubmitReconcile.Result.Found(Vector("r-late"))
    )
    assertEquals(g.statusOf, Vector("r-late", "n-late", "x1"))
    assertEquals(s.statuses.keySet, Set("r-late", "n-late", "x1"))
  }

  test(
    "loads found for one folder are shared out newest first, one per attempt whose window holds it"
  ) {
    // Attempt 001 was submitted before b0 was listed; attempt 002 before b1 was listed.
    val listing = Vector("n2", "n1", "b1", "n0", "b0")
    val g = Listed(
      listing,
      Map("n2" -> Some(Nodes), "n1" -> Some(Nodes), "n0" -> Some(Nodes), "b1" -> Some(Other))
    )
    val watched = Vector(
      w("neptune-submit#nodes#001", Nodes, "b0"),
      w("neptune-submit#nodes#002", Nodes, "b1", "n0", "b0")
    )
    val s = scan(g, listing, watched)
    assertEquals(s.results("neptune-submit#nodes#002"), SubmitReconcile.Result.Found(Vector("n2")))
    // n1 is in both windows, 002 already has one; n0 is only in 001's window.
    assertEquals(
      s.results("neptune-submit#nodes#001"),
      SubmitReconcile.Result.Found(Vector("n1", "n0"))
    )
  }

  test(
    "reach-back: a full listing with no anchor is unresolved; an anchor or a short listing decides"
  ) {
    val limit = ServiceLimits.NeptuneLoadListMax
    val ids = (1 to limit).map(i => s"o$i").toVector
    val g = Listed(ids, ids.map(_ -> Some(Other)).toMap)
    val none = scan(g, ids, Vector(w("s1", Nodes, "before-the-listing")))
    assert(none.results("s1").isInstanceOf[SubmitReconcile.Result.Unresolved], none.toString)
    val anchored = scan(g, ids, Vector(w("s1", Nodes, ids(10))))
    assert(
      anchored.results("s1").isInstanceOf[SubmitReconcile.Result.NotAccepted],
      anchored.toString
    )
    val short = scan(g, ids.take(3), Vector(w("s1", Nodes, "before-the-listing")))
    assert(short.results("s1").isInstanceOf[SubmitReconcile.Result.NotAccepted], short.toString)
  }

  test("a status failure in a folder's window leaves every attempt of THAT folder unresolved") {
    val listing = Vector("gone", "r-late", "b0")
    val g = Listed(listing, Map("r-late" -> Some(Rels)))
    val s = scan(
      g,
      listing,
      Vector(w("n1", Nodes, "b0"), w("n2", Nodes, "b0"), w("r1", Rels, "r-late"))
    )
    assert(s.results("n1").isInstanceOf[SubmitReconcile.Result.Unresolved], s.toString)
    assert(s.results("n2").isInstanceOf[SubmitReconcile.Result.Unresolved], s.toString)
    // The relationships attempt's window ends at its anchor r-late and holds only `gone`: also a
    // status failure, so unresolved as well; with `gone` known it is decided.
    assert(s.results("r1").isInstanceOf[SubmitReconcile.Result.Unresolved], s.toString)
    val s2 = scan(g, listing, Vector(w("r1", Rels, "r-late")), Set("gone"))
    assert(s2.results("r1").isInstanceOf[SubmitReconcile.Result.NotAccepted], s2.toString)
    val noSource = Listed(listing, Map("gone" -> None, "r-late" -> Some(Rels)))
    assert(
      scan(noSource, listing, Vector(w("n1", Nodes, "b0")))
        .results("n1")
        .isInstanceOf[SubmitReconcile.Result.Unresolved]
    )
  }

  test("an attempt record written before storage-loader/8 (no checkedThrough) still reads") {
    val rec = SubmitAttemptRecord(
      NeptuneSubmitAttempt(
        "nodes",
        Nodes,
        "NEW",
        1,
        SubmitOutcome.NOT_ACCEPTED,
        Vector.empty,
        "e",
        Some("s"),
        "d"
      ),
      "{}",
      Some(Vector("b0"))
    )
    val js = ujson.read(org.scholarchain.core.ScholarPickler.write(rec))
    assert(js.obj.contains("checkedThrough"))
    js.obj.remove("checkedThrough")
    assertEquals(
      Contracts.parse[SubmitAttemptRecord](js.render())(using SubmitAttemptRecord.rw),
      Right(rec)
    )
  }

  // ---- loader: a late load already FAILED is recorded, reported and polled, not adopted ---------

  test("a late load of the folder found already FAILED before its resubmit is not adopted") {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 1, _.source.contains("/nodes/"))
    // The late nodes job is the next job started: it FAILS at registration.
    f.graph.failNextLoads(1)
    val r = loader(f).load(location, fullInputs)
    println(
      s"P11-REPAIR-20 PROVENANCE test=late-load-failed-not-adopted source=dblp-derived Phase 7 " +
        s"sample run $RunId rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"passes=${r.status} submitsAccepted=${f.graph.requests.size} " +
        s"reported=${r.neptuneLoadIds.size} accepted=${f.graph.acceptedIds.size}"
    )
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(r.neptuneLoadIds.sorted, f.graph.acceptedIds)
    // load-0001 is the late (FAILED) load; the folder was submitted again as load-0002.
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0002")
    )
    assertEquals(
      ledgerItem(f, "neptune-submit#nodes#001").flatMap(_.string(Tables.Status)),
      Some("RECONCILED")
    )
    val late = r.neptuneSubmitAttempts.filter(_.outcome == SubmitOutcome.RECONCILED)
    assertEquals(late.map(_.loadIds), Vector(Vector("load-0001")))
    assert(late.head.detail.contains("polled: Neptune FAILED"), late.head.detail)
    assertEquals(r.ruleVersion, "storage-loader/10")
  }
}
