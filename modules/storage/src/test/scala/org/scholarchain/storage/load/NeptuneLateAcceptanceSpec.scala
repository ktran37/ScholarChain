package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.{Contracts, LoadTarget, OutputFormat}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-17 (review round 2 finding P11-R2-01). Two gaps left by P11-REPAIR-06:
  *
  *   1. Late acceptance: a submit times out on the client while the request is still in flight, and
  *      Neptune registers the load only after the reconciliation listing. The attempt is decided
  *      NOT_ACCEPTED, the folder is submitted again with mode NEW, and the late load is never
  *      recorded, reported or polled. The fault is `RecordingGraphBulkLoader.acceptLate`.
  *   2. A `SUBMIT_UNKNOWN` Neptune step whose set hash differs from the current staged set (the
  *      relationships set gains AFFILIATED_WITH once its enrichment is curated): the stored UNKNOWN
  *      attempt was never reconciled.
  *
  * On the real Phase 7 sample (`TestKit.realFiles`) through the in-memory fakes.
  */
class NeptuneLateAcceptanceSpec extends FunSuite {

  private def bySource(f: Fakes): Map[String, Int] =
    f.graph.requests.groupBy(_.source).view.mapValues(_.size).toMap

  private def stepStatus(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string(Tables.Status))

  private def stepLoadId(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string("loadId"))

  private def attemptRecord(f: Fakes, step: String): SubmitAttemptRecord =
    ledgerItem(f, step)
      .flatMap(_.string("detail"))
      .flatMap(d => Contracts.parse[SubmitAttemptRecord](d)(using SubmitAttemptRecord.rw).toOption)
      .getOrElse(fail(s"no attempt record in $step"))

  private def summary(r: LoadReport) =
    r.neptuneSubmitAttempts.map(a =>
      (a.kind, a.mode, a.attempt, a.outcome, a.loadIds, a.ledgerStep)
    )

  private def storedReports(f: Fakes): Vector[LoadReport] =
    f.objects.keys("test-curated", "reports/load-reports/").map { k =>
      val bytes = f.objects.get(ObjectKey.of("test-curated", k).toOption.get).toOption.get
      Contracts
        .parse[LoadReport](new String(bytes.bytes, "UTF-8"))(using LoadReport.rw)
        .fold(v => fail(v.toString), identity)
    }

  /** A bulk loader that exposes only `submit` and `status` (no load listing). */
  private def submitAndStatusOnly(f: Fakes): GraphBulkLoader = new GraphBulkLoader {
    def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
    def status(id: String): Either[StorageError, GraphLoadStatus] = f.graph.status(id)
  }

  private def provenance(test: String, f: Fakes, reports: Vector[LoadReport]): Unit = {
    val reported = reports.flatMap(_.neptuneLoadIds).toSet
    println(
      s"P11-REPAIR-17 PROVENANCE test=$test source=dblp-derived Phase 7 sample run $RunId " +
        s"(TestKit.realFiles) rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"submitsAccepted=${f.graph.requests.size} folders=${bySource(f).size} " +
        s"maxSubmitsPerFolder=${if (bySource(f).isEmpty) 0 else bySource(f).values.max} " +
        s"lateInFlight=${f.graph.lateInFlight} " +
        s"unreportedAcceptedLoads=${f.graph.acceptedIds.count(id => !reported(id))} " +
        s"listings=${f.graph.listCalls}"
    )
  }

  // ---- part 1: late acceptance ----------------------------------------------------------------

