package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-54 (reviews P15-WO-48 findings 1 and 3): the loader branches of the Neptune failure
  * record (`storage-loader/13`) that `NeptuneFailureSpec` leaves untested.
  *
  *   1. The failure step is written but the `neptune#<kind>` FAILED record fails: nothing is
  *      resubmitted, the step keeps the load SUBMITTED, and the next pass, polling the same load
  *      again with a later clock, leaves the failure step exactly as it was and logs nothing more.
  *      This also kills the mutant "`ledger.create` replaced by `ledger.record` in
  *      `RunLoader.recordFailure`": `record` would move the step to version 2 with the second
  *      pass's record and log the failure twice.
  *   2. A `LoadEvents` sink that throws: the pass writes the same ledger as with a working sink.
  *   3. Building the `neptune_load_failed` line throws (finding 3): the exception is dropped with
  *      the line and does not escape the pass, on the recorded path and on the unrecordable one.
  *      This is the one behaviour change of P15-WO-54; tests 1, 2 and 4 pin existing behaviour.
  *
  * Fakes only (in-memory object store, key-value store and bulk loader, the Phase 7 sample run); no
  * AWS call.
  */
class NeptuneFailureEdgeSpec extends FunSuite {

  final class Events extends LoadEvents {
    var lines: Vector[String] = Vector.empty
    def line(json: String): Unit = lines :+= json
    def parsed: Vector[ujson.Value] = lines.map(ujson.read(_))
  }

  /** `t`, refusing (permanently, not retryable) every put whose item `refuse` selects. */
  final class Guarded(t: KeyValueStore, refuse: Item => Boolean) extends KeyValueStore {
    var refused: Int = 0
    def put(table: String, item: Item, condition: PutCondition) =
      if (refuse(item)) {
        refused += 1
        Left(StorageError.Invalid("AccessDeniedException"))
      } else t.put(table, item, condition)
    def get(table: String, key: ItemKey) = t.get(table, key)
    def batchGet(table: String, keys: Vector[ItemKey]) = t.batchGet(table, keys)
    def batchPut(table: String, items: Vector[Item]) = t.batchPut(table, items)
    def query(
        table: String,
        partition: (String, AttributeValue),
        sortPrefix: Option[String],
        limit: Int,
        startAfter: Option[ItemKey]
    ) = t.query(table, partition, sortPrefix, limit, startAfter)
  }

  private def ledgerItems(f: Fakes): Vector[Item] =
    f.tables
      .items(physical(Tables.RunLedger))
      .filter(_.string("runId").contains(RunId))

  private def failureItems(f: Fakes): Vector[Item] =
    ledgerItems(f).filter(_.string("step").exists(_.startsWith(RunLedger.NeptuneFailurePrefix)))

  private def record(i: Item): NeptuneFailureRecord =
    Contracts
      .parse[NeptuneFailureRecord](i.string("detail").get)(using NeptuneFailureRecord.rw)
      .fold(v => fail(v.toString), identity)

  private def neptuneEntries(r: LoadReport) =
    r.entries.filter(e => e.target == "NEPTUNE" && e.format == "CSV")

  private def detailOf(id: String): GraphLoadErrorDetail =
    GraphLoadErrorDetail(
      "LOAD_FAILED",
      totalRecords = 40,
      parsingErrors = 0,
      datatypeMismatchErrors = 0,
      insertErrors = 2,
      failedFeeds = Vector(GraphLoadFeed("s3://test-graph/x/w.csv", "LOAD_FAILED", 10, 0, 0, 2)),
      failedFeedsTotal = 1,
      errorLogs = Vector(
        GraphLoadErrorLog("OUT_OF_MEMORY_ERROR", s"Out of memory error. ($id)", "w.csv", 0L)
      ),
      errorStartIndex = Some(1L),
      errorEndIndex = Some(1L),
      truncated = false
    )

  /** A fresh sample whose first Neptune load (the nodes load, `load-0001`) FAILS once. */
  private def failingOnce(): Fakes = {
    val f = seeded()
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(1)
    f
  }

