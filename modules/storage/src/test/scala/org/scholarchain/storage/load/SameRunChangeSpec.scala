package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** Repair 05: defect D1 (P7-WO-06) and review round 13 findings 1 and 2. A run ID is bound once,
  * before any data write, to the content hashes of its CSV and JSON-lines entries; after a PARTIAL
  * pass, a changed Neptune node table, a changed relationship table with its evidence, or a
  * DynamoDB table with added keys under the same run ID is refused with nothing written, while the
  * legitimate resumes (only Parquet hashes or absolute paths differ; a table withheld in pass 1)
  * are accepted. On the real sample through the fakes.
  */
class SameRunChangeSpec extends FunSuite {

  private val noEmbedder = LoadInputs(enrichmentSource = Some(enrichmentSource))

  private def neptuneEntries(r: LoadReport) =
    r.entries.filter(e => e.target == "NEPTUNE" && e.format == "CSV")
  private def contentStep(f: Fakes) = ledgerItem(f, RunLedger.ContentStep)
  private def textEntries(files: Map[String, Array[Byte]] = realFiles) =
    loadManifest(files).entries.filter(e =>
      e.format == OutputFormat.CSV || e.format == OutputFormat.JSON_LINES
    )
  private def entryOf(
      files: Map[String, Array[Byte]],
      t: LoadTarget,
      n: String,
      fmt: OutputFormat
  ) =
    loadManifest(files).entries.find(e => e.target == t && e.name == n && e.format == fmt).get
  private def loaderItems(f: Fakes, name: String) =
    f.tables.items(physical(Tables.loaderTable(name).get))
  private def partOf(text: String): Map[String, Array[Byte]] = Map(
    "part-00000.jsonl" -> bytes(text)
  )
  private def jsonLines(name: String): Vector[String] =
    jsonl(name).split("\n").toVector.filter(_.nonEmpty)

  /** The PARTIAL first pass: no embedder, so the vectors are DEFERRED; the graph is loaded. */
  private def partialPass(f: Fakes): LoadReport = {
    val p1 = loader(f).load(location, noEmbedder)
    assertEquals(p1.status, RunStatus.PARTIAL, p1.entries.toString)
    assert(neptuneEntries(p1).forall(_.status == EntryStatus.LOADED), neptuneEntries(p1))
    assertEquals(f.graph.requests.size, 2)
    p1
  }

