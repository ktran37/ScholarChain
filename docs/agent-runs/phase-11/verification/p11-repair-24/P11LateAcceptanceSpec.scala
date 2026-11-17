package org.scholarchain.adversarial.p11

import scala.collection.mutable

import org.scholarchain.storage.api.*
import org.scholarchain.storage.fake.RecordingGraphBulkLoader
import org.scholarchain.storage.load.{TestKit as Sto, *}

/** P11-REPAIR-19 (test-engineer): an adversarial guard of storage-engineer's P11-REPAIR-17 (review
  * finding P11-R2-01, Neptune late acceptance) through the PRODUCTION `RunLoader`
  * (`SubmitReconcile.check`, the pre-submit late-acceptance check, `accept`), with a fault model
  * written here, independent of the storage fake's own `acceptLate` mode: `LateLoader` answers the
  * first `late` submits with `Transient` at once and registers each of them in the storage fake
  * (`RecordingGraphBulkLoader.submit`) only when `listLoads` has been called `after` more times.
  * Requests still in flight when the passes end are registered afterwards (`drain`), because
  * Neptune would register them eventually. The owner's `NeptuneLateAcceptanceSpec` covers `after =
  * 1` and a registration between passes; this suite sweeps the registration point over every
  * listing of a pass and of the next passes, for one late submit and for two.
  *
  * The guarantee under test (P11-REPAIR-24, review P11-R3-04) is the owner's current one, stated in
  * `docs/agent-runs/phase-11/agent-reports/p11-repair-20-storage-engineer-report.md` (EXACT
  * GUARANTEE, storage-loader/8, kept by storage-loader/9 per the P11-REPAIR-22 report, RISKS 3):
  * "within a pass, every listing taken after an unknown-outcome submit is checked (the
  * reconciliation listing, the listing before every submit of any folder, the final listing after
  * the last submit). A late load ... is recorded in an attempt step of F (RECONCILED, "accepted
  * late"), reported in neptuneLoadIds and neptuneSubmitAttempts of that pass, and polled ... Found
  * before a submit of F, it is adopted instead of the submit". Its REMAINING WINDOW (a) is the only
  * one this fault model can reach: "a load Neptune registers after the final listing of the pass
  * that completes the run: in no report, never polled". (Window (b), a registration between a
  * listing and the submit right after it, cannot occur here because `LateLoader` registers a load
  * inside `listLoads`, before that listing's answer; window (c), the listing order, is not
  * modelled.)
  *
  * Asserted for every case: the loads (accepted or late) that are in no load report are exactly the
  * late loads registered after the final listing of the last pass (window (a), registered by
  * `drain`), so their number equals `inFlightAtEnd`; every other late load is reported and polled;
  * no folder is submitted again after its late load registered; a folder has exactly one load
  * unless a later submit of that folder was sent before its late load registered (a duplicate the
  * loader cannot prevent without a loader client token, P11-REPAIR-17 RISKS 1 and ASSUMPTIONS 2);
  * every run completes within three passes.
  *
  * The rule version is printed in the provenance lines, not asserted: the assertions pin the
  * behaviour of the guarantee, so an owner rule bump that keeps the guarantee (as /8 -> /9 did)
  * must not fail this suite, and one that breaks it fails on behaviour.
  *
  * Input: the vendored Phase 7 real sample run of the storage tests (`Sto.RunId`,
  * `modules/storage/src/test/resources/fixtures/p7-wo-02b/`), the in-memory fakes only; rule
  * `LoaderRuleVersion` (printed).
  */
