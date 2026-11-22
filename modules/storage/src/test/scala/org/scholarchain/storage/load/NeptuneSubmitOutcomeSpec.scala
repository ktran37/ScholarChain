package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.{Contracts, ScholarPickler}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-06 (review round 1 finding P11-R1-07): a Neptune bulk-load submit whose response is
  * lost after Neptune accepted it. The Neptune loader has no client token, so a blind retry submits
  * the same folder again and the first accepted load is never recorded or polled. These tests use
  * the real Phase 7 sample (`TestKit.realFiles`) through the in-memory fakes; the fault is injected
  * by `RecordingGraphBulkLoader.loseNextResponses`, which accepts the job and then answers
  * `Transient`.
  */
class NeptuneSubmitOutcomeSpec extends FunSuite {

  private def bySource(f: Fakes): Map[String, Int] =
    f.graph.requests.groupBy(_.source).view.mapValues(_.size).toMap

  private def stepStatus(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string(Tables.Status))

  /** A bulk loader that exposes only `submit` and `status` (no load listing). */
  private def submitAndStatusOnly(f: Fakes): GraphBulkLoader = new GraphBulkLoader {
    def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
    def status(id: String): Either[StorageError, GraphLoadStatus] = f.graph.status(id)
  }

  test("a submit whose response is lost after acceptance is reconciled, not submitted again") {
    val f = seeded()
    f.graph.loseNextResponses(1)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2, f.graph.requests.map(_.source).toString)
    assertEquals(bySource(f).values.max, 1, "one submit per staged folder")
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002"))
    assert(
      f.graph.acceptedIds.forall(r.neptuneLoadIds.contains),
      s"unreported accepted loads: ${f.graph.acceptedIds.filterNot(r.neptuneLoadIds.contains)}"
    )
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("LOADED"))
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0001")
    )
  }

  test("a lost response on the RESUME after a FAILED load is reconciled to the RESUME load") {
    val f = seeded()
    f.graph.failNextLoads(1) // the nodes NEW load fails
    f.graph.loseNextResponses(1, _.mode == LoadMode.RESUME)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(
      f.graph.requests.map(q => (q.source.contains("/nodes/"), q.mode)),
      Vector((true, LoadMode.NEW), (true, LoadMode.RESUME), (false, LoadMode.NEW))
    )
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0002")
    )
  }

  test(
    "a loader that cannot list loads leaves the unknown outcome unresolved: no resubmit, no COMPLETED"
  ) {
    val f = seeded()
    f.graph.loseNextResponses(1)
    val lossy = submitAndStatusOnly(f)
    val r1 = new RunLoader(f.ports.copy(graph = lossy), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 1, "the folder is not submitted again")
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("SUBMIT_UNKNOWN"))
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("UNKNOWN"))
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    assertEquals(f.objects.keys("test-curated", "reports/load-reports/"), Vector.empty)
    val failed = r1.entries.filter(e => e.target == "NEPTUNE" && e.status == EntryStatus.FAILED)
    assert(failed.exists(_.detail.contains("submit outcome unknown")), failed.toString)

    // The next pass with a loader that lists loads finds the accepted load and records it.
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(bySource(f).values.max, 1)
    assert(f.graph.acceptedIds.forall(r2.neptuneLoadIds.contains), r2.neptuneLoadIds.toString)
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("RECONCILED"))
    assertEquals(
      ledgerItem(f, "neptune-submit#nodes#001").flatMap(_.string("loadId")),
      Some("load-0001")
    )
  }

  test("a transient refusal that Neptune did not accept is submitted again (regression)") {
    val f = seeded()
    f.graph.transientNext(1)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(f.graph.acceptedIds, r.neptuneLoadIds)
  }

  // ---- report and ledger accounting (new in storage-loader/6) ----------------------------------

  private def attemptRecord(f: Fakes, step: String): SubmitAttemptRecord =
    ledgerItem(f, step)
      .flatMap(_.string("detail"))
      .flatMap(d => Contracts.parse[SubmitAttemptRecord](d)(using SubmitAttemptRecord.rw).toOption)
      .getOrElse(fail(s"no attempt record in $step"))

  private def summary(r: LoadReport) =
    r.neptuneSubmitAttempts.map(a =>
      (a.kind, a.mode, a.attempt, a.outcome, a.loadIds, a.ledgerStep)
    )

  private def storedReport(f: Fakes): LoadReport = {
    val keys = f.objects.keys("test-curated", "reports/load-reports/")
    assertEquals(keys.size, 1, keys.toString)
    val bytes = f.objects.get(ObjectKey.of("test-curated", keys.head).toOption.get).toOption.get
    Contracts
      .parse[LoadReport](new String(bytes.bytes, "UTF-8"))(using LoadReport.rw)
      .fold(v => fail(v.toString), identity)
  }

  test("the lost-response attempt is in the ledger and in the stored load report") {
    val f = seeded()
    f.graph.loseNextResponses(1)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    val expected = Vector(
      (
        "nodes",
        "NEW",
        1,
        SubmitOutcome.RECONCILED,
        Vector("load-0001"),
        Some("neptune-submit#nodes#001")
      ),
      ("relationships", "NEW", 1, SubmitOutcome.ACCEPTED, Vector("load-0002"), None)
    )
    assertEquals(summary(r), expected)
    assertEquals(summary(storedReport(f)), expected)
    val rec = attemptRecord(f, "neptune-submit#nodes#001")
    assertEquals(rec.attempt.outcome, SubmitOutcome.RECONCILED)
    assertEquals(rec.listedBefore, Some(Vector.empty), "the listing taken before the submit")
    assert(rec.attempt.error.contains("response lost"), rec.attempt.error)
    assert(rec.request.contains(rec.attempt.source), rec.request)
    assertEquals(stepStatus(f, "neptune-submit#nodes#002"), None)
    assertEquals(stepStatus(f, "neptune-submit#relationships#001"), None)
    assertEquals(r.ruleVersion, "storage-loader/13")
  }

  test("a proven non-acceptance is recorded NOT_ACCEPTED, then submitted again after the backoff") {
    val f = seeded()
    f.graph.transientNext(1)
    val sleeper = new RecordingSleeper
    val r = loader(f, sleeper = sleeper).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(
      summary(r),
      Vector(
        (
          "nodes",
          "NEW",
          1,
          SubmitOutcome.NOT_ACCEPTED,
          Vector.empty,
          Some("neptune-submit#nodes#001")
        ),
        ("nodes", "NEW", 2, SubmitOutcome.ACCEPTED, Vector("load-0001"), None),
        ("relationships", "NEW", 1, SubmitOutcome.ACCEPTED, Vector("load-0002"), None)
      )
    )
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    assert(sleeper.slept.contains(RetryPolicy.Default.delayBefore(2)), sleeper.slept.toString)
  }

  test("transient refusals up to the retry bound leave the run PARTIAL; the next pass submits") {
    val f = seeded()
    f.graph.transientNext(RetryPolicy.Default.maxAttempts)
    val r1 = loader(f).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.size, 0)
    assertEquals(
      (1 to RetryPolicy.Default.maxAttempts).map(n =>
        stepStatus(f, f"neptune-submit#nodes#$n%03d")
      ),
      Vector.fill(RetryPolicy.Default.maxAttempts)(Some("NOT_ACCEPTED"))
    )
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("SUBMIT_UNKNOWN"))
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(
      summary(r2).map(a => (a._1, a._4)),
      Vector(
        ("nodes", SubmitOutcome.NOT_ACCEPTED),
        ("nodes", SubmitOutcome.ACCEPTED),
        ("relationships", SubmitOutcome.ACCEPTED)
      )
    )
  }

  test("an attempt already RECONCILED in the ledger is adopted without a listing (crash path)") {
    val f = seeded()
    f.graph.loseNextResponses(1)
    val lossy = submitAndStatusOnly(f)
    def run() = new RunLoader(f.ports.copy(graph = lossy), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(run().status, RunStatus.PARTIAL)
    // As if a pass had reconciled the attempt and crashed before recording the Neptune step.
    val name = "neptune-submit#nodes#001"
    val rec = attemptRecord(f, name)
    val hash = ledgerItem(f, name).flatMap(_.string(Tables.ContentHash)).get
    val ledger =
      new RunLedger(
        f.tables,
        physical(Tables.RunLedger),
        () => Now,
        RetryPolicy.Default,
        new RecordingSleeper
      )
    val reconciled = rec.copy(attempt =
      rec.attempt.copy(outcome = SubmitOutcome.RECONCILED, loadIds = Vector("load-0001"))
    )
    assert(
      ledger
        .record(
          RunId,
          name,
          "RECONCILED",
          hash,
          ScholarPickler.write(reconciled),
          Some("load-0001")
        )
        .isRight
    )
    val r2 = run()
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(r2.neptuneLoadIds, Vector("load-0001", "load-0002"))
  }

  test("15c mirror: a wrapper that also forwards listLoads leaves no unreported accepted load") {
    val f = seeded()
    var lose = 1
    var applied = Vector.empty[String]
    val lossy = new GraphBulkLoader {
      def submit(r: GraphLoadRequest): Either[StorageError, String] = {
        val out = f.graph.submit(r)
        out.foreach(id => applied :+= id)
        if (lose > 0 && out.isRight) {
          lose -= 1; Left(StorageError.Transient("neptune-loader", "timeout: response lost"))
        } else out
      }
      def status(id: String) = f.graph.status(id)
      override def listLoads(limit: Int) = f.graph.listLoads(limit)
    }
    val r = new RunLoader(f.ports.copy(graph = lossy), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    val orphans = applied.filterNot(r.neptuneLoadIds.contains)
    println(
      s"P11-REPAIR-06 15c-mirror: submits=${f.graph.requests.size} folders=${bySource(f).size} " +
        s"maxSubmitsPerFolder=${bySource(f).values.max} loadIdsReported=${r.neptuneLoadIds.size} " +
        s"unreportedAcceptedLoads=${orphans.size}"
    )
    assertEquals((f.graph.requests.size, bySource(f).values.max, orphans.size), (2, 1, 0))
  }

  test("a load report stored before storage-loader/6 (no neptuneSubmitAttempts) still reads") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    val js = ujson.read(ScholarPickler.write(storedReport(f)))
    js.obj.remove("neptuneSubmitAttempts")
    val back = Contracts.parse[LoadReport](js.render())(using LoadReport.rw)
    assertEquals(back.map(_.neptuneSubmitAttempts), Right(Vector.empty))
    assertEquals(back.map(_.neptuneLoadIds), Right(r.neptuneLoadIds))
  }

  // ---- SubmitReconcile rules ------------------------------------------------------------------

  private val Src = "s3://b/graph/neptune-load/run-x/nodes/aaaa/"
  private val Other = "s3://b/graph/neptune-load/run-y/nodes/bbbb/"

  /** A loader that lists `ids` and reports `sources` (`None` value: status without a source). */
  private final class Listed(
      ids: Vector[String],
      sources: Map[String, Option[String]],
      listing: Option[Either[StorageError, Vector[String]]] = None
  ) extends GraphBulkLoader {
    var lists = 0
    def submit(r: GraphLoadRequest): Either[StorageError, String] =
      Left(StorageError.Invalid("not used"))
    def status(id: String): Either[StorageError, GraphLoadStatus] =
      sources.get(id) match {
        case Some(src) =>
          Right(GraphLoadStatus(id, GraphLoadState.COMPLETED, 0L, Vector.empty, src))
        case None => Left(StorageError.NotFound(id))
      }
    override def listLoads(limit: Int): Either[StorageError, Vector[String]] = {
      lists += 1; listing.getOrElse(Right(ids.take(limit)))
    }
  }

  private def rec(g: GraphBulkLoader, known: Set[String], before: Option[Vector[String]] = None) =
    SubmitReconcile.reconcile(g, RetryPolicy.Default, new RecordingSleeper, Src, known, before)

  test("reconcile: the newer load of the folder is found; older ones past a known ID are not") {
    val g = Listed(
      Vector("n1", "x1", "k1", "old-same"),
      Map("n1" -> Some(Src), "x1" -> Some(Other), "k1" -> Some(Src), "old-same" -> Some(Src))
    )
    assertEquals(rec(g, Set("k1")), SubmitReconcile.Result.Found(Vector("n1")))
    val none = Listed(Vector("x1", "k1", "old-same"), Map("x1" -> Some(Other), "k1" -> Some(Src)))
    assert(rec(none, Set("k1")).isInstanceOf[SubmitReconcile.Result.NotAccepted], "anchored on k1")
  }

  test("reconcile: several newer loads of the folder are all found, most recent first") {
    val g = Listed(Vector("n2", "n1", "b1"), Map("n2" -> Some(Src), "n1" -> Some(Src)))
    assertEquals(
      rec(g, Set.empty, Some(Vector("b1"))),
      SubmitReconcile.Result.Found(Vector("n2", "n1"))
    )
  }

  test(
    "reconcile: a full listing with no anchor is unresolved; an anchor from `before` proves it"
  ) {
    val limit = ServiceLimits.NeptuneLoadListMax
    val ids = (1 to limit).map(i => s"o$i").toVector
    val g = Listed(ids, ids.map(_ -> Some(Other)).toMap)
    assert(
      rec(g, Set.empty).isInstanceOf[SubmitReconcile.Result.Unresolved],
      rec(g, Set.empty).toString
    )
    val anchored = rec(g, Set.empty, Some(ids.drop(1)))
    assert(anchored.isInstanceOf[SubmitReconcile.Result.NotAccepted], anchored.toString)
    val short = Listed(ids.take(3), ids.map(_ -> Some(Other)).toMap)
    assert(rec(short, Set.empty).isInstanceOf[SubmitReconcile.Result.NotAccepted], "whole history")
  }

  test("reconcile: a newer load without a source, an unknown load, or no listing is unresolved") {
    val noSource = Listed(Vector("n1"), Map("n1" -> None))
    assert(rec(noSource, Set.empty).isInstanceOf[SubmitReconcile.Result.Unresolved])
    val gone = Listed(Vector("n1"), Map.empty)
    assert(rec(gone, Set.empty).isInstanceOf[SubmitReconcile.Result.Unresolved])
    val down = Listed(
      Vector.empty,
      Map.empty,
      Some(Left(StorageError.Transient("neptune-loader", "503")))
    )
    assert(rec(down, Set.empty).isInstanceOf[SubmitReconcile.Result.Unresolved])
    assertEquals(
      down.lists,
      RetryPolicy.Default.maxAttempts,
      "a transient listing is retried, bounded"
    )
  }

  test("the fake lists most recent first within 1..NeptuneLoadListMax and reports each source") {
    val f = seeded()
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
    assertEquals(f.graph.listLoads(10), Right(Vector("load-0002", "load-0001")))
    assertEquals(f.graph.listLoads(1), Right(Vector("load-0002")))
    assert(f.graph.listLoads(0).isLeft && f.graph.listLoads(101).isLeft)
    assertEquals(f.graph.status("load-0001").map(_.source), Right(Some(f.graph.requests(0).source)))
  }
}
