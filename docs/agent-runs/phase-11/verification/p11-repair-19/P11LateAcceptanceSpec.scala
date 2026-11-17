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
  * The guarantee under test is the one the owner states: a load of a folder that appears in a
  * listing taken after the unknown-outcome submit and before a later submit of that folder is
  * recorded, reported and polled, and that later submit is not made. A folder in which a late
  * request registers only AFTER a later submit of the same folder was sent (timed out or accepted)
  * is in the owner's accepted residual window (P11-REPAIR-17 RISKS 1 and ASSUMPTIONS 2: without a
  * loader client token the loader cannot tell the two requests apart); such a folder is counted and
  * printed (its loads and how many are in no load report), not asserted. The rule "never submitted
  * again after its late load registered" is asserted for every folder.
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
      residualFolders: Map[String, (Int, Int)],
      unreported: Vector[String],
      unpolled: Vector[String],
      loadsPerFolder: Map[String, Int],
      listings: Int,
      inFlightAtEnd: Int,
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
    g.drain()
    val ev = g.events.toVector.zipWithIndex
    val sources = ev.map(_._1.source).filter(_.nonEmpty).distinct
    def loadsOf(src: String) =
      ev.filter((e, _) => e.source == src && (e.kind == "accepted" || e.kind == "late"))
    def submitsOf(src: String) =
      ev.collect {
        case (e, i) if e.source == src && (e.kind == "timeout" || e.kind == "accepted") => i
      }
    // a late registration after a later submit of the same folder was sent: the residual window
    val residualSources = sources.filter { src =>
      ev.exists((e, i) =>
        e.kind == "late" && e.source == src && submitsOf(src).exists(s => s > e.origin && s < i)
      )
    }.toSet
    val reported = reports.flatMap(_.neptuneLoadIds).toSet
    // every folder: no submit accepted after a late load of that folder registered
    val violations = sources.flatMap { src =>
      val lates = ev.filter((e, _) => e.source == src && e.kind == "late").map(_._2)
      ev.collect {
        case (e, i) if e.source == src && e.kind == "accepted" && lates.exists(_ < i) =>
          s"${dir(src)} submitted again (${e.loadId}) after its late load registered"
      }
    }
    val guarded = ev.collect {
      case (e, _) if e.kind == "late" && !residualSources(e.source) => e.loadId
    }
    Outcome(
      after,
      late,
      reports.map(_.status),
      violations,
      residualSources.toVector.map { src =>
        val ids = loadsOf(src).map(_._1.loadId)
        dir(src) -> (ids.size, ids.count(id => !reported(id)))
      }.toMap,
      guarded.filterNot(reported),
      guarded.filterNot(id => f.graph.statusIds.contains(id)),
      sources.filterNot(residualSources).map(s => dir(s) -> loadsOf(s).size).toMap,
      g.listings,
      inFlightAtEnd,
      g.trace
    )
  }

  private val Afters = Vector(0, 1, 2, 3, 4, 5, 6, 8, 12)

  test(
    "P11-R19-b1 (storage-engineer P11-REPAIR-17 guard, review P11-R2-01): a Neptune load that registers late, before a later submit of its folder, is recorded, reported and polled and the folder is not submitted again; every run completes within three passes; folders in the accepted residual window are counted"
  ) {
    val outcomes = for (late <- Vector(1, 2); after <- Afters) yield runCase(after, late)
    outcomes.foreach { o =>
      val residual = o.residualFolders.toVector.sorted
        .map { case (d, (n, u)) => s"$d loads=$n unreported=$u" }
        .mkString(",")
      println(
        s"P11 PROVENANCE R19-b1: source=Phase 7 sample ${Sto.RunId} rule=$LoaderRuleVersion " +
          s"late=${o.late} after=${o.after} passes=${o.statuses.mkString(",")} " +
          s"listings=${o.listings} inFlightAtEnd=${o.inFlightAtEnd} " +
          s"guardedLoadsPerFolder=${o.loadsPerFolder.toVector.sorted.mkString(",")} " +
          s"violations=${o.violations.size} unreportedLateLoads=${o.unreported.size} " +
          s"unpolledLateLoads=${o.unpolled.size} residualWindow=[$residual] trace=${o.trace}"
      )
    }
    println(
      s"P11 PROVENANCE R19-b1 summary: cases=${outcomes.size} " +
        s"casesInResidualWindow=${outcomes.count(_.residualFolders.nonEmpty)} " +
        s"residualLoadsInNoReport=${outcomes.flatMap(_.residualFolders.values.map(_._2)).sum} " +
        s"violations=${outcomes.map(_.violations.size).sum}"
    )
    val bad = outcomes.flatMap { o =>
      val at = s"late=${o.late} after=${o.after}"
      o.violations.map(v => s"$at: $v") ++
        o.unreported.map(id => s"$at: late load $id is in no load report") ++
        o.unpolled.map(id => s"$at: late load $id was never polled") ++
        o.loadsPerFolder.collect {
          case (d, n) if n != 1 => s"$at: $n loads of the $d folder (trace ${o.trace})"
        } ++
        Option.when(!o.statuses.lastOption.contains(RunStatus.COMPLETED))(
          s"$at: not COMPLETED after ${o.statuses.size} passes: ${o.statuses}"
        )
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }
}