class P11LateAcceptanceSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  /** One event at the Neptune port, in order; `origin` is the index of the timed-out submit a late
    * registration belongs to.
    */
  final case class Event(kind: String, source: String, loadId: String, origin: Int = -1)

  final class LateLoader(inner: RecordingGraphBulkLoader, late: Int, after: Int)
      extends GraphBulkLoader {
    private var lateLeft = late
    private var pending = Vector.empty[(GraphLoadRequest, Int, Int)]
    val events = mutable.ArrayBuffer.empty[Event]
    var listings = 0
    def inFlight: Int = pending.size

    def submit(r: GraphLoadRequest): Either[StorageError, String] =
      if (lateLeft > 0) {
        lateLeft -= 1
        pending :+= ((r, after, events.size))
        events += Event("timeout", r.source, "")
        Left(StorageError.Transient("neptune-loader", "timeout: request still in flight"))
      } else {
        val out = inner.submit(r)
        out.foreach(id => events += Event("accepted", r.source, id))
        out
      }

    def status(id: String): Either[StorageError, GraphLoadStatus] = inner.status(id)

    private def register(r: GraphLoadRequest, origin: Int): Unit =
      inner.submit(r) match {
        case Right(id) => events += Event("late", r.source, id, origin)
        case Left(_)   => events += Event("late-refused", r.source, "", origin)
      }

    override def listLoads(limit: Int): Either[StorageError, Vector[String]] = {
      listings += 1
      events += Event("listing", "", "")
      val (due, waiting) = pending.partition(_._2 <= 0)
      pending = waiting.map((r, n, o) => (r, n - 1, o))
      due.foreach((r, _, o) => register(r, o))
      inner.listLoads(limit)
    }

    /** Neptune registers every request still in flight (after the last pass). */
    def drain(): Unit = {
      val due = pending; pending = Vector.empty; due.foreach((r, _, o) => register(r, o))
    }

    /** The event order, compact: T timeout, A accepted, L late, R late-refused, ls listing. */
    def trace: String = events
      .map(e =>
        e.kind match {
          case "listing" => "ls"
          case k         =>
            val tag = Map("timeout" -> "T", "accepted" -> "A", "late" -> "L").getOrElse(k, "R")
            val dir = if (e.source.contains("/nodes/")) "nodes" else "rels"
            s"$tag($dir${if (e.loadId.isEmpty) "" else " " + e.loadId})"
        }
      )
      .mkString(" ")
  }

  final case class Outcome(
      after: Int,
      late: Int,
      statuses: Vector[RunStatus],
      violations: Vector[String],
      windowA: Vector[(String, String)],
      unreported: Vector[String],
      unpolled: Vector[String],
      loadsPerFolder: Map[String, Int],
      duplicateFolders: Map[String, Int],
      listings: Int,
      inFlightAtEnd: Int,
      lateRefused: Int,
      trace: String
  )

  private def dir(src: String) = if (src.contains("/nodes/")) "nodes" else "relationships"

  private def runCase(after: Int, late: Int, maxPasses: Int = 3): Outcome = {
    val f = Sto.seeded()
    val g = new LateLoader(f.graph, late, after)
    val ports = LoadPorts(f.objects, f.tables, g, f.vectors)
    var reports = Vector.empty[LoadReport]
    while (reports.size < maxPasses && !reports.lastOption.exists(_.status == RunStatus.COMPLETED))
      reports :+= new RunLoader(ports, Sto.settings(), new Sto.RecordingSleeper)
        .load(Sto.location, Sto.fullInputs)
    val inFlightAtEnd = g.inFlight
    // every event from here on happens after the final listing of the last pass (the pass that
    // completes the run, asserted below): P11-REPAIR-20 REMAINING WINDOW (a)
    val endOfPasses = g.events.size
    g.drain()
    val ev = g.events.toVector.zipWithIndex
    val sources = ev.map(_._1.source).filter(_.nonEmpty).distinct
    def loadsOf(src: String) =
      ev.filter((e, _) => e.source == src && (e.kind == "accepted" || e.kind == "late"))
    def submitsOf(src: String) =
      ev.collect {
        case (e, i) if e.source == src && (e.kind == "timeout" || e.kind == "accepted") => i
      }
    // window (a), the only residual window of the current guarantee: a late load registered after
    // the final listing of the pass that completes the run is in no report and never polled
    val windowA = ev.collect {
      case (e, i) if i >= endOfPasses && e.kind == "late" => (dir(e.source), e.loadId)
    }
    val windowAIds = windowA.map(_._2).toSet
    // not a residual window: a later submit of the folder was sent before its late load registered,
    // so the folder may hold two loads (P11-REPAIR-17 RISKS 1); both must still be reported
    val duplicateSources = sources.filter { src =>
      ev.exists((e, i) =>
        e.kind == "late" && e.source == src && submitsOf(src).exists(s => s > e.origin && s < i)
      )
    }.toSet
    val reported = reports.flatMap(_.neptuneLoadIds).toSet
    val allLoads = ev.collect {
      case (e, _) if e.kind == "accepted" || e.kind == "late" => e.loadId
    }
    // every folder: no submit accepted after a late load of that folder registered
    val violations = sources.flatMap { src =>
      val lates = ev.filter((e, _) => e.source == src && e.kind == "late").map(_._2)
      ev.collect {
        case (e, i) if e.source == src && e.kind == "accepted" && lates.exists(_ < i) =>
          s"${dir(src)} submitted again (${e.loadId}) after its late load registered"
      }
    }
    // every late load outside window (a) is covered by the guarantee: reported and polled
    val guarded = ev.collect {
      case (e, _) if e.kind == "late" && !windowAIds(e.loadId) => e.loadId
    }
    Outcome(
      after,
      late,
      reports.map(_.status),
      violations,
      windowA,
      allLoads.filterNot(reported),
      guarded.filterNot(id => f.graph.statusIds.contains(id)),
      sources.filterNot(duplicateSources).map(s => dir(s) -> loadsOf(s).size).toMap,
      sources.filter(duplicateSources).map(s => dir(s) -> loadsOf(s).size).toMap,
      g.listings,
      inFlightAtEnd,
      ev.count(_._1.kind == "late-refused"),
      g.trace
    )
  }

  private val Afters = Vector(0, 1, 2, 3, 4, 5, 6, 8, 12)

  test(
    "P11-R19-b1 (storage-engineer P11-REPAIR-17/-20/-22 guard, reviews P11-R2-01 and P11-R3-04): a Neptune load that registers late, at any listing of any pass, is recorded, reported and polled and the folder is not submitted again; the only loads in no report are those registered after the final listing of the completing pass (window (a)), as many as were in flight at the end; every run completes within three passes"
  ) {
    val outcomes = for (late <- Vector(1, 2); after <- Afters) yield runCase(after, late)
    outcomes.foreach { o =>
      val residual = o.windowA.sorted.map((d, id) => s"$d $id").mkString(",")
      println(
        s"P11 PROVENANCE R19-b1: source=Phase 7 sample ${Sto.RunId} rule=$LoaderRuleVersion " +
          s"late=${o.late} after=${o.after} passes=${o.statuses.mkString(",")} " +
          s"listings=${o.listings} inFlightAtEnd=${o.inFlightAtEnd} " +
          s"guardedLoadsPerFolder=${o.loadsPerFolder.toVector.sorted.mkString(",")} " +
          s"duplicateFolders=${o.duplicateFolders.toVector.sorted.mkString(",")} " +
          s"violations=${o.violations.size} loadsInNoReport=${o.unreported.size} " +
          s"unpolledLateLoads=${o.unpolled.size} lateRefused=${o.lateRefused} " +
          s"residualWindow=[$residual] trace=${o.trace}"
      )
    }
    val residualLoadsInNoReport = outcomes.map(_.unreported.size).sum
    val inFlightAtEndTotal = outcomes.map(_.inFlightAtEnd).sum
    println(
      s"P11 PROVENANCE R19-b1 summary: cases=${outcomes.size} " +
        s"casesInResidualWindow=${outcomes.count(_.windowA.nonEmpty)} " +
        s"residualLoadsInNoReport=$residualLoadsInNoReport inFlightAtEnd=$inFlightAtEndTotal " +
        s"casesWithDuplicateFolder=${outcomes.count(_.duplicateFolders.nonEmpty)} " +
        s"violations=${outcomes.map(_.violations.size).sum}"
    )
    val bad = outcomes.flatMap { o =>
      val at = s"late=${o.late} after=${o.after}"
      val windowAIds = o.windowA.map(_._2).toSet
      o.violations.map(v => s"$at: $v") ++
        // P11-REPAIR-20 EXACT GUARANTEE: outside window (a) every load is in a load report
        o.unreported
          .filterNot(windowAIds)
          .map(id =>
            s"$at: load $id is in no load report but registered before the final listing"
          ) ++
        // P11-REPAIR-20 REMAINING WINDOW (a): such a load is in no report (classification check)
        windowAIds.toVector.sorted
          .filter(id => !o.unreported.contains(id))
          .map(id =>
            s"$at: window (a) load $id is in a load report (registered after every pass?)"
          ) ++
        // review P11-R3-04: window (a) only, so the loads in no report are those still in flight
        Option.when(o.unreported.size != o.inFlightAtEnd)(
          s"$at: ${o.unreported.size} loads in no report, inFlightAtEnd=${o.inFlightAtEnd} " +
            s"(lateRefused=${o.lateRefused}, trace ${o.trace})"
        ) ++
        o.unpolled.map(id => s"$at: late load $id was never polled") ++
        o.loadsPerFolder.collect {
          case (d, n) if n != 1 => s"$at: $n loads of the $d folder (trace ${o.trace})"
        } ++
        Option.when(!o.statuses.lastOption.contains(RunStatus.COMPLETED))(
          s"$at: not COMPLETED after ${o.statuses.size} passes: ${o.statuses}"
        )
    }
    assert(bad.isEmpty, bad.mkString("\n"))
    assertEquals(residualLoadsInNoReport, inFlightAtEndTotal)
  }
}
