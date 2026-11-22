package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.Contracts
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** P11-REPAIR-22 (code-reviewer round 3, finding P11-R3-01). Under `storage-loader/8` the
  * late-acceptance scan (`LateWatch.scan`) took as "recorded by the run" only the noted IDs (the
  * Neptune steps' load IDs at the start of the pass and the IDs of the pass) and the load IDs of
  * the OPEN attempt steps. A load recorded only in a RECONCILED attempt step, which the Neptune
  * step no longer holds, was therefore taken for a late load of an older NOT_ACCEPTED attempt of
  * the same folder whose window holds it, and recorded a second time ("accepted late").
  *
  * Failure input, both tests: nodes attempt #1 NOT_ACCEPTED (`transientNext`), attempt #2 accepted
  * with its response lost (`loseNextResponses`) and RECONCILED with `load-0001`, which Neptune
  * reports FAILED (`failNextLoads`), so the folder is resubmitted with RESUME and the Neptune step
  * moves to the new load. The final listing of pass 1 is unavailable, so #1 gets no
  * `checkedThrough`. Pass 2 lists `load-0001` inside #1's window. Expected (`storage-loader/9`):
  * every attempt step's load IDs are known to the scan, so #1 stays NOT_ACCEPTED, no load ID is
  * held by two attempt steps, and `load-0001` is not reported as a late load of #1.
  *
  * On the real Phase 7 sample (`TestKit.realFiles`) through the in-memory fakes only.
  */
class LateKnownLoadSpec extends FunSuite {

  private val nodesOnly: GraphLoadRequest => Boolean = _.source.contains("/nodes/")

  private def stepStatus(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string(Tables.Status))

  private def stepLoadId(f: Fakes, step: String): Option[String] =
    ledgerItem(f, step).flatMap(_.string("loadId"))

  private def checkedThrough(f: Fakes, step: String): Option[Vector[String]] =
    ledgerItem(f, step)
      .flatMap(_.string("detail"))
      .flatMap(d => ujson.read(d).obj.get("checkedThrough"))
      .flatMap(v => if (v.isNull) None else Some(v.arr.map(_.str).toVector))

  /** Every attempt step of the run (both kinds) with the load IDs its record holds. */
  private def attemptLoads(f: Fakes): Vector[(String, Vector[String])] =
    for {
      kind <- Vector("nodes", "relationships")
      n <- (1 to RunLedger.MaxSubmitAttemptSteps).toVector
      step = RunLedger.neptuneSubmitStep(kind, n)
      item <- ledgerItem(f, step).toVector
    } yield {
      val ids = item
        .string("detail")
        .flatMap(d =>
          Contracts.parse[SubmitAttemptRecord](d)(using SubmitAttemptRecord.rw).toOption
        )
        .map(_.attempt.loadIds)
        .getOrElse(Vector.empty)
      step -> (item.string("loadId").toVector ++ ids).distinct
    }

  /** Load IDs held by more than one attempt step. */
  private def claimedTwice(f: Fakes): Map[String, Vector[String]] =
    attemptLoads(f)
      .flatMap((step, ids) => ids.map(_ -> step))
      .groupBy(_._1)
      .view
      .mapValues(_.map(_._2))
      .filter(_._2.size > 1)
      .toMap

  /** The fake graph, with every listing unavailable once `accepted` loads exist. */
  private def listingDownFrom(f: Fakes, accepted: Int): GraphBulkLoader = new GraphBulkLoader {
    def submit(r: GraphLoadRequest): Either[StorageError, String] = f.graph.submit(r)
    def status(id: String) = f.graph.status(id)
    override def listLoads(limit: Int) =
      if (f.graph.requests.size >= accepted)
        Left(StorageError.Transient("neptune-loader", "503 listing unavailable"))
      else f.graph.listLoads(limit)
  }

  private def provenance(test: String, f: Fakes, reports: Vector[LoadReport]): Unit =
    println(
      s"P11-REPAIR-22 PROVENANCE test=$test source=dblp-derived Phase 7 sample run $RunId " +
        s"(TestKit.realFiles) rule=$LoaderRuleVersion output=in-memory fakes only counters=" +
        s"passes=${reports.map(_.status).mkString(",")} submitsAccepted=${f.graph.requests.size} " +
        s"attemptSteps=${attemptLoads(f).size} loadsClaimedTwice=${claimedTwice(f).size} " +
        s"listings=${f.graph.listCalls}"
    )

  /** Pass 1 of both tests: the precondition every assertion below depends on. */
  private def pass1(f: Fakes, accepted: Int): LoadReport = {
    f.graph.transientNext(1) // nodes attempt #1: refused, proven NOT_ACCEPTED
    f.graph.loseNextResponses(1, nodesOnly) // nodes attempt #2: accepted as load-0001, reply lost
    val r1 = new RunLoader(
      f.ports.copy(graph = listingDownFrom(f, accepted)),
      settings(),
      new RecordingSleeper
    )
      .load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL, r1.entries.map(e => e.name -> e.status).toString)
    val run = ledgerItem(f, RunLedger.RunStep).flatMap(_.string("detail")).getOrElse("")
    assert(run.contains("late-acceptance sweep"), run)
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    assertEquals(checkedThrough(f, "neptune-submit#nodes#001"), None, "no final listing in pass 1")
    assertEquals(stepStatus(f, "neptune-submit#nodes#002"), Some("RECONCILED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#002"), Some("load-0001"))
    // The Neptune step no longer holds load-0001: it FAILED and the folder was resubmitted.
    assertEquals(stepLoadId(f, RunLedger.neptuneStep("nodes")), Some("load-0002"))
    r1
  }

  test(
    "P11-R3-01 final sweep: a load recorded only in a RECONCILED attempt step is not taken for a " +
      "late load of an older NOT_ACCEPTED attempt of the same folder"
  ) {
    val f = seeded()
    f.graph.failNextLoads(1) // load-0001 FAILED; the RESUME load-0002 completes
    val r1 = pass1(f, accepted = 3) // load-0001, load-0002, the relationships load-0003
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002", "load-0003"))

    val r2 = loader(f).load(location, fullInputs)
    provenance("p11-r3-01-final-sweep", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.requests.size, 3, "nothing submitted in pass 2")
    assertEquals(claimedTwice(f), Map.empty[String, Vector[String]])
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#001"), None)
    // Pass 2's final listing reached back past #1 and is stored with it.
    assertEquals(
      checkedThrough(f, "neptune-submit#nodes#001"),
      Some(Vector("load-0003", "load-0002", "load-0001"))
    )
    assert(
      !r2.neptuneSubmitAttempts.exists(a =>
        a.ledgerStep.contains("neptune-submit#nodes#001") && a.outcome == SubmitOutcome.RECONCILED
      ),
      r2.neptuneSubmitAttempts.toString
    )
    assertEquals(r2.ruleVersion, "storage-loader/14")
  }

  test(
    "P11-R3-01 before a submit: the pre-submit listing of a RESUME does not record a load held " +
      "only by a RECONCILED attempt step as a late load of an older NOT_ACCEPTED attempt"
  ) {
    val f = seeded()
    f.graph.failNextLoads(2) // load-0001 FAILED, the RESUME load-0002 FAILED as well
    val r1 = pass1(f, accepted = 2)
    assertEquals(f.graph.acceptedIds, Vector("load-0001", "load-0002"))
    assertEquals(stepStatus(f, RunLedger.neptuneStep("nodes")), Some(RunLedger.Failed))

    // Pass 2 resubmits the folder with RESUME; its pre-submit listing holds load-0001.
    val r2 = loader(f).load(location, fullInputs)
    provenance("p11-r3-01-before-submit", f, Vector(r1, r2))
    assertEquals(r2.status, RunStatus.COMPLETED, r2.entries.map(e => e.name -> e.status).toString)
    assertEquals(f.graph.acceptedIds.size, 4, "the nodes RESUME and the relationships load")
    assertEquals(claimedTwice(f), Map.empty[String, Vector[String]])
    assertEquals(stepStatus(f, "neptune-submit#nodes#001"), Some("NOT_ACCEPTED"))
    assertEquals(stepLoadId(f, "neptune-submit#nodes#001"), None)
    assert(
      !r2.neptuneSubmitAttempts.exists(a =>
        a.ledgerStep.contains("neptune-submit#nodes#001") && a.outcome == SubmitOutcome.RECONCILED
      ),
      r2.neptuneSubmitAttempts.toString
    )
    assertEquals(r2.ruleVersion, "storage-loader/14")
  }
}
