package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P15-WO-50 (`storage-loader/14`): the Neptune bulk-load `parallelism` default is LOW, not MEDIUM.
  * Experiment B's nodes load (86,395 researchers in `Researcher/part-00000.csv`) FAILED on
  * `db.t4g.medium` at MEDIUM. The earlier passes are known only to have FAILED: their cause was not
  * recorded before `storage-loader/13`. The `/13` diagnostic pass recorded
  * `LOAD_CANCELLED_DUE_TO_ERRORS` with one `OUT_OF_MEMORY_ERROR` error log
  * (`docs/agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json`).
  * Outcome (P15-WO-54): B4 then completed at LOW on `db.r6g.large`
  * (`docs/agent-runs/phase-15/verification/b4-rerun/`); the instance class changed at the same
  * time, so that run does not show which change was needed.
  *
  * The run ledger of Experiment B already holds Neptune steps, submit attempts and failure steps
  * written at MEDIUM, so these tests start from a ledger that a MEDIUM pass left and run the next
  * pass with the default settings. They show that a changed parallelism is not a different set (the
  * set hash and the folder depend only on the staged files), refuses nothing, submits each folder
  * once, and keeps every `neptune-failure#` step. Under `storage-loader/13` the first test fails at
  * its first assertion, the settings default (`assertEquals(settings().parallelism,
  * LoadParallelism.LOW)`, line 100 when P15-WO-50 was reviewed), before any request is sent; the
  * second, third and fourth fail because a request they send carries MEDIUM (in the fourth, the
  * relationships request; the nodes load adopted from its attempt step keeps MEDIUM under both
  * rules). The last fails only on the recorded rule version: a COMPLETED load is not changed by
  * this rule.
  *
  * Fakes only (in-memory object store, key-value store and bulk loader, the Phase 7 sample run); no
  * AWS call.
  */
class NeptuneParallelismSpec extends FunSuite {

  private val medium: LoadSettings = settings().copy(parallelism = LoadParallelism.MEDIUM)

  private def pass(f: Fakes, s: LoadSettings = settings()): LoadReport =
    loader(f, s).load(location, fullInputs)

  private def ledgerItems(f: Fakes): Vector[Item] =
    f.tables
      .items(physical(Tables.RunLedger))
      .filter(_.string("runId").contains(RunId))

  private def failureItems(f: Fakes): Vector[Item] =
    ledgerItems(f).filter(_.string("step").exists(_.startsWith(RunLedger.NeptuneFailurePrefix)))

  private def failureRecord(i: Item): NeptuneFailureRecord =
    Contracts
      .parse[NeptuneFailureRecord](i.string("detail").get)(using NeptuneFailureRecord.rw)
      .fold(v => fail(v.toString), identity)

  private def step(f: Fakes, kind: String): Item =
    ledgerItem(f, RunLedger.neptuneStep(kind)).getOrElse(fail(s"no Neptune step $kind"))

  /** The request stored in a Neptune step's `detail` (`NeptuneLoad.requestJson`). */
  private def storedRequest(i: Item): GraphLoadRequest =
    NeptuneLoad
      .requestFromJson(i.string("detail").get)
      .fold(e => fail(s"${i.string("step")}: $e"), identity)

  private def summary(f: Fakes): String =
    f.graph.requests.map(q => s"${q.mode}/${q.parallelism} ${q.source}").mkString("\n")

  /** The failure Neptune reported for Experiment B's nodes load (redacted evidence), on `id`. */
  private def outOfMemory(f: Fakes)(id: String): Option[GraphLoadErrorDetail] = {
    val file = s"${f.graph.requests.head.source}Researcher/part-00000.csv"
    Some(
      GraphLoadErrorDetail(
        "LOAD_CANCELLED_DUE_TO_ERRORS",
        totalRecords = 0,
        parsingErrors = 0,
        datatypeMismatchErrors = 0,
        insertErrors = 0,
        failedFeeds = Vector(GraphLoadFeed(file, "LOAD_FAILED", 0, 0, 0, 0)),
        failedFeedsTotal = 1,
        errorLogs = Vector(
          GraphLoadErrorLog(
            "OUT_OF_MEMORY_ERROR",
            s"Out of memory error. Resume load and try again. ($id)",
            file,
            0L
          )
        ),
        errorStartIndex = Some(1L),
        errorEndIndex = Some(1L),
        truncated = false
      )
    )
  }

