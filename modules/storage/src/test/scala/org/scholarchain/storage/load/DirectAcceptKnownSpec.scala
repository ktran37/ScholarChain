package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.Contracts
import org.scholarchain.storage.api.*

import TestKit.*

/** P13B-B4, review finding P11-R4-01 (`storage-loader/10`). Under `storage-loader/9` a load ID that
  * a submit returned DIRECTLY went only to the Neptune step and to the pass's own set; no attempt
  * step held it. When that load FAILED and the folder was resubmitted with RESUME, the Neptune step
  * moved on to the new load, so in the next pass the late-acceptance scan no longer knew the first
  * load and recorded it as a late load of the older NOT_ACCEPTED attempt of the same folder
  * (`RECONCILED`, "accepted late"): wrong attribution, and the attempt closed early.
  *
  * Failure input (the reviewer's probe, kept as a test): nodes attempt #1 refused with a transient
  * error and proven NOT_ACCEPTED; attempt 2 returns `load-0001` directly; `load-0001` FAILED; the
  * RESUME returns `load-0002`; the final listing of pass 1 is unavailable. Expected: both direct
  * IDs are noted in attempt #1 (`acceptedAfter`), pass 2 keeps #1 NOT_ACCEPTED, stores its final
  * listing as `checkedThrough`, and reports no late load.
  *
  * On the real Phase 7 sample (`TestKit.realFiles`) through the in-memory fakes only.
  */
class DirectAcceptKnownSpec extends FunSuite {

  private val attempt1 = "neptune-submit#nodes#001"

  private def record(f: Fakes, step: String): Option[SubmitAttemptRecord] =
    ledgerItem(f, step)
      .flatMap(_.string("detail"))
      .flatMap(d => Contracts.parse[SubmitAttemptRecord](d)(using SubmitAttemptRecord.rw).toOption)

  private def status(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string(org.scholarchain.storage.api.schema.Tables.Status))

  /** The fake graph, with every listing unavailable once `accepted` loads exist. */
  private def listingDownFrom(f: Fakes, accepted: Int): GraphBulkLoader = new GraphBulkLoader {
    def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
    def status(id: String) = f.graph.status(id)
    override def listLoads(limit: Int) =
      if (f.graph.requests.size >= accepted)
        Left(StorageError.Transient("neptune-loader", "503 listing unavailable"))
      else f.graph.listLoads(limit)
  }

  test(
    "P11-R4-01: a load returned directly while an older attempt of the folder is NOT_ACCEPTED is " +
      "the run's own and is never recorded as a late load of that attempt"
  ) {
    val f = seeded()
    f.graph.transientNext(1) // nodes attempt #1: refused, proven NOT_ACCEPTED
    f.graph.failNextLoads(1) // load-0001 (direct) FAILED; the RESUME load-0002 completes
    val r1 = new RunLoader(
      f.ports.copy(graph = listingDownFrom(f, accepted = 3)),
      settings(),
      new RecordingSleeper
    ).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(status(f, attempt1), Some("NOT_ACCEPTED"))
    assertEquals(ledgerItem(f, "neptune-submit#nodes#002"), None, "a direct accept has no step")
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0002")
    )
    // The fix: both directly returned IDs are noted in the open attempt (asserted last, so the
    // behavioural assertions of pass 2 are what fails without the fix).
    val noted1 = record(f, attempt1).flatMap(_.acceptedAfter)
    assertEquals(record(f, attempt1).flatMap(_.checkedThrough), None, "no final listing in pass 1")

