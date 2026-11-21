package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.Contracts
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-20 (continuation of review finding P11-R2-01; test-engineer evidence P11-REPAIR-19
  * R19-b1). Under `storage-loader/7` the late-acceptance check ran only before the next submit of
  * the SAME folder. A timed-out submit that Neptune registers after its folder was submitted again
  * (late acceptance after the resubmit) stayed in no load report and was never polled, although it
  * shows in the listing taken before the other folder's submit, or in a listing taken after the
  * last submit. Example R19-b1 trace (late=1, after=2): `ls T(nodes) ls ls A(nodes load-0001) ls
  * L(nodes load-0002) A(rels load-0003)`.
  *
  * The fault is `RecordingGraphBulkLoader.acceptLate(n, afterListings)`: the submit answers
  * `Transient` at once and Neptune registers the job only at the `afterListings + 1`-th listing
  * after it. On the real Phase 7 sample (`TestKit.realFiles`) through the in-memory fakes; the
  * expected guarantee is the one stated in `RunLoader.neptuneSet` (`storage-loader/8`).
  */
class NeptuneLateSweepSpec extends FunSuite {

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

  /** The `checkedThrough` field of a stored attempt record, read as JSON. */
  private def checkedThrough(f: Fakes, step: String): Option[Vector[String]] =
    ledgerItem(f, step)
      .flatMap(_.string("detail"))
      .flatMap(d => ujson.read(d).obj.get("checkedThrough"))
      .flatMap(v => if (v.isNull) None else Some(v.arr.map(_.str).toVector))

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

  private val nodesOnly: GraphLoadRequest => Boolean = _.source.contains("/nodes/")

  private def provenance(test: String, f: Fakes, reports: Vector[LoadReport]): Unit = {
    val reported = reports.flatMap(_.neptuneLoadIds).toSet
    println(
      s"P11-REPAIR-20 PROVENANCE test=$test source=dblp-derived Phase 7 sample run $RunId " +
        s"(TestKit.realFiles) rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"passes=${reports.map(_.status).mkString(",")} submitsAccepted=${f.graph.requests.size} " +
        s"folders=${bySource(f).size} lateInFlight=${f.graph.lateInFlight} " +
        s"unreportedAcceptedLoads=${f.graph.acceptedIds.count(id => !reported(id))} " +
        s"unpolledAcceptedLoads=${f.graph.acceptedIds.count(id => !f.graph.statusIds.contains(id))} " +
        s"listings=${f.graph.listCalls}"
    )
  }

  // ---- R19-b1 traces ---------------------------------------------------------------------------