  /** After a PARTIAL pass, `changed` is seeded for the same run ID and the next pass must be
    * refused with RUN_CONTENT_CHANGED and nothing written. Returns the refusal text.
    */
  private def refusedAfterPartial(changed: Map[String, Array[Byte]]): String = {
    val f = seeded()
    partialPass(f)
    val loaded = f.graph.loaded
    val requests = f.graph.requests
    val bound = contentStep(f)
    seed(f, changed)
    val mutations = f.mutations
    val p2 = loader(f).load(location, fullInputs)
    assertEquals(p2.status, RunStatus.REFUSED, p2.entries.toString)
    val refusal = p2.refusal.getOrElse("")
    assert(refusal.startsWith(s"RUN_CONTENT_CHANGED at RunLedger $RunId/content: "), refusal)
    assert(refusal.contains("re-run Spark under a new run ID"), refusal)
    assertEquals(f.mutations, mutations, "something was written")
    assertEquals(f.graph.requests, requests)
    assertEquals(f.graph.loaded, loaded)
    assertEquals(contentStep(f), bound)
    assertEquals(activeItem(f), None)
    // Refused again on every later pass: the binding is terminal.
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.REFUSED)
    assertEquals(f.mutations, mutations)
    refusal
  }

  test("the content step is written once, right after the run lease, before any data write") {
    val f = seeded()
    var seen = Vector.empty[(Int, Option[Item])]
    f.tables.beforePut = (table, item) =>
      if (table == physical(Tables.RunLedger) && item.string("step").contains("content"))
        seen :+= ((f.mutations, ledgerItem(f, RunLedger.RunStep)))
    partialPass(f)
    // Only the run step (the lease) was written before it, and no data at all.
    assertEquals(
      seen.map((n, run) => (n, run.flatMap(_.string(Tables.Status)))),
      Vector((1, Some("STARTED"))),
      "the content step was not the first write after the lease"
    )
    val lines = RunContent.lines(loadManifest())
    assertEquals(lines.size, textEntries().size)
    assert(lines.forall(l => !l.contains("PARQUET") && !l.contains("/Users/")), lines)
    assertEquals(
      contentStep(f).map(i =>
        (i.string(Tables.Status), i.string(Tables.ContentHash), i.string("detail"))
      ),
      Some((Some("PINNED"), Some(RunContent.hash(lines)), Some(lines.mkString("\n"))))
    )
    // A second pass of the same content writes no new content step.
    loader(f).load(location, fullInputs)
    assertEquals(contentStep(f).flatMap(_.long(Tables.Version)), Some(1L))
  }

  test("D1: after a PARTIAL pass, a changed Neptune node table is REFUSED, nothing written") {
    val (header, rows) = csvLines(neptune("Researcher"))
    val col = header.split(",", -1).indexWhere(_.startsWith("identityConfidence"))
    val changed = rewrite(
      Map(
        csvKey("Researcher") -> Map(
          "part-00000.csv" -> csvText(
            header,
            rows.map(r => r.split(",", -1).updated(col, "0.5").mkString(","))
          )
        )
      )
    )
    val refusal = refusedAfterPartial(changed)
    assert(refusal.contains("differs in 1 CSV or JSON-lines entries"), refusal)
    assert(refusal.contains("NEPTUNE/Researcher/CSV changed"), refusal)
    assert(refusal.contains(RunContent.hash(RunContent.lines(loadManifest()))), refusal)
  }

  test("round 13 finding 2: a changed relationship table with its evidence is REFUSED") {
    // A Spark fix that drops one coauthor edge: the COAUTHORED_WITH row and its edge-support
    // record go together, so the run is self-consistent and passes every evidence check.
    val (header, rows) = csvLines(neptune("COAUTHORED_WITH"))
    val dropped = rows.head.split(",", -1).head
    val support = jsonLines("edge-support")
    val kept = support.filterNot(_.contains(s""""edgeId":"$dropped""""))
    assertEquals(kept.size, support.size - 1)
    val changed = rewrite(
      Map(
        csvKey("COAUTHORED_WITH") -> Map("part-00000.csv" -> csvText(header, rows.tail)),
        dynamoKey("edge-support") -> partOf(kept.mkString("", "\n", "\n"))
      )
    )
    val refusal = refusedAfterPartial(changed)
    assert(refusal.contains("differs in 2 CSV or JSON-lines entries"), refusal)
    assert(refusal.contains("DYNAMODB/edge-support/JSON_LINES changed"), refusal)
    assert(refusal.contains("NEPTUNE/COAUTHORED_WITH/CSV changed"), refusal)
  }

  test("round 13 finding 1: a DynamoDB table with added keys is REFUSED, no new item written") {
    val lines = jsonLines("coreness")
    val first = lines.head
    val id = "openalex:A5000726329"
    assert(first.contains(id))
    val added = first.replace(id, "openalex:A0000000001")
    val changed = rewrite(
      Map(dynamoKey("coreness") -> partOf((lines :+ added).mkString("", "\n", "\n")))
    )
    val refusal = refusedAfterPartial(changed)
    assert(refusal.contains("DYNAMODB/coreness/JSON_LINES changed"), refusal)
  }

  test("after a refusal the stored items of a changed DynamoDB table are exactly pass 1's") {
    val f = seeded()
    partialPass(f)
    val before = loaderItems(f, "coreness").map(_.toString).sorted
    val lines = jsonLines("coreness")
    val added = lines.head.replace("openalex:A5000726329", "openalex:A0000000001")
    seed(
      f,
      rewrite(Map(dynamoKey("coreness") -> partOf((lines :+ added).mkString("", "\n", "\n"))))
    )
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.REFUSED)
    assertEquals(loaderItems(f, "coreness").map(_.toString).sorted, before)
    assert(!loaderItems(f, "coreness").exists(_.toString.contains("A0000000001")))
  }

  /** The sample as a resumed export of the same Spark run: the same CSV and JSON-lines files, but
    * every PARQUET content hash differs and every entry path has another absolute prefix (the EMR
    * output folder instead of a local one).
    */
  private lazy val resumedExport: Map[String, Array[Byte]] = {
    val m = loadManifest()
    val entries = m.entries.map { e =>
      val moved = e.paths.map(p => "s3://emr-output/spark/" + p.substring(p.indexOf(RunId)))
      val hashed =
        if (e.format == OutputFormat.PARQUET) Hashing.textHash("resumed " + e.contentHash)
        else e.contentHash
      e.copy(paths = moved, contentHash = hashed)
    }
    val json =
      Contracts.write(m.copy(entries = entries)).fold(vs => sys.error(vs.mkString("; ")), identity)
    realFiles.updated("_load-manifest.json", bytes(json))
  }

  test("resume: only Parquet hashes and absolute paths changed completes, nothing reloaded") {
    val f = seeded()
    val p1 = partialPass(f)
    val bound = contentStep(f)
    seed(f, resumedExport)
    val p2 = loader(f).load(location, fullInputs)
    assertNotEquals(p2.loadManifestSha256, p1.loadManifestSha256, "the manifest is another one")
    assertEquals(p2.status, RunStatus.COMPLETED, p2.refusal.toString + p2.entries.toString)
    assertEquals(p2.refusal, None)
    assert(neptuneEntries(p2).forall(_.status == EntryStatus.ALREADY_LOADED), neptuneEntries(p2))
    assertEquals(f.graph.requests.size, 2, "nothing resubmitted to the graph")
    assertEquals(contentStep(f), bound)
    assertEquals(activeItem(f).flatMap(_.string(Tables.RunIdAttr)), Some(RunId))
  }

  test("resume: AFFILIATED_WITH withheld in pass 1 (no curated enrichment) loads in pass 2") {
    val f = seeded()
    val p1 = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    assertEquals(p1.status, RunStatus.PARTIAL)
    assertEquals(
      entry(p1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.WITHHELD
    )
    val p2 = loader(f).load(location, fullInputs)
    assertEquals(p2.status, RunStatus.COMPLETED, p2.refusal.toString + p2.entries.toString)
    assertEquals(
      entry(p2, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
    assertEquals(
      entry(p2, LoadTarget.DYNAMODB, "affiliation-edges", OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
  }

  test("resume: AFFILIATED_WITH withheld in pass 1 (Work-position check missing) loads in pass 2") {
    val f = seeded(withoutWorkPositionCheck())
    val p1 = loader(f).load(location, fullInputs)
    assertEquals(p1.status, RunStatus.PARTIAL)
    assertEquals(
      entry(p1, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.WITHHELD
    )
    seed(f, realFiles) // the run manifest now records the check; the load manifest is the same
    val p2 = loader(f).load(location, fullInputs)
    assertEquals(p2.status, RunStatus.COMPLETED, p2.refusal.toString + p2.entries.toString)
    assertEquals(
      entry(p2, LoadTarget.NEPTUNE, "AFFILIATED_WITH", OutputFormat.CSV).status,
      EntryStatus.LOADED
    )
  }

  test("a content step written by another pass after the read-only check stops before any write") {
    // The check sees no content step; another pass binds other content while this loader takes
    // the run lease. The write half must stop the pass before any data write.
    val f = seeded()
    val other = Hashing.textHash("other text content")
    var injected = false
    f.tables.beforePut = (table, item) =>
      if (!injected && table == physical(Tables.RunLedger) && item.string("step").contains("run")) {
        injected = true
        f.tables.seed(
          table,
          Item(
            Map(
              "runId" -> AttributeValue.S(RunId),
              "step" -> AttributeValue.S(RunLedger.ContentStep),
              Tables.Status -> AttributeValue.S(RunLedger.Pinned),
              Tables.Version -> AttributeValue.num(1),
              Tables.ContentHash -> AttributeValue.S(other),
              "detail" -> AttributeValue.S("-")
            )
          )
        )
      }
    val r = loader(f).load(location, fullInputs)
    assert(injected)
    assertEquals(r.status, RunStatus.PARTIAL)
    assert(r.refusal.exists(_.startsWith("RUN_CONTENT_CHANGED")), r.refusal)
    assertEquals(f.mutations, 2, "only the run step was taken and released")
    assertEquals(f.graph.requests, Vector.empty)
    assertEquals(ledgerItem(f, RunLedger.RunStep).flatMap(_.string(Tables.Status)), Some("PARTIAL"))
    assertEquals(contentStep(f).flatMap(_.string(Tables.ContentHash)), Some(other))
    val mutations = f.mutations
    assertEquals(loader(f).load(location, fullInputs).status, RunStatus.REFUSED)
    assertEquals(f.mutations, mutations)
  }

  /** Seeds an entry step COMPLETED with `hash`, as an earlier rule could have left it. */
  private def completedStep(f: Fakes, target: String, name: String, hash: String): Unit =
    f.tables.seed(
      physical(Tables.RunLedger),
      Item(
        Map(
          "runId" -> AttributeValue.S(RunId),
          "step" -> AttributeValue.S(RunLedger.entryStep(target, name, "JSON_LINES")),
          Tables.Status -> AttributeValue.S(RunLedger.Completed),
          Tables.Version -> AttributeValue.num(1),
          Tables.ContentHash -> AttributeValue.S(hash)
        )
      )
    )

  test("round 13 finding 1: a vector step COMPLETED with another hash is never written over") {
    val f = seeded()
    val other = Hashing.textHash("another summaries table")
    completedStep(f, "S3_VECTORS", "semantic-summaries", other)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    val e = entry(r, LoadTarget.S3_VECTORS, "semantic-summaries", OutputFormat.JSON_LINES)
    assertEquals((e.status, e.written), (EntryStatus.FAILED, 0L), e.toString)
    assert(e.detail.contains(s"COMPLETED with $other"), e.detail)
    assertEquals(f.vectors.mutations, 0)
    assertEquals(activeItem(f), None)
  }

  test("round 13 finding 1: a DynamoDB step COMPLETED with another hash is never written over") {
    // A ledger with no content step (as an earlier rule left it) and the coreness step COMPLETED
    // with another hash: the binding cannot catch it, the entry rule must.
    val f = seeded()
    val other = Hashing.textHash("another coreness table")
    completedStep(f, "DYNAMODB", "coreness", other)
    val r = loader(f).load(location, fullInputs)
    assertEquals(r.status, RunStatus.PARTIAL)
    val e = entry(r, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES)
    assertEquals((e.status, e.written), (EntryStatus.FAILED, 0L), e.toString)
    assert(e.detail.contains(s"COMPLETED with $other"), e.detail)
    assertEquals(loaderItems(f, "coreness"), Vector.empty)
    assertEquals(
      entry(r, LoadTarget.DYNAMODB, "path-evidence", OutputFormat.JSON_LINES).status,
      EntryStatus.LOADED
    )
    assertEquals(activeItem(f), None)
  }

  test("RunContent: CSV and JSON-lines entries only, path-independent, window in the line") {
    val m = loadManifest()
    val lines = RunContent.lines(m)
    assertEquals(lines, lines.sorted)
    assertEquals(lines.size, textEntries().size)
    val moved = m.copy(entries = m.entries.map(e => e.copy(paths = e.paths.map("x/" + _))))
    assertEquals(RunContent.lines(moved), lines)
    val reparquet = m.copy(entries =
      m.entries.map(e =>
        if (e.format == OutputFormat.PARQUET) e.copy(contentHash = Hashing.textHash("p")) else e
      )
    )
    assertEquals(RunContent.hash(RunContent.lines(reparquet)), RunContent.hash(lines))
    val one = entryOf(realFiles, LoadTarget.DYNAMODB, "coreness", OutputFormat.JSON_LINES)
      .copy(window = Some(TimeWindow(2000, 2005)))
    assertEquals(
      RunContent.lines(m.copy(entries = Vector(one))),
      Vector(s"DYNAMODB/coreness/JSON_LINES/2000-2005\t${one.contentHash}")
    )
  }

  test("RunLedger.pin: created once, the same hash writes nothing, another hash is reported") {
    val f = fakes()
    val ledger = new RunLedger(
      f.tables,
      physical(Tables.RunLedger),
      () => Now,
      RetryPolicy.Default,
      new RecordingSleeper
    )
    val a = Hashing.textHash("a")
    val b = Hashing.textHash("b")
    assertEquals(ledger.pin(RunId, "content", a, "lines a"), Right(None))
    val writes = f.tables.mutations
    assertEquals(ledger.pin(RunId, "content", a, "lines a"), Right(None))
    val refused = ledger.pin(RunId, "content", b, "lines b")
    assertEquals(refused.map(_.map(e => (e.contentHash, e.detail))), Right(Some((a, "lines a"))))
    assertEquals(f.tables.mutations, writes, "a repeated or refused pin writes nothing")
    assertEquals(
      ledger.get(RunId, "content").map(_.map(e => (e.status, e.contentHash, e.version))),
      Right(Some(("PINNED", a, 1L)))
    )
    // A lost creation race is re-read: an equal hash is a pin, another hash is reported.
    var other: Option[String] = Some(b)
    f.tables.beforePut = (table, item) =>
      other.foreach { h =>
        other = None
        f.tables.seed(
          table,
          item.copy(attributes = item.attributes.updated(Tables.ContentHash, AttributeValue.S(h)))
        )
      }
    assertEquals(ledger.pin("run-2", "content", a, "x").map(_.map(_.contentHash)), Right(Some(b)))
    other = Some(a)
    assertEquals(ledger.pin("run-3", "content", a, "x"), Right(None))
  }
}