    val r2 = loader(f).load(location, fullInputs)
    println(
      s"P11-R4-01 PROVENANCE source=dblp-derived Phase 7 sample run $RunId (TestKit.realFiles) " +
        s"rule=$LoaderRuleVersion output=in-memory fakes only counters=passes=" +
        s"${r1.status},${r2.status} submitsAccepted=${f.graph.requests.size} " +
        s"listings=${f.graph.listCalls}"
    )
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 3, "nothing submitted in pass 2")
    assertEquals(status(f, attempt1), Some("NOT_ACCEPTED"))
    assertEquals(record(f, attempt1).map(_.attempt.loadIds), Some(Vector.empty[String]))
    assertEquals(
      record(f, attempt1).flatMap(_.checkedThrough),
      Some(Vector("load-0003", "load-0002", "load-0001"))
    )
    assert(
      !r2.neptuneSubmitAttempts.exists(_.outcome == SubmitOutcome.RECONCILED),
      r2.neptuneSubmitAttempts.toString
    )
    assertEquals(r2.ruleVersion, "storage-loader/13")
    assertEquals(noted1, Some(Vector("load-0001", "load-0002")))
  }

  /** The RunLedger puts that note a directly returned ID in `attempt1` (`acceptedAfter` set). */
  private def isNoteWrite(table: String, item: Option[Item]): Boolean =
    table == physical(org.scholarchain.storage.api.schema.Tables.RunLedger) &&
      item.exists(i =>
        i.string("step").contains(attempt1) &&
          i.string("detail").exists(_.contains("\"acceptedAfter\":["))
      )

  test(
    "P13B-R4-04: a failed note write is repaired by the next pass before any scan, so a FAILED " +
      "load, RESUME and a failed final listing do not bring back the misattribution"
  ) {
    val f = seeded()
    val flaky = new FlakyTables(f.tables)
    f.graph.transientNext(1) // nodes attempt #1: refused, proven NOT_ACCEPTED
    f.graph.failNextLoads(1) // load-0001 (direct) FAILED; the RESUME load-0002 completes

    // Pass 1: attempt 2 returns load-0001 directly, the Neptune step records it, and every write
    // that would note it in attempt #1 fails (a ledger fault on the note write; the same state a
    // process stop between the two writes leaves). The final listing is unavailable.
    var faulty = true
    flaky.failBefore = (op, table, item) => faulty && op == "put" && isNoteWrite(table, item)
    val r1 = new RunLoader(
      f.ports.copy(tables = flaky, graph = listingDownFrom(f, accepted = 1)),
      settings(),
      new RecordingSleeper
    ).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    assert(flaky.failed > 0, "the note write was refused")
    assertEquals(f.graph.acceptedIds, Vector("load-0001"))
    assertEquals(status(f, attempt1), Some("NOT_ACCEPTED"))
    assertEquals(record(f, attempt1).flatMap(_.acceptedAfter), None, "the note write failed")
    assertEquals(record(f, attempt1).flatMap(_.checkedThrough), None, "no final listing")
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0001")
    )

    // Pass 2: load-0001 FAILED, the folder is resubmitted with RESUME (load-0002), the
    // relationships set is submitted (load-0003), and the final listing is unavailable again.
    faulty = false
    val r2 = new RunLoader(
      f.ports.copy(tables = flaky, graph = listingDownFrom(f, accepted = 3)),
      settings(),
      new RecordingSleeper
    ).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.PARTIAL, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))
    assertEquals(
      ledgerItem(f, RunLedger.neptuneStep("nodes")).flatMap(_.string("loadId")),
      Some("load-0002"),
      "the Neptune step moved on: no Neptune step holds load-0001 any more"
    )
    val noted2 = record(f, attempt1).flatMap(_.acceptedAfter)

    // Pass 3: every listing is available.
    val r3 = loader(f).load(location, fullInputs)
    println(
      s"P13B-R4-04 PROVENANCE source=dblp-derived Phase 7 sample run $RunId (TestKit.realFiles) " +
        s"rule=$LoaderRuleVersion output=in-memory fakes only counters=passes=" +
        s"${r1.status},${r2.status},${r3.status} submitsAccepted=${f.graph.requests.size} " +
        s"listings=${f.graph.listCalls} ledgerFaults=${flaky.failed}"
    )
    assert(
      !r3.neptuneSubmitAttempts.exists(_.outcome == SubmitOutcome.RECONCILED),
      r3.neptuneSubmitAttempts.toString
    )
    assertEquals(status(f, attempt1), Some("NOT_ACCEPTED"), "load-0001 is not a late load of #1")
    assertEquals(record(f, attempt1).map(_.attempt.loadIds), Some(Vector.empty[String]))
    assertEquals(r3.status, RunStatus.COMPLETED, r3.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 3, "nothing submitted in pass 3")
    assertEquals(
      record(f, attempt1).flatMap(_.checkedThrough),
      Some(Vector("load-0003", "load-0002", "load-0001"))
    )
    assertEquals(r3.ruleVersion, "storage-loader/13")
    // The repair: the next pass noted load-0001 (held by the Neptune step, owned by no attempt
    // record) in #1 before it scanned anything, then load-0002 as returned directly.
    assertEquals(noted2, Some(Vector("load-0001", "load-0002")))
  }

  test(
    "P13B-R4-04: the repair is idempotent: an ID an attempt record already owns is not written again"
  ) {
    val f = seeded()
    f.graph.transientNext(1)
    f.graph.failNextLoads(1)
    new RunLoader(
      f.ports.copy(graph = listingDownFrom(f, accepted = 3)),
      settings(),
      new RecordingSleeper
    ).load(location, fullInputs)
    val before = ledgerItem(f, attempt1)
    assertEquals(
      record(f, attempt1).flatMap(_.acceptedAfter),
      Some(Vector("load-0001", "load-0002"))
    )
    val flaky = new FlakyTables(f.tables)
    var noteWrites = 0
    flaky.failBefore = (op, table, item) => {
      if (op == "put" && isNoteWrite(table, item)) noteWrites += 1
      false
    }
    // Pass 2 with the final listing down: the Neptune step holds load-0002, which #1 already owns.
    new RunLoader(
      f.ports.copy(tables = flaky, graph = listingDownFrom(f, accepted = 3)),
      settings(),
      new RecordingSleeper
    ).load(location, fullInputs)
    assertEquals(noteWrites, 0)
    assertEquals(ledgerItem(f, attempt1), before)
  }

  test("an attempt record written before storage-loader/10 reads acceptedAfter as None") {
    val old =
      """{"attempt":{"kind":"nodes","source":"s3://b/k/","mode":"NEW","attempt":1,""" +
        """"outcome":"NOT_ACCEPTED","loadIds":[],"error":"e","ledgerStep":"s","detail":"d"},""" +
        """"request":"{}","listedBefore":[]}"""
    val r = Contracts.parse[SubmitAttemptRecord](old)(using SubmitAttemptRecord.rw)
    assertEquals(r.map(_.acceptedAfter), Right(None))
    assertEquals(r.map(_.ownLoadIds), Right(Vector.empty[String]))
  }
}