  test("late acceptance within one pass: found before the resubmit, recorded, reported, polled") {
    val f = seeded()
    // The nodes submit times out; Neptune registers it after the reconciliation listing.
    f.graph.acceptLate(1, afterListings = 1, _.source.contains("/nodes/"))
    val r = loader(f).load(location, fullInputs)
    provenance("late-in-pass", f, Vector(r))
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.lateInFlight, 0)
    assertEquals(f.graph.requests.size, 2, f.graph.requests.map(_.source).toString)
    assertEquals(bySource(f).values.max, 1, "one load per staged folder")
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002"))
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("LOADED"))
    assertEquals(stepLoadId(f, RunLedger.neptuneStep("nodes")), Some("load-0001"))
    assert(f.graph.statusIds.count(_ == "load-0001") >= 2, "attributed, then polled")
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#001"), Some("load-0001"))
    val rec = attemptRecord(f, "neptune-submit#nodes#001")
    assertEquals(rec.attempt.loadIds, Vector("load-0001"))
    assert(rec.attempt.detail.contains("late"), rec.attempt.detail)
    val expected = Vector(
      (
        "nodes",
        "NEW",
        1,
        SubmitOutcome.NOT_ACCEPTED,
        Vector.empty[String],
        Some("neptune-submit#nodes#001")
      ),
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
    assertEquals(storedReports(f).map(summary), Vector(expected))
    assertEquals(stepStatus(f, "neptune-submit#nodes#002"), None)
    assertEquals(r.ruleVersion, "storage-loader/13")
  }

  test("late acceptance after the retry bound: the next pass adopts it instead of submitting") {
    val f = seeded()
    val max = RetryPolicy.Default.maxAttempts
    f.graph.transientNext(max - 1) // attempts 1 .. max-1: refused, nothing accepted
    f.graph.acceptLate(1, afterListings = Int.MaxValue) // attempt max: still in flight
    val r1 = loader(f).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 0)
    assertEquals(
      (1 to max).map(n => stepStatus(f, f"neptune-submit#nodes#$n%03d")),
      Vector.fill(max)(Some("NOT_ACCEPTED"))
    )
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("SUBMIT_UNKNOWN"))

    f.graph.registerLateNow() // Neptune registers the in-flight request between the passes
    assertEquals(f.graph.acceptedIds, Vector("load-0001"))
    val r2 = loader(f).load(location, fullInputs)
    provenance("late-across-passes", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2, f.graph.requests.map(_.source).toString)
    assertEquals(bySource(f).values.max, 1, "the folder is not submitted again")
    assertEquals(r2.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(stepLoadId(f, RunLedger.neptuneStep("nodes")), Some("load-0001"))
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("LOADED"))
    // Attributed to the newest NOT_ACCEPTED attempt whose window holds it (here the true one).
    assertEquals(stepStatus(f, f"neptune-submit#nodes#$max%03d"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, f"neptune-submit#nodes#$max%03d"), Some("load-0001"))
    assertEquals(
      (1 until max).map(n => stepStatus(f, f"neptune-submit#nodes#$n%03d")),
      Vector.fill(max - 1)(Some("NOT_ACCEPTED"))
    )
    assertEquals(
      summary(r2).filter(_._4 == SubmitOutcome.RECONCILED).map(_._5),
      Vector(Vector("load-0001"))
    )
  }

  test("the late-acceptance check cannot list loads: the folder is not submitted again") {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 1, _.source.contains("/nodes/"))
    var submits = 0
    var listings = 0
    // Lists twice (before the submit, the reconciliation), then the listing is unavailable.
    val flaky = new GraphBulkLoader {
      def submit(r: GraphLoadRequest): Either[StorageError, String] = {
        submits += 1; f.graph.submit(r)
      }
      def status(id: String) = f.graph.status(id)
      override def listLoads(limit: Int) = {
        listings += 1
        if (listings <= 2) f.graph.listLoads(limit)
        else Left(StorageError.Transient("neptune-loader", "503 listing unavailable"))
      }
    }
    val r1 = new RunLoader(f.ports.copy(graph = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assertEquals(submits, 1, "no resubmit while a late load cannot be excluded")
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some("SUBMIT_UNKNOWN"))
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    assertEquals(stepStatus(f, "neptune-submit#nodes#002"), None)
    val failed = r1.entries.filter(e => e.target == "NEPTUNE" && e.status == EntryStatus.FAILED)
    assert(failed.exists(_.detail.contains("late-acceptance check")), failed.toString)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))

    // The next pass lists again: Neptune has registered the late load by now; it is adopted.
    val r2 = loader(f).load(location, fullInputs)
    provenance("late-check-unavailable", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(bySource(f).values.max, 1)
    assertEquals(f.graph.requests.size, 2)
    assertEquals(r2.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("RECONCILED"))
  }

  test("the P11-REPAIR-06 paths are unchanged: no late load, a proven non-acceptance resubmits") {
    val f = seeded()
    f.graph.transientNext(1)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002"))
    assertEquals(
      summary(r).map(a => (a._1, a._3, a._4)),
      Vector(
        ("nodes", 1, SubmitOutcome.NOT_ACCEPTED),
        ("nodes", 2, SubmitOutcome.ACCEPTED),
        ("relationships", 1, SubmitOutcome.ACCEPTED)
      )
    )
  }

  // ---- part 2: SUBMIT_UNKNOWN with another set hash --------------------------------------------

  /** Pass 1 without the curated enrichment (AFFILIATED_WITH withheld) through a loader that cannot
    * list: the relationships submit is accepted, its response lost, and the outcome stays unknown.
    */
  private def unknownForWithheldSet(f: Fakes): (LoadReport, String) = {
    f.graph.loseNextResponses(1, _.source.contains("/relationships/"))
    val r1 =
      new RunLoader(f.ports.copy(graph = submitAndStatusOnly(f)), settings(), new RecordingSleeper)
        .load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(
      entry(r1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.WITHHELD
    )
    val step = RunLedger.neptuneStep("relationships")
    assertEquals(stepStatus(f, step), Some("SUBMIT_UNKNOWN"))
    assertEquals(stepStatus(f, "neptune-submit#relationships#001"), Some("UNKNOWN"))
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002"))
    val oldHash = ledgerItem(f, step).flatMap(_.string(Tables.ContentHash)).get
    (r1, oldHash)
  }

  test(
    "SUBMIT_UNKNOWN of a superseded set: its attempt is reconciled against its own folder first"
  ) {
    val f = seeded()
    val (r1, oldHash) = unknownForWithheldSet(f)
    val oldSource = attemptRecord(f, "neptune-submit#relationships#001").attempt.source
    val r2 = loader(f).load(location, fullInputs)
    provenance("superseded-unknown-reconciled", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    // The old attempt is reconciled to the lost load and keeps its own set hash.
    assertEquals(stepStatus(f, "neptune-submit#relationships#001"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, "neptune-submit#relationships#001"), Some("load-0002"))
    assertEquals(
      ledgerItem(f, "neptune-submit#relationships#001").flatMap(_.string(Tables.ContentHash)),
      Some(oldHash)
    )
    // The new set (another folder) is submitted once; every accepted load is reported.
    val newHash = ledgerItem(f, RunLedger.neptuneStep("relationships"))
      .flatMap(_.string(Tables.ContentHash))
      .get
    assertNotEquals(newHash, oldHash)
    assertEquals(bySource(f).values.max, 1)
    assertEquals(f.graph.requests.size, 3)
    assertEquals(f.graph.requests(1).source, oldSource)
    assertNotEquals(f.graph.requests(2).source, oldSource)
    assertEquals(r2.neptuneLoadIds, Vector("load-0002", "load-0003"))
    val reported = (r1.neptuneLoadIds ++ r2.neptuneLoadIds).toSet
    assertEquals(f.graph.acceptedIds.filterNot(reported), Vector.empty)
    assertEquals(
      summary(r2).filter(_._1 == "relationships").map(a => (a._4, a._5, a._6)),
      Vector(
        (
          SubmitOutcome.RECONCILED,
          Vector("load-0002"),
          Some("neptune-submit#relationships#001")
        ),
        (SubmitOutcome.ACCEPTED, Vector("load-0003"), None)
      )
    )
    assertEquals(stepLoadId(f, RunLedger.neptuneStep("relationships")), Some("load-0003"))
    assertEquals(stepStatus(f, RunLedger.neptuneStep("relationships")), Some("LOADED"))
  }

  test("SUBMIT_UNKNOWN of a superseded set that cannot be reconciled: PARTIAL, nothing submitted") {
    val f = seeded()
    val (r1, oldHash) = unknownForWithheldSet(f)
    val r2 =
      new RunLoader(f.ports.copy(graph = submitAndStatusOnly(f)), settings(), new RecordingSleeper)
        .load(location, fullInputs)
    assertEquals(r2.status, RunStatus.PARTIAL, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2, "the new set is not submitted")
    val step = RunLedger.neptuneStep("relationships")
    assertEquals(stepStatus(f, step), Some("SUBMIT_UNKNOWN"))
    assertEquals(ledgerItem(f, step).flatMap(_.string(Tables.ContentHash)), Some(oldHash))
    assertEquals(stepStatus(f, "neptune-submit#relationships#001"), Some("UNKNOWN"))
    val failed = r2.entries.filter(e => e.target == "NEPTUNE" && e.status == EntryStatus.FAILED)
    assert(failed.nonEmpty && failed.forall(_.detail.contains("superseded")), failed.toString)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))

    // A pass that can list reconciles it and then loads the new set.
    val r3 = loader(f).load(location, fullInputs)
    provenance("superseded-unknown-refused-then-reconciled", f, Vector(r1, r2, r3))
    assertEquals(r3.status, RunStatus.COMPLETED, r3.entries.map(e => e.name -> e.status).toString)
    assertEquals(stepStatus(f, "neptune-submit#relationships#001"), Some("RECONCILED"))
    assertEquals(f.graph.requests.size, 3)
    assert(r3.neptuneLoadIds.contains("load-0002"), r3.neptuneLoadIds.toString)
  }
}
