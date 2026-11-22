package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-48 (`storage-loader/13`): the cause of a FAILED Neptune load is kept. Before this rule
  * the poll wrote "Neptune FAILED: <errors>" into the `neptune#<kind>` step and the RESUME resubmit
  * of the same pass overwrote it (Experiment B attempt 8, passes B4-r2 and B4-r3: the step at
  * version 3 held only the submit request). Each test here fails under `storage-loader/12`: there
  * is no `neptune-failure#` step, no `neptune_load_failed` line and no error detail.
  *
  * Fakes only (in-memory object store, key-value store and bulk loader, the Phase 7 sample run); no
  * AWS call.
  */
class NeptuneFailureSpec extends FunSuite {

  final class Events extends LoadEvents {
    var lines: Vector[String] = Vector.empty
    def line(json: String): Unit = lines :+= json
    def parsed: Vector[ujson.Value] = lines.map(ujson.read(_))
  }

  private def run(f: Fakes, ev: Events, s: LoadSettings = settings()): LoadReport =
    new RunLoader(f.ports, s, new RecordingSleeper, ev).load(location, fullInputs)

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

  private val logs = Vector(
    GraphLoadErrorLog(
      "FROM_OR_TO_VERTEX_ARE_MISSING",
      "Vertex r-17 not found",
      "s3://test-graph/x/AUTHORED/part-00000.csv",
      12L
    ),
    GraphLoadErrorLog("PARSING_ERROR", "Expected ',' found: |", "s3://test-graph/x/w.csv", 3L),
    GraphLoadErrorLog("INTERNAL_ERROR", "", "", 0L)
  )

  private def detailOf(id: String): GraphLoadErrorDetail =
    GraphLoadErrorDetail(
      "LOAD_FAILED",
      totalRecords = 40,
      parsingErrors = 1,
      datatypeMismatchErrors = 0,
      insertErrors = 2,
      failedFeeds = Vector(
        GraphLoadFeed("s3://test-graph/x/w.csv", "LOAD_FAILED", 10, 1, 0, 2)
      ),
      failedFeedsTotal = 1,
      errorLogs = logs.map(l => l.copy(errorMessage = s"${l.errorMessage} ($id)")),
      errorStartIndex = Some(1L),
      errorEndIndex = Some(3L),
      truncated = false
    )

  // ---- 1. the detail survives the RESUME resubmit of the same pass -------------------------------