  private def provenance(test: String, f: Fakes, r: LoadReport): Unit =
    println(
      s"P15-WO-50 PROVENANCE test=$test source=dblp-derived Phase 7 sample run $RunId " +
        s"(TestKit.realFiles) rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"submits=${f.graph.requests.size} " +
        s"low=${f.graph.requests.count(_.parallelism == LoadParallelism.LOW)} " +
        s"medium=${f.graph.requests.count(_.parallelism == LoadParallelism.MEDIUM)} " +
        s"failureSteps=${failureItems(f).size} status=${r.status}"
    )

  // ---- 1. a new request ---------------------------------------------------------------------------

  test("P15-WO-50: a new bulk-load request carries parallelism LOW") {
    assertEquals(settings().parallelism, LoadParallelism.LOW)
    assertEquals(LoaderRuleVersion, "storage-loader/14")
    val f = seeded()
    // The loads stay running, so each Neptune step still holds the request it sent.
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val r = pass(f)
    provenance("new-request-low", f, r)
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals(r.ruleVersion, "storage-loader/14")
    assertEquals(f.graph.requests.map(_.mode), Vector(LoadMode.NEW, LoadMode.NEW), summary(f))
    assertEquals(f.graph.requests.map(_.parallelism), Vector.fill(2)(LoadParallelism.LOW))
    // The request stored in each Neptune step is the one sent, with LOW in its API body.
    Vector("nodes", "relationships").zip(f.graph.requests).foreach { (kind, sent) =>
      val i = step(f, kind)
      assertEquals(i.string(Tables.Status), Some("SUBMITTED"))
      assertEquals(storedRequest(i), sent)
      assert(i.string("detail").get.contains("\"parallelism\":\"LOW\""), i.toString)
    }
  }

  // ---- 2. a set submitted at MEDIUM and found FAILED ------------------------------------------------

  test(
    "P15-WO-50: a MEDIUM load found FAILED (out of memory) is resubmitted once with RESUME at LOW " +
      "under the same set hash, and its failure step is kept"
  ) {
    val f = seeded()
    // Pass 1 at MEDIUM (storage-loader/13): both loads are accepted and still running.
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    assertEquals(pass(f, medium).status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.map(_.parallelism), Vector.fill(2)(LoadParallelism.MEDIUM))
    val nodes1 = step(f, "nodes")
    val rels1 = step(f, "relationships")
    assertEquals(nodes1.string(Tables.Status), Some("SUBMITTED"))
    assertEquals(storedRequest(nodes1).parallelism, LoadParallelism.MEDIUM)
    val sources = f.graph.requests.map(_.source)
    // Neptune cancels the nodes load out of memory; the relationships load fails on it.
    f.graph.failureDetail = outOfMemory(f)
    f.graph.fail("load-0001")
    f.graph.initialState = GraphLoadState.COMPLETED

    // Pass 2 with the default settings (LOW).
    val r = pass(f)
    provenance("medium-failed-resume-low", f, r)
    assertEquals(r.status, RunStatus.COMPLETED, r.entries.map(e => e.name -> e.detail).toString)
    // Each folder is resubmitted exactly once, with RESUME at LOW, to the same source: no NEW
    // submit of another folder, no second submit, nothing refused.
    val again = f.graph.requests.drop(2)
    assertEquals(again.map(_.mode), Vector(LoadMode.RESUME, LoadMode.RESUME), summary(f))
    assertEquals(again.map(_.parallelism), Vector.fill(2)(LoadParallelism.LOW))
    assertEquals(again.map(_.source), sources)
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003", "load-0004"))
    assertEquals(r.neptuneSubmitAttempts.map(_.outcome).toSet, Set(SubmitOutcome.ACCEPTED))
    // The same set: the Neptune steps keep their set hash and now hold the LOW RESUME request.
    val nodes2 = step(f, "nodes")
    val rels2 = step(f, "relationships")
    assertEquals(nodes2.string(Tables.ContentHash), nodes1.string(Tables.ContentHash))
    assertEquals(rels2.string(Tables.ContentHash), rels1.string(Tables.ContentHash))
    assertEquals(
      (nodes2.string(Tables.Status), nodes2.string("loadId")),
      (Some("LOADED"), Some("load-0003"))
    )
    assertEquals(
      (rels2.string(Tables.Status), rels2.string("loadId")),
      (Some("LOADED"), Some("load-0004"))
    )
    // The failure steps of the MEDIUM loads are kept: created once, with the set hash and the cause.
    val byStep = failureItems(f).map(i => i.string("step").get -> i).toMap
    assertEquals(
      byStep.keySet,
      Set("neptune-failure#nodes#load-0001", "neptune-failure#relationships#load-0002")
    )
    val n = byStep("neptune-failure#nodes#load-0001")
    assertEquals(n.long(Tables.Version), Some(1L))
    assertEquals(n.string(Tables.ContentHash), nodes1.string(Tables.ContentHash))
    val rec = failureRecord(n)
    assertEquals(rec.status, "LOAD_CANCELLED_DUE_TO_ERRORS")
    assertEquals(rec.detail, outOfMemory(f)("load-0001"))
    assertEquals(rec.detail.get.errorLogs.map(_.errorCode), Vector("OUT_OF_MEMORY_ERROR"))
    assertEquals(
      failureRecord(byStep("neptune-failure#relationships#load-0002")).errors,
      Vector("LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED")
    )

    // Pass 3: the run is loaded; nothing is submitted again and the failure steps stay as they were.
    val kept = failureItems(f)
    assertEquals(pass(f).status, RunStatus.ALREADY_LOADED)
    assertEquals(f.graph.requests.size, 4)
    assertEquals(failureItems(f), kept)
  }

