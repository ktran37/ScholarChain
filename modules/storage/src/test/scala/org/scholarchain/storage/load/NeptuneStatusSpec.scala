package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** Neptune completion (review round 8 finding 1) and staged-set folders (finding 2), on the real
  * sample through the fakes.
  */
class NeptuneStatusSpec extends FunSuite {

  private def neptuneEntries(r: LoadReport) =
    r.entries.filter(e => e.target == "NEPTUNE" && e.format == "CSV")
  private def step(f: Fakes, kind: String) =
    ledgerItem(f, RunLedger.neptuneStep(kind)).flatMap(_.string(Tables.Status))

  test("a submitted load is not complete: IN_PROGRESS keeps the run PARTIAL and unregistered") {
    val f = seeded()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val r1 = loader(f).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    assert(neptuneEntries(r1).forall(_.status == EntryStatus.SUBMITTED), neptuneEntries(r1))
    assertEquals(
      (step(f, "nodes"), step(f, "relationships")),
      (Some("SUBMITTED"), Some("SUBMITTED"))
    )
    assertEquals(ledgerItem(f, RunLedger.RunStep).flatMap(_.string(Tables.Status)), Some("PARTIAL"))
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    assertEquals(f.objects.keys("test-curated", "reports/load-reports/"), Vector.empty)
    // The relationships load waits for the pending nodes load.
    assertEquals(f.graph.requests.map(_.dependencies), Vector(Vector.empty, Vector("load-0001")))
    // A second pass while still running: polls the stored load IDs, submits nothing.
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.PARTIAL)
    assertEquals(f.graph.requests.size, 2)
    // Neptune finishes; the next pass records LOADED, stores the report, registers and completes.
    f.graph.complete("load-0001")
    f.graph.complete("load-0002")
    val r3 = loader(f).load(location, fullInputs)
    assertEquals(r3.status, RunStatus.COMPLETED, r3.entries.filter(_.target == "NEPTUNE").toString)
    assert(neptuneEntries(r3).forall(_.status == EntryStatus.LOADED), neptuneEntries(r3))
    assertEquals(f.graph.requests.size, 2, "nothing resubmitted")
    assertEquals((step(f, "nodes"), step(f, "relationships")), (Some("LOADED"), Some("LOADED")))
    assertEquals(loadRecords(f).size, 1)
    assertEquals(activeItem(f).flatMap(_.string(Tables.RunIdAttr)), Some(RunId))
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.ALREADY_LOADED)
  }

  test("a FAILED load reopens the step and is resubmitted with RESUME on the same folder") {
    val f = seeded()
    f.graph.failNextLoads(1) // the nodes load fails once
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.COMPLETED, neptuneEntries(r).toString)
    val modes = f.graph.requests.map(q => (q.source.contains("/nodes/"), q.mode))
    assertEquals(
      modes,
      Vector((true, LoadMode.NEW), (true, LoadMode.RESUME), (false, LoadMode.NEW))
    )
    assertEquals(f.graph.requests(0).source, f.graph.requests(1).source)
    assertEquals(r.neptuneLoadIds, Vector("load-0001", "load-0002", "load-0003"))
    val staged = f.objects.keys("test-graph", s"graph/neptune-load/$RunId/")
    assertEquals(f.graph.loaded, staged.map(k => s"s3://test-graph/$k").toSet)
  }

  test("a load that fails again stays FAILED; the relationships wait; the next pass resumes") {
    val f = seeded()
    f.graph.failNextLoads(2) // the nodes load and its resubmission fail
    val r1 = loader(f).load(location, fullInputs)
    assertEquals(r1.status, RunStatus.PARTIAL)
    val nodes = neptuneEntries(r1).filter(e =>
      Set("Researcher", "Work", "Venue", "Institution", "Topic").contains(e.name)
    )
    assert(nodes.forall(_.status == EntryStatus.FAILED), nodes)
    val rels = neptuneEntries(r1).filterNot(nodes.contains)
    assert(
      rels.forall(e =>
        e.status == EntryStatus.FAILED && e.detail.contains("nodes load is not complete")
      ),
      rels
    )
    assertEquals(f.graph.requests.size, 2, "the relationships load is not submitted")
    assertEquals(step(f, "nodes"), Some("FAILED"))
    assertEquals((loadRecords(f), activeItem(f)), (Vector.empty, None))
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
    assertEquals(
      f.graph.requests.map(_.mode),
      Vector(LoadMode.NEW, LoadMode.RESUME, LoadMode.RESUME, LoadMode.NEW)
    )
  }

  test("finding 2: adding a staged table stages a new folder, loaded with NEW") {
    // Pass 1 withholds AFFILIATED_WITH (no curated enrichment): relationships set S1, 4 layouts.
    val f = fakes()
    seed(f, withEnrichmentSource = true)
    val r1 = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(
      entry(r1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.WITHHELD
    )
    val s1 = f.graph.requests(1).source
    assertEquals(f.graph.filesOf("load-0002").size, 4)
    // Pass 2 curates the export: set S2 has 5 layouts, in a new folder, as a NEW load.
    val r2 = loader(f).load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED, neptuneEntries(r2).toString)
    assertEquals(f.graph.requests.size, 3, "the nodes set is unchanged and not resubmitted")
    val q = f.graph.requests(2)
    assertNotEquals(q.source, s1)
    assertEquals(q.mode, LoadMode.NEW)
    assert(
      f.graph.filesOf("load-0003").exists(_.contains("/AFFILIATED_WITH/")),
      f.graph.filesOf("load-0003")
    )
    assert(f.graph.loaded.exists(_.contains("/AFFILIATED_WITH/part-00000.csv")))
    // The S1 folder is unchanged (4 files): a loaded folder never gains a file.
    val s1Key = s1.stripPrefix("s3://test-graph/")
    assertEquals(f.objects.keys("test-graph", s1Key).size, 4)
    assertEquals(
      entry(r2, LoadTarget.NEPTUNE, "Researcher", OutputFormat.CSV).status,
      EntryStatus.ALREADY_LOADED
    )
  }

  test("finding 2: removing a staged table stages a new folder instead of a permanent mismatch") {
    val f = seeded()
    val m = loadManifest()
    def table(name: String) = {
      val e = m.entries.find(x => x.name == name && x.format == OutputFormat.CSV).get
      val files = RunFiles
        .tableFiles(f.objects, location.root, RunId, e, name, settings(), new RecordingSleeper)
        .toOption
        .get
      NeptuneLoad.validateTable(e, files, m.graphPolicyVersion, name).toOption.get
    }
    val rels = Vector("AUTHORED", "PUBLISHED_IN", "COAUTHORED_WITH", "HAS_TOPIC", "AFFILIATED_WITH")
      .map(table)
    val s = new RecordingSleeper
    val all =
      NeptuneLoad.stage(f.objects, settings(), s, RunId, rels).fold(r => fail(r.toString), identity)
    val fewer = NeptuneLoad
      .stage(f.objects, settings(), s, RunId, rels.filterNot(_.layout.name == "AFFILIATED_WITH"))
      .fold(r => fail(r.toString), identity)
    assertNotEquals(fewer.head.folder, all.head.folder)
    assertNotEquals(fewer.head.setHash, all.head.setHash)
    assertEquals(fewer.head.files.size, 4)
    assertEquals(f.objects.keys("test-graph", all.head.folder.key).size, 5)
    assertEquals(f.objects.keys("test-graph", fewer.head.folder.key).size, 4)
    // Staging the same set again writes nothing and keeps the folder.
    val again = NeptuneLoad.stage(f.objects, settings(), s, RunId, rels).toOption.get
    assertEquals(again.head.folder, all.head.folder)
    assert(again.head.files.forall(_.outcome == PutOutcome.Unchanged))
  }

  test("a load still running after the bounded polls stays pending, never complete") {
    val f = seeded()
    f.graph.initialState = GraphLoadState.IN_PROGRESS
    val s = settings().copy(statusPolls = 3, statusPollMillis = 7)
    val sleeper = new RecordingSleeper
    val r = loader(f, s, sleeper).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assertEquals(sleeper.slept.count(_ == 7L), 4) // 2 waits per set, between its 3 polls
    assertEquals(f.graph.statusCalls, 6)
    val details = neptuneEntries(r).map(_.detail)
    assert(details.forall(_.contains("not complete")), details)
    assert(
      details.exists(_.contains("IN_PROGRESS")) && details.exists(_.contains("QUEUED")),
      details
    )
  }

  test("a transient status error is retried; still failing, the load stays pending") {
    val f = seeded()
    final class Flaky extends GraphBulkLoader {
      var fails = 100
      def submit(q: GraphLoadRequest) = f.graph.submit(q)
      def status(id: String) =
        if (fails > 0) { fails -= 1; Left(StorageError.Transient("status", "503")) }
        else f.graph.status(id)
    }
    val flaky = new Flaky
    val r = new RunLoader(f.ports.copy(graph = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(neptuneEntries(r).forall(_.status == EntryStatus.SUBMITTED), neptuneEntries(r))
    flaky.fails = 0
    val r2 = new RunLoader(f.ports.copy(graph = flaky), settings(), new RecordingSleeper)
      .load(location, fullInputs)
    assertEquals(r2.status, RunStatus.COMPLETED)
  }
}