  test(
    "R19-b1 late=1 after=2: a late nodes load registered after the nodes resubmit is found in the " +
      "listing before the relationships submit, recorded, reported and polled"
  ) {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 2, nodesOnly)
    val r = loader(f).load(location, fullInputs)
    provenance("r19b1-late1-after2", f, Vector(r))
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.lateInFlight, 0)
    // The trace of R19-b1: the nodes folder was submitted again before its late load registered.
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(f.graph.requests.map(q => nodesOnly(q)), Vector(true, true, false))
    assertEquals(r.neptuneLoadIds.sorted, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#001"), Some("load-0002"))
    assert(attemptRecord(f, "neptune-submit#nodes#001").attempt.detail.contains("accepted late"))
    // The load of record stays the resubmit; the late one is polled as well (attributed, polled).
    assertEquals(stepLoadId(f, RunLedger.neptuneStep("nodes")), Some("load-0001"))
    assert(f.graph.statusIds.count(_ == "load-0002") >= 2, f.graph.statusIds.toString)
    val expected = Vector(
      (
        "nodes",
        "NEW",
        1,
        SubmitOutcome.NOT_ACCEPTED,
        Vector.empty[String],
        Some("neptune-submit#nodes#001")
      ),
      ("nodes", "NEW", 2, SubmitOutcome.ACCEPTED, Vector("load-0001"), None),
      (
        "nodes",
        "NEW",
        1,
        SubmitOutcome.RECONCILED,
        Vector("load-0002"),
        Some("neptune-submit#nodes#001")
      ),
      ("relationships", "NEW", 1, SubmitOutcome.ACCEPTED, Vector("load-0003"), None)
    )
    assertEquals(summary(r), expected)
    assertEquals(storedReports(f).map(summary), Vector(expected))
    assertEquals(r.ruleVersion, "storage-loader/12")
  }

  test(
    "R19-b1 late=1 after=3: a late nodes load registered after every submit is found in the final " +
      "listing of the pass, recorded, reported and polled"
  ) {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 3, nodesOnly)
    val r = loader(f).load(location, fullInputs)
    provenance("r19b1-late1-after3", f, Vector(r))
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.lateInFlight, 0, "the final listing registers it")
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(r.neptuneLoadIds.sorted, f.graph.acceptedIds)
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#001"), Some("load-0003"))
    assert(f.graph.statusIds.count(_ == "load-0003") >= 2, f.graph.statusIds.toString)
    assertEquals(
      summary(r).last,
      (
        "nodes",
        "NEW",
        1,
        SubmitOutcome.RECONCILED,
        Vector("load-0003"),
        Some("neptune-submit#nodes#001")
      )
    )
    assert(
      r.neptuneSubmitAttempts.last.detail.contains("final load listing"),
      r.neptuneSubmitAttempts.last.detail
    )
    assertEquals(storedReports(f).flatMap(_.neptuneLoadIds).sorted, f.graph.acceptedIds)
  }

  test(
    "R19-b1 late=2 after=2: the second late nodes load (registered after the relationships " +
      "submit) is found in the final listing; both late loads are reported and polled"
  ) {
    val f = seeded()
    f.graph.acceptLate(2, afterListings = 2, nodesOnly)
    val r = loader(f).load(location, fullInputs)
    provenance("r19b1-late2-after2", f, Vector(r))
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.lateInFlight, 0)
    assertEquals(f.graph.acceptedIds.size, 3)
    assertEquals(r.neptuneLoadIds.sorted, f.graph.acceptedIds)
    assert(f.graph.acceptedIds.forall(f.graph.statusIds.contains), f.graph.statusIds.toString)
    assertEquals(
      Vector(1, 2).map(n => stepStatus(f, f"neptune-submit#nodes#$n%03d")),
      Vector(Some("RECONCILED"), Some("RECONCILED"))
    )
  }

  test(
    "R19-b1 late=1 after=4 (remaining window): a load registered after the final listing is not " +
      "seen; the final listing reached back past the attempt and is recorded"
  ) {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 4, nodesOnly)
    val r = loader(f).load(location, fullInputs)
    provenance("r19b1-late1-after4-residual", f, Vector(r))
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.lateInFlight, 1, "registers only after the final listing")
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    // The final listing is stored with the attempt: it reached back past the attempt's submit.
    assertEquals(
      checkedThrough(f, "neptune-submit#nodes#001"),
      Some(Vector("load-0002", "load-0001"))
    )
  }

  // ---- the run is not COMPLETED while a late load cannot be excluded ---------------------------

  test("the final listing is unavailable: the run is PARTIAL, the next pass completes") {
    val f = seeded()
    f.graph.transientNext(1) // nodes attempt 1: NOT_ACCEPTED (a late registration stays possible)
    var listings = 0
    // Listings 1-4: before the nodes submit, the reconciliation, before the nodes resubmit, before
    // the relationships submit. Every later listing is unavailable.
    val flaky = new GraphBulkLoader {
      def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
      def status(id: String) = f.graph.status(id)
      override def listLoads(limit: Int) = {
        listings += 1
        if (listings <= 4) f.graph.listLoads(limit)
        else Left(StorageError.Transient("neptune-loader", "503 listing unavailable"))
      }
    }
    val r1 = new RunLoader(f.ports.copy(graph = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    assert(r1.refusal.isEmpty, r1.refusal.toString)
    val run = ledgerItem(f, RunLedger.RunStep).flatMap(_.string("detail")).getOrElse("")
    assert(run.contains("late-acceptance sweep"), run)

    val r2 = loader(f).load(location, fullInputs)
    provenance("final-listing-unavailable", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 2, "nothing submitted again")
  }

  test("a late load found by the final listing that is still running keeps the run PARTIAL") {
    val f = seeded()
    f.graph.acceptLate(1, afterListings = 3, nodesOnly)
    var running = true
    // load-0003 is the late nodes load; Neptune reports it IN_PROGRESS while `running`.
    val slow = new GraphBulkLoader {
      def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
      def status(id: String) =
        f.graph
          .status(id)
          .map(s =>
            if (running && id == "load-0003") s.copy(state = GraphLoadState.IN_PROGRESS) else s
          )
      override def listLoads(limit: Int) = f.graph.listLoads(limit)
    }
    val r1 = new RunLoader(f.ports.copy(graph = slow), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assert(r1.neptuneLoadIds.contains("load-0003"), r1.neptuneLoadIds.toString)
    val run = ledgerItem(f, RunLedger.RunStep).flatMap(_.string("detail")).getOrElse("")
    assert(run.contains("load-0003") && run.contains("IN_PROGRESS"), run)
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))

    running = false
    val r2 = new RunLoader(f.ports.copy(graph = slow), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    provenance("late-load-still-running", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 3)
    assert(r2.neptuneLoadIds.contains("load-0003"), "the stored report names the late load")
    assertEquals(storedReports(f).map(_.neptuneLoadIds.contains("load-0003")), Vector(true))
  }

  // ---- the sweep over the R19-b1 grid ----------------------------------------------------------

  test(
    "every load Neptune registered by the final listing of the completing pass is reported and " +
      "polled (late in 1..2, after in 0..12)"
  ) {
    val rows = for (late <- Vector(1, 2); after <- (0 to 12).toVector) yield {
      val f = seeded()
      f.graph.acceptLate(late, afterListings = after, nodesOnly)
      var reports = Vector.empty[LoadReport]
      while (reports.size < 3 && !reports.lastOption.exists(_.status == RunStatus.COMPLETED))
        reports :+= loader(f).load(location, fullInputs)
      val visible = f.graph.acceptedIds // registered by the last listing of the last pass
      val inFlight = f.graph.lateInFlight
      val reported = reports.flatMap(_.neptuneLoadIds).toSet
      val unreported = visible.filterNot(reported)
      val unpolled = visible.filterNot(f.graph.statusIds.contains)
      println(
        s"P11-REPAIR-20 PROVENANCE grid late=$late after=$after rule=$LoaderRuleVersion " +
          s"source=Phase 7 sample $RunId passes=${reports.map(_.status).mkString(",")} " +
          s"registeredByFinalListing=${visible.size} unreported=${unreported.size} " +
          s"unpolled=${unpolled.size} inFlightAfterRun=$inFlight listings=${f.graph.listCalls}"
      )
      (late, after, reports.lastOption.map(_.status), unreported, unpolled, inFlight)
    }
    val bad = rows.collect {
      case (l, a, s, u, p, _) if !s.contains(RunStatus.COMPLETED) || u.nonEmpty || p.nonEmpty =>
        s"late=$l after=$a: last=$s unreported=$u unpolled=$p"
    }
    println(
      s"P11-REPAIR-20 PROVENANCE grid summary: cases=${rows.size} bad=${bad.size} " +
        s"casesWithLoadAfterFinalListing=${rows.count(_._6 > 0)}"
    )
    assert(bad.isEmpty, bad.mkString("\n"))
  }
}