  test("a FAILED load with error logs keeps its detail after the RESUME resubmit") {
    val f = seeded()
    val ev = new Events
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(1) // the nodes load fails once; its RESUME resubmission completes
    val r = run(f, ev)
    assertEquals(r.status, RunStatus.COMPLETED, neptuneEntries(r).toString)
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW)
    )
    // The Neptune step moved on to the resubmitted load ...
    val nodes = ledgerItem(f, RunLedger.neptuneStep("nodes")).get
    assertEquals(nodes.string("loadId"), Some("load-0002"))
    assertEquals(nodes.string(Tables.Status), Some("LOADED"))
    // ... and the failure of load-0001 is kept in its own step, with Neptune's detail.
    val items = failureItems(f)
    assertEquals(items.flatMap(_.string("step")), Vector("neptune-failure#nodes#load-0001"))
    val item = items.head
    assertEquals(item.string(Tables.Status), Some("FAILED"))
    assertEquals(item.long(Tables.Version), Some(1L))
    assertEquals(item.string("loadId"), Some("load-0001"))
    assertEquals(item.string(Tables.ContentHash), nodes.string(Tables.ContentHash))
    assertEquals(item.string("ruleVersion"), Some("storage-loader/14"))
    val rec = record(item)
    assertEquals(rec.schema, "neptune-load-failure-v1")
    assertEquals((rec.runId, rec.kind, rec.loadId), (RunId, "nodes", "load-0001"))
    assertEquals(rec.status, "LOAD_FAILED")
    assertEquals(rec.observedBy, "poll")
    assertEquals(rec.source, Some(f.graph.requests(0).source))
    assertEquals(rec.detail, Some(detailOf("load-0001")))
    assertEquals(rec.errors, Vector("LOAD_FAILED"))
    // One structured log line for the one failure.
    val lines = ev.parsed
    assertEquals(lines.size, 1, ev.lines.toString)
    val e = lines.head
    assertEquals(e("event").str, "neptune_load_failed")
    assertEquals(e("runId").str, RunId)
    assertEquals(
      (e("kind").str, e("loadId").str, e("status").str),
      ("nodes", "load-0001", "LOAD_FAILED")
    )
    assertEquals(e("ledgerStep").str, "neptune-failure#nodes#load-0001")
    assertEquals(e("recorded").bool, true)
    assertEquals(e("nextAction").str, "RESUBMIT_RESUME")
    assertEquals(e("ruleVersion").str, LoaderRuleVersion)
    assertEquals(e("inputPath").str, f.graph.requests(0).source)
    assertEquals(e("errorLogs").num, 3.0)
    assertEquals(e("detail")("errorLogs")(0)("errorCode").str, "FROM_OR_TO_VERTEX_ARE_MISSING")
    assertEquals(e("detail")("errorLogs")(0)("recordNum").num, 12.0)
    assert(e("summary").str.contains("Vertex r-17 not found (load-0001)"), e("summary").str)
    assert(!e.obj.contains("ledgerError"))
    println(
      s"P15-WO-48 PROVENANCE test=failed-detail-kept source=dblp-derived Phase 7 sample run " +
        s"$RunId rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"submits=${f.graph.requests.size} failureSteps=${items.size} events=${lines.size}"
    )
  }

  // ---- 2. a second pass does not lose it -------------------------------------------------------

  test("a second pass keeps every recorded failure as it was and logs no failure twice") {
    val f = seeded()
    val ev = new Events
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(2) // the nodes load and its resubmission fail
    val r1 = run(f, ev)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string(Tables.Status)),
      Some("FAILED")
    )
    val after1 = failureItems(f)
    assertEquals(
      after1.flatMap(_.string("step")).sorted,
      Vector("neptune-failure#nodes#load-0001", "neptune-failure#nodes#load-0002")
    )
    assertEquals(
      ev.parsed.map(e => (e("loadId").str, e("nextAction").str)),
      Vector("load-0001" -> "RESUBMIT_RESUME", "load-0002" -> "NONE")
    )
    val nodesDetail = neptuneEntries(r1).find(_.name == "Researcher").get.detail
    assert(nodesDetail.contains("load-0002 FAILED after a resubmission"), nodesDetail)
    assert(nodesDetail.contains("Vertex r-17 not found (load-0002)"), nodesDetail)
    assert(nodesDetail.contains("neptune-failure#nodes#load-0002"), nodesDetail)
    // Pass 2 resubmits (RESUME) and completes; pass 3 is ALREADY_LOADED.
    val r2 = run(f, ev)
    assertEquals(r2.status, RunStatus.COMPLETED, neptuneEntries(r2).toString)
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.RESUME, LoadMode.NEW)
    )
    assertEquals(run(f, ev).status, RunStatus.ALREADY_LOADED)
    // Both failure steps are exactly as pass 1 wrote them (version 1, same detail).
    assertEquals(failureItems(f), after1)
    assertEquals(ev.lines.size, 2, "no failure is logged twice")
    assertEquals(record(after1.head).detail, Some(detailOf("load-0001")))
  }

  // ---- 3. the bound ----------------------------------------------------------------------------

  test("the error detail is bounded in the ledger, the log line and the report") {
    val f = seeded()
    val ev = new Events
    val long = "x" * 5000
    f.graph.failureDetail = _ =>
      Some(
        GraphLoadErrorDetail(
          long,
          1,
          1,
          1,
          1,
          Vector.tabulate(30)(i => GraphLoadFeed(s"s3://test-graph/$i/" + long, long, 1, 1, 1, 1)),
          30,
          Vector.tabulate(50)(i => GraphLoadErrorLog(long, s"$i " + long, long, i.toLong)),
          Some(1L),
          Some(50L),
          truncated = false
        )
      )
    f.graph.failNextLoads(1)
    val r = run(f, ev)
    assertEquals(r.status, RunStatus.COMPLETED)
    val d = record(failureItems(f).head).detail.get
    assertEquals(d.errorLogs.size, GraphLoadErrorDetail.MaxErrorLogs)
    assertEquals(d.failedFeeds.size, GraphLoadErrorDetail.MaxFailedFeeds)
    assertEquals(d.failedFeedsTotal, 30)
    assert(d.truncated)
    val texts = d.status +: (d.failedFeeds.flatMap(x => Vector(x.fullUri, x.status)) ++
      d.errorLogs.flatMap(x => Vector(x.errorCode, x.errorMessage, x.fileName)))
    assert(texts.forall(_.length <= GraphLoadErrorDetail.MaxTextChars), texts.map(_.length))
    assert(texts.map(_.length).sum <= GraphLoadErrorDetail.MaxDetailChars)
    assertEquals(d.errorLogs.map(_.recordNum), Vector.tabulate(10)(_.toLong))
    // The ledger item stays far below the 400 KB DynamoDB item limit.
    assert(failureItems(f).head.string("detail").get.length < 40000)
    assertEquals(ev.lines.size, 1)
    assert(ev.lines.head.length < 40000, ev.lines.head.length)
    assertEquals(ev.parsed.head("truncated").bool, true)
    assert(ev.parsed.head("summary").str.length <= NeptuneFailureRecord.MaxSummaryChars)
    // Report text: the summary is bounded, so the entry detail is too.
    neptuneEntries(r).foreach(e => assert(e.detail.length < 2000, e.detail.length))
  }

  test("bounded: lists, texts and null texts; idempotent") {
    val big = GraphLoadErrorDetail(
      null,
      0,
      0,
      0,
      0,
      Vector.fill(11)(GraphLoadFeed(null, "s" * 301, 0, 0, 0, 0)),
      0,
      Vector.fill(11)(GraphLoadErrorLog("c", null, "f", 0)),
      None,
      None,
      truncated = false
    )
    val b = GraphLoadErrorDetail.bounded(big)
    assertEquals((b.failedFeeds.size, b.errorLogs.size, b.failedFeedsTotal), (10, 10, 11))
    assertEquals(b.status, "")
    assertEquals(b.failedFeeds.head.fullUri, "")
    assertEquals(b.failedFeeds.head.status.length, 300)
    assert(b.failedFeeds.head.status.endsWith("..."))
    assertEquals(b.errorLogs.head.errorMessage, "")
    assert(b.truncated)
    assertEquals(GraphLoadErrorDetail.bounded(b), b)
    val small = GraphLoadErrorDetail(
      "LOAD_FAILED",
      1,
      0,
      0,
      0,
      Vector.empty,
      0,
      Vector.empty,
      None,
      None,
      false
    )
    assertEquals(GraphLoadErrorDetail.bounded(small), small, "nothing cut, nothing marked")
  }

  // ---- 4. COMPLETED loads behave as before -----------------------------------------------------

  test("a COMPLETED load writes no failure step and no log line; its Neptune steps are unchanged") {
    val f = seeded()
    val ev = new Events
    f.graph.failureDetail = id => Some(detailOf(id)) // never used: nothing fails
    val r = run(f, ev)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(f.graph.requests.map(_.mode), Vector(LoadMode.NEW, LoadMode.NEW))
    assertEquals(failureItems(f), Vector.empty)
    assertEquals(ev.lines, Vector.empty)
    val steps =
      Vector("nodes", "relationships").map(k => ledgerItem(f, RunLedger.neptuneStep(k)).get)
    assertEquals(steps.map(_.string(Tables.Status)), Vector(Some("LOADED"), Some("LOADED")))
    assertEquals(steps.map(_.long(Tables.Version)), Vector(Some(2L), Some(2L)))
    assert(steps.forall(_.string("detail").exists(_.startsWith("Neptune COMPLETED, "))), steps)
    assert(
      neptuneEntries(r).forall(e =>
        e.status == EntryStatus.LOADED && e.detail.endsWith("COMPLETED")
      ),
      neptuneEntries(r)
    )
    // The same pass with the switch off writes the same ledger (the switch acts on FAILED only).
    val g = seeded()
    val ev2 = new Events
    assertEquals(
      run(g, ev2, settings().copy(resubmitFailedLoads = false)).status,
      RunStatus.COMPLETED
    )
    assertEquals(ledgerItems(g), ledgerItems(f))
    assertEquals(ev2.lines, Vector.empty)
  }

  // ---- 5. the diagnosis-only switch ------------------------------------------------------------

  test("resubmitFailedLoads off: a FAILED load is polled and recorded, never resubmitted") {
    val f = seeded()
    val ev = new Events
    val off = settings().copy(resubmitFailedLoads = false)
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(1)
    val r1 = run(f, ev, off)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.size, 1, "no resubmit; the relationships wait for the nodes")
    assertEquals(
      failureItems(f).flatMap(_.string("step")),
      Vector("neptune-failure#nodes#load-0001")
    )
    assertEquals(ev.parsed.map(_("nextAction").str), Vector("NONE"))
    val d = neptuneEntries(r1).find(_.name == "Researcher").get.detail
    assert(d.contains("not resubmitted: resubmitFailedLoads is off"), d)
    // A second diagnosis pass finds the step FAILED: still nothing resubmitted, nothing logged.
    val r2 = run(f, ev, off)
    assertEquals(r2.status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.size, 1)
    assertEquals(ev.lines.size, 1)
    // The default resumes as before.
    assertEquals(run(f, ev).status, RunStatus.COMPLETED)
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.NEW)
    )
    assertEquals(failureItems(f).size, 1)
  }

  // ---- 6. a ledger written before storage-loader/13 --------------------------------------------

  test("a Neptune step left FAILED by storage-loader/12 is kept in a failure step before RESUME") {
    val f = seeded()
    val ev = new Events
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    assertEquals(run(f, ev).status, RunStatus.PARTIAL)
    // What storage-loader/12 left when its resubmit was not reached: the step FAILED, its text only.
    val table = physical(Tables.RunLedger)
    val before = ledgerItem(f, RunLedger.neptuneStep("nodes")).get
    val old = Item(
      before.attributes ++ Map(
        Tables.Status -> AttributeValue.S("FAILED"),
        Tables.Version -> AttributeValue.num(before.long(Tables.Version).get + 1),
        "detail" -> AttributeValue.S("Neptune FAILED: LOAD_FAILED"),
        "ruleVersion" -> AttributeValue.S("storage-loader/12")
      )
    )
    f.tables.seed(table, old)
    f.graph.fail("load-0001")
    f.graph.initialState = GraphLoadState.COMPLETED
    val r = run(f, ev)
    assertEquals(r.status, RunStatus.COMPLETED, neptuneEntries(r).toString)
    val byStep = failureItems(f).map(i => i.string("step").get -> record(i)).toMap
    val n = byStep("neptune-failure#nodes#load-0001")
    assertEquals(
      (n.observedBy, n.status, n.detail),
      ("neptune-step", "Neptune FAILED: LOAD_FAILED", None)
    )
    // The relationships load failed with its dependency and is recorded from the poll.
    val rel = byStep("neptune-failure#relationships#load-0002")
    assertEquals(rel.observedBy, "poll")
    assertEquals(rel.errors, Vector("LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED"))
    assertEquals(
      ev.parsed.map(e => (e("loadId").str, e("observedBy").str, e("nextAction").str)),
      Vector(
        ("load-0001", "neptune-step", "RESUBMIT_RESUME"),
        ("load-0002", "poll", "RESUBMIT_RESUME")
      )
    )
  }

  // ---- 7. a failure that cannot be recorded is not resubmitted ---------------------------------

  test(
    "when the failure step cannot be written, nothing is resubmitted and the next pass retries"
  ) {
    val f = seeded()
    val ev = new Events
    var refuse = true
    val guarded = new KeyValueStore {
      private val t = f.tables
      def put(table: String, item: Item, condition: PutCondition) =
        if (refuse && item.string("step").exists(_.startsWith(RunLedger.NeptuneFailurePrefix)))
          Left(StorageError.Invalid("AccessDeniedException"))
        else t.put(table, item, condition)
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
    def pass() =
      new RunLoader(f.ports.copy(tables = guarded), settings(), new RecordingSleeper, ev)
        .load(location, fullInputs)
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(1)
    val r1 = pass()
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.size, 1, "not resubmitted")
    val nodes = ledgerItem(f, RunLedger.neptuneStep("nodes")).get
    assertEquals(
      (nodes.string(Tables.Status), nodes.string("loadId")),
      (Some("SUBMITTED"), Some("load-0001"))
    )
    assertEquals(failureItems(f), Vector.empty)
    val e = ev.parsed.head
    assertEquals((e("recorded").bool, e("nextAction").str), (false, "NONE"))
    assert(e("ledgerError").str.contains("AccessDeniedException"), e.toString)
    assert(e("summary").str.contains("Vertex r-17 not found (load-0001)"))
    // The ledger heals: the next pass reads Neptune again, records, resubmits and completes.
    refuse = false
    assertEquals(pass().status, RunStatus.COMPLETED)
    assertEquals(
      failureItems(f).flatMap(_.string("step")),
      Vector("neptune-failure#nodes#load-0001")
    )
    assertEquals(record(failureItems(f).head).detail, Some(detailOf("load-0001")))
    assertEquals(ev.parsed.map(_("recorded").bool), Vector(false, true))
  }

  // ---- 8. a late load that FAILED --------------------------------------------------------------

  test("a late load found FAILED by the sweep is recorded once and logged once") {
    val f = seeded()
    val ev = new Events
    f.graph.acceptLate(1, afterListings = 1, _.source.contains("/nodes/"))
    f.graph.failureDetail = id => Some(detailOf(id))
    f.graph.failNextLoads(1) // the late nodes job is the next job started: it FAILS
    val r = run(f, ev)
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.status).toString)
    val late = failureItems(f)
    assertEquals(late.flatMap(_.string("step")), Vector("neptune-failure#nodes#load-0001"))
    val rec = record(late.head)
    assertEquals(rec.observedBy, "late-sweep")
    assertEquals(
      late.head.string(Tables.ContentHash),
      ledgerItem(f, "neptune-submit#nodes#001").flatMap(_.string(Tables.ContentHash))
    )
    assertEquals(rec.detail, Some(detailOf("load-0001")))
    val attempt = r.neptuneSubmitAttempts.filter(_.outcome == SubmitOutcome.RECONCILED).head
    assert(attempt.detail.contains("RunLedger neptune-failure#nodes#load-0001"), attempt.detail)
    assertEquals(
      ev.parsed.map(e => (e("loadId").str, e("observedBy").str)),
      Vector("load-0001" -> "late-sweep")
    )
  }

  // ---- codec -----------------------------------------------------------------------------------

  test("codec: a failure record round-trips; an unknown field is refused") {
    val rec = NeptuneFailure.record(
      RunId,
      "nodes",
      "sha256:abc",
      GraphLoadStatus(
        "load-1",
        GraphLoadState.FAILED,
        0,
        Vector("LOAD_FAILED"),
        Some("s3://b/x/"),
        Some(detailOf("load-1"))
      ),
      None,
      "poll",
      Now.toString
    )
    val js = NeptuneFailure.json(rec)
    assertEquals(
      Contracts.parse[NeptuneFailureRecord](js)(using NeptuneFailureRecord.rw),
      Right(rec)
    )
    val extra = ujson.read(js)
    extra("surprise") = 1
    assert(
      Contracts.parse[NeptuneFailureRecord](extra.render())(using NeptuneFailureRecord.rw).isLeft
    )
    assertEquals(rec.source, Some("s3://b/x/"))
    assertEquals(rec.ruleVersion, "storage-loader/14")
  }
}