  private def provenance(test: String, f: Fakes, events: Int, r: LoadReport): Unit =
    println(
      s"P15-WO-54 PROVENANCE test=$test source=dblp-derived Phase 7 sample run $RunId " +
        s"(TestKit.realFiles) rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"submits=${f.graph.requests.size} failureSteps=${failureItems(f).size} " +
        s"events=$events status=${r.status}"
    )

  // ---- 1. the failure step is written, the Neptune step record fails ------------------------------

  test(
    "failure step written but the neptune#nodes FAILED record fails: not resubmitted; the next " +
      "pass keeps the failure step at version 1 and logs nothing more"
  ) {
    val f = failingOnce()
    val ev = new Events
    var refuse = true
    val guarded = new Guarded(
      f.tables,
      i =>
        refuse && i.string("step").contains(RunLedger.neptuneStep("nodes")) &&
          i.string(Tables.Status).contains(RunLedger.Failed)
    )
    def pass(s: LoadSettings) =
      new RunLoader(f.ports.copy(tables = guarded), s, new RecordingSleeper, ev)
        .load(location, fullInputs)

    val r1 = pass(settings())
    assertEquals(r1.status, RunStatus.PARTIAL)
    assert(guarded.refused >= 1, "the FAILED record of neptune#nodes was refused")
    assertEquals(f.graph.requests.map(_.mode), Vector(LoadMode.NEW), "not resubmitted")
    // The failure step was written first and is complete ...
    val after1 = failureItems(f)
    assertEquals(after1.flatMap(_.string("step")), Vector("neptune-failure#nodes#load-0001"))
    assertEquals(after1.head.long(Tables.Version), Some(1L))
    val rec1 = record(after1.head)
    assertEquals(rec1.detail, Some(detailOf("load-0001")))
    assertEquals(rec1.recordedAt, Now.toString)
    // ... the Neptune step still holds the load SUBMITTED ...
    val nodes = ledgerItem(f, RunLedger.neptuneStep("nodes")).get
    assertEquals(
      (nodes.string(Tables.Status), nodes.string("loadId")),
      (Some("SUBMITTED"), Some("load-0001"))
    )
    // ... the line says recorded, with nothing done next, and the entry names the ledger error.
    assertEquals(ev.lines.size, 1, ev.lines.toString)
    val e = ev.parsed.head
    assertEquals((e("recorded").bool, e("nextAction").str), (true, "NONE"))
    assertEquals(e("ledgerStep").str, "neptune-failure#nodes#load-0001")
    assert(!e.obj.contains("ledgerError"), e.toString)
    val d1 = neptuneEntries(r1).find(_.name == "Researcher").get.detail
    assert(d1.contains("ledger: ") && d1.contains("AccessDeniedException"), d1)

    // Pass 2, a later clock: the same load is polled FAILED again. The failure step is not
    // written again (create, not record) and the failure is not logged again; the Neptune step
    // moves to FAILED and the folder is resubmitted once with RESUME.
    refuse = false
    val later = Now.plusSeconds(600)
    val r2 = pass(settings(now = later))
    provenance("neptune-step-record-failed", f, ev.lines.size, r2)
    assertEquals(r2.status, RunStatus.COMPLETED, neptuneEntries(r2).toString)
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW)
    )
    assertEquals(failureItems(f), after1, "the failure step is exactly as pass 1 wrote it")
    assertEquals(record(failureItems(f).head).recordedAt, Now.toString)
    assertEquals(ev.lines.size, 1, "the failure is not logged twice")
    val nodes2 = ledgerItem(f, RunLedger.neptuneStep("nodes")).get
    assertEquals(
      (nodes2.string(Tables.Status), nodes2.string("loadId")),
      (Some("LOADED"), Some("load-0002"))
    )
  }

  // ---- 2. a sink that throws ----------------------------------------------------------------------

  test("a LoadEvents sink that throws: the pass completes and writes the same ledger") {
    val f = failingOnce()
    var calls = 0
    val broken: LoadEvents = (_: String) => {
      calls += 1
      throw new IllegalStateException("log sink down")
    }
    val r = new RunLoader(f.ports, settings(), new RecordingSleeper, broken)
      .load(location, fullInputs)
    provenance("sink-throws", f, calls, r)
    assertEquals(r.status, RunStatus.COMPLETED, neptuneEntries(r).toString)
    assertEquals(calls, 1, "the sink was called for the one failure")
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW)
    )
    // The same ledger as a pass whose sink works.
    val g = failingOnce()
    val ev = new Events
    assertEquals(
      new RunLoader(g.ports, settings(), new RecordingSleeper, ev)
        .load(location, fullInputs)
        .status,
      RunStatus.COMPLETED
    )
    assertEquals(ev.lines.size, 1)
    assertEquals(ledgerItems(f), ledgerItems(g))
    assertEquals(
      failureItems(f).flatMap(_.string("step")),
      Vector("neptune-failure#nodes#load-0001")
    )
  }

  // ---- 3. building the line throws ----------------------------------------------------------------

  private val throwing: (Int => Unit) => RunLoader.FailureEvent = seen =>
    (rec, _, _, _) => {
      seen(1)
      throw new IllegalStateException(s"cannot build the line of ${rec.loadId}")
    }

  test(
    "building the neptune_load_failed line throws after the failure step is recorded: the " +
      "exception does not escape the pass, and the ledger is the one a working builder writes"
  ) {
    val f = failingOnce()
    val ev = new Events
    var built = 0
    val r = new RunLoader(f.ports, settings(), new RecordingSleeper, ev, throwing(built += _))
      .load(location, fullInputs)
    provenance("event-build-throws", f, ev.lines.size, r)
    assertEquals(r.status, RunStatus.COMPLETED, neptuneEntries(r).toString)
    assertEquals(built, 1, "the builder ran for the one failure")
    assertEquals(ev.lines, Vector.empty, "the line that could not be built is dropped")
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW)
    )
    val g = failingOnce()
    assertEquals(
      new RunLoader(g.ports, settings(), new RecordingSleeper, new Events)
        .load(location, fullInputs)
        .status,
      RunStatus.COMPLETED
    )
    assertEquals(ledgerItems(f), ledgerItems(g))
    assertEquals(record(failureItems(f).head).detail, Some(detailOf("load-0001")))
  }

  test(
    "building the line throws when the failure cannot be recorded: the pass ends PARTIAL with " +
      "nothing resubmitted, not with the exception"
  ) {
    val f = failingOnce()
    var built = 0
    val guarded = new Guarded(
      f.tables,
      _.string("step").exists(_.startsWith(RunLedger.NeptuneFailurePrefix))
    )
    val r = new RunLoader(
      f.ports.copy(tables = guarded),
      settings(),
      new RecordingSleeper,
      new Events,
      throwing(built += _)
    ).load(location, fullInputs)
    provenance("event-build-throws-unrecorded", f, 0, r)
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals(built, 1)
    assertEquals(f.graph.requests.map(_.mode), Vector(LoadMode.NEW), "not resubmitted")
    assertEquals(failureItems(f), Vector.empty)
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string(Tables.Status)),
      Some("SUBMITTED")
    )
    val d = neptuneEntries(r).find(_.name == "Researcher").get.detail
    assert(d.contains("not resubmitted: the failure is not recorded"), d)
  }

  // ---- 4. a COMPLETED load builds no line -------------------------------------------------------

  test("a COMPLETED load never calls the builder and writes the same ledger as before") {
    val f = seeded()
    var built = 0
    val r =
      new RunLoader(f.ports, settings(), new RecordingSleeper, new Events, throwing(built += _))
        .load(location, fullInputs)
    provenance("completed-no-line", f, 0, r)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(built, 0)
    val g = seeded()
    assertEquals(loader(g).load(location, fullInputs).status, RunStatus.COMPLETED)
    assertEquals(ledgerItems(f), ledgerItems(g))
    assertEquals(failureItems(f), Vector.empty)
  }
}
