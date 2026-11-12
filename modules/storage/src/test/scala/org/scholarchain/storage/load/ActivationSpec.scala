package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** The active-run pointer written by the loader on COMPLETED (Phase 7 human decision "Loader on
  * completion (Recommended)"), and retried ledger and registry calls (review round 11 N5).
  */
class ActivationSpec extends FunSuite {

  private val registry = physical(Tables.ArtifactRegistry)
  private val ledger = physical(Tables.RunLedger)
  private val Older = "run-00000000000000000000000000000001"
  private val Newer = "run-0000000000000000000000000000000a"

  private def pointer(f: Fakes) =
    activeItem(f).map(p => (p.string(Tables.RunIdAttr), p.long(Tables.Version)))

  private def isPointerPut(t: String, i: Item) =
    t == registry && i.string("artifactType").contains(Tables.ActiveType)

  test("the first COMPLETED run creates the pointer with IfAbsent") {
    val f = seeded()
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(
      r.activation.map(a => (a.status, a.activeRunId)),
      Some((ActivationStatus.ACTIVATED, Some(RunId)))
    )
    val p = activeItem(f).get
    assertEquals(p.string(Tables.RunIdAttr), Some(RunId))
    assertEquals(p.string(Tables.SourceVersionAttr), Some(Snapshot))
    assertEquals(p.long(Tables.Version), Some(1L))
    assertEquals(p.string(Tables.ContentHash), Some(r.loadManifestSha256))
    assertEquals(p.string("reportRef"), loadRecords(f).head.string("reportRef"))
  }

  test("activation happens only after the report, the registry record and the COMPLETED run step") {
    val f = seeded()
    var seen: Option[(Option[String], Int, Int)] = None
    f.tables.beforePut = (t, i) =>
      if (seen.isEmpty && isPointerPut(t, i))
        seen = Some(
          (
            ledgerItem(f, RunLedger.RunStep).flatMap(_.string(Tables.Status)),
            loadRecords(f).size,
            f.objects.keys("test-curated", s"reports/load-reports/$RunId/").size
          )
        )
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.COMPLETED)
    assertEquals(seen, Some((Some(RunLedger.Completed), 1, 1)))
  }

  test("the pointer moves from an older run with IfVersion, never to an older run") {
    val f = seeded()
    seedActive(f, Older, "snapshot-2026-11-01", version = 7)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(pointer(f), Some((Some(RunId), Some(8L))))
    // A pointer naming a newer run (a state this loader never leaves; seeded) stays as it is.
    val g = seeded()
    seedActive(g, Newer, "snapshot-2026-11-10", version = 3)
    val r2 = loader(g).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
    assertEquals(
      r2.activation.map(a => (a.status, a.activeRunId)),
      Some((ActivationStatus.NOT_ACTIVATED, Some(Newer)))
    )
    assertEquals(pointer(g), Some((Some(Newer), Some(3L))))
    // Same snapshot, or a pointer without its sourceVersion: left as it is (fail closed).
    val h = seeded()
    seedActive(h, Older, Snapshot)
    val r3 = loader(h).load(location, fullInputs)
    assert(r3.activation.exists(_.detail.contains("same snapshot")), r3.activation)
    assertEquals(pointer(h), Some((Some(Older), Some(1L))))
    val k = seeded()
    k.tables.seed(
      registry,
      Item(
        Map(
          "artifactType" -> AttributeValue.S(Tables.ActiveType),
          "artifactId" -> AttributeValue.S(Tables.ActiveSparkRun),
          Tables.RunIdAttr -> AttributeValue.S(Older),
          Tables.Version -> AttributeValue.num(2)
        )
      )
    )
    val r4 = loader(k).load(location, fullInputs)
    assertEquals(r4.activation.map(_.status), Some(ActivationStatus.NOT_ACTIVATED))
    assertEquals(pointer(k), Some((Some(Older), Some(2L))))
  }

  test("a lost race re-reads the pointer and checks the order again") {
    // Lost to a NEWER run: the pointer stays on it.
    val f = seeded()
    var raced = false
    f.tables.beforePut = (t, i) =>
      if (!raced && isPointerPut(t, i)) {
        raced = true
        seedActive(f, Newer, "snapshot-2026-11-10")
      }
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED)
    assertEquals(
      r.activation.map(a => (a.status, a.activeRunId)),
      Some((ActivationStatus.NOT_ACTIVATED, Some(Newer)))
    )
    assertEquals(pointer(f), Some((Some(Newer), Some(1L))))
    // Lost to an OLDER run: re-read, re-checked, then replaced with IfVersion.
    val g = seeded()
    var raced2 = false
    g.tables.beforePut = (t, i) =>
      if (!raced2 && isPointerPut(t, i)) {
        raced2 = true
        seedActive(g, Older, "snapshot-2026-11-01", version = 4)
      }
    val r2 = loader(g).load(location, fullInputs)
    assertEquals(r2.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(pointer(g), Some((Some(RunId), Some(5L))))
  }

  test(
    "a PARTIAL run is never activated; ALREADY_LOADED activates a registered run whose pointer lags"
  ) {
    val f = seeded()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val r1 = loader(f).load(location, fullInputs)
    assertEquals((r1.status, r1.activation, activeItem(f)), (RunStatus.PARTIAL, None, None))
    f.graph.complete("load-0001")
    f.graph.complete("load-0002")
    assertEquals(
      loader(f).load(location, fullInputs).activation.map(_.status),
      Some(ActivationStatus.ACTIVATED)
    )
    // The pointer lags (as after a crash between COMPLETED and activation): seeded back.
    seedActive(f, Older, "snapshot-2026-11-01", version = 9)
    val r3 = loader(f).load(location, fullInputs)
    assertEquals(r3.status, RunStatus.ALREADY_LOADED)
    assertEquals(r3.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(pointer(f), Some((Some(RunId), Some(10L))))
    // Idempotent: the pointer already names the run, so nothing is written.
    val before = f.mutations
    val r4 = loader(f).load(location, fullInputs)
    assertEquals(r4.activation.map(_.status), Some(ActivationStatus.ALREADY_ACTIVE))
    assertEquals(f.mutations, before)
  }

  // ---- retried ledger and registry calls (round 11 N5) -------------------------------------------

  test("round 11 N5: every RunLedger and ArtifactRegistry call is retried on transient errors") {
    val f = seeded()
    val flaky = new FlakyTables(f.tables)
    var n = 0
    // The first attempt of every get and put on the two tables fails; the retry succeeds.
    flaky.failBefore = (_, t, _) => (t == ledger || t == registry) && { n += 1; n % 2 == 1 }
    val sleeper = new RecordingSleeper
    val r =
      new RunLoader(f.ports.copy(tables = flaky), settings(), sleeper).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal.toString)
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assert(flaky.failed > 20, flaky.failed)
    val run = ledgerItem(f, RunLedger.RunStep).get
    assertEquals(
      (run.string(Tables.Status), run.string(RunLedger.LeaseOwner)),
      (Some(RunLedger.Completed), None)
    )
    assertEquals(graphWriterItem(f).flatMap(_.string(Tables.LeaseOwnerAttr)), None)
  }

  test("round 11 N5: a release applied but answered with a transient error counts as done") {
    val f = seeded()
    val flaky = new FlakyTables(f.tables)
    var lost = 0
    flaky.loseResponse = (_, t, i) =>
      lost == 0 && t == ledger && i.exists(x =>
        x.string("step").contains(RunLedger.RunStep) &&
          x.string(Tables.Status).contains(RunLedger.Completed)
      ) && { lost += 1; true }
    val r = new RunLoader(f.ports.copy(tables = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(lost, 1)
    assertEquals(r.status, RunStatus.COMPLETED, r.refusal.toString)
    assertEquals(r.activation.map(_.status), Some(ActivationStatus.ACTIVATED))
    assertEquals(
      ledgerItem(f, RunLedger.RunStep).flatMap(_.string(Tables.Status)),
      Some(RunLedger.Completed)
    )
  }

  test("round 11 N5: a refusal on the first attempt is a real conflict and is never re-read") {
    val f = fakes()
    val flaky = new FlakyTables(f.tables)
    val key = ItemKey("runId" -> AttributeValue.S(RunId), Some("step" -> AttributeValue.S("s")))
    val item = Item(
      Map(
        "runId" -> AttributeValue.S(RunId),
        "step" -> AttributeValue.S("s"),
        Tables.Version -> AttributeValue.num(1)
      )
    )
    f.tables.seed(ledger, item)
    val r = ConditionalPut.put(
      flaky,
      ledger,
      key,
      item,
      PutCondition.IfAbsent,
      RetryPolicy.Default,
      new RecordingSleeper
    )
    assert(r.left.exists(_.isInstanceOf[StorageError.ConditionFailed]), r)
    assertEquals(f.tables.calls.getOrElse("get", 0), 0)
  }
}