  test(
    "P15-WO-50: a Neptune step left FAILED by a MEDIUM pass is resubmitted with RESUME at LOW, " +
      "and the failure step it already has is not written again"
  ) {
    val f = seeded()
    f.graph.failureDetail = outOfMemory(f) // evaluated when the load fails, after the submit
    f.graph.failNextLoads(1)
    // Pass 1 at MEDIUM with resubmitFailedLoads off (the diagnosis pass): FAILED, recorded, kept.
    val r1 = pass(f, medium.copy(resubmitFailedLoads = false))
    assertEquals(r1.status, RunStatus.PARTIAL)
    assertEquals(
      f.graph.requests.map(q => (q.mode, q.parallelism)),
      Vector((LoadMode.NEW, LoadParallelism.MEDIUM))
    )
    val nodes1 = step(f, "nodes")
    assertEquals(nodes1.string(Tables.Status), Some("FAILED"))
    val failed1 = failureItems(f)
    assertEquals(failed1.flatMap(_.string("step")), Vector("neptune-failure#nodes#load-0001"))

    // Pass 2 with the default settings (LOW): the FAILED step is resubmitted once with RESUME.
    val r2 = pass(f)
    provenance("medium-failed-step-resume-low", f, r2)
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.detail).toString)
    assertEquals(
      f.graph.requests.drop(1).map(q => (q.mode, q.parallelism)),
      Vector((LoadMode.RESUME, LoadParallelism.LOW), (LoadMode.NEW, LoadParallelism.LOW)),
      summary(f)
    )
    assertEquals(f.graph.requests(1).source, f.graph.requests(0).source)
    val nodes2 = step(f, "nodes")
    assertEquals(nodes2.string(Tables.ContentHash), nodes1.string(Tables.ContentHash))
    assertEquals(
      (nodes2.string(Tables.Status), nodes2.string("loadId")),
      (Some("LOADED"), Some("load-0002"))
    )
    // The failure step written by the MEDIUM pass is unchanged (version 1, same detail).
    assertEquals(failureItems(f), failed1)
    assertEquals(failureRecord(failed1.head).detail, outOfMemory(f)("load-0001"))
  }

  // ---- 3. the reconcile and late-acceptance scans -------------------------------------------------

  test(
    "P15-WO-50: a MEDIUM submit Neptune accepted late is adopted by the LOW pass, not submitted " +
      "again, and recorded with the request it was sent with"
  ) {
    val f = seeded()
    val max = RetryPolicy.Default.maxAttempts
    // Pass 1 at MEDIUM: every attempt of the nodes folder is NOT_ACCEPTED; the last is in flight.
    f.graph.transientNext(max - 1)
    f.graph.acceptLate(1, afterListings = Int.MaxValue)
    assertEquals(pass(f, medium).status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests, Vector.empty)
    val attempts = (1 to max).map(n => f"neptune-submit#nodes#$n%03d")
    attempts.foreach { a =>
      val rec = ledgerItem(f, a)
        .flatMap(_.string("detail"))
        .flatMap(d =>
          Contracts.parse[SubmitAttemptRecord](d)(using SubmitAttemptRecord.rw).toOption
        )
        .getOrElse(fail(s"no attempt record in $a"))
      assertEquals(
        NeptuneLoad.requestFromJson(rec.request).map(_.parallelism),
        Right(LoadParallelism.MEDIUM)
      )
    }
    // Neptune registers the MEDIUM request between the passes; it is still running.
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    f.graph.registerLateNow()

    // Pass 2 with the default settings (LOW): the late load is found and adopted.
    val r2 = pass(f)
    provenance("late-medium-adopted", f, r2)
    assertEquals(r2.status, RunStatus.PARTIAL, r2.entries.map(e => e.name -> e.detail).toString)
    // The nodes folder is never submitted at LOW: the late MEDIUM load is its load of record.
    assertEquals(
      f.graph.requests.map(q => (q.mode, q.parallelism)),
      Vector((LoadMode.NEW, LoadParallelism.MEDIUM), (LoadMode.NEW, LoadParallelism.LOW)),
      summary(f)
    )
    val nodes2 = step(f, "nodes")
    assertEquals(
      (nodes2.string(Tables.Status), nodes2.string("loadId")),
      (Some("SUBMITTED"), Some("load-0001"))
    )
    assertEquals(ledgerItem(f, attempts.last).flatMap(_.string(Tables.Status)), Some("RECONCILED"))
    // The step names the request Neptune ran (MEDIUM), not one built from the new settings.
    assertEquals(storedRequest(nodes2), f.graph.requests.head)
    assertEquals(storedRequest(step(f, "relationships")), f.graph.requests(1))

    // Pass 3 (LOW): both loads complete; still one submit per folder.
    f.graph.initialState = GraphLoadState.COMPLETED
    f.graph.complete("load-0001")
    val r3 = pass(f)
    assertEquals(r3.status, RunStatus.COMPLETED, r3.entries.map(e => e.name -> e.detail).toString)
    assertEquals(f.graph.requests.size, 2, summary(f))
    assertEquals(f.graph.requests.groupBy(_.source).values.map(_.size).max, 1)
    assertEquals(step(f, "nodes").string("loadId"), Some("load-0001"))
    assertEquals(failureItems(f), Vector.empty)
  }

  // ---- 4. a COMPLETED load ------------------------------------------------------------------------

  test(
    "P15-WO-50: a load submitted at MEDIUM that Neptune reports COMPLETED is LOADED, never " +
      "submitted at LOW, and stays as it was"
  ) {
    val f = seeded()
    // Pass 1 at MEDIUM: both loads accepted and running.
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    assertEquals(pass(f, medium).status, RunStatus.PARTIAL)
    val requests = f.graph.requests
    assertEquals(requests.map(_.parallelism), Vector.fill(2)(LoadParallelism.MEDIUM))
    val rels1 = step(f, "relationships")

    // Pass 2 (LOW): Neptune reports the nodes load COMPLETED; the relationships load still runs.
    f.graph.complete("load-0001")
    val r2 = pass(f)
    assertEquals(r2.status, RunStatus.PARTIAL)
    assertEquals(r2.ruleVersion, "storage-loader/14")
    assertEquals(f.graph.requests, requests, "nothing submitted")
    assertEquals(r2.neptuneSubmitAttempts, Vector.empty)
    val nodes2 = step(f, "nodes")
    assertEquals(
      (nodes2.string(Tables.Status), nodes2.string("loadId")),
      (Some("LOADED"), Some("load-0001"))
    )
    // The relationships step still holds its MEDIUM request (polled, not rewritten).
    assertEquals(step(f, "relationships"), rels1)
    assertEquals(storedRequest(rels1).parallelism, LoadParallelism.MEDIUM)

    // Pass 3 (LOW): the LOADED nodes step is not written again; the relationships load completes.
    f.graph.initialState = GraphLoadState.COMPLETED
    f.graph.complete("load-0002")
    val r3 = pass(f)
    provenance("completed-unchanged", f, r3)
    assertEquals(r3.status, RunStatus.COMPLETED, r3.entries.map(e => e.name -> e.detail).toString)
    assertEquals(r3.ruleVersion, "storage-loader/14")
    assertEquals(f.graph.requests, requests, "nothing submitted")
    assertEquals(r3.neptuneSubmitAttempts, Vector.empty)
    assertEquals(step(f, "nodes"), nodes2)
    assertEquals(
      (step(f, "relationships").string(Tables.Status), step(f, "relationships").string("loadId")),
      (Some("LOADED"), Some("load-0002"))
    )
    assertEquals(r3.neptuneLoadIds, Vector.empty, "no load accepted in this pass")
    // Pass 4: the run is loaded and nothing is submitted.
    assertEquals(pass(f).status, RunStatus.ALREADY_LOADED)
    assertEquals(f.graph.requests, requests)
    assertEquals(failureItems(f), Vector.empty)
  }
}
